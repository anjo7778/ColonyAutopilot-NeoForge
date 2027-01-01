package fixture;

import com.backwards.colonyautopilot.ColonySettings;
import com.backwards.colonyautopilot.EarlyCitizenCare;
import com.backwards.colonyautopilot.CourierMealCustody.NativeJob;
import com.ldtteam.structurize.storage.StructurePacks;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.buildings.HiringMode;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.requestsystem.request.IRequest;
import com.minecolonies.api.colony.requestsystem.request.RequestState;
import com.minecolonies.api.colony.requestsystem.requestable.IDeliverable;
import com.minecolonies.api.colony.requestsystem.requestable.deliveryman.Delivery;
import com.minecolonies.api.colony.requestsystem.requestable.deliveryman.Pickup;
import com.minecolonies.api.colony.requestsystem.token.IToken;
import com.minecolonies.api.entity.ai.statemachine.AITarget;
import com.minecolonies.api.entity.ai.statemachine.states.AIWorkerState;
import com.minecolonies.api.entity.citizen.AbstractEntityCitizen;
import com.minecolonies.api.tileentities.AbstractTileEntityColonyBuilding;
import com.minecolonies.core.blocks.BlockScarecrow;
import com.minecolonies.core.colony.Colony;
import com.minecolonies.core.colony.buildingextensions.FarmField;
import com.minecolonies.core.colony.buildingextensions.FarmField.Stage;
import com.minecolonies.core.colony.buildings.modules.BuildingModules;
import com.minecolonies.core.colony.buildings.modules.CourierAssignmentModule;
import com.minecolonies.core.colony.buildings.modules.FurnaceUserModule;
import com.minecolonies.core.colony.buildings.modules.LivingBuildingModule;
import com.minecolonies.core.colony.buildings.modules.RestaurantMenuModule;
import com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule;
import com.minecolonies.core.colony.buildings.modules.settings.BoolSetting;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingCook;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingFarmer;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingTownHall;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingFarmer.FarmerFieldsModule;
import com.minecolonies.core.colony.jobs.JobDeliveryman;
import com.minecolonies.core.colony.jobs.JobFarmer;
import com.minecolonies.core.colony.requestsystem.management.IStandardRequestManager;
import com.minecolonies.core.entity.ai.workers.production.agriculture.EntityAIWorkFarmer;
import com.minecolonies.core.tileentities.TileEntityRack;
import com.mojang.authlib.GameProfile;
import com.mojang.logging.LogUtils;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Direction.Plane;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestInfo;
import net.minecraft.gametest.framework.GameTestListener;
import net.minecraft.gametest.framework.GameTestRunner;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameRules.BooleanValue;
import net.minecraft.world.level.GameRules.IntegerValue;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FarmBlock;
import net.minecraft.world.level.block.FurnaceBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.entity.FurnaceBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.ItemHandlerHelper;

@GameTestHolder("colonyautopilot_farmer_dump_food")
@PrefixGameTestTemplate(false)
public final class NativeFarmerDumpFoodGameTest {
   @GameTest(template = "colony", batch = "farmer_pending_dump_native_food", timeoutTicks = 24000)
   public static void nativePendingFarmReturnKeepsBothSeedReservesAndPaysForCookedFood(GameTestHelper test) {
      open(test, 0, false);
   }

   @GameTest(template = "colony", batch = "hungry_farmer_real_kitchen", timeoutTicks = 2600)
   public static void hungryFarmerCanOfferOnlyTheNearbyPaidSurplus(GameTestHelper test) {
      open(test, 0, true);
   }

   private static void open(GameTestHelper test, int polls, boolean kitchen) {
      ServerLevel level = test.getLevel();
      BlockPos center = test.absolutePos(new BlockPos(kitchen ? 170512 : 170000, 80, 16));
      ArrayList<ChunkPos> tickets = new ArrayList<>();
      boolean active = true;

      for (int x = center.getX() - 48 >> 4; x <= center.getX() + 48 >> 4; x++) {
         for (int z = center.getZ() - 48 >> 4; z <= center.getZ() + 48 >> 4; z++) {
            level.getChunk(x, z);
            level.setChunkForced(x, z, true);
            tickets.add(new ChunkPos(x, z));
            active &= level.isPositionEntityTicking(new BlockPos(x * 16 + 8, center.getY(), z * 16 + 8));
         }
      }

      if (active && StructurePacks.getStructurePack("Caledonia") != null) {
         try {
            scene(test, center, tickets, kitchen);
         } catch (Throwable failure) {
            throw failed(failure);
         }
      } else {
         test.assertTrue(polls < 160, "Declared native Farm/Cook chunks and Caledonia pack must become active");
         test.runAfterDelay(5L, () -> open(test, polls + 1, kitchen));
      }
   }

