package com.backwards.colonyautopilot;

import com.backwards.colonyautopilot.api.MilitaryApi;
import com.backwards.colonyautopilot.mixin.RackOwnerAccessor;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.buildings.HiringMode;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.jobs.IJob;
import com.minecolonies.api.colony.permissions.Action;
import com.minecolonies.api.crafting.ItemStorage;
import com.minecolonies.api.entity.citizen.AbstractEntityCitizen;
import com.minecolonies.api.inventory.InventoryCitizen;
import com.minecolonies.api.util.FoodUtils;
import com.minecolonies.core.colony.buildings.modules.BuildingModules;
import com.minecolonies.core.colony.buildings.modules.LivingBuildingModule;
import com.minecolonies.core.colony.buildings.modules.NoPrivateCrafterWorkerModule;
import com.minecolonies.core.colony.buildings.modules.RestaurantMenuModule;
import com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingCook;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingFarmer;
import com.minecolonies.core.colony.jobs.JobCook;
import com.minecolonies.core.entity.citizen.EntityCitizen;
import com.minecolonies.core.tileentities.TileEntityRack;
import com.minecolonies.core.util.BuildingUtils;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.Map.Entry;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.items.IItemHandler;

public final class NativeDiningRations {
   private static final int MAX_CITIZENS = 512;
   private static final int MAX_DINERS = 64;
   private static final int MAX_COOKS = 8;
   private static final int MAX_RACKS = 64;
   private static final int MAX_PERSONAL_SLOTS = 128;
   private static final int MAX_SHARED_SLOTS = 4096;
   private static final int MAX_FOODS = 64;
   private static final int MAX_EPISODES = 512;
   private static final long SHORTAGE_TICKS = 24000L;
   private static final List<NativeDiningRations.Episode> EPISODES = new ArrayList<>();

   private NativeDiningRations() {
   }

   /** Sort only the automatic diners in the native candidate list. The cook still checks eligibility and queues its own jobs. */
   public static List<EntityCitizen> prioritizeHungry(BuildingCook restaurant, AbstractEntityCitizen cook, List<EntityCitizen> candidates) {
      if (candidates.size() < 2 || candidates.size() > MAX_DINERS || cook == null || restaurant == null) {
         return candidates;
      }
      EntityCitizen first = null;
      for (EntityCitizen actor : candidates) {
         ICitizenData person = actor.getCitizenData();
         if (person != null && !(person.getJob() instanceof JobCook) && person.getSaturation() <= 2.5
               && (first == null || person.getSaturation() < first.getCitizenData().getSaturation())) {
            first = actor;
         }
      }
      if (first == null) { return candidates; }
      var bag = cook.getInventoryCitizen();
      if (bag.getSlots() > MAX_PERSONAL_SLOTS) { return candidates; }
      for (int slot = 0; slot < bag.getSlots(); slot++) {
         ItemStack meal = bag.getStackInSlot(slot);
         if (meal.isEmpty() || !FoodUtils.EDIBLE.test(meal)) { continue; }
         Crisis shortage = crisis(restaurant, cook, first.getCitizenData(), meal, false, false);
         if (shortage == null) { return candidates; }
         List<Integer> slots = new ArrayList<>();
         List<EntityCitizen> eligible = new ArrayList<>();
         for (int index = 0; index < candidates.size(); index++) {
            EntityCitizen actor = candidates.get(index);
            ICitizenData person = actor.getCitizenData();
            if (shortage.hungry().contains(person) && person.getEntity().orElse(null) == actor
                  && restaurant.isInBuilding(actor.blockPosition())) {
               slots.add(index);
               eligible.add(actor);
            }
         }
         if (eligible.size() < 2) { return candidates; }
         eligible.sort(java.util.Comparator.comparingDouble(actor -> actor.getCitizenData().getSaturation()));
         List<EntityCitizen> ordered = new ArrayList<>(candidates);
         for (int i = 0; i < slots.size(); i++) { ordered.set(slots.get(i), eligible.get(i)); }
         return ordered;
      }
      return candidates;
   }

   public static int portion(BuildingCook restaurant, AbstractEntityCitizen cook, ICitizenData diner, ItemStack selected, int nativeRequested) {
      if (nativeRequested <= 0) {
         return nativeRequested;
      }

      NativeDiningRations.Crisis crisis = crisis(restaurant, cook, diner, selected, false);
      return crisis == null ? nativeRequested : portion(crisis, diner, nativeRequested);
   }

   public static int selfPortion(IBuilding restaurant, EntityCitizen diner, ItemStack selected, int nativeRequested) {
      return restaurant instanceof BuildingCook cook && diner != null
         ? portion(cook, null, diner.getCitizenData(), selected, nativeRequested)
         : nativeRequested;
   }

   public static int directBudget(BuildingCook restaurant, AbstractEntityCitizen cook, ICitizenData diner, ItemStack selected, int nativeMaximum) {
      if (nativeMaximum == 0) {
         return 0;
      }

      if (nativeMaximum < 0) {
         return -1;
      }

      NativeDiningRations.Crisis crisis = crisis(restaurant, cook, diner, selected, true);
      return crisis == null ? -1 : directBudget(crisis, cook, diner, selected, nativeMaximum);
   }

   private static int portion(NativeDiningRations.Crisis crisis, ICitizenData diner, int nativeRequested) {
      return Math.min(nativeRequested, Math.min(crisis.share(), recovery(diner, crisis.foodValue(), true)));
   }

