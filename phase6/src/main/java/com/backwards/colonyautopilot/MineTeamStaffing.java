// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.jobs.ModJobs;
import com.minecolonies.core.colony.buildings.modules.BuildingModules;
import com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingMiner;
import com.minecolonies.core.colony.jobs.JobMiner;

/** Native Mines employ the crew. Only the first native Miner may operate the shared structure cursor. */
public final class MineTeamStaffing
{
    private static final int MAX_MINERS = 4;

    private MineTeamStaffing() {}

    public interface SavedRoster
    {
        boolean colonyautopilot$managedMineRoster();
    }

    public static boolean enabled(final IColony colony)
    {
        return CooperationDirector.enabled(colony) && AutopilotConfig.get(colony, AutopilotConfig.COOP_MINE_BRANCHES)
          && AutopilotConfig.get(colony, AutopilotConfig.COOP_SAME_HUT_MINE_TEAMS)
          && AutopilotConfig.get(colony, AutopilotConfig.COOP_MAX_WORKERS) >= 2;
    }

    public static boolean supported(final IBuilding hut, final WorkerBuildingModule workers)
    {
        return hut != null && hut.getClass() == BuildingMiner.class && workers != null && workers.getJobEntry() == ModJobs.miner.get()
          && hut.getModule(BuildingModules.MINER_WORK) == workers;
    }

    public static boolean optionalHire(final WorkerBuildingModule workers)
    {
        return workers != null && supported(workers.getBuilding(), workers) && workers.getFirstCitizen() != null
          && enabled(workers.getBuilding().getColony());
    }

    public static int capacity(final WorkerBuildingModule workers, final int nativeLimit, final boolean restoring)
    {
        final var hut = workers.getBuilding();
        if (!supported(hut, workers)) { return nativeLimit; }
        if (restoring && ((SavedRoster) workers).colonyautopilot$managedMineRoster())
        {
            return Math.max(nativeLimit, Math.min(MAX_MINERS, workers.getAssignedCitizen().size() + 1));
        }
        if (nativeLimit != 1 || !enabled(hut.getColony()) || hut.isDeconstructed()
              || hut.getModule(BuildingModules.QUARRIER_WORK).getFirstCitizen() != null)
        {
            return nativeLimit;
        }
        final var setting = switch (hut.getBuildingLevel())
        {
            case 3 -> AutopilotConfig.COOP_MINE_TEAM_LEVEL_3;
            case 4 -> AutopilotConfig.COOP_MINE_TEAM_LEVEL_4;
            case 5 -> AutopilotConfig.COOP_MINE_TEAM_LEVEL_5;
            default -> null;
        };
        return setting == null ? nativeLimit : ProviderProgression.staffLimit(hut, workers, AutopilotConfig.get(hut.getColony(), setting));
    }

    static boolean hasCrew(final BuildingMiner hut)
    {
        if (hut.getClass() != BuildingMiner.class) { return false; }
        final var workers = hut.getModule(BuildingModules.MINER_WORK);
        return supported(hut, workers) && workers.getAssignedCitizen().size() > 1
          && (enabled(hut.getColony()) || ((SavedRoster) workers).colonyautopilot$managedMineRoster());
    }

    public static boolean assistant(final ICitizenData citizen)
    {
        if (citizen == null || citizen.getJob() == null || citizen.getJob().getClass() != JobMiner.class
              || !(citizen.getWorkBuilding() instanceof BuildingMiner hut) || hut.getClass() != BuildingMiner.class)
        {
            return false;
        }
        final var workers = hut.getModule(BuildingModules.MINER_WORK);
        return workers.getFirstCitizen() != citizen && workers.hasAssignedCitizen(citizen)
          && (((SavedRoster) workers).colonyautopilot$managedMineRoster() || enabled(hut.getColony()));
    }

    static int workingLimit(final BuildingMiner hut)
    {
        return Math.min(hut.getModule(BuildingModules.MINER_WORK).getModuleMax(),
          AutopilotConfig.get(hut.getColony(), AutopilotConfig.COOP_MAX_WORKERS));
    }
}
