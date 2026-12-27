"""
V16.1 Hero 3D GeckoLib Asset Builder (real Blender 5.3 Cycles CUDA Diffuse+AO+EMIT):
  1. base_core_t5_breached (320-420 cubes, 512x512) — 5x5 Half-Destroyed / Half-Infected T5 Ruin
  2. seed_zero_case        (65-85 cubes, 256x256)   — Armored Aegis-Nexus Hardcase w/ lid + core_t0
  3. Contact sheet showing breached T5 (front/rear/top), seed_zero_case (closed/open/on-back),
     and both cryo_suit_{slim,classic}.png overlays on real 3D player dummy rigs!

Run:
  "C:/Program Files/Blender Foundation/Blender 5.3/blender.exe" --background --python scratch/v8_v16_hero/build_v16_hero.py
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
import numpy as np
from geo_lib_v8 import (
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
OUT_SHEET = os.path.join(BRAIN_DIR, "v16_hero_contact_sheet.png")
os.makedirs(BRAIN_DIR, exist_ok=True)


# ---------------------------------------------------------------------------
# 1. BASE CORE T5 BREACHED (5x5 Half-Destroyed / Half-Infected Ruin, ~360 cubes)
#    Coordinate frame: geo -X = World EAST (BLAST-DESTROYED / SLAG / LEANING LEG)
#                      geo +X = World WEST (ERUPTING VIREX MYCELIUM / BONE RIBS / SPORE SACS)
# ---------------------------------------------------------------------------
def _oct_ring_arc(ab: AssetBuilder, bone: str, cy: float, apothem: float, thick: float, h: float,
                  seg_indices, seg_mat_fn, node_mat_fn=None, pivot_y: float = 61.0):
    side_len = 2.0 * apothem * math.tan(math.pi / 8.0) + 0.55
    for i in seg_indices:
        ang = i * 45.0
        sm = seg_mat_fn(i)
        if sm is None:
            continue
        # Slight per-segment height jitter eliminates diagonal joint coplanarity!
        hj = h + (0.28 if i % 2 == 0 else -0.22)
        ab.box(bone, 0.0, cy, -apothem, side_len, hj, thick, sm, rot=(0, ang, 0), pivot=(0, pivot_y, 0))
        if node_mat_fn is not None:
            nm = node_mat_fn(i)
            if nm is not None:
                ab.box(bone, 0.0, cy, -apothem - thick * 0.25, 3.8, hj + 1.25, thick + 1.35, nm,
                       rot=(0, ang + 22.5, 0), pivot=(0, pivot_y, 0))


def build_base_core_t5_breached() -> AssetBuilder:
    ab = AssetBuilder("base_core_t5_breached", 512, 512)
    ab.add_bone("root", None, (0.0, 0.0, 0.0))
    ab.add_bone("pedestal", "root", (0.0, 0.0, 0.0))
    ab.add_bone("pylons", "root", (0.0, 0.0, 0.0))
    ab.add_bone("tokamak_coils", "root", (0.0, 61.0, 0.0))
    ab.add_bone("coolant_manifolds", "root", (0.0, 0.0, 0.0))
    ab.add_bone("stabilizers", "root", (0.0, 0.0, 0.0))
    # Exact port bones matching base_core_t5.geo.json contract!
    ab.add_bone("port_fe_n", "root", (0.0, 8.0, -40.0))
    ab.add_bone("port_fe_s", "root", (0.0, 8.0, 40.0))
    ab.add_bone("port_fe_e", "root", (-40.0, 8.0, 0.0))
    ab.add_bone("port_fe_w", "root", (40.0, 8.0, 0.0))
    ab.add_bone("port_coolant", "root", (-40.0, 8.0, -16.0))
    ab.add_bone("port_kinetic", "root", (40.0, 8.0, -16.0))
    ab.add_bone("port_data", "root", (-16.0, 8.0, 40.0))
    ab.add_bone("wire_anchor", "root", (0.0, 96.0, 0.0))
    # Animated reactor bones
    ab.add_bone("ring_inner", "root", (0.0, 61.0, 0.0))
    ab.add_bone("ring_outer", "root", (0.0, 61.0, 0.0))
    ab.add_bone("ring_apex", "root", (0.0, 83.0, 0.0))
    ab.add_bone("crystal", "root", (0.0, 61.0, 0.0))
    ab.add_bone("crystal_shards", "root", (0.0, 61.0, 0.0))
    # Virex bio-eruption bones
    ab.add_bone("mycelium_growth", "root", (0.0, 0.0, 0.0))
    ab.add_bone("bone_ribs", "root", (0.0, 46.0, 0.0))
    ab.add_bone("spore_sacs", "root", (0.0, 48.0, 0.0))

    # ===================================================================
    # 1. CRACKED, HALF-SCORCHED, HALF-OVERGROWN 5x5 PEDESTAL (y=0..24)
    # ===================================================================
    # Tier 1 octagonal plinth (east scorched slab vs west mycelium-wrapped, staggered Y & X!)
    ab.box("pedestal", -19.5, 2.20, 0.0, 39.2, 4.40, 48.0, "scorched_slate")
    ab.box("pedestal",  19.8, 2.12, 0.0, 38.4, 4.00, 48.2, "heavy_slate")
    ab.box("pedestal", 0.0, 2.08, 0.0, 48.0, 3.84, 78.4, "heavy_slate")
    ab.box("pedestal", 0.0, 2.18, 0.0, 61.8, 3.52, 61.8, "dark_steel")
    # Tier 2 capacitor deck (broken blast notch on East side, staggered X & Y!)
    ab.box("pedestal", -17.5, 7.66, 2.0, 34.5, 7.28, 38.0, "scorched_slate")
    ab.box("pedestal",  17.5, 7.50, 0.0, 35.0, 6.80, 43.0, "dark_steel")
    ab.box("pedestal", 0.0, 7.62, 0.0, 43.0, 6.78, 74.0, "dark_steel")
    ab.box("pedestal", 0.0, 7.56, 0.0, 56.2, 5.88, 56.2, "heavy_slate")
    # Blast crater slag slabs & molten fissures on East deck!
    ab.box("pedestal", -25.0, 11.4, -6.5, 11.2, 2.4, 9.8, "melted_slag", rot=(8, 12, -14))
    ab.box("pedestal", -19.5, 11.2,  8.2, 9.5, 2.2, 8.0, "melted_slag", rot=(-10, -18, 12))
    ab.box("pedestal", -28.0, 9.8, -1.5, 4.8, 1.4, 5.2, "spark_amber", rot=(0, 24, 18))
    ab.box("pedestal", -16.2, 12.1, -12.5, 8.6, 2.6, 5.4, "titanium", rot=(14, 30, -22))
    # Tier 3 sloped armor collar (partially sheared away on East!)
    ab.box("pedestal", -14.0, 13.20, 4.0, 27.0, 4.80, 31.0, "scorched_slate")
    ab.box("pedestal",  15.5, 13.38, 0.0, 31.0, 4.44, 38.0, "titanium")
    ab.box("pedestal", 0.0, 13.10, 0.0, 38.0, 4.10, 65.8, "titanium")
    # Corner bumpers (East two blasted/tilted, West two crusted with dark chitin!)
    for idx, ang in enumerate((45.0, 135.0, 225.0, 315.0)):
        is_east = ang in (45.0, 135.0)
        bm = "scorched_slate" if is_east else "titanium"
        tilt = (12, ang + 6, -10) if ang == 45.0 else ((0, ang, 0) if not is_east else (-8, ang - 4, 8))
        ab.box("pedestal", 0.0, 5.65, -34.2, 21.8, 10.2, 5.0, bm, rot=tilt, pivot=(0, 5.65, 0))
        if not is_east:
            ab.box("pedestal", 0.0, 12.24, -30.5, 17.8, 3.0, 3.4, "brass", rot=(0, ang, 0), pivot=(0, 12.24, 0))
            ab.box("pedestal", 0.0, 5.40, -36.8, 9.4, 1.8, 0.85, "spore_sac", rot=(0, ang, 0), pivot=(0, 5.40, 0))
        else:
            ab.box("pedestal", 0.0, 5.20, -36.6, 8.2, 1.6, 0.9, "melted_slag", rot=(10, ang, -6), pivot=(0, 5.20, 0))

    # Central divertor floor & half-ruined capacitor drum
    ab.box("pedestal", 0.0, 17.75, 0.0, 37.2, 4.70, 37.2, "dark_steel")
    ab.box("pedestal", 0.0, 17.65, 0.0, 36.8, 4.30, 36.8, "scorched_slate", rot=(0, 45, 0), pivot=(0, 17.65, 0))
    ab.box("pedestal", 0.0, 21.25, 0.0, 25.6, 2.75, 25.6, "heavy_slate")
    ab.box("pedestal", 0.0, 23.10, 0.0, 15.8, 1.35, 15.8, "copper_coil")
    ab.box("pedestal", -3.0, 24.05, 0.0, 5.2, 1.15, 8.6, "plasma_cyan")
    ab.box("pedestal",  3.6, 24.20, 0.0, 5.4, 1.45, 8.4, "bio_crimson")
    # Ruined divertor collar arcs (East cracked, West intact/corrupted)
    _oct_ring_arc(ab, "pedestal", 22.06, 17.8, 3.0, 2.2, [0, 1, 2, 4, 5, 6, 7],
                  lambda i: "melted_slag" if i in (1, 2) else "titanium", pivot_y=22.06)
    # 6 Capacitor drums (missing 2 on East blast zone!)
    for i in (0, 2, 3, 4, 5, 6):
        ang = 22.5 + i * 45.0
        ab.box("pedestal", 0.0, 17.8, -22.2, 5.4, 5.8, 4.8, "scorched_slate" if i in (0, 6) else "dark_steel",
               rot=(0, ang, 0), pivot=(0, 17.8, 0))
        ab.box("pedestal", 0.0, 17.8, -24.7, 3.4, 3.6, 0.85, "melted_slag" if i == 0 else "brass",
               rot=(0, ang, 0), pivot=(0, 17.8, 0))
    # Cardinal floor conduits (east flickering amber, west glowing crimson!)
    for ang, cm in ((0.0, "plasma_cyan"), (90.0, "spark_amber"), (180.0, "bio_crimson"), (270.0, "nerve_violet")):
        ab.box("pedestal", 0.0, 15.66, -26.5, 4.6, 0.82, 16.8, "dark_steel", rot=(0, ang, 0), pivot=(0, 15.66, 0))
        ab.box("pedestal", 0.0, 16.18, -26.5, 1.85, 0.62, 14.8, cm, rot=(0, ang, 0), pivot=(0, 16.18, 0))

    # ===================================================================
    # 2. PYLONS & CRYO-LEGS (East snapped & leaning; West intact + bio-wrapped!)
    # ===================================================================
    # Geo -X = World EAST => Ry(ang) maps (0,0,-1) to (-sin(ang), 0, -cos(ang))
    # So ang=45° -> (-0.707, -0.707) EAST-NORTH; ang=135° -> (-0.707, +0.707) EAST-SOUTH
    #    ang=225° -> (+0.707, +0.707) WEST-SOUTH; ang=315° -> (+0.707, -0.707) WEST-NORTH
    for ang in (45.0, 135.0, 225.0, 315.0):
        is_east = ang in (45.0, 135.0)
        # Knee foot
        ab.box("pylons", 0.0, 17.0, -29.0, 11.0, 14.0, 9.6, "scorched_slate" if is_east else "heavy_slate",
               rot=(0, ang, 0), pivot=(0, 17.0, 0))
        ab.box("pylons", 0.0, 19.5, -34.0, 8.2, 7.6, 2.2, "titanium", rot=(0, ang, 0), pivot=(0, 19.5, 0))
        if ang == 45.0:
            # catastrophically SNAPPED & LEANING cryo-leg (tipped steeply outward!)
            ab.box("pylons", 0.0, 32.0, -32.2, 7.6, 18.0, 6.2, "scorched_slate", rot=(18, ang, -16), pivot=(0, 24.0, 0))
            ab.box("pylons", -4.0, 44.5, -36.5, 7.0, 16.5, 5.6, "titanium", rot=(32, ang + 14, -28), pivot=(-4.0, 36.0, -32.0))
            # Dangling snapped copper busbars + sparking tip!
            ab.box("pylons", -2.5, 38.0, -29.5, 1.4, 17.0, 1.5, "copper_coil", rot=(24, ang, -34), pivot=(0, 34.0, 0))
            ab.box("pylons",  2.8, 39.5, -31.0, 1.3, 14.0, 1.4, "copper_coil", rot=(-18, ang, 22), pivot=(0, 34.0, 0))
            ab.box("pylons", -6.0, 50.8, -39.0, 2.2, 2.6, 2.2, "spark_amber", rot=(28, ang, -20), pivot=(-6.0, 50.8, -39.0))
            # Fallen top leg chunk resting on East plinth debris!
            ab.box("pylons", -24.5, 13.8, -22.5, 6.2, 13.0, 5.4, "dark_steel", rot=(76, 38, 14))
            ab.box("pylons", -29.5, 13.2, -24.0, 2.4, 4.2, 2.4, "melted_slag", rot=(70, 30, 10))
        elif ang == 135.0:
            # Severely cracked stub leg (upper half blown off!)
            ab.box("pylons", 0.0, 35.1, -32.2, 7.6, 24.0, 6.2, "dark_steel", rot=(0, ang, 0), pivot=(0, 35.1, 0))
            ab.box("pylons", 0.0, 51.0, -31.0, 7.1, 13.0, 5.8, "scorched_slate", rot=(-12, ang, 14), pivot=(0, 46.0, 0))
            # Sheared sparking copper busbar sticking upward!
            for sgn in (-1.0, 1.0):
                ab.box("pylons", sgn * 3.8, 42.0, -28.0, 1.3, 30.0, 1.6, "copper_coil", rot=(0, ang, 0), pivot=(0, 42.0, 0))
            ab.box("pylons", 0.0, 58.2, -29.6, 3.0, 2.8, 3.0, "spark_amber", rot=(15, ang, 20), pivot=(0, 58.2, -29.6))
            for fi in range(2):
                ab.box("pylons", 0.0, 41.5 + fi * 8.0, -36.0, 9.6, 1.5, 3.8, "cryo_steel", rot=(0, ang, 0), pivot=(0, 41.5 + fi * 8.0, 0))
        else:
            # Surviving West cryo-legs (standing tall, brass/copper + cryo radiators + partially bio-crusted!)
            ab.box("pylons", 0.0, 35.15, -32.2, 7.6, 24.5, 6.2, "titanium", rot=(0, ang, 0), pivot=(0, 35.15, 0))
            ab.box("pylons", 0.0, 56.0, -30.5, 7.2, 22.0, 5.8, "dark_steel", rot=(0, ang, 0), pivot=(0, 56.0, 0))
            ab.box("pylons", 0.0, 74.0, -26.8, 6.8, 17.0, 5.4, "titanium", rot=(0, ang, 0), pivot=(0, 74.0, 0))
            for sgn in (-1.0, 1.0):
                ab.box("pylons", sgn * 3.8, 49.0, -28.0, 1.3, 48.0, 1.6, "copper_coil", rot=(0, ang, 0), pivot=(0, 49.0, 0))
            ab.box("pylons", 0.0, 32.0, -28.0, 9.8, 2.0, 2.4, "white_ceramic", rot=(0, ang, 0), pivot=(0, 32.0, 0))
            ab.box("pylons", 0.0, 56.0, -28.0, 9.8, 2.0, 2.4, "white_ceramic", rot=(0, ang, 0), pivot=(0, 56.0, 0))
            for fi in range(4):
                fy = 41.5 + fi * 8.0
                ab.box("pylons", 0.0, fy, -36.0, 9.8, 1.5, 3.8, "cryo_steel", rot=(0, ang, 0), pivot=(0, fy, 0))
            ab.box("pylons", 0.0, 53.8, -36.8, 1.6, 29.0, 1.2, "nerve_violet" if ang == 225.0 else "plasma_cyan", rot=(0, ang, 0), pivot=(0, 53.8, 0))
            ab.box("pylons", 0.0, 83.2, -23.2, 7.6, 4.4, 9.4, "titanium", rot=(0, ang, 0), pivot=(0, 83.2, 0))
            ab.box("pylons", 0.0, 83.2, -19.2, 4.2, 2.5, 6.2, "brass", rot=(0, ang, 0), pivot=(0, 83.2, 0))
            ab.box("pylons", 0.0, 91.2, -25.0, 2.2, 12.6, 2.2, "dark_steel", rot=(0, ang, 0), pivot=(0, 91.2, 0))
            ab.box("pylons", 0.0, 98.4, -25.0, 1.3, 2.4, 1.3, "bio_crimson" if ang == 225.0 else "plasma_cyan", rot=(0, ang, 0), pivot=(0, 98.4, 0))

    # 4 Cardinal outer buttress towers (East blown low, West encrusted!)
    for ang in (0.0, 90.0, 180.0, 270.0):
        sh = 10.6 if ang == 90.0 else 15.6
        ab.box("pylons", 0.0, 22.0 - (15.6 - sh) * 0.5, -33.2, 11.4, sh, 8.8,
               "scorched_slate" if ang == 90.0 else "heavy_slate", rot=(0, ang, 0), pivot=(0, 22.0, 0))
        if ang != 90.0:
            ab.box("pylons", 0.0, 35.0, -31.8, 9.0, 13.0, 7.2, "titanium", rot=(0, ang, 0), pivot=(0, 35.0, 0))
            ab.box("pylons", 0.0, 45.2, -29.6, 7.0, 8.2, 5.8, "dark_steel", rot=(0, ang, 0), pivot=(0, 45.2, 0))
            ab.box("pylons", 0.0, 31.0, -36.0, 2.6, 22.0, 1.4,
                   "bio_crimson" if ang == 270.0 else "plasma_cyan", rot=(0, ang, 0), pivot=(0, 31.0, 0))
            ab.box("pylons", 0.0, 28.0, -35.9, 10.6, 2.0, 2.1, "brass", rot=(0, ang, 0), pivot=(0, 28.0, 0))
        else:
            ab.box("pylons", 0.0, 29.0, -32.2, 6.2, 7.2, 5.2, "melted_slag", rot=(14, ang, -18), pivot=(0, 29.0, 0))
            ab.box("pylons", 0.0, 28.0, -36.0, 2.2, 10.0, 1.5, "spark_amber", rot=(0, ang, 0), pivot=(0, 28.0, 0))

    # ===================================================================
    # 3. HALF-SHATTERED TOROIDAL TOKAMAK COILS & PF RINGS
    # ===================================================================
    # Missing coils on East blast zone (i=1, 2 snapped stumps!), intact/bio-crusted on West (i=4,5,6,7)
    for i in range(8):
        ang = i * 45.0
        if i in (1, 2):
            # Snapped blackened coil stumps pointing wildly into empty blast gap!
            ab.box("tokamak_coils", 0.0, 47.0, -24.0, 3.0, 11.0, 2.6, "melted_slag", rot=(22, ang, -14), pivot=(0, 42.0, 0))
            ab.box("tokamak_coils", 0.0, 43.2, -22.2, 3.2, 6.4, 4.4, "scorched_slate", rot=(0, ang, 0), pivot=(0, 61.0, 0))
            ab.box("tokamak_coils", 0.0, 52.2, -25.4, 1.8, 2.2, 1.8, "spark_amber", rot=(18, ang, 10), pivot=(0, 52.2, 0))
            continue
        is_bio = i in (5, 6, 7)
        ab.box("tokamak_coils", 0.0, 61.0, -23.6, 2.8, 28.0, 2.4, "copper_coil", rot=(0, ang, 0), pivot=(0, 61.0, 0))
        ab.box("tokamak_coils", 0.0, 61.0, -26.0, 3.8, 30.0, 2.6, "chitin_dark" if is_bio else "titanium", rot=(0, ang, 0), pivot=(0, 61.0, 0))
        ab.box("tokamak_coils", 0.0, 61.0, -27.5, 1.0, 19.0, 0.85,
               "bio_crimson" if is_bio else "plasma_cyan", rot=(0, ang, 0), pivot=(0, 61.0, 0))
        ab.box("tokamak_coils", 0.0, 43.2, -22.2, 3.2, 6.6, 4.4, "brass", rot=(0, ang, 0), pivot=(0, 61.0, 0))
        ab.box("tokamak_coils", 0.0, 78.8, -22.2, 3.2, 6.6, 4.4, "brass", rot=(0, ang, 0), pivot=(0, 61.0, 0))
        ab.box("tokamak_coils", 0.0, 61.0, -27.8, 4.4, 3.8, 1.8, "heavy_slate", rot=(0, ang, 0), pivot=(0, 61.0, 0))

    # Partial PF Rings (gapping across East breach!)
    _oct_ring_arc(ab, "tokamak_coils", 39.2, 24.8, 2.8, 2.4, [0, 2, 3, 4, 5, 6, 7],
                  lambda i: "scorched_slate" if i in (0, 2) else "dark_steel",
                  lambda i: "copper_coil" if i % 2 == 0 else None, pivot_y=61.0)
    _oct_ring_arc(ab, "tokamak_coils", 61.0, 28.4, 1.8, 1.9, [3, 4, 5, 6, 7],
                  lambda i: "chitin_dark" if i in (5, 6) else "titanium",
                  lambda i: "bio_crimson" if i == 6 else "spark_amber" if i == 3 else None, pivot_y=61.0)
    _oct_ring_arc(ab, "tokamak_coils", 83.0, 17.6, 2.6, 2.4, [3, 4, 5, 6, 7],
                  lambda i: "titanium", lambda i: "plasma_cyan" if i == 4 else None, pivot_y=83.0)

    # Surviving coolant manifolds & stabilizers (only 5 manifolds + 4 stabilizers!)
    for i in (0, 3, 4, 5, 6):
        ang = 22.5 + i * 45.0
        ab.box("coolant_manifolds", 0.0, 22.4, -27.0, 3.0, 3.0, 7.6, "cryo_steel", rot=(0, ang, 0), pivot=(0, 22.4, 0))
        ab.box("coolant_manifolds", 0.0, 23.2, -30.2, 4.0, 4.0, 4.0, "brass", rot=(0, ang, 0), pivot=(0, 23.2, 0))
        ab.box("coolant_manifolds", 0.0, 31.4, -29.8, 2.8, 13.8, 2.8, "cryo_steel", rot=(0, ang, 0), pivot=(0, 31.4, 0))
        ab.box("coolant_manifolds", 0.0, 31.4, -31.3, 1.0, 9.6, 0.72,
               "bio_crimson" if i in (5, 6) else "plasma_cyan", rot=(0, ang, 0), pivot=(0, 31.4, 0))

    for ang in (225.0, 315.0):
        ab.box("stabilizers", 0.0, 36.60, -29.0, 3.6, 2.5, 6.0, "dark_steel", rot=(0, ang, 0), pivot=(0, 36.60, 0))
        ab.box("stabilizers", 0.0, 36.68, -30.5, 4.4, 3.4, 1.4, "brass", rot=(0, ang, 0), pivot=(0, 36.68, 0))
        ab.box("stabilizers", 0.0, 36.68, -31.32, 2.2, 2.2, 1.6, "plasma_cyan", rot=(0, ang, 0), pivot=(0, 36.68, 0))
    for ang in (0.0, 180.0, 270.0):
        ab.box("stabilizers", 0.0, 37.5, -25.8, 3.4, 2.6, 9.2, "dark_steel", rot=(0, ang, 0), pivot=(0, 37.5, 0))
        ab.box("stabilizers", 0.0, 37.5, -21.01, 2.0, 2.0, 1.4, "spark_amber" if ang == 0 else "bio_crimson", rot=(0, ang, 0), pivot=(0, 37.5, 0))

    # ===================================================================
    # 4. PORT CONTRACT BONES (exact 5x5 face coordinates preserved!)
    # ===================================================================
    port_defs = [
        ("port_fe_n", (0.0, 8.0, -39.0), (11.0, 10.0, 3.4), "plasma_cyan"),
        ("port_fe_s", (0.0, 8.0,  39.0), (11.0, 10.0, 3.4), "plasma_cyan"),
        ("port_fe_e", (-39.0, 8.0, 0.0), (3.4, 10.0, 11.0), "spark_amber"),
        ("port_fe_w", ( 39.0, 8.0, 0.0), (3.4, 10.0, 11.0), "bio_crimson"),
        ("port_coolant", (-39.0, 8.0, -16.0), (3.4, 9.2, 9.2), "plasma_cyan"),
        ("port_kinetic", ( 39.0, 8.0, -16.0), (3.4, 9.2, 9.2), "brass"),
        ("port_data",    (-16.0, 8.0,  39.0), (9.8, 8.8, 3.4), "data_teal"),
    ]
    for pname, (px, py, pz), (sx, sy, sz), lm in port_defs:
        ab.box(pname, px, py, pz, sx, sy, sz, "dark_steel")
        if sx < sz:
            off = -2.0 if px < 0 else 2.0
            ab.box(pname, px + off, py, pz, 0.9, sy * 0.55, sz * 0.55, lm)
        else:
            off = -2.0 if pz < 0 else 2.0
            ab.box(pname, px, py, pz + off, sx * 0.55, sy * 0.55, 0.9, lm)
    ab.box("wire_anchor", 0.0, 90.0, 0.0, 4.6, 6.2, 4.6, "dark_steel")
    ab.box("wire_anchor", 0.0, 93.4, 0.0, 5.8, 1.35, 5.8, "white_ceramic")
    ab.box("wire_anchor", 0.0, 95.8, 0.0, 3.6, 3.4, 3.6, "brass")
    ab.box("wire_anchor", 0.0, 98.4, 0.0, 1.8, 2.2, 1.8, "spark_amber")

    # ===================================================================
    # 5. BROKEN / TILTED GYRO RINGS + SHATTERED HALF-INFECTED CRYSTAL
    # ===================================================================
    _oct_ring_arc(ab, "ring_inner", 61.0, 12.9, 1.2, 1.6, [0, 3, 4, 5, 6, 7],
                  lambda i: "titanium", lambda i: "plasma_cyan" if i in (0, 7) else "bio_crimson", pivot_y=61.0)
    _oct_ring_arc(ab, "ring_outer", 61.0, 16.5, 1.4, 1.8, [2, 3, 4, 5, 6],
                  lambda i: "dark_steel" if i in (2, 3) else "chitin_dark",
                  lambda i: "spark_amber" if i == 2 else "nerve_violet", pivot_y=61.0)
    _oct_ring_arc(ab, "ring_apex", 83.0, 11.2, 1.5, 1.9, [3, 4, 5, 6, 7],
                  lambda i: "titanium", lambda i: "plasma_cyan" if i == 7 else None, pivot_y=83.0)

    # Half-shattered cyan crystal + erupting crimson Virex heart cyst!
    ab.box("crystal", -1.6, 61.0, 0.0, 4.4, 15.2, 5.0, "crystal_core", rot=(0, 0, -6), pivot=(-1.6, 61.0, 0.0))
    ab.box("crystal", -2.2, 61.0, 0.0, 7.2, 10.2, 7.6, "crystal_outer", rot=(0, 45, -8), pivot=(-2.2, 61.0, 0.0))
    ab.box("crystal", -1.4, 71.2, 0.0, 3.6, 5.0, 3.6, "crystal_core", rot=(6, 45, -14), pivot=(-1.4, 68.0, 0.0))
    ab.box("crystal", -1.8, 50.6, 0.0, 3.8, 4.8, 3.8, "crystal_outer", rot=(0, 22.5, 0), pivot=(-1.8, 50.6, 0))
    # Erupting crimson Virex bio-core devouring the West half of the crystal!
    ab.box("crystal",  3.1, 61.4, -0.6, 6.4, 10.8, 6.8, "flesh_crimson", rot=(8, 18, 10), pivot=(3.1, 61.4, -0.6))
    ab.box("crystal",  4.2, 61.8, -1.2, 4.8, 6.8, 4.8, "bio_crimson", rot=(14, 42, -10), pivot=(4.2, 61.8, -1.2))
    ab.box("crystal",  2.6, 68.8,  0.4, 4.0, 5.4, 4.0, "spore_sac", rot=(-12, 20, 18), pivot=(2.6, 68.8, 0.4))
    ab.box("crystal",  2.8, 53.0, -0.8, 4.2, 4.8, 4.2, "flesh_raw", rot=(10, -25, 14), pivot=(2.8, 53.0, -0.8))
    ab.box("crystal",  0.8, 63.0, -4.4, 2.2, 2.2, 2.2, "nerve_violet", rot=(24, 30, 0), pivot=(0.8, 63.0, -4.4))
    # Orbiting broken shards (mix of cyan glass + floating bone/flesh splinters!)
    shard_specs = [
        (-9.8, 63.4, -8.5, "crystal_outer", (18, 32, -24)),
        (-11.2, 57.6,  8.0, "crystal_core", (-22, -28, 18)),
        ( 10.4, 65.2, -9.2, "bio_crimson", (14, -40, 26)),
        (  9.8, 56.8,  9.4, "bone_ivory", (-16, 48, -20)),
    ]
    for sx, sy, sz, sm, sr in shard_specs:
        ab.box("crystal_shards", sx, sy, sz, 2.1, 5.8, 2.1, sm, rot=sr, pivot=(0.0, 61.0, 0.0))
        ab.box("crystal_shards", sx, sy, sz, 2.8, 1.1, 2.8, "brass" if "crystal" in sm else "chitin_dark", rot=sr, pivot=(0.0, 61.0, 0.0))

    # ===================================================================
    # 6. ERUPTING VIREX MYCELIUM TENDRILS, BONE RIBS & SPORE SACS (West / +X!)
    # ===================================================================
    # Thick knotted fleshy roots crawling from West ground (+X) up the plinth into the broken crystal!
    tendril_paths = [
        [(36.0, 1.5, -24.0), (31.0, 12.0, -21.0), (24.0, 28.0, -16.0), (16.0, 44.0, -10.0), (7.5, 58.0, -4.0)],
        [(37.5, 1.5,   4.0), (32.5, 14.0,   5.0), (25.5, 32.0,   3.0), (17.5, 49.0,   1.0), (6.8, 60.0,  1.5)],
        [(34.0, 1.5,  24.0), (28.5, 15.0,  21.0), (21.0, 31.0,  15.0), (13.0, 47.0,   9.0), (6.2, 57.5,  4.0)],
        [(18.0, 1.5, -34.0), (16.5, 16.0, -28.0), (13.0, 34.0, -21.0), ( 8.5, 50.0, -11.0), (3.5, 62.0, -3.5)],
        [(16.0, 1.5,  33.0), (15.0, 15.0,  27.0), (12.0, 33.0,  19.0), ( 8.0, 48.0,  10.0), (3.2, 58.5,  3.2)],
        [(26.0, 4.0, -12.0), (22.0, 18.0,  -4.0), (17.0, 24.0,   8.0), (12.0, 18.0,  20.0)],
        [(28.0, 24.0, -18.0), (24.0, 46.0, -19.0), (18.0, 68.0, -12.0), (9.0, 78.0, -4.0)],
        [(27.0, 24.0,  18.0), (23.0, 48.0,  18.0), (17.0, 70.0,  11.0), (8.0, 79.0,  3.0)],
        # Ground creep spreading across NW/SW plinth floor!
        [(39.0, 4.8, -10.0), (28.0, 11.8, -10.5), (16.0, 16.8, -7.5)],
        [(38.5, 4.8,  13.0), (27.5, 12.2,  14.0), (14.5, 17.2, 11.0)],
    ]
    for ti, path in enumerate(tendril_paths):
        ms = ["mycelium_dark", "flesh_crimson", "mycelium_dark", "flesh_raw"] if ti % 2 == 0 else ["flesh_crimson", "chitin_dark", "nerve_violet", "mycelium_dark"]
        ab.chain("mycelium_growth", path, w0=4.2 if ti < 5 else 3.1, w1=2.0 if ti < 5 else 1.7, mats=ms, overlap=0.7)

    # Massive arching pale ivory BONE RIBS erupting from West side shielding the infected crystal!
    rib_arcs = [
        [(22.0, 42.0, -14.0), (26.5, 56.0, -12.0), (22.0, 72.0,  -8.0), (11.0, 82.0, -3.0)],
        [(24.0, 42.0,  -4.0), (29.0, 58.0,  -3.5), (24.5, 74.0,  -2.5), (12.0, 85.0, -1.0)],
        [(24.0, 42.0,   6.0), (28.8, 57.5,   5.5), (24.0, 73.5,   4.0), (11.5, 84.5,  2.0)],
        [(21.5, 42.0,  15.0), (25.5, 55.5,  13.5), (20.5, 71.0,   9.5), (10.0, 80.5,  4.0)],
        [(16.0, 26.0, -24.0), (22.0, 38.0, -22.0), (18.0, 48.0, -14.0)],
        [(16.0, 26.0,  24.0), (22.0, 38.0,  22.0), (18.0, 48.0,  14.0)],
    ]
    for ri, arc in enumerate(rib_arcs):
        ab.chain("bone_ribs", arc, w0=3.1 if ri < 4 else 2.6, w1=1.6, mats=["bone_ivory", "chitin_dark", "bone_ivory"], overlap=0.65)

    # Bulbous glowing SPORE SACS & ruptured bio-tumors clustered on West flank & base!
    sac_defs = [
        (29.0, 14.5, -16.0, 6.2, 5.4, 5.8, "spore_sac"),
        (31.5, 19.2, -12.5, 4.4, 4.2, 4.4, "flesh_raw"),
        (30.5, 13.8,  15.0, 6.4, 5.6, 5.6, "spore_sac"),
        (26.5, 17.5,  20.0, 4.6, 4.0, 4.8, "nerve_violet"),
        (22.0, 30.0, -18.5, 5.2, 4.8, 4.6, "flesh_crimson"),
        (24.5, 34.0, -15.5, 3.6, 3.6, 3.6, "spore_sac"),
        (21.5, 31.0,  17.5, 5.4, 4.6, 4.8, "flesh_crimson"),
        (19.5, 48.0, -10.5, 4.6, 4.2, 4.4, "spore_sac"),
        (20.0, 50.0,  10.5, 4.8, 4.4, 4.2, "spore_sac"),
        (14.5, 72.0,  -6.5, 4.2, 3.8, 4.0, "nerve_violet"),
        (14.0, 70.5,   6.0, 4.0, 3.6, 3.8, "bio_crimson"),
        (34.0,  7.2,  -4.0, 5.6, 4.8, 5.2, "flesh_crimson"),
        (34.5,  9.5,   2.5, 3.8, 3.4, 3.8, "spore_sac"),
        (25.5, 62.0,   0.5, 4.8, 5.2, 4.4, "spore_sac"),
        (17.0, 22.0,   1.0, 5.4, 4.2, 5.8, "flesh_raw"),
        (11.5, 17.0, -19.5, 4.8, 3.6, 4.2, "spore_sac"),
        (11.0, 17.5,  19.0, 4.6, 3.8, 4.2, "spore_sac"),
        ( 7.5, 76.5,  -1.5, 4.4, 3.6, 4.0, "nerve_violet"),
        (19.0, 62.0, -13.0, 3.4, 3.2, 3.4, "bio_crimson"),
        (19.0, 61.0,  13.0, 3.6, 3.4, 3.4, "bio_crimson"),
    ]
    for si, (sx, sy, sz, wx, wy, wz, sm) in enumerate(sac_defs):
        ab.box("spore_sacs", sx, sy, sz, wx, wy, wz, sm,
               rot=((si * 17) % 24 - 12, (si * 29) % 45, (si * 13) % 20 - 10), pivot=(sx, sy, sz))

    # Ground fungal cluster nodules around West roots (+X)
    for gx, gz, gs in [(33.0, -25.0, 4.2), (35.5, 22.0, 4.4), (24.0, -31.5, 3.8), (23.0, 31.5, 3.6)]:
        ab.box("mycelium_growth", gx, 5.2, gz, gs, 2.8, gs, "mycelium_dark", rot=(0, 25, 0))
        ab.box("spore_sacs", gx, 7.2, gz, gs * 0.62, 2.2, gs * 0.62, "spore_sac", rot=(0, 45, 0))

    return ab


# ---------------------------------------------------------------------------
# 2. SEED-ZERO CASE (Armored Aegis-Nexus Hardcase, ~74 cubes, 256x256)
# ---------------------------------------------------------------------------
def build_seed_zero_case() -> tuple[AssetBuilder, dict, dict]:
    ab = AssetBuilder("seed_zero_case", 256, 256)
    ab.add_bone("body", None, (0.0, 5.5, 0.0))
    ab.add_bone("lid", "body", (0.0, 10.2, -1.9))
    ab.add_bone("core_t0", "body", (0.0, 5.8, -0.15))

    # --- Armored lower hardcase chassis (front faces -Z!) ---
    ab.box("body", 0.0, 5.6, 0.75, 12.2, 9.2, 3.0, "heavy_slate")
    ab.box("body", 0.0, 5.6, 1.85, 11.2, 8.2, 1.55, "white_ceramic")
    # Recessed dark vault cavity backing behind mini Core T0 crystal
    ab.box("body", 0.0, 5.8, -0.68, 8.4, 6.2, 0.42, "dark_steel")
    # Surrounding thick front perimeter cheeks framing recessed vault bay
    ab.box("body", -5.25, 5.8, -1.25, 2.1, 7.6, 1.65, "titanium")
    ab.box("body",  5.25, 5.8, -1.25, 2.1, 7.6, 1.65, "titanium")
    ab.box("body", 0.0, 9.55, -1.25, 11.8, 1.55, 1.75, "titanium")
    ab.box("body", 0.0, 1.85, -1.25, 11.8, 1.50, 1.75, "titanium")
    # 8 Heavy rubber/slate armored corner bumpers (proud on X/Y/Z!)
    for sx in (-1.0, 1.0):
        for sy in (1.15, 10.05):
            ab.box("body", sx * 5.95, sy, 0.35, 1.45, 1.55, 4.75, "rubber")
            ab.box("body", sx * 5.95, sy, 0.35, 1.05, 1.82, 2.65, "brass")
    # Reinforced side shock ribs + pressure equalization valves
    for sx in (-1.0, 1.0):
        ab.box("body", sx * 6.32, 5.6, 0.35, 0.58, 5.6, 2.8, "dark_steel")
        ab.box("body", sx * 6.62, 7.2, 0.35, 0.30, 0.72, 1.4, "hazard_yellow")
        ab.box("body", sx * 6.62, 4.0, 0.35, 0.30, 0.72, 1.4, "hazard_yellow")
        ab.box("body", sx * 6.66, 5.6, 0.35, 0.32, 0.95, 0.95, "copper_coil")
    # Top armored folding carry handle
    ab.box("body", -3.1, 10.95, 0.45, 1.05, 1.45, 1.35, "dark_steel")
    ab.box("body",  3.1, 10.95, 0.45, 1.05, 1.45, 1.35, "dark_steel")
    ab.box("body",  0.0, 11.82, 0.45, 7.55, 0.85, 1.15, "rubber")
    ab.box("body",  0.0, 12.28, 0.45, 3.6, 0.32, 0.72, "brass")
    # Bottom rubber skids & dock contact pins
    ab.box("body", -3.6, 0.38, 0.45, 2.2, 0.76, 3.4, "rubber")
    ab.box("body",  3.6, 0.38, 0.45, 2.2, 0.76, 3.4, "rubber")
    ab.box("body",  0.0, 0.48, 0.45, 2.8, 0.56, 1.6, "brass")
    # Rear armor louvers & dorsal heartbeat strip (brings seed_zero_case to 72 cubes!)
    ab.box("body", 0.0, 5.6, 2.82, 7.6, 5.8, 0.46, "dark_steel")
    ab.box("body", -2.8, 5.6, 3.16, 1.15, 6.6, 0.42, "heavy_slate")
    ab.box("body",  2.8, 5.6, 3.16, 1.15, 6.6, 0.42, "heavy_slate")
    for sy in (3.2, 8.0):
        ab.box("body", -2.8, sy, 3.38, 1.45, 0.72, 0.34, "brass")
        ab.box("body",  2.8, sy, 3.38, 1.45, 0.72, 0.34, "brass")
    ab.box("body", 0.0, 5.6, 3.14, 3.2, 1.45, 0.34, "plasma_cyan")  # glowing dorsal heartbeat strip!
    for sy in (4.1, 7.1):
        ab.box("body", 0.0, sy, 3.12, 3.6, 0.42, 0.28, "titanium")
    # Interior cradle foam pads + energy contact prongs inside vault
    ab.box("body", -3.1, 5.8, -0.55, 1.1, 4.4, 0.78, "rubber")
    ab.box("body",  3.1, 5.8, -0.55, 1.1, 4.4, 0.78, "rubber")
    ab.box("body",  0.0, 3.24, -0.55, 4.8, 0.72, 1.15, "copper_coil")
    ab.box("body",  0.0, 8.35, -0.55, 4.8, 0.85, 1.15, "copper_coil")
    # Side interior diagnostic LEDs inside vault
    ab.box("body", -3.92, 5.8, -0.82, 0.36, 1.85, 0.36, "data_teal")
    ab.box("body",  3.92, 5.8, -0.82, 0.36, 1.85, 0.36, "spark_amber")
    # Top rear serial plate + twin corner rivet bars
    ab.box("body", 0.0, 9.15, 2.75, 4.8, 0.72, 0.30, "hazard_yellow")
    ab.box("body", 0.0, 2.05, 2.75, 4.8, 0.72, 0.30, "hazard_yellow")
    ab.box("body", -4.45, 5.6, 2.72, 0.46, 3.8, 0.26, "brass")
    ab.box("body",  4.45, 5.6, 2.72, 0.46, 3.8, 0.26, "brass")
    # Front hinge barrel pins along top edge
    ab.box("body", -3.4, 10.2, -1.98, 1.6, 0.72, 0.72, "brass")
    ab.box("body",  3.4, 10.2, -1.98, 1.6, 0.72, 0.72, "brass")

    # --- Miniature levitating cyan Base Core T0 crystal inside vault (strictly clear of closed lid!) ---
    ab.box("core_t0", 0.0, 5.8, -0.58, 1.85, 2.85, 1.45, "crystal_core")
    ab.box("core_t0", 0.0, 5.8, -0.58, 1.45, 2.15, 1.15, "crystal_outer", rot=(0, 0, 45), pivot=(0.0, 5.8, -0.58))
    ab.box("core_t0", 0.0, 7.25, -0.58, 0.92, 1.05, 0.92, "crystal_core", rot=(45, 45, 0), pivot=(0.0, 7.25, -0.58))
    ab.box("core_t0", 0.0, 4.35, -0.58, 0.92, 1.05, 0.92, "crystal_core", rot=(45, 45, 0), pivot=(0.0, 4.35, -0.58))
    # Tilted brass mini containment ring (radius fits completely inside recessed cavity behind frosted glass!)
    ab.box("core_t0", 0.0, 5.8, -0.58, 2.65, 0.34, 2.65, "brass", rot=(24, 0, 18), pivot=(0.0, 5.8, -0.58))
    ab.box("core_t0", 0.0, 5.8, -0.58, 2.48, 0.26, 2.48, "titanium", rot=(-22, 45, -16), pivot=(0.0, 5.8, -0.58))

    # --- Hinged armored front lid (flips UP 0 -> 105° via rx=-105°!) ---
    ab.box("lid", 0.0, 9.65, -2.28, 10.6, 1.05, 0.62, "white_ceramic")
    ab.box("lid", 0.0, 1.95, -2.28, 10.6, 1.05, 0.62, "white_ceramic")
    ab.box("lid", -4.78, 5.8, -2.28, 1.32, 7.0, 0.88, "dark_steel")
    ab.box("lid",  4.78, 5.8, -2.28, 1.32, 7.0, 0.88, "dark_steel")
    # Diagonal armored viewport cross-bars + frosted ice pane (staggered heights/depths!)
    ab.box("lid", 0.0, 5.8, -2.18, 8.2, 6.65, 0.28, "frosted_glass")
    ab.box("lid", 0.0, 5.8, -2.46, 8.1, 0.56, 0.58, "heavy_slate")
    ab.box("lid", 0.0, 5.8, -2.40, 0.56, 6.4, 0.32, "heavy_slate")
    # Upper Aegis cyan status strip + twin brass locking clasps!
    ab.box("lid", 0.0, 9.65, -2.72, 4.6, 0.48, 0.28, "plasma_cyan")
    ab.box("lid", -3.2, 1.85, -2.74, 1.35, 1.05, 0.44, "brass")
    ab.box("lid",  3.2, 1.85, -2.74, 1.35, 1.05, 0.44, "brass")
    ab.box("lid", -3.2, 1.45, -2.98, 0.78, 0.46, 0.24, "hazard_yellow")
    ab.box("lid",  3.2, 1.45, -2.98, 0.78, 0.46, 0.24, "hazard_yellow")
    # Lid corner titanium trim pips
    ab.box("lid", -4.78, 8.2, -2.74, 0.62, 0.62, 0.24, "spark_amber")
    ab.box("lid",  4.78, 8.2, -2.74, 0.62, 0.62, 0.24, "plasma_cyan")

    anims = {
        "animation.seed_zero_case.idle": {
            "loop": True,
            "animation_length": 3.0,
            "bones": {
                "core_t0": {
                    "rotation": {"0.0": [0, 0, 0], "1.5": [0, 180, 0], "3.0": [0, 360, 0]},
                    "position": {"0.0": [0, 0.0, 0], "1.5": [0, 0.22, 0], "3.0": [0, 0.0, 0]},
                },
            },
        },
        "animation.seed_zero_case.inspect": {
            "loop": True,
            "animation_length": 2.4,
            "bones": {
                "lid": {"rotation": {"0.0": [0, 0, 0], "0.6": [-22, 0, 0], "1.8": [-18, 0, 0], "2.4": [0, 0, 0]}},
                "core_t0": {
                    "rotation": {"0.0": [0, 0, 0], "1.2": [0, 180, 0], "2.4": [0, 360, 0]},
                    "scale": {"0.0": [1, 1, 1], "1.2": [1.14, 1.14, 1.14], "2.4": [1, 1, 1]},
                },
            },
        },
        "animation.seed_zero_case.deploy_open": {
            "loop": "hold_on_last_frame",
            "animation_length": 1.8,
            "bones": {
                "lid": {"rotation": {"0.0": [0, 0, 0], "0.5": [-110, 0, 0], "0.7": [-105, 0, 0], "1.8": [-105, 0, 0]}},
                "core_t0": {
                    "position": {"0.0": [0, 0, 0], "0.45": [0, 0.5, -0.8], "1.1": [0, 2.8, -3.4], "1.8": [0, 2.6, -3.2]},
                    "rotation": {"0.0": [0, 0, 0], "0.9": [0, 360, 0], "1.8": [0, 720, 0]},
                    "scale": {"0.0": [1, 1, 1], "1.0": [1.38, 1.38, 1.38], "1.8": [1.35, 1.35, 1.35]},
                },
            },
        },
    }
    showcase_open = {
        "lid": ((-105, 0, 0), (0, 0, 0)),
        "core_t0": ((0, 38, 0), (0, 1.8, -2.6)),
    }
    return ab, anims, showcase_open


def write_seed_zero_item_model():
    doc = {
        "parent": "minecraft:builtin/entity",
        "display": {
            "gui": {"rotation": [24, 218, 0], "translation": [0, 0.4, 0], "scale": [0.76, 0.76, 0.76]},
            "ground": {"rotation": [0, 0, 0], "translation": [0, 2.5, 0], "scale": [0.46, 0.46, 0.46]},
            "fixed": {"rotation": [0, 180, 0], "translation": [0, 0.4, 0], "scale": [0.78, 0.78, 0.78]},
            "thirdperson_righthand": {"rotation": [0, 180, 0], "translation": [0, 2.0, 0.5], "scale": [0.58, 0.58, 0.58]},
            "thirdperson_lefthand": {"rotation": [0, 180, 0], "translation": [0, 2.0, 0.5], "scale": [0.58, 0.58, 0.58]},
            "firstperson_righthand": {"rotation": [6, 162, 0], "translation": [0.5, 1.8, 0.2], "scale": [0.62, 0.62, 0.62]},
            "firstperson_lefthand": {"rotation": [6, 198, 0], "translation": [-0.5, 1.8, 0.2], "scale": [0.62, 0.62, 0.62]},
        },
    }
    out_p = os.path.join(ASSETS, "models", "item", "seed_zero_case.json")
    os.makedirs(os.path.dirname(out_p), exist_ok=True)
    with open(out_p, "w", encoding="utf-8") as f:
        json.dump(doc, f, indent=2)
    print(f"[MODEL] {out_p}")


# ---------------------------------------------------------------------------
# 3D Player Dummy Rig with real cryo_suit_{slim,classic}.png UV mapping!
# ---------------------------------------------------------------------------
def build_player_dummy(skin_png: str, slim: bool, name: str, offset_bl=(0, 0, 0)):
    aw = 3.0 if slim else 4.0
    ox, oy, oz = offset_bl

    def uv_box(x, y, w, h, d):
        return {
            "top":    (x + d, y, w, d),
            "bottom": (x + d + w, y, w, d),
            "right":  (x, y + d, d, h),
            "front":  (x + d, y + d, w, h),
            "left":   (x + d + w, y + d, d, h),
            "back":   (x + d + w + d, y + d, w, h),
        }

    # Build a crisp Minecraft player mesh: base skin color underneath + cryo_suit overlay on body/arms/legs!
    base_parts = [
        # (center_bl, size_bl, is_head_or_hand)
        ((0, 0, 28), (8, 8, 8), True),     # head (real skin dummy tone!)
        ((0, 0, 18), (8, 4, 12), False),   # torso
        ((-(4 + aw * 0.5), 0, 18), (aw, 4, 12), False),  # right arm
        (( (4 + aw * 0.5), 0, 18), (aw, 4, 12), False),  # left arm
        ((-2, 0, 6), (4, 4, 12), False),   # right leg
        (( 2, 0, 6), (4, 4, 12), False),   # left leg
    ]
    # Dark graphite-peach mannequin skin under transparent regions
    skin_m = bpy.data.materials.new(f"mannequin_{name}")
    skin_m.use_nodes = True
    sbsdf = skin_m.node_tree.nodes.get("Principled BSDF")
    sbsdf.inputs["Base Color"].default_value = (0.62, 0.48, 0.40, 1.0)
    sbsdf.inputs["Roughness"].default_value = 0.65

    for i, ((cx, cy, cz), (sx, sy, sz), _) in enumerate(base_parts):
        bpy.ops.mesh.primitive_cube_add(size=1.0, location=(cx + ox, cy + oy, cz + oz))
        o = bpy.context.active_object
        o.name = f"{name}_base_{i}"
        o.scale = (sx, sy, sz)
        o.data.materials.append(skin_m)

    # Now overlay cryo_suit PNG on body/arms/legs (+0.08 expand for crisp preview!)
    suit_m = bpy.data.materials.new(f"suit_{name}")
    suit_m.use_nodes = True
    nt = suit_m.node_tree
    bsdf = nt.nodes.get("Principled BSDF")
    tex = nt.nodes.new("ShaderNodeTexImage")
    tex.image = bpy.data.images.load(skin_png)
    tex.interpolation = 'Closest'
    nt.links.new(tex.outputs["Color"], bsdf.inputs["Base Color"])
    nt.links.new(tex.outputs["Alpha"], bsdf.inputs["Alpha"])
    bsdf.inputs["Roughness"].default_value = 0.48

    parts_uv = [
        ((0, 0, 18), (8, 4, 12), uv_box(16, 16, 8, 12, 4)),
        ((-(4 + aw * 0.5), 0, 18), (aw, 4, 12), uv_box(40, 16, int(aw), 12, 4)),
        (( (4 + aw * 0.5), 0, 18), (aw, 4, 12), uv_box(32, 48, int(aw), 12, 4)),
        ((-2, 0, 6), (4, 4, 12), uv_box(0, 16, 4, 12, 4)),
        (( 2, 0, 6), (4, 4, 12), uv_box(16, 48, 4, 12, 4)),
    ]
    verts, faces, fuvs = [], [], []
    # In Blender: front faces +Y, back faces -Y, right = -X, left = +X
    face_map = [
        ("front", [3, 2, 6, 7]),  # wait: verify using corners!
    ]
    for (cx, cy, cz), (sx, sy, sz), uvb in parts_uv:
        ex = 0.12
        x0, x1 = cx - sx * 0.5 - ex + ox, cx + sx * 0.5 + ex + ox
        y0, y1 = cy - sy * 0.5 - ex + oy, cy + sy * 0.5 + ex + oy
        z0, z1 = cz - sz * 0.5 - ex + oz, cz + sz * 0.5 + ex + oz
        bv = len(verts)
        # 0=(x0,y0,z0) 1=(x1,y0,z0) 2=(x1,y0,z1) 3=(x0,y0,z1) [back -Y]
        # 4=(x0,y1,z0) 5=(x1,y1,z0) 6=(x1,y1,z1) 7=(x0,y1,z1) [front +Y]
        verts += [(x0, y0, z0), (x1, y0, z0), (x1, y0, z1), (x0, y0, z1),
                  (x0, y1, z0), (x1, y1, z0), (x1, y1, z1), (x0, y1, z1)]
        qdefs = [
            ("front",  [4, 7, 6, 5]),  # +Y
            ("back",   [1, 2, 3, 0]),  # -Y
            ("right",  [0, 3, 7, 4]),  # -X
            ("left",   [5, 6, 2, 1]),  # +X
            ("top",    [7, 3, 2, 6]),  # +Z
            ("bottom", [0, 4, 5, 1]),  # -Z
        ]
        for fn, idxs in qdefs:
            ux, uy, uw, uh = uvb[fn]
            faces.append([bv + k for k in idxs])
            u0, u1 = ux / 64.0, (ux + uw) / 64.0
            v0, v1 = 1.0 - (uy + uh) / 64.0, 1.0 - uy / 64.0
            fuvs.append([(u0, v0), (u0, v1), (u1, v1), (u1, v0)])
    mesh = bpy.data.meshes.new(f"{name}_suit_mesh")
    mesh.from_pydata(verts, [], faces)
    mesh.update()
    mesh.materials.append(suit_m)
    uvl = mesh.uv_layers.new(name="UVMap")
    for pi, poly in enumerate(mesh.polygons):
        for k, li in enumerate(poly.loop_indices):
            uvl.data[li].uv = fuvs[pi][k]
    obj = bpy.data.objects.new(f"{name}_suit", mesh)
    bpy.context.collection.objects.link(obj)


def main():
    # 1. ---- BASE CORE T5 BREACHED ----
    clear_scene()
    t5 = build_base_core_t5_breached()
    r_t5 = audit_asset(t5, plane_tol=0.04, check_uv=False)
    print(f"[T5 CHECK] cubes={r_t5['cubes']} (budget 320..420) coplanar={r_t5['same_normal_coplanar']} neg={r_t5['neg_sz']}")
    assert 320 <= r_t5["cubes"] <= 420, f"T5 breached cube count {r_t5['cubes']} outside 320..420!"
    assert r_t5["neg_sz"] == 0 and r_t5["same_normal_coplanar"] == 0, f"T5 coplanar/neg failure: {r_t5}"
    t5_fill = pack_uvs(t5, pad=1)
    r_t5_uv = audit_asset(t5, plane_tol=0.04, check_uv=True)
    assert r_t5_uv["bad_uv"] == 0, f"T5 bad_uv={r_t5_uv['bad_uv']}"

    configure_cycles(samples=24)
    t5_tex = os.path.join(ASSETS, "textures", "block", "base_core_t5_breached.png")
    t5_glow = os.path.join(ASSETS, "textures", "block", "base_core_t5_breached_glowmask.png")
    t5_geo = os.path.join(ASSETS, "geo", "block", "base_core_t5_breached.geo.json")
    mats = make_materials()
    obj_t5 = build_blender_mesh(t5, mats)
    bake_textures(obj_t5, mats, t5_tex, t5_glow, 512, 512)
    export_geo(t5, t5_geo, visible_bounds=(6.8, 8.4, (0.0, 3.8, 0.0)))

    # 2. ---- SEED-ZERO CASE ----
    clear_scene()
    sc, sc_anims, sc_open = build_seed_zero_case()
    r_sc = audit_asset(sc, plane_tol=0.04, check_uv=False)
    print(f"[SC CHECK] cubes={r_sc['cubes']} (budget 65..85) coplanar={r_sc['same_normal_coplanar']} neg={r_sc['neg_sz']}")
    assert 65 <= r_sc["cubes"] <= 85, f"seed_zero_case cube count {r_sc['cubes']} outside 65..85!"
    assert r_sc["neg_sz"] == 0 and r_sc["same_normal_coplanar"] == 0, f"SC coplanar/neg failure: {r_sc}"
    sc_fill = pack_uvs(sc, pad=1)
    r_sc_uv = audit_asset(sc, plane_tol=0.04, check_uv=True)
    assert r_sc_uv["bad_uv"] == 0, f"SC bad_uv={r_sc_uv['bad_uv']}"

    configure_cycles(samples=24)
    sc_tex = os.path.join(ASSETS, "textures", "item", "seed_zero_case_3d.png")
    sc_glow = os.path.join(ASSETS, "textures", "item", "seed_zero_case_3d_glowmask.png")
    sc_geo = os.path.join(ASSETS, "geo", "item", "seed_zero_case.geo.json")
    sc_anim = os.path.join(ASSETS, "animations", "item", "seed_zero_case.animation.json")
    mats_s = make_materials()
    obj_sc = build_blender_mesh(sc, mats_s)
    bake_textures(obj_sc, mats_s, sc_tex, sc_glow, 256, 256)
    export_geo(sc, sc_geo, visible_bounds=(1.4, 1.4, (0.0, 0.5, 0.0)))
    export_anim(sc_anims, sc_anim)
    write_seed_zero_item_model()

    # 3. ---- RENDER 3x2 CYCLES CONTACT SHEET ----
    tw, th = 640, 540
    tiles = []
    slim_png = os.path.join(ASSETS, "textures", "entity", "cryo_suit_slim.png")
    classic_png = os.path.join(ASSETS, "textures", "entity", "cryo_suit_classic.png")

    def setup_stage(scale: float, floor_z=-0.02):
        clear_scene()
        configure_cycles(samples=36)
        bpy.context.scene.view_settings.view_transform = 'AgX'
        bpy.context.scene.view_settings.look = 'AgX - Medium High Contrast'
        add_studio_lighting(scale=scale, bg_color=(0.022, 0.032, 0.048, 1.0))
        bpy.ops.mesh.primitive_plane_add(size=400 * scale, location=(0, 0, floor_z))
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

    # Tile 0: Breached T5 Front 3/4 (showing BOTH destroyed East [-X] AND infected West [+X]!)
    co, cd = setup_stage(3.4)
    o = build_blender_mesh(t5, make_materials())
    apply_baked_preview_material(o, t5_tex, t5_glow, "t5_front")
    # Back-side lid glass clear: also push back cavity wall slightly? Cavity front is -0.89, glass back is -2.04 -> gap=1.15px!
    # Check core_t0 max -Z extent: -0.58 - 1.325 = -1.905 (0.14px clear behind frosted_glass at -2.04!)
    p = os.path.join(SCRIPT_DIR, "t0_t5_front.png")
    render_tile(co, cd, (-22.0, 166.0, 92.0), (0.0, 0.0, 48.0), 34.0, p, tw, th)
    tiles.append(p)

    # Tile 1: Breached T5 Rear 3/4 (flipped angle showing deep mycelium/ribs vs scorched blast)
    co, cd = setup_stage(3.4)
    o = build_blender_mesh(t5, make_materials())
    apply_baked_preview_material(o, t5_tex, t5_glow, "t5_rear")
    p = os.path.join(SCRIPT_DIR, "t1_t5_rear.png")
    render_tile(co, cd, (62.0, -142.0, 92.0), (0.0, 0.0, 48.0), 34.0, p, tw, th)
    tiles.append(p)

    # Tile 2: Breached T5 Top-Down Ortho (clear 5x5 port alignment + half/half split!)
    co, cd = setup_stage(3.4)
    o = build_blender_mesh(t5, make_materials())
    apply_baked_preview_material(o, t5_tex, t5_glow, "t5_top")
    p = os.path.join(SCRIPT_DIR, "t2_t5_top.png")
    render_tile(co, cd, (0.0, 0.01, 165.0), (0.0, 0.0, 0.0), 35.0, p, tw, th, ortho_scale=106.0)
    tiles.append(p)

    # Tile 3: Seed-Zero Case CLOSED
    co, cd = setup_stage(0.75)
    o = build_blender_mesh(sc, make_materials())
    apply_baked_preview_material(o, sc_tex, sc_glow, "sc_closed")
    p = os.path.join(SCRIPT_DIR, "t3_sc_closed.png")
    render_tile(co, cd, (-16.0, 22.0, 12.5), (0.0, 0.0, 5.8), 44.0, p, tw, th)
    tiles.append(p)

    # Tile 4: Seed-Zero Case OPEN (lid 105° UP + levitating cyan core_t0!)
    co, cd = setup_stage(0.75)
    o = build_blender_mesh(sc, make_materials(), pose_overrides=sc_open)
    apply_baked_preview_material(o, sc_tex, sc_glow, "sc_open")
    p = os.path.join(SCRIPT_DIR, "t4_sc_open.png")
    render_tile(co, cd, (-17.5, 25.5, 16.0), (0.0, -1.0, 7.6), 42.0, p, tw, th)
    tiles.append(p)

    # Tile 5: Cryo-Suits (Slim + Classic side by side) + Seed-Zero Case mounted on Slim BACK!
    co, cd = setup_stage(1.5)
    build_player_dummy(slim_png, True, "slim_front", offset_bl=(-16.5, 0, 0))
    build_player_dummy(classic_png, False, "classic_front", offset_bl=(0.0, 0, 0))
    # Back view dummy rotated 180 deg around Z so its spine faces camera (+Y), with Seed-Zero Case strapped ON!
    build_player_dummy(slim_png, True, "slim_back", offset_bl=(17.0, 0, 0))
    for ob in list(bpy.data.objects):
        if ob.name == "slim_back_suit":
            for v in ob.data.vertices:
                v.co.y = -v.co.y
            ob.data.update()
    os_case = build_blender_mesh(sc, make_materials(), obj_name="case_on_back",
                                 pose_overrides={"body": ((0, 0, 0), (0, 12.6, -4.9))})
    os_case.location = (17.0, 0.0, 0.0)
    apply_baked_preview_material(os_case, sc_tex, sc_glow, "sc_back")
    p = os.path.join(SCRIPT_DIR, "t5_cryo_suits.png")
    render_tile(co, cd, (-2.0, 62.0, 22.0), (0.0, 0.0, 15.5), 40.0, p, tw, th)
    tiles.append(p)

    # Save combined .blend for inspection
    co, cd = setup_stage(3.0)
    ot5 = build_blender_mesh(t5, make_materials(), obj_name="base_core_t5_breached", offset_bl=(-32, 0, 0))
    apply_baked_preview_material(ot5, t5_tex, t5_glow, "t5")
    osc = build_blender_mesh(sc, make_materials(), obj_name="seed_zero_case_open", pose_overrides=sc_open, offset_bl=(32, 0, 0))
    apply_baked_preview_material(osc, sc_tex, sc_glow, "sc")
    blend_p = os.path.join(SCRIPT_DIR, "v16_hero.blend")
    bpy.ops.wm.save_as_mainfile(filepath=blend_p)
    print(f"[BLEND] Saved {blend_p}")

    stitch_grid(tiles, cols=3, rows=2, tw=tw, th=th, out_path=OUT_SHEET)
    print("\n=== V16.1 HERO SUMMARY ===")
    print(f"  base_core_t5_breached  cubes={r_t5['cubes']:3d} bones={len(t5.bone_meta):2d} uv={t5_fill:.1f}% cop={r_t5['same_normal_coplanar']} bad_uv={r_t5_uv['bad_uv']} neg={r_t5['neg_sz']}")
    print(f"  seed_zero_case         cubes={r_sc['cubes']:3d} bones={len(sc.bone_meta):2d} uv={sc_fill:.1f}% cop={r_sc['same_normal_coplanar']} bad_uv={r_sc_uv['bad_uv']} neg={r_sc['neg_sz']}")


if __name__ == "__main__":
    main()
