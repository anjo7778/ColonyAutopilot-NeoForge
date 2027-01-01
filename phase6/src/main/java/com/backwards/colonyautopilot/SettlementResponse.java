// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import java.util.Comparator;
import java.util.List;

/** Changes ordering among feasible peers only. Never grants permission or assigns a citizen. */
record SettlementResponse(Need need, int hungry, int present, int population, int capacity)
{
    enum Need { NORMAL, FOOD, HOUSING }
    static final SettlementResponse NORMAL = new SettlementResponse(Need.NORMAL, 0, 0, 0, 0);

    static SettlementResponse assess(boolean adaptive, boolean urgentCareOrDefense, boolean foodIncident,
        int hungry, int present, int population, int capacity, boolean residenceReady)
    {
        if (!adaptive || urgentCareOrDefense || population < 1 || present < 1 || present > population
              || hungry < 0 || hungry > present) { return NORMAL; }
        if (foodIncident || hungry >= 2 && hungry * 4L >= present && present * 2L >= population)
        {
            return new SettlementResponse(Need.FOOD, hungry, present, population, capacity);
        }
        // The existing planner must have found a permitted route. A full
        // Tavern alone cannot override food commissioning or workforce checks.
        if (residenceReady && population >= 4 && capacity > 0 && population >= capacity && hungry == 0 && present == population)
        {
            return new SettlementResponse(Need.HOUSING, hungry, present, population, capacity);
        }
        return NORMAL;
    }

    boolean supports(String id)
    {
        return switch (need)
        {
            case NORMAL -> false;
            case FOOD -> id.equals("focus/colonyautopilot:need/food") || id.equals("focus/colonyautopilot:need/food_delivery");
            case HOUSING -> id.equals("focus/colonyautopilot:need/housing");
        };
    }

    List<StrategicPolicy.Goal> order(List<StrategicPolicy.Goal> ranked)
    {
        if (need == Need.NORMAL) { return ranked; }
        // A stable sort preserves policy weights, native emergencies and order
        // within each service. No blocked candidate can jump the ready group.
        return ranked.stream().sorted(Comparator.comparing(StrategicPolicy.Goal::state)
            .thenComparing(StrategicPolicy.Goal::horizon)
            .thenComparing(g -> g.horizon() != StrategicPolicy.Horizon.DEVELOPMENT || !supports(g.id()))).toList();
    }

    String retain(String incumbent, List<StrategicPolicy.Goal> ordered)
    {
        if (incumbent == null || supports(incumbent)) { return incumbent; }
        var first = StrategicPolicy.next(ordered);
        return first.isPresent() && first.get().horizon() == StrategicPolicy.Horizon.DEVELOPMENT
            && supports(first.get().id()) ? null : incumbent;
    }

    String message()
    {
        return switch (need)
        {
            case FOOD -> hungry + " of " + present + " present residents below 6 food. Prioritize meals and delivery.";
            case HOUSING -> population + " residents for " + capacity + " places. Prioritize the housing prerequisite.";
            case NORMAL -> "";
        };
    }
}
