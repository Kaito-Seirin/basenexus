"""
Shared Blender 5.3.1 + GeckoLib 4.9.6 geometry builder, exact vertex transformer,
integer UV shelf-packer, real Cycles PBR+AO+Emit atlas baker, JSON exporter,
and Cycles studio contact-sheet renderer.

Rotation law (GeckoLib 4.9.6):
    M_mc = Rz(-rz) @ Ry(+ry) @ Rx(-rx)
    p_mc = pivot + M_mc @ (p_local - pivot)
    p_bl = (p_mc.x / 16.0, -p_mc.z / 16.0, p_mc.y / 16.0)
"""
import os
import json
import math
import numpy as np
import bpy
import bmesh
from mathutils import Vector, Matrix


# ---------------------------------------------------------------------------
# Exact GeckoLib 4.9.6 rotation & coordinate conversion
# ---------------------------------------------------------------------------

def rot_matrix_mc(rx_deg: float, ry_deg: float, rz_deg: float) -> Matrix:
    """Exact GeckoLib 4.9.6 rotation matrix: Rz(-rz) @ Ry(+ry) @ Rx(-rx)."""
    rx = math.radians(-rx_deg)
    ry = math.radians(+ry_deg)
    rz = math.radians(-rz_deg)
    mx = Matrix.Rotation(rx, 3, 'X')
    my = Matrix.Rotation(ry, 3, 'Y')
    mz = Matrix.Rotation(rz, 3, 'Z')
    return mz @ my @ mx


def mc_to_bl(p) -> Vector:
    """Minecraft pixel coords (X east, Y up, Z south) -> Blender meters (X east, Y north, Z up)."""
    return Vector((p[0] / 16.0, -p[2] / 16.0, p[1] / 16.0))


def cube_corners_mc(origin, size, inflate=0.0, pivot=None, rot=(0.0, 0.0, 0.0)):
    """Return 8 corner coords in MC pixel space after exact GeckoLib rotation."""
    ox, oy, oz = origin
    sx, sy, sz = size
    inf = float(inflate or 0.0)
    x0, x1 = ox - inf, ox + sx + inf
    y0, y1 = oy - inf, oy + sy + inf
    z0, z1 = oz - inf, oz + sz + inf
    # 0..7 indexing
    pts = [
        Vector((x0, y0, z0)),  # 0: -x -y -z
        Vector((x1, y0, z0)),  # 1: +x -y -z
        Vector((x1, y1, z0)),  # 2: +x +y -z
        Vector((x0, y1, z0)),  # 3: -x +y -z
        Vector((x0, y0, z1)),  # 4: -x -y +z
        Vector((x1, y0, z1)),  # 5: +x -y +z
        Vector((x1, y1, z1)),  # 6: +x +y +z
        Vector((x0, y1, z1)),  # 7: -x +y +z
    ]
    if rot and (abs(rot[0]) > 1e-6 or abs(rot[1]) > 1e-6 or abs(rot[2]) > 1e-6):
        pv = Vector(pivot if pivot is not None else (ox + sx * 0.5, oy + sy * 0.5, oz + sz * 0.5))
        m = rot_matrix_mc(rot[0], rot[1], rot[2])
        pts = [pv + m @ (p - pv) for p in pts]
    return pts


# Corner indices ordered so outward normal matches MC face name,
# and order is [top-left, top-right, bottom-right, bottom-left] when looking AT the face from outside.
FACE_CORNERS = {
    'north': (2, 3, 0, 1),  # -Z normal; looking from -Z toward +Z: left=+X, right=-X, top=+Y, bot=-Y
    'south': (7, 6, 5, 4),  # +Z normal; looking from +Z toward -Z: left=-X, right=+X, top=+Y, bot=-Y
    'east':  (6, 2, 1, 5),  # +X normal; looking from +X toward -X: left=+Z, right=-Z, top=+Y, bot=-Y
    'west':  (3, 7, 4, 0),  # -X normal; looking from -X toward +X: left=-Z, right=+Z, top=+Y, bot=-Y
    'up':    (3, 2, 6, 7),  # +Y normal; looking from +Y toward -Y: left=-X, right=+X, top=-Z, bot=+Z
    'down':  (4, 5, 1, 0),  # -Y normal; looking from -Y toward +Y: left=-X, right=+X, top=+Z, bot=-Z
}

FACE_NAMES = ('north', 'south', 'east', 'west', 'up', 'down')


def face_dims_mc(size, face_name):
    sx, sy, sz = size
    if face_name in ('north', 'south'):
        return sx, sy
    if face_name in ('east', 'west'):
        return sz, sy
    return sx, sz


# ---------------------------------------------------------------------------
# Cube builder helpers
# ---------------------------------------------------------------------------

class ModelBuilder:
    def __init__(self, identifier, tex_w=512, tex_h=512, vbounds=(4.0, 4.0, 2.0)):
        self.identifier = identifier
        self.tex_w = tex_w
        self.tex_h = tex_h
        self.vbounds = vbounds
        self.bones = []  # list of dicts: {name, parent, pivot, cubes: []}
        self._bone_map = {}

    def add_bone(self, name, parent=None, pivot=(0.0, 0.0, 0.0)):
        if name in self._bone_map:
            return self._bone_map[name]
        b = {
            'name': name,
            'parent': parent,
            'pivot': [round(float(v), 3) for v in pivot],
            'cubes': [],
        }
        self.bones.append(b)
        self._bone_map[name] = b
        return b

    def add_cube(self, bone, center, size, mat, rot=(0.0, 0.0, 0.0), pivot=None, inflate=0.0):
        """Add cube specified by center (MC px), size (MC px), rot (GeckoLib deg)."""
        if bone not in self._bone_map:
            self.add_bone(bone, parent='root' if 'root' in self._bone_map and bone != 'root' else None)
        cx, cy, cz = center
        sx = max(0.25, float(size[0]))
        sy = max(0.25, float(size[1]))
        sz = max(0.25, float(size[2]))
        origin = [cx - sx * 0.5, cy - sy * 0.5, cz - sz * 0.5]
        pv = list(pivot) if pivot is not None else [cx, cy, cz]
        c = {
            'origin': [round(v, 3) for v in origin],
            'size': [round(sx, 3), round(sy, 3), round(sz, 3)],
            'pivot': [round(float(v), 3) for v in pv],
            'rot': [round(float(v), 3) for v in rot],
            'inflate': round(float(inflate), 3),
            'mat': mat,
        }
        self._bone_map[bone]['cubes'].append(c)
        return c

    def add_box(self, bone, p0, p1, mat, rot=(0.0, 0.0, 0.0), pivot=None, inflate=0.0):
        """Add axis-aligned box spanning p0..p1 (converted to center/size)."""
        cx = (p0[0] + p1[0]) * 0.5
        cy = (p0[1] + p1[1]) * 0.5
        cz = (p0[2] + p1[2]) * 0.5
        sx = abs(p1[0] - p0[0])
        sy = abs(p1[1] - p0[1])
        sz = abs(p1[2] - p0[2])
        return self.add_cube(bone, (cx, cy, cz), (sx, sy, sz), mat, rot=rot, pivot=pivot, inflate=inflate)

    def add_segment(self, bone, p0, p1, w, d=None, mat='bone_ivory', inflate=0.0, roll=0.0):
        """
        Add an oriented rectangular strut/rib/tendril spanning from p0 to p1 in MC space.
        Computes exact GeckoLib 4.9.6 rotation (rx, ry, rz) so local +Y aligns with (p1 - p0)!
        Let's verify: M_mc = Rz(-rz) @ Ry(+ry) @ Rx(-rx).
        Applying Rx(-rx) then Ry(+ry) to (0,1,0):
          Rx(-rx)(0,1,0) = (0, cos(-rx), sin(-rx)) = (0, cos(rx), -sin(rx))
          Wait: let's solve directly for Ry(+ry) @ Rx(-rx) @ (0,1,0) = unit(p1 - p0)!
          Let a = -rx, b = +ry:
            Rx(a)(0,1,0) = (0, cos(a), sin(a))
            Ry(b)(0, cos(a), sin(a)) = (sin(b)*sin(a), cos(a), cos(b)*sin(a))
          So for unit dir (dx, dy, dz):
            dy = cos(a) => a = acos(dy) in [0, pi], sin(a) = hypot(dx, dz)
            dx = sin(b)*sin(a), dz = cos(b)*sin(a) => b = atan2(dx, dz)
            => rx = -deg(a), ry = +deg(b), rz = roll!
        """
        if d is None:
            d = w
        v0 = Vector(p0)
        v1 = Vector(p1)
        delta = v1 - v0
        length = delta.length
        if length < 0.05:
            return None
        dir_v = delta / length
        dx, dy, dz = dir_v.x, max(-1.0, min(1.0, dir_v.y)), dir_v.z
        a = math.acos(dy)
        horiz = math.hypot(dx, dz)
        if horiz < 1e-5:
            b = 0.0
        else:
            b = math.atan2(dx, dz)
        rx = -math.degrees(a)
        ry = math.degrees(b)
        rz = float(roll)
        # Double-check alignment mathematically:
        # m = rot_matrix_mc(rx, ry, rz); m @ Vector((0, 1, 0)) ~ dir_v (for rz=0)
        mid = (v0 + v1) * 0.5
        return self.add_cube(bone, (mid.x, mid.y, mid.z), (w, length, d), mat, rot=(rx, ry, rz), pivot=(mid.x, mid.y, mid.z), inflate=inflate)

    def add_chain(self, bone, pts, w_start, w_end=None, mat_fn=None, d_ratio=1.0, overlap=0.6):
        """Connect a polyline of 3D points with tapered segments."""
        if w_end is None:
            w_end = w_start
        n = len(pts) - 1
        out = []
        for i in range(n):
            t0 = i / max(1, n)
            t1 = (i + 1) / max(1, n)
            tm = (t0 + t1) * 0.5
            w = w_start + (w_end - w_start) * tm
            d = w * d_ratio
            p0 = Vector(pts[i])
            p1 = Vector(pts[i + 1])
            delta = p1 - p0
            if delta.length > 0.05:
                dir_v = delta.normalized()
                p0e = p0 - dir_v * (overlap * 0.5 if i > 0 else 0.0)
                p1e = p1 + dir_v * (overlap * 0.5 if i < n - 1 else 0.0)
            else:
                p0e, p1e = p0, p1
            mat = mat_fn(i, tm) if callable(mat_fn) else mat_fn
            c = self.add_segment(bone, p0e, p1e, w, d=d, mat=mat)
            if c:
                out.append(c)
        return out

    def add_ring(self, bone, center, radius, thickness, height, segs, mat_fn, tilt=(0.0, 0.0, 0.0), start_angle=0.0):
        """Build a faceted ring/arch around center with optional tilt (GeckoLib Euler deg applied around center)."""
        cx, cy, cz = center
        pv = Vector(center)
        m_tilt = rot_matrix_mc(tilt[0], tilt[1], tilt[2])
        pts = []
        for i in range(segs + 1):
            ang = start_angle + 2.0 * math.pi * i / segs
            local = Vector((math.cos(ang) * radius, 0.0, math.sin(ang) * radius))
            pts.append(pv + m_tilt @ local)
        out = []
        for i in range(segs):
            tm = i / segs
            mat = mat_fn(i, tm) if callable(mat_fn) else mat_fn
            seg_len = (pts[i + 1] - pts[i]).length * 1.06
            mid = (pts[i] + pts[i + 1]) * 0.5
            # Tangential cube oriented by tangent vector
            p0 = pts[i]
            p1 = pts[i + 1]
            delta = p1 - p0
            if delta.length > 0.05:
                dv = delta.normalized()
                ext = thickness * 0.14
                p0 = p0 - dv * ext
                p1 = p1 + dv * ext
            c = self.add_segment(bone, p0, p1, thickness, d=height, mat=mat)
            if c:
                out.append(c)
        return out

    def cube_count(self):
        return sum(len(b['cubes']) for b in self.bones)

    def bone_count(self):
        return len(self.bones)


