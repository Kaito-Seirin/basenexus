"""BaseNexus v1.4 — 40 Genuine 3D Blender Cycles Studio Item Icon Renderer.

Works identically on:
  - Google Colab Pro L4 (Blender 4.3.2, OPTIX)
  - Local Windows workstation (Blender 5.3.1, CUDA / OPTIX / CPU fallback)

Strict Modrinth compliance: 100% genuine 3D geometry renders in Blender Cycles.
Zero AI image generation, zero fake 2D procedural drawings.

Usage:
  blender --background --python tools/colab/render_item_icons.py -- \
      --out-dir src/main/resources/assets/basenexus/textures/item \
      --contact-sheet /path/to/icons_contact_sheet.png \
      --samples 32 --render-size 256 --final-size 128
"""

from __future__ import annotations

import argparse
import math
import os
import sys
import time
from pathlib import Path

import bmesh
import bpy
import numpy as np
from mathutils import Euler, Matrix, Vector


# ---------------------------------------------------------------------------
# Color Palette (BaseNexus Industrial Sci-Fi)
# ---------------------------------------------------------------------------
PAL = {
    "titanium_dark": (0.24, 0.30, 0.38, 1.0),
    "titanium_mid": (0.44, 0.51, 0.60, 1.0),
    "titanium_light": (0.72, 0.79, 0.87, 1.0),
    "gunmetal": (0.14, 0.17, 0.22, 1.0),
    "obsidian": (0.09, 0.11, 0.15, 1.0),
    "brass": (0.86, 0.60, 0.24, 1.0),
    "copper": (0.84, 0.42, 0.20, 1.0),
    "gold": (0.98, 0.78, 0.24, 1.0),
    "olive": (0.28, 0.36, 0.24, 1.0),
    "frost_white": (0.86, 0.92, 0.98, 1.0),
    "rubber": (0.13, 0.15, 0.17, 1.0),
    "glass_tint": (0.68, 0.92, 1.00, 1.0),
    # Rich saturated emissive accents (calibrated for AgX without whiteout)
    "cyan": (0.00, 0.78, 1.00, 1.0),
    "ice_blue": (0.24, 0.72, 1.00, 1.0),
    "blueprint": (0.05, 0.38, 0.98, 1.0),
    "teal": (0.02, 0.82, 0.62, 1.0),
    "emerald": (0.04, 0.86, 0.32, 1.0),
    "bio_lime": (0.22, 0.92, 0.10, 1.0),
    "amber": (1.00, 0.52, 0.02, 1.0),
    "orange": (1.00, 0.26, 0.02, 1.0),
    "crimson": (1.00, 0.06, 0.12, 1.0),
    "violet": (0.62, 0.08, 1.00, 1.0),
    "magenta": (0.94, 0.06, 0.74, 1.0),
    "white_hot": (0.85, 0.96, 1.00, 1.0),
    "hazard_yellow": (0.98, 0.72, 0.02, 1.0),
}


# ---------------------------------------------------------------------------
# Blender Version-Safe Helpers
# ---------------------------------------------------------------------------
def parse_args() -> argparse.Namespace:
    argv = sys.argv
    if "--" in argv:
        argv = argv[argv.index("--") + 1 :]
    else:
        argv = []
    parser = argparse.ArgumentParser(description="Render 40 BaseNexus 3D item icons.")
    parser.add_argument("--out-dir", required=True, help="Output directory for 128x128 RGBA PNGs")
    parser.add_argument("--contact-sheet", default="", help="Optional path for contact sheet PNG")
    parser.add_argument("--samples", type=int, default=28, help="Cycles samples per icon")
    parser.add_argument("--render-size", type=int, default=256, help="Internal supersampled render size")
    parser.add_argument("--final-size", type=int, default=128, help="Final output icon resolution")
    parser.add_argument("--only", default="", help="Comma-separated subset of icon names")
    parser.add_argument("--device", default="AUTO", choices=["AUTO", "OPTIX", "CUDA", "CPU"])
    return parser.parse_args(argv)


def clear_scene() -> None:
    bpy.ops.wm.read_factory_settings(use_empty=True)


def set_bsdf_input(bsdf, names: tuple[str, ...], value) -> None:
    for name in names:
        sock = bsdf.inputs.get(name)
        if sock is not None:
            sock.default_value = value
            return


def make_mat(
    name: str,
    color: tuple[float, float, float, float],
    metallic: float = 0.0,
    roughness: float = 0.35,
    emit: tuple[float, float, float, float] | None = None,
    emit_strength: float = 0.0,
    coat: float = 0.0,
    transmission: float = 0.0,
    alpha: float = 1.0,
    ior: float = 1.48,
) -> bpy.types.Material:
    mat = bpy.data.materials.get(name)
    if mat is not None:
        return mat
    mat = bpy.data.materials.new(name)
    if bpy.app.version < (5, 0):
        mat.use_nodes = True
    nt = mat.node_tree
    nt.nodes.clear()
    out = nt.nodes.new("ShaderNodeOutputMaterial")
    bsdf = nt.nodes.new("ShaderNodeBsdfPrincipled")
    set_bsdf_input(bsdf, ("Base Color",), color)
    set_bsdf_input(bsdf, ("Metallic",), metallic)
    set_bsdf_input(bsdf, ("Roughness",), roughness)
    set_bsdf_input(bsdf, ("IOR",), ior)
    set_bsdf_input(bsdf, ("Specular IOR Level", "Specular"), 0.58)
    if coat > 0.0:
        set_bsdf_input(bsdf, ("Coat Weight", "Clearcoat"), coat)
        set_bsdf_input(bsdf, ("Coat Roughness", "Clearcoat Roughness"), 0.12)
    if transmission > 0.0:
        set_bsdf_input(bsdf, ("Transmission Weight", "Transmission"), transmission)
    if alpha < 1.0:
        set_bsdf_input(bsdf, ("Alpha",), alpha)
    if emit is not None and emit_strength > 0.0:
        set_bsdf_input(bsdf, ("Emission Color", "Emission"), emit)
        set_bsdf_input(bsdf, ("Emission Strength",), emit_strength)
    nt.links.new(bsdf.outputs["BSDF"], out.inputs["Surface"])
    return mat


def m_metal(key: str, roughness: float = 0.28, metallic: float = 0.88, coat: float = 0.15) -> bpy.types.Material:
    return make_mat(f"mat_m_{key}_{int(roughness*100)}", PAL[key], metallic=metallic, roughness=roughness, coat=coat)


def m_matte(key: str, roughness: float = 0.62, metallic: float = 0.08) -> bpy.types.Material:
    return make_mat(f"mat_d_{key}_{int(roughness*100)}", PAL[key], metallic=metallic, roughness=roughness)


def m_glow(key: str, strength: float = 2.4, base_mix: float = 0.95) -> bpy.types.Material:
    c = PAL[key]
    # Calibrate strength into AgX sweet spot so colors stay deeply saturated instead of blowing to white
    cal = max(1.15, min(3.4, strength * 0.28))
    if key == "white_hot":
        cal = 3.6
    bc = (c[0] * base_mix, c[1] * base_mix, c[2] * base_mix, 1.0)
    return make_mat(f"mat_g_{key}_{int(strength*10)}", bc, metallic=0.08, roughness=0.18, emit=c, emit_strength=cal)


def m_glass(key: str = "glass_tint") -> bpy.types.Material:
    return make_mat(
        f"mat_glass_{key}",
        PAL[key],
        metallic=0.0,
        roughness=0.06,
        transmission=0.88,
        alpha=0.38,
        ior=1.52,
        coat=0.6,
    )


def configure_cycles(scene: bpy.types.Scene, samples: int, render_size: int, device_pref: str) -> str:
    scene.render.engine = "CYCLES"
    scene.cycles.samples = samples
    scene.cycles.use_adaptive_sampling = True
    scene.cycles.adaptive_threshold = 0.025
    scene.cycles.max_bounces = 6
    scene.cycles.diffuse_bounces = 2
    scene.cycles.glossy_bounces = 3
    scene.cycles.transmission_bounces = 4
    scene.cycles.transparent_max_bounces = 4
    scene.cycles.sample_clamp_indirect = 8.0

    chosen = "CPU"
    prefs = bpy.context.preferences.addons["cycles"].preferences
    order = ["OPTIX", "CUDA"] if device_pref == "AUTO" else ([device_pref] if device_pref != "CPU" else [])
    for backend in order:
        try:
            prefs.compute_device_type = backend
            if hasattr(prefs, "refresh_devices"):
                prefs.refresh_devices()
            else:
                prefs.get_devices()
            gpu_devs = [d for d in prefs.devices if d.type == backend]
            if gpu_devs:
                for d in prefs.devices:
                    d.use = d.type == backend
                scene.cycles.device = "GPU"
                chosen = backend
                break
        except Exception:
            continue
    if chosen == "CPU":
        scene.cycles.device = "CPU"

    # Denoising (safe across Blender 4.3 & 5.3)
    scene.cycles.use_denoising = True
    try:
        scene.cycles.denoiser = "OPENIMAGEDENOISE"
        if hasattr(scene.cycles, "denoising_input_passes"):
            scene.cycles.denoising_input_passes = "RGB_ALBEDO_NORMAL"
    except Exception:
        scene.cycles.use_denoising = False

    # Resolution & transparent RGBA
    scene.render.resolution_x = render_size
    scene.render.resolution_y = render_size
    scene.render.resolution_percentage = 100
    scene.render.film_transparent = True
    scene.render.image_settings.file_format = "PNG"
    scene.render.image_settings.color_mode = "RGBA"
    scene.render.image_settings.color_depth = "8"

    # Color management — AgX calibrated for rich saturated sci-fi metals & emissives
    try:
        scene.view_settings.view_transform = "AgX"
        try:
            scene.view_settings.look = "AgX - Punchy"
        except Exception:
            try:
                scene.view_settings.look = "AgX - Medium High Contrast"
            except Exception:
                scene.view_settings.look = "None"
    except Exception:
        scene.view_settings.view_transform = "Filmic"
    scene.view_settings.exposure = -0.25
    return chosen