   private static void scene(GameTestHelper test, BlockPos center, List<ChunkPos> tickets, boolean kitchen) throws Exception {
      ServerLevel level = test.getLevel();
      FakePlayer owner = FakePlayerFactory.get(level, new GameProfile(UUID.randomUUID(), "NativeFarmDump"));
      owner.setPos(Vec3.atBottomCenterOf(center));
      owner.setInvulnerable(true);
      level.addNewPlayer(owner);
      Colony colony = (Colony)IColonyManager.getInstance().createColony(level, center, owner, "Finite native harvest return", "Caledonia");
      test.assertTrue(colony != null, "The isolated native Farm/Cook colony must register");
      boolean daylight = level.getGameRules().getBoolean(GameRules.RULE_DAYLIGHT);
      int random = level.getGameRules().getInt(GameRules.RULE_RANDOMTICKING);
      AtomicBoolean closed = new AtomicBoolean();
      final Runnable close = () -> {
         if (closed.compareAndSet(false, true)) {
            try {
               IColonyManager.getInstance().deleteColonyByWorld(colony.getID(), false, level);
            } finally {
               owner.discard();
               tickets.forEach(chunk -> level.setChunkForced(chunk.x, chunk.z, false));
               ((BooleanValue)level.getGameRules().getRule(GameRules.RULE_DAYLIGHT)).set(daylight, level.getServer());
               ((IntegerValue)level.getGameRules().getRule(GameRules.RULE_RANDOMTICKING)).set(random, level.getServer());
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

         for (BlockPos at : BlockPos.betweenClosed(center.offset(-40, 0, -40), center.offset(40, 5, 40))) {
            level.setBlock(at, Blocks.AIR.defaultBlockState(), 2);
         }

         ((BooleanValue)level.getGameRules().getRule(GameRules.RULE_DAYLIGHT)).set(false, level.getServer());
         level.setDayTime(2400L);
         ((IntegerValue)level.getGameRules().getRule(GameRules.RULE_RANDOMTICKING)).set(0, level.getServer());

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

         for (String key : List.of("strategy.allowPlacement", "strategy.allowUpgrades", "strategy.allowHousing", "strategy.allowEmployment")) {
            setting(test, colony, key, "false");
         }

         hut(test, colony, ModBlocks.blockHutTownHall, center.north(16), "fundamentals/townhall");
         BoolSetting moveIn = (BoolSetting)colony.getSettings().getSetting(BuildingTownHall.MOVE_IN);
         if (moveIn.getValue()) {
            moveIn.trigger();
         }

         NativeFarmerDumpFoodGameTest.Scene s = new NativeFarmerDumpFoodGameTest.Scene(test, colony, owner);
         s.warehouse = hut(test, colony, ModBlocks.blockHutWareHouse, center.west(16), "craftsmanship/storage/warehouse");
         rack(test, s.warehouse);
         s.farm = (BuildingFarmer)hut(test, colony, ModBlocks.blockHutFarmer, center.east(16), "agriculture/horticulture/farmer");
         rack(test, s.farm);
         IBuilding courierHut = hut(test, colony, ModBlocks.blockHutDeliveryman, center.south(12), "craftsmanship/storage/deliveryman");
         s.cook = (BuildingCook)hut(test, colony, ModBlocks.blockHutCook, center.west(16).south(20), "fundamentals/cook");
         rack(test, s.cook);
         IBuilding home = hut(test, colony, ModBlocks.blockHutHome, center.east(8).south(20), "fundamentals/residence");
         BlockPos fieldPos = center.east(24).south(12);
         s.farmer = staff(test, colony, s.farm, fieldPos.east());
         s.courier = staff(test, colony, courierHut, courierHut.getID().north());
         s.chef = staff(test, colony, s.cook, s.cook.getID().south());
         test.assertTrue(
            ((CourierAssignmentModule)s.warehouse.getModule(CourierAssignmentModule.class)).assignCitizen(s.courier),
            "The native Courier must belong to its actual Warehouse"
         );
         s.diner = colony.getCitizenManager().createAndRegisterCivilianData();
         colony.getCitizenManager().spawnOrCreateCivilian(s.diner, level, List.of(home.getID().south()), true);
         test.assertTrue(
            s.diner.getEntity().isPresent() && ((LivingBuildingModule)home.getModule(LivingBuildingModule.class)).assignCitizen(s.diner),
            "The actual hungry adult must own its native Residence"
         );
         s.diner.setSaturation(1.0);
         s.diner.setPaused(true);
         ((AbstractEntityCitizen)s.diner.getEntity().orElseThrow()).setNoAi(true);
         ((AbstractEntityCitizen)s.diner.getEntity().orElseThrow()).setPersistenceRequired();
         stock(test, s.farmer.getInventory(), new ItemStack(Items.POTATO, 156));
         stock(test, s.farmer.getInventory(), new ItemStack(Items.STONE_HOE));
         stock(test, s.chef.getInventory(), new ItemStack(Items.COAL, 8));

         for (BlockPos soil : BlockPos.betweenClosed(fieldPos.offset(-1, -1, -1), fieldPos.offset(1, -1, 1))) {
            level.setBlockAndUpdate(soil, (BlockState)Blocks.FARMLAND.defaultBlockState().setValue(FarmBlock.MOISTURE, 7));
         }

         level.setBlockAndUpdate(fieldPos.below(), Blocks.DIRT.defaultBlockState());
         BlockState marker = ModBlocks.blockScarecrow.defaultBlockState();
         level.setBlockAndUpdate(fieldPos, marker);
         level.setBlockAndUpdate(fieldPos.above(), (BlockState)marker.setValue(BlockScarecrow.HALF, DoubleBlockHalf.UPPER));
         s.field = FarmField.create(fieldPos, level);

         for (Direction direction : Plane.HORIZONTAL) {
            s.field.setRadius(direction, 1);
         }

         s.field.setSeed(new ItemStack(Items.POTATO));
         s.field.setFieldStage(Stage.PLANTED);
         colony.getServerBuildingManager().addBuildingExtension(s.field);
         test.assertTrue(
            ((FarmerFieldsModule)s.farm.getModule(BuildingModules.FARMER_FIELDS)).assignExtension(s.field),
            "The native Farmer must own its declared post-harvest field"
         );
         BlockPos furnacePos = s.cook.getID().east(2);
         level.setBlockAndUpdate(furnacePos, Blocks.FURNACE.defaultBlockState());
         ((FurnaceUserModule)s.cook.getModule(BuildingModules.FURNACE)).onBlockPlacedInBuilding(level.getBlockState(furnacePos), furnacePos, level);
         s.furnace = (FurnaceBlockEntity)level.getBlockEntity(furnacePos);
         BlockPos seat = s.cook.getID().south(3);
         level.setBlockAndUpdate(seat, (BlockState)Blocks.OAK_STAIRS.defaultBlockState().setValue(StairBlock.FACING, Direction.NORTH));
         ((AbstractTileEntityColonyBuilding)level.getBlockEntity(s.cook.getID())).setPositionedTags(Map.of(new BlockPos(0, 0, 3), List.of("sit")));
         test.assertTrue(s.cook.getLocationsFromTag("sit").contains(seat), "The native Restaurant must expose its real reachable dining seat");
         ((RestaurantMenuModule)s.cook.getModule(BuildingModules.RESTAURANT_MENU)).addMenuItem(new ItemStack(Items.BAKED_POTATO));
         test.assertTrue(
            potatoes(s) == 156
               && count(s.diner.getInventory(), Items.BAKED_POTATO) == 0
               && count(s.farm.getItemHandlerCap(), Items.POTATO) == 0
               && count(s.warehouse.getItemHandlerCap(), Items.POTATO) == 0,
            "Declare only Farmer156 raw Potatoes, native seeds/field ownership and finite Coal8; no baked output exists before release"
         );
         colony.getPackageManager().getCloseSubscribers().add(owner);
         test.runAfterDelay(5L, () -> {
            if (kitchen) { checkKitchen(s); } else { release(s); }
         });
      } catch (Throwable error) {
         close.run();
         throw failed(error);
      }
   }

   // Component test with declared finite harvest. The separate native
   // production test still observes an unassisted complete delivery.
   private static void checkKitchen(Scene s) {
      var farmer = (com.minecolonies.core.entity.citizen.EntityCitizen)s.farmer.getEntity().orElseThrow();
      var job = (JobFarmer)s.farmer.getJob();
      s.farmer.setPaused(false);
      s.chef.setPaused(false);
      s.diner.setPaused(false);
      job.createAI();
      job.incrementActionsDone();
      s.farmer.setSaturation(1.5);
      var farmRack = (TileEntityRack)s.level.getBlockEntity(s.farm.getID().north(2));
      int remaining = 64;
      for (int slot = 0; slot < s.farmer.getInventory().getSlots() && remaining > 0; slot++) {
         if (s.farmer.getInventory().getStackInSlot(slot).is(Items.POTATO)) {
            var moved = s.farmer.getInventory().extractItem(slot, remaining, false);
            remaining -= moved.getCount();
            stock(s.test, farmRack.getInventory(), moved);
         }
      }
      s.test.assertTrue(remaining == 0 && potatoes(s) == 156, "Separate the farm reserve from the finite harvest");
      com.backwards.colonyautopilot.NativeDiningRations.offerHarvest(farmer);
      s.test.assertTrue(count(s.farmer.getInventory(), Items.POTATO) == 92, "No remote transfer from a field");
      farmer.setPos(Vec3.atBottomCenterOf(s.cook.getID().north()));
      s.farmer.setPaused(true);
      com.backwards.colonyautopilot.NativeDiningRations.offerHarvest(farmer);
      s.test.assertTrue(count(s.farmer.getInventory(), Items.POTATO) == 92, "A paused courier or farmer cannot donate stock");
      s.farmer.setPaused(false);
      com.backwards.colonyautopilot.NativeDiningRations.offerHarvest(farmer);
      com.backwards.colonyautopilot.NativeDiningRations.offerHarvest(farmer);
      s.test.assertTrue(count(s.farmer.getInventory(), Items.POTATO) == 64 && count(s.farm.getItemHandlerCap(), Items.POTATO) == 64
            && count(s.cook.getItemHandlerCap(), Items.POTATO) == 28 && potatoes(s) == 156
            && s.farmer.getSaturation() == 1.5 && count(s.cook.getItemHandlerCap(), Items.BAKED_POTATO) == 0,
         "Preserve both seed stacks and transfer exactly 28 raw potatoes once without feeding anyone. Farmer="
            + count(s.farmer.getInventory(), Items.POTATO) + " restaurant=" + count(s.cook.getItemHandlerCap(), Items.POTATO));
      s.test.succeed();
   }

   private static void release(NativeFarmerDumpFoodGameTest.Scene s) {
      try {
         for (ICitizenData person : List.of(s.farmer, s.courier, s.chef, s.diner)) {
            person.setPaused(false);
         }

         JobFarmer job = (JobFarmer)s.farmer.getJob();
         job.createAI();
         s.ai = (EntityAIWorkFarmer)job.getWorkerAI();
         FarmerFieldsModule fields = (FarmerFieldsModule)s.farm.getModule(BuildingModules.FARMER_FIELDS);
         s.test.assertTrue(fields.getBuildingExtensionToWorkOn() == s.field, "The initial native field controller must select the declared field");
         s.farm.setWorkingOffset(new BlockPos(1, 0, 0));
         s.farm.setCell((Integer)method(EntityAIWorkFarmer.class, "getLargestCell", FarmField.class).invoke(s.ai, s.field) - 1);
         s.test
            .assertTrue(
               s.ai.getStateAI().checkTransition(new AITarget(s.ai.getState(), AIWorkerState.FARMER_HARVEST, 0)), "Declare the final native harvest scan state"
            );
         Method finish = method(EntityAIWorkFarmer.class, "workAtField");
         Field pending = EntityAIWorkFarmer.class.getDeclaredField("shouldDumpInventory");
         pending.setAccessible(true);

         for (int attempt = 0; attempt < 8 && !pending.getBoolean(s.ai); attempt++) {
            finish.invoke(s.ai);
         }

         s.test.assertTrue(pending.getBoolean(s.ai), "The actual native final field pass must establish pending dump without directly setting its flag");
         fields.resetCurrentExtension();
         s.test.assertTrue(fields.getBuildingExtensionToWorkOn() == null, "The actual native field controller must have no field left for today");
         s.test
            .assertTrue(
               s.ai.getStateAI().checkTransition(new AITarget(s.ai.getState(), AIWorkerState.IDLE, 0)) && !s.ai.canGoIdle(),
               "A real pending native surplus return must survive the outer work-to-idle decision"
            );
         s.reserve = EarlyCitizenCare.nativeRemedyReserve(s.colony, new ItemStack(Items.POTATO));
         s.test
            .assertTrue(
               s.reserve == 4 && potatoes(s) == 156, "All four covered native adults retain a real medical allocation before ordinary new Warehouse claims"
            );
         NativeCookObservation.reset(s.colony);

         for (ICitizenData person : List.of(s.farmer, s.courier, s.chef, s.diner)) {
            AbstractEntityCitizen actor = (AbstractEntityCitizen)person.getEntity().orElseThrow();
            actor.setNoAi(false);
            s.previous.put(person.getId(), new NativeFarmerDumpFoodGameTest.Movement(actor, actor.position(), actor.getDeltaMovement()));
            s.walked.put(person.getId(), 0.0);
         }

         s.previousSaturation = s.diner.getSaturation();
         s.previousDinerFood = count(s.diner.getInventory(), Items.BAKED_POTATO);
         LogUtils.getLogger()
            .info(
               "[NATIVE FARM DUMP FOOD] RELEASE declared post-harvest bag156, native pending field pass, bagkeep64, hutkeep64, medicalreserve{}, Coal8, no baked food",
               s.reserve
            );
         s.test.runAfterDelay(1L, () -> watch(s));
      } catch (Throwable error) {
         throw failed(error);
      }
   }

   private static void watch(NativeFarmerDumpFoodGameTest.Scene s) {
      try {
         s.ticks++;
         s.colony.getPackageManager().getCloseSubscribers().add(s.owner);

         for (ICitizenData person : List.of(s.farmer, s.courier, s.chef, s.diner)) {
            AbstractEntityCitizen actor = (AbstractEntityCitizen)person.getEntity().orElseThrow();
            NativeFarmerDumpFoodGameTest.Movement before = s.previous
               .put(person.getId(), new NativeFarmerDumpFoodGameTest.Movement(actor, actor.position(), actor.getDeltaMovement()));
            double step = actor.position().distanceTo(before.position());
            boolean nativeSeat = NativeSeatingObservation.consumeMount(actor, before.position(), before.velocity(), s.level.getGameTime());
            if (!nativeSeat) {
               s.walked.merge(person.getId(), step, Double::sum);
            }

            s.test
               .assertTrue(
                  actor == before.actor() && actor.isAlive() && (step <= 2.5 || nativeSeat),
                  "Native harvest-return actors must keep their identities and walk; only the exact observed native seat mount is exempt"
               );
         }

         s.test
            .assertTrue(
               s.farmer.getWorkBuilding() == s.farm
                  && s.chef.getWorkBuilding() == s.cook
                  && s.farmer.getJob() instanceof JobFarmer
                  && s.courier.getJob() instanceof JobDeliveryman,
               "The original native jobs and destinations must remain assigned"
            );
         if (s.ai.getState() == AIWorkerState.INVENTORY_FULL) {
            s.dumping = true;
         }

         int bag = count(s.farmer.getInventory(), Items.POTATO);
         int farm = count(s.farm.getItemHandlerCap(), Items.POTATO);
         if (bag == 64 && farm == 92) {
            s.test
               .assertTrue(s.dumping && s.walked.get(s.farmer.getId()) > 8.0, "The native dump must physically walk the observed surplus back to its own Farm");
            s.dumped = true;
         }

         s.test.assertTrue(bag >= 64 && (!s.dumped || farm >= 64), "Neither native64-item Farmer or hut seed reserve may be spent by food delivery");
         List<IRequest<?>> requests = List.copyOf(
            ((IStandardRequestManager)s.colony.getRequestManager()).getRequestIdentitiesDataStore().getIdentities().values()
         );

         for (IRequest<?> request : requests) {
            BlockPos location = request.getRequester().getLocation().getInDimensionLocation();
            if (request.getRequest() instanceof Pickup && location.equals(s.farm.getID())) {
               s.pickup = request.getId();
            }

            if (!request.hasParent()
               && request.getRequest() instanceof IDeliverable demand
               && demand.matches(new ItemStack(Items.POTATO))
               && location.equals(s.cook.getID())) {
               if (s.cookRoot == null) {
                  s.cookRoot = request.getId();
                  s.cookRootRequest = request;
               }

               if (s.cookRoot.equals(request.getId())) {
                  s.test.assertTrue(s.cookRootRequest == request, "Keep the original native raw-food request object while it exists");
               }
            }
         }

         int carried = count(s.courier.getInventory(), Items.POTATO);
         if (!s.pickupCargo && carried == 28 && farm == 64) {
            IRequest<?> request = s.pickup == null ? null : s.colony.getRequestManager().getRequestForToken(s.pickup);
            s.test
               .assertTrue(
                  s.dumped
                     && request != null
                     && request.getState() == RequestState.IN_PROGRESS
                     && ((JobDeliveryman)s.courier.getJob()).getTaskQueue().contains(s.pickup),
                  "The28 exported seeds must be real native Pickup cargo after both64 keeps"
               );
            s.pickupCargo = true;
         }

         if (count(s.warehouse.getItemHandlerCap(), Items.POTATO) == 28) {
            s.test.assertTrue(s.pickupCargo, "Real native Pickup cargo must return before Warehouse stock appears");
            s.warehouseArrival = true;
         }

         for (IRequest<?> request : requests) {
            if (request.getRequest() instanceof Delivery delivery
               && delivery.getStack().is(Items.POTATO)
               && delivery.getTarget().getInDimensionLocation().equals(s.cook.getID())) {
               s.test
                  .assertTrue(
                     s.warehouseArrival && s.cookRoot != null && delivery.getStack().getCount() == 28 - s.reserve,
                     "The native Cook route may spend only actual returned28 minus the resident medical reserve"
                  );
               if (s.cookDelivery == null) {
                  IRequest<?> ancestor = request;

                  for (int depth = 0; ancestor != null && ancestor.hasParent() && depth < 8; depth++) {
                     ancestor = s.colony.getRequestManager().getRequestForToken(ancestor.getParent());
                  }

                  s.test
                     .assertTrue(
                        ancestor == s.cookRootRequest && !ancestor.hasParent(), "The funded native Delivery must descend from the original Cook request"
                     );
                  s.cookDelivery = request.getId();
                  s.cookDeliveryRequest = request;
               }

               s.test
                  .assertTrue(
                     s.cookDelivery.equals(request.getId()) && s.cookDeliveryRequest == request,
                     "The actual paid Cook delivery must keep its original native identity"
                  );
            }
         }

         if (s.cookDelivery != null
            && carried == 28 - s.reserve
            && ((NativeJob)s.courier.getJob()).colonyautopilot$mealCustody().ongoing().contains(s.cookDelivery)) {
            s.cookCargo = true;
         }

         if (count(s.cook.getItemHandlerCap(), Items.POTATO) > 0) {
            s.test.assertTrue(s.cookCargo, "Cook raw stock must arrive under its actual paid Courier receipt");
            s.cookArrival = true;
         }

         if (s.furnace.getItem(0).is(Items.POTATO) && (Boolean)s.level.getBlockState(s.furnace.getBlockPos()).getValue(FurnaceBlock.LIT)) {
            s.test.assertTrue(s.cookArrival, "Native furnace input must trace to delivered Farm output");
            s.furnaceInput = true;
         }

         if (s.furnace.getItem(2).is(Items.BAKED_POTATO)) {
            s.test.assertTrue(s.furnaceInput, "Baked output must follow real raw input and fuel burning");
            s.furnaceOutput = true;
         }

         NativeCookObservation.Tally tally = NativeCookObservation.tally(s.colony);
         s.test.assertTrue(tally.invalid() == 0L, "Native Cook serving must preserve exact physical transfer evidence");
         int dinerFood = count(s.diner.getInventory(), Items.BAKED_POTATO);
         double saturation = s.diner.getSaturation();
         if (dinerFood > 0) {
            s.test.assertTrue(s.furnaceOutput && tally.transferred() > 0L, "The hungry diner must receive actual native Cook-served furnace output");
            s.served = true;
         }

         if (dinerFood < s.previousDinerFood) {
            s.test.assertTrue(s.served && saturation > s.previousSaturation, "A diner debit must be a real native meal with a food increase");
            s.consumed = s.consumed + (s.previousDinerFood - dinerFood);
         }

         s.previousDinerFood = dinerFood;
         s.previousSaturation = saturation;
         s.test
            .assertTrue(
               count(s.diner.getInventory(), Items.POTATO) == 0 && potatoes(s) == 156 - s.consumed,
               "Declared raw Potatoes plus native baked output are conserved until actual diner consumption: total=" + potatoes(s) + " eaten=" + s.consumed
            );
         if (s.consumed <= 0) {
            if (s.ticks % 500 == 0) {
               LogUtils.getLogger()
                  .info(
                     "[NATIVE FARM DUMP FOOD] tick={} ai={} dumping={} dumped={} farmer={} farm={} courier={} warehouse={} cook={} furnace={}/{}/{} served={} diner={} saturation={} pickup={} root={}",
                     new Object[]{
                        s.ticks,
                        s.ai.getState(),
                        s.dumping,
                        s.dumped,
                        bag,
                        farm,
                        carried,
                        count(s.warehouse.getItemHandlerCap(), Items.POTATO),
                        count(s.cook.getItemHandlerCap(), Items.POTATO),
                        s.furnace.getItem(0),
                        s.furnace.getItem(1),
                        s.furnace.getItem(2),
                        tally,
                        dinerFood,
                        saturation,
                        s.pickup,
                        s.cookRoot
                     }
                  );
            }

            s.test.assertTrue(s.ticks < 22000, "Native Farmer surplus did not complete its paid Cook/diner route");
            s.test.runAfterDelay(1L, () -> watch(s));
         } else {
            s.test
               .assertTrue(
                  s.dumped
                     && s.pickupCargo
                     && s.warehouseArrival
                     && s.cookCargo
                     && s.cookArrival
                     && s.furnaceInput
                     && s.furnaceOutput
                     && s.served
                     && bag == 64
                     && farm == 64
                     && count(s.warehouse.getItemHandlerCap(), Items.POTATO) == s.reserve
                     && count(s.chef.getInventory(), Items.COAL) < 8
                     && s.walked.get(s.courier.getId()) > 16.0
                     && s.walked.get(s.diner.getId()) > 12.0,
                  "The full native pending-return, pickup, medicine-aware delivery, fuel-paid cooking and hungry-diner chain must finish"
               );
            LogUtils.getLogger()
               .info(
                  "[NATIVE FARM DUMP FOOD] PASS declared156 -> nativeFarmer64 + Farm64 + Warehousemedicine{} + Cookpaid{} -> nativefurnace -> served{} -> eaten{}; ticks={} walked={}",
                  new Object[]{s.reserve, 28 - s.reserve, tally.transferred(), s.consumed, s.ticks, s.walked}
               );
            s.test.succeed();
         }
      } catch (Throwable error) {
         throw failed(error);
      }
   }

   private static int potatoes(NativeFarmerDumpFoodGameTest.Scene s) {
      int total = 0;
      Set<BlockPos> seen = new HashSet<>();

      for (IBuilding building : s.colony.getServerBuildingManager().getBuildings().values()) {
         HashSet<BlockPos> positions = new HashSet<>(building.getContainers());
         positions.add(building.getID());

         for (BlockPos at : positions) {
            if (seen.add(at) && s.level.getBlockEntity(at) instanceof TileEntityRack rack) {
               total += count(rack.getInventory(), Items.POTATO) + count(rack.getInventory(), Items.BAKED_POTATO);
            }
         }
      }

      for (ICitizenData person : s.colony.getCitizenManager().getCitizens()) {
         total += count(person.getInventory(), Items.POTATO) + count(person.getInventory(), Items.BAKED_POTATO);
      }

      if (s.furnace != null) {
         for (int slot = 0; slot < s.furnace.getContainerSize(); slot++) {
            if (s.furnace.getItem(slot).is(Items.POTATO) || s.furnace.getItem(slot).is(Items.BAKED_POTATO)) {
               total += s.furnace.getItem(slot).getCount();
            }
         }
      }

      return total;
   }

   private static IBuilding hut(GameTestHelper test, IColony colony, Block block, BlockPos at, String path) {
      return NativeStrategicGovernorGameTests.hut(test, colony, block, at, path, 1);
   }

   private static void rack(GameTestHelper test, IBuilding hut) {
      BlockPos min = hut.getID().offset(-5, -1, -5);
      BlockPos max = hut.getID().offset(5, 4, 5);
      hut.setCorners(min, max);
      ((AbstractTileEntityColonyBuilding)test.getLevel().getBlockEntity(hut.getID())).setSchematicCorners(min, max);
      BlockPos pos = hut.getID().north(2);
      test.getLevel().setBlockAndUpdate(pos, ModBlocks.blockRack.defaultBlockState());
      hut.registerBlockPosition(test.getLevel().getBlockState(pos), pos, test.getLevel());
   }

   private static ICitizenData staff(GameTestHelper test, IColony colony, IBuilding hut, BlockPos at) {
      WorkerBuildingModule module = (WorkerBuildingModule)hut.getModule(WorkerBuildingModule.class);
      module.setHiringMode(HiringMode.AUTO);
      NativeStrategicGovernorGameTests.staff(test, colony, hut, module, at);
      ICitizenData person = module.getFirstCitizen();
      person.setPaused(true);
      person.setSaturation(35.0);
      AbstractEntityCitizen actor = (AbstractEntityCitizen)person.getEntity().orElseThrow();
      actor.setNoAi(true);
      actor.setPersistenceRequired();
      actor.setPos(Vec3.atBottomCenterOf(at));
      actor.setOnGround(true);
      return person;
   }

   private static int count(IItemHandler inventory, Item item) {
      int sum = 0;

      for (int slot = 0; slot < inventory.getSlots(); slot++) {
         if (inventory.getStackInSlot(slot).is(item)) {
            sum += inventory.getStackInSlot(slot).getCount();
         }
      }

      return sum;
   }

   private static void stock(GameTestHelper test, IItemHandler inventory, ItemStack stack) {
      test.assertTrue(ItemHandlerHelper.insertItemStacked(inventory, stack, false).isEmpty(), "Declared finite native fixture stock must fit");
   }

   private static void setting(GameTestHelper test, IColony colony, String key, String value) {
      test.assertTrue(ColonySettings.set(colony, ColonySettings.key(key), value, "Native Farm food fixture", false) == null, "Cannot configure " + key);
   }

   private static Method method(Class<?> type, String name, Class<?>... parameters) throws Exception {
      Method method = type.getDeclaredMethod(name, parameters);
      method.setAccessible(true);
      return method;
   }

   private static RuntimeException failed(Throwable error) {
      if (error instanceof InvocationTargetException wrapped && wrapped.getCause() != null) {
         return failed(wrapped.getCause());
      } else {
         LogUtils.getLogger().error("Native Farm dump/food regression failed", error);
         return error instanceof RuntimeException runtime ? runtime : new IllegalStateException(error);
      }
   }

   private record Movement(AbstractEntityCitizen actor, Vec3 position, Vec3 velocity) {
   }

   private static final class Scene {
      final GameTestHelper test;
      final ServerLevel level;
      final Colony colony;
      final FakePlayer owner;
      IBuilding warehouse;
      BuildingFarmer farm;
      BuildingCook cook;
      FarmField field;
      FurnaceBlockEntity furnace;
      ICitizenData farmer;
      ICitizenData courier;
      ICitizenData chef;
      ICitizenData diner;
      EntityAIWorkFarmer ai;
      int reserve;
      int ticks;
      int consumed;
      boolean dumping;
      boolean dumped;
      boolean pickupCargo;
      boolean warehouseArrival;
      boolean cookCargo;
      boolean cookArrival;
      boolean furnaceInput;
      boolean furnaceOutput;
      boolean served;
      IToken<?> pickup;
      IToken<?> cookRoot;
      IToken<?> cookDelivery;
      IRequest<?> cookRootRequest;
      IRequest<?> cookDeliveryRequest;
      final Map<Integer, NativeFarmerDumpFoodGameTest.Movement> previous = new HashMap<>();
      final Map<Integer, Double> walked = new HashMap<>();
      int previousDinerFood;
      double previousSaturation;

      Scene(GameTestHelper test, Colony colony, FakePlayer owner) {
         this.test = test;
         this.level = test.getLevel();
         this.colony = colony;
         this.owner = owner;
      }
   }
}