   private static int directBudget(NativeDiningRations.Crisis crisis, AbstractEntityCitizen cook, ICitizenData diner, ItemStack selected, int nativeMaximum) {
      if (cook == null) {
         return -1;
      } else {
         double directValue = FoodUtils.getFoodValue(selected, cook);
         if (!sameValue(directValue, crisis.foodValue())) {
            return -1;
         } else {
            return diner.getSaturation() > crisis.lowestSaturation() + 1.0E-6
               ? 0
               : Math.min(nativeMaximum, Math.min(crisis.share(), recovery(diner, directValue, false)));
         }
      }
   }

   public static NativeDiningRations.Serving begin(
      BuildingCook restaurant, AbstractEntityCitizen cook, ICitizenData diner, ItemStack selected, int nativeRequested, boolean direct
   ) {
      if (nativeRequested <= 0) {
         return null;
      }

      NativeDiningRations.Crisis crisis = crisis(restaurant, cook, diner, selected, direct);
      if (crisis == null) {
         return null;
      }

      int amount = direct ? directBudget(crisis, cook, diner, selected, nativeRequested) : portion(crisis, diner, nativeRequested);
      return amount < 0 ? null : new NativeDiningRations.Serving(crisis, cook, selected, amount, nativeRequested, direct);
   }

   public static void finished(NativeDiningRations.Serving serving) {
      if (serving != null && !serving.settled) {
         serving.settled = true;
         if (serving.reduced && serving.amount > 0 && serving.source > 0L && serving.target >= 0L) {
            NativeDiningRations.Context before = serving.crisis.context();
            if (before.level().getGameTime() == serving.tick
               && before.diner().getJob() == serving.job
               && before.diner().getWorkBuilding() == serving.workplace
               && before.diner().getHomeBuilding() == serving.home) {
               NativeDiningRations.Context after = context(before.restaurant(), serving.cook, before.diner(), serving.food);
               if (after != null
                  && after.colony() == before.colony()
                  && after.level() == before.level()
                  && after.dinerActor() == before.dinerActor()
                  && sameValue(after.value(), before.value())
                  && sameMenu(after.menu(), before.menu())
                  && after.cooks().size() == before.cooks().size()) {
                  for (int index = 0; index < before.cooks().size(); index++) {
                     AbstractEntityCitizen actor = before.cooks().get(index);
                     if (after.cooks().stream().noneMatch(current -> current == actor)
                        || actor.getCitizenData().getJob() != serving.cookJobs.get(index)
                        || actor.getCitizenData().getJob().getWorkerAI() != serving.cookAis.get(index)) {
                        return;
                     }
                  }

                  Set<IItemHandler> handlers = sharedInventories(after.colony(), after.level(), after.restaurant(), after.cooks());
                  if (handlers != null
                     && serving.sourceHandlers != null
                     && handlers.size() == serving.sourceHandlers.size()
                     && !handlers.stream().anyMatch(handler -> serving.sourceHandlers.stream().noneMatch(original -> original == handler))) {
                     long remaining = homogeneousStock(after, serving.food, handlers);
                     long target = exactCount(after.diner().getInventory(), serving.food);
                     long paid = serving.source - remaining;
                     if (remaining >= 0L && target >= 0L && paid > 0L && paid <= serving.amount) {
                        if (serving.direct) {
                           if (target != serving.target
                              || after.diner().getInventory().hasSpace()
                              || !sameSlots(after.diner().getInventory(), serving.directBag)
                              || Math.abs(after.diner().getSaturation() - serving.saturation - paid * after.value()) > 1.0E-6) {
                              return;
                           }
                        } else if (target - serving.target != paid || after.diner().getSaturation() != serving.saturation) {
                           return;
                        }

                        if (serving.crisis.episode() == null && episode(after, serving.food) == null) {
                           EPISODES.removeIf(
                              episode -> expired(episode)
                                 || episode.restaurant().get() == after.restaurant() && ItemStack.isSameItemSameComponents(episode.food(), serving.food)
                           );
                           if (EPISODES.size() < 512) {
                              Set<ItemStorage> menu = new HashSet<>();

                              for (ItemStorage item : after.menu()) {
                                 menu.add(new ItemStorage(item.getItemStack().copy()));
                              }

                              EPISODES.add(
                                 new NativeDiningRations.Episode(
                                    new WeakReference<>(after.colony()),
                                    new WeakReference<>(after.level()),
                                    new WeakReference<>(after.restaurant()),
                                    serving.food.copy(),
                                    Set.copyOf(menu),
                                    after.value(),
                                    serving.crisis.ordinary(),
                                    serving.tick
                                 )
                              );
                           }
                        }
                     }
                  }
               }
            }
         }
      }
   }

   private static boolean expired(NativeDiningRations.Episode episode) {
      ServerLevel level = episode.level().get();
      return level == null
         || episode.colony().get() == null
         || episode.restaurant().get() == null
         || level.getGameTime() < episode.issued()
         || level.getGameTime() - episode.issued() > 24000L;
   }

   private static NativeDiningRations.Episode episode(NativeDiningRations.Context context, ItemStack selected) {
      for (NativeDiningRations.Episode episode : EPISODES) {
         if (!expired(episode)
            && episode.colony().get() == context.colony()
            && episode.level().get() == context.level()
            && episode.restaurant().get() == context.restaurant()
            && sameMenu(episode.menu(), context.menu())
            && ItemStack.isSameItemSameComponents(episode.food(), selected)
            && sameValue(episode.value(), context.value())) {
            return episode;
         }
      }

      return null;
   }

