// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import com.minecolonies.api.IMinecoloniesAPI;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.workorders.IServerWorkOrder;
import com.minecolonies.api.colony.workorders.IWorkManager;
import com.minecolonies.api.colony.workorders.WorkOrderType;
import com.minecolonies.api.eventbus.events.colony.buildings.BuildingConstructionModEvent;
import com.minecolonies.api.items.component.ColonyId;
import com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingBuilder;
import com.minecolonies.core.colony.jobs.JobBuilder;
import com.minecolonies.core.colony.workorders.WorkOrderBuilding;
import com.minecolonies.core.colony.workorders.WorkOrderDecoration;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.AABB;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Coordinates exclusive native worksites. Native work orders still own the actions, ingredients and completion. */
public final class NativeConstructionTeams
{
    private static final String TASK_PREFIX = "builder-order/";
    private static final int LEASE_TICKS = 1_600;
    private static final int STATUS_DETAILS = 4;
    private static final int MAX_LEAD_BUILDINGS = 320;
    private static final int MAX_DEMOLITION_NEIGHBORS = 640;
    private final Map<ColonyId, Observation> reports = new HashMap<>();

    private static final class Observation
    {
        private int lastOrder;
        private List<String> lines = List.of();
    }

    /** Native bounds with no blueprint load as a side effect. */
    public interface Worksite
    {
        AABB colonyautopilot$knownBounds();

        void colonyautopilot$rememberBounds(AABB bounds);
    }

    private static boolean enabled(final IColony colony)
    {
        return CooperationDirector.enabled(colony) && AutopilotConfig.get(colony, AutopilotConfig.COOP_CONSTRUCTION);
    }

    /** Called only for native automatic assignments. Existing claims and manual orders retain their original rules. */
    public static boolean shouldWait(final IWorkManager manager, final IServerWorkOrder order)
    {
        if (order.isClaimed() || !supported(order) || !enabled(manager.getColony()))
        {
            return false;
        }
        final AABB bounds = bounds(order);
        final var orders = manager.getWorkOrders();
        if (bounds == null)
        {
            return false;
        }
        final boolean checkingDemolition = order.getWorkOrderType() == WorkOrderType.REMOVE;
        if (!TickBudget.has() || orders.size() > AutopilotConfig.get(manager.getColony(), AutopilotConfig.COOP_TASK_BUDGET))
        {
            return checkingDemolition;
        }
        TickBudget.spend(orders.size());
        return blockingOrder(orders, order, bounds) != null || checkingDemolition && demolitionHold(manager.getColony(), order, bounds) != null;
    }

    /** Changes iteration order only. MineColonies still checks the candidates and makes the claim. */
    public static Collection<IBuilding> preferQualifiedLead(final IWorkManager manager, final IServerWorkOrder order,
      final Collection<IBuilding> buildings)
    {
        final var type = order.getWorkOrderType();
        final var colony = manager.getColony();
        if (order.isClaimed() || !(order instanceof WorkOrderBuilding)
              || type != WorkOrderType.BUILD && type != WorkOrderType.UPGRADE && type != WorkOrderType.REPAIR
              || !enabled(colony) || !AutopilotConfig.get(colony, AutopilotConfig.COOP_SHARED_SCHEMATIC)
              || !AutopilotConfig.get(colony, AutopilotConfig.CAREERS)
              || buildings.size() > MAX_LEAD_BUILDINGS || !(colony.getWorld() instanceof ServerLevel level)
              || !CooperationDirector.canSchedule(colony, level))
        {
            return buildings;
        }
        final var careers = CareerRecords.find(level);
        if (careers == null)
        {
            return buildings;
        }
        final Map<IBuilding, Integer> qualified = new HashMap<>();
        TickBudget.spend(1 + buildings.size() / 8);
        for (final IBuilding building : buildings)
        {
            if (!(building instanceof BuildingBuilder hut) || hut.hasWorkOrder() || hut.isDeconstructed() || hut.getManualMode())
            {
                continue;
            }
            final var worker = hut.getModule(WorkerBuildingModule.class).getFirstCitizen();
            if (worker != null && worker.getWorkBuilding() == hut && worker.getJob() instanceof JobBuilder
                  && !worker.isPaused() && worker.getEntity().filter(entity -> entity.isAlive()).isPresent()
                  && (worker.getCitizenDiseaseHandler() == null || !worker.getCitizenDiseaseHandler().isSick()))
            {
                final var profession = worker.getJob().getJobRegistryEntry().getKey();
                final var rank = careers.read(colony.getID(), worker.getUUID()).role(profession).rank();
                if (rank != CareerProgress.Rank.LEARNING)
                {
                    qualified.put(hut, rank.ordinal());
                }
            }
        }
        return qualified.isEmpty() ? buildings
          : buildings.stream().sorted(Comparator.comparingInt((IBuilding building) -> qualified.getOrDefault(building, 0)).reversed()).toList();
    }

