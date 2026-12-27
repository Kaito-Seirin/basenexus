"""
Renders a crisp Blender Cycles CUDA verification contact sheet of:
  - Row 1: 4 sample 3D Module Cartridges (incl. fixed module_auto_destruct)
  - Row 2: All 7 Upgraders (T1 -> T5 escalation + core_reconstructor + kinetic_expander_card)
  - Row 3: All 4 Drone Core Gyro-Spheres
  - Row 4: Gadgets A (emp_disruptor, jtac_designator, cryo_charge, bio_containment_capsule, bio_filter_mask)
  - Row 5: Gadgets B (emergency_spark_capacitor, lore_data_pad, pda_blueprint, nexus_relic_key, core_memory_seed)
  - Row 6: Actual MC 1.21.1 First-Person Hold Angle Verification
           (nexus_pda OLD [0,45,0] vs NEW [-14,162,0], hacking_device NEW, thermal_cutter NEW [6,-12,0])

Reads the ACTUAL exported models/item/*.json & geo/item/*.geo.json files!

Run:
  "C:/Program Files/Blender Foundation/Blender 5.3/blender.exe" --background --python scratch/v8_all_3d_items/render_contact_sheet.py
"""

from __future__ import annotations

import json
import math
import os
import sys

import bpy
import numpy as np
from mathutils import Euler, Matrix, Vector

SCRIPT_DIR = os.path.dirname(os.path.abspath(__file__))
REPO_ROOT = os.path.abspath(os.path.join(SCRIPT_DIR, "..", ".."))
ASSETS = os.path.join(REPO_ROOT, "src", "main", "resources", "assets", "basenexus")
MODELS_DIR = os.path.join(ASSETS, "models", "item")
GEO_DIR = os.path.join(ASSETS, "geo", "item")
TEX_ROOT = os.path.join(REPO_ROOT, "src", "main", "resources", "assets")
OUT_PATH = r"C:\Users\drago\.gemini\antigravity\brain\c559cf28-0d3b-491b-82c4-5b78beec37a3\all_3d_items_contact_sheet.png"

# Minimal crisp 5x7 uppercase bitmap font for clean label strips (no external PIL/font needed!)
FONT = {
    "A": ["01110","10001","10001","11111","10001","10001","10001"],
    "B": ["11110","10001","10001","11110","10001","10001","11110"],
    "C": ["01111","10000","10000","10000","10000","10000","01111"],
    "D": ["11110","10001","10001","10001","10001","10001","11110"],
    "E": ["11111","10000","10000","11110","10000","10000","11111"],
    "F": ["11111","10000","10000","11110","10000","10000","10000"],
    "G": ["01111","10000","10000","10111","10001","10001","01110"],
    "H": ["10001","10001","10001","11111","10001","10001","10001"],
    "I": ["11111","00100","00100","00100","00100","00100","11111"],
    "J": ["00111","00010","00010","00010","10010","10010","01100"],
    "K": ["10001","10010","10100","11000","10100","10010","10001"],
    "L": ["10000","10000","10000","10000","10000","10000","11111"],
    "M": ["10001","11011","10101","10101","10001","10001","10001"],
    "N": ["10001","11001","10101","10011","10001","10001","10001"],
    "O": ["01110","10001","10001","10001","10001","10001","01110"],
    "P": ["11110","10001","10001","11110","10000","10000","10000"],
    "Q": ["01110","10001","10001","10001","10101","10010","01101"],
    "R": ["11110","10001","10001","11110","10100","10010","10001"],
    "S": ["01111","10000","10000","01110","00001","00001","11110"],
    "T": ["11111","00100","00100","00100","00100","00100","00100"],
    "U": ["10001","10001","10001","10001","10001","10001","01110"],
    "V": ["10001","10001","10001","10001","10001","01010","00100"],
    "W": ["10001","10001","10001","10101","10101","11011","10001"],
    "X": ["10001","10001","01010","00100","01010","10001","10001"],
    "Y": ["10001","10001","01010","00100","00100","00100","00100"],
    "Z": ["11111","00001","00010","00100","01000","10000","11111"],
    "0": ["01110","10011","10101","10101","11001","10001","01110"],
    "1": ["00100","01100","00100","00100","00100","00100","01110"],
    "2": ["01110","10001","00001","00110","01000","10000","11111"],
    "3": ["11110","00001","00001","01110","00001","00001","11110"],
    "4": ["00010","00110","01010","10010","11111","00010","00010"],
    "5": ["11111","10000","10000","11110","00001","00001","11110"],
    "6": ["01110","10000","10000","11110","10001","10001","01110"],
    "7": ["11111","00001","00010","00100","01000","01000","01000"],
    "8": ["01110","10001","10001","01110","10001","10001","01110"],
    "9": ["01110","10001","10001","01111","00001","00001","01110"],
    "-": ["00000","00000","00000","11111","00000","00000","00000"],
    "_": ["00000","00000","00000","00000","00000","00000","11111"],
    " ": ["00000","00000","00000","00000","00000","00000","00000"],
    "[": ["01110","01000","01000","01000","01000","01000","01110"],
    "]": ["01110","00010","00010","00010","00010","00010","01110"],
    ",": ["00000","00000","00000","00000","00100","00100","01000"],
    ">": ["10000","01000","00100","00010","00100","01000","10000"],
    ".": ["00000","00000","00000","00000","00000","01100","01100"],
    ":": ["00000","01100","01100","00000","01100","01100","00000"],
    "(": ["00010","00100","01000","01000","01000","00100","00010"],
    ")": ["01000","00100","00010","00010","00010","00100","01000"],
    "/": ["00001","00010","00010","00100","01000","01000","10000"],
    "+": ["00000","00100","00100","11111","00100","00100","00000"],
}


