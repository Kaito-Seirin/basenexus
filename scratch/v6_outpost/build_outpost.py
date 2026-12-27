"""
Builds Goal B assets for BaseNexus v6:
  1. outpost_node.geo.json            (3x3 Autonomous Outpost Crystal — Intact Cyan/Amber, ~240 cubes, 512)
  2. outpost_node_corrupted.geo.json  (3x3 Autonomous Outpost Crystal — Corrupted Crimson/Purple, ~245 cubes, 512)
  3. outpost_teleporter.geo.json      (Compact Outpost Teleporter Pad — Energy Ring Frame, ~92 cubes, 256)

Port bones shared cleanly with @java-core-grid (exact block-grid outer faces):
  Outpost Crystals (3x3 = 48x48 px, ±24 px = ±1.5 blocks):
    port_fe_n:   [0.0, 9.0, -24.0]  -> (0.0, 0.5625, -1.5)
    port_fe_s:   [0.0, 9.0,  24.0]  -> (0.0, 0.5625,  1.5)
    port_fe_e:   [24.0, 9.0,  0.0]  -> (1.5, 0.5625,  0.0)
    port_fe_w:   [-24.0, 9.0, 0.0]  -> (-1.5, 0.5625, 0.0)
    wire_anchor: [0.0, 56.0,  0.0]  -> (0.0, 3.5,     0.0)

  Outpost Teleporter Pad (40x40 px pad, ±20 px = ±1.25 blocks):
    port_fe_n:   [0.0, 3.0, -20.0]  -> (0.0, 0.1875, -1.25)
    port_fe_s:   [0.0, 3.0,  20.0]  -> (0.0, 0.1875,  1.25)
    port_fe_e:   [20.0, 3.0,  0.0]  -> (1.25, 0.1875, 0.0)
    port_fe_w:   [-20.0, 3.0, 0.0]  -> (-1.25, 0.1875, 0.0)
    wire_anchor: [0.0, 28.0,  0.0]  -> (0.0, 1.75,    0.0)

Run via:
  "C:\\Program Files\\Blender Foundation\\Blender 5.3\\blender.exe" --background --python scratch/v6_outpost/build_outpost.py
"""
import os
import sys
import json
import math

SCRIPT_DIR = os.path.dirname(os.path.abspath(__file__))
INFECTED_DIR = os.path.abspath(os.path.join(SCRIPT_DIR, '..', 'v6_infected'))
if INFECTED_DIR not in sys.path:
    sys.path.insert(0, INFECTED_DIR)

from gecko_bake import ModelBuilder, bake_and_export, render_geo_panel, compose_contact_sheet

ROOT = os.path.abspath(os.path.join(SCRIPT_DIR, '..', '..'))
GEO_DIR = os.path.join(ROOT, 'src', 'main', 'resources', 'assets', 'basenexus', 'geo', 'block')
TEX_DIR = os.path.join(ROOT, 'src', 'main', 'resources', 'assets', 'basenexus', 'textures', 'block')
ANIM_DIR = os.path.join(ROOT, 'src', 'main', 'resources', 'assets', 'basenexus', 'animations', 'block')
CONV_ID = 'b1c53108-b108-4123-8d08-9f44aaa6f0f7'
BRAIN_DIR = os.path.join(r'C:\Users\drago\.gemini\antigravity\brain', CONV_ID)
PANEL_DIR = os.path.join(SCRIPT_DIR, 'panels')


def add_port_bone(mb, name, pivot, axis, sign, corrupted=False, y_scale=1.0):
    """Create individual port bone centered EXACTLY on outer block-grid face + visible brass/LED collar."""
    px, py, pz = pivot
    mb.add_bone(name, parent='root', pivot=(px, py, pz))
    m_frame = 'corrupt_brass' if corrupted else 'outpost_brass'
    m_dark = 'corrupt_steel' if corrupted else 'outpost_steel_dark'
    m_led = 'corrupt_crimson_glow' if corrupted else 'outpost_cyan_glow'
    m_trim = 'corrupt_amber_fault' if corrupted else 'outpost_amber_glow'
    d = 3.0 * y_scale
    w = 7.4 * y_scale
    h = 7.2 * y_scale
    inward_cx = px - (sign * d * 0.5 if axis == 'x' else 0.0)
    inward_cz = pz - (sign * d * 0.5 if axis == 'z' else 0.0)
    if axis == 'z':
        mb.add_cube(name, (inward_cx, py, inward_cz), (w, h, d), m_frame)
        mb.add_cube(name, (inward_cx, py, pz - sign * (0.95 * y_scale)), (w * 0.68, h * 0.68, 1.56 * y_scale), m_dark)
        mb.add_cube(name, (inward_cx, py, pz - sign * (0.14 * y_scale)), (w * 0.36, h * 0.36, 0.52 * y_scale), m_led)
        mb.add_cube(name, (inward_cx, py + h * 0.34, pz - sign * (0.32 * y_scale)), (w * 0.52, 0.9 * y_scale, 0.92 * y_scale), m_trim)
        mb.add_cube(name, (inward_cx, py - h * 0.34, pz - sign * (0.32 * y_scale)), (w * 0.52, 0.9 * y_scale, 0.92 * y_scale), m_trim)
    else:
        mb.add_cube(name, (inward_cx, py, inward_cz), (d, h, w), m_frame)
        mb.add_cube(name, (px - sign * (0.95 * y_scale), py, inward_cz), (1.56 * y_scale, h * 0.68, w * 0.68), m_dark)
        mb.add_cube(name, (px - sign * (0.14 * y_scale), py, inward_cz), (0.52 * y_scale, h * 0.36, w * 0.36), m_led)
        mb.add_cube(name, (px - sign * (0.32 * y_scale), py + h * 0.34, inward_cz), (0.92 * y_scale, 0.9 * y_scale, w * 0.52), m_trim)
        mb.add_cube(name, (px - sign * (0.32 * y_scale), py - h * 0.34, inward_cz), (0.92 * y_scale, 0.9 * y_scale, w * 0.52), m_trim)


# ---------------------------------------------------------------------------
# 1. Intact 3x3 Autonomous Outpost Crystal (~240 cubes)
# ---------------------------------------------------------------------------

