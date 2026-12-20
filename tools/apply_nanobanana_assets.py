import hashlib
import json
import math
from pathlib import Path
from PIL import Image, ImageDraw, ImageEnhance, ImageOps

ROOT = Path("/working_dir/c_9e1e4c83116c0161/project_work")
ASSETS = ROOT / "src" / "main" / "resources" / "assets" / "basenexus"
GEO_DIR = ASSETS / "geo"
TEX_DIR = ASSETS / "textures"
ANIM_DIR = ASSETS / "animations"
GEN_DIR = Path("/working_dir/c_9e1e4c83116c0161/user_uploaded_files/ttl=63d/tool_generated")

# Load Nano Banana generated sheets
NB_CRYSTAL_CYAN = Image.open(GEN_DIR / "watermarked_img_16766395779693824484.jpg").convert("RGBA")
NB_CRYSTAL_T5 = Image.open(GEN_DIR / "watermarked_img_2540909366234305160.jpg").convert("RGBA")
NB_TITANIUM = Image.open(GEN_DIR / "watermarked_img_9680640651770269874.jpg").convert("RGBA")
NB_RADAR = Image.open(GEN_DIR / "watermarked_img_938054235646040372.jpg").convert("RGBA")
NB_CREATE = Image.open(GEN_DIR / "watermarked_img_17322022894383481071.jpg").convert("RGBA")
NB_COLLECTOR = Image.open(GEN_DIR / "watermarked_img_18345211048661025638.jpg").convert("RGBA")


