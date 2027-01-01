// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import com.minecolonies.api.items.component.ColonyId;
import net.minecraft.world.level.Level;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CooperativePathBudgetTest
{
    @Test
    void sharesTheCapAcrossHelpersAndResetsByTickAndServer()
    {
        final var budget = new CooperativePathBudget.Window();
        final var server = new Object();
        final var first = new ColonyId(1, Level.OVERWORLD);
        final var otherDimension = new ColonyId(1, Level.NETHER);

        assertTrue(budget.take(server, 100, first, 2));
        assertTrue(budget.take(server, 100, first, 2));
        assertFalse(budget.take(server, 100, first, 2));
        assertTrue(budget.take(server, 100, otherDimension, 1));
        assertFalse(budget.take(server, 100, otherDimension, 1));
        assertTrue(budget.take(server, 101, first, 1));
        assertFalse(budget.take(server, 101, first, 1));
        assertTrue(budget.take(new Object(), 101, first, 1));
    }
}
