// Colony Autopilot - created by Backwards - https://www.curseforge.com/members/backwards/projects - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import com.google.common.reflect.TypeToken;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.requestsystem.manager.IRequestManager;
import com.minecolonies.api.colony.requestsystem.request.IRequest;
import com.minecolonies.api.colony.requestsystem.request.RequestState;
import com.minecolonies.api.colony.requestsystem.requestable.Stack;
import com.minecolonies.api.colony.requestsystem.requestable.StackList;
import com.minecolonies.api.colony.requestsystem.requestable.deliveryman.Delivery;
import com.minecolonies.api.colony.requestsystem.token.IToken;
import com.minecolonies.api.research.IGlobalResearch;
import com.minecolonies.core.colony.buildings.modules.CourierAssignmentModule;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingUniversity;
import com.minecolonies.core.tileentities.TileEntityRack;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.common.crafting.SizedIngredient;
import net.neoforged.neoforge.items.IItemHandler;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Objects;
import java.util.function.Predicate;

/** Requests one current research shortage through the University's normal MineColonies requester. */
final class ResearchSupplyRequests
{
    private static final String REQUEST_PREFIX = LogisticsPriority.RESEARCH_PREFIX;
    private static final String ADDON_PREFIX = REQUEST_PREFIX + "addon / ";
    private static final TypeToken<StackList> STACK_LIST = TypeToken.of(StackList.class);
    private static final TypeToken<Stack> STACK = TypeToken.of(Stack.class);

    private ResearchSupplyRequests() {}

    record RequestPlan(List<ItemStack> options, int limit, int leaveBehind)
    {
        static RequestPlan unrestricted(final List<ItemStack> options, final int limit)
        {
            return new RequestPlan(options, limit, 0);
        }
    }

    static String update(final IColony colony, final BuildingUniversity university, final IGlobalResearch research,
      final SizedIngredient cost, final RequestPlan plan)
    {
        return update(colony, university, cost, plan, description(research), true);
    }

    static String addonUpdate(final IColony colony, final BuildingUniversity university, final SizedIngredient cost,
      final RequestPlan plan, final AddonOrders.Key key)
    {
        return update(colony, university, cost, plan, ADDON_PREFIX + key.id(), false);
    }

    private static String update(final IColony colony, final BuildingUniversity university,
      final SizedIngredient cost, final RequestPlan plan, final String description, final boolean regularResearch)
    {
        final List<ItemStack> options = requestOptions(cost);
        if (options.isEmpty())
        {
            if (regularResearch) { clear(colony); }
            return "research ingredient requires a player-supplied item";
        }

        final IRequestManager manager = colony.getRequestManager();
        final List<IRequest<?>> active = openStackRequests(manager, university, STACK_LIST);
        final IRequest<?> existing = active.stream().filter(request -> regularResearch ? owned(request) : matchesDescription(request, description))
          .filter(request -> acceptsCurrentCost((StackList) request.getRequest(), description, options))
          .filter(request -> hasNativeWork(manager, request) || stillFits((StackList) request.getRequest(), plan))
          .findFirst().orElse(null);
        final IToken<?> keep = existing == null ? null : existing.getId();
        cancelExcept(colony, keep, regularResearch ? ResearchSupplyRequests::owned : request -> matchesDescription(request, description), regularResearch);
        if (existing != null)
        {
            final StackList request = (StackList) existing.getRequest();
            return describe(manager, existing, request.getCount(), request.getStacks().getFirst());
        }

        // A player or another building module may already have requested this delivery to the University.
        final Predicate<ItemStack> matches = stack -> IGlobalResearch.isUniversityResearchMatch(stack, cost);
        final boolean pendingStack = openStackRequests(manager, university, STACK).stream()
          .map(request -> (Stack) request.getRequest()).anyMatch(request -> matches.test(request.getStack()));
        final boolean pendingAlternatives = active.stream().filter(request -> regularResearch ? !owned(request) : !matchesDescription(request, description))
          .map(request -> (StackList) request.getRequest())
          .anyMatch(request -> !request.getStacks().isEmpty() && request.getStacks().stream().allMatch(matches));
        if (pendingStack || pendingAlternatives)
        {
            return "University already has an open delivery for " + options.getFirst().getHoverName().getString();
        }
        if (plan.limit() <= 0 || plan.options().isEmpty())
        {
            return "research delivery waiting for unreserved stock";
        }
        if (!hasWarehouseCourier(colony))
        {
            return "research delivery needs a built Warehouse with an assigned Courier";
        }

        final int rackCapacity = plan.options().stream()
          .mapToInt(option -> freeRackSpace(colony, university, option, plan.limit())).min().orElse(0);
        if (rackCapacity == 0)
        {
            return "research delivery needs free space in loaded University racks";
        }
        // A partial delivery also makes progress when the Warehouse has only some of the accepted items.
        final StackList deliverable = newRequest(plan.options(), description, rackCapacity, plan.leaveBehind());
        final IToken<?> token = university.createRequest(deliverable, true);
        return describe(manager, manager.getRequestForToken(token), deliverable.getCount(), plan.options().getFirst());
    }

