// Colony Autopilot - GPL-3.0
package com.backwards.colonyautopilot;

import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.permissions.Action;
import com.minecolonies.api.colony.requestsystem.request.IRequest;
import com.minecolonies.api.colony.requestsystem.request.RequestState;
import com.minecolonies.api.colony.requestsystem.requestable.IDeliverable;
import com.minecolonies.api.colony.requestsystem.requestable.Stack;
import com.minecolonies.api.colony.requestsystem.requestable.deliveryman.Delivery;
import com.minecolonies.api.colony.requestsystem.requestable.deliveryman.Pickup;
import com.minecolonies.api.colony.requestsystem.token.IToken;
import com.minecolonies.core.colony.buildings.modules.MinimumStockModule;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingBuilder;
import com.minecolonies.core.colony.jobs.AbstractJobCrafter;
import com.minecolonies.core.colony.jobs.JobBuilder;
import com.minecolonies.core.colony.requestsystem.management.IStandardRequestManager;
import com.minecolonies.core.tileentities.TileEntityRack;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.items.IItemHandler;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;

/** A receipt for an existing, uncommitted part of the current native Builder request. */
public final class BuilderBillReceipt
{
    private static final int MAX_REQUESTS = 512, MAX_ASSIGNMENTS = 1024, MAX_BUILDINGS = 64, MAX_CITIZENS = 64;
    private static final int MAX_CONTAINERS = 12, MAX_SLOTS = 4096, MAX_BILL = 512;

    private BuilderBillReceipt() {}

    /** Prefer a dry work position with a short walk back up the excavation.
     * MineColonies still owns the path and all reach and placement checks. */
    public static BlockPos mineLedge(com.minecolonies.core.entity.ai.workers.builder.EntityAIStructureBuilder ai,
                                     BlockPos target, BlockPos current) {
        var actor = ai.getWorker();
        var person = actor.getCitizenData();
        if (person == null || !(actor.level() instanceof ServerLevel level) || !level.getServer().isSameThread()
              || !(person.getJob() instanceof JobBuilder job) || job.getWorkerAI() != ai
              || !(person.getWorkBuilding() instanceof BuildingBuilder hut) || !hut.hasWorkOrder()
              || hut.getManualMode() || hut.isDeconstructed() || !actor.isAlive()
              || hut.getAllAssignedCitizen().size() != 1 || !hut.getAllAssignedCitizen().contains(person)
              || person.isPaused() || person.isAsleep() || person.isChild() || person.getCitizenDiseaseHandler().isSick()) { return current; }
        var order = hut.getWorkOrder();
        var colony = hut.getColony();
        var home = order.getLocation();
        if (target.getY() >= home.getY() || target.getY() < home.getY() - 7
              || order.getTargetLevel() != 1 || order.getWorkOrderType() != com.minecolonies.api.colony.workorders.WorkOrderType.BUILD
              || !hut.getID().equals(order.getClaimedBy()) || colony.getWorkManager().getWorkOrder(order.getID()) != order
              || !(colony.getServerBuildingManager().getBuilding(home) instanceof com.minecolonies.core.colony.buildings.workerbuildings.BuildingMiner mine)
              || mine.isDeconstructed() || mine.getBuildingLevel() != 0 || !AutopilotConfig.masterOn()
              || !AdaptiveDevelopment.enabled(colony) || GovernorSettings.mode(colony) != GovernorSettings.Mode.AUTO
              || WorkforceDirector.protectedEmployment(colony, person) || CareerDirector.training(person)
              || !permitted(colony, level, home) || !permitted(colony, level, target)) { return current; }

        // Native walkToConstructionSite reuses a work position. Prefer that
        // position when it is already above the shaft and still supported.
        if (current != null && (target.getX() != current.getX() || target.getZ() != current.getZ())
              && current.getY() >= home.getY() - 3 && current.distSqr(target) <= 25
              && WorkstationWalk.standable(level, current) && exit(level, current, home.getY())
              && !besideDrop(level, current) && permitted(colony, level, current)) { return current; }
        BlockPos best = null;
        double score = Double.MAX_VALUE;
        for (int y = Math.max(home.getY() - 3, target.getY()); y <= Math.min(home.getY(), target.getY() + 4); y++) {
            for (int dx = -4; dx <= 4; dx++) {
                for (int dz = -4; dz <= 4; dz++) {
                    if (dx == 0 && dz == 0) { continue; }
                    BlockPos at = target.offset(dx, y - target.getY(), dz);
                    double distance = at.distSqr(target);
                    if (distance > 25 || distance >= score || !WorkstationWalk.standable(level, at)) { continue; }
                    // Native paths can cut a corner at a shaft lip. Prefer a
                    // backstep on supported ground within the same reach.
                    double cost = distance + (home.getY() - y) * 4 + (besideDrop(level, at) ? 50 : 0);
                    if (cost >= score || !exit(level, at, home.getY()) || !permitted(colony, level, at)) { continue; }
                    score = cost;
                    best = at;
                }
            }
        }
        if (best != null) {
            ColonyAutopilot.LOGGER.debug("Mine order {} approaching {} from access steps at {}", order.getID(), target, best);
        }
        return best == null ? current : best;
    }