   private static int recovery(ICitizenData diner, double foodValue, boolean positive) {
      int needed = (int)Math.ceil(Math.max(0.0, 10.0 - diner.getSaturation()) / foodValue);
      return Math.max(positive ? 1 : 0, needed);
   }

   /** Permit a native meal before the worker crosses the six-point work floor.
    * Keep the normal critical threshold during shortages and on active routes.
    * All food selection, movement, payment and saturation remain native. */
   /** An empty restaurant can receive the harvest its hungry diner is
    * already carrying. No movement, hunger, furnace or request is changed. */
   public static void offerHarvest(EntityCitizen diner) {
      var person = diner.getCitizenData();
      if (person == null || !(person.getJob() instanceof com.minecolonies.core.colony.jobs.JobDeliveryman
            || person.getJob() instanceof com.minecolonies.core.colony.jobs.JobFarmer)
            || person.getSaturation() > 2.5 || person.isAsleep() || person.isPaused() || person.getCitizenDiseaseHandler().isSick()
            || !(diner.level() instanceof ServerLevel level) || !level.getServer().isSameThread()
            || person.getEntity().orElse(null) != diner || person.getInventory().getSlots() > MAX_PERSONAL_SLOTS) { return; }
      var colony = person.getColony();
      if (colony == null || colony.getWorld() != level || !AutopilotConfig.realisticProgression(colony)
            || !AutopilotConfig.productionPlanning(colony) || productionVeto(colony)
            || !AutopilotConfig.live(colony, AutopilotConfig.GROWTH_ENABLED) || !AdaptiveDevelopment.enabled(colony)
            || GovernorSettings.mode(colony) != GovernorSettings.Mode.AUTO
            || !GovernorSettings.delegated(colony, StrategicPolicy.Category.SPENDING)
            || EmergencyDirector.active(colony, EmergencyDirector.Kind.DEFENSE)
            || colony.getServerBuildingManager().getBuildings().size() > 512 || colony.getCitizenManager().getCitizens().size() > MAX_CITIZENS
            || !automatic(colony, level, person, null)) { return; }
      ItemStack potato = new ItemStack(net.minecraft.world.item.Items.POTATO);
      int units = NativeFarmerDump.kitchenSurplus(person, level, potato);
      if (units < 1) { return; }
      var raw = potato.copyWithCount(units);
      for (var site : colony.getServerBuildingManager().getBuildings().values()) {
         if (!(site instanceof BuildingCook restaurant) || restaurant.getClass() != BuildingCook.class
               || !restaurant.isInBuilding(diner.blockPosition()) || restaurant.getBuildingLevel() < 1
               || UpgradeDirector.tornDown(restaurant) || DashboardSiteSettings.protectedBuilding(colony, site.getID())
               || !allowed(colony, level, site.getID()) || site.getAllAssignedCitizen().size() != 1) { continue; }
         var chef = site.getAllAssignedCitizen().iterator().next();
         if (!(chef.getJob() instanceof JobCook) || chef.getWorkBuilding() != site || chef.isAsleep()
               || chef.getCitizenDiseaseHandler().isSick() || !automatic(colony, level, chef, restaurant)
               || !(chef.getEntity().orElse(null) instanceof EntityCitizen cook)) { continue; }
         var menu = restaurant.getModule(BuildingModules.RESTAURANT_MENU);
         var furnaces = restaurant.getModule(BuildingModules.FURNACE);
         if (menu == null || menu.getMenu().size() > MAX_FOODS || furnaces == null || furnaces.getFurnaces().size() > 32
               || furnaces.getFurnaces().stream().noneMatch(at -> allowed(colony, level, at) && restaurant.isInBuilding(at)
                     && level.getBlockEntity(at) instanceof net.minecraft.world.level.block.entity.FurnaceBlockEntity)
               || !level.getRecipeManager().getRecipeFor(net.minecraft.world.item.crafting.RecipeType.SMELTING,
                  new net.minecraft.world.item.crafting.SingleRecipeInput(potato), level).filter(recipe -> {
                     var meal = recipe.value().assemble(new net.minecraft.world.item.crafting.SingleRecipeInput(potato), level.registryAccess());
                     return FoodUtils.EDIBLE.test(meal) && menu.getMenu().contains(new ItemStorage(meal.copyWithCount(1)))
                        && FoodUtils.canEat(meal, person.getHomeBuilding(), person.getWorkBuilding());
                  }).isPresent()) { continue; }
         var stock = sharedInventories(colony, level, restaurant, List.of(cook));
         if (stock == null || stock.stream().mapToLong(IItemHandler::getSlots).sum() > MAX_SHARED_SLOTS) { continue; }
         for (var inventory : stock) {
            for (int i = 0; i < inventory.getSlots(); i++) {
               var stack = inventory.getStackInSlot(i);
               if (!stack.isEmpty() && (stack.is(potato.getItem()) || FoodUtils.EDIBLE.test(stack)
                     && menu.getMenu().contains(new ItemStorage(stack.copyWithCount(1))))) { return; }
            }
         }
         var positions = new ArrayList<>(restaurant.getContainers());
         positions.add(restaurant.getID());
         for (BlockPos at : positions) {
            if (level.getBlockEntity(at) instanceof TileEntityRack rack && stock.contains(rack.getInventory())
                  && HutRecipeProcurement.inReach(level, diner, at)
                  && deposit(person.getInventory(), rack.getInventory(), raw)) {
               rack.setChanged();
               NativeFarmerDump.deliveredToKitchen(person);
               HutRecipeProcurement.stockChanged(colony);
               ColonyAutopilot.LOGGER.debug("Diner {} deposited {} paid potatoes at restaurant rack {}", person.getId(), units, at);
               return;
            }
         }
      }
   }

