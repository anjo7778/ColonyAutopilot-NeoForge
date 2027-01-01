// Colony Autopilot - created by Backwards - https://www.curseforge.com/members/backwards/projects - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import com.google.common.reflect.TypeToken;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.requestsystem.requestable.StackList;
import com.minecolonies.api.colony.requestsystem.requestable.Tool;
import com.minecolonies.api.colony.requestsystem.requestable.crafting.AbstractCrafting;
import com.minecolonies.api.colony.requestsystem.token.IToken;
import com.minecolonies.api.crafting.IRecipeStorage;
import com.minecolonies.api.crafting.ItemStorage;
import com.minecolonies.api.equipment.ModEquipmentTypes;
import com.minecolonies.api.equipment.registry.EquipmentTypeEntry;
import com.minecolonies.api.items.component.ColonyId;
import com.minecolonies.api.util.constant.StatisticsConstants;
import com.minecolonies.core.colony.buildings.modules.BuildingModules;
import com.minecolonies.core.colony.buildings.modules.BuildingStatisticsModule;
import com.minecolonies.core.colony.buildings.modules.FurnaceUserModule;
import com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule;
import com.minecolonies.core.colony.jobs.AbstractJobCrafter;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.SingleRecipeInput;
import net.minecraft.world.item.crafting.SmeltingRecipe;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.FurnaceBlockEntity;
import net.neoforged.neoforge.items.IItemHandler;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.function.ToIntFunction;

/** Samples native workplace statistics, requests and loaded inventories during the economy pass. */
final class ProductionMonitoring
{
    private static final int REFRESH = 200;
    private static final int MEASUREMENT_INTERVAL = 1200;
    private static final int MAX_WORKPLACES = 128;
    private static final int MAX_WORKERS = 192;
    private static final int MAX_QUEUED_TASKS = 256;
    private static final int MAX_FURNACES_PER_HUT = 32;
    private static final int MAX_LOCAL_INVENTORY_SLOTS = 12288;
    private static final int MAX_DEMANDS = 24;
    private static final int MAX_WATCH_LINES = 5;
    private static final int DEFAULT_FURNACE_TICKS = 200;
    private static final TypeToken<Tool> TOOL = TypeToken.of(Tool.class);
    private static final TypeToken<StackList> STACK_LIST = TypeToken.of(StackList.class);
    private static final String NATIVE_FUEL_REQUEST = "com.minecolonies.coremod.request.burnable";
    private final Map<ColonyId, History> histories = new HashMap<>();
    private final WorkshopCapacity workshopCapacity = new WorkshopCapacity();

    record Need(ItemStack preferred, long remainingCapacity, int preferredCapacity, ToIntFunction<ItemStack> contribution)
    {
        Need
        {
            preferred = preferred.copyWithCount(1);
        }

        static Need tools(final ItemStack preferred, final int units, final Predicate<ItemStack> accepts)
        {
            return new Need(preferred, units, 1, stack -> accepts.test(stack) ? 1 : 0);
        }
    }

    record Snapshot(List<String> lines, List<Need> needs, boolean partial, List<WorkshopCapacity.Review> capacity, Map<BlockPos,Integer> cookingFuel)
    {
        Snapshot(final List<String> lines, final List<Need> needs, final boolean partial) { this(lines, needs, partial, List.of(), Map.of()); }
        private static final Snapshot EMPTY = new Snapshot(List.of(), List.of(), false);
    }

    record Window(long measuredAt, long output, List<Integer> workers, int zeroWindows, int overloadedWindows,
                  int recentOutput, long recentTicks)
    {
    }

    private record ToolKey(int citizen, ResourceLocation equipment, ResourceLocation item) {}
    private record Wear(int remaining, long measuredAt) {}
    private record Workplace(BlockPos pos, ResourceLocation type) {}
    private record FuelTask(IRecipeStorage recipe, int batches) {}
    private record Backlog(int count, long outputUnits, List<FuelTask> fuelTasks) {}
    private record Observation(int priority, String details) {}

