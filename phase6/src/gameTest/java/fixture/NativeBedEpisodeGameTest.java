package fixture;

import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.jobs.IJob;
import com.minecolonies.api.entity.ai.statemachine.states.IState;
import com.minecolonies.api.entity.ai.statemachine.tickratestatemachine.ITickRateStateMachine;
import com.minecolonies.api.entity.ai.statemachine.tickratestatemachine.TickingTransition;
import com.minecolonies.api.entity.citizen.AbstractEntityCitizen;
import com.minecolonies.api.tileentities.AbstractTileEntityColonyBuilding;
import com.minecolonies.core.colony.buildings.modules.BedHandlingModule;
import com.minecolonies.core.colony.buildings.modules.BuildingModules;
import com.minecolonies.core.colony.buildings.modules.LivingBuildingModule;
import com.minecolonies.core.entity.ai.minimal.EntityAISleep.SleepState;
import com.minecolonies.core.entity.citizen.EntityCitizen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("colonyautopilot_seating_audit")
@PrefixGameTestTemplate(false)
public final class NativeBedEpisodeGameTest {
   @GameTest(template = "colony", batch = "bed_entry_diagonal", timeoutTicks = 600)
   public static void nativeDiagonalAdjacentBedEntryHasItsOwnExactReceipt(GameTestHelper test) {
      start(test, NativeBedEpisodeGameTest.Control.ENTRY_DIAGONAL);
   }

   @GameTest(template = "colony", batch = "bed_entry_direct", timeoutTicks = 600)
   public static void directDiagonalHandlerSleepDoesNotReceiveNativeAiEntryCredit(GameTestHelper test) {
      start(test, NativeBedEpisodeGameTest.Control.ENTRY_DIRECT_DIAGONAL);
   }

   @GameTest(template = "colony", batch = "bed_entry_forged", timeoutTicks = 600)
   public static void aClaimedEntryWithoutActualNativeSleepingStateIsDenied(GameTestHelper test) {
      start(test, NativeBedEpisodeGameTest.Control.ENTRY_FORGED);
   }

   @GameTest(template = "colony", batch = "bed_entry_remote", timeoutTicks = 600)
   public static void aRemoteNativeHandlerAdjustmentCannotClaimALocalBedEntry(GameTestHelper test) {
      start(test, NativeBedEpisodeGameTest.Control.ENTRY_REMOTE);
   }

   @GameTest(template = "colony", batch = "bed_entry_extra", timeoutTicks = 600)
   public static void anExtraJumpAfterRealNativeBedEntryIsStillDenied(GameTestHelper test) {
      start(test, NativeBedEpisodeGameTest.Control.ENTRY_EXTRA_JUMP);
   }

   @GameTest(template = "colony", batch = "bed_episode_native", timeoutTicks = 600)
   public static void nativeWakeAfterContinuouslyObservedBedsideDepartureIsAttributed(GameTestHelper test) {
      start(test, NativeBedEpisodeGameTest.Control.NATIVE);
   }

   @GameTest(template = "colony", batch = "bed_episode_direct", timeoutTicks = 600)
   public static void directHandlerSleepCannotForgeAContinuousNativeAiEpisode(GameTestHelper test) {
      start(test, NativeBedEpisodeGameTest.Control.DIRECT_ENTRY);
   }

   @GameTest(template = "colony", batch = "bed_episode_remote", timeoutTicks = 600)
   public static void ordinaryDepartureOutsideTheAssignedHomeInvalidatesTheEpisode(GameTestHelper test) {
      start(test, NativeBedEpisodeGameTest.Control.OUTSIDE_HOME);
   }

   @GameTest(template = "colony", batch = "bed_episode_extra", timeoutTicks = 600)
   public static void anExtraJumpAfterAContinuousEpisodeWakeRemainsDenied(GameTestHelper test) {
      start(test, NativeBedEpisodeGameTest.Control.EXTRA_JUMP);
   }

   @GameTest(template = "colony", batch = "bed_episode_gap", timeoutTicks = 600)
   public static void anObservationGapInvalidatesTheSleepEpisode(GameTestHelper test) {
      start(test, NativeBedEpisodeGameTest.Control.OBSERVATION_GAP);
   }

