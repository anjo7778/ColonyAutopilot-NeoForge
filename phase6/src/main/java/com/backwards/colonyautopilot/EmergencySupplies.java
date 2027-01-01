// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.requestsystem.requestable.IDeliverable;
import com.minecolonies.api.colony.requestsystem.requestable.StackList;
import com.minecolonies.api.crafting.ItemStorage;
import com.minecolonies.api.items.ModItems;
import com.minecolonies.api.research.util.ResearchConstants;
import com.minecolonies.api.util.FoodUtils;
import com.minecolonies.core.colony.buildings.modules.BuildingModules;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingCook;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingHospital;
import com.minecolonies.core.colony.jobs.JobCook;
import com.minecolonies.core.colony.jobs.JobHealer;
import com.minecolonies.core.colony.jobs.guard.JobCavalry;
import com.minecolonies.core.colony.jobs.guard.JobHuscarl;
import com.minecolonies.core.colony.jobs.guard.JobKnight;
import com.minecolonies.core.colony.jobs.guard.JobMarksman;
import com.minecolonies.core.colony.jobs.guard.JobRanger;
import com.minecolonies.core.datalistener.DiseasesListener;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.items.IItemHandler;

import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/** Supplies verified native service destinations through the request system. */
final class EmergencySupplies
{
    static final int MAX_CITIZENS = 512;
    private static final int MAX_BUILDINGS = 512;
    private static final int MAX_REQUESTS_PER_SERVICE = 96;
    private static final int MAX_INVENTORY_SLOTS = 3072;
    private static final int MAX_BATCH = 16;
    private static final int MAX_DISEASE_ITEMS = 16;
    private static final int MAX_MEAL_ALTERNATIVES = 3;
    private static final String RESPONSE_PREFIX = LogisticsPriority.RESPONSE_PREFIX;

    private EmergencySupplies() {}

    record Order(IBuilding destination, ItemStack item, int shortage, String purpose) {}

    record Review(List<Order> orders, List<String> status)
    {
        static final Review INACTIVE = new Review(List.of(), List.of());
    }

    static void addReserveFloors(final IColony colony, final Map<Item, Integer> floors)
    {
        if (!EmergencyDirector.enabled(colony))
        {
            return;
        }
        final var buildings = colony.getServerBuildingManager().getBuildings();
        if (buildings.size() > MAX_BUILDINGS || colony.getCitizenManager().getCurrentCitizenCount() > MAX_CITIZENS)
        {
            return;
        }
        if (buildings.values().stream().anyMatch(building -> building instanceof BuildingHospital && building.getBuildingLevel() > 0
              && !UpgradeDirector.tornDown(building)))
        {
            DiseasesListener.getDiseases().stream().flatMap(disease -> disease.cureItems().stream())
              .limit(MAX_DISEASE_ITEMS).filter(EmergencySupplies::plain)
              .forEach(cure -> floors.merge(cure.getItem(), Math.clamp(cure.getAmount(), 1, MAX_BATCH), Math::max));
        }
        final boolean usesArrows = colony.getResearchManager().getResearchEffects().getEffectStrength(ResearchConstants.ARCHER_USE_ARROWS) > 0;
        for (final var citizen : colony.getCitizenManager().getCitizens().stream().limit(MAX_CITIZENS).toList())
        {
            if (citizen.isPaused() || citizen.getJob() == null || citizen.getWorkBuilding() == null)
            {
                continue;
            }
            final int tier = citizen.getWorkBuilding().getMaxEquipmentLevel();
            // Exact classes avoid reserving inappropriate vanilla gear for an addon's native-job subclass.
            final Class<?> job = citizen.getJob().getClass();
            final Item weapon = job == JobKnight.class && tier >= 1 ? (tier >= 2 ? Items.IRON_SWORD : Items.STONE_SWORD)
              : job == JobHuscarl.class && tier >= 1 ? (tier >= 2 ? Items.IRON_AXE : Items.STONE_AXE)
              : job == JobRanger.class ? Items.BOW
              : job == JobMarksman.class ? Items.CROSSBOW
              : job == JobCavalry.class ? ModItems.spear : null;
            if (weapon != null)
            {
                floors.merge(weapon, 1, Math::max);
                if (tier >= 2)
                {
                    floors.merge(Items.IRON_CHESTPLATE, 1, Math::max);
                }
                if (usesArrows && (job == JobRanger.class || job == JobMarksman.class))
                {
                    floors.merge(Items.ARROW, 8, Math::max);
                }
            }
        }
    }

