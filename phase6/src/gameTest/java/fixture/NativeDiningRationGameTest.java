package fixture;

import com.backwards.colonyautopilot.ColonySettings;
import com.ldtteam.structurize.storage.StructurePacks;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.buildings.HiringMode;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.crafting.ItemStorage;
import com.minecolonies.api.entity.citizen.AbstractEntityCitizen;
import com.minecolonies.api.tileentities.AbstractTileEntityColonyBuilding;
import com.minecolonies.api.util.FoodUtils;
import com.minecolonies.core.colony.Colony;
import com.minecolonies.core.colony.buildings.modules.BuildingModules;
import com.minecolonies.core.colony.buildings.modules.FurnaceUserModule;
import com.minecolonies.core.colony.buildings.modules.LivingBuildingModule;
import com.minecolonies.core.colony.buildings.modules.NoPrivateCrafterWorkerModule;
import com.minecolonies.core.colony.buildings.modules.RestaurantMenuModule;
import com.minecolonies.core.colony.buildings.modules.settings.BoolSetting;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingCook;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingTownHall;
import com.minecolonies.core.colony.jobs.JobCook;
import com.minecolonies.core.entity.ai.minimal.EntityAIEatTask;
import com.minecolonies.core.entity.ai.workers.service.EntityAIWorkCook;
import com.minecolonies.core.entity.citizen.EntityCitizen;
import com.minecolonies.core.tileentities.TileEntityRack;
import com.mojang.authlib.GameProfile;
import com.mojang.logging.LogUtils;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.IItemHandlerModifiable;
import net.neoforged.neoforge.items.ItemHandlerHelper;

@GameTestHolder("colonyautopilot_dining_rations")
@PrefixGameTestTemplate(false)
public final class NativeDiningRationGameTest {
   @GameTest(template = "colony", batch = "native_ration_handout", timeoutTicks = 6000)
   public static void nativeCookSharesThreeActualMealsAcrossThreePresentHungryAdults(GameTestHelper test) {
      open(test, 0);
   }

   @GameTest(template = "colony", batch = "native_ration_self_withdrawal", timeoutTicks = 6000)
   public static void nativeRestaurantSelfWithdrawalSharesThreeActualMeals(GameTestHelper test) {
      open(test, 1);
   }

   @GameTest(template = "colony", batch = "native_ration_direct_three", timeoutTicks = 6000)
   public static void nativeFullInventoryFeedingSharesThreeMealsWithoutRepeatDebit(GameTestHelper test) {
      open(test, 2);
   }

   @GameTest(template = "colony", batch = "native_ration_direct_six", timeoutTicks = 6000)
   public static void nativeFullInventoryFeedingRetainsSixMealsUntilEveryDinerGetsTwo(GameTestHelper test) {
      open(test, 3);
   }

   @GameTest(template = "colony", batch = "native_ration_late_handout", timeoutTicks = 6000)
   public static void nativeCookRetainsScarceMealsForOwnedHungryAdultsWhoArriveLater(GameTestHelper test) {
      open(test, 4);
   }

   @GameTest(template = "colony", batch = "native_ration_late_self", timeoutTicks = 6000)
   public static void nativeSelfWithdrawalRetainsScarceMealsForOwnedHungryAdultsOutside(GameTestHelper test) {
      open(test, 5);
   }

   @GameTest(template = "colony", batch = "native_ration_late_direct", timeoutTicks = 6000)
   public static void nativeDirectFeedingRetainsScarceMealsAndRefusesRepeatsUntilLateDinersArrive(GameTestHelper test) {
      open(test, 6);
   }

   @GameTest(template = "colony", batch = "native_farmer_kitchen_wait", timeoutTicks = 6000)
   public static void hungryFarmerPaysForOneMealWithoutTouchingSeeds(GameTestHelper test) {
      open(test, 12);
   }

   @GameTest(template = "colony", batch = "native_courier_pending_meal", timeoutTicks = 6000)
   public static void emptyCarrierKeepsPendingPickupDuringPaidMeal(GameTestHelper test) {
      open(test, 9);
   }

   @GameTest(template = "colony", batch = "native_courier_new_pickup", timeoutTicks = 6000)
   public static void cancelledDeliveryAndNewPickupProtectOneRemainingMeal(GameTestHelper test) {
      open(test, 11);
   }

   @GameTest(template = "colony", batch = "native_courier_stale_record", timeoutTicks = 6000)
   public static void emptyCarrierRetainsOrphanDeliveryRecordDuringPaidMeal(GameTestHelper test) {
      open(test, 10);
   }

   @GameTest(template = "colony", batch = "native_courier_self_service", timeoutTicks = 6000)
   public static void criticalCourierUsesStockedNativeKitchenOnlyAfterWaiting(GameTestHelper test) {
      open(test, 8);
   }

   @GameTest(template = "colony", batch = "native_ration_paid_recovery_repeat", timeoutTicks = 6000)
   public static void nativePaidMealsRetainShortageThroughActualHungerDebitAndRequeue(GameTestHelper test) {
      open(test, 7);
   }

   private static void open(GameTestHelper test, int mode) {
      if (StructurePacks.getStructurePack("Caledonia") == null) {
         test.runAfterDelay(5L, () -> open(test, mode));
      } else {
         BlockPos center = test.absolutePos(new BlockPos(600000 + mode * 512, 80, 600000));
         long originalDayTime = test.getLevel().getDayTime();
         if (mode == 7 || mode >= 9) {
            test.getLevel().setDayTime(2400L);
         }

         NativeFixtureReady.run(test, center, () -> scene(test, center, mode, originalDayTime));
      }
   }