# ---------------------------------------------------------------------------
# Non-overlapping integer shelf UV packer
# ---------------------------------------------------------------------------

def _try_pack(items, tex_w, tex_h, pad=1):
    """Shelf pack [(idx, w, h), ...] sorted descending by height."""
    x = pad
    y = pad
    shelf_h = 0
    placed = {}
    for idx, w, h in items:
        if w + pad * 2 > tex_w or h + pad * 2 > tex_h:
            return None
        if x + w + pad > tex_w:
            x = pad
            y += shelf_h + pad
            shelf_h = 0
        if y + h + pad > tex_h:
            return None
        placed[idx] = (x, y, w, h)
        x += w + pad
        if h > shelf_h:
            shelf_h = h
    return placed


def pack_all_faces(builder: ModelBuilder):
    """Pack every cube face strictly non-overlapping into (tex_w, tex_h) with 1px gutter."""
    face_specs = []  # (bone_idx, cube_idx, face_name, raw_w, raw_h)
    for bi, b in enumerate(builder.bones):
        for ci, c in enumerate(b['cubes']):
            for fn in FACE_NAMES:
                fw, fh = face_dims_mc(c['size'], fn)
                face_specs.append((bi, ci, fn, max(0.35, fw), max(0.35, fh)))

    if not face_specs:
        return {}, 0.0

    # Binary search highest texel scale so all faces fit cleanly
    lo, hi = 0.08, 3.5
    best = None
    for _ in range(22):
        mid = (lo + hi) * 0.5
        items = []
        for idx, (_, _, _, fw, fh) in enumerate(face_specs):
            pw = max(2, int(round(fw * mid)))
            ph = max(2, int(round(fh * mid)))
            # Cap extreme faces gently only if huge
            items.append((idx, pw, ph))
        items.sort(key=lambda t: (-t[2], -t[1]))
        placed = _try_pack(items, builder.tex_w, builder.tex_h, pad=1)
        if placed is not None:
            best = placed
            lo = mid
        else:
            hi = mid

    if best is None:
        # Fallback: minimum 2x2 per face with 1px pad? If even that fails, pad=0
        items = [(idx, max(1, int(round(fw * 0.15))), max(1, int(round(fh * 0.15)))) for idx, (_, _, _, fw, fh) in enumerate(face_specs)]
        items.sort(key=lambda t: (-t[2], -t[1]))
        best = _try_pack(items, builder.tex_w, builder.tex_h, pad=1) or _try_pack(items, builder.tex_w, builder.tex_h, pad=0)
        if best is None:
            raise RuntimeError(f"UV pack failed for {builder.identifier}: {len(face_specs)} faces in {builder.tex_w}x{builder.tex_h}")

    uv_map = {}
    used_area = 0
    for idx, (bi, ci, fn, _, _) in enumerate(face_specs):
        x, y, w, h = best[idx]
        uv_map[(bi, ci, fn)] = (x, y, w, h)
        used_area += w * h
    fill_pct = 100.0 * used_area / (builder.tex_w * builder.tex_h)
    return uv_map, fill_pct


# ---------------------------------------------------------------------------
# Cycles PBR material library (rich organic + sci-fi ruin + outpost shaders)
# ---------------------------------------------------------------------------

def _new_mat(name):
    if name in bpy.data.materials:
        bpy.data.materials.remove(bpy.data.materials[name], do_unlink=True)
    m = bpy.data.materials.new(name)
    m.use_nodes = True
    nt = m.node_tree
    nt.nodes.clear()
    out = nt.nodes.new('ShaderNodeOutputMaterial')
    out.location = (900, 0)
    bsdf = nt.nodes.new('ShaderNodeBsdfPrincipled')
    bsdf.location = (560, 0)
    nt.links.new(bsdf.outputs['BSDF'], out.inputs['Surface'])
    tc = nt.nodes.new('ShaderNodeTexCoord')
    tc.location = (-900, 0)
    return m, nt, tc, bsdf


def _ramp(nt, fac_out, stops, loc=(-100, 0)):
    cr = nt.nodes.new('ShaderNodeValToRGB')
    cr.location = loc
    elts = cr.color_ramp.elements
    while len(elts) > 2:
        elts.remove(elts[-1])
    elts[0].position = stops[0][0]
    elts[0].color = stops[0][1]
    elts[1].position = stops[-1][0]
    elts[1].color = stops[-1][1]
    for pos, col in stops[1:-1]:
        e = elts.new(pos)
        e.color = col
    nt.links.new(fac_out, cr.inputs['Fac'])
    return cr


def _noise(nt, vec, scale=6.0, detail=6.0, roughness=0.6, distortion=0.0, loc=(-550, 0)):
    n = nt.nodes.new('ShaderNodeTexNoise')
    n.location = loc
    n.inputs['Scale'].default_value = scale
    n.inputs['Detail'].default_value = detail
    n.inputs['Roughness'].default_value = roughness
    n.inputs['Distortion'].default_value = distortion
    nt.links.new(vec, n.inputs['Vector'])
    return n


