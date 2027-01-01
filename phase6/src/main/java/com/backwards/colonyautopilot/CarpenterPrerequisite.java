// Colony Autopilot - GPL-3.0
package com.backwards.colonyautopilot;

import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.permissions.Action;
import com.minecolonies.api.colony.requestsystem.StandardFactoryController;
import com.minecolonies.api.colony.requestsystem.request.IRequest;
import com.minecolonies.api.colony.requestsystem.requestable.Stack;
import com.minecolonies.api.colony.requestsystem.requestable.crafting.PublicCrafting;
import com.minecolonies.api.colony.requestsystem.token.IToken;
import com.minecolonies.api.crafting.ItemStorage;
import com.minecolonies.api.entity.citizen.AbstractEntityCitizen;
import com.minecolonies.api.equipment.ModEquipmentTypes;
import com.minecolonies.core.colony.buildings.modules.BuildingModules;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingBuilder;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingSawmill;
import com.minecolonies.core.colony.jobs.JobSawmill;
import com.minecolonies.core.colony.requestsystem.resolvers.BuildingRequestResolver;
import com.minecolonies.core.colony.requestsystem.resolvers.PublicWorkerCraftingProductionResolver;
import com.minecolonies.core.entity.ai.workers.service.EntityAIWorkDeliveryman;
import com.minecolonies.core.tileentities.TileEntityRack;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.ItemHandlerHelper;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** A paid one-slot errand belonging to one waiting native crafting ingredient, never a second native order. */
final class CarpenterPrerequisite
{
    private static final String TAG = "colonyautopilot:carpenter_prerequisite";
    private static final String PREFIX = "carpenter-prerequisite/";
    private static final int MAX_TASKS = 16, MAX_NODES = 64, MAX_DEPTH = 4, MAX_RACKS = 12, MAX_SLOTS = 128;

    private record Bound(IRequest<? extends Stack> leaf, IRequest<? extends Stack> ingredient,
                         IRequest<?> parent, PublicCrafting craft) {}
    private record Node(IToken<?> token, int depth) {}
    private record Stock(Map<ItemStorage, Integer> total, Map<ItemStorage, Integer> free) {}

    private CarpenterPrerequisite() {}

    static boolean carrying(final AbstractEntityCitizen actor) { return actor.getPersistentData().contains(TAG); }

    static String review(final IColony colony, final ServerLevel level, final List<? extends IBuilding> mills,
      final Map<ItemStorage, Integer> warehouse)
    {
        for (final var building : mills)
        {
            if (!(building instanceof BuildingSawmill mill)) { continue; }
            for (final var citizen : mill.getAllAssignedCitizen())
            {
                final var actor = citizen.getEntity().orElse(null);
                if (actor == null || CitizenWoodConversion.carrying(actor)) { continue; }
                if (carrying(actor))
                {
                    if (!mayContinue(colony, level, mill, actor)) { continue; }
                    activate(actor);
                    return advance(colony, level, mill, actor, warehouse);
                }
                if (!eligible(colony, level, mill, actor) || !TickBudget.optional()) { continue; }
                // Registered stonecutting recipes supply conversion definitions;
                // the authorized Carpenter performs that paid work at its native Sawmill.
                final var station = mill.getID();
                if (!allowed(colony, level, station)) { continue; }
                for (final var bound : waiting(colony, level, mill, actor))
                {
                    final var stock = stock(colony, level, mill, actor, bound, ItemStack.EMPTY);
                    if (stock == null) { continue; }
                    if (!missing(bound, stock, warehouse))
                    {
                        colony.getRequestManager().onColonyUpdate(request -> request.getId().equals(bound.leaf().getId()));
                        return "Native Carpenter rechecking its stocked recipe ingredient";
                    }
                    for (final var rack : HutPlacement.storagePoints(mill).limit(MAX_RACKS).toList())
                    {
                        final var source = inventory(colony, level, mill, rack);
                        if (source == null || source.getSlots() > MAX_SLOTS) { continue; }
                        for (int slot = 0; slot < source.getSlots(); slot++)
                        {
                            final var input = source.extractItem(slot, 1, true);
                            final var wanted = bound.leaf().getRequest().getStack();
                            if (input.isEmpty() || stock.free().getOrDefault(ColonyEconomy.key(input), 0) <= 0
                                  || CitizenWoodConversion.carriedResult(level, input, wanted).isEmpty()) { continue; }
                            final var bag = citizen.getInventory();
                            int pocket = -1;
                            for (int i = 0; i < bag.getSlots(); i++)
                            {
                                if (bag.getStackInSlot(i).isEmpty() && bag.insertItem(i, input, true).isEmpty()) { pocket = i; break; }
                            }
                            if (pocket < 0) { return null; }
                            final var intent = save(colony, level, mill, actor, bound);
                            intent.putInt("slot", pocket);
                            intent.putLong("rack", rack.asLong());
                            intent.putLong("workplace", station.asLong());
                            intent.put("input", input.save(level.registryAccess()));
                            intent.putBoolean("collect", true);
                            if (lease(colony, level, actor, intent) == null) { continue; }
                            actor.getPersistentData().put(TAG, intent);
                            activate(actor);
                            return advance(colony, level, mill, actor, warehouse);
                        }
                    }
                }
            }
        }
        return null;
    }

