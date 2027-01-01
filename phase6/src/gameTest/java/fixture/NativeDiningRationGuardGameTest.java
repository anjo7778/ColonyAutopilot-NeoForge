package fixture;

import com.backwards.colonyautopilot.AutopilotConfig;
import com.backwards.colonyautopilot.ColonySettings;
import com.backwards.colonyautopilot.NativeDiningRations;
import com.backwards.colonyautopilot.ProviderMilitary;
import com.backwards.colonyautopilot.ColonySettings.Key;
import com.backwards.colonyautopilot.api.MilitaryApi.Availability;
import com.backwards.colonyautopilot.api.MilitaryApi.CitizenOperation;
import com.ldtteam.structurize.storage.StructurePacks;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.ICitizen;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.buildings.HiringMode;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.permissions.Action;
import com.minecolonies.api.colony.permissions.Rank;
import com.minecolonies.api.colony.requestsystem.request.IRequest;
import com.minecolonies.api.colony.requestsystem.requestable.StackList;
import com.minecolonies.api.colony.requestsystem.token.IToken;
import com.minecolonies.api.crafting.ItemStorage;
import com.minecolonies.api.entity.citizen.AbstractEntityCitizen;
import com.minecolonies.api.tileentities.AbstractTileEntityColonyBuilding;
import com.minecolonies.api.util.FoodUtils;
import com.minecolonies.core.colony.Colony;
import com.minecolonies.core.colony.buildings.modules.BuildingModules;
import com.minecolonies.core.colony.buildings.modules.LivingBuildingModule;
import com.minecolonies.core.colony.buildings.modules.NoPrivateCrafterWorkerModule;
import com.minecolonies.core.colony.buildings.modules.RestaurantMenuModule;
import com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule;
import com.minecolonies.core.colony.buildings.modules.settings.BoolSetting;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingCook;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingTownHall;
import com.minecolonies.core.colony.jobs.JobCook;
import com.minecolonies.core.entity.ai.workers.service.EntityAIWorkCook;
import com.minecolonies.core.entity.citizen.EntityCitizen;
import com.minecolonies.core.tileentities.TileEntityRack;
import com.mojang.authlib.GameProfile;
import com.mojang.logging.LogUtils;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Queue;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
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

@GameTestHolder("colonyautopilot_dining_ration_guards")
@PrefixGameTestTemplate(false)
public final class NativeDiningRationGuardGameTest {
   private static final String BASE = "com.backwards.colonyautopilot.";

   @GameTest(template = "colony", batch = "ration_guard_scarcity", timeoutTicks = 6000)
   public static void scarceNativePortionsStayBoundedAndOrdinaryQuantitiesReturnWhenFoodIsAdequate(GameTestHelper test) {
      open(test, 0);
   }

   @GameTest(template = "colony", batch = "ration_guard_authority", timeoutTicks = 6000)
   public static void nativeRationObservationRespectsPauseManualPlayerAndProviderAuthority(GameTestHelper test) {
      open(test, 1);
   }

   @GameTest(template = "colony", batch = "ration_guard_custody", timeoutTicks = 6000)
   public static void onlyOwnedReadyMenuFoodCountsAndNativeRequestsQueuesAndPersonalMealsRemainUnchanged(GameTestHelper test) {
      open(test, 2);
   }

   @GameTest(template = "colony", batch = "ration_guard_remote_peers", timeoutTicks = 6000)
   public static void onlyLoadedAutomaticHungryPeersOutsideTheRestaurantMayShareItsActualShortage(GameTestHelper test) {
      open(test, 3);
   }

   private static void open(GameTestHelper test, int mode) {
      if (StructurePacks.getStructurePack("Caledonia") == null) {
         test.runAfterDelay(5L, () -> open(test, mode));
      } else {
         BlockPos center = test.absolutePos(new BlockPos(500000 + mode * 512, 80, 500000));
         NativeFixtureReady.run(test, center, () -> scene(test, center, mode));
      }
   }

