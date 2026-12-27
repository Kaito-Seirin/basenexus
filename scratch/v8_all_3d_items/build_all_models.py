"""
Goal 1 + Goal 2 generator for ALL BaseNexus item models:
  - Goal 1: Recalibrates `display` transforms on ALL 39 `minecraft:builtin/entity`
    models/item/*.json (4 Geo tablets, 5 Geo tools, 30 Geo blocks/machines).
  - Goal 2: Converts ALL 35 flat/base items (14 modules, 7 upgraders, 4 drone cores,
    10 gadgets) into genuine standalone multi-element 3D JSON item models
    referencing textures/item/items_housing_3d.png + crisp opaque *_3d.png faceplates,
    and updates helper bases module_3d_base.json & upgrader_3d_base.json.

Strictly respects ownership:
  - NEVER edits Java, lang files, seed_zero_case*, or the 6 hero items' .geo/.animation/.png.

Run:
  & "C:\\Users\\drago\\AppData\\Local\\Python\\pythoncore-3.14-64\\python.exe" scratch/v8_all_3d_items/build_all_models.py
"""

from __future__ import annotations

import json
import os
from typing import Dict, List, Optional, Tuple

SCRIPT_DIR = os.path.dirname(os.path.abspath(__file__))
REPO_ROOT = os.path.abspath(os.path.join(SCRIPT_DIR, "..", ".."))
MODELS_DIR = os.path.join(REPO_ROOT, "src", "main", "resources", "assets", "basenexus", "models", "item")

# ---------------------------------------------------------------------------
# Atlas UV map matching scratch/v8_all_3d_items/build_housing_atlas.py
# 4x4 grid -> each tile is 4x4 MC UV units; inset 0.15 prevents mip bleed!
# ---------------------------------------------------------------------------
TILES = {
    "dark_slate":    (0, 0),
    "gunmetal":      (1, 0),
    "titanium":      (2, 0),
    "rubber":        (3, 0),
    "gold_contacts": (0, 1),
    "brass":         (1, 1),
    "heatsink":      (2, 1),
    "hazard_amber":  (3, 1),
    "glow_cyan":     (0, 2),
    "glow_emerald":  (1, 2),
    "glow_amber":    (2, 2),
    "glow_red":      (3, 2),
    "glow_violet":   (0, 3),
    "glass_cryo":    (1, 3),
    "glass_bio":     (2, 3),
    "panel_rivet":   (3, 3),
}

GLOW_MATS = {"glow_cyan", "glow_emerald", "glow_amber", "glow_red", "glow_violet"}
ALL_FACES = ("north", "south", "east", "west", "up", "down")


def tile_uv(mat: str) -> List[float]:
    col, row = TILES[mat]
    pad = 0.15
    u0 = col * 4.0 + pad
    v0 = row * 4.0 + pad
    u1 = (col + 1) * 4.0 - pad
    v1 = (row + 1) * 4.0 - pad
    return [round(u0, 3), round(v0, 3), round(u1, 3), round(v1, 3)]


def r3(v: float) -> float:
    val = round(float(v), 3)
    return 0.0 if val == -0.0 else val


class ModelBuilder:
    def __init__(self, textures: Dict[str, str], display: Dict):
        self.textures = dict(textures)
        if "housing" not in self.textures:
            self.textures["housing"] = "basenexus:item/items_housing_3d"
        if "particle" not in self.textures:
            self.textures["particle"] = self.textures["housing"]
        self.display = display
        self.elements: List[Dict] = []

    def _face_spec(self, spec):
        """spec is either atlas mat str, or tuple(tex_key, uv_list, shade_bool)."""
        if isinstance(spec, str):
            if spec.startswith("#"):
                return {"uv": [0.25, 0.25, 15.75, 15.75], "texture": spec}
            return {"uv": tile_uv(spec), "texture": "#housing"}
        tex_key, uv, _shade = spec
        return {"uv": [r3(x) for x in uv], "texture": tex_key}

    def box(
        self,
        name: str,
        cx: float, cy: float, cz: float,
        sx: float, sy: float, sz: float,
        mat: str,
        rot: Optional[Tuple[str, float, Tuple[float, float, float]]] = None,
        faces: Optional[Dict[str, object]] = None,
        shade: Optional[bool] = None,
    ) -> None:
        x0, x1 = r3(cx - sx * 0.5), r3(cx + sx * 0.5)
        y0, y1 = r3(cy - sy * 0.5), r3(cy + sy * 0.5)
        z0, z1 = r3(cz - sz * 0.5), r3(cz + sz * 0.5)
        assert -16.0 <= x0 < x1 <= 32.0, f"{name} bad X: {x0}..{x1}"
        assert -16.0 <= y0 < y1 <= 32.0, f"{name} bad Y: {y0}..{y1}"
        assert -16.0 <= z0 < z1 <= 32.0, f"{name} bad Z: {z0}..{z1}"

        fmap = {}
        for f in ALL_FACES:
            spec = faces.get(f, mat) if faces else mat
            fmap[f] = self._face_spec(spec)

        el: Dict = {
            "name": name,
            "from": [x0, y0, z0],
            "to": [x1, y1, z1],
            "faces": fmap,
        }
        if shade is None:
            shade = mat not in GLOW_MATS
        if not shade:
            el["shade"] = False
        if rot is not None:
            axis, angle, origin = rot
            assert axis in ("x", "y", "z"), f"bad axis {axis}"
            assert angle in (-45, -22.5, 0, 22.5, 45), f"bad angle {angle}"
            el["rotation"] = {
                "angle": angle,
                "axis": axis,
                "origin": [r3(origin[0]), r3(origin[1]), r3(origin[2])],
            }
        self.elements.append(el)

    def build(self) -> Dict:
        return {
            "textures": self.textures,
            "display": self.display,
            "elements": self.elements,
        }


# ---------------------------------------------------------------------------
# Standard display presets (MC 1.21.1 calibrated)
# Note: ItemTransform.apply(leftHand=True) automatically negates tx, ry, rz!
# ---------------------------------------------------------------------------
def make_display(fp_rot, fp_tr, fp_sc, tp_rot, tp_tr, tp_sc, gui_rot, gui_tr, gui_sc, ground_sc=0.45, ground_y=2.5, fixed_rot=(0, 180, 0), fixed_tr=(0, 0, 0), fixed_sc=None):
    if fixed_sc is None:
        fixed_sc = gui_sc
    return {
        "thirdperson_righthand": {"rotation": list(tp_rot), "translation": list(tp_tr), "scale": [tp_sc, tp_sc, tp_sc]},
        "thirdperson_lefthand":  {"rotation": list(tp_rot), "translation": list(tp_tr), "scale": [tp_sc, tp_sc, tp_sc]},
        "firstperson_righthand": {"rotation": list(fp_rot), "translation": list(fp_tr), "scale": [fp_sc, fp_sc, fp_sc]},
        "firstperson_lefthand":  {"rotation": list(fp_rot), "translation": list(fp_tr), "scale": [fp_sc, fp_sc, fp_sc]},
        "ground":                {"rotation": [0, 0, 0], "translation": [0, ground_y, 0], "scale": [ground_sc, ground_sc, ground_sc]},
        "gui":                   {"rotation": list(gui_rot), "translation": list(gui_tr), "scale": [gui_sc, gui_sc, gui_sc]},
        "fixed":                 {"rotation": list(fixed_rot), "translation": list(fixed_tr), "scale": [fixed_sc, fixed_sc, fixed_sc]},
    }


DISP_MODULE = make_display(
    fp_rot=(-12, 158, 0), fp_tr=(-1.4, 3.2, 0.5), fp_sc=0.62,
    tp_rot=(18, 165, 0),  tp_tr=(0.0, 2.8, 1.2),  tp_sc=0.56,
    gui_rot=(20, 208, 0), gui_tr=(0.0, 0.0, 0.0), gui_sc=0.92,
    ground_sc=0.48, ground_y=2.8, fixed_rot=(0, 180, 0), fixed_sc=0.88,
)

