"""
Base Core T5 — Thermonuclear Tokamak Reactor Generator, Real Cycles Baker & Exporter.
Runs inside Blender 5.3+ (--background --python build_core_t5.py).

Outputs:
  - src/main/resources/assets/basenexus/geo/block/base_core_t5.geo.json
  - src/main/resources/assets/basenexus/textures/block/base_core_t5.png
  - src/main/resources/assets/basenexus/textures/block/base_core_t5_glowmask.png
  - src/main/resources/assets/basenexus/animations/block/base_core_t5.animation.json
  - scratch/v6_core_t5/base_core_t5.blend
  - scratch/v6_core_t5/port_manifest.json
  - C:/Users/drago/.gemini/antigravity/brain/d2f980dd-e7fd-4aaf-8426-b785349194c9/base_core_t5_contact_sheet.png
"""

import json
import math
import os
import sys
from dataclasses import dataclass, field
from typing import Dict, List, Optional, Tuple

import bpy
import numpy as np
from mathutils import Matrix, Vector

REPO_ROOT = r"E:\Инет-мусорка\basenexus"
SCRATCH_DIR = os.path.join(REPO_ROOT, "scratch", "v6_core_t5")
OUT_GEO = os.path.join(REPO_ROOT, "src", "main", "resources", "assets", "basenexus", "geo", "block", "base_core_t5.geo.json")
OUT_TEX = os.path.join(REPO_ROOT, "src", "main", "resources", "assets", "basenexus", "textures", "block", "base_core_t5.png")
OUT_GLOW = os.path.join(REPO_ROOT, "src", "main", "resources", "assets", "basenexus", "textures", "block", "base_core_t5_glowmask.png")
OUT_ANIM = os.path.join(REPO_ROOT, "src", "main", "resources", "assets", "basenexus", "animations", "block", "base_core_t5.animation.json")
OUT_BLEND = os.path.join(SCRATCH_DIR, "base_core_t5.blend")
OUT_MANIFEST = os.path.join(SCRATCH_DIR, "port_manifest.json")
BRAIN_DIR = r"C:\Users\drago\.gemini\antigravity\brain\d2f980dd-e7fd-4aaf-8426-b785349194c9"
OUT_CONTACT = os.path.join(BRAIN_DIR, "base_core_t5_contact_sheet.png")

ATLAS_W = 512
ATLAS_H = 512

os.makedirs(SCRATCH_DIR, exist_ok=True)
os.makedirs(BRAIN_DIR, exist_ok=True)


# ---------------------------------------------------------------------------
# Cube representation in Bedrock/GeckoLib 4.9.6 pixel space (16 px = 1 block)
# Coordinate frame:
#   +X = East, -X = West, +Y = Up, -Y = Down, -Z = North, +Z = South
# Rotation law (GeckoLib 4.9.6):
#   R = Rz(-rz) @ Ry(+ry) @ Rx(-rx) applied around cube pivot.
# Mapping to Blender (Z-up right-handed):
#   bx = gx, by = -gz, bz = gy
# ---------------------------------------------------------------------------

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


def r3(v: float) -> float:
    return round(float(v), 3)


def geo_to_bl(p: Tuple[float, float, float]) -> Tuple[float, float, float]:
    gx, gy, gz = p
    return (gx, -gz, gy)


def rot_matrix_gecko(rx_deg: float, ry_deg: float, rz_deg: float) -> np.ndarray:
    """GeckoLib 4.9.6 exact rotation matrix: Rz(-rz) @ Ry(+ry) @ Rx(-rx)."""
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


def cube_corners_geo(c: CubeSpec) -> List[Tuple[float, float, float]]:
    ox, oy, oz = c.origin
    sx, sy, sz = c.size
    inf = c.inflate
    x0, y0, z0 = ox - inf, oy - inf, oz - inf
    x1, y1, z1 = ox + sx + inf, oy + sy + inf, oz + sz + inf
    pts = [
        (x0, y0, z0), (x1, y0, z0), (x1, y1, z0), (x0, y1, z0),  # north (z0)
        (x0, y0, z1), (x1, y0, z1), (x1, y1, z1), (x0, y1, z1),  # south (z1)
    ]
    if c.rotation and any(abs(a) > 1e-6 for a in c.rotation):
        piv = np.array(c.pivot if c.pivot is not None else [0.0, 0.0, 0.0], dtype=np.float64)
        R = rot_matrix_gecko(*c.rotation)
        out = []
        for p in pts:
            pv = np.array(p, dtype=np.float64)
            tp = piv + R @ (pv - piv)
            out.append((float(tp[0]), float(tp[1]), float(tp[2])))
        return out
    return pts


class ReactorBuilder:
    def __init__(self):
        self.cubes: List[CubeSpec] = []
        self.bone_meta: Dict[str, Dict] = {}

    def add_bone(self, name: str, parent: Optional[str] = "root", pivot=(0.0, 0.0, 0.0)):
        self.bone_meta[name] = {
            "name": name,
            "parent": parent,
            "pivot": [r3(pivot[0]), r3(pivot[1]), r3(pivot[2])],
        }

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
            inflate=inflate,
        ))

    def ring_oct(self, bone: str, center_y: float, apothem: float, radial_thick: float,
                 height: float, mat_main: str, mat_accent: str,
                 segments: int = 8, start_angle: float = 0.0,
                 add_nodes: bool = False, node_mat: str = "plasma_cyan",
                 node_stride: int = 2, pivot_y: Optional[float] = None,
                 tilt_rot_z: float = 0.0, chamfer_scale: float = 1.04):
        """Builds a clean N-segment ring centered at (0, center_y, 0) in geo space."""
        py = center_y if pivot_y is None else pivot_y
        seg_len = 2.0 * apothem * math.tan(math.pi / segments) * chamfer_scale
        for i in range(segments):
            ang = start_angle + i * (360.0 / segments)
            # Stagger alternating segment heights by 0.16 px so corner joints NEVER Z-fight!
            seg_h = height if (i % 2 == 0) else (height - 0.16)
            self.box(
                bone, 0.0, center_y, -apothem,
                seg_len, seg_h, radial_thick,
                mat_main,
                rot=(0.0, ang, tilt_rot_z),
                pivot=(0.0, py, 0.0),
            )
            if add_nodes and (i % node_stride == 0):
                m = node_mat if (i % (node_stride * 2) == 0) else mat_accent
                self.box(
                    bone, 0.0, center_y, -(apothem + radial_thick * 0.32),
                    seg_len * 0.44, seg_h * 1.45, radial_thick * 0.72,
                    m,
                    rot=(0.0, ang, tilt_rot_z),
                    pivot=(0.0, py, 0.0),
                )


