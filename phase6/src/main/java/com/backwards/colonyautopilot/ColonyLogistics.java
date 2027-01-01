// Colony Autopilot - created by Backwards - https://www.curseforge.com/members/backwards/projects - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import com.minecolonies.api.IMinecoloniesAPI;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.requestsystem.location.ILocation;
import com.minecolonies.api.colony.requestsystem.manager.IRequestManager;
import com.minecolonies.api.colony.requestsystem.request.IRequest;
import com.minecolonies.api.colony.requestsystem.request.RequestState;
import com.minecolonies.api.colony.requestsystem.requestable.IDeliverable;
import com.minecolonies.api.colony.requestsystem.requestable.Tool;
import com.minecolonies.api.colony.requestsystem.requestable.crafting.AbstractCrafting;
import com.minecolonies.api.colony.requestsystem.requestable.deliveryman.Delivery;
import com.minecolonies.api.colony.requestsystem.requestable.deliveryman.Pickup;
import com.minecolonies.api.colony.requestsystem.token.IToken;
import com.minecolonies.api.eventbus.events.colony.ColonyDeletedModEvent;
import com.minecolonies.api.eventbus.events.colony.buildings.BuildingAddedModEvent;
import com.minecolonies.api.eventbus.events.colony.buildings.BuildingConstructionModEvent;
import com.minecolonies.api.eventbus.events.colony.buildings.BuildingRemovedModEvent;
import com.minecolonies.api.eventbus.events.colony.citizens.CitizenDiedModEvent;
import com.minecolonies.api.eventbus.events.colony.citizens.CitizenJobChangedModEvent;
import com.minecolonies.api.eventbus.events.colony.citizens.CitizenRemovedModEvent;
import com.minecolonies.api.items.component.ColonyId;
import com.minecolonies.api.tileentities.AbstractTileEntityRack;
import com.minecolonies.core.colony.buildings.modules.CourierAssignmentModule;
import com.minecolonies.core.colony.buildings.modules.WarehouseRequestQueueModule;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingWareHouse;
import com.minecolonies.core.colony.jobs.JobDeliveryman;
import com.minecolonies.core.colony.requestsystem.management.IStandardRequestManager;
import com.minecolonies.core.colony.requestsystem.resolvers.core.AbstractCraftingProductionResolver;
import com.minecolonies.core.colony.requestsystem.resolvers.core.AbstractCraftingRequestResolver;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.items.IItemHandler;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.stream.Collectors;

/** A bounded view of MineColonies' real inventory and request state. */
final class ColonyLogistics
{
    private static final int REFRESH_TICKS = 200;
    private static final int OVERDUE_TICKS = 24000;
    private static final int MAX_BUILDINGS = 512;
    private static final int MAX_RACKS = 1024;
    private static final int MAX_SLOTS = 12288;
    private static final int MAX_REQUESTS = 2048;
    private static final int MAX_TOKEN_READS = 8192;
    private static final class TrackedStock
    {
        private static final List<Item> PRESET = List.of(Items.OAK_LOG, Items.OAK_PLANKS, Items.COBBLESTONE, Items.IRON_INGOT, Items.BREAD,
          Items.COAL, Items.IRON_PICKAXE, Items.IRON_AXE, Items.IRON_SHOVEL, Items.IRON_HOE);
        private static final Set<Item> MEMBERS = Set.copyOf(PRESET);
    }

    static List<Item> dashboardStock()
    {
        return TrackedStock.PRESET;
    }

    record WarehouseDelivery(String token, BlockPos warehouse, BlockPos sourceRack, BlockPos destination, ItemStack stack, int cargoDistance)
    {
        boolean matchingCargo() { return cargoDistance >= 0; }

        WarehouseDelivery
        {
            stack = stack.copy();
        }

        @Override
        public ItemStack stack()
        {
            return stack.copy();
        }
    }

    record Snapshot(int warehouseCount, int slots, int emptySlots, int partialSlots, boolean storageLimited,
                    int couriers, int loadedCouriers, int availableCouriers, int busyCouriers, int deliveries, int queuedDeliveries, int pickups,
                    int awaitingSupply, int crafting, int waitingForPlayer, int overdue, boolean requestsLimited,
                    List<WarehouseDelivery> warehouseDeliveries, List<String> toolNeeds, Routing routing, Map<Item, Integer> trackedStock)
    {
        private static final Snapshot EMPTY = new Snapshot(0, 0, 0, 0, false, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, false,
          List.of(), List.of(), Routing.EMPTY, Map.of());
    }

