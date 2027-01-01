package fixture;

import com.backwards.colonyautopilot.ColonySettings;
import com.backwards.colonyautopilot.EarlyCitizenCare;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.buildings.HiringMode;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.requestsystem.manager.IRequestManager;
import com.minecolonies.api.colony.requestsystem.request.IRequest;
import com.minecolonies.api.colony.requestsystem.request.RequestState;
import com.minecolonies.api.colony.requestsystem.requestable.IRequestable;
import com.minecolonies.api.colony.requestsystem.requestable.MinimumStack;
import com.minecolonies.api.colony.requestsystem.requestable.Stack;
import com.minecolonies.api.colony.requestsystem.requestable.StackList;
import com.minecolonies.api.colony.requestsystem.requestable.deliveryman.Delivery;
import com.minecolonies.api.colony.requestsystem.token.IToken;
import com.minecolonies.api.crafting.ItemStorage;
import com.minecolonies.api.entity.ai.statemachine.AITarget;
import com.minecolonies.api.entity.citizen.AbstractEntityCitizen;
import com.minecolonies.api.tileentities.AbstractTileEntityColonyBuilding;
import com.minecolonies.core.colony.Colony;
import com.minecolonies.core.colony.buildings.modules.BuildingModules;
import com.minecolonies.core.colony.buildings.modules.CourierAssignmentModule;
import com.minecolonies.core.colony.buildings.modules.FurnaceUserModule;
import com.minecolonies.core.colony.buildings.modules.RestaurantMenuModule;
import com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule;
import com.minecolonies.core.colony.buildings.modules.settings.BoolSetting;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingCook;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingTownHall;
import com.minecolonies.core.colony.jobs.JobCook;
import com.minecolonies.core.colony.jobs.JobDeliveryman;
import com.minecolonies.core.colony.requestsystem.management.IStandardRequestManager;
import com.minecolonies.core.datalistener.DiseasesListener;
import com.minecolonies.core.datalistener.model.Disease;
import com.minecolonies.core.entity.ai.minimal.EntityAISickTask.DiseaseState;
import com.minecolonies.core.entity.citizen.EntityCitizen;
import com.minecolonies.core.tileentities.TileEntityRack;
import com.mojang.authlib.GameProfile;
import com.mojang.logging.LogUtils;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestInfo;
import net.minecraft.gametest.framework.GameTestListener;
import net.minecraft.gametest.framework.GameTestRunner;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameRules.BooleanValue;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.FurnaceBlockEntity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.IItemHandlerModifiable;
import net.neoforged.neoforge.items.ItemHandlerHelper;

@GameTestHolder("colonyautopilot_cook_menu_care")
@PrefixGameTestTemplate(false)
public final class CookMenuCareGameTest {
   static final String REQUEST_PREFIX = "Colony Autopilot early care / ";

   @GameTest(template = "colony", batch = "cook_menu_care_physical", timeoutTicks = 18000)
   public static void sickCookKeepsNativeMenuPolicyWhileCourierPaysForPersonalMedicine(GameTestHelper test) {
      open(test, 0, 2, s -> {
         try {
            release(s);
         } catch (Throwable error) {
            throw failure(error);
         }
      });
   }

   static void open(GameTestHelper test, int sceneIndex, int warehousePotatoes, Consumer<CookMenuCareGameTest.Scene> ready) {
      BlockPos center = test.absolutePos(new BlockPos(750000 + sceneIndex * 512, 80, 750000));
      NativeFixtureReady.run(test, center, () -> {
         try {
            setup(test, center, warehousePotatoes, ready);
         } catch (Throwable error) {
            throw failure(error);
         }
      });
   }

