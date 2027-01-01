// GPL-3.0. This fixture is loaded only by the headless GameTest run.
package fixture;

import com.backwards.colonyautopilot.ColonySettings;
import com.ldtteam.structurize.api.RotationMirror;
import com.ldtteam.structurize.blueprints.v1.Blueprint;
import com.ldtteam.structurize.storage.StructurePacks;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.tileentities.AbstractTileEntityColonyBuilding;
import com.minecolonies.core.colony.Colony;
import com.mojang.authlib.GameProfile;
import net.minecraft.commands.CommandSource;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.lang.reflect.Method;
import java.util.Collection;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.ToIntFunction;
import java.util.concurrent.CompletableFuture;

@GameTestHolder("colonyautopilot_gametest")
@PrefixGameTestTemplate(false)
public final class NativeDistrictPlacementGameTests
{
    private static final String PACK = "Caledonia";
    private static final String BASE = "com.backwards.colonyautopilot.";
    private static final String OAK = "Medieval Oak";
    private static final String GUARD_PATH = "military/guard_post1.blueprint";
    private static final RotationMirror GUARD_ROTATION = RotationMirror.of(Rotation.CLOCKWISE_90, Mirror.NONE);

    @GameTest(template = "colony", batch = "colony_district_placement", timeoutTicks = 400)
    public static void nativePlotsUseManualPreferenceAndPreserveSafety(final GameTestHelper test)
    {
        if (StructurePacks.getStructurePack(PACK) == null)
        {
            test.runAfterDelay(10, () -> nativePlotsUseManualPreferenceAndPreserveSafety(test));
            return;
        }
        final ServerLevel level = test.getLevel();
        final BlockPos center = test.absolutePos(new BlockPos(3, 12, 3));
        final var manager = IColonyManager.getInstance();
        final var owner = FakePlayerFactory.get(level,
          new GameProfile(UUID.fromString("eab8f4a2-c5e8-49a4-be51-96a5561f97c1"), "DistrictPlacement"));
        owner.setPos(center.getX() + 0.5, center.getY(), center.getZ() + 0.5);
        final var colony = (Colony) manager.createColony(level, center, owner, "Disposable district placement", PACK);
        test.assertTrue(colony != null, "Could not create the disposable district placement colony");
        try
        {
            setting(test, colony, "growth.enabled", "false");
            setting(test, colony, "autoupgrade.enabled", "false");
            setting(test, colony, "growth.sitePaddingBlocks", "0");
            setting(test, colony, "planning.researchAware", "false");
            setting(test, colony, "planning.districts", "true");
            prepareGround(test, colony, center);
            level.setBlockAndUpdate(center, ModBlocks.blockHutTownHall.defaultBlockState());
            final var tile = (AbstractTileEntityColonyBuilding) level.getBlockEntity(center);
            tile.setStructurePack(StructurePacks.getStructurePack(PACK));
            tile.setBlueprintPath("fundamentals/townhall1.blueprint");
            tile.setSchematicCorners(center.offset(-2, -1, -2), center.offset(2, 2, 2));
            final var hall = colony.getServerBuildingManager().addNewBuilding(tile, level);
            test.assertTrue(hall != null, "Could not register the native Town Hall");
            hall.setBuildingLevel(1);
            hall.onUpgradeComplete(null, 1);

            final var selector = new Selector(colony);
            final BlockPos baseline = selector.select(null, List.of());
            test.assertTrue(baseline != null, "The native site selector did not find a baseline plot");
            verifyPlotRejection(test, colony, level, selector, baseline);
            final BlockPos west = center.offset(-12, 0, 4);
            final BlockPos east = center.offset(4, 0, 12);
            final BlockPos marker = inWestDistrict(center, baseline) ? east : west;
            test.assertTrue(command(level, colony, "set industrial " + coordinates(marker)) > 0,
              "The native operator could not designate a claimed industrial district");
            test.assertTrue(command(level, colony, "list " + coordinates(marker)) > 0,
              "The native district command could not list the designation");
            final var visitor = FakePlayerFactory.get(level,
              new GameProfile(UUID.fromString("56bcc151-ade5-44d0-8041-6d4d4c151f63"), "DistrictVisitor"));
            final var server = level.getServer();
            final var source = server.createCommandSourceStack().withLevel(level).withSource(CommandSource.NULL)
              .withEntity(visitor).withPermission(0);
            test.assertTrue(command(source, "set military " + coordinates(marker)) == 0,
              "An unauthorized native visitor changed a district");
            final BlockPos matching = selector.select(selector.preference(), List.of());
            test.assertTrue(matching != null && sameCell(center, marker, matching) && !matching.equals(baseline),
              "The native selector did not prefer the manual industrial district: baseline=" + baseline + ", selected=" + matching);

            level.setBlockAndUpdate(matching.below(), Blocks.MAGMA_BLOCK.defaultBlockState());
            final BlockPos safer = selector.select(selector.preference(), List.of());
            test.assertTrue(safer != null && !safer.equals(matching), "The preferred plot was kept after it acquired a hazardous surface");
            level.setBlockAndUpdate(matching.below(), Blocks.STONE.defaultBlockState());

            final var blocked = selector.rectangleForCell(center, marker);
            final BlockPos fallback = selector.select(selector.preference(), List.of(blocked));
            test.assertTrue(fallback != null && !sameCell(center, marker, fallback),
              "An occupied preferred district displaced the selector's clear fallback");
            protect(colony, level, blocked);
            final BlockPos protectedFallback = selector.select(selector.preference(), List.of());
            test.assertTrue(protectedFallback != null && !sameCell(center, marker, protectedFallback),
              "The preferred district overrode a real protected zone");
            test.assertTrue(selector.atPreferredSite(protectedFallback) != null && selector.atPreferredSite(matching) == null,
              "An explicit plot failed to use clear ground or bypassed an existing protected zone");
            test.assertTrue(command(level, colony, "clear " + coordinates(marker)) > 0 && selector.preference() == null,
              "Clearing a designation did not restore inferred site preferences");
            final var decisions = com.backwards.colonyautopilot.ColonyJournal.history(colony);
            test.assertTrue(decisions.stream().anyMatch(line -> line.contains("designated Industrial"))
                && decisions.stream().anyMatch(line -> line.contains("returned to inferred planning"))
                && decisions.stream().noneMatch(line -> line.contains("designated Military")),
              "Dashboard district history omitted native changes or recorded an unauthorized edit: " + decisions);
            test.succeed();
        }
        catch (final ReflectiveOperationException failure)
        {
            throw new IllegalStateException("Could not exercise the native site selector", failure);
        }
        finally
        {
            manager.deleteColonyByWorld(colony.getID(), false, level);
        }
    }