def draw_text(img: np.ndarray, text: str, x0: int, y0: int, color=(0.88, 0.94, 0.98), scale: int = 2) -> None:
    h, w, _ = img.shape
    cx = x0
    for ch in text.upper():
        pat = FONT.get(ch, FONT[" "])
        for ry, row in enumerate(pat):
            for rx, bit in enumerate(row):
                if bit == "1":
                    py0 = y0 + ry * scale
                    px0 = cx + rx * scale
                    py1 = min(h, py0 + scale)
                    px1 = min(w, px0 + scale)
                    if py0 >= 0 and px0 >= 0 and py0 < h and px0 < w:
                        img[py0:py1, px0:px1, :3] = color
        cx += 6 * scale


def clear_scene() -> None:
    bpy.ops.wm.read_factory_settings(use_empty=True)


def configure_cycles(w: int, h: int, samples: int = 28) -> None:
    scene = bpy.context.scene
    scene.render.engine = "CYCLES"
    scene.cycles.device = "GPU"
    prefs = bpy.context.preferences.addons["cycles"].preferences
    prefs.compute_device_type = "CUDA"
    prefs.get_devices()
    found = False
    for dev in prefs.devices:
        if dev.type == "CUDA":
            dev.use = True
            found = True
    if not found:
        scene.cycles.device = "CPU"
    scene.cycles.samples = samples
    scene.cycles.use_denoising = False
    scene.render.resolution_x = w
    scene.render.resolution_y = h
    scene.render.resolution_percentage = 100
    scene.render.image_settings.file_format = "PNG"
    scene.render.image_settings.color_mode = "RGBA"
    scene.view_settings.view_transform = "Standard"
    scene.view_settings.exposure = 0.25

    world = bpy.data.worlds.new("w")
    scene.world = world
    world.use_nodes = True
    bg = world.node_tree.nodes["Background"]
    bg.inputs["Color"].default_value = (0.045, 0.062, 0.085, 1.0)
    bg.inputs["Strength"].default_value = 0.85


def add_studio_lights(center=(0, 0, 0), dist=32.0) -> None:
    def add_area(name, loc, power, size, color):
        ld = bpy.data.lights.new(name, "AREA")
        ld.energy = power
        ld.size = size
        ld.color = color
        lo = bpy.data.objects.new(name, ld)
        bpy.context.collection.objects.link(lo)
        lo.location = (center[0] + loc[0], center[1] + loc[1], center[2] + loc[2])
        d = Vector(center) - lo.location
        lo.rotation_euler = d.to_track_quat("-Z", "Y").to_euler()

    add_area("key",  (-dist * 0.65, dist * 0.85, dist * 0.80), 4200.0, 18.0, (1.0, 0.96, 0.92))
    add_area("fill", (dist * 0.85,  dist * 0.35, dist * 0.25), 1600.0, 22.0, (0.72, 0.88, 1.0))
    add_area("rim",  (0.0,         -dist * 0.85, dist * 0.65), 2600.0, 16.0, (0.55, 0.85, 1.0))