   private static void scene(final GameTestHelper test, final BlockPos center, final int mode, final long originalDayTime) {
      final ServerLevel level = test.getLevel();
      final FakePlayer owner = FakePlayerFactory.get(level, new GameProfile(UUID.randomUUID(), "NativeRation" + mode));
      owner.setPos(Vec3.atBottomCenterOf(center));
      owner.setInvulnerable(true);
      level.addNewPlayer(owner);
      final Colony colony = (Colony)IColonyManager.getInstance().createColony(level, center, owner, "Finite native dining portions", "Caledonia");
      test.assertTrue(colony != null, "The actual native ration colony must register");
      if (mode == 7 || mode >= 9) {
         class AwaitActive {
            int polls;

            void ready() {
               colony.getPackageManager().getCloseSubscribers().add(owner);
               if (!colony.isActive()) {
                  if (this.polls++ >= 400) {
                     try {
                        IColonyManager.getInstance().deleteColonyByWorld(colony.getID(), false, level);
                     } finally {
                        owner.discard();
                        level.setDayTime(originalDayTime);
                     }

                     test.assertTrue(false, "The declared subscriber must activate the original colony through a real native tick");
                  } else {
                     test.runAfterDelay(5L, this::ready);
                  }
               } else {
                  NativeDiningRationGameTest.transactions(test, center, mode, originalDayTime, level, owner, colony);
               }
            }
         }

         new AwaitActive().ready();
      } else {
         transactions(test, center, mode, originalDayTime, level, owner, colony);
      }
   }