    private static void verifyPlotRejection(final GameTestHelper test, final IColony colony, final ServerLevel level,
      final Selector selector, final BlockPos baseline) throws ReflectiveOperationException
    {
        final var settings = Class.forName(BASE + "DashboardSiteSettings");
        final var change = method(settings, "changePlotRejection", IColony.class, BlockPos.class, boolean.class);
        test.assertTrue(change.invoke(null, colony, colony.getCenter(), true) != null
            && change.invoke(null, colony, baseline.offset(1024, 0, 1024), true) != null,
          "A native occupied or out-of-claim column was eligible for rejection");
        test.assertTrue(change.invoke(null, colony, baseline.above(7), true) == null, "A clear claimed plot could not be rejected");
        final BlockPos next = selector.select(null, List.of());
        test.assertTrue(next != null && (next.getX() != baseline.getX() || next.getZ() != baseline.getZ())
            && selector.atPreferredSite(baseline) == null,
          "Automatic search or a selected exact plot reused the rejected column");
        final var data = (SavedData) method(settings, "find", ServerLevel.class).invoke(null, level);
        final var tag = data.save(new CompoundTag(), level.registryAccess());
        final var decoded = (SavedData) method(settings, "load", CompoundTag.class, HolderLookup.Provider.class)
          .invoke(null, tag, level.registryAccess());
        test.assertTrue(tag.equals(decoded.save(new CompoundTag(), level.registryAccess())), "The exact rejected column did not round-trip through SavedData");
        test.assertTrue(change.invoke(null, colony, baseline.below(), false) == null && selector.atPreferredSite(baseline) != null,
          "Clearing the stored rejection did not reopen the same plot column");
    }

