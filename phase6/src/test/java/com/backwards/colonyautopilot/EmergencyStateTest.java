// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class EmergencyStateTest
{
    private static final EmergencyDirector.Observation SEVERE = new EmergencyDirector.Observation(true, false, "confirmed shortage");
    private static final EmergencyDirector.Observation HEALTHY = new EmergencyDirector.Observation(false, false, "no shortage");

    @Test
    void transientShortagesClearAndSustainedEvidenceChangesPriorities()
    {
        var state = check(EmergencyState.CLEAR, 0, SEVERE);
        assertFalse(state.active());
        state = check(state, 100, HEALTHY);
        state = check(state, 200, SEVERE);
        state = check(state, 300, SEVERE);
        assertFalse(state.active());
        state = check(state, 400, SEVERE);
        assertTrue(state.active());
        assertEquals("confirmed shortage", state.evidence());
    }

    @Test
    void recoveryRequiresStableObservationsAndGapsCannotCompleteIt()
    {
        var state = check(check(check(EmergencyState.CLEAR, 0, SEVERE), 100, SEVERE), 200, SEVERE);
        assertTrue(state.active());
        state = check(state, 300, HEALTHY);
        state = check(state, 400, null);
        state = check(state, 500, HEALTHY);
        assertTrue(state.active());
        state = check(state, 600, SEVERE);
        state = check(state, 700, HEALTHY);
        state = check(state, 900, HEALTHY);
        assertTrue(state.active());
        state = check(state, 1_000, HEALTHY);
        assertFalse(state.active());
    }

    @Test
    void aNativeRaidActivatesImmediatelyAndAnUnloadedGapInvalidatesOldEvidence()
    {
        var state = check(EmergencyState.CLEAR, 100, new EmergencyDirector.Observation(true, true, "native raid"));
        assertTrue(state.active());
        assertFalse(check(state, 900, HEALTHY).active());
        state = check(EmergencyState.CLEAR, 100, SEVERE);
        assertFalse(check(state, 900, SEVERE).active());
        assertFalse(EmergencyDirector.serious(1, 4, 2, 4));
        assertFalse(EmergencyDirector.serious(2, 12, 2, 4));
        assertTrue(EmergencyDirector.serious(3, 12, 2, 4));
    }

    private static EmergencyState check(final EmergencyState state, final long time, final EmergencyDirector.Observation reading)
    {
        return state.observe(time, reading, 200, 300, 400);
    }
}
