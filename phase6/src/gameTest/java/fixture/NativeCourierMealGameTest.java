package fixture;

import com.backwards.colonyautopilot.ColonySettings;
import com.backwards.colonyautopilot.CourierMealCustody.NativeJob;
import com.backwards.colonyautopilot.CourierMealCustody.NativeState;
import com.backwards.colonyautopilot.CourierTeamStaffing.SavedRoster;
import com.ldtteam.structurize.storage.StructurePacks;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.managers.interfaces.IStatisticsManager;
import com.minecolonies.api.colony.requestsystem.manager.IRequestManager;
import com.minecolonies.api.colony.requestsystem.request.IRequest;
import com.minecolonies.api.colony.requestsystem.requestable.StackList;
import com.minecolonies.api.colony.requestsystem.requestable.deliveryman.Delivery;
import com.minecolonies.api.colony.requestsystem.token.IToken;
import com.minecolonies.api.entity.ai.statemachine.states.AIWorkerState;
import com.minecolonies.api.entity.citizen.AbstractEntityCitizen;
import com.minecolonies.api.tileentities.AbstractTileEntityColonyBuilding;
import com.minecolonies.api.util.FoodUtils;
import com.minecolonies.core.colony.buildings.modules.BuildingModules;
import com.minecolonies.core.colony.buildings.modules.BuildingStatisticsModule;
import com.minecolonies.core.colony.buildings.modules.CourierAssignmentModule;
import com.minecolonies.core.colony.buildings.modules.DeliverymanAssignmentModule;
import com.minecolonies.core.colony.buildings.modules.RestaurantMenuModule;
import com.minecolonies.core.colony.buildings.modules.WarehouseRequestQueueModule;
import com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingCook;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingDeliveryman;
import com.minecolonies.core.colony.jobs.JobCook;
import com.minecolonies.core.colony.jobs.JobDeliveryman;
import com.minecolonies.core.entity.ai.minimal.EntityAIEatTask;
import com.minecolonies.core.entity.ai.workers.service.EntityAIWorkCook;
import com.minecolonies.core.entity.ai.workers.service.EntityAIWorkDeliveryman;
import com.minecolonies.core.entity.citizen.EntityCitizen;
import com.minecolonies.core.tileentities.TileEntityRack;
import com.mojang.authlib.GameProfile;
import com.mojang.logging.LogUtils;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.ItemHandlerHelper;

@GameTestHolder("colonyautopilot_courier_meal")
@PrefixGameTestTemplate(false)
public final class NativeCourierMealGameTest {
   @GameTest(template = "colony", batch = "cook_actual_ration", timeoutTicks = 400)
   public static void cookObserverCountsTheActualSmallRationInsteadOfTheLargerNativeStatistic(GameTestHelper test) {
      run(
         test,
         false,
         scene -> {
            NativeCookObservation.reset(scene.colony());
            stock(test, scene.cook().getInventory(), new ItemStack(Items.BAKED_POTATO, 3));
            scene.courier().setSaturation(0.0);
            serve(scene, scene.courier(), Items.BAKED_POTATO, 3);
            NativeCookObservation.Tally observed = NativeCookObservation.tally(scene.colony());
            IStatisticsManager statistics = ((BuildingStatisticsModule)scene.restaurant().getModule(BuildingStatisticsModule.class))
               .getBuildingStatisticsManager();
            long nativeCount = statistics.getStatTotal("food_served_detail;" + new ItemStack(Items.BAKED_POTATO).getDescriptionId());
            test.assertTrue(
               observed.transferred() == 3L && observed.directlyFed() == 0L && observed.invalid() == 0L && nativeCount > observed.served(),
               "The native requested-quantity statistic must overstate this finite ration while the passive witness counts exactly three: "
                  + nativeCount
                  + " / "
                  + observed
            );
            EntityAIWorkCook ai = (EntityAIWorkCook)((JobCook)scene.cook().getJob()).getWorkerAI();
            method(ai.getClass(), "serveFoodToCitizen").invoke(ai);
            test.assertTrue(observed.equals(NativeCookObservation.tally(scene.colony())), "An empty native serving call must not credit the same ration again");
            stock(test, scene.source().getInventory(), new ItemStack(Items.BAKED_POTATO, 4));
            test.assertTrue(
               observed.equals(NativeCookObservation.tally(scene.colony())),
               "An ordinary stock change outside the native Cook callsite must not count as serving"
            );
            LogUtils.getLogger().info("[COOK ACTUAL RATION] PASS actual3 versus nativeStatistic{}; empty call and unrelated stock add no credit", nativeCount);
         }
      );
   }