DISP_UPGRADER = make_display(
    fp_rot=(-12, 156, 0), fp_tr=(-1.4, 3.2, 0.4), fp_sc=0.60,
    tp_rot=(18, 165, 0),  tp_tr=(0.0, 2.6, 1.2),  tp_sc=0.55,
    gui_rot=(22, 212, 0), gui_tr=(0.0, -0.3, 0.0), gui_sc=0.88,
    ground_sc=0.48, ground_y=2.6, fixed_rot=(0, 180, 0), fixed_sc=0.84,
)

DISP_DRONE_CORE = make_display(
    fp_rot=(-10, 145, 0), fp_tr=(-1.2, 3.4, 0.4), fp_sc=0.58,
    tp_rot=(20, 150, 0),  tp_tr=(0.0, 2.6, 1.0),  tp_sc=0.54,
    gui_rot=(26, 222, 0), gui_tr=(0.0, 0.0, 0.0), gui_sc=0.92,
    ground_sc=0.48, ground_y=3.0, fixed_rot=(0, 180, 0), fixed_sc=0.88,
)

DISP_TABLET_3D = make_display(
    fp_rot=(-14, 162, 0), fp_tr=(-1.6, 3.6, 0.8), fp_sc=0.68,
    tp_rot=(18, 168, 0),  tp_tr=(0.0, 3.0, 1.4),  tp_sc=0.60,
    gui_rot=(18, 205, 0), gui_tr=(0.0, 0.0, 0.0), gui_sc=0.90,
    ground_sc=0.48, ground_y=2.5, fixed_rot=(0, 180, 0), fixed_sc=0.88,
)

DISP_TOOL_FWD = make_display(
    fp_rot=(4, -18, 0),   fp_tr=(0.4, 4.0, -0.4), fp_sc=0.68,
    tp_rot=(0, 0, 0),     tp_tr=(0.0, 2.2, -0.8), tp_sc=0.64,
    gui_rot=(24, 225, 0), gui_tr=(0.0, -0.2, 0.0), gui_sc=0.92,
    ground_sc=0.48, ground_y=2.6, fixed_rot=(0, 180, 0), fixed_sc=0.86,
)

DISP_CANISTER = make_display(
    fp_rot=(-10, 15, 0),  fp_tr=(0.6, 2.6, 0.0),  fp_sc=0.64,
    tp_rot=(10, 20, 0),   tp_tr=(0.0, 2.5, 0.6),  tp_sc=0.58,
    gui_rot=(22, 215, 0), gui_tr=(0.0, -0.2, 0.0), gui_sc=0.94,
    ground_sc=0.48, ground_y=2.6, fixed_rot=(0, 180, 0), fixed_sc=0.90,
)

DISP_KEY = make_display(
    fp_rot=(-22, 22, 0),  fp_tr=(0.4, 2.6, 0.2),  fp_sc=0.68,
    tp_rot=(15, 90, 0),   tp_tr=(0.0, 2.2, 0.4),  tp_sc=0.62,
    gui_rot=(16, 198, -22.5), gui_tr=(0.0, -0.2, 0.0), gui_sc=0.94,
    ground_sc=0.48, ground_y=2.6, fixed_rot=(0, 180, 0), fixed_sc=0.90,
)


# ---------------------------------------------------------------------------
# GOAL 1: Recalibrate ALL 39 minecraft:builtin/entity display transforms
# ---------------------------------------------------------------------------
GOAL1_TABLETS = {
    # Verified -Z is screen/front face in all 4 .geo.json!
    "nexus_pda": make_display(
        fp_rot=(-14, 162, 0), fp_tr=(-1.6, 3.8, 0.8), fp_sc=0.68,
        tp_rot=(18, 168, 0),  tp_tr=(0.0, 3.0, 1.5),  tp_sc=0.60,
        gui_rot=(20, 208, 0), gui_tr=(0.0, -0.6, 0.0), gui_sc=0.78,
        ground_sc=0.44, ground_y=2.0, fixed_rot=(0, 180, 0), fixed_tr=(0, -0.4, 0), fixed_sc=0.78,
    ),
    "hacking_device": make_display(
        fp_rot=(-14, 162, 0), fp_tr=(-1.6, 3.5, 0.8), fp_sc=0.66,
        tp_rot=(18, 168, 0),  tp_tr=(0.0, 2.8, 1.5),  tp_sc=0.58,
        gui_rot=(20, 208, 0), gui_tr=(0.0, -1.0, 0.0), gui_sc=0.72,
        ground_sc=0.42, ground_y=2.0, fixed_rot=(0, 180, 0), fixed_tr=(0, -0.8, 0), fixed_sc=0.72,
    ),
    "liquidation_code": make_display(
        fp_rot=(-14, 162, 0), fp_tr=(-1.6, 3.7, 0.8), fp_sc=0.68,
        tp_rot=(18, 168, 0),  tp_tr=(0.0, 2.9, 1.5),  tp_sc=0.60,
        gui_rot=(20, 208, 0), gui_tr=(0.0, -0.6, 0.0), gui_sc=0.78,
        ground_sc=0.44, ground_y=2.0, fixed_rot=(0, 180, 0), fixed_tr=(0, -0.5, 0), fixed_sc=0.78,
    ),
    "mycelium_oscilloscope": make_display(
        fp_rot=(-14, 162, 0), fp_tr=(-1.6, 3.8, 0.8), fp_sc=0.70,
        tp_rot=(18, 168, 0),  tp_tr=(0.0, 2.8, 1.5),  tp_sc=0.60,
        gui_rot=(20, 210, 0), gui_tr=(0.0, -0.8, 0.0), gui_sc=0.76,
        ground_sc=0.44, ground_y=2.0, fixed_rot=(0, 180, 0), fixed_tr=(0, -0.6, 0), fixed_sc=0.76,
    ),
}

GOAL1_TOOLS = {
    "thermal_cutter": make_display(
        fp_rot=(4, -18, 0),   fp_tr=(0.4, 4.4, -0.4), fp_sc=0.68,
        tp_rot=(0, 0, 0),     tp_tr=(0.0, 2.2, -1.0), tp_sc=0.66,
        gui_rot=(26, 224, 0), gui_tr=(0.0, -0.4, 0.0), gui_sc=0.80,
        ground_sc=0.44, ground_y=2.0, fixed_rot=(0, 180, 0), fixed_tr=(0, -0.4, 0), fixed_sc=0.80,
    ),
    "core_repair_kit": make_display(
        fp_rot=(-22, 20, 0),  fp_tr=(-0.2, 3.6, 0.0), fp_sc=0.66,
        tp_rot=(10, 16, 0),   tp_tr=(0.0, 2.4, 0.5),  tp_sc=0.64,
        gui_rot=(26, 220, 0), gui_tr=(0.0, -0.8, 0.0), gui_sc=0.78,
        ground_sc=0.42, ground_y=2.0, fixed_rot=(0, 180, 0), fixed_tr=(0, -0.6, 0), fixed_sc=0.78,
    ),
    "ally_linker": make_display(
        fp_rot=(-24, -10, 0), fp_tr=(-0.2, 3.8, 0.0), fp_sc=0.68,
        tp_rot=(12, 0, 0),    tp_tr=(0.0, 2.4, 0.5),  tp_sc=0.65,
        gui_rot=(26, 220, 0), gui_tr=(0.0, -0.8, 0.0), gui_sc=0.76,
        ground_sc=0.42, ground_y=2.0, fixed_rot=(0, 180, 0), fixed_tr=(0, -0.6, 0), fixed_sc=0.76,
    ),
    "rts_builder_tool": make_display(
        fp_rot=(-14, 160, 0), fp_tr=(-1.0, 3.5, 0.4), fp_sc=0.62,
        tp_rot=(16, 168, 0),  tp_tr=(0.0, 2.6, 1.0),  tp_sc=0.62,
        gui_rot=(24, 212, 0), gui_tr=(0.0, -0.8, 0.0), gui_sc=0.72,
        ground_sc=0.40, ground_y=2.0, fixed_rot=(0, 180, 0), fixed_tr=(0, -0.6, 0), fixed_sc=0.72,
    ),
    "pocket_aegis_generator": make_display(
        fp_rot=(-18, -10, 0), fp_tr=(-0.2, 4.0, 0.0), fp_sc=0.72,
        tp_rot=(12, 0, 0),    tp_tr=(0.0, 2.6, 0.6),  tp_sc=0.68,
        gui_rot=(26, 220, 0), gui_tr=(0.0, 0.2, 0.0), gui_sc=0.88,
        ground_sc=0.46, ground_y=2.2, fixed_rot=(0, 180, 0), fixed_tr=(0, 0.2, 0), fixed_sc=0.86,
    ),
}

