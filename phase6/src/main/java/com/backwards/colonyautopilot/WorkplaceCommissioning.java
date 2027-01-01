// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import com.minecolonies.api.IMinecoloniesAPI;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.requestsystem.requestable.crafting.AbstractCrafting;
import com.minecolonies.api.colony.workorders.WorkOrderType;
import com.minecolonies.api.eventbus.events.colony.ColonyDeletedModEvent;
import com.minecolonies.api.eventbus.events.colony.buildings.BuildingConstructionModEvent;
import com.minecolonies.api.eventbus.events.colony.buildings.BuildingRemovedModEvent;
import com.minecolonies.api.util.constant.StatisticsConstants;
import com.minecolonies.core.colony.buildings.modules.AbstractCraftingBuildingModule;
import com.minecolonies.core.colony.buildings.modules.BuildingStatisticsModule;
import com.minecolonies.core.colony.buildings.modules.CourierAssignmentModule;
import com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingCook;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingComposter;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingDeliveryman;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingHospital;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingWareHouse;
import com.minecolonies.core.colony.jobs.AbstractJobCrafter;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

/** Tracks whether a native workplace actually operated after construction, repair, or upgrade. */
final class WorkplaceCommissioning extends SavedData
{
    private static final int MAX_PLACES = 48;
    private static final int MAX_DETAILS = 6;
    private static final int REFRESH = 100;
    private static final String NAME = "colonyautopilot_commissioning";
    private static final Set<String> CRAFT_JOBS = Set.of("sawmill", "blacksmith", "stonemason", "stonesmeltery", "fletcher",
      "mechanic", "baker", "chef");
    private static final Map<IColony, Review> REVIEWS = new WeakHashMap<>();
    private final Map<Integer, LinkedHashMap<BlockPos, Checkpoint>> colonies = new HashMap<>();

    private record Checkpoint(int orderId, int level, ResourceLocation type, long baseline, boolean nativeServices) {}
    private record Review(long tick, int next, int tracked, List<Observation> sites) {}
    private record Observation(BlockPos position, String name, Reading reading) {}
    private record Reading(boolean verified, boolean supported, String detail)
    {
        Reading(final boolean verified, final String detail) { this(verified, true, detail); }
    }

    static void subscribe()
    {
        final var bus = IMinecoloniesAPI.getInstance().getEventBus();
        bus.subscribe(BuildingConstructionModEvent.class, WorkplaceCommissioning::completed);
        bus.subscribe(BuildingRemovedModEvent.class, event -> {
            final var building = event.getBuilding();
            if (building != null && building.getColony().getWorld() instanceof ServerLevel level)
            {
                final var colony = building.getColony();
                REVIEWS.remove(colony);
                final var saved = find(level);
                final var rows = saved == null ? null : saved.colonies.get(colony.getID());
                if (rows != null && rows.remove(building.getID()) != null) { saved.setDirty(); }
            }
        });
        bus.subscribe(ColonyDeletedModEvent.class, event -> {
            final var colony = event.getColony();
            if (colony != null && colony.getWorld() instanceof ServerLevel level)
            {
                REVIEWS.remove(colony);
                final var saved = find(level);
                if (saved != null && saved.colonies.remove(colony.getID()) != null) { saved.setDirty(); }
            }
        });
    }

    private static void completed(final BuildingConstructionModEvent event)
    {
        final var hut = event.getBuilding();
        final var order = event.getWorkOrder();
        if (hut == null || order == null || order.getID() <= 0 || hut.getBuildingLevel() < 1
              || hut.getModules(WorkerBuildingModule.class).isEmpty()
              || !AutopilotConfig.get(hut.getColony(), AutopilotConfig.WORKPLACE_COMMISSIONING)
              || !(hut.getColony().getWorld() instanceof ServerLevel level))
        {
            return;
        }
        final var kind = order.getWorkOrderType();
        if (kind != WorkOrderType.BUILD && kind != WorkOrderType.UPGRADE && kind != WorkOrderType.REPAIR) { return; }
        final var colony = hut.getColony();
        final var saved = level.getDataStorage().computeIfAbsent(factory(), NAME);
        final var rows = saved.colonies.computeIfAbsent(colony.getID(), ignored -> new LinkedHashMap<>());
        final var current = rows.get(hut.getID());
        if (current != null && current.orderId() == order.getID()) { return; }
        rows.remove(hut.getID());
        if (rows.size() >= MAX_PLACES) { rows.pollFirstEntry(); }
        rows.put(hut.getID().immutable(), new Checkpoint(order.getID(), hut.getBuildingLevel(),
          hut.getBuildingType().getRegistryName(), output(hut), true));
        saved.setDirty();
        REVIEWS.remove(colony);
    }