   @GameTest(template = "colony", batch = "cook_actual_direct_feeding", timeoutTicks = 400)
   public static void cookObserverCountsRealDirectFeedingWithoutCreditingOtherFood(GameTestHelper test) {
      run(
         test,
         false,
         scene -> {
            NativeCookObservation.reset(scene.colony());
            stock(test, scene.cook().getInventory(), new ItemStack(Items.BREAD, 2));
            scene.courier().setSaturation(0.0);
            serve(scene, scene.courier(), Items.BREAD, 2);
            test.assertTrue(
               NativeCookObservation.tally(scene.colony()).served() == 0L, "Real Bread serving must not count toward renewed baked-potato production"
            );

            for (int slot = 0; slot < scene.courier().getInventory().getSlots(); slot++) {
               scene.courier().getInventory().setStackInSlot(slot, new ItemStack(Items.COBBLESTONE, 64));
            }

            test.assertTrue(!scene.courier().getInventory().hasSpace(), "Native direct feeding requires an actually full inventory");
            List<CompoundTag> bag = inventory(scene, scene.courier().getInventory());
            stock(test, scene.cook().getInventory(), new ItemStack(Items.BAKED_POTATO, 2));
            scene.courier().setSaturation(0.0);
            scene.courier().setJustAte(false);
            EntityAIWorkCook ai = (EntityAIWorkCook)((JobCook)scene.cook().getJob()).getWorkerAI();
            test.assertTrue(
               method(ai.getClass(), "checkForImportantJobs").invoke(ai) == AIWorkerState.COOK_SERVE_FOOD_TO_CITIZEN,
               "The actual native Cook must select the full-inventory hungry diner"
            );

            for (int i = 0; i < 8 && count(scene.cook().getInventory(), Items.BAKED_POTATO) > 0; i++) {
               method(ai.getClass(), "serveFoodToCitizen").invoke(ai);
            }

            NativeCookObservation.Tally observed = NativeCookObservation.tally(scene.colony());
            test.assertTrue(
               observed.transferred() == 0L
                  && observed.directlyFed() == 2L
                  && observed.invalid() == 0L
                  && scene.courier().getSaturation() > 0.0
                  && count(scene.cook().getInventory(), Items.BAKED_POTATO) == 0
                  && bag.equals(inventory(scene, scene.courier().getInventory())),
               "Only the two real native-consumed potatoes may receive direct-feeding credit, with the diner bag unchanged: " + observed
            );
            LogUtils.getLogger().info("[COOK ACTUAL RATION] PASS Bread excluded; native direct feeding2; full diner inventory unchanged");
         }
      );
   }

   @GameTest(template = "colony", batch = "courier_meal_personal", timeoutTicks = 400)
   public static void cookServedRationCanBeEatenWhileTheUnpickedBreadDeliveryRemainsIntact(GameTestHelper test) {
      run(
         test,
         false,
         scene -> {
            stock(test, scene.source().getInventory(), new ItemStack(Items.BREAD, 8));
            NativeCourierMealGameTest.Order order = request(scene, new ItemStack(Items.BREAD), 8);
            test.assertTrue(scene.job().getCurrentTask() == order.delivery(), "The native Courier must claim the actual Bread delivery");
            test.assertTrue(nativeState(scene.job()).ongoing().isEmpty(), "The claimed delivery must still be unpaid at the Warehouse");
            stock(test, scene.cook().getInventory(), new ItemStack(Items.BREAD, 3));
            NativeCourierMealGameTest.Custody before = custody(scene, scene.courier());
            List<CompoundTag> source = inventory(scene, scene.source().getInventory());
            scene.courier().setSaturation(0.0);
            serve(scene, scene.courier(), Items.BREAD, 3);
            test.assertTrue(
               count(scene.cook().getInventory(), Items.BREAD) == 0 && count(scene.courier().getInventory(), Items.BREAD) == 3,
               "The original Cook must physically transfer exactly its three supplied loaves"
            );
            eatOnce(scene, scene.courier());
            test.assertTrue(
               scene.courier().getSaturation() > 0.0 && count(scene.courier().getInventory(), Items.BREAD) == 2,
               "The native eating action must consume one Cook-served loaf and raise real saturation"
            );
            test.assertTrue(
               source.equals(inventory(scene, scene.source().getInventory())) && count(scene.source().getInventory(), Items.BREAD) == 8,
               "Eating a personal ration must not spend or pick up the Warehouse's promised Bread"
            );
            unchanged(scene, scene.courier(), before);
            test.assertTrue(
               scene.colony().getRequestManager().getRequestForToken(order.delivery().getId()) == order.delivery(),
               "The original delivery object and token must survive native meal consumption"
            );
            LogUtils.getLogger().info("[COURIER MEAL] PASS native Cook3 -> Courier3 -> native consumption1; Warehouse8 and unpicked delivery unchanged");
         }
      );
   }

