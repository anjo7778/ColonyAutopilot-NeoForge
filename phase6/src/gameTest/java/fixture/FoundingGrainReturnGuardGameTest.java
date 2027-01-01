package fixture;

import com.backwards.colonyautopilot.ColonySettings;
import com.backwards.colonyautopilot.FoundingFood;
import com.ldtteam.structurize.storage.StructurePacks;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.jobs.IJob;
import com.minecolonies.api.colony.requestsystem.manager.IRequestManager;
import com.minecolonies.api.colony.requestsystem.request.IRequest;
import com.minecolonies.api.colony.requestsystem.request.RequestState;
import com.minecolonies.api.colony.requestsystem.requestable.crafting.PublicCrafting;
import com.minecolonies.api.colony.requestsystem.requestable.deliveryman.Delivery;
import com.minecolonies.api.colony.requestsystem.resolver.IRequestResolver;
import com.minecolonies.api.colony.requestsystem.token.IToken;
import com.minecolonies.api.colony.workorders.WorkOrderType;
import com.minecolonies.api.entity.ai.statemachine.AITarget;
import com.minecolonies.api.entity.ai.statemachine.states.CitizenAIState;
import com.minecolonies.api.entity.ai.statemachine.states.IState;
import com.minecolonies.api.entity.ai.statemachine.tickratestatemachine.ITickRateStateMachine;
import com.minecolonies.api.entity.citizen.AbstractEntityCitizen;
import com.minecolonies.api.inventory.InventoryCitizen;
import com.minecolonies.api.util.constant.TypeConstants;
import com.minecolonies.core.colony.Colony;
import com.minecolonies.core.colony.buildings.modules.BuildingModules;
import com.minecolonies.core.colony.buildings.modules.BuildingResourcesModule;
import com.minecolonies.core.colony.buildings.modules.CraftingWorkerBuildingModule;
import com.minecolonies.core.colony.buildings.modules.LumberjackAssignmentModule;
import com.minecolonies.core.colony.buildings.modules.MinimumStockModule;
import com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule;
import com.minecolonies.core.colony.buildings.modules.settings.BoolSetting;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingBuilder;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingTownHall;
import com.minecolonies.core.colony.requestsystem.resolvers.PublicWorkerCraftingProductionResolver;
import com.minecolonies.core.colony.workorders.WorkOrderBuilding;
import com.minecolonies.core.entity.ai.minimal.EntityAISleep.SleepState;
import com.minecolonies.core.entity.ai.workers.CitizenAI;
import com.minecolonies.core.entity.ai.workers.service.EntityAIWorkDeliveryman;
import com.minecolonies.core.entity.citizen.EntityCitizen;
import com.minecolonies.core.entity.pathfinding.pathresults.PathResult;
import com.minecolonies.core.tileentities.TileEntityRack;
import com.mojang.authlib.GameProfile;
import com.mojang.logging.LogUtils;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.Map.Entry;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestInfo;
import net.minecraft.gametest.framework.GameTestListener;
import net.minecraft.gametest.framework.GameTestRunner;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.ai.control.MoveControl;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.FarmBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.IItemHandlerModifiable;
import net.neoforged.neoforge.items.ItemHandlerHelper;

@GameTestHolder("colonyautopilot_grain_guards")
@PrefixGameTestTemplate(false)
public final class FoundingGrainReturnGuardGameTest {
   private static final String HARVEST = "colonyautopilot:founding_harvested_grain";
   private static final String PARCEL = "colonyautopilot:first_builder_parcel";
   private static final String PLOTS = "colonyautopilot:founding_wheat_plots";

   @GameTest(template = "colony", batch = "grain_guard_ownership", timeoutTicks = 600)
   public static void onlyActualMatchingHarvestInsertionOwnsTheBoundedReturn(GameTestHelper test) throws Exception {
      start(test, FoundingGrainReturnGuardGameTest.Mode.OWNERSHIP, 0);
   }

   @GameTest(template = "colony", batch = "grain_guard_keep_scan", timeoutTicks = 600)
   public static void nativeKeepOnFirstCarrierDoesNotSuppressTheNextPaidCarrier(GameTestHelper test) throws Exception {
      start(test, FoundingGrainReturnGuardGameTest.Mode.KEEP_SCAN, 0);
   }

   @GameTest(template = "colony", batch = "grain_guard_native_output", timeoutTicks = 600)
   public static void existingNativeOutputClaimRetainsItsActualCropWheat(GameTestHelper test) throws Exception {
      start(test, FoundingGrainReturnGuardGameTest.Mode.OUTPUT, 0);
   }

   @GameTest(template = "colony", batch = "grain_guard_authority", timeoutTicks = 600)
   public static void paidReceiptDoesNotOverrideCurrentAuthorityRestOrHallCapacity(GameTestHelper test) throws Exception {
      start(test, FoundingGrainReturnGuardGameTest.Mode.AUTHORITY, 0);
   }

   @GameTest(template = "colony", batch = "grain_guard_paid_precedence", timeoutTicks = 600)
   public static void acceptedBuilderParcelAndRawCargoKeepTheirEarlierPaidLanes(GameTestHelper test) throws Exception {
      start(test, FoundingGrainReturnGuardGameTest.Mode.PAID_PRECEDENCE, 0);
   }

   @GameTest(template = "colony", batch = "grain_guard_specialist", timeoutTicks = 600)
   public static void injuredHungrySpecialistRetainsItsExistingSelfProvisionReturn(GameTestHelper test) throws Exception {
      start(test, FoundingGrainReturnGuardGameTest.Mode.SPECIALIST, 0);
   }

