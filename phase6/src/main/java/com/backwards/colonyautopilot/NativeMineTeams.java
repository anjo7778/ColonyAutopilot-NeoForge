// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.equipment.ModEquipmentTypes;
import com.minecolonies.api.items.component.ColonyId;
import com.minecolonies.api.util.Vec2i;
import com.minecolonies.core.colony.buildings.modules.BuildingModules;
import com.minecolonies.core.colony.buildings.modules.MinerLevelManagementModule;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingMiner;
import com.minecolonies.core.colony.jobs.JobMiner;
import com.minecolonies.core.colony.workorders.WorkOrderMiner;
import com.minecolonies.core.entity.ai.workers.util.MineNode;
import com.minecolonies.core.entity.ai.workers.util.MinerLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.common.Tags;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;

/** Assigns exposed ore in completed native branches. The host's job, shaft and structure cursor stay native. */
public final class NativeMineTeams
{
    private static final int MAX_MINES = 16;
    private static final int NODE_SPACING = 7;
    private static final int ACTIVE_ORDER_CLEARANCE = 12;
    private static final int MAX_BRANCHES_PER_FLOOR_REVIEW = 128;
    private static final int MAX_ASSISTANT_BRANCHES_PER_REVIEW = 4;
    private static final int LEASE_TICKS = 240;
    private static final int NATIVE_WORK_TICKS = 200;
    private static final String PREFIX = "mine-branch:";
    private static final Map<ColonyId, Review> REVIEWS = new HashMap<>();

    private NativeMineTeams() {}

    public record Work(BlockPos ore, BlockPos stand, BlockState state) {}

    private record Miner(BuildingMiner hut, ICitizenData citizen, BlockPos position) {}

    private record Branch(BuildingMiner host, MinerLevel floor, MineNode node) {}

    private record Assignment(Miner helper, Branch branch, Work work, CooperativeTasks.Lease lease, MineBranchDemand.Need demand) {}

    private static final class Review
    {
        private final Map<UUID, Assignment> active = new HashMap<>();
        private final Map<UUID, Long> next = new HashMap<>();
        private String report = "awaiting a review";
        private int completed;
        private int cursor;
    }

    private static boolean enabled(final IColony colony)
    {
        return CooperationDirector.enabled(colony) && AutopilotConfig.get(colony, AutopilotConfig.COOP_MINE_BRANCHES)
          && AutopilotConfig.get(colony, AutopilotConfig.COOP_MAX_WORKERS) >= 2;
    }

    static void clear()
    {
        REVIEWS.clear();
    }

    static void retain(final Set<ColonyId> live)
    {
        REVIEWS.keySet().retainAll(live);
    }