def build_pvo_radar_geo():
    """Creates a 3.75-block tall Military PVO/RLS Phased-Array Radar (ФАР) geo.json with clean UV packing."""
    cubes_by_bone = {
        "base_tripod": [
            # Heavy octagonal armored base plinth (y=0..6)
            {"origin": [-14, 0, -14], "size": [28, 6, 28]},
            # 4 corner hydraulic outriggers
            {"origin": [-16, 0, -16], "size": [6, 4, 6]},
            {"origin": [10, 0, -16], "size": [6, 4, 6]},
            {"origin": [-16, 0, 10], "size": [6, 4, 6]},
            {"origin": [10, 0, 10], "size": [6, 4, 6]},
            # Central armored pedestal collar (y=6..14)
            {"origin": [-9, 6, -9], "size": [18, 8, 18]},
            # Lattice mast legs (y=14..34)
            {"origin": [-7, 14, -7], "size": [4, 20, 4]},
            {"origin": [3, 14, -7], "size": [4, 20, 4]},
            {"origin": [-7, 14, 3], "size": [4, 20, 4]},
            {"origin": [3, 14, 3], "size": [4, 20, 4]},
            # Cross-bracing rings (y=20, y=28)
            {"origin": [-8, 20, -8], "size": [16, 2, 16]},
            {"origin": [-8, 28, -8], "size": [16, 2, 16]},
            # Upper azimuth bearing collar (y=34..38)
            {"origin": [-9, 34, -9], "size": [18, 4, 18]},
        ],
        "terminal_console": [
            # Tactical console pedestal & armored screen housing
            {"origin": [-6, 6, -15], "size": [12, 10, 6]},
            {"origin": [-7, 16, -16], "size": [14, 8, 7], "rotation": [-20, 0, 0], "pivot": [0, 16, -12]},
        ],
        "radar_head": [
            # Rotating azimuth turret housing (y=38..46)
            {"origin": [-8, 38, -8], "size": [16, 8, 16]},
            # Left & right elevation trunnion arms
            {"origin": [-12, 40, -4], "size": [4, 10, 8]},
            {"origin": [8, 40, -4], "size": [4, 10, 8]},
        ],
        "radar_dish": [
            # Main flat Phased-Array Radar Grille (ФАР) panel, tilted 18 deg back
            {"origin": [-16, 42, -3], "size": [32, 22, 4], "rotation": [-18, 0, 0], "pivot": [0, 46, 0]},
            # Rear RF waveguide & cooling radiator box
            {"origin": [-10, 45, 1], "size": [20, 14, 6], "rotation": [-18, 0, 0], "pivot": [0, 46, 0]},
            # Top & bottom armored array rim bars
            {"origin": [-17, 63, -4], "size": [34, 3, 6], "rotation": [-18, 0, 0], "pivot": [0, 46, 0]},
            {"origin": [-17, 40, -4], "size": [34, 3, 6], "rotation": [-18, 0, 0], "pivot": [0, 46, 0]},
        ],
        "antenna_tip": [
            # Left & right aviation warning beacons on top of array
            {"origin": [-15, 66, -2], "size": [3, 4, 3], "rotation": [-18, 0, 0], "pivot": [0, 46, 0]},
            {"origin": [12, 66, -2], "size": [3, 4, 3], "rotation": [-18, 0, 0], "pivot": [0, 46, 0]},
            # Central IFF transponder mast
            {"origin": [-1, 46, -1], "size": [2, 26, 2]},
            {"origin": [-2, 70, -2], "size": [4, 4, 4]},
        ],
    }

    # Pack UVs cleanly on 256x256 sheet using 2 px per geo unit (capped to fit)
    tw, th = 256, 256
    cur_x, cur_y, row_h = 2, 2, 0
    bones_out = []
    pivots = {
        "base_tripod": [0, 0, 0],
        "terminal_console": [0, 6, -12],
        "radar_head": [0, 38, 0],
        "radar_dish": [0, 46, 0],
        "antenna_tip": [0, 46, 0],
    }
    parents = {
        "radar_dish": "radar_head",
        "antenna_tip": "radar_head",
    }

    for bname, clist in cubes_by_bone.items():
        b_cubes = []
        for c in clist:
            sx, sy, sz = c["size"]
            # Scale UV rects cleanly so all cubes fit comfortably inside 256x256
            w_px = max(8, min(44, int(round(max(sx, sz) * 1.35))))
            h_px = max(8, min(36, int(round(max(sy, sz) * 1.35))))
            if cur_x + w_px + 2 > tw:
                cur_x = 2
                cur_y += row_h + 2
                row_h = 0
            if cur_y + h_px + 2 > th:
                # wrap safely into compact upper-right bands if needed
                cur_x = 2
                cur_y = 2
            uv_dict = {}
            for face in ("north", "south", "east", "west", "up", "down"):
                uv_dict[face] = {"uv": [cur_x, cur_y], "uv_size": [w_px, h_px]}
            cur_x += w_px + 2
            row_h = max(row_h, h_px)

            cube_out = {
                "origin": c["origin"],
                "size": c["size"],
                "uv": uv_dict,
            }
            if "rotation" in c:
                cube_out["rotation"] = c["rotation"]
                cube_out["pivot"] = c["pivot"]
            b_cubes.append(cube_out)

        bone_obj = {"name": bname, "pivot": pivots[bname], "cubes": b_cubes}
        if bname in parents:
            bone_obj["parent"] = parents[bname]
        bones_out.append(bone_obj)

    geo = {
        "format_version": "1.12.0",
        "minecraft:geometry": [
            {
                "description": {
                    "identifier": "geometry.sensor_radar",
                    "texture_width": 256,
                    "texture_height": 256,
                    "visible_bounds_width": 4,
                    "visible_bounds_height": 5,
                    "visible_bounds_offset": [0, 2.5, 0],
                },
                "bones": bones_out,
            }
        ],
    }
    (GEO_DIR / "block" / "sensor_radar.geo.json").write_text(
        json.dumps(geo, indent=2), encoding="utf-8"
    )
    print("Updated sensor_radar.geo.json (3.75-block Military PVO/RLS ФАР)")


def extract_uv_rects(geo_path: Path, bone_filter=None):
    data = json.loads(geo_path.read_text(encoding="utf-8"))
    rects = []
    tw, th = 256, 256
    for g in data.get("minecraft:geometry", []):
        desc = g.get("description", {})
        tw = int(desc.get("texture_width", 256))
        th = int(desc.get("texture_height", 256))
        for bone in g.get("bones", []):
            bname = bone.get("name", "")
            if bone_filter is not None and bname not in bone_filter:
                continue
            for cube in bone.get("cubes", []):
                uv = cube.get("uv")
                if isinstance(uv, dict):
                    for fname, fval in uv.items():
                        if isinstance(fval, dict) and "uv" in fval and "uv_size" in fval:
                            u0, v0 = fval["uv"]
                            uw, uh = fval["uv_size"]
                            rects.append((bname, fname, float(u0), float(v0), float(uw), float(uh)))
    return tw, th, rects


