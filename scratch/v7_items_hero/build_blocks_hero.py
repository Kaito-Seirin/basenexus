"""
Builds, audits, bakes (real Cycles Diffuse+AO+EMIT on CUDA), exports, and renders
the 2 hero 1x2x1 V15.1 GeckoLib blocks:
  7. cryo_pod (cryo_pod.png + cryo_pod_cyan.png + glowmasks)
  8. tactical_locker (tactical_locker.png [cyan] + _lime.png + _amber.png + glowmasks)

Run:
  "C:/Program Files/Blender Foundation/Blender 5.3/blender.exe" --background --python scratch/v7_items_hero/build_blocks_hero.py
"""

from __future__ import annotations

import json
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
OUT_SHEET = os.path.join(BRAIN_DIR, "cryo_locker_contact_sheet.png")
os.makedirs(BRAIN_DIR, exist_ok=True)


# ---------------------------------------------------------------------------
# 7. CRYO-POD (1x2x1 medical cryo-capsule, ~112 cubes, sliding door UP!)
# ---------------------------------------------------------------------------
def build_cryo_pod() -> tuple[AssetBuilder, dict]:
    ab = AssetBuilder("cryo_pod", 512, 512)
    ab.add_bone("base", None, (0.0, 0.0, 0.0))
    ab.add_bone("chamber", "base", (0.0, 4.4, 0.0))
    ab.add_bone("door", "base", (0.0, 4.4, -5.8))
    ab.add_bone("status_strip", "base", (0.0, 29.2, -7.2))
    ab.add_bone("frost_vents", "base", (0.0, 5.2, -5.8))

    # --- Heavy bolted pedestal base (y=0..4.4) ---
    ab.box("base", 0.0, 1.55, 0.2, 15.2, 2.5, 15.0, "heavy_slate")
    ab.box("base", 0.0, 3.6, 0.3, 14.2, 2.0, 14.0, "dark_steel")
    # 4 corner leveling feet & anchor brackets (staggered bottom Y so zero coplanar!)
    for sx in (-1.0, 1.0):
        for sz in (-1.0, 1.0):
            ab.box("base", sx * 6.85, 1.05, sz * 6.75, 2.2, 1.6, 2.2, "gunmetal")
            ab.box("base", sx * 6.85, 0.32, sz * 6.75, 2.5, 0.64, 2.5, "brass")
            ab.box("base", sx * 6.95, 2.5, sz * 6.85, 1.7, 1.1, 1.85, "titanium")
    # Front recessed anti-slip step plate + caution trim
    ab.box("base", 0.0, 1.02, -7.25, 10.6, 1.75, 1.35, "titanium")
    ab.box("base", 0.0, 2.05, -7.05, 9.6, 0.52, 1.05, "hazard_yellow")
    for k in range(5):
        ab.box("base", -3.6 + k * 1.8, 1.1, -7.95, 1.15, 0.38, 0.24, "heavy_slate")
    # Side coolant quick-disconnect valves (copper & brass)
    for sx in (-1.0, 1.0):
        ab.box("base", sx * 7.62, 2.35, 1.4, 0.72, 2.25, 4.2, "cryo_steel")
        ab.box("base", sx * 7.98, 2.75, 0.2, 0.52, 0.85, 0.85, "copper_coil")
        ab.box("base", sx * 7.98, 2.75, 2.5, 0.52, 0.85, 0.85, "brass")
        ab.box("base", sx * 7.92, 1.62, 1.4, 0.42, 0.56, 2.6, "plasma_cyan")
    # Rear umbilical power manifold
    ab.box("base", 0.0, 2.5, 7.62, 8.8, 3.6, 0.92, "gunmetal")
    ab.box("base", -2.2, 2.5, 8.05, 1.4, 2.4, 0.56, "copper_coil")
    ab.box("base", 2.2, 2.5, 8.05, 1.4, 2.4, 0.56, "brass")

    # --- Sculpted 1x2x1 Cryo Chamber (y=4.4..27.6) ---
    # Thick medical-white back shell & curved-feeling octagonal flanks
    ab.box("chamber", 0.0, 16.0, 5.15, 13.6, 23.4, 3.6, "med_white")
    ab.box("chamber", 0.0, 16.0, 6.95, 11.0, 21.8, 1.35, "titanium")
    # Rear radiator spine + cryo tank cylinders
    ab.box("chamber", 0.0, 16.0, 7.65, 3.8, 18.6, 0.75, "heavy_slate")
    for k in range(4):
        ab.box("chamber", 0.0, 8.5 + k * 4.8, 7.98, 2.8, 0.65, 0.52, "brass")
    for sx in (-1.0, 1.0):
        ab.box("chamber", sx * 3.8, 15.8, 7.72, 2.1, 14.5, 1.15, "cryo_steel")
        ab.box("chamber", sx * 3.8, 23.4, 7.72, 2.45, 1.05, 1.45, "brass")
        ab.box("chamber", sx * 3.8, 8.2, 7.72, 2.45, 1.05, 1.45, "copper_coil")

    # Side armored walls & chamfered front pillars (opening interior width: x in [-4.8, 4.8]!)
    for sx in (-1.0, 1.0):
        ab.box("chamber", sx * 6.05, 16.0, 0.45, 2.5, 23.2, 10.6, "med_white")
        # Beveled vertical cryo side trim + slit viewport
        ab.box("chamber", sx * 7.35, 16.0, 0.9, 0.58, 18.4, 6.4, "titanium")
        ab.box("chamber", sx * 7.62, 16.0, 0.9, 0.30, 12.2, 2.4, "frosted_glass")
        ab.box("chamber", sx * 7.52, 22.8, 0.9, 0.42, 1.2, 3.6, "dark_steel")
        ab.box("chamber", sx * 7.52, 9.2, 0.9, 0.42, 1.2, 3.6, "dark_steel")
        # Front vertical door track rails (proud of opening, clear of door panel z=-5.8!)
        ab.box("chamber", sx * 5.65, 16.0, -5.05, 2.15, 23.4, 2.25, "titanium")
        ab.box("chamber", sx * 6.82, 16.0, -5.45, 0.72, 22.4, 1.15, "dark_steel")
        # Brass hydraulic guide rail strips facing inward
        ab.box("chamber", sx * 4.92, 16.0, -5.75, 0.44, 21.8, 0.56, "brass")
        # Internal recessed side frost-misting strips
        ab.box("chamber", sx * 4.68, 16.0, 1.2, 0.34, 17.5, 0.95, "plasma_cyan")
        # Side shoulder latches
        ab.box("chamber", sx * 7.32, 19.6, -3.55, 0.52, 2.2, 1.4, "heavy_slate")
        ab.box("chamber", sx * 7.32, 12.4, -3.55, 0.52, 2.2, 1.4, "heavy_slate")

    # Sculpted interior backing (visible when door slides UP!)
    ab.box("chamber", 0.0, 16.0, 3.15, 9.2, 21.6, 0.72, "cryo_steel")
    # Padded spinal cryo-cradle segments + headrest pillow
    ab.box("chamber", 0.0, 13.8, 2.52, 6.2, 11.4, 0.95, "pad_fabric")
    for k in range(4):
        ab.box("chamber", 0.0, 9.5 + k * 2.8, 1.95, 5.4, 1.65, 0.48, "med_white")
    ab.box("chamber", 0.0, 22.4, 2.32, 5.2, 3.2, 1.35, "pad_fabric")
    ab.box("chamber", 0.0, 22.4, 1.55, 3.8, 2.0, 0.52, "white_ceramic")
    # Internal restraint shoulder bars & chest harness clips
    for sx in (-1.0, 1.0):
        ab.box("chamber", sx * 2.85, 19.4, 1.62, 0.78, 3.6, 0.95, "dark_steel")
        ab.box("chamber", sx * 2.85, 13.2, 1.62, 0.68, 2.2, 0.85, "brass")
    # Internal small floor plate & glow strip
    ab.box("chamber", 0.0, 4.95, -0.5, 9.4, 1.15, 7.6, "dark_steel")
    ab.box("chamber", 0.0, 5.58, 1.15, 5.8, 0.28, 1.25, "plasma_cyan")
    # Tiny internal vital readout panel on right inner wall
    ab.box("chamber", 4.45, 20.6, -1.5, 0.48, 3.0, 2.4, "heavy_slate")
    ab.box("chamber", 4.18, 20.6, -1.5, 0.24, 1.9, 1.6, "data_teal")

    # Heavy top cornice hood (y=27.6..31.8, recessed front back from door track z=-5.4 so door slides cleanly UP past it!)
    ab.box("chamber", 0.0, 29.4, 0.9, 15.2, 4.0, 13.0, "med_white")
    ab.box("chamber", 0.0, 31.35, 0.5, 13.6, 1.25, 11.4, "titanium")
    ab.box("chamber", 0.0, 28.8, -5.05, 14.4, 3.2, 1.9, "dark_steel")
    # Upper recessed canopy cryo-tanks + exhaust vents
    for sx in (-1.0, 1.0):
        ab.box("chamber", sx * 4.2, 31.85, 2.1, 3.2, 1.15, 5.2, "cryo_steel")
        ab.box("chamber", sx * 4.2, 31.95, -1.2, 1.65, 0.85, 1.65, "brass")
    ab.box("chamber", 0.0, 32.02, 0.8, 4.2, 0.65, 6.2, "heavy_slate")

    # Upper amber -> cyan status strip bezel (proud overhanging brow so sliding door passes cleanly BEHIND it!)
    ab.box("status_strip", 0.0, 29.4, -7.66, 12.2, 2.05, 0.56, "heavy_slate")
    # 5 segmented indicator bars transitioning amber -> warm gold -> cyan!
    seg_mats = ("amber_led", "amber_led", "plasma_white", "plasma_cyan", "plasma_cyan")
    for idx, sm in enumerate(seg_mats):
        sx = -4.2 + idx * 2.1
        ab.box("status_strip", sx, 29.4, -8.02, 1.62, 0.92, 0.24, sm)
    ab.box("status_strip", -5.65, 29.4, -7.02, 0.72, 1.52, 2.22, "brass")
    ab.box("status_strip", 5.65, 29.4, -7.02, 0.72, 1.52, 2.22, "brass")

    # Lateral cryo frost-vent louvers (lower front flanking door + upper nozzles!)
    for sx in (-1.0, 1.0):
        ab.box("frost_vents", sx * 5.65, 6.4, -6.18, 2.05, 3.0, 0.85, "heavy_slate")
        for j in range(3):
            ab.box("frost_vents", sx * 5.65, 5.55 + j * 0.85, -6.68, 1.48, 0.32, 0.32, "plasma_cyan")
        ab.box("frost_vents", sx * 5.65, 26.2, -6.18, 2.05, 2.2, 0.85, "heavy_slate")
        ab.box("frost_vents", sx * 5.65, 26.2, -6.68, 1.42, 0.85, 0.30, "titanium")

    # --- Frosted glass sliding door (slides UP along +Y!) ---
    # Sits strictly at z in [-7.05, -5.95], clear of chamber back & rails!
    ab.box("door", 0.0, 5.55, -6.45, 9.25, 2.2, 1.04, "titanium")
    ab.box("door", 0.0, 26.25, -6.45, 9.25, 2.4, 1.04, "titanium")
    for sx in (-1.0, 1.0):
        ab.box("door", sx * 4.18, 15.9, -6.45, 1.08, 18.8, 1.28, "dark_steel")
        ab.box("door", sx * 4.42, 15.9, -7.12, 0.42, 17.6, 0.32, "brass")
    # Armored horizontal glass mullions
    ab.box("door", 0.0, 11.4, -6.58, 7.65, 0.78, 1.14, "heavy_slate")
    ab.box("door", 0.0, 20.6, -6.58, 7.65, 0.78, 1.14, "heavy_slate")
    # Opaque frosted cryogenic glass viewport panels (3 vertical bays!)
    ab.box("door", 0.0, 8.9, -6.38, 7.45, 4.5, 0.56, "frosted_glass")
    ab.box("door", 0.0, 16.0, -6.38, 7.45, 8.6, 0.56, "frosted_glass")
    ab.box("door", 0.0, 23.0, -6.38, 7.45, 4.2, 0.56, "frosted_glass")
    # Sleek angled frosted glass sheen streaks (proud of glass!)
    ab.box("door", -1.8, 16.6, -6.68, 0.34, 5.2, 0.16, "white_ceramic", rot=(0, 0, -24))
    ab.box("door", 1.9, 15.2, -6.68, 0.28, 3.8, 0.16, "white_ceramic", rot=(0, 0, -24))
    # Central armored vertical grab handle + latch seal indicator (recessed behind status_strip brow!)
    ab.box("door", 0.0, 15.9, -6.96, 1.15, 4.4, 0.34, "heavy_slate")
    ab.box("door", 0.0, 15.9, -7.18, 0.56, 3.0, 0.24, "brass")
    ab.box("door", 0.0, 26.25, -7.02, 4.8, 0.58, 0.28, "hazard_orange")
    ab.box("door", 0.0, 5.55, -7.02, 4.2, 0.42, 0.28, "plasma_cyan")
    # Top lock bolts visible on door crown
    ab.box("door", -2.9, 26.25, -7.02, 0.58, 1.25, 0.30, "titanium")
    ab.box("door", 2.9, 26.25, -7.02, 0.58, 1.25, 0.30, "titanium")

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
                        "0.1": [0.14, 0.0, 0],
                        "0.2": [-0.14, 0.25, 0],
                        "0.3": [0.0, 0.8, 0],
                        "1.2": [0.0, 18.6, 0],
                        "1.32": [0.0, 18.1, 0],
                        "1.4": [0.0, 18.2, 0],
                    }
                },
                "frost_vents": {"scale": {"0.0": [1, 1, 1], "0.35": [1.05, 1.02, 1.22], "0.9": [1.02, 1.0, 1.12], "1.4": [1, 1, 1]}},
            },
        },
        "animation.cryo_pod.open": {
            "loop": True,
            "animation_length": 2.0,
            "bones": {
                "door": {"position": {"0.0": [0, 18.2, 0], "2.0": [0, 18.2, 0]}},
                "frost_vents": {"scale": {"0.0": [1, 1, 1], "1.0": [1.01, 1.0, 1.08], "2.0": [1, 1, 1]}},
            },
        },
    }
    return ab, anims