    private static boolean eligible(final IColony colony, final ServerLevel level, final BuildingSawmill mill,
      final AbstractEntityCitizen actor)
    {
        final var citizen = actor.getCitizenData();
        return AutopilotConfig.live(colony, AutopilotConfig.CITIZEN_WOOD_CONVERSION)
          && GovernorSettings.mode(colony) == GovernorSettings.Mode.AUTO
          && GovernorSettings.permits(colony, StrategicPolicy.Category.SPENDING)
          && citizen != null && citizen.getColony() == colony && citizen.getWorkBuilding() == mill
          && citizen.getJob() instanceof JobSawmill job && !job.hasTask() && job.getTaskQueue().isEmpty()
          && mill.getAllAssignedCitizen().contains(citizen) && job.getAssignedTasksFromDataStore().size() <= MAX_TASKS
          && mill.getBuildingLevel() > 0 && !mill.isDeconstructed() && level.isLoaded(mill.getID())
          && colony.getServerBuildingManager().getBuilding(mill.getID()) == mill
          && SpecialistReadiness.activeWorker(level, citizen) && citizen.getSaturation() >= 6
          && !citizen.isAsleep() && !CareerDirector.training(citizen) && !actor.isSleeping() && !actor.isPassenger()
          && actor.getTarget() == null && !HutRecipeProcurement.onDelivery(actor)
          && !WorkforceDirector.protectedEmployment(colony, citizen) && !DashboardSiteSettings.protectedBuilding(colony, mill.getID())
          && !EmergencyDirector.active(colony, EmergencyDirector.Kind.DEFENSE)
          && !EmergencyDirector.active(colony, EmergencyDirector.Kind.MEDICAL)
          && colony.getPermissions().hasPermission(colony.getPermissions().getRankOwner(), Action.OPEN_CONTAINER)
          && colony.getPermissions().hasPermission(colony.getPermissions().getRankOwner(), Action.RIGHTCLICK_BLOCK)
          && allowed(colony, level, mill.getID());
    }

    private static boolean allowed(final IColony colony, final ServerLevel level, final BlockPos pos)
    {
        return level.isLoaded(pos) && DistrictPlanning.claimedAnchor(colony, level, pos)
          && level.mayInteract(HutPlacement.owner(colony, level), pos)
          && ProtectedZones.footprintsFor(colony).stream().noneMatch(box -> box.intersects(pos.getX(), pos.getZ(), pos.getX(), pos.getZ()));
    }

    private static IItemHandler inventory(final IColony colony, final ServerLevel level, final BuildingSawmill mill, final BlockPos pos)
    {
        return allowed(colony, level, pos) ? HutPlacement.inventory(colony, level, mill, pos, null) : null;
    }