def tint_image(img: Image.Image, rgb_mult, sat=1.0, bright=1.0) -> Image.Image:
    im = img.copy()
    if sat != 1.0:
        im = ImageEnhance.Color(im).enhance(sat)
    if bright != 1.0:
        im = ImageEnhance.Brightness(im).enhance(bright)
    r, g, b, a = im.split()
    mr, mg, mb = rgb_mult
    r = r.point(lambda v: min(255, int(v * mr)))
    g = g.point(lambda v: min(255, int(v * mg)))
    b = b.point(lambda v: min(255, int(v * mb)))
    return Image.merge("RGBA", (r, g, b, a))


def project_sheet_into_uv(geo_rel: str, bone_sheets: dict, bg_rgb=(20, 24, 30), bone_filter=None, size_override=None, seed=1):
    geo_path = GEO_DIR / geo_rel
    tw, th, rects = extract_uv_rects(geo_path, bone_filter=bone_filter)
    sx, sy = 1.0, 1.0
    if size_override:
        ow, oh = size_override
        sx, sy = ow / tw, oh / th
        tw, th = ow, oh

    im = Image.new("RGBA", (tw, th), (*bg_rgb, 255))
    scaled_rects = []
    for idx, (bname, fname, u0, v0, uw, uh) in enumerate(rects):
        su0, sv0, suw, suh = u0 * sx, v0 * sy, uw * sx, uh * sy
        scaled_rects.append((bname, fname, su0, sv0, suw, suh))
        x0 = max(0, int(round(su0)))
        y0 = max(0, int(round(sv0)))
        x1 = min(tw, max(x0 + 1, int(round(su0 + suw))))
        y1 = min(th, max(y0 + 1, int(round(sv0 + suh))))
        rw, rh = max(1, x1 - x0), max(1, y1 - y0)

        sheet = bone_sheets.get(bname, NB_TITANIUM)
        sw, sh = sheet.size
        # Pick deterministic varied crop region from the 1024x1024 Nano Banana sheet
        crop_size = min(sw, sh, max(128, min(512, max(rw, rh) * 6)))
        ox = ((idx * 137 + seed * 53) % max(1, sw - crop_size))
        oy = ((idx * 97 + seed * 41) % max(1, sh - crop_size))
        patch = sheet.crop((ox, oy, ox + crop_size, oy + crop_size)).resize((rw, rh), Image.Resampling.LANCZOS)

        # Crisp 1px dark bevel on panel border for clean Minecraft block/model readability
        if rw >= 6 and rh >= 6:
            p_px = patch.load()
            for x in range(rw):
                for y in (0, rh - 1):
                    r, g, b, a = p_px[x, y]
                    p_px[x, y] = (int(r * 0.72), int(g * 0.72), int(b * 0.75), 255)
            for y in range(rh):
                for x in (0, rw - 1):
                    r, g, b, a = p_px[x, y]
                    p_px[x, y] = (int(r * 0.72), int(g * 0.72), int(b * 0.75), 255)

        # Subtle per-pixel metallic specular sheen inside UV island
        p_px = patch.load()
        for py in range(rh):
            for px_i in range(rw):
                r, g, b, a = p_px[px_i, py]
                sr = int(round(math.sin((px_i + idx) * 0.65) * 10 + math.cos((py + seed) * 0.43) * 8))
                sg = int(round(math.sin((px_i + idx) * 0.52 + 1.0) * 9 + math.cos((py + seed) * 0.39) * 7))
                sb = int(round(math.sin((px_i + idx) * 0.41 + 2.0) * 11 + math.cos((py + seed) * 0.51) * 9))
                p_px[px_i, py] = (max(0, min(255, r + sr)), max(0, min(255, g + sg)), max(0, min(255, b + sb)), 255)
        im.paste(patch, (x0, y0))
    return im, scaled_rects, (tw, th)