# All 30 Geo block/machine items: (fp_sc, tp_sc, gui_sc, gui_ty, fp_ty)
# Tuned jointly with NexusGeoItemRenderer.resolveModelScale(modelPath) so EVERY
# item renders crisp & legible at ~0.22-0.36 blocks in hand, ZERO scales < 0.30!
GOAL1_BLOCKS = {
    "ark_beacon":               (0.42, 0.40, 0.78, -0.5, 1.2),
    "base_core":                (0.44, 0.42, 0.72, -1.0, 1.0),
    "control_terminal":         (0.42, 0.40, 0.62, -1.4, 0.6),
    "core_cooling_unit":        (0.42, 0.40, 0.70, -0.8, 1.0),
    "cryo_pod":                 (0.36, 0.34, 0.46, -3.5, -0.4),
    "decon_chamber_controller": (0.42, 0.40, 0.78, -0.5, 1.2),
    "decoy_beacon":             (0.42, 0.40, 0.76, -0.5, 1.2),
    "diesel_ats_controller":    (0.42, 0.40, 0.76, -0.8, 1.2),
    "drone_black_box":          (0.42, 0.40, 0.76, -0.5, 1.2),
    "drone_hangar":             (0.42, 0.40, 0.78, -0.5, 1.2),
    "holo_tactical_table":      (0.44, 0.42, 0.72, -0.8, 1.2),
    "hv_transmission_tower":    (0.40, 0.38, 0.74, -0.8, 1.0),
    "iff_transponder":          (0.42, 0.40, 0.78, -0.5, 1.2),
    "infected_core":            (0.42, 0.40, 0.78, -0.8, 1.0),
    "kinetic_input":            (0.40, 0.38, 0.64, -0.6, 0.8),
    "orbital_supply_pod":       (0.42, 0.40, 0.76, -0.6, 1.2),
    "outpost_node":             (0.42, 0.40, 0.76, -0.6, 1.0),
    "outpost_teleporter":       (0.42, 0.40, 0.62, -0.8, 1.0),
    "power_pole_wooden":        (0.40, 0.38, 0.74, -0.6, 1.0),
    "power_pylon":              (0.42, 0.40, 0.70, -1.2, 0.8),
    "power_relay_pole":         (0.40, 0.38, 0.74, -0.8, 1.0),
    "prototype_assembly_bench": (0.42, 0.40, 0.76, -0.8, 1.2),
    "quantum_core_tap":         (0.42, 0.40, 0.78, -0.6, 1.0),
    "relic_rtg_core":           (0.42, 0.40, 0.76, -0.8, 1.0),
    "relic_solar_array":        (0.42, 0.40, 0.78, -0.5, 1.2),
    "sensor_radar":             (0.42, 0.40, 0.72, -1.0, 0.8),
    "shield_gate":              (0.42, 0.40, 0.74, -1.0, 0.8),
    "sky_gate_controller":      (0.42, 0.40, 0.78, -0.8, 1.0),
    "spore_vivarium":           (0.42, 0.40, 0.78, -0.6, 1.0),
    "tactical_locker":          (0.36, 0.34, 0.46, -3.5, -0.4),
}


def apply_goal1() -> int:
    count = 0
    for name, disp in GOAL1_TABLETS.items():
        _write_json(os.path.join(MODELS_DIR, f"{name}.json"), {"parent": "minecraft:builtin/entity", "display": disp})
        count += 1
    for name, disp in GOAL1_TOOLS.items():
        _write_json(os.path.join(MODELS_DIR, f"{name}.json"), {"parent": "minecraft:builtin/entity", "display": disp})
        count += 1
    for name, (fp_sc, tp_sc, gui_sc, gui_ty, fp_ty) in GOAL1_BLOCKS.items():
        disp = make_display(
            fp_rot=(0, 145, 0),   fp_tr=(0.0, fp_ty, 0.0), fp_sc=fp_sc,
            tp_rot=(72, 45, 0),   tp_tr=(0.0, 2.0, 0.0),   tp_sc=tp_sc,
            gui_rot=(26, 222, 0), gui_tr=(0.0, gui_ty, 0.0), gui_sc=gui_sc,
            ground_sc=round(tp_sc * 0.72, 3), ground_y=2.0,
            fixed_rot=(0, 180, 0), fixed_tr=(0.0, gui_ty, 0.0), fixed_sc=gui_sc,
        )
        _write_json(os.path.join(MODELS_DIR, f"{name}.json"), {"parent": "minecraft:builtin/entity", "display": disp})
        count += 1
    return count


# ---------------------------------------------------------------------------
# GOAL 2A: 14 Module Cartridges (standalone 3D JSON models!)
# ---------------------------------------------------------------------------
MODULE_ACCENTS = {
    "module_auto_destruct":   "glow_red",
    "module_backup_charge":   "glow_emerald",
    "module_climate":         "glow_amber",
    "module_cryo":            "glow_cyan",
    "module_drone_bay":       "glow_amber",
    "module_emergency":       "glow_amber",
    "module_energy":          "glow_cyan",
    "module_nanorepair":      "glow_emerald",
    "module_overdrive":       "glow_amber",
    "module_range":           "glow_cyan",
    "module_shield":          "glow_cyan",
    "module_stealth":         "glow_violet",
    "module_thorns":          "glow_violet",
    "module_wireless_charge": "glow_cyan",
}


def build_module_cartridge(name: str, accent: str) -> Dict:
    # NOTE: fixes module_auto_destruct to reference module_auto_destruct_3d!
    tex = {
        "face": f"basenexus:item/{name}_3d",
        "particle": f"basenexus:item/{name}_3d",
    }
    mb = ModelBuilder(tex, DISP_MODULE)

    # Core dark slate cartridge slab
    mb.box("core_slab", 8.0, 8.2, 8.0, 9.6, 11.2, 2.2, "dark_slate")
    # Recessed lower PCB neck
    mb.box("pcb_neck", 8.0, 2.1, 8.0, 7.6, 1.4, 1.1, "gunmetal")
    # 6 distinct gold rear/bottom contact fingers (protruding past PCB neck)
    for i in range(6):
        fx = 5.15 + i * 1.14
        mb.box(f"pin_{i}", fx, 1.15, 8.0, 0.72, 1.4, 1.28, "gold_contacts")

    # Left & right beveled titanium side rails (slightly thicker in Z & inset Y so zero coplanar)
    for side, sx in (("l", 2.9), ("r", 13.1)):
        mb.box(f"rail_{side}", sx, 8.1, 8.0, 1.4, 9.6, 2.7, "titanium")
        mb.box(f"rail_bumper_{side}", sx + (-0.28 if side == "l" else 0.28), 8.1, 8.0, 0.55, 6.2, 1.9, "gunmetal")
        # Side locking notch accents
        mb.box(f"lock_led_{side}", sx + (-0.25 if side == "l" else 0.25), 11.6, 8.0, 0.52, 0.9, 1.5, accent)

    # Corner titanium armor clamps (4 corners, proud of slab)
    for cy_n, cy in (("lo", 3.1), ("hi", 13.1)):
        for cx_n, cx in (("l", 3.5), ("r", 12.5)):
            mb.box(f"clamp_{cy_n}_{cx_n}", cx, cy, 8.0, 2.1, 1.5, 2.95, "gunmetal")

    # Top pull-tab handle bar + glowing status LED strip
    mb.box("handle_l", 5.2, 14.2, 8.0, 1.2, 1.2, 1.7, "titanium")
    mb.box("handle_r", 10.8, 14.2, 8.0, 1.2, 1.2, 1.7, "titanium")
    mb.box("handle_bar", 8.0, 14.85, 8.0, 7.6, 0.95, 2.0, "panel_rivet")
    mb.box("top_led", 8.0, 13.85, 8.0, 4.4, 0.65, 2.55, accent)

    # Front (-Z) & Back (+Z) raised icon bezel + unique opaque 128x128 faceplate
    mb.box("bezel_ring", 8.0, 8.2, 8.0, 7.9, 8.4, 2.65, "gunmetal")
    mb.box("faceplate_front", 8.0, 8.2, 6.52, 6.8, 6.8, 0.38, "dark_slate",
           faces={"north": "#face", "south": "dark_slate"})
    mb.box("faceplate_back", 8.0, 8.2, 9.48, 6.8, 6.8, 0.38, "heatsink",
           faces={"south": "#face", "north": "dark_slate"})
    # Small brass ID badge strip below screen
    mb.box("id_plate", 8.0, 3.65, 8.0, 4.8, 0.85, 2.58, "brass")
    return mb.build()


