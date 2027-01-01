// GPL-3.0
package com.backwards.colonyautopilot;

import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.core.colony.buildings.AbstractBuilding;
import com.minecolonies.core.colony.buildings.modules.BuildingModules;
import com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingBlacksmith;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingKitchen;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingSawmill;

/** Extra native seats for exact workshops with independent authored work positions. */
public final class HandcraftTeamStaffing
{
    private HandcraftTeamStaffing() {}

    public interface SavedRoster
    {
        boolean colonyautopilot$managedHandcraftRoster();
    }

    static boolean enabled(final IColony colony)
    {
        return CooperationDirector.enabled(colony) && AutopilotConfig.get(colony, AutopilotConfig.COOP_WORKSHOPS)
          && AutopilotConfig.get(colony, AutopilotConfig.COOP_SAME_HUT_HANDCRAFT_TEAMS);
    }

    static WorkerBuildingModule workers(final IBuilding hut)
    {
        if (hut == null) { return null; }
        if (hut.getClass() == BuildingSawmill.class) { return hut.getModule(BuildingModules.SAWMILL_WORK); }
        if (hut.getClass() == BuildingKitchen.class) { return hut.getModule(BuildingModules.CHEF_WORK); }
        return hut.getClass() == BuildingBlacksmith.class ? hut.getModule(BuildingModules.BLACKSMITH_WORK) : null;
    }

    static int maximumCrew(final IBuilding hut)
    {
        return hut.getClass() == BuildingKitchen.class ? 4 : 3;
    }

    public static boolean supported(final IBuilding hut, final WorkerBuildingModule workers)
    {
        return workers != null && workers(hut) == workers;
    }

    public static boolean optionalHire(final WorkerBuildingModule workers)
    {
        return workers != null && supported(workers.getBuilding(), workers) && !workers.getAssignedCitizen().isEmpty()
          && enabled(workers.getBuilding().getColony());
    }

    static boolean guardsWork(final IBuilding hut, final WorkerBuildingModule workers)
    {
        return supported(hut, workers) && (enabled(hut.getColony()) || ((SavedRoster) workers).colonyautopilot$managedHandcraftRoster());
    }

    static int workingLimit(final IBuilding hut, final WorkerBuildingModule workers)
    {
        return workingLimitAtLevel(hut, workers, hut.getBuildingLevel());
    }

    /** Read-only capacity comparison; it does not change the hut's native level or provider state. */
    static int workingLimitAtLevel(final IBuilding hut, final WorkerBuildingModule workers, final int level)
    {
        final var colony = hut.getColony();
        if (!enabled(colony) || hut.isDeconstructed() || !ColonyPlanning.unlocked(colony, hut.getBuildingType().getBuildingBlock(), level))
        {
            return 1;
        }
        final boolean kitchen = hut.getClass() == BuildingKitchen.class;
        final var setting = switch (level)
        {
            case 3 -> kitchen ? AutopilotConfig.COOP_KITCHEN_TEAM_LEVEL_3 : AutopilotConfig.COOP_HANDCRAFT_TEAM_LEVEL_3;
            case 4 -> kitchen ? AutopilotConfig.COOP_KITCHEN_TEAM_LEVEL_4 : AutopilotConfig.COOP_HANDCRAFT_TEAM_LEVEL_4;
            case 5 -> kitchen ? AutopilotConfig.COOP_KITCHEN_TEAM_LEVEL_5 : AutopilotConfig.COOP_HANDCRAFT_TEAM_LEVEL_5;
            default -> null;
        };
        if (setting == null) { return 1; }
        final int limit = Math.min(AutopilotConfig.get(colony, setting), AutopilotConfig.get(colony, AutopilotConfig.COOP_MAX_WORKERS));
        return limit <= 1 ? 1 : ProviderProgression.staffLimitAtLevel(hut, workers, limit, level);
    }

    public static int capacity(final WorkerBuildingModule workers, final int nativeLimit, final boolean restoring)
    {
        final var hut = workers.getBuilding();
        if (!supported(hut, workers)) { return nativeLimit; }
        if (restoring && ((SavedRoster) workers).colonyautopilot$managedHandcraftRoster())
        {
            return Math.max(nativeLimit, Math.min(maximumCrew(hut), workers.getAssignedCitizen().size() + 1));
        }
        if (nativeLimit != 1) { return nativeLimit; }
        final int limit = workingLimit(hut, workers);
        return limit <= 1 ? nativeLimit : Math.max(nativeLimit, Math.min(limit, NativeHandcraftTeams.stations((AbstractBuilding) hut).size()));
    }
}