def setup_studio(scene: bpy.types.Scene) -> tuple[bpy.types.Object, bpy.types.Object]:
    # Balanced cool-slate studio world so dark brushed titanium reflects crisp metallic sheen
    world = bpy.data.worlds.new("StudioWorld")
    scene.world = world
    if bpy.app.version < (5, 0):
        world.use_nodes = True
    bg = world.node_tree.nodes.get("Background")
    if bg:
        bg.inputs["Color"].default_value = (0.20, 0.25, 0.34, 1.0)
        bg.inputs["Strength"].default_value = 1.25

    # Camera target
    cam_data = bpy.data.cameras.new("Cam")
    cam_data.lens = 68.0
    cam_data.clip_start = 0.05
    cam_data.clip_end = 50.0
    cam = bpy.data.objects.new("Cam", cam_data)
    scene.collection.objects.link(cam)
    scene.camera = cam

    # 3-point crisp studio softboxes + top rim
    def add_area(name: str, loc: tuple[float, float, float], power: float, size: float, color: tuple[float, float, float]):
        ld = bpy.data.lights.new(name, type="AREA")
        ld.energy = power
        ld.size = size
        ld.color = color
        lo = bpy.data.objects.new(name, ld)
        lo.location = loc
        direction = Vector((0.0, 0.0, 0.0)) - Vector(loc)
        lo.rotation_euler = direction.to_track_quat("-Z", "Y").to_euler()
        scene.collection.objects.link(lo)
        return lo

    add_area("Key", (3.2, -3.4, 3.8), 115.0, 2.8, (1.00, 0.97, 0.93))
    add_area("Fill", (-3.8, -2.5, 1.4), 52.0, 3.6, (0.68, 0.84, 1.00))
    add_area("Rim", (-1.8, 3.8, 2.8), 95.0, 2.4, (0.72, 0.92, 1.00))
    add_area("RimRight", (3.2, 2.8, 1.0), 48.0, 2.0, (1.00, 0.82, 0.62))

    # Root empty for item geometry
    root = bpy.data.objects.new("ItemRoot", None)
    scene.collection.objects.link(root)
    return cam, root


def set_camera_for_mode(cam: bpy.types.Object, mode: str, root: bpy.types.Object | None = None) -> None:
    if mode == "tile":
        cam.data.lens = 82.0
        view_dir = Vector((0.0, -1.0, 0.03)).normalized()
        fill = 0.94
    elif mode == "handheld":
        cam.data.lens = 64.0
        view_dir = Vector((0.18, -1.0, 0.14)).normalized()
        fill = 0.96
    else:
        cam.data.lens = 64.0
        view_dir = Vector((0.55, -0.82, 0.50)).normalized()
        fill = 0.95

    # Compute exact projected bounding box of ItemRoot children for tight uniform framing
    pts: list[Vector] = []
    if root is not None:
        bpy.context.view_layer.update()
        for obj in root.children:
            if obj.type != "MESH":
                continue
            mw = obj.matrix_world
            for corner in obj.bound_box:
                pts.append(mw @ Vector(corner))

    if not pts:
        target = Vector((0.0, 0.0, 0.0))
        dist = 3.6
    else:
        mn = Vector((min(p.x for p in pts), min(p.y for p in pts), min(p.z for p in pts)))
        mx = Vector((max(p.x for p in pts), max(p.y for p in pts), max(p.z for p in pts)))
        target = (mn + mx) * 0.5
        rot = (-view_dir).to_track_quat("-Z", "Y").to_matrix()
        inv_rot = rot.transposed()
        fov = 2.0 * math.atan((cam.data.sensor_width * 0.5) / cam.data.lens)
        tan_half = math.tan(fov * 0.5)
        dist = 1.8
        for p in pts:
            lp = inv_rot @ (p - target)
            span_xy = max(abs(lp.x), abs(lp.y))
            need = span_xy / (tan_half * fill) + lp.z
            if need > dist:
                dist = need

    loc = target + view_dir * dist
    cam.location = loc
    cam.rotation_euler = (target - loc).to_track_quat("-Z", "Y").to_euler()


def clear_root(root: bpy.types.Object) -> None:
    for obj in list(bpy.data.objects):
        if obj.parent == root:
            data = obj.data
            bpy.data.objects.remove(obj, do_unlink=True)
            if data and getattr(data, "users", 0) == 0:
                if isinstance(data, bpy.types.Mesh):
                    bpy.data.meshes.remove(data)
                elif isinstance(data, bpy.types.Curve):
                    bpy.data.curves.remove(data)


# ---------------------------------------------------------------------------
# Geometry Primitives (clean bevelled industrial parts)
# ---------------------------------------------------------------------------
def _attach(obj: bpy.types.Object, root: bpy.types.Object, mat: bpy.types.Material | None = None) -> bpy.types.Object:
    bpy.context.scene.collection.objects.link(obj)
    obj.parent = root
    if mat is not None:
        if obj.data.materials:
            obj.data.materials[0] = mat
        else:
            obj.data.materials.append(mat)
    return obj


def add_box(
    root: bpy.types.Object,
    size: tuple[float, float, float],
    loc: tuple[float, float, float] = (0, 0, 0),
    rot_deg: tuple[float, float, float] = (0, 0, 0),
    mat: bpy.types.Material | None = None,
    bevel: float = 0.03,
    segments: int = 2,
) -> bpy.types.Object:
    bm = bmesh.new()
    bmesh.ops.create_cube(bm, size=1.0, matrix=Matrix.Diagonal((size[0], size[1], size[2], 1.0)))
    if bevel > 0.0:
        bmesh.ops.bevel(bm, geom=bm.edges[:], offset=bevel, segments=segments, affect="EDGES", clamp_overlap=True)
    mesh = bpy.data.meshes.new("Box")
    bm.to_mesh(mesh)
    bm.free()
    for p in mesh.polygons:
        p.use_smooth = bevel > 0.0 and segments >= 2
    obj = bpy.data.objects.new("Box", mesh)
    obj.location = loc
    obj.rotation_euler = tuple(math.radians(a) for a in rot_deg)
    return _attach(obj, root, mat)


def add_cyl(
    root: bpy.types.Object,
    radius: float,
    depth: float,
    loc: tuple[float, float, float] = (0, 0, 0),
    rot_deg: tuple[float, float, float] = (0, 0, 0),
    mat: bpy.types.Material | None = None,
    verts: int = 28,
    bevel: float = 0.02,
    r2: float | None = None,
) -> bpy.types.Object:
    bm = bmesh.new()
    radius2 = radius if r2 is None else r2
    bmesh.ops.create_cone(
        bm,
        cap_ends=True,
        cap_tris=False,
        segments=verts,
        radius1=radius,
        radius2=radius2,
        depth=depth,
    )
    if bevel > 0.0:
        cap_edges = [e for e in bm.edges if len(e.link_faces) == 2 and abs(e.verts[0].co.z - e.verts[1].co.z) < 1e-4]
        if cap_edges:
            bmesh.ops.bevel(bm, geom=cap_edges, offset=bevel, segments=2, affect="EDGES", clamp_overlap=True)
    mesh = bpy.data.meshes.new("Cyl")
    bm.to_mesh(mesh)
    bm.free()
    for p in mesh.polygons:
        p.use_smooth = True
    obj = bpy.data.objects.new("Cyl", mesh)
    obj.location = loc
    obj.rotation_euler = tuple(math.radians(a) for a in rot_deg)
    return _attach(obj, root, mat)


def add_torus(
    root: bpy.types.Object,
    major_r: float,
    minor_r: float,
    loc: tuple[float, float, float] = (0, 0, 0),
    rot_deg: tuple[float, float, float] = (0, 0, 0),
    mat: bpy.types.Material | None = None,
    maj_seg: int = 36,
    min_seg: int = 16,
    arc_deg: float = 360.0,
) -> bpy.types.Object:
    bm = bmesh.new()
    full = arc_deg >= 359.5
    steps = maj_seg if full else max(4, maj_seg)
    rings = []
    for i in range(steps if full else steps + 1):
        t = (i / maj_seg) * 2.0 * math.pi if full else math.radians(arc_deg * (i / steps))
        ct, st = math.cos(t), math.sin(t)
        ring = []
        for j in range(min_seg):
            p = (j / min_seg) * 2.0 * math.pi
            cp, sp = math.cos(p), math.sin(p)
            r = major_r + minor_r * cp
            ring.append(bm.verts.new((r * ct, r * st, minor_r * sp)))
        rings.append(ring)
    count = steps if full else steps
    for i in range(count):
        r1 = rings[i]
        r2 = rings[(i + 1) % len(rings)]
        for j in range(min_seg):
            jn = (j + 1) % min_seg
            bm.faces.new((r1[j], r2[j], r2[jn], r1[jn]))
    if not full:
        bm.faces.new(list(reversed(rings[0])))
        bm.faces.new(rings[-1])
    bmesh.ops.recalc_face_normals(bm, faces=bm.faces[:])
    mesh = bpy.data.meshes.new("Torus")
    bm.to_mesh(mesh)
    bm.free()
    for p in mesh.polygons:
        p.use_smooth = True
    obj = bpy.data.objects.new("Torus", mesh)
    obj.location = loc
    obj.rotation_euler = tuple(math.radians(a) for a in rot_deg)
    return _attach(obj, root, mat)