   static boolean deposit(net.neoforged.neoforge.items.IItemHandlerModifiable bag, net.neoforged.neoforge.items.IItemHandlerModifiable rack, ItemStack raw) {
      var joined = new net.neoforged.neoforge.items.wrapper.CombinedInvWrapper(bag, rack);
      var before = new HutRecipeProcurement.Trial(joined, null);
      var source = new HutRecipeProcurement.Trial(bag, null);
      var destination = new HutRecipeProcurement.Trial(rack, null);
      if (!source.take(raw) || !destination.insert(raw)) { return false; }
      ItemStack[] after = new ItemStack[joined.getSlots()];
      System.arraycopy(source.slots, 0, after, 0, source.slots.length);
      System.arraycopy(destination.slots, 0, after, source.slots.length, destination.slots.length);
      return before.commit(joined, new HutRecipeProcurement.Step(raw, after));
   }

   public static boolean stockedMeal(EntityCitizen actor) {
      return stockedMeal(actor, null);
   }

   public static boolean criticalCourier(EntityCitizen actor, BlockPos destination) {
      var person = actor.getCitizenData();
      if (destination == null || person == null || person.getSaturation() > 2.5
            || !(person.getJob() instanceof com.minecolonies.core.colony.jobs.JobDeliveryman courier)
            || !(courier instanceof CourierMealCustody.NativeJob job)
            || !courier.getTaskQueue().isEmpty() && !CourierMealCustody.emptyQueueWork(courier, true)
            || person.getInventory().getSlots() > MAX_PERSONAL_SLOTS) { return false; }
      var custody = job.colonyautopilot$mealCustody();
      // MineColonies may retain an ongoing token after the task disappears.
      // Self-service can debit the restaurant only with a completely empty
      // bag. Never release a token or authorize spending carried goods here.
      if (custody == null || custody.legacyCount() != 0 || custody.ongoing() == null || custody.ongoing().size() > 64) { return false; }
      for (int slot = 0; slot < person.getInventory().getSlots(); slot++) {
         if (!person.getInventory().getStackInSlot(slot).isEmpty()) { return false; }
      }
      return CourierMealCustody.restaurant(actor, () -> stockedMeal(actor, destination, true));
   }

   // A farmer who already reached the restaurant can become stuck at a
   // chair just like a courier. Let the native task select and debit one
   // menu item. Never take the personal harvest or touch field progress.
   public static boolean criticalFarmer(EntityCitizen actor, BlockPos destination) {
      var person = actor.getCitizenData();
      return person != null && destination != null && person.getSaturation() <= 2.5
            && person.getJob() instanceof com.minecolonies.core.colony.jobs.JobFarmer farmer
            && farmer.getCitizen() == person && person.getWorkBuilding() instanceof BuildingFarmer farm
            && farm.getAllAssignedCitizen().contains(person) && !UpgradeDirector.tornDown(farm)
            && stockedMeal(actor, destination, true);
   }

   public static boolean singleCourierMeal(EntityCitizen actor, BlockPos destination) {
      return criticalCourier(actor, destination) && !stockedMeal(actor, destination, false);
   }

   private static boolean stockedMeal(EntityCitizen actor, BlockPos destination) {
      return stockedMeal(actor, destination, false);
   }

   private static boolean stockedMeal(EntityCitizen actor, BlockPos destination, boolean emergencyPortion) {
      var person = actor.getCitizenData();
      if (person == null || destination == null && person.getSaturation() <= 2.5 || person.getSaturation() > 8
            || person.isChild() || person.isPaused() || person.isAsleep() || person.getCitizenDiseaseHandler().isSick()
            || person.getJob() instanceof JobCook
            || person.getJob() instanceof com.minecolonies.core.colony.jobs.JobDeliveryman courier && !courier.getTaskQueue().isEmpty()
                  && !CourierMealCustody.emptyQueueWork(courier, destination != null)
            || !(actor.level() instanceof ServerLevel level) || !level.getServer().isSameThread()) { return false; }
      var colony = person.getColony();
      if (colony == null || colony.getWorld() != level || !AutopilotConfig.realisticProgression(colony)
            || !AutopilotConfig.productionPlanning(colony) || productionVeto(colony)
            || !AutopilotConfig.live(colony, AutopilotConfig.GROWTH_ENABLED) || !AdaptiveDevelopment.enabled(colony)
            || GovernorSettings.mode(colony) != GovernorSettings.Mode.AUTO
            || !GovernorSettings.delegated(colony, StrategicPolicy.Category.SPENDING)
            || EmergencyDirector.active(colony, EmergencyDirector.Kind.DEFENSE)
            || colony.getServerBuildingManager().getBuildings().size() > 512 || !automatic(colony, level, person, null)) { return false; }
      int population = colony.getCitizenManager().getCitizens().size();
      if (population < 1 || population > MAX_CITIZENS) { return false; }
      for (var hut : colony.getServerBuildingManager().getBuildings().values()) {
         if (!(hut instanceof BuildingCook cook) || cook.getBuildingLevel() < 1 || UpgradeDirector.tornDown(cook)
               || destination != null && (!destination.equals(cook.getID()) || !cook.isInBuilding(actor.blockPosition()))
               || DashboardSiteSettings.protectedBuilding(colony, cook.getID()) || !allowed(colony, level, cook.getID())
               || cook.getAllAssignedCitizen().stream().noneMatch(c -> c.getJob() instanceof JobCook && !c.isPaused()
                     && c.getEntity().filter(entity -> entity.isAlive()).isPresent())) { continue; }
         var menu = cook.getModule(BuildingModules.RESTAURANT_MENU);
         if (menu == null || menu.getMenu().isEmpty() || menu.getMenu().size() > MAX_FOODS) { continue; }
         var stock = cook.getItemHandlerCap();
         if (stock == null || stock.getSlots() > MAX_SHARED_SLOTS) { continue; }
         int meals = 0;
         for (int slot = 0; slot < stock.getSlots(); slot++) {
            var meal = stock.getStackInSlot(slot);
            if (!meal.isEmpty() && FoodUtils.EDIBLE.test(meal) && menu.getMenu().contains(new ItemStorage(meal.copyWithCount(1)))
                  && FoodUtils.canEat(meal, person.getHomeBuilding(), person.getWorkBuilding())
                  && FoodUtils.getFoodValue(meal, actor) > 0) {
               meals += meal.getCount();
               if (meals >= (emergencyPortion ? 2 : population * 2)) { return true; }
            }
         }
      }
      return false;
   }

