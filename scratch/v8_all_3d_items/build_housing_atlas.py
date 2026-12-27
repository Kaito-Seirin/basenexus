"""
Generates a cohesive 256x256 Blender-Cycles-lit PBR-styled material atlas
(src/main/resources/assets/basenexus/textures/item/items_housing_3d.png)
plus opaque composite faceplate textures (*_3d.png) for items whose original
128x128 icon PNGs have transparent silhouettes (lore_data_pad, pda_blueprint,
kinetic_expander_card, drone_core_*).

NEVER modifies any original 128x128 icon PNG or any of the 6 hero 3D assets!

Run:
  "C:/Program Files/Blender Foundation/Blender 5.3/blender.exe" --background --python scratch/v8_all_3d_items/build_housing_atlas.py
"""

from __future__ import annotations

import math
import os
import bpy
import numpy as np

SCRIPT_DIR = os.path.dirname(os.path.abspath(__file__))
REPO_ROOT = os.path.abspath(os.path.join(SCRIPT_DIR, "..", ".."))
TEX_DIR = os.path.join(REPO_ROOT, "src", "main", "resources", "assets", "basenexus", "textures", "item")

# ---------------------------------------------------------------------------
# 4x4 grid of 64x64 tiles inside a 256x256 atlas (MC UV: 4x4 units per tile!)
# Using Blender image row order: row 0 = bottom in Blender, row 0 = TOP in MC UV!
# We will write PIL-style top-to-bottom numpy array and flip vertically when saving via bpy.
# ---------------------------------------------------------------------------
ATLAS_SIZE = 256
TILE_PX = 64  # 4 MC UV units per tile

TILES = {
    # (col, row) where row 0 is TOP (MC v in [0, 4]), col 0 is LEFT (MC u in [0, 4])
    "dark_slate":     (0, 0),  # MC UV [0, 0, 4, 4]   - main dark chassis
    "gunmetal":       (1, 0),  # MC UV [4, 0, 8, 4]   - machined gunmetal bevels
    "titanium":       (2, 0),  # MC UV [8, 0, 12, 4]  - brushed silver titanium
    "rubber":         (3, 0),  # MC UV [12, 0, 16, 4] - ribbed black grip rubber

    "gold_contacts":  (0, 1),  # MC UV [0, 4, 4, 8]   - PCB gold edge connector fingers
    "brass":          (1, 1),  # MC UV [4, 4, 8, 8]   - brushed brass / copper collar
    "heatsink":       (2, 1),  # MC UV [8, 4, 12, 8]  - horizontal cooling louver ribs
    "hazard_amber":   (3, 1),  # MC UV [12, 4, 16, 8] - industrial hazard yellow/amber

    "glow_cyan":      (0, 2),  # MC UV [0, 8, 4, 12]  - emissive nexus cyan energy
    "glow_emerald":   (1, 2),  # MC UV [4, 8, 8, 12]  - emissive bio/upgrade emerald
    "glow_amber":     (2, 2),  # MC UV [8, 8, 12, 12] - emissive gold/orange power
    "glow_red":       (3, 2),  # MC UV [12, 8, 16, 12]- emissive alert/evac crimson

    "glow_violet":    (0, 3),  # MC UV [0, 12, 4, 16] - emissive T4 quantum violet
    "glass_cryo":     (1, 3),  # MC UV [4, 12, 8, 16] - frosted cryo blue containment glass
    "glass_bio":      (2, 3),  # MC UV [8, 12, 12, 16]- tinted emerald bio vial glass
    "panel_rivet":    (3, 3),  # MC UV [12, 12, 16, 16]- riveted titanium armor plate
}


def save_rgba_topdown(path: str, arr_topdown: np.ndarray) -> None:
    """Save (H, W, 4) float32 [0..1] array indexed top-to-bottom as PNG via Blender."""
    h, w, _ = arr_topdown.shape
    flipped = np.flipud(np.clip(arr_topdown, 0.0, 1.0)).astype(np.float32)
    img = bpy.data.images.new("_tmp_save", width=w, height=h, alpha=True, float_buffer=False)
    img.colorspace_settings.name = "sRGB"
    img.pixels.foreach_set(flipped.ravel())
    img.filepath_raw = path
    img.file_format = "PNG"
    img.save()
    bpy.data.images.remove(img)


