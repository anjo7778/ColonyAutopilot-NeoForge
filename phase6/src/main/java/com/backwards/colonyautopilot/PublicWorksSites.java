// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Set;
import java.util.TreeMap;

/** The exact approved schematic identity and bounds are kept apart from legacy decoration reservations. */
final class PublicWorksSites extends SavedData
{
    private static final String NAME = "colonyautopilot_public_works";
    private static final Factory<PublicWorksSites> FACTORY = new Factory<>(PublicWorksSites::new, PublicWorksSites::load, null);
    private static final int MAX_SITES_PER_COLONY = 256;
    private final Map<Integer, NavigableMap<BlockPos, Site>> sites = new HashMap<>();
    private final Map<Integer, Set<Connection>> connections = new HashMap<>();
    private final Map<Integer, Set<BlockPos>> crossings = new HashMap<>();

    enum Purpose
    {
        UNCLASSIFIED, RURAL, RESIDENTIAL, INDUSTRIAL, MAIN, MILITARY, CIVIC;

        String id()
        {
            return name().toLowerCase(Locale.ROOT);
        }

        static Purpose fromId(final String value)
        {
            for (final Purpose purpose : values())
            {
                if (purpose.id().equalsIgnoreCase(value))
                {
                    return purpose;
                }
            }
            return null;
        }
    }

    record Connection(BlockPos first, BlockPos second)
    {
        static Connection between(final BlockPos first, final BlockPos second)
        {
            return first.compareTo(second) < 0 ? new Connection(first, second) : new Connection(second, first);
        }
    }

    record Design(String pack, String path, String rotation, BlockPos start, BlockPos end)
    {
    }

    record Site(Design original, Design upgrade, boolean automaticAttempted, Purpose purpose)
    {
        Site(final Design original, final Design upgrade)
        {
            this(original, upgrade, false, Purpose.UNCLASSIFIED);
        }

        Design current(final String pack, final String path, final String rotation)
        {
            if (matches(upgrade, pack, path, rotation))
            {
                return upgrade;
            }
            return matches(original, pack, path, rotation) ? original : null;
        }

        private static boolean matches(final Design design, final String pack, final String path, final String rotation)
        {
            return design != null && design.pack.equals(pack) && design.path.equals(path) && design.rotation.equals(rotation);
        }
    }

    static PublicWorksSites get(final ServerLevel level)
    {
        return level.getDataStorage().computeIfAbsent(FACTORY, NAME);
    }

    static PublicWorksSites find(final ServerLevel level)
    {
        return level.getDataStorage().get(FACTORY, NAME);
    }

    Site get(final int colony, final BlockPos at)
    {
        final var projects = sites.get(colony);
        return projects == null ? null : projects.get(at);
    }

    boolean recordedAt(final int colony, final int x, final int z, final String pack, final String path, final String rotation)
    {
        final var projects=sites.get(colony);
        if(projects==null){return false;}
        for(var entry:projects.entrySet()){
            final var at=entry.getKey();
            if(at.getX()==x && at.getZ()==z && entry.getValue().current(pack,path,rotation)!=null){return true;}
        }
        return false;
    }

    BlockPos nextAnchor(final int colony, final BlockPos after)
    {
        final var projects = sites.get(colony);
        if (projects == null || projects.isEmpty())
        {
            return null;
        }
        final BlockPos next = after == null ? null : projects.higherKey(after);
        return next == null ? projects.firstKey() : next;
    }

    List<BlockPos> anchors(final int colony, final int limit)
    {
        final var projects = sites.get(colony);
        return projects == null ? List.of() : projects.navigableKeySet().stream().limit(limit).toList();
    }

    boolean hasRoom(final int colony, final BlockPos at)
    {
        final var projects = sites.get(colony);
        return projects == null || projects.containsKey(at) || projects.size() < MAX_SITES_PER_COLONY;
    }

    void put(final int colony, final BlockPos at, final Site site)
    {
        sites.computeIfAbsent(colony, key -> new TreeMap<>()).put(at.immutable(), site);
        setDirty();
    }

    void automaticAttempted(final int colony, final BlockPos at, final boolean attempted)
    {
        final Site site = get(colony, at);
        if (site != null && site.automaticAttempted() != attempted)
        {
            put(colony, at, new Site(site.original(), site.upgrade(), attempted, site.purpose()));
        }
    }

    void purpose(final int colony, final BlockPos at, final Purpose purpose)
    {
        final Site site = get(colony, at);
        if (site != null && site.purpose() != purpose)
        {
            put(colony, at, new Site(site.original(), site.upgrade(), site.automaticAttempted(), purpose));
        }
    }

    Set<Connection> attemptedConnections(final int colony)
    {
        return connections.getOrDefault(colony, Set.of());
    }

    boolean canTrackConnection(final int colony)
    {
        return attemptedConnections(colony).size() < MAX_SITES_PER_COLONY;
    }

    void recordConnection(final int colony, final Connection connection)
    {
        if (canTrackConnection(colony) && connections.computeIfAbsent(colony, key -> new HashSet<>()).add(connection))
        {
            setDirty();
        }
    }

    boolean attemptedCrossing(final int colony, final BlockPos anchor)
    {
        return crossings.getOrDefault(colony, Set.of()).contains(anchor);
    }

