package fixture;

import com.backwards.colonyautopilot.ColonySettings;
import com.backwards.colonyautopilot.FoundingFood;
import com.ldtteam.structurize.storage.StructurePacks;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.workorders.WorkOrderType;
import com.minecolonies.api.entity.citizen.AbstractEntityCitizen;
import com.minecolonies.api.inventory.InventoryCitizen;
import com.minecolonies.core.colony.Colony;
import com.minecolonies.core.colony.buildings.modules.BuildingModules;
import com.minecolonies.core.colony.buildings.modules.BuildingResourcesModule;
import com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule;
import com.minecolonies.core.colony.buildings.modules.settings.BoolSetting;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingBuilder;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingTownHall;
import com.minecolonies.core.colony.workorders.WorkOrderBuilding;
import com.minecolonies.core.entity.citizen.EntityCitizen;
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
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestInfo;
import net.minecraft.gametest.framework.GameTestListener;
import net.minecraft.gametest.framework.GameTestRunner;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.goal.WrappedGoal;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.FarmBlock;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.IItemHandlerModifiable;

@GameTestHolder("colonyautopilot_grain_return")
@PrefixGameTestTemplate(false)
public final class FoundingGrainReturnGameTest {
   private static final String PARCEL = "colonyautopilot:first_builder_parcel";
   private static final String PLOTS = "colonyautopilot:founding_wheat_plots";
   private static final String BASE = "com.backwards.colonyautopilot.";

   @GameTest(template = "colony", batch = "grain_return_actual_crop_pause", timeoutTicks = 3600)
   public static void actualHarvestSurvivesNativePauseBeforeFreshTimberAndPaysARealMeal(GameTestHelper test) throws Exception {
      start(test, 0);
   }

   private static void start(GameTestHelper test, int waited) throws Exception {
      ServerLevel level = test.getLevel();
      BlockPos center = test.absolutePos(new BlockPos(88000, 80, 10));
      int minX = center.getX() - 48 >> 4;
      int maxX = center.getX() + 48 >> 4;
      int minZ = center.getZ() - 48 >> 4;
      int maxZ = center.getZ() + 48 >> 4;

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
         FakePlayer owner = FakePlayerFactory.get(level, new GameProfile(UUID.randomUUID(), "GrainReturn"));
         owner.setPos(Vec3.atBottomCenterOf(center));
         owner.setInvulnerable(true);
         level.addNewPlayer(owner);
         Colony colony = (Colony)IColonyManager.getInstance().createColony(level, center, owner, "Finite paid grain return", "Caledonia");
         test.assertTrue(colony != null, "SETUP_UNREPRODUCED: native grain colony must register");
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
               cleanup.accept(false);
            }

            public void testFailed(GameTestInfo info, GameTestRunner runner) {
               cleanup.accept(false);
            }