def load_mc_material(tex_ref: str, emissive: bool = False) -> bpy.types.Material:
    key = f"mat_{tex_ref}_{'em' if emissive else 'lit'}"
    if key in bpy.data.materials:
        return bpy.data.materials[key]
    ns, p = tex_ref.split(":", 1)
    fpath = os.path.join(TEX_ROOT, ns, "textures", p + ".png")
    mat = bpy.data.materials.new(key)
    mat.use_nodes = True
    nt = mat.node_tree
    nt.nodes.clear()
    out = nt.nodes.new("ShaderNodeOutputMaterial")
    bsdf = nt.nodes.new("ShaderNodeBsdfPrincipled")
    bsdf.inputs["Roughness"].default_value = 0.42
    bsdf.inputs["Metallic"].default_value = 0.22
    img_node = nt.nodes.new("ShaderNodeTexImage")
    img_node.image = bpy.data.images.load(fpath, check_existing=True)
    img_node.interpolation = "Closest"
    nt.links.new(img_node.outputs["Color"], bsdf.inputs["Base Color"])
    if emissive:
        nt.links.new(img_node.outputs["Color"], bsdf.inputs["Emission Color"])
        bsdf.inputs["Emission Strength"].default_value = 1.15
    nt.links.new(bsdf.outputs["BSDF"], out.inputs["Surface"])
    return mat


def mc_to_bl(p):
    """MC (X right, Y up, Z south/toward player) -> Blender (X right, Y=-Z forward away? No: -Z MC = +Y Blender!)."""
    return Vector((float(p[0]), -float(p[2]), float(p[1])))


