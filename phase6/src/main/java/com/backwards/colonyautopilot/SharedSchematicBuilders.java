// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import com.ldtteam.structurize.blueprints.v1.Blueprint;
import com.ldtteam.structurize.placement.StructurePlacer;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.workorders.WorkOrderType;
import com.minecolonies.api.entity.citizen.AbstractEntityCitizen;
import com.minecolonies.api.items.component.ColonyId;
import com.minecolonies.api.util.InventoryUtils;
import com.minecolonies.api.util.Tuple;
import com.minecolonies.core.colony.buildings.utils.BuilderBucket;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingBuilder;
import com.minecolonies.core.colony.jobs.JobBuilder;
import com.minecolonies.core.colony.workorders.WorkOrderBuilding;
import com.minecolonies.core.entity.ai.workers.util.BuildingProgressStage;
import com.minecolonies.core.entity.ai.workers.util.BuildingStructureHandler;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** The lead keeps the native work order and iterator. Each helper owns one distinct, stocked material group. */
public final class SharedSchematicBuilders
{
    private static final int MAX_VOLUME = 8192;
    private static final int MAX_BUILDINGS = 320;
    private static final int MIN_SIDE = 6;
    private static final int MAX_HELPER_CELLS = 16;
    private static final int MAX_CANDIDATES = 4;
    private static final int MAX_DISTANCE = 48 * 48;
    private static final int MAX_NO_PROGRESS = 440;
    private static final int RETRY_TICKS = 120;
    private static final int LEASE_TICKS = 1800;
    private static final int LOAN_COOLDOWN = 600;
    private static final int URGENT_PRIORITY_DIFFERENCE = 3;
    private static final String TASK_PREFIX = "builder-assist/";
    private static final Map<ColonyId, Map<UUID, Crew>> CREWS = new HashMap<>();
    private static final Map<ColonyId, Map<BlockPos, Review>> REVIEWS = new HashMap<>();
    private static final Map<ColonyId, Map<Integer, String>> REPORTS = new HashMap<>();
    private static final Map<ColonyId, Map<UUID, Long>> RETURNED = new HashMap<>();

    private SharedSchematicBuilders() {}

    public interface Worker
    {
        ICitizenData citizen();
        boolean walk(BlockPos pos);
        boolean collect(ItemStack stack);
        boolean place(BlockPos pos, BlockState expected, Blueprint rotated, BlockPos anchor);
    }

    public interface StructureAccess
    {
        Tuple<StructurePlacer, ? extends BuildingStructureHandler<?, ?>> colonyautopilot$structure();
    }

    private record Cell(BlockPos pos, BlockState state, boolean clear) {}

    private record Candidate(BuildingBuilder hut, ICitizenData worker, Crew home) {}

    private record Review(int order, boolean requested, long tick) {}

    record StockReservations(Map<BuildingBuilder, List<ItemStack>> forLead, Map<BuildingBuilder, ItemStack> fromHelper)
    {
        private static final StockReservations EMPTY = new StockReservations(Map.of(), Map.of());
    }

    private static final class Crew
    {
        final BuildingBuilder lead;
        final BuildingBuilder helperHut;
        final ICitizenData helper;
        final WorkOrderBuilding order;
        final BuildingStructureHandler<?, ?> handler;
        final BlockPos first;
        final BlockPos last;
        final ItemStack stock;
        final Map<BlockPos, BlockState> remaining = new LinkedHashMap<>();
        final CooperativeTasks.Ledger ledger;
        final CooperativeTasks.Lease lease;
        final UUID leadWorker;
        final Crew home;
        long readySince = -1;
        long lastProgress;
        int placed;

        Crew(final BuildingBuilder lead, final BuildingBuilder helperHut, final ICitizenData helper,
          final WorkOrderBuilding order, final BuildingStructureHandler<?, ?> handler, final ItemStack stock,
          final BlockPos first, final BlockPos last, final List<Cell> cells, final CooperativeTasks.Ledger ledger, final CooperativeTasks.Lease lease,
          final UUID leadWorker, final long now, final Crew home)
        {
            this.lead = lead;
            this.helperHut = helperHut;
            this.helper = helper;
            this.order = order;
            this.handler = handler;
            this.first = first;
            this.last = last;
            this.stock = stock;
            cells.forEach(cell -> remaining.put(cell.pos(), cell.state()));
            this.ledger = ledger;
            this.lease = lease;
            this.leadWorker = leadWorker;
            this.home = home;
            lastProgress = now;
        }
    }

    private static boolean enabled(final IColony colony)
    {
        return CooperationDirector.enabled(colony) && AutopilotConfig.get(colony, AutopilotConfig.COOP_CONSTRUCTION)
          && AutopilotConfig.get(colony, AutopilotConfig.COOP_SHARED_SCHEMATIC)
          && AutopilotConfig.get(colony, AutopilotConfig.COOP_MAX_WORKERS) >= 2;
    }