    static void clear(final IColony colony)
    {
        cancelExcept(colony, null, ResearchSupplyRequests::owned, true);
    }

    static void cancelAddon(final IColony colony, final AddonOrders.Key key)
    {
        cancelExcept(colony, null, request -> matchesDescription(request, ADDON_PREFIX + key.id()), false);
    }

    private static boolean matchesDescription(final IRequest<?> request, final String description)
    {
        return request.getRequest() instanceof StackList list && description.equals(list.getDescription());
    }

    static void deferUnstarted(final BuildingUniversity university, final IGlobalResearch research)
    {
        var manager = university.getColony().getRequestManager();
        for (var request : openStackRequests(manager, university, STACK_LIST)) {
            if (owned(request) && matchesDescription(request, description(research))
                  && request.getDeliveries().isEmpty() && !request.hasChildren() && !hasNativeWork(manager, request)) {
                manager.updateRequestState(request.getId(), RequestState.CANCELLED);
            }
        }
    }

    static boolean alreadyDelivering(final IColony colony, final BuildingUniversity university, final IGlobalResearch research)
    {
        final var manager = colony.getRequestManager();
        return openStackRequests(manager, university, STACK_LIST).stream()
          .anyMatch(request -> owned(request) && ((StackList) request.getRequest()).getDescription().equals(description(research))
            && hasNativeWork(manager, request));
    }

    /** Only a real native delivery is imminent; a queued crafting dependency alone is not. */
    static List<ItemStack> incoming(final IColony colony, final BuildingUniversity university, final IGlobalResearch research)
    {
        final var manager = colony.getRequestManager();
        final var seen = new java.util.HashSet<IToken<?>>();
        final List<ItemStack> cargo = new java.util.ArrayList<>();
        for (final var request : openStackRequests(manager, university, STACK_LIST).stream().limit(64).toList())
        {
            if (!owned(request) || !((StackList) request.getRequest()).getDescription().equals(description(research))) { continue; }
            for (final var child : request.getChildren().stream().limit(64).map(manager::getRequestForToken).filter(Objects::nonNull).toList())
            {
                if (seen.add(child.getId()) && ColonyLogistics.isOpen(child.getState()) && child.getRequest() instanceof Delivery delivery)
                {
                    cargo.add(delivery.getStack().copy());
                }
            }
        }
        return List.copyOf(cargo);
    }

    private static boolean hasNativeWork(final IRequestManager manager, final IRequest<?> request)
    {
        return request.getChildren().stream().map(manager::getRequestForToken).filter(Objects::nonNull)
          .anyMatch(child -> ColonyLogistics.isOpen(child.getState())
            && (child.getRequest() instanceof Delivery || child.getRequest() instanceof com.minecolonies.api.colony.requestsystem.requestable.crafting.AbstractCrafting));
    }

    private static String description(final IGlobalResearch research)
    {
        return REQUEST_PREFIX + research.getBranch() + " / " + research.getId();
    }

    static List<ItemStack> requestOptions(final SizedIngredient cost)
    {
        // MineColonies stack-list matching cannot enforce every data component used by a custom ingredient.
        if (!cost.ingredient().isSimple())
        {
            return List.of();
        }
        final var options = new LinkedHashMap<Item, ItemStack>();
        for (final ItemStack item : cost.getItems())
        {
            if (IGlobalResearch.isUniversityResearchMatch(item, cost))
            {
                options.putIfAbsent(item.getItem(), item.copyWithCount(1));
            }
        }
        return List.copyOf(options.values());
    }

    static StackList newRequest(final List<ItemStack> options, final String description, final int missing)
    {
        return newRequest(options, description, missing, 0);
    }

    static StackList newRequest(final List<ItemStack> options, final String description, final int missing, final int leaveBehind)
    {
        final int count = Math.min(missing, options.stream().mapToInt(ItemStack::getMaxStackSize).min().orElseThrow());
        return new StackList(options, false, false, false, ItemStack.EMPTY, description, count, 1, leaveBehind);
    }

