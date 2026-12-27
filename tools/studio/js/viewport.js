/* BaseNexus Web Studio — 3D Viewport Module (offline Three.js r147)
 * Attaches window.StudioViewport
 */
(function () {
  "use strict";

  const FACE_ORDER = ["east", "west", "up", "down", "south", "north"]; // BoxGeometry: +x, -x, +y, -y, +z, -z

  const PORT_COLORS = {
    FE_IN: 0x22c55e,
    FE_OUT: 0xf59e0b,
    CABLE: 0x38bdf8,
    NET: 0xa855f7,
    FLUID: 0x06b6d4
  };

  const FACE_NORMALS = {
    east: [1, 0, 0],
    west: [-1, 0, 0],
    up: [0, 1, 0],
    down: [0, -1, 0],
    south: [0, 0, 1],
    north: [0, 0, -1]
  };

  const state = {
    initialized: false,
    container: null,
    scene: null,
    camera: null,
    renderer: null,
    rafId: null,
    resizeObserver: null,
    clockStart: performance.now(),

    onSelectCuboid: null,
    onDropPngOnFace: null,

    // Scene groups
    gridGroup: null,
    axesGroup: null,
    modelRoot: null,
    portsGroup: null,
    dropHighlight: null,

    // Live textures & shared materials (fallback + per-slot map)
    albedoCanvas: null,
    glowCanvas: null,
    albedoTex: null,
    glowTex: null,
    mainMaterial: null,
    emissiveMaterial: null,
    slotMaterials: new Map(), // slotId -> { albedoTex, glowTex, albedoMat, glowMat, width, height, albedoCanvas, glowCanvas }

    // Cached scene refs for animation / selection
    boneEntries: [],          // { name, group, basePos, baseRot, mode, phase }
    cuboidMeshes: [],         // primary raycastable meshes
    cuboidMeshMap: new Map(), // id -> mesh
    selectionWire: null,
    selectedCuboidId: null,
    lastProject: null,
    lastTierVisibility: null,

    // Options
    options: {
      gridMode: "1x1", // '1x1' | '3x3' | '5x5'
      showAxes: true,
      showPivots: false,
      showPorts: true,
      animEnabled: true,
      ringSpeed: 1.0,
      crystalAmp: 0.055,
      crystalSpeed: 2.0,
      showEmissive: true
    },

    // Orbit controls state (smooth spherical)
    orbit: {
      target: null,
      desiredTarget: null,
      theta: Math.PI * 0.25,
      phi: Math.PI * 0.36,
      radius: 2.8,
      desiredTheta: Math.PI * 0.25,
      desiredPhi: Math.PI * 0.36,
      desiredRadius: 2.8,
      dragging: false,
      mode: null, // 'orbit' | 'pan'
      downX: 0,
      downY: 0,
      lastX: 0,
      lastY: 0
    },

    raycaster: null,
    pointerNDC: null
  };

  function degToRad(d) {
    return (Number(d) || 0) * Math.PI / 180;
  }

  function isSharedMaterial(mat) {
    if (!mat) return false;
    if (mat === state.mainMaterial || mat === state.emissiveMaterial) return true;
    for (const entry of state.slotMaterials.values()) {
      if (entry && (entry.albedoMat === mat || entry.glowMat === mat)) {
        return true;
      }
    }
    return false;
  }

  function disposeObjectTree(obj) {
    if (!obj) return;
    obj.traverse((child) => {
      if (child.geometry && typeof child.geometry.dispose === "function") {
        child.geometry.dispose();
      }
      if (child.material && !isSharedMaterial(child.material)) {
        if (Array.isArray(child.material)) {
          child.material.forEach((m) => {
            if (m && !isSharedMaterial(m) && m.dispose) m.dispose();
          });
        } else if (child.material.dispose) {
          child.material.dispose();
        }
      }
    });
  }

  function clearGroup(group) {
    if (!group) return;
    while (group.children.length > 0) {
      const child = group.children.pop();
      disposeObjectTree(child);
    }
  }

  function makeCanvasTexture(canvas) {
    const tex = new THREE.CanvasTexture(canvas);
    tex.magFilter = THREE.NearestFilter;
    tex.minFilter = THREE.NearestFilter;
    tex.generateMipmaps = false;
    tex.wrapS = THREE.ClampToEdgeWrapping;
    tex.wrapT = THREE.ClampToEdgeWrapping;
    if (typeof THREE.sRGBEncoding !== "undefined") {
      tex.encoding = THREE.sRGBEncoding;
    }
    tex.needsUpdate = true;
    return tex;
  }

  function createSlotAlbedoMaterial(tex) {
    return new THREE.MeshLambertMaterial({
      color: 0xffffff,
      map: tex || null,
      transparent: true,
      alphaTest: 0.05,
      side: THREE.DoubleSide
    });
  }

  function createSlotGlowMaterial(tex) {
    return new THREE.MeshBasicMaterial({
      color: 0xffffff,
      map: tex || null,
      transparent: true,
      blending: THREE.AdditiveBlending,
      depthWrite: false,
      polygonOffset: true,
      polygonOffsetFactor: -1,
      polygonOffsetUnits: -1,
      side: THREE.DoubleSide
    });
  }

  function disposeSlotMaterialEntry(entry) {
    if (!entry) return;
    if (entry.albedoTex && typeof entry.albedoTex.dispose === "function") entry.albedoTex.dispose();
    if (entry.glowTex && typeof entry.glowTex.dispose === "function") entry.glowTex.dispose();
    if (entry.albedoMat && typeof entry.albedoMat.dispose === "function") entry.albedoMat.dispose();
    if (entry.glowMat && typeof entry.glowMat.dispose === "function") entry.glowMat.dispose();
  }

  function upsertSlotMaterial(slotId, info) {
    const id = String(slotId || "slot_base");
    const albedoCanvas = info && info.albedoCanvas ? info.albedoCanvas : null;
    const glowCanvas = info && info.glowCanvas ? info.glowCanvas : null;
    const w = Math.max(1, Number((info && info.width) || (albedoCanvas && albedoCanvas.width) || (glowCanvas && glowCanvas.width) || 128));
    const h = Math.max(1, Number((info && info.height) || (albedoCanvas && albedoCanvas.height) || (glowCanvas && glowCanvas.height) || 128));

    let entry = state.slotMaterials.get(id);
    let structuralChange = false;

    if (!entry) {
      const albedoTex = albedoCanvas ? makeCanvasTexture(albedoCanvas) : null;
      const glowTex = glowCanvas ? makeCanvasTexture(glowCanvas) : null;
      entry = {
        albedoTex,
        glowTex,
        albedoMat: createSlotAlbedoMaterial(albedoTex),
        glowMat: createSlotGlowMaterial(glowTex),
        width: w,
        height: h,
        albedoCanvas,
        glowCanvas
      };
      state.slotMaterials.set(id, entry);
      structuralChange = true;
    } else {
      const dimsChanged = entry.width !== w || entry.height !== h;
      if (dimsChanged) {
        entry.width = w;
        entry.height = h;
        structuralChange = true;
      }

      if (albedoCanvas) {
        if (!entry.albedoTex || entry.albedoCanvas !== albedoCanvas || dimsChanged) {
          if (entry.albedoTex) entry.albedoTex.dispose();
          entry.albedoTex = makeCanvasTexture(albedoCanvas);
          entry.albedoCanvas = albedoCanvas;
          entry.albedoMat.map = entry.albedoTex;
          entry.albedoMat.needsUpdate = true;
        } else {
          entry.albedoTex.needsUpdate = true;
        }
      } else if (entry.albedoTex) {
        entry.albedoTex.dispose();
        entry.albedoTex = null;
        entry.albedoCanvas = null;
        entry.albedoMat.map = null;
        entry.albedoMat.needsUpdate = true;
      }

      const hadGlow = !!entry.glowTex;
      if (glowCanvas) {
        if (!entry.glowTex || entry.glowCanvas !== glowCanvas || dimsChanged) {
          if (entry.glowTex) entry.glowTex.dispose();
          entry.glowTex = makeCanvasTexture(glowCanvas);
          entry.glowCanvas = glowCanvas;
          entry.glowMat.map = entry.glowTex;
          entry.glowMat.needsUpdate = true;
        } else {
          entry.glowTex.needsUpdate = true;
        }
      } else if (entry.glowTex) {
        entry.glowTex.dispose();
        entry.glowTex = null;
        entry.glowCanvas = null;
        entry.glowMat.map = null;
        entry.glowMat.needsUpdate = true;
      }

      if (hadGlow !== !!entry.glowTex) {
        structuralChange = true;
      }
    }

    return structuralChange;
  }

  function resolveCuboidSlot(cuboid, project) {
    const fallbackW = Math.max(1, Number((project && (project.textureWidth || project.texture_width)) || 128));
    const fallbackH = Math.max(1, Number((project && (project.textureHeight || project.texture_height)) || 128));
    const fallback = { id: "slot_base", width: fallbackW, height: fallbackH };

    if (cuboid && window.StudioCore && typeof window.StudioCore.getCuboidTextureSlot === "function") {
      try {
        const slot = window.StudioCore.getCuboidTextureSlot(cuboid, project);
        if (slot && slot.id) {
          return {
            id: String(slot.id),
            width: Math.max(1, Number(slot.width) || fallbackW),
            height: Math.max(1, Number(slot.height) || fallbackH)
          };
        }
      } catch (_) {}
    }

    if (project && Array.isArray(project.textureSlots) && project.textureSlots.length > 0) {
      let desiredId = cuboid && (cuboid.textureSlotId || cuboid.textureSlot) ? String(cuboid.textureSlotId || cuboid.textureSlot) : null;
      if (!desiredId && cuboid && Array.isArray(project.bones)) {
        const bone = project.bones.find((b) => b && (b.id === cuboid.boneId || b.name === cuboid.bone));
        if (bone && (bone.textureSlotId || bone.textureSlot)) {
          desiredId = String(bone.textureSlotId || bone.textureSlot);
        }
      }
      if (desiredId) {
        const match = project.textureSlots.find((s) => s && String(s.id) === desiredId);
        if (match) {
          return {
            id: String(match.id),
            width: Math.max(1, Number(match.width) || fallbackW),
            height: Math.max(1, Number(match.height) || fallbackH)
          };
        }
      }
      const baseSlot = project.textureSlots.find((s) => s && String(s.id) === "slot_base") || project.textureSlots[0];
      if (baseSlot && baseSlot.id) {
        return {
          id: String(baseSlot.id),
          width: Math.max(1, Number(baseSlot.width) || fallbackW),
          height: Math.max(1, Number(baseSlot.height) || fallbackH)
        };
      }
    }

    return fallback;
  }

  function ensureDefaultMaterials() {
    if (!state.mainMaterial) {
      state.mainMaterial = createSlotAlbedoMaterial(state.albedoTex);
    }
    if (!state.emissiveMaterial) {
      state.emissiveMaterial = createSlotGlowMaterial(state.glowTex);
    }
    if (state.albedoTex) {
      state.mainMaterial.map = state.albedoTex;
      state.mainMaterial.needsUpdate = true;
    }
    if (state.glowTex) {
      state.emissiveMaterial.map = state.glowTex;
      state.emissiveMaterial.needsUpdate = true;
    }
  }

  function makeLineBox(minX, minY, minZ, maxX, maxY, maxZ, color, opacity) {
    const sx = Math.max(0.001, maxX - minX);
    const sy = Math.max(0.001, maxY - minY);
    const sz = Math.max(0.001, maxZ - minZ);
    const box = new THREE.BoxGeometry(sx, sy, sz);
    const edges = new THREE.EdgesGeometry(box);
    box.dispose();
    const line = new THREE.LineSegments(
      edges,
      new THREE.LineBasicMaterial({ color, transparent: opacity < 1, opacity })
    );
    line.position.set((minX + maxX) * 0.5, (minY + maxY) * 0.5, (minZ + maxZ) * 0.5);
    return line;
  }

  function makeFloorGrid(x0, z0, x1, z1, step, y, color, opacity) {
    const pts = [];
    const eps = 1e-5;
    for (let x = x0; x <= x1 + eps; x += step) {
      pts.push(x, y, z0, x, y, z1);
    }
    for (let z = z0; z <= z1 + eps; z += step) {
      pts.push(x0, y, z, x1, y, z);
    }
    const geo = new THREE.BufferGeometry();
    geo.setAttribute("position", new THREE.Float32BufferAttribute(pts, 3));
    return new THREE.LineSegments(
      geo,
      new THREE.LineBasicMaterial({ color, transparent: opacity < 1, opacity })
    );
  }

  function rebuildGrid() {
    if (!state.gridGroup) return;
    clearGroup(state.gridGroup);

    const mode = state.options.gridMode || "1x1";
    const span = mode === "5x5" ? 5 : mode === "3x3" ? 3 : 1;
    const halfExtra = Math.floor(span / 2);

    // Subtle outer floor grid (1-block cells)
    const floorMinX = 0 - Math.max(1, halfExtra);
    const floorMaxX = 1 + Math.max(1, halfExtra);
    const floorMinZ = 0 - Math.max(1, halfExtra);
    const floorMaxZ = 1 + Math.max(1, halfExtra);
    state.gridGroup.add(makeFloorGrid(floorMinX, floorMinZ, floorMaxX, floorMaxZ, 1, -0.002, 0x263447, 0.72));

    // Fine 16x16 pixel sub-grid inside the primary [0..1] block footprint
    state.gridGroup.add(makeFloorGrid(0, 0, 1, 1, 1 / 16, 0.0005, 0x334155, 0.48));
    // Quarter-block (4px) accent grid lines on floor
    state.gridGroup.add(makeFloorGrid(0, 0, 1, 1, 0.25, 0.001, 0x475569, 0.65));

    // Subtle 16x16 vertical pixel tick frame on back edges of the 1x1x1 block
    const tickPts = [];
    for (let i = 1; i < 16; i++) {
      const p = i / 16;
      const major = i % 4 === 0 ? 0.045 : 0.022;
      tickPts.push(p, 0, 0, p, major, 0);
      tickPts.push(0, p, 0, major, p, 0);
      tickPts.push(0, p, 0, 0, p, major);
    }
    const tickGeo = new THREE.BufferGeometry();
    tickGeo.setAttribute("position", new THREE.Float32BufferAttribute(tickPts, 3));
    state.gridGroup.add(new THREE.LineSegments(
      tickGeo,
      new THREE.LineBasicMaterial({ color: 0x38bdf8, transparent: true, opacity: 0.22 })
    ));

    // Primary 1x1x1 block wireframe
    state.gridGroup.add(makeLineBox(0, 0, 0, 1, 1, 1, 0x38bdf8, 0.34));

    // Multiblock bounds outline for 3x3 or 5x5
    if (span > 1) {
      const minX = -halfExtra;
      const maxX = 1 + halfExtra;
      const minZ = -halfExtra;
      const maxZ = 1 + halfExtra;
      state.gridGroup.add(makeLineBox(minX, 0, minZ, maxX, span, maxZ, 0x0ea5e9, 0.52));
      state.gridGroup.add(makeFloorGrid(minX, minZ, maxX, maxZ, 1, 0.0015, 0x0284c7, 0.55));
    }
  }

  function rebuildAxes() {
    if (!state.axesGroup) return;
    clearGroup(state.axesGroup);
    state.axesGroup.visible = !!state.options.showAxes;

    const len = 1.35;
    const specs = [
      { dir: [1, 0, 0], color: 0xef4444, rot: [0, 0, -Math.PI / 2] }, // +X red
      { dir: [0, 1, 0], color: 0x22c55e, rot: [0, 0, 0] },            // +Y green
      { dir: [0, 0, 1], color: 0x3b82f6, rot: [Math.PI / 2, 0, 0] }   // +Z blue
    ];
    for (const s of specs) {
      const geo = new THREE.BufferGeometry().setFromPoints([
        new THREE.Vector3(0, 0.003, 0),
        new THREE.Vector3(s.dir[0] * len, s.dir[1] * len + 0.003, s.dir[2] * len)
      ]);
      const mat = new THREE.LineBasicMaterial({ color: s.color });
      state.axesGroup.add(new THREE.Line(geo, mat));

      const cone = new THREE.Mesh(
        new THREE.ConeGeometry(0.028, 0.085, 8),
        new THREE.MeshBasicMaterial({ color: s.color })
      );
      cone.position.set(s.dir[0] * len, s.dir[1] * len + 0.003, s.dir[2] * len);
      cone.rotation.set(s.rot[0], s.rot[1], s.rot[2]);
      state.axesGroup.add(cone);
    }
  }

  function createPivotMarker() {
    const g = new THREE.Group();
    g.name = "__pivot_marker__";
    const oct = new THREE.Mesh(
      new THREE.OctahedronGeometry(0.036, 0),
      new THREE.MeshBasicMaterial({
        color: 0xfbbf24,
        depthTest: false,
        transparent: true,
        opacity: 0.92
      })
    );
    oct.renderOrder = 990;
    oct.raycast = () => {};
    g.add(oct);

    const arm = 0.11;
    const pts = [
      -arm, 0, 0, arm, 0, 0,
      0, -arm, 0, 0, arm, 0,
      0, 0, -arm, 0, 0, arm
    ];
    const lGeo = new THREE.BufferGeometry();
    lGeo.setAttribute("position", new THREE.Float32BufferAttribute(pts, 3));
    const cross = new THREE.LineSegments(
      lGeo,
      new THREE.LineBasicMaterial({
        color: 0xf59e0b,
        depthTest: false,
        transparent: true,
        opacity: 0.85
      })
    );
    cross.renderOrder = 989;
    cross.raycast = () => {};
    g.add(cross);
    return g;
  }

  function normalizeFaceKey(k) {
    if (!k) return "north";
    const s = String(k).toLowerCase();
    if (s === "+x" || s === "east" || s === "right") return "east";
    if (s === "-x" || s === "west" || s === "left") return "west";
    if (s === "+y" || s === "up" || s === "top") return "up";
    if (s === "-y" || s === "down" || s === "bottom") return "down";
    if (s === "+z" || s === "south" || s === "front") return "south";
    if (s === "-z" || s === "north" || s === "back") return "north";
    return "north";
  }

  function parseFaceUv(entry, fallback) {
    if (!entry) return fallback;
    if (Array.isArray(entry) && entry.length >= 4) {
      return [Number(entry[0]) || 0, Number(entry[1]) || 0, Number(entry[2]) || 0, Number(entry[3]) || 0];
    }
    if (Array.isArray(entry.uv) && entry.uv.length >= 2) {
      const sz = Array.isArray(entry.uv_size) ? entry.uv_size : (Array.isArray(entry.size) ? entry.size : [fallback[2], fallback[3]]);
      return [Number(entry.uv[0]) || 0, Number(entry.uv[1]) || 0, Number(sz[0]) || 0, Number(sz[1]) || 0];
    }
    if (typeof entry.u === "number" && typeof entry.v === "number") {
      return [entry.u, entry.v, Number(entry.w) || fallback[2], Number(entry.h) || fallback[3]];
    }
    return fallback;
  }

  function applyBoxUVs(geom, cuboid, tw, th) {
    const sz = cuboid.size || [1, 1, 1];
    const w = Math.max(0, Number(sz[0]) || 0);
    const h = Math.max(0, Number(sz[1]) || 0);
    const d = Math.max(0, Number(sz[2]) || 0);

    const safeW = Math.max(1, tw || 64);
    const safeH = Math.max(1, th || 64);

    let faceRects;
    if (Array.isArray(cuboid.uv) && cuboid.uv.length >= 2) {
      const u = Number(cuboid.uv[0]) || 0;
      const v = Number(cuboid.uv[1]) || 0;
      faceRects = {
        east:  [u + d + w, v + d, d, h],
        west:  [u, v + d, d, h],
        up:    [u + d, v, w, d],
        down:  [u + d + w, v, w, d],
        south: [u + d, v + d, w, h],
        north: [u + d + w + d, v + d, w, h]
      };
    } else if (cuboid.uv && typeof cuboid.uv === "object") {
      const uvObj = cuboid.uv;
      faceRects = {
        east:  parseFaceUv(uvObj.east,  [0, 0, d, h]),
        west:  parseFaceUv(uvObj.west,  [0, 0, d, h]),
        up:    parseFaceUv(uvObj.up,    [0, 0, w, d]),
        down:  parseFaceUv(uvObj.down,  [0, 0, w, d]),
        south: parseFaceUv(uvObj.south, [0, 0, w, h]),
        north: parseFaceUv(uvObj.north, [0, 0, w, h])
      };
    } else if (cuboid.faces && typeof cuboid.faces === "object") {
      const uvObj = cuboid.faces;
      faceRects = {
        east:  parseFaceUv(uvObj.east,  [0, 0, d, h]),
        west:  parseFaceUv(uvObj.west,  [0, 0, d, h]),
        up:    parseFaceUv(uvObj.up,    [0, 0, w, d]),
        down:  parseFaceUv(uvObj.down,  [0, 0, w, d]),
        south: parseFaceUv(uvObj.south, [0, 0, w, h]),
        north: parseFaceUv(uvObj.north, [0, 0, w, h])
      };
    } else {
      faceRects = {
        east:  [0, 0, d, h],
        west:  [0, 0, d, h],
        up:    [0, 0, w, d],
        down:  [0, 0, w, d],
        south: [0, 0, w, h],
        north: [0, 0, w, h]
      };
    }

    const uvAttr = geom.attributes.uv;
    for (let idx = 0; idx < FACE_ORDER.length; idx++) {
      const faceName = FACE_ORDER[idx];
      const rect = faceRects[faceName];
      const fu = rect[0];
      const fv = rect[1];
      const fw = rect[2];
      const fh = rect[3];

      const u0 = fu / safeW;
      const u1 = (fu + fw) / safeW;
      const v1 = 1 - fv / safeH;
      const v0 = 1 - (fv + fh) / safeH;

      const off = idx * 4;
      uvAttr.setXY(off + 0, u0, v1);
      uvAttr.setXY(off + 1, u1, v1);
      uvAttr.setXY(off + 2, u0, v0);
      uvAttr.setXY(off + 3, u1, v0);
    }
    uvAttr.needsUpdate = true;
  }

  function isTierVisible(item, tierVisibility) {
    if (!tierVisibility) return true;
    const t = item.tier;
    if (t === undefined || t === null) return true;
    if (typeof tierVisibility === "object") {
      if (Object.prototype.hasOwnProperty.call(tierVisibility, t)) {
        return !!tierVisibility[t];
      }
      const keyStr = String(t);
      if (Object.prototype.hasOwnProperty.call(tierVisibility, keyStr)) {
        return !!tierVisibility[keyStr];
      }
      const numKey = "tier" + keyStr.replace(/^tier/i, "");
      if (Object.prototype.hasOwnProperty.call(tierVisibility, numKey)) {
        return !!tierVisibility[numKey];
      }
      const plainNum = keyStr.replace(/^tier/i, "");
      if (Object.prototype.hasOwnProperty.call(tierVisibility, plainNum)) {
        return !!tierVisibility[plainNum];
      }
    }
    return true;
  }

  function classifyBoneAnim(name) {
    const n = String(name || "").toLowerCase();
    const isRing = n.includes("ring") || n.includes("orbit") || n.includes("tendril");
    const isCrystal = n.includes("crystal") || n.includes("nucleus") || n.includes("core");
    if (isRing && isCrystal) return "both";
    if (isRing) return n.includes("tendril") ? "tendril" : (n.includes("orbit") ? "orbit" : "ring");
    if (isCrystal) return "crystal";
    return null;
  }

  function buildSelectionWire(mesh) {
    if (state.selectionWire) {
      if (state.selectionWire.parent) state.selectionWire.parent.remove(state.selectionWire);
      disposeObjectTree(state.selectionWire);
      state.selectionWire = null;
    }
    if (!mesh || !mesh.geometry) return;

    const edges = new THREE.EdgesGeometry(mesh.geometry);
    const wire = new THREE.LineSegments(
      edges,
      new THREE.LineBasicMaterial({
        color: 0x22d3ee,
        depthTest: false,
        transparent: true,
        opacity: 0.98
      })
    );
    wire.scale.set(1.012, 1.012, 1.012);
    wire.renderOrder = 995;
    wire.raycast = () => {};
    mesh.add(wire);
    state.selectionWire = wire;
  }

  function rebuildPorts(project, tierVisibility) {
    if (!state.portsGroup) return;
    clearGroup(state.portsGroup);
    state.portsGroup.visible = !!state.options.showPorts;
    if (!project || !Array.isArray(project.ports)) return;

    for (const port of project.ports) {
      if (!isTierVisible(port, tierVisibility)) continue;

      const pType = String(port.kind || port.type || "CABLE").toUpperCase();
      const color = PORT_COLORS[pType] !== undefined ? PORT_COLORS[pType] : 0x38bdf8;
      const faceName = normalizeFaceKey(port.dir || port.face || port.side || "north");
      const norm = FACE_NORMALS[faceName] || [0, 0, -1];
      const nVec = new THREE.Vector3(norm[0], norm[1], norm[2]);

      let basePos;
      if (Array.isArray(port.pos) && port.pos.length >= 3) {
        const px = Number(port.pos[0]) || 0;
        const py = Number(port.pos[1]) || 0;
        const pz = Number(port.pos[2]) || 0;
        // StudioCore ports always use Bedrock pixel units (16px = 1 block, X/Z centered at 0 -> shifted +0.5)
        if (port.kind !== undefined || Math.max(Math.abs(px), Math.abs(py), Math.abs(pz)) > 2) {
          basePos = new THREE.Vector3(px / 16 + 0.5, py / 16, pz / 16 + 0.5);
        } else {
          basePos = new THREE.Vector3(px + 0.5, py + 0.5, pz + 0.5);
        }
      } else if (Array.isArray(port.position) && port.position.length >= 3) {
        const px = Number(port.position[0]) || 0;
        const py = Number(port.position[1]) || 0;
        const pz = Number(port.position[2]) || 0;
        basePos = new THREE.Vector3(px / 16 + 0.5, py / 16, pz / 16 + 0.5);
      } else {
        const off = Array.isArray(port.offset) ? port.offset : [0, 0, 0];
        basePos = new THREE.Vector3(
          0.5 + (Number(off[0]) || 0) + norm[0] * 0.54,
          0.5 + (Number(off[1]) || 0) + norm[1] * 0.54,
          0.5 + (Number(off[2]) || 0) + norm[2] * 0.54
        );
      }

      const marker = new THREE.Group();
      marker.position.copy(basePos);

      // Arrow points inward for FE_IN, outward for others
      const dirVec = nVec.clone();
      if (pType === "FE_IN") dirVec.negate();

      const quat = new THREE.Quaternion().setFromUnitVectors(new THREE.Vector3(0, 1, 0), dirVec.normalize());
      marker.quaternion.copy(quat);

      const mat = new THREE.MeshBasicMaterial({
        color,
        transparent: true,
        opacity: 0.94
      });

      const shaft = new THREE.Mesh(new THREE.CylinderGeometry(0.022, 0.022, 0.14, 8), mat);
      shaft.position.y = -0.02;
      shaft.raycast = () => {};
      marker.add(shaft);

      const cone = new THREE.Mesh(new THREE.ConeGeometry(0.056, 0.11, 10), mat);
      cone.position.y = 0.085;
      cone.raycast = () => {};
      marker.add(cone);

      // Extra collar ring for NET / FLUID / CABLE clarity
      if (pType === "NET" || pType === "FLUID" || pType === "CABLE") {
        const ring = new THREE.Mesh(
          new THREE.TorusGeometry(0.055, 0.011, 6, 12),
          new THREE.MeshBasicMaterial({ color, transparent: true, opacity: 0.72 })
        );
        ring.rotation.x = Math.PI / 2;
        ring.position.y = -0.085;
        ring.raycast = () => {};
        marker.add(ring);
      }

      // Base socket dot on block surface
      const dot = new THREE.Mesh(
        new THREE.SphereGeometry(0.032, 8, 8),
        new THREE.MeshBasicMaterial({ color: 0xffffff })
      );
      dot.position.y = pType === "FE_IN" ? 0.105 : -0.105;
      dot.raycast = () => {};
      marker.add(dot);

      state.portsGroup.add(marker);
    }
  }

  function syncScene(project, tierVisibility, selectedCuboidId) {
    if (!state.initialized) return;
    state.lastProject = project || null;
    state.lastTierVisibility = tierVisibility || null;
    state.selectedCuboidId = selectedCuboidId !== undefined ? selectedCuboidId : null;

    clearGroup(state.modelRoot);
    state.boneEntries = [];
    state.cuboidMeshes = [];
    state.cuboidMeshMap.clear();
    state.selectionWire = null;

    if (!project) {
      rebuildPorts(null);
      return;
    }

    ensureDefaultMaterials();

    const tw = Math.max(1, Number(project.textureWidth || project.texture_width || 64));
    const th = Math.max(1, Number(project.textureHeight || project.texture_height || 64));

    const bones = Array.isArray(project.bones) ? project.bones : [];
    const cuboids = Array.isArray(project.cuboids) ? project.cuboids : [];

    // Ensure root group exists and build bone maps (indexed by both id and name for StudioCore + Bedrock JSON compat)
    const boneById = new Map();
    const boneByName = new Map();
    const boneList = [];
    bones.forEach((b, idx) => {
      const name = b.name || ("bone_" + idx);
      const id = b.id !== undefined && b.id !== null ? String(b.id) : name;
      const grp = new THREE.Group();
      grp.name = name;
      const piv = Array.isArray(b.pivot) ? b.pivot : [0, 0, 0];
      const entry = {
        data: b,
        id,
        name,
        group: grp,
        pivot: [Number(piv[0]) || 0, Number(piv[1]) || 0, Number(piv[2]) || 0],
        idx
      };
      boneById.set(id, entry);
      if (!boneByName.has(name)) boneByName.set(name, entry);
      boneList.push(entry);
    });

    function resolveBone(ref) {
      if (!ref) return null;
      const key = String(ref);
      return boneById.get(key) || boneByName.get(key) || null;
    }

    // Guarantee a fallback "root" bone if cuboids reference none/missing
    let fallbackRoot = resolveBone("root");
    if (!fallbackRoot) {
      const rGrp = new THREE.Group();
      rGrp.name = "root";
      fallbackRoot = {
        data: { name: "root", parent: null, pivot: [0, 0, 0], rotation: [0, 0, 0], visible: true },
        id: "root",
        name: "root",
        group: rGrp,
        pivot: [0, 0, 0],
        idx: 999
      };
      boneById.set("root", fallbackRoot);
      boneByName.set("root", fallbackRoot);
      boneList.push(fallbackRoot);
    }

    // Wire bone hierarchy and relative pivots
    boneList.forEach((entry) => {
      const parentEntry = resolveBone(entry.data.parent);
      const safeParent = (parentEntry && parentEntry !== entry) ? parentEntry : null;
      const pPiv = safeParent ? safeParent.pivot : [0, 0, 0];

      entry.group.position.set(
        (entry.pivot[0] - pPiv[0]) / 16,
        (entry.pivot[1] - pPiv[1]) / 16,
        (entry.pivot[2] - pPiv[2]) / 16
      );

      if (Array.isArray(entry.data.rotation)) {
        entry.group.rotation.order = "ZYX";
        entry.group.rotation.set(
          degToRad(-(Number(entry.data.rotation[0]) || 0)),
          degToRad(-(Number(entry.data.rotation[1]) || 0)),
          degToRad(Number(entry.data.rotation[2]) || 0)
        );
      }

      if (safeParent) {
        safeParent.group.add(entry.group);
      } else {
        state.modelRoot.add(entry.group);
      }

      // Visibility check for bone itself (explicit visible:false or tier visibility)
      if (entry.data.visible === false || !isTierVisible(entry.data, tierVisibility)) {
        entry.group.visible = false;
      }

      // Pivot marker (visible when showPivots is true)
      if (state.options.showPivots) {
        entry.group.add(createPivotMarker());
      }

      // Animation metadata
      const animMode = classifyBoneAnim(entry.name);
      if (animMode) {
        state.boneEntries.push({
          name: entry.name,
          group: entry.group,
          basePos: entry.group.position.clone(),
          baseRot: entry.group.rotation.clone(),
          mode: animMode,
          phase: (entry.idx * 1.13) % (Math.PI * 2)
        });
      }
    });

    // Build cuboids
    cuboids.forEach((c, idx) => {
      if (!isTierVisible(c, tierVisibility)) return;

      const cId = c.id !== undefined ? String(c.id) : (c.name || ("cuboid_" + idx));
      const boneEntry = resolveBone(c.boneId || c.bone) || fallbackRoot;
      const bPiv = boneEntry.pivot;

      const slot = resolveCuboidSlot(c, project);
      const slotEntry = state.slotMaterials.get(slot.id) || state.slotMaterials.get("slot_base") || null;
      const slotTw = Math.max(1, Number(slot.width) || (slotEntry && slotEntry.width) || tw);
      const slotTh = Math.max(1, Number(slot.height) || (slotEntry && slotEntry.height) || th);
      const albedoMat = (slotEntry && slotEntry.albedoMat) ? slotEntry.albedoMat : state.mainMaterial;
      const hasSlotGlow = slotEntry ? !!slotEntry.glowTex : !!state.glowTex;
      const glowMat = (slotEntry && slotEntry.glowMat) ? slotEntry.glowMat : state.emissiveMaterial;

      const ori = Array.isArray(c.origin) ? c.origin : [0, 0, 0];
      const sz = Array.isArray(c.size) ? c.size : [1, 1, 1];
      const inf = Number(c.inflate) || 0;

      const sx = Math.max(0.01, (Number(sz[0]) || 0) + inf * 2);
      const sy = Math.max(0.01, (Number(sz[1]) || 0) + inf * 2);
      const szd = Math.max(0.01, (Number(sz[2]) || 0) + inf * 2);

      const geom = new THREE.BoxGeometry(sx / 16, sy / 16, szd / 16);
      applyBoxUVs(geom, c, slotTw, slotTh);

      const mesh = new THREE.Mesh(geom, albedoMat);
      mesh.name = c.name || cId;
      mesh.userData.cuboidId = cId;
      mesh.userData.cuboid = c;
      mesh.userData.textureSlotId = slot.id;

      const centerX = (Number(ori[0]) || 0) + (Number(sz[0]) || 0) * 0.5;
      const centerY = (Number(ori[1]) || 0) + (Number(sz[1]) || 0) * 0.5;
      const centerZ = (Number(ori[2]) || 0) + (Number(sz[2]) || 0) * 0.5;

      // Optional additive emissive glowmask overlay mesh for this cuboid's slot
      if (state.options.showEmissive && hasSlotGlow && glowMat) {
        const glowMesh = new THREE.Mesh(geom, glowMat);
        glowMesh.raycast = () => {};
        glowMesh.renderOrder = 2;
        glowMesh.userData.isGlowOverlay = true;
        mesh.add(glowMesh);
      }

      if (Array.isArray(c.rotation) && (c.rotation[0] || c.rotation[1] || c.rotation[2])) {
        const cPiv = Array.isArray(c.pivot) ? c.pivot : [centerX, centerY, centerZ];
        const pivGrp = new THREE.Group();
        pivGrp.position.set(
          (Number(cPiv[0]) - bPiv[0]) / 16,
          (Number(cPiv[1]) - bPiv[1]) / 16,
          (Number(cPiv[2]) - bPiv[2]) / 16
        );
        pivGrp.rotation.order = "ZYX";
        pivGrp.rotation.set(
          degToRad(-(Number(c.rotation[0]) || 0)),
          degToRad(-(Number(c.rotation[1]) || 0)),
          degToRad(Number(c.rotation[2]) || 0)
        );
        mesh.position.set(
          (centerX - Number(cPiv[0])) / 16,
          (centerY - Number(cPiv[1])) / 16,
          (centerZ - Number(cPiv[2])) / 16
        );
        pivGrp.add(mesh);
        boneEntry.group.add(pivGrp);
      } else {
        mesh.position.set(
          (centerX - bPiv[0]) / 16,
          (centerY - bPiv[1]) / 16,
          (centerZ - bPiv[2]) / 16
        );
        boneEntry.group.add(mesh);
      }

      state.cuboidMeshes.push(mesh);
      state.cuboidMeshMap.set(cId, mesh);
    });

    // Selection wireframe
    if (state.selectedCuboidId !== null && state.cuboidMeshMap.has(String(state.selectedCuboidId))) {
      buildSelectionWire(state.cuboidMeshMap.get(String(state.selectedCuboidId)));
    }

    // Logistics ports
    rebuildPorts(project, tierVisibility);
  }

  function updateSlotTextures(slotCanvasMap) {
    if (!slotCanvasMap || typeof slotCanvasMap !== "object") return;
    const incomingIds = new Set(Object.keys(slotCanvasMap));
    let needsResync = false;

    // Dispose removed slots cleanly
    for (const [slotId, entry] of Array.from(state.slotMaterials.entries())) {
      if (!incomingIds.has(slotId)) {
        disposeSlotMaterialEntry(entry);
        state.slotMaterials.delete(slotId);
        needsResync = true;
      }
    }

    // Create or update active slots
    for (const slotId of incomingIds) {
      const info = slotCanvasMap[slotId];
      if (!info) continue;
      if (upsertSlotMaterial(slotId, info)) {
        needsResync = true;
      }
    }

    // Keep legacy fallback refs synced to slot_base when present
    const baseEntry = state.slotMaterials.get("slot_base");
    if (baseEntry) {
      state.albedoCanvas = baseEntry.albedoCanvas;
      state.glowCanvas = baseEntry.glowCanvas;
      state.albedoTex = baseEntry.albedoTex;
      state.glowTex = baseEntry.glowTex;
      ensureDefaultMaterials();
    }

    if (needsResync && state.initialized && state.lastProject) {
      syncScene(state.lastProject, state.lastTierVisibility, state.selectedCuboidId);
    }
  }

  function updateTextures(albedoCanvas, glowCanvas) {
    const w = Math.max(1, Number((albedoCanvas && albedoCanvas.width) || (glowCanvas && glowCanvas.width) || 128));
    const h = Math.max(1, Number((albedoCanvas && albedoCanvas.height) || (glowCanvas && glowCanvas.height) || 128));
    const structuralChange = upsertSlotMaterial("slot_base", {
      albedoCanvas: albedoCanvas || null,
      glowCanvas: glowCanvas || null,
      width: w,
      height: h
    });

    const baseEntry = state.slotMaterials.get("slot_base");
    if (baseEntry) {
      state.albedoCanvas = baseEntry.albedoCanvas;
      state.glowCanvas = baseEntry.glowCanvas;
      state.albedoTex = baseEntry.albedoTex;
      state.glowTex = baseEntry.glowTex;
    }

    ensureDefaultMaterials();
    if (state.albedoTex) state.albedoTex.needsUpdate = true;
    if (state.glowTex) state.glowTex.needsUpdate = true;

    if (structuralChange && state.initialized && state.lastProject) {
      syncScene(state.lastProject, state.lastTierVisibility, state.selectedCuboidId);
    }
  }

  function setOptions(opts) {
    if (!opts || typeof opts !== "object") return;
    const prevPivots = state.options.showPivots;
    const prevGrid = state.options.gridMode;
    const prevEmissive = state.options.showEmissive;

    Object.assign(state.options, opts);

    if (state.options.gridMode !== prevGrid) rebuildGrid();
    if (state.axesGroup) state.axesGroup.visible = !!state.options.showAxes;
    if (state.portsGroup) state.portsGroup.visible = !!state.options.showPorts;

    if (!state.options.animEnabled) {
      for (const entry of state.boneEntries) {
        entry.group.position.copy(entry.basePos);
        entry.group.rotation.copy(entry.baseRot);
      }
    }

    if (state.lastProject && (state.options.showPivots !== prevPivots || state.options.showEmissive !== prevEmissive)) {
      syncScene(state.lastProject, state.lastTierVisibility, state.selectedCuboidId);
    }
  }

  function resetCamera() {
    state.orbit.desiredTarget.set(0.5, 0.5, 0.5);
    state.orbit.desiredTheta = Math.PI * 0.25;
    state.orbit.desiredPhi = Math.PI * 0.36;
    state.orbit.desiredRadius = state.options.gridMode === "5x5" ? 7.2 : (state.options.gridMode === "3x3" ? 4.8 : 2.8);
  }

  function capturePreviewPng() {
    if (!state.renderer || !state.scene || !state.camera) return "";
    state.renderer.render(state.scene, state.camera);

    const glCanvas = state.renderer.domElement;
    const out = document.createElement("canvas");
    out.width = glCanvas.width;
    out.height = glCanvas.height;
    const ctx = out.getContext("2d");

    // Bake matching dark industrial radial gradient behind transparent WebGL buffer
    const cx = out.width * 0.5;
    const cy = out.height * 0.42;
    const grad = ctx.createRadialGradient(cx, cy, out.width * 0.04, cx, cy, Math.max(out.width, out.height) * 0.72);
    grad.addColorStop(0, "#1d2735");
    grad.addColorStop(0.58, "#101620");
    grad.addColorStop(1, "#090d14");
    ctx.fillStyle = grad;
    ctx.fillRect(0, 0, out.width, out.height);
    ctx.drawImage(glCanvas, 0, 0);
    return out.toDataURL("image/png");
  }

  function getHitFromEvent(evt) {
    if (!state.renderer || !state.camera || !state.cuboidMeshes.length) return null;
    const rect = state.renderer.domElement.getBoundingClientRect();
    state.pointerNDC.x = ((evt.clientX - rect.left) / rect.width) * 2 - 1;
    state.pointerNDC.y = -((evt.clientY - rect.top) / rect.height) * 2 + 1;
    state.raycaster.setFromCamera(state.pointerNDC, state.camera);

    const hits = state.raycaster.intersectObjects(state.cuboidMeshes, false);
    if (!hits.length) return null;
    const hit = hits[0];
    const matIdx = hit.face && typeof hit.face.materialIndex === "number"
      ? hit.face.materialIndex
      : (typeof hit.faceIndex === "number" ? Math.floor(hit.faceIndex / 2) : 0);
    const faceName = FACE_ORDER[matIdx] || "north";
    return {
      cuboidId: hit.object.userData.cuboidId,
      faceName,
      hit
    };
  }

  function ensureDropHighlight() {
    if (state.dropHighlight) return state.dropHighlight;
    const grp = new THREE.Group();
    const plane = new THREE.Mesh(
      new THREE.PlaneGeometry(1, 1),
      new THREE.MeshBasicMaterial({
        color: 0x22d3ee,
        transparent: true,
        opacity: 0.34,
        depthWrite: false,
        side: THREE.DoubleSide
      })
    );
    const border = new THREE.LineSegments(
      new THREE.EdgesGeometry(plane.geometry),
      new THREE.LineBasicMaterial({ color: 0x67e8f9 })
    );
    grp.add(plane);
    grp.add(border);
    grp.visible = false;
    grp.renderOrder = 999;
    grp.traverse((c) => { c.raycast = () => {}; });
    state.scene.add(grp);
    state.dropHighlight = grp;
    return grp;
  }

  function updateDropHighlight(hitInfo) {
    const hl = ensureDropHighlight();
    if (!hitInfo || !hitInfo.hit || !hitInfo.hit.face) {
      hl.visible = false;
      return;
    }
    const mesh = hitInfo.hit.object;
    mesh.updateWorldMatrix(true, false);
    const geomParams = mesh.geometry && mesh.geometry.parameters;
    if (!geomParams) {
      hl.visible = false;
      return;
    }

    const w = geomParams.width;
    const h = geomParams.height;
    const d = geomParams.depth;
    const face = hitInfo.faceName;

    let sx = w, sy = h;
    const localPos = new THREE.Vector3();
    const localNormal = new THREE.Vector3();
    if (face === "east")  { sx = d; sy = h; localPos.set(w * 0.5 + 0.004, 0, 0); localNormal.set(1, 0, 0); }
    if (face === "west")  { sx = d; sy = h; localPos.set(-w * 0.5 - 0.004, 0, 0); localNormal.set(-1, 0, 0); }
    if (face === "up")    { sx = w; sy = d; localPos.set(0, h * 0.5 + 0.004, 0); localNormal.set(0, 1, 0); }
    if (face === "down")  { sx = w; sy = d; localPos.set(0, -h * 0.5 - 0.004, 0); localNormal.set(0, -1, 0); }
    if (face === "south") { sx = w; sy = h; localPos.set(0, 0, d * 0.5 + 0.004); localNormal.set(0, 0, 1); }
    if (face === "north") { sx = w; sy = h; localPos.set(0, 0, -d * 0.5 - 0.004); localNormal.set(0, 0, -1); }

    const worldPos = localPos.applyMatrix4(mesh.matrixWorld);
    const worldQuat = new THREE.Quaternion();
    mesh.getWorldQuaternion(worldQuat);
    const worldNorm = localNormal.applyQuaternion(worldQuat).normalize();
    const faceQuat = new THREE.Quaternion().setFromUnitVectors(new THREE.Vector3(0, 0, 1), worldNorm);

    hl.position.copy(worldPos);
    hl.quaternion.copy(faceQuat);
    hl.scale.set(sx, sy, 1);
    hl.visible = true;
  }

  function resizeViewport() {
    if (!state.container || !state.renderer || !state.camera) return;
    const rect = state.container.getBoundingClientRect();
    const w = Math.max(1, Math.floor(rect.width));
    const h = Math.max(1, Math.floor(rect.height));
    state.camera.aspect = w / h;
    state.camera.updateProjectionMatrix();
    state.renderer.setSize(w, h);
  }

  function applyOrbitToCamera() {
    const o = state.orbit;
    const damp = 0.22;
    o.theta += (o.desiredTheta - o.theta) * damp;
    o.phi += (o.desiredPhi - o.phi) * damp;
    o.radius += (o.desiredRadius - o.radius) * damp;
    o.target.lerp(o.desiredTarget, damp);

    const sinPhi = Math.sin(o.phi);
    state.camera.position.set(
      o.target.x + o.radius * sinPhi * Math.sin(o.theta),
      o.target.y + o.radius * Math.cos(o.phi),
      o.target.z + o.radius * sinPhi * Math.cos(o.theta)
    );
    state.camera.lookAt(o.target);
  }

  function tickAnimation(now) {
    const t = (now - state.clockStart) * 0.001;
    if (state.options.animEnabled) {
      const rSpd = Number(state.options.ringSpeed) || 0;
      const cAmp = Number(state.options.crystalAmp) || 0;
      const cSpd = Number(state.options.crystalSpeed) || 0;

      for (const entry of state.boneEntries) {
        if (entry.mode === "ring" || entry.mode === "both") {
          entry.group.rotation.y = entry.baseRot.y + t * rSpd * 0.85;
        }
        if (entry.mode === "orbit") {
          entry.group.rotation.y = entry.baseRot.y + t * rSpd * 1.15;
          entry.group.rotation.x = entry.baseRot.x + Math.sin(t * rSpd * 0.7 + entry.phase) * 0.22;
        }
        if (entry.mode === "tendril") {
          entry.group.rotation.z = entry.baseRot.z + Math.sin(t * Math.max(0.2, rSpd) * 1.8 + entry.phase) * 0.14;
          entry.group.rotation.x = entry.baseRot.x + Math.cos(t * Math.max(0.2, rSpd) * 1.4 + entry.phase) * 0.09;
        }
        if (entry.mode === "crystal" || entry.mode === "both") {
          entry.group.position.y = entry.basePos.y + Math.sin(t * cSpd + entry.phase) * cAmp;
        }
      }
    }
  }

  function animate(now) {
    state.rafId = requestAnimationFrame(animate);
    tickAnimation(now);
    applyOrbitToCamera();
    state.renderer.render(state.scene, state.camera);
  }

  function bindControls(dom) {
    dom.style.touchAction = "none";
    dom.addEventListener("contextmenu", (e) => e.preventDefault());

    const activePointers = new Map();
    let prevPinchDist = null;
    let prevPinchMid = null;

    function getPinchStats() {
      const pts = Array.from(activePointers.values());
      const dx = pts[1].x - pts[0].x;
      const dy = pts[1].y - pts[0].y;
      return {
        dist: Math.hypot(dx, dy),
        midX: (pts[0].x + pts[1].x) * 0.5,
        midY: (pts[0].y + pts[1].y) * 0.5
      };
    }

    dom.addEventListener("pointerdown", (e) => {
      activePointers.set(e.pointerId, { x: e.clientX, y: e.clientY });
      if (dom.setPointerCapture) {
        try { dom.setPointerCapture(e.pointerId); } catch (_) {}
      }
      if (activePointers.size === 2) {
        const stats = getPinchStats();
        prevPinchDist = stats.dist;
        prevPinchMid = { x: stats.midX, y: stats.midY };
        state.orbit.dragging = false;
        state.orbit.mode = "pinch";
        return;
      }
      if (activePointers.size === 1) {
        state.orbit.dragging = true;
        state.orbit.downX = e.clientX;
        state.orbit.downY = e.clientY;
        state.orbit.lastX = e.clientX;
        state.orbit.lastY = e.clientY;
        state.orbit.mode = (e.button === 2 || e.button === 1 || e.shiftKey) ? "pan" : "orbit";
      }
    });

    window.addEventListener("pointermove", (e) => {
      if (activePointers.has(e.pointerId)) {
        activePointers.set(e.pointerId, { x: e.clientX, y: e.clientY });
      }
      if (activePointers.size === 2 && state.orbit.mode === "pinch") {
        const stats = getPinchStats();
        if (prevPinchDist !== null && prevPinchDist > 4 && stats.dist > 4) {
          const zoomFactor = prevPinchDist / stats.dist;
          state.orbit.desiredRadius = Math.max(0.45, Math.min(24, state.orbit.desiredRadius * zoomFactor));
        }
        if (prevPinchMid !== null) {
          const dx = stats.midX - prevPinchMid.x;
          const dy = stats.midY - prevPinchMid.y;
          const panScale = state.orbit.desiredRadius * 0.0014;
          const forward = new THREE.Vector3();
          state.camera.getWorldDirection(forward);
          const right = new THREE.Vector3().crossVectors(forward, state.camera.up).normalize();
          const up = new THREE.Vector3().crossVectors(right, forward).normalize();
          state.orbit.desiredTarget.addScaledVector(right, -dx * panScale);
          state.orbit.desiredTarget.addScaledVector(up, dy * panScale);
        }
        prevPinchDist = stats.dist;
        prevPinchMid = { x: stats.midX, y: stats.midY };
        return;
      }
      if (!state.orbit.dragging) return;
      const dx = e.clientX - state.orbit.lastX;
      const dy = e.clientY - state.orbit.lastY;
      state.orbit.lastX = e.clientX;
      state.orbit.lastY = e.clientY;

      if (state.orbit.mode === "orbit") {
        state.orbit.desiredTheta -= dx * 0.008;
        state.orbit.desiredPhi = Math.max(0.06, Math.min(Math.PI - 0.06, state.orbit.desiredPhi - dy * 0.008));
      } else {
        const panScale = state.orbit.desiredRadius * 0.0014;
        const forward = new THREE.Vector3();
        state.camera.getWorldDirection(forward);
        const right = new THREE.Vector3().crossVectors(forward, state.camera.up).normalize();
        const up = new THREE.Vector3().crossVectors(right, forward).normalize();
        state.orbit.desiredTarget.addScaledVector(right, -dx * panScale);
        state.orbit.desiredTarget.addScaledVector(up, dy * panScale);
      }
    });

    function handlePointerEnd(e) {
      const hadPointer = activePointers.delete(e.pointerId);
      if (activePointers.size < 2) {
        prevPinchDist = null;
        prevPinchMid = null;
      }
      if (state.orbit.mode === "pinch") {
        if (activePointers.size === 0) {
          state.orbit.mode = null;
          state.orbit.dragging = false;
        }
        return;
      }
      if (!state.orbit.dragging || !hadPointer) return;
      const moved = Math.hypot(e.clientX - state.orbit.downX, e.clientY - state.orbit.downY);
      const wasTap = state.orbit.mode === "orbit" && (e.button === 0 || e.pointerType === "touch");
      state.orbit.dragging = false;
      state.orbit.mode = null;

      if (wasTap && moved < 8) {
        const hitInfo = getHitFromEvent(e);
        if (hitInfo) {
          state.selectedCuboidId = hitInfo.cuboidId;
          buildSelectionWire(hitInfo.hit.object);
          if (typeof state.onSelectCuboid === "function") {
            state.onSelectCuboid(hitInfo.cuboidId);
          }
        } else {
          state.selectedCuboidId = null;
          buildSelectionWire(null);
          if (typeof state.onSelectCuboid === "function") {
            state.onSelectCuboid(null);
          }
        }
      }
    }
    window.addEventListener("pointerup", handlePointerEnd);
    window.addEventListener("pointercancel", handlePointerEnd);

    dom.addEventListener("wheel", (e) => {
      e.preventDefault();
      const factor = e.deltaY > 0 ? 1.12 : 0.89;
      state.orbit.desiredRadius = Math.max(0.45, Math.min(24, state.orbit.desiredRadius * factor));
    }, { passive: false });

    // Drag & Drop PNG onto cuboid face
    dom.addEventListener("dragover", (e) => {
      e.preventDefault();
      if (e.dataTransfer) e.dataTransfer.dropEffect = "copy";
      const hitInfo = getHitFromEvent(e);
      updateDropHighlight(hitInfo);
    });

    dom.addEventListener("dragleave", () => {
      updateDropHighlight(null);
    });

    dom.addEventListener("drop", (e) => {
      e.preventDefault();
      updateDropHighlight(null);
      const files = e.dataTransfer && e.dataTransfer.files;
      if (!files || !files.length) return;
      let file = null;
      for (let i = 0; i < files.length; i++) {
        if (files[i].type === "image/png" || /\.png$/i.test(files[i].name) || files[i].type.startsWith("image/")) {
          file = files[i];
          break;
        }
      }
      if (!file || typeof state.onDropPngOnFace !== "function") return;
      const hitInfo = getHitFromEvent(e);
      if (hitInfo) {
        state.onDropPngOnFace(file, hitInfo.cuboidId, hitInfo.faceName);
      } else {
        state.onDropPngOnFace(file, null, null);
      }
    });
  }

  function init(containerEl, onSelectCuboid, onDropPngOnFace) {
    if (!containerEl) return;
    if (typeof THREE === "undefined") {
      throw new Error("THREE is not loaded (expected offline three.min.js r147).");
    }

    if (state.rafId) {
      cancelAnimationFrame(state.rafId);
      state.rafId = null;
    }
    if (state.resizeObserver) {
      state.resizeObserver.disconnect();
      state.resizeObserver = null;
    }

    state.container = containerEl;
    state.onSelectCuboid = onSelectCuboid || null;
    state.onDropPngOnFace = onDropPngOnFace || null;

    // Dark industrial radial backdrop behind alpha WebGL canvas
    containerEl.style.background = "radial-gradient(ellipse at 50% 42%, #1d2735 0%, #101620 58%, #090d14 100%)";

    state.scene = new THREE.Scene();
    state.camera = new THREE.PerspectiveCamera(42, 1, 0.02, 120);
    state.raycaster = new THREE.Raycaster();
    state.pointerNDC = new THREE.Vector2();

    state.orbit.target = new THREE.Vector3(0.5, 0.5, 0.5);
    state.orbit.desiredTarget = new THREE.Vector3(0.5, 0.5, 0.5);

    state.renderer = new THREE.WebGLRenderer({
      antialias: true,
      alpha: true,
      preserveDrawingBuffer: true
    });
    state.renderer.setPixelRatio(Math.min(window.devicePixelRatio || 1, 2));
    if (typeof THREE.sRGBEncoding !== "undefined") {
      state.renderer.outputEncoding = THREE.sRGBEncoding;
    }
    state.renderer.domElement.style.display = "block";
    state.renderer.domElement.style.width = "100%";
    state.renderer.domElement.style.height = "100%";
    state.renderer.domElement.style.cursor = "grab";

    containerEl.innerHTML = "";
    containerEl.appendChild(state.renderer.domElement);

    // 3-point industrial lighting
    const hemi = new THREE.HemisphereLight(0xdceaff, 0x1a202c, 0.78);
    state.scene.add(hemi);

    const key = new THREE.DirectionalLight(0xffffff, 0.95);
    key.position.set(3.5, 5.5, 4.0);
    state.scene.add(key);

    const rim = new THREE.DirectionalLight(0x38bdf8, 0.42);
    rim.position.set(-3.5, 2.5, -3.5);
    state.scene.add(rim);

    const fill = new THREE.DirectionalLight(0xfde68a, 0.16);
    fill.position.set(0, -2.5, 2.5);
    state.scene.add(fill);

    // Groups
    state.gridGroup = new THREE.Group();
    state.axesGroup = new THREE.Group();
    state.modelRoot = new THREE.Group();
    state.modelRoot.position.set(0.5, 0, 0.5); // Shift Bedrock center [-8..8] -> [0..1]
    state.portsGroup = new THREE.Group();

    state.scene.add(state.gridGroup);
    state.scene.add(state.axesGroup);
    state.scene.add(state.modelRoot);
    state.scene.add(state.portsGroup);

    state.dropHighlight = null;
    ensureDefaultMaterials();
    rebuildGrid();
    rebuildAxes();
    bindControls(state.renderer.domElement);

    if (typeof ResizeObserver !== "undefined") {
      state.resizeObserver = new ResizeObserver(resizeViewport);
      state.resizeObserver.observe(containerEl);
    } else {
      window.addEventListener("resize", resizeViewport);
    }

    state.initialized = true;
    resizeViewport();
    applyOrbitToCamera();
    animate(performance.now());
  }

  window.StudioViewport = {
    init,
    syncScene,
    updateTextures,
    updateSlotTextures,
    setOptions,
    resetCamera,
    capturePreviewPng
  };
})();
