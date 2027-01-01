// GPL-3.0. This class is loaded only by the headless GameTest run.
package fixture;

import com.backwards.colonyautopilot.ColonySettings;
import com.backwards.colonyautopilot.MineTeamStaffing;
import com.ldtteam.structurize.api.RotationMirror;
import com.ldtteam.structurize.storage.StructurePacks;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.buildings.HiringMode;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.jobs.ModJobs;
import com.minecolonies.api.colony.requestsystem.requestable.Stack;
import com.minecolonies.api.entity.ai.statemachine.states.AIWorkerState;
import com.minecolonies.api.tileentities.AbstractTileEntityColonyBuilding;
import com.minecolonies.api.util.InventoryUtils;
import com.minecolonies.api.util.Vec2i;
import com.minecolonies.core.colony.Colony;
import com.minecolonies.core.colony.buildings.modules.BuildingModules;
import com.minecolonies.core.colony.buildings.modules.MinerLevelManagementModule;
import com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingMiner;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingTownHall;
import com.minecolonies.core.colony.jobs.JobMiner;
import com.minecolonies.core.colony.workorders.WorkOrderMiner;
import com.minecolonies.core.entity.ai.workers.util.MineNode;
import com.minecolonies.core.entity.ai.workers.util.MinerLevel;
import com.mojang.authlib.GameProfile;
import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LadderBlock;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.lang.reflect.Method;
import java.lang.reflect.Field;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@GameTestHolder("colonyautopilot_gametest")
@PrefixGameTestTemplate(false)
public final class NativeMineBranchGameTests
{
    private static final String PACK = "Minecolonies Original";
    private static final BlockPos LADDER = new BlockPos(2, 0, 0);
    private static final BlockPos COBBLE = new BlockPos(1, 0, 0);

    private record Miner(BuildingMiner hut, ICitizenData citizen, MinerLevelManagementModule levels, MinerLevel branchLevel) {}
    private record Probe(Method review, Method status, Method work, Method tick)
    {
        void step(final IColony colony, final Miner helper) throws ReflectiveOperationException
        {
            review.invoke(null, colony);
            final Object reservation = lease(helper);
            if (reservation != null)
            {
                final BlockPos stand = (BlockPos) reservation.getClass().getMethod("stand").invoke(reservation);
                final var entity = helper.citizen().getEntity().orElseThrow();
                entity.setDeltaMovement(Vec3.ZERO);
                entity.setPos(stand.getX() + 0.5, stand.getY(), stand.getZ() + 0.5);
                tick.invoke(((JobMiner) helper.citizen().getJob()).getWorkerAI());
            }
        }

        Object report(final IColony colony) throws ReflectiveOperationException
        {
            return status.invoke(null, colony);
        }

        Object lease(final Miner helper) throws ReflectiveOperationException
        {
            return work.invoke(null, helper.citizen());
        }

        void refresh(final IColony colony) throws ReflectiveOperationException
        {
            review.invoke(null, colony);
        }
    }

    @GameTest(template = "colony", batch = "colony_native_mine_branch", timeoutTicks = 500)
    public static void nativeMinersCoordinateAnExposedOreInACompletedBranch(final GameTestHelper test)
    {
        nativeBranchCase(test, false);
    }

    @GameTest(template = "colony", batch = "a3_same_hut_mine_branch", timeoutTicks = 650)
    public static void sameHutMineCrewRespectsTheNativeCursorAndDemand(final GameTestHelper test)
    {
        nativeBranchCase(test, true);
    }

