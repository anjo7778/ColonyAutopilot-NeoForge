package fixture;

import com.backwards.colonyautopilot.ColonySettings;
import com.backwards.colonyautopilot.FoundingFood;
import com.ldtteam.structurize.storage.StructurePacks;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.permissions.Action;
import com.minecolonies.api.entity.citizen.AbstractEntityCitizen;
import com.minecolonies.core.colony.Colony;
import com.minecolonies.core.colony.buildings.modules.MinimumStockModule;
import com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingBuilder;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingFarmer;
import com.minecolonies.core.colony.jobs.JobFarmer;
import com.minecolonies.core.colony.permissions.Permissions;
import com.minecolonies.core.entity.citizen.EntityCitizen;
import com.minecolonies.core.tileentities.TileEntityRack;
import com.mojang.authlib.GameProfile;
import com.mojang.logging.LogUtils;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.Map.Entry;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestInfo;
import net.minecraft.gametest.framework.GameTestListener;
import net.minecraft.gametest.framework.GameTestRunner;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Tuple;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.item.Item;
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

@GameTestHolder("colonyautopilot_harvest_priority")
@PrefixGameTestTemplate(false)
public final class FoundingHarvestPriorityGameTest {
   private static final Map<AbstractEntityCitizen, FoundingHarvestPriorityGameTest.DepositWatch> depositWatches = new IdentityHashMap<>();

