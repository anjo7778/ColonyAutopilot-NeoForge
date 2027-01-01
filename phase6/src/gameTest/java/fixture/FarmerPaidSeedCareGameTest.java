package fixture;

import com.backwards.colonyautopilot.ColonySettings;
import com.backwards.colonyautopilot.EarlyCitizenCare;
import com.backwards.colonyautopilot.CourierMealCustody.NativeJob;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.buildings.HiringMode;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.requestsystem.request.IRequest;
import com.minecolonies.api.colony.requestsystem.request.RequestState;
import com.minecolonies.api.colony.requestsystem.requestable.Stack;
import com.minecolonies.api.colony.requestsystem.requestable.StackList;
import com.minecolonies.api.colony.requestsystem.requestable.deliveryman.Delivery;
import com.minecolonies.api.colony.requestsystem.token.IToken;
import com.minecolonies.api.entity.ai.statemachine.AITarget;
import com.minecolonies.api.entity.citizen.AbstractEntityCitizen;
import com.minecolonies.api.tileentities.AbstractTileEntityColonyBuilding;
import com.minecolonies.core.blocks.BlockScarecrow;
import com.minecolonies.core.colony.Colony;
import com.minecolonies.core.colony.buildingextensions.FarmField;
import com.minecolonies.core.colony.buildingextensions.FarmField.Stage;
import com.minecolonies.core.colony.buildings.modules.CourierAssignmentModule;
import com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule;
import com.minecolonies.core.colony.buildings.modules.settings.BoolSetting;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingFarmer;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingTownHall;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingFarmer.FarmerFieldsModule;
import com.minecolonies.core.colony.jobs.JobDeliveryman;
import com.minecolonies.core.colony.jobs.JobFarmer;
import com.minecolonies.core.colony.requestsystem.management.IStandardRequestManager;
import com.minecolonies.core.datalistener.DiseasesListener;
import com.minecolonies.core.datalistener.model.Disease;
import com.minecolonies.core.entity.ai.minimal.EntityAISickTask.DiseaseState;
import com.minecolonies.core.entity.ai.workers.production.agriculture.EntityAIWorkFarmer;
import com.minecolonies.core.entity.ai.workers.service.EntityAIWorkDeliveryman;
import com.minecolonies.core.entity.citizen.EntityCitizen;
import com.minecolonies.core.tileentities.TileEntityRack;
import com.mojang.authlib.GameProfile;
import com.mojang.logging.LogUtils;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Direction.Plane;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestInfo;
import net.minecraft.gametest.framework.GameTestListener;
import net.minecraft.gametest.framework.GameTestRunner;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameRules.BooleanValue;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FarmBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.items.IItemHandler;

@GameTestHolder("colonyautopilot_farmer_paid_seed_care")
@PrefixGameTestTemplate(false)
public final class FarmerPaidSeedCareGameTest {
   @GameTest(template = "colony", batch = "farmer_paid_seed_care_physical", timeoutTicks = 18000)
   public static void sickFarmerBuysOneAdditionalRemedyWithoutSpendingItsFiftyThreePaidSeeds(GameTestHelper test) {
      medicalRoute(test, 0, 53);
   }

   @GameTest(template = "colony", batch = "farmer_unfunded_seed_medical", timeoutTicks = 18000)
   public static void openSeedOrderLeavesTheWarehouseMedicalReserveAvailable(GameTestHelper test) {
      medicalRoute(test, 1, 0);
   }

   @GameTest(template = "colony", batch = "farmer_seed_without_active_field", timeoutTicks = 18000)
   public static void sickFarmerRetainsSeedCustodyAfterNativeFieldRelease(GameTestHelper test) {
      medicalRoute(test, 3, 53);
   }

   private static void medicalRoute(GameTestHelper test, int index, int paidSeeds) {
      open(
         test,
         index,
         paidSeeds,
         s -> {
            if (index == 3) {
               var fields = s.farmer.getModule(FarmerFieldsModule.class);
               fields.resetCurrentExtension();
               test.assertTrue(fields.getCurrentExtension() == null && fields.getOwnedExtensions().contains(s.field),
                     "Native release must retain ownership without choosing a current plot");
            }
            s.previousPatient = s.actor.position();
            s.previousCourier = s.carrier.position();
            s.previousTick = s.level.getGameTime();
            s.previousDay = s.level.getDayTime();
            s.actor.setNoAi(false);
            s.carrier.setNoAi(false);
            LogUtils.getLogger()
               .info(
                  "[FARMER PAID CARE] RELEASE real native seedRoot={} Warehouse2 personalCarrot1; normal native walking and cure follow",
                  (Object) s.seed.getId()
               );
            test.runAfterDelay(1L, () -> watch(s));
         }
      );
   }