   private static void start(GameTestHelper test, FoundingGrainReturnGuardGameTest.Mode mode, int waited) throws Exception {
      ServerLevel level = test.getLevel();
      BlockPos center = test.absolutePos(new BlockPos(100000 + mode.ordinal() * 256, 80, 10));
      int minX = center.getX() - 32 >> 4;
      int maxX = center.getX() + 32 >> 4;
      int minZ = center.getZ() - 32 >> 4;
      int maxZ = center.getZ() + 32 >> 4;

      for (int x = minX - 2; x <= maxX + 2; x++) {
         for (int z = minZ - 2; z <= maxZ + 2; z++) {
            level.getChunk(x, z, ChunkStatus.FULL, true);
         }
      }

      ArrayList<ChunkPos> tickets = new ArrayList<>();
      int active = 0;
      int total = (maxX - minX + 1) * (maxZ - minZ + 1);

      for (int x = minX; x <= maxX; x++) {
         for (int z = minZ; z <= maxZ; z++) {
            level.getChunk(x, z);
            level.setChunkForced(x, z, true);
            tickets.add(new ChunkPos(x, z));
            if (level.isPositionEntityTicking(new BlockPos(x * 16 + 8, center.getY(), z * 16 + 8))) {
               active++;
            }
         }
      }

      if (StructurePacks.getStructurePack("Caledonia") != null && active == total) {
         FakePlayer owner = FakePlayerFactory.get(level, new GameProfile(UUID.randomUUID(), "GrainGuard"));
         owner.setPos(Vec3.atBottomCenterOf(center));
         owner.setInvulnerable(true);
         level.addNewPlayer(owner);
         Colony colony = (Colony)IColonyManager.getInstance().createColony(level, center, owner, "Finite paid grain guards", "Caledonia");
         test.assertTrue(colony != null, "SETUP_UNREPRODUCED: native colony registration");
         AtomicBoolean closed = new AtomicBoolean();
         final Consumer<Boolean> cleanup = release -> {
            if (closed.compareAndSet(false, true)) {
               try {
                  IColonyManager.getInstance().deleteColonyByWorld(colony.getID(), false, level);
               } finally {
                  owner.discard();
                  if (release) {
                     tickets.forEach(c -> level.setChunkForced(c.x, c.z, false));
                  }
               }
            }
         };
         test.testInfo.addListener(new GameTestListener() {
            public void testStructureLoaded(GameTestInfo info) {
            }

            public void testPassed(GameTestInfo info, GameTestRunner runner) {
               cleanup.accept(true);
            }

            public void testFailed(GameTestInfo info, GameTestRunner runner) {
               cleanup.accept(true);
            }

            public void testAddedForRerun(GameTestInfo before, GameTestInfo after, GameTestRunner runner) {
               cleanup.accept(true);
            }
         });

         try {
            NativeCoordinatedSiteGameTests.prepareGround(test, colony, center);

            for (BlockPos at : BlockPos.betweenClosed(center.offset(-32, 0, -32), center.offset(32, 5, 32))) {
               level.setBlockAndUpdate(at, Blocks.AIR.defaultBlockState());
            }

            for (Entry<String, String> entry : Map.ofEntries(
                  Map.entry("growth.enabled", "false"),
                  Map.entry("production.enabled", "false"),
                  Map.entry("autoupgrade.enabled", "false"),
                  Map.entry("providence.enabled", "false"),
                  Map.entry("planning.realisticProgression", "true"),
                  Map.entry("planning.hutProcurement", "true"),
                  Map.entry("strategy.mode", "auto"),
                  Map.entry("strategy.allowSpending", "true"),
                  Map.entry("strategy.allowPlacement", "false"),
                  Map.entry("strategy.allowUpgrades", "false"),
                  Map.entry("workforce.enabled", "true")
               )
               .entrySet()) {
               setting(test, colony, entry.getKey(), entry.getValue());
            }

            level.setDayTime(6000L);
            IBuilding hall = NativeStrategicGovernorGameTests.hut(test, colony, ModBlocks.blockHutTownHall, center, "fundamentals/townhall", 0);
            BoolSetting arrivals = (BoolSetting)colony.getSettings().getSetting(BuildingTownHall.MOVE_IN);
            if (arrivals.getValue()) {
               arrivals.trigger();
            }

            BuildingBuilder builder = (BuildingBuilder)NativeStrategicGovernorGameTests.hut(
               test, colony, ModBlocks.blockHutBuilder, center.west(16), "fundamentals/builder", 0
            );
            NativeStrategicGovernorGameTests.staff(
               test, colony, builder, (WorkerBuildingModule)builder.getModule(WorkerBuildingModule.class), builder.getID().south(2)
            );
            ICitizenData builderWorker = (ICitizenData)builder.getAllAssignedCitizen().iterator().next();
            WorkOrderBuilding order = WorkOrderBuilding.create(WorkOrderType.BUILD, builder);
            colony.getWorkManager().addWorkOrder(order, true);
            order.setClaimedBy(builder.getID());
            builder.setWorkOrder(order);
            BuildingResourcesModule bill = (BuildingResourcesModule)builder.getModule(BuildingModules.BUILDING_RESOURCES);
            bill.resetNeededResources();
            bill.addNeededResource(new ItemStack(Items.DIRT), 1);
            TileEntityRack rack = (TileEntityRack)level.getBlockEntity(center);
            clear(rack.getInventory());
            clear(((TileEntityRack)level.getBlockEntity(builder.getID())).getInventory());
            level.setBlockAndUpdate(center.east(), Blocks.CRAFTING_TABLE.defaultBlockState());
            rack.getPersistentData().putLong("colonyautopilot:founding_table", center.east().asLong());
            FoundingGrainReturnGuardGameTest.Worker a = worker(test, colony, level, center.north(2), center.north(4));
            FoundingGrainReturnGuardGameTest.Worker b = worker(test, colony, level, center.west(2), center.west(4));
            List<FoundingGrainReturnGuardGameTest.Worker> ordered = colony.getCitizenManager()
               .getCitizens()
               .stream()
               .filter(c -> c == a.actor().getCitizenData() || c == b.actor().getCitizenData())
               .map(c -> c == a.actor().getCitizenData() ? a : b)
               .toList();
            test.assertTrue(ordered.size() == 2, "SETUP_UNREPRODUCED: two original guard carriers");
            FoundingGrainReturnGuardGameTest.Worker first = ordered.get(0);
            FoundingGrainReturnGuardGameTest.Worker second = ordered.get(1);
            IBuilding workplace = null;
            if (mode == FoundingGrainReturnGuardGameTest.Mode.KEEP_SCAN || mode == FoundingGrainReturnGuardGameTest.Mode.OUTPUT) {
               workplace = NativeStrategicGovernorGameTests.hut(test, colony, ModBlocks.blockHutFarmer, center.south(16), "agriculture/horticulture/farmer", 1);
               test.assertTrue(
                  ((CraftingWorkerBuildingModule)workplace.getModule(BuildingModules.FARMER_CRAFT)).assignCitizen(first.actor().getCitizenData()),
                  "SETUP_UNREPRODUCED: native Farmer must accept original first carrier"
               );
               clear(((TileEntityRack)level.getBlockEntity(workplace.getID())).getInventory());
            } else if (mode == FoundingGrainReturnGuardGameTest.Mode.SPECIALIST) {
               workplace = NativeStrategicGovernorGameTests.hut(test, colony, ModBlocks.blockHutLumberjack, center.south(16), "fundamentals/lumberjack", 1);
               test.assertTrue(
                  ((LumberjackAssignmentModule)workplace.getModule(BuildingModules.FORESTER_WORK)).assignCitizen(first.actor().getCitizenData()),
                  "SETUP_UNREPRODUCED: native Forester must accept original specialist"
               );
               clear(((TileEntityRack)level.getBlockEntity(workplace.getID())).getInventory());
            }

            compactFixtureBounds(hall);
            compactFixtureBounds(builder);
            if (workplace != null) {
               compactFixtureBounds(workplace);
            }

            for (ICitizenData person : colony.getCitizenManager().getCitizens()) {
               person.setPaused(person != first.actor().getCitizenData() && person != second.actor().getCitizenData());
               person.setSaturation(20.0);
               person.getEntity().ifPresent(actor -> {
                  actor.setNoAi(true);
                  actor.setPersistenceRequired();
               });
            }

            for (FoundingGrainReturnGuardGameTest.Worker w : List.of(first, second)) {
               BlockPos soil = w.crop().below();
               level.setBlockAndUpdate(soil, (BlockState)Blocks.FARMLAND.defaultBlockState().setValue(FarmBlock.MOISTURE, 7));
               level.setBlockAndUpdate(w.crop(), (BlockState)Blocks.WHEAT.defaultBlockState().setValue(CropBlock.AGE, 7));
               level.setBlockAndUpdate(soil.east(), Blocks.WATER.defaultBlockState());
               boolean claimed = IColonyManager.getInstance().getColonyByPosFromWorld(level, soil) == colony;
               test.assertTrue(
                  claimed && !hall.isInBuilding(soil) && !builder.isInBuilding(soil),
                  "SETUP_UNREPRODUCED: actual declared crop is claimed and outside hut footprints; soil="
                     + soil
                     + " claimed="
                     + claimed
                     + " Hall="
                     + hall.getCorners()
                     + " Builder="
                     + builder.getCorners()
               );
            }

            rack.getPersistentData()
               .putLongArray("colonyautopilot:founding_wheat_plots", new long[]{first.crop().below().asLong(), second.crop().below().asLong()});
            if (mode == FoundingGrainReturnGuardGameTest.Mode.OWNERSHIP) {
               first.actor().getCitizenData().getInventory().setStackInSlot(2, new ItemStack(Items.WHEAT, 2));
            }

            if (mode == FoundingGrainReturnGuardGameTest.Mode.SPECIALIST) {
               first.actor().getCitizenData().setSaturation(3.0);
               first.actor().setHealth(first.actor().getMaxHealth() * 0.75F);
            }

            FoundingGrainReturnGuardGameTest.Scene s = new FoundingGrainReturnGuardGameTest.Scene(
               test,
               level,
               colony,
               owner,
               hall,
               rack,
               builder,
               builderWorker,
               builderWorker.getJob(),
               order,
               first,
               second,
               workplace,
               () -> cleanup.accept(true)
            );
            test.runAfterDelay(
               20L,
               () -> {
                  try {
                     for (FoundingGrainReturnGuardGameTest.Worker wx : List.of(first, second)) {
                        test.assertTrue(
                           (Boolean)method("WorkstationWalk", "activeDryFooting", ServerLevel.class, AbstractEntityCitizen.class)
                                 .invoke(null, level, wx.actor())
                              && reach(s, wx.actor(), hall.getID())
                              && reach(s, wx.actor(), wx.crop()),
                           "SETUP_UNREPRODUCED: original actor must actually settle within visible Hall and crop reach"
                        );
                     }

                     if (mode != FoundingGrainReturnGuardGameTest.Mode.OWNERSHIP
                        && mode != FoundingGrainReturnGuardGameTest.Mode.KEEP_SCAN
                        && mode != FoundingGrainReturnGuardGameTest.Mode.PAID_PRECEDENCE) {
                        second.actor().getCitizenData().setPaused(true);
                     }

                     setting(test, colony, "growth.enabled", "true");
                     switch (mode) {
                        case OWNERSHIP:
                           ownership(s);
                           break;
                        case KEEP_SCAN:
                           keepScan(s);
                           break;
                        case OUTPUT:
                           output(s);
                           break;
                        case AUTHORITY:
                           authority(s);
                           break;
                        case PAID_PRECEDENCE:
                           paidPrecedence(s);
                           break;
                        case SPECIALIST:
                           specialist(s);
                     }

                     identities(s);
                     LogUtils.getLogger()
                        .info(
                           "[GRAIN GUARD] PASS mode={} tick={} first={} second={} hallWheat={} firstWheat={} secondWheat={} receiptSeeding=false transactionOnly=true",
                           new Object[]{
                              mode,
                              level.getGameTime(),
                              first.entityId(),
                              second.entityId(),
                              count(rack.getInventory(), Items.WHEAT),
                              count(first.actor().getCitizenData().getInventory(), Items.WHEAT),
                              count(second.actor().getCitizenData().getInventory(), Items.WHEAT)
                           }
                        );
                     s.close().run();
                     test.succeed();
                  } catch (Throwable e) {
                     s.close().run();
                     throw failure(e);
                  }
               }
            );
         } catch (Throwable e) {
            cleanup.accept(true);
            throw failure(e);
         }
      } else {
         test.assertTrue(waited < 120, "SETUP_UNREPRODUCED: declared guard domain and native pack must become active");
         test.runAfterDelay(5L, () -> {
            try {
               start(test, mode, waited + 5);
            } catch (Exception e) {
               throw failure(e);
            }
         });
      }
   }

