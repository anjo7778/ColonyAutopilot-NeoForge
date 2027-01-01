// Colony Autopilot - GPL-3.0
package com.backwards.colonyautopilot;

import com.google.common.reflect.TypeToken;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.permissions.Action;
import com.minecolonies.api.colony.requestsystem.request.IRequest;
import com.minecolonies.api.colony.requestsystem.request.RequestState;
import com.minecolonies.api.colony.requestsystem.requestable.IDeliverable;
import com.minecolonies.api.colony.requestsystem.requestable.deliveryman.Delivery;
import com.minecolonies.api.colony.requestsystem.requestable.deliveryman.Pickup;
import com.minecolonies.api.crafting.ItemStorage;
import com.minecolonies.core.colony.buildings.AbstractBuildingStructureBuilder;
import com.minecolonies.core.colony.buildings.modules.BuildingModules;
import com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingWareHouse;
import com.minecolonies.core.colony.jobs.JobDeliveryman;
import com.minecolonies.core.colony.requestsystem.management.IStandardRequestManager;
import com.minecolonies.core.entity.ai.workers.service.EntityAIWorkDeliveryman;
import com.minecolonies.core.tileentities.TileEntityRack;
import com.minecolonies.core.util.BuildingUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;

/** Bounded native transport of already collected policy stock. It never promises future gathering. */
public final class StockPolicyPickup
{
    private static final String RECORD = "colonyautopilot:stock_policy_pickup";
    private static final TypeToken<Pickup> PICKUP = TypeToken.of(Pickup.class);
    private static final int MAX_BUILDINGS = 512;
    private static final int MAX_CITIZENS = 512;
    private static final int MAX_REQUESTS = 2048;
    private static final int MAX_GRAPH_ENTRIES = 8192;
    private static final int MAX_CONTAINERS = 128;
    private static final int MAX_SLOTS = 4096;
    private static ColonyEconomy economy;

    private StockPolicyPickup() {}

    static void useEconomy(final ColonyEconomy value) { economy = value; }

    /**
     * Transport uses the Warehouse deficit, not room below the physical ceiling:
     * these items are already included in that ceiling. Return only a conservative
     * incoming-transport allowance, never a native delivery receipt.
     */
    static int review(final IColony colony, final ItemStack sample, final FiniteStockPolicy.Band band,
      final int available, final int planned, final boolean replenishing)
    {
        if (!(colony.getWorld() instanceof ServerLevel level) || !bounded(colony)) { return 0; }
        final int pending = pending(colony, sample, null);
        final int carried = carried(colony, sample);
        final int incoming = saturatedAdd(pending, carried);
        final int deficit = (int) Math.max(0L, (long) band.target() - available - planned - incoming);
        if (!replenishing || deficit == 0 || !authorized(colony) || claimed(colony, sample)) { return incoming; }
        for (final IBuilding source : colony.getServerBuildingManager().getBuildings().values().stream()
          .sorted(Comparator.comparing(IBuilding::getID)).toList())
        {
            if (!supplier(colony, source) || !pickups(source).isEmpty()) { continue; }
            final int room = receivingRoom(colony, source.getID(), sample, Math.min(64, Math.min(sample.getMaxStackSize(), deficit)));
            if (room == 0) { continue; }
            final int amount = Math.min(room, exportable(source, sample));
            if (amount <= 0 || !source.createPickupRequest(amount, false)) { continue; }
            final var requests = pickups(source);
            if (requests.size() != 1) { return incoming; }
            final var request = requests.getFirst();
            if (!(request.getRequest() instanceof Pickup) || request.hasParent()
                  || !request.getRequester().getId().equals(source.getRequester().getId())) { return incoming; }
            final var data = new CompoundTag();
            data.putString("request", request.getId().getIdentifier().toString());
            data.putString("item", BuiltInRegistries.ITEM.getKey(sample.getItem()).toString());
            data.putInt("colony", colony.getID());
            data.putLong("source", source.getID().asLong());
            data.putInt("limit", amount);
            data.putInt("remaining", amount);
            final var anchor = (TileEntityRack) level.getBlockEntity(source.getID());
            anchor.getPersistentData().put(RECORD, data);
            anchor.setChanged();
            return saturatedAdd(incoming, amount);
        }
        return incoming;
    }

