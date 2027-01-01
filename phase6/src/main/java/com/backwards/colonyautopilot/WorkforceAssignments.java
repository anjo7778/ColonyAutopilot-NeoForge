// Colony Autopilot - created by Backwards - https://www.curseforge.com/members/backwards/projects - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

final class WorkforceAssignments extends SavedData
{
    record Assignment(boolean protectedJob, BlockPos workplace, String job, long since)
    {
        static final Assignment EMPTY = new Assignment(false, null, "", -1);
    }

    private final Map<Integer, Map<UUID, Assignment>> colonies = new HashMap<>();

    static WorkforceAssignments get(final ServerLevel level)
    {
        return level.getDataStorage().computeIfAbsent(new Factory<>(WorkforceAssignments::new, WorkforceAssignments::load, null),
          "colonyautopilot_workforce");
    }

    Assignment assignment(final int colony, final UUID citizen)
    {
        return colonies.getOrDefault(colony, Map.of()).getOrDefault(citizen, Assignment.EMPTY);
    }

    void protect(final int colony, final UUID citizen, final boolean protect)
    {
        final var previous = assignment(colony, citizen);
        saveAssignment(colony, citizen, new Assignment(protect, previous.workplace(), previous.job(), previous.since()));
    }

    void assigned(final int colony, final UUID citizen, final BlockPos workplace, final String job, final long now)
    {
        saveAssignment(colony, citizen, new Assignment(assignment(colony, citizen).protectedJob(), workplace.immutable(), job, now));
    }

    private void saveAssignment(final int colony, final UUID citizen, final Assignment assignment)
    {
        if (!assignment.equals(assignment(colony, citizen)))
        {
            colonies.computeIfAbsent(colony, ignored -> new HashMap<>()).put(citizen, assignment);
            setDirty();
        }
    }

    void forget(final int colony, final UUID citizen)
    {
        final var citizens = colonies.get(colony);
        if (citizens != null && citizens.remove(citizen) != null)
        {
            setDirty();
        }
    }

    void forget(final int colony)
    {
        if (colonies.remove(colony) != null)
        {
            setDirty();
        }
    }

    @Override
    public CompoundTag save(final CompoundTag root, final HolderLookup.Provider registries)
    {
        final ListTag rows = new ListTag();
        colonies.forEach((colony, citizens) -> citizens.forEach((citizen, assignment) -> {
            final CompoundTag row = new CompoundTag();
            row.putInt("colony", colony);
            row.putUUID("citizen", citizen);
            row.putBoolean("protected", assignment.protectedJob());
            if (assignment.workplace() != null)
            {
                row.putLong("workplace", assignment.workplace().asLong());
                row.putString("job", assignment.job());
                row.putLong("since", assignment.since());
            }
            rows.add(row);
        }));
        root.put("assignments", rows);
        return root;
    }

    static WorkforceAssignments load(final CompoundTag root, final HolderLookup.Provider registries)
    {
        final WorkforceAssignments data = new WorkforceAssignments();
        for (final Tag tag : root.getList("assignments", Tag.TAG_COMPOUND))
        {
            if (tag instanceof CompoundTag row && row.hasUUID("citizen"))
            {
                final BlockPos workplace = row.contains("workplace") ? BlockPos.of(row.getLong("workplace")) : null;
                data.colonies.computeIfAbsent(row.getInt("colony"), ignored -> new HashMap<>())
                  .put(row.getUUID("citizen"), new Assignment(row.getBoolean("protected"), workplace, row.getString("job"),
                    workplace == null ? -1 : row.getLong("since")));
            }
        }
        return data;
    }
}
