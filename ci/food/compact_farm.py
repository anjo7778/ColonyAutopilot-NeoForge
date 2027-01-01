"""Author an original, empty level-one field shelter inside a disposable CI pack.

No game assets, dependencies, worlds or inventories are read by this generator.
The host test provides its own synthetic pack metadata and a fresh world.
"""
import gzip
from struct import pack


def utf(value):
    data = value.encode("ascii")
    return pack(">H", len(data)) + data


def compound(fields):
    return 10, b"".join(bytes([tag]) + utf(k) + payload
                       for k, (tag, payload) in fields.items()) + b"\x00"


def sequence(tag, values):
    if any(t != tag for t, _ in values):
        raise ValueError("Mixed NBT list")
    return 9, pack(">Bi", tag, len(values)) + b"".join(b for _, b in values)


def integer(value):
    return 3, pack(">i", value)


def string(value):
    return 8, utf(value)


def xyz(x, y, z):
    return dict(x=integer(x), y=integer(y), z=integer(z))


def state(name, **properties):
    tags = {"Name": string(name)}
    if properties:
        tags["Properties"] = compound({k: string(v) for k, v in properties.items()})
    return compound(tags)


NAME = "autopilot_field_shelter1"
RELATIVE = "agriculture/horticulture/" + NAME + ".blueprint"
WIDTH, HEIGHT, DEPTH = 7, 5, 5


def blueprint():
    # Open south aisle, four posts, raised central ridge and two low eaves.
    # Substitution preserves existing ground. No supplied stock or free crops.
    palette = [
        state("minecraft:air"),
        state("structurize:blocksubstitution"),
        state("minecraft:oak_log", axis="y"),
        state("minecraft:oak_slab", type="bottom", waterlogged="false"),
        state("minecraft:oak_planks"),
        state("minecolonies:blockhutfarmer", facing="south"),
    ]
    cells = [0] * (WIDTH * HEIGHT * DEPTH)

    def put(x, y, z, block):
        cells[(y * DEPTH + z) * WIDTH + x] = block

    for z in range(DEPTH):
        for x in range(WIDTH):
            put(x, 0, z, 1)
            if x in (0, 6):
                put(x, 3, z, 3)
            elif x in (1, 5):
                put(x, 3, z, 4)
            else:
                put(x, 4, z, 3)
    for x in (1, 5):
        for z in (1, 3):
            for y in (1, 2):
                put(x, y, z, 2)
    for x in (2, 3, 4):
        put(x, 1, 1, 4)
    put(3, 1, 2, 5)

    # Structurize v1 packs the lower linear index into the high half-word.
    if len(cells) % 2:
        cells.append(0)
    encoded = pack(">i", len(cells)//2) + pack(">" + "H"*len(cells), *cells)
    anchor = compound(xyz(3, 1, 2))
    provider = compound({
        "corner1": compound(xyz(-3, -1, -2)),
        "corner2": compound(xyz(3, 3, 2)),
        "path": string(RELATIVE), "schematicName": string(NAME),
        "pack": string(""), "posTagMap": sequence(10, []),
    })
    tile = compound({
        **xyz(3, 1, 2), "pos": anchor, "id": string("minecolonies:colonybuilding"),
        "type": string("minecolonies:farmer"), "colony": integer(0),
        "version": integer(0), "mirror": (1, b"\0"), "inWarehouse": (1, b"\0"),
        "inventory": sequence(10, []), "path": string(RELATIVE),
        "pack": string(""), "blueprintDataProvider": provider,
    })
    root = compound({
        "version": (1, b"\x01"), "mcversion": integer(3955), "name": string(RELATIVE),
        "size_x": (2, pack(">h", WIDTH)), "size_y": (2, pack(">h", HEIGHT)),
        "size_z": (2, pack(">h", DEPTH)), "palette": sequence(10, palette),
        "required_mods": sequence(8, [string("minecolonies"), string("structurize")]),
        "blocks": (11, encoded), "tile_entities": sequence(10, [tile]),
        "entities": sequence(10, []),
        "optional_data": compound({"structurize": compound({"primary_offset": anchor})}),
    })
    return gzip.compress(b"\x0a\x00\x00" + root[1], mtime=0)