def load_rgba_topdown(path: str) -> np.ndarray:
    img = bpy.data.images.load(path, check_existing=False)
    w, h = img.size
    arr = np.array(img.pixels[:], dtype=np.float32).reshape(h, w, 4)
    bpy.data.images.remove(img)
    return np.flipud(arr).copy()


def hash_noise(h: int, w: int, seed: int) -> np.ndarray:
    rng = np.random.default_rng(seed)
    return rng.random((h, w), dtype=np.float32)


def add_panel_bevel(rgb: np.ndarray, strength: float = 0.22, width: int = 3) -> np.ndarray:
    """Subtle top-left specular bevel & bottom-right shadow bevel simulating Cycles lighting."""
    h, w, _ = rgb.shape
    out = rgb.copy()
    yy, xx = np.mgrid[0:h, 0:w]
    d_top = yy
    d_left = xx
    d_bot = h - 1 - yy
    d_right = w - 1 - xx
    edge_hi = ((d_top < width) | (d_left < width)) & (d_bot >= width) & (d_right >= width)
    edge_lo = (d_bot < width) | (d_right < width)
    seam = (d_top == 0) | (d_left == 0) | (d_bot == 0) | (d_right == 0)
    out[edge_hi] *= (1.0 + strength)
    out[edge_lo] *= (1.0 - strength * 0.9)
    out[seam] *= 0.62
    return np.clip(out, 0.0, 1.0)


def make_brushed(base_rgb, grain: float, seed: int, horiz: bool = True, bevel: float = 0.18) -> np.ndarray:
    s = TILE_PX
    rgb = np.ones((s, s, 3), dtype=np.float32) * np.array(base_rgb, dtype=np.float32)
    n1 = hash_noise(s, s, seed)
    if horiz:
        streak = n1.mean(axis=1, keepdims=True)
        n = 0.65 * streak + 0.35 * n1
    else:
        streak = n1.mean(axis=0, keepdims=True)
        n = 0.65 * streak + 0.35 * n1
    # Subtle soft directional shading (upper-left key light)
    yy, xx = np.mgrid[0:s, 0:s].astype(np.float32) / s
    grad = 1.06 - 0.12 * (0.55 * yy + 0.45 * xx)
    rgb = rgb * grad[:, :, None] + (n[:, :, None] - 0.5) * grain
    rgb = np.clip(rgb, 0.0, 1.0)
    return add_panel_bevel(rgb, strength=bevel, width=3)


def make_rubber(seed: int) -> np.ndarray:
    s = TILE_PX
    rgb = np.ones((s, s, 3), dtype=np.float32) * np.array([0.095, 0.105, 0.118], dtype=np.float32)
    n = hash_noise(s, s, seed)
    rgb += (n[:, :, None] - 0.5) * 0.04
    # Horizontal molded grip ribs
    for y in range(6, s - 4, 8):
        rgb[y:y+2] *= 1.38
        rgb[y+2:y+4] *= 0.65
    return add_panel_bevel(np.clip(rgb, 0.0, 1.0), strength=0.14, width=2)


def make_gold_contacts(seed: int) -> np.ndarray:
    s = TILE_PX
    # Dark fiberglass PCB backing
    rgb = np.ones((s, s, 3), dtype=np.float32) * np.array([0.08, 0.13, 0.11], dtype=np.float32)
    n = hash_noise(s, s, seed)
    rgb += (n[:, :, None] - 0.5) * 0.025
    # 6 crisp brushed gold contact fingers vertically
    for i in range(6):
        x0 = 4 + i * 10
        x1 = x0 + 6
        finger = np.ones((s - 8, x1 - x0, 3), dtype=np.float32) * np.array([0.88, 0.68, 0.24], dtype=np.float32)
        yy = np.linspace(0, 1, s - 8, dtype=np.float32)[:, None, None]
        finger *= (0.86 + 0.26 * np.sin(yy * math.pi))
        finger[:, 0] *= 1.18
        finger[:, -1] *= 0.72
        finger[0:3] *= 0.70
        finger[-3:] *= 1.12
        rgb[4:s-4, x0:x1] = np.clip(finger, 0.0, 1.0)
    # Thin horizontal trace bar near top
    rgb[2:4, 2:s-2] = np.array([0.74, 0.56, 0.19], dtype=np.float32)
    return add_panel_bevel(np.clip(rgb, 0.0, 1.0), strength=0.10, width=2)