# ---------------------------------------------------------------------------
# GOAL 2B: 7 Upgraders (escalating T1->T5 + core_reconstructor + kinetic_expander_card)
# ---------------------------------------------------------------------------
UPGRADER_SPECS = {
    "core_upgrader_t1": (1, "glow_cyan",    "core_upgrader_t1",         "titanium",    [1.1, 1.1, 14.9, 14.9]),
    "core_upgrader_t2": (2, "glow_emerald", "core_upgrader_t2",         "titanium",    [1.1, 1.1, 14.9, 14.9]),
    "core_upgrader_t3": (3, "glow_amber",   "core_upgrader_t3",         "brass",       [1.1, 1.1, 14.9, 14.9]),
    "core_upgrader_t4": (4, "glow_violet",  "core_upgrader_t4",         "panel_rivet", [1.1, 1.1, 14.9, 14.9]),
    "core_upgrader_t5": (5, "glow_cyan",    "core_upgrader_t5",         "brass",       [1.1, 1.1, 14.9, 14.9]),
}


def build_upgrader_tier(name: str, tier: int, accent: str, tex_name: str, trim_mat: str, face_uv: List[float]) -> Dict:
    tex = {
        "face": f"basenexus:item/{tex_name}",
        "particle": f"basenexus:item/{tex_name}",
    }
    mb = ModelBuilder(tex, DISP_UPGRADER)
    face_spec = ("#face", face_uv, False)

    # Core width/thickness gently escalates T1 -> T5!
    w = 8.4 + tier * 0.45
    h = 9.8 + tier * 0.35
    d = 2.6 + tier * 0.25
    cy = 8.2

    mb.box("chassis_core", 8.0, cy, 8.0, w, h, d, "dark_slate")
    # Bottom dock + gold connector fingers (more pins per tier)
    mb.box("dock_base", 8.0, 2.35, 8.0, 6.2 + tier * 0.3, 1.5, d - 0.5, "gunmetal")
    num_pins = 3 + tier  # 4..8 pins
    span = 5.4 + tier * 0.25
    for i in range(num_pins):
        px = 8.0 - span * 0.5 + (i / max(1, num_pins - 1)) * span
        mb.box(f"pin_{i}", px, 1.2, 8.0, 0.52, 1.35, d - 0.25, "gold_contacts")

    # Side trim armor rails
    for side, sgn in (("l", -1), ("r", 1)):
        mb.box(f"rail_{side}", 8.0 + sgn * (w * 0.5 + 0.35), cy, 8.0, 1.0, h - 1.4, d + 0.45, trim_mat)

    # Escalating side heatsink/wing fins (0 pairs T1, 1 T2, 2 T3, 3 T4, 4 T5!)
    if tier >= 2:
        n_fins = tier - 1
        for fi in range(n_fins):
            fy = cy - (n_fins - 1) * 1.1 + fi * 2.2
            fw = 1.1 + tier * 0.16
            for side, sgn in (("l", -1), ("r", 1)):
                ang = sgn * (-22.5 if tier >= 3 else 0)
                ox = 8.0 + sgn * (w * 0.5 + 0.85)
                rot = ("z", ang, (ox, fy, 8.0)) if ang != 0 else None
                mb.box(f"fin_{fi}_{side}", ox + sgn * (fw * 0.42), fy, 8.0, fw, 0.72, d - 0.35,
                       "brass" if tier == 5 and fi in (0, n_fins - 1) else "heatsink", rot=rot)

    # Raised core bezel + front & back glowing icon faces
    bz = d + 0.55
    mb.box("core_bezel", 8.0, cy, 8.0, 7.3, 7.3, bz, "gunmetal")
    face_half = (bz + 0.36) * 0.5
    mb.box("core_face_n", 8.0, cy, 8.0 - face_half + 0.16, 6.2, 6.2, 0.34, "dark_slate",
           faces={"north": face_spec, "south": "dark_slate"})
    mb.box("core_face_s", 8.0, cy, 8.0 + face_half - 0.16, 6.2, 6.2, 0.34, "dark_slate",
           faces={"south": face_spec, "north": "dark_slate"})

    # Tier indicator LED pips along bottom front bezel
    for ti in range(tier):
        tx = 8.0 - (tier - 1) * 0.68 + ti * 1.36
        mb.box(f"tier_pip_{ti}", tx, 3.85, 8.0, 0.78, 0.65, d + 0.68, accent)

    # Upper crown / collar escalating by tier
    mb.box("top_collar", 8.0, cy + h * 0.5 + 0.45, 8.0, w - 1.2, 0.95, d + 0.15, trim_mat)
    if tier >= 3:
        mb.box("crown_ridge", 8.0, cy + h * 0.5 + 1.15, 8.0, 5.2, 0.75, d - 0.4, accent)
    if tier >= 4:
        for side, sgn in (("l", -1), ("r", 1)):
            mb.box(f"horn_{side}", 8.0 + sgn * 3.4, cy + h * 0.5 + 1.45, 8.0, 1.0, 1.55, 1.4, "titanium")
    if tier == 5:
        mb.box("apex_gem", 8.0, cy + h * 0.5 + 1.95, 8.0, 2.0, 1.35, 1.55, "glow_amber",
               rot=("z", 45, (8.0, cy + h * 0.5 + 1.95, 8.0)))
        mb.box("rear_pack", 8.0, 3.65, 8.0 + d * 0.5 + 0.48, 5.2, 1.5, 0.85, "panel_rivet")

    return mb.build()


def build_core_reconstructor() -> Dict:
    tex = {"face": "basenexus:item/core_reconstructor", "particle": "basenexus:item/core_reconstructor"}
    mb = ModelBuilder(tex, DISP_UPGRADER)
    face_spec = ("#face", [1.1, 1.1, 14.9, 14.9], False)

    # Octagonal/hex-style reconstruction chassis
    mb.box("body_main", 8.0, 8.0, 8.0, 9.2, 9.2, 4.4, "dark_slate")
    mb.box("body_diag", 8.0, 8.0, 8.0, 7.6, 7.6, 3.8, "gunmetal", rot=("z", 45, (8.0, 8.0, 8.0)))
    # 4 corner stabilizer prongs extending outward
    for sy_n, sy in (("lo", 4.1), ("hi", 11.9)):
        for sx_n, sx in (("l", 4.1), ("r", 11.9)):
            mb.box(f"prong_{sy_n}_{sx_n}", sx, sy, 8.0, 2.1, 2.1, 5.2, "brass")
            mb.box(f"prong_tip_{sy_n}_{sx_n}", sx + (0.6 if sx > 8 else -0.6), sy + (0.6 if sy > 8 else -0.6), 8.0, 1.1, 1.1, 2.8, "glow_cyan")
    # Dual side cylindrical capacitor pods
    for side, sgn in (("l", -1), ("r", 1)):
        mb.box(f"cap_{side}", 8.0 + sgn * 5.3, 8.0, 8.0, 1.7, 5.8, 2.8, "titanium")
        mb.box(f"cap_band_{side}", 8.0 + sgn * 5.3, 8.0, 8.0, 1.9, 1.1, 3.0, "brass")
    # Bottom dock + pins
    mb.box("dock", 8.0, 2.55, 8.0, 5.8, 1.6, 3.0, "gunmetal")
    for i in range(5):
        mb.box(f"pin_{i}", 5.8 + i * 1.1, 1.4, 8.0, 0.58, 1.2, 2.2, "gold_contacts")
    # Front/back glowing reconstructor matrix
    mb.box("face_n", 8.0, 8.0, 5.65, 6.2, 6.2, 0.35, "dark_slate", faces={"north": face_spec, "south": "dark_slate"})
    mb.box("face_s", 8.0, 8.0, 10.35, 6.2, 6.2, 0.35, "dark_slate", faces={"south": face_spec, "north": "dark_slate"})
    mb.box("top_arch", 8.0, 13.15, 8.0, 5.6, 1.2, 2.6, "titanium")
    return mb.build()


