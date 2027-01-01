// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import com.backwards.colonyautopilot.api.MilitaryApi;
import com.backwards.colonyautopilot.mixin.RackOwnerAccessor;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.permissions.Action;
import com.minecolonies.api.crafting.ItemStorage;
import com.minecolonies.api.entity.ai.statemachine.states.AIWorkerState;
import com.minecolonies.api.entity.citizen.AbstractEntityCitizen;
import com.minecolonies.core.colony.buildingextensions.FarmField;
import com.minecolonies.core.colony.buildings.modules.BuildingModules;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingFarmer;
import com.minecolonies.core.colony.jobs.JobFarmer;
import com.minecolonies.core.entity.ai.workers.production.agriculture.EntityAIWorkFarmer;
import com.minecolonies.core.tileentities.TileEntityRack;
import com.minecolonies.core.util.BuildingUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

/** Keep a native Farmer's pending surplus return alive at its ordinary work-to-idle boundary. */
public final class NativeFarmerDump
{
    private record Handoff(long started, long reviewed, BlockPos farm, java.lang.ref.WeakReference<Object> worker, ItemStack seed) {
        Handoff(long started, long reviewed, BlockPos farm, Object job, ItemStack seed) {
            this(started, reviewed, farm, new java.lang.ref.WeakReference<>(job), seed);
        }

        Object job() { return worker.get(); }
    }
    private static final java.util.Map<ICitizenData, Handoff> HANDOFFS = new java.util.WeakHashMap<>();

    private record Harvest(BlockPos farm, ItemStack crop) {}
    private record Collected(Handoff origin, int units) {}
    private static final java.util.Map<ICitizenData, Collected> COLLECTED = new java.util.WeakHashMap<>();

    // Only a physically present diner can offer produce. This never touches
    // the job state, seed keeps, assigned deliveries or native hunger clock.
    static int kitchenSurplus(ICitizenData person, ServerLevel level, ItemStack crop)
    {
        int held = matchingQuantity(person, crop);
        if (held <= 0) { return 0; }
        BuildingFarmer farm;
        int spare;
        var colony = person.getColony();
        if (person.getJob() instanceof JobFarmer job && person.getWorkBuilding() instanceof BuildingFarmer employer
              && job.getWorkerAI() instanceof EntityAIWorkFarmer ai && authorized(ai, true, true)
              && job.getActionsDone() > 0 && held > crop.getMaxStackSize() && surplus(employer, job, level)) {
            farm = employer;
            var kept = new ArrayList<ItemStorage>();
            int available = 0;
            var bag = person.getInventory();
            for (int i = 0; i < bag.getSlots(); i++) {
                var stack = bag.getStackInSlot(i);
                if (!stack.isEmpty()) {
                    int extra = employer.buildingRequiresCertainAmountOfItem(stack, kept, true, job.getJobRegistryEntry());
                    if (ItemStack.isSameItemSameComponents(stack, crop)) { available += Math.max(0, extra); }
                }
            }
            spare = Math.min(available, held - crop.getMaxStackSize());
        } else if (person.getJob() instanceof com.minecolonies.core.colony.jobs.JobDeliveryman job
              && job instanceof CourierMealCustody.NativeJob nativeJob && job.getTaskQueue().isEmpty()) {
            var receipt = COLLECTED.get(person);
            if (receipt == null) { return 0; }
            var origin = receipt.origin();
            long age = level.getGameTime() - origin.reviewed();
            if (origin.job() != job || age < 0 || age > 6000L || receipt.units() != held
                  || !ItemStack.isSameItemSameComponents(origin.seed(), crop)) {
                COLLECTED.remove(person);
                return 0;
            }
            var custody = nativeJob.colonyautopilot$mealCustody();
            if (custody == null || custody.legacyCount() != 0 || custody.ongoing() == null || !custody.ongoing().isEmpty()
                  || !(colony.getServerBuildingManager().getBuilding(origin.farm()) instanceof BuildingFarmer source)
                  || source.getBuildingLevel() <= 0 || source.getPickUpPriority() <= 0 || UpgradeDirector.tornDown(source)
                  || DashboardSiteSettings.protectedBuilding(colony, source.getID()) || !storage(colony, level, source)) { return 0; }
            farm = source;
            spare = held;
        } else { return 0; }
        var fields = farm.getModule(BuildingModules.FARMER_FIELDS);
        var stock = farm.getItemHandlerCap();
        if (fields == null || fields.assignManually() || fields.getOwnedExtensions().size() != 1
              || !(fields.getOwnedExtensions().iterator().next() instanceof FarmField field)
              || !farm.getID().equals(field.getBuildingId()) || !ItemStack.isSameItemSameComponents(seed(field), crop)
              || stock == null || stock.getSlots() > 4096) { return 0; }
        int stored = 0;
        for (int i = 0; i < stock.getSlots(); i++) {
            var stack = stock.getStackInSlot(i);
            if (ItemStack.isSameItemSameComponents(stack, crop)) { stored += stack.getCount(); }
        }
        return stored >= crop.getMaxStackSize() ? Math.min(spare, crop.getMaxStackSize()) : 0;
    }