   @GameTest(template = "colony", batch = "founding_carried_harvest", timeoutTicks = 2000)
   public static void ordinaryFarmerHarvestFeedsTheHallDespiteNearerCook(GameTestHelper test) throws Exception {
      BlockPos at = test.absolutePos(new BlockPos(42000, 80, 10));

      for (int x = at.getX() - 32 >> 4; x <= at.getX() + 40 >> 4; x++) {
         for (int z = at.getZ() - 32 >> 4; z <= at.getZ() + 32 >> 4; z++) {
            test.getLevel().getChunk(x, z);
            test.getLevel().setChunkForced(x, z, true);
         }
      }

      if (StructurePacks.getStructurePack("Caledonia") != null && test.getLevel().isPositionEntityTicking(at)) {
         final FoundingHarvestPriorityGameTest.Scene scene = scene(test, at);
         FoundingHarvestPriorityGameTest.State state = new FoundingHarvestPriorityGameTest.State(scene.actor().position());
         depositWatches.put(scene.actor(), new FoundingHarvestPriorityGameTest.DepositWatch(scene, state));
         test.testInfo.addListener(new GameTestListener() {
            public void testStructureLoaded(GameTestInfo info) {
            }

            public void testPassed(GameTestInfo info, GameTestRunner runner) {
               FoundingHarvestPriorityGameTest.depositWatches.remove(scene.actor());
            }

            public void testFailed(GameTestInfo info, GameTestRunner runner) {
               FoundingHarvestPriorityGameTest.depositWatches.remove(scene.actor());
            }

            public void testAddedForRerun(GameTestInfo before, GameTestInfo after, GameTestRunner runner) {
               FoundingHarvestPriorityGameTest.depositWatches.remove(scene.actor());
            }
         });
         test.assertTrue(
            scene.person().getJob() instanceof JobFarmer
               && scene.person().getWorkBuilding() == scene.farm()
               && scene.helper().getWorkBuilding() == scene.builder()
               && !scene.builder().hasWorkOrder(),
            "The carrier and nearer cook must retain real native Farmer and idle Builder jobs"
         );
         test.assertTrue(
            ((AbstractEntityCitizen)scene.helper().getEntity().orElseThrow()).blockPosition().distSqr(scene.hall().getID())
               < scene.actor().blockPosition().distSqr(scene.hall().getID()),
            "The empty-handed cook must actually be closer"
         );
         test.assertTrue(
            !parcel(scene.actor())
               && !carrying(scene.actor())
               && count(scene.person().getInventory(), Items.WHEAT) == 3
               && count(scene.farmRack().getInventory(), Items.WHEAT) == 0
               && count(scene.hallRack().getInventory(), Items.WHEAT) == 0,
            "Only the native Farmer's ordinary, unreserved bag harvest may fund this meal"
         );

         for (Action permission : List.of(Action.OPEN_CONTAINER, Action.BREAK_BLOCKS, Action.PLACE_BLOCKS, Action.RIGHTCLICK_BLOCK)) {
            test.assertTrue(
               scene.colony().getPermissions().hasPermission(scene.owner(), permission), "Fixture owner needs the actual permission: " + permission
            );
         }

         boolean reviewedBefore = scene.actor().getPersistentData().contains("colonyautopilot:last_forage_turn");
         state.action = review(scene);
         LogUtils.getLogger()
            .info(
               "[HARVEST PRIORITY] selection time={} reviewedBefore={} recordedAfter={} recordedTime={} farmerPaused={} farmerAsleep={} farmerNativeState={} helperNativeState={} firstAction={}",
               new Object[]{
                  scene.level().getGameTime(),
                  reviewedBefore,
                  scene.actor().getPersistentData().contains("colonyautopilot:last_forage_turn"),
                  scene.actor().getPersistentData().getLong("colonyautopilot:last_forage_turn"),
                  scene.person().isPaused(),
                  scene.person().isAsleep(),
                  ((EntityCitizen)scene.actor()).getCitizenAI().getState(),
                  ((EntityCitizen)scene.helper().getEntity().orElseThrow()).getCitizenAI().getState(),
                  state.action
               }
            );
         test.assertTrue(
            scene.actor().getPersistentData().contains("colonyautopilot:last_forage_turn")
               && scene.actor().getPersistentData().getLong("colonyautopilot:last_forage_turn") == scene.level().getGameTime()
               && scene.person().getSaturation() == 4.0
               && count(scene.person().getInventory(), Items.WHEAT) == 3,
            "The real review must select the hungry Farmer and preserve the distant wheat before arrival: " + state.action
         );
         test.assertTrue(
            state.action != null
               && FoundingFood.ownsMealMovement(scene.actor())
               && !FoundingFood.ownsMealMovement((AbstractEntityCitizen)scene.helper().getEntity().orElseThrow()),
            "The eligible Farmer's existing harvest must own the actual Hall return before an empty cook: " + state.action
         );
         LogUtils.getLogger()
            .info(
               "[HARVEST PRIORITY] first actual review={} carrierMeal={} helperMeal={} carrier={} helper={}",
               new Object[]{
                  state.action,
                  FoundingFood.ownsMealMovement(scene.actor()),
                  FoundingFood.ownsMealMovement((AbstractEntityCitizen)scene.helper().getEntity().orElseThrow()),
                  scene.actor().position(),
                  ((AbstractEntityCitizen)scene.helper().getEntity().orElseThrow()).position()
               }
            );
         FoundingMovementAudit audit = FoundingMovementAudit.start(test, scene.colony(), true);
         audit.onObservedTick(observed -> tick(test, scene, state, observed));
      } else {
         test.runAfterDelay(10L, () -> {
            try {
               ordinaryFarmerHarvestFeedsTheHallDespiteNearerCook(test);
            } catch (Exception e) {
               throw new IllegalStateException(e);
            }
         });
      }
   }