    private static final class History
    {
        private long expires;
        private boolean forecasting;
        private boolean monitoringActivity;
        private WorkplaceActivity.Scan activity;
        private Snapshot snapshot = Snapshot.EMPTY;
        private final Map<ToolKey, Wear> wear = new HashMap<>();
        private final Map<Workplace, Window> workplaces = new HashMap<>();
        private final Map<Workplace, WorkshopCapacity.Pressure> pressure = new HashMap<>();
    }

    private static final class Budget
    {
        private int workplaces;
        private int workers;
        private int slots;
        private int tasks;
        private boolean partial;
    }

    void clear()
    {
        histories.clear();
        workshopCapacity.clear();
    }

    void retain(final Set<ColonyId> live)
    {
        histories.keySet().retainAll(live);
    }

    void forget(final ColonyId colony)
    {
        histories.remove(colony);
    }

    List<AdaptiveDevelopment.Goal> capacityGoals(final IColony colony, final int availableAdults, final Set<BlockPos> pending)
    {
        if (!(colony.getWorld() instanceof ServerLevel level)) { return List.of(); }
        return workshopCapacity.goals(colony, level, update(colony).capacity(), availableAdults, pending);
    }

    Snapshot update(final IColony colony)
    {
        if (!(colony.getWorld() instanceof ServerLevel level))
        {
            return Snapshot.EMPTY;
        }
        final long now = level.getGameTime();
        final History history = histories.computeIfAbsent(ColonyAutopilot.colonyKey(colony), ignored -> new History());
        final boolean forecast = AutopilotConfig.get(colony, AutopilotConfig.FORECAST_TOOLS_AND_FUEL);
        final boolean monitorActivity = AutopilotConfig.get(colony, AutopilotConfig.WORKPLACE_COMMISSIONING);
        if (forecast == history.forecasting && monitorActivity == history.monitoringActivity && now < history.expires && history.expires - now <= REFRESH)
        {
            return history.snapshot;
        }
        final Budget budget = new Budget();
        final Set<Workplace> observedPlaces = new HashSet<>();
        final Set<ToolKey> observedTools = new HashSet<>();
        final List<Need> needs = new ArrayList<>();
        final List<Observation> details = new ArrayList<>();
        final List<WorkshopCapacity.Review> capacityReviews = new ArrayList<>();
        final Map<BlockPos,Integer> cookingFuel = new HashMap<>();
        final Set<IToken<?>> knownTasks = new HashSet<>();
        final Map<UUID, WorkplaceActivity.Worker> duty = monitorActivity ? new HashMap<>() : Map.of();
        int reviewedWorkers = 0;
        for (final IBuilding building : colony.getServerBuildingManager().getBuildings().values())
        {
            if (++budget.workplaces > MAX_WORKPLACES)
            {
                budget.partial = true;
                break;
            }
            if (building.getBuildingLevel() <= 0 || !level.isLoaded(building.getID()) || UpgradeDirector.tornDown(building))
            {
                continue;
            }
            final var modules = building.getModules(WorkerBuildingModule.class);
            final var workers = building.getAllAssignedCitizen();
            if (modules.isEmpty() && workers.isEmpty())
            {
                continue;
            }
            if (monitorActivity && reviewedWorkers < MAX_WORKERS && TickBudget.optional())
            {
                for (final var worker : workers)
                {
                    if (reviewedWorkers >= MAX_WORKERS) { break; }
                    reviewedWorkers++;
                    final var observed = WorkplaceActivity.observe(worker, level);
                    if (observed != null) { duty.put(worker.getUUID(), observed); }
                }
            }
            final var place = new Workplace(building.getID(), building.getBuildingType().getRegistryName());
            observedPlaces.add(place);
            final Backlog backlog = backlog(colony, workers, knownTasks, budget, forecast);
            final List<Need> localNeeds = new ArrayList<>();
            if (forecast)
            {
                toolNeeds(colony, building, workers, history, observedTools, localNeeds, details, budget, now);
                fuelNeeds(level, building, workers, backlog, localNeeds, details, budget, cookingFuel);
            }
            final int accepted = Math.min(localNeeds.size(), MAX_DEMANDS - needs.size());
            needs.addAll(localNeeds.subList(0, accepted));
            budget.partial |= accepted < localNeeds.size();
            final var stats = building.getModule(BuildingStatisticsModule.class);
            if (stats != null && (!workers.isEmpty() || backlog.count() > 0))
            {
                final List<Integer> assignment = workers.stream().map(ICitizenData::getId).distinct().sorted().toList();
                final Window sample = sample(history.workplaces.get(place), now, totalOutput(stats), assignment, backlog.outputUnits());
                history.workplaces.put(place, sample);
                if (backlog.count() > 0 && capacityReviews.size() < WorkshopCapacity.MAX_REVIEWS
                      && AdaptiveDevelopment.enabled(colony) && WorkshopCapacity.supported(building) && TickBudget.optional())
                {
                    final var inspection = workshopCapacity.inspect(colony, level, building);
                    final var pressure = WorkshopCapacity.sample(history.pressure.get(place), sample, now, inspection.hold() == null, inspection.busy());
                    history.pressure.put(place, pressure);
                    capacityReviews.add(new WorkshopCapacity.Review(building.getID().immutable(), sample, pressure, inspection));
                }
                else { history.pressure.remove(place); }
                if (sample.recentTicks() > 0)
                {
                    final int capacity = modules.stream().mapToInt(WorkerBuildingModule::getModuleMax).sum();
                    final String line = workplaceReport(building, backlog, sample, capacity, !localNeeds.isEmpty());
                    if (line != null)
                    {
                        details.add(new Observation(sample.zeroWindows() >= 2 ? 0 : sample.overloadedWindows() >= 2 ? 1 : 4, line));
                    }
                }
            }
        }
        history.wear.keySet().retainAll(observedTools);
        history.workplaces.keySet().retainAll(observedPlaces);
        history.pressure.keySet().retainAll(observedPlaces);
        final List<String> lines = new ArrayList<>(details.stream().sorted(Comparator.comparingInt(Observation::priority))
          .limit(MAX_WATCH_LINES).map(Observation::details).toList());
        if (monitorActivity)
        {
            TickBudget.spend(1 + reviewedWorkers / 8);
            final var current = new WorkplaceActivity.Scan(now, Map.copyOf(duty));
            final String activity = WorkplaceActivity.report(history.activity, current);
            if (activity != null) { lines.add(activity); }
            history.activity = current;
        }
        else { history.activity = null; }
        if (budget.partial)
        {
            lines.add("Production monitoring scan is partial");
        }
        final Snapshot result = new Snapshot(List.copyOf(lines), List.copyOf(needs), budget.partial,
          budget.partial ? List.of() : List.copyOf(capacityReviews), budget.partial ? Map.of() : Map.copyOf(cookingFuel));
        history.expires = now + REFRESH;
        history.forecasting = forecast;
        history.monitoringActivity = monitorActivity;
        history.snapshot = result;
        return result;
    }