   static void open(GameTestHelper test, int sceneIndex, Consumer<FarmerPaidSeedCareGameTest.Scene> ready) {
      open(test, sceneIndex, 53, ready);
   }

   private static void open(GameTestHelper test, int sceneIndex, int paidSeeds, Consumer<Scene> ready) {
      BlockPos center = test.absolutePos(new BlockPos(810000 + sceneIndex * 512, 80, 810000));
      NativeFixtureReady.run(test, center, () -> {
         try {
            setup(test, center, paidSeeds, ready);
         } catch (Throwable error) {
            throw CookMenuCareGameTest.failure(error);
         }
      });
   }

   private static void setup(GameTestHelper test, BlockPos center, int paidSeeds, Consumer<FarmerPaidSeedCareGameTest.Scene> ready) throws Exception {
      ServerLevel level = test.getLevel();
      FakePlayer owner = FakePlayerFactory.get(level, new GameProfile(UUID.randomUUID(), "FarmerPaidCare"));
      owner.setPos(Vec3.atBottomCenterOf(center));
      owner.setInvulnerable(true);
      level.addNewPlayer(owner);
      Colony colony = (Colony)IColonyManager.getInstance().createColony(level, center, owner, "Paid Farmer seed care", "Caledonia");
      test.assertTrue(colony != null, "The declared Farmer care colony must register");
      FarmerPaidSeedCareGameTest.Scene s = new FarmerPaidSeedCareGameTest.Scene(test, colony, owner);
      s.paidSeeds = paidSeeds;
      boolean daylight = level.getGameRules().getBoolean(GameRules.RULE_DAYLIGHT);
      AtomicBoolean closed = new AtomicBoolean();
      final Runnable close = () -> {
         if (closed.compareAndSet(false, true)) {
            try {
               IColonyManager.getInstance().deleteColonyByWorld(colony.getID(), false, level);
            } finally {
               owner.discard();
               ((BooleanValue)level.getGameRules().getRule(GameRules.RULE_DAYLIGHT)).set(daylight, level.getServer());
            }
         }
      };
      test.testInfo.addListener(new GameTestListener() {
         public void testStructureLoaded(GameTestInfo info) {
         }

         public void testPassed(GameTestInfo info, GameTestRunner runner) {
            close.run();
         }

         public void testFailed(GameTestInfo info, GameTestRunner runner) {
            close.run();
         }

         public void testAddedForRerun(GameTestInfo a, GameTestInfo b, GameTestRunner runner) {
            close.run();
         }
      });

      try {
         NativeCoordinatedSiteGameTests.prepareGround(test, colony, center);

         for (BlockPos at : BlockPos.betweenClosed(center.offset(-30, 0, -30), center.offset(30, 5, 30))) {
            level.setBlock(at, Blocks.AIR.defaultBlockState(), 2);
         }

         ((BooleanValue)level.getGameRules().getRule(GameRules.RULE_DAYLIGHT)).set(true, level.getServer());
         level.setDayTime(2400L);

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
            setting(s, key, "false");
         }

         for (String key : List.of("growth.enabled", "growth.needsDriven", "planning.realisticProgression", "production.enabled", "strategy.allowSpending")) {
            setting(s, key, "true");
         }

         setting(s, "strategy.mode", "auto");

         for (String key : List.of("strategy.allowPlacement", "strategy.allowUpgrades", "strategy.allowHousing", "strategy.allowEmployment")) {
            setting(s, key, "false");
         }

         hut(test, colony, ModBlocks.blockHutTownHall, center.north(14), "fundamentals/townhall");
         BoolSetting moveIn = (BoolSetting)colony.getSettings().getSetting(BuildingTownHall.MOVE_IN);
         if (moveIn.getValue()) {
            moveIn.trigger();
         }

         s.warehouse = hut(test, colony, ModBlocks.blockHutWareHouse, center.west(12), "craftsmanship/storage/warehouse");
         s.source = rack(test, s.warehouse);
         s.farmer = (BuildingFarmer)hut(test, colony, ModBlocks.blockHutFarmer, center.east(12), "agriculture/horticulture/farmer");
         s.rack = rack(test, s.farmer);
         IBuilding courierHut = hut(test, colony, ModBlocks.blockHutDeliveryman, center.south(12), "craftsmanship/storage/deliveryman");
         s.patient = staff(test, colony, s.farmer, s.farmer.getID().south());
         s.courier = staff(test, colony, courierHut, courierHut.getID().north());
         s.actor = (EntityCitizen)s.patient.getEntity().orElseThrow();
         s.carrier = (EntityCitizen)s.courier.getEntity().orElseThrow();
         test.assertTrue(
            ((CourierAssignmentModule)s.warehouse.getModule(CourierAssignmentModule.class)).assignCitizen(s.courier),
            "The original native Courier must have its real supplying Warehouse"
         );
         BlockPos fieldPos = s.farmer.getID().north(10);

         for (BlockPos soil : BlockPos.betweenClosed(fieldPos.offset(-3, -1, -3), fieldPos.offset(3, -1, 3))) {
            level.setBlockAndUpdate(soil, (BlockState)Blocks.FARMLAND.defaultBlockState().setValue(FarmBlock.MOISTURE, 7));
         }

         level.setBlockAndUpdate(fieldPos.below(), Blocks.DIRT.defaultBlockState());
         level.setBlockAndUpdate(fieldPos.offset(-3, -1, 0), Blocks.WATER.defaultBlockState());
         BlockState marker = ModBlocks.blockScarecrow.defaultBlockState();
         level.setBlockAndUpdate(fieldPos, marker);
         level.setBlockAndUpdate(fieldPos.above(), (BlockState)marker.setValue(BlockScarecrow.HALF, DoubleBlockHalf.UPPER));
         s.field = FarmField.create(fieldPos, level);

         for (Direction direction : Plane.HORIZONTAL) {
            s.field.setRadius(direction, 3);
         }

         s.field.setSeed(new ItemStack(Items.POTATO));
         s.field.setFieldStage(Stage.HOED);
         colony.getServerBuildingManager().addBuildingExtension(s.field);
         test.assertTrue(
            ((FarmerFieldsModule)s.farmer.getModule(FarmerFieldsModule.class)).assignExtension(s.field),
            "The original native Farmer must own its registered real Potato field"
         );
         colony.getPackageManager().getCloseSubscribers().add(owner);
         NativeCookHungryContinuationGameTest.afterController(
            test, s.actor, ignored -> NativeCookHungryContinuationGameTest.afterController(test, s.carrier, alsoIgnored -> {
               try {
                  declare(s, ready);
               } catch (Throwable error) {
                  close.run();
                  throw CookMenuCareGameTest.failure(error);
               }
            })
         );
      } catch (Throwable error) {
         close.run();
         throw CookMenuCareGameTest.failure(error);
      }
   }

   private static void declare(FarmerPaidSeedCareGameTest.Scene s, Consumer<FarmerPaidSeedCareGameTest.Scene> ready) throws Exception {
      s.actor.setNoAi(true);
      s.carrier.setNoAi(true);
      s.job = (JobFarmer)s.patient.getJob();
      s.courierJob = (JobDeliveryman)s.courier.getJob();
      CookMenuCareGameTest.clear(s.patient.getInventory());
      CookMenuCareGameTest.clear(s.courier.getInventory());
      CookMenuCareGameTest.stock(s.test, s.patient.getInventory(), new ItemStack(Items.STONE_HOE));
      CookMenuCareGameTest.stock(s.test, s.patient.getInventory(), new ItemStack(Items.CARROT));
      CookMenuCareGameTest.stock(s.test, s.patient.getInventory(), new ItemStack(Items.BREAD, 4));
      CookMenuCareGameTest.stock(s.test, s.courier.getInventory(), new ItemStack(Items.BREAD, 16));
      CookMenuCareGameTest.stock(s.test, s.source.getInventory(), new ItemStack(Items.POTATO, s.paidSeeds + 2));
      awaitAuthority(s, ready, 0);
   }

   private static void awaitAuthority(FarmerPaidSeedCareGameTest.Scene s, Consumer<FarmerPaidSeedCareGameTest.Scene> ready, int polls) {
      try {
         s.colony.getPackageManager().getCloseSubscribers().add(s.owner);
         s.patient.setPaused(false);
         s.courier.setPaused(false);
         if (EarlyCitizenCare.nativeRemedyReserve(s.colony, new ItemStack(Items.POTATO)) != 2) {
            s.patient.setPaused(true);
            s.courier.setPaused(true);
            s.test.assertTrue(polls < 80, "The two native adults must acquire exact ordinary medical supply authority before seed allocation");
            s.test.runAfterDelay(5L, () -> awaitAuthority(s, ready, polls + 1));
         } else {
            paidSeedSnapshot(s);
            Disease disease = DiseasesListener.getDisease(ResourceLocation.parse("minecolonies:influenza"));
            s.test.assertTrue(disease != null && disease.cureItems().size() == 2, "Use the exact registered standalone native Influenza bill");
            CompoundTag data = new CompoundTag();
            CompoundTag illness = new CompoundTag();
            illness.putString("disease_id", disease.id().toString());
            data.put("disease", illness);
            s.patient.getCitizenDiseaseHandler().read(data);
            s.patient.setSaturation(0.0);
            s.patient.setJustAte(false);
            s.patient.setWorking(false);
            s.courier.setJustAte(false);
            s.actor.getNavigation().stop();
            s.carrier.getNavigation().stop();
            s.actor.setPos(Vec3.atBottomCenterOf(s.farmer.getID().offset(-12, 0, 5)));
            s.actor.setOnGround(true);
            s.carrier.setPos(Vec3.atBottomCenterOf(s.farmer.getID().south(3)));
            s.carrier.setOnGround(true);
            forceHut(s);
            s.level.setDayTime(2400L);
            s.test
               .assertTrue(
                  context(s) != null
                     && count(s.patient.getInventory(), Items.CARROT) == 1
                     && count(s.patient.getInventory(), Items.POTATO) == 0
                     && count(s.source.getInventory(), Items.POTATO) == 2
                     && count(s.farmer.getItemHandlerCap(), Items.POTATO) == s.paidSeeds
                     && totals(s).getOrDefault(Items.POTATO, 0) == s.paidSeeds + 2,
                  "The released case must begin with the declared paid Farm seeds, two Warehouse Potatoes and one declared personal Carrot"
               );
            seedUnchanged(s);
            ready.accept(s);
         }
      } catch (Throwable error) {
         throw CookMenuCareGameTest.failure(error);
      }
   }

   private static void paidSeedSnapshot(FarmerPaidSeedCareGameTest.Scene s) throws Exception {
      FarmerFieldsModule fields = (FarmerFieldsModule)s.farmer.getModule(FarmerFieldsModule.class);
      s.test
         .assertTrue(
            fields.getBuildingExtensionToWorkOn() == s.field && fields.getCurrentExtension() == s.field,
            "The real automatic Farmer field selector must choose its current registered Potato field"
         );
      EntityAIWorkFarmer work = (EntityAIWorkFarmer)s.job.getWorkerAI();
      s.test
         .assertTrue(
            work != null && count(s.patient.getInventory(), Items.POTATO) == 0 && count(s.farmer.getItemHandlerCap(), Items.POTATO) == 0,
            "The original native Farmer starts without personal or local seeds"
         );
      work.checkIfRequestForItemExistOrCreateAsync(new ItemStack(Items.POTATO, 64), 64, 1);

      for (IRequest<?> request : requests(s)) {
         if (request.getRequest().getClass() == Stack.class
            && ((Stack)request.getRequest()).getStack().is(Items.POTATO)
            && request.getRequester().getLocation().getInDimensionLocation().equals(s.farmer.getID())) {
            s.test.assertTrue(s.seed == null, "Only one actual native seed root may be created");
            s.seed = request;
         }
      }

      s.test
         .assertTrue(
            s.seed != null && ((Stack)s.seed.getRequest()).getCount() == 64 && ((Stack)s.seed.getRequest()).getMinimumCount() == 1,
            "The original native Farmer must create its unchanged64-seed request with partial minimum1"
         );
      if (s.paidSeeds == 0) { seedUnchanged(s); return; }
      List<IRequest<?>> deliveries = s.seed
         .getChildren()
         .stream()
         .<IRequest<?>>map(s.colony.getRequestManager()::getRequestForToken)
         .filter(request -> request != null && request.getRequest() instanceof Delivery)
         .toList();
      s.test
         .assertTrue(
            deliveries.size() == 1
               && ((Delivery)deliveries.getFirst().getRequest()).getStack().is(Items.POTATO)
               && ((Delivery)deliveries.getFirst().getRequest()).getStack().getCount() == s.paidSeeds,
            "The real native Warehouse resolver must allocate53 of the finite55 items, preserving exactly two prospective remedies"
         );
      IRequest<?> child = deliveries.getFirst();
      s.seedDelivery = child.getId();
      s.test.assertTrue(s.courierJob.getCurrentTask() == child, "The original native Courier must claim the actual seed Delivery");
      Delivery delivery = (Delivery)child.getRequest();
      s.carrier.setPos(Vec3.atBottomCenterOf(delivery.getStart().getInDimensionLocation().south()));
      s.carrier.setOnGround(true);
      Method prepare = method(((EntityAIWorkDeliveryman)s.courierJob.getWorkerAI()).getClass(), "prepareDelivery");
      NativeJob custody = (NativeJob)s.courierJob;

      for (int attempt = 0; attempt < 12 && !custody.colonyautopilot$mealCustody().ongoing().contains(s.seedDelivery); attempt++) {
         prepare.invoke(s.courierJob.getWorkerAI());
      }

      s.test
         .assertTrue(
            custody.colonyautopilot$mealCustody().ongoing().contains(s.seedDelivery)
               && count(s.courier.getInventory(), Items.POTATO) == s.paidSeeds
               && count(s.source.getInventory(), Items.POTATO) == 2,
            "Native prepareDelivery must physically debit53 source items into its exact paid Courier cargo"
         );
      s.carrier.setPos(Vec3.atBottomCenterOf(s.farmer.getID().south()));
      s.carrier.setOnGround(true);
      Method deliver = method(((EntityAIWorkDeliveryman)s.courierJob.getWorkerAI()).getClass(), "deliver");

      for (int attempt = 0; attempt < 12 && s.seed.getState() != RequestState.COMPLETED; attempt++) {
         deliver.invoke(s.courierJob.getWorkerAI());
      }

      s.test
         .assertTrue(
            s.seed.getState() == RequestState.COMPLETED
               && !s.seed.hasChildren()
               && !s.seed.hasParent()
               && s.seed.getDeliveries().size() == 1
               && ((ItemStack)s.seed.getDeliveries().getFirst()).is(Items.POTATO)
               && ((ItemStack)s.seed.getDeliveries().getFirst()).getCount() == s.paidSeeds
               && count(s.courier.getInventory(), Items.POTATO) == 0
               && !custody.colonyautopilot$mealCustody().ongoing().contains(s.seedDelivery)
               && count(s.farmer.getItemHandlerCap(), Items.POTATO) == s.paidSeeds,
            "Native deliver must place all declared seeds in actual Farm storage and leave the genuine completed paid request/receipt"
         );
      s.test
         .assertTrue(
            s.farmer.getCompletedRequestsOfCitizenOrBuilding(s.patient).stream().anyMatch(request -> request == s.seed)
               && s.farmer.getOpenRequests(s.patient.getId()).stream().noneMatch(request -> request == s.seed),
            "Native completion must transfer the exact seed token from this Farmer's open map to its completed owner map"
         );
      s.paidSeedOutputs = s.seed.getDeliveries().stream().map(item -> (CompoundTag)item.saveOptional(s.level.registryAccess())).toList();
      if (count(s.rack.getInventory(), Items.POTATO) == 0) {
         s.rack = (TileEntityRack)s.level.getBlockEntity(s.farmer.getID());
      }

      s.test.assertTrue(count(s.rack.getInventory(), Items.POTATO) == s.paidSeeds, "The declared paid seed snapshot must identify its actual native destination rack");
   }

   private static void watch(FarmerPaidSeedCareGameTest.Scene s) {
      try {
         s.ticks++;
         s.colony.getPackageManager().getCloseSubscribers().add(s.owner);
         s.test
            .assertTrue(
               s.level.getGameTime() - s.previousTick == 1L && s.level.getDayTime() - s.previousDay == 1L,
               "The released medicine route must use every real native tick and ordinary advancing daylight"
            );
         s.previousTick = s.level.getGameTime();
         s.previousDay = s.level.getDayTime();
         double a = s.actor.position().distanceTo(s.previousPatient);
         double b = s.carrier.position().distanceTo(s.previousCourier);
         s.walked += a;
         s.courierWalked += b;
         s.previousPatient = s.actor.position();
         s.previousCourier = s.carrier.position();
         s.test.assertTrue(a <= 2.5 && b <= 2.5, "Both original citizens must walk the medical route without any post-release position writes");
         s.test
            .assertTrue(
               s.actor.isAlive()
                  && s.carrier.isAlive()
                  && s.patient.getEntity().orElse(null) == s.actor
                  && s.courier.getEntity().orElse(null) == s.carrier
                  && s.patient.getJob() == s.job
                  && s.courier.getJob() == s.courierJob
                  && s.patient.getWorkBuilding() == s.farmer,
               "The exact original Farmer, Courier and native jobs must survive the paid cure"
            );
         seedUnchanged(s);
         List<IRequest<?>> requests = requests(s);

         for (IRequest<?> request : requests) {
            if (request.getRequest() instanceof StackList list && list.getDescription().startsWith("Colony Autopilot early care / ")) {
               s.roots.add(request.getId());
               s.test
                  .assertTrue(
                     list.getCount() == 1
                        && list.getMinimumCount() == 1
                        && list.getStacks().size() == 1
                        && ((ItemStack)list.getStacks().getFirst()).is(Items.POTATO)
                        && request.getRequester().getLocation().getInDimensionLocation().equals(s.farmer.getID()),
                     "Only one distinct missing medical Potato may be purchased; the existing seeds are already paid"
                  );
            }
         }

         for (IRequest<?> request : requests) {
            if (request.getRequest() instanceof Delivery delivery
               && delivery.getStack().is(Items.POTATO)
               && delivery.getTarget().getInDimensionLocation().equals(s.farmer.getID())
               && !request.getId().equals(s.seedDelivery)) {
               s.test
                  .assertTrue(
                     delivery.getStack().getCount() == 1 && descendsFromCare(s, request),
                     "The extra Potato must have its own native one-item medical Delivery, separate from the completed seed allocation"
                  );
               s.route = true;
            }
         }

         if (count(s.courier.getInventory(), Items.POTATO) > 0) {
            s.test.assertTrue(count(s.courier.getInventory(), Items.POTATO) == 1, "The medical Courier may carry only the one newly purchased Potato");
            s.cargo = true;
         }

         int stored = count(s.farmer.getItemHandlerCap(), Items.POTATO);
         int personal = count(s.patient.getInventory(), Items.POTATO);
         if (stored == s.paidSeeds + 1) {
            s.arrival = true;
         }

         if (s.patient.getCitizenDiseaseHandler().isSick()) {
            s.test.assertTrue(stored >= s.paidSeeds && personal <= 1, "The sick worker cannot use any of its paid native seeds as personal medicine");
            if (personal == 1) {
               s.pickup = true;
               s.test
                  .assertTrue(
                     s.route && s.cargo && s.arrival && stored == s.paidSeeds,
                     "The patient may withdraw only the separately delivered surplus beyond all declared protected seeds"
                  );
            }
         }

         boolean sick = s.patient.getCitizenDiseaseHandler().isSick();
         Map<Item, Integer> totals = totals(s);
         s.test
            .assertTrue(
               totals.getOrDefault(Items.POTATO, 0) == s.paidSeeds + (sick ? 2 : 1) && totals.getOrDefault(Items.CARROT, 0) == (sick ? 1 : 0),
               "Only the unchanged native cure may consume one Potato and one Carrot from the finite declared total: " + totals
            );
         if (sick) {
            if (s.ticks % 400 == 0) {
               LogUtils.getLogger()
                  .info(
                     "[FARMER PAID CARE] tick={} state={} roots={} route={} cargo={} arrival={} pickup={} farmPotatoes={} personalPotatoes={} sourcePotatoes={}",
                     new Object[]{
                        s.ticks,
                        s.actor.getCitizenAI().getState(),
                        s.roots.size(),
                        s.route,
                        s.cargo,
                        s.arrival,
                        s.pickup,
                        stored,
                        personal,
                        count(s.source.getInventory(), Items.POTATO)
                     }
                  );
            }

            s.test.assertTrue(s.ticks < 16000, "The paid seed reserve did not permit a separate real native medical delivery and cure");
            s.test.runAfterDelay(1L, () -> watch(s));
         } else {
            s.test
               .assertTrue(
                  s.roots.size() == 1
                     && s.route
                     && s.cargo
                     && s.arrival
                     && s.pickup
                     && stored + personal == s.paidSeeds
                     && count(s.source.getInventory(), Items.POTATO) == 1
                     && s.walked > 6.0
                     && s.courierWalked > 20.0,
                  "The real extra medical route must cure the Farmer while all declared paid seeds and the one remaining Warehouse Potato survive"
               );
            LogUtils.getLogger()
               .info(
                  "[FARMER PAID CARE] PASS ticks={} patientWalk={} courierWalk={} seedRoot={} protectedSeedOrder nativeMedicalDelivery1 nativeCure1+1 WarehouseRemaining1",
                  new Object[]{s.ticks, s.walked, s.courierWalked, s.seed.getId()}
               );
            s.test.succeed();
         }
      } catch (Throwable error) {
         throw CookMenuCareGameTest.failure(error);
      }
   }

   static void seedUnchanged(FarmerPaidSeedCareGameTest.Scene s) {
      if (s.paidSeeds == 0) {
         s.test.assertTrue(s.seed.getState() == RequestState.IN_PROGRESS && s.seed.getDeliveries().isEmpty()
               && !s.seed.hasChildren() && s.colony.getRequestManager().getRequestForToken(s.seed.getId()) == s.seed,
               "The original unfilled planting request must remain open without any seed receipts: " + s.seed.getState());
         return;
      }
      Stack demand = (Stack)s.seed.getRequest();
      List<CompoundTag> outputs = s.seed.getDeliveries().stream().map(item -> (CompoundTag)item.saveOptional(s.level.registryAccess())).toList();
      s.test
         .assertTrue(
            s.colony.getRequestManager().getRequestForToken(s.seed.getId()) == s.seed
               && s.seed.getState() == RequestState.COMPLETED
               && !s.seed.hasParent()
               && !s.seed.hasChildren()
               && demand.getCount() == 64
               && demand.getMinimumCount() == 1
               && demand.matchDamage()
               && demand.matchNBT()
               && demand.canBeResolvedByBuilding()
               && ItemStack.isSameItemSameComponents(demand.getStack(), new ItemStack(Items.POTATO))
               && outputs.equals(s.paidSeedOutputs),
            "The original completed native seed request, quantity, flags and exact recorded payment must remain untouched"
         );
   }

   static Object context(FarmerPaidSeedCareGameTest.Scene s) throws Exception {
      return method(EarlyCitizenCare.class, "context", EntityCitizen.class).invoke(null, s.actor);
   }

   static void forceHut(FarmerPaidSeedCareGameTest.Scene s) {
      s.test
         .assertTrue(
            s.actor.getCitizenAI().checkTransition(new AITarget(s.actor.getCitizenAI().getState(), DiseaseState.GO_TO_HUT, 0)),
            "Stage the original native sick task only before medical release"
         );
   }

   static void setting(FarmerPaidSeedCareGameTest.Scene s, String key, String value) {
      s.test.assertTrue(ColonySettings.set(s.colony, ColonySettings.key(key), value, "GameTest", false) == null, "Cannot set Farmer care option " + key);
   }

   static int count(IItemHandler bag, Item item) {
      return CookMenuCareGameTest.count(bag, item);
   }

   static List<IRequest<?>> requests(FarmerPaidSeedCareGameTest.Scene s) {
      return List.copyOf(((IStandardRequestManager)s.colony.getRequestManager()).getRequestIdentitiesDataStore().getIdentities().values());
   }

   static Map<Item, Integer> totals(FarmerPaidSeedCareGameTest.Scene s) {
      HashMap<Item, Integer> result = new HashMap<>();
      Set<BlockPos> seen = new HashSet<>();

      for (IBuilding hut : s.colony.getServerBuildingManager().getBuildings().values()) {
         Set<BlockPos> positions = new HashSet<>(hut.getContainers());
         positions.add(hut.getID());

         for (BlockPos at : positions) {
            if (seen.add(at) && s.level.getBlockEntity(at) instanceof TileEntityRack rack) {
               add(result, rack.getInventory());
            }
         }
      }

      for (ICitizenData person : s.colony.getCitizenManager().getCitizens()) {
         add(result, person.getInventory());
      }

      return result;
   }

   private static void add(Map<Item, Integer> result, IItemHandler bag) {
      for (int slot = 0; slot < bag.getSlots(); slot++) {
         ItemStack item = bag.getStackInSlot(slot);
         if (!item.isEmpty()) {
            result.merge(item.getItem(), item.getCount(), Integer::sum);
         }
      }
   }

   private static boolean descendsFromCare(FarmerPaidSeedCareGameTest.Scene s, IRequest<?> request) {
      Set<IToken<?>> seen = new HashSet<>();

      for (int depth = 0; request != null && depth < 16; depth++) {
         if (!seen.add(request.getId())) {
            return false;
         }

         if (s.roots.contains(request.getId())) {
            return true;
         }

         request = request.hasParent() ? s.colony.getRequestManager().getRequestForToken(request.getParent()) : null;
      }

      return false;
   }

   private static IBuilding hut(GameTestHelper test, IColony colony, Block block, BlockPos at, String path) {
      return NativeStrategicGovernorGameTests.hut(test, colony, block, at, path, 1);
   }

   private static TileEntityRack rack(GameTestHelper test, IBuilding hut) {
      BlockPos min = hut.getID().offset(-4, -1, -4);
      BlockPos max = hut.getID().offset(4, 4, 4);
      hut.setCorners(min, max);
      ((AbstractTileEntityColonyBuilding)test.getLevel().getBlockEntity(hut.getID())).setSchematicCorners(min, max);
      BlockPos at = hut.getID().north(2);
      test.getLevel().setBlockAndUpdate(at, ModBlocks.blockRack.defaultBlockState());
      hut.registerBlockPosition(test.getLevel().getBlockState(at), at, test.getLevel());
      return (TileEntityRack)test.getLevel().getBlockEntity(at);
   }

   private static ICitizenData staff(GameTestHelper test, IColony colony, IBuilding hut, BlockPos at) {
      WorkerBuildingModule workers = (WorkerBuildingModule)hut.getModule(WorkerBuildingModule.class);
      workers.setHiringMode(HiringMode.AUTO);
      NativeStrategicGovernorGameTests.staff(test, colony, hut, workers, at);
      ICitizenData person = workers.getFirstCitizen();
      AbstractEntityCitizen actor = (AbstractEntityCitizen)person.getEntity().orElseThrow();
      person.setIsChild(false);
      person.setPaused(true);
      person.setJustAte(true);
      person.setSaturation(35.0);
      actor.setNoAi(false);
      actor.setPersistenceRequired();
      actor.setOnGround(true);
      return person;
   }

   static Method method(Class<?> type, String name, Class<?>... parameters) throws Exception {
      for (Class<?> current = type; current != null; current = current.getSuperclass()) {
         try {
            Method method = current.getDeclaredMethod(name, parameters);
            method.setAccessible(true);
            return method;
         } catch (NoSuchMethodException var5) {
         }
      }

      throw new NoSuchMethodException(type.getName() + "." + name);
   }

   static final class Scene {
      int paidSeeds;
      final GameTestHelper test;
      final ServerLevel level;
      final Colony colony;
      final FakePlayer owner;
      IBuilding warehouse;
      BuildingFarmer farmer;
      TileEntityRack source;
      TileEntityRack rack;
      FarmField field;
      ICitizenData patient;
      ICitizenData courier;
      EntityCitizen actor;
      EntityCitizen carrier;
      JobFarmer job;
      JobDeliveryman courierJob;
      IRequest<?> seed;
      IToken<?> seedDelivery;
      List<CompoundTag> paidSeedOutputs;
      final Set<IToken<?>> roots = new HashSet<>();
      boolean route;
      boolean cargo;
      boolean arrival;
      boolean pickup;
      int ticks;
      long previousTick;
      long previousDay;
      Vec3 previousPatient;
      Vec3 previousCourier;
      double walked;
      double courierWalked;

      Scene(GameTestHelper test, Colony colony, FakePlayer owner) {
         this.test = test;
         this.level = test.getLevel();
         this.colony = colony;
         this.owner = owner;
      }
   }
}