   @GameTest(template = "colony", batch = "founding_carried_harvest_reservations", timeoutTicks = 400)
   public static void nativeGrainReserveAndExistingReturnKeepTheFarmersHarvestOwned(GameTestHelper test) throws Exception {
      control(
         test,
         256,
         s -> {
            MinimumStockModule reserve = (MinimumStockModule)s.farm().getModule(MinimumStockModule.class);
            test.assertTrue(reserve != null, "The actual Farmer must expose native minimum stock");
            reserve.addMinimumStock(new ItemStack(Items.WHEAT), 1);
            test.assertTrue(
               s.farm()
                  .getRequiredItemsAndAmount()
                  .entrySet()
                  .stream()
                  .anyMatch(e -> ((Predicate)e.getKey()).test(new ItemStack(Items.WHEAT)) && (Integer)((Tuple)e.getValue()).getA() == 64),
               "The native minimum-stock entry must retain 64 real wheat"
            );
            retained(test, s, 3, "native Farmer grain reserve");
            reserve.removeMinimumStock(new ItemStack(Items.WHEAT));
            Object existing = method("FoundingGrain", "work", IColony.class, ServerLevel.class, IBuilding.class, AbstractEntityCitizen.class)
               .invoke(null, s.colony(), s.level(), s.hall(), s.actor());
            test.assertTrue(
               existing != null && FoundingFood.ownsMealMovement(s.actor()) && !carrying(s.actor()) && count(s.person().getInventory(), Items.WHEAT) == 3,
               "The existing ordinary grain handler must already own a real unpaid walk"
            );
            List<Goal> goals = s.actor().goalSelector.getAvailableGoals().stream().map(entry -> entry.getGoal()).toList();
            String action = reviewFarmer(test, s);
            test.assertTrue(
               !carrying(s.actor())
                  && FoundingFood.ownsMealMovement(s.actor())
                  && s.actor().goalSelector.getAvailableGoals().stream().map(entry -> entry.getGoal()).toList().equals(goals)
                  && count(s.person().getInventory(), Items.WHEAT) == 3
                  && count(s.hallRack().getInventory(), Items.WHEAT) == 0,
               "A food review must retain the existing grain return owner and every carried item: " + action
            );
            preserved(test, s);
         }
      );
   }

   @GameTest(template = "colony", batch = "founding_carried_harvest_authority", timeoutTicks = 400)
   public static void liveAuthorityReturnsOnlyTheExportableCarriedSurplus(GameTestHelper test) throws Exception {
      control(
         test,
         512,
         s -> {
            s.actor().setPos(Vec3.atBottomCenterOf(s.hall().getID().east(3)));
            s.person().getInventory().setStackInSlot(0, new ItemStack(Items.WHEAT, 64));
            s.person().getInventory().setStackInSlot(3, new ItemStack(Items.WHEAT, 3));
            MinimumStockModule reserve = (MinimumStockModule)s.farm().getModule(MinimumStockModule.class);
            reserve.addMinimumStock(new ItemStack(Items.WHEAT), 1);
            Permissions rights = s.colony().getPermissions();
            rights.setPermission(rights.getRankOwner(), Action.OPEN_CONTAINER, false);

            try {
               retained(test, s, 67, "withdrawn native container permission");
            } finally {
               rights.setPermission(rights.getRankOwner(), Action.OPEN_CONTAINER, true);
            }

            for (IBuilding building : List.of(s.hall(), s.farm())) {
               shield(test, s, building, true);

               try {
                  retained(test, s, 67, "protected native source or Hall");
               } finally {
                  shield(test, s, building, false);
               }
            }

            setting(test, s, "strategy.enabled", "true");
            setting(test, s, "strategy.mode", "advisory");
            retained(test, s, 67, "advisory governor authority");
            setting(test, s, "strategy.mode", "auto");
            setting(test, s, "strategy.allowSpending", "false");
            Class<?> category = Class.forName("com.backwards.colonyautopilot.StrategicPolicy$Category");
            Object spending = Arrays.stream(category.getEnumConstants()).filter(value -> value.toString().equals("SPENDING")).findFirst().orElseThrow();
            test.assertTrue(
               !(Boolean)method("GovernorSettings", "permits", IColony.class, category).invoke(null, s.colony(), spending),
               "The enabled governor must actually deny spending before the carried-grain authority control"
            );
            retained(test, s, 67, "withdrawn spending authority");
            setting(test, s, "strategy.allowSpending", "true");
            String action = reviewFarmer(test, s);
            test.assertTrue(
               action != null
                  && count(s.person().getInventory(), Items.WHEAT) == 64
                  && count(s.hallRack().getInventory(), Items.WHEAT) == 3
                  && total(s, Items.WHEAT) == 67
                  && !carrying(s.actor())
                  && reserve.isStocked(new ItemStack(Items.WHEAT)),
               "The restored live review must move only the actual three-grain surplus, retaining the native 64 and original stock policy: " + action
            );
            preserved(test, s);
         }
      );
   }