    /** Native keep rules run first. Only the exact policy-owned current Pickup is restricted. */
    public static int allowance(final JobDeliveryman courier, final IBuilding source, final ItemStack offered,
      final int nativeAllowance)
    {
        final var data = bound(courier, source);
        if (data == null) { return nativeAllowance; }
        final var colony = source.getColony();
        final var sample = sample(data);
        if (nativeAllowance <= 0 || sample.isEmpty() || !StockPolicyInventory.matches(sample, offered)
              || !authorized(colony) || !bounded(colony) || !supplier(colony, source)
              || !valid(data, source) || !current(courier, source, data) || claimed(colony, sample) || economy == null) { return 0; }
        final var policies = FiniteStockPolicy.reconcile(ColonyGrounds.get((ServerLevel) colony.getWorld()).stockPolicies(colony.getID()).values());
        final var current = policies.get(data.getString("item"));
        if (current == null) { return 0; }
        final var band = economy.pickupPolicyBand(colony, sample, current);
        final int ready = economy.readyPolicyStock(colony, sample);
        if (ready < 0) { return 0; }
        final int deficit = (int) Math.max(0L, (long) band.target() - ready - carried(colony, sample)
          - pending(colony, sample, data.getString("request")));
        final var receiver = courier.findWareHouse();
        if (!(receiver instanceof BuildingWareHouse warehouse) || !warehouse(colony, warehouse, source.getID())
              || !warehouse.getModule(BuildingModules.WAREHOUSE_COURIERS).hasAssignedCitizen(courier.getCitizen())
              || !automaticCourier(colony, courier, source.getID())) { return 0; }
        final int limit = Math.min(Math.min(nativeAllowance, data.getInt("remaining")), deficit);
        return limit <= 0 ? 0 : Math.min(limit, ResearchSupplyRequests.freeRackSpace(colony, warehouse, sample, limit));
    }

    /** Simulated extraction cannot spend the persisted limit; charge only the real returned stack. */
    public static void extracted(final JobDeliveryman courier, final IBuilding source, final ItemStack extracted,
      final boolean simulate)
    {
        if (simulate || extracted.isEmpty()) { return; }
        final var data = bound(courier, source);
        if (data == null || !valid(data, source) || !StockPolicyInventory.matches(sample(data), extracted)) { return; }
        data.putInt("remaining", Math.max(0, data.getInt("remaining") - extracted.getCount()));
        ((TileEntityRack) source.getColony().getWorld().getBlockEntity(source.getID())).setChanged();
    }

    private static CompoundTag bound(final JobDeliveryman courier, final IBuilding source)
    {
        if (courier == null || source == null || courier.getColony() != source.getColony()
              || !(source.getColony().getWorld() instanceof ServerLevel level) || !level.isLoaded(source.getID())
              || !(level.getBlockEntity(source.getID()) instanceof TileEntityRack anchor)) { return null; }
        final var data = anchor.getPersistentData().getCompound(RECORD);
        final var queue = courier.getTaskQueue();
        if (data.isEmpty() || queue.isEmpty() || !data.getString("request").equals(queue.getFirst().getIdentifier().toString())) { return null; }
        // Recognition is by the exact saved token. If that owned request later
        // becomes invalid, current() must hold it instead of granting a generic sweep.
        return data;
    }

    private static boolean current(final JobDeliveryman courier, final IBuilding source, final CompoundTag data)
    {
        final var queue = courier.getTaskQueue();
        if (queue.isEmpty() || !data.getString("request").equals(queue.getFirst().getIdentifier().toString())) { return false; }
        final var request = source.getColony().getRequestManager().getRequestForToken(queue.getFirst());
        return request != null && request.getRequest() instanceof Pickup && !request.hasParent()
          && ColonyLogistics.isOpen(request.getState()) && request.getChildren().isEmpty() && request.getDeliveries().isEmpty()
          && request.getRequester().getId().equals(source.getRequester().getId())
          && request.getRequester().getLocation().equals(source.getLocation());
    }

    private static boolean valid(final CompoundTag data, final IBuilding source)
    {
        return data.getInt("colony") == source.getColony().getID() && data.getLong("source") == source.getID().asLong()
          && data.getInt("limit") > 0 && data.getInt("limit") <= 64 && data.getInt("remaining") >= 0
          && data.getInt("remaining") <= data.getInt("limit");
    }