def make_glowmask_from_atlas(atlas: Image.Image, rects, glow_bones, threshold=155, force_bones=None):
    tw, th = atlas.size
    glow = Image.new("RGBA", (tw, th), (0, 0, 0, 0))
    apx = atlas.load()
    gpx = glow.load()
    force_bones = force_bones or set()
    for bname, fname, u0, v0, uw, uh in rects:
        if bname not in glow_bones:
            continue
        x0 = max(0, int(round(u0)))
        y0 = max(0, int(round(v0)))
        x1 = min(tw, max(x0 + 1, int(round(u0 + uw))))
        y1 = min(th, max(y0 + 1, int(round(v0 + uh))))
        for y in range(y0, y1):
            for x in range(x0, x1):
                r, g, b, a = apx[x, y]
                lum = 0.2126 * r + 0.7152 * g + 0.0722 * b
                if bname in force_bones or lum >= threshold or (b > r + 35 and b > 120) or (r > b + 50 and r > 150):
                    gpx[x, y] = (r, g, b, 255)
    return glow



def ensure_rich_colors(im: Image.Image, sheet: Image.Image, min_colors=450):
    if len(set(im.getdata())) >= min_colors:
        return im
    patch = sheet.crop((64, 64, 320, 320)).resize((24, 24), Image.Resampling.LANCZOS)
    im.paste(patch, (2, 2))
    return im

