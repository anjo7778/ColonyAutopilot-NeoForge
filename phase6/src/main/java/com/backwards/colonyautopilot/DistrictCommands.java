// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import com.backwards.colonyautopilot.net.SettingsPayloads;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.permissions.Action;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;

import java.util.Arrays;
import java.util.Comparator;

final class DistrictCommands
{
    private DistrictCommands() {}

    static LiteralArgumentBuilder<CommandSourceStack> register()
    {
        return Commands.literal("district")
          .requires(source -> AutopilotCommands.operator(source) || source.getPlayer() != null)
          .then(Commands.literal("list").executes(context -> list(context.getSource(), BlockPos.containing(context.getSource().getPosition())))
            .then(Commands.argument("anchor", BlockPosArgument.blockPos())
              .executes(context -> list(context.getSource(), BlockPosArgument.getLoadedBlockPos(context, "anchor")))))
          .then(Commands.literal("set").then(Commands.argument("type", StringArgumentType.word())
            .suggests((context, builder) -> SharedSuggestionProvider.suggest(Arrays.stream(DistrictPlanning.Type.values()).map(type -> type.id), builder))
            .then(Commands.argument("anchor", BlockPosArgument.blockPos()).executes(context -> assign(context.getSource(),
              BlockPosArgument.getLoadedBlockPos(context, "anchor"), StringArgumentType.getString(context, "type"))))))
          .then(Commands.literal("clear").then(Commands.argument("anchor", BlockPosArgument.blockPos())
            .executes(context -> clear(context.getSource(), BlockPosArgument.getLoadedBlockPos(context, "anchor"), null))
            .then(Commands.argument("colony", IntegerArgumentType.integer(1))
              .executes(context -> clear(context.getSource(), BlockPosArgument.getBlockPos(context, "anchor"),
                IntegerArgumentType.getInteger(context, "colony"))))));
    }

    private static int list(final CommandSourceStack source, final BlockPos anchor)
    {
        final IColony colony = target(source, anchor, false);
        if (colony == null)
        {
            return 0;
        }
        final var level = source.getLevel();
        final var stored = DistrictDesignations.get(level, colony.getID());
        source.sendSuccess(() -> Component.literal(colony.getName() + " has " + stored.size() + " manual district designations."
          + (!AutopilotConfig.get(colony, AutopilotConfig.PLAN_DISTRICTS) ? " Enable planning.districts to use them for planning." : "")), false);
        stored.stream().sorted(Comparator.comparingInt((DistrictDesignations.Designation entry) -> entry.anchor().getX())
          .thenComparingInt(entry -> entry.anchor().getZ())).forEach(entry -> {
              final var cell = DistrictPlanning.Cell.forPosition(colony.getCenter(), entry.anchor());
              final boolean active = DistrictPlanning.claimedAnchor(colony, level, entry.anchor());
              source.sendSuccess(() -> Component.literal(entry.type().label + " at cell " + cell.x() + ", " + cell.z() + " · "
                + entry.anchor().toShortString() + (active ? "" : " · anchor outside a loaded colony claim")), false);
          });
        return stored.size();
    }

    private static int assign(final CommandSourceStack source, final BlockPos anchor, final String requested)
    {
        final IColony colony = target(source, anchor, true);
        if (colony == null)
        {
            return 0;
        }
        final var type = DistrictPlanning.Type.fromId(requested);
        if (type == null)
        {
            return refuse(source, "Unknown district type. Use residential, agricultural, industrial, logistics, educational, military, civic or mixed.");
        }
        if (!DistrictDesignations.get(source.getLevel()).assign(colony.getID(), colony.getCenter(), anchor, type))
        {
            return refuse(source, "This colony already has " + DistrictDesignations.MAX_PER_COLONY + " manual districts. Clear a district first.");
        }
        return changed(source, colony, anchor, "designated " + type.label);
    }

    private static int clear(final CommandSourceStack source, final BlockPos anchor, final Integer colonyId)
    {
        final IColony colony = colonyId == null ? target(source, anchor, true)
          : authorize(source, IColonyManager.getInstance().getColonyByWorld(colonyId, source.getLevel()), true);
        if (colony == null)
        {
            return 0;
        }
        if (!DistrictDesignations.get(source.getLevel()).clear(colony.getID(), colony.getCenter(), anchor))
        {
            return refuse(source, "This cell has no manual district designation.");
        }
        return changed(source, colony, anchor, "returned to inferred planning");
    }

    private static int changed(final CommandSourceStack source, final IColony colony, final BlockPos anchor, final String action)
    {
        final var cell = DistrictPlanning.Cell.forPosition(colony.getCenter(), anchor);
        ColonyJournal.recordDistrict(colony, "District cell " + cell.x() + ", " + cell.z() + " " + action + " by " + source.getTextName());
        source.sendSuccess(() -> Component.literal(colony.getName() + " district cell " + cell.x() + ", " + cell.z() + " " + action + "."
          + (!AutopilotConfig.get(colony, AutopilotConfig.PLAN_DISTRICTS) ? " Enable planning.districts to use district planning." : "")), true);
        return 1;
    }

    private static IColony target(final CommandSourceStack source, final BlockPos anchor, final boolean edit)
    {
        final var level = source.getLevel();
        final var colony = level.isLoaded(anchor) ? IColonyManager.getInstance().getColonyByPosFromWorld(level, anchor) : null;
        return authorize(source, colony, edit);
    }

    private static IColony authorize(final CommandSourceStack source, final IColony colony, final boolean edit)
    {
        if (colony == null || !source.getLevel().isLoaded(colony.getCenter()))
        {
            refuse(source, "Choose a position in a loaded colony claim.");
            return null;
        }
        final var player = source.getPlayer();
        final boolean allowed = AutopilotCommands.operator(source) || player != null && (edit
          ? colony.getPermissions().hasPermission(player, Action.MANAGE_HUTS) : SettingsPayloads.mayLook(colony, player));
        if (!allowed)
        {
            refuse(source, edit ? "Manage Huts permission is required to change this colony's districts."
              : "Access Huts permission is required to list this colony's districts.");
            return null;
        }
        return colony;
    }

    private static int refuse(final CommandSourceStack source, final String reason)
    {
        source.sendFailure(Component.literal(reason));
        return 0;
    }
}
