// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot.net;

import com.backwards.colonyautopilot.ColonyAutopilot;
import com.backwards.colonyautopilot.ColonyDashboard;
import com.backwards.colonyautopilot.LedgerFreshness;
import com.backwards.colonyautopilot.client.ClientSettingsCache;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.items.component.ColonyId;
import io.netty.handler.codec.DecoderException;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

/** Bounded live revisions for an authorized open Ledger, with the original manual Dashboard protocol intact. */
@EventBusSubscriber(modid = ColonyAutopilot.MOD_ID)
public final class LiveDashboardPayloads
{
    private static final int LEASE = 140;
    private static final int RECONCILE = 60;
    private static final int MIN_SEND_GAP = 3;
    private static final int MIN_REFRESH_GAP = 20;
    private static final int WATCH_LIMIT = 128;
    private static final int PER_TICK = 4;
    private static final int RETAINED_LIMIT = 32;
    private static final LinkedHashMap<ServerPlayer, Watch> watches = new LinkedHashMap<>();
    private static final Map<ServerPlayer, Long> nextSelect = new WeakHashMap<>();
    private static final Map<ColonyId, Long> changes = new HashMap<>();
    private static final Set<ColonyId> dirty = new HashSet<>();
    private static final LinkedHashMap<IColony, Retained> retained = new LinkedHashMap<>(16, 0.75f, true);
    private static long revision;

    private LiveDashboardPayloads() {}

    private record Retained(DashboardPayloads.DashboardSnapshot snapshot, LedgerFreshness freshness, long sentAt) {}

    private static final class Watch
    {
        final ColonyId colony;
        final int nonce;
        long leaseEnd;
        long seenChange = -1;
        long sent = -RECONCILE;
        long lastRefresh = -RECONCILE;

        Watch(final ColonyId colony, final int nonce) { this.colony = colony; this.nonce = nonce; }
    }

    public record WatchRequest(ColonyId colony, int nonce, boolean watching) implements CustomPacketPayload
    {
        public static final Type<WatchRequest> TYPE = new Type<>(id("dashboard_watch"));
        static final StreamCodec<RegistryFriendlyByteBuf, WatchRequest> CODEC = StreamCodec.composite(
          ColonyId.STREAM_CODEC, WatchRequest::colony, ByteBufCodecs.VAR_INT, WatchRequest::nonce,
          ByteBufCodecs.BOOL, WatchRequest::watching, WatchRequest::new);
        @Override public Type<WatchRequest> type() { return TYPE; }
    }

    public record Revision(int nonce, long sequence, int sampleAge, DashboardPayloads.DashboardSnapshot snapshot,
                           LedgerFreshness observation) implements CustomPacketPayload
    {
        static final Type<Revision> TYPE = new Type<>(id("dashboard_live"));
        // The original channel carries the four-field format for already deployed clients.
        static final StreamCodec<RegistryFriendlyByteBuf, Revision> CODEC = StreamCodec.composite(
          ByteBufCodecs.VAR_INT, Revision::nonce, ByteBufCodecs.VAR_LONG, Revision::sequence,
          ByteBufCodecs.VAR_INT, Revision::sampleAge, DashboardPayloads.DashboardSnapshot.CODEC, Revision::snapshot, Revision::new);
        public Revision(final int nonce, final long sequence, final int sampleAge, final DashboardPayloads.DashboardSnapshot snapshot)
        {
            this(nonce, sequence, sampleAge, snapshot, null);
        }
        @Override public Type<Revision> type() { return TYPE; }
    }

