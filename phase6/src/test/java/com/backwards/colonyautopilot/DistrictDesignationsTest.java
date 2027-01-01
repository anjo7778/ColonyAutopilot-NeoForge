// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

class DistrictDesignationsTest
{
    private static final HolderLookup.Provider REGISTRIES = HolderLookup.Provider.create(Stream.empty());
    private static final BlockPos CENTER = new BlockPos(817, 67, -530);

    @Test
    void manualCellsOverrideInferenceAndRevertAfterClearingOnReload()
    {
        final var storage = new DistrictDesignations();
        final var industrial = DistrictPlanning.Type.INDUSTRIAL;
        final var agriculture = DistrictPlanning.Type.AGRICULTURAL;
        final var civic = DistrictPlanning.Type.CIVIC;
        final BlockPos first = CENTER.west();
        final BlockPos replacement = CENTER.west(31).south(20);
        assertTrue(storage.assign(7, CENTER, first, industrial));
        assertTrue(storage.assign(7, CENTER, replacement, agriculture));
        assertTrue(storage.assign(7, CENTER, CENTER.east(32), industrial));
        assertTrue(storage.assign(8, CENTER, first, civic));

        final var loaded = DistrictDesignations.load(storage.save(new CompoundTag(), REGISTRIES), REGISTRIES);
        assertEquals(storage.list(7), loaded.list(7));
        assertEquals(storage.list(8), loaded.list(8));
        assertEquals(2, loaded.list(7).size());
        final var inferred = DistrictPlanning.infer(CENTER, List.of(new DistrictPlanning.Hut(first, industrial)));
        final var manual = inferred.withDesignations(loaded.list(7));
        assertEquals(4, manual.preference(agriculture, first));
        assertEquals(-1, manual.preference(industrial, first));
        assertEquals(4, manual.preference(industrial, CENTER.east(32)));
        final var occupied = manual.districts().get(DistrictPlanning.Cell.forPosition(CENTER, first));
        assertTrue(occupied.manual());
        assertEquals(1, occupied.buildings());

        assertTrue(loaded.clear(7, CENTER, first));
        assertFalse(loaded.clear(7, CENTER, replacement));
        assertEquals(3, inferred.withDesignations(loaded.list(7)).preference(industrial, first));
        assertEquals(civic, loaded.list(8).getFirst().type());
    }

    @Test
    void designationLimitAllowsChangingAnExistingCell()
    {
        final var storage = new DistrictDesignations();
        for (int index = 0; index < DistrictDesignations.MAX_PER_COLONY; index++)
        {
            assertTrue(storage.assign(7, CENTER, CENTER.east(index * DistrictPlanning.CELL_SIZE), DistrictPlanning.Type.CIVIC));
        }
        assertFalse(storage.assign(7, CENTER, CENTER.west(), DistrictPlanning.Type.CIVIC));
        assertTrue(storage.assign(7, CENTER, CENTER.east(), DistrictPlanning.Type.RESIDENTIAL));
        assertEquals(DistrictDesignations.MAX_PER_COLONY, storage.list(7).size());
    }
}
