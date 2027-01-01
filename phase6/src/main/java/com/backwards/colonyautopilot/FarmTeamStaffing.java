// GPL-3.0
package com.backwards.colonyautopilot;

import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.jobs.ModJobs;
import com.minecolonies.core.colony.buildings.modules.BuildingModules;
import com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingFarmer;

/** Limits seats for the verified native Farm worker module. Native roster and hiring APIs retain ownership. */
public final class FarmTeamStaffing
{
    private static final int MAX_FARMERS = 4;

    private FarmTeamStaffing() {}

    public interface SavedRoster
    {
        boolean colonyautopilot$managedFarmRoster();
    }

    public static boolean enabled(final IColony colony)
    {
        return CooperationDirector.enabled(colony) && AutopilotConfig.get(colony, AutopilotConfig.COOP_FARMS)
          && AutopilotConfig.get(colony, AutopilotConfig.COOP_SAME_HUT_FARM_TEAMS);
    }

    public static boolean supported(final IBuilding farm, final WorkerBuildingModule workers)
    {
        return farm != null && farm.getClass() == BuildingFarmer.class && workers != null && workers.getJobEntry() == ModJobs.farmer.get()
          && farm.getModule(BuildingModules.FARMER_CRAFT) == workers;
    }

    public static boolean guardsWork(final BuildingFarmer farm)
    {
        final var workers = farm.getModule(BuildingModules.FARMER_CRAFT);
        return supported(farm, workers) && (enabled(farm.getColony()) || ((SavedRoster) workers).colonyautopilot$managedFarmRoster());
    }

    public static int workingLimit(final BuildingFarmer farm)
    {
        final var workers = farm.getModule(BuildingModules.FARMER_CRAFT);
        return Math.min(workers.getModuleMax(), AutopilotConfig.get(farm.getColony(), AutopilotConfig.COOP_MAX_WORKERS));
    }

    public static boolean optionalHire(final WorkerBuildingModule workers)
    {
        return workers != null && supported(workers.getBuilding(), workers) && !workers.getAssignedCitizen().isEmpty()
          && enabled(workers.getBuilding().getColony());
    }

    public static int capacity(final WorkerBuildingModule workers, final int nativeLimit, final boolean restoring)
    {
        final var farm = workers.getBuilding();
        if (!supported(farm, workers)) { return nativeLimit; }
        if (restoring && ((SavedRoster) workers).colonyautopilot$managedFarmRoster())
        {
            // A reduced ceiling closes future vacancies. The native residents array still restores earlier workers.
            return Math.max(nativeLimit, Math.min(MAX_FARMERS, workers.getAssignedCitizen().size() + 1));
        }
        if (nativeLimit != 1 || !enabled(farm.getColony()) || farm.isDeconstructed()) { return nativeLimit; }
        final var setting = switch (farm.getBuildingLevel())
        {
            case 2 -> AutopilotConfig.COOP_FARM_TEAM_LEVEL_2;
            case 3 -> AutopilotConfig.COOP_FARM_TEAM_LEVEL_3;
            case 4 -> AutopilotConfig.COOP_FARM_TEAM_LEVEL_4;
            case 5 -> AutopilotConfig.COOP_FARM_TEAM_LEVEL_5;
            default -> null;
        };
        return setting == null ? nativeLimit : ProviderProgression.staffLimit(farm, workers, AutopilotConfig.get(farm.getColony(), setting));
    }
}