    static void deliveredToKitchen(ICitizenData person)
    {
        COLLECTED.remove(person);
        HANDOFFS.remove(person);
    }

    private static Harvest harvest(IColony colony, ServerLevel level,
      com.minecolonies.api.colony.requestsystem.request.IRequest<?> request)
    {
        final var location = request.getRequester().getLocation();
        if (location == null || !level.dimension().equals(location.getDimension())
              || !(colony.getServerBuildingManager().getBuilding(location.getInDimensionLocation()) instanceof BuildingFarmer farm)
              || !request.getRequester().getId().equals(farm.getRequester().getId()) || farm.getPickUpPriority() <= 0
              || farm.getBuildingLevel() < 1 || UpgradeDirector.tornDown(farm) || DashboardSiteSettings.protectedBuilding(colony, farm.getID())
              || !storage(colony, level, farm)) { return null; }
        final var fields = farm.getModule(BuildingModules.FARMER_FIELDS);
        final var stock = farm.getItemHandlerCap();
        if (fields == null || fields.assignManually() || fields.getOwnedExtensions().size() != 1
              || !(fields.getOwnedExtensions().iterator().next() instanceof FarmField field)
              || !farm.getID().equals(field.getBuildingId()) || stock == null || stock.getSlots() > 4096) { return null; }
        final var crop = seed(field);
        if (crop.isEmpty() || !com.minecolonies.api.util.ItemStackUtils.ISFOOD.test(crop)) { return null; }
        int count = 0;
        for (int slot = 0; slot < stock.getSlots(); slot++) {
            var stack = stock.getStackInSlot(slot);
            if (ItemStack.isSameItemSameComponents(stack, crop)) { count += stack.getCount(); }
        }
        return count > crop.getMaxStackSize() ? new Harvest(farm.getID(), crop) : null;
    }

    /** Score existing native Pickup candidates only. Never create, reorder,
     * claim, release or modify a task, its deadline or a worker's cargo. */
    public static int harvestPriority(com.minecolonies.core.colony.jobs.JobDeliveryman job,
      com.minecolonies.api.colony.requestsystem.request.IRequest<?> request, int score)
    {
        if (request == null || !(request.getRequest() instanceof com.minecolonies.api.colony.requestsystem.requestable.deliveryman.Pickup pickup)
              || request.getState() != com.minecolonies.api.colony.requestsystem.request.RequestState.IN_PROGRESS) { return score; }
        var person = job.getCitizen();
        if (person == null || person.getJob() != job || !(person.getColony().getWorld() instanceof ServerLevel level)
              || !level.getServer().isSameThread()) { return score; }
        IColony colony = person.getColony();
        int urgent = LogisticsPriority.harvestScore(score, pickup.getPriority(),
          com.minecolonies.api.colony.requestsystem.requestable.deliveryman.AbstractDeliverymanRequestable.getMaxAgingPriority(true),
          colony.getDay(), pickup.getDay());
        if (urgent == score || !LogisticsPriority.enabled(colony) || !AutopilotConfig.realisticProgression(colony)
              || !AutopilotConfig.live(colony, AutopilotConfig.GROWTH_ENABLED) || !AdaptiveDevelopment.enabled(colony)
              || GovernorSettings.mode(colony) != GovernorSettings.Mode.AUTO
              || !GovernorSettings.delegated(colony, StrategicPolicy.Category.SPENDING)
              || EmergencyDirector.active(colony, EmergencyDirector.Kind.DEFENSE)
              || colony.getServerBuildingManager().getBuildings().size() > 512
              || colony.getCitizenManager().getCitizens().size() > 512
              || colony.getCitizenManager().getCitizens().stream().noneMatch(c -> c.getSaturation() >= 0 && c.getSaturation() < 6)
              || !NativeDiningRations.automatic(colony, level, person, null)
              || harvest(colony, level, request) == null) { return score; }
        ColonyAutopilot.LOGGER.debug("Native surplus pickup {} scored {} instead of {} for a hungry settlement", request.getId(), urgent, score);
        return urgent;
    }

