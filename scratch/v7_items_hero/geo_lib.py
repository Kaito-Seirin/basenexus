"""
Shared GeckoLib 4.9.6 builder, strict zero-Z-fighting verifier, UV skyline packer,
real Cycles Diffuse+AO+EMIT baker, and contact-sheet utilities for V15.1 hero assets.

Coordinate convention (Bedrock / GeckoLib 4.9.6, 16 px = 1 block):
  +X = East, -X = West, +Y = Up, -Y = Down, -Z = North (front), +Z = South (back)
  Rotation law: R = Rz(-rz) @ Ry(+ry) @ Rx(-rx) around pivot.
  Blender right-handed Z-up mapping: bx = gx, by = -gz, bz = gy.
"""

from __future__ import annotations

import json
import math
import os
from dataclasses import dataclass, field
from typing import Dict, List, Optional, Tuple

import bpy
import numpy as np
from mathutils import Vector


def r3(v: float) -> float:
    return round(float(v), 3)


def geo_to_bl(p: Tuple[float, float, float]) -> Tuple[float, float, float]:
    return (float(p[0]), -float(p[2]), float(p[1]))


def rot_matrix_gecko(rx_deg: float, ry_deg: float, rz_deg: float) -> np.ndarray:
    ax = math.radians(-rx_deg)
    ay = math.radians(ry_deg)
    az = math.radians(-rz_deg)
    cx, sx = math.cos(ax), math.sin(ax)
    cy, sy = math.cos(ay), math.sin(ay)
    cz, sz = math.cos(az), math.sin(az)
    Rx = np.array([[1, 0, 0], [0, cx, -sx], [0, sx, cx]], dtype=np.float64)
    Ry = np.array([[cy, 0, sy], [0, 1, 0], [-sy, 0, cy]], dtype=np.float64)
    Rz = np.array([[cz, -sz, 0], [sz, cz, 0], [0, 0, 1]], dtype=np.float64)
    return Rz @ Ry @ Rx


@dataclass
class CubeSpec:
    bone: str
    origin: Tuple[float, float, float]
    size: Tuple[float, float, float]
    mat: str
    pivot: Optional[Tuple[float, float, float]] = None
    rotation: Optional[Tuple[float, float, float]] = None
    inflate: float = 0.0
    uv_faces: Dict[str, Tuple[int, int, int, int]] = field(default_factory=dict)


class AssetBuilder:
    def __init__(self, name: str, atlas_w: int = 256, atlas_h: int = 256):
        self.name = name
        self.atlas_w = atlas_w
        self.atlas_h = atlas_h
        self.cubes: List[CubeSpec] = []
        self.bone_meta: Dict[str, Dict] = {}

    def add_bone(
        self,
        name: str,
        parent: Optional[str] = None,
        pivot: Tuple[float, float, float] = (0.0, 0.0, 0.0),
        rotation: Optional[Tuple[float, float, float]] = None,
    ):
        meta: Dict = {
            "name": name,
            "parent": parent,
            "pivot": [r3(pivot[0]), r3(pivot[1]), r3(pivot[2])],
        }
        if rotation is not None and any(abs(a) > 1e-6 for a in rotation):
            meta["rotation"] = [r3(rotation[0]), r3(rotation[1]), r3(rotation[2])]
        self.bone_meta[name] = meta

    def box(
        self,
        bone: str,
        cx: float,
        cy: float,
        cz: float,
        sx: float,
        sy: float,
        sz: float,
        mat: str,
        rot: Optional[Tuple[float, float, float]] = None,
        pivot: Optional[Tuple[float, float, float]] = None,
        inflate: float = 0.0,
    ):
        ox = cx - sx * 0.5
        oy = cy - sy * 0.5
        oz = cz - sz * 0.5
        if rot is not None and pivot is None:
            pivot = (cx, cy, cz)
        self.cubes.append(
            CubeSpec(
                bone=bone,
                origin=(r3(ox), r3(oy), r3(oz)),
                size=(r3(sx), r3(sy), r3(sz)),
                mat=mat,
                pivot=(r3(pivot[0]), r3(pivot[1]), r3(pivot[2])) if pivot is not None else None,
                rotation=(r3(rot[0]), r3(rot[1]), r3(rot[2])) if rot is not None else None,
                inflate=r3(inflate),
            )
        )

    def box_bounds(
        self,
        bone: str,
        x0: float,
        y0: float,
        z0: float,
        x1: float,
        y1: float,
        z1: float,
        mat: str,
        rot: Optional[Tuple[float, float, float]] = None,
        pivot: Optional[Tuple[float, float, float]] = None,
    ):
        cx = 0.5 * (x0 + x1)
        cy = 0.5 * (y0 + y1)
        cz = 0.5 * (z0 + z1)
        self.box(bone, cx, cy, cz, abs(x1 - x0), abs(y1 - y0), abs(z1 - z0), mat, rot=rot, pivot=pivot)

    def apply_bone_chain(
        self,
        bone_name: str,
        pts: np.ndarray,
        pose_overrides: Optional[Dict[str, Tuple[Tuple[float, float, float], Tuple[float, float, float]]]] = None,
    ) -> np.ndarray:
        """Apply bone rest rotations (+ optional pose (rot_deg, pos_offset)) up the parent chain."""
        cur: Optional[str] = bone_name
        out = pts.copy()
        while cur is not None:
            meta = self.bone_meta[cur]
            piv = np.array(meta["pivot"], dtype=np.float64)
            rot = np.array(meta.get("rotation", [0.0, 0.0, 0.0]), dtype=np.float64)
            pos = np.zeros(3, dtype=np.float64)
            if pose_overrides and cur in pose_overrides:
                pr, pp = pose_overrides[cur]
                rot = rot + np.array(pr, dtype=np.float64)
                pos = np.array(pp, dtype=np.float64)
            if np.any(np.abs(rot) > 1e-6):
                R = rot_matrix_gecko(float(rot[0]), float(rot[1]), float(rot[2]))
                out = piv + (out - piv) @ R.T
            if np.any(np.abs(pos) > 1e-6):
                out = out + pos
            cur = meta.get("parent")
        return out

    def cube_corners_world(
        self,
        c: CubeSpec,
        pose_overrides: Optional[Dict[str, Tuple[Tuple[float, float, float], Tuple[float, float, float]]]] = None,
    ) -> np.ndarray:
        ox, oy, oz = c.origin
        sx, sy, sz = c.size
        inf = c.inflate
        x0, y0, z0 = ox - inf, oy - inf, oz - inf
        x1, y1, z1 = ox + sx + inf, oy + sy + inf, oz + sz + inf
        pts = np.array(
            [
                [x0, y0, z0], [x1, y0, z0], [x1, y1, z0], [x0, y1, z0],
                [x0, y0, z1], [x1, y0, z1], [x1, y1, z1], [x0, y1, z1],
            ],
            dtype=np.float64,
        )
        if c.rotation and any(abs(a) > 1e-6 for a in c.rotation):
            piv = np.array(c.pivot if c.pivot is not None else [0.0, 0.0, 0.0], dtype=np.float64)
            R = rot_matrix_gecko(*c.rotation)
            pts = piv + (pts - piv) @ R.T
        return self.apply_bone_chain(c.bone, pts, pose_overrides=pose_overrides)