    private static void nativeBranchCase(final GameTestHelper test, final boolean sameHut)
    {
        if (StructurePacks.getStructurePack(PACK) == null)
        {
            test.runAfterDelay(10, () -> nativeBranchCase(test, sameHut));
            return;
        }
        final ServerLevel level = test.getLevel();
        final BlockPos center = unclaimedCenter(test);
        final var manager = IColonyManager.getInstance();
        final var owner = FakePlayerFactory.get(level,
          new GameProfile(UUID.fromString(sameHut ? "047d58ba-48a9-4ec1-9587-226e51b6e6fc" : "3e4094a6-0f25-4ec5-9890-298eab6a273e"), "MineBranchTest"));
        owner.setPos(center.getX() + 0.5, center.getY(), center.getZ() + 0.5);
        final var colony = manager.createColony(level, center, owner, "Headless native Mine branch", PACK);
        test.assertTrue(colony instanceof Colony, "Native Mine fixture did not register a colony");
        final Set<ChunkPos> tickets = new HashSet<>();
        boolean scheduled = false;
        try
        {
            colony.getPackageManager().getCloseSubscribers().add(owner);
            setting(test, colony, "growth.enabled", "false");
            setting(test, colony, "autoupgrade.enabled", "false");
            setting(test, colony, "cooperation.enabled", "true");
            setting(test, colony, "cooperation.reviewTicks", "20");
            setting(test, colony, "cooperation.serverTickLimitMs", "200");
            setting(test, colony, "cooperation.mineBranches", "true");
            setting(test, colony, "providence.enabled", "false");
            final BlockPos hostHut = center.west(19).north(16);
            final BlockPos helperHut = center.east(20).south(12);
            final BlockPos tunnel = hostHut.east(19).south(14).below(8);
            claim(test, (Colony) colony, tickets, center.offset(-23, 0, -23), center.offset(24, 0, 16));
            final var townHall = hut(test, colony, ModBlocks.blockHutTownHall, center, "fundamentals/townhall");
            final var moveIn = colony.getSettings().getSetting(BuildingTownHall.MOVE_IN);
            if (moveIn.getValue())
            {
                moveIn.trigger();
            }
            prepareTunnel(level, tunnel);
            final BlockPos ore = tunnel.east(2).above();
            final BlockPos protectedOre = tunnel.west(2).above();
            level.setBlockAndUpdate(ore, Blocks.COAL_ORE.defaultBlockState());
            level.setBlockAndUpdate(protectedOre, Blocks.COAL_ORE.defaultBlockState());
            protect(colony, level, protectedOre);
            final Miner host = staff(test, colony, hostHut, hostHut.south(), tunnel.getY());
            final Miner helper;
            if (sameHut)
            {
                final var workers = host.hut().getModule(BuildingModules.MINER_WORK);
                final var quarriers = host.hut().getModule(BuildingModules.QUARRIER_WORK);
                test.assertTrue(workers.getModuleMax() == 1 && quarriers.getModuleMax() == 1, "Mine workers received native extra seats by default");
                setting(test, colony, "cooperation.sameHutMineTeams", "true");
                final int[] limits = {1, 1, 1, 2, 3, 4};
                for (int tier = 1; tier < limits.length; tier++)
                {
                    host.hut().setBuildingLevel(tier);
                    test.assertTrue(workers.getModuleMax() == limits[tier] && quarriers.getModuleMax() == 1,
                      "The native Mine or Quarry module had the wrong crew cap at level " + tier);
                }
                host.hut().setBuildingLevel(3);
                host.hut().onUpgradeComplete(null, 3);
                helper = new Miner(host.hut(), assignMiner(test, colony, host.hut(), ore.west()), host.levels(), host.branchLevel());
                test.assertTrue(workers.isFull() && workers.getFirstCitizen() == host.citizen()
                      && !MineTeamStaffing.assistant(host.citizen()) && MineTeamStaffing.assistant(helper.citizen()),
                  "The native primary did not retain the first Mine seat or the assistant could take its cursor");
            }
            else
            {
                helper = staff(test, colony, helperHut, ore.west(), tunnel.getY());
            }
            final var parent = host.branchLevel().getLadderNode();
            test.assertTrue(Math.floorMod(tunnel.getX() - parent.getX(), 7) == 0 && Math.floorMod(tunnel.getZ() - parent.getZ(), 7) == 0,
              "Fixture branch did not use the native seven-block node grid");
            final var branch = new MineNode(tunnel.getX(), tunnel.getZ(), new Vec2i(parent.getX(), parent.getZ()));
            branch.setStyle(MineNode.NodeType.TUNNEL);
            branch.setStatus(MineNode.NodeStatus.COMPLETED);
            branch.setRotationMirror(RotationMirror.NONE);
            installCompletedNode(host.branchLevel(), branch);
            final var nativeNode = host.branchLevel().getNodes().values().stream()
              .filter(node -> node.getStatus() == MineNode.NodeStatus.AVAILABLE
                && (Math.abs(node.getX() - tunnel.getX()) > 12 || Math.abs(node.getZ() - tunnel.getZ()) > 12))
              .findFirst().orElseThrow();
            host.levels().setActiveNode(nativeNode);
            test.assertTrue(nativeNode != null && nativeNode != branch && nativeNode.getStatus() != MineNode.NodeStatus.COMPLETED,
              "Fixture has no separate active native branch");
            final var nativeSite = new BlockPos(nativeNode.getX(), tunnel.getY(), nativeNode.getZ());
            BuildingMiner.initStructure(nativeNode, nativeSite, host.hut(), level, (JobMiner) host.citizen().getJob());
            test.assertTrue(host.hut().getWorkOrder() instanceof WorkOrderMiner, "Native host Mine did not start its own order");
            final var order = (WorkOrderMiner) host.hut().getWorkOrder();
            // The host remains employed, equipped and eligible. Keep its independent order stable while testing the helper's action.
            host.citizen().getEntity().orElseThrow().setNoAi(true);
            final var teams = Class.forName("com.backwards.colonyautopilot.NativeMineTeams");
            final var review = teams.getMethod("review", IColony.class);
            final var status = teams.getMethod("status", IColony.class);
            final var helperJob = (JobMiner) helper.citizen().getJob();
            helperJob.createAI();
            helper.citizen().getEntity().orElseThrow().setNoAi(true);
            helper.citizen().getEntity().orElseThrow().setNoGravity(true);
            final var tick = helperJob.getWorkerAI().getClass().getDeclaredMethod("startWorkingAtOwnBuilding");
            tick.setAccessible(true);
            final var probe = new Probe(review, status, teams.getMethod("work", ICitizenData.class), tick);
            if (sameHut)
            {
                probe.refresh(colony);
                test.assertTrue(probe.lease(helper) == null && level.getBlockState(ore).is(Blocks.COAL_ORE)
                      && probe.tick.invoke(helperJob.getWorkerAI()) == AIWorkerState.START_WORKING,
                  "Unrequested ore or the primary's native cursor attracted the same-hut assistant");
                final var request = townHall.createRequest(new Stack(new ItemStack(Items.COAL_ORE, 1)), true);
                test.assertTrue(colony.getRequestManager().getRequestForToken(request) != null, "The native ore request did not register");
            }
            final ItemStack equipment = helper.citizen().getInventory().extractItem(0, 1, false);
            test.assertTrue(equipment.is(Items.STONE_PICKAXE), "Fixture lost its assigned tool");
            probe.refresh(colony);
            test.assertTrue(probe.lease(helper) == null && level.getBlockState(ore).is(Blocks.COAL_ORE)
                  && extractedItems(helper) == 0,
              "A native helper attempted unpaid ore work without a pickaxe");
            test.assertTrue(helper.citizen().getInventory().insertItem(0, equipment, false).isEmpty(), "Fixture could not restore the original pickaxe");
            helper.citizen().getEntity().orElseThrow().getInventoryCitizen().setHeldItem(InteractionHand.MAIN_HAND, 0);
            setting(test, colony, "cooperation.mineBranches", "false");
            probe.refresh(colony);
            test.assertTrue(probe.lease(helper) == null && level.getBlockState(ore).is(Blocks.COAL_ORE)
                  && equipment.getDamageValue() == 0 && extractedItems(helper) == 0,
              "Opting out did not preserve ordinary native Mine work");
            setting(test, colony, "cooperation.mineBranches", "true");
            verifyGeometry(test, colony, teams, host, helper, tunnel, ore);
            probe.refresh(colony);
            final Object lease = probe.lease(helper);
            test.assertTrue(lease != null, "Native planner declined the verified configured ore: " + probe.report(colony));
            final BlockPos stand = (BlockPos) lease.getClass().getMethod("stand").invoke(lease);
            final var entity = helper.citizen().getEntity().orElseThrow();
            entity.setPos(stand.getX() + 0.5, stand.getY(), stand.getZ() + 0.5);
            final var ray = level.clip(new ClipContext(entity.getEyePosition(), Vec3.atCenterOf(ore), ClipContext.Block.COLLIDER,
              ClipContext.Fluid.NONE, entity));
            test.assertTrue(ray.getType() == HitResult.Type.BLOCK && ray.getBlockPos().equals(ore),
              "The selected fixture stand could not see the unmodified ore face: " + ray.getBlockPos());
            awaitOre(test, colony, tickets, host, helper, order, branch, ore, protectedOre, probe, sameHut, 0);
            scheduled = true;
        }
        catch (final ReflectiveOperationException failure)
        {
            LogUtils.getLogger().error("Native Mine fixture setup failed", failure);
            throw new IllegalStateException("Could not initialize the native Mine branch adapter: " + failure.getCause(), failure);
        }
        catch (final RuntimeException failure)
        {
            LogUtils.getLogger().error("Native Mine fixture setup failed", failure);
            throw failure;
        }
        finally
        {
            if (!scheduled)
            {
                cleanup(colony, level, tickets);
            }
        }
    }