    /** Count only live exact raw-log children of assigned, enabled, unpaid native sawmill jobs. */
    static void waitingLogs(IColony colony, ServerLevel level, BuildingSawmill mill, Map<String, Integer> missing)
    {
        for (var worker : mill.getAllAssignedCitizen().stream().limit(4).toList())
        {
            var actor = worker.getEntity().orElse(null);
            if (actor == null || !TickBudget.optional() || !eligible(colony, level, mill, actor)) { continue; }
            for (var bound : waiting(colony, level, mill, actor))
            {
                var request = bound.leaf();
                var stack = request.getRequest().getStack();
                var id = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(stack.getItem());
                if (!id.getNamespace().equals("minecraft") || !id.getPath().endsWith("_log")
                      || ConstructionStock.logFor(id.getPath()) == null || !request.getDeliveries().isEmpty()
                      || !bound.ingredient().getDeliveries().isEmpty()) { continue; }
                missing.merge(id.getPath(), request.getRequest().getCount(), Math::max);
            }
        }
    }

    private static List<Bound> waiting(final IColony colony, final ServerLevel level, final BuildingSawmill mill,
      final AbstractEntityCitizen actor)
    {
        final var job = (JobSawmill) actor.getCitizenData().getJob();
        final var queue = new java.util.ArrayDeque<Node>();
        for (final var token : job.getAssignedTasksFromDataStore()) { queue.add(new Node(token, 0)); }
        final var seen = new HashSet<IToken<?>>();
        final var found = new ArrayList<Bound>();
        while (!queue.isEmpty() && seen.size() < MAX_NODES && found.size() < 8 && TickBudget.has())
        {
            final var node = queue.removeFirst();
            if (!seen.add(node.token())) { continue; }
            TickBudget.spend(1);
            final var request = colony.getRequestManager().getRequestForToken(node.token());
            if (request == null || !ColonyLogistics.isOpen(request.getState())) { continue; }
            if (request.getRequest() instanceof Stack && !request.hasChildren())
            {
                final var bound = bind(colony, level, mill, actor, request.getId());
                if (bound != null) { found.add(bound); }
            }
            if (node.depth() < MAX_DEPTH && request.getChildren().size() <= MAX_NODES - seen.size())
            {
                for (final var child : request.getChildren()) { queue.addLast(new Node(child, node.depth() + 1)); }
            }
        }
        return found;
    }