# ---------------------------------------------------------------------------
# Strict Geometry Verifier: neg_sz, same_normal_coplanar (exact polygon clip), bad_uv
# ---------------------------------------------------------------------------

def _clip_polygon_2d(subject: List[Tuple[float, float]], clipper: List[Tuple[float, float]]) -> List[Tuple[float, float]]:
    def inside(p, a, b):
        return (b[0] - a[0]) * (p[1] - a[1]) - (b[1] - a[1]) * (p[0] - a[0]) >= -1e-9

    def intersect(p1, p2, a, b):
        dx1, dy1 = p2[0] - p1[0], p2[1] - p1[1]
        dx2, dy2 = b[0] - a[0], b[1] - a[1]
        denom = dx1 * dy2 - dy1 * dx2
        if abs(denom) < 1e-12:
            return p1
        t = ((a[0] - p1[0]) * dy2 - (a[1] - p1[1]) * dx2) / denom
        return (p1[0] + t * dx1, p1[1] + t * dy1)

    output = list(subject)
    if not output:
        return []
    for i in range(len(clipper)):
        inp = output
        output = []
        if not inp:
            break
        a = clipper[i]
        b = clipper[(i + 1) % len(clipper)]
        s = inp[-1]
        for e in inp:
            if inside(e, a, b):
                if not inside(s, a, b):
                    output.append(intersect(s, e, a, b))
                output.append(e)
            elif inside(s, a, b):
                output.append(intersect(s, e, a, b))
            s = e
    return output


def _poly_area_2d(poly: List[Tuple[float, float]]) -> float:
    if len(poly) < 3:
        return 0.0
    a = 0.0
    for i in range(len(poly)):
        x1, y1 = poly[i]
        x2, y2 = poly[(i + 1) % len(poly)]
        a += x1 * y2 - x2 * y1
    return abs(a) * 0.5


def _ensure_ccw_2d(poly: List[Tuple[float, float]]) -> List[Tuple[float, float]]:
    a = 0.0
    for i in range(len(poly)):
        x1, y1 = poly[i]
        x2, y2 = poly[(i + 1) % len(poly)]
        a += x1 * y2 - x2 * y1
    return poly if a >= 0 else list(reversed(poly))


# Outward CCW quad indices in Bedrock space (+X east, +Y up, +Z south):
# 0=(x0,y0,z0) 1=(x1,y0,z0) 2=(x1,y1,z0) 3=(x0,y1,z0)
# 4=(x0,y0,z1) 5=(x1,y0,z1) 6=(x1,y1,z1) 7=(x0,y1,z1)
FACE_QUAD_IDX = [
    ("north", (0, 1, 2, 3)),  # normal -Z
    ("south", (5, 4, 7, 6)),  # normal +Z
    ("east",  (1, 5, 6, 2)),  # normal +X
    ("west",  (4, 0, 3, 7)),  # normal -X
    ("up",    (3, 2, 6, 7)),  # normal +Y
    ("down",  (4, 5, 1, 0)),  # normal -Y
]


