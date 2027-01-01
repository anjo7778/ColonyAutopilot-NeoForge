// GPL-3.0. This fixture is loaded only by the headless GameTest run.
package fixture;

import com.backwards.colonyautopilot.ColonySettings;
import com.backwards.colonyautopilot.DiningTeamStaffing;
import com.backwards.colonyautopilot.GrowthDirector;
import com.ldtteam.structurize.storage.StructurePacks;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.requestsystem.requestable.StackList;
import com.minecolonies.api.colony.requestsystem.requestable.deliveryman.Delivery;
import com.minecolonies.api.colony.requestsystem.token.IToken;
import com.minecolonies.api.tileentities.AbstractTileEntityColonyBuilding;
import com.minecolonies.api.util.InventoryUtils;
import com.minecolonies.core.colony.buildings.modules.BuildingModules;
import com.minecolonies.core.colony.buildings.modules.CourierAssignmentModule;
import com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingCook;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingTownHall;
import com.minecolonies.core.colony.jobs.JobCook;
import com.minecolonies.core.colony.jobs.JobDeliveryman;
import com.minecolonies.core.tileentities.TileEntityRack;
import com.minecolonies.api.entity.ai.statemachine.states.AIWorkerState;
import com.mojang.authlib.GameProfile;
import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.items.IItemHandler;
import org.slf4j.Logger;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@GameTestHolder("colonyautopilot_emergency")
@PrefixGameTestTemplate(false)
public final class NativeEmergencyRestaurantGameTests
{
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final String PACK = "Caledonia";
    private static final String MEALS = "Colony Autopilot emergency / meals / ";
    private static final int BREAD = 2;
    private static final int INITIAL_DINER_SATURATION = 2;
    private static final String SERVED_BREAD = "colonyautopilot:bread_physically_served";
    private static final int NON_MENU_STOCK = 12;
    private static final int STAGE_TIMEOUT = 3200;

    @GameTest(template = "colony", batch = "a3_dining_crew", timeoutTicks = 400)
    public static void sameHutCooksServeDistinctNativeDiners(final GameTestHelper test)
    {
        diningCrew(test, false);
    }

    @GameTest(template = "colony", batch = "a3_live_dining_crew", timeoutTicks = 2500)
    public static void activeCooksDeliverFiniteMealsAtOneDiningHall(final GameTestHelper test)
    {
        diningCrew(test, true);
    }

