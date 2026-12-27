/* ==========================================================================
   BaseNexus Web Studio — App Controller (tools/studio/js/app.js)
   Cleanly wires DOM to window.StudioCore, window.StudioViewport,
   and window.StudioTextures. Supports per-bone/cuboid PNG texture slots,
   interactive UV frame editing, and optional stitched atlas export.
   Offline-first, Russian UI.
   ========================================================================== */
(function () {
  'use strict';

  const CORE = window.StudioCore;
  const VIEW = window.StudioViewport;
  const TEX = window.StudioTextures;
  const AUDIO = window.StudioAudio;
  const PERSIST = window.StudioPersistence;
  const REGISTRY = window.StudioToolsRegistry;
  const HISTORY = window.StudioHistory;

  const TOOL_LABELS = {
    pencil: 'Карандаш',
    eraser: 'Ластик',
    fill: 'Заливка',
    picker: 'Пипетка'
  };

  const GRID_MAP = {
    '1': '1x1',
    '3': '3x3',
    '5': '5x5'
  };

  const GRID_LABELS = {
    '1': '1×1×1',
    '3': '3×3×3',
    '5': '5×5×5'
  };

  const AUDIO_PRESET_LABELS = {
    raw: 'Raw',
    cassie_clean: 'C.A.S.S.I.E. PA',
    cassie_light: 'C.A.S.S.I.E. Лёгкий',
    spore_infected: 'Spore Заражённый',
    alarm_pa: 'Сирена PA',
    music_master: 'Музыка (.ogg)'
  };

  const AUDIO_CATEGORY_LABELS = {
    sounds: 'Звук',
    voice_en: 'Голос EN',
    voice_ru: 'Голос RU',
    workspace: 'Workspace',
    exports: 'Exports'
  };

  const AUDIO_FORMAT_PROFILES = {
    wav_16k_mono: { format: 'wav', sampleRate: 16000, channels: 1 },
    ogg_44k_mono: { format: 'ogg', sampleRate: 44100, channels: 1 },
    ogg_44k_stereo: { format: 'ogg', sampleRate: 44100, channels: 2 },
    mp3_192k: { format: 'mp3', sampleRate: 44100, channels: 2 }
  };

  const AUDIO_FX_CONTROLS = [
    { id: 'fx-gain', valId: 'val-fx-gain', key: 'gainDb', fmt: (v) => `${v >= 0 ? '+' : ''}${Number(v).toFixed(1)} dB` },
    { id: 'fx-pitch', valId: 'val-fx-pitch', key: 'pitchSemitones', fmt: (v) => `${v >= 0 ? '+' : ''}${Number(v).toFixed(1)} ст` },
    { id: 'fx-speed', valId: 'val-fx-speed', key: 'speed', fmt: (v) => `${Number(v).toFixed(2)}×` },
    { id: 'fx-highpass', valId: 'val-fx-highpass', key: 'highpassHz', fmt: (v) => (Number(v) <= 0 ? 'Выкл' : `${Math.round(Number(v))} Гц`) },
    { id: 'fx-lowpass', valId: 'val-fx-lowpass', key: 'lowpassHz', fmt: (v) => (Number(v) <= 0 ? 'Выкл' : `${Math.round(Number(v))} Гц`) },
    { id: 'fx-echo-delay', valId: 'val-fx-echo-delay', key: 'echoDelayMs', fmt: (v) => `${Math.round(Number(v))} мс` },
    { id: 'fx-echo-decay', valId: 'val-fx-echo-decay', key: 'echoDecay', fmt: (v) => Number(v).toFixed(2) },
    { id: 'fx-distortion', valId: 'val-fx-distortion', key: 'distortion', fmt: (v) => `${Math.round(Number(v) * 100)}%` },
    { id: 'fx-fade-in', valId: 'val-fx-fade-in', key: 'fadeInSec', fmt: (v) => `${Number(v).toFixed(2)} с` },
    { id: 'fx-fade-out', valId: 'val-fx-fade-out', key: 'fadeOutSec', fmt: (v) => `${Number(v).toFixed(2)} с` }
  ];

  const PERSISTENT_AUDIO_REASONS = new Set([
    'fx', 'preset', 'custom_preset_saved', 'custom_preset_deleted',
    'trim', 'trim_commit', 'loop', 'bypass', 'clip_loaded'
  ]);

  const CRYSTAL_AMP_BASE = 0.055; // block units corresponding to slider "1.0"

  const ui = {
    studioMode: '3d', // '3d' | 'audio' | 'tool:<id>'
    activeCustomToolId: null,
    isHydrating: false,
    selectedKind: null, // 'cuboid' | 'port' | 'bone' | null
    selectedId: null,
    activeBoneId: null,
    activeSlotId: null,
    selectedFace: 'all', // 'all' | 'north' | 'south' | 'east' | 'west' | 'up' | 'down'
    texMode: 'uv',       // 'uv' | 'paint'
    stitchExport: false,
    activeTier: 2,
    gridKey: '1',
    coordStep: 0.25,
    animEnabled: true,
    showAxes: true,
    showPivots: true,
    showPorts: true,
    showEmissive: true,
    texLayer: 'albedo',  // 'albedo' | 'glow'
    javaTab: 'model',    // 'model' | 'renderer'
    modalJavaTab: 'model',
    suppressCoreRender: false,
    dragCounter: 0,
    audioFilter: 'all',
    audioSearch: '',
    audioOutNameTouched: false,
    audioLastClipId: null,
    audioClipMeta: null,
    audioLastRendered: null,
    audioCatalogLoaded: false,
    audioDragCounter: 0
  };

  // Cached DOM references (verified 1:1 with index.html)
  const el = {};
  const IDS = [
    'studio-shell', 'studio-mode-switch', 'custom-tools-tabs',
    'btn-undo', 'btn-redo',
    'save-status-pill', 'btn-save-progress', 'btn-open-snapshots',
    'workspace-3d', 'audio-workspace', 'custom-tool-workspace',
    'tier-buttons', 'tier-slider', 'tier-readout',
    'grid-buttons',
    'import-geo-file', 'btn-import-geo', 'chk-stitch-export',
    'btn-export-geo', 'btn-export-png', 'btn-export-java', 'btn-save-exports',
    'model-id-badge',
    'btn-add-bone', 'btn-add-cuboid', 'btn-add-port',
    'bones-count', 'btn-toggle-all-bones', 'bone-tree',
    'cuboids-count', 'active-bone-label', 'cuboid-list',
    'ports-count', 'port-quick-type', 'port-list',
    'viewport-wrap', 'studio-viewport', 'viewport-drop-overlay',
    'hud-tier', 'hud-grid', 'hud-cubes', 'hud-ports', 'hud-selection',
    'toggle-axes', 'toggle-pivot', 'toggle-ports', 'toggle-emission',
    'btn-anim-play', 'slider-ring-speed', 'val-ring-speed',
    'slider-crystal-amp', 'val-crystal-amp', 'btn-reset-camera',
    'tab-inspector', 'tab-textures', 'tab-java',
    'inspector-empty', 'inspector-content', 'insp-kind-badge', 'step-toggle',
    'insp-name', 'insp-bone', 'insp-tier',
    'insp-port-type-wrap', 'insp-port-type',
    'insp-port-face-wrap', 'insp-port-face',
    'insp-ox', 'insp-oy', 'insp-oz',
    'insp-size-group', 'insp-sw', 'insp-sh', 'insp-sd',
    'insp-inflate-group', 'insp-inflate',
    'insp-transform-group', 'btn-center-pivot',
    'insp-rx', 'insp-ry', 'insp-rz',
    'insp-px', 'insp-py', 'insp-pz',
    'insp-material-group', 'insp-tex-slot-wrap', 'insp-tex-slot',
    'insp-material-preset-wrap', 'insp-material', 'material-chips',
    'insp-uv-group', 'insp-uv-face', 'insp-uv-u', 'insp-uv-v', 'insp-uv-w', 'insp-uv-h',
    'btn-duplicate-selected', 'btn-delete-selected',
    'tex-slots-card', 'btn-add-slot', 'btn-del-slot',
    'tex-slot-list', 'tex-slot-select', 'tex-slot-meta',
    'btn-assign-slot-bone', 'btn-assign-slot-cuboid', 'slot-png-fit-mode', 'btn-replace-slot-png',
    'btn-tex-undo', 'btn-tex-redo',
    'tex-mode-switch',
    'tex-layer-switch', 'tex-canvas-wrap', 'texture-canvas', 'texture-glow-canvas', 'uv-overlay-canvas',
    'tex-size-info', 'tex-cursor-info',
    'tex-uv-bar', 'tex-uv-face', 'tex-uv-u', 'tex-uv-v', 'tex-uv-w', 'tex-uv-h',
    'tex-import-file', 'tex-drop-zone',
    'tex-active-tool-label', 'tex-tools', 'tex-color-picker',
    'tex-brush-size', 'tex-brush-val', 'tex-swatches',
    'btn-auto-uv', 'btn-paint-materials',
    'uv-template-card', 'uv-tpl-scale', 'uv-tpl-underlay', 'uv-tpl-labels',
    'btn-download-uv-template', 'btn-download-slot-png', 'btn-copy-ai-prompt', 'btn-download-uv-json',
    'uv-ai-prompt-box',
    'btn-refresh-textures', 'mod-textures-select', 'btn-load-mod-texture',
    'btn-refresh-geos', 'mod-geos-select', 'btn-load-mod-geo',
    'btn-refresh-java', 'export-base-name', 'java-tabs', 'java-preview-area',
    'btn-copy-java', 'btn-java-save-exports',
    'java-modal', 'btn-close-java-modal', 'modal-tab-model', 'modal-tab-renderer',
    'modal-java-filename', 'modal-java-textarea',
    'btn-modal-copy-java', 'btn-modal-save-java', 'btn-modal-done',
    'audio-catalog-pane', 'audio-clip-count', 'btn-audio-refresh',
    'audio-filter-pills', 'audio-search', 'audio-upload-input', 'btn-audio-upload', 'audio-clip-list',
    'audio-main-pane', 'audio-active-title', 'audio-active-meta',
    'audio-waveform-canvas', 'audio-meter-fill', 'audio-meter-db',
    'btn-audio-play', 'btn-audio-loop', 'btn-audio-bypass', 'btn-audio-reset-trim',
    'audio-trim-start', 'audio-trim-start-ticks', 'audio-trim-end', 'audio-trim-end-ticks',
    'audio-trim-dur-info',
    'audio-render-result', 'audio-render-result-text', 'btn-audio-render-play', 'link-audio-render-download',
    'audio-fx-pane', 'btn-audio-reset-fx', 'btn-audio-save-preset', 'audio-preset-list',
    'fx-gain', 'val-fx-gain', 'fx-pitch', 'val-fx-pitch', 'fx-speed', 'val-fx-speed',
    'fx-highpass', 'val-fx-highpass', 'fx-lowpass', 'val-fx-lowpass',
    'fx-echo-delay', 'val-fx-echo-delay', 'fx-echo-decay', 'val-fx-echo-decay',
    'fx-distortion', 'val-fx-distortion', 'fx-fade-in', 'val-fx-fade-in',
    'fx-fade-out', 'val-fx-fade-out', 'fx-loudnorm',
    'audio-out-name', 'audio-out-format', 'audio-out-dest', 'btn-audio-render',
    'snapshots-modal', 'btn-close-snapshots-modal', 'snapshot-name-input',
    'btn-create-snapshot', 'btn-refresh-snapshots', 'snapshots-list',
    'snapshots-modal-status', 'btn-snapshots-done',
    'toast-container'
  ];

  function cacheElements() {
    for (const id of IDS) {
      el[id] = document.getElementById(id);
    }
    el.texCanvas = el['texture-canvas'];
    el.texGlowCanvas = el['texture-glow-canvas'];
    el.uvOverlayCanvas = el['uv-overlay-canvas'];
    el.slotPngFitMode = el['slot-png-fit-mode'];
  }

  // ========================================================================
  // Utilities
  // ========================================================================

  function slugify(raw) {
    return String(raw || 'base_core')
      .toLowerCase()
      .replace(/[^a-z0-9._-]+/g, '_')
      .replace(/\.{2,}/g, '_')
      .replace(/^[_.-]+|[_.-]+$/g, '') || 'base_core';
  }

  function toPascalCase(raw) {
    return slugify(raw)
      .split(/[_\-.]+/)
      .filter(Boolean)
      .map((p) => p.charAt(0).toUpperCase() + p.slice(1))
      .join('') || 'BaseCore';
  }

  function num(val, fallback) {
    const n = parseFloat(val);
    return Number.isFinite(n) ? n : (fallback !== undefined ? fallback : 0);
  }

  function clamp(v, min, max) {
    return Math.max(min, Math.min(max, v));
  }

  function round2(n) {
    return Math.round(n * 100) / 100;
  }

  function showToast(message, type) {
    const container = el['toast-container'];
    if (!container) return;
    const node = document.createElement('div');
    node.className = `toast ${type || 'info'}`;
    node.textContent = message;
    container.appendChild(node);
    const ttl = type === 'error' ? 4200 : 2800;
    window.setTimeout(() => {
      node.classList.add('fade-out');
      window.setTimeout(() => node.remove(), 220);
    }, ttl);
  }

  function downloadBlob(blob, filename) {
    const url = URL.createObjectURL(blob);
    const a = document.createElement('a');
    a.href = url;
    a.download = filename;
    document.body.appendChild(a);
    a.click();
    a.remove();
    window.setTimeout(() => URL.revokeObjectURL(url), 1000);
  }

  function downloadDataUrl(dataUrl, filename) {
    if (!dataUrl) return;
    const a = document.createElement('a');
    a.href = dataUrl;
    a.download = filename;
    document.body.appendChild(a);
    a.click();
    a.remove();
  }

  async function copyToClipboard(text) {
    try {
      if (navigator.clipboard && navigator.clipboard.writeText) {
        await navigator.clipboard.writeText(text);
        return true;
      }
    } catch (_) {}
    const ta = document.createElement('textarea');
    ta.value = text;
    ta.style.position = 'fixed';
    ta.style.left = '-9999px';
    document.body.appendChild(ta);
    ta.select();
    let ok = false;
    try { ok = document.execCommand('copy'); } catch (_) { ok = false; }
    ta.remove();
    return ok;
  }

  function getExportBaseName() {
    const raw = (el['export-base-name'] && el['export-base-name'].value.trim()) ||
      (CORE.project && CORE.project.name) || 'base_core';
    return slugify(raw);
  }

  function getHighestVisibleTier() {
    let maxT = 0;
    for (let t = 0; t <= 5; t += 1) {
      if (CORE.tierVisibility[t]) maxT = t;
    }
    return maxT;
  }

  function isStitchExportEnabled() {
    return Boolean(el['chk-stitch-export'] && el['chk-stitch-export'].checked);
  }

  function splitJavaSkeleton(combined) {
    const text = String(combined || '');
    const marker = '// =====================================================================';
    const parts = text.split(marker);
    if (parts.length >= 5) {
      const header = parts[0].trim();
      const modelCode = `${header}\n\n${marker}${parts[1]}${marker}${parts[2]}`.trim();
      const rendererCode = `${header}\n\n${marker}${parts[3]}${marker}${parts[4]}`.trim();
      return { model: modelCode, renderer: rendererCode, full: text };
    }
    const idx = text.indexOf('Renderer.java');
    if (idx > 0) {
      const lineStart = text.lastIndexOf('//', idx);
      if (lineStart > 0) {
        return {
          model: text.slice(0, lineStart).trim(),
          renderer: text.slice(lineStart).trim(),
          full: text
        };
      }
    }
    return { model: text, renderer: text, full: text };
  }

  // ========================================================================
  // Texture Slot Helpers
  // ========================================================================

  function getTextureSlots() {
    if (CORE && CORE.project && Array.isArray(CORE.project.textureSlots) && CORE.project.textureSlots.length) {
      return CORE.project.textureSlots;
    }
    const baseName = (CORE && CORE.project && CORE.project.name) || 'base_core';
    return [{
      id: 'slot_base',
      name: `${baseName}_base`,
      filename: `${baseName}_base.png`,
      width: (CORE && CORE.project && CORE.project.textureWidth) || 128,
      height: (CORE && CORE.project && CORE.project.textureHeight) || 128,
      hasGlow: true
    }];
  }

  function getSlotById(slotId) {
    const slots = getTextureSlots();
    if (slotId) {
      const found = slots.find((s) => s.id === slotId);
      if (found) return found;
    }
    return slots[0];
  }

  function getActiveSlot() {
    return getSlotById(ui.activeSlotId);
  }

  function getBoneSlotId(bone) {
    const slots = getTextureSlots();
    if (bone && bone.textureSlotId && slots.some((s) => s.id === bone.textureSlotId)) {
      return bone.textureSlotId;
    }
    return slots[0].id;
  }

  function getCuboidEffectiveSlotId(cuboid) {
    if (!cuboid) return getTextureSlots()[0].id;
    if (typeof CORE.getCuboidTextureSlotId === 'function') {
      return CORE.getCuboidTextureSlotId(cuboid);
    }
    const slots = getTextureSlots();
    if (cuboid.textureSlotId && slots.some((s) => s.id === cuboid.textureSlotId)) {
      return cuboid.textureSlotId;
    }
    const bone = CORE.project.bones.find((b) => b.id === cuboid.boneId);
    return getBoneSlotId(bone);
  }

  function ensureActiveSlot() {
    const slots = getTextureSlots();
    if (!slots.some((s) => s.id === ui.activeSlotId)) {
      ui.activeSlotId = slots[0].id;
    }
    return ui.activeSlotId;
  }

  function syncViewportTextures() {
    if (!VIEW) return;
    if (typeof VIEW.updateSlotTextures === 'function' && TEX && typeof TEX.getSlotCanvasesMap === 'function') {
      VIEW.updateSlotTextures(TEX.getSlotCanvasesMap());
    } else if (typeof VIEW.updateTextures === 'function') {
      VIEW.updateTextures(el.texCanvas, el.texGlowCanvas);
    }
  }

  function syncTextureEngineSlots() {
    if (!TEX || !CORE || !CORE.project) return;
    if (typeof TEX.ensureSlots === 'function') {
      TEX.ensureSlots(CORE.project);
    }
    const slotId = ensureActiveSlot();
    if (typeof TEX.setActiveSlot === 'function') {
      TEX.setActiveSlot(slotId, CORE.project);
    }
    syncViewportTextures();
  }

  function renderUvOverlay() {
    if (!TEX || typeof TEX.renderUvOverlay !== 'function') return;
    const selCubeId = ui.selectedKind === 'cuboid' ? ui.selectedId : null;
    TEX.renderUvOverlay(CORE.project, selCubeId, ui.selectedFace);
  }

  function setActiveSlot(slotId, silent) {
    const slot = getSlotById(slotId);
    if (!slot) return;
    const changed = ui.activeSlotId !== slot.id;
    ui.activeSlotId = slot.id;
    if (TEX && typeof TEX.setActiveSlot === 'function') {
      TEX.setActiveSlot(slot.id, CORE.project);
    }
    if (!silent || changed) {
      renderTextureSlotsUI();
      updateTexSizeInfo();
      renderUvOverlay();
      syncViewportTextures();
    }
  }

  function setTexMode(mode) {
    ui.texMode = mode === 'paint' ? 'paint' : 'uv';
    if (el['tex-mode-switch']) {
      el['tex-mode-switch'].querySelectorAll('.tex-mode-btn').forEach((btn) => {
        btn.classList.toggle('active', btn.getAttribute('data-mode') === ui.texMode);
      });
    }
    if (el.uvOverlayCanvas) {
      el.uvOverlayCanvas.classList.toggle('paint-mode', ui.texMode === 'paint');
    }
    if (TEX) {
      if (typeof TEX.setMode === 'function') {
        TEX.setMode(ui.texMode);
      } else if (typeof TEX.setInteractionMode === 'function') {
        TEX.setInteractionMode(ui.texMode);
      }
    }
    renderUvOverlay();
  }

  function getSlotDataUrl(slotId, layer) {
    if (!TEX) return '';
    if (layer === 'glow') {
      if (typeof TEX.exportSlotGlowPng === 'function') return TEX.exportSlotGlowPng(slotId);
      if (typeof TEX.getSlotCanvasesMap === 'function') {
        const entry = TEX.getSlotCanvasesMap()[slotId];
        if (entry && entry.glowCanvas) return entry.glowCanvas.toDataURL('image/png');
      }
      return typeof TEX.exportGlowPng === 'function' ? TEX.exportGlowPng() : '';
    }
    if (typeof TEX.exportSlotAlbedoPng === 'function') return TEX.exportSlotAlbedoPng(slotId);
    if (typeof TEX.getSlotCanvasesMap === 'function') {
      const entry = TEX.getSlotCanvasesMap()[slotId];
      if (entry && entry.albedoCanvas) return entry.albedoCanvas.toDataURL('image/png');
    }
    return typeof TEX.exportAlbedoPng === 'function' ? TEX.exportAlbedoPng() : '';
  }

  function slotFilenameStem(slot) {
    const raw = (slot && (slot.filename || slot.name || slot.id)) || 'slot_base';
    return slugify(String(raw).replace(/\.png$/i, ''));
  }

  // ========================================================================
  // Selection Helpers
  // ========================================================================

  function getSelectedCuboid() {
    if (ui.selectedKind !== 'cuboid' || !ui.selectedId) return null;
    return CORE.project.cuboids.find((c) => c.id === ui.selectedId) || null;
  }

  function getSelectedPort() {
    if (ui.selectedKind !== 'port' || !ui.selectedId) return null;
    return CORE.project.ports.find((p) => p.id === ui.selectedId) || null;
  }

  function getSelectedBone() {
    if (ui.selectedKind !== 'bone' || !ui.selectedId) return null;
    return CORE.project.bones.find((b) => b.id === ui.selectedId) || null;
  }

  function ensureActiveBone() {
    const exists = CORE.project.bones.some((b) => b.id === ui.activeBoneId);
    if (!exists) {
      ui.activeBoneId = CORE.project.bones.length ? CORE.project.bones[0].id : null;
    }
  }

  function selectObject(kind, id) {
    ui.selectedKind = kind || null;
    ui.selectedId = id || null;

    if (kind === 'bone' && id) {
      ui.activeBoneId = id;
      const bone = getSelectedBone();
      if (bone) {
        const boneSlotId = getBoneSlotId(bone);
        if (boneSlotId && boneSlotId !== ui.activeSlotId) {
          setActiveSlot(boneSlotId, true);
        }
      }
    } else if (kind === 'cuboid' && id) {
      const cube = getSelectedCuboid();
      if (cube) {
        if (cube.boneId) ui.activeBoneId = cube.boneId;
        const effSlotId = getCuboidEffectiveSlotId(cube);
        if (effSlotId && effSlotId !== ui.activeSlotId) {
          setActiveSlot(effSlotId, true);
        }
      }
    }

    renderLeftSidebar();
    renderInspector();
    renderTextureSlotsUI();
    renderUvFields();
    renderUvOverlay();
    syncViewportScene();
  }

  // ========================================================================
  // UV Helpers (Bidirectional Inspector <-> Textures Tab <-> UV Overlay)
  // ========================================================================

  function readCuboidFaceUvRect(cube, face) {
    if (!cube || !cube.uv) return { u: 0, v: 0, w: 1, h: 1 };
    const key = (face && face !== 'all' && cube.uv[face]) ? face : 'north';
    const entry = cube.uv[key] || { uv: [0, 0], uv_size: [1, 1] };
    return {
      u: round2(Number(Array.isArray(entry.uv) ? entry.uv[0] : 0) || 0),
      v: round2(Number(Array.isArray(entry.uv) ? entry.uv[1] : 0) || 0),
      w: round2(Number(Array.isArray(entry.uv_size) ? entry.uv_size[0] : 1) || 1),
      h: round2(Number(Array.isArray(entry.uv_size) ? entry.uv_size[1] : 1) || 1)
    };
  }

  function renderUvFields() {
    const cube = getSelectedCuboid();
    const face = ui.selectedFace || 'all';

    if (el['insp-uv-face']) el['insp-uv-face'].value = face;
    if (el['tex-uv-face']) el['tex-uv-face'].value = face;

    const texUvInputs = [el['tex-uv-face'], el['tex-uv-u'], el['tex-uv-v'], el['tex-uv-w'], el['tex-uv-h']];
    texUvInputs.forEach((inp) => {
      if (inp) inp.disabled = !cube;
    });

    if (!cube) {
      ['tex-uv-u', 'tex-uv-v', 'tex-uv-w', 'tex-uv-h'].forEach((id) => {
        if (el[id]) el[id].value = '';
      });
      return;
    }

    const rect = readCuboidFaceUvRect(cube, face);
    if (el['insp-uv-u']) el['insp-uv-u'].value = String(rect.u);
    if (el['insp-uv-v']) el['insp-uv-v'].value = String(rect.v);
    if (el['insp-uv-w']) el['insp-uv-w'].value = String(rect.w);
    if (el['insp-uv-h']) el['insp-uv-h'].value = String(rect.h);

    if (el['tex-uv-u']) el['tex-uv-u'].value = String(rect.u);
    if (el['tex-uv-v']) el['tex-uv-v'].value = String(rect.v);
    if (el['tex-uv-w']) el['tex-uv-w'].value = String(rect.w);
    if (el['tex-uv-h']) el['tex-uv-h'].value = String(rect.h);
  }

  function setSelectedFace(face) {
    const valid = ['all', 'north', 'south', 'east', 'west', 'up', 'down'];
    ui.selectedFace = valid.includes(face) ? face : 'all';
    renderUvFields();
    renderUvOverlay();
  }

  function applyCuboidFaceUV(cuboidId, face, u, v, w, h) {
    const cube = CORE.project.cuboids.find((c) => c.id === cuboidId);
    if (!cube) return;

    const targetFace = face || ui.selectedFace || 'all';
    const uvPatch = {
      u: Math.max(0, round2(num(u, 0))),
      v: Math.max(0, round2(num(v, 0))),
      w: Math.max(1, round2(num(w, 1))),
      h: Math.max(1, round2(num(h, 1)))
    };

    ui.suppressCoreRender = true;
    if (typeof CORE.updateCuboidFaceUV === 'function') {
      CORE.updateCuboidFaceUV(cube.id, targetFace, uvPatch);
    } else if (cube.uv) {
      const faces = targetFace === 'all' ? (CORE.FACES || ['north', 'south', 'east', 'west', 'up', 'down']) : [targetFace];
      const patchUv = {};
      for (const f of faces) {
        patchUv[f] = { uv: [uvPatch.u, uvPatch.v], uv_size: [uvPatch.w, uvPatch.h] };
      }
      CORE.updateCuboid(cube.id, { uv: patchUv });
    }
    ui.suppressCoreRender = false;

    renderUvFields();
    renderUvOverlay();
    syncViewportScene();
  }

  function applyUvInputChange(prefix) {
    const cube = getSelectedCuboid();
    if (!cube) return;
    const u = Math.max(0, round2(num(el[`${prefix}-uv-u`].value, 0)));
    const v = Math.max(0, round2(num(el[`${prefix}-uv-v`].value, 0)));
    const w = Math.max(1, round2(num(el[`${prefix}-uv-w`].value, 1)));
    const h = Math.max(1, round2(num(el[`${prefix}-uv-h`].value, 1)));
    const cur = readCuboidFaceUvRect(cube, ui.selectedFace);
    if (cur.u === u && cur.v === v && cur.w === w && cur.h === h) return;
    recordHistoryDebounced('Правка UV', 650);
    applyCuboidFaceUV(cube.id, ui.selectedFace, u, v, w, h);
  }

  // ========================================================================
  // Undo / Redo History Controller (window.StudioHistory)
  // ========================================================================

  function isTextEditingTarget(target) {
    if (!target || !(target instanceof HTMLElement)) return false;
    if (target.isContentEditable) return true;
    const tag = target.tagName;
    if (tag === 'TEXTAREA' || tag === 'SELECT') return true;
    if (tag === 'INPUT') {
      const type = String(target.type || 'text').toLowerCase();
      if (type === 'range' || type === 'checkbox' || type === 'radio' || type === 'button' || type === 'color') {
        return false;
      }
      return true;
    }
    return false;
  }

  function recordHistorySnapshot(label) {
    if (ui.isHydrating || !HISTORY) return;
    if (typeof HISTORY.isRestoringState === 'function' && HISTORY.isRestoringState()) return;
    if (typeof HISTORY.pushSnapshot === 'function') {
      HISTORY.pushSnapshot(label || 'Изменение');
    }
  }

  function recordHistoryDebounced(label, windowMs) {
    if (ui.isHydrating || !HISTORY) return;
    if (typeof HISTORY.isRestoringState === 'function' && HISTORY.isRestoringState()) return;
    if (typeof HISTORY.pushDebounced === 'function') {
      HISTORY.pushDebounced(label || 'Правка параметров', windowMs !== undefined ? windowMs : 650);
    }
  }

  function clearHistorySafe() {
    if (HISTORY && typeof HISTORY.clear === 'function') {
      HISTORY.clear();
    }
    updateHistoryButtons();
  }

  function updateHistoryButtons(infoArg) {
    const info = infoArg || (HISTORY && typeof HISTORY.getInfo === 'function' ? HISTORY.getInfo() : null);
    const canUndo = Boolean(info && info.canUndo);
    const canRedo = Boolean(info && info.canRedo);
    const undoCount = (info && Number(info.undoCount)) || 0;
    const redoCount = (info && Number(info.redoCount)) || 0;
    const undoLabel = (info && info.undoLabel) || '';
    const redoLabel = (info && info.redoLabel) || '';

    const undoTitle = canUndo
      ? (undoLabel ? `Отменить: ${undoLabel} (${undoCount}) [Ctrl+Z]` : `Отменить (${undoCount}) [Ctrl+Z]`)
      : 'Отменить (Ctrl+Z)';
    const redoTitle = canRedo
      ? (redoLabel ? `Повторить: ${redoLabel} (${redoCount}) [Ctrl+Y]` : `Повторить (${redoCount}) [Ctrl+Y]`)
      : 'Повторить (Ctrl+Y)';

    const undoText = undoCount > 0 ? `↩ Отменить (${undoCount})` : '↩ Отменить';
    const redoText = redoCount > 0 ? `↪ Повторить (${redoCount})` : '↪ Повторить';

    ['btn-undo', 'btn-tex-undo'].forEach((id) => {
      const btn = el[id];
      if (!btn) return;
      btn.disabled = !canUndo;
      btn.title = undoTitle;
      btn.textContent = undoText;
      btn.classList.toggle('has-history', canUndo);
    });

    ['btn-redo', 'btn-tex-redo'].forEach((id) => {
      const btn = el[id];
      if (!btn) return;
      btn.disabled = !canRedo;
      btn.title = redoTitle;
      btn.textContent = redoText;
      btn.classList.toggle('has-history', canRedo);
    });
  }

  function captureHistoryState() {
    return {
      project: JSON.parse(JSON.stringify(CORE.project)),
      slots: (TEX && typeof TEX.captureSlotsSnapshot === 'function')
        ? TEX.captureSlotsSnapshot()
        : null,
      selectedKind: ui.selectedKind,
      selectedId: ui.selectedId,
      selectedBoneId: ui.selectedKind === 'bone' ? ui.selectedId : ui.activeBoneId,
      selectedCuboidId: ui.selectedKind === 'cuboid' ? ui.selectedId : null,
      selectedPortId: ui.selectedKind === 'port' ? ui.selectedId : null,
      activeBoneId: ui.activeBoneId,
      activeSlotId: (TEX && typeof TEX.getActiveSlotId === 'function' ? TEX.getActiveSlotId() : null) || ui.activeSlotId,
      selectedFace: ui.selectedFace
    };
  }

  function restoreHistoryState(snap) {
    if (!snap || !snap.project) return;

    ui.suppressCoreRender = true;
    try {
      if (typeof CORE.restoreProject === 'function') {
        CORE.restoreProject(snap.project);
      }
    } finally {
      ui.suppressCoreRender = false;
    }

    if (el['export-base-name']) {
      el['export-base-name'].value = CORE.project.name || 'base_core';
    }

    if (TEX && typeof TEX.ensureSlots === 'function') {
      TEX.ensureSlots(CORE.project);
    }
    if (snap.slots && TEX && typeof TEX.restoreSlotsSnapshot === 'function') {
      TEX.restoreSlotsSnapshot(snap.slots);
    }

    if (snap.activeBoneId && CORE.project.bones.some((b) => b.id === snap.activeBoneId)) {
      ui.activeBoneId = snap.activeBoneId;
    } else if (snap.selectedBoneId && CORE.project.bones.some((b) => b.id === snap.selectedBoneId)) {
      ui.activeBoneId = snap.selectedBoneId;
    } else {
      ui.activeBoneId = CORE.project.bones.length ? CORE.project.bones[0].id : null;
    }

    let nextKind = null;
    let nextId = null;
    if (snap.selectedCuboidId && CORE.project.cuboids.some((c) => c.id === snap.selectedCuboidId)) {
      nextKind = 'cuboid';
      nextId = snap.selectedCuboidId;
    } else if (snap.selectedPortId && CORE.project.ports.some((p) => p.id === snap.selectedPortId)) {
      nextKind = 'port';
      nextId = snap.selectedPortId;
    } else if (snap.selectedKind === 'bone' && snap.selectedId && CORE.project.bones.some((b) => b.id === snap.selectedId)) {
      nextKind = 'bone';
      nextId = snap.selectedId;
    } else if (snap.selectedKind === 'cuboid' && snap.selectedId && CORE.project.cuboids.some((c) => c.id === snap.selectedId)) {
      nextKind = 'cuboid';
      nextId = snap.selectedId;
    } else if (snap.selectedKind === 'port' && snap.selectedId && CORE.project.ports.some((p) => p.id === snap.selectedId)) {
      nextKind = 'port';
      nextId = snap.selectedId;
    }
    ui.selectedKind = nextKind;
    ui.selectedId = nextId;

    const validFaces = ['all', 'north', 'south', 'east', 'west', 'up', 'down'];
    if (snap.selectedFace && validFaces.includes(snap.selectedFace)) {
      ui.selectedFace = snap.selectedFace;
    }

    const slots = getTextureSlots();
    if (snap.activeSlotId && slots.some((s) => s.id === snap.activeSlotId)) {
      ui.activeSlotId = snap.activeSlotId;
    } else {
      ui.activeSlotId = slots[0].id;
    }

    if (TEX && typeof TEX.setActiveSlot === 'function') {
      TEX.setActiveSlot(ui.activeSlotId, CORE.project);
    }

    syncViewportTextures();
    syncViewportScene();
    renderUvOverlay();
    renderAll();

    if (PERSIST && typeof PERSIST.markDirty === 'function') {
      PERSIST.markDirty('history');
    }
  }

  function performUndo() {
    if (!HISTORY || typeof HISTORY.undo !== 'function') return;
    const entry = HISTORY.undo();
    if (entry) {
      const label = (typeof entry === 'object' && entry.label) ? `: ${entry.label}` : '';
      showToast(`Отменено${label}`, 'info');
    }
  }

  function performRedo() {
    if (!HISTORY || typeof HISTORY.redo !== 'function') return;
    const entry = HISTORY.redo();
    if (entry) {
      const label = (typeof entry === 'object' && entry.label) ? `: ${entry.label}` : '';
      showToast(`Повторено${label}`, 'info');
    }
  }

  function initHistoryManager() {
    if (!HISTORY || typeof HISTORY.init !== 'function') {
      updateHistoryButtons();
      return;
    }
    HISTORY.init({
      maxSteps: 40,
      capture: captureHistoryState,
      restore: restoreHistoryState,
      onChange: updateHistoryButtons
    });
    updateHistoryButtons();
  }

  // ========================================================================
  // Scene & UI Rendering
  // ========================================================================

  function syncViewportScene() {
    if (!VIEW) return;
    const selCubeId = ui.selectedKind === 'cuboid' ? ui.selectedId : null;
    VIEW.syncScene(CORE.project, CORE.tierVisibility, selCubeId);
  }

  function renderTopBarState() {
    const maxT = getHighestVisibleTier();
    ui.activeTier = maxT;

    const tierBtns = el['tier-buttons'].querySelectorAll('.tier-btn');
    tierBtns.forEach((btn) => {
      const t = parseInt(btn.getAttribute('data-tier'), 10);
      btn.classList.toggle('active', Boolean(CORE.tierVisibility[t]));
    });

    el['tier-slider'].value = String(maxT);
    el['tier-readout'].textContent = `T0→T${maxT}`;
    el['hud-tier'].textContent = `T0–T${maxT}`;

    const gridBtns = el['grid-buttons'].querySelectorAll('.grid-btn');
    gridBtns.forEach((btn) => {
      btn.classList.toggle('active', btn.getAttribute('data-grid') === ui.gridKey);
    });
    el['hud-grid'].textContent = GRID_LABELS[ui.gridKey] || '1×1×1';
  }

  function renderHud() {
    const p = CORE.project;
    el['model-id-badge'].textContent = p.name || 'base_core';
    el['hud-cubes'].textContent = String(p.cuboids.length);
    el['hud-ports'].textContent = String(p.ports.length);

    let selText = 'Не выбрано';
    if (ui.selectedKind === 'cuboid') {
      const c = getSelectedCuboid();
      if (c) {
        const s = getSlotById(getCuboidEffectiveSlotId(c));
        selText = `Кубоид: ${c.name} (T${c.tier} · ${s.name})`;
      }
    } else if (ui.selectedKind === 'port') {
      const pt = getSelectedPort();
      if (pt) selText = `Порт: ${pt.name} [${pt.kind}]`;
    } else if (ui.selectedKind === 'bone') {
      const b = getSelectedBone();
      if (b) {
        const s = getSlotById(getBoneSlotId(b));
        selText = `Кость: ${b.name} (T${b.tier} · ${s.name})`;
      }
    }
    el['hud-selection'].textContent = selText;
  }

  function renderLeftSidebar() {
    ensureActiveBone();
    const p = CORE.project;

    // 1. Bones Tree
    el['bones-count'].textContent = String(p.bones.length);
    const boneTree = el['bone-tree'];
    boneTree.innerHTML = '';

    if (!p.bones.length) {
      boneTree.innerHTML = '<div class="empty-hint">Нет костей. Нажмите «+ Кость».</div>';
    } else {
      for (const bone of p.bones) {
        const count = p.cuboids.filter((c) => c.boneId === bone.id).length;
        const boneSlot = getSlotById(getBoneSlotId(bone));
        const row = document.createElement('div');
        row.className = 'tree-item';
        if (ui.selectedKind === 'bone' && ui.selectedId === bone.id) {
          row.classList.add('selected');
        } else if (ui.activeBoneId === bone.id) {
          row.style.borderColor = 'rgba(56, 189, 248, 0.25)';
        }
        if (bone.visible === false) row.classList.add('hidden-bone');

        const eyeBtn = document.createElement('button');
        eyeBtn.type = 'button';
        eyeBtn.className = `eye-btn${bone.visible === false ? ' off' : ''}`;
        eyeBtn.title = bone.visible === false ? 'Показать кость' : 'Скрыть кость';
        eyeBtn.textContent = bone.visible === false ? '◌' : '👁';
        eyeBtn.addEventListener('click', (e) => {
          e.stopPropagation();
          recordHistorySnapshot(`Видимость кости: ${bone.name}`);
          bone.visible = bone.visible === false;
          CORE.emit('bone:visibility');
        });

        const main = document.createElement('div');
        main.className = 'tree-item-main';
        const name = document.createElement('div');
        name.className = 'tree-item-name';
        name.textContent = bone.parent ? `└ ${bone.name}` : bone.name;
        const meta = document.createElement('div');
        meta.className = 'tree-item-meta';
        meta.textContent = `куб: ${count} · ${boneSlot.name}`;
        main.appendChild(name);
        main.appendChild(meta);

        const chip = document.createElement('span');
        chip.className = `tier-chip${bone.tier >= 5 ? ' t5' : (bone.tier >= 4 ? ' t4' : '')}`;
        chip.textContent = `T${bone.tier}`;

        row.appendChild(eyeBtn);
        row.appendChild(main);
        row.appendChild(chip);

        row.addEventListener('click', () => {
          selectObject('bone', bone.id);
        });
        boneTree.appendChild(row);
      }
    }

    // 2. Cuboids under active bone
    const activeBone = p.bones.find((b) => b.id === ui.activeBoneId) || null;
    const boneCuboids = activeBone ? p.cuboids.filter((c) => c.boneId === activeBone.id) : p.cuboids;
    el['cuboids-count'].textContent = String(boneCuboids.length);
    el['active-bone-label'].textContent = activeBone ? activeBone.name : 'все';

    const cubeList = el['cuboid-list'];
    cubeList.innerHTML = '';

    if (!boneCuboids.length) {
      cubeList.innerHTML = '<div class="empty-hint">В этой кости пока нет кубоидов.</div>';
    } else {
      for (const cube of boneCuboids) {
        const row = document.createElement('div');
        row.className = 'tree-item';
        if (ui.selectedKind === 'cuboid' && ui.selectedId === cube.id) {
          row.classList.add('selected');
        }

        const slotSuffix = cube.textureSlotId ? ` · [${getSlotById(cube.textureSlotId).name}]` : '';
        const main = document.createElement('div');
        main.className = 'tree-item-main';
        const name = document.createElement('div');
        name.className = 'tree-item-name';
        name.textContent = cube.name;
        const meta = document.createElement('div');
        meta.className = 'tree-item-meta';
        meta.textContent = `${cube.size[0]}×${cube.size[1]}×${cube.size[2]} · ${cube.material}${slotSuffix}`;
        main.appendChild(name);
        main.appendChild(meta);

        const chip = document.createElement('span');
        chip.className = `tier-chip${cube.tier >= 5 ? ' t5' : (cube.tier >= 4 ? ' t4' : '')}`;
        chip.textContent = `T${cube.tier}`;

        row.appendChild(main);
        row.appendChild(chip);

        row.addEventListener('click', () => {
          selectObject('cuboid', cube.id);
        });
        cubeList.appendChild(row);
      }
    }

    // 3. Ports List
    el['ports-count'].textContent = String(p.ports.length);
    const portList = el['port-list'];
    portList.innerHTML = '';

    if (!p.ports.length) {
      portList.innerHTML = '<div class="empty-hint">Порты не заданы. Нажмите «+ Порт».</div>';
    } else {
      for (const port of p.ports) {
        const row = document.createElement('div');
        row.className = 'tree-item';
        if (ui.selectedKind === 'port' && ui.selectedId === port.id) {
          row.classList.add('selected');
        }

        const dot = document.createElement('span');
        dot.className = 'port-dot';
        dot.setAttribute('data-type', port.kind);

        const main = document.createElement('div');
        main.className = 'tree-item-main';
        const name = document.createElement('div');
        name.className = 'tree-item-name';
        name.textContent = port.name;
        const meta = document.createElement('div');
        meta.className = 'tree-item-meta';
        meta.textContent = `${port.dir} · [${port.pos[0]}, ${port.pos[1]}, ${port.pos[2]}]`;
        main.appendChild(name);
        main.appendChild(meta);

        const badge = document.createElement('span');
        badge.className = `port-type-badge ${port.kind}`;
        badge.textContent = port.kind;

        row.appendChild(dot);
        row.appendChild(main);
        row.appendChild(badge);

        row.addEventListener('click', () => {
          selectObject('port', port.id);
        });
        portList.appendChild(row);
      }
    }

    renderHud();
  }

  function populateBoneSelect(selectedBoneId) {
    const sel = el['insp-bone'];
    sel.innerHTML = '';
    for (const bone of CORE.project.bones) {
      const opt = document.createElement('option');
      opt.value = bone.id;
      opt.textContent = `${bone.name} (T${bone.tier})`;
      if (bone.id === selectedBoneId) opt.selected = true;
      sel.appendChild(opt);
    }
  }

  function populateInspectorSlotSelect(mode, selectedValue, inheritedSlotName) {
    const sel = el['insp-tex-slot'];
    if (!sel) return;
    const slots = getTextureSlots();
    sel.innerHTML = '';

    if (mode === 'cuboid') {
      const inheritOpt = document.createElement('option');
      inheritOpt.value = '';
      inheritOpt.textContent = inheritedSlotName
        ? `(Наследовать от кости: ${inheritedSlotName})`
        : '(Наследовать от кости)';
      if (!selectedValue) inheritOpt.selected = true;
      sel.appendChild(inheritOpt);
    }

    for (const slot of slots) {
      const opt = document.createElement('option');
      opt.value = slot.id;
      opt.textContent = `${slot.name} (${slot.width}×${slot.height})`;
      if (selectedValue === slot.id) opt.selected = true;
      sel.appendChild(opt);
    }
  }

  function applyStepToInputs() {
    const step = String(ui.coordStep);
    ['insp-ox', 'insp-oy', 'insp-oz', 'insp-sw', 'insp-sh', 'insp-sd', 'insp-px', 'insp-py', 'insp-pz']
      .forEach((id) => {
        if (el[id]) el[id].step = step;
      });
    el['step-toggle'].querySelectorAll('.step-btn').forEach((btn) => {
      btn.classList.toggle('active', num(btn.getAttribute('data-step')) === ui.coordStep);
    });
  }

  function renderMaterialChips(mat) {
    el['material-chips'].querySelectorAll('.material-chip').forEach((chip) => {
      chip.classList.toggle('active', chip.getAttribute('data-mat') === mat);
    });
  }

  function renderInspector() {
    const empty = el['inspector-empty'];
    const content = el['inspector-content'];

    const cube = getSelectedCuboid();
    const port = getSelectedPort();
    const bone = getSelectedBone();

    if (!cube && !port && !bone) {
      empty.classList.remove('hidden');
      content.classList.add('hidden');
      renderUvFields();
      return;
    }

    empty.classList.add('hidden');
    content.classList.remove('hidden');
    applyStepToInputs();

    const isCube = Boolean(cube);
    const isPort = Boolean(port);
    const isBone = Boolean(bone);

    el['insp-kind-badge'].textContent = isCube ? 'CUBOID' : (isPort ? 'PORT' : 'BONE');
    el['insp-bone'].disabled = !isCube;
    el['insp-port-type-wrap'].classList.toggle('hidden', !isPort);
    el['insp-port-face-wrap'].classList.toggle('hidden', !isPort);
    el['insp-size-group'].classList.toggle('hidden', !isCube);
    el['insp-inflate-group'].classList.toggle('hidden', !isCube);
    el['insp-material-group'].classList.toggle('hidden', isPort);
    el['insp-tex-slot-wrap'].classList.toggle('hidden', isPort);
    el['insp-material-preset-wrap'].classList.toggle('hidden', !isCube);
    el['insp-uv-group'].classList.toggle('hidden', !isCube);
    el['insp-transform-group'].classList.toggle('hidden', isPort);
    el['btn-duplicate-selected'].disabled = isBone;

    if (isCube) {
      populateBoneSelect(cube.boneId);
      const parentBone = CORE.project.bones.find((b) => b.id === cube.boneId);
      const inheritedSlot = getSlotById(getBoneSlotId(parentBone));
      populateInspectorSlotSelect('cuboid', cube.textureSlotId || '', inheritedSlot ? inheritedSlot.name : '');

      el['insp-name'].value = cube.name || '';
      el['insp-tier'].value = String(cube.tier);
      el['insp-ox'].value = String(cube.origin[0]);
      el['insp-oy'].value = String(cube.origin[1]);
      el['insp-oz'].value = String(cube.origin[2]);
      el['insp-sw'].value = String(cube.size[0]);
      el['insp-sh'].value = String(cube.size[1]);
      el['insp-sd'].value = String(cube.size[2]);
      el['insp-inflate'].value = String(cube.inflate || 0);
      el['insp-rx'].value = String(cube.rotation[0]);
      el['insp-ry'].value = String(cube.rotation[1]);
      el['insp-rz'].value = String(cube.rotation[2]);
      el['insp-px'].value = String(cube.pivot[0]);
      el['insp-py'].value = String(cube.pivot[1]);
      el['insp-pz'].value = String(cube.pivot[2]);
      el['insp-material'].value = cube.material || 'titanium';
      renderMaterialChips(cube.material || 'titanium');
      renderUvFields();
    } else if (isPort) {
      populateBoneSelect('ports');
      el['insp-name'].value = port.name || '';
      el['insp-tier'].value = String(port.tier);
      el['insp-port-type'].value = port.kind || 'FE_IN';
      el['insp-port-face'].value = port.dir || 'north';
      el['insp-ox'].value = String(port.pos[0]);
      el['insp-oy'].value = String(port.pos[1]);
      el['insp-oz'].value = String(port.pos[2]);
      renderUvFields();
    } else if (isBone) {
      populateBoneSelect(bone.parent || '');
      populateInspectorSlotSelect('bone', getBoneSlotId(bone), '');
      el['insp-name'].value = bone.name || '';
      el['insp-tier'].value = String(bone.tier);
      el['insp-ox'].value = String(bone.pivot[0]);
      el['insp-oy'].value = String(bone.pivot[1]);
      el['insp-oz'].value = String(bone.pivot[2]);
      el['insp-rx'].value = String(bone.rotation[0]);
      el['insp-ry'].value = String(bone.rotation[1]);
      el['insp-rz'].value = String(bone.rotation[2]);
      el['insp-px'].value = String(bone.pivot[0]);
      el['insp-py'].value = String(bone.pivot[1]);
      el['insp-pz'].value = String(bone.pivot[2]);
      renderUvFields();
    }
  }

  function renderTextureSlotsUI() {
    const slots = getTextureSlots();
    const activeId = ensureActiveSlot();
    const activeSlot = getSlotById(activeId);

    // 1. Chips
    const list = el['tex-slot-list'];
    if (list) {
      list.innerHTML = '';
      for (const slot of slots) {
        const chip = document.createElement('button');
        chip.type = 'button';
        chip.className = `slot-chip${slot.id === activeId ? ' active' : ''}`;
        chip.title = `${slot.filename} (${slot.width}×${slot.height})`;

        const dot = document.createElement('span');
        dot.className = 'slot-chip-dot';
        const label = document.createElement('span');
        label.textContent = `${slot.name} ${slot.width}×${slot.height}`;

        chip.appendChild(dot);
        chip.appendChild(label);
        chip.addEventListener('click', () => {
          setActiveSlot(slot.id, false);
        });
        list.appendChild(chip);
      }
    }

    // 2. Dropdown
    const sel = el['tex-slot-select'];
    if (sel) {
      sel.innerHTML = '';
      for (const slot of slots) {
        const opt = document.createElement('option');
        opt.value = slot.id;
        opt.textContent = `${slot.name} — ${slot.filename} (${slot.width}×${slot.height})`;
        if (slot.id === activeId) opt.selected = true;
        sel.appendChild(opt);
      }
    }

    // 3. Meta readout & button states
    const usedCount = CORE.project.cuboids.filter((c) => getCuboidEffectiveSlotId(c) === activeSlot.id).length;
    if (el['tex-slot-meta']) {
      const glowTag = activeSlot.hasGlow ? ' · Glowmask' : '';
      el['tex-slot-meta'].textContent = `${activeSlot.filename} · ${activeSlot.width}×${activeSlot.height}${glowTag} · куб: ${usedCount}`;
    }
    if (el['btn-del-slot']) {
      el['btn-del-slot'].disabled = slots.length <= 1;
    }
    if (el['btn-assign-slot-bone']) {
      const targetBone = getSelectedBone() || CORE.project.bones.find((b) => b.id === ui.activeBoneId);
      el['btn-assign-slot-bone'].disabled = !targetBone;
    }
    if (el['btn-assign-slot-cuboid']) {
      el['btn-assign-slot-cuboid'].disabled = !getSelectedCuboid();
    }
  }

  function renderJavaPreview() {
    const combined = CORE.generateJavaSkeleton(getHighestVisibleTier());
    const split = splitJavaSkeleton(combined);
    const area = el['java-preview-area'];
    if (area) {
      area.value = ui.javaTab === 'renderer' ? split.renderer : split.model;
    }
    el['java-tabs'].querySelectorAll('button[data-java]').forEach((btn) => {
      btn.classList.toggle('active', btn.getAttribute('data-java') === ui.javaTab);
    });
    if (!el['java-modal'].classList.contains('hidden')) {
      const baseClass = toPascalCase(getExportBaseName());
      const isRenderer = ui.modalJavaTab === 'renderer';
      el['modal-tab-model'].classList.toggle('active', !isRenderer);
      el['modal-tab-renderer'].classList.toggle('active', isRenderer);
      el['modal-java-filename'].textContent = `${baseClass}${isRenderer ? 'Renderer' : 'Model'}.java.txt`;
      el['modal-java-textarea'].value = isRenderer ? split.renderer : split.model;
    }
  }

  function updateTexSizeInfo() {
    const slot = getActiveSlot();
    const w = (el.texCanvas && el.texCanvas.width) || (slot ? slot.width : 128);
    const h = (el.texCanvas && el.texCanvas.height) || (slot ? slot.height : 128);
    const slotTag = slot ? `${slot.name} · ` : '';
    el['tex-size-info'].textContent = `${slotTag}${w}×${h} px (${ui.texLayer === 'glow' ? 'Glowmask' : 'Albedo'})`;
  }

  function renderAll() {
    syncTextureEngineSlots();
    renderTopBarState();
    renderLeftSidebar();
    renderInspector();
    renderTextureSlotsUI();
    renderUvFields();
    renderUvOverlay();
    renderJavaPreview();
    updateTexSizeInfo();
    syncViewportScene();
  }

  // ========================================================================
  // Inspector Live Mutations
  // ========================================================================

  function vec3Equal(a, b) {
    return Array.isArray(a) && Array.isArray(b) && a[0] === b[0] && a[1] === b[1] && a[2] === b[2];
  }

  function applyInspectorChange(triggerMaterialPaint, historyMode, historyLabel) {
    const cube = getSelectedCuboid();
    const port = getSelectedPort();
    const bone = getSelectedBone();
    const mode = historyMode === undefined ? 'debounced' : historyMode;

    if (cube) {
      const patch = {
        name: el['insp-name'].value.trim() || cube.name,
        boneId: el['insp-bone'].value || cube.boneId,
        tier: clamp(parseInt(el['insp-tier'].value, 10) || 0, 0, 5),
        origin: [num(el['insp-ox'].value), num(el['insp-oy'].value), num(el['insp-oz'].value)],
        size: [
          Math.max(0.1, num(el['insp-sw'].value, 1)),
          Math.max(0.1, num(el['insp-sh'].value, 1)),
          Math.max(0.1, num(el['insp-sd'].value, 1))
        ],
        inflate: num(el['insp-inflate'].value, 0),
        rotation: [num(el['insp-rx'].value), num(el['insp-ry'].value), num(el['insp-rz'].value)],
        pivot: [num(el['insp-px'].value), num(el['insp-py'].value), num(el['insp-pz'].value)],
        material: el['insp-material'].value || cube.material
      };

      const changed = (
        patch.name !== cube.name ||
        patch.boneId !== cube.boneId ||
        patch.tier !== cube.tier ||
        !vec3Equal(patch.origin, cube.origin) ||
        !vec3Equal(patch.size, cube.size) ||
        patch.inflate !== (cube.inflate || 0) ||
        !vec3Equal(patch.rotation, cube.rotation) ||
        !vec3Equal(patch.pivot, cube.pivot) ||
        patch.material !== cube.material
      );
      if (!changed && !triggerMaterialPaint) return;

      if (mode === 'snapshot') {
        recordHistorySnapshot(historyLabel || `Правка кубоида: ${cube.name}`);
      } else if (mode === 'debounced') {
        recordHistoryDebounced(historyLabel || `Правка кубоида: ${cube.name}`, 650);
      }

      ui.activeBoneId = patch.boneId;
      ui.suppressCoreRender = true;
      CORE.updateCuboid(cube.id, patch);
      ui.suppressCoreRender = false;
      renderMaterialChips(patch.material);

      if (triggerMaterialPaint && TEX) {
        const effSlotId = getCuboidEffectiveSlotId(cube);
        if (typeof TEX.setActiveSlot === 'function') {
          setActiveSlot(effSlotId, true);
        }
        TEX.applyMaterialPreset(cube, patch.material, false, CORE.project);
        syncViewportTextures();
      }

      renderLeftSidebar();
      renderUvFields();
      renderUvOverlay();
      renderJavaPreview();
      syncViewportScene();
      return;
    }

    if (port) {
      const nextName = el['insp-name'].value.trim() || port.name;
      const nextKind = el['insp-port-type'].value || port.kind;
      const nextDir = el['insp-port-face'].value || port.dir;
      const nextTier = clamp(parseInt(el['insp-tier'].value, 10) || 0, 0, 5);
      const nextPos = [
        round2(num(el['insp-ox'].value)),
        round2(num(el['insp-oy'].value)),
        round2(num(el['insp-oz'].value))
      ];
      const changed = (
        nextName !== port.name ||
        nextKind !== port.kind ||
        nextDir !== port.dir ||
        nextTier !== port.tier ||
        !vec3Equal(nextPos, port.pos)
      );
      if (!changed) return;

      if (mode === 'snapshot') {
        recordHistorySnapshot(historyLabel || `Правка порта: ${port.name}`);
      } else if (mode === 'debounced') {
        recordHistoryDebounced(historyLabel || `Правка порта: ${port.name}`, 650);
      }

      port.name = nextName;
      port.kind = nextKind;
      port.dir = nextDir;
      port.tier = nextTier;
      port.pos = nextPos;
      ui.suppressCoreRender = true;
      CORE.emit('port:update');
      ui.suppressCoreRender = false;
      renderLeftSidebar();
      renderJavaPreview();
      syncViewportScene();
      return;
    }

    if (bone) {
      const nextName = el['insp-name'].value.trim() || bone.name;
      const nextTier = clamp(parseInt(el['insp-tier'].value, 10) || 0, 0, 5);
      const nextPivot = [
        round2(num(el['insp-px'].value)),
        round2(num(el['insp-py'].value)),
        round2(num(el['insp-pz'].value))
      ];
      const nextRot = [
        round2(num(el['insp-rx'].value)),
        round2(num(el['insp-ry'].value)),
        round2(num(el['insp-rz'].value))
      ];
      const changed = (
        nextName !== bone.name ||
        nextTier !== bone.tier ||
        !vec3Equal(nextPivot, bone.pivot) ||
        !vec3Equal(nextRot, bone.rotation)
      );
      if (!changed) return;

      if (mode === 'snapshot') {
        recordHistorySnapshot(historyLabel || `Правка кости: ${bone.name}`);
      } else if (mode === 'debounced') {
        recordHistoryDebounced(historyLabel || `Правка кости: ${bone.name}`, 650);
      }

      bone.name = nextName;
      bone.tier = nextTier;
      bone.pivot = nextPivot;
      el['insp-ox'].value = String(bone.pivot[0]);
      el['insp-oy'].value = String(bone.pivot[1]);
      el['insp-oz'].value = String(bone.pivot[2]);
      bone.rotation = nextRot;
      ui.suppressCoreRender = true;
      CORE.emit('bone:update');
      ui.suppressCoreRender = false;
      renderLeftSidebar();
      renderJavaPreview();
      syncViewportScene();
    }
  }

  function applyInspectorSlotChange() {
    const slotVal = el['insp-tex-slot'].value;
    const bone = getSelectedBone();
    const cube = getSelectedCuboid();

    if (bone) {
      recordHistorySnapshot(`Слот кости: ${bone.name}`);
      if (typeof CORE.assignBoneTextureSlot === 'function') {
        CORE.assignBoneTextureSlot(bone.id, slotVal);
      } else {
        bone.textureSlotId = slotVal;
        CORE.emit('bone:slot');
      }
      setActiveSlot(getBoneSlotId(bone), true);
      showToast(`Кости ${bone.name} назначен слот ${getSlotById(getBoneSlotId(bone)).name}`, 'info');
      return;
    }

    if (cube) {
      recordHistorySnapshot(`Слот кубоида: ${cube.name}`);
      const explicitSlotId = slotVal || null;
      if (typeof CORE.assignCuboidTextureSlot === 'function') {
        CORE.assignCuboidTextureSlot(cube.id, explicitSlotId);
      } else {
        cube.textureSlotId = explicitSlotId;
        CORE.emit('cuboid:slot');
      }
      const effSlot = getSlotById(getCuboidEffectiveSlotId(cube));
      setActiveSlot(effSlot.id, true);
      showToast(
        explicitSlotId
          ? `Кубоиду ${cube.name} назначен слот ${effSlot.name}`
          : `Кубоид ${cube.name} наследует слот кости (${effSlot.name})`,
        'info'
      );
    }
  }

  // ========================================================================
  // Backend API Calls (/api/geos, /api/geo, /api/textures, /api/export)
  // ========================================================================

  async function fetchModGeos() {
    const sel = el['mod-geos-select'];
    sel.innerHTML = '<option value="">Загрузка списка...</option>';
    try {
      const res = await fetch('/api/geos');
      if (!res.ok) throw new Error(`HTTP ${res.status}`);
      const data = await res.json();
      const files = Array.isArray(data.files) ? data.files : [];
      sel.innerHTML = '<option value="">— выберите .geo.json из assets/basenexus —</option>';
      for (const f of files) {
        const opt = document.createElement('option');
        opt.value = f.path;
        opt.textContent = `[${f.category}] ${f.name}`;
        sel.appendChild(opt);
      }
      if (!files.length) {
        sel.innerHTML = '<option value="">(файлы .geo.json не найдены)</option>';
      }
    } catch (err) {
      sel.innerHTML = '<option value="">(ошибка подключения к /api/geos)</option>';
      showToast(`Не удалось загрузить список геометрии: ${err.message}`, 'warn');
    }
  }

  async function fetchModTextures() {
    const sel = el['mod-textures-select'];
    sel.innerHTML = '<option value="">Загрузка списка...</option>';
    try {
      const res = await fetch('/api/textures');
      if (!res.ok) throw new Error(`HTTP ${res.status}`);
      const data = await res.json();
      const files = Array.isArray(data.files) ? data.files : [];
      sel.innerHTML = '<option value="">— выберите PNG из assets/basenexus —</option>';
      for (const f of files) {
        const opt = document.createElement('option');
        opt.value = f.assetPath;
        opt.textContent = `[${f.category}] ${f.name}`;
        sel.appendChild(opt);
      }
      if (!files.length) {
        sel.innerHTML = '<option value="">(PNG файлы не найдены)</option>';
      }
    } catch (err) {
      sel.innerHTML = '<option value="">(ошибка подключения к /api/textures)</option>';
      showToast(`Не удалось загрузить список текстур: ${err.message}`, 'warn');
    }
  }

  async function loadGeoFromObject(geoObj, labelName) {
    recordHistorySnapshot(`Импорт .geo.json: ${labelName || 'model'}`);
    CORE.importGeoJson(geoObj, labelName);
    if (el['export-base-name']) {
      el['export-base-name'].value = CORE.project.name;
    }
    if (typeof TEX.ensureSlots === 'function') {
      TEX.ensureSlots(CORE.project);
    } else {
      TEX.resizeAtlas(CORE.project.textureWidth || 128, CORE.project.textureHeight || 128, true);
    }
    TEX.paintAllFromMaterials(CORE.project);

    const slots = getTextureSlots();
    ui.activeSlotId = slots[0].id;
    ui.activeBoneId = CORE.project.bones.length ? CORE.project.bones[0].id : null;
    ui.selectedKind = CORE.project.cuboids.length ? 'cuboid' : null;
    ui.selectedId = CORE.project.cuboids.length ? CORE.project.cuboids[0].id : null;
    if (ui.selectedKind === 'cuboid') {
      const cube = getSelectedCuboid();
      if (cube) ui.activeSlotId = getCuboidEffectiveSlotId(cube);
    }

    renderAll();
    VIEW.resetCamera();
    showToast(`Загружена модель: ${CORE.project.name} (${CORE.project.cuboids.length} кубоидов, слотов: ${slots.length})`, 'success');
  }

  async function postExport(filename, content, encoding) {
    const body = { filename, content };
    if (encoding) body.encoding = encoding;
    const res = await fetch('/api/export', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(body)
    });
    const data = await res.json().catch(() => ({}));
    if (!res.ok || !data.ok) {
      throw new Error(data.error || `HTTP ${res.status}`);
    }
    return data;
  }

  // ========================================================================
  // Export Builders (Separate Slots Mode vs. Stitched Atlas Mode)
  // ========================================================================

  function buildStitchedBundle(maxTier) {
    const res = CORE.exportGeoJson(maxTier, { stitchAtlas: true, returnStitchInfo: true });
    const geo = (res && res.geo) ? res.geo : res;
    const stitchedLayout = (res && res.stitchedLayout) ? res.stitchedLayout : null;

    let albedoDataUrl = '';
    let glowDataUrl = '';
    if (stitchedLayout && TEX && typeof TEX.buildStitchedAtlas === 'function') {
      const built = TEX.buildStitchedAtlas(stitchedLayout) || {};
      albedoDataUrl = built.albedoDataUrl || '';
      glowDataUrl = built.glowDataUrl || '';
    } else {
      albedoDataUrl = TEX.exportAlbedoPng();
      glowDataUrl = TEX.exportGlowPng();
    }

    return { geo, stitchedLayout, albedoDataUrl, glowDataUrl };
  }

  function buildSeparateBundle(maxTier) {
    const geo = CORE.exportGeoJson(maxTier, { stitchAtlas: false });
    const manifest = typeof CORE.exportProjectManifest === 'function'
      ? CORE.exportProjectManifest()
      : TEX.exportUvJson(CORE.project);

    const slotFiles = [];
    const slots = getTextureSlots();
    for (const slot of slots) {
      const stem = slotFilenameStem(slot);
      const albedoDataUrl = getSlotDataUrl(slot.id, 'albedo');
      const glowDataUrl = slot.hasGlow ? getSlotDataUrl(slot.id, 'glow') : '';
      slotFiles.push({
        slot,
        stem,
        albedoFilename: `${stem}.png`,
        albedoDataUrl,
        glowFilename: slot.hasGlow ? `${stem}_glowmask.png` : null,
        glowDataUrl
      });
    }

    return { geo, manifest, slotFiles };
  }

  async function postManifestToExports(slug, manifest) {
    try {
      return await postExport(`${slug}.slots.json`, manifest);
    } catch (_) {
      // Fallback when backend only whitelists .uv.json suffix
      return await postExport(`${slug}_slots.uv.json`, manifest);
    }
  }

  async function saveBundleToExports() {
    const slug = getExportBaseName();
    const maxTier = getHighestVisibleTier();
    const classBase = toPascalCase(slug);
    const javaText = CORE.generateJavaSkeleton(maxTier);
    const stitched = isStitchExportEnabled();

    try {
      if (stitched) {
        const bundle = buildStitchedBundle(maxTier);
        const tasks = [
          postExport(`${slug}_t${maxTier}_stitched.geo.json`, bundle.geo),
          postExport(`${slug}_stitched.png`, bundle.albedoDataUrl),
          postExport(`${slug}_t${maxTier}_stitched.uv.json`, bundle.stitchedLayout || TEX.exportUvJson(CORE.project)),
          postExport(`${classBase}.java.txt`, javaText)
        ];
        if (bundle.glowDataUrl) {
          tasks.push(postExport(`${slug}_stitched_glowmask.png`, bundle.glowDataUrl));
        }
        const results = await Promise.all(tasks);
        showToast(`Склеено и сохранено ${results.length} файлов в tools/studio/exports/ (${slug}_stitched.*)`, 'success');
      } else {
        const bundle = buildSeparateBundle(maxTier);
        const tasks = [
          postExport(`${slug}_t${maxTier}.geo.json`, bundle.geo),
          postManifestToExports(slug, bundle.manifest),
          postExport(`${classBase}.java.txt`, javaText)
        ];
        for (const sf of bundle.slotFiles) {
          if (sf.albedoDataUrl) {
            tasks.push(postExport(sf.albedoFilename, sf.albedoDataUrl));
          }
          if (sf.glowFilename && sf.glowDataUrl) {
            tasks.push(postExport(sf.glowFilename, sf.glowDataUrl));
          }
        }
        const results = await Promise.all(tasks);
        showToast(`Сохранено ${results.length} раздельных файлов в tools/studio/exports/ (${bundle.slotFiles.length} слот.)`, 'success');
      }
    } catch (err) {
      showToast(`Ошибка сохранения в exports/: ${err.message}`, 'error');
    }
  }

  async function saveActiveJavaToExports(isModal) {
    const slug = getExportBaseName();
    const classBase = toPascalCase(slug);
    const tab = isModal ? ui.modalJavaTab : ui.javaTab;
    const combined = CORE.generateJavaSkeleton(getHighestVisibleTier());
    const split = splitJavaSkeleton(combined);
    const filename = `${classBase}${tab === 'renderer' ? 'Renderer' : 'Model'}.java.txt`;
    const code = tab === 'renderer' ? split.renderer : split.model;
    try {
      const res = await postExport(filename, code);
      showToast(`Сохранено: ${res.savedPath}`, 'success');
    } catch (err) {
      showToast(`Ошибка сохранения Java: ${err.message}`, 'error');
    }
  }

  // ========================================================================
  // Texture Helpers
  // ========================================================================

  function setTextureLayer(layer) {
    const normalized = layer === 'glow' || layer === 'glowmask' ? 'glow' : 'albedo';
    ui.texLayer = normalized;
    TEX.setLayer(normalized);

    el.texCanvas.classList.toggle('hidden', normalized !== 'albedo');
    el.texGlowCanvas.classList.toggle('hidden', normalized !== 'glow');

    el['tex-layer-switch'].querySelectorAll('.tex-layer-btn').forEach((btn) => {
      const btnLayer = btn.getAttribute('data-layer') === 'glowmask' ? 'glow' : 'albedo';
      btn.classList.toggle('active', btnLayer === normalized);
    });
    updateTexSizeInfo();
  }

  function setTextureColor(hex) {
    const clean = String(hex || '#38bdf8').toUpperCase();
    el['tex-color-picker'].value = clean;
    TEX.setColor(clean);
    el['tex-swatches'].querySelectorAll('.swatch-btn').forEach((sw) => {
      sw.classList.toggle('active', String(sw.getAttribute('data-color')).toUpperCase() === clean);
    });
  }

  async function importPngFile(file, targetCuboidId, faceName, explicitSlotId) {
    if (!file) return;
    try {
      let targetSlotId = explicitSlotId || ui.activeSlotId;
      if (targetCuboidId) {
        const cube = CORE.project.cuboids.find((c) => c.id === targetCuboidId);
        if (cube) {
          targetSlotId = getCuboidEffectiveSlotId(cube);
          setActiveSlot(targetSlotId, true);
        }
      } else if (targetSlotId) {
        setActiveSlot(targetSlotId, true);
      }

      const fitMode = (el['slot-png-fit-mode'] && el['slot-png-fit-mode'].value) || 'fit_slot';
      recordHistorySnapshot(
        targetCuboidId && faceName
          ? `PNG на грань ${faceName}: ${file.name}`
          : `Замена PNG: ${file.name}`
      );

      const ok = typeof TEX.loadPngIntoSlot === 'function'
        ? await TEX.loadPngIntoSlot(file, targetSlotId || null, null, CORE.project, targetCuboidId || null, faceName || null, { fitMode })
        : await TEX.handleDropPng(file, CORE.project, targetCuboidId || null, faceName || null);
      if (ok) {
        syncViewportTextures();
        syncViewportScene();
        renderTextureSlotsUI();
        renderUvFields();
        updateTexSizeInfo();
        renderUvOverlay();
        markProgressDirty('texture');
        const slot = getActiveSlot();
        const where = targetCuboidId && faceName
          ? ` на грань ${faceName} (${slot.name})`
          : ` в слот «${slot.name}» (${ui.texLayer === 'glow' ? 'Glowmask' : 'Albedo'})`;
        showToast(`PNG применён${where}: ${file.name}`, 'success');
      }
    } catch (err) {
      showToast(`Ошибка чтения PNG: ${err.message}`, 'error');
    }
  }

  // ========================================================================
  // UV Layout Template & AI Texture Helpers
  // ========================================================================

  function getUvTemplateContext() {
    const stitched = isStitchExportEnabled();
    const slot = getActiveSlot();
    const slotId = slot ? slot.id : ensureActiveSlot();
    const scale = Math.max(1, parseInt(el['uv-tpl-scale'] ? el['uv-tpl-scale'].value : '4', 10) || 4);
    const includeCurrentTexture = Boolean(el['uv-tpl-underlay'] ? el['uv-tpl-underlay'].checked : true);
    const showLabels = Boolean(el['uv-tpl-labels'] ? el['uv-tpl-labels'].checked : true);
    let stitchedLayout = null;
    if (stitched && typeof CORE.exportGeoJson === 'function') {
      const res = CORE.exportGeoJson(getHighestVisibleTier(), { stitchAtlas: true, returnStitchInfo: true });
      stitchedLayout = (res && res.stitchedLayout) ? res.stitchedLayout : null;
    }
    const stem = stitched ? `${getExportBaseName()}_stitched` : slotFilenameStem(slot);
    return { stitched, slot, slotId, scale, includeCurrentTexture, showLabels, stitchedLayout, stem };
  }

  function downloadUvTemplatePng() {
    if (!TEX || typeof TEX.exportUvTemplatePng !== 'function') {
      showToast('Функция экспорта UV-разметки недоступна в texture_studio.js', 'error');
      return;
    }
    try {
      const ctx = getUvTemplateContext();
      const tpl = TEX.exportUvTemplatePng(CORE.project, {
        slotId: ctx.stitched ? null : ctx.slotId,
        scale: ctx.scale,
        includeCurrentTexture: ctx.includeCurrentTexture,
        textureOpacity: 0.35,
        showLabels: ctx.showLabels,
        showGrid: true,
        stitchedLayout: ctx.stitchedLayout
      });
      if (!tpl || !tpl.dataUrl) {
        showToast('Не удалось сформировать PNG UV-разметки', 'error');
        return;
      }
      const w = tpl.width || ((ctx.slot ? ctx.slot.width : 128) * ctx.scale);
      const h = tpl.height || ((ctx.slot ? ctx.slot.height : 128) * ctx.scale);
      const filename = `${ctx.stem}_uv_template_${w}x${h}.png`;
      downloadDataUrl(tpl.dataUrl, filename);

      if (el['uv-ai-prompt-box'] && !el['uv-ai-prompt-box'].classList.contains('hidden') && tpl.promptText) {
        el['uv-ai-prompt-box'].value = tpl.promptText;
      }

      const regNote = Number.isFinite(Number(tpl.regionsCount)) ? ` (${tpl.regionsCount} обл.)` : '';
      showToast(`Скачана UV-разметка: ${filename}${regNote}`, 'success');
    } catch (err) {
      showToast(`Ошибка генерации UV-разметки: ${err.message}`, 'error');
    }
  }

  function downloadActiveSlotPng() {
    const slot = getActiveSlot();
    if (!slot) return;
    const stem = slotFilenameStem(slot);
    const dataUrl = getSlotDataUrl(slot.id, 'albedo');
    if (!dataUrl) {
      showToast('Не удалось получить PNG активного слота', 'error');
      return;
    }
    downloadDataUrl(dataUrl, `${stem}.png`);
    showToast(`Скачан PNG слота: ${stem}.png`, 'success');
  }

  async function toggleAndCopyAiPrompt() {
    try {
      const ctx = getUvTemplateContext();
      let promptText = '';
      if (TEX && typeof TEX.buildAiTexturePrompt === 'function') {
        promptText = TEX.buildAiTexturePrompt(CORE.project, ctx.stitched ? null : ctx.slotId, {
          scale: ctx.scale,
          stitchedLayout: ctx.stitchedLayout
        });
      } else if (TEX && typeof TEX.exportUvTemplatePng === 'function') {
        const tpl = TEX.exportUvTemplatePng(CORE.project, {
          slotId: ctx.stitched ? null : ctx.slotId,
          scale: ctx.scale,
          includeCurrentTexture: false,
          textureOpacity: 0,
          showLabels: true,
          showGrid: false,
          stitchedLayout: ctx.stitchedLayout
        });
        promptText = (tpl && tpl.promptText) || '';
      }

      if (!promptText) {
        showToast('Не удалось сгенерировать промпт для ИИ', 'warn');
        return;
      }

      const box = el['uv-ai-prompt-box'];
      if (box) {
        const wasVisible = !box.classList.contains('hidden');
        const sameText = box.value === promptText;
        if (wasVisible && sameText) {
          box.classList.add('hidden');
          return;
        }
        box.value = promptText;
        box.classList.remove('hidden');
      }

      const copied = await copyToClipboard(promptText);
      if (copied) {
        showToast('Промпт для ИИ скопирован в буфер и открыт ниже', 'success');
      } else {
        if (box) {
          box.focus();
          box.select();
        }
        showToast('Буфер недоступен по HTTP — выделите и скопируйте текст ниже', 'info');
      }
    } catch (err) {
      showToast(`Ошибка генерации промпта: ${err.message}`, 'error');
    }
  }

  function downloadUvLayoutJson() {
    try {
      const ctx = getUvTemplateContext();
      let layoutJson = null;
      if (TEX && typeof TEX.exportUvTemplatePng === 'function') {
        const tpl = TEX.exportUvTemplatePng(CORE.project, {
          slotId: ctx.stitched ? null : ctx.slotId,
          scale: ctx.scale,
          includeCurrentTexture: false,
          textureOpacity: 0,
          showLabels: false,
          showGrid: false,
          stitchedLayout: ctx.stitchedLayout
        });
        layoutJson = tpl && tpl.layoutJson ? tpl.layoutJson : null;
      }
      if (!layoutJson) {
        layoutJson = ctx.stitchedLayout || (TEX && typeof TEX.exportUvJson === 'function' ? TEX.exportUvJson(CORE.project) : {});
      }
      const filename = `${ctx.stem}_uv_layout.json`;
      downloadBlob(new Blob([JSON.stringify(layoutJson, null, 2)], { type: 'application/json' }), filename);
      showToast(`Скачана UV-разметка JSON: ${filename}`, 'success');
    } catch (err) {
      showToast(`Ошибка экспорта UV JSON: ${err.message}`, 'error');
    }
  }

  // ========================================================================
  // Event Binding
  // ========================================================================

  function bindEvents() {
    // --- Top bar: Tier evolution buttons ---
    el['tier-buttons'].addEventListener('click', (e) => {
      const btn = e.target.closest('.tier-btn');
      if (!btn) return;
      const t = parseInt(btn.getAttribute('data-tier'), 10);
      if (Number.isNaN(t)) return;
      CORE.setTierVisible(t, !CORE.tierVisibility[t]);
      renderTopBarState();
      renderJavaPreview();
      syncViewportScene();
    });

    el['tier-slider'].addEventListener('input', (e) => {
      const maxT = parseInt(e.target.value, 10);
      CORE.setMaxVisibleTier(maxT);
      renderTopBarState();
      renderJavaPreview();
      syncViewportScene();
    });

    // --- Top bar: Grid switch ---
    el['grid-buttons'].addEventListener('click', (e) => {
      const btn = e.target.closest('.grid-btn');
      if (!btn) return;
      const g = btn.getAttribute('data-grid');
      if (!GRID_MAP[g]) return;
      ui.gridKey = g;
      VIEW.setOptions({ gridMode: GRID_MAP[g] });
      renderTopBarState();
    });

    // --- Top bar: Stitch export toggle ---
    el['chk-stitch-export'].addEventListener('change', (e) => {
      ui.stitchExport = Boolean(e.target.checked);
      showToast(
        ui.stitchExport
          ? 'Режим экспорта: склейка всех слотов в один атлас'
          : 'Режим экспорта: отдельные PNG по слотам + manifest',
        'info'
      );
    });

    // --- Top bar: Import / Export ---
    el['btn-import-geo'].addEventListener('click', () => {
      el['import-geo-file'].value = '';
      el['import-geo-file'].click();
    });

    el['import-geo-file'].addEventListener('change', async (e) => {
      const file = e.target.files && e.target.files[0];
      if (!file) return;
      try {
        const text = await file.text();
        const obj = JSON.parse(text);
        await loadGeoFromObject(obj, file.name);
      } catch (err) {
        showToast(`Ошибка импорта .geo.json: ${err.message}`, 'error');
      }
    });

    el['btn-export-geo'].addEventListener('click', () => {
      const slug = getExportBaseName();
      const maxT = getHighestVisibleTier();
      if (isStitchExportEnabled()) {
        const bundle = buildStitchedBundle(maxT);
        downloadBlob(new Blob([JSON.stringify(bundle.geo, null, 2)], { type: 'application/json' }), `${slug}_t${maxT}_stitched.geo.json`);
        if (bundle.albedoDataUrl) downloadDataUrl(bundle.albedoDataUrl, `${slug}_stitched.png`);
        if (bundle.glowDataUrl) downloadDataUrl(bundle.glowDataUrl, `${slug}_stitched_glowmask.png`);
        showToast(`Экспортирован склеенный атлас: ${slug}_t${maxT}_stitched.geo.json + PNG`, 'success');
      } else {
        const bundle = buildSeparateBundle(maxT);
        downloadBlob(new Blob([JSON.stringify(bundle.geo, null, 2)], { type: 'application/json' }), `${slug}_t${maxT}.geo.json`);
        downloadBlob(new Blob([JSON.stringify(bundle.manifest, null, 2)], { type: 'application/json' }), `${slug}.slots.json`);
        showToast(`Экспортированы ${slug}_t${maxT}.geo.json и ${slug}.slots.json`, 'success');
      }
    });

    el['btn-export-png'].addEventListener('click', () => {
      const slug = getExportBaseName();
      const maxT = getHighestVisibleTier();
      if (isStitchExportEnabled()) {
        const bundle = buildStitchedBundle(maxT);
        if (bundle.albedoDataUrl) downloadDataUrl(bundle.albedoDataUrl, `${slug}_stitched.png`);
        if (bundle.glowDataUrl) downloadDataUrl(bundle.glowDataUrl, `${slug}_stitched_glowmask.png`);
        downloadBlob(
          new Blob([JSON.stringify(bundle.stitchedLayout || TEX.exportUvJson(CORE.project), null, 2)], { type: 'application/json' }),
          `${slug}_stitched.uv.json`
        );
        showToast(`Скачан склеенный атлас: ${slug}_stitched.png (+ glowmask/UV)`, 'success');
      } else {
        const bundle = buildSeparateBundle(maxT);
        for (const sf of bundle.slotFiles) {
          if (sf.albedoDataUrl) downloadDataUrl(sf.albedoDataUrl, sf.albedoFilename);
          if (sf.glowFilename && sf.glowDataUrl) downloadDataUrl(sf.glowDataUrl, sf.glowFilename);
        }
        downloadBlob(new Blob([JSON.stringify(bundle.manifest, null, 2)], { type: 'application/json' }), `${slug}.slots.json`);
        showToast(`Скачаны раздельные PNG (${bundle.slotFiles.length} слот.) и ${slug}.slots.json`, 'success');
      }
    });

    el['btn-export-java'].addEventListener('click', () => {
      el['java-modal'].classList.remove('hidden');
      renderJavaPreview();
    });

    el['btn-save-exports'].addEventListener('click', saveBundleToExports);

    // --- Undo / Redo buttons (Topbar + Textures tab mobile mirror) ---
    if (el['btn-undo']) el['btn-undo'].addEventListener('click', performUndo);
    if (el['btn-redo']) el['btn-redo'].addEventListener('click', performRedo);
    if (el['btn-tex-undo']) el['btn-tex-undo'].addEventListener('click', performUndo);
    if (el['btn-tex-redo']) el['btn-tex-redo'].addEventListener('click', performRedo);

    // --- Left sidebar: Quick add ---
    el['btn-add-bone'].addEventListener('click', () => {
      recordHistorySnapshot('Добавление кости');
      const idx = CORE.project.bones.length + 1;
      const bone = CORE.addBone({
        name: `bone_${idx}`,
        parent: ui.activeBoneId || null,
        tier: getHighestVisibleTier(),
        pivot: [0, 12, 0],
        textureSlotId: ensureActiveSlot()
      });
      selectObject('bone', bone.id);
      showToast(`Добавлена кость: ${bone.name}`, 'info');
    });

    el['btn-add-cuboid'].addEventListener('click', () => {
      recordHistorySnapshot('Добавление кубоида');
      ensureActiveBone();
      const targetBone = CORE.project.bones.find((b) => b.id === ui.activeBoneId) || null;
      const idx = CORE.project.cuboids.length + 1;
      const cube = CORE.addCuboid({
        name: `cube_${idx}`,
        boneId: targetBone ? targetBone.id : null,
        tier: targetBone ? targetBone.tier : getHighestVisibleTier(),
        origin: [-4, 12, -4],
        size: [8, 8, 8],
        material: 'titanium'
      });
      const effSlotId = getCuboidEffectiveSlotId(cube);
      CORE.autoPackUVs(effSlotId);
      syncTextureEngineSlots();
      if (typeof TEX.paintSlotFromMaterials === 'function') {
        TEX.paintSlotFromMaterials(CORE.project, effSlotId);
      } else {
        TEX.paintAllFromMaterials(CORE.project);
      }
      syncViewportTextures();
      selectObject('cuboid', cube.id);
      showToast(`Добавлен кубоид: ${cube.name}`, 'info');
    });

    el['btn-add-port'].addEventListener('click', () => {
      recordHistorySnapshot('Добавление порта');
      const kind = el['port-quick-type'].value || 'FE_IN';
      const idx = CORE.project.ports.length + 1;
      const port = CORE.addPort({
        name: `${kind}_${idx}`,
        kind,
        pos: [0, 5, -24],
        dir: 'north',
        tier: 0
      });
      selectObject('port', port.id);
      showToast(`Добавлен порт: ${port.name}`, 'info');
    });

    el['btn-toggle-all-bones'].addEventListener('click', () => {
      recordHistorySnapshot('Видимость всех костей');
      const anyHidden = CORE.project.bones.some((b) => b.visible === false);
      for (const b of CORE.project.bones) {
        b.visible = anyHidden;
      }
      CORE.emit('bone:visibility');
    });

    // --- Center bottom bar: overlays & animation ---
    el['toggle-axes'].addEventListener('click', () => {
      ui.showAxes = !ui.showAxes;
      el['toggle-axes'].classList.toggle('active', ui.showAxes);
      VIEW.setOptions({ showAxes: ui.showAxes });
    });

    el['toggle-pivot'].addEventListener('click', () => {
      ui.showPivots = !ui.showPivots;
      el['toggle-pivot'].classList.toggle('active', ui.showPivots);
      VIEW.setOptions({ showPivots: ui.showPivots });
    });

    el['toggle-ports'].addEventListener('click', () => {
      ui.showPorts = !ui.showPorts;
      el['toggle-ports'].classList.toggle('active', ui.showPorts);
      VIEW.setOptions({ showPorts: ui.showPorts });
    });

    el['toggle-emission'].addEventListener('click', () => {
      ui.showEmissive = !ui.showEmissive;
      el['toggle-emission'].classList.toggle('active', ui.showEmissive);
      VIEW.setOptions({ showEmissive: ui.showEmissive });
    });

    el['btn-anim-play'].addEventListener('click', () => {
      ui.animEnabled = !ui.animEnabled;
      el['btn-anim-play'].classList.toggle('active', ui.animEnabled);
      el['btn-anim-play'].textContent = ui.animEnabled ? '⏸ Пауза' : '▶ Пуск';
      VIEW.setOptions({ animEnabled: ui.animEnabled });
    });

    el['slider-ring-speed'].addEventListener('input', (e) => {
      const v = num(e.target.value, 1);
      el['val-ring-speed'].textContent = `${v.toFixed(1)}×`;
      VIEW.setOptions({ ringSpeed: v });
    });

    el['slider-crystal-amp'].addEventListener('input', (e) => {
      const v = num(e.target.value, 1);
      el['val-crystal-amp'].textContent = v.toFixed(1);
      VIEW.setOptions({ crystalAmp: v * CRYSTAL_AMP_BASE });
    });

    el['btn-reset-camera'].addEventListener('click', () => {
      VIEW.resetCamera();
    });

    // --- Center viewport drag-and-drop overlay (does NOT swallow drop on canvas) ---
    el['viewport-wrap'].addEventListener('dragenter', (e) => {
      e.preventDefault();
      ui.dragCounter += 1;
      el['viewport-drop-overlay'].classList.remove('hidden');
    });
    el['viewport-wrap'].addEventListener('dragover', (e) => {
      e.preventDefault();
    });
    el['viewport-wrap'].addEventListener('dragleave', () => {
      ui.dragCounter = Math.max(0, ui.dragCounter - 1);
      if (ui.dragCounter === 0) {
        el['viewport-drop-overlay'].classList.add('hidden');
      }
    });
    el['viewport-wrap'].addEventListener('drop', () => {
      ui.dragCounter = 0;
      el['viewport-drop-overlay'].classList.add('hidden');
    });

    // --- Right sidebar sub-tabs ---
    document.querySelectorAll('.subtab-btn[data-tab]').forEach((btn) => {
      btn.addEventListener('click', () => {
        const target = btn.getAttribute('data-tab');
        document.querySelectorAll('.subtab-btn[data-tab]').forEach((b) => {
          const active = b === btn;
          b.classList.toggle('active', active);
          b.setAttribute('aria-selected', String(active));
        });
        document.querySelectorAll('.subtab-panel').forEach((panel) => {
          panel.classList.toggle('active', panel.id === `tab-${target}`);
        });
        if (target === 'java') renderJavaPreview();
        if (target === 'textures') {
          renderTextureSlotsUI();
          renderUvFields();
          renderUvOverlay();
        }
      });
    });

    // --- Inspector: Step toggle ---
    el['step-toggle'].addEventListener('click', (e) => {
      const btn = e.target.closest('.step-btn');
      if (!btn) return;
      ui.coordStep = num(btn.getAttribute('data-step'), 0.25);
      applyStepToInputs();
    });

    // --- Inspector: Geometry & Transform Inputs ---
    const debouncedInputIds = [
      'insp-name', 'insp-tier',
      'insp-ox', 'insp-oy', 'insp-oz',
      'insp-sw', 'insp-sh', 'insp-sd',
      'insp-inflate',
      'insp-rx', 'insp-ry', 'insp-rz',
      'insp-px', 'insp-py', 'insp-pz'
    ];
    for (const id of debouncedInputIds) {
      el[id].addEventListener('input', () => applyInspectorChange(false, 'debounced'));
      el[id].addEventListener('change', () => applyInspectorChange(false, 'debounced'));
    }

    const discreteSelectIds = ['insp-bone', 'insp-port-type', 'insp-port-face'];
    for (const id of discreteSelectIds) {
      el[id].addEventListener('change', () => applyInspectorChange(false, 'snapshot'));
    }

    // --- Inspector: Texture Slot dropdown ---
    el['insp-tex-slot'].addEventListener('change', applyInspectorSlotChange);

    // --- Inspector: Material Preset ---
    el['insp-material'].addEventListener('change', () => applyInspectorChange(true, 'snapshot', 'Смена материала'));

    el['material-chips'].addEventListener('click', (e) => {
      const chip = e.target.closest('.material-chip');
      if (!chip) return;
      el['insp-material'].value = chip.getAttribute('data-mat');
      applyInspectorChange(true, 'snapshot', 'Смена материала');
    });

    // --- Inspector & Textures Tab: Bidirectional Face UV Inputs ---
    el['insp-uv-face'].addEventListener('change', (e) => setSelectedFace(e.target.value));
    el['tex-uv-face'].addEventListener('change', (e) => setSelectedFace(e.target.value));

    ['insp-uv-u', 'insp-uv-v', 'insp-uv-w', 'insp-uv-h'].forEach((id) => {
      el[id].addEventListener('input', () => applyUvInputChange('insp'));
      el[id].addEventListener('change', () => applyUvInputChange('insp'));
    });

    ['tex-uv-u', 'tex-uv-v', 'tex-uv-w', 'tex-uv-h'].forEach((id) => {
      el[id].addEventListener('input', () => applyUvInputChange('tex'));
      el[id].addEventListener('change', () => applyUvInputChange('tex'));
    });

    el['btn-center-pivot'].addEventListener('click', () => {
      const cube = getSelectedCuboid();
      if (!cube) return;
      el['insp-px'].value = String(round2(cube.origin[0] + cube.size[0] / 2));
      el['insp-py'].value = String(round2(cube.origin[1] + cube.size[1] / 2));
      el['insp-pz'].value = String(round2(cube.origin[2] + cube.size[2] / 2));
      applyInspectorChange(false, 'snapshot', 'Центрирование Pivot');
    });

    el['btn-duplicate-selected'].addEventListener('click', () => {
      const cube = getSelectedCuboid();
      if (cube) {
        recordHistorySnapshot(`Дублирование кубоида: ${cube.name}`);
        const copy = CORE.addCuboid({
          name: `${cube.name}_copy`,
          boneId: cube.boneId,
          tier: cube.tier,
          origin: [cube.origin[0] + 2, cube.origin[1], cube.origin[2]],
          size: cube.size.slice(),
          inflate: cube.inflate,
          rotation: cube.rotation.slice(),
          pivot: cube.pivot.slice(),
          material: cube.material,
          textureSlotId: cube.textureSlotId || null
        });
        const effSlotId = getCuboidEffectiveSlotId(copy);
        CORE.autoPackUVs(effSlotId);
        syncTextureEngineSlots();
        if (typeof TEX.paintSlotFromMaterials === 'function') {
          TEX.paintSlotFromMaterials(CORE.project, effSlotId);
        } else {
          TEX.paintAllFromMaterials(CORE.project);
        }
        syncViewportTextures();
        selectObject('cuboid', copy.id);
        showToast(`Дублирован кубоид: ${copy.name}`, 'info');
        return;
      }
      const port = getSelectedPort();
      if (port) {
        recordHistorySnapshot(`Дублирование порта: ${port.name}`);
        const copy = CORE.addPort({
          name: `${port.name}_copy`,
          kind: port.kind,
          pos: [port.pos[0] + 2, port.pos[1], port.pos[2]],
          dir: port.dir,
          tier: port.tier
        });
        selectObject('port', copy.id);
        showToast(`Дублирован порт: ${copy.name}`, 'info');
      }
    });

    el['btn-delete-selected'].addEventListener('click', () => {
      if (ui.selectedKind === 'cuboid' && ui.selectedId) {
        const cube = getSelectedCuboid();
        recordHistorySnapshot(`Удаление кубоида: ${cube ? cube.name : ''}`);
        CORE.deleteCuboid(ui.selectedId);
        selectObject(null, null);
        showToast(`Удалён кубоид: ${cube ? cube.name : ''}`, 'warn');
      } else if (ui.selectedKind === 'port' && ui.selectedId) {
        const port = getSelectedPort();
        recordHistorySnapshot(`Удаление порта: ${port ? port.name : ''}`);
        CORE.deletePort(ui.selectedId);
        selectObject(null, null);
        showToast(`Удалён порт: ${port ? port.name : ''}`, 'warn');
      } else if (ui.selectedKind === 'bone' && ui.selectedId) {
        const bone = getSelectedBone();
        recordHistorySnapshot(`Удаление кости: ${bone ? bone.name : ''}`);
        CORE.deleteBone(ui.selectedId);
        ui.activeBoneId = null;
        selectObject(null, null);
        showToast(`Удалена кость: ${bone ? bone.name : ''}`, 'warn');
      }
    });

    // --- Texture Studio tab: Slots management ---
    el['tex-slot-select'].addEventListener('change', (e) => {
      setActiveSlot(e.target.value, false);
    });

    el['btn-add-slot'].addEventListener('click', () => {
      const nextIdx = getTextureSlots().length + 1;
      const raw = window.prompt('Имя нового текстурного слота (напр. core_pipes):', `core_slot_${nextIdx}`);
      if (raw === null) return;
      const cleanName = slugify(raw) || `core_slot_${nextIdx}`;
      recordHistorySnapshot(`Новый слот: ${cleanName}`);
      let created;
      if (typeof CORE.addTextureSlot === 'function') {
        created = CORE.addTextureSlot({
          name: cleanName,
          filename: `${cleanName}.png`,
          width: 128,
          height: 128,
          hasGlow: true
        });
      } else {
        created = {
          id: `slot_${Date.now()}`,
          name: cleanName,
          filename: `${cleanName}.png`,
          width: 128,
          height: 128,
          hasGlow: true
        };
        if (!Array.isArray(CORE.project.textureSlots)) CORE.project.textureSlots = [];
        CORE.project.textureSlots.push(created);
        CORE.emit('slots');
      }
      syncTextureEngineSlots();
      setActiveSlot(created.id, false);
      showToast(`Создан текстурный слот: ${created.name} (${created.filename})`, 'success');
    });

    el['btn-del-slot'].addEventListener('click', () => {
      const slots = getTextureSlots();
      if (slots.length <= 1) {
        showToast('Нельзя удалить единственный текстурный слот', 'warn');
        return;
      }
      const cur = getActiveSlot();
      recordHistorySnapshot(`Удаление слота: ${cur.name}`);
      const deleted = typeof CORE.deleteTextureSlot === 'function' ? CORE.deleteTextureSlot(cur.id) : false;
      if (deleted) {
        ui.activeSlotId = getTextureSlots()[0].id;
        renderAll();
        showToast(`Удалён слот: ${cur.name}`, 'warn');
      }
    });

    el['btn-assign-slot-bone'].addEventListener('click', () => {
      const bone = getSelectedBone() || CORE.project.bones.find((b) => b.id === ui.activeBoneId);
      if (!bone) {
        showToast('Сначала выберите кость в левой панели', 'warn');
        return;
      }
      const slot = getActiveSlot();
      recordHistorySnapshot(`Слот кости: ${bone.name}`);
      if (typeof CORE.assignBoneTextureSlot === 'function') {
        CORE.assignBoneTextureSlot(bone.id, slot.id);
      } else {
        bone.textureSlotId = slot.id;
        CORE.emit('bone:slot');
      }
      showToast(`Слот «${slot.name}» назначен кости ${bone.name}`, 'success');
    });

    el['btn-assign-slot-cuboid'].addEventListener('click', () => {
      const cube = getSelectedCuboid();
      if (!cube) {
        showToast('Сначала выберите кубоид в дереве или во 3D-вьюпорте', 'warn');
        return;
      }
      const slot = getActiveSlot();
      recordHistorySnapshot(`Слот кубоида: ${cube.name}`);
      if (typeof CORE.assignCuboidTextureSlot === 'function') {
        CORE.assignCuboidTextureSlot(cube.id, slot.id);
      } else {
        cube.textureSlotId = slot.id;
        CORE.emit('cuboid:slot');
      }
      showToast(`Слот «${slot.name}» назначен кубоиду ${cube.name}`, 'success');
    });

    el['btn-replace-slot-png'].addEventListener('click', () => {
      el['tex-import-file'].value = '';
      el['tex-import-file'].click();
    });

    // --- Texture Studio tab: Interaction Mode (UV vs Paint) ---
    el['tex-mode-switch'].addEventListener('click', (e) => {
      const btn = e.target.closest('.tex-mode-btn');
      if (!btn) return;
      setTexMode(btn.getAttribute('data-mode'));
    });

    // --- Texture Studio tab: Layer & Brush Tools ---
    el['tex-layer-switch'].addEventListener('click', (e) => {
      const btn = e.target.closest('.tex-layer-btn');
      if (!btn) return;
      setTextureLayer(btn.getAttribute('data-layer'));
    });

    el['tex-tools'].addEventListener('click', (e) => {
      const btn = e.target.closest('.tool-btn');
      if (!btn) return;
      const tool = btn.getAttribute('data-tool');
      TEX.setTool(tool);
      el['tex-tools'].querySelectorAll('.tool-btn').forEach((b) => b.classList.toggle('active', b === btn));
      el['tex-active-tool-label'].textContent = TOOL_LABELS[tool] || tool;
      if (ui.texMode !== 'paint') {
        setTexMode('paint');
      }
    });

    el['tex-color-picker'].addEventListener('input', (e) => {
      setTextureColor(e.target.value);
    });

    el['tex-brush-size'].addEventListener('input', (e) => {
      const size = parseInt(e.target.value, 10) || 1;
      TEX.setBrushSize(size);
      el['tex-brush-val'].textContent = `${size}px`;
    });

    el['tex-swatches'].addEventListener('click', (e) => {
      const sw = e.target.closest('.swatch-btn');
      if (!sw) return;
      setTextureColor(sw.getAttribute('data-color'));
    });

    // Texture drag & drop + click upload (loads into active slot)
    const dropTargets = [el['tex-drop-zone'], el['tex-canvas-wrap']];
    for (const target of dropTargets) {
      target.addEventListener('dragover', (e) => {
        e.preventDefault();
        target.classList.add('drag-over');
      });
      target.addEventListener('dragleave', () => {
        target.classList.remove('drag-over');
      });
      target.addEventListener('drop', (e) => {
        e.preventDefault();
        target.classList.remove('drag-over');
        const file = e.dataTransfer && e.dataTransfer.files && e.dataTransfer.files[0];
        if (file) importPngFile(file, null, null, ensureActiveSlot());
      });
    }

    el['tex-drop-zone'].addEventListener('click', () => {
      el['tex-import-file'].value = '';
      el['tex-import-file'].click();
    });

    el['tex-import-file'].addEventListener('change', (e) => {
      const file = e.target.files && e.target.files[0];
      if (file) importPngFile(file, null, null, ensureActiveSlot());
    });

    el['btn-auto-uv'].addEventListener('click', () => {
      const slot = getActiveSlot();
      recordHistorySnapshot(`Авто-UV (${slot.name})`);
      const info = CORE.autoPackUVs(slot.id);
      syncTextureEngineSlots();
      if (typeof TEX.paintSlotFromMaterials === 'function') {
        TEX.paintSlotFromMaterials(CORE.project, slot.id);
      } else {
        TEX.paintAllFromMaterials(CORE.project);
      }
      syncViewportTextures();
      renderTextureSlotsUI();
      renderUvFields();
      renderUvOverlay();
      updateTexSizeInfo();
      syncViewportScene();
      showToast(`Авто-UV (${slot.name}): ${info.textureWidth}×${info.textureHeight} (${info.faceCount} граней)`, 'success');
    });

    el['btn-paint-materials'].addEventListener('click', () => {
      const slot = getActiveSlot();
      recordHistorySnapshot(`Покраска слота (${slot.name})`);
      if (typeof TEX.paintSlotFromMaterials === 'function') {
        TEX.paintSlotFromMaterials(CORE.project, slot.id);
      } else {
        TEX.paintAllFromMaterials(CORE.project);
      }
      syncViewportTextures();
      renderUvOverlay();
      showToast(`Слот «${slot.name}» окрашен по материалам`, 'success');
    });

    // --- UV Layout Template & AI Texture Workflow ---
    if (el['btn-download-uv-template']) {
      el['btn-download-uv-template'].addEventListener('click', downloadUvTemplatePng);
    }
    if (el['btn-download-slot-png']) {
      el['btn-download-slot-png'].addEventListener('click', downloadActiveSlotPng);
    }
    if (el['btn-copy-ai-prompt']) {
      el['btn-copy-ai-prompt'].addEventListener('click', toggleAndCopyAiPrompt);
    }
    if (el['btn-download-uv-json']) {
      el['btn-download-uv-json'].addEventListener('click', downloadUvLayoutJson);
    }

    el['btn-refresh-textures'].addEventListener('click', fetchModTextures);

    el['btn-load-mod-texture'].addEventListener('click', async () => {
      const assetPath = el['mod-textures-select'].value;
      if (!assetPath) {
        showToast('Сначала выберите PNG из списка мода', 'warn');
        return;
      }
      try {
        const res = await fetch(assetPath);
        if (!res.ok) throw new Error(`HTTP ${res.status}`);
        const blob = await res.blob();
        const fileName = assetPath.split('/').pop() || 'texture.png';
        const file = new File([blob], fileName, { type: 'image/png' });
        await importPngFile(file, null, null, ensureActiveSlot());
      } catch (err) {
        showToast(`Ошибка загрузки текстуры: ${err.message}`, 'error');
      }
    });

    // --- Import / Java tab ---
    el['btn-refresh-geos'].addEventListener('click', fetchModGeos);

    el['btn-load-mod-geo'].addEventListener('click', async () => {
      const geoPath = el['mod-geos-select'].value;
      if (!geoPath) {
        showToast('Сначала выберите .geo.json из списка', 'warn');
        return;
      }
      try {
        const res = await fetch(`/api/geo?path=${encodeURIComponent(geoPath)}`);
        if (!res.ok) throw new Error(`HTTP ${res.status}`);
        const obj = await res.json();
        await loadGeoFromObject(obj, geoPath.split('/').pop());
      } catch (err) {
        showToast(`Ошибка загрузки модели: ${err.message}`, 'error');
      }
    });

    el['export-base-name'].addEventListener('input', () => {
      const slug = getExportBaseName();
      CORE.project.name = slug;
      el['model-id-badge'].textContent = slug;
      renderJavaPreview();
    });

    el['btn-refresh-java'].addEventListener('click', () => {
      renderJavaPreview();
      showToast('Java-каркас обновлён', 'info');
    });

    el['java-tabs'].addEventListener('click', (e) => {
      const btn = e.target.closest('button[data-java]');
      if (!btn) return;
      ui.javaTab = btn.getAttribute('data-java');
      renderJavaPreview();
    });

    el['btn-copy-java'].addEventListener('click', async () => {
      const ok = await copyToClipboard(el['java-preview-area'].value);
      showToast(ok ? 'Java-код скопирован в буфер' : 'Не удалось скопировать код', ok ? 'success' : 'error');
    });

    el['btn-java-save-exports'].addEventListener('click', () => saveActiveJavaToExports(false));

    // --- Java Export Modal ---
    const closeModal = () => el['java-modal'].classList.add('hidden');
    el['btn-close-java-modal'].addEventListener('click', closeModal);
    el['btn-modal-done'].addEventListener('click', closeModal);
    el['java-modal'].addEventListener('click', (e) => {
      if (e.target === el['java-modal']) closeModal();
    });

    el['modal-tab-model'].addEventListener('click', () => {
      ui.modalJavaTab = 'model';
      renderJavaPreview();
    });
    el['modal-tab-renderer'].addEventListener('click', () => {
      ui.modalJavaTab = 'renderer';
      renderJavaPreview();
    });

    el['btn-modal-copy-java'].addEventListener('click', async () => {
      const ok = await copyToClipboard(el['modal-java-textarea'].value);
      showToast(ok ? 'Java-код скопирован в буфер' : 'Не удалось скопировать код', ok ? 'success' : 'error');
    });
    el['btn-modal-save-java'].addEventListener('click', () => saveActiveJavaToExports(true));

    // --- Keyboard shortcuts ---
    window.addEventListener('keydown', (e) => {
      const key = String(e.key || '').toLowerCase();
      const code = String(e.code || '');
      if ((e.ctrlKey || e.metaKey) && !e.altKey) {
        if (key === 's' || code === 'KeyS') {
          e.preventDefault();
          triggerManualSave();
          return;
        }
        if (ui.studioMode === '3d' && !isTextEditingTarget(e.target)) {
          if ((key === 'z' || code === 'KeyZ') && !e.shiftKey) {
            e.preventDefault();
            performUndo();
            return;
          }
          if (key === 'y' || code === 'KeyY' || ((key === 'z' || code === 'KeyZ') && e.shiftKey)) {
            e.preventDefault();
            performRedo();
            return;
          }
        }
      }
      if (e.key === 'Escape') {
        if (el['java-modal'] && !el['java-modal'].classList.contains('hidden')) {
          closeModal();
        }
        if (el['snapshots-modal'] && !el['snapshots-modal'].classList.contains('hidden')) {
          closeSnapshotsModal();
        }
      }
    });

    // --- Studio Mode Switcher & Custom Tool Tabs ---
    if (el['studio-mode-switch']) {
      el['studio-mode-switch'].addEventListener('click', (e) => {
        const btn = e.target.closest('[data-studio-mode]');
        if (!btn) return;
        const mode = btn.getAttribute('data-studio-mode');
        if (mode) setStudioMode(mode, false);
      });
    }

    // --- Persistence Controls & Snapshots Modal ---
    if (el['btn-save-progress']) {
      el['btn-save-progress'].addEventListener('click', triggerManualSave);
    }
    if (el['btn-open-snapshots']) {
      el['btn-open-snapshots'].addEventListener('click', openSnapshotsModal);
    }
    if (el['btn-close-snapshots-modal']) {
      el['btn-close-snapshots-modal'].addEventListener('click', closeSnapshotsModal);
    }
    if (el['btn-snapshots-done']) {
      el['btn-snapshots-done'].addEventListener('click', closeSnapshotsModal);
    }
    if (el['snapshots-modal']) {
      el['snapshots-modal'].addEventListener('click', (e) => {
        if (e.target === el['snapshots-modal']) closeSnapshotsModal();
      });
    }
    if (el['btn-refresh-snapshots']) {
      el['btn-refresh-snapshots'].addEventListener('click', refreshSnapshotsList);
    }
    if (el['btn-create-snapshot']) {
      el['btn-create-snapshot'].addEventListener('click', createNamedSnapshot);
    }
    if (el['snapshot-name-input']) {
      el['snapshot-name-input'].addEventListener('keydown', (e) => {
        if (e.key === 'Enter') {
          e.preventDefault();
          createNamedSnapshot();
        }
      });
    }

    bindAudioEvents();
  }

  // ========================================================================
  // Mode Switcher & Extensible Tool Registry (window.StudioToolsRegistry)
  // ========================================================================

  function unmountActiveCustomTool() {
    if (!ui.activeCustomToolId || !REGISTRY) return;
    const prev = REGISTRY.get(ui.activeCustomToolId);
    if (prev && typeof prev.unmount === 'function') {
      try {
        prev.unmount(el['custom-tool-workspace']);
      } catch (err) {
        console.warn('[App] custom tool unmount error:', err);
      }
    }
    if (el['custom-tool-workspace']) {
      el['custom-tool-workspace'].innerHTML = '';
    }
    ui.activeCustomToolId = null;
  }

  function renderCustomToolTabs() {
    const container = el['custom-tools-tabs'];
    if (!container || !REGISTRY) return;
    const tools = REGISTRY.list();
    container.innerHTML = '';
    for (const tool of tools) {
      const modeKey = `tool:${tool.id}`;
      const btn = document.createElement('button');
      btn.type = 'button';
      btn.className = `mode-btn${ui.studioMode === modeKey ? ' active' : ''}`;
      btn.setAttribute('role', 'tab');
      btn.setAttribute('aria-selected', String(ui.studioMode === modeKey));
      btn.setAttribute('data-studio-mode', modeKey);
      btn.textContent = tool.icon ? `${tool.icon} ${tool.title}` : tool.title;
      container.appendChild(btn);
    }
  }

  function setStudioMode(mode, silent) {
    const nextMode = String(mode || '3d');
    const isCustom = nextMode.startsWith('tool:');
    const targetToolId = isCustom ? nextMode.slice(5) : null;

    if (isCustom && (!REGISTRY || !REGISTRY.get(targetToolId))) {
      return setStudioMode('3d', silent);
    }

    if (ui.activeCustomToolId && ui.activeCustomToolId !== targetToolId) {
      unmountActiveCustomTool();
    }

    ui.studioMode = isCustom ? nextMode : (nextMode === 'audio' ? 'audio' : '3d');

    if (el['studio-shell']) {
      el['studio-shell'].setAttribute('data-mode', isCustom ? 'custom' : ui.studioMode);
    }
    if (el['workspace-3d']) {
      el['workspace-3d'].classList.toggle('hidden', ui.studioMode !== '3d');
    }
    if (el['audio-workspace']) {
      el['audio-workspace'].classList.toggle('hidden', ui.studioMode !== 'audio');
    }
    if (el['custom-tool-workspace']) {
      el['custom-tool-workspace'].classList.toggle('hidden', !isCustom);
    }

    if (el['studio-mode-switch']) {
      el['studio-mode-switch'].querySelectorAll('[data-studio-mode]').forEach((btn) => {
        const active = btn.getAttribute('data-studio-mode') === ui.studioMode;
        btn.classList.toggle('active', active);
        btn.setAttribute('aria-selected', String(active));
      });
    }

    if (ui.studioMode === 'audio') {
      if (AUDIO) {
        if (!ui.audioCatalogLoaded) {
          loadAudioCatalog(false);
        }
        window.requestAnimationFrame(() => {
          AUDIO.redrawWaveform();
        });
      }
    } else if (ui.studioMode === '3d') {
      window.requestAnimationFrame(() => {
        window.dispatchEvent(new Event('resize'));
        renderUvOverlay();
      });
    } else if (isCustom && REGISTRY) {
      const tool = REGISTRY.get(targetToolId);
      if (tool && el['custom-tool-workspace'] && ui.activeCustomToolId !== targetToolId) {
        ui.activeCustomToolId = targetToolId;
        el['custom-tool-workspace'].innerHTML = '';
        try {
          tool.mount(el['custom-tool-workspace'], {
            core: CORE,
            textures: TEX,
            audio: AUDIO,
            persistence: PERSIST,
            showToast
          });
        } catch (err) {
          console.error('[App] custom tool mount error:', err);
          showToast(`Ошибка запуска инструмента «${tool.title}»: ${err.message}`, 'error');
        }
      }
    }

    if (!silent) {
      markProgressDirty('ui:mode');
    }
  }

  // ========================================================================
  // Persistence & Snapshots (window.StudioPersistence)
  // ========================================================================

  function markProgressDirty(reason) {
    if (ui.isHydrating || !PERSIST) return;
    PERSIST.markDirty(reason || 'edit');
  }

  function formatShortTime(isoStr) {
    if (!isoStr) return '';
    try {
      const d = new Date(isoStr);
      if (Number.isNaN(d.getTime())) return String(isoStr);
      return d.toLocaleString('ru-RU', {
        day: '2-digit',
        month: '2-digit',
        hour: '2-digit',
        minute: '2-digit',
        second: '2-digit'
      });
    } catch (_) {
      return String(isoStr);
    }
  }

  function updateSaveStatusPill(payload) {
    const pill = el['save-status-pill'];
    if (!pill || !payload) return;
    pill.classList.remove('saved', 'dirty', 'saving', 'error');

    switch (payload.status) {
      case 'saving':
        pill.classList.add('saving');
        pill.textContent = 'Сохранение...';
        pill.title = 'Идёт сохранение проекта на диск...';
        break;
      case 'dirty':
        pill.classList.add('dirty');
        pill.textContent = 'Есть правки';
        pill.title = payload.dirtyReason
          ? `Есть несохранённые изменения (${payload.dirtyReason})`
          : 'Есть несохранённые изменения';
        break;
      case 'error':
        pill.classList.add('error');
        pill.textContent = 'Ошибка';
        pill.title = payload.error || payload.lastError || 'Ошибка сохранения проекта';
        break;
      default:
        pill.classList.add('saved');
        pill.textContent = 'Сохранено';
        pill.title = payload.lastSavedAt
          ? `Последнее сохранение: ${formatShortTime(payload.lastSavedAt)}`
          : 'Проект синхронизирован';
        break;
    }
  }

  function collectUiStateForPersistence() {
    return {
      studioMode: ui.studioMode,
      activeSlotId: ui.activeSlotId,
      activeBoneId: ui.activeBoneId,
      gridKey: ui.gridKey,
      stitchExport: isStitchExportEnabled(),
      texMode: ui.texMode,
      texLayer: ui.texLayer,
      selectedFace: ui.selectedFace,
      tierVisibility: Object.assign({}, CORE.tierVisibility),
      audioFilter: ui.audioFilter,
      audioOutFormat: el['audio-out-format'] ? el['audio-out-format'].value : 'wav_16k_mono',
      audioOutDest: el['audio-out-dest'] ? el['audio-out-dest'].value : 'workspace'
    };
  }

  function applyPersistedUiState(savedUi) {
    if (!savedUi || typeof savedUi !== 'object') return;
    if (savedUi.tierVisibility && typeof savedUi.tierVisibility === 'object') {
      for (let t = 0; t <= 5; t += 1) {
        if (savedUi.tierVisibility[t] !== undefined) {
          CORE.tierVisibility[t] = Boolean(savedUi.tierVisibility[t]);
        }
      }
    }
    if (savedUi.gridKey && GRID_MAP[savedUi.gridKey]) {
      ui.gridKey = savedUi.gridKey;
      if (VIEW) VIEW.setOptions({ gridMode: GRID_MAP[ui.gridKey] });
    }
    if (savedUi.stitchExport !== undefined && el['chk-stitch-export']) {
      ui.stitchExport = Boolean(savedUi.stitchExport);
      el['chk-stitch-export'].checked = ui.stitchExport;
    }
    if (savedUi.texMode) {
      setTexMode(savedUi.texMode);
    }
    if (savedUi.texLayer) {
      setTextureLayer(savedUi.texLayer);
    }
    if (savedUi.selectedFace) {
      ui.selectedFace = savedUi.selectedFace;
    }
    if (savedUi.activeSlotId && getTextureSlots().some((s) => s.id === savedUi.activeSlotId)) {
      ui.activeSlotId = savedUi.activeSlotId;
    }
    if (savedUi.activeBoneId && CORE.project.bones.some((b) => b.id === savedUi.activeBoneId)) {
      ui.activeBoneId = savedUi.activeBoneId;
    }
    if (savedUi.audioFilter) {
      setAudioFilter(savedUi.audioFilter);
    }
    if (savedUi.audioOutFormat && el['audio-out-format'] && AUDIO_FORMAT_PROFILES[savedUi.audioOutFormat]) {
      el['audio-out-format'].value = savedUi.audioOutFormat;
    }
    if (savedUi.audioOutDest && el['audio-out-dest'] && (savedUi.audioOutDest === 'workspace' || savedUi.audioOutDest === 'exports')) {
      el['audio-out-dest'].value = savedUi.audioOutDest;
    }
    if (savedUi.studioMode) {
      setStudioMode(savedUi.studioMode, true);
    }
  }

  async function hydrateFromSavedState(savedState) {
    if (!savedState || typeof savedState !== 'object') return false;
    ui.isHydrating = true;
    try {
      if (savedState.model && typeof savedState.model === 'object') {
        if (typeof CORE.restoreProject === 'function') {
          CORE.restoreProject(savedState.model);
        }
        if (el['export-base-name']) {
          el['export-base-name'].value = CORE.project.name || 'base_core';
        }
        if (typeof TEX.ensureSlots === 'function') {
          TEX.ensureSlots(CORE.project);
        }
        const hasSlotsPng = savedState.slotsPng && typeof savedState.slotsPng === 'object' && Object.keys(savedState.slotsPng).length > 0;
        if (hasSlotsPng && typeof TEX.importAllSlotsDataUrls === 'function') {
          await TEX.importAllSlotsDataUrls(savedState.slotsPng);
        } else {
          TEX.paintAllFromMaterials(CORE.project);
        }

        const slots = getTextureSlots();
        ui.activeSlotId = slots[0].id;
        ui.activeBoneId = CORE.project.bones.length ? CORE.project.bones[0].id : null;
        ui.selectedKind = CORE.project.cuboids.length ? 'cuboid' : null;
        ui.selectedId = CORE.project.cuboids.length ? CORE.project.cuboids[0].id : null;
        if (ui.selectedKind === 'cuboid') {
          const cube = getSelectedCuboid();
          if (cube) ui.activeSlotId = getCuboidEffectiveSlotId(cube);
        }

        syncViewportTextures();
        syncViewportScene();
      }

      if (savedState.audio && AUDIO && typeof AUDIO.importState === 'function') {
        await AUDIO.importState(savedState.audio);
      }

      if (PERSIST && typeof PERSIST.applyUiAndTools === 'function') {
        PERSIST.applyUiAndTools(savedState);
      } else if (savedState.ui) {
        applyPersistedUiState(savedState.ui);
      }

      renderAll();
      syncAudioUiFromState();
      return true;
    } finally {
      ui.isHydrating = false;
      clearHistorySafe();
    }
  }

  async function triggerManualSave() {
    if (!PERSIST) return;
    const res = await PERSIST.saveNow({ silent: false });
    if (res && res.ok) {
      showToast('Прогресс студии сохранён', 'success');
    } else {
      showToast(`Ошибка сохранения: ${(res && res.error) || 'сервер недоступен'}`, 'error');
    }
  }

  function closeSnapshotsModal() {
    if (el['snapshots-modal']) {
      el['snapshots-modal'].classList.add('hidden');
    }
  }

  async function openSnapshotsModal() {
    if (!el['snapshots-modal']) return;
    el['snapshots-modal'].classList.remove('hidden');
    await refreshSnapshotsList();
  }

  async function refreshSnapshotsList() {
    const listEl = el['snapshots-list'];
    if (!listEl || !PERSIST) return;
    listEl.innerHTML = '<div class="empty-hint">Загрузка списка снапшотов...</div>';
    try {
      const res = await PERSIST.listSnapshots();
      const items = Array.isArray(res.snapshots) ? res.snapshots : [];
      listEl.innerHTML = '';
      if (!items.length) {
        listEl.innerHTML = '<div class="empty-hint">Снапшотов пока нет. Введите имя выше и нажмите «+ Создать».</div>';
        return;
      }
      for (const snap of items) {
        const snapName = typeof snap === 'string' ? snap : (snap.name || snap.id || 'snapshot');
        const when = typeof snap === 'object' ? (snap.savedAt || snap.createdAt || snap.mtime || '') : '';
        const sizeNote = (typeof snap === 'object' && Number.isFinite(Number(snap.size)))
          ? ` · ${formatBytes(Number(snap.size))}`
          : '';

        const row = document.createElement('div');
        row.className = 'snapshot-item';

        const info = document.createElement('div');
        info.className = 'snapshot-item-info';
        const title = document.createElement('div');
        title.className = 'snapshot-item-name';
        title.textContent = snapName;
        const meta = document.createElement('div');
        meta.className = 'snapshot-item-meta';
        meta.textContent = `${when ? formatShortTime(when) : 'Контрольная точка'}${sizeNote}`;
        info.appendChild(title);
        info.appendChild(meta);

        const restoreBtn = document.createElement('button');
        restoreBtn.type = 'button';
        restoreBtn.className = 'btn btn-sm btn-warn';
        restoreBtn.textContent = 'Восстановить';
        restoreBtn.addEventListener('click', async () => {
          restoreBtn.disabled = true;
          restoreBtn.textContent = 'Загрузка...';
          try {
            const restored = await PERSIST.restoreSnapshot(snapName);
            if (restored && restored.state) {
              await hydrateFromSavedState(restored.state);
            }
            closeSnapshotsModal();
            showToast(`Восстановлен снапшот «${snapName}»`, 'success');
          } catch (err) {
            showToast(`Ошибка восстановления снапшота: ${err.message}`, 'error');
            restoreBtn.disabled = false;
            restoreBtn.textContent = 'Восстановить';
          }
        });

        row.appendChild(info);
        row.appendChild(restoreBtn);
        listEl.appendChild(row);
      }
    } catch (err) {
      listEl.innerHTML = `<div class="empty-hint">Не удалось загрузить снапшоты: ${err.message}</div>`;
    }
  }

  async function createNamedSnapshot() {
    if (!PERSIST) return;
    const input = el['snapshot-name-input'];
    const btn = el['btn-create-snapshot'];
    const rawName = input ? input.value.trim() : '';
    if (btn) btn.disabled = true;
    try {
      const res = await PERSIST.saveSnapshot(rawName);
      if (input) input.value = '';
      showToast(`Снапшот создан: ${res.name || rawName || 'snapshot'}`, 'success');
      await refreshSnapshotsList();
    } catch (err) {
      showToast(`Ошибка создания снапшота: ${err.message}`, 'error');
    } finally {
      if (btn) btn.disabled = false;
    }
  }

  // ========================================================================
  // Audio & Voice Studio Controller (window.StudioAudio)
  // ========================================================================

  function formatBytes(bytes) {
    const n = Number(bytes) || 0;
    if (n <= 0) return '—';
    if (n < 1024) return `${n} B`;
    if (n < 1024 * 1024) return `${(n / 1024).toFixed(1)} KB`;
    return `${(n / (1024 * 1024)).toFixed(2)} MB`;
  }

  function stripAudioExt(name) {
    const base = String(name || 'clip').split('/').pop() || 'clip';
    const idx = base.lastIndexOf('.');
    return idx > 0 ? base.slice(0, idx) : base;
  }

  function setAudioFilter(filterKey) {
    const valid = ['all', 'sounds', 'voice_en', 'voice_ru', 'workspace', 'exports'];
    ui.audioFilter = valid.includes(filterKey) ? filterKey : 'all';
    if (el['audio-filter-pills']) {
      el['audio-filter-pills'].querySelectorAll('.filter-pill').forEach((pill) => {
        pill.classList.toggle('active', pill.getAttribute('data-audio-filter') === ui.audioFilter);
      });
    }
    renderAudioClipList();
  }

  function suggestAudioOutputName(state) {
    if (!el['audio-out-name'] || ui.audioOutNameTouched) return;
    const s = state || (AUDIO ? AUDIO.getState() : null);
    if (!s || !s.activeClip) return;
    const stem = slugify(stripAudioExt(s.activeClip.name));
    const presetTag = slugify((s.fx && s.fx.preset) || 'fx');
    el['audio-out-name'].value = `${stem}_${presetTag}`;
  }

  async function probeClipMetadataIfNeeded(clip) {
    if (!clip || !clip.id) return;
    if (ui.audioClipMeta && ui.audioClipMeta.clipId === clip.id) return;
    try {
      const url = `/api/audio/probe?sourceType=${encodeURIComponent(clip.sourceType)}&relPath=${encodeURIComponent(clip.relPath)}`;
      const res = await fetch(url, { cache: 'no-store' });
      if (!res.ok) return;
      const data = await res.json().catch(() => null);
      if (!data || data.ok === false) return;
      const sr = Number(data.sampleRate || data.sample_rate || (data.probe && data.probe.sample_rate) || 0);
      const ch = Number(data.channels || (data.probe && data.probe.channels) || 0);
      if (sr > 0 || ch > 0) {
        ui.audioClipMeta = { clipId: clip.id, sampleRate: sr || null, channels: ch || null };
        renderAudioHeaderMeta(AUDIO ? AUDIO.getState() : null);
      }
    } catch (_) {
      // Optional metadata probe — ignore silently if unavailable
    }
  }

  function renderAudioHeaderMeta(state) {
    if (!el['audio-active-title'] || !el['audio-active-meta']) return;
    if (!state || !state.activeClip) {
      el['audio-active-title'].textContent = 'Клип не выбран';
      el['audio-active-meta'].textContent = 'Выберите клип слева или перетащите WAV/OGG/MP3';
      return;
    }

    el['audio-active-title'].textContent = `${state.activeClip.name}`;
    const durSec = Number(state.duration || 0).toFixed(2);
    const durTicks = Math.round(Number(state.duration || 0) * 20);
    const parts = [`${durSec} сек`, `${durTicks} тиков (1с = 20т)`];

    if (ui.audioClipMeta && ui.audioClipMeta.clipId === state.activeClip.id) {
      if (ui.audioClipMeta.sampleRate) {
        parts.push(`${ui.audioClipMeta.sampleRate} Гц`);
      }
      if (ui.audioClipMeta.channels) {
        const ch = ui.audioClipMeta.channels;
        parts.push(ch === 1 ? 'Mono (1ch)' : (ch === 2 ? 'Stereo (2ch)' : `${ch}ch`));
      }
    } else if (state.activeClip.ext) {
      parts.push(state.activeClip.ext.toUpperCase());
    }

    el['audio-active-meta'].textContent = parts.join(' · ');
  }

  function renderAudioClipList(state) {
    const listEl = el['audio-clip-list'];
    if (!listEl || !AUDIO) return;
    const s = state || AUDIO.getState();
    const cat = s.catalog || {};
    const query = String(ui.audioSearch || '').trim().toLowerCase();

    let clips = [];
    if (ui.audioFilter === 'all') {
      for (const k of AUDIO.CATEGORIES) {
        if (Array.isArray(cat[k])) clips = clips.concat(cat[k]);
      }
    } else if (Array.isArray(cat[ui.audioFilter])) {
      clips = cat[ui.audioFilter].slice();
    }

    if (query) {
      clips = clips.filter((c) => {
        const hay = `${c.name} ${c.relPath} ${c.ext} ${c.sourceType}`.toLowerCase();
        return hay.includes(query);
      });
    }

    if (el['audio-clip-count']) {
      el['audio-clip-count'].textContent = String(clips.length);
    }

    listEl.innerHTML = '';
    if (!clips.length) {
      listEl.innerHTML = '<div class="empty-hint">Клипы не найдены. Загрузите WAV/OGG или смените фильтр.</div>';
      return;
    }

    const activeId = s.activeClip ? s.activeClip.id : null;
    for (const clip of clips) {
      const item = document.createElement('div');
      item.className = `audio-clip-item${clip.id === activeId ? ' active' : ''}`;
      item.title = clip.relPath;

      const main = document.createElement('div');
      main.className = 'audio-clip-main';
      const name = document.createElement('div');
      name.className = 'audio-clip-name';
      name.textContent = clip.name;

      const sub = document.createElement('div');
      sub.className = 'audio-clip-sub';
      const extText = clip.ext ? `.${clip.ext}` : '';
      sub.textContent = `${AUDIO_CATEGORY_LABELS[clip.sourceType] || clip.sourceType}${extText ? ` · ${extText}` : ''}${clip.size ? ` · ${formatBytes(clip.size)}` : ''}`;

      main.appendChild(name);
      main.appendChild(sub);

      const badge = document.createElement('span');
      badge.className = `audio-cat-badge cat-${clip.sourceType}`;
      badge.textContent = clip.ext || clip.sourceType;

      item.appendChild(main);
      item.appendChild(badge);

      item.addEventListener('click', () => loadAudioClip(clip));
      listEl.appendChild(item);
    }
  }

  function renderAudioPresets(state) {
    const container = el['audio-preset-list'];
    if (!container || !AUDIO) return;
    const s = state || AUDIO.getState();
    const list = AUDIO.listPresets();
    const activePreset = s.fx ? s.fx.preset : 'raw';

    container.innerHTML = '';
    const appendChip = (key, label, isCustom) => {
      const btn = document.createElement('button');
      btn.type = 'button';
      btn.className = `preset-chip${activePreset === key ? ' active' : ''}`;

      const textSpan = document.createElement('span');
      textSpan.textContent = label;
      btn.appendChild(textSpan);

      if (isCustom) {
        const del = document.createElement('span');
        del.className = 'preset-chip-del';
        del.textContent = '×';
        del.title = `Удалить пресет «${key}»`;
        del.addEventListener('click', (e) => {
          e.stopPropagation();
          AUDIO.deleteCustomPreset(key);
          showToast(`Удалён пресет «${key}»`, 'warn');
        });
        btn.appendChild(del);
      }

      btn.addEventListener('click', () => {
        try {
          AUDIO.applyPreset(key);
          suggestAudioOutputName();
        } catch (err) {
          showToast(`Ошибка применения пресета: ${err.message}`, 'error');
        }
      });
      container.appendChild(btn);
    };

    for (const key of list.builtin) {
      appendChip(key, AUDIO_PRESET_LABELS[key] || key, false);
    }
    for (const key of list.custom) {
      appendChip(key, key, true);
    }
  }

  function syncAudioUiFromState(stateArg) {
    if (!AUDIO) return;
    const state = stateArg || AUDIO.getState();

    // Detect clip switch to refresh optional metadata & output name suggestion
    const curClipId = state.activeClip ? state.activeClip.id : null;
    if (curClipId && curClipId !== ui.audioLastClipId) {
      ui.audioLastClipId = curClipId;
      ui.audioOutNameTouched = false;
      suggestAudioOutputName(state);
      probeClipMetadataIfNeeded(state.activeClip);
    }

    renderAudioHeaderMeta(state);
    renderAudioClipList(state);
    renderAudioPresets(state);

    // Transport buttons
    if (el['btn-audio-play']) {
      el['btn-audio-play'].textContent = state.isPlaying ? '⏹ Стоп' : '▶ Играть';
      el['btn-audio-play'].classList.toggle('btn-warn', state.isPlaying);
      el['btn-audio-play'].classList.toggle('btn-primary', !state.isPlaying);
      el['btn-audio-play'].disabled = !state.activeClip;
    }
    if (el['btn-audio-loop']) {
      el['btn-audio-loop'].classList.toggle('active', Boolean(state.loop));
    }
    if (el['btn-audio-bypass']) {
      el['btn-audio-bypass'].classList.toggle('active', Boolean(state.bypass));
    }
    if (el['btn-audio-reset-trim']) {
      el['btn-audio-reset-trim'].disabled = !state.activeClip;
    }

    // Trim inputs + live tick equivalents
    const tStart = Number(state.fx ? state.fx.trimStart : 0) || 0;
    const tEnd = Number(state.fx ? state.fx.trimEnd : state.duration || 0) || 0;
    const maxDur = Number(state.duration || 0);

    if (el['audio-trim-start'] && document.activeElement !== el['audio-trim-start']) {
      el['audio-trim-start'].max = String(round2(maxDur));
      el['audio-trim-start'].value = tStart.toFixed(2);
    }
    if (el['audio-trim-end'] && document.activeElement !== el['audio-trim-end']) {
      el['audio-trim-end'].max = String(round2(maxDur));
      el['audio-trim-end'].value = tEnd.toFixed(2);
    }
    if (el['audio-trim-start-ticks']) {
      el['audio-trim-start-ticks'].textContent = `${Math.round(tStart * 20)} т`;
    }
    if (el['audio-trim-end-ticks']) {
      el['audio-trim-end-ticks'].textContent = `${Math.round(tEnd * 20)} т`;
    }
    if (el['audio-trim-dur-info']) {
      const span = Math.max(0, tEnd - tStart);
      el['audio-trim-dur-info'].textContent = `Выделено: ${span.toFixed(2)} с (${Math.round(span * 20)} т)`;
    }

    // FX sliders & readouts
    const curFx = state.fx || {};
    for (const ctrl of AUDIO_FX_CONTROLS) {
      const val = curFx[ctrl.key] !== undefined ? Number(curFx[ctrl.key]) : 0;
      const inputEl = el[ctrl.id];
      if (inputEl && document.activeElement !== inputEl) {
        inputEl.value = String(val);
      }
      if (el[ctrl.valId]) {
        el[ctrl.valId].textContent = ctrl.fmt(val);
      }
    }
    if (el['fx-loudnorm']) {
      el['fx-loudnorm'].checked = Boolean(curFx.loudnorm);
    }

    if (el['btn-audio-render']) {
      el['btn-audio-render'].disabled = !state.activeClip || Boolean(state.isBusy);
    }
  }

  function updateAudioMeter(data) {
    if (!el['audio-meter-fill']) return;
    const peak = data ? clamp(Number(data.peak) || 0, 0, 1) : 0;
    const pct = Math.round(peak * 100);
    el['audio-meter-fill'].style.width = `${pct}%`;
    el['audio-meter-fill'].classList.toggle('hot', peak >= 0.75 && peak < 0.95);
    el['audio-meter-fill'].classList.toggle('clip', peak >= 0.95);
    if (el['audio-meter-db']) {
      el['audio-meter-db'].textContent = (data && data.playing && Number(data.db) > -90)
        ? `${Number(data.db).toFixed(1)} dB`
        : '-∞ dB';
    }
  }

  async function loadAudioCatalog(showFeedback) {
    if (!AUDIO) return;
    try {
      await AUDIO.refreshCatalog();
      ui.audioCatalogLoaded = true;
      renderAudioClipList();
      if (showFeedback) {
        showToast('Аудио-каталог обновлён', 'info');
      }
    } catch (err) {
      if (el['audio-clip-list']) {
        el['audio-clip-list'].innerHTML = `<div class="empty-hint">Не удалось загрузить каталог: ${err.message}</div>`;
      }
      if (showFeedback) {
        showToast(`Ошибка загрузки каталога аудио: ${err.message}`, 'warn');
      }
    }
  }

  async function loadAudioClip(clip) {
    if (!AUDIO || !clip) return;
    try {
      const res = await AUDIO.loadClip(clip);
      if (res && res.clip && res.buffer) {
        ui.audioClipMeta = {
          clipId: res.clip.id,
          sampleRate: res.buffer.sampleRate,
          channels: res.buffer.numberOfChannels
        };
      }
      ui.audioOutNameTouched = false;
      syncAudioUiFromState();
      suggestAudioOutputName();
    } catch (err) {
      showToast(`Ошибка загрузки клипа: ${err.message}`, 'error');
    }
  }

  async function uploadAudioFiles(fileList) {
    if (!AUDIO || !fileList || !fileList.length) return;
    for (const file of Array.from(fileList)) {
      try {
        const res = await AUDIO.uploadFile(file, 'workspace');
        showToast(`Загружен аудиофайл: ${file.name}`, 'success');
        if (res && res.clip) {
          ui.audioOutNameTouched = false;
          suggestAudioOutputName();
        }
      } catch (err) {
        showToast(`Ошибка загрузки ${file.name}: ${err.message}`, 'error');
      }
    }
  }

  async function renderAudioWithFfmpeg() {
    if (!AUDIO) return;
    const state = AUDIO.getState();
    if (!state.activeClip) {
      showToast('Сначала выберите аудиоклип для обработки', 'warn');
      return;
    }

    const profileKey = (el['audio-out-format'] && el['audio-out-format'].value) || 'wav_16k_mono';
    const profile = AUDIO_FORMAT_PROFILES[profileKey] || AUDIO_FORMAT_PROFILES.wav_16k_mono;
    const saveTo = (el['audio-out-dest'] && el['audio-out-dest'].value === 'exports') ? 'exports' : 'workspace';
    const outputName = (el['audio-out-name'] && el['audio-out-name'].value.trim()) ||
      `${slugify(stripAudioExt(state.activeClip.name))}_${slugify(state.fx.preset || 'fx')}`;

    const btn = el['btn-audio-render'];
    const prevText = btn ? btn.textContent : '';
    if (btn) {
      btn.disabled = true;
      btn.textContent = '⏳ Обработка FFmpeg...';
    }

    try {
      const result = await AUDIO.renderOnServer({
        outputName,
        format: profile.format,
        sampleRate: profile.sampleRate,
        channels: profile.channels,
        saveTo
      });

      const outName = result.filename || `${outputName}.${profile.format}`;
      const outUrl = result.url || (saveTo === 'exports' ? `/exports/audio/${encodeURIComponent(outName)}` : `/workspace/audio/${encodeURIComponent(outName)}`);
      const renderedClip = result.clip || {
        sourceType: saveTo,
        relPath: result.relPath || outName,
        name: outName,
        url: outUrl
      };
      ui.audioLastRendered = { clip: renderedClip, url: outUrl, filename: outName };

      if (el['audio-render-result']) {
        el['audio-render-result'].classList.remove('hidden');
      }
      if (el['audio-render-result-text']) {
        el['audio-render-result-text'].textContent = `${result.savedPath || outName} (${profile.format.toUpperCase()} ${profile.sampleRate}Hz ${profile.channels === 1 ? 'Mono' : 'Stereo'})`;
      }
      if (el['link-audio-render-download']) {
        el['link-audio-render-download'].href = outUrl;
        el['link-audio-render-download'].setAttribute('download', outName);
      }

      showToast(`FFmpeg рендер готов: ${outName}`, 'success');
    } catch (err) {
      showToast(`Ошибка FFmpeg рендера: ${err.message}`, 'error');
    } finally {
      if (btn) {
        btn.textContent = prevText || '⚡ Применить FX и сохранить (FFmpeg)';
        btn.disabled = !AUDIO.getState().activeClip;
      }
    }
  }

  function bindAudioEvents() {
    if (!AUDIO) return;

    if (el['btn-audio-refresh']) {
      el['btn-audio-refresh'].addEventListener('click', () => loadAudioCatalog(true));
    }

    if (el['audio-filter-pills']) {
      el['audio-filter-pills'].addEventListener('click', (e) => {
        const pill = e.target.closest('.filter-pill');
        if (!pill) return;
        setAudioFilter(pill.getAttribute('data-audio-filter'));
      });
    }

    if (el['audio-search']) {
      el['audio-search'].addEventListener('input', (e) => {
        ui.audioSearch = e.target.value || '';
        renderAudioClipList();
      });
    }

    if (el['btn-audio-upload'] && el['audio-upload-input']) {
      el['btn-audio-upload'].addEventListener('click', () => {
        el['audio-upload-input'].value = '';
        el['audio-upload-input'].click();
      });
      el['audio-upload-input'].addEventListener('change', (e) => {
        if (e.target.files && e.target.files.length) {
          uploadAudioFiles(e.target.files);
        }
      });
    }

    // Drag & Drop upload onto catalog pane
    if (el['audio-catalog-pane']) {
      const pane = el['audio-catalog-pane'];
      pane.addEventListener('dragenter', (e) => {
        e.preventDefault();
        ui.audioDragCounter += 1;
        pane.classList.add('drag-over');
      });
      pane.addEventListener('dragover', (e) => {
        e.preventDefault();
      });
      pane.addEventListener('dragleave', () => {
        ui.audioDragCounter = Math.max(0, ui.audioDragCounter - 1);
        if (ui.audioDragCounter === 0) pane.classList.remove('drag-over');
      });
      pane.addEventListener('drop', (e) => {
        e.preventDefault();
        ui.audioDragCounter = 0;
        pane.classList.remove('drag-over');
        if (e.dataTransfer && e.dataTransfer.files && e.dataTransfer.files.length) {
          uploadAudioFiles(e.dataTransfer.files);
        }
      });
    }

    // Transport buttons
    if (el['btn-audio-play']) {
      el['btn-audio-play'].addEventListener('click', () => {
        AUDIO.togglePlay().catch((err) => showToast(`Ошибка воспроизведения: ${err.message}`, 'error'));
      });
    }
    if (el['btn-audio-loop']) {
      el['btn-audio-loop'].addEventListener('click', () => {
        AUDIO.setLoop(!AUDIO.getState().loop);
      });
    }
    if (el['btn-audio-bypass']) {
      el['btn-audio-bypass'].addEventListener('click', () => {
        AUDIO.setBypass(!AUDIO.getState().bypass);
      });
    }
    if (el['btn-audio-reset-trim']) {
      el['btn-audio-reset-trim'].addEventListener('click', () => {
        const s = AUDIO.getState();
        AUDIO.setFx({ trimStart: 0, trimEnd: s.duration || 0 });
      });
    }

    const applyTrimInputs = () => {
      const start = num(el['audio-trim-start'] ? el['audio-trim-start'].value : 0, 0);
      const end = num(el['audio-trim-end'] ? el['audio-trim-end'].value : 0, 0);
      AUDIO.setFx({ trimStart: start, trimEnd: end });
    };
    if (el['audio-trim-start']) {
      el['audio-trim-start'].addEventListener('change', applyTrimInputs);
    }
    if (el['audio-trim-end']) {
      el['audio-trim-end'].addEventListener('change', applyTrimInputs);
    }

    // Rendered result quick Play
    if (el['btn-audio-render-play']) {
      el['btn-audio-render-play'].addEventListener('click', async () => {
        if (!ui.audioLastRendered || !ui.audioLastRendered.clip) return;
        await loadAudioClip(ui.audioLastRendered.clip);
        AUDIO.play(0).catch((err) => showToast(`Ошибка воспроизведения: ${err.message}`, 'error'));
      });
    }

    // Presets save & FX reset
    if (el['btn-audio-save-preset']) {
      el['btn-audio-save-preset'].addEventListener('click', () => {
        const name = window.prompt('Имя нового FX-пресета:', 'my_preset');
        if (name === null) return;
        try {
          AUDIO.saveCustomPreset(name);
          showToast(`Сохранён FX-пресет «${name.trim()}»`, 'success');
        } catch (err) {
          showToast(`Не удалось сохранить пресет: ${err.message}`, 'warn');
        }
      });
    }

    if (el['btn-audio-reset-fx']) {
      el['btn-audio-reset-fx'].addEventListener('click', () => {
        AUDIO.resetFx();
        showToast('FX параметры сброшены (Raw)', 'info');
      });
    }

    // Live FX sliders
    for (const ctrl of AUDIO_FX_CONTROLS) {
      const slider = el[ctrl.id];
      if (!slider) continue;
      slider.addEventListener('input', (e) => {
        const v = num(e.target.value, 0);
        if (el[ctrl.valId]) el[ctrl.valId].textContent = ctrl.fmt(v);
        AUDIO.updateFx(ctrl.key, v);
      });
    }

    if (el['fx-loudnorm']) {
      el['fx-loudnorm'].addEventListener('change', (e) => {
        AUDIO.updateFx('loudnorm', Boolean(e.target.checked));
      });
    }

    if (el['audio-out-name']) {
      el['audio-out-name'].addEventListener('input', () => {
        ui.audioOutNameTouched = true;
      });
    }

    if (el['btn-audio-render']) {
      el['btn-audio-render'].addEventListener('click', renderAudioWithFfmpeg);
    }
  }

  // ========================================================================
  // Bootstrap
  // ========================================================================

  async function init() {
    cacheElements();

    if (!CORE || !VIEW || !TEX) {
      showToast('Не загружены модули студии (geo_core / viewport / texture_studio).', 'error');
      return;
    }

    // Initialize Texture Studio with Albedo, Glowmask & Interactive UV Overlay canvases
    const texCallbacks = {
      onBeforeTextureEdit(label) {
        recordHistorySnapshot(label || 'Рисование текстуры');
      },
      onBeforeUvEdit(label) {
        recordHistorySnapshot(label || 'Правка UV-рамки');
      },
      onTextureChanged() {
        syncViewportTextures();
        updateTexSizeInfo();
        renderTextureSlotsUI();
        renderUvOverlay();
        markProgressDirty('texture');
      },
      onUvChanged(cuboidId, face, uvRect) {
        const targetId = cuboidId || (ui.selectedKind === 'cuboid' ? ui.selectedId : null);
        if (face && ['all', 'north', 'south', 'east', 'west', 'up', 'down'].includes(face)) {
          ui.selectedFace = face;
        }
        if (targetId && uvRect && typeof uvRect === 'object') {
          const u = uvRect.u !== undefined ? uvRect.u : (Array.isArray(uvRect.uv) ? uvRect.uv[0] : undefined);
          const v = uvRect.v !== undefined ? uvRect.v : (Array.isArray(uvRect.uv) ? uvRect.uv[1] : undefined);
          const w = uvRect.w !== undefined ? uvRect.w : (Array.isArray(uvRect.uv_size) ? uvRect.uv_size[0] : undefined);
          const h = uvRect.h !== undefined ? uvRect.h : (Array.isArray(uvRect.uv_size) ? uvRect.uv_size[1] : undefined);
          if (u !== undefined && v !== undefined && w !== undefined && h !== undefined) {
            applyCuboidFaceUV(targetId, ui.selectedFace, u, v, w, h);
            markProgressDirty('uv');
            return;
          }
        }
        renderUvFields();
        renderUvOverlay();
        syncViewportScene();
        markProgressDirty('uv');
      },
      onColorPicked(hex) {
        setTextureColor(hex);
        TEX.setTool('pencil');
        el['tex-tools'].querySelectorAll('.tool-btn').forEach((b) => {
          b.classList.toggle('active', b.getAttribute('data-tool') === 'pencil');
        });
        el['tex-active-tool-label'].textContent = TOOL_LABELS.pencil;
      },
      onCursorMove(x, y, hex) {
        el['tex-cursor-info'].textContent = x >= 0 ? `x:${x} y:${y}${hex ? ` ${hex}` : ''}` : 'x:— y:—';
      },
      getProject() {
        return CORE.project;
      },
      getSelectedCuboid() {
        return getSelectedCuboid();
      },
      getSelectedFace() {
        return ui.selectedFace;
      }
    };

    if (typeof TEX.renderUvOverlay === 'function' || TEX.init.length >= 4) {
      TEX.init(el.texCanvas, el.texGlowCanvas, el.uvOverlayCanvas, texCallbacks);
    } else {
      TEX.init(el.texCanvas, el.texGlowCanvas, texCallbacks);
    }

    // Initialize 3D Viewport
    VIEW.init(
      el['studio-viewport'],
      (cuboidId) => {
        if (cuboidId) {
          selectObject('cuboid', cuboidId);
        } else {
          selectObject(null, null);
        }
      },
      (file, cuboidId, faceName) => {
        ui.dragCounter = 0;
        el['viewport-drop-overlay'].classList.add('hidden');
        importPngFile(file, cuboidId, faceName, null);
      }
    );

    // Sync initial viewport options with UI defaults
    VIEW.setOptions({
      gridMode: GRID_MAP[ui.gridKey],
      showAxes: ui.showAxes,
      showPivots: ui.showPivots,
      showPorts: ui.showPorts,
      showEmissive: ui.showEmissive,
      animEnabled: ui.animEnabled,
      ringSpeed: 1.0,
      crystalAmp: CRYSTAL_AMP_BASE
    });

    // React to StudioCore events (always mark dirty unless hydrating)
    CORE.onChange((reason) => {
      markProgressDirty(`model:${reason || 'update'}`);
      if (ui.suppressCoreRender) return;
      renderAll();
    });

    // Initialize Audio Studio engine
    if (AUDIO) {
      AUDIO.init({
        onChange(snap) {
          syncAudioUiFromState(snap);
          if (snap && PERSISTENT_AUDIO_REASONS.has(snap.reason)) {
            markProgressDirty(`audio:${snap.reason}`);
          }
        },
        onMeter(data) {
          updateAudioMeter(data);
        }
      });
      if (el['audio-waveform-canvas']) {
        AUDIO.bindWaveformCanvas(el['audio-waveform-canvas']);
      }
    }

    // Initialize Extensible Tools Registry tabs
    if (REGISTRY) {
      renderCustomToolTabs();
      REGISTRY.onRegister(() => {
        renderCustomToolTabs();
      });
    }

    // Initialize Persistent Project Storage
    if (PERSIST) {
      PERSIST.init({
        onStatusChange: updateSaveStatusPill,
        getUiState: collectUiStateForPersistence,
        applyUiState: applyPersistedUiState
      });
    }

    // Initialize Undo / Redo History Manager
    initHistoryManager();

    // Load default Base Core project (guarded so initial bootstrap does not trigger dirty)
    ui.isHydrating = true;
    try {
      CORE.initDefaultProject();
      el['export-base-name'].value = CORE.project.name;

      if (typeof TEX.ensureSlots === 'function') {
        TEX.ensureSlots(CORE.project);
      } else {
        TEX.resizeAtlas(CORE.project.textureWidth || 128, CORE.project.textureHeight || 128, true);
      }
      TEX.paintAllFromMaterials(CORE.project);

      ui.activeSlotId = getTextureSlots()[0].id;
      ui.activeBoneId = CORE.project.bones.length ? CORE.project.bones[0].id : null;
      ui.selectedKind = CORE.project.cuboids.length ? 'cuboid' : null;
      ui.selectedId = CORE.project.cuboids.length ? CORE.project.cuboids[0].id : null;
      if (ui.selectedKind === 'cuboid') {
        const cube = getSelectedCuboid();
        if (cube) ui.activeSlotId = getCuboidEffectiveSlotId(cube);
      }

      bindEvents();
      setTexMode(ui.texMode);
      renderAll();
      syncAudioUiFromState();
    } finally {
      ui.isHydrating = false;
    }

    // Populate mod asset dropdowns & audio catalog asynchronously
    fetchModGeos();
    fetchModTextures();
    loadAudioCatalog(false);

    // Attempt to restore persisted project state from server
    let restoredFromDisk = false;
    if (PERSIST && typeof PERSIST.loadSaved === 'function') {
      try {
        const loaded = await PERSIST.loadSaved();
        if (loaded && loaded.exists && loaded.state) {
          await hydrateFromSavedState(loaded.state);
          restoredFromDisk = true;
        }
      } catch (err) {
        console.warn('[App] Could not hydrate saved project state:', err);
      }
    }

    // Ensure history starts clean after initial project bootstrap & hydration
    clearHistorySafe();

    showToast(
      restoredFromDisk
        ? 'Восстановлен сохранённый проект BaseNexus Studio'
        : 'BaseNexus Web Studio готов к работе',
      'success'
    );
  }

  if (document.readyState === 'loading') {
    document.addEventListener('DOMContentLoaded', init);
  } else {
    init();
  }
})();
