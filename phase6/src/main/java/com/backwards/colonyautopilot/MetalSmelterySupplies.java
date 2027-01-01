// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.requestsystem.request.IRequest;
import com.minecolonies.api.colony.requestsystem.request.RequestState;
import com.minecolonies.api.colony.requestsystem.requestable.IRequestable;
import com.minecolonies.api.colony.requestsystem.requestable.StackList;
import com.minecolonies.api.colony.requestsystem.requestable.deliveryman.Delivery;
import com.minecolonies.api.colony.requestsystem.token.StandardToken;
import com.minecolonies.core.colony.buildings.modules.BuildingModules;
import com.minecolonies.core.colony.buildings.modules.CourierAssignmentModule;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingSmeltery;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingWareHouse;
import com.minecolonies.core.colony.jobs.JobDeliveryman;
import com.minecolonies.core.tileentities.TileEntityRack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.items.ItemHandlerHelper;

import java.util.List;
import java.util.UUID;

/** Tracks one outstanding native supply for the second regular Smelter. */
public final class MetalSmelterySupplies
{
    private static final long SUPPLY_WINDOW = 1_200L;
    private static final long RETRY_DELAY = 2_400L;
    private static final int MAX_RACKS = 40;
    private static final int MAX_BUILDINGS = 320;
    private static final double REACH_SQUARED = 16;
    private static final String SUPPLY_LABEL = "Colony Autopilot Smeltery team supplies / ";

    public record Feed(UUID demand, UUID worker, UUID request, Item item, int amount, long until, boolean retryDelay) {}

    public interface SavedFeed
    {
        Feed colonyautopilot$metalFeed();

        void colonyautopilot$metalFeed(Feed feed);
    }

    private record Handoff(Feed feed, ICitizenData citizen) {}
    private record DeliveryClaim(BuildingSmeltery hut, Feed feed) {}

    private MetalSmelterySupplies() {}

    public static boolean validSupply(final Item item)
    {
        return item == Items.RAW_IRON || item == Items.RAW_GOLD || item == Items.RAW_COPPER || item == Items.COAL || item == Items.CHARCOAL;
    }

    static Feed feed(final BuildingSmeltery hut)
    {
        final var module = hut.getModule(BuildingModules.FURNACE);
        return module instanceof SavedFeed data ? data.colonyautopilot$metalFeed() : null;
    }

    static void save(final BuildingSmeltery hut, final Feed feed)
    {
        final var module = hut.getModule(BuildingModules.FURNACE);
        if (module instanceof SavedFeed data)
        {
            data.colonyautopilot$metalFeed(feed);
            hut.markDirty();
        }
    }

    static boolean claimedElsewhere(final BuildingSmeltery hut, final UUID demand, final long now)
    {
        final var buildings = hut.getColony().getServerBuildingManager().getBuildings().values();
        return buildings.size() > MAX_BUILDINGS || buildings.stream().anyMatch(other -> other != hut && other instanceof BuildingSmeltery smeltery
          && feed(smeltery) instanceof Feed feed && !feed.retryDelay() && now < feed.until() && demand.equals(feed.demand()));
    }

    static void reconcile(final BuildingSmeltery hut)
    {
        final var feed = feed(hut);
        if (feed == null || !(hut.getColony().getWorld() instanceof ServerLevel level)) { return; }
        final var assistants = hut.getModule(BuildingModules.SMELTER_WORK).getAssignedCitizen().stream().skip(1).toList();
        if (assistants.stream().anyMatch(worker -> worker.getUUID().equals(feed.worker()))) { return; }
        final long now = level.getGameTime();
        final var request = find(hut, feed.request());
        if (request != null && ColonyLogistics.isOpen(request.getState()))
        {
            // An assigned local Courier gets a chance to return its physical cargo through its native AI.
            if (request.hasChildren() && now < feed.until()) { return; }
            hut.getColony().getRequestManager().updateRequestState(request.getId(), RequestState.CANCELLED);
            delay(hut, feed, now);
            return;
        }
        if (feed.retryDelay() && now < feed.until())
        {
            if (!assistants.isEmpty())
            {
                save(hut, new Feed(feed.demand(), assistants.getFirst().getUUID(), null, Items.AIR, 0, feed.until(), true));
            }
            return;
        }
        save(hut, null);
    }