    public static void plan(final ICitizenData lead, final BuildingStructureHandler<?, ?> handler)
    {
        if (handler == null || !(lead.getWorkBuilding() instanceof BuildingBuilder leadHut)
              || !(leadHut.getWorkOrder() instanceof WorkOrderBuilding order)
              || !supported(order.getWorkOrderType())
              || !leadHut.getID().equals(order.getClaimedBy()))
        {
            return;
        }
        final IColony colony = leadHut.getColony();
        if (!enabled(colony) || !(colony.getWorld() instanceof ServerLevel level) || !CooperationDirector.canSchedule(colony, level)
              || !available(lead) || !BuilderCrewPolicy.isForeman(lead) || SpatialWorkSafety.accessBlocked(leadHut, order))
        {
            return;
        }
        final boolean localCrew = leadHut.getClass() == BuildingBuilder.class && BuilderCrewPolicy.enabled(colony);
        if (order.isRequested() && (!localCrew || handler.getStage() != BuildingProgressStage.BUILD_SOLID
              || leadHut.getRequiredResources() == null))
        {
            return;
        }
        final var key = ColonyAutopilot.colonyKey(colony);
        final long now = level.getGameTime();
        final var intent = localCrew ? savedLoan(colony, level) : null;
        final boolean recoveringTarget = intent != null && intent.destination() == order.getID();
        final boolean recoveringHome = intent != null && intent.origin() == order.getID();
        if (localCrew)
        {
            final var reviews = REVIEWS.computeIfAbsent(key, ignored -> new HashMap<>());
            final var previous = reviews.get(leadHut.getID());
            if (previous != null && previous.order() == order.getID() && previous.requested() == order.isRequested()
                  && now - previous.tick() < RETRY_TICKS)
            {
                return;
            }
            reviews.put(leadHut.getID(), new Review(order.getID(), order.isRequested(), now));
        }
        final var crews = CREWS.computeIfAbsent(key, ignored -> new HashMap<>());
        final int maxHelpers = AutopilotConfig.get(colony, AutopilotConfig.COOP_MAX_WORKERS) - 1;
        final var active = activeCrews(leadHut, level);
        if (active.size() >= maxHelpers || !localCrew && !active.isEmpty())
        {
            return;
        }
        final Blueprint blueprint = handler.getBluePrint();
        final long volume = blueprint == null ? 0 : (long) blueprint.getSizeX() * blueprint.getSizeY() * blueprint.getSizeZ();
        final var buildings = colony.getServerBuildingManager().getBuildings().values();
        if (volume < 2 * MIN_SIDE || volume > MAX_VOLUME || buildings.size() > MAX_BUILDINGS
              || blueprint.getEntities().length != 0)
        {
            return;
        }
        final var snapshot = colony.getServerBuildingManager().getBuilding(order.getLocation());
        final BlockPos anchor = order.getLocation();
        final BlockPos origin = anchor.subtract(blueprint.getPrimaryBlockOffset());
        final BlockPos last = origin.offset(blueprint.getSizeX() - 1, blueprint.getSizeY() - 1, blueprint.getSizeZ() - 1);
        if (snapshot == null || snapshot.isDeconstructed() || blockedSite(colony, level, order, origin, last))
        {
            report(key, order, "the current site overlaps protected ground or another work order");
            return;
        }
        final var neighbor = buildings.stream().filter(building -> building != snapshot && !building.isDeconstructed()
          && SiteSelector.boxOf(building).intersects(origin.getX(), origin.getZ(), last.getX(), last.getZ())).findFirst();
        if (neighbor.isPresent())
        {
            report(key, order, "the schematic overlaps " + neighbor.get().getBuildingDisplayName()
              + " at " + neighbor.get().getID().toShortString());
            return;
        }
        final var groups = new LinkedHashMap<BlockState, List<Cell>>();
        final Set<BlockState> obstructedGroups = new HashSet<>();
        final var protections = ProtectedZones.get(level).boxesFor(colony.getID());
        for (final var block : blueprint.getBlockInfoAsList())
        {
            final BlockState state = block.getState();
            final BlockPos pos = origin.offset(block.getPos());
            if (order.getWorkOrderType() == WorkOrderType.REPAIR && (!level.isLoaded(pos)
                  || !pos.equals(anchor) && unsafeRepairCell(level, pos, state, block.hasTileEntityData())))
            {
                report(key, order, "repair needs native inspection of an occupied or unsupported cell");
                return;
            }
            if (!NativeBuilderPlacement.plainSolid(state))
            {
                continue;
            }
            if ((localCrew || order.getWorkOrderType() == WorkOrderType.REPAIR) && level.isLoaded(pos) && level.getBlockState(pos) == state)
            {
                continue;
            }
            final boolean supportUnchanged = block.getPos().getY() == 0 || level.isLoaded(pos.below())
              && level.getBlockState(pos.below()) == blueprint.getBlockState(block.getPos().below());
            final boolean reachableCell = !block.hasTileEntityData() && supportUnchanged && clear(colony, level, pos, protections);
            if (!reachableCell)
            {
                obstructedGroups.add(state);
            }
            final var group = groups.computeIfAbsent(state, ignored -> new ArrayList<>());
            group.add(new Cell(pos, state, reachableCell));
        }
        TickBudget.spend(1 + (int) volume / 16 + buildings.size());
        final int unassignedCells = groups.values().stream().mapToInt(List::size).sum();
        final boolean resumed = localCrew && order.isRequested();
        if (unassignedCells < (resumed || recoveringHome ? 1 : 2 * MIN_SIDE))
        {
            report(key, order, "too few independent solid blocks");
            return;
        }
        final List<Candidate> candidates = new ArrayList<>();
        final int localHelpers = localCrew ? Math.min(maxHelpers, BuilderCrewPolicy.capacity(leadHut) - 1) : 0;
        if (localHelpers > 0 && !leadHut.isDeconstructed() && level.isLoaded(leadHut.getID()))
        {
            leadHut.getAllAssignedCitizen().stream().filter(worker -> !lead.getUUID().equals(worker.getUUID()))
              .filter(worker -> worker.getWorkBuilding() == leadHut && available(worker) && !crews.containsKey(worker.getUUID()))
              .sorted(Comparator.comparingInt(ICitizenData::getId)).limit(localHelpers)
              .forEach(worker -> candidates.add(new Candidate(leadHut, worker, null)));
        }
        buildings.stream().filter(BuildingBuilder.class::isInstance).map(BuildingBuilder.class::cast)
          .filter(hut -> hut != leadHut && !hut.hasWorkOrder() && !hut.isDeconstructed() && hut.getBuildingLevel() > 0
            && level.isLoaded(hut.getID()) && hut.getID().distSqr(anchor) <= MAX_DISTANCE && order.canBuild(hut)
            && hut.getAllAssignedCitizen().size() == 1
            && crews.values().stream().noneMatch(crew -> crew.helperHut == hut))
          .sorted(Comparator.comparingDouble((BuildingBuilder hut) -> hut.getID().distSqr(anchor)).thenComparing(BuildingBuilder::getID))
          .limit(MAX_CANDIDATES).forEach(hut -> candidates.add(new Candidate(hut, hut.getAllAssignedCitizen().iterator().next(), null)));
        if (localCrew && order.isRequested() && AutopilotConfig.get(colony, AutopilotConfig.COOP_URGENT_BUILDER_REASSIGNMENT)
              && crews.values().stream().noneMatch(crew -> crew.home != null))
        {
            if (recoveringTarget)
            {
                final var home = crews.get(intent.worker());
                if (home != null && home.order.getID() == intent.origin() && valid(home, level) && canStart(home))
                {
                    candidates.addFirst(new Candidate(home.helperHut, home.helper, home));
                }
            }
            else if (intent == null)
            {
                crews.values().stream().filter(home -> loanCandidate(home, leadHut, order, level, crews))
                  .sorted(Comparator.comparingInt(home -> home.helper.getId())).limit(MAX_CANDIDATES)
                  .forEach(home -> candidates.add(new Candidate(home.helperHut, home.helper, home)));
            }
        }
        final Set<BlockPos> assigned = new HashSet<>();
        final Set<BlockState> assignedStates = new HashSet<>();
        for (final var crew : active)
        {
            assigned.addAll(crew.remaining.keySet());
            assignedStates.addAll(crew.remaining.values());
        }
        int helpers = active.size();
        int localAssigned = (int) active.stream().filter(crew -> crew.helperHut == leadHut).count();
        int remainingCells = unassignedCells - assigned.size();
        for (final Candidate candidate : candidates)
        {
            if (helpers >= maxHelpers)
            {
                break;
            }
            final BuildingBuilder hut = candidate.hut();
            final ICitizenData helper = candidate.worker();
            final Crew home = candidate.home();
            if (helper.getWorkBuilding() != hut || !available(helper) || crews.get(helper.getUUID()) != home
                  || WorkforceDirector.protectedEmployment(colony, helper))
            {
                continue;
            }
            final boolean sameHut = hut == leadHut;
            if (sameHut && localAssigned >= localHelpers)
            {
                continue;
            }
            final boolean finishing = sameHut && (resumed || recoveringHome && helper.getUUID().equals(intent.worker()))
              || home != null && recoveringTarget;
            final var unchecked = groups.entrySet().iterator();
            while (unchecked.hasNext())
            {
                final var entry = unchecked.next();
                final var targets = entry.getValue();
                if (obstructedGroups.contains(entry.getKey()) || assignedStates.contains(entry.getKey())
                      || targets.size() < (finishing ? 1 : MIN_SIDE) || targets.size() > MAX_HELPER_CELLS
                      || !finishing && remainingCells - targets.size() < MIN_SIDE
                      || targets.stream().anyMatch(cell -> assigned.stream().anyMatch(other -> other.distSqr(cell.pos()) < 9))
                      || !sameHut && home == null && !separateHutWork(leadHut, hut, targets, groups, entry.getKey()))
                {
                    continue;
                }
                final ItemStack stock = new ItemStack(entry.getKey().getBlock().asItem());
                final var materialId = BuiltInRegistries.ITEM.getKey(stock.getItem());
                if (recoveringHome && helper.getUUID().equals(intent.worker()) != materialId.equals(intent.homeMaterial())
                      || recoveringTarget && home != null && !intent.material().equals(materialId)
                      || (home == null ? !hasStock(hut, helper, stock, targets.size()) : !fundedLoan(home, leadHut, lead, stock, targets)) || order.isRequested()
                      && reservedStock(leadHut, stock, targets.size(), leadHut.getRequiredResources()) == null)
                {
                    continue;
                }
                final var ledger = CooperativeTasks.get(level).ledger(colony.getID());
                final String task = TASK_PREFIX + order.getID() + "/" + helper.getUUID();
                final String project = NativeConstructionTeams.id(order);
                ledger.forget(task);
                final var claims = cellClaims(hut, stock, targets.stream().map(Cell::pos).toList(), sameHut);
                final Set<String> retained;
                if (home == null) { retained = Set.of(); }
                else
                {
                    if (crews.values().stream().anyMatch(crew -> crew.home != null)) { break; }
                    retained = ledger.task(home.lease.task()).claims();
                    claims.addAll(retained);
                }
                if (!ledger.offer(task, project, order.getPriority(), claims, Set.of()))
                {
                    continue;
                }
                final int projectLimit = AutopilotConfig.get(colony, AutopilotConfig.COOP_MAX_PROJECTS);
                final int workerLimit = AutopilotConfig.get(colony, AutopilotConfig.COOP_MAX_WORKERS);
                final var lease = home == null ? ledger.acquire(task, helper.getUUID(), now, LEASE_TICKS, projectLimit, workerLimit)
                  : ledger.exchange(home.lease, task, retained, now, LEASE_TICKS, projectLimit, workerLimit);
                if (lease == null)
                {
                    ledger.forget(task);
                    continue;
                }
                final var sorted = targets.stream().sorted(Comparator
                  .comparingDouble((Cell cell) -> cell.pos().distSqr(hut.getID())).thenComparing(Cell::pos)).toList();
                crews.put(helper.getUUID(), new Crew(leadHut, hut, helper, order, handler, stock, origin, last, sorted, ledger, lease, lead.getUUID(), now, home));
                if (home != null)
                {
                    ledger.forget(home.lease.task());
                    CooperativeTasks.get(level).builderLoan(colony.getID(), new CooperativeTasks.BuilderLoan(home.order.getID(), order.getID(),
                      helper.getId(), helper.getUUID(), BuiltInRegistries.ITEM.getKey(home.stock.getItem()), materialId, now + LEASE_TICKS));
                    ColonyAutopilot.LOGGER.info("[{}] {} temporarily reassigned from construction order #{} to urgent order #{}", colony.getName(),
                      helper.getName(), home.order.getID(), order.getID());
                }
                unchecked.remove();
                targets.forEach(cell -> assigned.add(cell.pos()));
                assignedStates.add(entry.getKey());
                remainingCells -= targets.size();
                helpers++;
                if (sameHut) { localAssigned++; }
                break;
            }
        }
        if (helpers == 0)
        {
            report(key, order, "no eligible Builder with a stocked, clear block group");
        }
        else
        {
            final var reports = REPORTS.get(key);
            if (reports != null) { reports.remove(order.getID()); }
        }
    }