   @GameTest(template = "colony", batch = "courier_meal_read_only", timeoutTicks = 400)
   public static void foodChecksNeverClaimWarehouseWorkAndRetainNativeHomeAndItemEligibility(GameTestHelper test) {
      run(
         test,
         false,
         scene -> {
            stock(test, scene.source().getInventory(), new ItemStack(Items.BREAD, 8));
            request(scene, new ItemStack(Items.BREAD), 8);
            test.assertTrue(
               scene.job().getTaskQueue().isEmpty() && !warehouseQueue(scene).isEmpty(),
               "A real native delivery must be waiting in the Warehouse, without a Courier claim"
            );
            stock(test, scene.courier().getInventory(), new ItemStack(Items.BREAD));
            IBuilding home = hut(scene.test(), scene.colony(), ModBlocks.blockHutHome, scene.hut().getID().north(5), "fundamentals/residence", 5);
            NativeCourierMealGameTest.Custody before = custody(scene, scene.courier());
            List<CompoundTag> bag = inventory(scene, scene.courier().getInventory());

            for (int i = 0; i < 8; i++) {
               test.assertTrue(
                  FoodUtils.canEat(new ItemStack(Items.BREAD), null, scene.hut())
                     && FoodUtils.getBestFoodForCitizen(scene.courier().getInventory(), scene.courier(), null) >= 0,
                  "An unclaimed delivery cannot make a real personal loaf inedible"
               );
               test.assertTrue(
                  !FoodUtils.canEat(new ItemStack(Items.BREAD), home, scene.hut())
                     && !FoodUtils.canEat(new ItemStack(Items.POISONOUS_POTATO), null, scene.hut())
                     && !FoodUtils.canEat(new ItemStack(Items.COBBLESTONE), null, scene.hut()),
                  "Native home-quality, poisonous-food and non-food restrictions must remain in force"
               );
            }

            unchanged(scene, scene.courier(), before);
            test.assertTrue(bag.equals(inventory(scene, scene.courier().getInventory())), "Food eligibility must be observational");
            LogUtils.getLogger().info("[COURIER MEAL] PASS read-only food queries: Warehouse queue unclaimed, native quality/poison/item gates retained");
         }
      );
   }

   @GameTest(template = "colony", batch = "courier_meal_paid_batch", timeoutTicks = 400)
   public static void actualNativePickupProtectsEveryPaidBatchParcelAndItsComponents(GameTestHelper test) {
      run(
         test,
         false,
         scene -> {
            ItemStack named = new ItemStack(Items.BREAD, 4);
            named.set(DataComponents.CUSTOM_NAME, Component.literal("Paid customer parcel"));
            stock(test, scene.source().getInventory(), named.copy());
            stock(test, scene.source().getInventory(), new ItemStack(Items.BAKED_POTATO, 3));
            NativeCourierMealGameTest.Order bread = request(scene, named, 4);
            NativeCourierMealGameTest.Order potatoes = request(scene, new ItemStack(Items.BAKED_POTATO), 3);
            scene.job().getCurrentTask();
            test.assertTrue(scene.job().getTaskQueue().size() == 2, "The real native batching rule must claim both food deliveries");
            pickup(scene, scene.courier(), 2);
            test.assertTrue(
               count(scene.source().getInventory(), Items.BREAD) == 0
                  && count(scene.source().getInventory(), Items.BAKED_POTATO) == 0
                  && count(scene.courier().getInventory(), Items.BREAD) == 4
                  && count(scene.courier().getInventory(), Items.BAKED_POTATO) == 3,
               "Native pickup must debit both real Warehouse parcels into the Courier inventory"
            );
            test.assertTrue(
               nativeState(scene.job()).ongoing().containsAll(List.of(bread.delivery().getId(), potatoes.delivery().getId()))
                  && matches(scene.courier().getInventory(), named, 4),
               "Both paid native tokens and the exact named Bread components must be retained"
            );
            verifyRepeatedStall(scene);
            NativeCourierMealGameTest.Custody before = custody(scene, scene.courier());
            List<CompoundTag> bag = inventory(scene, scene.courier().getInventory());
            scene.courier().setSaturation(0.0);
            test.assertTrue(
               !scene.hut().canEat(new ItemStack(Items.BREAD)) && !scene.hut().canEat(named) && !scene.hut().canEat(new ItemStack(Items.BAKED_POTATO)),
               "Paid item-type protection must cover named variants and the batch member behind the current task"
            );
            eatAttempts(scene, scene.courier());
            test.assertTrue(
               scene.courier().getSaturation() == 0.0 && bag.equals(inventory(scene, scene.courier().getInventory())),
               "Native eating must not consume either actual paid parcel"
            );
            unchanged(scene, scene.courier(), before);
            LogUtils.getLogger().info("[COURIER MEAL] PASS two actual paid native parcels protected, including non-head batch and exact named components");
         }
      );
   }