            public void testAddedForRerun(GameTestInfo before, GameTestInfo after, GameTestRunner runner) {
               cleanup.accept(false);
            }
         });

         try {
            NativeCoordinatedSiteGameTests.prepareGround(test, colony, center);

            for (BlockPos at : BlockPos.betweenClosed(center.offset(-48, 0, -48), center.offset(48, 5, 48))) {
               level.setBlockAndUpdate(at, Blocks.AIR.defaultBlockState());
            }

            for (Entry<String, String> setting : Map.of(
                  "growth.enabled",
                  "false",
                  "production.enabled",
                  "false",
                  "autoupgrade.enabled",
                  "false",
                  "providence.enabled",
                  "false",
                  "planning.realisticProgression",
                  "true",
                  "planning.hutProcurement",
                  "true",
                  "strategy.mode",
                  "auto",
                  "strategy.allowSpending",
                  "true",
                  "strategy.allowPlacement",
                  "false",
                  "strategy.allowUpgrades",
                  "false"
               )
               .entrySet()) {
               setting(test, colony, setting.getKey(), setting.getValue());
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
            builderWorker.setPaused(true);
            builderWorker.setSaturation(20.0);
            ((AbstractEntityCitizen)builderWorker.getEntity().orElseThrow()).setNoAi(true);
            WorkOrderBuilding order = WorkOrderBuilding.create(WorkOrderType.BUILD, builder);
            colony.getWorkManager().addWorkOrder(order, true);
            order.setClaimedBy(builder.getID());
            builder.setWorkOrder(order);
            BuildingResourcesModule bill = (BuildingResourcesModule)builder.getModule(BuildingModules.BUILDING_RESOURCES);
            bill.resetNeededResources();
            bill.addNeededResource(new ItemStack(Items.OAK_LOG), 1);
            TileEntityRack rack = (TileEntityRack)level.getBlockEntity(center);
            clear(rack.getInventory());
            clear(((TileEntityRack)level.getBlockEntity(builder.getID())).getInventory());
            rack.getInventory().setStackInSlot(0, new ItemStack(Items.WHEAT, 2));
            BlockPos table = center.east();
            level.setBlockAndUpdate(table, Blocks.CRAFTING_TABLE.defaultBlockState());
            rack.getPersistentData().putLong("colonyautopilot:founding_table", table.asLong());
            rack.getPersistentData().putBoolean("colonyautopilot:founding_supplies_turn", false);
            rack.getPersistentData().putLong("colonyautopilot:next_forage", 0L);
            rack.getPersistentData().putLong("colonyautopilot:next_specialist_tools", 0L);
            rack.setChanged();
            BlockPos soil = center.offset(42, -1, 0);
            BlockPos stand = soil.west().above();
            level.setBlockAndUpdate(soil, (BlockState)Blocks.FARMLAND.defaultBlockState().setValue(FarmBlock.MOISTURE, 7));
            level.setBlockAndUpdate(soil.above(), (BlockState)Blocks.WHEAT.defaultBlockState().setValue(CropBlock.AGE, 7));
            level.setBlockAndUpdate(soil.east(), Blocks.WATER.defaultBlockState());
            rack.getPersistentData().putLongArray("colonyautopilot:founding_wheat_plots", new long[]{soil.asLong()});
            BlockPos tree = center.offset(22, 0, -20);

            for (int y = 0; y < 3; y++) {
               level.setBlockAndUpdate(tree.above(y), Blocks.OAK_LOG.defaultBlockState());
            }

            for (BlockPos at : BlockPos.betweenClosed(tree.offset(-1, 3, -1), tree.offset(1, 3, 1))) {
               level.setBlockAndUpdate(
                  at, (BlockState)((BlockState)Blocks.OAK_LEAVES.defaultBlockState().setValue(LeavesBlock.PERSISTENT, false)).setValue(LeavesBlock.DISTANCE, 1)
               );
            }

            test.assertTrue(
               Math.abs(tree.getX() - center.getX()) <= 24
                  && Math.abs(tree.getZ() - center.getZ()) <= 24
                  && IColonyManager.getInstance().getColonyByPosFromWorld(level, tree) == colony
                  && level.isPositionEntityTicking(tree)
                  && !hall.isInBuilding(tree)
                  && !builder.isInBuilding(tree)
                  && (Boolean)method("ForesterGrove", "isTree", ServerLevel.class, IColony.class, int.class, int.class, int.class)
                     .invoke(null, level, colony, tree.getX(), tree.getY() + 2, tree.getZ()),
               "SETUP_UNREPRODUCED: the declared native tree must be claimed, active, outside buildings and admitted in the actual initial 24-column timber window"
            );
            ICitizenData person = colony.getCitizenManager().createAndRegisterCivilianData();
            colony.getCitizenManager().spawnOrCreateCivilian(person, level, List.of(stand), true);
            AbstractEntityCitizen actor = (AbstractEntityCitizen)person.getEntity().orElseThrow();
            actor.setPersistenceRequired();
            actor.setPos(Vec3.atBottomCenterOf(stand));
            actor.setOnGround(true);

            for (ICitizenData citizen : colony.getCitizenManager().getCitizens()) {
               clear(citizen.getInventory());
               citizen.setPaused(citizen != person);
               citizen.getEntity().ifPresent(e -> {
                  ((EntityCitizen)e).getCitizenAI().setTickRate(0);
                  e.setPersistenceRequired();
               });
            }

            person.setSaturation(12.0);
            person.getInventory().setStackInSlot(0, new ItemStack(Items.WHEAT_SEEDS, 8));
            person.getInventory().setStackInSlot(1, new ItemStack(Items.WOODEN_HOE));
            person.getInventory().setStackInSlot(2, new ItemStack(Items.WOODEN_AXE));
            test.assertTrue(
               !hall.isInBuilding(soil)
                  && IColonyManager.getInstance().getColonyByPosFromWorld(level, soil) == colony
                  && Math.abs(soil.getX() - hall.getID().getX()) > 32,
               "SETUP_UNREPRODUCED: registered crop must be a claimed strict distant grain plot"
            );
            test.assertTrue(
               total(colony, rack, Items.WHEAT) == 2 && total(colony, rack, Items.BREAD) == 0 && count(person.getInventory(), Items.WHEAT) == 0,
               "SETUP_UNREPRODUCED: no preseeded carried wheat or loaf may substitute for paid harvest"
            );
            FoundingGrainReturnGameTest.Scene scene = new FoundingGrainReturnGameTest.Scene(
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
               actor,
               soil,
               tree,
               actor.getUUID(),
               actor.getId(),
               () -> cleanup.accept(true)
            );
            test.runAfterDelay(
               20L,
               () -> {
                  try {
                     test.assertTrue(
                        (Boolean)method("WorkstationWalk", "activeDryFooting", ServerLevel.class, AbstractEntityCitizen.class).invoke(null, level, actor),
                        "SETUP_UNREPRODUCED: real native worker must settle on active dry support before harvest"
                     );
                     setting(test, colony, "growth.enabled", "true");
                     FoundingGrainReturnGameTest.Progress progress = new FoundingGrainReturnGameTest.Progress(scene);
                     FoundingMovementAudit audit = FoundingMovementAudit.start(test, colony, true, "paid-grain-return");
                     audit.onObservedTick(observed -> observe(scene, progress, observed));
                     observe(scene, progress, audit);
                     test.assertTrue(progress.harvestAt >= 0L, "SETUP_UNREPRODUCED: the real in-reach native harvest must occur on its first production call");
                  } catch (Throwable e) {
                     scene.close().run();
                     throw failure(e);
                  }
               }
            );
         } catch (Throwable e) {
            cleanup.accept(true);
            throw failure(e);
         }
      } else {
         test.assertTrue(waited < 120, "SETUP_UNREPRODUCED: declared grain fixture chunks/structure pack did not become active");
         test.runAfterDelay(5L, () -> {
            try {
               start(test, waited + 5);
            } catch (Exception e) {
               throw failure(e);
            }
         });
      }
   }

   private static void observe(FoundingGrainReturnGameTest.Scene s, FoundingGrainReturnGameTest.Progress p, FoundingMovementAudit audit) {
      try {
         p.ticks++;
         AbstractEntityCitizen actor = s.actor();
         InventoryCitizen bag = actor.getCitizenData().getInventory();
         long now = s.level().getGameTime();
         p.walked = p.walked + actor.position().distanceTo(p.previous);
         p.previous = actor.position();
         s.test()
            .assertTrue(p.ticks < 3000, "UNREPRODUCED_OR_LIVENESS_FAILURE: finite paid grain path did not finish; phase=" + p.phase + " action=" + p.action);
         s.test()
            .assertTrue(
               actor.isAlive()
                  && actor.getId() == s.actorId()
                  && actor.getUUID().equals(s.actorUuid())
                  && actor.getCitizenData().getJob() == null
                  && actor.getCitizenData().getWorkBuilding() == null,
               "The exact original unassigned harvester must retain its native identity and assignment"
            );
         s.test()
            .assertTrue(
               s.builderWorker().getJob() == s.builderJob()
                  && s.builderWorker().getWorkBuilding() == s.builder()
                  && s.builderWorker().isPaused()
                  && s.builder().getWorkOrder() == s.order()
                  && s.order().getClaimedBy().equals(s.builder().getID()),
               "Food arbitration must preserve the existing Builder job, pause, order and native claim"
            );
         s.test()
            .assertTrue(
               !actor.isInWater() && s.level().isPositionEntityTicking(actor.blockPosition()),
               "The real paid grain worker must stay dry and native entity ticking"
            );
         if (p.harvestAt < 0L && count(bag, Items.WHEAT) == 1) {
            recordHarvest(s, p);
         }

         if (p.harvestAt < 0L) {
            s.test()
               .assertTrue(
                  total(s.colony(), s.rack(), Items.WHEAT) == 2 && total(s.colony(), s.rack(), Items.BREAD) == 0,
                  "Only the native crop transaction may create the third wheat"
               );
         } else if (p.ateAt < 0L
            && (p.bakedAt < 0L || total(s.colony(), s.rack(), Items.BREAD) != 0 || !(actor.getCitizenData().getSaturation() > p.hungerBeforeMeal + 4.0))) {
            s.test()
               .assertTrue(
                  total(s.colony(), s.rack(), Items.WHEAT) + 3 * total(s.colony(), s.rack(), Items.BREAD) == 3,
                  "Actual harvested grain must be conserved through physical return and the registered three-wheat loaf recipe"
               );
         }

         if (p.phase == FoundingGrainReturnGameTest.Phase.HARVEST) {
            if (p.ticks % 20 == 1 && !FoundingFood.ownsMovement(actor)) {
               p.action = (String)method("FoundingGrain", "work", IColony.class, ServerLevel.class, IBuilding.class, AbstractEntityCitizen.class)
                  .invoke(null, s.colony(), s.level(), s.hall(), actor);
               if (count(bag, Items.WHEAT) == 1) {
                  recordHarvest(s, p);
               }
            }
         } else if (p.phase == FoundingGrainReturnGameTest.Phase.WAIT_FOR_RUNNING_GRAIN_GOAL) {
            WrappedGoal goal = forage(actor);
            s.test().assertTrue(now - p.harvestAt < 10L, "SETUP_UNREPRODUCED: post-harvest grain goal must actually run before declared interruption");
            if (goal != null && goal.isRunning() && field(goal, "grainJourney") != null) {
               p.harvestedGoal = goal.getGoal();
               p.pausedAt = now;
               actor.getCitizenData().setPaused(true);
               p.phase = FoundingGrainReturnGameTest.Phase.PAUSED;
               LogUtils.getLogger()
                  .info("[PAID GRAIN] declaredNativePause tick={} runningGoal={} wheat={}", new Object[]{now, goal.getGoal(), count(bag, Items.WHEAT)});
            }
         } else if (p.phase == FoundingGrainReturnGameTest.Phase.PAUSED) {
            s.test()
               .assertTrue(
                  count(bag, Items.WHEAT) == 1
                     && count(s.rack().getInventory(), Items.WHEAT) == 2
                     && !actor.getPersistentData().contains("colonyautopilot:first_builder_parcel"),
                  "A declared native pause cannot spend or reassign the harvested grain"
               );
            if (now - p.pausedAt >= 8L) {
               WrappedGoal goal = forage(actor);
               s.test()
                  .assertTrue(
                     goal != null
                        && goal.getGoal() == p.harvestedGoal
                        && !goal.isRunning()
                        && field(goal, "grainJourney") == null
                        && !FoundingFood.ownsMovement(actor),
                     "SETUP_UNREPRODUCED: the native goal selector must release the actual interrupted grain goal without fixture mutation"
                  );
               actor.getCitizenData().setPaused(false);
               p.resumedAt = now;
               p.phase = FoundingGrainReturnGameTest.Phase.RETURN;
               s.test()
                  .assertTrue(
                     s.builder()
                           .getNeededResources()
                           .values()
                           .stream()
                           .anyMatch(
                              line -> line.getItemStack().is(Items.OAK_LOG)
                                 && line.getAmount() - Math.max(line.getAvailable(), 0) - line.getAmountInDelivery() == 1
                           )
                        && s.level().getBlockState(s.tree()).is(Blocks.OAK_LOG),
                     "SETUP_UNREPRODUCED: resumed dispatch must still have the declared live unpaid timber bill and untouched tree"
                  );
               p.action = dispatch(s);
               p.dispatches++;
               p.dispatchedAt = now;
               log(s, p, "first-resumed-dispatch");
               assertNoDiversion(s, p);
            }
         } else if (p.phase == FoundingGrainReturnGameTest.Phase.RETURN) {
            assertNoDiversion(s, p);
            int wheat = total(s.colony(), s.rack(), Items.WHEAT);
            int bread = total(s.colony(), s.rack(), Items.BREAD);
            if (count(bag, Items.WHEAT) == 0 && (count(s.rack().getInventory(), Items.WHEAT) == 3 || wheat == 0 && bread == 1)) {
               s.test()
                  .assertTrue(
                     (Boolean)method("HutRecipeProcurement", "inReach", ServerLevel.class, AbstractEntityCitizen.class, BlockPos.class)
                        .invoke(null, s.level(), actor, s.hall().getID()),
                     "The recorded food deposit must occur at actual native Hall interaction reach"
                  );
               p.depositedAt = now;
               p.phase = FoundingGrainReturnGameTest.Phase.MEAL;
               p.hungerBeforeMeal = actor.getCitizenData().getSaturation();
               log(s, p, "physical-Hall-deposit");
               if (wheat == 0 && bread == 1) {
                  p.bakedAt = now;
                  log(s, p, "co-observed-registered-loaf-payment");
               }
            } else if (p.ticks % 20 == 1) {
               p.action = dispatch(s);
               p.dispatches++;
               assertNoDiversion(s, p);
            }
         } else if (p.phase == FoundingGrainReturnGameTest.Phase.MEAL) {
            if (p.bakedAt < 0L && total(s.colony(), s.rack(), Items.BREAD) == 1 && total(s.colony(), s.rack(), Items.WHEAT) == 0) {
               p.bakedAt = now;
               log(s, p, "registered-loaf-payment");
            }

            if (p.bakedAt >= 0L && total(s.colony(), s.rack(), Items.BREAD) == 0 && actor.getCitizenData().getSaturation() > p.hungerBeforeMeal + 4.0) {
               p.ateAt = now;
               p.phase = FoundingGrainReturnGameTest.Phase.SETTLE;
               log(s, p, "actual-feeding");
            } else if (p.ticks % 20 == 1) {
               p.action = dispatch(s);
               p.dispatches++;
            }
         } else if (p.phase == FoundingGrainReturnGameTest.Phase.SETTLE && ++p.settled >= 12) {
            s.test()
               .assertTrue(
                  p.walked > 30.0
                     && p.harvestAt < p.pausedAt
                     && p.pausedAt < p.resumedAt
                     && p.resumedAt < p.depositedAt
                     && p.depositedAt <= p.bakedAt
                     && p.bakedAt < p.ateAt,
                  "The independent actual harvest, declared interruption, physical walk, deposit, loaf and feeding milestones must occur in order"
               );
            audit.finish();
            LogUtils.getLogger()
               .info(
                  "[PAID GRAIN] PASS harvested=1 declaredHallWheat=2 matureCropInput=1 declaredPause=true noPreseededCarriedWheat=true harvestAt={} pauseAt={} resumeAt={} depositAt={} bakeAt={} ateAt={} walked={} dispatches={} actorUuid={}",
                  new Object[]{p.harvestAt, p.pausedAt, p.resumedAt, p.depositedAt, p.bakedAt, p.ateAt, p.walked, p.dispatches, s.actorUuid()}
               );
            s.close().run();
            s.test().succeed();
            return;
         }

         if (p.ticks % 100 == 0) {
            log(s, p, "periodic");
         }
      } catch (Throwable e) {
         audit.finish();
         s.close().run();
         throw failure(e);
      }
   }

   private static void recordHarvest(FoundingGrainReturnGameTest.Scene s, FoundingGrainReturnGameTest.Progress p) {
      BlockState crop = s.level().getBlockState(s.soil().above());
      s.test()
         .assertTrue(
            crop.is(Blocks.WHEAT)
               && !((CropBlock)crop.getBlock()).isMaxAge(crop)
               && count(s.rack().getInventory(), Items.WHEAT) == 2
               && count(s.actor().getCitizenData().getInventory(), Items.WHEAT_SEEDS) >= 7,
            "Actual harvest must remove the declared ripe state, insert one native wheat and pay replant seed before interruption"
         );
      p.harvestAt = s.level().getGameTime();
      p.phase = FoundingGrainReturnGameTest.Phase.WAIT_FOR_RUNNING_GRAIN_GOAL;
      LogUtils.getLogger()
         .info(
            "[PAID GRAIN] actualHarvest tick={} actor={} position={} crop={} wheat=1 HallWheat=2 action={}",
            new Object[]{p.harvestAt, s.actor().getId(), s.actor().position(), crop, p.action}
         );
   }

   private static void assertNoDiversion(FoundingGrainReturnGameTest.Scene s, FoundingGrainReturnGameTest.Progress p) throws Exception {
      if (count(s.actor().getCitizenData().getInventory(), Items.WHEAT) != 0) {
         WrappedGoal goal = forage(s.actor());
         Object raw = goal == null ? null : field(goal, "raw");
         boolean timber = raw != null && raw.toString().equals("TIMBER") && field(goal, "bush") != null && goal.getGoal().canUse();
         boolean parcel = s.actor().getPersistentData().contains("colonyautopilot:first_builder_parcel");
         boolean newMaterial = s.actor().getPersistentData().contains("colonyautopilot:founding_log");
         s.test()
            .assertTrue(
               !timber && !parcel && !newMaterial,
               "PAID_GRAIN_DIVERTED_BEFORE_RETURN: real harvested wheat received new unpaid TIMBER/material authority after native goal release; action="
                  + p.action
                  + " raw="
                  + raw
                  + " goal="
                  + (goal == null ? null : goal.getGoal())
                  + " parcel="
                  + parcel
                  + " material="
                  + newMaterial
            );
         s.test().assertTrue(s.level().getBlockState(s.tree()).is(Blocks.OAK_LOG), "Paid food must return before the new unrelated construction tree is cut");
      }
   }

   private static void log(FoundingGrainReturnGameTest.Scene s, FoundingGrainReturnGameTest.Progress p, String event) throws Exception {
      WrappedGoal goal = forage(s.actor());
      LogUtils.getLogger()
         .info(
            "[PAID GRAIN] event={} tick={} elapsed={} phase={} position={} velocity={} onGround={} saturation={} carriedWheat={} HallWheat={} bread={} nativeAI={} running={} goal={} raw={} journey={} action={}",
            new Object[]{
               event,
               s.level().getGameTime(),
               s.level().getGameTime() - p.began,
               p.phase,
               s.actor().position(),
               s.actor().getDeltaMovement(),
               s.actor().onGround(),
               s.actor().getCitizenData().getSaturation(),
               count(s.actor().getCitizenData().getInventory(), Items.WHEAT),
               count(s.rack().getInventory(), Items.WHEAT),
               total(s.colony(), s.rack(), Items.BREAD),
               ((EntityCitizen)s.actor()).getCitizenAI().getState(),
               goal != null && goal.isRunning(),
               goal == null ? null : goal.getGoal(),
               goal == null ? null : field(goal, "raw"),
               goal == null ? null : field(goal, "grainJourney"),
               p.action
            }
         );
   }

   private static WrappedGoal forage(AbstractEntityCitizen actor) {
      return actor.goalSelector
         .getAvailableGoals()
         .stream()
         .filter(g -> g.getGoal().getClass().getName().equals("com.backwards.colonyautopilot.FoundingFood$ForageTrip"))
         .findFirst()
         .orElse(null);
   }

   private static Object field(WrappedGoal goal, String name) throws Exception {
      Field f = goal.getGoal().getClass().getDeclaredField(name);
      f.setAccessible(true);
      return f.get(goal.getGoal());
   }

   private static String dispatch(FoundingGrainReturnGameTest.Scene s) throws Exception {
      return (String)method("HutRecipeProcurement", "supplyFirstBuilder", IColony.class, ServerLevel.class).invoke(null, s.colony(), s.level());
   }

   private static int total(IColony colony, TileEntityRack rack, Item item) {
      return count(rack.getInventory(), item) + colony.getCitizenManager().getCitizens().stream().mapToInt(c -> count(c.getInventory(), item)).sum();
   }

   private static int count(IItemHandler bag, Item item) {
      int n = 0;

      for (int slot = 0; slot < bag.getSlots(); slot++) {
         ItemStack stack = bag.getStackInSlot(slot);
         if (stack.is(item)) {
            n += stack.getCount();
         }
      }

      return n;
   }

   private static void clear(IItemHandlerModifiable bag) {
      for (int slot = 0; slot < bag.getSlots(); slot++) {
         bag.setStackInSlot(slot, ItemStack.EMPTY);
      }
   }

   private static Method method(String owner, String name, Class<?>... args) throws Exception {
      Method m = Class.forName("com.backwards.colonyautopilot." + owner).getDeclaredMethod(name, args);
      m.setAccessible(true);
      return m;
   }

   private static void setting(GameTestHelper test, IColony colony, String key, String value) {
      test.assertTrue(ColonySettings.set(colony, ColonySettings.key(key), value, "GameTest", false) == null, "Invalid finite grain setting: " + key);
   }

   private static RuntimeException failure(Throwable e) {
      Throwable cause = e;

      while (cause.getCause() != null && cause.getCause() != cause) {
         cause = cause.getCause();
      }

      LogUtils.getLogger().error("PAID GRAIN fixture failure: {}", cause.toString(), e);
      return new IllegalStateException("Native paid grain control failed: " + cause, e);
   }

   private enum Phase {
      HARVEST,
      WAIT_FOR_RUNNING_GRAIN_GOAL,
      PAUSED,
      RETURN,
      MEAL,
      SETTLE;
   }

   private static final class Progress {
      FoundingGrainReturnGameTest.Phase phase = FoundingGrainReturnGameTest.Phase.HARVEST;
      long began;
      long harvestAt = -1L;
      long pausedAt = -1L;
      long resumedAt = -1L;
      long dispatchedAt = -1L;
      long depositedAt = -1L;
      long bakedAt = -1L;
      long ateAt = -1L;
      int ticks;
      int dispatches;
      int settled;
      String action = "initial";
      double hungerBeforeMeal = Double.NaN;
      double walked;
      Vec3 previous;
      Object harvestedGoal;

      Progress(FoundingGrainReturnGameTest.Scene s) {
         this.began = s.level().getGameTime();
         this.previous = s.actor().position();
      }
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
      AbstractEntityCitizen actor,
      BlockPos soil,
      BlockPos tree,
      UUID actorUuid,
      int actorId,
      Runnable close
   ) {
   }
}
