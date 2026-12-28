"""
V21 Sci-Fi Lab 3D GeckoLib Builder (real Blender 5.3 Cycles CUDA Diffuse+AO+EMIT, 256x256):
  1. virex_specimen_tank (16x32x16px, 2-block tall bio-containment chamber):
       - virex_specimen_tank.png (+ _glowmask)
       - virex_specimen_tank_breached.png (+ _breached_glowmask)
       - bones: root, tank_base, tank_glass, fluid_core, specimen, specimen_tendrils, top_cap, valve_wheel, beacon_lamp
       - anims: animation.virex_specimen_tank.{idle,breached}
  2. aria_server_rack (16x32x16px, 2-block tall A.R.I.A. mainframe cabinet):
       - aria_server_rack.png (+ _glowmask)
       - aria_server_rack_damaged.png (+ _damaged_glowmask)
       - bones: root, cabinet_frame, blade_bay_upper, blade_bay_lower, cool_fan_1, cool_fan_2
       - anims: animation.aria_server_rack.{idle,damaged}
  3. cryo_manifold_console (16x16x16px, 1-block tall angled telemetry terminal):
       - cryo_manifold_console.png (+ _glowmask)
       - bones: root, pedestal_base, console_deck, monitor_hood, status_beacon, dial_knob
       - anims: animation.cryo_manifold_console.idle

Also writes:
  - blockstates/<id>.json
  - models/block/<id>.json (particle)
  - models/item/<id>.json (builtin/entity)
  - contact sheet: <brain>/v21_lab_blocks_contact_sheet.png

Run:
  "C:/Program Files/Blender Foundation/Blender 5.3/blender.exe" --background --python scratch/v10_v21_lab/build_v21_lab.py
"""

from __future__ import annotations

import json
import math
import os
import sys

SCRIPT_DIR = os.path.dirname(os.path.abspath(__file__))
V8_DIR = os.path.abspath(os.path.join(SCRIPT_DIR, "..", "v8_v16_hero"))
if V8_DIR not in sys.path:
    sys.path.insert(0, V8_DIR)

import bpy
import numpy as np
from geo_lib_v8 import (
    AssetBuilder,
    _safe_save_png,
    add_studio_lighting,
    audit_asset,
    build_blender_mesh,
    clear_scene,
    configure_cycles,
    export_anim,
    export_geo,
    make_materials,
    pack_uvs,
    render_tile,
    stitch_grid,
)

REPO_ROOT = os.path.abspath(os.path.join(SCRIPT_DIR, "..", ".."))
ASSETS = os.path.join(REPO_ROOT, "src", "main", "resources", "assets", "basenexus")
BRAIN_DIR = r"C:\Users\drago\.gemini\antigravity\brain\52304ab2-911b-4f48-b54f-c11a2084e4e1"
OUT_SHEET = os.path.join(BRAIN_DIR, "v21_lab_blocks_contact_sheet.png")
os.makedirs(BRAIN_DIR, exist_ok=True)


# ---------------------------------------------------------------------------
# Cycles Baker with exact per-material translucency alpha + cracked-glass shader
# ---------------------------------------------------------------------------
def inject_cracked_glass_shader(mat: bpy.types.Material, base_rgb=(0.14, 0.28, 0.26), crack_rgb=(0.82, 0.14, 0.18)):
    """Procedural Voronoi fracture cracks + bio-stain drip streaks baked cleanly by Cycles."""
    nt = mat.node_tree
    nt.nodes.clear()
    out = nt.nodes.new("ShaderNodeOutputMaterial")
    bsdf = nt.nodes.new("ShaderNodeBsdfPrincipled")
    nt.links.new(bsdf.outputs["BSDF"], out.inputs["Surface"])

    tc = nt.nodes.new("ShaderNodeTexCoord")
    noise = nt.nodes.new("ShaderNodeTexNoise")
    noise.inputs["Scale"].default_value = 0.55
    noise.inputs["Detail"].default_value = 5.0
    nt.links.new(tc.outputs["Object"], noise.inputs["Vector"])

    vor = nt.nodes.new("ShaderNodeTexVoronoi")
    vor.feature = 'DISTANCE_TO_EDGE'
    vor.inputs["Scale"].default_value = 0.36
    nt.links.new(tc.outputs["Object"], vor.inputs["Vector"])

    ramp = nt.nodes.new("ShaderNodeValToRGB")
    ramp.color_ramp.elements[0].position = 0.00
    ramp.color_ramp.elements[0].color = (1.0, 1.0, 1.0, 1.0)
    ramp.color_ramp.elements[1].position = 0.075
    ramp.color_ramp.elements[1].color = (0.0, 0.0, 0.0, 1.0)
    nt.links.new(vor.outputs["Distance"], ramp.inputs["Fac"])

    mix_bg = nt.nodes.new("ShaderNodeMix")
    mix_bg.data_type = 'RGBA'
    mix_bg.inputs["A"].default_value = (base_rgb[0] * 0.55, base_rgb[1] * 0.55, base_rgb[2] * 0.55, 1.0)
    mix_bg.inputs["B"].default_value = (base_rgb[0] * 1.15, base_rgb[1] * 1.10, base_rgb[2] * 1.08, 1.0)
    nt.links.new(noise.outputs["Fac"], mix_bg.inputs["Factor"])

    mix_crack = nt.nodes.new("ShaderNodeMix")
    mix_crack.data_type = 'RGBA'
    mix_crack.inputs["B"].default_value = (crack_rgb[0], crack_rgb[1], crack_rgb[2], 1.0)
    nt.links.new(ramp.outputs["Color"], mix_crack.inputs["Factor"])
    nt.links.new(mix_bg.outputs["Result"], mix_crack.inputs["A"])
    nt.links.new(mix_crack.outputs["Result"], bsdf.inputs["Base Color"])

    bsdf.inputs["Metallic"].default_value = 0.08
    bsdf.inputs["Roughness"].default_value = 0.22
    bsdf.inputs["Emission Color"].default_value = (0.35, 0.06, 0.07, 1.0)
    bsdf.inputs["Emission Strength"].default_value = 0.42


def bake_textures_with_alpha(
    ab: AssetBuilder,
    obj: bpy.types.Object,
    mats: dict,
    out_tex: str,
    out_glow: str,
    atlas_w: int,
    atlas_h: int,
    glass_alpha_map: dict[str, float] | None = None,
    glow_alpha_scale_map: dict[str, float] | None = None,
):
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
    ao_f = 0.64 + 0.36 * np.clip(ao_arr[..., 0], 0.0, 1.0)
    em_lum = np.max(em_arr[..., :3], axis=-1)
    is_em = (em_lum > 1.05).astype(np.float32)

    final_lin = col_arr[..., :3] * ao_f[..., None]
    em_norm = em_arr[..., :3] / np.maximum(em_lum[..., None], 1.0)
    is_neon = (em_lum > 3.0).astype(np.float32)
    final_lin = np.where(is_neon[..., None] > 0.5, np.clip(em_norm * 0.94, 0.0, 1.0), final_lin)

    pad_a = np.pad(alpha, 1, mode='constant', constant_values=0.0)
    edge = (alpha > 0.5) & ((pad_a[:-2, 1:-1] < 0.5) | (pad_a[2:, 1:-1] < 0.5) | (pad_a[1:-1, :-2] < 0.5) | (pad_a[1:-1, 2:] < 0.5))
    final_lin = np.clip(final_lin * np.where(edge & (is_em < 0.5), 1.15, 1.0)[..., None], 0.0, 1.0)

    final_alpha = alpha.copy()
    glow_alpha = (is_em * alpha).copy()
    if glass_alpha_map:
        for c in ab.cubes:
            if c.mat in glass_alpha_map:
                ga = float(glass_alpha_map[c.mat])
                for ux, uy, uw, uh in c.uv_faces.values():
                    y_bot = atlas_h - (uy + uh)
                    y_top = atlas_h - uy
                    final_alpha[y_bot:y_top, ux:ux + uw] *= ga
    if glow_alpha_scale_map:
        for c in ab.cubes:
            if c.mat in glow_alpha_scale_map:
                gs = float(glow_alpha_scale_map[c.mat])
                for ux, uy, uw, uh in c.uv_faces.values():
                    y_bot = atlas_h - (uy + uh)
                    y_top = atlas_h - uy
                    glow_alpha[y_bot:y_top, ux:ux + uw] *= gs

    out_rgba = np.zeros((atlas_h, atlas_w, 4), dtype=np.float32)
    out_rgba[..., :3] = l2s(final_lin)
    out_rgba[..., 3] = final_alpha
    _safe_save_png(out_rgba, out_tex, "tex", atlas_w, atlas_h)

    glow_rgba = np.zeros((atlas_h, atlas_w, 4), dtype=np.float32)
    glow_rgba[..., :3] = l2s(np.where(is_em[..., None] > 0.5, np.clip(em_arr[..., :3] / 5.4, 0.0, 1.0), 0.0))
    glow_rgba[..., 3] = glow_alpha
    _safe_save_png(glow_rgba, out_glow, "glow", atlas_w, atlas_h)

    print(f"[BAKE] {os.path.basename(out_tex)} {atlas_w}x{atlas_h} fill={100.0*alpha.sum()/(atlas_w*atlas_h):.1f}% emit_px={int(is_em.sum())}")
    for im in (img_col, img_ao, img_em):
        bpy.data.images.remove(im)


