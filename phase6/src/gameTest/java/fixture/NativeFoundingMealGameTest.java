package fixture;

import com.backwards.colonyautopilot.ColonySettings;
import com.backwards.colonyautopilot.CourierMealCustody.NativeJob;
import com.backwards.colonyautopilot.CourierMealCustody.NativeState;
import com.ldtteam.structurize.storage.StructurePacks;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.jobs.IJob;
import com.minecolonies.api.colony.requestsystem.request.IRequest;
import com.minecolonies.api.colony.requestsystem.requestable.StackList;
import com.minecolonies.api.colony.requestsystem.requestable.deliveryman.Delivery;
import com.minecolonies.api.colony.requestsystem.token.IToken;
import com.minecolonies.api.entity.citizen.AbstractEntityCitizen;
import com.minecolonies.api.tileentities.AbstractTileEntityColonyBuilding;
import com.minecolonies.api.util.FoodUtils;
import com.minecolonies.core.colony.buildingextensions.FarmField;
import com.minecolonies.core.colony.buildingextensions.FarmField.Stage;
import com.minecolonies.core.colony.buildings.modules.BuildingExtensionsModule;
import com.minecolonies.core.colony.buildings.modules.BuildingModules;
import com.minecolonies.core.colony.buildings.modules.CourierAssignmentModule;
import com.minecolonies.core.colony.buildings.modules.DeliverymanAssignmentModule;
import com.minecolonies.core.colony.buildings.modules.LivingBuildingModule;
import com.minecolonies.core.colony.buildings.modules.WarehouseRequestQueueModule;
import com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingDeliveryman;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingFarmer;
import com.minecolonies.core.colony.jobs.JobDeliveryman;
import com.minecolonies.core.datalistener.DiseasesListener;
import com.minecolonies.core.datalistener.model.Disease;
import com.minecolonies.core.entity.ai.workers.service.EntityAIWorkDeliveryman;
import com.minecolonies.core.tileentities.TileEntityRack;
import com.mojang.authlib.GameProfile;
import com.mojang.logging.LogUtils;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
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

@GameTestHolder("colonyautopilot_founding_meal")
@PrefixGameTestTemplate(false)
public final class NativeFoundingMealGameTest {
   @GameTest(template = "colony", batch = "founding_meal_canopy", timeoutTicks = 6000)
   public static void hungryFounderCanOpenOnlyNaturalHeadroom(GameTestHelper test) {
      run(test, s -> {
         // Keep the planted tree outside the two disposable hut footprints.
         s.hall().setCorners(s.center().offset(-1, -1, -1), s.center().offset(1, 2, 1));
         var feet = s.center().east(9).south(9);
         var person = citizen(s, null, feet);
         var actor = person.getEntity().orElseThrow();
         actor.setPos(net.minecraft.world.phys.Vec3.atBottomCenterOf(feet));
         person.setSaturation(1.0);
         var level = s.level();
         var leaf = Blocks.OAK_LEAVES.defaultBlockState().setValue(net.minecraft.world.level.block.LeavesBlock.PERSISTENT, false);
         var head = feet.above();
         for (int i = 0; i <= 2; i++) { level.setBlockAndUpdate(feet.east(i).below(), Blocks.GRASS_BLOCK.defaultBlockState()); }
         level.setBlockAndUpdate(head.east(), leaf);
         level.setBlockAndUpdate(head, leaf.setValue(net.minecraft.world.level.block.LeavesBlock.PERSISTENT, true));
         var clear = method("FoundingTimber", "escapeCanopy", IColony.class, ServerLevel.class);
         test.assertTrue(Boolean.FALSE.equals(clear.invoke(null, s.colony(), level))
               && level.getBlockState(head).is(Blocks.OAK_LEAVES), "Persistent leaves cannot be cleared");
         level.setBlockAndUpdate(head, leaf);
         test.assertTrue(Boolean.TRUE.equals(clear.invoke(null, s.colony(), level))
               && level.getBlockState(head).isAir() && level.getBlockState(head.east()).is(Blocks.OAK_LEAVES),
               "First action must free only the founder's own head");
         test.assertTrue(Boolean.TRUE.equals(clear.invoke(null, s.colony(), level))
               && level.getBlockState(head.east()).isAir() && actor.blockPosition().equals(feet)
               && Boolean.FALSE.equals(clear.invoke(null, s.colony(), level)),
               "Only open the one remaining head block toward solid ground without moving the founder");
      });
   }

