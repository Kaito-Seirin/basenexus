"""
Self-contained V16.1 GeckoLib 4.9.6 builder, strict coplanar auditor,
UV skyline packer, real Cycles Diffuse+AO+EMIT baker, and contact-sheet renderer.
"""

from __future__ import annotations

import json
import math
import os
import shutil
import time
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
    def __init__(self, name: str, atlas_w: int = 512, atlas_h: int = 512):
        self.name = name
        self.atlas_w = atlas_w
        self.atlas_h = atlas_h
        self.cubes: List[CubeSpec] = []
        self.bone_meta: Dict[str, Dict] = {}

    def add_bone(self, name: str, parent: Optional[str] = None,
                 pivot: Tuple[float, float, float] = (0.0, 0.0, 0.0),
                 rotation: Optional[Tuple[float, float, float]] = None):
        meta: Dict = {
            "name": name,
            "parent": parent,
            "pivot": [r3(pivot[0]), r3(pivot[1]), r3(pivot[2])],
        }
        if rotation is not None and any(abs(a) > 1e-6 for a in rotation):
            meta["rotation"] = [r3(rotation[0]), r3(rotation[1]), r3(rotation[2])]
        self.bone_meta[name] = meta

    def box(self, bone: str, cx: float, cy: float, cz: float,
            sx: float, sy: float, sz: float, mat: str,
            rot: Optional[Tuple[float, float, float]] = None,
            pivot: Optional[Tuple[float, float, float]] = None,
            inflate: float = 0.0):
        ox = cx - sx * 0.5
        oy = cy - sy * 0.5
        oz = cz - sz * 0.5
        if rot is not None and pivot is None:
            pivot = (cx, cy, cz)
        self.cubes.append(CubeSpec(
            bone=bone,
            origin=(r3(ox), r3(oy), r3(oz)),
            size=(r3(sx), r3(sy), r3(sz)),
            mat=mat,
            pivot=(r3(pivot[0]), r3(pivot[1]), r3(pivot[2])) if pivot is not None else None,
            rotation=(r3(rot[0]), r3(rot[1]), r3(rot[2])) if rot is not None else None,
            inflate=r3(inflate),
        ))

    def seg(self, bone: str, p0: Tuple[float, float, float], p1: Tuple[float, float, float],
            w: float, d: float, mat: str, roll: float = 0.0):
        """Place a cube aligned cleanly from p0 to p1 using GeckoLib Euler law."""
        v0 = np.array(p0, dtype=np.float64)
        v1 = np.array(p1, dtype=np.float64)
        dv = v1 - v0
        L = float(np.linalg.norm(dv))
        if L < 0.05:
            return
        mid = 0.5 * (v0 + v1)
        u = dv / L
        # Find Euler (rx, ry, rz) such that Rz(-rz)@Ry(ry)@Rx(-rx) @ (0,1,0) == u
        # With rz=0: Ry(ry)@Rx(-rx)@(0,1,0) = (sin(ry)*sin(rx), cos(rx), cos(ry)*sin(rx))
        ux, uy, uz = float(u[0]), float(u[1]), float(u[2])
        uy_c = max(-1.0, min(1.0, uy))
        ax = math.acos(uy_c)  # >= 0, sin(ax) >= 0
        if abs(math.sin(ax)) > 1e-5:
            ry = math.degrees(math.atan2(ux, uz))
            rx = -math.degrees(ax)  # since -rx = ax -> sin(-rx) = sin(ax) >= 0
        else:
            ry = 0.0
            rx = 0.0 if uy >= 0 else 180.0
        # Roll around local Y not needed for square ribs
        self.box(bone, float(mid[0]), float(mid[1]), float(mid[2]), w, L, d, mat,
                 rot=(r3(rx), r3(ry), r3(roll)), pivot=(float(mid[0]), float(mid[1]), float(mid[2])))

    def chain(self, bone: str, pts: List[Tuple[float, float, float]],
              w0: float, w1: float, mats: List[str], overlap: float = 0.55):
        n = len(pts) - 1
        for i in range(n):
            t = i / max(1, n - 1) if n > 1 else 0.0
            w = w0 * (1.0 - t) + w1 * t
            v0 = np.array(pts[i], dtype=np.float64)
            v1 = np.array(pts[i + 1], dtype=np.float64)
            d = v1 - v0
            L = float(np.linalg.norm(d))
            if L < 1e-3:
                continue
            u = d / L
            # Slightly stagger width across segments so adjacent rotated joints never coplanar!
            ws = w + (0.14 if i % 2 == 0 else -0.14)
            ds = w * 0.92 + (-0.12 if i % 2 == 0 else 0.12)
            p0e = tuple((v0 - u * (overlap if i > 0 else 0.0)).tolist())
            p1e = tuple((v1 + u * (overlap if i < n - 1 else 0.0)).tolist())
            self.seg(bone, p0e, p1e, max(0.35, ws), max(0.35, ds), mats[i % len(mats)])

    def apply_bone_chain(self, bone_name: str, pts: np.ndarray, pose_overrides=None) -> np.ndarray:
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

    def cube_corners_world(self, c: CubeSpec, pose_overrides=None) -> np.ndarray:
        ox, oy, oz = c.origin
        sx, sy, sz = c.size
        inf = c.inflate
        x0, y0, z0 = ox - inf, oy - inf, oz - inf
        x1, y1, z1 = ox + sx + inf, oy + sy + inf, oz + sz + inf
        pts = np.array([
            [x0, y0, z0], [x1, y0, z0], [x1, y1, z0], [x0, y1, z0],
            [x0, y0, z1], [x1, y0, z1], [x1, y1, z1], [x0, y1, z1],
        ], dtype=np.float64)
        if c.rotation and any(abs(a) > 1e-6 for a in c.rotation):
            piv = np.array(c.pivot if c.pivot is not None else [0.0, 0.0, 0.0], dtype=np.float64)
            R = rot_matrix_gecko(*c.rotation)
            pts = piv + (pts - piv) @ R.T
        return self.apply_bone_chain(c.bone, pts, pose_overrides=pose_overrides)


