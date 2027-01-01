// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import com.backwards.colonyautopilot.mixin.ForestryTreeAccessor;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.items.component.ColonyId;
import com.minecolonies.core.colony.buildings.modules.BuildingModules;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingLumberjack;
import com.minecolonies.core.colony.jobs.JobLumberjack;
import com.minecolonies.core.entity.ai.workers.util.Tree;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;

/** Guards native harvesting and replanting inside independent, player-configured Forester zones. */
public final class NativeForestryTeams
{
    private static final int MAX_BUILDINGS = 320;
    private static final int MAX_ZONES = 16;
    private static final int MAX_TREE_CELLS = 60;
    private static final int MAX_ZONE_EDGE = 80;
    private static final int MIN_SECTION_WIDTH = 7;
    private static final String TASK_PREFIX = "forestry-tree/";
    private static final long LEASE_TICKS = 1_200;
    private static final Map<ColonyId, Review> REVIEWS = new HashMap<>();

    private record Zone(int minX, int minY, int minZ, int maxX, int maxY, int maxZ)
    {
        boolean contains(final BlockPos pos)
        {
            return pos.getX() >= minX && pos.getX() <= maxX && pos.getY() >= minY && pos.getY() <= maxY
              && pos.getZ() >= minZ && pos.getZ() <= maxZ;
        }

        boolean touches(final Zone other)
        {
            // MineColonies' search accepts a one-block margin around a selected restriction.
            return minX - 2 <= other.maxX && maxX + 2 >= other.minX && minZ - 2 <= other.maxZ && maxZ + 2 >= other.minZ;
        }

        BlockPos first() { return new BlockPos(minX, minY, minZ); }

        BlockPos last() { return new BlockPos(maxX, maxY, maxZ); }
    }

    private record Claim(Tree tree, Map<BlockPos, BlockState> blocks, BlockPos target,
                         CooperativeTasks.Ledger ledger, CooperativeTasks.Lease lease) {}

    private record Section(BuildingLumberjack hut, Zone area) {}

    private record Review(Map<BuildingLumberjack, Zone> zones, Map<UUID, Section> sections, List<SiteSelector.Footprint> buildings,
                          Map<UUID, Claim> claims) {}

    private NativeForestryTeams() {}

    private static boolean enabled(final IColony colony)
    {
        return CooperationDirector.enabled(colony) && AutopilotConfig.get(colony, AutopilotConfig.COOP_FORESTRY);
    }

    private static Zone zone(final BuildingLumberjack hut)
    {
        if (!hut.shouldRestrict() || hut.getStartRestriction() == null || hut.getEndRestriction() == null)
        {
            return null;
        }
        final BlockPos first = hut.getStartRestriction();
        final BlockPos last = hut.getEndRestriction();
        if (Math.abs((long) first.getX() - last.getX()) > MAX_ZONE_EDGE || Math.abs((long) first.getZ() - last.getZ()) > MAX_ZONE_EDGE)
        {
            return null;
        }
        return new Zone(Math.min(first.getX(), last.getX()), Math.min(first.getY(), last.getY()), Math.min(first.getZ(), last.getZ()),
          Math.max(first.getX(), last.getX()), Math.max(first.getY(), last.getY()), Math.max(first.getZ(), last.getZ()));
    }

    static void clear()
    {
        REVIEWS.clear();
        TIMBER.clear();
        LAST_SEARCH.clear();
    }

    static void retain(final Set<ColonyId> live)
    {
        REVIEWS.keySet().retainAll(live);
    }

