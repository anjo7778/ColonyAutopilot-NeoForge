// GPL-3.0. This class is loaded only by the headless GameTest run.
package fixture;

import com.backwards.colonyautopilot.ColonySettings;
import com.backwards.colonyautopilot.GrowthDirector;
import com.backwards.colonyautopilot.NativeForestryTeams;
import com.ldtteam.structurize.storage.StructurePacks;
import com.minecolonies.api.IMinecoloniesAPI;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.workorders.WorkOrderType;
import com.minecolonies.api.eventbus.events.colony.buildings.BuildingConstructionModEvent;
import com.minecolonies.api.tileentities.AbstractTileEntityColonyBuilding;
import com.minecolonies.api.util.StatsUtil;
import com.minecolonies.api.util.constant.StatisticsConstants;
import com.minecolonies.core.colony.Colony;
import com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingLumberjack;
import com.minecolonies.core.colony.jobs.JobLumberjack;
import com.minecolonies.core.colony.workorders.WorkOrderBuilding;
import com.minecolonies.core.entity.ai.workers.util.Tree;
import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.List;
import java.util.UUID;

@GameTestHolder("colonyautopilot_gametest")
@PrefixGameTestTemplate(false)
public final class NativeForestryTeamGameTests
{
    private static final String PACK = "Minecolonies Original";
    private record Forester(BuildingLumberjack hut, ICitizenData citizen) {}

    @GameTest(template = "colony", batch = "a3_forester_commissioning", timeoutTicks = 400)
    public static void foresterCommissioningChecksNativeToolsAndFreshTimber(final GameTestHelper test)
    {
        if (StructurePacks.getStructurePack(PACK) == null)
        {
            test.runAfterDelay(10, () -> foresterCommissioningChecksNativeToolsAndFreshTimber(test));
            return;
        }
        final var level = test.getLevel();
        final BlockPos center = test.absolutePos(new BlockPos(4, 3, 4));
        final var colonies = IColonyManager.getInstance();
        final var owner = FakePlayerFactory.get(level, new GameProfile(UUID.fromString("20ab2df6-667b-451b-b2d3-c3d21794cc43"),
          "ForesterCommission"));
        owner.setPos(center.getX() + 0.5, center.getY(), center.getZ() + 0.5);
        final var colony = colonies.createColony(level, center, owner, "Disposable Forester commissioning", PACK);
        test.assertTrue(colony != null, "Could not create the Forester commissioning colony");
        try
        {
            setting(test, colony, "growth.enabled", "false");
            setting(test, colony, "autoupgrade.enabled", "false");
            setting(test, colony, "production.workplaceCommissioning", "true");
            final var forester = staff(test, colony, center.east(4), center);
            final var worker = forester.citizen();
            worker.setSaturation(ICitizenData.MAX_SATURATION);
            final BlockPos timber = center.east(7).south(6);
            ensureClaim(test, colony, timber);
            final var oak = tree(test, level, timber);
            forester.hut().setRestrictedArea(timber.offset(-2, -1, -2), timber.offset(2, 6, 2));
            ((JobLumberjack) worker.getJob()).setTree(oak);
            StatsUtil.trackStat(forester.hut(), StatisticsConstants.TREE_CUT, 2);
            postRepair(forester.hut(), 301);
            final var waiting = GrowthDirector.planningStatus(colony);
            test.assertTrue(waiting.stream().anyMatch(line -> line.contains("needs a compatible axe"))
              && waiting.stream().anyMatch(line -> line.contains("0 with verified new output")),
              "A poorly equipped Forester or historical harvest counted as commissioned: " + waiting);

            worker.getInventory().setStackInSlot(0, new ItemStack(Items.WOODEN_AXE));
            worker.getInventory().setStackInSlot(1, new ItemStack(Items.OAK_SAPLING));
            postRepair(forester.hut(), 302);
            final var armed = GrowthDirector.planningStatus(colony);
            test.assertTrue(armed.stream().anyMatch(line -> line.contains("native timber selected"))
              && armed.stream().anyMatch(line -> line.contains("0 with verified new output")),
              "A loaded native oak and exact tools did not wait for observed work: " + armed);
            StatsUtil.trackStat(forester.hut(), StatisticsConstants.TREE_CUT, 1);
            test.runAfterDelay(105, () -> {
                try
                {
                    final var after = GrowthDirector.planningStatus(colony);
                    test.assertTrue(after.stream().anyMatch(line -> line.contains("1 with verified new output")),
                      "Fresh native Forester evidence did not update commissioning: " + after);
                    test.succeed();
                }
                finally { colonies.deleteColonyByWorld(colony.getID(), false, level); }
            });
        }
        catch (final RuntimeException | Error failure)
        {
            colonies.deleteColonyByWorld(colony.getID(), false, level);
            throw failure;
        }
    }

