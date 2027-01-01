// GPL-3.0. This fixture is loaded only by the headless GameTest run.
package fixture;

import com.backwards.colonyautopilot.ColonyDashboard;
import com.backwards.colonyautopilot.ColonySettings;
import com.ldtteam.structurize.api.RotationMirror;
import com.ldtteam.structurize.blueprints.v1.Blueprint;
import com.ldtteam.structurize.storage.StructurePackMeta;
import com.ldtteam.structurize.storage.StructurePacks;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.workorders.IBuilderWorkOrder;
import com.minecolonies.api.tileentities.AbstractTileEntityColonyBuilding;
import com.minecolonies.core.colony.Colony;
import com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingBuilder;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingMiner;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingTownHall;
import com.minecolonies.core.colony.workorders.WorkOrderBuilding;
import com.minecolonies.api.colony.workorders.WorkOrderType;
import com.minecolonies.core.tileentities.TileEntityRack;
import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.lang.reflect.Method;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.function.ToIntFunction;

@GameTestHolder("colonyautopilot_gametest")
@PrefixGameTestTemplate(false)
public final class NativeCoordinatedSiteGameTests
{
    private static final String PACK = "Caledonia";
    private static final String AUTOPILOT = "com.backwards.colonyautopilot.";
    private static final String RESIDENCE = "fundamentals/residence1.blueprint";
    private static final ResourceLocation HUT = ResourceLocation.parse("minecolonies:blockhutcitizen");

    private record Scene(Colony colony, ServerLevel level, BlockPos center, IBuilding hall)
    {
        void close()
        {
            IColonyManager.getInstance().deleteColonyByWorld(colony.getID(), false, level);
        }
    }

    @GameTest(template = "colony", batch = "a4_coordinated_site_dispatch", timeoutTicks = 5000)
    public static void coordinatedGrowthKeepsTheNativeKitAndEarthworkUntilTheSiteHasAnApproach(final GameTestHelper test)
    {
        final var pack = StructurePacks.getStructurePack(PACK);
        if (pack == null)
        {
            test.runAfterDelay(10, () -> coordinatedGrowthKeepsTheNativeKitAndEarthworkUntilTheSiteHasAnApproach(test));
            return;
        }
        final var scene = scene(test);
        try
        {
            final var coordinated = Class.forName(AUTOPILOT + "CoordinatedSites");
            final var enabled = method(coordinated, "enabled", IColony.class);
            test.assertTrue(Boolean.FALSE.equals(enabled.invoke(null, scene.colony())), "Coordinated sites changed existing colony defaults");
            setting(test, scene.colony(), "planning.coordinatedSites", "true");
            test.assertTrue(Boolean.TRUE.equals(enabled.invoke(null, scene.colony())), "Could not activate coordinated site planning");
            final var future = StructurePacks.getBlueprintFuture(PACK, RESIDENCE, true, scene.level().registryAccess());
            test.runAfterDelay(1, () -> finishDispatch(test, scene, pack, future, 0));
        }
        catch (final ReflectiveOperationException failure)
        {
            scene.close();
            throw new IllegalStateException("Could not activate the production spatial planner", failure);
        }
        catch (final RuntimeException | Error failure)
        {
            scene.close();
            throw failure;
        }
    }

    private static void finishDispatch(final GameTestHelper test, final Scene scene, final StructurePackMeta pack,
      final CompletableFuture<Blueprint> future, final int retries)
    {
        boolean waiting = false;
        try
        {
            if (!future.isDone() || !profilesReady(scene, pack))
            {
                // The headless runner advances ticks faster than real time, while
                // Structurize loads the files asynchronously. Keep a bounded wait
                // without turning ordinary IO contention into a planning failure.
                test.assertTrue(retries < 900, "The native Residence blueprint and upgrade profiles did not load in the disposable world; blueprint done="+future.isDone());
                test.runAfterDelay(5, () -> finishDispatch(test, scene, pack, future, retries + 1));
                waiting = true;
                return;
            }
            final var print = future.getNow(null);
            test.assertTrue(print != null, "The pinned Caledonia Residence blueprint is unavailable");
            verifyDispatch(test, scene, pack, print);
            test.succeed();
        }
        catch (final ReflectiveOperationException failure)
        {
            throw new IllegalStateException("Could not exercise the production spatial planner", failure);
        }
        finally
        {
            if (!waiting) { scene.close(); }
        }
    }

