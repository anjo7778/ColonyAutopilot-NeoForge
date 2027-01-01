// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import com.google.common.reflect.TypeToken;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.requestsystem.requestable.Stack;
import com.minecolonies.api.colony.requestsystem.requestable.StackList;
import com.minecolonies.api.colony.requestsystem.requestable.crafting.PublicCrafting;
import com.minecolonies.api.colony.requestsystem.token.IToken;
import com.minecolonies.api.crafting.IRecipeStorage;
import com.minecolonies.api.crafting.ItemStorage;
import com.minecolonies.api.equipment.ModEquipmentTypes;
import com.minecolonies.core.colony.buildings.AbstractBuilding;
import com.minecolonies.core.colony.buildings.modules.AbstractCraftingBuildingModule;
import com.minecolonies.core.colony.jobs.AbstractJobCrafter;
import com.minecolonies.core.util.BuildingUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.items.IItemHandler;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Bounded observations for the existing growth planner, never a second dispatcher. */
final class WorkshopCapacity
{
    static final int MAX_REVIEWS = 8;
    private static final int MAX_TASKS = 16;
    private static final int MAX_SLOTS = 2048;
    private static final TypeToken<Stack> STACK = TypeToken.of(Stack.class);
    private static final TypeToken<StackList> STACK_LIST = TypeToken.of(StackList.class);
    private static final Map<IColony, Labor> LABOR = new java.util.WeakHashMap<>();
    private final RegistryRecipes registry = new RegistryRecipes();

    record Inspection(String hold, boolean busy, int assigned, List<IToken<?>> recipes)
    {
        Inspection { recipes = List.copyOf(recipes); }
    }
    record Pressure(long windowAt, long seenAt, int samples, int busySamples, boolean clear, int productiveWindows) {}
    record Review(BlockPos site, ProductionMonitoring.Window output, Pressure pressure, Inspection inspection) {}
    enum Action { RESTORE, STAFF, WAIT, UPGRADE, EXPAND, NONE }
    record Options(boolean pending, boolean spareCapacity, int availableAdults, boolean upgrade, boolean expansion) {}
    private record Labor(WorkshopCapacity monitor, Review review, List<Review> observations)
    {
        Labor { observations = List.copyOf(observations); }
    }
    private record Spare(boolean vacancy, boolean worker)
    {
        private static final Spare NONE = new Spare(false, false);
        boolean available() { return vacancy || worker; }
    }

    void clear()
    {
        registry.clear();
        LABOR.values().removeIf(labor -> labor.monitor() == this);
    }

    static boolean supported(final IBuilding building)
    {
        return HandcraftTeamStaffing.workers(building) != null;
    }

    static Pressure sample(final Pressure before, final ProductionMonitoring.Window output, final long now,
      final boolean supplied, final boolean busy)
    {
        if (before == null || now < before.seenAt() || now - before.seenAt() > 400 || output.recentTicks() == 0)
        {
            return new Pressure(output.measuredAt(), now, 1, busy ? 1 : 0, supplied, 0);
        }
        if (now == before.seenAt()) { return before; }
        if (output.measuredAt() != before.windowAt())
        {
            final boolean productive = before.clear() && supplied && before.samples() >= 3 && before.busySamples() >= 2
              && output.recentOutput() > 0 && output.overloadedWindows() > 0;
            return new Pressure(output.measuredAt(), now, 1, busy ? 1 : 0, supplied,
              productive ? Math.min(8, before.productiveWindows() + 1) : 0);
        }
        return new Pressure(before.windowAt(), now, before.samples() + 1, before.busySamples() + (busy ? 1 : 0),
          before.clear() && supplied, supplied ? before.productiveWindows() : 0);
    }

    static Action decide(final Review review, final Options options)
    {
        if (review.inspection().hold() != null) { return Action.RESTORE; }
        if (options.pending()) { return Action.WAIT; }
        if (options.spareCapacity()) { return Action.STAFF; }
        if (!review.inspection().busy() || review.output().overloadedWindows() < 2
              || review.pressure().productiveWindows() < 2) { return Action.NONE; }
        if (options.availableAdults() < 1) { return Action.WAIT; }
        return options.upgrade() ? Action.UPGRADE : options.expansion() ? Action.EXPAND : Action.WAIT;
    }

