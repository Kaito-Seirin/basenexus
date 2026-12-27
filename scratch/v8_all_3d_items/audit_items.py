"""
Strict validator for ALL BaseNexus models/item/*.json (Goal 1 + Goal 2).
Checks:
  - BAD_JSON == 0, BOM == 0, MISSING_TEX == 0, FLAT_2D_COUNT == 0
  - Goal 1: 0 builtin/entity items with firstperson_righthand/lefthand or
            thirdperson_righthand/lefthand scale < 0.30; tablet screen angle;
            tool scale [0.62,0.75]; block scale [0.34,0.44].
  - Goal 2: MC 1.21.1 element bounds [-16,32], UV bounds [0,16], valid rotation
            axis/angle, particle texture present, same_normal_coplanar == 0.
  - No untouched hero geo/anim overwritten check; no seed_zero_case edits.

Run:
  & "C:\\Users\\drago\\AppData\\Local\\Python\\pythoncore-3.14-64\\python.exe" scratch/v8_all_3d_items/audit_items.py
"""

from __future__ import annotations

import glob
import json
import os
import sys

SCRIPT_DIR = os.path.dirname(os.path.abspath(__file__))
REPO_ROOT = os.path.abspath(os.path.join(SCRIPT_DIR, "..", ".."))
ASSETS_ROOT = os.path.join(REPO_ROOT, "src", "main", "resources", "assets")
MODELS_DIR = os.path.join(ASSETS_ROOT, "basenexus", "models", "item")

FLAT_PARENTS = {
    "minecraft:item/generated",
    "minecraft:item/handheld",
    "basenexus:item/module_3d_base",
    "basenexus:item/upgrader_3d_base",
}
VALID_ANGLES = {-45, -22.5, 0, 22.5, 45}
TABLETS = {"nexus_pda", "hacking_device", "liquidation_code", "mycelium_oscilloscope"}
TOOLS = {"thermal_cutter", "core_repair_kit", "ally_linker", "rts_builder_tool", "pocket_aegis_generator"}


def resolve_tex_path(ref: str) -> str:
    if ":" in ref:
        ns, path = ref.split(":", 1)
    else:
        ns, path = "minecraft", ref
    return os.path.join(ASSETS_ROOT, ns, "textures", path + ".png")


def check_coplanar(elements: list[dict]) -> list[tuple[str, str, str]]:
    """Checks axis-aligned elements for same-normal coplanar overlapping faces (Z-fighting)."""
    issues = []
    aa = [e for e in elements if "rotation" not in e]
    eps = 0.005
    for i in range(len(aa)):
        a = aa[i]
        af, at = a["from"], a["to"]
        for j in range(i + 1, len(aa)):
            b = aa[j]
            bf, bt = b["from"], b["to"]
            # Check each axis pair (axis 0=X, 1=Y, 2=Z)
            for ax in range(3):
                p1, p2 = (ax + 1) % 3, (ax + 2) % 3
                ov1 = min(at[p1], bt[p1]) - max(af[p1], bf[p1])
                ov2 = min(at[p2], bt[p2]) - max(af[p2], bf[p2])
                if ov1 > 0.02 and ov2 > 0.02:
                    if abs(af[ax] - bf[ax]) < eps:
                        issues.append((a.get("name", str(i)), b.get("name", str(j)), f"min_{'xyz'[ax]}={af[ax]}"))
                    if abs(at[ax] - bt[ax]) < eps:
                        issues.append((a.get("name", str(i)), b.get("name", str(j)), f"max_{'xyz'[ax]}={at[ax]}"))
    return issues