def apply_baked_translucent_preview(obj: bpy.types.Object, tex_path: str, glow_path: str, name: str):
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
    nt.links.new(t.outputs["Alpha"], bsdf.inputs["Alpha"])
    bsdf.inputs["IOR"].default_value = 1.04

    g = nt.nodes.new("ShaderNodeTexImage")
    g.image = bpy.data.images.load(glow_path)
    g.interpolation = 'Closest'
    nt.links.new(g.outputs["Color"], bsdf.inputs["Emission Color"])
    mul = nt.nodes.new("ShaderNodeMath")
    mul.operation = 'MULTIPLY'
    mul.inputs[1].default_value = 3.2
    nt.links.new(g.outputs["Alpha"], mul.inputs[0])
    nt.links.new(mul.outputs["Value"], bsdf.inputs["Emission Strength"])

    # Use exact alpha for dielectric vs metal so translucent glass/fluid doesn't turn metallic milky!
    bsdf.inputs["Roughness"].default_value = 0.34
    is_solid = nt.nodes.new("ShaderNodeMath")
    is_solid.operation = 'GREATER_THAN'
    is_solid.inputs[1].default_value = 0.90
    nt.links.new(t.outputs["Alpha"], is_solid.inputs[0])
    met_mul = nt.nodes.new("ShaderNodeMath")
    met_mul.operation = 'MULTIPLY'
    met_mul.inputs[1].default_value = 0.28
    nt.links.new(is_solid.outputs["Value"], met_mul.inputs[0])
    nt.links.new(met_mul.outputs["Value"], bsdf.inputs["Metallic"])
    bsdf.inputs["Specular IOR Level"].default_value = 0.18
    obj.data.materials.clear()
    obj.data.materials.append(mat)
    for p in obj.data.polygons:
        p.material_index = 0


