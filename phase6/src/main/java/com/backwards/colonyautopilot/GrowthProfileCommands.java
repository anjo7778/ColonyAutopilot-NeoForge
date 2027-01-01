// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import com.backwards.colonyautopilot.net.SettingsPayloads;
import com.ldtteam.structurize.storage.StructurePacks;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.permissions.Action;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.ResourceLocationArgument;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;

final class GrowthProfileCommands
{
    @FunctionalInterface
    private interface Operation
    {
        int apply(CommandContext<CommandSourceStack> context, IColony colony);
    }

    private GrowthProfileCommands() {}

    static LiteralArgumentBuilder<CommandSourceStack> register()
    {
        final var status = route(Commands.literal("status"), false, (context, colony) -> report(context, GrowthProfiles.status(colony)));
        final var available = route(Commands.literal("available"), false, (context, colony) -> report(context,
          List.of("Available growth profiles · " + String.join(", ", GrowthProfiles.available(colony).stream().limit(30).map(Object::toString).toList()))));
        final var modes = Commands.argument("mode", StringArgumentType.word()).suggests((context, builder) -> {
            final var names = Arrays.stream(GrowthProfileSettings.Mode.values()).map(mode -> mode.name().toLowerCase(Locale.ROOT));
            return SharedSuggestionProvider.suggest(names, builder);
        });
        return Commands.literal("profiles").requires(source -> source.getPlayer() != null || AutopilotCommands.operator(source))
          .executes(context -> execute(context, null, false, (entered, colony) -> report(entered, GrowthProfiles.status(colony))))
          .then(status).then(available)
          .then(Commands.literal("mode").then(route(modes, true, GrowthProfileCommands::mode)))
          .then(Commands.literal("add").then(route(profileId(), true, (context, colony) -> profile(context, colony, true))))
          .then(Commands.literal("remove").then(route(profileId(), true, (context, colony) -> profile(context, colony, false))))
          .then(Commands.literal("customize").then(Commands.argument("hut", ResourceLocationArgument.id())
            .then(Commands.argument("count", IntegerArgumentType.integer(-1, 256))
              .then(route(Commands.argument("priority", IntegerArgumentType.integer(-1, 100)), true, GrowthProfileCommands::customize)))))
          .then(Commands.literal("style").then(Commands.argument("hut", ResourceLocationArgument.id())
            .then(route(Commands.argument("pack", StringArgumentType.string()), true, GrowthProfileCommands::style))))
          .then(route(Commands.literal("reset"), true, (context, colony) -> save(context, colony, GrowthProfileSettings.Selection.IMPLICIT)));
    }

    private static RequiredArgumentBuilder<CommandSourceStack, net.minecraft.resources.ResourceLocation> profileId()
    {
        return Commands.argument("profile", ResourceLocationArgument.id()).suggests((context, builder) -> {
            final var colony = AutopilotCommands.colonyFor(context.getSource(), null);
            return colony == null || !may(context.getSource(), colony, false) ? builder.buildFuture()
              : SharedSuggestionProvider.suggestResource(GrowthProfiles.available(colony), builder);
        });
    }

    private static <B extends com.mojang.brigadier.builder.ArgumentBuilder<CommandSourceStack, B>> B route(final B command,
      final boolean edit, final Operation operation)
    {
        return command.executes(context -> execute(context, null, edit, operation))
          .then(Commands.argument("colonyId", IntegerArgumentType.integer(1))
            .executes(context -> execute(context, IntegerArgumentType.getInteger(context, "colonyId"), edit, operation)));
    }

    private static boolean may(final CommandSourceStack source, final IColony colony, final boolean edit)
    {
        final var player = source.getPlayer();
        return AutopilotCommands.operator(source) || player != null && (edit
          ? colony.getPermissions().hasPermission(player, Action.MANAGE_HUTS) : SettingsPayloads.mayLook(colony, player));
    }

    private static int execute(final CommandContext<CommandSourceStack> context, final Integer id, final boolean edit, final Operation operation)
    {
        final var colony = AutopilotCommands.colonyFor(context.getSource(), id);
        if (colony == null)
        {
            return failure(context, "Stand in a colony or supply its ID");
        }
        return may(context.getSource(), colony, edit) ? operation.apply(context, colony)
          : failure(context, edit ? "Manage Huts permission is required" : "Access Huts permission is required");
    }

