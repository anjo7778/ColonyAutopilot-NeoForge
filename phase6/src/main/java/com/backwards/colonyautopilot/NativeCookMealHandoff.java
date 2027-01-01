package com.backwards.colonyautopilot;

import com.backwards.colonyautopilot.api.MilitaryApi;
import com.backwards.colonyautopilot.mixin.NativeWorkerIdentityAccessor;
import com.backwards.colonyautopilot.mixin.RackOwnerAccessor;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.permissions.Action;
import com.minecolonies.api.entity.ai.statemachine.states.CitizenAIState;
import com.minecolonies.api.entity.ai.statemachine.states.IState;
import com.minecolonies.api.inventory.InventoryCitizen;
import com.minecolonies.api.util.FoodUtils;
import com.minecolonies.core.colony.buildings.modules.BuildingModules;
import com.minecolonies.core.colony.buildings.modules.NoPrivateCrafterWorkerModule;
import com.minecolonies.core.colony.buildings.modules.RestaurantMenuModule;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingCook;
import com.minecolonies.core.colony.jobs.JobCook;
import com.minecolonies.core.entity.ai.minimal.EntityAIEatTask.EatingState;
import com.minecolonies.core.entity.ai.workers.service.EntityAIWorkCook;
import com.minecolonies.core.entity.citizen.EntityCitizen;
import com.minecolonies.core.tileentities.TileEntityRack;
import com.minecolonies.core.util.BuildingUtils;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.items.IItemHandler;

public final class NativeCookMealHandoff {
   private static final int RECEIPT_TICKS = 40;
   private static final int MAX_RECEIPTS = 512;
   private static final int MAX_CITIZENS = 512;
   private static final int MAX_PERSONAL_SLOTS = 128;
   private static final int MAX_SHARED_SLOTS = 4096;
   private static final int MAX_RACKS = 64;
   private static final int MAX_FOODS = 64;
   private static final List<NativeCookMealHandoff.Receipt> RECEIPTS = new ArrayList<>();

   private NativeCookMealHandoff() {
   }

   public static void observedEmptyMeal(EntityCitizen actor) {
      if (actor != null && actor.getCitizenAI().getState() == EatingState.GO_TO_HUT) {
         NativeCookMealHandoff.Context context = context(actor);
         if (context != null && emptyMealSources(context)) {
            long now = context.level().getGameTime();
            synchronized (RECEIPTS) {
               RECEIPTS.removeIf(receipt -> receipt.actor().get() == null || expired(receipt) || receipt.actor().get() == actor);
               if (RECEIPTS.size() < 512) {
                  RECEIPTS.add(
                     new NativeCookMealHandoff.Receipt(
                        new WeakReference<>(actor),
                        new WeakReference<>(context.level()),
                        new WeakReference<>(context.person()),
                        new WeakReference<>(context.restaurant()),
                        new WeakReference<>(context.job()),
                        new WeakReference<>(context.work()),
                        new WeakReference<>(actor.getCitizenAI()),
                        now
                     )
                  );
               }
            }
         }
      }
   }

   public static boolean releaseStaleEating(EntityCitizen actor) {
      if (actor == null) {
         return false;
      }

      IState outer = actor.getCitizenAI().getState();
      if (outer != EatingState.DONE && outer != CitizenAIState.IDLE) {
         return false;
      }

      NativeCookMealHandoff.Receipt receipt = null;
      synchronized (RECEIPTS) {
         Iterator<NativeCookMealHandoff.Receipt> iterator = RECEIPTS.iterator();

         while (iterator.hasNext()) {
            NativeCookMealHandoff.Receipt candidate = iterator.next();
            if (candidate.actor().get() != null && !expired(candidate)) {
               if (candidate.actor().get() == actor) {
                  receipt = candidate;
                  iterator.remove();
                  break;
               }
            } else {
               iterator.remove();
            }
         }
      }

      if (receipt == null) {
         return false;
      }

      NativeCookMealHandoff.Context context = context(actor);
      return context != null
         && receipt.level().get() == context.level()
         && receipt.person().get() == context.person()
         && receipt.restaurant().get() == context.restaurant()
         && receipt.job().get() == context.job()
         && receipt.work().get() == context.work()
         && receipt.controller().get() == actor.getCitizenAI()
         && emptyMealSources(context);
   }

