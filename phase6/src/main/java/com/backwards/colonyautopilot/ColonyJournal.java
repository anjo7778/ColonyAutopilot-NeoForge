// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import com.backwards.colonyautopilot.api.AddonApi;
import com.backwards.colonyautopilot.api.internal.AddonRegistry;
import com.minecolonies.api.IMinecoloniesAPI;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.permissions.Action;
import com.minecolonies.api.colony.workorders.WorkOrderType;
import com.minecolonies.api.eventbus.events.colony.ColonyDeletedModEvent;
import com.minecolonies.api.eventbus.events.colony.buildings.BuildingConstructionModEvent;
import com.minecolonies.api.research.ILocalResearch;
import com.minecolonies.api.research.util.ResearchState;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Bounded server-owned decision history and optional grouped notices. Observers do not schedule colony work. */
public final class ColonyJournal extends SavedData
{
    static final String PHYSICAL_COURIER_ITEMS = "colonyautopilot:physical_courier_items";

    public static void nativeCourierCargoAccepted(final com.minecolonies.api.colony.buildings.IBuilding workplace, final int units)
    {
        if (units > 0 && workplace != null && AutopilotConfig.get(workplace.getColony(), AutopilotConfig.WORKPLACE_COMMISSIONING))
        {
            final var stats = workplace.getModule(com.minecolonies.core.colony.buildings.modules.BuildingModules.STATS_MODULE);
            if (stats != null) { stats.incrementBy(PHYSICAL_COURIER_ITEMS, units); }
        }
    }

    public static void nativeDeliveryCompleted(final com.minecolonies.api.colony.buildings.IBuilding building,
      final com.minecolonies.api.colony.requestsystem.request.IRequest<?> request)
    {
        AddonRuntime.nativeDeliveryCompleted(building, request);
    }

    static final int HISTORY_LIMIT = 32;
    static final int GROUP_LIMIT = 3;
    static final int SIGNAL_LIMIT = 256;
    private static final int TEXT_LIMIT = 320;
    private static final long REPEAT_TICKS = 40;
    private static final String FILE = "colonyautopilot_journal";
    private static final Factory<ColonyJournal> FACTORY = new Factory<>(ColonyJournal::new, ColonyJournal::load, null);

    enum Event
    {
        RESEARCH, CONSTRUCTION, EMERGENCY, RECOVERY, DISTRICT, POLICY, PRIORITY, PLAYER, PROVIDER
    }

    record Entry(Event event, long tick, String text, String identity)
    {
        Entry(final Event event, final long tick, final String text) { this(event, tick, text, ""); }
        Entry
        {
            text = bounded(text);
            identity = bounded(identity);
        }
    }

    private record Healthy(long since, long last) {}
    private record Signal(String state, String detail, String owner, AddonApi.Capability capability) {}

    private static final class Record
    {
        final ArrayDeque<Entry> history = new ArrayDeque<>();
        final ArrayDeque<Entry> pending = new ArrayDeque<>();
        final EnumSet<EmergencyDirector.Kind> incidents = EnumSet.noneOf(EmergencyDirector.Kind.class);
        final Map<EmergencyDirector.Kind, Healthy> healthy = new EnumMap<>(EmergencyDirector.Kind.class);
        final LinkedHashMap<String, Signal> signals = new LinkedHashMap<>();
        String policy = "";
        String priority = "";
        int additional;
        long lastNotice = -1L;
    }

    private final Map<Integer, Record> colonies = new HashMap<>();

    private static ColonyJournal get(final ServerLevel level)
    {
        return level.getDataStorage().computeIfAbsent(FACTORY, FILE);
    }

    private static ColonyJournal find(final ServerLevel level)
    {
        return level.getDataStorage().get(FACTORY, FILE);
    }