    private static boolean profilesReady(final Scene scene, final StructurePackMeta pack) throws ReflectiveOperationException
    {
        final var type = Class.forName(AUTOPILOT + "UpgradeFootprints");
        final var proposal = method(type, "proposed", IColony.class, String.class, String.class, Block.class, Map.class)
          .invoke(null, scene.colony(), pack.getName(), RESIDENCE, ModBlocks.blockHutHome, Map.of());
        final boolean pendingExisting = (boolean) method(type, "awaitingExisting", IColony.class).invoke(null, scene.colony());
        return !((boolean) method(proposal.getClass(), "pending").invoke(proposal)) && !pendingExisting;
    }

    private static void verifyDispatch(final GameTestHelper test, final Scene scene, final StructurePackMeta pack,
      final Blueprint print) throws ReflectiveOperationException
    {
        final var colony = scene.colony();
        final var level = scene.level();
        final var center = scene.center();
        final var coordinated = Class.forName(AUTOPILOT + "CoordinatedSites");

        final BlockPos rack = center.north(2);
        level.setBlockAndUpdate(rack, ModBlocks.blockRack.defaultBlockState());
        scene.hall().registerBlockPosition(level.getBlockState(rack), rack, level);
        final var growthType = Class.forName(AUTOPILOT + "GrowthDirector");
        final var hallStock = scene.hall().getTileEntity().getInventory();
        test.assertTrue(hallStock.insertItem(0, new ItemStack(ModBlocks.blockHutBuilder), false).isEmpty(),
          "Could not fund the registered Town Hall with a Builder kit");
        test.assertTrue(method(growthType, "hutSupply", IColony.class, Block.class).invoke(null, colony, ModBlocks.blockHutBuilder) != null
          && hallStock.extractItem(0, 1, false).is(ModBlocks.blockHutBuilder.asItem()),
          "A registered external rack hid or consumed the Builder kit in the Town Hall");
        final var kits = ((TileEntityRack) level.getBlockEntity(rack)).getInventory();
        test.assertTrue(kits.insertItem(0, new ItemStack(ModBlocks.blockHutHome), false).isEmpty(), "Could not stage one real hut kit");
        test.assertTrue(method(growthType, "hutSupply", IColony.class, Block.class).invoke(null, colony, ModBlocks.blockHutHome) != null,
          "The staged proof kit is not visible to native hut acquisition through the Town Hall");

        final BlockPos near = center.west(16);
        final BlockPos chosen = center.east(31);
        final BlockPos sentinel = near.south(2);
        level.setBlockAndUpdate(sentinel, Blocks.CHEST.defaultBlockState());
        final var protectedArea = rectangle(near.offset(-2, 0, -2), near.offset(2, 0, 2));
        protect(scene, protectedArea);
        final BlockPos mineAnchor = center.west(25).north(4);
        final var mine = (BuildingMiner) colony.getServerBuildingManager().getBuilding(mineAnchor);
        final BlockPos ladder = mine.getLadderLocation();
        final Class<?> footprintType = protectedArea.getClass();
        final Method contains = method(footprintType, "intersects", int.class, int.class, int.class, int.class);
        final List<?> areas = (List<?>) method(coordinated, "operatingAreas", IColony.class, ServerLevel.class).invoke(null, colony, level);
        boolean protectedShaft = false;
        for (final Object area : areas)
        {
            if ((boolean) contains.invoke(area, ladder.getX(), ladder.getZ(), ladder.getX(), ladder.getZ())) { protectedShaft = true; }
        }
        test.assertTrue(protectedShaft && level.getBlockState(ladder).is(Blocks.LADDER), "The native Mine's real shaft was missing from projected operating areas");

        for (int z = -11; z <= 11; z++)
        {
            for (int x = 15; x <= 17; x++)
            {
                level.setBlock(center.offset(x, -1, z), Blocks.DIRT_PATH.defaultBlockState(), Block.UPDATE_CLIENTS);
            }
        }
        final BlockPos preservedRoad = center.offset(16, -1, 0);
        verifyRoadPins(test, scene, preservedRoad);
        verifyAutomaticComparison(test, scene, pack, print);
        final BlockPos gentleSlope = chosen.east(2).south(2);
        level.setBlock(gentleSlope, Blocks.DIRT.defaultBlockState(), Block.UPDATE_CLIENTS);

        preferred(colony, near);
        dispatch(scene, pack, print);
        test.assertTrue(residence(colony) == null && kits.getStackInSlot(0).getCount() == 1
            && level.getBlockState(sentinel).is(Blocks.CHEST) && level.getBlockState(ladder).is(Blocks.LADDER),
          "A protected native plot spent the kit or changed player blocks or the Mine shaft");

        preferred(colony, chosen);
        final BlockState oldAnchor = level.getBlockState(chosen);
        for (int slot = 1; slot < kits.getSlots(); slot++) { kits.setStackInSlot(slot, new ItemStack(Items.COBBLESTONE, 64)); }
        final Consumer<BlockEvent.EntityPlaceEvent> deny = event -> {
            if (event.getLevel() == level && event.getPos().getX() == chosen.getX() && event.getPos().getZ() == chosen.getZ()
                  && event.getPlacedBlock().is(ModBlocks.blockHutHome))
            {
                // Fill only the vacated slot to force a saved refund instead of a direct return.
                kits.setStackInSlot(0, new ItemStack(Items.COBBLESTONE, 64));
                event.setCanceled(true);
            }
        };
        NeoForge.EVENT_BUS.addListener(deny);
        try { dispatch(scene, pack, print); }
        finally { NeoForge.EVENT_BUS.unregister(deny); }
        final var returns = Class.forName(AUTOPILOT + "HutKitReturns");
        final var waiting = method(returns, "waiting", IColony.class, ServerLevel.class);
        test.assertTrue(residence(colony) == null && level.getBlockState(chosen) == oldAnchor && kits.getStackInSlot(0).is(Items.COBBLESTONE)
              && (int) waiting.invoke(null, colony, level) == 1,
          "The denied placement did not restore its anchor and retain the exact paid hut item");
        final var returnData = (SavedData) method(returns, "get", ServerLevel.class).invoke(null, level);
        final CompoundTag pendingReturn = returnData.save(new CompoundTag(), level.registryAccess());
        final var loadedReturn = (SavedData) method(returns, "load", CompoundTag.class, HolderLookup.Provider.class)
          .invoke(null, pendingReturn, level.registryAccess());
        test.assertTrue(pendingReturn.equals(loadedReturn.save(new CompoundTag(), level.registryAccess())), "The exact refunded item changed on reload");
        kits.setStackInSlot(0, ItemStack.EMPTY);
        dispatch(scene, pack, print);
        final var residence = residence(colony);
        test.assertTrue(residence != null && residence.getID().getX() == chosen.getX() && residence.getID().getZ() == chosen.getZ(),
          "The existing-road plot did not register a native Residence at the selected position. Planner status: "
            + method(coordinated, "status", IColony.class).invoke(null, colony));
        test.assertTrue(kits.getStackInSlot(0).isEmpty() && (int) waiting.invoke(null, colony, level) == 0 && level.getBlockState(preservedRoad).is(Blocks.DIRT_PATH)
            && level.getBlockState(gentleSlope).is(Blocks.DIRT) && level.getBlockState(sentinel).is(Blocks.CHEST),
          "Coordinated dispatch spent the wrong kit, changed land directly, or modified the existing road");

        final var commitmentType = Class.forName(AUTOPILOT + "SpatialCommitments");
        final var get = method(commitmentType, "get", ServerLevel.class);
        final var find = method(commitmentType, "plan", IColony.class, BlockPos.class);
        final Object plan = find.invoke(null, colony, residence.getID());
        test.assertTrue(plan != null && residence.getID().equals(method(plan.getClass(), "site").invoke(plan)),
          "The placed native hut does not own an exact spatial commitment");
        final var route = (List<?>) method(plan.getClass(), "route").invoke(plan);
        final var join = (BlockPos) method(plan.getClass(), "join").invoke(plan);
        final Number cut = (Number) method(plan.getClass(), "cut").invoke(plan);
        final Number fill = (Number) method(plan.getClass(), "fill").invoke(plan);
        test.assertTrue(route.size() >= 2 && join != null && cut.longValue() + fill.longValue() > 0,
          "Expected a bounded approach and a positive earthwork estimate on the gently sloped plot: " + plan);
        final var sites = Class.forName(AUTOPILOT + "DashboardSiteSettings");
        test.assertTrue((level.getBlockState(join).is(Blocks.DIRT_PATH) || level.getBlockState(join.below()).is(Blocks.DIRT_PATH))
              && (boolean) method(sites, "pinnedRoadColumn", IColony.class, BlockPos.class).invoke(null, colony, join),
          "The viable site failed to reuse the pinned ground road: " + join);

        final var original = (SavedData) get.invoke(null, level);
        final var encoded = original.save(new CompoundTag(), level.registryAccess());
        final Object reloaded = method(commitmentType, "load", CompoundTag.class, HolderLookup.Provider.class)
          .invoke(null, encoded, level.registryAccess());
        final Object restored = method(commitmentType, "getPlan", int.class, BlockPos.class).invoke(reloaded, colony.getID(), residence.getID());
        test.assertTrue(plan.equals(restored), "The coordinated commitment changed when loaded from native SavedData NBT");

        final Method workHold = method(coordinated, "workHold", IColony.class, IBuilding.class);
        test.assertTrue(workHold.invoke(null, colony, residence) == null, "The completed site review immediately held its own native approach");
        final var map = ColonyDashboard.capture(colony).markers();
        test.assertTrue(map.stream().anyMatch(mark -> mark.kind().equals("terrain") && mark.detail().contains("estimated cut"))
              && map.stream().anyMatch(mark -> mark.kind().equals("entrance") && mark.position().equals(route.getFirst())
                && mark.detail().contains("Loaded approach verified"))
              && map.stream().anyMatch(mark -> mark.kind().equals("road_pin")),
          "The native map did not show the paid terrain estimate, checked entrance and compatible pinned road");
        final var blocked = (BlockPos) route.get(route.size() / 2);
        final var lower = level.getBlockState(blocked);
        final var upper = level.getBlockState(blocked.above());
        level.setBlockAndUpdate(blocked, Blocks.GLASS.defaultBlockState());
        level.setBlockAndUpdate(blocked.above(), Blocks.GLASS.defaultBlockState());
        test.assertTrue(workHold.invoke(null, colony, residence) != null && level.getBlockState(blocked).is(Blocks.GLASS),
          "An obstructed corridor was passed as usable or an adjacent player block was changed");
        test.assertTrue(!requestBuild(scene, residence) && residenceOrders(colony, residence).isEmpty(),
          "Autopilot filed a native work order through an obstructed corridor");
        level.setBlockAndUpdate(blocked, lower);
        level.setBlockAndUpdate(blocked.above(), upper);
        test.assertTrue(workHold.invoke(null, colony, residence) == null && plan.equals(find.invoke(null, colony, residence.getID())),
          "Restoring safe access changed or duplicated the original commitment");
        final boolean accepted = requestBuild(scene, residence);
        final var orders = residenceOrders(colony, residence);
        test.assertTrue(accepted && orders.size() == 1 && orders.getFirst().getWorkOrderType() == WorkOrderType.BUILD
            && orders.getFirst().getTargetLevel() == 1,
          "Restoring access failed to file exactly one native Residence level-one construction order");
        verifyExcavationGuard(test, scene, orders.getFirst(), gentleSlope);
        colony.getServerBuildingManager().removeBuilding(residence, Set.of());
        test.assertTrue(find.invoke(null, colony, residence.getID()) == null && level.getBlockState(preservedRoad).is(Blocks.DIRT_PATH),
          "Removing the native hut retained an orphaned commitment or erased the existing road");
    }