def _clip_poly(subj, clip):
    def inside(p, a, b):
        return (b[0] - a[0]) * (p[1] - a[1]) - (b[1] - a[1]) * (p[0] - a[0]) >= -1e-9

    def inter(p1, p2, a, b):
        dx1, dy1 = p2[0] - p1[0], p2[1] - p1[1]
        dx2, dy2 = b[0] - a[0], b[1] - a[1]
        den = dx1 * dy2 - dy1 * dx2
        if abs(den) < 1e-12:
            return p1
        t = ((a[0] - p1[0]) * dy2 - (a[1] - p1[1]) * dx2) / den
        return (p1[0] + t * dx1, p1[1] + t * dy1)

    out = list(subj)
    for i in range(len(clip)):
        inp, out = out, []
        if not inp:
            break
        a, b = clip[i], clip[(i + 1) % len(clip)]
        s = inp[-1]
        for e in inp:
            if inside(e, a, b):
                if not inside(s, a, b):
                    out.append(inter(s, e, a, b))
                out.append(e)
            elif inside(s, a, b):
                out.append(inter(s, e, a, b))
            s = e
    return out


def _poly_area(p):
    if len(p) < 3:
        return 0.0
    return 0.5 * abs(sum(p[i][0] * p[(i + 1) % len(p)][1] - p[(i + 1) % len(p)][0] * p[i][1] for i in range(len(p))))


def _ccw(p):
    a = sum(p[i][0] * p[(i + 1) % len(p)][1] - p[(i + 1) % len(p)][0] * p[i][1] for i in range(len(p)))
    return p if a >= 0 else list(reversed(p))


FACE_QUAD_IDX = [
    ("north", (0, 1, 2, 3)),
    ("south", (5, 4, 7, 6)),
    ("east",  (1, 5, 6, 2)),
    ("west",  (4, 0, 3, 7)),
    ("up",    (3, 2, 6, 7)),
    ("down",  (4, 5, 1, 0)),
]


