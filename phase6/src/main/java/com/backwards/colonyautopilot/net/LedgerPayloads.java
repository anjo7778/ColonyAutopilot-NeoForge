// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot.net;

import com.backwards.colonyautopilot.ColonyAutopilot;
import com.backwards.colonyautopilot.client.LedgerClient;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.items.component.ColonyId;
import io.netty.handler.codec.DecoderException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.WeakHashMap;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/** The portable entry point uses the existing Dashboard and Settings permission checks. */
public final class LedgerPayloads
{
    private static final int MAX_COLONIES = 32;
    private static final int REVIEW_LIMIT = 256;
    private static final int MAX_NAME = 160;
    private static final int OPEN_COOLDOWN = 20;
    private static final WeakHashMap<ServerPlayer, Long> NEXT_OPEN = new WeakHashMap<>();

    private LedgerPayloads() {}

    public record OpenLedger() implements CustomPacketPayload
    {
        public static final Type<OpenLedger> TYPE = new Type<>(id("ledger_open"));
        private static final StreamCodec<RegistryFriendlyByteBuf, OpenLedger> CODEC = StreamCodec.unit(new OpenLedger());

        @Override public Type<OpenLedger> type() { return TYPE; }
    }

    public record Entry(ColonyId colony, String name, boolean loaded)
    {
        public Entry
        {
            if (name.length() > MAX_NAME) { name = name.substring(0, MAX_NAME); }
        }
    }

    public record Choices(List<Entry> colonies) implements CustomPacketPayload
    {
        public static final Type<Choices> TYPE = new Type<>(id("ledger_choices"));
        static final StreamCodec<RegistryFriendlyByteBuf, Choices> CODEC = StreamCodec.of(Choices::write, Choices::read);

        public Choices
        {
            colonies = List.copyOf(colonies);
            if (colonies.size() > MAX_COLONIES) { throw new IllegalArgumentException("Too many colonies for the portable ledger"); }
        }

        @Override public Type<Choices> type() { return TYPE; }

        private static void write(final RegistryFriendlyByteBuf buf, final Choices choices)
        {
            buf.writeVarInt(choices.colonies().size());
            for (final Entry entry : choices.colonies())
            {
                ColonyId.STREAM_CODEC.encode(buf, entry.colony());
                buf.writeUtf(entry.name(), MAX_NAME);
                buf.writeBoolean(entry.loaded());
            }
        }

        private static Choices read(final RegistryFriendlyByteBuf buf)
        {
            final int count = buf.readVarInt();
            if (count < 0 || count > MAX_COLONIES) { throw new DecoderException("Portable ledger colony list exceeds its limit"); }
            final List<Entry> entries = new ArrayList<>(count);
            for (int i = 0; i < count; i++)
            {
                entries.add(new Entry(ColonyId.STREAM_CODEC.decode(buf), buf.readUtf(MAX_NAME), buf.readBoolean()));
            }
            return new Choices(entries);
        }
    }

    static void register(final PayloadRegistrar registrar)
    {
        final var optional = registrar.optional();
        optional.playToServer(OpenLedger.TYPE, OpenLedger.CODEC, (payload, context) -> context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player) { open(player); }
        }));
        optional.playToClient(Choices.TYPE, Choices.CODEC, (payload, context) -> context.enqueueWork(() -> {
            if (FMLEnvironment.dist.isClient()) { LedgerClient.show(payload); }
        }));
    }

    /** Called on the server thread by item use or the configurable key. */
    public static void open(final ServerPlayer player)
    {
        if (player.connection == null || !player.connection.hasChannel(Choices.TYPE))
        {
            player.sendSystemMessage(Component.translatable("colonyautopilot.ledger.unsupported"));
            return;
        }
        final var server = player.getServer();
        if (server == null) { return; }
        final long now = server.overworld().getGameTime();
        if (now < NEXT_OPEN.getOrDefault(player, Long.MIN_VALUE)) { return; }
        NEXT_OPEN.put(player, now + OPEN_COOLDOWN);
        PacketDistributor.sendToPlayer(player, choices(player));
    }

    static Choices choices(final ServerPlayer player)
    {
        final var server = player.getServer();
        final var dimension = player.serverLevel().dimension();
        if (server == null) { return new Choices(List.of()); }
        return new Choices(IColonyManager.getInstance().getAllColonies().stream().limit(REVIEW_LIMIT)
          .filter(colony -> colony != null && colony.getWorld() instanceof ServerLevel level && level.getServer() == server
            && SettingsPayloads.mayLook(colony, player))
          .sorted(Comparator.comparing((IColony colony) -> !colony.getDimension().equals(dimension))
            .thenComparing(colony -> colony.getDimension().location())
            .thenComparingInt(IColony::getID))
          .limit(MAX_COLONIES)
          .map(colony -> new Entry(new ColonyId(colony.getID(), colony.getDimension()), colony.getName(),
            ((ServerLevel) colony.getWorld()).isLoaded(colony.getCenter())))
          .toList());
    }

    private static ResourceLocation id(final String path)
    {
        return ResourceLocation.fromNamespaceAndPath(ColonyAutopilot.MOD_ID, path);
    }
}