    /** Native pickup closes its request before the courier returns to storage. */
    public static boolean observePickup(com.minecolonies.core.colony.jobs.JobDeliveryman job,
        com.minecolonies.api.colony.buildings.IBuilding source, java.util.function.BooleanSupplier collect)
    {
        if (!(source instanceof BuildingFarmer farm) || job.getCitizen().getColony() != farm.getColony()) { return collect.getAsBoolean(); }
        var fields = farm.getModule(BuildingModules.FARMER_FIELDS);
        if (fields == null || fields.assignManually() || fields.getOwnedExtensions().size() != 1
              || !(fields.getOwnedExtensions().iterator().next() instanceof FarmField field)
              || !farm.getID().equals(field.getBuildingId())) { return collect.getAsBoolean(); }
        ItemStack crop = seed(field);
        var person = job.getCitizen();
        int before = matchingQuantity(person, crop);
        boolean result = collect.getAsBoolean();
        if (before == 0 && matchingQuantity(person, crop) > 0 && com.minecolonies.api.util.ItemStackUtils.ISFOOD.test(crop)) {
            long now = farm.getColony().getWorld().getGameTime();
            var previous = HANDOFFS.get(person);
            long started = previous != null && previous.job() == job && person.getLeisureTime() > 0
                  ? previous.started() : now;
            var receipt = new Handoff(started, now, farm.getID(), job, crop.copyWithCount(1));
            HANDOFFS.put(person, receipt);
            COLLECTED.put(person, new Collected(receipt, matchingQuantity(person, crop)));
        }
        return result;
    }

    /** Only defer optional leisure. Native sleep, food, illness and emergency
     * decisions have already taken precedence at the CitizenAI call site. */
    public static boolean deferBreak(ICitizenData person)
    {
        if (person == null || person.getLeisureTime() <= 0 || !Double.isFinite(person.getSaturation())
              || person.getCitizenDiseaseHandler().isSick() || person.isAsleep() || person.isPaused()
              || !(person.getColony().getWorld() instanceof ServerLevel level) || !level.getServer().isSameThread()) { return false; }
        final var colony = person.getColony();
        final long now = level.getGameTime();
        var previous = HANDOFFS.get(person);
        if (previous != null && (previous.job() != person.getJob() || now < previous.started() || now - previous.started() > breakLimit(person) + 4400)) {
            HANDOFFS.remove(person);
            previous = null;
        }
        if (previous != null && now - previous.started() >= breakLimit(person)) { return false; }
        final long started = previous == null ? now : previous.started();
        if (person.getJob() instanceof com.minecolonies.core.colony.jobs.JobCook cook
              && person.getEntity().orElse(null) instanceof com.minecolonies.core.entity.citizen.EntityCitizen actor
              && NativeCookMealHandoff.canFinishMeal(actor)) {
            HANDOFFS.put(person, new Handoff(started, now, cook.getWorkBuilding().getID(), cook, ItemStack.EMPTY));
            return true;
        }
        if (person.getSaturation() < 6) { return false; }
        if (person.getJob() instanceof JobFarmer farmer && farmer.getWorkerAI() instanceof EntityAIWorkFarmer ai
              && authorized(ai) && (completedScanPending(ai) || ai.getState() == AIWorkerState.INVENTORY_FULL
              || farmer.getActionsDone() > 0 && surplus((BuildingFarmer) ai.building, farmer, level))) {
            HANDOFFS.put(person, new Handoff(started, now, ai.building.getID(), farmer, ItemStack.EMPTY));
            return true;
        }
        if (!(person.getJob() instanceof com.minecolonies.core.colony.jobs.JobDeliveryman job)
              || !AutopilotConfig.realisticProgression(colony) || !AutopilotConfig.productionPlanning(colony)
              || !AutopilotConfig.live(colony, AutopilotConfig.GROWTH_ENABLED) || !AdaptiveDevelopment.enabled(colony)
              || GovernorSettings.mode(colony) != GovernorSettings.Mode.AUTO
              || !GovernorSettings.delegated(colony, StrategicPolicy.Category.SPENDING)
              || EmergencyDirector.active(colony, EmergencyDirector.Kind.DEFENSE)
              || !NativeDiningRations.automatic(colony, level, person, null)
              || colony.getServerBuildingManager().getBuildings().size() > 512
              || !(colony.getRequestManager() instanceof com.minecolonies.core.colony.requestsystem.management.IStandardRequestManager requests)
              || requests.getRequestIdentitiesDataStore().getIdentities().size() > 2048) { return false; }
        final var queue = job.getTaskQueue();
        if (queue.size() > 1 || person.getInventory().getSlots() > MAX_SLOTS) { return false; }
        if (previous != null && !previous.seed().isEmpty()
              && matchingQuantity(person, previous.seed()) > 0
              && colony.getServerBuildingManager().getBuilding(previous.farm()) instanceof BuildingFarmer source
              && !DashboardSiteSettings.protectedBuilding(colony, source.getID()) && storage(colony, level, source)) {
            HANDOFFS.put(person, new Handoff(started, now, previous.farm(), job, previous.seed()));
            return true;
        }
        if (queue.isEmpty() && (colony.getCitizenManager().getCitizens().size() > 512
              || colony.getCitizenManager().getCitizens().stream().anyMatch(other -> other != person
                    && other.getJob() instanceof com.minecolonies.core.colony.jobs.JobDeliveryman))) { return false; }
        for (var request : requests.getRequestIdentitiesDataStore().getIdentities().values()) {
            if (!(request.getRequest() instanceof com.minecolonies.api.colony.requestsystem.requestable.deliveryman.Pickup)
                  || request.getState() != com.minecolonies.api.colony.requestsystem.request.RequestState.IN_PROGRESS
                  || !queue.isEmpty() && !queue.contains(request.getId())) { continue; }
            var harvest = harvest(colony, level, request);
            if (harvest != null) {
                HANDOFFS.put(person, new Handoff(started, now, harvest.farm(), job, harvest.crop()));
                return true;
            }
        }
        return false;
    }