   private static void scene(GameTestHelper test, BlockPos center, int mode) {
      ServerLevel level = test.getLevel();
      FakePlayer owner = FakePlayerFactory.get(level, new GameProfile(UUID.randomUUID(), "RationGuard" + mode));
      owner.setPos(Vec3.atBottomCenterOf(center));
      owner.setInvulnerable(true);
      level.addNewPlayer(owner);
      Colony colony = (Colony)IColonyManager.getInstance().createColony(level, center, owner, "Native dining ration controls", "Caledonia");
      test.assertTrue(colony != null, "The independent native ration guard colony must register");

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
         NoPrivateCrafterWorkerModule workers = (NoPrivateCrafterWorkerModule)restaurant.getModule(BuildingModules.COOK_WORK);
         workers.setHiringMode(HiringMode.AUTO);
         NativeStrategicGovernorGameTests.staff(test, colony, restaurant, workers, center.south());
         ICitizenData cook = workers.getFirstCitizen();
         cook.setSaturation(35.0);
         cook.setPaused(false);
         ((AbstractEntityCitizen)cook.getEntity().orElseThrow()).setNoAi(true);
         clear(cook.getInventory());
         cook.getJob().createAI();
         EntityAIWorkCook ai = (EntityAIWorkCook)((JobCook)cook.getJob()).getWorkerAI();
         RestaurantMenuModule menu = (RestaurantMenuModule)restaurant.getModule(BuildingModules.RESTAURANT_MENU);

         for (ItemStorage item : List.copyOf(menu.getMenu())) {
            menu.removeMenuItem(item.getItemStack());
         }

         menu.addMenuItem(new ItemStack(Items.BAKED_POTATO));
         TileEntityRack rack = (TileEntityRack)level.getBlockEntity(center);
         clear(rack.getInventory());
         IBuilding warehouse = NativeStrategicGovernorGameTests.hut(
            test, colony, ModBlocks.blockHutWareHouse, center.west(12), "craftsmanship/storage/warehouse", 1
         );
         clear(((TileEntityRack)level.getBlockEntity(warehouse.getID())).getInventory());
         ArrayList<ICitizenData> diners = new ArrayList<>();
         ArrayList<IBuilding> homes = new ArrayList<>();

         for (int i = 0; i < 3; i++) {
            IBuilding home = NativeStrategicGovernorGameTests.hut(
               test, colony, ModBlocks.blockHutHome, center.east(12).offset(0, 0, (i - 1) * 6), "fundamentals/residence", 1
            );
            LivingBuildingModule living = (LivingBuildingModule)home.getModule(LivingBuildingModule.class);
            living.setHiringMode(HiringMode.AUTO);
            ICitizenData person = colony.getCitizenManager().createAndRegisterCivilianData();
            person.setIsChild(false);
            BlockPos at = center.south(2).offset(i - 1, 0, 0);
            colony.getCitizenManager().spawnOrCreateCivilian(person, level, List.of(at), true);
            test.assertTrue(person.getEntity().isPresent() && living.assignCitizen(person), "Each real native diner must retain an owned Residence assignment");
            ((AbstractEntityCitizen)person.getEntity().orElseThrow()).setNoAi(true);
            ((AbstractEntityCitizen)person.getEntity().orElseThrow()).setPos(Vec3.atBottomCenterOf(at));
            person.setSaturation(0.0);
            person.setWorking(false);
            person.setJustAte(false);
            person.setPaused(false);
            clear(person.getInventory());
            diners.add(person);
            homes.add(home);
         }

         colony.getPackageManager().getCloseSubscribers().add(owner);
         NativeDiningRationGuardGameTest.Scene s = new NativeDiningRationGuardGameTest.Scene(
            test, level, colony, owner, restaurant, rack, warehouse, cook, ai, List.copyOf(diners), List.copyOf(homes)
         );
         readyFood(s, 3);
         test.assertTrue(
            FoodUtils.getFoodValue(new ItemStack(Items.BAKED_POTATO), (AbstractEntityCitizen)diners.getFirst().getEntity().orElseThrow()) == 5.0,
            "The pinned vanilla meal must provide its native five saturation before any policy assertion"
         );
         query(s, 0, 18, 1, 1, "Three finite ready meals and three actual critical diners establish the positive control");
         if (mode == 0) {
            scarcity(s);
         } else if (mode == 1) {
            authority(s);
         } else if (mode == 2) {
            custody(s);
         } else {
            remotePeers(s);
         }

         test.succeed();
      } catch (Throwable error) {
         Throwable cause = error instanceof InvocationTargetException wrapped && wrapped.getCause() != null ? wrapped.getCause() : error;
         LogUtils.getLogger().error("Native dining ration guard failed", cause);
         if (cause instanceof RuntimeException runtime) {
            throw runtime;
         }

         throw new IllegalStateException("Native dining ration guard failed: " + cause, cause);
      } finally {
         try {
            IColonyManager.getInstance().deleteColonyByWorld(colony.getID(), false, level);
         } finally {
            owner.discard();
         }
      }
   }

   private static void scarcity(NativeDiningRationGuardGameTest.Scene s) throws Exception {
      query(s, 0, 1, 1, 1, "An already smaller native request must never increase");
      NativeDiningRationGuardGameTest.Custody emptyBefore = snapshot(s);
      s.test()
         .assertTrue(
            NativeDiningRations.portion(s.restaurant(), actor(s.cook()), s.diners().getFirst(), meal(), 0) == 0
               && NativeDiningRations.directBudget(s.restaurant(), actor(s.cook()), s.diners().getFirst(), meal(), 0) == 0,
            "Zero native quantities remain zero"
         );
      s.test().assertTrue(emptyBefore.equals(snapshot(s)), "Zero-quantity observation must not touch native custody");
      readyFood(s, 6);
      query(s, 0, 18, 2, 2, "Six real meals permit two-item recovery portions for three zero-saturation diners");
      readyFood(s, 2);
      saturation(s, 5.0, 0.0, 0.0);
      query(s, 0, 17, 1, 0, "A prior direct recipient cannot repeat while two lower-saturation peers wait");
      readyFood(s, 1);
      saturation(s, 5.0, 5.0, 0.0);
      var original = s.diners().stream().map(NativeDiningRationGuardGameTest::actor).toList();
      var beforeOrder = snapshot(s);
      var prioritized = NativeDiningRations.prioritizeHungry(s.restaurant(), actor(s.cook()), original);
      s.test().assertTrue(prioritized.equals(List.of(original.get(2), original.get(0), original.get(1)))
            && beforeOrder.equals(snapshot(s)), "A critical diner gets first consideration without changing the live queue, stock or equal peers");
      readyFood(s, 54);
      s.test().assertTrue(NativeDiningRations.prioritizeHungry(s.restaurant(), actor(s.cook()), original) == original,
            "Adequate stock preserves the native list");
      readyFood(s, 1);
      query(s, 0, 17, 1, 0, "The final critical peer retains the last real meal after two prior one-item rations");
      readyFood(s, 2);
      saturation(s, 10.0, 10.0, 0.0);
      query(s, 0, 15, 15, 0, "A stale direct recipient at native average cannot take the final peer's two meals");
      readyFood(s, 33);
      query(s, 0, 15, 15, -1, "Enough stock for the actual average target plus critical peer restores the native direct loop");
      readyFood(s, 2);
      saturation(s, 15.0, 10.0, 0.0);
      query(s, 0, 14, 14, 0, "A stale actual native recipient above average also cannot consume a critical peer's scarce food");
      readyFood(s, 54);
      saturation(s, 0.0, 0.0, 0.0);
      query(s, 0, 18, 18, -1, "Three ordinary native eighteen-item portions restore all original quantities");
      readyFood(s, 3);
      saturation(s, 5.0, 5.0, 5.0);
      query(s, 0, 17, 17, -1, "No critical diner means no scarcity intervention");
      saturation(s, 0.0, 0.0, 0.0);
      s.diners().get(1).setPaused(true);
      s.diners().get(2).setPaused(true);
      query(s, 0, 18, 18, -1, "A sole eligible hungry diner retains native service");
      s.diners().get(1).setPaused(false);
      s.diners().get(2).setPaused(false);
      saturation(s, 2.5, 5.0, 5.0);
      query(s, 0, 17, 1, 1, "Native critical saturation is inclusive");
      saturation(s, 2.5001, 5.0, 5.0);
      query(s, 0, 17, 17, -1, "A population wholly above the native critical threshold restores ordinary service");
      LogUtils.getLogger()
         .info(
            "[NATIVE RATION GUARDS] PASS finite3/3 and6/3 limits, stale direct recipients, exact native critical/average bounds and adequate-stock restoration"
         );
   }

   private static void authority(NativeDiningRationGuardGameTest.Scene s) throws Exception {
      s.cook().setPaused(true);
      held(s, "Paused native Cook");
      s.cook().setPaused(false);
      s.diners().getFirst().setPaused(true);
      held(s, "Paused actual recipient");
      s.diners().getFirst().setPaused(false);
      NoPrivateCrafterWorkerModule workers = (NoPrivateCrafterWorkerModule)s.restaurant().getModule(BuildingModules.COOK_WORK);

      for (HiringMode mode : List.of(HiringMode.MANUAL, HiringMode.LOCKED)) {
         workers.setHiringMode(mode);
         held(s, "Explicit native Cook employment " + mode);
      }

      workers.setHiringMode(HiringMode.AUTO);
      LivingBuildingModule living = (LivingBuildingModule)s.homes().getFirst().getModule(LivingBuildingModule.class);
      living.setHiringMode(HiringMode.MANUAL);
      held(s, "Explicit manual Residence assignment");
      living.setHiringMode(HiringMode.AUTO);

      for (String key : List.of("strategy.allowSpending", "growth.enabled", "growth.needsDriven", "production.enabled")) {
         setting(s.test(), s.colony(), key, "false");
         held(s, "Withdrawn authority " + key);
         setting(s.test(), s.colony(), key, "true");
      }

      Key production = ColonySettings.key("production.enabled");
      ColonySettings.reset(s.colony(), production, "Native ration guard override restoration");
      s.test()
         .assertTrue(
            !ColonySettings.isOverridden(s.colony(), production) && AutopilotConfig.productionPlanning(s.colony()),
            "Clearing the saved opt-out must restore the documented Survival planner without requiring its default-false legacy switch"
         );
      query(s, 0, 18, 1, 1, "Unset Survival production defaults restore the same native scarcity policy");
      setting(s.test(), s.colony(), "production.enabled", "true");
      setting(s.test(), s.colony(), "planning.realisticProgression", "false");
      s.test()
         .assertTrue(
            AutopilotConfig.survivalMode() && AutopilotConfig.realisticProgression(s.colony()),
            "Survival's effective realistic-progression invariant cannot be disabled by a legacy local setting"
         );
      query(s, 0, 18, 1, 1, "The documented Survival realism invariant retains paid native scarcity handling");
      setting(s.test(), s.colony(), "planning.realisticProgression", "true");
      setting(s.test(), s.colony(), "strategy.mode", "paused");
      held(s, "Paused governor");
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
      held(s, "Protected native Restaurant");
      protectSite.invoke(null, s.colony(), s.restaurant().getID(), type, false);
      Object assignments = method(Class.forName("com.backwards.colonyautopilot.WorkforceAssignments"), "get", ServerLevel.class).invoke(null, s.level());
      Method protect = method(assignments.getClass(), "protect", int.class, UUID.class, boolean.class);
      setting(s.test(), s.colony(), "workforce.enabled", "true");
      protect.invoke(assignments, s.colony().getID(), s.cook().getUUID(), true);
      held(s, "Protected Cook employment");
      protect.invoke(assignments, s.colony().getID(), s.cook().getUUID(), false);
      setting(s.test(), s.colony(), "workforce.enabled", "false");
      Rank rank = s.colony().getPermissions().getRankOwner();
      s.colony().getPermissions().setPermission(rank, Action.OPEN_CONTAINER, false);
      held(s, "Withdrawn native container permission");
      s.colony().getPermissions().setPermission(rank, Action.OPEN_CONTAINER, true);
      Object policy = method(MilitaryConsumerGameTest.class, "select", GameTestHelper.class, IColony.class, ServerPlayer.class)
         .invoke(null, s.test(), s.colony(), s.owner());
      Method person = method(policy.getClass(), "person", ICitizenData.class, Availability.class, boolean.class);
      person.invoke(policy, s.cook(), Availability.EXPEDITION_RESERVED, false);
      method(policy.getClass(), "changed").invoke(policy);
      s.test()
         .assertTrue(
            ProviderMilitary.changeHold(s.cook(), CitizenOperation.ECONOMIC_WORK, s.cook().getJob().getJobRegistryEntry().getKey(), s.restaurant().getID())
               != null,
            "The actual selected provider must reserve this Cook"
         );
      held(s, "Actual selected provider reservation");
      person.invoke(policy, s.cook(), Availability.LOCAL_DEFENDER, true);
      method(policy.getClass(), "changed").invoke(policy);
      query(s, 0, 18, 1, 1, "Restoring all authority restores the same pure scarcity decision");
      LogUtils.getLogger().info("[NATIVE RATION GUARDS] PASS automatic/manual/pause/spending/production/growth/site/employment/permission/provider boundaries");
   }

   private static void custody(NativeDiningRationGuardGameTest.Scene s) throws Exception {
      IToken<?> root = s.restaurant().createRequest(new StackList(List.of(new ItemStack(Items.BOOK)), "Native ration custody control", 2), false);
      IRequest<?> request = s.colony().getRequestManager().getRequestForToken(root);
      s.test().assertTrue(request != null, "The custody control must retain a genuine registered native request");
      method(EntityAIWorkCook.class, "checkForImportantJobs").invoke(s.ai());
      s.test().assertTrue(serving(s).size() == 3, "The original native Cook must queue all three actual hungry diners");
      query(s, 0, 18, 1, 1, "Scarcity observation cannot claim, serve, cancel or requeue native work");
      ItemStack named = meal();
      named.setCount(100);
      named.set(DataComponents.CUSTOM_NAME, Component.literal("Player named food"));
      s.test()
         .assertTrue(
            ((RestaurantMenuModule)s.restaurant().getModule(BuildingModules.RESTAURANT_MENU)).getMenu().contains(new ItemStorage(named)),
            "The pinned native menu accepts named variants; the policy must retain that real selection semantics"
         );
      stock(s, s.cook().getInventory(), named.copy());
      query(s, 0, named, 18, 18, -1, "Actual native-eligible named food must count toward plentiful stock and prevent a false shortage");
      clear(s.cook().getInventory());
      stock(s, s.cook().getInventory(), named.copyWithCount(3));
      stock(s, s.cook().getInventory(), new ItemStack(Items.POTATO, 64));
      stock(s, s.cook().getInventory(), new ItemStack(Items.COOKED_BEEF, 64));
      query(s, 0, named, 18, 1, 1, "The same three named native meals remain real while raw seeds and nonmenu Beef do not inflate ready food");
      stock(s, warehouse(s), new ItemStack(Items.BAKED_POTATO, 64));
      query(s, 0, named, 18, 1, 1, "Warehouse stock outside this native Restaurant cannot erase its real ready-food shortage");
      clear(s.cook().getInventory());
      clear(s.rack().getInventory());
      s.diners().get(2).setPaused(true);
      stock(s, s.rack().getInventory(), new ItemStack(Items.BAKED_POTATO, 18));
      s.test().assertTrue(s.restaurant().getContainers().contains(s.restaurant().getID()), "The native Restaurant must register its own hut rack");
      query(s, 0, 18, 2, 2, "The owned hut rack counts once, preserving the real eighteen-item shortage for two diners");
      stock(s, s.cook().getInventory(), new ItemStack(Items.BAKED_POTATO, 18));
      query(s, 0, 18, 18, -1, "Distinct Cook and owned rack stock together fund both original native portions");
      s.diners().get(2).setPaused(false);
      readyFood(s, 3);

      for (int index : new int[]{1, 2}) {
         stock(s, s.diners().get(index).getInventory(), new ItemStack(Items.BREAD));
      }

      query(s, 0, 18, 18, -1, "Peers carrying personally edible nonmenu meals do not fabricate competing shortage demand");

      for (ICitizenData diner : s.diners()) {
         clear(diner.getInventory());
      }

      stock(s, s.diners().getFirst().getInventory(), new ItemStack(Items.BREAD));
      held(s, "The actual recipient's personally edible food excludes it even when two other diners are critical");
      clear(s.diners().getFirst().getInventory());
      ICitizenData worker = s.diners().getFirst();
      IBuilding builder = NativeStrategicGovernorGameTests.hut(
         s.test(), s.colony(), ModBlocks.blockHutBuilder, s.restaurant().getID().west(12).south(6), "fundamentals/builder", 1
      );
      WorkerBuildingModule builderWorkers = (WorkerBuildingModule)builder.getModule(BuildingModules.BUILDER_WORK);
      builderWorkers.setHiringMode(HiringMode.AUTO);
      s.test()
         .assertTrue(
            builderWorkers.assignCitizen(worker) && worker.getWorkBuilding() == builder,
            "The working-state control must use the same recipient with an actual automatic native job"
         );
      worker.getJob().createAI();
      worker.setWorking(false);
      s.test()
         .assertTrue(
            !worker.isWorking() && s.restaurant().isInBuilding(actor(worker).blockPosition()),
            "The same assigned worker must first remain present and eligible for its native meal"
         );
      query(s, 0, 18, 1, 1, "A present automatic worker between native work episodes remains an eligible diner");
      worker.setWorking(true);
      s.test().assertTrue(worker.isWorking(), "The native recipient must actually report working before its refusal is asserted");
      held(s, "An actual recipient whose native working state changed after queuing");
      s.diners().getFirst().setWorking(false);
      s.diners().getFirst().setJustAte(true);
      held(s, "An actual recipient already marked justAte after queuing");
      s.diners().getFirst().setJustAte(false);
      Vec3 oldPosition = actor(s.diners().getFirst()).position();
      actor(s.diners().getFirst()).setPos(Vec3.atBottomCenterOf(s.restaurant().getID().south(8)));
      held(s, "An actual recipient outside this native Restaurant");
      actor(s.diners().getFirst()).setPos(oldPosition);
      ((RestaurantMenuModule)s.restaurant().getModule(BuildingModules.RESTAURANT_MENU)).addMenuItem(new ItemStack(Items.COOKED_BEEF));
      stock(s, s.cook().getInventory(), new ItemStack(Items.COOKED_BEEF));
      query(s, 0, 18, 18, -1, "Mixed native food values conservatively retain the original selection and quantity");
      ((RestaurantMenuModule)s.restaurant().getModule(BuildingModules.RESTAURANT_MENU)).removeMenuItem(new ItemStack(Items.COOKED_BEEF));
      readyFood(s, 3);
      query(s, 0, 18, 1, 1, "Restoring the exact compatible real menu stock restores the original eligible shortage");
      s.test()
         .assertTrue(
            s.colony().getRequestManager().getRequestForToken(root) == request && serving(s).size() == 3,
            "The original registered request and native serving queue must survive every read-only policy control"
         );
      LogUtils.getLogger()
         .info(
            "[NATIVE RATION GUARDS] PASS exact menu/components, raw/external stock, unique owned racks, personal food, stale target states, mixed values and native custody snapshots"
         );
   }

   private static void held(NativeDiningRationGuardGameTest.Scene s, String reason) throws Exception {
      query(s, 0, 18, 18, -1, reason);
   }

   private static void remotePeers(NativeDiningRationGuardGameTest.Scene s) throws Exception {
      List<ICitizenData> peers = s.diners().subList(1, 3);
      ArrayList<Vec3> positions = new ArrayList<>();

      for (int index = 1; index < s.diners().size(); index++) {
         ICitizenData person = s.diners().get(index);
         EntityCitizen entity = actor(person);
         entity.setPos(Vec3.atBottomCenterOf(s.restaurant().getID().east(16).offset(0, 0, (index - 1) * 2)));
         positions.add(entity.position());
         IBuilding home = s.homes().get(index);
         LivingBuildingModule living = (LivingBuildingModule)home.getModule(LivingBuildingModule.class);
         s.test()
            .assertTrue(
               !s.restaurant().isInBuilding(entity.blockPosition())
                  && s.level().isLoaded(entity.blockPosition())
                  && s.level().isPositionEntityTicking(entity.blockPosition())
                  && s.colony().getCitizenManager().getCivilian(person.getId()) == person
                  && entity.getCitizenData() == person
                  && person.getEntity().orElseThrow() == entity
                  && person.getUUID().equals(entity.getUUID())
                  && entity.isAlive()
                  && !entity.isRemoved()
                  && person.getHomeBuilding() == home
                  && living.getAssignedCitizen().contains(person)
                  && living.getHiringMode() == HiringMode.AUTO
                  && person.getJob() == null
                  && person.getSaturation() == 0.0
                  && !person.isPaused()
                  && !person.justAte()
                  && !person.isWorking()
                  && !person.isAsleep()
                  && !person.getCitizenDiseaseHandler().isSick(),
               "Each outside peer must be the actual loaded hungry native resident with its own automatic assignment"
            );
      }

      s.test()
         .assertTrue(
            s.restaurant().isInBuilding(actor(s.diners().getFirst()).blockPosition()),
            "The actual native recipient remains inside while only the eligible peers are outside"
         );
      query(s, 0, 18, 1, 1, "Two loaded automatic foodless peers outside the footprint share the three real meals");

      for (ICitizenData peer : peers) {
         peer.setPaused(true);
      }

      s.test().assertTrue(peers.stream().allMatch(ICitizen::isPaused), "Both remote peers must actually be paused");
      held(s, "Paused remote peers cannot manufacture competing food demand");

      for (ICitizenData peer : peers) {
         peer.setPaused(false);
      }

      query(s, 0, 18, 1, 1, "Restoring remote peer pause authority restores the same scarce portion");

      for (HiringMode mode : List.of(HiringMode.MANUAL, HiringMode.LOCKED)) {
         for (int index = 1; index < s.homes().size(); index++) {
            ((LivingBuildingModule)s.homes().get(index).getModule(LivingBuildingModule.class)).setHiringMode(mode);
         }

         s.test()
            .assertTrue(
               s.homes().subList(1, 3).stream().allMatch(home -> ((LivingBuildingModule)home.getModule(LivingBuildingModule.class)).getHiringMode() == mode),
               "The actual remote native Residence assignments must retain the declared player control"
            );
         held(s, "Remote peers with native Residence authority " + mode + " cannot manufacture shortage demand");
      }

      for (int index = 1; index < s.homes().size(); index++) {
         ((LivingBuildingModule)s.homes().get(index).getModule(LivingBuildingModule.class)).setHiringMode(HiringMode.AUTO);
      }

      query(s, 0, 18, 1, 1, "Restoring automatic remote Residence assignments restores the same scarcity decision");
      Object policy = method(MilitaryConsumerGameTest.class, "select", GameTestHelper.class, IColony.class, ServerPlayer.class)
         .invoke(null, s.test(), s.colony(), s.owner());
      Method person = method(policy.getClass(), "person", ICitizenData.class, Availability.class, boolean.class);

      for (ICitizenData peer : peers) {
         person.invoke(policy, peer, Availability.EXPEDITION_RESERVED, false);
      }

      method(policy.getClass(), "changed").invoke(policy);

      for (ICitizenData peer : peers) {
         s.test()
            .assertTrue(
               ProviderMilitary.changeHold(peer, CitizenOperation.ECONOMIC_WORK, null, null) != null,
               "The selected provider must actually reserve each outside jobless resident"
            );
      }

      held(s, "Actual provider reservations exclude remote peers from the shared shortage");

      for (ICitizenData peer : peers) {
         person.invoke(policy, peer, Availability.LOCAL_DEFENDER, true);
      }

      method(policy.getClass(), "changed").invoke(policy);

      for (ICitizenData peer : peers) {
         s.test()
            .assertTrue(
               ProviderMilitary.changeHold(peer, CitizenOperation.ECONOMIC_WORK, null, null) == null,
               "The selected provider must release each remote peer before it can count again"
            );
      }

      query(s, 0, 18, 1, 1, "Releasing the actual remote provider reservations restores the same scarce portion");

      for (ICitizenData peer : peers) {
         stock(s, peer.getInventory(), new ItemStack(Items.BREAD));
         s.test()
            .assertTrue(
               FoodUtils.canEat(new ItemStack(Items.BREAD), peer.getHomeBuilding(), peer.getWorkBuilding()),
               "Each remote peer's actual personal Bread must be natively edible even outside this Restaurant's menu"
            );
      }

      held(s, "Remote peers with their own actual edible food do not create shared shortage demand");

      for (ICitizenData peer : peers) {
         clear(peer.getInventory());
      }

      query(s, 0, 18, 1, 1, "Only actual foodless remote peers count after the declared personal-food control ends");
      EntityCitizen target = actor(s.diners().getFirst());
      Vec3 targetPosition = target.position();
      target.setPos(Vec3.atBottomCenterOf(s.restaurant().getID().south(8)));
      s.test()
         .assertTrue(
            !s.restaurant().isInBuilding(target.blockPosition()), "The native recipient itself must actually be outside for its unchanged reach refusal"
         );
      held(s, "Eligible outside peers never authorize a recipient outside its native Restaurant");
      target.setPos(targetPosition);
      query(s, 0, 18, 1, 1, "Returning only the actual native recipient restores its eligible service");
      BlockPos unloaded = s.restaurant().getID().offset(4096, 0, 4096);
      s.test()
         .assertTrue(
            !s.level().isLoaded(unloaded) && !s.level().isPositionEntityTicking(unloaded),
            "The unloaded-peer control must begin at an actually unloaded position, without requesting or forcing its chunk"
         );

      for (ICitizenData peer : peers) {
         actor(peer).setPos(Vec3.atBottomCenterOf(unloaded));
      }

      for (ICitizenData peer : peers) {
         s.test()
            .assertTrue(
               !s.level().isLoaded(actor(peer).blockPosition())
                  && !s.level().isPositionEntityTicking(actor(peer).blockPosition())
                  && s.colony().getCitizenManager().getCivilian(peer.getId()) == peer
                  && actor(peer).getCitizenData() == peer,
               "Registered remote citizens must actually be outside loaded entity-ticking terrain before their exclusion is asserted"
            );
      }

      held(s, "Registered but unloaded remote peers cannot manufacture a shared shortage");

      for (int index = 0; index < peers.size(); index++) {
         actor(peers.get(index)).setPos(positions.get(index));
      }

      for (ICitizenData peer : peers) {
         s.test()
            .assertTrue(
               s.level().isLoaded(actor(peer).blockPosition())
                  && s.level().isPositionEntityTicking(actor(peer).blockPosition())
                  && !s.restaurant().isInBuilding(actor(peer).blockPosition()),
               "The exact same remote native peers must return to their original loaded positions"
            );
      }

      query(s, 0, 18, 1, 1, "Restoring the same loaded authorized remote peers restores the original finite shortage");
      LogUtils.getLogger()
         .info(
            "[NATIVE RATION GUARDS] PASS remote loaded peer eligibility, pause/manual/provider/personal-food/unloaded exclusions, actual-recipient reach and unchanged native custody"
         );
   }

   private static void query(NativeDiningRationGuardGameTest.Scene s, int index, int nativeRequested, int expectedPortion, int expectedDirect, String reason) throws Exception {
      query(s, index, meal(), nativeRequested, expectedPortion, expectedDirect, reason);
   }

   private static void query(
      NativeDiningRationGuardGameTest.Scene s, int index, ItemStack selected, int nativeRequested, int expectedPortion, int expectedDirect, String reason
   ) throws Exception {
      ICitizenData diner = s.diners().get(index);
      NativeDiningRationGuardGameTest.Custody before = snapshot(s);
      int handout = NativeDiningRations.portion(s.restaurant(), actor(s.cook()), diner, selected, nativeRequested);
      int withdrawal = NativeDiningRations.selfPortion(s.restaurant(), actor(diner), selected, nativeRequested);
      int direct = NativeDiningRations.directBudget(s.restaurant(), actor(s.cook()), diner, selected, 10);
      s.test()
         .assertTrue(
            handout == expectedPortion && withdrawal == expectedPortion && direct == expectedDirect,
            reason + ": handout=" + handout + ", self=" + withdrawal + ", direct=" + direct
         );
      s.test().assertTrue(before.equals(snapshot(s)), reason + " must preserve all real stock, actor state, native requests, jobs and queued diners");
   }

   private static NativeDiningRationGuardGameTest.Custody snapshot(NativeDiningRationGuardGameTest.Scene s) throws Exception {
      ArrayList<NativeDiningRationGuardGameTest.PersonState> people = new ArrayList<>();
      ArrayList<ICitizenData> all = new ArrayList<>(s.diners());
      all.add(s.cook());

      for (ICitizenData person : all) {
         people.add(
            new NativeDiningRationGuardGameTest.PersonState(
               person.getUUID(),
               person.getSaturation(),
               person.isWorking(),
               person.justAte(),
               person.isPaused(),
               person.getJob(),
               person.getHomeBuilding(),
               person.getWorkBuilding(),
               actor(person).position(),
               inventory(s, person.getInventory())
            )
         );
      }

      return new NativeDiningRationGuardGameTest.Custody(
         ((CompoundTag)s.colony().getRequestManager().serializeNBT(s.level().registryAccess())).copy(),
         ((CompoundTag)s.cook().getJob().serializeNBT(s.level().registryAccess())).copy(),
         List.copyOf(people),
         inventory(s, s.rack().getInventory()),
         inventory(s, warehouse(s)),
         serving(s),
         s.cook().getJob().getWorkerAI(),
         s.ai().getState()
      );
   }

   private static List<UUID> serving(NativeDiningRationGuardGameTest.Scene s) throws Exception {
      Field field = EntityAIWorkCook.class.getDeclaredField("citizenToServe");
      field.setAccessible(true);
      Queue<AbstractEntityCitizen> queue = (Queue<AbstractEntityCitizen>)field.get(s.ai());
      return queue.stream().<UUID>map(Entity::getUUID).toList();
   }

   private static List<Tag> inventory(NativeDiningRationGuardGameTest.Scene s, IItemHandler inventory) {
      ArrayList<Tag> result = new ArrayList<>();

      for (int slot = 0; slot < inventory.getSlots(); slot++) {
         result.add(inventory.getStackInSlot(slot).saveOptional(s.level().registryAccess()).copy());
      }

      return List.copyOf(result);
   }

   private static void readyFood(NativeDiningRationGuardGameTest.Scene s, int count) {
      clear(s.cook().getInventory());
      clear(s.rack().getInventory());
      stock(s, s.cook().getInventory(), new ItemStack(Items.BAKED_POTATO, count));
   }

   private static void saturation(NativeDiningRationGuardGameTest.Scene s, double first, double second, double third) {
      s.diners().get(0).setSaturation(first);
      s.diners().get(1).setSaturation(second);
      s.diners().get(2).setSaturation(third);
   }

   private static EntityCitizen actor(ICitizenData person) {
      return (EntityCitizen)person.getEntity().orElseThrow();
   }

   private static ItemStack meal() {
      return new ItemStack(Items.BAKED_POTATO);
   }

   private static IItemHandlerModifiable warehouse(NativeDiningRationGuardGameTest.Scene s) {
      return ((TileEntityRack)s.level().getBlockEntity(s.warehouse().getID())).getInventory();
   }

   private static void clear(IItemHandlerModifiable inventory) {
      for (int slot = 0; slot < inventory.getSlots(); slot++) {
         inventory.setStackInSlot(slot, ItemStack.EMPTY);
      }
   }

   private static void stock(NativeDiningRationGuardGameTest.Scene s, IItemHandler inventory, ItemStack stack) {
      s.test()
         .assertTrue(ItemHandlerHelper.insertItemStacked(inventory, stack, false).isEmpty(), "Declared native control stock must fit its actual inventory");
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
         ColonySettings.set(colony, ColonySettings.key(key), value, "Native ration guard", false) == null, "The fixture setting must exist: " + key
      );
   }

   private record Custody(
      CompoundTag requests,
      CompoundTag cookJob,
      List<NativeDiningRationGuardGameTest.PersonState> people,
      List<Tag> restaurant,
      List<Tag> warehouse,
      List<UUID> serving,
      Object ai,
      Object state
   ) {
   }

   private record PersonState(
      UUID id, double saturation, boolean working, boolean justAte, boolean paused, Object job, Object home, Object work, Vec3 position, List<Tag> inventory
   ) {
   }

   private record Scene(
      GameTestHelper test,
      ServerLevel level,
      Colony colony,
      FakePlayer owner,
      BuildingCook restaurant,
      TileEntityRack rack,
      IBuilding warehouse,
      ICitizenData cook,
      EntityAIWorkCook ai,
      List<ICitizenData> diners,
      List<IBuilding> homes
   ) {
   }
}