    @SuppressWarnings("unchecked")
    private static Bound bind(final IColony colony, final ServerLevel level, final BuildingSawmill mill,
      final AbstractEntityCitizen actor, final IToken<?> token)
    {
        final var manager = colony.getRequestManager();
        final var leaf = manager.getRequestForToken(token);
        if (leaf == null || leaf.hasChildren() || !(leaf.getRequest() instanceof Stack wanted)
              || !manager.getPlayerResolver().getAllAssignedRequests().contains(token)
                && !manager.getRetryingRequestResolver().getAllAssignedRequests().contains(token)
              || !CitizenWoodConversion.wood(wanted.getStack()) || !wanted.matchNBT() || !wanted.matchDamage()) { return null; }
        final var job = (JobSawmill) actor.getCitizenData().getJob();
        IRequest<?> cursor = leaf;
        final var seen = new HashSet<IToken<?>>();
        for (int depth = 0; depth < MAX_DEPTH; depth++)
        {
            if (!seen.add(cursor.getId()) || !ColonyLogistics.isOpen(cursor.getState()) || !cursor.hasParent()
                  || !(cursor.getRequest() instanceof Stack input) || !input.matchNBT() || !input.matchDamage()
                  || input.getCount() < 1 || input.getCount() > 256 || input.getMinimumCount() < 1
                  || !ItemStack.isSameItemSameComponents(input.getStack(), wanted.getStack())
                  || !at(cursor, level, mill.getID())) { return null; }
            final var parent = manager.getRequestForToken(cursor.getParent());
            if (parent == null || !parent.getChildren().contains(cursor.getId())) { return null; }
            if (parent.getRequest() instanceof PublicCrafting craft)
            {
                if (!job.getAssignedTasksFromDataStore().contains(parent.getId()) || !ColonyLogistics.isOpen(parent.getState())
                      || !at(parent, level, mill.getID()) || craft.getRecipeID() == null || craft.getCount() < 1 || craft.getCount() > 64
                      || craft.getMinCount() < 1 || craft.getMinCount() > craft.getCount()
                      || !(cursor.getRequester() instanceof PublicWorkerCraftingProductionResolver production)
                      || production.getJobEntry() != job.getJobRegistryEntry()
                      || !production.equals(manager.getResolverForRequest(parent.getId()))) { return null; }
                final var module = mill.getModule(BuildingModules.SAWMILL_CRAFT);
                final var recipe = IColonyManager.getInstance().getRecipeManager().getRecipe(craft.getRecipeID());
                final var first = module == null ? null : module.getFirstRecipe(craft.getStack());
                if (module == null || !module.getRecipes().contains(craft.getRecipeID()) || module.isDisabled(craft.getRecipeID())
                      || module.getCraftingJob().getJobRegistryEntry() != job.getJobRegistryEntry()
                      || first == null || !first.getToken().equals(craft.getRecipeID()) || recipe == null
                      || !ItemStack.matches(recipe.getPrimaryOutput(), craft.getStack()) || recipe.getIntermediate() != Blocks.AIR
                      || recipe.getCleanedInput().size() > 9 || recipe.getLootTable() != null || !recipe.getAlternateOutputs().isEmpty()
                      || !recipe.getCraftingToolsAndSecondaryOutputs().isEmpty() || recipe.getRequiredTool() != ModEquipmentTypes.none.get()) { return null; }
                final int amount = recipe.getCleanedInput().stream()
                  .filter(item -> ItemStack.isSameItemSameComponents(item.getItemStack(), wanted.getStack()))
                  .mapToInt(ItemStorage::getAmount).sum();
                if (amount <= 0 || (long) amount * craft.getCount() != input.getCount()
                      || (long) amount * craft.getMinCount() != input.getMinimumCount()
                      || wanted.getCount() > input.getCount() || wanted.getMinimumCount() > input.getMinimumCount()) { return null; }
                return new Bound((IRequest<? extends Stack>) leaf, (IRequest<? extends Stack>) cursor, parent, craft);
            }
            if (!(cursor.getRequester() instanceof BuildingRequestResolver)) { return null; }
            cursor = parent;
        }
        return null;
    }

    private static boolean at(final IRequest<?> request, final ServerLevel level, final BlockPos pos)
    {
        final var location = request.getRequester().getLocation();
        return location.getDimension().equals(level.dimension()) && location.getInDimensionLocation().equals(pos);
    }

    private static CompoundTag save(final IColony colony, final ServerLevel level, final BuildingSawmill mill,
      final AbstractEntityCitizen actor, final Bound bound)
    {
        final var data = new CompoundTag();
        final var factory = StandardFactoryController.getInstance();
        data.putInt("colony", colony.getID());
        data.putString("dimension", level.dimension().location().toString());
        data.putUUID("worker", actor.getCitizenData().getUUID());
        data.putLong("mill", mill.getID().asLong());
        data.put("leaf", factory.serializeTag(level.registryAccess(), bound.leaf().getId()));
        data.put("parent", factory.serializeTag(level.registryAccess(), bound.parent().getId()));
        data.put("recipe", factory.serializeTag(level.registryAccess(), bound.craft().getRecipeID()));
        data.put("wanted", bound.leaf().getRequest().getStack().save(level.registryAccess()));
        data.putInt("count", bound.leaf().getRequest().getCount());
        data.putInt("minimum", bound.leaf().getRequest().getMinimumCount());
        data.putInt("operations", bound.craft().getCount());
        data.putInt("minimumOperations", bound.craft().getMinCount());
        data.putString("claim", "workshop-request/" + bound.parent().getId().getIdentifier());
        data.putString("task", PREFIX + bound.leaf().getId().getIdentifier());
        return data;
    }

    private static IToken<?> token(final ServerLevel level, final CompoundTag data, final String key)
    {
        try { return StandardFactoryController.getInstance().deserializeTag(level.registryAccess(), data.getCompound(key)); }
        catch (final RuntimeException invalid) { return null; }
    }

