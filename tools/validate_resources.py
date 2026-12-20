import hashlib
import json
import os
import re
import struct
import sys

try:
    from PIL import Image
except ImportError:
    Image = None

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
RES = os.path.join(ROOT, "src", "main", "resources")
ASSETS = os.path.join(RES, "assets", "basenexus")
DATA = os.path.join(RES, "data", "basenexus")
JAVA_DIR = os.path.join(ROOT, "src", "main", "java")

errors = []

ALLOWED_DUPLICATE_PNG_GROUPS = []

ITEM_3D_TEXTURES = {
    "item/kinetic_input.png",
    "item/ally_linker_3d.png",
    "item/ally_linker_3d_glowmask.png",
    "item/core_repair_kit_3d.png",
    "item/core_repair_kit_3d_glowmask.png",
    "item/nexus_pda_3d.png",
    "item/nexus_pda_3d_glowmask.png",
}

# Texture -> list of (geo_rel_path, bone_filter_or_None)
TEX_TO_GEO = {
    "block/control_terminal.png": [("block/control_terminal.geo.json", None)],
    "block/control_terminal_glowmask.png": [("block/control_terminal.geo.json", None)],
    "block/kinetic_chassis.png": [("block/kinetic_input.geo.json", {"chassis"})],
    "block/kinetic_input.png": [("block/kinetic_input.geo.json", {"top_port"})],
    "block/kinetic_coils.png": [("block/kinetic_input.geo.json", {"coils"})],
    "block/kinetic_shaft.png": [("block/kinetic_input.geo.json", {"rotor_shaft"})],
    "block/shield_gate_plinth.png": [("block/shield_gate_2x3.geo.json", {"gate_plinth"})],
    "block/shield_gate_post.png": [("block/shield_gate_2x3.geo.json", {"gate_posts"})],
    "block/shield_gate_arch.png": [("block/shield_gate_2x3.geo.json", {"gate_arch"})],
    "block/shield_gate_glowmask.png": [("block/shield_gate_2x3.geo.json", {"gate_emitters"})],
    "block/base_core_t0_pedestal.png": [("block/base_core_t0.geo.json", {"root", "pedestal"})],
    "block/base_core_t0_pylon.png": [("block/base_core_t0.geo.json", {"pylons"})],
    "block/base_core_t0_stabilizer.png": [("block/base_core_t0.geo.json", {"stabilizers"})],
    "block/base_core_t0_ring.png": [("block/base_core_t0.geo.json", {"ring_inner", "ring_outer", "ring_apex"})],
    "block/base_core_t0_crystal.png": [("block/base_core_t0.geo.json", {"crystal", "crystal_shards"})],
    "block/base_core_t1_pedestal.png": [("block/base_core_t1.geo.json", {"root", "pedestal"})],
    "block/base_core_t1_pylon.png": [("block/base_core_t1.geo.json", {"pylons"})],
    "block/base_core_t1_stabilizer.png": [("block/base_core_t1.geo.json", {"stabilizers"})],
    "block/base_core_t1_ring.png": [("block/base_core_t1.geo.json", {"ring_inner", "ring_outer", "ring_apex"})],
    "block/base_core_t1_crystal.png": [("block/base_core_t1.geo.json", {"crystal", "crystal_shards"})],
    "block/base_core_t2_pedestal.png": [("block/base_core_t2.geo.json", {"root", "pedestal"})],
    "block/base_core_t2_pylon.png": [("block/base_core_t2.geo.json", {"pylons"})],
    "block/base_core_t2_stabilizer.png": [("block/base_core_t2.geo.json", {"stabilizers"})],
    "block/base_core_t2_ring.png": [("block/base_core_t2.geo.json", {"ring_inner", "ring_outer", "ring_apex"})],
    "block/base_core_t2_crystal.png": [("block/base_core_t2.geo.json", {"crystal", "crystal_shards"})],
    "block/base_core_t3_pedestal.png": [("block/base_core_t3.geo.json", {"root", "pedestal"})],
    "block/base_core_t3_pylon.png": [("block/base_core_t3.geo.json", {"pylons"})],
    "block/base_core_t3_stabilizer.png": [("block/base_core_t3.geo.json", {"stabilizers"})],
    "block/base_core_t3_ring.png": [("block/base_core_t3.geo.json", {"ring_inner", "ring_outer", "ring_apex"})],
    "block/base_core_t3_crystal.png": [("block/base_core_t3.geo.json", {"crystal", "crystal_shards"})],
    "block/base_core_broken_pedestal.png": [("block/base_core_broken.geo.json", {"root", "pedestal"})],
    "block/base_core_broken_pylon.png": [("block/base_core_broken.geo.json", {"pylons"})],
    "block/base_core_broken_stabilizer.png": [("block/base_core_broken.geo.json", {"stabilizers"})],
    "block/base_core_broken_ring.png": [("block/base_core_broken.geo.json", {"ring_inner", "ring_outer", "ring_apex"})],
    "block/base_core_broken_crystal.png": [("block/base_core_broken.geo.json", {"crystal", "crystal_shards"})],
    "item/ally_linker_3d.png": [("item/ally_linker.geo.json", None)],
    "item/core_repair_kit_3d.png": [("item/core_repair_kit.geo.json", None)],
    "item/nexus_pda_3d.png": [("item/nexus_pda.geo.json", None)],
    "item/ally_linker_3d_glowmask.png": [("item/ally_linker.geo.json", {"linker_screen", "emitter_tip"})],
    "item/core_repair_kit_3d_glowmask.png": [("item/core_repair_kit.geo.json", {"wrench_core"})],
    "item/nexus_pda_3d_glowmask.png": [("item/nexus_pda.geo.json", {"pda_screen", "pda_antenna"})],
}

