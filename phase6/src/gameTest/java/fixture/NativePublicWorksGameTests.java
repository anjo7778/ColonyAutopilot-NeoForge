// GPL-3.0. This class is loaded only by the headless GameTest run.
package fixture;

import com.backwards.colonyautopilot.ColonySettings;
import com.ldtteam.structurize.api.RotationMirror;
import com.ldtteam.structurize.blueprints.v1.Blueprint;
import com.ldtteam.structurize.storage.StructurePacks;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.workorders.WorkOrderType;
import com.minecolonies.api.tileentities.AbstractTileEntityColonyBuilding;
import com.minecolonies.api.util.BlockPosUtil;
import com.minecolonies.core.colony.Colony;
import com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingBuilder;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingMiner;
import com.minecolonies.core.colony.workorders.WorkOrderDecoration;
import com.minecolonies.core.tileentities.TileEntityDecorationController;
import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LadderBlock;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@GameTestHolder("colonyautopilot_gametest")
@PrefixGameTestTemplate(false)
public final class NativePublicWorksGameTests
{
    private static final String PACK = "Caledonia";
    private static final String ROAD = "infrastructure/roads/cross1.blueprint";
    private static final String SHORT_ROAD = "infrastructure/roads/plug_b1.blueprint";
    private static final String BRIDGE = "infrastructure/bridge/straight1.blueprint";
    private static final String CORRIDOR = "infrastructure/connectors/stonelower.blueprint";

    @GameTest(template = "colony", batch = "colony_public_works", timeoutTicks = 1200)
    public static void approvedRoadUsesOneNativeWorkOrderAndRejectsAnOccupiedPlot(final GameTestHelper test)
    {
        if (StructurePacks.getStructurePack(PACK) == null)
        {
            test.runAfterDelay(10, () -> approvedRoadUsesOneNativeWorkOrderAndRejectsAnOccupiedPlot(test));
            return;
        }
        final var road = StructurePacks.getBlueprintFuture(PACK, ROAD, test.getLevel().registryAccess());
        test.startSequence().thenWaitUntil(() -> test.assertTrue(road.getNow(null) != null, "Waiting for the installed road blueprint"))
            .thenExecute(() -> runApprovedRoadFixture(test));
    }

    private static void runApprovedRoadFixture(final GameTestHelper test)
    {
        final var level = test.getLevel();
        final BlockPos center = test.absolutePos(new BlockPos(3, 12, 3));
        final BlockPos occupied = center.east(28);
        final BlockPos open = center.west(29);
        final BlockPos protectedSite = center.south(30);
        final var manager = IColonyManager.getInstance();
        final var owner = FakePlayerFactory.get(level, new GameProfile(UUID.fromString("ab07706f-944c-49df-9150-007537b7ba76"), "RoadFixture"));
        owner.setPos(center.getX() + 0.5, center.getY(), center.getZ() + 0.5);
        final var colony = manager.createColony(level, center, owner, "Headless Public Works", PACK);
        test.assertTrue(colony != null, "Could not create a native public works colony");
        hut(test, colony, ModBlocks.blockHutTownHall, center, "fundamentals/townhall", 2);
        final IBuilding builder = hut(test, colony, ModBlocks.blockHutBuilder, center.north(13), "fundamentals/builder", 2);
        final var worker = colony.getCitizenManager().createAndRegisterCivilianData();
        colony.getCitizenManager().spawnOrCreateCivilian(worker, level, List.of(builder.getID().south()), true);
        test.assertTrue(builder.getModule(WorkerBuildingModule.class).assignCitizen(worker), "Could not assign an actual Builder");
        setting(test, colony, "growth.enabled", false);
        setting(test, colony, "growth.buildPaths", false);
        setting(test, colony, "autoupgrade.enabled", false);
        setting(test, colony, "cooperation.enabled", true);
        setting(test, colony, "cooperation.publicWorks", true);
        setGround(test, occupied);
        setGround(test, open);
        setGround(test, protectedSite);
        protectPlot(test, colony, protectedSite);
        level.setBlockAndUpdate(occupied, Blocks.CHEST.defaultBlockState());
        approve(test, occupied);
        withRoadFixture(test, colony, () -> {}, 40, () -> {
            test.assertTrue(colony.getWorkManager().getWorkOrdersOfType(WorkOrderDecoration.class).isEmpty()
              && level.getBlockState(occupied).is(Blocks.CHEST), "An occupied road plot was changed or queued");
            approve(test, protectedSite);
        });
        withRoadFixture(test, colony, () -> {}, 85, () -> {
            test.assertTrue(colony.getWorkManager().getWorkOrdersOfType(WorkOrderDecoration.class).isEmpty(),
              "Approval created an order inside a protected zone");
            approve(test, open);
        });
        final int[] originalId = {0};
        withRoadFixture(test, colony, () -> {}, 145, () -> {
            final var orders = colony.getWorkManager().getWorkOrdersOfType(WorkOrderDecoration.class);
            test.assertTrue(orders.size() == 1, "The approved intersection did not create exactly one MineColonies work order");
            final var order = orders.getFirst();
            test.assertTrue(order.getLocation().equals(open) && order.getWorkOrderType() == WorkOrderType.BUILD && order.canBuild(builder)
              && ROAD.equals(order.getStructurePath()), "The work order does not point to the approved style-pack intersection");
            test.assertTrue(level.getBlockState(open).isAir(), "Approval directly placed the road controller");
            originalId[0] = order.getID();
            approve(test, open);
        });
        withRoadFixture(test, colony, () -> {}, 190, () -> {
            test.assertTrue(colony.getWorkManager().getWorkOrdersOfType(WorkOrderDecoration.class).size() == 1,
              "Repeated approval duplicated or cancelled a native road work order");
            colony.getWorkManager().removeWorkOrder(originalId[0]);
            approve(test, open);
        });
        test.runAfterDelay(250, () -> {
            try
            {
                final var orders = colony.getWorkManager().getWorkOrdersOfType(WorkOrderDecoration.class);
                test.assertTrue(orders.size() == 1 && orders.getFirst().getID() != originalId[0],
                  "Cancelling a road before work began did not release the approved plot for a single fresh native order");
                test.succeed();
            }
            finally
            {
                manager.deleteColonyByWorld(colony.getID(), false, level);
            }
        });
    }

    private static void approve(final GameTestHelper test, final BlockPos pos)
    {
        approve(test, ROAD, pos, 1);
    }

    private static void approve(final GameTestHelper test, final String path, final BlockPos at, final int rotation)
    {
        publicWorks(test, "approve \"" + path + "\" " + coords(at) + " " + rotation);
    }

