"""BaseNexus v1.4 — Reusable Colab L4 OptiX Showcase Turntable & Timelapse Renderer.

Parses real GeckoLib 4.9.6 `.geo.json` files (strict rotation law:
`Rz(-rz) @ Ry(+ry) @ Rx(-rx)` with pivot conversion from GeckoLib pixel space
to Blender meters), attaches real atlas textures (+ optional `_glowmask.png`
emissive layer), renders 1080p studio turntables or T0->T5 Infected Core
evolution timelapses on Blender 4.3.2 OPTIX (Colab L4) or 5.3.1 CUDA, and
packs H.264 `.mp4` + palette-optimized `.gif` via FFmpeg.

Usage (Colab L4 example):
  /content/blender/blender --background --python render_v14_showcase.py -- \
      --mode turntable \
      --geo /content/in/base_core_t5.geo.json \
      --tex /content/in/base_core_t5.png \
      --glow /content/in/base_core_t5_glowmask.png \
      --out-prefix /content/out/base_core_t5_showcase \
      --width 1920 --height 1080 --frames 120 --samples 48 --fps 30

  /content/blender/blender --background --python render_v14_showcase.py -- \
      --mode timelapse \
      --geo-dir /content/in/infected_geos \
      --tex-dir /content/in/infected_tex \
      --out-prefix /content/out/infected_evolution_v14 \
      --width 1920 --height 1080 --frames-per-stage 20 --samples 40 --fps 24
"""

from __future__ import annotations

import argparse
import json
import math
import shutil
import subprocess
import sys
import time
from pathlib import Path

import bmesh
import bpy
from mathutils import Euler, Matrix, Vector

PX_TO_M = 1.0 / 16.0


def parse_args() -> argparse.Namespace:
    argv = sys.argv
    argv = argv[argv.index("--") + 1 :] if "--" in argv else []
    p = argparse.ArgumentParser(description="BaseNexus v1.4 GeckoLib 1080p showcase renderer.")
    p.add_argument("--mode", required=True, choices=["turntable", "timelapse"])
    p.add_argument("--geo", default="", help="Path to single .geo.json (turntable mode)")
    p.add_argument("--tex", default="", help="Path to diffuse/atlas .png (turntable mode)")
    p.add_argument("--glow", default="", help="Optional path to *_glowmask.png")
    p.add_argument("--geo-dir", default="", help="Folder containing infected_core_t0..t5.geo.json")
    p.add_argument("--tex-dir", default="", help="Folder containing matching .png textures")
    p.add_argument("--out-prefix", required=True, help="Output file prefix (creates .mp4 & .gif)")
    p.add_argument("--width", type=int, default=1920)
    p.add_argument("--height", type=int, default=1080)
    p.add_argument("--frames", type=int, default=120, help="Frames for turntable mode")
    p.add_argument("--frames-per-stage", type=int, default=20, help="Frames per tier in timelapse mode")
    p.add_argument("--fps", type=int, default=30)
    p.add_argument("--samples", type=int, default=48)
    p.add_argument("--device", default="AUTO", choices=["AUTO", "OPTIX", "CUDA", "CPU"])
    p.add_argument("--emit-strength", type=float, default=2.8)
    p.add_argument("--keep-frames", action="store_true")
    return p.parse_args(argv)


def geckolib_rot_matrix(rot_deg: list[float] | tuple[float, float, float]) -> Matrix:
    """Exact GeckoLib 4.9.6 rotation law: Rz(-rz) @ Ry(+ry) @ Rx(-rx)."""
    rx, ry, rz = [math.radians(a) for a in rot_deg]
    return (
        Matrix.Rotation(-rz, 4, "Z")
        @ Matrix.Rotation(ry, 4, "Y")
        @ Matrix.Rotation(-rx, 4, "X")
    )