MIN_GLOW_PCT_OVERRIDES = {
    "item/ally_linker_3d_glowmask.png": 0.5,
    "item/core_repair_kit_3d_glowmask.png": 0.5,
}


def load_json(path):
    try:
        with open(path, "r", encoding="utf-8") as f:
            return json.load(f)
    except Exception as e:
        errors.append(f"Invalid JSON {os.path.relpath(path, ROOT)}: {e}")
        return None


def ref_path(ref):
    if not isinstance(ref, str) or ":" not in ref:
        return None, ref
    ns, path = ref.split(":", 1)
    return ns, path


def model_exists(ref):
    ns, rel = ref_path(ref)
    if ns and ns != "basenexus":
        return True
    return os.path.isfile(os.path.join(ASSETS, "models", rel + ".json"))


def tex_exists(ref):
    ns, rel = ref_path(ref)
    if ns and ns != "basenexus":
        return True
    return os.path.isfile(os.path.join(ASSETS, "textures", rel + ".png"))


def read_png_size(path):
    with open(path, "rb") as f:
        header = f.read(24)
    if len(header) < 24 or header[:8] != b"\x89PNG\r\n\x1a\n":
        return None
    w, h = struct.unpack(">II", header[16:24])
    return w, h


def get_geo_bones_and_uvs(geo_obj):
    bones = set()
    uvs = []
    tw, th = 256, 256
    for g in geo_obj.get("minecraft:geometry", []):
        desc = g.get("description", {})
        tw = int(desc.get("texture_width", 256))
        th = int(desc.get("texture_height", 256))
        for b in g.get("bones", []):
            bname = b.get("name", "<unnamed>")
            bones.add(bname)
            for c in b.get("cubes", []):
                uv = c.get("uv")
                if isinstance(uv, dict):
                    for fval in uv.values():
                        if isinstance(fval, dict) and "uv" in fval and "uv_size" in fval:
                            u0, v0 = fval["uv"]
                            uw, uh = fval["uv_size"]
                            uvs.append((bname, float(u0), float(v0), float(uw), float(uh)))
    return tw, th, bones, uvs


# 0. Check forbidden build/temp artifacts
for dp, _, fns in os.walk(ROOT):
    for fn in fns:
        if re.match(r"javac\..*\.args$", fn):
            errors.append(f"Forbidden build artifact in archive: {os.path.relpath(os.path.join(dp, fn), ROOT)}")

# 1. pack.mcmeta
pack_mcmeta = os.path.join(RES, "pack.mcmeta")
if not os.path.isfile(pack_mcmeta):
    errors.append("Missing src/main/resources/pack.mcmeta")
else:
    load_json(pack_mcmeta)

# 2. Validate all JSON files across assets & data + collect geo bones & animations
json_count = 0
geo_count = 0
geo_cache = {}   # geo_rel_from_geo_dir -> (tw, th, bones, uvs)
anim_map = {}    # anim_name -> (file_rel, bone_count, timed_kf_count)

# First pass for geo files so animation validation can cross-check bones
geo_root = os.path.join(ASSETS, "geo")
for dp, _, fns in os.walk(geo_root):
    for fn in sorted(fns):
        if fn.endswith(".geo.json"):
            p = os.path.join(dp, fn)
            obj = load_json(p)
            if obj is not None:
                grel = os.path.relpath(p, geo_root).replace("\\", "/")
                geo_cache[grel] = get_geo_bones_and_uvs(obj)