    record Routing(int stagedDeliveries, int unavailableRoutes, Map<LogisticsPriority, Integer> pendingRoutes)
    {
        private static final Routing EMPTY = new Routing(0, 0, Map.of());
    }

    private record Cached(long expires, Snapshot snapshot) {}

    private final Map<ColonyId, Cached> cache = new HashMap<>();

    void clear()
    {
        cache.clear();
    }

    void subscribeToMineColonies(final Consumer<IColony> onChange)
    {
        final var events = IMinecoloniesAPI.getInstance().getEventBus();
        final Consumer<IColony> invalidateAndWake = colony -> {
            invalidate(colony);
            onChange.accept(colony);
        };
        events.subscribe(BuildingAddedModEvent.class, event -> invalidateAndWake.accept(event.getColony()));
        events.subscribe(BuildingConstructionModEvent.class, event -> invalidateAndWake.accept(event.getColony()));
        events.subscribe(BuildingRemovedModEvent.class, event -> invalidateAndWake.accept(event.getColony()));
        events.subscribe(CitizenJobChangedModEvent.class, event -> invalidateAndWake.accept(event.getColony()));
        events.subscribe(CitizenDiedModEvent.class, event -> invalidateAndWake.accept(event.getColony()));
        events.subscribe(CitizenRemovedModEvent.class, event -> invalidateAndWake.accept(event.getColony()));
        events.subscribe(ColonyDeletedModEvent.class, event -> invalidate(event.getColony()));
    }

    void invalidate(final IColony colony)
    {
        cache.remove(ColonyAutopilot.colonyKey(colony));
    }

    void retainColonies(final Set<ColonyId> colonies)
    {
        cache.keySet().retainAll(colonies);
    }

    Snapshot cached(final IColony colony)
    {
        if (!(colony.getWorld() instanceof ServerLevel level) || !level.isLoaded(colony.getCenter()))
        {
            return null;
        }
        final Cached previous = cache.get(ColonyAutopilot.colonyKey(colony));
        return previous != null && level.getGameTime() <= previous.expires() + REFRESH_TICKS ? previous.snapshot() : null;
    }

    Snapshot snapshot(final IColony colony)
    {
        return inspect(colony, true);
    }

    Snapshot dashboardSnapshot(final IColony colony)
    {
        final Snapshot cached = cached(colony);
        if (cached != null || !TickBudget.has())
        {
            return cached;
        }
        TickBudget.spend(64);
        return inspect(colony, false);
    }

    long dashboardSnapshotTick(final IColony colony, final Snapshot observed, final long now)
    {
        final Cached previous = cache.get(ColonyAutopilot.colonyKey(colony));
        return previous != null && previous.snapshot() == observed ? previous.expires() - REFRESH_TICKS : now;
    }

