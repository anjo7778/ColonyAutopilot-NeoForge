// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import com.minecolonies.api.util.constant.TagConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

import java.util.Comparator;
import java.util.HashMap;
import java.util.Map;
import java.util.OptionalInt;
import java.util.PriorityQueue;

/** Bounded, read-only searches over loaded walkable surfaces around hut markers. */
final class HousingCommutes
{
    private static final int MAX_NODES = 256;
    private static final int MAX_DIRECT_DISTANCE = 72;
    private static final int[] ELEVATIONS = {0, 1, -1};
    private static final TagKey<Block> PATHS = TagKey.create(Registries.BLOCK, TagConstants.PATHING_BLOCKS);
    private static final TagKey<Block> DANGEROUS = TagKey.create(Registries.BLOCK, TagConstants.DANGEROUS_BLOCKS);

    private record Node(BlockPos pos, int steps, int offRoadSteps, int remaining)
    {
        int lowerBound()
        {
            return steps + remaining;
        }
    }

    private HousingCommutes()
    {
    }

    static int estimate(final BlockPos from, final BlockPos to)
    {
        return direct(from, to) + 2 * Math.abs(from.getY() - to.getY());
    }

    static OptionalInt route(final ServerLevel level, final BlockPos from, final BlockPos to)
    {
        if (direct(from, to) > MAX_DIRECT_DISTANCE || Math.abs(from.getY() - to.getY()) > 16)
        {
            return OptionalInt.empty();
        }
        final Map<BlockPos, Integer> bestSteps = new HashMap<>();
        final PriorityQueue<Node> frontier = new PriorityQueue<>(Comparator.comparingInt(Node::lowerBound)
          .thenComparingInt(Node::offRoadSteps).thenComparingInt(Node::remaining).thenComparing(Node::pos));
        for (final Direction direction : Direction.Plane.HORIZONTAL)
        {
            final BlockPos start = from.relative(direction);
            if (standable(level, start))
            {
                bestSteps.put(start, 0);
                frontier.add(new Node(start, 0, 0, remaining(start, to)));
            }
        }
        for (int checked = 0; checked < MAX_NODES && !frontier.isEmpty(); checked++)
        {
            final Node node = frontier.remove();
            if (bestSteps.get(node.pos()) != node.steps())
            {
                continue;
            }
            if (node.pos().getY() == to.getY() && direct(node.pos(), to) == 1)
            {
                return OptionalInt.of(node.steps() + 2);
            }
            for (final Direction direction : Direction.Plane.HORIZONTAL)
            {
                for (final int elevation : ELEVATIONS)
                {
                    final BlockPos next = node.pos().relative(direction).above(elevation);
                    if (bestSteps.getOrDefault(next, Integer.MAX_VALUE) <= node.steps() + 1
                          || !standable(level, next) || elevation > 0 && !headroom(level, node.pos().above(2))
                          || elevation < 0 && !headroom(level, next.above(2)))
                    {
                        continue;
                    }
                    final var floor = level.getBlockState(next.below());
                    final int offRoad = floor.is(PATHS) || floor.is(Blocks.DIRT_PATH) ? 0 : 1;
                    bestSteps.put(next, node.steps() + 1);
                    frontier.add(new Node(next, node.steps() + 1, node.offRoadSteps() + offRoad, remaining(next, to)));
                }
            }
        }
        return OptionalInt.empty();
    }

    private static int remaining(final BlockPos from, final BlockPos hut)
    {
        return Math.max(Math.abs(from.getY() - hut.getY()), Math.max(0, direct(from, hut) - 1));
    }

    private static int direct(final BlockPos from, final BlockPos to)
    {
        return Math.abs(from.getX() - to.getX()) + Math.abs(from.getZ() - to.getZ());
    }

    static boolean standable(final ServerLevel level, final BlockPos feet)
    {
        if (!headroom(level, feet) || !headroom(level, feet.above()) || level.isOutsideBuildHeight(feet.below()))
        {
            return false;
        }
        final BlockPos support = feet.below();
        final var floor = level.getBlockState(support);
        return floor.getFluidState().isEmpty() && !floor.is(DANGEROUS)
          && (floor.isFaceSturdy(level, support, Direction.UP) || floor.is(Blocks.DIRT_PATH));
    }

    static boolean headroom(final ServerLevel level, final BlockPos pos)
    {
        if (level.isOutsideBuildHeight(pos) || !level.isLoaded(pos))
        {
            return false;
        }
        final var state = level.getBlockState(pos);
        return state.getFluidState().isEmpty() && !state.is(DANGEROUS) && state.getCollisionShape(level, pos).isEmpty();
    }
}