def audit_asset(ab: AssetBuilder, plane_tol: float = 0.035, area_tol: float = 0.002) -> Dict[str, int]:
    neg_sz = 0
    for i, c in enumerate(ab.cubes):
        if any(s <= 0.0 for s in c.size):
            neg_sz += 1
            print(f"  [AUDIT NEG_SZ] cube#{i} bone={c.bone} size={c.size}")

    # Gather world-space oriented faces at rest pose
    faces = []
    for ci, c in enumerate(ab.cubes):
        pts = ab.cube_corners_world(c)
        for fname, idxs in FACE_QUAD_IDX:
            q = pts[list(idxs)]
            e1 = q[1] - q[0]
            e2 = q[3] - q[0]
            n = np.cross(e1, e2)
            nl = float(np.linalg.norm(n))
            if nl < 1e-8:
                continue
            n = n / nl
            # Flip normal to match outward direction relative to cube center
            center = pts.mean(axis=0)
            if np.dot(n, q.mean(axis=0) - center) < 0:
                n = -n
            faces.append((ci, c.bone, fname, n, q))

    same_normal_coplanar = 0
    collisions = []
    for i in range(len(faces)):
        ci, bi, fi, ni, qi = faces[i]
        p0 = qi[0]
        # Plane basis (u, v)
        ref = np.array([0.0, 1.0, 0.0]) if abs(ni[1]) < 0.9 else np.array([1.0, 0.0, 0.0])
        u = np.cross(ni, ref)
        u /= np.linalg.norm(u)
        v = np.cross(ni, u)
        q2_i = _ensure_ccw_2d([(float(np.dot(p - p0, u)), float(np.dot(p - p0, v))) for p in qi])
        # Quick AABB in 2D
        ui = [p[0] for p in q2_i]
        vi = [p[1] for p in q2_i]
        u0i, u1i, v0i, v1i = min(ui), max(ui), min(vi), max(vi)

        for j in range(i + 1, len(faces)):
            cj, bj, fj, nj, qj = faces[j]
            if ci == cj:
                continue
            if float(np.dot(ni, nj)) < 0.9985:
                continue
            if abs(float(np.dot(ni, qj[0] - p0))) > plane_tol:
                continue
            q2_j = _ensure_ccw_2d([(float(np.dot(p - p0, u)), float(np.dot(p - p0, v))) for p in qj])
            uj = [p[0] for p in q2_j]
            vj = [p[1] for p in q2_j]
            if max(uj) <= u0i + 1e-4 or min(uj) >= u1i - 1e-4 or max(vj) <= v0i + 1e-4 or min(vj) >= v1i - 1e-4:
                continue
            clipped = _clip_polygon_2d(q2_i, q2_j)
            area = _poly_area_2d(clipped)
            if area > area_tol:
                same_normal_coplanar += 1
                if len(collisions) < 12:
                    collisions.append((ci, bi, fi, cj, bj, fj, round(area, 4), round(float(np.dot(ni, qj[0] - p0)), 4)))

    if collisions:
        for col in collisions:
            print(f"  [AUDIT COPLANAR] #{col[0]}({col[1]}.{col[2]}) vs #{col[3]}({col[4]}.{col[5]}) area={col[6]} d={col[7]}")

    # Check UV validity & pairwise overlap
    bad_uv = 0
    rects = []
    for ci, c in enumerate(ab.cubes):
        for fname in ("north", "south", "east", "west", "up", "down"):
            if fname not in c.uv_faces:
                bad_uv += 1
                continue
            ux, uy, uw, uh = c.uv_faces[fname]
            if uw < 1 or uh < 1 or ux < 0 or uy < 0 or ux + uw > ab.atlas_w or uy + uh > ab.atlas_h:
                bad_uv += 1
                print(f"  [AUDIT BAD_UV] cube#{ci} {fname} rect={(ux, uy, uw, uh)}")
            else:
                rects.append((ci, fname, ux, uy, ux + uw, uy + uh))
    for i in range(len(rects)):
        _, _, ax0, ay0, ax1, ay1 = rects[i]
        for j in range(i + 1, len(rects)):
            _, _, bx0, by0, bx1, by1 = rects[j]
            if ax0 < bx1 and ax1 > bx0 and ay0 < by1 and ay1 > by0:
                bad_uv += 1

    print(f"[AUDIT] {ab.name}: cubes={len(ab.cubes)} bones={len(ab.bone_meta)} neg_sz={neg_sz} same_normal_coplanar={same_normal_coplanar} bad_uv={bad_uv}")
    return {"cubes": len(ab.cubes), "neg_sz": neg_sz, "same_normal_coplanar": same_normal_coplanar, "bad_uv": bad_uv}


# ---------------------------------------------------------------------------
# Non-overlapping Per-Face UV Skyline Packer
# ---------------------------------------------------------------------------

def pack_uvs(ab: AssetBuilder, pad: int = 1) -> float:
    faces = []
    for ci, c in enumerate(ab.cubes):
        sx, sy, sz = c.size
        dims = {
            "north": (sx, sy),
            "south": (sx, sy),
            "east":  (sz, sy),
            "west":  (sz, sy),
            "up":    (sx, sz),
            "down":  (sx, sz),
        }
        for fname, (fw, fh) in dims.items():
            faces.append((ci, fname, max(fw, 0.25), max(fh, 0.25)))

    def try_pack(scale: float):
        items = []
        for ci, fname, fw, fh in faces:
            iw = max(2, int(math.ceil(fw * scale)))
            ih = max(2, int(math.ceil(fh * scale)))
            items.append((ih, iw, ci, fname))
        items.sort(key=lambda t: (-t[0], -t[1]))

        placed = {}
        x, y, row_h = pad, pad, 0
        used_area = 0
        for ih, iw, ci, fname in items:
            if x + iw + pad > ab.atlas_w:
                x = pad
                y += row_h + pad
                row_h = 0
            if y + ih + pad > ab.atlas_h:
                return None, 0
            placed[(ci, fname)] = (x, y, iw, ih)
            used_area += iw * ih
            x += iw + pad
            row_h = max(row_h, ih)
        return placed, used_area

    lo, hi = 0.25, 16.0
    best_placed = None
    best_area = 0
    best_scale = lo
    for _ in range(26):
        mid = 0.5 * (lo + hi)
        res, area = try_pack(mid)
        if res is not None:
            best_placed, best_area, best_scale = res, area, mid
            lo = mid
        else:
            hi = mid

    assert best_placed is not None, f"Failed to pack UVs for {ab.name} into {ab.atlas_w}x{ab.atlas_h}!"
    for (ci, fname), rect in best_placed.items():
        ab.cubes[ci].uv_faces[fname] = rect
    fill = 100.0 * best_area / (ab.atlas_w * ab.atlas_h)
    print(f"[UV PACK] {ab.name}: {ab.atlas_w}x{ab.atlas_h} scale={best_scale:.3f} px/u fill={fill:.1f}% ({len(faces)} faces)")
    return fill


