// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.crafting.ItemStorage;
import com.minecolonies.core.colony.buildings.modules.BuildingModules;
import com.minecolonies.core.colony.buildings.modules.CourierAssignmentModule;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingCook;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingDeliveryman;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingHospital;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingWareHouse;
import com.minecolonies.core.colony.jobs.JobCook;
import com.minecolonies.core.colony.jobs.JobDeliveryman;
import com.minecolonies.core.colony.jobs.JobHealer;
import com.minecolonies.core.colony.workorders.WorkOrderBuilding;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;

import java.util.Comparator;
import java.util.HashMap;
import java.util.List;

/** Checks continuity for native food and medical services before automatic upgrades. */
final class ServiceContinuity
{
    private static final int MAX_BUILDINGS = 320;
    private static final int MAX_ROUTE_CHECKS = 4;

    private ServiceContinuity() {}

    static String upgradeHold(final IColony colony, final IBuilding building)
    {
        if (!(colony.getWorld() instanceof ServerLevel level) || !AutopilotConfig.live(colony, AutopilotConfig.SERVICE_CONTINUITY)
              || building.getBuildingLevel() <= 0)
        {
            return null;
        }
        if (building.getClass() == BuildingHospital.class)
        {
            final var hospital = (BuildingHospital) building;
            if (!hospital.getPatients().isEmpty())
            {
                return "finish active Hospital treatment before upgrading";
            }
            if (staffed(hospital, level, JobHealer.class))
            {
                if (EmergencyDirector.active(colony, EmergencyDirector.Kind.MEDICAL))
                {
                    return "wait for the medical response to clear before upgrading the Hospital";
                }
                if (!linkedMedicalCover(colony, level, hospital))
                {
                    return "needs a reachable staffed Hospital with a free native bed and required remedies before upgrading";
                }
            }
        }
        if (building.getClass() == BuildingCook.class && staffed(building, level, JobCook.class))
        {
            final var restaurant = (BuildingCook) building;
            if (EmergencyDirector.active(colony, EmergencyDirector.Kind.FOOD))
            {
                return "finish the active food response before upgrading the Restaurant";
            }
            if (!linkedMealCover(colony, level, restaurant))
            {
                return "needs a reachable staffed Restaurant with prepared meals before upgrading";
            }
        }
        if (building.getClass() == BuildingDeliveryman.class && carryingAssignedDelivery(building))
        {
            return "finish claimed native deliveries before upgrading the Courier's Hut";
        }
        if (building.getClass() == BuildingWareHouse.class)
        {
            final var queue = building.getModule(BuildingModules.WAREHOUSE_REQUEST_QUEUE);
            final var couriers = building.getModule(CourierAssignmentModule.class);
            if (queue != null && !queue.getMutableRequestList().isEmpty()
                  || couriers != null && couriers.getAssignedCitizen().stream().anyMatch(ServiceContinuity::hasNativeDelivery))
            {
                return "finish queued and active native deliveries before upgrading the Warehouse";
            }
        }
        return null;
    }

    private static boolean carryingAssignedDelivery(final IBuilding hut)
    {
        return hut.getAllAssignedCitizen().stream().anyMatch(ServiceContinuity::hasNativeDelivery);
    }

    private static boolean hasNativeDelivery(final com.minecolonies.api.colony.ICitizenData worker)
    {
        return worker.getJob() instanceof JobDeliveryman job && !job.getTaskQueue().isEmpty();
    }

