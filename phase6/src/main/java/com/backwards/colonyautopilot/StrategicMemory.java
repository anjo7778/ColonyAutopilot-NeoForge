// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** A review checkpoint and governor project correlators. Native owners save their work and commitments independently. */
final class StrategicMemory extends SavedData
{
    private static final String FILE = "colonyautopilot_strategy";
    private static final int MAX_DEFERRED = 12;
    private static final Factory<StrategicMemory> FACTORY = new Factory<>(StrategicMemory::new, StrategicMemory::load, null);

    record Checkpoint(String policy, String goal, List<String> deferred)
    {
        Checkpoint
        {
            deferred = List.copyOf(deferred.stream().distinct().limit(MAX_DEFERRED).toList());
        }
    }

    private final Map<Integer, Checkpoint> colonies = new HashMap<>();
    private final Map<Integer, StrategicProjects> projects = new HashMap<>();

    static StrategicMemory find(final ServerLevel level)
    {
        return level.getDataStorage().get(FACTORY, FILE);
    }

    static StrategicMemory get(final ServerLevel level)
    {
        return level.getDataStorage().computeIfAbsent(FACTORY, FILE);
    }

    Checkpoint read(final int colony)
    {
        return colonies.get(colony);
    }

    void record(final int colony, final Checkpoint checkpoint)
    {
        if (!checkpoint.equals(colonies.put(colony, checkpoint)))
        {
            setDirty();
        }
    }

    StrategicProjects projects(final int colony)
    {
        return projects.computeIfAbsent(colony, ignored -> new StrategicProjects(this::setDirty));
    }

    StrategicProjects findProjects(final int colony)
    {
        return projects.get(colony);
    }

    void remove(final int colony)
    {
        final boolean hadCheckpoint = colonies.remove(colony) != null;
        final var project = projects.remove(colony);
        if (hadCheckpoint || project != null && !project.empty())
        {
            setDirty();
        }
    }

    static StrategicMemory load(final CompoundTag root, final HolderLookup.Provider registries)
    {
        final var result = new StrategicMemory();
        for (final Tag tag : root.getList("colonies", Tag.TAG_COMPOUND))
        {
            final CompoundTag entry = (CompoundTag) tag;
            if (!entry.contains("id", Tag.TAG_INT) || StrategicPolicy.Policy.parse(entry.getString("policy")) == null)
            {
                continue;
            }
            final var deferred = entry.getList("deferred", Tag.TAG_STRING).stream().limit(MAX_DEFERRED).map(Tag::getAsString).toList();
            result.colonies.put(entry.getInt("id"), new Checkpoint(entry.getString("policy"), entry.getString("goal"), deferred));
        }
        for (final Tag tag : root.getList("projects", Tag.TAG_COMPOUND))
        {
            final CompoundTag entry = (CompoundTag) tag;
            if (entry.contains("id", Tag.TAG_INT) && entry.contains("state", Tag.TAG_COMPOUND))
            {
                final var saved = StrategicProjects.load(entry.getCompound("state"), result::setDirty);
                if (!saved.empty())
                {
                    result.projects.put(entry.getInt("id"), saved);
                }
            }
        }
        return result;
    }

    @Override
    public CompoundTag save(final CompoundTag root, final HolderLookup.Provider registries)
    {
        final ListTag entries = new ListTag();
        colonies.entrySet().stream().sorted(Map.Entry.comparingByKey()).forEach(saved -> {
            final var entry = new CompoundTag();
            entry.putInt("id", saved.getKey());
            entry.putString("policy", saved.getValue().policy());
            entry.putString("goal", saved.getValue().goal());
            final var deferred = new ListTag();
            saved.getValue().deferred().forEach(id -> deferred.add(net.minecraft.nbt.StringTag.valueOf(id)));
            entry.put("deferred", deferred);
            entries.add(entry);
        });
        root.put("colonies", entries);
        final ListTag projectEntries = new ListTag();
        projects.entrySet().stream().filter(saved -> !saved.getValue().empty()).sorted(Map.Entry.comparingByKey()).forEach(saved -> {
            final var entry = new CompoundTag();
            entry.putInt("id", saved.getKey());
            entry.put("state", saved.getValue().save());
            projectEntries.add(entry);
        });
        root.put("projects", projectEntries);
        return root;
    }
}
