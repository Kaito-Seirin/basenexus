import gzip
import io
import json
import struct
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
DATA = ROOT / "src" / "main" / "resources" / "data" / "basenexus"
STRUCT_DIR = DATA / "structure"
POOL_DIR = DATA / "worldgen" / "template_pool"
WG_STRUCT_DIR = DATA / "worldgen" / "structure"
WG_SET_DIR = DATA / "worldgen" / "structure_set"
LOOT_DIR = DATA / "loot_table" / "chests"

for d in (STRUCT_DIR, POOL_DIR, WG_STRUCT_DIR, WG_SET_DIR, LOOT_DIR):
    d.mkdir(parents=True, exist_ok=True)

# Minimal Big-Endian NBT Writer
TAG_END = 0
TAG_BYTE = 1
TAG_SHORT = 2
TAG_INT = 3
TAG_LONG = 4
TAG_FLOAT = 5
TAG_DOUBLE = 6
TAG_BYTE_ARRAY = 7
TAG_STRING = 8
TAG_LIST = 9
TAG_COMPOUND = 10


class NBTWriter:
    def __init__(self):
        self.buf = io.BytesIO()

    def write_str(self, s: str):
        b = s.encode("utf-8")
        self.buf.write(struct.pack(">H", len(b)))
        self.buf.write(b)

    def write_tag(self, tag_type: int, name: str | None, value):
        if name is not None:
            self.buf.write(struct.pack(">B", tag_type))
            self.write_str(name)
        if tag_type == TAG_BYTE:
            self.buf.write(struct.pack(">b", value))
        elif tag_type == TAG_SHORT:
            self.buf.write(struct.pack(">h", value))
        elif tag_type == TAG_INT:
            self.buf.write(struct.pack(">i", value))
        elif tag_type == TAG_LONG:
            self.buf.write(struct.pack(">q", value))
        elif tag_type == TAG_FLOAT:
            self.buf.write(struct.pack(">f", value))
        elif tag_type == TAG_DOUBLE:
            self.buf.write(struct.pack(">d", value))
        elif tag_type == TAG_STRING:
            self.write_str(value)
        elif tag_type == TAG_LIST:
            elem_type, items = value
            self.buf.write(struct.pack(">Bi", elem_type, len(items)))
            for item in items:
                self.write_tag(elem_type, None, item)
        elif tag_type == TAG_COMPOUND:
            for k, (vt, vv) in value.items():
                self.write_tag(vt, k, vv)
            self.buf.write(struct.pack(">B", TAG_END))

    def to_gzip_bytes(self, root_name: str, root_compound: dict) -> bytes:
        self.buf = io.BytesIO()
        self.write_tag(TAG_COMPOUND, root_name, root_compound)
        return gzip.compress(self.buf.getvalue())


def build_structure_nbt(sx: int, sy: int, sz: int, blocks_dict: dict, tile_nbt: dict) -> bytes:
    """
    blocks_dict: {(x, y, z): (block_name, props_dict_or_None)}
    tile_nbt: {(x, y, z): nbt_compound_dict}
    """
    palette = []
    palette_idx = {}

    def get_state(name: str, props: dict | None):
        key = (name, tuple(sorted(props.items())) if props else ())
        if key not in palette_idx:
            entry = {"Name": (TAG_STRING, name)}
            if props:
                entry["Properties"] = (TAG_COMPOUND, {k: (TAG_STRING, v) for k, v in props.items()})
            palette_idx[key] = len(palette)
            palette.append(entry)
        return palette_idx[key]

    nbt_blocks = []
    for (x, y, z), (bname, bprops) in sorted(blocks_dict.items()):
        st = get_state(bname, bprops)
        b_comp = {
            "pos": (TAG_LIST, (TAG_INT, [x, y, z])),
            "state": (TAG_INT, st),
        }
        if (x, y, z) in tile_nbt:
            b_comp["nbt"] = (TAG_COMPOUND, tile_nbt[(x, y, z)])
        nbt_blocks.append(b_comp)

    root = {
        "DataVersion": (TAG_INT, 3955),  # Minecraft 1.21.1
        "size": (TAG_LIST, (TAG_INT, [sx, sy, sz])),
        "palette": (TAG_LIST, (TAG_COMPOUND, palette)),
        "blocks": (TAG_LIST, (TAG_COMPOUND, nbt_blocks)),
        "entities": (TAG_LIST, (TAG_COMPOUND, [])),
    }
    return NBTWriter().to_gzip_bytes("", root)