   @GameTest(template = "colony", batch = "founding_meal_native_seed", timeoutTicks = 6000)
   public static void sickMinerFallbackPreservesTheAssignedFarmersPotatoesAndEatsAnAllowedMeal(GameTestHelper test) {
      run(
         test,
         scene -> {
            BuildingFarmer farm = (BuildingFarmer)hut(scene, ModBlocks.blockHutFarmer, scene.center().east(8), "agriculture/horticulture/farmer", 1);
            FarmField field = NativeFarmTeamGameTests.field(test, scene.colony(), farm.getID().south(5));
            field.setSeed(new ItemStack(Items.POTATO));
            field.setFieldStage(Stage.PLANTED);
            test.assertTrue(
               ((BuildingExtensionsModule)farm.getModule(BuildingExtensionsModule.class)).assignExtension(field),
               "The real Farm must own its configured potato field"
            );
            ICitizenData farmer = citizen(scene, farm, farm.getID().south());
            IBuilding minerHut = hut(scene, ModBlocks.blockHutMiner, scene.center().north(8), "fundamentals/miner", 1);
            ICitizenData miner = citizen(scene, minerHut, minerHut.getID().south());
            Disease disease = DiseasesListener.getDisease(ResourceLocation.parse("minecolonies:influenza"));
            test.assertTrue(disease != null, "The pinned native influenza definition must exist");
            CompoundTag saved = new CompoundTag();
            CompoundTag illness = new CompoundTag();
            illness.putString("disease_id", disease.id().toString());
            saved.put("disease", illness);
            miner.getCitizenDiseaseHandler().read(saved);
            test.assertTrue(
               miner.getCitizenDiseaseHandler().isSick()
                  && miner.getCitizenDiseaseHandler().getDisease() == disease
                  && (Boolean)method("HutRecipeProcurement", "foundingSupplyNeeded", IColony.class, ServerLevel.class)
                     .invoke(null, scene.colony(), scene.level())
                  && !(Boolean)method("HutRecipeProcurement", "withoutWarehouse", IColony.class).invoke(null, scene.colony()),
               "A real sick native Miner and an existing Warehouse must exercise the prepared founding-supply condition"
            );
            stock(test, farmer.getInventory(), new ItemStack(Items.POTATO, 64));
            stock(test, farmer.getInventory(), new ItemStack(Items.BREAD, 2));
            farmer.setSaturation(6.0);
            IJob<?> job = farmer.getJob();
            CompoundTag requests = requests(scene);
            test.assertTrue(
               !farm.canEat(new ItemStack(Items.POTATO)) && FoodUtils.canEat(new ItemStack(Items.BREAD), farmer.getHomeBuilding(), farm),
               "Native Farmer seed protection and the allowed meal must be established before the emergency review"
            );
            Object result = method("FoundingFood", "review", IColony.class, ServerLevel.class, IBuilding.class)
               .invoke(null, scene.colony(), scene.level(), scene.hall());
            test.assertTrue(
               "founding citizen ate carried food".equals(result)
                  && count(farmer.getInventory(), Items.POTATO) == 64
                  && count(farmer.getInventory(), Items.BREAD) == 1
                  && farmer.getSaturation() > 6.0,
               "The public emergency review must skip every real raw potato and pay exactly one existing allowed loaf: " + result
            );
            test.assertTrue(
               farmer.getJob() == job
                  && farmer.getWorkBuilding() == farm
                  && farm.getAllAssignedCitizen().contains(farmer)
                  && field.getBuildingId().equals(farm.getID())
                  && field.getSeed().is(Items.POTATO)
                  && field.getFieldStage() == Stage.PLANTED
                  && requests.equals(requests(scene))
                  && miner.getCitizenDiseaseHandler().getDisease() == disease,
               "Eating must preserve native farming authority, field seed/stage, requests and the unrelated patient's disease"
            );
            LogUtils.getLogger()
               .info("[FOUNDING MEAL] PASS sick native Miner, Warehouse, Farmer seed64 intact; actual allowed Bread2 ->1 and saturation increased");
         }
      );
   }

