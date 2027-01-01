// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import com.ldtteam.structurize.api.RotationMirror;
import com.minecolonies.api.colony.buildings.IBuilding;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;

/** Geometry of the bundled Fortress main gate relative to its authored Town Hall hut block. */
record FortressGate(BlockPos hut, RotationMirror orientation) {
    static FortressGate forHall(IBuilding hall) {
        if (hall == null || !"Fortress".equalsIgnoreCase(hall.getStructurePack())) { return null; }
        var path = hall.getBlueprintPath();
        if (path == null || !path.replace('\\','/').matches("(?:.*/)?fundamentals/townhall(?:[1-5])?(?:\\.blueprint)?")) { return null; }
        var tile = hall.getTileEntity();
        var orientation = tile == null ? hall.getRotationMirror() : tile.getRotationMirror();
        return orientation == null ? null : new FortressGate(hall.getID(), orientation);
    }

    BlockPos transform(BlockPos offset) {
        return hut.offset(StructureTemplate.transform(offset, orientation.mirror(), orientation.rotation(), BlockPos.ZERO));
    }

    BlockPos anchor() { return transform(new BlockPos(-19, 1, -2)); }

    SiteSelector.Footprint footprint() {
        var a = transform(new BlockPos(-63, 0, -7));
        var b = transform(new BlockPos(-16, 0, 8));
        return new SiteSelector.Footprint(Math.min(a.getX(), b.getX()), Math.min(a.getZ(), b.getZ()),
            Math.max(a.getX(), b.getX()), Math.max(a.getZ(), b.getZ()));
    }
}