   private static void setup(GameTestHelper test, BlockPos center, int warehousePotatoes, Consumer<CookMenuCareGameTest.Scene> ready) throws Exception {
      ServerLevel level = test.getLevel();
      FakePlayer owner = FakePlayerFactory.get(level, new GameProfile(UUID.randomUUID(), "CookMenuCare"));
      owner.setPos(Vec3.atBottomCenterOf(center));
      owner.setInvulnerable(true);
      level.addNewPlayer(owner);
      Colony colony = (Colony)IColonyManager.getInstance().createColony(level, center, owner, "Paid Cook menu care", "Caledonia");
      test.assertTrue(colony != null, "The isolated native Cook care colony must register");
      CookMenuCareGameTest.Scene s = new CookMenuCareGameTest.Scene(test, colony, owner);
      boolean daylight = level.getGameRules().getBoolean(GameRules.RULE_DAYLIGHT);
      AtomicBoolean closed = new AtomicBoolean();
      final Runnable close = () -> {
         if (closed.compareAndSet(false, true)) {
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

         for (BlockPos at : BlockPos.betweenClosed(center.offset(-30, 0, -30), center.offset(30, 5, 30))) {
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
            setting(s, key, "false");
         }

         for (String key : List.of("growth.enabled", "growth.needsDriven", "planning.realisticProgression", "production.enabled", "strategy.allowSpending")) {
            setting(s, key, "true");
         }

         setting(s, "strategy.mode", "auto");

         for (String key : List.of("strategy.allowPlacement", "strategy.allowUpgrades", "strategy.allowHousing", "strategy.allowEmployment")) {
            setting(s, key, "false");
         }

         hut(test, colony, ModBlocks.blockHutTownHall, center.north(14), "fundamentals/townhall");
         BoolSetting moveIn = (BoolSetting)colony.getSettings().getSetting(BuildingTownHall.MOVE_IN);
         if (moveIn.getValue()) {
            moveIn.trigger();
         }

         s.warehouse = hut(test, colony, ModBlocks.blockHutWareHouse, center.west(12), "craftsmanship/storage/warehouse");
         s.source = rack(test, s.warehouse);
         s.cook = (BuildingCook)hut(test, colony, ModBlocks.blockHutCook, center.east(12), "fundamentals/cook");
         s.rack = rack(test, s.cook);
         IBuilding courierHut = hut(test, colony, ModBlocks.blockHutDeliveryman, center.south(12), "craftsmanship/storage/deliveryman");
         s.patient = staff(test, colony, s.cook, center.south(5));
         s.courier = staff(test, colony, courierHut, courierHut.getID().north());
         s.actor = (EntityCitizen)s.patient.getEntity().orElseThrow();
         s.carrier = (EntityCitizen)s.courier.getEntity().orElseThrow();
         test.assertTrue(
            ((CourierAssignmentModule)s.warehouse.getModule(CourierAssignmentModule.class)).assignCitizen(s.courier),
            "The real Warehouse must own the original Courier before medicine is requested"
         );
         colony.getPackageManager().getCloseSubscribers().add(owner);
         NativeCookHungryContinuationGameTest.afterController(
            test, s.actor, ignored -> NativeCookHungryContinuationGameTest.afterController(test, s.carrier, alsoIgnored -> {
               try {
                  declare(s, warehousePotatoes, ready);
               } catch (Throwable error) {
                  close.run();
                  throw failure(error);
               }
            })
         );
      } catch (Throwable error) {
         close.run();
         throw failure(error);
      }
   }

   private static void declare(CookMenuCareGameTest.Scene s, int warehousePotatoes, Consumer<CookMenuCareGameTest.Scene> ready) throws Exception {
      s.actor.setNoAi(true);
      s.carrier.setNoAi(true);
      s.patient.setPaused(true);
      s.patient.setJustAte(false);
      s.patient.setWorking(false);
      s.patient.setSaturation(0.0);
      s.courier.setPaused(true);
      s.courier.setJustAte(false);
      s.courier.setSaturation(35.0);
      s.job = (JobCook)s.patient.getJob();
      s.courierJob = (JobDeliveryman)s.courier.getJob();
      clear(s.patient.getInventory());
      clear(s.courier.getInventory());
      stock(s.test, s.patient.getInventory(), new ItemStack(Items.CARROT));
      stock(s.test, s.patient.getInventory(), new ItemStack(Items.BREAD, 4));
      stock(s.test, s.courier.getInventory(), new ItemStack(Items.BREAD, 16));
      stock(s.test, s.source.getInventory(), new ItemStack(Items.POTATO, warehousePotatoes));
      BlockPos furnacePos = s.cook.getID().east(3);
      s.level.setBlockAndUpdate(furnacePos, Blocks.FURNACE.defaultBlockState());
      ((FurnaceUserModule)s.cook.getModule(BuildingModules.FURNACE)).onBlockPlacedInBuilding(s.level.getBlockState(furnacePos), furnacePos, s.level);
      s.furnace = (FurnaceBlockEntity)s.level.getBlockEntity(furnacePos);
      s.furnace.setItem(0, new ItemStack(Items.POTATO, 4));
      Disease disease = DiseasesListener.getDisease(ResourceLocation.parse("minecolonies:influenza"));
      s.test.assertTrue(disease != null && disease.cureItems().size() == 2, "The exact registered native Influenza bill must exist");
      CompoundTag diseaseTag = new CompoundTag();
      CompoundTag illness = new CompoundTag();
      illness.putString("disease_id", disease.id().toString());
      diseaseTag.put("disease", illness);
      s.patient.getCitizenDiseaseHandler().read(diseaseTag);
      s.test
         .assertTrue(
            s.patient.getCitizenDiseaseHandler().getDisease() == disease,
            "The patient starts with the registered native disease, without manufactured cure state"
         );
      RestaurantMenuModule menu = (RestaurantMenuModule)s.cook.getModule(BuildingModules.RESTAURANT_MENU);

      for (ItemStorage entry : List.copyOf(menu.getMenu())) {
         menu.removeMenuItem(entry.getItemStack());
      }

      forceHut(s);
      s.initialPotatoes = warehousePotatoes + 4;
      s.level.setDayTime(2400L);
      awaitMenu(s, ready, 0);
   }

   private static void awaitMenu(CookMenuCareGameTest.Scene s, Consumer<CookMenuCareGameTest.Scene> ready, int polls) {
      try {
         s.colony.getPackageManager().getCloseSubscribers().add(s.owner);
         s.patient.setPaused(false);
         s.courier.setPaused(false);
         forceHut(s);
         if (context(s) != null && EarlyCitizenCare.nativeRemedyReserve(s.colony, new ItemStack(Items.POTATO)) == 2) {
            RestaurantMenuModule menu = (RestaurantMenuModule)s.cook.getModule(BuildingModules.RESTAURANT_MENU);
            menu.addMenuItem(new ItemStack(Items.BAKED_POTATO));
            menu.onColonyTick(s.colony);
            menu.onColonyTick(s.colony);

            for (IRequest<?> request : s.cook.getOpenRequests(-1)) {
               if (request.getRequest().getClass() == MinimumStack.class && ((MinimumStack)request.getRequest()).getStack().is(Items.POTATO)) {
                  s.menu = request;
               }
            }

            s.test
               .assertTrue(
                  s.menu != null
                     && context(s) != null
                     && (s.menu.getState() == RequestState.IN_PROGRESS || s.menu.getState() == RequestState.FOLLOWUP_IN_PROGRESS),
                  "The two real native menu ticks must synchronously create and register the ordinary raw ingredient root before release"
               );
            s.menuCount = ((MinimumStack)s.menu.getRequest()).getCount();
            s.test
               .assertTrue(
                  NativeCookHungryContinuationGameTest.originalController(s.actor) != null
                     && NativeCookHungryContinuationGameTest.originalController(s.carrier) != null
                     && s.actor.getCitizenAI().getState() == DiseaseState.GO_TO_HUT
                     && count(s.patient.getInventory(), Items.CARROT) == 1
                     && count(s.patient.getInventory(), Items.POTATO) == 0
                     && totals(s).getOrDefault(Items.POTATO, 0) == s.initialPotatoes,
                  "All finite medicine and furnace inputs must remain declared before release: carrot="
                     + count(s.patient.getInventory(), Items.CARROT)
                     + ", personalPotato="
                     + count(s.patient.getInventory(), Items.POTATO)
                     + ", totalPotato="
                     + totals(s).getOrDefault(Items.POTATO, 0)
                     + ", expected="
                     + s.initialPotatoes
                     + ", state="
                     + s.actor.getCitizenAI().getState()
               );
            ready.accept(s);
         } else {
            s.patient.setPaused(true);
            s.courier.setPaused(true);
            s.test.assertTrue(polls < 80, "Exact native care authority must initialize before any menu request or AI is released");
            s.test.runAfterDelay(5L, () -> awaitMenu(s, ready, polls + 1));
         }
      } catch (Throwable error) {
         throw failure(error);
      }
   }

   private static void release(CookMenuCareGameTest.Scene s) throws Exception {
      s.test
         .assertTrue(
            EarlyCitizenCare.nativeRemedyReserve(s.colony, new ItemStack(Items.POTATO)) == 2,
            "Both actual automatically employed adults must be covered by the finite two-item Warehouse remedy reserve"
         );
      menuUnchanged(s);
      s.test
         .assertTrue(
            s.menu.getState() == RequestState.IN_PROGRESS
               && count(s.source.getInventory(), Items.POTATO) == 2
               && count(s.cook.getItemHandlerCap(), Items.POTATO) == 0,
            "The native empty menu intent must not have received the two physically reserved Warehouse remedies"
         );
      s.previousPatient = s.actor.position();
      s.previousCourier = s.carrier.position();
      s.previousTick = s.level.getGameTime();
      s.previousDay = s.level.getDayTime();
      s.actor.setNoAi(false);
      s.carrier.setNoAi(false);
      LogUtils.getLogger()
         .info(
            "[COOK MENU CARE] RELEASE real empty menu root={} WarehousePotato2 furnaceInput4 patientCarrot1; original native AI and normal daylight follow",
            (Object) s.menu.getId()
         );
      s.test.runAfterDelay(1L, () -> watch(s));
   }

   private static void watch(CookMenuCareGameTest.Scene s) {
      try {
         s.ticks++;
         s.colony.getPackageManager().getCloseSubscribers().add(s.owner);
         s.test
            .assertTrue(
               s.level.getGameTime() - s.previousTick == 1L && s.level.getDayTime() - s.previousDay == 1L,
               "Every released tick must use ordinary advancing native time"
            );
         s.previousTick = s.level.getGameTime();
         s.previousDay = s.level.getDayTime();
         double patientStep = s.actor.position().distanceTo(s.previousPatient);
         double courierStep = s.carrier.position().distanceTo(s.previousCourier);
         s.walked += patientStep;
         s.courierWalked += courierStep;
         s.previousPatient = s.actor.position();
         s.previousCourier = s.carrier.position();
         s.test.assertTrue(patientStep <= 2.5 && courierStep <= 2.5, "Both original workers must walk without discontinuous movement");
         s.test
            .assertTrue(
               s.actor.isAlive()
                  && s.carrier.isAlive()
                  && s.patient.getEntity().orElse(null) == s.actor
                  && s.courier.getEntity().orElse(null) == s.carrier
                  && s.patient.getJob() == s.job
                  && s.courier.getJob() == s.courierJob
                  && s.patient.getWorkBuilding() == s.cook
                  && ((CourierAssignmentModule)s.warehouse.getModule(CourierAssignmentModule.class)).getAssignedCitizen().contains(s.courier),
               "Native treatment must preserve both exact living citizens, jobs and reciprocal assignments"
            );
         observeNativeMenu(s);
         s.test
            .assertTrue(
               s.furnace.getItem(0).is(Items.POTATO)
                  && s.furnace.getItem(0).getCount() == 4
                  && s.furnace.getItem(1).isEmpty()
                  && s.furnace.getItem(2).isEmpty(),
               "All four preexisting furnace inputs must remain in native cooking custody throughout treatment"
            );
         List<IRequest<?>> requests = List.copyOf(
            ((IStandardRequestManager)s.colony.getRequestManager()).getRequestIdentitiesDataStore().getIdentities().values()
         );

         for (IRequest<?> request : requests) {
            if (request.getRequest() instanceof StackList list && list.getDescription().startsWith("Colony Autopilot early care / ")) {
               s.roots.add(request.getId());
               s.test
                  .assertTrue(
                     list.getCount() == 1
                        && list.getMinimumCount() == 1
                        && list.getStacks().size() == 1
                        && ((ItemStack)list.getStacks().getFirst()).is(Items.POTATO)
                        && request.getRequester().getLocation().getInDimensionLocation().equals(s.cook.getID()),
                     "The separate personal request must buy only the Cook's one missing real Potato"
                  );
            }
         }

         for (IRequest<?> request : requests) {
            if (request.getRequest() instanceof Delivery delivery
               && delivery.getStack().is(Items.POTATO)
               && delivery.getTarget().getInDimensionLocation().equals(s.cook.getID())) {
               s.test
                  .assertTrue(
                     delivery.getStack().getCount() == 1 && descendsFromCare(s, request),
                     "The actual one-item Courier Delivery must belong to the personal care root, never the ordinary menu"
                  );
               s.route = true;
            }
         }

         if (count(s.courier.getInventory(), Items.POTATO) > 0) {
            s.cargo = true;
         }

         if (count(s.cook.getItemHandlerCap(), Items.POTATO) > 0) {
            s.arrival = true;
         }

         if (count(s.patient.getInventory(), Items.POTATO) > 0) {
            s.pickup = true;
            s.test.assertTrue(s.route && s.cargo && s.arrival, "Personal medicine must follow actual native request, Courier cargo and Cook rack arrival");
         }

         boolean sick = s.patient.getCitizenDiseaseHandler().isSick();
         Map<Item, Integer> stock = totals(s);
         s.test
            .assertTrue(
               stock.getOrDefault(Items.POTATO, 0) == s.initialPotatoes - (sick ? 0 : 1) && stock.getOrDefault(Items.CARROT, 0) == (sick ? 1 : 0),
               "Only the unchanged native cure may debit the finite bill, exactly one Potato and one Carrot: " + stock
            );
         if (sick) {
            if (s.ticks % 400 == 0) {
               LogUtils.getLogger()
                  .info(
                     "[COOK MENU CARE] tick={} state={} roots={} route={} cargo={} arrival={} pickup={} patient={} source={} rack={}",
                     new Object[]{
                        s.ticks,
                        s.actor.getCitizenAI().getState(),
                        s.roots.size(),
                        s.route,
                        s.cargo,
                        s.arrival,
                        s.pickup,
                        inventory(s, s.patient.getInventory()),
                        inventory(s, s.source.getInventory()),
                        inventory(s, s.rack.getInventory())
                     }
                  );
            }

            s.test.assertTrue(s.ticks < 16000, "The sick Cook's separately paid native medicine did not arrive and cure it");
            s.test.runAfterDelay(1L, () -> watch(s));
         } else {
            s.test
               .assertTrue(
                  s.roots.size() == 1
                     && s.route
                     && s.cargo
                     && s.arrival
                     && s.pickup
                     && s.walked > 6.0
                     && s.courierWalked > 20.0
                     && s.menuSettled
                     && !s.replacementMenus.isEmpty(),
                  "The complete separate paid medical route must cure the Cook while native arrival settles the old menu intent and native policy creates its own replacement"
               );
            LogUtils.getLogger()
               .info(
                  "[COOK MENU CARE] PASS ticks={} patientWalk={} courierWalk={} roots1 nativeCure1+1 untouchedFurnace4 nativeMenuSettlement={} replacementMenus={}",
                  new Object[]{s.ticks, s.walked, s.courierWalked, s.menu.getId(), s.replacementMenus.size()}
               );
            s.test.succeed();
         }
      } catch (Throwable error) {
         throw failure(error);
      }
   }

   static void menuUnchanged(CookMenuCareGameTest.Scene s) {
      boolean unchanged = s.colony.getRequestManager().getRequestForToken(s.menu.getId()) == s.menu
         && s.cook.getOpenRequests(-1).stream().anyMatch(request -> request == s.menu)
         && s.menu.getState() == RequestState.IN_PROGRESS
         && !s.menu.hasParent()
         && !s.menu.hasChildren()
         && s.menu.getDeliveries().isEmpty()
         && s.menu.getRequest().getClass() == MinimumStack.class
         && ((MinimumStack)s.menu.getRequest()).getCount() == s.menuCount;
      if (!unchanged) {
         IRequestManager manager = s.colony.getRequestManager();
         List<String> related = ((IStandardRequestManager)manager)
            .getRequestIdentitiesDataStore()
            .getIdentities()
            .values()
            .stream()
            .filter(
               request -> request.getRequester().getLocation().getInDimensionLocation().equals(s.cook.getID())
                  || request.getRequest() instanceof Delivery delivery && delivery.getTarget().getInDimensionLocation().equals(s.cook.getID())
            )
            .limit(32L)
            .map(CookMenuCareGameTest::requestNote)
            .toList();
         String observation = "tick="
            + s.ticks
            + ", registered="
            + (manager.getRequestForToken(s.menu.getId()) == s.menu)
            + ", original="
            + requestNote(s.menu)
            + ", open="
            + s.cook.getOpenRequests(-1).stream().map(CookMenuCareGameTest::requestNote).toList()
            + ", related="
            + related
            + ", patient="
            + inventory(s, s.patient.getInventory())
            + ", Courier="
            + inventory(s, s.courier.getInventory())
            + ", Warehouse="
            + inventory(s, s.source.getInventory())
            + ", CookStock="
            + count(s.cook.getItemHandlerCap(), Items.POTATO);
         LogUtils.getLogger().info("[COOK MENU CARE] OBSERVED MENU TRANSITION {}", observation);
         s.test.assertTrue(false, "The original unfunded native menu request object, quantity and empty tree must remain unchanged: " + observation);
      }
   }

   private static void observeNativeMenu(CookMenuCareGameTest.Scene s) {
      RestaurantMenuModule menu = (RestaurantMenuModule)s.cook.getModule(BuildingModules.RESTAURANT_MENU);
      s.test
         .assertTrue(
            menu.getMenu().size() == 1 && ((ItemStorage)menu.getMenu().iterator().next()).getItemStack().is(Items.BAKED_POTATO) && menu.getExpectedStock() == 1,
            "The actual native level-one Baked Potato menu policy must remain unchanged"
         );
      IRequestManager manager = s.colony.getRequestManager();
      if (!s.menuSettled) {
         if (manager.getRequestForToken(s.menu.getId()) == s.menu && s.menu.getState() == RequestState.IN_PROGRESS) {
            menuUnchanged(s);
            return;
         }

         s.test
            .assertTrue(
               s.route
                  && s.cargo
                  && s.roots.size() == 1
                  && s.patient.getCitizenDiseaseHandler().isSick()
                  && s.menu.getState() == RequestState.RECEIVED
                  && manager.getRequestForToken(s.menu.getId()) == null
                  && !s.menu.hasParent()
                  && !s.menu.hasChildren()
                  && ((MinimumStack)s.menu.getRequest()).getCount() == s.menuCount
                  && s.menu.getDeliveries().size() == 1
                  && ((ItemStack)s.menu.getDeliveries().getFirst()).getCount() == 1
                  && ItemStack.isSameItemSameComponents((ItemStack)s.menu.getDeliveries().getFirst(), new ItemStack(Items.POTATO))
                  && count(s.source.getInventory(), Items.POTATO) == 1
                  && count(s.courier.getInventory(), Items.POTATO) == 0
                  && count(s.cook.getItemHandlerCap(), Items.POTATO) == 1
                  && count(s.patient.getInventory(), Items.POTATO) == 0,
               "Only the observed native arrival1/RECEIVED/cleanup transition may replace the original empty menu intent: " + requestNote(s.menu)
            );
         s.menuSettled = true;
         LogUtils.getLogger().info("[COOK MENU CARE] OBSERVED native medical arrival settles old menu at tick{}: {}", s.ticks, requestNote(s.menu));
      }

      s.test
         .assertTrue(
            s.menu.getState() == RequestState.RECEIVED
               && manager.getRequestForToken(s.menu.getId()) == null
               && !s.menu.hasChildren()
               && s.menu.getDeliveries().size() == 1
               && ((ItemStack)s.menu.getDeliveries().getFirst()).getCount() == 1,
            "The settled ordinary menu record must not regain a live paid claim to the personal medicine"
         );
      int active = 0;

      for (IRequest<?> request : s.cook.getOpenRequests(-1)) {
         if (request.getRequest() instanceof MinimumStack demand && demand.getStack().is(Items.POTATO)) {
            active++;
            s.test
               .assertTrue(
                  active == 1
                     && !request.getId().equals(s.menu.getId())
                     && request.getRequest().getClass() == MinimumStack.class
                     && request.getState() == RequestState.IN_PROGRESS
                     && !request.hasParent()
                     && !request.hasChildren()
                     && request.getDeliveries().isEmpty()
                     && demand.getMinimumCount() == 1
                     && (demand.getCount() == 63 || demand.getCount() == 64)
                     && !demand.canBeResolvedByBuilding()
                     && !demand.matchDamage()
                     && demand.matchNBT()
                     && demand.getResult().isEmpty(),
                  "Only the ordinary native replacement63/64 menu intent may remain; it cannot invent another funded medical claim: " + requestNote(request)
               );
            if (s.replacementMenus.add(request.getId())) {
               LogUtils.getLogger().info("[COOK MENU CARE] OBSERVED native replacement menu at tick{}: {}", s.ticks, requestNote(request));
            }
         }
      }
   }

   private static String requestNote(IRequest<?> request) {
      IRequestable demand = request.getRequest();
      String quantity = demand instanceof Stack stack
         ? ", count=" + stack.getCount() + ", min=" + stack.getMinimumCount() + ", item=" + stack.getStack() + ", result=" + stack.getResult()
         : (
            demand instanceof StackList list
               ? ", count=" + list.getCount() + ", items=" + list.getStacks()
               : (demand instanceof Delivery delivery ? ", cargo=" + delivery.getStack() : "")
         );
      return request.getId()
         + ":"
         + demand.getClass().getSimpleName()
         + ":"
         + request.getState()
         + quantity
         + ", parent="
         + (request.hasParent() ? request.getParent() : null)
         + ", children="
         + request.getChildren()
         + ", outputs="
         + request.getDeliveries();
   }

   private static boolean descendsFromCare(CookMenuCareGameTest.Scene s, IRequest<?> request) {
      Set<IToken<?>> seen = new HashSet<>();

      for (int depth = 0; request != null && depth < 16; depth++) {
         if (!seen.add(request.getId())) {
            return false;
         }

         if (s.roots.contains(request.getId())) {
            return true;
         }

         request = request.hasParent() ? s.colony.getRequestManager().getRequestForToken(request.getParent()) : null;
      }

      return false;
   }

   static Object context(CookMenuCareGameTest.Scene s) throws Exception {
      return method(EarlyCitizenCare.class, "context", EntityCitizen.class).invoke(null, s.actor);
   }

   static void forceHut(CookMenuCareGameTest.Scene s) {
      s.test
         .assertTrue(
            s.actor.getCitizenAI().checkTransition(new AITarget(s.actor.getCitizenAI().getState(), DiseaseState.GO_TO_HUT, 0)),
            "Stage the patient's native GO_TO_HUT before release"
         );
   }

   static void setting(CookMenuCareGameTest.Scene s, String key, String value) {
      s.test.assertTrue(ColonySettings.set(s.colony, ColonySettings.key(key), value, "GameTest", false) == null, "Cannot set Cook care option " + key);
   }

   static int count(IItemHandler bag, Item item) {
      int result = 0;

      for (int slot = 0; slot < bag.getSlots(); slot++) {
         if (bag.getStackInSlot(slot).is(item)) {
            result += bag.getStackInSlot(slot).getCount();
         }
      }

      return result;
   }

   static List<CompoundTag> inventory(CookMenuCareGameTest.Scene s, IItemHandler bag) {
      ArrayList<CompoundTag> result = new ArrayList<>();

      for (int slot = 0; slot < bag.getSlots(); slot++) {
         result.add((CompoundTag)bag.getStackInSlot(slot).saveOptional(s.level.registryAccess()));
      }

      return result;
   }

   static Map<Item, Integer> totals(CookMenuCareGameTest.Scene s) {
      HashMap<Item, Integer> totals = new HashMap<>();
      Set<BlockPos> seen = new HashSet<>();

      for (IBuilding hut : s.colony.getServerBuildingManager().getBuildings().values()) {
         Set<BlockPos> positions = new HashSet<>(hut.getContainers());
         positions.add(hut.getID());

         for (BlockPos at : positions) {
            if (seen.add(at) && s.level.getBlockEntity(at) instanceof TileEntityRack rack) {
               add(totals, rack.getInventory());
            }
         }
      }

      for (ICitizenData person : s.colony.getCitizenManager().getCitizens()) {
         add(totals, person.getInventory());
      }

      if (s.furnace != null) {
         for (int slot = 0; slot < 3; slot++) {
            ItemStack item = s.furnace.getItem(slot);
            if (!item.isEmpty()) {
               totals.merge(item.getItem(), item.getCount(), Integer::sum);
            }
         }
      }

      return totals;
   }

   private static void add(Map<Item, Integer> totals, IItemHandler bag) {
      for (int slot = 0; slot < bag.getSlots(); slot++) {
         ItemStack item = bag.getStackInSlot(slot);
         if (!item.isEmpty()) {
            totals.merge(item.getItem(), item.getCount(), Integer::sum);
         }
      }
   }

   static void clear(IItemHandlerModifiable bag) {
      for (int slot = 0; slot < bag.getSlots(); slot++) {
         bag.setStackInSlot(slot, ItemStack.EMPTY);
      }
   }

   static void stock(GameTestHelper test, IItemHandler bag, ItemStack item) {
      test.assertTrue(ItemHandlerHelper.insertItemStacked(bag, item, false).isEmpty(), "All declared finite Cook care inputs must fit");
   }

   private static IBuilding hut(GameTestHelper test, IColony colony, Block block, BlockPos at, String path) {
      return NativeStrategicGovernorGameTests.hut(test, colony, block, at, path, 1);
   }

   private static TileEntityRack rack(GameTestHelper test, IBuilding hut) {
      BlockPos min = hut.getID().offset(-5, -1, -5);
      BlockPos max = hut.getID().offset(5, 4, 5);
      hut.setCorners(min, max);
      ((AbstractTileEntityColonyBuilding)test.getLevel().getBlockEntity(hut.getID())).setSchematicCorners(min, max);
      BlockPos pos = hut.getID().north(2);
      test.getLevel().setBlockAndUpdate(pos, ModBlocks.blockRack.defaultBlockState());
      hut.registerBlockPosition(test.getLevel().getBlockState(pos), pos, test.getLevel());
      return (TileEntityRack)test.getLevel().getBlockEntity(pos);
   }

   private static ICitizenData staff(GameTestHelper test, IColony colony, IBuilding hut, BlockPos at) {
      WorkerBuildingModule workers = (WorkerBuildingModule)hut.getModule(WorkerBuildingModule.class);
      workers.setHiringMode(HiringMode.AUTO);
      NativeStrategicGovernorGameTests.staff(test, colony, hut, workers, at);
      ICitizenData person = workers.getFirstCitizen();
      AbstractEntityCitizen actor = (AbstractEntityCitizen)person.getEntity().orElseThrow();
      person.setIsChild(false);
      person.setPaused(true);
      person.setJustAte(true);
      person.setSaturation(35.0);
      actor.setNoAi(false);
      actor.setPersistenceRequired();
      actor.setOnGround(true);
      return person;
   }

   static Method method(String type, String name, Class<?>... parameters) throws Exception {
      return method(Class.forName(type), name, parameters);
   }

   static Method method(Class<?> type, String name, Class<?>... parameters) throws Exception {
      Method method = type.getDeclaredMethod(name, parameters);
      method.setAccessible(true);
      return method;
   }

   static RuntimeException failure(Throwable error) {
      if (error instanceof InvocationTargetException wrapped && wrapped.getCause() != null) {
         return failure(wrapped.getCause());
      } else {
         return error instanceof RuntimeException runtime ? runtime : new IllegalStateException(error);
      }
   }

   static final class Scene {
      final GameTestHelper test;
      final ServerLevel level;
      final Colony colony;
      final FakePlayer owner;
      IBuilding warehouse;
      BuildingCook cook;
      TileEntityRack source;
      TileEntityRack rack;
      FurnaceBlockEntity furnace;
      ICitizenData patient;
      ICitizenData courier;
      EntityCitizen actor;
      EntityCitizen carrier;
      IRequest<?> menu;
      JobCook job;
      JobDeliveryman courierJob;
      int initialPotatoes;
      int menuCount;
      int ticks;
      boolean route;
      boolean cargo;
      boolean arrival;
      boolean pickup;
      boolean menuSettled;
      long previousTick;
      long previousDay;
      Vec3 previousPatient;
      Vec3 previousCourier;
      double walked;
      double courierWalked;
      final Set<IToken<?>> roots = new HashSet<>();
      final Set<IToken<?>> replacementMenus = new HashSet<>();

      Scene(GameTestHelper test, Colony colony, FakePlayer owner) {
         this.test = test;
         this.level = test.getLevel();
         this.colony = colony;
         this.owner = owner;
      }
   }
}