    private static ItemStack sample(final CompoundTag data)
    {
        final var id = ResourceLocation.tryParse(data.getString("item"));
        final var item = id == null ? Items.AIR : BuiltInRegistries.ITEM.getOptional(id).orElse(Items.AIR);
        return item == Items.AIR ? ItemStack.EMPTY : new ItemStack(item);
    }

    private static int pending(final IColony colony, final ItemStack sample, final String except)
    {
        int pending = 0;
        final var level = colony.getWorld();
        for (final var source : colony.getServerBuildingManager().getBuildings().values())
        {
            if (!level.isLoaded(source.getID()) || !(level.getBlockEntity(source.getID()) instanceof TileEntityRack anchor)) { continue; }
            final var data = anchor.getPersistentData().getCompound(RECORD);
            if (!valid(data, source) || data.getString("request").equals(except)
                  || !StockPolicyInventory.matches(sample, sample(data))) { continue; }
            final boolean live = pickups(source).stream().anyMatch(request -> !settled(request)
              && request.getId().getIdentifier().toString().equals(data.getString("request"))
              && request.getRequester().getId().equals(source.getRequester().getId()));
            if (live) { pending = saturatedAdd(pending, data.getInt("remaining")); }
        }
        return pending;
    }

    private static int carried(final IColony colony, final ItemStack sample)
    {
        int total = 0;
        for (final var citizen : colony.getCitizenManager().getCitizens())
        {
            if (!(citizen.getJob() instanceof JobDeliveryman)) { continue; }
            final var bag = citizen.getInventory();
            for (int slot = 0; slot < bag.getSlots(); slot++)
            {
                final var stack = bag.getStackInSlot(slot);
                if (StockPolicyInventory.matches(sample, stack)) { total = saturatedAdd(total, stack.getCount()); }
            }
        }
        // Actual Courier inventory only blocks duplicate optional planning. This
        // neither transfers ownership of another request nor acknowledges cargo.
        return total;
    }

    private static boolean authorized(final IColony colony)
    {
        return AutopilotConfig.masterOn() && AutopilotConfig.productionPlanning(colony)
          && GovernorSettings.mode(colony) == GovernorSettings.Mode.AUTO
          && GovernorSettings.permits(colony, StrategicPolicy.Category.SPENDING)
          && colony.getPermissions().hasPermission(colony.getPermissions().getRankOwner(), Action.MANAGE_HUTS)
          && colony.getPermissions().hasPermission(colony.getPermissions().getRankOwner(), Action.OPEN_CONTAINER)
          && colony.getPermissions().hasPermission(colony.getPermissions().getRankOwner(), Action.RIGHTCLICK_BLOCK);
    }

    private static boolean supplier(final IColony colony, final IBuilding source)
    {
        if (source instanceof BuildingWareHouse || source instanceof AbstractBuildingStructureBuilder
              || source.getPickUpPriority() <= 0 || !endpoint(colony, source)) { return false; }
        final var seats = source.getModules(WorkerBuildingModule.class);
        return !seats.isEmpty() && seats.stream().allMatch(seat -> BuildingUtils.canAutoHire(source, seat.getHiringMode(), seat.getJobEntry()))
          && !source.getAllAssignedCitizen().isEmpty()
          && source.getAllAssignedCitizen().stream().allMatch(citizen -> !citizen.isPaused()
            && !WorkforceDirector.protectedEmployment(colony, citizen) && !CareerDirector.training(citizen)
            && ProviderMilitary.changeHold(citizen, com.backwards.colonyautopilot.api.MilitaryApi.CitizenOperation.ECONOMIC_WORK,
              citizen.getJob() == null ? null : citizen.getJob().getJobRegistryEntry().getKey(), source.getID()) == null
            && citizen.getEntity().filter(entity -> entity.isAlive()).isPresent());
    }