    private record ObservedRevision(Revision value) implements CustomPacketPayload
    {
        static final Type<ObservedRevision> TYPE = new Type<>(id("dashboard_observed"));
        static final StreamCodec<RegistryFriendlyByteBuf, ObservedRevision> CODEC = StreamCodec.of((buf, packet) -> {
            final var update = packet.value();
            Revision.CODEC.encode(buf, update);
            buf.writeVarInt(update.observation().state().ordinal());
            for (final var source : LedgerFreshness.Source.values()) { buf.writeVarInt(update.observation().age(source)); }
        }, buf -> {
            final var previous = Revision.CODEC.decode(buf);
            final int state = buf.readVarInt();
            if (state < 0 || state >= LedgerFreshness.State.values().length)
            {
                throw new DecoderException("Invalid Ledger observation state: " + state);
            }
            final Map<LedgerFreshness.Source, Integer> ages = new EnumMap<>(LedgerFreshness.Source.class);
            for (final var source : LedgerFreshness.Source.values())
            {
                final int age = buf.readVarInt();
                if (age < -1) { throw new DecoderException("Invalid Ledger observation age: " + age); }
                if (age >= 0) { ages.put(source, age); }
            }
            final var freshness = new LedgerFreshness(LedgerFreshness.State.values()[state], ages);
            return new ObservedRevision(new Revision(previous.nonce(), previous.sequence(), previous.sampleAge(), previous.snapshot(), freshness));
        });
        @Override public Type<ObservedRevision> type() { return TYPE; }
    }