   private static boolean productionVeto(IColony colony) {
      ColonySettings.Key key = ColonySettings.key("production.enabled");
      return ColonySettings.isOverridden(colony, key) && Boolean.FALSE.equals(ColonySettings.effective(colony, key));
   }

   private static NativeDiningRations.Context context(BuildingCook restaurant, AbstractEntityCitizen servingCook, ICitizenData diner, ItemStack selected) {
      if (restaurant != null
         && restaurant.getClass() == BuildingCook.class
         && diner != null
         && selected != null
         && !selected.isEmpty()
         && restaurant.getColony().getWorld() instanceof ServerLevel level
         && level.getServer().isSameThread()) {
         IColony colony = restaurant.getColony();
         if (IColonyManager.getInstance().getColonyByWorld(colony.getID(), level) == colony
            && AutopilotConfig.realisticProgression(colony)
            && AutopilotConfig.productionPlanning(colony)
            && !productionVeto(colony)
            && AutopilotConfig.live(colony, AutopilotConfig.GROWTH_ENABLED)
            && AdaptiveDevelopment.enabled(colony)
            && GovernorSettings.mode(colony) == GovernorSettings.Mode.AUTO
            && GovernorSettings.delegated(colony, StrategicPolicy.Category.SPENDING)
            && !EmergencyDirector.active(colony, EmergencyDirector.Kind.DEFENSE)
            && colony.getCitizenManager().getCitizens().size() <= 512
            && colony.getServerBuildingManager().getBuildings().size() <= 512
            && colony.getServerBuildingManager().getBuilding(restaurant.getID()) == restaurant
            && restaurant.getBuildingLevel() > 0
            && !UpgradeDirector.tornDown(restaurant)
            && !DashboardSiteSettings.protectedBuilding(colony, restaurant.getID())
            && allowed(colony, level, restaurant.getID())
            && automatic(colony, level, diner, restaurant)) {
            RestaurantMenuModule menu = (RestaurantMenuModule)restaurant.getModule(BuildingModules.RESTAURANT_MENU);
            if (menu != null
               && menu.getMenu().size() <= 64
               && menu.getMenu().contains(new ItemStorage(selected))
               && FoodUtils.canEat(selected, diner.getHomeBuilding(), diner.getWorkBuilding())) {
               AbstractEntityCitizen dinerEntity = (AbstractEntityCitizen)diner.getEntity().orElse(null);
               double value = FoodUtils.getFoodValue(selected, dinerEntity);
               if (Double.isFinite(value) && !(value <= 0.0)) {
                  NoPrivateCrafterWorkerModule workers = (NoPrivateCrafterWorkerModule)restaurant.getModule(BuildingModules.COOK_WORK);
                  if (workers != null
                     && !workers.getAssignedCitizen().isEmpty()
                     && workers.getAssignedCitizen().size() <= 8
                     && BuildingUtils.canAutoHire(restaurant, workers.getHiringMode(), workers.getJobEntry())) {
                     List<AbstractEntityCitizen> cooks = new ArrayList<>();

                     for (ICitizenData person : workers.getAssignedCitizen()) {
                        if (!(person.getJob() instanceof JobCook job)
                           || job.getClass() != JobCook.class
                           || person.getWorkBuilding() != restaurant
                           || !automatic(colony, level, person, null)) {
                           return null;
                        }

                        cooks.add((AbstractEntityCitizen)person.getEntity().orElseThrow());
                     }

                     if (servingCook != null && cooks.stream().noneMatch(actor -> actor == servingCook)) {
                        return null;
                     }

                     Set<ItemStorage> observedMenu = new HashSet<>();

                     for (ItemStorage item : menu.getMenu()) {
                        observedMenu.add(new ItemStorage(item.getItemStack().copy()));
                     }

                     return new NativeDiningRations.Context(colony, level, restaurant, diner, dinerEntity, List.copyOf(cooks), Set.copyOf(observedMenu), value);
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
      } else {
         return null;
      }
   }

   private static NativeDiningRations.Crisis crisis(
      BuildingCook restaurant, AbstractEntityCitizen servingCook, ICitizenData diner, ItemStack selected, boolean direct
   ) {
      return crisis(restaurant, servingCook, diner, selected, direct, true);
   }

   private static NativeDiningRations.Crisis crisis(
      BuildingCook restaurant, AbstractEntityCitizen servingCook, ICitizenData diner, ItemStack selected, boolean direct, boolean useHistory
   ) {
      NativeDiningRations.Context context = context(restaurant, servingCook, diner, selected);
      if (context == null) {
         return null;
      }

      IColony colony = context.colony();
      ServerLevel level = context.level();
      double value = context.value();
      NativeDiningRations.Episode prior = useHistory ? episode(context, selected) : null;
      List<ICitizenData> hungry = new ArrayList<>();
      boolean critical = false;
      double lowestSaturation = Double.POSITIVE_INFINITY;

      for (ICitizenData person : colony.getCitizenManager().getCitizens()) {
         AbstractEntityCitizen actor = (AbstractEntityCitizen)person.getEntity().orElse(null);
         if (actor != null
            && !(person.getJob() instanceof JobCook)
            && !person.isWorking()
            && (!person.justAte() || prior != null && person == diner)
            && !person.isAsleep()
            && !person.getCitizenDiseaseHandler().isSick()
            && Double.isFinite(person.getSaturation())
            && !(person.getSaturation() < 0.0)
            && (!(person.getSaturation() >= 10.0) || (direct || prior != null) && person == diner)
            && automatic(colony, level, person, person == diner ? restaurant : null)) {
            InventoryCitizen bag = person.getInventory();
            if (bag.getSlots() > 128) {
               return null;
            }

            boolean personalMeal = false;

            for (int slot = 0; slot < bag.getSlots(); slot++) {
               ItemStack stack = bag.getStackInSlot(slot);
               if (!stack.isEmpty() && FoodUtils.canEat(stack, person.getHomeBuilding(), person.getWorkBuilding())) {
                  personalMeal = true;
                  break;
               }
            }

            if (!personalMeal) {
               if (!FoodUtils.canEat(selected, person.getHomeBuilding(), person.getWorkBuilding())
                  || !sameValue(value, FoodUtils.getFoodValue(selected, actor))) {
                  return null;
               }

               hungry.add(person);
               critical |= person.getSaturation() <= 2.5;
               lowestSaturation = Math.min(lowestSaturation, person.getSaturation());
               if (hungry.size() > 64) {
                  return null;
               }
            }
         }
      }

      boolean earlyBread = prior == null && !critical && hungry.size() >= 2
         && waitingForHarvest(context, selected, lowestSaturation);
      if (!hungry.isEmpty() && (prior != null || hungry.size() >= 2 && critical || earlyBread)
            && hungry.stream().anyMatch(personx -> personx == diner)) {
         Map<ItemStorage, Long> stock = readyStock(colony, level, restaurant, context.cooks(), context.menu());
         if (stock != null && !stock.isEmpty()) {
            long ready = 0L;

            for (Entry<ItemStorage, Long> entry : stock.entrySet()) {
               ItemStack food = entry.getKey().getItemStack();
               if (earlyBread && !ItemStack.isSameItemSameComponents(food, selected)) { return null; }

               for (ICitizenData person : hungry) {
                  if (!FoodUtils.canEat(food, person.getHomeBuilding(), person.getWorkBuilding())
                     || !sameValue(value, FoodUtils.getFoodValue(food, (AbstractEntityCitizen)person.getEntity().orElseThrow()))) {
                     return null;
                  }
               }

               ready += entry.getValue();
            }

            long ordinary = 0L;

            for (ICitizenData person : hungry) {
               int base = (int)Math.max(1.0, (60.0 - person.getSaturation()) / value);
               ordinary += (int)Math.ceil(base * 1.5);
            }

            if (prior != null && ready >= prior.ordinary()) {
               return crisis(restaurant, servingCook, diner, selected, direct, false);
            }

            long shortageBill = prior == null ? ordinary : prior.ordinary();
            return ready > 0L && ready < shortageBill
               ? new NativeDiningRations.Crisis(
                  (int)Math.max(1L, Math.min(2147483647L, ready / hungry.size())),
                  value,
                  lowestSaturation,
                  prior == null ? ordinary : prior.ordinary(), List.copyOf(hungry),
                  context,
                  prior
               )
               : null;
         } else {
            return null;
         }
      } else {
         return null;
      }
   }

   // Until a farm's first surplus is cooked, early restaurant visits can
   // consume a full day's bread in a single handout. Share that finite
   // bridge only when the working farm has no ready crop meals at the hut.
   private static boolean waitingForHarvest(Context context, ItemStack selected, double lowest) {
      if (lowest > 8.0 || !selected.is(net.minecraft.world.item.Items.BREAD)
            || !SupplyAcquisitions.plain(selected) || !AdaptiveDevelopment.enabled(context.colony())
            || !context.menu().contains(new ItemStorage(new ItemStack(net.minecraft.world.item.Items.BAKED_POTATO)))
            || !AutopilotConfig.hutProcurement(context.colony())) { return false; }
      var colony = context.colony();
      for (var hut : colony.getServerBuildingManager().getBuildings().values()) {
         if (hut instanceof com.minecolonies.core.colony.buildings.workerbuildings.BuildingFarmer farm
               && farm.isBuilt() && !UpgradeDirector.tornDown(farm) && allowed(colony, context.level(), farm.getID())
               && !DashboardSiteSettings.protectedBuilding(colony, farm.getID())
               && farm.getAllAssignedCitizen().stream().anyMatch(c -> automatic(colony, context.level(), c, null))) {
            var fields = farm.getModule(BuildingModules.FARMER_FIELDS);
            if (fields != null && !fields.assignManually() && fields.getOwnedExtensions().size() <= 16
                  && fields.getOwnedExtensions().stream().anyMatch(extension -> extension instanceof com.minecolonies.core.colony.buildingextensions.FarmField field
                     && farm.getID().equals(field.getBuildingId()) && context.level().isLoaded(field.getPosition())
                     && colony.getServerBuildingManager().getMatchingBuildingExtension(field.getId()) == field
                     && NativeFarmerDump.seed(field).is(net.minecraft.world.item.Items.POTATO))) { return true; }
         }
      }
      return false;
   }

   private static Map<ItemStorage, Long> readyStock(
      IColony colony, ServerLevel level, BuildingCook restaurant, List<AbstractEntityCitizen> cooks, Set<ItemStorage> menu
   ) {
      Set<IItemHandler> handlers = sharedInventories(colony, level, restaurant, cooks);
      if (handlers == null) {
         return null;
      }

      Map<ItemStorage, Long> result = new LinkedHashMap<>();
      int slots = 0;

      for (IItemHandler inventory : handlers) {
         slots += inventory.getSlots();
         if (slots > 4096) {
            return null;
         }

         for (int slot = 0; slot < inventory.getSlots(); slot++) {
            ItemStack stack = inventory.getStackInSlot(slot);
            if (!stack.isEmpty() && FoodUtils.EDIBLE.test(stack)) {
               ItemStorage key = new ItemStorage(stack.copy());
               if (menu.contains(key)) {
                  result.merge(key, (long)stack.getCount(), Long::sum);
                  if (result.size() > 64) {
                     return null;
                  }
               }
            }
         }
      }

      return result;
   }

   private static Set<IItemHandler> sharedInventories(IColony colony, ServerLevel level, BuildingCook restaurant, List<AbstractEntityCitizen> cooks) {
      if (restaurant.getContainers().size() > 64) {
         return null;
      }

      Set<IItemHandler> handlers = Collections.newSetFromMap(new IdentityHashMap<>());

      for (AbstractEntityCitizen cook : cooks) {
         if (!cook.getCitizenData().isAsleep() && restaurant.isInBuilding(cook.blockPosition())) {
            handlers.add(cook.getInventoryCitizen());
         }
      }

      HashSet<BlockPos> positions = new HashSet<>(restaurant.getContainers());
      positions.add(restaurant.getID());
      if (positions.size() > 64) {
         return null;
      }

      for (BlockPos at : positions) {
         if (!allowed(colony, level, at)
            || !(level.getBlockEntity(at) instanceof TileEntityRack rack)
            || at.equals(restaurant.getID()) && restaurant.getTileEntity() != rack
            || !at.equals(restaurant.getID())
               && (
                  !HutPlacement.ownsStorage(restaurant, at)
                     || !restaurant.isInBuilding(at)
                     || !((RackOwnerAccessor)rack).colonyautopilot$buildingPosition().equals(restaurant.getID())
               )) {
            return null;
         }

         handlers.add(rack.getInventory());
      }

      return handlers;
   }

   private static long homogeneousStock(NativeDiningRations.Context context, ItemStack selected, Set<IItemHandler> handlers) {
      if (handlers == null) {
         return -1L;
      }

      long count = 0L;
      int slots = 0;

      for (IItemHandler inventory : handlers) {
         slots += inventory.getSlots();
         if (slots > 4096) {
            return -1L;
         }

         for (int slot = 0; slot < inventory.getSlots(); slot++) {
            ItemStack stack = inventory.getStackInSlot(slot);
            if (!stack.isEmpty() && FoodUtils.EDIBLE.test(stack) && context.menu().contains(new ItemStorage(stack))) {
               if (!ItemStack.isSameItemSameComponents(stack, selected)) {
                  return -1L;
               }

               count += stack.getCount();
            }
         }
      }

      return count;
   }

   private static long exactCount(IItemHandler inventory, ItemStack selected) {
      if (inventory.getSlots() > 128) {
         return -1L;
      }

      long count = 0L;

      for (int slot = 0; slot < inventory.getSlots(); slot++) {
         ItemStack stack = inventory.getStackInSlot(slot);
         if (!stack.isEmpty() && ItemStack.isSameItemSameComponents(stack, selected)) {
            count += stack.getCount();
         }
      }

      return count;
   }

   private static boolean sameSlots(IItemHandler inventory, ItemStack[] expected) {
      if (inventory.getSlots() != expected.length) {
         return false;
      }

      for (int slot = 0; slot < expected.length; slot++) {
         if (!ItemStack.matches(expected[slot], inventory.getStackInSlot(slot))) {
            return false;
         }
      }

      return true;
   }

   static boolean automatic(IColony colony, ServerLevel level, ICitizenData person, BuildingCook presentAt) {
      if (person != null
         && !person.isChild()
         && !person.isPaused()
         && person.getColony() == colony
         && colony.getCitizenManager().getCivilian(person.getId()) == person
         && person.getEntity().orElse(null) instanceof EntityCitizen actor
         && actor.isAlive()
         && !actor.isRemoved()
         && actor.level() == level
         && actor.getCitizenData() == person
         && person.getUUID().equals(actor.getUUID())
         && Double.isFinite(person.getSaturation())
         && !(person.getSaturation() < 0.0)
         && allowed(colony, level, actor.blockPosition())
         && (presentAt == null || presentAt.isInBuilding(actor.blockPosition()))
         && !WorkforceDirector.protectedEmployment(colony, person)
         && !CareerDirector.training(person)
         && ProviderMilitary.changeHold(
               person,
               MilitaryApi.CitizenOperation.ECONOMIC_WORK,
               person.getJob() == null ? null : person.getJob().getJobRegistryEntry().getKey(),
               presentAt == null ? (person.getWorkBuilding() == null ? null : person.getWorkBuilding().getID()) : presentAt.getID()
            )
            == null
         && !HutRecipeProcurement.onDelivery(actor)
         && !FoundingTimber.carrying(actor)
         && !CitizenWoodConversion.carrying(actor)
         && !CarpenterPrerequisite.carrying(actor)
         && !FoundingFood.ownsMovement(actor)) {
         IBuilding hut = person.getJob() == null ? person.getHomeBuilding() : person.getWorkBuilding();
         if (hut == null
            || hut.getColony() != colony
            || colony.getServerBuildingManager().getBuilding(hut.getID()) != hut
            || hut.getBuildingLevel() <= 0
            || UpgradeDirector.tornDown(hut)
            || DashboardSiteSettings.protectedBuilding(colony, hut.getID())
            || !allowed(colony, level, hut.getID())) {
            return false;
         }

         if (person.getJob() != null) {
            return hut.getModules(WorkerBuildingModule.class)
               .stream()
               .anyMatch(module -> module.hasAssignedCitizen(person) && BuildingUtils.canAutoHire(hut, module.getHiringMode(), module.getJobEntry()));
         }

         LivingBuildingModule living = (LivingBuildingModule)hut.getModule(LivingBuildingModule.class);
         return living != null
            && living.getAssignedCitizen().contains(person)
            && living.getHiringMode() != HiringMode.MANUAL
            && living.getHiringMode() != HiringMode.LOCKED;
      } else {
         return false;
      }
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

   private static boolean sameValue(double first, double second) {
      return Double.isFinite(first) && Double.isFinite(second) && first > 0.0 && Math.abs(first - second) < 1.0E-6;
   }

   private static boolean sameMenu(Set<ItemStorage> first, Set<ItemStorage> second) {
      return first.size() == second.size()
         && first.stream().allMatch(item -> second.stream().anyMatch(other -> ItemStack.isSameItemSameComponents(item.getItemStack(), other.getItemStack())));
   }

   private record Context(
      IColony colony,
      ServerLevel level,
      BuildingCook restaurant,
      ICitizenData diner,
      AbstractEntityCitizen dinerActor,
      List<AbstractEntityCitizen> cooks,
      Set<ItemStorage> menu,
      double value
   ) {
   }

   private record Crisis(
      int share, double foodValue, double lowestSaturation, long ordinary, List<ICitizenData> hungry, NativeDiningRations.Context context, NativeDiningRations.Episode episode
   ) {
   }

   private record Episode(
      WeakReference<IColony> colony,
      WeakReference<ServerLevel> level,
      WeakReference<BuildingCook> restaurant,
      ItemStack food,
      Set<ItemStorage> menu,
      double value,
      long ordinary,
      long issued
   ) {
   }

   public static final class Serving {
      private final NativeDiningRations.Crisis crisis;
      private final AbstractEntityCitizen cook;
      private final ItemStack food;
      private final int amount;
      private final boolean direct;
      private final boolean reduced;
      private final long tick;
      private final long source;
      private final long target;
      private final Set<IItemHandler> sourceHandlers;
      private final ItemStack[] directBag;
      private final double saturation;
      private final Object job;
      private final IBuilding workplace;
      private final IBuilding home;
      private final List<Object> cookJobs;
      private final List<Object> cookAis;
      private boolean settled;

      private Serving(NativeDiningRations.Crisis crisis, AbstractEntityCitizen cook, ItemStack food, int amount, int nativeRequested, boolean direct) {
         this.crisis = crisis;
         this.cook = cook;
         this.food = food.copyWithCount(1);
         this.amount = amount;
         this.direct = direct;
         this.reduced = amount < nativeRequested;
         NativeDiningRations.Context context = crisis.context();
         this.tick = context.level().getGameTime();
         this.sourceHandlers = NativeDiningRations.sharedInventories(context.colony(), context.level(), context.restaurant(), context.cooks());
         this.source = NativeDiningRations.homogeneousStock(context, this.food, this.sourceHandlers);
         this.target = NativeDiningRations.exactCount(context.diner().getInventory(), this.food);
         InventoryCitizen bag = context.diner().getInventory();
         this.directBag = new ItemStack[direct && bag.getSlots() <= 128 ? bag.getSlots() : 0];

         for (int slot = 0; slot < this.directBag.length; slot++) {
            this.directBag[slot] = bag.getStackInSlot(slot).copy();
         }

         this.saturation = context.diner().getSaturation();
         this.job = context.diner().getJob();
         this.workplace = context.diner().getWorkBuilding();
         this.home = context.diner().getHomeBuilding();
         this.cookJobs = new ArrayList<>();
         this.cookAis = new ArrayList<>();

         for (AbstractEntityCitizen actor : context.cooks()) {
            IJob<?> workerJob = actor.getCitizenData().getJob();
            this.cookJobs.add(workerJob);
            this.cookAis.add(workerJob.getWorkerAI());
         }
      }

      public int amount() {
         return this.amount;
      }
   }
}