    private Snapshot inspect(final IColony colony, final boolean trackAges)
    {
        if (!(colony.getWorld() instanceof ServerLevel level) || !level.isLoaded(colony.getCenter()))
        {
            return Snapshot.EMPTY;
        }
        final ColonyId key = ColonyAutopilot.colonyKey(colony);
        final long now = level.getGameTime();
        final Cached previous = cache.get(key);
        if (trackAges && previous != null && now < previous.expires())
        {
            return previous.snapshot();
        }

        final Storage storage = new Storage();
        final Requests requests = new Requests();
        final IRequestManager manager = colony.getRequestManager();
        int inspected = 0;
        for (final IBuilding building : colony.getServerBuildingManager().getBuildings().values())
        {
            if (inspected++ >= MAX_BUILDINGS)
            {
                storage.limited = true;
                requests.limited = true;
                break;
            }
            if (building.getBuildingLevel() <= 0 || UpgradeDirector.tornDown(building))
            {
                continue;
            }
            if (building instanceof BuildingWareHouse warehouse)
            {
                storage.inspect(level, warehouse);
                requests.inspectCouriers(warehouse);
                requests.inspectWarehouseQueue(warehouse);
            }
            if (!(manager instanceof IStandardRequestManager))
            {
                for (final var group : building.getOpenRequestsByRequestableType().values())
                {
                    if (!requests.enqueue(group))
                    {
                        break;
                    }
                }
            }
        }
        if (manager instanceof IStandardRequestManager standard)
        {
            requests.enqueue(standard.getRequestIdentitiesDataStore().getIdentities().keySet());
        }
        final ColonyGrounds grounds = trackAges ? ColonyGrounds.get(level) : ColonyGrounds.find(level);
        requests.inspect(colony, level, storage, grounds == null ? Map.of() : grounds.logisticsFirstSeen(colony.getID()), now);
        if (trackAges)
        {
            grounds.setLogisticsFirstSeen(colony.getID(), requests.firstSeen);
        }
        final Snapshot result = new Snapshot(storage.warehouses, storage.slots, storage.empty, storage.partial, storage.limited,
          requests.couriers.size(), requests.loadedCouriers, requests.availableCouriers, requests.busyCouriers, requests.deliveries, requests.queuedDeliveries,
          requests.pickups, requests.awaitingSupply, requests.crafting, requests.waitingForPlayer, requests.overdue,
          requests.limited, List.copyOf(requests.warehouseDeliveries.values()), List.copyOf(requests.toolNeeds),
          new Routing(requests.stagedDeliveries, requests.unavailableRoutes, Map.copyOf(requests.pendingRoutes)), Map.copyOf(storage.trackedStock));
        if (trackAges)
        {
            cache.put(key, new Cached(now + REFRESH_TICKS, result));
        }
        return result;
    }

    List<String> status(final IColony colony)
    {
        final List<String> result = new ArrayList<>(describe(snapshot(colony)));
        if (LogisticsPriority.enabled(colony))
        {
            result.add("Autopilot weights new Warehouse deliveries. MineColonies keeps active routes, queue aging, and distance.");
        }
        return List.copyOf(result);
    }

    static List<String> describe(final Snapshot snapshot)
    {
        final List<String> lines = new ArrayList<>();
        if (snapshot.warehouseCount() == 0 || snapshot.slots() == 0)
        {
            lines.add(snapshot.warehouseCount() == 0 ? "Logistics has no built Warehouse in the scan" : "Warehouse has no loaded rack slots");
        }
        else
        {
            lines.add("Warehouse has " + snapshot.emptySlots() + " empty of " + snapshot.slots() + " scanned slots, "
              + snapshot.partialSlots() + " occupied slots can accept more of the same item");
        }
        lines.add("Logistics has " + snapshot.couriers() + " assigned Couriers (" + snapshot.loadedCouriers() + " loaded, "
          + snapshot.availableCouriers() + " available, " + snapshot.busyCouriers() + " with queued work), " + snapshot.deliveries() + " open deliveries ("
          + snapshot.queuedDeliveries() + " in Courier queues, " + snapshot.routing().stagedDeliveries()
          + " awaiting pickup at a Warehouse, " + snapshot.overdue() + " open for at least one game day), "
          + snapshot.pickups() + " pickups");
        if (!snapshot.routing().pendingRoutes().isEmpty())
        {
            final String demand = snapshot.routing().pendingRoutes().entrySet().stream()
              .sorted(Map.Entry.comparingByKey()).map(entry -> entry.getValue() + " " + entry.getKey().label())
              .collect(Collectors.joining(", "));
            lines.add("Pending routes · " + demand);
        }
        if (snapshot.routing().unavailableRoutes() > 0)
        {
            lines.add(snapshot.routing().unavailableRoutes() + " open delivery routes have an unloaded endpoint");
        }
        if (snapshot.awaitingSupply() > 0 || snapshot.crafting() > 0 || snapshot.waitingForPlayer() > 0)
        {
            lines.add("Supply requests include " + snapshot.awaitingSupply() + " awaiting a source, " + snapshot.crafting()
              + " native crafting tasks, and " + snapshot.waitingForPlayer() + " assigned to a player");
        }
        if (!snapshot.toolNeeds().isEmpty())
        {
            lines.add("Open worker tool needs · " + String.join(", ", snapshot.toolNeeds()));
        }
        if (snapshot.storageLimited() || snapshot.requestsLimited())
        {
            lines.add("Logistics counts are partial because some storage is unloaded or the scan limit was reached");
        }
        if (snapshot.slots() > 0 && snapshot.emptySlots() == 0 && !snapshot.storageLimited())
        {
            lines.add("Warehouse has no empty slots for new item types. Consider a Warehouse upgrade or more storage");
        }
        if (snapshot.deliveries() > 0 && snapshot.couriers() == 0 && !snapshot.requestsLimited())
        {
            lines.add("Delivery queue needs a Courier assigned to a Warehouse");
        }
        else if (snapshot.deliveries() > 0 && snapshot.loadedCouriers() == 0 && !snapshot.requestsLimited())
        {
            lines.add("No assigned Courier is loaded to make deliveries");
        }
        else if (snapshot.overdue() > 0 && snapshot.couriers() > 0 && snapshot.busyCouriers() == snapshot.couriers()
                   && snapshot.queuedDeliveries() + snapshot.routing().stagedDeliveries() > snapshot.couriers() && !snapshot.requestsLimited())
        {
            lines.add("All assigned Couriers have work queued and delivery is overdue. Check routes and Courier capacity");
        }
        return List.copyOf(lines);
    }

