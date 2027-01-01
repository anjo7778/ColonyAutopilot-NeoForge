// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import com.backwards.colonyautopilot.api.AddonApi.Region;
import com.backwards.colonyautopilot.mixin.WorkerHiringAccessor;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.requestsystem.manager.IRequestManager;
import com.minecolonies.api.colony.requestsystem.request.IRequest;
import com.minecolonies.api.colony.requestsystem.request.RequestState;
import com.minecolonies.api.colony.requestsystem.requestable.deliveryman.Delivery;
import com.minecolonies.api.colony.requestsystem.token.IToken;
import com.minecolonies.core.colony.buildings.modules.BuildingModules;
import com.minecolonies.core.colony.buildings.modules.CourierAssignmentModule;
import com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingDeliveryman;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingWareHouse;
import com.minecolonies.core.colony.jobs.JobDeliveryman;
import com.minecolonies.core.tileentities.TileEntityRack;
import com.minecolonies.core.util.BuildingUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.items.IItemHandler;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Optional hiring based on a distinct, stocked native delivery at a busy, reachable Warehouse. */
final class CourierHiring
{
    private static final int MAX_LINKED = 16;
    private static final int MAX_ROUTES = 48;
    private static final int MAX_ROUTE_CANDIDATES = 5;
    private static final int WAREHOUSE_REVIEW_COST = 16;
    private static final int PATH_REVIEW_COST = 32;
    private static final int MAX_INVENTORY_SLOTS = 128;

    private CourierHiring() {}

    static boolean enabled(final IBuilding hut, final WorkerBuildingModule workers)
    {
        return CourierTeamStaffing.supported(hut, workers) && CourierTeamStaffing.enabled(hut)
          && AutopilotConfig.get(hut.getColony(), AutopilotConfig.COOP_AUTO_COURIER_TEAMS);
    }

    static BuildingWareHouse supportingWarehouse(final WorkerBuildingModule workers, final Region region)
    {
        final var hut = workers.getBuilding();
        return enabled(hut, workers) ? stockedWarehouse(workers, region) : null;
    }

    /** Native first-worker demand does not require optional same-hut team enrollment. */
    static BuildingWareHouse supportingNewHut(final WorkerBuildingModule workers, final Region region)
    {
        final var hut = workers == null ? null : workers.getBuilding();
        if (!CourierTeamStaffing.supported(hut, workers) || !hut.canAssignCitizens()
              || workers.getModuleMax() < 1 || !workers.isFull()
              || workers.getAssignedCitizen().size() != workers.getModuleMax()
              || !BuildingUtils.canAutoHire(hut, workers.getHiringMode(), workers.getJobEntry())) { return null; }
        final var requires = ((WorkerHiringAccessor) workers).colonyautopilot$getResearchRequirement();
        if (requires != null && hut.getColony().getResearchManager().getResearchEffects().getEffectStrength(requires) <= 0) { return null; }
        return stockedWarehouse(workers, region);
    }