    static List<ItemStack> procurementTargets(final Snapshot snapshot, final Map<ItemStorage, Integer> stock)
    {
        final Map<ItemStorage, Integer> shortages = new LinkedHashMap<>();
        for (final Need need : snapshot.needs())
        {
            long lacking = need.remainingCapacity();
            for (final var entry : stock.entrySet())
            {
                if (lacking <= 0)
                {
                    break;
                }
                if (entry.getValue() <= 0)
                {
                    continue;
                }
                final int supplied = need.contribution().applyAsInt(entry.getKey().getItemStack());
                if (supplied > 0)
                {
                    final int allocated = Math.min(positiveQuotient(lacking, supplied), entry.getValue());
                    lacking -= (long) allocated * supplied;
                    entry.setValue(entry.getValue() - allocated);
                }
            }
            if (lacking > 0)
            {
                shortages.merge(key(need.preferred()), positiveQuotient(lacking, need.preferredCapacity()),
                  (first, second) -> (int) Math.min(Integer.MAX_VALUE, (long) first + second));
            }
        }
        return shortages.entrySet().stream().map(entry -> entry.getKey().getItemStack().copyWithCount(entry.getValue())).toList();
    }

    private static Backlog backlog(final IColony colony, final Collection<ICitizenData> workers,
      final Set<IToken<?>> known, final Budget budget, final boolean fuelForecast)
    {
        long units = 0;
        int count = 0;
        final List<FuelTask> tasks = new ArrayList<>();
        for (final ICitizenData citizen : workers)
        {
            if (!(citizen.getJob() instanceof AbstractJobCrafter crafter))
            {
                continue;
            }
            // The native job lists can contain the same token in both places.
            for (final List<IToken<?>> tokens : List.of(crafter.getTaskQueue(), crafter.getAssignedTasks()))
            {
                for (final IToken<?> token : tokens)
                {
                    if (++budget.tasks > MAX_QUEUED_TASKS)
                    {
                        budget.partial = true;
                        return new Backlog(count, units, tasks);
                    }
                    if (!known.add(token))
                    {
                        continue;
                    }
                    final var request = colony.getRequestManager().getRequestForToken(token);
                    if (request == null || !ColonyLogistics.isOpen(request.getState()) || !(request.getRequest() instanceof AbstractCrafting craft))
                    {
                        continue;
                    }
                    final var recipe = fuelForecast && craft.getRecipeID() != null
                      ? IColonyManager.getInstance().getRecipeManager().getRecipe(craft.getRecipeID()) : null;
                    count++;
                    units += Math.max(0, craft.getCount());
                    if (recipe != null && recipe.getIntermediate() == Blocks.FURNACE)
                    {
                        tasks.add(new FuelTask(recipe, positiveQuotient(craft.getCount(), Math.max(1, recipe.getPrimaryOutput().getCount()))));
                    }
                }
            }
        }
        return new Backlog(count, units, tasks);
    }