    private static void verifyGeometry(final GameTestHelper test, final IColony colony, final Class<?> teams, final Miner host,
      final Miner helper, final BlockPos center, final BlockPos ore) throws ReflectiveOperationException
    {
        final var level = test.getLevel();
        test.assertTrue(center.getY() >= Math.max(host.hut().getDepthLimit(level), helper.hut().getDepthLimit(level)),
          "Prepared test branch is below the native Miners' allowed depth");
        final var safe = teams.getDeclaredMethod("safeWork", IColony.class, ServerLevel.class, BlockPos.class, BlockPos.class);
        final var clearance = teams.getDeclaredMethod("clearOfNativeExcavation", IColony.class, BlockPos.class);
        final var exposed = teams.getDeclaredMethod("exposedOre", IColony.class, ServerLevel.class, BlockPos.class, BlockPos.class);
        final var buildings = teams.getDeclaredMethod("clearOfBuildings", IColony.class, Class.forName("com.backwards.colonyautopilot.NativeMineTeams$Work"));
        safe.setAccessible(true);
        clearance.setAccessible(true);
        exposed.setAccessible(true);
        buildings.setAccessible(true);
        test.assertTrue(Boolean.TRUE.equals(safe.invoke(null, colony, level, ore, ore.west())),
          "Controlled branch ore did not pass the native safety screening for its stand cell");
        test.assertTrue(Boolean.TRUE.equals(clearance.invoke(null, colony, center)),
          "Controlled native order intersects the completed branch");
        final var work = exposed.invoke(null, colony, level, center, ore.west());
        test.assertTrue(work != null && work.getClass().getMethod("ore").invoke(work).equals(ore),
          "Controlled ore was not found through the production branch matcher: " + work);
        test.assertTrue(Boolean.TRUE.equals(buildings.invoke(null, colony, work)),
          "Mine fixture ore lies inside a registered building volume");
    }

