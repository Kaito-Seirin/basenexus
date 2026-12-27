"""
Overhauls Infected Core T0-T5 with genuine 6-stage organic evolution:
  T0 (1x1, ~180 cubes, 256): Cracked titanium frame + early creeping mycelium veins
  T1 (3x3, ~240 cubes, 256): Asymmetric fleshy growths wrapping crystal, warped corroded pillar
  T2 (3x3, ~300 cubes, 512): Breathing spore sacs, twisted tendon roots, murky crimson heart
  T3 (3x3, ~375 cubes, 512): Chitin/bone ribcage replacing steel, hanging membranes, pulsing veins
  T4 (5x5, ~445 cubes, 512): Ruptured flesh cocoon + twisted metal shards, swollen tumors, bio-resonator
  T5 (5x5, ~520 cubes, 512): Protomind Leviathan — multi-chamber brain-heart, bone arches, 5x5 roots, nerve bundles

Run via:
  "C:\\Program Files\\Blender Foundation\\Blender 5.3\\blender.exe" --background --python scratch/v6_infected/build_infected.py
"""
import os
import sys
import json
import math
import random
from mathutils import Vector

SCRIPT_DIR = os.path.dirname(os.path.abspath(__file__))
if SCRIPT_DIR not in sys.path:
    sys.path.insert(0, SCRIPT_DIR)

from gecko_bake import ModelBuilder, bake_and_export, render_geo_panel, compose_contact_sheet

ROOT = os.path.abspath(os.path.join(SCRIPT_DIR, '..', '..'))
GEO_DIR = os.path.join(ROOT, 'src', 'main', 'resources', 'assets', 'basenexus', 'geo', 'block')
TEX_DIR = os.path.join(ROOT, 'src', 'main', 'resources', 'assets', 'basenexus', 'textures', 'block')
ANIM_DIR = os.path.join(ROOT, 'src', 'main', 'resources', 'assets', 'basenexus', 'animations', 'block')
CONV_ID = 'b1c53108-b108-4123-8d08-9f44aaa6f0f7'
BRAIN_DIR = os.path.join(r'C:\Users\drago\.gemini\antigravity\brain', CONV_ID)
PANEL_DIR = os.path.join(SCRIPT_DIR, 'panels')


# ---------------------------------------------------------------------------
# Reusable organic primitives (strictly rectangular GeckoLib cubes)
# ---------------------------------------------------------------------------

def add_crystal_octa(mb, bone, center, rx, ry, rz, core_mat, outer_mat, tilt=(0, 0, 0)):
    """Layered organic crystalline heart made of angled intersecting faceted prisms."""
    cx, cy, cz = center
    mb.add_cube(bone, (cx, cy, cz), (rx * 1.15, ry * 1.35, rz * 1.15), core_mat, rot=(tilt[0], tilt[1] + 45, tilt[2]))
    mb.add_cube(bone, (cx, cy, cz), (rx * 0.92, ry * 1.95, rz * 0.92), core_mat, rot=tilt)
    mb.add_cube(bone, (cx, cy + ry * 0.72, cz), (rx * 0.56, ry * 0.95, rz * 0.56), outer_mat, rot=(tilt[0] + 12, tilt[1] + 45, tilt[2] - 8))
    mb.add_cube(bone, (cx, cy - ry * 0.72, cz), (rx * 0.56, ry * 0.95, rz * 0.56), outer_mat, rot=(tilt[0] - 10, tilt[1] + 45, tilt[2] + 10))
    for i in range(4):
        a = i * math.pi * 0.5 + math.pi * 0.25
        ox = math.cos(a) * rx * 0.62
        oz = math.sin(a) * rz * 0.62
        mb.add_cube(bone, (cx + ox, cy, cz + oz), (rx * 0.48, ry * 1.18, rz * 0.48), outer_mat,
                    rot=(math.sin(a) * 18, math.degrees(a), -math.cos(a) * 18))


def add_spore_sac(mb, bone, center, radius, mat_outer='spore_sac_amber', mat_cap='flesh_deep', stem_to=None, tilt=(0, 0, 0)):
    """Multi-cube bulbous glowing spore sac with dark fleshy calyx cap."""
    cx, cy, cz = center
    mb.add_cube(bone, (cx, cy, cz), (radius * 1.75, radius * 1.65, radius * 1.75), mat_outer, rot=tilt)
    mb.add_cube(bone, (cx, cy + radius * 0.15, cz), (radius * 1.45, radius * 2.05, radius * 1.45), mat_outer, rot=(tilt[0] + 18, tilt[1] + 45, tilt[2]))
    mb.add_cube(bone, (cx, cy - radius * 0.78, cz), (radius * 1.32, radius * 0.65, radius * 1.32), mat_cap, rot=(tilt[0], tilt[1] + 22, tilt[2]))
    mb.add_cube(bone, (cx, cy + radius * 0.96, cz), (radius * 0.95, radius * 0.45, radius * 0.95), 'spore_sac_crimson', rot=(tilt[0], tilt[1] + 15, tilt[2]))
    if stem_to is not None:
        mb.add_segment(bone, (cx, cy - radius * 0.85, cz), stem_to, radius * 0.62, d=radius * 0.62, mat='tendon_rope')


def add_cardinal_ports(mb, radius_px, y_px=8.0, size_scale=1.0, corrupted=True):
    """Add 4 cardinal port sockets centered flush on footprint faces."""
    mb.add_bone('ports', parent='root', pivot=(0, 0, 0))
    mat_frame = 'port_brass_ruin' if corrupted else 'outpost_brass'
    mat_dark = 'dark_steel_ruin' if corrupted else 'outpost_steel_dark'
    mat_glow = 'port_glow_red' if corrupted else 'outpost_cyan_glow'
    w = 5.2 * size_scale
    h = 5.2 * size_scale
    d = 2.4 * size_scale
    for name, dx, dz in (('n', 0, -1), ('s', 0, 1), ('e', 1, 0), ('w', -1, 0)):
        cx = dx * (radius_px - d * 0.45)
        cz = dz * (radius_px - d * 0.45)
        if dx == 0:
            mb.add_cube('ports', (cx, y_px, cz), (w, h, d), mat_frame)
            mb.add_cube('ports', (cx, y_px, cz + dz * d * 0.35), (w * 0.62, h * 0.62, d * 0.55), mat_dark)
            mb.add_cube('ports', (cx, y_px, cz + dz * d * 0.55), (w * 0.34, h * 0.34, d * 0.25), mat_glow)
        else:
            mb.add_cube('ports', (cx, y_px, cz), (d, h, w), mat_frame)
            mb.add_cube('ports', (cx + dx * d * 0.35, y_px, cz), (d * 0.55, h * 0.62, w * 0.62), mat_dark)
            mb.add_cube('ports', (cx + dx * d * 0.55, y_px, cz), (d * 0.25, h * 0.34, w * 0.34), mat_glow)


# ---------------------------------------------------------------------------
# T0: 1x1 (~180 cubes) — Cracked Titanium Frame + Early Dark Mycelium Veins
# ---------------------------------------------------------------------------

def build_t0():
    mb = ModelBuilder('geometry.basenexus.infected_core_t0', tex_w=256, tex_h=256, vbounds=(2.2, 2.8, 1.1))
    mb.add_bone('root', pivot=(0, 0, 0))
    mb.add_bone('pedestal', parent='root', pivot=(0, 0, 0))
    mb.add_bone('frame', parent='root', pivot=(0, 0, 0))
    mb.add_bone('spore_growth', parent='root', pivot=(0, 0, 0))
    mb.add_bone('crystal', parent='root', pivot=(0, 15.5, 0))
    mb.add_bone('crystal_shards', parent='root', pivot=(0, 15.5, 0))
    mb.add_bone('ring_inner', parent='root', pivot=(0, 15.5, 0))

    # Stepped damaged octagonal steel plinth (1x1: -8..+8 px)
    mb.add_cube('pedestal', (0, 1.0, 0), (14.8, 2.0, 14.8), 'dark_steel_ruin')
    mb.add_cube('pedestal', (0, 1.0, 0), (12.8, 2.1, 12.8), 'titanium_cracked', rot=(0, 45, 0))
    mb.add_cube('pedestal', (0, 2.6, 0), (11.6, 1.4, 11.6), 'titanium_corroded')
        # Corner anchor bumpers (4, offset y=-0.06..+0.06 to eliminate coplanar z-fighting)
    for sx in (-1, 1):
        for sz in (-1, 1):
            mb.add_cube('pedestal', (sx * 6.4, 2.1, sz * 6.4), (2.8, 2.2, 2.8), 'titanium_cracked', rot=(sx * 2.5, 0, -sz * 2.5))
            mb.add_cube('pedestal', (sx * 6.8, 0.88, sz * 6.8), (2.4, 1.56, 2.4), 'dark_steel_ruin')
    # Cracked top grating slats with glowing seam gap
    for i in range(-2, 3):
        mb.add_cube('pedestal', (i * 2.3, 3.55, 0), (1.7, 0.55, 9.6), 'dark_steel_ruin', rot=(0, 0, (1.5 if i == 1 else 0)))
    mb.add_cube('pedestal', (0, 3.25, 0), (8.2, 0.35, 8.2), 'mycelium_vein')

    # 4 damaged corner frame columns + bent braces + recessed seam cracks
    rng = random.Random(100)
    for ci, (sx, sz) in enumerate(((-1, -1), (1, -1), (1, 1), (-1, 1))):
        tilt_x = sx * (3.5 if ci == 1 else 1.5)
        tilt_z = -sz * (4.0 if ci == 2 else 1.5)
        mb.add_segment('frame', (sx * 5.8, 3.0, sz * 5.8), (sx * 5.4, 13.5, sz * 5.4), 2.1, 2.1, 'titanium_cracked')
        mb.add_segment('frame', (sx * 5.4, 13.0, sz * 5.4), (sx * (4.4 + (0.6 if ci == 1 else 0)), 22.8, sz * (4.4 + (0.5 if ci == 2 else 0))), 1.7, 1.7, 'titanium_corroded')
        # Outer armor plates cracking outward
        mb.add_cube('frame', (sx * 6.45, 9.0, sz * 6.45), (1.2, 5.2, 2.6), 'titanium_cracked', rot=(tilt_x * 2, 45 * sx * sz, tilt_z * 2))
        mb.add_cube('frame', (sx * 6.1, 17.5, sz * 6.1), (1.1, 4.6, 2.2), 'titanium_corroded', rot=(tilt_x * 3, 45 * sx * sz, tilt_z * 3))
        # Clamp brackets gripping inward
        mb.add_segment('frame', (sx * 5.2, 7.6, sz * 5.2), (sx * 2.9, 10.6, sz * 2.9), 0.95, 1.1, 'dark_steel_ruin')
        mb.add_segment('frame', (sx * 4.7, 21.8, sz * 4.7), (sx * 2.6, 20.0, sz * 2.6), 0.95, 1.0, 'copper_oxidized')
        # Foot flange + rivets
        mb.add_cube('frame', (sx * 6.0, 4.2, sz * 6.0), (2.9, 1.0, 2.9), 'port_brass_ruin')

    # Cracked upper collar ring (4 fractured sides, slightly skewed)
    collar_pts = [(-4.6, 22.8, -4.6), (4.6, 22.2, -4.6), (4.5, 23.1, 4.6), (-4.7, 22.5, 4.5)]
    for i in range(4):
        p0 = collar_pts[i]
        p1 = collar_pts[(i + 1) % 4]
        mid = tuple((p0[k] + p1[k]) * 0.5 for k in range(3))
        mb.add_segment('frame', p0, mid, 1.45, 1.6, 'titanium_cracked')
        mb.add_segment('frame', mid, p1, 1.35, 1.5, 'titanium_corroded')
    # Side vent louver strips + fractured top corner cap spikes
    for sx in (-1, 1):
        for y in (10.5, 13.0, 18.5):
            mb.add_cube('frame', (sx * 6.0, y, 0), (0.9, 0.7, 5.2), 'dark_steel_ruin', rot=(0, 0, sx * 14))
    for i in range(4):
        a = i * math.pi * 0.5 + math.pi * 0.25
        px, pz = math.cos(a) * 6.3, math.sin(a) * 6.3
        mb.add_cube('frame', (px, 24.4, pz), (1.3, 2.6, 1.3), 'titanium_cracked', rot=(math.sin(a) * 18, 45, -math.cos(a) * 18))

    # 4 cardinal micro-ports (12 cubes)
    add_cardinal_ports(mb, radius_px=8.0, y_px=5.5, size_scale=0.68, corrupted=True)

    # Central fractured crystal + orbiting shards + inner ring
    add_crystal_octa(mb, 'crystal', (0, 15.5, 0), 2.5, 3.8, 2.5, 'crystal_infected_glow', 'crystal_infected', tilt=(6, 0, -5))
    for i in range(6):
        a = i * math.pi / 3.0
        r = 4.0 + (i % 2) * 0.5
        mb.add_cube('crystal_shards', (math.cos(a) * r, 15.0 + math.sin(i * 1.7) * 2.2, math.sin(a) * r),
                    (0.75, 2.1, 0.75), 'crystal_infected_glow' if i % 2 == 0 else 'mycelium_vein',
                    rot=(rng.uniform(-28, 28), math.degrees(a), rng.uniform(-28, 28)))
    mb.add_ring('ring_inner', (0, 15.5, 0), radius=4.3, thickness=0.65, height=0.85, segs=12,
                mat_fn=lambda i, t: 'copper_oxidized' if i % 3 else 'mycelium_vein', tilt=(22, 0, -14))

    # Early dark mycelium veins creeping out of cracks & corners
    vein_paths = [
        [(0, 3.3, 0), (2.2, 3.6, 2.5), (4.6, 3.9, 4.9), (6.5, 2.4, 6.9), (7.6, 0.7, 7.6)],
        [(0, 3.3, 0), (-2.8, 3.7, 1.8), (-5.2, 4.0, 4.2), (-6.8, 2.2, 6.2), (-7.7, 0.6, 7.0)],
        [(1.5, 3.3, -1.8), (4.2, 3.8, -4.0), (6.2, 5.8, -5.8), (5.8, 9.6, -5.9), (5.4, 13.8, -5.6), (4.2, 17.5, -4.6)],
        [(-2.0, 3.3, -1.4), (-4.6, 3.6, -3.5), (-6.2, 6.2, -5.2), (-5.6, 11.2, -4.9), (-4.8, 15.4, -3.8)],
        [(5.5, 13.2, 5.4), (5.2, 16.5, 4.9), (3.8, 20.4, 4.2), (1.8, 23.0, 2.6)],
        [(-5.3, 18.0, 5.0), (-4.5, 21.5, 4.5), (-2.4, 23.4, 3.0), (-0.8, 24.4, 1.4)],
        [(4.2, 17.5, -4.6), (3.2, 21.2, -3.2), (1.5, 23.6, -1.4)],
        [(-0.8, 3.3, 5.6), (0.6, 6.2, 6.3), (1.8, 9.8, 6.1), (0.8, 12.6, 5.5)],
        [(5.8, 6.8, -1.2), (6.4, 10.2, 0.6), (6.2, 14.0, 1.8)],
        [(-6.0, 5.5, 0.4), (-6.4, 8.8, -1.6), (-5.9, 12.4, -2.6)],
    ]
    for pi, path in enumerate(vein_paths):
        mb.add_chain('spore_growth', path, 0.95, 0.42,
                     mat_fn=lambda i, t, pi=pi: 'mycelium_vein' if (i + pi) % 2 == 0 else 'mycelium_dark', overlap=0.35)
    # Chunky cracked titanium containment armor panels + rivets so T0 reads SOLID (not wireframe!)
    for dx, dz, rot_y in ((0, -1, 0), (0, 1, 0), (1, 0, 90), (-1, 0, 90)):
        mb.add_cube('frame', (dx * 5.6, 12.8, dz * 5.6), (8.2, 4.2, 1.1) if dx == 0 else (1.1, 4.2, 8.2),
                    'titanium_cracked', rot=(dz * 4, rot_y * 0, -dx * 5))
        mb.add_cube('frame', (dx * 5.4, 18.8, dz * 5.4), (7.0, 2.8, 1.0) if dx == 0 else (1.0, 2.8, 7.0),
                    'titanium_corroded', rot=(-dz * 5, 0, dx * 4))
        # Diagonal cracked armor gussets + seam bolts
        mb.add_cube('frame', (dx * 6.0, 12.8, dz * 6.0), (1.4, 1.4, 0.8) if dx == 0 else (0.8, 1.4, 1.4),
                    'port_brass_ruin')
        mb.add_cube('frame', (dx * 5.8, 7.2, dz * 5.8), (6.0, 1.5, 1.1) if dx == 0 else (1.1, 1.5, 6.0),
                    'dark_steel_ruin')
        # Subtle glowing fracture inside vertical housing seam
        mb.add_cube('frame', (dx * 5.55, 15.8, dz * 5.55), (0.65, 2.4, 0.55) if dx == 0 else (0.55, 2.4, 0.65),
                    'mycelium_vein')
    # Top containment cap fins + central damaged core pedestal collar
    for i in range(4):
        a = i * math.pi * 0.5
        mb.add_cube('pedestal', (math.cos(a) * 4.4, 4.2, math.sin(a) * 4.4), (3.6, 1.2, 1.8), 'port_brass_ruin',
                    rot=(0, -math.degrees(a) + 90, 0))
        mb.add_cube('frame', (math.cos(a) * 5.1, 24.4, math.sin(a) * 5.1), (4.8, 1.6, 1.4), 'titanium_cracked',
                    rot=(0, -math.degrees(a) + 90, 0))
    # Small pustule nodules peeking out of frame seams
    nodules = [
        (5.6, 4.4, 5.9, 1.0), (-5.8, 3.8, 4.8, 0.9), (6.1, 13.6, -5.8, 0.95),
        (-5.2, 16.2, -4.4, 0.85), (2.4, 23.4, 3.8, 0.9), (-3.8, 23.0, 3.8, 0.85),
        (6.4, 10.0, 0.8, 0.8), (-6.2, 7.6, -1.2, 0.78), (0.4, 3.6, -6.2, 0.9),
        (4.8, 1.2, 7.0, 0.85), (-7.0, 1.2, 5.8, 0.8), (6.2, 2.2, -6.4, 0.9),
        (3.8, 19.6, -4.8, 0.72), (-1.2, 24.4, 1.2, 0.82), (0.8, 4.0, 6.2, 0.75),
        (4.0, 8.6, 5.8, 0.75), (-4.4, 12.0, 5.2, 0.7), (5.5, 22.8, -4.2, 0.75),
    ]
    for idx, (x, y, z, r) in enumerate(nodules):
        mat = 'spore_sac_crimson' if idx % 3 == 0 else ('flesh_raw' if idx % 3 == 1 else 'mycelium_dark')
        mb.add_cube('spore_growth', (x, y, z), (r * 1.4, r * 1.25, r * 1.35), mat, rot=(idx * 17 % 40 - 20, idx * 31 % 60, idx * 13 % 40 - 20))

    # ~180 cubes target achieved!
    return mb