   private static void start(GameTestHelper test, NativeBedEpisodeGameTest.Control control) {
      FoundingTableGameTest.BuilderTripScene scene = FoundingTableGameTest.builderTripScene(test);
      EntityCitizen actor = (EntityCitizen)scene.actor();
      long initialDayTime = test.getLevel().getDayTime();

      try {
         test.getLevel().setDayTime(19000L);
         BlockPos bed = actor.blockPosition();

         for (BlockPos pos : BlockPos.betweenClosed(bed.offset(-5, -1, -5), bed.offset(7, -1, 5))) {
            test.getLevel().setBlockAndUpdate(pos, Blocks.STONE.defaultBlockState());
         }

         for (BlockPos pos : BlockPos.betweenClosed(bed.offset(-4, 0, -4), bed.offset(6, 2, 4))) {
            test.getLevel().setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState());
         }

         IBuilding home = NativeStrategicGovernorGameTests.hut(test, scene.colony(), ModBlocks.blockHutHome, bed.north(3), "fundamentals/residence", 1);
         home.setCorners(bed.offset(-4, -1, -4), bed.offset(4, 3, 4));
         ((AbstractTileEntityColonyBuilding)test.getLevel().getBlockEntity(home.getID())).setSchematicCorners(bed.offset(-4, -1, -4), bed.offset(4, 3, 4));
         BlockState state = (BlockState)Blocks.RED_BED.defaultBlockState().setValue(BedBlock.FACING, Direction.EAST);
         test.getLevel().setBlockAndUpdate(bed.west(), (BlockState)state.setValue(BedBlock.PART, BedPart.FOOT));
         test.getLevel().setBlockAndUpdate(bed, (BlockState)state.setValue(BedBlock.PART, BedPart.HEAD));
         ((BedHandlingModule)home.getModule(BuildingModules.BED)).onBlockPlacedInBuilding(test.getLevel().getBlockState(bed), bed, test.getLevel());
         test.assertTrue(
            ((LivingBuildingModule)home.getModule(LivingBuildingModule.class)).assignCitizen(scene.person()) && scene.person().getHomeBuilding() == home,
            "The native home must actually assign its one resident"
         );
         actor.setPos(Vec3.atBottomCenterOf(bed.south()));
         actor.setDeltaMovement(Vec3.ZERO);
         Vec3 before = actor.position();
         IJob<?> job = scene.person().getJob();
         if (control.name().startsWith("ENTRY_")) {
            startEntryOnly(test, scene, home, bed, job, control, initialDayTime);
         } else if (control == NativeBedEpisodeGameTest.Control.DIRECT_ENTRY) {
            test.assertTrue(actor.getCitizenSleepHandler().trySleep(bed), "The denial control uses the real handler without the native sleep AI callsite");
            test.assertTrue(
               FoundingMovementAudit.ordinaryStep(actor.position().subtract(before), 0.0), "This regression gives sleep entry no new movement allowance"
            );
            test.assertTrue(!NativeBedObservation.consumeWake(actor, before, Vec3.ZERO, test.getLevel().getGameTime()), "Sleep entry is not a wake receipt");
            new NativeBedEpisodeGameTest.Departure(test, scene, home, bed, job, control, initialDayTime).schedule();
         } else {
            ITickRateStateMachine<IState> machine = actor.getCitizenAI();
            machine.checkTransition(new TickingTransition(machine.getState(), () -> true, () -> SleepState.FIND_BED, 0));
            new NativeBedEpisodeGameTest.EntryWait(test, scene, home, bed, job, control, initialDayTime).schedule();
         }
      } catch (RuntimeException | Error failure) {
         IColonyManager.getInstance().deleteColonyByWorld(scene.colony().getID(), false, test.getLevel());
         test.getLevel().setDayTime(initialDayTime);
         throw failure;
      }
   }

   private static void startEntryOnly(
      GameTestHelper test,
      FoundingTableGameTest.BuilderTripScene scene,
      IBuilding home,
      BlockPos bed,
      Object job,
      NativeBedEpisodeGameTest.Control control,
      long initialDayTime
   ) {
      EntityCitizen actor = (EntityCitizen)scene.actor();
      Vec3 diagonal = new Vec3(bed.getX() - 0.9, bed.getY(), bed.getZ() - 0.9);
      if (control != NativeBedEpisodeGameTest.Control.ENTRY_DIAGONAL && control != NativeBedEpisodeGameTest.Control.ENTRY_EXTRA_JUMP) {
         actor.setPos(control == NativeBedEpisodeGameTest.Control.ENTRY_REMOTE ? new Vec3(bed.getX() - 3.1, bed.getY(), bed.getZ() - 0.9) : diagonal);
         actor.setDeltaMovement(Vec3.ZERO);
         Vec3 source = actor.position();
         if (control == NativeBedEpisodeGameTest.Control.ENTRY_FORGED) {
            test.assertTrue(!scene.person().isAsleep(), "The forged receipt control has never entered a native bed");
            NativeBedObservation.entered(actor, bed, source, true);
         } else {
            test.assertTrue(actor.getCitizenSleepHandler().trySleep(bed), "Denial controls use the actual handler without its sleep-AI callsite");
            test.assertTrue(
               !FoundingMovementAudit.ordinaryStep(actor.position().subtract(source), 0.0),
               "The direct control must reproduce an adjustment outside ordinary movement bounds"
            );
            if (control == NativeBedEpisodeGameTest.Control.ENTRY_REMOTE) {
               test.assertTrue(
                  home.isInBuilding(BlockPos.containing(source)) && BlockPos.containing(source).distSqr(bed) > 2.0,
                  "The remote control stays inside its own Home but outside immediate local-bed arrival"
               );
               NativeBedObservation.entered(actor, bed, source, true);
            }
         }

         test.assertTrue(
            !NativeBedObservation.consumeEntry(actor, source, Vec3.ZERO, test.getLevel().getGameTime()),
            "Direct, forged or remote adjustment must not receive a local native-AI entry receipt: " + control
         );
         test.assertTrue(
            !NativeBedObservation.consumeWake(actor, source, Vec3.ZERO, test.getLevel().getGameTime()),
            "Rejected sleep entry cannot manufacture a native wake receipt"
         );
         closeEntry(test, scene, initialDayTime);
         test.succeed();
      } else {
         test.runAfterDelay(20L, () -> {
            try {
               if (scene.person().isAsleep()) {
                  actor.getCitizenSleepHandler().onWakeUp();
               }

               actor.getNavigation().stop();
               actor.setPos(diagonal);
               actor.setDeltaMovement(Vec3.ZERO);
               ITickRateStateMachine<IState> machine = actor.getCitizenAI();
               test.assertTrue(machine != null, "The native sleep AI must be initialized before the entry stimulus");
               machine.checkTransition(new TickingTransition(machine.getState(), () -> true, () -> SleepState.FIND_BED, 0));
               new NativeBedEpisodeGameTest.EntryOnlyWait(test, scene, home, bed, job, control, initialDayTime).schedule();
            } catch (RuntimeException | Error failure) {
               closeEntry(test, scene, initialDayTime);
               throw failure;
            }
         });
      }
   }

   private static void closeEntry(GameTestHelper test, FoundingTableGameTest.BuilderTripScene scene, long initialDayTime) {
      IColonyManager.getInstance().deleteColonyByWorld(scene.colony().getID(), false, test.getLevel());
      test.getLevel().setDayTime(initialDayTime);
   }

   private enum Control {
      NATIVE,
      DIRECT_ENTRY,
      OUTSIDE_HOME,
      EXTRA_JUMP,
      OBSERVATION_GAP,
      ENTRY_DIAGONAL,
      ENTRY_DIRECT_DIAGONAL,
      ENTRY_FORGED,
      ENTRY_REMOTE,
      ENTRY_EXTRA_JUMP;
   }

   private static final class Departure {
      private final GameTestHelper test;
      private final FoundingTableGameTest.BuilderTripScene scene;
      private final IBuilding home;
      private final BlockPos bed;
      private final Object job;
      private final NativeBedEpisodeGameTest.Control control;
      private final long initialDayTime;
      private Vec3 previous;
      private Vec3 velocity;
      private int steps;
      private boolean awaitingWakeObservation;

      private Departure(
         GameTestHelper test,
         FoundingTableGameTest.BuilderTripScene scene,
         IBuilding home,
         BlockPos bed,
         Object job,
         NativeBedEpisodeGameTest.Control control,
         long initialDayTime
      ) {
         this.test = test;
         this.scene = scene;
         this.home = home;
         this.bed = bed;
         this.job = job;
         this.control = control;
         this.initialDayTime = initialDayTime;
         this.previous = scene.actor().position();
         this.velocity = scene.actor().getDeltaMovement();
      }

      private void schedule() {
         this.test.runAfterDelay(1L, this::tick);
      }

      private void tick() {
         try {
            AbstractEntityCitizen actor = this.scene.actor();
            long now = this.test.getLevel().getGameTime();
            if (this.awaitingWakeObservation) {
               boolean accepted = NativeBedObservation.consumeWake(actor, this.previous, this.velocity, now);
               this.test
                  .assertTrue(
                     accepted == (this.control == NativeBedEpisodeGameTest.Control.NATIVE),
                     "Native bedside episode decision must match its exact provenance/continuity control: " + this.control
                  );
               this.test.assertTrue(!NativeBedObservation.consumeWake(actor, this.previous, this.velocity, now), "A delayed wake receipt remains single-use");
               this.test
                  .assertTrue(
                     this.scene.person().getHomeBuilding() == this.home && this.scene.person().getJob() == this.job,
                     "Passive attribution must preserve native housing and employment"
                  );
               this.close();
               this.test.succeed();
            } else {
               this.test
                  .assertTrue(
                     this.scene.person().isAsleep() && this.bed.equals(this.scene.person().getBedPos()),
                     "The native asleep flag and bed identity must remain present during the bounded ordinary departure"
                  );
               this.test
                  .assertTrue(
                     FoundingMovementAudit.ordinaryStep(actor.position().subtract(this.previous), this.velocity.y),
                     "Every pre-wake departure sample must remain within the original movement limit"
                  );
               if (this.control != NativeBedEpisodeGameTest.Control.OBSERVATION_GAP || this.steps != 5) {
                  this.test
                     .assertTrue(
                        !NativeBedObservation.consumeWake(actor, this.previous, this.velocity, now),
                        "Ordinary bedside departure cannot itself create a wake receipt"
                     );
               }

               this.previous = actor.position();
               this.velocity = actor.getDeltaMovement();
               int requestedSteps = this.control == NativeBedEpisodeGameTest.Control.OUTSIDE_HOME ? 24 : 14;
               if (this.steps++ < requestedSteps) {
                  actor.move(MoverType.SELF, new Vec3(0.25, 0.0, 0.0));
                  this.schedule();
               } else {
                  this.test
                     .assertTrue(actor.blockPosition().distSqr(this.bed) > 2.0, "The delayed native wake must reproduce the old source-distance rejection");
                  this.test
                     .assertTrue(
                        this.home.isInBuilding(actor.blockPosition()) == (this.control != NativeBedEpisodeGameTest.Control.OUTSIDE_HOME),
                        "Only the remote control may leave the actual assigned Home footprint"
                     );
                  Vec3 source = actor.position();
                  actor.getCitizenSleepHandler().onWakeUp();
                  this.test
                     .assertTrue(
                        !this.scene.person().isAsleep()
                           && actor.blockPosition().distSqr(this.bed) <= 16.0
                           && !FoundingMovementAudit.ordinaryStep(actor.position().subtract(source), 0.0),
                        "The real native wake must produce its bounded local adjustment beyond the ordinary step limit"
                     );
                  if (this.control == NativeBedEpisodeGameTest.Control.EXTRA_JUMP) {
                     actor.setPos(actor.position().add(2.0, 0.0, 0.0));
                  }

                  this.awaitingWakeObservation = true;
                  this.schedule();
               }
            }
         } catch (RuntimeException | Error failure) {
            this.close();
            throw failure;
         }
      }

      private void close() {
         IColonyManager.getInstance().deleteColonyByWorld(this.scene.colony().getID(), false, this.test.getLevel());
         this.test.getLevel().setDayTime(this.initialDayTime);
      }
   }

   private static final class EntryOnlyWait {
      private final GameTestHelper test;
      private final FoundingTableGameTest.BuilderTripScene scene;
      private final IBuilding home;
      private final BlockPos bed;
      private final Object job;
      private final NativeBedEpisodeGameTest.Control control;
      private final long initialDayTime;
      private Vec3 previous;
      private Vec3 velocity;
      private int elapsed;

      private EntryOnlyWait(
         GameTestHelper test,
         FoundingTableGameTest.BuilderTripScene scene,
         IBuilding home,
         BlockPos bed,
         Object job,
         NativeBedEpisodeGameTest.Control control,
         long initialDayTime
      ) {
         this.test = test;
         this.scene = scene;
         this.home = home;
         this.bed = bed;
         this.job = job;
         this.control = control;
         this.initialDayTime = initialDayTime;
         this.previous = scene.actor().position();
         this.velocity = scene.actor().getDeltaMovement();
      }

      private void schedule() {
         this.test.runAfterDelay(1L, this::tick);
      }

      private void tick() {
         try {
            AbstractEntityCitizen actor = this.scene.actor();
            long now = this.test.getLevel().getGameTime();
            if (this.scene.person().isAsleep()) {
               this.test
                  .assertTrue(
                     this.bed.equals(this.scene.person().getBedPos())
                        && !FoundingMovementAudit.ordinaryStep(actor.position().subtract(this.previous), this.velocity.y),
                     "The actual native sleep AI must reproduce diagonal entry beyond the unchanged ordinary-step bound"
                  );
               if (this.control == NativeBedEpisodeGameTest.Control.ENTRY_EXTRA_JUMP) {
                  actor.setPos(actor.position().add(2.0, 0.0, 0.0));
               }

               boolean accepted = NativeBedObservation.consumeEntry(actor, this.previous, this.velocity, now);
               this.test
                  .assertTrue(
                     accepted == (this.control == NativeBedEpisodeGameTest.Control.ENTRY_DIAGONAL),
                     "Only the exact native diagonal entry may be attributed; an additional jump remains invalid: " + this.control
                  );
               this.test.assertTrue(!NativeBedObservation.consumeEntry(actor, this.previous, this.velocity, now), "Native entry receipts are single-use");
               this.test
                  .assertTrue(!NativeBedObservation.consumeWake(actor, this.previous, this.velocity, now), "Native entry is distinct from wake attribution");
               this.test
                  .assertTrue(
                     this.scene.person().getHomeBuilding() == this.home && this.scene.person().getJob() == this.job,
                     "Passive entry attribution preserves native housing and employment"
                  );
               NativeBedEpisodeGameTest.closeEntry(this.test, this.scene, this.initialDayTime);
               this.test.succeed();
            } else {
               this.test
                  .assertTrue(
                     FoundingMovementAudit.ordinaryStep(actor.position().subtract(this.previous), this.velocity.y),
                     "Movement before the actual native entry retains the original bounds"
                  );
               this.test
                  .assertTrue(
                     !NativeBedObservation.consumeEntry(actor, this.previous, this.velocity, now)
                        && !NativeBedObservation.consumeWake(actor, this.previous, this.velocity, now),
                     "No entry receipt exists before native sleep"
                  );
               this.test.assertTrue(++this.elapsed < 400, "Native sleep AI did not enter the supplied registered bed");
               this.previous = actor.position();
               this.velocity = actor.getDeltaMovement();
               this.schedule();
            }
         } catch (RuntimeException | Error failure) {
            NativeBedEpisodeGameTest.closeEntry(this.test, this.scene, this.initialDayTime);
            throw failure;
         }
      }
   }

   private static final class EntryWait {
      private final GameTestHelper test;
      private final FoundingTableGameTest.BuilderTripScene scene;
      private final IBuilding home;
      private final BlockPos bed;
      private final Object job;
      private final NativeBedEpisodeGameTest.Control control;
      private final long initialDayTime;
      private Vec3 previous;
      private Vec3 velocity;
      private int elapsed;

      private EntryWait(
         GameTestHelper test,
         FoundingTableGameTest.BuilderTripScene scene,
         IBuilding home,
         BlockPos bed,
         Object job,
         NativeBedEpisodeGameTest.Control control,
         long initialDayTime
      ) {
         this.test = test;
         this.scene = scene;
         this.home = home;
         this.bed = bed;
         this.job = job;
         this.control = control;
         this.initialDayTime = initialDayTime;
         this.previous = scene.actor().position();
         this.velocity = scene.actor().getDeltaMovement();
      }

      private void schedule() {
         this.test.runAfterDelay(1L, this::tick);
      }

      private void tick() {
         try {
            EntityCitizen actor = (EntityCitizen)this.scene.actor();
            this.test
               .assertTrue(
                  FoundingMovementAudit.ordinaryStep(actor.position().subtract(this.previous), this.velocity.y),
                  "The observed native approach and entry keep the original movement allowance"
               );
            this.test
               .assertTrue(
                  !NativeBedObservation.consumeWake(actor, this.previous, this.velocity, this.test.getLevel().getGameTime()),
                  "Awaiting native sleep must not create a wake receipt"
               );
            if (this.scene.person().isAsleep()) {
               this.test.assertTrue(this.bed.equals(this.scene.person().getBedPos()), "Native sleep must use the actually registered assigned bed");
               new NativeBedEpisodeGameTest.Departure(this.test, this.scene, this.home, this.bed, this.job, this.control, this.initialDayTime).schedule();
            } else {
               this.test
                  .assertTrue(
                     ++this.elapsed < 400,
                     "The actual native sleep AI did not enter its registered bed: state="
                        + actor.getCitizenAI().getState()
                        + " pos="
                        + actor.position()
                        + " bed="
                        + this.bed
                        + " home="
                        + this.scene.person().getHomeBuilding()
                        + " registered="
                        + ((BedHandlingModule)this.home.getModule(BuildingModules.BED)).getRegisteredBlocks()
                  );
               this.previous = actor.position();
               this.velocity = actor.getDeltaMovement();
               this.schedule();
            }
         } catch (RuntimeException | Error failure) {
            IColonyManager.getInstance().deleteColonyByWorld(this.scene.colony().getID(), false, this.test.getLevel());
            this.test.getLevel().setDayTime(this.initialDayTime);
            throw failure;
         }
      }
   }
}