    private static void verifyRoadPins(final GameTestHelper test, final Scene scene, final BlockPos middle) throws ReflectiveOperationException
    {
        final var colony = scene.colony();
        final var level = scene.level();
        final var sites = Class.forName(AUTOPILOT + "DashboardSiteSettings");
        final var change = method(sites, "changeRoadPin", IColony.class, BlockPos.class, BlockPos.class, boolean.class);
        test.assertTrue(change.invoke(null, colony, middle, middle.above().north(), true) != null,
          "Native road pin validation admitted a nonlevel segment");
        for (int side = -1; side <= 1; side++)
        {
            final BlockPos first = middle.east(side).south(11);
            final BlockPos last = middle.east(side).north(11);
            test.assertTrue(change.invoke(null, colony, first, last, true) == null, "A verified native road could not be pinned");
        }
        final var data = (SavedData) method(sites, "find", ServerLevel.class).invoke(null, level);
        final CompoundTag encoded = data.save(new CompoundTag(), level.registryAccess());
        final var reloaded = (SavedData) method(sites, "load", CompoundTag.class, HolderLookup.Provider.class)
          .invoke(null, encoded, level.registryAccess());
        test.assertTrue(encoded.equals(reloaded.save(new CompoundTag(), level.registryAccess())),
          "A normalized player road pin changed across the save format");

        final BlockPos editable = middle.south(12);
        final BlockState original = level.getBlockState(editable);
        level.setBlockAndUpdate(editable, Blocks.DIRT_PATH.defaultBlockState());
        final var roads = Class.forName(AUTOPILOT + "VillagePaths");
        final var erase = method(roads, "erase", ServerLevel.class, IColony.class, List.class, java.util.Set.class, java.util.Set.class);
        final var left = (List<?>) erase.invoke(null, level, colony, List.of(middle, editable), java.util.Set.of(), java.util.Set.of());
        test.assertTrue(left.equals(List.of(middle)) && level.getBlockState(middle).is(Blocks.DIRT_PATH)
              && !level.getBlockState(editable).is(Blocks.DIRT_PATH),
          "Native road cleanup changed a pinned lane or failed to remove the unpinned seam");
        level.setBlockAndUpdate(editable, original);
        final BlockPos first = middle.north(11);
        final BlockPos last = middle.south(11);
        test.assertTrue(change.invoke(null, colony, first, last, false) == null && change.invoke(null, colony, last, first, true) == null,
          "A road pin could not be cleared using normalized endpoints and restored");
    }

