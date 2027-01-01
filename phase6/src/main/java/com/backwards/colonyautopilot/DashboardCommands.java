// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import com.backwards.colonyautopilot.net.SettingsPayloads;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.permissions.Action;
import com.mojang.brigadier.Command;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.ResourceLocationArgument;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;

import java.util.function.Function;
import java.util.stream.Collectors;

final class DashboardCommands
{
    private DashboardCommands() {}

    static LiteralArgumentBuilder<CommandSourceStack> register()
    {
        return Commands.literal("dashboard").requires(source -> source.getPlayer() != null || AutopilotCommands.operator(source))
          .executes(context -> show(context.getSource(), null, "overview"))
          .then(Commands.argument("colonyId", IntegerArgumentType.integer(1))
            .executes(context -> show(context.getSource(), IntegerArgumentType.getInteger(context, "colonyId"), "overview")))
          .then(view("map"))
          .then(view("history"))
          .then(Commands.literal("building").then(building("protect", true)).then(building("unprotect", false)))
          .then(Commands.literal("area").then(Commands.argument("first", BlockPosArgument.blockPos())
            .then(Commands.argument("second", BlockPosArgument.blockPos())
              .executes(context -> modify(context, colony -> DashboardControls.area(colony,
                BlockPosArgument.getBlockPos(context, "first"), BlockPosArgument.getBlockPos(context, "second"), context.getSource().getTextName()),
                "Protected this area.")))))
          .then(Commands.literal("plot")
            .then(Commands.literal("set").then(Commands.argument("hut", ResourceLocationArgument.id())
              .then(Commands.argument("position", BlockPosArgument.blockPos()).executes(context -> plot(context, true)))))
            .then(Commands.literal("clear").then(Commands.argument("hut", ResourceLocationArgument.id()).executes(context -> plot(context, false)))));
    }

    private static LiteralArgumentBuilder<CommandSourceStack> view(final String name)
    {
        return Commands.literal(name).executes(context -> show(context.getSource(), null, name))
          .then(Commands.argument("colonyId", IntegerArgumentType.integer(1))
            .executes(context -> show(context.getSource(), IntegerArgumentType.getInteger(context, "colonyId"), name)));
    }

    private static LiteralArgumentBuilder<CommandSourceStack> building(final String name, final boolean protect)
    {
        return Commands.literal(name).then(Commands.argument("position", BlockPosArgument.blockPos()).executes(context -> modify(context,
          colony -> DashboardControls.building(colony, BlockPosArgument.getBlockPos(context, "position"), protect, context.getSource().getTextName()),
          protect ? "Protected this building from new Autopilot work orders." : "Removed Autopilot building protection.")));
    }

    private static int plot(final CommandContext<CommandSourceStack> context, final boolean set)
    {
        final BlockPos pos = set ? BlockPosArgument.getBlockPos(context, "position") : null;
        return modify(context, colony -> DashboardControls.plot(colony, ResourceLocationArgument.getId(context, "hut"), pos,
          context.getSource().getTextName()), set ? "Saved the plot for the next eligible placement. Site and progression checks still apply." : "Cleared the plot override.");
    }

    private static int modify(final CommandContext<CommandSourceStack> context, final Function<IColony, String> apply, final String confirmed)
    {
        final var source = context.getSource();
        final var colony = authorize(source, null, true);
        if (colony == null)
        {
            return 0;
        }
        final String rejection = apply.apply(colony);
        if (rejection != null)
        {
            source.sendFailure(Component.literal(rejection));
            return 0;
        }
        send(source, confirmed);
        return Command.SINGLE_SUCCESS;
    }

    private static int show(final CommandSourceStack source, final Integer id, final String view)
    {
        final var colony = authorize(source, id, false);
        if (colony == null)
        {
            return 0;
        }
        send(source, colony.getName() + " · colony dashboard · " + view);
        if (view.equals("history"))
        {
            final var history = DashboardControls.history(colony);
            if (history.isEmpty())
            {
                send(source, "No decisions recorded yet.");
            }
            history.forEach(line -> send(source, line));
        }
        else if (view.equals("map"))
        {
            final var map = ColonyDashboard.capture(colony);
            send(source, "Top-down planning records around " + map.origin().toShortString() + ". Open /colonyautopilot menu for the interactive view.");
            final var byKind = map.markers().stream().collect(Collectors.groupingBy(ColonyDashboard.Marker::kind, java.util.TreeMap::new, Collectors.toList()));
            if (byKind.isEmpty())
            {
                send(source, "No recorded map features in this view.");
            }
            byKind.forEach((kind, markers) -> {
                send(source, kind + " · " + markers.size() + " records in this view");
                markers.stream().limit(4).forEach(marker -> send(source, "  " + marker.title() + " · " + marker.position().toShortString()
                  + (marker.position().equals(marker.end()) ? "" : " to " + marker.end().toShortString()) + " · " + marker.detail()));
            });
        }
        else
        {
            ColonyDashboard.capture(colony).sections().forEach(section -> {
                send(source, section.title());
                section.lines().forEach(line -> send(source, "  " + line));
            });
        }
        return Command.SINGLE_SUCCESS;
    }

    private static IColony authorize(final CommandSourceStack source, final Integer id, final boolean edit)
    {
        final IColony colony = AutopilotCommands.colonyFor(source, id);
        if (colony == null)
        {
            source.sendFailure(Component.literal("Choose a loaded colony. For read-only views you can append its colony ID."));
            return null;
        }
        final var player = source.getPlayer();
        if (AutopilotCommands.operator(source) || player != null && (edit
          ? colony.getPermissions().hasPermission(player, Action.MANAGE_HUTS) : SettingsPayloads.mayLook(colony, player)))
        {
            return colony;
        }
        source.sendFailure(Component.literal(edit ? "Manage Huts permission is required." : "Access Huts permission is required."));
        return null;
    }

    private static void send(final CommandSourceStack source, final String text)
    {
        source.sendSuccess(() -> Component.literal(text), false);
    }
}