    private static void postRepair(final BuildingLumberjack hut, final int id)
    {
        final var repair = WorkOrderBuilding.create(WorkOrderType.REPAIR, hut);
        repair.setID(id);
        IMinecoloniesAPI.getInstance().getEventBus().post(new BuildingConstructionModEvent(hut, repair));
    }

    @GameTest(template = "colony", batch = "colony_native_forestry", timeoutTicks = 400)
    public static void nativeTreeClaimsGuardIndependentForesterZones(final GameTestHelper test)
    {
        if (StructurePacks.getStructurePack(PACK) == null)
        {
            test.runAfterDelay(10, () -> nativeTreeClaimsGuardIndependentForesterZones(test));
            return;
        }
        final var level = test.getLevel();
        final BlockPos center = test.absolutePos(new BlockPos(3, 3, 3));
        final var manager = IColonyManager.getInstance();
        final var owner = FakePlayerFactory.get(level,
          new GameProfile(UUID.fromString("1a652e75-51d6-4397-93fa-83433912e24f"), "ForestryFixture"));
        owner.setPos(center.getX() + 0.5, center.getY(), center.getZ() + 0.5);
        final IColony colony = manager.createColony(level, center, owner, "Native Forestry Zones", PACK);
        test.assertTrue(colony != null, "Could not create the disposable forestry colony");
        try
        {
            setting(test, colony, "cooperation.enabled", "true");
            setting(test, colony, "cooperation.forestry", "true");
            setting(test, colony, "cooperation.serverTickLimitMs", "200");
            setting(test, colony, "growth.enabled", "false");
            setting(test, colony, "autoupgrade.enabled", "false");
            final var west = staff(test, colony, center.west(4).north(6), center.west());
            final var east = staff(test, colony, center.east(4).north(6), center.east());
            final BlockPos westTree = center.west(7).south(16);
            final BlockPos eastTree = center.east(7).south(16);
            west.hut().setRestrictedArea(westTree.offset(-2, -1, -2), westTree.offset(2, 8, 2));
            east.hut().setRestrictedArea(eastTree.offset(-2, -1, -2), eastTree.offset(2, 8, 2));
            ensureClaim(test, colony, westTree);
            ensureClaim(test, colony, eastTree);
            final var first = tree(test, level, westTree);
            final var second = tree(test, level, eastTree);
            final var orchardEdge = tree(test, level, westTree.south(5));
            review(colony);
            test.assertTrue(NativeForestryTeams.managed(west.hut(), west.citizen()) && NativeForestryTeams.managed(east.hut(), east.citizen()),
              "Distinct native restricted Forester huts did not enter cooperative review");
            test.assertTrue(NativeForestryTeams.allowTree(west.hut(), west.citizen(), first), "West native Forester could not claim its own tree");
            test.assertTrue(NativeForestryTeams.allowTree(east.hut(), east.citizen(), second), "East native Forester could not claim its own tree");
            test.assertTrue(!NativeForestryTeams.allowTree(west.hut(), west.citizen(), second)
                  && !NativeForestryTeams.allowTree(west.hut(), west.citizen(), orchardEdge),
              "A native tree claim included a neighbor's zone or crossed its own restricted boundary");
            test.assertTrue(NativeForestryTeams.safeTargets(west.hut(), west.citizen(), first, false),
              "Expected native log could not be selected");
            final BlockPos target = first.peekNextLog();
            level.setBlockAndUpdate(target, Blocks.GLASS.defaultBlockState());
            test.assertTrue(!NativeForestryTeams.safeTargets(west.hut(), west.citizen(), first, false)
                  && level.getBlockState(target).is(Blocks.GLASS), "The Forester would still break a player's replacement block");
            level.setBlockAndUpdate(target, Blocks.OAK_LOG.defaultBlockState());
            level.setBlockAndUpdate(westTree, Blocks.OAK_SAPLING.defaultBlockState());
            test.assertTrue(!NativeForestryTeams.safeTargets(west.hut(), west.citizen(), first, true),
              "The Forester would replant over an existing sapling of the same species");

            final var third = staff(test, colony, center.north(9), center.north());
            review(colony);
            test.assertTrue(!NativeForestryTeams.managed(west.hut(), west.citizen())
                  && !NativeForestryTeams.managed(third.hut(), third.citizen()), "An unrestricted coworker could race a managed tree claim");
            third.hut().setRestrictedArea(westTree.offset(-1, -1, -1), westTree.offset(1, 8, 1));
            review(colony);
            test.assertTrue(!NativeForestryTeams.managed(east.hut(), east.citizen()), "Overlapping manually restricted Foresters forced partial cooperation");

            setting(test, colony, "cooperation.forestry", "false");
            review(colony);
            test.assertTrue(!NativeForestryTeams.managed(west.hut(), west.citizen())
                  && NativeForestryTeams.allowTree(west.hut(), west.citizen(), orchardEdge)
                  && west.hut().shouldRestrict() && east.hut().shouldRestrict(), "Turning off cooperation changed native zone settings");
            test.succeed();
        }
        finally
        {
            manager.deleteColonyByWorld(colony.getID(), false, level);
        }
    }

