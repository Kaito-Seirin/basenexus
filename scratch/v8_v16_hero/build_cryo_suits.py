"""
Generates crisp, PG-13 / Modrinth-safe 64x64 RGBA Minecraft player UV overlays:
  - src/main/resources/assets/basenexus/textures/entity/cryo_suit_slim.png (3px arms)
  - src/main/resources/assets/basenexus/textures/entity/cryo_suit_classic.png (4px arms)

Strictly guarantees:
  - Head [0..32, 0..16] and Hat [32..64, 0..16] are 100% alpha=0 transparent
    so real face/hair/Ely.by skins shine through completely untouched!
  - Full-coverage medical off-white / ice-slate thermal cryo-suit with glowing
    cyan collar & seam accents, graphite waist harness, padded knee guards,
    subtle directional fabric shading & stitched seam detail.
"""

from __future__ import annotations

import os
import struct
import zlib
import numpy as np

REPO_ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), "..", ".."))
OUT_DIR = os.path.join(REPO_ROOT, "src", "main", "resources", "assets", "basenexus", "textures", "entity")
os.makedirs(OUT_DIR, exist_ok=True)


def write_png_rgba(path: str, img: np.ndarray):
    h, w, c = img.shape
    assert c == 4 and img.dtype == np.uint8
    raw = b"".join(b"\x00" + img[y].tobytes() for y in range(h))

    def chunk(tag: bytes, data: bytes) -> bytes:
        return struct.pack(">I", len(data)) + tag + data + struct.pack(">I", zlib.crc32(tag + data) & 0xFFFFFFFF)

    png = b"\x89PNG\r\n\x1a\n"
    png += chunk(b"IHDR", struct.pack(">IIBBBBB", w, h, 8, 6, 0, 0, 0))
    png += chunk(b"IDAT", zlib.compress(raw, 9))
    png += chunk(b"IEND", b"")
    with open(path, "wb") as f:
        f.write(png)


def _fill_rect(img, x, y, w, h, col):
    img[y:y + h, x:x + w] = col


def _shade_box_faces(img, ox, oy, w, h, d, fn):
    """Paint all 6 unfolded faces of a Minecraft skin box anchored at (ox, oy)."""
    # top:    (ox + d, oy)             size (w, d)
    # bottom: (ox + d + w, oy)         size (w, d)
    # right:  (ox, oy + d)             size (d, h)
    # front:  (ox + d, oy + d)         size (w, h)
    # left:   (ox + d + w, oy + d)     size (d, h)
    # back:   (ox + d + w + d, oy + d) size (w, h)
    faces = {
        "top":    (ox + d, oy, w, d),
        "bottom": (ox + d + w, oy, w, d),
        "right":  (ox, oy + d, d, h),
        "front":  (ox + d, oy + d, w, h),
        "left":   (ox + d + w, oy + d, d, h),
        "back":   (ox + d + w + d, oy + d, w, h),
    }
    for name, (fx, fy, fw, fh) in faces.items():
        for ly in range(fh):
            for lx in range(fw):
                c = fn(name, lx, ly, fw, fh)
                if c is not None:
                    img[fy + ly, fx + lx] = c


# Palette (medical off-white thermal suit + slate harness + ice-cyan bio-seams)
W_HI   = (232, 240, 246, 255)
W_MID  = (210, 222, 232, 255)
W_SHD  = (180, 196, 210, 255)
SL_HI  = (92,  108, 124, 255)
SL_MID = (64,  76,  90,  255)
SL_DK  = (42,  50,  62,  255)
CYAN   = (58,  228, 255, 255)
CYAN_D = (28,  156, 188, 255)
AMBER  = (255, 178, 52,  255)
BRASS  = (196, 152, 74,  255)
BOOT_D = (36,  42,  50,  255)
BOOT_M = (58,  68,  82,  255)