    static void review(final IColony colony)
    {
        final var id = ColonyAutopilot.colonyKey(colony);
        final Review old = REVIEWS.get(id);
        if (!enabled(colony))
        {
            if (old != null)
            {
                old.claims().values().forEach(NativeForestryTeams::release);
                REVIEWS.remove(id);
            }
            return;
        }
        final var buildings = colony.getServerBuildingManager().getBuildings().values();
        final Map<BuildingLumberjack, Zone> distinct = zones(colony);
        final Map<UUID, Section> sections = sections(distinct);
        if (old != null)
        {
            old.claims().entrySet().removeIf(entry -> {
                final Claim claim = entry.getValue();
                final boolean valid = old.zones().equals(distinct) && Objects.equals(old.sections().get(entry.getKey()), sections.get(entry.getKey()))
                  && claim.ledger().owns(claim.lease())
                  && colony.getWorld() instanceof ServerLevel level
                  && level.getGameTime() < claim.ledger().task(claim.lease().task()).expiresAt();
                if (!valid)
                {
                    release(claim);
                }
                return !valid;
            });
        }
        final List<SiteSelector.Footprint> plots = distinct.isEmpty() ? List.of() :
          buildings.stream().filter(building -> !building.isDeconstructed()).map(SiteSelector::boxOf)
            .filter(plot -> distinct.values().stream().anyMatch(z -> plot.intersects(z.minX(), z.minZ(), z.maxX(), z.maxZ()))).toList();
        final Map<UUID, Claim> claims = old == null ? new HashMap<>() : old.claims();
        REVIEWS.put(id, new Review(Map.copyOf(distinct), sections, plots, claims));
        if (colony.getWorld() instanceof ServerLevel level)
        {
            final var saved = CooperativeTasks.find(level);
            if (saved != null)
            {
                final var ledger = saved.ledger(colony.getID());
                ledger.tasks().stream().filter(task -> task.id().startsWith(TASK_PREFIX) && task.state() != CooperativeTasks.State.ACTIVE)
                  .forEach(task -> ledger.forget(task.id()));
            }
        }
    }

    private static Map<BuildingLumberjack, Zone> zones(final IColony colony)
    {
        final var buildings = colony.getServerBuildingManager().getBuildings().values();
        final boolean sameHut = ForesterTeamStaffing.enabled(colony);
        if (buildings.size() > MAX_BUILDINGS || !sameHut && AutopilotConfig.get(colony, AutopilotConfig.COOP_MAX_WORKERS) < 2)
        {
            return Map.of();
        }
        TickBudget.spend(buildings.size());
        final Map<BuildingLumberjack, Zone> independent = new HashMap<>();
        for (final var building : buildings)
        {
            if (!(building instanceof BuildingLumberjack hut) || hut.getBuildingLevel() <= 0 || hut.isDeconstructed()
                  || hut.getAllAssignedCitizen().isEmpty())
            {
                continue;
            }
            final Zone area = zone(hut);
            if (hut.getClass() != BuildingLumberjack.class || area == null || independent.size() == MAX_ZONES
                  || !sameHut && hut.getAllAssignedCitizen().size() != 1 || hut.getAllAssignedCitizen().stream().anyMatch(citizen ->
                    citizen.getJob() == null || citizen.getJob().getClass() != JobLumberjack.class
                      || WorkforceDirector.protectedEmployment(colony, citizen))
                  || independent.values().stream().anyMatch(area::touches))
            {
                return Map.of();
            }
            independent.put(hut, area);
        }
        return independent.size() < 2 && !sameHut ? Map.of() : independent;
    }

    private static Map<UUID, Section> sections(final Map<BuildingLumberjack, Zone> zones)
    {
        final Map<UUID, Section> sections = new HashMap<>();
        zones.forEach((hut, area) -> {
            if (!sameHut(hut)) { return; }
            final var roster = hut.getModule(BuildingModules.FORESTER_WORK).getAssignedCitizen();
            final int width = area.maxX() - area.minX() + 1;
            final int depth = area.maxZ() - area.minZ() + 1;
            final boolean splitX = width >= depth;
            final int span = Math.max(width, depth);
            final int seats = Math.min(Math.min(roster.size(), ForesterTeamStaffing.workingLimit(hut)), Math.max(1, span / MIN_SECTION_WIDTH));
            for (int seat = 0; seat < seats; seat++)
            {
                final int begin = span * seat / seats;
                final int end = span * (seat + 1) / seats - 1;
                final Zone section = splitX
                  ? new Zone(area.minX() + begin, area.minY(), area.minZ(), area.minX() + end, area.maxY(), area.maxZ())
                  : new Zone(area.minX(), area.minY(), area.minZ() + begin, area.maxX(), area.maxY(), area.minZ() + end);
                sections.put(roster.get(seat).getUUID(), new Section(hut, section));
            }
        });
        return Map.copyOf(sections);
    }

    private static boolean sameHut(final BuildingLumberjack hut)
    {
        return ForesterTeamStaffing.enabled(hut.getColony()) && hut.getModule(BuildingModules.FORESTER_WORK).getAssignedCitizen().size() > 1;
    }

    public static boolean waiting(final BuildingLumberjack hut, final ICitizenData citizen)
    {
        if (hut == null || citizen == null || !ForesterTeamStaffing.guardsWork(hut)) { return false; }
        final var roster = hut.getModule(BuildingModules.FORESTER_WORK);
        if (!sameHut(hut)) { return roster.getFirstCitizen() != citizen; }
        return !managed(hut, citizen);
    }