    private static void diningCrew(final GameTestHelper test, final boolean runNativeAI)
    {
        if (StructurePacks.getStructurePack(PACK) == null)
        {
            test.runAfterDelay(10, () -> diningCrew(test, runNativeAI));
            return;
        }
        final var level = test.getLevel();
        final var center = test.absolutePos(new BlockPos(7, 4, 7));
        final var manager = IColonyManager.getInstance();
        final var observer = FakePlayerFactory.get(level, new GameProfile(UUID.nameUUIDFromBytes(center.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8)),
          "DiningCrewFixture"));
        observer.setPos(center.getX() + 0.5, center.getY(), center.getZ() + 0.5);
        final var colony = manager.createColony(level, center, observer, "Disposable Dining Hall crew", PACK);
        test.assertTrue(colony != null, "Could not create the Dining Hall crew colony");
        final long startedAt = level.getGameTime();
        final long oldDayTime = level.getDayTime();
        boolean running = false;
        try
        {
            level.setDayTime(3000);
            setting(test, colony, "growth.enabled", "false");
            setting(test, colony, "growth.lightVillage", "false");
            setting(test, colony, "autoupgrade.enabled", "false");
            setting(test, colony, "providence.enabled", "false");
            setting(test, colony, "cooperation.enabled", "true");
            setting(test, colony, "cooperation.sameHutDiningTeams", "true");
            setting(test, colony, "production.adaptReservesToDemand", "true");
            for (final BlockPos floor : BlockPos.betweenClosed(center.offset(-6, -1, -5), center.offset(6, -1, 5)))
            {
                level.setBlockAndUpdate(floor, Blocks.STONE.defaultBlockState());
                level.setBlockAndUpdate(floor.above(), Blocks.AIR.defaultBlockState());
                level.setBlockAndUpdate(floor.above(2), Blocks.AIR.defaultBlockState());
            }
            final var kitchen = (BuildingCook) hut(test, colony, ModBlocks.blockHutCook, center, "fundamentals/cook");
            final BlockPos min = center.offset(-5, -1, -4);
            final BlockPos max = center.offset(5, 3, 4);
            kitchen.setCorners(min, max);
            final var tile = (AbstractTileEntityColonyBuilding) level.getBlockEntity(center);
            tile.setSchematicCorners(min, max);
            final BlockPos westChair = new BlockPos(-3, 0, 2);
            final BlockPos eastChair = new BlockPos(3, 0, 2);
            tile.setPositionedTags(Map.of(westChair, List.of("sit"), eastChair, List.of("sit")));
            level.setBlockAndUpdate(center.offset(westChair), Blocks.OAK_STAIRS.defaultBlockState());
            level.setBlockAndUpdate(center.offset(eastChair), Blocks.OAK_STAIRS.defaultBlockState());
            kitchen.setBuildingLevel(3);
            kitchen.onUpgradeComplete(null, 3);
            final BlockPos furnace = center.north(2);
            level.setBlockAndUpdate(furnace, Blocks.FURNACE.defaultBlockState());
            kitchen.registerBlockPosition(level.getBlockState(furnace), furnace, level);
            final var breadItem = new ItemStack(Items.BREAD);
            kitchen.getModule(BuildingModules.RESTAURANT_MENU).addMenuItem(breadItem);
            final var first = citizen(test, colony, kitchen, center.west(2));
            final var second = citizen(test, colony, kitchen, center.east(2));
            final var firstDiner = citizen(test, colony, null, center.west(3).south());
            final var secondDiner = citizen(test, colony, null, center.east(3).south());
            final var diners = List.of(firstDiner, secondDiner);
            final var cooks = List.of(first, second);
            for (final var cook : List.of(first, second))
            {
                cook.setJustAte(true);
                test.assertTrue(cook.getInventory().insertItem(0, breadItem.copy(), false).isEmpty(), "Could not supply one real meal per Cook");
            }
            for (final var diner : diners)
            {
                diner.setSaturation(INITIAL_DINER_SATURATION);
                diner.setWorking(false);
                diner.setJustAte(false);
                diner.getEntity().orElseThrow().setNoAi(true);
            }
            final var assigned = cooks.stream().map(cook -> diners.stream().filter(diner -> DiningTeamStaffing.serve(kitchen, cook, diner)).toList()).toList();
            test.assertTrue(assigned.stream().allMatch(each -> each.size() == 1) && !assigned.getFirst().equals(assigned.getLast()),
              "The Dining Hall did not divide the initial native diners between the two stocked workers");
            if (runNativeAI)
            {
                for (int i = 0; i < cooks.size(); i++)
                {
                    final var diner = assigned.get(i).getFirst().getEntity().orElseThrow();
                    cooks.get(i).getEntity().orElseThrow().setPos(diner.getX() + 0.6, diner.getY(), diner.getZ());
                }
                test.runAfterDelay(2, () -> awaitDining(test, colony, observer, kitchen, cooks, diners, startedAt, oldDayTime));
                running = true;
                return;
            }
            for (int i = 0; i < cooks.size(); i++) { serveMeal(test, cooks.get(i), assigned.get(i).getFirst()); }
            checkDiningConservation(test, kitchen, cooks, diners);
            test.succeed();
        }
        finally
        {
            if (!running) { cleanup(test, colony, startedAt, oldDayTime); }
        }
    }

    private static void awaitDining(final GameTestHelper test, final IColony colony, final ServerPlayer observer,
      final BuildingCook kitchen, final List<ICitizenData> cooks, final List<ICitizenData> diners, final long startedAt, final long oldDayTime)
    {
        boolean finished = true;
        try
        {
            colony.getPackageManager().getCloseSubscribers().add(observer);
            final var stats = kitchen.getModule(BuildingModules.STATS_MODULE).getBuildingStatisticsManager();
            final int served = stats.getStatTotal(SERVED_BREAD);
            // Native hunger ticks can consume the received bread between polls, even with navigation disabled.
            if (served == BREAD && cooks.stream().allMatch(cook -> bread(cook.getInventory()) == 0)
                  && diners.stream().allMatch(diner -> bread(diner.getInventory()) == 1
                    || bread(diner.getInventory()) == 0 && diner.getSaturation() > INITIAL_DINER_SATURATION))
            {
                test.succeed();
                return;
            }
            test.assertTrue(test.getLevel().getGameTime() - startedAt < 1_800, "Native Dining Hall stalled. Cook stock "
              + cooks.stream().map(cook -> bread(cook.getInventory())).toList() + ", diners "
              + diners.stream().map(diner -> bread(diner.getInventory())).toList() + ", diner saturation "
              + diners.stream().map(ICitizenData::getSaturation).toList() + ", delivered bread " + served);
            test.runAfterDelay(5, () -> awaitDining(test, colony, observer, kitchen, cooks, diners, startedAt, oldDayTime));
            finished = false;
        }
        finally
        {
            if (finished) { cleanup(test, colony, startedAt, oldDayTime); }
        }
    }

    private static void checkDiningConservation(final GameTestHelper test, final BuildingCook kitchen,
      final List<ICitizenData> cooks, final List<ICitizenData> diners)
    {
        test.assertTrue(diners.stream().allMatch(diner -> bread(diner.getInventory()) == 1)
          && cooks.stream().allMatch(cook -> bread(cook.getInventory()) == 0), "The native Cooks did not transfer their two exact finite meals");
        final var stats = kitchen.getModule(BuildingModules.STATS_MODULE).getBuildingStatisticsManager();
        test.assertTrue(stats.getStatTotal(SERVED_BREAD) == BREAD,
          "The reserve forecast counted native requested portions in place of physically transferred portions");
    }

    private static void serveMeal(final GameTestHelper test, final ICitizenData cook, final ICitizenData diner)
    {
        try
        {
            final var person = diner.getEntity().orElseThrow();
            final var entity = cook.getEntity().orElseThrow();
            entity.setPos(person.getX() + 0.6, person.getY(), person.getZ());
            final var job = (JobCook) cook.getJob();
            job.createAI();
            final var ai = job.getWorkerAI();
            final var search = ai.getClass().getDeclaredMethod("checkForImportantJobs");
            search.setAccessible(true);
            test.assertTrue(search.invoke(ai) == AIWorkerState.COOK_SERVE_FOOD_TO_CITIZEN, "Native Cook did not queue their eligible diner");
            final var serve = ai.getClass().getDeclaredMethod("serveFoodToCitizen");
            serve.setAccessible(true);
            for (int i = 0; i < 8 && bread(diner.getInventory()) == 0; i++) { serve.invoke(ai); }
            test.assertTrue(bread(diner.getInventory()) == 1, "Native Cook did not hand over their one supplied meal");
        }
        catch (final ReflectiveOperationException failure)
        {
            throw new IllegalStateException("Could not exercise the native Cook's serving action", failure);
        }
    }

    @GameTest(template = "colony", batch = "a3_service_continuity", timeoutTicks = 400)
    public static void holdsRestaurantUpgradeUntilAlternateServiceIsStockedAndReachable(final GameTestHelper test)
    {
        if (StructurePacks.getStructurePack(PACK) == null)
        {
            test.runAfterDelay(10, () -> holdsRestaurantUpgradeUntilAlternateServiceIsStockedAndReachable(test));
            return;
        }
        final var level = test.getLevel();
        final var center = test.absolutePos(new BlockPos(7, 7, 7));
        final var manager = IColonyManager.getInstance();
        final var owner = FakePlayerFactory.get(level, new GameProfile(UUID.fromString("af41992a-f950-4ce3-95ae-0633dc11b01d"), "MealCoverFixture"));
        owner.setPos(center.getX() + 0.5, center.getY(), center.getZ() + 0.5);
        final var colony = manager.createColony(level, center, owner, "Disposable service continuity", PACK);
        test.assertTrue(colony != null, "Could not create the disposable continuity colony");
        try
        {
            setting(test, colony, "production.serviceContinuity", "true");
            for (final BlockPos floor : BlockPos.betweenClosed(center.offset(-9, -1, -4), center.offset(9, -1, 4)))
            {
                level.setBlockAndUpdate(floor, Blocks.STONE.defaultBlockState());
                level.setBlockAndUpdate(floor.above(), Blocks.AIR.defaultBlockState());
                level.setBlockAndUpdate(floor.above(2), Blocks.AIR.defaultBlockState());
            }
            final var first = (BuildingCook) hut(test, colony, ModBlocks.blockHutCook, center.west(5), "fundamentals/cook");
            rack(test, first);
            citizen(test, colony, first, first.getID().south());
            first.getModule(BuildingModules.RESTAURANT_MENU).addMenuItem(new ItemStack(Items.BREAD));
            test.assertTrue(serviceHold(colony, first) != null, "The only staffed Restaurant was released for an upgrade");

            final var second = (BuildingCook) hut(test, colony, ModBlocks.blockHutCook, center.east(5), "fundamentals/cook");
            final var supply = rack(test, second);
            final var cook = citizen(test, colony, second, second.getID().south());
            second.getModule(BuildingModules.RESTAURANT_MENU).addMenuItem(new ItemStack(Items.BREAD));
            test.assertTrue(supply.insertItem(0, new ItemStack(Items.BAKED_POTATO, 4), false).isEmpty(), "Could not stock the alternate Restaurant");
            test.assertTrue(serviceHold(colony, first) != null, "The alternate Restaurant passed without one permitted meal");
            test.assertTrue(supply.insertItem(1, new ItemStack(Items.BREAD, 4), false).isEmpty(), "Could not stock the configured meal");
            test.assertTrue(serviceHold(colony, first) == null, "The walkable, staffed and stocked alternate service did not release the upgrade");

            for (final var side : net.minecraft.core.Direction.Plane.HORIZONTAL)
            {
                final BlockPos entrance = second.getID().relative(side);
                level.setBlockAndUpdate(entrance, Blocks.STONE.defaultBlockState());
                level.setBlockAndUpdate(entrance.above(), Blocks.STONE.defaultBlockState());
            }
            test.assertTrue(serviceHold(colony, first) != null, "The service policy accepted a blocked route");
            setting(test, colony, "production.serviceContinuity", "false");
            test.assertTrue(serviceHold(colony, first) == null && bread(supply) == 4 && cook.getWorkBuilding() == second,
              "Checking or disabling the policy changed a native worker or prepared meals");
            test.succeed();
        }
        finally
        {
            manager.deleteColonyByWorld(colony.getID(), false, level);
        }
    }

    static String serviceHold(final IColony colony, final IBuilding building)
    {
        try
        {
            final var hold = Class.forName("com.backwards.colonyautopilot.ServiceContinuity")
              .getDeclaredMethod("upgradeHold", IColony.class, IBuilding.class);
            hold.setAccessible(true);
            return (String) hold.invoke(null, colony, building);
        }
        catch (final ReflectiveOperationException failure)
        {
            throw new IllegalStateException("Could not verify native service continuity", failure);
        }
    }

    @GameTest(template = "colony", batch = "native_emergency_restaurant", timeoutTicks = 6500)
    public static void courierDeliversMenuFoodAndHungryCitizenEatsIt(final GameTestHelper test)
    {
        if (StructurePacks.getStructurePack(PACK) == null)
        {
            test.runAfterDelay(10, () -> courierDeliversMenuFoodAndHungryCitizenEatsIt(test));
            return;
        }
        final var level = test.getLevel();
        final var center = test.absolutePos(new BlockPos(7, 1, 7));
        final var manager = IColonyManager.getInstance();
        final var player = FakePlayerFactory.get(level, new GameProfile(UUID.fromString("af41992a-f950-4ce3-95ae-0633dc11b01c"), "RestaurantFixture"));
        player.setPos(center.getX() + 0.5, center.getY(), center.getZ() + 0.5);
        final var colony = manager.createColony(level, center, player, "Disposable Restaurant delivery", PACK);
        test.assertTrue(colony != null, "Could not create disposable food service colony");
        final long startedAt = level.getGameTime();
        final long oldDayTime = level.getDayTime();
        boolean started = false;
        try
        {
            level.setDayTime(3000);
            setting(test, colony, "growth.enabled", "false");
            setting(test, colony, "growth.buildPaths", "false");
            setting(test, colony, "growth.lightVillage", "false");
            setting(test, colony, "autoupgrade.enabled", "false");
            setting(test, colony, "research.autoResearch", "false");
            setting(test, colony, "production.enabled", "false");
            setting(test, colony, "economy.progressionMode", "false");
            setting(test, colony, "providence.enabled", "false");
            setting(test, colony, "workshops.warehouseStock", "false");
            setting(test, colony, "tweaks.villageGolem", "false");
            setting(test, colony, "planning.emergencyManagement", "true");
            setting(test, colony, "planning.emergencyConfirmTicks", "100");
            for (final BlockPos floor : BlockPos.betweenClosed(center.offset(-7, -1, -6), center.offset(7, -1, 6)))
            {
                level.setBlockAndUpdate(floor, Blocks.STONE.defaultBlockState());
                level.setBlockAndUpdate(floor.above(), Blocks.AIR.defaultBlockState());
                level.setBlockAndUpdate(floor.above(2), Blocks.AIR.defaultBlockState());
                level.setBlockAndUpdate(floor.above(3), Blocks.AIR.defaultBlockState());
            }
            hut(test, colony, ModBlocks.blockHutTownHall, center, "fundamentals/townhall");
            final var moveIn = colony.getSettings().getSetting(BuildingTownHall.MOVE_IN);
            if (moveIn.getValue())
            {
                moveIn.trigger();
            }
            final var warehouse = hut(test, colony, ModBlocks.blockHutWareHouse, center.west(5), "craftsmanship/storage/warehouse");
            final var courierHut = hut(test, colony, ModBlocks.blockHutDeliveryman, center.west(2).south(3), "craftsmanship/storage/deliveryman");
            final var kitchen = (BuildingCook) hut(test, colony, ModBlocks.blockHutCook, center.east(5), "fundamentals/cook");
            final var kitchenTile = (AbstractTileEntityColonyBuilding) level.getBlockEntity(kitchen.getID());
            final var min = kitchen.getID().offset(-2, -1, -3);
            final var max = kitchen.getID().offset(2, 3, 3);
            kitchenTile.setSchematicCorners(min, max);
            kitchen.setCorners(min, max);
            final BlockPos chair = new BlockPos(1, 0, 2);
            kitchenTile.setPositionedTags(Map.of(chair, List.of("sit")));
            level.setBlockAndUpdate(kitchen.getID().offset(chair), Blocks.OAK_STAIRS.defaultBlockState());

            final IItemHandler warehouseRack = rack(test, warehouse);
            final IItemHandler kitchenRack = rack(test, kitchen);
            final var courier = citizen(test, colony, courierHut, courierHut.getID().west());
            final var cook = citizen(test, colony, kitchen, kitchen.getID().west());
            // Workers should deliver and serve these meals without consuming the two test portions themselves.
            courier.setSaturation(ICitizenData.MAX_SATURATION);
            cook.setSaturation(ICitizenData.MAX_SATURATION);
            courier.setJustAte(true);
            cook.setJustAte(true);
            test.assertTrue(warehouse.getModule(CourierAssignmentModule.class).assignCitizen(courier)
                && courier.getJob() instanceof JobDeliveryman && cook.getJob() instanceof JobCook,
              "Could not staff the Restaurant and assign the real Courier to its Warehouse");
            final var diner = citizen(test, colony, null, kitchen.getID().west().south());
            final var second = citizen(test, colony, null, center.south(5));
            test.assertTrue(!diner.getCitizenFoodHandler().getLastEatenFoods().contains(Items.BREAD),
              "Native diner already had bread in its food history before the delivery");
            // Stage a shortage, then let the live diner AI run once the meal is physically delivered.
            for (final var patient : List.of(diner, second))
            {
                patient.setSaturation(2);
                patient.setJustAte(true);
                patient.getEntity().orElseThrow().setNoAi(true);
            }
            test.assertTrue(warehouseRack.insertItem(0, new ItemStack(Items.BREAD, BREAD), false).isEmpty()
                && warehouseRack.insertItem(1, new ItemStack(Items.BAKED_POTATO, NON_MENU_STOCK), false).isEmpty(),
              "Could not stock the two real meals and the competing off-menu food");
            test.runAfterDelay(5, new RestaurantRun(test, colony, player, kitchen, warehouseRack, kitchenRack,
              courier, cook, diner, second, startedAt, oldDayTime)::observe);
            started = true;
        }
        finally
        {
            if (!started)
            {
                cleanup(test, colony, startedAt, oldDayTime);
            }
        }
    }

    private static final class RestaurantRun
    {
        private final GameTestHelper test;
        private final IColony colony;
        private final ServerPlayer observer;
        private final BuildingCook kitchen;
        private final IItemHandler warehouse;
        private final IItemHandler restaurant;
        private final ICitizenData courier;
        private final ICitizenData cook;
        private final ICitizenData diner;
        private final ICitizenData otherHungryCitizen;
        private final long startedAt;
        private final long oldDayTime;
        private IToken<?> request;
        private boolean menuReady;
        private boolean carried;
        private long deliveredAt = -1;
        private boolean sawRackWithdrawal;
        private double peakDinerSaturation;

        private RestaurantRun(final GameTestHelper test, final IColony colony, final ServerPlayer observer, final BuildingCook kitchen,
          final IItemHandler warehouse, final IItemHandler restaurant, final ICitizenData courier, final ICitizenData cook,
          final ICitizenData diner, final ICitizenData otherHungryCitizen, final long startedAt, final long oldDayTime)
        {
            this.test = test;
            this.colony = colony;
            this.observer = observer;
            this.kitchen = kitchen;
            this.warehouse = warehouse;
            this.restaurant = restaurant;
            this.courier = courier;
            this.cook = cook;
            this.diner = diner;
            this.otherHungryCitizen = otherHungryCitizen;
            this.startedAt = startedAt;
            this.oldDayTime = oldDayTime;
        }

        private void observe()
        {
            boolean finished = true;
            try
            {
                final var status = GrowthDirector.planningStatus(colony);
                if (!menuReady && status.stream().anyMatch(line -> line.contains("needs a compatible item on its menu")))
                {
                    test.assertTrue(bread(warehouse) == BREAD && bread(restaurant) == 0,
                      "Emergency food must leave stock untouched when the Restaurant has no menu");
                    kitchen.getModule(BuildingModules.RESTAURANT_MENU).addMenuItem(new ItemStack(Items.BREAD));
                    menuReady = true;
                }
                final var requests = colony.getRequestManager();
                final var orders = kitchen.getOpenRequestsByRequestableType().values().stream().flatMap(Collection::stream)
                  .distinct().map(requests::getRequestForToken).filter(order -> order != null && order.getRequest() instanceof StackList supplies
                    && supplies.getDescription().startsWith(MEALS)).toList();
                test.assertTrue(orders.size() <= 1, "Recurring reviews duplicated the Restaurant emergency request");
                if (!orders.isEmpty())
                {
                    final var order = orders.getFirst();
                    if (request == null)
                    {
                        test.assertTrue(menuReady && ((StackList) order.getRequest()).matches(new ItemStack(Items.BREAD))
                            && ((StackList) order.getRequest()).getCount() == BREAD,
                          "Expected two configured bread items after an empty-menu hold. Menu staged=" + menuReady + ", request=" + order.getRequest());
                        test.assertTrue(order.getChildren().stream().map(requests::getRequestForToken).anyMatch(child -> child != null
                            && child.getRequest() instanceof Delivery route && route.getTarget().getInDimensionLocation().equals(kitchen.getID())
                            && route.getStack().is(Items.BREAD) && route.getStack().getCount() == BREAD),
                          "The native request had no Courier delivery of the requested bread to the Restaurant");
                        request = order.getId();
                        LOGGER.info("[RESTAURANT FIXTURE] Emergency request {} queued two configured meals from the Warehouse", request.toString());
                    }
                    else
                    {
                        test.assertTrue(request.equals(order.getId()), "Review replaced the outstanding native Restaurant request");
                    }
                }
                if (request != null)
                {
                    // No connected client. Keep the native colony's ordinary active work schedule available to workers.
                    colony.getPackageManager().getCloseSubscribers().add(observer);
                    carried |= bread(courier.getInventory()) == BREAD;
                    if (deliveredAt < 0 && bread(warehouse) == 0 && bread(restaurant) == BREAD)
                    {
                        deliveredAt = test.getLevel().getGameTime();
                        // Begin the native hunger check just inside the walkable Restaurant, after physical delivery.
                        // Prior GameTest terrain could leave the diner a few blocks past its native room boundary.
                        final var entrance = kitchen.getID().south();
                        test.assertTrue(kitchen.isInBuilding(entrance) && test.getLevel().isEmptyBlock(entrance)
                            && test.getLevel().isEmptyBlock(entrance.above()),
                          "The disposable Restaurant has no clear interior entry point");
                        final var entity = diner.getEntity().orElseThrow();
                        otherHungryCitizen.setSaturation(ICitizenData.MAX_SATURATION);
                        otherHungryCitizen.setJustAte(true);
                        diner.setWorking(false);
                        diner.setJustAte(false);
                        entity.setPos(entrance.getX() + 0.5, entrance.getY(), entrance.getZ() + 0.5);
                        entity.setNoAi(false);
                        LOGGER.info("[RESTAURANT FIXTURE] Native Courier delivered two meals to the Restaurant rack. "
                          + "Released the intended diner with the Cook still active.");
                    }
                }
                if (deliveredAt >= 0)
                {
                    peakDinerSaturation = Math.max(peakDinerSaturation, diner.getSaturation());
                    if (!sawRackWithdrawal && bread(restaurant) < BREAD)
                    {
                        sawRackWithdrawal = true;
                        LOGGER.info("[RESTAURANT FIXTURE] First rack withdrawal, {} ticks after delivery, rack={}: {}",
                          test.getLevel().getGameTime() - deliveredAt, bread(restaurant), foodTrace());
                    }
                }
                if (diner.getSaturation() > 2 && diner.getCitizenFoodHandler().getLastEatenFoods().contains(Items.BREAD))
                {
                    test.assertTrue(carried && deliveredAt >= 0, "The diner ate before the native Courier completed the delivery");
                    test.assertTrue(bread(restaurant) + bread(courier.getInventory()) + bread(cook.getInventory()) + bread(diner.getInventory())
                        + bread(otherHungryCitizen.getInventory()) < BREAD,
                      "The diner improved without consuming a supplied meal");
                    test.assertTrue(InventoryUtils.getItemCountInItemHandler(warehouse, Items.BAKED_POTATO) == NON_MENU_STOCK,
                      "The native emergency order moved off-menu stock");
                    LOGGER.info("[RESTAURANT FIXTURE] PASS: native Courier carried and delivered two menu meals, and the intended diner "
                      + "ate delivered bread through native hunger AI (saturation {})", diner.getSaturation());
                    test.succeed();
                    return;
                }
                final long stageStartedAt = deliveredAt >= 0 ? deliveredAt : startedAt;
                test.assertTrue(test.getLevel().getGameTime() - stageStartedAt < STAGE_TIMEOUT,
                  "Restaurant workflow timed out: menu=" + menuReady + ", request=" + request + ", carried=" + carried
                    + ", delivered=" + (deliveredAt >= 0) + ", Cook=" + job(cook) + ", Courier=" + job(courier)
                    + ", diner=" + position(diner) + ", Restaurant rack=" + bread(restaurant) + ", Warehouse rack=" + bread(warehouse)
                    + ", peak diner saturation after delivery=" + peakDinerSaturation + ", " + foodTrace()
                    + ", Restaurant=" + kitchen.getID().toShortString());
                test.runAfterDelay(2, this::observe);
                finished = false;
            }
            finally
            {
                if (finished)
                {
                    cleanup(test, colony, startedAt, oldDayTime);
                }
            }
        }

        private String foodTrace()
        {
            return "diner " + food(diner) + ", Cook " + food(cook) + ", Courier " + food(courier)
              + ", other citizen " + food(otherHungryCitizen);
        }

        private static String food(final ICitizenData citizen)
        {
            return "[saturation=" + citizen.getSaturation() + ", bread=" + bread(citizen.getInventory())
              + ", food history=" + citizen.getCitizenFoodHandler().getLastEatenFoods() + "]";
        }

        private static String job(final ICitizenData worker)
        {
            final var job = worker.getJob();
            return String.valueOf(job instanceof JobCook cookJob ? cookJob.getWorkerAI().getState()
              : job instanceof JobDeliveryman courierJob ? courierJob.getWorkerAI().getState() : null) + " at " + position(worker);
        }

        private static String position(final ICitizenData person)
        {
            return person.getEntity().map(entity -> entity.blockPosition().toShortString()).orElse("unloaded");
        }
    }

    private static int bread(final IItemHandler inventory)
    {
        return InventoryUtils.getItemCountInItemHandler(inventory, Items.BREAD);
    }

    private static void cleanup(final GameTestHelper test, final IColony colony, final long gameTime, final long dayTime)
    {
        final var level = test.getLevel();
        level.setDayTime(dayTime + level.getGameTime() - gameTime);
        IColonyManager.getInstance().deleteColonyByWorld(colony.getID(), false, level);
    }

    private static IBuilding hut(final GameTestHelper test, final IColony colony, final Block block, final BlockPos pos, final String path)
    {
        final var world = test.getLevel();
        world.setBlockAndUpdate(pos, block.defaultBlockState());
        final var tile = (AbstractTileEntityColonyBuilding) world.getBlockEntity(pos);
        tile.setStructurePack(StructurePacks.getStructurePack(PACK));
        tile.setBlueprintPath(path + "1.blueprint");
        final var building = colony.getServerBuildingManager().addNewBuilding(tile, world);
        test.assertTrue(building != null, "Could not register the native " + path);
        building.setBuildingLevel(1);
        building.onUpgradeComplete(null, 1);
        return building;
    }

    private static IItemHandler rack(final GameTestHelper test, final IBuilding hut)
    {
        final var world = test.getLevel();
        final var at = hut.getID().north(2);
        world.setBlockAndUpdate(at, ModBlocks.blockRack.defaultBlockState());
        hut.registerBlockPosition(world.getBlockState(at), at, world);
        return ((TileEntityRack) world.getBlockEntity(at)).getInventory();
    }

    private static ICitizenData citizen(final GameTestHelper test, final IColony colony, final IBuilding hut, final BlockPos spawn)
    {
        final var citizen = colony.getCitizenManager().createAndRegisterCivilianData();
        colony.getCitizenManager().spawnOrCreateCivilian(citizen, test.getLevel(), List.of(spawn), true);
        citizen.setSaturation(35);
        test.assertTrue(citizen.getEntity().isPresent(), "Could not spawn a native citizen");
        if (hut != null)
        {
            test.assertTrue(hut.getModule(WorkerBuildingModule.class).assignCitizen(citizen), "Could not staff a native service hut");
        }
        return citizen;
    }

    private static void setting(final GameTestHelper test, final IColony colony, final String path, final String value)
    {
        test.assertTrue(ColonySettings.set(colony, ColonySettings.key(path), value, "GameTest", false) == null, "Could not set " + path);
    }
}