    public static List<String> history(final IColony colony)
    {
        if (!(colony.getWorld() instanceof ServerLevel level))
        {
            return List.of();
        }
        final ColonyJournal journal = find(level);
        return journal == null ? List.of() : journal.entries(colony.getID()).stream()
          .map(entry -> "Day " + (entry.tick() / 24000L + 1) + " · " + entry.text()).toList();
    }

    static void recordPlayerDecision(final IColony colony, final String text)
    {
        record(colony, Event.PLAYER, text, false);
    }

    static void recordDistrict(final IColony colony, final String text)
    {
        record(colony, Event.DISTRICT, text, true);
    }

    static void recordEquipmentRecovery(final IColony colony, final int citizen, final String tools)
    {
        record(colony, Event.RECOVERY, "Worker #" + citizen + " equipment recovered · " + tools, false);
    }

    /** Called after the native University reports success. Legacy direct FINISHED inserts do not run this callback. */
    public static void nativeResearchCompleted(final IColony colony, final ILocalResearch research)
    {
        if (research != null && research.getState() == ResearchState.FINISHED && AutopilotConfig.masterOn())
        {
            if (recordState(colony, Event.RESEARCH, research.getBranch() + "/" + research.getId(), "completed",
              "Research completed · " + research.getId(), true))
            {
                publish(colony, AddonApi.EventType.RESEARCH_COMPLETED, AddonApi.Capability.RESEARCH, AddonApi.State.COMPLETED,
                  "Research completed · " + research.getId(), Map.of());
            }
        }
    }

    private static void nativeConstructionCompleted(final BuildingConstructionModEvent event)
    {
        final var building = event.getBuilding();
        final var order = event.getWorkOrder();
        if (building == null || order == null || !AutopilotConfig.masterOn())
        {
            return;
        }
        final WorkOrderType type = order.getWorkOrderType();
        if (type != WorkOrderType.BUILD && type != WorkOrderType.UPGRADE)
        {
            return;
        }
        if (recordState(building.getColony(), Event.CONSTRUCTION, Long.toString(building.getID().asLong()),
          type + "/" + order.getID() + "/" + building.getBuildingLevel(), "Construction completed · " + order.getDisplayName().getString()
            + " · level " + building.getBuildingLevel() + " at " + building.getID().toShortString(), true))
        {
            publish(building.getColony(), type == WorkOrderType.BUILD ? AddonApi.EventType.CONSTRUCTION_COMPLETED : AddonApi.EventType.UPGRADE_COMPLETED,
              AddonApi.Capability.CONSTRUCTION, AddonApi.State.COMPLETED, "Native building work completed at " + building.getID().toShortString(),
              Map.of("level", (long) building.getBuildingLevel(), "order", (long) order.getID(), "anchor", building.getID().asLong()));
        }
    }

    static void recordSettingChange(final IColony colony, final String setting, final Object before, final Object after, final String who)
    {
        if (!setting.startsWith("strategy.") || java.util.Objects.equals(before, after) || !(colony.getWorld() instanceof ServerLevel level))
        {
            return;
        }
        final ColonyJournal journal = get(level);
        final Record record = journal.colonies.computeIfAbsent(colony.getID(), ignored -> new Record());
        if (GovernorSettings.POLICY_PATH.equals(setting))
        {
            record.policy = bounded(String.valueOf(after));
            journal.setDirty();
            publish(colony, AddonApi.EventType.POLICY_CHANGED, AddonApi.Capability.STRATEGY, AddonApi.State.ACCEPTED,
              "Strategic policy changed from " + before + " to " + after, Map.of());
        }
        journal.append(colony.getID(), Event.POLICY, setting + " changed from " + before + " to " + after + " by " + who,
          level.getGameTime(), notifications(colony));
    }