    public static BlockPos searchCorner(final BuildingLumberjack hut, final ICitizenData citizen, final BlockPos nativeCorner, final boolean first)
    {
        if (hut == null || citizen == null || !sameHut(hut)) { return nativeCorner; }
        final var review = REVIEWS.get(ColonyAutopilot.colonyKey(hut.getColony()));
        final var section = review == null ? null : review.sections().get(citizen.getUUID());
        return section == null ? nativeCorner : first ? section.area().first() : section.area().last();
    }

    private static Zone areaFor(final Review review, final BuildingLumberjack hut, final ICitizenData citizen)
    {
        final var area = review.zones().get(hut);
        if (area == null || !area.equals(zone(hut))) { return null; }
        final var roster = hut.getModule(BuildingModules.FORESTER_WORK);
        if (!sameHut(hut))
        {
            return ForesterTeamStaffing.guardsWork(hut) && roster.getFirstCitizen() != citizen ? null : area;
        }
        final int seat = roster.getAssignedCitizen().indexOf(citizen);
        if (seat < 0 || seat >= ForesterTeamStaffing.workingLimit(hut)) { return null; }
        final var section = review.sections().get(citizen.getUUID());
        return section != null && section.hut() == hut ? section.area() : null;
    }

    /** The native background search sees only immutable geometry captured on the server thread. */
    private record Timber(String log, long tick) {}
    private static final Map<IColony, Timber> TIMBER = new java.util.WeakHashMap<>();
    private static final Map<BuildingLumberjack, Long> LAST_SEARCH = new java.util.WeakHashMap<>();

    static void timberDemand(IColony colony, ServerLevel level,
      Map<com.minecolonies.api.crafting.ItemStorage, Integer> missing,
      Map<com.minecolonies.api.crafting.ItemStorage, Integer> free)
    {
        TIMBER.remove(colony);
        if (!AdaptiveDevelopment.enabled(colony) || !AutopilotConfig.hutProcurement(colony)
              || !GovernorSettings.permits(colony, StrategicPolicy.Category.SPENDING)) { return; }
        Map<String, Integer> demand = new HashMap<>();
        var items = net.minecraft.core.registries.BuiltInRegistries.ITEM;
        missing.forEach((key, count) -> {
            var id = items.getKey(key.getItemStack().getItem());
            String log = id.getNamespace().equals("minecraft") ? ConstructionStock.logFor(id.getPath()) : null;
            if (log != null && count > 0)
            {
                demand.merge(log, ConstructionStock.plankCost(id.getPath(), count),
                  (a, b) -> (int) Math.min(Integer.MAX_VALUE, (long) a + b));
            }
        });
        // A forester waiting for a new hoe cannot gather the very wood the sawmill needs.
        // Keep a small buffer for enabled tools before the next large construction order.
        Map<String, Integer> toolBoards = new HashMap<>();
        Map<String, Integer> orders = new HashMap<>();
        if (AutopilotConfig.get(colony, AutopilotConfig.FORECAST_TOOLS_AND_FUEL))
        {
            var recipes = IColonyManager.getInstance().getRecipeManager();
            for (var hut : colony.getServerBuildingManager().getBuildings().values().stream().limit(MAX_BUILDINGS).toList())
            {
                if (!(hut instanceof com.minecolonies.core.colony.buildings.workerbuildings.BuildingSawmill mill)
                      || !level.isLoaded(hut.getID()) || hut.getBuildingLevel() < 1 || hut.isDeconstructed()
                      || hut.getAllAssignedCitizen().isEmpty() || DashboardSiteSettings.protectedBuilding(colony, hut.getID())) { continue; }
                CarpenterPrerequisite.waitingLogs(colony, level, mill, orders);
                if (missing.isEmpty()) { continue; }
                var module = mill.getModule(BuildingModules.SAWMILL_CRAFT);
                if (module == null) { continue; }
                for (var token : module.getRecipes().stream().limit(64).toList())
                {
                    var recipe = recipes.getRecipe(token);
                    if (recipe == null || module.isDisabled(token) || recipe.getCleanedInput().size() > 9) { continue; }
                    var tool = recipe.getPrimaryOutput().getItem();
                    if (tool != net.minecraft.world.item.Items.WOODEN_HOE && tool != net.minecraft.world.item.Items.WOODEN_AXE) { continue; }
                    for (var slot : recipe.getCleanedInput())
                    {
                        var board = slot.getItemStack();
                        var id = items.getKey(board.getItem());
                        if (!board.is(ItemTags.PLANKS) || !id.getNamespace().equals("minecraft")) { continue; }
                        var log = ConstructionStock.logFor(id.getPath());
                        if (log != null) { toolBoards.put(log, 0); }
                    }
                }
            }
        }
        if (orders.isEmpty() && demand.isEmpty() && toolBoards.isEmpty()) { return; }
        free.forEach((key, count) -> {
            var id = items.getKey(key.getItemStack().getItem());
            if (id.getNamespace().equals("minecraft") && count > 0)
            {
                if (!toolBoards.isEmpty() && (id.getPath().endsWith("_log") || id.getPath().endsWith("_planks")))
                {
                    String species = ConstructionStock.logFor(id.getPath());
                    if (species != null) { toolBoards.computeIfPresent(species, (key2, value) ->
                      (int) Math.min(24L, value + count * (id.getPath().endsWith("_log") ? 4L : 1L))); }
                }
                orders.computeIfPresent(id.getPath(), (log, need) -> Math.max(0, need - count));
                demand.computeIfPresent(id.getPath(), (log, weight) -> (int) Math.max(0L, weight - count * 4L));
            }
        });
        String log = ConstructionStock.preferredTimber(demand, toolBoards, orders);
        if (log != null) { TIMBER.put(colony, new Timber(log, level.getGameTime())); }
    }

