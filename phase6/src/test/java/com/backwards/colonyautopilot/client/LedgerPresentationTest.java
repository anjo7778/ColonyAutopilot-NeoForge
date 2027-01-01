// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot.client;

import com.backwards.colonyautopilot.ColonyDashboard;
import com.backwards.colonyautopilot.LedgerFreshness;
import com.backwards.colonyautopilot.net.DashboardPayloads;
import com.minecolonies.api.items.component.ColonyId;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LedgerPresentationTest
{
    @Test
    void overviewKeepsServerOrderAndSkipsDismissedProjects()
    {
        final var dismissed = new DashboardPayloads.Proposal("a", "Farm", "", "dismissed");
        final var waiting = new DashboardPayloads.Proposal("b", "University", "Waiting for materials", "blocked");
        final var ready = new DashboardPayloads.Proposal("c", "Residence", "", "ready");
        org.junit.jupiter.api.Assertions.assertEquals(waiting, DashboardScreen.overviewProject(List.of(dismissed, waiting, ready)));
        org.junit.jupiter.api.Assertions.assertNull(DashboardScreen.overviewProject(List.of(dismissed)));
    }

    @Test
    void searchMatchesAllTermsAcrossRowsWithoutDependingOnCase()
    {
        assertTrue(DashboardScreen.matches("  EARTHWork   fill ", "Earthwork estimate", "Needs foundation fill"));
        assertFalse(DashboardScreen.matches("cut fill", "Estimate", "fill 4"));
        assertTrue(DashboardScreen.matches("   ", "anything"));
        assertTrue(DashboardScreen.Layer.ACCESS.includes("corridor"));
        assertTrue(DashboardScreen.Layer.PROTECTION.includes("operating_area"));
        assertFalse(DashboardScreen.Layer.ACCESS.includes("obstruction"));
        assertTrue(DashboardScreen.Layer.PROBLEMS.includes("obstruction"));
    }

    @Test
    void exportedDiagnosticsContainEvidenceCountsWithoutPlayerProvidedText()
    {
        final var origin = new BlockPos(1234321, 64, 8765432);
        final var view = new DashboardPayloads.DashboardSnapshot(new ColonyId(9, Level.OVERWORLD), true, false,
          new ColonyDashboard.Snapshot(origin, List.of(new ColonyDashboard.Section("Native", List.of("PlayerSecret"))),
            List.of()), List.of(), List.of("My private history"), "private feedback");
        final var freshness = new LedgerFreshness(LedgerFreshness.State.UNLOADED, Map.of(LedgerFreshness.Source.NATIVE, 43));
        final String summary = DashboardScreen.diagnostics(view, freshness);
        assertTrue(summary.contains("UNLOADED") && summary.contains("43 ticks old") && summary.contains("History entries: 1"));
        assertFalse(summary.contains("PlayerSecret") || summary.contains("1234321") || summary.contains("private"));
    }
}
