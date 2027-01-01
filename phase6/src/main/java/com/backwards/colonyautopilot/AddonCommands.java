// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import com.backwards.colonyautopilot.api.AddonApi.Capability;
import com.backwards.colonyautopilot.api.internal.AddonRegistry;
import com.backwards.colonyautopilot.net.SettingsPayloads;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.permissions.Action;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.ResourceLocationArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;

import java.util.Arrays;
import java.util.Locale;

final class AddonCommands
{
    private AddonCommands() {}

    static LiteralArgumentBuilder<CommandSourceStack> register()
    {
        return Commands.literal("addons").requires(source -> source.getPlayer() != null || AutopilotCommands.operator(source))
          .then(Commands.literal("list").executes(context -> list(context.getSource(), null))
            .then(Commands.argument("colony", IntegerArgumentType.integer(1)).executes(context -> list(context.getSource(), IntegerArgumentType.getInteger(context, "colony")))))
          .then(grant("authorize", true)).then(grant("revoke", false))
          .then(Commands.literal("military")
            .executes(context -> militaryStatus(context.getSource(), null))
            .then(Commands.argument("colony", IntegerArgumentType.integer(1)).executes(context -> militaryStatus(context.getSource(), IntegerArgumentType.getInteger(context, "colony"))))
            .then(Commands.literal("select").then(Commands.argument("provider", StringArgumentType.word())
              .executes(context -> selectMilitary(context.getSource(), StringArgumentType.getString(context, "provider"), null))
              .then(Commands.argument("colony", IntegerArgumentType.integer(1)).executes(context -> selectMilitary(context.getSource(),
                StringArgumentType.getString(context, "provider"), IntegerArgumentType.getInteger(context, "colony"))))))
            .then(Commands.literal("native").executes(context -> selectMilitary(context.getSource(), null, null))
              .then(Commands.argument("colony", IntegerArgumentType.integer(1)).executes(context -> selectMilitary(context.getSource(), null,
                IntegerArgumentType.getInteger(context, "colony"))))))
          .then(Commands.literal("progression")
            .executes(context -> progressionStatus(context.getSource(), null))
            .then(Commands.argument("colony", IntegerArgumentType.integer(1)).executes(context ->
              progressionStatus(context.getSource(), IntegerArgumentType.getInteger(context, "colony"))))
            .then(Commands.literal("select").then(Commands.argument("provider", StringArgumentType.word())
              .executes(context -> selectProgression(context.getSource(), StringArgumentType.getString(context, "provider"), null))
              .then(Commands.argument("colony", IntegerArgumentType.integer(1)).executes(context -> selectProgression(context.getSource(),
                StringArgumentType.getString(context, "provider"), IntegerArgumentType.getInteger(context, "colony"))))))
            .then(Commands.literal("native").executes(context -> selectProgression(context.getSource(), null, null))
              .then(Commands.argument("colony", IntegerArgumentType.integer(1)).executes(context ->
                selectProgression(context.getSource(), null, IntegerArgumentType.getInteger(context, "colony"))))))
          .then(Commands.literal("release").then(Commands.argument("request", ResourceLocationArgument.id())
            .then(Commands.argument("count", IntegerArgumentType.integer(1))
              .executes(context -> release(context.getSource(), ResourceLocationArgument.getId(context, "request"), IntegerArgumentType.getInteger(context, "count"), null))
              .then(Commands.argument("colony", IntegerArgumentType.integer(1)).executes(context -> release(context.getSource(),
                ResourceLocationArgument.getId(context, "request"), IntegerArgumentType.getInteger(context, "count"), IntegerArgumentType.getInteger(context, "colony")))))))
          .then(Commands.literal("cancel").then(Commands.argument("request", ResourceLocationArgument.id())
            .executes(context -> cancel(context.getSource(), ResourceLocationArgument.getId(context, "request"), null))
            .then(Commands.argument("colony", IntegerArgumentType.integer(1)).executes(context -> cancel(context.getSource(),
              ResourceLocationArgument.getId(context, "request"), IntegerArgumentType.getInteger(context, "colony"))))));
    }