# ---------------------------------------------------------------------------
# Cycles PBR Shaders & Real Diffuse+AO+Emit Baking
# ---------------------------------------------------------------------------

def clear_scene():
    bpy.ops.wm.read_factory_settings(use_empty=True)


def configure_cycles(samples: int = 32):
    scene = bpy.context.scene
    scene.render.engine = 'CYCLES'
    scene.cycles.samples = samples
    scene.cycles.use_denoising = False
    scene.cycles.use_adaptive_sampling = True
    try:
        prefs = bpy.context.preferences.addons['cycles'].preferences
        prefs.compute_device_type = 'CUDA'
        prefs.refresh_devices()
        cuda_ok = False
        for d in prefs.devices:
            if d.type == 'CUDA':
                d.use = True
                cuda_ok = True
            else:
                d.use = False
        scene.cycles.device = 'GPU' if cuda_ok else 'CPU'
        print(f"[CYCLES] device={scene.cycles.device}")
    except Exception as e:
        scene.cycles.device = 'CPU'
        print(f"[CYCLES] fallback CPU: {e}")


# Tuple format: (base_rgb_linear, metallic, roughness, emit_rgb_linear, emit_strength, noise_scale, wave_scale, edge_tint)
BASE_PALETTE: Dict[str, Tuple] = {
    "heavy_slate":   ((0.125, 0.150, 0.185), 0.66, 0.44, (0, 0, 0), 0.0, 0.90, 0.0, 0.08),
    "dark_steel":    ((0.220, 0.258, 0.305), 0.78, 0.36, (0, 0, 0), 0.0, 1.10, 0.0, 0.12),
    "gunmetal":      ((0.165, 0.192, 0.228), 0.82, 0.34, (0, 0, 0), 0.0, 1.25, 0.0, 0.12),
    "titanium":      ((0.435, 0.492, 0.560), 0.84, 0.28, (0, 0, 0), 0.0, 0.95, 0.0, 0.15),
    "white_ceramic": ((0.680, 0.715, 0.750), 0.06, 0.32, (0, 0, 0), 0.0, 1.20, 0.0, 0.08),
    "med_white":     ((0.760, 0.805, 0.845), 0.05, 0.26, (0, 0, 0), 0.0, 1.00, 0.0, 0.06),
    "rubber":        ((0.055, 0.062, 0.072), 0.02, 0.74, (0, 0, 0), 0.0, 2.20, 1.4, 0.05),
    "olive_slate":   ((0.205, 0.252, 0.222), 0.50, 0.42, (0, 0, 0), 0.0, 1.10, 0.0, 0.09),
    "brass":         ((0.720, 0.500, 0.185), 0.92, 0.24, (0, 0, 0), 0.0, 1.30, 0.0, 0.14),
    "copper_coil":   ((0.680, 0.300, 0.135), 0.88, 0.28, (0, 0, 0), 0.0, 1.20, 2.6, 0.10),
    "hazard_yellow": ((0.880, 0.610, 0.055), 0.12, 0.36, (0, 0, 0), 0.0, 1.40, 0.0, 0.09),
    "hazard_orange": ((0.880, 0.270, 0.045), 0.12, 0.34, (0, 0, 0), 0.0, 1.30, 0.0, 0.09),
    "hazard_red":    ((0.620, 0.085, 0.085), 0.18, 0.34, (0, 0, 0), 0.0, 1.20, 0.0, 0.08),
    "cryo_steel":    ((0.285, 0.405, 0.495), 0.72, 0.30, (0, 0, 0), 0.0, 1.00, 1.6, 0.10),
    "frosted_glass": ((0.440, 0.780, 0.910), 0.04, 0.14, (0.06, 0.28, 0.38), 0.72, 0.75, 1.1, 0.14),
    "dark_glass":    ((0.035, 0.072, 0.098), 0.18, 0.08, (0, 0, 0), 0.0, 1.40, 0.0, 0.07),
    "pad_fabric":    ((0.240, 0.295, 0.355), 0.00, 0.78, (0, 0, 0), 0.0, 2.00, 1.5, 0.05),
    "suit_white":    ((0.780, 0.810, 0.835), 0.02, 0.65, (0, 0, 0), 0.0, 1.70, 0.0, 0.06),
    # Emissive glow materials
    "plasma_cyan":   ((0.080, 0.780, 1.000), 0.00, 0.10, (0.10, 0.80, 1.00), 5.0, 1.0, 0.0, 0.0),
    "plasma_white":  ((0.680, 0.960, 1.000), 0.00, 0.06, (0.65, 0.96, 1.00), 6.2, 0.8, 0.0, 0.0),
    "aegis_cyan":    ((0.060, 0.820, 0.980), 0.00, 0.10, (0.08, 0.84, 1.00), 5.2, 0.9, 0.0, 0.0),
    "phosphor_green":((0.080, 0.920, 0.420), 0.00, 0.14, (0.08, 0.94, 0.44), 4.6, 1.2, 2.8, 0.0),
    "crt_bg":        ((0.015, 0.110, 0.065), 0.00, 0.18, (0.02, 0.16, 0.09), 1.4, 1.5, 2.4, 0.0),
    "amber_led":     ((1.000, 0.540, 0.045), 0.00, 0.16, (1.00, 0.56, 0.06), 4.8, 1.1, 0.0, 0.0),
    "crimson_led":   ((0.980, 0.095, 0.085), 0.00, 0.14, (1.00, 0.10, 0.09), 5.4, 1.1, 0.0, 0.0),
    "lime_led":      ((0.280, 0.980, 0.100), 0.00, 0.14, (0.28, 1.00, 0.11), 5.0, 1.1, 0.0, 0.0),
    "data_teal":     ((0.050, 0.860, 0.680), 0.00, 0.14, (0.06, 0.88, 0.70), 4.2, 1.1, 0.0, 0.0),
    "holo_cyan":     ((0.090, 0.840, 1.000), 0.00, 0.08, (0.10, 0.86, 1.00), 4.6, 1.0, 3.2, 0.0),
}