   private static void ownership(FoundingGrainReturnGuardGameTest.Scene s) throws Exception {
      AbstractEntityCitizen a = s.first().actor();
      AbstractEntityCitizen b = s.second().actor();
      s.test()
         .assertTrue(
            !a.getPersistentData().contains("colonyautopilot:founding_harvested_grain") && !holds(s, a) && resume(s) == null,
            "Ordinary carried wheat alone cannot create a paid harvest receipt or priority"
         );
      harvest(s, s.first());
      s.test()
         .assertTrue(
            receipt(s, a).getInt("count") == 1 && count(a.getCitizenData().getInventory(), Items.WHEAT) == 3,
            "Only the one native inserted crop wheat may be owned, even beside two ordinary component-matching units"
         );
      String action = resume(s);
      s.test()
         .assertTrue(
            count(a.getCitizenData().getInventory(), Items.WHEAT) == 2
               && count(s.rack().getInventory(), Items.WHEAT) == 1
               && !a.getPersistentData().contains("colonyautopilot:founding_harvested_grain"),
            "The real deposit must debit exactly one paid unit and clear its exhausted receipt: " + action
         );
      s.test()
         .assertTrue(
            !holds(s, a) && resume(s) == null && count(a.getCitizenData().getInventory(), Items.WHEAT) == 2,
            "An exhausted receipt must not reserve the two ordinary replacement units"
         );
      work(s, a);
      s.test()
         .assertTrue(
            count(a.getCitizenData().getInventory(), Items.WHEAT) == 0
               && count(s.rack().getInventory(), Items.WHEAT) == 3
               && !a.getPersistentData().contains("colonyautopilot:founding_harvested_grain"),
            "Legacy untagged wheat must retain its existing actual Hall deposit behavior"
         );
      harvest(s, s.second());
      int slot = wheatSlot(b);
      ItemStack changed = b.getCitizenData().getInventory().getStackInSlot(slot).copy();
      changed.set(DataComponents.CUSTOM_NAME, Component.literal("Declared component-distinct wheat"));
      b.getCitizenData().getInventory().setStackInSlot(slot, changed);
      s.test()
         .assertTrue(
            !holds(s, b)
               && !b.getPersistentData().contains("colonyautopilot:founding_harvested_grain")
               && resume(s) == null
               && ItemStack.matches(changed, b.getCitizenData().getInventory().getStackInSlot(slot))
               && count(s.rack().getInventory(), Items.WHEAT) == 3,
            "A component-distinct actual stack cannot inherit the old paid grain return"
         );
      ItemStack plain = changed.copy();
      plain.remove(DataComponents.CUSTOM_NAME);
      b.getCitizenData().getInventory().setStackInSlot(slot, plain);
      s.test()
         .assertTrue(
            !holds(s, b) && resume(s) == null && !b.getPersistentData().contains("colonyautopilot:founding_harvested_grain"),
            "Restoring ordinary components cannot revive an invalidated paid receipt"
         );
   }