    private static int breakLimit(ICitizenData person)
    {
        // A native Cook waits for a batch of meals, at 200 ticks per potato.
        return person.getJob() instanceof com.minecolonies.core.colony.jobs.JobCook ? 4800 : 1600;
    }

    public static boolean preserveBreak(ICitizenData person)
    {
        final var handoff = HANDOFFS.get(person);
        if (handoff == null || handoff.job() == null || handoff.job() != person.getJob()) { return false; }
        var actor = person.getEntity().orElse(null);
        if (!(actor instanceof com.minecolonies.core.entity.citizen.EntityCitizen citizen) || citizen.getCitizenAI() == null) { return false; }
        var state = citizen.getCitizenAI().getState();
        if (state != com.minecolonies.api.entity.ai.statemachine.states.CitizenAIState.WORK
              && state != com.minecolonies.api.entity.ai.statemachine.states.CitizenAIState.WORKING) { return false; }
        final long now = person.getColony().getWorld().getGameTime();
        return now >= handoff.reviewed() && now - handoff.reviewed() <= 100 && now - handoff.started() < breakLimit(person);
    }

    private static final int MAX_SLOTS = 128;
    private static final int MAX_RACKS = 64;
    private static final int MAX_FIELDS = 16;
    private static final long COMPLETION_LIFETIME = 24_000L;
    private static final Field FIELD_SEED = seedField();

    private NativeFarmerDump() {}

    /** One opaque, nonpersistent receipt belongs to the original native worker AI. */
    public interface CompletionSource
    {
        Completion colonyautopilot$scanCompletion();
    }

    private record Origin(EntityAIWorkFarmer ai, AbstractEntityCitizen actor, ICitizenData person,
                          JobFarmer job, BuildingFarmer farm, FarmField field, ServerLevel level,
                          ItemStack seed, int actions, int quantity, BlockPos previousPosition, long tick) {}

    /** Temporary proof for one actual native prepareForFarming invocation. */
    public static final class Scan
    {
        private final Origin origin;
        private final FarmField.Stage before;
        private FarmField.Stage after;
        private int advances;

        private Scan(final Origin origin, final FarmField.Stage before)
        {
            this.origin = origin;
            this.before = before;
        }
    }

    /** Native scan completion, never a replacement for current authority or custody checks. */
    public static final class Completion
    {
        private final Origin origin;
        private final FarmField.Stage stage;

        private Completion(final Scan scan)
        {
            origin = scan.origin;
            stage = scan.after;
        }

        public long issued() { return origin.tick(); }
    }

    /**
     * Capture the already-earned work before native preparation can set didWork
     * merely because its fourth empty scan was skipped. A nonnull cursor and
     * previous position bind this to an interrupted native field pass.
     */
    public static Scan beginScan(final EntityAIWorkFarmer ai, final boolean didWork,
      final boolean nativePending)
    {
        if (ai == null || !didWork || nativePending || ai.getState() != AIWorkerState.PREPARING) { return null; }
        final var actor = ai.getCitizen();
        final var person = actor == null ? null : actor.getCitizenData();
        if (person == null || !(person.getJob() instanceof JobFarmer job)
              || !(person.getWorkBuilding() instanceof BuildingFarmer farm)
              || !(farm.getColony().getWorld() instanceof ServerLevel level)
              || farm.getWorkingOffset() == null || farm.getPrevPos() == null || job.getActionsDone() <= 0) { return null; }
        final var fields = farm.getModule(BuildingModules.FARMER_FIELDS);
        if (fields == null || !(fields.getCurrentExtension() instanceof FarmField field)
              || field.getFieldStage() != FarmField.Stage.PLANTED && field.getFieldStage() != FarmField.Stage.EMPTY) { return null; }
        final var seed = seed(field);
        final int quantity = matchingQuantity(person, seed);
        if (seed.isEmpty() || seed.getCount() != 1 || quantity <= 0 || !canFinish(ai, false)) { return null; }
        return new Scan(new Origin(ai, actor, person, job, farm, field, level, seed,
          job.getActionsDone(), quantity, farm.getPrevPos().immutable(), level.getGameTime()), field.getFieldStage());
    }