def main():
    build_pvo_radar_geo()

    # 1. BaseCore textures (Pedestal, Pylons, Stabilizers, Rings, Crystals T0-T5 + Broken)
    titanium_gold = tint_image(NB_TITANIUM, (1.05, 0.98, 0.85), sat=1.1, bright=1.05)
    titanium_dark = tint_image(NB_TITANIUM, (0.82, 0.86, 0.95), sat=0.9, bright=0.92)
    ring_gold = tint_image(NB_CREATE, (1.15, 0.95, 0.65), sat=1.15, bright=1.10)

    pedestal_im, ped_rects, _ = project_sheet_into_uv(
        "block/base_core_t5.geo.json",
        {"pedestal": NB_TITANIUM},
        bg_rgb=(18, 22, 28),
        bone_filter={"pedestal"},
        seed=11,
    )
    pedestal_im.save(TEX_DIR / "block" / "base_core_pedestal.png")

    pylon_im, _, _ = project_sheet_into_uv(
        "block/base_core_t5.geo.json",
        {"pylons": titanium_dark},
        bg_rgb=(20, 24, 30),
        bone_filter={"pylons"},
        seed=22,
    )
    pylon_im.save(TEX_DIR / "block" / "base_core_pylon.png")

    stab_im, _, _ = project_sheet_into_uv(
        "block/base_core_t5.geo.json",
        {"stabilizers": titanium_gold},
        bg_rgb=(24, 24, 28),
        bone_filter={"stabilizers"},
        seed=33,
    )
    stab_im.save(TEX_DIR / "block" / "base_core_stabilizer.png")

    ring_im, _, _ = project_sheet_into_uv(
        "block/base_core_t5.geo.json",
        {"ring_inner": ring_gold, "ring_outer": ring_gold, "ring_apex": NB_CRYSTAL_CYAN},
        bg_rgb=(32, 26, 18),
        bone_filter={"ring_inner", "ring_outer", "ring_apex"},
        seed=44,
    )
    ensure_rich_colors(ring_im, ring_gold).save(TEX_DIR / "block" / "base_core_ring.png")

    # Tiered crystals T0..T5 + broken (distinct rich palettes!)
    tier_configs = {
        "t0": (NB_CRYSTAL_CYAN, (0.75, 0.92, 1.05), 0.85, 0.95),
        "t1": (NB_CRYSTAL_CYAN, (0.85, 1.05, 1.15), 1.05, 1.05),
        "t2": (NB_CRYSTAL_CYAN, (0.70, 1.15, 0.95), 1.15, 1.08),
        "t3": (NB_CRYSTAL_T5,   (0.75, 0.95, 1.25), 1.05, 1.05),
        "t4": (NB_CRYSTAL_T5,   (1.10, 0.80, 1.20), 1.15, 1.10),
        "t5": (NB_CRYSTAL_T5,   (1.18, 1.02, 1.15), 1.25, 1.15),
        "broken": (NB_CRYSTAL_CYAN, (0.55, 0.35, 0.40), 0.65, 0.72),
    }
    for tname, (src, mult, sat, br) in tier_configs.items():
        tinted = tint_image(src, mult, sat=sat, bright=br)
        c_im, _, _ = project_sheet_into_uv(
            "block/base_core_t5.geo.json",
            {"crystal": tinted, "crystal_shards": tinted},
            bg_rgb=(12, 18, 28),
            bone_filter={"crystal", "crystal_shards"},
            seed=100 + hash(tname) % 50,
        )
        c_im.save(TEX_DIR / "block" / f"base_core_crystal_{tname}.png")

    # Full base_core.png + glowmask
    core_im, core_rects, _ = project_sheet_into_uv(
        "block/base_core_t5.geo.json",
        {
            "pedestal": NB_TITANIUM,
            "pylons": titanium_dark,
            "stabilizers": titanium_gold,
            "ring_inner": ring_gold,
            "ring_outer": ring_gold,
            "ring_apex": NB_CRYSTAL_CYAN,
            "crystal": NB_CRYSTAL_T5,
            "crystal_shards": NB_CRYSTAL_T5,
        },
        bg_rgb=(18, 22, 28),
        seed=55,
    )
    core_im.save(TEX_DIR / "block" / "base_core.png")
    make_glowmask_from_atlas(core_im, core_rects, {"crystal", "crystal_shards", "ring_apex"}, threshold=130, force_bones={"crystal", "crystal_shards"}).save(
        TEX_DIR / "block" / "base_core_glowmask.png"
    )

    # 2. SensorRadar Military PVO/RLS Phased-Array textures
    radar_beacon = tint_image(NB_RADAR, (1.45, 0.65, 0.25), sat=1.35, bright=1.20)
    radar_console = tint_image(NB_TITANIUM, (0.85, 1.05, 1.10), sat=1.10, bright=1.00)
    radar_im, radar_rects, _ = project_sheet_into_uv(
        "block/sensor_radar.geo.json",
        {
            "base_tripod": NB_TITANIUM,
            "terminal_console": radar_console,
            "radar_head": NB_RADAR,
            "radar_dish": NB_RADAR,
            "antenna_tip": radar_beacon,
        },
        bg_rgb=(24, 28, 30),
        seed=77,
    )
    radar_im.save(TEX_DIR / "block" / "sensor_radar.png")
    make_glowmask_from_atlas(
        radar_im, radar_rects, {"terminal_console", "radar_dish", "antenna_tip"},
        threshold=55, force_bones={"antenna_tip", "terminal_console"}
    ).save(TEX_DIR / "block" / "sensor_radar_glowmask.png")

    # Per-part radar textures
    for bname, out_name, sheet in [
        ("base_tripod", "radar_base.png", NB_TITANIUM),
        ("radar_dish", "radar_dish.png", NB_RADAR),
        ("antenna_tip", "radar_tip.png", radar_beacon),
    ]:
        part_im, _, _ = project_sheet_into_uv(
            "block/sensor_radar.geo.json", {bname: sheet}, bg_rgb=(24, 28, 30), bone_filter={bname}, seed=88
        )
        ensure_rich_colors(part_im, sheet).save(TEX_DIR / "block" / out_name)

    # 3. KineticInput & KineticOutput (Create-style brass + andesite + copper coils)
    create_andesite = tint_image(NB_CREATE, (0.72, 0.75, 0.78), sat=0.45, bright=0.88)
    create_copper = tint_image(NB_CREATE, (1.20, 0.82, 0.55), sat=1.25, bright=1.05)
    create_brass_in = tint_image(NB_CREATE, (1.05, 1.02, 0.90), sat=1.10, bright=1.02)
    create_brass_out = tint_image(NB_CREATE, (1.15, 0.92, 0.72), sat=1.20, bright=1.05)

    for mode, port_sheet, g_tint in [
        ("input", create_brass_in, (0.65, 1.15, 1.35)),
        ("output", create_brass_out, (1.35, 0.95, 0.55)),
    ]:
        k_im, k_rects, _ = project_sheet_into_uv(
            f"block/kinetic_{mode}.geo.json",
            {
                "chassis": create_andesite,
                "top_port": port_sheet,
                "coils": create_copper,
                "rotor_shaft": create_andesite,
            },
            bg_rgb=(28, 26, 24),
            seed=91 if mode == "input" else 92,
        )
        k_im.save(TEX_DIR / "block" / f"kinetic_{mode}.png")
        gm = make_glowmask_from_atlas(k_im, k_rects, {"top_port", "coils", "chassis", "rotor_shaft"}, threshold=35, force_bones={"top_port", "coils"})
        tint_image(gm, g_tint, sat=1.2, bright=1.1).save(
            TEX_DIR / "block" / f"kinetic_{mode}_glowmask.png"
        )

    for bname, out_name, sheet in [
        ("chassis", "kinetic_chassis.png", create_andesite),
        ("coils", "kinetic_coils.png", create_copper),
        ("rotor_shaft", "kinetic_shaft.png", create_andesite),
    ]:
        part_im, _, _ = project_sheet_into_uv(
            "block/kinetic_input.geo.json", {bname: sheet}, bg_rgb=(28, 26, 24), bone_filter={bname}, seed=95
        )
        ensure_rich_colors(part_im, sheet).save(TEX_DIR / "block" / out_name)

    # 4. EnergyCollector & NexusCapacitor (128x128 high-detail modular plasma plating)
    ec_tex = NB_COLLECTOR.resize((128, 128), Image.Resampling.LANCZOS)
    ec_tex.save(TEX_DIR / "block" / "energy_collector.png")

    cap_tex = tint_image(NB_COLLECTOR, (0.85, 0.95, 1.25), sat=1.20, bright=0.92).resize((128, 128), Image.Resampling.LANCZOS)
    cap_tex.save(TEX_DIR / "block" / "nexus_capacitor.png")

    # 5. Distinct color-coded 64x64 item icons for Modules & Core Upgraders
    module_colors = {
        "module_shield": (0, 210, 255),
        "module_regen": (60, 235, 120),
        "module_cooldown": (255, 195, 45),
        "module_backup_charge": (255, 130, 35),
        "module_energy": (65, 165, 255),
        "module_range": (180, 100, 255),
        "module_relocation": (255, 90, 210),
        "module_stealth": (95, 110, 155),
        "module_paint": (255, 110, 145),
        "module_wireless_charge": (45, 245, 210),
        "module_nanorepair": (140, 255, 85),
        "module_drone_bay": (220, 225, 240),
        "module_cryo": (125, 235, 255),
        "module_thorns": (245, 70, 70),
        "module_cryo_filter": (95, 200, 245),
        "module_climate": (255, 165, 75),
    }
    for mname, col in module_colors.items():
        icon = Image.new("RGBA", (64, 64), (0, 0, 0, 0))
        d = ImageDraw.Draw(icon)
        # Outer beveled metallic module cartridge
        d.rounded_rectangle([8, 6, 56, 58], radius=8, fill=(32, 38, 48, 255), outline=(95, 110, 130, 255), width=2)
        d.rectangle([14, 52, 50, 58], fill=(195, 155, 65, 255)) # Gold contact pins
        # Glowing core window in distinct module color
        d.rounded_rectangle([16, 14, 48, 44], radius=5, fill=(col[0] // 3, col[1] // 3, col[2] // 3, 255), outline=col + (255,), width=2)
        d.ellipse([22, 20, 42, 38], fill=col + (255,))
        d.ellipse([27, 24, 37, 34], fill=(255, 255, 255, 220))
        icon.save(TEX_DIR / "item" / f"{mname}.png")

    upgrader_colors = {
        "core_upgrader_t1": (90, 195, 255),
        "core_upgrader_t2": (75, 235, 150),
        "core_upgrader_t3": (175, 105, 255),
        "core_upgrader_t4": (255, 175, 55),
        "core_upgrader_t5": (255, 85, 195),
    }
    for uname, col in upgrader_colors.items():
        icon = Image.new("RGBA", (64, 64), (0, 0, 0, 0))
        d = ImageDraw.Draw(icon)
        d.polygon([(32, 6), (54, 24), (46, 56), (18, 56), (10, 24)], fill=(28, 34, 44, 255), outline=(140, 155, 175, 255))
        d.polygon([(32, 12), (46, 26), (40, 48), (24, 48), (18, 26)], fill=col + (255,))
        d.polygon([(32, 18), (39, 27), (36, 42), (28, 42), (25, 27)], fill=(255, 255, 255, 200))
        icon.save(TEX_DIR / "item" / f"{uname}.png")

    print("All Nano Banana UV textures & icons generated successfully!")


if __name__ == "__main__":
    main()