def geo_px_to_bl(pt: list[float] | tuple[float, float, float]) -> Vector:
    """Convert GeckoLib space (X east, Y up, Z south) to Blender space (X, -Z, Y) in meters."""
    return Vector((pt[0] * PX_TO_M, -pt[2] * PX_TO_M, pt[1] * PX_TO_M))


def build_gecko_material(name: str, tex_path: Path, glow_path: Path | None, emit_strength: float) -> bpy.types.Material:
    mat = bpy.data.materials.new(name)
    if bpy.app.version < (5, 0):
        mat.use_nodes = True
    nt = mat.node_tree
    nt.nodes.clear()
    out = nt.nodes.new("ShaderNodeOutputMaterial")
    bsdf = nt.nodes.new("ShaderNodeBsdfPrincipled")
    bsdf.inputs["Roughness"].default_value = 0.36
    bsdf.inputs["Metallic"].default_value = 0.42
    if "Specular IOR Level" in bsdf.inputs:
        bsdf.inputs["Specular IOR Level"].default_value = 0.55

    img = bpy.data.images.load(str(tex_path), check_existing=True)
    tex_node = nt.nodes.new("ShaderNodeTexImage")
    tex_node.image = img
    tex_node.interpolation = "Closest"
    nt.links.new(tex_node.outputs["Color"], bsdf.inputs["Base Color"])
    if "Alpha" in bsdf.inputs:
        nt.links.new(tex_node.outputs["Alpha"], bsdf.inputs["Alpha"])

    if glow_path and glow_path.is_file():
        g_img = bpy.data.images.load(str(glow_path), check_existing=True)
        g_node = nt.nodes.new("ShaderNodeTexImage")
        g_node.image = g_img
        g_node.interpolation = "Closest"
        if "Emission Color" in bsdf.inputs:
            nt.links.new(g_node.outputs["Color"], bsdf.inputs["Emission Color"])
            bsdf.inputs["Emission Strength"].default_value = emit_strength

    nt.links.new(bsdf.outputs["BSDF"], out.inputs["Surface"])
    return mat


