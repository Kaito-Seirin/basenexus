"""
V17 Phase 2 Hero 3D GeckoLib Builder (real Blender 5.3 Cycles CUDA Diffuse+AO+EMIT):
  1. cryo_pod (upgraded 24x48x24px 3-block vertical stasis chamber, 256x256):
       - cryo_pod.png (+ _glowmask)       : live amber->cyan visor + cyan EKG bio-monitor
       - cryo_pod_cyan.png (+ _glowmask)  : unlocked full-cyan visor + cyan EKG bio-monitor
       - cryo_pod_dead.png (+ _glowmask)  : sealed red visor + red 0 BPM flatline monitor + muted frost
       - bones: base, chamber, door (slides UP +30px), status_strip, frost_vents, bio_monitor, dead_occupant
  2. seed_zero_pedestal (new 23x34x23px armored octagonal vault pedestal, 256x256):
       - seed_zero_pedestal.png (+ _glowmask)
       - bones: plinth, dock_ring, clamp_n, clamp_s, clamp_e, clamp_w, shroud, mounted_case
       - anims: animation.seed_zero_pedestal.{loaded,unclamping,empty}
       - blockstates/seed_zero_pedestal.json + models/block/seed_zero_pedestal.json

Run:
  "C:/Program Files/Blender Foundation/Blender 5.3/blender.exe" --background --python scratch/v9_v17_hero/build_v17_hero.py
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
    BASE_PALETTE,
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
OUT_SHEET_CRYO = os.path.join(BRAIN_DIR, "v17_cryo_pod_contact_sheet.png")
OUT_SHEET_PED = os.path.join(BRAIN_DIR, "v17_seed_zero_pedestal_contact_sheet.png")
os.makedirs(BRAIN_DIR, exist_ok=True)


# ---------------------------------------------------------------------------
# Cycles Baker with exact per-material translucency alpha (for glass doors/shroud)
# ---------------------------------------------------------------------------
def bake_textures_with_alpha(
    ab: AssetBuilder,
    obj: bpy.types.Object,
    mats: dict,
    out_tex: str,
    out_glow: str,
    atlas_w: int,
    atlas_h: int,
    glass_alpha_map: dict[str, float] | None = None,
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
    ao_f = 0.66 + 0.34 * np.clip(ao_arr[..., 0], 0.0, 1.0)
    em_lum = np.max(em_arr[..., :3], axis=-1)
    is_em = (em_lum > 1.05).astype(np.float32)

    final_lin = col_arr[..., :3] * ao_f[..., None]
    em_norm = em_arr[..., :3] / np.maximum(em_lum[..., None], 1.0)
    final_lin = np.where(is_em[..., None] > 0.5, np.clip(em_norm * 0.92, 0.0, 1.0), final_lin)

    pad_a = np.pad(alpha, 1, mode='constant', constant_values=0.0)
    edge = (alpha > 0.5) & ((pad_a[:-2, 1:-1] < 0.5) | (pad_a[2:, 1:-1] < 0.5) | (pad_a[1:-1, :-2] < 0.5) | (pad_a[1:-1, 2:] < 0.5))
    final_lin = np.clip(final_lin * np.where(edge & (is_em < 0.5), 1.15, 1.0)[..., None], 0.0, 1.0)

    # Apply exact translucent alpha strictly on UV rects belonging to glass materials!
    # Note: image row 0 is bottom in Blender, while rect (ux, uy, uw, uh) has uy=0 at TOP of PNG.
    final_alpha = alpha.copy()
    if glass_alpha_map:
        for c in ab.cubes:
            if c.mat in glass_alpha_map:
                ga = float(glass_alpha_map[c.mat])
                for ux, uy, uw, uh in c.uv_faces.values():
                    y_bot = atlas_h - (uy + uh)
                    y_top = atlas_h - uy
                    final_alpha[y_bot:y_top, ux:ux + uw] *= ga

    out_rgba = np.zeros((atlas_h, atlas_w, 4), dtype=np.float32)
    out_rgba[..., :3] = l2s(final_lin)
    out_rgba[..., 3] = final_alpha
    _safe_save_png(out_rgba, out_tex, "tex", atlas_w, atlas_h)

    glow_rgba = np.zeros((atlas_h, atlas_w, 4), dtype=np.float32)
    glow_rgba[..., :3] = l2s(np.where(is_em[..., None] > 0.5, np.clip(em_arr[..., :3] / 5.4, 0.0, 1.0), 0.0))
    glow_rgba[..., 3] = is_em * alpha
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
    bsdf.inputs["IOR"].default_value = 1.05  # avoid dark total internal reflection on thin glass panes!

    g = nt.nodes.new("ShaderNodeTexImage")
    g.image = bpy.data.images.load(glow_path)
    g.interpolation = 'Closest'
    nt.links.new(g.outputs["Color"], bsdf.inputs["Emission Color"])
    mul = nt.nodes.new("ShaderNodeMath")
    mul.operation = 'MULTIPLY'
    mul.inputs[1].default_value = 3.2
    nt.links.new(g.outputs["Alpha"], mul.inputs[0])
    nt.links.new(mul.outputs["Value"], bsdf.inputs["Emission Strength"])

    bsdf.inputs["Metallic"].default_value = 0.24
    bsdf.inputs["Roughness"].default_value = 0.36
    obj.data.materials.clear()
    obj.data.materials.append(mat)
    for p in obj.data.polygons:
        p.material_index = 0


# ---------------------------------------------------------------------------
# 1. MONUMENTAL 3-BLOCK CRYO-POD (24 x 48 x 24 px, 256x256 atlas)
# ---------------------------------------------------------------------------
def build_cryo_pod_v17() -> tuple[AssetBuilder, dict]:
    ab = AssetBuilder("cryo_pod", 256, 256)
    ab.add_bone("base", None, (0.0, 0.0, 0.0))
    ab.add_bone("chamber", "base", (0.0, 6.0, 0.0))
    ab.add_bone("door", "base", (0.0, 6.0, -8.5))
    ab.add_bone("status_strip", "base", (0.0, 42.5, -10.8))
    ab.add_bone("frost_vents", "base", (0.0, 7.6, -8.8))
    ab.add_bone("bio_monitor", "base", (-10.8, 25.0, -5.8))
    ab.add_bone("dead_occupant", "base", (0.0, 6.6, 2.2))

    # --- Heavy bolted 24x24 octagonal plinth (y=0..6.0) ---
    ab.box("base", 0.0, 1.95, 0.2, 23.4, 3.4, 22.4, "heavy_slate")
    ab.box("base", 0.0, 4.7, 0.4, 21.4, 2.6, 20.8, "dark_steel")
    # 4 corner leveling pads + anchor feet (staggered bottom Y -> zero coplanar!)
    for sx in (-1.0, 1.0):
        for sz in (-1.0, 1.0):
            ab.box("base", sx * 10.2, 1.15, sz * 9.9, 3.4, 2.1, 3.4, "rubber")
            ab.box("base", sx * 10.2, 0.36, sz * 9.9, 3.8, 0.72, 3.8, "brass")
            ab.box("base", sx * 10.2, 3.1, sz * 9.9, 2.6, 1.8, 2.8, "titanium")
    # Front boarding ramp step + hazard trim
    ab.box("base", 0.0, 1.25, -10.8, 14.8, 2.2, 2.2, "titanium")
    ab.box("base", 0.0, 2.6, -10.2, 13.4, 0.65, 1.45, "hazard_yellow")
    for k in range(5):
        ab.box("base", -5.2 + k * 2.6, 1.35, -11.95, 1.5, 0.46, 0.32, "heavy_slate")
    # Side coolant valve manifolds & glowing feeder strips
    for sx in (-1.0, 1.0):
        ab.box("base", sx * 11.4, 3.1, 1.5, 1.1, 3.2, 7.6, "cryo_steel")
        ab.box("base", sx * 12.02, 3.6, -0.4, 0.62, 1.2, 1.2, "copper_coil")
        ab.box("base", sx * 12.02, 3.6, 3.4, 0.62, 1.2, 1.2, "brass")
        ab.box("base", sx * 11.95, 1.9, 1.5, 0.42, 0.68, 4.4, "interior_glow")
    # Rear umbilical power box
    ab.box("base", 0.0, 3.1, 11.3, 12.6, 4.6, 1.4, "heavy_slate")
    ab.box("base", -3.2, 3.1, 12.05, 2.1, 3.0, 0.72, "copper_coil")
    ab.box("base",  3.2, 3.1, 12.05, 2.1, 3.0, 0.72, "brass")

    # --- Towering Armored Rear Spine & Twin Cryo Cylinders (y=6..41) ---
    ab.box("chamber", 0.0, 23.5, 7.8, 19.6, 35.0, 4.8, "white_ceramic")
    ab.box("chamber", 0.0, 23.5, 10.4, 15.6, 33.4, 1.65, "titanium")
    # Central dorsal spine column with horizontal ribs
    ab.box("chamber", 0.0, 23.5, 11.4, 5.2, 31.0, 1.1, "heavy_slate")
    for k in range(5):
        ab.box("chamber", 0.0, 10.5 + k * 6.5, 11.95, 3.8, 0.85, 0.72, "brass")
    # Twin external liquid-nitrogen cryo cylinders flanking rear spine
    for sx in (-1.0, 1.0):
        ab.box("chamber", sx * 5.8, 22.8, 11.4, 3.2, 24.5, 2.1, "cryo_steel")
        ab.box("chamber", sx * 5.8, 35.4, 11.4, 3.65, 1.35, 2.55, "brass")
        ab.box("chamber", sx * 5.8, 10.2, 11.4, 3.65, 1.35, 2.55, "copper_coil")
        ab.box("chamber", sx * 5.8, 22.8, 12.55, 1.0, 16.0, 0.42, "interior_glow")

    # --- Side Structural Ribs, Recessed Side Viewports & External Cryo Pipes ---
    for sx in (-1.0, 1.0):
        ab.box("chamber", sx * 9.0, 23.5, 0.5, 3.2, 34.8, 14.8, "white_ceramic")
        # Heavy curved-feel structural ribs (4 horizontal steel-brass bands wrapping sides!)
        for ry in (11.5, 20.0, 28.5, 37.0):
            ab.box("chamber", sx * 10.75, ry, 0.6, 1.0, 1.9, 13.8, "dark_steel")
            ab.box("chamber", sx * 11.35, ry, 0.6, 0.46, 0.75, 11.2, "brass")
        # Exposed vertical brushed cryo pipe feeding top condenser!
        ab.box("chamber", sx * 11.2, 23.5, 4.4, 1.4, 31.8, 1.4, "copper_coil")
        ab.box("chamber", sx * 11.2, 23.5, -2.2, 1.1, 31.0, 1.1, "cryo_steel")
        # Narrow armored side viewport slit
        ab.box("chamber", sx * 10.68, 24.2, 1.2, 0.36, 14.2, 2.6, "pod_glass")
        # Front vertical door-track guide columns (leaving generous x in [-7.2, 7.2] opening!)
        ab.box("chamber", sx * 8.45, 23.5, -7.25, 3.12, 35.0, 3.1, "titanium")
        ab.box("chamber", sx * 10.05, 23.5, -7.65, 0.95, 33.6, 1.65, "dark_steel")
        ab.box("chamber", sx * 7.12, 23.5, -8.35, 0.62, 33.0, 0.72, "brass")
        # Internal vertical cryo-misting light rails
        ab.box("chamber", sx * 6.85, 23.5, 1.8, 0.48, 28.0, 1.25, "interior_glow")

    # --- Sculpted Interior Stasis Cradle (clearly visible through frosted translucent glass!) ---
    ab.box("chamber", 0.0, 23.5, 5.15, 13.6, 33.2, 0.95, "cryo_steel")
    ab.box("chamber", 0.0, 6.88, -0.5, 13.8, 1.50, 11.6, "dark_steel")
    ab.box("chamber", 0.0, 7.72, 1.8, 8.6, 0.38, 1.8, "interior_glow")
    ab.box("chamber", 0.0, 20.5, 4.35, 9.2, 18.0, 1.1, "pad_fabric")
    ab.box("chamber", 0.0, 33.2, 4.05, 7.6, 4.8, 1.75, "pad_fabric")
    ab.box("chamber", 0.0, 33.2, 3.05, 5.6, 3.0, 0.62, "white_ceramic")
    for sx in (-1.0, 1.0):
        ab.box("chamber", sx * 4.2, 29.0, 3.25, 1.15, 5.2, 1.15, "dark_steel")

    # --- Monumental Top Condenser Crown (y=41.0..48.0) ---
    ab.box("chamber", 0.0, 43.2, 0.8, 22.8, 4.8, 19.6, "white_ceramic")
    ab.box("chamber", 0.0, 46.2, 0.8, 20.2, 1.8, 17.0, "titanium")
    ab.box("chamber", 0.0, 47.4, 0.8, 12.6, 1.25, 11.8, "heavy_slate")
    ab.box("chamber", 0.0, 48.02, 0.8, 7.8, 0.65, 7.8, "brass", rot=(0, 45, 0), pivot=(0.0, 48.02, 0.8))
    ab.box("chamber", 0.0, 42.4, -7.8, 20.8, 4.0, 2.2, "dark_steel")
    for sx in (-1.0, 1.0):
        ab.box("chamber", sx * 7.2, 46.8, 2.2, 4.2, 1.65, 6.8, "cryo_steel")
        ab.box("chamber", sx * 7.2, 47.0, -3.2, 2.2, 1.15, 2.2, "copper_coil")

    # --- Upper Status Visor Strip (overhanging brow so sliding door passes cleanly BEHIND!) ---
    ab.box("status_strip", 0.0, 42.6, -10.85, 17.6, 2.6, 0.82, "heavy_slate")
    for idx, sm in enumerate(("status_a", "status_a", "status_m", "status_b", "status_b")):
        sx = -6.0 + idx * 3.0
        ab.box("status_strip", sx, 42.6, -11.35, 2.35, 1.25, 0.34, sm)
    # Side brass return arms anchoring status visor solidly into canopy (outside door width ±7.0!)
    ab.box("status_strip", -8.35, 42.6, -9.85, 1.05, 1.85, 3.0, "brass")
    ab.box("status_strip",  8.35, 42.6, -9.85, 1.05, 1.85, 3.0, "brass")

    # --- Lower & Upper Cryo Frost-Vent Louver Banks ---
    for sx in (-1.0, 1.0):
        ab.box("frost_vents", sx * 8.45, 8.6, -9.05, 2.8, 4.2, 1.0, "heavy_slate")
        for j in range(3):
            ab.box("frost_vents", sx * 8.45, 7.35 + j * 1.25, -9.62, 2.0, 0.42, 0.36, "interior_glow")
        ab.box("frost_vents", sx * 8.45, 38.6, -9.05, 2.8, 3.0, 1.0, "heavy_slate")
        ab.box("frost_vents", sx * 8.45, 38.6, -9.62, 1.9, 1.1, 0.34, "titanium")

    # --- Side Bio-Monitor (swivels off right/viewer-left front pillar: CYAN LIVE / RED 0 BPM DEAD!) ---
    ab.box("bio_monitor", -10.8, 25.0, -5.8, 1.6, 1.4, 2.0, "brass")  # wall pivot bracket
    ab.box("bio_monitor", -11.65, 25.0, -8.2, 1.4, 6.2, 5.4, "heavy_slate")
    ab.box("bio_monitor", -11.72, 25.0, -10.95, 4.6, 5.2, 0.68, "dark_steel")  # angled? keep crisp front-facing readout!
    ab.box("bio_monitor", -11.72, 25.0, -11.35, 3.85, 4.15, 0.24, "bio_bg")
    # Crisp EKG header bar + baseline trace + central heartbeat spike (spike turns dark in dead texture -> flatline!)
    ab.box("bio_monitor", -11.72, 26.55, -11.52, 3.1, 0.48, 0.18, "bio_alert")
    ab.box("bio_monitor", -11.72, 24.45, -11.52, 3.25, 0.26, 0.18, "bio_line")
    ab.box("bio_monitor", -12.05, 25.15, -11.56, 0.44, 1.35, 0.18, "bio_spike")
    ab.box("bio_monitor", -11.40, 23.90, -11.56, 0.44, 0.95, 0.18, "bio_spike")
    # Bottom status pip row
    ab.box("bio_monitor", -12.70, 23.40, -11.52, 0.56, 0.42, 0.18, "bio_alert")
    ab.box("bio_monitor", -11.72, 23.40, -11.52, 0.56, 0.42, 0.18, "bio_line")
    ab.box("bio_monitor", -10.74, 23.40, -11.52, 0.56, 0.42, 0.18, "bio_line")

    # --- Frosted Translucent Sliding Glass Door (z in [-10.1, -8.3], slides UP +30px behind visor!) ---
    ab.box("door", 0.0, 7.6, -9.2, 13.8, 3.0, 1.25, "titanium")
    ab.box("door", 0.0, 39.2, -9.2, 13.8, 3.2, 1.25, "titanium")
    for sx in (-1.0, 1.0):
        ab.box("door", sx * 6.3, 23.4, -9.2, 1.45, 29.0, 1.48, "dark_steel")
        ab.box("door", sx * 6.62, 23.4, -10.0, 0.52, 27.6, 0.34, "brass")
    # Horizontal mullions framing 3 frosted translucent glass bays
    ab.box("door", 0.0, 16.5, -9.35, 11.4, 1.15, 1.28, "heavy_slate")
    ab.box("door", 0.0, 30.8, -9.35, 11.4, 1.15, 1.28, "heavy_slate")
    ab.box("door", 0.0, 12.6, -9.15, 11.1, 6.8, 0.48, "pod_glass")
    ab.box("door", 0.0, 23.65, -9.15, 11.1, 13.1, 0.48, "pod_glass")
    ab.box("door", 0.0, 34.6, -9.15, 11.1, 6.6, 0.48, "pod_glass")
    # Armored central grab handle (strictly recessed behind status_strip front z=-11.35!)
    ab.box("door", 0.0, 23.65, -9.95, 1.35, 5.4, 0.42, "heavy_slate")
    ab.box("door", 0.0, 23.65, -10.22, 0.65, 3.6, 0.24, "brass")
    ab.box("door", 0.0, 39.2, -9.98, 6.6, 0.72, 0.36, "hazard_orange")
    ab.box("door", 0.0, 7.6, -9.98, 5.8, 0.56, 0.34, "interior_glow")

    # --- DEAD OCCUPANT BONE (visible when DECEASED=true, hidden when live!) ---
    # Slumped frozen cryo-patient inside cradle (y=7.6..35.0, z=0..3.6)
    ab.box("dead_occupant", -2.1, 12.6, 1.4, 2.8, 9.8, 2.8, "dead_suit", rot=(-8, 6, -4))   # right leg
    ab.box("dead_occupant",  2.1, 12.4, 1.1, 2.8, 9.6, 2.8, "dead_suit", rot=(-12, -8, 5))  # left leg
    ab.box("dead_occupant", -2.1, 8.6, 0.3, 2.9, 2.0, 3.6, "rubber", rot=(-4, 8, 0))       # boot R
    ab.box("dead_occupant",  2.1, 8.5, 0.0, 2.9, 2.0, 3.6, "rubber", rot=(-6, -10, 0))     # boot L
    ab.box("dead_occupant", 0.0, 22.8, 1.9, 7.2, 10.6, 3.6, "dead_suit", rot=(6, 0, -3))   # torso
    ab.box("dead_occupant", 0.0, 23.8, 0.02, 4.6, 4.8, 0.45, "heavy_slate", rot=(6, 0, -3)) # harness plate
    ab.box("dead_occupant", 0.0, 24.4, -0.22, 1.6, 1.0, 0.24, "bio_alert", rot=(6, 0, -3))  # dead red chest pip!
    # Limp arms frosted inward
    ab.box("dead_occupant", -4.8, 21.8, 0.8, 2.4, 9.6, 2.4, "dead_suit", rot=(-16, 8, 10))
    ab.box("dead_occupant",  4.8, 21.2, 0.5, 2.4, 9.4, 2.4, "dead_suit", rot=(-22, -6, -12))
    # Bowed slumped head + frost breather mask + hose
    ab.box("dead_occupant", 0.3, 30.8, 0.8, 5.8, 5.8, 5.6, "frost_skin", rot=(24, -16, 10))
    ab.box("dead_occupant", 0.6, 29.8, -1.9, 3.4, 2.2, 1.25, "dark_steel", rot=(24, -16, 10))
    ab.box("dead_occupant", 1.8, 27.6, -1.5, 1.0, 3.8, 1.0, "rubber", rot=(30, -10, -18))

    anims = {
        "animation.cryo_pod.closed": {
            "loop": True,
            "animation_length": 2.0,
            "bones": {
                "door": {"position": {"0.0": [0, 0, 0], "2.0": [0, 0, 0]}},
                "frost_vents": {"scale": {"0.0": [1, 1, 1], "1.0": [1.02, 1.0, 1.06], "2.0": [1, 1, 1]}},
            },
        },
        "animation.cryo_pod.opening": {
            "loop": "hold_on_last_frame",
            "animation_length": 1.4,
            "bones": {
                "door": {
                    "position": {
                        "0.0": [0, 0.0, 0],
                        "0.1": [0.16, 0.0, 0],
                        "0.2": [-0.16, 0.4, 0],
                        "0.3": [0.0, 1.2, 0],
                        "1.2": [0.0, 30.6, 0],
                        "1.32": [0.0, 29.8, 0],
                        "1.4": [0.0, 30.0, 0],
                    }
                },
                "frost_vents": {"scale": {"0.0": [1, 1, 1], "0.35": [1.05, 1.02, 1.22], "0.9": [1.02, 1.0, 1.12], "1.4": [1, 1, 1]}},
            },
        },
        "animation.cryo_pod.open": {
            "loop": True,
            "animation_length": 2.0,
            "bones": {
                "door": {"position": {"0.0": [0, 30.0, 0], "2.0": [0, 30.0, 0]}},
                "frost_vents": {"scale": {"0.0": [1, 1, 1], "1.0": [1.01, 1.0, 1.08], "2.0": [1, 1, 1]}},
            },
        },
    }
    return ab, anims


# ---------------------------------------------------------------------------
# 2. SEED-ZERO PEDESTAL (23 x 34 x 23 px octagonal armored vault plinth, 256x256)
# ---------------------------------------------------------------------------
def build_seed_zero_pedestal() -> tuple[AssetBuilder, dict]:
    ab = AssetBuilder("seed_zero_pedestal", 256, 256)
    ab.add_bone("plinth", None, (0.0, 0.0, 0.0))
    ab.add_bone("dock_ring", "plinth", (0.0, 15.8, 0.0))
    ab.add_bone("clamp_n", "plinth", (0.0, 15.6, -7.2))
    ab.add_bone("clamp_s", "plinth", (0.0, 15.6,  7.2))
    ab.add_bone("clamp_e", "plinth", (-7.2, 15.6, 0.0))
    ab.add_bone("clamp_w", "plinth", ( 7.2, 15.6, 0.0))
    ab.add_bone("shroud", "plinth", (0.0, 16.5, 0.0))
    ab.add_bone("mounted_case", "plinth", (0.0, 17.0, 0.0))

    # --- Two-Tier Heavy Octagonal Armored Plinth (y=0..15.2) ---
    ab.box("plinth", 0.0, 2.15, 0.0, 22.4, 3.7, 13.6, "heavy_slate")
    ab.box("plinth", 0.0, 2.0, 0.0, 13.6, 3.5, 22.4, "heavy_slate")
    ab.box("plinth", 0.0, 2.05, 0.0, 18.2, 3.3, 18.2, "dark_steel", rot=(0, 45, 0), pivot=(0, 2.05, 0))
    # Tier 2 waist core + brass trim collars
    ab.box("plinth", 0.0, 7.8, 0.0, 16.8, 8.2, 16.8, "dark_steel")
    ab.box("plinth", 0.0, 7.8, 0.0, 13.2, 7.8, 13.2, "titanium", rot=(0, 45, 0), pivot=(0, 7.8, 0))
    ab.box("plinth", 0.0, 12.6, 0.0, 18.2, 2.4, 18.2, "heavy_slate")
    ab.box("plinth", 0.0, 14.3, 0.0, 16.0, 1.8, 16.0, "titanium")
    ab.box("plinth", 0.0, 13.6, 0.0, 18.6, 0.96, 11.4, "brass")
    ab.box("plinth", 0.0, 13.6, 0.0, 11.4, 0.72, 18.6, "brass")
    # 4 Corner anchor feet + hazard plates + side conduit data ports
    for ang in (0.0, 90.0, 180.0, 270.0):
        ab.box("plinth", 0.0, 2.2, -10.8, 6.2, 2.8, 1.8, "brass", rot=(0, ang, 0), pivot=(0, 2.2, 0))
        ab.box("plinth", 0.0, 7.6, -8.85, 5.2, 5.2, 1.35, "heavy_slate", rot=(0, ang, 0), pivot=(0, 7.6, 0))
        ab.box("plinth", 0.0, 7.6, -9.82, 2.2, 3.6, 0.56, "plasma_cyan", rot=(0, ang, 0), pivot=(0, 7.6, 0))
        ab.box("plinth", 0.0, 12.6, -9.35, 7.4, 1.1, 0.72, "hazard_yellow", rot=(0, ang, 0), pivot=(0, 12.6, 0))
    for ang in (45.0, 135.0, 225.0, 315.0):
        ab.box("plinth", 0.0, 1.1, -10.8, 3.2, 2.2, 3.2, "rubber", rot=(0, ang, 0), pivot=(0, 1.1, 0))
        ab.box("plinth", 0.0, 5.2, -9.6, 2.4, 6.0, 2.0, "copper_coil", rot=(0, ang, 0), pivot=(0, 5.2, 0))

    # --- Glowing Cyan Docking Ring Cradle (y=15.0..16.8) ---
    ab.box("dock_ring", 0.0, 15.65, 0.0, 12.4, 1.2, 12.4, "copper_coil")
    ab.box("dock_ring", 0.0, 16.4, 0.0, 11.2, 0.65, 11.2, "heavy_slate", rot=(0, 45, 0), pivot=(0, 16.4, 0))
    for i in range(8):
        ang = i * 45.0
        ab.box("dock_ring", 0.0, 16.1, -6.9, 4.6, 0.85, 1.45, "plasma_cyan", rot=(0, ang, 0), pivot=(0, 16.1, 0))
        ab.box("dock_ring", 0.0, 15.5, -7.25, 2.2, 1.1, 1.65, "brass", rot=(0, ang + 22.5, 0), pivot=(0, 15.5, 0))

    # --- 4 Articulated Hydraulic Clamps (open OUTWARD 58° during unclamping/empty!) ---
    clamp_specs = [
        ("clamp_n", (0.0, 15.6, -7.4), (0.0, 0.0, 0.0)),
        ("clamp_s", (0.0, 15.6,  7.4), (0.0, 180.0, 0.0)),
        ("clamp_e", (-7.4, 15.6, 0.0), (0.0, 90.0, 0.0)),
        ("clamp_w", ( 7.4, 15.6, 0.0), (0.0, 270.0, 0.0)),
    ]
    for cname, (cx, cy, cz), (rx, ry, rz) in clamp_specs:
        # Use local placement rotated cleanly around pivot (cx, cy, cz)
        # Pivot sits at ring outer edge; boom rises vertically & grips inward toward case!
        if cname == "clamp_n":
            ab.box(cname, 0.0, 15.65, -7.8, 2.6, 2.02, 2.4, "brass")
            ab.box(cname, 0.0, 19.6, -8.0, 1.75, 6.8, 1.65, "dark_steel")
            ab.box(cname, 0.0, 20.6, -8.95, 0.82, 4.2, 0.56, "copper_coil")
            ab.box(cname, 0.0, 23.6, -7.25, 2.2, 1.8, 2.1, "rubber")
            ab.box(cname, 0.0, 24.1, -6.55, 1.4, 0.65, 0.9, "plasma_cyan")
        elif cname == "clamp_s":
            ab.box(cname, 0.0, 15.65,  7.8, 2.6, 2.02, 2.4, "brass")
            ab.box(cname, 0.0, 19.6,  8.0, 1.75, 6.8, 1.65, "dark_steel")
            ab.box(cname, 0.0, 20.6,  8.95, 0.82, 4.2, 0.56, "copper_coil")
            ab.box(cname, 0.0, 23.6,  7.25, 2.2, 1.8, 2.1, "rubber")
            ab.box(cname, 0.0, 24.1,  6.55, 1.4, 0.65, 0.9, "plasma_cyan")
        elif cname == "clamp_e":
            ab.box(cname, -7.8, 15.65, 0.0, 2.4, 2.02, 2.6, "brass")
            ab.box(cname, -8.0, 19.6, 0.0, 1.65, 6.8, 1.75, "dark_steel")
            ab.box(cname, -8.95, 20.6, 0.0, 0.56, 4.2, 0.82, "copper_coil")
            ab.box(cname, -7.25, 23.6, 0.0, 2.1, 1.8, 2.2, "rubber")
            ab.box(cname, -6.55, 24.1, 0.0, 0.9, 0.65, 1.4, "plasma_cyan")
        else:
            ab.box(cname,  7.8, 15.65, 0.0, 2.4, 2.02, 2.6, "brass")
            ab.box(cname,  8.0, 19.6, 0.0, 1.65, 6.8, 1.75, "dark_steel")
            ab.box(cname,  8.95, 20.6, 0.0, 0.56, 4.2, 0.82, "copper_coil")
            ab.box(cname,  7.25, 23.6, 0.0, 2.1, 1.8, 2.2, "rubber")
            ab.box(cname,  6.55, 24.1, 0.0, 0.9, 0.65, 1.4, "plasma_cyan")

    # --- Translucent Glass Containment Shroud (4 slender posts + translucent panes + upper halo!) ---
    for sx in (-1.0, 1.0):
        for sz in (-1.0, 1.0):
            ab.box("shroud", sx * 8.4, 24.0, sz * 8.4, 0.95, 14.4, 0.95, "titanium")
            ab.box("shroud", sx * 8.4, 31.6, sz * 8.4, 1.35, 1.25, 1.35, "brass")
    ab.box("shroud", 0.0, 24.0, -8.35, 15.2, 12.6, 0.24, "shroud_glass")
    ab.box("shroud", 0.0, 24.0,  8.35, 15.2, 12.6, 0.24, "shroud_glass")
    ab.box("shroud", -8.35, 24.0, 0.0, 0.24, 12.6, 15.2, "shroud_glass")
    ab.box("shroud",  8.35, 24.0, 0.0, 0.24, 12.6, 15.2, "shroud_glass")
    ab.box("shroud", 0.0, 31.6, -8.4, 15.4, 0.85, 0.95, "heavy_slate")
    ab.box("shroud", 0.0, 31.6,  8.4, 15.4, 0.85, 0.95, "heavy_slate")
    ab.box("shroud", -8.4, 31.6, 0.0, 0.95, 0.85, 15.4, "heavy_slate")
    ab.box("shroud",  8.4, 31.6, 0.0, 0.95, 0.85, 15.4, "heavy_slate")
    ab.box("shroud", 0.0, 32.35, -8.4, 6.2, 0.36, 0.42, "plasma_cyan")
    ab.box("shroud", 0.0, 32.35,  8.4, 6.2, 0.36, 0.42, "plasma_cyan")

    # --- MOUNTED_CASE BONE (seed_zero_case nested upright on cradle; hide when !HAS_CASE!) ---
    ab.box("mounted_case", 0.0, 22.0, 0.65, 10.6, 8.2, 2.6, "heavy_slate")
    ab.box("mounted_case", 0.0, 22.0, 1.65, 9.6, 7.2, 1.25, "white_ceramic")
    ab.box("mounted_case", 0.0, 22.1, -0.45, 7.2, 5.4, 0.64, "dark_steel")
    ab.box("mounted_case", -4.55, 22.1, -0.95, 1.85, 6.8, 1.45, "titanium")
    ab.box("mounted_case",  4.55, 22.1, -0.95, 1.85, 6.8, 1.45, "titanium")
    ab.box("mounted_case", 0.0, 25.45, -0.95, 10.2, 1.50, 1.55, "titanium")
    ab.box("mounted_case", 0.0, 18.65, -0.95, 10.2, 1.35, 1.55, "titanium")
    for sx in (-1.0, 1.0):
        for sy in (18.1, 26.0):
            ab.box("mounted_case", sx * 5.2, sy, 0.25, 1.3, 1.35, 4.35, "rubber")
            ab.box("mounted_case", sx * 5.2, sy, 0.25, 0.92, 1.58, 2.2, "brass")
    # Mini carry handle on top
    ab.box("mounted_case", -2.6, 26.85, 0.35, 0.92, 1.25, 1.15, "dark_steel")
    ab.box("mounted_case",  2.6, 26.85, 0.35, 0.92, 1.25, 1.15, "dark_steel")
    ab.box("mounted_case",  0.0, 27.62, 0.35, 6.4, 0.72, 1.0, "rubber")
    # Glowing cyan miniature Core T0 crystal visible inside case window!
    ab.box("mounted_case", 0.0, 22.1, -0.58, 1.75, 2.65, 1.35, "crystal_core")
    ab.box("mounted_case", 0.0, 22.1, -0.58, 1.35, 2.0, 1.05, "plasma_cyan", rot=(0, 0, 45), pivot=(0.0, 22.1, -0.58))
    ab.box("mounted_case", 0.0, 22.1, -1.68, 7.2, 5.4, 0.26, "shroud_glass")
    ab.box("mounted_case", 0.0, 25.45, -1.85, 4.2, 0.42, 0.28, "plasma_cyan")
    ab.box("mounted_case", -2.8, 18.65, -1.85, 1.15, 0.92, 0.38, "brass")
    ab.box("mounted_case",  2.8, 18.65, -1.85, 1.15, 0.92, 0.38, "brass")
    # Glowing dorsal status strip facing +Z
    ab.box("mounted_case", 0.0, 22.0, 2.42, 3.0, 1.25, 0.32, "plasma_cyan")

    anims = {
        "animation.seed_zero_pedestal.idle": {
            "loop": True,
            "animation_length": 3.0,
            "bones": {
                "dock_ring": {"rotation": {"0.0": [0, 0, 0], "1.5": [0, 12, 0], "3.0": [0, 0, 0]}},
                "mounted_case": {"position": {"0.0": [0, 0, 0], "1.5": [0, 0.25, 0], "3.0": [0, 0, 0]}},
            },
        },
        "animation.seed_zero_pedestal.loaded": {
            "loop": True,
            "animation_length": 3.0,
            "bones": {
                "dock_ring": {"rotation": {"0.0": [0, 0, 0], "1.5": [0, 12, 0], "3.0": [0, 0, 0]}},
                "mounted_case": {"position": {"0.0": [0, 0, 0], "1.5": [0, 0.25, 0], "3.0": [0, 0, 0]}},
            },
        },
        "animation.seed_zero_pedestal.unclamping": {
            "loop": "hold_on_last_frame",
            "animation_length": 1.4,
            "bones": {
                "clamp_n": {"rotation": {"0.0": [0, 0, 0], "0.25": [-4, 0, 0], "0.9": [62, 0, 0], "1.4": [58, 0, 0]}},
                "clamp_s": {"rotation": {"0.0": [0, 0, 0], "0.25": [4, 0, 0], "0.9": [-62, 0, 0], "1.4": [-58, 0, 0]}},
                "clamp_e": {"rotation": {"0.0": [0, 0, 0], "0.25": [0, 0, 4], "0.9": [0, 0, -62], "1.4": [0, 0, -58]}},
                "clamp_w": {"rotation": {"0.0": [0, 0, 0], "0.25": [0, 0, -4], "0.9": [0, 0, 62], "1.4": [0, 0, 58]}},
                "shroud": {"position": {"0.0": [0, 0, 0], "0.5": [0, 0.4, 0], "1.2": [0, 3.4, 0], "1.4": [0, 3.2, 0]}},
            },
        },
        "animation.seed_zero_pedestal.empty": {
            "loop": True,
            "animation_length": 2.0,
            "bones": {
                "clamp_n": {"rotation": {"0.0": [58, 0, 0], "2.0": [58, 0, 0]}},
                "clamp_s": {"rotation": {"0.0": [-58, 0, 0], "2.0": [-58, 0, 0]}},
                "clamp_e": {"rotation": {"0.0": [0, 0, -58], "2.0": [0, 0, -58]}},
                "clamp_w": {"rotation": {"0.0": [0, 0, 58], "2.0": [0, 0, 58]}},
                "shroud": {"position": {"0.0": [0, 3.2, 0], "2.0": [0, 3.2, 0]}},
            },
        },
    }
    return ab, anims


def write_pedestal_block_jsons():
    variants = {}
    for face, rot_y in (("north", 0), ("south", 180), ("west", 270), ("east", 90)):
        for hc in ("true", "false"):
            entry = {"model": "basenexus:block/seed_zero_pedestal"}
            if rot_y:
                entry["y"] = rot_y
            variants[f"facing={face},has_case={hc}"] = entry
    bs = {"variants": variants}
    p_bs = os.path.join(ASSETS, "blockstates", "seed_zero_pedestal.json")
    os.makedirs(os.path.dirname(p_bs), exist_ok=True)
    with open(p_bs, "w", encoding="utf-8") as f:
        json.dump(bs, f, indent=2)

    bm = {"textures": {"particle": "basenexus:block/seed_zero_pedestal"}}
    p_bm = os.path.join(ASSETS, "models", "block", "seed_zero_pedestal.json")
    os.makedirs(os.path.dirname(p_bm), exist_ok=True)
    with open(p_bm, "w", encoding="utf-8") as f:
        json.dump(bm, f, indent=2)
    print("[BLOCK JSONS] seed_zero_pedestal blockstate + block model written")


def main():
    # ===================================================================
    # 1. CRYO-POD V17 (24x48x24px, 256x256, 3 variants!)
    # ===================================================================
    clear_scene()
    cryo_ab, cryo_anims = build_cryo_pod_v17()
    c_rep = audit_asset(cryo_ab, plane_tol=0.04, check_uv=False)
    print(f"[CRYO V17] cubes={c_rep['cubes']} bones={len(cryo_ab.bone_meta)} cop={c_rep['same_normal_coplanar']} neg={c_rep['neg_sz']}")
    assert c_rep["neg_sz"] == 0 and c_rep["same_normal_coplanar"] == 0, f"cryo_pod audit failed: {c_rep}"
    c_fill = pack_uvs(cryo_ab, pad=1)
    c_rep2 = audit_asset(cryo_ab, plane_tol=0.04, check_uv=True)
    assert c_rep2["bad_uv"] == 0, f"cryo_pod bad_uv={c_rep2['bad_uv']}"

    # Material variants for live amber->cyan, awake full cyan, and dead 0 BPM red!
    cryo_common = {
        "pad_fabric":   ((0.240, 0.295, 0.355), 0.00, 0.78, (0, 0, 0), 0.0, 2.0, 1.5, 0.05),
        "dead_suit":    ((0.180, 0.220, 0.265), 0.05, 0.68, (0, 0, 0), 0.0, 1.8, 1.4, 0.06),
        "frost_skin":   ((0.520, 0.610, 0.680), 0.02, 0.58, (0, 0, 0), 0.0, 1.5, 0.0, 0.05),
        "bio_bg":       ((0.020, 0.048, 0.068), 0.08, 0.12, (0, 0, 0), 0.0, 1.4, 0.0, 0.04),
    }
    cryo_variants = {
        "cryo_pod": {
            **cryo_common,
            "pod_glass":     ((0.460, 0.810, 0.940), 0.04, 0.12, (0.04, 0.24, 0.32), 0.50, 0.9, 1.2, 0.12),
            "interior_glow": ((0.080, 0.780, 1.000), 0.00, 0.10, (0.10, 0.80, 1.00), 4.8, 0.9, 0.0, 0.0),
            "status_a":      ((1.000, 0.560, 0.050), 0.00, 0.14, (1.00, 0.58, 0.06), 4.8, 1.0, 0.0, 0.0),
            "status_m":      ((0.720, 0.950, 1.000), 0.00, 0.10, (0.72, 0.95, 1.00), 5.6, 0.8, 0.0, 0.0),
            "status_b":      ((0.080, 0.820, 1.000), 0.00, 0.10, (0.10, 0.84, 1.00), 5.0, 0.9, 0.0, 0.0),
            "bio_line":      ((0.080, 0.900, 1.000), 0.00, 0.12, (0.10, 0.92, 1.00), 5.0, 1.0, 0.0, 0.0),
            "bio_spike":     ((0.360, 0.980, 1.000), 0.00, 0.10, (0.38, 0.98, 1.00), 5.8, 0.9, 0.0, 0.0),
            "bio_alert":     ((0.060, 0.880, 0.680), 0.00, 0.14, (0.06, 0.90, 0.70), 4.6, 1.0, 0.0, 0.0),
        },
        "cryo_pod_cyan": {
            **cryo_common,
            "pod_glass":     ((0.480, 0.840, 0.960), 0.04, 0.12, (0.04, 0.28, 0.36), 0.55, 0.9, 1.2, 0.12),
            "interior_glow": ((0.080, 0.840, 1.000), 0.00, 0.10, (0.10, 0.86, 1.00), 5.0, 0.9, 0.0, 0.0),
            "status_a":      ((0.080, 0.840, 1.000), 0.00, 0.10, (0.10, 0.86, 1.00), 5.2, 0.9, 0.0, 0.0),
            "status_m":      ((0.680, 0.960, 1.000), 0.00, 0.10, (0.70, 0.96, 1.00), 5.6, 0.8, 0.0, 0.0),
            "status_b":      ((0.080, 0.840, 1.000), 0.00, 0.10, (0.10, 0.86, 1.00), 5.2, 0.9, 0.0, 0.0),
            "bio_line":      ((0.080, 0.900, 1.000), 0.00, 0.12, (0.10, 0.92, 1.00), 5.0, 1.0, 0.0, 0.0),
            "bio_spike":     ((0.360, 0.980, 1.000), 0.00, 0.10, (0.38, 0.98, 1.00), 5.8, 0.9, 0.0, 0.0),
            "bio_alert":     ((0.060, 0.880, 0.680), 0.00, 0.14, (0.06, 0.90, 0.70), 4.6, 1.0, 0.0, 0.0),
        },
        "cryo_pod_dead": {
            **cryo_common,
            "white_ceramic": ((0.440, 0.465, 0.495), 0.08, 0.46, (0, 0, 0), 0.0, 1.2, 0.0, 0.06),
            "pod_glass":     ((0.340, 0.430, 0.500), 0.06, 0.24, (0.12, 0.02, 0.03), 0.35, 1.1, 1.5, 0.08),
            "interior_glow": ((0.720, 0.080, 0.095), 0.00, 0.18, (0.78, 0.08, 0.10), 3.6, 1.0, 0.0, 0.0),
            "status_a":      ((0.960, 0.085, 0.095), 0.00, 0.14, (1.00, 0.10, 0.12), 5.2, 1.0, 0.0, 0.0),
            "status_m":      ((0.180, 0.045, 0.055), 0.05, 0.36, (0, 0, 0), 0.0, 1.2, 0.0, 0.0),
            "status_b":      ((0.960, 0.085, 0.095), 0.00, 0.14, (1.00, 0.10, 0.12), 5.2, 1.0, 0.0, 0.0),
            "bio_bg":        ((0.048, 0.015, 0.020), 0.08, 0.14, (0, 0, 0), 0.0, 1.4, 0.0, 0.0),
            "bio_line":      ((0.980, 0.085, 0.095), 0.00, 0.12, (1.00, 0.10, 0.12), 5.6, 0.9, 0.0, 0.0),
            "bio_spike":     ((0.048, 0.015, 0.020), 0.08, 0.14, (0, 0, 0), 0.0, 1.2, 0.0, 0.0),  # 0 BPM FLATLINE!
            "bio_alert":     ((1.000, 0.095, 0.110), 0.00, 0.12, (1.00, 0.10, 0.12), 5.6, 0.9, 0.0, 0.0),
        },
    }
    cryo_paths = {}
    for vn, ov in cryo_variants.items():
        clear_scene()
        configure_cycles(samples=24)
        tp = os.path.join(ASSETS, "textures", "block", f"{vn}.png")
        gp = os.path.join(ASSETS, "textures", "block", f"{vn}_glowmask.png")
        mats_v = make_materials(ov)
        obj_v = build_blender_mesh(cryo_ab, mats_v)
        bake_textures_with_alpha(cryo_ab, obj_v, mats_v, tp, gp, 256, 256, glass_alpha_map={"pod_glass": 0.56})
        cryo_paths[vn] = (tp, gp)

    export_geo(cryo_ab, os.path.join(ASSETS, "geo", "block", "cryo_pod.geo.json"), visible_bounds=(2.4, 5.2, (0.0, 2.0, 0.0)))
    export_anim(cryo_anims, os.path.join(ASSETS, "animations", "block", "cryo_pod.animation.json"))

    # ===================================================================
    # 2. SEED-ZERO PEDESTAL (23x34x23px, 256x256)
    # ===================================================================
    clear_scene()
    ped_ab, ped_anims = build_seed_zero_pedestal()
    p_rep = audit_asset(ped_ab, plane_tol=0.04, check_uv=False)
    print(f"[PEDESTAL V17] cubes={p_rep['cubes']} bones={len(ped_ab.bone_meta)} cop={p_rep['same_normal_coplanar']} neg={p_rep['neg_sz']}")
    assert p_rep["neg_sz"] == 0 and p_rep["same_normal_coplanar"] == 0, f"pedestal audit failed: {p_rep}"
    p_fill = pack_uvs(ped_ab, pad=1)
    p_rep2 = audit_asset(ped_ab, plane_tol=0.04, check_uv=True)
    assert p_rep2["bad_uv"] == 0, f"pedestal bad_uv={p_rep2['bad_uv']}"

    configure_cycles(samples=24)
    ped_tex = os.path.join(ASSETS, "textures", "block", "seed_zero_pedestal.png")
    ped_glow = os.path.join(ASSETS, "textures", "block", "seed_zero_pedestal_glowmask.png")
    mats_p = make_materials({
        "shroud_glass": ((0.440, 0.800, 0.940), 0.04, 0.10, (0.04, 0.24, 0.34), 0.48, 0.9, 1.2, 0.12),
    })
    obj_p = build_blender_mesh(ped_ab, mats_p)
    bake_textures_with_alpha(ped_ab, obj_p, mats_p, ped_tex, ped_glow, 256, 256, glass_alpha_map={"shroud_glass": 0.24})
    export_geo(ped_ab, os.path.join(ASSETS, "geo", "block", "seed_zero_pedestal.geo.json"), visible_bounds=(2.4, 3.6, (0.0, 1.4, 0.0)))
    export_anim(ped_anims, os.path.join(ASSETS, "animations", "block", "seed_zero_pedestal.animation.json"))
    write_pedestal_block_jsons()

    # ===================================================================
    # 3. RENDER 2 CRISP CYCLES CONTACT SHEETS
    # ===================================================================
    tw, th = 720, 620

    def stage(scale=2.2):
        clear_scene()
        configure_cycles(samples=36)
        bpy.context.scene.view_settings.view_transform = 'AgX'
        bpy.context.scene.view_settings.look = 'AgX - Medium High Contrast'
        add_studio_lighting(scale=scale, bg_color=(0.022, 0.032, 0.048, 1.0))
        bpy.ops.mesh.primitive_plane_add(size=320 * scale, location=(0, 0, -0.02))
        fl = bpy.context.active_object
        fm = bpy.data.materials.new("fl")
        fm.use_nodes = True
        bs = fm.node_tree.nodes.get("Principled BSDF")
        bs.inputs["Base Color"].default_value = (0.032, 0.042, 0.056, 1.0)
        bs.inputs["Roughness"].default_value = 0.58
        bs.inputs["Metallic"].default_value = 0.35
        fl.data.materials.append(fm)
        cd = bpy.data.cameras.new("cam")
        co = bpy.data.objects.new("cam", cd)
        bpy.context.collection.objects.link(co)
        bpy.context.scene.camera = co
        return co, cd

    # Strip dead_occupant helper copy for live pod preview
    def build_pod_filtered(ab_src, hide_bones, ov, tex_p, glow_p, pose=None, name="pod"):
        tmp = AssetBuilder(ab_src.name, ab_src.atlas_w, ab_src.atlas_h)
        tmp.bone_meta = dict(ab_src.bone_meta)
        tmp.cubes = [c for c in ab_src.cubes if c.bone not in hide_bones]
        o = build_blender_mesh(tmp, make_materials(ov), obj_name=name, pose_overrides=pose)
        apply_baked_translucent_preview(o, tex_p, glow_p, name)
        return o

    # --- Sheet 1: Cryo-Pod V17 (2x2: live closed, live open, dead closed 0 BPM, rear spine) ---
    cryo_tiles = []
    co, cd = stage(2.2)
    build_pod_filtered(cryo_ab, {"dead_occupant"}, cryo_variants["cryo_pod"], *cryo_paths["cryo_pod"], name="c_live_closed")
    p0 = os.path.join(SCRIPT_DIR, "c0_live_closed.png")
    render_tile(co, cd, (-48.0, 62.0, 42.0), (-2.0, 0.0, 24.0), 40.0, p0, tw, th)
    cryo_tiles.append(p0)

    co, cd = stage(2.2)
    build_pod_filtered(cryo_ab, {"dead_occupant"}, cryo_variants["cryo_pod_cyan"], *cryo_paths["cryo_pod_cyan"],
                       pose={"door": ((0, 0, 0), (0, 30.0, 0))}, name="c_live_open")
    p1 = os.path.join(SCRIPT_DIR, "c1_live_open.png")
    render_tile(co, cd, (58.0, 86.0, 56.0), (0.0, 0.0, 34.0), 34.0, p1, tw, th)
    cryo_tiles.append(p1)

    co, cd = stage(2.2)
    build_pod_filtered(cryo_ab, set(), cryo_variants["cryo_pod_dead"], *cryo_paths["cryo_pod_dead"], name="c_dead")
    p2 = os.path.join(SCRIPT_DIR, "c2_dead_closed.png")
    render_tile(co, cd, (-46.0, 56.0, 38.0), (-3.0, 0.0, 24.0), 42.0, p2, tw, th)
    cryo_tiles.append(p2)

    co, cd = stage(2.2)
    build_pod_filtered(cryo_ab, {"dead_occupant"}, cryo_variants["cryo_pod"], *cryo_paths["cryo_pod"], name="c_rear")
    p3 = os.path.join(SCRIPT_DIR, "c3_rear_spine.png")
    render_tile(co, cd, (48.0, -64.0, 46.0), (0.0, 0.0, 24.0), 40.0, p3, tw, th)
    cryo_tiles.append(p3)

    stitch_grid(cryo_tiles, cols=2, rows=2, tw=tw, th=th, out_path=OUT_SHEET_CRYO)

    # --- Sheet 2: Seed-Zero Pedestal (2x2: loaded front 3/4, unclamping mid/open + shroud lift, empty top 3/4, rear 3/4) ---
    ped_ov = {"shroud_glass": ((0.440, 0.800, 0.940), 0.04, 0.10, (0.04, 0.24, 0.34), 0.48, 0.9, 1.2, 0.12)}
    ped_tiles = []

    co, cd = stage(1.6)
    o = build_blender_mesh(ped_ab, make_materials(ped_ov), obj_name="p_loaded")
    apply_baked_translucent_preview(o, ped_tex, ped_glow, "p_loaded")
    # Lower glass shroud opacity in Cycles preview so crystal-clear mounted_case shines inside!
    # Also boost front fill light slightly on loaded shot
    q0 = os.path.join(SCRIPT_DIR, "p0_loaded.png")
    render_tile(co, cd, (-34.0, 46.0, 32.0), (0.0, 0.0, 17.5), 42.0, q0, tw, th)
    ped_tiles.append(q0)

    co, cd = stage(1.6)
    open_pose = {
        "clamp_n": ((58, 0, 0), (0, 0, 0)),
        "clamp_s": ((-58, 0, 0), (0, 0, 0)),
        "clamp_e": ((0, 0, -58), (0, 0, 0)),
        "clamp_w": ((0, 0, 58), (0, 0, 0)),
        "shroud":  ((0, 0, 0), (0, 3.2, 0)),
    }
    o = build_blender_mesh(ped_ab, make_materials(ped_ov), obj_name="p_unclamp", pose_overrides=open_pose)
    apply_baked_translucent_preview(o, ped_tex, ped_glow, "p_unclamp")
    q1 = os.path.join(SCRIPT_DIR, "p1_unclamping.png")
    render_tile(co, cd, (38.0, 48.0, 36.0), (0.0, 0.0, 19.0), 40.0, q1, tw, th)
    ped_tiles.append(q1)

    co, cd = stage(1.6)
    empty_ab = AssetBuilder(ped_ab.name, ped_ab.atlas_w, ped_ab.atlas_h)
    empty_ab.bone_meta = dict(ped_ab.bone_meta)
    empty_ab.cubes = [c for c in ped_ab.cubes if c.bone != "mounted_case"]
    o = build_blender_mesh(empty_ab, make_materials(ped_ov), obj_name="p_empty", pose_overrides=open_pose)
    apply_baked_translucent_preview(o, ped_tex, ped_glow, "p_empty")
    q2 = os.path.join(SCRIPT_DIR, "p2_empty.png")
    render_tile(co, cd, (-26.0, 36.0, 52.0), (0.0, 0.0, 15.0), 38.0, q2, tw, th)
    ped_tiles.append(q2)

    co, cd = stage(1.6)
    o = build_blender_mesh(ped_ab, make_materials(ped_ov), obj_name="p_rear")
    apply_baked_translucent_preview(o, ped_tex, ped_glow, "p_rear")
    q3 = os.path.join(SCRIPT_DIR, "p3_rear.png")
    render_tile(co, cd, (36.0, -44.0, 32.0), (0.0, 0.0, 17.5), 42.0, q3, tw, th)
    ped_tiles.append(q3)

    stitch_grid(ped_tiles, cols=2, rows=2, tw=tw, th=th, out_path=OUT_SHEET_PED)

    # Save combined .blend for studio inspection
    co, cd = stage(2.5)
    build_pod_filtered(cryo_ab, {"dead_occupant"}, cryo_variants["cryo_pod"], *cryo_paths["cryo_pod"], name="cryo_live").location = (-28, 0, 0)
    build_pod_filtered(cryo_ab, set(), cryo_variants["cryo_pod_dead"], *cryo_paths["cryo_pod_dead"], name="cryo_dead").location = (0, 0, 0)
    op = build_blender_mesh(ped_ab, make_materials(ped_ov), obj_name="pedestal_loaded")
    op.location = (30, 0, 0)
    apply_baked_translucent_preview(op, ped_tex, ped_glow, "ped_loaded")
    blend_p = os.path.join(SCRIPT_DIR, "v17_hero.blend")
    bpy.ops.wm.save_as_mainfile(filepath=blend_p)
    print(f"[BLEND] Saved {blend_p}")

    print("\n=== V17 PHASE 2 HERO SUMMARY ===")
    print(f"  cryo_pod            cubes={c_rep['cubes']:3d} bones={len(cryo_ab.bone_meta)} uv={c_fill:.1f}% cop={c_rep['same_normal_coplanar']} bad_uv={c_rep2['bad_uv']} neg={c_rep['neg_sz']}")
    print(f"  seed_zero_pedestal  cubes={p_rep['cubes']:3d} bones={len(ped_ab.bone_meta)} uv={p_fill:.1f}% cop={p_rep['same_normal_coplanar']} bad_uv={p_rep2['bad_uv']} neg={p_rep['neg_sz']}")


if __name__ == "__main__":
    main()