    private static void publish(final IColony colony, final AddonApi.EventType type, final AddonApi.Capability capability,
      final AddonApi.State state, final String detail, final Map<String, Long> measurements)
    {
        if (colony != null && colony.getWorld() instanceof ServerLevel level)
        {
            final var ref = new AddonApi.ColonyRef(level.dimension().location(), colony.getID());
            AddonRegistry.publishColony(level.getServer(), new AddonApi.Event(type, ref, null,
              new AddonApi.Result(state, detail, measurements), level.getGameTime()), capability);
        }
    }

    static void recordReview(final IColony colony, final ServerLevel level, final StrategicPolicy.Policy policy,
      final StrategicPolicy.Goal selected)
    {
        final ColonyJournal journal = get(level);
        journal.review(colony.getID(), policy.key(), selected == null ? null : selected.id(),
          selected == null ? "" : selected.title() + " · " + selected.reason(), level.getGameTime(), notifications(colony));
    }

    static void observeEmergencies(final IColony colony, final Map<EmergencyDirector.Kind, EmergencyDirector.Observation> readings,
      final Map<EmergencyDirector.Kind, EmergencyState> states, final long now, final int recoveryTicks, final int maxGap)
    {
        if (readings.isEmpty() || !(colony.getWorld() instanceof ServerLevel level))
        {
            return;
        }
        final boolean emergency = states.values().stream().anyMatch(EmergencyState::active);
        final ColonyJournal journal = emergency ? get(level) : find(level);
        if (journal == null)
        {
            return;
        }
        final Record record = journal.colonies.get(colony.getID());
        if (!emergency && (record == null || record.incidents.isEmpty()))
        {
            return;
        }
        final boolean notify = notifications(colony);
        readings.forEach((kind, reading) -> journal.incident(colony.getID(), kind, reading, states.get(kind), now, recoveryTicks, maxGap, notify));
    }

    private static void record(final IColony colony, final Event event, final String text, final boolean notify)
    {
        if (colony != null && colony.getWorld() instanceof ServerLevel level)
        {
            get(level).append(colony.getID(), event, text, level.getGameTime(), notify && notifications(colony));
        }
    }

    private static boolean recordState(final IColony colony, final Event event, final String identity,
      final String state, final String text, final boolean notify)
    {
        return colony != null && colony.getWorld() instanceof ServerLevel level
          && get(level).transition(colony.getID(), event, identity, state, text, level.getGameTime(), notify && notifications(colony));
    }

    static boolean providerState(final IColony colony, final AddonApi.Notification notification)
    {
        if (!(colony.getWorld() instanceof ServerLevel level)) { return false; }
        final var journal = get(level);
        final var state = journal.colonies.get(colony.getID());
        final var before = state == null ? null : state.signals.get(Event.PROVIDER.name() + "/" + notification.id());
        final boolean changed = journal.transition(colony.getID(), Event.PROVIDER, notification.id().toString(), notification.state(),
          notification.detail(), level.getGameTime(), notification.actionable() && notifications(colony),
          notification.id().getNamespace(), notification.capability());
        if (before == null || !before.state().equals(notification.state()) || !before.detail().equals(bounded(notification.detail())))
        {
            ColonyDashboard.invalidate(colony);
        }
        return changed;
    }

    static List<String> providerStatus(final IColony colony, final int limit)
    {
        if (limit <= 0 || !(colony.getWorld() instanceof ServerLevel level)) { return List.of(); }
        final var journal = find(level);
        final var state = journal == null ? null : journal.colonies.get(colony.getID());
        if (state == null) { return List.of(); }
        return state.signals.reversed().entrySet().stream().filter(entry -> !entry.getValue().owner().isEmpty()
            && AddonRuntime.granted(colony, entry.getValue().owner(), entry.getValue().capability()))
          .limit(limit).map(entry -> entry.getKey().substring((Event.PROVIDER.name() + "/").length())
            + " · " + entry.getValue().detail()).toList();
    }

    private static boolean notifications(final IColony colony)
    {
        return AutopilotConfig.live(colony, AutopilotConfig.DASHBOARD_NOTIFICATIONS);
    }