# ---------------------------------------------------------------------------
# 1. VIREX SPECIMEN TANK (16 x 32 x 16 px, 256x256)
# ---------------------------------------------------------------------------
def build_virex_specimen_tank() -> tuple[AssetBuilder, dict]:
    ab = AssetBuilder("virex_specimen_tank", 256, 256)
    ab.add_bone("root", None, (0.0, 0.0, 0.0))
    ab.add_bone("tank_base", "root", (0.0, 0.0, 0.0))
    ab.add_bone("tank_glass", "root", (0.0, 6.0, 0.0))
    ab.add_bone("fluid_core", "root", (0.0, 6.1, 0.0))
    ab.add_bone("specimen", "root", (0.0, 16.5, 0.0))
    ab.add_bone("specimen_tendrils", "specimen", (0.0, 14.5, 0.0))
    ab.add_bone("top_cap", "root", (0.0, 26.0, 0.0))
    ab.add_bone("valve_wheel", "top_cap", (5.1, 29.8, -2.6))
    ab.add_bone("beacon_lamp", "top_cap", (0.0, 30.8, 0.0))

    # --- Heavy bolted octagonal plinth (y=0..6.1) ---
    ab.box("tank_base", 0.0, 1.40, 0.0, 15.0, 2.6, 15.0, "heavy_slate")
    ab.box("tank_base", 0.0, 1.32, 0.0, 12.2, 2.2, 12.2, "heavy_slate", rot=(0, 45, 0), pivot=(0, 1.32, 0))
    ab.box("tank_base", 0.0, 3.65, 0.0, 13.4, 2.1, 13.4, "dark_steel")
    ab.box("tank_base", 0.0, 3.58, 0.0, 10.6, 1.8, 10.6, "titanium", rot=(0, 45, 0), pivot=(0, 3.58, 0))
    ab.box("tank_base", 0.0, 5.15, 0.0, 13.0, 0.9, 13.0, "brass")
    ab.box("tank_base", 0.0, 5.78, 0.0, 12.2, 0.56, 12.2, "dark_steel")

    # 4 heavy corner leveling pads + anchor bolts (staggered bottom Y!)
    for sx in (-1.0, 1.0):
        for sz in (-1.0, 1.0):
            ab.box("tank_base", sx * 5.9, 0.72, sz * 5.9, 3.0, 1.44, 3.0, "rubber")
            ab.box("tank_base", sx * 5.9, 1.98, sz * 5.9, 2.4, 1.15, 2.4, "titanium")
            ab.box("tank_base", sx * 5.9, 2.86, sz * 5.9, 1.1, 0.64, 1.1, "brass")
            # Corner bolts on upper flange
            ab.box("tank_base", sx * 5.3, 5.92, sz * 5.3, 0.9, 0.64, 0.9, "brass")

    # Front hazard plate + drain spigot + serial indicator
    ab.box("tank_base", 0.0, 1.45, -7.62, 6.8, 1.35, 0.42, "hazard_yellow")
    ab.box("tank_base", 0.0, 3.55, -6.92, 5.4, 1.15, 0.52, "heavy_slate")
    ab.box("tank_base", 0.0, 3.55, -7.24, 3.6, 0.44, 0.24, "status_strip")
    # Rear umbilical drain manifold
    ab.box("tank_base", 0.0, 2.9, 7.12, 5.6, 2.8, 0.92, "cryo_steel")
    ab.box("tank_base", -1.6, 2.9, 7.64, 1.2, 1.2, 0.54, "copper_coil")
    ab.box("tank_base",  1.6, 2.9, 7.64, 1.2, 1.2, 0.54, "brass")
    # 4 corner containment stanchions (outside glass r=5.45) + brass clamp collars
    for sx in (-1.0, 1.0):
        for sz in (-1.0, 1.0):
            ab.box("tank_base", sx * 4.78, 16.0, sz * 4.78, 1.22, 20.6, 1.22, "dark_steel", rot=(0, 45, 0), pivot=(sx * 4.78, 16.0, sz * 4.78))
            ab.box("tank_base", sx * 4.78, 11.4, sz * 4.78, 1.62, 0.92, 1.62, "brass", rot=(0, 45, 0), pivot=(sx * 4.78, 11.4, sz * 4.78))
            ab.box("tank_base", sx * 4.78, 20.6, sz * 4.78, 1.62, 0.92, 1.62, "brass", rot=(0, 45, 0), pivot=(sx * 4.78, 20.6, sz * 4.78))
            # Outer thin titanium vertical conduit wire along rear stanchions
            if sz > 0:
                ab.box("tank_base", sx * 5.62, 16.0, sz * 5.38, 0.44, 19.6, 0.44, "copper_coil")

    # Two thin exterior retaining rings (staggered width so zero coplanar with stanchions!)
    for ry, hgt in ((11.4, 0.52), (20.6, 0.54)):
        ab.box("tank_base", 0.0, ry, -5.84, 9.2, hgt, 0.34, "titanium")
        ab.box("tank_base", 0.0, ry,  5.84, 9.2, hgt, 0.34, "titanium")
        ab.box("tank_base", -5.84, ry, 0.0, 0.34, hgt, 9.2, "titanium")
        ab.box("tank_base",  5.84, ry, 0.0, 0.34, hgt, 9.2, "titanium")

    # --- Octagonal translucent glass cylinder walls (alpha=0.28, y=6.0..26.0) ---
    # 4 cardinal panes + 4 diagonal panes (staggered heights 19.8 vs 19.35 -> zero coplanar!)
    ab.box("tank_glass", 0.0, 16.0, -5.42, 6.2, 19.8, 0.32, "tank_glass")
    ab.box("tank_glass", 0.0, 16.0,  5.42, 6.2, 19.8, 0.32, "tank_glass")
    ab.box("tank_glass", -5.42, 16.0, 0.0, 0.32, 19.8, 6.2, "tank_glass")
    ab.box("tank_glass",  5.42, 16.0, 0.0, 0.32, 19.8, 6.2, "tank_glass")
    for idx, (ang, r_d) in enumerate([(45, 5.18), (135, 5.18), (225, 5.18), (315, 5.18)]):
        rad = math.radians(ang)
        gx = math.sin(rad) * r_d
        gz = math.cos(rad) * r_d
        ab.box("tank_glass", gx, 16.0, gz, 4.9, 19.35, 0.30, "tank_glass", rot=(0, ang, 0), pivot=(gx, 16.0, gz))

    # --- Glowing teal/green containment fluid column (alpha=0.30 so specimen pops inside!) ---
    # Bright bottom diffuser ring & upper meniscus glow disc + translucent column + bubbles
    ab.box("fluid_core", 0.0, 6.45, 0.0, 8.2, 0.68, 8.2, "fluid_glow")
    ab.box("fluid_core", 0.0, 6.45, 0.0, 6.8, 0.44, 6.8, "fluid_glow", rot=(0, 45, 0), pivot=(0, 6.45, 0))
    # Single clean translucent fluid column (avoids nested translucent sorting artifacts in GeckoLib!)
    ab.box("fluid_core", 0.0, 15.6, 0.0, 7.6, 17.8, 7.6, "fluid_body")
    ab.box("fluid_core", 0.0, 24.72, 0.0, 7.9, 0.48, 7.9, "fluid_glow")
    # Rising micro-bubbles kept near lower column so breached drainage settles cleanly in puddle
    for bx, by, bz, sz in ((-2.3, 8.2, -1.7, 0.44), (2.1, 10.6, -1.9, 0.40), (-1.8, 13.8, 1.8, 0.42), (2.3, 18.4, 0.9, 0.36)):
        ab.box("fluid_core", bx, by, bz, sz, sz * 1.06, sz, "fluid_glow")

    # --- Suspended organic crimson Virex specimen inside (r < 3.55!) ---
    spine_pts = [
        (0.0, 22.0, 0.25),
        (0.28, 19.6, -0.4),
        (-0.18, 17.0, -0.15),
        (-0.38, 14.5, 0.32),
        (0.12, 12.2, 0.12),
    ]
    ab.chain("specimen", spine_pts, 2.25, 1.35, ["flesh_crimson", "mycelium_dark", "flesh_raw"])
    # Bulbous cranial mantle + pulsing crimson core nucleus
    ab.box("specimen", 0.12, 20.6, -0.15, 3.85, 4.15, 3.55, "flesh_crimson", rot=(8, 18, -6), pivot=(0.12, 20.6, -0.15))
    ab.box("specimen", 0.12, 22.35, -0.50, 2.75, 2.20, 2.75, "mycelium_dark", rot=(-10, -14, 5), pivot=(0.12, 22.35, -0.50))
    ab.box("specimen", 0.0, 17.5, -0.95, 2.75, 3.10, 2.45, "flesh_raw", rot=(4, 24, 8), pivot=(0.0, 17.5, -0.95))
    ab.box("specimen", 0.0, 17.65, -1.95, 1.48, 1.68, 1.15, "bio_crimson")  # glowing pulsing heart core!
    # Glowing spore nodules on mantle shoulders
    ab.box("specimen", -1.75, 20.1, -1.10, 1.25, 1.35, 1.25, "spore_sac", rot=(12, 22, 0), pivot=(-1.75, 20.1, -1.10))
    ab.box("specimen",  1.85, 19.5, -0.95, 1.12, 1.24, 1.12, "spore_sac", rot=(-10, -18, 8), pivot=(1.85, 19.5, -0.95))
    ab.box("specimen", -1.05, 21.6,  1.35, 1.00, 1.08, 1.00, "nerve_violet", rot=(18, 8, -14), pivot=(-1.05, 21.6, 1.35))
    # 3 pairs of curved ivory/chitin rib-spurs framing torso
    for k, ry in enumerate((19.0, 17.0, 15.1)):
        span = 2.85 - k * 0.34
        for sx in (-1.0, 1.0):
            ab.seg("specimen", (sx * 0.72, ry + 0.42, 0.25), (sx * span, ry - 0.18, -0.92), 0.68, 0.56, "bone_ivory" if k < 2 else "chitin_dark")

    # 4 curling organic hanging tendrils
    t_specs = [
        [( -1.25, 14.5, -0.8), (-2.1, 12.0, -1.6), (-1.35, 9.3, -1.0)],
        [(  1.15, 14.4, -0.7), ( 2.0, 11.7, -1.4), ( 1.25, 9.0, -0.45)],
        [( -0.9,  14.6,  1.0), (-1.8, 12.1,  1.75), (-0.75, 9.6, 1.15)],
        [(  1.0,  14.3,  0.9), ( 1.65, 11.6, 1.65), ( 0.6, 8.8,  0.75)],
    ]
    for idx, pts in enumerate(t_specs):
        ab.chain("specimen_tendrils", pts, 0.96, 0.48, ["mycelium_dark", "flesh_crimson"])
        tx, ty, tz = pts[-1]
        ab.box("specimen_tendrils", tx, ty - 0.38, tz, 0.72, 0.78, 0.72, "spore_sac" if idx % 2 == 0 else "bio_crimson")

    # --- Top cap with pressure manifold valves & red warning beacon (y=25.8..32.0) ---
    ab.box("top_cap", 0.0, 26.25, 0.0, 13.0, 0.9, 13.0, "brass")
    ab.box("top_cap", 0.0, 27.55, 0.0, 13.8, 1.8, 13.8, "dark_steel")
    ab.box("top_cap", 0.0, 27.55, 0.0, 10.9, 1.36, 10.9, "heavy_slate", rot=(0, 45, 0), pivot=(0, 27.55, 0))
    ab.box("top_cap", 0.0, 29.05, 0.0, 11.2, 1.45, 11.2, "titanium")
    ab.box("top_cap", 0.0, 29.95, 0.0, 8.2, 0.72, 8.2, "heavy_slate")

    # Pressure gauge dial on front cap rim
    ab.box("top_cap", 0.0, 27.6, -7.08, 4.4, 2.1, 0.62, "brass")
    ab.box("top_cap", 0.0, 27.6, -7.42, 3.3, 1.08, 0.24, "status_strip")
    # Twin side pressure manifold pipes & brass collars
    for sx in (-1.0, 1.0):
        ab.box("top_cap", sx * 5.2, 29.35, 1.2, 1.65, 1.9, 5.4, "cryo_steel")
        ab.box("top_cap", sx * 6.08, 29.35, 0.0, 0.52, 1.35, 1.35, "copper_coil")
        ab.box("top_cap", sx * 6.08, 29.35, 2.6, 0.52, 1.35, 1.35, "brass")
        ab.seg("top_cap", (sx * 4.4, 30.0, -0.6), (sx * 2.2, 30.15, -0.6), 0.72, 0.72, "copper_coil")
    # Rear exhaust stack nib
    ab.box("top_cap", 0.0, 30.35, 4.8, 3.6, 1.4, 1.8, "dark_steel")
    ab.box("top_cap", -1.0, 31.25, 4.8, 0.9, 0.65, 0.9, "brass")
    ab.box("top_cap",  1.0, 31.25, 4.8, 0.9, 0.65, 0.9, "brass")

    # Rotating brass pressure valve wheel on front-right deck (all faces staggered >= 0.08px!)
    ab.box("valve_wheel", 5.1, 29.95, -2.6, 0.68, 0.92, 0.68, "dark_steel")
    ab.box("valve_wheel", 5.1, 30.65, -2.6, 2.75, 0.28, 0.44, "brass")
    ab.box("valve_wheel", 5.1, 30.65, -2.6, 0.44, 0.44, 2.75, "brass")
    ab.box("valve_wheel", 5.1, 30.65, -3.95, 2.35, 0.60, 0.36, "copper_coil")
    ab.box("valve_wheel", 5.1, 30.65, -1.25, 2.35, 0.60, 0.36, "copper_coil")
    ab.box("valve_wheel", 3.75, 30.65, -2.6, 0.36, 0.76, 2.35, "copper_coil")
    ab.box("valve_wheel", 6.45, 30.65, -2.6, 0.36, 0.76, 2.35, "copper_coil")

    # Central red warning beacon dome (y <= 32.0!)
    ab.box("beacon_lamp", 0.0, 30.52, 0.0, 3.8, 0.56, 3.8, "dark_steel")
    ab.box("beacon_lamp", 0.0, 31.25, 0.0, 2.6, 1.05, 2.6, "beacon_glow")
    ab.box("beacon_lamp", 0.0, 31.86, 0.0, 1.5, 0.28, 1.5, "brass")

    anims = {
        "animation.virex_specimen_tank.idle": {
            "loop": True,
            "animation_length": 4.0,
            "bones": {
                "specimen": {
                    "position": {
                        "0.0": [0, 0, 0],
                        "1.0": [0, 0.82, 0],
                        "2.0": [0, 0.1, 0],
                        "3.0": [0, -0.68, 0],
                        "4.0": [0, 0, 0],
                    },
                    "rotation": {
                        "0.0": [0, 0, 0],
                        "1.0": [3.5, 4.0, 2.5],
                        "2.0": [0, 0, -2.5],
                        "3.0": [-3.0, -4.0, 1.5],
                        "4.0": [0, 0, 0],
                    },
                },
                "specimen_tendrils": {
                    "rotation": {
                        "0.0": [0, 0, 0],
                        "1.0": [8.0, 0, 6.0],
                        "2.0": [-2.0, 0, -7.0],
                        "3.0": [-8.0, 0, 4.0],
                        "4.0": [0, 0, 0],
                    },
                },
                "fluid_core": {
                    "scale": {
                        "0.0": [1.0, 1.0, 1.0],
                        "2.0": [1.015, 1.012, 1.015],
                        "4.0": [1.0, 1.0, 1.0],
                    },
                },
                "valve_wheel": {
                    "rotation": {
                        "0.0": [0, 0, 0],
                        "2.0": [0, 4.0, 0],
                        "4.0": [0, 0, 0],
                    },
                },
            },
        },
        "animation.virex_specimen_tank.breached": {
            "loop": True,
            "animation_length": 2.0,
            "bones": {
                "fluid_core": {
                    "scale": {
                        "0.0": [1.0, 0.22, 1.0],
                        "2.0": [1.0, 0.22, 1.0],
                    },
                },
                "specimen": {
                    "position": {
                        "0.0": [0.35, -4.9, -0.55],
                        "1.0": [0.45, -5.05, -0.6],
                        "2.0": [0.35, -4.9, -0.55],
                    },
                    "rotation": {
                        "0.0": [22, 14, -16],
                        "1.0": [24, 16, -18],
                        "2.0": [22, 14, -16],
                    },
                },
                "specimen_tendrils": {
                    "rotation": {
                        "0.0": [-18, 0, 14],
                        "1.0": [-22, 0, 18],
                        "2.0": [-18, 0, 14],
                    },
                },
                "beacon_lamp": {
                    "scale": {
                        "0.0": [1.0, 1.0, 1.0],
                        "0.5": [1.14, 1.08, 1.14],
                        "1.0": [1.0, 1.0, 1.0],
                        "1.5": [1.14, 1.08, 1.14],
                        "2.0": [1.0, 1.0, 1.0],
                    },
                },
            },
        },
    }
    return ab, anims