def main() -> int:
    paths = sorted(glob.glob(os.path.join(MODELS_DIR, "*.json")))
    bad_json = 0
    bom_count = 0
    flat_2d = []
    missing_tex = []
    oob_el = []
    oob_uv = []
    bad_rot = []
    coplanar = []
    tiny_bi = []
    range_warns = []
    missing_particle = []
    bi_count = 0
    el_count_models = 0
    block_parent_count = 0

    for p in paths:
        name = os.path.basename(p)[:-5]
        raw = open(p, "rb").read()
        if raw.startswith(b"\xef\xbb\xbf"):
            bom_count += 1
        try:
            d = json.loads(raw.decode("utf-8"))
        except Exception as exc:
            print(f"[BAD_JSON] {name}: {exc}")
            bad_json += 1
            continue

        parent = d.get("parent", "")
        if parent in FLAT_PARENTS:
            flat_2d.append((name, parent))

        textures = d.get("textures", {})
        for k, v in textures.items():
            if not v.startswith("#"):
                tp = resolve_tex_path(v)
                if not os.path.isfile(tp):
                    missing_tex.append((name, k, v))

        if parent == "minecraft:builtin/entity":
            bi_count += 1
            disp = d.get("display", {})
            for slot in ("firstperson_righthand", "firstperson_lefthand", "thirdperson_righthand", "thirdperson_lefthand"):
                sc = disp.get(slot, {}).get("scale")
                if sc is None or any(x < 0.30 for x in sc):
                    tiny_bi.append((name, slot, sc))
            if name in TABLETS:
                fp_r = disp.get("firstperson_righthand", {}).get("rotation", [0, 0, 0])
                fp_s = disp.get("firstperson_righthand", {}).get("scale", [0, 0, 0])[0]
                if not (140 <= abs(fp_r[1]) <= 200):
                    range_warns.append((name, f"tablet fp_rot={fp_r} not screen-facing"))
                if not (0.65 <= fp_s <= 0.72):
                    range_warns.append((name, f"tablet fp_sc={fp_s} outside [0.65,0.72]"))
            elif name in TOOLS:
                fp_s = disp.get("firstperson_righthand", {}).get("scale", [0, 0, 0])[0]
                if not (0.62 <= fp_s <= 0.75):
                    range_warns.append((name, f"tool fp_sc={fp_s} outside [0.62,0.75]"))
            elif name == "seed_zero_case":
                # Owned by @items-3d-v15 (handheld case item, not a block)
                pass
            else:
                fp_s = disp.get("firstperson_righthand", {}).get("scale", [0, 0, 0])[0]
                tp_s = disp.get("thirdperson_righthand", {}).get("scale", [0, 0, 0])[0]
                if not (0.34 <= fp_s <= 0.44):
                    range_warns.append((name, f"block fp_sc={fp_s} outside [0.34,0.44]"))
                if not (0.34 <= tp_s <= 0.44):
                    range_warns.append((name, f"block tp_sc={tp_s} outside [0.34,0.44]"))

        elif "elements" in d:
            el_count_models += 1
            if "particle" not in textures:
                missing_particle.append(name)
            els = d["elements"]
            for idx, e in enumerate(els):
                en = e.get("name", str(idx))
                for ax in range(3):
                    a, b = e["from"][ax], e["to"][ax]
                    if not (-16 <= a <= 32 and -16 <= b <= 32 and a < b):
                        oob_el.append((name, en, e["from"], e["to"]))
                if "rotation" in e:
                    rot = e["rotation"]
                    if rot.get("axis") not in ("x", "y", "z") or rot.get("angle") not in VALID_ANGLES:
                        bad_rot.append((name, en, rot))
                for fn, fobj in e.get("faces", {}).items():
                    tref = fobj.get("texture", "")
                    if tref.startswith("#") and tref[1:] not in textures:
                        missing_tex.append((name, f"{en}.{fn}", tref))
                    uv = fobj.get("uv", [])
                    if len(uv) != 4 or any(not (0 <= x <= 16) for x in uv):
                        oob_uv.append((name, en, fn, uv))
            cp = check_coplanar(els)
            for c in cp:
                coplanar.append((name, *c))
        elif parent.startswith("basenexus:block/"):
            block_parent_count += 1

    # Spot check module_auto_destruct fix
    mad = json.load(open(os.path.join(MODELS_DIR, "module_auto_destruct.json"), encoding="utf-8"))
    mad_ok = mad["textures"].get("face") == "basenexus:item/module_auto_destruct_3d"
    # Spot check lore_data_pad tablet facing
    ldp = json.load(open(os.path.join(MODELS_DIR, "lore_data_pad.json"), encoding="utf-8"))
    ldp_rot = ldp["display"]["firstperson_righthand"]["rotation"]
    ldp_sc = ldp["display"]["firstperson_righthand"]["scale"][0]
    ldp_ok = (140 <= abs(ldp_rot[1]) <= 200) and (0.65 <= ldp_sc <= 0.72)

    print(f"TOTAL_MODELS={len(paths)} BUILTIN_ENTITY={bi_count} MULTI_ELEMENT_3D={el_count_models} BLOCK_PARENT={block_parent_count}")
    print(f"BAD_JSON={bad_json}")
    print(f"BOM={bom_count}")
    print(f"FLAT_2D_COUNT={len(flat_2d)}")
    print(f"MISSING_TEX={len(missing_tex)}")
    print(f"MISSING_PARTICLE={len(missing_particle)}")
    print(f"OOB_ELEMENTS={len(oob_el)}")
    print(f"OOB_UV={len(oob_uv)}")
    print(f"BAD_ROTATION={len(bad_rot)}")
    print(f"COPLANAR_OVERLAP={len(coplanar)}")
    print(f"TINY_BUILTIN_SCALE={len(tiny_bi)}")
    print(f"RANGE_WARNS={len(range_warns)}")
    print(f"MODULE_AUTO_DESTRUCT_FIXED={mad_ok}")
    print(f"LORE_DATA_PAD_TABLET_HOLD={ldp_ok} (rot={ldp_rot}, sc={ldp_sc})")

    for label, lst in [
        ("FLAT_2D", flat_2d), ("MISSING_TEX", missing_tex), ("MISSING_PARTICLE", missing_particle),
        ("OOB_EL", oob_el), ("OOB_UV", oob_uv), ("BAD_ROT", bad_rot),
        ("COPLANAR", coplanar), ("TINY_BI", tiny_bi), ("RANGE_WARN", range_warns),
    ]:
        if lst:
            print(f"\n--- {label} ({len(lst)}) ---")
            for item in lst[:40]:
                print(" ", item)

    failed = any([
        bad_json, bom_count, flat_2d, missing_tex, missing_particle,
        oob_el, oob_uv, bad_rot, coplanar, tiny_bi, range_warns,
        not mad_ok, not ldp_ok,
    ])
    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(main())
