// Colony Autopilot - created by Backwards - https://www.curseforge.com/members/backwards/projects - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import com.backwards.colonyautopilot.api.MilitaryApi;
import com.google.common.reflect.TypeToken;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.permissions.Action;
import com.minecolonies.api.colony.requestsystem.location.ILocation;
import com.minecolonies.api.colony.requestsystem.manager.IRequestManager;
import com.minecolonies.api.colony.requestsystem.request.IRequest;
import com.minecolonies.api.colony.requestsystem.requestable.Food;
import com.minecolonies.api.colony.requestsystem.requestable.IDeliverable;
import com.minecolonies.api.colony.requestsystem.requestable.INonExhaustiveDeliverable;
import com.minecolonies.api.colony.requestsystem.requestable.MinimumStack;
import com.minecolonies.api.colony.requestsystem.requestable.Stack;
import com.minecolonies.api.colony.requestsystem.requestable.StackList;
import com.minecolonies.api.crafting.ItemStorage;
import com.minecolonies.api.util.Tuple;
import com.minecolonies.core.colony.buildings.AbstractBuildingStructureBuilder;
import com.minecolonies.core.colony.buildings.modules.MinimumStockModule;
import com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingHospital;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingWareHouse;
import com.minecolonies.core.tileentities.TileEntityWareHouse;
import com.minecolonies.core.util.BuildingUtils;
import com.minecolonies.core.colony.buildingextensions.FarmField;
import com.minecolonies.core.colony.buildings.modules.BuildingModules;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingCook;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingFarmer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** MineColonies 1.1.1403 checks floors during resolution but counts raw stock when choosing a Warehouse. */
public final class ReservedWarehouseStock
{
    private static final int MAX_STOCK_ENTRIES = 4096;

    private ReservedWarehouseStock() {}

    public static boolean canResolve(final IRequestManager manager, final IRequest<?> request, final ILocation warehouse)
    {
        final boolean plannedFloor = request.getRequest() instanceof StackList list && list.getLeftOver() > 0
          && (isResearchSupply(request) || isHutSupply(manager, request) || EarlyCitizenCare.isCareSupply(manager, request)
              || list.getDescription().startsWith(LogisticsPriority.RESPONSE_PREFIX)
              || list.getDescription().startsWith(AddonRuntime.DELIVERY_PREFIX));
        if (!(request.getRequest() instanceof IDeliverable demand) || !plannedFloor && !reserveRemedies(manager, request))
        {
            return true;
        }
        final var colony = manager.getColony();
        if (colony == null || !(colony.getWorld() instanceof ServerLevel level))
        {
            return true;
        }
        if (!level.dimension().equals(warehouse.getDimension()) || !level.isLoaded(warehouse.getInDimensionLocation())
              || !(level.getBlockEntity(warehouse.getInDimensionLocation()) instanceof TileEntityWareHouse tile))
        {
            return false;
        }
        final Map<ItemStorage, Integer> counts = new HashMap<>();
        for (final var slot : filterOperatingRemedies(manager, request, tile.getMatchingItemStacksInWarehouse(demand::matches)))
        {
            final ItemStack stack = slot.getA();
            if (!stack.isEmpty())
            {
                // The native followup resolver applies its floor separately to these same item groups.
                counts.merge(new ItemStorage(stack), stack.getCount(), Integer::sum);
            }
        }
        final int floor = demand instanceof INonExhaustiveDeliverable nonExhaustive ? nonExhaustive.getLeftOver() : 0;
        return canSupply(counts, floor, demand.getMinimumCount());
    }