   private static void transactions(GameTestHelper test, BlockPos center, int mode, long originalDayTime, ServerLevel level, FakePlayer owner, Colony colony) {
      boolean deferred = false;
      try {
         boolean late = mode >= 4 && mode <= 6;
         if (mode == 7 || mode >= 9) {
            colony.getPackageManager().getCloseSubscribers().add(owner);
         }

         NativeCoordinatedSiteGameTests.prepareGround(test, colony, center);

         for (BlockPos at : BlockPos.betweenClosed(center.offset(-18, 0, -18), center.offset(18, 4, 18))) {
            level.setBlock(at, Blocks.AIR.defaultBlockState(), 2);
         }

         for (String key : List.of(
            "growth.expansion",
            "autoupgrade.enabled",
            "providence.enabled",
            "providence.restaurantMenus",
            "research.autoResearch",
            "workshops.warehouseStock",
            "workshops.teachRecipes",
            "cooperation.enabled",
            "workforce.enabled",
            "planning.earlyUniversity",
            "planning.hutProcurement",
            "planning.emergencyManagement",
            "strategy.enabled",
            "housing.enabled"
         )) {
            setting(test, colony, key, "false");
         }

         for (String key : List.of("growth.enabled", "growth.needsDriven", "planning.realisticProgression", "production.enabled", "strategy.allowSpending")) {
            setting(test, colony, key, "true");
         }

         setting(test, colony, "strategy.mode", "auto");
         NativeStrategicGovernorGameTests.hut(test, colony, ModBlocks.blockHutTownHall, center.north(12), "fundamentals/townhall", 1);
         BoolSetting moveIn = (BoolSetting)colony.getSettings().getSetting(BuildingTownHall.MOVE_IN);
         if (moveIn.getValue()) {
            moveIn.trigger();
         }

         BuildingCook restaurant = (BuildingCook)NativeStrategicGovernorGameTests.hut(test, colony, ModBlocks.blockHutCook, center, "fundamentals/cook", 1);
         BlockPos min = center.offset(-5, -1, -5);
         BlockPos max = center.offset(5, 3, 5);
         restaurant.setCorners(min, max);
         ((AbstractTileEntityColonyBuilding)level.getBlockEntity(center)).setSchematicCorners(min, max);
         BlockPos oven = center.east(3);
         level.setBlockAndUpdate(oven, Blocks.FURNACE.defaultBlockState());
         ((FurnaceUserModule)restaurant.getModule(BuildingModules.FURNACE)).onBlockPlacedInBuilding(level.getBlockState(oven), oven, level);
         NoPrivateCrafterWorkerModule workers = (NoPrivateCrafterWorkerModule)restaurant.getModule(BuildingModules.COOK_WORK);
         workers.setHiringMode(HiringMode.AUTO);
         NativeStrategicGovernorGameTests.staff(test, colony, restaurant, workers, center.south());
         ICitizenData cook = workers.getFirstCitizen();
         EntityCitizen cookActor = (EntityCitizen)cook.getEntity().orElseThrow();
         cookActor.setNoAi(true);
         cookActor.setPersistenceRequired();
         cookActor.setPos(Vec3.atBottomCenterOf(center.south()));
         cook.setSaturation(35.0);
         cook.setPaused(false);
         clear(cook.getInventory());
         cook.getJob().createAI();
         EntityAIWorkCook ai = (EntityAIWorkCook)cook.getJob().getWorkerAI();
         RestaurantMenuModule menu = (RestaurantMenuModule)restaurant.getModule(BuildingModules.RESTAURANT_MENU);

         for (ItemStorage item : List.copyOf(menu.getMenu())) {
            menu.removeMenuItem(item.getItemStack());
         }

         menu.addMenuItem(new ItemStack(Items.BAKED_POTATO));
         TileEntityRack stock = (TileEntityRack)level.getBlockEntity(center);
         clear(stock.getInventory());
         if (mode == 12) {
            var farm = NativeStrategicGovernorGameTests.hut(test, colony, ModBlocks.blockHutFarmer,
                  center.east(12), "agriculture/horticulture/farmer", 1);
            var module = farm.getModule(com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule.class);
            module.setHiringMode(HiringMode.AUTO);
            NativeStrategicGovernorGameTests.staff(test, colony, farm, module, center.south(2));
            var person = module.getFirstCitizen();
            var actor = (EntityCitizen)person.getEntity().orElseThrow();
            actor.setNoAi(true);
            actor.setPos(Vec3.atBottomCenterOf(center.south(2)));
            actor.setOnGround(true);
            person.setPaused(false);
            person.setWorking(false);
            person.setJustAte(false);
            person.setSaturation(0);
            var bag = person.getInventory();
            clear(bag);
            var seeds = new ItemStack(Items.WHEAT_SEEDS, 64);
            bag.setStackInSlot(0, seeds.copy());
            var task = new EntityAIEatTask(actor);
            stock.getInventory().setStackInSlot(0, new ItemStack(Items.BAKED_POTATO));
            test.assertTrue(!com.backwards.colonyautopilot.NativeDiningRations.criticalFarmer(actor, center),
                  "A lone meal must remain under normal native allocation");
            stock.getInventory().setStackInSlot(0, new ItemStack(Items.BAKED_POTATO, 2));
            method(EntityAIEatTask.class, "searchRestaurant").invoke(task);
            var ticks = EntityAIEatTask.class.getDeclaredField("waitingTicks");
            ticks.setAccessible(true);
            ticks.setInt(task, 12);
            var step = method(EntityAIEatTask.class, "goToEatingPlace").invoke(task);
            test.assertTrue(step == EntityAIEatTask.EatingState.GET_FOOD_YOURSELF && person.getSaturation() == 0
                  && count(stock.getInventory()) == 2, "Waiting should only select native self-service, got " + step);
            method(EntityAIEatTask.class, "getFoodYourself").invoke(task);
            test.assertTrue(count(stock.getInventory()) == 1 && count(bag) == 1 && person.getSaturation() == 0,
                  "Only one paid meal may leave the restaurant");
            for (int i = 0; i < 5 && person.getSaturation() == 0; i++) { method(EntityAIEatTask.class, "eat").invoke(task); }
            test.assertTrue(count(stock.getInventory()) == 1 && count(bag) == 0 && person.getSaturation() > 0
                  && ItemStack.matches(bag.getStackInSlot(0), seeds) && person.getWorkBuilding() == farm,
                  "The original farmer must eat the paid meal and retain the job and all seeds");
            test.succeed();
            return;
         }
         if (mode == 8 || mode >= 9) {
            var warehouse = mode >= 9 ? NativeStrategicGovernorGameTests.hut(test, colony, ModBlocks.blockHutWareHouse,
                  center.west(12), "craftsmanship/storage/warehouse", 1) : null;
            var hut = NativeStrategicGovernorGameTests.hut(test, colony, ModBlocks.blockHutDeliveryman, center.east(12), "craftsmanship/storage/deliveryman", 1);
            var module = hut.getModule(com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule.class);
            module.setHiringMode(HiringMode.AUTO);
            NativeStrategicGovernorGameTests.staff(test, colony, hut, module, center.south(2));
            var carrier = module.getFirstCitizen();
            var actor = (EntityCitizen)carrier.getEntity().orElseThrow();
            var job = (com.minecolonies.core.colony.jobs.JobDeliveryman)carrier.getJob();
            IBuilding client = null;
            actor.setNoAi(true);
            if (mode >= 9) {
               test.assertTrue(warehouse.getModule(com.minecolonies.core.colony.buildings.modules.CourierAssignmentModule.class)
                     .assignCitizen(carrier), "The native warehouse must assign the courier");
               var origin = EarlyCitizenCareGameTest.rack(test, warehouse).getInventory();
               carrier.setPaused(false);
               carrier.setSaturation(35);
               actor.setPersistenceRequired();
               client = NativeStrategicGovernorGameTests.hut(test, colony, ModBlocks.blockHutBuilder, warehouse.getID().north(8), "fundamentals/builder", 1);
               test.assertTrue(ItemHandlerHelper.insertItemStacked(origin, new ItemStack(Items.CARROT, 32), false).isEmpty(),
                     "Supply the real warehouse for the pending pickup");
            }
            final var customer = client;
            test.runAfterDelay(5L, () -> {
               try {
                  colony.getPackageManager().getCloseSubscribers().add(owner);
                  if (customer != null) {
                     job.createAI();
                     carrier.setWorking(true);
                     job.triggerActivityChangeAction(true);
                     var token = customer.createRequest(new com.minecolonies.api.colony.requestsystem.requestable.StackList(
                           List.of(new ItemStack(Items.CARROT)), "Customer delivery", 1), false);
                     var root = colony.getRequestManager().getRequestForToken(token);
                     // MineColonies pulls work from the shared warehouse queue when the courier asks for a task.
                     var task = job.getCurrentTask();
                     test.assertTrue(task != null && task.getRequest() instanceof com.minecolonies.api.colony.requestsystem.requestable.deliveryman.Delivery
                           && root.getChildren().contains(task.getId()) && job.getTaskQueue().contains(task.getId()),
                           "Courier must own the declared uncollected delivery");
                     if (mode == 10 || mode == 11) {
                        // Declare the observed stale native bookkeeping without taking
                        // any goods from the customer or the warehouse.
                        job.addConcurrentDelivery(task.getId());
                        job.onTaskDeletion(task.getId());
                        test.assertTrue(job.getTaskQueue().isEmpty()
                              && ((com.backwards.colonyautopilot.CourierMealCustody.NativeJob)job)
                                 .colonyautopilot$mealCustody().ongoing().contains(task.getId()),
                              "The original delivery record must survive the empty queue");
                        if (mode == 11) {
                           var manager = colony.getRequestManager();
                           manager.updateRequestState(token, com.minecolonies.api.colony.requestsystem.request.RequestState.CANCELLED);
                           var pickup = customer.createRequest(new com.minecolonies.api.colony.requestsystem.requestable.deliveryman.Pickup(
                                 5, colony.getDay(), 8), true);
                           var next = job.getCurrentTask();
                           test.assertTrue(manager.getRequestForToken(task.getId()) == null && next != null
                                 && pickup.equals(next.getId()) && job.getTaskQueue().contains(pickup)
                                 && ((com.backwards.colonyautopilot.CourierMealCustody.NativeJob)job)
                                    .colonyautopilot$mealCustody().ongoing().contains(task.getId()),
                                 "Must retain the deleted marker while owning the new uncollected pickup");
                        }
                     }

                  }
                  var original = List.copyOf(job.getTaskQueue());
                  var records = ((com.backwards.colonyautopilot.CourierMealCustody.NativeJob)job).colonyautopilot$mealCustody();
                  actor.setNoAi(true);
                  actor.setPos(Vec3.atBottomCenterOf(center.south(2)));
                  actor.setOnGround(true);
                  carrier.setSaturation(0);
                  carrier.setPaused(false);
                  if (customer == null) { carrier.setWorking(false); }
                  carrier.setJustAte(false);
                  clear(carrier.getInventory());
                  var eating = new EntityAIEatTask(actor);
                  int meals = mode == 11 ? 2 : 32;
                  test.assertTrue(ItemHandlerHelper.insertItemStacked(stock.getInventory(), new ItemStack(Items.BAKED_POTATO, meals), false).isEmpty(),
                        "Kitchen must hold the declared meals");
                  method(EntityAIEatTask.class, "searchRestaurant").invoke(eating);
                  var ready = method(EntityAIEatTask.class, "goToEatingPlace");
                  var ticks = EntityAIEatTask.class.getDeclaredField("waitingTicks");
                  ticks.setAccessible(true);
                  ticks.setInt(eating, 12);
                  carrier.getInventory().setStackInSlot(0, new ItemStack(Items.STICK));
                  test.assertTrue(!com.backwards.colonyautopilot.NativeDiningRations.criticalCourier(actor, center),
                        "Unknown cargo must prevent expedited service");
                  clear(carrier.getInventory());
                  var state = ready.invoke(eating);
                  test.assertTrue(state == EntityAIEatTask.EatingState.GET_FOOD_YOURSELF
                        && count(stock.getInventory()) == meals && carrier.getSaturation() == 0,
                        "Only native self-service may follow the wait. Mode " + mode + " next=" + state + " custody=" + records);
                  method(EntityAIEatTask.class, "getFoodYourself").invoke(eating);
                  test.assertTrue(job.getTaskQueue().equals(original) && records.equals(
                        ((com.backwards.colonyautopilot.CourierMealCustody.NativeJob)job).colonyautopilot$mealCustody()),
                        "Withdrawing lunch must preserve all pickup work and custody records");
                  int received = count(carrier.getInventory());
                  test.assertTrue(received > 0 && (mode != 11 || received == 1)
                        && count(stock.getInventory()) + received == meals && carrier.getSaturation() == 0,
                        "A native physical withdrawal must pay for every item without granting saturation");
                  if (mode == 11) {
                     var eat = method(EntityAIEatTask.class, "eat");
                     for (int attempt = 0; attempt < 5 && carrier.getSaturation() == 0; attempt++) { eat.invoke(eating); }
                     test.assertTrue(carrier.getSaturation() > 0 && count(carrier.getInventory()) == 0
                           && count(stock.getInventory()) == 1 && job.getTaskQueue().equals(original) && records.equals(
                                 ((com.backwards.colonyautopilot.CourierMealCustody.NativeJob)job).colonyautopilot$mealCustody()),
                           "Consume the independently paid meal with the pending pickup and stale marker intact");
                     carrier.setSaturation(0);
                     carrier.getInventory().setStackInSlot(0, new ItemStack(Items.BAKED_POTATO));
                     test.assertTrue(!hut.canEat(new ItemStack(Items.BAKED_POTATO)), "A different stack cannot reuse a meal receipt");
                  }
                  test.succeed();
               } catch (Exception error) {
                  throw new IllegalStateException(error);
               } finally {
                  closeDining(colony, level, owner, mode, originalDayTime);
               }
            });
            deferred = true;
            return;
         }
         List<NativeDiningRationGameTest.Person> diners = new ArrayList<>();

         for (int i = 0; i < 3; i++) {
            IBuilding home = NativeStrategicGovernorGameTests.hut(
               test, colony, ModBlocks.blockHutHome, center.east(12).offset(0, 0, (i - 1) * 6), "fundamentals/residence", 1
            );
            ((LivingBuildingModule)home.getModule(LivingBuildingModule.class)).setHiringMode(HiringMode.AUTO);
            ICitizenData person = colony.getCitizenManager().createAndRegisterCivilianData();
            person.setIsChild(false);
            BlockPos at = late && i > 0 ? center.east(18).offset(0, 0, (i - 1) * 2) : center.south(2).offset(i - 1, 0, 0);
            colony.getCitizenManager().spawnOrCreateCivilian(person, level, List.of(at), true);
            test.assertTrue(
               person.getEntity().isPresent() && ((LivingBuildingModule)home.getModule(LivingBuildingModule.class)).assignCitizen(person),
               "Each real hungry adult must own its original native Residence"
            );
            EntityCitizen actor = (EntityCitizen)person.getEntity().orElseThrow();
            actor.setNoAi(true);
            actor.setPersistenceRequired();
            actor.setPos(Vec3.atBottomCenterOf(at));
            actor.setOnGround(true);
            person.setSaturation(0.0);
            person.setWorking(false);
            person.setJustAte(false);
            person.setPaused(false);
            clear(person.getInventory());
            boolean fullBag = mode == 2 || mode == 3 || mode == 6;
            if (fullBag) {
               for (int slot = 0; slot < person.getInventory().getSlots(); slot++) {
                  person.getInventory().setStackInSlot(slot, new ItemStack(Items.COBBLESTONE, 64));
               }
            }

            test.assertTrue(
               restaurant.isInBuilding(actor.blockPosition()) == (!late || i == 0)
                  && FoodUtils.canEat(new ItemStack(Items.BAKED_POTATO), home, null)
                  && (!fullBag || !person.getInventory().hasSpace()),
               "Declared native presence, food eligibility and bag capacity must hold"
            );
            diners.add(
               new NativeDiningRationGameTest.Person(person, actor, home, new EntityAIEatTask(actor), actor.position(), inventory(level, person.getInventory()))
            );
         }

         int meals = mode == 7 ? 33 : (late ? 8 : (mode == 3 ? 6 : 3));
         IItemHandler source = (IItemHandler)(mode != 1 && mode != 5 ? cook.getInventory() : stock.getInventory());
         test.assertTrue(
            ItemHandlerHelper.insertItemStacked(source, new ItemStack(Items.BAKED_POTATO, meals), false).isEmpty(),
            "The finite native ready-food input must fit"
         );
         NativeDiningRationGameTest.Scene s = new NativeDiningRationGameTest.Scene(
            test,
            level,
            colony,
            restaurant,
            cook,
            ai,
            stock,
            List.copyOf(diners),
            ((CompoundTag)colony.getRequestManager().serializeNBT(level.registryAccess())).copy(),
            cook.getJob(),
            meals
         );
         test.assertTrue(
            total(s) == meals && diners.stream().allMatch(person -> person.data().getSaturation() == 0.0),
            "Only the declared finite cooked items exist before native service"
         );
         NativeCookObservation.reset(colony);
         if (mode == 7 || mode >= 9) {
            paidRecoveryRepeat(s);
         } else if (late) {
            lateDiners(s, mode);
         } else if (mode == 1) {
            withdraw(s);
         } else if (mode >= 2) {
            direct(s, mode == 3 ? 2 : 1);
         } else {
            handout(s);
         }

         identities(s, late);
         LogUtils.getLogger()
            .info(
               "[NATIVE DINING RATIONS] PASS route={} declared={} diners={} tally={} remaining={}",
               new Object[]{
                  mode,
                  meals,
                  diners.stream().map(person -> person.data().getId() + ":" + person.data().getSaturation()).toList(),
                  NativeCookObservation.tally(colony),
                  total(s)
               }
            );
         test.succeed();
      } catch (Throwable error) {
         Throwable cause = error instanceof InvocationTargetException wrapped && wrapped.getCause() != null ? wrapped.getCause() : error;
         LogUtils.getLogger().error("Native dining ration transaction failed", cause);
         if (cause instanceof RuntimeException runtime) {
            throw runtime;
         }

         throw new IllegalStateException("Native dining ration transaction failed: " + cause, cause);
      } finally {
         if (!deferred) { closeDining(colony, level, owner, mode, originalDayTime); }
      }
   }