    private static LiteralArgumentBuilder<CommandSourceStack> grant(final String verb, final boolean allow)
    {
        return Commands.literal(verb).then(Commands.argument("owner", StringArgumentType.word())
          .then(Commands.argument("capability", StringArgumentType.word())
            .suggests((context, builder) -> SharedSuggestionProvider.suggest(Arrays.stream(Capability.values()).map(value -> value.name().toLowerCase(Locale.ROOT)), builder))
            .executes(context -> grant(context.getSource(), StringArgumentType.getString(context, "owner"), StringArgumentType.getString(context, "capability"), null, allow))
            .then(Commands.argument("colony", IntegerArgumentType.integer(1)).executes(context -> grant(context.getSource(), StringArgumentType.getString(context, "owner"),
              StringArgumentType.getString(context, "capability"), IntegerArgumentType.getInteger(context, "colony"), allow)))));
    }

    private static int grant(final CommandSourceStack source, final String owner, final String requested, final Integer id, final boolean allow)
    {
        final IColony colony = target(source, id, true);
        if (colony == null || !(colony.getWorld() instanceof ServerLevel level)) { return 0; }
        final Capability capability;
        try { capability = Capability.valueOf(requested.toUpperCase(Locale.ROOT)); }
        catch (final IllegalArgumentException error) { return refuse(source, "Unknown addon capability."); }
        if (!AddonOrders.validOwner(owner) || allow && !AddonRegistry.hasCapability(owner, capability))
        {
            return refuse(source, "The installed addon did not register that capability.");
        }
        if (!AddonOrders.get(level).permission(colony.getID(), owner, capability, allow))
        {
            return refuse(source, "The grant is already in that state or the colony has reached its grant limit.");
        }
        GrowthProfiles.authorizationChanged();
        AddonRuntime.permissionChanged(colony);
        if (capability == Capability.MILITARY) { ProviderMilitary.changed(colony); }
        if ((capability == Capability.PROGRESSION || capability == Capability.RESEARCH) && owner.equals(ProviderProgression.selected(colony)))
        {
            AddonRuntime.progressionUpdated(colony);
        }
        final String result = (allow ? "Authorized " : "Revoked ") + owner + " / " + requested + " in " + colony.getName();
        ColonyJournal.recordPlayerDecision(colony, source.getTextName() + " · " + result);
        source.sendSuccess(() -> Component.literal(result), false);
        return 1;
    }

    private static int progressionStatus(final CommandSourceStack source, final Integer id)
    {
        final var colony = target(source, id, false);
        if (colony == null) { return 0; }
        source.sendSuccess(() -> Component.literal(ProviderProgression.status(colony)), false);
        return 1;
    }

    private static int militaryStatus(final CommandSourceStack source, final Integer id)
    {
        final var colony = target(source, id, false);
        if (colony == null) { return 0; }
        ProviderMilitary.statusLines(colony, 12).forEach(line -> source.sendSuccess(() -> Component.literal(line), false));
        return 1;
    }

    private static int selectMilitary(final CommandSourceStack source, final String owner, final Integer id)
    {
        final var colony = target(source, id, true);
        if (colony == null || !(colony.getWorld() instanceof ServerLevel level)) { return 0; }
        if (owner != null && (!AddonRegistry.supportsMilitary(owner) || !AddonRuntime.granted(colony, owner, Capability.MILITARY)))
        {
            return refuse(source, "Select a compatible installed military provider with a MILITARY grant for this colony.");
        }
        final String previous = ProviderMilitary.selected(colony);
        if (previous != null && owner != null && !previous.equals(owner))
        {
            return refuse(source, "A military authority is already selected. Explicitly return to native control before selecting another provider.");
        }
        if (AddonOrders.get(level).selectMilitary(colony.getID(), owner))
        {
            ProviderMilitary.changed(colony);
            ColonyJournal.recordPlayerDecision(colony, source.getTextName() + " · military authority " + (owner == null ? "native" : owner));
        }
        return militaryStatus(source, id);
    }