    public static void review(final IColony colony)
    {
        if (!(colony.getWorld() instanceof ServerLevel level))
        {
            return;
        }
        final ColonyId key = ColonyAutopilot.colonyKey(colony);
        if (!enabled(colony))
        {
            final Review old = REVIEWS.remove(key);
            if (old != null)
            {
                final var ledger = CooperativeTasks.get(level).ledger(colony.getID());
                List.copyOf(old.active.values()).forEach(assignment -> finish(level, old, ledger, assignment, false));
            }
            return;
        }

        final Review review = REVIEWS.computeIfAbsent(key, ignored -> new Review());
        final var ledger = CooperativeTasks.get(level).ledger(colony.getID());
        final long now = level.getGameTime();
        ledger.expire(now);
        for (final Assignment assignment : List.copyOf(review.active.values()))
        {
            if (!valid(colony, level, ledger, assignment))
            {
                finish(level, review, ledger, assignment, false);
            }
        }
        final Map<String, Integer> committedDemand = new HashMap<>();
        for (final var task : ledger.tasks())
        {
            if (task.id().startsWith(MineBranchDemand.PREFIX))
            {
                if (task.state() == CooperativeTasks.State.ACTIVE || task.state() == CooperativeTasks.State.COMPLETED
                      && MineBranchDemand.retainsCredit(colony, task.project()))
                {
                    committedDemand.merge(task.project(), 1, Integer::sum);
                }
                else
                {
                    ledger.forget(task.id());
                }
            }
            else if (task.id().startsWith(PREFIX) && task.state() != CooperativeTasks.State.ACTIVE)
            {
                ledger.forget(task.id());
            }
        }
        review.next.values().removeIf(until -> until <= now);
        if (!CooperationDirector.canSchedule(colony, level))
        {
            return;
        }

        final List<BuildingMiner> huts = colony.getServerBuildingManager().getBuildings().values().stream()
          .filter(BuildingMiner.class::isInstance).map(BuildingMiner.class::cast)
          .sorted(Comparator.comparingLong(hut -> hut.getID().asLong())).limit(MAX_MINES).toList();
        final List<Miner> legacy = new ArrayList<>();
        final List<Miner> assistants = new ArrayList<>();
        final Map<BuildingMiner, Miner> primaries = new HashMap<>();
        for (final BuildingMiner hut : huts)
        {
            if (!MineTeamStaffing.hasCrew(hut))
            {
                final Miner miner = singleMiner(colony, level, hut);
                if (miner != null) { legacy.add(miner); }
                continue;
            }
            if (!MineTeamStaffing.enabled(colony)) { continue; }
            final var roster = hut.getModule(BuildingModules.MINER_WORK).getAssignedCitizen();
            final Miner primary = miner(colony, level, hut, roster.getFirst());
            if (primary == null) { continue; }
            primaries.put(hut, primary);
            final int limit = Math.min(roster.size(), MineTeamStaffing.workingLimit(hut));
            for (int member = 1; member < limit; member++)
            {
                final Miner assistant = miner(colony, level, hut, roster.get(member));
                if (assistant != null) { assistants.add(assistant); }
            }
        }
        final var demand = assistants.isEmpty() ? Map.<Item, List<MineBranchDemand.Need>>of() : MineBranchDemand.open(colony, level);
        review.report = !assistants.isEmpty() && demand.isEmpty() ? "same-hut assistants awaiting exact native ore demand"
          : legacy.size() < 2 && assistants.isEmpty() ? "waiting for eligible equipped Miners and a completed branch"
          : "no eligible exposed ore in a nearby completed branch";
        final var eligible = new ArrayList<>(assistants);
        if (legacy.size() >= 2)
        {
            legacy.sort(Comparator.comparingInt(worker -> worker.citizen().getId()));
            eligible.addAll(legacy);
        }
        eligible.sort(Comparator.comparingInt(worker -> worker.citizen().getId()));
        final int rotation = review.cursor++;
        int remaining = Math.min(eligible.size(), AutopilotConfig.get(colony, AutopilotConfig.COOP_TASK_BUDGET));
        for (int offset = 0; offset < eligible.size() && remaining > 0 && TickBudget.has(); offset++)
        {
            final Miner helper = eligible.get(Math.floorMod(rotation + offset, eligible.size()));
            final boolean sameHut = primaries.containsKey(helper.hut());
            final UUID id = helper.citizen().getUUID();
            if ((sameHut ? demand.isEmpty() : helper.hut().hasWorkOrder()) || review.active.containsKey(id) || review.next.containsKey(id)
                  || WorkforceDirector.protectedEmployment(colony, helper.citizen()))
            {
                continue;
            }
            remaining--;
            TickBudget.spend(8);
            assign(colony, level, ledger, review, helper, sameHut ? List.of(primaries.get(helper.hut())) : legacy,
              rotation, sameHut, demand, committedDemand);
        }
    }

    private static Miner singleMiner(final IColony colony, final ServerLevel level, final BuildingMiner hut)
    {
        final var residents = hut.getAllAssignedCitizen();
        return residents.size() == 1 ? miner(colony, level, hut, residents.iterator().next()) : null;
    }

    private static Miner miner(final IColony colony, final ServerLevel level, final BuildingMiner hut, final ICitizenData citizen)
    {
        if (hut.getBuildingLevel() < 1 || hut.isDeconstructed() || !level.isLoaded(hut.getID())
              || colony.getServerBuildingManager().getBuilding(hut.getID()) != hut)
        {
            return null;
        }
        if (citizen == null || citizen.getWorkBuilding() != hut || citizen.getJob() == null || citizen.getJob().getClass() != JobMiner.class
              || citizen.isPaused() || citizen.getSaturation() < 6
              || citizen.getCitizenDiseaseHandler() != null && citizen.getCitizenDiseaseHandler().isSick()
              || !GatheringSources.hasEquipment(citizen.getInventory(), ModEquipmentTypes.pickaxe.get(), hut.getMaxEquipmentLevel()))
        {
            return null;
        }
        return citizen.getEntity().filter(entity -> entity.isAlive() && entity.level() == level)
          .map(entity -> new Miner(hut, citizen, entity.blockPosition())).orElse(null);
    }

