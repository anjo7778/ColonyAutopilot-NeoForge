// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package fixture;

import com.backwards.colonyautopilot.ColonySettings;
import com.google.gson.Gson;
import com.ldtteam.structurize.blueprints.v1.Blueprint;
import com.ldtteam.structurize.storage.StructurePackMeta;
import com.ldtteam.structurize.storage.StructurePacks;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.buildings.HiringMode;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.tileentities.AbstractTileEntityColonyBuilding;
import com.minecolonies.core.colony.Colony;
import com.minecolonies.core.colony.buildings.modules.LivingBuildingModule;
import com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule;
import com.minecolonies.core.colony.buildings.modules.settings.BoolSetting;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingBuilder;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingTownHall;
import com.minecolonies.core.entity.ai.workers.CitizenAI;
import com.minecolonies.core.entity.citizen.EntityCitizen;
import com.minecolonies.core.entity.pathfinding.navigation.AbstractAdvancedPathNavigate;
import com.minecolonies.core.tileentities.TileEntityRack;
import com.mojang.authlib.GameProfile;
import com.mojang.logging.LogUtils;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.Map.Entry;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Predicate;
import java.util.function.ToIntFunction;
import java.util.stream.IntStream;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestInfo;
import net.minecraft.gametest.framework.GameTestListener;
import net.minecraft.gametest.framework.GameTestRunner;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.ItemLike;
import net.minecraft.world.level.ClipContext.Fluid;
import net.minecraft.world.level.GameRules.BooleanValue;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.IItemHandlerModifiable;
import net.neoforged.neoforge.items.ItemHandlerHelper;

@GameTestHolder("colonyautopilot_kit_arrival")
@PrefixGameTestTemplate(false)
public final class PreparedKitArrivalGameTest {
   private static final String BASE = "com.backwards.colonyautopilot.";
   private static final String PACK = "Caledonia";
   private static final String PATH = "education/university1.blueprint";
   private static final ResourceLocation HUT = ResourceLocation.parse("minecolonies:blockhutuniversity");
   private static final Map<IColony, PreparedKitArrivalGameTest.Scene> ACTIVE = new IdentityHashMap<>();

   @GameTest(template = "colony", batch = "kit_arrival_paid", timeoutTicks = 8000)
   public static void oneAcceptedPlacementApproachPaysAtNativeArrivalWithoutAnotherReview(GameTestHelper test) {
      start(test, PreparedKitArrivalGameTest.Mode.PAID);
   }

   @GameTest(template = "colony", batch = "kit_arrival_goal_refusal", timeoutTicks = 8000)
   public static void aChangedActualPlacementGoalCannotSpendTheAcceptedApproach(GameTestHelper test) {
      start(test, PreparedKitArrivalGameTest.Mode.WITHDRAWN_GOAL);
   }

   @GameTest(template = "colony", batch = "kit_arrival_spending_refusal", timeoutTicks = 8000)
   public static void explicitSpendingWithdrawalCancelsTheAlreadyAcceptedApproach(GameTestHelper test) {
      start(test, PreparedKitArrivalGameTest.Mode.WITHDRAWN_SPENDING);
   }

   private static void start(final GameTestHelper test, final PreparedKitArrivalGameTest.Mode mode) {


      if (StructurePacks.getStructurePack("Caledonia") == null) {
         test.runAfterDelay(5L, () -> start(test, mode));
      } else {
         final CompletableFuture<Blueprint> design = StructurePacks.getBlueprintFuture(
            "Caledonia", "education/university1.blueprint", true, test.getLevel().registryAccess()
         );
         class Await {
            int polls;

            void ready() {
               if (!design.isDone()) {
                  test.assertTrue(++this.polls < 1000, "The actual University blueprint did not load before setup");
                  test.runAfterDelay(2L, this::ready);
               } else {
                  Blueprint blueprint = design.getNow(null);
                  test.assertTrue(blueprint != null, "The pinned native University blueprint must exist");
                  BlockPos center = test.absolutePos(new BlockPos(720000 + mode.ordinal() * 512, 80, 720000));
                  NativeFixtureReady.run(test, center, () -> PreparedKitArrivalGameTest.open(test, mode, center, blueprint));
               }
            }
         }

         new Await().ready();
      }
   }

