// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot.net;

import com.backwards.colonyautopilot.ColonyAutopilot;
import com.backwards.colonyautopilot.ColonyDashboard;
import com.backwards.colonyautopilot.DashboardControls;
import com.backwards.colonyautopilot.client.ClientSettingsCache;
import com.minecolonies.api.items.component.ColonyId;
import io.netty.handler.codec.DecoderException;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

import java.util.ArrayList;
import java.util.List;
import java.util.WeakHashMap;
import java.util.function.Consumer;
import java.util.function.Function;

public final class DashboardPayloads
{
    private static final int MAX_TEXT = 480;
    private static final int MAX_TARGET = 128;
    private static final int MAX_SECTIONS = 8;
    private static final int MAX_LINES = 12;
    private static final int MAX_MARKERS = 192;
    private static final int MAX_PROPOSALS = 64;
    private static final int MAX_HISTORY = 56;
    // Entries disappear with the player object. All access is on the server thread.
    private static final WeakHashMap<ServerPlayer, Long> NEXT_REQUEST = new WeakHashMap<>();
    private static final WeakHashMap<ServerPlayer, Long> NEXT_ACTION = new WeakHashMap<>();

    private DashboardPayloads() {}

    public record DashboardRequest(ColonyId colony) implements CustomPacketPayload
    {
        public static final Type<DashboardRequest> TYPE = payloadType("dashboard_request");
        public static final StreamCodec<RegistryFriendlyByteBuf, DashboardRequest> CODEC =
          StreamCodec.composite(ColonyId.STREAM_CODEC, DashboardRequest::colony, DashboardRequest::new);
        @Override public Type<DashboardRequest> type() { return TYPE; }
    }

    public record DashboardAction(ColonyId colony, String action, String target) implements CustomPacketPayload
    {
        public static final Type<DashboardAction> TYPE = payloadType("dashboard_action");
        public static final StreamCodec<RegistryFriendlyByteBuf, DashboardAction> CODEC = StreamCodec.of((buf, msg) -> {
            ColonyId.STREAM_CODEC.encode(buf, msg.colony());
            buf.writeUtf(msg.action(), 32);
            buf.writeUtf(msg.target(), MAX_TARGET);
        }, buf -> new DashboardAction(ColonyId.STREAM_CODEC.decode(buf), buf.readUtf(32), buf.readUtf(MAX_TARGET)));
        @Override public Type<DashboardAction> type() { return TYPE; }
    }

    public record Proposal(String id, String title, String detail, String status) {}

    public record DashboardSnapshot(ColonyId colony, boolean allowed, boolean canEdit, ColonyDashboard.Snapshot data,
                                    List<Proposal> proposals, List<String> history, String feedback) implements CustomPacketPayload
    {
        public static final Type<DashboardSnapshot> TYPE = payloadType("dashboard_snapshot");
        public static final StreamCodec<RegistryFriendlyByteBuf, DashboardSnapshot> CODEC = StreamCodec.of(DashboardSnapshot::write, DashboardSnapshot::read);
        @Override public Type<DashboardSnapshot> type() { return TYPE; }

        private static void write(final RegistryFriendlyByteBuf buf, final DashboardSnapshot msg)
        {
            ColonyId.STREAM_CODEC.encode(buf, msg.colony());
            buf.writeBoolean(msg.allowed());
            buf.writeBoolean(msg.canEdit());
            text(buf, msg.feedback());
            if (!msg.allowed())
            {
                return;
            }
            buf.writeBlockPos(msg.data().origin());
            list(buf, msg.data().sections(), MAX_SECTIONS, section -> {
                text(buf, section.title());
                list(buf, section.lines(), MAX_LINES, line -> text(buf, line));
            });
            list(buf, msg.data().markers(), MAX_MARKERS, marker -> {
                text(buf, marker.kind());
                buf.writeBlockPos(marker.position());
                buf.writeBlockPos(marker.end());
                text(buf, marker.title());
                text(buf, marker.detail());
            });
            list(buf, msg.proposals(), MAX_PROPOSALS, proposal -> {
                buf.writeUtf(proposal.id(), MAX_TARGET);
                text(buf, proposal.title());
                text(buf, proposal.detail());
                text(buf, proposal.status());
            });
            list(buf, msg.history(), MAX_HISTORY, line -> text(buf, line));
        }

        private static DashboardSnapshot read(final RegistryFriendlyByteBuf buf)
        {
            final ColonyId id = ColonyId.STREAM_CODEC.decode(buf);
            final boolean allowed = buf.readBoolean();
            final boolean edit = buf.readBoolean();
            final String feedback = buf.readUtf(MAX_TEXT);
            if (!allowed)
            {
                return denied(id, feedback);
            }
            final BlockPos origin = buf.readBlockPos();
            final var sections = list(buf, MAX_SECTIONS, b -> new ColonyDashboard.Section(b.readUtf(MAX_TEXT), list(b, MAX_LINES, line -> line.readUtf(MAX_TEXT))));
            final var markers = list(buf, MAX_MARKERS, b -> new ColonyDashboard.Marker(b.readUtf(MAX_TEXT), b.readBlockPos(), b.readBlockPos(),
              b.readUtf(MAX_TEXT), b.readUtf(MAX_TEXT)));
            final var proposals = list(buf, MAX_PROPOSALS, b -> new Proposal(b.readUtf(MAX_TARGET), b.readUtf(MAX_TEXT), b.readUtf(MAX_TEXT), b.readUtf(MAX_TEXT)));
            final var history = list(buf, MAX_HISTORY, b -> b.readUtf(MAX_TEXT));
            return new DashboardSnapshot(id, true, edit, new ColonyDashboard.Snapshot(origin, sections, markers), proposals, history, feedback);
        }
    }

