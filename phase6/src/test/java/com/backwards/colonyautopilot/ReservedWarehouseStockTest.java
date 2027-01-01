// Colony Autopilot - created by Backwards - https://www.curseforge.com/members/backwards/projects - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ReservedWarehouseStockTest
{
    @Test
    void aNearerWarehouseAtItsFloorCannotMaskUnreservedStockElsewhere()
    {
        assertFalse(ReservedWarehouseStock.canSupply(Map.of("oak", 20), 20, 1));
        assertTrue(ReservedWarehouseStock.canSupply(Map.of("oak", 32), 20, 12));
    }

    @Test
    void kitchenRefillAlwaysLeavesEnoughCoalToCookAStackOrReleasesEverything()
    {
        for (int stored = 0; stored < 128; stored++) {
            for (int oven = 0; oven < 65; oven++) {
                int held = ReservedWarehouseStock.refillReserve(stored, oven);
                assertTrue(held == (stored + oven >= 10 ? Math.min(2, stored) : 0));
                assertTrue(held == 0 || oven + Math.min(stored - held, 64) >= 8);
            }
        }
    }

    @Test
    void eachNativeItemGroupKeepsItsOwnFloor()
    {
        assertFalse(ReservedWarehouseStock.canSupply(Map.of("oak", 18, "spruce", 20), 20, 1));
        assertFalse(ReservedWarehouseStock.canSupply(Map.of("oak", 25, "spruce", 22), 20, 8));
        assertTrue(ReservedWarehouseStock.canSupply(Map.of("oak", 25, "spruce", 22), 20, 7));
    }
}