    public static Comparator<? super IServerWorkOrder> preferEssentialRepairs(final IColony colony,
      final List<IServerWorkOrder> orders, final Comparator<? super IServerWorkOrder> nativeOrder)
    {
        final boolean emergency = EmergencyDirector.enabled(colony);
        if ((!enabled(colony) && !emergency) || orders.size() < 2 || orders.size() > AutopilotConfig.get(colony, AutopilotConfig.COOP_TASK_BUDGET)
              || !(colony.getWorld() instanceof ServerLevel level) || !CooperationDirector.canSchedule(colony, level))
        {
            return nativeOrder;
        }
        final Set<Integer> essential = new HashSet<>();
        TickBudget.spend(orders.size());
        final Set<Integer> urgent = new HashSet<>();
        for (final IServerWorkOrder order : orders)
        {
            if (order.isClaimed())
            {
                continue;
            }
            if (order instanceof WorkOrderBuilding buildingOrder && EmergencyDirector.prioritizeConstruction(colony, buildingOrder)
                  || EmergencyDirector.active(colony, EmergencyDirector.Kind.INFRASTRUCTURE)
                    && order instanceof WorkOrderDecoration decoration && PublicWorks.automaticOrder(decoration))
            {
                urgent.add(order.getID());
            }
            if (!enabled(colony) || !(order instanceof WorkOrderBuilding) || order.getWorkOrderType() != WorkOrderType.REPAIR)
            {
                continue;
            }
            final var building = colony.getServerBuildingManager().getBuilding(order.getLocation());
            if (building != null)
            {
                final var hut = building.getBuildingType().getBuildingBlock();
                if (hut == ModBlocks.blockHutTownHall || hut == ModBlocks.blockHutBuilder || hut == ModBlocks.blockHutWareHouse
                      || hut == ModBlocks.blockHutDeliveryman || hut == ModBlocks.blockHutCook || hut == ModBlocks.blockHutUniversity)
                {
                    essential.add(order.getID());
                }
            }
        }
        return essential.isEmpty() && urgent.isEmpty() ? nativeOrder : Comparator.comparing(IServerWorkOrder::isClaimed).reversed()
          .thenComparing(Comparator.comparingInt(IServerWorkOrder::getPriority).reversed())
          .thenComparing((IServerWorkOrder order) -> urgent.contains(order.getID()), Comparator.reverseOrder())
          .thenComparing((IServerWorkOrder order) -> essential.contains(order.getID()), Comparator.reverseOrder())
          .thenComparing(nativeOrder);
    }

    private static boolean supported(final IServerWorkOrder order)
    {
        return order instanceof WorkOrderBuilding || order instanceof WorkOrderDecoration;
    }

    private static AABB bounds(final IServerWorkOrder order)
    {
        return order instanceof Worksite site ? site.colonyautopilot$knownBounds() : null;
    }