    @GameTest(template = "colony", batch = "colony_district_growth", timeoutTicks = 400)
    public static void nativeGrowthRegistersAResidenceInTheDesignatedDistrict(final GameTestHelper test)
    {
        if (StructurePacks.getStructurePack(PACK) == null)
        {
            test.runAfterDelay(10, () -> nativeGrowthRegistersAResidenceInTheDesignatedDistrict(test));
            return;
        }
        final var level = test.getLevel();
        final BlockPos center = test.absolutePos(new BlockPos(3, 12, 3));
        final var owner = FakePlayerFactory.get(level,
          new GameProfile(UUID.fromString("7772ad90-4b51-4f93-8b08-1b238ade849e"), "DistrictGrowth"));
        owner.setPos(center.getX() + 0.5, center.getY(), center.getZ() + 0.5);
        final var manager = IColonyManager.getInstance();
        final var colony = (Colony) manager.createColony(level, center, owner, "Disposable district growth", PACK);
        test.assertTrue(colony != null, "Could not create native district growth colony");
        boolean started = false;
        try
        {
            setting(test, colony, "growth.enabled", "false");
            setting(test, colony, "autoupgrade.enabled", "false");
            setting(test, colony, "growth.sitePaddingBlocks", "0");
            setting(test, colony, "growth.searchRadiusBlocks", "24");
            setting(test, colony, "growth.terraform", "false");
            setting(test, colony, "growth.buildPaths", "false");
            setting(test, colony, "growth.blueprintGroundOffset", "false");
            setting(test, colony, "planning.realisticProgression", "false");
            setting(test, colony, "assistance.generateHutItems", "true");
            setting(test, colony, "planning.districts", "true");
            prepareGround(test, colony, center);
            level.setBlockAndUpdate(center, ModBlocks.blockHutTownHall.defaultBlockState());
            final var tile = (AbstractTileEntityColonyBuilding) level.getBlockEntity(center);
            final var pack = StructurePacks.getStructurePack(PACK);
            tile.setStructurePack(pack);
            tile.setBlueprintPath("fundamentals/townhall1.blueprint");
            tile.setSchematicCorners(center.offset(-2, -1, -2), center.offset(2, 2, 2));
            final var hall = colony.getServerBuildingManager().addNewBuilding(tile, level);
            test.assertTrue(hall != null, "Could not register the native Hall before district growth");
            hall.setBuildingLevel(1);
            hall.onUpgradeComplete(null, 1);
            if(com.backwards.colonyautopilot.AutopilotConfig.survivalMode()){
                for(int slot=0;slot<3;slot++){
                    tile.getInventory().insertItem(slot,new net.minecraft.world.item.ItemStack(ModBlocks.blockHutHome),false);
                }
            }
            final BlockPos marker = center.offset(-13, 0, 12);
            test.assertTrue(command(level, colony, "set residential " + coordinates(marker)) == 1,
              "Could not designate the residential cell before placement");
            final var blueprint = StructurePacks.getBlueprintFuture(PACK, "fundamentals/residence1.blueprint", true, level.registryAccess());
            test.runAfterDelay(1, () -> finishGrowth(test, colony, owner, marker, blueprint, 0));
            started = true;
        }
        finally
        {
            if (!started)
            {
                manager.deleteColonyByWorld(colony.getID(), false, level);
            }
        }
    }