def audit_asset(ab: AssetBuilder, plane_tol: float = 0.035, area_tol: float = 0.002, check_uv: bool = True) -> Dict[str, int]:
    neg_sz = sum(1 for c in ab.cubes if any(s <= 0.0 for s in c.size))
    faces = []
    for ci, c in enumerate(ab.cubes):
        pts = ab.cube_corners_world(c)
        ctr = pts.mean(axis=0)
        for fname, idxs in FACE_QUAD_IDX:
            q = pts[list(idxs)]
            n = np.cross(q[1] - q[0], q[3] - q[0])
            nl = float(np.linalg.norm(n))
            if nl < 1e-8:
                continue
            n /= nl
            if np.dot(n, q.mean(axis=0) - ctr) < 0:
                n = -n
            faces.append((ci, c.bone, c.mat, fname, n, q))

    # Bucket faces by quantized normal + plane offset? Brute force up to ~2500 faces is fine (~1.5s)!
    same_cop = 0
    cols = []
    n_arr = np.array([f[4] for f in faces], dtype=np.float64)
    p0_arr = np.array([f[5][0] for f in faces], dtype=np.float64)
    d_arr = np.einsum("ij,ij->i", n_arr, p0_arr)
    for i in range(len(faces)):
        ci, bi, mi, fi, ni, qi = faces[i]
        # Vectorized prefilter
        if i + 1 >= len(faces):
            break
        dots = n_arr[i + 1:] @ ni
        cand = np.where(dots >= 0.9985)[0]
        if cand.size == 0:
            continue
        p0 = qi[0]
        dists = np.abs((p0_arr[i + 1 + cand] - p0) @ ni)
        cand = cand[dists <= plane_tol]
        if cand.size == 0:
            continue
        ref = np.array([0.0, 1.0, 0.0]) if abs(ni[1]) < 0.9 else np.array([1.0, 0.0, 0.0])
        u = np.cross(ni, ref); u /= np.linalg.norm(u); v = np.cross(ni, u)
        q2i = _ccw([(float(np.dot(p - p0, u)), float(np.dot(p - p0, v))) for p in qi])
        u0i, u1i = min(p[0] for p in q2i), max(p[0] for p in q2i)
        v0i, v1i = min(p[1] for p in q2i), max(p[1] for p in q2i)
        for off in cand:
            j = i + 1 + int(off)
            cj, bj, mj, fj, nj, qj = faces[j]
            if ci == cj:
                continue
            q2j = _ccw([(float(np.dot(p - p0, u)), float(np.dot(p - p0, v))) for p in qj])
            if max(p[0] for p in q2j) <= u0i + 1e-4 or min(p[0] for p in q2j) >= u1i - 1e-4 or max(p[1] for p in q2j) <= v0i + 1e-4 or min(p[1] for p in q2j) >= v1i - 1e-4:
                continue
            area = _poly_area(_clip_poly(q2i, q2j))
            if area > area_tol:
                same_cop += 1
                if len(cols) < 15:
                    cols.append((ci, bi, mi, fi, cj, bj, mj, fj, round(float(np.dot(ni, qj[0] - p0)), 4), round(area, 3)))

    for col in cols:
        print(f"  [COPLANAR] #{col[0]}({col[1]}.{col[2]}.{col[3]}) vs #{col[4]}({col[5]}.{col[6]}.{col[7]}) d={col[8]} area={col[9]}")

    bad_uv = 0
    if check_uv:
        rects = []
        for ci, c in enumerate(ab.cubes):
            for fn in ("north", "south", "east", "west", "up", "down"):
                if fn not in c.uv_faces:
                    bad_uv += 1
                    continue
                ux, uy, uw, uh = c.uv_faces[fn]
                if uw < 1 or uh < 1 or ux < 0 or uy < 0 or ux + uw > ab.atlas_w or uy + uh > ab.atlas_h:
                    bad_uv += 1
                else:
                    rects.append((ux, uy, ux + uw, uy + uh))
        for i in range(len(rects)):
            ax0, ay0, ax1, ay1 = rects[i]
            for j in range(i + 1, len(rects)):
                bx0, by0, bx1, by1 = rects[j]
                if ax0 < bx1 and ax1 > bx0 and ay0 < by1 and ay1 > by0:
                    bad_uv += 1

    print(f"[AUDIT] {ab.name}: cubes={len(ab.cubes)} bones={len(ab.bone_meta)} neg_sz={neg_sz} same_normal_coplanar={same_cop} bad_uv={bad_uv}")
    return {"cubes": len(ab.cubes), "neg_sz": neg_sz, "same_normal_coplanar": same_cop, "bad_uv": bad_uv}


def pack_uvs(ab: AssetBuilder, pad: int = 1) -> float:
    faces = []
    for ci, c in enumerate(ab.cubes):
        sx, sy, sz = c.size
        dims = {"north": (sx, sy), "south": (sx, sy), "east": (sz, sy), "west": (sz, sy), "up": (sx, sz), "down": (sx, sz)}
        for fn, (fw, fh) in dims.items():
            faces.append((ci, fn, max(fw, 0.25), max(fh, 0.25)))

    def try_pack(scale: float):
        items = [(max(2, int(math.ceil(fh * scale))), max(2, int(math.ceil(fw * scale))), ci, fn) for ci, fn, fw, fh in faces]
        items.sort(key=lambda t: (-t[0], -t[1]))
        placed = {}
        x, y, row_h, used = pad, pad, 0, 0
        for ih, iw, ci, fn in items:
            if x + iw + pad > ab.atlas_w:
                x = pad
                y += row_h + pad
                row_h = 0
            if y + ih + pad > ab.atlas_h:
                return None, 0
            placed[(ci, fn)] = (x, y, iw, ih)
            used += iw * ih
            x += iw + pad
            row_h = max(row_h, ih)
        return placed, used

    lo, hi = 0.2, 16.0
    best_p, best_a, best_s = None, 0, lo
    for _ in range(26):
        mid = 0.5 * (lo + hi)
        p, a = try_pack(mid)
        if p is not None:
            best_p, best_a, best_s = p, a, mid
            lo = mid
        else:
            hi = mid
    assert best_p is not None, f"UV pack failed for {ab.name}"
    for (ci, fn), rect in best_p.items():
        ab.cubes[ci].uv_faces[fn] = rect
    fill = 100.0 * best_a / (ab.atlas_w * ab.atlas_h)
    print(f"[UV PACK] {ab.name}: {ab.atlas_w}x{ab.atlas_h} scale={best_s:.3f} px/u fill={fill:.1f}% ({len(faces)} faces)")
    return fill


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
            d.use = (d.type == 'CUDA')
            if d.type == 'CUDA':
                cuda_ok = True
        scene.cycles.device = 'GPU' if cuda_ok else 'CPU'
    except Exception:
        scene.cycles.device = 'CPU'