   private static void closeDining(Colony colony, ServerLevel level, FakePlayer owner, int mode, long originalDayTime) {
         try {
            IColonyManager.getInstance().deleteColonyByWorld(colony.getID(), false, level);
         } finally {
            owner.discard();
            if (mode == 7 || mode >= 9) {
               level.setDayTime(originalDayTime);
            }
         }
   }

   private static void handout(NativeDiningRationGameTest.Scene s) throws Exception {
      Deque<AbstractEntityCitizen> queue = nativeQueue(s);
      List<AbstractEntityCitizen> order = List.copyOf(queue);

      for (int i = 0; i < order.size(); i++) {
         AbstractEntityCitizen actor = order.get(i);
         int before = count(s.cook().getInventory());
         method(EntityAIWorkCook.class, "serveFoodToCitizen").invoke(s.ai());
         s.test()
            .assertTrue(
               count(s.cook().getInventory()) == before - 1
                  && count(actor.getInventoryCitizen()) == 1
                  && actor.getCitizenData().getSaturation() == 0.0
                  && total(s) == 3,
               "Each actual native handout must transfer exactly one paid item before any native meal"
            );
      }

      NativeCookObservation.Tally tally = NativeCookObservation.tally(s.colony());
      s.test()
         .assertTrue(
            queue.isEmpty() && tally.transferred() == 3L && tally.directlyFed() == 0L && tally.invalid() == 0L,
            "All three real native Cook transfers must have conserved source and destination evidence"
         );
      consumeReceived(s);
   }