def build_json_model_object(model_name: str, center_at_zero: bool = True) -> bpy.types.Object:
    d = json.load(open(os.path.join(MODELS_DIR, model_name + ".json"), encoding="utf-8"))
    tex_map = d["textures"]
    parent = bpy.data.objects.new(model_name, None)
    bpy.context.collection.objects.link(parent)

    for idx, el in enumerate(d["elements"]):
        f, t = el["from"], el["to"]
        sx, sy, sz = t[0] - f[0], t[1] - f[1], t[2] - f[2]
        cx, cy, cz = (f[0] + t[0]) * 0.5, (f[1] + t[1]) * 0.5, (f[2] + t[2]) * 0.5
        if center_at_zero:
            cx -= 8.0; cy -= 8.0; cz -= 8.0

        # Build exact 6-face mesh in MC space, then map vertices to Blender space
        hx, hy, hz = sx * 0.5, sy * 0.5, sz * 0.5
        # Local corners around (cx, cy, cz) in MC coords
        # Faces in MC: north(-Z), south(+Z), east(+X), west(-X), up(+Y), down(-Y)
        face_defs = {
            "north": [(-hx,-hy,-hz), ( hx,-hy,-hz), ( hx, hy,-hz), (-hx, hy,-hz)],  # normal -Z
            "south": [( hx,-hy, hz), (-hx,-hy, hz), (-hx, hy, hz), ( hx, hy, hz)],  # normal +Z
            "east":  [( hx,-hy,-hz), ( hx,-hy, hz), ( hx, hy, hz), ( hx, hy,-hz)],  # normal +X
            "west":  [(-hx,-hy, hz), (-hx,-hy,-hz), (-hx, hy,-hz), (-hx, hy, hz)],  # normal -X
            "up":    [(-hx, hy,-hz), ( hx, hy,-hz), ( hx, hy, hz), (-hx, hy, hz)],  # normal +Y
            "down":  [(-hx,-hy, hz), ( hx,-hy, hz), ( hx,-hy,-hz), (-hx,-hy,-hz)],  # normal -Y
        }

        emissive_el = (el.get("shade") is False)
        rot = el.get("rotation")
        if rot:
            axis = rot["axis"]
            ang = math.radians(rot["angle"])
            ox, oy, oz = rot["origin"]
            if center_at_zero:
                ox -= 8.0; oy -= 8.0; oz -= 8.0
            piv_mc = Vector((ox, oy, oz))
            if axis == "x":
                rmat = Matrix.Rotation(ang, 3, "X")
            elif axis == "y":
                rmat = Matrix.Rotation(ang, 3, "Y")
            else:
                rmat = Matrix.Rotation(ang, 3, "Z")
        else:
            piv_mc = Vector((0, 0, 0))
            rmat = None

        verts = []
        faces = []
        uvs = []
        mats = []
        mat_idx_map = {}

        for fn, fcorners in face_defs.items():
            finfo = el["faces"].get(fn)
            if not finfo:
                continue
            tkey = finfo["texture"][1:]
            tref = tex_map[tkey]
            # Unlit emissive glow for unshaded faceplates / LEDs
            m = load_mc_material(tref, emissive=emissive_el)
            if m.name not in mat_idx_map:
                mat_idx_map[m.name] = len(mats)
                mats.append(m)
            base_v = len(verts)
            for lx, ly, lz in fcorners:
                p_mc = Vector((cx + lx, cy + ly, cz + lz))
                if rmat is not None:
                    p_mc = piv_mc + rmat @ (p_mc - piv_mc)
                verts.append(mc_to_bl(p_mc))
            faces.append((base_v, base_v + 1, base_v + 2, base_v + 3))
            u0, v0, u1, v1 = finfo["uv"]
            # MC UV: v=0 top -> Blender UV: v=1 top!
            uvs.append([
                (u0 / 16.0, 1.0 - v1 / 16.0),
                (u1 / 16.0, 1.0 - v1 / 16.0),
                (u1 / 16.0, 1.0 - v0 / 16.0),
                (u0 / 16.0, 1.0 - v0 / 16.0),
            ])

        mesh = bpy.data.meshes.new(f"{model_name}_{idx}")
        mesh.from_pydata(verts, [], faces)
        uv_layer = mesh.uv_layers.new(name="UVMap")
        for m in mats:
            mesh.materials.append(m)
        face_keys = [fn for fn in face_defs if fn in el["faces"]]
        for fi, poly in enumerate(mesh.polygons):
            tref = tex_map[el["faces"][face_keys[fi]]["texture"][1:]]
            mname = f"mat_{tref}_{'em' if emissive_el else 'lit'}"
            poly.material_index = mat_idx_map[mname]
            for li, lidx in enumerate(poly.loop_indices):
                uv_layer.data[lidx].uv = uvs[fi][li]
        mesh.update()
        obj = bpy.data.objects.new(f"{model_name}_{idx}", mesh)
        obj.parent = parent
        bpy.context.collection.objects.link(obj)
    return parent