    /** Observe the one stage advance that native preparation actually executed after scan exhaustion. */
    public static void advanced(final Scan scan, final FarmField field, final FarmField.Stage before)
    {
        if (scan == null) { return; }
        scan.advances++;
        final var origin = scan.origin;
        final var expected = before == FarmField.Stage.PLANTED ? FarmField.Stage.EMPTY
          : before == FarmField.Stage.EMPTY ? FarmField.Stage.HOED : null;
        if (scan.advances != 1 || field != origin.field() || before != scan.before
              || expected == null || field.getFieldStage() != expected
              || origin.farm().getWorkingOffset() != null || origin.level().getGameTime() != origin.tick()) { return; }
        scan.after = expected;
    }

    /** Publish only after the original preparation method returned IDLE without its own pending flag. */
    public static Completion completedScan(final EntityAIWorkFarmer ai, final Scan scan, final boolean nativePending)
    {
        if (scan == null || scan.advances != 1 || scan.after == null || nativePending
              || ai != scan.origin.ai() || scan.origin.level().getGameTime() != scan.origin.tick()) { return null; }
        final var completion = new Completion(scan);
        return current(ai, completion) && canFinish(ai, false) ? completion : null;
    }

    /** Pure identity/earned-work validation; reads never renew or manufacture a completion. */
    public static boolean current(final EntityAIWorkFarmer ai, final Completion completion)
    {
        if (ai == null || completion == null || ai.getState() == AIWorkerState.INVENTORY_FULL) { return false; }
        final var origin = completion.origin;
        final long age = origin.level().getGameTime() - origin.tick();
        if (ai != origin.ai() || age < 0 || age > COMPLETION_LIFETIME || ai.getCitizen() != origin.actor()
              || origin.actor().getCitizenData() != origin.person() || origin.actor().level() != origin.level()
              || origin.person().getEntity().orElse(null) != origin.actor() || origin.person().getJob() != origin.job()
              || origin.person().getWorkBuilding() != origin.farm() || origin.job().getCitizen() != origin.person()
              || origin.job().getWorkerAI() != ai || ai.building != origin.farm()
              || origin.job().getActionsDone() != origin.actions() || origin.farm().getWorkingOffset() != null
              || !origin.previousPosition().equals(origin.farm().getPrevPos())
              || origin.field().getFieldStage() != completion.stage
              || !origin.farm().getID().equals(origin.field().getBuildingId())
              || origin.farm().getColony().getWorld() != origin.level()
              || origin.farm().getColony().getCitizenManager().getCivilian(origin.person().getId()) != origin.person()
              || origin.farm().getColony().getServerBuildingManager().getBuilding(origin.farm().getID()) != origin.farm()
              || origin.farm().getColony().getServerBuildingManager().getMatchingBuildingExtension(origin.field().getId()) != origin.field()
              || !ItemStack.matches(origin.seed(), seed(origin.field()))
              || matchingQuantity(origin.person(), origin.seed()) != origin.quantity()) { return false; }
        final var fields = origin.farm().getModule(BuildingModules.FARMER_FIELDS);
        return fields != null && (fields.getCurrentExtension() == null || fields.getCurrentExtension() == origin.field())
          && fields.getOwnedExtensions().stream().anyMatch(field -> field == origin.field());
    }

    /** Return a working batch before another field pass consumes the remaining workday.
     * This is independent of completed scans. The native dump keeps seed, resets
     * actions and creates the pickup. Never interrupt meals or move the field cursor.
     */
    public static boolean harvestBatch(final EntityAIWorkFarmer ai, final boolean didWork)
    {
        if (!didWork || ai.getState() != AIWorkerState.FARMER_HARVEST) { return false; }
        final var actor = ai.getCitizen();
        final var person = actor == null ? null : actor.getCitizenData();
        if (person == null || !(person.getJob() instanceof JobFarmer job) || job.getActionsDone() < 16
              || !(person.getWorkBuilding() instanceof BuildingFarmer farm) || farm.getPrevPos() == null
              || farm.getWorkingOffset() == null) { return false; }
        // This is a return from an active harvest, never permission to start
        // another shift or interrupt a meal. A real surplus can be stranded
        // for a night if the whole settlement runs low during the same pass.
        if (!authorized(ai, true) || !surplus(farm, job, (ServerLevel) actor.level())) { return false; }
        final var fields = farm.getModule(BuildingModules.FARMER_FIELDS);
        return fields.getCurrentExtension() instanceof FarmField field
          && field.getFieldStage() == FarmField.Stage.PLANTED
          && fields.getOwnedExtensions().stream().anyMatch(owned -> owned == field)
          && (person.getSaturation() >= 6 || com.minecolonies.api.util.ItemStackUtils.ISFOOD.test(seed(field)))
          && matchingQuantity(person, seed(field)) >= 80;
    }

