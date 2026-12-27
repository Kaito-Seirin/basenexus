"""
Builds, audits, bakes (real Cycles Diffuse+AO+EMIT on CUDA), exports, and renders
the 6 hero V15.1 3D GeckoLib items:
  1. thermal_cutter
  2. mycelium_oscilloscope
  3. pocket_aegis_generator
  4. hacking_device
  5. liquidation_code
  6. nexus_pda

Run:
  "C:/Program Files/Blender Foundation/Blender 5.3/blender.exe" --background --python scratch/v7_items_hero/build_items_hero.py
"""

from __future__ import annotations

import json
import math
import os
import sys

SCRIPT_DIR = os.path.dirname(os.path.abspath(__file__))
if SCRIPT_DIR not in sys.path:
    sys.path.insert(0, SCRIPT_DIR)

import bpy
from geo_lib import (
    AssetBuilder,
    add_studio_lighting,
    apply_baked_preview_material,
    audit_asset,
    bake_textures,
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
OUT_SHEET = os.path.join(BRAIN_DIR, "hero_items_contact_sheet.png")
os.makedirs(BRAIN_DIR, exist_ok=True)


# ---------------------------------------------------------------------------
# 1. THERMAL CUTTER (~64 cubes, industrial plasma torch)
# ---------------------------------------------------------------------------
def build_thermal_cutter() -> tuple[AssetBuilder, dict, dict]:
    ab = AssetBuilder("thermal_cutter", 256, 256)
    ab.add_bone("body", None, (0.0, 6.0, 0.0))
    ab.add_bone("battery_pack", "body", (0.0, 3.8, 3.6))
    ab.add_bone("trigger", "body", (0.0, 6.4, 0.2))
    ab.add_bone("nozzle_ring", "body", (0.0, 9.6, -3.8))
    ab.add_bone("plasma_tip", "body", (0.0, 9.6, -5.6))

    # Ergonomic angled pistol grip + rubber finger ribs (embedded cleanly)
    ab.box("body", 0.0, 3.5, 2.2, 2.0, 5.4, 2.5, "rubber", rot=(-16, 0, 0), pivot=(0.0, 6.0, 1.5))
    ab.box("body", 0.0, 4.1, 2.6, 2.28, 4.0, 1.1, "heavy_slate", rot=(-16, 0, 0), pivot=(0.0, 6.0, 1.5))
    for i in range(4):
        yf = 1.6 + i * 0.95
        ab.box("body", 0.0, yf, 1.05 - i * 0.14, 2.18, 0.42, 0.65, "gunmetal", rot=(-16, 0, 0))
    # Heel pommel collar
    ab.box("body", 0.0, 0.85, 3.05, 2.5, 0.95, 3.1, "dark_steel", rot=(-12, 0, 0))
    ab.box("body", 0.0, 0.42, 3.18, 1.8, 0.55, 2.2, "brass", rot=(-12, 0, 0))

    # Trigger guard & frame bridge
    ab.box("body", 0.0, 4.8, -0.52, 1.35, 0.55, 2.9, "dark_steel")
    ab.box("body", 0.0, 5.8, -1.78, 1.05, 2.2, 0.62, "dark_steel")
    ab.box("body", 0.0, 6.6, 0.4, 1.5, 1.2, 2.2, "gunmetal")

    # Articulated crimson trigger
    ab.box("trigger", 0.0, 5.65, -0.15, 0.72, 1.45, 0.52, "hazard_orange", rot=(-14, 0, 0), pivot=(0.0, 6.4, 0.2))
    ab.box("trigger", 0.0, 5.10, -0.40, 0.54, 0.45, 0.72, "hazard_red", rot=(-14, 0, 0), pivot=(0.0, 6.4, 0.2))

    # Upper torch receiver chassis (hazard amber industrial housing!)
    ab.box("body", 0.0, 9.5, 0.8, 3.2, 3.6, 6.6, "hazard_yellow")
    # Recessed dark gunmetal spine & lower belly keel
    ab.box("body", 0.0, 11.45, 1.0, 2.4, 0.75, 5.9, "gunmetal")
    ab.box("body", 0.0, 7.55, 1.0, 2.3, 0.85, 5.8, "dark_steel")
    # Side titanium armor plates (wider than chassis -> zero coplanar!)
    for sx in (-1.0, 1.0):
        ab.box("body", sx * 1.72, 9.55, 0.75, 0.46, 2.6, 4.6, "titanium")
        ab.box("body", sx * 1.88, 9.55, 2.15, 0.36, 1.8, 1.4, "heavy_slate")
        # Side heat-sink louvers (proud of titanium plate)
        for j in range(3):
            ab.box("body", sx * 1.98, 8.95 + j * 0.58, 0.15, 0.30, 0.28, 1.65, "gunmetal")
        # Glowing plasma charge slot on flank
        ab.box("body", sx * 2.02, 10.35, 1.95, 0.22, 0.34, 1.55, "plasma_cyan")
        # Brass bolt strip
        ab.box("body", sx * 1.98, 8.55, 2.55, 0.24, 0.34, 0.36, "brass")

    # Top carry rail + mini pressure dial
    ab.box("body", 0.0, 11.98, 0.65, 1.45, 0.55, 4.2, "titanium")
    ab.box("body", 0.0, 12.35, 0.65, 0.96, 0.38, 1.15, "brass")
    ab.box("body", 0.0, 11.82, 3.35, 1.65, 1.15, 1.35, "dark_steel")
    ab.box("body", 0.0, 11.96, 3.85, 0.92, 0.62, 0.55, "amber_led")

    # Rear cooling cap & exhaust fin
    ab.box("body", 0.0, 9.5, 4.25, 2.8, 3.1, 0.85, "heavy_slate")
    ab.box("body", 0.0, 9.5, 4.82, 2.0, 2.1, 0.58, "dark_steel")

    # Removable rear/under fusion battery pack
    ab.box("battery_pack", 0.0, 5.85, 4.2, 2.6, 3.5, 2.3, "cryo_steel")
    ab.box("battery_pack", 0.0, 7.82, 4.2, 2.1, 0.68, 1.85, "brass")
    ab.box("battery_pack", 0.0, 4.08, 4.2, 2.85, 0.72, 2.55, "heavy_slate")
    ab.box("battery_pack", 0.0, 5.85, 5.42, 1.7, 2.2, 0.42, "titanium")
    for k in range(3):
        ab.box("battery_pack", 0.0, 5.05 + k * 0.75, 5.66, 1.15, 0.34, 0.24, "plasma_cyan")
    ab.box("battery_pack", 0.0, 4.7, 3.15, 1.6, 1.1, 0.55, "copper_coil")

    # Forward heat shroud & copper induction barrel
    ab.box("body", 0.0, 9.6, -2.55, 2.85, 2.95, 1.75, "titanium")
    ab.box("body", 0.0, 9.6, -3.55, 2.25, 2.25, 1.4, "copper_coil")
    ab.box("body", 0.0, 11.12, -2.4, 2.0, 0.55, 1.35, "hazard_orange")
    ab.box("body", 0.0, 8.08, -2.4, 1.8, 0.55, 1.25, "dark_steel")

    # Rotary focus ring (nozzle_ring) — 6 radial emitter vanes + brass collars + cyan arc slits
    for i in range(6):
        ang = i * 60.0
        ab.box("nozzle_ring", 0.0, 11.25, -4.15, 1.45, 0.68, 1.35, "brass", rot=(0, 0, ang), pivot=(0.0, 9.6, -4.15))
        ab.box("nozzle_ring", 0.0, 10.90, -4.60, 0.72, 0.32, 0.55, "plasma_cyan", rot=(0, 0, ang + 30.0), pivot=(0.0, 9.6, -4.15))
    ab.box("nozzle_ring", 0.0, 9.6, -4.15, 2.75, 2.75, 0.72, "heavy_slate", rot=(0, 0, 22.5), pivot=(0.0, 9.6, -4.15))

    # Inner ceramic insulator + plasma emitter nozzle + twin arc prongs
    ab.box("plasma_tip", 0.0, 9.6, -5.1, 1.75, 1.75, 1.2, "white_ceramic")
    ab.box("plasma_tip", 0.0, 9.6, -5.85, 1.25, 1.25, 0.85, "gunmetal")
    ab.box("plasma_tip", 0.0, 9.6, -6.45, 0.86, 0.86, 0.75, "plasma_cyan")
    ab.box("plasma_tip", 0.0, 9.6, -7.02, 0.52, 0.52, 0.72, "plasma_white")
    for sgn in (-1.0, 1.0):
        ab.box("plasma_tip", sgn * 0.92, 9.6, -6.15, 0.34, 0.54, 1.55, "titanium")
        ab.box("plasma_tip", sgn * 0.80, 9.6, -6.95, 0.24, 0.28, 0.52, "copper_coil")

    anims = {
        "animation.thermal_cutter.idle": {
            "loop": True,
            "animation_length": 2.4,
            "bones": {
                "nozzle_ring": {"rotation": {"0.0": [0, 0, 0], "1.2": [0, 0, 15], "2.4": [0, 0, 0]}},
                "plasma_tip": {"scale": {"0.0": [1.0, 1.0, 0.94], "1.2": [1.06, 1.06, 1.08], "2.4": [1.0, 1.0, 0.94]}},
            },
        },
        "animation.thermal_cutter.cut": {
            "loop": True,
            "animation_length": 0.6,
            "bones": {
                "nozzle_ring": {"rotation": {"0.0": [0, 0, 0], "0.3": [0, 0, 180], "0.6": [0, 0, 360]}},
                "trigger": {"rotation": {"0.0": [-18, 0, 0], "0.6": [-18, 0, 0]}},
                "body": {
                    "position": {"0.0": [0, 0, 0.55], "0.15": [0, 0.14, 0.32], "0.3": [0, 0.02, 0.58], "0.45": [0, 0.12, 0.35], "0.6": [0, 0, 0.55]},
                    "rotation": {"0.0": [4.5, 0, 0], "0.15": [2.2, 0, 0.8], "0.3": [4.8, 0, -0.8], "0.45": [2.4, 0, 0.6], "0.6": [4.5, 0, 0]},
                },
                "plasma_tip": {"scale": {"0.0": [1.18, 1.18, 1.55], "0.15": [1.05, 1.05, 1.25], "0.3": [1.24, 1.24, 1.65], "0.45": [1.08, 1.08, 1.32], "0.6": [1.18, 1.18, 1.55]}},
            },
        },
    }
    showcase_pose = {
        "nozzle_ring": ((0, 0, 28), (0, 0, 0)),
        "trigger": ((-15, 0, 0), (0, 0, 0)),
    }
    return ab, anims, showcase_pose


# ---------------------------------------------------------------------------
# 2. MYCELIUM OSCILLOSCOPE (~58 cubes, recessed CRT + Geiger probe + needle)
# ---------------------------------------------------------------------------
def build_mycelium_oscilloscope() -> tuple[AssetBuilder, dict, dict]:
    ab = AssetBuilder("mycelium_oscilloscope", 256, 256)
    ab.add_bone("body", None, (0.0, 6.0, 0.0))
    ab.add_bone("crt_hood", "body", (0.0, 9.4, -1.6))
    ab.add_bone("waveform_needle", "crt_hood", (0.0, 9.4, -1.75))
    ab.add_bone("tuning_knob", "body", (2.3, 4.9, -2.35))
    ab.add_bone("probe_arm", "body", (-3.8, 8.2, 0.0))

    # Main rugged olive-slate casing
    ab.box("body", 0.0, 7.6, 0.2, 6.8, 10.6, 4.2, "olive_slate")
    # Reinforced corner rubber bumper pads (proud of corners!)
    for sx in (-1.0, 1.0):
        for sy in (2.5, 12.7):
            ab.box("body", sx * 3.25, sy, 0.2, 1.05, 1.15, 4.7, "rubber")
    # Lower armored battery chin + speaker grille slots
    ab.box("body", 0.0, 3.0, -2.05, 6.0, 1.85, 0.55, "dark_steel")
    for k in range(3):
        ab.box("body", -1.45, 2.55 + k * 0.45, -2.42, 2.1, 0.24, 0.24, "heavy_slate")
    # Lower front brass coax port + warning LED
    ab.box("body", -1.65, 5.1, -2.18, 1.25, 1.25, 0.55, "brass")
    ab.box("body", -1.65, 5.1, -2.54, 0.65, 0.65, 0.34, "copper_coil")
    ab.box("body", -2.55, 6.35, -2.06, 0.55, 0.55, 0.36, "amber_led")
    ab.box("body", -1.55, 6.35, -2.06, 0.55, 0.55, 0.36, "phosphor_green")
    ab.box("body", -0.55, 6.35, -2.06, 0.55, 0.55, 0.36, "crimson_led")

    # Right-side control panel plate + toggle switches
    ab.box("body", 2.0, 5.1, -2.02, 2.4, 2.8, 0.38, "heavy_slate")
    ab.box("body", 0.35, 5.5, -2.26, 0.36, 0.72, 0.45, "titanium")
    ab.box("body", 0.35, 4.45, -2.26, 0.36, 0.72, 0.45, "hazard_orange")

    # Knurled brass tuning dial
    ab.box("tuning_knob", 2.3, 4.9, -2.45, 1.45, 1.45, 0.62, "brass")
    ab.box("tuning_knob", 2.3, 4.9, -2.84, 1.05, 1.05, 0.36, "heavy_slate", rot=(0, 0, 45), pivot=(2.3, 4.9, -2.84))
    ab.box("tuning_knob", 2.3, 5.28, -3.05, 0.24, 0.52, 0.24, "phosphor_green")

    # Top carry handle & heatsink vents
    ab.box("body", -2.2, 13.35, 0.2, 0.85, 1.15, 1.5, "titanium")
    ab.box("body", 2.2, 13.35, 0.2, 0.85, 1.15, 1.5, "titanium")
    ab.box("body", 0.0, 14.05, 0.2, 5.1, 0.72, 1.25, "rubber")
    ab.box("body", 0.0, 13.02, 1.55, 3.6, 0.48, 0.9, "dark_steel")
    # Rear cooling fins + battery latch
    ab.box("body", 0.0, 7.6, 2.48, 5.2, 8.2, 0.56, "dark_steel")
    for k in range(5):
        ab.box("body", 0.0, 4.4 + k * 1.6, 2.86, 4.4, 0.45, 0.44, "titanium")
    ab.box("body", 0.0, 2.8, 2.75, 2.4, 1.2, 0.45, "brass")

    # Side brackets & right strap loop
    ab.box("body", 3.62, 8.2, 0.2, 0.52, 3.2, 2.2, "titanium")
    ab.box("body", 3.92, 9.2, 0.2, 0.36, 0.5, 1.4, "brass")
    ab.box("body", 3.92, 7.2, 0.2, 0.36, 0.5, 1.4, "brass")
    ab.box("body", -3.62, 8.2, 0.0, 0.58, 2.4, 2.4, "heavy_slate")
    ab.box("body", 0.0, 1.8, 0.2, 3.8, 0.85, 2.6, "heavy_slate")
    ab.box("body", 0.0, 1.25, 0.2, 2.4, 0.45, 1.8, "brass")

    # Recessed CRT hood & green phosphor screen
    ab.box("crt_hood", 0.0, 9.4, -2.06, 5.8, 4.6, 0.36, "crt_bg")
    # Raised outer glare hood walls (staggered in X, Y, and Z -> zero coplanar!)
    ab.box("crt_hood", 0.0, 11.95, -2.85, 6.2, 0.65, 2.38, "heavy_slate")
    ab.box("crt_hood", 0.0, 6.85, -2.62, 6.1, 0.62, 1.88, "heavy_slate")
    ab.box("crt_hood", -3.22, 9.4, -2.72, 0.62, 4.95, 1.92, "dark_steel")
    ab.box("crt_hood", 3.22, 9.4, -2.72, 0.62, 4.95, 1.92, "dark_steel")
    # Phosphor sine grid ticks (offset slightly forward of crt_bg!)
    for gx in (-1.8, -0.9, 0.0, 0.9, 1.8):
        ab.box("crt_hood", gx, 9.4, -2.30, 0.16, 3.8, 0.20, "dark_glass")
    ab.box("crt_hood", 0.0, 9.4, -2.36, 4.9, 0.18, 0.20, "phosphor_green")
    # Little glowing bio-spike wave notches
    ab.box("crt_hood", -1.4, 9.95, -2.38, 0.6, 0.30, 0.22, "phosphor_green")
    ab.box("crt_hood", -0.5, 10.65, -2.38, 0.5, 0.30, 0.22, "phosphor_green")
    ab.box("crt_hood", 0.6, 8.65, -2.38, 0.55, 0.30, 0.22, "phosphor_green")
    ab.box("crt_hood", 1.5, 10.25, -2.38, 0.6, 0.30, 0.22, "amber_led")

    # Vibrating physical analog oscilloscope needle inside hood
    ab.box("waveform_needle", 0.0, 9.4, -2.58, 0.68, 0.68, 0.48, "brass")
    ab.box("waveform_needle", 0.0, 10.55, -2.52, 0.24, 2.35, 0.22, "crimson_led", rot=(0, 0, 0), pivot=(0.0, 9.4, -2.52))
    ab.box("waveform_needle", 0.0, 11.55, -2.62, 0.38, 0.50, 0.26, "phosphor_green")

    # Sweeping Geiger bio-wand probe_arm hinged on left (-X)
    ab.box("probe_arm", -4.15, 8.2, 0.0, 0.95, 1.35, 1.35, "brass")
    ab.box("probe_arm", -4.25, 9.8, -0.35, 0.55, 3.1, 0.55, "titanium", rot=(-10, 0, 0), pivot=(-4.25, 8.2, 0.0))
    ab.box("probe_arm", -4.25, 11.8, -0.85, 0.72, 1.15, 0.72, "copper_coil", rot=(-10, 0, 0), pivot=(-4.25, 8.2, 0.0))
    ab.box("probe_arm", -4.25, 13.6, -1.25, 0.44, 2.8, 0.56, "dark_steel", rot=(-10, 0, 0), pivot=(-4.25, 8.2, 0.0))
    ab.box("probe_arm", -4.25, 15.2, -1.65, 1.15, 0.95, 1.28, "heavy_slate", rot=(-10, 0, 0), pivot=(-4.25, 8.2, 0.0))
    ab.box("probe_arm", -4.25, 15.9, -1.80, 0.88, 0.88, 0.88, "phosphor_green", rot=(-10, 0, 0), pivot=(-4.25, 8.2, 0.0))
    ab.box("probe_arm", -4.25, 16.4, -1.95, 0.52, 0.45, 0.36, "plasma_white", rot=(-10, 0, 0), pivot=(-4.25, 8.2, 0.0))

    anims = {
        "animation.mycelium_oscilloscope.idle": {
            "loop": True,
            "animation_length": 3.0,
            "bones": {
                "probe_arm": {"rotation": {"0.0": [-6, 0, -4], "1.5": [8, 0, 6], "3.0": [-6, 0, -4]}},
                "waveform_needle": {"rotation": {"0.0": [0, 0, -14], "0.75": [0, 0, 10], "1.5": [0, 0, -8], "2.25": [0, 0, 14], "3.0": [0, 0, -14]}},
                "tuning_knob": {"rotation": {"0.0": [0, 0, 0], "1.5": [0, 0, 18], "3.0": [0, 0, 0]}},
            },
        },
        "animation.mycelium_oscilloscope.scan": {
            "loop": True,
            "animation_length": 1.0,
            "bones": {
                "probe_arm": {"rotation": {"0.0": [-22, -25, 8], "0.25": [-32, 0, -6], "0.5": [-22, 28, -14], "0.75": [-34, 0, 4], "1.0": [-22, -25, 8]}},
                "waveform_needle": {"rotation": {"0.0": [0, 0, -52], "0.12": [0, 0, 48], "0.25": [0, 0, -28], "0.38": [0, 0, 60], "0.5": [0, 0, -58], "0.62": [0, 0, 42], "0.75": [0, 0, -44], "0.88": [0, 0, 56], "1.0": [0, 0, -52]}},
                "tuning_knob": {"rotation": {"0.0": [0, 0, 0], "0.5": [0, 0, 180], "1.0": [0, 0, 360]}},
            },
        },
    }
    showcase_pose = {
        "probe_arm": ((-28, 12, -16), (0, 0, 0)),
        "waveform_needle": ((0, 0, 34), (0, 0, 0)),
    }
    return ab, anims, showcase_pose


# ---------------------------------------------------------------------------
# 3. POCKET AEGIS GENERATOR (~60 cubes, 3 blooming petals + levitating orb)
# ---------------------------------------------------------------------------
def build_pocket_aegis_generator() -> tuple[AssetBuilder, dict, dict]:
    ab = AssetBuilder("pocket_aegis_generator", 256, 256)
    ab.add_bone("grip_core", None, (0.0, 6.0, 0.0))
    ab.add_bone("emitter_orb", "grip_core", (0.0, 9.2, 0.0))
    for i, ang in enumerate((0.0, 120.0, 240.0), start=1):
        ab.add_bone(f"petal_arm_{i}", "grip_core", (0.0, 4.4, 0.0), rotation=(0.0, ang, 0.0))
        ab.add_bone(f"petal_shell_{i}", f"petal_arm_{i}", (0.0, 4.4, -2.05))

    # Central ergonomic pedestal & magnetic base ring
    ab.box("grip_core", 0.0, 1.35, 0.0, 4.6, 1.1, 4.6, "heavy_slate")
    ab.box("grip_core", 0.0, 1.35, 0.0, 4.2, 1.32, 4.2, "titanium", rot=(0, 45, 0), pivot=(0.0, 1.35, 0.0))
    ab.box("grip_core", 0.0, 0.72, 0.0, 3.2, 0.45, 3.2, "brass")
    # Knurled lower palm grip
    ab.box("grip_core", 0.0, 3.1, 0.0, 2.75, 2.6, 2.75, "rubber")
    ab.box("grip_core", 0.0, 2.55, 0.0, 3.05, 0.45, 3.05, "dark_steel")
    ab.box("grip_core", 0.0, 3.65, 0.0, 3.05, 0.45, 3.05, "dark_steel")
    # Upper hinge collar ring + arming LED
    ab.box("grip_core", 0.0, 4.4, 0.0, 3.7, 0.92, 3.7, "titanium")
    ab.box("grip_core", 0.0, 4.4, 0.0, 3.55, 0.62, 3.55, "brass", rot=(0, 45, 0), pivot=(0.0, 4.4, 0.0))
    # Central glowing plasma core column
    ab.box("grip_core", 0.0, 6.85, 0.0, 1.85, 4.1, 1.85, "gunmetal")
    ab.box("grip_core", 0.0, 6.85, 0.0, 1.42, 3.0, 1.42, "aegis_cyan", rot=(0, 45, 0), pivot=(0.0, 6.85, 0.0))
    ab.box("grip_core", 0.0, 5.45, 0.0, 2.5, 0.56, 2.5, "amber_led")
    ab.box("grip_core", 0.0, 8.15, 0.0, 2.4, 0.52, 2.4, "titanium")
    ab.box("grip_core", 0.0, 8.52, 0.0, 1.75, 0.35, 1.75, "brass", rot=(0, 45, 0), pivot=(0.0, 8.52, 0.0))

    # 3 radial hinge lugs + 3 blooming petal shells (12 cubes per petal -> 36 cubes!)
    for i in range(1, 4):
        arm = f"petal_arm_{i}"
        sh = f"petal_shell_{i}"
        ab.box(arm, 0.0, 4.4, -2.02, 1.35, 0.72, 0.85, "heavy_slate")
        ab.box(arm, 0.0, 4.4, -2.35, 1.65, 0.34, 0.62, "brass")
        # Curved multi-segment armored petal (inner face clear of core & side rails staggered!)
        ab.box(sh, 0.0, 6.25, -2.22, 2.55, 3.4, 0.64, "white_ceramic")
        ab.box(sh, 0.0, 6.15, -2.68, 1.72, 2.5, 0.34, "titanium")
        ab.box(sh, 0.0, 6.15, -1.78, 1.52, 2.6, 0.30, "aegis_cyan")
        # Flanking edge rails
        ab.box(sh, -1.36, 6.3, -2.25, 0.38, 3.1, 0.88, "dark_steel")
        ab.box(sh, 1.36, 6.3, -2.25, 0.38, 3.1, 0.88, "dark_steel")
        # Upper angled crown segment
        ab.box(sh, 0.0, 8.95, -1.92, 2.25, 2.45, 0.68, "white_ceramic", rot=(-14, 0, 0), pivot=(0.0, 7.85, -2.22))
        ab.box(sh, 0.0, 8.88, -1.52, 1.35, 1.75, 0.28, "aegis_cyan", rot=(-14, 0, 0), pivot=(0.0, 7.85, -2.22))
        ab.box(sh, 0.0, 10.35, -1.42, 1.55, 0.68, 0.56, "brass", rot=(-24, 0, 0), pivot=(0.0, 9.9, -1.62))
        # Outer heatsink notch + glowing vent strip
        ab.box(sh, 0.0, 7.45, -2.86, 1.15, 0.42, 0.26, "heavy_slate")
        ab.box(sh, 0.0, 5.15, -2.86, 1.05, 0.32, 0.24, "amber_led")
        ab.box(sh, 0.0, 8.95, -2.35, 0.95, 1.05, 0.26, "aegis_cyan", rot=(-14, 0, 0), pivot=(0.0, 7.85, -2.22))
        ab.box(sh, 0.0, 4.95, -2.18, 1.92, 0.45, 0.96, "gunmetal")

    # Levitating emitter_orb: inner white-cyan faceted core + 2 tilted gyro rings
    ab.box("emitter_orb", 0.0, 9.2, 0.0, 1.35, 1.35, 1.35, "plasma_white")
    ab.box("emitter_orb", 0.0, 9.2, 0.0, 1.52, 1.52, 1.52, "aegis_cyan", rot=(45, 45, 0), pivot=(0.0, 9.2, 0.0))
    ab.box("emitter_orb", 0.0, 9.2, 0.0, 2.35, 0.32, 2.35, "brass", rot=(24, 0, 18), pivot=(0.0, 9.2, 0.0))
    ab.box("emitter_orb", 0.0, 9.2, 0.0, 2.45, 0.28, 2.45, "titanium", rot=(-24, 45, -18), pivot=(0.0, 9.2, 0.0))

    anims = {
        "animation.pocket_aegis_generator.idle": {
            "loop": True,
            "animation_length": 3.0,
            "bones": {
                "petal_shell_1": {"rotation": {"0.0": [2, 0, 0], "1.5": [7, 0, 0], "3.0": [2, 0, 0]}},
                "petal_shell_2": {"rotation": {"0.0": [2, 0, 0], "1.5": [7, 0, 0], "3.0": [2, 0, 0]}},
                "petal_shell_3": {"rotation": {"0.0": [2, 0, 0], "1.5": [7, 0, 0], "3.0": [2, 0, 0]}},
                "emitter_orb": {
                    "position": {"0.0": [0, 0.0, 0], "1.5": [0, 0.45, 0], "3.0": [0, 0.0, 0]},
                    "rotation": {"0.0": [0, 0, 0], "1.5": [0, 180, 0], "3.0": [0, 360, 0]},
                },
            },
        },
        "animation.pocket_aegis_generator.deploy": {
            "loop": "hold_on_last_frame",
            "animation_length": 1.2,
            "bones": {
                "petal_shell_1": {"rotation": {"0.0": [0, 0, 0], "0.35": [70, 0, 0], "0.55": [65, 0, 0], "1.2": [65, 0, 0]}},
                "petal_shell_2": {"rotation": {"0.0": [0, 0, 0], "0.35": [70, 0, 0], "0.55": [65, 0, 0], "1.2": [65, 0, 0]}},
                "petal_shell_3": {"rotation": {"0.0": [0, 0, 0], "0.35": [70, 0, 0], "0.55": [65, 0, 0], "1.2": [65, 0, 0]}},
                "emitter_orb": {
                    "position": {"0.0": [0, 0, 0], "0.45": [0, 4.9, 0], "0.85": [0, 4.5, 0], "1.2": [0, 4.7, 0]},
                    "rotation": {"0.0": [0, 0, 0], "0.6": [0, 360, 0], "1.2": [0, 720, 0]},
                    "scale": {"0.0": [1.0, 1.0, 1.0], "0.45": [1.28, 1.28, 1.28], "1.2": [1.22, 1.22, 1.22]},
                },
            },
        },
    }
    showcase_pose = {
        "petal_shell_1": ((65, 0, 0), (0, 0, 0)),
        "petal_shell_2": ((65, 0, 0), (0, 0, 0)),
        "petal_shell_3": ((65, 0, 0), (0, 0, 0)),
        "emitter_orb": ((0, 32, 0), (0, 2.2, 0)),
    }
    return ab, anims, showcase_pose


# ---------------------------------------------------------------------------
# 4. HACKING DEVICE (~64 cubes, extendable antenna + holo_screen + keypad)
# ---------------------------------------------------------------------------
def build_hacking_device() -> tuple[AssetBuilder, dict, dict]:
    ab = AssetBuilder("hacking_device", 256, 256)
    ab.add_bone("chassis", None, (0.0, 6.0, 0.0))
    ab.add_bone("antenna", "chassis", (2.5, 13.0, 0.6))
    ab.add_bone("antenna_left", "chassis", (-2.6, 13.0, 0.6))
    ab.add_bone("antenna_right", "chassis", (0.2, 13.0, 0.9))
    ab.add_bone("holo_screen", "chassis", (0.0, 9.8, -1.75))
    ab.add_bone("keypad", "chassis", (0.0, 4.4, -1.75))

    # Main chunky cyber-deck body
    ab.box("chassis", 0.0, 7.2, 0.0, 7.4, 11.8, 3.0, "heavy_slate")
    ab.box("chassis", 0.0, 7.2, 0.0, 6.7, 11.2, 3.35, "dark_steel")
    # Reinforced corner bumpers (proud on all 3 axes -> zero coplanar!)
    for sx in (-1.0, 1.0):
        for sy in (1.6, 12.8):
            ab.box("chassis", sx * 3.55, sy, 0.0, 1.1, 1.3, 3.65, "rubber")
    # Lower data-splice port & bottom armor lip
    ab.box("chassis", 0.0, 0.85, 0.0, 4.4, 0.95, 2.2, "gunmetal")
    ab.box("chassis", -1.1, 0.25, 0.0, 0.72, 0.65, 1.15, "brass")
    ab.box("chassis", 1.1, 0.25, 0.0, 0.72, 0.65, 1.15, "brass")
    # Side grips, LED encryption rail, coax splice jack
    for sx in (-1.0, 1.0):
        ab.box("chassis", sx * 3.92, 7.2, 0.0, 0.56, 7.4, 2.35, "titanium")
        for k in range(3):
            ab.box("chassis", sx * 4.24, 5.2 + k * 1.9, 0.0, 0.28, 0.48, 1.25, "rubber")
    ab.box("chassis", -4.05, 10.6, -0.55, 0.56, 0.95, 0.52, "amber_led")
    ab.box("chassis", 4.05, 10.6, -0.55, 0.56, 0.95, 0.52, "data_teal")
    # Rear heatsink fins + rugged clip + coiled module
    ab.box("chassis", 0.0, 7.5, 1.92, 5.4, 8.6, 0.52, "gunmetal")
    for k in range(4):
        ab.box("chassis", 0.0, 4.6 + k * 1.9, 2.30, 4.2, 0.48, 0.44, "titanium")
    ab.box("chassis", 0.0, 2.4, 2.15, 2.6, 1.2, 0.46, "brass")
    # Top antenna bridge header & encryption status dots
    ab.box("chassis", 0.0, 13.35, 0.35, 6.2, 0.85, 2.0, "titanium")
    ab.box("chassis", -1.4, 12.15, -1.86, 0.75, 0.42, 0.58, "crimson_led")
    ab.box("chassis", -0.35, 12.15, -1.86, 0.75, 0.42, 0.58, "amber_led")
    ab.box("chassis", 0.70, 12.15, -1.86, 0.75, 0.42, 0.58, "data_teal")

    # Recessed dark screen bay frame
    ab.box("chassis", 0.0, 9.5, -1.72, 5.7, 4.4, 0.32, "dark_glass")
    ab.box("chassis", 0.0, 11.78, -1.94, 6.0, 0.42, 0.62, "heavy_slate")
    ab.box("chassis", 0.0, 7.22, -1.94, 6.0, 0.42, 0.62, "heavy_slate")

    # Floating glowing holo_screen matrix bars (clearly forward of dark_glass!)
    ab.box("holo_screen", 0.0, 9.5, -2.18, 5.2, 3.85, 0.18, "crt_bg")
    for k, (lx, lw, ly, matn) in enumerate([
        (-1.45, 1.5, 10.65, "holo_cyan"),
        (0.95, 2.0, 10.65, "data_teal"),
        (-1.10, 2.2, 9.95, "holo_cyan"),
        (1.35, 1.3, 9.95, "amber_led"),
        (-0.85, 2.7, 9.25, "holo_cyan"),
        (1.25, 1.5, 9.25, "data_teal"),
        (-1.35, 1.4, 8.55, "plasma_white"),
        (0.65, 2.6, 8.55, "holo_cyan"),
    ]):
        ab.box("holo_screen", lx, ly, -2.38, lw, 0.34, 0.20, matn)
    # Framing brackets on holo projection
    ab.box("holo_screen", -2.55, 9.5, -2.34, 0.22, 3.2, 0.22, "plasma_cyan")
    ab.box("holo_screen", 2.55, 9.5, -2.34, 0.22, 3.2, 0.22, "plasma_cyan")

    # Tactile 4x3 backlit keypad grid (12 raised caps!)
    ab.box("keypad", 0.0, 4.35, -1.80, 5.5, 4.4, 0.34, "heavy_slate")
    key_colors = [
        ["titanium", "titanium", "titanium", "crimson_led"],
        ["titanium", "data_teal", "titanium", "amber_led"],
        ["titanium", "titanium", "titanium", "plasma_cyan"],
    ]
    for r in range(3):
        for col in range(4):
            kx = -1.85 + col * 1.23
            ky = 5.6 - r * 1.22
            ab.box("keypad", kx, ky, -2.14, 0.92, 0.88, 0.38, key_colors[r][col])

    # Extendable telescopic main antenna (+4px travel, deep lower shaft stays anchored inside chassis!)
    ab.box("antenna", 2.5, 13.7, 0.6, 1.05, 1.35, 1.05, "brass")
    ab.box("antenna", 2.5, 12.1, 0.6, 0.56, 4.8, 0.56, "dark_steel")  # deep telescopic mast hidden inside chassis at rest!
    ab.box("antenna", 2.5, 15.6, 0.6, 0.68, 3.2, 0.68, "titanium")
    ab.box("antenna", 2.5, 17.5, 0.6, 0.44, 2.2, 0.44, "gunmetal")
    ab.box("antenna", 2.5, 18.85, 0.6, 0.72, 0.72, 0.72, "plasma_cyan")

    # Preserved legacy twin angled dipole antennas
    for bone, sx in (("antenna_left", -2.6), ("antenna_right", 0.2)):
        ab.box(bone, sx, 13.55, 0.6 if bone == "antenna_left" else 0.9, 0.82, 0.95, 0.82, "heavy_slate")
        ab.box(bone, sx, 15.25, 0.6 if bone == "antenna_left" else 0.9, 0.42, 2.8, 0.42, "titanium")
        ab.box(bone, sx, 16.85, 0.6 if bone == "antenna_left" else 0.9, 0.62, 0.52, 0.62, "brass")
        ab.box(bone, sx, 17.35, 0.6 if bone == "antenna_left" else 0.9, 0.42, 0.48, 0.42, "data_teal")

    anims = {
        "idle": {
            "loop": True,
            "animation_length": 2.0,
            "bones": {
                "antenna_left": {"rotation": {"0.0": [0, 0, -4], "1.0": [0, 0, 4], "2.0": [0, 0, -4]}},
                "antenna_right": {"rotation": {"0.0": [0, 0, 4], "1.0": [0, 0, -4], "2.0": [0, 0, 4]}},
                "holo_screen": {"position": {"0.0": [0, 0, 0], "1.0": [0, 0.25, -0.2], "2.0": [0, 0, 0]}},
            },
        },
        "animation.hacking_device.idle": {
            "loop": True,
            "animation_length": 2.0,
            "bones": {
                "antenna_left": {"rotation": {"0.0": [0, 0, -4], "1.0": [0, 0, 4], "2.0": [0, 0, -4]}},
                "antenna_right": {"rotation": {"0.0": [0, 0, 4], "1.0": [0, 0, -4], "2.0": [0, 0, 4]}},
                "holo_screen": {"position": {"0.0": [0, 0, 0], "1.0": [0, 0.25, -0.2], "2.0": [0, 0, 0]}},
            },
        },
        "animation.hacking_device.hack_active": {
            "loop": True,
            "animation_length": 1.0,
            "bones": {
                "antenna": {"position": {"0.0": [0, 3.8, 0], "0.5": [0, 4.4, 0], "1.0": [0, 3.8, 0]}},
                "antenna_left": {"rotation": {"0.0": [-6, 0, -10], "0.5": [6, 0, -2], "1.0": [-6, 0, -10]}},
                "antenna_right": {"rotation": {"0.0": [6, 0, 10], "0.5": [-6, 0, 2], "1.0": [6, 0, 10]}},
                "holo_screen": {
                    "position": {"0.0": [0, 0.4, -0.65], "0.5": [0, 0.85, -0.95], "1.0": [0, 0.4, -0.65]},
                    "rotation": {"0.0": [-10, 0, 0], "0.5": [-16, 0, 0], "1.0": [-10, 0, 0]},
                },
                "keypad": {"position": {"0.0": [0, 0, 0], "0.25": [0, 0, 0.14], "0.5": [0, 0, 0], "0.75": [0, 0, 0.14], "1.0": [0, 0, 0]}},
            },
        },
    }
    showcase_pose = {
        "antenna": ((0, 0, 0), (0, 3.6, 0)),
        "holo_screen": ((-12, 0, 0), (0, 0.5, -0.75)),
    }
    return ab, anims, showcase_pose


# ---------------------------------------------------------------------------
# 5. LIQUIDATION CODE (~64 cubes, hinged cover_flap + plug_cable + tri_ring)
# ---------------------------------------------------------------------------
def build_liquidation_code() -> tuple[AssetBuilder, dict, dict]:
    ab = AssetBuilder("liquidation_code", 256, 256)
    ab.add_bone("chassis", None, (0.0, 6.0, 0.0))
    ab.add_bone("core_crystal", "chassis", (0.0, 8.8, -0.35))
    ab.add_bone("tri_ring", "chassis", (0.0, 8.8, -0.35))
    ab.add_bone("cover_flap", "chassis", (0.0, 12.15, -2.0))
    ab.add_bone("plug_cable", "chassis", (0.0, 12.6, 0.0))
    ab.add_bone("keypad_strip", "chassis", (0.0, 3.3, -1.9))

    # Armored hazard launch-key casing
    ab.box("chassis", 0.0, 6.8, 0.4, 7.6, 12.2, 3.2, "heavy_slate")
    ab.box("chassis", 0.0, 6.8, 1.55, 6.8, 11.4, 1.65, "hazard_red")
    # Recessed dark vault bay behind crystal
    ab.box("chassis", 0.0, 8.8, -0.78, 5.4, 5.4, 0.52, "gunmetal")
    # Front side frame cheeks around recessed crystal bay
    for sx in (-1.0, 1.0):
        ab.box("chassis", sx * 3.15, 8.8, -1.35, 1.65, 5.8, 1.25, "dark_steel")
        ab.box("chassis", sx * 3.88, 6.8, 0.25, 0.56, 9.6, 2.8, "titanium")
        ab.box("chassis", sx * 4.16, 10.6, 0.25, 0.34, 1.8, 1.6, "hazard_yellow")
        ab.box("chassis", sx * 4.16, 3.0, 0.25, 0.34, 1.8, 1.6, "hazard_yellow")
        # Side armor rivets (brings liquidation_code solidly to 61 cubes!)
        ab.box("chassis", sx * 4.18, 8.2, 0.25, 0.30, 0.45, 0.45, "brass")
        ab.box("chassis", sx * 4.18, 5.4, 0.25, 0.30, 0.45, 0.45, "brass")
    # Lower armored front bulkhead framing keypad_strip
    ab.box("chassis", 0.0, 3.3, -1.35, 7.2, 5.0, 1.15, "dark_steel")
    ab.box("chassis", 0.0, 5.85, -1.45, 6.4, 0.72, 1.20, "hazard_yellow")
    # Lower corner guard bolts
    ab.box("chassis", -3.15, 1.45, -2.02, 0.55, 0.55, 0.34, "brass")
    ab.box("chassis", 3.15, 1.45, -2.02, 0.55, 0.55, 0.34, "brass")
    # Top hinge cap & brass latch pins
    ab.box("chassis", 0.0, 12.55, 0.1, 7.4, 1.25, 3.55, "titanium")
    ab.box("chassis", -2.2, 12.15, -1.85, 0.95, 0.72, 0.72, "brass")
    ab.box("chassis", 2.2, 12.15, -1.85, 0.95, 0.72, 0.72, "brass")
    # Rear heavy vault plate & brass locking lever
    ab.box("chassis", 0.0, 6.8, 2.55, 5.8, 8.8, 0.62, "titanium")
    ab.box("chassis", 0.0, 6.8, 2.98, 2.2, 5.2, 0.45, "brass")
    ab.box("chassis", 0.0, 10.1, 2.95, 3.4, 0.85, 0.42, "hazard_red")
    # Bottom skid & serial tag
    ab.box("chassis", 0.0, 0.45, 0.35, 6.2, 0.95, 3.4, "heavy_slate")
    ab.box("chassis", 0.0, 0.08, 0.35, 4.4, 0.42, 2.2, "brass")
    # Upper warning light bar
    ab.box("chassis", -1.65, 13.18, -0.5, 1.6, 0.46, 0.72, "crimson_led")
    ab.box("chassis", 1.65, 13.18, -0.5, 1.6, 0.46, 0.72, "amber_led")

    # Inner incandescent crimson core_crystal (centered inside bay!)
    ab.box("core_crystal", 0.0, 8.8, -0.95, 1.75, 2.65, 1.45, "crimson_led")
    ab.box("core_crystal", 0.0, 8.8, -0.95, 1.35, 1.95, 1.15, "amber_led", rot=(0, 0, 45), pivot=(0.0, 8.8, -0.95))
    ab.box("core_crystal", 0.0, 10.15, -0.95, 0.85, 0.95, 0.85, "plasma_white", rot=(45, 45, 0), pivot=(0.0, 10.15, -0.95))
    ab.box("core_crystal", 0.0, 7.45, -0.95, 0.85, 0.95, 0.85, "amber_led", rot=(45, 45, 0), pivot=(0.0, 7.45, -0.95))

    # Rotating tri_ring gimbal around crystal
    for i in range(3):
        ang = i * 120.0
        ab.box("tri_ring", 0.0, 10.95, -0.95, 1.85, 0.42, 0.62, "brass", rot=(0, 0, ang), pivot=(0.0, 8.8, -0.95))
        ab.box("tri_ring", 0.0, 11.22, -0.95, 0.72, 0.40, 0.78, "crimson_led", rot=(0, 0, ang + 60), pivot=(0.0, 8.8, -0.95))
    ab.box("tri_ring", 0.0, 8.8, -1.62, 0.62, 0.62, 0.38, "titanium", rot=(0, 0, 45), pivot=(0.0, 8.8, -1.62))

    # Hinged blast cover_flap (flips UP & FORWARD 0 -> 115° via rx = -115°!)
    ab.box("cover_flap", 0.0, 11.65, -2.18, 5.8, 0.68, 0.44, "hazard_yellow")
    ab.box("cover_flap", 0.0, 6.38, -2.18, 5.8, 0.68, 0.44, "hazard_yellow")
    ab.box("cover_flap", -2.35, 9.0, -2.18, 0.72, 4.9, 0.68, "hazard_red")
    ab.box("cover_flap", 2.35, 9.0, -2.18, 0.72, 4.9, 0.68, "hazard_red")
    # Slotted armored viewport grille across flap
    ab.box("cover_flap", 0.0, 8.95, -2.26, 3.85, 0.44, 0.38, "heavy_slate")
    ab.box("cover_flap", 0.0, 10.25, -2.24, 3.85, 0.38, 0.34, "dark_steel")
    ab.box("cover_flap", 0.0, 7.65, -2.24, 3.85, 0.38, 0.34, "dark_steel")
    ab.box("cover_flap", 0.0, 8.95, -2.38, 1.85, 2.2, 0.22, "frosted_glass")
    # Bottom thumb-lift lip
    ab.box("cover_flap", 0.0, 5.82, -2.55, 2.6, 0.42, 0.58, "brass")

    # Extendable top reactor-socket plug_cable (deep embedded cable shaft -> NEVER detaches during arm_insert!)
    ab.box("plug_cable", 0.0, 11.4, 0.25, 0.76, 4.4, 0.76, "rubber")  # inner flexible shaft hidden inside chassis at rest!
    ab.box("plug_cable", 0.0, 13.35, 0.25, 1.65, 1.15, 1.65, "heavy_slate")
    ab.box("plug_cable", 0.0, 14.35, 0.25, 0.92, 1.45, 0.92, "rubber")
    ab.box("plug_cable", 0.0, 15.45, 0.25, 1.35, 0.72, 1.35, "copper_coil")
    ab.box("plug_cable", 0.0, 16.35, 0.25, 1.05, 1.35, 0.85, "brass")
    ab.box("plug_cable", -0.32, 17.15, 0.25, 0.24, 0.82, 0.36, "titanium")
    ab.box("plug_cable", 0.32, 17.15, 0.25, 0.24, 0.82, 0.36, "titanium")

    # 4-segment sequential auth keypad_strip
    ab.box("keypad_strip", 0.0, 3.3, -2.02, 5.6, 2.2, 0.32, "heavy_slate")
    for k, matn in enumerate(("amber_led", "amber_led", "hazard_orange", "crimson_led")):
        kx = -1.86 + k * 1.24
        ab.box("keypad_strip", kx, 3.3, -2.28, 0.92, 1.42, 0.36, matn)
    ab.box("keypad_strip", 0.0, 1.82, -2.02, 4.4, 0.56, 0.34, "brass")

    anims = {
        "idle": {
            "loop": True,
            "animation_length": 3.0,
            "bones": {
                "tri_ring": {"rotation": {"0.0": [0, 0, 0], "1.5": [0, 0, 180], "3.0": [0, 0, 360]}},
                "core_crystal": {
                    "position": {"0.0": [0, 0, 0], "1.5": [0, 0.28, 0], "3.0": [0, 0, 0]},
                    "scale": {"0.0": [1, 1, 1], "1.5": [1.08, 1.08, 1.08], "3.0": [1, 1, 1]},
                },
            },
        },
        "animation.liquidation_code.idle": {
            "loop": True,
            "animation_length": 3.0,
            "bones": {
                "tri_ring": {"rotation": {"0.0": [0, 0, 0], "1.5": [0, 0, 180], "3.0": [0, 0, 360]}},
                "core_crystal": {
                    "position": {"0.0": [0, 0, 0], "1.5": [0, 0.28, 0], "3.0": [0, 0, 0]},
                    "scale": {"0.0": [1, 1, 1], "1.5": [1.08, 1.08, 1.08], "3.0": [1, 1, 1]},
                },
            },
        },
        "animation.liquidation_code.arm_insert": {
            "loop": "hold_on_last_frame",
            "animation_length": 2.2,
            "bones": {
                "cover_flap": {"rotation": {"0.0": [0, 0, 0], "0.4": [-120, 0, 0], "0.55": [-115, 0, 0], "2.2": [-115, 0, 0]}},
                "plug_cable": {"position": {"0.0": [0, 0, 0], "0.35": [0, 0, 0], "0.9": [0, 2.2, 0.0], "2.2": [0, 2.2, 0.0]}},
                "tri_ring": {"rotation": {"0.0": [0, 0, 0], "1.1": [0, 0, 540], "2.2": [0, 0, 1260]}},
                "core_crystal": {
                    "position": {"0.0": [0, 0, 0], "0.8": [0, 0.4, -0.75], "1.8": [0, 0.65, -0.95], "2.2": [0, 0.6, -0.9]},
                    "scale": {"0.0": [1, 1, 1], "1.0": [1.18, 1.18, 1.18], "2.2": [1.26, 1.26, 1.26]},
                },
                "keypad_strip": {"position": {"0.0": [0, 0, 0], "1.0": [0, 0, 0.16], "1.18": [0, 0, 0], "1.35": [0, 0, 0.16], "1.52": [0, 0, 0], "1.7": [0, 0, 0.16], "1.9": [0, 0, 0]}},
            },
        },
    }
    showcase_pose = {
        "cover_flap": ((-115, 0, 0), (0, 0, 0)),
        "plug_cable": ((0, 0, 0), (0, 2.0, 0.0)),
        "tri_ring": ((0, 0, 42), (0, 0, 0)),
        "core_crystal": ((0, 0, 0), (0, 0.35, -0.45)),
    }
    return ab, anims, showcase_pose


# ---------------------------------------------------------------------------
# 6. NEXUS PDA (~56 cubes, rugged tablet + flip-up antenna + angled holo_pane)
# ---------------------------------------------------------------------------
def build_nexus_pda() -> tuple[AssetBuilder, dict, dict]:
    ab = AssetBuilder("nexus_pda", 256, 256)
    ab.add_bone("pda_chassis", None, (0.0, 7.0, 0.0))
    ab.add_bone("side_antenna", "pda_chassis", (4.85, 11.4, 0.25))
    ab.add_bone("holo_pane", "pda_chassis", (0.0, 8.2, -1.35))
    ab.add_bone("alert_led", "pda_chassis", (3.25, 13.4, -1.25))

    # Rugged wide tablet chassis
    ab.box("pda_chassis", 0.0, 7.2, 0.0, 9.2, 13.0, 2.0, "heavy_slate")
    ab.box("pda_chassis", 0.0, 7.2, 0.0, 8.3, 12.1, 2.38, "dark_steel")
    # 4 chamfered rubber bumpers
    for sx in (-1.0, 1.0):
        for sy in (1.25, 13.15):
            ab.box("pda_chassis", sx * 4.45, sy, 0.0, 1.35, 1.45, 2.75, "rubber")
    # Left & right armored side rails + stylus dock
    ab.box("pda_chassis", -4.72, 7.2, 0.0, 0.62, 9.4, 1.85, "titanium")
    ab.box("pda_chassis", 4.72, 7.2, 0.0, 0.62, 9.4, 1.85, "titanium")
    ab.box("pda_chassis", -5.10, 6.4, 0.2, 0.38, 6.2, 0.45, "brass")  # stylus!
    # Top camera/sensor visor bar
    ab.box("pda_chassis", 0.0, 13.95, 0.0, 7.2, 0.82, 1.82, "titanium")
    ab.box("pda_chassis", -1.4, 13.45, -1.35, 0.92, 0.52, 0.42, "dark_glass")
    ab.box("pda_chassis", 0.0, 13.45, -1.35, 1.4, 0.38, 0.38, "data_teal")
    # Bottom dock connector & palm grip strip
    ab.box("pda_chassis", 0.0, 0.52, 0.0, 6.8, 0.78, 1.9, "gunmetal")
    ab.box("pda_chassis", 0.0, 0.14, 0.0, 2.6, 0.36, 0.95, "brass")
    # Rear battery hump, vents, angled kickstand
    ab.box("pda_chassis", 0.0, 7.6, 1.48, 6.8, 9.6, 0.72, "gunmetal")
    ab.box("pda_chassis", 0.0, 4.9, 1.95, 5.4, 3.6, 0.48, "titanium")
    ab.box("pda_chassis", 0.0, 9.8, 1.95, 4.8, 0.48, 0.36, "heavy_slate")
    ab.box("pda_chassis", 0.0, 10.65, 1.95, 4.8, 0.48, 0.36, "heavy_slate")
    ab.box("pda_chassis", 0.0, 11.5, 1.95, 4.8, 0.48, 0.36, "heavy_slate")
    ab.box("pda_chassis", 0.0, 5.2, 2.28, 3.4, 4.2, 0.32, "dark_steel", rot=(-18, 0, 0), pivot=(0.0, 7.2, 2.28))

    # Recessed front glass screen + perimeter bezel frame
    ab.box("pda_chassis", 0.0, 8.15, -1.32, 7.1, 9.2, 0.28, "dark_glass")
    ab.box("pda_chassis", 0.0, 12.82, -1.48, 7.6, 0.45, 0.46, "heavy_slate")
    ab.box("pda_chassis", 0.0, 3.48, -1.48, 7.6, 0.45, 0.46, "heavy_slate")
    # Screen glowing map/radar inlay dots
    ab.box("pda_chassis", -1.45, 9.95, -1.52, 2.8, 0.26, 0.16, "data_teal")
    ab.box("pda_chassis", 1.8, 9.95, -1.52, 1.4, 0.26, 0.16, "plasma_cyan")
    ab.box("pda_chassis", -0.8, 8.95, -1.52, 4.0, 0.24, 0.16, "holo_cyan")
    ab.box("pda_chassis", 0.0, 7.15, -1.52, 5.4, 0.24, 0.16, "crt_bg")
    ab.box("pda_chassis", -1.6, 5.65, -1.52, 1.8, 0.24, 0.16, "phosphor_green")
    ab.box("pda_chassis", 1.4, 5.65, -1.52, 1.6, 0.24, 0.16, "amber_led")
    # Bottom tactile function keys
    for k, m in enumerate(("plasma_cyan", "titanium", "titanium", "titanium", "amber_led")):
        kx = -2.4 + k * 1.2
        ab.box("pda_chassis", kx, 2.15, -1.42, 0.86, 0.86, 0.36, m)

    # Corner alert LED beacon
    ab.box("alert_led", 3.25, 13.4, -1.42, 0.92, 0.62, 0.46, "amber_led")
    ab.box("alert_led", 3.25, 13.4, -1.68, 0.52, 0.36, 0.22, "plasma_white")

    # Flip-up tactical side_antenna
    ab.box("side_antenna", 5.05, 11.4, 0.25, 0.72, 1.25, 0.92, "brass")
    ab.box("side_antenna", 5.05, 13.9, 0.25, 0.46, 4.2, 0.58, "titanium")
    ab.box("side_antenna", 5.05, 16.35, 0.25, 0.36, 1.4, 0.46, "gunmetal")
    ab.box("side_antenna", 5.05, 17.25, 0.25, 0.62, 0.62, 0.62, "plasma_cyan")

    # Projected angled holographic tactical mini-radar pane (clearly proud & staggered!)
    ab.box("holo_pane", 0.0, 8.65, -2.55, 6.2, 4.8, 0.16, "crt_bg", rot=(-22, 0, 0), pivot=(0.0, 8.2, -1.35))
    ab.box("holo_pane", 0.0, 11.2, -2.55, 6.65, 0.22, 0.34, "holo_cyan", rot=(-22, 0, 0), pivot=(0.0, 8.2, -1.35))
    ab.box("holo_pane", 0.0, 6.1, -2.55, 6.65, 0.22, 0.34, "holo_cyan", rot=(-22, 0, 0), pivot=(0.0, 8.2, -1.35))
    ab.box("holo_pane", -3.12, 8.65, -2.55, 0.26, 4.92, 0.50, "holo_cyan", rot=(-22, 0, 0), pivot=(0.0, 8.2, -1.35))
    ab.box("holo_pane", 3.12, 8.65, -2.55, 0.26, 4.92, 0.50, "holo_cyan", rot=(-22, 0, 0), pivot=(0.0, 8.2, -1.35))
    # Radar crosshair & ping node
    ab.box("holo_pane", 0.0, 8.65, -2.74, 3.2, 0.20, 0.28, "plasma_cyan", rot=(-22, 0, 0), pivot=(0.0, 8.2, -1.35))
    ab.box("holo_pane", 0.0, 8.65, -2.74, 0.20, 3.2, 0.18, "plasma_cyan", rot=(-22, 0, 0), pivot=(0.0, 8.2, -1.35))
    ab.box("holo_pane", 0.0, 8.65, -2.92, 0.72, 0.72, 0.24, "plasma_white", rot=(-22, 0, 45), pivot=(0.0, 8.2, -1.35))
    ab.box("holo_pane", 1.35, 9.75, -2.86, 0.48, 0.48, 0.20, "amber_led", rot=(-22, 0, 0), pivot=(0.0, 8.2, -1.35))
    ab.box("holo_pane", -1.45, 7.65, -2.86, 0.44, 0.44, 0.20, "crimson_led", rot=(-22, 0, 0), pivot=(0.0, 8.2, -1.35))

    anims = {
        "animation.nexus_pda.idle": {
            "loop": True,
            "animation_length": 3.0,
            "bones": {
                "side_antenna": {"rotation": {"0.0": [0, 0, 0], "1.5": [0, 0, -5], "3.0": [0, 0, 0]}},
                "holo_pane": {
                    "position": {"0.0": [0, 0.0, 0.0], "1.5": [0, 0.35, -0.25], "3.0": [0, 0.0, 0.0]},
                    "rotation": {"0.0": [0, 0, 0], "1.5": [-6, 0, 0], "3.0": [0, 0, 0]},
                },
                "alert_led": {"scale": {"0.0": [1, 1, 1], "1.5": [1.18, 1.18, 1.18], "3.0": [1, 1, 1]}},
            },
        }
    }
    showcase_pose = {
        "holo_pane": ((-8, 0, 0), (0, 0.25, -0.35)),
        "side_antenna": ((0, 0, -6), (0, 0, 0)),
    }
    return ab, anims, showcase_pose


# ---------------------------------------------------------------------------
# Item Display JSON (`minecraft:builtin/entity`)
# ---------------------------------------------------------------------------
def write_item_model(name: str, gui_scale: float = 0.78, gui_trans_y: float = 0.0):
    doc = {
        "parent": "minecraft:builtin/entity",
        "display": {
            "gui": {"rotation": [28, 220, 0], "translation": [0, gui_trans_y, 0], "scale": [gui_scale, gui_scale, gui_scale]},
            "ground": {"rotation": [0, 0, 0], "translation": [0, 2, 0], "scale": [0.42, 0.42, 0.42]},
            "fixed": {"rotation": [0, 180, 0], "translation": [0, gui_trans_y, 0], "scale": [gui_scale, gui_scale, gui_scale]},
            "thirdperson_righthand": {"rotation": [0, 180, 0], "translation": [0, 1.5, 0], "scale": [0.55, 0.55, 0.55]},
            "thirdperson_lefthand": {"rotation": [0, 180, 0], "translation": [0, 1.5, 0], "scale": [0.55, 0.55, 0.55]},
            "firstperson_righthand": {"rotation": [0, 145, 0], "translation": [0.5, 1.0, 0], "scale": [0.55, 0.55, 0.55]},
            "firstperson_lefthand": {"rotation": [0, 215, 0], "translation": [-0.5, 1.0, 0], "scale": [0.55, 0.55, 0.55]},
        },
    }
    out_p = os.path.join(ASSETS, "models", "item", f"{name}.json")
    os.makedirs(os.path.dirname(out_p), exist_ok=True)
    with open(out_p, "w", encoding="utf-8") as f:
        json.dump(doc, f, indent=2)
    print(f"[MODEL] {out_p}")


def main():
    builders = [
        (build_thermal_cutter, True, (0.78, -0.5), (1.1, 1.2, (0, 0.45, 0))),
        (build_mycelium_oscilloscope, True, (0.72, -0.8), (1.1, 1.4, (0, 0.55, 0))),
        (build_pocket_aegis_generator, True, (0.85, 0.4), (1.0, 1.2, (0, 0.45, 0))),
        (build_hacking_device, False, None, (1.1, 1.5, (0, 0.55, 0))),
        (build_liquidation_code, False, None, (1.1, 1.5, (0, 0.55, 0))),
        (build_nexus_pda, False, None, (1.2, 1.4, (0, 0.55, 0))),
    ]

    summary = []
    preview_items = []

    for fn, write_mod, mod_cfg, vbounds in builders:
        clear_scene()
        ab, anims, spose = fn()
        rep = audit_asset(ab)
        assert rep["neg_sz"] == 0, f"{ab.name}: neg_sz={rep['neg_sz']}"
        assert rep["same_normal_coplanar"] == 0, f"{ab.name}: same_normal_coplanar={rep['same_normal_coplanar']}"
        fill = pack_uvs(ab, pad=1)
        rep2 = audit_asset(ab)
        assert rep2["bad_uv"] == 0, f"{ab.name}: bad_uv={rep2['bad_uv']}"

        mats = make_materials()
        obj = build_blender_mesh(ab, mats)
        configure_cycles(samples=24)

        out_tex = os.path.join(ASSETS, "textures", "item", f"{ab.name}_3d.png")
        out_glow = os.path.join(ASSETS, "textures", "item", f"{ab.name}_3d_glowmask.png")
        out_geo = os.path.join(ASSETS, "geo", "item", f"{ab.name}.geo.json")
        out_anim = os.path.join(ASSETS, "animations", "item", f"{ab.name}.animation.json")

        bake_textures(obj, mats, out_tex, out_glow, ab.atlas_w, ab.atlas_h)
        export_geo(ab, out_geo, visible_bounds=vbounds)
        export_anim(anims, out_anim)
        if write_mod and mod_cfg is not None:
            write_item_model(ab.name, mod_cfg[0], mod_cfg[1])

        summary.append((ab.name, rep["cubes"], len(ab.bone_meta), round(fill, 1), rep["same_normal_coplanar"], rep2["bad_uv"], rep["neg_sz"]))
        preview_items.append((ab, out_tex, out_glow, spose))

    # Render crisp 3x2 Cycles studio contact sheet (each item in hero showcase pose!)
    tile_paths = []
    tw, th = 640, 540
    for idx, (ab, tex_p, glow_p, spose) in enumerate(preview_items):
        clear_scene()
        configure_cycles(samples=36)
        scene = bpy.context.scene
        scene.view_settings.view_transform = 'AgX'
        scene.view_settings.look = 'AgX - Medium High Contrast'
        add_studio_lighting(scale=0.62, bg_color=(0.022, 0.032, 0.048, 1.0))

        # Slight dark pedestal disk for depth grounding
        bpy.ops.mesh.primitive_cylinder_add(vertices=32, radius=7.5, depth=0.4, location=(0, 0, -0.35))
        ped = bpy.context.active_object
        pm = bpy.data.materials.new("ped_mat")
        pm.use_nodes = True
        pbsdf = pm.node_tree.nodes.get("Principled BSDF")
        pbsdf.inputs["Base Color"].default_value = (0.045, 0.058, 0.075, 1.0)
        pbsdf.inputs["Metallic"].default_value = 0.65
        pbsdf.inputs["Roughness"].default_value = 0.42
        ped.data.materials.append(pm)

        mats = make_materials()
        obj = build_blender_mesh(ab, mats, pose_overrides=spose)
        apply_baked_preview_material(obj, tex_p, glow_p, ab.name)

        cam_d = bpy.data.cameras.new("cam")
        cam_o = bpy.data.objects.new("cam", cam_d)
        bpy.context.collection.objects.link(cam_o)
        scene.camera = cam_o

        # Front 3/4 view matching MC player facing (-Z geo = +Y Blender!)
        if ab.name == "thermal_cutter":
            loc, tgt, lens = (-20.0, 21.0, 14.5), (0.0, 0.6, 7.6), 44.0
        elif ab.name == "pocket_aegis_generator":
            loc, tgt, lens = (-17.5, 19.0, 16.0), (0.0, 0.0, 6.8), 44.0
        elif ab.name == "hacking_device":
            loc, tgt, lens = (-22.0, 31.0, 19.5), (0.0, 0.0, 10.6), 42.0
        elif ab.name == "liquidation_code":
            loc, tgt, lens = (-21.0, 29.0, 18.5), (0.0, 0.0, 9.6), 42.0
        else:
            loc, tgt, lens = (-18.0, 25.0, 16.5), (0.0, 0.0, 8.6), 44.0

        tile_p = os.path.join(SCRIPT_DIR, f"tile_item_{idx}_{ab.name}.png")
        render_tile(cam_o, cam_d, loc, tgt, lens, tile_p, res_x=tw, res_y=th)
        tile_paths.append(tile_p)

    # Save last preview scene? Also save combined lineup .blend for easy inspection
    clear_scene()
    configure_cycles(samples=24)
    add_studio_lighting(scale=1.6, bg_color=(0.022, 0.032, 0.048, 1.0))
    for i, (ab, tex_p, glow_p, spose) in enumerate(preview_items):
        mats = make_materials()
        obj = build_blender_mesh(ab, mats, obj_name=ab.name, pose_overrides=spose, offset_bl=((i - 2.5) * 14.0, 0.0, 0.0))
        apply_baked_preview_material(obj, tex_p, glow_p, ab.name)
    blend_p = os.path.join(SCRIPT_DIR, "hero_items_v15.blend")
    bpy.ops.wm.save_as_mainfile(filepath=blend_p)
    print(f"[BLEND] Saved {blend_p}")

    stitch_grid(tile_paths, cols=3, rows=2, tw=tw, th=th, out_path=OUT_SHEET)
    print("\n=== HERO ITEMS SUMMARY ===")
    for row in summary:
        print(f"  {row[0]:24s} cubes={row[1]:3d} bones={row[2]:2d} uv_fill={row[3]:4.1f}% coplanar={row[4]} bad_uv={row[5]} neg_sz={row[6]}")


if __name__ == "__main__":
    main()