def add_sphere(
    root: bpy.types.Object,
    radius: float,
    loc: tuple[float, float, float] = (0, 0, 0),
    scale: tuple[float, float, float] = (1, 1, 1),
    mat: bpy.types.Material | None = None,
    subdiv: int = 3,
    ico: bool = False,
) -> bpy.types.Object:
    bm = bmesh.new()
    if ico:
        bmesh.ops.create_icosphere(bm, subdivisions=subdiv, radius=radius)
    else:
        bmesh.ops.create_uvsphere(bm, u_segments=28, v_segments=18, radius=radius)
    mesh = bpy.data.meshes.new("Sphere")
    bm.to_mesh(mesh)
    bm.free()
    for p in mesh.polygons:
        p.use_smooth = not ico
    obj = bpy.data.objects.new("Sphere", mesh)
    obj.location = loc
    obj.scale = scale
    return _attach(obj, root, mat)


def add_poly_prism(
    root: bpy.types.Object,
    points_2d: list[tuple[float, float]],
    depth: float,
    loc: tuple[float, float, float] = (0, 0, 0),
    rot_deg: tuple[float, float, float] = (0, 0, 0),
    mat: bpy.types.Material | None = None,
    bevel: float = 0.015,
) -> bpy.types.Object:
    """Extrude a 2D polygon in XZ plane along Y (-depth/2 .. +depth/2)."""
    bm = bmesh.new()
    front = [bm.verts.new((x, -depth * 0.5, z)) for (x, z) in points_2d]
    back = [bm.verts.new((x, depth * 0.5, z)) for (x, z) in points_2d]
    n = len(points_2d)
    bm.faces.new(front)
    bm.faces.new(list(reversed(back)))
    for i in range(n):
        j = (i + 1) % n
        bm.faces.new((front[i], front[j], back[j], back[i]))
    bmesh.ops.recalc_face_normals(bm, faces=bm.faces[:])
    if bevel > 0.0:
        bmesh.ops.bevel(bm, geom=bm.edges[:], offset=bevel, segments=2, affect="EDGES", clamp_overlap=True)
    mesh = bpy.data.meshes.new("Prism")
    bm.to_mesh(mesh)
    bm.free()
    obj = bpy.data.objects.new("Prism", mesh)
    obj.location = loc
    obj.rotation_euler = tuple(math.radians(a) for a in rot_deg)
    return _attach(obj, root, mat)


# ---------------------------------------------------------------------------
# Reusable Module & Upgrader Chassis (fills UV crop cleanly for 3D item models)
# ---------------------------------------------------------------------------
def build_module_housing(root: bpy.types.Object, accent_key: str, rim_key: str = "titanium_light") -> None:
    """Solid chamfered titanium module core tile sized to fill 128x128 & module_3d_base UV [2..14]."""
    dark = m_metal("gunmetal", 0.36, 0.85)
    body = m_metal("titanium_dark", 0.28, 0.88)
    rim = m_metal(rim_key, 0.22, 0.92)
    brass = m_metal("brass", 0.26, 0.94)
    glow = m_glow(accent_key, 6.5)

    # Full recessed solid backplate (prevents any hollow center in module_3d_base)
    add_box(root, (1.18, 0.18, 1.18), (0, 0.06, 0), mat=dark, bevel=0.05)
    # Beveled metallic outer armor frame (4 bars)
    add_box(root, (1.22, 0.22, 0.16), (0, -0.02, 0.54), mat=body, bevel=0.03)
    add_box(root, (1.22, 0.22, 0.16), (0, -0.02, -0.54), mat=body, bevel=0.03)
    add_box(root, (0.16, 0.22, 1.00), (-0.54, -0.02, 0), mat=body, bevel=0.03)
    add_box(root, (0.16, 0.22, 1.00), (0.54, -0.02, 0), mat=body, bevel=0.03)
    # Inner bright bevel trim rails
    for z in (0.44, -0.44):
        add_box(root, (0.94, 0.10, 0.035), (0, -0.09, z), mat=rim, bevel=0.008)
    for x in (-0.44, 0.44):
        add_box(root, (0.035, 0.10, 0.94), (x, -0.09, 0), mat=rim, bevel=0.008)
    # Subtle glowing perimeter edge strips
    for z in (0.48, -0.48):
        add_box(root, (0.48, 0.04, 0.028), (0, -0.11, z), mat=glow, bevel=0.005)
    for x in (-0.48, 0.48):
        add_box(root, (0.028, 0.04, 0.48), (x, -0.11, 0), mat=glow, bevel=0.005)
    # 4 corner brass hex bolts
    for sx in (-1, 1):
        for sz in (-1, 1):
            add_cyl(root, 0.055, 0.09, (sx * 0.49, -0.12, sz * 0.49), (90, 0, 0), mat=brass, verts=6, bevel=0.008)
    # Center recessed brushed plate
    add_box(root, (0.86, 0.06, 0.86), (0, -0.02, 0), mat=m_metal("obsidian", 0.34, 0.80), bevel=0.02)
    # Subtle horizontal cooling grooves on backplate
    for i in (-0.28, -0.14, 0.0, 0.14, 0.28):
        add_box(root, (0.78, 0.02, 0.035), (0, -0.055, i), mat=m_metal("titanium_dark", 0.40, 0.85), bevel=0.004)


def build_upgrader_tile(root: bpy.types.Object, tier: int, accent: str, accent2: str, metal_frame: str) -> None:
    """Quantum core matrix tile for core_upgrader_t1..t5 & core_reconstructor."""
    dark = m_metal("obsidian", 0.32, 0.86)
    frame = m_metal(metal_frame, 0.22, 0.94)
    sec = m_metal("titanium_light", 0.20, 0.94)
    glow = m_glow(accent, 9.0)
    glow2 = m_glow(accent2, 5.5)

    # Full solid backing plate for clean UV [1..15] mapping
    add_box(root, (1.20, 0.20, 1.20), (0, 0.06, 0), mat=dark, bevel=0.04)
    # Armored corner brackets
    for sx in (-1, 1):
        for sz in (-1, 1):
            add_box(root, (0.30, 0.22, 0.10), (sx * 0.42, -0.04, sz * 0.52), mat=frame, bevel=0.015)
            add_box(root, (0.10, 0.22, 0.30), (sx * 0.52, -0.04, sz * 0.42), mat=frame, bevel=0.015)
            add_cyl(root, 0.045, 0.08, (sx * 0.49, -0.14, sz * 0.49), (90, 0, 0), mat=m_metal("gold" if tier >= 3 else "brass", 0.24, 0.95), verts=6, bevel=0.006)
    # Outer containment ring
    add_torus(root, 0.44, 0.048, (0, -0.08, 0), (90, 0, 0), mat=frame, maj_seg=8 if tier in (3, 4) else 32)
    add_torus(root, 0.35, 0.025, (0, -0.11, 0), (90, 0, 0), mat=glow2, maj_seg=32)

    if tier == 0:
        # Reconstructor: interlocking repair arcs + faceted emerald crystal
        add_torus(root, 0.27, 0.040, (0, -0.13, 0), (90, 0, 20), mat=glow, maj_seg=24, arc_deg=135)
        add_torus(root, 0.27, 0.040, (0, -0.13, 0), (90, 0, 200), mat=glow, maj_seg=24, arc_deg=135)
        add_sphere(root, 0.16, (0, -0.14, 0), (0.85, 0.65, 1.15), mat=m_glow("white_hot", 10.0), subdiv=1, ico=True)
        add_box(root, (0.06, 0.08, 0.34), (0, -0.22, 0), mat=glow2, bevel=0.01)
        add_box(root, (0.34, 0.08, 0.06), (0, -0.22, 0), mat=glow2, bevel=0.01)
    else:
        # Radial spokes scaled by tier
        spoke_count = min(8, 2 + tier)
        for k in range(spoke_count):
            ang = k * (360.0 / spoke_count)
            rad = math.radians(ang)
            add_box(
                root,
                (0.06, 0.07, 0.20),
                (math.sin(rad) * 0.30, -0.10, math.cos(rad) * 0.30),
                (0, ang, 0),
                mat=sec if k % 2 == 0 else glow2,
                bevel=0.008,
            )
        # Central faceted reactor core
        add_sphere(root, 0.17 + tier * 0.012, (0, -0.15, 0), (1.0, 0.65, 1.0), mat=glow, subdiv=1, ico=True)
        if tier >= 4:
            add_torus(root, 0.29, 0.022, (0, -0.14, 0), (65, 35, 0), mat=glow, maj_seg=32)
        if tier >= 5:
            add_torus(root, 0.29, 0.022, (0, -0.14, 0), (65, -35, 0), mat=m_glow("gold", 9.0), maj_seg=32)
            add_sphere(root, 0.09, (0, -0.20, 0), (1, 0.8, 1), mat=m_glow("white_hot", 14.0), subdiv=1, ico=True)
        # Bottom tier indicator pips (1..5 crystal bars clearly readable even at 16x16!)
        span = 0.72
        for i in range(tier):
            x = 0.0 if tier == 1 else -span * 0.5 + i * (span / (tier - 1))
            w = 0.11 if tier <= 3 else 0.095
            add_box(root, (w, 0.06, 0.085), (x, -0.14, -0.49), mat=glow, bevel=0.01)