    private static String bounded(final String text)
    {
        final String clean = text == null ? "" : text.replace('\r', ' ').replace('\n', ' ').strip();
        if (clean.length() <= TEXT_LIMIT)
        {
            return clean;
        }
        final int end = TEXT_LIMIT - 1;
        return clean.substring(0, Character.isHighSurrogate(clean.charAt(end - 1)) ? end - 1 : end) + "…";
    }

    List<Entry> entries(final int colony)
    {
        final Record state = colonies.get(colony);
        return state == null ? List.of() : List.copyOf(state.history);
    }

    void append(final int colony, final Event event, final String text, final long now, final boolean notify)
    {
        append(colony, new Entry(event, now, text), notify, true);
    }

    private void append(final int colony, final Entry entry, final boolean notify, final boolean coalesceText)
    {
        final long now = entry.tick();
        if (colony <= 0 || entry.text().isEmpty() || now < 0)
        {
            return;
        }
        final Record state = colonies.computeIfAbsent(colony, ignored -> new Record());
        for (final Entry recent : coalesceText ? state.history : List.<Entry>of())
        {
            if (now < recent.tick() || now - recent.tick() >= REPEAT_TICKS)
            {
                break;
            }
            if (recent.event() == entry.event() && recent.text().equals(entry.text()))
            {
                return;
            }
        }
        state.history.addFirst(entry);
        if (state.history.size() > HISTORY_LIMIT)
        {
            state.history.removeLast();
        }
        if (notify)
        {
            if (state.pending.size() == GROUP_LIMIT)
            {
                state.pending.removeLast();
                state.additional = Math.min(999, state.additional + 1);
            }
            state.pending.addFirst(entry);
        }
        setDirty();
    }

    boolean transition(final int colony, final Event event, final String identity, final String phase,
      final String text, final long now, final boolean notify)
    {
        return transition(colony, event, identity, phase, text, now, notify, "", null);
    }

    private boolean transition(final int colony, final Event event, final String identity, final String phase,
      final String text, final long now, final boolean notify, final String owner, final AddonApi.Capability capability)
    {
        final String id = bounded(identity), next = bounded(phase), detail = bounded(text);
        if (colony <= 0 || id.isEmpty() || next.isEmpty() || detail.isEmpty() || now < 0) { return false; }
        final Record state = colonies.computeIfAbsent(colony, ignored -> new Record());
        final String key = event.name() + "/" + id;
        final Signal before = state.signals.get(key), after = new Signal(next, detail, owner, capability);
        if (after.equals(before)) { return false; }
        state.signals.remove(key);
        state.signals.put(key, after);
        while (state.signals.size() > SIGNAL_LIMIT) { state.signals.remove(state.signals.keySet().iterator().next()); }
        setDirty();
        if (before != null && before.state().equals(next))
        {
            // Preserve the original queue position and throttle timestamp while
            // keeping an already actionable, unsent observation accurate.
            if (event == Event.PROVIDER && state.pending.stream().anyMatch(entry -> entry.identity().equals(key)))
            {
                final var refreshed = state.pending.stream().map(entry -> entry.identity().equals(key)
                  ? new Entry(entry.event(), entry.tick(), detail, entry.identity()) : entry).toList();
                state.pending.clear();
                state.pending.addAll(refreshed);
            }
            return false;
        }
        // If the same provider changes state again before dispatch, send its current state, not a stale blocker.
        if (event == Event.PROVIDER) { discardPending(state, entry -> entry.identity().equals(key)); }
        append(colony, new Entry(event, now, detail, key), notify, false);
        return true;
    }

    private void discardUnauthorizedProviderNotices(final IColony colony)
    {
        final Record state = colonies.get(colony.getID());
        if (state != null && discardPending(state, entry -> {
            if (entry.event() != Event.PROVIDER) { return false; }
            final Signal signal = state.signals.get(entry.identity());
            return signal == null || signal.owner().isEmpty() || signal.capability() == null
              || !AddonRuntime.granted(colony, signal.owner(), signal.capability());
        })) { setDirty(); }
    }