    static boolean awaiting(final BuildingSmeltery hut, final ICitizenData citizen, final long now)
    {
        final var feed = feed(hut);
        if (feed == null || !feed.worker().equals(citizen.getUUID())) { return false; }
        if (feed.request() == null)
        {
            if (now >= feed.until()) { save(hut, null); }
            return false;
        }
        final var request = find(hut, feed.request());
        if (request != null && ColonyLogistics.isOpen(request.getState()))
        {
            // An expired or cancelled lane yields to the native warehouse route if its courier already loaded cargo.
            if (now >= feed.until() && !request.hasChildren())
            {
                hut.getColony().getRequestManager().updateRequestState(request.getId(), RequestState.CANCELLED);
                delay(hut, feed, now);
                return false;
            }
            return true;
        }
        if (request != null && request.getState() == RequestState.COMPLETED && now < feed.until()
              && NativeMetalSmelteryTeams.held(citizen, feed.item()) < feed.amount())
        {
            return true;
        }
        if (now >= feed.until()) { delay(hut, feed, now); }
        else { save(hut, new Feed(feed.demand(), citizen.getUUID(), null, Items.AIR, 0, feed.until(), false)); }
        return false;
    }

    static boolean request(final BuildingSmeltery hut, final ICitizenData citizen, final ServerLevel level, final UUID demand,
      final Item item, final int amount)
    {
        final var colony = hut.getColony();
        final var current = feed(hut);
        if (!AutopilotConfig.get(colony, AutopilotConfig.COOP_METAL_SMELTERY_AUTO_SUPPLY)
              || !GovernorSettings.permits(colony, StrategicPolicy.Category.SPENDING)
              || !validSupply(item) || amount < 1 || amount > NativeMetalSmelteryTeams.MAX_BATCH
              || current != null && (current.retryDelay() || current.request() != null || !current.demand().equals(demand))
              || approach(hut) == null
              || !ItemHandlerHelper.insertItemStacked(citizen.getInventory(), new ItemStack(item, amount), true).isEmpty()
              || !reachableStock(hut, level, item, amount)) { return false; }
        final var requested = new StackList(List.of(new ItemStack(item)), SUPPLY_LABEL + citizen.getUUID(), amount, amount);
        final var token = citizen.createRequestAsync(requested);
        if (!(token instanceof StandardToken) || !(token.getIdentifier() instanceof UUID id)) { return false; }
        save(hut, new Feed(demand, citizen.getUUID(), id, item, amount, level.getGameTime() + SUPPLY_WINDOW, false));
        return true;
    }

    /** The same physical contact point for both native workers. */
    public static BlockPos approach(final BuildingSmeltery hut)
    {
        if (!(hut.getColony().getWorld() instanceof ServerLevel level)) { return null; }
        for (final Direction direction : List.of(Direction.SOUTH, Direction.NORTH, Direction.EAST, Direction.WEST))
        {
            final BlockPos pos = hut.getID().relative(direction);
            if (level.isLoaded(pos) && level.getFluidState(pos).isEmpty()
                  && level.getBlockState(pos.below()).isFaceSturdy(level, pos.below(), Direction.UP)
                  && level.getBlockState(pos).getCollisionShape(level, pos).isEmpty()
                  && level.getBlockState(pos.above()).getCollisionShape(level, pos.above()).isEmpty()) { return pos; }
        }
        return null;
    }