    private static IServerWorkOrder blockingOrder(final Map<Integer, IServerWorkOrder> orders, final IServerWorkOrder waiting,
      final AABB proposed)
    {
        for (final IServerWorkOrder active : orders.values())
        {
            if (active.getID() == waiting.getID() || !active.isClaimed())
            {
                continue;
            }
            final AABB occupied = bounds(active);
            if (occupied != null && overlaps(occupied, proposed))
            {
                return active;
            }
        }
        return null;
    }

    private static boolean overlaps(final AABB first, final AABB second)
    {
        // MineColonies' cached corners are inclusive, even on a one-block-wide axis.
        return first.maxX >= second.minX && first.minX <= second.maxX && first.maxY >= second.minY && first.minY <= second.maxY
          && first.maxZ >= second.minZ && first.minZ <= second.maxZ;
    }

    static boolean conflictsWithCrew(final IColony colony, final WorkOrderBuilding order, final BlockPos first, final BlockPos last)
    {
        final var orders = colony.getWorkManager().getWorkOrders();
        if (orders.size() > AutopilotConfig.get(colony, AutopilotConfig.COOP_TASK_BUDGET))
        {
            return true;
        }
        final var opaqueWork = orders.values().stream().anyMatch(active -> active != order && active.isClaimed() && bounds(active) == null);
        if (opaqueWork)
        {
            return true;
        }
        return blockingOrder(orders, order, new AABB(first.getX(), first.getY(), first.getZ(), last.getX(), last.getY(), last.getZ())) != null;
    }

    private static String demolitionHold(final IColony colony, final IServerWorkOrder order, final AABB proposed)
    {
        if (order.getWorkOrderType() != WorkOrderType.REMOVE || proposed == null || !(colony.getWorld() instanceof ServerLevel level))
        {
            return null;
        }
        final var groups = colony.getServerBuildingManager().getBuildings().values();
        if (groups.size() > MAX_DEMOLITION_NEIGHBORS)
        {
            return "a bounded neighboring-building check";
        }
        TickBudget.spend(groups.size());
        for (final var area : ProtectedZones.get(level).boxesFor(colony.getID()))
        {
            if (intersectsFootprint(area, proposed))
            {
                return "the demolition footprint to clear a protected zone";
            }
        }
        for (final IBuilding neighbor : groups)
        {
            if (neighbor.getID().equals(order.getLocation()) || neighbor.isDeconstructed())
            {
                continue;
            }
            final var plot = SiteSelector.boxOf(neighbor);
            if (intersectsFootprint(plot, proposed))
            {
                return "the demolition footprint to clear the neighboring " + neighbor.getBuildingDisplayName();
            }
        }
        return null;
    }

    private static boolean intersectsFootprint(final SiteSelector.Footprint plot, final AABB proposed)
    {
        return plot.intersects((int) Math.floor(proposed.minX), (int) Math.floor(proposed.minZ),
          (int) Math.floor(proposed.maxX), (int) Math.floor(proposed.maxZ));
    }

    void subscribeToMineColonies()
    {
        final var events = IMinecoloniesAPI.getInstance().getEventBus();
        events.subscribe(BuildingConstructionModEvent.class, this::finished);
    }

    void retain(final Set<ColonyId> live)
    {
        reports.keySet().retainAll(live);
    }

    void clear()
    {
        reports.clear();
    }

    private void finished(final BuildingConstructionModEvent event)
    {
        final IColony colony = event.getColony();
        final WorkOrderBuilding order = event.getWorkOrder();
        if (colony == null || order == null || !supported(order) || !(colony.getWorld() instanceof ServerLevel level)
              || !event.getBuilding().getID().equals(order.getLocation()) || !nativeCompletionVerified(event.getBuilding(), order))
        {
            return;
        }
        final var tasks = CooperativeTasks.find(level);
        if (tasks != null)
        {
            final var ledger = tasks.ledger(colony.getID());
            final var task = ledger.task(id(order));
            if (task != null && task.state() == CooperativeTasks.State.ACTIVE)
            {
                ledger.complete(task.id(), task.worker(), true);
            }
        }
    }