   private static void withdraw(NativeDiningRationGameTest.Scene s) throws Exception {
      for (NativeDiningRationGameTest.Person person : s.diners()) {
         method(EntityAIEatTask.class, "searchRestaurant").invoke(person.eating());
         Field restaurantField = EntityAIEatTask.class.getDeclaredField("restaurantPos");
         restaurantField.setAccessible(true);
         s.test()
            .assertTrue(
               s.restaurant().getID().equals(restaurantField.get(person.eating())),
               "Native Restaurant discovery must select the real stocked kitchen before self-collection"
            );
         int before = count(s.stock().getInventory());
         method(EntityAIEatTask.class, "getFoodYourself").invoke(person.eating());
         s.test()
            .assertTrue(
               count(s.stock().getInventory()) == before - 1
                  && count(person.data().getInventory()) == 1
                  && person.data().getSaturation() == 0.0
                  && total(s) == 3,
               "Each already-reached native self-withdrawal must move exactly one existing meal"
            );
      }

      s.test()
         .assertTrue(
            count(s.cook().getInventory()) == 0 && NativeCookObservation.tally(s.colony()).served() == 0L,
            "Native self-collection retains its own source route and is not mislabeled as a Cook handout"
         );
      consumeReceived(s);
   }

   private static void direct(NativeDiningRationGameTest.Scene s, int portion) throws Exception {
      Deque<AbstractEntityCitizen> queue = nativeQueue(s);
      List<AbstractEntityCitizen> order = List.copyOf(queue);
      AbstractEntityCitizen first = order.get(0);
      AbstractEntityCitizen second = order.get(1);
      AbstractEntityCitizen third = order.get(2);
      directCall(s, first, portion);
      retry(s, queue, first);
      directCall(s, second, portion);
      retry(s, queue, first);
      retry(s, queue, second);
      s.test()
         .assertTrue(
            third.getCitizenData().getSaturation() == 0.0 && count(s.cook().getInventory()) == portion,
            "The last critical native recipient must retain its entire actual meal before service"
         );
      directCall(s, third, portion);
      NativeCookObservation.Tally tally = NativeCookObservation.tally(s.colony());
      s.test()
         .assertTrue(
            queue.isEmpty() && total(s) == 0 && tally.transferred() == 0L && tally.directlyFed() == s.initialMeals() && tally.invalid() == 0L,
            "Every direct feed must pay a real item, and repeated recipients may consume no peer's remainder"
         );

      for (NativeDiningRationGameTest.Person person : s.diners()) {
         s.test()
            .assertTrue(
               person.data().getSaturation() > 0.0 && inventory(s.level(), person.data().getInventory()).equals(person.inventory()),
               "Direct native feeding must improve each recipient while preserving every original full-bag item"
            );
      }
   }

   private static void directCall(NativeDiningRationGameTest.Scene s, AbstractEntityCitizen actor, int portion) throws Exception {
      int before = count(s.cook().getInventory());
      double saturation = actor.getCitizenData().getSaturation();
      double value = FoodUtils.getFoodValue(new ItemStack(Items.BAKED_POTATO), (AbstractEntityCitizen)s.cook().getEntity().orElseThrow());
      method(EntityAIWorkCook.class, "serveFoodToCitizen").invoke(s.ai());
      s.test()
         .assertTrue(
            count(s.cook().getInventory()) == before - portion && Math.abs(actor.getCitizenData().getSaturation() - saturation - portion * value) < 1.0E-6,
            "The original native full-bag loop must debit exactly its bounded real ration and apply native food value"
         );
      NativeCookObservation.Tally tally = NativeCookObservation.tally(s.colony());
      s.test()
         .assertTrue(
            tally.invalid() == 0L && total(s) + tally.directlyFed() == s.initialMeals(), "Each direct transaction must conserve the complete finite meal input"
         );
   }