    private static Set<String> cellClaims(final BuildingBuilder hut, final ItemStack stock, final Iterable<BlockPos> cells, final boolean itemSpecific)
    {
        final var claims = new HashSet<String>();
        cells.forEach(pos -> claims.add("builder-cell/" + pos.asLong()));
        final String rack = "builder-stock/" + hut.getID().asLong();
        claims.add(itemSpecific ? rack + "/" + BuiltInRegistries.ITEM.getKey(stock.getItem()) : rack);
        return claims;
    }

    private static boolean loanCandidate(final Crew home, final BuildingBuilder target, final WorkOrderBuilding order,
      final ServerLevel level, final Map<UUID, Crew> crews)
    {
        final var colony = target.getColony();
        final long now = level.getGameTime();
        return home.lead == home.helperHut && home.lead != target && home.home == null && canStart(home) && valid(home, level)
          && home.placed > 0 && !home.remaining.isEmpty()
          && !EmergencyDirector.prioritizeConstruction(colony, home.order)
          && (EmergencyDirector.prioritizeConstruction(colony, order) || (long) order.getPriority() - home.order.getPriority() >= URGENT_PRIORITY_DIFFERENCE)
          && order.canBuild(home.helperHut) && home.helperHut.getID().distSqr(order.getLocation()) <= MAX_DISTANCE
          && RETURNED.getOrDefault(ColonyAutopilot.colonyKey(colony), Map.of()).getOrDefault(home.helper.getUUID(), 0L) <= now
          && crews.values().stream().anyMatch(peer -> peer != home && peer.lead == home.lead && peer.helperHut == home.lead
            && peer.home == null && !peer.remaining.isEmpty() && canStart(peer) && valid(peer, level)
            && hasStock(peer.helperHut, peer.helper, peer.stock, peer.remaining.size()));
    }