def build_kinetic_expander_card() -> Dict:
    tex = {"face": "basenexus:item/kinetic_expander_card_3d", "particle": "basenexus:item/kinetic_expander_card_3d"}
    mb = ModelBuilder(tex, DISP_UPGRADER)
    # Distinct horizontal PCI-style industrial copper/brass expansion card!
    mb.box("pcb_board", 8.0, 8.0, 8.0, 12.6, 7.2, 1.4, "dark_slate")
    # Long gold edge connector along bottom
    mb.box("edge_backing", 8.0, 3.9, 8.0, 10.8, 1.1, 1.55, "gunmetal")
    for i in range(9):
        mb.box(f"finger_{i}", 3.2 + i * 1.2, 3.1, 8.0, 0.72, 1.35, 1.68, "gold_contacts")
    # Heavy rear metal bracket plate + top latch tab (classic expansion card silhouette!)
    mb.box("bracket_plate", 1.35, 8.2, 8.0, 0.9, 10.6, 2.6, "titanium")
    mb.box("bracket_lip", 2.05, 13.3, 8.0, 2.0, 0.8, 2.8, "brass")
    # Diagonal copper turbine cooling shroud on front face
    mb.box("shroud_back", 8.4, 8.1, 8.0, 9.6, 5.4, 1.95, "brass")
    mb.box("face_n", 8.4, 8.1, 6.86, 8.2, 4.8, 0.36, "dark_slate", faces={"north": "#face", "south": "dark_slate"})
    mb.box("face_s", 8.4, 8.1, 9.14, 8.2, 4.8, 0.36, "heatsink", faces={"south": "#face", "north": "dark_slate"})
    # Top power header & amber LED rail
    mb.box("pwr_header", 12.2, 11.95, 8.0, 2.8, 1.0, 1.85, "hazard_amber")
    mb.box("led_bar", 6.2, 11.85, 8.0, 5.0, 0.68, 1.75, "glow_amber")
    mb.box("fan_hub", 11.8, 8.1, 6.6, 1.6, 1.6, 0.45, "glow_amber", rot=("z", 45, (11.8, 8.1, 6.6)))
    return mb.build()


# ---------------------------------------------------------------------------
# GOAL 2C: 4 Drone Core Gyro-Spheres (angled containment rings + glowing core!)
# ---------------------------------------------------------------------------
DRONE_SPECS = {
    "drone_core_builder":   ("glow_amber",   "brass",    "hazard_amber"),
    "drone_core_evacuator": ("glow_red",     "titanium", "gunmetal"),
    "drone_core_logistics": ("glow_amber",   "titanium", "brass"),
    "drone_core_scout":     ("glow_cyan",    "gunmetal", "titanium"),
}


def build_drone_core(name: str, glow_mat: str, ring_mat: str, cap_mat: str) -> Dict:
    tex = {"face": f"basenexus:item/{name}_3d", "particle": f"basenexus:item/{name}_3d"}
    mb = ModelBuilder(tex, DISP_DRONE_CORE)
    cy = 8.0

    # Inner glowing gyro core cube + rotated diamond shell
    mb.box("core_cube", 8.0, cy, 8.0, 4.4, 4.4, 4.4, glow_mat,
           faces={f: "#face" for f in ("north", "south", "east", "west")} | {"up": glow_mat, "down": glow_mat}, shade=False)
    mb.box("core_diamond", 8.0, cy, 8.0, 3.6, 3.6, 3.6, glow_mat, rot=("y", 45, (8.0, cy, 8.0)), shade=False)

    # Ring 1: Horizontal equatorial containment ring (closed watertight corners!)
    r1 = 4.6
    mb.box("eq_n", 8.0, cy, 8.0 - r1, 10.2, 1.05, 1.15, ring_mat)
    mb.box("eq_s", 8.0, cy, 8.0 + r1, 10.2, 1.05, 1.15, ring_mat)
    mb.box("eq_w", 8.0 - r1, cy, 8.0, 1.05, 0.85, 8.4, ring_mat)
    mb.box("eq_e", 8.0 + r1, cy, 8.0, 1.05, 0.85, 8.4, ring_mat)

    # Ring 2: Tilted vertical containment ring (+22.5° on Z, closed corners!)
    r2 = 5.4
    rot_z = ("z", 22.5, (8.0, cy, 8.0))
    mb.box("gimb_t", 8.0, cy + r2, 8.0, 11.7, 0.95, 1.25, "titanium", rot=rot_z)
    mb.box("gimb_b", 8.0, cy - r2, 8.0, 11.7, 0.95, 1.25, "titanium", rot=rot_z)
    mb.box("gimb_l", 8.0 - r2, cy, 8.0, 0.95, 10.1, 1.0, "titanium", rot=rot_z)
    mb.box("gimb_r", 8.0 + r2, cy, 8.0, 0.95, 10.1, 1.0, "titanium", rot=rot_z)

    # Ring 3: Diagonal orthogonal gimbal (-22.5° on X, closed corners!)
    r3 = 4.1
    rot_x = ("x", -22.5, (8.0, cy, 8.0))
    mb.box("diag_n", 8.0, cy, 8.0 - r3, 1.0, 7.6, 0.9, "dark_slate", rot=rot_x)
    mb.box("diag_s", 8.0, cy, 8.0 + r3, 1.0, 7.6, 0.9, "dark_slate", rot=rot_x)
    mb.box("diag_t", 8.0, cy + r3, 8.0, 1.25, 0.9, 9.1, "dark_slate", rot=rot_x)
    mb.box("diag_b", 8.0, cy - r3, 8.0, 1.25, 0.9, 9.1, "dark_slate", rot=rot_x)

    # 4 cardinal servo trunnion mounts + top/bottom magnetic dock caps
    for sgn, nm in ((-1, "w"), (1, "e")):
        mb.box(f"trun_{nm}", 8.0 + sgn * 5.2, cy, 8.0, 1.35, 1.9, 1.9, cap_mat)
        mb.box(f"trun_led_{nm}", 8.0 + sgn * 5.85, cy, 8.0, 0.4, 0.85, 0.85, glow_mat)
    mb.box("dock_top", 8.0, cy + 5.7, 8.0, 3.2, 1.0, 3.2, cap_mat)
    mb.box("dock_bot", 8.0, cy - 5.7, 8.0, 3.6, 1.1, 3.6, cap_mat)
    mb.box("dock_pins", 8.0, cy - 6.45, 8.0, 2.2, 0.65, 2.2, "gold_contacts")

    # Role-specific silhouette detail
    if name == "drone_core_scout":
        mb.box("optic_lens", 8.0, cy, 2.3, 2.0, 2.0, 1.0, "glass_cryo")
        mb.box("antenna", 10.6, cy + 5.8, 8.0, 0.55, 3.4, 0.55, "titanium")
        mb.box("ant_tip", 10.6, cy + 7.6, 8.0, 0.85, 0.7, 0.85, "glow_cyan")
    elif name == "drone_core_builder":
        for sgn, nm in ((-1, "l"), (1, "r")):
            mb.box(f"claw_arm_{nm}", 8.0 + sgn * 3.1, cy + 5.3, 4.5, 0.9, 0.9, 2.8, "hazard_amber")
    elif name == "drone_core_evacuator":
        mb.box("med_beacon", 8.0, cy + 6.55, 8.0, 2.0, 0.85, 2.0, "glow_red")
        mb.box("cross_h", 8.0, cy + 6.55, 6.88, 1.8, 0.52, 0.36, "titanium")
        mb.box("cross_v", 8.0, cy + 6.55, 6.88, 0.52, 1.8, 0.50, "titanium")
    elif name == "drone_core_logistics":
        for sgn, nm in ((-1, "l"), (1, "r")):
            mb.box(f"cargo_rail_{nm}", 8.0 + sgn * 3.5, cy - 4.7, 8.0, 1.0, 1.2, 7.6, "brass")
    return mb.build()


