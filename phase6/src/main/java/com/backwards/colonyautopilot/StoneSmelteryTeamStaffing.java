// GPL-3.0
package com.backwards.colonyautopilot;

import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.jobs.ModJobs;
import com.minecolonies.core.colony.buildings.modules.BuildingModules;
import com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingStoneSmeltery;

/** Native worker seats for workshops with verifiable separate furnace access. */
public final class StoneSmelteryTeamStaffing
{
    private static final int MAX_WORKERS = 3;

    private StoneSmelteryTeamStaffing() {}

    public interface SavedRoster
    {
        boolean colonyautopilot$managedStoneSmelteryRoster();
    }

    public static boolean enabled(final IColony colony)
    {
        return CooperationDirector.enabled(colony) && AutopilotConfig.get(colony, AutopilotConfig.COOP_WORKSHOPS)
          && AutopilotConfig.get(colony, AutopilotConfig.COOP_SAME_HUT_STONE_SMELTERY_TEAMS);
    }

    public static boolean supported(final IBuilding hut, final WorkerBuildingModule workers)
    {
        return hut != null && hut.getClass() == BuildingStoneSmeltery.class && workers != null
          && workers.getJobEntry() == ModJobs.stoneSmeltery.get() && hut.getModule(BuildingModules.STONESMELTER_WORK) == workers;
    }

    public static boolean guardsWork(final BuildingStoneSmeltery hut)
    {
        final var workers = hut.getModule(BuildingModules.STONESMELTER_WORK);
        return supported(hut, workers) && (enabled(hut.getColony()) || ((SavedRoster) workers).colonyautopilot$managedStoneSmelteryRoster());
    }

    public static boolean optionalHire(final WorkerBuildingModule workers)
    {
        return workers != null && supported(workers.getBuilding(), workers) && !workers.getAssignedCitizen().isEmpty()
          && enabled(workers.getBuilding().getColony());
    }

    public static int workingLimit(final BuildingStoneSmeltery hut)
    {
        final var workers = hut.getModule(BuildingModules.STONESMELTER_WORK);
        if (!enabled(hut.getColony()) || hut.isDeconstructed()
              || !ColonyPlanning.unlocked(hut.getColony(), hut.getBuildingType().getBuildingBlock(), hut.getBuildingLevel()))
        {
            return 1;
        }
        final var setting = switch (hut.getBuildingLevel())
        {
            case 3 -> AutopilotConfig.COOP_STONE_SMELTERY_TEAM_LEVEL_3;
            case 4 -> AutopilotConfig.COOP_STONE_SMELTERY_TEAM_LEVEL_4;
            case 5 -> AutopilotConfig.COOP_STONE_SMELTERY_TEAM_LEVEL_5;
            default -> null;
        };
        if (setting == null) { return 1; }
        final var colony = hut.getColony();
        final int limit = Math.min(AutopilotConfig.get(colony, setting), AutopilotConfig.get(colony, AutopilotConfig.COOP_MAX_WORKERS));
        return limit <= 1 ? 1 : ProviderProgression.staffLimit(hut, workers, limit);
    }

    public static int capacity(final WorkerBuildingModule workers, final int nativeLimit, final boolean restoring)
    {
        final var hut = workers.getBuilding();
        if (!supported(hut, workers)) { return nativeLimit; }
        if (restoring && ((SavedRoster) workers).colonyautopilot$managedStoneSmelteryRoster())
        {
            return Math.max(nativeLimit, Math.min(MAX_WORKERS, workers.getAssignedCitizen().size() + 1));
        }
        if (nativeLimit != 1) { return nativeLimit; }
        final var workshop = (BuildingStoneSmeltery) hut;
        final int limit = workingLimit(workshop);
        return limit <= 1 ? nativeLimit : Math.min(limit, NativeStoneSmelteryTeams.readySeats(workshop));
    }
}