    static Map<String, Long> firstSeen(final Map<String, Long> persisted, final Set<String> open, final long now, final boolean limited)
    {
        final Map<String, Long> result = new LinkedHashMap<>();
        for (final String token : open)
        {
            result.put(token, Math.max(0L, Math.min(now, persisted.getOrDefault(token, now))));
        }
        if (limited)
        {
            for (final Map.Entry<String, Long> old : persisted.entrySet())
            {
                if (result.size() >= MAX_REQUESTS)
                {
                    break;
                }
                result.putIfAbsent(old.getKey(), old.getValue());
            }
        }
        return result;
    }

    private static final class Storage
    {
        private final Map<BlockPos, BlockPos> warehouseBySource = new HashMap<>();
        private final Set<IItemHandler> scanned = Collections.newSetFromMap(new IdentityHashMap<>());
        private final Map<Item, Integer> trackedStock = new HashMap<>();
        private int warehouses;
        private int racks;
        private int slots;
        private int empty;
        private int partial;
        private boolean limited;

        private void inspect(final ServerLevel level, final BuildingWareHouse warehouse)
        {
            warehouses++;
            final BlockPos anchor = warehouse.getID();
            warehouseBySource.putIfAbsent(anchor, anchor);
            for (final BlockPos rack : warehouse.getContainers())
            {
                if (racks++ >= MAX_RACKS)
                {
                    limited = true;
                    break;
                }
                final BlockPos owner = warehouseBySource.putIfAbsent(rack, anchor);
                if (owner != null && !owner.equals(anchor))
                {
                    continue;
                }
                if (!level.isLoaded(rack))
                {
                    limited = true;
                }
                else if (level.getBlockEntity(rack) instanceof AbstractTileEntityRack tile)
                {
                    inspectHandler(tile.getInventory());
                }
            }
        }

        private void inspectHandler(final IItemHandler handler)
        {
            if (!scanned.add(handler))
            {
                return;
            }
            for (int slot = 0; slot < handler.getSlots(); slot++)
            {
                if (slots >= MAX_SLOTS)
                {
                    limited = true;
                    break;
                }
                slots++;
                final ItemStack stack = handler.getStackInSlot(slot);
                if (!stack.isEmpty() && TrackedStock.MEMBERS.contains(stack.getItem()))
                {
                    trackedStock.merge(stack.getItem(), stack.getCount(), Integer::sum);
                }
                if (stack.isEmpty() && handler.getSlotLimit(slot) > 0)
                {
                    empty++;
                }
                else if (!stack.isEmpty() && stack.getCount() < Math.min(stack.getMaxStackSize(), handler.getSlotLimit(slot)))
                {
                    partial++;
                }
            }
        }
    }

    private static final class Requests
    {
        private final Set<Integer> couriers = new HashSet<>();
        // Only held during this bounded scan. Receipts remain owned by native jobs.
        private final Map<IToken<?>,JobDeliveryman> heads = new HashMap<>();
        private final Set<IToken<?>> ambiguous = new HashSet<>();
        private int cargoChecks;