    private static Tree tree(final GameTestHelper test, final ServerLevel level, final BlockPos root)
    {
        level.setBlockAndUpdate(root.below(), Blocks.DIRT.defaultBlockState());
        for (int y = 0; y < 4; y++)
        {
            level.setBlockAndUpdate(root.above(y), Blocks.OAK_LOG.defaultBlockState());
        }
        for (final BlockPos leaf : BlockPos.betweenClosed(root.offset(-1, 4, -1), root.offset(1, 4, 1)))
        {
            level.setBlockAndUpdate(leaf, Blocks.OAK_LEAVES.defaultBlockState());
        }
        final var tree = new Tree(level, root, null);
        test.assertTrue(tree.isTree() && !tree.getSapling().isEmpty(), "MineColonies did not recognize the test oak");
        tree.findLogs(level, null);
        test.assertTrue(tree.hasLogs() && !tree.getStumpLocations().isEmpty(), "MineColonies did not analyze real tree logs and stumps");
        return tree;
    }

    private static void ensureClaim(final GameTestHelper test, final IColony colony, final BlockPos root)
    {
        final var level = test.getLevel();
        final var manager = IColonyManager.getInstance();
        for (final BlockPos pos : List.of(root.north().west(), root.north().east(), root.south().west(), root.south().east()))
        {
            final var chunkPos = new ChunkPos(pos);
            final var chunk = level.getChunk(chunkPos.x, chunkPos.z);
            if (manager.getColonyByPosFromWorld(level, pos) == null)
            {
                final var existing = manager.getClaimData(level.dimension(), chunkPos);
                final var claim = existing == null ? ((Colony) colony).claimNewChunk(chunkPos) : existing;
                claim.addColony(colony.getID(), chunk);
                claim.setOwningColony(colony.getID(), chunk);
            }
            test.assertTrue(manager.getColonyByPosFromWorld(level, pos) == colony, "Oak position is outside the disposable colony");
        }
    }

    private static Forester staff(final GameTestHelper test, final IColony colony, final BlockPos pos, final BlockPos spawn)
    {
        final var level = test.getLevel();
        level.setBlockAndUpdate(pos.below(), Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(pos, ModBlocks.blockHutLumberjack.defaultBlockState());
        final var tile = (AbstractTileEntityColonyBuilding) level.getBlockEntity(pos);
        tile.setStructurePack(StructurePacks.getStructurePack(PACK));
        tile.setBlueprintPath("fundamentals/lumberjack1.blueprint");
        tile.setSchematicCorners(pos.offset(-1, 0, -1), pos.offset(1, 2, 1));
        final var hut = (BuildingLumberjack) colony.getServerBuildingManager().addNewBuilding(tile, level);
        test.assertTrue(hut != null, "Could not register a real Forester's Hut");
        hut.setBuildingLevel(1);
        hut.onUpgradeComplete(null, 1);
        level.setBlockAndUpdate(spawn.below(), Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(spawn, Blocks.AIR.defaultBlockState());
        level.setBlockAndUpdate(spawn.above(), Blocks.AIR.defaultBlockState());
        final var citizen = colony.getCitizenManager().createAndRegisterCivilianData();
        colony.getCitizenManager().spawnOrCreateCivilian(citizen, level, List.of(spawn), true);
        final var module = hut.getModule(WorkerBuildingModule.class);
        test.assertTrue(module.assignCitizen(citizen) && citizen.getJob() instanceof JobLumberjack,
          "Could not employ a real native Forester");
        return new Forester(hut, citizen);
    }

    private static void setting(final GameTestHelper test, final IColony colony, final String key, final String value)
    {
        test.assertTrue(ColonySettings.set(colony, ColonySettings.key(key), value, "GameTest", false) == null, "Could not set " + key);
    }

    private static void review(final IColony colony)
    {
        try
        {
            final var method = NativeForestryTeams.class.getDeclaredMethod("review", IColony.class);
            method.setAccessible(true);
            method.invoke(null, colony);
        }
        catch (final ReflectiveOperationException failure)
        {
            throw new IllegalStateException("Could not run forestry review in the disposable colony", failure);
        }
    }
}
