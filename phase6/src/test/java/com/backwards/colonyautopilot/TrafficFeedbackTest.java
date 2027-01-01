// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class TrafficFeedbackTest
{
    private static final UUID WORKER = new UUID(0, 1);

    @Test
    void countsIndependentNativeStallsAndExpiresStaleEvidence()
    {
        final var history = new TrafficFeedback.History();
        final var spot = new BlockPos(42, 65, 8);
        final var site = new TrafficFeedback.Site(TrafficFeedback.Kind.BRIDGE, spot, spot.north());
        history.record(site, WORKER, 50);
        history.record(site, WORKER, 90);
        history.record(site, WORKER, 130);
        assertFalse(history.sites.get(spot).hot(130));
        history.record(site, new UUID(0, 2), 131);
        final var row = history.sites.get(spot);
        assertEquals(3, row.stalls);
        assertTrue(row.hot(131));
        assertFalse(row.hot(50 + TrafficFeedback.HISTORY_TICKS));
        history.record(site, WORKER, 50 + TrafficFeedback.HISTORY_TICKS);
        assertEquals(1, row.stalls);
    }

    @Test
    void passageReservationExpiresAndCannotRenewIndefinitely()
    {
        final var spot = new BlockPos(42, 65, 8);
        final var row = new TrafficFeedback.Bottleneck(new TrafficFeedback.Site(TrafficFeedback.Kind.DOORWAY, spot, spot), 10);
        assertFalse(row.reserve(WORKER, spot.north(8), 10));
        row.record(WORKER, 10);
        row.record(WORKER, 90);
        row.record(WORKER, 170);
        assertTrue(row.reserve(WORKER, spot.north(8), 170));
        assertTrue(row.passage.live(170 + TrafficFeedback.YIELD_TICKS - 1));
        assertFalse(row.passage.live(170 + TrafficFeedback.YIELD_TICKS));
        assertFalse(row.reserve(WORKER, spot.north(8), 170 + TrafficFeedback.YIELD_TICKS));
        assertTrue(row.reserve(new UUID(0, 2), spot.south(8), 350));
        assertEquals(new UUID(0, 2), row.passage.owner());
    }

    @Test
    void capsHistoryAndDiscardsObsoleteSiteIdentity()
    {
        final var history = new TrafficFeedback.History();
        for (int index = 0; index < TrafficFeedback.MAX_SITES + 15; index++)
        {
            final var spot = new BlockPos(42 + index, 65, 8);
            history.record(new TrafficFeedback.Site(TrafficFeedback.Kind.WAREHOUSE, spot, spot.south()), WORKER, 50);
        }
        assertEquals(TrafficFeedback.MAX_SITES, history.sites.size());
        final var last = history.sites.keySet().stream().reduce((a, b) -> b).orElseThrow();
        final var before = history.sites.get(last);
        history.record(new TrafficFeedback.Site(TrafficFeedback.Kind.DOORWAY, last, last), WORKER, 100);
        assertNotSame(before, history.sites.get(last));
        assertEquals(1, history.sites.get(last).stalls);
    }
}
