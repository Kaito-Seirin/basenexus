/*
 * BaseNexus Web Studio — Persistence & Extensible Tools Registry
 * Exposes:
 *   - window.StudioToolsRegistry
 *   - window.StudioPersistence
 *
 * Offline-first, zero external dependencies.
 * Loosely coupled to window.StudioCore, window.StudioTextures, and window.StudioAudio.
 */
(function (global) {
  'use strict';

  const BACKUP_STORAGE_KEY = 'basenexus_studio_backup_v1';
  const DEFAULT_AUTOSAVE_MS = 1800;

  function safeClone(value, fallback) {
    if (value === undefined || value === null) return fallback;
    try {
      return JSON.parse(JSON.stringify(value));
    } catch (_) {
      return fallback;
    }
  }

  function safeCall(fn, fallback, label) {
    if (typeof fn !== 'function') return fallback;
    try {
      return fn();
    } catch (err) {
      if (global.console && global.console.warn) {
        global.console.warn(`[StudioPersistence] ${label || 'callback'} failed:`, err);
      }
      return fallback;
    }
  }

  function makeTimestampSlug() {
    const d = new Date();
    const pad = (n) => (n < 10 ? `0${n}` : String(n));
    return (
      `snapshot_${d.getFullYear()}${pad(d.getMonth() + 1)}${pad(d.getDate())}_` +
      `${pad(d.getHours())}${pad(d.getMinutes())}${pad(d.getSeconds())}`
    );
  }

  // ===========================================================================
  // 1. window.StudioToolsRegistry
  // ===========================================================================
  const toolsMap = new Map();
  const registerListeners = new Set();

  const StudioToolsRegistry = {
    register(def) {
      if (!def || typeof def !== 'object') {
        throw new Error('StudioToolsRegistry.register requires a tool definition object');
      }
      const id = String(def.id || '').trim();
      if (!id) {
        throw new Error('StudioToolsRegistry.register requires a non-empty "id"');
      }

      const entry = {
        id,
        title: String(def.title || id),
        icon: typeof def.icon === 'string' ? def.icon : '',
        mount: typeof def.mount === 'function' ? def.mount : function () {},
        unmount: typeof def.unmount === 'function' ? def.unmount : function () {},
        serialize: typeof def.serialize === 'function' ? def.serialize : function () { return null; },
        hydrate: typeof def.hydrate === 'function' ? def.hydrate : function () {}
      };

      toolsMap.set(id, entry);

      registerListeners.forEach((cb) => {
        try {
          cb(entry);
        } catch (err) {
          if (global.console && global.console.error) {
            global.console.error('[StudioToolsRegistry] onRegister listener error:', err);
          }
        }
      });

      return entry;
    },

    unregister(id) {
      const key = String(id || '').trim();
      return toolsMap.delete(key);
    },

    list() {
      return Array.from(toolsMap.values());
    },

    get(id) {
      const key = String(id || '').trim();
      return toolsMap.has(key) ? toolsMap.get(key) : null;
    },

    onRegister(cb) {
      if (typeof cb !== 'function') return () => {};
      registerListeners.add(cb);
      return () => registerListeners.delete(cb);
    },

    serializeAll() {
      const out = {};
      toolsMap.forEach((tool, id) => {
        try {
          const data = tool.serialize();
          if (data !== undefined) {
            out[id] = data;
          }
        } catch (err) {
          if (global.console && global.console.warn) {
            global.console.warn(`[StudioToolsRegistry] serialize failed for tool "${id}":`, err);
          }
        }
      });
      return out;
    },

    hydrateAll(toolsState) {
      if (!toolsState || typeof toolsState !== 'object') return;
      toolsMap.forEach((tool, id) => {
        if (!Object.prototype.hasOwnProperty.call(toolsState, id)) return;
        try {
          tool.hydrate(toolsState[id]);
        } catch (err) {
          if (global.console && global.console.warn) {
            global.console.warn(`[StudioToolsRegistry] hydrate failed for tool "${id}":`, err);
          }
        }
      });
    }
  };

  // ===========================================================================
  // 2. window.StudioPersistence
  // ===========================================================================
  let status = 'idle'; // 'idle' | 'dirty' | 'saving' | 'saved' | 'error'
  let isDirty = false;
  let dirtyReason = null;
  let lastSavedAt = null;
  let lastError = null;

  let autosaveDelayMs = DEFAULT_AUTOSAVE_MS;
  let autosaveTimer = null;
  let saveInFlight = null;
  let pendingResave = false;
  let lifecycleBound = false;

  let getUiStateFn = null;
  let applyUiStateFn = null;
  const statusListeners = new Set();

  function getStatusSnapshot(extra) {
    return Object.assign(
      {
        status,
        isDirty,
        dirtyReason,
        lastSavedAt,
        lastError
      },
      extra || {}
    );
  }

  function emitStatus(nextStatus, extra) {
    if (nextStatus) {
      status = nextStatus;
    }
    const payload = getStatusSnapshot(extra);
    statusListeners.forEach((cb) => {
      try {
        cb(payload);
      } catch (err) {
        if (global.console && global.console.error) {
          global.console.error('[StudioPersistence] onStatusChange listener error:', err);
        }
      }
    });
    return payload;
  }

  function writeLocalMetadataBackup(synced) {
    try {
      if (!global.localStorage) return;
      const coreProject = global.StudioCore && global.StudioCore.project ? global.StudioCore.project : null;
      const audioState =
        global.StudioAudio && typeof global.StudioAudio.exportState === 'function'
          ? safeCall(() => global.StudioAudio.exportState(), null, 'StudioAudio.exportState')
          : null;
      const uiState = safeCall(getUiStateFn, {}, 'getUiState');

      // Lightweight metadata only — never store large base64 PNGs in localStorage
      const backup = {
        version: 1,
        updatedAt: new Date().toISOString(),
        lastSavedAt,
        synced: Boolean(synced),
        dirtyReason,
        projectMeta: coreProject
          ? {
              name: coreProject.name || '',
              textureWidth: coreProject.textureWidth || 0,
              textureHeight: coreProject.textureHeight || 0,
              boneCount: Array.isArray(coreProject.bones) ? coreProject.bones.length : 0,
              slotCount: Array.isArray(coreProject.textureSlots) ? coreProject.textureSlots.length : 0
            }
          : null,
        audioMeta: audioState
          ? {
              activeClip: audioState.activeClip || null,
              preset: audioState.fx ? audioState.fx.preset : 'raw'
            }
          : null,
        ui: safeClone(uiState, {})
      };
      global.localStorage.setItem(BACKUP_STORAGE_KEY, JSON.stringify(backup));
    } catch (_) {
      // Ignore storage quota / private-browsing errors silently
    }
  }

  function collectSlotsPng() {
    const tex = global.StudioTextures;
    if (!tex || typeof tex !== 'object') return {};

    if (typeof tex.exportAllSlotsDataUrls === 'function') {
      const result = safeCall(() => tex.exportAllSlotsDataUrls(), null, 'StudioTextures.exportAllSlotsDataUrls');
      if (result && typeof result === 'object') {
        return result;
      }
    }

    // Safe fallback if older StudioTextures surface is loaded
    if (typeof tex.exportSlotDataUrls === 'function' && global.StudioCore && global.StudioCore.project) {
      const slots = Array.isArray(global.StudioCore.project.textureSlots)
        ? global.StudioCore.project.textureSlots
        : [];
      const fallbackOut = {};
      for (let i = 0; i < slots.length; i += 1) {
        const sid = slots[i] && slots[i].id;
        if (!sid) continue;
        const pair = safeCall(() => tex.exportSlotDataUrls(sid), null, `exportSlotDataUrls(${sid})`);
        if (pair) fallbackOut[sid] = pair;
      }
      return fallbackOut;
    }

    return {};
  }

  function collectFullState() {
    const model =
      global.StudioCore && global.StudioCore.project
        ? safeClone(global.StudioCore.project, null)
        : null;
    const slotsPng = collectSlotsPng();
    const audio =
      global.StudioAudio && typeof global.StudioAudio.exportState === 'function'
        ? safeCall(() => global.StudioAudio.exportState(), null, 'StudioAudio.exportState')
        : null;
    const ui = safeClone(safeCall(getUiStateFn, {}, 'getUiState'), {});
    const tools = StudioToolsRegistry.serializeAll();
    const savedAt = new Date().toISOString();

    return {
      version: 1,
      savedAt,
      model,
      slotsPng,
      audio,
      ui,
      tools
    };
  }

  function clearAutosaveTimer() {
    if (autosaveTimer !== null) {
      clearTimeout(autosaveTimer);
      autosaveTimer = null;
    }
  }

  function bindLifecycleGuards() {
    if (lifecycleBound || typeof global.addEventListener !== 'function') return;
    lifecycleBound = true;

    const persistMetaOnHide = () => {
      if (isDirty) {
        writeLocalMetadataBackup(false);
      }
    };

    global.addEventListener('pagehide', persistMetaOnHide);
    if (global.document && typeof global.document.addEventListener === 'function') {
      global.document.addEventListener('visibilitychange', () => {
        if (global.document.visibilityState === 'hidden') {
          persistMetaOnHide();
        }
      });
    }
  }

  const StudioPersistence = {
    BACKUP_STORAGE_KEY,

    init(options) {
      const opts = options && typeof options === 'object' ? options : {};
      if (typeof opts.onStatusChange === 'function') {
        statusListeners.add(opts.onStatusChange);
      }
      if (typeof opts.getUiState === 'function') {
        getUiStateFn = opts.getUiState;
      }
      if (typeof opts.applyUiState === 'function') {
        applyUiStateFn = opts.applyUiState;
      }
      if (Number.isFinite(opts.autosaveDelayMs) && opts.autosaveDelayMs >= 200) {
        autosaveDelayMs = Math.round(opts.autosaveDelayMs);
      }
      bindLifecycleGuards();
      emitStatus(status);
      return this;
    },

    onStatusChange(cb) {
      if (typeof cb !== 'function') return () => {};
      statusListeners.add(cb);
      return () => statusListeners.delete(cb);
    },

    getStatus() {
      return getStatusSnapshot();
    },

    readLocalBackup() {
      try {
        if (!global.localStorage) return null;
        const raw = global.localStorage.getItem(BACKUP_STORAGE_KEY);
        if (!raw) return null;
        return JSON.parse(raw);
      } catch (_) {
        return null;
      }
    },

    collectState() {
      return collectFullState();
    },

    applyUiAndTools(state) {
      if (!state || typeof state !== 'object') return;
      if (state.tools && typeof state.tools === 'object') {
        StudioToolsRegistry.hydrateAll(state.tools);
      }
      if (state.ui && typeof applyUiStateFn === 'function') {
        safeCall(() => applyUiStateFn(state.ui), null, 'applyUiState');
      }
    },

    markDirty(reason) {
      isDirty = true;
      dirtyReason = typeof reason === 'string' && reason.trim() ? reason.trim() : 'edit';
      lastError = null;

      writeLocalMetadataBackup(false);
      emitStatus('dirty', { reason: dirtyReason });

      clearAutosaveTimer();
      autosaveTimer = setTimeout(() => {
        autosaveTimer = null;
        this.saveNow({ silent: true });
      }, autosaveDelayMs);
    },

    async saveNow(options) {
      const opts = options && typeof options === 'object' ? options : {};
      const silent = Boolean(opts.silent);
      clearAutosaveTimer();

      if (saveInFlight) {
        pendingResave = true;
        return saveInFlight;
      }

      const executeSave = async () => {
        emitStatus('saving', { silent });
        try {
          const payload = collectFullState();
          const res = await fetch('/api/project/state', {
            method: 'POST',
            headers: { 'Content-Type': 'application/json' },
            body: JSON.stringify(payload)
          });

          const data = await res.json().catch(() => ({}));
          if (!res.ok || data.ok === false) {
            throw new Error(data.error || `Failed to save project state (HTTP ${res.status})`);
          }

          lastSavedAt = data.savedAt || payload.savedAt;
          lastError = null;
          if (!pendingResave) {
            isDirty = false;
            dirtyReason = null;
          }

          writeLocalMetadataBackup(true);
          emitStatus('saved', { savedAt: lastSavedAt, silent });
          return { ok: true, savedAt: lastSavedAt, response: data };
        } catch (err) {
          lastError = err && err.message ? err.message : String(err);
          writeLocalMetadataBackup(false);
          emitStatus('error', { error: lastError, silent });
          return { ok: false, error: lastError };
        }
      };

      saveInFlight = executeSave();
      let result;
      try {
        result = await saveInFlight;
      } finally {
        saveInFlight = null;
      }

      if (pendingResave) {
        pendingResave = false;
        return this.saveNow({ silent: true });
      }
      return result;
    },

    async loadSaved() {
      try {
        const res = await fetch('/api/project/state', {
          method: 'GET',
          cache: 'no-store'
        });

        if (res.status === 404) {
          return { exists: false, state: null };
        }

        const data = await res.json().catch(() => null);
        if (!res.ok || !data || data.ok === false) {
          return {
            exists: false,
            state: null,
            error: (data && data.error) || `HTTP ${res.status}`
          };
        }

        if (data.exists === true && data.state && typeof data.state === 'object') {
          lastSavedAt = data.state.savedAt || data.savedAt || lastSavedAt;
          isDirty = false;
          dirtyReason = null;
          lastError = null;
          emitStatus('saved', { savedAt: lastSavedAt, silent: true });
          return { exists: true, state: data.state };
        }

        return { exists: false, state: null };
      } catch (err) {
        // Missing server / first-run graceful fallback (never throws)
        return {
          exists: false,
          state: null,
          error: err && err.message ? err.message : String(err)
        };
      }
    },

    async saveSnapshot(name) {
      const cleanName = String(name || '').trim() || makeTimestampSlug();
      if (isDirty) {
        await this.saveNow({ silent: true });
      }
      const state = collectFullState();
      const res = await fetch('/api/project/snapshot', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({
          name: cleanName,
          state
        })
      });
      const data = await res.json().catch(() => ({}));
      if (!res.ok || data.ok === false) {
        throw new Error(data.error || `Failed to save snapshot "${cleanName}" (HTTP ${res.status})`);
      }
      return Object.assign({ ok: true, name: cleanName }, data);
    },

    async listSnapshots() {
      const res = await fetch('/api/project/snapshots', {
        method: 'GET',
        cache: 'no-store'
      });
      const data = await res.json().catch(() => ({}));
      if (!res.ok || (data && data.ok === false)) {
        throw new Error((data && data.error) || `Failed to list snapshots (HTTP ${res.status})`);
      }
      const snapshots = Array.isArray(data)
        ? data
        : (Array.isArray(data.snapshots) ? data.snapshots : []);
      return { ok: true, snapshots };
    },

    async restoreSnapshot(name) {
      const cleanName = String(name || '').trim();
      if (!cleanName) {
        throw new Error('Snapshot name is required to restore');
      }
      clearAutosaveTimer();

      const res = await fetch('/api/project/restore', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ name: cleanName })
      });
      const data = await res.json().catch(() => ({}));
      if (!res.ok || data.ok === false) {
        throw new Error(data.error || `Failed to restore snapshot "${cleanName}" (HTTP ${res.status})`);
      }

      let restoredState = data.state && typeof data.state === 'object' ? data.state : null;
      if (!restoredState) {
        const loaded = await this.loadSaved();
        restoredState = loaded.exists ? loaded.state : null;
      }

      if (restoredState) {
        lastSavedAt = restoredState.savedAt || new Date().toISOString();
        isDirty = false;
        dirtyReason = null;
        lastError = null;
        emitStatus('saved', { savedAt: lastSavedAt, silent: true });
      }

      return Object.assign({ ok: true, name: cleanName, state: restoredState }, data);
    }
  };

  global.StudioToolsRegistry = StudioToolsRegistry;
  global.StudioPersistence = StudioPersistence;
})(typeof window !== 'undefined' ? window : globalThis);
