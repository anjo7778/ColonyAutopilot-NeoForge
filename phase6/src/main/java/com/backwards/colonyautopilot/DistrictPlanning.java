// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.items.component.ColonyId;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.ToIntFunction;

/** Read-only district summaries and a bounded preference for sites already accepted by the growth planner. */
final class DistrictPlanning
{
    static final int CELL_SIZE = 32;
    static final int MATCHING_CELL = 4;
    private static final int CACHE_TICKS = 100;
    private static final int MAX_BUILDINGS = 512;
    private static final int MAX_DETAILS = 6;

    enum Type
    {
        RESIDENTIAL("residential", "Residential"), AGRICULTURAL("agricultural", "Agricultural"), INDUSTRIAL("industrial", "Industrial"),
        LOGISTICS("logistics", "Logistics"), EDUCATIONAL("educational", "Educational"), MILITARY("military", "Military"),
        CIVIC("civic", "Civic"), MIXED("mixed", "Mixed use");

        final String id;
        final String label;

        Type(final String id, final String label)
        {
            this.id = id;
            this.label = label;
        }

        static Type fromId(final String id)
        {
            for (final Type type : values())
            {
                if (type.id.equalsIgnoreCase(id))
                {
                    return type;
                }
            }
            return null;
        }
    }

    record Cell(int x, int z)
    {
        static Cell forPosition(final BlockPos origin, final BlockPos pos)
        {
            return new Cell(Math.floorDiv(pos.getX() - origin.getX(), CELL_SIZE), Math.floorDiv(pos.getZ() - origin.getZ(), CELL_SIZE));
        }
    }

    record Hut(BlockPos position, Type type) {}

    record District(Cell cell, Type type, int buildings, boolean manual) {}

    record Snapshot(BlockPos origin, Map<Cell, District> districts, boolean deferred)
    {
        int preference(final Type expected, final BlockPos site)
        {
            final Cell cell = Cell.forPosition(origin, site);
            final District local = districts.get(cell);
            if (local != null && local.type() == expected)
            {
                return local.manual() ? MATCHING_CELL : 3;
            }
            if (local != null && local.manual() && local.type() != Type.MIXED)
            {
                return -1;
            }
            for (final Cell neighbor : List.of(new Cell(cell.x() - 1, cell.z()), new Cell(cell.x() + 1, cell.z()),
              new Cell(cell.x(), cell.z() - 1), new Cell(cell.x(), cell.z() + 1)))
            {
                final District nearby = districts.get(neighbor);
                if (nearby != null && nearby.type() == expected)
                {
                    return local == null || local.type() == Type.MIXED ? 2 : 1;
                }
            }
            return local != null && local.type() == Type.MIXED ? 1 : 0;
        }

        Snapshot withDesignations(final List<DistrictDesignations.Designation> designations)
        {
            if (designations.isEmpty())
            {
                return this;
            }
            final Map<Cell, District> combined = new HashMap<>(districts);
            for (final var entry : designations)
            {
                final Cell cell = Cell.forPosition(origin, entry.anchor());
                final District previous = combined.get(cell);
                combined.put(cell, new District(cell, entry.type(), previous == null ? 0 : previous.buildings(), true));
            }
            return new Snapshot(origin, Map.copyOf(combined), deferred);
        }
    }

    private record Cached(long expires, Snapshot snapshot) {}

    private final Map<ColonyId, Cached> cache = new HashMap<>();

    void invalidate(final ColonyId colony)
    {
        cache.remove(colony);
    }

    void clear()
    {
        cache.clear();
    }

    List<String> status(final IColony colony)
    {
        final Snapshot snapshot = current(colony);
        if (snapshot == null)
        {
            return List.of();
        }
        final List<String> lines = new ArrayList<>();
        final int count = snapshot.districts().size();
        final long occupied = snapshot.districts().values().stream().filter(district -> district.buildings() > 0).count();
        final long manual = snapshot.districts().values().stream().filter(District::manual).count();
        lines.add("District planning · " + occupied + " occupied districts on a " + CELL_SIZE + "-block grid"
          + (manual > 0 ? " · " + manual + " manual" : "") + (count > MAX_DETAILS ? " · showing " + MAX_DETAILS : ""));
        if (snapshot.deferred())
        {
            lines.add("District planning · automatic classifications wait for a bounded building review");
        }
        snapshot.districts().values().stream()
          .sorted(Comparator.comparing(District::manual).reversed().thenComparing(Comparator.comparingInt(District::buildings).reversed())
            .thenComparingInt(district -> district.cell().x()).thenComparingInt(district -> district.cell().z()))
          .limit(MAX_DETAILS)
          .forEach(district -> lines.add("District " + district.type().label + " at cell " + district.cell().x() + ", "
            + district.cell().z() + " · " + district.buildings() + " buildings" + (district.manual() ? " · manual" : "")));
        return List.copyOf(lines);
    }