    private static void verifyAutomaticComparison(final GameTestHelper test, final Scene scene, final StructurePackMeta pack,
      final Blueprint print) throws ReflectiveOperationException
    {
        final var level = scene.level();
        final var colony = scene.colony();
        final var origin = scene.center().east(16);
        final var near = origin.east(12);
        final var far = origin.east(16);
        final Class<?> ground = Class.forName(AUTOPILOT + "BlueprintGround");
        print.setRotationMirror(RotationMirror.NONE, level);
        final int groundOffset = (int) method(ground, "placementOffset", Blueprint.class).invoke(null, print);
        final Object front = method(ground, "front", Blueprint.class, int.class).invoke(null, print, groundOffset);
        test.assertTrue(front != null, "Caledonia Residence lost its inferred exterior entrance");
        final Direction side = (Direction) method(front.getClass(), "side").invoke(front);
        final Rotation turns = Rotation.values()[(4 + Direction.NORTH.get2DDataValue() - side.get2DDataValue()) % 4];
        final var rotation = RotationMirror.of(turns, Mirror.NONE);
        print.setRotationMirror(rotation, level);
        final BlockPos offset = print.getPrimaryBlockOffset();
        final var door = ((BlockPos) method(front.getClass(), "doorOffset").invoke(front)).rotate(turns);
        final var placementType = Class.forName(AUTOPILOT + "SiteSelector$Placement");
        final var placementConstructor = placementType.getDeclaredConstructor(int.class, int.class, int.class, int.class, int.class, int.class);
        placementConstructor.setAccessible(true);
        final Map<Direction, Object> placements = Map.of(Direction.NORTH,
          placementConstructor.newInstance(print.getSizeX(), print.getSizeZ(), offset.getX(), offset.getZ(), door.getX(), door.getZ()));
        final var rotations = Map.of(Direction.NORTH, rotation);
        final var footprints = Class.forName(AUTOPILOT + "UpgradeFootprints");
        final Object proposal = method(footprints, "proposed", IColony.class, String.class, String.class, Block.class, Map.class)
          .invoke(null, colony, pack.getName(), RESIDENCE, ModBlocks.blockHutHome, rotations);
        final Object future = method(proposal.getClass(), "relative").invoke(proposal);
        final BlockPos start = near.subtract(offset);
        final Map<BlockPos, BlockState> terrain = new LinkedHashMap<>();
        for (int x = 0; x < Math.min(4, print.getSizeX()); x++)
        {
            for (int z = 1; z < print.getSizeZ() - 1 && terrain.size() < 12; z++)
            {
                final BlockState cell = print.getBlockState(new BlockPos(x, offset.getY(), z));
                if (cell == null || cell.is(Blocks.DIRT) || cell.is(com.ldtteam.structurize.blocks.ModBlocks.blockSubstitution.get())
                  || cell.is(com.ldtteam.structurize.blocks.ModBlocks.blockFluidSubstitution.get())) { continue; }
                final var at = start.offset(x, offset.getY(), z);
                terrain.put(at, level.getBlockState(at));
                level.setBlock(at, Blocks.DIRT.defaultBlockState(), Block.UPDATE_CLIENTS);
            }
        }
        try
        {
            test.assertTrue(terrain.size() >= 8, "Could not stage a modest authored cut on the near lot: " + terrain.size());
            final var searchType = Class.forName(AUTOPILOT + "CoordinatedSites$Search");
            final var makeSearch = searchType.getDeclaredConstructor(IColony.class, ServerLevel.class, Map.class, Map.class, Map.class,
              Blueprint.class, ResourceLocation.class, String.class, int.class, front.getClass(), Collection.class, BlockPos.class);
            makeSearch.setAccessible(true);
            final Object search = makeSearch.newInstance(colony, level, placements, rotations, future, print, HUT, pack.getName(), 0, front, List.of(), null);
            final var resultType = Class.forName(AUTOPILOT + "SiteSelector$Result");
            final Method anchor = method(resultType, "anchor");
            final Method score = method(searchType, "score", resultType);
            final Map<BlockPos, Integer> comparisons = new LinkedHashMap<>();
            final ToIntFunction<Object> compare = candidate -> {
                try
                {
                    final var at = (BlockPos) anchor.invoke(candidate);
                    if (!at.equals(near) && !at.equals(far)) { return Integer.MAX_VALUE; }
                    final int cost = (int) score.invoke(search, candidate);
                    comparisons.put(at, cost);
                    return cost;
                }
                catch (final ReflectiveOperationException failure)
                {
                    throw new IllegalStateException("Could not score the native candidate geometry", failure);
                }
            };
            final Method find = method(Class.forName(AUTOPILOT + "SiteSelector"), "findSite", ServerLevel.class, IColony.class,
              Map.class, Collection.class, Collection.class, List.class, List.class, boolean.class, BlockPos.class, int.class,
              boolean.class, boolean.class, boolean.class, boolean.class, Set.class, BlockPos.class, ToIntFunction.class, Map.class, ToIntFunction.class);
            final Object selection = find.invoke(null, level, colony, placements, List.of(), List.of(), List.of(), List.of(), false, null,
              40, false, false, false, false, Set.of(), origin, null, future, compare);
            final int nearCost = comparisons.getOrDefault(near, Integer.MAX_VALUE);
            final int farCost = comparisons.getOrDefault(far, Integer.MAX_VALUE);
            test.assertTrue(nearCost < Integer.MAX_VALUE && farCost < nearCost && selection != null && far.equals(anchor.invoke(selection)),
              "The native controlled candidates should prefer the farther natural road plot over slopes: " + comparisons
              + ", planner reason " + method(searchType, "reason").invoke(search));

            setting(test, colony, "planning.coordinatedTerrain", "preserve");
            final Object preserve = makeSearch.newInstance(colony, level, placements, rotations, future, print, HUT, pack.getName(), 0, front, List.of(), null);
            final var makeCandidate = resultType.getDeclaredConstructor(BlockPos.class, Direction.class);
            makeCandidate.setAccessible(true);
            test.assertTrue((int) score.invoke(preserve, makeCandidate.newInstance(far, Direction.NORTH)) < Integer.MAX_VALUE
                && (int) score.invoke(preserve, makeCandidate.newInstance(near, Direction.NORTH)) == Integer.MAX_VALUE,
              "Preserve Terrain should admit the natural viable lot and reject the same nearer lot with native surface cuts");
            setting(test, colony, "planning.coordinatedTerrain", "balanced");
        }
        finally
        {
            terrain.forEach((at, state) -> level.setBlock(at, state, Block.UPDATE_CLIENTS));
        }
    }

