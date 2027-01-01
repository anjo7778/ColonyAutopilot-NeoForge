// Colony Autopilot - created by Backwards - https://www.curseforge.com/members/backwards/projects - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

final class CareerRecords extends SavedData
{
    private static final String FILE = "colonyautopilot_careers";
    private static final Factory<CareerRecords> FACTORY = new Factory<>(CareerRecords::new, CareerRecords::load, null);
    private final Map<Integer, Map<UUID, CareerProgress.Record>> colonies = new HashMap<>();
    private final Map<Integer, Map<UUID, Integer>> mentorships = new HashMap<>();

    static CareerRecords get(final ServerLevel level)
    {
        return level.getDataStorage().computeIfAbsent(FACTORY, FILE);
    }

    static CareerRecords find(final ServerLevel level)
    {
        return level.getDataStorage().get(FACTORY, FILE);
    }

    CareerProgress.Record read(final int colony, final UUID citizen)
    {
        return colonies.getOrDefault(colony, Map.of()).getOrDefault(citizen, CareerProgress.Record.EMPTY);
    }

    boolean isMentor(final int colony, final UUID citizen)
    {
        return mentorships.getOrDefault(colony, Map.of()).containsKey(citizen);
    }

    boolean hasProgramParticipants(final int colony)
    {
        return colonies.getOrDefault(colony, Map.of()).values().stream()
          .anyMatch(record -> record.libraryUntil() > 0 || record.training() != null);
    }

    void write(final int colony, final UUID citizen, final CareerProgress.Record record)
    {
        final var before = read(colony, citizen);
        if (!before.equals(record))
        {
            colonies.computeIfAbsent(colony, ignored -> new HashMap<>()).put(citizen, record);
            final UUID previousMentor = mentor(before);
            final UUID nextMentor = mentor(record);
            if (!java.util.Objects.equals(previousMentor, nextMentor))
            {
                updateMentor(colony, previousMentor, -1);
                updateMentor(colony, nextMentor, 1);
            }
            setDirty();
        }
    }

    void remove(final int colony, final UUID citizen)
    {
        final var records = colonies.get(colony);
        final var removed = records == null ? null : records.remove(citizen);
        if (removed != null)
        {
            updateMentor(colony, mentor(removed), -1);
            if (records.isEmpty())
            {
                colonies.remove(colony);
            }
            setDirty();
        }
    }

    void removeColony(final int colony)
    {
        if (colonies.remove(colony) != null)
        {
            mentorships.remove(colony);
            setDirty();
        }
    }

    private static UUID mentor(final CareerProgress.Record record)
    {
        return record.training() == null ? null : record.training().mentor();
    }

    private void updateMentor(final int colony, final UUID mentor, final int delta)
    {
        if (mentor == null)
        {
            return;
        }
        final var counts = mentorships.computeIfAbsent(colony, ignored -> new HashMap<>());
        counts.compute(mentor, (key, count) -> {
            final int next = (count == null ? 0 : count) + delta;
            return next > 0 ? next : null;
        });
        if (counts.isEmpty())
        {
            mentorships.remove(colony);
        }
    }