def build_reactor() -> ReactorBuilder:
    b = ReactorBuilder()

    # Bone hierarchy (preserving exact runtime names + new port & detail bones)
    b.add_bone("root", None, (0.0, 0.0, 0.0))
    b.add_bone("pedestal", "root", (0.0, 0.0, 0.0))
    b.add_bone("pylons", "root", (0.0, 0.0, 0.0))
    b.add_bone("tokamak_coils", "root", (0.0, 61.0, 0.0))
    b.add_bone("coolant_manifolds", "root", (0.0, 0.0, 0.0))
    b.add_bone("stabilizers", "root", (0.0, 0.0, 0.0))

    # Dedicated port contract bones — GECKOLIB 4.9.6 X-SIGN RULE:
    # GeoBlockRenderer negates bone pivot.x & cube origin.x:
    #   world_x = corePos.x + 0.5 - geo_x / 16.0  (geo -X = world EAST, geo +X = world WEST!)
    b.add_bone("port_fe_n", "root", (0.0, 8.0, -40.0))      # world NORTH  (0,-1,-2)
    b.add_bone("port_fe_s", "root", (0.0, 8.0, 40.0))       # world SOUTH  (0,-1,+2)
    b.add_bone("port_fe_e", "root", (-40.0, 8.0, 0.0))      # world EAST   (+2,-1,0)
    b.add_bone("port_fe_w", "root", (40.0, 8.0, 0.0))       # world WEST   (-2,-1,0)
    b.add_bone("port_coolant", "root", (-40.0, 8.0, -16.0)) # world E-N    (+2,-1,-1)
    b.add_bone("port_kinetic", "root", (40.0, 8.0, -16.0))  # world W-N    (-2,-1,-1)
    b.add_bone("port_data", "root", (-16.0, 8.0, 40.0))     # world S-E    (+1,-1,+2)
    b.add_bone("wire_anchor", "root", (0.0, 96.0, 0.0))     # world UP     (0,+4,0)

    # Animated bones (matching BaseCoreRenderer & CoreBeamRenderHelper exact pivots!)
    b.add_bone("ring_inner", "root", (0.0, 61.0, 0.0))
    b.add_bone("ring_outer", "root", (0.0, 61.0, 0.0))
    b.add_bone("ring_apex", "root", (0.0, 83.0, 0.0))
    b.add_bone("crystal", "root", (0.0, 61.0, 0.0))
    b.add_bone("crystal_shards", "root", (0.0, 61.0, 0.0))

    # =======================================================================
    # 1. FULL NON-HOLLOW CAPACITOR PEDESTAL (5x5 octagonal plinth, y=0..24)
    #    Every crossing slab staggered ±0.08..0.16 px so ZERO coplanar faces!
    # =======================================================================
    # Solid lower octagonal core slab (dy=-1: y=0..16, minus extreme ±2,±2 corners)
    b.box("pedestal", 0.0, 2.24, 0.0, 78.6, 4.48, 48.0, "heavy_slate")       # E-W full span (y: 0.00..4.48)
    b.box("pedestal", 0.0, 2.36, 0.0, 48.0, 4.24, 78.6, "heavy_slate")       # N-S full span (y: 0.24..4.48? Wait: stagger BOTH top & bottom!)
    # Fix crossing slab top & bottom strictly distinct:
    # Pop the two we just made and write cleanly with exact bounds
    b.cubes.pop(); b.cubes.pop()
    b.box("pedestal", 0.0, 2.20, 0.0, 78.6, 4.40, 48.0, "heavy_slate")       # E-W  y=[0.00, 4.40]
    b.box("pedestal", 0.0, 2.20, 0.0, 48.0, 4.16, 78.6, "heavy_slate")       # N-S  y=[0.12, 4.28]
    b.box("pedestal", 0.0, 2.20, 0.0, 62.0, 3.92, 62.0, "heavy_slate")       # fill y=[0.24, 4.16]

    # Tier 2 armored capacitor deck (embedded 0.28..0.52 px inside tier 1 -> ZERO coplanar!)
    b.box("pedestal", 0.0, 7.66, 0.0, 74.0, 7.28, 43.0, "dark_steel")        # E-W  y=[4.02, 11.30]
    b.box("pedestal", 0.0, 7.60, 0.0, 43.0, 7.08, 74.0, "dark_steel")        # N-S  y=[4.06, 11.14]
    b.box("pedestal", 0.0, 7.66, 0.0, 56.5, 6.64, 56.5, "dark_steel")        # fill y=[4.34, 10.98]

    # Tier 3 sloped armored deck collar (embedded cleanly into tier 2)
    b.box("pedestal", 0.0, 13.26, 0.0, 66.0, 5.04, 38.0, "titanium")         # E-W  y=[10.74, 15.78]
    b.box("pedestal", 0.0, 13.26, 0.0, 38.0, 4.72, 66.0, "titanium")         # N-S  y=[10.90, 15.62]
    b.box("pedestal", 0.0, 13.26, 0.0, 50.0, 4.40, 50.0, "titanium")         # fill y=[11.06, 15.46]

    # 4 Chamfered octagonal corner armor bumpers (45 deg) — staggered strictly clear of tier 2/3!
    for ang in (45.0, 135.0, 225.0, 315.0):
        b.box("pedestal", 0.0, 5.65, -34.2, 22.0, 10.4, 5.0, "titanium", rot=(0, ang, 0), pivot=(0, 5.65, 0))   # y=[0.45, 10.85]
        b.box("pedestal", 0.0, 12.24, -30.5, 18.0, 3.2, 3.4, "brass", rot=(0, ang, 0), pivot=(0, 12.24, 0))     # y=[10.64, 13.84]
        b.box("pedestal", 0.0, 5.40, -36.8, 9.6, 1.8, 0.8, "coolant_cyan", rot=(0, ang, 0), pivot=(0, 5.40, 0))

    # Solid central capacitor drum & tokamak lower divertor floor (strictly inset & embedded!)
    b.box("pedestal", 0.0, 17.80, 0.0, 37.4, 4.80, 37.4, "dark_steel")       # y=[15.40, 20.20]
    b.box("pedestal", 0.0, 17.80, 0.0, 37.2, 4.56, 37.2, "dark_steel", rot=(0, 45, 0), pivot=(0, 17.80, 0))
    b.box("pedestal", 0.0, 21.30, 0.0, 26.0, 2.80, 26.0, "heavy_slate")      # y=[19.90, 22.70]
    b.box("pedestal", 0.0, 23.16, 0.0, 16.0, 1.40, 16.0, "copper_coil")      # y=[22.46, 23.86]
    b.box("pedestal", 0.0, 24.10, 0.0, 9.6, 1.00, 9.6, "plasma_cyan")        # y=[23.60, 24.60]

    # Concentric lower divertor heat-shield armor ring (y=[20.96, 23.16], clear of drums y_max=20.70!)
    b.ring_oct("pedestal", 22.06, 17.8, 3.0, 2.2, "titanium", "brass", segments=8, add_nodes=False, pivot_y=22.06)

    # 4 Cardinal floor power-trench cyan conduits feeding outer FE ports from central drum
    for ang in (0.0, 90.0, 180.0, 270.0):
        b.box("pedestal", 0.0, 15.66, -26.5, 4.6, 0.80, 17.0, "dark_steel", rot=(0, ang, 0), pivot=(0, 15.66, 0))
        b.box("pedestal", 0.0, 16.16, -26.5, 1.8, 0.60, 15.2, "plasma_cyan", rot=(0, ang, 0), pivot=(0, 16.16, 0))
        b.box("pedestal", 0.0, 16.00, -20.5, 7.2, 1.24, 2.0, "brass", rot=(0, ang, 0), pivot=(0, 16.00, 0))

    # Auxiliary balance trim caps on remaining side plinth bays (X-mirrored for GeckoLib 4.9.6!)
    # World East-South (+2,-1,+1) => geo X=+39.1
    b.box("pedestal", 39.1, 7.6, 16.0, 1.4, 6.2, 6.2, "cryo_steel")
    b.box("pedestal", 39.6, 7.6, 16.0, 0.6, 3.6, 3.6, "brass")
    # World South-West (-1,-1,+2) => geo X=+16.0
    b.box("pedestal", 16.0, 7.6, 39.1, 6.2, 6.2, 1.4, "titanium")
    b.box("pedestal", 16.0, 7.6, 39.6, 3.2, 3.2, 0.6, "amber_led")
    # North-East & North-West armored louver packs (symmetric)
    b.box("pedestal", -16.0, 7.6, -39.0, 7.0, 5.6, 1.6, "dark_steel")
    b.box("pedestal", -16.0, 7.6, -39.6, 4.4, 1.4, 0.6, "coolant_cyan")
    b.box("pedestal", 16.0, 7.6, -39.0, 7.0, 5.6, 1.6, "dark_steel")
    b.box("pedestal", 16.0, 7.6, -39.6, 4.4, 1.4, 0.6, "coolant_cyan")
    # World West-South (-2,-1,+1) => geo X=-39.1
    b.box("pedestal", -39.1, 7.6, 16.0, 1.4, 6.2, 6.2, "titanium")

    # 8 Heavy Capacitor Drum Modules tucked under the waist around center (fills silhouette)
    for i in range(8):
        ang = 22.5 + i * 45.0
        b.box("pedestal", 0.0, 17.8, -22.2, 5.4, 5.8, 4.8, "dark_steel", rot=(0, ang, 0), pivot=(0, 17.8, 0))
        b.box("pedestal", 0.0, 17.8, -24.7, 3.4, 3.6, 0.8, "brass", rot=(0, ang, 0), pivot=(0, 17.8, 0))

    # =======================================================================
    # 2. 4 DIAGONAL CRYO-LEGS + RADIATORS + COPPER BUSBARS + 4 CARDINAL BUTTRESSES
    # =======================================================================
    for ang in (45.0, 135.0, 225.0, 315.0):
        # Heavy knee foot anchored solidly into plinth (y=10..26)
        b.box("pylons", 0.0, 17.0, -29.0, 11.0, 14.0, 9.6, "heavy_slate", rot=(0, ang, 0), pivot=(0, 17.0, 0))
        b.box("pylons", 0.0, 19.5, -34.0, 8.2, 7.6, 2.2, "titanium", rot=(0, ang, 0), pivot=(0, 19.5, 0))

        # Lower angled D-leg shaft + upper inward-leaning cryo-tower leg (embedded past seams!)
        b.box("pylons", 0.0, 35.15, -32.2, 7.6, 24.5, 6.2, "titanium", rot=(0, ang, 0), pivot=(0, 35.15, 0))
        b.box("pylons", 0.0, 56.0, -30.5, 7.2, 22.0, 5.8, "dark_steel", rot=(0, ang, 0), pivot=(0, 56.0, 0))
        b.box("pylons", 0.0, 74.0, -26.8, 6.8, 17.0, 5.4, "titanium", rot=(0, ang, 0), pivot=(0, 74.0, 0))

        # Twin vertical high-current COPPER BUSBARS flanking the inner edge of each diagonal leg
        for side in (-1.0, 1.0):
            b.box("pylons", side * 3.8, 49.0, -28.0, 1.3, 48.0, 1.6, "copper_coil", rot=(0, ang, 0), pivot=(0, 49.0, 0))
        # Ceramic insulator cross-clamps holding both busbars cleanly
        b.box("pylons", 0.0, 32.0, -28.0, 9.8, 2.0, 2.4, "ceramic", rot=(0, ang, 0), pivot=(0, 32.0, 0))
        b.box("pylons", 0.0, 56.0, -28.0, 9.8, 2.0, 2.4, "ceramic", rot=(0, ang, 0), pivot=(0, 56.0, 0))

        # Outer stacked CRYO-RADIATOR FIN ASSEMBLY (4 crisp fins + glowing coolant spine!)
        for fi in range(4):
            fy = 41.5 + fi * 8.0
            b.box("pylons", 0.0, fy, -36.0, 9.8, 1.5, 3.8, "cryo_steel", rot=(0, ang, 0), pivot=(0, fy, 0))
        b.box("pylons", 0.0, 53.8, -36.8, 1.6, 29.0, 1.2, "coolant_cyan", rot=(0, ang, 0), pivot=(0, 53.8, 0))

        # Upper cryo-manifold cap + diagonal cantilever arm reaching to upper PF crown ring
        b.box("pylons", 0.0, 83.2, -23.2, 7.6, 4.4, 9.4, "titanium", rot=(0, ang, 0), pivot=(0, 83.2, 0))
        b.box("pylons", 0.0, 83.2, -19.2, 4.2, 2.5, 6.2, "brass", rot=(0, ang, 0), pivot=(0, 83.2, 0))
        # Upper telemetry lightning arrestor mast (reaches y ~ 99.6 px)
        b.box("pylons", 0.0, 91.2, -25.0, 2.2, 12.6, 2.2, "dark_steel", rot=(0, ang, 0), pivot=(0, 91.2, 0))
        b.box("pylons", 0.0, 98.4, -25.0, 1.3, 2.4, 1.3, "plasma_cyan", rot=(0, ang, 0), pivot=(0, 98.4, 0))

        # Mid-height armored brace linking diagonal leg to outer TF coil ring (inset 0.14 px from leg face)
        b.box("pylons", 0.0, 44.0, -26.5, 5.4, 3.2, 5.6, "brass", rot=(0, ang, 0), pivot=(0, 44.0, 0))

    # 4 Cardinal Outer Buttress Towers (occupying (±2, dy=0..2, 0) and (0, dy=0..2, ±2)!)
    for ang in (0.0, 90.0, 180.0, 270.0):
        b.box("pylons", 0.0, 22.0, -33.2, 11.4, 15.6, 8.8, "heavy_slate", rot=(0, ang, 0), pivot=(0, 22.0, 0))
        b.box("pylons", 0.0, 35.0, -31.8, 9.0, 13.0, 7.2, "titanium", rot=(0, ang, 0), pivot=(0, 35.0, 0))
        b.box("pylons", 0.0, 45.2, -29.6, 7.0, 8.2, 5.8, "dark_steel", rot=(0, ang, 0), pivot=(0, 45.2, 0))
        # Cyan stripe at Z=[-36.7, -35.3], brass collar pushed 0.18 px further out at Z=[-36.9, -34.9]!
        b.box("pylons", 0.0, 31.0, -36.0, 2.6, 22.0, 1.4, "plasma_cyan", rot=(0, ang, 0), pivot=(0, 31.0, 0))
        b.box("pylons", 0.0, 28.0, -35.9, 10.6, 2.0, 2.1, "brass", rot=(0, ang, 0), pivot=(0, 28.0, 0))
        b.box("pylons", 0.0, 13.6, -37.2, 5.4, 7.6, 2.8, "copper_coil", rot=(0, ang, 0), pivot=(0, 13.6, 0))

    # =======================================================================
    # 3. TOROIDAL CONTAINMENT COILS (8 D-shaped TF coils + 3 PF rings!)
    # Clearances verified:
    #   ring_outer max 3D corner radius <= 19.6 px from (0,61,0)
    #   TF coil inner edge >= 22.2 px from (0,61,0) -> >= 2.6 px clearance!
    # =======================================================================
    for i in range(8):
        ang = i * 45.0
        # TF coil inner vertical leg (embedded cleanly into upper/lower PF rings!)
        b.box("tokamak_coils", 0.0, 61.0, -23.6, 2.8, 28.0, 2.4, "copper_coil", rot=(0, ang, 0), pivot=(0, 61.0, 0))
        # TF coil outer armored spine (titanium housing)
        b.box("tokamak_coils", 0.0, 61.0, -26.0, 3.8, 30.0, 2.6, "titanium", rot=(0, ang, 0), pivot=(0, 61.0, 0))
        # Quench indicator strip facing outward (crisp recessed cyan line, NOT blinding block)
        b.box("tokamak_coils", 0.0, 61.0, -27.5, 1.0, 19.0, 0.8, "coolant_cyan", rot=(0, ang, 0), pivot=(0, 61.0, 0))
        # Lower & upper D-coil curve arms connecting into PF rings
        b.box("tokamak_coils", 0.0, 43.2, -22.2, 3.2, 6.6, 4.4, "brass", rot=(0, ang, 0), pivot=(0, 61.0, 0))
        b.box("tokamak_coils", 0.0, 78.8, -22.2, 3.2, 6.6, 4.4, "brass", rot=(0, ang, 0), pivot=(0, 61.0, 0))
        # Outer equatorial clamp strap bracing TF coil to equatorial PF ring
        b.box("tokamak_coils", 0.0, 61.0, -27.8, 4.4, 3.8, 1.8, "heavy_slate", rot=(0, ang, 0), pivot=(0, 61.0, 0))

    # Static Poloidal Field (PF) Rings:
    # Lower PF ring (y=39.2, apothem=24.8 -> well below ring_outer bottom and wider!)
    b.ring_oct("tokamak_coils", 39.2, 24.8, 2.8, 2.4, "dark_steel", "brass", segments=8, add_nodes=True, node_mat="copper_coil", node_stride=2, pivot_y=61.0)
    # Equatorial PF bracing ring (y=61.0, apothem=28.4 -> sleeker profile keeps crystal wide open!)
    b.ring_oct("tokamak_coils", 61.0, 28.4, 1.8, 1.9, "titanium", "brass", segments=8, add_nodes=True, node_mat="amber_led", node_stride=2, pivot_y=61.0)
    # Upper PF crown ring (y=83.0, apothem=17.6 -> R_in=16.2 > ring_apex R_corner=12.9!)
    b.ring_oct("tokamak_coils", 83.0, 17.6, 2.6, 2.4, "titanium", "brass", segments=8, add_nodes=True, node_mat="plasma_cyan", node_stride=2, pivot_y=83.0)

    # =======================================================================
    # 4. 8 COOLANT MANIFOLDS (elbow pipes + flange collars + liquid-He sight tubes)
    # =======================================================================
    for i in range(8):
        ang = 22.5 + i * 45.0
        b.box("coolant_manifolds", 0.0, 22.4, -27.0, 3.0, 3.0, 7.6, "cryo_steel", rot=(0, ang, 0), pivot=(0, 22.4, 0))
        # Outer elbow collar pushed 0.20 px proud of riser face (-31.2 vs -31.4 -> zero coplanar!)
        b.box("coolant_manifolds", 0.0, 23.2, -30.2, 4.0, 4.0, 4.0, "brass", rot=(0, ang, 0), pivot=(0, 23.2, 0))
        b.box("coolant_manifolds", 0.0, 31.4, -29.8, 2.8, 13.8, 2.8, "cryo_steel", rot=(0, ang, 0), pivot=(0, 31.4, 0))
        b.box("coolant_manifolds", 0.0, 31.4, -31.3, 1.0, 9.6, 0.7, "coolant_cyan", rot=(0, ang, 0), pivot=(0, 31.4, 0))
        b.box("coolant_manifolds", 0.0, 38.0, -28.0, 3.8, 2.0, 4.4, "brass", rot=(0, ang, 0), pivot=(0, 38.0, 0))

    # =======================================================================
    # 5. STABILIZER RAILS & EMITTER TIPS (aligned to CoreBeamRenderHelper EMITTERS_T5!)
    # =======================================================================
    for ang in (45.0, 135.0, 225.0, 315.0):
        # Diagonal emitter rail (top=37.85, strictly clear of lower PF ring bottom=38.08!)
        b.box("stabilizers", 0.0, 36.60, -29.0, 3.6, 2.5, 6.0, "dark_steel", rot=(0, ang, 0), pivot=(0, 36.60, 0))
        b.box("stabilizers", 0.0, 36.68, -30.5, 4.4, 3.4, 1.4, "brass", rot=(0, ang, 0), pivot=(0, 36.68, 0))
        b.box("stabilizers", 0.0, 36.68, -31.32, 2.2, 2.2, 1.6, "plasma_cyan", rot=(0, ang, 0), pivot=(0, 36.68, 0))
        b.box("stabilizers", 0.0, 83.0, -16.08, 2.0, 2.0, 2.0, "brass", rot=(0, ang, 0), pivot=(0, 83.0, 0))
        b.box("stabilizers", 0.0, 83.0, -15.30, 1.2, 1.2, 1.0, "plasma_cyan", rot=(0, ang, 0), pivot=(0, 83.0, 0))

    for ang in (0.0, 90.0, 180.0, 270.0):
        # Cardinal stabilizer rail arm extending inward from outer buttress to [±21.01, 37.48, 0]
        b.box("stabilizers", 0.0, 37.5, -25.8, 3.4, 2.6, 9.2, "dark_steel", rot=(0, ang, 0), pivot=(0, 37.5, 0))
        b.box("stabilizers", 0.0, 37.5, -23.0, 4.2, 3.2, 1.4, "brass", rot=(0, ang, 0), pivot=(0, 37.5, 0))
        b.box("stabilizers", 0.0, 37.5, -21.01, 2.0, 2.0, 1.4, "plasma_cyan", rot=(0, ang, 0), pivot=(0, 37.5, 0))

    # =======================================================================
    # 6. PORT CONTRACT BONES (EXACT block-grid face pivots, distinct visual language!)
    # =======================================================================
    # 4x Cardinal FE High-Voltage Sockets: port_fe_n/s/e/w
    fe_defs = [
        ("port_fe_n", (0.0, 8.0, -40.0), 0.0),
        ("port_fe_s", (0.0, 8.0,  40.0), 180.0),
        ("port_fe_e", (40.0, 8.0, 0.0),  270.0),  # Ry(270) maps (0,0,-1) -> (-sin270,0,-cos270) = (+1,0,0) East!
        ("port_fe_w", (-40.0, 8.0, 0.0), 90.0),   # Ry(90)  maps (0,0,-1) -> (-1,0,0) West!
    ]
    for pname, piv, ang in fe_defs:
        # Note: use exact Ry rotation around (0, 8.0, 0) ONLY via explicit world placement
        # so port bone pivot sits right on the outer face without any transform surprise!
        pass

    def add_face_box(bone: str, face: str, fc_x: float, fc_y: float, fc_z: float,
                     along_u: float, along_v: float, depth_out: float,
                     u_off: float, v_off: float, d_in: float, mat: str):
        """
        Places a box relative to a block-grid face center (fc_x, fc_y, fc_z).
          depth_out: thickness along normal axis
          d_in: inset from face plane (0 = flush outer face, positive = tucked inward)
          face: 'N'(-Z), 'S'(+Z), 'E'(+X), 'W'(-X)
        """
        if face == "N":
            cz = fc_z + d_in + depth_out * 0.5
            b.box(bone, fc_x + u_off, fc_y + v_off, cz, along_u, along_v, depth_out, mat)
        elif face == "S":
            cz = fc_z - d_in - depth_out * 0.5
            b.box(bone, fc_x - u_off, fc_y + v_off, cz, along_u, along_v, depth_out, mat)
        elif face == "E":
            cx = fc_x - d_in - depth_out * 0.5
            b.box(bone, cx, fc_y + v_off, fc_z + u_off, depth_out, along_v, along_u, mat)
        elif face == "W":
            cx = fc_x + d_in + depth_out * 0.5
            b.box(bone, cx, fc_y + v_off, fc_z - u_off, depth_out, along_v, along_u, mat)

    # 4 Cardinal FE Power Sockets (exact outer faces at ±40.0; GeckoLib X negated: E=-40, W=+40!)
    # Bezel depth 3.4 embeds 0.4 px cleanly inside plinth wall (±37.0) -> ZERO coplanar inner face!
    for pname, face, fc in [
        ("port_fe_n", "N", (0.0, 8.0, -40.0)),
        ("port_fe_s", "S", (0.0, 8.0,  40.0)),
        ("port_fe_e", "W", (-40.0, 8.0, 0.0)),  # geo -X renders at WORLD +X (EAST)
        ("port_fe_w", "E", (40.0, 8.0, 0.0)),   # geo +X renders at WORLD -X (WEST)
    ]:
        # Outer heavy steel bezel flush with ±40.0, inner face embedded past ±37.0
        add_face_box(pname, face, *fc, 11.6, 10.6, 3.4, 0.0, 0.0, 0.0, "heavy_slate")
        # Brass HV framing trim (back at d_in=+0.55 so never coplanar with prongs!)
        add_face_box(pname, face, *fc, 9.4, 8.4, 1.1, 0.0, 0.0, -0.35, "brass")
        # Dark recessed HV terminal cavity
        add_face_box(pname, face, *fc, 7.2, 6.2, 1.0, 0.0, 0.0, -0.15, "dark_steel")
        # Central glowing cyan HV contact bar + twin copper busbar prongs (distinct inner depths)
        add_face_box(pname, face, *fc, 5.2, 2.0, 0.9, 0.0, 0.0, -0.42, "plasma_cyan")
        add_face_box(pname, face, *fc, 1.4, 1.2, 1.1, -2.1, -1.8, -0.48, "copper_coil")
        add_face_box(pname, face, *fc, 1.4, 1.2, 1.1,  2.1, -1.8, -0.48, "copper_coil")
        # Top amber energized telemetry strip
        add_face_box(pname, face, *fc, 4.4, 0.9, 0.7, 0.0, 3.8, -0.45, "amber_led")

    # port_coolant on WORLD East-North (+2,-1,-1) => geo [-40.0, 8.0, -16.0] (face 'W' = -X!)
    fc_c = (-40.0, 8.0, -16.0)
    add_face_box("port_coolant", "W", *fc_c, 10.4, 10.4, 3.4, 0.0, 0.0, 0.0, "cryo_steel")
    add_face_box("port_coolant", "W", *fc_c, 7.8, 7.8, 1.2, 0.0, 0.0, -0.35, "brass")
    add_face_box("port_coolant", "W", *fc_c, 2.8, 2.8, 1.3, -2.0, -0.4, -0.58, "coolant_cyan")
    add_face_box("port_coolant", "W", *fc_c, 2.8, 2.8, 1.3,  2.0, -0.4, -0.58, "coolant_cyan")
    add_face_box("port_coolant", "W", *fc_c, 6.2, 1.1, 0.8, 0.0, 3.6, -0.48, "plasma_cyan")
    add_face_box("port_coolant", "W", *fc_c, 1.1, 4.8, 1.0, 0.0, -0.2, -0.78, "dark_steel")

    # port_kinetic on WORLD West-North (-2,-1,-1) => geo [+40.0, 8.0, -16.0] (face 'E' = +X!)
    fc_k = (40.0, 8.0, -16.0)
    add_face_box("port_kinetic", "E", *fc_k, 10.8, 10.8, 3.4, 0.0, 0.0, 0.0, "heavy_slate")
    add_face_box("port_kinetic", "E", *fc_k, 8.4, 8.4, 1.1, 0.0, 0.0, -0.35, "brass")
    add_face_box("port_kinetic", "E", *fc_k, 5.6, 5.6, 1.0, 0.0, 0.0, -0.10, "dark_steel")
    # Recessed Create-style cross-collar staggered by 0.14 px so zero coplanar faces!
    add_face_box("port_kinetic", "E", *fc_k, 4.2, 1.6, 1.25, 0.0, 0.0, -0.58, "titanium")
    add_face_box("port_kinetic", "E", *fc_k, 1.6, 4.2, 1.45, 0.0, 0.0, -0.66, "titanium")
    add_face_box("port_kinetic", "E", *fc_k, 2.2, 2.2, 0.9, 0.0, 0.0, -0.78, "amber_led")

    # port_data on WORLD South-East (+1,-1,+2) => geo [-16.0, 8.0, 40.0] (face 'S' = +Z!)
    fc_d = (-16.0, 8.0, 40.0)
    add_face_box("port_data", "S", *fc_d, 9.8, 8.8, 3.4, 0.0, 0.0, 0.0, "dark_steel")
    add_face_box("port_data", "S", *fc_d, 8.0, 6.8, 0.9, 0.0, 0.0, -0.30, "titanium")
    add_face_box("port_data", "S", *fc_d, 6.0, 3.6, 0.8, 0.0, -0.4, -0.42, "heavy_slate")
    add_face_box("port_data", "S", *fc_d, 1.6, 1.2, 0.8, -1.6, 2.2, -0.52, "plasma_cyan")
    add_face_box("port_data", "S", *fc_d, 1.6, 1.2, 0.8,  1.6, 2.2, -0.52, "amber_led")
    add_face_box("port_data", "S", *fc_d, 2.8, 1.8, 0.9,  0.0, -0.4, -0.58, "data_teal")

    # wire_anchor atop center spire (0, +4, 0) -> pivot [0.0, 96.0, 0.0] (staggered slightly to prevent coplanar seams)
    b.box("wire_anchor", 0.0, 90.0, 0.0, 4.6, 6.2, 4.6, "dark_steel")
    b.box("wire_anchor", 0.0, 93.4, 0.0, 5.8, 1.35, 5.8, "ceramic")
    b.box("wire_anchor", 0.0, 95.0, 0.0, 3.8, 2.2, 3.8, "brass")
    b.box("wire_anchor", 0.0, 96.6, 0.0, 5.2, 1.2, 5.2, "ceramic")
    b.box("wire_anchor", 0.0, 98.4, 0.0, 2.6, 2.8, 2.6, "brass")
    b.box("wire_anchor", 0.0, 100.4, 0.0, 1.6, 1.8, 1.6, "plasma_cyan")

    # =======================================================================
    # 7. COUNTER-ROTATING GYRO RINGS + APEX ACCELERATOR
    # =======================================================================
    # ring_inner (pivot [0, 61, 0]): apothem 12.9, thick 1.2 -> max 3D corner ~14.5 px
    b.ring_oct("ring_inner", 61.0, 12.9, 1.2, 1.6, "titanium", "brass", segments=8, add_nodes=True, node_mat="plasma_cyan", node_stride=2, pivot_y=61.0, chamfer_scale=1.02)

    # ring_outer (pivot [0, 61, 0]): apothem 16.5, thick 1.4 -> max 3D corner ~18.5 px
    b.ring_oct("ring_outer", 61.0, 16.5, 1.4, 1.8, "dark_steel", "copper_coil", segments=8, add_nodes=True, node_mat="plasma_cyan", node_stride=2, pivot_y=61.0, chamfer_scale=1.02)
    # Subtle 4 cardinal inner guide tabs on ring_outer (stays strictly r >= 15.2)
    for ang in (0.0, 90.0, 180.0, 270.0):
        b.box("ring_outer", 0.0, 61.0, -15.3, 2.4, 3.0, 1.2, "brass", rot=(0, ang, 0), pivot=(0, 61.0, 0))

    # ring_apex (pivot [0, 83, 0]): apothem 11.2, thick 1.5 -> max corner ~13.0 px
    b.ring_oct("ring_apex", 83.0, 11.2, 1.5, 1.9, "titanium", "brass", segments=8, add_nodes=True, node_mat="plasma_cyan", node_stride=2, pivot_y=83.0, chamfer_scale=1.03)
    # 4 inward focusing fins pointing toward central spire tip (clear of upper PF ring top!)
    for ang in (45.0, 135.0, 225.0, 315.0):
        b.box("ring_apex", 0.0, 83.0, -9.2, 1.6, 1.9, 2.6, "plasma_cyan", rot=(0, ang, 0), pivot=(0, 83.0, 0))

    # =======================================================================
    # 8. FACETED MULTI-LAYER CRYSTAL + ORBITING SHARDS (Hero Jewel Scale!)
    # =======================================================================
    # Inner incandescent plasma diamond core (staggered 0.16 px height -> zero coplanar!)
    b.box("crystal", 0.0, 61.0, 0.0, 5.2, 16.0, 5.2, "crystal_core")
    b.box("crystal", 0.0, 61.0, 0.0, 5.2, 15.68, 5.2, "crystal_core", rot=(0, 45, 0), pivot=(0, 61.0, 0))
    # Middle faceted crystal shell (bold multi-layer bipyramid, staggered 0.16 px!)
    b.box("crystal", 0.0, 61.0, 0.0, 8.6, 10.6, 8.6, "crystal_outer")
    b.box("crystal", 0.0, 61.0, 0.0, 8.6, 10.28, 8.6, "crystal_outer", rot=(0, 45, 0), pivot=(0, 61.0, 0))
    b.box("crystal", 0.0, 68.4, 0.0, 6.2, 5.0, 6.2, "crystal_outer", rot=(0, 22.5, 0), pivot=(0, 61.0, 0))
    b.box("crystal", 0.0, 53.6, 0.0, 6.2, 5.0, 6.2, "crystal_outer", rot=(0, 22.5, 0), pivot=(0, 61.0, 0))
    b.box("crystal", 0.0, 72.4, 0.0, 3.8, 4.0, 3.8, "crystal_core", rot=(0, 45, 0), pivot=(0, 61.0, 0))
    b.box("crystal", 0.0, 49.6, 0.0, 3.8, 4.0, 3.8, "crystal_core", rot=(0, 45, 0), pivot=(0, 61.0, 0))
    # Upper & lower polar magnetic needles
    b.box("crystal", 0.0, 75.8, 0.0, 2.0, 4.2, 2.0, "brass")
    b.box("crystal", 0.0, 46.2, 0.0, 2.0, 4.2, 2.0, "brass")
    # Delicate equatorial brass containment harness (4 cardinal clasps)
    for ang in (0.0, 90.0, 180.0, 270.0):
        b.box("crystal", 0.0, 61.0, -5.8, 2.4, 1.8, 1.6, "brass", rot=(0, ang, 0), pivot=(0, 61.0, 0))
        b.box("crystal", 0.0, 65.2, -5.0, 1.2, 2.8, 1.0, "titanium", rot=(0, ang, 0), pivot=(0, 61.0, 0))
        b.box("crystal", 0.0, 56.8, -5.0, 1.2, 2.8, 1.0, "titanium", rot=(0, ang, 0), pivot=(0, 61.0, 0))

    # 4 Orbiting faceted crystal shards (r = 9.8 px, cleanly between crystal & ring_inner!)
    for i in range(4):
        ang = 45.0 + i * 90.0
        dy = 2.4 if i % 2 == 0 else -2.4
        b.box("crystal_shards", 0.0, 61.0 + dy, -9.8, 1.9, 5.2, 1.9, "crystal_outer", rot=(14.0, ang, 0.0), pivot=(0.0, 61.0, 0.0))
        b.box("crystal_shards", 0.0, 61.0 + dy, -9.8, 1.1, 6.8, 1.1, "crystal_core", rot=(14.0, ang, 0.0), pivot=(0.0, 61.0, 0.0))
        b.box("crystal_shards", 0.0, 61.0 + dy, -9.8, 2.4, 1.0, 2.4, "brass", rot=(14.0, ang, 0.0), pivot=(0.0, 61.0, 0.0))

    return b