    static Review review(final IColony colony, final Map<ItemStorage, Integer> stock)
    {
        final boolean food = EmergencyDirector.active(colony, EmergencyDirector.Kind.FOOD);
        final boolean medical = EmergencyDirector.active(colony, EmergencyDirector.Kind.MEDICAL);
        if (!food && !medical || !(colony.getWorld() instanceof ServerLevel level))
        {
            return Review.INACTIVE;
        }
        final var buildings = colony.getServerBuildingManager().getBuildings();
        final var citizens = colony.getCitizenManager();
        if (buildings.size() > MAX_BUILDINGS || citizens.getCurrentCitizenCount() > MAX_CITIZENS)
        {
            return new Review(List.of(), List.of("Emergency supplies · service review exceeds the current scan limits"));
        }
        final List<Order> orders = new java.util.ArrayList<>();
        final List<String> status = new java.util.ArrayList<>();
        if (medical)
        {
            final Map<Integer, Map<Item, Integer>> patients = new HashMap<>();
            for (final var citizen : citizens.getCitizens().stream().limit(MAX_CITIZENS).toList())
            {
                final var disease = citizen.getCitizenDiseaseHandler() == null ? null : citizen.getCitizenDiseaseHandler().getDisease();
                if (disease != null)
                {
                    final Map<Item, Integer> needs = new HashMap<>();
                    disease.cureItems().stream().limit(MAX_DISEASE_ITEMS).filter(EmergencySupplies::plain)
                      .forEach(cure -> needs.merge(cure.getItem(), cure.getAmount(), EmergencySupplies::addLimited));
                    patients.put(citizen.getId(), needs);
                }
            }
            final List<BuildingHospital> hospitals = buildings.values().stream().filter(BuildingHospital.class::isInstance)
              .map(BuildingHospital.class::cast).filter(hut -> operable(hut, level, worker -> worker.getJob().getClass() == JobHealer.class))
              .sorted(Comparator.comparing(IBuilding::getID)).toList();
            if (hospitals.isEmpty())
            {
                status.add("Emergency medicine · needs a loaded Hospital with a working Healer");
            }
            else
            {
                final Map<Item, Integer> unassigned = new HashMap<>();
                final Map<BuildingHospital, Map<Item, Integer>> perHospital = new HashMap<>();
                for (final var hospital : hospitals)
                {
                    final Map<Item, Integer> needs = new HashMap<>();
                    hospital.getPatients().forEach(patient -> combine(needs, patients.remove(patient.getId())));
                    perHospital.put(hospital, needs);
                }
                patients.values().forEach(needs -> combine(unassigned, needs));
                combine(perHospital.get(hospitals.getFirst()), unassigned);
                hospitals.forEach(hospital -> perHospital.get(hospital).entrySet().stream()
                  .sorted(Comparator.comparing(entry -> BuiltInRegistries.ITEM.getKey(entry.getKey())))
                  .forEach(entry -> addOrder(orders, hospital, new ItemStack(entry.getKey()), entry.getValue(), "medical care")));
            }
        }
        if (food)
        {
            final List<BuildingCook> kitchens = buildings.values().stream().filter(BuildingCook.class::isInstance).map(BuildingCook.class::cast)
              .filter(hut -> operable(hut, level, worker -> worker.getJob().getClass() == JobCook.class))
              .sorted(Comparator.comparing(IBuilding::getID)).toList();
            if (kitchens.isEmpty())
            {
                status.add("Emergency meals · native household and worker food requests continue while a staffed Restaurant is unavailable");
            }
            else
            {
                addMealOrders(kitchens, Math.clamp(citizens.getCurrentCitizenCount() / 4, 2, MAX_BATCH), stock, orders, status);
            }
        }
        if (orders.isEmpty() && status.isEmpty())
        {
            status.add("Emergency supplies · native service stock or open requests cover the current response");
        }
        return new Review(orders.stream().limit(MAX_DISEASE_ITEMS + MAX_MEAL_ALTERNATIVES).toList(), List.copyOf(status));
    }

    private static void addMealOrders(final List<BuildingCook> kitchens, final int target, final Map<ItemStorage, Integer> stock,
      final List<Order> orders, final List<String> status)
    {
        for (final BuildingCook kitchen : kitchens)
        {
            final var menu = kitchen.getModule(BuildingModules.RESTAURANT_MENU);
            final List<ItemStack> meals = menu == null ? List.of() : menu.getMenu().stream().map(ItemStorage::getItemStack)
              .filter(stack -> stack.getComponentsPatch().isEmpty() && permittedMeal(kitchen, stack)).toList();
            if (meals.isEmpty())
            {
                continue;
            }
            final Predicate<ItemStack> matchesMenu = stack -> meals.stream().anyMatch(meal -> ItemStack.isSameItemSameComponents(meal, stack));
            final int missing = target - count(kitchen, matchesMenu);
            // A native Food or menu request may already be supplying a configured meal.
            if (missing > 0 && !pending(kitchen, matchesMenu, meals.getFirst(), true))
            {
                meals.stream()
                  .sorted(Comparator.comparingInt((ItemStack meal) -> stock.getOrDefault(new ItemStorage(meal.copyWithCount(1), false, false), 0))
                    .reversed().thenComparing(meal -> BuiltInRegistries.ITEM.getKey(meal.getItem())))
                  .limit(MAX_MEAL_ALTERNATIVES).forEach(meal -> orders.add(new Order(kitchen, meal.copyWithCount(1), missing, "meals")));
            }
            return;
        }
        status.add("Emergency meals · the staffed Restaurant needs a compatible item on its menu");
    }