def load_bedrock_geo(geo_path: Path, mat: bpy.types.Material, name_prefix: str = "Geo") -> bpy.types.Object:
    data = json.loads(geo_path.read_text(encoding="utf-8-sig"))
    geos = data.get("minecraft:geometry", [])
    if not geos:
        raise ValueError(f"No minecraft:geometry entries in {geo_path}")
    g = geos[0]
    desc = g.get("description", {})
    tex_w = float(desc.get("texture_width", 512))
    tex_h = float(desc.get("texture_height", 512))

    root = bpy.data.objects.new(f"{name_prefix}_Root", None)
    bpy.context.scene.collection.objects.link(root)

    bone_map: dict[str, bpy.types.Object] = {}
    bones = g.get("bones", [])

    # Pass 1: create bone empties
    for b in bones:
        bname = b["name"]
        empty = bpy.data.objects.new(f"{name_prefix}_{bname}", None)
        bpy.context.scene.collection.objects.link(empty)
        piv = geo_px_to_bl(b.get("pivot", [0, 0, 0]))
        empty.matrix_world = Matrix.Translation(piv) @ geckolib_rot_matrix(b.get("rotation", [0, 0, 0]))
        bone_map[bname] = empty

    # Pass 2: build cubes in local bone space
    face_defs = {
        "north": ((0, 3, 2, 1),),
        "south": ((4, 5, 6, 7),),
        "west": ((4, 0, 1, 5),),
        "east": ((1, 2, 6, 5),),
        "up": ((3, 7, 6, 2),),
        "down": ((4, 7, 3, 0),),
    }

    for b in bones:
        bname = b["name"]
        parent_name = b.get("parent")
        piv_px = b.get("pivot", [0, 0, 0])
        cubes = b.get("cubes", [])
        if not cubes:
            continue

        bm = bmesh.new()
        uv_layer = bm.loops.layers.uv.new("UVMap")
        for c in cubes:
            ox, oy, oz = c["origin"]
            sx, sy, sz = c["size"]
            infl = float(c.get("inflate", 0.0))
            x0, x1 = (ox - infl), (ox + sx + infl)
            y0, y1 = (oy - infl), (oy + sy + infl)
            z0, z1 = (oz - infl), (oz + sz + infl)

            corners_px = [
                (x0, y0, z0),
                (x1, y0, z0),
                (x1, y1, z0),
                (x0, y1, z0),
                (x0, y0, z1),
                (x1, y0, z1),
                (x1, y1, z1),
                (x0, y1, z1),
            ]
            # Transform into GeckoLib pixel-relative coords before converting to Blender meters
            c_rot = c.get("rotation")
            c_piv = c.get("pivot", piv_px)
            mat_cube = Matrix.Identity(4)
            if c_rot:
                cp = Vector(c_piv)
                mat_cube = Matrix.Translation(cp) @ geckolib_rot_matrix(c_rot) @ Matrix.Translation(-cp)

            verts = []
            for p in corners_px:
                vp = mat_cube @ Vector(p)
                local_bl = geo_px_to_bl(vp - Vector(piv_px))
                verts.append(bm.verts.new(local_bl))

            uv_spec = c.get("uv", {})
            if isinstance(uv_spec, dict):
                # Per-face UV mode (Bedrock / BaseNexus v5+ standard)
                quads = {
                    "north": (verts[3], verts[2], verts[1], verts[0]),
                    "south": (verts[6], verts[7], verts[4], verts[5]),
                    "west": (verts[7], verts[3], verts[0], verts[4]),
                    "east": (verts[2], verts[6], verts[5], verts[1]),
                    "up": (verts[7], verts[6], verts[2], verts[3]),
                    "down": (verts[0], verts[1], verts[5], verts[4]),
                }
                for fname, fverts in quads.items():
                    fuv = uv_spec.get(fname)
                    if not fuv:
                        continue
                    try:
                        face = bm.faces.new(fverts)
                    except ValueError:
                        continue
                    u0, v0 = fuv["uv"]
                    us, vs = fuv["uv_size"]
                    # Flip V for Blender bottom-left UV origin
                    ua, ub = u0 / tex_w, (u0 + us) / tex_w
                    va, vb = 1.0 - v0 / tex_h, 1.0 - (v0 + vs) / tex_h
                    coords = [(ua, va), (ub, va), (ub, vb), (ua, vb)]
                    for loop, uv in zip(face.loops, coords):
                        loop[uv_layer].uv = uv
            else:
                # Fallback box-UV mode
                bmesh.ops.create_cube(bm, size=0.0)  # no-op placeholder

        mesh = bpy.data.meshes.new(f"{name_prefix}_{bname}_Mesh")
        bm.to_mesh(mesh)
        bm.free()
        mesh.materials.append(mat)
        obj = bpy.data.objects.new(f"{name_prefix}_{bname}_Obj", mesh)
        bpy.context.scene.collection.objects.link(obj)
        obj.parent = bone_map[bname]

        if parent_name and parent_name in bone_map:
            bone_map[bname].parent = bone_map[parent_name]
        else:
            bone_map[bname].parent = root

    return root