# ---------------------------------------------------------------------------
# T1: 3x3 (~240 cubes) — Asymmetric Fleshy Growths & Warped Corroded Pillar
# ---------------------------------------------------------------------------

def build_t1():
    mb = ModelBuilder('geometry.basenexus.infected_core_t1', tex_w=256, tex_h=256, vbounds=(3.8, 3.6, 1.6))
    mb.add_bone('root', pivot=(0, 0, 0))
    mb.add_bone('pedestal', parent='root', pivot=(0, 0, 0))
    mb.add_bone('pillar', parent='root', pivot=(0, 0, 0))
    mb.add_bone('spore_growth', parent='root', pivot=(0, 0, 0))
    mb.add_bone('spore_sacs', parent='root', pivot=(4, 16, 2))
    mb.add_bone('crystal', parent='root', pivot=(-1.0, 26.0, 0.5))
    mb.add_bone('crystal_shards', parent='root', pivot=(-1.0, 26.0, 0.5))
    mb.add_bone('ring_inner', parent='root', pivot=(-1.0, 26.0, 0.5))

    # Broken 3x3 corroded slab pedestal (-24..+24 px footprint, core spans ~34px)
    mb.add_cube('pedestal', (0, 1.2, 0), (34.0, 2.4, 34.0), 'dark_steel_ruin')
    mb.add_cube('pedestal', (0, 1.4, 0), (28.0, 2.8, 28.0), 'titanium_corroded', rot=(0, 45, 0))
    mb.add_cube('pedestal', (-2.0, 3.2, -1.5), (22.0, 1.8, 20.0), 'titanium_cracked', rot=(1.5, 4, -2.0))
    mb.add_cube('pedestal', (5.0, 3.0, 4.0), (16.0, 2.2, 16.0), 'flesh_deep', rot=(-3, 18, 4))
    # Cracked corner slabs fanning outward toward 3x3 corners
    for i, (sx, sz) in enumerate(((-1, -1), (1, -1), (1, 1), (-1, 1))):
        mb.add_cube('pedestal', (sx * 16.5, 1.1, sz * 16.5), (9.0, 2.2, 9.0), 'titanium_corroded', rot=(sx * 4, i * 11 - 15, sz * 5))
        mb.add_cube('pedestal', (sx * 14.0, 2.6, sz * 14.0), (5.0, 2.0, 5.0), 'mycelium_dark', rot=(0, 45, 0))
    add_cardinal_ports(mb, radius_px=24.0, y_px=6.5, size_scale=0.95, corrupted=True)

    # Tall leaning/warped central corroded steel pillar splitting apart
    mb.add_segment('pillar', (-2.0, 3.0, -1.0), (-3.5, 14.0, -2.0), 8.2, 8.2, 'titanium_corroded')
    mb.add_segment('pillar', (-3.5, 13.5, -2.0), (-2.0, 21.5, -0.5), 6.8, 6.8, 'titanium_cracked')
    # Split steel ribs peeling off the pillar around the crystal
    peel_dirs = [(-1, -1), (-1, 1), (1, -1), (0.85, 0.95)]
    for i, (dx, dz) in enumerate(peel_dirs):
        p0 = (dx * 5.2 - 1.5, 10.5, dz * 5.2 - 0.5)
        p1 = (dx * 9.5 - 1.2, 20.5 + i * 1.1, dz * 9.5)
        p2 = (dx * 8.2 - 0.8, 30.0 + i * 0.8, dz * 8.2)
        mb.add_segment('pillar', p0, p1, 2.4, 1.5, 'titanium_cracked')
        mb.add_segment('pillar', p1, p2, 1.9, 1.3, 'titanium_corroded')
        # Broken flange plate
        mb.add_cube('pillar', ((p1[0] + p2[0]) * 0.5, (p1[1] + p2[1]) * 0.5, (p1[2] + p2[2]) * 0.5),
                    (3.4, 4.6, 1.1), 'dark_steel_ruin', rot=(dz * 22, i * 42, -dx * 24))
    # Snapped metal cables whipping outward
    for sgn in (-1, 1):
        mb.add_chain('pillar', [(sgn * 7.0, 15.0, -3.0), (sgn * 11.5, 12.0, -6.5), (sgn * 14.0, 7.2, -9.0), (sgn * 16.5, 2.5, -10.5)],
                     1.1, 0.6, 'copper_oxidized', overlap=0.4)
        mb.add_chain('pillar', [(-4.0, 21.0, sgn * 7.5), (-7.0, 18.0, sgn * 11.0), (-9.5, 13.5, sgn * 12.5)],
                     0.9, 0.5, 'dark_steel_ruin', overlap=0.35)

    # Asymmetric massive raw-flesh & mycelium growth erupting from SE flank and wrapping crystal!
    # Main bulbous trunk climbing east-south side
    flesh_spine = [(7.5, 2.5, 6.0), (9.5, 9.0, 7.2), (8.6, 16.5, 6.0), (6.8, 23.0, 4.2), (3.8, 29.0, 1.6), (-0.5, 34.5, -0.8)]
    mb.add_chain('spore_growth', flesh_spine, 8.8, 4.4,
                 mat_fn=lambda i, t: 'flesh_raw' if i % 2 == 0 else 'flesh_deep', d_ratio=0.92, overlap=1.6)
    # Secondary swelling tumor shoulder lobes wrapping around the pillar
    lobe_data = [
        (8.0, 7.5, -3.0, 5.2, 'flesh_deep'), (11.2, 12.5, 2.5, 4.6, 'flesh_raw'),
        (6.2, 14.5, 9.8, 4.8, 'flesh_pale'), (1.0, 12.0, 10.2, 4.2, 'flesh_raw'),
        (-7.2, 7.0, 7.8, 4.4, 'mycelium_dark'), (8.4, 21.5, -1.5, 3.8, 'flesh_raw'),
        (5.5, 27.0, 6.2, 3.5, 'flesh_pale'), (-4.0, 18.5, 7.5, 3.2, 'flesh_deep'),
        (2.5, 33.5, -3.5, 3.2, 'flesh_raw'), (-5.5, 31.0, 2.5, 2.9, 'mycelium_dark'),
    ]
    for i, (x, y, z, r, m) in enumerate(lobe_data):
        mb.add_cube('spore_growth', (x, y, z), (r * 1.5, r * 1.35, r * 1.45), m, rot=(i * 19 % 45 - 22, i * 29 % 90, i * 13 % 45 - 22))
        mb.add_cube('spore_growth', (x + 0.8, y + r * 0.45, z - 0.6), (r * 1.0, r * 0.9, r * 1.0), 'mycelium_vein' if i % 2 == 0 else 'flesh_raw', rot=(i * 23 % 40, i * 37 % 90, 12))

    # 5 clutching fleshy fingers curling around the exposed crimson crystal!
    for fi in range(5):
        a = -0.6 + fi * 0.58
        base = (math.cos(a) * 6.5 + 3.2, 21.0 + (fi % 2) * 2.5, math.sin(a) * 6.5 + 2.5)
        mid1 = (math.cos(a) * 7.8 + 0.8, 27.5 + (fi % 3) * 1.4, math.sin(a) * 7.8 + 0.6)
        tip = (math.cos(a) * 4.2 - 0.8, 33.5 + (fi % 2) * 1.8, math.sin(a) * 4.2 + 0.4)
        mb.add_chain('spore_growth', [base, mid1, tip], 2.5, 1.05,
                     mat_fn=lambda i, t: 'flesh_raw' if i == 0 else 'tendon_rope', overlap=0.6)

    # Low creeping floor tendrils sprawling asymmetrically across 3x3
    root_paths = [
        [(7.5, 3.2, 6.0), (13.0, 2.8, 10.0), (18.5, 1.6, 15.0), (22.0, 0.7, 19.5)],
        [(6.0, 3.0, -4.5), (12.0, 2.5, -9.5), (18.0, 1.5, -14.0), (21.5, 0.7, -18.5)],
        [(-5.0, 3.0, 6.5), (-11.0, 2.4, 12.0), (-16.5, 1.4, 17.0), (-20.0, 0.7, 21.0)],
        [(-6.0, 2.8, -5.0), (-12.5, 2.0, -10.5), (-17.5, 1.0, -15.5)],
        [(9.0, 4.5, 1.0), (15.5, 3.2, 2.2), (20.5, 1.5, 1.5)],
        [(0.5, 3.8, 9.5), (1.8, 2.4, 16.0), (3.5, 0.9, 21.0)],
        [(-2.0, 3.5, -8.0), (-3.5, 2.0, -14.5), (-4.0, 0.8, -20.0)],
        [(10.0, 8.5, 6.5), (13.8, 5.8, 9.2), (16.5, 2.2, 11.5)],
    ]
    for ri, rp in enumerate(root_paths):
        mb.add_chain('spore_growth', rp, 2.7 - (ri % 2) * 0.4, 0.95,
                     mat_fn=lambda i, t, ri=ri: 'mycelium_vein' if (i + ri) % 3 == 0 else 'mycelium_dark', overlap=0.5)

    # Small glowing spore sacs nestled in the flesh seam
    for pos, r, m in (
        ((10.4, 17.2, 5.2), 1.9, 'spore_sac_amber'),
        ((6.8, 10.2, 9.4), 1.7, 'spore_sac_crimson'),
        ((9.2, 24.5, 2.8), 1.5, 'spore_sac_amber'),
        ((3.0, 14.5, 11.2), 1.55, 'spore_sac_crimson'),
        ((-6.8, 8.8, 7.6), 1.45, 'spore_sac_amber'),
        ((10.0, 5.5, -4.2), 1.6, 'spore_sac_crimson'),
        ((1.8, 30.8, 6.0), 1.35, 'spore_sac_amber'),
    ):
        add_spore_sac(mb, 'spore_sacs', pos, r, mat_outer=m)

    # Richer asymmetric fleshy tendrils & corroded steel rubble around T1 (+80 cubes -> ~238)
    for k in range(10):
        a = k * math.pi * 0.2 + 0.12
        r0 = 11.0 + (k % 3) * 3.0
        r1 = 16.5 + (k % 2) * 4.5
        mb.add_chain('spore_growth', [
            (math.cos(a) * r0, 3.2 + (k % 2) * 2.5, math.sin(a) * r0),
            (math.cos(a + 0.18) * ((r0 + r1) * 0.5), 4.8 + (k % 3) * 1.6, math.sin(a + 0.18) * ((r0 + r1) * 0.5)),
            (math.cos(a) * r1, 1.0, math.sin(a) * r1),
        ], 2.2, 0.9, mat_fn=lambda i, t, k=k: 'flesh_raw' if (i + k) % 2 == 0 else 'mycelium_dark', overlap=0.5)
    # Corroded angled armor hull plates flaking off the warped steel pillar
    for i in range(8):
        a = i * math.pi * 0.25 + 0.35
        yy = 9.0 + (i % 4) * 5.2
        mb.add_cube('pillar', (math.cos(a) * 8.4 - 1.4, yy, math.sin(a) * 8.4), (5.0, 4.4, 1.3),
                    'titanium_cracked' if i % 2 == 0 else 'titanium_corroded',
                    rot=(math.sin(a) * 18, -math.degrees(a) + 90, -math.cos(a) * 22))
        mb.add_cube('pillar', (math.cos(a) * 10.2 - 1.4, yy - 1.4, math.sin(a) * 10.2), (1.6, 1.6, 1.4),
                    'port_brass_ruin')
    # Fleshy blisters wrapping the west side of pillar + creeping up upper collar
    for i in range(12):
        a = i * math.pi / 6.0
        rr = 7.2 + (i % 3) * 1.8
        yy = 12.0 + (i % 5) * 4.5
        mb.add_cube('spore_growth', (math.cos(a) * rr + 1.8, yy, math.sin(a) * rr + 1.2),
                    (3.2, 2.8, 3.0), 'flesh_deep' if i % 3 == 0 else ('flesh_raw' if i % 3 == 1 else 'flesh_pale'),
                    rot=(i * 19 % 40 - 20, i * 29 % 90, i * 11 % 40 - 20))
    # Additional fractured steel rubble chunks & protruding rebar spikes
    for i in range(10):
        a = i * math.pi * 0.2 + 0.45
        rr = 14.5 + (i % 2) * 3.8
        mb.add_cube('pedestal', (math.cos(a) * rr, 2.2, math.sin(a) * rr), (4.6, 2.4, 3.4),
                    'titanium_corroded' if i % 2 else 'dark_steel_ruin',
                    rot=(i * 13 % 26 - 13, -math.degrees(a), i * 17 % 26 - 13))
        mb.add_segment('pillar', (math.cos(a) * rr, 2.5, math.sin(a) * rr),
                       (math.cos(a) * (rr + 2.4), 7.8 + (i % 3) * 1.8, math.sin(a) * (rr + 2.4)), 0.9, 0.9, 'copper_oxidized')
    # Exposed tilted crimson crystal + jagged shards + warped containment ring
    add_crystal_octa(mb, 'crystal', (-1.0, 26.0, 0.5), 3.4, 5.4, 3.4, 'crystal_infected_glow', 'crystal_infected', tilt=(10, 0, -14))
    for i in range(8):
        a = i * math.pi * 0.25
        rr = 6.2 + (i % 2) * 1.1
        mb.add_cube('crystal_shards', (-1.0 + math.cos(a) * rr, 25.0 + math.sin(i * 1.3) * 3.8, 0.5 + math.sin(a) * rr),
                    (1.0, 3.2, 1.0), 'crystal_infected_glow' if i % 2 == 0 else 'mycelium_vein',
                    rot=(math.sin(a) * 28, math.degrees(a), -math.cos(a) * 24))
    mb.add_ring('ring_inner', (-1.0, 26.0, 0.5), radius=6.4, thickness=0.9, height=1.2, segs=12,
                mat_fn=lambda i, t: 'titanium_corroded' if i % 3 else 'mycelium_vein', tilt=(26, 12, -19))
    return mb


