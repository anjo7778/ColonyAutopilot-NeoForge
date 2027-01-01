// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

import java.util.List;

import static com.backwards.colonyautopilot.DistrictPlanning.Type.*;
import static org.junit.jupiter.api.Assertions.*;

class DistrictPlanningTest
{
    @Test
    void districtsUseColonyRelativeCellsAndRequireAMajority()
    {
        final BlockPos origin = new BlockPos(-18, 72, 40);
        final var huts = List.of(new DistrictPlanning.Hut(origin.west(), RESIDENTIAL),
          new DistrictPlanning.Hut(origin, CIVIC), new DistrictPlanning.Hut(origin.east(31), RESIDENTIAL),
          new DistrictPlanning.Hut(origin.east(32), INDUSTRIAL), new DistrictPlanning.Hut(origin.east(33), INDUSTRIAL),
          new DistrictPlanning.Hut(origin.east(34), LOGISTICS));
        final var snapshot = DistrictPlanning.infer(origin, huts);
        assertEquals(RESIDENTIAL, snapshot.districts().get(new DistrictPlanning.Cell(-1, 0)).type());
        assertEquals(MIXED, snapshot.districts().get(new DistrictPlanning.Cell(0, 0)).type());
        assertEquals(INDUSTRIAL, snapshot.districts().get(new DistrictPlanning.Cell(1, 0)).type());
        assertEquals(snapshot, DistrictPlanning.infer(origin, huts.reversed()));
    }

    @Test
    void nativeWorkplacesContributeToEachDistrictType()
    {
        assertEquals(RESIDENTIAL, type("blockhutcitizen"));
        assertEquals(AGRICULTURAL, type("blockhutfarmer"));
        assertEquals(INDUSTRIAL, type("blockhutsawmill"));
        assertEquals(LOGISTICS, type("blockhutwarehouse"));
        assertEquals(EDUCATIONAL, type("blockhutuniversity"));
        assertEquals(MILITARY, type("blockhutguardtower"));
        assertEquals(CIVIC, type("blockhuthospital"));
        assertEquals(MIXED, DistrictPlanning.type(ResourceLocation.fromNamespaceAndPath("addon", "blockhutuniversity")));
    }

    @Test
    void suitableSitesRankByDistrictThenByTheNativeFacingPreference()
    {
        final BlockPos origin = BlockPos.ZERO;
        final var snapshot = DistrictPlanning.infer(origin, List.of(new DistrictPlanning.Hut(origin.east(32), INDUSTRIAL),
          new DistrictPlanning.Hut(origin.east(64), RESIDENTIAL)));
        assertEquals(3, snapshot.preference(INDUSTRIAL, origin.east(32)));
        assertEquals(2, snapshot.preference(INDUSTRIAL, origin.east(31)));
        assertEquals(1, snapshot.preference(INDUSTRIAL, origin.east(64)));
        assertEquals(0, snapshot.preference(INDUSTRIAL, origin.west(32)));
        final var near = new SiteSelector.DistrictSite(new SiteSelector.Result(origin.east(31), Direction.WEST), 2, true);
        final var compatible = new SiteSelector.DistrictSite(new SiteSelector.Result(origin.east(32), Direction.WEST), 3, false);
        final var equallyCompatible = new SiteSelector.DistrictSite(new SiteSelector.Result(origin.east(33), Direction.WEST), 3, true);
        assertTrue(compatible.preferredTo(near));
        assertTrue(equallyCompatible.preferredTo(compatible));
        assertFalse(compatible.preferredTo(equallyCompatible));
        assertFalse(compatible.preferredTo(compatible));
    }

    private static DistrictPlanning.Type type(final String path)
    {
        return DistrictPlanning.type(ResourceLocation.fromNamespaceAndPath("minecolonies", path));
    }
}
