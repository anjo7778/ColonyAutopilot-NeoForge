// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot.client;

import com.backwards.colonyautopilot.ColonyDashboard.Marker;
import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class DashboardMapTest
{
    @Test
    void realWorldCoordinatesFitWithNorthUpAndEqualHorizontalAndVerticalScale()
    {
        final var origin = new BlockPos(3_000, 70, -4_000);
        final var north = point("building", origin.north(32));
        final var east = point("building", origin.east(32));
        final var map = DashboardMap.project(origin, List.of(north, east), 12, 34, 320, 85);
        final var northPoint = map.features().get(0).start();
        final var eastPoint = map.features().get(1).start();

        assertTrue(northPoint.y() < map.origin().y());
        assertTrue(eastPoint.x() > map.origin().x());
        assertEquals(map.origin().x(), northPoint.x());
        assertEquals(map.origin().y(), eastPoint.y());
        assertEquals(map.origin().y() - northPoint.y(), eastPoint.x() - map.origin().x(), 1);
        assertTrue(northPoint.y() >= 34 && eastPoint.x() < 332);
        assertEquals(0, map.hit(northPoint.x(), northPoint.y()));
        assertEquals(1, map.hit(eastPoint.x(), eastPoint.y()));
        assertEquals(-1, map.hit(13, 35));
    }

    @Test
    void clickingRoutesAndDistrictsWorksWithoutObscuringBuildingSelection()
    {
        final var center = new BlockPos(20, 70, 20);
        final var district = new Marker("district", center.offset(-20, 0, -20), center.offset(20, 0, 20), "Industry", "Manual district");
        final var road = new Marker("road", center.west(20), center.east(20), "Road", "Tracked native road");
        final var building = point("building", center.west(20));
        final DashboardMap map = DashboardMap.project(center, List.of(district, road, building), 0, 0, 200, 200);

        assertEquals(2, map.hit(map.features().get(2).start().x(), map.features().get(2).start().y()));
        assertEquals(1, map.hit(map.origin().x(), map.origin().y()));
        assertEquals(0, map.hit(map.features().getFirst().start().x() + 10, map.features().getFirst().start().y()));
    }

    @Test
    void keepsSelectionOnTheSamePhysicalConstructionAcrossUpdatedProgressAndOrder()
    {
        final var site = new BlockPos(10, 72, 92);
        final var previous = new Marker("construction", site, site, "Upgrade University", "9 of 48 materials");
        final var updated = new Marker("construction", site, site, "Upgrade University", "18 of 48 materials");
        final var other = new Marker("construction", site.east(), site.east(), previous.title(), previous.detail());

        assertEquals(1, DashboardMap.indexOf(List.of(other, updated), previous));
        assertEquals(-1, DashboardMap.indexOf(List.of(other), previous));
    }

    @Test
    void theSelectedHutSurvivesAProtectionChangeWithoutConfusingAreasWithBuildings()
    {
        final var at = new BlockPos(-31, 64, 18);
        final var building = point("building", at);
        final var protectedHut = point("protected_building", at);
        final var protectedArea = point("protected", at);

        assertEquals(1, DashboardMap.indexOf(List.of(protectedArea, protectedHut), building));
        assertTrue(DashboardMap.building(protectedHut));
        assertTrue(DashboardMap.building(point("planned_building", at)));
        assertFalse(DashboardMap.building(protectedArea));
        assertFalse(DashboardMap.building(point("planned", at)));
    }

    private static Marker point(final String kind, final BlockPos position)
    {
        return new Marker(kind, position, position, "Building", "Registered MineColonies worksite");
    }
}