# ---------------------------------------------------------------------------
# 8. TACTICAL LOCKER (1x2x1 industrial double-door locker, ~88 cubes)
# ---------------------------------------------------------------------------
def build_tactical_locker() -> tuple[AssetBuilder, dict]:
    ab = AssetBuilder("tactical_locker", 512, 512)
    ab.add_bone("chassis", None, (0.0, 0.0, 0.0))
    ab.add_bone("suit_rack", "chassis", (0.0, 22.0, 2.2))
    ab.add_bone("door_l", "chassis", (-6.8, 16.0, -6.2))
    ab.add_bone("door_r", "chassis", (6.8, 16.0, -6.2))
    ab.add_bone("role_led", "chassis", (0.0, 29.8, -6.9))

    # --- Industrial bolted base plinth (y=0..2.8) ---
    ab.box("chassis", 0.0, 1.58, 0.2, 15.0, 2.5, 14.0, "heavy_slate")
    ab.box("chassis", 0.0, 0.64, -6.95, 13.4, 1.02, 1.25, "gunmetal")
    for sx in (-1.0, 1.0):
        for sz in (-1.0, 1.0):
            ab.box("chassis", sx * 6.95, 0.68, sz * 6.55, 1.85, 1.36, 1.85, "brass")
    ab.box("chassis", 0.0, 2.42, -6.95, 12.6, 0.52, 0.85, "hazard_yellow")

    # --- Outer cabinet shell (back, left/right, top canopy, recessed interior!) ---
    ab.box("chassis", 0.0, 16.4, 6.1, 14.8, 27.6, 2.6, "heavy_slate")
    ab.box("chassis", 0.0, 16.4, 4.65, 11.4, 24.4, 0.42, "cryo_steel")  # bright lined interior back wall for high-contrast suit silhouette!
    ab.box("chassis", 0.0, 16.4, 7.38, 12.4, 24.4, 0.72, "dark_steel")
    # Rear junction box + power conduit
    ab.box("chassis", 0.0, 10.5, 7.72, 4.6, 5.2, 0.65, "gunmetal")
    ab.box("chassis", 0.0, 21.0, 7.72, 1.35, 16.2, 0.55, "brass")
    # Left/right thick armored walls with vertical stamped ribs
    for sx in (-1.0, 1.0):
        ab.box("chassis", sx * 6.55, 16.4, -0.3, 2.0, 27.0, 11.8, "dark_steel")
        ab.box("chassis", sx * 7.62, 16.4, -0.2, 0.42, 22.8, 9.2, "titanium")
        for ry in (8.0, 14.0, 20.0, 25.0):
            ab.box("chassis", sx * 7.86, ry, -0.2, 0.28, 1.15, 8.2, "heavy_slate")
    # Heavy top beveled canopy (y=28.8..31.9)
    ab.box("chassis", 0.0, 29.8, 0.25, 15.2, 3.6, 14.6, "heavy_slate")
    ab.box("chassis", 0.0, 31.45, 0.2, 13.6, 1.15, 12.4, "titanium")
    ab.box("chassis", 0.0, 32.02, 0.2, 7.8, 0.46, 6.4, "gunmetal")
    for k in range(3):
        ab.box("chassis", -2.2 + k * 2.2, 32.18, 0.2, 1.1, 0.34, 4.8, "heavy_slate")
    # Corner hazard plates on canopy
    ab.box("chassis", -6.95, 29.8, -7.08, 1.4, 2.8, 0.52, "hazard_yellow")
    ab.box("chassis", 6.95, 29.8, -7.08, 1.4, 2.8, 0.52, "hazard_yellow")

    # --- Detailed Interior (visible when doors swing open!) ---
    # Boot floor grate
    ab.box("chassis", 0.0, 3.35, -0.4, 11.2, 1.15, 10.6, "gunmetal")
    ab.box("chassis", 0.0, 4.02, -0.4, 9.2, 0.28, 8.2, "titanium")
    # Upper helmet shelf & med-pack crate
    ab.box("chassis", 0.0, 24.4, 0.4, 11.2, 0.85, 8.8, "titanium")
    ab.box("chassis", -3.2, 26.25, 1.1, 3.4, 2.85, 3.2, "suit_white")  # helmet!
    ab.box("chassis", -3.2, 26.35, -0.58, 2.6, 1.05, 0.38, "role_accent")  # glowing visor strip!
    ab.box("chassis", 3.1, 25.85, 1.2, 3.6, 2.05, 3.0, "hazard_orange")  # ammo/med case!
    ab.box("chassis", 3.1, 26.92, 1.2, 1.6, 0.42, 0.95, "brass")
    # Lower side supply tray
    ab.box("chassis", 0.0, 7.6, 1.5, 11.0, 0.72, 6.2, "titanium")
    ab.box("chassis", -2.8, 5.5, 1.6, 3.2, 2.6, 3.6, "rubber")  # boots / crate
    ab.box("chassis", 2.8, 5.4, 1.6, 2.8, 2.4, 3.2, "cryo_steel")
    # Interior top LED bar
    ab.box("chassis", 0.0, 27.65, -2.5, 7.6, 0.42, 0.95, "plasma_white")
    # Inner vertical frame jambs around front doorway
    for sx in (-1.0, 1.0):
        ab.box("chassis", sx * 5.95, 16.0, -5.65, 1.2, 25.6, 1.35, "titanium")

    # --- Interior Suit Rack (hanging tactical vest & undersuit!) ---
    ab.box("suit_rack", 0.0, 22.8, 1.6, 10.6, 0.52, 0.46, "brass")
    ab.box("suit_rack", 0.0, 22.0, 1.6, 0.52, 1.6, 0.68, "titanium")
    ab.box("suit_rack", 0.0, 21.1, 1.6, 6.4, 0.58, 0.85, "gunmetal")
    # Tactical vest chest plate + crisp white inner sleeves!
    ab.box("suit_rack", 0.0, 17.5, 1.65, 5.6, 6.6, 1.9, "heavy_slate")
    ab.box("suit_rack", 0.0, 17.7, 0.62, 4.4, 4.8, 0.48, "gunmetal")
    ab.box("suit_rack", -1.15, 18.6, 0.34, 1.45, 1.8, 0.32, "role_accent")
    ab.box("suit_rack", 1.15, 18.6, 0.34, 1.45, 1.8, 0.32, "role_accent")
    for sx in (-1.0, 1.0):
        ab.box("suit_rack", sx * 3.55, 17.9, 1.65, 1.55, 5.4, 1.45, "suit_white")
        ab.box("suit_rack", sx * 1.45, 11.9, 1.65, 2.0, 4.8, 1.55, "heavy_slate")
    ab.box("suit_rack", 0.0, 14.3, 1.52, 5.2, 0.92, 2.25, "brass")  # tactical belt!

    # --- Glowing Role LED bar (cyan / lime / amber variants!) ---
    ab.box("role_led", 0.0, 29.8, -7.22, 11.2, 1.55, 0.58, "gunmetal")
    ab.box("role_led", 0.0, 29.8, -7.56, 9.6, 0.78, 0.28, "role_accent")
    ab.box("role_led", -5.2, 29.8, -7.42, 0.42, 1.25, 0.36, "titanium")
    ab.box("role_led", 5.2, 29.8, -7.42, 0.42, 1.25, 0.36, "titanium")

    # --- Double Hinged Armored Doors (pivot at outer edges ±6.8, -6.2) ---
    for dname, sx in (("door_l", -1.0), ("door_r", 1.0)):
        cx = sx * 3.45
        ab.box(dname, cx, 16.0, -6.45, 6.65, 25.0, 0.85, "dark_steel")
        # Stamped proud front armor panel
        ab.box(dname, cx, 16.8, -6.96, 5.1, 18.8, 0.36, "titanium")
        # Upper louver vents (3 staggered horizontal slats!)
        for j in range(3):
            ab.box(dname, cx, 23.6 - j * 1.25, -7.22, 3.6, 0.52, 0.28, "heavy_slate")
        # Vertical role accent pip bar near outer hinge side
        ab.box(dname, sx * 5.65, 21.8, -7.22, 0.42, 2.8, 0.40, "role_accent")
        # Lower hazard stripe trim
        ab.box(dname, cx, 5.6, -6.96, 5.2, 1.35, 0.38, "hazard_yellow")
        # Outer cylindrical hinge knuckles
        for hy in (7.8, 16.0, 24.2):
            ab.box(dname, sx * 6.82, hy, -6.58, 0.72, 2.2, 0.92, "brass")
        # Central vertical locking rod & heavy latch handle
        ab.box(dname, sx * 0.85, 16.0, -7.12, 0.52, 19.6, 0.34, "heavy_slate")
        ab.box(dname, sx * 0.92, 15.2, -7.42, 0.78, 3.6, 0.48, "brass")

    # Unique right-door stencil ID plate & mini keycard reader
    ab.box("door_r", 3.45, 18.4, -7.22, 3.6, 1.45, 0.26, "heavy_slate")
    ab.box("door_r", 2.35, 15.2, -7.26, 1.15, 2.2, 0.30, "gunmetal")
    ab.box("door_r", 2.35, 15.65, -7.46, 0.65, 0.65, 0.20, "role_accent")
    # Unique left-door stencil badge
    ab.box("door_l", -3.45, 18.4, -7.22, 3.6, 1.45, 0.26, "heavy_slate")
    ab.box("door_l", -3.45, 18.4, -7.40, 2.4, 0.52, 0.18, "suit_white")

    anims = {
        "animation.tactical_locker.closed": {
            "loop": True,
            "animation_length": 2.0,
            "bones": {
                "door_l": {"rotation": {"0.0": [0, 0, 0], "2.0": [0, 0, 0]}},
                "door_r": {"rotation": {"0.0": [0, 0, 0], "2.0": [0, 0, 0]}},
            },
        },
        "animation.tactical_locker.open": {
            "loop": "hold_on_last_frame",
            "animation_length": 1.0,
            "bones": {
                "door_l": {"rotation": {"0.0": [0, 0, 0], "0.55": [0, 112, 0], "0.75": [0, 108, 0], "1.0": [0, 108, 0]}},
                "door_r": {"rotation": {"0.0": [0, 0, 0], "0.55": [0, -112, 0], "0.75": [0, -108, 0], "1.0": [0, -108, 0]}},
                "suit_rack": {"rotation": {"0.0": [0, 0, 0], "0.4": [3, 0, 0], "0.7": [-1.5, 0, 0], "1.0": [0, 0, 0]}},
            },
        },
    }
    return ab, anims