    private static Bound current(final IColony colony, final ServerLevel level, final BuildingSawmill mill,
      final AbstractEntityCitizen actor, final CompoundTag data)
    {
        final var leaf = token(level, data, "leaf");
        final var bound = leaf == null ? null : bind(colony, level, mill, actor, leaf);
        return bound != null && bound.parent().getId().equals(token(level, data, "parent"))
          && bound.craft().getRecipeID().equals(token(level, data, "recipe"))
          && bound.craft().getCount() == data.getInt("operations") && bound.craft().getMinCount() == data.getInt("minimumOperations")
          && bound.leaf().getRequest().getCount() == data.getInt("count") && bound.leaf().getRequest().getMinimumCount() == data.getInt("minimum")
          && ItemStack.isSameItemSameComponents(bound.leaf().getRequest().getStack(), ItemStack.parseOptional(level.registryAccess(), data.getCompound("wanted")))
          ? bound : null;
    }

    /** Unknown/unloaded source stock is a hold, never zero. Reserve native requests, minimum stock, building bills and addon commitments. */
    private static Stock stock(final IColony colony, final ServerLevel level, final BuildingSawmill mill,
      final AbstractEntityCitizen actor, final Bound bound, final ItemStack carried)
    {
        final var racks = java.util.stream.Stream.concat(java.util.stream.Stream.of(mill.getID()), mill.getContainers().stream().sorted()).distinct().toList();
        if (racks.size() > MAX_RACKS || colony.getServerBuildingManager().getBuildings().size() > 128) { return null; }
        final var total = new HashMap<ItemStorage, Integer>();
        final var free = new HashMap<ItemStorage, Integer>();
        final var retained = new ArrayList<ItemStorage>();
        for (final var pos : racks)
        {
            if (!allowed(colony, level, pos) || !(level.getBlockEntity(pos) instanceof TileEntityRack tile)) { return null; }
            final var inventory = tile.getInventory();
            if (inventory.getSlots() > MAX_SLOTS) { return null; }
            for (int i = 0; i < inventory.getSlots(); i++) { countStock(mill, inventory.getStackInSlot(i), retained, total, free); }
        }
        countStock(mill, carried, retained, total, free);
        final var wanted = bound == null ? ItemStack.EMPTY : bound.ingredient().getRequest().getStack();
        final var bag = actor.getCitizenData().getInventory();
        for (int i = 0; i < bag.getSlots(); i++)
        {
            final var stack = bag.getStackInSlot(i);
            if (!wanted.isEmpty() && ItemStack.isSameItemSameComponents(stack, wanted)) { total.merge(ColonyEconomy.key(stack), stack.getCount(), Integer::sum); }
        }
        for (final var reserved : mill.reservedStacksExcluding(bound == null ? null : bound.ingredient()).entrySet())
        {
            final var key = ColonyEconomy.key(reserved.getKey().getItemStack());
            free.computeIfPresent(key, (item, count) -> Math.max(0, count - reserved.getValue()));
            total.computeIfPresent(key, (item, count) -> Math.max(0, count - reserved.getValue()));
        }
        for (final var building : colony.getServerBuildingManager().getBuildings().values())
        {
            if (!(building instanceof BuildingBuilder builder) || !builder.hasWorkOrder()) { continue; }
            if (!level.isLoaded(builder.getID()) || builder.getNeededResources().size() > 256) { return null; }
            for (final var line : builder.getNeededResources().values())
            {
                final int owed = Math.max(0, line.getAmount() - line.getAvailable() - line.getAmountInDelivery());
                free.computeIfPresent(ColonyEconomy.key(line.getItemStack()), (item, count) -> Math.max(0, count - owed));
            }
        }
        final var commitments = ColonyGrounds.get(level).constructionCommitments(colony.getID());
        if (commitments.size() > 128) { return null; }
        for (final var bill : commitments.values())
        {
            if (bill.size() > 256) { return null; }
            for (final var item : bill) { free.computeIfPresent(ColonyEconomy.key(item), (key, count) -> Math.max(0, count - item.getCount())); }
        }
        AddonRuntime.reserve(colony, free, null);
        return new Stock(total, free);
    }

