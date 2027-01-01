// Colony Autopilot - GPL-3.0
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
import net.minecraft.commands.arguments.ResourceLocationArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Items;

final class StockPolicyCommands
{
    private StockPolicyCommands() {}

    static LiteralArgumentBuilder<CommandSourceStack> register()
    {
        return Commands.literal("stock")
          .then(Commands.literal("list").executes(context -> list(context.getSource())))
          .then(Commands.literal("remove").then(Commands.argument("name", StringArgumentType.word())
            .executes(context -> remove(context.getSource(), StringArgumentType.getString(context, "name")))))
          .then(Commands.literal("set").then(Commands.argument("name", StringArgumentType.word())
            .then(Commands.argument("item", ResourceLocationArgument.id())
              .suggests((context, builder) -> SharedSuggestionProvider.suggestResource(BuiltInRegistries.ITEM.keySet(), builder))
              .then(Commands.argument("minimum", IntegerArgumentType.integer(0, FiniteStockPolicy.QUANTITY_LIMIT))
                .then(Commands.argument("target", IntegerArgumentType.integer(0, FiniteStockPolicy.QUANTITY_LIMIT))
                  .then(Commands.argument("maximum", IntegerArgumentType.integer(0, FiniteStockPolicy.QUANTITY_LIMIT))
                    .executes(context -> set(context.getSource(), StringArgumentType.getString(context, "name"),
                      ResourceLocationArgument.getId(context, "item").toString(), IntegerArgumentType.getInteger(context, "minimum"),
                      IntegerArgumentType.getInteger(context, "target"), IntegerArgumentType.getInteger(context, "maximum")))))))));
    }

    private static int set(final CommandSourceStack source, final String name, final String item, final int minimum,
      final int target, final int maximum)
    {
        final IColony colony = target(source, true);
        if (colony == null) { return 0; }
        final ResourceLocation id = ResourceLocation.tryParse(item);
        if (id == null || BuiltInRegistries.ITEM.getOptional(id).filter(value -> value != Items.AIR).isEmpty())
        {
            return refuse(source, "Choose a registered non-air item.");
        }
        try
        {
            ColonyGrounds.get(source.getLevel()).setStockPolicy(colony.getID(), new FiniteStockPolicy(name, id.toString(), minimum, target, maximum));
        }
        catch (final IllegalArgumentException exception) { return refuse(source, exception.getMessage()); }
        source.sendSuccess(() -> Component.literal(colony.getName() + " stock " + name + ": " + id + " · minimum "
          + minimum + ", target " + target + ", maximum " + maximum + ". Native production planning supplies it when authorized."), false);
        return 1;
    }

    private static int remove(final CommandSourceStack source, final String name)
    {
        final IColony colony = target(source, true);
        if (colony == null) { return 0; }
        if (!ColonyGrounds.get(source.getLevel()).removeStockPolicy(colony.getID(), name))
        {
            return refuse(source, "No stock policy named " + name + " exists in this colony.");
        }
        source.sendSuccess(() -> Component.literal("Removed stock policy " + name + ". Paid native work already in progress is retained."), false);
        return 1;
    }

    private static int list(final CommandSourceStack source)
    {
        final IColony colony = target(source, false);
        if (colony == null) { return 0; }
        final var policies = ColonyGrounds.get(source.getLevel()).stockPolicies(colony.getID());
        source.sendSuccess(() -> Component.literal(colony.getName() + " · " + policies.size() + " finite stock policies. "
          + "Minimum/target: uncommitted Warehouse stock; maximum: permitted colony-wide physical stock. "
          + "Overlapping item policies share one target; operating reserves take precedence."
          + (!AutopilotConfig.productionPlanning(colony) ? " Production planning is currently disabled." : "")), false);
        policies.values().stream().sorted(java.util.Comparator.comparing(FiniteStockPolicy::name)).forEach(policy ->
          source.sendSuccess(() -> Component.literal(policy.name() + " · " + policy.item() + " · " + policy.minimum()
            + " / " + policy.target() + " / " + policy.maximum()), false));
        return policies.size();
    }

    private static IColony target(final CommandSourceStack source, final boolean edit)
    {
        final var colony = IColonyManager.getInstance().getColonyByPosFromWorld(source.getLevel(), BlockPos.containing(source.getPosition()));
        if (colony == null || !source.getLevel().isLoaded(colony.getCenter()))
        {
            refuse(source, "Run this command inside the loaded colony you want to manage.");
            return null;
        }
        final var player = source.getPlayer();
        if (!AutopilotCommands.operator(source) && (player == null || !(edit
          ? colony.getPermissions().hasPermission(player, Action.MANAGE_HUTS) : SettingsPayloads.mayLook(colony, player))))
        {
            refuse(source, edit ? "Manage Huts permission is required to change stock policies." : "Access Huts permission is required.");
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