   private static void retry(NativeDiningRationGameTest.Scene s, Deque<AbstractEntityCitizen> queue, AbstractEntityCitizen actor) throws Exception {
      s.test()
         .assertTrue(
            (Boolean)method(EntityAIWorkCook.class, "shouldBeFed", AbstractEntityCitizen.class).invoke(s.ai(), actor),
            "The repeated recipient must still be eligible under the pinned native shouldBeFed rule"
         );
      List<AbstractEntityCitizen> remaining = List.copyOf(queue);
      List<Tag> source = inventory(s.level(), s.cook().getInventory());
      List<Tag> target = inventory(s.level(), actor.getInventoryCitizen());
      double saturation = actor.getCitizenData().getSaturation();
      NativeCookObservation.Tally tally = NativeCookObservation.tally(s.colony());
      int statistics = s.colony().getStatisticsManager().getStatTotal("food_served");
      queue.addFirst(actor);
      method(EntityAIWorkCook.class, "serveFoodToCitizen").invoke(s.ai());
      s.test()
         .assertTrue(
            List.copyOf(queue).equals(remaining)
               && inventory(s.level(), s.cook().getInventory()).equals(source)
               && inventory(s.level(), actor.getInventoryCitizen()).equals(target)
               && actor.getCitizenData().getSaturation() == saturation
               && NativeCookObservation.tally(s.colony()).equals(tally)
               && s.colony().getStatisticsManager().getStatTotal("food_served") == statistics,
            "A repeated better-fed native recipient must return without a debit, empty-item feed or serving statistic while a critical peer waits"
         );
   }

   private static void lateDiners(NativeDiningRationGameTest.Scene s, int mode) throws Exception {
      boolean self = mode == 5;
      boolean full = mode == 6;
      IItemHandlerModifiable source = (IItemHandlerModifiable)(self ? s.stock().getInventory() : s.cook().getInventory());
      int eaten = 0;

      for (int i = 0; i < s.diners().size(); i++) {
         NativeDiningRationGameTest.Person person = s.diners().get(i);
         if (i > 0) {
            s.test()
               .assertTrue(
                  !s.restaurant().isInBuilding(person.actor().blockPosition())
                     && person.actor().position().equals(person.position())
                     && person.data().getSaturation() == 0.0
                     && inventory(s.level(), person.data().getInventory()).equals(person.inventory()),
                  "The later actual diner must still be outside, hungry and holding exactly its original cargo before its scheduled arrival"
               );
            person.actor().setPos(arrival(s, i));
            person.actor().setOnGround(true);
         }

         s.test()
            .assertTrue(s.restaurant().isInBuilding(person.actor().blockPosition()), "The actual native recipient must be inside before any transfer or debit");
         int portion = 2;
         int before = count(source);
         if (self) {
            method(EntityAIEatTask.class, "searchRestaurant").invoke(person.eating());
            Field restaurantField = EntityAIEatTask.class.getDeclaredField("restaurantPos");
            restaurantField.setAccessible(true);
            s.test()
               .assertTrue(
                  s.restaurant().getID().equals(restaurantField.get(person.eating())),
                  "Each late self-collector must discover the same actual Restaurant through native selection"
               );
            method(EntityAIEatTask.class, "getFoodYourself").invoke(person.eating());
         } else {
            List<EntityCitizen> expected = full
               ? s.diners().subList(0, i + 1).stream().map(NativeDiningRationGameTest.Person::actor).toList()
               : List.of(person.actor());
            Deque<AbstractEntityCitizen> queue = nativeQueue(s, expected);
            if (!full) {
               method(EntityAIWorkCook.class, "serveFoodToCitizen").invoke(s.ai());
            } else {
               while (!queue.isEmpty()) {
                  AbstractEntityCitizen target = queue.peek();
                  if (target == person.actor()) {
                     directCall(s, target, 2);
                  } else {
                     queuedRepeat(s, queue, target);
                  }
               }

               if (i < 2) {
                  for (int prior = 0; prior <= i; prior++) {
                     retry(s, queue, s.diners().get(prior).actor());
                  }
               }
            }

            s.test().assertTrue(queue.isEmpty(), "Native service must settle only its actual present recipient");
         }

         if (!full) {
            s.test()
               .assertTrue(
                  count(source) == before - 2
                     && count(person.data().getInventory()) == 2
                     && person.data().getSaturation() == 0.0
                     && total(s) == s.initialMeals() - eaten,
                  "A paid scarce meal must preserve the same two-item recovery portion when the last outside diner arrives"
               );

            for (int call = 0; call < 10; call++) {
               method(EntityAIEatTask.class, "eat").invoke(person.eating());
            }
         }

         eaten += 2;
         double value = FoodUtils.getFoodValue(new ItemStack(Items.BAKED_POTATO), person.actor());
         s.test()
            .assertTrue(
               count(source) == 8 - eaten
                  && total(s) == 8 - eaten
                  && Math.abs(person.data().getSaturation() - 2.0 * value) < 1.0E-6
                  && inventory(s.level(), person.data().getInventory()).equals(person.inventory()),
               "Each late-diner stage must conserve all eight declared meals, apply only native saturation and retain original non-food cargo"
            );

         for (int later = i + 1; later < s.diners().size(); later++) {
            NativeDiningRationGameTest.Person waiting = s.diners().get(later);
            s.test()
               .assertTrue(
                  !s.restaurant().isInBuilding(waiting.actor().blockPosition())
                     && waiting.actor().position().equals(waiting.position())
                     && waiting.data().getSaturation() == 0.0
                     && inventory(s.level(), waiting.data().getInventory()).equals(waiting.inventory()),
                  "Counting an outside hungry peer must neither move it nor remotely feed or modify its cargo"
               );
         }
      }

      NativeCookObservation.Tally tally = NativeCookObservation.tally(s.colony());
      s.test()
         .assertTrue(
            total(s) == 2
               && count(source) == 2
               && tally.invalid() == 0L
               && tally.transferred() == (!self && !full ? 6 : 0)
               && tally.directlyFed() == (full ? 6 : 0),
            "Three native two-item recovery meals must leave two actual items from the finite eight; self-withdrawals retain their own route"
         );
   }