# ---------------------------------------------------------------------------
# All 40 Item Builders
# ---------------------------------------------------------------------------
def build_item(name: str, root: bpy.types.Object) -> str:
    """Populate geometry for `name` under `root`. Returns camera mode ('iso', 'tile', 'handheld')."""
    # --- 14 Modules (tile mode) ---
    if name == "module_energy":
        build_module_housing(root, "cyan")
        bolt = [(-0.08, 0.36), (0.16, 0.36), (0.04, 0.06), (0.22, 0.06), (-0.12, -0.38), (-0.02, -0.04), (-0.22, -0.04)]
        add_poly_prism(root, bolt, 0.14, (0, -0.13, 0), mat=m_glow("cyan", 10.5), bevel=0.012)
        return "tile"

    if name == "module_shield":
        build_module_housing(root, "ice_blue")
        shield_pts = [(0.0, 0.38), (0.30, 0.24), (0.26, -0.12), (0.0, -0.38), (-0.26, -0.12), (-0.30, 0.24)]
        add_poly_prism(root, shield_pts, 0.12, (0, -0.11, 0), mat=m_metal("titanium_light", 0.2, 0.9), bevel=0.018)
        inner = [(x * 0.72, z * 0.72) for x, z in shield_pts]
        add_poly_prism(root, inner, 0.10, (0, -0.15, 0), mat=m_glow("cyan", 9.0), bevel=0.012)
        add_box(root, (0.07, 0.07, 0.36), (0, -0.19, 0.0), mat=m_glow("white_hot", 10.0), bevel=0.01)
        return "tile"

    if name == "module_range":
        build_module_housing(root, "cyan")
        for r, t in ((0.34, 0.032), (0.22, 0.032), (0.10, 0.036)):
            add_torus(root, r, t, (0, -0.13, 0), (90, 0, 0), mat=m_glow("cyan" if r > 0.15 else "white_hot", 8.5), maj_seg=32)
        for ang in (0, 90, 180, 270):
            rad = math.radians(ang)
            add_box(root, (0.035, 0.05, 0.16), (math.sin(rad) * 0.36, -0.13, math.cos(rad) * 0.36), (0, ang, 0), mat=m_metal("brass", 0.25, 0.94), bevel=0.005)
        return "tile"

    if name == "module_overdrive":
        build_module_housing(root, "orange")
        for dz, col in ((0.14, "amber"), (-0.08, "orange")):
            chev = [(-0.28, dz - 0.16), (-0.28, dz - 0.04), (0.0, dz + 0.18), (0.28, dz - 0.04), (0.28, dz - 0.16), (0.0, dz + 0.06)]
            add_poly_prism(root, chev, 0.12, (0, -0.14, 0), mat=m_glow(col, 10.5), bevel=0.012)
        return "tile"

    if name == "module_cryo":
        build_module_housing(root, "ice_blue")
        for k in range(3):
            add_box(root, (0.065, 0.11, 0.72), (0, -0.14, 0), (0, k * 60.0, 0), mat=m_glow("ice_blue", 9.0), bevel=0.01)
            for s in (-1, 1):
                rad = math.radians(k * 60.0)
                bx, bz = s * math.sin(rad) * 0.22, s * math.cos(rad) * 0.22
                add_box(root, (0.18, 0.08, 0.04), (bx, -0.14, bz), (0, k * 60.0 + 35, 0), mat=m_glow("white_hot", 8.0), bevel=0.006)
        add_sphere(root, 0.11, (0, -0.17, 0), (1, 0.7, 1), mat=m_glow("white_hot", 11.0), subdiv=1, ico=True)
        return "tile"

    if name == "module_climate":
        build_module_housing(root, "amber")
        # Draw left (ice_blue) and right (amber) arcs flat in XZ plane facing camera (-Y)
        for side, col in ((-1, "ice_blue"), (1, "amber")):
            for step in range(9):
                ang = math.radians(-68 + step * 17)
                px = side * math.cos(ang) * 0.27
                pz = math.sin(ang) * 0.27
                tilt = side * (90 - math.degrees(ang))
                add_box(root, (0.085, 0.09, 0.105), (px, -0.14, pz), (0, -tilt, 0), mat=m_glow(col, 9.5), bevel=0.014)
        add_cyl(root, 0.13, 0.11, (0, -0.14, 0), (90, 0, 0), mat=m_metal("titanium_light", 0.22, 0.92), verts=20)
        add_box(root, (0.045, 0.13, 0.34), (0, -0.16, 0), (0, 28, 0), mat=m_glow("white_hot", 9.0), bevel=0.008)
        return "tile"

    if name == "module_drone_bay":
        build_module_housing(root, "amber")
        # Stylized quad-rotor drone silhouette
        add_box(root, (0.30, 0.10, 0.20), (0, -0.14, 0), mat=m_metal("titanium_light", 0.22, 0.92), bevel=0.02)
        add_sphere(root, 0.09, (0, -0.19, 0), (1.0, 0.6, 0.8), mat=m_glow("cyan", 11.0))
        for sx in (-1, 1):
            for sz in (-1, 1):
                add_box(root, (0.20, 0.05, 0.05), (sx * 0.18, -0.13, sz * 0.16), (0, sx * sz * 35, 0), mat=m_metal("titanium_mid", 0.26, 0.90), bevel=0.006)
                add_torus(root, 0.10, 0.022, (sx * 0.27, -0.15, sz * 0.24), (90, 0, 0), mat=m_glow("amber", 8.5), maj_seg=20)
        return "tile"

    if name == "module_nanorepair":
        build_module_housing(root, "emerald")
        add_box(root, (0.19, 0.13, 0.62), (0, -0.14, 0), mat=m_glow("emerald", 9.5), bevel=0.02)
        add_box(root, (0.62, 0.13, 0.19), (0, -0.14, 0), mat=m_glow("emerald", 9.5), bevel=0.02)
        for sx, sz in ((0.27, 0.27), (-0.27, -0.27)):
            add_sphere(root, 0.065, (sx, -0.15, sz), mat=m_glow("white_hot", 10.0), subdiv=1, ico=True)
        return "tile"

    if name == "module_emergency":
        build_module_housing(root, "crimson")
        # Hazard diamond + glowing beacon dome
        add_box(root, (0.48, 0.09, 0.48), (0, -0.10, 0), (0, 45, 0), mat=m_metal("hazard_yellow", 0.35, 0.25), bevel=0.015)
        add_box(root, (0.35, 0.11, 0.35), (0, -0.12, 0), (0, 45, 0), mat=m_metal("gunmetal", 0.32, 0.8), bevel=0.01)
        add_box(root, (0.08, 0.10, 0.24), (0, -0.17, 0.05), mat=m_glow("crimson", 12.0), bevel=0.012)
        add_sphere(root, 0.052, (0, -0.17, -0.14), mat=m_glow("crimson", 12.0))
        return "tile"

    if name == "module_auto_destruct":
        build_module_housing(root, "crimson")
        add_torus(root, 0.32, 0.045, (0, -0.11, 0), (90, 0, 0), mat=m_matte("hazard_yellow", 0.40, 0.15), maj_seg=8)
        add_cyl(root, 0.24, 0.18, (0, -0.15, 0), (90, 0, 0), mat=m_glow("crimson", 10.5), verts=28, bevel=0.03)
        add_torus(root, 0.14, 0.022, (0, -0.24, 0), (90, 0, 0), mat=m_glow("white_hot", 9.0), maj_seg=24)
        return "tile"

    if name == "module_backup_charge":
        build_module_housing(root, "emerald")
        for idx, (z, col) in enumerate(((-0.22, "emerald"), (0.0, "teal"), (0.22, "gold"))):
            add_box(root, (0.58, 0.11, 0.15), (0, -0.13, z), mat=m_metal("titanium_light", 0.24, 0.90), bevel=0.015)
            add_box(root, (0.48, 0.13, 0.095), (0, -0.15, z), mat=m_glow(col, 9.0), bevel=0.012)
        return "tile"

    if name == "module_wireless_charge":
        build_module_housing(root, "cyan")
        add_cyl(root, 0.08, 0.30, (0, -0.13, -0.22), (0, 0, 0), mat=m_metal("copper", 0.24, 0.94), verts=20)
        add_sphere(root, 0.10, (0, -0.15, -0.02), mat=m_glow("white_hot", 12.0))
        for r in (0.19, 0.30, 0.41):
            add_torus(root, r, 0.028, (0, -0.15, -0.02), (90, 0, 32), mat=m_glow("cyan", 9.5), maj_seg=24, arc_deg=116)
        return "tile"

    if name == "module_stealth":
        build_module_housing(root, "violet")
        # Faceted angular cloaking diamond/eye
        eye = [(-0.38, 0.0), (0.0, 0.24), (0.38, 0.0), (0.0, -0.24)]
        add_poly_prism(root, eye, 0.12, (0, -0.12, 0), mat=m_metal("obsidian", 0.22, 0.92), bevel=0.015)
        inner = [(-0.26, 0.0), (0.0, 0.15), (0.26, 0.0), (0.0, -0.15)]
        add_poly_prism(root, inner, 0.10, (0, -0.16, 0), mat=m_glow("violet", 10.0), bevel=0.01)
        add_box(root, (0.06, 0.09, 0.26), (0, -0.20, 0), (0, 20, 0), mat=m_glow("magenta", 11.0), bevel=0.008)
        return "tile"

    if name == "module_thorns":
        build_module_housing(root, "magenta")
        add_cyl(root, 0.16, 0.12, (0, -0.13, 0), (90, 0, 0), mat=m_glow("violet", 9.5), verts=8)
        for k in range(8):
            ang = k * 45.0
            rad = math.radians(ang)
            add_cyl(
                root,
                0.062,
                0.28,
                (math.sin(rad) * 0.26, -0.15, math.cos(rad) * 0.26),
                (0, ang, 0),
                mat=m_metal("titanium_light", 0.20, 0.95) if k % 2 == 0 else m_glow("cyan", 9.0),
                verts=6,
                bevel=0.005,
                r2=0.008,
            )
        return "tile"

    # --- 6 Core Upgraders / Reconstructor (tile mode) ---
    if name == "core_upgrader_t1":
        build_upgrader_tile(root, 1, "cyan", "ice_blue", "titanium_mid")
        return "tile"
    if name == "core_upgrader_t2":
        build_upgrader_tile(root, 2, "teal", "emerald", "titanium_dark")
        return "tile"
    if name == "core_upgrader_t3":
        build_upgrader_tile(root, 3, "amber", "gold", "brass")
        return "tile"
    if name == "core_upgrader_t4":
        build_upgrader_tile(root, 4, "violet", "magenta", "obsidian")
        return "tile"
    if name == "core_upgrader_t5":
        build_upgrader_tile(root, 5, "cyan", "gold", "titanium_light")
        return "tile"
    if name == "core_reconstructor":
        build_upgrader_tile(root, 0, "emerald", "cyan", "titanium_light")
        return "tile"

    # --- 4 Drone Cores (iso mode) ---
    if name.startswith("drone_core_"):
        role = name.replace("drone_core_", "")
        palette = {
            "builder": ("amber", "hazard_yellow", "titanium_dark"),
            "evacuator": ("crimson", "frost_white", "frost_white"),
            "logistics": ("orange", "copper", "titanium_mid"),
            "scout": ("cyan", "ice_blue", "obsidian"),
        }
        glow_k, accent_k, shell_k = palette[role]
        # Inner glowing AI brain sphere
        add_sphere(root, 0.34, (0, 0, 0), mat=m_glow(glow_k, 8.5), subdiv=2, ico=True)
        add_sphere(root, 0.24, (0, -0.14, 0.04), mat=m_glow("white_hot", 10.0))
        # Outer armored gimbal rings
        add_torus(root, 0.48, 0.072, (0, 0, 0), (90, 0, 0), mat=m_metal(shell_k, 0.24, 0.90), maj_seg=32)
        add_torus(root, 0.56, 0.050, (0, 0, 0), (0, 35, 0), mat=m_metal(accent_k, 0.26, 0.82), maj_seg=32)
        # Role-specific silhouette features
        if role == "builder":
            for sx in (-1, 1):
                add_box(root, (0.14, 0.26, 0.34), (sx * 0.58, -0.06, -0.12), (0, 0, sx * 18), mat=m_metal("brass", 0.26, 0.94), bevel=0.02)
                add_box(root, (0.08, 0.28, 0.14), (sx * 0.48, -0.22, -0.34), (0, 0, -sx * 24), mat=m_glow("amber", 8.0), bevel=0.012)
        elif role == "evacuator":
            add_cyl(root, 0.14, 0.22, (0, 0, 0.56), mat=m_glow("crimson", 11.0), verts=16)
            add_box(root, (0.14, 0.09, 0.44), (0.0, -0.44, 0.0), mat=m_matte("frost_white", 0.28), bevel=0.015)
            add_box(root, (0.44, 0.09, 0.14), (0.0, -0.44, 0.0), mat=m_matte("frost_white", 0.28), bevel=0.015)
        elif role == "logistics":
            for sx in (-1, 1):
                add_box(root, (0.24, 0.46, 0.42), (sx * 0.56, 0.0, 0.0), mat=m_metal("titanium_mid", 0.28, 0.88), bevel=0.03)
                add_box(root, (0.28, 0.12, 0.12), (sx * 0.56, -0.20, 0.0), mat=m_glow("orange", 8.5), bevel=0.01)
        elif role == "scout":
            for sx in (-1, 1):
                add_box(root, (0.08, 0.44, 0.54), (sx * 0.52, 0.10, 0.18), (-18, 0, sx * -22), mat=m_metal("titanium_light", 0.20, 0.94), bevel=0.015)
                add_cyl(root, 0.032, 0.46, (sx * 0.38, 0.18, 0.58), (0, 0, sx * -15), mat=m_glow("cyan", 8.0), verts=10)
        return "iso"

    # --- 13 Standalone Gadgets / Bio / Tools ---
    if name == "bio_containment_capsule":
        # Thick armored glass cylinder with translucent emerald fluid & suspended violet mycelium spores
        add_cyl(root, 0.38, 0.22, (0, 0, 0.56), mat=m_metal("titanium_mid", 0.24, 0.92), verts=28, bevel=0.03)
        add_cyl(root, 0.38, 0.22, (0, 0, -0.56), mat=m_metal("titanium_mid", 0.24, 0.92), verts=28, bevel=0.03)
        add_cyl(root, 0.24, 0.14, (0, 0, 0.72), mat=m_metal("brass", 0.22, 0.95), verts=12, bevel=0.02)
        # Translucent glowing bio fluid core (lets violet mycelium show clearly!)
        bio_fluid = make_mat(
            "mat_bio_fluid",
            PAL["bio_lime"],
            metallic=0.0,
            roughness=0.14,
            emit=PAL["emerald"],
            emit_strength=1.45,
            alpha=0.46,
            transmission=0.55,
        )
        add_cyl(root, 0.25, 0.86, (0, 0, -0.01), mat=bio_fluid, verts=28, bevel=0.03)
        # Inner suspended violet mycelium specimen cluster
        for p, r in (((0.0, -0.02, 0.14), 0.12), ((-0.10, -0.08, -0.10), 0.10), ((0.09, -0.06, -0.24), 0.085), ((0.04, 0.04, 0.30), 0.075)):
            add_sphere(root, r, p, mat=m_glow("violet", 7.0), subdiv=2, ico=True)
        add_cyl(root, 0.29, 0.98, (0, 0, 0.0), mat=m_glass(), verts=32, bevel=0.0)
        # 4 external protective cage bars
        for k in range(4):
            rad = math.radians(k * 90 + 45)
            add_box(root, (0.065, 0.065, 1.06), (math.cos(rad) * 0.35, math.sin(rad) * 0.35, 0), (0, 0, k * 90 + 45), mat=m_metal("gunmetal", 0.28, 0.88), bevel=0.01)
        return "iso"

    if name == "bio_filter_mask":
        # Tactical respirator mask with twin side filter canisters & glowing teal visor
        add_sphere(root, 0.44, (0, 0.04, 0.06), (0.95, 0.85, 1.06), mat=m_metal("gunmetal", 0.34, 0.75))
        # Curved visor plate
        add_box(root, (0.64, 0.22, 0.24), (0, -0.32, 0.20), (8, 0, 0), mat=m_glow("teal", 7.5), bevel=0.04)
        add_box(root, (0.72, 0.10, 0.08), (0, -0.34, 0.33), mat=m_metal("titanium_light", 0.22, 0.92), bevel=0.015)
        # Front respirator snout
        add_cyl(root, 0.19, 0.30, (0, -0.44, -0.18), (78, 0, 0), mat=m_metal("titanium_mid", 0.28, 0.88), verts=20, bevel=0.025)
        add_cyl(root, 0.13, 0.08, (0, -0.58, -0.21), (78, 0, 0), mat=m_metal("brass", 0.25, 0.94), verts=16)
        # Twin angled canister filters
        for sx in (-1, 1):
            add_cyl(root, 0.19, 0.34, (sx * 0.44, -0.18, -0.22), (24, sx * -52, 0), mat=m_metal("titanium_dark", 0.30, 0.88), verts=24, bevel=0.02)
            add_torus(root, 0.195, 0.028, (sx * 0.50, -0.23, -0.27), (24, sx * -52, 0), mat=m_glow("emerald", 8.0), maj_seg=24)
        return "iso"

    if name == "core_memory_seed":
        # Phoenix seed pod: cracked ornate gold/titanium petals exposing blazing cyan-white heart
        add_sphere(root, 0.26, (0, 0, 0.06), (0.9, 0.9, 1.25), mat=m_glow("cyan", 11.0), subdiv=2, ico=True)
        add_sphere(root, 0.15, (0, -0.05, 0.08), mat=m_glow("white_hot", 14.0), subdiv=1, ico=True)
        for k in range(6):
            ang = k * 60.0
            rad = math.radians(ang)
            add_box(
                root,
                (0.22, 0.09, 0.66),
                (math.cos(rad) * 0.34, math.sin(rad) * 0.34, 0.0),
                (0, 0, ang + 90),
                mat=m_metal("gold" if k % 2 == 0 else "titanium_light", 0.22, 0.94),
                bevel=0.02,
            )
            add_box(
                root,
                (0.08, 0.06, 0.28),
                (math.cos(rad) * 0.42, math.sin(rad) * 0.42, 0.26),
                (22, 0, ang + 90),
                mat=m_glow("amber", 8.0),
                bevel=0.01,
            )
        add_torus(root, 0.44, 0.036, (0, 0, -0.28), (0, 0, 0), mat=m_metal("brass", 0.22, 0.95), maj_seg=24)
        return "iso"

    if name == "cryo_charge":
        # Tactical frost grenade canister with glowing ice-blue core window & pull ring
        add_cyl(root, 0.33, 0.88, (0, 0, -0.06), mat=m_matte("frost_white", 0.32, 0.28), verts=28, bevel=0.04)
        add_cyl(root, 0.355, 0.38, (0, 0, -0.06), mat=m_glow("ice_blue", 8.5), verts=28, bevel=0.02)
        for z in (0.36, 0.14, -0.26, -0.48):
            add_cyl(root, 0.38, 0.11, (0, 0, z), mat=m_metal("titanium_dark", 0.26, 0.90), verts=16, bevel=0.015)
        add_cyl(root, 0.20, 0.22, (0, 0, 0.52), mat=m_metal("titanium_light", 0.22, 0.92), verts=16)
        add_torus(root, 0.14, 0.028, (0.20, -0.06, 0.58), (90, 0, 15), mat=m_metal("gold", 0.22, 0.95), maj_seg=24)
        return "iso"

    if name == "emergency_spark_capacitor":
        # Heavy yellow capacitor bank with twin copper terminals & crackling cyan arc
        add_box(root, (0.94, 0.62, 0.68), (0, 0, -0.22), mat=m_metal("hazard_yellow", 0.30, 0.35), bevel=0.05)
        add_box(root, (0.98, 0.66, 0.14), (0, 0, -0.50), mat=m_metal("gunmetal", 0.34, 0.88), bevel=0.02)
        add_box(root, (0.76, 0.12, 0.22), (0, -0.32, -0.18), mat=m_glow("amber", 8.0), bevel=0.015)
        for sx in (-1, 1):
            add_cyl(root, 0.16, 0.44, (sx * 0.28, 0, 0.32), mat=m_metal("copper", 0.22, 0.95), verts=20, bevel=0.02)
            add_torus(root, 0.18, 0.032, (sx * 0.28, 0, 0.38), (0, 0, 0), mat=m_metal("titanium_light", 0.22, 0.92), maj_seg=20)
        # Crackling cyan arc across terminals
        arc_pts = [(-0.24, 0.50), (-0.10, 0.66), (0.04, 0.48), (0.18, 0.68), (0.26, 0.52)]
        for i in range(len(arc_pts) - 1):
            x1, z1 = arc_pts[i]
            x2, z2 = arc_pts[i + 1]
            cx, cz = (x1 + x2) * 0.5, (z1 + z2) * 0.5
            dx, dz = x2 - x1, z2 - z1
            ln = math.hypot(dx, dz)
            ang = math.degrees(math.atan2(dx, dz))
            add_box(root, (0.06, 0.06, ln + 0.04), (cx, 0, cz), (0, ang, 0), mat=m_glow("cyan", 14.0), bevel=0.01)
        return "iso"

    if name == "emp_disruptor":
        # Cylindrical emitter grenade with 3 copper magnetic rings & glowing violet/blue plasma bands
        add_cyl(root, 0.24, 1.06, (0, 0, 0.0), mat=m_metal("obsidian", 0.28, 0.90), verts=24, bevel=0.025)
        for z in (-0.30, 0.0, 0.30):
            add_torus(root, 0.36, 0.065, (0, 0, z), mat=m_metal("copper", 0.22, 0.95), maj_seg=28)
            add_cyl(root, 0.28, 0.09, (0, 0, z + 0.14 if z < 0.3 else z - 0.14), mat=m_glow("cyan", 10.0), verts=24)
        add_sphere(root, 0.20, (0, 0, 0.56), mat=m_glow("violet", 12.0), subdiv=2, ico=True)
        add_torus(root, 0.44, 0.025, (0, 0, 0.52), (25, 20, 0), mat=m_glow("cyan", 12.0), maj_seg=28)
        return "iso"

    if name == "jtac_designator":
        # Military laser target designator binoculars/rangefinder with crimson lens & antenna
        add_box(root, (0.94, 0.62, 0.46), (0, 0.04, -0.04), mat=m_matte("olive", 0.46, 0.25), bevel=0.05)
        add_box(root, (0.98, 0.20, 0.50), (0, 0.18, -0.04), mat=m_metal("gunmetal", 0.34, 0.85), bevel=0.03)
        # Main targeting lens housing + glowing crimson laser aperture
        add_cyl(root, 0.22, 0.28, (-0.22, -0.34, -0.02), (90, 0, 0), mat=m_metal("titanium_dark", 0.28, 0.90), verts=24, bevel=0.02)
        add_cyl(root, 0.16, 0.08, (-0.22, -0.46, -0.02), (90, 0, 0), mat=m_glow("crimson", 12.0), verts=24)
        # Secondary optic lens
        add_cyl(root, 0.13, 0.22, (0.24, -0.32, 0.04), (90, 0, 0), mat=m_metal("titanium_dark", 0.28, 0.90), verts=20)
        add_cyl(root, 0.09, 0.06, (0.24, -0.42, 0.04), (90, 0, 0), mat=m_glow("amber", 8.0), verts=20)
        # Top carry rail + whip antenna
        add_box(root, (0.68, 0.14, 0.09), (0, 0.0, 0.26), mat=m_metal("titanium_mid", 0.30, 0.88), bevel=0.01)
        add_cyl(root, 0.032, 0.62, (0.34, 0.14, 0.50), (0, -8, 0), mat=m_metal("gunmetal", 0.30, 0.88), verts=10)
        add_sphere(root, 0.055, (0.38, 0.14, 0.80), mat=m_glow("amber", 9.0))
        return "iso"

    if name == "lore_data_pad":
        # Sleek angled titanium tablet with armored bumper bezel & crisp glowing cyan screen
        add_box(root, (0.90, 0.12, 1.14), (0, 0, 0), (12, 0, -12), mat=m_metal("titanium_dark", 0.24, 0.90), bevel=0.045)
        # Beveled light titanium corner bumper guards
        for sx in (-1, 1):
            for sz in (-1, 1):
                add_box(root, (0.20, 0.15, 0.20), (sx * 0.37, 0, sz * 0.49), (12, 0, -12), mat=m_metal("titanium_light", 0.22, 0.94), bevel=0.02)
        add_box(root, (0.72, 0.06, 0.92), (0, -0.055, 0.01), (12, 0, -12), mat=m_glow("blueprint", 5.2), bevel=0.015)
        for idx, (z, w) in enumerate(((0.22, 0.44), (0.08, 0.52), (-0.06, 0.36), (-0.20, 0.48), (-0.32, 0.30))):
            add_box(root, (w, 0.04, 0.048), (-0.04, -0.09, z), (12, 0, -12), mat=m_glow("cyan", 9.5), bevel=0.006)
        add_box(root, (0.18, 0.04, 0.18), (0.18, -0.095, 0.32), (12, 45, -12), mat=m_glow("white_hot", 10.0), bevel=0.008)
        return "handheld"

    if name == "mycelium_oscilloscope":
        # Retro-futuristic bio field scope with glowing purple-green wave trace + brass knobs
        add_box(root, (1.02, 0.54, 0.78), (0, 0, -0.04), mat=m_metal("titanium_dark", 0.30, 0.86), bevel=0.045)
        add_box(root, (0.58, 0.08, 0.48), (-0.14, -0.26, 0.04), mat=m_metal("obsidian", 0.20, 0.80), bevel=0.015)
        # Sine-wave trace bars across scope screen
        for i in range(9):
            t = i / 8.0
            x = -0.36 + t * 0.44
            z = 0.04 + math.sin(t * math.pi * 2.5) * 0.14
            add_box(root, (0.045, 0.05, 0.045), (x, -0.295, z), mat=m_glow("bio_lime" if i % 2 == 0 else "violet", 12.0), bevel=0.005)
        # Brass tuning knobs
        for kz in (0.16, -0.08):
            add_cyl(root, 0.085, 0.12, (0.31, -0.29, kz), (90, 0, 0), mat=m_metal("brass", 0.22, 0.95), verts=16, bevel=0.01)
        # Top carry handle & antenna probe
        add_box(root, (0.60, 0.12, 0.07), (0, 0.0, 0.45), mat=m_metal("titanium_light", 0.25, 0.92), bevel=0.012)
        for sx in (-0.26, 0.26):
            add_box(root, (0.07, 0.10, 0.16), (sx, 0.0, 0.38), mat=m_metal("titanium_mid", 0.28, 0.90), bevel=0.01)
        add_cyl(root, 0.025, 0.48, (0.38, 0.10, 0.56), (0, -10, 0), mat=m_glow("violet", 9.0), verts=10)
        return "iso"

    if name == "nexus_relic_key":
        # Ornate angular sci-fi relic key with glowing gold-cyan crystal core
        add_torus(root, 0.34, 0.085, (-0.26, 0, 0.18), (90, 0, 0), mat=m_metal("gold", 0.20, 0.96), maj_seg=8)
        add_sphere(root, 0.19, (-0.26, 0, 0.18), mat=m_glow("cyan", 11.0), subdiv=1, ico=True)
        # Diagonal key blade
        add_box(root, (0.92, 0.11, 0.16), (0.28, 0, -0.18), (0, 32, 0), mat=m_metal("titanium_light", 0.20, 0.94), bevel=0.018)
        add_box(root, (0.14, 0.12, 0.22), (0.34, 0, -0.34), (0, 32, 0), mat=m_metal("gold", 0.22, 0.95), bevel=0.012)
        add_box(root, (0.12, 0.12, 0.18), (0.52, 0, -0.44), (0, 32, 0), mat=m_metal("gold", 0.22, 0.95), bevel=0.012)
        return "handheld"

    if name == "pda_blueprint":
        # Holographic blueprint sheet framed in dark metallic titanium bezel
        add_box(root, (0.98, 0.12, 1.12), (0, 0.02, 0), (12, 0, -10), mat=m_metal("titanium_dark", 0.24, 0.90), bevel=0.04)
        for sx in (-1, 1):
            for sz in (-1, 1):
                add_box(root, (0.20, 0.15, 0.20), (sx * 0.41, 0.02, sz * 0.48), (12, 0, -10), mat=m_metal("brass", 0.24, 0.94), bevel=0.02)
        add_box(root, (0.82, 0.07, 0.96), (0, -0.045, 0), (12, 0, -10), mat=m_glow("blueprint", 5.4), bevel=0.02)
        for z in (0.38, -0.38):
            add_box(root, (0.68, 0.06, 0.042), (0, -0.08, z), (12, 0, -10), mat=m_glow("white_hot", 9.0), bevel=0.005)
        for x in (-0.33, 0.33):
            add_box(root, (0.042, 0.06, 0.80), (x, -0.08, 0), (12, 0, -10), mat=m_glow("white_hot", 9.0), bevel=0.005)
        add_torus(root, 0.21, 0.028, (0, -0.095, 0.06), (102, 0, -10), mat=m_glow("white_hot", 9.5), maj_seg=24)
        add_box(root, (0.34, 0.05, 0.032), (0, -0.095, 0.06), (12, 0, -10), mat=m_glow("cyan", 10.0), bevel=0.004)
        add_box(root, (0.032, 0.05, 0.34), (0, -0.095, 0.06), (12, 0, -10), mat=m_glow("cyan", 10.0), bevel=0.004)
        add_box(root, (0.48, 0.05, 0.045), (0, -0.095, -0.24), (12, 0, -10), mat=m_glow("white_hot", 9.0), bevel=0.005)
        return "handheld"

    if name == "pocket_aegis_generator":
        # Tilted bold circular shield emitter disc with thick steel rim & tall bright cyan dome
        add_cyl(root, 0.54, 0.26, (0, 0, -0.14), (24, -10, 0), mat=m_metal("titanium_mid", 0.24, 0.90), verts=32, bevel=0.035)
        add_torus(root, 0.56, 0.078, (0, 0, -0.14), (24, -10, 0), mat=m_metal("brass", 0.22, 0.94), maj_seg=32)
        add_cyl(root, 0.32, 0.14, (0, -0.04, 0.0), (24, -10, 0), mat=m_glow("cyan", 10.5), verts=24, bevel=0.02)
        # Tall glowing mini shield dome angled toward camera so it dominates the silhouette
        add_sphere(root, 0.49, (0, -0.08, 0.12), (1.0, 1.0, 0.92), mat=m_glass("cyan"), subdiv=2, ico=True)
        add_torus(root, 0.42, 0.040, (0, -0.10, 0.22), (24, -10, 0), mat=m_glow("ice_blue", 11.0), maj_seg=28)
        return "iso"

    if name == "thermal_cutter":
        # Bold high-contrast diagonal plasma torch — bright brushed titanium chassis + hazard yellow + amber strip
        add_box(root, (0.24, 0.24, 0.54), (-0.32, 0, -0.26), (0, 18, 0), mat=m_metal("titanium_mid", 0.28, 0.85), bevel=0.03)
        add_box(root, (0.26, 0.26, 0.11), (-0.36, 0, -0.42), (0, 18, 0), mat=m_metal("brass", 0.24, 0.94), bevel=0.015)
        # Main chassis body (bright titanium so silhouette pops on dark GUI slots!)
        add_box(root, (0.76, 0.30, 0.31), (-0.06, 0, 0.04), (0, -28, 0), mat=m_metal("titanium_light", 0.22, 0.92), bevel=0.035)
        add_box(root, (0.54, 0.33, 0.12), (-0.11, 0, 0.20), (0, -28, 0), mat=m_matte("hazard_yellow", 0.30, 0.22), bevel=0.018)
        # Glowing amber power cell strip along the side
        add_box(root, (0.44, 0.07, 0.095), (-0.08, -0.155, 0.04), (0, -28, 0), mat=m_glow("amber", 9.5), bevel=0.01)
        # Copper emitter barrel + collar
        add_cyl(root, 0.125, 0.46, (0.34, 0, 0.24), (0, 62, 0), mat=m_metal("copper", 0.20, 0.95), verts=20, bevel=0.018)
        add_torus(root, 0.145, 0.032, (0.22, 0, 0.18), (0, 62, 0), mat=m_metal("brass", 0.22, 0.95), maj_seg=20)
        # Blazing saturated orange->amber plasma jet flame
        add_cyl(root, 0.14, 0.44, (0.64, 0, 0.41), (0, 62, 0), mat=m_glow("orange", 8.5), verts=16, bevel=0.0, r2=0.025)
        add_sphere(root, 0.12, (0.53, 0, 0.35), mat=m_glow("amber", 10.0))
        return "handheld"

    # --- 3 Builtin/Entity Fallback Icons ---
    if name == "hacking_device":
        add_box(root, (0.76, 0.22, 0.96), (0, 0, -0.06), (8, 0, -10), mat=m_metal("titanium_dark", 0.26, 0.88), bevel=0.04)
        add_box(root, (0.60, 0.06, 0.40), (0.02, -0.135, 0.16), (8, 0, -10), mat=m_glow("emerald", 9.0), bevel=0.012)
        add_box(root, (0.46, 0.04, 0.04), (0.02, -0.168, 0.24), (8, 0, -10), mat=m_glow("white_hot", 9.0), bevel=0.005)
        add_box(root, (0.34, 0.04, 0.04), (0.00, -0.168, 0.14), (8, 0, -10), mat=m_glow("white_hot", 9.0), bevel=0.005)
        for rx in (-0.18, 0.0, 0.18):
            for rz in (-0.20, -0.36):
                add_box(root, (0.12, 0.07, 0.09), (rx, -0.125, rz), (8, 0, -10), mat=m_metal("titanium_light", 0.22, 0.92), bevel=0.012)
        add_cyl(root, 0.035, 0.56, (0.28, 0.06, 0.62), (0, -10, 0), mat=m_metal("titanium_light", 0.24, 0.94), verts=10)
        add_sphere(root, 0.06, (0.33, 0.06, 0.88), mat=m_glow("crimson", 11.0))
        add_cyl(root, 0.03, 0.38, (-0.24, 0.06, 0.52), (0, 12, 0), mat=m_metal("brass", 0.24, 0.94), verts=10)
        return "handheld"

    if name == "liquidation_code":
        # Heavy crimson-and-black encrypted security drive monolith
        add_box(root, (0.78, 0.22, 1.04), (0, 0, 0), (10, 0, -12), mat=m_metal("obsidian", 0.26, 0.90), bevel=0.04)
        add_box(root, (0.82, 0.24, 0.14), (0, 0, 0.44), (10, 0, -12), mat=m_metal("crimson", 0.28, 0.82), bevel=0.02)
        add_box(root, (0.38, 0.10, 0.38), (0, -0.11, 0.06), (10, 45, -12), mat=m_glow("crimson", 11.5), bevel=0.02)
        add_sphere(root, 0.10, (0, -0.15, 0.06), mat=m_glow("white_hot", 12.0), subdiv=1, ico=True)
        for px in (-0.22, -0.07, 0.08, 0.23):
            add_box(root, (0.075, 0.06, 0.16), (px, -0.10, -0.44), (10, 0, -12), mat=m_metal("gold", 0.22, 0.96), bevel=0.008)
        return "handheld"

    if name == "rts_builder_tool":
        # Command controller pad projecting a hovering holographic cyan cube
        add_box(root, (0.94, 0.48, 0.28), (0, 0, -0.34), mat=m_metal("titanium_dark", 0.26, 0.90), bevel=0.04)
        add_cyl(root, 0.24, 0.12, (0, 0, -0.16), mat=m_metal("brass", 0.24, 0.94), verts=24)
        add_cyl(root, 0.18, 0.06, (0, 0, -0.09), mat=m_glow("cyan", 11.0), verts=20)
        # Floating holographic tactical wireframe cube
        add_box(root, (0.48, 0.48, 0.48), (0, 0, 0.32), (24, 34, 0), mat=m_glass("cyan"), bevel=0.02)
        add_box(root, (0.26, 0.26, 0.26), (0, 0, 0.32), (24, 34, 0), mat=m_glow("amber", 9.0), bevel=0.015)
        for sx in (-0.34, 0.34):
            add_sphere(root, 0.065, (sx, -0.22, -0.28), mat=m_glow("amber", 9.0))
        return "iso"

    raise ValueError(f"Unknown icon item: {name}")