    private static int mode(final CommandContext<CommandSourceStack> context, final IColony colony)
    {
        final var mode = GrowthProfileSettings.Mode.parse(StringArgumentType.getString(context, "mode"));
        if (mode == null)
        {
            return failure(context, "Use default, extend, combine, customize, or replace");
        }
        final var current = GrowthProfileSettings.get(colony);
        if (mode == GrowthProfileSettings.Mode.REPLACE && current.profiles().stream().noneMatch(GrowthProfiles.available(colony)::contains))
        {
            return failure(context, "Add an available profile before replacing the legacy plan");
        }
        return save(context, colony, new GrowthProfileSettings.Selection(mode, current.profiles(), current.overrides()));
    }

    private static int profile(final CommandContext<CommandSourceStack> context, final IColony colony, final boolean add)
    {
        final var profile = ResourceLocationArgument.getId(context, "profile");
        final var current = GrowthProfileSettings.get(colony);
        final var profiles = new ArrayList<>(current.profiles());
        if (add)
        {
            if (!GrowthProfiles.available(colony).contains(profile))
            {
                return failure(context, "Growth profile " + profile + " is unavailable");
            }
            if (!profiles.contains(profile))
            {
                if (profiles.size() >= GrowthProfileSettings.PROFILE_LIMIT)
                {
                    return failure(context, "This colony already selected the maximum number of profiles");
                }
                profiles.add(profile);
            }
        }
        else
        {
            profiles.remove(profile);
        }
        return save(context, colony, new GrowthProfileSettings.Selection(current.mode(), profiles, current.overrides()));
    }

    private static int customize(final CommandContext<CommandSourceStack> context, final IColony colony)
    {
        final var block = RegisteredHuts.resolve(ResourceLocationArgument.getId(context, "hut").toString());
        if (!block.accepted())
        {
            return failure(context, block.refusal());
        }
        final var id = ColonyPlanning.id(block.block());
        final int cap = IntegerArgumentType.getInteger(context, "count");
        final int priority = IntegerArgumentType.getInteger(context, "priority");
        final var current = GrowthProfileSettings.get(colony);
        final var previous = current.overrides().get(id);
        final var preferred = previous == null ? "" : previous.preferredPack();
        return override(context, colony, current, id, new GrowthProfileSettings.Override(cap, priority, preferred));
    }

    private static int style(final CommandContext<CommandSourceStack> context, final IColony colony)
    {
        final var block = RegisteredHuts.resolve(ResourceLocationArgument.getId(context, "hut").toString());
        if (!block.accepted())
        {
            return failure(context, block.refusal());
        }
        final var id = ColonyPlanning.id(block.block());
        final String pack = StringArgumentType.getString(context, "pack");
        if (!pack.equals("none") && (pack.isBlank() || pack.length() > 128 || StructurePacks.getStructurePack(pack) == null))
        {
            return failure(context, "Choose an installed schematic pack or enter none");
        }
        final var current = GrowthProfileSettings.get(colony);
        final var previous = current.overrides().getOrDefault(id, new GrowthProfileSettings.Override(-1, -1));
        return override(context, colony, current, id, new GrowthProfileSettings.Override(previous.cap(), previous.priority(), pack.equals("none") ? "" : pack));
    }

    private static int override(final CommandContext<CommandSourceStack> context, final IColony colony, final GrowthProfileSettings.Selection current,
      final net.minecraft.resources.ResourceLocation id, final GrowthProfileSettings.Override option)
    {
        final var overrides = new LinkedHashMap<>(current.overrides());
        if (option.cap() == -1 && option.priority() == -1 && option.preferredPack().isEmpty())
        {
            overrides.remove(id);
        }
        else
        {
            if (!overrides.containsKey(id) && overrides.size() >= GrowthProfileSettings.OVERRIDE_LIMIT)
            {
                return failure(context, "This colony already has the maximum number of overrides");
            }
            overrides.put(id, option);
        }
        return save(context, colony, new GrowthProfileSettings.Selection(GrowthProfileSettings.Mode.CUSTOMIZE, current.profiles(), overrides));
    }

    private static int save(final CommandContext<CommandSourceStack> context, final IColony colony, final GrowthProfileSettings.Selection selection)
    {
        if (GrowthProfileSettings.change(colony, selection))
        {
            ColonyJournal.recordPlayerDecision(colony, context.getSource().getTextName() + " selected growth profiles in "
              + selection.mode().name().toLowerCase(Locale.ROOT) + " mode");
        }
        return report(context, GrowthProfiles.status(colony));
    }

    private static int report(final CommandContext<CommandSourceStack> context, final List<String> lines)
    {
        lines.forEach(line -> context.getSource().sendSuccess(() -> Component.literal(line), false));
        return 1;
    }

    private static int failure(final CommandContext<CommandSourceStack> context, final String message)
    {
        context.getSource().sendFailure(Component.literal(message));
        return 0;
    }
}
