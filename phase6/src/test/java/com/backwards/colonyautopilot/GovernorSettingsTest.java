// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import net.neoforged.neoforge.common.ModConfigSpec;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GovernorSettingsTest
{
    @Test
    void policyAndModeChoicesUseTheSameValidationForColonyOverridesAndServerDefaults()
    {
        assertChoices("strategy.policy", "balanced",
          List.of("balanced", "expansion", "self-sufficiency", "defensive", "education", "custom"));
        assertChoices("strategy.mode", "auto", List.of("auto", "advisory", "paused"));
        assertNull(ColonySettings.find("research.capstones"), "Unrestricted preset text keeps its original behavior");
    }

    @Test
    void defaultsAreOptInWithBoundedCustomPrioritiesAndSeparateDelegationForEachCategory()
    {
        final var enabled = ColonySettings.key("strategy.enabled");
        assertEquals(Boolean.FALSE, enabled.def());
        assertEquals(ColonySettings.Scope.COLONY, enabled.scope());
        assertEquals(9, AutopilotConfig.STRATEGY_DELEGATION.size());
        for (final var category : StrategicPolicy.Category.values())
        {
            final var delegation = ColonySettings.key(AutopilotConfig.pathOf(AutopilotConfig.STRATEGY_DELEGATION.get(category)));
            final var priority = ColonySettings.key(AutopilotConfig.pathOf(AutopilotConfig.STRATEGY_PRIORITIES.get(category)));
            assertEquals(ColonySettings.Scope.COLONY, delegation.scope());
            assertEquals(Boolean.TRUE, delegation.def());
            assertEquals(Boolean.FALSE, ColonySettings.parse(delegation, "false"));
            assertEquals(ColonySettings.Scope.COLONY, priority.scope());
            assertEquals(50, priority.def());
            assertTrue(ColonySettings.inRange(priority, ColonySettings.parse(priority, "0")));
            assertTrue(ColonySettings.inRange(priority, ColonySettings.parse(priority, "100")));
            assertFalse(ColonySettings.inRange(priority, ColonySettings.parse(priority, "-1")));
            assertFalse(ColonySettings.inRange(priority, ColonySettings.parse(priority, "101")));
        }
    }

    @Test
    void indexedServerHandlesStillPointToTheNativeSpecForEveryListedSetting()
    {
        for (final var key : ColonySettings.keys())
        {
            assertSame(AutopilotConfig.SPEC.getValues().get(key.path()), AutopilotConfig.serverConfig(key.path()), key.path());
        }
    }

    private static void assertChoices(final String path, final String defaultValue, final List<String> choices)
    {
        final var key = ColonySettings.key(path);
        assertEquals(ColonySettings.Scope.COLONY, key.scope());
        assertEquals(String.class, key.type());
        assertEquals(defaultValue, key.def());
        assertEquals(choices, ColonySettings.choices(path));
        final ModConfigSpec.ValueSpec serverSpec = AutopilotConfig.SPEC.getSpec().get(path);
        for (final String choice : choices)
        {
            assertEquals(choice, ColonySettings.parse(key, " " + choice + " "));
            assertTrue(serverSpec.test(choice));
        }
        assertThrows(IllegalArgumentException.class, () -> ColonySettings.parse(key, "unexpected"));
        assertFalse(serverSpec.test("unexpected"));
    }
}