   @GameTest(template = "colony", batch = "courier_meal_legacy", timeoutTicks = 400)
   public static void legacyAndUnresolvedCustodyRemainConservativeWithoutChangingRequests(GameTestHelper test) {
      run(
         test,
         false,
         scene -> {
            stock(test, scene.source().getInventory(), new ItemStack(Items.BREAD, 8));
            NativeCourierMealGameTest.Order order = request(scene, new ItemStack(Items.BREAD), 8);
            scene.job().getCurrentTask();
            stock(test, scene.courier().getInventory(), new ItemStack(Items.BREAD));
            CompoundTag saved = scene.job().serializeNBT(scene.level().registryAccess());
            saved.putInt("ongoingDeliveries", 1);
            scene.job().deserializeNBT(scene.level().registryAccess(), saved);
            test.assertTrue(
               nativeState(scene.job()).legacyCount() == 1 && nativeState(scene.job()).ongoing().isEmpty(),
               "The native old-save reader must establish a real legacy custody count without modern per-token receipts"
            );
            NativeCourierMealGameTest.Custody legacy = custody(scene, scene.courier());
            test.assertTrue(!scene.hut().canEat(new ItemStack(Items.BREAD)), "Legacy matching cargo must remain protected");
            unchanged(scene, scene.courier(), legacy);
            saved.putInt("ongoingDeliveries", 0);
            scene.job().deserializeNBT(scene.level().registryAccess(), saved);
            scene.job().addConcurrentDelivery(order.parent());
            NativeCourierMealGameTest.Custody unknown = custody(scene, scene.courier());
            List<CompoundTag> bag = inventory(scene, scene.courier().getInventory());
            scene.courier().setSaturation(0.0);
            test.assertTrue(
               !scene.hut().canEat(new ItemStack(Items.BREAD)) && !scene.hut().canEat(new ItemStack(Items.BAKED_POTATO)),
               "An unidentifiable native custody receipt cannot release possibly promised food"
            );
            eatAttempts(scene, scene.courier());
            test.assertTrue(
               scene.courier().getSaturation() == 0.0 && bag.equals(inventory(scene, scene.courier().getInventory())),
               "Unknown native custody must retain real cargo and saturation"
            );
            unchanged(scene, scene.courier(), unknown);
            LogUtils.getLogger().info("[COURIER MEAL] PASS native legacy load and malformed custody hold; requests, stock and jobs unchanged");
         }
      );
   }