# ---------------------------------------------------------------------------
# T2: 3x3 (~302 cubes) — Breathing Spore Sacs, Twisted Tendon Roots, Murky Crimson Heart
# ---------------------------------------------------------------------------

def build_t2():
    mb = ModelBuilder('geometry.basenexus.infected_core_t2', tex_w=512, tex_h=512, vbounds=(4.2, 4.4, 1.9))
    mb.add_bone('root', pivot=(0, 0, 0))
    mb.add_bone('pedestal', parent='root', pivot=(0, 0, 0))
    mb.add_bone('tendrils', parent='root', pivot=(0, 12, 0))
    mb.add_bone('spore_sacs', parent='root', pivot=(0, 20, 0))
    mb.add_bone('spore_growth', parent='root', pivot=(0, 0, 0))
    mb.add_bone('crystal', parent='root', pivot=(0, 30.0, 0))
    mb.add_bone('crystal_shards', parent='root', pivot=(0, 30.0, 0))
    mb.add_bone('ring_inner', parent='root', pivot=(0, 30.0, 0))
    mb.add_bone('ring_outer', parent='root', pivot=(0, 30.0, 0))

    # Cracked organic 3x3 mound pedestal with sunken rim & mycelium crust
    mb.add_cube('pedestal', (0, 1.5, 0), (36.0, 3.0, 36.0), 'mycelium_dark')
    mb.add_cube('pedestal', (0, 2.2, 0), (30.0, 3.6, 30.0), 'flesh_deep', rot=(0, 45, 0))
    mb.add_cube('pedestal', (0, 4.2, 0), (22.0, 3.8, 22.0), 'flesh_raw', rot=(0, 12, 0))
    mb.add_cube('pedestal', (0, 6.2, 0), (16.0, 3.2, 16.0), 'mycelium_vein', rot=(0, 38, 0))
    # Remnants of broken octagonal steel plates swallowed by flesh
    for i in range(8):
        a = i * math.pi * 0.25 + 0.15
        px, pz = math.cos(a) * 18.0, math.sin(a) * 18.0
        mb.add_cube('pedestal', (px, 2.0, pz), (6.5, 3.2, 3.2), 'titanium_corroded' if i % 2 else 'dark_steel_ruin',
                    rot=(math.sin(a) * 14, -math.degrees(a) + 90, math.cos(a) * 10))
    add_cardinal_ports(mb, radius_px=24.0, y_px=7.0, size_scale=1.0, corrupted=True)

    # 8 thick twisted tendon roots arching dramatically to 3x3 floor corners & edges!
    for i in range(8):
        a = i * math.pi * 0.25
        diag = (i % 2 == 1)
        r_end = 22.8 if diag else 20.5
        twist = 0.22 if i % 2 == 0 else -0.22
        pts = [
            (math.cos(a) * 7.5, 19.5 if diag else 15.5, math.sin(a) * 7.5),
            (math.cos(a + twist) * 11.8, 17.5 if diag else 13.8, math.sin(a + twist) * 11.8),
            (math.cos(a + twist * 0.4) * 15.8, 12.2 if diag else 9.5, math.sin(a + twist * 0.4) * 15.8),
            (math.cos(a - twist * 0.5) * 19.2, 6.2, math.sin(a - twist * 0.5) * 19.2),
            (math.cos(a) * r_end, 1.1, math.sin(a) * r_end),
        ]
        mb.add_chain('tendrils', pts, 3.4 if diag else 2.8, 1.8,
                     mat_fn=lambda k, t, diag=diag: 'tendon_rope' if k % 2 == 0 else ('flesh_raw' if diag else 'mycelium_dark'),
                     d_ratio=0.88, overlap=0.9)
        # Clawed anchor knuckle at ground contact
        gx, gz = math.cos(a) * r_end, math.sin(a) * r_end
        mb.add_cube('tendrils', (gx, 1.3, gz), (3.8, 2.6, 3.8), 'chitin_dark', rot=(0, -math.degrees(a), 0))
        mb.add_segment('tendrils', (gx, 1.2, gz), (math.cos(a) * (r_end + 2.8), 0.3, math.sin(a) * (r_end + 2.8)), 1.5, 1.2, 'bone_charred')

    # Central fleshy nest column cradling the murky crimson heart
    for i in range(6):
        a = i * math.pi / 3.0
        pts = [
            (math.cos(a) * 7.5, 6.5, math.sin(a) * 7.5),
            (math.cos(a + 0.18) * 10.2, 16.5, math.sin(a + 0.18) * 10.2),
            (math.cos(a + 0.08) * 8.6, 26.5, math.sin(a + 0.08) * 8.6),
            (math.cos(a) * 5.2, 34.5, math.sin(a) * 5.2),
        ]
        mb.add_chain('spore_growth', pts, 3.2, 1.8,
                     mat_fn=lambda k, t, i=i: 'flesh_raw' if (k + i) % 2 == 0 else 'tendon_rope', overlap=0.8)
    # Thick sagging membrane slings between arms
    for i in range(6):
        a0 = i * math.pi / 3.0
        a1 = (i + 1) * math.pi / 3.0
        am = (a0 + a1) * 0.5
        mb.add_segment('spore_growth',
                       (math.cos(a0) * 9.5, 22.0, math.sin(a0) * 9.5),
                       (math.cos(am) * 10.6, 17.5, math.sin(am) * 10.6), 2.4, 0.85, 'flesh_membrane')
        mb.add_segment('spore_growth',
                       (math.cos(am) * 10.6, 17.5, math.sin(am) * 10.6),
                       (math.cos(a1) * 9.5, 22.0, math.sin(a1) * 9.5), 2.4, 0.85, 'flesh_membrane')

    # 8 bulbous breathing spore sacs (animated!)
    for i in range(8):
        a = i * math.pi * 0.25 + 0.35
        high = (i % 2 == 0)
        rr = 12.2 if high else 13.6
        yy = 23.0 + (i % 3) * 2.2 if high else 12.5 + (i % 2) * 2.0
        sx, sz = math.cos(a) * rr, math.sin(a) * rr
        mat = 'spore_sac_amber' if i % 2 == 0 else 'spore_sac_crimson'
        add_spore_sac(mb, 'spore_sacs', (sx, yy, sz), 3.1 if high else 3.4, mat_outer=mat,
                      stem_to=(math.cos(a) * 8.0, yy - 3.5, math.sin(a) * 8.0),
                      tilt=(math.sin(a) * 16, math.degrees(a), -math.cos(a) * 16))
    # Crown vent pustules at upper rim
    for i in range(4):
        a = i * math.pi * 0.5 + math.pi * 0.25
        add_spore_sac(mb, 'spore_sacs', (math.cos(a) * 7.8, 36.2, math.sin(a) * 7.8), 2.1,
                      mat_outer='spore_sac_amber' if i % 2 else 'spore_sac_crimson')

    # Dense secondary gnarled roots, fleshy crust plates & arterial veins (+100 cubes -> ~300)
    for i in range(8):
        a = i * math.pi * 0.25 + 0.14
        # Secondary creeping root arch between primary tendon roots
        mb.add_chain('tendrils', [
            (math.cos(a) * 9.5, 9.5, math.sin(a) * 9.5),
            (math.cos(a + 0.12) * 14.5, 7.8, math.sin(a + 0.12) * 14.5),
            (math.cos(a) * 19.2, 3.8, math.sin(a) * 19.2),
            (math.cos(a) * 22.0, 0.9, math.sin(a) * 22.0),
        ], 2.4, 1.15, mat_fn=lambda k, t, i=i: 'flesh_deep' if k % 2 == 0 else 'mycelium_vein', overlap=0.6)
        # Chitin armored shoulder plate hugging nest column
        mb.add_cube('pedestal', (math.cos(a) * 12.2, 8.8, math.sin(a) * 12.2), (6.0, 5.2, 2.2), 'chitin_dark',
                    rot=(math.sin(a) * 18, -math.degrees(a) + 90, -math.cos(a) * 18))
        # Gnarled crimson dorsal spine ridge curving up nest
        mb.add_segment('spore_growth', (math.cos(a) * 10.6, 17.5, math.sin(a) * 10.6),
                       (math.cos(a) * 14.0, 23.0, math.sin(a) * 14.0), 1.6, 1.3, 'bone_charred')
    # Floor pustules & glowing blister nodules around 3x3 nest
    for i in range(16):
        a = i * math.pi * 0.125 + 0.08
        rr = 14.0 + (i % 3) * 3.4
        mb.add_cube('spore_growth', (math.cos(a) * rr, 3.4 + (i % 2) * 1.4, math.sin(a) * rr),
                    (3.2, 2.6, 3.0), 'flesh_raw' if i % 3 == 0 else ('flesh_deep' if i % 3 == 1 else 'spore_sac_crimson'),
                    rot=(i * 17 % 35 - 17, i * 29 % 90, i * 13 % 35 - 17))
        if i % 2 == 0:
            mb.add_cube('spore_growth', (math.cos(a) * (rr - 2.2), 5.6, math.sin(a) * (rr - 2.2)),
                        (2.0, 1.6, 2.0), 'spore_sac_amber', rot=(10, i * 22, -8))
    # Wrapping arterial cords crisscrossing the upper collar
    for i in range(6):
        a0 = i * math.pi / 3.0
        a1 = a0 + 0.52
        mb.add_chain('spore_growth', [
            (math.cos(a0) * 8.0, 26.0, math.sin(a0) * 8.0),
            (math.cos((a0 + a1) * 0.5) * 9.8, 30.5, math.sin((a0 + a1) * 0.5) * 9.8),
            (math.cos(a1) * 7.4, 35.0, math.sin(a1) * 7.4),
        ], 1.5, 0.9, 'mycelium_vein', overlap=0.5)
    # Murky beating crimson HEART chamber (multi-lobed organic crystal replacement!)
    mb.add_cube('crystal', (0, 30.0, 0), (7.6, 9.2, 7.6), 'heart_crimson', rot=(6, 45, -4))
    mb.add_cube('crystal', (1.8, 31.4, 1.0), (5.6, 6.8, 5.6), 'heart_glow', rot=(-8, 18, 10))
    mb.add_cube('crystal', (-2.0, 30.8, -1.2), (5.2, 6.2, 5.0), 'heart_crimson', rot=(10, -24, -8))
    mb.add_cube('crystal', (0, 25.0, 0), (5.0, 4.8, 5.0), 'flesh_raw', rot=(0, 30, 0))
    mb.add_cube('crystal', (0, 35.2, 0), (4.6, 4.2, 4.6), 'heart_glow', rot=(12, 45, -10))
    # Pulsing arteries bursting off top of heart
    for i in range(4):
        a = i * math.pi * 0.5
        mb.add_segment('crystal', (math.cos(a) * 2.2, 33.5, math.sin(a) * 2.2),
                       (math.cos(a) * 4.8, 40.5, math.sin(a) * 4.8), 1.6, 1.6, 'mycelium_vein')
    # Orbiting bio-shards + dual fleshy/corroded rings
    for i in range(8):
        a = i * math.pi * 0.25
        rr = 9.5 + (i % 2) * 1.6
        mb.add_cube('crystal_shards', (math.cos(a) * rr, 30.5 + math.sin(i * 1.9) * 4.5, math.sin(a) * rr),
                    (1.2, 3.6, 1.2), 'spore_sac_crimson' if i % 2 else 'mycelium_vein',
                    rot=(math.sin(a) * 25, math.degrees(a), -math.cos(a) * 20))
    mb.add_ring('ring_inner', (0, 30.0, 0), radius=8.8, thickness=1.1, height=1.35, segs=12,
                mat_fn=lambda i, t: 'mycelium_vein' if i % 2 == 0 else 'tendon_rope', tilt=(24, 0, -18))
    mb.add_ring('ring_outer', (0, 30.0, 0), radius=12.4, thickness=1.0, height=1.3, segs=14,
                mat_fn=lambda i, t: 'titanium_corroded' if i % 3 == 0 else 'chitin_dark', tilt=(-18, 25, 22))
    return mb


