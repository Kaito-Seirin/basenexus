/*
 * BaseNexus Web Studio — Core Model Engine (window.StudioCore)
 * Offline-first, zero dependencies.
 *
 * Units: GeckoLib / Bedrock pixel units (16 px = 1 block, Y = 0 is floor).
 * UV representation: per-face { uv: [u, v], uv_size: [w, h] } for
 *   north, south, east, west, up, down.
 */
(function (global) {
  'use strict';

  const FACES = ['north', 'south', 'east', 'west', 'up', 'down'];
  const VALID_MATERIALS = ['titanium', 'steel_4688', 'crystal', 'emissive', 'infected'];
  const VALID_PORT_KINDS = ['FE_IN', 'FE_OUT', 'CABLE', 'NET', 'FLUID'];
  const VALID_DIRS = ['north', 'south', 'east', 'west', 'up', 'down'];
  const ATLAS_SIZES = [64, 128, 256, 512];
  const STITCH_DIMS = [64, 128, 256, 512, 1024, 2048, 4096];

  function makeDefaultTextureSlots() {
    return [
      { id: 'slot_base', name: 'core_base', filename: 'core_base.png', width: 128, height: 128, hasGlow: false },
      { id: 'slot_crystal', name: 'core_crystal', filename: 'core_crystal.png', width: 64, height: 64, hasGlow: true },
      { id: 'slot_emissive', name: 'core_emissive', filename: 'core_emissive.png', width: 64, height: 64, hasGlow: true }
    ];
  }

  function sanitizeSlotDim(val, fallback) {
    const n = parseInt(val, 10);
    if (!Number.isFinite(n) || n < 16) return fallback;
    return Math.min(4096, n);
  }

  function sanitizeSlotFilename(rawFilename, fallbackName) {
    let fn = typeof rawFilename === 'string' ? rawFilename.trim() : '';
    if (!fn) {
      fn = `${slugify(fallbackName || 'texture')}.png`;
    }
    if (!fn.toLowerCase().endsWith('.png')) {
      fn = `${fn}.png`;
    }
    return fn;
  }

  function clampFaceRect(u, v, w, h, sw, sh) {
    const maxW = Math.max(1, Number(sw) || 64);
    const maxH = Math.max(1, Number(sh) || 64);
    const cw = Math.max(1, Math.min(maxW, round2(Number.isFinite(w) ? w : 1)));
    const ch = Math.max(1, Math.min(maxH, round2(Number.isFinite(h) ? h : 1)));
    let cu = Math.max(0, Math.min(maxW - cw, round2(Number.isFinite(u) ? u : 0)));
    let cv = Math.max(0, Math.min(maxH - ch, round2(Number.isFinite(v) ? v : 0)));
    cu = round2(cu);
    cv = round2(cv);
    if (cu + cw > maxW) cu = Math.max(0, round2(maxW - cw));
    if (cv + ch > maxH) cv = Math.max(0, round2(maxH - ch));
    return { u: cu, v: cv, w: cw, h: ch };
  }

  function tryPackSlotRects(rects, atlasW, atlasH) {
    let x = 0;
    let y = 0;
    let rowH = 0;
    const placements = [];
    for (let i = 0; i < rects.length; i += 1) {
      const r = rects[i];
      if (r.width > atlasW || r.height > atlasH) {
        return null;
      }
      if (x + r.width > atlasW) {
        x = 0;
        y += rowH;
        rowH = 0;
      }
      if (y + r.height > atlasH) {
        return null;
      }
      placements.push({
        slotId: r.id,
        name: r.name,
        filename: r.filename,
        x,
        y,
        width: r.width,
        height: r.height
      });
      x += r.width;
      if (r.height > rowH) rowH = r.height;
    }
    return placements;
  }

  function packSlotsIntoAtlas(slots) {
    const rects = slots
      .map((s) => ({
        id: s.id,
        name: s.name,
        filename: s.filename,
        width: sanitizeSlotDim(s.width, 64),
        height: sanitizeSlotDim(s.height, 64)
      }))
      .sort((a, b) => (b.height - a.height) || (b.width - a.width));

    const candidates = [];
    for (const w of STITCH_DIMS) {
      for (const h of STITCH_DIMS) {
        candidates.push([w, h]);
      }
    }
    candidates.sort((a, b) => {
      const areaDiff = (a[0] * a[1]) - (b[0] * b[1]);
      if (areaDiff !== 0) return areaDiff;
      const aspectA = Math.abs(a[0] - a[1]);
      const aspectB = Math.abs(b[0] - b[1]);
      if (aspectA !== aspectB) return aspectA - aspectB;
      return b[0] - a[0];
    });

    for (const [w, h] of candidates) {
      const placements = tryPackSlotRects(rects, w, h);
      if (placements) {
        return { width: w, height: h, placements };
      }
    }

    let totalW = 0;
    let maxH = 64;
    const placements = [];
    for (const r of rects) {
      placements.push({
        slotId: r.id,
        name: r.name,
        filename: r.filename,
        x: totalW,
        y: 0,
        width: r.width,
        height: r.height
      });
      totalW += r.width;
      if (r.height > maxH) maxH = r.height;
    }
    const nextPow2 = (n) => {
      let p = 64;
      while (p < n) p *= 2;
      return p;
    };
    return {
      width: nextPow2(totalW),
      height: nextPow2(maxH),
      placements
    };
  }

  let _idSeq = 1;
  const _listeners = new Set();

  function nextId(prefix) {
    _idSeq += 1;
    return `${prefix}_${_idSeq}`;
  }

  function cloneVec3(v, fallback) {
    const fb = fallback || [0, 0, 0];
    if (!Array.isArray(v)) return [fb[0], fb[1], fb[2]];
    return [
      Number.isFinite(Number(v[0])) ? round2(Number(v[0])) : fb[0],
      Number.isFinite(Number(v[1])) ? round2(Number(v[1])) : fb[1],
      Number.isFinite(Number(v[2])) ? round2(Number(v[2])) : fb[2]
    ];
  }

  function round2(n) {
    return Math.round(n * 100) / 100;
  }

  function clampTier(t, fallback) {
    const n = parseInt(t, 10);
    if (Number.isNaN(n)) return fallback !== undefined ? fallback : 0;
    return Math.max(0, Math.min(5, n));
  }

  function sanitizeMaterial(m) {
    return VALID_MATERIALS.includes(m) ? m : 'titanium';
  }

  function sanitizePortKind(k) {
    return VALID_PORT_KINDS.includes(k) ? k : 'FE_IN';
  }

  function sanitizeDir(d) {
    return VALID_DIRS.includes(d) ? d : 'north';
  }

  function makeEmptyUV() {
    const uv = {};
    for (const f of FACES) {
      uv[f] = { uv: [0, 0], uv_size: [1, 1] };
    }
    return uv;
  }

  function faceDimensions(size, face) {
    const w = Math.max(1, Math.round(Math.abs(Number(size[0]) || 0)));
    const h = Math.max(1, Math.round(Math.abs(Number(size[1]) || 0)));
    const d = Math.max(1, Math.round(Math.abs(Number(size[2]) || 0)));
    switch (face) {
      case 'north':
      case 'south':
        return [w, h];
      case 'east':
      case 'west':
        return [d, h];
      case 'up':
      case 'down':
        return [w, d];
      default:
        return [w, h];
    }
  }

  function inferTierFromBoneName(name, fallback) {
    const s = String(name || '').toLowerCase();
    const m = s.match(/(?:^|[_\-\s])t([0-5])(?:$|[_\-\s])/);
    if (m) return parseInt(m[1], 10);
    const m2 = s.match(/tier[_\-\s]?([0-5])/);
    if (m2) return parseInt(m2[1], 10);
    if (s.includes('crown') || s.includes('zenith') || s.includes('apex')) return 5;
    if (s.includes('conduit')) return 4;
    if (s.includes('armor') || s.includes('shield')) return 3;
    if (s.includes('pylon')) return 1;
    return fallback !== undefined ? clampTier(fallback, 0) : 0;
  }

  function inferMaterialFromName(boneName, cubeName) {
    const s = `${boneName || ''} ${cubeName || ''}`.toLowerCase();
    if (s.includes('infect') || s.includes('spore') || s.includes('corrupt')) return 'infected';
    if (s.includes('emissive') || s.includes('glow') || s.includes('lamp') || s.includes('beacon') || s.includes('strip') || s.includes('seed') || s.includes('slit')) return 'emissive';
    if (s.includes('crystal') || s.includes('glass') || s.includes('core_gem') || s.includes('prism')) return 'crystal';
    if (s.includes('armor') || s.includes('steel') || s.includes('plate') || s.includes('shield') || s.includes('buttress') || s.includes('base_frame') || s.includes('housing')) return 'steel_4688';
    return 'titanium';
  }

  function slugify(str) {
    return String(str || 'base_core')
      .toLowerCase()
      .replace(/[^a-z0-9_]+/g, '_')
      .replace(/^_+|_+$/g, '') || 'base_core';
  }

  function toUpperConst(str) {
    return String(str || 'PORT')
      .toUpperCase()
      .replace(/[^A-Z0-9_]+/g, '_')
      .replace(/^_+|_+$/g, '') || 'PORT';
  }

  function toPascalCase(str) {
    return String(str || 'BaseCore')
      .split(/[^a-zA-Z0-9]+/)
      .filter(Boolean)
      .map((part) => part.charAt(0).toUpperCase() + part.slice(1).toLowerCase())
      .join('') || 'BaseCore';
  }

  function normalizeFaceUV(rawFace, fallbackW, fallbackH) {
    if (!rawFace || typeof rawFace !== 'object') {
      return { uv: [0, 0], uv_size: [fallbackW, fallbackH] };
    }
    const u = Number(Array.isArray(rawFace.uv) ? rawFace.uv[0] : 0) || 0;
    const v = Number(Array.isArray(rawFace.uv) ? rawFace.uv[1] : 0) || 0;
    const sw = Array.isArray(rawFace.uv_size) ? Number(rawFace.uv_size[0]) : fallbackW;
    const sh = Array.isArray(rawFace.uv_size) ? Number(rawFace.uv_size[1]) : fallbackH;
    const out = {
      uv: [round2(u), round2(v)],
      uv_size: [
        round2(Number.isFinite(sw) && sw !== 0 ? sw : fallbackW),
        round2(Number.isFinite(sh) && sh !== 0 ? sh : fallbackH)
      ]
    };
    if (typeof rawFace.rotation === 'number' && rawFace.rotation !== 0) {
      out.rotation = rawFace.rotation;
    }
    if (typeof rawFace.material_instance === 'string' && rawFace.material_instance) {
      out.material_instance = rawFace.material_instance;
    }
    return out;
  }

  function convertBoxUV(uvOrigin, size, mirror) {
    const u = Number(uvOrigin[0]) || 0;
    const v = Number(uvOrigin[1]) || 0;
    const w = Math.max(1, Math.floor(Math.abs(Number(size[0]) || 0)));
    const h = Math.max(1, Math.floor(Math.abs(Number(size[1]) || 0)));
    const d = Math.max(1, Math.floor(Math.abs(Number(size[2]) || 0)));
    const east = { uv: [u, v + d], uv_size: [d, h] };
    const west = { uv: [u + d + w, v + d], uv_size: [d, h] };
    return {
      up: { uv: [u + d, v], uv_size: [w, d] },
      down: { uv: [u + d + w, v], uv_size: [w, d] },
      east: mirror ? west : east,
      north: { uv: [u + d, v + d], uv_size: [w, h] },
      west: mirror ? east : west,
      south: { uv: [u + d + w + d, v + d], uv_size: [w, h] }
    };
  }

  // Shelf-packing helper: attempts to pack all rects into square atlas of size `dim`.
  function tryPackShelf(rects, dim, pad) {
    let x = pad;
    let y = pad;
    let rowH = 0;
    const placed = [];

    for (let i = 0; i < rects.length; i += 1) {
      const r = rects[i];
      if (r.w + pad * 2 > dim || r.h + pad * 2 > dim) {
        return null;
      }
      if (x + r.w + pad > dim) {
        x = pad;
        y += rowH + pad;
        rowH = 0;
      }
      if (y + r.h + pad > dim) {
        return null;
      }
      placed.push({ cuboid: r.cuboid, face: r.face, u: x, v: y, w: r.w, h: r.h });
      x += r.w + pad;
      if (r.h > rowH) rowH = r.h;
    }
    return placed;
  }

  const StudioCore = {
    project: {
      name: 'base_core',
      textureWidth: 128,
      textureHeight: 128,
      textureSlots: makeDefaultTextureSlots(),
      bones: [],
      cuboids: [],
      ports: []
    },

    tierVisibility: {
      0: true,
      1: true,
      2: true,
      3: false,
      4: false,
      5: false
    },

    onChange(fn) {
      if (typeof fn !== 'function') return function () {};
      _listeners.add(fn);
      return function unsubscribe() {
        _listeners.delete(fn);
      };
    },

    emit(reason) {
      const info = reason || 'update';
      _listeners.forEach((fn) => {
        try {
          fn(info, this.project);
        } catch (err) {
          console.error('[StudioCore] listener error:', err);
        }
      });
    },

    _findBone(idOrName) {
      return (
        this.project.bones.find((b) => b.id === idOrName) ||
        this.project.bones.find((b) => b.name === idOrName) ||
        null
      );
    },

    _ensureTextureSlots() {
      if (!Array.isArray(this.project.textureSlots) || this.project.textureSlots.length === 0) {
        this.project.textureSlots = makeDefaultTextureSlots();
      }
      return this.project.textureSlots;
    },

    _syncPrimaryTextureDims() {
      const primary = this._ensureTextureSlots()[0];
      if (primary) {
        this.project.textureWidth = primary.width;
        this.project.textureHeight = primary.height;
      }
    },

    getTextureSlot(slotId) {
      const slots = this._ensureTextureSlots();
      if (slotId) {
        const found = slots.find((s) => s.id === slotId);
        if (found) return found;
      }
      return slots[0];
    },

    getCuboidTextureSlotId(cuboid) {
      const slots = this._ensureTextureSlots();
      const cube = typeof cuboid === 'string'
        ? this.project.cuboids.find((c) => c.id === cuboid)
        : cuboid;
      if (cube && cube.textureSlotId && slots.some((s) => s.id === cube.textureSlotId)) {
        return cube.textureSlotId;
      }
      const bone = cube && cube.boneId ? this._findBone(cube.boneId) : null;
      if (bone && bone.textureSlotId && slots.some((s) => s.id === bone.textureSlotId)) {
        return bone.textureSlotId;
      }
      return slots[0].id;
    },

    getCuboidTextureSlot(cuboid) {
      return this.getTextureSlot(this.getCuboidTextureSlotId(cuboid));
    },

    addTextureSlot(opts) {
      const o = opts || {};
      const slots = this._ensureTextureSlots();
      const rawName = String(o.name || `slot_${slots.length + 1}`).trim() || `slot_${slots.length + 1}`;
      const slot = {
        id: o.id ? String(o.id) : nextId('slot'),
        name: rawName,
        filename: sanitizeSlotFilename(o.filename, rawName),
        width: sanitizeSlotDim(o.width, 64),
        height: sanitizeSlotDim(o.height, 64),
        hasGlow: Boolean(o.hasGlow)
      };
      slots.push(slot);
      if (!o.silent) this.emit('slots');
      return slot;
    },

    updateTextureSlot(slotId, patch) {
      const slots = this._ensureTextureSlots();
      const slot = slots.find((s) => s.id === slotId);
      if (!slot || !patch || typeof patch !== 'object') return null;

      if (patch.name !== undefined) {
        const trimmed = String(patch.name).trim();
        if (trimmed) slot.name = trimmed;
      }
      if (patch.filename !== undefined) {
        slot.filename = sanitizeSlotFilename(patch.filename, slot.name);
      }
      if (patch.width !== undefined) {
        slot.width = sanitizeSlotDim(patch.width, slot.width);
      }
      if (patch.height !== undefined) {
        slot.height = sanitizeSlotDim(patch.height, slot.height);
      }
      if (patch.hasGlow !== undefined) {
        slot.hasGlow = Boolean(patch.hasGlow);
      }

      this._syncPrimaryTextureDims();
      if (!patch.silent) this.emit('slots');
      return slot;
    },

    deleteTextureSlot(slotId) {
      const slots = this._ensureTextureSlots();
      if (slots.length <= 1) return false;
      const idx = slots.findIndex((s) => s.id === slotId);
      if (idx === -1) return false;

      slots.splice(idx, 1);
      const fallbackId = slots[0].id;

      for (const b of this.project.bones) {
        if (b.textureSlotId === slotId) {
          b.textureSlotId = fallbackId;
        }
      }
      for (const c of this.project.cuboids) {
        if (c.textureSlotId === slotId) {
          c.textureSlotId = fallbackId;
        }
      }

      this._syncPrimaryTextureDims();
      this.emit('slots');
      return true;
    },

    assignBoneTextureSlot(boneId, slotId) {
      const bone = this._findBone(boneId);
      if (!bone) return null;
      const slot = this.getTextureSlot(slotId);
      bone.textureSlotId = slot.id;
      this.emit('bone');
      return bone;
    },

    assignCuboidTextureSlot(cuboidId, slotIdOrNull) {
      const cube = this.project.cuboids.find((c) => c.id === cuboidId);
      if (!cube) return null;
      if (slotIdOrNull === null || slotIdOrNull === undefined || slotIdOrNull === '') {
        cube.textureSlotId = null;
      } else {
        const slot = this.getTextureSlot(slotIdOrNull);
        cube.textureSlotId = slot.id;
      }
      this.emit('cuboid');
      return cube;
    },

    updateCuboidFaceUV(cuboidId, faceNameOrAll, uvPatch) {
      const cube = this.project.cuboids.find((c) => c.id === cuboidId);
      if (!cube || !uvPatch || typeof uvPatch !== 'object') return null;

      if (!cube.uv) cube.uv = makeEmptyUV();
      for (const f of FACES) {
        if (!cube.uv[f]) {
          const [fw, fh] = faceDimensions(cube.size, f);
          cube.uv[f] = { uv: [0, 0], uv_size: [fw, fh] };
        }
      }

      const slot = this.getCuboidTextureSlot(cube);
      const sw = sanitizeSlotDim(slot.width, 64);
      const sh = sanitizeSlotDim(slot.height, 64);

      if (FACES.includes(faceNameOrAll)) {
        const cur = cube.uv[faceNameOrAll];
        const nu = uvPatch.u !== undefined && Number.isFinite(Number(uvPatch.u)) ? Number(uvPatch.u) : Number(cur.uv[0]) || 0;
        const nv = uvPatch.v !== undefined && Number.isFinite(Number(uvPatch.v)) ? Number(uvPatch.v) : Number(cur.uv[1]) || 0;
        const nw = uvPatch.w !== undefined && Number.isFinite(Number(uvPatch.w)) ? Number(uvPatch.w) : Number(cur.uv_size[0]) || 1;
        const nh = uvPatch.h !== undefined && Number.isFinite(Number(uvPatch.h)) ? Number(uvPatch.h) : Number(cur.uv_size[1]) || 1;
        const clamped = clampFaceRect(nu, nv, nw, nh, sw, sh);
        cur.uv = [clamped.u, clamped.v];
        cur.uv_size = [clamped.w, clamped.h];
        this.emit('uv');
        return cube;
      }

      if (faceNameOrAll === 'all') {
        const north = cube.uv.north;
        const baseU = Number(north.uv[0]) || 0;
        const baseV = Number(north.uv[1]) || 0;
        const baseW = Math.max(1, Number(north.uv_size[0]) || 1);
        const baseH = Math.max(1, Number(north.uv_size[1]) || 1);

        const targetU = uvPatch.u !== undefined && Number.isFinite(Number(uvPatch.u)) ? Number(uvPatch.u) : baseU;
        const targetV = uvPatch.v !== undefined && Number.isFinite(Number(uvPatch.v)) ? Number(uvPatch.v) : baseV;
        const targetW = uvPatch.w !== undefined && Number.isFinite(Number(uvPatch.w)) ? Math.max(1, Number(uvPatch.w)) : baseW;
        const targetH = uvPatch.h !== undefined && Number.isFinite(Number(uvPatch.h)) ? Math.max(1, Number(uvPatch.h)) : baseH;

        const du = targetU - baseU;
        const dv = targetV - baseV;
        const scaleW = targetW / baseW;
        const scaleH = targetH / baseH;

        for (const f of FACES) {
          const cur = cube.uv[f];
          const fu = (Number(cur.uv[0]) || 0) + du;
          const fv = (Number(cur.uv[1]) || 0) + dv;
          const fw = (Number(cur.uv_size[0]) || 1) * scaleW;
          const fh = (Number(cur.uv_size[1]) || 1) * scaleH;
          const clamped = clampFaceRect(fu, fv, fw, fh, sw, sh);
          cur.uv = [clamped.u, clamped.v];
          cur.uv_size = [clamped.w, clamped.h];
        }
        this.emit('uv');
        return cube;
      }

      return null;
    },

    addBone(opts) {
      const o = opts || {};
      const name = String(o.name || `bone_${this.project.bones.length + 1}`).trim();
      const defaultSlot = this._ensureTextureSlots()[0];
      const resolvedSlot = o.textureSlotId ? this.getTextureSlot(o.textureSlotId) : defaultSlot;
      const bone = {
        id: o.id || nextId('bone'),
        name: name || 'bone',
        parent: o.parent !== undefined ? o.parent : null,
        tier: clampTier(o.tier, 0),
        pivot: cloneVec3(o.pivot, [0, 0, 0]),
        rotation: cloneVec3(o.rotation, [0, 0, 0]),
        visible: o.visible !== false,
        textureSlotId: resolvedSlot ? resolvedSlot.id : 'slot_base'
      };
      this.project.bones.push(bone);
      if (!o.silent) this.emit('bone:add');
      return bone;
    },

    deleteBone(id) {
      const idx = this.project.bones.findIndex((b) => b.id === id);
      if (idx === -1) return false;
      const target = this.project.bones[idx];
      const fallbackParent = target.parent || null;

      // Reparent child bones to the deleted bone's parent so hierarchy remains valid.
      for (const b of this.project.bones) {
        if (b.parent === target.id || b.parent === target.name) {
          b.parent = fallbackParent;
        }
      }
      this.project.bones.splice(idx, 1);
      // Remove cuboids belonging to the deleted bone.
      this.project.cuboids = this.project.cuboids.filter((c) => c.boneId !== target.id);
      this.emit('bone:delete');
      return true;
    },

    addCuboid(opts) {
      const o = opts || {};
      let bone = o.boneId ? this._findBone(o.boneId) : null;
      if (!bone && this.project.bones.length > 0) {
        bone = this.project.bones[0];
      }
      const size = cloneVec3(o.size, [8, 8, 8]);
      const origin = cloneVec3(o.origin, [-size[0] / 2, 0, -size[2] / 2]);
      const pivot = o.pivot
        ? cloneVec3(o.pivot, [0, 0, 0])
        : bone
          ? cloneVec3(bone.pivot, [0, 0, 0])
          : [round2(origin[0] + size[0] / 2), round2(origin[1] + size[1] / 2), round2(origin[2] + size[2] / 2)];

      let uv = makeEmptyUV();
      if (o.uv && typeof o.uv === 'object' && !Array.isArray(o.uv)) {
        for (const f of FACES) {
          const [fw, fh] = faceDimensions(size, f);
          uv[f] = normalizeFaceUV(o.uv[f], fw, fh);
        }
      } else if (Array.isArray(o.uv)) {
        uv = convertBoxUV(o.uv, size, Boolean(o.mirror));
      } else {
        for (const f of FACES) {
          const [fw, fh] = faceDimensions(size, f);
          uv[f] = { uv: [0, 0], uv_size: [fw, fh] };
        }
      }

      const cuboid = {
        id: o.id || nextId('cube'),
        name: String(o.name || `cube_${this.project.cuboids.length + 1}`),
        boneId: bone ? bone.id : null,
        tier: clampTier(o.tier !== undefined ? o.tier : (bone ? bone.tier : 0), 0),
        origin,
        size,
        inflate: Number.isFinite(Number(o.inflate)) ? round2(Number(o.inflate)) : 0,
        rotation: cloneVec3(o.rotation, [0, 0, 0]),
        pivot,
        material: sanitizeMaterial(o.material),
        textureSlotId: o.textureSlotId ? String(o.textureSlotId) : null,
        uv
      };
      this.project.cuboids.push(cuboid);
      if (!o.silent) this.emit('cuboid:add');
      return cuboid;
    },

    updateCuboid(id, patch) {
      const cube = this.project.cuboids.find((c) => c.id === id);
      if (!cube || !patch || typeof patch !== 'object') return null;

      if (patch.name !== undefined) cube.name = String(patch.name);
      if (patch.boneId !== undefined) cube.boneId = patch.boneId;
      if (patch.tier !== undefined) cube.tier = clampTier(patch.tier, cube.tier);
      if (patch.origin !== undefined) cube.origin = cloneVec3(patch.origin, cube.origin);
      if (patch.size !== undefined) {
        cube.size = cloneVec3(patch.size, cube.size);
        // Keep uv_size synced when size changes unless caller explicitly supplies uv.
        if (patch.uv === undefined && cube.uv) {
          for (const f of FACES) {
            const [fw, fh] = faceDimensions(cube.size, f);
            if (!cube.uv[f]) cube.uv[f] = { uv: [0, 0], uv_size: [fw, fh] };
            else cube.uv[f].uv_size = [fw, fh];
          }
        }
      }
      if (patch.inflate !== undefined) {
        cube.inflate = Number.isFinite(Number(patch.inflate)) ? round2(Number(patch.inflate)) : cube.inflate;
      }
      if (patch.rotation !== undefined) cube.rotation = cloneVec3(patch.rotation, cube.rotation);
      if (patch.pivot !== undefined) cube.pivot = cloneVec3(patch.pivot, cube.pivot);
      if (patch.material !== undefined) cube.material = sanitizeMaterial(patch.material);
      if (patch.textureSlotId !== undefined) {
        cube.textureSlotId = patch.textureSlotId ? this.getTextureSlot(patch.textureSlotId).id : null;
      }
      if (patch.uv && typeof patch.uv === 'object' && !Array.isArray(patch.uv)) {
        if (!cube.uv) cube.uv = makeEmptyUV();
        for (const f of FACES) {
          if (patch.uv[f] !== undefined) {
            const [fw, fh] = faceDimensions(cube.size, f);
            cube.uv[f] = normalizeFaceUV(patch.uv[f], fw, fh);
          }
        }
      }

      if (!patch.silent) this.emit('cuboid:update');
      return cube;
    },

    deleteCuboid(id) {
      const idx = this.project.cuboids.findIndex((c) => c.id === id);
      if (idx === -1) return false;
      this.project.cuboids.splice(idx, 1);
      this.emit('cuboid:delete');
      return true;
    },

    addPort(opts) {
      const o = opts || {};
      const port = {
        id: o.id || nextId('port'),
        name: String(o.name || `port_${this.project.ports.length + 1}`),
        kind: sanitizePortKind(o.kind),
        pos: cloneVec3(o.pos, [0, 4, 24]),
        dir: sanitizeDir(o.dir),
        tier: clampTier(o.tier, 0)
      };
      this.project.ports.push(port);
      if (!o.silent) this.emit('port:add');
      return port;
    },

    deletePort(id) {
      const idx = this.project.ports.findIndex((p) => p.id === id);
      if (idx === -1) return false;
      this.project.ports.splice(idx, 1);
      this.emit('port:delete');
      return true;
    },

    setTierVisible(t, bool) {
      const tier = clampTier(t, 0);
      this.tierVisibility[tier] = Boolean(bool);
      this.emit('tier:visibility');
    },

    setMaxVisibleTier(maxT) {
      const limit = clampTier(maxT, 0);
      for (let t = 0; t <= 5; t += 1) {
        this.tierVisibility[t] = t <= limit;
      }
      this.emit('tier:visibility');
    },

    _packSingleSlot(slot) {
      const rects = [];
      for (const cube of this.project.cuboids) {
        if (this.getCuboidTextureSlotId(cube) !== slot.id) continue;
        for (const f of FACES) {
          const [w, h] = faceDimensions(cube.size, f);
          rects.push({ cuboid: cube, face: f, w, h });
        }
      }

      if (rects.length === 0) {
        return {
          slotId: slot.id,
          width: slot.width,
          height: slot.height,
          faceCount: 0
        };
      }

      // Sort tallest-first (then widest-first) for dense shelf packing.
      rects.sort((a, b) => (b.h - a.h) || (b.w - a.w));

      const candidateSizes = ATLAS_SIZES.slice();
      let chosenDim = 512;
      let packed = null;

      // First try with 1px gutter padding (matches existing repo .geo.json assets).
      for (const dim of candidateSizes) {
        const res = tryPackShelf(rects, dim, 1);
        if (res) {
          chosenDim = dim;
          packed = res;
          break;
        }
      }

      // Retry without padding if tightly bounded at 512.
      if (!packed) {
        for (const dim of candidateSizes) {
          const res = tryPackShelf(rects, dim, 0);
          if (res) {
            chosenDim = dim;
            packed = res;
            break;
          }
        }
      }

      // Fallback to 1024 only if geometry genuinely exceeds 512x512.
      if (!packed) {
        chosenDim = 1024;
        packed = tryPackShelf(rects, 1024, 1) || tryPackShelf(rects, 1024, 0) || [];
      }

      for (const item of packed) {
        if (!item.cuboid.uv) item.cuboid.uv = makeEmptyUV();
        const prev = item.cuboid.uv[item.face];
        const nextEntry = {
          uv: [item.u, item.v],
          uv_size: [item.w, item.h]
        };
        if (prev && typeof prev.rotation === 'number' && prev.rotation !== 0) {
          nextEntry.rotation = prev.rotation;
        }
        if (prev && typeof prev.material_instance === 'string' && prev.material_instance) {
          nextEntry.material_instance = prev.material_instance;
        }
        item.cuboid.uv[item.face] = nextEntry;
      }

      slot.width = chosenDim;
      slot.height = chosenDim;

      return {
        slotId: slot.id,
        width: chosenDim,
        height: chosenDim,
        faceCount: rects.length
      };
    },

    autoPackUVs(slotIdOrNull) {
      const slots = this._ensureTextureSlots();

      if (slotIdOrNull !== null && slotIdOrNull !== undefined && slotIdOrNull !== '') {
        const slot = this.getTextureSlot(slotIdOrNull);
        const res = this._packSingleSlot(slot);
        this._syncPrimaryTextureDims();
        this.emit('uv:autopack');
        return {
          slotId: res.slotId,
          width: res.width,
          height: res.height,
          textureWidth: res.width,
          textureHeight: res.height,
          faceCount: res.faceCount
        };
      }

      const slotResults = [];
      let totalFaces = 0;
      for (const slot of slots) {
        const res = this._packSingleSlot(slot);
        slotResults.push(res);
        totalFaces += res.faceCount;
      }

      this._syncPrimaryTextureDims();
      this.emit('uv:autopack');
      return {
        textureWidth: this.project.textureWidth,
        textureHeight: this.project.textureHeight,
        faceCount: totalFaces,
        slots: slotResults
      };
    },

    initDefaultProject() {
      _idSeq = 1;
      const defaultSlots = makeDefaultTextureSlots();
      this.project = {
        name: 'base_core',
        textureWidth: defaultSlots[0].width,
        textureHeight: defaultSlots[0].height,
        textureSlots: defaultSlots,
        bones: [],
        cuboids: [],
        ports: []
      };

      const addB = (id, name, parent, tier, pivot, rotation, textureSlotId) =>
        this.addBone({
          id,
          name,
          parent,
          tier,
          pivot: pivot || [0, 0, 0],
          rotation: rotation || [0, 0, 0],
          textureSlotId: textureSlotId || 'slot_base',
          visible: true,
          silent: true
        });

      const addC = (name, boneId, tier, origin, size, material, rotation, pivot, inflate, textureSlotId) =>
        this.addCuboid({
          name,
          boneId,
          tier,
          origin,
          size,
          material: material || 'titanium',
          rotation: rotation || [0, 0, 0],
          pivot: pivot || undefined,
          inflate: inflate || 0,
          textureSlotId: textureSlotId !== undefined ? textureSlotId : null,
          silent: true
        });

      // Exact contract bone set
      addB('foundation', 'foundation', null, 0, [0, 0, 0], [0, 0, 0], 'slot_base');
      addB('crystal_core', 'crystal_core', 'foundation', 0, [0, 24, 0], [0, 0, 0], 'slot_crystal');
      addB('ports', 'ports', 'foundation', 0, [0, 0, 0], [0, 0, 0], 'slot_base');
      addB('pylons', 'pylons', 'foundation', 1, [0, 0, 0], [0, 0, 0], 'slot_base');
      addB('ring_t1', 'ring_t1', 'foundation', 1, [0, 23, 0], [0, 0, 0], 'slot_emissive');
      addB('ring_t2', 'ring_t2', 'foundation', 2, [0, 27, 0], [0, 0, 0], 'slot_emissive');
      addB('armor_t3', 'armor_t3', 'foundation', 3, [0, 0, 0], [0, 0, 0], 'slot_base');
      addB('conduits_t4', 'conduits_t4', 'foundation', 4, [0, 0, 0], [0, 0, 0], 'slot_base');
      addB('crown_t5', 'crown_t5', 'foundation', 5, [0, 40, 0], [0, 0, 0], 'slot_base');

      // T0 Foundation — stepped titanium & steel_4688 plinth
      addC('base_slab', 'foundation', 0, [-22, 0, -22], [44, 4, 44], 'steel_4688', [0, 0, 0], [0, 0, 0]);
      addC('mid_plinth', 'foundation', 0, [-18, 4, -18], [36, 4, 36], 'titanium', [0, 0, 0], [0, 0, 0]);
      addC('upper_plinth', 'foundation', 0, [-12, 8, -12], [24, 3, 24], 'steel_4688', [0, 0, 0], [0, 0, 0]);
      addC('emitter_pedestal', 'foundation', 0, [-7, 11, -7], [14, 3, 14], 'titanium', [0, 0, 0], [0, 0, 0]);
      addC('emitter_trim', 'foundation', 0, [-5, 14, -5], [10, 1, 10], 'emissive', [0, 0, 0], [0, 0, 0]);

      // T0 Crystal Core — levitating reactor crystal & inner glowing seed
      addC('core_crystal_main', 'crystal_core', 0, [-4, 19, -4], [8, 10, 8], 'crystal', [0, 45, 0], [0, 24, 0]);
      addC('core_crystal_tilt', 'crystal_core', 0, [-3.5, 20.5, -3.5], [7, 7, 7], 'crystal', [35, 0, 35], [0, 24, 0]);
      addC('core_seed_glow', 'crystal_core', 0, [-2, 22, -2], [4, 4, 4], 'emissive', [0, 45, 0], [0, 24, 0]);

      // T0 Port socket housings around pedestal perimeter
      addC('socket_fe_in', 'ports', 0, [-4, 2, -24], [8, 6, 3], 'steel_4688', [0, 0, 0], [0, 0, 0]);
      addC('socket_fe_out', 'ports', 0, [-4, 2, 21], [8, 6, 3], 'steel_4688', [0, 0, 0], [0, 0, 0]);
      addC('socket_cable', 'ports', 0, [21, 2, -4], [3, 6, 8], 'titanium', [0, 0, 0], [0, 0, 0]);
      addC('socket_net', 'ports', 0, [-24, 2, -4], [3, 6, 8], 'titanium', [0, 0, 0], [0, 0, 0]);
      addC('socket_fluid', 'ports', 0, [11, 2, -23], [6, 5, 2], 'emissive', [0, 0, 0], [0, 0, 0]);

      // T1 Corner Pylons (4 symmetric towers)
      const pylonCorners = [
        ['nw', -19, -19],
        ['ne', 13, -19],
        ['sw', -19, 13],
        ['se', 13, 13]
      ];
      for (const [tag, px, pz] of pylonCorners) {
        addC(`pylon_${tag}_base`, 'pylons', 1, [px, 4, pz], [6, 8, 6], 'steel_4688', [0, 0, 0], [0, 0, 0]);
        addC(`pylon_${tag}_shaft`, 'pylons', 1, [px + 1, 12, pz + 1], [4, 14, 4], 'titanium', [0, 0, 0], [0, 0, 0]);
        addC(`pylon_${tag}_lamp`, 'pylons', 1, [px + 1.5, 26, pz + 1.5], [3, 3, 3], 'emissive', [0, 0, 0], [0, 0, 0]);
      }

      // T1 Lower Containment Ring
      addC('ring_t1_n', 'ring_t1', 1, [-10, 22, -10], [20, 2, 2], 'titanium', [0, 0, 0], [0, 23, 0]);
      addC('ring_t1_s', 'ring_t1', 1, [-10, 22, 8], [20, 2, 2], 'titanium', [0, 0, 0], [0, 23, 0]);
      addC('ring_t1_w', 'ring_t1', 1, [-10, 22, -8], [2, 2, 16], 'titanium', [0, 0, 0], [0, 23, 0]);
      addC('ring_t1_e', 'ring_t1', 1, [8, 22, -8], [2, 2, 16], 'titanium', [0, 0, 0], [0, 23, 0]);

      // T2 Upper Harmonic Ring + Coupler Nodes
      addC('ring_t2_n', 'ring_t2', 2, [-12, 26, -12], [24, 2, 2], 'titanium', [0, 0, 0], [0, 27, 0]);
      addC('ring_t2_s', 'ring_t2', 2, [-12, 26, 10], [24, 2, 2], 'titanium', [0, 0, 0], [0, 27, 0]);
      addC('ring_t2_w', 'ring_t2', 2, [-12, 26, -10], [2, 2, 20], 'titanium', [0, 0, 0], [0, 27, 0]);
      addC('ring_t2_e', 'ring_t2', 2, [10, 26, -10], [2, 2, 20], 'titanium', [0, 0, 0], [0, 27, 0]);
      addC('ring_t2_node_n', 'ring_t2', 2, [-2, 25.5, -13], [4, 3, 2], 'crystal', [0, 0, 0], [0, 27, 0]);
      addC('ring_t2_node_s', 'ring_t2', 2, [-2, 25.5, 11], [4, 3, 2], 'crystal', [0, 0, 0], [0, 27, 0]);
      addC('ring_t2_node_w', 'ring_t2', 2, [-13, 25.5, -2], [2, 3, 4], 'crystal', [0, 0, 0], [0, 27, 0]);
      addC('ring_t2_node_e', 'ring_t2', 2, [11, 25.5, -2], [2, 3, 4], 'crystal', [0, 0, 0], [0, 27, 0]);

      // T3 Blast Armor Shields & Buttresses
      addC('armor_shield_n', 'armor_t3', 3, [-14, 11, -21], [28, 8, 2], 'steel_4688', [0, 0, 0], [0, 0, 0]);
      addC('armor_shield_s', 'armor_t3', 3, [-14, 11, 19], [28, 8, 2], 'steel_4688', [0, 0, 0], [0, 0, 0]);
      addC('armor_shield_w', 'armor_t3', 3, [-21, 11, -14], [2, 8, 28], 'steel_4688', [0, 0, 0], [0, 0, 0]);
      addC('armor_shield_e', 'armor_t3', 3, [19, 11, -14], [2, 8, 28], 'steel_4688', [0, 0, 0], [0, 0, 0]);
      addC('armor_slit_n', 'armor_t3', 3, [-8, 14, -21.5], [16, 1, 1], 'emissive', [0, 0, 0], [0, 0, 0]);
      addC('armor_slit_s', 'armor_t3', 3, [-8, 14, 20.5], [16, 1, 1], 'emissive', [0, 0, 0], [0, 0, 0]);

      // T4 High-Energy Conduit Bridges
      addC('conduit_nw', 'conduits_t4', 4, [-16, 29, -16], [10, 2, 2], 'titanium', [0, -45, 0], [-16, 30, -16]);
      addC('conduit_ne', 'conduits_t4', 4, [6, 29, -16], [10, 2, 2], 'titanium', [0, 45, 0], [16, 30, -16]);
      addC('conduit_sw', 'conduits_t4', 4, [-16, 29, 14], [10, 2, 2], 'titanium', [0, 45, 0], [-16, 30, 16]);
      addC('conduit_se', 'conduits_t4', 4, [6, 29, 14], [10, 2, 2], 'titanium', [0, -45, 0], [16, 30, 16]);
      addC('conduit_bus_n', 'conduits_t4', 4, [-2, 31, -14], [4, 2, 12], 'emissive', [0, 0, 0], [0, 0, 0]);
      addC('conduit_bus_s', 'conduits_t4', 4, [-2, 31, 2], [4, 2, 12], 'emissive', [0, 0, 0], [0, 0, 0]);

      // T5 Apex Crown Halo & Spires
      addC('crown_halo_n', 'crown_t5', 5, [-9, 39, -9], [18, 2, 2], 'steel_4688', [0, 0, 0], [0, 40, 0]);
      addC('crown_halo_s', 'crown_t5', 5, [-9, 39, 7], [18, 2, 2], 'steel_4688', [0, 0, 0], [0, 40, 0]);
      addC('crown_halo_w', 'crown_t5', 5, [-9, 39, -7], [2, 2, 14], 'steel_4688', [0, 0, 0], [0, 40, 0]);
      addC('crown_halo_e', 'crown_t5', 5, [7, 39, -7], [2, 2, 14], 'steel_4688', [0, 0, 0], [0, 40, 0]);
      addC('crown_spire_nw', 'crown_t5', 5, [-8, 41, -8], [2, 8, 2], 'titanium', [0, 0, 0], [0, 40, 0]);
      addC('crown_spire_ne', 'crown_t5', 5, [6, 41, -8], [2, 8, 2], 'titanium', [0, 0, 0], [0, 40, 0]);
      addC('crown_spire_sw', 'crown_t5', 5, [-8, 41, 6], [2, 8, 2], 'titanium', [0, 0, 0], [0, 40, 0]);
      addC('crown_spire_se', 'crown_t5', 5, [6, 41, 6], [2, 8, 2], 'titanium', [0, 0, 0], [0, 40, 0]);
      addC('crown_zenith_gem', 'crown_t5', 5, [-3, 43, -3], [6, 6, 6], 'emissive', [0, 45, 0], [0, 46, 0]);

      // Logistics Ports matching the socket housings
      this.addPort({ id: 'port_fe_in', name: 'FE_IN_NORTH', kind: 'FE_IN', pos: [0, 5, -24], dir: 'north', tier: 0, silent: true });
      this.addPort({ id: 'port_fe_out', name: 'FE_OUT_SOUTH', kind: 'FE_OUT', pos: [0, 5, 24], dir: 'south', tier: 0, silent: true });
      this.addPort({ id: 'port_cable', name: 'CABLE_EAST', kind: 'CABLE', pos: [24, 5, 0], dir: 'east', tier: 1, silent: true });
      this.addPort({ id: 'port_net', name: 'NET_WEST', kind: 'NET', pos: [-24, 5, 0], dir: 'west', tier: 1, silent: true });
      this.addPort({ id: 'port_fluid', name: 'FLUID_COOLANT', kind: 'FLUID', pos: [14, 4.5, -23], dir: 'north', tier: 2, silent: true });

      this.tierVisibility = { 0: true, 1: true, 2: true, 3: false, 4: false, 5: false };
      this.autoPackUVs();
      this.emit('project:init');
      return this.project;
    },

    restoreProject(savedModel) {
      if (!savedModel || typeof savedModel !== 'object') {
        return null;
      }

      let raw;
      try {
        raw = JSON.parse(JSON.stringify(savedModel));
      } catch (_) {
        return null;
      }

      const rawSlots = Array.isArray(raw.textureSlots) && raw.textureSlots.length > 0
        ? raw.textureSlots
        : makeDefaultTextureSlots();

      const slots = rawSlots.map((s, idx) => {
        const safeName = String((s && s.name) || (idx === 0 ? 'core_base' : `slot_${idx + 1}`)).trim() || `slot_${idx + 1}`;
        const safeId = String((s && s.id) || (idx === 0 ? 'slot_base' : `slot_${idx + 1}`));
        return {
          id: safeId,
          name: safeName,
          filename: sanitizeSlotFilename(s && s.filename, safeName),
          width: sanitizeSlotDim(s && s.width, idx === 0 ? (sanitizeSlotDim(raw.textureWidth, 128)) : 64),
          height: sanitizeSlotDim(s && s.height, idx === 0 ? (sanitizeSlotDim(raw.textureHeight, 128)) : 64),
          hasGlow: Boolean(s && s.hasGlow)
        };
      });

      const validSlotIds = new Set(slots.map((s) => s.id));
      const defaultSlotId = slots[0].id;

      const bones = (Array.isArray(raw.bones) ? raw.bones : []).map((b, idx) => {
        const boneId = String((b && b.id) || `bone_${idx + 1}`);
        const boneName = String((b && b.name) || boneId).trim() || boneId;
        const slotId = (b && b.textureSlotId && validSlotIds.has(String(b.textureSlotId)))
          ? String(b.textureSlotId)
          : defaultSlotId;
        return {
          id: boneId,
          name: boneName,
          parent: (b && b.parent !== undefined && b.parent !== null && b.parent !== '') ? String(b.parent) : null,
          tier: clampTier(b && b.tier, 0),
          pivot: cloneVec3(b && b.pivot, [0, 0, 0]),
          rotation: cloneVec3(b && b.rotation, [0, 0, 0]),
          visible: !b || b.visible !== false,
          textureSlotId: slotId
        };
      });

      const validBoneIds = new Set(bones.map((b) => b.id));
      const fallbackBoneId = bones.length ? bones[0].id : null;

      const cuboids = (Array.isArray(raw.cuboids) ? raw.cuboids : []).map((c, idx) => {
        const cubeId = String((c && c.id) || `cube_${idx + 1}`);
        const size = cloneVec3(c && c.size, [8, 8, 8]);
        const origin = cloneVec3(c && c.origin, [0, 0, 0]);
        const boneId = (c && c.boneId && validBoneIds.has(String(c.boneId)))
          ? String(c.boneId)
          : fallbackBoneId;
        const explicitSlot = (c && c.textureSlotId && validSlotIds.has(String(c.textureSlotId)))
          ? String(c.textureSlotId)
          : null;

        let uv = makeEmptyUV();
        if (c && c.uv && typeof c.uv === 'object' && !Array.isArray(c.uv)) {
          for (const f of FACES) {
            const [fw, fh] = faceDimensions(size, f);
            uv[f] = normalizeFaceUV(c.uv[f], fw, fh);
          }
        } else if (c && Array.isArray(c.uv)) {
          uv = convertBoxUV(c.uv, size, Boolean(c.mirror));
        } else {
          for (const f of FACES) {
            const [fw, fh] = faceDimensions(size, f);
            uv[f] = { uv: [0, 0], uv_size: [fw, fh] };
          }
        }

        return {
          id: cubeId,
          name: String((c && c.name) || cubeId),
          boneId,
          tier: clampTier(c && c.tier, 0),
          origin,
          size,
          inflate: Number.isFinite(Number(c && c.inflate)) ? round2(Number(c.inflate)) : 0,
          rotation: cloneVec3(c && c.rotation, [0, 0, 0]),
          pivot: cloneVec3(c && c.pivot, [0, 0, 0]),
          material: sanitizeMaterial(c && c.material),
          textureSlotId: explicitSlot,
          uv
        };
      });

      const ports = (Array.isArray(raw.ports) ? raw.ports : []).map((p, idx) => ({
        id: String((p && p.id) || `port_${idx + 1}`),
        name: String((p && p.name) || `port_${idx + 1}`),
        kind: sanitizePortKind(p && p.kind),
        pos: cloneVec3(p && p.pos, [0, 4, 24]),
        dir: sanitizeDir(p && p.dir),
        tier: clampTier(p && p.tier, 0)
      }));

      // Recompute _idSeq strictly above any numeric suffix in existing IDs
      let maxNumericId = 1;
      const scanId = (idStr) => {
        if (typeof idStr !== 'string') return;
        const m = idStr.match(/(\d+)$/);
        if (m) {
          const n = parseInt(m[1], 10);
          if (Number.isFinite(n) && n > maxNumericId) {
            maxNumericId = n;
          }
        }
      };
      slots.forEach((s) => scanId(s.id));
      bones.forEach((b) => scanId(b.id));
      cuboids.forEach((c) => scanId(c.id));
      ports.forEach((p) => scanId(p.id));
      _idSeq = maxNumericId + 1;

      const restored = {
        name: slugify(raw.name || 'base_core'),
        textureWidth: slots[0].width,
        textureHeight: slots[0].height,
        textureSlots: slots,
        bones,
        cuboids,
        ports
      };
      if (raw.settings && typeof raw.settings === 'object') {
        restored.settings = raw.settings;
      }

      this.project = restored;
      this._syncPrimaryTextureDims();
      this.emit('project');
      return this.project;
    },

    importGeoJson(obj, name) {
      if (!obj || typeof obj !== 'object') {
        throw new Error('Invalid geo.json object');
      }
      const geos = obj['minecraft:geometry'];
      let desc = {};
      let rawBones = [];

      if (Array.isArray(geos) && geos.length > 0) {
        const g = geos[0];
        desc = g.description || {};
        rawBones = Array.isArray(g.bones) ? g.bones : [];
      } else {
        // Legacy Bedrock 1.8.0 fallback
        const key = Object.keys(obj).find((k) => k.startsWith('geometry.'));
        if (!key) {
          throw new Error('Unsupported geo.json format: missing minecraft:geometry');
        }
        const g = obj[key];
        desc = {
          identifier: key,
          texture_width: g.texturewidth || 64,
          texture_height: g.textureheight || 64
        };
        rawBones = Array.isArray(g.bones) ? g.bones : [];
      }

      const derivedName = name
        ? slugify(String(name).replace(/\.geo\.json$/i, ''))
        : slugify(String(desc.identifier || 'imported').replace(/^geometry\.[^.]+\./, ''));

      const texW = Math.max(16, parseInt(desc.texture_width, 10) || 64);
      const texH = Math.max(16, parseInt(desc.texture_height, 10) || 64);

      const metaSlots = obj.basenexus_texture_slots && typeof obj.basenexus_texture_slots === 'object'
        ? obj.basenexus_texture_slots
        : null;

      let importedSlots;
      if (metaSlots && Array.isArray(metaSlots.slots) && metaSlots.slots.length > 0) {
        importedSlots = metaSlots.slots.map((s, idx) => {
          const sName = String(s.name || (idx === 0 ? `${derivedName}_base` : `slot_${idx + 1}`)).trim();
          return {
            id: String(s.id || (idx === 0 ? 'slot_base' : `slot_${idx + 1}`)),
            name: sName,
            filename: sanitizeSlotFilename(s.filename, sName),
            width: sanitizeSlotDim(s.width, idx === 0 ? texW : 64),
            height: sanitizeSlotDim(s.height, idx === 0 ? texH : 64),
            hasGlow: Boolean(s.hasGlow)
          };
        });
      } else {
        importedSlots = [
          {
            id: 'slot_base',
            name: `${derivedName}_base`,
            filename: `${derivedName}_base.png`,
            width: texW,
            height: texH,
            hasGlow: false
          },
          {
            id: 'slot_crystal',
            name: 'core_crystal',
            filename: 'core_crystal.png',
            width: 64,
            height: 64,
            hasGlow: true
          },
          {
            id: 'slot_emissive',
            name: 'core_emissive',
            filename: 'core_emissive.png',
            width: 64,
            height: 64,
            hasGlow: true
          }
        ];
      }

      const validSlotIds = new Set(importedSlots.map((s) => s.id));
      const defaultSlotId = importedSlots[0].id;
      const metaBoneMap = (metaSlots && metaSlots.bones && typeof metaSlots.bones === 'object') ? metaSlots.bones : {};
      const metaCubeMap = (metaSlots && metaSlots.cuboids && typeof metaSlots.cuboids === 'object') ? metaSlots.cuboids : {};

      _idSeq = 1;
      const newProject = {
        name: derivedName,
        textureWidth: importedSlots[0].width,
        textureHeight: importedSlots[0].height,
        textureSlots: importedSlots,
        bones: [],
        cuboids: [],
        ports: []
      };

      const nameToId = new Map();
      const pendingParents = [];
      let maxFoundTier = 0;

      // Pass 1: create bones
      for (const rb of rawBones) {
        const boneName = String(rb.name || `bone_${newProject.bones.length + 1}`);
        const boneId = nameToId.has(boneName) ? nextId('bone') : boneName;
        nameToId.set(boneName, boneId);

        const inferredTier = inferTierFromBoneName(boneName, 0);
        if (inferredTier > maxFoundTier) maxFoundTier = inferredTier;

        const mappedBoneSlot = metaBoneMap[boneName];
        const boneSlotId = (mappedBoneSlot && validSlotIds.has(mappedBoneSlot)) ? mappedBoneSlot : defaultSlotId;

        newProject.bones.push({
          id: boneId,
          name: boneName,
          parent: null,
          tier: inferredTier,
          pivot: cloneVec3(rb.pivot, [0, 0, 0]),
          rotation: cloneVec3(rb.rotation, [0, 0, 0]),
          visible: true,
          textureSlotId: boneSlotId
        });
        pendingParents.push({ boneIndex: newProject.bones.length - 1, parentName: rb.parent || null });
      }

      // Pass 2: resolve parent ids
      for (const link of pendingParents) {
        if (link.parentName && nameToId.has(link.parentName)) {
          newProject.bones[link.boneIndex].parent = nameToId.get(link.parentName);
        }
      }

      // Pass 3: create cuboids (supports both box UV arrays and per-face UV objects)
      let cubeCounter = 1;
      for (let bi = 0; bi < rawBones.length; bi += 1) {
        const rb = rawBones[bi];
        const bone = newProject.bones[bi];
        const cubes = Array.isArray(rb.cubes) ? rb.cubes : [];
        for (let ci = 0; ci < cubes.length; ci += 1) {
          const rc = cubes[ci];
          const size = cloneVec3(rc.size, [1, 1, 1]);
          const origin = cloneVec3(rc.origin, [0, 0, 0]);
          const pivot = rc.pivot ? cloneVec3(rc.pivot, bone.pivot) : cloneVec3(bone.pivot, [0, 0, 0]);
          const rotation = cloneVec3(rc.rotation, [0, 0, 0]);
          const inflate = Number.isFinite(Number(rc.inflate)) ? round2(Number(rc.inflate)) : 0;

          let uv;
          if (Array.isArray(rc.uv)) {
            uv = convertBoxUV(rc.uv, size, Boolean(rc.mirror || rb.mirror));
          } else if (rc.uv && typeof rc.uv === 'object') {
            uv = {};
            for (const f of FACES) {
              const [fw, fh] = faceDimensions(size, f);
              uv[f] = normalizeFaceUV(rc.uv[f], fw, fh);
            }
          } else {
            uv = makeEmptyUV();
            for (const f of FACES) {
              const [fw, fh] = faceDimensions(size, f);
              uv[f] = { uv: [0, 0], uv_size: [fw, fh] };
            }
          }

          const cubeName = rc.name ? String(rc.name) : `${bone.name}_${ci + 1}`;
          const mappedCubeSlot = metaCubeMap[cubeName];
          const cubeSlotOverride = (mappedCubeSlot && validSlotIds.has(mappedCubeSlot) && mappedCubeSlot !== bone.textureSlotId)
            ? mappedCubeSlot
            : null;
          newProject.cuboids.push({
            id: `cube_${cubeCounter++}`,
            name: cubeName,
            boneId: bone.id,
            tier: bone.tier,
            origin,
            size,
            inflate,
            rotation,
            pivot,
            material: inferMaterialFromName(bone.name, cubeName),
            textureSlotId: cubeSlotOverride,
            uv
          });
        }
      }

      this.project = newProject;
      // Show all tiers present in the imported model (at least T0).
      for (let t = 0; t <= 5; t += 1) {
        this.tierVisibility[t] = t <= Math.max(2, maxFoundTier);
      }
      this.emit('project:import');
      return this.project;
    },

    exportGeoJson(maxTierOrNull, opts) {
      const options = opts && typeof opts === 'object' ? opts : {};
      const stitchAtlas = Boolean(options.stitchAtlas);
      const returnStitchInfo = Boolean(options.returnStitchInfo);

      const hasLimit = maxTierOrNull !== null && maxTierOrNull !== undefined && maxTierOrNull !== '';
      const maxTier = hasLimit ? clampTier(maxTierOrNull, 5) : 5;

      const slots = this._ensureTextureSlots();
      const includedBones = this.project.bones.filter((b) => !hasLimit || b.tier <= maxTier);
      const includedBoneIds = new Set(includedBones.map((b) => b.id));
      const boneIdToName = new Map(includedBones.map((b) => [b.id, b.name]));

      const includedCuboids = this.project.cuboids.filter(
        (c) => includedBoneIds.has(c.boneId) && (!hasLimit || c.tier <= maxTier)
      );

      // Compute stitched layout when requested (without mutating live project).
      let stitchedLayout = null;
      const placementBySlotId = new Map();
      if (stitchAtlas) {
        const usedSlotIds = new Set();
        for (const c of includedCuboids) {
          usedSlotIds.add(this.getCuboidTextureSlotId(c));
        }
        const usedSlots = slots.filter((s) => usedSlotIds.has(s.id));
        const slotsToPack = usedSlots.length > 0 ? usedSlots : [slots[0]];
        stitchedLayout = packSlotsIntoAtlas(slotsToPack);
        for (const p of stitchedLayout.placements) {
          placementBySlotId.set(p.slotId, p);
        }
      }

      // Compute visible bounds from exported cuboids.
      let minX = 0, minY = 0, minZ = 0, maxX = 0, maxY = 16, maxZ = 0;
      let hasAnyCube = false;

      const boneSlotMap = {};
      const cuboidSlotMap = {};

      const outBones = includedBones.map((b) => {
        boneSlotMap[b.name] = this.getTextureSlot(b.textureSlotId).id;

        const boneObj = {
          name: b.name
        };
        if (b.parent && includedBoneIds.has(b.parent)) {
          boneObj.parent = boneIdToName.get(b.parent);
        }
        boneObj.pivot = cloneVec3(b.pivot, [0, 0, 0]);
        const rot = cloneVec3(b.rotation, [0, 0, 0]);
        if (rot[0] !== 0 || rot[1] !== 0 || rot[2] !== 0) {
          boneObj.rotation = rot;
        }

        const cubes = this.project.cuboids
          .filter((c) => c.boneId === b.id && (!hasLimit || c.tier <= maxTier))
          .map((c) => {
            const slotId = this.getCuboidTextureSlotId(c);
            cuboidSlotMap[c.name] = slotId;
            const placement = stitchAtlas ? placementBySlotId.get(slotId) : null;
            const offsetX = placement ? placement.x : 0;
            const offsetY = placement ? placement.y : 0;

            const o = cloneVec3(c.origin, [0, 0, 0]);
            const s = cloneVec3(c.size, [1, 1, 1]);
            if (!hasAnyCube) {
              minX = o[0]; minY = o[1]; minZ = o[2];
              maxX = o[0] + s[0]; maxY = o[1] + s[1]; maxZ = o[2] + s[2];
              hasAnyCube = true;
            } else {
              if (o[0] < minX) minX = o[0];
              if (o[1] < minY) minY = o[1];
              if (o[2] < minZ) minZ = o[2];
              if (o[0] + s[0] > maxX) maxX = o[0] + s[0];
              if (o[1] + s[1] > maxY) maxY = o[1] + s[1];
              if (o[2] + s[2] > maxZ) maxZ = o[2] + s[2];
            }

            const cubeObj = {
              origin: o,
              size: s
            };
            if (c.inflate) cubeObj.inflate = round2(c.inflate);
            const crot = cloneVec3(c.rotation, [0, 0, 0]);
            if (crot[0] !== 0 || crot[1] !== 0 || crot[2] !== 0) {
              cubeObj.pivot = cloneVec3(c.pivot, b.pivot);
              cubeObj.rotation = crot;
            }

            const uvObj = {};
            for (const f of FACES) {
              const [fw, fh] = faceDimensions(s, f);
              const faceUV = (c.uv && c.uv[f]) ? c.uv[f] : { uv: [0, 0], uv_size: [fw, fh] };
              const entry = {
                uv: [
                  round2((Number(faceUV.uv[0]) || 0) + offsetX),
                  round2((Number(faceUV.uv[1]) || 0) + offsetY)
                ],
                uv_size: [
                  round2(Number(faceUV.uv_size[0]) || fw),
                  round2(Number(faceUV.uv_size[1]) || fh)
                ]
              };
              if (typeof faceUV.rotation === 'number' && faceUV.rotation !== 0) {
                entry.rotation = faceUV.rotation;
              }
              if (typeof faceUV.material_instance === 'string' && faceUV.material_instance) {
                entry.material_instance = faceUV.material_instance;
              }
              uvObj[f] = entry;
            }
            cubeObj.uv = uvObj;
            return cubeObj;
          });

        if (cubes.length > 0) {
          boneObj.cubes = cubes;
        }
        return boneObj;
      });

      const boundsW = round2(Math.max(1.0, (Math.max(maxX - minX, maxZ - minZ) / 16) + 0.5));
      const boundsH = round2(Math.max(1.0, ((maxY - minY) / 16) + 0.5));
      const offsetY = round2(((minY + maxY) / 2) / 16);

      const idSuffix = hasLimit ? `_t${maxTier}` : '';
      const identifier = `geometry.basenexus.${slugify(this.project.name)}${idSuffix}`;

      const outTexW = stitchedLayout ? stitchedLayout.width : (slots[0] ? slots[0].width : (this.project.textureWidth || 128));
      const outTexH = stitchedLayout ? stitchedLayout.height : (slots[0] ? slots[0].height : (this.project.textureHeight || 128));

      const geo = {
        format_version: '1.12.0',
        'minecraft:geometry': [
          {
            description: {
              identifier,
              texture_width: outTexW,
              texture_height: outTexH,
              visible_bounds_width: boundsW,
              visible_bounds_height: boundsH,
              visible_bounds_offset: [0, offsetY, 0]
            },
            bones: outBones
          }
        ]
      };

      if (!stitchAtlas) {
        geo.basenexus_texture_slots = {
          slots: slots.map((s) => ({
            id: s.id,
            name: s.name,
            filename: s.filename,
            width: s.width,
            height: s.height,
            hasGlow: Boolean(s.hasGlow)
          })),
          bones: boneSlotMap,
          cuboids: cuboidSlotMap
        };
      }

      if (returnStitchInfo) {
        return { geo, stitchedLayout };
      }
      return geo;
    },

    exportProjectManifest() {
      const slots = this._ensureTextureSlots();
      const slotById = new Map(slots.map((s) => [s.id, s]));

      return {
        name: this.project.name,
        textureSlots: slots.map((s) => ({
          id: s.id,
          name: s.name,
          filename: s.filename,
          width: s.width,
          height: s.height,
          hasGlow: Boolean(s.hasGlow)
        })),
        bones: this.project.bones.map((b) => {
          const slot = slotById.get(b.textureSlotId) || slots[0];
          return {
            id: b.id,
            name: b.name,
            parent: b.parent,
            tier: b.tier,
            pivot: cloneVec3(b.pivot, [0, 0, 0]),
            rotation: cloneVec3(b.rotation, [0, 0, 0]),
            visible: b.visible !== false,
            textureSlotId: slot.id,
            textureFilename: slot.filename
          };
        }),
        cuboids: this.project.cuboids.map((c) => {
          const resolvedId = this.getCuboidTextureSlotId(c);
          const resolvedSlot = slotById.get(resolvedId) || slots[0];
          const uvCopy = {};
          for (const f of FACES) {
            const [fw, fh] = faceDimensions(c.size, f);
            const faceUV = (c.uv && c.uv[f]) ? c.uv[f] : { uv: [0, 0], uv_size: [fw, fh] };
            uvCopy[f] = normalizeFaceUV(faceUV, fw, fh);
          }
          return {
            id: c.id,
            name: c.name,
            boneId: c.boneId,
            tier: c.tier,
            origin: cloneVec3(c.origin, [0, 0, 0]),
            size: cloneVec3(c.size, [1, 1, 1]),
            inflate: round2(c.inflate || 0),
            rotation: cloneVec3(c.rotation, [0, 0, 0]),
            pivot: cloneVec3(c.pivot, [0, 0, 0]),
            material: c.material,
            textureSlotId: c.textureSlotId || null,
            resolvedTextureSlotId: resolvedSlot.id,
            textureFilename: resolvedSlot.filename,
            uv: uvCopy
          };
        }),
        ports: this.project.ports.map((p) => ({
          id: p.id,
          name: p.name,
          kind: p.kind,
          pos: cloneVec3(p.pos, [0, 0, 0]),
          dir: p.dir,
          tier: p.tier
        }))
      };
    },

    generateJavaSkeleton(tierNum) {
      const hasTier = tierNum !== null && tierNum !== undefined && tierNum !== '';
      const tier = hasTier ? clampTier(tierNum, 0) : 5;
      const slug = slugify(this.project.name);
      const classBase = toPascalCase(this.project.name);
      const modelClass = `${classBase}Model`;
      const rendererClass = `${classBase}Renderer`;
      const tierSuffix = `_t${tier}`;

      const slots = this._ensureTextureSlots();
      const bones = this.project.bones.filter((b) => !hasTier || b.tier <= tier);
      const ports = this.project.ports.filter((p) => !hasTier || p.tier <= tier);

      const textureSlotArrayLines = slots.map((s, idx) => {
        const comma = idx < slots.length - 1 ? ',' : '';
        const glowNote = s.hasGlow ? ', glowmask' : '';
        return `        "${s.filename}"${comma} // ${s.id} (${s.width}x${s.height}${glowNote})`;
      });

      const textureSlotConstLines = slots.map(
        (s) => `    public static final ResourceLocation TEXTURE_SLOT_${toUpperConst(s.name)} = ResourceLocation.fromNamespaceAndPath(BaseNexus.MODID, "textures/block/${s.filename}");`
      );

      const boneConstLines = bones.length
        ? bones.map((b) => {
            const slot = this.getTextureSlot(b.textureSlotId);
            return `    public static final String BONE_${toUpperConst(b.name)} = "${b.name}"; // T${b.tier} | texture: ${slot.filename} (${slot.id})`;
          })
        : ['    // (no bones defined)'];

      const pivotLines = bones.length
        ? bones.map((b) => {
            const p = cloneVec3(b.pivot, [0, 0, 0]);
            const slot = this.getTextureSlot(b.textureSlotId);
            return `        // ${b.name} (T${b.tier}): pivot [${p[0]}, ${p[1]}, ${p[2]}] px | texture: ${slot.filename} (${slot.id})`;
          })
        : ['        // (no pivots defined)'];

      const portConstLines = ports.length
        ? ports.map((p) => {
            const pos = cloneVec3(p.pos, [0, 0, 0]);
            const bx = round2(pos[0] / 16);
            const by = round2(pos[1] / 16);
            const bz = round2(pos[2] / 16);
            return `    public static final PortSpec PORT_${toUpperConst(p.name)} = new PortSpec("${p.kind}", Direction.${p.dir.toUpperCase()}, ${bx}f, ${by}f, ${bz}f, ${p.tier});`;
          })
        : ['    // (no logistics ports defined)'];

      const lines = [
        `// Generated by BaseNexus Web Studio (Target: Minecraft 1.21.1 / NeoForge 21.1.77 / GeckoLib 4.9.6)`,
        `// Project: ${this.project.name} | Tier filter: T${tier} | Primary Slot: ${this.project.textureWidth}x${this.project.textureHeight} | Texture Slots: ${slots.length}`,
        ``,
        `// =====================================================================`,
        `// ${modelClass}.java (package com.basenexus.client.model)`,
        `// =====================================================================`,
        `package com.basenexus.client.model;`,
        ``,
        `import com.basenexus.BaseNexus;`,
        `import net.minecraft.core.Direction;`,
        `import net.minecraft.resources.ResourceLocation;`,
        `import software.bernie.geckolib.animatable.GeoBlockEntity;`,
        `import software.bernie.geckolib.model.GeoModel;`,
        ``,
        `public class ${modelClass}<T extends GeoBlockEntity> extends GeoModel<T> {`,
        `    public record PortSpec(String kind, Direction dir, float offsetX, float offsetY, float offsetZ, int minTier) {}`,
        ``,
        `    // Texture slots (separate PNGs per bone/cuboid or stitched atlas)`,
        `    public static final String[] TEXTURE_SLOTS = {`,
        ...textureSlotArrayLines,
        `    };`,
        ...textureSlotConstLines,
        ``,
        `    // Bone identifiers & bone-to-texture slot hints (from Studio hierarchy)`,
        ...boneConstLines,
        ``,
        `    // Logistics ports (positions converted from px / 16.0 to block units)`,
        ...portConstLines,
        ``,
        `    @Override`,
        `    public ResourceLocation getModelResource(T animatable) {`,
        `        return ResourceLocation.fromNamespaceAndPath(BaseNexus.MODID, "geo/block/${slug}${tierSuffix}.geo.json");`,
        `    }`,
        ``,
        `    @Override`,
        `    public ResourceLocation getTextureResource(T animatable) {`,
        `        return ResourceLocation.fromNamespaceAndPath(BaseNexus.MODID, "textures/block/${slug}${tierSuffix}.png");`,
        `    }`,
        ``,
        `    @Override`,
        `    public ResourceLocation getAnimationResource(T animatable) {`,
        `        return ResourceLocation.fromNamespaceAndPath(BaseNexus.MODID, "animations/block/${slug}.animation.json");`,
        `    }`,
        `}`,
        ``,
        `// =====================================================================`,
        `// ${rendererClass}.java (package com.basenexus.client.renderer)`,
        `// =====================================================================`,
        `package com.basenexus.client.renderer;`,
        ``,
        `import com.basenexus.client.model.${modelClass};`,
        `import com.mojang.blaze3d.vertex.PoseStack;`,
        `import net.minecraft.client.renderer.MultiBufferSource;`,
        `import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;`,
        `import net.minecraft.world.level.block.entity.BlockEntity;`,
        `import software.bernie.geckolib.animatable.GeoBlockEntity;`,
        `import software.bernie.geckolib.cache.object.BakedGeoModel;`,
        `import software.bernie.geckolib.renderer.GeoBlockRenderer;`,
        `import software.bernie.geckolib.renderer.layer.AutoGlowingGeoLayer;`,
        ``,
        `public class ${rendererClass}<T extends BlockEntity & GeoBlockEntity> extends GeoBlockRenderer<T> {`,
        `    public ${rendererClass}(BlockEntityRendererProvider.Context context) {`,
        `        super(new ${modelClass}<>());`,
        `        // Expects ${slug}${tierSuffix}_glowmask.png next to the base texture (or per-slot glowmasks).`,
        `        this.addRenderLayer(new AutoGlowingGeoLayer<>(this));`,
        `    }`,
        ``,
        `    @Override`,
        `    public void preRender(PoseStack poseStack, T animatable, BakedGeoModel model,`,
        `                          MultiBufferSource bufferSource, com.mojang.blaze3d.vertex.VertexConsumer buffer,`,
        `                          boolean isReRender, float partialTick, int packedLight, int packedOverlay, int colour) {`,
        `        super.preRender(poseStack, animatable, model, bufferSource, buffer, isReRender, partialTick, packedLight, packedOverlay, colour);`,
        `        // Bone pivots & texture slot hints (Bedrock pixel units):`,
        ...pivotLines,
        `    }`,
        `}`
      ];

      return lines.join('\n');
    }
  };

  // Expose helper constants if UI wants them (read-only convenience)
  StudioCore.FACES = FACES.slice();
  StudioCore.MATERIALS = VALID_MATERIALS.slice();
  StudioCore.PORT_KINDS = VALID_PORT_KINDS.slice();
  StudioCore.DIRS = VALID_DIRS.slice();

  global.StudioCore = StudioCore;
})(window);