def _voronoi(nt, vec, scale=8.0, feature='F1', loc=(-550, -240)):
    v = nt.nodes.new('ShaderNodeTexVoronoi')
    v.location = loc
    v.feature = feature
    v.inputs['Scale'].default_value = scale
    nt.links.new(vec, v.inputs['Vector'])
    return v


def _wave(nt, vec, scale=5.0, distortion=4.0, detail=4.0, direction='X', loc=(-550, 220)):
    w = nt.nodes.new('ShaderNodeTexWave')
    w.location = loc
    w.wave_type = 'BANDS'
    w.bands_direction = direction
    w.inputs['Scale'].default_value = scale
    w.inputs['Distortion'].default_value = distortion
    w.inputs['Detail'].default_value = detail
    nt.links.new(vec, w.inputs['Vector'])
    return w


def _mix_col(nt, a_out, b_out, fac, blend='MIX', loc=(200, 0)):
    mx = nt.nodes.new('ShaderNodeMix')
    mx.data_type = 'RGBA'
    mx.blend_type = blend
    mx.location = loc
    if isinstance(fac, (int, float)):
        mx.inputs['Factor'].default_value = fac
    else:
        nt.links.new(fac, mx.inputs['Factor'])
    if isinstance(a_out, tuple):
        mx.inputs['A'].default_value = a_out
    else:
        nt.links.new(a_out, mx.inputs['A'])
    if isinstance(b_out, tuple):
        mx.inputs['B'].default_value = b_out
    else:
        nt.links.new(b_out, mx.inputs['B'])
    return mx


def _set_emit(bsdf, col, strength):
    bsdf.inputs['Emission Color'].default_value = col
    bsdf.inputs['Emission Strength'].default_value = strength