   private static void open(GameTestHelper test, PreparedKitArrivalGameTest.Mode mode, BlockPos center, Blueprint blueprint) {
      ServerLevel level = test.getLevel();
      FakePlayer owner = FakePlayerFactory.get(level, new GameProfile(UUID.randomUUID(), "KitArrival"));
      owner.setPos(Vec3.atBottomCenterOf(center));
      owner.setInvulnerable(true);
      level.addNewPlayer(owner);
      Colony colony = (Colony)IColonyManager.getInstance().createColony(level, center, owner, "Native paid kit arrival", "Caledonia");
      test.assertTrue(colony != null, "The native kit-arrival colony must register");
      PreparedKitArrivalGameTest.Scene s = new PreparedKitArrivalGameTest.Scene();
      s.test = test;
      s.level = level;
      s.colony = colony;
      s.owner = owner;
      s.mode = mode;
      boolean daylight = level.getGameRules().getBoolean(GameRules.RULE_DAYLIGHT);
      AtomicBoolean closed = new AtomicBoolean();
      final Runnable cleanup = () -> {
         if (closed.compareAndSet(false, true)) {
            s.closed = true;
            ACTIVE.remove(colony);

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
            cleanup.run();
         }

         public void testFailed(GameTestInfo info, GameTestRunner runner) {
            cleanup.run();
         }

         public void testAddedForRerun(GameTestInfo before, GameTestInfo after, GameTestRunner runner) {
            cleanup.run();
         }
      });