    public static boolean completedScanPending(final EntityAIWorkFarmer ai)
    {
        return ai instanceof CompletionSource source && current(ai, source.colonyautopilot$scanCompletion());
    }

    /**
     * Pure admission check. The caller may retain an admitted INVENTORY_FULL
     * transition through its final slot and native Pickup creation, even after
     * the last surplus stack has left the worker. No items, requests, seed keep
     * rules, field cursors or AI state are changed here.
     */
    public static boolean shouldFinish(final EntityAIWorkFarmer ai, final boolean nativePendingDump,
      final boolean admittedDump)
    {
        if (ai == null || !nativePendingDump && ai.getState() != AIWorkerState.INVENTORY_FULL
              && !completedScanPending(ai)) { return false; }
        return canFinish(ai, admittedDump);
    }

    private static boolean canFinish(final EntityAIWorkFarmer ai, final boolean admittedDump)
    {
        return authorized(ai) && (admittedDump && ai.getState() == AIWorkerState.INVENTORY_FULL
          || surplus((BuildingFarmer) ai.building, (JobFarmer) ai.getCitizen().getCitizenData().getJob(),
               (ServerLevel) ai.getCitizen().level()));
    }

    /** Inspect only ordinary, level farmland. Let native code handle terrain,
     * fertilizer, other plants, and any cell with a possible operation. */
    public static boolean scanField(final EntityAIWorkFarmer ai, final FarmField field)
    {
        if (!authorized(ai)) { return false; }
        final BuildingFarmer farm = (BuildingFarmer) ai.building;
        // Leave a single harvest to the native interrupted-pass protocol.
        if (ai.getState() == AIWorkerState.FARMER_HARVEST
              && ((JobFarmer) ai.getCitizen().getCitizenData().getJob()).getActionsDone() < 2) { return false; }
        if (farm.getWorkingOffset() == null || !farm.getID().equals(field.getBuildingId())) { return false; }
        final var fields = farm.getModule(BuildingModules.FARMER_FIELDS);
        final var sample = seed(field);
        return fields.getCurrentExtension() == field && fields.getOwnedExtensions().contains(field)
          && farm.getColony().getServerBuildingManager().getMatchingBuildingExtension(field.getId()) == field
          && sample.getCount() == 1 && sample.getItem() instanceof net.minecraft.world.item.BlockItem item
          && item.getBlock() instanceof net.minecraft.world.level.block.CropBlock;
    }

    /** A sole automatic field may have a second real job ready today. Do not
     * release it for the day between preparing a row and sowing it, or
     * between sowing and harvesting another, already mature row. */
    public static boolean readyNextPass(final EntityAIWorkFarmer ai, final FarmField field)
    {
        if (!authorized(ai)) { return false; }
        final var farm = (BuildingFarmer) ai.building;
        final var fields = farm.getModule(BuildingModules.FARMER_FIELDS);
        if (fields.getOwnedExtensions().size() != 1 || fields.getCurrentExtension() != field
              || !fields.getOwnedExtensions().contains(field) || !farm.getID().equals(field.getBuildingId())
              || farm.getColony().getServerBuildingManager().getMatchingBuildingExtension(field.getId()) != field) { return false; }
        final var sample = seed(field);
        if (sample.getCount() != 1 || !(sample.getItem() instanceof net.minecraft.world.item.BlockItem item)
              || !(item.getBlock() instanceof net.minecraft.world.level.block.CropBlock crop)) { return false; }
        final var center = field.getPosition();
        final var level = (ServerLevel) ai.getCitizen().level();
        final var stage = field.getFieldStage();
        if (!allowed(farm.getColony(), level, center)
              || stage != FarmField.Stage.PLANTED && matchingQuantity(ai.getCitizen().getCitizenData(), sample) < 1) { return false; }
        int west = field.getRadius(net.minecraft.core.Direction.WEST), east = field.getRadius(net.minecraft.core.Direction.EAST);
        int north = field.getRadius(net.minecraft.core.Direction.NORTH), south = field.getRadius(net.minecraft.core.Direction.SOUTH);
        if (west < 0 || east < 0 || north < 0 || south < 0 || west > 8 || east > 8 || north > 8 || south > 8) { return false; }
        for (var pos : BlockPos.betweenClosed(center.offset(-west, 0, -north), center.offset(east, 0, south)))
        {
            if (!level.isLoaded(pos)) { continue; }
            final var state = level.getBlockState(pos);
            if (stage == FarmField.Stage.PLANTED ? state.is(crop) && crop.isMaxAge(state)
                  : state.isAir() && level.getBlockState(pos.below()).is(net.minecraft.world.level.block.Blocks.FARMLAND)) { return true; }
        }
        return false;
    }