def make_materials(palette_overrides: Optional[Dict[str, Tuple]] = None) -> Dict[str, bpy.types.Material]:
    specs = dict(BASE_PALETTE)
    if palette_overrides:
        specs.update(palette_overrides)
    mats: Dict[str, bpy.types.Material] = {}
    for name, (rgb, metal, rough, ergb, estr, nscale, wscale, edge_tint) in specs.items():
        mat = bpy.data.materials.new(name=f"mat_{name}")
        mat.use_nodes = True
        nt = mat.node_tree
        nt.nodes.clear()

        out = nt.nodes.new("ShaderNodeOutputMaterial")
        out.location = (700, 0)
        bsdf = nt.nodes.new("ShaderNodeBsdfPrincipled")
        bsdf.location = (380, 0)
        nt.links.new(bsdf.outputs["BSDF"], out.inputs["Surface"])

        tc = nt.nodes.new("ShaderNodeTexCoord")
        tc.location = (-750, 0)

        noise = nt.nodes.new("ShaderNodeTexNoise")
        noise.location = (-480, 180)
        noise.inputs["Scale"].default_value = nscale
        noise.inputs["Detail"].default_value = 6.0
        noise.inputs["Roughness"].default_value = 0.62
        nt.links.new(tc.outputs["Object"], noise.inputs["Vector"])

        mix_col = nt.nodes.new("ShaderNodeMix")
        mix_col.data_type = 'RGBA'
        mix_col.location = (-160, 220)
        dark = (max(0.0, rgb[0] * 0.72), max(0.0, rgb[1] * 0.72), max(0.0, rgb[2] * 0.72), 1.0)
        bright = (
            min(1.0, rgb[0] * 1.18 + edge_tint * 0.30),
            min(1.0, rgb[1] * 1.18 + edge_tint * 0.30),
            min(1.0, rgb[2] * 1.18 + edge_tint * 0.34),
            1.0,
        )
        mix_col.inputs["A"].default_value = dark
        mix_col.inputs["B"].default_value = bright
        nt.links.new(noise.outputs["Fac"], mix_col.inputs["Factor"])
        color_out = mix_col.outputs["Result"]

        if wscale > 0.0:
            wave = nt.nodes.new("ShaderNodeTexWave")
            wave.location = (-480, -60)
            wave.wave_type = 'BANDS'
            wave.bands_direction = 'Z' if name != "frosted_glass" else 'DIAGONAL'
            wave.inputs["Scale"].default_value = wscale
            wave.inputs["Distortion"].default_value = 0.45 if name == "frosted_glass" else 0.30
            nt.links.new(tc.outputs["Object"], wave.inputs["Vector"])

            wmix = nt.nodes.new("ShaderNodeMix")
            wmix.data_type = 'RGBA'
            wmix.blend_type = 'MULTIPLY'
            wmix.location = (60, 200)
            wmix.inputs["Factor"].default_value = 0.36 if name != "frosted_glass" else 0.24
            nt.links.new(color_out, wmix.inputs["A"])
            ramp = nt.nodes.new("ShaderNodeValToRGB")
            ramp.location = (-220, -60)
            ramp.color_ramp.elements[0].position = 0.22
            ramp.color_ramp.elements[0].color = (0.50, 0.50, 0.54, 1.0) if name != "frosted_glass" else (0.74, 0.88, 0.94, 1.0)
            ramp.color_ramp.elements[1].position = 0.78
            ramp.color_ramp.elements[1].color = (1.0, 1.0, 1.0, 1.0)
            nt.links.new(wave.outputs["Fac"], ramp.inputs["Fac"])
            nt.links.new(ramp.outputs["Color"], wmix.inputs["B"])
            color_out = wmix.outputs["Result"]

        nt.links.new(color_out, bsdf.inputs["Base Color"])
        bsdf.inputs["Metallic"].default_value = metal

        map_r = nt.nodes.new("ShaderNodeMapRange")
        map_r.location = (120, -80)
        map_r.inputs["To Min"].default_value = max(0.04, rough - 0.08)
        map_r.inputs["To Max"].default_value = min(0.95, rough + 0.09)
        nt.links.new(noise.outputs["Fac"], map_r.inputs["Value"])
        nt.links.new(map_r.outputs["Result"], bsdf.inputs["Roughness"])

        if estr <= 0.0:
            bump = nt.nodes.new("ShaderNodeBump")
            bump.location = (160, -240)
            bump.inputs["Strength"].default_value = 0.08
            bump.inputs["Distance"].default_value = 0.12
            nt.links.new(noise.outputs["Fac"], bump.inputs["Height"])
            nt.links.new(bump.outputs["Normal"], bsdf.inputs["Normal"])

        if estr > 0.0:
            bsdf.inputs["Emission Color"].default_value = (ergb[0], ergb[1], ergb[2], 1.0)
            bsdf.inputs["Emission Strength"].default_value = estr
        else:
            bsdf.inputs["Emission Strength"].default_value = 0.0

        mats[name] = mat
    return mats