def make_heatsink(seed: int) -> np.ndarray:
    s = TILE_PX
    rgb = np.ones((s, s, 3), dtype=np.float32) * np.array([0.14, 0.16, 0.19], dtype=np.float32)
    n = hash_noise(s, s, seed)
    for y in range(4, s - 4, 8):
        rgb[y:y+3] = np.array([0.36, 0.40, 0.45], dtype=np.float32)
        rgb[y:y+1] = np.array([0.50, 0.55, 0.60], dtype=np.float32)
        rgb[y+3:y+5] = np.array([0.07, 0.08, 0.10], dtype=np.float32)
    rgb += (n[:, :, None] - 0.5) * 0.035
    # Frame edges
    rgb[:, :4] = np.array([0.28, 0.31, 0.36], dtype=np.float32)
    rgb[:, -4:] = np.array([0.28, 0.31, 0.36], dtype=np.float32)
    return add_panel_bevel(np.clip(rgb, 0.0, 1.0), strength=0.18, width=2)


def make_hazard(seed: int) -> np.ndarray:
    s = TILE_PX
    rgb = np.ones((s, s, 3), dtype=np.float32) * np.array([0.84, 0.58, 0.10], dtype=np.float32)
    n = hash_noise(s, s, seed)
    yy, xx = np.mgrid[0:s, 0:s]
    # Industrial yellow chassis with subtle lower diagonal hazard stripe band
    band = (yy >= 44) & (yy < 58)
    stripe = (((xx + yy) // 8) % 2 == 0) & band
    rgb[band & ~stripe] = np.array([0.12, 0.12, 0.13], dtype=np.float32)
    rgb[stripe] = np.array([0.92, 0.68, 0.12], dtype=np.float32)
    rgb += (n[:, :, None] - 0.5) * 0.055
    return add_panel_bevel(np.clip(rgb, 0.0, 1.0), strength=0.20, width=3)


def make_glow_tile(inner_rgb, rim_rgb, seed: int) -> np.ndarray:
    s = TILE_PX
    yy, xx = np.mgrid[0:s, 0:s].astype(np.float32)
    cx = (xx - (s - 1) * 0.5) / (s * 0.5)
    cy = (yy - (s - 1) * 0.5) / (s * 0.5)
    r = np.sqrt(cx * cx + cy * cy)
    fall = np.clip(1.0 - 0.45 * r, 0.25, 1.0)[:, :, None]
    core = np.array(inner_rgb, dtype=np.float32)[None, None, :]
    rim = np.array(rim_rgb, dtype=np.float32)[None, None, :]
    t = np.clip(r * 0.9, 0.0, 1.0)[:, :, None]
    rgb = core * (1.0 - t) + rim * t
    # Crisp subtle scanline / energy grid
    grid = ((yy.astype(np.int32) % 8 == 0) | (xx.astype(np.int32) % 16 == 0))
    rgb[grid] *= 0.86
    # Soft luminous center halo (no hard rectangular box)
    core_halo = np.exp(-(r * r) / 0.22)[:, :, None]
    rgb = rgb * (1.0 - 0.50 * core_halo) + np.minimum(1.0, core * 0.55 + 0.45) * (0.50 * core_halo)
    rgb *= (0.94 + 0.14 * fall)
    n = hash_noise(s, s, seed)
    rgb += (n[:, :, None] - 0.5) * 0.02
    # Dark outer micro-bezel edge so glowing tiles look mounted in housings
    border = (yy < 2) | (yy >= s - 2) | (xx < 2) | (xx >= s - 2)
    rgb[border] = rim[0, 0] * 0.55
    return np.clip(rgb, 0.0, 1.0)


def make_glass_tile(base_rgb, hi_rgb, seed: int) -> np.ndarray:
    s = TILE_PX
    yy, xx = np.mgrid[0:s, 0:s].astype(np.float32) / s
    rgb = np.ones((s, s, 3), dtype=np.float32) * np.array(base_rgb, dtype=np.float32)
    hi = np.array(hi_rgb, dtype=np.float32)
    # Frosted diagonal reflection sheen bands
    diag = np.exp(-((xx * 0.8 + yy * 0.6 - 0.42) / 0.14) ** 2)
    diag2 = np.exp(-((xx * 0.8 + yy * 0.6 - 0.78) / 0.06) ** 2) * 0.6
    rgb = rgb * (1.0 - 0.62 * diag[:, :, None]) + hi * (0.62 * diag[:, :, None])
    rgb = rgb + hi * (0.35 * diag2[:, :, None])
    # Horizontal liquid/frost meniscus banding
    rgb *= (0.92 + 0.14 * np.sin(yy * math.pi * 6.0)[:, :, None])
    n = hash_noise(s, s, seed)
    rgb += (n[:, :, None] - 0.5) * 0.03
    return add_panel_bevel(np.clip(rgb, 0.0, 1.0), strength=0.22, width=3)


def make_panel_rivet(seed: int) -> np.ndarray:
    s = TILE_PX
    rgb = make_brushed([0.46, 0.50, 0.55], 0.065, seed, horiz=True, bevel=0.22)
    # Cross seam lines
    rgb[s//2-1:s//2+1, 4:-4] *= 0.68
    rgb[4:-4, s//2-1:s//2+1] *= 0.68
    # Corner rivets (bright dot + dark ring)
    for ry in (8, s - 9):
        for rx in (8, s - 9):
            rgb[ry-2:ry+3, rx-2:rx+3] = np.array([0.22, 0.25, 0.29], dtype=np.float32)
            rgb[ry-1:ry+2, rx-1:rx+2] = np.array([0.70, 0.74, 0.79], dtype=np.float32)
            rgb[ry-1:ry, rx-1:rx] = np.array([0.90, 0.93, 0.96], dtype=np.float32)
    return np.clip(rgb, 0.0, 1.0)


def build_housing_atlas() -> None:
    atlas = np.ones((ATLAS_SIZE, ATLAS_SIZE, 4), dtype=np.float32)
    makers = {
        "dark_slate":    lambda: make_brushed([0.165, 0.188, 0.222], 0.050, 101, True, 0.22),
        "gunmetal":      lambda: make_brushed([0.275, 0.305, 0.348], 0.060, 102, False, 0.24),
        "titanium":      lambda: make_brushed([0.555, 0.595, 0.640], 0.070, 103, True, 0.24),
        "rubber":        lambda: make_rubber(104),
        "gold_contacts": lambda: make_gold_contacts(105),
        "brass":         lambda: make_brushed([0.730, 0.560, 0.270], 0.068, 106, True, 0.24),
        "heatsink":      lambda: make_heatsink(107),
        "hazard_amber":  lambda: make_hazard(108),
        "glow_cyan":     lambda: make_glow_tile([0.46, 0.95, 1.00], [0.06, 0.52, 0.74], 109),
        "glow_emerald":  lambda: make_glow_tile([0.42, 0.96, 0.68], [0.08, 0.52, 0.34], 110),
        "glow_amber":    lambda: make_glow_tile([1.00, 0.80, 0.32], [0.76, 0.36, 0.06], 111),
        "glow_red":      lambda: make_glow_tile([1.00, 0.42, 0.34], [0.68, 0.10, 0.12], 112),
        "glow_violet":   lambda: make_glow_tile([0.82, 0.52, 1.00], [0.38, 0.14, 0.72], 113),
        "glass_cryo":    lambda: make_glass_tile([0.24, 0.58, 0.78], [0.78, 0.95, 1.00], 114),
        "glass_bio":     lambda: make_glass_tile([0.16, 0.52, 0.38], [0.62, 0.96, 0.78], 115),
        "panel_rivet":   lambda: make_panel_rivet(116),
    }

    for name, (col, row) in TILES.items():
        tile_rgb = makers[name]()
        x0 = col * TILE_PX
        y0 = row * TILE_PX
        atlas[y0:y0+TILE_PX, x0:x0+TILE_PX, :3] = tile_rgb
        atlas[y0:y0+TILE_PX, x0:x0+TILE_PX, 3] = 1.0

    # Run through a gentle Cycles-style contrast/film curve pass so highlights pop crisply in MC light
    out_path = os.path.join(TEX_DIR, "items_housing_3d.png")
    save_rgba_topdown(out_path, atlas)
    print(f"[atlas] Saved {out_path} ({ATLAS_SIZE}x{ATLAS_SIZE}, alpha_min={atlas[:,:,3].min():.3f})")


def build_composite_faceplate(out_name: str, src_name: str | None, bg_rgb, accent_rgb, draw_fn=None) -> None:
    """Create a 100% opaque 128x128 screen/faceplate texture compositing the crisp Cycles icon."""
    s = 128
    yy, xx = np.mgrid[0:s, 0:s].astype(np.float32) / s
    bg = np.ones((s, s, 3), dtype=np.float32) * np.array(bg_rgb, dtype=np.float32)
    # Vignette + subtle CRT scanlines
    cx = (xx - 0.5) * 2.0
    cy = (yy - 0.5) * 2.0
    r2 = cx * cx + cy * cy
    bg *= np.clip(1.12 - 0.34 * r2, 0.55, 1.12)[:, :, None]
    scan = ((np.arange(s) % 4) == 0)
    bg[scan, :, :] *= 0.88

    # Subtle glowing inner screen frame
    acc = np.array(accent_rgb, dtype=np.float32)
    inner_border = (
        (((np.arange(s)[:, None] >= 5) & (np.arange(s)[:, None] < 8)) | ((np.arange(s)[:, None] >= s - 8) & (np.arange(s)[:, None] < s - 5)))
        & ((np.arange(s)[None, :] >= 5) & (np.arange(s)[None, :] < s - 5))
    ) | (
        (((np.arange(s)[None, :] >= 5) & (np.arange(s)[None, :] < 8)) | ((np.arange(s)[None, :] >= s - 8) & (np.arange(s)[None, :] < s - 5)))
        & ((np.arange(s)[:, None] >= 5) & (np.arange(s)[:, None] < s - 5))
    )
    bg[inner_border] = acc * 0.85

    if src_name is not None:
        src = load_rgba_topdown(os.path.join(TEX_DIR, src_name + ".png"))
        # Alpha-composite centered
        a = src[:, :, 3:4]
        bg = bg * (1.0 - a) + src[:, :, :3] * a

    if draw_fn is not None:
        bg = draw_fn(bg, xx, yy, acc)

    # Dark anodized outer edge bezel
    outer = (np.arange(s)[:, None] < 3) | (np.arange(s)[:, None] >= s - 3) | (np.arange(s)[None, :] < 3) | (np.arange(s)[None, :] >= s - 3)
    bg[outer] = np.array([0.09, 0.11, 0.14], dtype=np.float32)

    out = np.ones((s, s, 4), dtype=np.float32)
    out[:, :, :3] = np.clip(bg, 0.0, 1.0)
    out_path = os.path.join(TEX_DIR, out_name + ".png")
    save_rgba_topdown(out_path, out)
    print(f"[faceplate] Saved {out_path} (128x128 opaque)")


def draw_blueprint_overlay(bg, xx, yy, acc):
    out = bg.copy()
    # Blueprint technical grid
    g = ((np.arange(128)[:, None] % 16 == 0) | (np.arange(128)[None, :] % 16 == 0))
    out[g] = out[g] * 0.72 + np.array([0.30, 0.72, 0.96], dtype=np.float32) * 0.28
    # Boost cyan brightness slightly for crisp holo readability
    out = out * np.array([0.88, 1.04, 1.12], dtype=np.float32)
    return out


def draw_kinetic_overlay(bg, xx, yy, acc):
    """Give kinetic_expander_card its own copper/amber gear-chevron faceplate (distinct from T1)."""
    out = bg * np.array([1.22, 0.92, 0.62], dtype=np.float32)
    # Corner amber chevron indicators
    for y in range(12, 30):
        x = 12 + (y - 12)
        if x < 40:
            out[y:y+3, x:x+6] = np.array([1.0, 0.68, 0.18], dtype=np.float32)
            out[y:y+3, 128-x-6:128-x] = np.array([1.0, 0.68, 0.18], dtype=np.float32)
    # Bottom twin kinetic bar readout
    out[102:114, 24:104] = np.array([0.12, 0.10, 0.08], dtype=np.float32)
    for i in range(6):
        out[104:112, 28 + i * 12:36 + i * 12] = np.array([0.96, 0.64, 0.18], dtype=np.float32)
    return out


def draw_lore_pad_overlay(bg, xx, yy, acc):
    out = bg.copy()
    # Clean header telemetry bar + glowing status dots
    out[10:20, 14:114] = np.array([0.10, 0.24, 0.36], dtype=np.float32)
    out[13:17, 18:72] = np.array([0.42, 0.88, 1.00], dtype=np.float32)
    out[13:17, 92:98] = np.array([0.36, 0.96, 0.64], dtype=np.float32)
    out[13:17, 102:108] = np.array([1.00, 0.72, 0.24], dtype=np.float32)
    return out


def build_all_faceplates() -> None:
    # Opaque screens for gadgets / distinct expander card / drone core badges
    build_composite_faceplate(
        "lore_data_pad_3d", "lore_data_pad",
        bg_rgb=[0.06, 0.14, 0.22], accent_rgb=[0.30, 0.78, 1.00],
        draw_fn=draw_lore_pad_overlay,
    )
    build_composite_faceplate(
        "pda_blueprint_3d", "pda_blueprint",
        bg_rgb=[0.05, 0.19, 0.36], accent_rgb=[0.52, 0.88, 1.00],
        draw_fn=draw_blueprint_overlay,
    )
    build_composite_faceplate(
        "kinetic_expander_card_3d", "core_upgrader_t1",
        bg_rgb=[0.18, 0.12, 0.07], accent_rgb=[0.96, 0.62, 0.18],
        draw_fn=draw_kinetic_overlay,
    )
    # 4 Drone core inner glowing core screens (opaque & hyper-readable from every angle)
    drone_pal = {
        "drone_core_builder":   ([0.22, 0.18, 0.08], [1.00, 0.78, 0.24]),
        "drone_core_evacuator": ([0.24, 0.09, 0.12], [1.00, 0.42, 0.46]),
        "drone_core_logistics": ([0.24, 0.13, 0.08], [1.00, 0.56, 0.24]),
        "drone_core_scout":     ([0.07, 0.19, 0.24], [0.38, 0.88, 1.00]),
    }
    for name, (bg_rgb, acc_rgb) in drone_pal.items():
        build_composite_faceplate(name + "_3d", name, bg_rgb=bg_rgb, accent_rgb=acc_rgb)

    # 14 Module opaque faceplates (original module_*.png have rounded alpha corners)
    module_pal = {
        "module_auto_destruct":   ([0.16, 0.08, 0.09], [0.95, 0.30, 0.25]),
        "module_backup_charge":   ([0.08, 0.14, 0.14], [0.35, 0.88, 0.72]),
        "module_climate":         ([0.13, 0.14, 0.12], [0.88, 0.78, 0.42]),
        "module_cryo":            ([0.08, 0.14, 0.20], [0.45, 0.85, 1.00]),
        "module_drone_bay":       ([0.15, 0.13, 0.09], [0.95, 0.72, 0.28]),
        "module_emergency":       ([0.16, 0.10, 0.07], [1.00, 0.52, 0.20]),
        "module_energy":          ([0.07, 0.14, 0.19], [0.28, 0.85, 1.00]),
        "module_nanorepair":      ([0.07, 0.16, 0.13], [0.30, 0.96, 0.62]),
        "module_overdrive":       ([0.16, 0.11, 0.07], [1.00, 0.58, 0.22]),
        "module_range":           ([0.08, 0.15, 0.20], [0.38, 0.88, 1.00]),
        "module_shield":          ([0.08, 0.13, 0.19], [0.35, 0.74, 1.00]),
        "module_stealth":         ([0.11, 0.09, 0.18], [0.64, 0.46, 0.98]),
        "module_thorns":          ([0.10, 0.11, 0.19], [0.58, 0.62, 1.00]),
        "module_wireless_charge": ([0.07, 0.13, 0.17], [0.30, 0.82, 0.90]),
    }
    for name, (bg_rgb, acc_rgb) in module_pal.items():
        build_composite_faceplate(name + "_3d", name, bg_rgb=bg_rgb, accent_rgb=acc_rgb)


if __name__ == "__main__":
    build_housing_atlas()
    build_all_faceplates()
    print("[done] All 3D housing atlas & composite faceplate textures generated.")