    private static boolean discardPending(final Record state, final java.util.function.Predicate<Entry> remove)
    {
        final boolean changed = state.pending.removeIf(remove);
        if (changed && state.pending.isEmpty()) { state.additional = 0; }
        return changed;
    }

    static Component noticeComponent(final String colony, final String notice)
    {
        return Component.translatableWithFallback("colonyautopilot.journal.notice", "[%s Autopilot] %s", colony, notice);
    }

    void review(final int colony, final String policy, final String priorityId, final String explanation, final long now, final boolean notify)
    {
        final Record state = colonies.computeIfAbsent(colony, ignored -> new Record());
        final String newPolicy = bounded(policy);
        if (!newPolicy.isEmpty() && !state.policy.equals(newPolicy))
        {
            final String old = state.policy;
            state.policy = newPolicy;
            setDirty();
            if (!old.isEmpty())
            {
                append(colony, Event.POLICY, "Strategy changed from " + old + " to " + newPolicy, now, notify);
            }
        }
        final String id = bounded(priorityId);
        if (!id.isEmpty() && !state.priority.equals(id))
        {
            state.priority = id;
            setDirty();
            append(colony, Event.PRIORITY, "Governor priority · " + explanation, now, false);
        }
    }

    void incident(final int colony, final EmergencyDirector.Kind kind, final EmergencyDirector.Observation observation,
      final EmergencyState state, final long now, final int recoveryTicks, final int maxGap, final boolean notify)
    {
        if (observation.severe())
        {
            final Record data = state.active() ? colonies.computeIfAbsent(colony, ignored -> new Record()) : colonies.get(colony);
            if (data != null)
            {
                data.healthy.remove(kind);
                if (state.active() && data.incidents.add(kind))
                {
                    append(colony, Event.EMERGENCY, kind.label + " emergency confirmed · " + state.evidence() + " · " + kind.response, now, notify);
                }
            }
            return;
        }
        final Record data = colonies.get(colony);
        if (data == null || !data.incidents.contains(kind))
        {
            return;
        }

        // Keep the same evidence window even after a reload, when the emergency planner's live reviews start afresh.
        final Healthy previous = data.healthy.get(kind);
        final long since = previous != null && now >= previous.last() && now - previous.last() <= maxGap ? previous.since() : now;
        if (state.active() && state.changingSince() >= 0)
        {
            // The native planner will confirm a recovery during this continuous review window.
            data.healthy.put(kind, new Healthy(state.changingSince(), now));
            return;
        }
        if (state.active() || now - since < recoveryTicks)
        {
            data.healthy.put(kind, new Healthy(since, now));
            return;
        }
        data.healthy.remove(kind);
        data.incidents.remove(kind);
        final String outcome = switch (kind)
        {
            case MATERIALS, LOGISTICS, INDUSTRY -> " bottleneck resolved";
            default -> " emergency cleared";
        };
        append(colony, Event.RECOVERY, kind.label + outcome + " · " + observation.detail(), now, notify);
    }

    String takeNotice(final int colony, final long now, final long interval, final boolean enabled, final boolean recipient)
    {
        final Record state = colonies.get(colony);
        if (state == null || state.pending.isEmpty())
        {
            return "";
        }
        if (!enabled || now < state.pending.peekFirst().tick())
        {
            clearPending(state);
            return "";
        }
        while (!state.pending.isEmpty() && now - state.pending.peekLast().tick() > interval * 2)
        {
            state.pending.removeLast();
            state.additional = 0;
            setDirty();
        }
        if (state.pending.isEmpty())
        {
            return "";
        }
        if (state.lastNotice >= 0 && now >= state.lastNotice && now - state.lastNotice < interval)
        {
            return "";
        }
        final String notice = recipient ? String.join(" | ", state.pending.stream().map(Entry::text).toList())
          + (state.additional == 0 ? "" : " | " + state.additional + (state.additional == 999 ? "+" : "")
            + (state.additional == 1 ? " further update. " : " further updates. ") + "See recent dashboard history.") : "";
        if (recipient)
        {
            state.lastNotice = now;
        }
        clearPending(state);
        return notice;
    }