    private static CooperativeTasks.BuilderLoan savedLoan(final IColony colony, final ServerLevel level)
    {
        if (!AutopilotConfig.get(colony, AutopilotConfig.COOP_URGENT_BUILDER_REASSIGNMENT)) { return null; }
        final var saved = CooperativeTasks.find(level);
        final var intent = saved == null ? null : saved.builderLoan(colony.getID());
        if (intent == null || intent.until() <= level.getGameTime()) { return null; }
        final var orders = colony.getWorkManager();
        final var worker = colony.getCitizenManager().getCivilian(intent.citizen());
        final var home = orders.getWorkOrder(intent.origin());
        final var target = orders.getWorkOrder(intent.destination());
        return worker != null && intent.worker().equals(worker.getUUID()) && worker.getWorkBuilding() instanceof BuildingBuilder hut
          && home instanceof WorkOrderBuilding && target instanceof WorkOrderBuilding && supported(target.getWorkOrderType())
          && hut.getWorkOrder() == home && hut.getID().equals(home.getClaimedBy()) && !worker.isPaused()
          && !WorkforceDirector.protectedEmployment(colony, worker) ? intent : null;
    }

    /** Keep the current native cell and bill intact while a saved loan is reacquired. */
    private static String pendingStock(final BuildingBuilder lead, final BuilderBucket bucket, final ServerLevel level)
    {
        final var colony = lead.getColony();
        final var intent = savedLoan(colony, level);
        if (intent == null || lead.getWorkOrder() == null || lead.getWorkOrder().getID() != intent.destination()
              || !lead.getID().equals(lead.getWorkOrder().getClaimedBy()) || bucket == null
              || CREWS.getOrDefault(ColonyAutopilot.colonyKey(colony), Map.of()).values().stream().anyMatch(crew -> crew.home != null))
        {
            return null;
        }
        final var worker = colony.getCitizenManager().getCivilian(intent.citizen());
        final var item = BuiltInRegistries.ITEM.getOptional(intent.material()).orElse(null);
        if (item == null || !available(worker) || !level.isLoaded(worker.getWorkBuilding().getID())) { return null; }
        final ItemStack stock = new ItemStack(item);
        final int units = carried(worker, stock);
        if (units == 0) { return null; }
        final var resources = lead.getNeededResources();
        return bucket.getResourceMap().entrySet().stream().filter(entry -> entry.getValue() > 0 && entry.getValue() <= units
          && resources.containsKey(entry.getKey()) && ItemStack.isSameItemSameComponents(stock, resources.get(entry.getKey()).getItemStack()))
          .map(Map.Entry::getKey).findFirst().orElse(null);
    }