    private static boolean automaticCourier(final IColony colony, final JobDeliveryman courier, final BlockPos target)
    {
        final var citizen = courier.getCitizen();
        final var hut = citizen.getWorkBuilding();
        return hut != null && endpoint(colony, hut) && !citizen.isPaused()
          && !WorkforceDirector.protectedEmployment(colony, citizen) && !CareerDirector.training(citizen)
          && ProviderMilitary.changeHold(citizen, com.backwards.colonyautopilot.api.MilitaryApi.CitizenOperation.ECONOMIC_WORK,
            courier.getJobRegistryEntry().getKey(), target) == null
          && hut.getModules(WorkerBuildingModule.class).stream().anyMatch(seat -> seat.hasAssignedCitizen(citizen)
            && BuildingUtils.canAutoHire(hut, seat.getHiringMode(), seat.getJobEntry()));
    }

    private static boolean warehouse(final IColony colony, final BuildingWareHouse warehouse, final BlockPos pickup)
    {
        return endpoint(colony, warehouse) && !warehouse.getModule(BuildingModules.WAREHOUSE_COURIERS).getAssignedCitizen().isEmpty()
          && warehouse.getModule(BuildingModules.WAREHOUSE_COURIERS).getAssignedCitizen().stream()
            .allMatch(citizen -> citizen.getJob() instanceof JobDeliveryman courier && automaticCourier(colony, courier, pickup));
    }

    private static int receivingRoom(final IColony colony, final BlockPos pickup, final ItemStack sample, final int limit)
    {
        int room = limit;
        boolean receiver = false;
        for (final var candidate : colony.getServerBuildingManager().getBuildings().values())
        {
            if (!(candidate instanceof BuildingWareHouse warehouse)
                  || warehouse.getModule(BuildingModules.WAREHOUSE_COURIERS).getAssignedCitizen().isEmpty()) { continue; }
            // Native resolver chooses its own Warehouse. Every possible receiver
            // must be authorized; no forced route or replacement resolver is added.
            if (!warehouse(colony, warehouse, pickup)) { return 0; }
            receiver = true;
            room = Math.min(room, ResearchSupplyRequests.freeRackSpace(colony, warehouse, sample, room));
        }
        return receiver ? room : 0;
    }

    static boolean canRouteStudyCost(IColony colony, IBuilding source, ItemStack sample) {
        return authorized(colony) && bounded(colony) && endpoint(colony, source) && source.getPickUpPriority() > 0
          && !claimed(colony, sample) && carried(colony, sample) == 0 && receivingRoom(colony, source.getID(), sample, 1) > 0;
    }

    /** Transport only receipt-backed goods from a real provider depot to the named warehouse. */
    static int collectDeposited(IColony colony, IBuilding receiver, BlockPos depot, ItemStack sample, int count) {
        if (!(colony.getWorld() instanceof ServerLevel level) || !(receiver instanceof BuildingWareHouse warehouse)
              || !bounded(colony) || !endpoint(colony, receiver)
              || warehouse.getModule(BuildingModules.WAREHOUSE_COURIERS).getAssignedCitizen().isEmpty()) { return 0; }
        var source = colony.getServerBuildingManager().getBuilding(depot);
        if (source == receiver || !endpoint(colony, source) || source.getPickUpPriority() <= 0) { return 0; }
        int limit = Math.min(exportable(source, sample), ResearchSupplyRequests.freeRackSpace(colony, receiver, sample, count));
        if (limit <= 0) { return 0; }
        var positions = new java.util.TreeSet<BlockPos>(source.getContainers());
        positions.add(depot);
        for (var at : positions) {
            if (!(level.getBlockEntity(at) instanceof TileEntityRack rack)) { continue; }
            var manager = (IStandardRequestManager) colony.getRequestManager();
            boolean inProgress = manager.getRequestIdentitiesDataStore().getIdentities().values().stream()
                .anyMatch(request -> !settled(request) && request.getRequest() instanceof Delivery shipment
                    && shipment.getStart().getDimension().equals(level.dimension()) && shipment.getStart().getInDimensionLocation().equals(at)
                    && ItemStack.isSameItemSameComponents(shipment.getStack(), sample));
            if (inProgress) { continue; }
            var inventory = rack.getInventory();
            int amount = 0;
            for (int slot = 0; slot < inventory.getSlots() && amount < limit; slot++) {
                var available = inventory.extractItem(slot, limit - amount, true);
                if (ItemStack.isSameItemSameComponents(available, sample)) { amount += available.getCount(); }
            }
            if (amount == 0) { continue; }
            var from = new com.minecolonies.core.colony.requestsystem.locations.StaticLocation(at, level.dimension());
            var delivery = new Delivery(from, receiver.getRequester().getLocation(), sample.copyWithCount(amount), 0);
            var token = receiver.createRequest(delivery, true);
            return token != null && colony.getRequestManager().getRequestForToken(token) != null ? amount : 0;
        }
        return 0;
    }