    private static boolean reachableStock(final BuildingSmeltery hut, final ServerLevel level, final Item item, final int amount)
    {
        final var colony = hut.getColony();
        final var growth = GrowthDirector.active();
        final var economy = growth == null ? null : growth.colonyPlanning().economy();
        if (economy == null || economy.addonStock(colony, new ItemStack(item), null, null) < amount) { return false; }
        final var buildings = colony.getServerBuildingManager().getBuildings().values();
        if (buildings.size() > MAX_BUILDINGS || !TickBudget.optional()) { return false; }
        TickBudget.spend(Math.max(4, buildings.size() / 4));
        for (final var building : buildings)
        {
            if (!(building instanceof BuildingWareHouse warehouse) || warehouse.getBuildingLevel() < 1 || warehouse.isDeconstructed()
                  || !level.isLoaded(warehouse.getID()) || warehouse.getContainers().size() > MAX_RACKS) { continue; }
            final var couriers = warehouse.getFirstModuleOccurance(CourierAssignmentModule.class);
            if (couriers == null || couriers.getAssignedCitizen().stream().noneMatch(citizen -> SpecialistReadiness.activeWorker(level, citizen)
                  && citizen.getJob() instanceof JobDeliveryman courier && courier.findWareHouse() == warehouse)) { continue; }
            final boolean stocked = warehouse.getContainers().stream().filter(level::isLoaded).anyMatch(pos ->
              level.getBlockEntity(pos) instanceof TileEntityRack rack && rack.getItemCount(stack -> exact(stack, item)) >= amount);
            if (stocked && TickBudget.optional())
            {
                TickBudget.spend(20);
                if (HousingCommutes.route(level, warehouse.getID(), hut.getID()).isPresent()) { return true; }
            }
        }
        return false;
    }

    /** True only when a real courier at the hut should wait for an assigned helper to take the known cargo. */
    public static boolean waitForHandoff(final JobDeliveryman courier)
    {
        final var handoff = handoff(courier, ItemStack.EMPTY);
        return handoff != null && (!together(courier, handoff.citizen()) || !ItemHandlerHelper.insertItemStacked(
          handoff.citizen().getInventory(), new ItemStack(handoff.feed().item(), handoff.feed().amount()), true).isEmpty());
    }

    /** Called once for an actually extracted native item stack, following native route navigation. */
    public static ItemStack acceptHandoff(final JobDeliveryman courier, final ItemStack stack)
    {
        final var handoff = handoff(courier, stack);
        if (handoff == null || !together(courier, handoff.citizen())) { return stack; }
        final var inventory = handoff.citizen().getInventory();
        if (!ItemHandlerHelper.insertItemStacked(inventory, stack.copy(), true).isEmpty()) { return stack; }
        return ItemHandlerHelper.insertItemStacked(inventory, stack, false);
    }

    /** Prevent the native generic citizen retry from creating a second untracked supply ticket. */
    public static boolean ownsRetry(final ICitizenData citizen, final IRequestable request)
    {
        return citizen != null && citizen.getWorkBuilding() instanceof BuildingSmeltery && request instanceof StackList supplies
          && supplies.getDescription().equals(SUPPLY_LABEL + citizen.getUUID()) && exactSupply(supplies);
    }

    public static boolean supplyRequest(final IRequest<?> request)
    {
        if (!(request.getRequest() instanceof StackList supplies) || !supplies.getDescription().startsWith(SUPPLY_LABEL)) { return false; }
        final var description = supplies.getDescription();
        if (description.length() != SUPPLY_LABEL.length() + 36 || !exactSupply(supplies)) { return false; }
        try { UUID.fromString(description.substring(SUPPLY_LABEL.length())); return true; }
        catch (final IllegalArgumentException invalid) { return false; }
    }

    private static boolean exactSupply(final StackList supplies)
    {
        return supplies.getCount() > 0 && supplies.getCount() <= NativeMetalSmelteryTeams.MAX_BATCH
          && supplies.getStacks().size() == 1 && validSupply(supplies.getStacks().getFirst().getItem())
          && supplies.getStacks().getFirst().getComponentsPatch().isEmpty();
    }

    public static List<IRequest<? extends Delivery>> separateFeed(final JobDeliveryman courier, final IRequest<? extends Delivery> first,
      final List<IRequest<? extends Delivery>> routes)
    {
        if (routes.size() <= 1) { return routes; }
        if (deliveryClaim(courier, first) != null) { return List.of(first); }
        return routes.stream().filter(route -> deliveryClaim(courier, route) == null).toList();
    }