   private static void paidRecoveryRepeat(NativeDiningRationGameTest.Scene s) throws Exception {
      s.test()
         .assertTrue(
            !s.level().isNight() && s.colony().isActive() && s.initialMeals() == 33,
            "The finite33-meal scene must begin in declared daylight after actual native colony activation"
         );
      long tick = s.level().getGameTime();
      Deque<AbstractEntityCitizen> queue = nativeQueue(s);
      List<AbstractEntityCitizen> order = List.copyOf(queue);
      int eaten = 0;

      for (AbstractEntityCitizen actor : order) {
         NativeDiningRationGameTest.Person person = s.diners().stream().filter(valuex -> valuex.actor() == actor).findFirst().orElseThrow();
         int before = count(s.cook().getInventory());
         method(EntityAIWorkCook.class, "serveFoodToCitizen").invoke(s.ai());
         s.test()
            .assertTrue(
               count(s.cook().getInventory()) == before - 2
                  && count(person.data().getInventory()) == 2
                  && person.data().getSaturation() == 0.0
                  && total(s) == 33 - eaten,
               "The actual native initial queue must transfer2/2/2 from the same finite33 meals before the repeat boundary"
            );

         for (int call = 0; call < 10; call++) {
            method(EntityAIEatTask.class, "eat").invoke(person.eating());
         }

         eaten += 2;
         s.test()
            .assertTrue(
               count(person.data().getInventory()) == 0 && person.data().getSaturation() == 10.0 && person.data().justAte() && total(s) == 33 - eaten,
               "Each initial two-item ration must be consumed by the original native eating method and set its native justAte flag"
            );
         double fed = person.data().getSaturation();
         method(EntityCitizen.class, "decreaseIdleSaturation").invoke(person.actor());
         s.test()
            .assertTrue(
               person.data().getSaturation() < fed
                  && person.data().getSaturation() > 2.5
                  && !person.data().justAte()
                  && total(s) == 33 - eaten
                  && inventory(s.level(), person.data().getInventory()).equals(person.inventory()),
               "One actual native idle hunger debit must clear justAte and leave a foodless noncritical diner below10 without changing stock or cargo"
            );
      }

      s.test()
         .assertTrue(
            queue.isEmpty()
               && total(s) == 27
               && NativeCookObservation.tally(s.colony()).transferred() == 6L
               && s.diners()
                  .stream()
                  .allMatch(
                     personx -> personx.data().getSaturation() > 2.5
                        && personx.data().getSaturation() < 10.0
                        && !personx.data().justAte()
                        && count(personx.data().getInventory()) == 0
                  ),
            "The repeat premise is27 remaining real meals, three native foodless recovered diners, and no critical peer"
         );
      Deque<AbstractEntityCitizen> repeated = nativeQueue(s);

      for (AbstractEntityCitizen actor : List.copyOf(repeated)) {
         NativeDiningRationGameTest.Person person = s.diners().stream().filter(valuex -> valuex.actor() == actor).findFirst().orElseThrow();
         int before = count(s.cook().getInventory());
         double food = person.data().getSaturation();
         method(EntityAIWorkCook.class, "serveFoodToCitizen").invoke(s.ai());
         int paid = before - count(s.cook().getInventory());
         int received = count(person.data().getInventory());
         LogUtils.getLogger()
            .info(
               "[NATIVE DINING PAID REPEAT] tick={} diner={} saturation={} sourceBefore={} sourceAfter={} actualPaid={} actualReceived={} remainingQueue={}",
               new Object[]{s.level().getGameTime(), person.data().getId(), food, before, count(s.cook().getInventory()), paid, received, repeated.size()}
            );
         s.test()
            .assertTrue(
               paid == 1 && received == 1 && person.data().getSaturation() == food && total(s) == 33 - eaten,
               "A native requeued recovered diner must receive one paid recovery item from the retained shortage; actualPaid="
                  + paid
                  + ", actualReceived="
                  + received
                  + ", sourceBefore="
                  + before
                  + ", saturation="
                  + food
            );

         for (int call = 0; call < 5; call++) {
            method(EntityAIEatTask.class, "eat").invoke(person.eating());
         }

         eaten++;
         double value = FoodUtils.getFoodValue(new ItemStack(Items.BAKED_POTATO), person.actor());
         s.test()
            .assertTrue(
               Math.abs(person.data().getSaturation() - food - value) < 1.0E-6
                  && inventory(s.level(), person.data().getInventory()).equals(person.inventory())
                  && total(s) == 33 - eaten,
               "Each repeated native meal must consume exactly its one transferred item and preserve all non-food cargo"
            );
      }

      NativeCookObservation.Tally tally = NativeCookObservation.tally(s.colony());
      s.test()
         .assertTrue(
            repeated.isEmpty()
               && eaten == 9
               && total(s) == 24
               && count(s.cook().getInventory()) == 24
               && tally.transferred() == 9L
               && tally.directlyFed() == 0L
               && tally.invalid() == 0L
               && s.level().getGameTime() == tick,
            "The synchronous native33-meal transaction must conserve six initial meals, three repeated meals and24 unspent items"
         );
   }

   private static Vec3 arrival(NativeDiningRationGameTest.Scene s, int index) {
      return Vec3.atBottomCenterOf(s.restaurant().getID().south(2).offset(index - 1, 0, 0));
   }