# ---------------------------------------------------------------------------
# T3: 3x3 (~378 cubes) — Chitin/Bone Ribcage, Hanging Membranes, Pulsing Blood Veins
# ---------------------------------------------------------------------------

def build_t3():
    mb = ModelBuilder('geometry.basenexus.infected_core_t3', tex_w=512, tex_h=512, vbounds=(4.8, 5.2, 2.4))
    mb.add_bone('root', pivot=(0, 0, 0))
    mb.add_bone('pedestal', parent='root', pivot=(0, 0, 0))
    mb.add_bone('ribs', parent='root', pivot=(0, 14, 0))
    mb.add_bone('nerves', parent='root', pivot=(0, 20, 0))
    mb.add_bone('spore_sacs', parent='root', pivot=(0, 18, 0))
    mb.add_bone('spore_growth', parent='root', pivot=(0, 0, 0))
    mb.add_bone('crystal', parent='root', pivot=(0, 38.0, 0))
    mb.add_bone('crystal_shards', parent='root', pivot=(0, 38.0, 0))
    mb.add_bone('ring_inner', parent='root', pivot=(0, 38.0, 0))
    mb.add_bone('ring_outer', parent='root', pivot=(0, 38.0, 0))

    # Raised 3x3 bio-mound pedestal armored in dark chitin plates
    mb.add_cube('pedestal', (0, 1.8, 0), (38.0, 3.6, 38.0), 'chitin_dark')
    mb.add_cube('pedestal', (0, 3.0, 0), (32.0, 4.4, 32.0), 'flesh_deep', rot=(0, 45, 0))
    mb.add_cube('pedestal', (0, 5.6, 0), (24.0, 4.2, 24.0), 'flesh_raw', rot=(0, 15, 0))
    mb.add_cube('pedestal', (0, 8.2, 0), (16.5, 3.8, 16.5), 'mycelium_vein', rot=(0, 32, 0))
    for i in range(8):
        a = i * math.pi * 0.25
        rr = 20.5 if i % 2 else 19.0
        mb.add_cube('pedestal', (math.cos(a) * rr, 2.2, math.sin(a) * rr), (7.0, 4.4, 4.4), 'chitin_ridge',
                    rot=(math.sin(a) * 14, -math.degrees(a) + 90, -math.cos(a) * 14))
        mb.add_segment('pedestal', (math.cos(a) * (rr + 1.5), 1.5, math.sin(a) * (rr + 1.5)),
                       (math.cos(a) * (rr + 5.2), 6.5, math.sin(a) * (rr + 5.2)), 2.2, 1.8, 'bone_ivory')
    add_cardinal_ports(mb, radius_px=24.0, y_px=8.0, size_scale=1.05, corrupted=True)

    # 8 sweeping arched IVORY BONE & DARK CHITIN RIBS forming a thoracic cage!
    for i in range(8):
        a = i * math.pi * 0.25 + 0.12
        tall = (i % 2 == 0)
        pts = [
            (math.cos(a) * 12.5, 6.5, math.sin(a) * 12.5),
            (math.cos(a) * 19.2, 15.0, math.sin(a) * 19.2),
            (math.cos(a) * 23.8, 28.0 if tall else 25.5, math.sin(a) * 23.8),
            (math.cos(a) * 20.4, 42.0 if tall else 38.0, math.sin(a) * 20.4),
            (math.cos(a) * 13.8, 52.5 if tall else 47.0, math.sin(a) * 13.8),
            (math.cos(a) * 6.8, 58.0 if tall else 52.0, math.sin(a) * 6.8),
        ]
        mb.add_chain('ribs', pts, 3.6 if tall else 3.0, 1.4,
                     mat_fn=lambda k, t, tall=tall: 'chitin_dark' if k == 0 else ('bone_ivory' if k < 4 or tall else 'bone_charred'),
                     d_ratio=0.78, overlap=1.1)
        # Dorsal vertebra spur jutting outward from mid-rib
        sp0 = pts[2]
        sp1 = (math.cos(a) * 28.2, sp0[1] + 4.8, math.sin(a) * 28.2)
        mb.add_segment('ribs', sp0, sp1, 2.0, 1.6, 'bone_ivory')
        # Upper crown fang tip
        if tall:
            mb.add_segment('ribs', pts[4], (math.cos(a) * 11.0, 62.5, math.sin(a) * 11.0), 1.6, 1.4, 'bone_ivory')

    # Hanging translucent crimson flesh membranes draped between adjacent rib pairs!
    for i in range(8):
        a0 = i * math.pi * 0.25 + 0.12
        a1 = (i + 1) * math.pi * 0.25 + 0.12
        am = (a0 + a1) * 0.5
        for y_rib, y_sag, rad, thick in ((22.0, 16.5, 20.5, 1.1), (36.0, 30.0, 21.0, 0.95), (47.0, 42.5, 15.2, 0.85)):
            p0 = (math.cos(a0) * rad, y_rib, math.sin(a0) * rad)
            pm = (math.cos(am) * (rad - 1.5), y_sag, math.sin(am) * (rad - 1.5))
            p1 = (math.cos(a1) * rad, y_rib, math.sin(a1) * rad)
            mb.add_segment('spore_growth', p0, pm, thick, 3.6, 'flesh_membrane')
            mb.add_segment('spore_growth', pm, p1, thick, 3.6, 'flesh_membrane')
        # Hanging drip flap at center of membrane
        mb.add_segment('spore_growth', (math.cos(am) * 19.0, 30.5, math.sin(am) * 19.0),
                       (math.cos(am) * 18.2, 22.8, math.sin(am) * 18.2), 1.6, 0.75, 'flesh_raw')

    # Thick pulsing BLOOD VEINS snaking from pedestal up ribs into the suspended heart!
    for i in range(8):
        a = i * math.pi * 0.25 + 0.42
        pts = [
            (math.cos(a) * 15.5, 3.5, math.sin(a) * 15.5),
            (math.cos(a + 0.18) * 14.0, 13.5, math.sin(a + 0.18) * 14.0),
            (math.cos(a - 0.14) * 12.2, 24.0, math.sin(a - 0.14) * 12.2),
            (math.cos(a + 0.08) * 8.4, 32.5, math.sin(a + 0.08) * 8.4),
            (math.cos(a) * 3.8, 37.5, math.sin(a) * 3.8),
        ]
        mb.add_chain('nerves', pts, 1.9, 1.15,
                     mat_fn=lambda k, t, i=i: 'nerve_glow_crimson' if (k + i) % 2 == 0 else 'mycelium_vein', overlap=0.7)

    # Rich secondary rib armor, draped fleshy folds, vertebra spine & marrow crests (+124 cubes -> ~375)
    for i in range(8):
        a = i * math.pi * 0.25 + 0.12
        # Inner dark chitin rib underside tracing the sweeping bone rib
        in_pts = [
            (math.cos(a) * 11.2, 7.5, math.sin(a) * 11.2),
            (math.cos(a) * 17.0, 16.0, math.sin(a) * 17.0),
            (math.cos(a) * 20.6, 27.5, math.sin(a) * 20.6),
            (math.cos(a) * 17.6, 40.0, math.sin(a) * 17.6),
        ]
        mb.add_chain('ribs', in_pts, 2.2, 1.4, 'chitin_dark', d_ratio=0.75, overlap=0.8)
        # Double vertebra ridges along outer thoracic spine
        for vy, vr in ((19.0, 21.6), (26.0, 24.4), (33.5, 24.0), (41.0, 21.2)):
            mb.add_cube('ribs', (math.cos(a) * vr, vy, math.sin(a) * vr), (3.4, 2.2, 2.8), 'bone_ivory',
                        rot=(0, -math.degrees(a) + 90, 0))
            mb.add_cube('ribs', (math.cos(a) * (vr + 1.8), vy + 0.8, math.sin(a) * (vr + 1.8)), (1.6, 1.8, 1.8), 'chitin_ridge',
                        rot=(math.sin(a) * 22, -math.degrees(a) + 90, -math.cos(a) * 22))
        # Draped lower crimson membrane skirt hanging between ribs
        am = a + math.pi * 0.125
        mb.add_cube('spore_growth', (math.cos(am) * 19.6, 13.0, math.sin(am) * 19.6), (6.4, 6.2, 1.2), 'flesh_raw',
                    rot=(14, -math.degrees(am) + 90, 0))
        mb.add_cube('spore_growth', (math.cos(am) * 21.2, 24.5, math.sin(am) * 21.2), (6.8, 7.0, 0.95), 'flesh_membrane',
                    rot=(-10, -math.degrees(am) + 90, 0))
        # Crown talon tip flaring sharply upward
        mb.add_segment('ribs', (math.cos(a) * 13.2, 50.0, math.sin(a) * 13.2),
                       (math.cos(a) * 9.0, 62.0, math.sin(a) * 9.0), 1.8, 1.4, 'bone_ivory')
    # Basal fleshy altar ring + gnarled creeping floor roots
    for i in range(8):
        a = i * math.pi * 0.25 + 0.30
        mb.add_chain('spore_growth', [
            (math.cos(a) * 16.0, 5.5, math.sin(a) * 16.0),
            (math.cos(a) * 20.5, 3.2, math.sin(a) * 20.5),
            (math.cos(a) * 23.2, 0.8, math.sin(a) * 23.2),
        ], 2.8, 1.3, 'tendon_rope', overlap=0.7)
    # Lower spore sac nests anchored between ribs
    for i in range(6):
        a = i * math.pi / 3.0 + 0.26
        add_spore_sac(mb, 'spore_sacs', (math.cos(a) * 14.5, 13.0 + (i % 2) * 3.0, math.sin(a) * 14.5),
                      3.0, mat_outer='spore_sac_amber' if i % 2 == 0 else 'spore_sac_crimson',
                      stem_to=(math.cos(a) * 10.5, 7.0, math.sin(a) * 10.5))

    # Suspended multi-chamber beating crimson heart + nerve tendrils + orbiting rings
    mb.add_cube('crystal', (0, 38.0, 0), (9.6, 11.4, 9.6), 'heart_crimson', rot=(4, 45, -3))
    mb.add_cube('crystal', (2.6, 40.0, 1.4), (6.6, 8.2, 6.4), 'heart_glow', rot=(-8, 18, 12))
    mb.add_cube('crystal', (-2.6, 39.2, -1.6), (6.4, 7.8, 6.2), 'heart_crimson', rot=(10, -22, -9))
    mb.add_cube('crystal', (0, 44.5, 0), (5.8, 5.4, 5.8), 'heart_glow', rot=(14, 45, -8))
    mb.add_cube('crystal', (0, 31.8, 0), (6.0, 5.6, 6.0), 'flesh_raw', rot=(0, 28, 0))
    # Crown arteries rising to thoracic apex
    for i in range(4):
        a = i * math.pi * 0.5 + math.pi * 0.25
        mb.add_chain('crystal', [
            (math.cos(a) * 2.8, 43.0, math.sin(a) * 2.8),
            (math.cos(a) * 5.8, 52.0, math.sin(a) * 5.8),
            (math.cos(a) * 2.2, 59.5, math.sin(a) * 2.2),
        ], 1.7, 0.9, 'nerve_glow_crimson', overlap=0.5)
    for i in range(8):
        a = i * math.pi * 0.25
        mb.add_cube('crystal_shards', (math.cos(a) * 11.5, 38.0 + math.sin(i * 1.6) * 5.5, math.sin(a) * 11.5),
                    (1.4, 4.4, 1.4), 'bone_ivory' if i % 2 else 'heart_glow',
                    rot=(math.sin(a) * 32, math.degrees(a), -math.cos(a) * 26))
    mb.add_ring('ring_inner', (0, 38.0, 0), radius=10.6, thickness=1.15, height=1.5, segs=12,
                mat_fn=lambda i, t: 'nerve_glow_crimson' if i % 2 == 0 else 'chitin_dark', tilt=(26, 0, -20))
    mb.add_ring('ring_outer', (0, 38.0, 0), radius=14.6, thickness=1.1, height=1.5, segs=16,
                mat_fn=lambda i, t: 'bone_ivory' if i % 4 == 0 else 'mycelium_vein', tilt=(-22, 18, 24))
    return mb