def build_outpost_intact():
    mb = ModelBuilder('geometry.basenexus.outpost_node', tex_w=512, tex_h=512, vbounds=(4.0, 4.2, 2.0))
    mb.add_bone('root', pivot=(0, 0, 0))
    mb.add_bone('base', parent='root', pivot=(0, 0, 0))
    mb.add_bone('buttresses', parent='root', pivot=(0, 0, 0))
    mb.add_bone('dish', parent='root', pivot=(0, 31.0, 0))         # keeps existing anim bone name!
    mb.add_bone('ring_outer', parent='root', pivot=(0, 31.0, 0))
    mb.add_bone('crystal', parent='root', pivot=(0, 31.0, 0))
    mb.add_bone('crystal_shards', parent='root', pivot=(0, 31.0, 0))

    # Full 3x3 stepped industrial relic pedestal (-24..+24 px)
    mb.add_cube('base', (0, 1.5, 0), (44.0, 3.0, 44.0), 'outpost_steel_dark')
    mb.add_cube('base', (0, 2.0, 0), (38.0, 4.0, 38.0), 'outpost_steel', rot=(0, 45, 0))
    mb.add_cube('base', (0, 4.4, 0), (34.0, 2.8, 34.0), 'outpost_armor_light')
    mb.add_cube('base', (0, 6.2, 0), (26.0, 2.4, 26.0), 'outpost_steel_dark', rot=(0, 45, 0))
    mb.add_cube('base', (0, 8.2, 0), (20.0, 3.2, 20.0), 'outpost_steel')
    mb.add_cube('base', (0, 10.6, 0), (16.0, 2.2, 16.0), 'outpost_brass', rot=(0, 45, 0))
    mb.add_cube('base', (0, 12.2, 0), (13.0, 1.6, 13.0), 'outpost_cyan_glow')
    mb.add_cube('base', (0, 13.4, 0), (10.0, 1.2, 10.0), 'outpost_steel_dark', rot=(0, 45, 0))

    # 4 corner anchor feet reaching flush to 3x3 corners + hazard bumpers (staggered Y >=0.06px to prevent Z-fighting)
    for sx in (-1, 1):
        for sz in (-1, 1):
            mb.add_cube('base', (sx * 19.6, 2.52, sz * 19.6), (8.2, 4.76, 8.2), 'outpost_steel')
            mb.add_cube('base', (sx * 21.8, 1.18, sz * 21.8), (4.0, 1.84, 4.0), 'outpost_hazard')
            mb.add_cube('base', (sx * 19.6, 5.34, sz * 19.6), (5.8, 1.32, 5.8), 'outpost_brass', rot=(0, 45, 0))
            mb.add_cube('base', (sx * 16.2, 3.2, sz * 16.2), (2.4, 3.6, 9.2), 'outpost_steel_dark', rot=(0, 45 * sx * sz, 0))

    # 4 cardinal raised floor cable channels feeding the FE port sockets
    for dx, dz in ((0, -1), (0, 1), (1, 0), (-1, 0)):
        if dx == 0:
            mb.add_cube('base', (0, 5.0, dz * 16.5), (10.4, 2.6, 11.0), 'outpost_steel_dark')
            mb.add_cube('base', (0, 6.6, dz * 16.0), (5.4, 1.2, 11.0), 'outpost_copper')
            mb.add_cube('base', (0, 7.3, dz * 16.5), (2.2, 0.7, 9.6), 'outpost_cyan_glow')
            mb.add_cube('base', (0, 3.1, dz * 22.8), (11.6, 1.2, 2.4), 'outpost_hazard')
        else:
            mb.add_cube('base', (dx * 16.5, 5.0, 0), (11.0, 2.6, 10.4), 'outpost_steel_dark')
            mb.add_cube('base', (dx * 16.0, 6.6, 0), (11.0, 1.2, 5.4), 'outpost_copper')
            mb.add_cube('base', (dx * 16.5, 7.3, 0), (9.6, 0.7, 2.2), 'outpost_cyan_glow')
            mb.add_cube('base', (dx * 22.8, 3.1, 0), (2.4, 1.2, 11.6), 'outpost_hazard')

    # Exact standardized port bones on outer 3x3 faces (±24 px)
    add_port_bone(mb, 'port_fe_n', (0.0, 9.0, -24.0), 'z', -1, corrupted=False)
    add_port_bone(mb, 'port_fe_s', (0.0, 9.0, 24.0), 'z', 1, corrupted=False)
    add_port_bone(mb, 'port_fe_e', (24.0, 9.0, 0.0), 'x', 1, corrupted=False)
    add_port_bone(mb, 'port_fe_w', (-24.0, 9.0, 0.0), 'x', -1, corrupted=False)

    # 4 diagonal industrial relic buttress towers cradling the crystal + upper arches to wire_anchor!
    for i in range(4):
        a = i * math.pi * 0.5 + math.pi * 0.25
        ca, sa = math.cos(a), math.sin(a)
        # Main lower diagonal spine
        mb.add_segment('buttresses', (ca * 21.0, 5.0, sa * 21.0), (ca * 16.5, 19.5, sa * 16.5), 4.6, 3.6, 'outpost_steel')
        mb.add_segment('buttresses', (ca * 16.5, 19.0, sa * 16.5), (ca * 15.2, 34.0, sa * 15.2), 3.6, 2.8, 'outpost_armor_light')
        # Outer armor fin + brass collar
        mb.add_segment('buttresses', (ca * 22.8, 6.0, sa * 22.8), (ca * 18.8, 22.0, sa * 18.8), 1.8, 2.4, 'outpost_steel_dark')
        mb.add_cube('buttresses', (ca * 16.4, 19.5, sa * 16.4), (4.8, 2.2, 4.8), 'outpost_brass', rot=(0, -math.degrees(a), 0))
        mb.add_cube('buttresses', (ca * 15.0, 34.0, sa * 15.0), (4.4, 2.4, 4.4), 'outpost_brass', rot=(0, -math.degrees(a), 0))
        # Amber/cyan recessed energy inlay along buttress face
        mb.add_segment('buttresses', (ca * 18.2, 8.5, sa * 18.2), (ca * 14.5, 18.5, sa * 14.5), 1.15, 0.9, 'outpost_cyan_glow')
        mb.add_segment('buttresses', (ca * 14.2, 21.0, sa * 14.2), (ca * 13.4, 32.5, sa * 13.4), 1.05, 0.85, 'outpost_amber_glow')
        # Lower angled copper busbar conduit connecting buttress to central pedestal
        mb.add_segment('buttresses', (ca * 17.8, 12.5, sa * 17.8), (ca * 10.2, 10.0, sa * 10.2), 1.5, 1.5, 'outpost_copper')
        # 3 radiator cooling louvers on outer flank
        for ly in (11.5, 14.5, 17.5):
            r_l = 21.6 - (ly - 5.0) * 0.2
            mb.add_cube('buttresses', (ca * r_l, ly, sa * r_l), (4.6, 0.85, 2.2), 'outpost_steel_dark',
                        rot=(math.sin(a) * 18, -math.degrees(a) + 90, -math.cos(a) * 18))
        # Upper stabilizer arm sweeping up to the relic crown finial (wire_anchor)
        mb.add_segment('buttresses', (ca * 15.0, 35.0, sa * 15.0), (ca * 10.5, 45.5, sa * 10.5), 2.4, 2.2, 'outpost_steel')
        mb.add_segment('buttresses', (ca * 10.5, 45.5, sa * 10.5), (ca * 3.8, 52.8, sa * 3.8), 1.9, 1.9, 'outpost_armor_light')
        # Emitter lens pointing at central crystal
        mb.add_segment('buttresses', (ca * 14.5, 33.8, sa * 14.5), (ca * 9.8, 32.2, sa * 9.8), 1.4, 1.4, 'outpost_cyan_glow')
        # Side mini control telemetry panel on first two buttresses
        if i in (0, 2):
            mb.add_cube('buttresses', (ca * 19.6, 13.5, sa * 19.6), (3.2, 3.8, 1.0), 'outpost_screen',
                        rot=(0, -math.degrees(a) + 90, 0))

    # Dense industrial relic detail: perimeter bumper bollards, armored stair steps,
    # capacitor banks, brass rivet trims, copper transformer coils (+72 cubes -> ~239)
    for i in range(4):
        a = i * math.pi * 0.5
        ca, sa = math.cos(a), math.sin(a)
        # Dual chamfered steel bumper bollards flanking each FE port socket!
        for off in (-8.4, 8.4):
            bx = ca * 22.0 - sa * off
            bz = sa * 22.0 + ca * off
            mb.add_cube('base', (bx, 4.4, bz), (3.4, 4.6, 3.4), 'outpost_steel')
            mb.add_cube('base', (bx, 7.1, bz), (2.6, 1.2, 2.6), 'outpost_brass', rot=(0, 45, 0))
            mb.add_cube('base', (bx, 8.1, bz), (1.3, 0.9, 1.3), 'outpost_amber_glow')
        # Stepped armor louver panel between pedestal tiers
        mb.add_cube('base', (ca * 11.4, 9.2, sa * 11.4), (7.6, 2.4, 2.4), 'outpost_armor_light',
                    rot=(0, -math.degrees(a) + 90, 0))
        mb.add_cube('base', (ca * 11.4, 11.0, sa * 11.4), (5.2, 1.2, 1.8), 'outpost_brass',
                    rot=(0, -math.degrees(a) + 90, 0))
    for i in range(4):
        a = i * math.pi * 0.5 + math.pi * 0.25
        ca, sa = math.cos(a), math.sin(a)
        # Heavy copper transformer coil stacks flanking each diagonal buttress base
        for side in (-0.28, 0.28):
            ra = a + side
            cx, cz = math.cos(ra) * 14.8, math.sin(ra) * 14.8
            mb.add_cube('buttresses', (cx, 6.2, cz), (3.4, 5.2, 3.4), 'outpost_steel_dark')
            mb.add_cube('buttresses', (cx, 6.5, cz), (4.0, 1.1, 4.0), 'outpost_copper', rot=(0, -math.degrees(ra), 0))
            mb.add_cube('buttresses', (cx, 8.1, cz), (4.0, 1.1, 4.0), 'outpost_copper', rot=(0, -math.degrees(ra), 0))
            mb.add_cube('buttresses', (cx, 9.6, cz), (2.4, 1.6, 2.4), 'outpost_brass', rot=(0, 45, 0))
        # Mid-arch cross tie strut & cyan capacitor bead
        mb.add_segment('buttresses', (ca * 15.2, 34.0, sa * 15.2), (math.cos(a + math.pi * 0.5) * 15.2, 34.0, math.sin(a + math.pi * 0.5) * 15.2),
                       1.1, 1.1, 'outpost_steel_dark')
        mb.add_cube('buttresses', (ca * 13.6, 42.5, sa * 13.6), (3.6, 2.0, 3.6), 'outpost_brass', rot=(0, -math.degrees(a), 0))
        mb.add_cube('buttresses', (ca * 10.6, 45.8, sa * 10.6), (3.2, 1.8, 3.2), 'outpost_steel', rot=(0, -math.degrees(a), 0))
        mb.add_cube('buttresses', (ca * 16.0, 26.8, sa * 16.0), (5.0, 1.4, 2.6), 'outpost_steel_dark',
                    rot=(math.sin(a) * 12, -math.degrees(a) + 90, -math.cos(a) * 12))
    # Apex crown collar & brass insulator holding wire_anchor at EXACTLY (0.0, 56.0, 0.0)!
    mb.add_bone('wire_anchor', parent='root', pivot=(0.0, 56.0, 0.0))
    mb.add_cube('wire_anchor', (0, 53.2, 0), (8.8, 2.2, 8.8), 'outpost_steel_dark', rot=(0, 45, 0))
    mb.add_cube('wire_anchor', (0, 54.4, 0), (6.4, 1.8, 6.4), 'outpost_brass')
    mb.add_cube('wire_anchor', (0, 56.0, 0), (3.8, 2.6, 3.8), 'outpost_cyan_glow', rot=(0, 45, 0))
    mb.add_cube('wire_anchor', (0, 58.2, 0), (1.8, 3.4, 1.8), 'outpost_brass')
    mb.add_cube('wire_anchor', (0, 60.4, 0), (2.2, 1.6, 2.2), 'outpost_amber_glow', rot=(0, 45, 0))

    # Counter-rotating containment rings (dish bone kept for OutpostNodeBlockEntity!)
    mb.add_ring('dish', (0, 31.0, 0), radius=10.8, thickness=1.2, height=1.6, segs=12,
                mat_fn=lambda i, t: 'outpost_brass' if i % 2 == 0 else 'outpost_cyan_glow', tilt=(22, 0, -14))
    mb.add_ring('ring_outer', (0, 31.0, 0), radius=13.2, thickness=1.05, height=1.45, segs=16,
                mat_fn=lambda i, t: 'outpost_steel' if i % 4 else 'outpost_amber_glow', tilt=(-18, 28, 20))

    # Floating faceted Cyan/Amber Autonomous Crystal centerpiece
    mb.add_cube('crystal', (0, 31.0, 0), (6.8, 12.6, 6.8), 'outpost_crystal_core', rot=(0, 45, 0))
    mb.add_cube('crystal', (0, 31.0, 0), (5.2, 16.5, 5.2), 'outpost_crystal_outer', rot=(0, 0, 0))
    mb.add_cube('crystal', (0, 38.6, 0), (3.6, 6.2, 3.6), 'outpost_crystal_core', rot=(0, 45, 0))
    mb.add_cube('crystal', (0, 23.4, 0), (3.6, 6.2, 3.6), 'outpost_crystal_core', rot=(0, 45, 0))
    for i in range(4):
        a = i * math.pi * 0.5
        mb.add_cube('crystal', (math.cos(a) * 3.8, 31.0, math.sin(a) * 3.8), (2.0, 9.2, 2.0), 'outpost_crystal_outer',
                    rot=(math.sin(a) * 14, math.degrees(a), -math.cos(a) * 14))
    # Orbiting cyan/amber energy shards
    for i in range(8):
        a = i * math.pi * 0.25
        rr = 7.6 + (i % 2) * 1.4
        mb.add_cube('crystal_shards', (math.cos(a) * rr, 31.0 + math.sin(i * 1.8) * 4.6, math.sin(a) * rr),
                    (1.15, 3.6, 1.15), 'outpost_amber_glow' if i % 3 == 0 else 'outpost_cyan_glow',
                    rot=(math.sin(a) * 20, math.degrees(a), -math.cos(a) * 18))

    return mb


