package fixture;

import com.backwards.colonyautopilot.ColonySettings;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.buildings.HiringMode;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.entity.ai.statemachine.AITarget;
import com.minecolonies.api.entity.ai.statemachine.states.CitizenAIState;
import com.minecolonies.api.entity.ai.statemachine.states.IState;
import com.minecolonies.api.tileentities.AbstractTileEntityColonyBuilding;
import com.minecolonies.core.colony.Colony;
import com.minecolonies.core.colony.buildings.modules.BuildingModules;
import com.minecolonies.core.colony.buildings.modules.FurnaceUserModule;
import com.minecolonies.core.colony.buildings.modules.LivingBuildingModule;
import com.minecolonies.core.colony.buildings.modules.RestaurantMenuModule;
import com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule;
import com.minecolonies.core.colony.buildings.modules.settings.BoolSetting;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingCook;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingTownHall;
import com.minecolonies.core.colony.jobs.JobCook;
import com.minecolonies.core.entity.ai.minimal.EntityAIEatTask.EatingState;
import com.minecolonies.core.entity.ai.workers.CitizenAI;
import com.minecolonies.core.entity.ai.workers.service.EntityAIWorkCook;
import com.minecolonies.core.entity.citizen.EntityCitizen;
import com.minecolonies.core.tileentities.TileEntityRack;
import com.mojang.authlib.GameProfile;
import com.mojang.logging.LogUtils;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestInfo;
import net.minecraft.gametest.framework.GameTestListener;
import net.minecraft.gametest.framework.GameTestRunner;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameRules.BooleanValue;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FurnaceBlock;
import net.minecraft.world.level.block.entity.FurnaceBlockEntity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.ItemHandlerHelper;

@GameTestHolder("colonyautopilot_cook_hungry_continuation")
@PrefixGameTestTemplate(false)
public final class NativeCookHungryContinuationGameTest {
   private static final ThreadLocal<Map<EntityCitizen, CitizenAI>> CREATING = new ThreadLocal<>();
   private static final List<NativeCookHungryContinuationGameTest.ControllerBinding> CONTROLLERS = new ArrayList<>();
   private static final Field CONTROLLER_ACTOR = controllerActorField();
   private static final Map<EntityCitizen, NativeCookHungryContinuationGameTest.Scene> ACTIVE = new IdentityHashMap<>();
   private static final Map<EntityCitizen, Consumer<EatingState>> MEAL_END_WATCHERS = new IdentityHashMap<>();

   public static void observeController(EntityCitizen actor, CitizenAI controller) {
      CONTROLLERS.removeIf(entry -> entry.actor().get() == null || entry.controller().get() == null || entry.actor().get() == actor);
      if (CONTROLLERS.size() >= 1024) {
         CONTROLLERS.removeFirst();
      }

      CONTROLLERS.add(new NativeCookHungryContinuationGameTest.ControllerBinding(new WeakReference<>(actor), new WeakReference<>(controller)));
      Map<EntityCitizen, CitizenAI> capture = CREATING.get();
      if (capture != null) {
         capture.put(actor, controller);
      }
   }

   public static CitizenAI originalController(EntityCitizen actor) {
      for (NativeCookHungryContinuationGameTest.ControllerBinding entry : CONTROLLERS) {
         CitizenAI controller = entry.controller().get();
         if (entry.actor().get() == actor && controllerOwns(controller, actor)) {
            return controller;
         }
      }

      return null;
   }

   public static boolean controllerOwns(CitizenAI controller, EntityCitizen actor) {
      try {
         return controller != null && actor != null && CONTROLLER_ACTOR.get(controller) == actor;
      } catch (IllegalAccessException error) {
         throw new IllegalStateException("Cannot verify the native controller actor identity", error);
      }
   }

   private static Field controllerActorField() {
      try {
         Field field = CitizenAI.class.getDeclaredField("citizen");
         field.setAccessible(true);
         return field;
      } catch (ReflectiveOperationException error) {
         throw new ExceptionInInitializerError(error);
      }
   }

   public static void afterController(final GameTestHelper test, final EntityCitizen actor, final Consumer<CitizenAI> ready) {
      class Await {
         int polls;

         void check() {
            test.assertTrue(actor.isAlive() && !actor.isRemoved(), "The original citizen must survive native controller initialization");
            CitizenAI controller = NativeCookHungryContinuationGameTest.originalController(actor);
            if (controller != null) {
               test.assertTrue(
                  NativeCookHungryContinuationGameTest.controllerOwns(controller, actor), "The observed native CitizenAI must own this exact entity object"
               );
               ready.accept(controller);
            } else {
               test.assertTrue(++this.polls <= 400, "The original native CitizenAI did not initialize within400 real ticks");
               test.runAfterDelay(1L, this::check);
            }
         }
      }

      new Await().check();
   }