# Calibrated linear palette combining Aegis-Nexus industrial steel/titanium/brass/cyan + Virex crimson bio-horror!
BASE_PALETTE: Dict[str, Tuple] = {
    # Industrial / Aegis-Nexus
    "heavy_slate":   ((0.125, 0.150, 0.185), 0.66, 0.44, (0, 0, 0), 0.0, 0.60, 0.0, 0.08),
    "scorched_slate":((0.055, 0.052, 0.056), 0.35, 0.72, (0, 0, 0), 0.0, 1.30, 0.0, 0.04),
    "melted_slag":   ((0.085, 0.068, 0.062), 0.42, 0.68, (0.35, 0.09, 0.02), 0.45, 1.80, 0.0, 0.05),
    "dark_steel":    ((0.220, 0.258, 0.305), 0.78, 0.36, (0, 0, 0), 0.0, 0.75, 0.0, 0.11),
    "titanium":      ((0.435, 0.492, 0.560), 0.84, 0.28, (0, 0, 0), 0.0, 0.65, 0.0, 0.14),
    "white_ceramic": ((0.690, 0.725, 0.760), 0.06, 0.32, (0, 0, 0), 0.0, 1.00, 0.0, 0.08),
    "cryo_steel":    ((0.285, 0.405, 0.495), 0.72, 0.30, (0, 0, 0), 0.0, 0.70, 1.2, 0.10),
    "brass":         ((0.720, 0.500, 0.185), 0.92, 0.24, (0, 0, 0), 0.0, 0.80, 0.0, 0.14),
    "copper_coil":   ((0.680, 0.300, 0.135), 0.88, 0.28, (0, 0, 0), 0.0, 0.70, 1.8, 0.10),
    "rubber":        ((0.052, 0.058, 0.068), 0.02, 0.74, (0, 0, 0), 0.0, 2.00, 1.4, 0.05),
    "hazard_yellow": ((0.880, 0.610, 0.055), 0.12, 0.36, (0, 0, 0), 0.0, 1.20, 0.0, 0.09),
    "hazard_orange": ((0.880, 0.270, 0.045), 0.12, 0.34, (0, 0, 0), 0.0, 1.20, 0.0, 0.08),
    "dark_glass":    ((0.032, 0.068, 0.095), 0.18, 0.08, (0, 0, 0), 0.0, 1.20, 0.0, 0.06),
    "frosted_glass": ((0.440, 0.780, 0.910), 0.04, 0.14, (0.06, 0.28, 0.38), 0.68, 0.80, 1.1, 0.12),
    # Emissive tech
    "plasma_cyan":   ((0.080, 0.780, 1.000), 0.00, 0.10, (0.10, 0.80, 1.00), 5.0, 0.8, 0.0, 0.0),
    "crystal_core":  ((0.380, 0.920, 1.000), 0.00, 0.06, (0.40, 0.92, 1.00), 6.0, 0.6, 0.0, 0.0),
    "crystal_outer": ((0.080, 0.720, 0.960), 0.15, 0.08, (0.10, 0.76, 0.98), 4.5, 0.7, 0.0, 0.0),
    "spark_amber":   ((1.000, 0.560, 0.060), 0.00, 0.14, (1.00, 0.58, 0.08), 5.6, 1.2, 0.0, 0.0),
    "data_teal":     ((0.050, 0.860, 0.680), 0.00, 0.14, (0.06, 0.88, 0.70), 4.2, 1.0, 0.0, 0.0),
    # Virex Bio-Systems mycelium / flesh / chitin / bone / glowing sacs!
    "mycelium_dark": ((0.115, 0.025, 0.048), 0.04, 0.62, (0, 0, 0), 0.0, 1.50, 2.2, 0.05),
    "flesh_crimson": ((0.310, 0.048, 0.072), 0.06, 0.42, (0, 0, 0), 0.0, 1.40, 1.8, 0.06),
    "flesh_raw":     ((0.460, 0.095, 0.125), 0.08, 0.34, (0.18, 0.02, 0.03), 0.55, 1.80, 0.0, 0.06),
    "chitin_dark":   ((0.185, 0.115, 0.135), 0.25, 0.32, (0, 0, 0), 0.0, 1.10, 1.4, 0.08),
    "bone_ivory":    ((0.680, 0.615, 0.495), 0.04, 0.48, (0, 0, 0), 0.0, 1.20, 0.0, 0.06),
    "spore_sac":     ((0.680, 0.085, 0.280), 0.02, 0.20, (0.85, 0.12, 0.32), 4.2, 1.3, 0.0, 0.0),
    "nerve_violet":  ((0.720, 0.140, 0.960), 0.00, 0.16, (0.76, 0.16, 1.00), 4.6, 1.1, 0.0, 0.0),
    "bio_crimson":   ((0.960, 0.085, 0.110), 0.00, 0.14, (1.00, 0.10, 0.12), 5.6, 0.9, 0.0, 0.0),
}