# ---------------------------------------------------------------------------
# 2. Corrupted 3x3 Autonomous Outpost Crystal (~245 cubes)
# ---------------------------------------------------------------------------

def build_outpost_corrupted():
    mb = ModelBuilder('geometry.basenexus.outpost_node_corrupted', tex_w=512, tex_h=512, vbounds=(4.2, 4.4, 2.0))
    mb.add_bone('root', pivot=(0, 0, 0))
    mb.add_bone('base', parent='root', pivot=(0, 0, 0))
    mb.add_bone('buttresses', parent='root', pivot=(0, 0, 0))
    mb.add_bone('spore_growth', parent='root', pivot=(0, 0, 0))
    mb.add_bone('dish', parent='root', pivot=(0, 31.0, 0))
    mb.add_bone('ring_outer', parent='root', pivot=(0, 31.0, 0))
    mb.add_bone('crystal', parent='root', pivot=(0, 31.5, 0))
    mb.add_bone('crystal_shards', parent='root', pivot=(0, 31.5, 0))

    # Cracked scorched basalt-steel 3x3 relic base
    mb.add_cube('base', (0, 1.5, 0), (44.0, 3.0, 44.0), 'corrupt_stone')
    mb.add_cube('base', (0, 2.1, 0), (38.0, 4.0, 38.0), 'corrupt_steel', rot=(1.5, 45, -1.5))
    mb.add_cube('base', (-0.6, 4.5, 0.8), (33.5, 2.8, 33.5), 'corrupt_stone', rot=(-2.0, 2, 1.5))
    mb.add_cube('base', (0, 6.4, 0), (25.5, 2.6, 25.5), 'mycelium_dark', rot=(0, 42, 0))
    mb.add_cube('base', (0, 8.4, 0), (19.5, 3.2, 19.5), 'corrupt_steel', rot=(2, -4, -1.5))
    mb.add_cube('base', (0, 10.6, 0), (15.5, 2.2, 15.5), 'corrupt_brass', rot=(-3, 48, 2))
    mb.add_cube('base', (0, 12.4, 0), (12.8, 1.7, 12.8), 'corrupt_purple_glow')

    for sx in (-1, 1):
        for sz in (-1, 1):
            skew = (sx * sz) * 5.0
            mb.add_cube('base', (sx * 19.6, 2.52, sz * 19.6), (8.0, 4.76, 8.0), 'corrupt_steel', rot=(sx * 4, skew, sz * 3))
            mb.add_cube('base', (sx * 21.8, 1.12, sz * 21.8), (4.0, 1.94, 4.0), 'corrupt_stone')
            mb.add_cube('base', (sx * 18.8, 5.26, sz * 18.8), (5.2, 1.76, 5.2), 'mycelium_dark', rot=(0, 45 + skew, 0))

    # Ruptured cable channels feeding exact same port sockets!
    for dx, dz in ((0, -1), (0, 1), (1, 0), (-1, 0)):
        if dx == 0:
            mb.add_cube('base', (0, 5.0, dz * 16.5), (10.2, 2.6, 11.0), 'corrupt_stone')
            mb.add_cube('base', (0, 6.6, dz * 16.0), (5.2, 1.2, 11.0), 'corrupt_brass')
            mb.add_cube('base', (0, 7.3, dz * 16.5), (2.2, 0.7, 9.6), 'corrupt_crimson_glow')
        else:
            mb.add_cube('base', (dx * 16.5, 5.0, 0), (11.0, 2.6, 10.2), 'corrupt_stone')
            mb.add_cube('base', (dx * 16.0, 6.6, 0), (11.0, 1.2, 5.2), 'corrupt_brass')
            mb.add_cube('base', (dx * 16.5, 7.3, 0), (9.6, 0.7, 2.2), 'corrupt_purple_glow')

    # IDENTICAL port bone coordinates for seamless intact <-> corrupted swap!
    add_port_bone(mb, 'port_fe_n', (0.0, 9.0, -24.0), 'z', -1, corrupted=True)
    add_port_bone(mb, 'port_fe_s', (0.0, 9.0, 24.0), 'z', 1, corrupted=True)
    add_port_bone(mb, 'port_fe_e', (24.0, 9.0, 0.0), 'x', 1, corrupted=True)
    add_port_bone(mb, 'port_fe_w', (-24.0, 9.0, 0.0), 'x', -1, corrupted=True)

    # 4 warped/buckled buttress towers (i=1 snapped outward, i=3 swallowed by flesh/bone!)
    for i in range(4):
        a = i * math.pi * 0.5 + math.pi * 0.25
        ca, sa = math.cos(a), math.sin(a)
        buck = 1.18 if i == 1 else (0.94 if i == 2 else 1.0)
        mb.add_segment('buttresses', (ca * 21.0, 5.0, sa * 21.0), (ca * 16.8 * buck, 19.5, sa * 16.8 * buck), 4.6, 3.6, 'corrupt_steel')
        if i == 1:
            # Snapped upper pillar jutting jaggedly outward!
            mb.add_segment('buttresses', (ca * 19.8, 19.2, sa * 19.8), (ca * 25.5, 31.0, sa * 25.5), 3.4, 2.6, 'corrupt_stone')
            mb.add_segment('buttresses', (ca * 25.5, 31.0, sa * 25.5), (ca * 27.2, 36.8, sa * 27.2), 2.0, 1.5, 'bone_ivory')
        else:
            mb.add_segment('buttresses', (ca * 16.8 * buck, 19.0, sa * 16.8 * buck), (ca * 14.8, 34.0, sa * 14.8), 3.6, 2.8, 'corrupt_stone' if i == 3 else 'corrupt_steel')
            mb.add_cube('buttresses', (ca * 14.8, 34.0, sa * 14.8), (4.4, 2.2, 4.4), 'corrupt_brass', rot=(4, -math.degrees(a), -6))
            # Sweeping upper arch to wire_anchor
            mb.add_segment('buttresses', (ca * 14.8, 35.0, sa * 14.8), (ca * 10.6, 45.5, sa * 10.6), 2.3, 2.0, 'corrupt_steel')
            mb.add_segment('buttresses', (ca * 10.6, 45.5, sa * 10.6), (ca * 3.8, 52.8, sa * 3.8), 1.85, 1.85, 'corrupt_stone')
        # Corrupted crimson/violet crack veins on buttress
        mb.add_segment('buttresses', (ca * 18.2, 8.5, sa * 18.2), (ca * 15.0 * buck, 18.5, sa * 15.0 * buck),
                       1.15, 0.9, 'corrupt_purple_glow' if i % 2 else 'corrupt_crimson_glow')
        mb.add_cube('buttresses', (ca * 16.4 * buck, 19.5, sa * 16.4 * buck), (4.8, 2.0, 4.8), 'corrupt_brass', rot=(5, -math.degrees(a), -5))

    # Dense corrupted rubble slabs, bent rebar, broken bumper bollards,
    # purple crystal clusters & heavy dark mycelium crust (+82 cubes -> ~241)
    for i in range(4):
        a = i * math.pi * 0.5
        ca, sa = math.cos(a), math.sin(a)
        for off in (-8.4, 8.4):
            bx = ca * 22.0 - sa * off
            bz = sa * 22.0 + ca * off
            tilt_s = 12 if off > 0 else -8
            mb.add_cube('base', (bx, 4.2, bz), (3.3, 4.4, 3.3), 'corrupt_steel', rot=(tilt_s, i * 17, -tilt_s))
            mb.add_cube('base', (bx, 6.8, bz), (2.5, 1.4, 2.5), 'corrupt_brass', rot=(tilt_s * 1.2, 45, 0))
            mb.add_cube('base', (bx, 7.9, bz), (1.4, 1.2, 1.4), 'corrupt_crimson_glow' if off > 0 else 'corrupt_purple_glow')
        # Cracked basalt collar slab
        mb.add_cube('base', (ca * 11.4, 9.2, sa * 11.4), (7.2, 2.5, 2.8), 'corrupt_stone',
                    rot=(6, -math.degrees(a) + 90, -5))
    for i in range(8):
        a = i * math.pi * 0.25 + 0.14
        ca, sa = math.cos(a), math.sin(a)
        # Jagged erupting purple/crimson crystal spires around pedestal base
        rr = 16.5 + (i % 2) * 3.8
        mb.add_segment('spore_growth', (ca * rr, 2.8, sa * rr), (ca * (rr + 3.8), 11.5 + (i % 3) * 3.0, sa * (rr + 3.8)),
                       2.2, 2.0, 'corrupt_purple_glow' if i % 2 == 0 else 'corrupt_crimson_glow')
        mb.add_segment('spore_growth', (ca * (rr - 1.4), 2.5, sa * (rr - 1.4)), (ca * (rr + 0.8), 7.8 + (i % 2) * 2.5, sa * (rr + 0.8)),
                       1.6, 1.4, 'corrupt_crystal_core')
        # Gnarled creeping floor roots spilling past corners
        mb.add_chain('spore_growth', [
            (ca * 11.5, 5.2, sa * 11.5),
            (ca * 17.5, 3.8, sa * 17.5),
            (ca * 22.8, 0.9, sa * 22.8),
        ], 2.4, 1.1, mat_fn=lambda k, t, i=i: 'mycelium_dark' if (k + i) % 2 == 0 else 'flesh_deep', overlap=0.6)
        # Shattered metal plate debris chunks
        mb.add_cube('base', (ca * 19.2, 2.8, sa * 19.2), (4.6, 2.2, 3.2), 'corrupt_steel',
                    rot=(i * 19 % 34 - 17, -math.degrees(a), i * 13 % 28 - 14))
    # Torn hanging flesh ribs draped between intact buttress arches
    for i in range(4):
        a = i * math.pi * 0.5 + math.pi * 0.25
        if i != 1:
            mb.add_cube('spore_growth', (math.cos(a) * 14.0, 41.5, math.sin(a) * 14.0), (3.8, 2.4, 3.8), 'flesh_raw',
                        rot=(14, -math.degrees(a), -12))
            mb.add_segment('spore_growth', (math.cos(a) * 15.0, 26.0, math.sin(a) * 15.0),
                           (math.cos(a) * 19.0, 32.5, math.sin(a) * 19.0), 1.7, 1.4, 'bone_ivory')
    # Apex crown collar holding wire_anchor at EXACTLY (0.0, 56.0, 0.0)!
    mb.add_bone('wire_anchor', parent='root', pivot=(0.0, 56.0, 0.0))
    mb.add_cube('wire_anchor', (0, 53.2, 0), (8.8, 2.2, 8.8), 'corrupt_steel', rot=(3, 45, -4))
    mb.add_cube('wire_anchor', (0, 54.5, 0), (6.4, 1.8, 6.4), 'corrupt_brass')
    mb.add_cube('wire_anchor', (0, 56.0, 0), (3.8, 2.6, 3.8), 'corrupt_purple_glow', rot=(0, 45, 0))
    mb.add_cube('wire_anchor', (0, 58.2, 0), (1.8, 3.6, 1.8), 'corrupt_brass', rot=(8, 0, -6))
    mb.add_cube('wire_anchor', (0, 60.4, 0), (2.4, 1.8, 2.4), 'corrupt_crimson_glow', rot=(0, 45, 0))

    # Creeping crimson/violet bio-ruin tendrils, bone spines & tumor pustules!
    tendril_paths = [
        [(10.0, 9.0, 10.0), (16.0, 14.5, 15.0), (20.5, 8.5, 18.0), (23.0, 1.2, 21.5)],
        [(-9.0, 10.0, 9.5), (-14.5, 17.5, 13.0), (-15.0, 26.5, 11.5), (-11.0, 32.0, 7.5)],
        [(-10.5, 8.0, -9.0), (-17.5, 6.5, -14.5), (-22.0, 1.5, -20.5)],
        [(10.0, 7.5, -10.0), (16.5, 13.0, -14.0), (21.0, 22.0, -17.5), (17.5, 29.5, -12.0)],
        [(2.0, 9.5, 11.5), (4.5, 15.0, 16.5), (7.0, 12.0, 21.0)],
        [(-11.0, 7.0, 2.0), (-17.5, 5.5, 3.0), (-22.5, 1.2, 3.5)],
    ]
    for ti, tp in enumerate(tendril_paths):
        mb.add_chain('spore_growth', tp, 3.2, 1.2,
                     mat_fn=lambda k, t, ti=ti: 'flesh_raw' if (k + ti) % 2 == 0 else 'mycelium_dark', overlap=0.7)
    # Jagged protruding bone spines & glowing violet/crimson blisters
    for i in range(8):
        a = i * math.pi * 0.25 + 0.2
        rr = 14.5 + (i % 2) * 5.2
        yy = 6.5 + (i % 3) * 4.0
        mb.add_segment('spore_growth', (math.cos(a) * rr, yy, math.sin(a) * rr),
                       (math.cos(a) * (rr + 4.8), yy + 8.5, math.sin(a) * (rr + 4.8)), 1.9, 1.4, 'bone_ivory')
        mb.add_cube('spore_growth', (math.cos(a + 0.18) * (rr - 1.5), yy + 1.5, math.sin(a + 0.18) * (rr - 1.5)),
                    (3.4, 3.0, 3.4), 'corrupt_purple_glow' if i % 2 else 'corrupt_crimson_glow',
                    rot=(i * 19 % 40 - 20, i * 33 % 90, 12))
    # Flesh wrap climbing up cracked containment ring
    for i in range(4):
        a = i * math.pi * 0.5 + 0.65
        mb.add_cube('spore_growth', (math.cos(a) * 14.2, 26.0 + i * 2.5, math.sin(a) * 14.2),
                    (3.8, 3.2, 3.6), 'flesh_deep' if i % 2 else 'flesh_raw', rot=(16, i * 40, -14))

    # Warped/fractured containment rings (with gap in dish ring!)
    mb.add_ring('dish', (0, 31.0, 0), radius=10.8, thickness=1.2, height=1.6, segs=10,
                mat_fn=lambda i, t: 'corrupt_brass' if i % 2 == 0 else 'corrupt_crimson_glow', tilt=(30, 14, -22))
    mb.add_ring('ring_outer', (0, 31.0, 0), radius=13.5, thickness=1.05, height=1.45, segs=14,
                mat_fn=lambda i, t: 'corrupt_steel' if i % 3 else 'corrupt_purple_glow', tilt=(-24, 22, 28))

    # Skewed/cracked CRIMSON-PURPLE Corrupted Crystal + jagged splinters!
    mb.add_cube('crystal', (0.6, 31.5, -0.4), (6.6, 12.8, 6.6), 'corrupt_crystal_core', rot=(10, 45, -14))
    mb.add_cube('crystal', (0.2, 31.2, 0.2), (5.0, 16.8, 5.0), 'corrupt_purple_glow', rot=(12, 8, -16))
    mb.add_cube('crystal', (1.8, 39.0, -1.2), (3.4, 6.5, 3.4), 'corrupt_crimson_glow', rot=(16, 45, -18))
    mb.add_cube('crystal', (-1.0, 23.6, 0.6), (3.4, 6.2, 3.4), 'corrupt_crystal_core', rot=(10, 45, -10))
    for i in range(4):
        a = i * math.pi * 0.5 + 0.2
        mb.add_cube('crystal', (math.cos(a) * 4.2, 31.0 + (i % 2) * 1.6, math.sin(a) * 4.2), (2.0, 9.6, 2.0),
                    'corrupt_crimson_glow' if i % 2 else 'bone_charred',
                    rot=(math.sin(a) * 24, math.degrees(a), -math.cos(a) * 24))
    for i in range(10):
        a = i * math.pi * 0.2
        rr = 7.8 + (i % 3) * 1.8
        mb.add_cube('crystal_shards', (math.cos(a) * rr, 31.5 + math.sin(i * 1.7) * 5.8, math.sin(a) * rr),
                    (1.25, 4.2, 1.25), 'corrupt_purple_glow' if i % 2 == 0 else 'corrupt_crimson_glow',
                    rot=(math.sin(a) * 32, math.degrees(a), -math.cos(a) * 28))

    return mb