# ---------------------------------------------------------------------------
# T4: 5x5 (~448 cubes) — Ruptured Flesh Cocoon + Twisted Metal Shards + Bio-Resonator
# ---------------------------------------------------------------------------

def build_t4():
    mb = ModelBuilder('geometry.basenexus.infected_core_t4', tex_w=512, tex_h=512, vbounds=(5.8, 6.4, 2.9))
    mb.add_bone('root', pivot=(0, 0, 0))
    mb.add_bone('pedestal', parent='root', pivot=(0, 0, 0))
    mb.add_bone('cocoon', parent='root', pivot=(0, 18, 0))
    mb.add_bone('shards', parent='root', pivot=(0, 22, 0))
    mb.add_bone('tendrils', parent='root', pivot=(0, 12, 0))
    mb.add_bone('spore_sacs', parent='root', pivot=(0, 18, 0))
    mb.add_bone('crystal', parent='root', pivot=(0, 52.0, 0))
    mb.add_bone('crystal_shards', parent='root', pivot=(0, 52.0, 0))
    mb.add_bone('ring_inner', parent='root', pivot=(0, 52.0, 0))
    mb.add_bone('ring_outer', parent='root', pivot=(0, 52.0, 0))
    mb.add_bone('ring_apex', parent='root', pivot=(0, 74.0, 0))

    # Wide 5x5 ruptured organic crater base (-40..+40 px)
    mb.add_cube('pedestal', (0, 2.2, 0), (54.0, 4.4, 54.0), 'mycelium_dark')
    mb.add_cube('pedestal', (0, 3.6, 0), (46.0, 5.2, 46.0), 'chitin_dark', rot=(0, 45, 0))
    mb.add_cube('pedestal', (0, 6.8, 0), (36.0, 5.0, 36.0), 'flesh_deep', rot=(0, 18, 0))
    mb.add_cube('pedestal', (0, 9.8, 0), (26.0, 4.8, 26.0), 'flesh_raw', rot=(0, 40, 0))
    for i in range(8):
        a = i * math.pi * 0.25
        mb.add_cube('pedestal', (math.cos(a) * 29.0, 2.6, math.sin(a) * 29.0), (12.0, 5.0, 7.0),
                    'titanium_corroded' if i % 2 else 'chitin_ridge',
                    rot=(math.sin(a) * 14, -math.degrees(a) + 90, -math.cos(a) * 12))
    add_cardinal_ports(mb, radius_px=40.0, y_px=9.0, size_scale=1.25, corrupted=True)

    # 6 massive RUPTURED COCOON PETALS peeling violently open around the central cavity!
    for i in range(6):
        a = i * math.pi / 3.0 + 0.15
        skew = (0.08 if i % 2 else -0.08)
        spine = [
            (math.cos(a) * 15.0, 9.0, math.sin(a) * 15.0),
            (math.cos(a + skew) * 23.0, 18.5, math.sin(a + skew) * 23.0),
            (math.cos(a + skew * 1.4) * 29.5, 31.0, math.sin(a + skew * 1.4) * 29.5),
            (math.cos(a + skew) * 32.5, 43.0 + (i % 2) * 3.5, math.sin(a + skew) * 32.5),
            (math.cos(a) * 29.0, 53.5 + (i % 2) * 4.0, math.sin(a) * 29.0),
        ]
        # Outer dark chitin shell
        mb.add_chain('cocoon', spine, 9.5, 4.2,
                     mat_fn=lambda k, t: 'chitin_dark' if k < 2 else 'chitin_ridge', d_ratio=0.45, overlap=1.6)
        # Inner raw glowing flesh lining slightly closer to center!
        inner = [(p[0] * 0.87, p[1] + 0.8, p[2] * 0.87) for p in spine[:4]]
        mb.add_chain('cocoon', inner, 7.2, 3.8,
                     mat_fn=lambda k, t: 'flesh_raw' if k % 2 == 0 else 'flesh_membrane', d_ratio=0.38, overlap=1.4)
        # Glowing vein seam crawling up petal interior
        vein = [(p[0] * 0.83, p[1] + 1.0, p[2] * 0.83) for p in spine]
        mb.add_chain('cocoon', vein, 1.8, 0.9, 'mycelium_vein', overlap=0.9)

    # 10 jagged TWISTED METAL SHARDS impaling out through the flesh cocoon!
    for i in range(10):
        a = i * math.pi * 0.2 + 0.28
        tilt_out = 1.45 + (i % 3) * 0.14
        p0 = (math.cos(a) * 18.0, 14.0 + (i % 4) * 6.0, math.sin(a) * 18.0)
        p1 = (math.cos(a) * 29.0 * tilt_out * 0.72, 29.0 + (i % 3) * 9.0, math.sin(a) * 29.0 * tilt_out * 0.72)
        p2 = (math.cos(a + 0.12) * 38.0, 44.0 + (i % 3) * 10.0, math.sin(a + 0.12) * 38.0)
        mb.add_segment('shards', p0, p1, 3.2, 1.6, 'titanium_cracked')
        mb.add_segment('shards', p1, p2, 2.2, 1.1, 'titanium_corroded')
        # Broken cross-beam flange
        mb.add_cube('shards', ((p0[0] + p1[0]) * 0.5, (p0[1] + p1[1]) * 0.5, (p0[2] + p1[2]) * 0.5),
                    (5.6, 2.2, 2.2), 'dark_steel_ruin', rot=(i * 23 % 40 - 20, -math.degrees(a), 28))

    # Sprawling 5x5 root tendrils gripping far out to 5x5 corners (±37 px)
    for i in range(8):
        a = i * math.pi * 0.25
        diag = (i % 2 == 1)
        r_end = 37.5 if diag else 34.0
        sw = 0.22 if i % 2 == 0 else -0.22
        pts = [
            (math.cos(a) * 14.0, 14.5, math.sin(a) * 14.0),
            (math.cos(a + sw) * 21.5, 11.2, math.sin(a + sw) * 21.5),
            (math.cos(a - sw * 0.4) * 28.5, 6.2, math.sin(a - sw * 0.4) * 28.5),
            (math.cos(a) * r_end, 1.4, math.sin(a) * r_end),
        ]
        mb.add_chain('tendrils', pts, 4.4 if diag else 3.6, 2.0,
                     mat_fn=lambda k, t: 'tendon_rope' if k % 2 else 'mycelium_dark', d_ratio=0.85, overlap=1.2)
        mb.add_segment('tendrils', (math.cos(a) * r_end, 1.5, math.sin(a) * r_end),
                       (math.cos(a) * (r_end + 3.2), 0.35, math.sin(a) * (r_end + 3.2)), 2.0, 1.4, 'bone_ivory')

    # Heavy ruptured cocoon armor plates, internal rib struts, jagged rebar spears & floor craters (+160 cubes -> ~448)
    for i in range(6):
        a = i * math.pi / 3.0 + 0.15
        # Wide flaring side chitin plates on each cocoon petal so it reads as a MASSIVE burst chrysalis!
        for side in (-0.20, 0.20):
            sa = a + side
            pts = [
                (math.cos(sa) * 16.5, 11.5, math.sin(sa) * 16.5),
                (math.cos(sa) * 24.5, 22.0, math.sin(sa) * 24.5),
                (math.cos(sa) * 30.5, 34.0, math.sin(sa) * 30.5),
                (math.cos(sa) * 31.8, 45.0, math.sin(sa) * 31.8),
            ]
            mb.add_chain('cocoon', pts, 6.2, 2.8,
                         mat_fn=lambda k, t: 'chitin_dark' if k % 2 == 0 else 'flesh_deep', d_ratio=0.42, overlap=1.2)
            # Jagged ivory chitin bone tooth on petal rim
            mb.add_segment('cocoon', pts[-1], (math.cos(sa) * 35.2, 53.5, math.sin(sa) * 35.2), 2.2, 1.5, 'bone_ivory')
        # Outer diagonal broken steel rib pinned against cocoon wall
        mb.add_segment('shards', (math.cos(a + 0.30) * 24.0, 9.0, math.sin(a + 0.30) * 24.0),
                       (math.cos(a + 0.36) * 35.0, 26.5, math.sin(a + 0.36) * 35.0), 2.6, 1.4, 'titanium_cracked')
        mb.add_segment('shards', (math.cos(a + 0.36) * 35.0, 26.5, math.sin(a + 0.36) * 35.0),
                       (math.cos(a + 0.42) * 39.2, 37.5, math.sin(a + 0.42) * 39.2), 1.9, 1.1, 'copper_oxidized')
        # Hanging internal fleshy curtain connecting petal bases inside crater
        am = a + math.pi / 6.0
        mb.add_cube('cocoon', (math.cos(am) * 19.5, 22.0, math.sin(am) * 19.5), (9.5, 8.2, 2.0), 'flesh_raw',
                    rot=(18, -math.degrees(am) + 90, 0))
        mb.add_cube('cocoon', (math.cos(am) * 22.8, 30.5, math.sin(am) * 22.8), (8.6, 6.2, 1.5), 'flesh_membrane',
                    rot=(-14, -math.degrees(am) + 90, 0))
        # Collapsed titanium wall slab shards around 5x5 perimeter
        mb.add_cube('pedestal', (math.cos(am) * 33.5, 2.8, math.sin(am) * 33.5), (9.2, 4.4, 4.2), 'titanium_corroded',
                    rot=(12, -math.degrees(am) + 90, -14))
        mb.add_cube('pedestal', (math.cos(am) * 26.5, 6.2, math.sin(am) * 26.5), (6.5, 4.2, 4.5), 'flesh_deep',
                    rot=(-8, -math.degrees(am) + 90, 10))
    # Swirling inner crimson nerve cables linking cocoon throat up to rising bio-resonator
    for i in range(8):
        a = i * math.pi * 0.25 + 0.20
        mb.add_chain('crystal', [
            (math.cos(a) * 18.0, 24.0, math.sin(a) * 18.0),
            (math.cos(a + 0.16) * 14.5, 36.0, math.sin(a + 0.16) * 14.5),
            (math.cos(a) * 7.5, 48.0, math.sin(a) * 7.5),
        ], 1.7, 0.95, 'nerve_glow_crimson' if i % 2 else 'nerve_glow_magenta', overlap=0.7)
    # Rising deep blister pods ringing the crater floor
    for i in range(12):
        a = i * math.pi / 6.0 + 0.26
        rr = 28.0 + (i % 2) * 5.2
        mb.add_cube('spore_sacs', (math.cos(a) * rr, 4.2 + (i % 2) * 1.8, math.sin(a) * rr),
                    (4.4, 3.8, 4.2), 'flesh_raw' if i % 3 == 0 else ('tumor_amber' if i % 3 == 1 else 'spore_sac_crimson'),
                    rot=(i * 19 % 35 - 17, i * 31 % 90, 12))
    # Massive bone-studded lower carapace & secondary creeping claws pushing T4 -> ~445 cubes
    for i in range(12):
        a = i * math.pi / 6.0 + 0.14
        rr = 24.5 + (i % 3) * 4.5
        mb.add_segment('cocoon', (math.cos(a) * (rr - 3.5), 11.0 + (i % 2) * 5.0, math.sin(a) * (rr - 3.5)),
                       (math.cos(a) * (rr + 4.8), 21.0 + (i % 3) * 4.0, math.sin(a) * (rr + 4.8)), 2.2, 1.5, 'bone_ivory')
        mb.add_cube('pedestal', (math.cos(a) * (rr + 2.0), 4.6 + (i % 2) * 1.4, math.sin(a) * (rr + 2.0)),
                    (5.6, 3.6, 4.2), 'chitin_dark' if i % 2 else 'flesh_deep', rot=(10, -math.degrees(a) + 90, -10))
        if i % 2 == 0:
            mb.add_segment('shards', (math.cos(a) * 14.0, 26.0, math.sin(a) * 14.0),
                           (math.cos(a) * 26.0, 42.0, math.sin(a) * 26.0), 1.8, 1.2, 'titanium_cracked')
        else:
            mb.add_cube('spore_sacs', (math.cos(a) * (rr - 2.0), 14.5 + (i % 2) * 4.0, math.sin(a) * (rr - 2.0)),
                        (3.6, 3.2, 3.4), 'spore_sac_amber', rot=(12, i * 25, -8))
    # Additional gnarled mid-ring tendrils spiraling upward around bio-resonator
    for i in range(6):
        a = i * math.pi / 3.0 + 0.35
        mb.add_chain('tendrils', [
            (math.cos(a) * 24.0, 14.0, math.sin(a) * 24.0),
            (math.cos(a + 0.25) * 20.5, 29.0, math.sin(a + 0.25) * 20.5),
            (math.cos(a + 0.42) * 14.0, 43.0, math.sin(a + 0.42) * 14.0),
        ], 2.4, 1.15, 'tendon_rope', overlap=0.7)
    # Swollen glowing amber/crimson TUMOR clusters bursting around base & cocoon rim!
    for i in range(10):
        a = i * math.pi * 0.2 + 0.1
        rr = 20.5 + (i % 3) * 4.2
        yy = 9.0 + (i % 3) * 5.2
        mat = 'tumor_amber' if i % 2 == 0 else 'spore_sac_crimson'
        add_spore_sac(mb, 'spore_sacs', (math.cos(a) * rr, yy, math.sin(a) * rr), 3.8 + (i % 2) * 0.8,
                      mat_outer=mat, mat_cap='flesh_deep')
    # Upper rim pustules
    for i in range(6):
        a = i * math.pi / 3.0 + 0.52
        add_spore_sac(mb, 'spore_sacs', (math.cos(a) * 21.5, 34.0 + (i % 2) * 3.5, math.sin(a) * 21.5),
                      3.2, mat_outer='spore_sac_amber' if i % 2 else 'spore_sac_crimson')

    # Rising HELICAL BIO-RESONATOR spire + pulsing heart core emerging from open cocoon!
    mb.add_cube('crystal', (0, 52.0, 0), (11.2, 16.5, 11.2), 'heart_crimson', rot=(0, 45, 0))
    mb.add_cube('crystal', (0, 52.0, 0), (8.6, 22.0, 8.6), 'resonator_glow', rot=(5, 15, -5))
    mb.add_cube('crystal', (0, 64.5, 0), (5.8, 12.0, 5.8), 'crystal_infected_glow', rot=(0, 45, 0))
    mb.add_cube('crystal', (0, 72.5, 0), (3.4, 9.0, 3.4), 'nerve_glow_magenta', rot=(0, 0, 0))
    mb.add_cube('crystal', (0, 39.5, 0), (8.4, 10.5, 8.4), 'flesh_raw', rot=(0, 25, 0))
    # Twin helical nerve spirals ascending around the bio-resonator
    for strand in range(2):
        pts = []
        for s in range(9):
            t = s / 8.0
            ang = strand * math.pi + t * math.pi * 2.4
            rr = 10.5 - t * 4.5
            pts.append((math.cos(ang) * rr, 33.0 + t * 38.0, math.sin(ang) * rr))
        mb.add_chain('crystal', pts, 1.85, 0.95,
                     mat_fn=lambda k, t, st=strand: 'nerve_glow_magenta' if st == 0 else 'nerve_glow_crimson', overlap=0.7)
    # Orbiting shards + 3 rings rising up the resonator
    for i in range(10):
        a = i * math.pi * 0.2
        mb.add_cube('crystal_shards', (math.cos(a) * 15.5, 50.0 + math.sin(i * 1.4) * 7.5, math.sin(a) * 15.5),
                    (1.7, 5.4, 1.7), 'bone_ivory' if i % 3 == 0 else 'resonator_glow',
                    rot=(math.sin(a) * 32, math.degrees(a), -math.cos(a) * 28))
    mb.add_ring('ring_inner', (0, 52.0, 0), radius=12.8, thickness=1.3, height=1.7, segs=12,
                mat_fn=lambda i, t: 'nerve_glow_magenta' if i % 2 == 0 else 'chitin_dark', tilt=(28, 0, -18))
    mb.add_ring('ring_outer', (0, 52.0, 0), radius=18.2, thickness=1.25, height=1.7, segs=16,
                mat_fn=lambda i, t: 'bone_ivory' if i % 4 == 0 else 'nerve_glow_crimson', tilt=(-24, 22, 22))
    mb.add_ring('ring_apex', (0, 74.0, 0), radius=9.5, thickness=1.15, height=1.45, segs=12,
                mat_fn=lambda i, t: 'resonator_glow' if i % 2 == 0 else 'bone_ivory', tilt=(0, 0, 0))
    return mb


