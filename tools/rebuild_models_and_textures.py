import json
import math
import random
from pathlib import Path
from PIL import Image, ImageDraw

ROOT = Path(__file__).resolve().parent.parent
ASSETS = ROOT / "src" / "main" / "resources" / "assets" / "basenexus"
GEO_DIR = ASSETS / "geo"
ANIM_DIR = ASSETS / "animations"
TEX_DIR = ASSETS / "textures"
UV_SHEETS_DIR = ROOT.parent / "artifacts" / "file_generation" / "ttl=63d" / "output"
NANO_DIR = ROOT.parent / "user_uploaded_files" / "ttl=63d" / "tool_generated"

UV_SHEETS_DIR.mkdir(parents=True, exist_ok=True)
for d in (GEO_DIR / "block", GEO_DIR / "item", ANIM_DIR / "block", ANIM_DIR / "item", TEX_DIR / "block", TEX_DIR / "item"):
    d.mkdir(parents=True, exist_ok=True)


def clamp(v, lo=0, hi=255):
    return int(max(lo, min(hi, round(v))))


# =====================================================================
# NANO BANANA SOURCE MATERIALS & ICON GRID
# =====================================================================
IMG_METALS = Image.open(NANO_DIR / "watermarked_img_439585146447912147.jpg").convert("RGBA")
IMG_CRYSTALS = Image.open(NANO_DIR / "watermarked_img_8790494777249257966.jpg").convert("RGBA")
IMG_SCREENS = Image.open(NANO_DIR / "watermarked_img_5622147379982962474.jpg").convert("RGBA")
IMG_ARMOR = Image.open(NANO_DIR / "watermarked_img_1757412361593111923.jpg").convert("RGBA")
IMG_ICONS = Image.open(NANO_DIR / "watermarked_img_9883586661411857333.jpg").convert("RGBA")


def quad(img: Image.Image, qx: int, qy: int, margin: int = 16) -> Image.Image:
    w, h = img.size
    hw, hh = w // 2, h // 2
    return img.crop((qx * hw + margin, qy * hh + margin, (qx + 1) * hw - margin, (qy + 1) * hh - margin))


MATERIALS = {
    "titanium": quad(IMG_METALS, 0, 0),
    "brass": quad(IMG_METALS, 1, 0),
    "coils": quad(IMG_METALS, 0, 1),
    "broken_metal": quad(IMG_METALS, 1, 1),
    "crystal_t0": quad(IMG_CRYSTALS, 0, 0),
    "crystal_t1": quad(IMG_CRYSTALS, 1, 0),
    "crystal_t2": quad(IMG_CRYSTALS, 0, 1),
    "crystal_t3": quad(IMG_CRYSTALS, 1, 1),
    "screen": quad(IMG_SCREENS, 0, 0),
    "shield_glass": quad(IMG_SCREENS, 1, 0),
    "shield_stealth": quad(IMG_SCREENS, 0, 1),
    "crystal_broken": quad(IMG_SCREENS, 1, 1),
    "cobalt_circuit": quad(IMG_ARMOR, 0, 0),
    "obsidian_rune": quad(IMG_ARMOR, 1, 0),
    "gunmetal_copper": quad(IMG_ARMOR, 0, 1),
    "arcane_ring": quad(IMG_ARMOR, 1, 1),
}