   private static void control(GameTestHelper test, int offset, FoundingHarvestPriorityGameTest.Control check) throws Exception {
      BlockPos at = test.absolutePos(new BlockPos(42000 + offset, 80, 10));

      for (int x = at.getX() - 32 >> 4; x <= at.getX() + 40 >> 4; x++) {
         for (int z = at.getZ() - 32 >> 4; z <= at.getZ() + 32 >> 4; z++) {
            test.getLevel().getChunk(x, z);
            test.getLevel().setChunkForced(x, z, true);
         }
      }

      if (StructurePacks.getStructurePack("Caledonia") != null && test.getLevel().isPositionEntityTicking(at)) {
         FoundingHarvestPriorityGameTest.Scene scene = scene(test, at);

         try {
            scene.actor().setNoAi(true);
            ((AbstractEntityCitizen)scene.helper().getEntity().orElseThrow()).setNoAi(true);
            scene.level().setDayTime(6000L);
            check.run(scene);
            test.succeed();
         } finally {
            remove(scene);
         }
      } else {
         test.runAfterDelay(10L, () -> {
            try {
               control(test, offset, check);
            } catch (Exception e) {
               throw new IllegalStateException(e);
            }
         });
      }
   }

   private static String reviewFarmer(GameTestHelper test, FoundingHarvestPriorityGameTest.Scene s) throws Exception {
      s.actor().getPersistentData().putLong("colonyautopilot:last_forage_turn", s.level().getGameTime() - 200L);
      String action = review(s);
      test.assertTrue(
         s.actor().getPersistentData().getLong("colonyautopilot:last_forage_turn") == s.level().getGameTime(),
         "The actual review must select the hungry Farmer for this admission control"
      );
      return action;
   }

   private static void retained(GameTestHelper test, FoundingHarvestPriorityGameTest.Scene s, int wheat, String reason) throws Exception {
      String action = reviewFarmer(test, s);
      test.assertTrue(
         !carrying(s.actor())
            && !parcel(s.actor())
            && count(s.person().getInventory(), Items.WHEAT) == wheat
            && count(s.hallRack().getInventory(), Items.WHEAT) == 0
            && total(s, Items.WHEAT) == wheat
            && total(s, Items.BREAD) == 0,
         reason + " must keep every actual grain with its original Farmer: " + action
      );
      preserved(test, s);
   }

   private static void preserved(GameTestHelper test, FoundingHarvestPriorityGameTest.Scene s) {
      test.assertTrue(
         s.person().getJob() == s.farmerJob()
            && s.person().getWorkBuilding() == s.farm()
            && s.helper().getJob() == s.helperJob()
            && s.helper().getWorkBuilding() == s.builder()
            && total(s, Items.WHEAT_SEEDS) == 64
            && total(s, Items.WOODEN_HOE) == 1,
         "Carried-harvest admission must preserve both native jobs, all planting seeds, and the actual hoe"
      );
   }

   private static void shield(GameTestHelper test, FoundingHarvestPriorityGameTest.Scene s, IBuilding building, boolean protect) throws Exception {
      test.assertTrue(
         (Boolean)method("DashboardSiteSettings", "setBuilding", IColony.class, BlockPos.class, ResourceLocation.class, boolean.class)
            .invoke(null, s.colony(), building.getID(), BuiltInRegistries.BLOCK.getKey(building.getBuildingType().getBuildingBlock()), protect),
         "The actual native building protection must change"
      );
   }

   private static void setting(GameTestHelper test, FoundingHarvestPriorityGameTest.Scene s, String key, String value) {
      test.assertTrue(ColonySettings.set(s.colony(), ColonySettings.key(key), value, "GameTest", false) == null, "Could not set " + key);
   }