def make_materials(overrides: Optional[Dict[str, Tuple]] = None) -> Dict[str, bpy.types.Material]:
    specs = dict(BASE_PALETTE)
    if overrides:
        specs.update(overrides)
    mats = {}
    for name, (rgb, metal, rough, ergb, estr, nscale, wscale, edge_tint) in specs.items():
        mat = bpy.data.materials.new(name=f"mat_{name}")
        mat.use_nodes = True
        nt = mat.node_tree
        nt.nodes.clear()
        out = nt.nodes.new("ShaderNodeOutputMaterial")
        bsdf = nt.nodes.new("ShaderNodeBsdfPrincipled")
        nt.links.new(bsdf.outputs["BSDF"], out.inputs["Surface"])

        tc = nt.nodes.new("ShaderNodeTexCoord")
        noise = nt.nodes.new("ShaderNodeTexNoise")
        noise.inputs["Scale"].default_value = nscale
        noise.inputs["Detail"].default_value = 6.0
        noise.inputs["Roughness"].default_value = 0.64
        nt.links.new(tc.outputs["Object"], noise.inputs["Vector"])

        mix_col = nt.nodes.new("ShaderNodeMix")
        mix_col.data_type = 'RGBA'
        mix_col.inputs["A"].default_value = (max(0, rgb[0] * 0.70), max(0, rgb[1] * 0.70), max(0, rgb[2] * 0.70), 1.0)
        mix_col.inputs["B"].default_value = (
            min(1, rgb[0] * 1.18 + edge_tint * 0.30),
            min(1, rgb[1] * 1.18 + edge_tint * 0.30),
            min(1, rgb[2] * 1.18 + edge_tint * 0.34),
            1.0,
        )
        nt.links.new(noise.outputs["Fac"], mix_col.inputs["Factor"])
        color_out = mix_col.outputs["Result"]

        if wscale > 0.0:
            wave = nt.nodes.new("ShaderNodeTexWave")
            wave.wave_type = 'BANDS'
            wave.bands_direction = 'DIAGONAL' if "mycel" in name or "flesh" in name else 'Z'
            wave.inputs["Scale"].default_value = wscale
            wave.inputs["Distortion"].default_value = 2.4 if "mycel" in name or "flesh" in name else 0.35
            nt.links.new(tc.outputs["Object"], wave.inputs["Vector"])
            ramp = nt.nodes.new("ShaderNodeValToRGB")
            ramp.color_ramp.elements[0].position = 0.22
            ramp.color_ramp.elements[0].color = (0.48, 0.44, 0.48, 1.0)
            ramp.color_ramp.elements[1].position = 0.78
            ramp.color_ramp.elements[1].color = (1.0, 1.0, 1.0, 1.0)
            nt.links.new(wave.outputs["Fac"], ramp.inputs["Fac"])
            wmix = nt.nodes.new("ShaderNodeMix")
            wmix.data_type = 'RGBA'
            wmix.blend_type = 'MULTIPLY'
            wmix.inputs["Factor"].default_value = 0.40
            nt.links.new(color_out, wmix.inputs["A"])
            nt.links.new(ramp.outputs["Color"], wmix.inputs["B"])
            color_out = wmix.outputs["Result"]

        nt.links.new(color_out, bsdf.inputs["Base Color"])
        bsdf.inputs["Metallic"].default_value = metal
        mr = nt.nodes.new("ShaderNodeMapRange")
        mr.inputs["To Min"].default_value = max(0.04, rough - 0.08)
        mr.inputs["To Max"].default_value = min(0.95, rough + 0.09)
        nt.links.new(noise.outputs["Fac"], mr.inputs["Value"])
        nt.links.new(mr.outputs["Result"], bsdf.inputs["Roughness"])

        if estr <= 0.0:
            bump = nt.nodes.new("ShaderNodeBump")
            bump.inputs["Strength"].default_value = 0.10 if "flesh" in name or "mycel" in name else 0.07
            bump.inputs["Distance"].default_value = 0.14
            nt.links.new(noise.outputs["Fac"], bump.inputs["Height"])
            nt.links.new(bump.outputs["Normal"], bsdf.inputs["Normal"])

        if estr > 0.0:
            bsdf.inputs["Emission Color"].default_value = (ergb[0], ergb[1], ergb[2], 1.0)
            bsdf.inputs["Emission Strength"].default_value = estr
        else:
            bsdf.inputs["Emission Strength"].default_value = 0.0
        mats[name] = mat
    return mats