   private static void keepScan(FoundingGrainReturnGuardGameTest.Scene s) throws Exception {
      AbstractEntityCitizen a = s.first().actor();
      AbstractEntityCitizen b = s.second().actor();
      IJob<?> job = a.getCitizenData().getJob();
      harvest(s, s.first());
      harvest(s, s.second());
      MinimumStockModule keep = (MinimumStockModule)s.workplace().getModule(MinimumStockModule.class);
      keep.addMinimumStock(new ItemStack(Items.WHEAT), 1);
      int nativeSurplus = EntityAIWorkDeliveryman.workerRequiresItem(s.workplace(), new ItemStack(Items.WHEAT), new ArrayList());
      s.test()
         .assertTrue(
            keep.isStocked(new ItemStack(Items.WHEAT)) && nativeSurplus == 0 && exportable(a) == 0 && exportable(b) == 1,
            "SETUP_UNREPRODUCED: actual native minimum stock must reserve only the first carrier's crop wheat"
         );
      CompoundTag paid = receipt(s, a).copy();
      String result = resume(s);
      s.test()
         .assertTrue(
            receipt(s, a).equals(paid)
               && count(a.getCitizenData().getInventory(), Items.WHEAT) == 1
               && count(b.getCitizenData().getInventory(), Items.WHEAT) == 0
               && !b.getPersistentData().contains("colonyautopilot:founding_harvested_grain")
               && count(s.rack().getInventory(), Items.WHEAT) == 1,
            "The first native keep hold must not suppress the next independent paid carrier in the actual scan order: " + result
         );
      String hold = resume(s);
      s.test()
         .assertTrue(
            hold != null && receipt(s, a).equals(paid) && count(s.rack().getInventory(), Items.WHEAT) == 1,
            "With no later carrier available, the real keep hold and actual receipt must remain"
         );
      keep.removeMinimumStock(new ItemStack(Items.WHEAT));
      s.test().assertTrue(exportable(a) == 1, "Native keep withdrawal must expose exactly the one unchanged actual wheat");
      resume(s);
      s.test()
         .assertTrue(
            count(s.rack().getInventory(), Items.WHEAT) == 2
               && count(a.getCitizenData().getInventory(), Items.WHEAT) == 0
               && !a.getPersistentData().contains("colonyautopilot:founding_harvested_grain")
               && a.getCitizenData().getJob() == job
               && a.getCitizenData().getWorkBuilding() == s.workplace(),
            "The same native Farmer may deposit only after its real reservation is released"
         );
   }

