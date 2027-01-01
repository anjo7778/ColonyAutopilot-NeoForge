// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import com.minecolonies.api.colony.IColony;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

final class GrowthProfileSettings extends SavedData
{
    static final int PROFILE_LIMIT = 8;
    static final int OVERRIDE_LIMIT = 64;
    private static final String NAME = "colonyautopilot_growth_profiles";
    private static final Factory<GrowthProfileSettings> FACTORY = new Factory<>(GrowthProfileSettings::new, GrowthProfileSettings::load, null);

    enum Mode
    {
        DEFAULT, EXTEND, COMBINE, CUSTOMIZE, REPLACE;

        static Mode parse(final String value)
        {
            try
            {
                return valueOf(value.toUpperCase(Locale.ROOT));
            }
            catch (final IllegalArgumentException ignored)
            {
                return null;
            }
        }
    }

    /** A count of zero excludes a type. A cap of -1 leaves its count unchanged. */
    record Override(int cap, int priority, String preferredPack)
    {
        Override(final int cap, final int priority)
        {
            this(cap, priority, "");
        }

        Override
        {
            if (cap < -1 || cap > 256 || priority < -1 || priority > 100 || preferredPack == null || preferredPack.length() > 128)
            {
                throw new IllegalArgumentException("Invalid building profile override");
            }
        }
    }

    record Selection(Mode mode, List<ResourceLocation> profiles, Map<ResourceLocation, Override> overrides)
    {
        static final Selection IMPLICIT = new Selection(Mode.EXTEND, List.of(), Map.of());

        Selection
        {
            if (profiles.size() > PROFILE_LIMIT || overrides.size() > OVERRIDE_LIMIT)
            {
                throw new IllegalArgumentException("Too many growth profile settings");
            }
            profiles = profiles.stream().distinct().toList();
            overrides = Map.copyOf(overrides);
        }
    }

    private final Map<Integer, Selection> colonies = new LinkedHashMap<>();

    private static GrowthProfileSettings find(final IColony colony, final boolean create)
    {
        if (!(colony.getWorld() instanceof ServerLevel level))
        {
            return null;
        }
        return create ? level.getDataStorage().computeIfAbsent(FACTORY, NAME) : level.getDataStorage().get(FACTORY, NAME);
    }

    static Selection get(final IColony colony)
    {
        final var data = find(colony, false);
        return data == null ? Selection.IMPLICIT : data.selection(colony.getID());
    }

    static boolean change(final IColony colony, final Selection next)
    {
        final var data = find(colony, !next.equals(Selection.IMPLICIT));
        if (data == null || !data.update(colony.getID(), next))
        {
            return false;
        }
        GrowthProfiles.selectionChanged(colony);
        return true;
    }

    static void forget(final IColony colony)
    {
        final var data = find(colony, false);
        if (data != null)
        {
            data.update(colony.getID(), Selection.IMPLICIT);
        }
    }

    Selection selection(final int id)
    {
        return colonies.getOrDefault(id, Selection.IMPLICIT);
    }

    boolean update(final int id, final Selection next)
    {
        if (next.equals(selection(id)))
        {
            return false;
        }
        if (next.equals(Selection.IMPLICIT))
        {
            colonies.remove(id);
        }
        else
        {
            colonies.put(id, next);
        }
        setDirty();
        return true;
    }

    static GrowthProfileSettings load(final CompoundTag root, final HolderLookup.Provider registries)
    {
        final var result = new GrowthProfileSettings();
        for (final Tag raw : root.getList("colonies", Tag.TAG_COMPOUND))
        {
            final var row = (CompoundTag) raw;
            final int id = row.getInt("id");
            final Mode mode = Mode.parse(row.getString("mode"));
            if (id <= 0 || mode == null)
            {
                continue;
            }
            final List<ResourceLocation> profiles = new ArrayList<>();
            row.getList("profiles", Tag.TAG_STRING).stream().limit(PROFILE_LIMIT).forEach(tag -> {
                final var profile = GrowthProfileDefinition.id(tag.getAsString());
                if (profile != null)
                {
                    profiles.add(profile);
                }
            });
            final Map<ResourceLocation, Override> overrides = new LinkedHashMap<>();
            row.getList("overrides", Tag.TAG_COMPOUND).stream().limit(OVERRIDE_LIMIT).map(CompoundTag.class::cast).forEach(tag -> {
                final var block = GrowthProfileDefinition.id(tag.getString("hut"));
                if (block != null)
                {
                    final int cap = tag.getInt("cap");
                    final int priority = tag.getInt("priority");
                    if (cap >= -1 && cap <= 256 && priority >= -1 && priority <= 100)
                    {
                        final String preferred = tag.getString("preferredPack");
                        overrides.putIfAbsent(block, new Override(cap, priority, preferred.length() <= 128 ? preferred : ""));
                    }
                }
            });
            result.colonies.putIfAbsent(id, new Selection(mode, profiles, overrides));
        }
        return result;
    }

    @java.lang.Override
    public CompoundTag save(final CompoundTag root, final HolderLookup.Provider registries)
    {
        final var rows = new ListTag();
        colonies.forEach((id, selection) -> {
            final var row = new CompoundTag();
            row.putInt("id", id);
            row.putString("mode", selection.mode().name());
            final var profiles = new ListTag();
            selection.profiles().forEach(profile -> profiles.add(StringTag.valueOf(profile.toString())));
            row.put("profiles", profiles);
            final var overrides = new ListTag();
            selection.overrides().entrySet().stream().sorted(Map.Entry.comparingByKey()).forEach(entry -> {
                final var option = new CompoundTag();
                option.putString("hut", entry.getKey().toString());
                option.putInt("cap", entry.getValue().cap());
                option.putInt("priority", entry.getValue().priority());
                if (!entry.getValue().preferredPack().isEmpty())
                {
                    option.putString("preferredPack", entry.getValue().preferredPack());
                }
                overrides.add(option);
            });
            row.put("overrides", overrides);
            rows.add(row);
        });
        root.put("colonies", rows);
        return root;
    }
}