    boolean canTrackCrossing(final int colony)
    {
        return crossings.getOrDefault(colony, Set.of()).size() < MAX_SITES_PER_COLONY;
    }

    void recordCrossing(final int colony, final BlockPos anchor)
    {
        if (canTrackCrossing(colony) && crossings.computeIfAbsent(colony, key -> new HashSet<>()).add(anchor.immutable()))
        {
            setDirty();
        }
    }

    void prune(final int colony, final Set<Long> reservations)
    {
        final var existing = sites.get(colony);
        if (existing != null && existing.keySet().removeIf(at -> !reservations.contains(at.asLong())))
        {
            setDirty();
        }
    }

    void removeColony(final int colony)
    {
        final boolean removedConnections = connections.remove(colony) != null;
        final boolean removedCrossings = crossings.remove(colony) != null;
        if (sites.remove(colony) != null || removedConnections || removedCrossings)
        {
            setDirty();
        }
    }

    @Override
    public CompoundTag save(final CompoundTag root, final HolderLookup.Provider registries)
    {
        final ListTag entries = new ListTag();
        sites.forEach((colony, projects) -> projects.forEach((at, site) -> {
            final CompoundTag tag = new CompoundTag();
            tag.putInt("colony", colony);
            tag.putLong("anchor", at.asLong());
            tag.put("original", write(site.original()));
            if (site.upgrade() != null)
            {
                tag.put("upgrade", write(site.upgrade()));
            }
            if (site.automaticAttempted())
            {
                tag.putBoolean("automaticAttempted", true);
            }
            if (site.purpose() != Purpose.UNCLASSIFIED)
            {
                tag.putString("purpose", site.purpose().id());
            }
            entries.add(tag);
        }));
        root.put("sites", entries);
        final ListTag attempted = new ListTag();
        connections.forEach((colony, pairs) -> pairs.forEach(pair -> {
            final CompoundTag tag = new CompoundTag();
            tag.putInt("colony", colony);
            tag.putLong("first", pair.first().asLong());
            tag.putLong("second", pair.second().asLong());
            attempted.add(tag);
        }));
        root.put("roadAttempts", attempted);
        final ListTag crossingAttempts = new ListTag();
        crossings.forEach((colony, anchors) -> anchors.forEach(anchor -> {
            final CompoundTag tag = new CompoundTag();
            tag.putInt("colony", colony);
            tag.putLong("anchor", anchor.asLong());
            crossingAttempts.add(tag);
        }));
        root.put("crossingAttempts", crossingAttempts);
        return root;
    }

    private static CompoundTag write(final Design design)
    {
        final CompoundTag tag = new CompoundTag();
        tag.putString("pack", design.pack());
        tag.putString("path", design.path());
        tag.putString("rotation", design.rotation());
        tag.putLong("start", design.start().asLong());
        tag.putLong("end", design.end().asLong());
        return tag;
    }

    static PublicWorksSites load(final CompoundTag root, final HolderLookup.Provider registries)
    {
        final PublicWorksSites data = new PublicWorksSites();
        final ListTag entries = root.getList("sites", Tag.TAG_COMPOUND);
        for (int index = 0; index < entries.size(); index++)
        {
            final CompoundTag tag = entries.getCompound(index);
            final int colony = tag.getInt("colony");
            final BlockPos anchor = BlockPos.of(tag.getLong("anchor"));
            final Design original = read(tag.getCompound("original"));
            if (original != null && data.hasRoom(colony, anchor))
            {
                final Purpose purpose = Purpose.fromId(tag.getString("purpose"));
                data.put(colony, anchor, new Site(original, read(tag.getCompound("upgrade")), tag.getBoolean("automaticAttempted"),
                  purpose == null ? Purpose.UNCLASSIFIED : purpose));
            }
        }
        final ListTag attempted = root.getList("roadAttempts", Tag.TAG_COMPOUND);
        for (int index = 0; index < attempted.size(); index++)
        {
            final CompoundTag tag = attempted.getCompound(index);
            final var pair = Connection.between(BlockPos.of(tag.getLong("first")), BlockPos.of(tag.getLong("second")));
            if (!pair.first().equals(pair.second()))
            {
                data.recordConnection(tag.getInt("colony"), pair);
            }
        }
        final ListTag crossingAttempts = root.getList("crossingAttempts", Tag.TAG_COMPOUND);
        for (final Tag entry : crossingAttempts)
        {
            if (entry instanceof CompoundTag tag && tag.getInt("colony") > 0 && tag.contains("anchor", Tag.TAG_LONG))
            {
                data.recordCrossing(tag.getInt("colony"), BlockPos.of(tag.getLong("anchor")));
            }
        }
        data.setDirty(false);
        return data;
    }

    private static Design read(final CompoundTag tag)
    {
        if (!tag.contains("rotation", Tag.TAG_STRING) || !tag.contains("start", Tag.TAG_LONG) || !tag.contains("end", Tag.TAG_LONG))
        {
            return null;
        }
        return new Design(tag.getString("pack"), tag.getString("path"), tag.getString("rotation"),
          BlockPos.of(tag.getLong("start")), BlockPos.of(tag.getLong("end")));
    }
}