def build_materials():
    """Create rich 3D Cycles procedural shader library (returns dict name -> bpy.types.Material)."""
    mats = {}

    def finish_organic(name, stops, noise_scale=7.0, vor_scale=11.0, rough=0.52,
                       distortion=1.6, emit_col=None, emit_strength=0.0, vein_emit_stops=None,
                       metal=0.0, wave_dir=None, wave_scale=6.0):
        m, nt, tc, bsdf = _new_mat(name)
        n = _noise(nt, tc.outputs['Object'], scale=noise_scale, detail=8.0, roughness=0.68, distortion=distortion)
        v = _voronoi(nt, tc.outputs['Object'], scale=vor_scale, feature='DISTANCE_TO_EDGE')
        if wave_dir is not None:
            w = _wave(nt, tc.outputs['Object'], scale=wave_scale, distortion=4.5, detail=5.0, direction=wave_dir)
            base_cr = _ramp(nt, w.outputs['Fac'], stops, loc=(-120, 120))
            n_cr = _ramp(nt, n.outputs['Fac'], stops, loc=(-120, -100))
            mx = _mix_col(nt, base_cr.outputs['Color'], n_cr.outputs['Color'], 0.42)
        else:
            cr = _ramp(nt, n.outputs['Fac'], stops, loc=(-120, 100))
            v_cr = _ramp(nt, v.outputs['Distance'], [
                (0.0, (stops[0][1][0] * 0.45, stops[0][1][1] * 0.38, stops[0][1][2] * 0.42, 1.0)),
                (0.22, (1.0, 1.0, 1.0, 1.0)),
            ], loc=(-120, -160))
            mx = _mix_col(nt, cr.outputs['Color'], v_cr.outputs['Color'], 0.55, blend='MULTIPLY')
        nt.links.new(mx.outputs['Result'], bsdf.inputs['Base Color'])
        bsdf.inputs['Roughness'].default_value = rough
        bsdf.inputs['Metallic'].default_value = metal
        if vein_emit_stops is not None:
            vein_cr = _ramp(nt, v.outputs['Distance'], vein_emit_stops, loc=(180, -260))
            nt.links.new(vein_cr.outputs['Color'], bsdf.inputs['Emission Color'])
            bsdf.inputs['Emission Strength'].default_value = emit_strength
        elif emit_col is not None and emit_strength > 0.0:
            _set_emit(bsdf, emit_col, emit_strength)
        mats[name] = m

    def finish_metal(name, base_dark, base_light, rust_col=None, seam_scale=5.0,
                     rough=0.38, metal=0.82, crack_glow=None, crack_strength=0.0):
        m, nt, tc, bsdf = _new_mat(name)
        n = _noise(nt, tc.outputs['Object'], scale=10.0, detail=7.0, roughness=0.58)
        v = _voronoi(nt, tc.outputs['Object'], scale=seam_scale, feature='DISTANCE_TO_EDGE')
        cr = _ramp(nt, n.outputs['Fac'], [(0.25, base_dark), (0.78, base_light)], loc=(-120, 120))
        seam = _ramp(nt, v.outputs['Distance'], [
            (0.0, (0.04, 0.05, 0.06, 1.0)),
            (0.08, (1.0, 1.0, 1.0, 1.0)),
        ], loc=(-120, -140))
        col_out = _mix_col(nt, cr.outputs['Color'], seam.outputs['Color'], 0.65, blend='MULTIPLY').outputs['Result']
        if rust_col is not None:
            rn = _noise(nt, tc.outputs['Object'], scale=4.2, detail=6.0, roughness=0.72, loc=(-550, 260))
            rcr = _ramp(nt, rn.outputs['Fac'], [(0.48, (0, 0, 0, 1)), (0.72, (1, 1, 1, 1))], loc=(-120, 320))
            col_out = _mix_col(nt, col_out, rust_col, rcr.outputs['Color'], blend='MIX', loc=(320, 120)).outputs['Result']
        nt.links.new(col_out, bsdf.inputs['Base Color'])
        bsdf.inputs['Roughness'].default_value = rough
        bsdf.inputs['Metallic'].default_value = metal
        if crack_glow is not None and crack_strength > 0.0:
            c_cr = _ramp(nt, v.outputs['Distance'], [
                (0.0, crack_glow),
                (0.055, (0.0, 0.0, 0.0, 1.0)),
            ], loc=(180, -280))
            nt.links.new(c_cr.outputs['Color'], bsdf.inputs['Emission Color'])
            bsdf.inputs['Emission Strength'].default_value = crack_strength
        mats[name] = m

    def finish_glow(name, col_lo, col_hi, strength=2.6, scale=8.0, rough=0.18, metal=0.05):
        m, nt, tc, bsdf = _new_mat(name)
        n = _noise(nt, tc.outputs['Object'], scale=scale, detail=5.0, roughness=0.55, distortion=0.8)
        cr = _ramp(nt, n.outputs['Fac'], [(0.2, col_lo), (0.8, col_hi)], loc=(-100, 80))
        nt.links.new(cr.outputs['Color'], bsdf.inputs['Base Color'])
        nt.links.new(cr.outputs['Color'], bsdf.inputs['Emission Color'])
        bsdf.inputs['Emission Strength'].default_value = strength
        bsdf.inputs['Roughness'].default_value = rough
        bsdf.inputs['Metallic'].default_value = metal
        mats[name] = m

    # --- Infected Core / Bio-Horror Palette (rich, saturated, non-pastel!) ---
    finish_metal('titanium_cracked',
                 (0.22, 0.27, 0.32, 1.0), (0.46, 0.52, 0.58, 1.0),
                 rust_col=(0.28, 0.11, 0.08, 1.0), seam_scale=4.5, rough=0.40, metal=0.80)
    finish_metal('titanium_corroded',
                 (0.14, 0.16, 0.18, 1.0), (0.31, 0.28, 0.27, 1.0),
                 rust_col=(0.34, 0.12, 0.06, 1.0), seam_scale=5.5, rough=0.55, metal=0.65)
    finish_metal('dark_steel_ruin',
                 (0.10, 0.12, 0.15, 1.0), (0.24, 0.27, 0.31, 1.0),
                 rust_col=(0.24, 0.09, 0.06, 1.0), seam_scale=6.0, rough=0.52, metal=0.72)
    finish_metal('copper_oxidized',
                 (0.24, 0.14, 0.08, 1.0), (0.58, 0.32, 0.14, 1.0),
                 rust_col=(0.14, 0.30, 0.24, 1.0), seam_scale=6.0, rough=0.46, metal=0.78)
    finish_metal('port_brass_ruin',
                 (0.32, 0.21, 0.09, 1.0), (0.64, 0.46, 0.18, 1.0),
                 rust_col=(0.24, 0.10, 0.06, 1.0), seam_scale=8.0, rough=0.38, metal=0.84)

    finish_organic('mycelium_dark', [
        (0.15, (0.04, 0.02, 0.04, 1.0)),
        (0.55, (0.11, 0.04, 0.08, 1.0)),
        (0.88, (0.20, 0.07, 0.12, 1.0)),
    ], noise_scale=7.5, vor_scale=12.0, rough=0.58, distortion=2.0)

    finish_organic('mycelium_vein', [
        (0.12, (0.12, 0.015, 0.035, 1.0)),
        (0.55, (0.34, 0.035, 0.08, 1.0)),
        (0.86, (0.62, 0.06, 0.12, 1.0)),
    ], noise_scale=8.0, vor_scale=10.0, rough=0.34, distortion=2.4,
       emit_col=(0.55, 0.03, 0.07, 1.0), emit_strength=0.95)

    finish_organic('flesh_raw', [
        (0.15, (0.14, 0.02, 0.028, 1.0)),
        (0.52, (0.36, 0.045, 0.055, 1.0)),
        (0.84, (0.54, 0.095, 0.095, 1.0)),
    ], noise_scale=6.5, vor_scale=9.5, rough=0.32, distortion=1.9)

    finish_organic('flesh_deep', [
        (0.15, (0.08, 0.012, 0.022, 1.0)),
        (0.52, (0.22, 0.028, 0.045, 1.0)),
        (0.86, (0.38, 0.055, 0.075, 1.0)),
    ], noise_scale=5.8, vor_scale=8.5, rough=0.38, distortion=2.1)

    finish_organic('flesh_pale', [
        (0.18, (0.28, 0.07, 0.075, 1.0)),
        (0.55, (0.50, 0.16, 0.13, 1.0)),
        (0.86, (0.66, 0.28, 0.20, 1.0)),
    ], noise_scale=7.5, vor_scale=11.0, rough=0.36, distortion=1.4)

    finish_organic('flesh_membrane', [
        (0.15, (0.24, 0.025, 0.04, 1.0)),
        (0.55, (0.48, 0.06, 0.075, 1.0)),
        (0.90, (0.68, 0.14, 0.11, 1.0)),
    ], noise_scale=9.0, vor_scale=12.0, rough=0.28, distortion=2.4)

    finish_organic('tendon_rope', [
        (0.18, (0.14, 0.03, 0.035, 1.0)),
        (0.55, (0.34, 0.075, 0.075, 1.0)),
        (0.88, (0.54, 0.19, 0.15, 1.0)),
    ], noise_scale=10.0, vor_scale=14.0, rough=0.44, distortion=2.5, wave_dir='Y', wave_scale=9.0)

    finish_organic('bone_ivory', [
        (0.14, (0.30, 0.23, 0.16, 1.0)),
        (0.48, (0.62, 0.53, 0.39, 1.0)),
        (0.85, (0.84, 0.76, 0.59, 1.0)),
    ], noise_scale=7.0, vor_scale=14.0, rough=0.48, distortion=1.0, wave_dir='Y', wave_scale=6.5)

    finish_organic('bone_charred', [
        (0.16, (0.10, 0.07, 0.06, 1.0)),
        (0.55, (0.28, 0.20, 0.15, 1.0)),
        (0.88, (0.48, 0.38, 0.28, 1.0)),
    ], noise_scale=8.0, vor_scale=12.0, rough=0.58, distortion=1.3, wave_dir='Y', wave_scale=6.0)

    finish_organic('chitin_dark', [
        (0.15, (0.045, 0.028, 0.05, 1.0)),
        (0.55, (0.16, 0.07, 0.11, 1.0)),
        (0.88, (0.30, 0.12, 0.16, 1.0)),
    ], noise_scale=8.5, vor_scale=10.0, rough=0.28, distortion=0.9, metal=0.20, wave_dir='Z', wave_scale=10.0)

    finish_organic('chitin_ridge', [
        (0.18, (0.12, 0.04, 0.065, 1.0)),
        (0.58, (0.29, 0.095, 0.13, 1.0)),
        (0.90, (0.50, 0.19, 0.17, 1.0)),
    ], noise_scale=7.5, vor_scale=12.0, rough=0.30, distortion=1.2, metal=0.14, wave_dir='Y', wave_scale=8.0)

    finish_organic('brain_lobe', [
        (0.15, (0.24, 0.05, 0.095, 1.0)),
        (0.45, (0.54, 0.14, 0.19, 1.0)),
        (0.78, (0.76, 0.28, 0.28, 1.0)),
    ], noise_scale=9.5, vor_scale=12.0, rough=0.28, distortion=3.2,
       vein_emit_stops=[(0.0, (0.85, 0.08, 0.26, 1.0)), (0.06, (0.0, 0.0, 0.0, 1.0))], emit_strength=1.15)

    finish_organic('brain_sulcus', [
        (0.18, (0.12, 0.02, 0.05, 1.0)),
        (0.58, (0.34, 0.045, 0.11, 1.0)),
        (0.88, (0.58, 0.09, 0.18, 1.0)),
    ], noise_scale=10.0, vor_scale=9.0, rough=0.30, distortion=2.8)

    finish_glow('spore_sac_amber', (0.64, 0.16, 0.02, 1.0), (0.98, 0.44, 0.05, 1.0), strength=1.25, scale=7.0, rough=0.25)
    finish_glow('spore_sac_crimson', (0.42, 0.02, 0.035, 1.0), (0.92, 0.09, 0.08, 1.0), strength=1.25, scale=6.5, rough=0.24)
    finish_glow('tumor_amber', (0.58, 0.14, 0.02, 1.0), (0.98, 0.50, 0.07, 1.0), strength=1.35, scale=8.5, rough=0.22)
    finish_glow('heart_crimson', (0.36, 0.012, 0.03, 1.0), (0.92, 0.06, 0.11, 1.0), strength=1.45, scale=6.0, rough=0.20)
    finish_glow('heart_glow', (0.78, 0.04, 0.08, 1.0), (1.0, 0.22, 0.12, 1.0), strength=1.85, scale=8.0, rough=0.14)
    finish_glow('nerve_glow_magenta', (0.48, 0.03, 0.42, 1.0), (0.92, 0.10, 0.62, 1.0), strength=1.6, scale=7.5, rough=0.18)
    finish_glow('nerve_glow_crimson', (0.58, 0.02, 0.07, 1.0), (0.98, 0.11, 0.18, 1.0), strength=1.55, scale=7.5, rough=0.18)
    finish_glow('crystal_infected', (0.28, 0.02, 0.06, 1.0), (0.78, 0.06, 0.16, 1.0), strength=1.35, scale=9.0, rough=0.12, metal=0.15)
    finish_glow('crystal_infected_glow', (0.70, 0.04, 0.12, 1.0), (1.0, 0.18, 0.14, 1.0), strength=1.95, scale=10.0, rough=0.10, metal=0.1)
    finish_glow('resonator_glow', (0.64, 0.04, 0.30, 1.0), (1.0, 0.24, 0.14, 1.0), strength=1.8, scale=9.0, rough=0.12)
    finish_glow('port_glow_red', (0.72, 0.03, 0.04, 1.0), (1.0, 0.20, 0.06, 1.0), strength=1.7, scale=8.0, rough=0.18)

    # --- Outpost Intact Palette (Crisp Titanium / Warm Brass / Deep Cyan / Amber) ---
    finish_metal('outpost_steel',
                 (0.24, 0.30, 0.37, 1.0), (0.50, 0.58, 0.66, 1.0),
                 rust_col=(0.30, 0.24, 0.16, 1.0), seam_scale=5.0, rough=0.34, metal=0.80)
    finish_metal('outpost_steel_dark',
                 (0.12, 0.16, 0.21, 1.0), (0.28, 0.34, 0.41, 1.0),
                 seam_scale=6.0, rough=0.40, metal=0.78)
    finish_metal('outpost_armor_light',
                 (0.38, 0.45, 0.52, 1.0), (0.68, 0.74, 0.80, 1.0),
                 rust_col=(0.34, 0.28, 0.19, 1.0), seam_scale=4.2, rough=0.32, metal=0.82)
    finish_metal('outpost_brass',
                 (0.46, 0.32, 0.11, 1.0), (0.86, 0.64, 0.26, 1.0),
                 rust_col=(0.20, 0.32, 0.24, 1.0), seam_scale=7.0, rough=0.30, metal=0.86)
    finish_metal('outpost_copper',
                 (0.42, 0.20, 0.09, 1.0), (0.78, 0.42, 0.19, 1.0),
                 seam_scale=7.5, rough=0.34, metal=0.84)
    finish_organic('outpost_hazard', [
        (0.0, (0.10, 0.11, 0.13, 1.0)),
        (0.46, (0.10, 0.11, 0.13, 1.0)),
        (0.50, (0.88, 0.60, 0.10, 1.0)),
        (1.0, (0.94, 0.68, 0.12, 1.0)),
    ], noise_scale=12.0, vor_scale=20.0, rough=0.48, distortion=0.04, wave_dir='DIAGONAL', wave_scale=8.0)

    finish_glow('outpost_cyan_glow', (0.04, 0.52, 0.78, 1.0), (0.16, 0.88, 0.98, 1.0), strength=1.55, scale=8.0, rough=0.14)
    finish_glow('outpost_amber_glow', (0.76, 0.38, 0.04, 1.0), (1.0, 0.68, 0.12, 1.0), strength=1.45, scale=8.0, rough=0.16)
    finish_glow('outpost_crystal_core', (0.06, 0.64, 0.90, 1.0), (0.36, 0.94, 1.0, 1.0), strength=1.9, scale=9.0, rough=0.08, metal=0.12)
    finish_glow('outpost_crystal_outer', (0.03, 0.36, 0.62, 1.0), (0.14, 0.76, 0.96, 1.0), strength=1.35, scale=7.0, rough=0.10, metal=0.2)
    finish_glow('outpost_screen', (0.04, 0.30, 0.44, 1.0), (0.14, 0.74, 0.86, 1.0), strength=1.25, scale=14.0, rough=0.15)

    # --- Outpost Corrupted Palette (Scorched Basalt / Deep Purple / Crimson Bio-Ruin) ---
    finish_metal('corrupt_steel',
                 (0.11, 0.09, 0.14, 1.0), (0.28, 0.22, 0.30, 1.0),
                 rust_col=(0.28, 0.08, 0.12, 1.0), seam_scale=5.0, rough=0.52, metal=0.68)
    finish_metal('corrupt_stone',
                 (0.14, 0.12, 0.16, 1.0), (0.30, 0.25, 0.33, 1.0),
                 rust_col=(0.24, 0.06, 0.14, 1.0), seam_scale=4.5, rough=0.68, metal=0.15)
    finish_metal('corrupt_brass',
                 (0.28, 0.16, 0.09, 1.0), (0.56, 0.34, 0.16, 1.0),
                 rust_col=(0.26, 0.07, 0.12, 1.0), seam_scale=7.0, rough=0.46, metal=0.76)
    finish_glow('corrupt_purple_glow', (0.34, 0.03, 0.62, 1.0), (0.76, 0.14, 0.96, 1.0), strength=1.6, scale=8.0, rough=0.14)
    finish_glow('corrupt_crimson_glow', (0.52, 0.02, 0.08, 1.0), (0.95, 0.10, 0.20, 1.0), strength=1.6, scale=8.0, rough=0.14)
    finish_glow('corrupt_crystal_core', (0.48, 0.03, 0.40, 1.0), (0.96, 0.14, 0.36, 1.0), strength=1.9, scale=9.0, rough=0.08, metal=0.15)
    finish_glow('corrupt_amber_fault', (0.66, 0.16, 0.03, 1.0), (0.98, 0.40, 0.08, 1.0), strength=1.4, scale=10.0, rough=0.20)

    # --- Teleporter Pad Palette ---
    finish_metal('tp_deck_dark',
                 (0.18, 0.22, 0.27, 1.0), (0.36, 0.42, 0.49, 1.0),
                 seam_scale=5.5, rough=0.34, metal=0.80)
    finish_metal('tp_deck_trim',
                 (0.36, 0.43, 0.50, 1.0), (0.64, 0.71, 0.78, 1.0),
                 seam_scale=6.5, rough=0.28, metal=0.84)
    finish_glow('tp_ring_cyan', (0.04, 0.54, 0.84, 1.0), (0.20, 0.90, 1.0, 1.0), strength=1.65, scale=9.0, rough=0.10)
    finish_glow('tp_ring_core', (0.08, 0.72, 0.92, 1.0), (0.46, 0.96, 1.0, 1.0), strength=1.9, scale=12.0, rough=0.08)
    finish_glow('tp_amber_led', (0.80, 0.42, 0.04, 1.0), (1.0, 0.72, 0.16, 1.0), strength=1.55, scale=10.0, rough=0.15)

    return mats