for base in (ASSETS, DATA, os.path.join(RES, "data", "carryon")):
    if not os.path.isdir(base):
        continue
    for dp, _, fns in os.walk(base):
        for fn in fns:
            if not fn.endswith(".json"):
                continue
            json_count += 1
            p = os.path.join(dp, fn)
            obj = load_json(p)
            if obj is None:
                continue
            rel = os.path.relpath(p, ASSETS).replace("\\", "/") if p.startswith(ASSETS) else ""
            if rel.startswith("blockstates"):
                for k, v in obj.get("variants", {}).items():
                    entries = v if isinstance(v, list) else [v]
                    for ent in entries:
                        m = ent.get("model")
                        if m and not model_exists(m):
                            errors.append(f"Missing block model '{m}' in {rel}")
            elif rel.startswith("models"):
                parent = obj.get("parent")
                if parent and not model_exists(parent):
                    errors.append(f"Missing parent model '{parent}' in {rel}")
                for tk, tv in obj.get("textures", {}).items():
                    if not tex_exists(tv):
                        errors.append(f"Missing texture '{tv}' in {rel}")
            elif rel.startswith("geo") and fn.endswith(".geo.json"):
                geo_count += 1
                geos = obj.get("minecraft:geometry", [])
                if not isinstance(geos, list) or not geos:
                    errors.append(f"Empty or invalid minecraft:geometry in {rel}")
                else:
                    for g in geos:
                        tw = g.get("description", {}).get("texture_width", 256)
                        th = g.get("description", {}).get("texture_height", 256)
                        for bone in g.get("bones", []):
                            bname = bone.get("name", "<unnamed>")
                            for idx, cube in enumerate(bone.get("cubes", [])):
                                sz = cube.get("size", [])
                                if not isinstance(sz, list) or len(sz) != 3 or any((not isinstance(x, int) or x <= 0) for x in sz):
                                    errors.append(f"Non-integer or invalid cube size {sz} in {rel} bone '{bname}' cube#{idx}")
                                uv = cube.get("uv")
                                if isinstance(uv, dict):
                                    for fname, fval in uv.items():
                                        if isinstance(fval, dict) and "uv" in fval and "uv_size" in fval:
                                            u0, v0 = fval["uv"]
                                            uw, uh = fval["uv_size"]
                                            if uw <= 0 or uh <= 0 or u0 < 0 or v0 < 0 or u0 + uw > tw + 0.01 or v0 + uh > th + 0.01:
                                                errors.append(f"Out-of-bounds UV on {rel} bone '{bname}' cube#{idx} face '{fname}'")
                                            if len(sz) == 3 and not fn.endswith(("4x4.geo.json", "6x5.geo.json")):
                                                exp_w = sz[0] if fname in ("north", "south", "up", "down") else sz[2]
                                                exp_h = sz[1] if fname in ("north", "south", "east", "west") else sz[2]
                                                if abs(uw - exp_w * 2) > 0.01 or abs(uh - exp_h * 2) > 0.01:
                                                    errors.append(f"Texel density != 32px/block on {rel} bone '{bname}' cube#{idx} face '{fname}': got {uw}x{uh}, expected {exp_w*2}x{exp_h*2}")
            elif rel.startswith("animations") and fn.endswith(".animation.json"):
                stem = fn.replace(".animation.json", "")
                matching_geo_bones = set()
                for grel, (_, _, gb, _) in geo_cache.items():
                    gname = os.path.basename(grel).replace(".geo.json", "")
                    if gname == stem or gname.startswith(stem + "_"):
                        matching_geo_bones |= gb

                anims = obj.get("animations", {})
                if not isinstance(anims, dict) or not anims:
                    errors.append(f"Empty animations object in {rel}")
                else:
                    for aname, adata in anims.items():
                        bones = adata.get("bones", {}) if isinstance(adata, dict) else {}
                        kf_count = 0
                        if isinstance(bones, dict):
                            for bname, bdata in bones.items():
                                if matching_geo_bones and bname not in matching_geo_bones:
                                    errors.append(f"Animation '{aname}' in {rel} references missing geo bone '{bname}'")
                                if not isinstance(bdata, dict):
                                    continue
                                for ch in ("rotation", "position", "scale"):
                                    val = bdata.get(ch)
                                    if isinstance(val, dict):
                                        kf_count += len(val)
                        anim_map[aname] = (rel, len(bones) if isinstance(bones, dict) else 0, kf_count)
                        if not bones or kf_count == 0:
                            errors.append(f"Animation '{aname}' in {rel} has empty bones or 0 timed keyframes")
            elif rel == "sounds.json":
                for sk, sv in obj.items():
                    for snd in sv.get("sounds", []):
                        sname = snd if isinstance(snd, str) else snd.get("name", "")
                        ns, srel = ref_path(sname)
                        if ns == "basenexus":
                            sp = os.path.join(ASSETS, "sounds", srel + ".ogg")
                            if not os.path.isfile(sp):
                                errors.append(f"Missing sound file '{sp}' for '{sk}'")