   private static void tick(
      GameTestHelper test, FoundingHarvestPriorityGameTest.Scene s, FoundingHarvestPriorityGameTest.State state, FoundingMovementAudit audit
   ) {
      boolean finished = false;

      try {
         s.level().setDayTime(6000L);
         s.colony().getPackageManager().getCloseSubscribers().add(s.owner());
         Vec3 current = s.actor().position();
         state.walked = state.walked + current.distanceTo(state.previous);
         state.previous = current;
         int hall = count(s.hallRack().getInventory(), Items.WHEAT);
         int bag = count(s.person().getInventory(), Items.WHEAT);
         test.assertTrue(state.depositFailure == null, "The actual grain transaction must conserve its original owner and reach: " + state.depositFailure);
         if ((hall == 3 || state.deposit != null) && !state.delivered) {
            test.assertTrue(
               state.deposit != null && bag == 0 && state.walked > 18.0 && state.deposit.walked() > 18.0,
               "The original three wheat need a directly observed in-reach Farmer transaction after a real walk"
            );
            LogUtils.getLogger()
               .info(
                  "[HARVEST PRIORITY] observed exact deposit tick={} transactionReach={} postTickReach={} walkedAtDeposit={} walkedNow={}",
                  new Object[]{state.deposit.tick(), state.deposit.inReach(), inReach(s, s.actor(), s.hall().getID()), state.deposit.walked(), state.walked}
               );
            state.delivered = true;
         }

         int wheat = total(s, Items.WHEAT);
         int bread = total(s, Items.BREAD);
         if (wheat == 0 && !state.baked) {
            test.assertTrue(state.delivered && bread == 1, "Only the observed, delivered three wheat may pay for one loaf");
            state.baked = true;
         }

         test.assertTrue(
            wheat == 3 && bread == 0 || wheat == 0 && bread <= 1 && state.baked,
            "The finite harvest must conserve three wheat until exactly one real recipe spends it: wheat=" + wheat + " bread=" + bread
         );
         test.assertTrue(
            s.person().getJob() == s.farmerJob()
               && s.person().getWorkBuilding() == s.farm()
               && s.helper().getJob() == s.helperJob()
               && s.helper().getWorkBuilding() == s.builder(),
            "Returning harvest and making food must preserve both native jobs"
         );
         test.assertTrue(
            total(s, Items.WHEAT_SEEDS) == 64 && total(s, Items.WOODEN_HOE) == 1, "The food handoff must retain the Farmer's planting seeds and tool"
         );
         if (!(s.person().getSaturation() > 4.0)) {
            if (state.ticks % 40 == 0) {
               state.action = review(s);
            }

            if (state.ticks % 200 == 0) {
               LogUtils.getLogger()
                  .info(
                     "[HARVEST PRIORITY] tick={} action={} carrier={} helper={} wheatBag={} wheatHall={} wheatFarm={} bread={} sat={} carrierMeal={} helperMeal={}",
                     new Object[]{
                        state.ticks,
                        state.action,
                        current,
                        ((AbstractEntityCitizen)s.helper().getEntity().orElseThrow()).position(),
                        bag,
                        hall,
                        count(s.farmRack().getInventory(), Items.WHEAT),
                        bread,
                        s.person().getSaturation(),
                        FoundingFood.ownsMealMovement(s.actor()),
                        FoundingFood.ownsMealMovement((AbstractEntityCitizen)s.helper().getEntity().orElseThrow())
                     }
                  );
            }

            test.assertTrue(
               ++state.ticks < 1800,
               "Actual review did not use the Farmer's sufficient ordinary grain: "
                  + state.action
                  + " bag="
                  + bag
                  + " Hall="
                  + hall
                  + " Farm="
                  + count(s.farmRack().getInventory(), Items.WHEAT)
                  + " at="
                  + current
            );
            return;
         }

         test.assertTrue(
            state.delivered && state.baked && wheat == 0 && bread == 0, "The hungry Farmer must eat the one loaf funded by its original real harvest"
         );
         audit.finish();
         finished = true;
         LogUtils.getLogger()
            .info(
               "[HARVEST PRIORITY] PASS native review -> actual Farmer walk -> Hall3 -> paid loaf1 -> Farmer ate; ticks={} walked={} native jobs retained, seed64/hoe1 conserved",
               state.ticks,
               state.walked
            );
         test.succeed();
      } catch (Throwable failure) {
         finished = true;
         throw failure instanceof RuntimeException r ? r : new IllegalStateException(failure);
      } finally {
         if (finished) {
            remove(s);
         }
      }
   }