    private static void verifyExcavationGuard(final GameTestHelper test, final Scene scene, final WorkOrderBuilding order,
      final BlockPos target) throws ReflectiveOperationException
    {
        final var level = scene.level();
        final BuildingBuilder builder = (BuildingBuilder) scene.colony().getServerBuildingManager().getBuilding(scene.center().north(13));
        final Method guard = method(Class.forName(AUTOPILOT + "SpatialWorkSafety"), "excavationBlocked",
          BuildingBuilder.class, IBuilderWorkOrder.class, BlockPos.class);
        final var old = level.getBlockState(target);
        test.assertTrue(old.is(Blocks.DIRT) && !(boolean) guard.invoke(null, builder, order, target),
          "The native excavation guard refused approved natural dirt in the blueprint plot");
        level.setBlockAndUpdate(target, Blocks.CHEST.defaultBlockState());
        final var chest = (ChestBlockEntity) level.getBlockEntity(target);
        chest.setItem(0, new ItemStack(Items.DIAMOND));
        test.assertTrue((boolean) guard.invoke(null, builder, order, target) && chest.getItem(0).is(Items.DIAMOND),
          "The native excavation guard failed to hold for a newly placed inventory inside the blueprint plot");
        level.setBlockAndUpdate(target, old);
    }

    private static IBuilding residence(final IColony colony)
    {
        return colony.getServerBuildingManager().getBuildings().values().stream().filter(building ->
          building.getBuildingType().getBuildingBlock() == ModBlocks.blockHutHome).findFirst().orElse(null);
    }