    private static boolean besideDrop(ServerLevel level, BlockPos feet) {
        for (var side : net.minecraft.core.Direction.Plane.HORIZONTAL) {
            var peer = feet.relative(side);
            if (HousingCommutes.headroom(level, peer) && HousingCommutes.headroom(level, peer.below())
                  && HousingCommutes.headroom(level, peer.below(2))) { return true; }
        }
        return false;
    }

    private static boolean exit(ServerLevel level, BlockPos feet, int surface) {
        if (feet.getY() >= surface) { return true; }
        if (!HousingCommutes.headroom(level, feet.above(2))) { return false; }
        for (var side : net.minecraft.core.Direction.Plane.HORIZONTAL) {
            var next = feet.relative(side).above();
            if (WorkstationWalk.standable(level, next) && exit(level, next, surface)) { return true; }
        }
        return false;
    }

    static ItemStack acknowledge(final IColony colony, final BuildingBuilder builder, final IToken<?> token)
    {
        final ItemStack receipt = available(colony, builder, token);
        // Every observation is synchronous on the server thread. Recheck the
        // original ownership and paid quantity immediately before completion.
        if (receipt.isEmpty() || !ItemStack.matches(receipt, available(colony, builder, token))) { return ItemStack.EMPTY; }
        // Native OVERRULED completes this same leaf token. It cancels children,
        // so available() rejects every non-leaf and every native alternate owner.
        // Only the actual receipt is recorded; no inventory or bill is changed.
        colony.getRequestManager().overruleRequest(token, receipt);
        return receipt;
    }