    /** Snapshot on the server. Never read colony state on a pathfinding thread. */
    public static net.minecraft.world.level.block.Block preferredLog(BuildingLumberjack hut, ServerLevel level)
    {
        var colony = hut.getColony();
        var demand = TIMBER.get(colony);
        long now = level.getGameTime();
        if (demand == null || now < demand.tick() || now - demand.tick() > 1200L
              || DashboardSiteSettings.protectedBuilding(colony, hut.getID())
              || !AdaptiveDevelopment.enabled(colony) || !AutopilotConfig.hutProcurement(colony)) { return null; }
        // A failed search must never lock out other species.
        Long prior = LAST_SEARCH.put(hut, now);
        if (prior != null && now >= prior && now - prior < 1200L) { return null; }
        ColonyAutopilot.LOGGER.debug("Forester at {} seeking {} for construction or tool stock", hut.getID(), demand.log());
        return net.minecraft.core.registries.BuiltInRegistries.BLOCK.get(
          net.minecraft.resources.ResourceLocation.withDefaultNamespace(demand.log()));
    }

    public static Predicate<BlockPos> searchFilter(final BuildingLumberjack hut, final ICitizenData citizen)
    {
        if (!sameHut(hut)) { return null; }
        final var colony = hut.getColony();
        final var review = REVIEWS.get(ColonyAutopilot.colonyKey(colony));
        final var area = review == null ? null : areaFor(review, hut, citizen);
        if (area == null) { return pos -> false; }
        final var protectedPlots = ProtectedZones.savedBoxes((ServerLevel) colony.getWorld(), colony.getID());
        final var buildings = review.buildings();
        return pos -> area.contains(pos) && protectedPlots.stream().noneMatch(plot -> intersects(plot, pos))
          && buildings.stream().noneMatch(plot -> intersects(plot, pos));
    }

    public static boolean managed(final BuildingLumberjack hut, final ICitizenData citizen)
    {
        if (hut == null || citizen == null || !enabled(hut.getColony()))
        {
            return false;
        }
        final Review review = REVIEWS.get(ColonyAutopilot.colonyKey(hut.getColony()));
        return review != null && areaFor(review, hut, citizen) != null && citizen.getWorkBuilding() == hut
          && citizen.getJob() instanceof JobLumberjack && !WorkforceDirector.protectedEmployment(hut.getColony(), citizen);
    }