ALL_40_ICONS = [
    # 14 Modules
    "module_energy",
    "module_shield",
    "module_range",
    "module_overdrive",
    "module_cryo",
    "module_climate",
    "module_drone_bay",
    "module_nanorepair",
    "module_emergency",
    "module_auto_destruct",
    "module_backup_charge",
    "module_wireless_charge",
    "module_stealth",
    "module_thorns",
    # 6 Upgraders & Reconstructor
    "core_upgrader_t1",
    "core_upgrader_t2",
    "core_upgrader_t3",
    "core_upgrader_t4",
    "core_upgrader_t5",
    "core_reconstructor",
    # 4 Drone Cores
    "drone_core_builder",
    "drone_core_evacuator",
    "drone_core_logistics",
    "drone_core_scout",
    # 13 Gadgets / Bio / Tools
    "bio_containment_capsule",
    "bio_filter_mask",
    "core_memory_seed",
    "cryo_charge",
    "emergency_spark_capacitor",
    "emp_disruptor",
    "jtac_designator",
    "lore_data_pad",
    "mycelium_oscilloscope",
    "nexus_relic_key",
    "pda_blueprint",
    "pocket_aegis_generator",
    "thermal_cutter",
    # 3 Builtin Entity Fallbacks
    "hacking_device",
    "liquidation_code",
    "rts_builder_tool",
]