        private int cargoDistance(ServerLevel level, IToken<?> token, ItemStack promised, BlockPos destination) {
            var job = heads.get(token);
            if (!(job instanceof CourierMealCustody.NativeJob receipt) || ambiguous.contains(token)
                  || ++cargoChecks > 64) { return -1; }
            var parcel = receipt.colonyautopilot$observedParcel(token);
            if (parcel.isEmpty() || parcel.getCount() != promised.getCount()
                  || !ItemStack.isSameItemSameComponents(parcel,promised)) { return -1; }
            var citizen = job.getCitizen();
            if (citizen == null || citizen.getJob() != job || citizen.isPaused()
                  || citizen.getEntity().filter(e -> e.isAlive() && e.level() == level).isEmpty()
                  || citizen.getCitizenDiseaseHandler() != null && citizen.getCitizenDiseaseHandler().isSick()) { return -1; }
            var bag = citizen.getInventory();
            if (bag.getSlots() > 128) { return -1; }
            int remaining = promised.getCount();
            for (int i = 0; i < bag.getSlots(); i++) {
                var item = bag.getStackInSlot(i);
                if (ItemStack.isSameItemSameComponents(item,promised)) { remaining -= item.getCount(); }
                if (remaining <= 0) { return citizen.getEntity().map(actor -> actor.blockPosition().distManhattan(destination)).orElse(-1); }
            }
            return -1;
        }
        private final Set<IToken<?>> inQueue = new HashSet<>();
        private final Set<IToken<?>> atWarehouse = new HashSet<>();
        private final Set<IToken<?>> observed = new HashSet<>();
        private final ArrayDeque<IToken<?>> pending = new ArrayDeque<>();
        private final Map<String, WarehouseDelivery> warehouseDeliveries = new LinkedHashMap<>();
        private Map<String, Long> firstSeen;
        private int tokenReads;
        private int loadedCouriers;
        private int availableCouriers;
        private int busyCouriers;
        private int deliveries;
        private int queuedDeliveries;
        private int stagedDeliveries;
        private int unavailableRoutes;
        private int pickups;
        private int awaitingSupply;
        private int crafting;
        private int waitingForPlayer;
        private int overdue;
        private boolean limited;
        private final Set<String> toolNeeds = new LinkedHashSet<>();
        private final Map<LogisticsPriority, Integer> pendingRoutes = new EnumMap<>(LogisticsPriority.class);

        private boolean hasBudget()
        {
            return observed.size() < MAX_REQUESTS && tokenReads < MAX_TOKEN_READS;
        }

        private boolean enqueue(final Iterable<IToken<?>> tokens)
        {
            return enqueue(tokens, null);
        }

        private boolean enqueue(final Iterable<IToken<?>> tokens, final Set<IToken<?>> queue)
        {
            for (final IToken<?> token : tokens)
            {
                if (!hasBudget())
                {
                    limited = true;
                    return false;
                }
                tokenReads++;
                if (token == null)
                {
                    continue;
                }
                if (queue != null)
                {
                    queue.add(token);
                }
                if (observed.add(token))
                {
                    pending.addLast(token);
                }
            }
            return true;
        }

        private void inspectCouriers(final BuildingWareHouse warehouse)
        {
            for (final var module : warehouse.getModules(CourierAssignmentModule.class))
            {
                for (final var citizen : module.getAssignedCitizen())
                {
                    if (citizen.getJob() instanceof JobDeliveryman job && couriers.add(citizen.getId()))
                    {
                        if (citizen.getEntity().filter(entity -> entity.isAlive()).isPresent())
                        {
                            loadedCouriers++;
                            if (!citizen.isPaused() && (citizen.getCitizenDiseaseHandler() == null || !citizen.getCitizenDiseaseHandler().isSick()))
                            {
                                availableCouriers++;
                            }
                        }
                        final List<IToken<?>> tasks = job.getTaskQueue();
                        if (!tasks.isEmpty())
                        {
                            busyCouriers++;
                            if (tasks.getFirst() != null && heads.putIfAbsent(tasks.getFirst(), job) != null) {
                                ambiguous.add(tasks.getFirst());
                            }
                        }
                        enqueue(tasks, inQueue);
                    }
                }
            }
        }

        private void inspectWarehouseQueue(final BuildingWareHouse warehouse)
        {
            final WarehouseRequestQueueModule queue = warehouse.getModule(WarehouseRequestQueueModule.class);
            if (queue != null)
            {
                enqueue(queue.getMutableRequestList(), atWarehouse);
            }
        }