# ---------------------------------------------------------------------------
# 3. Compact Outpost Teleporter Pad (~92 cubes, energy ring frame)
# ---------------------------------------------------------------------------

def build_teleporter():
    mb = ModelBuilder('geometry.basenexus.outpost_teleporter', tex_w=256, tex_h=256, vbounds=(3.2, 2.5, 1.0))
    mb.add_bone('root', pivot=(0, 0, 0))
    mb.add_bone('pad', parent='root', pivot=(0, 0, 0))
    mb.add_bone('frame', parent='root', pivot=(0, 0, 0))
    mb.add_bone('portal_ring', parent='root', pivot=(0, 3.0, 0))
    mb.add_bone('halo_ring', parent='root', pivot=(0, 18.0, 0))

    # Low walkable octagonal pad (-20..+20 px, max height 3.0 px so players step straight on!)
    mb.add_cube('pad', (0, 1.0, 0), (36.0, 2.0, 36.0), 'tp_deck_dark')
    mb.add_cube('pad', (0, 1.15, 0), (30.0, 2.3, 30.0), 'tp_deck_trim', rot=(0, 45, 0))
    mb.add_cube('pad', (0, 2.35, 0), (24.0, 0.9, 24.0), 'tp_deck_dark')
    mb.add_cube('pad', (0, 2.6, 0), (13.0, 0.7, 13.0), 'tp_ring_core', rot=(0, 45, 0))
    mb.add_cube('pad', (0, 2.75, 0), (7.0, 0.55, 7.0), 'outpost_cyan_glow')

    # Glowing concentric floor portal ring (12 segments)
    mb.add_ring('portal_ring', (0, 2.85, 0), radius=10.6, thickness=1.55, height=0.65, segs=12,
                mat_fn=lambda i, t: 'tp_ring_cyan' if i % 2 == 0 else 'tp_ring_core')

    # 4 beveled corner bumper blocks + hazard curbs + amber LED pylons (staggered Y >=0.06px for zero Z-fighting)
    for sx in (-1, 1):
        for sz in (-1, 1):
            mb.add_cube('pad', (sx * 16.0, 1.62, sz * 16.0), (6.4, 2.94, 6.4), 'tp_deck_trim')
            mb.add_cube('pad', (sx * 17.5, 1.18, sz * 17.5), (3.2, 1.84, 3.2), 'outpost_hazard')
            # Low corner emitter pylon rising smoothly to 10 px
            mb.add_cube('frame', (sx * 16.0, 5.58, sz * 16.0), (3.2, 4.82, 3.2), 'tp_deck_dark')
            mb.add_cube('frame', (sx * 16.0, 8.70, sz * 16.0), (2.4, 1.36, 2.4), 'outpost_brass', rot=(0, 45, 0))
            mb.add_cube('frame', (sx * 16.0, 10.18, sz * 16.0), (1.5, 1.54, 1.5), 'tp_amber_led')

    # 4 cardinal compact FE port sockets flush on ±20 px pad edge
    add_port_bone(mb, 'port_fe_n', (0.0, 2.6, -20.0), 'z', -1, corrupted=False, y_scale=0.62)
    add_port_bone(mb, 'port_fe_s', (0.0, 2.6, 20.0), 'z', 1, corrupted=False, y_scale=0.62)
    add_port_bone(mb, 'port_fe_e', (20.0, 2.6, 0.0), 'x', 1, corrupted=False, y_scale=0.62)
    add_port_bone(mb, 'port_fe_w', (-20.0, 2.6, 0.0), 'x', -1, corrupted=False, y_scale=0.62)

    # Twin side ENERGY RING C-ARCHES framing the pad (front & back completely open & walkable!)
    for side in (-1, 1):
        pts = [
            (side * 16.2, 9.2, 0.0),
            (side * 18.0, 15.2, 0.0),
            (side * 15.6, 22.0, 0.0),
            (side * 10.2, 26.8, 0.0),
            (side * 4.2, 28.4, 0.0),
        ]
        mb.add_chain('frame', pts, 2.6, 1.8,
                     mat_fn=lambda k, t: 'tp_deck_trim' if k % 2 == 0 else 'outpost_brass', d_ratio=1.25, overlap=0.7)
        # Inner cyan emitter rail along each arch
        in_pts = [(p[0] * 0.87, p[1] - 0.6, p[2]) for p in pts]
        mb.add_chain('frame', in_pts, 1.15, 0.85, 'tp_ring_cyan', overlap=0.5)
        # Diagonal brace struts down to pad corners
        for sz in (-1, 1):
            mb.add_segment('frame', (side * 16.0, 8.8, sz * 15.2), (side * 17.6, 15.0, sz * 1.4), 1.35, 1.2, 'tp_deck_dark')

    # Overhead apex bridge ring + wire_anchor at (0.0, 28.0, 0.0)
    mb.add_bone('wire_anchor', parent='root', pivot=(0.0, 28.0, 0.0))
    mb.add_cube('wire_anchor', (0, 28.4, 0), (8.2, 2.0, 3.8), 'outpost_brass')
    mb.add_cube('wire_anchor', (0, 26.9, 0), (5.2, 1.1, 2.4), 'tp_ring_core')
    mb.add_cube('wire_anchor', (0, 29.8, 0), (2.2, 1.8, 2.2), 'tp_amber_led', rot=(0, 45, 0))

    # Thin rotating energy halo ring floating above deck perimeter (keeps center wide open)
    mb.add_ring('halo_ring', (0, 18.0, 0), radius=15.0, thickness=0.65, height=0.85, segs=12,
                mat_fn=lambda i, t: 'tp_ring_cyan' if i % 3 else 'tp_ring_core', tilt=(14, 0, 0))

    return mb


