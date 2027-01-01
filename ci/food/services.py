"""Original 3x4x3, empty hut-marker designs for the public-edition test only."""
import gzip
from struct import pack
from compact_farm import compound, integer, sequence, state, string, xyz

SERVICES = (
    ("fundamentals/townhall", "townhall", 1),
    ("fundamentals/builder", "builder", 1),
    ("education/university", "university", 1),
    ("military/guardtower", "guardtower", 1),
    ("craftsmanship/storage/deliveryman", "deliveryman", 1),
    ("fundamentals/residence", "citizen", 1),
    ("fundamentals/residence", "citizen", 4),
)


def markers():
    for folder, role, level in SERVICES:
        path = folder + str(level) + ".blueprint"
        cells = [1] * 9 + [0] * 27
        cells[13] = 2
        anchor = compound(xyz(1, 1, 1))
        provider = compound({
            "corner1": compound(xyz(-1, -1, -1)), "corner2": compound(xyz(1, 2, 1)),
            "path": string(path), "schematicName": string(path.rsplit("/", 1)[1][:-10]),
            "pack": string(""), "posTagMap": sequence(10, []),
        })
        tile = compound({
            **xyz(1, 1, 1), "pos": anchor, "id": string("minecolonies:colonybuilding"),
            "type": string("minecolonies:" + role), "colony": integer(0), "version": integer(0),
            "mirror": (1, b"\x00"), "inWarehouse": (1, b"\x00"), "inventory": sequence(10, []),
            "path": string(path), "pack": string(""), "blueprintDataProvider": provider,
        })
        root = compound({
            "version": (1, b"\x01"), "mcversion": integer(3955), "name": string(path),
            "size_x": (2, pack(">h", 3)), "size_y": (2, pack(">h", 4)), "size_z": (2, pack(">h", 3)),
            "palette": sequence(10, [state("minecraft:air"), state("structurize:blocksubstitution"),
                                      state("minecolonies:blockhut" + role, facing="south")]),
            "required_mods": sequence(8, [string("minecolonies"), string("structurize")]),
            "blocks": (11, pack(">i36H", 18, *cells)), "tile_entities": sequence(10, [tile]),
            "entities": sequence(10, []),
            "optional_data": compound({"structurize": compound({"primary_offset": anchor})}),
        })
        yield path, gzip.compress(b"\x0a\x00\x00" + root[1], mtime=0)
