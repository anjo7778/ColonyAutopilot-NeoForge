// Colony Autopilot - GPL-3.0
package com.backwards.colonyautopilot;

import com.minecolonies.api.entity.citizen.AbstractEntityCitizen;
import com.minecolonies.core.entity.pathfinding.MNode;
import com.minecolonies.core.entity.pathfinding.Pathfinding;
import com.minecolonies.core.entity.pathfinding.PathfindingUtils;
import com.minecolonies.core.entity.pathfinding.PathingOptions;
import com.minecolonies.core.entity.pathfinding.navigation.AbstractAdvancedPathNavigate;
import com.minecolonies.core.entity.pathfinding.pathjobs.AbstractPathJob;
import com.minecolonies.core.entity.pathfinding.pathresults.PathResult;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.pathfinder.Path;

import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;

/**
 * Bounded perception fallback for an interaction approach that needs native
 * ladder, door or partial-block pathing. This class never installs a path,
 * changes an actor's movement target, moves an actor, or touches its supplies.
 * The owning paid errand remains responsible for ordinary native movement and
 * for its existing physical reach, recipe and permission checks.
 */
final class NativeWorkstationApproach {
    private static final int MAX_CANDIDATES = 48;
    private static final int MAX_SEARCHED_NODES = 4096;
    private static final int MAX_PENDING = 4;
    private static final int MAX_CACHED = 64;
    private static final long PENDING_TICKS = 400;
    private static final long COMPLETED_TICKS = 2400;
    private static final long FAILED_TICKS = 100;
    private static final long READY_TICKS = 200;
    private static final Map<AbstractEntityCitizen, Probe> probes = new WeakHashMap<>();
    private static final Map<ServerLevel, Long> nextSearch = new WeakHashMap<>();
    private static long accessSequence;

    private NativeWorkstationApproach() {}

    /** Supplied candidates must already satisfy the caller's current permissions. */
    static BlockPos select(ServerLevel level, AbstractEntityCitizen worker, BlockPos table,
                           BlockPos rack, List<BlockPos> candidates) {
        if (!level.getServer().isSameThread()) {
            return null;
        }
        if (worker.level() != level || !worker.isAlive() || worker.isRemoved()
            || !level.isLoaded(table) || !level.isLoaded(rack)) {
            discard(worker);
            return null;
        }
        var goals = candidates.stream().filter(at -> at != null && at.distSqr(table) <= 64
                && level.isLoaded(at) && WorkstationWalk.standable(level, at)
                && HutRecipeProcurement.visibleFromStand(level, at, table)
                && HutRecipeProcurement.visibleFromStand(level, at, rack))
            .map(BlockPos::immutable).distinct().sorted().limit(MAX_CANDIDATES).toList();
        if (goals.isEmpty()) {
            discard(worker);
            return null;
        }
        long now = level.getGameTime();
        var start = PathfindingUtils.prepareStart(worker).immutable();
        if (start.distSqr(table) > 96 * 96 || !(worker.getNavigation() instanceof AbstractAdvancedPathNavigate navigator)) {
            discard(worker);
            return null;
        }
        clean();
        var probe = probes.get(worker);
        if (probe != null && (!probe.dimension.equals(level.dimension()) || now < probe.created
            || !probe.table.equals(table) || !probe.rack.equals(rack) || !probe.goals.equals(goals))) {
            discard(worker);
            probe = null;
        }
        if (probe != null) {
            probe.lastAccess = ++accessSequence;
            if (probe.future != null) {
                if (!probe.future.isDone()) {
                    // A different native task may have moved the worker while
                    // the query was computing. Cancel only our perception job.
                    if (start.distSqr(probe.start) > 16 || now > probe.expires) {
                        probe.fail(now);
                    }
                    return null;
                }
                // A waiting food review leaves the fast rota. With four hungry
                // workers an already completed result may not be polled until
                // 800 ticks later; it must not inherit the computing deadline.
                // Ordinary native movement recomputes from the current position,
                // including any intervening walk/rest, and actual reach still
                // gates every paid operation. Only the finite target survives.
                if (now > probe.created + COMPLETED_TICKS) {
                    probe.fail(now);
                    return null;
                }
                try {
                    var path = probe.future.get(); // isDone above: never block the server thread.
                    var end = path == null ? null : path.getEndNode();
                    var selected = end == null ? null : end.asBlockPos();
                    probe.future = null; // A completed cache must not retain its job or actor.
                    if (path != null && path.canReach() && goals.contains(selected)) {
                        probe.stand = selected.immutable();
                        probe.expires = now + READY_TICKS;
                        return probe.stand;
                    }
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                } catch (ExecutionException | CancellationException failed) {
                    // Native failure is a bounded retry, never permission to use
                    // an unchecked tabletop fallback or consume remote materials.
                }
                probe.fail(now);
                return null;
            }
            if (now <= probe.expires && (probe.stand != null || start.distSqr(probe.start) <= 4)) {
                return probe.stand;
            }
            discard(worker);
        }

        // At most four searches from this helper may compete with ordinary
        // MineColonies path jobs, and each level starts at most one per second.
        long next = nextSearch.getOrDefault(level, Long.MIN_VALUE);
        if ((next > now && next - now <= 20)
            || probes.values().stream().filter(entry -> entry.future != null && !entry.future.isDone()).count() >= MAX_PENDING) {
            return null;
        }
        if (probes.size() >= MAX_CACHED) {
            var oldest = probes.entrySet().stream().min(Comparator.comparingLong(entry -> entry.getValue().lastAccess));
            oldest.ifPresent(entry -> discard(entry.getKey()));
        }
        var fresh = new Probe(level.dimension(), table, rack, start, goals, now, ++accessSequence);
        probes.put(worker, fresh);
        nextSearch.put(level, now + 20);
        var job = new InteractionJob(level, worker, start, table, goals);
        job.setPathingOptions(navigator.getPathingOptions()); // Native API copies, rather than mutates, the options.
        try {
            fresh.future = Pathfinding.getExecutor().submit(job);
        } catch (RejectedExecutionException unavailable) {
            fresh.fail(now);
        }
        return null;
    }

