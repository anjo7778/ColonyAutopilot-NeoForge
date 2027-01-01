package com.backwards.colonyautopilot;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class PublicWorksNetworkTest
{
    @Test
    void detectsGapAndApprovesOnlyAConnectedReciprocalLane()
    {
        final var left = road(0, 2);
        final var right = road(6, 8);
        final var graph = new PublicWorksNetwork(List.of(left, right));

        assertEquals(2, graph.components());
        assertEquals(3, graph.nearestGap().missing());
        assertTrue(graph.linksSeparatedRoads(road(3, 5)));
        assertFalse(graph.linksSeparatedRoads(new PublicWorksNetwork.Road(pos(3), Set.of(pos(3), pos(5)),
          Set.of(port(3, Direction.WEST), port(5, Direction.EAST)))));
        assertFalse(graph.linksSeparatedRoads(new PublicWorksNetwork.Road(pos(3), Set.of(pos(3), pos(4), pos(5)),
          Set.of(port(3, Direction.NORTH), port(5, Direction.EAST)))));
    }

    @Test
    void joinsOnlyVerifiedLevelEdgesAndDetectsAClosedSeam()
    {
        final var left = road(0, 2);
        final var middle = road(3, 5);
        final var right = road(6, 8);
        final var graph = new PublicWorksNetwork(List.of(left, middle, right));

        assertEquals(1, graph.components());
        assertEquals(2, graph.joins());
        assertNull(graph.nearestGap());
        assertFalse(graph.linksSeparatedRoads(middle));

        final var split = new PublicWorksNetwork(List.of(left, PublicWorksNetwork.retainCells(middle, Set.of(pos(3), pos(5))), right));
        assertEquals(2, split.components());
        assertNull(split.nearestGap());

        final var high = new BlockPos(3, 1, 0);
        final var raised = new PublicWorksNetwork.Road(high, Set.of(high),
          Set.of(new PublicWorksNetwork.Port(high, Direction.WEST)));
        assertEquals(2, new PublicWorksNetwork(List.of(left, raised)).components());
    }

    @Test
    void positionsAnExactAuthoredShapeForMatchingUnattemptedPurposes()
    {
        final var left = road(0, 2);
        final var right = road(10, 12);
        final var graph = new PublicWorksNetwork(List.of(left, right));
        final var shape = new PublicWorksNetwork.Road(BlockPos.ZERO, Set.of(pos(-2), pos(4)),
          Set.of(port(-2, Direction.WEST), port(4, Direction.EAST)));
        final var pair = PublicWorksSites.Connection.between(left.anchor(), right.anchor());
        final var samePurpose = Map.of(left.anchor(), PublicWorksSites.Purpose.CIVIC, right.anchor(), PublicWorksSites.Purpose.CIVIC);
        final var designs = Map.of(3, List.of(shape));

        assertEquals(List.of(new PublicWorksNetwork.Placement(pos(5), 0, 3, pair)), graph.exactPlacements(designs, 7, Set.of(), samePurpose, purpose -> 3, 4));
        assertTrue(graph.exactPlacements(designs, 7, Set.of(pair), samePurpose, purpose -> 3, 4).isEmpty());
        assertTrue(graph.exactPlacements(designs, 7, Set.of(), Map.of(left.anchor(), PublicWorksSites.Purpose.CIVIC), purpose -> 3, 4).isEmpty());
        assertTrue(graph.exactPlacements(designs, 6, Set.of(), samePurpose, purpose -> 3, 4).isEmpty());
        assertTrue(graph.exactPlacements(designs, 7, Set.of(), samePurpose, purpose -> 1, 4).isEmpty());
    }

    private static PublicWorksNetwork.Road road(final int start, final int end)
    {
        return new PublicWorksNetwork.Road(pos(start), Set.of(pos(start), pos(start + 1), pos(end)),
          Set.of(port(start, Direction.WEST), port(end, Direction.EAST)));
    }

    private static PublicWorksNetwork.Port port(final int x, final Direction direction)
    {
        return new PublicWorksNetwork.Port(pos(x), direction);
    }

    private static BlockPos pos(final int x)
    {
        return new BlockPos(x, 0, 0);
    }
}