# ---------------------------------------------------------------------------
# GOAL 2D: 10 Distinct Handcrafted 3D Gadgets / Items
# ---------------------------------------------------------------------------
def build_emp_disruptor() -> Dict:
    mb = ModelBuilder({}, DISP_TOOL_FWD)
    # Angled pistol grip + pommel
    mb.box("grip", 8.0, 4.2, 10.2, 2.1, 5.2, 2.5, "rubber", rot=("x", -22.5, (8.0, 6.2, 9.6)))
    mb.box("pommel", 8.0, 1.5, 11.4, 2.6, 1.0, 2.9, "gunmetal")
    mb.box("trigger_guard", 8.0, 4.9, 7.5, 1.3, 0.65, 2.8, "dark_steel" if False else "dark_slate")
    mb.box("trigger", 8.0, 5.9, 7.8, 0.75, 1.4, 0.6, "hazard_amber")
    # Main receiver chassis
    mb.box("receiver", 8.0, 8.4, 9.6, 3.6, 3.8, 6.2, "dark_slate")
    mb.box("side_plate_l", 5.95, 8.5, 9.7, 0.55, 2.6, 4.6, "panel_rivet")
    mb.box("side_plate_r", 10.05, 8.5, 9.7, 0.55, 2.6, 4.6, "panel_rivet")
    mb.box("top_rail", 8.0, 10.65, 9.6, 1.8, 0.75, 5.2, "titanium")
    mb.box("charge_led", 8.0, 11.15, 10.2, 1.0, 0.45, 3.0, "glow_cyan")
    # Rear battery pack
    mb.box("battery", 8.0, 8.3, 13.3, 2.7, 2.8, 1.6, "gunmetal")
    mb.box("bat_cap", 8.0, 8.3, 14.3, 1.8, 1.6, 0.6, "brass")
    # Forward EMP core barrel + twin copper induction coils + parabolic prongs
    mb.box("core_rod", 8.0, 8.5, 4.4, 1.4, 1.4, 4.4, "glow_cyan")
    mb.box("coil_1", 8.0, 8.5, 5.4, 3.4, 3.4, 0.9, "brass")
    mb.box("coil_2", 8.0, 8.5, 3.6, 3.0, 3.0, 0.85, "brass")
    for sgn, nm in ((-1, "l"), (1, "r")):
        mb.box(f"dish_{nm}", 8.0 + sgn * 2.2, 8.5, 2.2, 0.7, 2.6, 1.6, "titanium", rot=("y", sgn * 22.5, (8.0 + sgn * 2.2, 8.5, 2.5)))
    mb.box("emitter_tip", 8.0, 8.5, 1.6, 1.6, 1.6, 1.0, "glow_cyan", rot=("z", 45, (8.0, 8.5, 1.6)))
    return mb.build()


def build_jtac_designator() -> Dict:
    mb = ModelBuilder({}, DISP_TOOL_FWD)
    # Rugged twin-barrel binocular laser rangefinder
    mb.box("grip", 8.0, 4.2, 9.2, 2.2, 5.2, 2.4, "rubber", rot=("x", -22.5, (8.0, 6.2, 8.6)))
    mb.box("grip_base", 8.0, 1.6, 10.2, 2.7, 0.95, 2.8, "gunmetal")
    mb.box("main_body", 8.0, 8.6, 8.6, 7.6, 3.8, 5.8, "dark_slate")
    mb.box("rubber_armor", 8.0, 8.6, 8.6, 8.2, 2.4, 3.6, "rubber")
    # Twin forward optics barrels + lenses
    for sgn, nm in ((-1, "l"), (1, "r")):
        ox = 8.0 + sgn * 2.0
        mb.box(f"barrel_{nm}", ox, 8.6, 4.4, 2.6, 2.6, 2.9, "gunmetal")
        mb.box(f"lens_{nm}", ox, 8.6, 2.75, 1.8, 1.8, 0.55, "glass_cryo")
        mb.box(f"eyecup_{nm}", ox, 8.6, 12.1, 2.1, 2.1, 1.4, "rubber")
    # Top Picatinny rail + red laser diode emitter box
    mb.box("top_rail", 8.0, 10.85, 8.2, 2.4, 0.75, 5.6, "titanium")
    mb.box("laser_box", 8.0, 11.9, 6.6, 2.8, 1.6, 3.2, "hazard_amber")
    mb.box("laser_aperture", 8.0, 11.9, 4.8, 1.0, 1.0, 0.6, "glow_red")
    # Side battery pod & rear reticle display
    mb.box("bat_pod", 12.4, 8.6, 9.2, 1.4, 2.8, 3.8, "brass")
    mb.box("reticle_screen", 8.0, 9.2, 11.75, 2.6, 1.4, 0.55, "glow_red")
    return mb.build()


def build_cryo_charge() -> Dict:
    mb = ModelBuilder({}, DISP_CANISTER)
    # Armored cryo grenade canister
    mb.box("base_cap", 8.0, 2.2, 8.0, 6.0, 1.8, 6.0, "gunmetal")
    mb.box("base_ring", 8.0, 3.3, 8.0, 6.4, 0.7, 6.4, "titanium")
    # Tall frosted glass containment tank with inner glowing crystal core
    mb.box("glass_tank", 8.0, 7.6, 8.0, 5.2, 8.0, 5.2, "glass_cryo")
    mb.box("inner_crystal", 8.0, 7.6, 8.0, 2.6, 6.0, 2.6, "glow_cyan", rot=("y", 45, (8.0, 7.6, 8.0)))
    # 4 outer titanium cage ribs (diagonal corners, zero coplanar!)
    for sy_n, sx in (("l", 5.25), ("r", 10.75)):
        for sz_n, sz in (("n", 5.25), ("s", 10.75)):
            mb.box(f"rib_{sy_n}_{sz_n}", sx, 7.6, sz, 1.05, 8.6, 1.05, "titanium")
    # Mid pressure clamp band
    mb.box("mid_band", 8.0, 7.6, 8.0, 6.2, 1.1, 6.2, "dark_slate")
    # Upper collar + valve cap + pull ring pin
    mb.box("top_collar", 8.0, 12.1, 8.0, 6.2, 1.2, 6.2, "gunmetal")
    mb.box("top_cap", 8.0, 13.3, 8.0, 4.4, 1.3, 4.4, "dark_slate")
    mb.box("status_led", 8.0, 14.15, 8.0, 1.8, 0.55, 1.8, "glow_cyan")
    mb.box("lever", 11.4, 10.6, 8.0, 0.85, 5.0, 1.6, "hazard_amber", rot=("z", -22.5, (11.1, 13.1, 8.0)))
    mb.box("pin_ring", 5.0, 13.1, 6.2, 1.6, 1.6, 0.55, "brass")
    return mb.build()


def build_bio_containment_capsule() -> Dict:
    mb = ModelBuilder({}, DISP_CANISTER)
    # Sleek vertical laboratory specimen vial
    mb.box("base_foot", 8.0, 2.0, 8.0, 5.4, 1.4, 5.4, "dark_slate")
    mb.box("base_seal", 8.0, 3.05, 8.0, 5.8, 0.85, 5.8, "brass")
    # Tall green bio glass chamber + segmented helix specimen inside
    mb.box("bio_chamber", 8.0, 7.9, 8.0, 4.6, 8.8, 4.6, "glass_bio")
    for i in range(4):
        ang = 45 if i % 2 else 0
        mb.box(f"helix_{i}", 8.0, 4.9 + i * 2.0, 8.0, 2.0, 1.2, 2.0, "glow_emerald",
               rot=("y", ang, (8.0, 4.9 + i * 2.0, 8.0)))
    # Twin side machined steel struts + horizontal brace rings
    for sgn, nm in ((-1, "l"), (1, "r")):
        mb.box(f"strut_{nm}", 8.0 + sgn * 2.85, 7.9, 8.0, 0.9, 9.4, 1.35, "titanium")
    mb.box("ring_lo", 8.0, 5.3, 8.0, 5.3, 0.65, 5.3, "brass")
    mb.box("ring_hi", 8.0, 10.5, 8.0, 5.3, 0.65, 5.3, "brass")
    # Upper seal cap + valve stem + miniature pressure dial
    mb.box("top_seal", 8.0, 12.65, 8.0, 5.8, 0.95, 5.8, "brass")
    mb.box("valve_head", 8.0, 13.75, 8.0, 3.6, 1.35, 3.6, "gunmetal")
    mb.box("gauge_box", 8.0, 13.75, 5.8, 1.8, 1.5, 0.75, "glow_emerald")
    mb.box("valve_wheel", 8.0, 14.8, 8.0, 2.4, 0.65, 2.4, "titanium")
    return mb.build()