    private static int selectProgression(final CommandSourceStack source, final String provider, final Integer id)
    {
        final var colony = target(source, id, true);
        if (colony == null || !(colony.getWorld() instanceof ServerLevel)) { return 0; }
        if (provider != null && (!AddonOrders.validOwner(provider) || !AddonRegistry.hasCapability(provider, Capability.PROGRESSION)
              || !AddonRuntime.granted(colony, provider, Capability.PROGRESSION)))
        {
            return refuse(source, "Select an installed progression provider with a grant for this colony.");
        }
        final var ledger = AddonRuntime.store(colony);
        if (ledger != null && ledger.selectProgression(colony.getID(), provider))
        {
            AddonRuntime.progressionUpdated(colony);
            final String change = provider == null ? "Selected native progression rules" : "Selected progression provider " + provider;
            ColonyJournal.recordPlayerDecision(colony, source.getTextName() + " · " + change);
        }
        source.sendSuccess(() -> Component.literal(ProviderProgression.status(colony)), false);
        return 1;
    }

    private static int cancel(final CommandSourceStack source, final ResourceLocation request, final Integer id)
    {
        final var colony = target(source, id, true);
        if (colony == null) { return 0; }
        final var result = AddonRuntime.cancel(colony, new AddonOrders.Key(request.getNamespace(), request));
        source.sendSuccess(() -> Component.literal(request + " · " + result.state() + " · " + result.detail()), false);
        return result.state() == com.backwards.colonyautopilot.api.AddonApi.State.CANCELLED ? 1 : 0;
    }

    private static int release(final CommandSourceStack source, final ResourceLocation request, final int count, final Integer id)
    {
        final IColony colony = target(source, id, true);
        if (colony == null) { return 0; }
        final var result = AddonRuntime.releaseReservation(colony, new AddonOrders.Key(request.getNamespace(), request), count);
        if (result.state() == com.backwards.colonyautopilot.api.AddonApi.State.REJECTED || result.state() == com.backwards.colonyautopilot.api.AddonApi.State.UNKNOWN)
        {
            return refuse(source, result.detail());
        }
        source.sendSuccess(() -> Component.literal(request + " · " + result.detail()), false);
        return 1;
    }

    private static int list(final CommandSourceStack source, final Integer id)
    {
        final var colony = target(source, id, false);
        if (colony == null) { return 0; }
        final var ledger = AddonRuntime.store(colony);
        final var rows = ledger == null ? java.util.List.<AddonOrders.Entry>of() : ledger.entries(colony.getID());
        source.sendSuccess(() -> Component.literal(colony.getName() + " · " + rows.size() + " addon requests"), false);
        rows.forEach(entry -> source.sendSuccess(() -> Component.literal(entry.key().id() + " · " + entry.result().state() + " · " + entry.result().detail()), false));
        return 1;
    }

    private static IColony target(final CommandSourceStack source, final Integer id, final boolean edit)
    {
        final var colony = AutopilotCommands.colonyFor(source, id);
        final var player = source.getPlayer();
        if (colony == null)
        {
            refuse(source, "Stand in the colony or append its colony ID.");
            return null;
        }
        if (AutopilotCommands.operator(source) || player != null && (edit
          ? colony.getPermissions().hasPermission(player, Action.MANAGE_HUTS) : SettingsPayloads.mayLook(colony, player)))
        {
            return colony;
        }
        refuse(source, edit ? "Manage Huts permission is required." : "Access Huts permission is required.");
        return null;
    }

    private static int refuse(final CommandSourceStack source, final String reason)
    {
        source.sendFailure(Component.literal(reason));
        return 0;
    }
}