    public static boolean awaitingLoan(final BuildingBuilder lead)
    {
        return lead.getColony().getWorld() instanceof ServerLevel level && pendingStock(lead, lead.getRequiredResources(), level) != null;
    }

    private static boolean fundedLoan(final Crew home, final BuildingBuilder target, final ICitizenData foreman,
      final ItemStack stock, final List<Cell> cells)
    {
        final var worker = home.helper.getEntity().orElse(null);
        if (worker == null || carried(home.helper, stock) < cells.size() || !hasStock(home.helperHut, home.helper, home.stock, home.remaining.size())
              || cells.stream().anyMatch(cell -> cell.pos().distSqr(worker.blockPosition()) > MAX_DISTANCE)
              || home.lead.getNeededResources().values().stream().anyMatch(resource -> ItemStack.isSameItemSameComponents(stock, resource.getItemStack())))
        {
            return false;
        }
        return target.getNeededResources().values().stream().allMatch(resource -> ItemStack.isSameItemSameComponents(stock, resource.getItemStack())
          || hasStock(target, foreman, resource.getItemStack(), resource.getAmount()));
    }

    private static void report(final ColonyId colony, final WorkOrderBuilding order, final String reason)
    {
        REPORTS.computeIfAbsent(colony, ignored -> new LinkedHashMap<>()).put(order.getID(), reason);
    }

    private static boolean separateHutWork(final BuildingBuilder lead, final BuildingBuilder helper, final List<Cell> targets,
      final Map<BlockState, List<Cell>> groups, final BlockState material)
    {
        return targets.stream().allMatch(cell -> cell.pos().distSqr(lead.getID()) - cell.pos().distSqr(helper.getID()) >= 16)
          && groups.values().stream().flatMap(List::stream).filter(cell -> cell.state() != material && cell.clear()
            && cell.pos().distSqr(helper.getID()) - cell.pos().distSqr(lead.getID()) >= 16).limit(MIN_SIDE).count() >= MIN_SIDE;
    }

    private static boolean supported(final WorkOrderType type)
    {
        return type == WorkOrderType.BUILD || type == WorkOrderType.UPGRADE || type == WorkOrderType.REPAIR;
    }

    private static boolean hasStock(final BuildingBuilder hut, final ICitizenData helper, final ItemStack material, final int amount)
    {
        final int carried = carried(helper, material);
        final var rack = hut.getTileEntity();
        return carried >= amount || rack != null && carried + InventoryUtils.getItemCountInProvider(rack,
          stack -> ItemStack.isSameItemSameComponents(material, stack)) >= amount;
    }

    private static int carried(final ICitizenData helper, final ItemStack material)
    {
        return InventoryUtils.getItemCountInItemHandler(helper.getInventory(), stack -> ItemStack.isSameItemSameComponents(material, stack));
    }

    private static boolean funded(final Crew crew)
    {
        return crew.home == null ? hasStock(crew.helperHut, crew.helper, crew.stock, crew.remaining.size())
          : carried(crew.helper, crew.stock) >= crew.remaining.size();
    }

    static StockReservations fundedStock(final IColony colony)
    {
        final var crews = CREWS.get(ColonyAutopilot.colonyKey(colony));
        if (crews == null || crews.isEmpty() || !enabled(colony) || !(colony.getWorld() instanceof ServerLevel level))
        {
            return StockReservations.EMPTY;
        }
        final Map<BuildingBuilder, List<ItemStack>> forLead = new HashMap<>();
        final Map<BuildingBuilder, ItemStack> fromHelper = new HashMap<>();
        final var protections = ProtectedZones.get(level).boxesFor(colony.getID());
        for (final Crew crew : crews.values())
        {
            final int units = crew.remaining.size();
            // The economy already counts all workers and racks of the lead hut.
            if (crew.lead == crew.helperHut || units == 0 || !valid(crew, level) || blockedSite(colony, level, crew.order, crew.first, crew.last)
                  || crew.remaining.keySet().stream().anyMatch(pos -> !remainingCellClear(crew, level, pos, protections))
                  || !funded(crew))
            {
                continue;
            }
            final ItemStack reserved = crew.stock.copyWithCount(units);
            if (crew.home == null) { fromHelper.put(crew.helperHut, reserved); }
            if (reservedStock(crew, crew.lead.getRequiredResources()) != null)
            {
                forLead.computeIfAbsent(crew.lead, unused -> new ArrayList<>()).add(reserved);
            }
        }
        return new StockReservations(forLead, fromHelper);
    }

    private static boolean remainingCellClear(final Crew crew, final ServerLevel level, final BlockPos pos,
      final List<SiteSelector.Footprint> protections)
    {
        final var below = pos.subtract(crew.first).below();
        return clear(crew.lead.getColony(), level, pos, protections)
          && (below.getY() < 0 || level.getBlockState(pos.below()) == crew.handler.getBluePrint().getBlockState(below));
    }

    private static boolean unsafeRepairCell(final ServerLevel level, final BlockPos pos, final BlockState state, final boolean tile)
    {
        final var actual = level.getBlockState(pos);
        return tile || actual.hasBlockEntity() || !actual.getFluidState().isEmpty()
          || actual != state && (!actual.isAir() || !NativeBuilderPlacement.plainSolid(state));
    }

    private static boolean blockedSite(final IColony colony, final ServerLevel level, final WorkOrderBuilding order, final BlockPos first, final BlockPos last)
    {
        if (ProtectedZones.get(level).boxesFor(colony.getID()).stream()
              .anyMatch(zone -> zone.intersects(first.getX(), first.getZ(), last.getX(), last.getZ())))
        {
            return true;
        }
        return NativeConstructionTeams.conflictsWithCrew(colony, order, first, last);
    }