   @GameTest(template = "colony", batch = "courier_meal_team", timeoutTicks = 400)
   public static void teammatePaidCargoStaysProtectedWhileAnotherUnpickedRouteAllowsItsSeparateMeal(GameTestHelper test) {
      run(
         test,
         true,
         scene -> {
            ICitizenData second = citizen(scene.test(), scene.colony(), scene.hut(), scene.restaurant().getID().south(3));
            test.assertTrue(
               ((CourierAssignmentModule)scene.warehouse().getModule(CourierAssignmentModule.class)).assignCitizen(second),
               "The second native Courier must be linked to the same Warehouse"
            );
            second.getJob().createAI();
            JobDeliveryman secondJob = (JobDeliveryman)second.getJob();
            test.assertTrue(
               ((SavedRoster)scene.hut().getModule(BuildingModules.COURIER_WORK)).colonyautopilot$managedCourierRoster(),
               "The control must exercise a genuine native same-hut Courier roster"
            );
            stock(test, scene.source().getInventory(), new ItemStack(Items.BREAD, 4));
            NativeCourierMealGameTest.Order bread = request(scene, new ItemStack(Items.BREAD), 4);
            scene.job().getCurrentTask();
            pickup(scene, scene.courier(), 1);
            stock(test, scene.source().getInventory(), new ItemStack(Items.BAKED_POTATO, 8));
            NativeCourierMealGameTest.Order potatoes = request(scene, new ItemStack(Items.BAKED_POTATO), 8);
            test.assertTrue(
               secondJob.getCurrentTask() == potatoes.delivery() && nativeState(secondJob).ongoing().isEmpty(),
               "The second Courier must hold only the independent unpicked potato task"
            );
            test.assertTrue(
               scene.job().getTaskQueue().equals(List.of(bread.delivery().getId()))
                  && nativeState(scene.job()).ongoing().equals(List.of(bread.delivery().getId()))
                  && !scene.hut().canEat(new ItemStack(Items.BREAD))
                  && scene.hut().canEat(new ItemStack(Items.BAKED_POTATO)),
               "The team must protect the first Courier's paid Bread without reserving the second Courier's unpicked meal type"
            );
            stock(test, scene.cook().getInventory(), new ItemStack(Items.BAKED_POTATO, 3));
            NativeCourierMealGameTest.Custody firstBefore = custody(scene, scene.courier());
            NativeCourierMealGameTest.Custody secondBefore = custody(scene, second);
            List<CompoundTag> parcel = inventory(scene, scene.courier().getInventory());
            List<CompoundTag> source = inventory(scene, scene.source().getInventory());
            second.setSaturation(0.0);
            serve(scene, second, Items.BAKED_POTATO, 3);
            eatOnce(scene, second);
            test.assertTrue(
               second.getSaturation() > 0.0
                  && count(second.getInventory(), Items.BAKED_POTATO) == 2
                  && parcel.equals(inventory(scene, scene.courier().getInventory()))
                  && source.equals(inventory(scene, scene.source().getInventory())),
               "Only the second Courier's separately Cook-served meal may be consumed; teammate cargo and Warehouse stock must remain exact"
            );
            unchanged(scene, scene.courier(), firstBefore);
            unchanged(scene, second, secondBefore);
            LogUtils.getLogger()
               .info("[COURIER MEAL] PASS independent team queues: paid Bread retained, unpicked potato task unchanged, real Cook meal consumed");
         }
      );
   }

   private static void run(GameTestHelper test, boolean team, NativeCourierMealGameTest.Check check) {
      if (StructurePacks.getStructurePack("Caledonia") == null) {
         test.runAfterDelay(10L, () -> run(test, team, check));
      } else {
         ServerLevel level = test.getLevel();
         BlockPos center = test.absolutePos(new BlockPos(6, 2, 6));
         FakePlayer owner = FakePlayerFactory.get(level, new GameProfile(UUID.randomUUID(), "CourierMealTest"));
         owner.setPos(center.getX() + 0.5, center.getY(), center.getZ() + 0.5);
         IColonyManager manager = IColonyManager.getInstance();
         IColony colony = manager.createColony(level, center, owner, "Disposable native Courier meals", "Caledonia");
         test.assertTrue(colony != null, "Could not create the native Courier meal colony");

         try {
            for (String key : List.of(
               "growth.enabled", "autoupgrade.enabled", "providence.enabled", "production.enabled", "workforce.enabled", "research.autoResearch"
            )) {
               setting(test, colony, key, "false");
            }

            setting(test, colony, "cooperation.enabled", "true");
            setting(test, colony, "cooperation.sameHutCourierTeams", "true");

            for (BlockPos floor : BlockPos.betweenClosed(center.offset(-12, -1, -8), center.offset(12, -1, 8))) {
               level.setBlockAndUpdate(floor, Blocks.STONE.defaultBlockState());
               level.setBlockAndUpdate(floor.above(), Blocks.AIR.defaultBlockState());
               level.setBlockAndUpdate(floor.above(2), Blocks.AIR.defaultBlockState());
            }

            hut(test, colony, ModBlocks.blockHutTownHall, center.north(6), "fundamentals/townhall", 1);
            BuildingCook restaurant = (BuildingCook)hut(test, colony, ModBlocks.blockHutCook, center, "fundamentals/cook", 1);
            bounds(level, restaurant, center.offset(-4, -1, -3), center.offset(4, 3, 4));
            IBuilding warehouse = hut(test, colony, ModBlocks.blockHutWareHouse, center.west(8), "craftsmanship/storage/warehouse", 1);
            bounds(level, warehouse, warehouse.getID().offset(-3, -1, -3), warehouse.getID().offset(3, 3, 3));
            BuildingDeliveryman courierHut = (BuildingDeliveryman)hut(
               test, colony, ModBlocks.blockHutDeliveryman, center.east(8), "craftsmanship/storage/deliveryman", team ? 3 : 1
            );
            BlockPos sourcePos = warehouse.getID().north(2);
            level.setBlockAndUpdate(sourcePos, ModBlocks.blockRack.defaultBlockState());
            warehouse.registerBlockPosition(level.getBlockState(sourcePos), sourcePos, level);
            TileEntityRack source = (TileEntityRack)level.getBlockEntity(sourcePos);
            ICitizenData courier = citizen(test, colony, courierHut, center.south(2));
            test.assertTrue(
               ((CourierAssignmentModule)warehouse.getModule(CourierAssignmentModule.class)).assignCitizen(courier),
               "Native Warehouse must own the Courier assignment"
            );
            courier.getCitizenSkillHandler()
               .incrementLevel(((DeliverymanAssignmentModule)courierHut.getModule(BuildingModules.COURIER_WORK)).getSecondarySkill(), 10);
            ICitizenData cook = citizen(test, colony, restaurant, center.south());
            ((RestaurantMenuModule)restaurant.getModule(BuildingModules.RESTAURANT_MENU)).addMenuItem(new ItemStack(Items.BREAD));
            ((RestaurantMenuModule)restaurant.getModule(BuildingModules.RESTAURANT_MENU)).addMenuItem(new ItemStack(Items.BAKED_POTATO));
            courier.getJob().createAI();
            cook.getJob().createAI();
            NativeCourierMealGameTest.Scene scene = new NativeCourierMealGameTest.Scene(
               test, level, colony, restaurant, warehouse, source, courierHut, courier, cook
            );
            check.run(scene);
            test.succeed();
         } catch (Exception failure) {
            throw new IllegalStateException("Native Courier meal control failed", failure);
         } finally {
            manager.deleteColonyByWorld(colony.getID(), false, level);
         }
      }
   }