    public static boolean settled(final EntityAIWorkFarmer ai, final FarmField field, final BlockPos offset)
    {
        final var pos = field.getPosition().offset(offset.getX(), 0, offset.getZ());
        final var level = ai.getCitizen().level();
        if (!level.isLoaded(pos) || !level.getBlockState(pos.below()).is(net.minecraft.world.level.block.Blocks.FARMLAND)) { return false; }
        final var state = level.getBlockState(pos);
        if (ai.getState() == AIWorkerState.FARMER_HARVEST) { return state.isAir(); }
        if (ai.getState() == AIWorkerState.FARMER_HOE) { return true; }
        return ai.getState() == AIWorkerState.FARMER_PLANT
          && seed(field).getItem() instanceof net.minecraft.world.item.BlockItem item && state.is(item.getBlock());
    }

    static boolean authorized(final EntityAIWorkFarmer ai)
    {
        return authorized(ai, false);
    }

    private static boolean authorized(final EntityAIWorkFarmer ai, final boolean activeHarvest)
    {
        return authorized(ai, activeHarvest, false);
    }

    private static boolean authorized(final EntityAIWorkFarmer ai, final boolean activeHarvest, final boolean dining)
    {
        final var actor = ai.getCitizen();
        final var person = actor == null ? null : actor.getCitizenData();
        if (person == null || !(person.getWorkBuilding() instanceof BuildingFarmer farm)
              || farm.getClass() != BuildingFarmer.class || !(person.getJob() instanceof JobFarmer job)
              || job.getClass() != JobFarmer.class || ai.building != farm || job.getWorkerAI() != ai
              || job.getCitizen() != person || !(farm.getColony().getWorld() instanceof ServerLevel level)
              || !level.getServer().isSameThread()) { return false; }
        final var colony = farm.getColony();
        if (!AutopilotConfig.realisticProgression(colony) || !AutopilotConfig.productionPlanning(colony)
              || !AutopilotConfig.live(colony, AutopilotConfig.GROWTH_ENABLED) || !AdaptiveDevelopment.enabled(colony)
              || GovernorSettings.mode(colony) != GovernorSettings.Mode.AUTO
              || !GovernorSettings.delegated(colony, StrategicPolicy.Category.SPENDING)
              || person.getColony() != colony || colony.getCitizenManager().getCivilian(person.getId()) != person
              || colony.getServerBuildingManager().getBuilding(farm.getID()) != farm
              || person.getEntity().orElse(null) != actor || actor.level() != level || !actor.isAlive() || actor.isRemoved()
              || !person.getUUID().equals(actor.getUUID()) || person.isChild() || person.isPaused() || person.isAsleep()
              || !Double.isFinite(person.getSaturation()) || !dining && person.getSaturation() <= 2.5
              || person.getSaturation() < 6 && (!activeHarvest || colony.getCitizenManager().getCitizens().size() > 512
                 || colony.getCitizenManager().getCitizens().stream().noneMatch(other -> other != person
                     && other.getSaturation() < 6 && other.getEntity().filter(e -> e.isAlive() && e.level() == level).isPresent()))
              || person.getCitizenDiseaseHandler().isSick()
              || farm.getBuildingLevel() <= 0 || UpgradeDirector.tornDown(farm) || farm.getPickUpPriority() <= 0
              || DashboardSiteSettings.protectedBuilding(colony, farm.getID())
              || WorkforceDirector.protectedEmployment(colony, person) || CareerDirector.training(person)
              || ProviderMilitary.changeHold(person, MilitaryApi.CitizenOperation.ECONOMIC_WORK,
                job.getJobRegistryEntry().getKey(), farm.getID()) != null
              || EmergencyDirector.active(colony, EmergencyDirector.Kind.DEFENSE)
              || HutRecipeProcurement.onDelivery(actor) || FoundingTimber.carrying(actor)
              || CitizenWoodConversion.carrying(actor) || CarpenterPrerequisite.carrying(actor) || FoundingFood.ownsMovement(actor)
              || !allowed(colony, level, actor.blockPosition()) || !storage(colony, level, farm)) { return false; }
        final var workers = farm.getModule(BuildingModules.FARMER_CRAFT);
        final var fields = farm.getModule(BuildingModules.FARMER_FIELDS);
        if (workers == null || !workers.hasAssignedCitizen(person)
              || !BuildingUtils.canAutoHire(farm, workers.getHiringMode(), workers.getJobEntry())
              || fields == null || fields.assignManually()
              // hasTask only observes the native queue. getCurrentTask can remove
              // stale entries, so an observational handoff must never call it.
              || job.hasTask() || !job.getAssignedTasksFromDataStore().isEmpty()
              || job.getMaxCraftingCount() != 0 || job.getProgress() != 0
              || job.getCraftCounter() != 0 || !job.getSecondaryOutputs().isEmpty()) { return false; }
        return true;
    }

