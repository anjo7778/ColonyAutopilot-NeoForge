// Colony Autopilot - created by Backwards - https://www.curseforge.com/members/backwards/projects - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import com.minecolonies.api.items.component.ColonyId;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.fml.loading.LoadingModList;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConstructionPreflightTest
{
    @Test
    void earlyUniversityReservesCompetingMaterialsWithoutHoldingIndependentWork()
    {
        final var university = java.util.Map.of("gold", 1, "stone", 16);
        assertTrue(ConstructionPreflight.overlaps(university, java.util.Map.of("gold", 1)));
        assertFalse(ConstructionPreflight.overlaps(university, Map.of("planks", 32)));
    }

    @BeforeAll
    static void bootstrap()
    {
        SharedConstants.tryDetectVersion();
        LoadingModList.of(List.of(), List.of(), List.of(), List.of(), Map.of());
        Bootstrap.bootStrap();
    }

    @Test
    void competingBlueprintsKeepIndependentScansAtTheSameUnbuiltPlot()
    {
        final var colony = new ColonyId(1, Level.OVERWORLD);
        final var cursor = new BlockPos.MutableBlockPos(15, 71, 23);
        final var firstSite = new ConstructionPreflight.Site(colony, cursor, Blocks.STONE);
        final var secondSite = new ConstructionPreflight.Site(colony, cursor, Blocks.GOLD_BLOCK);
        final var scans = new LinkedHashMap<ConstructionPreflight.Site, String>();
        scans.put(firstSite, "first scan");
        scans.put(secondSite, "second scan");
        cursor.move(1, 0, 0);
        assertEquals(2, scans.size());
        final var originalPlot = new BlockPos(15, 71, 23);
        assertEquals("first scan", scans.get(new ConstructionPreflight.Site(colony, originalPlot, Blocks.STONE)));
        assertEquals("second scan", scans.get(new ConstructionPreflight.Site(colony, originalPlot, Blocks.GOLD_BLOCK)));
    }
}
