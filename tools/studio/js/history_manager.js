/* BaseNexus Web Studio — Synchronous Undo/Redo History Manager
 * Attaches window.StudioHistory
 * Zero-dependency, synchronous snapshot stack with leading-edge burst debounce.
 */
(function (global) {
  "use strict";

  let undoStack = [];
  let redoStack = [];
  let maxSteps = 40;
  let isRestoring = false;

  let captureFn = null;
  let restoreFn = null;
  let onChangeFn = null;

  let lastBurstTs = 0;
  let lastBurstLabel = null;

  function getInfo() {
    const topUndo = undoStack.length > 0 ? undoStack[undoStack.length - 1] : null;
    const topRedo = redoStack.length > 0 ? redoStack[redoStack.length - 1] : null;
    return {
      canUndo: undoStack.length > 0,
      canRedo: redoStack.length > 0,
      undoCount: undoStack.length,
      redoCount: redoStack.length,
      undoLabel: topUndo ? topUndo.label : null,
      redoLabel: topRedo ? topRedo.label : null
    };
  }

  function notify() {
    if (typeof onChangeFn === "function") {
      try {
        onChangeFn(getInfo());
      } catch (err) {
        if (typeof console !== "undefined" && console.error) {
          console.error("[StudioHistory] onChange error:", err);
        }
      }
    }
  }

  function init(opts) {
    const o = opts && typeof opts === "object" ? opts : {};
    const parsedMax = Math.round(Number(o.maxSteps));
    maxSteps = Number.isFinite(parsedMax) && parsedMax >= 1 ? parsedMax : 40;
    captureFn = typeof o.capture === "function" ? o.capture : null;
    restoreFn = typeof o.restore === "function" ? o.restore : null;
    onChangeFn = typeof o.onChange === "function" ? o.onChange : null;

    undoStack = [];
    redoStack = [];
    isRestoring = false;
    lastBurstTs = 0;
    lastBurstLabel = null;

    notify();
    return getInfo();
  }

  function pushSnapshot(label) {
    if (isRestoring || typeof captureFn !== "function") return false;
    const snapshot = captureFn();
    const entry = {
      label: label ? String(label) : "Изменение",
      snapshot,
      ts: Date.now()
    };
    undoStack.push(entry);
    while (undoStack.length > maxSteps) {
      undoStack.shift();
    }
    redoStack.length = 0;
    lastBurstTs = 0;
    lastBurstLabel = null;
    notify();
    return true;
  }

  function pushDebounced(label, windowMs) {
    if (isRestoring || typeof captureFn !== "function") return false;
    const now = Date.now();
    const win = windowMs !== undefined && Number.isFinite(Number(windowMs))
      ? Math.max(0, Number(windowMs))
      : 600;
    const lbl = label ? String(label) : "Изменение";

    let pushed = false;
    if ((now - lastBurstTs) > win || lastBurstLabel !== lbl) {
      pushed = pushSnapshot(lbl);
    }
    lastBurstTs = now;
    lastBurstLabel = lbl;
    return pushed;
  }

  function undo() {
    if (undoStack.length === 0 || isRestoring || typeof captureFn !== "function" || typeof restoreFn !== "function") {
      return false;
    }
    const entry = undoStack.pop();
    const current = captureFn();
    redoStack.push({
      label: entry.label,
      snapshot: current,
      ts: Date.now()
    });
    while (redoStack.length > maxSteps) {
      redoStack.shift();
    }

    lastBurstTs = 0;
    lastBurstLabel = null;

    isRestoring = true;
    try {
      restoreFn(entry.snapshot);
    } finally {
      isRestoring = false;
    }

    notify();
    return entry;
  }

  function redo() {
    if (redoStack.length === 0 || isRestoring || typeof captureFn !== "function" || typeof restoreFn !== "function") {
      return false;
    }
    const entry = redoStack.pop();
    const current = captureFn();
    undoStack.push({
      label: entry.label,
      snapshot: current,
      ts: Date.now()
    });
    while (undoStack.length > maxSteps) {
      undoStack.shift();
    }

    lastBurstTs = 0;
    lastBurstLabel = null;

    isRestoring = true;
    try {
      restoreFn(entry.snapshot);
    } finally {
      isRestoring = false;
    }

    notify();
    return entry;
  }

  function clear() {
    undoStack = [];
    redoStack = [];
    lastBurstTs = 0;
    lastBurstLabel = null;
    notify();
  }

  function isRestoringState() {
    return Boolean(isRestoring);
  }

  const api = {
    init,
    pushSnapshot,
    pushDebounced,
    undo,
    redo,
    clear,
    isRestoringState,
    getInfo
  };

  if (global) {
    global.StudioHistory = api;
  }
  if (typeof window !== "undefined") {
    window.StudioHistory = api;
  }
})(typeof window !== "undefined" ? window : (typeof globalThis !== "undefined" ? globalThis : this));
