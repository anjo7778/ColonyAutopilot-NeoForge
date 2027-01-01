// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.HashMap;
import java.util.Map;

final class HousingData extends SavedData
{
    record Assignment(boolean protectedByPlayer, long lastMove)
    {
    }

    private static final Assignment NONE = new Assignment(false, -1);
    private final Map<Integer, Map<Integer, Assignment>> colonies = new HashMap<>();

    static HousingData get(final ServerLevel level)
    {
        return level.getDataStorage().computeIfAbsent(new SavedData.Factory<>(HousingData::new, HousingData::load, null),
          "colonyautopilot_housing");
    }

    Assignment assignment(final int colony, final int citizen)
    {
        return colonies.getOrDefault(colony, Map.of()).getOrDefault(citizen, NONE);
    }

    void lock(final int colony, final int citizen, final boolean protectedByPlayer)
    {
        set(colony, citizen, new Assignment(protectedByPlayer, assignment(colony, citizen).lastMove()));
    }

    void moved(final int colony, final int citizen, final long time)
    {
        set(colony, citizen, new Assignment(assignment(colony, citizen).protectedByPlayer(), time));
    }

    void forget(final int colony, final int citizen)
    {
        set(colony, citizen, NONE);
    }

    void forget(final int colony)
    {
        if (colonies.remove(colony) != null)
        {
            setDirty();
        }
    }

    private void set(final int colony, final int citizen, final Assignment value)
    {
        if (assignment(colony, citizen).equals(value))
        {
            return;
        }
        final Map<Integer, Assignment> records = colonies.computeIfAbsent(colony, ignored -> new HashMap<>());
        if (value.equals(NONE))
        {
            records.remove(citizen);
            if (records.isEmpty())
            {
                colonies.remove(colony);
            }
        }
        else
        {
            records.put(citizen, value);
        }
        setDirty();
    }

    @Override
    public CompoundTag save(final CompoundTag tag, final HolderLookup.Provider registries)
    {
        final ListTag entries = new ListTag();
        colonies.forEach((colony, citizens) -> citizens.forEach((id, assignment) -> {
            final CompoundTag entry = new CompoundTag();
            entry.putInt("colony", colony);
            entry.putInt("citizen", id);
            entry.putBoolean("protected", assignment.protectedByPlayer());
            entry.putLong("lastMove", assignment.lastMove());
            entries.add(entry);
        }));
        tag.put("assignments", entries);
        return tag;
    }

    static HousingData load(final CompoundTag tag, final HolderLookup.Provider registries)
    {
        final HousingData data = new HousingData();
        final ListTag entries = tag.getList("assignments", Tag.TAG_COMPOUND);
        for (int index = 0; index < entries.size(); index++)
        {
            final CompoundTag entry = entries.getCompound(index);
            final int colony = entry.getInt("colony");
            final int citizen = entry.getInt("citizen");
            final long lastMove = entry.contains("lastMove", Tag.TAG_LONG) ? Math.max(-1, entry.getLong("lastMove")) : -1;
            if (colony > 0 && citizen > 0 && (entry.getBoolean("protected") || lastMove >= 0))
            {
                data.colonies.computeIfAbsent(colony, ignored -> new HashMap<>())
                  .put(citizen, new Assignment(entry.getBoolean("protected"), lastMove));
            }
        }
        return data;
    }
}