    static Map<ItemStorage, Integer> constructionFree(final IColony colony, final ServerLevel level,
      final BuildingSawmill mill, final AbstractEntityCitizen actor)
    {
        final var stock = stock(colony, level, mill, actor, null, ItemStack.EMPTY);
        return stock == null ? Map.of() : Map.copyOf(stock.free());
    }

    private static void countStock(final BuildingSawmill mill, final ItemStack stack, final List<ItemStorage> retained,
      final Map<ItemStorage, Integer> total, final Map<ItemStorage, Integer> free)
    {
        if (stack.isEmpty()) { return; }
        final var key = ColonyEconomy.key(stack);
        total.merge(key, stack.getCount(), Integer::sum);
        free.merge(key, EntityAIWorkDeliveryman.workerRequiresItem(mill, stack, retained), Integer::sum);
    }

    private static boolean missing(final Bound bound, final Stock stock, final Map<ItemStorage, Integer> warehouse)
    {
        final var wanted = bound.ingredient().getRequest().getStack();
        final var key = ColonyEconomy.key(wanted);
        final long delivered = Math.max(bound.ingredient().getDeliveries().stream().filter(item -> ItemStack.isSameItemSameComponents(item, wanted))
          .mapToLong(ItemStack::getCount).sum(), bound.leaf().getDeliveries().stream().filter(item -> ItemStack.isSameItemSameComponents(item, wanted)).mapToLong(ItemStack::getCount).sum());
        // Deliveries can name the same rack stacks: never add the two observations together.
        return Math.max(stock.total().getOrDefault(key, 0), delivered) + warehouse.getOrDefault(key, 0) < bound.ingredient().getRequest().getCount();
    }

    private static CooperativeTasks.Lease lease(final IColony colony, final ServerLevel level, final AbstractEntityCitizen actor, final CompoundTag data)
    {
        final var ledger = CooperativeTasks.get(level).ledger(colony.getID());
        final String id = data.getString("task"), claim = data.getString("claim");
        if (!id.startsWith(PREFIX) || !claim.startsWith("workshop-request/")) { return null; }
        final long now = level.getGameTime(), duration = AutopilotConfig.get(colony, AutopilotConfig.COOP_REVIEW_TICKS) + 120L;
        final int cap = AutopilotConfig.get(colony, AutopilotConfig.COOP_MAX_PROJECTS), workers = AutopilotConfig.get(colony, AutopilotConfig.COOP_MAX_WORKERS);
        ledger.expire(now);
        final var parent = ledger.task(claim);
        if (!ledger.offer(id, "workshops/SAWMILL", 31, Set.of(id, claim), Set.of())) { return null; }
        final var worker = actor.getCitizenData().getUUID();
        if (parent != null && parent.state() == CooperativeTasks.State.ACTIVE)
        {
            if (!worker.equals(parent.worker())) { return null; }
            final var source = ledger.acquire(claim, worker, now, duration, cap, workers);
            return source == null ? null : ledger.exchange(source, id, Set.of(claim), now, duration, cap, workers);
        }
        return ledger.acquire(id, worker, now, duration, cap, workers);
    }

    private static boolean mayContinue(final IColony colony, final ServerLevel level, final BuildingSawmill mill, final AbstractEntityCitizen actor)
    {
        if (!eligible(colony, level, mill, actor)) { return false; }
        final var data = actor.getPersistentData().getCompound(TAG);
        if (data.getInt("colony") != colony.getID() || !data.getString("dimension").equals(level.dimension().location().toString())
              || !data.hasUUID("worker") || !data.getUUID("worker").equals(actor.getCitizenData().getUUID())
              || data.getLong("mill") != mill.getID().asLong()) { return false; }
        final var job = (JobSawmill) actor.getCitizenData().getJob();
        final var parent = token(level, data, "parent");
        // New work still needs its own assigned native parent. An already-paid
        // cancelled receipt may only return its original cargo: another waiting
        // parent cannot strand that cargo or take over the old receipt.
        if (!job.getAssignedTasksFromDataStore().isEmpty() && !job.getAssignedTasksFromDataStore().contains(parent))
        {
            final var original = parent == null ? null : colony.getRequestManager().getRequestForToken(parent);
            if (data.getBoolean("collect") || original != null && ColonyLogistics.isOpen(original.getState())) { return false; }
        }
        return lease(colony, level, actor, data) != null;
    }