    /** One demonstrated processing bottleneck needs at most one next worker, never a population target. */
    static boolean needsWorker(final Review review, final Options options, final boolean reusableWorker)
    {
        return review.inspection().hold() == null && !options.pending() && !reusableWorker && options.availableAdults() < 1
          && review.inspection().busy() && review.output().overloadedWindows() >= 2 && review.pressure().productiveWindows() >= 2
          && (options.spareCapacity() || options.upgrade() || options.expansion());
    }

    /**
     * Housing and its paid material preflight may reuse this short-lived observation without invoking supply planning.
     * Recheck the actual recipes, inputs, workers, native permissions and pending work before retaining the demand.
     */
    static String laborDemand(final IColony colony, final ServerLevel level)
    {
        final var labor = LABOR.get(colony);
        if (labor == null || colony.getWorld() != level) { return null; }
        final var orders = colony.getWorkManager().getWorkOrdersOfType(com.minecolonies.core.colony.workorders.WorkOrderBuilding.class);
        if (orders.size() > 512) { LABOR.remove(colony); return null; }
        final var pending = orders.stream().map(com.minecolonies.core.colony.workorders.WorkOrderBuilding::getLocation)
          .collect(java.util.stream.Collectors.toSet());
        labor.monitor().goals(colony, level, labor.observations(), 0, pending);
        final var current = LABOR.get(colony);
        if (current == null) { return null; }
        final var building = colony.getServerBuildingManager().getBuilding(current.review().site());
        return "the funded " + SiteSelector.plainName(building) + " processing backlog";
    }