    public static List<Tuple<ItemStack, BlockPos>> filterOperatingRemedies(final IRequestManager manager, final IRequest<?> request,
      final List<Tuple<ItemStack, BlockPos>> stock)
    {
        if (stock.size() > MAX_STOCK_ENTRIES || !reserveRemedies(manager, request)) { return stock; }
        final IColony colony = manager.getColony();
        final ServerLevel level = (ServerLevel) colony.getWorld();
        if (stock.stream().anyMatch(entry -> !allowed(colony, level, entry.getB()))) { return stock; }

        final boolean refill = request.getRequest() instanceof StackList;
        int coalFloor = 0;
        if (refill) {
            var atHut = request.getRequester().getLocation();
            if (atHut == null || !(colony.getServerBuildingManager().getBuilding(atHut.getInDimensionLocation()) instanceof BuildingCook hut)) {
                return stock;
            }
            int available = stock.stream().map(Tuple::getA).filter(ReservedWarehouseStock::plainCoal).mapToInt(ItemStack::getCount).sum();
            if (available == 0) { return stock; }
            int kitchen = 0;
            var ovens = hut.getModule(BuildingModules.FURNACE);
            if (ovens == null || ovens.getFurnaces().size() > 32) { return stock; }
            for (var at : ovens.getFurnaces()) {
                if (allowed(colony, level, at) && hut.isInBuilding(at)
                      && level.getBlockEntity(at) instanceof net.minecraft.world.level.block.entity.FurnaceBlockEntity oven
                      && plainCoal(oven.getItem(1))) { kitchen += oven.getItem(1).getCount(); }
            }
            coalFloor = refillReserve(available, kitchen);
            if (coalFloor == 0) { return stock; }
            if (available > coalFloor) {
                ColonyAutopilot.LOGGER.debug("Restaurant refill leaves {} of {} coal free for construction with {} in ovens", coalFloor, available, kitchen);
            }
        }
        final Map<Item, Integer> remaining = new HashMap<>();
        final List<Tuple<ItemStack, BlockPos>> allocated = new ArrayList<>(stock.size());
        for (final Tuple<ItemStack, BlockPos> entry : stock)
        {
            final ItemStack stack = entry.getA();
            if (stack.isEmpty()) { continue; }
            if (!ItemStack.isSameItemSameComponents(stack, new ItemStack(stack.getItem())))
            {
                allocated.add(entry);
                continue;
            }
            int floor = refill ? remaining.getOrDefault(stack.getItem(), plainCoal(stack) ? coalFloor : 0)
                  : remaining.computeIfAbsent(stack.getItem(), item -> operatingFloor(manager, request, stack));
            final int held = Math.min(stack.getCount(), floor);
            remaining.put(stack.getItem(), floor - held);
            if (stack.getCount() > held)
            {
                allocated.add(new Tuple<>(stack.copyWithCount(stack.getCount() - held), entry.getB()));
            }
        }
        return allocated;
    }

    // A restaurant can otherwise claim the entire first planting as cooking
    // inputs. Only hold a single planting batch, and only until a crop is visible.
    private static int operatingFloor(IRequestManager manager, IRequest<?> request, ItemStack stack)
    {
        IColony colony = manager.getColony();
        int medicine = EarlyCitizenCare.nativeRemedyReserve(colony, stack);
        if (!(stack.getItem() instanceof BlockItem seed) || !(seed.getBlock() instanceof CropBlock crop)
              || !(colony.getWorld() instanceof ServerLevel level)) { return medicine; }
        IRequest<?> root = request;
        for (int depth = 0; root.hasParent(); depth++) {
            if (depth >= 8 || (root = manager.getRequestForToken(root.getParent())) == null) { return medicine; }
        }
        var buildings = colony.getServerBuildingManager();
        var target = root.getRequester().getLocation();
        if (target == null || !(buildings.getBuilding(target.getInDimensionLocation()) instanceof BuildingCook)
              || buildings.getBuildings().size() > 512) { return medicine; }
        int inspected = 0;
        for (var building : buildings.getBuildings().values()) {
            if (!(building instanceof BuildingFarmer farm) || farm.getBuildingLevel() <= 0 || UpgradeDirector.tornDown(farm)
                  || DashboardSiteSettings.protectedBuilding(colony, farm.getID()) || !allowed(colony, level, farm.getID())) { continue; }
            var workers = farm.getModule(BuildingModules.FARMER_CRAFT);
            var fields = farm.getModule(BuildingModules.FARMER_FIELDS);
            if (fields == null || fields.assignManually() || fields.getOwnedExtensions().size() > 16
                  || workers == null || !BuildingUtils.canAutoHire(farm, workers.getHiringMode(), workers.getJobEntry())
                  || workers.getAssignedCitizen().stream().noneMatch(person -> person.getWorkBuilding() == farm && !person.isPaused()
                        && !WorkforceDirector.protectedEmployment(colony, person) && !CareerDirector.training(person))) { continue; }
            for (var extension : fields.getOwnedExtensions()) {
                if (++inspected > 16) { return medicine; }
                if (!(extension instanceof FarmField field) || !farm.getID().equals(field.getBuildingId())
                      || buildings.getMatchingBuildingExtension(field.getId()) != field || !allowed(colony, level, field.getPosition())
                      || !ItemStack.isSameItemSameComponents(stack, NativeFarmerDump.seed(field))) { continue; }
                int count = emptyPlanting(level, field, crop);
                if (count > 0) {
                    int needed = Math.min(stack.getMaxStackSize(), count);
                    needed = unfilledPlanting(farm.getItemHandlerCap(), stack, needed);
                    for (var person : workers.getAssignedCitizen()) {
                        if (needed <= 0) { break; }
                        needed = unfilledPlanting(person.getInventory(), stack, needed);
                    }
                    if (needed > 0) { return medicine + needed; }
                }
            }
        }
        return medicine;
    }

