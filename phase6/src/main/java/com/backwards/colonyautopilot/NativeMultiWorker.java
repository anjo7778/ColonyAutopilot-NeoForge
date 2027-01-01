// GPL-3.0
package com.backwards.colonyautopilot;

import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.jobs.ModJobs;
import com.minecolonies.core.colony.buildings.modules.BuildingModules;
import com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingFarmer;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingUniversity;
import com.minecolonies.core.util.BuildingUtils;

/** Opt-in staffing support for native jobs with verified parallel work. */
public final class NativeMultiWorker
{
    private NativeMultiWorker()
    {
    }

    public static int extraSlots(final IBuilding building, final WorkerBuildingModule module, final int maxAdditional)
    {
        if (maxAdditional <= 0 || !isSupported(building, module) || !building.canAssignCitizens()
          || UpgradeDirector.tornDown(building))
        {
            return 0;
        }
        if (BuilderCrewPolicy.supported(building, module))
        {
            return additionalCapacity(module.getModuleMax(), maxAdditional);
        }
        if (FarmTeamStaffing.supported(building, module))
        {
            return additionalCapacity(FarmTeamStaffing.workingLimit((BuildingFarmer) building), maxAdditional);
        }
        if (CourierTeamStaffing.supported(building, module))
        {
            return additionalCapacity(module.getModuleMax(), maxAdditional);
        }
        final int nativeLimit = Math.min(building.getBuildingLevel(), module.getModuleMax());
        return additionalCapacity(ProviderProgression.staffLimit(building, module, nativeLimit), maxAdditional);
    }

    public static boolean isSupported(final IBuilding building, final WorkerBuildingModule module)
    {
        return BuilderCrewPolicy.supported(building, module) && BuilderCrewPolicy.enabled(building.getColony())
          || FarmTeamStaffing.supported(building, module) && FarmTeamStaffing.enabled(building.getColony())
          || CourierHiring.enabled(building, module)
          || building instanceof BuildingUniversity && module != null && module.getJobEntry() == ModJobs.researcher.get()
            && building.getModules(WorkerBuildingModule.class).contains(module);
    }

    public static boolean canFillAdditional(final IBuilding building, final WorkerBuildingModule module, final int maxAdditional)
    {
        return canFillAdditional(building, module, maxAdditional, null);
    }

    static boolean canFillAdditional(final IBuilding building, final WorkerBuildingModule module, final int maxAdditional,
      final com.backwards.colonyautopilot.api.AddonApi.Region region)
    {
        final int capacity = extraSlots(building, module, maxAdditional);
        if (capacity == 0)
        {
            return false;
        }
        final int assigned = module.getAssignedCitizen().size();
        if (FarmTeamStaffing.supported(building, module))
        {
            final var farm = (BuildingFarmer) building;
            if (farm.getModule(BuildingModules.FARMER_FIELDS).assignManually() || NativeFarmTeams.operatingFields(farm) <= assigned)
            {
                return false;
            }
        }
        if (assigned == 0 || assigned > capacity || module.isFull()
              || !BuildingUtils.canAutoHire(building, module.getHiringMode(), module.getJobEntry()))
        {
            return false;
        }
        return !CourierTeamStaffing.supported(building, module) || CourierHiring.supportingWarehouse(module, region) != null;
    }

    static int additionalCapacity(final int nativeCapacity, final int maxAdditional)
    {
        return nativeCapacity <= 1 ? 0 : Math.clamp(maxAdditional, 0, nativeCapacity - 1);
    }
}