      try {
         NativeCoordinatedSiteGameTests.prepareGround(test, colony, center);

         for (BlockPos at : BlockPos.betweenClosed(center.offset(-48, 0, -48), center.offset(48, 18, 48))) {
            level.setBlock(at, Blocks.AIR.defaultBlockState(), 2);
         }

         ((BooleanValue)level.getGameRules().getRule(GameRules.RULE_DAYLIGHT)).set(true, level.getServer());
         level.setDayTime(2400L);

         for (String key : List.of(
            "growth.enabled",
            "growth.expansion",
            "planning.realisticProgression",
            "planning.hutProcurement",
            "production.enabled",
            "strategy.allowSpending",
            "strategy.allowPlacement"
         )) {
            setting(s, key, "true");
         }

         for (String key : List.of(
            "growth.needsDriven",
            "autoupgrade.enabled",
            "providence.enabled",
            "research.autoResearch",
            "workshops.warehouseStock",
            "workshops.teachRecipes",
            "cooperation.enabled",
            "workforce.enabled",
            "housing.enabled",
            "planning.earlyUniversity",
            "planning.emergencyManagement",
            "planning.constructionPreflight",
            "planning.reserveUpgradeFootprints",
            "planning.coordinatedSites",
            "planning.districts",
            "growth.terraform",
            "growth.buildPaths",
            "growth.lightVillage",
            "growth.blueprintGroundOffset",
            "strategy.enabled"
         )) {
            setting(s, key, "false");
         }

         setting(s, "strategy.mode", "auto");
         setting(s, "growth.sitePaddingBlocks", "0");
         setting(s, "growth.searchRadiusBlocks", "48");
         hut(s, ModBlocks.blockHutTownHall, center.north(18), "fundamentals/townhall");
         BoolSetting moveIn = (BoolSetting)colony.getSettings().getSetting(BuildingTownHall.MOVE_IN);
         if (moveIn.getValue()) {
            moveIn.trigger();
         }

         hut(s, ModBlocks.blockHutWareHouse, center.west(18).south(15), "craftsmanship/storage/warehouse");
         s.builder = (BuildingBuilder)hut(s, ModBlocks.blockHutBuilder, center.east(12), "fundamentals/builder");
         BlockPos min = s.builder.getID().offset(-6, -1, -4);
         BlockPos max = s.builder.getID().offset(6, 3, 4);
         s.builder.setCorners(min, max);
         ((AbstractTileEntityColonyBuilding)level.getBlockEntity(s.builder.getID())).setSchematicCorners(min, max);
         BlockPos rackAt = s.builder.getID().west(5).south(3);
         s.table = rackAt.east();
         level.setBlockAndUpdate(rackAt, ModBlocks.blockRack.defaultBlockState());
         s.builder.registerBlockPosition(level.getBlockState(rackAt), rackAt, level);
         level.setBlockAndUpdate(s.table, Blocks.CRAFTING_TABLE.defaultBlockState());
         s.rack = (TileEntityRack)level.getBlockEntity(rackAt);
         s.home = hut(s, ModBlocks.blockHutHome, center.west(12).north(6), "fundamentals/residence");
         ((LivingBuildingModule)s.home.getModule(LivingBuildingModule.class)).setHiringMode(HiringMode.AUTO);
         WorkerBuildingModule module = (WorkerBuildingModule)s.builder.getModule(WorkerBuildingModule.class);
         module.setHiringMode(HiringMode.AUTO);
         NativeStrategicGovernorGameTests.staff(test, colony, s.builder, module, center.west(24));
         s.builderPerson = module.getFirstCitizen();
         s.builderJob = s.builderPerson.getJob();
         s.builderPerson.setPaused(true);
         s.person = colony.getCitizenManager().createAndRegisterCivilianData();
         s.person.setIsChild(false);
         colony.getCitizenManager().spawnOrCreateCivilian(s.person, level, List.of(center.west(6).south(3)), true);
         s.actor = (EntityCitizen)s.person.getEntity().orElseThrow();
         s.actor.setPersistenceRequired();
         s.person.setSaturation(20.0);
         s.person.setPaused(true);
         s.person.setJustAte(true);
         test.assertTrue(
            ((LivingBuildingModule)s.home.getModule(LivingBuildingModule.class)).assignCitizen(s.person),
            "The original unemployed adult must retain a native home"
         );
         s.growth = method("GrowthDirector", "active").invoke(null);
         method("GrowthDirector", "refreshDefaultStyle", IColony.class).invoke(s.growth, colony);
         Object key = method("ColonyAutopilot", "colonyKey", IColony.class).invoke(null, colony);
         ((Map)field(s.growth.getClass(), "blockedUntil").get(s.growth)).put(key, level.getGameTime() + 2400L);
         BlockPos preferred = center.east(22).south(27);
         test.assertTrue(
            method("DashboardSiteSettings", "setPlot", IColony.class, ResourceLocation.class, BlockPos.class)
               .invoke(null, colony, HUT, preferred)
               .equals(Boolean.TRUE),
            "Declare an actual preferred University plot"
         );
         NativeCookHungryContinuationGameTest.afterController(test, s.actor, controller -> {
            try {
               s.controller = controller;
               release(s, blueprint);
            } catch (Throwable failure) {
               throw failed(failure);
            }
         });
      } catch (Throwable failure) {
         cleanup.run();
         throw failed(failure);
      }
   }

   private static void release(PreparedKitArrivalGameTest.Scene s, Blueprint blueprint) throws Exception {
      GameTestHelper test = s.test;
      ServerLevel level = s.level;
      test.assertTrue(NativeCookHungryContinuationGameTest.controllerOwns(s.controller, s.actor), "Keep the exact native controller and actor");
      test.assertTrue(
         !s.person.isChild() && s.person.getJob() == null && s.person.getWorkBuilding() == null && !s.builder.hasWorkOrder(),
         "The observed Growth19 route uses a genuinely unemployed adult, not a fabricated idle job"
      );
      s.person.setPaused(false);
      s.person.setJustAte(false);
      s.person.setSaturation(20.0);

      for (int slot = 0; slot < s.person.getInventory().getSlots(); slot++) {
         s.person.getInventory().setStackInSlot(slot, ItemStack.EMPTY);
      }

      s.person.getInventory().setStackInSlot(0, new ItemStack(Items.BREAD, 4));
      s.actor.setNoAi(false);
      Item tool = (Item)BuiltInRegistries.ITEM.get(ResourceLocation.parse("structurize:sceptergold"));
      s.tool = recipe(s, new ItemStack(tool));
      s.kit = recipe(s, new ItemStack(ModBlocks.blockHutUniversity));
      LinkedHashMap<Item, Integer> inputs = new LinkedHashMap<>(s.kit.bill());
      test.assertTrue(Objects.equals(inputs.remove(tool), 1) && s.tool.output().getCount() == 1, "The native kit must use one native Build Tool");
      s.tool.bill().forEach((item, count) -> inputs.merge(item, count, Integer::sum));
      test.assertTrue(
         inputs.equals(Map.of(Items.OAK_PLANKS, 6, Items.BOOK, 2, Items.STICK, 2, Items.COBBLESTONE, 1)),
         "Declare only the exact two-step Growth19 native bill: " + inputs
      );

      for (Entry<Item, Integer> entry : inputs.entrySet()) {
         test.assertTrue(
            ItemHandlerHelper.insertItemStacked(s.rack.getInventory(), new ItemStack((ItemLike)entry.getKey(), entry.getValue()), false).isEmpty(),
            "Every finite native input must fit the owned rack"
         );
      }

      s.rack.setChanged();
      s.initial = snapshot(s.rack.getInventory());
      s.afterTool = apply(inputs, s.tool);
      s.afterKit = apply(s.afterTool, s.kit);
      test.assertTrue(
         s.actor.position().distanceToSqr(Vec3.atCenterOf(s.table)) > 100.0 && !reachable(s, s.table), "The original adult starts outside native table reach"
      );
      ACTIVE.put(s.colony, s);
      s.inPlacement = true;
      Class<?> stepType = Class.forName("com.backwards.colonyautopilot.GrowthDirector$ResolvedStep");
      Constructor<?> constructor = stepType.getDeclaredConstructor(Block.class, String.class, int.class, int.class);
      constructor.setAccessible(true);
      Object step = constructor.newInstance(ModBlocks.blockHutUniversity, "University", 0, 1);

      try {
         method(
               "GrowthDirector",
               "completePlacement",
               IColony.class,
               ServerLevel.class,
               stepType,
               Block.class,
               StructurePackMeta.class,
               Blueprint.class,
               Class.forName("com.backwards.colonyautopilot.StrategicAction")
            )
            .invoke(s.growth, s.colony, level, step, ModBlocks.blockHutUniversity, StructurePacks.getStructurePack("Caledonia"), blueprint, null);
      } finally {
         s.inPlacement = false;
      }

      Object key = method("ColonyAutopilot", "colonyKey", IColony.class).invoke(null, s.colony);
      Map<?, ?> holds = (Map<?, ?>)field(s.growth.getClass(), "materialPlacements").get(s.growth);
      Map byHut = (Map)holds.get(key);
      s.originalHold = byHut == null ? null : byHut.get(ModBlocks.blockHutUniversity);
      test.assertTrue(
         s.originalHold != null && s.procureCalls == 1 && s.moves == 1 && s.accepted == 1 && s.commits == 0 && same(s.initial, s.rack.getInventory()),
         "One genuine completePlacement must retain its actual goal after exactly one funded accepted approach; calls="
            + s.procureCalls
            + " moves="
            + s.moves
            + " accepted="
            + s.accepted
            + " hold="
            + s.originalHold
      );
      if (s.mode == PreparedKitArrivalGameTest.Mode.WITHDRAWN_GOAL) {
         BlockPos actualSite = (BlockPos)component(s.originalHold, "site");
         test.assertTrue(
            method("DashboardControls", "plot", IColony.class, ResourceLocation.class, BlockPos.class, String.class)
                  .invoke(null, s.colony, HUT, actualSite.east(8), "GameTest")
               == null,
            "Withdraw the exact goal through the real plot control"
         );
         test.assertTrue(!byHut.containsKey(ModBlocks.blockHutUniversity), "The real plot control must remove the original retained placement");
      }

      if (s.mode == PreparedKitArrivalGameTest.Mode.WITHDRAWN_SPENDING) {
         setting(s, "strategy.allowSpending", "false");
      }

      s.releasedAt = level.getGameTime();
      s.previous = s.actor.position();
      s.released = true;
      log(
         s,
         "released",
         Map.of(
            "initial",
            inputs.toString(),
            "afterTool",
            s.afterTool.toString(),
            "afterKit",
            s.afterKit.toString(),
            "callerReviewSuppressedUntil",
            ((Map)field(s.growth.getClass(), "blockedUntil").get(s.growth)).get(key).toString()
         )
      );
      test.runAfterDelay(1L, () -> watch(s));
   }

   private static void watch(PreparedKitArrivalGameTest.Scene s) {
      if (!s.closed) {
         s.colony.getPackageManager().getCloseSubscribers().add(s.owner);
         Vec3 displacement = s.actor.position().subtract(s.previous);
         s.walked = s.walked + displacement.length();
         s.maxStep = Math.max(s.maxStep, displacement.length());
         s.previous = s.actor.position();
         s.test
            .assertTrue(
               displacement.length() < 2.5
                  && s.actor.isAlive()
                  && !s.actor.isNoAi()
                  && s.person.getEntity().orElse(null) == s.actor
                  && !s.person.isChild()
                  && s.person.getJob() == null
                  && s.person.getWorkBuilding() == null
                  && s.person.getHomeBuilding() == s.home
                  && s.builderPerson.getJob() == s.builderJob
                  && !s.builder.hasWorkOrder()
                  && NativeCookHungryContinuationGameTest.originalController(s.actor) == s.controller
                  && s.procureCalls == 1
                  && s.moves == 1,
               "No extra procurement, forced movement, new controller, reassignment or native order may produce this kit"
            );
         long elapsed = s.level.getGameTime() - s.releasedAt;
         if (reachable(s, s.table) && reachable(s, s.rack.getBlockPos()) && s.firstVisit < 0L) {
            s.firstVisit = s.level.getGameTime();
            log(s, "native-arrival", null);
         }

         if (s.mode == PreparedKitArrivalGameTest.Mode.PAID && s.commits == 2) {
            s.test
               .assertTrue(
                  s.firstCommit >= s.releasedAt && s.walked > 6.0 && totals(s.rack.getInventory()).equals(s.afterKit),
                  "Both real recipe debits must retain the exact finite output and every native remainder"
               );
            log(s, "PASS", null);
            s.test.succeed();
         } else {
            if (s.mode != PreparedKitArrivalGameTest.Mode.PAID) {
               s.test
                  .assertTrue(s.commits == 0 && same(s.initial, s.rack.getInventory()), "A withdrawn goal or spending grant must leave every input unchanged");
               if (elapsed >= 410L) {
                  s.test.assertTrue(s.firstVisit >= 0L && s.walked > 6.0, "The refusal must hold despite a real native visit to the funded table");
                  log(s, "PASS_REFUSAL", null);
                  s.test.succeed();
                  return;
               }
            }

            if (elapsed % 40L == 0L) {
               log(s, "waiting", null);
            }

            s.test
               .assertTrue(
                  elapsed <= 420L,
                  "KIT_ARRIVAL_MISSED_FOLLOW_THROUGH: one accepted native approach, no extra review; visits="
                     + s.firstVisit
                     + " commits="
                     + s.commits
                     + " physical="
                     + totals(s.rack.getInventory())
                     + " walked="
                     + s.walked
               );
            s.test.runAfterDelay(1L, () -> watch(s));
         }
      }
   }

   public static void procurement(IColony colony, ItemStack wanted) {
      PreparedKitArrivalGameTest.Scene s = ACTIVE.get(colony);
      if (s != null && !s.closed && wanted.is(ModBlocks.blockHutUniversity.asItem())) {
         s.procureCalls++;
      }
   }

   public static void movement(AbstractAdvancedPathNavigate navigation, double x, double y, double z, Boolean accepted) {
      if (accepted != null) {
         for (PreparedKitArrivalGameTest.Scene s : ACTIVE.values()) {
            if (!s.closed && s.actor.getNavigation() == navigation) {
               s.moves++;
               if (accepted) {
                  s.accepted++;
               }

               log(s, "native-moveTo", List.of(x, y, z, accepted));
            }
         }
      }
   }

   public static void committed(Object trial, IItemHandlerModifiable inventory, Object step, boolean paid) {
      if (paid) {
         for (PreparedKitArrivalGameTest.Scene s : ACTIVE.values()) {
            if (!s.closed && s.rack.getInventory() == inventory) {
               try {
                  s.test
                     .assertTrue(
                        s.released
                           && !s.inPlacement
                           && s.mode == PreparedKitArrivalGameTest.Mode.PAID
                           && s.procureCalls == 1
                           && s.accepted == 1
                           && reachable(s, s.table)
                           && reachable(s, s.rack.getBlockPos()),
                        "Only a current native physical arrival may pay the accepted bill"
                     );
                  PreparedKitArrivalGameTest.Recipe recipe = s.commits == 0 ? s.tool : s.kit;
                  ItemStack[] before = (ItemStack[])field(trial.getClass(), "slots").get(trial);
                  s.test
                     .assertTrue(
                        s.commits < 2
                           && ItemStack.matches((ItemStack)component(step, "result"), recipe.output())
                           && apply(totals(List.of(before)), recipe).equals(totals(inventory))
                           && same(List.of((ItemStack[])component(step, "after")), inventory),
                        "The actual Trial.commit must debit the current registered native bill with exact output and slot contents"
                     );
                  s.commits++;
                  if (s.firstCommit < 0L) {
                     s.firstCommit = s.level.getGameTime();
                  }

                  s.lastPayment = recipe.output().toString();
                  log(s, "actual-paid-commit", totals(inventory).toString());
               } catch (Throwable failure) {
                  throw failed(failure);
               }
            }
         }
      }
   }

   private static PreparedKitArrivalGameTest.Recipe recipe(PreparedKitArrivalGameTest.Scene s, ItemStack wanted) throws Exception {
      Class<?> type = Class.forName("com.backwards.colonyautopilot.RegistryRecipes");
      Constructor<?> constructor = type.getDeclaredConstructor();
      constructor.setAccessible(true);
      List<?> templates = (List<?>)method(type, "forOutput", ServerLevel.class, ItemStack.class).invoke(constructor.newInstance(), s.level, wanted);
      Item tool = (Item)BuiltInRegistries.ITEM.get(ResourceLocation.parse("structurize:sceptergold"));
      Set<Item> declared = Set.of(Items.OAK_PLANKS, Items.BOOK, Items.STICK, Items.COBBLESTONE, tool);

      for (Object template : templates) {
         for (List<ItemStack> variant : (List<List<ItemStack>>)method(type, "variants", template.getClass(), Predicate.class, ToIntFunction.class)
            .invoke(null, template, (Predicate<ItemStack>)item -> declared.contains(item.getItem()), (ToIntFunction<ItemStack>)item -> 0)) {
            Object result = method(template.getClass(), "tableResult", ServerLevel.class, List.class).invoke(template, s.level, variant);
            if (result != null) {
               LinkedHashMap<Item, Integer> bill = new LinkedHashMap<>();
               variant.stream().filter(item -> !item.isEmpty()).forEach(item -> bill.merge(item.getItem(), item.getCount(), Integer::sum));
               s.test.assertTrue(!bill.isEmpty(), "The actual registered recipe must require finite paid inputs");
               return new PreparedKitArrivalGameTest.Recipe(
                  Map.copyOf(bill), (ItemStack)component(result, "output"), (List<ItemStack>)component(result, "remainders")
               );
            }
         }
      }

      throw new IllegalStateException("No registered native variant matches the declared Growth19 stock for " + wanted);
   }

   private static Map<Item, Integer> apply(Map<Item, Integer> before, PreparedKitArrivalGameTest.Recipe recipe) {
      HashMap<Item, Integer> after = new HashMap<>(before);
      recipe.bill().forEach((item, count) -> after.merge(item, -count, Integer::sum));
      after.merge(recipe.output().getItem(), recipe.output().getCount(), Integer::sum);
      recipe.remainders().forEach(item -> {
         if (!item.isEmpty()) {
            after.merge(item.getItem(), item.getCount(), Integer::sum);
         }
      });
      if (after.values().stream().anyMatch(count -> count < 0)) {
         throw new IllegalStateException("A native recipe debit is not physically funded");
      }

      after.values().removeIf(count -> count == 0);
      return Map.copyOf(after);
   }

   private static List<ItemStack> snapshot(IItemHandler inventory) {
      ArrayList<ItemStack> copy = new ArrayList<>();

      for (int i = 0; i < inventory.getSlots(); i++) {
         copy.add(inventory.getStackInSlot(i).copy());
      }

      return List.copyOf(copy);
   }

   private static boolean same(List<ItemStack> expected, IItemHandler inventory) {
      return expected.size() == inventory.getSlots()
         && IntStream.range(0, expected.size()).allMatch(i -> ItemStack.matches(expected.get(i), inventory.getStackInSlot(i)));
   }

   private static Map<Item, Integer> totals(IItemHandler inventory) {
      return totals(snapshot(inventory));
   }

   private static Map<Item, Integer> totals(List<ItemStack> stacks) {
      HashMap<Item, Integer> counts = new HashMap<>();

      for (ItemStack item : stacks) {
         if (!item.isEmpty()) {
            counts.merge(item.getItem(), item.getCount(), Integer::sum);
         }
      }

      return counts;
   }

   private static boolean reachable(PreparedKitArrivalGameTest.Scene s, BlockPos target) {
      Vec3 center = Vec3.atCenterOf(target);
      return s.actor.getEyePosition().distanceToSqr(center) <= 13.0
         && s.level
            .clip(new ClipContext(s.actor.getEyePosition(), center, net.minecraft.world.level.ClipContext.Block.OUTLINE, Fluid.NONE, s.actor))
            .getBlockPos()
            .equals(target);
   }

   private static void log(PreparedKitArrivalGameTest.Scene s, String event, Object detail) {
      LinkedHashMap<String, Object> row = new LinkedHashMap<>();
      row.put("event", event);
      row.put("mode", s.mode.name());
      row.put("tick", s.level.getGameTime());
      row.put("elapsed", s.released ? s.level.getGameTime() - s.releasedAt : -1L);
      row.put("actor", s.actor.getUUID().toString());
      row.put("position", s.actor.position().toString());
      row.put("food", s.person.getSaturation());
      row.put("procureCalls", s.procureCalls);
      row.put("moves", s.moves);
      row.put("accepted", s.accepted);
      row.put("commits", s.commits);
      row.put("firstVisit", s.firstVisit);
      row.put("firstCommit", s.firstCommit);
      row.put("walked", s.walked);
      row.put("maxStep", s.maxStep);
      row.put("physical", totals(s.rack.getInventory()).toString());
      row.put("detail", detail);
      LogUtils.getLogger().info("[NATIVE KIT ARRIVAL] {}", new Gson().toJson(row));
   }

   private static IBuilding hut(PreparedKitArrivalGameTest.Scene s, Block block, BlockPos at, String path) {
      return NativeStrategicGovernorGameTests.hut(s.test, s.colony, block, at, path, 1);
   }

   private static void setting(PreparedKitArrivalGameTest.Scene s, String key, String value) {
      s.test.assertTrue(ColonySettings.set(s.colony, ColonySettings.key(key), value, "GameTest", false) == null, "Invalid setting " + key);
   }

   private static Object component(Object value, String name) throws Exception {
      return method(value.getClass(), name).invoke(value);
   }

   private static Field field(Class<?> type, String name) throws Exception {
      Field f = type.getDeclaredField(name);
      f.setAccessible(true);
      return f;
   }

   private static Method method(String type, String name, Class<?>... args) throws Exception {
      return method(Class.forName("com.backwards.colonyautopilot." + type), name, args);
   }

   private static Method method(Class<?> type, String name, Class<?>... args) throws Exception {
      Method m = type.getDeclaredMethod(name, args);
      m.setAccessible(true);
      return m;
   }

   private static RuntimeException failed(Throwable failure) {
      while (failure instanceof InvocationTargetException && failure.getCause() != null) {
         failure = failure.getCause();
      }

      return failure instanceof RuntimeException r ? r : new IllegalStateException(failure);
   }

   private enum Mode {
      PAID,
      WITHDRAWN_GOAL,
      WITHDRAWN_SPENDING;
   }

   private record Recipe(Map<Item, Integer> bill, ItemStack output, List<ItemStack> remainders) {
   }

   private static final class Scene {
      GameTestHelper test;
      ServerLevel level;
      Colony colony;
      FakePlayer owner;
      BuildingBuilder builder;
      IBuilding home;
      ICitizenData person;
      ICitizenData builderPerson;
      EntityCitizen actor;
      TileEntityRack rack;
      BlockPos table;
      Object builderJob;
      Object originalHold;
      CitizenAI controller;
      Object growth;
      PreparedKitArrivalGameTest.Mode mode;
      PreparedKitArrivalGameTest.Recipe tool;
      PreparedKitArrivalGameTest.Recipe kit;
      List<ItemStack> initial;
      Map<Item, Integer> afterTool;
      Map<Item, Integer> afterKit;
      Vec3 previous;
      long releasedAt;
      long firstVisit = -1L;
      long firstCommit = -1L;
      int procureCalls;
      int moves;
      int accepted;
      int commits;
      double walked;
      double maxStep;
      boolean released;
      boolean closed;
      boolean inPlacement;
      String lastPayment = "";
   }
}