    private static void assign(final IColony colony, final ServerLevel level, final CooperativeTasks.Ledger ledger,
      final Review review, final Miner helper, final List<Miner> hosts, final int rotation, final boolean sameHut,
      final Map<Item, List<MineBranchDemand.Need>> demand, final Map<String, Integer> committedDemand)
    {
        for (final Miner host : hosts)
        {
            if (host.citizen() == helper.citizen() || host.hut().getLadderLocation() == null || helper.hut().getLadderLocation() == null)
            {
                continue;
            }
            final var module = host.hut().getFirstModuleOccurance(MinerLevelManagementModule.class);
            final MinerLevel floor = module.getCurrentLevel();
            if (floor == null || Math.abs(floor.getDepth() - helper.position().getY()) > 48
                  || floor.getDepth() < Math.max(host.hut().getDepthLimit(level), helper.hut().getDepthLimit(level)))
            {
                continue;
            }
            final List<Branch> branches = nearbyBranches(host.hut(), floor, helper.position(), rotation, sameHut);
            for (final Branch branch : branches)
            {
                final BlockPos center = new BlockPos(branch.node().getX(), floor.getDepth(), branch.node().getZ());
                if (!TickBudget.has())
                {
                    return;
                }
                TickBudget.spend(12);
                if (!clearOfNativeExcavation(colony, center) || sameHut && !clearOfPrimary(host.hut(), module, center))
                {
                    continue;
                }
                final Work work = sameHut ? exposedOre(colony, level, center, helper.position(), state ->
                  IColonyManager.getInstance().getCompatibilityManager().isOre(state)
                    && need(demand, committedDemand, state.getBlock().asItem()) != null)
                  : exposedOre(colony, level, center, helper.position());
                if (work == null || !clearOfBuildings(colony, work))
                {
                    continue;
                }
                final var selected = sameHut ? need(demand, committedDemand, work.state().getBlock().asItem()) : null;
                final String cell = PREFIX + center.asLong();
                final String project = selected == null ? PREFIX + host.hut().getID().asLong() : selected.project();
                final String task = selected == null ? cell : project + ":" + work.ore().asLong();
                if (ledger.task(task) != null || !ledger.offer(task, project, 25, Set.of(cell, "mine-ore:" + work.ore().asLong()), Set.of()))
                {
                    continue;
                }
                final var lease = ledger.acquire(task, helper.citizen().getUUID(), level.getGameTime(), LEASE_TICKS,
                  AutopilotConfig.get(colony, AutopilotConfig.COOP_MAX_PROJECTS), AutopilotConfig.get(colony, AutopilotConfig.COOP_MAX_WORKERS));
                if (lease != null)
                {
                    review.active.put(helper.citizen().getUUID(), new Assignment(helper, branch, work, lease, selected));
                    if (selected != null) { committedDemand.merge(project, 1, Integer::sum); }
                    return;
                }
                ledger.forget(task);
            }
        }
    }

    private static MineBranchDemand.Need need(final Map<Item, List<MineBranchDemand.Need>> demand, final Map<String, Integer> committed,
      final Item item)
    {
        for (final var need : demand.getOrDefault(item, List.of()))
        {
            if (committed.getOrDefault(need.project(), 0) < need.units()) { return need; }
        }
        return null;
    }