    private static boolean operable(final IBuilding hut, final ServerLevel level,
      final Predicate<com.minecolonies.api.colony.ICitizenData> profession)
    {
        return hut.getBuildingLevel() > 0 && !UpgradeDirector.tornDown(hut) && level.isLoaded(hut.getID())
          && hut.getItemHandlerCap() != null && hut.getAllAssignedCitizen().stream()
            .anyMatch(worker -> !worker.isPaused() && worker.getJob() != null && profession.test(worker)
              && worker.getEntity().filter(entity -> entity.isAlive()).isPresent());
    }

    static boolean permittedMeal(final BuildingCook kitchen, final ItemStack sample)
    {
        return FoodUtils.EDIBLE.test(sample) && FoodUtils.canEatLevel(sample, Math.max(0, kitchen.getBuildingLevel() - 1))
          && kitchen.canEat(sample);
    }

    private static boolean plain(final ItemStorage cure)
    {
        return !cure.getItemStack().isEmpty() && cure.getItemStack().getComponentsPatch().isEmpty() && cure.getAmount() > 0;
    }

    private static void combine(final Map<Item, Integer> target, final Map<Item, Integer> source)
    {
        if (source != null)
        {
            source.forEach((item, amount) -> target.merge(item, amount, EmergencySupplies::addLimited));
        }
    }

    private static int addLimited(final int present, final int added)
    {
        return present + Math.clamp(added, 0, MAX_BATCH - present);
    }

    private static void addOrder(final List<Order> orders, final IBuilding destination, final ItemStack item,
      final int needed, final String purpose)
    {
        final int shortage = needed - count(destination, stack -> ItemStack.isSameItemSameComponents(item, stack));
        if (shortage > 0 && !pending(destination, stack -> ItemStack.isSameItemSameComponents(item, stack), item, false))
        {
            orders.add(new Order(destination, item, shortage, purpose));
        }
    }

    static int count(final IBuilding hut, final Predicate<ItemStack> matches)
    {
        int present = count(hut.getItemHandlerCap(), matches);
        for (final var worker : hut.getAllAssignedCitizen())
        {
            present += count(worker.getInventory(), matches);
        }
        return present;
    }

    private static int count(final IItemHandler inventory, final Predicate<ItemStack> matches)
    {
        if (inventory == null)
        {
            return 0;
        }
        int present = 0;
        for (int slot = 0; slot < Math.min(inventory.getSlots(), MAX_INVENTORY_SLOTS); slot++)
        {
            final ItemStack stack = inventory.getStackInSlot(slot);
            if (!stack.isEmpty() && matches.test(stack))
            {
                present += stack.getCount();
            }
        }
        return present;
    }

    private static boolean pending(final IBuilding building, final Predicate<ItemStack> matches, final ItemStack sample,
      final boolean anyEmergencyMeal)
    {
        final var manager = building.getColony().getRequestManager();
        int inspected = 0;
        for (final var group : building.getOpenRequestsByRequestableType().values())
        {
            for (final var token : group)
            {
                if (inspected++ >= MAX_REQUESTS_PER_SERVICE)
                {
                    return true;
                }
                final var request = manager.getRequestForToken(token);
                if (request == null || ProvidenceSweep.CLOSED.contains(request.getState())
                      || !(request.getRequest() instanceof IDeliverable deliverable))
                {
                    continue;
                }
                if (deliverable.matches(sample) || request.getDisplayStacks().stream().anyMatch(matches)
                      || anyEmergencyMeal && deliverable instanceof StackList line && line.getDescription().startsWith(RESPONSE_PREFIX))
                {
                    return true;
                }
            }
        }
        return false;
    }

    static int freeSpace(final IBuilding target, final ItemStack item, final int wanted)
    {
        final var inventory = target.getItemHandlerCap();
        if (inventory == null)
        {
            return 0;
        }
        int remaining = wanted;
        for (int slot = 0; slot < Math.min(inventory.getSlots(), MAX_INVENTORY_SLOTS) && remaining > 0; slot++)
        {
            remaining = inventory.insertItem(slot, item.copyWithCount(remaining), true).getCount();
        }
        return wanted - remaining;
    }
}