    private static void installCompletedNode(final MinerLevel floor, final MineNode node) throws ReflectiveOperationException
    {
        // The native read-only node map is backed by this saved state. Model a branch built before the fixture starts.
        final Field nodes = MinerLevel.class.getDeclaredField("nodes");
        nodes.setAccessible(true);
        @SuppressWarnings("unchecked")
        final var finished = (Map<Vec2i, MineNode>) nodes.get(floor);
        finished.put(new Vec2i(node.getX(), node.getZ()), node);
    }

    private static void awaitOre(final GameTestHelper test, final IColony colony, final Set<ChunkPos> tickets, final Miner host, final Miner helper,
      final WorkOrderMiner order, final MineNode branch, final BlockPos ore, final BlockPos protectedOre, final Probe probe, final boolean sameHut,
      final int waits)
    {
        final var level = test.getLevel();
        boolean scheduled = false;
        try
        {
            probe.step(colony, helper);
            test.assertTrue(level.getBlockState(protectedOre).is(Blocks.COAL_ORE), "Native helper excavated a protected deposit");
            test.assertTrue(branch.getStatus() == MineNode.NodeStatus.COMPLETED, "Cooperation rewrote native branch completion");
            test.assertTrue(host.hut().getWorkOrder() == order && host.hut().getID().equals(order.getClaimedBy())
              && colony.getWorkManager().getWorkOrder(order.getID()) == order, "The active native host Mine order changed ownership");
            test.assertTrue(helper.citizen().getWorkBuilding() == helper.hut() && helper.citizen().getJob() instanceof JobMiner,
              "Helper lost its original native Mine job");
            // This native Miner uses a Silk Touch copy for ore drops even when the actual held pickaxe is unenchanted.
            final int output = InventoryUtils.getItemCountInItemHandler(helper.citizen().getInventory(), Items.COAL_ORE);
            if (level.isEmptyBlock(ore) && output > 0)
            {
                test.assertTrue(output == 1 && extractedItems(helper) == 1 && colony.getWorkManager().getWorkOrdersOfType(WorkOrderMiner.class).size() == 1,
                  "An extra ore drop or branch work order appeared");
                test.assertTrue(colony.getStatisticsManager().getStatTotal("ores_mined") == 1 && probe.report(colony).toString().contains("1 ore extracted"),
                  "The helper did not verify one real native ore action");
                test.assertTrue(helper.citizen().getInventory().getStackInSlot(0).getDamageValue() > 0, "Native mining did not wear the helper's pickaxe");
                if (sameHut)
                {
                    verifyRosterAfterOptOut(test, colony, host, helper, order, probe);
                }
                test.succeed();
                return;
            }
            test.assertTrue(waits < 35, "No paid native branch ore: helper " + helper.citizen().getEntity().orElseThrow().blockPosition()
              + " with " + ((JobMiner) helper.citizen().getJob()).getWorkerAI().getState() + ", coal ore items=" + output + ", report=" + probe.report(colony)
              + ", native order=" + helper.hut().getWorkOrder() + ", ore=" + ore + ", branch depth=" + host.branchLevel().getDepth()
              + ", depth limits=" + host.hut().getDepthLimit(level) + "/" + helper.hut().getDepthLimit(level));
            test.runAfterDelay(10, () -> awaitOre(test, colony, tickets, host, helper, order, branch, ore, protectedOre, probe, sameHut, waits + 1));
            scheduled = true;
        }
        catch (final ReflectiveOperationException failure)
        {
            LogUtils.getLogger().error("Native Mine fixture action failed", failure);
            throw new IllegalStateException("Could not invoke the native Mine branch adapter: " + failure.getCause(), failure);
        }
        catch (final RuntimeException failure)
        {
            LogUtils.getLogger().error("Native Mine fixture action failed", failure);
            throw failure;
        }
        finally
        {
            if (!scheduled)
            {
                cleanup(colony, level, tickets);
            }
        }
    }