# ---------------------------------------------------------------------------
# 2. A.R.I.A. SERVER RACK (16 x 32 x 16 px, 256x256)
# ---------------------------------------------------------------------------
def build_aria_server_rack() -> tuple[AssetBuilder, dict]:
    ab = AssetBuilder("aria_server_rack", 256, 256)
    ab.add_bone("root", None, (0.0, 0.0, 0.0))
    ab.add_bone("cabinet_frame", "root", (0.0, 0.0, 0.0))
    ab.add_bone("blade_bay_upper", "root", (-5.4, 21.6, -5.4))
    ab.add_bone("blade_bay_lower", "root", (0.0, 10.6, -5.4))
    ab.add_bone("cool_fan_1", "root", (-3.2, 30.8, 0.6))
    ab.add_bone("cool_fan_2", "root", (3.2, 30.8, 0.6))

    # --- Heavy armored cabinet frame (y=0..32.0) ---
    ab.box("cabinet_frame", 0.0, 1.42, 0.0, 15.0, 2.56, 14.8, "heavy_slate")
    ab.box("cabinet_frame", 0.0, 3.05, 0.0, 14.2, 0.9, 14.0, "dark_steel")
    for sx in (-1.0, 1.0):
        for sz in (-1.0, 1.0):
            ab.box("cabinet_frame", sx * 6.0, 0.42, sz * 5.8, 2.6, 0.84, 2.6, "rubber")
            ab.box("cabinet_frame", sx * 6.2, 1.48, sz * 6.2, 1.5, 1.25, 1.5, "brass")
    # Front bottom hazard kickplate
    ab.box("cabinet_frame", 0.0, 1.45, -7.52, 10.2, 1.15, 0.34, "kick_strip")

    # 4 heavy corner upright pillars (y=3.4..29.4)
    for sx in (-1.0, 1.0):
        for sz in (-1.0, 1.0):
            ab.box("cabinet_frame", sx * 6.55, 16.4, sz * 6.45, 2.1, 26.0, 2.1, "heavy_slate")
            ab.box("cabinet_frame", sx * 7.22, 16.4, sz * 6.05, 0.92, 24.4, 0.86, "titanium")

    # Recessed solid inner core chassis backing (so front blades sit deep in recessed bays!)
    ab.box("cabinet_frame", 0.0, 16.4, 1.15, 11.4, 25.4, 10.6, "dark_steel")
    # Front horizontal divider shelf between upper and lower bays + header bezel
    ab.box("cabinet_frame", 0.0, 16.1, -5.85, 11.8, 1.4, 2.3, "heavy_slate")
    ab.box("cabinet_frame", 0.0, 28.05, -5.92, 12.0, 1.65, 2.45, "titanium")
    # A.R.I.A. glowing header nameplate strip
    ab.box("cabinet_frame", 0.0, 28.05, -7.24, 7.6, 0.68, 0.28, "header_led")
    ab.box("cabinet_frame", -4.7, 28.05, -7.22, 0.85, 0.56, 0.24, "led_amber")
    ab.box("cabinet_frame",  4.7, 28.05, -7.22, 0.85, 0.56, 0.24, "led_emerald")

    # Recessed side panels with angled cooling louvres (5 slats per side!)
    for sx in (-1.0, 1.0):
        ab.box("cabinet_frame", sx * 6.18, 16.4, 0.2, 0.64, 23.8, 9.6, "dark_glass")
        for k in range(5):
            ly = 7.4 + k * 4.4
            ab.box("cabinet_frame", sx * 7.05, ly, 0.2, 0.72, 1.05, 8.6, "dark_steel", rot=(0, 0, sx * 22), pivot=(sx * 7.05, ly, 0.2))
            ab.box("cabinet_frame", sx * 7.02, ly + 1.55, 0.2, 0.42, 0.52, 8.2, "titanium")
        # Glowing vertical side thermal strip near front edge
        ab.box("cabinet_frame", sx * 7.18, 22.0, -4.65, 0.34, 8.6, 0.42, "led_cyan")

    # Top armored deck with dual recessed turbine fan shrouds + lifting lugs (y <= 32.0!)
    ab.box("cabinet_frame", 0.0, 29.75, 0.0, 15.6, 1.7, 15.2, "heavy_slate")
    ab.box("cabinet_frame", 0.0, 30.92, -5.85, 13.8, 0.96, 2.8, "titanium")
    ab.box("cabinet_frame", 0.0, 30.92,  6.15, 13.8, 0.80, 2.4, "titanium")
    ab.box("cabinet_frame", -6.5, 30.92, 0.2, 2.2, 0.64, 9.6, "dark_steel")
    ab.box("cabinet_frame",  6.5, 30.92, 0.2, 2.2, 0.64, 9.6, "dark_steel")
    ab.box("cabinet_frame", 0.0, 30.92, 0.2, 1.05, 0.46, 9.4, "dark_steel")
    # Lifting lugs on top corners
    for sx in (-1.0, 1.0):
        for sz in (-1.0, 1.0):
            ab.box("cabinet_frame", sx * 6.4, 31.6, sz * 6.1, 1.15, 0.72, 1.45, "brass")

    # Rear cabling conduit, busbar clamps, and UPS power junction
    ab.box("cabinet_frame", 0.0, 16.4, 6.95, 11.2, 23.6, 0.92, "dark_steel")
    ab.box("cabinet_frame", -3.4, 15.8, 7.62, 1.65, 23.2, 0.72, "rubber")
    ab.box("cabinet_frame", -1.4, 16.0, 7.56, 0.92, 22.0, 0.62, "copper_coil")
    ab.box("cabinet_frame",  3.2, 12.2, 7.58, 3.6, 12.8, 0.68, "cryo_steel")
    ab.box("cabinet_frame",  3.2, 21.8, 7.54, 3.2, 4.4, 0.64, "heavy_slate")
    ab.box("cabinet_frame",  3.2, 21.8, 7.90, 2.1, 0.62, 0.24, "led_emerald")
    for cy in (8.0, 14.5, 21.0, 26.2):
        ab.box("cabinet_frame", -2.4, cy, 7.74, 4.2, 0.68, 0.66, "brass")

    # --- Upper blade chassis trays (5 blades, recessed at z=-5.4..-3.9!) ---
    for i in range(5):
        by = 17.85 + i * 2.02
        ab.box("blade_bay_upper", 0.0, by, -4.65, 10.6, 1.56, 1.9, "dark_steel")
        ab.box("blade_bay_upper", 0.0, by, -5.68, 9.6, 1.18, 0.34, "heavy_slate")
        # Rack-ear handles
        ab.box("blade_bay_upper", -4.35, by, -5.98, 0.56, 0.96, 0.42, "titanium")
        ab.box("blade_bay_upper",  4.35, by, -5.98, 0.56, 0.96, 0.42, "titanium")
        # Cooling slot slats
        ab.box("blade_bay_upper", -1.45, by, -5.90, 4.1, 0.56, 0.16, "dark_glass")
        # Status LED bars (cyan/amber/emerald variety!)
        led_mat = ["led_cyan", "led_emerald", "led_amber", "led_cyan", "led_amber"][i]
        ab.box("blade_bay_upper", 2.15, by + 0.18, -5.92, 2.4, 0.28, 0.18, led_mat)
        ab.box("blade_bay_upper", 2.75, by - 0.24, -5.92, 1.2, 0.24, 0.16, "led_cyan" if i % 2 == 0 else "led_emerald")

    # --- Lower blade chassis trays (4 thicker power/storage bays + lower grille!) ---
    for i in range(4):
        by = 5.45 + i * 2.75
        ab.box("blade_bay_lower", 0.0, by, -4.62, 10.6, 2.18, 1.95, "dark_steel")
        ab.box("blade_bay_lower", 0.0, by, -5.68, 9.6, 1.72, 0.36, "titanium" if i == 0 else "heavy_slate")
        ab.box("blade_bay_lower", -4.35, by, -6.00, 0.62, 1.24, 0.44, "brass" if i == 0 else "titanium")
        ab.box("blade_bay_lower",  4.35, by, -6.00, 0.62, 1.24, 0.44, "brass" if i == 0 else "titanium")
        # Wide lower intake vent bar
        ab.box("blade_bay_lower", -1.2, by, -5.92, 4.6, 0.92, 0.18, "dark_glass")
        # LED strip pair
        led_l = ["led_emerald", "led_cyan", "led_amber", "led_cyan"][i]
        ab.box("blade_bay_lower", 2.35, by + 0.34, -5.92, 2.1, 0.30, 0.18, led_l)
        ab.box("blade_bay_lower", 2.35, by - 0.30, -5.92, 1.5, 0.26, 0.18, "led_amber" if i % 2 == 0 else "led_emerald")

    # --- Twin spinning top exhaust turbine fans ---
    for fname, fx in (("cool_fan_1", -3.2), ("cool_fan_2", 3.2)):
        ab.box(fname, fx, 30.86, 0.6, 1.1, 0.56, 1.1, "brass")
        for ang in (0, 90, 180, 270):
            rad = math.radians(ang)
            bx = fx + math.sin(rad) * 1.35
            bz = 0.6 + math.cos(rad) * 1.35
            ab.box(fname, bx, 30.82, bz, 0.72, 0.22, 1.75, "titanium", rot=(12, ang, 0), pivot=(bx, 30.82, bz))

    anims = {
        "animation.aria_server_rack.idle": {
            "loop": True,
            "animation_length": 3.0,
            "bones": {
                "cool_fan_1": {
                    "rotation": {"0.0": [0, 0, 0], "3.0": [0, 360, 0]},
                },
                "cool_fan_2": {
                    "rotation": {"0.0": [0, 0, 0], "3.0": [0, -360, 0]},
                },
            },
        },
        "animation.aria_server_rack.damaged": {
            "loop": True,
            "animation_length": 2.0,
            "bones": {
                "blade_bay_upper": {
                    "position": {"0.0": [0.18, -0.25, -1.15], "2.0": [0.18, -0.25, -1.15]},
                    "rotation": {"0.0": [5, 11, -3], "1.0": [5.8, 11.4, -3.4], "2.0": [5, 11, -3]},
                },
                "cool_fan_1": {
                    "rotation": {"0.0": [0, 0, 0], "0.4": [0, 14, 0], "0.8": [0, 6, 0], "2.0": [0, 10, 0]},
                },
                "cool_fan_2": {
                    "rotation": {"0.0": [0, 0, 0], "1.0": [0, -45, 0], "2.0": [0, -75, 0]},
                },
            },
        },
    }
    return ab, anims