    static void register(final PayloadRegistrar registrar)
    {
        final var optional = registrar.optional();
        optional.playToServer(WatchRequest.TYPE, WatchRequest.CODEC, (request, context) -> context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player) { watch(player, request); }
        }));
        optional.playToClient(Revision.TYPE, Revision.CODEC, (update, context) -> context.enqueueWork(() -> {
            if (FMLEnvironment.dist.isClient()) { ClientSettingsCache.onDashboardRevision(update); }
        }));
        optional.playToClient(ObservedRevision.TYPE, ObservedRevision.CODEC, (update, context) -> context.enqueueWork(() -> {
            if (FMLEnvironment.dist.isClient()) { ClientSettingsCache.onDashboardRevision(update.value()); }
        }));
    }

    private static void watch(final ServerPlayer player, final WatchRequest request)
    {
        final var server = player.getServer();
        if (server == null || !player.connection.hasChannel(Revision.TYPE) && !player.connection.hasChannel(ObservedRevision.TYPE)) { return; }
        final long now = server.getTickCount();
        final var current = watches.get(player);
        if (!request.watching())
        {
            if (current != null && request.nonce() == current.nonce && current.colony.equals(request.colony())) { watches.remove(player); }
            return;
        }
        if (current != null && request.nonce() == current.nonce && current.colony.equals(request.colony()))
        {
            current.leaseEnd = now + LEASE;
            if (now - current.lastRefresh >= MIN_REFRESH_GAP)
            {
                current.lastRefresh = now;
                current.seenChange = -1;
            }
            return;
        }
        if (now < nextSelect.getOrDefault(player, 0L) || current == null && watches.size() >= WATCH_LIMIT) { return; }
        nextSelect.put(player, now + MIN_SEND_GAP);
        final var colony = SettingsPayloads.resolve(request.colony(), player);
        if (colony == null || !SettingsPayloads.mayLook(colony, player))
        {
            final var denied = DashboardPayloads.denied(request.colony(), "This dashboard is unavailable. Colony Access Huts permission is required.");
            send(player, new Revision(request.nonce(), ++revision, 0, denied, LedgerFreshness.current(null, false)));
            return;
        }
        final var next = new Watch(request.colony(), request.nonce());
        next.leaseEnd = now + LEASE;
        watches.put(player, next);
    }

    public static void invalidate(final IColony colony)
    {
        if (colony.getWorld() instanceof ServerLevel level && level.getServer().isSameThread() && !watches.isEmpty())
        {
            final ColonyId key = new ColonyId(colony.getID(), colony.getDimension());
            if (dirty.size() < WATCH_LIMIT && watches.values().stream().anyMatch(watch -> watch.colony.equals(key))) { dirty.add(key); }
        }
    }

    @SubscribeEvent
    static void tick(final ServerTickEvent.Post event)
    {
        if (watches.isEmpty())
        {
            dirty.clear();
            changes.clear();
            return;
        }
        final int now = event.getServer().getTickCount();
        if (now % RECONCILE == 0)
        {
            final Set<ColonyId> active = new HashSet<>();
            watches.values().forEach(watch -> active.add(watch.colony));
            changes.keySet().retainAll(active);
        }
        dirty.forEach(id -> changes.put(id, ++revision));
        dirty.clear();
        final var entries = watches.entrySet().iterator();
        final var served = new ArrayList<Map.Entry<ServerPlayer, Watch>>(PER_TICK);
        int budget = PER_TICK;
        while (entries.hasNext())
        {
            final var entry = entries.next();
            final var player = entry.getKey();
            final var watch = entry.getValue();
            if (player.getServer() != event.getServer() || player.hasDisconnected() || now >= watch.leaseEnd)
            {
                entries.remove();
                continue;
            }
            final long change = changes.getOrDefault(watch.colony, 0L);
            if (budget == 0 || now - watch.sent < MIN_SEND_GAP || watch.seenChange == change && now - watch.sent < RECONCILE) { continue; }
            watch.sent = now;
            watch.seenChange = change;
            budget--;
            try
            {
                final var update = observe(player, watch.colony, watch.nonce, ++revision, player.connection.hasChannel(ObservedRevision.TYPE));
                send(player, update);
                entries.remove();
                if (update.snapshot().allowed()) { served.add(Map.entry(player, watch)); }
            }
            catch (final RuntimeException failure)
            {
                entries.remove();
                ColonyAutopilot.LOGGER.warn("Could not send the live Dashboard observation for colony {}", watch.colony.id(), failure);
            }
        }
        served.forEach(entry -> watches.put(entry.getKey(), entry.getValue()));
    }

    private static void send(final ServerPlayer player, final Revision update)
    {
        if (update.observation() != null && player.connection.hasChannel(ObservedRevision.TYPE))
        {
            PacketDistributor.sendToPlayer(player, new ObservedRevision(update));
        }
        else
        {
            PacketDistributor.sendToPlayer(player, update);
        }
    }

    private static Revision observe(final ServerPlayer player, final ColonyId id, final int nonce, final long sequence, final boolean modern)
    {
        final var snapshot = DashboardPayloads.reply(player, id, null);
        final var colony = snapshot.allowed() ? SettingsPayloads.resolve(id, player) : null;
        if (!modern)
        {
            return new Revision(nonce, sequence, colony == null ? 0 : ColonyDashboard.sampleAge(colony), snapshot);
        }
        if (colony == null || !(colony.getWorld() instanceof ServerLevel level))
        {
            return new Revision(nonce, sequence, 0, snapshot, LedgerFreshness.current(null, false));
        }
        if (level.isLoaded(colony.getCenter()))
        {
            final var freshness = LedgerFreshness.current(colony, true);
            if (retained.size() >= RETAINED_LIMIT && !retained.containsKey(colony)) { retained.pollFirstEntry(); }
            retained.put(colony, new Retained(snapshot, freshness, level.getGameTime()));
            return new Revision(nonce, sequence, ColonyDashboard.sampleAge(colony), snapshot, freshness);
        }
        final var previous = retained.get(colony);
        if (previous == null)
        {
            return new Revision(nonce, sequence, 0, snapshot, LedgerFreshness.current(colony, false));
        }
        final var saved = previous.snapshot();
        final var lastView = new DashboardPayloads.DashboardSnapshot(id, true, false, saved.data(), saved.proposals(),
          saved.history(), snapshot.feedback());
        final var freshness = previous.freshness().unloaded(level.getGameTime() - previous.sentAt());
        return new Revision(nonce, sequence, Math.max(0, freshness.age(LedgerFreshness.Source.NATIVE)), lastView, freshness);
    }

    @SubscribeEvent
    static void stop(final ServerStoppedEvent event)
    {
        watches.clear();
        nextSelect.clear();
        changes.clear();
        dirty.clear();
        retained.clear();
        LedgerFreshness.clear();
        revision = 0;
    }

    private static ResourceLocation id(final String name) { return ResourceLocation.fromNamespaceAndPath(ColonyAutopilot.MOD_ID, name); }
}