def build_blender_mesh(ab: AssetBuilder, mats: Dict[str, bpy.types.Material],
                       obj_name: Optional[str] = None, pose_overrides=None,
                       offset_bl=(0.0, 0.0, 0.0)) -> bpy.types.Object:
    mat_list = list(mats.keys())
    mat_idx = {k: i for i, k in enumerate(mat_list)}
    verts, faces, fmats, fuvs = [], [], [], []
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
        bv = len(verts)
        gc = ab.cube_corners_world(c, pose_overrides=pose_overrides)
        for p in gc:
            bx, by, bz = geo_to_bl((float(p[0]), float(p[1]), float(p[2])))
            verts.append((bx + ox, by + oy, bz + oz))
        mi = mat_idx[c.mat]
        for fn, idxs, uvc in quad_defs:
            ux, uy, uw, uh = c.uv_faces[fn]
            faces.append([bv + i for i in idxs])
            fmats.append(mi)
            u0, u1 = ux / ab.atlas_w, (ux + uw) / ab.atlas_w
            v0, v1 = 1.0 - (uy / ab.atlas_h), 1.0 - ((uy + uh) / ab.atlas_h)
            fuvs.append([(u0 if cu == 0 else u1, v0 if cv == 0 else v1) for cu, cv in uvc])

    nm = obj_name or ab.name
    mesh = bpy.data.meshes.new(f"{nm}_mesh")
    mesh.from_pydata(verts, [], faces)
    mesh.update()
    for mn in mat_list:
        mesh.materials.append(mats[mn])
    uvl = mesh.uv_layers.new(name="UVMap")
    for pi, poly in enumerate(mesh.polygons):
        poly.material_index = fmats[pi]
        poly.use_smooth = False
        for k, li in enumerate(poly.loop_indices):
            uvl.data[li].uv = fuvs[pi][k]
    obj = bpy.data.objects.new(nm, mesh)
    bpy.context.collection.objects.link(obj)
    return obj


def _safe_save_png(arr_rgba: np.ndarray, target_path: str, tag: str, w: int, h: int):
    os.makedirs(os.path.dirname(target_path), exist_ok=True)
    tmp_p = os.path.join(os.environ.get("TEMP", r"C:\Windows\Temp"), f"bnx8_{tag}_{os.path.basename(target_path)}")
    im = bpy.data.images.new(tag, w, h, alpha=True)
    im.colorspace_settings.name = 'Non-Color'
    im.pixels.foreach_set(arr_rgba.ravel())
    im.filepath_raw = tmp_p
    im.file_format = 'PNG'
    im.save()
    bpy.data.images.remove(im)
    for _ in range(8):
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


def bake_textures(obj: bpy.types.Object, mats: Dict[str, bpy.types.Material],
                  out_tex: str, out_glow: str, atlas_w: int, atlas_h: int):
    bpy.ops.object.select_all(action='DESELECT')
    obj.select_set(True)
    bpy.context.view_layer.objects.active = obj
    scene = bpy.context.scene
    scene.render.bake.margin = 1
    scene.render.bake.use_clear = True
    scene.render.bake.use_selected_to_active = False

    def attach(img):
        nodes = []
        for m in mats.values():
            nt = m.node_tree
            t = nt.nodes.new("ShaderNodeTexImage")
            t.name = "__BAKE_TARGET__"
            t.image = img
            for n in nt.nodes:
                n.select = False
            t.select = True
            nt.nodes.active = t
            nodes.append((nt, t))
        return nodes

    def detach(nodes):
        for nt, t in nodes:
            if t.name in nt.nodes:
                nt.nodes.remove(t)

    img_col = bpy.data.images.new("b_col", atlas_w, atlas_h, alpha=True, float_buffer=True)
    img_col.colorspace_settings.name = 'Non-Color'
    tn = attach(img_col)
    scene.cycles.samples = 16
    scene.render.bake.use_pass_direct = False
    scene.render.bake.use_pass_indirect = False
    scene.render.bake.use_pass_color = True
    bpy.ops.object.bake(type='DIFFUSE')
    col_arr = np.array(img_col.pixels[:], dtype=np.float32).reshape((atlas_h, atlas_w, 4))
    detach(tn)

    img_ao = bpy.data.images.new("b_ao", atlas_w, atlas_h, alpha=True, float_buffer=True)
    tn = attach(img_ao)
    scene.cycles.samples = 16
    if scene.world is None:
        scene.world = bpy.data.worlds.new("bw")
    scene.world.use_nodes = True
    bpy.ops.object.bake(type='AO')
    ao_arr = np.array(img_ao.pixels[:], dtype=np.float32).reshape((atlas_h, atlas_w, 4))
    detach(tn)

    img_em = bpy.data.images.new("b_em", atlas_w, atlas_h, alpha=True, float_buffer=True)
    tn = attach(img_em)
    scene.cycles.samples = 8
    bpy.ops.object.bake(type='EMIT')
    em_arr = np.array(img_em.pixels[:], dtype=np.float32).reshape((atlas_h, atlas_w, 4))
    detach(tn)

    def l2s(x):
        x = np.clip(x, 0.0, 1.0)
        return np.where(x <= 0.0031308, x * 12.92, 1.055 * np.power(np.maximum(x, 1e-8), 1.0 / 2.4) - 0.055)

    alpha = (col_arr[..., 3] > 0.01).astype(np.float32)
    ao_f = 0.66 + 0.34 * np.clip(ao_arr[..., 0], 0.0, 1.0)
    em_lum = np.max(em_arr[..., :3], axis=-1)
    is_em = (em_lum > 0.85).astype(np.float32)

    final_lin = col_arr[..., :3] * ao_f[..., None]
    em_norm = em_arr[..., :3] / np.maximum(em_lum[..., None], 1.0)
    final_lin = np.where(is_em[..., None] > 0.5, np.clip(em_norm * 0.92, 0.0, 1.0), final_lin)

    pad_a = np.pad(alpha, 1, mode='constant', constant_values=0.0)
    edge = (alpha > 0.5) & ((pad_a[:-2, 1:-1] < 0.5) | (pad_a[2:, 1:-1] < 0.5) | (pad_a[1:-1, :-2] < 0.5) | (pad_a[1:-1, 2:] < 0.5))
    final_lin = np.clip(final_lin * np.where(edge & (is_em < 0.5), 1.15, 1.0)[..., None], 0.0, 1.0)

    out_rgba = np.zeros((atlas_h, atlas_w, 4), dtype=np.float32)
    out_rgba[..., :3] = l2s(final_lin)
    out_rgba[..., 3] = alpha
    _safe_save_png(out_rgba, out_tex, "tex", atlas_w, atlas_h)

    glow_rgba = np.zeros((atlas_h, atlas_w, 4), dtype=np.float32)
    glow_rgba[..., :3] = l2s(np.where(is_em[..., None] > 0.5, np.clip(em_arr[..., :3] / 5.4, 0.0, 1.0), 0.0))
    glow_rgba[..., 3] = is_em * alpha
    _safe_save_png(glow_rgba, out_glow, "glow", atlas_w, atlas_h)

    print(f"[BAKE] {os.path.basename(out_tex)} fill={100.0*alpha.sum()/(atlas_w*atlas_h):.1f}% emit_px={int(is_em.sum())}")
    for im in (img_col, img_ao, img_em):
        bpy.data.images.remove(im)