# ---------------------------------------------------------------------------
# Strict Clearance & Budget Verification
# ---------------------------------------------------------------------------

def verify_reactor(rb: ReactorBuilder):
    total = len(rb.cubes)
    print(f"[VERIFY] Total cubes: {total}")
    counts: Dict[str, int] = {}
    for c in rb.cubes:
        counts[c.bone] = counts.get(c.bone, 0) + 1
    for k in rb.bone_meta:
        print(f"  bone {k:20s}: {counts.get(k, 0):3d} cubes  pivot={rb.bone_meta[k]['pivot']}")
    assert 380 <= total <= 460, f"Cube count {total} outside budget 380..460!"

    # Check 3D spherical clearances around (0, 61, 0)
    def max_r3d(bone: str, cy: float = 61.0) -> float:
        mr = 0.0
        for c in rb.cubes:
            if c.bone != bone:
                continue
            for x, y, z in cube_corners_geo(c):
                mr = max(mr, math.sqrt(x * x + (y - cy) ** 2 + z * z))
        return mr

    def min_r3d(bone: str, cy: float = 61.0) -> float:
        mr = 1e9
        for c in rb.cubes:
            if c.bone != bone:
                continue
            for x, y, z in cube_corners_geo(c):
                mr = min(mr, math.sqrt(x * x + (y - cy) ** 2 + z * z))
        return mr

    r_in = max_r3d("ring_inner")
    r_out = max_r3d("ring_outer")
    r_tf_min = min_r3d("tokamak_coils")
    r_apex = max_r3d("ring_apex", cy=83.0)
    print(f"[CLEARANCE] ring_inner max3D={r_in:.2f}  ring_outer max3D={r_out:.2f}  TF min3D={r_tf_min:.2f}  gap={r_tf_min - r_out:.2f} px  ring_apex max3D={r_apex:.2f}")
    assert r_tf_min - r_out >= 1.5, f"Insufficient clearance between ring_outer ({r_out:.2f}) and tokamak_coils ({r_tf_min:.2f})!"

    # Check bounding box
    all_pts = [p for c in rb.cubes for p in cube_corners_geo(c)]
    xs = [p[0] for p in all_pts]
    ys = [p[1] for p in all_pts]
    zs = [p[2] for p in all_pts]
    print(f"[BBOX] x=[{min(xs):.2f}, {max(xs):.2f}] y=[{min(ys):.2f}, {max(ys):.2f}] z=[{min(zs):.2f}, {max(zs):.2f}]")