    private void clearPending(final Record state)
    {
        state.pending.clear();
        state.additional = 0;
        setDirty();
    }

    static ColonyJournal load(final CompoundTag root, final HolderLookup.Provider registries)
    {
        final ColonyJournal result = new ColonyJournal();
        for (final Tag tag : root.getList("colonies", Tag.TAG_COMPOUND))
        {
            final CompoundTag row = (CompoundTag) tag;
            final int id = row.getInt("id");
            if (id <= 0)
            {
                continue;
            }
            final Record record = new Record();
            record.policy = bounded(row.getString("policy"));
            record.priority = bounded(row.getString("priority"));
            record.lastNotice = row.contains("notice", Tag.TAG_LONG) ? row.getLong("notice") : -1L;
            readEntries(row, "history", record.history, HISTORY_LIMIT);
            readEntries(row, "pending", record.pending, GROUP_LIMIT);
            record.additional = record.pending.isEmpty() ? 0 : Math.clamp(row.getInt("additional"), 0, 999);
            for (final Tag saved : row.getList("signals", Tag.TAG_COMPOUND).stream().limit(SIGNAL_LIMIT).toList())
            {
                final CompoundTag signal = (CompoundTag) saved;
                final String signalId = bounded(signal.getString("id")), phase = bounded(signal.getString("state"));
                final String detail = bounded(signal.getString("detail")), owner = bounded(signal.getString("owner"));
                if (signalId.isEmpty() || phase.isEmpty() || detail.isEmpty()) { continue; }
                AddonApi.Capability capability = null;
                if (!owner.isEmpty())
                {
                    try { capability = AddonApi.Capability.valueOf(signal.getString("capability")); }
                    catch (final IllegalArgumentException invalid) { continue; }
                    if (!signalId.startsWith(Event.PROVIDER.name() + "/" + owner + ":")) { continue; }
                }
                record.signals.put(signalId, new Signal(phase, detail, owner, capability));
            }
            for (final EmergencyDirector.Kind kind : EmergencyDirector.Kind.values())
            {
                if (row.getCompound("incidents").getBoolean(kind.name()))
                {
                    record.incidents.add(kind);
                }
            }
            result.colonies.put(id, record);
        }
        return result;
    }

    private static void readEntries(final CompoundTag row, final String key, final ArrayDeque<Entry> target, final int limit)
    {
        for (final Tag tag : row.getList(key, Tag.TAG_COMPOUND).stream().limit(limit).toList())
        {
            final CompoundTag entry = (CompoundTag) tag;
            for (final Event event : Event.values())
            {
                if (entry.getString("event").equals(event.name()) && entry.contains("tick", Tag.TAG_LONG) && entry.getLong("tick") >= 0)
                {
                    final Entry item = new Entry(event, entry.getLong("tick"), entry.getString("text"), entry.getString("identity"));
                    if (!item.text().isEmpty())
                    {
                        target.addLast(item);
                    }
                    break;
                }
            }
        }
    }