    static long totalOutput(final BuildingStatisticsModule module)
    {
        final var stats = module.getBuildingStatisticsManager();
        long output = 0;
        for (final String type : stats.getStatTypes())
        {
            if (isOutputCounter(type))
            {
                output += Math.max(0, stats.getStatTotal(type));
            }
        }
        return output;
    }

    private static boolean isOutputCounter(final String type)
    {
        return type.startsWith(StatisticsConstants.ITEMS_CRAFTED_DETAIL) || type.startsWith(StatisticsConstants.ITEMS_SMELTED_DETAIL)
          || type.startsWith(StatisticsConstants.ITEMS_BAKED_DETAIL) || type.startsWith(StatisticsConstants.FOOD_COOKED_DETAIL)
          || type.equals(StatisticsConstants.TREE_CUT) || type.equals(StatisticsConstants.BLOCKS_MINED)
          || type.equals(StatisticsConstants.CROPS_HARVESTED) || type.equals(StatisticsConstants.FISH_CAUGHT)
          || type.equals(StatisticsConstants.ITEMS_COLLECTED);
    }

    static Window sample(final Window previous, final long now, final long output, final List<Integer> workers, final long queuedUnits)
    {
        if (previous == null || now < previous.measuredAt() || output < previous.output() || !workers.equals(previous.workers()))
        {
            return new Window(now, output, workers, 0, 0, 0, 0);
        }
        final long elapsed = now - previous.measuredAt();
        if (elapsed < MEASUREMENT_INTERVAL)
        {
            return previous;
        }
        final int change = (int) Math.min(Integer.MAX_VALUE, output - previous.output());
        final boolean stalled = change == 0 && queuedUnits > 0;
        final boolean overloaded = change > 0 && queuedUnits > (long) change * 2 * elapsed / MEASUREMENT_INTERVAL;
        return new Window(now, output, workers, stalled ? previous.zeroWindows() + 1 : 0,
          overloaded ? previous.overloadedWindows() + 1 : 0, change, elapsed);
    }