   // Prioritize only a real meal or a funded smelting cycle. Inventory,
   // cook time, recipe execution and eating all remain native.
   static boolean canFinishMeal(EntityCitizen actor) {
      var care = context(actor);
      if (care == null || care.person().getSaturation() > 2.5 || criticalPersonalMeal(actor)) { return false; }
      var cook = care.restaurant();
      var ovens = cook.getModule(BuildingModules.FURNACE);
      var menu = cook.getModule(BuildingModules.RESTAURANT_MENU);
      if (ovens == null || ovens.getFurnaces().size() > 32 || menu == null || menu.getMenu().size() > MAX_FOODS) { return false; }
      boolean emptyOven = false;
      boolean fuel = false;
      for (var at : ovens.getFurnaces()) {
         if (!allowed(care.colony(), care.level(), at) || !cook.isInBuilding(at)
               || !(care.level().getBlockEntity(at) instanceof net.minecraft.world.level.block.entity.FurnaceBlockEntity oven)) { continue; }
         var meal = oven.getItem(2);
         if (!meal.isEmpty()) {
            if (menuMeal(actor, care, menu, meal)) { return true; }
            continue;
         }
         boolean burning = oven.getBlockState().getValue(net.minecraft.world.level.block.AbstractFurnaceBlock.LIT)
            || oven.getItem(1).getBurnTime(net.minecraft.world.item.crafting.RecipeType.SMELTING) > 0;
         if (!oven.getItem(0).isEmpty()) {
            if (burning && cooksMeal(actor, care, menu, oven.getItem(0))) { return true; }
         } else {
            emptyOven = true;
            fuel |= burning;
         }
      }
      if (!emptyOven || !emptyMealSources(care)) { return false; }
      var stock = cook.getItemHandlerCap();
      if (stock == null || stock.getSlots() > MAX_SHARED_SLOTS) { return false; }
      boolean ingredients = false;
      for (IItemHandler inventory : List.<IItemHandler>of(care.person().getInventory(), stock)) {
         for (int slot = 0; slot < inventory.getSlots(); slot++) {
            var ingredient = inventory.getStackInSlot(slot);
            if (ingredient.isEmpty()) { continue; }
            if (ingredient.getBurnTime(net.minecraft.world.item.crafting.RecipeType.SMELTING) > 0) { fuel = true; }
            else if (!ingredients && cooksMeal(actor, care, menu, ingredient)) { ingredients = true; }
            if (fuel && ingredients) { return true; }
         }
      }
      return false;
   }

   private static boolean cooksMeal(EntityCitizen actor, Context care, RestaurantMenuModule menu, ItemStack raw) {
      var input = new net.minecraft.world.item.crafting.SingleRecipeInput(raw.copyWithCount(1));
      return care.level().getRecipeManager().getRecipeFor(net.minecraft.world.item.crafting.RecipeType.SMELTING, input, care.level())
         .filter(r -> menuMeal(actor, care, menu, r.value().assemble(input, care.level().registryAccess()))).isPresent();
   }

   private static boolean menuMeal(EntityCitizen actor, Context care, RestaurantMenuModule menu, ItemStack meal) {
      return !meal.isEmpty() && FoodUtils.EDIBLE.test(meal)
         && menu.getMenu().contains(new com.minecolonies.api.crafting.ItemStorage(meal.copyWithCount(1)))
         && FoodUtils.canEat(meal, care.person().getHomeBuilding(), care.restaurant())
         && FoodUtils.getFoodValue(meal, actor) > 0;
   }