    private static List<Branch> nearbyBranches(final BuildingMiner host, final MinerLevel floor, final BlockPos from,
      final int rotation, final boolean sameHut)
    {
        final MineNode ladder = floor.getLadderNode();
        if (sameHut && floor.getNumberOfNodes() <= MAX_BRANCHES_PER_FLOOR_REVIEW)
        {
            TickBudget.spend(floor.getNumberOfNodes() / 4 + 1);
            final var candidates = floor.getNodes().values().stream()
              .filter(node -> readyBranch(floor, node) && Math.abs(node.getX() - from.getX()) <= 48 && Math.abs(node.getZ() - from.getZ()) <= 48)
              .sorted(Comparator.comparingDouble((MineNode node) -> new BlockPos(node.getX(), floor.getDepth(), node.getZ()).distSqr(from))
                .thenComparingInt(MineNode::getX).thenComparingInt(MineNode::getZ)).toList();
            final var nearby = new ArrayList<Branch>();
            for (int offset = 0; offset < Math.min(candidates.size(), MAX_ASSISTANT_BRANCHES_PER_REVIEW); offset++)
            {
                nearby.add(new Branch(host, floor, candidates.get(Math.floorMod(rotation + offset, candidates.size()))));
            }
            return nearby;
        }
        final int x = ladder.getX() + NODE_SPACING * Math.round((from.getX() - ladder.getX()) / (float) NODE_SPACING);
        final int z = ladder.getZ() + NODE_SPACING * Math.round((from.getZ() - ladder.getZ()) / (float) NODE_SPACING);
        final List<Branch> branches = new ArrayList<>();
        addBranch(branches, host, floor, x, z);
        final int side = sameHut ? 9 : 5;
        final int midpoint = side * side / 2;
        final int neighbor = Math.floorMod(rotation, side * side - 1);
        final int cell = neighbor >= midpoint ? neighbor + 1 : neighbor;
        addBranch(branches, host, floor, x + (cell % side - side / 2) * NODE_SPACING, z + (cell / side - side / 2) * NODE_SPACING);
        return branches;
    }

    private static void addBranch(final List<Branch> branches, final BuildingMiner host, final MinerLevel floor, final int x, final int z)
    {
        final MineNode node = floor.getNode(new Vec2i(x, z));
        if (readyBranch(floor, node))
        {
            branches.add(new Branch(host, floor, node));
        }
    }

    private static boolean readyBranch(final MinerLevel floor, final MineNode node)
    {
        return node != null && node != floor.getLadderNode() && node.getStatus() == MineNode.NodeStatus.COMPLETED
          && node.getRotationMirror().isPresent();
    }

    private static Work exposedOre(final IColony colony, final ServerLevel level, final BlockPos center, final BlockPos from)
    {
        return exposedOre(colony, level, center, from, state -> true);
    }

    private static Work exposedOre(final IColony colony, final ServerLevel level, final BlockPos center, final BlockPos from,
      final Predicate<BlockState> eligible)
    {
        Work best = null;
        double nearest = Double.MAX_VALUE;
        for (final BlockPos ore : BlockPos.betweenClosed(center.offset(-3, 1, -3), center.offset(3, 2, 3)))
        {
            if (!level.isLoaded(ore))
            {
                continue;
            }
            final BlockState state = level.getBlockState(ore);
            if (!state.is(Tags.Blocks.ORES) || !state.getFluidState().isEmpty() || state.hasBlockEntity() || !eligible.test(state))
            {
                continue;
            }
            for (final Direction side : Direction.Plane.HORIZONTAL)
            {
                final BlockPos stand = ore.relative(side);
                final double distance = stand.distSqr(from);
                if (Math.abs(stand.getX() - center.getX()) > 3 || Math.abs(stand.getZ() - center.getZ()) > 3
                      || distance >= nearest || !safeWork(colony, level, ore, stand))
                {
                    continue;
                }
                best = new Work(ore.immutable(), stand, state);
                nearest = distance;
            }
        }
        return best;
    }

    private static boolean safeWork(final IColony colony, final ServerLevel level, final BlockPos ore, final BlockPos stand)
    {
        if (!level.isLoaded(ore) || !level.isLoaded(stand) || !level.getBlockState(stand).isAir()
              || !level.getBlockState(stand.above()).isAir()
              || !level.getBlockState(stand.below()).isFaceSturdy(level, stand.below(), Direction.UP)
              || level.getBlockEntity(ore) != null
              || !level.getBlockState(ore.below()).isFaceSturdy(level, ore.below(), Direction.UP)
              || IColonyManager.getInstance().getColonyByPosFromWorld(level, ore) != colony
              || IColonyManager.getInstance().getColonyByPosFromWorld(level, stand) != colony)
        {
            return false;
        }
        for (final Direction face : Direction.values())
        {
            final BlockPos edge = ore.relative(face);
            if (!level.isLoaded(edge) || !level.getFluidState(edge).isEmpty()
                  || level.getBlockState(edge).getBlock() instanceof net.minecraft.world.level.block.FallingBlock)
            {
                return false;
            }
        }
        final BlockPos ceiling = ore.above(2);
        if (!level.getFluidState(ceiling).isEmpty()
              || level.getBlockState(ceiling).getBlock() instanceof net.minecraft.world.level.block.FallingBlock)
        {
            return false;
        }
        return ProtectedZones.footprintsFor(colony).stream().noneMatch(zone ->
          zone.intersects(Math.min(ore.getX(), stand.getX()), Math.min(ore.getZ(), stand.getZ()),
            Math.max(ore.getX(), stand.getX()), Math.max(ore.getZ(), stand.getZ())));
    }