    private static String workplaceReport(final IBuilding building, final Backlog backlog, final Window window,
      final int capacity, final boolean stoppingSupplies)
    {
        if (backlog.count() == 0 && window.recentOutput() == 0)
        {
            return null;
        }
        final String label = SiteSelector.plainName(building) + " at " + building.getID().toShortString();
        final String observed = label + " · " + window.workers().size() + " assigned, " + window.recentOutput() + " recorded output over "
          + window.recentTicks() / 20 + " game seconds, " + backlog.count() + " native crafting tasks";
        if (window.zeroWindows() >= 2)
        {
            return observed + (stoppingSupplies ? " · check the indicated supplies" : " · no recent output from queued work");
        }
        if (window.overloadedWindows() >= 2 && !stoppingSupplies)
        {
            return observed + (capacity > window.workers().size() ? " · queue exceeds recent throughput, consider staffing an open position"
              : " · queue exceeds recent throughput, check whether another compatible workplace is justified");
        }
        return observed;
    }

    @SuppressWarnings("unchecked")
    private static void toolNeeds(final IColony colony, final IBuilding building, final Collection<ICitizenData> workers, final History history,
      final Set<ToolKey> observed, final List<Need> needs, final List<Observation> details, final Budget budget, final long now)
    {
        if (workers.isEmpty()) { return; }
        final List<ItemStack> local = new ArrayList<>(inventory(building.getItemHandlerCap(), budget).stream().filter(ItemStack::isDamageableItem).toList());
        final List<Tool> active = new ArrayList<>();
        final var manager = colony.getRequestManager();
        for (final IToken<?> token : building.getOpenRequestsByRequestableType().getOrDefault(TOOL, List.of()))
        {
            if (++budget.tasks > MAX_QUEUED_TASKS)
            {
                budget.partial = true;
                break;
            }
            final var request = manager.getRequestForToken(token);
            if (request != null && ColonyLogistics.isOpen(request.getState()) && request.getRequest() instanceof Tool tool && !tool.isArmor())
            {
                active.add(tool);
                // The ordinary wear forecast stops when a request opens. If the
                // tool already broke and no native supplier accepted the order,
                // keep its worker demand visible to the warehouse planner.
                // A newly staffed mine has no wear history. Request a basic
                // pick only when the native order accepts its tier. Higher-tier
                // orders stay with their normal supplier.
                ItemStack fallback = ItemStack.EMPTY;
                if (building instanceof com.minecolonies.core.colony.buildings.workerbuildings.BuildingFarmer
                      || building instanceof com.minecolonies.core.colony.buildings.workerbuildings.BuildingLumberjack) {
                    fallback = new ItemStack(Items.WOODEN_HOE);
                } else if (building instanceof com.minecolonies.core.colony.buildings.workerbuildings.BuildingMiner
                      && building.getBuildingLevel() == 1 && !DashboardSiteSettings.protectedBuilding(colony, building.getID())) {
                    fallback = new ItemStack(Items.WOODEN_PICKAXE);
                }
                if (!fallback.isEmpty() && tool.matches(fallback)
                      && (manager.getPlayerResolver().getAllAssignedRequests().contains(token)
                           || manager.getRetryingRequestResolver().getAllAssignedRequests().contains(token))) {
                    for (var worker : workers) {
                        if (worker.getJob() == null || worker.isPaused() || worker.getWorkBuilding() != building
                              || WorkforceDirector.protectedEmployment(colony, worker)
                              || !ToolIncidents.blocking(worker, request) || ToolIncidents.hasTool(worker, tool)
                              || building.getOpenRequestsOfType(worker.getId(), TOOL).stream()
                                  .noneMatch(own -> own.getId().equals(token))) { continue; }
                        if (!budget.partial && local.stream().noneMatch(tool::matches)) {
                            needs.add(Need.tools(fallback, 1, tool::matches));
                        }
                        break;
                    }
                }
            }
        }
        final Collection<EquipmentTypeEntry> equipment = ModEquipmentTypes.getRegistry().stream()
          .filter(kind -> !new Tool(kind, 0, 0).isArmor()).limit(48).toList();
        final int supportLevel = building.getMaxEquipmentLevel();
        for (final ICitizenData citizen : workers)
        {
            if (++budget.workers > MAX_WORKERS)
            {
                budget.partial = true;
                break;
            }
            final var entity = citizen.getEntity().filter(worker -> worker.isAlive()).orElse(null);
            if (entity == null)
            {
                continue;
            }
            final List<ItemStack> held = inventory(entity.getItemHandlerCitizen(), budget).stream().filter(ItemStack::isDamageableItem).toList();
            if (held.isEmpty())
            {
                continue;
            }
            for (final EquipmentTypeEntry kind : equipment)
            {
                final Tool allowed = new Tool(kind, 0, supportLevel);
                final List<ItemStack> usable = held.stream().filter(allowed::matches).toList();
                if (usable.isEmpty())
                {
                    continue;
                }
                final ItemStack current = usable.stream().max(Comparator.comparingInt(ProductionMonitoring::remaining)).orElseThrow();
                final ToolKey key = new ToolKey(citizen.getId(), kind.getRegistryName(), BuiltInRegistries.ITEM.getKey(current.getItem()));
                final int left = remaining(current);
                final Wear previous = history.wear.put(key, new Wear(left, now));
                observed.add(key);
                final int wear = previous == null ? 0 : Math.max(0, previous.remaining() - left);
                final long elapsed = previous == null ? 0 : now - previous.measuredAt();
                // A forester who loses the last hoe can no longer supply logs
                // for the sawmill that makes both workers' replacement tools.
                boolean sharedHoe = (building instanceof com.minecolonies.core.colony.buildings.workerbuildings.BuildingFarmer
                      || building instanceof com.minecolonies.core.colony.buildings.workerbuildings.BuildingLumberjack)
                      && !citizen.isPaused() && !WorkforceDirector.protectedEmployment(colony, citizen)
                      && (current.is(Items.WOODEN_HOE) || current.is(Items.STONE_HOE))
                      && allowed.matches(new ItemStack(Items.WOODEN_HOE))
                      && !budget.partial && held.stream().filter(allowed::matches).count() == 1;
                if ((!sharedHoe && !needsReplacement(left, current.getMaxDamage(), wear, elapsed))
                      || active.stream().anyMatch(request -> request.getEquipmentType() == kind))
                {
                    continue;
                }
                // Keep the worker's existing tier where possible. A weaker spare can fail at the next block.
                final int tier = kind.getMiningLevel(current);
                final Tool replacement = sharedHoe ? allowed : new Tool(kind, Math.max(0, tier), supportLevel);
                final Predicate<ItemStack> healthy = stack -> stack.isDamageableItem() && replacement.matches(stack)
                  && !needsReplacement(remaining(stack), stack.getMaxDamage(), 0, 0);
                final ItemStack spare = local.stream().filter(healthy).findFirst().orElse(ItemStack.EMPTY);
                if (spare.isEmpty())
                {
                    needs.add(Need.tools(new ItemStack(sharedHoe ? Items.WOODEN_HOE : current.getItem()), 1, healthy));
                }
                else
                {
                    local.remove(spare);
                }
                details.add(new Observation(2, citizen.getName() + " at " + SiteSelector.plainName(building) + " · "
                  + current.getHoverName().getString() + " has " + left + " durability"
                  + (spare.isEmpty() ? ", replacement forecast" : ", compatible spare at the workplace")));
            }
        }
    }