# ---------------------------------------------------------------------------
# Blender mesh creation + Cycles CUDA atlas baking
# ---------------------------------------------------------------------------

def _reset_scene():
    bpy.ops.wm.read_factory_settings(use_empty=True)
    scene = bpy.context.scene
    scene.render.engine = 'CYCLES'
    # Try CUDA GPU first, fallback to CPU
    try:
        prefs = bpy.context.preferences.addons['cycles'].preferences
        prefs.compute_device_type = 'CUDA'
        prefs.get_devices()
        gpu_found = False
        for d in prefs.devices:
            if d.type == 'CUDA':
                d.use = True
                gpu_found = True
            else:
                d.use = False
        if gpu_found:
            scene.cycles.device = 'GPU'
        else:
            scene.cycles.device = 'CPU'
    except Exception:
        scene.cycles.device = 'CPU'
    return scene


def _build_uv_mesh(builder: ModelBuilder, uv_map, mat_dict, name="baked_model"):
    """Create a single joined Blender mesh with exact GeckoLib 4.9.6 vertex positions & packed UVs."""
    mesh = bpy.data.meshes.new(name + "_mesh")
    bm = bmesh.new()
    uv_layer = bm.loops.layers.uv.new("UVMap")

    used_mats = []
    mat_to_slot = {}
    tw, th = float(builder.tex_w), float(builder.tex_h)

    for bi, b in enumerate(builder.bones):
        for ci, c in enumerate(b['cubes']):
            mname = c['mat']
            if mname not in mat_to_slot:
                mat_to_slot[mname] = len(used_mats)
                used_mats.append(mat_dict[mname])
            mslot = mat_to_slot[mname]

            corners_mc = cube_corners_mc(
                c['origin'], c['size'],
                inflate=c.get('inflate', 0.0),
                pivot=c.get('pivot'),
                rot=c.get('rot', (0.0, 0.0, 0.0))
            )
            verts = [bm.verts.new(mc_to_bl(p)) for p in corners_mc]

            for fn in FACE_NAMES:
                i0, i1, i2, i3 = FACE_CORNERS[fn]
                try:
                    face = bm.faces.new((verts[i0], verts[i1], verts[i2], verts[i3]))
                except ValueError:
                    continue
                face.material_index = mslot
                u, v, uw, vh = uv_map[(bi, ci, fn)]
                # Exact top-left pixel space -> Blender bottom-left UV space
                u0 = u / tw
                u1 = (u + uw) / tw
                v_top = 1.0 - v / th
                v_bot = 1.0 - (v + vh) / th
                uvs = ((u0, v_top), (u1, v_top), (u1, v_bot), (u0, v_bot))
                for loop, uv in zip(face.loops, uvs):
                    loop[uv_layer].uv = uv

    bmesh.ops.recalc_face_normals(bm, faces=bm.faces)
    bm.to_mesh(mesh)
    bm.free()

    for m in used_mats:
        mesh.materials.append(m)

    obj = bpy.data.objects.new(name, mesh)
    bpy.context.collection.objects.link(obj)
    return obj


def _dilate_rgba(arr, mask, iters=2):
    """Bleed valid baked pixels into gutter background to prevent mipmap seams."""
    out = arr.copy()
    valid = mask.copy()
    h, w, _ = out.shape
    for _ in range(iters):
        new_valid = valid.copy()
        acc = np.zeros((h, w, 4), dtype=np.float32)
        cnt = np.zeros((h, w), dtype=np.float32)
        for dy, dx in ((-1, 0), (1, 0), (0, -1), (0, 1)):
            sv = np.roll(np.roll(valid, dy, axis=0), dx, axis=1)
            sa = np.roll(np.roll(out, dy, axis=0), dx, axis=1)
            # Zero wrapped border
            if dy == -1: sv[-1, :] = False
            elif dy == 1: sv[0, :] = False
            if dx == -1: sv[:, -1] = False
            elif dx == 1: sv[:, 0] = False
            acc += sa * sv[:, :, None]
            cnt += sv
        fill = (~valid) & (cnt > 0)
        out[fill] = acc[fill] / cnt[fill, None]
        new_valid[fill] = True
        valid = new_valid
    return out


