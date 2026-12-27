/* BaseNexus Web Studio — Texture Studio Module
 * Attaches window.StudioTextures
 * Multi-slot independent PNG buffers + interactive UV frame editor + pixel painting.
 * Strictly client-side pixel atlas editing & stylized preview swatches (never modifies mod files).
 */
(function () {
  "use strict";

  const FACE_NAMES = ["north", "south", "east", "west", "up", "down"];
  const FACE_SHORT = { north: "N", south: "S", east: "E", west: "W", up: "U", down: "D" };
  const HANDLE_PX = 6;       // Visual bottom-right resize handle size in screen px
  const HANDLE_HIT_PX = 12;  // Generous hit radius in screen px for mouse & touch

  const slotBuffers = new Map(); // slotId -> { albedoCanvas, glowCanvas, albedoCtx, glowCtx, width, height }

  const state = {
    albedoCanvas: null,
    glowCanvas: null,
    uvOverlayCanvas: null,
    albedoCtx: null,
    glowCtx: null,
    uvOverlayCtx: null,
    uvResizeObserver: null,

    activeSlotId: "slot_base",
    width: 128,
    height: 128,

    interactionMode: "paint", // 'uv' | 'paint'
    tool: "pencil",           // 'pencil' | 'eraser' | 'fill' | 'picker'
    color: "#38bdf8",
    layer: "albedo",          // 'albedo' | 'glow'
    brushSize: 1,             // 1..4

    drawing: false,
    activePointerLayer: null,
    lastPx: -1,
    lastPy: -1,

    // Interactive UV drag/resize state
    uvDrag: null,
    lastOverlayArgs: { project: null, selectedCuboidId: null, selectedFace: "all" },

    // Bound DOM guards to avoid duplicate listeners on re-init
    boundAlbedoCanvas: null,
    boundGlowCanvas: null,
    boundUvCanvas: null,
    windowListenersBound: false,

    // Callbacks / providers
    onTextureChanged: null,
    onBeforeTextureEdit: null,
    onUvChanged: null,
    onBeforeUvEdit: null,
    onColorPicked: null,
    onCursorMove: null,
    getProject: null,
    getSelectedCuboid: null,
    getSelectedFace: null
  };

  function hashString(str) {
    let h = 2166136261 >>> 0;
    const s = String(str || "");
    for (let i = 0; i < s.length; i++) {
      h ^= s.charCodeAt(i);
      h = Math.imul(h, 16777619);
    }
    return h >>> 0;
  }

  function makeRng(seed) {
    let s = (seed >>> 0) || 1;
    return function () {
      s ^= s << 13;
      s ^= s >>> 17;
      s ^= s << 5;
      return ((s >>> 0) % 10000) / 10000;
    };
  }

  function clamp(v, min, max) {
    return v < min ? min : (v > max ? max : v);
  }

  function fmtNum(n) {
    const r = Math.round((Number(n) || 0) * 100) / 100;
    return Number.isInteger(r) ? String(r) : String(r);
  }

  function hexToRgba(hex, alpha) {
    const raw = String(hex || "#ffffff").replace(/^#/, "");
    let r = 255, g = 255, b = 255;
    if (raw.length === 3) {
      r = parseInt(raw[0] + raw[0], 16);
      g = parseInt(raw[1] + raw[1], 16);
      b = parseInt(raw[2] + raw[2], 16);
    } else if (raw.length >= 6) {
      r = parseInt(raw.slice(0, 2), 16);
      g = parseInt(raw.slice(2, 4), 16);
      b = parseInt(raw.slice(4, 6), 16);
    }
    return [
      Number.isNaN(r) ? 255 : r,
      Number.isNaN(g) ? 255 : g,
      Number.isNaN(b) ? 255 : b,
      alpha === undefined ? 255 : alpha
    ];
  }

  function rgbaToHex(r, g, b) {
    const h = (n) => clamp(Math.round(n), 0, 255).toString(16).padStart(2, "0");
    return "#" + h(r) + h(g) + h(b);
  }

  function shadeHex(hex, delta) {
    const [r, g, b] = hexToRgba(hex, 255);
    return [
      clamp(Math.round(r + delta), 0, 255),
      clamp(Math.round(g + delta), 0, 255),
      clamp(Math.round(b + delta), 0, 255)
    ];
  }

  function configureCtx(ctx) {
    if (!ctx) return;
    ctx.imageSmoothingEnabled = false;
  }

  function createOffscreenCanvas(w, h) {
    const c = document.createElement("canvas");
    c.width = w;
    c.height = h;
    const ctx = c.getContext("2d");
    configureCtx(ctx);
    return { canvas: c, ctx };
  }

  function createSlotBuffer(w, h) {
    const safeW = clamp(Math.round(Number(w) || 128), 8, 1024);
    const safeH = clamp(Math.round(Number(h) || 128), 8, 1024);
    const a = createOffscreenCanvas(safeW, safeH);
    const g = createOffscreenCanvas(safeW, safeH);
    return {
      albedoCanvas: a.canvas,
      glowCanvas: g.canvas,
      albedoCtx: a.ctx,
      glowCtx: g.ctx,
      width: safeW,
      height: safeH
    };
  }

  function resizeSlotBuffer(slotId, newW, newH) {
    const w = clamp(Math.round(Number(newW) || 128), 8, 1024);
    const h = clamp(Math.round(Number(newH) || 128), 8, 1024);
    let buf = slotBuffers.get(slotId);
    if (!buf) {
      buf = createSlotBuffer(w, h);
      slotBuffers.set(slotId, buf);
      return buf;
    }
    if (buf.width === w && buf.height === h) {
      return buf;
    }

    const oldA = createOffscreenCanvas(buf.width, buf.height);
    oldA.ctx.drawImage(buf.albedoCanvas, 0, 0);
    const oldG = createOffscreenCanvas(buf.width, buf.height);
    oldG.ctx.drawImage(buf.glowCanvas, 0, 0);

    buf.albedoCanvas.width = w;
    buf.albedoCanvas.height = h;
    buf.glowCanvas.width = w;
    buf.glowCanvas.height = h;
    buf.width = w;
    buf.height = h;
    buf.albedoCtx = buf.albedoCanvas.getContext("2d");
    buf.glowCtx = buf.glowCanvas.getContext("2d");
    configureCtx(buf.albedoCtx);
    configureCtx(buf.glowCtx);

    if (oldA.canvas.width > 0 && oldA.canvas.height > 0) {
      buf.albedoCtx.drawImage(oldA.canvas, 0, 0);
    }
    if (oldG.canvas.width > 0 && oldG.canvas.height > 0) {
      buf.glowCtx.drawImage(oldG.canvas, 0, 0);
    }
    return buf;
  }

  function ensureActiveBuffer() {
    let buf = slotBuffers.get(state.activeSlotId);
    if (!buf) {
      buf = createSlotBuffer(state.width || 128, state.height || 128);
      slotBuffers.set(state.activeSlotId, buf);
    }
    return buf;
  }

  // Copy visible canvases -> active slot offscreen buffer
  function flushVisibleToActiveSlot() {
    const buf = slotBuffers.get(state.activeSlotId);
    if (!buf) return;
    if (state.albedoCanvas && state.albedoCanvas.width === buf.width && state.albedoCanvas.height === buf.height) {
      configureCtx(buf.albedoCtx);
      buf.albedoCtx.clearRect(0, 0, buf.width, buf.height);
      buf.albedoCtx.drawImage(state.albedoCanvas, 0, 0);
    }
    if (
      state.glowCanvas &&
      state.glowCanvas !== state.albedoCanvas &&
      state.glowCanvas.width === buf.width &&
      state.glowCanvas.height === buf.height
    ) {
      configureCtx(buf.glowCtx);
      buf.glowCtx.clearRect(0, 0, buf.width, buf.height);
      buf.glowCtx.drawImage(state.glowCanvas, 0, 0);
    }
  }

  // Copy active slot offscreen buffer -> visible canvases
  function syncActiveSlotToVisible() {
    const buf = ensureActiveBuffer();
    state.width = buf.width;
    state.height = buf.height;

    if (state.albedoCanvas) {
      if (state.albedoCanvas.width !== buf.width || state.albedoCanvas.height !== buf.height) {
        state.albedoCanvas.width = buf.width;
        state.albedoCanvas.height = buf.height;
        state.albedoCtx = state.albedoCanvas.getContext("2d");
      }
      configureCtx(state.albedoCtx);
      state.albedoCtx.clearRect(0, 0, buf.width, buf.height);
      state.albedoCtx.drawImage(buf.albedoCanvas, 0, 0);
    }

    if (state.glowCanvas && state.glowCanvas !== state.albedoCanvas) {
      if (state.glowCanvas.width !== buf.width || state.glowCanvas.height !== buf.height) {
        state.glowCanvas.width = buf.width;
        state.glowCanvas.height = buf.height;
        state.glowCtx = state.glowCanvas.getContext("2d");
      }
      configureCtx(state.glowCtx);
      state.glowCtx.clearRect(0, 0, buf.width, buf.height);
      state.glowCtx.drawImage(buf.glowCanvas, 0, 0);
    }
  }

  function getProjectSlots(project) {
    if (project && Array.isArray(project.textureSlots) && project.textureSlots.length > 0) {
      return project.textureSlots;
    }
    const tw = Math.max(8, Number((project && (project.textureWidth || project.texture_width)) || state.width || 128));
    const th = Math.max(8, Number((project && (project.textureHeight || project.texture_height)) || state.height || 128));
    return [{ id: "slot_base", name: "Base", width: tw, height: th }];
  }

  function getCuboidSlotId(cuboid, project) {
    if (cuboid && window.StudioCore && typeof window.StudioCore.getCuboidTextureSlotId === "function") {
      try {
        const sid = window.StudioCore.getCuboidTextureSlotId(cuboid, project);
        if (sid) return String(sid);
      } catch (_) {}
    }
    if (cuboid && window.StudioCore && typeof window.StudioCore.getCuboidTextureSlot === "function") {
      try {
        const slot = window.StudioCore.getCuboidTextureSlot(cuboid, project);
        if (slot && slot.id) return String(slot.id);
      } catch (_) {}
    }
    if (cuboid && (cuboid.textureSlotId || cuboid.textureSlot)) {
      return String(cuboid.textureSlotId || cuboid.textureSlot);
    }
    if (cuboid && project && Array.isArray(project.bones)) {
      const bone = project.bones.find((b) => b && (b.id === cuboid.boneId || b.name === cuboid.bone));
      if (bone && (bone.textureSlotId || bone.textureSlot)) {
        return String(bone.textureSlotId || bone.textureSlot);
      }
    }
    if (project && Array.isArray(project.textureSlots) && project.textureSlots.length > 0) {
      const base = project.textureSlots.find((s) => s && s.id === "slot_base") || project.textureSlots[0];
      if (base && base.id) return String(base.id);
    }
    if (slotBuffers.has("slot_base")) return "slot_base";
    const first = slotBuffers.keys().next();
    return first.done ? "slot_base" : first.value;
  }

  function ensureSlots(project) {
    // Keep any live strokes on the currently active visible canvas before resizing/switching
    flushVisibleToActiveSlot();

    const slots = getProjectSlots(project);
    const validIds = new Set();

    for (const s of slots) {
      if (!s || !s.id) continue;
      const sid = String(s.id);
      validIds.add(sid);
      const w = clamp(Math.round(Number(s.width) || 128), 8, 1024);
      const h = clamp(Math.round(Number(s.height) || 128), 8, 1024);
      if (slotBuffers.has(sid)) {
        resizeSlotBuffer(sid, w, h);
      } else {
        slotBuffers.set(sid, createSlotBuffer(w, h));
      }
    }

    // Remove deleted slots
    for (const existingId of Array.from(slotBuffers.keys())) {
      if (!validIds.has(existingId)) {
        slotBuffers.delete(existingId);
      }
    }

    // Guarantee valid activeSlotId
    if (!slotBuffers.has(state.activeSlotId)) {
      const firstId = validIds.has("slot_base")
        ? "slot_base"
        : (slots[0] && slots[0].id ? String(slots[0].id) : "slot_base");
      state.activeSlotId = firstId;
      if (!slotBuffers.has(firstId)) {
        slotBuffers.set(firstId, createSlotBuffer(state.width || 128, state.height || 128));
      }
    }

    syncActiveSlotToVisible();
    return slotBuffers;
  }

  function setActiveSlot(slotId, project) {
    flushVisibleToActiveSlot();
    if (project) {
      ensureSlots(project);
    }

    const desired = slotId ? String(slotId) : state.activeSlotId;
    if (slotBuffers.has(desired)) {
      state.activeSlotId = desired;
    } else if (project) {
      const slots = getProjectSlots(project);
      const match = slots.find((s) => s && String(s.id) === desired);
      if (match) {
        slotBuffers.set(desired, createSlotBuffer(match.width, match.height));
        state.activeSlotId = desired;
      } else if (!slotBuffers.has(state.activeSlotId)) {
        const first = slotBuffers.keys().next();
        state.activeSlotId = first.done ? "slot_base" : first.value;
      }
    } else if (!slotBuffers.has(state.activeSlotId)) {
      slotBuffers.set(desired, createSlotBuffer(state.width || 128, state.height || 128));
      state.activeSlotId = desired;
    }

    state.uvDrag = null;
    syncActiveSlotToVisible();

    const proj = project || (typeof state.getProject === "function" ? state.getProject() : state.lastOverlayArgs.project);
    const selCube = typeof state.getSelectedCuboid === "function" ? state.getSelectedCuboid() : state.lastOverlayArgs.selectedCuboidId;
    const selFace = typeof state.getSelectedFace === "function" ? state.getSelectedFace() : state.lastOverlayArgs.selectedFace;
    renderUvOverlay(proj, selCube, selFace);

    return state.activeSlotId;
  }

  function getActiveSlotId() {
    return state.activeSlotId;
  }

  function getSlotCanvasesMap() {
    flushVisibleToActiveSlot();
    const out = {};
    for (const [sid, buf] of slotBuffers.entries()) {
      out[sid] = {
        albedoCanvas: buf.albedoCanvas,
        glowCanvas: buf.glowCanvas,
        width: buf.width,
        height: buf.height
      };
    }
    return out;
  }

  function getLayerCtx(layer) {
    return (layer || state.layer) === "glow" ? state.glowCtx : state.albedoCtx;
  }

  function notifyChanged(layer, slotId) {
    flushVisibleToActiveSlot();
    if (typeof state.onTextureChanged === "function") {
      state.onTextureChanged(
        layer || state.layer,
        state.albedoCanvas,
        state.glowCanvas,
        slotId || state.activeSlotId
      );
    }
  }

  // ---- Face UV Parsing Helpers ----

  function parseFaceRect(entry) {
    if (!entry) return null;
    if (Array.isArray(entry) && entry.length >= 4) {
      return [Number(entry[0]) || 0, Number(entry[1]) || 0, Number(entry[2]) || 0, Number(entry[3]) || 0];
    }
    if (Array.isArray(entry.uv) && entry.uv.length >= 2) {
      const sz = Array.isArray(entry.uv_size) ? entry.uv_size : (Array.isArray(entry.size) ? entry.size : [1, 1]);
      return [Number(entry.uv[0]) || 0, Number(entry.uv[1]) || 0, Number(sz[0]) || 0, Number(sz[1]) || 0];
    }
    if (typeof entry.u === "number" && typeof entry.v === "number") {
      return [entry.u, entry.v, Number(entry.w) || 0, Number(entry.h) || 0];
    }
    return null;
  }

  function normalizeRect(raw, maxW, maxH) {
    if (!raw) return null;
    const wLimit = maxW !== undefined ? maxW : state.width;
    const hLimit = maxH !== undefined ? maxH : state.height;
    let x = raw[0], y = raw[1], w = raw[2], h = raw[3];
    if (w < 0) { x += w; w = -w; }
    if (h < 0) { y += h; h = -h; }
    const x0 = clamp(Math.floor(x), 0, wLimit);
    const y0 = clamp(Math.floor(y), 0, hLimit);
    const x1 = clamp(Math.ceil(x + w), 0, wLimit);
    const y1 = clamp(Math.ceil(y + h), 0, hLimit);
    if (x1 <= x0 || y1 <= y0) return null;
    return { x: x0, y: y0, w: x1 - x0, h: y1 - y0 };
  }

  function getRawCuboidFaceRects(cuboid) {
    const out = {};
    if (!cuboid) return out;
    const sz = Array.isArray(cuboid.size) ? cuboid.size : [1, 1, 1];
    const w = Math.max(0, Number(sz[0]) || 0);
    const h = Math.max(0, Number(sz[1]) || 0);
    const d = Math.max(0, Number(sz[2]) || 0);

    if (Array.isArray(cuboid.uv) && cuboid.uv.length >= 2) {
      const u = Number(cuboid.uv[0]) || 0;
      const v = Number(cuboid.uv[1]) || 0;
      return {
        east:  { u: u + d + w, v: v + d, w: d, h: h },
        west:  { u: u, v: v + d, w: d, h: h },
        up:    { u: u + d, v: v, w: w, h: d },
        down:  { u: u + d + w, v: v, w: w, h: d },
        south: { u: u + d, v: v + d, w: w, h: h },
        north: { u: u + d + w + d, v: v + d, w: w, h: h }
      };
    }

    const src = (cuboid.uv && typeof cuboid.uv === "object")
      ? cuboid.uv
      : ((cuboid.faces && typeof cuboid.faces === "object") ? cuboid.faces : null);

    if (src) {
      for (const f of FACE_NAMES) {
        const raw = parseFaceRect(src[f]);
        if (raw) {
          let ru = raw[0], rv = raw[1], rw = raw[2], rh = raw[3];
          if (rw < 0) { ru += rw; rw = -rw; }
          if (rh < 0) { rv += rh; rh = -rh; }
          out[f] = { u: ru, v: rv, w: rw, h: rh };
        }
      }
    }
    return out;
  }

  function getCuboidFaceRects(cuboid, maxW, maxH) {
    const out = {};
    const rawMap = getRawCuboidFaceRects(cuboid);
    for (const f of FACE_NAMES) {
      const r = rawMap[f];
      if (!r) continue;
      const nr = normalizeRect([r.u, r.v, r.w, r.h], maxW, maxH);
      if (nr) out[f] = nr;
    }
    return out;
  }

  // ---- Pixel Painting Tools (Active Slot Only) ----

  function paintBrushAt(ctx, px, py) {
    const half = Math.floor((state.brushSize - 1) / 2);
    const x0 = px - half;
    const y0 = py - half;
    if (state.tool === "eraser") {
      ctx.clearRect(x0, y0, state.brushSize, state.brushSize);
    } else if (state.tool === "pencil") {
      ctx.fillStyle = state.color;
      ctx.fillRect(x0, y0, state.brushSize, state.brushSize);
    }
  }

  function drawLine(ctx, x0, y0, x1, y1) {
    let dx = Math.abs(x1 - x0);
    let dy = Math.abs(y1 - y0);
    const sx = x0 < x1 ? 1 : -1;
    const sy = y0 < y1 ? 1 : -1;
    let err = dx - dy;
    let cx = x0;
    let cy = y0;

    while (true) {
      paintBrushAt(ctx, cx, cy);
      if (cx === x1 && cy === y1) break;
      const e2 = 2 * err;
      if (e2 > -dy) { err -= dy; cx += sx; }
      if (e2 < dx) { err += dx; cy += sy; }
    }
  }

  function floodFill(ctx, startX, startY, fillHex) {
    if (startX < 0 || startY < 0 || startX >= state.width || startY >= state.height) return false;
    const img = ctx.getImageData(0, 0, state.width, state.height);
    const data = img.data;
    const w = state.width;
    const h = state.height;

    const sIdx = (startY * w + startX) * 4;
    const tr = data[sIdx], tg = data[sIdx + 1], tb = data[sIdx + 2], ta = data[sIdx + 3];
    const [fr, fg, fb, fa] = hexToRgba(fillHex, 255);

    if (tr === fr && tg === fg && tb === fb && ta === fa) return false;

    const stack = [[startX, startY]];
    const visited = new Uint8Array(w * h);

    while (stack.length > 0) {
      const [x, y] = stack.pop();
      if (x < 0 || y < 0 || x >= w || y >= h) continue;
      const pIdx = y * w + x;
      if (visited[pIdx]) continue;
      const off = pIdx * 4;
      if (data[off] !== tr || data[off + 1] !== tg || data[off + 2] !== tb || data[off + 3] !== ta) {
        continue;
      }
      visited[pIdx] = 1;
      data[off] = fr;
      data[off + 1] = fg;
      data[off + 2] = fb;
      data[off + 3] = fa;

      stack.push([x + 1, y], [x - 1, y], [x, y + 1], [x, y - 1]);
    }

    ctx.putImageData(img, 0, 0);
    return true;
  }

  function pickColorAt(ctx, px, py) {
    if (px < 0 || py < 0 || px >= state.width || py >= state.height) return null;
    const pxData = ctx.getImageData(px, py, 1, 1).data;
    if (pxData[3] === 0) return null;
    return rgbaToHex(pxData[0], pxData[1], pxData[2]);
  }

  function eventToPixel(canvas, e) {
    const rect = canvas.getBoundingClientRect();
    if (rect.width <= 0 || rect.height <= 0) return null;
    const px = Math.floor(((e.clientX - rect.left) / rect.width) * state.width);
    const py = Math.floor(((e.clientY - rect.top) / rect.height) * state.height);
    if (px < 0 || py < 0 || px >= state.width || py >= state.height) return null;
    return { x: px, y: py };
  }

  function bindCanvasEvents(canvas, boundLayer) {
    if (!canvas) return;
    canvas.addEventListener("pointerdown", (e) => {
      if (state.interactionMode === "uv") return;
      if (e.button !== 0) return;
      const pt = eventToPixel(canvas, e);
      if (!pt) return;

      const targetLayer = (state.albedoCanvas === state.glowCanvas) ? state.layer : boundLayer;
      state.layer = targetLayer;
      const ctx = getLayerCtx(targetLayer);
      if (!ctx) return;

      canvas.setAttribute("data-pixel-x", String(pt.x));
      canvas.setAttribute("data-pixel-y", String(pt.y));

      if (state.tool === "picker") {
        const picked = pickColorAt(ctx, pt.x, pt.y);
        if (picked) {
          state.color = picked;
          if (typeof state.onColorPicked === "function") state.onColorPicked(picked);
        }
        return;
      }

      if (state.tool === "pencil" || state.tool === "eraser" || state.tool === "fill") {
        if (typeof state.onBeforeTextureEdit === "function") {
          state.onBeforeTextureEdit("Кисть / пиксели");
        }
      }

      if (state.tool === "fill") {
        if (floodFill(ctx, pt.x, pt.y, state.color)) {
          notifyChanged(targetLayer, state.activeSlotId);
        }
        return;
      }

      state.drawing = true;
      state.activePointerLayer = targetLayer;
      state.lastPx = pt.x;
      state.lastPy = pt.y;
      paintBrushAt(ctx, pt.x, pt.y);
      notifyChanged(targetLayer, state.activeSlotId);
      if (canvas.setPointerCapture) {
        try { canvas.setPointerCapture(e.pointerId); } catch (_) {}
      }
    });

    canvas.addEventListener("pointermove", (e) => {
      if (state.interactionMode === "uv") return;
      const pt = eventToPixel(canvas, e);
      if (pt) {
        canvas.setAttribute("data-pixel-x", String(pt.x));
        canvas.setAttribute("data-pixel-y", String(pt.y));
        if (typeof state.onCursorMove === "function") {
          const ctx = getLayerCtx((state.albedoCanvas === state.glowCanvas) ? state.layer : boundLayer);
          const hex = ctx ? pickColorAt(ctx, pt.x, pt.y) : null;
          state.onCursorMove(pt.x, pt.y, hex);
        }
      }

      if (!state.drawing || !pt) return;
      const ctx = getLayerCtx(state.activePointerLayer);
      if (!ctx) return;
      drawLine(ctx, state.lastPx, state.lastPy, pt.x, pt.y);
      state.lastPx = pt.x;
      state.lastPy = pt.y;
      notifyChanged(state.activePointerLayer, state.activeSlotId);
    });

    canvas.addEventListener("pointercancel", () => {
      state.drawing = false;
      state.activePointerLayer = null;
      state.lastPx = -1;
      state.lastPy = -1;
    });
    canvas.addEventListener("pointerleave", () => {
      if (typeof state.onCursorMove === "function") state.onCursorMove(-1, -1, null);
    });
  }

  // ---- Interactive UV Frame Editor on uvOverlayCanvas ----

  function resolveOverlayContext(projectArg, selectedCuboidArg, selectedFaceArg) {
    const project = projectArg !== undefined
      ? projectArg
      : (typeof state.getProject === "function" ? state.getProject() : state.lastOverlayArgs.project);

    let selRef = selectedCuboidArg !== undefined
      ? selectedCuboidArg
      : (typeof state.getSelectedCuboid === "function" ? state.getSelectedCuboid() : state.lastOverlayArgs.selectedCuboidId);

    let selectedCuboid = null;
    let selectedCuboidId = null;
    if (selRef && typeof selRef === "object") {
      selectedCuboid = selRef;
      selectedCuboidId = selRef.id !== undefined ? String(selRef.id) : (selRef.name || null);
    } else if (selRef !== null && selRef !== undefined && selRef !== "") {
      selectedCuboidId = String(selRef);
      if (project && Array.isArray(project.cuboids)) {
        selectedCuboid = project.cuboids.find((c) => String(c.id) === selectedCuboidId || c.name === selectedCuboidId) || null;
      }
    }

    const rawFace = selectedFaceArg !== undefined
      ? selectedFaceArg
      : (typeof state.getSelectedFace === "function" ? state.getSelectedFace() : state.lastOverlayArgs.selectedFace);

    const normalizedFace = rawFace ? String(rawFace).toLowerCase() : "all";
    const selectedFace = FACE_NAMES.includes(normalizedFace) ? normalizedFace : "all";

    return { project, selectedCuboid, selectedCuboidId, selectedFace };
  }

  function getActiveEditableUvRect(cuboid, selectedFace) {
    if (!cuboid) return null;
    const rawRects = getRawCuboidFaceRects(cuboid);
    if (selectedFace && FACE_NAMES.includes(selectedFace)) {
      const r = rawRects[selectedFace];
      return r ? { u: r.u, v: r.v, w: r.w, h: r.h, face: selectedFace, allRects: rawRects } : null;
    }

    // 'all' mode: show all 6 faces; make the north face (or bounding box if identical/fallback) draggable
    const validFaces = FACE_NAMES.filter((f) => !!rawRects[f]);
    if (!validFaces.length) return null;

    const primary = rawRects.north || rawRects[validFaces[0]];
    return {
      u: primary.u,
      v: primary.v,
      w: primary.w,
      h: primary.h,
      face: "all",
      allRects: rawRects
    };
  }

  function getOverlayMetrics() {
    const ov = state.uvOverlayCanvas;
    if (!ov) return null;
    const ovRect = ov.getBoundingClientRect();
    let cssW = ovRect.width;
    let cssH = ovRect.height;
    if ((cssW <= 0 || cssH <= 0) && state.albedoCanvas) {
      const aRect = state.albedoCanvas.getBoundingClientRect();
      cssW = aRect.width;
      cssH = aRect.height;
    }
    if (cssW <= 0 || cssH <= 0) {
      cssW = ov.clientWidth || (state.albedoCanvas && state.albedoCanvas.clientWidth) || 256;
      cssH = ov.clientHeight || (state.albedoCanvas && state.albedoCanvas.clientHeight) || 256;
    }
    const slotW = Math.max(1, state.width || 128);
    const slotH = Math.max(1, state.height || 128);
    return {
      rect: ovRect,
      cssW: Math.max(1, cssW),
      cssH: Math.max(1, cssH),
      slotW,
      slotH,
      scaleX: Math.max(1, cssW) / slotW,
      scaleY: Math.max(1, cssH) / slotH
    };
  }

  function getHandleScreenRect(x, y, rw, rh, cssW, cssH) {
    const hs = HANDLE_PX;
    const hx = clamp(x + rw - hs * 0.5, 0, Math.max(0, cssW - hs));
    const hy = clamp(y + rh - hs * 0.5, 0, Math.max(0, cssH - hs));
    return { x: hx, y: hy, w: hs, h: hs, cx: hx + hs * 0.5, cy: hy + hs * 0.5 };
  }

  function drawUvLabel(ctx, text, rx, ry, cssW, cssH) {
    ctx.save();
    ctx.font = "600 10px ui-monospace, SFMono-Regular, Menlo, Consolas, monospace";
    const metrics = ctx.measureText(text);
    const padX = 4;
    const boxW = Math.ceil(metrics.width) + padX * 2;
    const boxH = 14;
    let lx = clamp(rx, 2, Math.max(2, cssW - boxW - 2));
    let ly = ry - boxH - 2;
    if (ly < 2) ly = clamp(ry + 2, 2, Math.max(2, cssH - boxH - 2));

    ctx.fillStyle = "rgba(15, 23, 42, 0.88)";
    ctx.fillRect(lx, ly, boxW, boxH);
    ctx.strokeStyle = "rgba(34, 211, 238, 0.85)";
    ctx.lineWidth = 1;
    ctx.strokeRect(lx + 0.5, ly + 0.5, boxW - 1, boxH - 1);
    ctx.fillStyle = "#e0f2fe";
    ctx.textBaseline = "middle";
    ctx.fillText(text, lx + padX, ly + boxH * 0.5 + 0.5);
    ctx.restore();
  }

  function renderUvOverlay(project, selectedCuboidId, selectedFace) {
    if (project !== undefined || selectedCuboidId !== undefined || selectedFace !== undefined) {
      state.lastOverlayArgs = {
        project: project !== undefined ? project : state.lastOverlayArgs.project,
        selectedCuboidId: selectedCuboidId !== undefined ? selectedCuboidId : state.lastOverlayArgs.selectedCuboidId,
        selectedFace: selectedFace !== undefined ? selectedFace : state.lastOverlayArgs.selectedFace
      };
    }

    const ov = state.uvOverlayCanvas;
    if (!ov) return;

    const m = getOverlayMetrics();
    if (!m) return;

    const dpr = Math.min(window.devicePixelRatio || 1, 2);
    const targetW = Math.max(1, Math.round(m.cssW * dpr));
    const targetH = Math.max(1, Math.round(m.cssH * dpr));
    if (ov.width !== targetW || ov.height !== targetH) {
      ov.width = targetW;
      ov.height = targetH;
      state.uvOverlayCtx = ov.getContext("2d");
    }

    const ctx = state.uvOverlayCtx;
    if (!ctx) return;

    ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
    ctx.clearRect(0, 0, m.cssW, m.cssH);

    const resolved = resolveOverlayContext(project, selectedCuboidId, selectedFace);
    const proj = resolved.project;
    if (!proj || !Array.isArray(proj.cuboids)) return;

    const isUvMode = state.interactionMode === "uv";
    const activeSlot = state.activeSlotId;

    // 1. Faint dashed rectangles for all cuboids belonging to the active slot
    ctx.save();
    ctx.strokeStyle = isUvMode ? "rgba(148, 163, 184, 0.52)" : "rgba(148, 163, 184, 0.28)";
    ctx.lineWidth = 1;
    ctx.setLineDash([3, 3]);

    for (const c of proj.cuboids) {
      if (!c) continue;
      if (getCuboidSlotId(c, proj) !== activeSlot) continue;
      const rects = getRawCuboidFaceRects(c);
      for (const f of FACE_NAMES) {
        const r = rects[f];
        if (!r || r.w <= 0 || r.h <= 0) continue;
        const x = r.u * m.scaleX;
        const y = r.v * m.scaleY;
        const rw = Math.max(1, r.w * m.scaleX);
        const rh = Math.max(1, r.h * m.scaleY);
        ctx.strokeRect(Math.round(x) + 0.5, Math.round(y) + 0.5, Math.max(1, Math.round(rw) - 1), Math.max(1, Math.round(rh) - 1));
      }
    }
    ctx.restore();

    // 2. Highlight active selected cuboid & face if it belongs to the active slot
    const selCube = resolved.selectedCuboid;
    if (!selCube || getCuboidSlotId(selCube, proj) !== activeSlot) return;

    const editInfo = getActiveEditableUvRect(selCube, resolved.selectedFace);
    if (!editInfo) return;

    // Use live drag override if actively dragging this cuboid
    let activeRect = { u: editInfo.u, v: editInfo.v, w: editInfo.w, h: editInfo.h };
    if (state.uvDrag && state.uvDrag.cuboidId === resolved.selectedCuboidId && state.uvDrag.lastEmitted) {
      activeRect = state.uvDrag.lastEmitted;
    }

    // If 'all' face mode, draw all 6 faces of the selected cuboid in bright cyan first
    if (resolved.selectedFace === "all") {
      ctx.save();
      ctx.fillStyle = isUvMode ? "rgba(34, 211, 238, 0.13)" : "rgba(34, 211, 238, 0.06)";
      ctx.strokeStyle = isUvMode ? "rgba(34, 211, 238, 0.78)" : "rgba(34, 211, 238, 0.48)";
      ctx.lineWidth = 1;
      ctx.setLineDash([4, 2]);
      for (const f of FACE_NAMES) {
        const r = editInfo.allRects[f];
        if (!r || r.w <= 0 || r.h <= 0) continue;
        const x = r.u * m.scaleX;
        const y = r.v * m.scaleY;
        const rw = Math.max(1, r.w * m.scaleX);
        const rh = Math.max(1, r.h * m.scaleY);
        ctx.fillRect(x, y, rw, rh);
        ctx.strokeRect(Math.round(x) + 0.5, Math.round(y) + 0.5, Math.max(1, Math.round(rw) - 1), Math.max(1, Math.round(rh) - 1));
        if (isUvMode && rw >= 14 && rh >= 12) {
          ctx.save();
          ctx.setLineDash([]);
          ctx.font = "600 9px ui-monospace, monospace";
          ctx.fillStyle = "rgba(165, 243, 252, 0.85)";
          ctx.textBaseline = "top";
          ctx.fillText(FACE_SHORT[f] || f[0].toUpperCase(), x + 3, y + 2);
          ctx.restore();
        }
      }
      ctx.restore();
    }

    // Primary active UV frame (selected single face, or north/primary box in 'all' mode)
    const ax = activeRect.u * m.scaleX;
    const ay = activeRect.v * m.scaleY;
    const arw = Math.max(2, activeRect.w * m.scaleX);
    const arh = Math.max(2, activeRect.h * m.scaleY);

    ctx.save();
    ctx.fillStyle = isUvMode ? "rgba(34, 211, 238, 0.22)" : "rgba(34, 211, 238, 0.09)";
    ctx.fillRect(ax, ay, arw, arh);

    ctx.strokeStyle = "#22d3ee";
    ctx.lineWidth = isUvMode ? 1.75 : 1.25;
    ctx.setLineDash([]);
    ctx.strokeRect(ax + 0.5, ay + 0.5, Math.max(1, arw - 1), Math.max(1, arh - 1));

    // Bottom-right 6x6 screen px resize handle (interactive in UV mode)
    if (isUvMode) {
      const hRect = getHandleScreenRect(ax, ay, arw, arh, m.cssW, m.cssH);
      ctx.fillStyle = "#22d3ee";
      ctx.fillRect(hRect.x, hRect.y, hRect.w, hRect.h);
      ctx.strokeStyle = "#0f172a";
      ctx.lineWidth = 1;
      ctx.strokeRect(hRect.x + 0.5, hRect.y + 0.5, hRect.w - 1, hRect.h - 1);
    }
    ctx.restore();

    // Label "(u,v w×h)"
    const labelText = `(${fmtNum(activeRect.u)},${fmtNum(activeRect.v)} ${fmtNum(activeRect.w)}×${fmtNum(activeRect.h)})`;
    drawUvLabel(ctx, labelText, ax, ay, m.cssW, m.cssH);
  }

  function hitTestActiveUv(e, resolved, m) {
    const selCube = resolved.selectedCuboid;
    if (!selCube || !resolved.project) return null;
    if (getCuboidSlotId(selCube, resolved.project) !== state.activeSlotId) return null;

    const editInfo = getActiveEditableUvRect(selCube, resolved.selectedFace);
    if (!editInfo) return null;

    const localX = e.clientX - m.rect.left;
    const localY = e.clientY - m.rect.top;
    const ax = editInfo.u * m.scaleX;
    const ay = editInfo.v * m.scaleY;
    const arw = Math.max(2, editInfo.w * m.scaleX);
    const arh = Math.max(2, editInfo.h * m.scaleY);

    const hRect = getHandleScreenRect(ax, ay, arw, arh, m.cssW, m.cssH);
    const hitRadius = e.pointerType === "touch" ? HANDLE_HIT_PX + 6 : HANDLE_HIT_PX;
    if (Math.abs(localX - hRect.cx) <= hitRadius && Math.abs(localY - hRect.cy) <= hitRadius) {
      return { kind: "resize", rect: editInfo };
    }

    const pad = e.pointerType === "touch" ? 6 : 2;
    if (localX >= ax - pad && localX <= ax + arw + pad && localY >= ay - pad && localY <= ay + arh + pad) {
      return { kind: "move", rect: editInfo };
    }
    return null;
  }

  function bindUvOverlayEvents(ov) {
    if (!ov) return;

    ov.addEventListener("pointerdown", (e) => {
      if (state.interactionMode !== "uv") return;
      if (e.button !== 0 && e.pointerType === "mouse") return;

      const m = getOverlayMetrics();
      if (!m || m.rect.width <= 0 || m.rect.height <= 0) return;

      const resolved = resolveOverlayContext();
      const hit = hitTestActiveUv(e, resolved, m);
      if (!hit) return;

      if (typeof state.onBeforeUvEdit === "function") {
        state.onBeforeUvEdit("Правка UV-рамки");
      }

      e.preventDefault();
      state.uvDrag = {
        kind: hit.kind, // 'move' | 'resize'
        pointerId: e.pointerId,
        cuboidId: resolved.selectedCuboidId,
        faceName: resolved.selectedFace, // 'north'..'down' | 'all'
        startClientX: e.clientX,
        startClientY: e.clientY,
        startU: hit.rect.u,
        startV: hit.rect.v,
        startW: Math.max(1, hit.rect.w),
        startH: Math.max(1, hit.rect.h),
        scaleX: m.scaleX,
        scaleY: m.scaleY,
        slotW: m.slotW,
        slotH: m.slotH,
        lastEmitted: null
      };

      ov.style.cursor = hit.kind === "resize" ? "nwse-resize" : "grabbing";
      if (ov.setPointerCapture) {
        try { ov.setPointerCapture(e.pointerId); } catch (_) {}
      }
    });

    ov.addEventListener("pointermove", (e) => {
      if (state.interactionMode !== "uv") return;
      const m = getOverlayMetrics();
      if (!m || m.rect.width <= 0 || m.rect.height <= 0) return;

      // Update cursor pixel readout even in UV mode
      const px = Math.floor(((e.clientX - m.rect.left) / m.rect.width) * m.slotW);
      const py = Math.floor(((e.clientY - m.rect.top) / m.rect.height) * m.slotH);
      if (px >= 0 && py >= 0 && px < m.slotW && py < m.slotH && typeof state.onCursorMove === "function") {
        const ctx = getLayerCtx(state.layer);
        const hex = ctx ? pickColorAt(ctx, px, py) : null;
        state.onCursorMove(px, py, hex);
      }

      if (state.uvDrag) {
        const d = state.uvDrag;
        const dxTex = (e.clientX - d.startClientX) / d.scaleX;
        const dyTex = (e.clientY - d.startClientY) / d.scaleY;

        let nextU, nextV, nextW, nextH;
        if (d.kind === "move") {
          nextW = clamp(Math.round(d.startW), 1, d.slotW);
          nextH = clamp(Math.round(d.startH), 1, d.slotH);
          nextU = clamp(Math.round(d.startU + dxTex), 0, Math.max(0, d.slotW - nextW));
          nextV = clamp(Math.round(d.startV + dyTex), 0, Math.max(0, d.slotH - nextH));
        } else {
          nextU = clamp(Math.round(d.startU), 0, Math.max(0, d.slotW - 1));
          nextV = clamp(Math.round(d.startV), 0, Math.max(0, d.slotH - 1));
          nextW = clamp(Math.round(d.startW + dxTex), 1, Math.max(1, d.slotW - nextU));
          nextH = clamp(Math.round(d.startH + dyTex), 1, Math.max(1, d.slotH - nextV));
        }

        const prev = d.lastEmitted;
        if (!prev || prev.u !== nextU || prev.v !== nextV || prev.w !== nextW || prev.h !== nextH) {
          d.lastEmitted = { u: nextU, v: nextV, w: nextW, h: nextH };
          if (typeof state.onUvChanged === "function") {
            state.onUvChanged(d.cuboidId, d.faceName, { u: nextU, v: nextV, w: nextW, h: nextH });
          }
          renderUvOverlay();
        }
        return;
      }

      // Hover cursor feedback
      const resolved = resolveOverlayContext();
      const hit = hitTestActiveUv(e, resolved, m);
      if (hit) {
        ov.style.cursor = hit.kind === "resize" ? "nwse-resize" : "move";
      } else {
        ov.style.cursor = "default";
      }
    });

    ov.addEventListener("pointercancel", () => {
      state.uvDrag = null;
      ov.style.cursor = state.interactionMode === "uv" ? "default" : "";
    });

    ov.addEventListener("pointerleave", () => {
      if (!state.uvDrag && typeof state.onCursorMove === "function") {
        state.onCursorMove(-1, -1, null);
      }
    });
  }

  function setInteractionMode(mode) {
    state.interactionMode = mode === "uv" ? "uv" : "paint";
    state.drawing = false;
    state.uvDrag = null;

    if (state.uvOverlayCanvas) {
      if (state.interactionMode === "uv") {
        state.uvOverlayCanvas.style.pointerEvents = "auto";
        state.uvOverlayCanvas.style.touchAction = "none";
        state.uvOverlayCanvas.style.cursor = "default";
      } else {
        state.uvOverlayCanvas.style.pointerEvents = "none";
        state.uvOverlayCanvas.style.touchAction = "";
        state.uvOverlayCanvas.style.cursor = "";
      }
    }

    renderUvOverlay();
  }

  // ---- Procedural Material Swatch Painters (client-side studio canvas only) ----

  function setPixel(img, x, y, r, g, b, a) {
    if (x < 0 || y < 0 || x >= img.width || y >= img.height) return;
    const off = (y * img.width + x) * 4;
    img.data[off] = r;
    img.data[off + 1] = g;
    img.data[off + 2] = b;
    img.data[off + 3] = a === undefined ? 255 : a;
  }

  function paintRectPreset(albedoImg, glowImg, rect, preset, seed) {
    const { x: rx, y: ry, w: rw, h: rh } = rect;
    const rng = makeRng(seed);
    const p = String(preset || "steel_4688").toLowerCase();

    for (let dy = 0; dy < rh; dy++) {
      for (let dx = 0; dx < rw; dx++) {
        const px = rx + dx;
        const py = ry + dy;
        const isTop = dy === 0;
        const isBottom = dy === rh - 1;
        const isLeft = dx === 0;
        const isRight = dx === rw - 1;
        const isEdge = isTop || isBottom || isLeft || isRight;

        // Default clear glow for non-emissive pixels
        setPixel(glowImg, px, py, 0, 0, 0, 0);

        if (p === "steel_4688" || p === "steel" || p === "armor") {
          // #464E58 / #6B7785 bolted armor plate look
          let rgb;
          if (isBottom || isRight) {
            rgb = shadeHex("#2b3138", Math.round((rng() - 0.5) * 8));
          } else if (isTop || isLeft) {
            rgb = shadeHex("#6B7785", Math.round((rng() - 0.5) * 10));
          } else if (rw >= 6 && rh >= 6 && (dx === 1 || dy === 1)) {
            rgb = shadeHex("#56606d", Math.round((rng() - 0.5) * 8));
          } else {
            const band = ((dy % 4 === 0) && rw >= 8 && rh >= 8) ? -9 : 0;
            const noise = Math.round((rng() - 0.5) * 14);
            rgb = shadeHex("#464E58", band + noise);
          }

          // Inner recessed seam on larger plates
          if (rw >= 12 && rh >= 12 && dx === Math.floor(rw / 2)) {
            rgb = shadeHex("#333942", Math.round((rng() - 0.5) * 6));
          }
          if (rw >= 12 && rh >= 12 && dx === Math.floor(rw / 2) + 1) {
            rgb = shadeHex("#6B7785", -6 + Math.round((rng() - 0.5) * 6));
          }

          setPixel(albedoImg, px, py, rgb[0], rgb[1], rgb[2], 255);

          // Symmetric corner bolts
          const boltInset = (rw >= 8 && rh >= 8) ? 2 : 1;
          const isBolt = rw >= 5 && rh >= 5 && (
            (dx === boltInset && dy === boltInset) ||
            (dx === rw - 1 - boltInset && dy === boltInset) ||
            (dx === boltInset && dy === rh - 1 - boltInset) ||
            (dx === rw - 1 - boltInset && dy === rh - 1 - boltInset)
          );
          if (isBolt) {
            setPixel(albedoImg, px, py, 0x9aa6b5, 0xa8b4c4, 0xc2ccd8, 255);
            if (rw >= 8 && rh >= 8) {
              setPixel(albedoImg, px + (dx < rw / 2 ? 1 : -1), py + (dy < rh / 2 ? 1 : -1), 0x26, 0x2b, 0x32, 255);
            }
          }
        } else if (p === "titanium" || p === "alloy") {
          // Brushed light-alloy metallic panels
          const rowBrush = Math.round((Math.sin(py * 1.7 + seed * 0.01) * 6) + (rng() - 0.5) * 10);
          let rgb;
          if (isTop || isLeft) rgb = shadeHex("#cbd5e1", rowBrush * 0.5);
          else if (isBottom || isRight) rgb = shadeHex("#64748b", rowBrush * 0.5);
          else rgb = shadeHex("#94a3b8", rowBrush);

          if (rw >= 6 && rh >= 6 && ((dx === 1 && dy === 1) || (dx === rw - 2 && dy === 1) || (dx === 1 && dy === rh - 2) || (dx === rw - 2 && dy === rh - 2))) {
            rgb = [226, 232, 240];
          }
          setPixel(albedoImg, px, py, rgb[0], rgb[1], rgb[2], 255);
        } else if (p === "crystal") {
          // Cyan faceted gradient + matching glowmask
          const u = rw > 1 ? dx / (rw - 1) : 0.5;
          const v = rh > 1 ? dy / (rh - 1) : 0.5;
          const facet = Math.sin((u * 3.1 + v * 2.3) * Math.PI) * 0.5 + 0.5;
          const diag = Math.abs(u - (1 - v));
          const spark = (diag < 0.14 || (dx + dy * 2) % 7 === 0 && rng() > 0.72);

          let r, g, b;
          if (spark && !isEdge) {
            r = 215; g = 250; b = 255;
            setPixel(glowImg, px, py, 165, 243, 252, 255);
          } else if (isEdge) {
            r = 14; g = 116; b = 144;
            setPixel(glowImg, px, py, 6, 182, 212, 180);
          } else if (facet > 0.65) {
            r = 103; g = 232; b = 249;
            setPixel(glowImg, px, py, 34, 211, 238, 225);
          } else if (facet > 0.35) {
            r = 6; g = 182; b = 212;
            setPixel(glowImg, px, py, 14, 165, 233, 195);
          } else {
            r = 8; g = 88; b = 122;
            setPixel(glowImg, px, py, 8, 145, 178, 140);
          }
          setPixel(albedoImg, px, py, r, g, b, 255);
        } else if (p === "emissive" || p === "glow" || p === "energy") {
          // Dark housing frame + vibrant cyan emissive core
          const inner = !isEdge || rw <= 2 || rh <= 2;
          if (!inner) {
            setPixel(albedoImg, px, py, 24, 34, 48, 255);
            setPixel(glowImg, px, py, 0, 0, 0, 0);
          } else {
            const cx = (rw - 1) * 0.5;
            const cy = (rh - 1) * 0.5;
            const dist = Math.hypot((dx - cx) / Math.max(1, rw * 0.5), (dy - cy) / Math.max(1, rh * 0.5));
            const pulse = dist < 0.45 ? 1 : (dist < 0.8 ? 0.6 : 0.3);
            if (pulse > 0.85) {
              setPixel(albedoImg, px, py, 224, 249, 255, 255);
              setPixel(glowImg, px, py, 165, 243, 252, 255);
            } else if (pulse > 0.45) {
              setPixel(albedoImg, px, py, 34, 211, 238, 255);
              setPixel(glowImg, px, py, 34, 211, 238, 255);
            } else {
              setPixel(albedoImg, px, py, 14, 165, 233, 255);
              setPixel(glowImg, px, py, 14, 165, 233, 235);
            }
          }
        } else if (p === "infected" || p === "spore" || p === "crimson") {
          // Dark corroded base with crimson spore veins & glow accents
          const veinVal = Math.sin((dx * 0.85 + Math.cos(dy * 0.7) * 1.6)) * Math.cos(dy * 0.75 - dx * 0.35);
          const n = rng();
          if (veinVal > 0.48 || n > 0.93) {
            if (n > 0.78) {
              setPixel(albedoImg, px, py, 244, 63, 94, 255);
              setPixel(glowImg, px, py, 251, 113, 133, 255);
            } else {
              setPixel(albedoImg, px, py, 185, 28, 28, 255);
              setPixel(glowImg, px, py, 220, 38, 38, 210);
            }
          } else if (veinVal > 0.22) {
            setPixel(albedoImg, px, py, 127, 29, 29, 255);
            setPixel(glowImg, px, py, 127, 29, 29, 100);
          } else {
            const base = shadeHex(isEdge ? "#1f1419" : "#302027", Math.round((n - 0.5) * 16));
            setPixel(albedoImg, px, py, base[0], base[1], base[2], 255);
          }
        } else {
          // Fallback tinted metallic block using preset hex if valid
          const baseHex = /^#[0-9a-f]{3,6}$/i.test(preset) ? preset : "#464E58";
          const rgb = shadeHex(baseHex, isTop || isLeft ? 18 : (isBottom || isRight ? -20 : Math.round((rng() - 0.5) * 12)));
          setPixel(albedoImg, px, py, rgb[0], rgb[1], rgb[2], 255);
        }
      }
    }
  }

  function applyMaterialPreset(cuboid, presetName, _silent, project) {
    if (!cuboid) return;
    flushVisibleToActiveSlot();
    const proj = project || (typeof state.getProject === "function" ? state.getProject() : null);
    const sid = getCuboidSlotId(cuboid, proj);
    let buf = slotBuffers.get(sid);
    if (!buf) {
      if (proj) ensureSlots(proj);
      buf = slotBuffers.get(sid) || ensureActiveBuffer();
    }

    const preset = presetName || cuboid.material || "steel_4688";
    const rects = getCuboidFaceRects(cuboid, buf.width, buf.height);
    const faces = Object.keys(rects);
    if (!faces.length) return;

    const aImg = buf.albedoCtx.getImageData(0, 0, buf.width, buf.height);
    const gImg = buf.glowCtx.getImageData(0, 0, buf.width, buf.height);
    const baseSeed = hashString(String(cuboid.id || cuboid.name || "cube"));

    faces.forEach((faceName, idx) => {
      paintRectPreset(aImg, gImg, rects[faceName], preset, baseSeed + idx * 7919);
    });

    buf.albedoCtx.putImageData(aImg, 0, 0);
    buf.glowCtx.putImageData(gImg, 0, 0);

    if (sid === state.activeSlotId) {
      syncActiveSlotToVisible();
    }
    if (!_silent) notifyChanged("albedo", sid);
  }

  function paintSlotFromMaterials(project, slotIdOrNull) {
    if (!project) return;
    ensureSlots(project);

    const targetIds = (slotIdOrNull !== null && slotIdOrNull !== undefined && slotIdOrNull !== "")
      ? (slotBuffers.has(String(slotIdOrNull)) ? [String(slotIdOrNull)] : [])
      : Array.from(slotBuffers.keys());

    if (!targetIds.length) return;

    const cuboids = Array.isArray(project.cuboids) ? project.cuboids : [];

    for (const sid of targetIds) {
      const buf = slotBuffers.get(sid);
      if (!buf) continue;

      buf.albedoCtx.clearRect(0, 0, buf.width, buf.height);
      buf.glowCtx.clearRect(0, 0, buf.width, buf.height);

      const aImg = buf.albedoCtx.getImageData(0, 0, buf.width, buf.height);
      const gImg = buf.glowCtx.getImageData(0, 0, buf.width, buf.height);

      cuboids.forEach((cuboid, ci) => {
        if (getCuboidSlotId(cuboid, project) !== sid) return;
        const preset = cuboid.material || (cuboid.emissive ? "emissive" : "steel_4688");
        const rects = getCuboidFaceRects(cuboid, buf.width, buf.height);
        const baseSeed = hashString(String(cuboid.id || cuboid.name || ("cube_" + ci)));
        Object.keys(rects).forEach((faceName, fi) => {
          paintRectPreset(aImg, gImg, rects[faceName], preset, baseSeed + fi * 7919);
        });
      });

      buf.albedoCtx.putImageData(aImg, 0, 0);
      buf.glowCtx.putImageData(gImg, 0, 0);

      if (sid === state.activeSlotId) {
        syncActiveSlotToVisible();
      }
    }

    notifyChanged("both", targetIds.length === 1 ? targetIds[0] : state.activeSlotId);
  }

  function paintAllFromMaterials(project) {
    paintSlotFromMaterials(project, null);
  }

  // ---- Slot-Isolated PNG Loading ----

  function loadImageFromSource(fileOrUrl) {
    return new Promise((resolve, reject) => {
      if (!fileOrUrl) {
        resolve(null);
        return;
      }

      if (typeof fileOrUrl === "string") {
        const img = new Image();
        if (!fileOrUrl.startsWith("data:") && !fileOrUrl.startsWith("blob:")) {
          img.crossOrigin = "anonymous";
        }
        img.onerror = () => reject(new Error("Failed to load PNG from URL: " + fileOrUrl));
        img.onload = () => resolve(img);
        img.src = fileOrUrl;
        return;
      }

      const reader = new FileReader();
      reader.onerror = () => reject(reader.error || new Error("Failed to read PNG file."));
      reader.onload = () => {
        const img = new Image();
        img.onerror = () => reject(new Error("Invalid PNG image."));
        img.onload = () => resolve(img);
        img.src = reader.result;
      };
      reader.readAsDataURL(fileOrUrl);
    });
  }

  function scaleSlotCuboidUvs(project, targetSlotId, oldW, oldH, newW, newH) {
    if (!project || !Array.isArray(project.cuboids)) return;
    if (oldW <= 0 || oldH <= 0 || newW <= 0 || newH <= 0) return;

    const sx = newW / oldW;
    const sy = newH / oldH;

    for (const c of project.cuboids) {
      if (!c) continue;
      if (getCuboidSlotId(c, project) !== targetSlotId) continue;

      const rawRects = getRawCuboidFaceRects(c);
      const nextUv = {};
      for (const f of FACE_NAMES) {
        const r = rawRects[f];
        if (!r) continue;
        const nw = clamp(Math.round(r.w * sx), 1, newW);
        const nh = clamp(Math.round(r.h * sy), 1, newH);
        const nu = clamp(Math.round(r.u * sx), 0, Math.max(0, newW - nw));
        const nv = clamp(Math.round(r.v * sy), 0, Math.max(0, newH - nh));
        nextUv[f] = { uv: [nu, nv], uv_size: [nw, nh] };
      }

      if (Object.keys(nextUv).length > 0) {
        if (!c.uv || Array.isArray(c.uv) || typeof c.uv !== "object") {
          c.uv = nextUv;
        } else {
          for (const f of FACE_NAMES) {
            if (nextUv[f]) {
              c.uv[f] = nextUv[f];
            }
          }
        }
      }
    }
  }

  function updateSlotMetaDimensions(project, targetSlotId, imgW, imgH) {
    if (window.StudioCore && typeof window.StudioCore.updateTextureSlot === "function") {
      try {
        window.StudioCore.updateTextureSlot(targetSlotId, { width: imgW, height: imgH });
        return;
      } catch (_) {}
    }
    if (project && Array.isArray(project.textureSlots)) {
      const slotMeta = project.textureSlots.find((s) => s && String(s.id) === targetSlotId);
      if (slotMeta) {
        slotMeta.width = imgW;
        slotMeta.height = imgH;
      }
    }
  }

  function loadPngIntoSlot(fileOrUrl, slotId, layerOrNull, project, targetCuboidOrNull, faceNameOrNull, opts) {
    if (!fileOrUrl) return Promise.resolve(false);

    return loadImageFromSource(fileOrUrl).then((img) => {
      if (!img) return false;

      if (project) {
        ensureSlots(project);
      } else {
        flushVisibleToActiveSlot();
      }

      let cuboid = targetCuboidOrNull;
      if (typeof cuboid === "string" && project && Array.isArray(project.cuboids)) {
        cuboid = project.cuboids.find((c) => String(c.id) === targetCuboidOrNull || c.name === targetCuboidOrNull) || null;
      }

      const targetSlotId = slotId
        ? String(slotId)
        : (cuboid ? getCuboidSlotId(cuboid, project) : state.activeSlotId);

      if (!slotBuffers.has(targetSlotId)) {
        const initW = clamp(Math.round(img.naturalWidth || img.width || 128), 8, 1024);
        const initH = clamp(Math.round(img.naturalHeight || img.height || 128), 8, 1024);
        slotBuffers.set(targetSlotId, createSlotBuffer(initW, initH));
      }

      const targetLayer = (layerOrNull === "glow" || layerOrNull === "albedo")
        ? layerOrNull
        : (state.layer === "glow" ? "glow" : "albedo");

      let buf = slotBuffers.get(targetSlotId);

      // Face-targeted drop: draw ONLY into that exact face UV rect inside that cuboid's slot
      if (cuboid && faceNameOrNull) {
        const rects = getCuboidFaceRects(cuboid, buf.width, buf.height);
        const r = rects[String(faceNameOrNull).toLowerCase()];
        if (r) {
          const ctx = targetLayer === "glow" ? buf.glowCtx : buf.albedoCtx;
          configureCtx(ctx);
          ctx.clearRect(r.x, r.y, r.w, r.h);
          ctx.drawImage(img, r.x, r.y, r.w, r.h);
          if (targetSlotId === state.activeSlotId) {
            syncActiveSlotToVisible();
          }
          notifyChanged(targetLayer, targetSlotId);
          return true;
        }
      }

      const fitMode = (opts && opts.fitMode) || "fit_slot";
      const rawImgW = Math.round(img.naturalWidth || img.width || buf.width);
      const rawImgH = Math.round(img.naturalHeight || img.height || buf.height);
      const imgW = clamp(rawImgW, 8, 1024);
      const imgH = clamp(rawImgH, 8, 1024);

      if (!cuboid) {
        if (fitMode === "resize_scale_uv") {
          const oldW = buf.width;
          const oldH = buf.height;
          if (imgW !== oldW || imgH !== oldH) {
            updateSlotMetaDimensions(project, targetSlotId, imgW, imgH);
            buf = resizeSlotBuffer(targetSlotId, imgW, imgH);
            scaleSlotCuboidUvs(project, targetSlotId, oldW, oldH, imgW, imgH);
          }
        } else if (fitMode === "resize_keep_uv") {
          if (imgW !== buf.width || imgH !== buf.height) {
            updateSlotMetaDimensions(project, targetSlotId, imgW, imgH);
            buf = resizeSlotBuffer(targetSlotId, imgW, imgH);
          }
        }
        // "fit_slot": keep existing buf.width x buf.height and UV boxes intact
      }

      const ctx = targetLayer === "glow" ? buf.glowCtx : buf.albedoCtx;
      if (!cuboid && fitMode === "fit_slot") {
        const shouldSmooth = rawImgW > buf.width || rawImgH > buf.height;
        ctx.imageSmoothingEnabled = shouldSmooth;
        if (shouldSmooth && "imageSmoothingQuality" in ctx) {
          ctx.imageSmoothingQuality = "high";
        }
        ctx.clearRect(0, 0, buf.width, buf.height);
        ctx.drawImage(img, 0, 0, buf.width, buf.height);
        configureCtx(ctx);
      } else {
        configureCtx(ctx);
        ctx.clearRect(0, 0, buf.width, buf.height);
        ctx.drawImage(img, 0, 0, buf.width, buf.height);
      }

      if (targetSlotId === state.activeSlotId) {
        syncActiveSlotToVisible();
        renderUvOverlay();
      }
      notifyChanged(targetLayer, targetSlotId);
      return true;
    });
  }

  function handleDropPng(file, project, targetCuboidOrNull, faceNameOrNull, opts) {
    if (!file) return Promise.resolve(false);
    let cuboid = targetCuboidOrNull;
    if (typeof cuboid === "string" && project && Array.isArray(project.cuboids)) {
      cuboid = project.cuboids.find((c) => String(c.id) === targetCuboidOrNull || c.name === targetCuboidOrNull) || null;
    }
    const targetSlotId = cuboid ? getCuboidSlotId(cuboid, project) : state.activeSlotId;
    return loadPngIntoSlot(file, targetSlotId, null, project, cuboid, faceNameOrNull, opts);
  }

  // ---- Atlas Resize / Layer / Tool Controls ----

  function resizeAtlas(w, h, silent) {
    const newW = clamp(Math.round(Number(w) || 128), 8, 1024);
    const newH = clamp(Math.round(Number(h) || 128), 8, 1024);
    flushVisibleToActiveSlot();
    resizeSlotBuffer(state.activeSlotId, newW, newH);
    syncActiveSlotToVisible();
    renderUvOverlay();
    if (!silent) notifyChanged("both", state.activeSlotId);
  }

  function clearLayer(layerName, silent) {
    const target = layerName || state.layer;
    const ctx = getLayerCtx(target);
    if (!ctx) return;
    if (!silent && typeof state.onBeforeTextureEdit === "function") {
      state.onBeforeTextureEdit("Очистка слоя");
    }
    ctx.clearRect(0, 0, state.width, state.height);
    if (!silent) {
      notifyChanged(target, state.activeSlotId);
    } else {
      flushVisibleToActiveSlot();
    }
  }

  function setTool(tool) {
    if (tool === "pencil" || tool === "eraser" || tool === "fill" || tool === "picker") {
      state.tool = tool;
    }
  }

  function setColor(hex) {
    if (typeof hex === "string" && /^#[0-9a-f]{3,6}$/i.test(hex.trim())) {
      state.color = hex.trim();
    }
  }

  function setLayer(layer) {
    if (layer === "albedo" || layer === "glow") {
      state.layer = layer;
    }
  }

  function setBrushSize(n) {
    state.brushSize = clamp(Math.round(Number(n) || 1), 1, 4);
  }

  // ---- Exports & Stitched Atlas Builder ----

  function exportSlotAlbedoPng(slotId) {
    flushVisibleToActiveSlot();
    const sid = slotId ? String(slotId) : state.activeSlotId;
    const buf = slotBuffers.get(sid);
    if (buf && buf.albedoCanvas) return buf.albedoCanvas.toDataURL("image/png");
    return state.albedoCanvas ? state.albedoCanvas.toDataURL("image/png") : "";
  }

  function exportSlotGlowPng(slotId) {
    flushVisibleToActiveSlot();
    const sid = slotId ? String(slotId) : state.activeSlotId;
    const buf = slotBuffers.get(sid);
    if (buf && buf.glowCanvas) return buf.glowCanvas.toDataURL("image/png");
    return state.glowCanvas ? state.glowCanvas.toDataURL("image/png") : "";
  }

  function exportAlbedoPng() {
    return exportSlotAlbedoPng(state.activeSlotId);
  }

  function exportGlowPng() {
    return exportSlotGlowPng(state.activeSlotId);
  }

  function buildStitchedAtlas(stitchedLayout) {
    flushVisibleToActiveSlot();
    const layoutW = clamp(Math.round(Number(stitchedLayout && stitchedLayout.width) || 128), 1, 4096);
    const layoutH = clamp(Math.round(Number(stitchedLayout && stitchedLayout.height) || 128), 1, 4096);

    const combinedAlbedo = createOffscreenCanvas(layoutW, layoutH);
    const combinedGlow = createOffscreenCanvas(layoutW, layoutH);

    // Normalize placements array from stitchedLayout (supports Array or Map/Object)
    let placements = [];
    if (stitchedLayout) {
      if (Array.isArray(stitchedLayout.placements)) {
        placements = stitchedLayout.placements;
      } else if (stitchedLayout.placements && typeof stitchedLayout.placements === "object") {
        placements = Object.keys(stitchedLayout.placements).map((k) => {
          const p = stitchedLayout.placements[k];
          return Object.assign({ slotId: k }, p);
        });
      } else if (Array.isArray(stitchedLayout.slots)) {
        placements = stitchedLayout.slots;
      }
    }

    for (const p of placements) {
      if (!p) continue;
      const sid = String(p.slotId || p.id || "");
      const buf = slotBuffers.get(sid);
      if (!buf) continue;

      const x = Math.round(Number(p.x) || 0);
      const y = Math.round(Number(p.y) || 0);
      const w = Math.max(1, Math.round(Number(p.width !== undefined ? p.width : (p.w !== undefined ? p.w : buf.width))));
      const h = Math.max(1, Math.round(Number(p.height !== undefined ? p.height : (p.h !== undefined ? p.h : buf.height))));

      combinedAlbedo.ctx.imageSmoothingEnabled = false;
      combinedGlow.ctx.imageSmoothingEnabled = false;
      combinedAlbedo.ctx.drawImage(buf.albedoCanvas, x, y, w, h);
      combinedGlow.ctx.drawImage(buf.glowCanvas, x, y, w, h);
    }

    return {
      albedoDataUrl: combinedAlbedo.canvas.toDataURL("image/png"),
      glowDataUrl: combinedGlow.canvas.toDataURL("image/png")
    };
  }

  function exportAllSlotsDataUrls() {
    flushVisibleToActiveSlot();
    const out = {};
    for (const [sid, buf] of slotBuffers.entries()) {
      out[sid] = {
        width: buf.width,
        height: buf.height,
        albedo: buf.albedoCanvas.toDataURL("image/png"),
        glow: buf.glowCanvas.toDataURL("image/png")
      };
    }
    return out;
  }

  function loadImageFromDataUrl(src) {
    return new Promise((resolve) => {
      if (!src || typeof src !== "string") {
        resolve(null);
        return;
      }
      const img = new Image();
      img.onload = () => resolve(img);
      img.onerror = () => resolve(null);
      img.src = src;
    });
  }

  function importAllSlotsDataUrls(slotsPng) {
    if (!slotsPng || typeof slotsPng !== "object") {
      syncActiveSlotToVisible();
      renderUvOverlay();
      return Promise.resolve(false);
    }

    const entries = Object.entries(slotsPng);
    const tasks = entries.map(async ([rawSlotId, entry]) => {
      if (!rawSlotId || !entry || typeof entry !== "object") return;
      const sid = String(rawSlotId);
      const existing = slotBuffers.get(sid);
      const [albedoImg, glowImg] = await Promise.all([
        loadImageFromDataUrl(entry.albedo),
        loadImageFromDataUrl(entry.glow)
      ]);

      const targetW = clamp(
        Math.round(
          Number(entry.width) ||
          (albedoImg && albedoImg.naturalWidth) ||
          (glowImg && glowImg.naturalWidth) ||
          (existing && existing.width) ||
          128
        ),
        8,
        1024
      );
      const targetH = clamp(
        Math.round(
          Number(entry.height) ||
          (albedoImg && albedoImg.naturalHeight) ||
          (glowImg && glowImg.naturalHeight) ||
          (existing && existing.height) ||
          128
        ),
        8,
        1024
      );

      const buf = slotBuffers.has(sid)
        ? resizeSlotBuffer(sid, targetW, targetH)
        : createSlotBuffer(targetW, targetH);
      slotBuffers.set(sid, buf);

      configureCtx(buf.albedoCtx);
      configureCtx(buf.glowCtx);
      if (albedoImg) {
        buf.albedoCtx.clearRect(0, 0, buf.width, buf.height);
        buf.albedoCtx.drawImage(albedoImg, 0, 0, buf.width, buf.height);
      }
      if (glowImg) {
        buf.glowCtx.clearRect(0, 0, buf.width, buf.height);
        buf.glowCtx.drawImage(glowImg, 0, 0, buf.width, buf.height);
      }
    });

    return Promise.all(tasks).then(() => {
      if (!slotBuffers.has(state.activeSlotId)) {
        const first = slotBuffers.keys().next();
        state.activeSlotId = first.done ? "slot_base" : first.value;
      }
      syncActiveSlotToVisible();
      renderUvOverlay();
      return true;
    });
  }

  function exportUvJson(project) {
    const result = {
      activeSlotId: state.activeSlotId,
      textureWidth: state.width,
      textureHeight: state.height,
      textureSlots: [],
      cuboids: {}
    };

    for (const [sid, buf] of slotBuffers.entries()) {
      result.textureSlots.push({ id: sid, width: buf.width, height: buf.height });
    }

    const cuboids = (project && Array.isArray(project.cuboids)) ? project.cuboids : [];
    cuboids.forEach((c, idx) => {
      const id = c.id !== undefined ? String(c.id) : (c.name || ("cuboid_" + idx));
      const sid = getCuboidSlotId(c, project);
      const buf = slotBuffers.get(sid);
      const rects = getCuboidFaceRects(c, buf ? buf.width : state.width, buf ? buf.height : state.height);
      const faces = {};
      FACE_NAMES.forEach((f) => {
        const r = rects[f];
        faces[f] = r ? { u: r.x, v: r.y, w: r.w, h: r.h } : { u: 0, v: 0, w: 0, h: 0 };
      });
      result.cuboids[id] = {
        name: c.name || id,
        bone: c.boneId || c.bone || "root",
        textureSlotId: sid,
        material: c.material || "steel_4688",
        faces
      };
    });
    return result;
  }

  // ---- Fast Synchronous Slot Snapshots (Undo/Redo) ----

  function captureSlotsSnapshot() {
    flushVisibleToActiveSlot();
    const slots = {};
    for (const [slotId, buf] of slotBuffers.entries()) {
      if (!buf || !buf.albedoCtx || !buf.glowCtx) continue;
      const w = buf.width;
      const h = buf.height;
      slots[slotId] = {
        width: w,
        height: h,
        albedo: new Uint8ClampedArray(buf.albedoCtx.getImageData(0, 0, w, h).data),
        glow: new Uint8ClampedArray(buf.glowCtx.getImageData(0, 0, w, h).data)
      };
    }
    return {
      activeSlotId: state.activeSlotId,
      slots
    };
  }

  function restoreSlotsSnapshot(snap) {
    if (!snap || typeof snap !== "object" || !snap.slots || typeof snap.slots !== "object") {
      return false;
    }

    const validIds = new Set();
    for (const [rawSlotId, s] of Object.entries(snap.slots)) {
      if (!rawSlotId || !s || typeof s !== "object") continue;
      const sid = String(rawSlotId);
      const w = clamp(Math.round(Number(s.width) || 128), 8, 1024);
      const h = clamp(Math.round(Number(s.height) || 128), 8, 1024);
      validIds.add(sid);

      let buf = slotBuffers.get(sid);
      if (!buf || buf.width !== w || buf.height !== h) {
        buf = createSlotBuffer(w, h);
        slotBuffers.set(sid, buf);
      }

      configureCtx(buf.albedoCtx);
      configureCtx(buf.glowCtx);
      const expectedBytes = w * h * 4;

      if (s.albedo && s.albedo.length === expectedBytes) {
        buf.albedoCtx.putImageData(new ImageData(new Uint8ClampedArray(s.albedo), w, h), 0, 0);
      } else {
        buf.albedoCtx.clearRect(0, 0, w, h);
      }

      if (s.glow && s.glow.length === expectedBytes) {
        buf.glowCtx.putImageData(new ImageData(new Uint8ClampedArray(s.glow), w, h), 0, 0);
      } else {
        buf.glowCtx.clearRect(0, 0, w, h);
      }
    }

    for (const existingId of Array.from(slotBuffers.keys())) {
      if (!validIds.has(existingId)) {
        slotBuffers.delete(existingId);
      }
    }

    if (snap.activeSlotId && slotBuffers.has(String(snap.activeSlotId))) {
      state.activeSlotId = String(snap.activeSlotId);
    } else if (!slotBuffers.has(state.activeSlotId)) {
      const first = slotBuffers.keys().next();
      state.activeSlotId = first.done ? "slot_base" : first.value;
    }

    state.uvDrag = null;
    syncActiveSlotToVisible();
    renderUvOverlay();
    return true;
  }

  // ---- UV Template PNG Generator & AI Texture Prompt Builder ----

  const UV_BONE_PALETTE = [
    { name: "cyan",    hex: "#06b6d4", rgb: [6, 182, 212] },
    { name: "amber",   hex: "#f59e0b", rgb: [245, 158, 11] },
    { name: "emerald", hex: "#10b981", rgb: [16, 185, 129] },
    { name: "violet",  hex: "#8b5cf6", rgb: [139, 92, 246] },
    { name: "rose",    hex: "#f43f5e", rgb: [244, 63, 94] },
    { name: "sky",     hex: "#38bdf8", rgb: [56, 189, 248] },
    { name: "lime",    hex: "#84cc16", rgb: [132, 204, 22] },
    { name: "orange",  hex: "#f97316", rgb: [249, 115, 22] },
    { name: "pink",    hex: "#ec4899", rgb: [236, 72, 153] },
    { name: "teal",    hex: "#14b8a6", rgb: [20, 184, 166] },
    { name: "indigo",  hex: "#6366f1", rgb: [99, 102, 241] },
    { name: "yellow",  hex: "#eab308", rgb: [234, 179, 8] }
  ];

  const MATERIAL_AI_HINTS = {
    steel_4688: "heavy dark gunmetal industrial steel (#464d56), riveted plates, beveled seams, subtle worn edges",
    titanium: "brushed aerospace light titanium (#9aa7b8), machined panels, recessed bolts, technical micro-lines",
    crystal: "faceted translucent cyan/ice-blue energy crystal, sharp crystalline edges, inner refraction highlights",
    emissive: "high-contrast sci-fi glowing neon energy vents, LED indicators, plasma conduits",
    infected: "corrupted bio-organic dark crimson & violet tendril veins spreading across scarred metal"
  };

  function getBonePaletteEntry(boneName) {
    const idx = hashString(String(boneName || "root")) % UV_BONE_PALETTE.length;
    return UV_BONE_PALETTE[idx];
  }

  function resolveCuboidBoneName(cuboid, project) {
    if (!cuboid) return "root";
    if (project && Array.isArray(project.bones)) {
      const b = project.bones.find((x) => x && (x.id === cuboid.boneId || x.name === cuboid.bone));
      if (b && b.name) return String(b.name);
    }
    return String(cuboid.bone || cuboid.boneId || "root");
  }

  function normalizeStitchedPlacements(stitchedLayout) {
    if (!stitchedLayout) return [];
    if (Array.isArray(stitchedLayout.placements)) return stitchedLayout.placements;
    if (stitchedLayout.placements && typeof stitchedLayout.placements === "object") {
      return Object.keys(stitchedLayout.placements).map((k) => Object.assign({ slotId: k }, stitchedLayout.placements[k]));
    }
    if (Array.isArray(stitchedLayout.slots)) return stitchedLayout.slots;
    return [];
  }

  function slugSafe(str, fallback) {
    const s = String(str || "").toLowerCase().replace(/[^a-z0-9]+/g, "_").replace(/^_+|_+$/g, "");
    return s || (fallback || "model");
  }

  function collectUvTemplateData(project, slotIdOrNull, stitchedLayout) {
    const cuboids = (project && Array.isArray(project.cuboids)) ? project.cuboids : [];
    const targetSlotId = slotIdOrNull ? String(slotIdOrNull) : state.activeSlotId;

    let baseWidth = state.width || 128;
    let baseHeight = state.height || 128;
    let slotName = targetSlotId;
    let placements = [];

    if (stitchedLayout) {
      baseWidth = clamp(Math.round(Number(stitchedLayout.width) || 128), 8, 2048);
      baseHeight = clamp(Math.round(Number(stitchedLayout.height) || 128), 8, 2048);
      slotName = "stitched_atlas";
      placements = normalizeStitchedPlacements(stitchedLayout);
    } else {
      const buf = slotBuffers.get(targetSlotId);
      const slotMeta = (project && Array.isArray(project.textureSlots))
        ? project.textureSlots.find((s) => s && String(s.id) === targetSlotId)
        : null;
      baseWidth = clamp(Math.round(Number((buf && buf.width) || (slotMeta && slotMeta.width) || state.width || 128)), 8, 1024);
      baseHeight = clamp(Math.round(Number((buf && buf.height) || (slotMeta && slotMeta.height) || state.height || 128)), 8, 1024);
      slotName = (slotMeta && slotMeta.name) ? String(slotMeta.name) : targetSlotId;
    }

    const placementBySlot = new Map();
    for (const p of placements) {
      if (!p) continue;
      const sid = String(p.slotId || p.id || "");
      if (!sid) continue;
      const buf = slotBuffers.get(sid);
      placementBySlot.set(sid, {
        slotId: sid,
        x: Math.round(Number(p.x) || 0),
        y: Math.round(Number(p.y) || 0),
        width: Math.max(1, Math.round(Number(p.width !== undefined ? p.width : (p.w !== undefined ? p.w : (buf ? buf.width : 64))))),
        height: Math.max(1, Math.round(Number(p.height !== undefined ? p.height : (p.h !== undefined ? p.h : (buf ? buf.height : 64)))))
      });
    }

    const regions = [];
    cuboids.forEach((c, idx) => {
      if (!c) return;
      const sid = getCuboidSlotId(c, project);
      let offX = 0;
      let offY = 0;
      let limW = baseWidth;
      let limH = baseHeight;

      if (stitchedLayout) {
        const p = placementBySlot.get(sid);
        if (!p) return;
        offX = p.x;
        offY = p.y;
        limW = p.width;
        limH = p.height;
      } else if (sid !== targetSlotId) {
        return;
      }

      const boneName = resolveCuboidBoneName(c, project);
      const palette = getBonePaletteEntry(boneName);
      const rects = getCuboidFaceRects(c, limW, limH);
      const faces = {};
      let faceCount = 0;

      for (const f of FACE_NAMES) {
        const r = rects[f];
        if (!r || r.w <= 0 || r.h <= 0) continue;
        faces[f] = { u: r.x + offX, v: r.y + offY, w: r.w, h: r.h };
        faceCount += 1;
      }

      if (faceCount === 0) return;

      regions.push({
        cuboidId: c.id !== undefined ? String(c.id) : ("cuboid_" + idx),
        name: String(c.name || c.id || ("cuboid_" + idx)),
        bone: boneName,
        slotId: sid,
        material: String(c.material || "steel_4688"),
        colorName: palette.name,
        colorHex: palette.hex,
        colorRgb: palette.rgb,
        faces
      });
    });

    return {
      targetSlotId: stitchedLayout ? null : targetSlotId,
      slotName,
      baseWidth,
      baseHeight,
      placements: Array.from(placementBySlot.values()),
      regions
    };
  }

  function buildAiTexturePrompt(project, slotIdOrNull, opts) {
    const o = opts && typeof opts === "object" ? opts : {};
    const data = collectUvTemplateData(project, slotIdOrNull, o.stitchedLayout || null);
    const scale = Math.max(1, Math.round(Number(o.scale) || 1));
    const outW = Math.round(Number(o.outWidth) || (data.baseWidth * scale));
    const outH = Math.round(Number(o.outHeight) || (data.baseHeight * scale));
    const modelName = (project && project.name) ? String(project.name) : "BaseNexus Model";

    const boneGroups = new Map();
    const materialsUsed = new Set();
    for (const reg of data.regions) {
      materialsUsed.add(reg.material);
      if (!boneGroups.has(reg.bone)) {
        boneGroups.set(reg.bone, {
          bone: reg.bone,
          colorName: reg.colorName,
          colorHex: reg.colorHex,
          cuboids: []
        });
      }
      boneGroups.get(reg.bone).cuboids.push(reg);
    }

    const lines = [];
    lines.push("# Промпт для ИИ-генерации текстуры по UV-шаблону (BaseNexus Web Studio)");
    lines.push("# Прикрепите скачанный UV-шаблон PNG как референс / img2img mask (1:1 по пропорциям).");
    lines.push("");
    lines.push(`Create a flat 2D Minecraft UV texture atlas for "${modelName}" (slot: ${data.slotName}).`);
    lines.push(`Target canvas size: ${outW}x${outH} px (base UV grid: ${data.baseWidth}x${data.baseHeight} px${scale > 1 ? `, ${scale}x template scale` : ""}).`);
    lines.push("");
    lines.push("ART STYLE:");
    lines.push("- Minecraft BaseNexus industrial sci-fi pixel-art / PBR-baked diffuse texture style.");
    lines.push("- Crisp readable pixel details, subtle micro-AO around panel borders, rivets, vents, industrial stencils, clean material separation.");
    lines.push("- Neutral even lighting (NO harsh directional cast shadows, NO specular sky reflections).");
    if (o.styleNote) {
      lines.push(`- Extra direction: ${String(o.styleNote)}`);
    }
    lines.push("");
    lines.push("STRICT UV LAYOUT PRESERVATION RULES:");
    lines.push("1. Use the attached UV template image as an EXACT pixel layout map.");
    lines.push("2. Paint ONLY inside each colored UV rectangle — keep every face strictly within its exact bounds.");
    lines.push("3. Pure flat orthographic 2D texture sheet ONLY: NO 3D perspective, NO isometric view, NO mockup background.");
    lines.push("4. Do NOT shift, resize, rotate, or merge any panels.");
    lines.push("5. Remove all template guide lines, colored outlines, and text labels in the final texture; keep unused gutters dark/clean.");
    lines.push("");

    if (materialsUsed.size > 0) {
      lines.push("MATERIAL PALETTE HINTS:");
      for (const mat of materialsUsed) {
        const hint = MATERIAL_AI_HINTS[mat] || "industrial sci-fi metal surface with crisp pixel detailing";
        lines.push(`- ${mat}: ${hint}`);
      }
      lines.push("");
    }

    lines.push(`UV REGION MAP (${boneGroups.size} bones, ${data.regions.length} cuboids; coordinates in base ${data.baseWidth}x${data.baseHeight} UV px):`);
    if (boneGroups.size === 0) {
      lines.push("- (No cuboids mapped to this slot yet)");
    } else {
      for (const grp of boneGroups.values()) {
        lines.push(`Bone "${grp.bone}" [${grp.colorName.toUpperCase()} ${grp.colorHex}]:`);
        for (const reg of grp.cuboids) {
          const faceParts = [];
          for (const f of FACE_NAMES) {
            const r = reg.faces[f];
            if (!r) continue;
            faceParts.push(`${FACE_SHORT[f]}(${r.u},${r.v} ${r.w}x${r.h})`);
          }
          lines.push(`  - ${reg.name} [mat=${reg.material}]: ${faceParts.join(", ")}`);
        }
      }
    }

    return lines.join("\n");
  }

  function exportUvTemplatePng(project, opts) {
    flushVisibleToActiveSlot();
    const o = opts && typeof opts === "object" ? opts : {};
    const stitchedLayout = o.stitchedLayout || null;
    const targetSlotId = o.slotId ? String(o.slotId) : state.activeSlotId;
    const includeCurrentTexture = o.includeCurrentTexture !== undefined ? Boolean(o.includeCurrentTexture) : true;
    const textureOpacity = o.textureOpacity !== undefined ? clamp(Number(o.textureOpacity), 0, 1) : 0.45;
    const showLabels = o.showLabels !== undefined ? Boolean(o.showLabels) : true;
    const showGrid = o.showGrid !== undefined ? Boolean(o.showGrid) : true;

    const data = collectUvTemplateData(project, targetSlotId, stitchedLayout);
    const baseW = data.baseWidth;
    const baseH = data.baseHeight;

    const maxSide = Math.max(baseW, baseH, 1);
    const maxScale = Math.max(1, Math.floor(2048 / maxSide));
    const reqScale = Math.max(1, Math.round(Number(o.scale !== undefined ? o.scale : 4) || 4));
    const scale = clamp(reqScale, 1, maxScale);
    const outW = Math.min(2048, baseW * scale);
    const outH = Math.min(2048, baseH * scale);

    const out = createOffscreenCanvas(outW, outH);
    const ctx = out.ctx;

    // 1. Dark slate background
    ctx.fillStyle = "#0b111c";
    ctx.fillRect(0, 0, outW, outH);

    // 2. Subtle pixel & tile grid
    if (showGrid) {
      ctx.save();
      if (scale >= 4) {
        ctx.strokeStyle = "rgba(148, 163, 184, 0.08)";
        ctx.lineWidth = 1;
        ctx.beginPath();
        for (let x = 1; x < baseW; x++) {
          const px = x * scale + 0.5;
          ctx.moveTo(px, 0);
          ctx.lineTo(px, outH);
        }
        for (let y = 1; y < baseH; y++) {
          const py = y * scale + 0.5;
          ctx.moveTo(0, py);
          ctx.lineTo(outW, py);
        }
        ctx.stroke();
      }

      const majorStep = baseW >= 128 || baseH >= 128 ? 16 : 8;
      ctx.strokeStyle = "rgba(148, 163, 184, 0.18)";
      ctx.lineWidth = 1;
      ctx.beginPath();
      for (let x = majorStep; x < baseW; x += majorStep) {
        const px = x * scale + 0.5;
        ctx.moveTo(px, 0);
        ctx.lineTo(px, outH);
      }
      for (let y = majorStep; y < baseH; y += majorStep) {
        const py = y * scale + 0.5;
        ctx.moveTo(0, py);
        ctx.lineTo(outW, py);
      }
      ctx.stroke();

      if (stitchedLayout && data.placements.length > 0) {
        ctx.strokeStyle = "rgba(226, 232, 240, 0.35)";
        ctx.setLineDash([6, 4]);
        for (const p of data.placements) {
          ctx.strokeRect(p.x * scale + 0.5, p.y * scale + 0.5, p.width * scale - 1, p.height * scale - 1);
        }
      }
      ctx.restore();
    }

    // 3. Optional current albedo texture underlay (nearest-neighbor crisp)
    if (includeCurrentTexture && textureOpacity > 0) {
      ctx.save();
      ctx.globalAlpha = textureOpacity;
      ctx.imageSmoothingEnabled = false;
      if (stitchedLayout) {
        for (const p of data.placements) {
          const buf = slotBuffers.get(p.slotId);
          if (buf && buf.albedoCanvas) {
            ctx.drawImage(buf.albedoCanvas, p.x * scale, p.y * scale, p.width * scale, p.height * scale);
          }
        }
      } else {
        const buf = slotBuffers.get(targetSlotId);
        if (buf && buf.albedoCanvas) {
          ctx.drawImage(buf.albedoCanvas, 0, 0, outW, outH);
        }
      }
      ctx.restore();
    }

    // 4. Draw color-coded bone UV face boxes, orientation ticks, and labels
    const borderW = Math.max(1, Math.round(scale * 0.35));
    let totalFaceRegions = 0;

    for (const reg of data.regions) {
      const [cr, cg, cb] = reg.colorRgb;
      const fillStyle = `rgba(${cr}, ${cg}, ${cb}, 0.22)`;

      for (const f of FACE_NAMES) {
        const r = reg.faces[f];
        if (!r || r.w <= 0 || r.h <= 0) continue;
        totalFaceRegions += 1;

        const rx = r.u * scale;
        const ry = r.v * scale;
        const rw = Math.max(1, r.w * scale);
        const rh = Math.max(1, r.h * scale);

        ctx.save();
        // Translucent fill
        ctx.fillStyle = fillStyle;
        ctx.fillRect(rx, ry, rw, rh);

        // Crisp inset border
        ctx.strokeStyle = reg.colorHex;
        ctx.lineWidth = borderW;
        const half = borderW * 0.5;
        ctx.strokeRect(
          rx + half,
          ry + half,
          Math.max(1, rw - borderW),
          Math.max(1, rh - borderW)
        );

        // Top-left corner orientation tick
        const tickLen = clamp(Math.round(Math.min(rw, rh) * 0.28), 3, Math.max(4, scale * 2));
        ctx.fillStyle = reg.colorHex;
        ctx.fillRect(rx, ry, Math.min(rw, tickLen), Math.min(rh, Math.max(2, borderW + 1)));
        ctx.fillRect(rx, ry, Math.min(rw, Math.max(2, borderW + 1)), Math.min(rh, tickLen));

        // Compact label pill if box is wide/tall enough
        if (showLabels && rw >= 18 && rh >= 18) {
          const faceTag = FACE_SHORT[f] || f[0].toUpperCase();
          const fontSize = clamp(Math.round(Math.min(12, Math.max(9, scale * 2.4))), 9, 12);
          ctx.font = `700 ${fontSize}px ui-monospace, SFMono-Regular, Menlo, Consolas, monospace`;

          let label = faceTag;
          if (rw >= 52 && rh >= 22) {
            const rawTag = `${faceTag}:${reg.name || reg.bone}`;
            const maxTextW = rw - 10;
            let fitted = rawTag;
            while (fitted.length > faceTag.length + 2 && ctx.measureText(fitted).width > maxTextW) {
              fitted = fitted.slice(0, -1);
            }
            if (fitted !== rawTag && fitted.length > faceTag.length + 2) {
              fitted = fitted.slice(0, -1) + "…";
            }
            label = ctx.measureText(fitted).width <= maxTextW ? fitted : faceTag;
          }

          const tm = ctx.measureText(label);
          const padX = 3;
          const pillW = Math.min(rw - 4, Math.ceil(tm.width) + padX * 2);
          const pillH = Math.min(rh - 4, fontSize + 5);
          const px = rx + Math.max(2, Math.floor((rw - pillW) * 0.5));
          const py = ry + Math.max(2, Math.floor((rh - pillH) * 0.5));

          ctx.fillStyle = "rgba(11, 17, 28, 0.84)";
          ctx.fillRect(px, py, pillW, pillH);
          ctx.strokeStyle = `rgba(${cr}, ${cg}, ${cb}, 0.85)`;
          ctx.lineWidth = 1;
          ctx.strokeRect(px + 0.5, py + 0.5, Math.max(1, pillW - 1), Math.max(1, pillH - 1));

          ctx.fillStyle = "#f8fafc";
          ctx.textBaseline = "middle";
          ctx.textAlign = "center";
          ctx.fillText(label, px + pillW * 0.5, py + pillH * 0.5 + 0.5, Math.max(4, pillW - 4));
        }

        ctx.restore();
      }
    }

    const promptText = buildAiTexturePrompt(project, targetSlotId, {
      outWidth: outW,
      outHeight: outH,
      baseWidth: baseW,
      baseHeight: baseH,
      scale,
      stitchedLayout
    });

    const modelSlug = slugSafe(project && project.name, "basenexus");
    const slotSlug = slugSafe(data.slotName, "slot");
    const filename = `${modelSlug}_${slotSlug}_uv_${outW}x${outH}.png`;

    const layoutJson = {
      projectName: (project && project.name) ? String(project.name) : "BaseNexus Model",
      mode: stitchedLayout ? "stitched" : "slot",
      slotId: data.targetSlotId,
      slotName: data.slotName,
      baseWidth: baseW,
      baseHeight: baseH,
      width: outW,
      height: outH,
      scale,
      regionsCount: totalFaceRegions,
      cuboidsCount: data.regions.length,
      regions: data.regions.map((r) => ({
        cuboidId: r.cuboidId,
        name: r.name,
        bone: r.bone,
        slotId: r.slotId,
        material: r.material,
        color: r.colorHex,
        faces: r.faces
      }))
    };

    return {
      dataUrl: out.canvas.toDataURL("image/png"),
      width: outW,
      height: outH,
      baseWidth: baseW,
      baseHeight: baseH,
      scale,
      filename,
      regionsCount: totalFaceRegions,
      promptText,
      layoutJson
    };
  }

  // ---- Initialization ----

  function init(albedoCanvas, glowCanvas, uvOverlayCanvasOrOpts, maybeOpts) {
    let uvOverlay = null;
    let opts = null;

    // Support both 3-arg (albedoCanvas, glowCanvas, opts) and 4-arg (albedoCanvas, glowCanvas, uvOverlayCanvas, opts)
    if (uvOverlayCanvasOrOpts && typeof uvOverlayCanvasOrOpts === "object") {
      if (typeof uvOverlayCanvasOrOpts.getContext === "function" || uvOverlayCanvasOrOpts.tagName === "CANVAS") {
        uvOverlay = uvOverlayCanvasOrOpts;
        opts = maybeOpts || null;
      } else {
        uvOverlay = null;
        opts = uvOverlayCanvasOrOpts;
      }
    } else {
      uvOverlay = null;
      opts = maybeOpts || null;
    }

    state.albedoCanvas = albedoCanvas || null;
    state.glowCanvas = glowCanvas || null;
    state.uvOverlayCanvas = uvOverlay || null;
    state.albedoCtx = albedoCanvas ? albedoCanvas.getContext("2d") : null;
    state.glowCtx = glowCanvas ? glowCanvas.getContext("2d") : null;
    state.uvOverlayCtx = uvOverlay ? uvOverlay.getContext("2d") : null;

    if (albedoCanvas) {
      state.width = Math.max(8, albedoCanvas.width || 128);
      state.height = Math.max(8, albedoCanvas.height || 128);
      albedoCanvas.width = state.width;
      albedoCanvas.height = state.height;
    }
    if (glowCanvas && glowCanvas !== albedoCanvas) {
      glowCanvas.width = state.width;
      glowCanvas.height = state.height;
    }

    configureCtx(state.albedoCtx);
    configureCtx(state.glowCtx);

    if (opts && typeof opts === "object") {
      state.onTextureChanged = opts.onTextureChanged || null;
      state.onBeforeTextureEdit = typeof opts.onBeforeTextureEdit === "function" ? opts.onBeforeTextureEdit : null;
      state.onUvChanged = opts.onUvChanged || null;
      state.onBeforeUvEdit = typeof opts.onBeforeUvEdit === "function" ? opts.onBeforeUvEdit : null;
      state.onColorPicked = opts.onColorPicked || null;
      state.onCursorMove = opts.onCursorMove || null;
      state.getProject = typeof opts.getProject === "function" ? opts.getProject : null;
      state.getSelectedCuboid = typeof opts.getSelectedCuboid === "function" ? opts.getSelectedCuboid : null;
      state.getSelectedFace = typeof opts.getSelectedFace === "function" ? opts.getSelectedFace : null;
    }

    // Ensure initial slot buffer exists and captures any existing visible canvas content
    if (!slotBuffers.has(state.activeSlotId)) {
      slotBuffers.set(state.activeSlotId, createSlotBuffer(state.width, state.height));
    }
    flushVisibleToActiveSlot();

    if (state.albedoCanvas && state.boundAlbedoCanvas !== state.albedoCanvas) {
      bindCanvasEvents(state.albedoCanvas, "albedo");
      state.boundAlbedoCanvas = state.albedoCanvas;
    }
    if (state.glowCanvas && state.glowCanvas !== state.albedoCanvas && state.boundGlowCanvas !== state.glowCanvas) {
      bindCanvasEvents(state.glowCanvas, "glow");
      state.boundGlowCanvas = state.glowCanvas;
    }
    if (state.uvOverlayCanvas && state.boundUvCanvas !== state.uvOverlayCanvas) {
      bindUvOverlayEvents(state.uvOverlayCanvas);
      state.boundUvCanvas = state.uvOverlayCanvas;
    }

    if (state.uvResizeObserver) {
      state.uvResizeObserver.disconnect();
      state.uvResizeObserver = null;
    }
    if (state.uvOverlayCanvas && typeof ResizeObserver !== "undefined") {
      state.uvResizeObserver = new ResizeObserver(() => {
        renderUvOverlay();
      });
      state.uvResizeObserver.observe(state.uvOverlayCanvas);
    }

    if (!state.windowListenersBound) {
      state.windowListenersBound = true;
      window.addEventListener("pointerup", () => {
        state.drawing = false;
        state.activePointerLayer = null;
        state.lastPx = -1;
        state.lastPy = -1;
        if (state.uvDrag) {
          state.uvDrag = null;
          if (state.uvOverlayCanvas) {
            state.uvOverlayCanvas.style.cursor = state.interactionMode === "uv" ? "default" : "";
          }
        }
      });
    }

    // Apply initial pointer-events policy to UV overlay
    setInteractionMode(state.interactionMode);
  }

  window.StudioTextures = {
    init,
    ensureSlots,
    setActiveSlot,
    getActiveSlotId,
    getSlotCanvasesMap,
    setInteractionMode,
    renderUvOverlay,
    loadPngIntoSlot,
    handleDropPng,
    applyMaterialPreset,
    paintSlotFromMaterials,
    paintAllFromMaterials,
    setTool,
    setColor,
    setLayer,
    setBrushSize,
    clearLayer,
    resizeAtlas,
    exportSlotAlbedoPng,
    exportSlotGlowPng,
    exportAlbedoPng,
    exportGlowPng,
    exportAllSlotsDataUrls,
    importAllSlotsDataUrls,
    captureSlotsSnapshot,
    restoreSlotsSnapshot,
    buildStitchedAtlas,
    exportUvJson,
    buildAiTexturePrompt,
    exportUvTemplatePng
  };
})();