    private static void finishGrowth(final GameTestHelper test, final Colony colony, final net.minecraft.server.level.ServerPlayer owner, final BlockPos marker,
      final CompletableFuture<Blueprint> future, final int retries)
    {
        final var level = test.getLevel();
        boolean waiting = false;
        try
        {
            if (!future.isDone())
            {
                test.assertTrue(retries < 40, "Native Residence design did not load in time");
                test.runAfterDelay(5, () -> finishGrowth(test, colony, owner, marker, future, retries + 1));
                waiting = true;
                return;
            }
            final Blueprint blueprint = future.getNow(null);
            test.assertTrue(blueprint != null, "Pinned native Residence blueprint is missing");
            final var growth = Class.forName(BASE + "GrowthDirector");
            final var singleton = growth.getDeclaredField("instance");
            singleton.setAccessible(true);
            final var step = Class.forName(BASE + "GrowthDirector$ResolvedStep");
            final var create = step.getDeclaredConstructor(Block.class, String.class, int.class, int.class);
            create.setAccessible(true);
            final var pack = StructurePacks.getStructurePack(PACK);
            final var action = Class.forName("com.backwards.colonyautopilot.StrategicAction");
            final var place = method(growth, "completePlacement", IColony.class, ServerLevel.class, step, Block.class, pack.getClass(), Blueprint.class, action);
            final var residenceStep = create.newInstance(ModBlocks.blockHutHome, "Residence", 0, 1);
            place.invoke(singleton.get(null), colony, level, residenceStep, ModBlocks.blockHutHome, pack, blueprint, null);
            final var residences = colony.getServerBuildingManager().getBuildings().values().stream()
              .filter(building -> building.getBuildingType().getBuildingBlock() == ModBlocks.blockHutHome).toList();
            test.assertTrue(residences.size() == 1, "The real growth path did not register exactly one native Residence: " + residences);
            final BlockPos selected = residences.getFirst().getID();
            test.assertTrue(sameCell(colony.getCenter(), marker, selected) && level.getBlockState(selected).is(ModBlocks.blockHutHome),
              "Native growth did not place a Residence hut in the designated cell: " + selected);
            // Skip the play-time interval between the two independent placement scenarios, not any site or progression gate.
            final var placementTimes = growth.getDeclaredField("lastPlacement");
            placementTimes.setAccessible(true);
            final var colonyId = new com.minecolonies.api.items.component.ColonyId(colony.getID(), colony.getDimension());
            ((Map<?, ?>) placementTimes.get(singleton.get(null))).remove(colonyId);
            final var server = level.getServer();
            final var operator = server.createCommandSourceStack().withLevel(level).withSource(CommandSource.NULL).withEntity(owner).withPermission(2)
              .withPosition(net.minecraft.world.phys.Vec3.atCenterOf(colony.getCenter()));
            final var dispatcher = server.getCommands().getDispatcher();
            final String hut = "minecolonies:blockhutcitizen";
            final String plot = "colonyautopilot dashboard plot set " + hut + " ";
            test.assertTrue(dispatcher.execute(plot + coordinates(colony.getCenter()), operator) == 1, "Could not set a deliberately occupied exact plot");
            place.invoke(singleton.get(null), colony, level, residenceStep, ModBlocks.blockHutHome, pack, blueprint, null);
            test.assertTrue(colony.getServerBuildingManager().getBuildings().size() == 2, "Invalid plot spawned a hut at an alternate position");
            IBuilding registered = null;
            for (final var direction : Direction.Plane.HORIZONTAL)
            {
                // Some faces cannot fit the real blueprint's doorstep around the Town Hall and the existing Residence.
                final BlockPos exact = colony.getCenter().relative(direction, 24);
                test.assertTrue(dispatcher.execute(plot + coordinates(exact), operator) == 1, "Could not set the candidate exact plot at " + exact);
                final var sites = Class.forName(BASE + "DashboardSiteSettings");
                final var rejection = method(sites, "changePlotRejection", IColony.class, BlockPos.class, boolean.class);
                test.assertTrue(rejection.invoke(null, colony, exact.above(), true) == null, "Could not reject the preferred hut column");
                place.invoke(singleton.get(null), colony, level, residenceStep, ModBlocks.blockHutHome, pack, blueprint, null);
                test.assertTrue(colony.getServerBuildingManager().getBuildings().size() == 2, "Native growth registered a hut on a rejected column");
                test.assertTrue(rejection.invoke(null, colony, exact, false) == null, "Could not clear the preferred hut column rejection");
                place.invoke(singleton.get(null), colony, level, residenceStep, ModBlocks.blockHutHome, pack, blueprint, null);
                registered = colony.getServerBuildingManager().getBuildings().values().stream().filter(building ->
                  building.getID().getX() == exact.getX() && building.getID().getZ() == exact.getZ()).findFirst().orElse(null);
                if (registered != null)
                {
                    break;
                }
                test.assertTrue(colony.getServerBuildingManager().getBuildings().size() == 2, "A refused exact plot fell back to a different site");
            }
            test.assertTrue(registered != null && registered.getBuildingType().getBuildingBlock() == ModBlocks.blockHutHome,
              "No tested exact plot could register a native Residence");
            test.assertTrue(dispatcher.execute("colonyautopilot dashboard plot clear " + hut, operator) == 0,
              "Successfully placed hut did not consume its one-use override");
            test.succeed();
        }
        catch (final ReflectiveOperationException | com.mojang.brigadier.exceptions.CommandSyntaxException failure)
        {
            throw new IllegalStateException("The native growth placement call failed", failure);
        }
        finally
        {
            if (!waiting)
            {
                IColonyManager.getInstance().deleteColonyByWorld(colony.getID(), false, level);
            }
        }
    }