    Inspection inspect(final IColony colony, final ServerLevel level, final IBuilding building)
    {
        final var workers = HandcraftTeamStaffing.workers(building);
        if (workers == null || DashboardSiteSettings.protectedBuilding(colony, building.getID())
              || !BuildingUtils.canAutoHire(building, workers.getHiringMode(), workers.getJobEntry()))
        { return held("the workplace is protected or does not permit automatic staffing"); }
        if (!level.isLoaded(building.getID()) || building.getBuildingLevel() < 1 || UpgradeDirector.tornDown(building)
              || ColonyStylePolicy.recordedPackHold(building) != null
              || !ColonyPlanning.unlocked(colony, building.getBuildingType().getBuildingBlock(), building.getBuildingLevel()))
        { return held("restore the workplace's native level, style, loading or research requirements"); }
        if (building.getContainers().size() > 128 || building.getContainers().stream().anyMatch(pos -> !level.isLoaded(pos)))
        { return held("registered workplace storage is unloaded or exceeds this bounded review"); }
        final var residents = workers.getAssignedCitizen();
        if (residents.isEmpty()) { return held("staff the existing compatible workplace"); }
        final Map<ItemStorage, Integer> stock = new LinkedHashMap<>();
        if (!count(building.getItemHandlerCap(), stock)) { return held("local storage inspection is incomplete"); }
        boolean busy = true;
        final Set<IToken<?>> tokens = new HashSet<>();
        final Set<IToken<?>> recipes = new HashSet<>();
        final Map<ItemStorage, Integer> needed = new LinkedHashMap<>();
        for (final var citizen : residents)
        {
            if (!SpecialistReadiness.canGather(level, building, citizen) || !(citizen.getJob() instanceof AbstractJobCrafter<?, ?> job)
                  || job.getJobRegistryEntry() != workers.getJobEntry())
            { return held("restore healthy, fed workers and their native equipment"); }
            if (building.getOpenRequestsOfType(citizen.getId(), STACK).stream().anyMatch(r -> ColonyLogistics.isOpen(r.getState()))
                  || building.getOpenRequestsOfType(citizen.getId(), STACK_LIST).stream().anyMatch(r -> ColonyLogistics.isOpen(r.getState())))
            { return held("finish the existing worker's native material requests and deliveries"); }
            if (!count(citizen.getInventory(), stock)) { return held("worker inventory inspection is incomplete"); }
            final var activity = WorkplaceActivity.observe(citizen, level);
            busy &= activity != null && activity.mode() == WorkplaceActivity.Mode.CRAFTING;
            for (final var queue : List.of(job.getTaskQueue(), job.getAssignedTasks()))
            {
                for (final var token : queue)
                {
                    tokens.add(token);
                    if (tokens.size() > MAX_TASKS) { return held("native crafting backlog exceeds this bounded capacity review"); }
                }
            }
        }
        for (final var token : tokens)
        {
            final var request = colony.getRequestManager().getRequestForToken(token);
            if (request == null || !ColonyLogistics.isOpen(request.getState())) { continue; }
            if (!(request.getRequest() instanceof PublicCrafting craft) || craft.getRecipeID() == null || craft.getCount() <= 0)
            { return held("queued work is not a supported native handcraft"); }
            final IRecipeStorage recipe = IColonyManager.getInstance().getRecipeManager().getRecipe(craft.getRecipeID());
            final var module = building.getModules(AbstractCraftingBuildingModule.class).stream()
              .filter(m -> m.getCraftingJob() != null && m.getCraftingJob().getJobRegistryEntry() == workers.getJobEntry()
                && m.getRecipes().contains(craft.getRecipeID())).findFirst().orElse(null);
            if (recipe == null || module == null || module.isDisabled(craft.getRecipeID()) || recipe.getRecipeSource() != null
                  || recipe.getIntermediate() != Blocks.AIR || recipe.getLootTable() != null || recipe.getCleanedInput().isEmpty()
                  || recipe.getCleanedInput().size() > 9 || !recipe.getAlternateOutputs().isEmpty()
                  || !recipe.getCraftingToolsAndSecondaryOutputs().isEmpty() || recipe.getRequiredTool() != ModEquipmentTypes.none.get()
                  || ProductionRecipes.commissioningRecipeHold(building, module, recipe, craft.getRecipeID()) != null)
            { return held("queued recipe is disabled, gated or outside verified ordinary handcraft support"); }
            final boolean registered = registry.forOutput(level, recipe.getPrimaryOutput()).stream()
              .anyMatch(template -> registry.stillRegistered(level, template.id(), recipe));
            if (!registered) { return held("queued handcraft no longer matches an installed recipe"); }
            // One real batch for every distinct pending recipe must already be
            // locally fundable. Outstanding native delivery requests hold above.
            if (recipes.add(craft.getRecipeID()))
            {
                for (final var input : recipe.getCleanedInput())
                {
                    needed.merge(key(input.getItemStack()), input.getAmount(), (a,b) -> (int)Math.min(Integer.MAX_VALUE,(long)a+b));
                }
            }
        }
        if (recipes.isEmpty()) { return held("there are no distinct supported native crafting tasks"); }
        if (needed.entrySet().stream().anyMatch(e -> stock.getOrDefault(e.getKey(), 0) < e.getValue()))
        { return held("restore paid local recipe inputs before adding processing capacity"); }
        TickBudget.spend(1 + tokens.size());
        return new Inspection(null, busy, residents.size(), List.copyOf(recipes));
    }

    private static Inspection held(final String reason) { return new Inspection(reason, false, 0, List.of()); }
    private static ItemStorage key(final ItemStack stack) { return new ItemStorage(stack.copyWithCount(1), 1, false, true); }
    private static boolean count(final IItemHandler inventory, final Map<ItemStorage, Integer> result)
    {
        if (inventory == null || inventory.getSlots() > MAX_SLOTS) { return false; }
        for (int slot = 0; slot < inventory.getSlots(); slot++)
        {
            final var stack = inventory.getStackInSlot(slot);
            if (!stack.isEmpty()) { result.merge(key(stack), stack.getCount(), (a,b) -> (int)Math.min(Integer.MAX_VALUE,(long)a+b)); }
        }
        return true;
    }