    static List<String> status(final IColony colony)
    {
        final var review = review(colony);
        if (review == null) { return List.of(); }
        final List<String> lines = new ArrayList<>();
        lines.add("Workplace commissioning · " + review.sites().size() + " reviewed of " + review.tracked() + " tracked, "
          + review.sites().stream().filter(site -> site.reading().verified()).count() + " with verified new output in this review");
        review.sites().stream().map(site -> site.reading().detail()).forEach(lines::add);
        return List.copyOf(lines);
    }

    static List<AdaptiveDevelopment.Goal> pending(final IColony colony)
    {
        final var review = review(colony);
        return review == null ? List.of() : review.sites().stream()
          .filter(site -> site.reading().supported() && !site.reading().verified()).limit(3)
          .map(site -> new AdaptiveDevelopment.Goal("operate/" + Long.toUnsignedString(site.position().asLong()),
            "Bring " + site.name() + " into service", site.reading().detail(), 65, List.of())).toList();
    }

    private static Review review(final IColony colony)
    {
        if (!(colony.getWorld() instanceof ServerLevel level) || !AutopilotConfig.get(colony, AutopilotConfig.WORKPLACE_COMMISSIONING))
        {
            return null;
        }
        final var saved = find(level);
        final var tracked = saved == null ? null : saved.colonies.get(colony.getID());
        if (tracked == null || tracked.isEmpty()) { return null; }
        final long now = level.getGameTime();
        final var previous = REVIEWS.get(colony);
        if (previous != null && now >= previous.tick() && now - previous.tick() < REFRESH) { return previous; }
        final var sites = new ArrayList<>(tracked.reversed().entrySet());
        int cursor = previous == null ? 0 : previous.next() % sites.size();
        final List<Observation> reviewed = new ArrayList<>();
        for (int considered = 0; considered < Math.min(sites.size(), MAX_DETAILS); considered++)
        {
            final var entry = sites.get(cursor);
            cursor = (cursor + 1) % sites.size();
            final var hut = colony.getServerBuildingManager().getBuilding(entry.getKey());
            var state = entry.getValue();
            if (hut != null && hut.getBuildingLevel() == state.level() && hut.getBuildingType().getRegistryName().equals(state.type()))
            {
                if (!state.nativeServices() && level.isLoaded(hut.getID()) && serviceCounter(hut) != null)
                {
                    state = new Checkpoint(state.orderId(), state.level(), state.type(), output(hut), true);
                    tracked.put(entry.getKey(), state);
                    saved.setDirty();
                }
                reviewed.add(new Observation(hut.getID(), SiteSelector.plainName(hut), inspect(level, hut, state)));
            }
        }
        final var result = new Review(now, cursor, tracked.size(), List.copyOf(reviewed));
        REVIEWS.put(colony, result);
        return result;
    }