    private static String advance(final IColony colony, final ServerLevel level, final BuildingSawmill mill,
      final AbstractEntityCitizen actor, final Map<ItemStorage, Integer> warehouse)
    {
        final var data = actor.getPersistentData().getCompound(TAG);
        final var bag = actor.getCitizenData().getInventory();
        final int pocket = data.getInt("slot");
        final var bound = current(colony, level, mill, actor, data);
        final var rack = BlockPos.of(data.getLong("rack"));
        if (pocket < 0 || pocket >= bag.getSlots()) { finish(colony, level, actor, data, false); return "Carpenter kept changed cargo"; }
        if (data.getBoolean("collect"))
        {
            if (bound == null || !bag.getStackInSlot(pocket).isEmpty()) { finish(colony, level, actor, data, false); return null; }
            final var source = inventory(colony, level, mill, rack);
            if (source == null || source.getSlots() > MAX_SLOTS) { return "Waiting for the original Sawmill rack"; }
            if (!WorkstationWalk.approach(level, actor, rack)) { return "Carpenter walking to collect its missing recipe ingredient"; }
            if (warehouse == null) { return "Carpenter checking stock before collecting wood"; }
            final var input = ItemStack.parseOptional(level.registryAccess(), data.getCompound("input"));
            final var stock = stock(colony, level, mill, actor, bound, ItemStack.EMPTY);
            if (stock == null) { return "Waiting for a complete Sawmill stock observation"; }
            if (!missing(bound, stock, warehouse) || stock.free().getOrDefault(ColonyEconomy.key(input), 0) <= 0)
            { finish(colony, level, actor, data, false); return null; }
            for (int i = 0; i < source.getSlots(); i++)
            {
                final var sample = source.extractItem(i, 1, true);
                if (!ItemStack.matches(input, sample) || !bag.insertItem(pocket, sample, true).isEmpty()) { continue; }
                final var paid = source.extractItem(i, 1, false);
                if (paid.isEmpty()) { return null; }
                bag.setStackInSlot(pocket, paid);
                data.put("held", paid.save(level.registryAccess()));
                data.putBoolean("collect", false);
                HutRecipeProcurement.stockChanged(colony);
                return "Carpenter collected paid wood for its existing native request";
            }
            finish(colony, level, actor, data, false);
            return null;
        }
        final var held = ItemStack.parseOptional(level.registryAccess(), data.getCompound("held"));
        if (held.isEmpty() || !ItemStack.matches(held, bag.getStackInSlot(pocket)))
        { finish(colony, level, actor, data, false); return "Carpenter kept changed cargo"; }
        if (bound == null) { data.putBoolean("return", true); }
        if (!data.getBoolean("return"))
        {
            final var station = BlockPos.of(data.getLong("workplace"));
            if (!allowed(colony, level, station) || !station.equals(mill.getID()))
            { data.putBoolean("return", true); }
            else
            {
                if (!WorkstationWalk.approach(level, actor, station)) { return "Carpenter carrying paid wood to its Sawmill work area"; }
                if (warehouse == null) { return "Carpenter checking stock before converting wood"; }
                final var stock = stock(colony, level, mill, actor, bound, held);
                if (stock == null) { return "Waiting for a complete Sawmill stock observation"; }
                if (missing(bound, stock, warehouse) && stock.free().getOrDefault(ColonyEconomy.key(held), 0) > 0)
                {
                    final var result = CitizenWoodConversion.carriedResult(level, held, bound.leaf().getRequest().getStack());
                    if (!result.isEmpty())
                    {
                        bag.setStackInSlot(pocket, result);
                        data.put("held", result.save(level.registryAccess()));
                        actor.swing(InteractionHand.MAIN_HAND);
                    }
                }
                data.putBoolean("return", true);
                return "Carpenter returning its paid recipe cargo";
            }
        }
        final var source = inventory(colony, level, mill, rack);
        if (source == null) { return "Carpenter holding paid cargo until its original rack is available"; }
        if (!WorkstationWalk.approach(level, actor, rack)) { return "Carpenter carrying its recipe cargo back to the Sawmill"; }
        final var rest = ItemHandlerHelper.insertItemStacked(source, held.copy(), false);
        bag.setStackInSlot(pocket, rest);
        HutRecipeProcurement.stockChanged(colony);
        if (!rest.isEmpty()) { data.put("held", rest.save(level.registryAccess())); return "Waiting for Sawmill rack space"; }
        finish(colony, level, actor, data, bound != null);
        return "Carpenter returned paid wood to its original native request";
    }