def chest_nbt(loot_table: str):
    return {
        "id": (TAG_STRING, "minecraft:chest"),
        "LootTable": (TAG_STRING, loot_table),
    }


def make_abandoned_field_post():
    sx, sy, sz = 7, 5, 7
    blocks = {}
    tiles = {}
    for x in range(sx):
        for z in range(sz):
            blocks[(x, 0, z)] = ("minecraft:stone_bricks", None)
            if x in (0, sx - 1) or z in (0, sz - 1):
                if (x in (0, sx - 1) and z in (0, sz - 1)):
                    for y in range(1, 4):
                        blocks[(x, y, z)] = ("minecraft:deepslate_bricks", None)
                elif x == 3 and z == 0:
                    blocks[(x, 1, z)] = ("minecraft:air", None)
                    blocks[(x, 2, z)] = ("minecraft:air", None)
                else:
                    blocks[(x, 1, z)] = ("minecraft:cobblestone_wall", None)
                blocks[(x, 4, z)] = ("minecraft:spruce_slab", {"type": "bottom"})
            else:
                for y in range(1, 4):
                    blocks[(x, y, z)] = ("minecraft:air", None)
                blocks[(x, 4, z)] = ("minecraft:iron_bars", None)
    blocks[(3, 1, 3)] = ("minecraft:crafting_table", None)
    blocks[(2, 1, 4)] = ("minecraft:chest", {"facing": "north"})
    tiles[(2, 1, 4)] = chest_nbt("basenexus:chests/abandoned_field_post")
    blocks[(4, 1, 4)] = ("minecraft:lantern", {"hanging": "false"})
    return build_structure_nbt(sx, sy, sz, blocks, tiles)


def make_ruined_comms_bunker():
    sx, sy, sz = 9, 6, 9
    blocks = {}
    tiles = {}
    for x in range(sx):
        for z in range(sz):
            blocks[(x, 0, z)] = ("minecraft:deepslate_tiles", None)
            is_wall = x in (0, sx - 1) or z in (0, sz - 1)
            for y in range(1, 5):
                if is_wall:
                    if x == 4 and z == 0 and y in (1, 2):
                        blocks[(x, y, z)] = ("minecraft:air", None)
                    elif y == 2 and (x == 4 or z == 4):
                        blocks[(x, y, z)] = ("minecraft:tinted_glass", None)
                    else:
                        blocks[(x, y, z)] = ("minecraft:cracked_deepslate_bricks" if (x + y + z) % 3 == 0 else "minecraft:deepslate_bricks", None)
                else:
                    blocks[(x, y, z)] = ("minecraft:air", None)
            blocks[(x, 5, z)] = ("minecraft:deepslate_tile_slab", {"type": "bottom"})
    # Comms antenna & console
    blocks[(4, 1, 4)] = ("minecraft:copper_block", None)
    blocks[(4, 2, 4)] = ("minecraft:lightning_rod", {"facing": "up"})
    blocks[(2, 1, 6)] = ("minecraft:chest", {"facing": "north"})
    tiles[(2, 1, 6)] = chest_nbt("basenexus:chests/ruined_comms_bunker")
    blocks[(6, 1, 6)] = ("minecraft:chest", {"facing": "north"})
    tiles[(6, 1, 6)] = chest_nbt("basenexus:chests/ruined_comms_bunker")
    blocks[(4, 1, 6)] = ("minecraft:redstone_lamp", {"lit": "true"})
    blocks[(4, 2, 6)] = ("minecraft:lever", {"face": "floor", "facing": "north", "powered": "true"})
    return build_structure_nbt(sx, sy, sz, blocks, tiles)