# ---------------------------------------------------------------------------
# Downsampling & Contact Sheet Builder (pure numpy + Blender Image API)
# ---------------------------------------------------------------------------
def load_rgba_array(path: Path) -> np.ndarray:
    img = bpy.data.images.load(str(path), check_existing=False)
    w, h = img.size[0], img.size[1]
    arr = np.empty(w * h * 4, dtype=np.float32)
    img.pixels.foreach_get(arr)
    bpy.data.images.remove(img)
    return arr.reshape((h, w, 4))


def save_rgba_array(arr: np.ndarray, path: Path) -> None:
    h, w, _ = arr.shape
    path.parent.mkdir(parents=True, exist_ok=True)
    tmp_path = path.with_suffix(".tmp_write.png")
    img = bpy.data.images.new(name=path.stem, width=w, height=h, alpha=True, float_buffer=False)
    img.pixels.foreach_set(np.clip(arr, 0.0, 1.0).astype(np.float32).ravel())
    img.filepath_raw = str(tmp_path)
    img.file_format = "PNG"
    img.save()
    bpy.data.images.remove(img)
    for attempt in range(5):
        try:
            os.replace(tmp_path, path)
            return
        except PermissionError:
            time.sleep(0.15 * (attempt + 1))
    os.replace(tmp_path, path)