    private static boolean clear(final IColony colony, final ServerLevel level, final BlockPos pos, final List<SiteSelector.Footprint> protections)
    {
        return !level.isOutsideBuildHeight(pos) && level.isLoaded(pos) && level.isLoaded(pos.below())
          && IColonyManager.getInstance().getColonyByPosFromWorld(level, pos) == colony
          && level.getBlockState(pos).isAir() && level.getBlockState(pos.below()).isFaceSturdy(level, pos.below(), Direction.UP)
          && protections.stream().noneMatch(zone -> zone.intersects(pos.getX(), pos.getZ(), pos.getX(), pos.getZ()));
    }

    private static boolean available(final ICitizenData citizen)
    {
        return citizen.getJob() != null && citizen.getJob().getClass() == JobBuilder.class && !citizen.isPaused()
          && citizen.getSaturation() >= 6 && citizen.getEntity().filter(AbstractEntityCitizen::isAlive).isPresent()
          && (citizen.getCitizenDiseaseHandler() == null || !citizen.getCitizenDiseaseHandler().isSick());
    }

    private static boolean valid(final Crew crew, final ServerLevel level)
    {
        final long now = level.getGameTime();
        return crew.ledger.owns(crew.lease) && assignedToOrder(crew, level)
          && (crew.readySince < 0 || now - Math.max(crew.readySince, crew.lastProgress) < MAX_NO_PROGRESS)
          && (crew.home == null || AutopilotConfig.get(crew.lead.getColony(), AutopilotConfig.COOP_URGENT_BUILDER_REASSIGNMENT)
            && assignedToOrder(crew.home, level));
    }

    private static boolean assignedToOrder(final Crew crew, final ServerLevel level)
    {
        final var colony = crew.lead.getColony();
        final var foreman = BuilderCrewPolicy.foreman(crew.lead);
        return enabled(colony) && crew.lead.getWorkOrder() == crew.order && crew.lead.getID().equals(crew.order.getClaimedBy())
          && level.isLoaded(crew.lead.getID()) && level.isLoaded(crew.helperHut.getID())
          && !crew.lead.isDeconstructed() && !crew.helperHut.isDeconstructed()
          && (crew.helperHut == crew.lead ? BuilderCrewPolicy.enabled(colony)
            : crew.home != null ? crew.helperHut.getWorkOrder() == crew.home.order : !crew.helperHut.hasWorkOrder())
          && crew.helper.getWorkBuilding() == crew.helperHut && available(crew.helper)
          && !WorkforceDirector.protectedEmployment(colony, crew.helper)
          && foreman != null && crew.leadWorker.equals(foreman.getUUID()) && available(foreman);
    }

    public static void resume(final ICitizenData foreman, final BuildingStructureHandler<?, ?> handler)
    {
        if (BuilderCrewPolicy.enabled(foreman.getColony()))
        {
            plan(foreman, handler);
        }
    }

    private static List<Crew> activeCrews(final BuildingBuilder lead, final ServerLevel level)
    {
        final var order = lead.getWorkOrder();
        final var crews = CREWS.get(ColonyAutopilot.colonyKey(lead.getColony()));
        if (order == null || crews == null)
        {
            return List.of();
        }
        final List<Crew> found = new ArrayList<>();
        for (final var crew : List.copyOf(crews.values()))
        {
            final var local = crew.lead == lead ? crew : crew.home != null && crew.home.lead == lead ? crew.home : null;
            if (local != null && local.order == order)
            {
                if (valid(crew, level))
                {
                    found.add(local);
                }
                else
                {
                    drop(crew, level);
                    final var returned = crews.get(local.helper.getUUID());
                    if (returned != null && returned.lead == lead && returned.order == order) { found.add(returned); }
                }
            }
        }
        return found;
    }

    public static boolean hasCrew(final BuildingBuilder lead)
    {
        final var crews = CREWS.get(ColonyAutopilot.colonyKey(lead.getColony()));
        final var order = lead.getWorkOrder();
        return crews != null && order != null && crews.values().stream().anyMatch(crew -> crew.lead == lead && crew.order == order
          || crew.home != null && crew.home.lead == lead && crew.home.order == order);
    }

    public static boolean hasHelperAssignment(final ICitizenData citizen)
    {
        if (citizen == null || !(citizen.getWorkBuilding() instanceof BuildingBuilder hut)
              || !(hut.getColony().getWorld() instanceof ServerLevel level) || !enabled(hut.getColony()))
        {
            return false;
        }
        final var crew = CREWS.getOrDefault(ColonyAutopilot.colonyKey(hut.getColony()), Map.of()).get(citizen.getUUID());
        return crew != null && crew.helper == citizen && valid(crew, level) && canStart(crew);
    }

    private static boolean canStart(final Crew crew)
    {
        return crew.order.isRequested() && crew.handler.getStage() == BuildingProgressStage.BUILD_SOLID;
    }