def make_secret_cryo_complex():
    sx, sy, sz = 11, 7, 11
    blocks = {}
    tiles = {}
    for x in range(sx):
        for z in range(sz):
            blocks[(x, 0, z)] = ("minecraft:polished_deepslate", None)
            is_wall = x in (0, sx - 1) or z in (0, sz - 1)
            for y in range(1, 6):
                if is_wall:
                    if x == 5 and z == 0 and y in (1, 2, 3):
                        blocks[(x, y, z)] = ("minecraft:air", None)
                    elif y in (2, 3) and (x in (3, 7) or z in (3, 7)):
                        blocks[(x, y, z)] = ("minecraft:blue_ice", None)
                    else:
                        blocks[(x, y, z)] = ("minecraft:deepslate_tiles", None)
                else:
                    blocks[(x, y, z)] = ("minecraft:air", None)
            blocks[(x, 6, z)] = ("minecraft:polished_deepslate", None)
    # Cryo core chamber inside
    for dx in (-1, 0, 1):
        for dz in (-1, 0, 1):
            blocks[(5 + dx, 1, 5 + dz)] = ("minecraft:packed_ice", None)
    blocks[(5, 2, 5)] = ("minecraft:sea_lantern", None)
    blocks[(5, 3, 5)] = ("minecraft:blue_ice", None)
    blocks[(3, 1, 8)] = ("minecraft:chest", {"facing": "north"})
    tiles[(3, 1, 8)] = chest_nbt("basenexus:chests/secret_cryo_complex")
    blocks[(7, 1, 8)] = ("minecraft:chest", {"facing": "north"})
    tiles[(7, 1, 8)] = chest_nbt("basenexus:chests/secret_cryo_complex")
    return build_structure_nbt(sx, sy, sz, blocks, tiles)


def wjson(path: Path, obj: dict):
    path.write_text(json.dumps(obj, indent=2) + "\n", encoding="utf-8")


# Write .nbt structures
(STRUCT_DIR / "abandoned_field_post.nbt").write_bytes(make_abandoned_field_post())
(STRUCT_DIR / "ruined_comms_bunker.nbt").write_bytes(make_ruined_comms_bunker())
(STRUCT_DIR / "secret_cryo_complex.nbt").write_bytes(make_secret_cryo_complex())

# Write worldgen template_pool, structure, structure_set
configs = [
    ("abandoned_field_post", "beard_thin", 22, 8, 18421001),
    ("ruined_comms_bunker", "bury", 34, 12, 28421002),
    ("secret_cryo_complex", "bury", 52, 20, 38421003),
]
for name, adapt, spacing, separation, salt in configs:
    wjson(POOL_DIR / f"{name}.json", {
        "fallback": "minecraft:empty",
        "elements": [{
            "weight": 1,
            "element": {
                "element_type": "minecraft:single_pool_element",
                "location": f"basenexus:{name}",
                "projection": "rigid",
                "processors": "minecraft:empty"
            }
        }]
    })
    wjson(WG_STRUCT_DIR / f"{name}.json", {
        "type": "minecraft:jigsaw",
        "biomes": "#minecraft:is_overworld",
        "step": "surface_structures",
        "spawn_overrides": {},
        "terrain_adaptation": adapt,
        "start_pool": f"basenexus:{name}",
        "size": 1,
        "start_height": {"absolute": 0},
        "project_start_to_heightmap": "WORLD_SURFACE_WG",
        "max_distance_from_center": 32,
        "use_expansion_hack": False
    })
    wjson(WG_SET_DIR / f"{name}.json", {
        "structures": [{"structure": f"basenexus:{name}", "weight": 1}],
        "placement": {
            "type": "minecraft:random_spread",
            "spacing": spacing,
            "separation": separation,
            "salt": salt
        }
    })