    private static void publicWorks(final GameTestHelper test, final String args)
    {
        final var server = test.getLevel().getServer();
        server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), "colonyautopilot publicworks " + args);
    }

    private static String coords(final BlockPos at)
    {
        return at.getX() + " " + at.getY() + " " + at.getZ();
    }

    @GameTest(template = "colony", batch = "colony_public_works_bridge", timeoutTicks = 400)
    public static void approvedNativeBridgeRequiresTwoDryBanks(final GameTestHelper test)
    {
        final String pack = "Urban Savanna";
        if (StructurePacks.getStructurePack(pack) == null || StructurePacks.getStructurePack(PACK) == null)
        {
            test.runAfterDelay(10, () -> approvedNativeBridgeRequiresTwoDryBanks(test));
            return;
        }
        final IColony colony = maintenanceColony(test, "Public Works Bridge", "45dc0106-fec4-4ff7-a8d9-66f1d2d1882f");
        final BlockPos anchor = colony.getCenter().east(25).south(10);
        final var level = test.getLevel();
        colony.setStructurePack(pack);
        final BlockPos start = anchor.offset(-1, -1, -2);
        final var design = StructurePacks.getBlueprintFuture(pack, BRIDGE, true, level.registryAccess());
        for (final BlockPos at : BlockPos.betweenClosed(start.offset(-1, -2, -1), start.offset(3, -2, 4)))
        {
            level.setBlockAndUpdate(at, Blocks.STONE.defaultBlockState());
        }
        for (final BlockPos at : BlockPos.betweenClosed(start.offset(0, -1, 0), start.offset(2, -1, 3)))
        {
            level.setBlockAndUpdate(at, at.getX() == start.getX() || at.getX() == start.getX() + 2
              ? Blocks.STONE.defaultBlockState() : Blocks.AIR.defaultBlockState());
        }
        level.setBlockAndUpdate(start.offset(-1, 0, 1), Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(start.offset(3, 0, 1), Blocks.STONE.defaultBlockState());
        approve(test, BRIDGE, anchor, 0);
        test.runAfterDelay(20, () -> {
            test.assertTrue(decorationOrders(colony).isEmpty(), "Bridge approval ignored its opt-in switch");
            setting(test, colony, "cooperation.publicWorksBridges", true);
            level.setBlockAndUpdate(start.offset(1, -1, 1), Blocks.WATER.defaultBlockState());
            approve(test, BRIDGE, anchor, 0);
        });
        test.runAfterDelay(85, () -> {
            test.assertTrue(decorationOrders(colony).isEmpty(), "Bridge approval accepted a flooded gap");
            final var bridge = design.getNow(null);
            test.assertTrue(bridge != null, "The pinned dry bridge design did not load");
            final var min = anchor.subtract(bridge.getPrimaryBlockOffset());
            final var max = min.offset(bridge.getSizeX() - 1, bridge.getSizeY() - 1, bridge.getSizeZ() - 1);
            for (final BlockPos at : BlockPos.betweenClosed(min, max))
            {
                // Test both rules independently: the successful control starts with an empty construction volume.
                level.setBlock(at, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
            }
            for (final BlockPos at : BlockPos.betweenClosed(min.offset(-1, -2, -1), max.offset(1, 0, 1)))
            {
                if (!level.getFluidState(at).isEmpty())
                {
                    level.setBlock(at, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
                }
            }
            approve(test, BRIDGE, anchor, 0);
        });
        test.runAfterDelay(145, () -> {
            try
            {
                final var orders = decorationOrders(colony);
                test.assertTrue(orders.size() == 1 && orders.getFirst().getWorkOrderType() == WorkOrderType.BUILD
                  && orders.getFirst().getStructurePath().equals(BRIDGE), "The approved style-pack bridge did not get one native Builder order");
                test.assertTrue(level.isEmptyBlock(anchor) && level.isEmptyBlock(start.offset(1, -1, 1)),
                  "Approval changed the bridge gap or placed its controller directly");
                test.succeed();
            }
            finally
            {
                IColonyManager.getInstance().deleteColonyByWorld(colony.getID(), false, level);
            }
        });
    }

    @GameTest(template = "colony", batch = "colony_water_bridge", timeoutTicks = 430)
    public static void wetBridgeRequiresOptInAndEntirelyDryNativeWorkVolume(final GameTestHelper test)
    {
        final String pack = "Urban Savanna";
        if (StructurePacks.getStructurePack(pack) == null || StructurePacks.getStructurePack(PACK) == null)
        {
            test.runAfterDelay(10, () -> wetBridgeRequiresOptInAndEntirelyDryNativeWorkVolume(test));
            return;
        }
        final IColony colony = maintenanceColony(test, "Above-water bridge", "0f60e4d0-1462-4991-a3db-b5c835205cb3");
        final var level = test.getLevel();
        final var design = StructurePacks.getBlueprintFuture(pack, BRIDGE, true, level.registryAccess());
        final BlockPos anchor = colony.getCenter().east(25).south(10);
        final BlockPos start = anchor.offset(-1, -1, -2);
        final BlockPos water = start.offset(1, -1, 1);
        final BlockPos inWorkVolume = water.above();
        colony.setStructurePack(pack);
        setting(test, colony, "cooperation.publicWorksBridges", true);
        setting(test, colony, "cooperation.publicWorksWaterBridges", false);
        for (final BlockPos floor : BlockPos.betweenClosed(start.offset(-1, -2, -1), start.offset(3, -2, 4)))
        {
            level.setBlockAndUpdate(floor, Blocks.STONE.defaultBlockState());
        }
        for (final BlockPos at : BlockPos.betweenClosed(start.offset(0, -1, 0), start.offset(2, -1, 3)))
        {
            level.setBlockAndUpdate(at, at.getX() == start.getX() + 1 ? Blocks.WATER.defaultBlockState() : Blocks.STONE.defaultBlockState());
        }
        for (final int z : new int[] {-1, 4})
        {
            level.setBlockAndUpdate(start.offset(1, -1, z), Blocks.STONE.defaultBlockState());
        }
        level.setBlockAndUpdate(start.offset(-1, 0, 1), Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(start.offset(3, 0, 1), Blocks.STONE.defaultBlockState());
        approve(test, BRIDGE, anchor, 0);
        test.runAfterDelay(65, () -> {
            test.assertTrue(decorationOrders(colony).isEmpty() && level.getBlockState(water).is(Blocks.WATER),
              "The separate water bridge switch did not preserve dry-only approval by default");
            setting(test, colony, "cooperation.publicWorksWaterBridges", true);
            level.setBlockAndUpdate(inWorkVolume, Blocks.COBBLESTONE_SLAB.defaultBlockState()
              .setValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.WATERLOGGED, true));
            approve(test, BRIDGE, anchor, 0);
        });
        test.runAfterDelay(130, () -> {
            test.assertTrue(decorationOrders(colony).isEmpty() && level.getBlockState(inWorkVolume).is(Blocks.COBBLESTONE_SLAB),
              "A waterlogged block inside the actual native volume was removed or an order was approved over it");
            final Blueprint bridge = design.getNow(null);
            test.assertTrue(bridge != null, "The installed water bridge fixture blueprint did not load");
            final BlockPos min = anchor.subtract(bridge.getPrimaryBlockOffset());
            final BlockPos max = min.offset(bridge.getSizeX() - 1, bridge.getSizeY() - 1, bridge.getSizeZ() - 1);
            for (final BlockPos cell : BlockPos.betweenClosed(min, max))
            {
                // The wet negative control can flow into adjacent cells while its order is being rejected.
                level.setBlock(cell, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
            }
            test.assertTrue(level.getFluidState(water).isSource(), "Resetting the negative control changed the water below the work volume");
            approve(test, BRIDGE, anchor, 0);
        });
        test.runAfterDelay(200, () -> {
            try
            {
                final var orders = decorationOrders(colony);
                test.assertTrue(orders.size() == 1 && orders.getFirst().getWorkOrderType() == WorkOrderType.BUILD
                  && orders.getFirst().getTranslationKey().contains("water bridge"), "Verified water entirely below the dry deck did not get a native order");
                test.assertTrue(level.isEmptyBlock(inWorkVolume) && level.getFluidState(water).isSource(),
                  "Approval placed blocks in the bridge volume or changed the source below it");
                test.succeed();
            }
            finally
            {
                IColonyManager.getInstance().deleteColonyByWorld(colony.getID(), false, level);
            }
        });
    }

    @GameTest(template = "colony", batch = "colony_public_works_corridor", timeoutTicks = 400)
    public static void preparedCavernCorridorUsesNativeOrderAndPreservesObstruction(final GameTestHelper test)
    {
        final String pack = "Cavern";
        if (StructurePacks.getStructurePack(pack) == null || StructurePacks.getStructurePack(PACK) == null)
        {
            test.runAfterDelay(10, () -> preparedCavernCorridorUsesNativeOrderAndPreservesObstruction(test));
            return;
        }
        // Resolve asynchronous pack I/O before starting the timed placement stages.
        // Accelerated GameTest ticks must not race blueprint loading on a busy disk.
        final var design = StructurePacks.getBlueprintFuture(pack, CORRIDOR, test.getLevel().registryAccess());
        awaitCorridorBlueprint(test, design);
    }

    private static void awaitCorridorBlueprint(final GameTestHelper test,
      final java.util.concurrent.CompletableFuture<Blueprint> design)
    {
        if (!design.isDone())
        {
            test.runAfterDelay(10, () -> awaitCorridorBlueprint(test, design));
            return;
        }
        test.assertTrue(design.getNow(null) != null, "The pinned Cavern connector blueprint was not available");
        final IColony colony = maintenanceColony(test, "Public Works Corridor", "ad39ee98-2b73-41ee-89ea-f988215848c1");
        colony.setStructurePack("Cavern");
        setting(test, colony, "cooperation.publicWorksUnderground", true);
        final var level = test.getLevel();
        final BlockPos anchor = colony.getCenter().east(31).south(15);
        final Runnable unforce = prepareRoadFixtureGround(test, colony, anchor.west(5).north(3), anchor.east(5).south(3));
        withRoadFixture(test, colony, unforce, 40, () -> {
            final Blueprint blueprint = design.getNow(null);
            test.assertTrue(blueprint != null, "The pinned Cavern connector blueprint was not available");
            final BlockPos start = anchor.subtract(blueprint.getPrimaryBlockOffset());
            final BlockPos end = start.offset(blueprint.getSizeX() - 1, blueprint.getSizeY() - 1, blueprint.getSizeZ() - 1);
            for (final BlockPos at : BlockPos.betweenClosed(start, end))
            {
                level.setBlockAndUpdate(at, Blocks.AIR.defaultBlockState());
            }
            level.setBlockAndUpdate(anchor, Blocks.CHEST.defaultBlockState());
            approve(test, CORRIDOR, anchor, 0);
        });
        withRoadFixture(test, colony, unforce, 95, () -> {
            test.assertTrue(decorationOrders(colony).isEmpty() && level.getBlockState(anchor).is(Blocks.CHEST),
              "Corridor approval accepted an occupied plot or disturbed the obstruction");
            level.setBlockAndUpdate(anchor, Blocks.AIR.defaultBlockState());
            approve(test, CORRIDOR, anchor, 0);
        });
        test.runAfterDelay(160, () -> {
            try
            {
                final var orders = decorationOrders(colony);
                test.assertTrue(orders.size() == 1 && orders.getFirst().getStructurePath().equals(CORRIDOR)
                  && orders.getFirst().getLocation().equals(anchor), "Prepared Cavern corridor did not receive one native Builder order");
                test.assertTrue(level.isEmptyBlock(anchor), "Approval placed a corridor block directly");
                test.succeed();
            }
            finally
            {
                unforce.run();
                IColonyManager.getInstance().deleteColonyByWorld(colony.getID(), false, level);
            }
        });
    }

    @GameTest(template = "colony", batch = "a4_funded_crossing", timeoutTicks = 420)
    public static void coordinatedCrossingRequiresStockAndReusesExactNativeOrder(final GameTestHelper test)
    {
        final String pack = "Urban Savanna";
        if (StructurePacks.getStructurePack(pack) == null || StructurePacks.getStructurePack(PACK) == null)
        {
            test.runAfterDelay(10, () -> coordinatedCrossingRequiresStockAndReusesExactNativeOrder(test));
            return;
        }
        final var colony = maintenanceColony(test, "A4 funded crossing", "4baaf826-8944-4fe9-8cd7-15377bfd9556");
        final var level = test.getLevel();
        colony.setStructurePack(pack);
        setting(test, colony, "planning.coordinatedSites", true);
        setting(test, colony, "cooperation.publicWorksBridges", true);
        setting(test, colony, "cooperation.publicWorksWaterBridges", true);
        final var anchor = colony.getCenter().east(27).south(9);
        final var start = anchor.offset(-1, -1, -2);
        final var landing = start.west(4).south().above();
        final var join = start.east(6).south().above();
        final Runnable unforce = prepareRoadFixtureGround(test, colony, landing, join.east(4).south(8));
        final var design = StructurePacks.getBlueprintFuture(pack, BRIDGE, true, level.registryAccess());
        try
        {
            method(Class.forName("com.backwards.colonyautopilot.PublicWorks"), "crossingBlueprint", ServerLevel.class).invoke(null, level);
        }
        catch (final ReflectiveOperationException failure)
        {
            unforce.run();
            IColonyManager.getInstance().deleteColonyByWorld(colony.getID(), false, level);
            throw new AssertionError("Could not warm the native crossing blueprint", failure);
        }
        withRoadFixture(test, colony, unforce, 70, () -> {
            try
            {
                final var blueprint = design.getNow(null);
                test.assertTrue(blueprint != null, "The pinned crossing blueprint did not load");
                blueprint.setRotationMirror(RotationMirror.NONE, level);
                test.assertTrue(anchor.subtract(blueprint.getPrimaryBlockOffset()).equals(start), "The crossing's authored anchor changed");
                stageWetCrossing(level, start, landing, join, blueprint.getSizeY());
                stageWetCrossing(level, start.south(8), landing.south(8), join.south(8), blueprint.getSizeY());
                for (int offset = 0; offset <= 8; offset++)
                {
                    level.setBlock(join.east().south(offset).below(), Blocks.DIRT_PATH.defaultBlockState(), Block.UPDATE_CLIENTS);
                }
                verifyFundedCrossing(test, colony, landing, join, start);
            }
            finally
            {
                unforce.run();
                IColonyManager.getInstance().deleteColonyByWorld(colony.getID(), false, level);
            }
        });
    }

    private static void stageWetCrossing(final ServerLevel level, final BlockPos start, final BlockPos landing, final BlockPos join, final int height)
    {
        for (final var at : BlockPos.betweenClosed(landing.west().north(2), join.east().south(2).above(2)))
        {
            level.setBlock(at, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
        }
        for (final var at : BlockPos.betweenClosed(start.north(2), start.east(2).south(5).above(height - 1)))
        {
            level.setBlock(at, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
        }
        for (int z = -2; z <= 5; z++)
        {
            level.setBlock(start.offset(1, -1, z), Blocks.WATER.defaultBlockState(), Block.UPDATE_CLIENTS);
        }
        level.setBlock(join.below(), Blocks.DIRT_PATH.defaultBlockState(), Block.UPDATE_CLIENTS);
    }

    private static void verifyFundedCrossing(final GameTestHelper test, final IColony colony, final BlockPos landing,
      final BlockPos join, final BlockPos start)
    {
        try
        {
            final var level = test.getLevel();
            final Class<?> publicWorks = Class.forName("com.backwards.colonyautopilot.PublicWorks");
            final var survey = method(publicWorks, "coordinatedCrossing", IColony.class, ServerLevel.class, BlockPos.class,
              Direction.class, Map.class, List.class);
            final var alternate = landing.south(8);
            final var secondJoin = join.south(8);
            final var road = Map.of(ChunkPos.asLong(join.getX(), join.getZ()), join.getY(),
              ChunkPos.asLong(secondJoin.getX(), secondJoin.getZ()), secondJoin.getY());
            final Class<?> footprint = Class.forName("com.backwards.colonyautopilot.SiteSelector$Footprint");
            final var rectangle = footprint.getDeclaredConstructor(int.class, int.class, int.class, int.class);
            rectangle.setAccessible(true);
            final var crossingShield = rectangle.newInstance(start.getX(), start.getZ(), start.getX(), start.getZ() + 2);
            test.assertTrue(survey.invoke(null, colony, level, landing, Direction.EAST, road, List.of(crossingShield)) == null,
              "A protected operating plot was accepted for a crossing");
            test.assertTrue(survey.invoke(null, colony, level, alternate, Direction.EAST, road, List.of()) != null,
              "The competing river proposal was physically unusable before its operating-area check");
            final BlockPos shaft = alternate.west(2);
            final BlockPos ravine = shaft.south(2);
            for (int depth = 1; depth <= 4; depth++)
            {
                level.setBlock(ravine.below(depth), Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
            }
            level.setBlock(shaft.north(), Blocks.COBBLESTONE.defaultBlockState(), Block.UPDATE_CLIENTS);
            level.setBlockAndUpdate(shaft, Blocks.LADDER.defaultBlockState().setValue(LadderBlock.FACING, Direction.SOUTH));
            final var mine = (BuildingMiner) hut(test, colony, ModBlocks.blockHutMiner, alternate.west(6).south(3), "fundamentals/miner", 1);
            final var nativeMine = mine.serializeNBT(level.registryAccess());
            BlockPosUtil.writeOptional(nativeMine, "ladderlocation", shaft);
            mine.deserializeNBT(level.registryAccess(), nativeMine);
            test.assertTrue(shaft.equals(mine.getLadderLocation()), "The native Mine did not retain its protected shaft");
            final var manual = hut(test, colony, ModBlocks.blockHutHome, join.east(10).south(4), "fundamentals/residence", 1);
            final Class<?> coordinated = Class.forName("com.backwards.colonyautopilot.CoordinatedSites");
            final var shields = (List<?>) method(coordinated, "operatingAreas", IColony.class, ServerLevel.class).invoke(null, colony, level);
            test.assertTrue(survey.invoke(null, colony, level, alternate, Direction.EAST, road, shields) == null,
              "A physically feasible crossing used the native Mine's operating area beside the ravine");
            final Object crossing = survey.invoke(null, colony, level, landing, Direction.EAST, road, shields);
            test.assertTrue(crossing != null, "The prepared shallow crossing was not recognized");
            final var crossingType = crossing.getClass();
            test.assertTrue(Boolean.FALSE.equals(method(crossingType, "complete").invoke(crossing)), "An unbuilt span was already usable");
            final Class<?> growth = Class.forName("com.backwards.colonyautopilot.GrowthDirector");
            final var worksField = growth.getDeclaredField("publicWorks");
            worksField.setAccessible(true);
            final var works = worksField.get(method(growth, "active").invoke(null));
            final var request = method(publicWorks, "requestCoordinatedCrossing", IColony.class, ServerLevel.class, crossingType);
            final String unfunded = (String) request.invoke(works, colony, level, crossing);
            test.assertTrue(decorationOrders(colony).isEmpty() && unfunded.contains("blueprint needs"),
              "Unfunded crossing did not wait on its real construction bill " + unfunded);

            final var builder = (BuildingBuilder) colony.getServerBuildingManager().getBuilding(colony.getCenter().north(13));
            final var inventory = builder.getAllAssignedCitizen().iterator().next().getInventory();
            final var supplies = List.of(new ItemStack(Items.ACACIA_STAIRS, 6), new ItemStack(Items.ACACIA_SLAB, 6),
              new ItemStack(Items.ACACIA_FENCE, 6), new ItemStack(Items.TORCH, 2));
            for (int slot = 0; slot < supplies.size(); slot++) { inventory.setStackInSlot(slot, supplies.get(slot)); }

            final String funded = (String) request.invoke(works, colony, level, crossing);
            final var orders = decorationOrders(colony);
            final BlockPos actual = (BlockPos) method(crossingType, "anchor").invoke(crossing);
            test.assertTrue(orders.size() == 1 && orders.getFirst().getLocation().equals(actual)
                && orders.getFirst().getTranslationKey().contains("water bridge coordinated access"),
              "Stocked access did not dispatch one native crossing " + funded);
            test.assertTrue(level.isEmptyBlock(actual) && level.getFluidState(start.offset(1, -1, 1)).isSource()
                && inventory.getStackInSlot(0).getCount() == 6 && level.getBlockState(shaft).is(Blocks.LADDER)
                && level.getBlockState(ravine.below(4)).isAir() && level.getBlockState(join.east().south(4).below()).is(Blocks.DIRT_PATH)
                && PACK.equals(manual.getStructurePack()) && "Urban Savanna".equals(colony.getStructurePack()),
              "Commissioning disturbed the native shaft, ravine, manual style, road, stock or source water");

            final var original = orders.getFirst();
            request.invoke(works, colony, level, crossing);
            test.assertTrue(decorationOrders(colony).size() == 1 && decorationOrders(colony).getFirst() == original,
              "Repeated coordinated planning replaced the original native order");
            colony.getWorkManager().removeWorkOrder(original.getID());
            request.invoke(works, colony, level, crossing);
            test.assertTrue(decorationOrders(colony).isEmpty(), "A cancelled crossing order was immediately submitted again");
            final Class<?> plans = Class.forName("com.backwards.colonyautopilot.PublicWorksSites");
            final var stored = method(plans, "find", ServerLevel.class).invoke(null, level);
            final var saved = (CompoundTag) method(plans, "save", CompoundTag.class, HolderLookup.Provider.class)
              .invoke(stored, new CompoundTag(), level.registryAccess());
            final var restored = method(plans, "load", CompoundTag.class, HolderLookup.Provider.class).invoke(null, saved, level.registryAccess());
            test.assertTrue(Boolean.TRUE.equals(method(plans, "attemptedCrossing", int.class, BlockPos.class)
              .invoke(restored, colony.getID(), actual)), "The cancelled native crossing was forgotten after SavedData reload");
            test.succeed();
        }
        catch (final ReflectiveOperationException failure)
        {
            throw new AssertionError("Could not exercise the native coordinated bridge", failure);
        }
    }

    private static java.lang.reflect.Method method(final Class<?> type, final String name, final Class<?>... arguments)
      throws NoSuchMethodException
    {
        final var method = type.getDeclaredMethod(name, arguments);
        method.setAccessible(true);
        return method;
    }

    private static IColony maintenanceColony(final GameTestHelper test, final String name, final String id)
    {
        final var level = test.getLevel();
        final BlockPos center = test.absolutePos(new BlockPos(3, 12, 3));
        final var owner = FakePlayerFactory.get(level, new GameProfile(UUID.fromString(id), "InfraFixture"));
        owner.setPos(center.getX() + 0.5, center.getY(), center.getZ() + 0.5);
        final var colony = IColonyManager.getInstance().createColony(level, center, owner, name, PACK);
        test.assertTrue(colony != null, "Could not create disposable infrastructure test colony");
        hut(test, colony, ModBlocks.blockHutTownHall, center, "fundamentals/townhall", 2);
        final var builder = hut(test, colony, ModBlocks.blockHutBuilder, center.north(13), "fundamentals/builder", 2);
        final var worker = colony.getCitizenManager().createAndRegisterCivilianData();
        colony.getCitizenManager().spawnOrCreateCivilian(worker, level, List.of(builder.getID().south()), true);
        test.assertTrue(builder.getModule(WorkerBuildingModule.class).assignCitizen(worker), "Could not assign a native Builder");
        setting(test, colony, "growth.enabled", false);
        setting(test, colony, "growth.buildPaths", false);
        setting(test, colony, "autoupgrade.enabled", false);
        setting(test, colony, "cooperation.enabled", true);
        setting(test, colony, "cooperation.publicWorks", true);
        return colony;
    }

    @GameTest(template = "colony", batch = "colony_public_works_maintenance", timeoutTicks = 480)
    public static void nativeRoadMaintenanceRespectsProgressionAndPlayerAlterations(final GameTestHelper test)
    {
        if (StructurePacks.getStructurePack(PACK) == null)
        {
            test.runAfterDelay(10, () -> nativeRoadMaintenanceRespectsProgressionAndPlayerAlterations(test));
            return;
        }
        final IColony colony = maintenanceColony(test, "Public Works Maintenance", "7e085903-0f56-4ff0-afd2-bbe6c027c52c");
        setting(test, colony, "cooperation.publicWorksMaintenance", true);
        final var level = test.getLevel();
        final BlockPos anchor = colony.getCenter().east(28);
        final var design = StructurePacks.getBlueprintFuture(PACK, ROAD, level.registryAccess());
        setGround(test, anchor);
        approve(test, ROAD, anchor, 0);
        final BlockPos[] changed = new BlockPos[2];
        test.runAfterDelay(55, () -> {
            final var road = design.getNow(null);
            final var orders = decorationOrders(colony);
            test.assertTrue(road != null && orders.size() == 1, "The original road was not approved");
            // Set up a completed native controller and its exact design to isolate repair and upgrade approval.
            final BlockPos start = anchor.subtract(road.getPrimaryBlockOffset());
            for (final BlockPos relative : BlockPos.betweenClosed(BlockPos.ZERO, new BlockPos(road.getSizeX() - 1, road.getSizeY() - 1, road.getSizeZ() - 1)))
            {
                final var state = road.getBlockState(relative);
                final BlockPos at = start.offset(relative);
                final String id = net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(state.getBlock()).getNamespace();
                if (!id.equals("structurize"))
                {
                    level.setBlock(at, state, Block.UPDATE_CLIENTS);
                    if (state.is(Blocks.COBBLESTONE))
                    {
                        changed[0] = at.immutable();
                    }
                    if (state.isAir())
                    {
                        changed[1] = at.immutable();
                    }
                }
            }
            final var controller = (TileEntityDecorationController) level.getBlockEntity(anchor);
            controller.setPackName(PACK);
            controller.setBlueprintPath(ROAD);
            colony.getWorkManager().removeWorkOrder(orders.getFirst().getID());
            test.assertTrue(changed[0] != null && changed[1] != null, "Could not prepare a damaged cell and a player modification");
            level.setBlockAndUpdate(changed[0], Blocks.AIR.defaultBlockState());
            level.setBlockAndUpdate(changed[1], Blocks.CHEST.defaultBlockState());
            publicWorks(test, "repair " + coords(anchor));
        });
        test.runAfterDelay(115, () -> {
            test.assertTrue(decorationOrders(colony).isEmpty() && level.getBlockState(changed[1]).is(Blocks.CHEST),
              "Repair accepted an occupied cell that differs from the approved schematic");
            level.setBlockAndUpdate(changed[1], Blocks.AIR.defaultBlockState());
            publicWorks(test, "repair " + coords(anchor));
        });
        test.runAfterDelay(175, () -> {
            final var orders = decorationOrders(colony);
            test.assertTrue(orders.size() == 1 && orders.getFirst().getWorkOrderType() == WorkOrderType.REPAIR
              && orders.getFirst().getStructurePath().equals(ROAD), "Maintenance did not route the repair to the native order system");
            test.assertTrue(level.isEmptyBlock(changed[0]), "The repair command placed material without a Builder");
            colony.getWorkManager().removeWorkOrder(orders.getFirst().getID());
            publicWorks(test, "upgrade \"infrastructure/roads/cross3.blueprint\" " + coords(anchor));
        });
        test.runAfterDelay(215, () -> {
            test.assertTrue(decorationOrders(colony).isEmpty(), "A road upgrade skipped its next existing tier");
            publicWorks(test, "upgrade \"infrastructure/roads/cross2.blueprint\" " + coords(anchor));
            awaitNativeRoadUpgrade(test, colony, 200);
        });
    }

    private static void awaitNativeRoadUpgrade(final GameTestHelper test, final IColony colony, final int remaining)
    {
        final var orders = decorationOrders(colony);
        // Blueprint IO is asynchronous while the headless GameTest clock can advance faster than real time.
        if (orders.isEmpty() && remaining > 0)
        {
            test.runAfterDelay(10, () -> awaitNativeRoadUpgrade(test, colony, remaining - 10));
            return;
        }
        try
        {
            test.assertTrue(orders.size() == 1 && orders.getFirst().getWorkOrderType() == WorkOrderType.UPGRADE
              && orders.getFirst().getTargetLevel() == 2, "The same-size next road tier did not get one native upgrade order");
            test.succeed();
        }
        finally
        {
            IColonyManager.getInstance().deleteColonyByWorld(colony.getID(), false, test.getLevel());
        }
    }

    @GameTest(template = "colony", batch = "colony_public_works_automatic", timeoutTicks = 680)
    public static void automaticRoadRepairHoldsAfterAnObstructionAndDoesNotRequeueCancellation(final GameTestHelper test)
    {
        if (StructurePacks.getStructurePack(PACK) == null)
        {
            test.runAfterDelay(10, () -> automaticRoadRepairHoldsAfterAnObstructionAndDoesNotRequeueCancellation(test));
            return;
        }
        final var level = test.getLevel();
        final IColony colony = maintenanceColony(test, "Automatic Road Repair", "179ed0ad-4fdd-413d-8f09-0ffda5aa480f");
        setting(test, colony, "cooperation.publicWorksMaintenance", true);
        setting(test, colony, "cooperation.publicWorksAutoMaintain", false);
        value(test, colony, "cooperation.reviewTicks", "20");
        value(test, colony, "cooperation.serverTickLimitMs", "200");
        final BlockPos anchor = colony.getCenter().east(28);
        final var design = StructurePacks.getBlueprintFuture(PACK, SHORT_ROAD, level.registryAccess());
        setGround(test, anchor);
        approve(test, SHORT_ROAD, anchor, 0);
        final BlockPos[] changed = new BlockPos[2];
        test.runAfterDelay(55, () -> {
            final var road = design.getNow(null);
            final var orders = decorationOrders(colony);
            test.assertTrue(road != null && orders.size() == 1, "Could not approve the native road for automatic maintenance");
            final BlockPos start = anchor.subtract(road.getPrimaryBlockOffset());
            for (final BlockPos relative : BlockPos.betweenClosed(BlockPos.ZERO, new BlockPos(road.getSizeX() - 1, road.getSizeY() - 1, road.getSizeZ() - 1)))
            {
                final var state = road.getBlockState(relative);
                final BlockPos at = start.offset(relative);
                if (!net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(state.getBlock()).getNamespace().equals("structurize"))
                {
                    level.setBlock(at, state, Block.UPDATE_CLIENTS);
                    if (state.is(Blocks.COBBLESTONE))
                    {
                        changed[0] = at.immutable();
                    }
                    if (state.isAir())
                    {
                        changed[1] = at.immutable();
                    }
                }
            }
            final var controller = (TileEntityDecorationController) level.getBlockEntity(anchor);
            controller.setPackName(PACK);
            controller.setBlueprintPath(SHORT_ROAD);
            colony.getWorkManager().removeWorkOrder(orders.getFirst().getID());
            test.assertTrue(changed[0] != null && changed[1] != null, "Could not prepare a missing block and a player addition");
            level.setBlockAndUpdate(changed[0], Blocks.AIR.defaultBlockState());
        });
        test.runAfterDelay(150, () -> {
            test.assertTrue(decorationOrders(colony).isEmpty(), "Automatic repair ignored the opt-in switch");
            level.setBlockAndUpdate(changed[1], Blocks.CHEST.defaultBlockState());
            setting(test, colony, "cooperation.publicWorksAutoMaintain", true);
        });
        test.runAfterDelay(285, () -> {
            test.assertTrue(decorationOrders(colony).isEmpty() && level.getBlockState(changed[1]).is(Blocks.CHEST),
              "Automatic repair queued work over a player addition");
            level.setBlockAndUpdate(changed[1], Blocks.AIR.defaultBlockState());
        });
        final int[] repairId = {0};
        test.runAfterDelay(425, () -> {
            final var orders = decorationOrders(colony);
            test.assertTrue(orders.size() == 1 && orders.getFirst().getWorkOrderType() == WorkOrderType.REPAIR
              && orders.getFirst().getTranslationKey().contains("automatic repair"), "The missing road block did not create one native automatic repair");
            repairId[0] = orders.getFirst().getID();
            level.setBlockAndUpdate(changed[1], Blocks.CHEST.defaultBlockState());
        });
        test.runAfterDelay(480, () -> {
            final var order = decorationOrders(colony).getFirst();
            final var builder = (com.minecolonies.core.colony.buildings.workerbuildings.BuildingBuilder)
              colony.getServerBuildingManager().getBuilding(colony.getCenter().north(13));
            test.assertTrue(order.getID() == repairId[0] && level.getBlockState(changed[1]).is(Blocks.CHEST)
              && !com.backwards.colonyautopilot.PublicWorks.mayContinueAutomaticRepair(builder, order),
              "An automatic repair was allowed to replace a block added after dispatch");
            colony.getWorkManager().removeWorkOrder(repairId[0]);
            level.setBlockAndUpdate(changed[1], Blocks.AIR.defaultBlockState());
        });
        test.runAfterDelay(635, () -> {
            try
            {
                test.assertTrue(decorationOrders(colony).isEmpty() && level.isEmptyBlock(changed[0]),
                  "A cancelled automatic repair requeued itself or placed the missing item directly");
                test.succeed();
            }
            finally
            {
                IColonyManager.getInstance().deleteColonyByWorld(colony.getID(), false, level);
            }
        });
    }

    private static List<WorkOrderDecoration> decorationOrders(final IColony colony)
    {
        return colony.getWorkManager().getWorkOrdersOfType(WorkOrderDecoration.class);
    }

    @GameTest(template = "colony", batch = "colony_road_network", timeoutTicks = 710)
    public static void rotatedRoadConnectorRequiresAnOpenSeamBetweenInstalledRoads(final GameTestHelper test)
    {
        if (StructurePacks.getStructurePack(PACK) == null)
        {
            test.runAfterDelay(10, () -> rotatedRoadConnectorRequiresAnOpenSeamBetweenInstalledRoads(test));
            return;
        }
        final IColony colony = maintenanceColony(test, "Native Road Network", "3488530a-b0fa-4c95-849f-cd6a23aae01a");
        setting(test, colony, "cooperation.publicWorksNetwork", true);
        value(test, colony, "cooperation.reviewTicks", "20");
        final var level = test.getLevel();
        final BlockPos center = colony.getCenter().east(35).south(16);
        final BlockPos left = center.west(7);
        final BlockPos right = center.east(7);
        final String path = "infrastructure/roads/short1.blueprint";
        final var future = StructurePacks.getBlueprintFuture(PACK, path, level.registryAccess());
        final Runnable unforce = prepareRoadFixtureGround(test, colony, left, right);
        final BlockPos[] seam = new BlockPos[1];
        approve(test, path, left, 0);
        withRoadFixture(test, colony, unforce, 70, () -> {
            final Blueprint blueprint = future.getNow(null);
            test.assertTrue(blueprint != null, "The authored Caledonia road was unavailable");
            installRoad(test, colony, blueprint, path, left);
            approve(test, path, right, 0);
        });
        withRoadFixture(test, colony, unforce, 150, () -> {
            final Blueprint blueprint = future.getNow(null);
            installRoad(test, colony, blueprint, path, right);
            publicWorks(test, "connect \"" + path + "\" " + coords(center) + " 1");
        });
        withRoadFixture(test, colony, unforce, 250, () -> {
            test.assertTrue(decorationOrders(colony).isEmpty(), "A perpendicular lane connected unrelated sides");
            final Blueprint blueprint = future.getNow(null);
            final BlockPos start = left.subtract(blueprint.getPrimaryBlockOffset());
            seam[0] = start.offset(blueprint.getSizeX() - 1, blueprint.getPrimaryBlockOffset().getY() + 1, 2);
            test.assertTrue(level.getBlockState(seam[0].below(2)).is(Blocks.DIRT_PATH), "The pinned road's east seam lacks its authored dirt path");
            for (int offset = 0; offset < 3; offset++)
            {
                level.setBlockAndUpdate(seam[0].south(offset), Blocks.GLASS.defaultBlockState());
            }
            publicWorks(test, "connect \"" + path + "\" " + coords(center) + " 0");
        });
        withRoadFixture(test, colony, unforce, 345, () -> {
            test.assertTrue(decorationOrders(colony).isEmpty() && level.getBlockState(seam[0]).is(Blocks.GLASS),
              "A live blocked neighboring seam was approved or the player block was changed");
            for (int offset = 0; offset < 3; offset++)
            {
                level.setBlockAndUpdate(seam[0].south(offset), Blocks.AIR.defaultBlockState());
            }
            test.assertTrue(level.getBlockState(seam[0].below(2)).is(Blocks.DIRT_PATH), "The obstruction test disturbed the road floor");
            publicWorks(test, "connect \"" + path + "\" " + coords(center) + " 0");
        });
        test.runAfterDelay(455, () -> {
            try
            {
                final var orders = decorationOrders(colony);
                test.assertTrue(orders.size() == 1 && orders.getFirst().getLocation().equals(center)
                  && orders.getFirst().getStructurePath().equals(path),
                  "Opening both verified native seams should create one exact native road work order");
                test.assertTrue(level.isEmptyBlock(center), "The connector command placed authored materials directly");
                test.succeed();
            }
            finally
            {
                unforce.run();
                IColonyManager.getInstance().deleteColonyByWorld(colony.getID(), false, level);
            }
        });
    }

    private static void installRoad(final GameTestHelper test, final IColony colony, final Blueprint blueprint,
      final String path, final BlockPos anchor)
    {
        final var orders = decorationOrders(colony);
        test.assertTrue(orders.size() == 1 && orders.getFirst().getLocation().equals(anchor),
          "The existing road did not get a native controller plan");
        colony.getWorkManager().removeWorkOrder(orders.getFirst().getID());
        final var level = test.getLevel();
        final BlockPos start = anchor.subtract(blueprint.getPrimaryBlockOffset());
        for (final BlockPos relative : BlockPos.betweenClosed(BlockPos.ZERO,
          new BlockPos(blueprint.getSizeX() - 1, blueprint.getSizeY() - 1, blueprint.getSizeZ() - 1)))
        {
            final var state = blueprint.getBlockState(relative);
            if (!net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(state.getBlock()).getNamespace().equals("structurize"))
            {
                level.setBlock(start.offset(relative), state, Block.UPDATE_CLIENTS);
            }
        }
        final var controller = (TileEntityDecorationController) level.getBlockEntity(anchor);
        controller.setPackName(PACK);
        controller.setBlueprintPath(path);
    }

    @GameTest(template = "colony", batch = "colony_road_auto_connection", timeoutTicks = 1800)
    public static void automaticConnectorRespectsPurposeSafetyAndNativeCancellation(final GameTestHelper test)
    {
        if (StructurePacks.getStructurePack(PACK) == null)
        {
            test.runAfterDelay(10, () -> automaticConnectorRespectsPurposeSafetyAndNativeCancellation(test));
            return;
        }
        final IColony colony = maintenanceColony(test, "Automatic Road Connection", "81700dda-9eae-4145-9f0c-9785a1ea2ae4");
        setting(test, colony, "cooperation.publicWorksNetwork", true);
        value(test, colony, "cooperation.reviewTicks", "20");
        value(test, colony, "cooperation.publicWorksConnectTier", "1");
        value(test, colony, "cooperation.publicWorksRuralTier", "2");
        value(test, colony, "cooperation.publicWorksIndustrialTier", "3");
        value(test, colony, "cooperation.serverTickLimitMs", "200");
        final var level = test.getLevel();
        final BlockPos center = colony.getCenter().east(35).south(16);
        final BlockPos left = center.west(7);
        final BlockPos right = center.east(7);
        final String path = "infrastructure/roads/short1.blueprint";
        final var road = StructurePacks.getBlueprintFuture(PACK, path, level.registryAccess());
        final var tierTwo = StructurePacks.getBlueprintFuture(PACK, "infrastructure/roads/short2.blueprint", level.registryAccess());
        final Runnable unforce = prepareRoadFixtureGround(test, colony, left, right);
        approve(test, path, left, 0);
        withRoadFixture(test, colony, unforce, 75, () -> {
            test.assertTrue(road.getNow(null) != null, "The pinned road design did not load");
            installRoad(test, colony, road.getNow(null), path, left);
            approve(test, path, right, 0);
        });
        withRoadFixture(test, colony, unforce, 150, () -> installRoad(test, colony, road.getNow(null), path, right));
        withRoadFixture(test, colony, unforce, 320, () -> {
            test.assertTrue(decorationOrders(colony).isEmpty(), "The connector ran without its separate opt-in");
            publicWorks(test, "purpose " + coords(left) + " rural");
            publicWorks(test, "purpose " + coords(right) + " industrial");
            setting(test, colony, "cooperation.publicWorksAutoConnect", true);
        });
        withRoadFixture(test, colony, unforce, 655, () -> {
            test.assertTrue(decorationOrders(colony).isEmpty(), "An automatic connector ignored conflicting road purposes");
            publicWorks(test, "purpose " + coords(right) + " rural");
            final Blueprint blueprint = tierTwo.getNow(null);
            test.assertTrue(blueprint != null, "The selected Tier 2 design was unavailable");
            blueprint.setRotationMirror(RotationMirror.NONE, level);
            final var start = center.subtract(blueprint.getPrimaryBlockOffset());
            for (final BlockPos local : BlockPos.betweenClosed(BlockPos.ZERO,
              new BlockPos(blueprint.getSizeX() - 1, blueprint.getPrimaryBlockOffset().getY() - 2, blueprint.getSizeZ() - 1)))
            {
                level.setBlock(start.offset(local), blueprint.getBlockState(local).isAir()
                    ? Blocks.AIR.defaultBlockState() : Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
            }
            level.setBlockAndUpdate(center, Blocks.GLASS.defaultBlockState());
        });
        withRoadFixture(test, colony, unforce, 990, () -> {
            test.assertTrue(decorationOrders(colony).isEmpty() && level.getBlockState(center).is(Blocks.GLASS),
              "Automatic approval disturbed an occupied site or queued work over it");
            level.setBlockAndUpdate(center, Blocks.AIR.defaultBlockState());
        });
        withRoadFixture(test, colony, unforce, 1340, () -> {
            final var orders = decorationOrders(colony);
            if (orders.size() != 1 || !orders.getFirst().getLocation().equals(center)
                  || !orders.getFirst().getTranslationKey().contains("automatic connector")
                  || !orders.getFirst().getStructurePath().equals("infrastructure/roads/short2.blueprint"))
            {
                final var server = level.getServer();
                server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), "colonyautopilot status");
            }
            test.assertTrue(orders.size() == 1 && orders.getFirst().getLocation().equals(center)
                  && orders.getFirst().getTranslationKey().contains("automatic connector")
                  && orders.getFirst().getStructurePath().equals("infrastructure/roads/short2.blueprint"),
              "The rural Tier 2 override did not dispatch exactly one native connector instead of the general Tier 1. Native orders: "
                + orders.stream().map(order -> order.getLocation().toShortString() + " " + order.getStructurePath()).toList());
            test.assertTrue(level.isEmptyBlock(center), "The scheduler placed a road directly");
            colony.getWorkManager().removeWorkOrder(orders.getFirst().getID());
        });
        test.runAfterDelay(1690, () -> {
            try
            {
                test.assertTrue(decorationOrders(colony).isEmpty(), "The scheduler resubmitted a cancelled road connection");
                test.succeed();
            }
            finally
            {
                unforce.run();
                IColonyManager.getInstance().deleteColonyByWorld(colony.getID(), false, level);
            }
        });
    }

    private static Runnable prepareRoadFixtureGround(final GameTestHelper test, final IColony colony, final BlockPos left, final BlockPos right)
    {
        final var level = test.getLevel();
        final var manager = IColonyManager.getInstance();
        final var min = left.offset(-8, -10, -8);
        final var max = right.offset(8, -1, 8);
        final var tickets = new java.util.HashSet<net.minecraft.world.level.ChunkPos>();
        try
        {
            for (int x = min.getX() >> 4; x <= max.getX() >> 4; x++)
            {
                for (int z = min.getZ() >> 4; z <= max.getZ() >> 4; z++)
                {
                    final var chunk = level.getChunk(x, z);
                    final var pos = chunk.getPos();
                    if (level.setChunkForced(x, z, true))
                    {
                        tickets.add(pos);
                    }
                    final var cell = new BlockPos(pos.getMinBlockX(), left.getY(), pos.getMinBlockZ());
                    if (manager.getColonyByPosFromWorld(level, cell) == null)
                    {
                        final var existing = manager.getClaimData(level.dimension(), pos);
                        final var claim = existing == null ? ((Colony) colony).claimNewChunk(pos) : existing;
                        claim.addColony(colony.getID(), chunk);
                        claim.setOwningColony(colony.getID(), chunk);
                    }
                    test.assertTrue(manager.getColonyByPosFromWorld(level, cell) == colony, "Road fixture chunk belongs to another colony: " + pos);
                }
            }
            for (final BlockPos at : BlockPos.betweenClosed(min, max))
            {
                level.setBlock(at, Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
            }
            return () -> tickets.forEach(pos -> level.setChunkForced(pos.x, pos.z, false));
        }
        catch (final RuntimeException | AssertionError failure)
        {
            tickets.forEach(pos -> level.setChunkForced(pos.x, pos.z, false));
            manager.deleteColonyByWorld(colony.getID(), false, level);
            throw failure;
        }
    }

    private static void withRoadFixture(final GameTestHelper test, final IColony colony, final Runnable unforce, final int delay, final Runnable step)
    {
        test.runAfterDelay(delay, () -> {
            final var manager = IColonyManager.getInstance();
            if (manager.getColonyByWorld(colony.getID(), test.getLevel()) != colony)
            {
                return;
            }
            try
            {
                step.run();
            }
            catch (final RuntimeException | AssertionError failure)
            {
                unforce.run();
                manager.deleteColonyByWorld(colony.getID(), false, test.getLevel());
                throw failure;
            }
        });
    }

    private static void setGround(final GameTestHelper test, final BlockPos pos)
    {
        for (final BlockPos fill : BlockPos.betweenClosed(pos.offset(-8, -10, -8), pos.offset(8, -1, 8)))
        {
            test.getLevel().setBlock(fill, Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
        }
    }

    private static void setting(final GameTestHelper test, final IColony colony, final String key, final boolean value)
    {
        value(test, colony, key, Boolean.toString(value));
    }

    private static void value(final GameTestHelper test, final IColony colony, final String key, final String value)
    {
        test.assertTrue(ColonySettings.set(colony, ColonySettings.key(key), value, "GameTest", false) == null, "Could not set " + key);
    }

    private static void protectPlot(final GameTestHelper test, final IColony colony, final BlockPos at)
    {
        try
        {
            final Class<?> zones = Class.forName("com.backwards.colonyautopilot.ProtectedZones");
            final var get = zones.getDeclaredMethod("get", net.minecraft.server.level.ServerLevel.class);
            get.setAccessible(true);
            final Class<?> footprint = Class.forName("com.backwards.colonyautopilot.SiteSelector$Footprint");
            final var box = footprint.getDeclaredConstructor(int.class, int.class, int.class, int.class);
            box.setAccessible(true);
            final var add = zones.getDeclaredMethod("add", int.class, footprint);
            add.setAccessible(true);
            test.assertTrue(Boolean.TRUE.equals(add.invoke(get.invoke(null, test.getLevel()), colony.getID(),
              box.newInstance(at.getX() - 3, at.getZ() - 3, at.getX() + 3, at.getZ() + 3))), "Could not set the saved native protection fixture");
        }
        catch (final ReflectiveOperationException failure)
        {
            throw new AssertionError("Could not set the protected area through the existing zone system", failure);
        }
    }

    private static IBuilding hut(final GameTestHelper test, final IColony colony, final Block block, final BlockPos pos,
      final String stylePath, final int buildingLevel)
    {
        final var level = test.getLevel();
        level.setBlockAndUpdate(pos.below(), Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(pos, block.defaultBlockState());
        final var tile = (AbstractTileEntityColonyBuilding) level.getBlockEntity(pos);
        tile.setStructurePack(StructurePacks.getStructurePack(PACK));
        tile.setBlueprintPath(stylePath + "1.blueprint");
        final IBuilding result = colony.getServerBuildingManager().addNewBuilding(tile, level);
        test.assertTrue(result != null, "Could not register " + stylePath);
        result.setBuildingLevel(buildingLevel);
        result.onUpgradeComplete(null, buildingLevel);
        return result;
    }
}