    private static void finish(final IColony colony, final ServerLevel level, final AbstractEntityCitizen actor,
      final CompoundTag data, final boolean notify)
    {
        // Stop our movement before native resolution can resume the original crafter's work.
        actor.getPersistentData().remove(TAG);
        actor.goalSelector.getAvailableGoals().stream().filter(goal -> goal.getGoal() instanceof CarryGoal)
          .forEach(net.minecraft.world.entity.ai.goal.WrappedGoal::stop);
        final var ledger = CooperativeTasks.get(level).ledger(colony.getID());
        final var lease = ledger.acquire(data.getString("task"), actor.getCitizenData().getUUID(), level.getGameTime(), 120,
          AutopilotConfig.get(colony, AutopilotConfig.COOP_MAX_PROJECTS), AutopilotConfig.get(colony, AutopilotConfig.COOP_MAX_WORKERS));
        final var parent = token(level, data, "parent");
        final var job = actor.getCitizenData().getJob();
        if (lease != null)
        {
            final var request = parent == null ? null : colony.getRequestManager().getRequestForToken(parent);
            if (request != null && ColonyLogistics.isOpen(request.getState()) && job instanceof JobSawmill sawyer
                  && (sawyer.getAssignedTasksFromDataStore().contains(parent) || sawyer.getTaskQueue().contains(parent)))
            {
                ledger.exchange(lease, data.getString("claim"), Set.of(data.getString("claim")), level.getGameTime(), 120,
                  AutopilotConfig.get(colony, AutopilotConfig.COOP_MAX_PROJECTS), AutopilotConfig.get(colony, AutopilotConfig.COOP_MAX_WORKERS));
            }
            ledger.release(lease);
        }
        ledger.cancel(data.getString("task"));
        ledger.forget(data.getString("task"));
        final var leaf = token(level, data, "leaf");
        if (notify && leaf != null) { colony.getRequestManager().onColonyUpdate(request -> request.getId().equals(leaf)); }
    }

    private static void activate(final AbstractEntityCitizen actor)
    {
        if (actor.goalSelector.getAvailableGoals().stream().noneMatch(goal -> goal.getGoal() instanceof CarryGoal))
        { actor.goalSelector.addGoal(0, new CarryGoal(actor)); }
    }

    private static final class CarryGoal extends Goal
    {
        private final AbstractEntityCitizen actor;
        CarryGoal(final AbstractEntityCitizen actor) { this.actor = actor; setFlags(EnumSet.of(Flag.MOVE)); }
        @Override public boolean canUse()
        {
            final var citizen = actor.getCitizenData();
            return carrying(actor) && actor.level() instanceof ServerLevel level && citizen != null
              && citizen.getWorkBuilding() instanceof BuildingSawmill mill && mayContinue(citizen.getColony(), level, mill, actor);
        }
        @Override public boolean requiresUpdateEveryTick() { return true; }
        @Override public void tick()
        {
            if (canUse())
            {
                final var citizen = actor.getCitizenData();
                advance(citizen.getColony(), (ServerLevel) actor.level(), (BuildingSawmill) citizen.getWorkBuilding(), actor, null);
            }
        }
        @Override public void stop() { actor.getNavigation().stop(); }
    }
}