# ---------------------------------------------------------------------------
# Animation exporters
# ---------------------------------------------------------------------------

def write_outpost_anim(name, anim_path, corrupted=False):
    prefix = f'animation.{name}'
    idle = {
        'loop': True,
        'animation_length': 8.0 if not corrupted else 4.5,
        'bones': {
            'dish': {'rotation': {'0.0': [0, 0, 0], f'{4.0 if not corrupted else 2.25:.2f}': [0, 180, 0], f'{8.0 if not corrupted else 4.5:.2f}': [0, 360, 0]}},
            'ring_outer': {'rotation': {'0.0': [0, 0, 0], f'{8.0 if not corrupted else 4.5:.2f}': [0, -360, 0]}},
            'crystal': {
                'position': {'0.0': [0, 0, 0], f'{2.0 if not corrupted else 1.12:.2f}': [0, 1.1 if not corrupted else 1.4, 0], f'{4.0 if not corrupted else 2.25:.2f}': [0, 0, 0], f'{6.0 if not corrupted else 3.38:.2f}': [0, -0.7, 0], f'{8.0 if not corrupted else 4.5:.2f}': [0, 0, 0]},
                'rotation': {'0.0': [0, 0, 0], f'{8.0 if not corrupted else 4.5:.2f}': [6 if corrupted else 0, 360, -4 if corrupted else 0]},
            },
            'crystal_shards': {'rotation': {'0.0': [0, 0, 0], f'{8.0 if not corrupted else 4.5:.2f}': [0, -360, 0]}},
        },
    }
    active = {
        'loop': True,
        'animation_length': 3.0 if not corrupted else 2.0,
        'bones': {
            'dish': {'rotation': {'0.0': [0, 0, 0], f'{1.5 if not corrupted else 1.0:.2f}': [0, 180, 0], f'{3.0 if not corrupted else 2.0:.2f}': [0, 360, 0]}},
            'ring_outer': {'rotation': {'0.0': [0, 0, 0], f'{3.0 if not corrupted else 2.0:.2f}': [12, -360, -10]}},
            'crystal': {
                'position': {'0.0': [0, 0, 0], f'{0.75 if not corrupted else 0.5:.2f}': [0, 2.0, 0], f'{1.5 if not corrupted else 1.0:.2f}': [0, 0, 0], f'{2.25 if not corrupted else 1.5:.2f}': [0, -0.8, 0], f'{3.0 if not corrupted else 2.0:.2f}': [0, 0, 0]},
                'rotation': {'0.0': [0, 0, 0], f'{3.0 if not corrupted else 2.0:.2f}': [0, 360, 0]},
            },
            'crystal_shards': {'rotation': {'0.0': [0, 0, 0], f'{3.0 if not corrupted else 2.0:.2f}': [0, -360, 0]}},
        },
    }
    data = {'format_version': '1.8.0', 'animations': {f'{prefix}.idle': idle, f'{prefix}.active': active}}
    with open(anim_path, 'w', encoding='utf-8') as f:
        json.dump(data, f, indent=2)