    private static <T extends CustomPacketPayload> CustomPacketPayload.Type<T> payloadType(final String path)
    {
        return new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath(ColonyAutopilot.MOD_ID, path));
    }

    private static void text(final RegistryFriendlyByteBuf buf, final String value)
    {
        buf.writeUtf(value.length() <= MAX_TEXT ? value : value.substring(0, MAX_TEXT - 1) + "…", MAX_TEXT);
    }

    private static <T> void list(final RegistryFriendlyByteBuf buf, final List<T> entries, final int limit, final Consumer<T> writer)
    {
        final var bounded = entries.subList(0, Math.min(limit, entries.size()));
        buf.writeVarInt(bounded.size());
        bounded.forEach(writer);
    }

    private static <T> List<T> list(final RegistryFriendlyByteBuf buf, final int limit, final Function<RegistryFriendlyByteBuf, T> reader)
    {
        final int count = buf.readVarInt();
        if (count < 0 || count > limit)
        {
            throw new DecoderException("Dashboard row count outside its limit: " + count);
        }
        final List<T> entries = new ArrayList<>(count);
        for (int index = 0; index < count; index++)
        {
            entries.add(reader.apply(buf));
        }
        return List.copyOf(entries);
    }

    static void register(final PayloadRegistrar registrar)
    {
        final var optional = registrar.optional();
        optional.playToServer(DashboardRequest.TYPE, DashboardRequest.CODEC, DashboardPayloads::request);
        optional.playToServer(DashboardAction.TYPE, DashboardAction.CODEC, DashboardPayloads::change);
        optional.playToClient(DashboardSnapshot.TYPE, DashboardSnapshot.CODEC, (payload, context) -> context.enqueueWork(() -> {
            if (FMLEnvironment.dist.isClient())
            {
                ClientSettingsCache.onDashboardSnapshot(payload);
            }
        }));
    }

    private static void request(final DashboardRequest payload, final IPayloadContext context)
    {
        context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player && allow(player, NEXT_REQUEST, 20))
            {
                respond(player, payload.colony(), null);
            }
        });
    }

    private static void change(final DashboardAction payload, final IPayloadContext context)
    {
        context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player && allow(player, NEXT_ACTION, 5))
            {
                respond(player, payload.colony(), payload);
            }
        });
    }

    private static boolean allow(final ServerPlayer player, final WeakHashMap<ServerPlayer, Long> requests, final int interval)
    {
        if (!player.connection.hasChannel(DashboardSnapshot.TYPE))
        {
            return false;
        }
        final long now = player.getServer().overworld().getGameTime();
        if (now < requests.getOrDefault(player, Long.MIN_VALUE))
        {
            return false;
        }
        requests.put(player, now + interval);
        return true;
    }

    private static void respond(final ServerPlayer player, final ColonyId id, final DashboardAction action)
    {
        PacketDistributor.sendToPlayer(player, reply(player, id, action));
    }

    /** Shared with the headless integration tests so permission and request handling use the live server path. */
    static DashboardSnapshot reply(final ServerPlayer player, final ColonyId id, final DashboardAction action)
    {
        final var colony = SettingsPayloads.resolve(id, player);
        if (colony == null || !SettingsPayloads.mayLook(colony, player))
        {
            return denied(id, "This dashboard is unavailable. Colony Access Huts permission is required.");
        }
        if (!(colony.getWorld() instanceof net.minecraft.server.level.ServerLevel level) || !level.isLoaded(colony.getCenter()))
        {
            return new DashboardSnapshot(id, true, false, ColonyDashboard.capture(colony), List.of(), List.of(),
              "The colony center is unloaded. Live dashboard actions await its return.");
        }
        final boolean mayEdit = SettingsPayloads.mayEdit(colony, player);
        final String feedback = action == null ? "" : mayEdit
          ? DashboardControls.changeProposal(colony, action.action(), action.target(), player.getGameProfile().getName())
          : "Manage Huts permission is required to change a proposal.";
        return new DashboardSnapshot(id, true, mayEdit, ColonyDashboard.capture(colony), DashboardControls.proposals(colony),
          DashboardControls.history(colony), feedback);
    }

    static DashboardSnapshot denied(final ColonyId id, final String feedback)
    {
        return new DashboardSnapshot(id, false, false, new ColonyDashboard.Snapshot(BlockPos.ZERO, List.of(), List.of()),
          List.of(), List.of(), feedback);
    }
}
