// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import com.minecolonies.api.colony.IColony;

import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

final class GovernorSettings
{
    enum Mode
    {
        AUTO("auto"), ADVISORY("advisory"), PAUSED("paused");

        private final String key;

        Mode(final String key)
        {
            this.key = key;
        }

        String key()
        {
            return key;
        }

        static Mode parse(final String key)
        {
            for (final Mode mode : values())
            {
                if (mode.key.equals(key))
                {
                    return mode;
                }
            }
            return PAUSED;
        }
    }

    static final String POLICY_PATH = "strategy.policy";
    static final String MODE_PATH = "strategy.mode";
    static final int DEFAULT_PRIORITY = 50;
    private static final List<String> POLICY_CHOICES = Arrays.stream(StrategicPolicy.Policy.values()).map(StrategicPolicy.Policy::key).toList();
    private static final List<String> MODE_CHOICES = Arrays.stream(Mode.values()).map(Mode::key).toList();

    private GovernorSettings() {}

    static List<String> choices(final String path)
    {
        return switch (path)
        {
            case POLICY_PATH -> POLICY_CHOICES;
            case MODE_PATH -> MODE_CHOICES;
            default -> List.of();
        };
    }

    static boolean enabled(final IColony colony)
    {
        return AutopilotConfig.live(colony, AutopilotConfig.STRATEGY_ENABLED);
    }

    static Mode mode(final IColony colony)
    {
        return Mode.parse((String) ColonySettings.effective(colony, ColonySettings.key(MODE_PATH)));
    }

    static StrategicPolicy.Policy policy(final IColony colony)
    {
        final var selected = StrategicPolicy.Policy.parse((String) ColonySettings.effective(colony, ColonySettings.key(POLICY_PATH)));
        return selected == null ? StrategicPolicy.Policy.BALANCED : selected;
    }

    static boolean delegated(final IColony colony, final StrategicPolicy.Category category)
    {
        return AutopilotConfig.get(colony, AutopilotConfig.STRATEGY_DELEGATION.get(category));
    }

    static boolean permits(final IColony colony, final StrategicPolicy.Category category)
    {
        return !enabled(colony) || mode(colony) == Mode.AUTO && delegated(colony, category);
    }

    static Map<StrategicPolicy.Category, Integer> weights(final IColony colony)
    {
        final Map<StrategicPolicy.Category, Integer> weights = new EnumMap<>(StrategicPolicy.Category.class);
        AutopilotConfig.STRATEGY_PRIORITIES.forEach((category, value) -> weights.put(category, AutopilotConfig.get(colony, value)));
        return Map.copyOf(weights);
    }
}
