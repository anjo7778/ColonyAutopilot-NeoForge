package fixture;

import com.backwards.colonyautopilot.ColonySettings;
import com.backwards.colonyautopilot.ProviderMilitary;
import com.backwards.colonyautopilot.api.AddonApi.Region;
import com.backwards.colonyautopilot.api.MilitaryApi.Availability;
import com.backwards.colonyautopilot.api.MilitaryApi.CitizenOperation;
import com.google.gson.Gson;
import com.ldtteam.structurize.storage.StructurePacks;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.buildings.HiringMode;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.requestsystem.request.IRequest;
import com.minecolonies.api.colony.requestsystem.requestable.StackList;
import com.minecolonies.api.colony.requestsystem.token.IToken;
import com.minecolonies.api.colony.workorders.WorkOrderType;
import com.minecolonies.api.entity.ai.JobStatus;
import com.minecolonies.api.entity.citizen.AbstractEntityCitizen;
import com.minecolonies.api.tileentities.AbstractTileEntityColonyBuilding;
import com.minecolonies.core.colony.Colony;
import com.minecolonies.core.colony.buildings.modules.LivingBuildingModule;
import com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule;
import com.minecolonies.core.colony.buildings.modules.settings.BoolSetting;
import com.minecolonies.core.colony.buildings.modules.settings.StringSetting;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingBuilder;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingTownHall;
import com.minecolonies.core.colony.workorders.WorkOrderBuilding;
import com.minecolonies.core.entity.citizen.EntityCitizen;
import com.minecolonies.core.entity.pathfinding.navigation.AbstractAdvancedPathNavigate;
import com.minecolonies.core.tileentities.TileEntityRack;
import com.mojang.authlib.GameProfile;
import com.mojang.logging.LogUtils;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.Map.Entry;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.IntStream;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestInfo;
import net.minecraft.gametest.framework.GameTestListener;
import net.minecraft.gametest.framework.GameTestRunner;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.ItemLike;
import net.minecraft.world.level.GameRules.BooleanValue;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.items.IItemHandlerModifiable;
import net.neoforged.neoforge.items.ItemHandlerHelper;

@GameTestHolder("colonyautopilot_university_approach")
@PrefixGameTestTemplate(false)
public final class PreparedUniversityApproachGameTest {
   private static final String BASE = "com.backwards.colonyautopilot.";
   private static PreparedUniversityApproachGameTest.Scene observed;

   @GameTest(template = "colony", batch = "university_active_builder_approach", timeoutTicks = 18000)
   public static void nativeIdleBuilderApproachesOwnedTableAndPaysUniversityKit(GameTestHelper test) {
      if (StructurePacks.getStructurePack("Caledonia") == null) {
         test.runAfterDelay(5L, () -> nativeIdleBuilderApproachesOwnedTableAndPaysUniversityKit(test));
      } else {
         BlockPos center = test.absolutePos(new BlockPos(650000, 80, 650000));
         NativeFixtureReady.run(test, center, () -> open(test, center));
      }
   }

   @GameTest(template = "colony", batch = "university_idle_builder_authority", timeoutTicks = 6000)
   public static void nativeIdleAdmissionRetainsManualProtectedProviderAndWorkOrderAuthority(GameTestHelper test) {
      if (StructurePacks.getStructurePack("Caledonia") == null) {
         test.runAfterDelay(5L, () -> nativeIdleAdmissionRetainsManualProtectedProviderAndWorkOrderAuthority(test));
      } else {
         BlockPos center = test.absolutePos(new BlockPos(650512, 80, 650000));
         NativeFixtureReady.run(test, center, () -> open(test, center, true));
      }
   }

   private static void open(GameTestHelper test, BlockPos center) {
      open(test, center, false);
   }