def build_bio_filter_mask() -> Dict:
    mb = ModelBuilder({}, DISP_CANISTER)
    # Sculpted 3D tactical respirator gas mask (visor faces -Z!)
    mb.box("face_shell", 8.0, 8.2, 7.8, 8.4, 8.0, 4.4, "dark_slate")
    mb.box("jaw_cup", 8.0, 4.9, 6.2, 5.4, 3.6, 4.2, "rubber")
    # Recessed angled cyan-tinted visor glass + brow frame
    mb.box("visor_frame", 8.0, 9.5, 5.5, 7.6, 3.9, 1.2, "gunmetal")
    mb.box("visor_glass", 8.0, 9.5, 4.85, 6.6, 2.9, 0.6, "glass_cryo")
    mb.box("brow_seal", 8.0, 12.0, 7.65, 8.8, 1.2, 5.0, "rubber")
    # Central speech grille & respirator nose valve
    mb.box("voice_grille", 8.0, 5.6, 3.9, 2.8, 2.6, 1.0, "titanium")
    mb.box("valve_led", 8.0, 6.9, 3.6, 1.2, 0.65, 0.55, "glow_emerald")
    # Dual angled side HEPA filter canisters (±22.5° outward!)
    for sgn, nm in ((-1, "l"), (1, "r")):
        fx = 8.0 + sgn * 4.2
        rot = ("y", sgn * 22.5, (fx, 5.3, 5.6))
        mb.box(f"filter_body_{nm}", fx, 5.3, 5.1, 2.9, 2.9, 2.8, "gunmetal", rot=rot)
        mb.box(f"filter_ring_{nm}", fx + sgn * 0.4, 5.3, 4.0, 3.1, 3.1, 0.7, "hazard_amber", rot=rot)
        mb.box(f"filter_grill_{nm}", fx + sgn * 0.7, 5.3, 3.3, 2.0, 2.0, 0.6, "heatsink", rot=rot)
    # Rear elastic head straps framing the open back
    for sgn, nm in ((-1, "l"), (1, "r")):
        mb.box(f"strap_{nm}", 8.0 + sgn * 4.1, 9.4, 11.6, 0.75, 1.4, 4.4, "rubber")
    mb.box("strap_back", 8.0, 9.4, 13.7, 8.4, 1.5, 0.8, "rubber")
    mb.box("strap_top", 8.0, 12.1, 11.4, 1.8, 0.8, 4.6, "rubber")
    return mb.build()


def build_emergency_spark_capacitor() -> Dict:
    mb = ModelBuilder({}, DISP_CANISTER)
    # Chunky industrial hazard-yellow field capacitor bank
    mb.box("body_main", 8.0, 6.6, 8.0, 9.8, 8.2, 6.4, "hazard_amber")
    mb.box("top_plate", 8.0, 11.0, 8.0, 9.2, 0.9, 5.8, "dark_slate")
    mb.box("bot_plate", 8.0, 2.1, 8.0, 10.2, 1.1, 6.8, "gunmetal")
    # 4 heavy rubber shock bumper corners
    for sx_n, sx in (("l", 2.95), ("r", 13.05)):
        for sz_n, sz in (("n", 4.65), ("s", 11.35)):
            mb.box(f"bumper_{sx_n}_{sz_n}", sx, 6.6, sz, 1.1, 8.6, 1.1, "rubber")
    # Cooling ribs on sides
    for ry in (4.5, 6.6, 8.7):
        mb.box(f"rib_{ry}", 8.0, ry, 8.0, 10.4, 0.75, 3.8, "gunmetal")
    # Front voltage meter screen & glowing charge bar
    mb.box("meter_frame", 8.0, 7.6, 4.55, 5.8, 3.2, 0.8, "dark_slate")
    mb.box("meter_bar", 8.0, 7.6, 4.1, 4.6, 1.2, 0.4, "glow_amber")
    mb.box("ground_clamp", 13.5, 5.0, 8.0, 1.2, 2.4, 2.2, "brass")
    # Twin tall copper terminal posts + sparking electric arc cube between them
    for sgn, nm in ((-1, "l"), (1, "r")):
        mb.box(f"post_base_{nm}", 8.0 + sgn * 2.4, 11.8, 8.0, 2.0, 0.9, 2.0, "titanium")
        mb.box(f"post_{nm}", 8.0 + sgn * 2.4, 13.4, 8.0, 1.3, 2.6, 1.3, "brass")
    mb.box("spark_arc", 8.0, 13.8, 8.0, 3.2, 1.0, 1.0, "glow_cyan")
    mb.box("spark_core", 8.0, 13.8, 8.0, 1.5, 1.5, 1.5, "glow_amber", rot=("z", 45, (8.0, 13.8, 8.0)))
    return mb.build()


def build_lore_data_pad() -> Dict:
    tex = {"face": "basenexus:item/lore_data_pad_3d", "particle": "basenexus:item/lore_data_pad_3d"}
    mb = ModelBuilder(tex, DISP_TABLET_3D)
    # Rugged field tablet matching nexus_pda family, screen faces -Z!
    mb.box("chassis", 8.0, 8.0, 8.3, 9.6, 12.2, 1.6, "dark_slate")
    # Corner rubber shock bumpers
    for sy_n, sy in (("lo", 2.1), ("hi", 13.9)):
        for sx_n, sx in (("l", 3.3), ("r", 12.7)):
            mb.box(f"bumper_{sy_n}_{sx_n}", sx, sy, 8.3, 1.8, 1.8, 2.15, "rubber")
    # Side titanium grip strips
    for sgn, nm in ((-1, "l"), (1, "r")):
        mb.box(f"side_rail_{nm}", 8.0 + sgn * 5.05, 8.0, 8.3, 0.85, 8.4, 1.95, "titanium")
    # Recessed bright glowing opaque screen facing -Z
    mb.box("screen_bezel", 8.0, 8.75, 7.35, 8.2, 9.0, 0.5, "gunmetal")
    mb.box("screen_glass", 8.0, 8.75, 7.05, 7.4, 8.1, 0.35, "dark_slate",
           faces={"north": "#face", "south": "dark_slate"})
    # Physical bottom thumb keys & LED indicator
    for ki in range(3):
        mb.box(f"key_{ki}", 6.4 + ki * 1.6, 3.05, 7.3, 1.0, 0.9, 0.6, "titanium")
    mb.box("alert_led", 11.2, 13.55, 7.3, 1.2, 0.55, 0.65, "glow_cyan")
    # Top antenna stub & rear battery ridge
    mb.box("antenna", 4.4, 15.1, 8.4, 0.75, 2.2, 0.75, "gunmetal")
    mb.box("ant_tip", 4.4, 16.3, 8.4, 0.95, 0.65, 0.95, "glow_cyan")
    mb.box("rear_battery", 8.0, 7.6, 9.45, 6.2, 7.2, 0.9, "panel_rivet")
    mb.box("rear_vent", 8.0, 10.6, 9.55, 4.4, 1.4, 0.55, "heatsink")
    return mb.build()


