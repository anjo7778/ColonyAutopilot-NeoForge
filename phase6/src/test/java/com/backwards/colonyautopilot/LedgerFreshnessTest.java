// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class LedgerFreshnessTest
{
    @Test
    void unloadedViewKeepsSourceAgesSeparateAndLeavesMissingEvidenceUnknown()
    {
        final var current = new LedgerFreshness(LedgerFreshness.State.LIVE, Map.of(
          LedgerFreshness.Source.NATIVE, 3, LedgerFreshness.Source.SUPPLIES, 100));
        final var paused = current.unloaded(27L);
        assertEquals(LedgerFreshness.State.UNLOADED, paused.state());
        assertEquals(30, paused.age(LedgerFreshness.Source.NATIVE));
        assertEquals(127, paused.age(LedgerFreshness.Source.SUPPLIES));
        assertEquals(-1, paused.age(LedgerFreshness.Source.FORECAST));
        assertEquals(3, current.age(LedgerFreshness.Source.NATIVE));
    }

    @Test
    void unloadedAgeClampsCounterRollbackAndProtocolOverflow()
    {
        final var current = new LedgerFreshness(LedgerFreshness.State.PAUSED, Map.of(LedgerFreshness.Source.NATIVE, 30));
        assertEquals(30, current.unloaded(-2L).age(LedgerFreshness.Source.NATIVE));
        assertEquals(Integer.MAX_VALUE, current.unloaded(Long.MAX_VALUE).age(LedgerFreshness.Source.NATIVE));
    }
}