   private static void open(GameTestHelper test, BlockPos center, boolean guards) {
      ServerLevel level = test.getLevel();
      FakePlayer owner = FakePlayerFactory.get(level, new GameProfile(UUID.randomUUID(), "UniversityApproach"));
      owner.setPos(Vec3.atBottomCenterOf(center));
      owner.setInvulnerable(true);
      level.addNewPlayer(owner);
      Colony colony = (Colony)IColonyManager.getInstance().createColony(level, center, owner, "Active paid Builder table approach", "Caledonia");
      test.assertTrue(colony != null, "The active Builder colony must register");
      boolean daylight = level.getGameRules().getBoolean(GameRules.RULE_DAYLIGHT);
      AtomicBoolean closed = new AtomicBoolean();
      final Runnable cleanup = () -> {
         if (closed.compareAndSet(false, true)) {
            if (observed != null && observed.colony == colony) {
               observed.closed = true;
               observed = null;
            }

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

         for (BlockPos at : BlockPos.betweenClosed(center.offset(-30, 0, -30), center.offset(30, 5, 30))) {
            level.setBlock(at, Blocks.AIR.defaultBlockState(), 2);
         }

         ((BooleanValue)level.getGameRules().getRule(GameRules.RULE_DAYLIGHT)).set(true, level.getServer());
         level.setDayTime(2400L);

         for (String key : List.of(
            "growth.expansion",
            "autoupgrade.enabled",
            "providence.enabled",
            "research.autoResearch",
            "production.enabled",
            "workshops.warehouseStock",
            "workshops.teachRecipes",
            "cooperation.enabled",
            "workforce.enabled",
            "planning.earlyUniversity",
            "planning.emergencyManagement",
            "housing.enabled",
            "strategy.enabled"
         )) {
            setting(test, colony, key, "false");
         }

         for (String key : List.of("growth.enabled", "growth.needsDriven", "planning.realisticProgression", "planning.hutProcurement", "strategy.allowSpending")) {
            setting(test, colony, key, "true");
         }

         setting(test, colony, "strategy.mode", "auto");
         hut(test, colony, ModBlocks.blockHutTownHall, center.north(14), "fundamentals/townhall");
         BoolSetting moveIn = (BoolSetting)colony.getSettings().getSetting(BuildingTownHall.MOVE_IN);
         if (moveIn.getValue()) {
            moveIn.trigger();
         }

         hut(test, colony, ModBlocks.blockHutWareHouse, center.south(14), "craftsmanship/storage/warehouse");
         BuildingBuilder builder = (BuildingBuilder)hut(test, colony, ModBlocks.blockHutBuilder, center.east(12), "fundamentals/builder");
         BlockPos min = builder.getID().offset(-6, -1, -4);
         BlockPos max = builder.getID().offset(6, 3, 4);
         builder.setCorners(min, max);
         ((AbstractTileEntityColonyBuilding)level.getBlockEntity(builder.getID())).setSchematicCorners(min, max);
         BlockPos rackAt = builder.getID().west(5).south(3);
         BlockPos table = rackAt.east();
         level.setBlockAndUpdate(rackAt, ModBlocks.blockRack.defaultBlockState());
         builder.registerBlockPosition(level.getBlockState(rackAt), rackAt, level);
         level.setBlockAndUpdate(table, Blocks.CRAFTING_TABLE.defaultBlockState());
         TileEntityRack stock = (TileEntityRack)level.getBlockEntity(rackAt);
         IBuilding home = hut(test, colony, ModBlocks.blockHutHome, center.west(12).north(6), "fundamentals/residence");
         ((LivingBuildingModule)home.getModule(LivingBuildingModule.class)).setHiringMode(HiringMode.AUTO);
         WorkerBuildingModule work = (WorkerBuildingModule)builder.getModule(WorkerBuildingModule.class);
         work.setHiringMode(HiringMode.AUTO);
         NativeStrategicGovernorGameTests.staff(test, colony, builder, work, home.getID().south(2));
         ICitizenData person = work.getFirstCitizen();
         EntityCitizen actor = (EntityCitizen)person.getEntity().orElseThrow();
         test.assertTrue(
            ((LivingBuildingModule)home.getModule(LivingBuildingModule.class)).assignCitizen(person), "The original native Builder must have its own home"
         );
         actor.setNoAi(true);
         actor.setPersistenceRequired();
         actor.setPos(Vec3.atBottomCenterOf(home.getID().south(2)));
         actor.setOnGround(true);
         person.setSaturation(20.0);
         person.setPaused(false);

         for (int i = 0; i < person.getInventory().getSlots(); i++) {
            person.getInventory().setStackInSlot(i, ItemStack.EMPTY);
         }

         person.getInventory().setStackInSlot(0, new ItemStack(Items.BREAD, 4));
         person.getJob().createAI();
         test.assertTrue(
            person.getJobStatus() == JobStatus.IDLE && !person.isIdleAtJob(),
            "This live idle Builder starts in native IDLE; the fixture must not manufacture the separate STUCK job status"
         );
         ItemStack wanted = new ItemStack(ModBlocks.blockHutUniversity);
         Object recipe = method(PreparedProcurementGameTest.class, "recipe", GameTestHelper.class, ServerLevel.class, ItemStack.class)
            .invoke(null, test, level, wanted);
         Map<Item, Integer> bill = (Map<Item, Integer>)component(recipe, "bill");

         for (Entry<Item, Integer> entry : bill.entrySet()) {
            test.assertTrue(
               ItemHandlerHelper.insertItemStacked(stock.getInventory(), new ItemStack((ItemLike)entry.getKey(), entry.getValue()), false).isEmpty(),
               "The single declared native recipe bill must fit its owned rack"
            );
         }

         test.assertTrue(
            bill.getOrDefault(Items.OAK_PLANKS, 0) == 6
               && bill.getOrDefault(Items.BOOK, 0) == 2
               && actor.position().distanceToSqr(Vec3.atCenterOf(table)) > 100.0
               && !builder.hasWorkOrder(),
            "The active approach starts away from a funded native University recipe, without a construction order"
         );
         PreparedUniversityApproachGameTest.Scene s = new PreparedUniversityApproachGameTest.Scene();
         s.test = test;
         s.level = level;
         s.colony = colony;
         s.owner = owner;
         s.builder = builder;
         s.stock = stock;
         s.person = person;
         s.actor = actor;
         s.home = home;
         s.table = table;
         s.job = person.getJob();
         s.bill = bill;
         s.output = (ItemStack)component(recipe, "output");
         s.remainders = (List<ItemStack>)component(recipe, "remainders");
         s.began = level.getGameTime();
         s.previous = actor.position();
         if (guards) {
            authority(s);
            test.succeed();
         } else {
            observed = s;
            write(s, "declared-input", Map.of("recipe", bill.toString(), "table", table.toShortString(), "rack", rackAt.toShortString(), "reviewCadence", 120));
            actor.setNoAi(false);
            test.runAfterDelay(1L, () -> watch(s));
         }
      } catch (Throwable failure) {
         cleanup.run();
         throw failed(failure);
      }
   }

   private static void watch(PreparedUniversityApproachGameTest.Scene s) {
      try {
         s.colony.getPackageManager().getCloseSubscribers().add(s.owner);
         Vec3 delta = s.actor.position().subtract(s.previous);
         s.walked = s.walked + delta.length();
         s.maxStep = Math.max(s.maxStep, delta.length());
         s.previous = s.actor.position();
         s.test
            .assertTrue(
               delta.length() < 2.5
                  && s.actor.isAlive()
                  && !s.actor.isNoAi()
                  && s.person.getJob() == s.job
                  && s.person.getWorkBuilding() == s.builder
                  && s.person.getHomeBuilding() == s.home
                  && !s.builder.hasWorkOrder(),
               "Only the original live automatic Builder's ordinary movement may complete the funded-table approach"
            );
         long elapsed = s.level.getGameTime() - s.began;
         BlockPos target = nativeTarget(s.actor);
         String control = target + "|" + pathEnd(s.actor) + "|" + s.actor.getNavigation().isDone() + "|" + s.actor.getCitizenAI().getState();
         if (!control.equals(s.lastControl)) {
            if (s.lastApproach != null
               && s.lastApproach.equals(s.previousTarget)
               && !s.lastApproach.equals(target)
               && s.actor.position().distanceToSqr(Vec3.atBottomCenterOf(s.lastApproach)) > 4.0) {
               s.replaced++;
            }

            write(s, "native-controller-change", control);
            s.lastControl = control;
         }

         s.previousTarget = target;
         if (elapsed >= 200L && (elapsed - 200L) % 120L == 0L) {
            s.reviews++;
            write(s, "before-review", null);
            s.inReview = true;

            try {
               s.reason = (String)method("HutRecipeProcurement", "review", IColony.class, ServerLevel.class, Block.class)
                  .invoke(null, s.colony, s.level, ModBlocks.blockHutUniversity);
            } finally {
               s.inReview = false;
            }

            write(s, "after-review", s.reason);
         }

         Map<Item, Integer> actual = ingredients(s);
         if (actual.getOrDefault(s.output.getItem(), 0) <= 0) {
            s.test.assertTrue(actual.equals(s.bill), "Before actual table arrival all declared recipe inputs must remain conserved: " + actual);
            s.test
               .assertTrue(
                  elapsed < 12000L,
                  "LIVE_BUILDER_TABLE_APPROACH: paid University kit still uncrafted with native AI active; reviews="
                     + s.reviews
                     + " moves="
                     + s.moves
                     + " accepted="
                     + s.accepted
                     + " replaced="
                     + s.replaced
                     + " last="
                     + s.reason
               );
            s.test.runAfterDelay(1L, () -> watch(s));
         } else {
            HashMap<Item, Integer> expected = new HashMap<>();

            for (ItemStack item : s.remainders) {
               if (!item.isEmpty()) {
                  expected.merge(item.getItem(), item.getCount(), Integer::sum);
               }
            }

            expected.merge(s.output.getItem(), s.output.getCount(), Integer::sum);
            s.test
               .assertTrue(
                  actual.equals(expected) && s.walked > 10.0 && inReach(s, s.table) && inReach(s, s.stock.getBlockPos()),
                  "Physical arrival must debit the exact finite registered inputs once and retain every native remainder: " + actual
               );
            write(
               s,
               "PASS",
               Map.of("reviews", s.reviews, "moves", s.moves, "accepted", s.accepted, "replaced", s.replaced, "walked", s.walked, "maxStep", s.maxStep)
            );
            s.test.succeed();
         }
      } catch (Throwable failure) {
         throw failed(failure);
      }
   }

   public static void movementCall(AbstractAdvancedPathNavigate navigation, double x, double y, double z, Boolean result) {
      PreparedUniversityApproachGameTest.Scene s = observed;
      if (s != null && !s.closed && s.inReview && s.actor.getNavigation() == navigation) {
         if (result == null) {
            write(s, "moveTo-enter", List.of(x, y, z));
         } else {
            s.moves++;
            if (result) {
               s.accepted++;
            }

            s.lastApproach = BlockPos.containing(x, y, z);
            s.previousTarget = nativeTarget(s.actor);
            write(s, "moveTo-return", Map.of("selectedStand", s.lastApproach.toShortString(), "result", result));
         }
      }
   }

   private static void authority(PreparedUniversityApproachGameTest.Scene s) throws Exception {
      IToken<?> token = s.builder.createRequest(new StackList(List.of(new ItemStack(Items.DIAMOND)), "Existing native request custody", 1), false);
      IRequest<?> request = s.colony.getRequestManager().getRequestForToken(token);
      s.test.assertTrue(request != null, "The custody control must retain an actual registered native request");
      admitted(s, true, "Native IDLE is available without manufacturing the distinct STUCK status");
      WorkerBuildingModule workers = (WorkerBuildingModule)s.builder.getModule(WorkerBuildingModule.class);

      for (HiringMode mode : List.of(HiringMode.MANUAL, HiringMode.LOCKED)) {
         workers.setHiringMode(mode);
         admitted(s, false, "Native employment " + mode);
         held(s, "Native employment " + mode);
      }

      workers.setHiringMode(HiringMode.AUTO);
      ((StringSetting)s.builder.getSetting(BuildingBuilder.MODE)).set("com.minecolonies.core.builder.setting.manual");
      s.test.assertTrue(s.builder.getManualMode(), "The control must select the actual native manual order mode");
      admitted(s, false, "Native Builder manual order mode");
      held(s, "Native Builder manual order mode");
      ((StringSetting)s.builder.getSetting(BuildingBuilder.MODE)).set("com.minecolonies.core.builder.setting.automatic");
      s.person.getInventory().setStackInSlot(1, new ItemStack(Items.DIRT));
      CompoundTag parcel = new CompoundTag();
      parcel.putLong("destination", s.builder.getID().asLong());
      parcel.put("stack", new ItemStack(Items.DIRT).save(s.level.registryAccess()));
      s.actor.getPersistentData().put("colonyautopilot:first_builder_parcel", parcel);
      admitted(s, false, "Existing paid helper parcel");
      held(s, "Existing paid helper parcel");
      s.test
         .assertTrue(
            s.actor.getPersistentData().getCompound("colonyautopilot:first_builder_parcel").equals(parcel)
               && s.person.getInventory().getStackInSlot(1).is(Items.DIRT)
               && s.person.getInventory().getStackInSlot(1).getCount() == 1,
            "Refusing a new kit task must retain the exact original parcel and its physical item"
         );
      s.actor.getPersistentData().remove("colonyautopilot:first_builder_parcel");
      s.person.setPaused(true);
      held(s, "Paused original Builder");
      s.person.setPaused(false);
      Method shield = method("DashboardSiteSettings", "setBuilding", IColony.class, BlockPos.class, ResourceLocation.class, boolean.class);
      ResourceLocation kind = BuiltInRegistries.BLOCK.getKey(ModBlocks.blockHutBuilder);
      shield.invoke(null, s.colony, s.builder.getID(), kind, true);
      admitted(s, false, "Protected owned Builder site");
      held(s, "Protected owned Builder site");
      shield.invoke(null, s.colony, s.builder.getID(), kind, false);
      Object assignments = method("WorkforceAssignments", "get", ServerLevel.class).invoke(null, s.level);
      Method protect = method(assignments.getClass(), "protect", int.class, UUID.class, boolean.class);
      setting(s.test, s.colony, "workforce.enabled", "true");
      protect.invoke(assignments, s.colony.getID(), s.person.getUUID(), true);
      held(s, "Protected native employment");
      protect.invoke(assignments, s.colony.getID(), s.person.getUUID(), false);
      setting(s.test, s.colony, "workforce.enabled", "false");
      Object policy = method(MilitaryConsumerGameTest.class, "select", GameTestHelper.class, IColony.class, ServerPlayer.class)
         .invoke(null, s.test, s.colony, s.owner);
      Method providerPerson = method(policy.getClass(), "person", ICitizenData.class, Availability.class, boolean.class);
      providerPerson.invoke(policy, s.person, Availability.EXPEDITION_RESERVED, false);
      method(policy.getClass(), "changed").invoke(policy);
      s.test
         .assertTrue(
            ProviderMilitary.changeHold(s.person, CitizenOperation.ECONOMIC_WORK, s.person.getJob().getJobRegistryEntry().getKey(), s.builder.getID()) != null,
            "The selected actual provider must hold this original Builder"
         );
      held(s, "Actual selected military provider reservation");
      providerPerson.invoke(policy, s.person, Availability.LOCAL_DEFENDER, true);
      method(policy.getClass(), "changed").invoke(policy);
      admitted(s, true, "Restoring original authority restores both native idle admission paths");
      WorkOrderBuilding order = WorkOrderBuilding.create(WorkOrderType.REPAIR, s.home);
      s.colony.getWorkManager().addWorkOrder(order, true);
      order.setClaimedBy(s.builder.getID());
      s.builder.setWorkOrder(order);
      admitted(s, false, "Actual claimed native construction order");
      held(s, "Actual claimed native construction order");
      s.test
         .assertTrue(
            s.builder.getWorkOrder() == order
               && s.colony.getWorkManager().getWorkOrders().get(order.getID()) == order
               && order.getClaimedBy().equals(s.builder.getID())
               && s.colony.getRequestManager().getRequestForToken(token) == request,
            "A refusal must preserve the exact native work order, Builder claim and original native request"
         );
      s.colony.getWorkManager().removeWorkOrder(order);
      s.builder.setWorkOrder(null);
      admitted(s, true, "The same native IDLE worker is available after the fixture removes its own control order");
      IToken<?> paidToken = s.builder.createRequest(new StackList(List.of(new ItemStack(Items.EMERALD)), "Paid-return native request custody", 1), false);
      IRequest<?> paidRequest = s.colony.getRequestManager().getRequestForToken(paidToken);
      s.test.assertTrue(paidRequest != null, "The independent paid-return control must own a current registered native request");
      CompoundTag receipt = new CompoundTag();
      receipt.putBoolean("paid", true);
      receipt.putLong("workplace", s.builder.getID().asLong());
      receipt.putLong("destination", s.builder.getID().asLong());
      receipt.putLong("rack", s.stock.getBlockPos().asLong());
      receipt.putString("receiverType", kind.toString());
      receipt.putString("hut", BuiltInRegistries.BLOCK.getKey(ModBlocks.blockHutUniversity).toString());
      receipt.putLong("project", s.builder.getID().south(12).asLong());
      receipt.putInt("level", 1);
      receipt.putString("design", "declared paid return control");
      s.actor.getPersistentData().put("colonyautopilot:pre_order_raw", receipt);
      method("FoundingTimber", "markCollectedSupply", AbstractEntityCitizen.class, ItemStack.class).invoke(null, s.actor, new ItemStack(Items.DIRT));
      s.test
         .assertTrue(
            (Boolean)method("HutRecipeProcurement", "preOrderPaidReturn", AbstractEntityCitizen.class, BlockPos.class)
               .invoke(null, s.actor, s.stock.getBlockPos()),
            "The declared real Dirt and exact owned receiving rack must form a valid paid return"
         );
      workers.setHiringMode(HiringMode.LOCKED);
      admitted(s, false, "Withdrawn automatic employment with prior paid cargo");
      shield.invoke(null, s.colony, s.builder.getID(), kind, true);
      CompoundTag cargo = s.actor.getPersistentData().copy();
      ItemStack physical = s.person.getInventory().getStackInSlot(1).copy();
      CompoundTag nativeRequests = ((CompoundTag)s.colony.getRequestManager().serializeNBT(s.level.registryAccess())).copy();
      method("HutRecipeProcurement", "resumePreOrderRaw", IColony.class, ServerLevel.class).invoke(null, s.colony, s.level);
      s.test
         .assertTrue(
            cargo.equals(s.actor.getPersistentData())
               && ItemStack.matches(physical, s.person.getInventory().getStackInSlot(1))
               && nativeRequests.equals(s.colony.getRequestManager().serializeNBT(s.level.registryAccess()))
               && s.person.getJob() == s.job
               && s.colony.getRequestManager().getRequestForToken(paidToken) == paidRequest,
            "Withheld paid return must retain the original plain Dirt, complete receipt, native requests and job without any new work"
         );
      LogUtils.getLogger()
         .info(
            "[UNIVERSITY ACTIVE APPROACH] PASS native IDLE predicates, manual/locked/pause/site/employment/provider/order guards and retained paid return snapshot"
         );
   }

   private static void admitted(PreparedUniversityApproachGameTest.Scene s, boolean expected, String label) throws Exception {
      Map<Item, Integer> before = ingredients(s);
      CompoundTag requests = ((CompoundTag)s.colony.getRequestManager().serializeNBT(s.level.registryAccess())).copy();
      boolean kit = (Boolean)method("HutRecipeProcurement", "serves", AbstractEntityCitizen.class, IBuilding.class).invoke(null, s.actor, s.builder);
      boolean raw = (Boolean)method("HutRecipeProcurement", "preOrderWorkerAvailable", AbstractEntityCitizen.class).invoke(null, s.actor);
      s.test
         .assertTrue(
            kit == expected
               && raw == expected
               && before.equals(ingredients(s))
               && requests.equals(s.colony.getRequestManager().serializeNBT(s.level.registryAccess()))
               && s.person.getJob() == s.job,
            label + ": kit=" + kit + ", preOrder=" + raw + ", nativeStatus=" + s.person.getJobStatus()
         );
   }

   private static void held(PreparedUniversityApproachGameTest.Scene s, String label) throws Exception {
      Map<Item, Integer> before = ingredients(s);
      CompoundTag requests = ((CompoundTag)s.colony.getRequestManager().serializeNBT(s.level.registryAccess())).copy();
      CompoundTag receipt = s.actor.getPersistentData().copy();
      List<ItemStack> cargo = IntStream.range(0, s.person.getInventory().getSlots()).mapToObj(i -> s.person.getInventory().getStackInSlot(i).copy()).toList();
      Class<?> budget = Class.forName("com.backwards.colonyautopilot.TickBudget");
      Field left = budget.getDeclaredField("left");
      Field total = budget.getDeclaredField("total");
      left.setAccessible(true);
      total.setAccessible(true);
      left.setInt(null, total.getInt(null));
      String reason = (String)method("HutRecipeProcurement", "procure", IColony.class, ServerLevel.class, ItemStack.class, Region.class)
         .invoke(null, s.colony, s.level, s.output.copy(), null);
      s.test
         .assertTrue(
            (reason.contains("available adult or idle Builder") || reason.contains("loaded crafting table"))
               && before.equals(ingredients(s))
               && requests.equals(s.colony.getRequestManager().serializeNBT(s.level.registryAccess()))
               && receipt.equals(s.actor.getPersistentData())
               && IntStream.range(0, cargo.size()).allMatch(i -> ItemStack.matches(cargo.get(i), s.person.getInventory().getStackInSlot(i)))
               && s.person.getJob() == s.job
               && s.person.getWorkBuilding() == s.builder
               && s.person.getHomeBuilding() == s.home,
            label + " must hold without altering paid stock, native requests or employment: " + reason
         );
   }

   private static Map<Item, Integer> ingredients(PreparedUniversityApproachGameTest.Scene s) {
      HashMap<Item, Integer> result = new HashMap<>();

      for (IItemHandlerModifiable bag : List.of(s.stock.getInventory(), s.person.getInventory())) {
         for (int i = 0; i < bag.getSlots(); i++) {
            ItemStack item = bag.getStackInSlot(i);
            if (!item.isEmpty() && (s.bill.containsKey(item.getItem()) || item.is(s.output.getItem()))) {
               result.merge(item.getItem(), item.getCount(), Integer::sum);
            }
         }
      }

      return result;
   }

   private static void write(PreparedUniversityApproachGameTest.Scene s, String event, Object detail) {
      LinkedHashMap<String, Object> row = new LinkedHashMap<>();
      row.put("tick", s.level.getGameTime());
      row.put("elapsed", s.level.getGameTime() - s.began);
      row.put("event", event);
      row.put("worker", s.person.getId());
      row.put("position", s.actor.position().toString());
      row.put("saturation", s.person.getSaturation());
      row.put("jobStatus", s.person.getJobStatus().toString());
      row.put("idleAtJob", s.person.isIdleAtJob());
      row.put("nativeAi", String.valueOf(s.actor.getCitizenAI().getState()));
      row.put("navTarget", String.valueOf(s.actor.getNavigation().getTargetPos()));
      row.put("nativeDestination", String.valueOf(nativeTarget(s.actor)));
      row.put("pathEnd", pathEnd(s.actor));
      row.put("navDone", s.actor.getNavigation().isDone());
      row.put("tableReach", inReach(s, s.table));
      row.put("rackReach", inReach(s, s.stock.getBlockPos()));
      row.put("detail", detail);
      LogUtils.getLogger().info("[UNIVERSITY ACTIVE APPROACH] {}", new Gson().toJson(row));
   }

   private static boolean inReach(PreparedUniversityApproachGameTest.Scene s, BlockPos at) {
      try {
         return (Boolean)method("HutRecipeProcurement", "inReach", ServerLevel.class, AbstractEntityCitizen.class, BlockPos.class)
            .invoke(null, s.level, s.actor, at);
      } catch (Exception failure) {
         throw failed(failure);
      }
   }

   private static BlockPos nativeTarget(EntityCitizen actor) {
      try {
         Field field = AbstractAdvancedPathNavigate.class.getDeclaredField("originalDestination");
         field.setAccessible(true);
         return (BlockPos)field.get(actor.getNavigation());
      } catch (Exception failure) {
         throw failed(failure);
      }
   }

   private static String pathEnd(EntityCitizen actor) {
      Path path = actor.getNavigation().getPath();
      return path == null ? "null" : path.getTarget().toShortString();
   }

   private static IBuilding hut(GameTestHelper test, IColony colony, Block block, BlockPos at, String path) {
      return NativeStrategicGovernorGameTests.hut(test, colony, block, at, path, 1);
   }

   private static Object component(Object value, String name) throws Exception {
      return method(value.getClass(), name).invoke(value);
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
      test.assertTrue(ColonySettings.set(colony, ColonySettings.key(key), value, "GameTest", false) == null, "Invalid setting " + key);
   }

   private static RuntimeException failed(Throwable failure) {
      while (failure instanceof InvocationTargetException && failure.getCause() != null) {
         failure = failure.getCause();
      }

      return failure instanceof RuntimeException r ? r : new IllegalStateException(failure);
   }

   private static final class Scene {
      GameTestHelper test;
      ServerLevel level;
      IColony colony;
      FakePlayer owner;
      BuildingBuilder builder;
      TileEntityRack stock;
      ICitizenData person;
      EntityCitizen actor;
      IBuilding home;
      BlockPos table;
      Object job;
      Map<Item, Integer> bill;
      List<ItemStack> remainders;
      ItemStack output;
      long began;
      int reviews;
      int moves;
      int accepted;
      int replaced;
      double walked;
      double maxStep;
      Vec3 previous;
      String lastControl = "";
      String reason = "not reviewed";
      boolean inReview;
      boolean closed;
      BlockPos lastApproach;
      BlockPos previousTarget;
   }
}
