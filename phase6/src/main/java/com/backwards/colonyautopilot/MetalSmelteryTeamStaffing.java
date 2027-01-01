// GPL-3.0
package com.backwards.colonyautopilot;

import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.jobs.ModJobs;
import com.minecolonies.core.colony.buildings.modules.BuildingModules;
import com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingSmeltery;

/** Seats one optional regular Smeltery worker only when another native furnace remains for the primary. */
public final class MetalSmelteryTeamStaffing
{
    private static final int MAX_WORKERS = 2;

    private MetalSmelteryTeamStaffing() {}

    public interface SavedRoster
    {
        boolean colonyautopilot$managedMetalSmelteryRoster();
    }

    public static boolean enabled(final IColony colony)
    {
        return CooperationDirector.enabled(colony) && AutopilotConfig.get(colony, AutopilotConfig.COOP_WORKSHOPS)
          && AutopilotConfig.get(colony, AutopilotConfig.COOP_SAME_HUT_METAL_SMELTERY_TEAMS);
    }

    public static boolean supported(final IBuilding hut, final WorkerBuildingModule workers)
    {
        return hut != null && hut.getClass() == BuildingSmeltery.class && workers != null
          && workers.getJobEntry() == ModJobs.smelter.get() && hut.getModule(BuildingModules.SMELTER_WORK) == workers;
    }

    public static boolean optionalHire(final WorkerBuildingModule workers)
    {
        return workers != null && supported(workers.getBuilding(), workers) && !workers.getAssignedCitizen().isEmpty()
          && enabled(workers.getBuilding().getColony());
    }

    static int workingLimit(final BuildingSmeltery hut, final WorkerBuildingModule workers)
    {
        final var colony = hut.getColony();
        if (!enabled(colony) || hut.isDeconstructed() || hut.getBuildingLevel() < 3
              || AutopilotConfig.get(colony, AutopilotConfig.COOP_MAX_WORKERS) < MAX_WORKERS
              || !ColonyPlanning.unlocked(colony, hut.getBuildingType().getBuildingBlock(), hut.getBuildingLevel()))
        {
            return 1;
        }
        return ProviderProgression.staffLimit(hut, workers, MAX_WORKERS);
    }

    public static int capacity(final WorkerBuildingModule workers, final int nativeLimit, final boolean restoring)
    {
        final var hut = workers.getBuilding();
        if (!supported(hut, workers)) { return nativeLimit; }
        if (restoring && ((SavedRoster) workers).colonyautopilot$managedMetalSmelteryRoster())
        {
            return Math.max(nativeLimit, Math.min(MAX_WORKERS, workers.getAssignedCitizen().size() + 1));
        }
        if (nativeLimit != 1) { return nativeLimit; }
        final var smeltery = (BuildingSmeltery) hut;
        return workingLimit(smeltery, workers) == MAX_WORKERS && NativeMetalSmelteryTeams.hasRoom(smeltery)
          ? MAX_WORKERS : nativeLimit;
    }

    public static boolean assistant(final BuildingSmeltery hut, final ICitizenData citizen)
    {
        final var workers = hut.getModule(BuildingModules.SMELTER_WORK);
        return citizen != null && supported(hut, workers) && workers.getFirstCitizen() != citizen && workers.getAssignedCitizen().contains(citizen)
          && ((SavedRoster) workers).colonyautopilot$managedMetalSmelteryRoster();
    }
}