    @GameTest(template = "colony", batch = "colony_upgrade_footprints", timeoutTicks = 440)
    public static void nativeRotatedBlueprintReservesFutureSpaceAndReleasesItAfterRemoval(final GameTestHelper test)
    {
        if (StructurePacks.getStructurePack(OAK) == null)
        {
            test.runAfterDelay(10, () -> nativeRotatedBlueprintReservesFutureSpaceAndReleasesItAfterRemoval(test));
            return;
        }
        final var level = test.getLevel();
        final BlockPos center = test.absolutePos(new BlockPos(3, 12, 3));
        final var manager = IColonyManager.getInstance();
        final var owner = FakePlayerFactory.get(level,
          new GameProfile(UUID.fromString("dc9627ea-ec43-4685-96d2-0613eecf816c"), "FootprintsFixture"));
        owner.setPos(center.getX() + 0.5, center.getY(), center.getZ() + 0.5);
        final var colony = (Colony) manager.createColony(level, center, owner, "Disposable upgrade footprints", OAK);
        test.assertTrue(colony != null, "Could not create the native upgrade footprint colony");
        boolean started = false;
        try
        {
            setting(test, colony, "growth.enabled", "false");
            setting(test, colony, "autoupgrade.enabled", "false");
            setting(test, colony, "planning.reserveUpgradeFootprints", "true");
            prepareGround(test, colony, center);
            final var first = StructurePacks.getBlueprintFuture(OAK, GUARD_PATH, true, level.registryAccess());
            final var second = StructurePacks.getBlueprintFuture(OAK, "military/guard_post2.blueprint", true, level.registryAccess());
            final var third = StructurePacks.getBlueprintFuture(OAK, "military/guard_post3.blueprint", true, level.registryAccess());
            test.runAfterDelay(1, () -> verifyGuard(test, colony, center.east(12), first, second, third, 0));
            started = true;
        }
        finally
        {
            if (!started)
            {
                manager.deleteColonyByWorld(colony.getID(), false, level);
            }
        }
    }