def downsample_box(arr: np.ndarray, target: int) -> np.ndarray:
    """Premultiplied-alpha box downsample for crisp dark silhouettes with zero halo."""
    h, w, _ = arr.shape
    if h == target and w == target:
        return arr
    factor = h // target
    if factor >= 1 and h == factor * target and w == factor * target:
        rgb = arr[:, :, :3]
        a = arr[:, :, 3:4]
        premul = rgb * a
        premul_ds = premul.reshape(target, factor, target, factor, 3).mean(axis=(1, 3))
        a_ds = a.reshape(target, factor, target, factor, 1).mean(axis=(1, 3))
        out_rgb = np.where(a_ds > 1e-5, premul_ds / np.maximum(a_ds, 1e-5), 0.0)
        return np.concatenate([out_rgb, a_ds], axis=-1)
    # Nearest fallback for non-integer ratio
    ys = np.linspace(0, h - 1, target).astype(np.int32)
    xs = np.linspace(0, w - 1, target).astype(np.int32)
    return arr[np.ix_(ys, xs)]


def build_contact_sheet(icon_paths: list[tuple[str, Path]], out_path: Path, cell: int = 128) -> None:
    """Create 8x5 contact sheet on dark graphite (#10151C) with a 16x16 & 32x32 readability corner preview."""
    cols = 8
    rows = math.ceil(len(icon_paths) / cols)
    pad = 16
    label_space = 22
    cw = cell + pad * 2
    ch = cell + label_space + pad * 2
    sheet_w = cols * cw + pad
    sheet_h = rows * ch + pad

    canvas = np.zeros((sheet_h, sheet_w, 4), dtype=np.float32)
    canvas[:, :, 0] = 0.065
    canvas[:, :, 1] = 0.085
    canvas[:, :, 2] = 0.115
    canvas[:, :, 3] = 1.0

    for idx, (_name, p) in enumerate(icon_paths):
        r = idx // cols
        c = idx % cols
        # Blender pixel row 0 is bottom
        x0 = pad + c * cw + pad
        y0 = sheet_h - (pad + (r + 1) * ch) + pad + label_space

        # Dark tile backdrop box
        tile = np.array([0.11, 0.145, 0.195, 1.0], dtype=np.float32)
        canvas[y0 - 4 : y0 + cell + 4, x0 - 4 : x0 + cell + 4] = tile
        # Subtle cyan border hairline
        border = np.array([0.16, 0.30, 0.42, 1.0], dtype=np.float32)
        canvas[y0 - 4 : y0 - 2, x0 - 4 : x0 + cell + 4] = border
        canvas[y0 + cell + 2 : y0 + cell + 4, x0 - 4 : x0 + cell + 4] = border
        canvas[y0 - 4 : y0 + cell + 4, x0 - 4 : x0 - 2] = border
        canvas[y0 - 4 : y0 + cell + 4, x0 + cell + 2 : x0 + cell + 4] = border

        icon = load_rgba_array(p)
        if icon.shape[0] != cell:
            icon = downsample_box(icon, cell)
        alpha = icon[:, :, 3:4]
        region = canvas[y0 : y0 + cell, x0 : x0 + cell]
        canvas[y0 : y0 + cell, x0 : x0 + cell, :3] = icon[:, :, :3] * alpha + region[:, :, :3] * (1.0 - alpha)

        # Tiny 16x16 inventory-scale readability stamp (bottom-right of cell)
        mini16 = downsample_box(icon, 16)
        mx0 = x0 + cell - 20
        my0 = y0 - 18
        ma = mini16[:, :, 3:4]
        mreg = canvas[my0 : my0 + 16, mx0 : mx0 + 16]
        canvas[my0 : my0 + 16, mx0 : mx0 + 16, :3] = mini16[:, :, :3] * ma + mreg[:, :, :3] * (1.0 - ma)

        # 32x32 stamp beside 16x16 (bottom-left of label strip)
        mini32 = downsample_box(icon, 20)
        sx0 = x0 + 2
        sy0 = y0 - 21
        sa = mini32[:, :, 3:4]
        sreg = canvas[sy0 : sy0 + 20, sx0 : sx0 + 20]
        canvas[sy0 : sy0 + 20, sx0 : sx0 + 20, :3] = mini32[:, :, :3] * sa + sreg[:, :, :3] * (1.0 - sa)

    save_rgba_array(canvas, out_path)


