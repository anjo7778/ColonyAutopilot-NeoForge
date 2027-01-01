// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import com.backwards.colonyautopilot.api.AddonApi.Capability;
import com.backwards.colonyautopilot.api.AddonApi.Region;
import com.backwards.colonyautopilot.api.AddonApi.Resource;
import com.backwards.colonyautopilot.api.AddonApi.ResourceUse;
import com.backwards.colonyautopilot.api.internal.AddonRegistry;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.requestsystem.location.ILocation;
import com.minecolonies.api.colony.requestsystem.manager.IRequestManager;
import com.minecolonies.api.colony.requestsystem.request.IRequest;
import com.minecolonies.api.colony.requestsystem.requestable.StackList;
import com.minecolonies.api.colony.requestsystem.requestable.deliveryman.Delivery;
import com.minecolonies.api.colony.requestsystem.token.IToken;
import com.minecolonies.api.util.Tuple;
import com.minecolonies.core.colony.buildings.modules.CourierAssignmentModule;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingWareHouse;
import com.minecolonies.core.tileentities.TileEntityRack;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;

import java.util.List;

/** Validates the fixed native pickup route for a persisted regional order. */
public final class AddonDeliveryRoute
{
    private static final String REGIONAL_PREFIX = "Colony Autopilot regional supply / ";
    private static final int MAX_RACKS = 256;
    private static final ThreadLocal<StackList> CREATING = new ThreadLocal<>();

    private AddonDeliveryRoute() {}

    record Route(ResourceLocation id, BlockPos warehouse, BlockPos rack) {}

    static String description(final AddonOrders.Key key, final BlockPos warehouse, final BlockPos rack)
    {
        return REGIONAL_PREFIX + key.id() + "|" + warehouse.asLong() + "|" + rack.asLong();
    }

    static IToken<?> create(final IBuilding destination, final StackList stack)
    {
        final var previous = CREATING.get();
        CREATING.set(stack);
        try { return destination.createRequest(stack, true); }
        finally
        {
            if (previous == null) { CREATING.remove(); }
            else { CREATING.set(previous); }
        }
    }

    static ResourceLocation requestId(final StackList stack)
    {
        final String description = stack.getDescription();
        if (description.startsWith(REGIONAL_PREFIX))
        {
            final Route route = parse(description);
            return route == null ? null : route.id();
        }
        return description.startsWith(AddonRuntime.DELIVERY_PREFIX)
          ? ResourceLocation.tryParse(description.substring(AddonRuntime.DELIVERY_PREFIX.length())) : null;
    }

    static Route parse(final String description)
    {
        if (!description.startsWith(REGIONAL_PREFIX) || description.length() > 300) { return null; }
        final String[] parts = description.substring(REGIONAL_PREFIX.length()).split("\\|", 4);
        final var id = parts.length == 3 ? ResourceLocation.tryParse(parts[0]) : null;
        if (id == null) { return null; }
        try { return new Route(id, BlockPos.of(Long.parseLong(parts[1])), BlockPos.of(Long.parseLong(parts[2]))); }
        catch (final NumberFormatException invalid) { return null; }
    }

    public static boolean regional(final IRequest<?> request)
    {
        return request.getRequest() instanceof StackList stack && stack.getDescription().startsWith(REGIONAL_PREFIX);
    }

    public static boolean warehouseAllowed(final IRequestManager manager, final IRequest<?> request, final ILocation source)
    {
        final var colony = manager.getColony();
        if (colony == null || !(colony.getWorld() instanceof ServerLevel level) || !source.getDimension().equals(level.dimension())) { return false; }
        final var stack = (StackList) request.getRequest();
        final var route = parse(stack.getDescription());
        if (route == null || !route.warehouse().equals(source.getInDimensionLocation()) || routeHold(colony, request, route) != null) { return false; }
        final var pickup = (TileEntityRack) level.getBlockEntity(route.rack());
        return pickup != null && pickup.getItemCount(stack::matches) >= stack.getCount() + stack.getLeftOver();
    }

    public static List<Tuple<ItemStack, BlockPos>> filterStock(final IRequest<?> request, final List<Tuple<ItemStack, BlockPos>> original)
    {
        if (!regional(request)) { return original; }
        final var stack = (StackList) request.getRequest();
        final var route = parse(stack.getDescription());
        if (route == null || stack.getStacks().size() != 1) { return List.of(); }
        final ItemStack preferred = stack.getStacks().getFirst();
        final int amount = original.stream().filter(slot -> route.rack().equals(slot.getB()))
          .filter(slot -> ItemStack.isSameItemSameComponents(preferred, slot.getA())).mapToInt(slot -> slot.getA().getCount()).sum();
        final int threshold = stack.getLeftOver() + stack.getCount();
        // Coalesce slots of the same exact rack into one native Delivery so recovery never needs to guess partial drops.
        return amount >= threshold ? List.of(new Tuple<>(preferred.copyWithCount(threshold), route.rack())) : List.of();
    }

    public static boolean courierAllowed(final IRequestManager manager, final IRequest<?> request, final ILocation warehouse)
    {
        if (!request.hasParent() || !(request.getRequest() instanceof Delivery delivery)) { return true; }
        final var root = find(manager, request.getParent());
        if (root == null || !regional(root)) { return true; }
        final var route = parse(((StackList) root.getRequest()).getDescription());
        final var colony = manager.getColony();
        return route != null && colony != null && colony.getWorld() instanceof ServerLevel level && warehouse.getDimension().equals(level.dimension())
          && route.warehouse().equals(warehouse.getInDimensionLocation()) && route.rack().equals(delivery.getStart().getInDimensionLocation())
          && delivery.getTarget().equals(root.getRequester().getLocation())
          && delivery.getStart().getDimension().equals(level.dimension()) && routeHold(colony, root, route) == null
          && validCargo(delivery, (StackList) root.getRequest());
    }