    private static boolean clearOfNativeExcavation(final IColony colony, final BlockPos center)
    {
        final var orders = colony.getWorkManager().getWorkOrders().values();
        if (orders.size() > 96)
        {
            return false;
        }
        final AABB branch = new AABB(center).inflate(4, 3, 4);
        for (final var order : orders)
        {
            final BlockPos site = order.getLocation();
            if (order instanceof NativeConstructionTeams.Worksite worksite && worksite.colonyautopilot$knownBounds() != null
                  && worksite.colonyautopilot$knownBounds().inflate(2).intersects(branch))
            {
                return false;
            }
            if (order instanceof WorkOrderMiner && Math.abs(center.getY() - site.getY()) <= 8
                  && Math.abs(center.getX() - site.getX()) <= ACTIVE_ORDER_CLEARANCE
                  && Math.abs(center.getZ() - site.getZ()) <= ACTIVE_ORDER_CLEARANCE)
            {
                return false;
            }
        }
        return true;
    }

    private static boolean clearOfPrimary(final BuildingMiner hut, final MinerLevelManagementModule module, final BlockPos center)
    {
        final BlockPos shaft = hut.getLadderLocation();
        if (Math.abs(center.getX() - shaft.getX()) <= ACTIVE_ORDER_CLEARANCE && Math.abs(center.getZ() - shaft.getZ()) <= ACTIVE_ORDER_CLEARANCE)
        {
            return false;
        }
        final MineNode primary = module.getActiveNode();
        return primary == null || Math.abs(center.getX() - primary.getX()) > ACTIVE_ORDER_CLEARANCE
          || Math.abs(center.getZ() - primary.getZ()) > ACTIVE_ORDER_CLEARANCE;
    }

    private static boolean clearOfBuildings(final IColony colony, final Work work)
    {
        final var buildings = colony.getServerBuildingManager().getBuildings().values();
        if (buildings.size() > 320)
        {
            return false;
        }
        final BlockPos ore = work.ore();
        final AABB cell = new AABB(ore).inflate(1);
        for (final var building : buildings)
        {
            final var corners = building.getCorners();
            if (AABB.encapsulatingFullBlocks(corners.getA(), corners.getB()).intersects(cell))
            {
                return false;
            }
            if (building instanceof BuildingMiner mine)
            {
                final BlockPos ladder = mine.getLadderLocation();
                if (ladder != null && Math.abs(ladder.getX() - ore.getX()) <= 3 && Math.abs(ladder.getZ() - ore.getZ()) <= 3)
                {
                    return false;
                }
            }
        }
        return true;
    }

    private static boolean valid(final IColony colony, final ServerLevel level, final CooperativeTasks.Ledger ledger, final Assignment assignment)
    {
        final var helper = assignment.helper();
        final var branch = assignment.branch();
        final Work work = assignment.work();
        final var module = branch.host().getFirstModuleOccurance(MinerLevelManagementModule.class);
        final boolean sameHut = helper.hut() == branch.host();
        return enabled(colony) && ledger.owns(assignment.lease())
          && ledger.task(assignment.lease().task()).expiresAt() > level.getGameTime()
          && !WorkforceDirector.protectedEmployment(colony, helper.citizen())
          && branch.host().getColony() == colony
          && (sameHut ? crewCanWork(colony, level, assignment, module)
            : !helper.hut().hasWorkOrder() && stillStaffed(colony, level, helper) && singleMiner(colony, level, branch.host()) != null)
          && helper.hut().getLadderLocation() != null && branch.host().getLadderLocation() != null
          && branch.floor().getDepth() >= Math.max(branch.host().getDepthLimit(level), helper.hut().getDepthLimit(level))
          && module.getCurrentLevel() == branch.floor()
          && branch.floor().getNode(new Vec2i(branch.node().getX(), branch.node().getZ())) == branch.node()
          && branch.node().getStatus() == MineNode.NodeStatus.COMPLETED
          && clearOfNativeExcavation(colony, new BlockPos(branch.node().getX(), branch.floor().getDepth(), branch.node().getZ()))
          && safeWork(colony, level, work.ore(), work.stand())
          && level.getBlockState(work.ore()) == work.state();
    }