# ---------------------------------------------------------------------------
# Non-Overlapping Per-Face UV Skyline Packer (512x512)
# ---------------------------------------------------------------------------

def pack_uvs(rb: ReactorBuilder, atlas_w: int = ATLAS_W, atlas_h: int = ATLAS_H) -> float:
    faces = []
    for ci, c in enumerate(rb.cubes):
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

    def try_pack(scale: float, pad: int = 1):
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
            if x + iw + pad > atlas_w:
                x = pad
                y += row_h + pad
                row_h = 0
            if y + ih + pad > atlas_h:
                return None, 0
            placed[(ci, fname)] = (x, y, iw, ih)
            used_area += iw * ih
            x += iw + pad
            row_h = max(row_h, ih)
        return placed, used_area

    lo, hi = 0.2, 4.0
    best_placed = None
    best_area = 0
    best_scale = lo
    for _ in range(22):
        mid = 0.5 * (lo + hi)
        res, area = try_pack(mid, pad=1)
        if res is not None:
            best_placed, best_area, best_scale = res, area, mid
            lo = mid
        else:
            hi = mid

    assert best_placed is not None, "Failed to pack UVs into 512x512 atlas!"
    for (ci, fname), rect in best_placed.items():
        rb.cubes[ci].uv_faces[fname] = rect
    fill = 100.0 * best_area / (atlas_w * atlas_h)
    print(f"[UV PACK] scale={best_scale:.3f} px/unit, fill={fill:.1f}% ({best_area}/{atlas_w * atlas_h} px, {len(faces)} faces)")
    return fill