   public static boolean criticalPersonalMeal(EntityCitizen actor) {
      NativeCookMealHandoff.Context context = context(actor);
      if (context != null && !(context.person().getSaturation() > 2.5)) {
         RestaurantMenuModule menu = (RestaurantMenuModule)context.restaurant().getModule(BuildingModules.RESTAURANT_MENU);
         if (menu != null && menu.getMenu().size() <= 64) {
            InventoryCitizen inventory = actor.getInventoryCitizen();
            int slot = FoodUtils.getBestFoodForCitizen(inventory, context.person(), menu.getMenu());
            if (slot == -1) {
               slot = FoodUtils.getBestFoodForCitizen(inventory, context.person(), null);
            }

            if (slot >= 0 && slot < inventory.getSlots()) {
               ItemStack food = inventory.getStackInSlot(slot);
               if (!food.isEmpty() && FoodUtils.canEat(food, context.person().getHomeBuilding(), context.restaurant())) {
                  double value = FoodUtils.getFoodValue(food, actor);
                  return Double.isFinite(value) && value > 0.0;
               } else {
                  return false;
               }
            } else {
               return false;
            }
         } else {
            return false;
         }
      } else {
         return false;
      }
   }

   private static boolean expired(NativeCookMealHandoff.Receipt receipt) {
      ServerLevel level = receipt.level().get();
      if (level == null) {
         return true;
      }

      long elapsed = level.getGameTime() - receipt.issued();
      return elapsed < 0L || elapsed > 40L;
   }

   private static NativeCookMealHandoff.Context context(EntityCitizen actor) {
      if (actor != null && actor.level() instanceof ServerLevel level && level.getServer().isSameThread()) {
         ICitizenData person = actor.getCitizenData();
         if (person != null
            && person.getWorkBuilding() instanceof BuildingCook restaurant
            && restaurant.getClass() == BuildingCook.class
            && person.getJob() instanceof JobCook job
            && job.getClass() == JobCook.class
            && job.getWorkerAI() != null
            && job.getCitizen() == person
            && job.getWorkBuilding() == restaurant
            && actor.getCitizenJobHandler().getColonyJob() == job) {
            EntityAIWorkCook work = (EntityAIWorkCook)job.getWorkerAI();
            if (work.getClass() == EntityAIWorkCook.class
               && work instanceof NativeWorkerIdentityAccessor binding
               && binding.colonyautopilot$worker() == actor
               && binding.colonyautopilot$job() == job
               && work.building == restaurant) {
               IColony colony = restaurant.getColony();
               ColonySettings.Key production = ColonySettings.key("production.enabled");
               if (colony.getWorld() == level
                  && person.getColony() == colony
                  && AutopilotConfig.realisticProgression(colony)
                  && AutopilotConfig.productionPlanning(colony)
                  && (!ColonySettings.isOverridden(colony, production) || !Boolean.FALSE.equals(ColonySettings.effective(colony, production)))
                  && AutopilotConfig.live(colony, AutopilotConfig.GROWTH_ENABLED)
                  && AdaptiveDevelopment.enabled(colony)
                  && GovernorSettings.mode(colony) == GovernorSettings.Mode.AUTO
                  && GovernorSettings.delegated(colony, StrategicPolicy.Category.SPENDING)
                  && !EmergencyDirector.active(colony, EmergencyDirector.Kind.DEFENSE)
                  && colony.getCitizenManager().getCitizens().size() <= 512
                  && colony.getServerBuildingManager().getBuildings().size() <= 512
                  && colony.getCitizenManager().getCivilian(person.getId()) == person
                  && colony.getServerBuildingManager().getBuilding(restaurant.getID()) == restaurant
                  && person.getEntity().orElse(null) == actor
                  && person.getUUID().equals(actor.getUUID())
                  && actor.isAlive()
                  && !actor.isRemoved()
                  && !person.isChild()
                  && !person.isPaused()
                  && !person.isAsleep()
                  && !person.getCitizenDiseaseHandler().isSick()
                  && !person.getCitizenDiseaseHandler().isHurt()
                  && !person.justAte()
                  && Double.isFinite(person.getSaturation())
                  && !(person.getSaturation() < 0.0)
                  && restaurant.getBuildingLevel() > 0
                  && !UpgradeDirector.tornDown(restaurant)
                  && restaurant.isInBuilding(actor.blockPosition())
                  && !DashboardSiteSettings.protectedBuilding(colony, restaurant.getID())
                  && !WorkforceDirector.protectedEmployment(colony, person)
                  && !CareerDirector.training(person)
                  && ProviderMilitary.changeHold(person, MilitaryApi.CitizenOperation.ECONOMIC_WORK, job.getJobRegistryEntry().getKey(), restaurant.getID())
                     == null
                  && !HutRecipeProcurement.onDelivery(actor)
                  && !FoundingTimber.carrying(actor)
                  && !CitizenWoodConversion.carrying(actor)
                  && !CarpenterPrerequisite.carrying(actor)
                  && !FoundingFood.ownsMovement(actor)
                  && actor.getInventoryCitizen() == person.getInventory()
                  && person.getInventory().getSlots() <= 128
                  && allowed(colony, level, actor.blockPosition())
                  && allowed(colony, level, restaurant.getID())) {
                  NoPrivateCrafterWorkerModule workers = (NoPrivateCrafterWorkerModule)restaurant.getModule(BuildingModules.COOK_WORK);
                  return workers != null
                        && job.getWorkModule() == workers
                        && workers.hasAssignedCitizen(person)
                        && BuildingUtils.canAutoHire(restaurant, workers.getHiringMode(), workers.getJobEntry())
                     ? new NativeCookMealHandoff.Context(level, colony, person, restaurant, job, work)
                     : null;
               } else {
                  return null;
               }
            } else {
               return null;
            }
         } else {
            return null;
         }
      } else {
         return null;
      }
   }

