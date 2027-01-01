// Colony Autopilot - created by Backwards - https://www.curseforge.com/members/backwards/projects - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import com.minecolonies.api.blocks.AbstractColonyBlock;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule;
import com.minecolonies.core.util.BuildingUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;

import java.util.HashMap;
import java.util.Map;

final class WorkplaceFeasibility
{
    private static final Map<Block, Boolean> STAFFED_TYPES = new HashMap<>();

    private WorkplaceFeasibility() {}

    static String placementHold(final IColony colony, final Block block)
    {
        if ((!AutopilotConfig.productionPlanning(colony) && !EmergencyDirector.enabled(colony) && !AdaptiveDevelopment.enabled(colony))
              || !AutopilotConfig.get(colony, AutopilotConfig.WORKPLACE_FEASIBILITY)
              || block == ModBlocks.blockHutBuilder || block == ModBlocks.blockHutUniversity || !(block instanceof AbstractColonyBlock<?> hut))
        {
            return null;
        }
        final boolean employs = STAFFED_TYPES.computeIfAbsent(block, ignored -> hut.getBuildingEntry()
          .produceBuilding(BlockPos.ZERO, colony).getModule(WorkerBuildingModule.class) != null);
        if (!employs)
        {
            return null;
        }
        final var census = colony.getCitizenManager();
        final var assignments = (WorkforceDirector.enabled(colony) || EmergencyDirector.enabled(colony)) && colony.getWorld() instanceof ServerLevel level
          ? WorkforceAssignments.get(level) : null;
        final int adults = (int) census.getCitizens().stream().filter(citizen -> assignments == null ? WorkforceDirector.availableAdult(colony, citizen)
            : WorkforceDirector.availableAdult(citizen, assignments, colony.getID()))
          .limit(16).count();
        int pending = 0;
        if (adults != 0)
        {
            for (final var building : colony.getServerBuildingManager().getBuildings().values())
            {
                if (UpgradeDirector.tornDown(building) || !building.getAllAssignedCitizen().isEmpty())
                {
                    continue;
                }
                if (building.getModules(WorkerBuildingModule.class).stream().anyMatch(module -> !module.isFull()
                     && BuildingUtils.canAutoHire(building, module.getHiringMode(), module.getJobEntry())))
                {
                    if (++pending >= adults)
                    {
                        break;
                    }
                }
            }
        }
        return staffingHold(adults, pending, census.getCurrentCitizenCount(), census.getMaxCitizens());
    }

    static String staffingHold(final int adults, final int pending, final int population, final int housingCapacity)
    {
        if (adults > pending)
        {
            return null;
        }
        if (adults == 0 && population >= housingCapacity)
        {
            return "housing room and an available adult worker";
        }
        return pending > 0 ? "an available adult after staffing the existing workplace" : "an available adult worker";
    }
}