def make_cryo_suit(slim: bool) -> np.ndarray:
    img = np.zeros((64, 64, 4), dtype=np.uint8)
    aw = 3 if slim else 4

    # ---------------- TORSO (8x12x4 at 16,16) ----------------
    def torso_px(face, x, y, fw, fh):
        if face == "top":
            return CYAN if (1 <= x <= fw - 2 and y in (0, 3)) else SL_MID
        if face == "bottom":
            return SL_DK
        # Collar band
        if y == 0:
            if face == "front" and x in (2, 3, 4, 5):
                return CYAN
            if face == "back" and x in (2, 3, 4, 5):
                return CYAN_D
            return SL_HI
        # Upper graphite shoulder yoke
        if y == 1:
            if face == "front" and x in (3, 4):
                return W_HI
            return SL_MID if (x in (0, fw - 1) or face in ("left", "right")) else SL_HI
        # Waist belt harness
        if y == 9:
            if face == "front" and x in (3, 4):
                return BRASS
            if face in ("left", "right") and x == 1:
                return CYAN_D
            return SL_DK
        if y == 10:
            return SL_MID if (x % 2 == 0) else SL_DK
        if y == 11:
            return W_SHD if face != "front" else (SL_DK if x in (0, fw - 1) else W_SHD)
        # Front thermal chest paneling + sternum cyan biometric seam + badge
        if face == "front":
            if x in (0, fw - 1):
                return SL_MID if y in (2, 3, 4) else W_SHD
            if x in (3, 4) and y == 2:
                return CYAN_D
            if y in (3, 4) and x == 5:
                return CYAN if y == 3 else AMBER  # tiny Aegis-Nexus vitals pip
            if y in (4, 5, 6, 7) and x in (2, 5):
                return W_SHD
            if y in (2, 3, 4, 5) and x in (3, 4):
                return W_HI
            return W_MID if (y % 3 != 0) else W_HI
        # Back spinal cryo-rib seam
        if face == "back":
            if x in (3, 4):
                return CYAN if y in (2, 5, 8) else SL_HI
            if x in (2, 5):
                return SL_MID if y <= 7 else W_SHD
            if x in (0, fw - 1):
                return W_SHD
            return W_HI if y in (2, 3, 4) else W_MID
        # Sides
        if x in (1, 2) and y in (3, 4, 5):
            return SL_MID
        return W_SHD if y >= 7 else W_MID

    _shade_box_faces(img, 16, 16, 8, 12, 4, torso_px)

    # Outer Jacket subtle raised collar/harness/badge overlay (16,32)
    def jacket_px(face, x, y, fw, fh):
        if face == "front" and y == 0 and x in (2, 5):
            return CYAN
        if face == "front" and y == 9 and x in (2, 3, 4, 5):
            return BRASS if x in (3, 4) else SL_DK
        if face == "front" and y in (2, 3, 4) and x in (1, 6):
            return SL_HI
        if face == "back" and y in (2, 3, 4, 5, 6) and x in (3, 4):
            return SL_MID if y not in (3, 5) else CYAN_D
        if face == "back" and y == 9 and x in (1, 2, 5, 6):
            return SL_DK
        return None

    _shade_box_faces(img, 16, 32, 8, 12, 4, jacket_px)

    # ---------------- ARMS (3x12x4 slim OR 4x12x4 classic) ----------------
    def make_arm_fn(is_left: bool):
        def arm_px(face, x, y, fw, fh):
            if face == "top":
                return SL_HI if (y in (0, fh - 1)) else SL_MID
            if face == "bottom":
                return None  # open wrist so real player hand peeks naturally
            if y == 0:
                return SL_HI
            if y == 1:
                return SL_MID
            if y == 2:
                return CYAN_D if face == "front" else SL_HI
            # Elbow seam band
            if y == 6:
                return SL_MID if (face in ("front", "back") and 0 < x < fw - 1) else W_SHD
            # Forearm biometric cuff
            if y == 9:
                if (not is_left and face == "right" and x in (1, 2)) or (is_left and face == "left" and x in (1, 2)):
                    return CYAN
                return SL_HI
            if y == 10:
                return SL_DK
            if y == 11:
                return None  # expose player wrist/hand cleanly!
            if y in (3, 4, 5):
                return W_HI if face in ("front", "right" if not is_left else "left") else W_MID
            return W_MID if y in (7, 8) else W_SHD
        return arm_px

    def make_sleeve_fn(is_left: bool):
        def sl_px(face, x, y, fw, fh):
            if face == "front" and y == 9 and x == (0 if is_left else fw - 1):
                return CYAN
            if face in ("left", "right") and y == 10:
                return SL_MID
            if face == "top":
                return SL_HI if y == 0 else None
            return None
        return sl_px

    # Right arm (40,16) + sleeve (40,32)
    _shade_box_faces(img, 40, 16, aw, 12, 4, make_arm_fn(False))
    _shade_box_faces(img, 40, 32, aw, 12, 4, make_sleeve_fn(False))
    # Left arm (32,48) + sleeve (48,48)
    _shade_box_faces(img, 32, 48, aw, 12, 4, make_arm_fn(True))
    _shade_box_faces(img, 48, 48, aw, 12, 4, make_sleeve_fn(True))

    # ---------------- LEGS (4x12x4) ----------------
    def make_leg_fn(is_left: bool):
        def leg_px(face, x, y, fw, fh):
            if face == "top":
                return SL_DK
            if face == "bottom":
                return BOOT_D
            # Hip seam
            if y == 0:
                return SL_MID
            # Padded knee guard
            if y in (4, 5):
                if face == "front":
                    return SL_HI if y == 4 and x in (1, 2) else SL_MID
                return W_SHD
            # Thigh cyan side stripe
            outer_face = "left" if is_left else "right"
            if face == outer_face and x in (1, 2) and y in (1, 2, 3, 6, 7):
                return CYAN_D if y in (2, 6) else SL_MID
            # Cryo thermal boots (rows 8..11)
            if y == 8:
                return CYAN if (face == "front" and x in (1, 2)) else BOOT_M
            if y == 9:
                return BOOT_M if face == "front" else BOOT_D
            if y >= 10:
                return BOOT_D if y == 11 else (SL_MID if face == "front" and x in (1, 2) else BOOT_D)
            return W_HI if (face == "front" and y in (1, 2)) else (W_MID if y < 6 else W_SHD)
        return leg_px

    def make_pant_fn():
        def pant_px(face, x, y, fw, fh):
            if face == "front" and y == 4 and x in (1, 2):
                return SL_HI
            if face == "front" and y == 8 and x in (0, 3):
                return BOOT_M
            if face in ("left", "right") and y == 10:
                return BOOT_M
            return None
        return pant_px

    # Right leg (0,16) + pants (0,32)
    _shade_box_faces(img, 0, 16, 4, 12, 4, make_leg_fn(False))
    _shade_box_faces(img, 0, 32, 4, 12, 4, make_pant_fn())
    # Left leg (16,48) + pants (0,48)
    _shade_box_faces(img, 16, 48, 4, 12, 4, make_leg_fn(True))
    _shade_box_faces(img, 0, 48, 4, 12, 4, make_pant_fn())

    # STRICT safety check: head [0..32, 0..16] + hat [32..64, 0..16] MUST be 100% transparent!
    assert int(img[0:16, 0:64, 3].max()) == 0, "Head/Hat region MUST be 100% transparent!"
    # Slim safety check: unused 2px rightmost arm UV columns strictly transparent!
    if slim:
        assert int(img[16:48, 54:56, 3].max()) == 0
        assert int(img[48:64, 46:48, 3].max()) == 0
        assert int(img[48:64, 62:64, 3].max()) == 0
    return img


def main():
    for label, slim in (("slim", True), ("classic", False)):
        arr = make_cryo_suit(slim)
        out_p = os.path.join(OUT_DIR, f"cryo_suit_{label}.png")
        write_png_rgba(out_p, arr)
        cov = int((arr[..., 3] > 0).sum())
        print(f"[SKIN] Saved {out_p} (64x64 RGBA, opaque_px={cov}, head_alpha_max={int(arr[0:16,:,3].max())})")


if __name__ == "__main__":
    main()