   private static void output(FoundingGrainReturnGuardGameTest.Scene s) throws Exception {
      AbstractEntityCitizen actor = s.first().actor();
      harvest(s, s.first());
      CompoundTag paid = receipt(s, actor).copy();
      IRequestManager manager = s.colony().getRequestManager();
      IJob<?> job = actor.getCitizenData().getJob();
      s.test().assertTrue(exportable(actor) == 1, "SETUP_UNREPRODUCED: no prior native commitment may mask the output guard");
      IRequestResolver<?> resolver = s.workplace()
         .getResolvers()
         .stream()
         .filter(PublicWorkerCraftingProductionResolver.class::isInstance)
         .findFirst()
         .orElseThrow();
      IToken<?> recipe = (IToken<?>)manager.getFactoryController().getNewInstance(TypeConstants.ITOKEN);
      IToken<?> parentId = manager.createRequest(s.workplace().getRequester(), new PublicCrafting(new ItemStack(Items.WHEAT), 1, recipe));
      IRequest<?> parent = manager.getRequestForToken(parentId);
      parent.addDelivery(new ItemStack(Items.WHEAT));
      IToken<?> childId = manager.createRequest(resolver, new Delivery(s.workplace().getLocation(), s.hall().getLocation(), new ItemStack(Items.WHEAT), 1));
      IRequest<?> child = manager.getRequestForToken(childId);
      parent.addChild(childId);
      child.setParent(parentId);
      parent.setState(manager, RequestState.FOLLOWUP_IN_PROGRESS);
      child.setState(manager, RequestState.IN_PROGRESS);
      List<?> claims = (List<?>)method("HutRecipeProcurement", "nativeOutputRequests", IBuilding.class, ItemStack.class)
         .invoke(null, s.workplace(), new ItemStack(Items.WHEAT));
      s.test()
         .assertTrue(
            claims.size() == 1 && claims.getFirst() == child && exportable(actor) == 0,
            "SETUP_UNREPRODUCED: the actual native resolver graph must own this matching output"
         );
      String result = resume(s);
      s.test()
         .assertTrue(
            result != null
               && receipt(s, actor).equals(paid)
               && count(actor.getCitizenData().getInventory(), Items.WHEAT) == 1
               && count(s.rack().getInventory(), Items.WHEAT) == 0
               && manager.getRequestForToken(parentId) == parent
               && manager.getRequestForToken(childId) == child
               && parent.getState() == RequestState.FOLLOWUP_IN_PROGRESS
               && child.getState() == RequestState.IN_PROGRESS
               && child.getParent().equals(parentId)
               && parent.getChildren().contains(childId),
            "A founding receipt must not spend or rewrite an accepted matching native output claim"
         );
      parent.removeChildren(new IToken[]{childId});
      child.setParent(null);
      child.setState(manager, RequestState.CANCELLED);
      parent.resetDeliveries();
      parent.setState(manager, RequestState.CANCELLED);
      s.test().assertTrue(exportable(actor) == 1, "Declared native claim withdrawal must restore exactly its one unspent wheat");
      resume(s);
      s.test()
         .assertTrue(
            count(s.rack().getInventory(), Items.WHEAT) == 1
               && !actor.getPersistentData().contains("colonyautopilot:founding_harvested_grain")
               && actor.getCitizenData().getJob() == job
               && actor.getCitizenData().getWorkBuilding() == s.workplace(),
            "The original paid actor may return the same wheat only after its native output authority is withdrawn"
         );
   }

   private static void authority(FoundingGrainReturnGuardGameTest.Scene s) throws Exception {
      setting(s.test(), s.colony(), "strategy.enabled", "true");
      s.test()
         .assertTrue(
            (Boolean)method("GovernorSettings", "enabled", IColony.class).invoke(null, s.colony()),
            "SETUP_UNREPRODUCED: the native spending-delegation guard requires an enabled governor"
         );
      AbstractEntityCitizen actor = s.first().actor();
      harvest(s, s.first());
      CompoundTag paid = receipt(s, actor).copy();
      setting(s.test(), s.colony(), "strategy.allowSpending", "false");
      held(s, actor, paid, "spending withdrawn");
      setting(s.test(), s.colony(), "strategy.allowSpending", "true");
      setting(s.test(), s.colony(), "strategy.mode", "paused");
      held(s, actor, paid, "Autopilot paused");
      setting(s.test(), s.colony(), "strategy.mode", "auto");
      actor.getCitizenData().setPaused(true);
      held(s, actor, paid, "citizen paused");
      actor.getCitizenData().setPaused(false);
      Object saved = method("WorkforceAssignments", "get", ServerLevel.class).invoke(null, s.level());
      Method protect = method("WorkforceAssignments", "protect", int.class, UUID.class, boolean.class);
      protect.invoke(saved, s.colony().getID(), actor.getCitizenData().getUUID(), true);
      s.test()
         .assertTrue(
            (Boolean)method("WorkforceDirector", "protectedEmployment", IColony.class, ICitizenData.class).invoke(null, s.colony(), actor.getCitizenData()),
            "SETUP_UNREPRODUCED: real saved manual employment protection"
         );
      held(s, actor, paid, "protected employment");
      protect.invoke(saved, s.colony().getID(), actor.getCitizenData().getUUID(), false);
      new CitizenAI((EntityCitizen)actor);
      ITickRateStateMachine<IState> ai = ((EntityCitizen)actor).getCitizenAI();
      s.test().assertTrue(ai.checkTransition(new AITarget(ai.getState(), SleepState.FIND_BED, 0)), "SETUP_UNREPRODUCED: actual native bed-search transition");
      s.test()
         .assertTrue(
            !actor.getCitizenData().isAsleep() && (Boolean)method("FoundingFood", "nativeResting", AbstractEntityCitizen.class).invoke(null, actor),
            "SETUP_UNREPRODUCED: native rest owns movement before the asleep flag"
         );
      held(s, actor, paid, "native bed search");
      s.test().assertTrue(ai.checkTransition(new AITarget(ai.getState(), CitizenAIState.WORKING, 0)), "Native rest control must return to working");

      for (int slot = 0; slot < s.rack().getInventory().getSlots(); slot++) {
         s.rack().getInventory().setStackInSlot(slot, new ItemStack(Items.DIRT, 64));
      }

      s.test()
         .assertTrue(
            ItemHandlerHelper.insertItemStacked(s.rack().getInventory(), new ItemStack(Items.WHEAT), true).getCount() == 1,
            "SETUP_UNREPRODUCED: every actual Hall slot must reject the paid wheat"
         );
      held(s, actor, paid, "Hall capacity exhausted");
      clear(s.rack().getInventory());
      String result = resume(s);
      s.test()
         .assertTrue(
            count(s.rack().getInventory(), Items.WHEAT) == 1
               && count(actor.getCitizenData().getInventory(), Items.WHEAT) == 0
               && !actor.getPersistentData().contains("colonyautopilot:founding_harvested_grain"),
            "Restored current authority and actual room must allow one real deposit: " + result
         );
   }