    private static Reading inspect(final ServerLevel level, final IBuilding hut, final Checkpoint state)
    {
        final String label = SiteSelector.plainName(hut) + " at " + hut.getID().toShortString() + " · ";
        if (!level.isLoaded(hut.getID())) { return new Reading(false, false, label + "unloaded"); }
        if (UpgradeDirector.tornDown(hut)) { return new Reading(false, false, label + "native workplace is deconstructed"); }
        final boolean newOutput = output(hut) > state.baseline();
        final var nativeWork = NativeWorkplaceReadiness.inspect(level, hut, newOutput);
        if (nativeWork != null)
        {
            final String evidence = newOutput ? "recorded native output or service after the last work order"
              : nativeWork.ready() ? "awaiting observed output or service after the last work order" : "awaiting operating requirements";
            return new Reading(newOutput && (!GreenhouseReadiness.supports(hut) || nativeWork.ready()), label + nativeWork.detail() + " · " + evidence
              + (nativeWork.ready() && !(hut instanceof BuildingDeliveryman) ? " · " + delivery(level, hut) : ""));
        }
        final var modules = hut.getModules(AbstractCraftingBuildingModule.class).stream().filter(WorkplaceCommissioning::supported).limit(4).toList();
        if (modules.isEmpty())
        {
            final var food = FoodCommissioning.trackedWorkplace(level, hut);
            if (food == null) { return new Reading(false, false, label + "operating requirements need a verified profession adapter"); }
            return new Reading(newOutput, food.detail() + (newOutput ? " · recorded native output after the last work order" : ""));
        }
        String reason = "needs an enabled, currently valid native recipe";
        for (final var module : modules)
        {
            final var hold = SpecialistReadiness.workshop(level, hut, module);
            if (hold != null)
            {
                reason = hold.detail();
                continue;
            }
            final var manager = IColonyManager.getInstance().getRecipeManager();
            for (final var token : module.getRecipes().stream().limit(16).toList())
            {
                if (module.isDisabled(token)) { continue; }
                final var recipe = manager.getRecipe(token);
                if (recipe == null || recipe.getPrimaryOutput().isEmpty()) { continue; }
                final var recipeHold = ProductionRecipes.commissioningRecipeHold(hut, module, recipe, token);
                if (recipeHold != null)
                {
                    reason = recipeHold.detail();
                    continue;
                }
                final String inputHold = requestedInputs(hut, module);
                if (inputHold != null) { return new Reading(false, label + inputHold); }
                return new Reading(newOutput, label + (newOutput ? "recorded native output after the last work order"
                  : "ready for native work, awaiting observed output after the last work order") + " · " + delivery(level, hut));
            }
        }
        return new Reading(false, label + reason);
    }

    private static boolean supported(final AbstractCraftingBuildingModule module)
    {
        final var job = module.getCraftingJob();
        final var id = job == null ? null : job.getJobRegistryEntry().getKey();
        return job instanceof AbstractJobCrafter<?, ?> && id != null && id.getNamespace().equals("minecolonies") && CRAFT_JOBS.contains(id.getPath());
    }

    private static String requestedInputs(final IBuilding hut, final AbstractCraftingBuildingModule module)
    {
        final var colony = hut.getColony();
        final var requestManager = colony.getRequestManager();
        final var recipeManager = IColonyManager.getInstance().getRecipeManager();
        for (final var citizen : hut.getAllAssignedCitizen().stream().limit(8).toList())
        {
            if (!(citizen.getJob() instanceof AbstractJobCrafter<?, ?> job)
                  || job.getJobRegistryEntry() != module.getCraftingJob().getJobRegistryEntry()) { continue; }
            for (final var token : job.getAssignedTasks().stream().limit(8).toList())
            {
                final var request = requestManager.getRequestForToken(token);
                if (request == null || !ColonyLogistics.isOpen(request.getState()) || !(request.getRequest() instanceof AbstractCrafting crafting)
                      || crafting.getRecipeID() == null || !module.getRecipes().contains(crafting.getRecipeID())) { continue; }
                final var recipe = recipeManager.getRecipe(crafting.getRecipeID());
                if (recipe == null || recipe.getCleanedInput().size() > 9) { continue; }
                final var ingredients = recipe.getCleanedInput().stream().map(input -> input.getItemStack()
                  .copyWithCount(input.getAmount())).toList();
                final String missing = ProductionRecipes.missingInputs(ingredients,
                  input -> EmergencySupplies.count(hut, stack -> ItemStack.isSameItemSameComponents(input, stack)));
                if (!missing.isEmpty()) { return "native request is waiting for the next batch of local inputs · " + missing; }
            }
        }
        return null;
    }