    private static void discard(AbstractEntityCitizen worker) {
        var old = probes.remove(worker);
        if (old != null && old.future != null) {
            old.future.cancel(true); // Only this helper's perception job, never actor navigation.
            old.future = null;
        }
    }

    private static void clean() {
        var iterator = probes.entrySet().iterator();
        while (iterator.hasNext()) {
            var entry = iterator.next();
            var actor = entry.getKey();
            var probe = entry.getValue();
            long now = actor.level().getGameTime();
            long retainUntil = probe.future != null && probe.future.isDone()
                ? probe.created + COMPLETED_TICKS : probe.expires + FAILED_TICKS;
            if (!actor.isAlive() || actor.isRemoved() || !probe.dimension.equals(actor.level().dimension())
                || now < probe.created || now > retainUntil) {
                if (probe.future != null) {
                    probe.future.cancel(true);
                    probe.future = null;
                }
                iterator.remove();
            }
        }
    }

    private static final class Probe {
        final ResourceKey<Level> dimension;
        final BlockPos table, rack, start;
        final List<BlockPos> goals;
        final long created;
        long expires, lastAccess;
        Future<Path> future;
        BlockPos stand;

        Probe(ResourceKey<Level> dimension, BlockPos table, BlockPos rack, BlockPos start,
              List<BlockPos> goals, long now, long sequence) {
            this.dimension = dimension;
            this.table = table.immutable();
            this.rack = rack.immutable();
            this.start = start;
            this.goals = goals;
            this.created = now;
            this.expires = now + PENDING_TICKS;
            this.lastAccess = sequence;
        }

        void fail(long now) {
            if (future != null) {
                future.cancel(true);
                future = null;
            }
            stand = null;
            expires = now + FAILED_TICKS;
        }
    }

    /** Native edges and movement rules; only the permitted destination set differs. */
    private static final class InteractionJob extends AbstractPathJob {
        private final List<BlockPos> goals;
        private final Set<BlockPos> exactGoals;

        InteractionJob(ServerLevel level, AbstractEntityCitizen worker, BlockPos start,
                       BlockPos table, List<BlockPos> goals) {
            super(level, start, table, new PathResult<InteractionJob>(), worker);
            this.goals = goals;
            this.exactGoals = new HashSet<>(goals);
            // AbstractPathJob adds at most 2*MAX_COST^2 to its base limit. Reserve
            // that allowance here so even expensive native nodes remain bounded.
            this.maxNodes = Math.min(this.maxNodes, MAX_SEARCHED_NODES - 2 * PathingOptions.MAX_COST * PathingOptions.MAX_COST - 1);
            this.extraNodes = 0;
        }

        @Override
        protected double computeHeuristic(int x, int y, int z) {
            int best = Integer.MAX_VALUE;
            for (var goal : goals) {
                best = Math.min(best, Math.abs(x - goal.getX()) + Math.abs(y - goal.getY()) + Math.abs(z - goal.getZ()));
            }
            return best;
        }

        @Override
        protected boolean isAtDestination(MNode node) {
            return exactGoals.contains(new BlockPos(node.x, node.y, node.z));
        }
    }
}