# ---------------------------------------------------------------------------
# T5: 5x5 (~520 cubes) — PROTOMIND LEVIATHAN
#   Beating multi-chamber brain-heart crowned by cathedral bone arches,
#   sprawling 5x5 root tendrils, glowing nerve bundles, tumor clusters!
# ---------------------------------------------------------------------------

def build_t5():
    mb = ModelBuilder('geometry.basenexus.infected_core_t5', tex_w=512, tex_h=512, vbounds=(7.2, 7.8, 3.6))
    mb.add_bone('root', pivot=(0, 0, 0))
    mb.add_bone('pedestal', parent='root', pivot=(0, 0, 0))
    mb.add_bone('tendrils', parent='root', pivot=(0, 14, 0))
    mb.add_bone('bone_crown', parent='root', pivot=(0, 30, 0))
    mb.add_bone('nerves', parent='root', pivot=(0, 40, 0))
    mb.add_bone('spore_sacs', parent='root', pivot=(0, 20, 0))
    mb.add_bone('crystal', parent='root', pivot=(0, 62.0, 0))
    mb.add_bone('crystal_shards', parent='root', pivot=(0, 62.0, 0))
    mb.add_bone('ring_inner', parent='root', pivot=(0, 62.0, 0))
    mb.add_bone('ring_outer', parent='root', pivot=(0, 62.0, 0))
    mb.add_bone('ring_apex', parent='root', pivot=(0, 92.0, 0))

    # 1. Massive 5x5 subterranean bio-foundation mound (-40..+40 px)
    mb.add_cube('pedestal', (0, 2.4, 0), (58.0, 4.8, 58.0), 'mycelium_dark')
    mb.add_cube('pedestal', (0, 4.2, 0), (48.0, 6.0, 48.0), 'chitin_dark', rot=(0, 45, 0))
    mb.add_cube('pedestal', (0, 8.2, 0), (36.0, 6.2, 36.0), 'flesh_deep', rot=(0, 16, 0))
    mb.add_cube('pedestal', (0, 12.6, 0), (26.0, 6.0, 26.0), 'flesh_raw', rot=(0, 38, 0))
    mb.add_cube('pedestal', (0, 18.0, 0), (19.0, 7.5, 19.0), 'flesh_deep', rot=(0, 8, 0))
    mb.add_cube('pedestal', (0, 25.0, 0), (15.5, 9.0, 15.5), 'brain_sulcus', rot=(0, 45, 0))
    # Fractured chitin perimeter buttresses
    for i in range(8):
        a = i * math.pi * 0.25
        rr = 31.0 if i % 2 else 28.5
        mb.add_cube('pedestal', (math.cos(a) * rr, 3.0, math.sin(a) * rr), (11.5, 5.8, 6.8),
                    'chitin_ridge' if i % 2 == 0 else 'chitin_dark',
                    rot=(math.sin(a) * 14, -math.degrees(a) + 90, -math.cos(a) * 14))
    # Heavy glowing floor rift rings
    for i in range(8):
        a = i * math.pi * 0.25 + 0.39
        mb.add_cube('pedestal', (math.cos(a) * 20.5, 5.6, math.sin(a) * 20.5), (6.5, 1.8, 3.2), 'mycelium_vein',
                    rot=(0, -math.degrees(a) + 90, 0))
    add_cardinal_ports(mb, radius_px=40.0, y_px=10.0, size_scale=1.35, corrupted=True)

    # 2. 8 sprawling gnarled 5x5 ROOT TENDRILS gripping all 4 corners & edges!
    for i in range(8):
        a = i * math.pi * 0.25
        diag = (i % 2 == 1)
        r_tip = 38.5 if diag else 35.5
        sw = 0.24 if i % 2 == 0 else -0.24
        pts = [
            (math.cos(a) * 13.0, 22.0 if diag else 17.5, math.sin(a) * 13.0),
            (math.cos(a + sw) * 21.0, 18.5 if diag else 14.5, math.sin(a + sw) * 21.0),
            (math.cos(a - sw * 0.5) * 28.0, 11.5 if diag else 9.0, math.sin(a - sw * 0.5) * 28.0),
            (math.cos(a + sw * 0.3) * 34.5, 5.0, math.sin(a + sw * 0.3) * 34.5),
            (math.cos(a) * r_tip, 1.2, math.sin(a) * r_tip),
        ]
        mb.add_chain('tendrils', pts, 5.2 if diag else 4.2, 2.2,
                     mat_fn=lambda k, t, diag=diag: 'chitin_dark' if k == 0 else ('tendon_rope' if k % 2 else 'flesh_raw'),
                     d_ratio=0.84, overlap=1.3)
        # Dual bone talons clawing into the 5x5 floor
        tx, tz = math.cos(a) * r_tip, math.sin(a) * r_tip
        for side in (-0.28, 0.28):
            mb.add_segment('tendrils', (tx, 2.2, tz),
                           (math.cos(a + side) * (r_tip + 3.6), 0.35, math.sin(a + side) * (r_tip + 3.6)),
                           1.9, 1.5, 'bone_ivory')
        # Secondary curling whip tendril branching upward off mid-root
        mid = pts[1]
        mb.add_chain('tendrils', [
            mid,
            (math.cos(a + sw * 1.6) * 27.0, mid[1] + 9.5, math.sin(a + sw * 1.6) * 27.0),
            (math.cos(a + sw * 1.2) * 29.5, mid[1] + 20.0, math.sin(a + sw * 1.2) * 29.5),
        ], 2.5, 1.1, mat_fn=lambda k, t: 'flesh_raw' if k == 0 else 'nerve_glow_crimson', overlap=0.9)

    # 3. 4 monumental CATHEDRAL BONE ARCHES crowning the Protomind Leviathan!
    for i in range(4):
        a = i * math.pi * 0.5 + math.pi * 0.25
        pts = [
            (math.cos(a) * 22.0, 14.0, math.sin(a) * 22.0),
            (math.cos(a) * 32.5, 29.0, math.sin(a) * 32.5),
            (math.cos(a) * 35.5, 48.0, math.sin(a) * 35.5),
            (math.cos(a) * 30.0, 67.5, math.sin(a) * 30.0),
            (math.cos(a) * 20.5, 82.0, math.sin(a) * 20.5),
            (math.cos(a) * 10.5, 92.0, math.sin(a) * 10.5),
        ]
        mb.add_chain('bone_crown', pts, 5.4, 2.0,
                     mat_fn=lambda k, t: 'chitin_dark' if k == 0 else ('bone_ivory' if k < 4 else 'bone_charred'),
                     d_ratio=0.72, overlap=1.6)
        # Sweeping dorsal ivory horn spikes along the arch exterior!
        for idx, mult in ((1, 1.24), (2, 1.26), (3, 1.24), (4, 1.22)):
            p_base = pts[idx]
            p_tip = (p_base[0] * mult, p_base[1] + 6.5, p_base[2] * mult)
            mb.add_segment('bone_crown', p_base, p_tip, 2.6 - idx * 0.3, 1.9 - idx * 0.2, 'bone_ivory')
        # Secondary inner bone rib framing the lower throat
        in_pts = [
            (math.cos(a + 0.14) * 18.0, 22.0, math.sin(a + 0.14) * 18.0),
            (math.cos(a + 0.18) * 26.5, 39.0, math.sin(a + 0.18) * 26.5),
            (math.cos(a + 0.08) * 21.5, 56.0, math.sin(a + 0.08) * 21.5),
        ]
        mb.add_chain('bone_crown', in_pts, 3.0, 1.5, 'chitin_ridge', d_ratio=0.75, overlap=1.0)
    # 4 cardinal crown tusks curling upward around the base of the brain-heart
    for i in range(4):
        a = i * math.pi * 0.5
        mb.add_chain('bone_crown', [
            (math.cos(a) * 19.5, 18.0, math.sin(a) * 19.5),
            (math.cos(a) * 27.0, 34.0, math.sin(a) * 27.0),
            (math.cos(a) * 22.0, 48.0, math.sin(a) * 22.0),
        ], 3.4, 1.3, mat_fn=lambda k, t: 'chitin_dark' if k == 0 else 'bone_ivory', d_ratio=0.78, overlap=1.1)

    # 3b. Massive cathedral armor layering, flesh carapace, gnarled secondary roots,
    #     skull-crown ribs & dense dorsal spikes (+194 cubes -> ~520 cubes!)
    for i in range(4):
        a = i * math.pi * 0.5 + math.pi * 0.25
        # Flanking buttress bone arches framing each main cathedral arch
        for sgn in (-0.16, 0.16):
            sa = a + sgn
            f_pts = [
                (math.cos(sa) * 24.5, 11.5, math.sin(sa) * 24.5),
                (math.cos(sa) * 33.8, 26.0, math.sin(sa) * 33.8),
                (math.cos(sa) * 36.2, 45.0, math.sin(sa) * 36.2),
                (math.cos(sa) * 30.8, 63.0, math.sin(sa) * 30.8),
                (math.cos(sa) * 22.0, 77.5, math.sin(sa) * 22.0),
            ]
            mb.add_chain('bone_crown', f_pts, 4.0, 1.9,
                         mat_fn=lambda k, t: 'chitin_dark' if k % 2 == 0 else 'bone_charred', d_ratio=0.72, overlap=1.3)
        # Crown cathedral pinnacle ribs arching across the top between adjacent arches
        an = a + math.pi * 0.5
        am = a + math.pi * 0.25
        mb.add_chain('bone_crown', [
            (math.cos(a) * 20.5, 81.5, math.sin(a) * 20.5),
            (math.cos(am) * 24.5, 85.0, math.sin(am) * 24.5),
            (math.cos(an) * 20.5, 81.5, math.sin(an) * 20.5),
        ], 2.8, 2.2, 'bone_ivory', d_ratio=0.76, overlap=0.9)
        # Draped lower throne flesh membranes connecting diagonal arches to cardinal tusks
        mb.add_cube('pedestal', (math.cos(am) * 21.5, 22.0, math.sin(am) * 21.5), (12.0, 10.5, 2.8), 'flesh_deep',
                    rot=(14, -math.degrees(am) + 90, 0))
        mb.add_cube('pedestal', (math.cos(am) * 24.0, 32.5, math.sin(am) * 24.0), (10.2, 8.2, 2.2), 'flesh_raw',
                    rot=(-10, -math.degrees(am) + 90, 0))
        # Outer diagonal chitin buttress wall slabs + bone ribs hugging the 5x5 foundation
        mb.add_cube('pedestal', (math.cos(a) * 28.5, 9.5, math.sin(a) * 28.5), (11.5, 11.0, 4.6), 'chitin_dark',
                    rot=(math.sin(a) * 16, -math.degrees(a) + 90, -math.cos(a) * 16))
        mb.add_segment('bone_crown', (math.cos(a) * 32.5, 11.0, math.sin(a) * 32.5),
                       (math.cos(a) * 39.2, 22.0, math.sin(a) * 39.2), 2.8, 2.2, 'bone_ivory')
        # Outer creeping 5x5 secondary root whips reaching full corner bounds (±39 px)
        for sgn in (-0.19, 0.19):
            ra = a + sgn
            mb.add_chain('tendrils', [
                (math.cos(ra) * 19.5, 10.5, math.sin(ra) * 19.5),
                (math.cos(ra) * 28.5, 6.2, math.sin(ra) * 28.5),
                (math.cos(ra) * 36.8, 1.4, math.sin(ra) * 36.8),
            ], 3.4, 1.45, mat_fn=lambda k, t: 'tendon_rope' if k == 0 else 'mycelium_dark', overlap=0.9)
    # Cardinal jagged lower chitin carapace fins & glowing spinal ganglia clusters
    for i in range(8):
        a = i * math.pi * 0.25
        rr = 26.5 if i % 2 == 0 else 30.5
        mb.add_cube('pedestal', (math.cos(a) * rr, 4.8, math.sin(a) * rr), (7.6, 4.2, 5.2),
                    'flesh_raw' if i % 2 == 0 else 'chitin_ridge', rot=(8, -math.degrees(a) + 90, -6))
        mb.add_cube('spore_sacs', (math.cos(a) * (rr + 4.8), 2.6, math.sin(a) * (rr + 4.8)),
                    (4.4, 3.4, 4.2), 'spore_sac_crimson' if i % 2 else 'spore_sac_amber', rot=(14, i * 27, -12))
    # Deeply folded sculpted extra cerebral gyri + pulsing brainstem ventricles on Protomind!
    for side in (-1, 1):
        for k, (dy, dz, mat) in enumerate((
            (5.5, -5.8, 'brain_lobe'), (8.5, -1.5, 'brain_lobe'), (6.8, 4.2, 'brain_sulcus'),
            (-1.8, -6.5, 'brain_lobe'), (-2.5, 6.0, 'brain_lobe'), (2.0, 0.0, 'nerve_glow_magenta'),
            (10.8, 2.0, 'brain_lobe'), (-5.5, 0.0, 'heart_crimson'),
        )):
            mb.add_cube('crystal', (side * (9.2 if k % 2 == 0 else 6.8), 62.5 + dy, dz),
                        (4.8, 4.2, 6.2), mat, rot=(k * 19 % 40 - 20, side * 12, side * -15))
    # Sweeping lower arterial heart hoses feeding directly up into the Protomind ventricles!
    for i in range(8):
        a = i * math.pi * 0.25 + 0.19
        mb.add_chain('nerves', [
            (math.cos(a) * 14.0, 22.0, math.sin(a) * 14.0),
            (math.cos(a) * 12.2, 37.5, math.sin(a) * 12.2),
            (math.cos(a) * 8.2, 50.0, math.sin(a) * 8.2),
        ], 2.1, 1.3, 'heart_crimson' if i % 2 else 'mycelium_vein', overlap=0.7)
    # Final apex leviathan detail pass: massive 5x5 outer chitin claws, sculpted jaw tusks,
    # secondary synaptic bridge rings & deep Protomind neural corona (+74 cubes -> ~520!)
    for i in range(8):
        a = i * math.pi * 0.25 + 0.08
        # Sweeping lower jaw-tusk bone buttresses gripping outward toward 5x5 border
        mb.add_chain('bone_crown', [
            (math.cos(a) * 16.5, 16.0, math.sin(a) * 16.5),
            (math.cos(a) * 24.5, 24.0, math.sin(a) * 24.5),
            (math.cos(a) * 32.0, 15.5, math.sin(a) * 32.0),
        ], 3.2, 1.8, 'bone_ivory' if i % 2 else 'chitin_ridge', d_ratio=0.76, overlap=0.9)
        # Crown cathedral pinnacle spire spikes towering over Protomind
        mb.add_segment('bone_crown', (math.cos(a) * 18.0, 79.0, math.sin(a) * 18.0),
                       (math.cos(a) * 22.8, 94.5, math.sin(a) * 22.8), 2.1, 1.6, 'bone_ivory')
        # Outer pulsing floor spore eggs nestled inside claw hollows
        mb.add_cube('spore_sacs', (math.cos(a) * 33.8, 3.8, math.sin(a) * 33.8), (4.6, 3.8, 4.4),
                    'tumor_amber' if i % 2 else 'spore_sac_crimson', rot=(10, -math.degrees(a), -8))
        mb.add_cube('pedestal', (math.cos(a) * 34.5, 1.4, math.sin(a) * 34.5), (6.4, 2.2, 5.2),
                    'chitin_dark', rot=(0, -math.degrees(a) + 90, 0))
    # Sculpted secondary cerebral crest plates & dangling synaptic filaments below Protomind!
    for i in range(8):
        a = i * math.pi * 0.25 + 0.39
        mb.add_chain('nerves', [
            (math.cos(a) * 10.5, 58.0, math.sin(a) * 10.5),
            (math.cos(a) * 13.8, 46.5, math.sin(a) * 13.8),
            (math.cos(a) * 11.2, 34.0, math.sin(a) * 11.2),
        ], 1.5, 0.85, 'nerve_glow_magenta' if i % 2 else 'nerve_glow_crimson', overlap=0.6)
        mb.add_cube('crystal', (math.cos(a) * 9.8, 69.5 + (i % 2) * 3.0, math.sin(a) * 9.8),
                    (3.4, 3.0, 3.8), 'brain_lobe' if i % 2 else 'brain_sulcus', rot=(14, -math.degrees(a), -12))
    # Outer halo crown bone teeth
    for i in range(8):
        a = i * math.pi * 0.25
        mb.add_segment('ring_apex', (math.cos(a) * 12.0, 92.0, math.sin(a) * 12.0),
                       (math.cos(a) * 15.2, 99.5, math.sin(a) * 15.2), 1.6, 1.2, 'bone_ivory')
    # 4. BEATING MULTI-CHAMBER BRAIN-HEART (Protomind centerpiece!)
    # Central glowing arterial heart ventricle
    mb.add_cube('crystal', (0, 56.0, 0), (13.0, 16.0, 13.0), 'heart_crimson', rot=(0, 45, 0))
    mb.add_cube('crystal', (0, 56.0, 0), (10.5, 18.5, 10.5), 'heart_glow', rot=(8, 12, -6))
    # Left & Right sculpted cerebral brain hemispheres (folded lobes + dark sulcus grooves!)
    for side in (-1, 1):
        bx = side * 7.6
        mb.add_cube('crystal', (bx, 63.5, 0.0), (11.5, 12.2, 16.8), 'brain_lobe', rot=(0, side * 8, side * -12))
        mb.add_cube('crystal', (bx + side * 2.2, 62.0, -3.5), (9.2, 9.6, 10.0), 'brain_lobe', rot=(12, side * 14, side * -18))
        mb.add_cube('crystal', (bx + side * 2.2, 62.8, 3.8), (8.8, 9.2, 9.8), 'brain_sulcus', rot=(-10, side * -12, side * -16))
        mb.add_cube('crystal', (bx * 0.72, 69.5, -1.2), (9.4, 7.6, 13.0), 'brain_lobe', rot=(6, side * 6, side * -8))
        mb.add_cube('crystal', (bx * 0.85, 67.2, 5.2), (7.6, 6.8, 8.2), 'nerve_glow_magenta', rot=(-12, 0, side * -14))
        # Temporal glowing fissure ridges across brain exterior
        for k, (dy, dz) in enumerate(((2.5, -4.5), (0.0, 0.5), (3.0, 4.5), (-3.0, -1.0))):
            mb.add_cube('crystal', (bx + side * 5.8, 63.5 + dy, dz), (2.2, 2.8, 6.8),
                        'nerve_glow_magenta' if k % 2 == 0 else 'brain_sulcus', rot=(k * 18, 0, side * -14))
    # Central corpus callosum crest + prefrontal glowing eye/core organ
    mb.add_cube('crystal', (0, 66.5, 0), (6.8, 12.0, 15.2), 'brain_sulcus', rot=(4, 0, 0))
    mb.add_cube('crystal', (0, 62.5, -9.2), (6.4, 7.4, 4.2), 'heart_glow', rot=(12, 45, 0))
    mb.add_cube('crystal', (0, 62.5, 9.2), (6.4, 7.4, 4.2), 'heart_glow', rot=(-12, 45, 0))
    # Lower brainstem & dangling spinal ganglia connecting heart to fleshy pedestal
    for k in range(5):
        y = 46.5 - k * 5.0
        w = 7.2 - k * 0.5
        mb.add_cube('crystal', (math.sin(k * 0.9) * 1.4, y, math.cos(k * 0.9) * 1.2), (w, 4.6, w),
                    'flesh_raw' if k % 2 else 'brain_sulcus', rot=(0, k * 25, 0))
    # Twin upper neural crown horns rising toward apex halo
    for side in (-1, 1):
        mb.add_chain('crystal', [(side * 5.5, 71.0, 0), (side * 8.2, 80.5, 0), (side * 4.5, 89.5, 0)],
                     3.0, 1.3, 'nerve_glow_magenta', overlap=0.9)

    # 5. Glowing MAGENTA-CRIMSON NERVE BUNDLES arcing from bone arches into the Protomind!
    for i in range(8):
        a = i * math.pi * 0.25 + 0.39
        diag = (i % 2 == 1)
        pts = [
            (math.cos(a) * 21.0, 18.0, math.sin(a) * 21.0),
            (math.cos(a) * 26.5, 34.0, math.sin(a) * 26.5),
            (math.cos(a + 0.14) * 24.0, 50.0, math.sin(a + 0.14) * 24.0),
            (math.cos(a + 0.06) * 13.5, 61.5, math.sin(a + 0.06) * 13.5),
        ]
        mb.add_chain('nerves', pts, 1.9, 1.05,
                     mat_fn=lambda k, t, diag=diag: 'nerve_glow_magenta' if diag else 'nerve_glow_crimson', overlap=0.7)
        # Upper synapse bridge from bone arch down into brain crown
        if diag:
            mb.add_chain('nerves', [
                (math.cos(a) * 20.5, 81.0, math.sin(a) * 20.5),
                (math.cos(a) * 14.5, 75.5, math.sin(a) * 14.5),
                (math.cos(a) * 7.8, 69.5, math.sin(a) * 7.8),
            ], 1.5, 0.9, 'nerve_glow_magenta', overlap=0.6)

    # 6. Pulsing tumor clusters & hanging spore sacs around lower throat & arch hubs
    for i in range(8):
        a = i * math.pi * 0.25
        add_spore_sac(mb, 'spore_sacs', (math.cos(a) * 23.0, 13.0 + (i % 2) * 4.5, math.sin(a) * 23.0),
                      4.2 if i % 2 == 0 else 3.6,
                      mat_outer='spore_sac_amber' if i % 2 == 0 else 'spore_sac_crimson',
                      stem_to=(math.cos(a) * 16.5, 7.5, math.sin(a) * 16.5))
    # Hanging brood sacs suspended from bone arches!
    for i in range(4):
        a = i * math.pi * 0.5 + math.pi * 0.25
        add_spore_sac(mb, 'spore_sacs', (math.cos(a) * 26.0, 56.0, math.sin(a) * 26.0),
                      3.3, mat_outer='tumor_amber' if i % 2 else 'spore_sac_crimson',
                      stem_to=(math.cos(a) * 29.0, 66.0, math.sin(a) * 29.0))

    # 7. Dual floating synaptic halo rings + apex crown + orbiting neural bone shards
    mb.add_ring('ring_inner', (0, 62.0, 0), radius=17.5, thickness=1.45, height=1.8, segs=12,
                mat_fn=lambda i, t: 'nerve_glow_magenta' if i % 2 == 0 else 'chitin_dark', tilt=(24, 0, -18))
    mb.add_ring('ring_outer', (0, 62.0, 0), radius=24.2, thickness=1.35, height=1.8, segs=16,
                mat_fn=lambda i, t: 'bone_ivory' if i % 4 == 0 else 'nerve_glow_crimson', tilt=(-22, 20, 20))
    mb.add_ring('ring_apex', (0, 92.0, 0), radius=12.0, thickness=1.55, height=1.9, segs=12,
                mat_fn=lambda i, t: 'bone_ivory' if i % 3 == 0 else 'nerve_glow_magenta', tilt=(0, 0, 0))
    for i in range(12):
        a = i * math.pi / 6.0
        rr = 19.5 + (i % 3) * 3.0
        mb.add_cube('crystal_shards', (math.cos(a) * rr, 62.0 + math.sin(i * 1.5) * 9.5, math.sin(a) * rr),
                    (1.7, 5.8, 1.7), 'bone_ivory' if i % 3 == 0 else ('nerve_glow_magenta' if i % 3 == 1 else 'heart_glow'),
                    rot=(math.sin(a) * 30, math.degrees(a), -math.cos(a) * 26))
    return mb