   private static void paidPrecedence(FoundingGrainReturnGuardGameTest.Scene s) throws Exception {
      AbstractEntityCitizen a = s.first().actor();
      AbstractEntityCitizen b = s.second().actor();
      b.getCitizenData().setPaused(true);
      s.rack().getInventory().setStackInSlot(0, new ItemStack(Items.DIRT));
      CompoundTag state = s.rack().getPersistentData();
      state.putBoolean("colonyautopilot:founding_supplies_turn", false);
      state.putLong("colonyautopilot:next_forage", 0L);
      state.putLong("colonyautopilot:next_specialist_tools", 0L);
      String pickup = supply(s);
      s.test()
         .assertTrue(
            a.getPersistentData().contains("colonyautopilot:first_builder_parcel")
               && count(a.getCitizenData().getInventory(), Items.DIRT) == 1
               && count(s.rack().getInventory(), Items.DIRT) == 0,
            "SETUP_UNREPRODUCED: actual dispatcher must withdraw the funded native Builder parcel: " + pickup
         );
      CompoundTag parcel = a.getPersistentData().getCompound("colonyautopilot:first_builder_parcel").copy();
      s.test()
         .assertTrue(
            parcel.getInt("order") == s.order().getID() && parcel.getLong("destination") == s.builder().getID().asLong(),
            "The accepted parcel must own the original actual native order and destination"
         );
      b.getCitizenData().setPaused(false);
      s.rack().getInventory().setStackInSlot(1, new ItemStack(Items.COBBLESTONE, 2));
      ItemStack cargo = s.rack().getInventory().extractItem(1, 2, false);
      s.test()
         .assertTrue(
            cargo.getCount() == 2 && ItemHandlerHelper.insertItemStacked(b.getCitizenData().getInventory(), cargo.copy(), false).isEmpty(),
            "SETUP_UNREPRODUCED: the earlier raw load must be physically paid from declared Hall stock"
         );
      method("FoundingTimber", "markCollectedSupply", AbstractEntityCitizen.class, ItemStack.class).invoke(null, b, cargo);
      harvest(s, s.first());
      harvest(s, s.second());
      CompoundTag apaid = receipt(s, a).copy();
      CompoundTag bpaid = receipt(s, b).copy();
      s.test()
         .assertTrue(
            !holds(s, a) && !holds(s, b) && resume(s) == null,
            "Existing parcel and actual raw cargo owners must retain their prior paid lanes and remain visible to material dispatch"
         );
      String continued = supply(s);
      Object goal = forage(a);
      s.test()
         .assertTrue(
            goal != null
               && s.builder().getID().equals(field(goal, "bush"))
               && FoundingFood.ownsMovement(a)
               && a.getPersistentData().getCompound("colonyautopilot:first_builder_parcel").equals(parcel)
               && receipt(s, a).equals(apaid)
               && receipt(s, b).equals(bpaid)
               && count(s.rack().getInventory(), Items.WHEAT) == 0
               && count(a.getCitizenData().getInventory(), Items.DIRT) == 1,
            "The real dispatcher must continue the older parcel toward its Builder before either grain return: " + continued
         );
      a.getCitizenData().setPaused(true);
      String rawReturn = supply(s);
      s.test()
         .assertTrue(
            count(b.getCitizenData().getInventory(), Items.COBBLESTONE) == 0
               && count(s.rack().getInventory(), Items.COBBLESTONE) == 2
               && receipt(s, b).equals(bpaid)
               && count(b.getCitizenData().getInventory(), Items.WHEAT) == 1
               && count(s.rack().getInventory(), Items.WHEAT) == 0
               && a.getPersistentData().getCompound("colonyautopilot:first_builder_parcel").equals(parcel),
            "The second actual raw load must finish its existing Hall deposit before its newly owned wheat: " + rawReturn
         );
   }

   private static void specialist(FoundingGrainReturnGuardGameTest.Scene s) throws Exception {
      AbstractEntityCitizen actor = s.first().actor();
      ICitizenData person = actor.getCitizenData();
      IJob<?> job = person.getJob();
      boolean prepare = (Boolean)method("FoundingFood", "canPrepareFoundingFood", ServerLevel.class, ICitizenData.class).invoke(null, s.level(), person);
      boolean self = (Boolean)method("FoundingFood", "canSelfProvision", ServerLevel.class, ICitizenData.class).invoke(null, s.level(), person);
      s.test()
         .assertTrue(
            !prepare
               && self
               && actor.isAlive()
               && actor.getHealth() < actor.getMaxHealth() * 0.8F
               && person.getWorkBuilding() == s.workplace()
               && person.getSaturation() < 8.0,
            "SETUP_UNREPRODUCED: the original injured native specialist must be eligible only through existing self-provision permission"
         );
      Object action = method("FoundingFood", "review", IColony.class, ServerLevel.class, IBuilding.class).invoke(null, s.colony(), s.level(), s.hall());
      s.test()
         .assertTrue(
            count(person.getInventory(), Items.WHEAT) == 1
               && actor.getPersistentData().contains("colonyautopilot:founding_harvested_grain")
               && s.level().getBlockState(s.first().crop()).is(Blocks.WHEAT)
               && (Integer)s.level().getBlockState(s.first().crop()).getValue(CropBlock.AGE) == 0,
            "The existing hungry-specialist route must actually harvest and replant the ripe crop: " + action
         );
      s.test()
         .assertTrue(
            (Boolean)method("FoundingGrain", "harvestReturnAllowed", IColony.class, ServerLevel.class, IBuilding.class, AbstractEntityCitizen.class)
               .invoke(null, s.colony(), s.level(), s.hall(), actor),
            "The same injured specialist must remain awake/alive/authorized with no native emergency or employment hold"
         );
      CompoundTag paid = receipt(s, actor).copy();
      work(s, actor);
      s.test()
         .assertTrue(
            count(person.getInventory(), Items.WHEAT) == 0
               && count(s.rack().getInventory(), Items.WHEAT) == 1
               && !actor.getPersistentData().contains("colonyautopilot:founding_harvested_grain")
               && paid.getInt("count") == 1
               && person.getJob() == job
               && person.getWorkBuilding() == s.workplace()
               && actor.getHealth() < actor.getMaxHealth() * 0.8F,
            "An actual food return must preserve preexisting injured-specialist eligibility and native job while spending exactly its paid wheat"
         );
   }