def configure_scene(width: int, height: int, samples: int, fps: int, device_pref: str) -> str:
    bpy.ops.wm.read_factory_settings(use_empty=True)
    scene = bpy.context.scene
    scene.render.engine = "CYCLES"
    scene.cycles.samples = samples
    scene.cycles.use_adaptive_sampling = True
    scene.cycles.adaptive_threshold = 0.02
    scene.cycles.max_bounces = 6
    scene.cycles.use_denoising = True
    try:
        scene.cycles.denoiser = "OPENIMAGEDENOISE"
    except Exception:
        scene.cycles.use_denoising = False

    backend = "CPU"
    prefs = bpy.context.preferences.addons["cycles"].preferences
    order = ["OPTIX", "CUDA"] if device_pref == "AUTO" else ([device_pref] if device_pref != "CPU" else [])
    for b in order:
        try:
            prefs.compute_device_type = b
            (prefs.refresh_devices if hasattr(prefs, "refresh_devices") else prefs.get_devices)()
            if any(d.type == b for d in prefs.devices):
                for d in prefs.devices:
                    d.use = d.type == b
                scene.cycles.device = "GPU"
                backend = b
                break
        except Exception:
            continue
    if backend == "CPU":
        scene.cycles.device = "CPU"

    scene.render.resolution_x = width
    scene.render.resolution_y = height
    scene.render.fps = fps
    scene.render.film_transparent = False
    scene.render.image_settings.file_format = "PNG"
    scene.render.image_settings.color_mode = "RGB"

    try:
        scene.view_settings.view_transform = "AgX"
        scene.view_settings.look = "AgX - Punchy"
    except Exception:
        scene.view_settings.view_transform = "Filmic"
    scene.view_settings.exposure = 0.0

    # Moody dark studio stage
    world = bpy.data.worlds.new("ShowcaseWorld")
    scene.world = world
    if bpy.app.version < (5, 0):
        world.use_nodes = True
    bg = world.node_tree.nodes.get("Background")
    if bg:
        bg.inputs["Color"].default_value = (0.025, 0.038, 0.058, 1.0)
        bg.inputs["Strength"].default_value = 0.75

    # Matte dark studio pedestal floor
    bm = bmesh.new()
    bmesh.ops.create_circle(bm, cap_ends=True, radius=18.0, segments=48)
    fm = bpy.data.meshes.new("Floor")
    bm.to_mesh(fm)
    bm.free()
    floor = bpy.data.objects.new("Floor", fm)
    scene.collection.objects.link(floor)
    fmat = bpy.data.materials.new("FloorMat")
    if bpy.app.version < (5, 0):
        fmat.use_nodes = True
    bsdf = fmat.node_tree.nodes.get("Principled BSDF")
    if bsdf:
        bsdf.inputs["Base Color"].default_value = (0.04, 0.055, 0.08, 1.0)
        bsdf.inputs["Roughness"].default_value = 0.42
        bsdf.inputs["Metallic"].default_value = 0.35
    floor.data.materials.append(fmat)

    def add_area(name: str, loc, energy: float, size: float, color):
        ld = bpy.data.lights.new(name, type="AREA")
        ld.energy = energy
        ld.size = size
        ld.color = color
        lo = bpy.data.objects.new(name, ld)
        lo.location = loc
        lo.rotation_euler = (Vector((0, 0, 2.2)) - Vector(loc)).to_track_quat("-Z", "Y").to_euler()
        scene.collection.objects.link(lo)

    add_area("Key", (7.5, -8.0, 9.0), 1200.0, 5.5, (1.0, 0.96, 0.90))
    add_area("Fill", (-8.5, -5.5, 4.5), 550.0, 6.5, (0.62, 0.84, 1.0))
    add_area("Rim", (-3.5, 9.0, 7.5), 900.0, 4.8, (0.28, 0.92, 1.0))

    cam_d = bpy.data.cameras.new("Cam")
    cam_d.lens = 50.0
    cam = bpy.data.objects.new("Cam", cam_d)
    scene.collection.objects.link(cam)
    scene.camera = cam
    return backend


def aim_camera(cam: bpy.types.Object, angle_rad: float, radius: float = 9.5, height: float = 4.6, target_z: float = 2.1) -> None:
    loc = Vector((math.cos(angle_rad) * radius, math.sin(angle_rad) * radius, height))
    tgt = Vector((0.0, 0.0, target_z))
    cam.location = loc
    cam.rotation_euler = (tgt - loc).to_track_quat("-Z", "Y").to_euler()