    List<AdaptiveDevelopment.Goal> goals(final IColony colony, final ServerLevel level, final List<Review> reviews,
      final int availableAdults, final Set<BlockPos> pending)
    {
        LABOR.remove(colony);
        final var director = GrowthDirector.active();
        if (director == null || !AutopilotConfig.productionPlanning(colony) || !AutopilotConfig.get(colony, AutopilotConfig.DISCOVER_RECIPES)
              || !GovernorSettings.permits(colony, StrategicPolicy.Category.EMPLOYMENT)
              || !GovernorSettings.permits(colony, StrategicPolicy.Category.SPENDING)
              || GrowthProfileSettings.get(colony).mode() == GrowthProfileSettings.Mode.REPLACE) { return List.of(); }
        final var profile = director.growthProfileView(colony);
        final List<Review> fresh = new ArrayList<>();
        for (final var review : reviews.stream().limit(MAX_REVIEWS).sorted(Comparator.comparing(Review::site)).toList())
        {
            final var building = colony.getServerBuildingManager().getBuilding(review.site());
            if (building == null || !supported(building) || !level.isLoaded(building.getID())
                  || DashboardSiteSettings.protectedBuilding(colony, building.getID())
                  || level.getGameTime() < review.pressure().seenAt() || level.getGameTime() - review.pressure().seenAt() > 400) { continue; }
            final var workers = HandcraftTeamStaffing.workers(building);
            if (!BuildingUtils.canAutoHire(building, workers.getHiringMode(), workers.getJobEntry())) { continue; }
            fresh.add(new Review(review.site(), review.output(), review.pressure(), inspect(colony, level, building)));
        }
        final List<AdaptiveDevelopment.Goal> candidates = new ArrayList<>();
        for (final var review : fresh)
        {
            final var building = colony.getServerBuildingManager().getBuilding(review.site());
            final var block = building.getBuildingType().getBuildingBlock();
            final var type = ColonyPlanning.id(block);
            if (profile.exclusions().contains(type) || profile.profileHuts().contains(block) || director.planningWaived(colony, block)) { continue; }
            final var peers = colony.getServerBuildingManager().getBuildings().values().stream()
              .filter(hut -> !UpgradeDirector.tornDown(hut) && hut.getBuildingType().getBuildingBlock() == block).limit(513).toList();
            if (peers.size() > MAX_REVIEWS) { continue; }
            final boolean restoringPeer = fresh.stream().anyMatch(other -> other.inspection().hold() != null
              && colony.getServerBuildingManager().getBuilding(other.site()).getBuildingType().getBuildingBlock() == block);
            final boolean committed = restoringPeer || peers.stream().anyMatch(hut -> hut.getBuildingLevel() < 1 || !level.isLoaded(hut.getID()) || pending.contains(hut.getID()));
            final var spare = peers.stream().map(hut -> usableSpare(colony, level, building, hut, review.inspection().recipes())).toList();
            final var workers = HandcraftTeamStaffing.workers(building);
            final int next = building.getBuildingLevel() + 1;
            final boolean upgrade = review.inspection().hold() == null && next <= building.getMaxBuildingLevel()
              && AutopilotConfig.get(colony, AutopilotConfig.AUTO_UPGRADE_ENABLED) && GovernorSettings.permits(colony, StrategicPolicy.Category.UPGRADES)
              && ColonyPlanning.unlocked(colony, block, next) && building instanceof AbstractBuilding nativeHut
              && Math.min(HandcraftTeamStaffing.workingLimitAtLevel(building, workers, next), NativeHandcraftTeams.stations(nativeHut).size())
                > workers.getModuleMax();
            final var override = profile.overrides().get(type);
            final boolean expansion = AutopilotConfig.get(colony, AutopilotConfig.GROWTH_ENABLED)
              && AutopilotConfig.get(colony, AutopilotConfig.EXPANSION_ENABLED) && GovernorSettings.permits(colony, StrategicPolicy.Category.PLACEMENT)
              && ColonyPlanning.unlocked(colony, block, 1) && (override == null || override.cap() < 0 || peers.size() < override.cap());
            final var options = new Options(committed, spare.stream().anyMatch(Spare::available), availableAdults, upgrade, expansion);
            final Action action = decide(review, options);
            if (action == Action.NONE) { continue; }
            if (!LABOR.containsKey(colony) && needsWorker(review, options, spare.stream().anyMatch(Spare::worker))
                  && peers.stream().noneMatch(hut -> AdaptiveDevelopment.unstaffedLaborService(colony, level, hut,
                    pending.contains(hut.getID()) ? 1 : 0))
                  && review.output().workers().equals(building.getAllAssignedCitizen().stream()
                    .map(com.minecolonies.api.colony.ICitizenData::getId).distinct().sorted().toList()))
            {
                // Empty services are already counted by laborHousing; a queued peer owns its own staffing commitment.
                LABOR.put(colony, new Labor(this, review, fresh));
            }
            final String evidence = SiteSelector.plainName(building) + " at " + building.getID().toShortString() + " · "
              + review.output().recentOutput() + " recorded output over " + review.output().recentTicks()/20 + " game seconds";
            final List<AdaptiveDevelopment.Target> targets = switch (action)
            {
                case UPGRADE -> List.of(new AdaptiveDevelopment.Target(type, 0, next, building.getID().immutable()));
                case EXPAND -> List.of(new AdaptiveDevelopment.Target(type, peers.size() + 1, 0));
                default -> List.of();
            };
            final String reason = switch (action)
            {
                case RESTORE -> review.inspection().hold();
                case STAFF -> "use a compatible existing vacancy, admitted extra seat or idle worker before construction";
                case UPGRADE -> "sustained funded crafting pressure; the next unlocked level admits more verified work positions";
                case EXPAND -> "sustained funded crafting pressure; current workplaces have no eligible spare capacity";
                default -> restoringPeer ? "restore the existing profession's inputs or workers before increasing capacity"
                  : committed ? "finish the existing compatible workplace before adding another"
                  : availableAdults < 1 ? "an eligible adult is needed before increasing capacity" : "capacity is limited by configured growth or native progression";
            };
            final var goal = new AdaptiveDevelopment.Goal("workshop_capacity/" + Long.toUnsignedString(building.getID().asLong()),
              "Restore " + SiteSelector.plainName(building) + " throughput", evidence + " · " + reason, targets.isEmpty() ? 75 : 71, targets);
            candidates.add(goal);
        }
        return preferExecutable(candidates);
    }