   private static boolean emptyMealSources(NativeCookMealHandoff.Context context) {
      BuildingCook restaurant = context.restaurant();
      if (restaurant.getContainers().size() > 64) {
         return false;
      }

      HashSet<BlockPos> positions = new HashSet<>(restaurant.getContainers());
      positions.add(restaurant.getID());
      if (positions.size() > 64) {
         return false;
      }

      Set<IItemHandler> inventories = Collections.newSetFromMap(new IdentityHashMap<>());
      inventories.add(context.person().getInventory());

      for (BlockPos position : positions) {
         if (!allowed(context.colony(), context.level(), position)
            || !(context.level().getBlockEntity(position) instanceof TileEntityRack rack)
            || position.equals(restaurant.getID()) && restaurant.getTileEntity() != rack
            || !position.equals(restaurant.getID())
               && (
                  !HutPlacement.ownsStorage(restaurant, position)
                     || !restaurant.isInBuilding(position)
                     || !((RackOwnerAccessor)rack).colonyautopilot$buildingPosition().equals(restaurant.getID())
               )) {
            return false;
         }

         inventories.add(rack.getInventory());
      }

      int slots = 0;

      for (IItemHandler inventory : inventories) {
         slots += inventory.getSlots();
         if (slots > 4096) {
            return false;
         }

         for (int slot = 0; slot < inventory.getSlots(); slot++) {
            ItemStack food = inventory.getStackInSlot(slot);
            if (!food.isEmpty() && FoodUtils.canEat(food, context.person().getHomeBuilding(), restaurant)) {
               return false;
            }
         }
      }

      return true;
   }

   private static boolean allowed(IColony colony, ServerLevel level, BlockPos position) {
      return position != null
         && WorkstationWalk.entityActive(level, position)
         && DistrictPlanning.claimedAnchor(colony, level, position)
         && colony.getPermissions().hasPermission(colony.getPermissions().getRankOwner(), Action.MANAGE_HUTS)
         && colony.getPermissions().hasPermission(colony.getPermissions().getRankOwner(), Action.OPEN_CONTAINER)
         && colony.getPermissions().hasPermission(colony.getPermissions().getRankOwner(), Action.RIGHTCLICK_BLOCK)
         && level.mayInteract(HutPlacement.owner(colony, level), position)
         && ProtectedZones.footprintsFor(colony)
            .stream()
            .noneMatch(zone -> zone.intersects(position.getX(), position.getZ(), position.getX(), position.getZ()));
   }

   private record Context(ServerLevel level, IColony colony, ICitizenData person, BuildingCook restaurant, JobCook job, EntityAIWorkCook work) {
   }

   private record Receipt(
      WeakReference<EntityCitizen> actor,
      WeakReference<ServerLevel> level,
      WeakReference<ICitizenData> person,
      WeakReference<BuildingCook> restaurant,
      WeakReference<JobCook> job,
      WeakReference<EntityAIWorkCook> work,
      WeakReference<Object> controller,
      long issued
   ) {
   }
}