def build_blender_mesh(
    ab: AssetBuilder,
    mats: Dict[str, bpy.types.Material],
    obj_name: Optional[str] = None,
    pose_overrides: Optional[Dict[str, Tuple[Tuple[float, float, float], Tuple[float, float, float]]]] = None,
    offset_bl: Tuple[float, float, float] = (0.0, 0.0, 0.0),
) -> bpy.types.Object:
    mat_list = list(mats.keys())
    mat_idx_map = {k: i for i, k in enumerate(mat_list)}
    verts = []
    faces = []
    face_mats = []
    face_uvs = []

    quad_defs = [
        ("north", [0, 3, 2, 1], [(0, 1), (0, 0), (1, 0), (1, 1)]),
        ("south", [5, 6, 7, 4], [(0, 1), (0, 0), (1, 0), (1, 1)]),
        ("east",  [1, 2, 6, 5], [(0, 1), (0, 0), (1, 0), (1, 1)]),
        ("west",  [4, 7, 3, 0], [(0, 1), (0, 0), (1, 0), (1, 1)]),
        ("up",    [3, 7, 6, 2], [(0, 0), (0, 1), (1, 1), (1, 0)]),
        ("down",  [4, 0, 1, 5], [(0, 0), (0, 1), (1, 1), (1, 0)]),
    ]

    ox, oy, oz = offset_bl
    for c in ab.cubes:
        base_v = len(verts)
        gc = ab.cube_corners_world(c, pose_overrides=pose_overrides)
        for p in gc:
            bx, by, bz = geo_to_bl((float(p[0]), float(p[1]), float(p[2])))
            verts.append((bx + ox, by + oy, bz + oz))
        mi = mat_idx_map[c.mat]
        for fname, idxs, uvc in quad_defs:
            ux, uy, uw, uh = c.uv_faces[fname]
            faces.append([base_v + i for i in idxs])
            face_mats.append(mi)
            u0 = ux / ab.atlas_w
            u1 = (ux + uw) / ab.atlas_w
            v0 = 1.0 - (uy / ab.atlas_h)
            v1 = 1.0 - ((uy + uh) / ab.atlas_h)
            face_uvs.append([(u0 if cu == 0 else u1, v0 if cv == 0 else v1) for cu, cv in uvc])

    nm = obj_name or ab.name
    mesh = bpy.data.meshes.new(f"{nm}_mesh")
    mesh.from_pydata(verts, [], faces)
    mesh.update()
    for mname in mat_list:
        mesh.materials.append(mats[mname])
    uv_layer = mesh.uv_layers.new(name="UVMap")
    for poly_idx, poly in enumerate(mesh.polygons):
        poly.material_index = face_mats[poly_idx]
        poly.use_smooth = False
        uvs = face_uvs[poly_idx]
        for k, loop_idx in enumerate(poly.loop_indices):
            uv_layer.data[loop_idx].uv = uvs[k]

    obj = bpy.data.objects.new(nm, mesh)
    bpy.context.collection.objects.link(obj)
    return obj


def _attach_bake_target(mats: Dict[str, bpy.types.Material], img: bpy.types.Image):
    nodes = []
    for mat in mats.values():
        nt = mat.node_tree
        tex = nt.nodes.new("ShaderNodeTexImage")
        tex.name = "__BAKE_TARGET__"
        tex.image = img
        for n in nt.nodes:
            n.select = False
        tex.select = True
        nt.nodes.active = tex
        nodes.append((nt, tex))
    return nodes


def _remove_bake_target(nodes):
    for nt, tex in nodes:
        if tex.name in nt.nodes:
            nt.nodes.remove(tex)


