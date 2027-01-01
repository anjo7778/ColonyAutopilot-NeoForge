package fixture;

import com.backwards.colonyautopilot.ColonySettings;
import com.backwards.colonyautopilot.api.AddonApi.Region;
import com.google.common.reflect.TypeToken;
import com.ldtteam.structurize.storage.StructurePacks;
import com.minecolonies.api.blocks.AbstractBlockHut;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.buildings.HiringMode;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.jobs.IJob;
import com.minecolonies.api.colony.requestsystem.request.IRequest;
import com.minecolonies.api.colony.requestsystem.requestable.StackList;
import com.minecolonies.api.colony.requestsystem.requestable.deliveryman.Delivery;
import com.minecolonies.api.colony.requestsystem.token.IToken;
import com.minecolonies.api.entity.ai.JobStatus;
import com.minecolonies.api.entity.citizen.AbstractEntityCitizen;
import com.minecolonies.api.tileentities.AbstractTileEntityColonyBuilding;
import com.minecolonies.core.colony.Colony;
import com.minecolonies.core.colony.buildings.modules.CourierAssignmentModule;
import com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule;
import com.minecolonies.core.colony.buildings.modules.settings.BoolSetting;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingTownHall;
import com.minecolonies.core.colony.jobs.JobDeliveryman;
import com.minecolonies.core.tileentities.TileEntityRack;
import com.mojang.authlib.GameProfile;
import com.mojang.logging.LogUtils;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.Map.Entry;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Predicate;
import java.util.function.ToIntFunction;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestInfo;
import net.minecraft.gametest.framework.GameTestListener;
import net.minecraft.gametest.framework.GameTestRunner;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.ItemLike;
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

@GameTestHolder("colonyautopilot_prepared_procurement")
@PrefixGameTestTemplate(false)
public final class PreparedProcurementGameTest {
   private static final String BASE = "com.backwards.colonyautopilot.";
   private static final String PREFIX = "Autopilot hut ingredients / ";
   private static final ItemStack WANTED = new ItemStack(ModBlocks.blockHutBuilder);

   @GameTest(template = "colony", batch = "prepared_paid_procurement", timeoutTicks = 18000)
   public static void tenEmployedAdultsDeliverWarehouseInputsAndCraftAtTheirOwnBuilderTable(GameTestHelper test) {
      open(test, false);
   }

   @GameTest(template = "colony", batch = "prepared_procurement_holds", timeoutTicks = 2400)
   public static void pausedOrProtectedBuildersCannotOrderOrSpendWarehouseInputs(GameTestHelper test) {
      open(test, true);
   }

   private static void open(GameTestHelper test, boolean holds) {
      open(test, holds, WANTED, false);
   }

   static void university(GameTestHelper test, boolean holds, boolean missingBooks) {
      open(test, holds, new ItemStack(ModBlocks.blockHutUniversity), missingBooks);
   }

   private static void open(final GameTestHelper test, final boolean holds, final ItemStack wanted, final boolean missingBooks) {


      if (StructurePacks.getStructurePack("Caledonia") == null) {
         test.runAfterDelay(5L, () -> open(test, holds, wanted, missingBooks));
      } else {
         final ServerLevel level = test.getLevel();
         final BlockPos center = test.absolutePos(new BlockPos(256 + (holds ? 256 : 0), 80, 256));
         final FakePlayer owner = FakePlayerFactory.get(level, new GameProfile(UUID.randomUUID(), "PreparedProcurement"));
         owner.setPos(Vec3.atBottomCenterOf(center));
         owner.setInvulnerable(true);
         level.addNewPlayer(owner);
         final ArrayList<ChunkPos> tickets = new ArrayList<>();

         for (int x = center.getX() - 32 >> 4; x <= center.getX() + 32 >> 4; x++) {
            for (int z = center.getZ() - 32 >> 4; z <= center.getZ() + 32 >> 4; z++) {
               ChunkPos chunk = new ChunkPos(x, z);
               if (!level.getForcedChunks().contains(chunk.toLong())) {
                  level.setChunkForced(x, z, true);
                  tickets.add(chunk);
               }
            }
         }

         class Await {
            int polls;

            void check() {
               if (!level.isPositionEntityTicking(center)) {
                  test.assertTrue(this.polls++ < 1000, "Prepared procurement chunks did not become entity ticking");
                  test.runAfterDelay(1L, this::check);
               } else {
                  PreparedProcurementGameTest.begin(test, center, owner, tickets, holds, wanted, missingBooks);
               }
            }
         }

         test.runAfterDelay(1L, new Await()::check);
      }
   }