def write_block_jsons(name: str):
    bs = {
        "variants": {
            "facing=north": {"model": f"basenexus:block/{name}"},
            "facing=south": {"model": f"basenexus:block/{name}", "y": 180},
            "facing=west": {"model": f"basenexus:block/{name}", "y": 270},
            "facing=east": {"model": f"basenexus:block/{name}", "y": 90},
        }
    }
    p_bs = os.path.join(ASSETS, "blockstates", f"{name}.json")
    os.makedirs(os.path.dirname(p_bs), exist_ok=True)
    with open(p_bs, "w", encoding="utf-8") as f:
        json.dump(bs, f, indent=2)

    bm = {"textures": {"particle": f"basenexus:block/{name}"}}
    p_bm = os.path.join(ASSETS, "models", "block", f"{name}.json")
    os.makedirs(os.path.dirname(p_bm), exist_ok=True)
    with open(p_bm, "w", encoding="utf-8") as f:
        json.dump(bm, f, indent=2)

    im = {
        "parent": "minecraft:builtin/entity",
        "display": {
            "gui": {"rotation": [26, 220, 0], "translation": [0, -3.5, 0], "scale": [0.40, 0.40, 0.40]},
            "ground": {"rotation": [0, 0, 0], "translation": [0, 2, 0], "scale": [0.22, 0.22, 0.22]},
            "fixed": {"rotation": [0, 180, 0], "translation": [0, -3.5, 0], "scale": [0.40, 0.40, 0.40]},
            "thirdperson_righthand": {"rotation": [75, 45, 0], "translation": [0, 1.5, 0], "scale": [0.25, 0.25, 0.25]},
            "thirdperson_lefthand": {"rotation": [75, 45, 0], "translation": [0, 1.5, 0], "scale": [0.25, 0.25, 0.25]},
            "firstperson_righthand": {"rotation": [0, 45, 0], "translation": [0, -1, 0], "scale": [0.28, 0.28, 0.28]},
            "firstperson_lefthand": {"rotation": [0, 225, 0], "translation": [0, -1, 0], "scale": [0.28, 0.28, 0.28]},
        },
    }
    p_im = os.path.join(ASSETS, "models", "item", f"{name}.json")
    os.makedirs(os.path.dirname(p_im), exist_ok=True)
    with open(p_im, "w", encoding="utf-8") as f:
        json.dump(im, f, indent=2)
    print(f"[BLOCK JSONS] {name} blockstate + block model + item model written")