   private static NativeCourierMealGameTest.Order request(NativeCourierMealGameTest.Scene scene, ItemStack sample, int amount) {
      IToken<?> parent = scene.restaurant().createRequest(new StackList(List.of(sample.copyWithCount(1)), "Native Courier meal custody", amount), false);
      IRequestManager requests = scene.colony().getRequestManager();
      IRequest<?> root = requests.getRequestForToken(parent);
      List<IRequest<?>> deliveries = root.getChildren()
         .stream()
         .<IRequest<?>>map(requests::getRequestForToken)
         .filter(r -> r != null && r.getRequest() instanceof Delivery)
         .toList();
      scene.test().assertTrue(deliveries.size() == 1, "Real funded supply demand must create one native Delivery child: " + root.getChildren());
      IRequest<?> delivery = deliveries.getFirst();
      ItemStack cargo = ((Delivery)delivery.getRequest()).getStack();
      scene.test()
         .assertTrue(
            cargo.getCount() == amount && ItemStack.isSameItemSameComponents(cargo, sample),
            "Native delivery must retain the exact requested amount and components"
         );
      return new NativeCourierMealGameTest.Order(parent, delivery);
   }

   private static void pickup(NativeCourierMealGameTest.Scene scene, ICitizenData carrier, int parcels) throws Exception {
      JobDeliveryman job = (JobDeliveryman)carrier.getJob();
      IRequest<?> first = scene.colony().getRequestManager().getRequestForToken((IToken)job.getTaskQueue().getFirst());
      BlockPos source = ((Delivery)first.getRequest()).getStart().getInDimensionLocation();
      AbstractEntityCitizen actor = (AbstractEntityCitizen)carrier.getEntity().orElseThrow();
      actor.setPos(source.getX() + 0.5, source.getY(), source.getZ() + 1.5);
      Method prepare = method(((EntityAIWorkDeliveryman)job.getWorkerAI()).getClass(), "prepareDelivery");

      for (int i = 0; i < 12 && nativeState(job).ongoing().size() < parcels; i++) {
         prepare.invoke(job.getWorkerAI());
      }

      scene.test()
         .assertTrue(nativeState(job).ongoing().size() == parcels, "Actual native pickup must establish every paid custody receipt: " + nativeState(job));
   }