    private static List<WorkOrderBuilding> residenceOrders(final IColony colony, final IBuilding residence)
    {
        return colony.getWorkManager().getWorkOrdersOfType(WorkOrderBuilding.class).stream()
          .filter(order -> order.getLocation().equals(residence.getID())).toList();
    }

    private static boolean requestBuild(final Scene scene, final IBuilding residence) throws ReflectiveOperationException
    {
        final Class<?> growthType = Class.forName(AUTOPILOT + "GrowthDirector");
        final var growth = method(growthType, "active").invoke(null);
        final var field = growthType.getDeclaredField("upgrades");
        field.setAccessible(true);
        final Object upgrades = field.get(growth);
        final Class<?> actionType = Class.forName(AUTOPILOT + "StrategicAction");
        final Object action = method(actionType, "upgrade", BlockPos.class, ResourceLocation.class, int.class)
          .invoke(null, residence.getID(), HUT, 1);
        return (boolean) method(upgrades.getClass(), "request", IColony.class, ServerLevel.class, IBuilding.class, boolean.class, actionType)
          .invoke(upgrades, scene.colony(), scene.level(), residence, false, action);
    }

    private static void dispatch(final Scene scene, final StructurePackMeta pack, final Blueprint blueprint) throws ReflectiveOperationException
    {
        final Class<?> growthType = Class.forName(AUTOPILOT + "GrowthDirector");
        final var growth = method(growthType, "active").invoke(null);
        final Class<?> stepType = Class.forName(AUTOPILOT + "GrowthDirector$ResolvedStep");
        final var constructor = stepType.getDeclaredConstructor(Block.class, String.class, int.class, int.class);
        constructor.setAccessible(true);
        final Object step = constructor.newInstance(ModBlocks.blockHutHome, "Residence", 0, 1);
        method(growthType, "completePlacement", IColony.class, ServerLevel.class, stepType, Block.class, StructurePackMeta.class,
          Blueprint.class, Class.forName(AUTOPILOT + "StrategicAction"))
          .invoke(growth, scene.colony(), scene.level(), step, ModBlocks.blockHutHome, pack, blueprint, null);
    }