def _save_np_png(arr_topdown_rgba, path):
    """Save (H, W, 4) float32 [0..1] top-down array to PNG via Blender image writer."""
    h, w, _ = arr_topdown_rgba.shape
    os.makedirs(os.path.dirname(path), exist_ok=True)
    img = bpy.data.images.new("_tmp_save", width=w, height=h, alpha=True, float_buffer=False)
    # Blender stores rows bottom-to-top
    flipped = np.flipud(np.clip(arr_topdown_rgba, 0.0, 1.0)).astype(np.float32)
    img.pixels.foreach_set(flipped.ravel())
    img.filepath_raw = path
    img.file_format = 'PNG'
    img.save()
    bpy.data.images.remove(img)


def _linear_to_srgb(x):
    x = np.clip(x, 0.0, 1.0)
    return np.where(x <= 0.0031308, x * 12.92, 1.055 * np.power(x, 1.0 / 2.4) - 0.055)


def bake_and_export(builder: ModelBuilder, geo_path, tex_path, glow_path, samples_ao=16):
    """Build exact mesh, pack UVs, Cycles-bake Diffuse+AO+Emit atlas, save PNGs + GeckoLib .geo.json."""
    uv_map, fill_pct = pack_all_faces(builder)
    scene = _reset_scene()
    mats = build_materials()
    obj = _build_uv_mesh(builder, uv_map, mats, name=builder.identifier.split('.')[-1])

    tw, th = builder.tex_w, builder.tex_h

    # Ensure every material has an active unlinked Image Texture node selected for baking
    def attach_target(img_name, color_space='Non-Color'):
        if img_name in bpy.data.images:
            bpy.data.images.remove(bpy.data.images[img_name])
        img = bpy.data.images.new(img_name, width=tw, height=th, alpha=True, float_buffer=True)
        img.colorspace_settings.name = color_space
        # Clear to transparent black
        img.pixels.foreach_set(np.zeros(tw * th * 4, dtype=np.float32))
        for m in obj.data.materials:
            nt = m.node_tree
            node = nt.nodes.get('_bake_target')
            if node is None:
                node = nt.nodes.new('ShaderNodeTexImage')
                node.name = '_bake_target'
                node.location = (600, -340)
            node.image = img
            for n in nt.nodes:
                n.select = False
            node.select = True
            nt.nodes.active = node
        return img

    bpy.ops.object.select_all(action='DESELECT')
    obj.select_set(True)
    bpy.context.view_layer.objects.active = obj

    scene.render.bake.margin = 0
    scene.render.bake.margin_type = 'EXTEND'
    scene.render.bake.use_clear = True
    scene.cycles.use_denoising = False

    # 1. Bake DIFFUSE color only
    scene.cycles.samples = 4
    scene.render.bake.use_pass_direct = False
    scene.render.bake.use_pass_indirect = False
    scene.render.bake.use_pass_color = True
    img_diff = attach_target('_bake_diff', 'Linear Rec.709')
    bpy.ops.object.bake(type='DIFFUSE')
    diff = np.empty(tw * th * 4, dtype=np.float32)
    img_diff.pixels.foreach_get(diff)
    diff = np.flipud(diff.reshape(th, tw, 4))

    # 2. Bake AO (local crevice shading)
    scene.cycles.samples = samples_ao
    world = bpy.data.worlds.new('_ao_world')
    scene.world = world
    world.light_settings.distance = 0.65
    img_ao = attach_target('_bake_ao', 'Linear Rec.709')
    bpy.ops.object.bake(type='AO')
    ao = np.empty(tw * th * 4, dtype=np.float32)
    img_ao.pixels.foreach_get(ao)
    ao = np.flipud(ao.reshape(th, tw, 4))

    # 3. Bake EMIT (glowmask)
    scene.cycles.samples = 2
    img_emit = attach_target('_bake_emit', 'Linear Rec.709')
    bpy.ops.object.bake(type='EMIT')
    emit = np.empty(tw * th * 4, dtype=np.float32)
    img_emit.pixels.foreach_get(emit)
    emit = np.flipud(emit.reshape(th, tw, 4))

    # Valid face mask (from baked diffuse alpha)
    valid = diff[:, :, 3] > 0.1

    # Combine Diffuse * AO + subtle Emissive lift for crisp readability in Minecraft
    ao_factor = np.clip(0.56 + 0.44 * ao[:, :, 0], 0.48, 1.0)
    rgb_lin = diff[:, :, :3] * ao_factor[:, :, None] + emit[:, :, :3] * 0.16
    rgb_srgb = _linear_to_srgb(rgb_lin)

    albedo = np.zeros((th, tw, 4), dtype=np.float32)
    albedo[:, :, :3] = rgb_srgb
    albedo[:, :, 3] = np.where(valid, 1.0, 0.0)
    # Dilate valid texels 2px into gutters and fill remaining background dark neutral slate
    albedo = _dilate_rgba(albedo, valid, iters=2)
    bg_mask = albedo[:, :, 3] < 0.5
    albedo[bg_mask, :3] = np.array([0.08, 0.07, 0.08], dtype=np.float32)
    albedo[:, :, 3] = 1.0
    _save_np_png(albedo, tex_path)

    # Glowmask: preserve crisp bright emissive color, transparent alpha where non-emissive
    emit_lin = np.clip(emit[:, :, :3], 0.0, 1.0)
    lum = 0.2126 * emit_lin[:, :, 0] + 0.7152 * emit_lin[:, :, 1] + 0.0722 * emit_lin[:, :, 2]
    glow_valid = valid & (lum > 0.14)
    glow = np.zeros((th, tw, 4), dtype=np.float32)
    glow_srgb = _linear_to_srgb(np.clip(emit_lin, 0.0, 1.0))
    glow[:, :, :3] = np.where(glow_valid[:, :, None], glow_srgb, 0.0)
    glow[:, :, 3] = np.where(glow_valid, 1.0, 0.0)
    glow = _dilate_rgba(glow, glow_valid, iters=1)
    # Keep alpha binary-clean for non-bleeding glowmask
    glow[:, :, 3] = np.where(glow[:, :, 3] > 0.2, 1.0, 0.0)
    glow_pct = float((glow[:, :, 3] > 0.5).mean() * 100.0)
    _save_np_png(glow, glow_path)

    # Export exact GeckoLib 1.12.0 .geo.json
    bones_json = []
    for bi, b in enumerate(builder.bones):
        bj = {
            'name': b['name'],
            'pivot': b['pivot'],
        }
        if b['parent'] is not None:
            bj['parent'] = b['parent']
        if b['cubes']:
            c_list = []
            for ci, c in enumerate(b['cubes']):
                uv_obj = {}
                for fn in FACE_NAMES:
                    x, y, w, h = uv_map[(bi, ci, fn)]
                    uv_obj[fn] = {'uv': [int(x), int(y)], 'uv_size': [int(w), int(h)]}
                cj = {
                    'origin': c['origin'],
                    'size': c['size'],
                    'uv': uv_obj,
                }
                if c.get('inflate', 0.0) != 0.0:
                    cj['inflate'] = c['inflate']
                rot = c.get('rot', [0.0, 0.0, 0.0])
                if abs(rot[0]) > 1e-4 or abs(rot[1]) > 1e-4 or abs(rot[2]) > 1e-4:
                    cj['pivot'] = c['pivot']
                    cj['rotation'] = rot
                c_list.append(cj)
            bj['cubes'] = c_list
        bones_json.append(bj)

    geo = {
        'format_version': '1.12.0',
        'minecraft:geometry': [
            {
                'description': {
                    'identifier': builder.identifier,
                    'texture_width': tw,
                    'texture_height': th,
                    'visible_bounds_width': builder.vbounds[0],
                    'visible_bounds_height': builder.vbounds[1],
                    'visible_bounds_offset': [0.0, builder.vbounds[2], 0.0],
                },
                'bones': bones_json,
            }
        ],
    }
    os.makedirs(os.path.dirname(geo_path), exist_ok=True)
    with open(geo_path, 'w', encoding='utf-8') as f:
        json.dump(geo, f, indent=2)

    print(f"[BAKED] {builder.identifier}: cubes={builder.cube_count()} bones={builder.bone_count()} "
          f"atlas={tw}x{th} uv_fill={fill_pct:.1f}% glow={glow_pct:.1f}% dev={scene.cycles.device}")
    return {
        'id': builder.identifier,
        'cubes': builder.cube_count(),
        'bones': builder.bone_count(),
        'atlas': f'{tw}x{th}',
        'uv_fill': round(fill_pct, 1),
        'glow_pct': round(glow_pct, 1),
    }