    static boolean acceptsCurrentCost(final StackList request, final String description, final List<ItemStack> options)
    {
        return request.getDescription().equals(description) && !request.getStacks().isEmpty() && request.getStacks().stream()
          .allMatch(stack -> options.stream().anyMatch(option -> ItemStack.isSameItemSameComponents(stack, option)));
    }

    static boolean stillFits(final StackList request, final RequestPlan plan)
    {
        return request.getCount() <= plan.limit() && request.getLeftOver() >= plan.leaveBehind()
          && acceptsCurrentCost(request, request.getDescription(), plan.options());
    }

    private static String describe(final IRequestManager manager, final IRequest<?> request, final int count, final ItemStack example)
    {
        final String item = count + " × " + example.getHoverName().getString();
        if (request == null)
        {
            return "University requested " + item + " through MineColonies";
        }
        if (request.getState() == RequestState.FOLLOWUP_IN_PROGRESS)
        {
            return "University awaits courier delivery of " + item;
        }
        if (request.getState() == RequestState.ASSIGNED || request.getState() == RequestState.IN_PROGRESS)
        {
            final var resolver = manager.getResolverForRequest(request.getId());
            if (Objects.equals(resolver, manager.getPlayerResolver()))
            {
                return "MineColonies could not source " + item + " and is requesting it from a player";
            }
            if (Objects.equals(resolver, manager.getRetryingRequestResolver()))
            {
                return "MineColonies is retrying the University request for " + item;
            }
        }
        return "University awaits the MineColonies request for " + item;
    }

    static boolean hasWarehouseCourier(final IColony colony)
    {
        return colony.getServerBuildingManager().getBuildings().values().stream()
          .filter(building -> building.getBuildingLevel() > 0 && !UpgradeDirector.tornDown(building))
          .flatMap(building -> building.getModules(CourierAssignmentModule.class).stream())
          .anyMatch(module -> !module.getAssignedCitizen().isEmpty());
    }

    static int receivingSpace(final IColony colony, final BuildingUniversity university, final SizedIngredient cost, final int missing)
    {
        return requestOptions(cost).stream().limit(16).mapToInt(option -> freeRackSpace(colony, university, option, missing)).max().orElse(0);
    }

    static int freeRackSpace(final IColony colony, final com.minecolonies.api.colony.buildings.IBuilding university, final ItemStack option, final int missing)
    {
        int remaining = Math.min(missing, option.getMaxStackSize());
        final int wanted = remaining;
        final var level = colony.getWorld();
        for (final BlockPos pos : university.getContainers())
        {
            if (!level.isLoaded(pos) || !(level.getBlockEntity(pos) instanceof TileEntityRack rack))
            {
                continue;
            }
            final IItemHandler inventory = rack.getInventory();
            for (int slot = 0; slot < inventory.getSlots() && remaining > 0; slot++)
            {
                remaining = inventory.insertItem(slot, option.copyWithCount(remaining), true).getCount();
            }
            if (remaining == 0)
            {
                break;
            }
        }
        return wanted - remaining;
    }

    private static List<IRequest<?>> openStackRequests(final IRequestManager manager, final BuildingUniversity university, final TypeToken<?> type)
    {
        return university.getOpenRequestsByRequestableType().getOrDefault(type, List.of()).stream()
          .map(manager::getRequestForToken).filter(Objects::nonNull)
          .filter(request -> !ProvidenceSweep.CLOSED.contains(request.getState())).toList();
    }

    private static boolean owned(final IRequest<?> request)
    {
        return request.getRequest() instanceof StackList deliverable && deliverable.getDescription().startsWith(REQUEST_PREFIX)
          && !deliverable.getDescription().startsWith(ADDON_PREFIX);
    }

    private static void cancelExcept(final IColony colony, final IToken<?> keep, final Predicate<IRequest<?>> matches,
      final boolean preserveNativeWork)
    {
        final IRequestManager manager = colony.getRequestManager();
        for (final var building : colony.getServerBuildingManager().getBuildings().values())
        {
            if (!(building instanceof BuildingUniversity university))
            {
                continue;
            }
            for (final IRequest<?> request : openStackRequests(manager, university, STACK_LIST))
            {
                if (matches.test(request) && !request.getId().equals(keep) && (!preserveNativeWork || !hasNativeWork(manager, request)))
                {
                    manager.updateRequestState(request.getId(), RequestState.CANCELLED);
                }
            }
        }
    }
}