    private static void verifyRosterAfterOptOut(final GameTestHelper test, final IColony colony, final Miner host, final Miner helper,
      final WorkOrderMiner order, final Probe probe) throws ReflectiveOperationException
    {
        final var workers = host.hut().getModule(BuildingModules.MINER_WORK);
        final var originalNode = host.levels().getActiveNode();
        final var saved = new CompoundTag();
        workers.serializeNBT(test.getLevel().registryAccess(), saved);
        setting(test, colony, "cooperation.mineTeamLevel3", "1");
        test.assertTrue(workers.getAssignedCitizen().size() == 2 && workers.getModuleMax() == 1,
          "Lowering the Mine crew limit removed a native worker");
        workers.removeCitizen(helper.citizen());
        setting(test, colony, "cooperation.sameHutMineTeams", "false");
        workers.deserializeNBT(test.getLevel().registryAccess(), saved);
        final var helperJob = (JobMiner) helper.citizen().getJob();
        helperJob.createAI();
        test.assertTrue(workers.getAssignedCitizen().equals(List.of(host.citizen(), helper.citizen()))
              && helper.citizen().getWorkBuilding() == host.hut() && MineTeamStaffing.assistant(helper.citizen())
              && probe.tick.invoke(helperJob.getWorkerAI()) == AIWorkerState.START_WORKING
              && helperJob.getWorkerAI().loadRequirements() == AIWorkerState.START_WORKING
              && host.hut().getWorkOrder() == order && host.levels().getActiveNode() == originalNode,
          "Restoring an opted-out Mine crew lost a native worker or ceded the primary's work order or cursor");
    }