   private static void queuedRepeat(NativeDiningRationGameTest.Scene s, Deque<AbstractEntityCitizen> queue, AbstractEntityCitizen actor) throws Exception {
      ArrayList<AbstractEntityCitizen> remaining = new ArrayList<>(queue);
      remaining.removeFirst();
      List<Tag> source = inventory(s.level(), s.cook().getInventory());
      List<Tag> target = inventory(s.level(), actor.getInventoryCitizen());
      double food = actor.getCitizenData().getSaturation();
      NativeCookObservation.Tally tally = NativeCookObservation.tally(s.colony());
      int statistics = s.colony().getStatisticsManager().getStatTotal("food_served");
      s.test()
         .assertTrue(
            queue.peek() == actor && food == 10.0 && (Boolean)method(EntityAIWorkCook.class, "shouldBeFed", AbstractEntityCitizen.class).invoke(s.ai(), actor),
            "Native rescanning must retain its real earlier full-bag recipient at average saturation"
         );
      method(EntityAIWorkCook.class, "serveFoodToCitizen").invoke(s.ai());
      s.test()
         .assertTrue(
            List.copyOf(queue).equals(remaining)
               && inventory(s.level(), s.cook().getInventory()).equals(source)
               && inventory(s.level(), actor.getInventoryCitizen()).equals(target)
               && actor.getCitizenData().getSaturation() == food
               && NativeCookObservation.tally(s.colony()).equals(tally)
               && s.colony().getStatisticsManager().getStatTotal("food_served") == statistics,
            "An actually requeued average-fed target must settle without consuming the late critical diner's retained food"
         );
   }

   private static Deque<AbstractEntityCitizen> nativeQueue(NativeDiningRationGameTest.Scene s) throws Exception {
      return nativeQueue(s, s.diners().stream().map(NativeDiningRationGameTest.Person::actor).toList());
   }

   private static Deque<AbstractEntityCitizen> nativeQueue(NativeDiningRationGameTest.Scene s, List<? extends AbstractEntityCitizen> expected) throws Exception {
      method(EntityAIWorkCook.class, "checkForImportantJobs").invoke(s.ai());
      Field field = EntityAIWorkCook.class.getDeclaredField("citizenToServe");
      field.setAccessible(true);
      Deque<AbstractEntityCitizen> queue = (Deque<AbstractEntityCitizen>)field.get(s.ai());
      s.test()
         .assertTrue(
            queue.size() == expected.size() && queue.stream().allMatch(expected::contains),
            "Native food selection must enqueue exactly the actual present hungry recipients"
         );
      return queue;
   }

   private static void consumeReceived(NativeDiningRationGameTest.Scene s) throws Exception {
      int eaten = 0;

      for (NativeDiningRationGameTest.Person person : s.diners()) {
         double before = person.data().getSaturation();

         for (int call = 0; call < 5; call++) {
            method(EntityAIEatTask.class, "eat").invoke(person.eating());
         }

         eaten++;
         s.test()
            .assertTrue(
               count(person.data().getInventory()) == 0 && person.data().getSaturation() > before && total(s) == s.initialMeals() - eaten,
               "A received ration must be consumed by the actual native eating method with exact item debit and improved hunger"
            );
      }
   }

   private static void identities(NativeDiningRationGameTest.Scene s, boolean stagedArrival) {
      s.test()
         .assertTrue(
            s.cook().getJob() == s.job()
               && s.cook().getJob() instanceof JobCook
               && s.cook().getJob().getWorkerAI() == s.ai()
               && s.cook().getWorkBuilding() == s.restaurant()
               && ((CompoundTag)s.colony().getRequestManager().serializeNBT(s.level().registryAccess())).equals(s.requests()),
            "Native meal portions cannot change the Cook's job, AI, destination or request custody"
         );

      for (int i = 0; i < s.diners().size(); i++) {
         NativeDiningRationGameTest.Person person = s.diners().get(i);
         s.test()
            .assertTrue(
               person.data().getEntity().orElseThrow() == person.actor()
                  && person.actor().isAlive()
                  && person.actor().position().equals(stagedArrival ? arrival(s, i) : person.position())
                  && person.data().getHomeBuilding() == person.home()
                  && ((LivingBuildingModule)person.home().getModule(LivingBuildingModule.class)).hasAssignedCitizen(person.data())
                  && person.data().getJob() == null
                  && person.data().getWorkBuilding() == null,
               "The original real diners must retain their declared position, identity, native home membership and employment authority"
            );
      }
   }

   private static int total(NativeDiningRationGameTest.Scene s) {
      return count(s.cook().getInventory())
         + count(s.stock().getInventory())
         + s.diners().stream().mapToInt(person -> count(person.data().getInventory())).sum();
   }

   private static int count(IItemHandler inventory) {
      int total = 0;

      for (int slot = 0; slot < inventory.getSlots(); slot++) {
         if (inventory.getStackInSlot(slot).is(Items.BAKED_POTATO)) {
            total += inventory.getStackInSlot(slot).getCount();
         }
      }

      return total;
   }

   private static void clear(IItemHandlerModifiable inventory) {
      for (int slot = 0; slot < inventory.getSlots(); slot++) {
         inventory.setStackInSlot(slot, ItemStack.EMPTY);
      }
   }

   private static List<Tag> inventory(ServerLevel level, IItemHandler inventory) {
      List<Tag> result = new ArrayList<>();

      for (int slot = 0; slot < inventory.getSlots(); slot++) {
         result.add(inventory.getStackInSlot(slot).saveOptional(level.registryAccess()));
      }

      return List.copyOf(result);
   }

   private static Method method(Class<?> type, String name, Class<?>... parameters) throws Exception {
      Method method = type.getDeclaredMethod(name, parameters);
      method.setAccessible(true);
      return method;
   }

   private static void setting(GameTestHelper test, IColony colony, String key, String value) {
      test.assertTrue(ColonySettings.set(colony, ColonySettings.key(key), value, "Native dining portion fixture", false) == null, "Cannot configure " + key);
   }

   private record Person(ICitizenData data, EntityCitizen actor, IBuilding home, EntityAIEatTask eating, Vec3 position, List<Tag> inventory) {
   }

   private record Scene(
      GameTestHelper test,
      ServerLevel level,
      Colony colony,
      BuildingCook restaurant,
      ICitizenData cook,
      EntityAIWorkCook ai,
      TileEntityRack stock,
      List<NativeDiningRationGameTest.Person> diners,
      CompoundTag requests,
      Object job,
      int initialMeals
   ) {
   }
}
