package fixture;

import com.backwards.colonyautopilot.AutopilotConfig;
import com.backwards.colonyautopilot.ColonySettings;
import com.backwards.colonyautopilot.NativeCookMealHandoff;
import com.backwards.colonyautopilot.ProviderMilitary;
import com.backwards.colonyautopilot.api.MilitaryApi.Availability;
import com.backwards.colonyautopilot.api.MilitaryApi.CitizenOperation;
import com.backwards.colonyautopilot.mixin.NativeWorkerIdentityAccessor;
import com.ldtteam.structurize.storage.StructurePacks;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.buildings.HiringMode;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.permissions.Action;
import com.minecolonies.api.colony.permissions.Rank;
import com.minecolonies.api.colony.requestsystem.requestable.StackList;
import com.minecolonies.api.colony.requestsystem.token.IToken;
import com.minecolonies.api.crafting.ItemStorage;
import com.minecolonies.api.entity.ai.statemachine.AITarget;
import com.minecolonies.api.entity.ai.statemachine.basestatemachine.BasicStateMachine;
import com.minecolonies.api.entity.ai.statemachine.states.AIWorkerState;
import com.minecolonies.api.entity.ai.statemachine.states.CitizenAIState;
import com.minecolonies.api.entity.ai.statemachine.states.IAIState;
import com.minecolonies.api.entity.ai.statemachine.states.IState;
import com.minecolonies.api.entity.ai.statemachine.tickratestatemachine.ITickingTransition;
import com.minecolonies.api.tileentities.AbstractTileEntityColonyBuilding;
import com.minecolonies.api.util.FoodUtils;
import com.minecolonies.core.colony.Colony;
import com.minecolonies.core.colony.buildings.modules.BuildingModules;
import com.minecolonies.core.colony.buildings.modules.LivingBuildingModule;
import com.minecolonies.core.colony.buildings.modules.NoPrivateCrafterWorkerModule;
import com.minecolonies.core.colony.buildings.modules.RestaurantMenuModule;
import com.minecolonies.core.colony.buildings.modules.settings.BoolSetting;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingCook;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingTownHall;
import com.minecolonies.core.colony.jobs.JobCook;
import com.minecolonies.core.entity.ai.minimal.EntityAIEatTask;
import com.minecolonies.core.entity.ai.minimal.EntityAIEatTask.EatingState;
import com.minecolonies.core.entity.ai.workers.CitizenAI;
import com.minecolonies.core.entity.ai.workers.service.EntityAIWorkCook;
import com.minecolonies.core.entity.citizen.EntityCitizen;
import com.minecolonies.core.tileentities.TileEntityRack;
import com.mojang.authlib.GameProfile;
import com.mojang.logging.LogUtils;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestInfo;
import net.minecraft.gametest.framework.GameTestListener;
import net.minecraft.gametest.framework.GameTestRunner;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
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

@GameTestHolder("colonyautopilot_cook_meal_guards")
@PrefixGameTestTemplate(false)
public final class NativeCookMealHandoffGuardGameTest {
   private static final String BASE = "com.backwards.colonyautopilot.";

   @GameTest(template = "colony", batch = "cook_meal_receipt_guards", timeoutTicks = 6000)
   public static void onlyARealRecentEmptyOwnMealCanReleaseOneStaleEatingRead(GameTestHelper test) {
      open(test, 0);
   }

   @GameTest(template = "colony", batch = "cook_meal_authority_guards", timeoutTicks = 6000)
   public static void actualPersonalFoodAndNativeEatingGuardsRespectPlayerAndProviderAuthority(GameTestHelper test) {
      open(test, 1);
   }

   private static void open(GameTestHelper test, int mode) {
      if (StructurePacks.getStructurePack("Caledonia") == null) {
         test.runAfterDelay(5L, () -> open(test, mode));
      } else {
         BlockPos center = test.absolutePos(new BlockPos(700000 + mode * 512, 80, 700000));
         NativeFixtureReady.run(test, center, () -> setup(test, center, mode));
      }
   }