    private static int extractedItems(final Miner helper)
    {
        return InventoryUtils.getItemCountInItemHandler(helper.citizen().getInventory(), Items.COAL_ORE)
          + InventoryUtils.getItemCountInItemHandler(helper.citizen().getInventory(), Items.COAL);
    }

    private static Miner staff(final GameTestHelper test, final IColony colony, final BlockPos pos, final BlockPos spawn, final int depth)
    {
        final var hut = (BuildingMiner) hut(test, colony, ModBlocks.blockHutMiner, pos, "fundamentals/miner");
        final var level = test.getLevel();
        final var tile = hut.getTileEntity();
        tile.setRotationMirror(RotationMirror.NONE);
        tile.setPositionedTags(Map.of(LADDER, List.of("ladder"), COBBLE, List.of("cobble")));
        test.assertTrue(hut.getLadderLocation() != null && hut.getCobbleLocation() != null, "Native Mine lacks fixture shaft metadata");
        for (int y = depth; y <= hut.getLadderLocation().getY(); y++)
        {
            final BlockPos ladder = hut.getLadderLocation().atY(y);
            level.setBlockAndUpdate(ladder.west(), Blocks.STONE.defaultBlockState());
            level.setBlockAndUpdate(ladder, Blocks.LADDER.defaultBlockState().setValue(LadderBlock.FACING, Direction.EAST));
        }
        final var branchLevels = hut.getModule(MinerLevelManagementModule.class);
        final var mineLevel = new MinerLevel(hut, depth, spawn.below());
        branchLevels.addLevel(mineLevel);
        branchLevels.setCurrentLevel(0);
        branchLevels.setStartingLevelShaft(hut.getLadderLocation().getY());
        return new Miner(hut, assignMiner(test, colony, hut, spawn), branchLevels, mineLevel);
    }