   @GameTest(template = "colony", batch = "founding_meal_native_home", timeoutTicks = 6000)
   public static void emergencyMealRetainsNativeHomeQualityRawFoodAndPoisonRestrictions(GameTestHelper test) {
      run(
         test,
         scene -> {
            IBuilding home = hut(scene, ModBlocks.blockHutHome, scene.center().east(8), "fundamentals/residence", 5);
            ICitizenData person = citizen(scene, null, home.getID().south());
            test.assertTrue(
               ((LivingBuildingModule)home.getModule(LivingBuildingModule.class)).assignCitizen(person) && person.getHomeBuilding() == home,
               "The diner must have an actual reciprocal level-five native Home assignment"
            );
            stock(test, person.getInventory(), new ItemStack(Items.POTATO, 3));
            stock(test, person.getInventory(), new ItemStack(Items.POISONOUS_POTATO, 3));
            stock(test, person.getInventory(), new ItemStack(Items.BREAD, 3));
            stock(test, person.getInventory(), new ItemStack(Items.COOKED_PORKCHOP, 2));
            person.setSaturation(6.0);
            CompoundTag requests = requests(scene);
            test.assertTrue(
               !FoodUtils.canEat(new ItemStack(Items.POTATO), home, null)
                  && !FoodUtils.canEat(new ItemStack(Items.POISONOUS_POTATO), home, null)
                  && !FoodUtils.canEat(new ItemStack(Items.BREAD), home, null)
                  && FoodUtils.canEat(new ItemStack(Items.COOKED_PORKCHOP), home, null),
               "Native raw, poisonous and home-quality restrictions must distinguish the actual eligible meal"
            );
            Object result = meal(scene, person);
            test.assertTrue(
               "founding citizen ate carried food".equals(result)
                  && count(person.getInventory(), Items.POTATO) == 3
                  && count(person.getInventory(), Items.POISONOUS_POTATO) == 3
                  && count(person.getInventory(), Items.BREAD) == 3
                  && count(person.getInventory(), Items.COOKED_PORKCHOP) == 1
                  && person.getSaturation() > 6.0,
               "Only one supplied home-compatible cooked meal may be consumed; all three earlier ineligible stacks must remain exact"
            );
            test.assertTrue(
               requests.equals(requests(scene)) && person.getHomeBuilding() == home && person.getJob() == null,
               "Emergency eating must not lower the home, assign a profession or change native requests"
            );
            LogUtils.getLogger().info("[FOUNDING MEAL] PASS real Home5, raw/poison/Bread retained; actual Cooked Porkchop2 ->1");
         }
      );
   }

   @GameTest(template = "colony", batch = "founding_meal_native_custody", timeoutTicks = 6000)
   public static void emergencyMealPreservesPaidNativeCourierCargoWithoutClaimingUnpickedWork(GameTestHelper test) {
      run(
         test,
         scene -> {
            IBuilding restaurant = hut(scene, ModBlocks.blockHutCook, scene.center().east(8), "fundamentals/cook", 1);
            BuildingDeliveryman courierHut = (BuildingDeliveryman)hut(
               scene, ModBlocks.blockHutDeliveryman, scene.center().south(8), "craftsmanship/storage/deliveryman", 1
            );
            ICitizenData courier = citizen(scene, courierHut, scene.source().getBlockPos().south());
            test.assertTrue(
               ((CourierAssignmentModule)scene.warehouse().getModule(CourierAssignmentModule.class)).assignCitizen(courier),
               "The real Warehouse must own the original Courier assignment"
            );
            courier.getJob().createAI();
            JobDeliveryman job = (JobDeliveryman)courier.getJob();
            ItemStack parcel = new ItemStack(Items.BREAD, 4);
            parcel.set(DataComponents.CUSTOM_NAME, Component.literal("Paid native food parcel"));
            stock(test, scene.source().getInventory(), parcel.copy());
            courier.getInventory().setStackInSlot(0, new ItemStack(Items.BREAD));
            courier.getInventory().setStackInSlot(9, new ItemStack(Items.BAKED_POTATO, 2));
            courier.setSaturation(0.0);
            IToken<?> parent = restaurant.createRequest(new StackList(List.of(parcel.copyWithCount(1)), "Founding meal custody", 4), false);
            IRequest<?> root = scene.colony().getRequestManager().getRequestForToken(parent);
            List<IRequest<?>> children = root.getChildren()
               .stream()
               .<IRequest<?>>map(scene.colony().getRequestManager()::getRequestForToken)
               .filter(request -> request != null && request.getRequest() instanceof Delivery)
               .toList();
            test.assertTrue(
               children.size() == 1 && job.getTaskQueue().isEmpty(), "A funded native food Delivery must exist in the Warehouse queue before any Courier claim"
            );
            IRequest<?> delivery = children.getFirst();
            NativeFoundingMealGameTest.Custody unpicked = custody(scene, courierHut, courier);
            meal(scene, courier);
            test.assertTrue(
               count(courier.getInventory(), Items.BREAD) == 0
                  && courier.getSaturation() > 0.0
                  && count(courier.getInventory(), Items.BAKED_POTATO) == 2
                  && count(scene.source().getInventory(), Items.BREAD) == 4
                  && unpicked.equals(custody(scene, courierHut, courier)),
               "One separate personal loaf may be eaten without claiming, debiting or changing the unpicked paid order"
            );
            test.assertTrue(job.getCurrentTask() == delivery, "The original native Courier must now claim that same Delivery");
            BlockPos source = ((Delivery)delivery.getRequest()).getStart().getInDimensionLocation();
            test.assertTrue(source.equals(scene.source().getBlockPos()), "Native pickup must reference the actual funded rack");
            Method prepare = ((EntityAIWorkDeliveryman)job.getWorkerAI()).getClass().getDeclaredMethod("prepareDelivery");
            prepare.setAccessible(true);

            for (int i = 0; i < 12 && nativeState(job).ongoing().isEmpty(); i++) {
               prepare.invoke(job.getWorkerAI());
            }

            test.assertTrue(
               nativeState(job).ongoing().equals(List.of(delivery.getId()))
                  && count(scene.source().getInventory(), Items.BREAD) == 0
                  && ItemStack.matches(courier.getInventory().getStackInSlot(0), parcel),
               "Native physical pickup must pay the entire exact named parcel into the original Courier's first slot"
            );
            NativeFoundingMealGameTest.Custody paid = custody(scene, courierHut, courier);
            double saturation = courier.getSaturation();
            meal(scene, courier);
            test.assertTrue(
               ItemStack.matches(courier.getInventory().getStackInSlot(0), parcel)
                  && count(courier.getInventory(), Items.BAKED_POTATO) == 1
                  && courier.getSaturation() > saturation
                  && paid.equals(custody(scene, courierHut, courier))
                  && scene.colony().getRequestManager().getRequestForToken(delivery.getId()) == delivery,
               "Emergency eating must skip exact paid Bread cargo and consume only the separately supplied baked potato without editing custody"
            );
            LogUtils.getLogger()
               .info("[FOUNDING MEAL] PASS unpicked queue unchanged, actual named native pickup4 protected; separate personal meals consumed exactly");
         }
      );
   }