    private static boolean validCargo(final Delivery delivery, final StackList root)
    {
        return root.getStacks().size() == 1 && root.getCount() == delivery.getStack().getCount()
          && ItemStack.isSameItemSameComponents(root.getStacks().getFirst(), delivery.getStack());
    }

    public static boolean regionalChild(final IRequestManager manager, final IRequest<?> request)
    {
        final var root = request.hasParent() ? find(manager, request.getParent()) : null;
        return root != null && regional(root);
    }

    public static boolean playerFallbackAllowed(final IRequestManager manager, final IRequest<?> request)
    {
        if (regional(request)) { return false; }
        final var root = request.hasParent() ? find(manager, request.getParent()) : null;
        return root == null || !regional(root);
    }

    private static IRequest<?> find(final IRequestManager manager, final com.minecolonies.api.colony.requestsystem.token.IToken<?> token)
    {
        try { return manager.getRequestForToken(token); }
        catch (final IllegalArgumentException missing) { return null; }
    }

    static String routeHold(final IColony colony, final IRequest<?> nativeRequest, final Route route)
    {
        final var orders = AddonRuntime.store(colony);
        final String owner = route.id().getNamespace();
        final var entry = orders == null ? null : orders.get(colony.getID(), new AddonOrders.Key(owner, route.id()));
        if (entry == null || entry.result().state().terminal() || !AddonRegistry.hasCapability(owner, Capability.REGIONS)
          || !AddonRuntime.granted(colony, owner, Capability.REGIONS) || !AddonRuntime.granted(colony, owner, Capability.RESOURCES)
          || !AddonRegistry.hasCapability(owner, Capability.RESOURCES) || !AddonRuntime.granted(colony, owner, entry.request().objective().capability())
          || !AddonRegistry.hasCapability(owner, entry.request().objective().capability())
          || !(AddonRuntime.unwrap(entry.request().objective()) instanceof Resource resource)
          || resource.destination() == null || resource.use() != ResourceUse.DELIVER && resource.use() != ResourceUse.REQUEST
          || entry.request().region() == null)
        {
            return "Regional delivery permission or its registered objective is unavailable";
        }
        final String nativeKey = entry.nativeKey();
        final boolean pinned = nativeKey.startsWith("delivery|");
        if (pinned ? !AddonRuntime.deliveryToken(entry).equals(nativeRequest.getId().getIdentifier().toString()) : CREATING.get() != nativeRequest.getRequest())
        {
            return "Regional delivery token no longer matches its registered objective";
        }
        final int remaining = AddonRuntime.remainingDelivery(entry, resource);
        if (!(nativeRequest.getRequest() instanceof StackList stack) || stack.getCount() < 1 || stack.getCount() > remaining
          || pinned && stack.getCount() != AddonRuntime.deliveryBatch(entry)
          || stack.getStacks().size() != 1 || !net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(stack.getStacks().getFirst().getItem()).equals(resource.item()))
        {
            return "Regional delivery item or quantity no longer matches the native request";
        }
        final var destination = nativeRequest.getRequester().getLocation();
        if (!destination.getDimension().equals(colony.getDimension())
          || !resource.destination().equals(destination.getInDimensionLocation()))
        {
            return "Regional delivery destination no longer matches the native request";
        }
        final var region = entry.request().region();
        final var target = colony.getServerBuildingManager().getBuilding(destination.getInDimensionLocation());
        if (!destinationAllowed(colony, target, region)) { return "Regional destination or its racks are unavailable or protected"; }
        if (!(colony.getServerBuildingManager().getBuilding(route.warehouse()) instanceof BuildingWareHouse source)
          || !sourceAllowed(colony, source, region) || !rackAllowed(colony, source, route.rack(), region))
        {
            return "Regional source Warehouse, rack or Courier is unavailable or protected";
        }
        return null;
    }

    static boolean sourceAllowed(final IColony colony, final BuildingWareHouse source, final Region region)
    {
        return endpointAllowed(colony, source, region) && source.getModules(CourierAssignmentModule.class).stream()
          .anyMatch(module -> !module.getAssignedCitizen().isEmpty());
    }

    static boolean destinationAllowed(final IColony colony, final IBuilding target, final Region region)
    {
        return endpointAllowed(colony, target, region) && target.getItemHandlerCap() != null && !target.getContainers().isEmpty() && target.getContainers().size() <= MAX_RACKS
          && target.getContainers().stream().allMatch(rack -> rackAllowed(colony, target, rack, region));
    }

    private static boolean endpointAllowed(final IColony colony, final IBuilding building, final Region region)
    {
        return building != null && building.getBuildingLevel() > 0 && !building.isDeconstructed() && building.getColony() == colony
          && !DashboardSiteSettings.protectedBuilding(colony, building.getID()) && pointAllowed(colony, region, building.getID());
    }

    static boolean rackAllowed(final IColony colony, final IBuilding building, final BlockPos rack, final Region region)
    {
        return building.getContainers().contains(rack) && pointAllowed(colony, region, rack)
          && colony.getWorld().getBlockEntity(rack) instanceof TileEntityRack;
    }

    private static boolean pointAllowed(final IColony colony, final Region region, final BlockPos position)
    {
        return region.contains(position) && colony.getWorld() instanceof ServerLevel level && DistrictPlanning.claimedAnchor(colony, level, position)
          && ProtectedZones.footprintsFor(colony).stream().noneMatch(zone -> zone.intersects(position.getX(), position.getZ(), position.getX(), position.getZ()));
    }
}
