// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.jobs.ModJobs;
import com.minecolonies.core.colony.buildings.modules.BuildingModules;
import com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingDeliveryman;
import net.minecraft.world.item.ItemStack;

/** Native Warehouse queue claims remain per Courier job. */
public final class CourierTeamStaffing
{
    private CourierTeamStaffing() {}

    public interface SavedRoster
    {
        boolean colonyautopilot$managedCourierRoster();
    }

    static boolean enabled(final IBuilding hut)
    {
        return CooperationDirector.enabled(hut.getColony())
          && AutopilotConfig.get(hut.getColony(), AutopilotConfig.COOP_SAME_HUT_COURIER_TEAMS);
    }

    public static boolean supported(final IBuilding hut, final WorkerBuildingModule module)
    {
        return hut != null && hut.getClass() == BuildingDeliveryman.class && module != null && module.getJobEntry() == ModJobs.delivery.get()
          && module == hut.getModule(BuildingModules.COURIER_WORK);
    }

    public static int capacity(final WorkerBuildingModule workers, final int nativeLimit, final boolean restoring)
    {
        final var hut = workers.getBuilding();
        if (!supported(hut, workers)) { return nativeLimit; }
        if (restoring && ((SavedRoster) workers).colonyautopilot$managedCourierRoster())
        {
            return Math.max(nativeLimit, Math.min(4, workers.getAssignedCitizen().size() + 1));
        }
        if (nativeLimit != 1 || !enabled(hut) || hut.isDeconstructed()) { return nativeLimit; }
        final var setting = switch (hut.getBuildingLevel())
        {
            case 3 -> AutopilotConfig.COOP_COURIER_TEAM_LEVEL_3;
            case 4 -> AutopilotConfig.COOP_COURIER_TEAM_LEVEL_4;
            case 5 -> AutopilotConfig.COOP_COURIER_TEAM_LEVEL_5;
            default -> null;
        };
        return setting == null ? nativeLimit : ProviderProgression.staffLimit(hut, workers,
          Math.min(AutopilotConfig.get(hut.getColony(), setting), AutopilotConfig.get(hut.getColony(), AutopilotConfig.COOP_MAX_WORKERS)));
    }

    public static boolean optionalHire(final WorkerBuildingModule workers)
    {
        return workers != null && supported(workers.getBuilding(), workers) && enabled(workers.getBuilding()) && !workers.getAssignedCitizen().isEmpty();
    }

    public static boolean waitForNewDeliveries(final ICitizenData citizen)
    {
        if (citizen == null || !(citizen.getWorkBuilding() instanceof BuildingDeliveryman hut)) { return false; }
        final var workers = hut.getModule(BuildingModules.COURIER_WORK);
        return supported(hut, workers) && ((SavedRoster) workers).colonyautopilot$managedCourierRoster()
          && workers.getAssignedCitizen().indexOf(citizen) >= workers.getModuleMax();
    }

    public static boolean delivering(final BuildingDeliveryman hut, final ItemStack stack)
    {
        return CourierMealCustody.protects(hut, stack);
    }
}
