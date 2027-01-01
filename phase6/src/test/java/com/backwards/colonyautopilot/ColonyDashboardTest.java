// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ColonyDashboardTest
{
    @Test
    void roadDisplayBreaksAtTurnsUnobservedCellsAndLargeHeightChanges()
    {
        final var route = List.of(pos(0, 0, 0), pos(1, 0, 0), pos(2, 0, 0), pos(2, 0, 1), pos(2, 0, 2),
          pos(2, 0, 3), pos(2, 0, 4), pos(2, 1, 5), pos(2, 4, 6));
        final var result = ColonyDashboard.roadRuns(route, cell -> !cell.equals(pos(2, 0, 3)), 8);
        assertEquals(4, result.size());
        assertEquals(List.of(route.get(0), route.get(2), route.get(6), route.get(8)),
          result.stream().map(ColonyDashboard.Marker::position).toList());
        assertEquals(List.of(route.get(2), route.get(4), route.get(7), route.get(8)),
          result.stream().map(ColonyDashboard.Marker::end).toList());
        assertEquals(result.subList(0, 2), ColonyDashboard.roadRuns(route, cell -> !cell.equals(route.get(5)), 2));
    }

    @Test
    void dashboardCapsTextAndCollectionsAndCopiesMutableCoordinates()
    {
        final var coordinate = new BlockPos.MutableBlockPos(1, 2, 3);
        final String input = "x".repeat(ColonyDashboard.TEXT_LIMIT - 2) + "😀\r\n";
        final var marker = new ColonyDashboard.Marker("building", coordinate, coordinate, "house", input);
        final var lines = new ArrayList<>(java.util.Collections.nCopies(15, input));
        final var markers = new ArrayList<>(java.util.Collections.nCopies(ColonyDashboard.MARKER_LIMIT + 8, marker));
        final var section = new ColonyDashboard.Section("Native hours", lines);
        final var snapshot = new ColonyDashboard.Snapshot(coordinate, List.of(section), markers);
        coordinate.set(40, 20, 10);
        lines.clear();
        markers.clear();
        assertEquals(pos(1, 2, 3), snapshot.origin());
        assertEquals(snapshot.origin(), snapshot.markers().getFirst().position());
        assertEquals(ColonyDashboard.LINE_LIMIT, snapshot.sections().getFirst().lines().size());
        assertEquals(ColonyDashboard.MARKER_LIMIT, snapshot.markers().size());
        assertTrue(marker.detail().endsWith("…"));
        assertFalse(Character.isSurrogate(marker.detail().charAt(marker.detail().length() - 2)));
        assertThrows(UnsupportedOperationException.class, () -> snapshot.markers().clear());
    }

    @Test
    void planningOverlayDistinguishesEstimatedGroundVerifiedAccessAndUnavailableRoutes()
    {
        final var plot = new SiteSelector.Footprint(8, 4, 14, 10);
        final var route = List.of(pos(11, 70, 3), pos(11, 70, 2), pos(12, 70, 2), pos(13, 70, 2));
        final var plan = new SpatialCommitments.Plan(pos(11, 70, 8), ResourceLocation.parse("minecolonies:blockhuthome"),
          "Caledonia", plot, plot, route, true, 6, 2, null);
        final List<ColonyDashboard.Marker> markers = new ArrayList<>();
        ColonyDashboard.addSpatialPlan(markers, plan, "Residence", true, null, 17);
        assertEquals(List.of("terrain", "entrance", "corridor", "corridor"), markers.stream().map(ColonyDashboard.Marker::kind).toList());
        assertTrue(markers.getFirst().detail().contains("upgrade #17"));
        assertTrue(markers.getFirst().detail().contains("estimated cut 6"));
        assertTrue(markers.get(1).detail().contains("Loaded approach verified"));
        assertEquals(plan.join(), markers.getLast().end());
        markers.clear();
        ColonyDashboard.addSpatialPlan(markers, plan, "Residence", true, "The approach is blocked", null);
        assertEquals("obstruction", markers.getLast().kind());
        markers.clear();
        ColonyDashboard.addSpatialPlan(markers, plan, "Residence", false, "unloaded", null);
        assertTrue(markers.get(1).detail().contains("unloaded"));
        assertFalse(markers.stream().anyMatch(marker -> marker.kind().equals("obstruction") || marker.detail().contains("verified")));
    }

    private static BlockPos pos(final int x, final int y, final int z)
    {
        return new BlockPos(x, y, z);
    }
}