   public static Map<EntityCitizen, CitizenAI> captureControllers(Runnable create) {
      Map<EntityCitizen, CitizenAI> previous = CREATING.get();
      Map<EntityCitizen, CitizenAI> capture = new IdentityHashMap<>();
      CREATING.set(capture);

      try {
         create.run();
         return capture;
      } finally {
         if (previous == null) {
            CREATING.remove();
         } else {
            CREATING.set(previous);
         }
      }
   }

   public static void watchMealEnds(EntityCitizen actor, Consumer<EatingState> observer) {
      MEAL_END_WATCHERS.put(actor, observer);
   }

   public static void stopWatchingMealEnds(EntityCitizen actor) {
      MEAL_END_WATCHERS.remove(actor);
   }

   public static void observeMealEnd(EntityCitizen actor, EatingState returned) {
      Consumer<EatingState> observer = MEAL_END_WATCHERS.get(actor);
      if (observer != null) {
         observer.accept(returned);
      }

      NativeCookHungryContinuationGameTest.Scene s = ACTIVE.get(actor);
      if (s != null && s.released && returned == EatingState.DONE) {
         s.emptyEnds++;
         if (s.firstEmptyTick < 0L) {
            s.firstEmptyTick = s.level.getGameTime();
         }

         s.test
            .assertTrue(
               count(s.chef.getInventory(), Items.BAKED_POTATO) == 0
                  && count(s.cook.getItemHandlerCap(), Items.BAKED_POTATO) == 0
                  && s.chef.getSaturation() == 0.0,
               "The initial observed native empty-meal return must not invent food or satiety"
            );
      }
   }

   public static void observeEatingStart(EntityCitizen actor) {
      NativeCookHungryContinuationGameTest.Scene s = ACTIVE.get(actor);
      if (s != null && s.released) {
         s.eatingBeforeMeal = count(s.chef.getInventory(), Items.BAKED_POTATO);
         s.eatingBeforeSaturation = s.chef.getSaturation();
      }
   }

   public static void observeEatingReturn(EntityCitizen actor, IState returned) {
      NativeCookHungryContinuationGameTest.Scene s = ACTIVE.get(actor);
      if (s != null && s.released) {
         int debit = s.eatingBeforeMeal - count(s.chef.getInventory(), Items.BAKED_POTATO);
         if (debit > 0) {
            s.test
               .assertTrue(
                  s.chef.getSaturation() > s.eatingBeforeSaturation && (returned == EatingState.EAT || returned == CitizenAIState.IDLE),
                  "The original native eat invocation must consume real food and raise its own satiety"
               );
            s.nativeConsumed += debit;
            s.lastEatReturnTick = s.level.getGameTime();
         }
      }
   }

   @GameTest(template = "colony", batch = "cook_hungry_continuation_physical", timeoutTicks = 16000)
   public static void originalHungryCookLeavesAnEmptyMealThenCooksAndEatsItsFiniteFood(GameTestHelper test) {
      start(test, false);
   }

   @GameTest(template = "colony", batch = "cook_hungry_continuation_break", timeoutTicks = 16000)
   public static void hungryCookWithPendingBreakRetrievesItsOwnFiniteMeal(GameTestHelper test) {
      start(test, true);
   }

   private static void start(GameTestHelper test, boolean pendingBreak) {
      BlockPos center = test.absolutePos(new BlockPos(pendingBreak ? 231024 : 230000, 80, 16));
      NativeFixtureReady.run(test, center, () -> {
         try {
            setup(test, center, pendingBreak);
         } catch (Throwable failure) {
            throw failed(failure);
         }
      });
   }

