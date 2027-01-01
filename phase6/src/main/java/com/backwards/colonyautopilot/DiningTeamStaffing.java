// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.jobs.ModJobs;
import com.minecolonies.api.util.FoodUtils;
import com.minecolonies.core.colony.buildings.modules.BuildingModules;
import com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingCook;
import com.minecolonies.core.colony.jobs.JobCook;
import net.minecraft.world.item.ItemStack;

/** A single native Cook runs the furnace; other Cooks serve separate diners. */
public final class DiningTeamStaffing
{
    private DiningTeamStaffing() {}

    public interface SavedRoster
    {
        boolean colonyautopilot$managedDiningRoster();
    }

    private static boolean enabled(final IBuilding hut)
    {
        return CooperationDirector.enabled(hut.getColony())
          && AutopilotConfig.get(hut.getColony(), AutopilotConfig.COOP_SAME_HUT_DINING_TEAMS);
    }

    public static boolean supported(final IBuilding hut, final WorkerBuildingModule workers)
    {
        return hut != null && hut.getClass() == BuildingCook.class && workers != null && workers.getJobEntry() == ModJobs.cook.get()
          && hut.getModule(BuildingModules.COOK_WORK) == workers;
    }

    public static boolean optionalHire(final WorkerBuildingModule workers)
    {
        return workers != null && supported(workers.getBuilding(), workers) && enabled(workers.getBuilding()) && !workers.getAssignedCitizen().isEmpty();
    }

    public static int capacity(final WorkerBuildingModule workers, final int nativeLimit, final boolean restoring)
    {
        final var hut = workers.getBuilding();
        if (!supported(hut, workers)) { return nativeLimit; }
        if (restoring && ((SavedRoster) workers).colonyautopilot$managedDiningRoster())
        {
            return Math.max(nativeLimit, Math.min(4, workers.getAssignedCitizen().size() + 1));
        }
        if (nativeLimit != 1 || !enabled(hut) || hut.isDeconstructed()) { return nativeLimit; }
        final var setting = switch (hut.getBuildingLevel())
        {
            case 3 -> AutopilotConfig.COOP_DINING_TEAM_LEVEL_3;
            case 4 -> AutopilotConfig.COOP_DINING_TEAM_LEVEL_4;
            case 5 -> AutopilotConfig.COOP_DINING_TEAM_LEVEL_5;
            default -> null;
        };
        return setting == null ? nativeLimit : ProviderProgression.staffLimit(hut, workers,
          Math.min(AutopilotConfig.get(hut.getColony(), setting), AutopilotConfig.get(hut.getColony(), AutopilotConfig.COOP_MAX_WORKERS)));
    }

    public static boolean managed(final BuildingCook hut)
    {
        final var workers = hut.getModule(BuildingModules.COOK_WORK);
        return supported(hut, workers) && ((SavedRoster) workers).colonyautopilot$managedDiningRoster();
    }

    public static boolean assistant(final BuildingCook hut, final ICitizenData worker)
    {
        return managed(hut) && hut.getModule(BuildingModules.COOK_WORK).getFirstCitizen() != worker;
    }

    public static boolean enabledSeat(final BuildingCook hut, final ICitizenData worker)
    {
        final var workers = hut.getModule(BuildingModules.COOK_WORK);
        final int index = workers.getAssignedCitizen().indexOf(worker);
        return teamCanOperate(hut) && index >= 0 && index < workers.getModuleMax() && available(hut, worker);
    }

    public static boolean serve(final BuildingCook hut, final ICitizenData worker, final ICitizenData diner)
    {
        if (!managed(hut)) { return true; }
        if (diner == null || diner.getColony() != hut.getColony()) { return false; }
        final var workers = hut.getModule(BuildingModules.COOK_WORK);
        if (!teamCanOperate(hut)) { return worker == workers.getFirstCitizen(); }
        final var onDuty = workers.getAssignedCitizen().stream().limit(workers.getModuleMax())
          .filter(member -> available(hut, member)).toList();
        final var menu = hut.getModule(BuildingModules.RESTAURANT_MENU);
        final var stocked = onDuty.stream().filter(member -> menu != null
          && FoodUtils.hasBestOptionInInv(member.getInventory(), diner, menu.getMenu(), hut)).toList();
        final var available = stocked.isEmpty() ? onDuty : stocked;
        return !available.isEmpty() && available.get(Math.floorMod(diner.getId(), available.size())) == worker;
    }

    public static boolean teamCanOperate(final BuildingCook hut)
    {
        if (!managed(hut) || !enabled(hut)) { return false; }
        final var workers = hut.getModule(BuildingModules.COOK_WORK);
        final var primary = workers.getFirstCitizen();
        return primary != null && workers.getAssignedCitizen().size() >= 2 && workers.getModuleMax() >= 2
          && !WorkforceDirector.protectedEmployment(hut.getColony(), primary);
    }

    private static boolean available(final BuildingCook hut, final ICitizenData worker)
    {
        return worker != null && worker.getWorkBuilding() == hut && worker.getJob() != null && worker.getJob().getClass() == JobCook.class
          && !worker.isPaused() && (worker.getCitizenDiseaseHandler() == null || !worker.getCitizenDiseaseHandler().isSick())
          && worker.getEntity().filter(entity -> entity.isAlive()).isPresent() && !WorkforceDirector.protectedEmployment(hut.getColony(), worker);
    }

    public static void observedServing(final BuildingCook hut, final ItemStack meal, final int count)
    {
        OperatingReserves.served(hut, meal, count);
    }
}