   private static void begin(
      GameTestHelper test, BlockPos center, FakePlayer owner, List<ChunkPos> tickets, boolean holds, ItemStack wanted, boolean missingBooks
   ) {
      ServerLevel level = test.getLevel();
      Colony colony = (Colony)IColonyManager.getInstance().createColony(level, center, owner, "Prepared paid procurement", "Caledonia");
      test.assertTrue(colony != null, "Prepared procurement colony must register");
      boolean daylight = level.getGameRules().getBoolean(GameRules.RULE_DAYLIGHT);
      AtomicBoolean closed = new AtomicBoolean();
      final Runnable close = () -> {
         if (closed.compareAndSet(false, true)) {
            try {
               IColonyManager.getInstance().deleteColonyByWorld(colony.getID(), false, level);
            } finally {
               owner.discard();
               tickets.forEach(chunk -> level.setChunkForced(chunk.x, chunk.z, false));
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

         public void testAddedForRerun(GameTestInfo before, GameTestInfo after, GameTestRunner runner) {
            close.run();
         }
      });

      try {
         NativeCoordinatedSiteGameTests.prepareGround(test, colony, center);

         for (BlockPos pos : BlockPos.betweenClosed(center.offset(-30, 0, -30), center.offset(30, 5, 30))) {
            level.setBlock(pos, Blocks.AIR.defaultBlockState(), 2);
         }

         ((BooleanValue)level.getGameRules().getRule(GameRules.RULE_DAYLIGHT)).set(false, level.getServer());
         level.setDayTime(2400L);

         for (String key : List.of(
            "growth.enabled",
            "autoupgrade.enabled",
            "providence.enabled",
            "research.autoResearch",
            "production.enabled",
            "workshops.warehouseStock",
            "workshops.teachRecipes",
            "cooperation.enabled",
            "tweaks.villageGolem"
         )) {
            setting(test, colony, key, "false");
         }

         setting(test, colony, "workforce.enabled", "true");
         setting(test, colony, "strategy.mode", "auto");
         setting(test, colony, "strategy.allowSpending", "true");
         IBuilding hall = hut(test, colony, ModBlocks.blockHutTownHall, center, "fundamentals/townhall");
         BoolSetting moveIn = (BoolSetting)colony.getSettings().getSetting(BuildingTownHall.MOVE_IN);
         if (moveIn.getValue()) {
            moveIn.trigger();
         }

         station(test, hall);
         IBuilding warehouse = hut(test, colony, ModBlocks.blockHutWareHouse, center.east(12), "craftsmanship/storage/warehouse");
         TileEntityRack source = station(test, warehouse);
         ArrayList<ICitizenData> builders = new ArrayList<>();

         for (int i = 0; i < 3; i++) {
            IBuilding building = hut(test, colony, ModBlocks.blockHutBuilder, center.offset(-12, 0, (i - 1) * 9), "fundamentals/builder");
            station(test, building);
            ICitizenData builder = staff(test, colony, building, building.getID().north());
            builder.setJobStatus(JobStatus.STUCK);
            builders.add(builder);
         }

         ArrayList<ICitizenData> couriers = new ArrayList<>();

         for (int i = 0; i < 2; i++) {
            IBuilding building = hut(test, colony, ModBlocks.blockHutDeliveryman, center.offset(12, 0, 9 + i * 8), "craftsmanship/storage/deliveryman");
            ICitizenData courier = staff(test, colony, building, building.getID().west());
            test.assertTrue(
               ((CourierAssignmentModule)warehouse.getModule(CourierAssignmentModule.class)).assignCitizen(courier),
               "Each existing native Courier must be assigned to the Warehouse"
            );
            couriers.add(courier);
         }

         List<AbstractBlockHut<? extends AbstractBlockHut<?>>> blocks = List.of(
            ModBlocks.blockHutSawmill, ModBlocks.blockHutMiner, ModBlocks.blockHutLumberjack, ModBlocks.blockHutFarmer, ModBlocks.blockHutCook
         );
         List<String> paths = List.of(
            "craftsmanship/carpentry/sawmill", "fundamentals/miner", "fundamentals/lumberjack", "agriculture/horticulture/farmer", "fundamentals/cook"
         );

         for (int i = 0; i < blocks.size(); i++) {
            IBuilding building = hut(test, colony, (Block)blocks.get(i), center.offset((i - 2) * 9, 0, -22), paths.get(i));
            staff(test, colony, building, building.getID().south());
         }

         List<ICitizenData> people = List.copyOf(colony.getCitizenManager().getCitizens());
         test.assertTrue(
            people.size() == 10 && people.stream().allMatch(person -> person.getJob() != null && person.getWorkBuilding() != null),
            "This regression starts with exactly ten employed adults and no spare free citizen"
         );
         HashMap<ICitizenData, IJob<?>> jobs = new HashMap<>();
         HashMap<ICitizenData, IBuilding> workplaces = new HashMap<>();

         for (ICitizenData person : people) {
            jobs.put(person, person.getJob());
            workplaces.put(person, person.getWorkBuilding());
         }

         PreparedProcurementGameTest.Recipe recipe = recipe(test, level, wanted);

         for (Entry<Item, Integer> input : recipe.bill().entrySet()) {
            if (!missingBooks || input.getKey() != Items.BOOK) {
               int quantity = Math.max(input.getValue(), input.getKey().getDefaultMaxStackSize());
               test.assertTrue(
                  ItemHandlerHelper.insertItemStacked(source.getInventory(), new ItemStack((ItemLike)input.getKey(), quantity), false).isEmpty(),
                  "The declared finite Warehouse recipe inputs must fit its real rack"
               );
            }
         }

         PreparedProcurementGameTest.Scene scene = new PreparedProcurementGameTest.Scene(
            test,
            level,
            colony,
            owner,
            warehouse,
            builders,
            couriers,
            people,
            jobs,
            workplaces,
            recipe,
            wanted,
            missingBooks,
            totals(colony),
            level.getGameTime()
         );
         if (wanted.is(ModBlocks.blockHutUniversity.asItem())) {
            test.assertTrue(
               recipe.bill().getOrDefault(Items.OAK_PLANKS, 0) == 6
                  && recipe.bill().getOrDefault(Items.BOOK, 0) == 2
                  && totals(colony).getOrDefault(Items.ACACIA_PLANKS, 0) == 0
                  && totals(colony).getOrDefault(Items.ACACIA_LOG, 0) == 0,
               "University alternative control must use the native six-Oak/two-Book bill with no unavailable Acacia supplied"
            );
         }

         test.assertTrue(
            count(warehouse.getItemHandlerCap(), wanted.getItem()) == 0
               && builders.stream()
                  .allMatch(person -> recipe.bill().keySet().stream().allMatch(item -> count(person.getWorkBuilding().getItemHandlerCap(), item) == 0)),
            "The initial kit must be absent and every Builder must start without recipe inputs"
         );
         if (!missingBooks) {
            assertWarehouseFunded(scene, source);
         }

         if (holds) {
            holds(scene);
            test.succeed();
         } else {
            scene.reason = procure(scene);
            List<IToken<?>> requested = ingredientRequests(scene);
            test.assertTrue(
               !requested.isEmpty()
                  && requested.stream()
                     .allMatch(
                        token -> builders.stream()
                           .anyMatch(
                              person -> person.getWorkBuilding()
                                 .getOpenRequestsByRequestableType()
                                 .getOrDefault(TypeToken.of(StackList.class), List.of())
                                 .contains(token)
                           )
                     ),
               "Warehouse-only stock must create a real native delivery to an eligible Builder, never wait at the unstaffed Hall/Warehouse: " + scene.reason
            );

            for (ICitizenData courier : couriers) {
               ((AbstractEntityCitizen)courier.getEntity().orElseThrow()).setNoAi(false);
            }

            watch(scene);
         }
      } catch (Throwable failure) {
         close.run();
         throw failure(failure);
      }
   }

   private static void watch(PreparedProcurementGameTest.Scene scene) {
      try {
         scene.colony.getPackageManager().getCloseSubscribers().add(scene.owner);
         scene.roots.addAll(ingredientRequests(scene));

         for (ICitizenData courier : scene.couriers) {
            for (IToken<?> token : ((JobDeliveryman)courier.getJob()).getTaskQueue()) {
               IRequest<?> request = scene.colony.getRequestManager().getRequestForToken(token);
               if (request != null
                  && request.getRequest() instanceof Delivery delivery
                  && scene.builders.stream().anyMatch(person -> person.getWorkBuilding().getID().equals(delivery.getTarget().getInDimensionLocation()))) {
                  scene.nativeRoute = true;
               }
            }

            if (scene.recipe.bill().keySet().stream().anyMatch(itemx -> count(courier.getInventory(), itemx) > 0)) {
               scene.courierHeld = true;
            }
         }

         if (scene.builders
            .stream()
            .anyMatch(person -> scene.recipe.bill().keySet().stream().anyMatch(itemx -> count(person.getWorkBuilding().getItemHandlerCap(), itemx) > 0))) {
            scene.arrived = true;
         }

         if ((scene.level.getGameTime() - scene.began) % 20L == 0L) {
            scene.reason = procure(scene);
         }

         assertJobs(scene);
         Map<Item, Integer> physical = totals(scene.colony);
         if (scene.missingBooks) {
            scene.test
               .assertTrue(
                  physical.getOrDefault(Items.BOOK, 0) == 0 && physical.getOrDefault(scene.wanted.getItem(), 0) == 0 && scene.craftBalance.isEmpty(),
                  "A Warehouse preference cannot invent missing Books, a kit, or a paid craft"
               );

            for (Item item : scene.recipe.bill().keySet()) {
               scene.test
                  .assertTrue(
                     physical.getOrDefault(item, 0).equals(scene.initial.getOrDefault(item, 0)),
                     "Unfunded native University inputs must remain physical stock: " + BuiltInRegistries.ITEM.getKey(item)
                  );
            }

            if (scene.level.getGameTime() - scene.began >= 2400L) {
               scene.test
                  .assertTrue(
                     scene.nativeRoute && scene.courierHeld && scene.arrived && !scene.roots.isEmpty(),
                     "Missing-Book control must exercise actual paid Oak delivery before holding the unfunded kit"
                  );
               LogUtils.getLogger().info("[PREPARED PROCUREMENT] PASS missing Books refused after native delivery; reason={}", scene.reason);
               scene.test.succeed();
               return;
            }
         }

         if (physical.getOrDefault(scene.wanted.getItem(), 0) <= 0) {
            if ((scene.level.getGameTime() - scene.began) % 400L == 0L) {
               LogUtils.getLogger()
                  .info(
                     "[PREPARED PROCUREMENT] elapsed={} reason={} route={} cargo={} arrived={} roots={}",
                     new Object[]{
                        scene.level.getGameTime() - scene.began, scene.reason, scene.nativeRoute, scene.courierHeld, scene.arrived, scene.roots.size()
                     }
                  );
            }

            scene.test.assertTrue(scene.level.getGameTime() - scene.began < 16000L, "Native paid procurement stalled: " + scene.reason);
            scene.test.runAfterDelay(1L, () -> watch(scene));
         } else {
            scene.test
               .assertTrue(
                  scene.nativeRoute && scene.courierHeld && scene.arrived && !scene.roots.isEmpty(),
                  "Paid crafting must follow observed native request ownership, physical Courier cargo and arrival at a Builder rack"
               );
            HashMap<Item, Integer> expected = new HashMap<>(scene.initial);
            scene.craftBalance.forEach((itemx, count) -> expected.merge(itemx, count, Integer::sum));
            HashSet<Item> checked = new HashSet<>(scene.recipe.bill().keySet());
            checked.addAll(scene.craftBalance.keySet());
            scene.test.assertTrue(scene.craftBalance.values().stream().anyMatch(count -> count < 0), "A real paid recipe chain must debit finite inputs");

            for (Item item : checked) {
               scene.test
                  .assertTrue(
                     physical.getOrDefault(item, 0).equals(expected.getOrDefault(item, 0)),
                     "Paid recipe input/remainder was duplicated or lost: " + BuiltInRegistries.ITEM.getKey(item)
                  );
            }

            scene.test
               .assertTrue(
                  physical.getOrDefault(scene.wanted.getItem(), 0) == scene.recipe.output().getCount()
                     && scene.builders.stream().mapToInt(person -> count(person.getWorkBuilding().getItemHandlerCap(), scene.wanted.getItem())).sum()
                        == scene.recipe.output().getCount(),
                  "Exactly the registered output batch must be crafted in an existing Builder's own storage"
               );
            Map<Item, Integer> before = physical;
            procure(scene);
            scene.test.assertTrue(totals(scene.colony).equals(before), "Recognizing an existing paid kit must not pay or craft it twice");
            LogUtils.getLogger()
               .info(
                  "[PREPARED PROCUREMENT] PASS ten employed, native routes={}, exact registered craft balance={}, output={}, elapsed={}",
                  new Object[]{scene.roots.size(), scene.craftBalance, scene.recipe.output(), scene.level.getGameTime() - scene.began}
               );
            scene.test.succeed();
         }
      } catch (Throwable failure) {
         throw failure(failure);
      }
   }

   private static void holds(PreparedProcurementGameTest.Scene scene) throws Exception {
      for (ICitizenData builder : scene.builders) {
         builder.setPaused(true);
      }

      for (int i = 0; i < 3; i++) {
         assertHeld(scene, procure(scene));
      }

      for (ICitizenData builder : scene.builders) {
         builder.setPaused(false);
      }

      Object saved = method("WorkforceAssignments", "get", ServerLevel.class).invoke(null, scene.level);
      Method protect = method("WorkforceAssignments", "protect", int.class, UUID.class, boolean.class);

      for (ICitizenData builder : scene.builders) {
         protect.invoke(saved, scene.colony.getID(), builder.getUUID(), true);
      }

      for (int i = 0; i < 3; i++) {
         assertHeld(scene, procure(scene));
      }

      assertJobs(scene);
   }

   private static void assertHeld(PreparedProcurementGameTest.Scene scene, String reason) {
      scene.test
         .assertTrue(
            reason.contains("available adult or idle Builder") && ingredientRequests(scene).isEmpty() && totals(scene.colony).equals(scene.initial),
            "An ineligible workforce must hold without requesting, moving or creating any paid supplies: " + reason
         );
   }

   private static void assertJobs(PreparedProcurementGameTest.Scene scene) {
      scene.test
         .assertTrue(
            scene.colony.getCitizenManager().getCurrentCitizenCount() == 10
               && scene.people
                  .stream()
                  .allMatch(person -> person.getJob() == scene.jobs.get(person) && person.getWorkBuilding() == scene.workplaces.get(person)),
            "Procurement must preserve all ten original native jobs and workplaces"
         );
   }

   private static List<IToken<?>> ingredientRequests(PreparedProcurementGameTest.Scene scene) {
      ArrayList<IToken<?>> result = new ArrayList<>();

      for (IBuilding building : scene.colony.getServerBuildingManager().getBuildings().values()) {
         for (IToken<?> token : building.getOpenRequestsByRequestableType().getOrDefault(TypeToken.of(StackList.class), List.of())) {
            IRequest<?> request = scene.colony.getRequestManager().getRequestForToken(token);
            if (request != null && request.getRequest() instanceof StackList list && list.getDescription().startsWith("Autopilot hut ingredients / ")) {
               result.add(token);
            }
         }
      }

      return result;
   }

   private static String procure(PreparedProcurementGameTest.Scene scene) throws Exception {
      Class<?> tick = Class.forName("com.backwards.colonyautopilot.TickBudget");
      Field left = tick.getDeclaredField("left");
      Field total = tick.getDeclaredField("total");
      left.setAccessible(true);
      total.setAccessible(true);
      left.setInt(null, total.getInt(null));
      Map<Item, Integer> before = totals(scene.colony);
      Map<BlockPos, Map<Item, Integer>> racks = rackTotals(scene.colony);
      String result = (String)method("HutRecipeProcurement", "procure", IColony.class, ServerLevel.class, ItemStack.class, Region.class)
         .invoke(null, scene.colony, scene.level, scene.wanted.copy(), null);
      Map<Item, Integer> delta = delta(before, totals(scene.colony));
      if (!delta.isEmpty()) {
         Map<BlockPos, Map<Item, Integer>> after = rackTotals(scene.colony);
         List<BlockPos> changed = racks.keySet().stream().filter(atx -> !racks.get(atx).equals(after.get(atx))).toList();
         scene.test
            .assertTrue(
               result.contains(" crafted ") && changed.size() == 1 && delta.equals(delta(racks.get(changed.getFirst()), after.get(changed.getFirst()))),
               "A synchronous procurement mutation must be exactly one paid recipe in one physical rack: " + result
            );
         BlockPos at = changed.getFirst();
         boolean reached = false;

         for (ICitizenData builder : scene.builders) {
            if (builder.getWorkBuilding().getContainers().contains(at)) {
               AbstractEntityCitizen actor = (AbstractEntityCitizen)builder.getEntity().orElseThrow();
               reached = (Boolean)method("HutRecipeProcurement", "inReach", ServerLevel.class, AbstractEntityCitizen.class, BlockPos.class)
                     .invoke(null, scene.level, actor, at)
                  && (Boolean)method("HutRecipeProcurement", "inReach", ServerLevel.class, AbstractEntityCitizen.class, BlockPos.class)
                     .invoke(null, scene.level, actor, at.east());
               if (reached) {
                  break;
               }
            }
         }

         scene.test
            .assertTrue(
               reached && nativeStep(scene.level, racks.get(at), delta),
               "Each observed debit/output/remainder must match a live registered table recipe at the serving Builder's reachable table: " + delta
            );
         delta.forEach((item, count) -> scene.craftBalance.merge(item, count, Integer::sum));
      }

      return result;
   }

   private static boolean nativeStep(ServerLevel level, Map<Item, Integer> before, Map<Item, Integer> delta) throws Exception {
      Class<?> type = Class.forName("com.backwards.colonyautopilot.RegistryRecipes");
      Constructor<?> constructor = type.getDeclaredConstructor();
      constructor.setAccessible(true);
      Object registry = constructor.newInstance();

      for (Entry<Item, Integer> output : delta.entrySet()) {
         if (output.getValue() > 0) {
            for (Object template : (List)method(type, "forOutput", ServerLevel.class, ItemStack.class)
               .invoke(registry, level, new ItemStack((ItemLike)output.getKey()))) {
               for (List<ItemStack> variant : (List<List<ItemStack>>)method(type, "variants", template.getClass(), Predicate.class, ToIntFunction.class)
                  .invoke(
                     null,
                     template,
                     (Predicate<ItemStack>)stack -> before.getOrDefault(stack.getItem(), 0) > 0,
                     (ToIntFunction<ItemStack>)stack -> before.getOrDefault(stack.getItem(), 0)
                  )) {
                  HashMap<Item, Integer> bill = new HashMap<>();
                  variant.stream().filter(stack -> !stack.isEmpty()).forEach(stack -> bill.merge(stack.getItem(), stack.getCount(), Integer::sum));
                  if (!bill.entrySet().stream().anyMatch(input -> before.getOrDefault(input.getKey(), 0) < input.getValue())) {
                     Object result = method(template.getClass(), "tableResult", ServerLevel.class, List.class).invoke(template, level, variant);
                     if (result != null) {
                        HashMap<Item, Integer> expected = new HashMap<>();
                        bill.forEach((item, count) -> expected.put(item, -count));
                        ItemStack product = (ItemStack)method(result.getClass(), "output").invoke(result);
                        expected.merge(product.getItem(), product.getCount(), Integer::sum);

                        for (ItemStack remainder : (List<ItemStack>)method(result.getClass(), "remainders").invoke(result)) {
                           expected.merge(remainder.getItem(), remainder.getCount(), Integer::sum);
                        }

                        expected.values().removeIf(count -> count == 0);
                        if (expected.equals(delta)) {
                           return true;
                        }
                     }
                  }
               }
            }
         }
      }

      return false;
   }

   private static Map<Item, Integer> delta(Map<Item, Integer> before, Map<Item, Integer> after) {
      HashMap<Item, Integer> result = new HashMap<>(after);
      before.forEach((item, count) -> result.merge(item, -count, Integer::sum));
      result.values().removeIf(count -> count == 0);
      return result;
   }

   private static PreparedProcurementGameTest.Recipe recipe(GameTestHelper test, ServerLevel level, ItemStack wanted) throws Exception {
      Class<?> type = Class.forName("com.backwards.colonyautopilot.RegistryRecipes");
      Constructor<?> constructor = type.getDeclaredConstructor();
      constructor.setAccessible(true);
      Object registry = constructor.newInstance();

      for (Object template : (List)method(type, "forOutput", ServerLevel.class, ItemStack.class).invoke(registry, level, wanted)) {
         for (List<ItemStack> variant : (List<List<ItemStack>>)method(type, "variants", template.getClass(), Predicate.class, ToIntFunction.class)
            .invoke(
               null,
               template,
               (Predicate<ItemStack>)stack -> !wanted.is(ModBlocks.blockHutUniversity.asItem()) || !stack.is(ItemTags.PLANKS) || stack.is(Items.OAK_PLANKS),
               (ToIntFunction<ItemStack>)stack -> 0
            )) {
            Object result = method(template.getClass(), "tableResult", ServerLevel.class, List.class).invoke(template, level, variant);
            if (result != null) {
               LinkedHashMap<Item, Integer> bill = new LinkedHashMap<>();
               variant.stream().filter(stack -> !stack.isEmpty()).forEach(stack -> bill.merge(stack.getItem(), stack.getCount(), Integer::sum));
               test.assertTrue(!bill.isEmpty(), "The installed hut recipe must require real finite ingredients");
               return new PreparedProcurementGameTest.Recipe(
                  bill, (ItemStack)method(result.getClass(), "output").invoke(result), (List<ItemStack>)method(result.getClass(), "remainders").invoke(result)
               );
            }
         }
      }

      throw new IllegalStateException("No registered native hut table recipe for " + wanted);
   }

   private static void assertWarehouseFunded(PreparedProcurementGameTest.Scene scene, TileEntityRack source) throws Exception {
      Class<?> root = Class.forName("com.backwards.colonyautopilot.HutRecipeProcurement");
      Field economy = root.getDeclaredField("economy");
      economy.setAccessible(true);
      Object planner = economy.get(null);
      Map<?, ?> available = (Map<?, ?>)method(planner.getClass(), "availableHutCraftStock", IColony.class, Region.class).invoke(planner, scene.colony, null);
      Class<?> trialType = Class.forName("com.backwards.colonyautopilot.HutRecipeProcurement$Trial");
      Constructor<?> trial = trialType.getDeclaredConstructor(IItemHandlerModifiable.class, Map.class);
      trial.setAccessible(true);
      Class<?> searchType = Class.forName("com.backwards.colonyautopilot.HutRecipeProcurement$Search");
      Constructor<?> search = searchType.getDeclaredConstructor(ServerLevel.class);
      search.setAccessible(true);
      scene.test
         .assertTrue(
            method(searchType, "ensure", trialType, ItemStack.class, Set.class, int.class)
                  .invoke(search.newInstance(scene.level), trial.newInstance(source.getInventory(), available), scene.wanted, new HashSet(), 0)
               != null,
            "The finite Warehouse must really fund the installed hut recipe after existing reservations"
         );
   }

   private static IBuilding hut(GameTestHelper test, IColony colony, Block block, BlockPos at, String path) {
      return NativeStrategicGovernorGameTests.hut(test, colony, block, at, path, 1);
   }

   private static TileEntityRack station(GameTestHelper test, IBuilding building) {
      BlockPos at = building.getID();
      AbstractTileEntityColonyBuilding tile = (AbstractTileEntityColonyBuilding)test.getLevel().getBlockEntity(at);
      tile.setSchematicCorners(at.offset(-3, -1, -3), at.offset(3, 3, 3));
      building.setCorners(at.offset(-3, -1, -3), at.offset(3, 3, 3));
      BlockPos rack = at.north(2);
      test.getLevel().setBlockAndUpdate(rack, ModBlocks.blockRack.defaultBlockState());
      building.registerBlockPosition(test.getLevel().getBlockState(rack), rack, test.getLevel());
      test.getLevel().setBlockAndUpdate(rack.east(), Blocks.CRAFTING_TABLE.defaultBlockState());
      return (TileEntityRack)test.getLevel().getBlockEntity(rack);
   }

   private static ICitizenData staff(GameTestHelper test, IColony colony, IBuilding building, BlockPos stand) {
      WorkerBuildingModule module = (WorkerBuildingModule)building.getModule(WorkerBuildingModule.class);
      module.setHiringMode(HiringMode.AUTO);
      NativeStrategicGovernorGameTests.staff(test, colony, building, module, stand);
      ICitizenData person = module.getFirstCitizen();
      person.setSaturation(20.0);
      AbstractEntityCitizen actor = (AbstractEntityCitizen)person.getEntity().orElseThrow();
      actor.setNoAi(true);
      actor.setPersistenceRequired();
      actor.setPos(Vec3.atBottomCenterOf(stand));

      for (int slot = 0; slot < person.getInventory().getSlots(); slot++) {
         person.getInventory().setStackInSlot(slot, ItemStack.EMPTY);
      }

      person.getInventory().setStackInSlot(0, new ItemStack(Items.BREAD, 16));
      return person;
   }

   private static Map<Item, Integer> totals(IColony colony) {
      HashMap<Item, Integer> result = new HashMap<>();

      for (Map<Item, Integer> stock : rackTotals(colony).values()) {
         stock.forEach((item, count) -> result.merge(item, count, Integer::sum));
      }

      for (ICitizenData person : colony.getCitizenManager().getCitizens()) {
         add(result, person.getInventory());
      }

      return result;
   }

   private static Map<BlockPos, Map<Item, Integer>> rackTotals(IColony colony) {
      HashMap<BlockPos, Map<Item, Integer>> result = new HashMap<>();
      HashSet<BlockPos> visited = new HashSet<>();

      for (IBuilding building : colony.getServerBuildingManager().getBuildings().values()) {
         HashSet<BlockPos> positions = new HashSet<>(building.getContainers());
         positions.add(building.getID());

         for (BlockPos at : positions) {
            if (visited.add(at) && colony.getWorld().getBlockEntity(at) instanceof TileEntityRack rack) {
               HashMap<Item, Integer> stock = new HashMap<>();
               add(stock, rack.getInventory());
               result.put(at, stock);
            }
         }
      }

      return result;
   }

   private static void add(Map<Item, Integer> stock, IItemHandler inventory) {
      for (int slot = 0; slot < inventory.getSlots(); slot++) {
         ItemStack stack = inventory.getStackInSlot(slot);
         if (!stack.isEmpty()) {
            stock.merge(stack.getItem(), stack.getCount(), Integer::sum);
         }
      }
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

   private static Method method(String owner, String name, Class<?>... args) throws Exception {
      return method(Class.forName("com.backwards.colonyautopilot." + owner), name, args);
   }

   private static Method method(Class<?> owner, String name, Class<?>... args) throws Exception {
      Method method = owner.getDeclaredMethod(name, args);
      method.setAccessible(true);
      return method;
   }

   private static void setting(GameTestHelper test, IColony colony, String key, String value) {
      test.assertTrue(ColonySettings.set(colony, ColonySettings.key(key), value, "GameTest", false) == null, "Cannot set fixture option " + key);
   }

   private static RuntimeException failure(Throwable failure) {
      return failure instanceof RuntimeException runtime ? runtime : new IllegalStateException(failure);
   }

   private record Recipe(Map<Item, Integer> bill, ItemStack output, List<ItemStack> remainders) {
   }

   private static final class Scene {
      final GameTestHelper test;
      final ServerLevel level;
      final IColony colony;
      final FakePlayer owner;
      final IBuilding warehouse;
      final List<ICitizenData> builders;
      final List<ICitizenData> couriers;
      final List<ICitizenData> people;
      final Map<ICitizenData, IJob<?>> jobs;
      final Map<ICitizenData, IBuilding> workplaces;
      final PreparedProcurementGameTest.Recipe recipe;
      final ItemStack wanted;
      final boolean missingBooks;
      final Map<Item, Integer> initial;
      final Map<Item, Integer> craftBalance = new HashMap<>();
      final long began;
      final Set<IToken<?>> roots = new HashSet<>();
      boolean nativeRoute;
      boolean courierHeld;
      boolean arrived;
      String reason = "";

      Scene(
         GameTestHelper test,
         ServerLevel level,
         IColony colony,
         FakePlayer owner,
         IBuilding warehouse,
         List<ICitizenData> builders,
         List<ICitizenData> couriers,
         List<ICitizenData> people,
         Map<ICitizenData, IJob<?>> jobs,
         Map<ICitizenData, IBuilding> workplaces,
         PreparedProcurementGameTest.Recipe recipe,
         ItemStack wanted,
         boolean missingBooks,
         Map<Item, Integer> initial,
         long began
      ) {
         this.test = test;
         this.level = level;
         this.colony = colony;
         this.owner = owner;
         this.warehouse = warehouse;
         this.builders = builders;
         this.couriers = couriers;
         this.people = people;
         this.jobs = jobs;
         this.workplaces = workplaces;
         this.recipe = recipe;
         this.wanted = wanted.copy();
         this.missingBooks = missingBooks;
         this.initial = initial;
         this.began = began;
      }
   }
}