def build_pda_blueprint() -> Dict:
    tex = {"face": "basenexus:item/pda_blueprint_3d", "particle": "basenexus:item/pda_blueprint_3d"}
    mb = ModelBuilder(tex, DISP_TABLET_3D)
    # Unfurled holographic engineering blueprint mounted between twin machined scroll tubes!
    mb.box("plate_back", 8.0, 8.0, 8.35, 11.6, 9.6, 0.65, "dark_slate")
    mb.box("sheet_front", 8.0, 8.0, 7.82, 10.8, 8.8, 0.42, "glow_cyan",
           faces={"north": "#face", "south": "#face"}, shade=False)
    # Left & right vertical metallic scroll rollers with brass end caps
    for sgn, nm in ((-1, "l"), (1, "r")):
        rx = 8.0 + sgn * 6.0
        mb.box(f"roller_{nm}", rx, 8.0, 8.0, 1.9, 11.6, 1.9, "titanium")
        mb.box(f"cap_t_{nm}", rx, 14.0, 8.0, 2.2, 0.95, 2.2, "brass")
        mb.box(f"cap_b_{nm}", rx, 2.0, 8.0, 2.2, 0.95, 2.2, "brass")
    # Magnetic corner clips & glowing top projection bar
    mb.box("proj_top", 8.0, 12.95, 7.85, 8.4, 0.75, 1.0, "gunmetal")
    mb.box("proj_led", 8.0, 12.95, 7.25, 6.2, 0.45, 0.4, "glow_cyan")
    mb.box("proj_bot", 8.0, 3.05, 7.85, 8.4, 0.75, 1.0, "gunmetal")
    return mb.build()


def build_nexus_relic_key() -> Dict:
    mb = ModelBuilder({}, DISP_KEY)
    # Ornate ancient-tech master key: hexagonal bow with floating diamond core + stepped shaft + gold teeth
    # Upper bow frame (hollow center enclosing floating gem)
    mb.box("bow_top", 8.0, 14.0, 8.0, 5.4, 1.3, 2.05, "brass")
    mb.box("bow_bot", 8.0, 8.8, 8.0, 5.4, 1.3, 2.05, "brass")
    mb.box("bow_l", 4.9, 11.4, 8.0, 1.3, 4.4, 1.65, "titanium")
    mb.box("bow_r", 11.1, 11.4, 8.0, 1.3, 4.4, 1.65, "titanium")
    mb.box("bow_gem", 8.0, 11.4, 8.0, 2.2, 2.2, 1.4, "glow_emerald", rot=("z", 45, (8.0, 11.4, 8.0)))
    # Knurled grip collar + tapered titanium shaft
    mb.box("collar", 8.0, 7.65, 8.0, 3.6, 1.15, 2.2, "gunmetal")
    mb.box("shaft", 8.0, 4.1, 8.0, 1.5, 6.2, 1.3, "titanium")
    mb.box("shaft_inlay", 8.0, 4.8, 8.0, 0.75, 3.6, 1.55, "glow_cyan")
    # Asymmetric ornate golden bit teeth at bottom tip
    mb.box("tooth_1", 9.65, 2.9, 8.0, 2.1, 0.9, 1.1, "brass")
    mb.box("tooth_2", 10.15, 1.9, 8.0, 3.1, 0.95, 1.1, "gold_contacts")
    mb.box("tooth_3", 9.25, 1.0, 8.0, 1.4, 0.75, 1.1, "brass")
    mb.box("tip_cap", 8.0, 0.9, 8.0, 1.8, 0.9, 1.5, "gunmetal")
    return mb.build()


def build_core_memory_seed() -> Dict:
    mb = ModelBuilder({}, DISP_DRONE_CORE)
    # Faceted quantum seed crystal cradled inside 4 angled titanium lotus petals + gold halo
    mb.box("cradle_base", 8.0, 2.6, 8.0, 4.8, 1.6, 4.8, "dark_slate")
    mb.box("cradle_ring", 8.0, 3.75, 8.0, 5.4, 0.85, 5.4, "brass")
    # 4 open lotus petals tilted ±22.5° outward
    mb.box("petal_n", 8.0, 6.4, 4.9, 3.2, 5.2, 0.85, "titanium", rot=("x", -22.5, (8.0, 3.8, 5.8)))
    mb.box("petal_s", 8.0, 6.4, 11.1, 3.2, 5.2, 0.85, "titanium", rot=("x", 22.5, (8.0, 3.8, 10.2)))
    mb.box("petal_w", 4.9, 6.4, 8.0, 0.85, 5.2, 3.2, "titanium", rot=("z", 22.5, (5.8, 3.8, 8.0)))
    mb.box("petal_e", 11.1, 6.4, 8.0, 0.85, 5.2, 3.2, "titanium", rot=("z", -22.5, (10.2, 3.8, 8.0)))
    # Luminous stepped emerald-cyan quantum seed crystal core (45° rotated!)
    mb.box("seed_lower", 8.0, 6.8, 8.0, 3.4, 3.4, 3.4, "glow_emerald", rot=("y", 45, (8.0, 6.8, 8.0)))
    mb.box("seed_mid", 8.0, 8.4, 8.0, 4.0, 2.6, 4.0, "glow_cyan")
    mb.box("seed_crown", 8.0, 10.4, 8.0, 2.4, 2.2, 2.4, "glow_emerald", rot=("y", 45, (8.0, 10.4, 8.0)))
    # Floating gold halo ring around upper seed
    mb.box("halo_n", 8.0, 11.9, 4.5, 6.8, 0.65, 0.65, "brass")
    mb.box("halo_s", 8.0, 11.9, 11.5, 6.8, 0.65, 0.65, "brass")
    mb.box("halo_w", 4.5, 11.9, 8.0, 0.65, 0.65, 6.3, "brass")
    mb.box("halo_e", 11.5, 11.9, 8.0, 0.65, 0.65, 6.3, "brass")
    return mb.build()


def _write_json(path: str, data: Dict) -> None:
    txt = json.dumps(data, indent=2, ensure_ascii=False) + "\n"
    with open(path, "w", encoding="utf-8", newline="\n") as fp:
        fp.write(txt)


def apply_goal2() -> int:
    count = 0
    # 14 modules
    for name, accent in MODULE_ACCENTS.items():
        _write_json(os.path.join(MODELS_DIR, f"{name}.json"), build_module_cartridge(name, accent))
        count += 1
    # 7 upgraders
    for name, (tier, accent, tex_name, trim_mat, fuv) in UPGRADER_SPECS.items():
        _write_json(os.path.join(MODELS_DIR, f"{name}.json"), build_upgrader_tier(name, tier, accent, tex_name, trim_mat, fuv))
        count += 1
    _write_json(os.path.join(MODELS_DIR, "core_reconstructor.json"), build_core_reconstructor())
    count += 1
    _write_json(os.path.join(MODELS_DIR, "kinetic_expander_card.json"), build_kinetic_expander_card())
    count += 1
    # 4 drone cores
    for name, (glow_mat, ring_mat, cap_mat) in DRONE_SPECS.items():
        _write_json(os.path.join(MODELS_DIR, f"{name}.json"), build_drone_core(name, glow_mat, ring_mat, cap_mat))
        count += 1
    # 10 gadgets
    gadgets = {
        "emp_disruptor":             build_emp_disruptor,
        "jtac_designator":           build_jtac_designator,
        "cryo_charge":               build_cryo_charge,
        "bio_containment_capsule":   build_bio_containment_capsule,
        "bio_filter_mask":           build_bio_filter_mask,
        "emergency_spark_capacitor": build_emergency_spark_capacitor,
        "lore_data_pad":             build_lore_data_pad,
        "pda_blueprint":             build_pda_blueprint,
        "nexus_relic_key":           build_nexus_relic_key,
        "core_memory_seed":          build_core_memory_seed,
    }
    for name, fn in gadgets.items():
        _write_json(os.path.join(MODELS_DIR, f"{name}.json"), fn())
        count += 1

    # Also modernize helper bases module_3d_base.json & upgrader_3d_base.json
    base_mod = build_module_cartridge("module_energy", "glow_cyan")
    base_mod["textures"] = {"housing": "basenexus:item/items_housing_3d", "particle": "basenexus:item/items_housing_3d", "face": "basenexus:item/module_energy_3d"}
    _write_json(os.path.join(MODELS_DIR, "module_3d_base.json"), base_mod)
    base_upg = build_upgrader_tier("core_upgrader_t1", 1, "glow_cyan", "core_upgrader_t1", "titanium", [1.1, 1.1, 14.9, 14.9])
    _write_json(os.path.join(MODELS_DIR, "upgrader_3d_base.json"), base_upg)
    return count


if __name__ == "__main__":
    n1 = apply_goal1()
    n2 = apply_goal2()
    print(f"[done] Goal 1 updated {n1} builtin/entity display transforms.")
    print(f"[done] Goal 2 converted {n2} flat/base items into standalone multi-element 3D JSON models.")