   private static FoundingGrainReturnGuardGameTest.Worker worker(GameTestHelper test, Colony colony, ServerLevel level, BlockPos stand, BlockPos crop) {
      ICitizenData person = colony.getCitizenManager().createAndRegisterCivilianData();
      colony.getCitizenManager().spawnOrCreateCivilian(person, level, List.of(stand), true);
      AbstractEntityCitizen actor = (AbstractEntityCitizen)person.getEntity().orElseThrow();
      actor.setPersistenceRequired();
      actor.setNoAi(true);
      actor.setPos(Vec3.atBottomCenterOf(stand));
      clear(person.getInventory());
      person.getInventory().setStackInSlot(0, new ItemStack(Items.WHEAT_SEEDS, 8));
      person.getInventory().setStackInSlot(1, new ItemStack(Items.WOODEN_HOE));
      return new FoundingGrainReturnGuardGameTest.Worker(actor, crop, actor.getUUID(), actor.getId());
   }

   private static void compactFixtureBounds(IBuilding building) {
      BlockPos at = building.getID();
      building.getTileEntity().setSchematicCorners(at.offset(-1, -1, -1), at.offset(1, 2, 1));
      building.setCorners(at.offset(-1, -1, -1), at.offset(1, 2, 1));
   }

   private static void harvest(FoundingGrainReturnGuardGameTest.Scene s, FoundingGrainReturnGuardGameTest.Worker worker) throws Exception {
      AbstractEntityCitizen actor = worker.actor();
      int before = count(actor.getCitizenData().getInventory(), Items.WHEAT);
      s.test()
         .assertTrue(
            s.level().getBlockState(worker.crop()).is(Blocks.WHEAT)
               && (Integer)s.level().getBlockState(worker.crop()).getValue(CropBlock.AGE) == 7
               && reach(s, actor, worker.crop()),
            "SETUP_UNREPRODUCED: actual ripe crop must be in this same original actor's physical interaction reach"
         );
      Object result = method("FoundingGrain", "gather", ServerLevel.class, IBuilding.class, AbstractEntityCitizen.class, ServerPlayer.class, BlockPos.class)
         .invoke(null, s.level(), s.hall(), actor, s.owner(), worker.crop());
      s.test()
         .assertTrue(
            s.level().getBlockState(worker.crop()).isAir()
               && count(actor.getCitizenData().getInventory(), Items.WHEAT) == before + 1
               && receipt(s, actor).getInt("count") == 1,
            "SETUP_UNREPRODUCED: production native crop removal/drop insertion must create exactly one paid wheat receipt: " + result
         );
      LogUtils.getLogger()
         .info(
            "[GRAIN GUARD] actualHarvest tick={} actor={} crop={} wheatBefore={} wheatAfter={} receipt={}",
            new Object[]{
               s.level().getGameTime(),
               actor.getId(),
               worker.crop(),
               before,
               before + 1,
               actor.getPersistentData().getCompound("colonyautopilot:founding_harvested_grain")
            }
         );
   }

   private static CompoundTag receipt(FoundingGrainReturnGuardGameTest.Scene s, AbstractEntityCitizen actor) {
      s.test()
         .assertTrue(actor.getPersistentData().contains("colonyautopilot:founding_harvested_grain"), "The actual paid crop must retain a non-seeded receipt");
      CompoundTag data = actor.getPersistentData().getCompound("colonyautopilot:founding_harvested_grain");
      s.test()
         .assertTrue(
            data.getInt("colony") == s.colony().getID()
               && data.getInt("citizen") == actor.getCitizenData().getId()
               && data.hasUUID("actor")
               && data.getUUID("actor").equals(actor.getUUID())
               && data.getLong("hall") == s.hall().getID().asLong()
               && ItemStack.isSameItemSameComponents(ItemStack.parseOptional(s.level().registryAccess(), data.getCompound("item")), new ItemStack(Items.WHEAT)),
            "The receipt must retain original colony, carrier, Hall and actual native wheat components"
         );
      return data;
   }

   private static void held(FoundingGrainReturnGuardGameTest.Scene s, AbstractEntityCitizen actor, CompoundTag paid, String reason) throws Exception {
      Vec3 position = actor.position();
      MoveControl movement = actor.getMoveControl();
      boolean wanted = movement.hasWanted();
      double x = movement.getWantedX();
      double y = movement.getWantedY();
      double z = movement.getWantedZ();
      PathResult navigation = actor.getNavigation().getPathResult();
      String result = resume(s);
      s.test()
         .assertTrue(
            actor.getPersistentData().contains("colonyautopilot:founding_harvested_grain"),
            reason
               + " must retain the actual paid receipt; result="
               + result
               + ", bagWheat="
               + count(actor.getCitizenData().getInventory(), Items.WHEAT)
               + ", hallWheat="
               + count(s.rack().getInventory(), Items.WHEAT)
         );
      s.test()
         .assertTrue(
            receipt(s, actor).equals(paid)
               && count(actor.getCitizenData().getInventory(), Items.WHEAT) == 1
               && count(s.rack().getInventory(), Items.WHEAT) == 0
               && actor.position().equals(position)
               && movement.hasWanted() == wanted
               && movement.getWantedX() == x
               && movement.getWantedY() == y
               && movement.getWantedZ() == z
               && actor.getNavigation().getPathResult() == navigation,
            reason + " must retain paid cargo and existing native movement without a new grain command: " + result
         );
   }

