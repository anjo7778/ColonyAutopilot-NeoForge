// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.requestsystem.requestable.Tool;
import com.minecolonies.api.equipment.ModEquipmentTypes;
import com.minecolonies.core.colony.buildingextensions.FarmField;
import com.minecolonies.core.colony.buildings.modules.BuildingExtensionsModule;
import com.minecolonies.core.colony.buildings.modules.BuildingModules;
import com.minecolonies.core.colony.buildings.modules.BuildingStatisticsModule;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingCook;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingFarmer;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingFisherman;
import com.minecolonies.core.colony.jobs.JobCook;
import com.minecolonies.core.colony.jobs.JobFarmer;
import com.minecolonies.core.colony.jobs.JobFisherman;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.item.ItemStack;

import java.util.Comparator;
import java.util.List;
import java.util.function.Predicate;

/** Diagnoses current native food workplaces when shortages create an adaptive development goal. */
final class FoodCommissioning
{
    private static final int MAX_WORKPLACES = 6;
    private static final int MAX_FIELDS = 8;

    enum State { ACTIVE, WAITING, BLOCKED, UNVERIFIED }

    record Reading(State state, String detail) {}

    private static final Reading UNSUPPORTED = new Reading(State.UNVERIFIED,
      "check existing food workplaces and deliveries. No supported Farm, Fisherman's Hut or Restaurant was verified");

    private FoodCommissioning() {}

    static String describe(final ServerLevel level, final List<IBuilding> buildings)
    {
        return buildings.stream().filter(FoodCommissioning::supported).sorted(Comparator.comparing(IBuilding::getID))
          .limit(MAX_WORKPLACES).map(hut -> inspect(level, hut)).min(Comparator.comparing(Reading::state)).orElse(UNSUPPORTED).detail();
    }

    static boolean supported(final IBuilding hut)
    {
        return hut.getClass() == BuildingFarmer.class || hut.getClass() == BuildingFisherman.class || hut.getClass() == BuildingCook.class;
    }

    static Reading trackedWorkplace(final ServerLevel level, final IBuilding hut)
    {
        return supported(hut) ? inspect(level, hut) : null;
    }

    private static Reading inspect(final ServerLevel level, final IBuilding hut)
    {
        final String name = SiteSelector.plainName(hut) + " at " + hut.getID().toShortString();
        if (!level.isLoaded(hut.getID())) { return new Reading(State.UNVERIFIED, name + " is unloaded"); }
        if (hut.getBuildingLevel() < 1) { return new Reading(State.WAITING, name + " awaits native construction"); }
        final String missingPack = ColonyStylePolicy.recordedPackHold(hut);
        if (missingPack != null) { return new Reading(State.BLOCKED, name + " " + missingPack); }
        if (!ColonyPlanning.unlocked(hut.getColony(), hut.getBuildingType().getBuildingBlock(), hut.getBuildingLevel()))
        {
            return new Reading(State.BLOCKED, name + " is research-locked");
        }
        final Class<?> profession = hut instanceof BuildingFarmer ? JobFarmer.class
          : hut instanceof BuildingFisherman ? JobFisherman.class : JobCook.class;
        final List<ICitizenData> roster = hut.getAllAssignedCitizen().stream()
          .filter(worker -> worker.getWorkBuilding() == hut && worker.getJob() != null && worker.getJob().getClass() == profession).toList();
        if (roster.isEmpty())
        {
            final String role = hut instanceof BuildingFarmer ? "Farmer" : hut instanceof BuildingFisherman ? "Fisherman" : "Cook";
            return new Reading(State.BLOCKED, name + " needs an assigned " + role);
        }
        final List<ICitizenData> workers = roster.stream().filter(worker -> SpecialistReadiness.activeWorker(level, worker)).toList();
        if (workers.isEmpty()) { return new Reading(State.BLOCKED, name + " needs an available, healthy worker"); }
        return switch (hut)
        {
            case BuildingFarmer farm -> farm(level, farm, name, workers);
            case BuildingFisherman fishery -> fishery(level, fishery, name, workers);
            case BuildingCook restaurant -> restaurant(restaurant, name);
            default -> UNSUPPORTED;
        };
    }