    private static void verifyGuard(final GameTestHelper test, final Colony colony, final BlockPos anchor,
      final CompletableFuture<Blueprint> first, final CompletableFuture<Blueprint> second, final CompletableFuture<Blueprint> third,
      final int retries)
    {
        boolean waiting = false;
        final var level = test.getLevel();
        try
        {
            if (!first.isDone() || !second.isDone() || !third.isDone())
            {
                test.assertTrue(retries < 34, "Timed out while reading installed Medieval Oak guard schematics");
                test.runAfterDelay(5, () -> verifyGuard(test, colony, anchor, first, second, third, retries + 1));
                waiting = true;
                return;
            }
            final Blueprint initial = first.getNow(null);
            final Blueprint next = second.getNow(null);
            final Blueprint later = third.getNow(null);
            test.assertTrue(initial != null && next != null && later != null, "Installed Medieval Oak guard post family failed to load");
            final var firstBounds = rotatedBounds(initial, anchor);
            final var nextBounds = rotatedBounds(next, anchor);
            final var laterBounds = rotatedBounds(later, anchor);
            final Set<BlockPos> added = new HashSet<>(laterBounds);
            added.removeAll(firstBounds);
            added.removeAll(nextBounds);
            test.assertTrue(!added.isEmpty(), "The selected native blueprint did not expose an upgrade-only strip at level three");
            final BlockPos extension = added.stream().min(java.util.Comparator.comparingLong(BlockPos::asLong)).orElseThrow();
            IBuilding guard = colony.getServerBuildingManager().getBuilding(anchor);
            if (guard == null)
            {
                level.setBlockAndUpdate(anchor, ModBlocks.blockHutGuardTower.defaultBlockState());
                final var tile = (AbstractTileEntityColonyBuilding) level.getBlockEntity(anchor);
                tile.setStructurePack(StructurePacks.getStructurePack(OAK));
                tile.setBlueprintPath(GUARD_PATH);
                tile.setRotationMirror(GUARD_ROTATION);
                final var min = nextBounds.stream().reduce((a, b) -> new BlockPos(Math.min(a.getX(), b.getX()), anchor.getY() - 1, Math.min(a.getZ(), b.getZ()))).orElseThrow();
                final var max = nextBounds.stream().reduce((a, b) -> new BlockPos(Math.max(a.getX(), b.getX()), anchor.getY() + 4, Math.max(a.getZ(), b.getZ()))).orElseThrow();
                tile.setSchematicCorners(min, max);
                guard = colony.getServerBuildingManager().addNewBuilding(tile, level);
                test.assertTrue(guard != null, "Could not register the rotated native guard tower");
                guard.setRotationMirror(GUARD_ROTATION);
                guard.setBuildingLevel(2);
                guard.onUpgradeComplete(null, 2);
            }
            final var reservations = Class.forName(BASE + "UpgradeFootprints");
            final var existing = method(reservations, "existing", IColony.class);
            final var awaitingExisting = method(reservations, "awaitingExisting", IColony.class);
            final var proposed = method(reservations, "proposed", IColony.class, String.class, String.class, Block.class, Map.class);
            final var recorded = (List<?>) existing.invoke(null, colony);
            final var candidate = proposed.invoke(null, colony, OAK, GUARD_PATH, ModBlocks.blockHutGuardTower, Map.of(Direction.SOUTH, GUARD_ROTATION));
            // The asynchronous result can arrive after the standing survey for this tick was cached.
            if (Boolean.TRUE.equals(awaitingExisting.invoke(null, colony))
                  || Boolean.TRUE.equals(method(candidate.getClass(), "pending").invoke(candidate)))
            {
                test.assertTrue(retries < 65, "Timed out waiting for the production blueprint cache");
                test.runAfterDelay(5, () -> verifyGuard(test, colony, anchor, first, second, third, retries + 1));
                waiting = true;
                return;
            }
            test.assertTrue(recorded.size() == 1 && contains(recorded.getFirst(), extension),
              "The installed guard's rotated future strip was not reserved: " + recorded + ", expected " + extension);
            final var relative = (Map<?, ?>) method(candidate.getClass(), "relative").invoke(candidate);
            final Object footprint = relative.get(Direction.SOUTH);
            test.assertTrue(footprint != null && contains(footprint, extension.subtract(anchor)),
              "Proposed work did not reserve the rotated upgrade-only strip");
            final var selector = Class.forName(BASE + "SiteSelector");
            final var clear = method(selector, "futureFootprintClear", ServerLevel.class, IColony.class, BlockPos.class,
              footprint.getClass(), Collection.class);
            final Object protectedCell = rectangle(extension, extension);
            test.assertTrue(Boolean.TRUE.equals(clear.invoke(null, level, colony, anchor, footprint, List.of())),
              "The future footprint control should fit on loaded claimed terrain");
            test.assertTrue(Boolean.FALSE.equals(clear.invoke(null, level, colony, anchor, footprint, List.of(protectedCell))),
              "Site validation allowed a proposed upgrade strip to intersect an occupied plot");
            protect(colony, level, protectedCell);
            final var upgradeHold = method(reservations, "upgradeHold", IColony.class, IBuilding.class);
            final Object hold = upgradeHold.invoke(null, colony, guard);
            test.assertTrue(hold != null && hold.toString().contains("protected"), "An automated level-three upgrade was not held: " + hold);

            colony.getServerBuildingManager().removeBuilding(guard, Set.of());
            test.assertTrue(((List<?>) existing.invoke(null, colony)).isEmpty(), "Removing the native guard left a stale upgrade reservation");
            test.succeed();
        }
        catch (final ReflectiveOperationException failure)
        {
            throw new IllegalStateException("Could not exercise native upgrade footprint reservations", failure);
        }
        finally
        {
            if (!waiting)
            {
                IColonyManager.getInstance().deleteColonyByWorld(colony.getID(), false, level);
            }
        }
    }