   private static void identities(FoundingGrainReturnGuardGameTest.Scene s) {
      for (FoundingGrainReturnGuardGameTest.Worker w : List.of(s.first(), s.second())) {
         s.test()
            .assertTrue(
               w.actor().isAlive()
                  && w.actor().getUUID().equals(w.uuid())
                  && w.actor().getId() == w.entityId()
                  && w.actor().getCitizenData().getColony() == s.colony(),
               "Guards must preserve each original real entity"
            );
      }

      s.test()
         .assertTrue(
            s.builderWorker().getJob() == s.builderJob()
               && s.builderWorker().getWorkBuilding() == s.builder()
               && s.builder().getWorkOrder() == s.order()
               && s.order().getClaimedBy().equals(s.builder().getID()),
            "Guard transactions must preserve the original native Builder job, claimed order and owner"
         );
   }

   private static boolean reach(FoundingGrainReturnGuardGameTest.Scene s, AbstractEntityCitizen a, BlockPos at) throws Exception {
      return (Boolean)method("HutRecipeProcurement", "inReach", ServerLevel.class, AbstractEntityCitizen.class, BlockPos.class).invoke(null, s.level(), a, at);
   }

   private static boolean holds(FoundingGrainReturnGuardGameTest.Scene s, AbstractEntityCitizen a) throws Exception {
      return (Boolean)method("FoundingGrain", "holdsNewWork", ServerLevel.class, AbstractEntityCitizen.class).invoke(null, s.level(), a);
   }

   private static int exportable(AbstractEntityCitizen a) throws Exception {
      return (Integer)method("HutRecipeProcurement", "exportableFoundingGrain", AbstractEntityCitizen.class, ItemStack.class)
         .invoke(null, a, new ItemStack(Items.WHEAT));
   }

   private static String resume(FoundingGrainReturnGuardGameTest.Scene s) throws Exception {
      return (String)method("FoundingGrain", "resumeHarvested", IColony.class, ServerLevel.class, IBuilding.class)
         .invoke(null, s.colony(), s.level(), s.hall());
   }

   private static String work(FoundingGrainReturnGuardGameTest.Scene s, AbstractEntityCitizen a) throws Exception {
      return (String)method("FoundingGrain", "work", IColony.class, ServerLevel.class, IBuilding.class, AbstractEntityCitizen.class)
         .invoke(null, s.colony(), s.level(), s.hall(), a);
   }

   private static String supply(FoundingGrainReturnGuardGameTest.Scene s) throws Exception {
      return (String)method("HutRecipeProcurement", "supplyFirstBuilder", IColony.class, ServerLevel.class).invoke(null, s.colony(), s.level());
   }

   private static Object forage(AbstractEntityCitizen actor) {
      return actor.goalSelector
         .getAvailableGoals()
         .stream()
         .map(g -> g.getGoal())
         .filter(g -> g.getClass().getSimpleName().equals("ForageTrip"))
         .findFirst()
         .orElse(null);
   }

   private static Object field(Object owner, String name) throws Exception {
      Field field = owner.getClass().getDeclaredField(name);
      field.setAccessible(true);
      return field.get(owner);
   }

   private static int wheatSlot(AbstractEntityCitizen a) {
      InventoryCitizen bag = a.getCitizenData().getInventory();

      for (int i = 0; i < bag.getSlots(); i++) {
         if (bag.getStackInSlot(i).is(Items.WHEAT)) {
            return i;
         }
      }

      throw new IllegalStateException("No actual wheat slot");
   }

   private static int count(IItemHandler inv, Item item) {
      int total = 0;

      for (int i = 0; i < inv.getSlots(); i++) {
         ItemStack stack = inv.getStackInSlot(i);
         if (stack.is(item)) {
            total += stack.getCount();
         }
      }

      return total;
   }

   private static void clear(IItemHandlerModifiable inv) {
      for (int i = 0; i < inv.getSlots(); i++) {
         inv.setStackInSlot(i, ItemStack.EMPTY);
      }
   }

   private static Method method(String owner, String name, Class<?>... args) throws Exception {
      Method m = Class.forName("com.backwards.colonyautopilot." + owner).getDeclaredMethod(name, args);
      m.setAccessible(true);
      return m;
   }

   private static void setting(GameTestHelper test, IColony colony, String key, String value) {
      test.assertTrue(ColonySettings.set(colony, ColonySettings.key(key), value, "GameTest", false) == null, "Invalid declared guard setting " + key);
   }

   private static RuntimeException failure(Throwable error) {
      Throwable cause = error;

      while (cause.getCause() != null && cause.getCause() != cause) {
         cause = cause.getCause();
      }

      LogUtils.getLogger().error("GRAIN GUARD failure: {}", cause.toString(), error);
      return new IllegalStateException("Native grain guard failed: " + cause, error);
   }

   private enum Mode {
      OWNERSHIP,
      KEEP_SCAN,
      OUTPUT,
      AUTHORITY,
      PAID_PRECEDENCE,
      SPECIALIST;
   }

   private record Scene(
      GameTestHelper test,
      ServerLevel level,
      Colony colony,
      FakePlayer owner,
      IBuilding hall,
      TileEntityRack rack,
      BuildingBuilder builder,
      ICitizenData builderWorker,
      Object builderJob,
      WorkOrderBuilding order,
      FoundingGrainReturnGuardGameTest.Worker first,
      FoundingGrainReturnGuardGameTest.Worker second,
      IBuilding workplace,
      Runnable close
   ) {
   }

   private record Worker(AbstractEntityCitizen actor, BlockPos crop, UUID uuid, int entityId) {
   }
}