    /** Cancel exactly the abandoned delivery and retain the Courier's actual cargo for native Warehouse dumping. */
    public static boolean returnToWarehouse(final JobDeliveryman courier)
    {
        final var current = courier.getCurrentTask();
        final var claim = deliveryClaim(courier, current);
        if (claim == null) { return false; }
        final var request = find(claim.hut(), claim.feed().request());
        final long now = claim.hut().getColony().getWorld().getGameTime();
        if (now < claim.feed().until() && request != null && ColonyLogistics.isOpen(request.getState()) && assigned(claim) != null)
        {
            return false;
        }
        final var manager = claim.hut().getColony().getRequestManager();
        if (request != null && ColonyLogistics.isOpen(request.getState())) { manager.updateRequestState(request.getId(), RequestState.CANCELLED); }
        else if (current != null && ColonyLogistics.isOpen(current.getState())) { manager.updateRequestState(current.getId(), RequestState.CANCELLED); }
        delay(claim.hut(), claim.feed(), now);
        return true;
    }

    private static void delay(final BuildingSmeltery hut, final Feed feed, final long now)
    {
        save(hut, new Feed(feed.demand(), feed.worker(), null, Items.AIR, 0, now + RETRY_DELAY, true));
    }

    private static Handoff handoff(final JobDeliveryman courier, final ItemStack stack)
    {
        final var claim = deliveryClaim(courier, courier.getCurrentTask());
        if (claim == null || claim.hut().getColony().getWorld().getGameTime() >= claim.feed().until()) { return null; }
        final var feed = claim.feed();
        if (!stack.isEmpty() && (!exact(stack, feed.item()) || stack.getCount() != feed.amount())) { return null; }
        final var pending = find(claim.hut(), feed.request());
        if (pending == null || !ColonyLogistics.isOpen(pending.getState())) { return null; }
        final var owner = assigned(claim);
        return owner == null ? null : new Handoff(feed, owner);
    }

    private static ICitizenData assigned(final DeliveryClaim claim)
    {
        return claim.hut().getModule(BuildingModules.SMELTER_WORK).getAssignedCitizen().stream().skip(1)
          .filter(citizen -> claim.feed().worker().equals(citizen.getUUID()) && citizen.getWorkBuilding() == claim.hut())
          .findFirst().orElse(null);
    }

    private static DeliveryClaim deliveryClaim(final JobDeliveryman courier, final IRequest<?> request)
    {
        final var colony = courier.getCitizen().getColony();
        if (request == null || !request.hasParent() || !(request.getRequest() instanceof Delivery delivery)
              || !(colony.getWorld() instanceof ServerLevel level)) { return null; }
        final var target = delivery.getTarget();
        if (!target.getDimension().equals(level.dimension()) || !level.isLoaded(target.getInDimensionLocation())
              || !(colony.getServerBuildingManager().getBuilding(target.getInDimensionLocation()) instanceof BuildingSmeltery hut)) { return null; }
        final var feed = feed(hut);
        if (feed == null || feed.request() == null || !feed.request().equals(request.getParent().getIdentifier())
              || !exact(delivery.getStack(), feed.item()) || delivery.getStack().getCount() != feed.amount()
              || !(courier.findWareHouse() instanceof BuildingWareHouse source) || !delivery.getStart().getDimension().equals(level.dimension())
              || !source.getContainers().contains(delivery.getStart().getInDimensionLocation())) { return null; }
        return new DeliveryClaim(hut, feed);
    }

    private static boolean together(final JobDeliveryman courier, final ICitizenData helper)
    {
        final var from = courier.getCitizen().getEntity().orElse(null);
        final var to = helper.getEntity().orElse(null);
        return from != null && to != null && from.isAlive() && to.isAlive() && from.level() == to.level() && !helper.isPaused()
          && from.distanceToSqr(to) <= REACH_SQUARED && from.hasLineOfSight(to);
    }

    private static IRequest<?> find(final BuildingSmeltery hut, final UUID token)
    {
        if (token == null) { return null; }
        try { return hut.getColony().getRequestManager().getRequestForToken(new StandardToken(token)); }
        catch (final IllegalArgumentException missing) { return null; }
    }

    private static boolean exact(final ItemStack stack, final Item item)
    {
        return stack.is(item) && stack.getComponentsPatch().isEmpty();
    }
}