# ---------------------------------------------------------------------------
# Cycles beauty render of exported .geo.json + baked PNG/glowmask
# ---------------------------------------------------------------------------

def render_geo_panel(geo_path, tex_path, glow_path, out_png, cam_pos, target,
                     res=(720, 620), samples=32, footprint_blocks=3, accent_bg=(0.032, 0.038, 0.048),
                     rim_col=(0.95, 0.32, 0.25), key_col=(0.92, 0.96, 1.0), lens=42.0):
    """Render an exported GeckoLib .geo.json using its REAL baked PNG + glowmask in Cycles."""
    scene = _reset_scene()
    scene.cycles.samples = samples
    scene.cycles.use_denoising = True
    try:
        scene.cycles.denoiser = 'OPENIMAGEDENOISE'
    except Exception:
        pass
    scene.render.resolution_x = res[0]
    scene.render.resolution_y = res[1]
    scene.render.resolution_percentage = 100
    scene.render.image_settings.file_format = 'PNG'
    scene.render.filepath = out_png
    scene.view_settings.view_transform = 'AgX'
    try:
        scene.view_settings.look = 'AgX - Punchy'
    except Exception:
        pass
    scene.view_settings.exposure = 0.25

    # World ambient
    w = bpy.data.worlds.new('studio_world')
    scene.world = w
    w.use_nodes = True
    bg = w.node_tree.nodes.get('Background')
    bg.inputs['Color'].default_value = (*accent_bg, 1.0)
    bg.inputs['Strength'].default_value = 0.85

    # Load baked textures
    img_tex = bpy.data.images.load(tex_path)
    img_glow = bpy.data.images.load(glow_path)

    mat = bpy.data.materials.new('baked_preview_mat')
    mat.use_nodes = True
    nt = mat.node_tree
    nt.nodes.clear()
    out_n = nt.nodes.new('ShaderNodeOutputMaterial')
    bsdf = nt.nodes.new('ShaderNodeBsdfPrincipled')
    bsdf.inputs['Roughness'].default_value = 0.45
    bsdf.inputs['Metallic'].default_value = 0.18
    nt.links.new(bsdf.outputs['BSDF'], out_n.inputs['Surface'])

    t_node = nt.nodes.new('ShaderNodeTexImage')
    t_node.image = img_tex
    t_node.interpolation = 'Closest'
    nt.links.new(t_node.outputs['Color'], bsdf.inputs['Base Color'])

    g_node = nt.nodes.new('ShaderNodeTexImage')
    g_node.image = img_glow
    g_node.interpolation = 'Closest'
    nt.links.new(g_node.outputs['Color'], bsdf.inputs['Emission Color'])
    # Multiply emission strength by glowmask alpha (rich saturated glow without white blowout)
    em_mul = nt.nodes.new('ShaderNodeMath')
    em_mul.operation = 'MULTIPLY'
    em_mul.inputs[1].default_value = 1.45
    nt.links.new(g_node.outputs['Alpha'], em_mul.inputs[0])
    nt.links.new(em_mul.outputs['Value'], bsdf.inputs['Emission Strength'])

    # Build mesh from actual .geo.json file!
    d = json.load(open(geo_path, encoding='utf-8'))
    geom = d['minecraft:geometry'][0]
    tw = float(geom['description']['texture_width'])
    th = float(geom['description']['texture_height'])

    mesh = bpy.data.meshes.new('geo_preview')
    bm = bmesh.new()
    uv_layer = bm.loops.layers.uv.new('UVMap')
    for bone in geom['bones']:
        for c in bone.get('cubes', []):
            corners_mc = cube_corners_mc(
                c['origin'], c['size'],
                inflate=c.get('inflate', 0.0),
                pivot=c.get('pivot'),
                rot=c.get('rotation', (0.0, 0.0, 0.0))
            )
            verts = [bm.verts.new(mc_to_bl(p)) for p in corners_mc]
            uv_dict = c['uv']
            for fn in FACE_NAMES:
                if fn not in uv_dict:
                    continue
                i0, i1, i2, i3 = FACE_CORNERS[fn]
                try:
                    face = bm.faces.new((verts[i0], verts[i1], verts[i2], verts[i3]))
                except ValueError:
                    continue
                u, v = uv_dict[fn]['uv']
                uw, vh = uv_dict[fn]['uv_size']
                u0, u1 = u / tw, (u + uw) / tw
                v_top, v_bot = 1.0 - v / th, 1.0 - (v + vh) / th
                for loop, uv in zip(face.loops, ((u0, v_top), (u1, v_top), (u1, v_bot), (u0, v_bot))):
                    loop[uv_layer].uv = uv
    bmesh.ops.recalc_face_normals(bm, faces=bm.faces)
    bm.to_mesh(mesh)
    bm.free()
    mesh.materials.append(mat)
    obj = bpy.data.objects.new('model', mesh)
    bpy.context.collection.objects.link(obj)

    # Ground plate with faint block-grid footprint indicator
    bpy.ops.mesh.primitive_plane_add(size=24.0, location=(0.0, 0.0, -0.005))
    gnd = bpy.context.active_object
    gm = bpy.data.materials.new('ground_mat')
    gm.use_nodes = True
    gnt = gm.node_tree
    gnt.nodes.clear()
    gout = gnt.nodes.new('ShaderNodeOutputMaterial')
    gbsdf = gnt.nodes.new('ShaderNodeBsdfPrincipled')
    gbsdf.inputs['Roughness'].default_value = 0.72
    gbsdf.inputs['Specular IOR Level'].default_value = 0.25
    gnt.links.new(gbsdf.outputs['BSDF'], gout.inputs['Surface'])
    gtc = gnt.nodes.new('ShaderNodeTexCoord')
    gbrk = gnt.nodes.new('ShaderNodeTexBrick')
    gbrk.offset = 0.0
    gbrk.inputs['Scale'].default_value = 1.0
    gbrk.inputs['Mortar Size'].default_value = 0.025
    gbrk.inputs['Mortar Smooth'].default_value = 0.1
    gbrk.inputs['Brick Width'].default_value = 1.0
    gbrk.inputs['Row Height'].default_value = 1.0
    gbrk.inputs['Color1'].default_value = (0.048, 0.056, 0.068, 1.0)
    gbrk.inputs['Color2'].default_value = (0.054, 0.062, 0.075, 1.0)
    gbrk.inputs['Mortar'].default_value = (0.14, 0.17, 0.21, 1.0)
    gnt.links.new(gtc.outputs['Object'], gbrk.inputs['Vector'])
    gnt.links.new(gbrk.outputs['Color'], gbsdf.inputs['Base Color'])
    gnd.data.materials.append(gm)

    # Footprint border frame (thin glowing square showing exact 1x1 / 3x3 / 5x5 boundary)
    if footprint_blocks > 0:
        half = footprint_blocks * 0.5
        fm = bpy.data.materials.new('fp_mat')
        fm.use_nodes = True
        fb = fm.node_tree.nodes['Principled BSDF']
        fb.inputs['Base Color'].default_value = (*rim_col, 1.0)
        fb.inputs['Emission Color'].default_value = (*rim_col, 1.0)
        fb.inputs['Emission Strength'].default_value = 1.6
        for cx, cy, sx, sy in (
            (0.0, half, footprint_blocks, 0.04),
            (0.0, -half, footprint_blocks, 0.04),
            (half, 0.0, 0.04, footprint_blocks),
            (-half, 0.0, 0.04, footprint_blocks),
        ):
            bpy.ops.mesh.primitive_cube_add(size=1.0, location=(cx, cy, 0.015))
            bar = bpy.context.active_object
            bar.scale = (sx, sy, 0.015)
            bar.data.materials.append(fm)

    # 3-point studio lighting
    def add_area(name, loc, aim, energy, size, color):
        ldata = bpy.data.lights.new(name, type='AREA')
        ldata.energy = energy
        ldata.size = size
        ldata.color = color
        lobj = bpy.data.objects.new(name, ldata)
        bpy.context.collection.objects.link(lobj)
        lobj.location = loc
        direction = Vector(aim) - Vector(loc)
        lobj.rotation_euler = direction.to_track_quat('-Z', 'Y').to_euler()

    dist = max(4.0, (Vector(cam_pos) - Vector(target)).length)
    add_area('key', (dist * 0.78, -dist * 0.68, dist * 0.85), target, 200.0 * (dist / 6.0) ** 2, 4.4, key_col)
    add_area('fill', (-dist * 0.85, -dist * 0.55, dist * 0.55), target, 115.0 * (dist / 6.0) ** 2, 6.0, (0.76, 0.84, 0.98))
    add_area('rim', (-dist * 0.35, dist * 0.95, dist * 0.78), target, 165.0 * (dist / 6.0) ** 2, 4.5, rim_col)

    # Camera
    cam_d = bpy.data.cameras.new('cam')
    cam_d.lens = lens
    cam_o = bpy.data.objects.new('cam', cam_d)
    bpy.context.collection.objects.link(cam_o)
    cam_o.location = cam_pos
    direction = Vector(target) - Vector(cam_pos)
    cam_o.rotation_euler = direction.to_track_quat('-Z', 'Y').to_euler()
    scene.camera = cam_o

    os.makedirs(os.path.dirname(out_png), exist_ok=True)
    bpy.ops.render.render(write_still=True)