    static List<FarmField> configuredFields(ServerLevel level,BuildingFarmer farm){
        var module=farm.getModule(BuildingExtensionsModule.class);
        return module==null?List.of():module.getOwnedExtensions().stream().filter(FarmField.class::isInstance)
            .map(FarmField.class::cast).limit(MAX_FIELDS)
            .filter(field->NativeFarmTeams.observableCommissioningField(farm,level,field)).toList();
    }

    private static Reading farm(final ServerLevel level, final BuildingFarmer farm, final String name, final List<ICitizenData> workers)
    {
        final var available = configuredFields(level,farm);
        if (available.isEmpty()) { return new Reading(State.BLOCKED, name + " needs a loaded, configured native field within colony claims"); }
        final var hoe = new Tool(ModEquipmentTypes.hoe.get(), 0, farm.getMaxEquipmentLevel());
        if (workers.stream().noneMatch(worker -> ToolIncidents.hasTool(worker, hoe)))
        {
            return new Reading(State.BLOCKED, name + " needs a compatible hoe");
        }
        final var supplied = available.stream().filter(field -> field.getFieldStage() == FarmField.Stage.PLANTED
          || EmergencySupplies.count(farm, stack -> ItemStack.isSameItemSameComponents(field.getSeed(), stack)) > 0)
          .min(Comparator.comparingInt(field -> HousingCommutes.estimate(farm.getID(), field.getPosition())));
        if (supplied.isEmpty()) { return new Reading(State.BLOCKED, name + " needs the configured seed for its native field"); }
        TickBudget.spend(4);
        if (HousingCommutes.route(level, farm.getID(), supplied.get().getPosition()).isEmpty())
        {
            return new Reading(State.UNVERIFIED, name + " has a configured field, but its loaded walking route is unverified");
        }
        return productionEvidence(farm, name, "waiting for observed native harvest");
    }

    private static Reading fishery(final ServerLevel level, final BuildingFisherman fishery, final String name, final List<ICitizenData> workers)
    {
        final var rod = new Tool(ModEquipmentTypes.fishing_rod.get(), 0, fishery.getMaxEquipmentLevel());
        if (workers.stream().noneMatch(worker -> ToolIncidents.hasTool(worker, rod)))
        {
            return new Reading(State.BLOCKED, name + " needs a compatible fishing rod");
        }
        final boolean selectedWater = workers.stream().filter(worker -> ToolIncidents.hasTool(worker, rod)).anyMatch(worker -> {
            final var water = ((JobFisherman) worker.getJob()).getWater();
            return water != null && level.isLoaded(water.getA()) && level.isLoaded(water.getB())
              && level.getFluidState(water.getA()).is(FluidTags.WATER);
        });
        return selectedWater ? productionEvidence(fishery, name, "awaiting native fishing output")
          : new Reading(State.WAITING, name + " is searching for reachable water");
    }

    private static Reading restaurant(final BuildingCook hut, final String name)
    {
        final var menu = hut.getModule(BuildingModules.RESTAURANT_MENU);
        final var meals = menu == null ? List.<ItemStack>of() : menu.getMenu().stream().map(item -> item.getItemStack())
          .filter(stack -> EmergencySupplies.permittedMeal(hut, stack)).toList();
        if (meals.isEmpty()) { return new Reading(State.BLOCKED, name + " needs a permitted meal on its native menu"); }
        final Predicate<ItemStack> onMenu = stack -> meals.stream().anyMatch(meal -> ItemStack.isSameItemSameComponents(meal, stack));
        if (hut.getItemHandlerCap() != null && EmergencySupplies.count(hut, onMenu) > 0)
        {
            return new Reading(State.ACTIVE, name + " has a permitted meal in observed stock. Check native meal access");
        }
        return new Reading(State.WAITING, name + " has a menu and needs meal supplies or native cooking output");
    }

    private static Reading productionEvidence(final IBuilding hut, final String name, final String waiting)
    {
        final var statistics = hut.getModule(BuildingStatisticsModule.class);
        return statistics != null && ProductionMonitoring.totalOutput(statistics) > 0
          ? new Reading(State.ACTIVE, name + " has recorded native output. Check current stock, meal processing and delivery")
          : new Reading(State.WAITING, name + " has basic operating requirements. " + waiting);
    }
}