    @Override
    public CompoundTag save(final CompoundTag tag, final HolderLookup.Provider registries)
    {
        final ListTag entries = new ListTag();
        colonies.forEach((colony, people) -> people.forEach((citizen, record) -> {
            final CompoundTag citizenData = new CompoundTag();
            citizenData.putInt("colony", colony);
            citizenData.putUUID("citizen", citizen);
            if (record.current() != null)
            {
                citizenData.putString("current", record.current().toString());
            }
            citizenData.putInt("educationCompleted", record.educationCompleted());
            citizenData.putLong("libraryUntil", record.libraryUntil());
            if (record.librarySite() != null)
            {
                citizenData.putLong("librarySite", record.librarySite().asLong());
            }
            citizenData.putBoolean("educationEvidence", record.educationEvidence());
            citizenData.putLong("trainingRetryAt", record.trainingRetryAt());
            final CompoundTag history = new CompoundTag();
            record.history().forEach((profession, role) -> {
                final CompoundTag savedRole = new CompoundTag();
                savedRole.putInt("productiveDays", role.productiveDays());
                savedRole.putLong("lastDay", role.lastProductiveDay());
                savedRole.putInt("primary", role.primary());
                savedRole.putInt("secondary", role.secondary());
                savedRole.putBoolean("internship", role.internship());
                savedRole.putBoolean("apprenticeship", role.apprenticeship());
                history.put(profession.toString(), savedRole);
            });
            citizenData.put("history", history);
            final var training = record.training();
            if (training != null)
            {
                final CompoundTag savedTraining = new CompoundTag();
                savedTraining.putString("stage", training.stage().name());
                savedTraining.putString("target", training.target().toString());
                savedTraining.putUUID("mentor", training.mentor());
                savedTraining.putLong("remaining", training.remaining());
                savedTraining.putLong("sampledAt", training.sampledAt());
                savedTraining.putLong("deadline", training.deadline());
                savedTraining.putBoolean("practiced", training.practiced());
                savedTraining.putBoolean("practical", training.practical());
                citizenData.put("training", savedTraining);
            }
            entries.add(citizenData);
        }));
        tag.put("citizens", entries);
        return tag;
    }

    static CareerRecords load(final CompoundTag tag, final HolderLookup.Provider registries)
    {
        final CareerRecords data = new CareerRecords();
        final ListTag entries = tag.getList("citizens", Tag.TAG_COMPOUND);
        for (int index = 0; index < entries.size(); index++)
        {
            final CompoundTag citizen = entries.getCompound(index);
            if (!citizen.hasUUID("citizen") || !citizen.contains("colony", Tag.TAG_INT))
            {
                continue;
            }
            final CompoundTag history = citizen.getCompound("history");
            final Map<ResourceLocation, CareerProgress.Role> roles = new LinkedHashMap<>();
            for (final String key : history.getAllKeys())
            {
                final ResourceLocation id = ResourceLocation.tryParse(key);
                if (id != null && history.contains(key, Tag.TAG_COMPOUND))
                {
                    final CompoundTag role = history.getCompound(key);
                    roles.put(id, new CareerProgress.Role(Math.max(0, role.getInt("productiveDays")), role.getLong("lastDay"),
                      role.getInt("primary"), role.getInt("secondary"), role.getBoolean("internship"), role.getBoolean("apprenticeship")));
                }
            }
            final ResourceLocation current = citizen.contains("current", Tag.TAG_STRING) ? ResourceLocation.tryParse(citizen.getString("current")) : null;
            final var record = new CareerProgress.Record(current, Map.copyOf(roles), loadTraining(citizen.getCompound("training")),
              Math.max(0, citizen.getInt("educationCompleted")), Math.max(0, citizen.getLong("libraryUntil")),
              citizen.contains("librarySite", Tag.TAG_LONG) ? BlockPos.of(citizen.getLong("librarySite")) : null,
              citizen.getBoolean("educationEvidence"), Math.max(0, citizen.getLong("trainingRetryAt")));
            data.write(citizen.getInt("colony"), citizen.getUUID("citizen"), record);
        }
        data.setDirty(false);
        return data;
    }

    private static CareerProgress.Training loadTraining(final CompoundTag tag)
    {
        final ResourceLocation target = tag.contains("target", Tag.TAG_STRING) ? ResourceLocation.tryParse(tag.getString("target")) : null;
        if (target == null || !tag.hasUUID("mentor"))
        {
            return null;
        }
        for (final CareerProgress.Stage stage : CareerProgress.Stage.values())
        {
            if (stage.name().equals(tag.getString("stage")))
            {
                return new CareerProgress.Training(stage, target, tag.getUUID("mentor"), Math.max(0, tag.getLong("remaining")),
                  Math.max(0, tag.getLong("sampledAt")), Math.max(0, tag.getLong("deadline")), tag.getBoolean("practiced"), tag.getBoolean("practical"));
            }
        }
        return null;
    }
}