        private void inspect(final IColony colony, final ServerLevel level, final Storage storage,
          final Map<String, Long> saved, final long now)
        {
            final IRequestManager manager = colony.getRequestManager();
            final Set<String> deliveryIds = new LinkedHashSet<>();
            for (IToken<?> token = pending.pollFirst(); token != null; token = pending.pollFirst())
            {
                final IRequest<?> request = manager.getRequestForToken(token);
                if (request == null || !isOpen(request.getState()))
                {
                    continue;
                }
                enqueue(request.getChildren());
                switch (request.getRequest())
                {
                    case Delivery delivery ->
                    {
                        final String id = token.getIdentifier().toString();
                        if (deliveryIds.add(id))
                        {
                            deliveries++;
                            if (inQueue.contains(token))
                            {
                                queuedDeliveries++;
                            }
                            else if (atWarehouse.contains(token))
                            {
                                stagedDeliveries++;
                            }
                            if (!request.hasChildren())
                            {
                                final ILocation source = delivery.getStart();
                                final ILocation target = delivery.getTarget();
                                if (!availableEndpoint(level, source) || !availableEndpoint(level, target))
                                {
                                    unavailableRoutes++;
                                }
                                final LogisticsPriority priority = LogisticsPriority.classify(manager, request, target.getInDimensionLocation());
                                pendingRoutes.merge(priority, 1, Integer::sum);
                                final BlockPos rack = source.getInDimensionLocation();
                                final BlockPos warehouse = storage.warehouseBySource.get(rack);
                                final ItemStack stack = delivery.getStack();
                                if (warehouse != null && level.dimension().equals(source.getDimension())
                                      && level.dimension().equals(target.getDimension()) && !stack.isEmpty())
                                {
                                    warehouseDeliveries.put(id, new WarehouseDelivery(id, warehouse, rack,
                                      target.getInDimensionLocation(), stack,
                                      token.equals(request.getId()) && request.getState() == RequestState.IN_PROGRESS
                                      && level.isLoaded(rack) && level.isLoaded(target.getInDimensionLocation())
                                      ? cargoDistance(level,token,stack,target.getInDimensionLocation()) : -1));
                                }
                            }
                        }
                    }
                    case Pickup pickup -> pickups++;
                    case AbstractCrafting craft -> crafting++;
                    case Tool tool ->
                    {
                        if (!tool.isArmor() && toolNeeds.size() < 4)
                        {
                            toolNeeds.add(tool.getEquipmentType().getRegistryName().getPath() + " (tier "
                              + tool.getMinLevel() + "–" + tool.getMaxLevel() + ")");
                        }
                        classifySupply(manager, request, token);
                    }
                    case IDeliverable item -> classifySupply(manager, request, token);
                    default -> { }
                }
            }
            firstSeen = firstSeen(saved, deliveryIds, now, limited);
            overdue = (int) deliveryIds.stream().filter(token -> now - firstSeen.get(token) >= OVERDUE_TICKS).count();
        }

        private static boolean availableEndpoint(final ServerLevel level, final ILocation location)
        {
            final ServerLevel destination = level.getServer().getLevel(location.getDimension());
            return destination != null && destination.isLoaded(location.getInDimensionLocation());
        }

        private void classifySupply(final IRequestManager manager, final IRequest<?> request, final IToken<?> token)
        {
            if (request.getState() == RequestState.FOLLOWUP_IN_PROGRESS || request.hasChildren())
            {
                // Classify the actual crafting and delivery children separately.
                return;
            }
            if (request.getState() != RequestState.ASSIGNED && request.getState() != RequestState.IN_PROGRESS)
            {
                awaitingSupply++;
                return;
            }
            try
            {
                final var resolver = manager.getResolverForRequest(token);
                if (resolver != null && resolver.equals(manager.getPlayerResolver()))
                {
                    waitingForPlayer++;
                    return;
                }
                if (resolver instanceof AbstractCraftingProductionResolver || resolver instanceof AbstractCraftingRequestResolver)
                {
                    crafting++;
                    return;
                }
            }
            catch (final IllegalArgumentException unresolved)
            {
                // MineColonies throws if a token has no current resolver assignment.
            }
            awaitingSupply++;
        }
    }

    static boolean isOpen(final RequestState state)
    {
        return switch (state)
        {
            case CREATED, REPORTED, ASSIGNING, ASSIGNED, IN_PROGRESS, FOLLOWUP_IN_PROGRESS -> true;
            default -> false;
        };
    }
}