    private static Set<BlockPos> rotatedBounds(final Blueprint blueprint, final BlockPos position)
    {
        final var result = new HashSet<BlockPos>();
        final var anchor = blueprint.getPrimaryBlockOffset();
        for (int x = 0; x < blueprint.getSizeX(); x++)
        {
            for (int z = 0; z < blueprint.getSizeZ(); z++)
            {
                result.add(position.offset(GUARD_ROTATION.applyToPos(new BlockPos(x - anchor.getX(), 0, z - anchor.getZ()))));
            }
        }
        return result;
    }

    private static boolean contains(final Object rectangle, final BlockPos position) throws ReflectiveOperationException
    {
        return Boolean.TRUE.equals(method(rectangle.getClass(), "intersects", int.class, int.class, int.class, int.class)
          .invoke(rectangle, position.getX(), position.getZ(), position.getX(), position.getZ()));
    }

    private static Object rectangle(final BlockPos minimum, final BlockPos maximum) throws ReflectiveOperationException
    {
        final var constructor = Class.forName(BASE + "SiteSelector$Footprint").getDeclaredConstructor(int.class, int.class, int.class, int.class);
        constructor.setAccessible(true);
        return constructor.newInstance(minimum.getX(), minimum.getZ(), maximum.getX(), maximum.getZ());
    }

    private static final class Selector
    {
        private final IColony colony;
        private final Object planner;
        private final Method preference;
        private final Method find;
        private final Method anchor;
        private final Method preferredSite;
        private final Map<Direction, Object> placements = new EnumMap<>(Direction.class);

        private Selector(final IColony colony) throws ReflectiveOperationException
        {
            this.colony = colony;
            final var selector = Class.forName(BASE + "SiteSelector");
            final var placement = Class.forName(BASE + "SiteSelector$Placement")
              .getDeclaredConstructor(int.class, int.class, int.class, int.class, int.class, int.class);
            placement.setAccessible(true);
            for (final Direction facing : Direction.Plane.HORIZONTAL)
            {
                placements.put(facing, placement.newInstance(3, 3, 1, 1, 0, 0));
            }
            final var plannerType = Class.forName(BASE + "DistrictPlanning");
            final var create = plannerType.getDeclaredConstructor();
            create.setAccessible(true);
            planner = create.newInstance();
            preference = method(plannerType, "preference", IColony.class, Block.class);
            find = method(selector, "findSite", ServerLevel.class, IColony.class, Map.class, Collection.class, Collection.class,
              List.class, List.class, boolean.class, BlockPos.class, int.class, boolean.class, boolean.class, boolean.class,
              boolean.class, Set.class, BlockPos.class, ToIntFunction.class);
            anchor = method(Class.forName(BASE + "SiteSelector$Result"), "anchor");
            preferredSite = method(selector, "atPreferredSite", ServerLevel.class, IColony.class, BlockPos.class, Map.class,
              Collection.class, Collection.class, boolean.class, boolean.class, boolean.class, boolean.class, Set.class, Map.class);
        }

        private Object preference() throws ReflectiveOperationException
        {
            return preference.invoke(planner, colony, ModBlocks.blockHutSawmill);
        }

        private BlockPos select(final Object districtPreference, final List<Object> exclusions) throws ReflectiveOperationException
        {
            final Object result = find.invoke(null, colony.getWorld(), colony, placements, exclusions, List.of(), List.of(), List.of(),
              false, null, 20, false, false, false, false, Set.of(), null, districtPreference);
            return result == null ? null : (BlockPos) anchor.invoke(result);
        }

        private BlockPos atPreferredSite(final BlockPos target) throws ReflectiveOperationException
        {
            final Object result = preferredSite.invoke(null, colony.getWorld(), colony, target, placements, List.of(), List.of(),
              false, false, false, false, Set.of(), Map.of());
            return result == null ? null : (BlockPos) anchor.invoke(result);
        }

