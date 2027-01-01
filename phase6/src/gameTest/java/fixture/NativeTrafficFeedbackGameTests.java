// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package fixture;

import com.backwards.colonyautopilot.ColonySettings;
import com.ldtteam.structurize.storage.StructurePacks;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.entity.citizen.AbstractEntityCitizen;
import com.minecolonies.api.tileentities.AbstractTileEntityColonyBuilding;
import com.minecolonies.core.entity.pathfinding.PathPointExtended;
import com.minecolonies.core.entity.pathfinding.navigation.MinecoloniesAdvancedPathNavigate;
import com.minecolonies.core.entity.pathfinding.navigation.PathingStuckHandler;
import com.minecolonies.core.tileentities.TileEntityDecorationController;
import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.navigation.PathNavigation;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.pathfinder.Path;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.lang.reflect.Method;
import java.util.List;
import java.util.UUID;

@GameTestHolder("colonyautopilot_gametest")
@PrefixGameTestTemplate(false)
public final class NativeTrafficFeedbackGameTests
{
    private static final String PACKAGE = "com.backwards.colonyautopilot.";
    private static final String PACK = "Caledonia";

    @GameTest(template = "colony", batch = "a4_traffic_feedback", timeoutTicks = 400)
    public static void repeatedNativeNavigationEventsIdentifyPassagesAndYieldWithoutMovingCitizens(final GameTestHelper test)
    {
        if (StructurePacks.getStructurePack(PACK) == null)
        {
            test.runAfterDelay(10, () -> repeatedNativeNavigationEventsIdentifyPassagesAndYieldWithoutMovingCitizens(test));
            return;
        }
        final var level = test.getLevel();
        final BlockPos center = test.absolutePos(new BlockPos(12, 8, 12));
        final var player = FakePlayerFactory.get(level, new GameProfile(UUID.fromString("2bbace7b-db8d-48c2-9a1a-06113e8bdc23"), "TrafficFixture"));
        player.setPos(center.getX() + 0.5, center.getY(), center.getZ() + 0.5);
        final var manager = IColonyManager.getInstance();
        final var colony = manager.createColony(level, center, player, "Disposable colony traffic", PACK);
        test.assertTrue(colony != null, "Could not make the traffic fixture colony");
        try
        {
            survey(test, level, colony, center);
            setting(colony, "planning.coordinatedSites", "true");
            setting(colony, "growth.enabled", "false");
            setting(colony, "autoupgrade.enabled", "false");
            final BlockPos doorway = center.south(5);
            final var door = Blocks.OAK_DOOR.defaultBlockState().setValue(DoorBlock.OPEN, true);
            level.setBlock(doorway, door, Block.UPDATE_CLIENTS);
            level.setBlock(doorway.above(), door.setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER), Block.UPDATE_CLIENTS);

            final BlockPos warehouse = center.north(9);
            installWarehouse(test, colony, level, warehouse);
            final BlockPos loading = warehouse.east(3);
            final BlockPos bridge = center.west(10);
            installBridge(test, colony, level, bridge);
            topUp(test, colony, doorway, doorway.east(7));
            topUp(test, colony, bridge, bridge.south(7));
            topUp(test, colony, loading, warehouse);

            final Class<?> traffic = Class.forName(PACKAGE + "TrafficFeedback");
            final Method status = method(traffic, "status", IColony.class);
            final String lines = status.invoke(null, colony).toString();
            test.assertTrue(lines.contains("Doorway at " + doorway.toShortString()) && lines.contains("Bridge at " + bridge.toShortString())
                && lines.contains("Warehouse approach at " + loading.toShortString()), "The three native traffic locations were not verified: " + lines);
            final Method penalty = method(traffic, "approachPenalty", IColony.class, List.class);
            test.assertTrue((int) penalty.invoke(null, colony, List.of(bridge, loading)) == 16
                && (int) penalty.invoke(null, colony, List.of(center.east(8))) == 0,
              "Traffic should penalize only live observed intersections");

            final BlockPos eastExit = doorway.east();
            final BlockPos destination = doorway.east(7);
            final var leader = civilian(colony, level, doorway.west());
            final var follower = civilian(colony, level, doorway.north());
            final var first = route(leader, doorway, eastExit, destination);
            final var second = route(follower, doorway, eastExit, destination);
            final Method yield = method(traffic, "yield", AbstractEntityCitizen.class, PathNavigation.class, BlockPos.class);
            final var closed = Blocks.IRON_DOOR.defaultBlockState();
            level.setBlock(doorway, closed, Block.UPDATE_CLIENTS);
            level.setBlock(doorway.above(), closed.setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER), Block.UPDATE_CLIENTS);
            test.assertTrue(!(boolean) yield.invoke(null, leader, first, destination) && !(boolean) yield.invoke(null, follower, second, destination),
              "A physical gate closure must never cause an additional Autopilot movement hold");
            level.setBlock(doorway, door, Block.UPDATE_CLIENTS);
            level.setBlock(doorway.above(), door.setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER), Block.UPDATE_CLIENTS);
            test.assertTrue(!(boolean) yield.invoke(null, leader, first, destination) && (boolean) yield.invoke(null, follower, second, destination),
              "A safe second approach did not yield to the existing passage reservation");
            final var move = follower.getMoveControl();
            move.setWantedPosition(doorway.getX() + 0.5, doorway.getY(), doorway.getZ() + 0.5, 1D);
            second.tick();
            test.assertTrue(move.getSpeedModifier() == 0 && Math.abs(move.getWantedZ() - follower.getZ()) < 0.01,
              "The live native navigation tick did not pause its move request while yielding");
            test.assertTrue(leader.blockPosition().equals(doorway.west()) && follower.blockPosition().equals(doorway.north()),
              "Traffic must preserve both NPC positions and their native paths");
            first.setSafeDestinationPos(destination.south(2));
            test.assertTrue(!(boolean) yield.invoke(null, follower, second, destination), "A changed native goal must release its passage");

            level.setBlock(doorway, Blocks.GLASS.defaultBlockState(), Block.UPDATE_CLIENTS);
            test.assertTrue(!status.invoke(null, colony).toString().contains("Doorway at " + doorway.toShortString())
                && level.getBlockState(doorway).is(Blocks.GLASS), "A changed doorway must clear live advice while protecting the player edit");
            setting(colony, "planning.trafficFeedback", "false");
            test.assertTrue(status.invoke(null, colony).equals(List.of()), "The traffic control must respect the existing colony settings system");
            test.succeed();
        }
        catch (final ReflectiveOperationException failure)
        {
            throw new IllegalStateException("Could not exercise native traffic feedback", failure);
        }
        finally
        {
            manager.deleteColonyByWorld(colony.getID(), false, level);
        }
    }

    private static void survey(final GameTestHelper test, final ServerLevel level, final IColony colony, final BlockPos center)
    {
        final int range = 13;
        for (final BlockPos floor : BlockPos.betweenClosed(center.offset(-range, -1, -range), center.offset(range, -1, range)))
        {
            level.setBlock(floor, Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
            level.setBlock(floor.above(), Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
            level.setBlock(floor.above(2), Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
        }
        test.assertTrue(IColonyManager.getInstance().getColonyByPosFromWorld(level, center.west(10)) == colony
            && IColonyManager.getInstance().getColonyByPosFromWorld(level, center.north(9)) == colony,
          "Fixture needs native claims around both structures");
    }

    private static void installWarehouse(final GameTestHelper test, final IColony colony, final ServerLevel level, final BlockPos anchor)
    {
        level.setBlock(anchor, ModBlocks.blockHutWareHouse.defaultBlockState(), Block.UPDATE_CLIENTS);
        final var tile = (AbstractTileEntityColonyBuilding) level.getBlockEntity(anchor);
        tile.setStructurePack(StructurePacks.getStructurePack(PACK));
        tile.setBlueprintPath("craftsmanship/storage/warehouse1.blueprint");
        tile.setSchematicCorners(anchor.offset(-2, -1, -2), anchor.offset(2, 2, 2));
        final var warehouse = colony.getServerBuildingManager().addNewBuilding(tile, level);
        test.assertTrue(warehouse != null, "Could not register the native Warehouse");
        warehouse.setBuildingLevel(1);
    }

    private static void installBridge(final GameTestHelper test, final IColony colony, final ServerLevel level, final BlockPos deck)
      throws ReflectiveOperationException
    {
        final BlockPos controllerAt = deck.west();
        final String path = "infrastructure/bridge/straight1.blueprint";
        final var block = BuiltInRegistries.BLOCK.get(ResourceLocation.fromNamespaceAndPath("minecolonies", "decorationcontroller"));
        level.setBlock(controllerAt, block.defaultBlockState(), Block.UPDATE_CLIENTS);
        final var controller = (TileEntityDecorationController) level.getBlockEntity(controllerAt);
        controller.setPackName(PACK);
        controller.setBlueprintPath(path);

        final Class<?> sites = Class.forName(PACKAGE + "PublicWorksSites");
        final Class<?> design = Class.forName(PACKAGE + "PublicWorksSites$Design");
        final var designConstructor = design.getDeclaredConstructor(String.class, String.class, String.class, BlockPos.class, BlockPos.class);
        designConstructor.setAccessible(true);
        final Object bridge = designConstructor.newInstance(PACK, path, controller.getRotationMirror().name(), controllerAt.north(2).below(), deck.south(2).above(2));
        final Class<?> site = Class.forName(PACKAGE + "PublicWorksSites$Site");
        final var siteConstructor = site.getDeclaredConstructor(design, design);
        siteConstructor.setAccessible(true);
        method(sites, "put", int.class, BlockPos.class, site).invoke(method(sites, "get", ServerLevel.class).invoke(null, level),
          colony.getID(), controllerAt, siteConstructor.newInstance(bridge, null));
        final Class<?> works = Class.forName(PACKAGE + "PublicWorks");
        test.assertTrue(bridge.equals(method(works, "installedSite", IColony.class, ServerLevel.class, BlockPos.class)
          .invoke(null, colony, level, controllerAt)), "The test bridge controller must register as installed");
    }

    private static void topUp(final GameTestHelper test, final IColony colony, final BlockPos passage, final BlockPos destination)
      throws ReflectiveOperationException
    {
        final var signal = method(PathingStuckHandler.class, "tryUnstuck", PathNavigation.class);
        final var delay = PathingStuckHandler.class.getDeclaredField("delayToNextUnstuckAction");
        delay.setAccessible(true);
        for (int count = 0; count < 3; count++)
        {
            final var entity = civilian(colony, test.getLevel(), passage.north());
            final var nav = route(entity, passage, passage.south(), destination);
            final var handler = nav.getStuckHandler();
            delay.setInt(handler, 0);
            signal.invoke(handler, nav);
            nav.stop();
        }
    }

    private static AbstractEntityCitizen civilian(final IColony colony, final ServerLevel level, final BlockPos at)
    {
        final var data = colony.getCitizenManager().createAndRegisterCivilianData();
        // The staged approach can cross the GameTest's chunk edge. Spawn on the loaded fixture platform first.
        colony.getCitizenManager().spawnOrCreateCivilian(data, level, List.of(colony.getCenter()), true);
        final var entity = data.getEntity().orElseThrow(() -> new IllegalStateException("Native test citizen did not spawn on the central platform"));
        entity.setPos(at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
        entity.setNoAi(true);
        entity.setOnGround(true);
        return entity;
    }

    private static MinecoloniesAdvancedPathNavigate route(final AbstractEntityCitizen entity, final BlockPos passage,
      final BlockPos exit, final BlockPos destination)
    {
        final var nav = (MinecoloniesAdvancedPathNavigate) entity.getNavigation();
        nav.moveTo(new Path(List.of(new PathPointExtended(passage), new PathPointExtended(exit)), destination, true), 1.0);
        nav.updateNodeReferences();
        nav.setSafeDestinationPos(destination);
        return nav;
    }

    private static void setting(final IColony colony, final String key, final String value)
    {
        final String failure = ColonySettings.set(colony, ColonySettings.key(key), value, "GameTest", false);
        if (failure != null) { throw new IllegalStateException(failure); }
    }

    private static Method method(final Class<?> owner, final String name, final Class<?>... types) throws ReflectiveOperationException
    {
        final var method = owner.getDeclaredMethod(name, types);
        method.setAccessible(true);
        return method;
    }
}