# ---------------------------------------------------------------------------
# Crisp 5x7 bitmap font for contact-sheet headers (no PIL needed!)
# ---------------------------------------------------------------------------

FONT_5X7 = {
    'A': ["01110", "10001", "10001", "11111", "10001", "10001", "10001"],
    'B': ["11110", "10001", "10001", "11110", "10001", "10001", "11110"],
    'C': ["01110", "10001", "10000", "10000", "10000", "10001", "01110"],
    'D': ["11110", "10001", "10001", "10001", "10001", "10001", "11110"],
    'E': ["11111", "10000", "10000", "11110", "10000", "10000", "11111"],
    'F': ["11111", "10000", "10000", "11110", "10000", "10000", "10000"],
    'G': ["01110", "10001", "10000", "10111", "10001", "10001", "01110"],
    'H': ["10001", "10001", "10001", "11111", "10001", "10001", "10001"],
    'I': ["11111", "00100", "00100", "00100", "00100", "00100", "11111"],
    'J': ["00111", "00010", "00010", "00010", "10010", "10010", "01100"],
    'K': ["10001", "10010", "10100", "11000", "10100", "10010", "10001"],
    'L': ["10000", "10000", "10000", "10000", "10000", "10000", "11111"],
    'M': ["10001", "11011", "10101", "10101", "10001", "10001", "10001"],
    'N': ["10001", "11001", "10101", "10011", "10001", "10001", "10001"],
    'O': ["01110", "10001", "10001", "10001", "10001", "10001", "01110"],
    'P': ["11110", "10001", "10001", "11110", "10000", "10000", "10000"],
    'Q': ["01110", "10001", "10001", "10001", "10101", "10010", "01101"],
    'R': ["11110", "10001", "10001", "11110", "10100", "10010", "10001"],
    'S': ["01111", "10000", "10000", "01110", "00001", "00001", "11110"],
    'T': ["11111", "00100", "00100", "00100", "00100", "00100", "00100"],
    'U': ["10001", "10001", "10001", "10001", "10001", "10001", "01110"],
    'V': ["10001", "10001", "10001", "10001", "10001", "01010", "00100"],
    'W': ["10001", "10001", "10001", "10101", "10101", "11011", "10001"],
    'X': ["10001", "10001", "01010", "00100", "01010", "10001", "10001"],
    'Y': ["10001", "10001", "01010", "00100", "00100", "00100", "00100"],
    'Z': ["11111", "00001", "00010", "00100", "01000", "10000", "11111"],
    '0': ["01110", "10011", "10101", "10101", "11001", "10001", "01110"],
    '1': ["00100", "01100", "00100", "00100", "00100", "00100", "01110"],
    '2': ["01110", "10001", "00001", "00110", "01000", "10000", "11111"],
    '3': ["11110", "00001", "00001", "01110", "00001", "00001", "11110"],
    '4': ["00010", "00110", "01010", "10010", "11111", "00010", "00010"],
    '5': ["11111", "10000", "11110", "00001", "00001", "10001", "01110"],
    '6': ["01110", "10000", "11110", "10001", "10001", "10001", "01110"],
    '7': ["11111", "00001", "00010", "00100", "01000", "01000", "01000"],
    '8': ["01110", "10001", "10001", "01110", "10001", "10001", "01110"],
    '9': ["01110", "10001", "10001", "01111", "00001", "00010", "01100"],
    '-': ["00000", "00000", "00000", "11111", "00000", "00000", "00000"],
    '_': ["00000", "00000", "00000", "00000", "00000", "00000", "11111"],
    ':': ["00000", "00100", "00100", "00000", "00100", "00100", "00000"],
    '.': ["00000", "00000", "00000", "00000", "00000", "00100", "00100"],
    '/': ["00001", "00010", "00010", "00100", "01000", "01000", "10000"],
    '(': ["00010", "00100", "01000", "01000", "01000", "00100", "00010"],
    ')': ["01000", "00100", "00010", "00010", "00010", "00100", "01000"],
    '+': ["00000", "00100", "00100", "11111", "00100", "00100", "00000"],
    ' ': ["00000", "00000", "00000", "00000", "00000", "00000", "00000"],
    '|': ["00100", "00100", "00100", "00100", "00100", "00100", "00100"],
    '%': ["11001", "11010", "00010", "00100", "01000", "01011", "10011"],
}


def _draw_text(canvas, x, y, text, color=(0.94, 0.97, 1.0, 1.0), scale=2):
    h, w, _ = canvas.shape
    cx = x
    for ch in text.upper():
        glyph = FONT_5X7.get(ch, FONT_5X7[' '])
        for ry, row in enumerate(glyph):
            for rx, bit in enumerate(row):
                if bit == '1':
                    y0 = y + ry * scale
                    x0 = cx + rx * scale
                    if 0 <= y0 and y0 + scale <= h and 0 <= x0 and x0 + scale <= w:
                        canvas[y0:y0 + scale, x0:x0 + scale] = color
        cx += 6 * scale


def compose_contact_sheet(panels, cols, rows, title, out_path,
                          bg=(0.04, 0.05, 0.07, 1.0), accent=(0.95, 0.28, 0.22, 1.0),
                          pad=16, header_h=56, label_h=34):
    """Compose list of (png_path, label_text) into a labeled contact sheet PNG."""
    imgs = []
    for p, lbl in panels:
        im = bpy.data.images.load(p)
        iw, ih = im.size[0], im.size[1]
        arr = np.empty(iw * ih * 4, dtype=np.float32)
        im.pixels.foreach_get(arr)
        arr = np.flipud(arr.reshape(ih, iw, 4))
        bpy.data.images.remove(im)
        imgs.append((arr, lbl, iw, ih))

    pw, ph = imgs[0][2], imgs[0][3]
    total_w = pad + cols * (pw + pad)
    total_h = header_h + pad + rows * (ph + label_h + pad)
    canvas = np.zeros((total_h, total_w, 4), dtype=np.float32)
    canvas[:, :] = bg

    # Header bar
    canvas[0:header_h, :] = (0.06, 0.08, 0.11, 1.0)
    canvas[header_h - 3:header_h, :] = accent
    _draw_text(canvas, pad + 4, 18, title, color=(0.96, 0.98, 1.0, 1.0), scale=3)

    for idx, (arr, lbl, iw, ih) in enumerate(imgs):
        r = idx // cols
        c = idx % cols
        x0 = pad + c * (pw + pad)
        y0 = header_h + pad + r * (ph + label_h + pad)
        # Subtle panel border
        canvas[y0 - 2:y0 + ph + label_h + 2, x0 - 2:x0 + pw + 2] = (0.14, 0.18, 0.24, 1.0)
        canvas[y0:y0 + ph, x0:x0 + iw] = arr
        # Label strip
        canvas[y0 + ph:y0 + ph + label_h, x0:x0 + pw] = (0.07, 0.09, 0.13, 1.0)
        _draw_text(canvas, x0 + 10, y0 + ph + 10, lbl, color=(0.92, 0.96, 1.0, 1.0), scale=2)

    _save_np_png(canvas, out_path)
    print(f"[SHEET] {out_path} ({total_w}x{total_h})")