def apply_baked_preview_material(obj: bpy.types.Object, tex_path: str, glow_path: str, name: str):
    mat = bpy.data.materials.new(name=f"prev_{name}")
    mat.use_nodes = True
    nt = mat.node_tree
    nt.nodes.clear()
    out = nt.nodes.new("ShaderNodeOutputMaterial")
    bsdf = nt.nodes.new("ShaderNodeBsdfPrincipled")
    nt.links.new(bsdf.outputs["BSDF"], out.inputs["Surface"])

    t = nt.nodes.new("ShaderNodeTexImage")
    t.image = bpy.data.images.load(tex_path)
    t.interpolation = 'Closest'
    nt.links.new(t.outputs["Color"], bsdf.inputs["Base Color"])

    g = nt.nodes.new("ShaderNodeTexImage")
    g.image = bpy.data.images.load(glow_path)
    g.interpolation = 'Closest'
    nt.links.new(g.outputs["Color"], bsdf.inputs["Emission Color"])
    mul = nt.nodes.new("ShaderNodeMath")
    mul.operation = 'MULTIPLY'
    mul.inputs[1].default_value = 3.2
    nt.links.new(g.outputs["Alpha"], mul.inputs[0])
    nt.links.new(mul.outputs["Value"], bsdf.inputs["Emission Strength"])

    bsdf.inputs["Metallic"].default_value = 0.25
    bsdf.inputs["Roughness"].default_value = 0.38
    obj.data.materials.clear()
    obj.data.materials.append(mat)
    for p in obj.data.polygons:
        p.material_index = 0