# 3. Texture resolution, color richness, glowmask, UV coverage, background noise & MD5 checks
tex_dir = os.path.join(ASSETS, "textures")
tex_checked = 0
md5_groups = {}

for dp, _, fns in os.walk(tex_dir):
    for fn in sorted(fns):
        if not fn.lower().endswith(".png"):
            continue
        p = os.path.join(dp, fn)
        rel = os.path.relpath(p, tex_dir).replace("\\", "/")
        tex_checked += 1
        with open(p, "rb") as f:
            raw = f.read()
        md5_groups.setdefault(hashlib.md5(raw).hexdigest(), []).append(rel)

        size = read_png_size(p)
        if size is None:
            errors.append(f"Invalid PNG file {rel}")
            continue
        w, h = size
        is_3d_tex = rel.startswith(("block/", "entity/", "geo/")) or rel in ITEM_3D_TEXTURES

        if is_3d_tex:
            if fn == "base_core.png" and (w < 256 or h < 256):
                errors.append(f"Texture {rel} is {w}x{h}, expected >= 256x256")
            elif w < 128 or h < 128:
                errors.append(f"Texture {rel} is {w}x{h}, expected >= 128x128")

        if Image is None:
            errors.append("PIL (Pillow) is required for texture validation")
            continue

        im = Image.open(p).convert("RGBA")
        px_data = list(im.getdata())
        unique_colors = len(set(px_data))

        if fn.endswith("_glowmask.png"):
            glow_px = sum(1 for r, g, b, a in px_data if a > 10 and (r > 35 or g > 35 or b > 35))
            glow_pct = 100.0 * glow_px / max(1, len(px_data))
            min_glow = MIN_GLOW_PCT_OVERRIDES.get(rel, 1.0)
            if glow_pct < min_glow or unique_colors < 8:
                errors.append(
                    f"Invalid glowmask {rel}: glow_pixels={glow_pct:.2f}% (<{min_glow}%), unique_colors={unique_colors} (<8)"
                )
        elif is_3d_tex:
            if unique_colors < 25:
                errors.append(f"Flat 3D texture {rel}: only {unique_colors} unique colors (<25)")

        # UV coverage & outside-UV noise check for mapped atlas textures
        if rel in TEX_TO_GEO:
            uv_mask = [False] * (w * h)
            for grel, bfilter in TEX_TO_GEO[rel]:
                if grel not in geo_cache:
                    continue
                tw, th, _, uvs = geo_cache[grel]
                sx = w / max(1, tw)
                sy = h / max(1, th)
                for bname, u0, v0, uw, uh in uvs:
                    if bfilter is not None and bname not in bfilter:
                        continue
                    x0 = max(0, int(round(u0 * sx)))
                    y0 = max(0, int(round(v0 * sy)))
                    x1 = min(w, max(x0 + 1, int(round((u0 + uw) * sx))))
                    y1 = min(h, max(y0 + 1, int(round((v0 + uh) * sy))))
                    for yy in range(y0, y1):
                        row_off = yy * w
                        for xx in range(x0, x1):
                            uv_mask[row_off + xx] = True

            inside_px = [px_data[i] for i, m in enumerate(uv_mask) if m]
            outside_px = [px_data[i] for i, m in enumerate(uv_mask) if not m]

            if outside_px:
                # Check if outside background has noisy variation instead of flat/transparent
                # Compare against the most common outside pixel
                from collections import Counter
                bg_mode = Counter(outside_px).most_common(1)[0][0]
                noisy_out = sum(
                    1 for c in outside_px
                    if abs(c[0] - bg_mode[0]) + abs(c[1] - bg_mode[1]) + abs(c[2] - bg_mode[2]) + abs(c[3] - bg_mode[3]) > 24
                )
                noise_pct = 100.0 * noisy_out / len(outside_px)
                if noise_pct > 5.0:
                    errors.append(f"Noisy background outside UV islands in {rel}: {noise_pct:.1f}% (>5%)")

            if inside_px and not fn.endswith("_glowmask.png"):
                covered = sum(1 for c in inside_px if c[3] > 10)
                cov_pct = 100.0 * covered / len(inside_px)
                in_colors = len(set(inside_px))
                if cov_pct < 85.0:
                    errors.append(f"Low UV island coverage in {rel}: {cov_pct:.1f}% (<85%)")
                if in_colors < 20:
                    errors.append(f"Flat/single-color UV islands in {rel}: only {in_colors} colors (<20)")

