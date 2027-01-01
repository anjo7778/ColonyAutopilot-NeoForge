// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import com.minecolonies.api.colony.IColony;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Last saved pre-admission evidence. Only live ColonyPlanning decisions can dispatch work. */
public final class PlanningGraph extends SavedData
{
    static final int MAX_NODES = 512;
    static final int MAX_GOALS = 64;
    static final int MAX_EDGES = 2048;
    private static final int MAX_COLONIES = 256;
    private static final int MAX_ID = 512;
    private static final int MAX_TEXT = 260;
    private static final int SCHEMA = 1;
    private static final String FILE = "colonyautopilot_dependencies";
    private static final Set<String> STATES = Set.of("DONE", "IN_PROGRESS", "ACTION", "WAIT", "BLOCKED", "UNREVIEWED");
    private static final Factory<PlanningGraph> FACTORY = new Factory<>(PlanningGraph::new, PlanningGraph::load, null);

    public record Goal(String id, String title, int priority, String authority) {}

    /** Each requirement group is mandatory. A single node in a group's alternatives may satisfy it. */
    public record Node(String id, String label, String state, String reason, String action, List<List<String>> requirements)
    {
        public Node { requirements = requirements.stream().map(List::copyOf).toList(); }
    }

    public record Snapshot(long observedAt, boolean limited, List<Goal> goals, Map<String, Node> nodes)
    {
        public Snapshot
        {
            goals = List.copyOf(goals);
            nodes = Map.copyOf(nodes);
        }

        private boolean sameEvidence(final Snapshot other)
        {
            return other != null && limited == other.limited && goals.equals(other.goals) && nodes.equals(other.nodes);
        }
    }

    private final LinkedHashMap<Integer, Snapshot> colonies = new LinkedHashMap<>();
    private CompoundTag unsupportedData;

    private PlanningGraph() {}

    public static Snapshot lastSaved(final IColony colony)
    {
        if (!(colony.getWorld() instanceof ServerLevel level) || !level.getServer().isSameThread()) { return null; }
        final var store = level.getDataStorage().get(FACTORY, FILE);
        return store == null ? null : store.colonies.get(colony.getID());
    }

    static String saveIssue(final IColony colony)
    {
        if (!(colony.getWorld() instanceof ServerLevel level) || !level.getServer().isSameThread()) { return null; }
        final var store = level.getDataStorage().get(FACTORY, FILE);
        return store == null ? null : store.saveIssue();
    }

    String saveIssue()
    {
        if (unsupportedData == null) { return null; }
        final String schema = unsupportedData.contains("schema", Tag.TAG_INT) ? Integer.toString(unsupportedData.getInt("schema")) : "unrecognized";
        return "Saved dependencies · unsupported schema " + schema + " · existing data preserved";
    }

    static void record(final ServerLevel level, final int colony, final Snapshot snapshot)
    {
        if (snapshot.goals().isEmpty() && level.getDataStorage().get(FACTORY, FILE) == null) { return; }
        level.getDataStorage().computeIfAbsent(FACTORY, FILE).put(colony, snapshot);
    }

    static void remove(final ServerLevel level, final int colony)
    {
        final var store = level.getDataStorage().get(FACTORY, FILE);
        if (store != null && store.colonies.remove(colony) != null) { store.setDirty(); }
    }

    void put(final int colony, final Snapshot snapshot)
    {
        if (unsupportedData != null || colony <= 0 || snapshot.sameEvidence(colonies.get(colony))
              || snapshot.goals().isEmpty() && !colonies.containsKey(colony)) { return; }
        colonies.remove(colony);
        if (colonies.size() >= MAX_COLONIES) { colonies.pollFirstEntry(); }
        colonies.put(colony, snapshot);
        setDirty();
    }

    Snapshot find(final int colony) { return colonies.get(colony); }

    static PlanningGraph load(final CompoundTag root, final HolderLookup.Provider registries)
    {
        final PlanningGraph store = new PlanningGraph();
        if (root.isEmpty()) { return store; }
        if (!root.contains("schema", Tag.TAG_INT) || root.getInt("schema") != SCHEMA)
        {
            store.unsupportedData = root.copy();
            ColonyAutopilot.LOGGER.warn("{}. Live planning continues from native colony state.", store.saveIssue());
            return store;
        }
        for (final Tag entry : root.getList("colonies", Tag.TAG_COMPOUND).stream().limit(MAX_COLONIES).toList())
        {
            final CompoundTag data = (CompoundTag) entry;
            final int colony = data.getInt("colony");
            if (colony > 0) { store.colonies.putIfAbsent(colony, read(data)); }
        }
        return store;
    }

