// Colony Autopilot - created by Backwards - https://www.curseforge.com/members/backwards/projects - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import org.junit.jupiter.api.Test;

import static com.backwards.colonyautopilot.LogisticsPriority.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LogisticsPriorityTest
{
    @Test
    void hungryHarvestRetainsAgeAndDistanceWithoutTheOptionalWait()
    {
        assertEquals(12, harvestScore(3, 5, 14, 7, 7));
        assertEquals(10, harvestScore(1, 5, 14, 8, 7));
        assertEquals(12, harvestScore(-97, 5, 14, 6, 7));
        assertEquals(12, harvestScore(-88, 14, 14, 6, 7));
        assertEquals(-85, harvestScore(-85, 15, 14, 6, 7));
        assertEquals(18, harvestScore(18, 15, 14, 7, 7));
        assertEquals(0, harvestScore(0, 0, 14, 7, 7));
    }

    @Test
    void essentialInputsKeepTheirPriorityThroughAnOrderingChain()
    {
        assertEquals(EMERGENCY, forRequest(true, true, true, true, PRODUCTION_PREFIX + "bread"));
        assertEquals(ESSENTIAL_WORKER, forRequest(false, true, true, false, ""));
        assertEquals(ACTIVE_CONSTRUCTION, forRequest(false, false, true, false, ""));
        assertEquals(RESEARCH, forRequest(false, false, false, true, ""));
        assertEquals(RESEARCH, forRequest(false, false, false, false, RESEARCH_PREFIX + "technology"));
        assertEquals(EMERGENCY, forRequest(false, false, false, false, PRODUCTION_PREFIX + EMERGENCY_STOCK + "bread"));
        assertEquals(ESSENTIAL_WORKER, forRequest(false, false, false, false, PRODUCTION_PREFIX + WORKER_STOCK + "axe"));
        assertEquals(RESEARCH, forRequest(false, false, false, false, PRODUCTION_PREFIX + RESEARCH_STOCK + "technology"));
        assertEquals(FORECAST, forRequest(false, false, false, false, PRODUCTION_PREFIX + "planks"));
        assertEquals(OPTIONAL, forRequest(false, false, false, false, ""));
    }

    @Test
    void warehouseUrgenciesStayWithinAgingRangeInStrictOrder()
    {
        int previous = 15;
        for (final LogisticsPriority priority : values())
        {
            final int score = priority.nativeScore(13, 14);
            assertTrue(score < previous);
            assertTrue(score >= 1);
            previous = score;
        }
        assertEquals(14, EMERGENCY.nativeScore(13, 14));
        assertEquals(9, OPTIONAL.nativeScore(13, 14));
    }

    @Test
    void currentEmergencyServiceRequestsGainNativePriorityWithoutChangingOrdinaryRoutes()
    {
        assertEquals(14, deliveryScore(13, 14, false, EMERGENCY, true));
        assertEquals(14, deliveryScore(13, 14, true, EMERGENCY, true));
        assertEquals(15, deliveryScore(15, 14, true, EMERGENCY, true));
        assertEquals(13, deliveryScore(13, 14, false, RESEARCH, false));
        assertEquals(11, deliveryScore(13, 14, true, RESEARCH, false));
    }
}