   private static void setup(GameTestHelper test, BlockPos center, int mode) {
      ServerLevel level = test.getLevel();
      FakePlayer owner = FakePlayerFactory.get(level, new GameProfile(UUID.randomUUID(), "CookMealGuard" + mode));
      owner.setPos(Vec3.atBottomCenterOf(center));
      owner.setInvulnerable(true);
      level.addNewPlayer(owner);
      Colony colony = (Colony)IColonyManager.getInstance().createColony(level, center, owner, "Native Cook meal controls", "Caledonia");
      test.assertTrue(colony != null, "The native Cook guard colony must register");
      AtomicBoolean closed = new AtomicBoolean();
      EntityCitizen[] observed = new EntityCitizen[1];
      final Runnable close = () -> {
         if (closed.compareAndSet(false, true)) {
            if (observed[0] != null) {
               NativeCookHungryContinuationGameTest.stopWatchingMealEnds(observed[0]);
            }

            try {
               IColonyManager.getInstance().deleteColonyByWorld(colony.getID(), false, level);
            } finally {
               owner.discard();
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
         restaurant.setCorners(center.offset(-5, -1, -5), center.offset(5, 3, 5));
         ((AbstractTileEntityColonyBuilding)level.getBlockEntity(center)).setSchematicCorners(center.offset(-5, -1, -5), center.offset(5, 3, 5));
         IBuilding home = NativeStrategicGovernorGameTests.hut(test, colony, ModBlocks.blockHutHome, center.east(12), "fundamentals/residence", 1);
         NoPrivateCrafterWorkerModule workers = (NoPrivateCrafterWorkerModule)restaurant.getModule(BuildingModules.COOK_WORK);
         workers.setHiringMode(HiringMode.AUTO);
         level.setDayTime(2400L);
         NativeStrategicGovernorGameTests.staff(test, colony, restaurant, workers, center.south());
         ICitizenData cook = workers.getFirstCitizen();
         EntityCitizen actor = (EntityCitizen)cook.getEntity().orElseThrow();
         cook.setIsChild(false);
         cook.setPaused(true);
         cook.setSaturation(20.0);
         cook.setJustAte(true);
         test.assertTrue(
            ((LivingBuildingModule)home.getModule(LivingBuildingModule.class)).assignCitizen(cook), "The original Cook must retain its real Residence"
         );
         actor.setPos(Vec3.atBottomCenterOf(center.south()));
         actor.setPersistenceRequired();
         colony.getPackageManager().getCloseSubscribers().add(owner);
         NativeCookHungryContinuationGameTest.afterController(
            test,
            actor,
            controller -> {
               try {
                  JobCook job = (JobCook)cook.getJob();
                  EntityAIWorkCook work = (EntityAIWorkCook)job.getWorkerAI();
                  Field ownerField = CitizenAI.class.getDeclaredField("citizen");
                  ownerField.setAccessible(true);
                  test.assertTrue(
                     ownerField.get(controller) == actor
                        && controller == NativeCookHungryContinuationGameTest.originalController(actor)
                        && work instanceof NativeWorkerIdentityAccessor binding
                        && binding.colonyautopilot$worker() == actor
                        && binding.colonyautopilot$job() == job,
                     "Use the original native controller and already-assigned work AI without duplicate registration"
                  );
                  Field minimal = CitizenAI.class.getDeclaredField("minimalAI");
                  minimal.setAccessible(true);
                  EntityAIEatTask eating = ((List<?>)minimal.get(controller))
                     .stream()
                     .filter(EntityAIEatTask.class::isInstance)
                     .map(EntityAIEatTask.class::cast)
                     .findFirst()
                     .orElseThrow();
                  Field last = CitizenAI.class.getDeclaredField("lastState");
                  last.setAccessible(true);
                  test.assertTrue(
                     last.get(controller) != CitizenAIState.EATING, "Healthy paused readiness must not silently pre-latch the hungry guard's native meal task"
                  );
                  RestaurantMenuModule menu = (RestaurantMenuModule)restaurant.getModule(BuildingModules.RESTAURANT_MENU);

                  for (ItemStorage item : List.copyOf(menu.getMenu())) {
                     menu.removeMenuItem(item.getItemStack());
                  }

                  menu.addMenuItem(new ItemStack(Items.BAKED_POTATO));
                  TileEntityRack rack = (TileEntityRack)level.getBlockEntity(center);
                  clear(rack.getInventory());
                  clear(cook.getInventory());
                  int[] emptyEnds = new int[]{0};
                  observed[0] = actor;
                  NativeCookHungryContinuationGameTest.watchMealEnds(actor, returned -> {
                     if (returned == EatingState.DONE) {
                        emptyEnds[0]++;
                     }
                  });
                  NativeCookMealHandoffGuardGameTest.Scene s = new NativeCookMealHandoffGuardGameTest.Scene(
                     test, level, colony, owner, restaurant, home, rack, cook, actor, job, work, controller, eating, last, emptyEnds
                  );
                  stock(s, rack.getInventory(), new ItemStack(Items.POTATO, 64));
                  stock(s, cook.getInventory(), new ItemStack(Items.COAL, 4));
                  cook.setPaused(false);
                  cook.setSaturation(0.0);
                  cook.setJustAte(false);
                  IToken<?> request = restaurant.createRequest(new StackList(List.of(new ItemStack(Items.BOOK)), "Cook guard native custody", 2), false);
                  test.assertTrue(
                     colony.getRequestManager().getRequestForToken(request) != null, "Register a real unrelated native request before all observations"
                  );
                  if (mode == 0) {
                     receipts(s);
                  } else {
                     authority(s);
                     test.succeed();
                  }
               } catch (Throwable error) {
                  close.run();
                  throw failed(error);
               }
            }
         );
      } catch (Throwable error) {
         close.run();
         throw failed(error);
      }
   }

   private static void receipts(NativeCookMealHandoffGuardGameTest.Scene s) throws Exception {
      Method decide = method(CitizenAI.class, "decideAiTask");
      IState chosen = null;

      for (int count = 0; count < 10000 && chosen != CitizenAIState.EATING; count++) {
         chosen = (IState)decide.invoke(s.controller());
      }

      s.test()
         .assertTrue(
            chosen == CitizenAIState.EATING && s.lastState().get(s.controller()) == CitizenAIState.EATING,
            "The original native controller must establish its actual EATING latch before receipt controls"
         );
      outer(s, EatingState.DONE);
      release(s, false, "No native failed meal means no receipt");
      outer(s, CitizenAIState.WORKING);
      NativeCookMealHandoff.observedEmptyMeal(s.actor());
      outer(s, EatingState.DONE);
      release(s, false, "An unrelated work state cannot issue a meal-return receipt");
      emptyEnd(s);
      outer(s, CitizenAIState.WORKING);
      release(s, false, "A valid receipt cannot intervene inside work");
      outer(s, EatingState.DONE);
      release(s, true, "A genuine completed native empty meal permits one read substitution");
      release(s, false, "The same receipt cannot be replayed");
      s.test().assertTrue(s.lastState().get(s.controller()) == CitizenAIState.EATING, "Consuming the receipt must not write native CitizenAI.lastState");
      emptyEnd(s);
      EntityCitizen alias = (EntityCitizen)s.actor().getType().create(s.level());
      s.test().assertTrue(alias != null && alias != s.actor(), "Create a distinct native entity for the equal-ID boundary");
      alias.setCitizenId(s.cook().getId());
      alias.getCitizenColonyHandler().setColonyId(s.colony().getID());
      s.test()
         .assertTrue(
            alias.equals(s.actor()) && alias.hashCode() == s.actor().hashCode() && !alias.getUUID().equals(s.actor().getUUID()),
            "The pinned native equality premise must actually alias different actor identities"
         );
      s.test()
         .assertTrue(
            alias.getCitizenAI().checkTransition(new AITarget(alias.getCitizenAI().getState(), EatingState.DONE, 0)),
            "Stage only the unregistered lookalike's receipt-query state"
         );
      NativeCookMealHandoffGuardGameTest.Custody original = snapshot(s);
      s.test()
         .assertTrue(
            !NativeCookMealHandoff.releaseStaleEating(alias) && original.equals(snapshot(s)),
            "An equal-ID unregistered actor must not release or mutate the real Cook's native custody"
         );
      outer(s, EatingState.DONE);
      release(s, true, "The original Cook retains its receipt after an equal-ID actor queries it");
      emptyEnd(s);
      stock(s, s.rack().getInventory(), new ItemStack(Items.BAKED_POTATO));
      outer(s, CitizenAIState.IDLE);
      release(s, false, "A real arrived hut meal invalidates the old empty-meal receipt");
      removeMeal(s.rack().getInventory());
      emptyEnd(s);
      stock(s, s.cook().getInventory(), new ItemStack(Items.BAKED_POTATO));
      outer(s, CitizenAIState.IDLE);
      release(s, false, "A real personal meal invalidates the old empty-meal receipt");
      removeMeal(s.cook().getInventory());
      emptyEnd(s);
      JobCook originalJob = s.job();
      NoPrivateCrafterWorkerModule workers = (NoPrivateCrafterWorkerModule)s.restaurant().getModule(BuildingModules.COOK_WORK);
      workers.removeCitizen(s.cook());
      s.test().assertTrue(workers.assignCitizen(s.cook()), "Reassignment stages a distinct actual native Cook job");
      s.test().assertTrue(s.cook().getJob() != originalJob, "A changed job identity must be real, not a synthetic fixture flag");
      outer(s, CitizenAIState.IDLE);
      release(s, false, "A receipt cannot follow a replacement native job/worker AI");
      JobCook currentJob = (JobCook)s.cook().getJob();
      NativeCookMealHandoffGuardGameTest.Scene current = new NativeCookMealHandoffGuardGameTest.Scene(
         s.test(),
         s.level(),
         s.colony(),
         s.owner(),
         s.restaurant(),
         s.home(),
         s.rack(),
         s.cook(),
         s.actor(),
         currentJob,
         (EntityAIWorkCook)currentJob.getWorkerAI(),
         s.controller(),
         s.eating(),
         s.lastState(),
         s.emptyEnds()
      );
      emptyEnd(current);
      long issued = current.level().getGameTime();
      NativeCookMealHandoffGuardGameTest.ExpiryActor held = delayExpiryActor(current);
      current.test()
         .runAfterDelay(
            40L,
            () -> {
               try {
                  assertExpiryActor(current, held);
                  current.cook().setPaused(false);
                  current.test().assertTrue(current.level().getGameTime() - issued == 40L, "Expiry checks must use actual elapsed world ticks");
                  outer(current, EatingState.DONE);
                  release(current, true, "A native failed-meal receipt remains valid through tick40");
                  emptyEnd(current);
                  long second = current.level().getGameTime();
                  NativeCookMealHandoffGuardGameTest.ExpiryActor heldAgain = delayExpiryActor(current);
                  current.test()
                     .runAfterDelay(
                        41L,
                        () -> {
                           try {
                              assertExpiryActor(current, heldAgain);
                              current.cook().setPaused(false);
                              outer(current, EatingState.DONE);
                              current.test().assertTrue(current.level().getGameTime() - second == 41L, "No clock jump substitutes for the expiry interval");
                              release(current, false, "The receipt expires after40 actual ticks");
                              LogUtils.getLogger()
                                 .info(
                                    "[NATIVE COOK MEAL GUARDS] PASS actual empty return, single use, native-state scope, arrived meals, exact assignment and40/41-tick expiry"
                                 );
                              current.test().succeed();
                           } catch (Throwable errorx) {
                              throw failed(errorx);
                           }
                        }
                     );
               } catch (Throwable error) {
                  throw failed(error);
               }
            }
         );
   }

   private static void authority(NativeCookMealHandoffGuardGameTest.Scene s) throws Exception {
      queryMeal(s, false, "Raw paid Restaurant inputs and Coal are not a personally edible meal");
      ItemStack named = new ItemStack(Items.BAKED_POTATO);
      named.set(DataComponents.CUSTOM_NAME, Component.literal("Actual Cook meal"));
      stock(s, s.cook().getInventory(), named);
      s.test()
         .assertTrue(
            FoodUtils.getBestFoodForCitizen(
                     s.actor().getInventoryCitizen(), s.cook(), ((RestaurantMenuModule)s.restaurant().getModule(BuildingModules.RESTAURANT_MENU)).getMenu()
                  )
                  >= 0
               && s.job().canAIBeInterrupted(),
            "The native selector and native interruptibility must actually admit this personal meal"
         );
      queryMeal(s, true, "The critical Cook carries an actual native-selected named meal");
      NativeCookMealHandoffGuardGameTest.Custody before = snapshot(s);

      for (int attempt = 0; attempt < 32; attempt++) {
         s.test()
            .assertTrue(
               s.controller().shouldEat(), "An actual critical personal meal must consistently retain native eating priority after the original random draw"
            );
      }

      s.test().assertTrue(before.equals(snapshot(s)), "Repeated native shouldEat evaluations cannot debit food or change native task/request state");
      s.cook().setSaturation(2.5);
      queryMeal(s, true, "The native critical threshold is inclusive");
      s.cook().setSaturation(2.5001);
      queryMeal(s, false, "Ordinary above-critical Cook timing remains native");
      s.cook().setSaturation(0.0);
      s.cook().setJustAte(true);
      queryMeal(s, false, "Native justAte remains binding");
      s.test().assertTrue(!s.controller().shouldEat(), "The original justAte guard must precede the random hook");
      s.cook().setJustAte(false);
      IAIState initialState = s.work().getState();
      AIWorkerState uninterrupted = Arrays.stream(AIWorkerState.values()).filter(state -> !state.isOkayToEat()).findFirst().orElseThrow();
      s.test()
         .assertTrue(
            s.work().getStateAI().checkTransition(new AITarget(s.work().getState(), uninterrupted, 0)) && !s.job().canAIBeInterrupted(),
            "The interrupted-work control must use an actual native noninterruptible worker state"
         );
      s.test().assertTrue(!s.controller().shouldEat(), "The original native work interruption guard must run before the meal hook");
      s.test()
         .assertTrue(s.work().getStateAI().checkTransition(new AITarget(s.work().getState(), initialState, 0)), "Restore the original declared worker state");
      s.cook().setPaused(true);
      refused(s, "Paused Cook");
      s.cook().setPaused(false);
      NoPrivateCrafterWorkerModule workers = (NoPrivateCrafterWorkerModule)s.restaurant().getModule(BuildingModules.COOK_WORK);

      for (HiringMode mode : List.of(HiringMode.MANUAL, HiringMode.LOCKED)) {
         workers.setHiringMode(mode);
         refused(s, "Explicit native employment " + mode);
      }

      workers.setHiringMode(HiringMode.AUTO);

      for (String key : List.of("strategy.allowSpending", "growth.enabled", "growth.needsDriven", "production.enabled")) {
         setting(s.test(), s.colony(), key, "false");
         refused(s, "Withdrawn authority " + key);
         setting(s.test(), s.colony(), key, "true");
      }

      ColonySettings.reset(s.colony(), ColonySettings.key("production.enabled"), "Cook guard default restoration");
      s.test().assertTrue(AutopilotConfig.productionPlanning(s.colony()), "Clearing the saved production veto restores the documented Survival default");
      queryMeal(s, true, "Unset Survival production authority restores the same own-meal policy");
      setting(s.test(), s.colony(), "production.enabled", "true");
      setting(s.test(), s.colony(), "strategy.mode", "paused");
      refused(s, "Paused governor");
      setting(s.test(), s.colony(), "strategy.mode", "auto");
      Method protectSite = method(
         Class.forName("com.backwards.colonyautopilot.DashboardSiteSettings"),
         "setBuilding",
         IColony.class,
         BlockPos.class,
         ResourceLocation.class,
         boolean.class
      );
      ResourceLocation type = BuiltInRegistries.BLOCK.getKey(ModBlocks.blockHutCook);
      protectSite.invoke(null, s.colony(), s.restaurant().getID(), type, true);
      refused(s, "Protected Restaurant");
      protectSite.invoke(null, s.colony(), s.restaurant().getID(), type, false);
      Object assignments = method(Class.forName("com.backwards.colonyautopilot.WorkforceAssignments"), "get", ServerLevel.class).invoke(null, s.level());
      Method protect = method(assignments.getClass(), "protect", int.class, UUID.class, boolean.class);
      setting(s.test(), s.colony(), "workforce.enabled", "true");
      protect.invoke(assignments, s.colony().getID(), s.cook().getUUID(), true);
      refused(s, "Protected Cook employment");
      protect.invoke(assignments, s.colony().getID(), s.cook().getUUID(), false);
      setting(s.test(), s.colony(), "workforce.enabled", "false");
      Rank rank = s.colony().getPermissions().getRankOwner();
      s.colony().getPermissions().setPermission(rank, Action.OPEN_CONTAINER, false);
      refused(s, "Withdrawn native container permission");
      s.colony().getPermissions().setPermission(rank, Action.OPEN_CONTAINER, true);
      Object policy = method(MilitaryConsumerGameTest.class, "select", GameTestHelper.class, IColony.class, ServerPlayer.class)
         .invoke(null, s.test(), s.colony(), s.owner());
      Method person = method(policy.getClass(), "person", ICitizenData.class, Availability.class, boolean.class);
      person.invoke(policy, s.cook(), Availability.EXPEDITION_RESERVED, false);
      method(policy.getClass(), "changed").invoke(policy);
      s.test()
         .assertTrue(
            ProviderMilitary.changeHold(s.cook(), CitizenOperation.ECONOMIC_WORK, s.job().getJobRegistryEntry().getKey(), s.restaurant().getID()) != null,
            "The selected real provider must actually reserve this Cook"
         );
      refused(s, "Actual selected provider reservation");
      person.invoke(policy, s.cook(), Availability.LOCAL_DEFENDER, true);
      method(policy.getClass(), "changed").invoke(policy);
      queryMeal(s, true, "Restored authority permits the same real personal meal without changing custody");
      LogUtils.getLogger()
         .info(
            "[NATIVE COOK MEAL GUARDS] PASS real native food selection, original eating/work guards, critical bounds, explicit authority/default restoration and unchanged requests/items"
         );
   }

   private static void refused(NativeCookMealHandoffGuardGameTest.Scene s, String reason) throws Exception {
      queryMeal(s, false, reason + " refuses personal-meal acceleration");
      List<ItemStack> stored = takeMeals(s.cook().getInventory());
      emptyEnd(s);
      outer(s, EatingState.DONE);
      release(s, false, reason + " refuses empty-meal continuation");

      for (ItemStack food : stored) {
         stock(s, s.cook().getInventory(), food);
      }
   }

   private static void emptyEnd(NativeCookMealHandoffGuardGameTest.Scene s) throws Exception {
      outer(s, EatingState.GO_TO_HUT);
      int before = s.emptyEnds()[0];
      Object result = method(EntityAIEatTask.class, "goToHut").invoke(s.eating());
      s.test()
         .assertTrue(
            result == EatingState.DONE && s.emptyEnds()[0] == before + 1,
            "The original native own-workplace meal method must actually return DONE with no ready food: " + result
         );
   }

   private static NativeCookMealHandoffGuardGameTest.ExpiryActor delayExpiryActor(NativeCookMealHandoffGuardGameTest.Scene s) throws Exception {
      Set<ITickingTransition<?>> transitions = Collections.newSetFromMap(new IdentityHashMap<>());

      for (String name : List.of("transitionMap", "eventTransitionMap")) {
         Field field = BasicStateMachine.class.getDeclaredField(name);
         field.setAccessible(true);
         Map<?, ?> registered = (Map<?, ?>)field.get(s.actor().getCitizenAI());
         s.test().assertTrue(registered.size() <= 128, "The declared native transition map must remain bounded");

         for (Object value : registered.values()) {
            for (Object transition : (List)value) {
               s.test().assertTrue(transition instanceof ITickingTransition, "Only actual native ticking transitions may receive fixture delays");
               transitions.add((ITickingTransition<?>)transition);
            }
         }
      }

      s.test()
         .assertTrue(
            !transitions.isEmpty() && transitions.size() <= 256 && s.actor().getCitizenAI().getState() == EatingState.GO_TO_HUT,
            "The expiry actor must retain its original native machine in the declared nonconsumable outer state"
         );
      int delay = Math.multiplyExact(1000, Math.max(1, s.actor().getCitizenAI().getTickRate()));

      for (ITickingTransition<?> transition : transitions) {
         transition.setTicksToUpdate(delay);
      }

      s.cook().setPaused(true);
      return new NativeCookMealHandoffGuardGameTest.ExpiryActor(s.emptyEnds()[0], inventory(s, s.cook().getInventory()), inventory(s, s.rack().getInventory()));
   }

   private static void assertExpiryActor(NativeCookMealHandoffGuardGameTest.Scene s, NativeCookMealHandoffGuardGameTest.ExpiryActor held) {
      s.test()
         .assertTrue(
            s.actor().getCitizenAI().getState() == EatingState.GO_TO_HUT
               && s.emptyEnds()[0] == held.emptyEnds()
               && s.cook().getEntity().orElse(null) == s.actor()
               && s.actor().getCitizenData() == s.cook()
               && s.cook().getJob() == s.job()
               && s.job().getWorkerAI() == s.work()
               && s.cook().getWorkBuilding() == s.restaurant()
               && s.cook().getHomeBuilding() == s.home()
               && s.cook().isPaused()
               && s.cook().getSaturation() == 0.0
               && inventory(s, s.cook().getInventory()).equals(held.bag())
               && inventory(s, s.rack().getInventory()).equals(held.rack()),
            "During real elapsed time, declared transition delays must preserve the exact Cook/job/stock and prevent another empty return or consumable outer state"
         );
   }

   private static void outer(NativeCookMealHandoffGuardGameTest.Scene s, IState target) {
      s.test()
         .assertTrue(
            s.actor().getCitizenAI().checkTransition(new AITarget(s.actor().getCitizenAI().getState(), target, 0))
               && s.actor().getCitizenAI().getState() == target,
            "Explicit guard staging must establish its real native outer state"
         );
   }

   private static void queryMeal(NativeCookMealHandoffGuardGameTest.Scene s, boolean expected, String reason) throws Exception {
      NativeCookMealHandoffGuardGameTest.Custody before = snapshot(s);
      boolean actual = NativeCookMealHandoff.criticalPersonalMeal(s.actor());
      s.test().assertTrue(actual == expected, reason + ": actual=" + actual);
      s.test().assertTrue(before.equals(snapshot(s)), reason + " must preserve native requests, stock, actor/job/AI identities and state");
   }

   private static void release(NativeCookMealHandoffGuardGameTest.Scene s, boolean expected, String reason) throws Exception {
      NativeCookMealHandoffGuardGameTest.Custody before = snapshot(s);
      boolean actual = NativeCookMealHandoff.releaseStaleEating(s.actor());
      s.test().assertTrue(actual == expected, reason + ": actual=" + actual);
      s.test().assertTrue(before.equals(snapshot(s)), reason + " must not write native state, work, stock, saturation or requests");
   }

   private static NativeCookMealHandoffGuardGameTest.Custody snapshot(NativeCookMealHandoffGuardGameTest.Scene s) throws Exception {
      return new NativeCookMealHandoffGuardGameTest.Custody(
         ((CompoundTag)s.colony().getRequestManager().serializeNBT(s.level().registryAccess())).copy(),
         ((CompoundTag)s.cook().getJob().serializeNBT(s.level().registryAccess())).copy(),
         s.actor().getPersistentData().copy(),
         inventory(s, s.cook().getInventory()),
         inventory(s, s.rack().getInventory()),
         s.cook().getJob(),
         s.cook().getJob().getWorkerAI(),
         s.cook().getHomeBuilding(),
         s.cook().getWorkBuilding(),
         s.actor().getCitizenAI().getState(),
         s.cook().getJob().getWorkerAI().getState(),
         s.lastState().get(s.controller()),
         s.actor().position(),
         s.cook().getSaturation(),
         s.cook().justAte(),
         s.cook().isPaused()
      );
   }

   private static List<Tag> inventory(NativeCookMealHandoffGuardGameTest.Scene s, IItemHandler inventory) {
      ArrayList<Tag> result = new ArrayList<>();

      for (int slot = 0; slot < inventory.getSlots(); slot++) {
         result.add(inventory.getStackInSlot(slot).saveOptional(s.level().registryAccess()).copy());
      }

      return List.copyOf(result);
   }

   private static List<ItemStack> takeMeals(IItemHandlerModifiable inventory) {
      ArrayList<ItemStack> result = new ArrayList<>();

      for (int slot = 0; slot < inventory.getSlots(); slot++) {
         if (inventory.getStackInSlot(slot).is(Items.BAKED_POTATO)) {
            result.add(inventory.getStackInSlot(slot).copy());
            inventory.setStackInSlot(slot, ItemStack.EMPTY);
         }
      }

      return result;
   }

   private static void removeMeal(IItemHandlerModifiable inventory) {
      takeMeals(inventory);
   }

   private static void clear(IItemHandlerModifiable inventory) {
      for (int slot = 0; slot < inventory.getSlots(); slot++) {
         inventory.setStackInSlot(slot, ItemStack.EMPTY);
      }
   }

   private static void stock(NativeCookMealHandoffGuardGameTest.Scene s, IItemHandler inventory, ItemStack stack) {
      s.test().assertTrue(ItemHandlerHelper.insertItemStacked(inventory, stack, false).isEmpty(), "Declared control stock must fit its actual inventory");
   }

   private static Method method(Class<?> type, String name, Class<?>... parameters) throws NoSuchMethodException {
      for (Class<?> current = type; current != null; current = current.getSuperclass()) {
         try {
            Method result = current.getDeclaredMethod(name, parameters);
            result.setAccessible(true);
            return result;
         } catch (NoSuchMethodException var5) {
         }
      }

      throw new NoSuchMethodException(type.getName() + "." + name);
   }

   private static void setting(GameTestHelper test, IColony colony, String key, String value) {
      test.assertTrue(
         ColonySettings.set(colony, ColonySettings.key(key), value, "Native Cook meal guard", false) == null, "The fixture setting must exist: " + key
      );
   }

   private static RuntimeException failed(Throwable error) {
      Throwable cause = error instanceof InvocationTargetException wrapped && wrapped.getCause() != null ? wrapped.getCause() : error;
      LogUtils.getLogger().error("Native Cook meal guard failed", cause);
      return cause instanceof RuntimeException runtime ? runtime : new IllegalStateException("Native Cook meal guard failed: " + cause, cause);
   }

   private record Custody(
      CompoundTag requests,
      CompoundTag job,
      CompoundTag actorData,
      List<Tag> bag,
      List<Tag> rack,
      Object nativeJob,
      Object worker,
      Object home,
      Object workplace,
      Object outer,
      Object workerState,
      Object lastState,
      Vec3 position,
      double saturation,
      boolean justAte,
      boolean paused
   ) {
   }

   private record ExpiryActor(int emptyEnds, List<Tag> bag, List<Tag> rack) {
   }

   private record Scene(
      GameTestHelper test,
      ServerLevel level,
      Colony colony,
      FakePlayer owner,
      BuildingCook restaurant,
      IBuilding home,
      TileEntityRack rack,
      ICitizenData cook,
      EntityCitizen actor,
      JobCook job,
      EntityAIWorkCook work,
      CitizenAI controller,
      EntityAIEatTask eating,
      Field lastState,
      int[] emptyEnds
   ) {
   }
}