    private static boolean endpoint(final IColony colony, final IBuilding building)
    {
        if (building == null || building.getColony() != colony || building.getBuildingLevel() <= 0 || UpgradeDirector.tornDown(building)
              || !(colony.getWorld() instanceof ServerLevel level) || DashboardSiteSettings.protectedBuilding(colony, building.getID())
              || building.getContainers().size() > MAX_CONTAINERS) { return false; }
        final var positions = new HashSet<>(building.getContainers());
        positions.add(building.getID());
        final var zones = ProtectedZones.footprintsFor(colony);
        for (final var position : positions)
        {
            if (!level.isLoaded(position) || !DistrictPlanning.claimedAnchor(colony, level, position)
                  || !level.mayInteract(HutPlacement.owner(colony, level), position)
                  || !(level.getBlockEntity(position) instanceof TileEntityRack)
                  || zones.stream().anyMatch(zone -> zone.intersects(position.getX(), position.getZ(), position.getX(), position.getZ()))) { return false; }
        }
        return true;
    }

    static int exportable(final IBuilding source, final ItemStack sample)
    {
        final var inventory = source.getItemHandlerCap();
        if (inventory == null || inventory.getSlots() > MAX_SLOTS) { return 0; }
        final var retained = new ArrayList<ItemStorage>();
        int available = 0;
        for (int slot = 0; slot < inventory.getSlots(); slot++)
        {
            final var stack = inventory.getStackInSlot(slot);
            if (stack.isEmpty()) { continue; }
            final int nativeAllowance = EntityAIWorkDeliveryman.workerRequiresItem(source, stack, retained);
            if (StockPolicyInventory.matches(sample, stack)) { available = saturatedAdd(available, Math.max(0, nativeAllowance)); }
        }
        return available;
    }

    private static boolean bounded(final IColony colony)
    {
        return colony.getServerBuildingManager().getBuildings().size() <= MAX_BUILDINGS
          && colony.getCitizenManager().getCitizens().size() <= MAX_CITIZENS
          && colony.getRequestManager() instanceof IStandardRequestManager manager
          && manager.getRequestIdentitiesDataStore().getIdentities().size() <= MAX_REQUESTS;
    }

    private static boolean claimed(final IColony colony, final ItemStack sample)
    {
        if (!(colony.getRequestManager() instanceof IStandardRequestManager manager)) { return true; }
        long entries = 0;
        for (final var request : manager.getRequestIdentitiesDataStore().getIdentities().values())
        {
            if (settled(request)) { continue; }
            if (request.getDeliveries().size() > MAX_REQUESTS || request.getChildren().size() > MAX_REQUESTS
                  || (entries += (long) request.getDeliveries().size() + request.getChildren().size()) > MAX_GRAPH_ENTRIES) { return true; }
            if (request.getRequest() instanceof IDeliverable demand && demand.matches(sample)
                  || request.getRequest() instanceof Delivery delivery && StockPolicyInventory.matches(sample, delivery.getStack())
                  || request.getDeliveries().stream().anyMatch(stack -> StockPolicyInventory.matches(sample, stack))) { return true; }
        }
        return false;
    }

    private static boolean settled(final IRequest<?> request)
    {
        return request.getState() == RequestState.RECEIVED
          || (request.getState() == RequestState.CANCELLED || request.getState() == RequestState.FAILED
              || request.getState() == RequestState.COMPLETED || request.getState() == RequestState.OVERRULED)
            && request.getChildren().isEmpty() && request.getDeliveries().isEmpty();
    }

    private static List<IRequest<?>> pickups(final IBuilding source)
    {
        return source.getOpenRequestsByRequestableType().getOrDefault(PICKUP, List.of()).stream()
          .map(source.getColony().getRequestManager()::getRequestForToken).filter(Objects::nonNull).toList();
    }

    private static int saturatedAdd(final int a, final int b) { return (int) Math.min(Integer.MAX_VALUE, (long) a + b); }
}