    private static BuildingWareHouse stockedWarehouse(final WorkerBuildingModule workers, final Region region)
    {
        final var hut = workers.getBuilding();
        final var colony = hut.getColony();
        if (!(colony.getWorld() instanceof ServerLevel level) || !level.getServer().isSameThread()
              || !TickBudget.optional() || !endpoint(colony, level, hut, region))
        {
            return null;
        }
        final var crew = workers.getAssignedCitizen();
        if (crew.isEmpty() || crew.size() > MAX_LINKED || !(crew.getFirst().getJob() instanceof JobDeliveryman primary)
              || !(primary.findWareHouse() instanceof BuildingWareHouse warehouse) || warehouse.getClass() != BuildingWareHouse.class
              || !endpoint(colony, level, warehouse, region))
        {
            return null;
        }
        final var link = warehouse.getFirstModuleOccurance(CourierAssignmentModule.class);
        final var queue = warehouse.getModule(BuildingModules.WAREHOUSE_REQUEST_QUEUE);
        if (link == null || queue == null || link.isFull() || link.getAssignedCitizen().size() > MAX_LINKED
              || !BuildingUtils.canAutoHire(warehouse, link.getHiringMode(), link.getJobEntry())
              || !link.getAssignedCitizen().containsAll(crew) || queue.getMutableRequestList().isEmpty()
              || queue.getMutableRequestList().size() > MAX_ROUTES)
        {
            return null;
        }
        TickBudget.spend(WAREHOUSE_REVIEW_COST);

        final var manager = colony.getRequestManager();
        final List<Delivery> claimedRoutes = new ArrayList<>();
        final Set<IToken<?>> claimed = new HashSet<>();
        final Set<BlockPos> destinations = new HashSet<>();
        for (final ICitizenData courier : link.getAssignedCitizen())
        {
            if (!working(colony, courier) || !(courier.getJob() instanceof JobDeliveryman job) || job.findWareHouse() != warehouse)
            {
                return null;
            }
            final var tasks = job.getTaskQueue();
            if (tasks.isEmpty() || tasks.size() > MAX_ROUTES - claimed.size()) { return null; }
            for (final var token : tasks)
            {
                if (!claimed.add(token)) { return null; }
                final var request = find(manager, token);
                final var delivery = delivery(request, level, warehouse);
                if (delivery == null || !endpoint(colony, level, colony.getServerBuildingManager()
                      .getBuilding(delivery.getTarget().getInDimensionLocation()), region)
                      || !pointAllowed(colony, level, delivery.getStart().getInDimensionLocation(), region)
                      || !(level.getBlockEntity(delivery.getStart().getInDimensionLocation()) instanceof TileEntityRack))
                {
                    return null;
                }
                claimedRoutes.add(delivery);
                destinations.add(delivery.getTarget().getInDimensionLocation());
            }
        }
        if (!reachable(level, hut.getID(), warehouse.getID())) { return null; }

        int paths = 0;
        for (final var token : queue.getMutableRequestList())
        {
            if (claimed.contains(token)) { continue; }
            final var request = find(manager, token);
            final var delivery = delivery(request, level, warehouse);
            if (delivery == null || AddonDeliveryRoute.regionalChild(manager, request)) { continue; }
            final var destination = delivery.getTarget().getInDimensionLocation();
            if (destinations.contains(destination)) { continue; }
            final var target = colony.getServerBuildingManager().getBuilding(destination);
            final var pickup = delivery.getStart().getInDimensionLocation();
            if (!endpoint(colony, level, target, region) || !pointAllowed(colony, level, pickup, region)
                  || !(level.getBlockEntity(pickup) instanceof TileEntityRack rack)
                  || !stocked(rack, delivery, claimedRoutes) || !fits(target.getItemHandlerCap(), delivery.getStack()))
            {
                continue;
            }
            if (++paths > MAX_ROUTE_CANDIDATES) { break; }
            if (reachable(level, warehouse.getID(), pickup) && reachable(level, pickup, destination))
            {
                return warehouse;
            }
        }
        return null;
    }

    static boolean assign(final WorkerBuildingModule workers, final ICitizenData citizen, final Region region)
    {
        final var hut = workers.getBuilding();
        final int cap = NativeMultiWorker.extraSlots(hut, workers, AutopilotConfig.get(hut.getColony(), AutopilotConfig.ADDITIONAL_WORKERS));
        if (citizen.getJob() != null || citizen.getWorkBuilding() != null || workers.getAssignedCitizen().isEmpty()
              || workers.getAssignedCitizen().size() > cap || workers.isFull()
              || !BuildingUtils.canAutoHire(hut, workers.getHiringMode(), workers.getJobEntry()))
        {
            return false;
        }
        final var warehouse = supportingWarehouse(workers, region);
        if (warehouse == null)
        {
            return false;
        }
        final var link = warehouse.getFirstModuleOccurance(CourierAssignmentModule.class);
        if (link.hasAssignedCitizen(citizen) || workers.hasAssignedCitizen(citizen)) { return false; }
        boolean committed = false;
        try
        {
            committed = workers.assignCitizen(citizen) && citizen.getJob() instanceof JobDeliveryman job
              && job.findWareHouse() == null && link.assignCitizen(citizen) && job.findWareHouse() == warehouse;
            return committed;
        }
        finally
        {
            if (!committed)
            {
                if (link.hasAssignedCitizen(citizen)) { link.removeCitizen(citizen); }
                if (workers.hasAssignedCitizen(citizen)) { workers.removeCitizen(citizen); }
            }
        }
    }

