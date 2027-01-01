// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import com.ldtteam.structurize.blueprints.v1.Blueprint;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayDeque;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.ToIntFunction;
import java.util.regex.Pattern;

/** A graph of verified walkable cells. Only reciprocal, level edges connect adjacent road pieces. */
final class PublicWorksNetwork
{
    private static final int MAX_HINT_DISTANCE = 12;
    private static final Pattern CALEDONIA_ROAD = Pattern.compile("infrastructure/roads/(?:short|medium|long|cross|corner|tee|plug_b)[1-3]\\.blueprint");

    record Port(BlockPos position, Direction out)
    {
        Port opposite()
        {
            return new Port(position.relative(out), out.getOpposite());
        }
    }

    record Road(BlockPos anchor, Set<BlockPos> cells, Set<Port> ports)
    {
    }

    record Gap(Port first, Port second, int missing)
    {
    }

    record Authored(Road road, Map<BlockPos, BlockState> floor)
    {
    }

    record Placement(BlockPos anchor, int rotation, int tier, PublicWorksSites.Connection connection)
    {
    }

    private final Map<BlockPos, Road> roads;
    private final Map<BlockPos, Road> byCell = new HashMap<>();
    private final Map<BlockPos, Integer> component = new HashMap<>();
    private final Set<Port> openPorts = new HashSet<>();
    private int components;
    private int joins;

    PublicWorksNetwork(final Collection<Road> verified)
    {
        roads = new HashMap<>();
        for (final Road road : verified)
        {
            roads.put(road.anchor(), road);
            road.cells().forEach(cell -> byCell.put(cell, road));
        }
        for (final var entry : byCell.entrySet())
        {
            if (component.containsKey(entry.getKey()))
            {
                continue;
            }
            final var queue = new ArrayDeque<BlockPos>();
            final int group = ++components;
            queue.add(entry.getKey());
            component.put(entry.getKey(), group);
            while (!queue.isEmpty())
            {
                final BlockPos cell = queue.remove();
                final Road road = byCell.get(cell);
                for (final Direction direction : Direction.Plane.HORIZONTAL)
                {
                    final BlockPos adjacent = cell.relative(direction);
                    final Road other = byCell.get(adjacent);
                    final boolean port = road.ports().contains(new Port(cell, direction));
                    final boolean connected = other != null && (other == road
                      || port && other.ports().contains(new Port(adjacent, direction.getOpposite())));
                    if (connected && component.putIfAbsent(adjacent, group) == null)
                    {
                        queue.add(adjacent);
                    }
                    if (port && !connected)
                    {
                        openPorts.add(new Port(cell, direction));
                    }
                    if (connected && other != road && cell.compareTo(adjacent) < 0)
                    {
                        joins++;
                    }
                }
            }
        }
    }

    int roads()
    {
        return roads.size();
    }

    int components()
    {
        return components;
    }

    int joins()
    {
        return joins;
    }

    Gap nearestGap()
    {
        Gap nearest = null;
        for (final Port port : openPorts)
        {
            for (int distance = 2; distance <= MAX_HINT_DISTANCE + 1; distance++)
            {
                final var far = new Port(port.position().relative(port.out(), distance), port.out().getOpposite());
                if (openPorts.contains(far) && !component.get(port.position()).equals(component.get(far.position())))
                {
                    final var gap = new Gap(port, far, distance - 1);
                    if (nearest == null || compare(gap, nearest) < 0)
                    {
                        nearest = gap;
                    }
                    break;
                }
            }
        }
        return nearest;
    }

    private static int compare(final Gap first, final Gap second)
    {
        int by = Integer.compare(first.missing(), second.missing());
        if (by == 0)
        {
            by = first.first().position().compareTo(second.first().position());
        }
        return by != 0 ? by : first.second().position().compareTo(second.second().position());
    }

    List<Placement> exactPlacements(final Map<Integer, List<Road>> designs, final int length, final Set<PublicWorksSites.Connection> attempted,
      final Map<BlockPos, PublicWorksSites.Purpose> purposes, final ToIntFunction<PublicWorksSites.Purpose> tierForPurpose, final int limit)
    {
        final Set<Placement> candidates = new HashSet<>();
        for (final Port port : openPorts)
        {
            final var far = new Port(port.position().relative(port.out(), length + 1), port.out().getOpposite());
            if (!openPorts.contains(far) || port.position().compareTo(far.position()) >= 0
                  || component.get(port.position()).equals(component.get(far.position())))
            {
                continue;
            }
            final BlockPos first = byCell.get(port.position()).anchor();
            final BlockPos second = byCell.get(far.position()).anchor();
            final var purpose = purposes.getOrDefault(first, PublicWorksSites.Purpose.UNCLASSIFIED);
            final var pair = PublicWorksSites.Connection.between(first, second);
            if (first.equals(second) || attempted.contains(pair)
                  || purpose != purposes.getOrDefault(second, PublicWorksSites.Purpose.UNCLASSIFIED))
            {
                continue;
            }
            final int tier = tierForPurpose.applyAsInt(purpose);
            final var rotations = designs.getOrDefault(tier, List.of());
            for (int turns = 0; turns < rotations.size(); turns++)
            {
                final Road shape = rotations.get(turns);
                for (final Port start : shape.ports())
                {
                    if (start.out() != port.out().getOpposite())
                    {
                        continue;
                    }
                    final var end = new Port(start.position().relative(port.out(), length - 1), port.out());
                    if (shape.ports().contains(end))
                    {
                        final BlockPos anchor = port.position().relative(port.out()).subtract(start.position());
                        candidates.add(new Placement(anchor, turns, tier, pair));
                    }
                }
            }
        }
        return candidates.stream().sorted(Comparator.<Placement>comparingDouble(candidate -> candidate.anchor().distSqr(candidate.connection().first())
          + candidate.anchor().distSqr(candidate.connection().second())).thenComparing(Placement::anchor).thenComparingInt(Placement::rotation)
          .thenComparing(candidate -> candidate.connection().first()).thenComparing(candidate -> candidate.connection().second())).limit(limit).toList();
    }