    private static ItemStack available(final IColony colony, final BuildingBuilder builder, final IToken<?> token)
    {
        if (!(colony.getWorld() instanceof ServerLevel level)
              || !(colony.getRequestManager() instanceof IStandardRequestManager manager)
              || !AutopilotConfig.masterOn() || !AutopilotConfig.hutProcurement(colony) || GovernorSettings.mode(colony) != GovernorSettings.Mode.AUTO
              || !GovernorSettings.permits(colony, StrategicPolicy.Category.SPENDING)
              || builder.isDeconstructed() || builder.getManualMode() || !builder.hasWorkOrder()
              || colony.getServerBuildingManager().getBuilding(builder.getID()) != builder
              || colony.getWorkManager().getWorkOrder(builder.getWorkOrder().getID()) != builder.getWorkOrder()
              || !builder.getID().equals(builder.getWorkOrder().getClaimedBy())
              || !permitted(colony, level, builder.getID()) || !permitted(colony, level, builder.getWorkOrder().getLocation())
              || !bounded(colony, manager)) { return ItemStack.EMPTY; }

        final var request = manager.getRequestForToken(token);
        final var citizen = builder.getCitizenForRequest(token).orElse(null);
        if (request == null || request.getRequest().getClass() != Stack.class || request.getState() != RequestState.IN_PROGRESS
              || request.hasParent() || !request.getChildren().isEmpty() || !request.getDeliveries().isEmpty()
              || !request.getRequester().getId().equals(builder.getRequester().getId())
              || !request.getRequester().getLocation().equals(builder.getLocation())
              || citizen == null || citizen.getWorkBuilding() != builder || citizen.isRequestAsync(token)
              || !builder.getAllAssignedCitizen().contains(citizen) || !builder.hasOpenSyncRequest(citizen)
              || !builder.getOpenRequestsOfType(citizen.getId(), com.google.common.reflect.TypeToken.of(Stack.class)).contains(request)
              || !(citizen.getJob() instanceof JobBuilder job) || job.getWorkerAI() == null
              || job.getWorkerAI().getState() != com.minecolonies.api.entity.ai.statemachine.states.AIWorkerState.NEEDS_ITEM
              || citizen.isPaused() || citizen.isChild() || citizen.isAsleep()
              || WorkforceDirector.protectedEmployment(colony, citizen) || CareerDirector.training(citizen)
              || citizen.getEntity().isEmpty()) { return ItemStack.EMPTY; }
        final var actor = citizen.getEntity().orElseThrow();
        if (!actor.isAlive() || actor.level() != level || HutRecipeProcurement.onDelivery(actor)
              || FoundingTimber.carrying(actor) || FoundingFood.hasSupplyErrand(actor, level.getGameTime())) { return ItemStack.EMPTY; }
        final var wanted = (Stack) request.getRequest();
        final var exact = wanted.getStack();
        if (exact.isEmpty() || !wanted.canBeResolvedByBuilding() || wanted.getCount() < 1
              || wanted.getMinimumCount() < 1 || !assignedOnlyToFallback(manager, token)) { return ItemStack.EMPTY; }
        if (builder.getNeededResources().size() > MAX_BILL) { return ItemStack.EMPTY; }
        long remaining = 0;
        for (final var line : builder.getNeededResources().values())
        {
            if (line.getAmount() > 0 && ItemStack.isSameItemSameComponents(exact, line.getItemStack())) { remaining += line.getAmount(); }
        }
        final int limit = (int) Math.min(Math.min(remaining, wanted.getCount()), exact.getMaxStackSize());
        if (limit < wanted.getMinimumCount()) { return ItemStack.EMPTY; }

        if (builder.getContainers().size() > MAX_CONTAINERS) { return ItemStack.EMPTY; }
        final var positions = java.util.stream.Stream.concat(java.util.stream.Stream.of(builder.getID()), builder.getContainers().stream())
          .distinct().sorted().toList();
        if (positions.size() > MAX_CONTAINERS) { return ItemStack.EMPTY; }
        final Set<IItemHandler> unique = Collections.newSetFromMap(new IdentityHashMap<>());
        final List<IItemHandler> handlers = new ArrayList<>();
        if (citizen.getInventory() == null) { return ItemStack.EMPTY; }
        unique.add(citizen.getInventory()); handlers.add(citizen.getInventory());
        for (final BlockPos at : positions)
        {
            if (!permitted(colony, level, at) || !(level.getBlockEntity(at) instanceof TileEntityRack rack)
                  || !rack.getPersistentData().getCompound(HutRecipeProcurement.NATIVE_DELIVERY_OWNERS).isEmpty()) { return ItemStack.EMPTY; }
            if (unique.add(rack.getInventory())) { handlers.add(rack.getInventory()); }
        }
        long held = 0, slots = 0;
        for (final var handler : handlers)
        {
            if ((slots += handler.getSlots()) > MAX_SLOTS) { return ItemStack.EMPTY; }
            for (int slot = 0; slot < handler.getSlots(); slot++)
            {
                final var stack = handler.getStackInSlot(slot);
                if (wanted.matches(stack) && ItemStack.isSameItemSameComponents(exact, stack)) { held += stack.getCount(); }
            }
        }
        final long reserved = reservations(colony, manager, builder, request, exact, positions);
        if (reserved < 0 || held - reserved < wanted.getMinimumCount()) { return ItemStack.EMPTY; }
        return exact.copyWithCount((int) Math.min(limit, held - reserved));
    }

    private static boolean assignedOnlyToFallback(final IStandardRequestManager manager, final IToken<?> token)
    {
        final var player = manager.getPlayerResolver(); final var retry = manager.getRetryingRequestResolver();
        final boolean byPlayer = player.getAllAssignedRequests().contains(token), byRetry = retry.getAllAssignedRequests().contains(token);
        if (byPlayer == byRetry) { return false; }
        final var resolver = byPlayer ? player : retry;
        final var owners = manager.getRequestResolverRequestAssignmentDataStore().getAssignments().entrySet().stream()
          .filter(entry -> entry.getValue().contains(token)).map(java.util.Map.Entry::getKey).toList();
        return owners.size() == 1 && owners.getFirst().equals(resolver.getId())
          && manager.getRequestResolverIdentitiesDataStore().getIdentities().get(owners.getFirst()) == resolver
          && manager.getResolverForRequest(token) == resolver;
    }