    private static boolean linkedMealCover(final IColony colony, final ServerLevel level, final BuildingCook restaurant)
    {
        final var buildings = colony.getServerBuildingManager().getBuildings();
        if (buildings.size() > MAX_BUILDINGS) { return false; }
        final var orders = colony.getWorkManager().getWorkOrdersOfType(WorkOrderBuilding.class);
        final int meals = Math.clamp(Math.ceilDiv(colony.getCitizenManager().getCurrentCitizenCount(), 4), 1, 16);
        final var oldMenu = restaurant.getModule(BuildingModules.RESTAURANT_MENU);
        final List<ItemStack> served = oldMenu == null ? List.of() : oldMenu.getMenu().stream()
          .map(ItemStorage::getItemStack).filter(stack -> EmergencySupplies.permittedMeal(restaurant, stack)).toList();
        return buildings.values().stream().filter(other -> other != restaurant && other.getClass() == BuildingCook.class)
          .map(BuildingCook.class::cast).filter(other -> staffed(other, level, JobCook.class)
            && !UpgradeDirector.hasOpenOrder(other, orders))
          .sorted(Comparator.comparingInt(other -> HousingCommutes.estimate(other.getID(), restaurant.getID())))
          .limit(MAX_ROUTE_CHECKS).anyMatch(other -> {
              final var menu = other.getModule(BuildingModules.RESTAURANT_MENU);
              return menu != null && EmergencySupplies.count(other, stack -> EmergencySupplies.permittedMeal(other, stack)
                && (served.isEmpty() || served.stream().anyMatch(old -> ItemStack.isSameItemSameComponents(old, stack)))
                && menu.getMenu().stream().anyMatch(item -> ItemStack.isSameItemSameComponents(item.getItemStack(), stack))) >= meals
                && HousingCommutes.route(level, restaurant.getID(), other.getID()).isPresent();
          });
    }

    private static boolean linkedMedicalCover(final IColony colony, final ServerLevel level, final BuildingHospital hospital)
    {
        final var buildings = colony.getServerBuildingManager().getBuildings();
        final var citizens = colony.getCitizenManager().getCitizens();
        if (buildings.size() > MAX_BUILDINGS || citizens.size() > 512) { return false; }
        final var orders = colony.getWorkManager().getWorkOrdersOfType(WorkOrderBuilding.class);
        final var remedies = new HashMap<ItemStorage, Integer>();
        for (final var citizen : citizens)
        {
            final var disease = citizen.getCitizenDiseaseHandler() == null ? null : citizen.getCitizenDiseaseHandler().getDisease();
            if (disease == null) { continue; }
            if (disease.cureItems().size() > 16) { return false; }
            for (final var cure : disease.cureItems())
            {
                remedies.merge(new ItemStorage(cure.getItemStack()), cure.getAmount(), Integer::sum);
            }
            if (remedies.size() > 16) { return false; }
        }
        TickBudget.spend(1 + (buildings.size() + citizens.size()) / 16);
        return buildings.values().stream().filter(other -> other != hospital && other.getClass() == BuildingHospital.class)
          .map(BuildingHospital.class::cast).filter(other -> staffed(other, level, JobHealer.class)
            && !UpgradeDirector.hasOpenOrder(other, orders))
          .sorted(Comparator.comparingInt(other -> HousingCommutes.estimate(other.getID(), hospital.getID())))
          .limit(MAX_ROUTE_CHECKS).anyMatch(other -> remedies.entrySet().stream().allMatch(need ->
            EmergencySupplies.count(other, stack -> ItemStack.isSameItemSameComponents(need.getKey().getItemStack(), stack)) >= need.getValue())
            && NativeWorkplaceReadiness.patientBeds(level, other, true) > 0
            && NativeWorkplaceReadiness.route(level, hospital.getID(), other.getID()));
    }

    private static boolean staffed(final IBuilding building, final ServerLevel level, final Class<?> job)
    {
        return building.getBuildingLevel() > 0 && !UpgradeDirector.tornDown(building) && level.isLoaded(building.getID())
          && building.getItemHandlerCap() != null && building.getAllAssignedCitizen().stream().anyMatch(worker ->
            worker.getWorkBuilding() == building && worker.getJob() != null && worker.getJob().getClass() == job
              && worker.getSaturation() >= 6 && SpecialistReadiness.activeWorker(level, worker)
              && worker.getEntity().filter(entity -> entity.getHealth() * 2 >= entity.getMaxHealth()).isPresent());
    }
}