# ---------------------------------------------------------------------------
# Organic breathing & pulsing animation generator (all 3 required clips!)
# ---------------------------------------------------------------------------

def write_infected_anim(tier, anim_path):
    """Create GeckoLib 4.9.6 animations with double-heartbeat crystal pulse, breathing sacs & arches."""
    prefix = f"animation.infected_core_t{tier}"
    amp = 0.8 + tier * 0.25

    def make_clip(length, spin_dir, beat_amp, sway_deg, rot_y_max):
        bones = {
            'crystal': {
                'position': {
                    '0.0': [0, 0, 0],
                    f'{length * 0.18:.2f}': [0, round(beat_amp, 2), 0],
                    f'{length * 0.30:.2f}': [0, round(beat_amp * 0.2, 2), 0],
                    f'{length * 0.42:.2f}': [0, round(beat_amp * 1.15, 2), 0],
                    f'{length * 0.72:.2f}': [0, round(-beat_amp * 0.3, 2), 0],
                    f'{length:.2f}': [0, 0, 0],
                },
                'rotation': {
                    '0.0': [0, 0, 0],
                    f'{length * 0.5:.2f}': [round(sway_deg, 1), round(rot_y_max * 0.5 * spin_dir, 1), round(-sway_deg * 0.7, 1)],
                    f'{length:.2f}': [0, round(rot_y_max * spin_dir, 1), 0],
                },
            },
            'crystal_shards': {
                'rotation': {
                    '0.0': [0, 0, 0],
                    f'{length:.2f}': [0, round(-360 * spin_dir, 1), 0],
                }
            },
            'ring_inner': {
                'rotation': {
                    '0.0': [12, 0, -8],
                    f'{length * 0.5:.2f}': [12 + sway_deg * 2.0, round(180 * spin_dir, 1), -8 - sway_deg],
                    f'{length:.2f}': [12, round(360 * spin_dir, 1), -8],
                }
            },
        }
        if tier >= 2:
            bones['ring_outer'] = {
                'rotation': {
                    '0.0': [-14, 0, 10],
                    f'{length * 0.5:.2f}': [-14 - sway_deg, round(-180 * spin_dir, 1), 10 + sway_deg],
                    f'{length:.2f}': [-14, round(-360 * spin_dir, 1), 10],
                }
            }
        if tier in (2, 4, 5):
            bones['tendrils'] = {
                'rotation': {
                    '0.0': [0, 0, 0],
                    f'{length * 0.5:.2f}': [round(sway_deg * 0.35, 2), 0, round(-sway_deg * 0.35, 2)],
                    f'{length:.2f}': [0, 0, 0],
                }
            }
        if tier >= 1:
            bones['spore_sacs'] = {
                'position': {
                    '0.0': [0, 0, 0],
                    f'{length * 0.25:.2f}': [0, round(beat_amp * 0.55, 2), 0],
                    f'{length * 0.6:.2f}': [0, round(-beat_amp * 0.4, 2), 0],
                    f'{length:.2f}': [0, 0, 0],
                },
                'scale': {
                    '0.0': [1.0, 1.0, 1.0],
                    f'{length * 0.22:.2f}': [round(1.0 + 0.045 * amp * 0.6, 3), round(1.0 - 0.025 * amp * 0.5, 3), round(1.0 + 0.045 * amp * 0.6, 3)],
                    f'{length * 0.55:.2f}': [1.0, round(1.0 + 0.03 * amp * 0.5, 3), 1.0],
                    f'{length:.2f}': [1.0, 1.0, 1.0],
                },
            }
        if tier == 3:
            bones['ribs'] = {
                'scale': {
                    '0.0': [1.0, 1.0, 1.0],
                    f'{length * 0.45:.2f}': [1.035, 1.01, 1.035],
                    f'{length:.2f}': [1.0, 1.0, 1.0],
                }
            }
        if tier >= 4:
            bones['ring_apex'] = {
                'rotation': {
                    '0.0': [0, 0, 0],
                    f'{length:.2f}': [0, round(360 * spin_dir, 1), 0],
                },
                'position': {
                    '0.0': [0, 0, 0],
                    f'{length * 0.5:.2f}': [0, round(beat_amp * 0.9, 2), 0],
                    f'{length:.2f}': [0, 0, 0],
                },
            }
        if tier == 5:
            bones['bone_crown'] = {
                'scale': {
                    '0.0': [1.0, 1.0, 1.0],
                    f'{length * 0.42:.2f}': [1.028, 1.015, 1.028],
                    f'{length:.2f}': [1.0, 1.0, 1.0],
                }
            }
            bones['nerves'] = {
                'rotation': {
                    '0.0': [0, 0, 0],
                    f'{length * 0.5:.2f}': [round(sway_deg * 0.3, 2), 0, round(sway_deg * 0.3, 2)],
                    f'{length:.2f}': [0, 0, 0],
                }
            }
        return {'loop': True, 'animation_length': length, 'bones': bones}

    data = {
        'format_version': '1.8.0',
        'animations': {
            f'{prefix}.idle': make_clip(6.0, 1, 0.7 + tier * 0.14, 3.5, 18.0 if tier >= 4 else 360.0),
            f'{prefix}.sd_spinup': make_clip(1.6, 1, 1.6 + tier * 0.25, 8.0, 360.0),
            f'{prefix}.sd_critical': make_clip(0.8, -1, 2.2 + tier * 0.35, 12.0, 360.0),
        },
    }
    os.makedirs(os.path.dirname(anim_path), exist_ok=True)
    with open(anim_path, 'w', encoding='utf-8') as f:
        json.dump(data, f, indent=2)