    private static void preferred(final IColony colony, final BlockPos at) throws ReflectiveOperationException
    {
        method(Class.forName(AUTOPILOT + "DashboardSiteSettings"), "setPlot", IColony.class, ResourceLocation.class, BlockPos.class)
          .invoke(null, colony, HUT, at);
    }

    private static Object rectangle(final BlockPos minimum, final BlockPos maximum) throws ReflectiveOperationException
    {
        final var constructor = Class.forName(AUTOPILOT + "SiteSelector$Footprint").getDeclaredConstructor(int.class, int.class, int.class, int.class);
        constructor.setAccessible(true);
        return constructor.newInstance(minimum.getX(), minimum.getZ(), maximum.getX(), maximum.getZ());
    }

    private static void protect(final Scene scene, final Object rectangle) throws ReflectiveOperationException
    {
        final var zones = Class.forName(AUTOPILOT + "ProtectedZones");
        final var store = method(zones, "get", ServerLevel.class).invoke(null, scene.level());
        method(zones, "add", int.class, rectangle.getClass()).invoke(store, scene.colony().getID(), rectangle);
    }

    private static Scene scene(final GameTestHelper test)
    {
        final ServerLevel level = test.getLevel();
        final BlockPos center = test.absolutePos(new BlockPos(6, 12, 6));
        final var owner = FakePlayerFactory.get(level, new GameProfile(UUID.fromString("fa405877-04bb-48a7-88b8-96b840953a84"),
          "SpatialPlanningTest"));
        owner.setPos(center.getX() + 0.5, center.getY(), center.getZ() + 0.5);
        final var manager = IColonyManager.getInstance();
        final var colony = (Colony) manager.createColony(level, center, owner, "Disposable coordinated sites", PACK);
        test.assertTrue(colony != null, "Could not create the disposable spatial planning colony");
        try
        {
            setting(test, colony, "growth.enabled", "false");
            setting(test, colony, "autoupgrade.enabled", "false");
            setting(test, colony, "growth.sitePaddingBlocks", "0");
            setting(test, colony, "growth.buildPaths", "false");
            setting(test, colony, "growth.terraform", "false");
            setting(test, colony, "growth.lightVillage", "false");
            setting(test, colony, "growth.blueprintGroundOffset", "false");
            setting(test, colony, "planning.reserveUpgradeFootprints", "false");
            setting(test, colony, "planning.constructionPreflight", "false");
            setting(test, colony, "planning.realisticProgression", "true");
            setting(test, colony, "assistance.generateHutItems", "false");
            setting(test, colony, "providence.enabled", "false");
            prepareGround(test, colony, center);
            final var hall = hut(test, colony, center, ModBlocks.blockHutTownHall, "fundamentals/townhall1.blueprint");
            final var automaticMoveIn = colony.getSettings().getSetting(BuildingTownHall.MOVE_IN);
            if (automaticMoveIn.getValue()) { automaticMoveIn.trigger(); }
            final BlockPos builderPos = center.north(13);
            final var builder = hut(test, colony, builderPos, ModBlocks.blockHutBuilder, "fundamentals/builder1.blueprint");
            final BlockPos mineAt = center.west(25).north(4);
            final BuildingMiner mine = (BuildingMiner) hut(test, colony, mineAt, ModBlocks.blockHutMiner, "fundamentals/miner1.blueprint");
            mine.getTileEntity().setPositionedTags(Map.of(new BlockPos(2, 0, 0), List.of("ladder"), new BlockPos(1, 0, 0), List.of("cobble")));
            final var ladder = mine.getLadderLocation();
            test.assertTrue(ladder != null, "Could not stage the Mine's supported native ladder marker");
            level.setBlock(ladder.south(), Blocks.COBBLESTONE.defaultBlockState(), Block.UPDATE_CLIENTS);
            level.setBlock(ladder, Blocks.LADDER.defaultBlockState(), Block.UPDATE_CLIENTS);
            final var worker = colony.getCitizenManager().createAndRegisterCivilianData();
            worker.setSaturation(ICitizenData.MAX_SATURATION);
            colony.getCitizenManager().spawnOrCreateCivilian(worker, level, List.of(builderPos.south()), true);
            test.assertTrue(builder.getModule(WorkerBuildingModule.class).assignCitizen(worker), "Could not staff a real native Builder's Hut");
            return new Scene(colony, level, center, hall);
        }
        catch (final RuntimeException | Error failure)
        {
            manager.deleteColonyByWorld(colony.getID(), false, level);
            throw failure;
        }
    }