    private static int unfilledPlanting(net.neoforged.neoforge.items.IItemHandler local, ItemStack seed, int needed)
    {
        if (local == null || local.getSlots() > MAX_STOCK_ENTRIES) { return 0; }
        for (int slot = 0; slot < local.getSlots() && needed > 0; slot++) {
            ItemStack held = local.getStackInSlot(slot);
            if (ItemStack.isSameItemSameComponents(held, seed)) { needed -= held.getCount(); }
        }
        return Math.max(0, needed);
    }

    private static int emptyPlanting(ServerLevel level, FarmField field, CropBlock crop)
    {
        BlockPos center = field.getPosition();
        int west = field.getRadius(Direction.WEST), east = field.getRadius(Direction.EAST);
        int north = field.getRadius(Direction.NORTH), south = field.getRadius(Direction.SOUTH);
        if (west < 0 || east < 0 || north < 0 || south < 0
              || west > 8 || east > 8 || north > 8 || south > 8) { return 0; }
        int cells = 0;
        for (BlockPos cell : BlockPos.betweenClosed(center.offset(-west, 0, -north), center.offset(east, 0, south))) {
            if (!level.isLoaded(cell) || level.getBlockState(cell).is(crop)) { return 0; }
            if (level.isEmptyBlock(cell) && level.getBlockState(cell.below()).is(Blocks.FARMLAND)) { cells++; }
        }
        return cells;
    }

    // Two campfires can be the last missing inputs for housing and smithing.
    // Release the reserve if the kitchen would have less than one oven's
    // eight coal (a stack of smelts) after the current refill.
    static int refillReserve(int available, int kitchen) {
        return available > 0 && kitchen >= 0 && (long)available + kitchen >= 10 ? Math.min(2, available) : 0;
    }

    private static boolean plainCoal(ItemStack item) {
        return item.is(net.minecraft.world.item.Items.COAL)
            && ItemStack.isSameItemSameComponents(item, new ItemStack(net.minecraft.world.item.Items.COAL));
    }