   private static void run(GameTestHelper test, NativeFoundingMealGameTest.Check check) {
      if (StructurePacks.getStructurePack("Caledonia") == null) {
         test.runAfterDelay(10L, () -> run(test, check));
      } else {
         BlockPos center = test.absolutePos(new BlockPos(450000, 80, 450000));
         NativeFixtureReady.run(test, center, () -> begin(test, center, check));
      }
   }

   private static void begin(GameTestHelper test, BlockPos center, NativeFoundingMealGameTest.Check check) {
      ServerLevel level = test.getLevel();
      FakePlayer owner = FakePlayerFactory.get(level, new GameProfile(UUID.randomUUID(), "FoundingMealTest"));
      owner.setPos(center.getX() + 0.5, center.getY(), center.getZ() + 0.5);
      IColonyManager manager = IColonyManager.getInstance();
      IColony colony = manager.createColony(level, center, owner, "Disposable native founding meal", "Caledonia");
      test.assertTrue(colony != null, "Could not create the native founding-meal colony");

      try {
         for (String key : List.of(
            "growth.enabled", "autoupgrade.enabled", "providence.enabled", "production.enabled", "workforce.enabled", "research.autoResearch"
         )) {
            setting(test, colony, key, "false");
         }

         for (BlockPos floor : BlockPos.betweenClosed(center.offset(-12, -1, -12), center.offset(12, -1, 14))) {
            level.setBlockAndUpdate(floor, Blocks.STONE.defaultBlockState());
            level.setBlockAndUpdate(floor.above(), Blocks.AIR.defaultBlockState());
            level.setBlockAndUpdate(floor.above(2), Blocks.AIR.defaultBlockState());
         }

         IBuilding hall = NativeStrategicGovernorGameTests.hut(test, colony, ModBlocks.blockHutTownHall, center, "fundamentals/townhall", 1);
         IBuilding warehouse = NativeStrategicGovernorGameTests.hut(
            test, colony, ModBlocks.blockHutWareHouse, center.west(8), "craftsmanship/storage/warehouse", 1
         );
         BlockPos min = warehouse.getID().offset(-3, -1, -3);
         BlockPos max = warehouse.getID().offset(3, 3, 3);
         warehouse.setCorners(min, max);
         ((AbstractTileEntityColonyBuilding)level.getBlockEntity(warehouse.getID())).setSchematicCorners(min, max);
         BlockPos sourcePos = warehouse.getID().north(2);
         level.setBlockAndUpdate(sourcePos, ModBlocks.blockRack.defaultBlockState());
         warehouse.registerBlockPosition(level.getBlockState(sourcePos), sourcePos, level);
         NativeFoundingMealGameTest.Scene scene = new NativeFoundingMealGameTest.Scene(
            test, level, colony, center, hall, warehouse, (TileEntityRack)level.getBlockEntity(sourcePos)
         );
         check.run(scene);
         test.succeed();
      } catch (Exception failure) {
         Throwable cause = failure instanceof InvocationTargetException invoked && invoked.getCause() != null ? invoked.getCause() : failure;
         LogUtils.getLogger().error("Native founding-meal control failed", cause);
         if (cause instanceof RuntimeException runtime) {
            throw runtime;
         }

         throw new IllegalStateException("Native founding-meal control failed: " + cause, cause);
      } finally {
         manager.deleteColonyByWorld(colony.getID(), false, level);
      }
   }