# Write chest loot tables
wjson(LOOT_DIR / "abandoned_field_post.json", {
    "type": "minecraft:chest",
    "pools": [
        {
            "rolls": {"min": 3, "max": 5},
            "entries": [
                {"type": "minecraft:item", "name": "minecraft:iron_ingot", "weight": 20, "functions": [{"function": "minecraft:set_count", "count": {"min": 4, "max": 10}}]},
                {"type": "minecraft:item", "name": "minecraft:copper_ingot", "weight": 20, "functions": [{"function": "minecraft:set_count", "count": {"min": 4, "max": 12}}]},
                {"type": "minecraft:item", "name": "minecraft:redstone", "weight": 16, "functions": [{"function": "minecraft:set_count", "count": {"min": 4, "max": 12}}]},
                {"type": "minecraft:item", "name": "minecraft:andesite", "weight": 15, "functions": [{"function": "minecraft:set_count", "count": {"min": 8, "max": 16}}]},
                {"type": "minecraft:item", "name": "basenexus:core_repair_kit", "weight": 6}
            ]
        },
        {
            "rolls": 1,
            "entries": [
                {"type": "minecraft:item", "name": "basenexus:module_range", "weight": 8},
                {"type": "minecraft:item", "name": "basenexus:module_backup_charge", "weight": 8},
                {"type": "minecraft:item", "name": "basenexus:core_upgrader_t1", "weight": 6}
            ]
        }
    ]
})

wjson(LOOT_DIR / "ruined_comms_bunker.json", {
    "type": "minecraft:chest",
    "pools": [
        {
            "rolls": 1,
            "entries": [
                {"type": "minecraft:item", "name": "basenexus:pda_blueprint", "weight": 10}
            ]
        },
        {
            "rolls": {"min": 3, "max": 5},
            "entries": [
                {"type": "minecraft:item", "name": "minecraft:iron_ingot", "weight": 16, "functions": [{"function": "minecraft:set_count", "count": {"min": 6, "max": 14}}]},
                {"type": "minecraft:item", "name": "minecraft:gunpowder", "weight": 18, "functions": [{"function": "minecraft:set_count", "count": {"min": 8, "max": 20}}]},
                {"type": "minecraft:item", "name": "minecraft:ender_pearl", "weight": 10, "functions": [{"function": "minecraft:set_count", "count": {"min": 1, "max": 3}}]},
                {"type": "minecraft:item", "name": "basenexus:core_upgrader_t2", "weight": 7},
                {"type": "minecraft:item", "name": "basenexus:module_overdrive", "weight": 6},
                {"type": "minecraft:item", "name": "basenexus:module_climate", "weight": 6}
            ]
        }
    ]
})

wjson(LOOT_DIR / "secret_cryo_complex.json", {
    "type": "minecraft:chest",
    "pools": [
        {
            "rolls": 1,
            "entries": [
                {"type": "minecraft:item", "name": "basenexus:module_emergency", "weight": 8},
                {"type": "minecraft:item", "name": "basenexus:module_cryo", "weight": 10}
            ]
        },
        {
            "rolls": {"min": 3, "max": 6},
            "entries": [
                {"type": "minecraft:item", "name": "minecraft:diamond", "weight": 14, "functions": [{"function": "minecraft:set_count", "count": {"min": 2, "max": 6}}]},
                {"type": "minecraft:item", "name": "minecraft:netherite_scrap", "weight": 8, "functions": [{"function": "minecraft:set_count", "count": {"min": 1, "max": 3}}]},
                {"type": "minecraft:item", "name": "minecraft:packed_ice", "weight": 15, "functions": [{"function": "minecraft:set_count", "count": {"min": 8, "max": 16}}]},
                {"type": "minecraft:item", "name": "basenexus:core_upgrader_t3", "weight": 8},
                {"type": "minecraft:item", "name": "basenexus:module_cryo", "weight": 6}
            ]
        }
    ]
})

print("Generated 3 .nbt structures, worldgen JSONs, and chest loot tables.")