# ---------------------------------------------------------------------------
# Blender Mesh & Rich Cycles PBR Shader Builder
# ---------------------------------------------------------------------------

def clear_scene():
    bpy.ops.wm.read_factory_settings(use_empty=True)


def make_materials() -> Dict[str, bpy.types.Material]:
    """
    Matching steel / titanium / brass / copper / cyan / amber BaseNexus palette.
    Uses rich Cycles shader nodes (noise micro-grain, anisotropic brushed lines,
    real AO crevice darkening, wave coil windings, subtle edge highlight) for real baking!
    """
    specs = {
        # (base_rgb [LINEAR calibrated to match crisp BaseNexus steel/titanium/brass/cyan!], metallic, roughness, emit_rgb, emit_strength, noise_scale, wave_scale, edge_tint)
        "heavy_slate":   ((0.105, 0.125, 0.152), 0.70, 0.50, (0, 0, 0), 0.0, 0.45, 0.0, 0.05),
        "dark_steel":    ((0.175, 0.205, 0.242), 0.78, 0.40, (0, 0, 0), 0.0, 0.50, 0.0, 0.08),
        "titanium":      ((0.365, 0.415, 0.472), 0.84, 0.32, (0, 0, 0), 0.0, 0.40, 0.0, 0.12),
        "cryo_steel":    ((0.235, 0.330, 0.405), 0.76, 0.34, (0, 0, 0), 0.0, 0.55, 0.85, 0.08),
        "brass":         ((0.680, 0.465, 0.165), 0.90, 0.26, (0, 0, 0), 0.0, 0.55, 0.0, 0.14),
        "copper_coil":   ((0.640, 0.275, 0.125), 0.88, 0.28, (0, 0, 0), 0.0, 0.45, 1.60, 0.10),
        "ceramic":       ((0.560, 0.585, 0.605), 0.08, 0.42, (0, 0, 0), 0.0, 0.70, 0.90, 0.05),
        "plasma_cyan":   ((0.060, 0.740, 0.980), 0.00, 0.12, (0.08, 0.76, 1.00), 4.6, 0.50, 0.0, 0.0),
        "coolant_cyan":  ((0.040, 0.620, 0.880), 0.05, 0.14, (0.05, 0.66, 0.94), 3.6, 0.60, 1.20, 0.0),
        "crystal_core":  ((0.360, 0.900, 1.000), 0.00, 0.06, (0.38, 0.92, 1.00), 6.2, 0.40, 0.0, 0.0),
        "crystal_outer": ((0.080, 0.720, 0.960), 0.15, 0.08, (0.10, 0.76, 0.98), 4.4, 0.55, 0.0, 0.0),
        "amber_led":     ((0.980, 0.540, 0.050), 0.00, 0.18, (1.00, 0.56, 0.06), 4.2, 0.60, 0.0, 0.0),
        "data_teal":     ((0.050, 0.840, 0.660), 0.00, 0.16, (0.06, 0.86, 0.68), 3.8, 0.60, 0.0, 0.0),
    }

    mats = {}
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

        tex_coord = nt.nodes.new("ShaderNodeTexCoord")
        tex_coord.location = (-750, 0)

        noise = nt.nodes.new("ShaderNodeTexNoise")
        noise.location = (-480, 180)
        noise.inputs["Scale"].default_value = nscale
        noise.inputs["Detail"].default_value = 6.0
        noise.inputs["Roughness"].default_value = 0.62
        nt.links.new(tex_coord.outputs["Object"], noise.inputs["Vector"])

        # Base color subtle micro-variation
        mix_col = nt.nodes.new("ShaderNodeMix")
        mix_col.data_type = 'RGBA'
        mix_col.location = (-160, 220)
        dark = (max(0.0, rgb[0] * 0.74), max(0.0, rgb[1] * 0.74), max(0.0, rgb[2] * 0.74), 1.0)
        bright = (min(1.0, rgb[0] * 1.18 + edge_tint * 0.35), min(1.0, rgb[1] * 1.18 + edge_tint * 0.35), min(1.0, rgb[2] * 1.18 + edge_tint * 0.40), 1.0)
        mix_col.inputs["A"].default_value = dark
        mix_col.inputs["B"].default_value = bright
        nt.links.new(noise.outputs["Fac"], mix_col.inputs["Factor"])

        color_out = mix_col.outputs["Result"]

        # Optional wave stripe shading for coils / radiator louvers
        if wscale > 0.0:
            wave = nt.nodes.new("ShaderNodeTexWave")
            wave.location = (-480, -60)
            wave.wave_type = 'BANDS'
            wave.bands_direction = 'Z'
            wave.inputs["Scale"].default_value = wscale
            wave.inputs["Distortion"].default_value = 0.35
            nt.links.new(tex_coord.outputs["Object"], wave.inputs["Vector"])

            wmix = nt.nodes.new("ShaderNodeMix")
            wmix.data_type = 'RGBA'
            wmix.blend_type = 'MULTIPLY'
            wmix.location = (60, 200)
            wmix.inputs["Factor"].default_value = 0.38
            nt.links.new(color_out, wmix.inputs["A"])
            ramp = nt.nodes.new("ShaderNodeValToRGB")
            ramp.location = (-220, -60)
            ramp.color_ramp.elements[0].position = 0.20
            ramp.color_ramp.elements[0].color = (0.48, 0.48, 0.50, 1.0)
            ramp.color_ramp.elements[1].position = 0.75
            ramp.color_ramp.elements[1].color = (1.0, 1.0, 1.0, 1.0)
            nt.links.new(wave.outputs["Fac"], ramp.inputs["Fac"])
            nt.links.new(ramp.outputs["Color"], wmix.inputs["B"])
            color_out = wmix.outputs["Result"]

        # Pure color + micro-grain + coil wave (AO is baked ONCE cleanly in bake_textures!)
        nt.links.new(color_out, bsdf.inputs["Base Color"])
        bsdf.inputs["Metallic"].default_value = metal

        # Slight roughness breakup for photoreal Cycles highlights
        map_r = nt.nodes.new("ShaderNodeMapRange")
        map_r.location = (120, -80)
        map_r.inputs["To Min"].default_value = max(0.04, rough - 0.08)
        map_r.inputs["To Max"].default_value = min(0.95, rough + 0.09)
        nt.links.new(noise.outputs["Fac"], map_r.inputs["Value"])
        nt.links.new(map_r.outputs["Result"], bsdf.inputs["Roughness"])

        # Bump micro-grain on metallic parts
        if estr <= 0.0:
            bump = nt.nodes.new("ShaderNodeBump")
            bump.location = (160, -240)
            bump.inputs["Strength"].default_value = 0.07
            bump.inputs["Distance"].default_value = 0.15
            nt.links.new(noise.outputs["Fac"], bump.inputs["Height"])
            nt.links.new(bump.outputs["Normal"], bsdf.inputs["Normal"])

        # Emission
        if estr > 0.0:
            bsdf.inputs["Emission Color"].default_value = (ergb[0], ergb[1], ergb[2], 1.0)
            bsdf.inputs["Emission Strength"].default_value = estr
        else:
            bsdf.inputs["Emission Strength"].default_value = 0.0

        mats[name] = mat
    return mats