    private static boolean crewCanWork(final IColony colony, final ServerLevel level, final Assignment assignment,
      final MinerLevelManagementModule module)
    {
        final var helper = assignment.helper();
        if (!MineTeamStaffing.enabled(colony) || !MineTeamStaffing.assistant(helper.citizen())
              || !assignment.demand().open(colony, level))
        {
            return false;
        }
        final var roster = helper.hut().getModule(BuildingModules.MINER_WORK).getAssignedCitizen();
        final int seat = roster.indexOf(helper.citizen());
        final var branch = assignment.branch();
        return seat > 0 && seat < MineTeamStaffing.workingLimit(helper.hut())
          && miner(colony, level, helper.hut(), helper.citizen()) != null
          && miner(colony, level, helper.hut(), roster.getFirst()) != null
          && helper.hut().getLadderLocation() != null
          && clearOfPrimary(helper.hut(), module, new BlockPos(branch.node().getX(), branch.floor().getDepth(), branch.node().getZ()));
    }

    private static boolean stillStaffed(final IColony colony, final ServerLevel level, final Miner original)
    {
        final Miner current = singleMiner(colony, level, original.hut());
        return current != null && current.citizen() == original.citizen();
    }

    public static Work work(final ICitizenData citizen)
    {
        if (citizen == null || !(citizen.getJob() instanceof JobMiner))
        {
            return null;
        }
        final var colony = citizen.getColony();
        final Review review = REVIEWS.get(ColonyAutopilot.colonyKey(colony));
        if (review == null || !(colony.getWorld() instanceof ServerLevel level))
        {
            return null;
        }
        final Assignment assignment = review.active.get(citizen.getUUID());
        if (assignment == null)
        {
            return null;
        }
        final var ledger = CooperativeTasks.get(level).ledger(colony.getID());
        if (!valid(colony, level, ledger, assignment))
        {
            finish(level, review, ledger, assignment, false);
            return null;
        }
        return assignment.work();
    }

    public static void extracted(final ICitizenData citizen, final Work work)
    {
        final var colony = citizen.getColony();
        final Review review = REVIEWS.get(ColonyAutopilot.colonyKey(colony));
        if (review != null && colony.getWorld() instanceof ServerLevel level)
        {
            final Assignment assignment = review.active.get(citizen.getUUID());
            if (assignment != null && assignment.work() == work && level.getBlockState(work.ore()).isAir())
            {
                finish(level, review, CooperativeTasks.get(level).ledger(colony.getID()), assignment, true);
            }
        }
    }

    public static boolean clearToExtract(final ICitizenData citizen, final Work work)
    {
        return clearOfBuildings(citizen.getColony(), work);
    }

    private static void finish(final ServerLevel level, final Review review, final CooperativeTasks.Ledger ledger,
      final Assignment assignment, final boolean mined)
    {
        final var lease = assignment.lease();
        final boolean credited = mined && ledger.complete(lease, level.getGameTime(), true);
        if (credited)
        {
            review.completed++;
        }
        else
        {
            ledger.release(lease);
        }
        if (!credited || assignment.demand() == null) { ledger.forget(lease.task()); }
        review.active.remove(lease.worker());
        review.next.put(lease.worker(), level.getGameTime() + NATIVE_WORK_TICKS);
    }

    public static List<String> status(final IColony colony)
    {
        if (!enabled(colony))
        {
            return List.of();
        }
        final Review review = REVIEWS.get(ColonyAutopilot.colonyKey(colony));
        if (review == null)
        {
            return List.of("Mine branch teams · awaiting a review");
        }
        final List<String> lines = new ArrayList<>();
        lines.add("Mine branch teams · " + review.active.size() + " helping, " + review.completed + " ore extracted"
          + (review.active.isEmpty() ? " · " + review.report : ""));
        review.active.values().stream().limit(4).forEach(assignment -> lines.add("Miner " + assignment.helper().citizen().getId()
          + " assists Mine at " + assignment.branch().host().getID().toShortString() + " with exposed ore at "
          + assignment.work().ore().toShortString()));
        return List.copyOf(lines);
    }
}
