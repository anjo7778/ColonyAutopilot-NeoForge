// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import net.minecraft.world.item.Item;

import java.util.List;
import java.util.Map;

/** Structured observations from the systems that already own their forecasts. */
final class StrategicForecast
{
    record Economy(int projects, int studies, String buildingMaterials, String researchMaterials,
                   int reserveGaps, int workerSupplyGaps, int feasibleSupplyLines, boolean storageRoom, long sampledAt,
                   List<String> studyNames, Map<Item, Integer> reserveTargets, SupplyOutlook outlook,
                   Map<net.minecraft.core.BlockPos,Integer> kitchenFuel) {}

    record Workforce(int vacancies, int availableAdults, int reserve, int upcomingWorkplaces) {}

    record Settlement(int citizens, int adults, int employed, int spareBeds, int foodSources,
                      int workablePlots, int pendingBuildings, int roadSamples, List<String> localNeeds) {}

    record Roads(int loadedPieces, int separatedGroups, int nearestGap, boolean confirmedDamage) {}

    private StrategicForecast() {}
}
