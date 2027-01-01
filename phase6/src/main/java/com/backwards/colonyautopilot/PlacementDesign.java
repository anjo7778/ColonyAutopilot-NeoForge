// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import com.ldtteam.structurize.blocks.interfaces.ILeveledBlueprintAnchorBlock;
import com.ldtteam.structurize.blueprints.v1.Blueprint;
import com.ldtteam.structurize.storage.StructurePackMeta;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Block;

import java.nio.file.Path;
import java.util.regex.Pattern;

/** Checks the actual blueprint that MineColonies will open for a new hut's first build. */
final class PlacementDesign
{
    private static final Pattern LEVEL_ONE_FILE = Pattern.compile(".+[^0-9]1");
    private static final int MAX_HORIZONTAL_SIDE = 192;
    private static final int MAX_VERTICAL_SIDE = 384;

    private PlacementDesign() {}

    static String levelOnePath(final StructurePackMeta pack, final Blueprint blueprint, final Block hut)
    {
        if (blueprint == null || !(hut instanceof ILeveledBlueprintAnchorBlock leveled)
              || !pack.getName().equals(blueprint.getPackName()))
        {
            return null;
        }
        final String filename = blueprint.getFileName();
        final Path directory = blueprint.getFilePath();
        if (!levelOneFilename(filename) || directory == null || blueprint.getSizeX() < 1 || blueprint.getSizeY() < 1 || blueprint.getSizeZ() < 1
              || blueprint.getSizeX() > MAX_HORIZONTAL_SIDE || blueprint.getSizeY() > MAX_VERTICAL_SIDE || blueprint.getSizeZ() > MAX_HORIZONTAL_SIDE
              || blueprint.getMissingMods() != null && blueprint.getMissingMods().length > 0)
        {
            return null;
        }
        final Path root = pack.getPath().normalize();
        final Path file = directory.resolve(filename + ".blueprint").normalize();
        if (!file.startsWith(root))
        {
            return null;
        }
        final BlockPos anchor = blueprint.getPrimaryBlockOffset();
        if (anchor == null || anchor.getX() < 0 || anchor.getY() < 0 || anchor.getZ() < 0
              || anchor.getX() >= blueprint.getSizeX() || anchor.getY() >= blueprint.getSizeY() || anchor.getZ() >= blueprint.getSizeZ()
              || !blueprint.getBlockState(anchor).is(hut))
        {
            return null;
        }
        final var data = blueprint.getTileEntityData(BlockPos.ZERO, anchor);
        try
        {
            if (data == null || leveled.getLevel(data) != 1)
            {
                return null;
            }
        }
        catch (final IllegalArgumentException invalidAnchorMetadata)
        {
            return null;
        }
        return root.relativize(file).toString().replace('\\', '/');
    }

    private static boolean levelOneFilename(final String filename)
    {
        return filename != null && filename.indexOf('/') < 0 && filename.indexOf('\\') < 0
          && filename.indexOf(':') < 0 && LEVEL_ONE_FILE.matcher(filename).matches();
    }
}
