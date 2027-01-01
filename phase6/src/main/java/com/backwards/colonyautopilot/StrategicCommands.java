// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import com.backwards.colonyautopilot.net.SettingsPayloads;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.permissions.Action;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;

final class StrategicCommands
{
    private StrategicCommands() {}

    static LiteralArgumentBuilder<CommandSourceStack> register()
    {
        return Commands.literal("strategy")
          .requires(source -> AutopilotCommands.operator(source) || source.getPlayer() != null)
          .executes(context -> show(context.getSource(), null, false))
          .then(view("list", false))
          .then(view("history", true))
          .then(change("approve"))
          .then(change("revoke"))
          .then(change("reject"))
          .then(change("resume"));
    }

    private static LiteralArgumentBuilder<CommandSourceStack> view(final String name, final boolean history)
    {
        return Commands.literal(name)
          .executes(context -> show(context.getSource(), null, history))
          .then(Commands.argument("colonyId", IntegerArgumentType.integer(1))
            .executes(context -> show(context.getSource(), IntegerArgumentType.getInteger(context, "colonyId"), history)));
    }

    private static LiteralArgumentBuilder<CommandSourceStack> change(final String name)
    {
        return Commands.literal(name)
          .then(Commands.argument("proposal", StringArgumentType.word())
            .executes(context -> change(context.getSource(), null, StringArgumentType.getString(context, "proposal"), name))
            .then(Commands.argument("colonyId", IntegerArgumentType.integer(1))
              .executes(context -> change(context.getSource(), IntegerArgumentType.getInteger(context, "colonyId"),
                StringArgumentType.getString(context, "proposal"), name))));
    }

    private static int show(final CommandSourceStack source, final Integer colonyId, final boolean history)
    {
        final IColony colony = authorizedColony(source, colonyId, false);
        if (colony == null)
        {
            return 0;
        }
        final var rows = history ? StrategicGovernor.history(colony) : StrategicGovernor.projects(colony);
        final String heading = colony.getName() + (history ? " strategy history" : " strategy proposals");
        source.sendSuccess(() -> Component.literal(heading), false);
        if (!history)
        {
            if (!GovernorSettings.enabled(colony))
            {
                send(source, "The governor is off. Check strategy.enabled and the main Autopilot switch.");
            }
            StrategicGovernor.status(colony).stream().findFirst().ifPresent(line -> send(source, line));
        }
        if (rows.isEmpty())
        {
            send(source, history ? "No strategy decisions recorded yet." : "No current proposals.");
        }
        else
        {
            rows.forEach(row -> send(source, row));
        }
        return 1;
    }

    private static int change(final CommandSourceStack source, final Integer colonyId, final String proposal, final String verb)
    {
        final IColony colony = authorizedColony(source, colonyId, true);
        if (colony == null)
        {
            return 0;
        }
        final String error = DashboardControls.apply(colony, verb, proposal, source.getTextName());
        if (error != null)
        {
            return refuse(source, error);
        }
        source.sendSuccess(() -> Component.literal(DashboardControls.confirmation(verb, proposal)), true);
        return 1;
    }

    private static IColony authorizedColony(final CommandSourceStack source, final Integer colonyId, final boolean change)
    {
        final IColony colony = AutopilotCommands.colonyFor(source, colonyId);
        if (colony == null)
        {
            refuse(source, colonyId == null ? "Stand inside the colony or append its colony ID to the strategy command."
              : "No unambiguous colony #" + colonyId + ". Run the command from its dimension.");
            return null;
        }
        if (AutopilotCommands.operator(source))
        {
            return colony;
        }
        final var player = source.getPlayer();
        final boolean allowed = player != null && (change ? colony.getPermissions().hasPermission(player, Action.MANAGE_HUTS)
          : SettingsPayloads.mayLook(colony, player));
        if (!allowed)
        {
            refuse(source, change ? "Manage Huts permission is required to change this colony's strategy approvals."
              : "Access Huts permission is required to read this colony's strategy.");
            return null;
        }
        return colony;
    }

    private static void send(final CommandSourceStack source, final String line)
    {
        source.sendSuccess(() -> Component.literal(line), false);
    }

    private static int refuse(final CommandSourceStack source, final String reason)
    {
        source.sendFailure(Component.literal(reason));
        return 0;
    }
}