    private static boolean nativeCompletionVerified(final IBuilding building, final WorkOrderBuilding order)
    {
        return order.getWorkOrderType() == WorkOrderType.REMOVE ? building.isDeconstructed() : building.getBuildingLevel() >= order.getTargetLevel();
    }

    void review(final IColony colony)
    {
        final var key = ColonyAutopilot.colonyKey(colony);
        if (!(colony.getWorld() instanceof ServerLevel level) || !enabled(colony))
        {
            reports.remove(key);
            return;
        }
        final var ledger = CooperativeTasks.get(level).ledger(colony.getID());
        final var orders = colony.getWorkManager().getWorkOrders();
        final var observation = reports.computeIfAbsent(key, ignored -> new Observation());
        retireMissing(ledger, orders, observation);
        final int budget = AutopilotConfig.get(colony, AutopilotConfig.COOP_TASK_BUDGET);
        final int maxProjects = AutopilotConfig.get(colony, AutopilotConfig.COOP_MAX_PROJECTS);
        final long now = level.getGameTime();
        final List<String> detail = new ArrayList<>();
        final List<WorkOrderBuilding> selected = orders.values().stream().limit(budget)
          .filter(WorkOrderBuilding.class::isInstance).map(WorkOrderBuilding.class::cast)
          .filter(NativeConstructionTeams::supported)
          .sorted(Comparator.comparingInt(WorkOrderBuilding::getPriority).reversed().thenComparingInt(WorkOrderBuilding::getID)).toList();
        for (final WorkOrderBuilding order : selected)
        {
            if (!TickBudget.has())
            {
                break;
            }
            TickBudget.spend(1);
            final BuildingBuilder hut = owner(colony, order);
            final ICitizenData citizen = hut == null ? null : availableWorker(hut, order);
            final String taskId = id(order);
            final AABB site = bounds(order);
            final boolean conflict = checkConflict(orders, order, site, budget);
            final String demolition = demolitionReason(colony, order, site, budget, orders.size());
            final var previous = ledger.task(taskId);
            if (previous != null && previous.state() == CooperativeTasks.State.ACTIVE
                  && (citizen == null || !citizen.getUUID().equals(previous.worker()) || conflict))
            {
                ledger.release(taskId, previous.worker());
            }
            if (previous != null && (previous.state() == CooperativeTasks.State.COMPLETED || previous.state() == CooperativeTasks.State.CANCELLED))
            {
                ledger.forget(taskId);
            }
            final boolean recorded = ledger.offer(taskId, taskId, order.getPriority(),
              Set.of("builder-site/" + order.getLocation().asLong()), Set.of());
            final boolean tracked = recorded && citizen != null && !conflict && ledger.claim(taskId, citizen.getUUID(), now, LEASE_TICKS,
              maxProjects, AutopilotConfig.get(colony, AutopilotConfig.COOP_MAX_WORKERS));
            if (detail.size() < STATUS_DETAILS)
            {
                final String reason = conflict ? "an overlapping native worksite" : demolition != null ? demolition : citizen == null ? "an available native Builder"
                  : !tracked ? "a free cooperative project slot" : null;
                detail.add(describe(order, hut, citizen, reason));
            }
        }
        final long active = ledger.active().stream().filter(task -> task.id().startsWith(TASK_PREFIX)).count();
        detail.addFirst("Construction teamwork · " + active + " tracked native work orders");
        if (observation.lastOrder > 0)
        {
            detail.add("Construction teamwork · native completion confirmed for order #" + observation.lastOrder);
        }
        if (orders.size() > budget)
        {
            detail.add("Construction teamwork · review limited to " + budget + " orders. Native scheduling remains available.");
        }
        observation.lines = List.copyOf(detail);
    }