    private static IBuilding hut(final GameTestHelper test, final Colony colony, final BlockPos anchor, final Block block, final String path)
    {
        final var level = test.getLevel();
        level.setBlockAndUpdate(anchor, block.defaultBlockState());
        final var tile = (AbstractTileEntityColonyBuilding) level.getBlockEntity(anchor);
        tile.setStructurePack(StructurePacks.getStructurePack(PACK));
        tile.setBlueprintPath(path);
        tile.setSchematicCorners(anchor.offset(-2, -1, -2), anchor.offset(2, 2, 2));
        final var building = colony.getServerBuildingManager().addNewBuilding(tile, level);
        test.assertTrue(building != null, "Could not register native hut " + path);
        building.setBuildingLevel(1);
        building.onUpgradeComplete(null, 1);
        return building;
    }

    static void prepareGround(final GameTestHelper test, final Colony colony, final BlockPos center)
    {
        final ServerLevel level = test.getLevel();
        final var manager = IColonyManager.getInstance();
        final int radius = 48;
        for (int x = (center.getX() - radius) >> 4; x <= (center.getX() + radius) >> 4; x++)
        {
            for (int z = (center.getZ() - radius) >> 4; z <= (center.getZ() + radius) >> 4; z++)
            {
                final var chunk = level.getChunk(x, z);
                final var position = chunk.getPos();
                final var sample = new BlockPos(position.getMinBlockX(), center.getY(), position.getMinBlockZ());
                if (manager.getColonyByPosFromWorld(level, sample) == null)
                {
                    final var known = manager.getClaimData(level.dimension(), position);
                    final var claim = known == null ? colony.claimNewChunk(position) : known;
                    claim.addColony(colony.getID(), chunk);
                    claim.setOwningColony(colony.getID(), chunk);
                }
                test.assertTrue(manager.getColonyByPosFromWorld(level, sample) == colony,
                  "The spatial fixture needs loaded and owned chunks around the test site");
            }
        }
        for (final BlockPos block : BlockPos.betweenClosed(center.offset(-radius, -2, -radius), center.offset(radius, -2, radius)))
        {
            level.setBlock(block, Blocks.DIRT.defaultBlockState(), Block.UPDATE_CLIENTS);
            level.setBlock(block.above(), Blocks.GRASS_BLOCK.defaultBlockState(), Block.UPDATE_CLIENTS);
        }
    }

    private static void setting(final GameTestHelper test, final IColony colony, final String key, final String value)
    {
        test.assertTrue(ColonySettings.set(colony, ColonySettings.key(key), value, "GameTest", false) == null,
          "Could not set fixture option " + key);
    }

    private static Method method(final Class<?> owner, final String name, final Class<?>... parameters) throws ReflectiveOperationException
    {
        final var result = owner.getDeclaredMethod(name, parameters);
        result.setAccessible(true);
        return result;
    }
}