# ---------------------------------------------------------------------------
# 3. CRYO MANIFOLD CONSOLE (16 x 16 x 16 px, 256x256)
# ---------------------------------------------------------------------------
def build_cryo_manifold_console() -> tuple[AssetBuilder, dict]:
    ab = AssetBuilder("cryo_manifold_console", 256, 256)
    ab.add_bone("root", None, (0.0, 0.0, 0.0))
    ab.add_bone("pedestal_base", "root", (0.0, 0.0, 0.0))
    ab.add_bone("console_deck", "root", (0.0, 8.6, -1.0), rotation=(20, 0, 0))
    ab.add_bone("monitor_hood", "root", (0.0, 11.2, 2.5), rotation=(-22, 0, 0))
    ab.add_bone("status_beacon", "monitor_hood", (5.5, 14.3, 2.8))
    ab.add_bone("dial_knob", "console_deck", (4.5, 9.45, -2.1))

    # --- Steel pedestal base (y=0..8.6) ---
    ab.box("pedestal_base", 0.0, 0.72, 0.2, 13.8, 1.44, 12.6, "heavy_slate")
    ab.box("pedestal_base", 0.0, 1.65, 0.4, 11.8, 0.62, 10.6, "dark_steel")
    for sx in (-1.0, 1.0):
        for sz in (-1.0, 1.0):
            ab.box("pedestal_base", sx * 5.8, 1.56, sz * 5.1 + 0.2, 1.15, 0.56, 1.15, "brass")
    # Main tapered steel pedestal body
    ab.box("pedestal_base", 0.0, 4.95, 0.85, 9.6, 6.2, 8.2, "dark_steel")
    # Side titanium armor ribs
    for sx in (-1.0, 1.0):
        ab.box("pedestal_base", sx * 5.05, 4.95, 0.85, 0.72, 5.4, 6.4, "titanium")
    # Front vented service hatch + handle + hazard trim
    ab.box("pedestal_base", 0.0, 1.12, -6.22, 8.8, 0.72, 0.34, "hazard_yellow")
    ab.box("pedestal_base", 0.0, 4.85, -3.42, 6.6, 4.8, 0.44, "heavy_slate")
    for k in range(3):
        ab.box("pedestal_base", 0.0, 3.6 + k * 1.15, -3.72, 4.8, 0.44, 0.22, "dark_glass")
    ab.box("pedestal_base", 2.35, 5.85, -3.88, 0.46, 0.82, 0.32, "brass")
    # Rear umbilical access panel
    ab.box("pedestal_base", 0.0, 4.8, 5.12, 6.8, 4.8, 0.56, "heavy_slate")
    ab.box("pedestal_base", -1.6, 5.2, 5.56, 1.35, 3.4, 0.52, "copper_coil")
    ab.box("pedestal_base",  1.6, 5.2, 5.56, 1.35, 3.4, 0.52, "cryo_steel")
    # Upper support neck yoke bridging pedestal to angled deck & hood
    ab.box("pedestal_base", 0.0, 8.45, 0.8, 8.2, 1.4, 6.8, "titanium")
    for sx in (-1.0, 1.0):
        ab.box("pedestal_base", sx * 4.5, 9.65, 2.5, 1.1, 2.8, 2.0, "heavy_slate")

    # Side armored cable socket (+X) & cryo pipe coupler (-X)
    ab.box("pedestal_base", 5.85, 5.1, 0.8, 1.1, 2.4, 2.4, "brass")
    ab.box("pedestal_base", 6.62, 5.1, 0.8, 0.72, 1.65, 1.65, "plasma_cyan")
    ab.box("pedestal_base", 7.12, 4.1, 0.8, 0.78, 2.8, 0.92, "rubber", rot=(0, 0, -18), pivot=(7.12, 4.1, 0.8))
    ab.box("pedestal_base", -5.92, 5.1, 0.8, 1.2, 2.1, 2.1, "cryo_steel")
    ab.box("pedestal_base", -6.75, 5.1, 0.8, 0.68, 1.5, 1.5, "copper_coil")
    ab.box("pedestal_base", -7.25, 3.7, 0.8, 0.72, 3.0, 0.82, "cryo_steel", rot=(0, 0, 16), pivot=(-7.25, 3.7, 0.8))

    # --- Angled illuminated keyboard deck (bone tilted +20 deg X -> slopes toward -Z operator!) ---
    ab.box("console_deck", 0.0, 8.6, -1.8, 13.8, 1.25, 6.8, "dark_steel")
    ab.box("console_deck", 0.0, 8.95, -5.05, 14.16, 0.72, 0.78, "titanium")
    ab.box("console_deck", -6.52, 9.05, -1.75, 0.68, 0.76, 6.2, "hazard_yellow")
    ab.box("console_deck",  6.52, 9.05, -1.75, 0.68, 0.76, 6.2, "hazard_yellow")
    # Recessed illuminated key bed + 3 sculpted key rows
    ab.box("console_deck", -1.65, 9.28, -2.05, 8.2, 0.24, 4.1, "dark_glass")
    ab.box("console_deck", -1.65, 9.39, -2.05, 7.6, 0.14, 3.4, "data_teal")
    for row in range(3):
        rz = -3.15 + row * 1.12
        for col in range(6):
            kx = -4.65 + col * 1.22
            mat_k = "plasma_cyan" if (row == 2 and col == 5) else ("spark_amber" if (row == 0 and col == 0) else "white_ceramic")
            ab.box("console_deck", kx, 9.52, rz, 0.92, 0.24, 0.72, mat_k)
    # Right side indicator cluster + trackball housing
    ab.box("console_deck", 4.5, 9.32, -0.45, 2.7, 0.34, 1.4, "heavy_slate")
    ab.box("console_deck", 3.9, 9.54, -0.45, 0.75, 0.18, 0.56, "plasma_cyan")
    ab.box("console_deck", 5.0, 9.54, -0.45, 0.75, 0.18, 0.56, "spark_amber")
    # Rotary manifold dial knob (animatable!)
    ab.box("dial_knob", 4.5, 9.48, -2.55, 2.1, 0.32, 2.1, "heavy_slate")
    ab.box("dial_knob", 4.5, 9.86, -2.55, 1.5, 0.62, 1.5, "brass")
    ab.box("dial_knob", 4.5, 10.22, -3.12, 0.34, 0.18, 0.62, "plasma_cyan")

    # --- Sloped armored dual-screen monitor hood (bone tilted -22 deg X -> faces -Z & up!) ---
    ab.box("monitor_hood", 0.0, 12.2, 2.65, 14.4, 4.9, 3.0, "titanium")
    ab.box("monitor_hood", 0.0, 12.1, 4.35, 11.4, 3.6, 0.82, "heavy_slate")
    # Top armored visor brow + side cheek plates
    ab.box("monitor_hood", 0.0, 14.72, 1.45, 14.6, 0.72, 2.25, "heavy_slate")
    for sx in (-1.0, 1.0):
        ab.box("monitor_hood", sx * 7.05, 12.15, 1.65, 0.68, 4.3, 2.2, "dark_steel")
    # Rear cooling heatsink fins on back of hood
    for k in range(5):
        ab.box("monitor_hood", -3.6 + k * 1.8, 12.15, 4.98, 0.58, 2.8, 0.64, "dark_steel")
    # Recessed dual telemetry bezel + glowing screens!
    ab.box("monitor_hood", 0.0, 12.15, 1.02, 12.6, 3.7, 0.36, "dark_glass")
    ab.box("monitor_hood", 0.0, 12.15, 0.76, 0.72, 3.45, 0.42, "heavy_slate")  # center divider bar
    # Left screen: cryo telemetry bars (cyan / teal)
    ab.box("monitor_hood", -3.22, 12.15, 0.82, 5.2, 2.95, 0.16, "screen_bg")
    for k, h in enumerate((1.1, 1.8, 1.4, 2.2, 1.6)):
        ab.box("monitor_hood", -5.0 + k * 0.9, 10.95 + h * 0.5, 0.71, 0.62, h, 0.14, "plasma_cyan" if k != 3 else "data_teal")
    # Right screen: manifold pressure schematic (amber / cyan)
    ab.box("monitor_hood", 3.22, 12.15, 0.82, 5.2, 2.95, 0.16, "screen_bg")
    ab.box("monitor_hood", 3.22, 12.75, 0.71, 4.1, 0.44, 0.14, "plasma_cyan")
    ab.box("monitor_hood", 2.45, 11.75, 0.71, 2.55, 0.42, 0.14, "spark_amber")
    ab.box("monitor_hood", 4.45, 11.75, 0.71, 1.25, 0.42, 0.14, "data_teal")
    ab.box("monitor_hood", 3.22, 11.05, 0.71, 3.8, 0.32, 0.14, "data_teal")

    # Small side status beacon nib (stays <= 16.0!)
    ab.box("status_beacon", 5.5, 14.95, 2.8, 1.15, 0.68, 1.15, "brass")
    ab.box("status_beacon", 5.5, 15.58, 2.8, 0.76, 0.68, 0.76, "data_teal")

    anims = {
        "animation.cryo_manifold_console.idle": {
            "loop": True,
            "animation_length": 4.0,
            "bones": {
                "dial_knob": {
                    "rotation": {
                        "0.0": [0, -32, 0],
                        "2.0": [0, 32, 0],
                        "4.0": [0, -32, 0],
                    },
                },
                "status_beacon": {
                    "scale": {
                        "0.0": [1.0, 1.0, 1.0],
                        "2.0": [1.12, 1.06, 1.12],
                        "4.0": [1.0, 1.0, 1.0],
                    },
                },
            },
        },
    }
    return ab, anims