def export_geo(ab: AssetBuilder, out_path: str, visible_bounds):
    cubes_by_bone: Dict[str, List[Dict]] = {k: [] for k in ab.bone_meta}
    for c in ab.cubes:
        cd: Dict = {
            "origin": [r3(v) for v in c.origin],
            "size": [r3(v) for v in c.size],
            "uv": {fn: {"uv": [int(r[0]), int(r[1])], "uv_size": [int(r[2]), int(r[3])]} for fn, r in c.uv_faces.items()},
        }
        if c.pivot is not None and c.rotation is not None and any(abs(a) > 1e-6 for a in c.rotation):
            cd["pivot"] = [r3(v) for v in c.pivot]
            cd["rotation"] = [r3(v) for v in c.rotation]
        if abs(c.inflate) > 1e-6:
            cd["inflate"] = r3(c.inflate)
        cubes_by_bone[c.bone].append(cd)

    bones_out = []
    for bn, meta in ab.bone_meta.items():
        bd: Dict = {"name": bn}
        if meta["parent"] is not None:
            bd["parent"] = meta["parent"]
        bd["pivot"] = meta["pivot"]
        if "rotation" in meta:
            bd["rotation"] = meta["rotation"]
        if cubes_by_bone[bn]:
            bd["cubes"] = cubes_by_bone[bn]
        bones_out.append(bd)

    bw, bh, bo = visible_bounds
    doc = {
        "format_version": "1.12.0",
        "minecraft:geometry": [{
            "description": {
                "identifier": f"geometry.basenexus.{ab.name}",
                "texture_width": ab.atlas_w,
                "texture_height": ab.atlas_h,
                "visible_bounds_width": bw,
                "visible_bounds_height": bh,
                "visible_bounds_offset": [bo[0], bo[1], bo[2]],
            },
            "bones": bones_out,
        }],
    }
    os.makedirs(os.path.dirname(out_path), exist_ok=True)
    with open(out_path, "w", encoding="utf-8") as f:
        json.dump(doc, f, indent=2)
    print(f"[EXPORT] {out_path} ({len(ab.cubes)} cubes, {len(bones_out)} bones)")


def export_anim(anims: Dict, out_path: str):
    os.makedirs(os.path.dirname(out_path), exist_ok=True)
    with open(out_path, "w", encoding="utf-8") as f:
        json.dump({"format_version": "1.8.0", "animations": anims}, f, indent=2)
    print(f"[EXPORT] {out_path} (clips={list(anims.keys())})")


def add_studio_lighting(scale: float = 1.0, bg_color=(0.022, 0.032, 0.048, 1.0)):
    scene = bpy.context.scene
    w = bpy.data.worlds.new("sw")
    scene.world = w
    w.use_nodes = True
    bg = w.node_tree.nodes.get("Background")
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
        lo.rotation_euler = (Vector(tgt) - Vector(loc)).to_track_quat('-Z', 'Y').to_euler()
        bpy.context.collection.objects.link(lo)

    s = scale
    tgt = (0.0, 0.0, 12.0 * s)
    area("key",  (-24 * s,  30 * s, 32 * s), tgt, 7200 * s * s, 20 * s, (1.00, 0.97, 0.93))
    area("fill", ( 26 * s,  24 * s, 20 * s), tgt, 3400 * s * s, 22 * s, (0.76, 0.89, 1.00))
    area("front",(  0 * s,  34 * s, 14 * s), tgt, 2600 * s * s, 18 * s, (0.90, 0.95, 1.00))
    area("rim",  ( 10 * s, -28 * s, 28 * s), tgt, 3800 * s * s, 14 * s, (0.58, 0.90, 1.00))


def render_tile(cam_o, cam_d, loc, tgt, lens, out_path, res_x=640, res_y=540, ortho_scale=None):
    scene = bpy.context.scene
    scene.render.resolution_x = res_x
    scene.render.resolution_y = res_y
    scene.render.resolution_percentage = 100
    scene.render.image_settings.file_format = 'PNG'
    cam_o.location = loc
    cam_o.rotation_euler = (Vector(tgt) - Vector(loc)).to_track_quat('-Z', 'Y').to_euler()
    if ortho_scale is not None:
        cam_d.type = 'ORTHO'
        cam_d.ortho_scale = ortho_scale
    else:
        cam_d.type = 'PERSP'
        cam_d.lens = lens
    scene.render.filepath = out_path
    bpy.ops.render.render(write_still=True)


def stitch_grid(tile_paths: List[str], cols: int, rows: int, tw: int, th: int, out_path: str):
    W, H = cols * tw, rows * th
    sheet = np.zeros((H, W, 4), dtype=np.float32)
    for idx, p in enumerate(tile_paths):
        r, c = divmod(idx, cols)
        im = bpy.data.images.load(p)
        arr = np.array(im.pixels[:], dtype=np.float32).reshape((th, tw, 4))
        bpy.data.images.remove(im)
        y0 = (rows - 1 - r) * th
        x0 = c * tw
        sheet[y0:y0 + th, x0:x0 + tw] = arr
    for r in range(1, rows):
        y = r * th
        sheet[y - 2:y + 2, :, :3] = (0.14, 0.64, 0.82)
        sheet[y - 2:y + 2, :, 3] = 1.0
    for c in range(1, cols):
        x = c * tw
        sheet[:, x - 2:x + 2, :3] = (0.14, 0.64, 0.82)
        sheet[:, x - 2:x + 2, 3] = 1.0
    os.makedirs(os.path.dirname(out_path), exist_ok=True)
    im_s = bpy.data.images.new("sheet", W, H, alpha=True)
    im_s.pixels.foreach_set(sheet.ravel())
    im_s.filepath_raw = out_path
    im_s.file_format = 'PNG'
    im_s.save()
    bpy.data.images.remove(im_s)
    print(f"[SHEET] Saved {out_path} ({W}x{H})")