def bake_textures(
    obj: bpy.types.Object,
    mats: Dict[str, bpy.types.Material],
    out_tex: str,
    out_glow: str,
    atlas_w: int,
    atlas_h: int,
):
    bpy.ops.object.select_all(action='DESELECT')
    obj.select_set(True)
    bpy.context.view_layer.objects.active = obj

    scene = bpy.context.scene
    scene.render.bake.margin = 1
    scene.render.bake.use_clear = True
    scene.render.bake.use_selected_to_active = False

    img_col = bpy.data.images.new("bake_col", atlas_w, atlas_h, alpha=True, float_buffer=True)
    img_col.colorspace_settings.name = 'Non-Color'
    tn = _attach_bake_target(mats, img_col)
    scene.cycles.samples = 16
    scene.render.bake.use_pass_direct = False
    scene.render.bake.use_pass_indirect = False
    scene.render.bake.use_pass_color = True
    bpy.ops.object.bake(type='DIFFUSE')
    col_arr = np.array(img_col.pixels[:], dtype=np.float32).reshape((atlas_h, atlas_w, 4))
    _remove_bake_target(tn)

    img_ao = bpy.data.images.new("bake_ao", atlas_w, atlas_h, alpha=True, float_buffer=True)
    tn = _attach_bake_target(mats, img_ao)
    scene.cycles.samples = 16
    if scene.world is None:
        scene.world = bpy.data.worlds.new("bake_world")
    scene.world.use_nodes = True
    bpy.ops.object.bake(type='AO')
    ao_arr = np.array(img_ao.pixels[:], dtype=np.float32).reshape((atlas_h, atlas_w, 4))
    _remove_bake_target(tn)

    img_emit = bpy.data.images.new("bake_emit", atlas_w, atlas_h, alpha=True, float_buffer=True)
    tn = _attach_bake_target(mats, img_emit)
    scene.cycles.samples = 8
    bpy.ops.object.bake(type='EMIT')
    emit_arr = np.array(img_emit.pixels[:], dtype=np.float32).reshape((atlas_h, atlas_w, 4))
    _remove_bake_target(tn)

    def lin_to_srgb(x):
        x = np.clip(x, 0.0, 1.0)
        return np.where(x <= 0.0031308, x * 12.92, 1.055 * np.power(np.maximum(x, 1e-8), 1.0 / 2.4) - 0.055)

    alpha = (col_arr[..., 3] > 0.01).astype(np.float32)
    ao_val = np.clip(ao_arr[..., 0], 0.0, 1.0)
    ao_factor = 0.68 + 0.32 * ao_val

    emit_lum = np.max(emit_arr[..., :3], axis=-1)
    is_emit = (emit_lum > 0.75).astype(np.float32)  # frosted_glass emit is 0.65 -> keeps subtle ice sheen without blowing out glowmask!

    final_lin = col_arr[..., :3] * ao_factor[..., None]
    emit_norm = emit_arr[..., :3] / np.maximum(emit_lum[..., None], 1.0)
    emit_boost = np.clip(emit_norm * 0.92, 0.0, 1.0)
    final_lin = np.where(is_emit[..., None] > 0.5, emit_boost, final_lin)

    padded = np.pad(alpha, 1, mode='constant', constant_values=0.0)
    is_edge = (alpha > 0.5) & (
        (padded[:-2, 1:-1] < 0.5) | (padded[2:, 1:-1] < 0.5) |
        (padded[1:-1, :-2] < 0.5) | (padded[1:-1, 2:] < 0.5)
    )
    edge_mul = np.where((is_edge) & (is_emit < 0.5), 1.16, 1.0).astype(np.float32)
    final_lin = np.clip(final_lin * edge_mul[..., None], 0.0, 1.0)

    out_rgba = np.zeros((atlas_h, atlas_w, 4), dtype=np.float32)
    out_rgba[..., :3] = lin_to_srgb(final_lin)
    out_rgba[..., 3] = alpha

    def _safe_save_png(arr_rgba: np.ndarray, target_path: str, tag: str):
        import shutil, time
        os.makedirs(os.path.dirname(target_path), exist_ok=True)
        tmp_p = os.path.join(os.environ.get("TEMP", r"C:\Windows\Temp"), f"bnx_{tag}_{os.path.basename(target_path)}")
        im = bpy.data.images.new(tag, atlas_w, atlas_h, alpha=True)
        im.colorspace_settings.name = 'Non-Color'
        im.pixels.foreach_set(arr_rgba.ravel())
        im.filepath_raw = tmp_p
        im.file_format = 'PNG'
        im.save()
        bpy.data.images.remove(im)
        for attempt in range(8):
            try:
                if os.path.exists(target_path):
                    try:
                        os.chmod(target_path, 0o666)
                    except OSError:
                        pass
                    os.remove(target_path)
                shutil.copyfile(tmp_p, target_path)
                return
            except OSError:
                time.sleep(0.25)
        shutil.copyfile(tmp_p, target_path)

    _safe_save_png(out_rgba, out_tex, "final_tex")

    glow_lin = np.where(is_emit[..., None] > 0.5, np.clip(emit_arr[..., :3] / 5.4, 0.0, 1.0), 0.0)
    glow_rgba = np.zeros((atlas_h, atlas_w, 4), dtype=np.float32)
    glow_rgba[..., :3] = lin_to_srgb(glow_lin)
    glow_rgba[..., 3] = is_emit * alpha

    _safe_save_png(glow_rgba, out_glow, "final_glow")

    print(f"[BAKE] {os.path.basename(out_tex)} fill={100.0*alpha.sum()/(atlas_w*atlas_h):.1f}% emit_px={int(is_emit.sum())}")
    for im in (img_col, img_ao, img_emit):
        bpy.data.images.remove(im)


def apply_baked_preview_material(obj: bpy.types.Object, tex_path: str, glow_path: str, mat_name: str):
    mat = bpy.data.materials.new(name=f"preview_{mat_name}")
    mat.use_nodes = True
    nt = mat.node_tree
    nt.nodes.clear()
    out = nt.nodes.new("ShaderNodeOutputMaterial")
    bsdf = nt.nodes.new("ShaderNodeBsdfPrincipled")
    nt.links.new(bsdf.outputs["BSDF"], out.inputs["Surface"])

    tex = nt.nodes.new("ShaderNodeTexImage")
    tex.image = bpy.data.images.load(tex_path)
    tex.interpolation = 'Closest'
    nt.links.new(tex.outputs["Color"], bsdf.inputs["Base Color"])

    glow = nt.nodes.new("ShaderNodeTexImage")
    glow.image = bpy.data.images.load(glow_path)
    glow.interpolation = 'Closest'
    nt.links.new(glow.outputs["Color"], bsdf.inputs["Emission Color"])
    mul = nt.nodes.new("ShaderNodeMath")
    mul.operation = 'MULTIPLY'
    mul.inputs[1].default_value = 3.2
    nt.links.new(glow.outputs["Alpha"], mul.inputs[0])
    nt.links.new(mul.outputs["Value"], bsdf.inputs["Emission Strength"])

    bsdf.inputs["Metallic"].default_value = 0.25
    bsdf.inputs["Roughness"].default_value = 0.40

    obj.data.materials.clear()
    obj.data.materials.append(mat)
    for p in obj.data.polygons:
        p.material_index = 0