# ---------------------------------------------------------------------------
# Blockstates, particle block model, and builtin/entity item display models
# ---------------------------------------------------------------------------
def write_block_jsons(block_id: str, tall: bool = True):
    bs = {
        "variants": {
            "facing=north": {"model": f"basenexus:block/{block_id}"},
            "facing=south": {"model": f"basenexus:block/{block_id}", "y": 180},
            "facing=west":  {"model": f"basenexus:block/{block_id}", "y": 270},
            "facing=east":  {"model": f"basenexus:block/{block_id}", "y": 90},
        }
    }
    bm = {"textures": {"particle": f"basenexus:block/{block_id}"}}
    if tall:
        im = {
            "parent": "minecraft:builtin/entity",
            "display": {
                "thirdperson_righthand": {"rotation": [72, 45, 0], "translation": [0.0, 2.0, 0.0], "scale": [0.36, 0.36, 0.36]},
                "thirdperson_lefthand":  {"rotation": [72, 45, 0], "translation": [0.0, 2.0, 0.0], "scale": [0.36, 0.36, 0.36]},
                "firstperson_righthand": {"rotation": [0, 145, 0], "translation": [0.0, -0.4, 0.0], "scale": [0.38, 0.38, 0.38]},
                "firstperson_lefthand":  {"rotation": [0, 145, 0], "translation": [0.0, -0.4, 0.0], "scale": [0.38, 0.38, 0.38]},
                "ground":                {"rotation": [0, 0, 0],   "translation": [0.0, 2.0, 0.0], "scale": [0.28, 0.28, 0.28]},
                "gui":                   {"rotation": [26, 222, 0],"translation": [0.0, -3.2, 0.0],"scale": [0.44, 0.44, 0.44]},
                "head":                  {"rotation": [0, 0, 0],   "translation": [0.0, 12.0, 0.0],"scale": [0.6, 0.6, 0.6]},
                "fixed":                 {"rotation": [0, 180, 0], "translation": [0.0, -4.0, 0.0],"scale": [0.48, 0.48, 0.48]},
            },
        }
    else:
        im = {
            "parent": "minecraft:builtin/entity",
            "display": {
                "thirdperson_righthand": {"rotation": [75, 45, 0], "translation": [0.0, 2.5, 0.0], "scale": [0.375, 0.375, 0.375]},
                "thirdperson_lefthand":  {"rotation": [75, 45, 0], "translation": [0.0, 2.5, 0.0], "scale": [0.375, 0.375, 0.375]},
                "firstperson_righthand": {"rotation": [0, 135, 0], "translation": [0.0, 0.0, 0.0], "scale": [0.40, 0.40, 0.40]},
                "firstperson_lefthand":  {"rotation": [0, 135, 0], "translation": [0.0, 0.0, 0.0], "scale": [0.40, 0.40, 0.40]},
                "ground":                {"rotation": [0, 0, 0],   "translation": [0.0, 3.0, 0.0], "scale": [0.25, 0.25, 0.25]},
                "gui":                   {"rotation": [30, 225, 0],"translation": [0.0, 0.0, 0.0], "scale": [0.625, 0.625, 0.625]},
                "head":                  {"rotation": [0, 0, 0],   "translation": [0.0, 14.0, 0.0],"scale": [1.0, 1.0, 1.0]},
                "fixed":                 {"rotation": [0, 180, 0], "translation": [0.0, 0.0, 0.0], "scale": [0.50, 0.50, 0.50]},
            },
        }
    for sub, data in (
        (os.path.join("blockstates", f"{block_id}.json"), bs),
        (os.path.join("models", "block", f"{block_id}.json"), bm),
        (os.path.join("models", "item", f"{block_id}.json"), im),
    ):
        fp = os.path.join(ASSETS, sub)
        os.makedirs(os.path.dirname(fp), exist_ok=True)
        with open(fp, "w", encoding="utf-8", newline="\n") as f:
            json.dump(data, f, indent=2)
    print(f"[JSON] {block_id} blockstate + block model + item model written")