def build_geo_item_object(name: str, glow_strength: float = 1.6) -> bpy.types.Object:
    """Loads actual GeckoLib .geo.json + textures/item/<name>_3d{,_glowmask}.png."""
    gpath = os.path.join(GEO_DIR, name + ".geo.json")
    tpath = os.path.join(ASSETS, "textures", "item", name + "_3d.png")
    gmpath = os.path.join(ASSETS, "textures", "item", name + "_3d_glowmask.png")
    g = json.load(open(gpath, encoding="utf-8"))["minecraft:geometry"][0]
    tw = g["description"]["texture_width"]
    th = g["description"]["texture_height"]

    mat = bpy.data.materials.new(f"geo_{name}")
    mat.use_nodes = True
    nt = mat.node_tree
    nt.nodes.clear()
    out = nt.nodes.new("ShaderNodeOutputMaterial")
    bsdf = nt.nodes.new("ShaderNodeBsdfPrincipled")
    bsdf.inputs["Roughness"].default_value = 0.45
    bsdf.inputs["Metallic"].default_value = 0.25
    ti = nt.nodes.new("ShaderNodeTexImage")
    ti.image = bpy.data.images.load(tpath, check_existing=True)
    ti.interpolation = "Closest"
    nt.links.new(ti.outputs["Color"], bsdf.inputs["Base Color"])
    if os.path.isfile(gmpath):
        gi = nt.nodes.new("ShaderNodeTexImage")
        gi.image = bpy.data.images.load(gmpath, check_existing=True)
        gi.interpolation = "Closest"
        nt.links.new(gi.outputs["Color"], bsdf.inputs["Emission Color"])
        bsdf.inputs["Emission Strength"].default_value = glow_strength
    nt.links.new(bsdf.outputs["BSDF"], out.inputs["Surface"])

    # GeckoLib rot law: R = Rz(-rz) @ Ry(+ry) @ Rx(-rx) around pivot in MC/Bedrock space
    def grots(rx, ry, rz):
        return Matrix.Rotation(math.radians(-rz), 3, "Z") @ Matrix.Rotation(math.radians(ry), 3, "Y") @ Matrix.Rotation(math.radians(-rx), 3, "X")

    verts, faces, uv_lists = [], [], []
    # Build bone chain matrices (all static idle rest pose)
    bmap = {b["name"]: b for b in g["bones"]}

    def bone_xform(bname):
        chain = []
        cur = bname
        while cur:
            b = bmap[cur]
            chain.append(b)
            cur = b.get("parent")
        chain.reverse()
        mats = []
        for b in chain:
            piv = Vector(b.get("pivot", [0, 0, 0]))
            r = b.get("rotation", [0, 0, 0])
            mats.append((piv, grots(r[0], r[1], r[2])))
        return mats

    def apply_chain(pt: Vector, mats):
        p = pt.copy()
        for piv, r in reversed(mats):
            p = piv + r @ (p - piv)
        return p

    for b in g["bones"]:
        bmats = bone_xform(b["name"])
        for c in b.get("cubes", []):
            ox, oy, oz = c["origin"]
            sx, sy, sz = c["size"]
            inf = c.get("inflate", 0.0)
            x0, y0, z0 = ox - inf, oy - inf, oz - inf
            x1, y1, z1 = ox + sx + inf, oy + sy + inf, oz + sz + inf
            cpiv = Vector(c.get("pivot", [ox + sx*0.5, oy + sy*0.5, oz + sz*0.5]))
            cr = c.get("rotation")
            crm = grots(cr[0], cr[1], cr[2]) if cr else None

            corners = {
                "north": [(x0,y0,z0), (x1,y0,z0), (x1,y1,z0), (x0,y1,z0)],
                "south": [(x1,y0,z1), (x0,y0,z1), (x0,y1,z1), (x1,y1,z1)],
                "east":  [(x1,y0,z0), (x1,y0,z1), (x1,y1,z1), (x1,y1,z0)],
                "west":  [(x0,y0,z1), (x0,y0,z0), (x0,y1,z0), (x0,y1,z1)],
                "up":    [(x0,y1,z0), (x1,y1,z0), (x1,y1,z1), (x0,y1,z1)],
                "down":  [(x0,y0,z1), (x1,y0,z1), (x1,y0,z0), (x0,y0,z0)],
            }
            uv_obj = c.get("uv", {})
            for fn, pts in corners.items():
                fi = uv_obj.get(fn)
                if not fi:
                    continue
                u, v = fi["uv"]
                us, vs = fi["uv_size"]
                bv = len(verts)
                for px, py, pz in pts:
                    p = Vector((px, py, pz))
                    if crm is not None:
                        p = cpiv + crm @ (p - cpiv)
                    p = apply_chain(p, bmats)
                    # Center model around (0, 8, 0) in MC space
                    verts.append(mc_to_bl((p.x, p.y - 8.0, p.z)))
                faces.append((bv, bv+1, bv+2, bv+3))
                u0, u1 = u / tw, (u + us) / tw
                v0, v1 = 1.0 - (v + vs) / th, 1.0 - v / th
                uv_lists.append([(u0, v0), (u1, v0), (u1, v1), (u0, v1)])

    mesh = bpy.data.meshes.new(name)
    mesh.from_pydata(verts, [], faces)
    mesh.materials.append(mat)
    uvl = mesh.uv_layers.new(name="UVMap")
    for fi, poly in enumerate(mesh.polygons):
        for li, lidx in enumerate(poly.loop_indices):
            uvl.data[lidx].uv = uv_lists[fi][li]
    mesh.update()
    obj = bpy.data.objects.new(name, mesh)
    bpy.context.collection.objects.link(obj)
    return obj