def encode_media(frames_dir: Path, out_prefix: Path, fps: int) -> None:
    ffmpeg = shutil.which("ffmpeg")
    if not ffmpeg:
        print("[Showcase] WARNING: ffmpeg not found; PNG frames saved in", frames_dir)
        return
    pattern = str(frames_dir / "frame_%04d.png")
    mp4 = Path(f"{out_prefix}.mp4")
    gif = Path(f"{out_prefix}.gif")
    subprocess.run(
        [
            ffmpeg, "-y", "-hide_banner", "-loglevel", "warning",
            "-framerate", str(fps), "-i", pattern,
            "-c:v", "libx264", "-pix_fmt", "yuv420p", "-crf", "18", "-preset", "medium",
            str(mp4),
        ],
        check=True,
    )
    subprocess.run(
        [
            ffmpeg, "-y", "-hide_banner", "-loglevel", "warning",
            "-framerate", str(fps), "-i", pattern,
            "-vf", "scale=720:-1:flags=lanczos,split[s0][s1];[s0]palettegen=max_colors=128[p];[s1][p]paletteuse=dither=bayer",
            str(gif),
        ],
        check=True,
    )
    print(f"[Showcase] Encoded MP4: {mp4} ({mp4.stat().st_size}B)")
    print(f"[Showcase] Encoded GIF: {gif} ({gif.stat().st_size}B)")


def main() -> None:
    args = parse_args()
    out_prefix = Path(args.out_prefix)
    frames_dir = out_prefix.parent / f"{out_prefix.name}_frames"
    frames_dir.mkdir(parents=True, exist_ok=True)

    backend = configure_scene(args.width, args.height, args.samples, args.fps, args.device)
    scene = bpy.context.scene
    cam = scene.camera
    t0 = time.time()
    print(f"[Showcase] Blender {bpy.app.version_string} | Backend={backend} | Mode={args.mode} | {args.width}x{args.height} @ {args.samples} spp")

    if args.mode == "turntable":
        if not args.geo or not args.tex:
            raise SystemExit("--geo and --tex required for turntable mode")
        mat = build_gecko_material("ModelMat", Path(args.tex), Path(args.glow) if args.glow else None, args.emit_strength)
        load_bedrock_geo(Path(args.geo), mat, "Model")
        for f in range(args.frames):
            ang = -math.pi * 0.5 + (f / args.frames) * 2.0 * math.pi
            aim_camera(cam, ang)
            scene.render.filepath = str(frames_dir / f"frame_{f:04d}.png")
            bpy.ops.render.render(write_still=True)
    else:
        geo_dir = Path(args.geo_dir)
        tex_dir = Path(args.tex_dir)
        stages = [geo_dir / f"infected_core_t{t}.geo.json" for t in range(6)]
        frame_idx = 0
        total = 6 * args.frames_per_stage
        for tier, gp in enumerate(stages):
            if not gp.is_file():
                continue
            tp = tex_dir / f"infected_core_t{tier}.png"
            glp = tex_dir / f"infected_core_t{tier}_glowmask.png"
            mat = build_gecko_material(f"InfT{tier}", tp, glp if glp.is_file() else None, args.emit_strength)
            root = load_bedrock_geo(gp, mat, f"InfT{tier}")
            for _ in range(args.frames_per_stage):
                ang = -math.pi * 0.5 + (frame_idx / max(1, total)) * 2.0 * math.pi
                aim_camera(cam, ang, radius=10.2, height=4.4, target_z=2.0)
                scene.render.filepath = str(frames_dir / f"frame_{frame_idx:04d}.png")
                bpy.ops.render.render(write_still=True)
                frame_idx += 1
            # Remove stage hierarchy before next tier
            for o in list(bpy.data.objects):
                if o.name.startswith(f"InfT{tier}_"):
                    bpy.data.objects.remove(o, do_unlink=True)

    encode_media(frames_dir, out_prefix, args.fps)
    if not args.keep_frames:
        shutil.rmtree(frames_dir, ignore_errors=True)
    print(f"[Showcase] DONE in {time.time() - t0:.1f}s")


if __name__ == "__main__":
    main()