def export_geo(ab: AssetBuilder, out_path: str, visible_bounds=(1.2, 1.4, (0.0, 0.5, 0.0))):
    bones_out = []
    cubes_by_bone: Dict[str, List[Dict]] = {k: [] for k in ab.bone_meta}
    for c in ab.cubes:
        cd: Dict = {
            "origin": [r3(v) for v in c.origin],
            "size": [r3(v) for v in c.size],
            "uv": {
                fname: {"uv": [int(rect[0]), int(rect[1])], "uv_size": [int(rect[2]), int(rect[3])]}
                for fname, rect in c.uv_faces.items()
            },
        }
        if c.pivot is not None and c.rotation is not None and any(abs(a) > 1e-6 for a in c.rotation):
            cd["pivot"] = [r3(v) for v in c.pivot]
            cd["rotation"] = [r3(v) for v in c.rotation]
        if abs(c.inflate) > 1e-6:
            cd["inflate"] = r3(c.inflate)
        cubes_by_bone[c.bone].append(cd)

    for bname, meta in ab.bone_meta.items():
        bd: Dict = {"name": bname}
        if meta["parent"] is not None:
            bd["parent"] = meta["parent"]
        bd["pivot"] = meta["pivot"]
        if "rotation" in meta:
            bd["rotation"] = meta["rotation"]
        if cubes_by_bone[bname]:
            bd["cubes"] = cubes_by_bone[bname]
        bones_out.append(bd)

    bw, bh, bo = visible_bounds
    doc = {
        "format_version": "1.12.0",
        "minecraft:geometry": [
            {
                "description": {
                    "identifier": f"geometry.basenexus.{ab.name}",
                    "texture_width": ab.atlas_w,
                    "texture_height": ab.atlas_h,
                    "visible_bounds_width": bw,
                    "visible_bounds_height": bh,
                    "visible_bounds_offset": [bo[0], bo[1], bo[2]],
                },
                "bones": bones_out,
            }
        ],
    }
    os.makedirs(os.path.dirname(out_path), exist_ok=True)
    with open(out_path, "w", encoding="utf-8") as f:
        json.dump(doc, f, indent=2)
    print(f"[EXPORT] {out_path} ({len(ab.cubes)} cubes, {len(bones_out)} bones)")


def export_anim(anims: Dict, out_path: str):
    doc = {"format_version": "1.8.0", "animations": anims}
    os.makedirs(os.path.dirname(out_path), exist_ok=True)
    with open(out_path, "w", encoding="utf-8") as f:
        json.dump(doc, f, indent=2)
    print(f"[EXPORT] {out_path} (clips={list(anims.keys())})")


def add_studio_lighting(scale: float = 1.0, bg_color=(0.025, 0.036, 0.052, 1.0)):
    scene = bpy.context.scene
    world = bpy.data.worlds.new("studio_world")
    scene.world = world
    world.use_nodes = True
    bg = world.node_tree.nodes.get("Background")
    if bg:
        bg.inputs["Color"].default_value = bg_color
        bg.inputs["Strength"].default_value = 1.15

    def area(name, loc, tgt, power, size, color):
        ld = bpy.data.lights.new(name, type='AREA')
        ld.energy = power
        ld.size = size
        ld.color = color
        lo = bpy.data.objects.new(name, ld)
        lo.location = loc
        direction = Vector(tgt) - Vector(loc)
        lo.rotation_euler = direction.to_track_quat('-Z', 'Y').to_euler()
        bpy.context.collection.objects.link(lo)

    s = scale
    tgt = (0.0, 0.0, 8.0 * s)
    area("key",  (-24 * s,  30 * s, 32 * s), tgt, 6800 * s * s, 20 * s, (1.00, 0.97, 0.93))
    area("fill", ( 26 * s,  24 * s, 20 * s), tgt, 3200 * s * s, 22 * s, (0.76, 0.89, 1.00))
    area("front",(  0 * s,  34 * s, 12 * s), tgt, 2600 * s * s, 18 * s, (0.90, 0.95, 1.00))
    area("rim",  ( 10 * s, -28 * s, 28 * s), tgt, 3600 * s * s, 14 * s, (0.58, 0.90, 1.00))


def render_tile(cam_obj, cam_data, loc, tgt, lens, out_path, res_x=640, res_y=540, ortho_scale=None):
    scene = bpy.context.scene
    scene.render.resolution_x = res_x
    scene.render.resolution_y = res_y
    scene.render.resolution_percentage = 100
    scene.render.image_settings.file_format = 'PNG'
    cam_obj.location = loc
    direction = Vector(tgt) - Vector(loc)
    cam_obj.rotation_euler = direction.to_track_quat('-Z', 'Y').to_euler()
    if ortho_scale is not None:
        cam_data.type = 'ORTHO'
        cam_data.ortho_scale = ortho_scale
    else:
        cam_data.type = 'PERSP'
        cam_data.lens = lens
    scene.render.filepath = out_path
    bpy.ops.render.render(write_still=True)


def stitch_grid(tile_paths: List[str], cols: int, rows: int, tw: int, th: int, out_path: str):
    W = cols * tw
    H = rows * th
    sheet = np.zeros((H, W, 4), dtype=np.float32)
    for idx, p in enumerate(tile_paths):
        r = idx // cols
        c = idx % cols
        im = bpy.data.images.load(p)
        arr = np.array(im.pixels[:], dtype=np.float32).reshape((th, tw, 4))
        bpy.data.images.remove(im)
        y0 = (rows - 1 - r) * th
        x0 = c * tw
        sheet[y0:y0 + th, x0:x0 + tw] = arr
    # Crisp cyan dividers
    for r in range(1, rows):
        y = r * th
        sheet[y - 2:y + 2, :, :3] = (0.12, 0.62, 0.80)
        sheet[y - 2:y + 2, :, 3] = 1.0
    for c in range(1, cols):
        x = c * tw
        sheet[:, x - 2:x + 2, :3] = (0.12, 0.62, 0.80)
        sheet[:, x - 2:x + 2, 3] = 1.0
    os.makedirs(os.path.dirname(out_path), exist_ok=True)
    im_s = bpy.data.images.new("sheet", W, H, alpha=True)
    im_s.pixels.foreach_set(sheet.ravel())
    im_s.filepath_raw = out_path
    im_s.file_format = 'PNG'
    im_s.save()
    bpy.data.images.remove(im_s)
    print(f"[SHEET] Saved {out_path} ({W}x{H})")