   private static IBuilding hut(NativeFoundingMealGameTest.Scene scene, Block block, BlockPos at, String path, int level) {
      return NativeStrategicGovernorGameTests.hut(scene.test(), scene.colony(), block, at, path, level);
   }

   private static ICitizenData citizen(NativeFoundingMealGameTest.Scene scene, IBuilding hut, BlockPos at) {
      ICitizenData person = scene.colony().getCitizenManager().createAndRegisterCivilianData();
      person.setIsChild(false);
      scene.colony().getCitizenManager().spawnOrCreateCivilian(person, scene.level(), List.of(at), true);
      scene.test()
         .assertTrue(
            person.getEntity().isPresent() && (hut == null || ((WorkerBuildingModule)hut.getModule(WorkerBuildingModule.class)).assignCitizen(person)),
            "The real adult must spawn and retain its declared native workplace"
         );
      ((AbstractEntityCitizen)person.getEntity().orElseThrow()).setNoAi(true);
      person.setSaturation(35.0);
      person.setJustAte(false);

      for (int slot = 0; slot < person.getInventory().getSlots(); slot++) {
         person.getInventory().setStackInSlot(slot, ItemStack.EMPTY);
      }

      return person;
   }

   private static Object meal(NativeFoundingMealGameTest.Scene scene, ICitizenData person) throws Exception {
      return method("FoundingFood", "reviewMeal", IColony.class, ServerLevel.class, IBuilding.class, AbstractEntityCitizen.class, long.class)
         .invoke(null, scene.colony(), scene.level(), scene.hall(), person.getEntity().orElseThrow(), scene.level().getGameTime());
   }

   private static CompoundTag requests(NativeFoundingMealGameTest.Scene scene) {
      return ((CompoundTag)scene.colony().getRequestManager().serializeNBT(scene.level().registryAccess())).copy();
   }

   private static NativeState nativeState(JobDeliveryman job) {
      return ((NativeJob)job).colonyautopilot$mealCustody();
   }

   private static NativeFoundingMealGameTest.Custody custody(NativeFoundingMealGameTest.Scene scene, BuildingDeliveryman hut, ICitizenData person) {
      JobDeliveryman job = (JobDeliveryman)person.getJob();
      return new NativeFoundingMealGameTest.Custody(
         requests(scene),
         List.copyOf(((WarehouseRequestQueueModule)scene.warehouse().getModule(BuildingModules.WAREHOUSE_REQUEST_QUEUE)).getMutableRequestList()),
         job.getTaskQueue(),
         nativeState(job),
         job,
         List.copyOf(((DeliverymanAssignmentModule)hut.getModule(BuildingModules.COURIER_WORK)).getAssignedCitizen())
      );
   }

   private static void stock(GameTestHelper test, IItemHandler inventory, ItemStack stack) {
      test.assertTrue(ItemHandlerHelper.insertItemStacked(inventory, stack, false).isEmpty(), "The declared finite meal stock must fit");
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

   private static Method method(String type, String name, Class<?>... signature) throws Exception {
      Method method = Class.forName("com.backwards.colonyautopilot." + type).getDeclaredMethod(name, signature);
      method.setAccessible(true);
      return method;
   }

   private static void setting(GameTestHelper test, IColony colony, String key, String value) {
      test.assertTrue(
         ColonySettings.set(colony, ColonySettings.key(key), value, "Native founding meal fixture", false) == null,
         "Could not configure the disposable fixture: " + key
      );
   }

   @FunctionalInterface
   private interface Check {
      void run(NativeFoundingMealGameTest.Scene var1) throws Exception;
   }

   private record Custody(
      CompoundTag requests, List<IToken<?>> warehouseQueue, List<IToken<?>> courierQueue, NativeState paid, Object job, List<ICitizenData> crew
   ) {
   }

   private record Scene(GameTestHelper test, ServerLevel level, IColony colony, BlockPos center, IBuilding hall, IBuilding warehouse, TileEntityRack source) {
   }
}