    boolean linksSeparatedRoads(final Road proposed)
    {
        final var contacts = new HashMap<BlockPos, Set<Integer>>();
        for (final Port sitePort : proposed.ports())
        {
            final var opposite = sitePort.opposite();
            if (openPorts.contains(opposite))
            {
                contacts.computeIfAbsent(sitePort.position(), ignored -> new HashSet<>()).add(component.get(opposite.position()));
            }
        }
        if (contacts.size() < 2)
        {
            return false;
        }
        // A matching edge on each side is insufficient when the authored surface does not link the two edges.
        final var unvisited = new HashSet<>(proposed.cells());
        final var zone = new ArrayDeque<BlockPos>();
        final var touched = new HashSet<Integer>();
        for (final BlockPos contact : contacts.keySet())
        {
            if (!unvisited.remove(contact))
            {
                continue;
            }
            touched.clear();
            zone.add(contact);
            while (!zone.isEmpty())
            {
                final BlockPos cell = zone.remove();
                touched.addAll(contacts.getOrDefault(cell, Set.of()));
                if (touched.size() >= 2)
                {
                    return true;
                }
                for (final Direction direction : Direction.Plane.HORIZONTAL)
                {
                    final BlockPos step = cell.relative(direction);
                    if (unvisited.remove(step))
                    {
                        zone.add(step);
                    }
                }
            }
        }
        return false;
    }

    static Road retainCells(final Road road, final Set<BlockPos> cells)
    {
        final Set<Port> ports = new HashSet<>();
        road.ports().stream().filter(port -> cells.contains(port.position())).forEach(ports::add);
        return new Road(road.anchor(), Set.copyOf(cells), Set.copyOf(ports));
    }

    static boolean supported(final String pack, final String path)
    {
        return "Caledonia".equals(pack) && CALEDONIA_ROAD.matcher(path).matches();
    }

    /**
     * The pinned Caledonia families author their continuous lane in dirt path at tiers one/two and gravel at tier
     * three. The cobblestone/stair rows are verges. Reading the rotated lane avoids deriving junctions from names.
     */
    static Authored authored(final Blueprint blueprint, final BlockPos anchor)
    {
        final int floor = blueprint.getPrimaryBlockOffset().getY() - 1;
        if (floor < 0 || floor + 2 >= blueprint.getSizeY() || blueprint.getSizeX() > 32 || blueprint.getSizeZ() > 32)
        {
            return new Authored(new Road(anchor, Set.of(), Set.of()), Map.of());
        }
        final BlockPos start = anchor.subtract(blueprint.getPrimaryBlockOffset());
        final var surface = new HashMap<BlockPos, BlockState>();
        final var ports = new HashSet<Port>();
        for (int x = 0; x < blueprint.getSizeX(); x++)
        {
            for (int z = 0; z < blueprint.getSizeZ(); z++)
            {
                final var local = new BlockPos(x, floor, z);
                final var material = blueprint.getBlockState(local);
                if ((!material.is(Blocks.DIRT_PATH) && !material.is(Blocks.GRAVEL))
                      || !blueprint.getBlockState(local.above()).isAir() || !blueprint.getBlockState(local.above(2)).isAir())
                {
                    continue;
                }
                final var world = start.offset(local);
                surface.put(world, material);
                for (final Direction direction : Direction.Plane.HORIZONTAL)
                {
                    final var step = local.relative(direction);
                    if (step.getX() < 0 || step.getX() >= blueprint.getSizeX() || step.getZ() < 0 || step.getZ() >= blueprint.getSizeZ())
                    {
                        ports.add(new Port(world, direction));
                    }
                }
            }
        }
        return new Authored(new Road(anchor, Set.copyOf(surface.keySet()), Set.copyOf(ports)), Map.copyOf(surface));
    }

    static Road usable(final ServerLevel level, final Authored authored)
    {
        final var verified = new HashSet<BlockPos>();
        for (final var entry : authored.floor().entrySet())
        {
            final BlockPos cell = entry.getKey();
            if (level.isLoaded(cell) && level.getBlockState(cell) == entry.getValue()
                  && level.getBlockState(cell.above()).isAir() && level.getBlockState(cell.above(2)).isAir())
            {
                verified.add(cell);
            }
        }
        return retainCells(authored.road(), verified);
    }
}
