package com.backwards.colonyautopilot;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ThreatReadinessTest
{
    @Test
    void preparesBeforeTheConfiguredWorldDeadlineWithoutExtendingIt()
    {
        assertEquals(20L * 24000L, ThreatReadiness.readinessTick(25));
        assertEquals(91, ThreatReadiness.readinessUrgency(15L * 24000L, 25));
        assertEquals(93, ThreatReadiness.readinessUrgency(40L * 24000L, 25));
        assertEquals(0, ThreatReadiness.readinessTick(0));
        assertEquals(93, ThreatReadiness.readinessUrgency(0, 0));
        assertEquals(9995L * 24000L, ThreatReadiness.readinessTick(10000));
    }
}