def render_tile(obj_fn, out_file: str, w: int, h: int, cam_loc, cam_target=(0, 0, 0), lens=48.0, samples=28) -> np.ndarray:
    clear_scene()
    configure_cycles(w, h, samples=samples)
    add_studio_lights(center=cam_target, dist=28.0)
    obj_fn()
    cam_d = bpy.data.cameras.new("cam")
    cam_d.lens = lens
    cam_o = bpy.data.objects.new("cam", cam_d)
    bpy.context.collection.objects.link(cam_o)
    cam_o.location = cam_loc
    d = Vector(cam_target) - cam_o.location
    cam_o.rotation_euler = d.to_track_quat("-Z", "Y").to_euler()
    bpy.context.scene.camera = cam_o
    bpy.context.scene.render.filepath = out_file
    bpy.ops.render.render(write_still=True)
    img = bpy.data.images.load(out_file, check_existing=False)
    arr = np.flipud(np.array(img.pixels[:], dtype=np.float32).reshape(h, w, 4)).copy()
    bpy.data.images.remove(img)
    return arr


def render_fp_hold_tile(geo_name: str, rot_xyz_deg, tr_json, sc, label: str, out_file: str, w: int, h: int, samples=28) -> np.ndarray:
    """
    Simulates EXACT Minecraft 1.21.1 ItemInHandRenderer FIRST_PERSON_RIGHT_HAND:
      - Camera at MC (0, 0, 0) looking down -Z (Blender +Y!)
      - Right hand base offset at MC (+0.56, -0.52, -0.72) blocks (= *16 px)
      - ItemTransform.apply: translate(tr), mulPose(rotationXYZ(rx,ry,rz)), scale(sc)
    """
    clear_scene()
    configure_cycles(w, h, samples=samples)
    # Soft FPS ambient + player headlamp
    ld = bpy.data.lights.new("headlamp", "AREA")
    ld.energy = 1100.0
    ld.size = 16.0
    ld.color = (1.0, 0.98, 0.95)
    lo = bpy.data.objects.new("headlamp", ld)
    bpy.context.collection.objects.link(lo)
    lo.location = (2.0, -8.0, 6.0)
    lo.rotation_euler = (Vector((6.0, 12.0, -4.0)) - lo.location).to_track_quat("-Z", "Y").to_euler()
    add_studio_lights(center=(6.0, 12.0, -4.0), dist=24.0)

    obj = build_geo_item_object(geo_name)
    # Convert vertices into MC space, apply MC JOML rotationXYZ(rx,ry,rz) * scale + translate + hand offset, back to Blender!
    rx, ry, rz = [math.radians(a) for a in rot_xyz_deg]
    # JOML rotationXYZ = Rx * Ry * Rz
    rmat = Matrix.Rotation(rx, 3, "X") @ Matrix.Rotation(ry, 3, "Y") @ Matrix.Rotation(rz, 3, "Z")
    hand_mc = Vector((0.56 * 16.0, -0.52 * 16.0, -0.72 * 16.0))
    tr_mc = Vector(tr_json)
    mesh = obj.data
    for v in mesh.vertices:
        # Blender -> MC: x=bx, y=bz, z=-by
        p_mc = Vector((v.co.x, v.co.z, -v.co.y))
        p_mc = hand_mc + tr_mc + rmat @ (p_mc * sc)
        v.co = mc_to_bl(p_mc)
    mesh.update()

    # Crosshair guide subtle dot in camera center (rendered directly into image after)
    cam_d = bpy.data.cameras.new("cam")
    # MC FOV = 70 deg vertical -> horizontal FOV for tile aspect w/h:
    cam_d.lens_unit = "FOV"
    vfov = math.radians(70.0)
    cam_d.angle = 2.0 * math.atan(math.tan(vfov * 0.5) * (w / h))
    cam_o = bpy.data.objects.new("cam", cam_d)
    bpy.context.collection.objects.link(cam_o)
    cam_o.location = (0.0, 0.0, 0.0)
    cam_o.rotation_euler = Vector((0.0, 1.0, 0.0)).to_track_quat("-Z", "Y").to_euler()
    bpy.context.scene.camera = cam_o
    bpy.context.scene.render.filepath = out_file
    bpy.ops.render.render(write_still=True)
    img = bpy.data.images.load(out_file, check_existing=False)
    arr = np.flipud(np.array(img.pixels[:], dtype=np.float32).reshape(h, w, 4)).copy()
    bpy.data.images.remove(img)
    # Draw crisp MC-style crosshair at center
    cy, cx = h // 2, w // 2
    arr[cy-1:cy+1, cx-7:cx+7, :3] = (0.95, 0.98, 1.0)
    arr[cy-7:cy+7, cx-1:cx+1, :3] = (0.95, 0.98, 1.0)
    return arr