    static List<AdaptiveDevelopment.Goal> preferExecutable(final List<AdaptiveDevelopment.Goal> candidates)
    {
        if (candidates.isEmpty()) { return List.of(); }
        return List.of(candidates.stream().filter(goal -> !goal.choices().isEmpty()).findFirst().orElse(candidates.getFirst()));
    }

    private static Spare usableSpare(final IColony colony, final ServerLevel level, final IBuilding source, final IBuilding candidate,
      final List<IToken<?>> recipes)
    {
        if (!supported(candidate) || !level.isLoaded(candidate.getID()) || candidate.getBuildingLevel() < 1
              || DashboardSiteSettings.protectedBuilding(colony, candidate.getID()) || ColonyStylePolicy.recordedPackHold(candidate) != null
              || !ColonyPlanning.unlocked(colony, candidate.getBuildingType().getBuildingBlock(), candidate.getBuildingLevel())) { return Spare.NONE; }
        final var workers = HandcraftTeamStaffing.workers(candidate);
        if (!BuildingUtils.canAutoHire(candidate, workers.getHiringMode(), workers.getJobEntry())) { return Spare.NONE; }
        // These are only exact native ordinary handcraft types. Profession
        // lessons still pass the shared native teaching path before use.
        final boolean vacancy = workers.getAssignedCitizen().size() < workers.getModuleMax();
        final boolean idle = candidate != source && workers.getAssignedCitizen().stream().anyMatch(citizen ->
          SpecialistReadiness.canGather(level, candidate, citizen) && citizen.getJob() instanceof AbstractJobCrafter<?, ?> job && !job.hasTask());
        if (!vacancy && !idle) { return Spare.NONE; }
        final var manager = IColonyManager.getInstance().getRecipeManager();
        final boolean compatible = !recipes.isEmpty() && recipes.stream().allMatch(token -> {
            final var recipe = manager.getRecipe(token);
            return recipe != null && candidate.getModules(AbstractCraftingBuildingModule.class).stream()
              .filter(module -> module.getCraftingJob() != null && module.getCraftingJob().getJobRegistryEntry() == workers.getJobEntry())
              .anyMatch(module -> (module.getRecipes().contains(token) ? !module.isDisabled(token)
                : module.canRecipeBeAdded(token) && module.getRecipes().stream().map(manager::getRecipe)
                  .noneMatch(other -> other != null && ItemStack.isSameItemSameComponents(other.getPrimaryOutput(), recipe.getPrimaryOutput())))
                && ProductionRecipes.commissioningRecipeHold(candidate, module, recipe, token) == null);
        });
        return compatible ? new Spare(vacancy, idle) : Spare.NONE;
    }
}