# ---------------------------------------------------------------------------
# Main build + Cycles contact sheet render
# ---------------------------------------------------------------------------

def main():
    os.makedirs(PANEL_DIR, exist_ok=True)
    os.makedirs(BRAIN_DIR, exist_ok=True)

    builders = [
        (0, build_t0(), 1, (2.2, -2.5, 1.85), (0.0, 0.0, 0.85), 'T0 CRACKED FRAME | 1X1'),
        (1, build_t1(), 3, (3.8, -4.2, 2.8), (0.0, 0.0, 1.35), 'T1 FLESHY PILLAR | 3X3'),
        (2, build_t2(), 3, (4.4, -4.9, 3.2), (0.0, 0.0, 1.65), 'T2 SPORE NEST | 3X3'),
        (3, build_t3(), 3, (5.2, -5.8, 3.9), (0.0, 0.0, 2.15), 'T3 BONE RIBCAGE | 3X3'),
        (4, build_t4(), 5, (7.0, -7.8, 5.2), (0.0, 0.0, 2.70), 'T4 RUPTURED COCOON | 5X5'),
        (5, build_t5(), 5, (8.6, -9.6, 6.2), (0.0, 0.0, 3.25), 'T5 PROTOMIND | 5X5'),
    ]

    stats = []
    panels = []
    for tier, mb, fp, cam, tgt, lbl in builders:
        geo_p = os.path.join(GEO_DIR, f'infected_core_t{tier}.geo.json')
        tex_p = os.path.join(TEX_DIR, f'infected_core_t{tier}.png')
        glow_p = os.path.join(TEX_DIR, f'infected_core_t{tier}_glowmask.png')
        anim_p = os.path.join(ANIM_DIR, f'infected_core_t{tier}.animation.json')

        st = bake_and_export(mb, geo_p, tex_p, glow_p, samples_ao=14)
        write_infected_anim(tier, anim_p)
        stats.append(st)

        panel_p = os.path.join(PANEL_DIR, f'infected_t{tier}.png')
        render_geo_panel(
            geo_p, tex_p, glow_p, panel_p,
            cam_pos=cam, target=tgt, res=(680, 580), samples=28,
            footprint_blocks=fp,
            accent_bg=(0.032, 0.024, 0.032),
            rim_col=(0.98, 0.22, 0.30) if tier < 5 else (0.98, 0.20, 0.62),
            key_col=(0.95, 0.94, 0.96),
            lens=42.0,
        )
        panels.append((panel_p, f"{lbl} ({st['cubes']}C)"))

    sheet_path = os.path.join(BRAIN_DIR, 'infected_t0_t5_evolution_sheet.png')
    compose_contact_sheet(
        panels, cols=3, rows=2,
        title='BASENEXUS V6  |  INFECTED CORE T0-T5 ORGANIC EVOLUTION',
        out_path=sheet_path,
        accent=(0.95, 0.20, 0.28, 1.0),
    )

    stats_path = os.path.join(SCRIPT_DIR, 'stats_infected.json')
    with open(stats_path, 'w', encoding='utf-8') as f:
        json.dump(stats, f, indent=2)
    print("\n=== INFECTED T0-T5 COMPLETE ===")
    for s in stats:
        print(s)


if __name__ == '__main__':
    main()