    ToIntFunction<BlockPos> preference(final IColony colony, final Block hut)
    {
        final Type type = type(BuiltInRegistries.BLOCK.getKey(hut));
        if (type == Type.MIXED)
        {
            return null;
        }
        final Snapshot snapshot = current(colony);
        return snapshot == null || snapshot.districts().values().stream().noneMatch(district -> district.type() == type || district.manual())
          ? null : site -> snapshot.preference(type, site);
    }

    Snapshot current(final IColony colony)
    {
        if (!AutopilotConfig.live(colony, AutopilotConfig.PLAN_DISTRICTS)
              || !(colony.getWorld() instanceof ServerLevel level) || !level.isLoaded(colony.getCenter()))
        {
            return null;
        }
        final ColonyId key = ColonyAutopilot.colonyKey(colony);
        final long now = level.getGameTime();
        final Cached previous = cache.get(key);
        if (previous != null && now < previous.expires() && previous.snapshot().origin().equals(colony.getCenter()))
        {
            return overlay(colony, level, previous.snapshot());
        }
        final var buildings = colony.getServerBuildingManager().getBuildings().values();
        final Snapshot snapshot = buildings.size() > MAX_BUILDINGS
          ? new Snapshot(colony.getCenter(), Map.of(), true)
          : infer(colony.getCenter(), buildings.stream().filter(building -> building.getBuildingLevel() > 0 && !building.isDeconstructed())
            .map(building -> new Hut(building.getID(), type(BuiltInRegistries.BLOCK.getKey(building.getBuildingType().getBuildingBlock())))).toList());
        cache.put(key, new Cached(now + CACHE_TICKS, snapshot));
        return overlay(colony, level, snapshot);
    }

    private static Snapshot overlay(final IColony colony, final ServerLevel level, final Snapshot inferred)
    {
        final var entries = DistrictDesignations.get(level, colony.getID());
        return inferred.withDesignations(entries.stream().filter(entry -> claimedAnchor(colony, level, entry.anchor())).toList());
    }

    static boolean claimedAnchor(final IColony colony, final ServerLevel level, final BlockPos anchor)
    {
        return level.isLoaded(anchor) && IColonyManager.getInstance().getColonyByPosFromWorld(level, anchor) == colony;
    }

    static Snapshot infer(final BlockPos origin, final Collection<Hut> huts)
    {
        final Map<Cell, Map<Type, Integer>> counts = new HashMap<>();
        for (final Hut hut : huts)
        {
            final Cell cell = Cell.forPosition(origin, hut.position());
            counts.computeIfAbsent(cell, ignored -> new EnumMap<>(Type.class)).merge(hut.type(), 1, Integer::sum);
        }
        final Map<Cell, District> result = new HashMap<>();
        for (final var entry : counts.entrySet())
        {
            final int total = entry.getValue().values().stream().mapToInt(Integer::intValue).sum();
            final Type dominant = entry.getValue().entrySet().stream().filter(group -> group.getValue() > total / 2)
              .map(Map.Entry::getKey).findFirst().orElse(Type.MIXED);
            result.put(entry.getKey(), new District(entry.getKey(), dominant, total, false));
        }
        return new Snapshot(origin.immutable(), Map.copyOf(result), false);
    }

    static Type type(final ResourceLocation block)
    {
        if (!"minecolonies".equals(block.getNamespace()))
        {
            return Type.MIXED;
        }
        return switch (block.getPath())
        {
            case "blockhutcitizen", "blockhuttavern" -> Type.RESIDENTIAL;
            case "blockhutfarmer", "blockhutplantation", "blockhutlumberjack", "blockhutfisherman", "blockhutshepherd",
                 "blockhutcowboy", "blockhutswineherder", "blockhutchickenherder", "blockhutrabbithutch", "blockhutbeekeeper",
                 "blockhutcomposter", "blockhutflorist", "blockhutstable" -> Type.AGRICULTURAL;
            case "blockhutbuilder", "blockhutminer", "blockhutnetherworker", "blockhutsawmill", "blockhutblacksmith",
                 "blockhutstonemason", "blockhutsmeltery", "blockhutstonesmeltery", "blockhutmechanic", "blockhutfletcher",
                 "blockhutbaker", "blockhutcrusher", "blockhutglassblower", "blockhutconcretemixer", "blockhutdyer",
                 "blockhutsifter", "blockhutalchemist" -> Type.INDUSTRIAL;
            case "blockhutwarehouse", "blockhutdeliveryman" -> Type.LOGISTICS;
            case "blockhutuniversity", "blockhutschool", "blockhutlibrary", "blockhutenchanter" -> Type.EDUCATIONAL;
            case "blockhutguardtower", "blockhutbarracks", "blockhutbarrackstower", "blockhutgatehouse", "blockhutarchery",
                 "blockhutcombatacademy" -> Type.MILITARY;
            case "blockhuttownhall", "blockhutkitchen", "blockhutcook", "blockhuthospital", "blockhutgraveyard",
                 "blockhutmysticalsite" -> Type.CIVIC;
            default -> Type.MIXED;
        };
    }
}