   public static void depositHead(IColony colony, ServerLevel level, IBuilding hall, TileEntityRack rack, AbstractEntityCitizen actor) {
      FoundingHarvestPriorityGameTest.DepositWatch watch = depositWatches.get(actor);
      if (watch != null && watch.scene.colony() == colony && watch.scene.level() == level && watch.scene.hall() == hall && watch.scene.hallRack() == rack) {
         try {
            FoundingHarvestPriorityGameTest.Scene s = watch.scene;
            FoundingHarvestPriorityGameTest.State state = watch.state;
            watch.before = new FoundingHarvestPriorityGameTest.DepositSnapshot(
               level.getGameTime(),
               actor.position(),
               count(s.person().getInventory(), Items.WHEAT),
               count(rack.getInventory(), Items.WHEAT),
               total(s, Items.WHEAT),
               inReach(s, actor, hall.getID()),
               state.walked + actor.position().distanceTo(state.previous)
            );
         } catch (Throwable error) {
            watch.state.depositFailure = "Cannot observe transaction entry: " + error;
         }
      }
   }

   public static void depositReturn(IColony colony, ServerLevel level, IBuilding hall, TileEntityRack rack, AbstractEntityCitizen actor, String action) {
      FoundingHarvestPriorityGameTest.DepositWatch watch = depositWatches.get(actor);
      if (watch != null && watch.scene.colony() == colony && watch.scene.level() == level && watch.scene.hall() == hall && watch.scene.hallRack() == rack) {
         FoundingHarvestPriorityGameTest.DepositSnapshot before = watch.before;
         watch.before = null;
         if (before != null) {
            try {
               FoundingHarvestPriorityGameTest.Scene s = watch.scene;
               FoundingHarvestPriorityGameTest.State state = watch.state;
               int bag = count(s.person().getInventory(), Items.WHEAT);
               int stored = count(rack.getInventory(), Items.WHEAT);
               if (bag == before.bag() && stored == before.hall()) {
                  return;
               }

               boolean currentReach = inReach(s, actor, hall.getID());
               boolean exact = before.bag() == 3
                  && before.hall() == 0
                  && before.total() == 3
                  && bag == 0
                  && stored == 3
                  && total(s, Items.WHEAT) == 3
                  && before.inReach()
                  && currentReach
                  && level.getGameTime() == before.tick()
                  && actor.position().equals(before.position())
                  && actor == s.person().getEntity().orElse(null)
                  && s.person().getJob() == s.farmerJob()
                  && s.person().getWorkBuilding() == s.farm()
                  && state.deposit == null;
               if (!exact) {
                  state.depositFailure = "Unexpected exact Farmer/Hall transfer: before="
                     + before
                     + " afterBag="
                     + bag
                     + " afterHall="
                     + stored
                     + " currentReach="
                     + currentReach
                     + " action="
                     + action;
                  return;
               }

               state.deposit = before;
               LogUtils.getLogger()
                  .info(
                     "[HARVEST PRIORITY] exact transaction tick={} actor={} position={} inReach={} bag3to0 Hall0to3 walked={} action={}",
                     new Object[]{before.tick(), actor.getUUID(), before.position(), currentReach, before.walked(), action}
                  );
            } catch (Throwable error) {
               watch.state.depositFailure = "Cannot observe transaction return: " + error;
            }
         }
      }
   }

