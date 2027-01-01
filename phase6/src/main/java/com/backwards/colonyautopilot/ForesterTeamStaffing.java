// GPL-3.0
package com.backwards.colonyautopilot;

import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.jobs.ModJobs;
import com.minecolonies.core.colony.buildings.modules.BuildingModules;
import com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingLumberjack;

/** Seat limits for the verified native Forester worker module. The native roster owns employment. */
public final class ForesterTeamStaffing
{
    private static final int MAX_FORESTERS = 3;

    private ForesterTeamStaffing() {}

    public interface SavedRoster
    {
        boolean colonyautopilot$managedForesterRoster();
    }

    public static boolean enabled(final IColony colony)
    {
        return CooperationDirector.enabled(colony) && AutopilotConfig.get(colony, AutopilotConfig.COOP_FORESTRY)
          && AutopilotConfig.get(colony, AutopilotConfig.COOP_SAME_HUT_FORESTER_TEAMS);
    }

    public static boolean supported(final IBuilding hut, final WorkerBuildingModule workers)
    {
        return hut != null && hut.getClass() == BuildingLumberjack.class && workers != null && workers.getJobEntry() == ModJobs.lumberjack.get()
          && hut.getModule(BuildingModules.FORESTER_WORK) == workers;
    }

    public static boolean guardsWork(final BuildingLumberjack hut)
    {
        final var workers = hut.getModule(BuildingModules.FORESTER_WORK);
        return supported(hut, workers) && (enabled(hut.getColony()) || ((SavedRoster) workers).colonyautopilot$managedForesterRoster());
    }

    public static int workingLimit(final BuildingLumberjack hut)
    {
        final var workers = hut.getModule(BuildingModules.FORESTER_WORK);
        return Math.min(workers.getModuleMax(), AutopilotConfig.get(hut.getColony(), AutopilotConfig.COOP_MAX_WORKERS));
    }

    public static boolean optionalHire(final WorkerBuildingModule workers)
    {
        return workers != null && supported(workers.getBuilding(), workers) && !workers.getAssignedCitizen().isEmpty()
          && enabled(workers.getBuilding().getColony());
    }

    public static int capacity(final WorkerBuildingModule workers, final int nativeLimit, final boolean restoring)
    {
        final var hut = workers.getBuilding();
        if (!supported(hut, workers)) { return nativeLimit; }
        if (restoring && ((SavedRoster) workers).colonyautopilot$managedForesterRoster())
        {
            return Math.max(nativeLimit, Math.min(MAX_FORESTERS, workers.getAssignedCitizen().size() + 1));
        }
        if (nativeLimit != 1 || !enabled(hut.getColony()) || hut.isDeconstructed()) { return nativeLimit; }
        final var setting = switch (hut.getBuildingLevel())
        {
            case 3 -> AutopilotConfig.COOP_FORESTER_TEAM_LEVEL_3;
            case 4 -> AutopilotConfig.COOP_FORESTER_TEAM_LEVEL_4;
            case 5 -> AutopilotConfig.COOP_FORESTER_TEAM_LEVEL_5;
            default -> null;
        };
        return setting == null ? nativeLimit : ProviderProgression.staffLimit(hut, workers, AutopilotConfig.get(hut.getColony(), setting));
    }
}