    static boolean needsReplacement(final int remaining, final int maximum, final int wear, final long measuredTicks)
    {
        final int low = Math.min(64, Math.max(4, maximum / 10));
        return remaining <= low || wear > 0 && measuredTicks > 0 && measuredTicks <= MEASUREMENT_INTERVAL
          && (long) remaining * measuredTicks <= (long) wear * MEASUREMENT_INTERVAL;
    }

    private static int remaining(final ItemStack stack)
    {
        return Math.max(0, stack.getMaxDamage() - stack.getDamageValue());
    }

    private static List<ItemStack> inventory(final IItemHandler handler, final Budget budget)
    {
        if (handler == null)
        {
            return List.of();
        }
        final List<ItemStack> result = new ArrayList<>();
        for (int slot = 0; slot < handler.getSlots(); ++slot)
        {
            if (++budget.slots > MAX_LOCAL_INVENTORY_SLOTS)
            {
                budget.partial = true;
                break;
            }
            final ItemStack stack = handler.getStackInSlot(slot);
            if (!stack.isEmpty())
            {
                result.add(stack);
            }
        }
        return result;
    }

    private static void fuelNeeds(final ServerLevel level, final IBuilding building, final Collection<ICitizenData> workers, final Backlog backlog,
      final List<Need> needs, final List<Observation> details, final Budget budget, final Map<BlockPos,Integer> cookingFuel)
    {
        if (backlog.fuelTasks().isEmpty())
        {
            return;
        }
        final FurnaceUserModule furnaceModule = building.getModule(BuildingModules.FURNACE);
        if (furnaceModule == null)
        {
            return;
        }
        final var enabled = building.getModule(BuildingModules.ITEMLIST_FUEL);
        final List<ItemStack> fuels = enabled == null ? List.of() : enabled.getList().stream().map(ItemStorage::getItemStack)
          .filter(stack -> burnTime(stack) > 0 && furnaceModule.isAllowedFuel(stack)).limit(12).toList();
        final String site = SiteSelector.plainName(building) + " at " + building.getID().toShortString();
        int furnaceCount = 0;
        final List<ItemStack> local = new ArrayList<>();
        final Set<BlockPos> visited = new HashSet<>();
        for (final BlockPos pos : furnaceModule.getFurnaces())
        {
            if (visited.size() >= MAX_FURNACES_PER_HUT)
            {
                budget.partial = true;
                break;
            }
            if (visited.add(pos) && level.isLoaded(pos) && level.getBlockEntity(pos) instanceof FurnaceBlockEntity furnace)
            {
                furnaceCount++;
                local.add(furnace.getItem(1));
            }
        }
        if (furnaceCount == 0 || fuels.isEmpty())
        {
            details.add(new Observation(0, site + (furnaceCount == 0 ? " · queued smelting needs a loaded registered furnace"
              : " · queued smelting needs an enabled furnace fuel")));
            return;
        }
        local.addAll(inventory(building.getItemHandlerCap(), budget));
        for (final ICitizenData citizen : workers)
        {
            citizen.getEntity().filter(entity -> entity.isAlive()).ifPresent(entity -> local.addAll(inventory(entity.getItemHandlerCitizen(), budget)));
        }
        final List<ItemStack> acceptable = fuels.stream().filter(fuel -> backlog.fuelTasks().stream()
          .noneMatch(task -> task.recipe().getCleanedInput().stream()
            .anyMatch(input -> ItemStack.isSameItemSameComponents(fuel, input.getItemStack()))
            || ItemStack.isSameItemSameComponents(fuel, task.recipe().getPrimaryOutput()))).toList();
        if (acceptable.isEmpty())
        {
            details.add(new Observation(1, site + " · enable a fuel separate from queued smelting ingredients"));
            return;
        }
        final Predicate<ItemStack> allowed = candidate -> acceptable.stream().anyMatch(fuel -> ItemStack.isSameItemSameComponents(fuel, candidate));
        final long burnNeeded = backlog.fuelTasks().stream()
          .mapToLong(task -> (long) task.batches() * smeltingBurnTicks(level, task.recipe().getRecipeSource(), task.recipe())).sum();
        final long burnOnHand = local.stream().filter(allowed).mapToLong(stack -> (long) burnTime(stack) * stack.getCount()).sum();
        final long missing = burnNeeded - burnOnHand;
        if (missing > 0)
        {
            // Prefer coal when permitted so the planner does not default to rare but long-burning items.
            final ItemStack fuel = acceptable.stream().filter(stack -> stack.is(Items.COAL)).findFirst()
              .orElseGet(() -> acceptable.stream().max(Comparator.comparingInt(ProductionMonitoring::burnTime)).orElseThrow());
            final int units = positiveQuotient(missing, burnTime(fuel));
            final boolean alreadyRequested = fuelAlreadyRequested(building, budget);
            if (!alreadyRequested && building instanceof com.minecolonies.core.colony.buildings.workerbuildings.BuildingCook
                  && !DashboardSiteSettings.protectedBuilding(building.getColony(), building.getID())) {
                var charcoal = new ItemStack(Items.CHARCOAL);
                if (allowed.test(charcoal)) {
                    cookingFuel.put(building.getID().immutable(), SupplyOutlook.fuelUnits(missing, burnTime(charcoal)));
                }
            }
            details.add(new Observation(2, site + " · queued smelting needs up to " + units + " more "
              + fuel.getHoverName().getString() + " beyond local furnace and worker stock"
              + (alreadyRequested ? " · native fuel request open" : "")));
            if (!alreadyRequested)
            {
                needs.add(new Need(fuel, missing, burnTime(fuel), candidate -> allowed.test(candidate) ? burnTime(candidate) : 0));
            }
        }
    }

