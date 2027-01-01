// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import static com.backwards.colonyautopilot.SpecialistReadiness.Cause;
import static com.backwards.colonyautopilot.SpecialistReadiness.Hold;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SpecialistReadinessTest
{
    @Test
    void classifiesWorkplaceHoldsWithoutSearchingForEnglishWords()
    {
        assertEquals(SupplyChain.State.BLOCKED_BY_PROGRESSION,
          ProductionRecipes.unavailable(Set.of(new Hold(Cause.TOOL, "werkzeug fehlt"))).fallback());
        assertEquals(SupplyChain.State.PLAYER_ACTION_REQUIRED,
          ProductionRecipes.unavailable(Set.of(new Hold(Cause.STYLE, "restore the hut's recorded style"))).fallback());
        assertEquals(SupplyChain.State.UNKNOWN,
          ProductionRecipes.unavailable(Set.of(new Hold(Cause.UNSUPPORTED, "a registry entry is not a working producer"))).fallback());
    }

    @Test
    void keepsActionableHoldsAndNoCandidateForAnUnavailableSpecialist()
    {
        final Set<Hold> holds = new LinkedHashSet<>(List.of(new Hold(Cause.NOT_LOADED, "hut unloaded"),
          new Hold(Cause.RESEARCH, "unlock first"), new Hold(Cause.STYLE, "restore recorded pack"),
          new Hold(Cause.UNSUPPORTED, "another route was unknown")));
        final var result = ProductionRecipes.unavailable(holds);
        assertTrue(result.options().isEmpty());
        assertEquals(SupplyChain.State.BLOCKED_BY_PROGRESSION, result.fallback());
        assertEquals("unlock first · restore recorded pack · hut unloaded", result.reason());
    }
}