   private static FoundingHarvestPriorityGameTest.Scene scene(GameTestHelper test, BlockPos at) throws Exception {
      ServerLevel level = test.getLevel();
      FakePlayer owner = FakePlayerFactory.get(level, new GameProfile(UUID.randomUUID(), "HarvestPriority"));
      owner.setPos(Vec3.atBottomCenterOf(at));
      level.addNewPlayer(owner);
      Colony colony = (Colony)IColonyManager.getInstance().createColony(level, at, owner, "Native carried harvest", "Caledonia");
      test.assertTrue(colony != null, "Could not register the native carried-harvest colony");
      NativeCoordinatedSiteGameTests.prepareGround(test, colony, at);

      for (BlockPos pos : BlockPos.betweenClosed(at.offset(-28, 0, -28), at.offset(36, 5, 28))) {
         level.setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState());
      }

      IBuilding hall = NativeStrategicGovernorGameTests.hut(test, colony, ModBlocks.blockHutTownHall, at, "fundamentals/townhall", 0);
      BuildingFarmer farm = (BuildingFarmer)NativeStrategicGovernorGameTests.hut(
         test, colony, ModBlocks.blockHutFarmer, at.east(18), "agriculture/horticulture/farmer", 1
      );
      BuildingBuilder builder = (BuildingBuilder)NativeStrategicGovernorGameTests.hut(
         test, colony, ModBlocks.blockHutBuilder, at.west(8), "fundamentals/builder", 1
      );
      NativeStrategicGovernorGameTests.staff(test, colony, farm, (WorkerBuildingModule)farm.getModule(WorkerBuildingModule.class), at.east(24).south(4));
      NativeStrategicGovernorGameTests.staff(test, colony, builder, (WorkerBuildingModule)builder.getModule(WorkerBuildingModule.class), at.north(2));
      ICitizenData person = (ICitizenData)farm.getAllAssignedCitizen().iterator().next();
      ICitizenData helper = (ICitizenData)builder.getAllAssignedCitizen().iterator().next();
      AbstractEntityCitizen actor = (AbstractEntityCitizen)person.getEntity().orElseThrow();
      AbstractEntityCitizen helperActor = (AbstractEntityCitizen)helper.getEntity().orElseThrow();
      actor.setPos(Vec3.atBottomCenterOf(at.east(24).south(4)));
      actor.setDeltaMovement(Vec3.ZERO);
      actor.setPersistenceRequired();
      person.setSaturation(4.0);
      helperActor.setPos(Vec3.atBottomCenterOf(at.north(2)));
      helperActor.setDeltaMovement(Vec3.ZERO);
      helperActor.setPersistenceRequired();
      helper.setSaturation(20.0);
      clear(person.getInventory());
      clear(helper.getInventory());
      person.getInventory().setStackInSlot(0, new ItemStack(Items.WHEAT, 3));
      person.getInventory().setStackInSlot(1, new ItemStack(Items.WHEAT_SEEDS, 64));
      person.getInventory().setStackInSlot(2, new ItemStack(Items.WOODEN_HOE));

      for (Entry<String, String> entry : Map.of(
            "planning.realisticProgression",
            "true",
            "planning.hutProcurement",
            "true",
            "growth.enabled",
            "true",
            "providence.enabled",
            "false",
            "research.autoResearch",
            "false",
            "strategy.mode",
            "auto",
            "strategy.allowSpending",
            "true"
         )
         .entrySet()) {
         test.assertTrue(
            ColonySettings.set(colony, ColonySettings.key(entry.getKey()), entry.getValue(), "GameTest", false) == null, "Could not set " + entry.getKey()
         );
      }

