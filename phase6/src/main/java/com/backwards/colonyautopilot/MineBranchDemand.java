// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.requestsystem.request.IRequest;
import com.minecolonies.api.colony.requestsystem.requestable.IDeliverable;
import com.minecolonies.api.colony.requestsystem.requestable.Stack;
import com.minecolonies.api.colony.requestsystem.requestable.StackList;
import com.minecolonies.api.colony.requestsystem.token.IToken;
import com.minecolonies.api.colony.requestsystem.token.StandardToken;
import com.minecolonies.core.colony.requestsystem.management.IStandardRequestManager;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.neoforged.neoforge.common.Tags;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Admits optional miners against exact native ore stock requests, with a finite saved allowance per request. */
final class MineBranchDemand
{
    static final String PREFIX = "mine-demand:";
    private static final int MAX_REQUESTS = 512;

    private MineBranchDemand() {}

    record Need(IToken<?> request, Item item, int units)
    {
        String project() { return PREFIX + request.getIdentifier(); }

        boolean open(final IColony colony, final ServerLevel level)
        {
            final Need current = need(colony, level, request);
            return current != null && current.item() == item && current.units() == units;
        }
    }

    static Map<Item, List<Need>> open(final IColony colony, final ServerLevel level)
    {
        if (!(colony.getRequestManager() instanceof IStandardRequestManager manager)) { return Map.of(); }
        final var tokens = manager.getRequestIdentitiesDataStore().getIdentities().keySet();
        if (tokens.size() > MAX_REQUESTS) { return Map.of(); }
        TickBudget.spend(tokens.size());
        final Map<Item, List<Need>> result = new HashMap<>();
        for (final var token : tokens)
        {
            final Need need = need(colony, level, token);
            if (need != null)
            {
                result.computeIfAbsent(need.item(), ignored -> new ArrayList<>()).add(need);
            }
        }
        result.values().forEach(needs -> needs.sort(Comparator.comparing(Need::project)));
        return result;
    }

    static boolean retainsCredit(final IColony colony, final String project)
    {
        if (!project.startsWith(PREFIX)) { return false; }
        final String id = project.substring(PREFIX.length());
        try
        {
            final var request = colony.getRequestManager().getRequestForToken(new StandardToken(UUID.fromString(id)));
            return request != null && ColonyLogistics.isOpen(request.getState());
        }
        catch (final IllegalArgumentException invalid)
        {
            return false;
        }
    }

    private static Need need(final IColony colony, final ServerLevel level, final IToken<?> token)
    {
        if (!(token instanceof StandardToken)) { return null; }
        final IRequest<?> request = colony.getRequestManager().getRequestForToken(token);
        if (request == null || !ColonyLogistics.isOpen(request.getState()) || request.hasChildren() || !request.getDeliveries().isEmpty())
        {
            return null;
        }
        final var requester = request.getRequester().getLocation();
        if (requester == null || !level.dimension().equals(requester.getDimension()) || !level.isLoaded(requester.getInDimensionLocation())
              || colony.getServerBuildingManager().getBuilding(requester.getInDimensionLocation()) == null)
        {
            return null;
        }
        final IDeliverable requirement;
        final ItemStack selected;
        if (request.getRequest() instanceof Stack exact)
        {
            requirement = exact;
            selected = exact.getStack();
        }
        else if (request.getRequest() instanceof StackList list && list.getStacks().size() == 1)
        {
            requirement = list;
            selected = list.getStacks().getFirst();
        }
        else
        {
            return null;
        }
        final Item item = selected.getItem();
        final var block = Block.byItem(item);
        return !selected.isEmpty() && requirement.getCount() > 0 && block.defaultBlockState().is(Tags.Blocks.ORES)
          && "minecraft".equals(BuiltInRegistries.BLOCK.getKey(block).getNamespace()) && requirement.matches(new ItemStack(item))
          ? new Need(token, item, Math.min(requirement.getCount(), item.getDefaultMaxStackSize())) : null;
    }
}