   private static void setup(GameTestHelper test, BlockPos center, boolean pendingBreak) throws Exception {
      ServerLevel level = test.getLevel();
      FakePlayer owner = FakePlayerFactory.get(level, new GameProfile(UUID.randomUUID(), "CookMealReturn"));
      owner.setPos(Vec3.atBottomCenterOf(center));
      owner.setInvulnerable(true);
      level.addNewPlayer(owner);
      Colony colony = (Colony)IColonyManager.getInstance().createColony(level, center, owner, "Native Cook meal continuation", "Caledonia");
      test.assertTrue(colony != null, "The original Cook's isolated colony must register");
      NativeCookHungryContinuationGameTest.Scene s = new NativeCookHungryContinuationGameTest.Scene(test, colony, owner);
      boolean daylight = level.getGameRules().getBoolean(GameRules.RULE_DAYLIGHT);
      AtomicBoolean closed = new AtomicBoolean();
      final Runnable close = () -> {
         if (closed.compareAndSet(false, true)) {
            ACTIVE.remove(s.actor);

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

         for (BlockPos at : BlockPos.betweenClosed(center.offset(-24, 0, -24), center.offset(24, 5, 24))) {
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
            setting(test, colony, key, "false");
         }

         for (String key : List.of("growth.enabled", "growth.needsDriven", "planning.realisticProgression", "production.enabled", "strategy.allowSpending")) {
            setting(test, colony, key, "true");
         }

         setting(test, colony, "strategy.mode", "auto");

         for (String key : List.of("strategy.allowPlacement", "strategy.allowUpgrades", "strategy.allowHousing", "strategy.allowEmployment")) {
            setting(test, colony, key, "false");
         }

         hut(test, colony, ModBlocks.blockHutTownHall, center.north(14), "fundamentals/townhall");
         BoolSetting moveIn = (BoolSetting)colony.getSettings().getSetting(BuildingTownHall.MOVE_IN);
         if (moveIn.getValue()) {
            moveIn.trigger();
         }

         s.cook = (BuildingCook)hut(test, colony, ModBlocks.blockHutCook, center, "fundamentals/cook");
         BlockPos min = center.offset(-6, -1, -6);
         BlockPos max = center.offset(6, 4, 6);
         s.cook.setCorners(min, max);
         ((AbstractTileEntityColonyBuilding)level.getBlockEntity(center)).setSchematicCorners(min, max);
         BlockPos rackPos = center.north(3);
         level.setBlockAndUpdate(rackPos, ModBlocks.blockRack.defaultBlockState());
         s.cook.registerBlockPosition(level.getBlockState(rackPos), rackPos, level);
         s.home = hut(test, colony, ModBlocks.blockHutHome, center.south(16), "fundamentals/residence");
         WorkerBuildingModule workers = (WorkerBuildingModule)s.cook.getModule(WorkerBuildingModule.class);
         workers.setHiringMode(HiringMode.AUTO);
         NativeStrategicGovernorGameTests.staff(test, colony, s.cook, workers, center.west(3));
         s.chef = workers.getFirstCitizen();
         s.actor = (EntityCitizen)s.chef.getEntity().orElseThrow();
         test.assertTrue(
            ((LivingBuildingModule)s.home.getModule(LivingBuildingModule.class)).assignCitizen(s.chef), "The original Cook must own its real Residence"
         );
         s.chef.setPaused(true);
         s.chef.setJustAte(true);
         s.actor.setNoAi(false);
         s.actor.setPersistenceRequired();
         s.actor.setOnGround(true);
         colony.getPackageManager().getCloseSubscribers().add(owner);
         afterController(test, s.actor, controller -> {
            try {
               s.controller = controller;
               if (pendingBreak) {
                  var leisure = com.minecolonies.core.colony.CitizenData.class.getDeclaredField("leisureTime");
                  leisure.setAccessible(true);
                  leisure.setInt(s.chef, 3600);
                  s.pendingBreak = true;
                  test.assertTrue(s.chef.getLeisureTime() == 3600, "Cook must have a full break pending");
               }
               release(s, center);
            } catch (Throwable failure) {
               close.run();
               throw failed(failure);
            }
         });
      } catch (Throwable failure) {
         close.run();
         throw failed(failure);
      }
   }

   private static void release(NativeCookHungryContinuationGameTest.Scene s, BlockPos center) throws Exception {
      GameTestHelper test = s.test;
      ServerLevel level = s.level;
      Colony colony = s.colony;
      test.assertTrue(s.controller == originalController(s.actor), "Use exactly the original natively initialized CitizenAI");
      level.setDayTime(2400L);
      s.chef.setPaused(false);
      s.chef.setSaturation(0.0);
      s.chef.setJustAte(false);
      s.job = (JobCook)s.chef.getJob();
      s.work = (EntityAIWorkCook)s.job.getWorkerAI();
      test.assertTrue(s.work != null, "Native job assignment must have created the original Cook work AI");
      BlockPos furnacePos = center.east(5);
      level.setBlockAndUpdate(furnacePos, Blocks.FURNACE.defaultBlockState());
      ((FurnaceUserModule)s.cook.getModule(BuildingModules.FURNACE)).onBlockPlacedInBuilding(level.getBlockState(furnacePos), furnacePos, level);
      s.furnace = (FurnaceBlockEntity)level.getBlockEntity(furnacePos);
      ((RestaurantMenuModule)s.cook.getModule(BuildingModules.RESTAURANT_MENU)).addMenuItem(new ItemStack(Items.BAKED_POTATO));
      stock(test, ((TileEntityRack)level.getBlockEntity(center.north(3))).getInventory(), new ItemStack(Items.POTATO, 64));
      stock(test, s.chef.getInventory(), new ItemStack(Items.COAL, 4));
      test.assertTrue(
         potatoes(s) == 64
            && count(s.cook.getItemHandlerCap(), Items.POTATO) == 64
            && count(s.chef.getInventory(), Items.POTATO) == 0
            && count(s.chef.getInventory(), Items.BAKED_POTATO) == 0,
         "Declare only64 real Restaurant ingredients and4 Coal; no ready meal or future delivery is credited"
      );
      colony.getPackageManager().getCloseSubscribers().add(s.owner);
      Method decide = CitizenAI.class.getDeclaredMethod("decideAiTask");
      decide.setAccessible(true);

      IState chosen;
      for (chosen = null; s.nativeChoices < 10000 && chosen != CitizenAIState.EATING; s.nativeChoices++) {
         chosen = (IState)decide.invoke(s.controller);
      }

      test.assertTrue(chosen == CitizenAIState.EATING, "The original native controller must select its first actual hunger task before release");
      s.lastState = CitizenAI.class.getDeclaredField("lastState");
      s.lastState.setAccessible(true);
      test.assertTrue(
         s.lastState.get(s.controller) == CitizenAIState.EATING
            && s.actor.getCitizenAI().checkTransition(new AITarget(s.actor.getCitizenAI().getState(), chosen, 0)),
         "Stage only the task actually selected by the original native controller; never write its lastState"
      );
      s.previousPosition = s.actor.position();
      s.previousTick = level.getGameTime();
      s.previousDayTime = level.getDayTime();
      s.initialXP = s.chef.getCitizenSkillHandler().getTotalXP();
      s.previousSaturation = s.chef.getSaturation();
      s.previousMeal = count(s.chef.getInventory(), Items.BAKED_POTATO);
      NativeCookObservation.reset(colony);
      ACTIVE.put(s.actor, s);
      s.released = true;
      LogUtils.getLogger()
         .info(
            "[NATIVE COOK HUNGER] RELEASE actualNativeEATING choices={} controller={} job={} raw64 coal4 ready0 initialDay2400 normalDaylight; observation only follows",
            new Object[]{s.nativeChoices, System.identityHashCode(s.controller), System.identityHashCode(s.job)}
         );
      test.runAfterDelay(1L, () -> watch(s));
   }

   private static void watch(NativeCookHungryContinuationGameTest.Scene s) {
      try {
         s.ticks++;
         s.colony.getPackageManager().getCloseSubscribers().add(s.owner);
         long tick = s.level.getGameTime();
         long gap = tick - s.previousTick;
         s.maxWatchGap = Math.max(s.maxWatchGap, gap);
         s.test
            .assertTrue(
               gap == 1L && s.level.getDayTime() - s.previousDayTime == 1L,
               "Observe each native tick with normally advancing daylight; no clock freeze, jump or night rescue"
            );
         s.previousTick = tick;
         s.previousDayTime = s.level.getDayTime();
         double step = s.actor.position().distanceTo(s.previousPosition);
         s.walked += step;
         s.previousPosition = s.actor.position();
         s.test
            .assertTrue(
               step <= 2.5
                  && s.actor.isAlive()
                  && !s.actor.isRemoved()
                  && s.chef.getEntity().orElse(null) == s.actor
                  && s.chef.getJob() == s.job
                  && s.job.getWorkerAI() == s.work
                  && originalController(s.actor) == s.controller
                  && s.chef.getWorkBuilding() == s.cook
                  && s.chef.getHomeBuilding() == s.home,
               "The original Cook/job/AI/home identities and physical walking must survive the continuation"
            );
         IState outer = s.actor.getCitizenAI().getState();
         if (s.firstEmptyTick >= 0L && (outer == CitizenAIState.WORK || outer == CitizenAIState.WORKING)) {
            s.workResumed = true;
         }

         int raw = count(s.chef.getInventory(), Items.POTATO);
         int ready = count(s.chef.getInventory(), Items.BAKED_POTATO);
         if (raw > 0 && !s.collected) {
            s.test
               .assertTrue(
                  s.firstEmptyTick >= 0L && s.workResumed && count(s.cook.getItemHandlerCap(), Items.POTATO) < 64,
                  "A genuine empty native meal must yield to ordinary work and debit the actual Restaurant input before raw cargo appears"
               );
            s.collected = true;
            s.pickupTick = tick;
         }

         if (s.furnace.getItem(0).is(Items.POTATO) && (Boolean)s.level.getBlockState(s.furnace.getBlockPos()).getValue(FurnaceBlock.LIT)) {
            s.test
               .assertTrue(
                  s.collected && count(s.chef.getInventory(), Items.COAL) + s.furnace.getItem(1).getCount() < 4,
                  "Native smelting must follow real input pickup and consume the finite declared fuel"
               );
            s.input = true;
            if (s.furnaceTick < 0L) {
               s.furnaceTick = tick;
            }
         }

         if (s.furnace.getItem(2).is(Items.BAKED_POTATO)) {
            s.test.assertTrue(s.input, "Actual baked output must follow native paid furnace progress");
            s.output = true;
            if (s.outputTick < 0L) {
               s.outputTick = tick;
            }
         }

         if (ready > 0) {
            s.test.assertTrue(s.output, "The Cook may only retrieve actual observed native furnace output");
            s.retrieved = true;
         }

         double saturation = s.chef.getSaturation();
         if (ready < s.previousMeal && saturation > s.previousSaturation) {
            s.test
               .assertTrue(
                  s.retrieved && s.lastEatReturnTick >= tick - 1L && s.lastEatReturnTick <= tick && s.nativeConsumed - s.consumed == s.previousMeal - ready,
                  "The Cook's actual baked debit and satiety increase must occur in its native own-eating task"
               );
            s.consumed = s.consumed + (s.previousMeal - ready);
            s.eatTick = tick;
         }

         s.test
            .assertTrue(
               potatoes(s) == 64 - s.consumed && (s.consumed > 0 || saturation == 0.0),
               "Finite ingredients, actual baked output and real own-meal debits must reconcile without food/saturation grants"
            );
         s.previousMeal = ready;
         s.previousSaturation = saturation;
         if (s.consumed <= 0) {
            if (s.ticks % 500 == 0) {
               LogUtils.getLogger()
                  .info(
                     "[NATIVE COOK HUNGER] tick={} outer={} last={} worker={} emptyEnds={} rawBag={} rawHut={} furnace={}/{}/{} ownReady={} sat={} walked={}",
                     new Object[]{
                        s.ticks,
                        outer,
                        s.lastState.get(s.controller),
                        s.work.getState(),
                        s.emptyEnds,
                        raw,
                        count(s.cook.getItemHandlerCap(), Items.POTATO),
                        s.furnace.getItem(0),
                        s.furnace.getItem(1),
                        s.furnace.getItem(2),
                        ready,
                        saturation,
                        s.walked
                     }
                  );
            }

            s.test
               .assertTrue(
                  s.ticks < 6000,
                  "Before normal night rescue, the original hungry Cook did not continue its empty meal into paid cooking and a real own meal; emptyEnds="
                     + s.emptyEnds
                     + " outer="
                     + outer
                     + " last="
                     + s.lastState.get(s.controller)
                     + " rawHut="
                     + count(s.cook.getItemHandlerCap(), Items.POTATO) + " leisure=" + s.chef.getLeisureTime()
               );
            s.test.runAfterDelay(1L, () -> watch(s));
         } else {
            s.test
               .assertTrue(
                  s.emptyEnds > 0
                     && s.workResumed
                     && s.collected
                     && s.input
                     && s.output
                     && s.retrieved
                     && s.walked > 3.0
                     && s.maxWatchGap == 1L
                     && NativeCookObservation.tally(s.colony).invalid() == 0L,
                  "The same Cook must naturally finish the failed meal, work, walk, cook, retrieve and consume its own finite output"
               );
            LogUtils.getLogger()
               .info(
                  "[NATIVE COOK HUNGER] PASS emptyDone={} workPickup={} furnace={} output={} nativeEat={} eaten={} sat={} walked={} maxWatchGap={} ticks={} nativeXPBefore={} nativeXPAfter={}",
                  new Object[]{
                     s.firstEmptyTick,
                     s.pickupTick,
                     s.furnaceTick,
                     s.outputTick,
                     s.eatTick,
                     s.consumed,
                     saturation,
                     s.walked,
                     s.maxWatchGap,
                     s.ticks,
                     s.initialXP,
                     s.chef.getCitizenSkillHandler().getTotalXP()
                  }
               );
            if (s.pendingBreak) {
               s.test.assertTrue(s.chef.getLeisureTime() > 0, "The original Cook must retain its unused break after eating");
            }
            s.test.succeed();
         }
      } catch (Throwable failure) {
         throw failed(failure);
      }
   }

   private static int potatoes(NativeCookHungryContinuationGameTest.Scene s) {
      int sum = 0;
      HashSet<BlockPos> seen = new HashSet<>();

      for (IBuilding building : s.colony.getServerBuildingManager().getBuildings().values()) {
         HashSet<BlockPos> positions = new HashSet<>(building.getContainers());
         positions.add(building.getID());

         for (BlockPos pos : positions) {
            if (seen.add(pos) && s.level.getBlockEntity(pos) instanceof TileEntityRack rack) {
               sum += count(rack.getInventory(), Items.POTATO) + count(rack.getInventory(), Items.BAKED_POTATO);
            }
         }
      }

      for (ICitizenData citizen : s.colony.getCitizenManager().getCitizens()) {
         sum += count(citizen.getInventory(), Items.POTATO) + count(citizen.getInventory(), Items.BAKED_POTATO);
      }

      for (int slot = 0; slot < s.furnace.getContainerSize(); slot++) {
         if (s.furnace.getItem(slot).is(Items.POTATO) || s.furnace.getItem(slot).is(Items.BAKED_POTATO)) {
            sum += s.furnace.getItem(slot).getCount();
         }
      }

      return sum;
   }

   private static IBuilding hut(GameTestHelper test, IColony colony, Block block, BlockPos at, String path) {
      return NativeStrategicGovernorGameTests.hut(test, colony, block, at, path, 1);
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

   private static void stock(GameTestHelper test, IItemHandler inventory, ItemStack stack) {
      test.assertTrue(ItemHandlerHelper.insertItemStacked(inventory, stack, false).isEmpty(), "Declared finite native input must fit");
   }

   private static void setting(GameTestHelper test, IColony colony, String key, String value) {
      test.assertTrue(ColonySettings.set(colony, ColonySettings.key(key), value, "Native Cook continuation fixture", false) == null, "Cannot configure " + key);
   }

   private static RuntimeException failed(Throwable error) {
      if (error instanceof InvocationTargetException wrapped && wrapped.getCause() != null) {
         return failed(wrapped.getCause());
      } else {
         LogUtils.getLogger().error("Native Cook hungry continuation regression failed", error);
         return error instanceof RuntimeException runtime ? runtime : new IllegalStateException(error);
      }
   }

   private record ControllerBinding(WeakReference<EntityCitizen> actor, WeakReference<CitizenAI> controller) {
   }

   private static final class Scene {
      final GameTestHelper test;
      final ServerLevel level;
      final Colony colony;
      final FakePlayer owner;
      BuildingCook cook;
      IBuilding home;
      ICitizenData chef;
      EntityCitizen actor;
      CitizenAI controller;
      JobCook job;
      EntityAIWorkCook work;
      FurnaceBlockEntity furnace;
      Field lastState;
      boolean released;
      boolean pendingBreak;
      boolean workResumed;
      boolean collected;
      boolean input;
      boolean output;
      boolean retrieved;
      int ticks;
      int consumed;
      int emptyEnds;
      int previousMeal;
      int nativeConsumed;
      int eatingBeforeMeal;
      int nativeChoices;
      long firstEmptyTick = -1L;
      long pickupTick = -1L;
      long furnaceTick = -1L;
      long outputTick = -1L;
      long eatTick = -1L;
      long previousTick;
      long previousDayTime;
      long maxWatchGap;
      long lastEatReturnTick = -1L;
      double previousSaturation;
      double eatingBeforeSaturation;
      double walked;
      double initialXP;
      Vec3 previousPosition;

      Scene(GameTestHelper test, Colony colony, FakePlayer owner) {
         this.test = test;
         this.level = test.getLevel();
         this.colony = colony;
         this.owner = owner;
      }
   }
}