def extract_icon_from_grid(grid_img: Image.Image, box: tuple, out_path: Path, size: int = 64):
    crop = grid_img.crop(box).convert("RGBA")
    w, h = crop.size
    px = crop.load()
    # Flood fill white background from borders to preserve white highlights inside icons
    visited = [[False] * w for _ in range(h)]
    stack = []
    for x in range(w):
        stack.append((x, 0))
        stack.append((x, h - 1))
    for y in range(h):
        stack.append((0, y))
        stack.append((w - 1, y))
    while stack:
        cx, cy = stack.pop()
        if cx < 0 or cx >= w or cy < 0 or cy >= h or visited[cy][cx]:
            continue
        r, g, b, a = px[cx, cy]
        if min(r, g, b) >= 188 and (max(r, g, b) - min(r, g, b)) <= 24:
            visited[cy][cx] = True
            px[cx, cy] = (0, 0, 0, 0)
            stack.extend([(cx + 1, cy), (cx - 1, cy), (cx, cy + 1), (cx, cy - 1)])

    # Remove 1px anti-aliased light grey halo adjacent to transparent pixels
    halo_clear = []
    for y in range(1, h - 1):
        for x in range(1, w - 1):
            r, g, b, a = px[x, y]
            if a == 0:
                continue
            if min(r, g, b) >= 155 and (max(r, g, b) - min(r, g, b)) <= 26:
                if any(px[x + dx, y + dy][3] == 0 for dx, dy in ((1,0),(-1,0),(0,1),(0,-1))):
                    halo_clear.append((x, y))
    for x, y in halo_clear:
        px[x, y] = (0, 0, 0, 0)

    # Trim transparent borders and center into square canvas
    bbox = crop.getbbox()
    if bbox:
        crop = crop.crop(bbox)
    cw, ch = crop.size
    side = max(cw, ch) + 6
    sq = Image.new("RGBA", (side, side), (0, 0, 0, 0))
    sq.alpha_composite(crop, ((side - cw) // 2, (side - ch) // 2))
    out = sq.resize((size, size), Image.Resampling.LANCZOS)
    out.save(out_path)


# Extract 10 crisp Nano Banana item icons (64x64)
gw, gh = IMG_ICONS.size  # 1024x1024
# Row 1 (3 icons), Row 2 (3 icons), Row 3 (4 icons)
icon_boxes = {
    "module_overdrive.png": (int(gw * 0.12), int(gh * 0.12), int(gw * 0.37), int(gh * 0.36)),
    "module_cryo.png": (int(gw * 0.37), int(gh * 0.12), int(gw * 0.63), int(gh * 0.36)),
    "module_climate.png": (int(gw * 0.63), int(gh * 0.12), int(gw * 0.88), int(gh * 0.36)),
    "module_range.png": (int(gw * 0.12), int(gh * 0.38), int(gw * 0.37), int(gh * 0.62)),
    "module_backup_charge.png": (int(gw * 0.37), int(gh * 0.38), int(gw * 0.63), int(gh * 0.62)),
    "module_emergency.png": (int(gw * 0.63), int(gh * 0.38), int(gw * 0.88), int(gh * 0.62)),
    "core_upgrader_t1.png": (int(gw * 0.04), int(gh * 0.64), int(gw * 0.27), int(gh * 0.90)),
    "core_upgrader_t2.png": (int(gw * 0.27), int(gh * 0.64), int(gw * 0.50), int(gh * 0.90)),
    "core_upgrader_t3.png": (int(gw * 0.50), int(gh * 0.64), int(gw * 0.74), int(gh * 0.90)),
    "pda_blueprint.png": (int(gw * 0.74), int(gh * 0.64), int(gw * 0.96), int(gh * 0.90)),
}
for fname, box in icon_boxes.items():
    extract_icon_from_grid(IMG_ICONS, box, TEX_DIR / "item" / fname, size=64)

# Also save Nano Banana shield textures (256x256)
MATERIALS["shield_glass"].resize((256, 256), Image.Resampling.LANCZOS).save(TEX_DIR / "block" / "shield_glass.png")
MATERIALS["shield_stealth"].resize((256, 256), Image.Resampling.LANCZOS).save(TEX_DIR / "block" / "shield_stealth.png")


# =====================================================================
# GEO PACKING & UV-ONLY NANO BANANA TEXTURE MAPPING
# =====================================================================
def pack_and_build_geo(identifier: str, bones_spec: list, tw=128, th=128, vis_w=4, vis_h=4, uv_groups=None, fixed_scale=2):
    groups = uv_groups if uv_groups else [{b["name"] for b in bones_spec}]
    chosen = {}
    for grp in groups:
        face_reqs = []
        for b_idx, b in enumerate(bones_spec):
            if b["name"] not in grp:
                continue
            for c_idx, c in enumerate(b.get("cubes", [])):
                sx, sy, sz = [int(round(v)) for v in c["size"]]
                assert sx >= 1 and sy >= 1 and sz >= 1, f"Non-positive size in {identifier} {b['name']}: {c['size']}"
                c["size"] = [sx, sy, sz]
                faces = {
                    "north": (sx, sy),
                    "south": (sx, sy),
                    "east": (sz, sy),
                    "west": (sz, sy),
                    "up": (sx, sz),
                    "down": (sx, sz),
                }
                for fname, (fw, fh) in faces.items():
                    face_reqs.append((b_idx, c_idx, fname, fw, fh))
        if not face_reqs:
            continue

        scales_to_try = [fixed_scale] if fixed_scale is not None else [2, 1, 0.75, 0.5]
        grp_placed = None
        for scale in scales_to_try:
            rects = []
            for b_idx, c_idx, fname, fw, fh in face_reqs:
                pw = max(2, int(round(fw * scale)))
                ph = max(2, int(round(fh * scale)))
                rects.append((pw, ph, b_idx, c_idx, fname))
            rects.sort(key=lambda r: (-r[1], -r[0]))
            cx, cy, shelf_h = 1, 1, 0
            ok = True
            placed = {}
            for pw, ph, b_idx, c_idx, fname in rects:
                if cx + pw + 1 > tw:
                    cx = 1
                    cy += shelf_h + 1
                    shelf_h = 0
                if cy + ph + 1 > th:
                    ok = False
                    break
                placed[(b_idx, c_idx, fname)] = (cx, cy, pw, ph)
                cx += pw + 1
                shelf_h = max(shelf_h, ph)
            if ok:
                grp_placed = placed
                break
        if grp_placed is None:
            raise RuntimeError(f"Could not pack UVs for {identifier} group {grp} into {tw}x{th} at scale {scales_to_try}")
        chosen.update(grp_placed)

    out_bones = []
    for b_idx, b in enumerate(bones_spec):
        ob = {"name": b["name"], "pivot": b["pivot"]}
        if b.get("parent"):
            ob["parent"] = b["parent"]
        if b.get("rotation"):
            ob["rotation"] = b["rotation"]
        out_cubes = []
        for c_idx, c in enumerate(b.get("cubes", [])):
            oc = {"origin": c["origin"], "size": c["size"], "uv": {}}
            if c.get("pivot"):
                oc["pivot"] = c["pivot"]
            if c.get("rotation"):
                oc["rotation"] = c["rotation"]
            for fname in ("north", "south", "east", "west", "up", "down"):
                u, v, uw, uh = chosen[(b_idx, c_idx, fname)]
                oc["uv"][fname] = {"uv": [u, v], "uv_size": [uw, uh]}
            out_cubes.append(oc)
        if out_cubes:
            ob["cubes"] = out_cubes
        out_bones.append(ob)

    return {
        "format_version": "1.12.0",
        "minecraft:geometry": [
            {
                "description": {
                    "identifier": identifier,
                    "texture_width": tw,
                    "texture_height": th,
                    "visible_bounds_width": vis_w,
                    "visible_bounds_height": vis_h,
                    "visible_bounds_offset": [0, vis_h / 2.0, 0] if vis_h > 4 else [0, 0.5, 0],
                },
                "bones": out_bones,
            }
        ],
    }


def paint_nano_island(px, w, h, x0, y0, pw, ph, mat_name: str, accent_rgb, add_neon=False, is_crystal=False, is_screen=False, seed=0):
    x1 = min(w, max(x0 + 1, int(round(x0 + pw))))
    y1 = min(h, max(y0 + 1, int(round(y0 + ph))))
    x0 = max(0, int(round(x0)))
    y0 = max(0, int(round(y0)))
    rw = max(1, x1 - x0)
    rh = max(1, y1 - y0)

    src = MATERIALS[mat_name]
    sw, sh = src.size
    rng = random.Random(seed * 997 + x0 * 31 + y0 * 17)

    if is_screen:
        patch = src.resize((rw, rh), Image.Resampling.BILINEAR)
    else:
        # Sample a rich region proportional to island size (preserving Nano Banana detail)
        crop_w = min(sw, max(48, min(sw, rw * 6)))
        crop_h = min(sh, max(48, min(sh, rh * 6)))
        sx0 = rng.randint(0, max(0, sw - crop_w))
        sy0 = rng.randint(0, max(0, sh - crop_h))
        patch = src.crop((sx0, sy0, sx0 + crop_w, sy0 + crop_h)).resize((rw, rh), Image.Resampling.BILINEAR)

    p_px = patch.load()
    ar, ag, ab = accent_rgb

    for ly in range(rh):
        ny = ly / max(1, rh - 1)
        for lx in range(rw):
            nx = lx / max(1, rw - 1)
            r, g, b, _ = p_px[lx, ly]
            edge = min(lx, rw - 1 - lx, ly, rh - 1 - ly)

            if is_crystal:
                # Faceted magical luminous crystal edge highlight
                if edge == 0:
                    r = r * 0.4 + ar * 0.6 + 35
                    g = g * 0.4 + ag * 0.6 + 35
                    b = b * 0.4 + ab * 0.6 + 35
                else:
                    r = r * 0.85 + ar * 0.15
                    g = g * 0.85 + ag * 0.15
                    b = b * 0.85 + ab * 0.15
            elif is_screen:
                if edge == 0:
                    r, g, b = 45, 58, 74
            else:
                # Crisp chamfer bevel on island borders
                if edge == 0:
                    if lx == 0 or ly == 0:
                        r += 22; g += 24; b += 26
                    else:
                        r -= 24; g -= 24; b -= 24
                if add_neon:
                    if (rw >= rh and 0.36 <= ny <= 0.64 and 0.14 <= nx <= 0.86) or (rh > rw and 0.36 <= nx <= 0.64 and 0.14 <= ny <= 0.86):
                        r, g, b = ar, ag, ab
                        if 0.44 <= (ny if rw >= rh else nx) <= 0.56:
                            r = min(255, ar + 50); g = min(255, ag + 50); b = min(255, ab + 50)

            px[x0 + lx, y0 + ly] = (clamp(r), clamp(g), clamp(b), 255)


def render_atlas(geo_obj, bone_specs: dict, bone_filter=None, seed=1):
    """
    bone_specs: {bone_name: (mat_name, accent_rgb, flags_dict)}
    Strictly paints ONLY inside UV islands, transparent outside (0% background noise).
    """
    g = geo_obj["minecraft:geometry"][0]
    tw = g["description"]["texture_width"]
    th = g["description"]["texture_height"]
    im = Image.new("RGBA", (tw, th), (0, 0, 0, 0))
    px = im.load()
    rects = []
    for b in g["bones"]:
        bname = b["name"]
        if bone_filter is not None and bname not in bone_filter:
            continue
        for c in b.get("cubes", []):
            for fname, fval in c["uv"].items():
                u0, v0 = fval["uv"]
                uw, uh = fval["uv_size"]
                rects.append((bname, fname, u0, v0, uw, uh))

    for idx, (bname, fname, u0, v0, uw, uh) in enumerate(rects):
        mat_name, a_rgb, opts = bone_specs.get(bname, ("titanium", (0, 215, 255), {}))
        paint_nano_island(
            px, tw, th, u0, v0, uw, uh, mat_name, a_rgb,
            add_neon=opts.get("neon", False),
            is_crystal=opts.get("crystal", False),
            is_screen=opts.get("screen", False),
            seed=seed + idx * 13
        )
    return im


def render_glowmask(geo_obj, glow_bones: set, glow_rgb=(45, 235, 255), full_bones=None, seed=1):
    full_bones = full_bones or set()
    g = geo_obj["minecraft:geometry"][0]
    tw = g["description"]["texture_width"]
    th = g["description"]["texture_height"]
    im = Image.new("RGBA", (tw, th), (0, 0, 0, 0))
    px = im.load()
    gr, gg, gb = glow_rgb
    for b in g["bones"]:
        bname = b["name"]
        if bname not in glow_bones:
            continue
        for c in b.get("cubes", []):
            for fval in c["uv"].values():
                u0, v0 = fval["uv"]
                uw, uh = fval["uv_size"]
                x0, y0 = max(0, int(round(u0))), max(0, int(round(v0)))
                x1, y1 = min(tw, max(x0 + 1, int(round(u0 + uw)))), min(th, max(y0 + 1, int(round(v0 + uh))))
                rw, rh = max(1, x1 - x0), max(1, y1 - y0)
                for y in range(y0, y1):
                    ny = (y - y0) / max(1, rh - 1)
                    for x in range(x0, x1):
                        nx = (x - x0) / max(1, rw - 1)
                        if bname in full_bones:
                            edge = min(x - x0, x1 - 1 - x, y - y0, y1 - 1 - y)
                            alpha = 190 if edge == 0 else 245
                        else:
                            if (rw >= rh and 0.36 <= ny <= 0.64 and 0.14 <= nx <= 0.86) or (rh > rw and 0.36 <= nx <= 0.64 and 0.14 <= ny <= 0.86):
                                alpha = 240
                            else:
                                alpha = 0
                        if alpha > 0:
                            var = ((hash((x, y, seed)) & 7) - 3) * 3
                            px[x, y] = (clamp(gr + var), clamp(gg + var), clamp(gb + var), alpha)
    return im


def save_json(path: Path, obj: dict):
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(obj, indent=2) + "\n", encoding="utf-8")


# =====================================================================
# 1. BASE CORE (T0, T1, T2, T3, BROKEN) — UNIQUE SKELETON, ANIMATION & TEXTURES PER TIER
#    Oval tapered magical crystal pointing downward!
# =====================================================================
def build_oval_crystal_cubes(cy: int, tier: int, broken: bool) -> list:
    """
    Builds a multi-layered oval faceted magical crystal tapering to a sharp point at the bottom and top.
    """
    if tier == 0 or broken:
        # Compact 5-layer tapered oval crystal (bottom tip -> bulge -> top tip)
        return [
            {"origin": [-1, cy, -1], "size": [2, 3, 2]},              # bottom tip
            {"origin": [-2, cy + 3, -2], "size": [4, 3, 4]},          # lower taper
            {"origin": [-3, cy + 6, -3], "size": [6, 5, 6]},          # oval core
            {"origin": [-2, cy + 6, -2], "size": [4, 5, 4], "pivot": [0, cy + 8.5, 0], "rotation": [0, 45, 0]},  # angled facet
            {"origin": [-2, cy + 11, -2], "size": [4, 3, 4]},         # upper taper
            {"origin": [-1, cy + 14, -1], "size": [2, 3, 2]},         # top tip
        ]
    elif tier == 1:
        # 7-layer sleek oval crystal
        return [
            {"origin": [-1, cy, -1], "size": [2, 3, 2]},
            {"origin": [-2, cy + 3, -2], "size": [4, 3, 4]},
            {"origin": [-3, cy + 6, -3], "size": [6, 3, 6]},
            {"origin": [-4, cy + 9, -4], "size": [8, 5, 8]},
            {"origin": [-3, cy + 9, -3], "size": [6, 5, 6], "pivot": [0, cy + 11.5, 0], "rotation": [0, 45, 0]},
            {"origin": [-3, cy + 14, -3], "size": [6, 3, 6]},
            {"origin": [-2, cy + 17, -2], "size": [4, 3, 4]},
            {"origin": [-1, cy + 20, -1], "size": [2, 3, 2]},
        ]
    else:
        # Grand T2/T3 7-layer faceted oval crystal with double 45-deg prism facets
        w_max = 8 if tier == 2 else 10
        h_mid = 6 if tier == 2 else 7
        return [
            {"origin": [-1, cy, -1], "size": [2, 3, 2]},
            {"origin": [-2, cy + 3, -2], "size": [4, 3, 4]},
            {"origin": [-3, cy + 6, -3], "size": [6, 3, 6]},
            {"origin": [-w_max // 2, cy + 9, -w_max // 2], "size": [w_max, h_mid, w_max]},
            {"origin": [-(w_max - 2) // 2, cy + 8, -(w_max - 2) // 2], "size": [w_max - 2, h_mid + 2, w_max - 2],
             "pivot": [0, cy + 9 + h_mid / 2.0, 0], "rotation": [0, 45, 0]},
            {"origin": [-3, cy + 9 + h_mid, -3], "size": [6, 3, 6]},
            {"origin": [-2, cy + 12 + h_mid, -2], "size": [4, 3, 4]},
            {"origin": [-1, cy + 15 + h_mid, -1], "size": [2, 3, 2]},
        ]


def build_base_core_geo(tier_name: str, tier: int, broken=False):
    # Distinct pedestal & root per tier
    if tier == 0 and not broken:
        root_cubes = [{"origin": [-8, 0, -8], "size": [16, 4, 16]}]
        pedestal_cubes = [{"origin": [-6, 4, -6], "size": [12, 4, 12]}]
    elif tier == 1 and not broken:
        root_cubes = [{"origin": [-14, 0, -14], "size": [28, 4, 28]}]
        pedestal_cubes = [
            {"origin": [-10, 4, -10], "size": [20, 5, 20]},
            {"origin": [-6, 9, -6], "size": [12, 3, 12]},
        ]
    elif tier == 2 and not broken:
        root_cubes = [{"origin": [-16, 0, -16], "size": [32, 4, 32]}]
        pedestal_cubes = [
            {"origin": [-12, 4, -12], "size": [24, 5, 24]},
            {"origin": [-8, 9, -8], "size": [16, 4, 16]},
        ]
    else:
        # T3 & Broken monumental base
        root_cubes = [
            {"origin": [-16, 0, -16], "size": [32, 4, 32]},
            {"origin": [-14, 4, -14], "size": [28, 2, 28]},
        ]
        pedestal_cubes = [
            {"origin": [-11, 6, -11], "size": [22, 5, 22]},
            {"origin": [-7, 11, -7], "size": [14, 4, 14]},
        ]

    bones = [
        {"name": "root", "pivot": [0, 0, 0], "cubes": root_cubes},
        {"name": "pedestal", "pivot": [0, 4, 0], "cubes": pedestal_cubes},
    ]

    # Distinct pylons per tier
    pylon_cubes = []
    if tier == 0 and not broken:
        for sx in (-1, 1):
            for sz in (-1, 1):
                pylon_cubes.append({"origin": [sx * 7 - 2, 4, sz * 7 - 2], "size": [4, 10, 4]})
    elif broken:
        pylon_cubes = [
            {"origin": [-15, 4, -15], "size": [5, 11, 5], "pivot": [-12, 4, -12], "rotation": [8, 0, -12]},
            {"origin": [10, 4, -15], "size": [5, 8, 5], "pivot": [12, 4, -12], "rotation": [-10, 0, 14]},
            {"origin": [-15, 4, 10], "size": [5, 13, 5]},
            {"origin": [10, 4, 10], "size": [5, 7, 5]},
        ]
    else:
        pylon_h = 12 + tier * 5
        spread = 12 if tier == 1 else 14
        for sx in (-1, 1):
            for sz in (-1, 1):
                px_o = sx * spread - 3
                pz_o = sz * spread - 3
                pylon_cubes.append({"origin": [px_o, 4, pz_o], "size": [6, pylon_h, 6]})
                if tier >= 2:
                    pylon_cubes.append({"origin": [px_o - 1, 4 + pylon_h, pz_o - 1], "size": [8, 3, 8]})
                if tier >= 3:
                    pylon_cubes.append({"origin": [px_o + 1, 7 + pylon_h, pz_o + 1], "size": [4, 4, 4]})
    bones.append({"name": "pylons", "pivot": [0, 4, 0], "cubes": pylon_cubes})

    # Distinct stabilizers per tier
    if tier == 0 and not broken:
        stab_cubes = [
            {"origin": [-7, 9, -1], "size": [3, 4, 2]},
            {"origin": [4, 9, -1], "size": [3, 4, 2]},
        ]
    elif tier == 1 and not broken:
        stab_cubes = [
            {"origin": [-10, 12, -2], "size": [4, 6, 4]},
            {"origin": [6, 12, -2], "size": [4, 6, 4]},
            {"origin": [-2, 12, -10], "size": [4, 6, 4]},
            {"origin": [-2, 12, 6], "size": [4, 6, 4]},
        ]
    else:
        stab_cubes = [
            {"origin": [-12, 13, -2], "size": [4, 7, 4]},
            {"origin": [8, 13, -2], "size": [4, 7, 4]},
            {"origin": [-2, 13, -12], "size": [4, 7, 4]},
            {"origin": [-2, 13, 8], "size": [4, 7, 4]},
            {"origin": [-9, 19, -1], "size": [3, 4, 2]},
            {"origin": [6, 19, -1], "size": [3, 4, 2]},
        ]
    bones.append({"name": "stabilizers", "pivot": [0, 14, 0], "cubes": stab_cubes})

    # Distinct rings per tier
    ring_y = 18 if tier == 0 else (26 + tier)
    ir = 8 if tier == 0 else (11 + tier)
    bones.append({
        "name": "ring_inner",
        "pivot": [0, ring_y, 0],
        "cubes": [
            {"origin": [-ir, ring_y - 1, -ir], "size": [ir * 2, 2, 2]},
            {"origin": [-ir, ring_y - 1, ir - 2], "size": [ir * 2, 2, 2]},
            {"origin": [-ir, ring_y - 1, -ir + 2], "size": [2, 2, ir * 2 - 4]},
            {"origin": [ir - 2, ring_y - 1, -ir + 2], "size": [2, 2, ir * 2 - 4]},
        ],
    })
    outer_r = 10 if tier == 0 else (14 + tier)
    bones.append({
        "name": "ring_outer",
        "pivot": [0, ring_y, 0],
        "cubes": [
            {"origin": [-outer_r, ring_y - 1, -outer_r], "size": [outer_r * 2, 2, 2]},
            {"origin": [-outer_r, ring_y - 1, outer_r - 2], "size": [outer_r * 2, 2, 2]},
            {"origin": [-outer_r, ring_y - 1, -outer_r + 2], "size": [2, 2, outer_r * 2 - 4]},
            {"origin": [outer_r - 2, ring_y - 1, -outer_r + 2], "size": [2, 2, outer_r * 2 - 4]},
        ],
    })
    apex_y = 26 if tier == 0 else (34 + tier * 2 if not broken else 20)
    ar = 5 if tier == 0 else (6 + (1 if tier >= 3 else 0))
    bones.append({
        "name": "ring_apex",
        "pivot": [0, apex_y, 0],
        "cubes": [
            {"origin": [-ar, apex_y, -ar], "size": [ar * 2, 2, 2]},
            {"origin": [-ar, apex_y, ar - 2], "size": [ar * 2, 2, 2]},
            {"origin": [-ar, apex_y, -ar + 2], "size": [2, 2, ar * 2 - 4]},
            {"origin": [ar - 2, apex_y, -ar + 2], "size": [2, 2, ar * 2 - 4]},
        ],
    })

    # Oval tapered magical crystal pointing down!
    cy = 10 if (tier == 0 and not broken) else (16 if not broken else 13)
    crystal_cubes = build_oval_crystal_cubes(cy, tier, broken)
    bones.append({
        "name": "crystal",
        "pivot": [0, cy + 10, 0],
        "rotation": [10, 0, 22] if broken else [0, 0, 0],
        "cubes": crystal_cubes,
    })

    shard_r = 7 if tier == 0 else (10 + tier)
    shard_cubes = [
        {"origin": [-shard_r, cy + 6, -1], "size": [2, 5, 2]},
        {"origin": [shard_r - 2, cy + 6, -1], "size": [2, 5, 2]},
    ]
    if tier >= 1 and not broken:
        shard_cubes.extend([
            {"origin": [-1, cy + 8, -shard_r], "size": [2, 5, 2]},
            {"origin": [-1, cy + 8, shard_r - 2], "size": [2, 5, 2]},
        ])
    if tier >= 3 and not broken:
        shard_cubes.extend([
            {"origin": [-shard_r + 2, cy + 12, -shard_r + 2], "size": [2, 4, 2]},
            {"origin": [shard_r - 4, cy + 12, shard_r - 4], "size": [2, 4, 2]},
        ])
    bones.append({"name": "crystal_shards", "pivot": [0, cy + 10, 0], "cubes": shard_cubes})

    return pack_and_build_geo(
        f"geometry.basenexus.base_core_{tier_name}",
        bones, tw=256, th=256, vis_w=4, vis_h=4,
        uv_groups=[{"root", "pedestal"}, {"pylons"}, {"stabilizers"}, {"ring_inner", "ring_outer", "ring_apex"}, {"crystal", "crystal_shards"}],
        fixed_scale=2,
    )


def build_core_animation(tier_name: str, tier: int, broken=False) -> dict:
    # Distinct motion speeds and tilts per tier skeleton!
    spd = 1.0 + tier * 0.25
    bob = 1.2 + tier * 0.4
    tilt = 8.0 + tier * 4.0
    if broken:
        return {
            "format_version": "1.8.0",
            "animations": {
                f"animation.base_core_{tier_name}.idle": {
                    "loop": True, "animation_length": 2.0,
                    "bones": {
                        "crystal": {"rotation": {"0.0": [8, 0, 18], "1.0": [10, 0, 21], "2.0": [8, 0, 18]}},
                        "ring_inner": {"rotation": {"0.0": [12, 0, -8], "2.0": [12, 0, -8]}},
                    },
                },
                f"animation.base_core_{tier_name}.overdrive": {
                    "loop": True, "animation_length": 1.0,
                    "bones": {"crystal": {"rotation": {"0.0": [8, 0, 18], "0.5": [11, 0, 22], "1.0": [8, 0, 18]}}},
                },
                f"animation.base_core_{tier_name}.broken": {
                    "loop": True, "animation_length": 2.4,
                    "bones": {
                        "crystal": {
                            "position": {"0.0": [0, -2, 0], "1.2": [0, -2.5, 0], "2.4": [0, -2, 0]},
                            "rotation": {"0.0": [12, 0, 22], "1.2": [14, 4, 24], "2.4": [12, 0, 22]},
                        },
                        "ring_outer": {"rotation": {"0.0": [15, 0, -12], "2.4": [15, 0, -12]}},
                    },
                },
            },
        }

    return {
        "format_version": "1.8.0",
        "animations": {
            f"animation.base_core_{tier_name}.idle": {
                "loop": True, "animation_length": 4.0,
                "bones": {
                    "crystal": {
                        "position": {"0.0": [0, 0, 0], "2.0": [0, bob, 0], "4.0": [0, 0, 0]},
                        "rotation": {"0.0": [0, 0, 0], "4.0": [0, 360, 0]},
                    },
                    "crystal_shards": {
                        "position": {"0.0": [0, 0, 0], "2.0": [0, -bob * 0.7, 0], "4.0": [0, 0, 0]},
                        "rotation": {"0.0": [0, 0, 0], "4.0": [0, -360, 0]},
                    },
                    "ring_inner": {"rotation": {"0.0": [tilt, 0, 0], "4.0": [tilt, 360, 0]}},
                    "ring_outer": {"rotation": {"0.0": [-tilt, 0, tilt * 0.5], "4.0": [-tilt, -360, tilt * 0.5]}},
                    "ring_apex": {"rotation": {"0.0": [0, 0, 0], "4.0": [0, 360 * spd, 0]}},
                },
            },
            f"animation.base_core_{tier_name}.overdrive": {
                "loop": True, "animation_length": 1.6,
                "bones": {
                    "crystal": {
                        "position": {"0.0": [0, 0, 0], "0.8": [0, bob * 1.6, 0], "1.6": [0, 0, 0]},
                        "rotation": {"0.0": [0, 0, 0], "1.6": [0, 360, 0]},
                    },
                    "crystal_shards": {"rotation": {"0.0": [0, 0, 0], "1.6": [0, -720, 0]}},
                    "ring_inner": {"rotation": {"0.0": [tilt * 1.5, 0, 0], "1.6": [tilt * 1.5, 360, 0]}},
                    "ring_outer": {"rotation": {"0.0": [-tilt * 1.5, 0, 0], "1.6": [-tilt * 1.5, -360, 0]}},
                    "ring_apex": {"rotation": {"0.0": [0, 0, 0], "1.6": [0, 720, 0]}},
                },
            },
            f"animation.base_core_{tier_name}.broken": {
                "loop": True, "animation_length": 2.0,
                "bones": {
                    "crystal": {"rotation": {"0.0": [10, 0, 20], "1.0": [12, 0, 22], "2.0": [10, 0, 20]}},
                },
            },
        },
    }


TIER_MATERIAL_THEMES = {
    "t0": {
        "pedestal": {"root": ("gunmetal_copper", (70, 195, 245), {}), "pedestal": ("coils", (195, 130, 65), {})},
        "pylon": {"pylons": ("titanium", (80, 215, 255), {"neon": True})},
        "stabilizer": {"stabilizers": ("brass", (200, 155, 70), {})},
        "ring": {"ring_inner": ("shield_glass", (90, 230, 255), {"crystal": True}), "ring_outer": ("crystal_t0", (90, 230, 255), {"crystal": True}), "ring_apex": ("shield_glass", (110, 240, 255), {"crystal": True})},
        "crystal": {"crystal": ("crystal_t0", (110, 225, 255), {"crystal": True}), "crystal_shards": ("crystal_t0", (140, 240, 255), {"crystal": True})},
    },
    "t1": {
        "pedestal": {"root": ("titanium", (50, 220, 255), {}), "pedestal": ("brass", (185, 145, 65), {})},
        "pylon": {"pylons": ("cobalt_circuit", (45, 235, 255), {"neon": True})},
        "stabilizer": {"stabilizers": ("coils", (210, 120, 55), {})},
        "ring": {"ring_inner": ("crystal_t1", (70, 245, 255), {"crystal": True}), "ring_outer": ("cobalt_circuit", (70, 245, 255), {"neon": True}), "ring_apex": ("crystal_t1", (110, 250, 255), {"crystal": True})},
        "crystal": {"crystal": ("crystal_t1", (75, 245, 255), {"crystal": True}), "crystal_shards": ("crystal_t1", (120, 255, 255), {"crystal": True})},
    },
    "t2": {
        "pedestal": {"root": ("cobalt_circuit", (90, 160, 255), {}), "pedestal": ("titanium", (120, 190, 255), {})},
        "pylon": {"pylons": ("brass", (110, 185, 255), {"neon": True})},
        "stabilizer": {"stabilizers": ("gunmetal_copper", (130, 195, 255), {"neon": True})},
        "ring": {"ring_inner": ("arcane_ring", (120, 190, 255), {"crystal": True}), "ring_outer": ("crystal_t2", (100, 170, 255), {"crystal": True}), "ring_apex": ("arcane_ring", (160, 210, 255), {"crystal": True})},
        "crystal": {"crystal": ("crystal_t2", (120, 185, 255), {"crystal": True}), "crystal_shards": ("crystal_t2", (160, 215, 255), {"crystal": True})},
    },
    "t3": {
        "pedestal": {"root": ("obsidian_rune", (215, 145, 255), {}), "pedestal": ("brass", (230, 175, 85), {})},
        "pylon": {"pylons": ("obsidian_rune", (200, 125, 255), {"neon": True})},
        "stabilizer": {"stabilizers": ("cobalt_circuit", (210, 150, 255), {"neon": True})},
        "ring": {"ring_inner": ("arcane_ring", (220, 150, 255), {"crystal": True}), "ring_outer": ("obsidian_rune", (220, 150, 255), {"neon": True}), "ring_apex": ("crystal_t3", (235, 175, 255), {"crystal": True})},
        "crystal": {"crystal": ("crystal_t3", (225, 160, 255), {"crystal": True}), "crystal_shards": ("crystal_t3", (245, 195, 255), {"crystal": True})},
    },
    "broken": {
        "pedestal": {"root": ("broken_metal", (130, 55, 50), {}), "pedestal": ("broken_metal", (115, 50, 45), {})},
        "pylon": {"pylons": ("broken_metal", (140, 60, 50), {})},
        "stabilizer": {"stabilizers": ("broken_metal", (120, 50, 45), {})},
        "ring": {"ring_inner": ("broken_metal", (110, 45, 40), {}), "ring_outer": ("broken_metal", (110, 45, 40), {}), "ring_apex": ("broken_metal", (110, 45, 40), {})},
        "crystal": {"crystal": ("crystal_broken", (160, 60, 55), {"crystal": True}), "crystal_shards": ("crystal_broken", (140, 50, 45), {"crystal": True})},
    },
}

for idx_t, (tname, tnum, brk) in enumerate([("t0", 0, False), ("t1", 1, False), ("t2", 2, False), ("t3", 3, False), ("broken", 0, True)]):
    geo_obj = build_base_core_geo(tname, tnum, brk)
    save_json(GEO_DIR / "block" / f"base_core_{tname}.geo.json", geo_obj)
    save_json(ANIM_DIR / "block" / f"base_core_{tname}.animation.json", build_core_animation(tname, tnum, brk))
    theme = TIER_MATERIAL_THEMES[tname]
    render_atlas(geo_obj, theme["pedestal"], bone_filter={"root", "pedestal"}, seed=100 + idx_t * 31).save(TEX_DIR / "block" / f"base_core_{tname}_pedestal.png")
    render_atlas(geo_obj, theme["pylon"], bone_filter={"pylons"}, seed=200 + idx_t * 31).save(TEX_DIR / "block" / f"base_core_{tname}_pylon.png")
    render_atlas(geo_obj, theme["stabilizer"], bone_filter={"stabilizers"}, seed=300 + idx_t * 31).save(TEX_DIR / "block" / f"base_core_{tname}_stabilizer.png")
    render_atlas(geo_obj, theme["ring"], bone_filter={"ring_inner", "ring_outer", "ring_apex"}, seed=400 + idx_t * 31).save(TEX_DIR / "block" / f"base_core_{tname}_ring.png")
    render_atlas(geo_obj, theme["crystal"], bone_filter={"crystal", "crystal_shards"}, seed=500 + idx_t * 31).save(TEX_DIR / "block" / f"base_core_{tname}_crystal.png")


# =====================================================================
# 2. CONTROL TERMINAL (128x128, Nano Banana textures)
# =====================================================================
ct_geo = pack_and_build_geo("geometry.basenexus.control_terminal", [
    {"name": "base", "pivot": [0, 0, 0], "cubes": [{"origin": [-7, 0, -7], "size": [14, 3, 14]}]},
    {"name": "pedestal", "pivot": [0, 3, 0], "cubes": [
        {"origin": [-4, 3, -4], "size": [8, 8, 8]},
        {"origin": [-6, 11, -5], "size": [12, 2, 10]},
    ]},
    {"name": "emitters", "pivot": [0, 13, 0], "cubes": [
        {"origin": [-6, 13, -5], "size": [2, 2, 2]},
        {"origin": [4, 13, -5], "size": [2, 2, 2]},
        {"origin": [-6, 13, 3], "size": [2, 2, 2]},
        {"origin": [4, 13, 3], "size": [2, 2, 2]},
    ]},
    {"name": "holo_screen", "pivot": [0, 16, 0], "rotation": [-20, 0, 0], "cubes": [
        {"origin": [-7, 14, -1], "size": [14, 8, 1]},
    ]},
], tw=128, th=128, vis_w=2, vis_h=2, fixed_scale=2)
save_json(GEO_DIR / "block" / "control_terminal.geo.json", ct_geo)
render_atlas(ct_geo, {
    "base": ("cobalt_circuit", (0, 220, 255), {}),
    "pedestal": ("brass", (180, 140, 62), {}),
    "emitters": ("titanium", (40, 235, 255), {"neon": True}),
    "holo_screen": ("screen", (40, 235, 255), {"screen": True}),
}, seed=710).save(TEX_DIR / "block" / "control_terminal.png")
render_glowmask(ct_geo, {"emitters", "holo_screen"}, glow_rgb=(45, 235, 255), full_bones={"emitters", "holo_screen"}, seed=720).save(TEX_DIR / "block" / "control_terminal_glowmask.png")


# =====================================================================
# 3. KINETIC INPUT (128x128, Nano Banana textures)
# =====================================================================
ki_geo = pack_and_build_geo("geometry.basenexus.kinetic_input", [
    {"name": "chassis", "pivot": [0, 0, 0], "cubes": [
        {"origin": [-7, 1, -5], "size": [14, 13, 10]},
        {"origin": [-4, 4, -6], "size": [8, 8, 1]},
        {"origin": [-4, 4, 5], "size": [8, 8, 1]},
    ]},
    {"name": "top_port", "pivot": [0, 14, 0], "cubes": [{"origin": [-5, 14, -4], "size": [10, 2, 8]}]},
    {"name": "coils", "pivot": [0, 8, 0], "cubes": [
        {"origin": [-8, 3, -4], "size": [1, 8, 8]},
        {"origin": [7, 3, -4], "size": [1, 8, 8]},
    ]},
    {"name": "rotor_shaft", "pivot": [0, 8, 0], "cubes": [
        {"origin": [-2, 6, -8], "size": [4, 4, 16]},
    ]},
], tw=128, th=128, vis_w=2, vis_h=2,
uv_groups=[{"chassis"}, {"top_port"}, {"coils"}, {"rotor_shaft"}], fixed_scale=2)
save_json(GEO_DIR / "block" / "kinetic_input.geo.json", ki_geo)
render_atlas(ki_geo, {"chassis": ("brass", (185, 142, 60), {})}, bone_filter={"chassis"}, seed=810).save(TEX_DIR / "block" / "kinetic_chassis.png")
render_atlas(ki_geo, {"top_port": ("cobalt_circuit", (40, 225, 255), {"neon": True})}, bone_filter={"top_port"}, seed=820).save(TEX_DIR / "block" / "kinetic_input.png")
render_atlas(ki_geo, {"coils": ("coils", (195, 112, 52), {})}, bone_filter={"coils"}, seed=830).save(TEX_DIR / "block" / "kinetic_coils.png")
render_atlas(ki_geo, {"rotor_shaft": ("gunmetal_copper", (185, 145, 68), {})}, bone_filter={"rotor_shaft"}, seed=840).save(TEX_DIR / "block" / "kinetic_shaft.png")


# =====================================================================
# 4. SHIELD GATE (256x256, Nano Banana textures)
# =====================================================================
def build_shield_gate_geo(name: str, w_blocks: int, h_blocks: int, tw=256, th=256, fixed_scale=2):
    w_px = w_blocks * 16
    h_px = h_blocks * 16
    half_w = w_px // 2
    post_w = 4
    bones = [
        {"name": "gate_plinth", "pivot": [0, 0, 0], "cubes": [{"origin": [-half_w, 0, -6], "size": [w_px, 2, 12]}]},
        {"name": "gate_posts", "pivot": [0, 2, 0], "cubes": [
            {"origin": [-half_w, 2, -4], "size": [post_w, h_px - 4, 8]},
            {"origin": [half_w - post_w, 2, -4], "size": [post_w, h_px - 4, 8]},
        ]},
        {"name": "gate_arch", "pivot": [0, h_px - 2, 0], "cubes": [{"origin": [-half_w, h_px - 2, -5], "size": [w_px, 4, 10]}]},
        {"name": "gate_emitters", "pivot": [0, h_px // 2, 0], "cubes": [
            {"origin": [-half_w + post_w, 4, -2], "size": [2, max(4, h_px - 8), 4]},
            {"origin": [half_w - post_w - 2, 4, -2], "size": [2, max(4, h_px - 8), 4]},
            {"origin": [-half_w + post_w, h_px - 4, -2], "size": [max(4, w_px - post_w * 2), 2, 4]},
        ]},
    ]
    return pack_and_build_geo(
        f"geometry.basenexus.{name}", bones, tw=tw, th=th,
        vis_w=max(4, w_blocks + 2), vis_h=max(4, h_blocks + 2),
        uv_groups=[{"gate_plinth"}, {"gate_posts"}, {"gate_arch"}, {"gate_emitters"}],
        fixed_scale=fixed_scale,
    )


for idx_sg, (gname, wb, hb, fs) in enumerate([
    ("shield_gate", 2, 3, 2),
    ("shield_gate_1x2", 1, 2, 2),
    ("shield_gate_2x3", 2, 3, 2),
    ("shield_gate_4x4", 4, 4, None),
    ("shield_gate_6x5", 6, 5, None),
]):
    sg_obj = build_shield_gate_geo(gname, wb, hb, tw=256, th=256, fixed_scale=fs)
    save_json(GEO_DIR / "block" / f"{gname}.geo.json", sg_obj)
    if gname != "shield_gate":
        render_atlas(sg_obj, {"gate_plinth": ("gunmetal_copper", (0, 215, 250), {})}, bone_filter={"gate_plinth"}, seed=910 + idx_sg).save(TEX_DIR / "block" / f"{gname}_plinth.png")
        render_atlas(sg_obj, {"gate_posts": ("brass", (175, 138, 65), {})}, bone_filter={"gate_posts"}, seed=920 + idx_sg).save(TEX_DIR / "block" / f"{gname}_post.png")
        render_atlas(sg_obj, {"gate_arch": ("cobalt_circuit", (0, 215, 250), {"neon": True})}, bone_filter={"gate_arch"}, seed=930 + idx_sg).save(TEX_DIR / "block" / f"{gname}_arch.png")
        render_glowmask(sg_obj, {"gate_emitters"}, glow_rgb=(45, 235, 255), full_bones={"gate_emitters"}, seed=940 + idx_sg).save(TEX_DIR / "block" / f"{gname}_glowmask.png")

sg_item = json.loads((GEO_DIR / "block" / "shield_gate.geo.json").read_text())
render_atlas(sg_item, {"gate_plinth": ("gunmetal_copper", (0, 215, 250), {})}, bone_filter={"gate_plinth"}, seed=910).save(TEX_DIR / "block" / "shield_gate_plinth.png")
render_atlas(sg_item, {"gate_posts": ("brass", (175, 138, 65), {})}, bone_filter={"gate_posts"}, seed=920).save(TEX_DIR / "block" / "shield_gate_post.png")
render_atlas(sg_item, {"gate_arch": ("cobalt_circuit", (0, 215, 250), {"neon": True})}, bone_filter={"gate_arch"}, seed=930).save(TEX_DIR / "block" / "shield_gate_arch.png")
render_glowmask(sg_item, {"gate_emitters"}, glow_rgb=(45, 235, 255), full_bones={"gate_emitters"}, seed=940).save(TEX_DIR / "block" / "shield_gate_glowmask.png")


# =====================================================================
# 5. 3D ITEMS (128x128, Nano Banana textures)
# =====================================================================
crk_geo = pack_and_build_geo("geometry.basenexus.core_repair_kit", [
    {"name": "wrench_body", "pivot": [0, 8, 0], "cubes": [{"origin": [-1, 0, -1], "size": [2, 10, 2]}]},
    {"name": "wrench_head", "pivot": [0, 11, 0], "cubes": [
        {"origin": [-3, 10, -2], "size": [6, 3, 4]},
        {"origin": [-4, 13, -1], "size": [2, 3, 2]},
        {"origin": [2, 13, -1], "size": [2, 3, 2]},
    ]},
    {"name": "wrench_core", "pivot": [0, 12, 0], "cubes": [{"origin": [-1, 11, -3], "size": [2, 2, 6]}]},
], tw=128, th=128, vis_w=2, vis_h=2, fixed_scale=2)
save_json(GEO_DIR / "item" / "core_repair_kit.geo.json", crk_geo)
render_atlas(crk_geo, {
    "wrench_body": ("titanium", (185, 145, 65), {}),
    "wrench_head": ("brass", (185, 145, 65), {}),
    "wrench_core": ("crystal_t1", (80, 245, 255), {"crystal": True}),
}, seed=1010).save(TEX_DIR / "item" / "core_repair_kit_3d.png")
render_glowmask(crk_geo, {"wrench_core"}, glow_rgb=(60, 240, 255), full_bones={"wrench_core"}, seed=1020).save(TEX_DIR / "item" / "core_repair_kit_3d_glowmask.png")

al_geo = pack_and_build_geo("geometry.basenexus.ally_linker", [
    {"name": "linker_body", "pivot": [0, 6, 0], "cubes": [{"origin": [-2, 0, -1], "size": [4, 10, 3]}]},
    {"name": "linker_screen", "pivot": [0, 6, -1], "cubes": [{"origin": [-2, 4, -2], "size": [4, 4, 1]}]},
    {"name": "emitter_tip", "pivot": [0, 10, 0], "cubes": [{"origin": [-1, 10, -1], "size": [2, 4, 2]}]},
], tw=128, th=128, vis_w=2, vis_h=2, fixed_scale=2)
save_json(GEO_DIR / "item" / "ally_linker.geo.json", al_geo)
render_atlas(al_geo, {
    "linker_body": ("cobalt_circuit", (0, 215, 255), {}),
    "linker_screen": ("screen", (50, 235, 255), {"screen": True}),
    "emitter_tip": ("crystal_t1", (90, 250, 255), {"crystal": True}),
}, seed=1110).save(TEX_DIR / "item" / "ally_linker_3d.png")
render_glowmask(al_geo, {"linker_screen", "emitter_tip"}, glow_rgb=(60, 240, 255), full_bones={"linker_screen", "emitter_tip"}, seed=1120).save(TEX_DIR / "item" / "ally_linker_3d_glowmask.png")

pda_geo = pack_and_build_geo("geometry.basenexus.nexus_pda", [
    {"name": "pda_chassis", "pivot": [0, 6, 0], "cubes": [{"origin": [-4, 1, -1], "size": [8, 10, 2]}]},
    {"name": "pda_frame", "pivot": [0, 6, 0], "cubes": [
        {"origin": [-5, 2, -1], "size": [1, 8, 2]},
        {"origin": [4, 2, -1], "size": [1, 8, 2]},
    ]},
    {"name": "pda_screen", "pivot": [0, 6, -1], "cubes": [{"origin": [-3, 3, -2], "size": [6, 7, 1]}]},
    {"name": "pda_antenna", "pivot": [3, 11, 0], "cubes": [{"origin": [2, 11, -1], "size": [2, 4, 2]}]},
], tw=128, th=128, vis_w=2, vis_h=2, fixed_scale=2)
save_json(GEO_DIR / "item" / "nexus_pda.geo.json", pda_geo)
render_atlas(pda_geo, {
    "pda_chassis": ("titanium", (0, 215, 255), {}),
    "pda_frame": ("brass", (195, 155, 72), {}),
    "pda_screen": ("screen", (45, 235, 255), {"screen": True}),
    "pda_antenna": ("cobalt_circuit", (95, 250, 255), {"neon": True}),
}, seed=1210).save(TEX_DIR / "item" / "nexus_pda_3d.png")
render_glowmask(pda_geo, {"pda_screen", "pda_antenna"}, glow_rgb=(50, 235, 255), full_bones={"pda_screen", "pda_antenna"}, seed=1220).save(TEX_DIR / "item" / "nexus_pda_3d_glowmask.png")


# =====================================================================
# 6. CONTROL SHEETS WITH UV GRID OVERLAY
# =====================================================================
def draw_uv_sheet(entries: list, out_path: Path, title: str):
    cell_w, cell_h = 280, 300
    cols = 4
    rows = math.ceil(len(entries) / cols)
    sheet = Image.new("RGBA", (cols * cell_w, rows * cell_h + 36), (18, 20, 26, 255))
    draw = ImageDraw.Draw(sheet)
    draw.text((12, 10), title, fill=(120, 235, 255, 255))

    for i, (label, tex_rel, geo_rel, bfilter) in enumerate(entries):
        col = i % cols
        row = i // cols
        ox = col * cell_w + 12
        oy = row * cell_h + 40

        tex_im = Image.open(TEX_DIR / tex_rel).convert("RGBA")
        bg = Image.new("RGBA", (256, 256), (28, 30, 36, 255))
        bg_draw = ImageDraw.Draw(bg)
        for cy in range(0, 256, 16):
            for cx in range(0, 256, 16):
                if ((cx // 16) + (cy // 16)) % 2 == 0:
                    bg_draw.rectangle([cx, cy, cx + 15, cy + 15], fill=(38, 41, 48, 255))

        scaled = tex_im.resize((256, 256), Image.NEAREST)
        bg.alpha_composite(scaled)

        geo_obj = json.loads((GEO_DIR / geo_rel).read_text(encoding="utf-8"))
        g = geo_obj["minecraft:geometry"][0]
        tw = g["description"]["texture_width"]
        th = g["description"]["texture_height"]
        sx = 256.0 / tw
        sy = 256.0 / th
        ov = ImageDraw.Draw(bg)
        for b in g["bones"]:
            if bfilter is not None and b["name"] not in bfilter:
                continue
            for c in b.get("cubes", []):
                for fval in c["uv"].values():
                    u0, v0 = fval["uv"]
                    uw, uh = fval["uv_size"]
                    rx0 = int(round(u0 * sx))
                    ry0 = int(round(v0 * sy))
                    rx1 = int(round((u0 + uw) * sx)) - 1
                    ry1 = int(round((v0 + uh) * sy)) - 1
                    ov.rectangle([rx0, ry0, max(rx0, rx1), max(ry0, ry1)], outline=(255, 80, 180, 220), width=1)

        sheet.paste(bg, (ox, oy))
        draw.text((ox, oy + 260), label, fill=(235, 240, 245, 255))

    sheet.save(out_path)


draw_uv_sheet([
    ("t0_pedestal (256)", "block/base_core_t0_pedestal.png", "block/base_core_t0.geo.json", {"root", "pedestal"}),
    ("t0_crystal (256)", "block/base_core_t0_crystal.png", "block/base_core_t0.geo.json", {"crystal", "crystal_shards"}),
    ("t1_pylon (256)", "block/base_core_t1_pylon.png", "block/base_core_t1.geo.json", {"pylons"}),
    ("t1_crystal (256)", "block/base_core_t1_crystal.png", "block/base_core_t1.geo.json", {"crystal", "crystal_shards"}),
    ("t2_stabilizer (256)", "block/base_core_t2_stabilizer.png", "block/base_core_t2.geo.json", {"stabilizers"}),
    ("t2_crystal (256)", "block/base_core_t2_crystal.png", "block/base_core_t2.geo.json", {"crystal", "crystal_shards"}),
    ("t3_pedestal (256)", "block/base_core_t3_pedestal.png", "block/base_core_t3.geo.json", {"root", "pedestal"}),
    ("t3_crystal (256)", "block/base_core_t3_crystal.png", "block/base_core_t3.geo.json", {"crystal", "crystal_shards"}),
    ("broken_pedestal", "block/base_core_broken_pedestal.png", "block/base_core_broken.geo.json", {"root", "pedestal"}),
    ("broken_crystal", "block/base_core_broken_crystal.png", "block/base_core_broken.geo.json", {"crystal", "crystal_shards"}),
    ("control_terminal", "block/control_terminal.png", "block/control_terminal.geo.json", None),
    ("kinetic_chassis", "block/kinetic_chassis.png", "block/kinetic_input.geo.json", {"chassis"}),
], UV_SHEETS_DIR / "uv_control_sheet_blocks.png", "Base Nexus - Nano Banana Per-Tier Atlases with UV Wireframe")

print("Rebuilt all unique per-tier skeletons, animations, oval crystals, and Nano Banana textures.")