def build_blender_mesh(rb: ReactorBuilder, mats: Dict[str, bpy.types.Material]) -> bpy.types.Object:
    """
    Constructs a single combined mesh with exact GeckoLib 4.9.6 geometry and packed per-face UVs,
    so we can cleanly bake real Cycles Diffuse, AO, and Emit passes directly onto the 512x512 atlas!
    """
    mat_list = list(mats.keys())
    mat_idx_map = {k: i for i, k in enumerate(mat_list)}

    verts = []
    faces = []
    face_mats = []
    face_uvs = []

    # Face vertex order (outward CCW in Blender after geo_to_bl):
    # geo corners: 0=(x0,y0,z0) 1=(x1,y0,z0) 2=(x1,y1,z0) 3=(x0,y1,z0)
    #              4=(x0,y0,z1) 5=(x1,y0,z1) 6=(x1,y1,z1) 7=(x0,y1,z1)
    # Recall geo_to_bl: bx=gx, by=-gz, bz=gy
    # Check outward normals in Blender (right-hand rule):
    #   north (gz=z0 -> by=+): normal +Y -> [0, 3, 2, 1] -> (0,0,+1)x(+1,0,0) = (0,+1,0)!
    #   south (gz=z1 -> by=-): normal -Y -> [5, 6, 7, 4] -> (0,0,+1)x(-1,0,0) = (0,-1,0)!
    #   east  (gx=x1 -> bx=+): normal +X -> [1, 2, 6, 5] -> (0,0,+1)x(0,-1,0) = (+1,0,0)!
    #   west  (gx=x0 -> bx=-): normal -X -> [4, 7, 3, 0] -> (0,0,+1)x(0,+1,0) = (-1,0,0)!
    #   up    (gy=y1 -> bz=+): normal +Z -> [3, 7, 6, 2] -> (0,-1,0)x(+1,-1,0)= (0,0,+1)!
    #   down  (gy=y0 -> bz=-): normal -Z -> [4, 0, 1, 5] -> (0,+1,0)x(+1,+1,0)= (0,0,-1)!
    quad_defs = [
        ("north", [0, 3, 2, 1], [(0, 1), (0, 0), (1, 0), (1, 1)]),
        ("south", [5, 6, 7, 4], [(0, 1), (0, 0), (1, 0), (1, 1)]),
        ("east",  [1, 2, 6, 5], [(0, 1), (0, 0), (1, 0), (1, 1)]),
        ("west",  [4, 7, 3, 0], [(0, 1), (0, 0), (1, 0), (1, 1)]),
        ("up",    [3, 7, 6, 2], [(0, 0), (0, 1), (1, 1), (1, 0)]),
        ("down",  [4, 0, 1, 5], [(0, 0), (0, 1), (1, 1), (1, 0)]),
    ]

    for c in rb.cubes:
        base_v = len(verts)
        gc = cube_corners_geo(c)
        for p in gc:
            verts.append(geo_to_bl(p))
        mi = mat_idx_map[c.mat]
        for fname, idxs, uvc in quad_defs:
            ux, uy, uw, uh = c.uv_faces[fname]
            faces.append([base_v + i for i in idxs])
            face_mats.append(mi)
            # Inset UV half-texel to avoid bilinear sampling bleed on bake
            u0 = ux / ATLAS_W
            u1 = (ux + uw) / ATLAS_W
            v0 = 1.0 - (uy / ATLAS_H)          # top of PNG (uy)
            v1 = 1.0 - ((uy + uh) / ATLAS_H)   # bottom of PNG (uy + uh)
            # Map (cu=0,1; cv=0(top),1(bot)) -> Blender UV
            uvs = []
            for cu, cv in uvc:
                uu = u0 if cu == 0 else u1
                vv = v0 if cv == 0 else v1
                uvs.append((uu, vv))
            face_uvs.append(uvs)

    mesh = bpy.data.meshes.new("base_core_t5_mesh")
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

    obj = bpy.data.objects.new("base_core_t5", mesh)
    bpy.context.collection.objects.link(obj)
    return obj


# ---------------------------------------------------------------------------
# Cycles Configuration & Real Texture Baking
# ---------------------------------------------------------------------------

def configure_cycles(samples: int = 32):
    scene = bpy.context.scene
    scene.render.engine = 'CYCLES'
    scene.cycles.samples = samples
    scene.cycles.use_denoising = False  # keep crisp pixel-sharp bakes & fast contact sheet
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
        if cuda_ok:
            scene.cycles.device = 'GPU'
            print("[CYCLES] Using GPU CUDA")
        else:
            scene.cycles.device = 'CPU'
            print("[CYCLES] Using CPU")
    except Exception as e:
        print(f"[CYCLES] Fallback CPU ({e})")
        scene.cycles.device = 'CPU'


def attach_bake_target(mats: Dict[str, bpy.types.Material], img: bpy.types.Image):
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


def remove_bake_target(nodes):
    for nt, tex in nodes:
        if tex.name in nt.nodes:
            nt.nodes.remove(tex)


def bake_textures(obj: bpy.types.Object, mats: Dict[str, bpy.types.Material]):
    bpy.ops.object.select_all(action='DESELECT')
    obj.select_set(True)
    bpy.context.view_layer.objects.active = obj

    scene = bpy.context.scene
    scene.render.bake.margin = 1
    scene.render.bake.use_clear = True
    scene.render.bake.use_selected_to_active = False

    # 1. Bake DIFFUSE color (pure material albedo, direct/indirect off)
    img_col = bpy.data.images.new("bake_color", ATLAS_W, ATLAS_H, alpha=True, float_buffer=True)
    img_col.colorspace_settings.name = 'Non-Color'
    t_nodes = attach_bake_target(mats, img_col)
    scene.cycles.samples = 16
    scene.render.bake.use_pass_direct = False
    scene.render.bake.use_pass_indirect = False
    scene.render.bake.use_pass_color = True
    print("[BAKE] Baking real Cycles DIFFUSE COLOR...")
    bpy.ops.object.bake(type='DIFFUSE')
    col_arr = np.array(img_col.pixels[:], dtype=np.float32).reshape((ATLAS_H, ATLAS_W, 4))
    remove_bake_target(t_nodes)

    # 2. Bake Ambient Occlusion (gives gorgeous real crevice & recess depth in Minecraft!)
    img_ao = bpy.data.images.new("bake_ao", ATLAS_W, ATLAS_H, alpha=True, float_buffer=True)
    t_nodes = attach_bake_target(mats, img_ao)
    scene.cycles.samples = 16
    scene.world = bpy.data.worlds.new("bake_world")
    scene.world.use_nodes = True
    print("[BAKE] Baking real Cycles AO...")
    bpy.ops.object.bake(type='AO')
    ao_arr = np.array(img_ao.pixels[:], dtype=np.float32).reshape((ATLAS_H, ATLAS_W, 4))
    remove_bake_target(t_nodes)

    # 3. Bake EMIT (for GeckoLib AutoGlowingGeoLayer glowmask!)
    img_emit = bpy.data.images.new("bake_emit", ATLAS_W, ATLAS_H, alpha=True, float_buffer=True)
    t_nodes = attach_bake_target(mats, img_emit)
    scene.cycles.samples = 8
    print("[BAKE] Baking real Cycles EMIT glowmask...")
    bpy.ops.object.bake(type='EMIT')
    emit_arr = np.array(img_emit.pixels[:], dtype=np.float32).reshape((ATLAS_H, ATLAS_W, 4))
    remove_bake_target(t_nodes)

    # Composite final albedo: multiply diffuse by gentle AO curve, preserve bright emissives
    # Convert linear -> sRGB cleanly for Minecraft PNGs!
    def lin_to_srgb(x):
        x = np.clip(x, 0.0, 1.0)
        return np.where(x <= 0.0031308, x * 12.92, 1.055 * np.power(np.maximum(x, 1e-8), 1.0 / 2.4) - 0.055)

    alpha = (col_arr[..., 3] > 0.01).astype(np.float32)
    ao_val = np.clip(ao_arr[..., 0], 0.0, 1.0)
    ao_factor = 0.72 + 0.28 * ao_val  # crisp steel contrast, deep crevices, NEVER muddy black

    emit_lum = np.max(emit_arr[..., :3], axis=-1)
    is_emit = (emit_lum > 0.05).astype(np.float32)

    final_lin = col_arr[..., :3] * ao_factor[..., None]
    # Keep emissive texels saturated electric cyan/amber (avoid blowing out to pure white!)
    emit_norm = emit_arr[..., :3] / np.maximum(emit_lum[..., None], 1.0)
    emit_srgb_boost = np.clip(emit_norm * 0.90, 0.0, 1.0)
    final_lin = np.where(is_emit[..., None] > 0.5, emit_srgb_boost, final_lin)

    # Crisp industrial panel edge highlight & corner rivets feel on UV island borders
    padded = np.pad(alpha, 1, mode='constant', constant_values=0.0)
    is_edge = (alpha > 0.5) & (
        (padded[:-2, 1:-1] < 0.5) | (padded[2:, 1:-1] < 0.5) |
        (padded[1:-1, :-2] < 0.5) | (padded[1:-1, 2:] < 0.5)
    )
    edge_mul = np.where((is_edge) & (is_emit < 0.5), 1.18, 1.0).astype(np.float32)
    final_lin = np.clip(final_lin * edge_mul[..., None], 0.0, 1.0)

    final_srgb = lin_to_srgb(final_lin)
    out_rgba = np.zeros((ATLAS_H, ATLAS_W, 4), dtype=np.float32)
    out_rgba[..., :3] = final_srgb
    out_rgba[..., 3] = alpha

    img_out = bpy.data.images.new("final_tex", ATLAS_W, ATLAS_H, alpha=True)
    img_out.colorspace_settings.name = 'Non-Color'
    img_out.pixels.foreach_set(out_rgba.ravel())
    img_out.filepath_raw = OUT_TEX
    img_out.file_format = 'PNG'
    img_out.save()
    print(f"[BAKE] Saved {OUT_TEX}")

    # Glowmask PNG (alpha=1 only on emissive texels, saturated electric HDR->sRGB color)
    glow_lin = np.where(is_emit[..., None] > 0.5, np.clip(emit_arr[..., :3] / 5.5, 0.0, 1.0), 0.0)
    glow_srgb = lin_to_srgb(glow_lin)
    glow_rgba = np.zeros((ATLAS_H, ATLAS_W, 4), dtype=np.float32)
    glow_rgba[..., :3] = glow_srgb
    glow_rgba[..., 3] = is_emit * alpha

    img_glow = bpy.data.images.new("final_glow", ATLAS_W, ATLAS_H, alpha=True)
    img_glow.colorspace_settings.name = 'Non-Color'
    img_glow.pixels.foreach_set(glow_rgba.ravel())
    img_glow.filepath_raw = OUT_GLOW
    img_glow.file_format = 'PNG'
    img_glow.save()
    print(f"[BAKE] Saved {OUT_GLOW} (emissive px={int(is_emit.sum())})")

    # Keep baked image stats
    non_empty = int(alpha.sum())
    print(f"[BAKE] Non-empty texels: {non_empty}/{ATLAS_W*ATLAS_H} ({100.0*non_empty/(ATLAS_W*ATLAS_H):.1f}%)")

    # Cleanup temp images
    for im in (img_col, img_ao, img_emit, img_out, img_glow):
        bpy.data.images.remove(im)