    public static boolean holdLeadCell(final BuildingBuilder lead, final BuildingStructureHandler<?, ?> handler, final BlockPos pos)
    {
        if (!enabled(lead.getColony()) || !(lead.getColony().getWorld() instanceof ServerLevel level))
        {
            return false;
        }
        final var crew = activeCrews(lead, level).stream()
          .filter(assignment -> assignment.handler == handler && assignment.remaining.containsKey(pos)).findFirst().orElse(null);
        if (crew == null)
        {
            final String pending = pendingStock(lead, lead.getRequiredResources(), level);
            if (pending == null) { return false; }
            final var resource = lead.getNeededResources().get(pending);
            final var expected = handler.getBluePrint().getBlockState(pos.subtract(lead.getWorkOrder().getLocation())
              .offset(handler.getBluePrint().getPrimaryBlockOffset()));
            return NativeBuilderPlacement.plainSolid(expected) && expected.getBlock().asItem() == resource.getItemStack().getItem()
              && level.isLoaded(pos) && level.getBlockState(pos).isAir();
        }
        if (!remainingCellClear(crew, level, pos, ProtectedZones.get(level).boxesFor(lead.getColony().getID()))
              || !funded(crew))
        {
            final var crews = CREWS.get(ColonyAutopilot.colonyKey(lead.getColony()));
            final var assignment = crews.get(crew.helper.getUUID());
            if (assignment != null) { drop(assignment, level); }
            return false;
        }
        return true;
    }

    public static BuilderBucket unreserved(final BuildingBuilder lead, final BuilderBucket bucket)
    {
        if (bucket == null || !enabled(lead.getColony()) || !(lead.getColony().getWorld() instanceof ServerLevel level))
        {
            return bucket;
        }
        if (bucket != lead.getRequiredResources())
        {
            return bucket;
        }
        BuilderBucket filtered = null;
        final String pending = pendingStock(lead, bucket, level);
        if (pending != null)
        {
            filtered = new BuilderBucket();
            filtered.getResourceMap().putAll(bucket.getResourceMap());
            filtered.removeResources(pending);
        }
        for (final var crew : activeCrews(lead, level))
        {
            final String reserved = funded(crew) ? reservedStock(crew, bucket) : null;
            if (reserved != null)
            {
                if (filtered == null)
                {
                    filtered = new BuilderBucket();
                    filtered.getResourceMap().putAll(bucket.getResourceMap());
                }
                filtered.removeResources(reserved);
            }
        }
        return filtered == null ? bucket : filtered;
    }

    private static String reservedStock(final Crew crew, final BuilderBucket bucket)
    {
        return reservedStock(crew.lead, crew.stock, crew.remaining.size(), bucket);
    }

    private static String reservedStock(final BuildingBuilder lead, final ItemStack material, final int count, final BuilderBucket bucket)
    {
        if (bucket == null)
        {
            return null;
        }
        final var resources = lead.getNeededResources();
        for (final var entry : bucket.getResourceMap().entrySet())
        {
            final var resource = resources.get(entry.getKey());
            if (resource != null && ItemStack.isSameItemSameComponents(material, resource.getItemStack())
                  && resource.getAmount() == count && entry.getValue() == resource.getAmount())
            {
                return entry.getKey();
            }
        }
        return null;
    }

    public static boolean tickHelper(final Worker worker)
    {
        final ICitizenData citizen = worker.citizen();
        if (!(citizen.getWorkBuilding() instanceof BuildingBuilder hut) || !(hut.getColony().getWorld() instanceof ServerLevel level)
              || !enabled(hut.getColony()))
        {
            return false;
        }
        final var crew = CREWS.getOrDefault(ColonyAutopilot.colonyKey(hut.getColony()), Map.of()).get(citizen.getUUID());
        if (crew == null || crew.helper != citizen)
        {
            return false;
        }
        final var intent = crew.home == null ? savedLoan(hut.getColony(), level) : null;
        if (intent != null && intent.origin() == crew.order.getID() && intent.worker().equals(citizen.getUUID()))
        {
            return true;
        }
        if (!valid(crew, level) || crew.remaining.isEmpty())
        {
            drop(crew, level);
            return false;
        }
        if (SpatialWorkSafety.accessBlocked(crew.lead, crew.order)) { return true; }
        final var bucket = crew.lead.getRequiredResources();
        if (!canStart(crew) || bucket == null)
        {
            return false;
        }
        if (reservedStock(crew, bucket) == null || crew.home != null && !funded(crew))
        {
            drop(crew, level);
            return false;
        }
        if (crew.readySince < 0)
        {
            crew.readySince = level.getGameTime();
        }
        final var nearest = crew.remaining.entrySet().iterator().next();
        final BlockPos pos = nearest.getKey();
        final BlockState state = nearest.getValue();
        final var blueprint = crew.handler.getBluePrint();
        if (blockedSite(hut.getColony(), level, crew.order, crew.first, crew.last)
              || !remainingCellClear(crew, level, pos, ProtectedZones.get(level).boxesFor(hut.getColony().getID())))
        {
            drop(crew, level);
            return false;
        }
        if (CooperationDirector.canSchedule(hut.getColony(), level) && worker.collect(crew.stock) && worker.walk(pos)
              && worker.place(pos, state, blueprint, crew.order.getLocation()))
        {
            crew.lead.reduceNeededResource(crew.stock, 1);
            crew.remaining.remove(pos);
            crew.lastProgress = level.getGameTime();
            crew.placed++;
            if (crew.remaining.isEmpty())
            {
                drop(crew, level);
            }
        }
        return true;
    }

    private static void drop(final Crew crew, final ServerLevel level)
    {
        final var colony = crew.lead.getColony();
        final var key = ColonyAutopilot.colonyKey(colony);
        final var crews = CREWS.get(key);
        if (crews == null || crews.get(crew.helper.getUUID()) != crew) { return; }
        if (crew.home != null)
        {
            CooperativeTasks.get(level).builderLoan(colony.getID(), null);
            RETURNED.computeIfAbsent(key, ignored -> new HashMap<>()).put(crew.helper.getUUID(), level.getGameTime() + LOAN_COOLDOWN);
            final var returned = returnHome(crew, level);
            if (returned != null)
            {
                crews.put(crew.helper.getUUID(), returned);
                ColonyAutopilot.LOGGER.info("[{}] {} returned to construction order #{} from urgent order #{}", colony.getName(),
                  crew.helper.getName(), returned.order.getID(), crew.order.getID());
                return;
            }
        }
        retire(crew, level);
        crews.remove(crew.helper.getUUID(), crew);
    }