    private static boolean surplus(final BuildingFarmer farm, final JobFarmer job, final ServerLevel level)
    {
        final var module = farm.getModule(BuildingModules.FARMER_FIELDS);
        if (module == null || module.assignManually()) { return false; }
        final var fields = module.getOwnedExtensions();
        if (fields.isEmpty() || fields.size() > MAX_FIELDS) { return false; }
        final List<ItemStack> seeds = new ArrayList<>();
        for (final var extension : fields)
        {
            if (!(extension instanceof FarmField field) || !farm.getID().equals(field.getBuildingId())
                  || farm.getColony().getServerBuildingManager().getMatchingBuildingExtension(field.getId()) != field
                  || !level.isLoaded(field.getPosition())) { return false; }
            final var seed = seed(field);
            // The native keeper itself calls getSeed(), which sets count1.
            // Decline a noncanonical field before that otherwise unchanged
            // native calculation can normalize the player's stored sample.
            if (seed.isEmpty() || seed.getCount() != 1) { return false; }
            seeds.add(seed);
        }
        final var bag = job.getCitizen().getInventory();
        if (bag.getSlots() > MAX_SLOTS) { return false; }
        final var kept = new ArrayList<ItemStorage>();
        for (int slot = 0; slot < bag.getSlots(); slot++)
        {
            final var stack = bag.getStackInSlot(slot);
            if (stack.isEmpty()) { continue; }
            final int nativeSurplus = farm.buildingRequiresCertainAmountOfItem(stack, kept, true, job.getJobRegistryEntry());
            if (nativeSurplus > 0 && seeds.stream().anyMatch(seed -> ItemStack.isSameItemSameComponents(seed, stack))) { return true; }
        }
        return false;
    }

    private static int matchingQuantity(final ICitizenData person, final ItemStack seed)
    {
        if (seed.isEmpty() || person.getInventory().getSlots() > MAX_SLOTS) { return -1; }
        long count = 0;
        for (int slot = 0; slot < person.getInventory().getSlots(); slot++)
        {
            final var stack = person.getInventory().getStackInSlot(slot);
            if (ItemStack.isSameItemSameComponents(seed, stack)) { count += stack.getCount(); }
        }
        return count > Integer.MAX_VALUE ? -1 : (int) count;
    }

    private static Field seedField()
    {
        try
        {
            final var field = FarmField.class.getDeclaredField("seed");
            field.setAccessible(true);
            return field;
        }
        catch (ReflectiveOperationException | RuntimeException ignored) { return null; }
    }

    /** The native getter normalizes the live stack count; admission must only copy the existing field. */
    static ItemStack seed(final FarmField field)
    {
        if (FIELD_SEED == null) { return ItemStack.EMPTY; }
        try { return FIELD_SEED.get(field) instanceof ItemStack stack ? stack.copy() : ItemStack.EMPTY; }
        catch (IllegalAccessException | RuntimeException ignored) { return ItemStack.EMPTY; }
    }

    private static boolean storage(final IColony colony, final ServerLevel level, final BuildingFarmer farm)
    {
        if (farm.getContainers().size() > MAX_RACKS) { return false; }
        final var positions = new HashSet<>(farm.getContainers());
        positions.add(farm.getID());
        if (positions.size() > MAX_RACKS) { return false; }
        for (final var position : positions)
        {
            if (!allowed(colony, level, position) || !(level.getBlockEntity(position) instanceof TileEntityRack rack)
                  || position.equals(farm.getID()) && farm.getTileEntity() != rack
                  || !position.equals(farm.getID()) && (!HutPlacement.ownsStorage(farm, position) || !farm.isInBuilding(position)
                    || !((RackOwnerAccessor) rack).colonyautopilot$buildingPosition().equals(farm.getID()))) { return false; }
        }
        return true;
    }

    static boolean allowed(final IColony colony, final ServerLevel level, final BlockPos position)
    {
        return WorkstationWalk.entityActive(level, position) && DistrictPlanning.claimedAnchor(colony, level, position)
          && colony.getPermissions().hasPermission(colony.getPermissions().getRankOwner(), Action.MANAGE_HUTS)
          && colony.getPermissions().hasPermission(colony.getPermissions().getRankOwner(), Action.OPEN_CONTAINER)
          && colony.getPermissions().hasPermission(colony.getPermissions().getRankOwner(), Action.RIGHTCLICK_BLOCK)
          && level.mayInteract(HutPlacement.owner(colony, level), position)
          && ProtectedZones.footprintsFor(colony).stream().noneMatch(zone -> zone.intersects(position.getX(), position.getZ(), position.getX(), position.getZ()));
    }
}