      TileEntityRack hallRack = (TileEntityRack)level.getBlockEntity(hall.getID());
      TileEntityRack farmRack = (TileEntityRack)level.getBlockEntity(farm.getID());
      TileEntityRack builderRack = (TileEntityRack)level.getBlockEntity(builder.getID());
      clear(hallRack.getInventory());
      clear(farmRack.getInventory());
      clear(builderRack.getInventory());
      level.setBlockAndUpdate(at.west(), Blocks.CRAFTING_TABLE.defaultBlockState());
      hallRack.getPersistentData().putLong("colonyautopilot:founding_table", at.west().asLong());
      return new FoundingHarvestPriorityGameTest.Scene(
         level, colony, owner, hall, hallRack, farm, farmRack, builder, builderRack, person, actor, helper, person.getJob(), helper.getJob()
      );
   }

   private static String review(FoundingHarvestPriorityGameTest.Scene s) throws Exception {
      return (String)method("FoundingFood", "review", IColony.class, ServerLevel.class, IBuilding.class).invoke(null, s.colony(), s.level(), s.hall());
   }

   private static boolean carrying(AbstractEntityCitizen actor) throws Exception {
      return (Boolean)method("FoundingTimber", "carrying", AbstractEntityCitizen.class).invoke(null, actor);
   }

   private static boolean parcel(AbstractEntityCitizen actor) {
      return actor.getPersistentData().contains("colonyautopilot:first_builder_parcel");
   }

   private static boolean inReach(FoundingHarvestPriorityGameTest.Scene s, AbstractEntityCitizen actor, BlockPos at) throws Exception {
      return (Boolean)method("HutRecipeProcurement", "inReach", ServerLevel.class, AbstractEntityCitizen.class, BlockPos.class)
         .invoke(null, s.level(), actor, at);
   }

   private static int total(FoundingHarvestPriorityGameTest.Scene s, Item item) {
      return count(s.hallRack().getInventory(), item)
         + count(s.farmRack().getInventory(), item)
         + count(s.builderRack().getInventory(), item)
         + count(s.person().getInventory(), item)
         + count(s.helper().getInventory(), item);
   }

   private static int count(IItemHandler inventory, Item item) {
      int result = 0;

      for (int slot = 0; slot < inventory.getSlots(); slot++) {
         ItemStack stack = inventory.getStackInSlot(slot);
         if (stack.is(item)) {
            result += stack.getCount();
         }
      }

      return result;
   }

   private static void clear(IItemHandlerModifiable inventory) {
      for (int slot = 0; slot < inventory.getSlots(); slot++) {
         inventory.setStackInSlot(slot, ItemStack.EMPTY);
      }
   }

   private static Method method(String type, String name, Class<?>... types) throws Exception {
      Method m = Class.forName("com.backwards.colonyautopilot." + type).getDeclaredMethod(name, types);
      m.setAccessible(true);
      return m;
   }

   private static void remove(FoundingHarvestPriorityGameTest.Scene s) {
      depositWatches.remove(s.actor());
      IColonyManager.getInstance().deleteColonyByWorld(s.colony().getID(), false, s.level());
      s.owner().discard();
   }

   @FunctionalInterface
   private interface Control {
      void run(FoundingHarvestPriorityGameTest.Scene var1) throws Exception;
   }

   private record DepositSnapshot(long tick, Vec3 position, int bag, int hall, int total, boolean inReach, double walked) {
   }

   private static final class DepositWatch {
      final FoundingHarvestPriorityGameTest.Scene scene;
      final FoundingHarvestPriorityGameTest.State state;
      FoundingHarvestPriorityGameTest.DepositSnapshot before;

      DepositWatch(FoundingHarvestPriorityGameTest.Scene scene, FoundingHarvestPriorityGameTest.State state) {
         this.scene = scene;
         this.state = state;
      }
   }

   private record Scene(
      ServerLevel level,
      Colony colony,
      FakePlayer owner,
      IBuilding hall,
      TileEntityRack hallRack,
      BuildingFarmer farm,
      TileEntityRack farmRack,
      BuildingBuilder builder,
      TileEntityRack builderRack,
      ICitizenData person,
      AbstractEntityCitizen actor,
      ICitizenData helper,
      Object farmerJob,
      Object helperJob
   ) {
   }

   private static final class State {
      Vec3 previous;
      int ticks;
      double walked;
      boolean delivered;
      boolean baked;
      String action;
      String depositFailure;
      FoundingHarvestPriorityGameTest.DepositSnapshot deposit;

      State(Vec3 previous) {
         this.previous = previous;
      }
   }
}
