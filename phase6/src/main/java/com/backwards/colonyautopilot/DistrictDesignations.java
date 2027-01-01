// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

final class DistrictDesignations extends SavedData
{
    static final int MAX_PER_COLONY = 64;
    private static final String FILE = "colonyautopilot_districts";
    private static final Factory<DistrictDesignations> FACTORY = new Factory<>(DistrictDesignations::new, DistrictDesignations::load, null);

    record Designation(BlockPos anchor, DistrictPlanning.Type type) {}

    private final Map<Integer, List<Designation>> designations = new HashMap<>();

    static DistrictDesignations get(final ServerLevel level)
    {
        return level.getDataStorage().computeIfAbsent(FACTORY, FILE);
    }

    static List<Designation> get(final ServerLevel level, final int colony)
    {
        final var stored = level.getDataStorage().get(FACTORY, FILE);
        return stored == null ? List.of() : stored.list(colony);
    }

    static void forget(final ServerLevel level, final int colony)
    {
        final var stored = level.getDataStorage().get(FACTORY, FILE);
        if (stored != null && stored.designations.remove(colony) != null)
        {
            stored.setDirty();
        }
    }

    List<Designation> list(final int colony)
    {
        return designations.getOrDefault(colony, List.of());
    }

    boolean assign(final int colony, final BlockPos origin, final BlockPos anchor, final DistrictPlanning.Type type)
    {
        final var cell = DistrictPlanning.Cell.forPosition(origin, anchor);
        final List<Designation> next = outside(colony, origin, cell);
        if (next.size() >= MAX_PER_COLONY)
        {
            return false;
        }
        next.add(new Designation(anchor.immutable(), type));
        update(colony, next);
        return true;
    }

    boolean clear(final int colony, final BlockPos origin, final BlockPos anchor)
    {
        final var cell = DistrictPlanning.Cell.forPosition(origin, anchor);
        final var next = outside(colony, origin, cell);
        if (next.size() == list(colony).size())
        {
            return false;
        }
        update(colony, next);
        return true;
    }

    private List<Designation> outside(final int colony, final BlockPos origin, final DistrictPlanning.Cell cell)
    {
        final List<Designation> result = new ArrayList<>(list(colony));
        result.removeIf(value -> DistrictPlanning.Cell.forPosition(origin, value.anchor()).equals(cell));
        return result;
    }

    private void update(final int colony, final List<Designation> next)
    {
        if (next.isEmpty())
        {
            designations.remove(colony);
        }
        else
        {
            designations.put(colony, List.copyOf(next));
        }
        setDirty();
    }

    @Override
    public CompoundTag save(final CompoundTag root, final HolderLookup.Provider registries)
    {
        final ListTag entries = new ListTag();
        designations.entrySet().stream().sorted(Map.Entry.comparingByKey()).forEach(colony -> {
            for (final Designation designation : colony.getValue())
            {
                final CompoundTag entry = new CompoundTag();
                entry.putInt("colony", colony.getKey());
                entry.putLong("anchor", designation.anchor().asLong());
                entry.putString("type", designation.type().id);
                entries.add(entry);
            }
        });
        root.put("designations", entries);
        return root;
    }

    static DistrictDesignations load(final CompoundTag root, final HolderLookup.Provider registries)
    {
        final DistrictDesignations data = new DistrictDesignations();
        for (final Tag tag : root.getList("designations", Tag.TAG_COMPOUND))
        {
            if (!(tag instanceof CompoundTag entry) || !entry.contains("colony", Tag.TAG_INT) || !entry.contains("anchor", Tag.TAG_LONG))
            {
                continue;
            }
            final var type = DistrictPlanning.Type.fromId(entry.getString("type"));
            final int colony = entry.getInt("colony");
            if (type == null || colony <= 0)
            {
                continue;
            }
            final var rows = data.designations.computeIfAbsent(colony, ignored -> new ArrayList<>());
            if (rows.size() < MAX_PER_COLONY)
            {
                rows.add(new Designation(BlockPos.of(entry.getLong("anchor")), type));
            }
        }
        data.designations.replaceAll((id, rows) -> List.copyOf(rows));
        return data;
    }
}