    @Override
    public CompoundTag save(final CompoundTag root, final HolderLookup.Provider registries)
    {
        final ListTag rows = new ListTag();
        colonies.entrySet().stream().sorted(Map.Entry.comparingByKey()).forEach(value -> {
            final Record record = value.getValue();
            final CompoundTag row = new CompoundTag();
            row.putInt("id", value.getKey());
            row.putString("policy", record.policy);
            row.putString("priority", record.priority);
            row.putLong("notice", record.lastNotice);
            row.putInt("additional", record.additional);
            row.put("history", writeEntries(record.history));
            row.put("pending", writeEntries(record.pending));
            final ListTag signals = new ListTag();
            record.signals.forEach((id, signal) -> {
                final CompoundTag saved = new CompoundTag();
                saved.putString("id", id);
                saved.putString("state", signal.state());
                saved.putString("detail", signal.detail());
                saved.putString("owner", signal.owner());
                if (signal.capability() != null) { saved.putString("capability", signal.capability().name()); }
                signals.add(saved);
            });
            row.put("signals", signals);
            final CompoundTag incidents = new CompoundTag();
            record.incidents.forEach(kind -> incidents.putBoolean(kind.name(), true));
            row.put("incidents", incidents);
            rows.add(row);
        });
        root.put("colonies", rows);
        return root;
    }

    private static ListTag writeEntries(final ArrayDeque<Entry> source)
    {
        final ListTag result = new ListTag();
        for (final Entry entry : source)
        {
            final CompoundTag tag = new CompoundTag();
            tag.putString("event", entry.event().name());
            tag.putLong("tick", entry.tick());
            tag.putString("text", entry.text());
            if (!entry.identity().isEmpty()) { tag.putString("identity", entry.identity()); }
            result.add(tag);
        }
        return result;
    }

    static final class Notices
    {
        private static final int CADENCE = 200;
        private final ColonyRota rota = new ColonyRota();
        private int ticks = CADENCE - 1;

        void subscribeToMineColonies()
        {
            final var bus = IMinecoloniesAPI.getInstance().getEventBus();
            bus.subscribe(BuildingConstructionModEvent.class, ColonyJournal::nativeConstructionCompleted);
            bus.subscribe(ColonyDeletedModEvent.class, event -> {
                final IColony colony = event.getColony();
                if (colony != null && colony.getWorld() instanceof ServerLevel level)
                {
                    final ColonyJournal journal = find(level);
                    if (journal != null && journal.colonies.remove(colony.getID()) != null)
                    {
                        journal.setDirty();
                    }
                }
            });
        }

        @SubscribeEvent
        public void stopped(final ServerStoppedEvent event)
        {
            ticks = CADENCE - 1;
        }

        @SubscribeEvent
        public void tick(final ServerTickEvent.Post event)
        {
            final var server = event.getServer();
            if (++ticks >= CADENCE)
            {
                ticks = 0;
                rota.fill(server);
            }
            final IColony colony = rota.next(server);
            if (colony == null || !(colony.getWorld() instanceof ServerLevel level) || !TickBudget.has())
            {
                return;
            }
            final ColonyJournal journal = find(level);
            if (journal == null)
            {
                return;
            }
            final Record state = journal.colonies.get(colony.getID());
            if (state == null || state.pending.isEmpty())
            {
                return;
            }
            final boolean enabled = notifications(colony);
            journal.discardUnauthorizedProviderNotices(colony);
            final long now = level.getGameTime();
            final long interval = 20L * AutopilotConfig.get(colony, AutopilotConfig.DASHBOARD_NOTIFICATION_INTERVAL_SECONDS);
            if (enabled && state.lastNotice >= 0 && now >= state.lastNotice && now - state.lastNotice < interval)
            {
                return;
            }
            final var recipients = new ArrayList<net.minecraft.server.level.ServerPlayer>();
            if (enabled)
            {
                for (final var player : server.getPlayerList().getPlayers())
                {
                    if (colony.getPermissions().hasPermission(player, Action.MANAGE_HUTS))
                    {
                        recipients.add(player);
                    }
                }
            }
            final String notice = journal.takeNotice(colony.getID(), now, interval, enabled, !recipients.isEmpty());
            if (!notice.isEmpty())
            {
                final Component message = noticeComponent(colony.getName(), notice);
                recipients.forEach(player -> player.sendSystemMessage(message));
            }
        }
    }
}