def fit_alpha_bbox(arr: np.ndarray, target_fill: float = 0.86) -> np.ndarray:
    """Tightly recenter & scale premultiplied RGBA render to uniform inventory weight."""
    h, w, _ = arr.shape
    mask = arr[:, :, 3] > 0.04
    if not mask.any():
        return arr
    ys, xs = np.where(mask)
    y0, y1 = int(ys.min()), int(ys.max()) + 1
    x0, x1 = int(xs.min()), int(xs.max()) + 1
    bw, bh = x1 - x0, y1 - y0
    max_dim = max(bw, bh)
    desired = int(round(w * target_fill))
    if max_dim <= 0 or desired <= 0:
        return arr
    # Crop with clean border and bilinear-sample into centered canvas (premultiplied alpha)
    crop_rgb = arr[y0:y1, x0:x1, :3] * arr[y0:y1, x0:x1, 3:4]
    crop_a = arr[y0:y1, x0:x1, 3:4]
    crop_pre = np.concatenate([crop_rgb, crop_a], axis=-1)

    scale = desired / float(max_dim)
    nw = max(1, min(w, int(round(bw * scale))))
    nh = max(1, min(h, int(round(bh * scale))))

    # Bilinear resample via numpy
    sy = (np.arange(nh) + 0.5) * (bh / float(nh)) - 0.5
    sx = (np.arange(nw) + 0.5) * (bw / float(nw)) - 0.5
    sy = np.clip(sy, 0.0, bh - 1.0001)
    sx = np.clip(sx, 0.0, bw - 1.0001)
    iy = sy.astype(np.int32)
    ix = sx.astype(np.int32)
    fy = (sy - iy)[:, None, None]
    fx = (sx - ix)[None, :, None]
    resized = (
        crop_pre[iy[:, None], ix[None, :]] * (1.0 - fy) * (1.0 - fx)
        + crop_pre[iy[:, None], np.minimum(ix + 1, bw - 1)[None, :]] * (1.0 - fy) * fx
        + crop_pre[np.minimum(iy + 1, bh - 1)[:, None], ix[None, :]] * fy * (1.0 - fx)
        + crop_pre[np.minimum(iy + 1, bh - 1)[:, None], np.minimum(ix + 1, bw - 1)[None, :]] * fy * fx
    )
    out = np.zeros((h, w, 4), dtype=np.float32)
    ox = (w - nw) // 2
    oy = (h - nh) // 2
    a = resized[:, :, 3:4]
    out[oy : oy + nh, ox : ox + nw, :3] = np.where(a > 1e-5, resized[:, :, :3] / np.maximum(a, 1e-5), 0.0)
    out[oy : oy + nh, ox : ox + nw, 3:4] = a
    return out


def main() -> None:
    args = parse_args()
    out_dir = Path(args.out_dir)
    out_dir.mkdir(parents=True, exist_ok=True)
    tmp_dir = out_dir / "_tmp_256"
    tmp_dir.mkdir(parents=True, exist_ok=True)

    targets = ALL_40_ICONS
    if args.only.strip():
        want = {s.strip() for s in args.only.split(",") if s.strip()}
        targets = [n for n in ALL_40_ICONS if n in want]

    clear_scene()
    scene = bpy.context.scene
    backend = configure_cycles(scene, args.samples, args.render_size, args.device)
    cam, root = setup_studio(scene)
    print(f"[BaseNexus Icons] Blender {bpy.app.version_string} | Backend={backend} | Count={len(targets)} | {args.render_size}->{args.final_size} | {args.samples} spp")

    t0 = time.time()
    rendered: list[tuple[str, Path]] = []
    for idx, name in enumerate(targets, 1):
        clear_root(root)
        mode = build_item(name, root)
        set_camera_for_mode(cam, mode, root)

        tmp_png = tmp_dir / f"{name}.png"
        scene.render.filepath = str(tmp_png)
        bpy.ops.render.render(write_still=True)

        # Supersampled premultiplied downsample + tight alpha framing -> crisp 128x128 RGBA PNG
        arr = load_rgba_array(tmp_png)
        if mode in ("iso", "handheld"):
            arr = fit_alpha_bbox(arr, target_fill=0.86)
        elif name.startswith("core_upgrader_") or name == "core_reconstructor":
            arr = fit_alpha_bbox(arr, target_fill=0.92)
        arr_final = downsample_box(arr, args.final_size)
        final_png = out_dir / f"{name}.png"
        save_rgba_array(arr_final, final_png)
        rendered.append((name, final_png))
        print(f"  [{idx:02d}/{len(targets)}] {name}.png ({final_png.stat().st_size}B) mode={mode}")

    # Cleanup temp supersampled PNGs
    for p in tmp_dir.glob("*.png"):
        try:
            p.unlink()
        except OSError:
            pass
    try:
        tmp_dir.rmdir()
    except OSError:
        pass

    if args.contact_sheet:
        sheet_list = [(n, out_dir / f"{n}.png") for n in ALL_40_ICONS if (out_dir / f"{n}.png").exists()]
        build_contact_sheet(sheet_list, Path(args.contact_sheet), cell=args.final_size)
        print(f"[BaseNexus Icons] Contact sheet saved: {args.contact_sheet}")

    print(f"[BaseNexus Icons] DONE in {time.time() - t0:.1f}s")


if __name__ == "__main__":
    main()