   private static void serve(NativeCourierMealGameTest.Scene scene, ICitizenData diner, Item item, int amount) throws Exception {
      AbstractEntityCitizen actor = (AbstractEntityCitizen)diner.getEntity().orElseThrow();
      BlockPos at = scene.restaurant().getID().south(2);
      actor.setPos(at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
      ((AbstractEntityCitizen)scene.cook().getEntity().orElseThrow()).setPos(actor.getX() + 0.6, actor.getY(), actor.getZ());
      diner.setWorking(false);
      diner.setJustAte(false);
      scene.test().assertTrue(count(diner.getInventory(), item) == 0, "Personal rations must begin absent");
      EntityAIWorkCook ai = (EntityAIWorkCook)((JobCook)scene.cook().getJob()).getWorkerAI();
      scene.test()
         .assertTrue(
            method(ai.getClass(), "checkForImportantJobs").invoke(ai) == AIWorkerState.COOK_SERVE_FOOD_TO_CITIZEN,
            "The actual native Cook must select the hungry Courier as a diner"
         );
      Method action = method(ai.getClass(), "serveFoodToCitizen");

      for (int i = 0; i < 8 && count(diner.getInventory(), item) == 0; i++) {
         action.invoke(ai);
      }

      scene.test().assertTrue(count(diner.getInventory(), item) == amount, "Native Cook serving must transfer exactly its real finite ration to the Courier");
   }

   private static void eatOnce(NativeCourierMealGameTest.Scene scene, ICitizenData diner) throws Exception {
      eatAttempts(scene, diner);
   }

   private static void eatAttempts(NativeCourierMealGameTest.Scene scene, ICitizenData diner) throws Exception {
      EntityAIEatTask task = new EntityAIEatTask((EntityCitizen)diner.getEntity().orElseThrow());
      Method action = method(task.getClass(), "eat");

      for (int i = 0; i < 5; i++) {
         action.invoke(task);
      }
   }

   private static NativeState nativeState(JobDeliveryman job) {
      return ((NativeJob)job).colonyautopilot$mealCustody();
   }

   private static NativeCourierMealGameTest.Custody custody(NativeCourierMealGameTest.Scene scene, ICitizenData courier) {
      JobDeliveryman job = (JobDeliveryman)courier.getJob();
      return new NativeCourierMealGameTest.Custody(
         ((CompoundTag)scene.colony().getRequestManager().serializeNBT(scene.level().registryAccess())).copy(),
         warehouseQueue(scene),
         job.getTaskQueue(),
         nativeState(job),
         job,
         List.copyOf(((DeliverymanAssignmentModule)scene.hut().getModule(BuildingModules.COURIER_WORK)).getAssignedCitizen())
      );
   }

   // Age only a private monitor instance. Never advance world time, move
   // the carrier or edit the native queue to manufacture a stall.
   private static void verifyRepeatedStall(Scene scene) throws Exception {
      var type = Class.forName("com.backwards.colonyautopilot.JobWatch");
      var constructor = type.getDeclaredConstructor();
      constructor.setAccessible(true);
      var instance = constructor.newInstance();
      var watch = type.getDeclaredMethod("watch", IColony.class, IBuilding.class, Block.class,
            boolean.class, long.class, int.class);
      watch.setAccessible(true);
      var worker = scene.courier();
      var actor = worker.getEntity().orElseThrow();
      var position = actor.position();
      var bag = inventory(scene, worker.getInventory());
      var original = custody(scene, worker);
      var block = scene.hut().getBuildingType().getBuildingBlock();
      watch.invoke(instance, scene.colony(), scene.hut(), block, true, 8L, 0);
      var pulses = type.getDeclaredField("pulses");
      pulses.setAccessible(true);
      var huts = (java.util.Map<?,?>)((java.util.Map<?,?>)pulses.get(instance)).values().iterator().next();
      var pulse = huts.get(scene.hut().getID());
      var last = pulse.getClass().getDeclaredField("lastMoveDay");
      last.setAccessible(true);
      for (int round = 0; round < 3; round++) {
         last.setInt(pulse, scene.colony().getDay() - 3);
         var result = watch.invoke(instance, scene.colony(), scene.hut(), block, true, 8L, 0);
         scene.test().assertTrue(result.toString().contains("Courier") && position.equals(actor.position())
               && bag.equals(inventory(scene, worker.getInventory())), "A stalled native route must retain its worker and every parcel. " + result);
         unchanged(scene, worker, original);
      }
   }

   private static void unchanged(NativeCourierMealGameTest.Scene scene, ICitizenData courier, NativeCourierMealGameTest.Custody before) {
      scene.test()
         .assertTrue(
            before.equals(custody(scene, courier)),
            "A food query/meal changed native request states, queue ownership, paid receipts, job identity or team membership"
         );
   }

   private static List<IToken<?>> warehouseQueue(NativeCourierMealGameTest.Scene scene) {
      return List.copyOf(((WarehouseRequestQueueModule)scene.warehouse().getModule(BuildingModules.WAREHOUSE_REQUEST_QUEUE)).getMutableRequestList());
   }

   private static IBuilding hut(GameTestHelper test, IColony colony, Block block, BlockPos at, String path, int level) {
      return NativeStrategicGovernorGameTests.hut(test, colony, block, at, path, level);
   }

   private static void bounds(ServerLevel level, IBuilding hut, BlockPos min, BlockPos max) {
      hut.setCorners(min, max);
      ((AbstractTileEntityColonyBuilding)level.getBlockEntity(hut.getID())).setSchematicCorners(min, max);
   }

   private static ICitizenData citizen(GameTestHelper test, IColony colony, IBuilding hut, BlockPos at) {
      ICitizenData citizen = colony.getCitizenManager().createAndRegisterCivilianData();
      colony.getCitizenManager().spawnOrCreateCivilian(citizen, test.getLevel(), List.of(at), true);
      test.assertTrue(
         citizen.getEntity().isPresent() && ((WorkerBuildingModule)hut.getModule(WorkerBuildingModule.class)).assignCitizen(citizen),
         "The declared real native service worker must spawn and retain its workplace assignment"
      );
      ((AbstractEntityCitizen)citizen.getEntity().orElseThrow()).setNoAi(true);
      citizen.setSaturation(35.0);
      citizen.setJustAte(true);

      for (int slot = 0; slot < citizen.getInventory().getSlots(); slot++) {
         citizen.getInventory().setStackInSlot(slot, ItemStack.EMPTY);
      }

      return citizen;
   }

   private static void stock(GameTestHelper test, IItemHandler inventory, ItemStack stack) {
      test.assertTrue(
         ItemHandlerHelper.insertItemStacked(inventory, stack, false).isEmpty(), "The declared finite fixture stock must fit in the real native inventory"
      );
   }

   private static int count(IItemHandler inventory, Item item) {
      int count = 0;

      for (int slot = 0; slot < inventory.getSlots(); slot++) {
         if (inventory.getStackInSlot(slot).is(item)) {
            count += inventory.getStackInSlot(slot).getCount();
         }
      }

      return count;
   }

   private static boolean matches(IItemHandler inventory, ItemStack wanted, int count) {
      int actual = 0;

      for (int slot = 0; slot < inventory.getSlots(); slot++) {
         if (ItemStack.isSameItemSameComponents(inventory.getStackInSlot(slot), wanted)) {
            actual += inventory.getStackInSlot(slot).getCount();
         }
      }

      return actual == count;
   }

   private static List<CompoundTag> inventory(NativeCourierMealGameTest.Scene scene, IItemHandler inventory) {
      ArrayList<CompoundTag> result = new ArrayList<>();

      for (int slot = 0; slot < inventory.getSlots(); slot++) {
         result.add((CompoundTag)inventory.getStackInSlot(slot).saveOptional(scene.level().registryAccess()));
      }

      return result;
   }

   private static Method method(Class<?> type, String name) throws NoSuchMethodException {
      Method method = type.getDeclaredMethod(name);
      method.setAccessible(true);
      return method;
   }

   private static void setting(GameTestHelper test, IColony colony, String key, String value) {
      test.assertTrue(
         ColonySettings.set(colony, ColonySettings.key(key), value, "Courier meal fixture", false) == null,
         "Could not configure the disposable fixture: " + key
      );
   }

   @FunctionalInterface
   private interface Check {
      void run(NativeCourierMealGameTest.Scene var1) throws Exception;
   }

   private record Custody(CompoundTag requests, List<IToken<?>> warehouseQueue, List<IToken<?>> queue, NativeState paid, Object job, List<ICitizenData> crew) {
   }

   private record Order(IToken<?> parent, IRequest<?> delivery) {
   }

   private record Scene(
      GameTestHelper test,
      ServerLevel level,
      IColony colony,
      BuildingCook restaurant,
      IBuilding warehouse,
      TileEntityRack source,
      BuildingDeliveryman hut,
      ICitizenData courier,
      ICitizenData cook
   ) {
      JobDeliveryman job() {
         return (JobDeliveryman)this.courier.getJob();
      }
   }
}