    private static boolean reserveRemedies(final IRequestManager manager, final IRequest<?> request)
    {
        final IColony colony = manager.getColony();
        if (colony == null || !(colony.getWorld() instanceof ServerLevel level) || !level.getServer().isSameThread()
          || !EarlyCitizenCare.reservesNativeRemedies(colony)) { return false; }
        IRequest<?> root = request;
        for (int depth = 0; root.hasParent(); depth++)
        {
            if (depth >= 8 || (root = manager.getRequestForToken(root.getParent())) == null) { return false; }
        }
        if (request.getRequest() instanceof StackList && request != root) { return false; }
        final Class<?> type = root.getRequest().getClass();
        if (type != Stack.class && type != MinimumStack.class && type != Food.class && type != StackList.class) { return false; }
        if (type == StackList.class && (root != request || !(root.getRequest() instanceof StackList fuel)
              || !"com.minecolonies.coremod.request.burnable".equals(fuel.getDescription()) || fuel.getMinimumCount() != 1
              || fuel.getCount() < 64 || fuel.getCount() > 2048 || fuel.getCount() % 64 != 0
              || fuel.getLeftOver() != 0 || fuel.getRequestedItems().size() != 2
              || fuel.getRequestedItems().stream().noneMatch(ReservedWarehouseStock::plainCoal)
              || fuel.getRequestedItems().stream().noneMatch(item -> item.is(net.minecraft.world.item.Items.CHARCOAL))
              || !AdaptiveDevelopment.enabled(colony) || !AutopilotConfig.hutProcurement(colony))) { return false; }
        final ILocation location = root.getRequester().getLocation();
        if (location == null || !level.dimension().equals(location.getDimension())) { return false; }
        final IBuilding destination = colony.getServerBuildingManager().getBuilding(location.getInDimensionLocation());
        if (type == StackList.class && !(destination instanceof BuildingCook)) { return false; }
        if (destination == null || destination instanceof BuildingHospital || destination instanceof BuildingWareHouse
          || destination instanceof AbstractBuildingStructureBuilder || destination.getBuildingLevel() <= 0
          || UpgradeDirector.tornDown(destination) || DashboardSiteSettings.protectedBuilding(colony, destination.getID())
          || !allowed(colony, level, destination.getID())
          || !root.getRequester().getId().equals(destination.getRequester().getId())
          || !destination.getOpenRequestsByRequestableType().getOrDefault(TypeToken.of(type), List.of()).contains(root.getId()))
        {
            return false;
        }
        if (root.getRequest() instanceof Stack stack
          && destination.getModules(MinimumStockModule.class).stream().anyMatch(module -> module.isStocked(stack.getStack())))
        {
            return false;
        }
        final List<WorkerBuildingModule> seats = destination.getModules(WorkerBuildingModule.class);
        final Set<ICitizenData> workers = destination.getAllAssignedCitizen();
        return !seats.isEmpty() && !workers.isEmpty()
          && seats.stream().allMatch(seat -> BuildingUtils.canAutoHire(destination, seat.getHiringMode(), seat.getJobEntry()))
          && workers.stream().allMatch(person -> person.getWorkBuilding() == destination && !person.isPaused()
              && !WorkforceDirector.protectedEmployment(colony, person) && !CareerDirector.training(person)
              && person.getJob() != null && person.getJob().getJobRegistryEntry().getKey().getNamespace().equals("minecolonies")
              && ProviderMilitary.changeHold(person, MilitaryApi.CitizenOperation.ECONOMIC_WORK,
                  person.getJob().getJobRegistryEntry().getKey(), destination.getID()) == null);
    }

    private static boolean allowed(final IColony colony, final ServerLevel level, final BlockPos position)
    {
        return level.isLoaded(position) && DistrictPlanning.claimedAnchor(colony, level, position)
          && colony.getPermissions().hasPermission(colony.getPermissions().getRankOwner(), Action.MANAGE_HUTS)
          && colony.getPermissions().hasPermission(colony.getPermissions().getRankOwner(), Action.OPEN_CONTAINER)
          && colony.getPermissions().hasPermission(colony.getPermissions().getRankOwner(), Action.RIGHTCLICK_BLOCK)
          && level.mayInteract(HutPlacement.owner(colony, level), position)
          && ProtectedZones.footprintsFor(colony).stream()
              .noneMatch(zone -> zone.intersects(position.getX(), position.getZ(), position.getX(), position.getZ()));
    }

    public static boolean isResearchSupply(final IRequest<?> request)
    {
        return request.getRequest() instanceof StackList list && list.getDescription().startsWith(LogisticsPriority.RESEARCH_PREFIX);
    }

    public static boolean isHutSupply(final IRequestManager manager, final IRequest<?> request)
    {
        final IColony colony = manager.getColony();
        final ILocation location = request.getRequester().getLocation();
        return colony != null && colony.getDimension().equals(location.getDimension())
          && isHutSupply(request, colony.getServerBuildingManager().getBuilding(location.getInDimensionLocation()));
    }

    public static boolean isHutSupply(final IRequest<?> request, final IBuilding destination)
    {
        return destination != null && !request.hasParent() && request.getRequest() instanceof StackList list
          && HutRecipeProcurement.ingredientRequestDescription(list.getDescription())
          && request.getRequester().getId().equals(destination.getRequester().getId())
          && destination.getOpenRequests(-1).stream().anyMatch(owned -> owned.getId().equals(request.getId()))
          && destination.getOpenRequestsByRequestableType().getOrDefault(TypeToken.of(StackList.class), List.of()).contains(request.getId());
    }

    static boolean canSupply(final Map<?, Integer> stock, final int floor, final int minimum)
    {
        return stock.values().stream().mapToLong(quantity -> Math.max(0, quantity - floor)).sum() >= Math.max(1, minimum);
    }
}