def main():
    # Pre-audit all 3 assets together before baking
    vt_ab, vt_anims = build_virex_specimen_tank()
    sr_ab, sr_anims = build_aria_server_rack()
    cm_ab, cm_anims = build_cryo_manifold_console()
    vt_rep = audit_asset(vt_ab, plane_tol=0.04, check_uv=False)
    sr_rep = audit_asset(sr_ab, plane_tol=0.04, check_uv=False)
    cm_rep = audit_asset(cm_ab, plane_tol=0.04, check_uv=False)
    print(f"[VIREX TANK]   cubes={vt_rep['cubes']} bones={len(vt_ab.bone_meta)} cop={vt_rep['same_normal_coplanar']} neg={vt_rep['neg_sz']}")
    print(f"[SERVER RACK]  cubes={sr_rep['cubes']} bones={len(sr_ab.bone_meta)} cop={sr_rep['same_normal_coplanar']} neg={sr_rep['neg_sz']}")
    print(f"[CRYO CONSOLE] cubes={cm_rep['cubes']} bones={len(cm_ab.bone_meta)} cop={cm_rep['same_normal_coplanar']} neg={cm_rep['neg_sz']}")
    assert vt_rep["neg_sz"] == 0 and vt_rep["same_normal_coplanar"] == 0, f"virex_specimen_tank audit failed: {vt_rep}"
    assert sr_rep["neg_sz"] == 0 and sr_rep["same_normal_coplanar"] == 0, f"aria_server_rack audit failed: {sr_rep}"
    assert cm_rep["neg_sz"] == 0 and cm_rep["same_normal_coplanar"] == 0, f"cryo_manifold_console audit failed: {cm_rep}"

    # ===================================================================
    # 1. VIREX SPECIMEN TANK (16x32x16px, 256x256, intact + breached!)
    # ===================================================================
    clear_scene()
    vt_fill = pack_uvs(vt_ab, pad=1)
    vt_rep2 = audit_asset(vt_ab, plane_tol=0.04, check_uv=True)
    assert vt_rep2["bad_uv"] == 0, f"virex_specimen_tank bad_uv={vt_rep2['bad_uv']}"

    vt_variants = {
        "virex_specimen_tank": {
            "mycelium_dark": ((0.300, 0.048, 0.085), 0.04, 0.56, (0.28, 0.04, 0.07), 0.95, 1.5, 2.2, 0.06),
            "flesh_crimson": ((0.760, 0.115, 0.155), 0.04, 0.38, (0.95, 0.14, 0.18), 1.85, 1.4, 1.8, 0.08),
            "flesh_raw":     ((0.920, 0.210, 0.220), 0.06, 0.30, (1.00, 0.22, 0.20), 2.35, 1.8, 0.0, 0.08),
            "bone_ivory":    ((0.940, 0.870, 0.720), 0.04, 0.40, (0.92, 0.82, 0.62), 1.55, 1.2, 0.0, 0.08),
            "chitin_dark":   ((0.360, 0.195, 0.225), 0.24, 0.34, (0.20, 0.08, 0.10), 0.65, 1.1, 1.4, 0.08),
            "tank_glass":    ((0.055, 0.260, 0.220), 0.02, 0.08, (0.02, 0.14, 0.11), 0.30, 0.9, 1.2, 0.04),
            "fluid_body":    ((0.015, 0.320, 0.230), 0.00, 0.10, (0.02, 0.42, 0.29), 0.62, 0.8, 1.4, 0.02),
            "fluid_glow":    ((0.080, 0.980, 0.680), 0.00, 0.08, (0.10, 1.00, 0.70), 4.8, 0.8, 0.0, 0.0),
            "status_strip":  ((0.080, 0.920, 0.720), 0.00, 0.12, (0.10, 0.94, 0.74), 4.8, 0.9, 0.0, 0.0),
            "beacon_glow":   ((0.980, 0.110, 0.120), 0.00, 0.10, (1.00, 0.12, 0.14), 5.2, 0.9, 0.0, 0.0),
        },
        "virex_specimen_tank_breached": {
            "heavy_slate":   ((0.125, 0.105, 0.112), 0.54, 0.50, (0, 0, 0), 0.0, 0.85, 0.0, 0.06),
            "dark_steel":    ((0.200, 0.185, 0.198), 0.66, 0.42, (0, 0, 0), 0.0, 0.90, 0.0, 0.08),
            "mycelium_dark": ((0.280, 0.045, 0.080), 0.04, 0.56, (0.26, 0.04, 0.07), 0.90, 1.5, 2.2, 0.06),
            "flesh_crimson": ((0.740, 0.110, 0.145), 0.04, 0.38, (0.92, 0.13, 0.16), 1.80, 1.4, 1.8, 0.08),
            "flesh_raw":     ((0.900, 0.200, 0.210), 0.06, 0.30, (0.98, 0.20, 0.18), 2.30, 1.8, 0.0, 0.08),
            "bone_ivory":    ((0.940, 0.870, 0.720), 0.04, 0.40, (0.90, 0.80, 0.60), 1.50, 1.2, 0.0, 0.08),
            "chitin_dark":   ((0.360, 0.195, 0.225), 0.24, 0.34, (0.20, 0.08, 0.10), 0.65, 1.1, 1.4, 0.08),
            "tank_glass":    ((0.140, 0.220, 0.200), 0.04, 0.18, (0.30, 0.05, 0.06), 0.38, 0.9, 1.2, 0.06),
            "fluid_body":    ((0.140, 0.280, 0.180), 0.02, 0.20, (0.16, 0.32, 0.18), 0.65, 1.1, 1.8, 0.03),
            "fluid_glow":    ((0.860, 0.140, 0.160), 0.00, 0.14, (0.94, 0.16, 0.18), 3.8, 1.0, 0.0, 0.0),
            "status_strip":  ((0.980, 0.085, 0.100), 0.00, 0.12, (1.00, 0.10, 0.12), 5.4, 0.9, 0.0, 0.0),
            "beacon_glow":   ((1.000, 0.080, 0.095), 0.00, 0.08, (1.00, 0.08, 0.10), 6.0, 0.8, 0.0, 0.0),
        },
    }
    vt_paths = {}
    for vn, ov in vt_variants.items():
        clear_scene()
        configure_cycles(samples=24)
        tp = os.path.join(ASSETS, "textures", "block", f"{vn}.png")
        gp = os.path.join(ASSETS, "textures", "block", f"{vn}_glowmask.png")
        mats_v = make_materials(ov)
        if vn.endswith("_breached"):
            inject_cracked_glass_shader(mats_v["tank_glass"], base_rgb=(0.14, 0.26, 0.23), crack_rgb=(0.92, 0.14, 0.18))
        obj_v = build_blender_mesh(vt_ab, mats_v)
        bake_textures_with_alpha(
            vt_ab, obj_v, mats_v, tp, gp, 256, 256,
            glass_alpha_map={"tank_glass": 0.14 if not vn.endswith("_breached") else 0.24, "fluid_body": 0.14},
            glow_alpha_scale_map={"tank_glass": 0.14, "fluid_body": 0.14, "flesh_crimson": 0.38, "flesh_raw": 0.52, "bone_ivory": 0.24},
        )
        vt_paths[vn] = (tp, gp)

    export_geo(vt_ab, os.path.join(ASSETS, "geo", "block", "virex_specimen_tank.geo.json"), visible_bounds=(1.8, 3.6, (0.0, 1.5, 0.0)))
    export_anim(vt_anims, os.path.join(ASSETS, "animations", "block", "virex_specimen_tank.animation.json"))
    write_block_jsons("virex_specimen_tank", tall=True)

    # ===================================================================
    # 2. A.R.I.A. SERVER RACK (16x32x16px, 256x256, intact + damaged!)
    # ===================================================================
    clear_scene()
    sr_fill = pack_uvs(sr_ab, pad=1)
    sr_rep2 = audit_asset(sr_ab, plane_tol=0.04, check_uv=True)
    assert sr_rep2["bad_uv"] == 0, f"aria_server_rack bad_uv={sr_rep2['bad_uv']}"

    sr_variants = {
        "aria_server_rack": {
            "kick_strip":  ((0.880, 0.610, 0.055), 0.12, 0.36, (0, 0, 0), 0.0, 1.2, 0.0, 0.09),
            "header_led":  ((0.080, 0.840, 1.000), 0.00, 0.10, (0.10, 0.86, 1.00), 5.2, 0.9, 0.0, 0.0),
            "led_cyan":    ((0.080, 0.840, 1.000), 0.00, 0.10, (0.10, 0.86, 1.00), 5.0, 0.9, 0.0, 0.0),
            "led_amber":   ((1.000, 0.600, 0.060), 0.00, 0.12, (1.00, 0.62, 0.08), 5.0, 1.0, 0.0, 0.0),
            "led_emerald": ((0.080, 0.920, 0.480), 0.00, 0.12, (0.10, 0.94, 0.50), 4.8, 1.0, 0.0, 0.0),
        },
        "aria_server_rack_damaged": {
            "heavy_slate": ((0.072, 0.068, 0.070), 0.42, 0.64, (0, 0, 0), 0.0, 1.1, 0.0, 0.04),
            "dark_steel":  ((0.125, 0.118, 0.122), 0.54, 0.58, (0, 0, 0), 0.0, 1.2, 0.0, 0.05),
            "titanium":    ((0.265, 0.258, 0.255), 0.68, 0.46, (0, 0, 0), 0.0, 1.1, 0.0, 0.06),
            "kick_strip":  ((0.460, 0.240, 0.045), 0.16, 0.62, (0, 0, 0), 0.0, 1.6, 0.0, 0.05),
            "header_led":  ((0.980, 0.095, 0.105), 0.00, 0.12, (1.00, 0.10, 0.12), 5.4, 1.0, 0.0, 0.0),
            "led_cyan":    ((0.045, 0.062, 0.072), 0.15, 0.42, (0, 0, 0), 0.0, 1.2, 0.0, 0.0),  # dead bay!
            "led_amber":   ((1.000, 0.480, 0.040), 0.00, 0.12, (1.00, 0.50, 0.06), 5.6, 1.1, 0.0, 0.0),  # sparking fault!
            "led_emerald": ((0.960, 0.110, 0.100), 0.00, 0.14, (0.98, 0.12, 0.10), 4.6, 1.0, 0.0, 0.0),  # alert red!
        },
    }
    sr_paths = {}
    for vn, ov in sr_variants.items():
        clear_scene()
        configure_cycles(samples=24)
        tp = os.path.join(ASSETS, "textures", "block", f"{vn}.png")
        gp = os.path.join(ASSETS, "textures", "block", f"{vn}_glowmask.png")
        mats_v = make_materials(ov)
        obj_v = build_blender_mesh(sr_ab, mats_v)
        bake_textures_with_alpha(sr_ab, obj_v, mats_v, tp, gp, 256, 256)
        sr_paths[vn] = (tp, gp)

    export_geo(sr_ab, os.path.join(ASSETS, "geo", "block", "aria_server_rack.geo.json"), visible_bounds=(1.8, 3.6, (0.0, 1.5, 0.0)))
    export_anim(sr_anims, os.path.join(ASSETS, "animations", "block", "aria_server_rack.animation.json"))
    write_block_jsons("aria_server_rack", tall=True)

    # ===================================================================
    # 3. CRYO MANIFOLD CONSOLE (16x16x16px, 256x256)
    # ===================================================================
    clear_scene()
    cm_fill = pack_uvs(cm_ab, pad=1)
    cm_rep2 = audit_asset(cm_ab, plane_tol=0.04, check_uv=True)
    assert cm_rep2["bad_uv"] == 0, f"cryo_manifold_console bad_uv={cm_rep2['bad_uv']}"

    configure_cycles(samples=24)
    cm_tex = os.path.join(ASSETS, "textures", "block", "cryo_manifold_console.png")
    cm_glow = os.path.join(ASSETS, "textures", "block", "cryo_manifold_console_glowmask.png")
    cm_ov = {"screen_bg": ((0.022, 0.068, 0.095), 0.12, 0.12, (0.03, 0.14, 0.20), 0.72, 1.2, 0.0, 0.05)}
    mats_cm = make_materials(cm_ov)
    obj_cm = build_blender_mesh(cm_ab, mats_cm)
    bake_textures_with_alpha(cm_ab, obj_cm, mats_cm, cm_tex, cm_glow, 256, 256)

    export_geo(cm_ab, os.path.join(ASSETS, "geo", "block", "cryo_manifold_console.geo.json"), visible_bounds=(1.6, 1.8, (0.0, 0.7, 0.0)))
    export_anim(cm_anims, os.path.join(ASSETS, "animations", "block", "cryo_manifold_console.animation.json"))
    write_block_jsons("cryo_manifold_console", tall=False)

    # ===================================================================
    # 4. RENDER CRISP 3x2 CYCLES CONTACT SHEET
    # ===================================================================
    tw, th = 640, 560

    def stage(scale=1.6, tgt_z=16.0):
        clear_scene()
        configure_cycles(samples=36)
        bpy.context.scene.view_settings.view_transform = 'AgX'
        bpy.context.scene.view_settings.look = 'AgX - Medium High Contrast'
        add_studio_lighting(scale=scale, bg_color=(0.032, 0.044, 0.062, 1.0))
        # Extra balanced cool-white rear/side fill so metallic frames, louvres, and rear conduit read cleanly
        ld = bpy.data.lights.new("rear_fill", type='AREA')
        ld.energy = 4200 * scale * scale
        ld.size = 24 * scale
        ld.color = (0.85, 0.93, 1.0)
        lo = bpy.data.objects.new("rear_fill", ld)
        lo.location = (-18 * scale, -26 * scale, 22 * scale)
        from mathutils import Vector
        lo.rotation_euler = (Vector((0, 0, 12 * scale)) - lo.location).to_track_quat('-Z', 'Y').to_euler()
        bpy.context.collection.objects.link(lo)
        bpy.ops.mesh.primitive_plane_add(size=240 * scale, location=(0, 0, -0.02))
        fl = bpy.context.active_object
        fm = bpy.data.materials.new("fl")
        fm.use_nodes = True
        bs = fm.node_tree.nodes.get("Principled BSDF")
        bs.inputs["Base Color"].default_value = (0.032, 0.040, 0.052, 1.0)
        bs.inputs["Roughness"].default_value = 0.56
        bs.inputs["Metallic"].default_value = 0.32
        fl.data.materials.append(fm)
        cd = bpy.data.cameras.new("cam")
        co = bpy.data.objects.new("cam", cd)
        bpy.context.collection.objects.link(co)
        bpy.context.scene.camera = co
        return co, cd

    tiles = []

    # Tile 0: virex_specimen_tank intact front 3/4
    co, cd = stage(1.6)
    o = build_blender_mesh(vt_ab, make_materials(vt_variants["virex_specimen_tank"]), obj_name="vt_intact")
    apply_baked_translucent_preview(o, *vt_paths["virex_specimen_tank"], "vt_intact")
    p0 = os.path.join(SCRIPT_DIR, "t0_virex_intact.png")
    render_tile(co, cd, (-32.0, 44.0, 29.0), (0.0, 0.0, 16.0), 42.0, p0, tw, th)
    tiles.append(p0)

    # Tile 1: virex_specimen_tank breached (slumped specimen, drained fluid, cracked glass!)
    co, cd = stage(1.6)
    breach_pose = {
        "specimen": ((22, 14, -16), (0.35, -4.9, -0.55)),
        "specimen_tendrils": ((-18, 0, 14), (0, 0, 0)),
    }
    tmp_vt = AssetBuilder(vt_ab.name, vt_ab.atlas_w, vt_ab.atlas_h)
    tmp_vt.bone_meta = dict(vt_ab.bone_meta)
    # Preview drained puddle height at 22% Y on fluid_core cleanly (drop mid-air bubbles on breached preview!)
    tmp_vt.cubes = []
    for c in vt_ab.cubes:
        if c.bone == "fluid_core":
            if c.mat == "fluid_glow" and c.origin[1] > 7.5:
                continue
            from geo_lib_v8 import CubeSpec
            ny0 = 6.1 + (c.origin[1] - 6.1) * 0.22
            nsy = max(0.25, c.size[1] * 0.22)
            tmp_vt.cubes.append(CubeSpec(c.bone, (c.origin[0], ny0, c.origin[2]), (c.size[0], nsy, c.size[2]), c.mat, c.pivot, c.rotation, c.inflate, c.uv_faces))
        else:
            tmp_vt.cubes.append(c)
    mats_b = make_materials(vt_variants["virex_specimen_tank_breached"])
    inject_cracked_glass_shader(mats_b["tank_glass"])
    o = build_blender_mesh(tmp_vt, mats_b, obj_name="vt_breach", pose_overrides=breach_pose)
    apply_baked_translucent_preview(o, *vt_paths["virex_specimen_tank_breached"], "vt_breach")
    p1 = os.path.join(SCRIPT_DIR, "t1_virex_breached.png")
    render_tile(co, cd, (31.0, 42.0, 27.0), (0.0, 0.0, 15.0), 42.0, p1, tw, th)
    tiles.append(p1)

    # Tile 2: aria_server_rack intact front 3/4
    co, cd = stage(1.6)
    o = build_blender_mesh(sr_ab, make_materials(sr_variants["aria_server_rack"]), obj_name="sr_intact")
    apply_baked_translucent_preview(o, *sr_paths["aria_server_rack"], "sr_intact")
    p2 = os.path.join(SCRIPT_DIR, "t2_rack_intact.png")
    render_tile(co, cd, (-32.0, 44.0, 31.0), (0.0, 0.0, 16.0), 42.0, p2, tw, th)
    tiles.append(p2)

    # Tile 3: aria_server_rack damaged + popped upper blade bay
    co, cd = stage(1.6)
    dmg_pose = {"blade_bay_upper": ((5, 11, -3), (0.18, -0.25, -1.15))}
    o = build_blender_mesh(sr_ab, make_materials(sr_variants["aria_server_rack_damaged"]), obj_name="sr_dmg", pose_overrides=dmg_pose)
    apply_baked_translucent_preview(o, *sr_paths["aria_server_rack_damaged"], "sr_dmg")
    p3 = os.path.join(SCRIPT_DIR, "t3_rack_damaged.png")
    render_tile(co, cd, (32.0, 44.0, 29.0), (0.0, 0.0, 16.0), 42.0, p3, tw, th)
    tiles.append(p3)

    # Tile 4: aria_server_rack rear conduit & top turbines
    co, cd = stage(1.6)
    o = build_blender_mesh(sr_ab, make_materials(sr_variants["aria_server_rack"]), obj_name="sr_rear")
    apply_baked_translucent_preview(o, *sr_paths["aria_server_rack"], "sr_rear")
    p4 = os.path.join(SCRIPT_DIR, "t4_rack_rear.png")
    render_tile(co, cd, (30.0, -40.0, 34.0), (0.0, 0.0, 17.5), 40.0, p4, tw, th)
    tiles.append(p4)

    # Tile 5: cryo_manifold_console front 3/4 (dual screen + illuminated deck + side socket)
    co, cd = stage(1.1)
    o = build_blender_mesh(cm_ab, make_materials(cm_ov), obj_name="cm_front")
    apply_baked_translucent_preview(o, cm_tex, cm_glow, "cm_front")
    p5 = os.path.join(SCRIPT_DIR, "t5_console.png")
    render_tile(co, cd, (-21.0, 26.0, 19.5), (0.0, 0.0, 8.2), 44.0, p5, tw, th)
    tiles.append(p5)

    stitch_grid(tiles, cols=3, rows=2, tw=tw, th=th, out_path=OUT_SHEET)

    # Save combined .blend scene
    co, cd = stage(1.8)
    ovt = build_blender_mesh(vt_ab, make_materials(vt_variants["virex_specimen_tank"]), obj_name="virex_tank")
    ovt.location = (-26, 0, 0)
    apply_baked_translucent_preview(ovt, *vt_paths["virex_specimen_tank"], "vt_blend")
    osr = build_blender_mesh(sr_ab, make_materials(sr_variants["aria_server_rack"]), obj_name="aria_rack")
    osr.location = (0, 0, 0)
    apply_baked_translucent_preview(osr, *sr_paths["aria_server_rack"], "sr_blend")
    ocm = build_blender_mesh(cm_ab, make_materials(cm_ov), obj_name="cryo_console")
    ocm.location = (24, 0, 0)
    apply_baked_translucent_preview(ocm, cm_tex, cm_glow, "cm_blend")
    blend_p = os.path.join(SCRIPT_DIR, "v21_lab.blend")
    bpy.ops.wm.save_as_mainfile(filepath=blend_p)
    print(f"[BLEND] Saved {blend_p}")

    print("\n=== V21 LAB ASSETS SUMMARY ===")
    print(f"  virex_specimen_tank    cubes={vt_rep['cubes']:3d} bones={len(vt_ab.bone_meta)} uv={vt_fill:.1f}% cop={vt_rep['same_normal_coplanar']} bad_uv={vt_rep2['bad_uv']} neg={vt_rep['neg_sz']}")
    print(f"  aria_server_rack       cubes={sr_rep['cubes']:3d} bones={len(sr_ab.bone_meta)} uv={sr_fill:.1f}% cop={sr_rep['same_normal_coplanar']} bad_uv={sr_rep2['bad_uv']} neg={sr_rep['neg_sz']}")
    print(f"  cryo_manifold_console  cubes={cm_rep['cubes']:3d} bones={len(cm_ab.bone_meta)} uv={cm_fill:.1f}% cop={cm_rep['same_normal_coplanar']} bad_uv={cm_rep2['bad_uv']} neg={cm_rep['neg_sz']}")
    print(f"[SHEET] {OUT_SHEET}")


if __name__ == "__main__":
    main()