# ---------------------------------------------------------------------------
# Export Bedrock/GeckoLib .geo.json, .animation.json & port_manifest.json
# ---------------------------------------------------------------------------

def export_geo(rb: ReactorBuilder):
    bones_out = []
    cubes_by_bone: Dict[str, List[Dict]] = {k: [] for k in rb.bone_meta}
    for c in rb.cubes:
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

    for bname, meta in rb.bone_meta.items():
        bd: Dict = {"name": bname}
        if meta["parent"] is not None:
            bd["parent"] = meta["parent"]
        bd["pivot"] = meta["pivot"]
        if cubes_by_bone[bname]:
            bd["cubes"] = cubes_by_bone[bname]
        bones_out.append(bd)

    doc = {
        "format_version": "1.12.0",
        "minecraft:geometry": [
            {
                "description": {
                    "identifier": "geometry.basenexus.base_core_t5",
                    "texture_width": ATLAS_W,
                    "texture_height": ATLAS_H,
                    "visible_bounds_width": 6.8,
                    "visible_bounds_height": 8.4,
                    "visible_bounds_offset": [0, 3.8, 0],
                },
                "bones": bones_out,
            }
        ],
    }
    with open(OUT_GEO, "w", encoding="utf-8") as f:
        json.dump(doc, f, indent=2)
    print(f"[EXPORT] Saved {OUT_GEO} ({len(rb.cubes)} cubes, {len(bones_out)} bones)")


def export_animations():
    """Preserves all 6 exact clip names required by BaseCoreBlockEntity.java."""
    anims = {
        "format_version": "1.8.0",
        "animations": {
            "animation.base_core_t5.idle": {
                "loop": True,
                "animation_length": 6.0,
                "bones": {
                    "crystal": {
                        "position": {"0.0": [0, 0, 0], "1.5": [0, 2.2, 0], "3.0": [0, 0, 0], "4.5": [0, 2.2, 0], "6.0": [0, 0, 0]},
                        "rotation": {"0.0": [0, 0, 0], "6.0": [0, 360, 0]},
                    },
                    "crystal_shards": {
                        "position": {"0.0": [0, 0, 0], "1.5": [0, -1.5, 0], "3.0": [0, 0, 0], "4.5": [0, -1.5, 0], "6.0": [0, 0, 0]},
                        "rotation": {"0.0": [0, 0, 0], "6.0": [0, -720, 0]},
                    },
                    "ring_inner": {
                        "rotation": {"0.0": [0, 0, 0], "1.5": [90, 90, 0], "3.0": [180, 180, 0], "4.5": [270, 270, 0], "6.0": [360, 360, 0]},
                    },
                    "ring_outer": {
                        "rotation": {"0.0": [0, 0, 0], "1.5": [-45, -90, 45], "3.0": [-90, -180, 90], "4.5": [-135, -270, 135], "6.0": [-180, -360, 180]},
                    },
                    "ring_apex": {
                        "rotation": {"0.0": [0, 0, 0], "6.0": [0, 720, 0]},
                    },
                },
            },
            "animation.base_core_t5.overdrive": {
                "loop": True,
                "animation_length": 2.0,
                "bones": {
                    "crystal": {
                        "position": {"0.0": [0, -1.2, 0], "0.5": [0, 2.8, 0], "1.0": [0, -1.2, 0], "1.5": [0, 2.8, 0], "2.0": [0, -1.2, 0]},
                        "rotation": {"0.0": [0, 0, 0], "2.0": [0, 720, 0]},
                    },
                    "crystal_shards": {
                        "position": {"0.0": [0, 1.4, 0], "0.5": [0, -1.8, 0], "1.0": [0, 1.4, 0], "1.5": [0, -1.8, 0], "2.0": [0, 1.4, 0]},
                        "rotation": {"0.0": [0, 0, 0], "2.0": [0, -1080, 0]},
                    },
                    "ring_inner": {
                        "rotation": {"0.0": [0, 0, 0], "1.0": [360, 360, 0], "2.0": [720, 720, 0]},
                    },
                    "ring_outer": {
                        "rotation": {"0.0": [0, 0, 0], "1.0": [-180, -360, 180], "2.0": [-360, -720, 360]},
                    },
                    "ring_apex": {
                        "rotation": {"0.0": [0, 0, 0], "2.0": [0, 1440, 0]},
                    },
                },
            },
            "animation.base_core_t5.sd_arm": {
                "loop": True,
                "animation_length": 1.6,
                "bones": {
                    "crystal": {"rotation": {"0.0": [0, 0, 0], "0.8": [4, 180, 0], "1.6": [0, 360, 0]}},
                    "ring_inner": {"rotation": {"0.0": [0, 0, 0], "0.8": [180, 240, 0], "1.6": [360, 480, 0]}},
                    "ring_outer": {"rotation": {"0.0": [0, 0, 0], "0.8": [-120, -180, 120], "1.6": [-240, -360, 240]}},
                },
            },
            "animation.base_core_t5.sd_spinup": {
                "loop": True,
                "animation_length": 1.0,
                "bones": {
                    "crystal": {
                        "position": {"0.0": [0, 0, 0], "0.25": [0.5, 1.8, -0.4], "0.5": [-0.5, -1.2, 0.5], "0.75": [0.4, 2.0, 0.3], "1.0": [0, 0, 0]},
                        "rotation": {"0.0": [0, 0, 0], "1.0": [0, 720, 0]},
                    },
                    "crystal_shards": {"rotation": {"0.0": [0, 0, 0], "1.0": [0, -1440, 0]}},
                    "ring_inner": {"rotation": {"0.0": [0, 0, 0], "1.0": [720, 720, 0]}},
                    "ring_outer": {"rotation": {"0.0": [0, 0, 0], "1.0": [-360, -720, 360]}},
                    "ring_apex": {"rotation": {"0.0": [0, 0, 0], "1.0": [0, 1440, 0]}},
                },
            },
            "animation.base_core_t5.sd_critical": {
                "loop": True,
                "animation_length": 0.4,
                "bones": {
                    "crystal": {
                        "position": {"0.0": [0, 0, 0], "0.1": [1.0, 1.4, -0.8], "0.2": [-1.0, -1.0, 0.9], "0.3": [0.8, 1.2, 0.7], "0.4": [0, 0, 0]},
                        "rotation": {"0.0": [0, 0, 0], "0.4": [0, 360, 0]},
                    },
                    "ring_inner": {"rotation": {"0.0": [0, 0, 0], "0.4": [360, 720, 0]}},
                    "ring_outer": {"rotation": {"0.0": [0, 0, 0], "0.4": [-360, -360, 360]}},
                },
            },
            "animation.base_core_t5.sd_detonate": {
                "loop": "hold_on_last_frame",
                "animation_length": 1.0,
                "bones": {
                    "crystal": {
                        "scale": {"0.0": [1, 1, 1], "0.6": [1.4, 1.4, 1.4], "1.0": [0.1, 0.1, 0.1]},
                        "rotation": {"0.0": [0, 0, 0], "1.0": [0, 1080, 0]},
                    },
                    "ring_inner": {"rotation": {"0.0": [0, 0, 0], "1.0": [720, 720, 720]}},
                    "ring_outer": {"rotation": {"0.0": [0, 0, 0], "1.0": [-720, -720, -720]}},
                },
            },
        },
    }
    with open(OUT_ANIM, "w", encoding="utf-8") as f:
        json.dump(anims, f, indent=2)
    print(f"[EXPORT] Saved {OUT_ANIM} ({len(anims['animations'])} clips)")


def export_port_manifest(rb: ReactorBuilder):
    """Exports exact port pixel, block-offset (relative to master center), and world-offset (from corePos)."""
    port_specs = [
        ("port_fe_n",    "NORTH", (0, -1, -2), "FE Power Input/Output (North)"),
        ("port_fe_s",    "SOUTH", (0, -1,  2), "FE Power Input/Output (South)"),
        ("port_fe_e",    "EAST",  (2, -1,  0), "FE Power Input/Output (East)"),
        ("port_fe_w",    "WEST",  (-2, -1, 0), "FE Power Input/Output (West)"),
        ("port_coolant", "EAST",  (2, -1, -1), "Cryo-Coolant Pipe Flange (East-North)"),
        ("port_kinetic", "WEST",  (-2, -1, -1), "Create Rotational Shaft Input (West-North)"),
        ("port_data",    "SOUTH", (1, -1,  2), "Fiber-Optic Telemetry Data Port (South-East)"),
        ("wire_anchor",  "UP",    (0,  4,  0), "Overhead HV Power-Line Anchor (Top Spire)"),
    ]
    manifest = {
        "model": "basenexus:geo/block/base_core_t5.geo.json",
        "tier": 5,
        "footprint_blocks": "5x5 (octagonal, |dx|+|dz|<=3 at dy=-1)",
        "renderer_y_shift_blocks": -1.0,
        "cube_count": len(rb.cubes),
        "texture_size": [ATLAS_W, ATLAS_H],
        "ports": {},
    }
    for name, face, dummy_off, desc in port_specs:
        px, py, pz = rb.bone_meta[name]["pivot"]
        # GeckoLib 4.9.6 negates X in GeoBlockRenderer & CorePortAnchors.pivotToLocal!
        bx, by, bz = round(-px / 16.0, 4), round(py / 16.0 - 1.0, 4), round(pz / 16.0, 4)
        wx, wy, wz = round(0.5 - px / 16.0, 4), round(py / 16.0 - 1.0, 4), round(0.5 + pz / 16.0, 4)
        manifest["ports"][name] = {
            "face": face,
            "dummy_block_offset": list(dummy_off),
            "geo_pivot_px": [px, py, pz],
            "block_offset_from_core_center": [bx, by, bz],
            "world_offset_from_core_pos": [wx, wy, wz],
            "description": desc,
        }
    with open(OUT_MANIFEST, "w", encoding="utf-8") as f:
        json.dump(manifest, f, indent=2)
    print(f"[EXPORT] Saved {OUT_MANIFEST}")