    private static String demolitionReason(final IColony colony, final WorkOrderBuilding order, final AABB site,
      final int budget, final int orderCount)
    {
        if (order.getWorkOrderType() != WorkOrderType.REMOVE || order.isClaimed() || site == null || !TickBudget.has())
        {
            return null;
        }
        return orderCount > budget ? "a bounded active-worksite check" : demolitionHold(colony, order, site);
    }

    private static boolean checkConflict(final Map<Integer, IServerWorkOrder> orders,
      final WorkOrderBuilding order, final AABB site, final int budget)
    {
        if (site == null || orders.size() > budget || !TickBudget.has())
        {
            return false;
        }
        TickBudget.spend(orders.size());
        return blockingOrder(orders, order, site) != null;
    }

    private static void retireMissing(final CooperativeTasks.Ledger ledger, final Map<Integer, IServerWorkOrder> orders,
      final Observation observation)
    {
        for (final var task : ledger.tasks())
        {
            if (!task.id().startsWith(TASK_PREFIX))
            {
                continue;
            }
            final int split = task.id().indexOf('/', TASK_PREFIX.length());
            final int orderId = Integer.parseInt(task.id().substring(TASK_PREFIX.length(), split));
            final IServerWorkOrder current = orders.get(orderId);
            if (current == null || !task.id().equals(id(current)))
            {
                if (task.state() == CooperativeTasks.State.COMPLETED)
                {
                    observation.lastOrder = Math.max(observation.lastOrder, orderId);
                }
                ledger.cancel(task.id());
                ledger.forget(task.id());
            }
        }
    }

    private static BuildingBuilder owner(final IColony colony, final IServerWorkOrder order)
    {
        return order.isClaimed() && colony.getServerBuildingManager().getBuilding(order.getClaimedBy()) instanceof BuildingBuilder hut
          ? hut : null;
    }

    private static ICitizenData availableWorker(final BuildingBuilder hut, final WorkOrderBuilding order)
    {
        if (hut.getWorkOrder() != order || hut.isDeconstructed())
        {
            return null;
        }
        final var foreman = BuilderCrewPolicy.foreman(hut);
        return foreman != null && foreman.getWorkBuilding() == hut && foreman.getJob() instanceof JobBuilder
          && !foreman.isPaused() && foreman.getEntity().filter(entity -> entity.isAlive()).isPresent()
          && (foreman.getCitizenDiseaseHandler() == null || !foreman.getCitizenDiseaseHandler().isSick()) ? foreman : null;
    }

    static String id(final IServerWorkOrder order)
    {
        return TASK_PREFIX + order.getID() + "/" + order.getLocation().asLong() + "/" + order.getWorkOrderType() + "/" + order.getTargetLevel();
    }

    private static String describe(final WorkOrderBuilding order, final BuildingBuilder hut, final ICitizenData citizen, final String reason)
    {
        final String label = "Builder order #" + order.getID() + " (" + order.getWorkOrderType().name().toLowerCase(java.util.Locale.ROOT)
          + ") at " + order.getLocation().toShortString();
        if (reason != null)
        {
            return label + " · waiting for " + reason;
        }
        final var resources = hut.getNeededResources().values();
        final int outstanding = resources.stream().limit(64).mapToInt(resource -> Math.max(0, resource.getAmount() - resource.getAvailable())).sum();
        final var progress = hut.getProgress();
        return label + " · " + citizen.getName() + " · " + (progress == null || progress.getB() == null ? "preparing" : progress.getB())
          + (outstanding > 0 ? " · " + outstanding + " materials outstanding" : "");
    }

    List<String> status(final IColony colony)
    {
        final var results = reports.get(ColonyAutopilot.colonyKey(colony));
        return !enabled(colony) ? List.of("Construction teamwork · using normal MineColonies scheduling")
          : results == null ? List.of("Construction teamwork · awaiting review") : results.lines;
    }
}