    private static boolean working(final IColony colony, final ICitizenData citizen)
    {
        final var work = citizen.getWorkBuilding();
        return citizen.getColony() == colony && work != null && work.getClass() == BuildingDeliveryman.class
          && !citizen.isPaused() && citizen.getSaturation() >= 6
          && (citizen.getCitizenDiseaseHandler() == null || citizen.getCitizenDiseaseHandler().getDisease() == null)
          && citizen.getEntity().filter(entity -> entity.isAlive() && entity.getHealth() * 2 >= entity.getMaxHealth()).isPresent();
    }

    private static IRequest<?> find(final IRequestManager manager, final IToken<?> token)
    {
        try { return manager.getRequestForToken(token); }
        catch (final IllegalArgumentException missing) { return null; }
    }

    private static Delivery delivery(final IRequest<?> request, final ServerLevel level, final BuildingWareHouse warehouse)
    {
        return request != null && (request.getState() == RequestState.ASSIGNED || request.getState() == RequestState.IN_PROGRESS)
          && !request.hasChildren() && request.getRequest() instanceof Delivery delivery && !delivery.getStack().isEmpty()
          && level.dimension().equals(delivery.getStart().getDimension()) && level.dimension().equals(delivery.getTarget().getDimension())
          && warehouse.getContainers().contains(delivery.getStart().getInDimensionLocation()) ? delivery : null;
    }

    private static boolean stocked(final TileEntityRack rack, final Delivery pending, final List<Delivery> claimed)
    {
        final var cargo = pending.getStack();
        final long reserved = claimed.stream().filter(delivery -> delivery.getStart().equals(pending.getStart())
          && ItemStack.isSameItemSameComponents(delivery.getStack(), cargo)).mapToLong(delivery -> delivery.getStack().getCount()).sum();
        return rack.getItemCount(stack -> ItemStack.isSameItemSameComponents(stack, cargo)) >= reserved + cargo.getCount();
    }

    private static boolean fits(final IItemHandler inventory, final ItemStack cargo)
    {
        if (inventory == null || inventory.getSlots() > MAX_INVENTORY_SLOTS) { return false; }
        ItemStack remaining = cargo.copy();
        for (int slot = 0; slot < inventory.getSlots() && !remaining.isEmpty(); slot++)
        {
            remaining = inventory.insertItem(slot, remaining, true);
        }
        return remaining.isEmpty();
    }

    private static boolean endpoint(final IColony colony, final ServerLevel level, final IBuilding building, final Region region)
    {
        return building != null && building.getColony() == colony && building.getBuildingLevel() > 0 && !building.isDeconstructed()
          && !DashboardSiteSettings.protectedBuilding(colony, building.getID()) && pointAllowed(colony, level, building.getID(), region);
    }

    private static boolean pointAllowed(final IColony colony, final ServerLevel level, final BlockPos position, final Region region)
    {
        return AddonRuntime.inside(region, position) && DistrictPlanning.claimedAnchor(colony, level, position)
          && ProtectedZones.footprintsFor(colony).stream().noneMatch(zone -> zone.intersects(position.getX(), position.getZ(), position.getX(), position.getZ()));
    }

    private static boolean reachable(final ServerLevel level, final BlockPos from, final BlockPos to)
    {
        if (!TickBudget.optional()) { return false; }
        TickBudget.spend(PATH_REVIEW_COST);
        return HousingCommutes.route(level, from, to).isPresent();
    }
}