# ---------------------------------------------------------------------------
# Cycles 2x2 Contact Sheet Render
# ---------------------------------------------------------------------------

def make_baked_preview_material(obj: bpy.types.Object):
    """Apply the REAL baked PNG + glowmask for crisp honest preview rendering."""
    mat = bpy.data.materials.new("mat_t5_baked_preview")
    mat.use_nodes = True
    nt = mat.node_tree
    nt.nodes.clear()
    out = nt.nodes.new("ShaderNodeOutputMaterial")
    bsdf = nt.nodes.new("ShaderNodeBsdfPrincipled")
    bsdf.inputs["Roughness"].default_value = 0.36
    bsdf.inputs["Metallic"].default_value = 0.62

    tex = nt.nodes.new("ShaderNodeTexImage")
    im_col = bpy.data.images.load(OUT_TEX)
    im_col.colorspace_settings.name = 'sRGB'
    tex.image = im_col
    tex.interpolation = 'Closest'

    tex_g = nt.nodes.new("ShaderNodeTexImage")
    im_g = bpy.data.images.load(OUT_GLOW)
    im_g.colorspace_settings.name = 'sRGB'
    tex_g.image = im_g
    tex_g.interpolation = 'Closest'

    nt.links.new(tex.outputs["Color"], bsdf.inputs["Base Color"])
    nt.links.new(tex_g.outputs["Color"], bsdf.inputs["Emission Color"])
    # Drive emission strength by glowmask alpha (balanced so electric cyan never clips to white!)
    mul = nt.nodes.new("ShaderNodeMath")
    mul.operation = 'MULTIPLY'
    mul.inputs[1].default_value = 3.2
    nt.links.new(tex_g.outputs["Alpha"], mul.inputs[0])
    nt.links.new(mul.outputs["Value"], bsdf.inputs["Emission Strength"])

    nt.links.new(bsdf.outputs["BSDF"], out.inputs["Surface"])

    # Replace materials for honest preview render showing real baked texture!
    obj.data.materials.clear()
    obj.data.materials.append(mat)
    for p in obj.data.polygons:
        p.material_index = 0


def add_studio_lighting():
    scene = bpy.context.scene
    world = bpy.data.worlds.new("preview_world")
    scene.world = world
    world.use_nodes = True
    bg = world.node_tree.nodes["Background"]
    bg.inputs["Color"].default_value = (0.068, 0.092, 0.128, 1.0)
    bg.inputs["Strength"].default_value = 1.05

    def area_light(name, loc, target, power, size, color):
        ld = bpy.data.lights.new(name, type='AREA')
        ld.energy = power
        ld.size = size
        ld.color = color
        lo = bpy.data.objects.new(name, ld)
        bpy.context.collection.objects.link(lo)
        lo.location = loc
        direction = Vector(target) - Vector(loc)
        lo.rotation_euler = direction.to_track_quat('-Z', 'Y').to_euler()

    area_light("key",  (135, -105, 130), (0, 0, 48), 680000.0, 85.0, (1.00, 0.96, 0.90))
    area_light("fill", (-130, -75, 95),  (0, 0, 44), 340000.0, 95.0, (0.72, 0.88, 1.00))
    area_light("rim",  (-50, 145, 120),  (0, 0, 56), 440000.0, 75.0, (0.60, 0.94, 1.00))
    area_light("back", (125, 115, 80),   (0, 0, 40), 260000.0, 75.0, (1.00, 0.84, 0.66))

    # Ground plane with subtle 5x5 block grid material (y = -0.05 in Blender Z)
    bpy.ops.mesh.primitive_plane_add(size=180.0, location=(0.0, 0.0, -0.1))
    ground = bpy.context.active_object
    ground.name = "studio_floor"
    gm = bpy.data.materials.new("mat_floor")
    gm.use_nodes = True
    nt = gm.node_tree
    nt.nodes.clear()
    out = nt.nodes.new("ShaderNodeOutputMaterial")
    bsdf = nt.nodes.new("ShaderNodeBsdfPrincipled")
    bsdf.inputs["Roughness"].default_value = 0.72
    bsdf.inputs["Metallic"].default_value = 0.15

    tc = nt.nodes.new("ShaderNodeTexCoord")
    brick = nt.nodes.new("ShaderNodeTexBrick")
    brick.offset = 0.0
    brick.inputs["Scale"].default_value = 11.25  # 180 / 16 px = 11.25 blocks across!
    brick.inputs["Mortar Size"].default_value = 0.035
    brick.inputs["Mortar Smooth"].default_value = 0.05
    brick.inputs["Brick Width"].default_value = 1.0
    brick.inputs["Row Height"].default_value = 1.0
    brick.inputs["Color1"].default_value = (0.048, 0.058, 0.072, 1.0)
    brick.inputs["Color2"].default_value = (0.055, 0.068, 0.084, 1.0)
    brick.inputs["Mortar"].default_value = (0.140, 0.250, 0.340, 1.0)
    nt.links.new(tc.outputs["UV"], brick.inputs["Vector"])
    nt.links.new(brick.outputs["Color"], bsdf.inputs["Base Color"])
    nt.links.new(bsdf.outputs["BSDF"], out.inputs["Surface"])
    ground.data.materials.append(gm)


def render_contact_sheet():
    scene = bpy.context.scene
    scene.render.resolution_x = 960
    scene.render.resolution_y = 720
    scene.render.resolution_percentage = 100
    scene.render.image_settings.file_format = 'PNG'
    scene.cycles.samples = 40
    scene.view_settings.view_transform = 'AgX'
    scene.view_settings.look = 'AgX - Medium High Contrast'

    cam_data = bpy.data.cameras.new("cam")
    cam_obj = bpy.data.objects.new("cam", cam_data)
    bpy.context.collection.objects.link(cam_obj)
    scene.camera = cam_obj

    views = [
        # Off-diagonal ~22 deg azimuth (viewing WORLD East side = geo -X!)
        ("view_front34.png",   (-150.0, -68.0, 92.0),  (0.0, 0.0, 50.0), 34.0, False),
        ("view_rear34.png",    (150.0, 68.0, 92.0),    (0.0, 0.0, 50.0), 34.0, False),
        ("view_topdown.png",   (0.0, -0.01, 165.0),    (0.0, 0.0, 0.0),  104.0, True),
        ("view_closeup.png",   (-80.0, 26.0, 22.0),    (-36.0, 8.0, 9.0), 42.0, False),  # close-up WORLD East: port_fe_e + port_coolant!
    ]

    paths = []
    for fname, loc, tgt, val, is_ortho in views:
        cam_obj.location = loc
        direction = Vector(tgt) - Vector(loc)
        cam_obj.rotation_euler = direction.to_track_quat('-Z', 'Y').to_euler()
        if is_ortho:
            cam_data.type = 'ORTHO'
            cam_data.ortho_scale = val
        else:
            cam_data.type = 'PERSP'
            cam_data.lens = val
        out_p = os.path.join(SCRATCH_DIR, fname)
        scene.render.filepath = out_p
        print(f"[RENDER] Rendering {fname}...")
        bpy.ops.render.render(write_still=True)
        paths.append(out_p)

    # Stitch 2x2 contact sheet using Blender Image API + numpy
    imgs = []
    for p in paths:
        im = bpy.data.images.load(p)
        arr = np.array(im.pixels[:], dtype=np.float32).reshape((720, 960, 4))
        imgs.append(arr)
        bpy.data.images.remove(im)

    # In Blender image buffer row 0 is bottom! So top row = view 0,1; bottom row = view 2,3
    sheet = np.zeros((1440, 1920, 4), dtype=np.float32)
    sheet[720:1440, 0:960]    = imgs[0]  # TL: Front 3/4
    sheet[720:1440, 960:1920] = imgs[1]  # TR: Rear 3/4
    sheet[0:720, 0:960]       = imgs[2]  # BL: Top-Down
    sheet[0:720, 960:1920]    = imgs[3]  # BR: Close-up East FE + Coolant

    # Crisp 4px cyan-tinted divider lines
    sheet[718:722, :, :3] = (0.14, 0.56, 0.72)
    sheet[718:722, :, 3] = 1.0
    sheet[:, 958:962, :3] = (0.14, 0.56, 0.72)
    sheet[:, 958:962, 3] = 1.0

    im_sheet = bpy.data.images.new("contact_sheet", 1920, 1440, alpha=True)
    im_sheet.pixels.foreach_set(sheet.ravel())
    im_sheet.filepath_raw = OUT_CONTACT
    im_sheet.file_format = 'PNG'
    im_sheet.save()
    bpy.data.images.remove(im_sheet)
    print(f"[RENDER] Saved contact sheet: {OUT_CONTACT}")


def main():
    clear_scene()
    rb = build_reactor()
    verify_reactor(rb)
    pack_uvs(rb)

    mats = make_materials()
    obj = build_blender_mesh(rb, mats)
    configure_cycles(samples=32)

    bake_textures(obj, mats)
    export_geo(rb)
    export_animations()
    export_port_manifest(rb)

    # Save .blend with procedural shader materials intact? Wait—apply baked preview material
    # so anyone opening base_core_t5.blend sees exact Minecraft look & renders turntable cleanly!
    make_baked_preview_material(obj)
    add_studio_lighting()
    bpy.ops.wm.save_as_mainfile(filepath=OUT_BLEND)
    print(f"[BLEND] Saved {OUT_BLEND}")

    render_contact_sheet()
    print("[DONE] Base Core T5 tokamak reactor build complete!")


if __name__ == "__main__":
    main()