def main() -> None:
    tmp_dir = os.path.join(SCRIPT_DIR, "tiles")
    os.makedirs(tmp_dir, exist_ok=True)
    os.makedirs(os.path.dirname(OUT_PATH), exist_ok=True)

    # Row specs: list of (section_title, [(label, render_fn), ...])
    def jtile(name, loc=(11.5, 19.0, 8.5), lens=44.0):
        return lambda: build_json_model_object(name)

    rows_data = [
        ("ROW 1: 3D MODULE CARTRIDGES (14 CONVERTED, OPAQUE FACEPLATES + GOLD CONTACTS)", [
            ("MODULE_ENERGY",        "module_energy",        (14.0, 29.0, 10.5)),
            ("MODULE_OVERDRIVE",     "module_overdrive",     (14.0, 29.0, 10.5)),
            ("AUTO_DESTRUCT [FIX]",  "module_auto_destruct", (14.0, 29.0, 10.5)),
            ("MODULE_NANOREPAIR",    "module_nanorepair",    (14.0, 29.0, 10.5)),
        ]),
        ("ROW 2: UPGRADERS T1 -> T5 ESCALATION + RECONSTRUCTOR + EXPANDER CARD", [
            ("T1",       "core_upgrader_t1",      (13.5, 29.0, 10.0)),
            ("T2",       "core_upgrader_t2",      (13.5, 29.0, 10.0)),
            ("T3",       "core_upgrader_t3",      (14.5, 30.0, 10.5)),
            ("T4",       "core_upgrader_t4",      (15.0, 31.0, 11.0)),
            ("T5 APEX",  "core_upgrader_t5",      (16.0, 32.0, 12.0)),
            ("RECONSTR", "core_reconstructor",    (15.0, 31.0, 11.0)),
            ("KINETIC",  "kinetic_expander_card", (13.0, 30.0, 9.5)),
        ]),
        ("ROW 3: 4 DRONE CORE GYRO-SPHERES (CLOSED GIMBAL RINGS + GLOWING CORE)", [
            ("BUILDER",   "drone_core_builder",   (16.5, 26.5, 13.0)),
            ("EVACUATOR", "drone_core_evacuator", (16.5, 26.5, 13.0)),
            ("LOGISTICS", "drone_core_logistics", (16.5, 26.5, 13.0)),
            ("SCOUT",     "drone_core_scout",     (16.5, 26.5, 13.0)),
        ]),
        ("ROW 4: CONVERTED 3D GADGETS A", [
            ("EMP_DISRUPTOR",   "emp_disruptor",           (20.0, 20.0, 10.0)),
            ("JTAC_DESIGNATOR", "jtac_designator",         (19.0, 21.0, 10.0)),
            ("CRYO_CHARGE",     "cryo_charge",             (17.0, 27.0, 11.0)),
            ("BIO_CAPSULE",     "bio_containment_capsule", (17.0, 27.5, 11.0)),
            ("BIO_FILTER_MASK", "bio_filter_mask",         (16.5, 26.5, 11.0)),
        ]),
        ("ROW 5: CONVERTED 3D GADGETS B", [
            ("SPARK_CAPACITOR", "emergency_spark_capacitor", (17.5, 27.0, 12.0)),
            ("LORE_DATA_PAD",   "lore_data_pad",             (15.0, 29.0, 10.5)),
            ("PDA_BLUEPRINT",   "pda_blueprint",             (14.0, 30.0, 10.0)),
            ("NEXUS_RELIC_KEY", "nexus_relic_key",           (14.5, 31.0, 9.5)),
            ("CORE_MEM_SEED",   "core_memory_seed",          (16.5, 25.5, 12.5)),
        ]),
    ]

    canvas_w = 1920
    pad = 14
    hdr_h = 34
    lbl_h = 28
    row_tile_h = [260, 215, 260, 235, 235, 290]

    total_h = pad + sum(hdr_h + th + lbl_h + pad for th in row_tile_h)
    canvas = np.ones((total_h, canvas_w, 4), dtype=np.float32)
    canvas[:, :, :3] = (0.025, 0.036, 0.052)

    # Title banner
    y_cur = pad
    for ri, (title, items) in enumerate(rows_data):
        th = row_tile_h[ri]
        draw_text(canvas, title, pad, y_cur + 8, color=(0.45, 0.90, 1.0), scale=2)
        y_cur += hdr_h
        n = len(items)
        tw = (canvas_w - pad * (n + 1)) // n
        for ci, (lbl, mname, cloc) in enumerate(items):
            out_f = os.path.join(tmp_dir, f"r{ri}_c{ci}_{mname}.png")
            print(f"[render] {mname} ({tw}x{th})...")
            arr = render_tile(lambda mn=mname: build_json_model_object(mn), out_f, tw, th, cam_loc=cloc, samples=24)
            x0 = pad + ci * (tw + pad)
            canvas[y_cur:y_cur+th, x0:x0+tw] = arr
            # Subtle tile border
            canvas[y_cur:y_cur+2, x0:x0+tw, :3] = (0.16, 0.25, 0.34)
            canvas[y_cur+th-2:y_cur+th, x0:x0+tw, :3] = (0.16, 0.25, 0.34)
            draw_text(canvas, lbl, x0 + 6, y_cur + th + 6, color=(0.88, 0.94, 0.98), scale=2)
        y_cur += th + lbl_h + pad

    # Row 6: First-person exact Minecraft hold-angle comparison
    draw_text(canvas, "ROW 6: EXACT MC 1.21.1 FIRST-PERSON HOLD ANGLE CHECK (OLD VS NEW)", pad, y_cur + 8, color=(1.0, 0.80, 0.32), scale=2)
    y_cur += hdr_h
    th6 = row_tile_h[5]
    fp_specs = [
        ("PDA OLD [0,45,0] S=0.45",        "nexus_pda",        (0, 45, 0),    (0.0, 0.5, 0.0),   0.45),
        ("PDA NEW [-14,162,0] S=0.68",     "nexus_pda",        (-14, 162, 0), (-1.6, 3.8, 0.8),  0.68),
        ("HACK NEW [-14,162,0] S=0.66",    "hacking_device",   (-14, 162, 0), (-1.6, 3.5, 0.8),  0.66),
        ("LIQ NEW [-14,162,0] S=0.68",     "liquidation_code", (-14, 162, 0), (-1.6, 3.7, 0.8),  0.68),
        ("CUTTER NEW [4,-18,0] S=0.68",    "thermal_cutter",   (4, -18, 0),   (0.4, 4.4, -0.4),  0.68),
    ]
    tw6 = (canvas_w - pad * 6) // 5
    for ci, (lbl, gname, rxyz, tr, sc) in enumerate(fp_specs):
        out_f = os.path.join(tmp_dir, f"r5_c{ci}_{gname}.png")
        print(f"[render-fp] {lbl} ({tw6}x{th6})...")
        arr = render_fp_hold_tile(gname, rxyz, tr, sc, lbl, out_f, tw6, th6, samples=28)
        x0 = pad + ci * (tw6 + pad)
        canvas[y_cur:y_cur+th6, x0:x0+tw6] = arr
        border_col = (0.95, 0.32, 0.28) if "OLD" in lbl else (0.30, 0.90, 0.58)
        canvas[y_cur:y_cur+3, x0:x0+tw6, :3] = border_col
        canvas[y_cur+th6-3:y_cur+th6, x0:x0+tw6, :3] = border_col
        draw_text(canvas, lbl, x0 + 6, y_cur + th6 + 6, color=border_col if "OLD" in lbl else (0.85, 0.98, 0.90), scale=2)

    # Save final stitched sheet via Blender
    flipped = np.flipud(np.clip(canvas, 0.0, 1.0)).astype(np.float32)
    img = bpy.data.images.new("_sheet", width=canvas_w, height=total_h, alpha=True)
    img.colorspace_settings.name = "sRGB"
    img.pixels.foreach_set(flipped.ravel())
    img.filepath_raw = OUT_PATH
    img.file_format = "PNG"
    img.save()
    bpy.data.images.remove(img)
    print(f"[done] Saved contact sheet: {OUT_PATH} ({canvas_w}x{total_h})")


if __name__ == "__main__":
    main()
