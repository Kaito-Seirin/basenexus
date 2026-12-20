import json
import math
from pathlib import Path
from PIL import Image, ImageDraw

ROOT = Path(__file__).resolve().parent.parent
ASSETS = ROOT / "src" / "main" / "resources" / "assets" / "basenexus"
GEO_DIR = ASSETS / "geo"
TEX_DIR = ASSETS / "textures"
PREVIEW_DIR = ROOT.parent / "previews_fix21_clean"
PREVIEW_DIR.mkdir(parents=True, exist_ok=True)


def clamp(v, lo=0, hi=255):
    return int(max(lo, min(hi, round(v))))


def extract_uv_rects(geo_path: Path, bone_filter=None):
    data = json.loads(geo_path.read_text(encoding="utf-8"))
    geos = data.get("minecraft:geometry", [])
    rects = []
    tw, th = 256, 256
    for g in geos:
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


def paint_industrial_panel(px, w, h, x0, y0, pw, ph, base_rgb, accent_rgb, style="titanium", seed=0):
    x1 = min(w, max(x0 + 1, int(round(x0 + pw))))
    y1 = min(h, max(y0 + 1, int(round(y0 + ph))))
    x0 = max(0, int(round(x0)))
    y0 = max(0, int(round(y0)))
    rw = max(1, x1 - x0)
    rh = max(1, y1 - y0)

    br, bg, bb = base_rgb
    ar, ag, ab = accent_rgb

    for y in range(y0, y1):
        ny = (y - y0) / max(1, rh - 1)
        brush = math.sin((y + seed * 3) * 0.85) * 4.5 + math.cos((y * 0.31) + seed) * 3.0
        for x in range(x0, x1):
            nx = (x - x0) / max(1, rw - 1)
            diag = (nx * 0.65 + ny * 0.35 - 0.5) * 36.0
            wear = math.sin(nx * 9.0 + seed) * math.cos(ny * 7.0 - seed) * 8.0
            tint_r = math.sin(nx * 4.5 + seed * 0.5) * 18.0
            tint_g = math.cos(ny * 5.2 + seed * 0.9) * 18.0
            tint_b = math.sin((nx + ny) * 3.8 - seed) * 22.0

            r = br + diag + brush + wear + tint_r
            g = bg + diag + brush + wear + tint_g
            b = bb + diag + brush + wear + tint_b

            dx_edge = min(x - x0, x1 - 1 - x)
            dy_edge = min(y - y0, y1 - 1 - y)
            edge = min(dx_edge, dy_edge)
            if edge == 0:
                r -= 30; g -= 30; b -= 30
            elif edge == 1:
                if (x - x0 <= 1) or (y - y0 <= 1):
                    r += 24; g += 24; b += 26
                else:
                    r -= 16; g -= 16; b -= 16

            if rw >= 16 and (x - x0 == rw // 2):
                r -= 24; g -= 24; b -= 24
            if rh >= 16 and (y - y0 == rh // 2):
                r -= 24; g -= 24; b -= 24

            if style == "hazard" and (y - y0 < 5 or y1 - 1 - y < 5):
                stripe = ((x + y) // 5) % 2
                if stripe == 0:
                    r, g, b = ar, ag, ab
                else:
                    r, g, b = 30, 32, 36
            elif style == "brass_trim" and (edge in (2, 3)):
                r = r * 0.25 + ar * 0.75
                g = g * 0.25 + ag * 0.75
                b = b * 0.25 + ab * 0.75
            elif style == "neon_slot" and abs(nx - 0.5) < 0.18 and 0.14 < ny < 0.86:
                glow = 1.0 - abs(nx - 0.5) / 0.18
                r = r * (1 - glow) + ar * glow
                g = g * (1 - glow) + ag * glow
                b = b * (1 - glow) + ab * glow
            elif style == "conduit_h" and abs(ny - 0.5) < 0.20 and 0.10 < nx < 0.90:
                glow = 1.0 - abs(ny - 0.5) / 0.20
                r = r * (1 - glow) + ar * glow
                g = g * (1 - glow) + ag * glow
                b = b * (1 - glow) + ab * glow
            elif style == "coil" and ((y - y0) % 4 < 2):
                r = r * 0.30 + ar * 0.70
                g = g * 0.30 + ag * 0.70
                b = b * 0.30 + ab * 0.70

            if rw >= 12 and rh >= 12:
                for rx in (x0 + 3, x1 - 4):
                    for ry in (y0 + 3, y1 - 4):
                        if (x - rx) ** 2 + (y - ry) ** 2 <= 1.5:
                            r += 36; g += 36; b += 38

            px[x, y] = (clamp(r), clamp(g), clamp(b), 255)


def make_uv_atlas(geo_rel: str, bone_styles: dict, bg_rgb=(24, 28, 34), accent_rgb=(40, 215, 245), bone_filter=None, size_override=None, seed=1):
    geo_path = GEO_DIR / geo_rel
    tw, th, rects = extract_uv_rects(geo_path, bone_filter=bone_filter)
    sx, sy = 1.0, 1.0
    if size_override:
        ow, oh = size_override
        sx, sy = ow / tw, oh / th
        tw, th = ow, oh

    # SOLID flat background outside UV islands (0% noise!)
    im = Image.new("RGBA", (tw, th), (*bg_rgb, 255))
    px = im.load()

    scaled_rects = []
    for idx, (bname, fname, u0, v0, uw, uh) in enumerate(rects):
        su0, sv0, suw, suh = u0 * sx, v0 * sy, uw * sx, uh * sy
        scaled_rects.append((bname, fname, su0, sv0, suw, suh))
        b_rgb, a_rgb, style = bone_styles.get(bname, ((52, 58, 66), accent_rgb, "titanium"))
        paint_industrial_panel(px, tw, th, su0, sv0, suw, suh, b_rgb, a_rgb, style=style, seed=seed + idx * 7)
    return im, scaled_rects, (tw, th)


def make_glowmask(tw, th, rects, glow_bones, glow_rgb=(45, 235, 255), full_bones=None, seed=1):
    full_bones = full_bones or set()
    im = Image.new("RGBA", (tw, th), (0, 0, 0, 0))
    px = im.load()
    gr, gg, gb = glow_rgb
    for idx, (bname, fname, u0, v0, uw, uh) in enumerate(rects):
        if bname not in glow_bones:
            continue
        x0 = max(0, int(round(u0)))
        y0 = max(0, int(round(v0)))
        x1 = min(tw, max(x0 + 1, int(round(u0 + uw))))
        y1 = min(th, max(y0 + 1, int(round(v0 + uh))))
        rw = max(1, x1 - x0)
        rh = max(1, y1 - y0)
        for y in range(y0, y1):
            ny = (y - y0) / max(1, rh - 1)
            for x in range(x0, x1):
                nx = (x - x0) / max(1, rw - 1)
                if bname in full_bones:
                    core = 0.55 + 0.45 * (1.0 - max(abs(nx - 0.5), abs(ny - 0.5)))
                    alpha = clamp(255 * core)
                    px[x, y] = (clamp(gr * (0.65 + 0.35 * core)), clamp(gg * (0.65 + 0.35 * core)), clamp(gb), alpha)
                else:
                    # Sharp glowing neon grid/stripes strictly inside UV island
                    stripe_h = abs(ny - 0.5) < 0.22
                    stripe_v = abs(nx - 0.5) < 0.22
                    if stripe_h or stripe_v:
                        dist = min(abs(ny - 0.5) if stripe_h else 1.0, abs(nx - 0.5) if stripe_v else 1.0) / 0.22
                        core = 1.0 - dist * 0.65
                        pulse = 0.75 + 0.25 * math.sin((nx + ny) * 6.28 + seed + idx)
                        px[x, y] = (clamp(gr * core), clamp(gg * core), clamp(gb), clamp(255 * core * pulse))
    return im


def make_crystal_tex(w, h, c1, c2, crack_rgb=(255, 255, 255), seed=1):
    im = Image.new("RGBA", (w, h), (*c1, 255))
    px = im.load()
    for y in range(h):
        ny = y / h
        for x in range(w):
            nx = x / w
            facet = 0.5 + 0.5 * math.sin(nx * 14.0 + ny * 9.0 + seed) * math.cos(nx * 7.0 - ny * 11.0)
            vein = abs(math.sin((nx * 6.0 - ny * 4.5 + math.sin(ny * 10.0) * 0.25) * math.pi))
            r = c1[0] * (1 - facet) + c2[0] * facet
            g = c1[1] * (1 - facet) + c2[1] * facet
            b = c1[2] * (1 - facet) + c2[2] * facet
            if vein < 0.09:
                t = (0.09 - vein) / 0.09
                r = r * (1 - t) + crack_rgb[0] * t
                g = g * (1 - t) + crack_rgb[1] * t
                b = b * (1 - t) + crack_rgb[2] * t
            px[x, y] = (clamp(r), clamp(g), clamp(b), 255)
    return im


def make_shield_glass(w=256, h=256):
    im = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    px = im.load()
    for y in range(h):
        ny = y / h
        scan = 0.5 + 0.5 * math.sin(ny * math.pi * 16.0)
        for x in range(w):
            nx = x / w
            u = nx * 8.0
            v = ny * 8.0
            d1 = abs((u % 1.0) - 0.5)
            d2 = abs(((u * 0.5 + v * 0.866) % 1.0) - 0.5)
            d3 = abs(((u * 0.5 - v * 0.866) % 1.0) - 0.5)
            line = max(0.0, 1.0 - min(d1, d2, d3) * 8.5)
            alpha = clamp(38 + line * 145 + scan * 28)
            r = clamp(18 + line * 65 + scan * 12)
            g = clamp(150 + line * 95 + scan * 18)
            b = clamp(210 + line * 45)
            px[x, y] = (r, g, b, alpha)
    return im


def make_block_face_tex(w, h, mode="collector"):
    im = Image.new("RGBA", (w, h), (35, 38, 44, 255))
    px = im.load()
    if mode == "collector":
        paint_industrial_panel(px, w, h, 0, 0, w, h, (42, 48, 56), (210, 145, 55), style="brass_trim", seed=31)
        for y in range(28, h - 28):
            for x in range(28, w - 28):
                gx = (x - 28) % 25
                gy = (y - 28) % 25
                if gx < 2 or gy < 2:
                    px[x, y] = (24, 28, 34, 255)
                else:
                    shimmer = math.sin(x * 0.12 + y * 0.08) * 14
                    px[x, y] = (clamp(20 + shimmer), clamp(92 + shimmer), clamp(148 + shimmer), 255)
        paint_industrial_panel(px, w, h, 96, 96, 64, 64, (45, 225, 245), (220, 255, 255), style="neon_slot", seed=32)
    elif mode == "capacitor":
        paint_industrial_panel(px, w, h, 0, 0, w, h, (46, 44, 42), (215, 130, 48), style="brass_trim", seed=41)
        for i in range(4):
            cx = 32 + i * 50
            paint_industrial_panel(px, w, h, cx, 36, 38, 184, (54, 60, 68), (50, 235, 210), style="neon_slot", seed=42 + i)
    elif mode == "kinetic_in_icon":
        paint_industrial_panel(px, w, h, 0, 0, w, h, (48, 50, 54), (212, 152, 62), style="brass_trim", seed=51)
        paint_industrial_panel(px, w, h, 24, 24, 80, 80, (175, 118, 48), (245, 195, 95), style="coil", seed=52)
        paint_industrial_panel(px, w, h, 44, 44, 40, 40, (36, 195, 235), (180, 250, 255), style="neon_slot", seed=53)
    elif mode == "kinetic_out_icon":
        paint_industrial_panel(px, w, h, 0, 0, w, h, (40, 46, 54), (65, 210, 240), style="brass_trim", seed=61)
        paint_industrial_panel(px, w, h, 20, 20, 88, 88, (55, 62, 72), (225, 145, 55), style="coil", seed=62)
        paint_industrial_panel(px, w, h, 42, 42, 44, 44, (240, 175, 55), (255, 240, 175), style="conduit_h", seed=63)
    elif mode == "cable_wire":
        paint_industrial_panel(px, w, h, 0, 0, w, h, (44, 48, 54), (205, 128, 52), style="coil", seed=71)
        paint_industrial_panel(px, w, h, 0, 48, w, 32, (36, 42, 50), (50, 230, 255), style="conduit_h", seed=72)
    return im


def draw_uv_wireframe(tex_img: Image.Image, rects, tw, th):
    ov = tex_img.convert("RGBA").resize((256, 256), Image.NEAREST)
    sx = 256.0 / tw
    sy = 256.0 / th
    draw = ImageDraw.Draw(ov)
    for bname, fname, u0, v0, uw, uh in rects:
        x0, y0 = u0 * sx, v0 * sy
        x1, y1 = (u0 + uw) * sx - 1, (v0 + uh) * sy - 1
        draw.rectangle([x0, y0, x1, y1], outline=(255, 245, 50, 235), width=1)
    return ov


def build_contact_sheet(items, out_path: Path, cols=4, cell=210):
    rows = math.ceil(len(items) / cols)
    sheet = Image.new("RGBA", (cols * cell, rows * (cell + 22)), (16, 18, 22, 255))
    draw = ImageDraw.Draw(sheet)
    for idx, (label, img) in enumerate(items):
        r, c = divmod(idx, cols)
        x0 = c * cell
        y0 = r * (cell + 22)
        thumb = img.convert("RGBA").resize((cell - 8, cell - 8), Image.NEAREST)
        sheet.paste(thumb, (x0 + 4, y0 + 4), thumb)
        draw.rectangle([x0 + 4, y0 + 4, x0 + cell - 5, y0 + cell - 5], outline=(75, 85, 100, 255))
        draw.text((x0 + 6, y0 + cell - 2), label[:28], fill=(230, 240, 250, 255))
    sheet.save(out_path)


def main():
    uv_sheet_items = []

    # 1. Sensor Radar + Dish + Tip + Glowmask
    sr_styles = {
        "base_tripod": ((48, 54, 62), (190, 145, 65), "brass_trim"),
        "terminal_console": ((34, 48, 60), (45, 235, 255), "neon_slot"),
        "radar_head": ((58, 64, 72), (205, 145, 60), "titanium"),
        "radar_dish": ((172, 184, 198), (50, 220, 245), "conduit_h"),
        "antenna_tip": ((58, 72, 86), (60, 245, 255), "neon_slot"),
    }
    sr_im, sr_rects, (tw, th) = make_uv_atlas("block/sensor_radar.geo.json", sr_styles, bg_rgb=(22, 26, 32), seed=101)
    sr_im.save(TEX_DIR / "block/sensor_radar.png")
    sr_glow = make_glowmask(tw, th, sr_rects, {"terminal_console", "antenna_tip", "radar_dish"}, glow_rgb=(45, 235, 255), full_bones={"terminal_console", "antenna_tip", "radar_dish"}, seed=102)
    sr_glow.save(TEX_DIR / "block/sensor_radar_glowmask.png")
    uv_sheet_items += [("sensor_radar", draw_uv_wireframe(sr_im, sr_rects, tw, th)), ("sensor_radar_glow", draw_uv_wireframe(sr_glow, sr_rects, tw, th))]

    dish_im, dish_rects, _ = make_uv_atlas("block/sensor_radar.geo.json", {"radar_dish": ((186, 196, 210), (45, 220, 245), "conduit_h")}, bg_rgb=(28, 32, 38), bone_filter={"radar_dish"}, seed=103)
    dish_im.save(TEX_DIR / "block/radar_dish.png")
    uv_sheet_items.append(("radar_dish", draw_uv_wireframe(dish_im, dish_rects, tw, th)))

    # radar_tip.png: scale to 256x256 or rich 128x128 UV-mapped
    tip_im, tip_rects, (ttw, tth) = make_uv_atlas("block/sensor_radar.geo.json", {"antenna_tip": ((54, 76, 98), (75, 245, 255), "neon_slot")}, bg_rgb=(24, 28, 34), bone_filter={"antenna_tip"}, size_override=(256, 256), seed=104)
    tip_im.save(TEX_DIR / "block/radar_tip.png")
    uv_sheet_items.append(("radar_tip", draw_uv_wireframe(tip_im, tip_rects, ttw, tth)))

    # 2. Holo Tactical Table + Glowmask
    ht_styles = {
        "table_base": ((40, 44, 52), (195, 140, 55), "brass_trim"),
        "table_top": ((24, 62, 84), (50, 240, 255), "conduit_h"),
    }
    ht_im, ht_rects, (tw, th) = make_uv_atlas("block/holo_tactical_table.geo.json", ht_styles, bg_rgb=(20, 24, 30), seed=111)
    ht_im.save(TEX_DIR / "block/holo_tactical_table.png")
    ht_glow = make_glowmask(tw, th, ht_rects, {"table_top"}, glow_rgb=(40, 245, 255), seed=112)
    ht_glow.save(TEX_DIR / "block/holo_tactical_table_glowmask.png")
    uv_sheet_items += [("holo_table", draw_uv_wireframe(ht_im, ht_rects, tw, th)), ("holo_table_glow", draw_uv_wireframe(ht_glow, ht_rects, tw, th))]

    # 3. Status Indicator + Glowmask (>= 4% glow strictly inside pillar + beacon_crystal UV islands!)
    si_styles = {
        "pillar": ((50, 54, 60), (210, 148, 52), "hazard"),
        "beacon_crystal": ((40, 185, 215), (155, 255, 245), "neon_slot"),
    }
    si_im, si_rects, (tw, th) = make_uv_atlas("block/status_indicator.geo.json", si_styles, bg_rgb=(22, 24, 28), seed=121)
    si_im.save(TEX_DIR / "block/status_indicator.png")
    si_glow = make_glowmask(tw, th, si_rects, {"beacon_crystal", "pillar"}, glow_rgb=(70, 245, 200), full_bones={"beacon_crystal", "pillar"}, seed=122)
    si_glow.save(TEX_DIR / "block/status_indicator_glowmask.png")
    uv_sheet_items += [("status_indicator", draw_uv_wireframe(si_im, si_rects, tw, th)), ("status_indicator_glow", draw_uv_wireframe(si_glow, si_rects, tw, th))]

    # 4. Shield Gate (plinth, post, arch, glowmask, shield_glass)
    sg_plinth, sg_pl_rects, (tw, th) = make_uv_atlas(
        "block/shield_gate_2x3.geo.json",
        {"gate_plinth": ((42, 46, 54), (225, 160, 42), "hazard")},
        bg_rgb=(22, 25, 30), bone_filter={"gate_plinth"}, seed=131
    )
    sg_plinth.save(TEX_DIR / "block/shield_gate_plinth.png")

    sg_post, sg_po_rects, _ = make_uv_atlas(
        "block/shield_gate_2x3.geo.json",
        {"gate_posts": ((54, 60, 68), (50, 225, 245), "neon_slot")},
        bg_rgb=(24, 28, 34), bone_filter={"gate_posts"}, seed=132
    )
    sg_post.save(TEX_DIR / "block/shield_gate_post.png")

    sg_arch, sg_ar_rects, _ = make_uv_atlas(
        "block/shield_gate_2x3.geo.json",
        {"gate_arch": ((50, 56, 66), (205, 140, 55), "brass_trim"), "gate_emitters": ((40, 145, 185), (75, 245, 255), "conduit_h")},
        bg_rgb=(26, 30, 36), bone_filter={"gate_arch", "gate_emitters"}, seed=133
    )
    sg_arch.save(TEX_DIR / "block/shield_gate_arch.png")

    _, _, sg_all_rects = extract_uv_rects(GEO_DIR / "block/shield_gate_2x3.geo.json")
    sg_glow = make_glowmask(tw, th, sg_all_rects, {"gate_emitters", "gate_posts"}, glow_rgb=(50, 235, 255), full_bones={"gate_emitters"}, seed=134)
    sg_glow.save(TEX_DIR / "block/shield_gate_glowmask.png")

    sg_glass = make_shield_glass(256, 256)
    sg_glass.save(TEX_DIR / "block/shield_glass.png")

    uv_sheet_items += [
        ("sg_plinth", draw_uv_wireframe(sg_plinth, sg_pl_rects, tw, th)),
        ("sg_post", draw_uv_wireframe(sg_post, sg_po_rects, tw, th)),
        ("sg_arch", draw_uv_wireframe(sg_arch, sg_ar_rects, tw, th)),
        ("sg_glow", draw_uv_wireframe(sg_glow, sg_all_rects, tw, th)),
    ]

    # 5. Base Core (pedestal, pylon, crystals)
    bc_ped, bc_ped_rects, (tw, th) = make_uv_atlas(
        "block/base_core_t5.geo.json",
        {"pedestal": ((44, 48, 56), (195, 138, 56), "brass_trim"), "stabilizers": ((52, 58, 66), (45, 215, 245), "neon_slot")},
        bg_rgb=(22, 26, 32), bone_filter={"pedestal", "stabilizers"}, seed=141
    )
    bc_ped.save(TEX_DIR / "block/base_core_pedestal.png")

    bc_pyl, bc_pyl_rects, _ = make_uv_atlas(
        "block/base_core_t5.geo.json",
        {"pylons": ((58, 64, 72), (212, 142, 58), "coil")},
        bg_rgb=(26, 30, 36), bone_filter={"pylons"}, seed=142
    )
    bc_pyl.save(TEX_DIR / "block/base_core_pylon.png")

    crystal_palettes = {
        "broken": ((32, 30, 34), (68, 42, 38), (210, 75, 45)),
        "t0": ((62, 82, 108), (112, 145, 178), (185, 220, 245)),
        "t1": ((28, 128, 168), (65, 215, 245), (210, 255, 255)),
        "t2": ((24, 138, 118), (65, 228, 185), (200, 255, 235)),
        "t3": ((32, 78, 175), (78, 155, 255), (215, 240, 255)),
        "t4": ((98, 42, 175), (178, 95, 255), (245, 210, 255)),
        "t5": ((165, 112, 28), (55, 228, 255), (255, 248, 195)),
    }
    for tier_k, (c1, c2, crack) in crystal_palettes.items():
        cim = make_crystal_tex(256, 256, c1, c2, crack_rgb=crack, seed=150 + hash(tier_k) % 97)
        cim.save(TEX_DIR / f"block/base_core_crystal_{tier_k}.png")

    uv_sheet_items += [
        ("bc_pedestal", draw_uv_wireframe(bc_ped, bc_ped_rects, tw, th)),
        ("bc_pylon", draw_uv_wireframe(bc_pyl, bc_pyl_rects, tw, th)),
    ]

    # 6. Power Pylon & Ally Linker 3D
    pp_im, pp_rects, (tw, th) = make_uv_atlas(
        "block/power_pylon.geo.json",
        {"tower": ((54, 60, 68), (198, 142, 58), "brass_trim"), "insulators": ((45, 165, 205), (90, 245, 255), "coil")},
        bg_rgb=(22, 26, 32), seed=171
    )
    pp_im.save(TEX_DIR / "block/power_pylon.png")

    al_im, al_rects, (tw, th) = make_uv_atlas(
        "item/ally_linker.geo.json",
        {"linker_body": ((46, 52, 60), (205, 145, 58), "titanium"), "linker_screen": ((22, 135, 165), (95, 255, 240), "neon_slot"), "emitter_tip": ((195, 135, 48), (70, 235, 255), "coil")},
        bg_rgb=(20, 24, 30), seed=181
    )
    al_im.save(TEX_DIR / "item/ally_linker_3d.png")

    uv_sheet_items += [
        ("power_pylon", draw_uv_wireframe(pp_im, pp_rects, tw, th)),
        ("ally_linker_3d", draw_uv_wireframe(al_im, al_rects, tw, th)),
    ]

    # 7. Energy Collector, Nexus Capacitor, Cable Wire, Kinetic Input/Output items
    make_block_face_tex(256, 256, "collector").save(TEX_DIR / "block/energy_collector.png")
    make_block_face_tex(256, 256, "capacitor").save(TEX_DIR / "block/nexus_capacitor.png")
    make_block_face_tex(128, 128, "cable_wire").save(TEX_DIR / "block/cable_wire.png")
    make_block_face_tex(128, 128, "kinetic_in_icon").save(TEX_DIR / "item/kinetic_input.png")
    make_block_face_tex(128, 128, "kinetic_out_icon").save(TEX_DIR / "item/kinetic_output.png")

    mid = len(uv_sheet_items) // 2
    build_contact_sheet(uv_sheet_items[:mid], PREVIEW_DIR / "contact_uv_1.png", cols=4, cell=210)
    build_contact_sheet(uv_sheet_items[mid:], PREVIEW_DIR / "contact_uv_2.png", cols=4, cell=210)
    print(f"Generated clean UV-only atlases and {len(uv_sheet_items)} UV-overlaid contact sheet items.")


if __name__ == "__main__":
    main()