    private static Crew returnHome(final Crew crew, final ServerLevel level)
    {
        final Crew home = crew.home;
        final var colony = home.lead.getColony();
        if (!crew.ledger.owns(crew.lease) || !assignedToOrder(home, level) || !canStart(home) || home.remaining.isEmpty() || !funded(home)
              || reservedStock(home, home.lead.getRequiredResources()) == null || blockedSite(colony, level, home.order, home.first, home.last))
        {
            return null;
        }
        final var protections = ProtectedZones.get(level).boxesFor(colony.getID());
        if (home.remaining.keySet().stream().anyMatch(pos -> !remainingCellClear(home, level, pos, protections))) { return null; }
        final var claims = cellClaims(home.helperHut, home.stock, home.remaining.keySet(), true);
        final String task = home.lease.task();
        if (!crew.ledger.offer(task, NativeConstructionTeams.id(home.order), home.order.getPriority(), claims, Set.of())) { return null; }
        final long now = level.getGameTime();
        final var lease = crew.ledger.exchange(crew.lease, task, claims, now, LEASE_TICKS,
          AutopilotConfig.get(colony, AutopilotConfig.COOP_MAX_PROJECTS), AutopilotConfig.get(colony, AutopilotConfig.COOP_MAX_WORKERS));
        if (lease == null)
        {
            crew.ledger.forget(task);
            return null;
        }
        crew.ledger.forget(crew.lease.task());
        final var cells = home.remaining.entrySet().stream().map(entry -> new Cell(entry.getKey(), entry.getValue(), true)).toList();
        return new Crew(home.lead, home.helperHut, home.helper, home.order, home.handler, home.stock, home.first, home.last,
          cells, home.ledger, lease, home.leadWorker, now, null);
    }

    private static void retire(final Crew crew, final ServerLevel level)
    {
        if (crew.remaining.isEmpty())
        {
            crew.ledger.complete(crew.lease, level.getGameTime(), true);
        }
        crew.ledger.release(crew.lease);
        crew.ledger.forget(crew.lease.task());
    }

    static void review(final IColony colony)
    {
        final var key = ColonyAutopilot.colonyKey(colony);
        final var crews = CREWS.get(key);
        if (!(colony.getWorld() instanceof ServerLevel level))
        {
            return;
        }
        if (crews != null)
        {
            for (final var crew : List.copyOf(crews.values()))
            {
                if (!valid(crew, level)) { drop(crew, level); }
            }
            if (crews.isEmpty())
            {
                CREWS.remove(key);
            }
        }
        final var saved = CooperativeTasks.find(level);
        if (saved != null)
        {
            if (saved.builderLoan(colony.getID()) != null && savedLoan(colony, level) == null)
            {
                saved.builderLoan(colony.getID(), null);
            }
            final var ledger = saved.ledger(colony.getID());
            for (final var task : ledger.tasks())
            {
                if (task.id().startsWith(TASK_PREFIX) && task.state() != CooperativeTasks.State.ACTIVE)
                {
                    ledger.forget(task.id());
                }
            }
        }
        final var orders = colony.getWorkManager().getWorkOrders();
        final var cooldowns = RETURNED.get(key);
        if (cooldowns != null)
        {
            cooldowns.values().removeIf(until -> until <= level.getGameTime());
            if (cooldowns.isEmpty()) { RETURNED.remove(key); }
        }
        final var reviews = REVIEWS.get(key);
        if (reviews != null)
        {
            reviews.values().removeIf(review -> !orders.containsKey(review.order()));
            if (reviews.isEmpty()) { REVIEWS.remove(key); }
        }
        final var reports = REPORTS.get(key);
        if (reports != null)
        {
            reports.keySet().removeIf(id -> !orders.containsKey(id));
            if (reports.isEmpty()) { REPORTS.remove(key); }
        }
    }

    static void clear()
    {
        CREWS.clear();
        REVIEWS.clear();
        REPORTS.clear();
        RETURNED.clear();
    }

    static void retain(final Set<ColonyId> live)
    {
        CREWS.keySet().retainAll(live);
        REVIEWS.keySet().retainAll(live);
        REPORTS.keySet().retainAll(live);
        RETURNED.keySet().retainAll(live);
    }

    static List<String> status(final IColony colony)
    {
        if (!enabled(colony))
        {
            return List.of();
        }
        final var key = ColonyAutopilot.colonyKey(colony);
        final var crews = CREWS.getOrDefault(key, Map.of());
        final var reports = REPORTS.getOrDefault(key, Map.of());
        final var detail = new ArrayList<String>();
        crews.values().stream().limit(4).map(crew -> "Work order #" + crew.order.getID() + " · "
            + crew.helper.getName() + (crew.home != null ? " temporarily reassigned · return to order #" + crew.home.order.getID() + " · "
              : crew.lead == crew.helperHut ? " on the hut crew · " : " assisting from another hut · ")
            + crew.remaining.size() + " " + crew.stock.getHoverName().getString()).forEach(detail::add);
        reports.entrySet().stream().limit(4 - detail.size())
          .map(entry -> "Shared schematics #" + entry.getKey() + " · " + entry.getValue()).forEach(detail::add);
        return detail.isEmpty() ? List.of("Shared schematics · waiting for an eligible native build, upgrade, or missing-only repair with stocked independent work")
          : List.copyOf(detail);
    }
}