    @SuppressWarnings("unchecked")
    private static boolean fuelAlreadyRequested(final IBuilding building, final Budget budget)
    {
        final var manager = building.getColony().getRequestManager();
        for (final IToken<?> token : building.getOpenRequestsByRequestableType().getOrDefault(STACK_LIST, List.of()))
        {
            if (++budget.tasks > MAX_QUEUED_TASKS)
            {
                budget.partial = true;
                return true;
            }
            final var request = manager.getRequestForToken(token);
            if (request != null && ColonyLogistics.isOpen(request.getState()) && request.getRequest() instanceof StackList stack
                  && stack.getDescription().equals(NATIVE_FUEL_REQUEST))
            {
                return true;
            }
        }
        return false;
    }

    static int smeltingBurnTicks(final ServerLevel level, final ResourceLocation registryId, final IRecipeStorage storage)
    {
        if (registryId != null)
        {
            final var direct = level.getRecipeManager().byKey(registryId).orElse(null);
            if (direct != null && direct.value() instanceof SmeltingRecipe smelting)
            {
                return Math.max(1, smelting.getCookingTime());
            }
        }
        if (storage == null || storage.getCleanedInput().size() != 1)
        {
            return DEFAULT_FURNACE_TICKS;
        }
        final var input = new SingleRecipeInput(storage.getCleanedInput().getFirst().getItemStack());
        final var match = level.getRecipeManager().getRecipeFor(RecipeType.SMELTING, input, level).orElse(null);
        if (match != null && ItemStack.isSameItemSameComponents(match.value().getResultItem(level.registryAccess()), storage.getPrimaryOutput()))
        {
            return Math.max(1, match.value().getCookingTime());
        }
        return DEFAULT_FURNACE_TICKS;
    }

    static int fuelUnits(final int batches, final int burnTicksPerBatch, final int fuelBurnTicks)
    {
        return positiveQuotient((long) batches * burnTicksPerBatch, fuelBurnTicks);
    }

    private static int positiveQuotient(final long count, final int divisor)
    {
        return count <= 0 || divisor <= 0 ? 0 : (int) Math.min(Integer.MAX_VALUE, 1 + (count - 1) / divisor);
    }

    private static int burnTime(final ItemStack stack)
    {
        return stack.isEmpty() ? 0 : Math.max(0, stack.getBurnTime(RecipeType.SMELTING));
    }

    private static ItemStorage key(final ItemStack stack)
    {
        return new ItemStorage(stack.copyWithCount(1), false, false);
    }
}