def main():
    # ---- CRYO POD ----
    clear_scene()
    cryo_ab, cryo_anims = build_cryo_pod()
    rep = audit_asset(cryo_ab)
    assert rep["neg_sz"] == 0, f"cryo_pod neg_sz={rep['neg_sz']}"
    assert rep["same_normal_coplanar"] == 0, f"cryo_pod same_normal_coplanar={rep['same_normal_coplanar']}"
    cryo_fill = pack_uvs(cryo_ab, pad=1)
    rep2 = audit_asset(cryo_ab)
    assert rep2["bad_uv"] == 0, f"cryo_pod bad_uv={rep2['bad_uv']}"

    configure_cycles(samples=24)
    cryo_tex = os.path.join(ASSETS, "textures", "block", "cryo_pod.png")
    cryo_glow = os.path.join(ASSETS, "textures", "block", "cryo_pod_glowmask.png")
    mats = make_materials()
    obj = build_blender_mesh(cryo_ab, mats)
    bake_textures(obj, mats, cryo_tex, cryo_glow, cryo_ab.atlas_w, cryo_ab.atlas_h)

    # Second variant: cryo_pod_cyan (all amber LEDs -> bright cryo-cyan!)
    clear_scene()
    configure_cycles(samples=24)
    cryo_cyan_tex = os.path.join(ASSETS, "textures", "block", "cryo_pod_cyan.png")
    cryo_cyan_glow = os.path.join(ASSETS, "textures", "block", "cryo_pod_cyan_glowmask.png")
    mats_cyan = make_materials({
        "amber_led": ((0.060, 0.860, 1.000), 0.00, 0.14, (0.08, 0.88, 1.00), 5.2, 1.1, 0.0, 0.0),
    })
    obj_c = build_blender_mesh(cryo_ab, mats_cyan)
    bake_textures(obj_c, mats_cyan, cryo_cyan_tex, cryo_cyan_glow, cryo_ab.atlas_w, cryo_ab.atlas_h)

    export_geo(cryo_ab, os.path.join(ASSETS, "geo", "block", "cryo_pod.geo.json"), visible_bounds=(1.8, 3.4, (0.0, 1.4, 0.0)))
    export_anim(cryo_anims, os.path.join(ASSETS, "animations", "block", "cryo_pod.animation.json"))
    write_block_jsons("cryo_pod")

    # ---- TACTICAL LOCKER ----
    clear_scene()
    lock_ab, lock_anims = build_tactical_locker()
    lrep = audit_asset(lock_ab)
    assert lrep["neg_sz"] == 0, f"tactical_locker neg_sz={lrep['neg_sz']}"
    assert lrep["same_normal_coplanar"] == 0, f"tactical_locker same_normal_coplanar={lrep['same_normal_coplanar']}"
    lock_fill = pack_uvs(lock_ab, pad=1)
    lrep2 = audit_asset(lock_ab)
    assert lrep2["bad_uv"] == 0, f"tactical_locker bad_uv={lrep2['bad_uv']}"

    lock_variants = [
        ("tactical_locker",       ((0.060, 0.840, 1.000), 0.00, 0.14, (0.08, 0.86, 1.00), 5.2, 1.1, 0.0, 0.0)),  # cyan RESEARCH_LEAD
        ("tactical_locker_lime",  ((0.280, 0.980, 0.100), 0.00, 0.14, (0.28, 1.00, 0.11), 5.2, 1.1, 0.0, 0.0)),  # lime SITE_SECURITY
        ("tactical_locker_amber", ((1.000, 0.560, 0.045), 0.00, 0.14, (1.00, 0.58, 0.06), 5.2, 1.1, 0.0, 0.0)),  # amber SOLO_OVERRIDE
    ]
    lock_paths = {}
    for vname, role_spec in lock_variants:
        clear_scene()
        configure_cycles(samples=24)
        tp = os.path.join(ASSETS, "textures", "block", f"{vname}.png")
        gp = os.path.join(ASSETS, "textures", "block", f"{vname}_glowmask.png")
        mats_l = make_materials({"role_accent": role_spec})
        obj_l = build_blender_mesh(lock_ab, mats_l)
        bake_textures(obj_l, mats_l, tp, gp, lock_ab.atlas_w, lock_ab.atlas_h)
        lock_paths[vname] = (tp, gp)

    export_geo(lock_ab, os.path.join(ASSETS, "geo", "block", "tactical_locker.geo.json"), visible_bounds=(1.8, 2.6, (0.0, 1.0, 0.0)))
    export_anim(lock_anims, os.path.join(ASSETS, "animations", "block", "tactical_locker.animation.json"))
    write_block_jsons("tactical_locker")

    # ---- Render 2x2 Cycles Contact Sheet ----
    tw, th = 768, 640
    tiles = []

    def make_cam():
        cd = bpy.data.cameras.new("cam")
        co = bpy.data.objects.new("cam", cd)
        bpy.context.collection.objects.link(co)
        bpy.context.scene.camera = co
        return co, cd

    def add_floor():
        bpy.ops.mesh.primitive_plane_add(size=120, location=(0, 0, -0.02))
        fl = bpy.context.active_object
        fm = bpy.data.materials.new("fl")
        fm.use_nodes = True
        bs = fm.node_tree.nodes.get("Principled BSDF")
        bs.inputs["Base Color"].default_value = (0.032, 0.042, 0.056, 1.0)
        bs.inputs["Roughness"].default_value = 0.58
        bs.inputs["Metallic"].default_value = 0.35
        fl.data.materials.append(fm)

    # Tile 0: Cryo-Pod CLOSED (amber->cyan status strip)
    clear_scene()
    configure_cycles(samples=36)
    bpy.context.scene.view_settings.view_transform = 'AgX'
    bpy.context.scene.view_settings.look = 'AgX - Medium High Contrast'
    add_studio_lighting(scale=1.6, bg_color=(0.022, 0.032, 0.048, 1.0))
    add_floor()
    m0 = make_materials()
    o0 = build_blender_mesh(cryo_ab, m0)
    apply_baked_preview_material(o0, cryo_tex, cryo_glow, "cryo_closed")
    co, cd = make_cam()
    t0 = os.path.join(SCRIPT_DIR, "tile_block_0_cryo_closed.png")
    render_tile(co, cd, (-34.0, 44.0, 29.0), (0.0, 0.0, 16.0), 42.0, t0, tw, th)
    tiles.append(t0)

    # Tile 1: Cryo-Pod OPEN (cyan swap + sliding door UP showing sculpted interior!)
    clear_scene()
    configure_cycles(samples=36)
    bpy.context.scene.view_settings.view_transform = 'AgX'
    bpy.context.scene.view_settings.look = 'AgX - Medium High Contrast'
    add_studio_lighting(scale=1.6, bg_color=(0.022, 0.032, 0.048, 1.0))
    add_floor()
    m1 = make_materials()
    o1 = build_blender_mesh(cryo_ab, m1, pose_overrides={"door": ((0, 0, 0), (0, 18.2, 0))})
    apply_baked_preview_material(o1, cryo_cyan_tex, cryo_cyan_glow, "cryo_open")
    co, cd = make_cam()
    t1 = os.path.join(SCRIPT_DIR, "tile_block_1_cryo_open.png")
    render_tile(co, cd, (44.0, 62.0, 38.0), (0.0, 0.0, 23.0), 34.0, t1, tw, th)
    tiles.append(t1)

    # Tile 2: Tactical Locker PAIR CLOSED (cyan Research Lead + lime Site Security!)
    clear_scene()
    configure_cycles(samples=36)
    bpy.context.scene.view_settings.view_transform = 'AgX'
    bpy.context.scene.view_settings.look = 'AgX - Medium High Contrast'
    add_studio_lighting(scale=1.8, bg_color=(0.022, 0.032, 0.048, 1.0))
    add_floor()
    ml_a = make_materials({"role_accent": lock_variants[0][1]})
    ol_a = build_blender_mesh(lock_ab, ml_a, obj_name="locker_cyan", offset_bl=(-9.5, 0, 0))
    apply_baked_preview_material(ol_a, *lock_paths["tactical_locker"], "locker_cyan")
    ml_b = make_materials({"role_accent": lock_variants[1][1]})
    ol_b = build_blender_mesh(lock_ab, ml_b, obj_name="locker_lime", offset_bl=(9.5, 0, 0))
    apply_baked_preview_material(ol_b, *lock_paths["tactical_locker_lime"], "locker_lime")
    co, cd = make_cam()
    t2 = os.path.join(SCRIPT_DIR, "tile_block_2_lockers_closed.png")
    render_tile(co, cd, (-22.0, 56.0, 28.0), (0.0, 0.0, 16.0), 44.0, t2, tw, th)
    tiles.append(t2)

    # Tile 3: Tactical Locker OPEN (lime showing suit_rack, vest, helmet!)
    clear_scene()
    configure_cycles(samples=36)
    bpy.context.scene.view_settings.view_transform = 'AgX'
    bpy.context.scene.view_settings.look = 'AgX - Medium High Contrast'
    add_studio_lighting(scale=1.6, bg_color=(0.022, 0.032, 0.048, 1.0))
    add_floor()
    ml_o = make_materials({"role_accent": lock_variants[1][1]})
    ol_o = build_blender_mesh(
        lock_ab, ml_o,
        pose_overrides={
            "door_l": ((0, 108, 0), (0, 0, 0)),
            "door_r": ((0, -108, 0), (0, 0, 0)),
        },
    )
    apply_baked_preview_material(ol_o, *lock_paths["tactical_locker_lime"], "locker_open")
    # Interior overhead LED bounce for realistic preview visibility
    ld_in = bpy.data.lights.new("interior_led", type='POINT')
    ld_in.energy = 2600.0
    ld_in.shadow_soft_size = 2.0
    ld_in.color = (0.86, 0.96, 1.0)
    lo_in = bpy.data.objects.new("interior_led", ld_in)
    lo_in.location = (0.0, 4.0, 25.0)
    bpy.context.collection.objects.link(lo_in)
    co, cd = make_cam()
    t3 = os.path.join(SCRIPT_DIR, "tile_block_3_locker_open.png")
    render_tile(co, cd, (-12.0, 46.0, 22.0), (0.0, 0.0, 16.5), 40.0, t3, tw, th)
    tiles.append(t3)

    # Save combined .blend
    clear_scene()
    configure_cycles(samples=24)
    add_studio_lighting(scale=2.2, bg_color=(0.022, 0.032, 0.048, 1.0))
    add_floor()
    m_c1 = make_materials()
    o_c1 = build_blender_mesh(cryo_ab, m_c1, obj_name="cryo_closed", offset_bl=(-22, 0, 0))
    apply_baked_preview_material(o_c1, cryo_tex, cryo_glow, "cryo_closed")
    m_c2 = make_materials()
    o_c2 = build_blender_mesh(cryo_ab, m_c2, obj_name="cryo_open", pose_overrides={"door": ((0, 0, 0), (0, 18.2, 0))}, offset_bl=(0, 0, 0))
    apply_baked_preview_material(o_c2, cryo_cyan_tex, cryo_cyan_glow, "cryo_open")
    m_l1 = make_materials({"role_accent": lock_variants[1][1]})
    o_l1 = build_blender_mesh(lock_ab, m_l1, obj_name="locker_open", pose_overrides={"door_l": ((0, 108, 0), (0, 0, 0)), "door_r": ((0, -108, 0), (0, 0, 0))}, offset_bl=(24, 0, 0))
    apply_baked_preview_material(o_l1, *lock_paths["tactical_locker_lime"], "locker_open")
    blend_p = os.path.join(SCRIPT_DIR, "cryo_locker_v15.blend")
    bpy.ops.wm.save_as_mainfile(filepath=blend_p)
    print(f"[BLEND] Saved {blend_p}")

    stitch_grid(tiles, cols=2, rows=2, tw=tw, th=th, out_path=OUT_SHEET)
    print("\n=== HERO BLOCKS SUMMARY ===")
    print(f"  cryo_pod         cubes={rep['cubes']:3d} bones={len(cryo_ab.bone_meta):2d} uv_fill={cryo_fill:4.1f}% coplanar={rep['same_normal_coplanar']} bad_uv={rep2['bad_uv']} neg_sz={rep['neg_sz']}")
    print(f"  tactical_locker  cubes={lrep['cubes']:3d} bones={len(lock_ab.bone_meta):2d} uv_fill={lock_fill:4.1f}% coplanar={lrep['same_normal_coplanar']} bad_uv={lrep2['bad_uv']} neg_sz={lrep['neg_sz']}")


if __name__ == "__main__":
    main()