    private static String delivery(final ServerLevel level, final IBuilding hut)
    {
        final var warehouses = hut.getColony().getServerBuildingManager().getBuildings().values().stream().limit(256)
          .filter(candidate -> candidate instanceof BuildingWareHouse && candidate.getBuildingLevel() > 0 && !UpgradeDirector.tornDown(candidate)
            && level.isLoaded(candidate.getID()))
          .sorted(Comparator.comparingInt(candidate -> HousingCommutes.estimate(hut.getID(), candidate.getID()))).limit(2).toList();
        for (final var warehouse : warehouses)
        {
            final var couriers = warehouse.getModule(CourierAssignmentModule.class);
            if (couriers != null && couriers.getAssignedCitizen().stream().anyMatch(worker -> SpecialistReadiness.activeWorker(level, worker))
                  && TickBudget.optional())
            {
                TickBudget.spend(16);
                if (HousingCommutes.route(level, hut.getID(), warehouse.getID()).isPresent()) { return "loaded walking route to staffed Warehouse"; }
            }
        }
        return "Warehouse delivery access unverified";
    }

    private static long output(final IBuilding hut)
    {
        final var module = hut.getModule(BuildingStatisticsModule.class);
        if (module == null) { return 0; }
        final String service = serviceCounter(hut);
        if (service == null) { return ProductionMonitoring.totalOutput(module); }
        final var stats = module.getBuildingStatisticsManager();
        return stats.getStatTypes().stream().filter(type -> type.startsWith(service))
          .mapToLong(type -> Math.max(0, stats.getStatTotal(type))).sum();
    }

    private static String serviceCounter(final IBuilding hut)
    {
        if (GreenhouseReadiness.supports(hut)) { return "fields_"; }
        if (hut.getClass() == BuildingDeliveryman.class) { return ColonyJournal.PHYSICAL_COURIER_ITEMS; }
        if (hut.getClass() == BuildingCook.class) { return StatisticsConstants.FOOD_SERVED_DETAIL; }
        if (hut.getClass() == BuildingHospital.class) { return StatisticsConstants.DISEASES_TREATED; }
        if (hut instanceof BuildingComposter) { return StatisticsConstants.PRODUCT_COLLECTED; }
        return null;
    }

    private static Factory<WorkplaceCommissioning> factory() { return new Factory<>(WorkplaceCommissioning::new, WorkplaceCommissioning::load, null); }

    private static WorkplaceCommissioning find(final ServerLevel level) { return level.getDataStorage().get(factory(), NAME); }

    static WorkplaceCommissioning load(final CompoundTag tag, final HolderLookup.Provider registries)
    {
        final var saved = new WorkplaceCommissioning();
        for (final Tag entry : tag.getList("places", Tag.TAG_COMPOUND))
        {
            if (!(entry instanceof CompoundTag row)) { continue; }
            final var type = ResourceLocation.tryParse(row.getString("type"));
            final int order = row.getInt("order");
            final int tier = row.getInt("level");
            final int colony = row.getInt("colony");
            if (type == null || order <= 0 || tier <= 0 || colony <= 0) { continue; }
            final var rows = saved.colonies.computeIfAbsent(colony, ignored -> new LinkedHashMap<>());
            if (rows.size() < MAX_PLACES)
            {
                rows.put(BlockPos.of(row.getLong("pos")), new Checkpoint(order, tier, type, Math.max(0, row.getLong("baseline")),
                  row.getBoolean("nativeServices")));
            }
        }
        return saved;
    }

    @Override
    public CompoundTag save(final CompoundTag tag, final HolderLookup.Provider registries)
    {
        final ListTag places = new ListTag();
        colonies.forEach((colony, rows) -> rows.forEach((pos, state) -> {
            final CompoundTag row = new CompoundTag();
            row.putInt("colony", colony);
            row.putLong("pos", pos.asLong());
            row.putInt("order", state.orderId());
            row.putInt("level", state.level());
            row.putString("type", state.type().toString());
            row.putLong("baseline", state.baseline());
            row.putBoolean("nativeServices", state.nativeServices());
            places.add(row);
        }));
        tag.put("places", places);
        return tag;
    }
}