        private Object rectangleForCell(final BlockPos origin, final BlockPos marker) throws ReflectiveOperationException
        {
            final int left = origin.getX() + 32 * Math.floorDiv(marker.getX() - origin.getX(), 32);
            final int front = origin.getZ() + 32 * Math.floorDiv(marker.getZ() - origin.getZ(), 32);
            return rectangle(new BlockPos(left, 0, front), new BlockPos(left + 31, 0, front + 31));
        }
    }

    private static void prepareGround(final GameTestHelper test, final Colony colony, final BlockPos center)
    {
        final ServerLevel level = test.getLevel();
        final var manager = IColonyManager.getInstance();
        final int radius = 31;
        for (int cx = (center.getX() - radius) >> 4; cx <= (center.getX() + radius) >> 4; cx++)
        {
            for (int cz = (center.getZ() - radius) >> 4; cz <= (center.getZ() + radius) >> 4; cz++)
            {
                final var chunk = level.getChunk(cx, cz);
                final ChunkPos pos = chunk.getPos();
                final var sample = new BlockPos(pos.getMinBlockX(), center.getY(), pos.getMinBlockZ());
                if (manager.getColonyByPosFromWorld(level, sample) == null)
                {
                    final var previous = manager.getClaimData(level.dimension(), pos);
                    final var claim = previous == null ? colony.claimNewChunk(pos) : previous;
                    claim.addColony(colony.getID(), chunk);
                    claim.setOwningColony(colony.getID(), chunk);
                }
                test.assertTrue(manager.getColonyByPosFromWorld(level, sample) == colony, "The fixture plot is outside the disposable claim");
            }
        }
        for (final BlockPos cell : BlockPos.betweenClosed(center.offset(-radius, -1, -radius), center.offset(radius, -1, radius)))
        {
            level.setBlock(cell, Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
        }
    }

    private static Method method(final Class<?> owner, final String name, final Class<?>... parameters) throws ReflectiveOperationException
    {
        final var result = owner.getDeclaredMethod(name, parameters);
        result.setAccessible(true);
        return result;
    }

    private static void protect(final IColony colony, final ServerLevel level, final Object rectangle) throws ReflectiveOperationException
    {
        final var zones = Class.forName(BASE + "ProtectedZones");
        final Object store = method(zones, "get", ServerLevel.class).invoke(null, level);
        method(zones, "add", int.class, rectangle.getClass()).invoke(store, colony.getID(), rectangle);
    }

    private static int command(final ServerLevel level, final IColony colony, final String args)
    {
        final var server = level.getServer();
        final var position = net.minecraft.world.phys.Vec3.atCenterOf(colony.getCenter());
        final var source = server.createCommandSourceStack().withLevel(level).withPosition(position).withSource(CommandSource.NULL);
        return command(source, args);
    }

    private static int command(final net.minecraft.commands.CommandSourceStack source, final String args)
    {
        try
        {
            return source.getServer().getCommands().getDispatcher().execute("colonyautopilot district " + args, source);
        }
        catch (final com.mojang.brigadier.exceptions.CommandSyntaxException failure)
        {
            throw new IllegalStateException("Could not run the registered district command", failure);
        }
    }

    private static void setting(final GameTestHelper test, final IColony colony, final String path, final String value)
    {
        test.assertTrue(ColonySettings.set(colony, ColonySettings.key(path), value, "GameTest", false) == null,
          "Could not set the fixture option " + path);
    }

    private static boolean inWestDistrict(final BlockPos origin, final BlockPos position)
    {
        return position.getX() < origin.getX() && position.getZ() >= origin.getZ();
    }

    private static boolean sameCell(final BlockPos origin, final BlockPos a, final BlockPos b)
    {
        return Math.floorDiv(a.getX() - origin.getX(), 32) == Math.floorDiv(b.getX() - origin.getX(), 32)
          && Math.floorDiv(a.getZ() - origin.getZ(), 32) == Math.floorDiv(b.getZ() - origin.getZ(), 32);
    }

    private static String coordinates(final BlockPos pos)
    {
        return pos.getX() + " " + pos.getY() + " " + pos.getZ();
    }
}