    public static boolean allowTree(final BuildingLumberjack hut, final ICitizenData citizen, final Tree tree)
    {
        if (!managed(hut, citizen))
        {
            return !waiting(hut, citizen);
        }
        final IColony colony = hut.getColony();
        final var level = (ServerLevel) colony.getWorld();
        final Review review = REVIEWS.get(ColonyAutopilot.colonyKey(colony));
        final Zone area = areaFor(review, hut, citizen);
        if (tree == null || citizen.isPaused() || tree.isNetherTree() || tree.isDynamicTree() || tree.isSlimeTree()
              || !tree.getSapling().is(ItemTags.SAPLINGS))
        {
            return false;
        }
        final var contents = (ForestryTreeAccessor) tree;
        final List<BlockPos> logs = contents.colonyautopilot$logs();
        final List<BlockPos> leaves = contents.colonyautopilot$leaves();
        final List<BlockPos> stumps = tree.getStumpLocations();
        final Claim known = review.claims().get(citizen.getUUID());
        final long now = level.getGameTime();
        if (known != null && known.tree() == tree)
        {
            final var task = known.ledger().task(known.lease().task());
            if (!known.ledger().owns(known.lease()) || task.expiresAt() <= now)
            {
                return false;
            }
            final BlockPos target = hut.getSetting(BuildingLumberjack.DEFOLIATE).getValue() && !leaves.isEmpty() ? leaves.getFirst()
              : !logs.isEmpty() ? logs.getFirst() : stumps.isEmpty() ? null : stumps.getFirst();
            if (!Objects.equals(target, known.target()))
            {
                known.ledger().acquire(known.lease().task(), citizen.getUUID(), now, LEASE_TICKS,
                  AutopilotConfig.get(colony, AutopilotConfig.COOP_MAX_PROJECTS), AutopilotConfig.get(colony, AutopilotConfig.COOP_MAX_WORKERS));
                review.claims().put(citizen.getUUID(), new Claim(tree, known.blocks(), target, known.ledger(), known.lease()));
            }
            return true;
        }
        release(citizen, hut);
        if (!CooperationDirector.canSchedule(colony, level) || !review.zones().equals(zones(colony)) || logs.size() + leaves.size() + stumps.size() > MAX_TREE_CELLS
              || logs.isEmpty() && stumps.isEmpty())
        {
            return false;
        }
        final List<BlockPos> footprint = new ArrayList<>(logs);
        footprint.addAll(leaves);
        footprint.addAll(stumps);
        footprint.add(tree.getLocation());
        TickBudget.spend(footprint.size());
        if (footprint.stream().anyMatch(pos -> !safe(level, colony, review, area, pos)) || buildingOrdersConflict(colony, footprint))
        {
            return false;
        }
        final Map<BlockPos, BlockState> expected = new HashMap<>();
        for (final BlockPos pos : logs)
        {
            final var state = level.getBlockState(pos);
            if (!state.is(BlockTags.LOGS) && !state.isAir())
            {
                return false;
            }
            expected.put(pos, state);
        }
        for (final BlockPos pos : leaves)
        {
            final var state = level.getBlockState(pos);
            if (!state.is(BlockTags.LEAVES) && !state.isAir()) { return false; }
            expected.put(pos, state);
        }
        final var ledger = CooperativeTasks.get(level).ledger(colony.getID());
        final String id = TASK_PREFIX + tree.getLocation().asLong();
        final var previous = ledger.task(id);
        if (previous != null)
        {
            if (previous.state() == CooperativeTasks.State.ACTIVE || !ledger.forget(id)) { return false; }
        }
        final var cells = footprint.stream().map(pos -> "forestry-cell/" + pos.asLong()).collect(java.util.stream.Collectors.toSet());
        if (!ledger.offer(id, "forestry/" + hut.getID().asLong(), 20, cells, Set.of()))
        {
            return false;
        }
        final var lease = ledger.acquire(id, citizen.getUUID(), level.getGameTime(), LEASE_TICKS,
          AutopilotConfig.get(colony, AutopilotConfig.COOP_MAX_PROJECTS), AutopilotConfig.get(colony, AutopilotConfig.COOP_MAX_WORKERS));
        if (lease == null)
        {
            ledger.forget(id);
            return false;
        }
        review.claims().put(citizen.getUUID(), new Claim(tree, Map.copyOf(expected),
          logs.isEmpty() ? stumps.getFirst() : logs.getFirst(), ledger, lease));
        return true;
    }