for h, files in sorted(md5_groups.items()):
    if len(files) > 1:
        fset = set(files)
        if not any(fset <= set(g) for g in ALLOWED_DUPLICATE_PNG_GROUPS):
            errors.append(f"Duplicate PNG MD5 {h}: {sorted(files)}")

# 4. Language parity check
ru_path = os.path.join(ASSETS, "lang", "ru_ru.json")
en_path = os.path.join(ASSETS, "lang", "en_us.json")
if os.path.isfile(ru_path) and os.path.isfile(en_path):
    ru = load_json(ru_path) or {}
    en = load_json(en_path) or {}
    for k in sorted(set(ru.keys()) - set(en.keys())):
        errors.append(f"Key '{k}' present in ru_ru.json but missing in en_us.json")
    for k in sorted(set(en.keys()) - set(ru.keys())):
        errors.append(f"Key '{k}' present in en_us.json but missing in ru_ru.json")

# 5. Java checks: brace balance + Java-referenced asset paths + animation names
java_count = 0
java_tex_refs = 0
java_anim_refs = 0
tex_pattern = re.compile(
    r'ResourceLocation\.fromNamespaceAndPath\s*\(\s*BaseNexusMod\.MOD_ID\s*,\s*"(textures/[^"]+\.png|geo/[^"]+\.geo\.json|animations/[^"]+\.animation\.json)"\s*\)'
)
anim_pattern = re.compile(r'"(animation\.[a-zA-Z0-9_.]+)"')

for dp, _, fns in os.walk(JAVA_DIR):
    for fn in fns:
        if not fn.endswith(".java"):
            continue
        java_count += 1
        p = os.path.join(dp, fn)
        with open(p, "r", encoding="utf-8") as f:
            code = f.read()
        if code.count("{") != code.count("}"):
            errors.append(f"Brace mismatch in {os.path.relpath(p, ROOT)}")
        if code.count("(") != code.count(")"):
            errors.append(f"Paren mismatch in {os.path.relpath(p, ROOT)}")
        for m in tex_pattern.finditer(code):
            java_tex_refs += 1
            asset_rel = m.group(1)
            asset_abs = os.path.join(ASSETS, asset_rel)
            if not os.path.isfile(asset_abs):
                errors.append(f"Missing Java-referenced asset '{asset_rel}' in {os.path.relpath(p, ROOT)}")
        for m in anim_pattern.finditer(code):
            java_anim_refs += 1
            aname = m.group(1)
            if aname not in anim_map:
                errors.append(f"Java animation '{aname}' in {os.path.relpath(p, ROOT)} not found in any .animation.json")

# 6. Registered blocks vs loot tables & CarryOn blacklist
mod_java = os.path.join(JAVA_DIR, "com", "basenexus", "BaseNexusMod.java")
if os.path.isfile(mod_java):
    with open(mod_java, "r", encoding="utf-8") as f:
        mod_src = f.read()
    reg_blocks = re.findall(r'BLOCKS\.register\s*\(\s*"([a-z0-9_]+)"', mod_src)
    carryon_path = os.path.join(RES, "data", "carryon", "tags", "block", "block_blacklist.json")
    carryon_vals = set((load_json(carryon_path) or {}).get("values", [])) if os.path.isfile(carryon_path) else set()
    for blk in reg_blocks:
        if blk == "nexus_dummy":
            continue
        lt_path = os.path.join(DATA, "loot_table", "blocks", f"{blk}.json")
        if not os.path.isfile(lt_path):
            errors.append(f"Missing loot_table for block '{blk}': {os.path.relpath(lt_path, ROOT)}")
        if f"basenexus:{blk}" not in carryon_vals:
            errors.append(f"Block 'basenexus:{blk}' missing from carryon block_blacklist.json")

print(
    f"Checked {json_count} JSON files ({geo_count} geo), {tex_checked} PNG textures, "
    f"{len(anim_map)} animations, {java_anim_refs} Java anim refs, {java_tex_refs} Java asset refs, and {java_count} Java files."
)
if errors:
    print(f"ERRORS: {len(errors)}")
    for e in errors:
        print("  ERR:", e)
    sys.exit(1)
print("ALL VALIDATIONS PASSED (0 errors)!")