    /** Negative means that complete ownership cannot be proved within this bound. */
    @SuppressWarnings("unchecked")
    private static long reservations(final IColony colony, final IStandardRequestManager manager, final BuildingBuilder builder,
      final IRequest<?> excluded, final ItemStack exact, final List<BlockPos> positions)
    {
        // Use the complete authoritative registry, including completed receipts
        // and deliveries whose source is another building. A matching alternate
        // contract is a hold, not stock this recovery is allowed to reassign.
        for (final var other : manager.getRequestIdentitiesDataStore().getIdentities().values())
        {
            if (other.getId().equals(excluded.getId())) { continue; }
            if (other.getChildren().size() > MAX_REQUESTS || other.getDeliveries().size() > MAX_REQUESTS) { return -1; }
            final var state = other.getState();
            // RESOLVED, OVERRULED and FINALIZING can still own unreceived
            // output. Cancellation/failure is settled only without a remaining
            // output or child cleanup contract; RECEIVED is the native receipt.
            if (state == RequestState.RECEIVED || (state == RequestState.CANCELLED || state == RequestState.FAILED)
                  && other.getChildren().isEmpty() && other.getDeliveries().isEmpty()) { continue; }
            if (other.getRequest() instanceof IDeliverable demand && demand.matches(exact)
                  || other.getRequest() instanceof Delivery delivery && ItemStack.isSameItemSameComponents(delivery.getStack(), exact)
                  || other.getDeliveries().stream().anyMatch(stack -> ItemStack.isSameItemSameComponents(stack, exact))
                  || other.getRequest() instanceof Pickup && other.getRequester().getLocation().equals(builder.getLocation())) { return -1; }
        }
        long reserved = 0;
        for (final var building : colony.getServerBuildingManager().getBuildings().values())
        {
            // These are native recipe/input reservations, not cached available
            // quantities. Counting all buildings is conservative if their stock
            // pools overlap; it never lets a second job spend the same promise.
            final var nativeReservations = building.reservedStacksExcluding((IRequest<? extends IDeliverable>) excluded);
            if (nativeReservations.size() > MAX_REQUESTS) { return -1; }
            for (final var entry : nativeReservations.entrySet())
            {
                if (entry.getValue() < 0) { return -1; }
                if (ItemStack.isSameItemSameComponents(entry.getKey().getItemStack(), exact)) { reserved += entry.getValue(); }
            }
            if (building == builder)
            {
                for (final var stock : building.getModules(MinimumStockModule.class))
                {
                    if (stock.isStocked(exact)) { return -1; }
                }
            }
            else if (positions.stream().anyMatch(pos -> pos.equals(building.getID()) || building.getContainers().contains(pos))) { return -1; }
        }
        for (final var other : colony.getCitizenManager().getCitizens())
        {
            if (other.getEntity().isEmpty()) { return -1; }
            final var actor = other.getEntity().orElseThrow();
            // Pending Autopilot parcels have their own source/arrival authority.
            // Defer rather than interpret their private reservation lifecycle.
            if (HutRecipeProcurement.onDelivery(actor) || FoundingTimber.carrying(actor)) { return -1; }
        }
        return reserved;
    }

    private static boolean bounded(final IColony colony, final IStandardRequestManager manager)
    {
        if (colony.getServerBuildingManager().getBuildings().size() > MAX_BUILDINGS
              || colony.getCitizenManager().getCitizens().size() > MAX_CITIZENS
              || manager.getRequestIdentitiesDataStore().getIdentities().size() > MAX_REQUESTS
              || manager.getRequestResolverIdentitiesDataStore().getIdentities().size() > MAX_REQUESTS) { return false; }
        final var assignments = manager.getRequestResolverRequestAssignmentDataStore().getAssignments();
        if (assignments.size() > MAX_REQUESTS) { return false; }
        long size = 0;
        for (final var tokens : assignments.values())
        {
            if (tokens.size() > MAX_REQUESTS || (size += tokens.size()) > MAX_ASSIGNMENTS) { return false; }
        }
        for (final var citizen : colony.getCitizenManager().getCitizens())
        {
            if (citizen.getJob() instanceof AbstractJobCrafter crafter
                  && (crafter.getAssignedTasks().size() > MAX_REQUESTS || crafter.getTaskQueue().size() > MAX_REQUESTS)) { return false; }
        }
        for (final var building : colony.getServerBuildingManager().getBuildings().values())
        {
            if (building.getContainers().size() > MAX_CONTAINERS) { return false; }
        }
        return true;
    }

    private static boolean permitted(final IColony colony, final ServerLevel level, final BlockPos at)
    {
        return level.isLoaded(at) && !DashboardSiteSettings.protectedBuilding(colony, at)
          && colony.getPermissions().hasPermission(colony.getPermissions().getRankOwner(), Action.MANAGE_HUTS)
          && colony.getPermissions().hasPermission(colony.getPermissions().getRankOwner(), Action.OPEN_CONTAINER)
          && colony.getPermissions().hasPermission(colony.getPermissions().getRankOwner(), Action.RIGHTCLICK_BLOCK)
          && HutRecipeProcurement.allowed(colony, level, at, null, ProtectedZones.footprintsFor(colony));
    }
}