    private static ICitizenData assignMiner(final GameTestHelper test, final IColony colony, final BuildingMiner hut, final BlockPos spawn)
    {
        final var level = test.getLevel();
        final var mod = hut.getModuleMatching(WorkerBuildingModule.class, candidate -> candidate.getJobEntry() == ModJobs.miner.get());
        mod.setHiringMode(HiringMode.MANUAL);
        final var citizen = colony.getCitizenManager().createAndRegisterCivilianData();
        final BlockPos entry = colony.getCenter().south(2);
        level.setBlockAndUpdate(entry.below(), Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(entry, Blocks.AIR.defaultBlockState());
        level.setBlockAndUpdate(entry.above(), Blocks.AIR.defaultBlockState());
        colony.getCitizenManager().spawnOrCreateCivilian(citizen, level, List.of(entry), true);
        citizen.setSaturation(20);
        test.assertTrue(citizen.getEntity().isPresent(), "Could not spawn the fixture Miner in the native hall chunk");
        test.assertTrue(mod.assignCitizen(citizen) && citizen.getJob() instanceof JobMiner,
          "Could not employ the spawned citizen in the native Miner module: full=" + mod.isFull());
        citizen.getEntity().orElseThrow().setPos(spawn.getX() + 0.5, spawn.getY(), spawn.getZ() + 0.5);
        test.assertTrue(citizen.getInventory().insertItem(0, new ItemStack(Items.STONE_PICKAXE), false).isEmpty(), "Native Mine tool supply failed");
        return citizen;
    }

    private static IBuilding hut(final GameTestHelper test, final IColony colony, final Block block, final BlockPos pos, final String path)
    {
        final var level = test.getLevel();
        level.setBlockAndUpdate(pos.below(), Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(pos, block.defaultBlockState());
        final var tile = (AbstractTileEntityColonyBuilding) level.getBlockEntity(pos);
        tile.setStructurePack(StructurePacks.getStructurePack(PACK));
        tile.setBlueprintPath(path + "1.blueprint");
        tile.setSchematicCorners(pos.offset(-2, -1, -2), pos.offset(2, 3, 2));
        final var building = colony.getServerBuildingManager().addNewBuilding(tile, level);
        test.assertTrue(building != null, "Native colony did not register " + path);
        building.setBuildingLevel(2);
        building.onUpgradeComplete(null, 2);
        return building;
    }

    private static void prepareTunnel(final ServerLevel level, final BlockPos tunnel)
    {
        for (final BlockPos cell : BlockPos.betweenClosed(tunnel.offset(-4, -1, -4), tunnel.offset(4, 3, 4)))
        {
            level.setBlockAndUpdate(cell, cell.getY() <= tunnel.getY() || cell.getY() == tunnel.getY() + 3
              ? Blocks.STONE.defaultBlockState() : Blocks.AIR.defaultBlockState());
        }
    }

    private static void claim(final GameTestHelper test, final Colony colony, final Set<ChunkPos> tickets, final BlockPos first, final BlockPos last)
    {
        final var level = test.getLevel();
        final var manager = IColonyManager.getInstance();
        for (int x = first.getX() >> 4; x <= last.getX() >> 4; x++)
        {
            for (int z = first.getZ() >> 4; z <= last.getZ() >> 4; z++)
            {
                final var pos = new ChunkPos(x, z);
                final var chunk = level.getChunk(x, z);
                final var sample = new BlockPos(pos.getMinBlockX(), first.getY(), pos.getMinBlockZ());
                if (manager.getColonyByPosFromWorld(level, sample) == null)
                {
                    final var existing = manager.getClaimData(level.dimension(), pos);
                    final var claim = existing == null ? colony.claimNewChunk(pos) : existing;
                    claim.addColony(colony.getID(), chunk);
                    claim.setOwningColony(colony.getID(), chunk);
                }
                test.assertTrue(manager.getColonyByPosFromWorld(level, sample) == colony, "Fixture Mine branch crossed a colony boundary");
                if (level.setChunkForced(x, z, true))
                {
                    tickets.add(pos);
                }
            }
        }
    }

    private static BlockPos unclaimedCenter(final GameTestHelper test)
    {
        final var base=test.absolutePos(new BlockPos(3,20,3));
        final var manager=IColonyManager.getInstance();
        for(int attempt=0;attempt<16;attempt++){
            final var center=base.east(attempt*512);
            boolean free=true;
            for(int x=(center.getX()-23)>>4;x<=(center.getX()+24)>>4 && free;x++){
                for(int z=(center.getZ()-23)>>4;z<=(center.getZ()+16)>>4;z++){
                    if(manager.getColonyByPosFromWorld(test.getLevel(),new BlockPos(x*16,center.getY(),z*16))!=null){free=false;break;}
                }
            }
            if(free){return center;}
        }
        throw new IllegalStateException("No unclaimed disposable Mine fixture footprint available");
    }

    private static void protect(final IColony colony, final ServerLevel level, final BlockPos pos)
    {
        try
        {
            final var zones = Class.forName("com.backwards.colonyautopilot.ProtectedZones");
            final var get = zones.getDeclaredMethod("get", ServerLevel.class);
            final var footprint = Class.forName("com.backwards.colonyautopilot.SiteSelector$Footprint");
            final var constructor = footprint.getDeclaredConstructor(int.class, int.class, int.class, int.class);
            final var add = zones.getDeclaredMethod("add", int.class, footprint);
            get.setAccessible(true);
            constructor.setAccessible(true);
            add.setAccessible(true);
            add.invoke(get.invoke(null, level), colony.getID(), constructor.newInstance(pos.getX(), pos.getZ(), pos.getX(), pos.getZ()));
        }
        catch (final ReflectiveOperationException failure)
        {
            throw new IllegalStateException("Could not create the protected control deposit", failure);
        }
    }

    private static void cleanup(final IColony colony, final ServerLevel level, final Set<ChunkPos> tickets)
    {
        tickets.forEach(chunk -> level.setChunkForced(chunk.x, chunk.z, false));
        final var manager = IColonyManager.getInstance();
        if (manager.getColonyByWorld(colony.getID(), level) == colony)
        {
            manager.deleteColonyByWorld(colony.getID(), false, level);
        }
    }

    private static void setting(final GameTestHelper test, final IColony colony, final String key, final String value)
    {
        test.assertTrue(ColonySettings.set(colony, ColonySettings.key(key), value, "GameTest", false) == null, "Could not set " + key);
    }
}