    private static Snapshot read(final CompoundTag data)
    {
        final Map<String, Node> nodes = new LinkedHashMap<>();
        final var encodedNodes = data.getList("nodes", Tag.TAG_COMPOUND);
        final var encodedGoals = data.getList("goals", Tag.TAG_COMPOUND);
        int left = MAX_EDGES;
        for (final Tag entry : encodedNodes.stream().limit(MAX_NODES).toList())
        {
            final CompoundTag node = (CompoundTag) entry;
            final String id = node.getString("id");
            final String state = node.getString("state");
            if (!validId(id) || !STATES.contains(state) || nodes.containsKey(id)) { continue; }
            final List<List<String>> groups = new ArrayList<>();
            for (final Tag encoded : node.getList("groups", Tag.TAG_LIST))
            {
                if (left <= 0 || groups.size() >= MAX_NODES) { break; }
                final var group = ((ListTag) encoded).stream().limit(left).map(Tag::getAsString).filter(PlanningGraph::validId).toList();
                if (!group.isEmpty()) { groups.add(group); left -= group.size(); }
            }
            nodes.put(id, new Node(id, text(node.getString("label")), state, text(node.getString("reason")), text(node.getString("action")), groups));
        }
        nodes.replaceAll((id, node) -> new Node(node.id(), node.label(), node.state(), node.reason(), node.action(), node.requirements().stream()
          .map(group -> group.stream().filter(nodes::containsKey).toList()).filter(group -> !group.isEmpty()).toList()));
        final var goals = encodedGoals.stream().limit(MAX_GOALS).map(CompoundTag.class::cast).filter(goal -> nodes.containsKey(goal.getString("id")))
          .map(goal -> new Goal(goal.getString("id"), text(goal.getString("title")), Math.clamp(goal.getInt("priority"), 0, 100),
            text(goal.getString("authority")))).distinct().toList();
        return new Snapshot(Math.max(0, data.getLong("tick")), data.getBoolean("limited") || left == 0
          || encodedNodes.size() > MAX_NODES || encodedGoals.size() > MAX_GOALS, goals, nodes);
    }

    @Override
    public CompoundTag save(final CompoundTag root, final HolderLookup.Provider registries)
    {
        if (unsupportedData != null) { return unsupportedData.copy(); }
        root.putInt("schema", SCHEMA);
        final var saved = new ListTag();
        colonies.forEach((colony, snapshot) -> {
            final var data = new CompoundTag();
            data.putInt("colony", colony);
            data.putLong("tick", snapshot.observedAt());
            data.putBoolean("limited", snapshot.limited());
            final var goals = new ListTag();
            snapshot.goals().forEach(goal -> {
                final var entry = new CompoundTag();
                entry.putString("id", goal.id());
                entry.putString("title", goal.title());
                entry.putInt("priority", goal.priority());
                entry.putString("authority", goal.authority());
                goals.add(entry);
            });
            data.put("goals", goals);
            final var nodes = new ListTag();
            snapshot.nodes().entrySet().stream().sorted(Map.Entry.comparingByKey()).map(Map.Entry::getValue).forEach(node -> {
                final var entry = new CompoundTag();
                entry.putString("id", node.id());
                entry.putString("label", node.label());
                entry.putString("state", node.state());
                entry.putString("reason", node.reason());
                entry.putString("action", node.action());
                final var requirements = new ListTag();
                node.requirements().forEach(group -> {
                    final var alternatives = new ListTag();
                    group.forEach(id -> alternatives.add(StringTag.valueOf(id)));
                    requirements.add(alternatives);
                });
                entry.put("groups", requirements);
                nodes.add(entry);
            });
            data.put("nodes", nodes);
            saved.add(data);
        });
        root.put("colonies", saved);
        return root;
    }

    static String boundedId(final String id)
    {
        return id.length() <= MAX_ID ? id : id.substring(0, MAX_ID - 38) + "/"
          + java.util.UUID.nameUUIDFromBytes(id.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    private static boolean validId(final String id) { return !id.isBlank() && id.length() <= MAX_ID; }

    static String text(final String value)
    {
        return value.length() <= MAX_TEXT ? value : value.substring(0, MAX_TEXT - 1) + "…";
    }
}