    public static boolean safeTargets(final BuildingLumberjack hut, final ICitizenData citizen, final Tree tree,
      final boolean planting)
    {
        if (!managed(hut, citizen))
        {
            return !waiting(hut, citizen);
        }
        if (!allowTree(hut, citizen, tree))
        {
            return false;
        }
        final IColony colony = hut.getColony();
        final var level = (ServerLevel) colony.getWorld();
        final Review review = REVIEWS.get(ColonyAutopilot.colonyKey(colony));
        final Zone area = areaFor(review, hut, citizen);
        if (planting)
        {
            return tree.getStumpLocations().contains(tree.getLocation())
              && !buildingOrdersConflict(colony, tree.getStumpLocations())
              && tree.getStumpLocations().stream().allMatch(pos -> safe(level, colony, review, area, pos)
                && level.getBlockState(pos).isAir());
        }
        final var claim = review.claims().get(citizen.getUUID());
        final BlockPos leaf = hut.getSetting(BuildingLumberjack.DEFOLIATE).getValue() && tree.hasLeaves() ? tree.peekNextLeaf() : null;
        final BlockPos next = leaf != null ? leaf : tree.hasLogs() ? tree.peekNextLog() : null;
        return safeNext(level, colony, review, area, claim, next, leaf != null);
    }

    private static boolean safeNext(final ServerLevel level, final IColony colony, final Review review, final Zone area, final Claim claim,
      final BlockPos next, final boolean leaf)
    {
        if (next == null) { return true; }
        if (!safe(level, colony, review, area, next) || buildingOrdersConflict(colony, List.of(next)))
        {
            return false;
        }
        final var state = level.getBlockState(next);
        final var expected = claim.blocks().get(next);
        return state.isAir() || state == expected || leaf && expected != null && state.is(expected.getBlock())
          && state.hasProperty(LeavesBlock.DISTANCE) && state == expected.setValue(LeavesBlock.DISTANCE, state.getValue(LeavesBlock.DISTANCE));
    }

    private static boolean safe(final ServerLevel level, final IColony colony, final Review review, final Zone area, final BlockPos pos)
    {
        return area.contains(pos) && level.isLoaded(pos) && level.getBlockEntity(pos) == null
          && IColonyManager.getInstance().getColonyByPosFromWorld(level, pos) == colony
          && ProtectedZones.get(level).boxesFor(colony.getID()).stream().noneMatch(plot -> intersects(plot, pos))
          && review.buildings().stream().noneMatch(plot -> intersects(plot, pos));
    }

    private static boolean intersects(final SiteSelector.Footprint plot, final BlockPos pos)
    {
        return plot.intersects(pos.getX(), pos.getZ(), pos.getX(), pos.getZ());
    }

    private static boolean buildingOrdersConflict(final IColony colony, final List<BlockPos> targets)
    {
        final var orders = colony.getWorkManager().getWorkOrders().values();
        if (orders.size() > AutopilotConfig.get(colony, AutopilotConfig.COOP_TASK_BUDGET))
        {
            return true;
        }
        for (final var order : orders)
        {
            if (!(order instanceof com.minecolonies.api.colony.workorders.IBuilderWorkOrder))
            {
                continue;
            }
            if (!(order instanceof NativeConstructionTeams.Worksite site) || site.colonyautopilot$knownBounds() == null)
            {
                return true;
            }
            final var bounds = site.colonyautopilot$knownBounds();
            if (targets.stream().anyMatch(pos -> pos.getX() >= bounds.minX && pos.getX() <= bounds.maxX
                  && pos.getY() >= bounds.minY && pos.getY() <= bounds.maxY && pos.getZ() >= bounds.minZ && pos.getZ() <= bounds.maxZ))
            {
                return true;
            }
        }
        return false;
    }

    public static void release(final ICitizenData citizen, final BuildingLumberjack hut)
    {
        if (hut == null || citizen == null)
        {
            return;
        }
        final Review review = REVIEWS.get(ColonyAutopilot.colonyKey(hut.getColony()));
        final Claim claim = review == null ? null : review.claims().remove(citizen.getUUID());
        if (claim != null)
        {
            release(claim);
        }
    }

    private static void release(final Claim claim)
    {
        claim.ledger().release(claim.lease());
        claim.ledger().forget(claim.lease().task());
    }

    static List<String> status(final IColony colony)
    {
        if (!enabled(colony))
        {
            return List.of();
        }
        final var review = REVIEWS.get(ColonyAutopilot.colonyKey(colony));
        return review == null || review.zones().isEmpty() ? List.of(ForesterTeamStaffing.enabled(colony)
          ? "Forestry teams · waiting for safe non-overlapping native work zones" : "Forestry teams · waiting for two disjoint native Forester work zones")
          : List.of("Forestry teams · " + review.zones().size() + " independent native zones, " + review.sections().size()
            + " same-hut worker sections, " + review.claims().size() + " reserved trees");
    }
}
