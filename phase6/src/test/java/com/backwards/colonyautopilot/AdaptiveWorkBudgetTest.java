// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AdaptiveWorkBudgetTest
{
    @Test
    void sustainedPressureThrottlesOnlyTheOptionalShareAndActualCadence()
    {
        final var budget = new AdaptiveWorkBudget();
        observe(budget, 60, 1);
        assertEquals(100, budget.percent());
        observe(budget, 60, 1);
        assertEquals(90, budget.percent());
        assertEquals(1_800, budget.optionalLimit(2_000));
        assertEquals(223, budget.interval(200));

        observe(budget, 60, 99);
        assertEquals(40, budget.percent());
        assertEquals(800, budget.optionalLimit(2_000));
        assertEquals(500, budget.interval(200));
        assertTrue(budget.averageNanos() >= 45_000_000L);
    }

    @Test
    void deadBandBlocksThrashingAndRecoveryUsesMoreWindowsThanPressure()
    {
        final var budget = new AdaptiveWorkBudget();
        observe(budget, 60, 2);
        observe(budget, 41, 14);
        assertEquals(90, budget.percent());
        observe(budget, 20, 2);
        assertEquals(90, budget.percent());
        observe(budget, 20, 1);
        assertEquals(100, budget.percent());
    }

    @Test
    void aSingleStallDoesNotReduceNormalWorkAndServerResetClearsPressure()
    {
        final var budget = new AdaptiveWorkBudget();
        budget.observe(2_000_000_000L, 45_000_000L, 40);
        observe(budget, 1, 3);
        assertEquals(100, budget.percent());
        observe(budget, 100, 5);
        assertTrue(budget.percent() < 100);
        budget.reset();
        assertEquals(0, budget.averageNanos());
        assertEquals(100, budget.percent());
        assertEquals(101, budget.interval(101));
    }

    private static void observe(final AdaptiveWorkBudget budget, final long milliseconds, final int windows)
    {
        for (int tick = 0; tick < windows * AdaptiveWorkBudget.WINDOW_TICKS; tick++)
        {
            budget.observe(milliseconds * 1_000_000L, 45_000_000L, 40);
        }
    }
}