def write_teleporter_anim(anim_path):
    data = {
        'format_version': '1.8.0',
        'animations': {
            'animation.outpost_teleporter.idle': {
                'loop': True,
                'animation_length': 6.0,
                'bones': {
                    'portal_ring': {'rotation': {'0.0': [0, 0, 0], '6.0': [0, 360, 0]}},
                    'halo_ring': {
                        'rotation': {'0.0': [0, 0, 0], '6.0': [0, -360, 0]},
                        'position': {'0.0': [0, 0, 0], '3.0': [0, 0.8, 0], '6.0': [0, 0, 0]},
                    },
                },
            },
            'animation.outpost_teleporter.active': {
                'loop': True,
                'animation_length': 1.5,
                'bones': {
                    'portal_ring': {'rotation': {'0.0': [0, 0, 0], '1.5': [0, 360, 0]}},
                    'halo_ring': {
                        'rotation': {'0.0': [0, 0, 0], '1.5': [0, -720, 0]},
                        'position': {'0.0': [0, 0, 0], '0.75': [0, 2.2, 0], '1.5': [0, 0, 0]},
                    },
                },
            },
        },
    }
    with open(anim_path, 'w', encoding='utf-8') as f:
        json.dump(data, f, indent=2)


def main():
    os.makedirs(PANEL_DIR, exist_ok=True)
    os.makedirs(BRAIN_DIR, exist_ok=True)

    # 1. Intact Outpost Crystal
    mb_intact = build_outpost_intact()
    g_in = os.path.join(GEO_DIR, 'outpost_node.geo.json')
    t_in = os.path.join(TEX_DIR, 'outpost_node.png')
    gl_in = os.path.join(TEX_DIR, 'outpost_node_glowmask.png')
    st_in = bake_and_export(mb_intact, g_in, t_in, gl_in, samples_ao=16)
    write_outpost_anim('outpost_node', os.path.join(ANIM_DIR, 'outpost_node.animation.json'), corrupted=False)

    # 2. Corrupted Outpost Crystal
    mb_corr = build_outpost_corrupted()
    g_co = os.path.join(GEO_DIR, 'outpost_node_corrupted.geo.json')
    t_co = os.path.join(TEX_DIR, 'outpost_node_corrupted.png')
    gl_co = os.path.join(TEX_DIR, 'outpost_node_corrupted_glowmask.png')
    st_co = bake_and_export(mb_corr, g_co, t_co, gl_co, samples_ao=16)
    write_outpost_anim('outpost_node_corrupted', os.path.join(ANIM_DIR, 'outpost_node_corrupted.animation.json'), corrupted=True)

    # 3. Compact Outpost Teleporter Pad
    mb_tp = build_teleporter()
    g_tp = os.path.join(GEO_DIR, 'outpost_teleporter.geo.json')
    t_tp = os.path.join(TEX_DIR, 'outpost_teleporter.png')
    gl_tp = os.path.join(TEX_DIR, 'outpost_teleporter_glowmask.png')
    st_tp = bake_and_export(mb_tp, g_tp, t_tp, gl_tp, samples_ao=16)
    write_teleporter_anim(os.path.join(ANIM_DIR, 'outpost_teleporter.animation.json'))

    # Render 4-panel Cycles contact sheet
    p1 = os.path.join(PANEL_DIR, 'outpost_intact.png')
    p2 = os.path.join(PANEL_DIR, 'outpost_corrupted.png')
    p3 = os.path.join(PANEL_DIR, 'outpost_top_ports.png')
    p4 = os.path.join(PANEL_DIR, 'outpost_teleporter.png')

    render_geo_panel(g_in, t_in, gl_in, p1, (4.8, -5.2, 3.6), (0.0, 0.0, 1.85),
                     res=(720, 620), samples=32, footprint_blocks=3,
                     accent_bg=(0.025, 0.036, 0.048), rim_col=(0.18, 0.88, 1.0))
    render_geo_panel(g_co, t_co, gl_co, p2, (4.8, -5.2, 3.6), (0.0, 0.0, 1.85),
                     res=(720, 620), samples=32, footprint_blocks=3,
                     accent_bg=(0.038, 0.022, 0.038), rim_col=(0.95, 0.22, 0.55))
    render_geo_panel(g_in, t_in, gl_in, p3, (0.0, -0.35, 6.8), (0.0, 0.0, 1.2),
                     res=(720, 620), samples=28, footprint_blocks=3,
                     accent_bg=(0.025, 0.036, 0.048), rim_col=(1.0, 0.68, 0.16), lens=38.0)
    render_geo_panel(g_tp, t_tp, gl_tp, p4, (3.4, -3.7, 2.55), (0.0, 0.0, 0.72),
                     res=(720, 620), samples=32, footprint_blocks=3,
                     accent_bg=(0.024, 0.034, 0.046), rim_col=(0.18, 0.92, 1.0))

    sheet_path = os.path.join(BRAIN_DIR, 'outpost_crystals_teleporter_sheet.png')
    compose_contact_sheet([
        (p1, f"OUTPOST INTACT 3X3 ({st_in['cubes']}C)"),
        (p2, f"OUTPOST CORRUPTED 3X3 ({st_co['cubes']}C)"),
        (p3, "TOP-DOWN PORT LAYOUT (+/-24 PX)"),
        (p4, f"OUTPOST TELEPORTER PAD ({st_tp['cubes']}C)"),
    ], cols=2, rows=2,
       title='BASENEXUS V6  |  AUTONOMOUS OUTPOST CRYSTALS + TELEPORTER PAD',
       out_path=sheet_path,
       accent=(0.18, 0.88, 1.0, 1.0))

    with open(os.path.join(SCRIPT_DIR, 'stats_outpost.json'), 'w', encoding='utf-8') as f:
        json.dump([st_in, st_co, st_tp], f, indent=2)
    print('\n=== OUTPOST + TELEPORTER COMPLETE ===')
    for s in (st_in, st_co, st_tp):
        print(s)


if __name__ == '__main__':
    main()
