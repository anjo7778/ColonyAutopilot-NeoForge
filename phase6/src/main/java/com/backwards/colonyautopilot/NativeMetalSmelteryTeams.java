// GPL-3.0
package com.backwards.colonyautopilot;

import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.requestsystem.request.IRequest;
import com.minecolonies.api.colony.requestsystem.requestable.IDeliverable;
import com.minecolonies.api.colony.requestsystem.requestable.Stack;
import com.minecolonies.api.colony.requestsystem.requestable.StackList;
import com.minecolonies.api.colony.requestsystem.token.IToken;
import com.minecolonies.api.colony.requestsystem.token.StandardToken;
import com.minecolonies.core.colony.buildings.modules.BuildingModules;
import com.minecolonies.core.colony.buildings.modules.FurnaceUserModule;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingSmeltery;
import com.minecolonies.core.colony.jobs.JobSmelter;
import com.minecolonies.core.colony.requestsystem.management.IStandardRequestManager;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.SingleRecipeInput;
import net.minecraft.world.level.block.AbstractFurnaceBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.FurnaceBlockEntity;
import net.neoforged.neoforge.items.IItemHandlerModifiable;
import net.neoforged.neoforge.items.ItemHandlerHelper;

import java.util.HashSet;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Predicate;

/** An optional exact, physically paid vanilla furnace lane alongside native bulk smelting. */
public final class NativeMetalSmelteryTeams
{
    private static final int MAX_FURNACES = 12;
    private static final int MAX_BUILDINGS = 320;
    private static final int MAX_REQUESTS = 512;
    public static final int MAX_BATCH = 8;
    private static final String CREDIT_PREFIX = "metal-demand:";

    private NativeMetalSmelteryTeams() {}

    public enum Metal
    {
        IRON(Items.RAW_IRON, Items.IRON_INGOT),
        GOLD(Items.RAW_GOLD, Items.GOLD_INGOT),
        COPPER(Items.RAW_COPPER, Items.COPPER_INGOT);

        private final Item raw;
        private final Item ingot;

        Metal(final Item raw, final Item ingot)
        {
            this.raw = raw;
            this.ingot = ingot;
        }
    }

    public record Station(BlockPos furnace, UUID worker, Metal metal, int quantity)
    {
        public boolean paid() { return metal != null && quantity > 0; }
    }

    public interface SavedStation
    {
        Station colonyautopilot$metalStation();

        void colonyautopilot$metalStation(Station station);
    }

    private record Work(StandardToken request, Metal metal, int quantity, Item fuel, int fuelCount)
    {
        String credit() { return CREDIT_PREFIX + request.getIdentifier(); }
    }

    private record Demand(Metal metal, int quantity) {}
    private record Debit(int slot, ItemStack stack) {}

    static boolean hasRoom(final BuildingSmeltery hut)
    {
        if (!(hut.getColony().getWorld() instanceof ServerLevel level)) { return false; }
        final var module = hut.getModule(BuildingModules.FURNACE);
        if (module == null) { return false; }
        final var sites = validSites(hut, level, module);
        final var current = station(module);
        return sites.size() >= 2 && (current != null && sites.contains(current.furnace())
          || sites.stream().anyMatch(pos -> clean(level, pos)));
    }

    public static List<BlockPos> nativeFurnaces(final BuildingSmeltery hut, final ICitizenData citizen, final List<BlockPos> furnaces)
    {
        if (MetalSmelteryTeamStaffing.assistant(hut, citizen)) { return List.of(); }
        final var current = station(hut.getModule(BuildingModules.FURNACE));
        if (current == null) { return furnaces; }
        return furnaces.stream().filter(pos -> !pos.equals(current.furnace())).toList();
    }

    public static boolean nativeMayUse(final BuildingSmeltery hut, final ICitizenData citizen, final BlockPos furnace)
    {
        if (MetalSmelteryTeamStaffing.assistant(hut, citizen)) { return false; }
        final var current = station(hut.getModule(BuildingModules.FURNACE));
        return current == null || !current.furnace().equals(furnace);
    }

    /** Release an abandoned partition to normal native recovery, which keeps the physical items in place. */
    public static void reconcile(final BuildingSmeltery hut)
    {
        MetalSmelterySupplies.reconcile(hut);
        final var module = hut.getModule(BuildingModules.FURNACE);
        final var current = station(module);
        final var workers = hut.getModule(BuildingModules.SMELTER_WORK);
        if (current != null && (!current.paid() || workers.getAssignedCitizen().stream().skip(1)
              .noneMatch(worker -> current.worker().equals(worker.getUUID()))))
        {
            assign(hut, module, null);
        }
    }

    /** Navigation target for the real native worker. Pending paid items keep their own furnace after opt-out. */
    public static boolean hasPaidOutput(final BuildingSmeltery hut, final ICitizenData citizen)
    {
        if (!eligible(hut, citizen) || !(hut.getColony().getWorld() instanceof ServerLevel level)) { return false; }
        final var current = station(hut.getModule(BuildingModules.FURNACE));
        return current != null && current.paid() && current.worker().equals(citizen.getUUID())
          && liveSite(hut, level, current.furnace())
          && level.getBlockEntity(current.furnace()) instanceof FurnaceBlockEntity furnace
          && plain(furnace.getItem(2), current.metal().ingot) && furnace.getItem(2).getCount() >= current.quantity();
    }

    public static BlockPos worksite(final BuildingSmeltery hut, final ICitizenData citizen, final Predicate<ItemStack> nativeSmeltable)
    {
        if (!eligible(hut, citizen) || !(hut.getColony().getWorld() instanceof ServerLevel level)) { return null; }
        final var module = hut.getModule(BuildingModules.FURNACE);
        if (module == null) { return null; }
        final var current = station(module);
        if (current != null && current.paid())
        {
            return current.worker().equals(citizen.getUUID()) && module.getFurnaces().contains(current.furnace())
              && liveSite(hut, level, current.furnace()) ? current.furnace() : null;
        }
        if (MetalSmelteryTeamStaffing.workingLimit(hut, hut.getModule(BuildingModules.SMELTER_WORK)) < 2
              || !CooperationDirector.canSchedule(hut.getColony(), level))
        {
            return null;
        }
        final var sites = validSites(hut, level, module);
        if (sites.size() < 2) { return null; }
        final var vacant = sites.reversed().stream().filter(pos -> clean(level, pos)).findFirst().orElse(null);
        if (vacant == null) { return null; }
        if (MetalSmelterySupplies.awaiting(hut, citizen, level.getGameTime())) { return null; }
        final var ledger = CooperativeTasks.get(level).ledger(hut.getColony().getID());
        if (findWork(hut, citizen, module, level, ledger, nativeSmeltable, false) != null) { return vacant; }
        if (AutopilotConfig.get(hut.getColony(), AutopilotConfig.COOP_METAL_SMELTERY_AUTO_SUPPLY))
        {
            findWork(hut, citizen, module, level, ledger, nativeSmeltable, true);
        }
        return null;
    }

    static String supplyStatus(final BuildingSmeltery hut)
    {
        final var paid = station(hut.getModule(BuildingModules.FURNACE));
        if (paid != null && paid.paid())
        {
            return "Smeltery helper has " + paid.quantity() + " paid " + new ItemStack(paid.metal().ingot).getHoverName().getString()
              + " in the native furnace at " + paid.furnace().toShortString();
        }
        final var feed = MetalSmelterySupplies.feed(hut);
        if (feed != null && feed.retryDelay()) { return "Smeltery helper is waiting before retrying a returned native Courier delivery"; }
        return feed == null || feed.request() == null ? null : "Smeltery helper requested a native Courier delivery of " + feed.amount()
          + " × " + new ItemStack(feed.item()).getHoverName().getString();
    }

    public static boolean awaitingSupply(final BuildingSmeltery hut, final ICitizenData citizen)
    {
        final var feed = MetalSmelterySupplies.feed(hut);
        return feed != null && feed.request() != null && feed.worker().equals(citizen.getUUID())
          && hut.getColony().getWorld() instanceof ServerLevel level && level.getGameTime() < feed.until();
    }

    /** Runs at the physical furnace and returns whether the worker should go through the native inventory dump. */
    public static boolean advance(final BuildingSmeltery hut, final ICitizenData citizen, final BlockPos target,
      final Predicate<ItemStack> nativeSmeltable, final Consumer<FurnaceBlockEntity> nativeCollect)
    {
        if (!eligible(hut, citizen) || !(hut.getColony().getWorld() instanceof ServerLevel level)
              || citizen.getEntity().filter(entity -> entity.blockPosition().distSqr(target) <= 9).isEmpty())
        {
            return false;
        }
        final var module = hut.getModule(BuildingModules.FURNACE);
        final var current = station(module);
        if (module == null || current != null && (!current.furnace().equals(target) || !current.worker().equals(citizen.getUUID()))
              || !(level.getBlockEntity(target) instanceof FurnaceBlockEntity furnace))
        {
            return false;
        }
        final var sites = validSites(hut, level, module);
        if (!sites.contains(target)) { return false; }
        if (current != null && current.paid())
        {
            if (!furnace.getItem(0).isEmpty()) { return false; }
            final var output = furnace.getItem(2);
            if (output.isEmpty())
            {
                assign(hut, module, null);
                return false;
            }
            if (!plain(output, current.metal().ingot) || output.getCount() > current.quantity()) { return false; }
            if (!ItemHandlerHelper.insertItemStacked(citizen.getInventory(), output.copy(), true).isEmpty()) { return true; }
            final int before = output.getCount();
            nativeCollect.accept(furnace);
            final int after = furnace.getItem(2).getCount();
            if (after == 0) { assign(hut, module, null); }
            return after < before;
        }
        if (!clean(level, target) || sites.size() < 2
              || !CooperationDirector.canSchedule(hut.getColony(), level)
              || MetalSmelteryTeamStaffing.workingLimit(hut, hut.getModule(BuildingModules.SMELTER_WORK)) < 2)
        {
            return false;
        }
        final var colony = hut.getColony();
        final var ledger = CooperativeTasks.get(level).ledger(colony.getID());
        final Work work = findWork(hut, citizen, module, level, ledger, nativeSmeltable, false);
        if (work == null || !ledger.offer(work.credit(), work.credit(), 30, Set.of(work.credit()), Set.of()))
        {
            return false;
        }
        final var lease = ledger.acquire(work.credit(), citizen.getUUID(), level.getGameTime(), 20,
          AutopilotConfig.get(colony, AutopilotConfig.COOP_MAX_PROJECTS), AutopilotConfig.get(colony, AutopilotConfig.COOP_MAX_WORKERS));
        if (lease == null)
        {
            ledger.forget(work.credit());
            return false;
        }
        final var inventory = citizen.getInventory();
        final List<Debit> debits = new ArrayList<>();
        if (!take(inventory, work.metal().raw, work.quantity(), debits) || !take(inventory, work.fuel(), work.fuelCount(), debits))
        {
            debits.reversed().forEach(debit -> restore(inventory, debit.slot(), debit.stack()));
            ledger.release(lease);
            ledger.forget(work.credit());
            return false;
        }
        furnace.setItem(0, new ItemStack(work.metal().raw, work.quantity()));
        furnace.setItem(1, new ItemStack(work.fuel(), work.fuelCount()));
        furnace.setChanged();
        assign(hut, module, new Station(target, citizen.getUUID(), work.metal(), work.quantity()));
        if (MetalSmelterySupplies.feed(hut) instanceof MetalSmelterySupplies.Feed feed && feed.request() == null)
        {
            MetalSmelterySupplies.save(hut, null);
        }
        ledger.complete(lease, level.getGameTime(), true);
        return false;
    }

    private static boolean take(final IItemHandlerModifiable inventory, final Item item, final int count, final List<Debit> debits)
    {
        int remaining = count;
        for (int slot = 0; remaining > 0 && slot < inventory.getSlots(); slot++)
        {
            final var itemAtSlot = inventory.getStackInSlot(slot);
            if (!plain(itemAtSlot, item)) { continue; }
            final var extracted = inventory.extractItem(slot, Math.min(remaining, itemAtSlot.getCount()), false);
            if (!extracted.isEmpty()) { debits.add(new Debit(slot, extracted)); }
            if (!plain(extracted, item)) { return false; }
            remaining -= extracted.getCount();
        }
        return remaining == 0;
    }

    private static void restore(final IItemHandlerModifiable inventory, final int slot, final ItemStack taken)
    {
        if (!taken.isEmpty())
        {
            final var remainder = inventory.getStackInSlot(slot);
            inventory.setStackInSlot(slot, taken.copyWithCount(taken.getCount() + remainder.getCount()));
        }
    }

    private static Work findWork(final BuildingSmeltery hut, final ICitizenData citizen, final FurnaceUserModule furnace,
      final ServerLevel level, final CooperativeTasks.Ledger ledger, final Predicate<ItemStack> nativeSmeltable, final boolean requestInputs)
    {
        final var colony = hut.getColony();
        if (!(colony.getRequestManager() instanceof IStandardRequestManager manager)) { return null; }
        final var tokens = manager.getRequestIdentitiesDataStore().getIdentities().keySet();
        if (tokens.size() > MAX_REQUESTS) { return null; }
        TickBudget.spend(tokens.size());
        final var feed = MetalSmelterySupplies.feed(hut);
        if (feed != null)
        {
            final var demand = demand(hut, level, new StandardToken(feed.demand()));
            if (demand == null && feed.request() == null) { MetalSmelterySupplies.save(hut, null); }
        }
        final var candidate = MetalSmelterySupplies.feed(hut);
        final var held = candidate != null && !candidate.retryDelay() ? candidate : null;
        for (final var token : requestInputs ? List.copyOf(tokens) : tokens)
        {
            if (!(token instanceof StandardToken standard) || !(token.getIdentifier() instanceof UUID id)
                  || ledger.task(CREDIT_PREFIX + id) != null || held != null && !held.demand().equals(id)) { continue; }
            final Demand demand = demand(hut, level, token);
            if (demand == null || MetalSmelterySupplies.claimedElsewhere(hut, id, level.getGameTime())) { continue; }
            final var work = batch(hut, citizen, furnace, level, standard, demand, nativeSmeltable, requestInputs);
            if (work != null || requestInputs && MetalSmelterySupplies.feed(hut) instanceof MetalSmelterySupplies.Feed next
                  && next.request() != null) { return work; }
        }
        return null;
    }

    private static Demand demand(final BuildingSmeltery hut, final ServerLevel level, final IToken<?> token)
    {
        final var colony = hut.getColony();
        final var request = colony.getRequestManager().getRequestForToken(token);
        if (request == null || !ColonyLogistics.isOpen(request.getState()) || request.hasChildren() || !request.getDeliveries().isEmpty()
              || !(request.getRequest() instanceof IDeliverable deliverable))
        {
            return null;
        }
        final Metal metal = demandMetal(request);
        final int quantity = deliverable.getCount();
        if (metal == null || quantity <= 0 || quantity > MAX_BATCH || !deliverable.matches(new ItemStack(metal.ingot))) { return null; }
        final var location = request.getRequester().getLocation();
        if (location == null || !level.dimension().equals(location.getDimension())) { return null; }
        final var destination = location.getInDimensionLocation();
        return !destination.equals(hut.getID()) && level.isLoaded(destination)
          && colony.getServerBuildingManager().getBuilding(destination) != null ? new Demand(metal, quantity) : null;
    }

    private static Metal demandMetal(final IRequest<?> request)
    {
        final var stack = switch (request.getRequest())
        {
            case Stack exact -> exact.getStack();
            case StackList list when list.getStacks().size() == 1 -> list.getStacks().getFirst();
            default -> ItemStack.EMPTY;
        };
        for (final var metal : Metal.values())
        {
            if (plain(stack, metal.ingot)) { return metal; }
        }
        return null;
    }

    private static Work batch(final BuildingSmeltery hut, final ICitizenData citizen, final FurnaceUserModule furnace, final ServerLevel level,
      final StandardToken request, final Demand demand, final Predicate<ItemStack> nativeSmeltable, final boolean requestInputs)
    {
        final Metal metal = demand.metal();
        final int quantity = demand.quantity();
        final var raw = new ItemStack(metal.raw);
        final var recipe = level.getRecipeManager().getRecipeFor(RecipeType.SMELTING, new SingleRecipeInput(raw), level).orElse(null);
        if (recipe == null || !ItemStack.matches(recipe.value().getResultItem(level.registryAccess()), new ItemStack(metal.ingot))
              || !nativeSmeltable.test(raw))
        {
            return null;
        }
        final int missingRaw = Math.max(0, quantity - held(citizen, metal.raw));
        final UUID demandId = request.getIdentifier();
        for (final Item choice : List.of(Items.COAL, Items.CHARCOAL))
        {
            final var stack = new ItemStack(choice);
            if (!furnace.isAllowedFuel(stack)) { continue; }
            final int burn = stack.getBurnTime(RecipeType.SMELTING);
            if (burn <= 0) { continue; }
            final long needed = Math.ceilDiv((long) recipe.value().getCookingTime() * quantity, burn);
            if (needed <= 0 || needed > MAX_BATCH) { continue; }
            final int lacking = Math.max(0, (int) needed - held(citizen, choice));
            if (missingRaw == 0 && lacking == 0) { return new Work(request, metal, quantity, choice, (int) needed); }
            if (requestInputs && MetalSmelterySupplies.request(hut, citizen, level, demandId,
                  missingRaw > 0 ? metal.raw : choice, missingRaw > 0 ? missingRaw : lacking))
            {
                return null;
            }
        }
        return null;
    }

    public static boolean isCredit(final String task)
    {
        return task.startsWith(CREDIT_PREFIX);
    }

    public static boolean retainsCredit(final IColony colony, final String task)
    {
        try
        {
            final var token = new StandardToken(UUID.fromString(task.substring(CREDIT_PREFIX.length())));
            final var request = colony.getRequestManager().getRequestForToken(token);
            return request != null && ColonyLogistics.isOpen(request.getState());
        }
        catch (final IllegalArgumentException invalid)
        {
            return false;
        }
    }

    private static boolean eligible(final BuildingSmeltery hut, final ICitizenData citizen)
    {
        return citizen != null && citizen.getWorkBuilding() == hut && citizen.getJob() != null && citizen.getJob().getClass() == JobSmelter.class
          && MetalSmelteryTeamStaffing.assistant(hut, citizen) && !citizen.isPaused() && citizen.getSaturation() >= 6
          && citizen.getEntity().filter(entity -> entity.isAlive()).isPresent()
          && (citizen.getCitizenDiseaseHandler() == null || !citizen.getCitizenDiseaseHandler().isSick())
          && !WorkforceDirector.protectedEmployment(hut.getColony(), citizen);
    }

    static int held(final ICitizenData citizen, final Item item)
    {
        int count = 0;
        final var inventory = citizen.getInventory();
        for (int slot = 0; slot < inventory.getSlots(); slot++)
        {
            final var stack = inventory.getStackInSlot(slot);
            if (plain(stack, item)) { count += stack.getCount(); }
        }
        return count;
    }

    private static boolean plain(final ItemStack stack, final Item item)
    {
        return stack.is(item) && stack.getComponentsPatch().isEmpty();
    }

    private static Station station(final FurnaceUserModule module)
    {
        return module == null ? null : ((SavedStation) module).colonyautopilot$metalStation();
    }

    private static void assign(final BuildingSmeltery hut, final FurnaceUserModule module, final Station station)
    {
        ((SavedStation) module).colonyautopilot$metalStation(station);
        hut.markDirty();
    }

    private static boolean clean(final ServerLevel level, final BlockPos pos)
    {
        return level.getBlockEntity(pos) instanceof FurnaceBlockEntity furnace && !furnace.getBlockState().getValue(AbstractFurnaceBlock.LIT)
          && furnace.getItem(0).isEmpty() && furnace.getItem(1).isEmpty() && furnace.getItem(2).isEmpty();
    }

    private static boolean liveSite(final BuildingSmeltery hut, final ServerLevel level, final BlockPos pos)
    {
        return hut.getColony().getServerBuildingManager().getBuilding(hut.getID()) == hut && !hut.isDeconstructed() && level.isLoaded(hut.getID())
          && level.isLoaded(pos) && level.getBlockState(pos).is(Blocks.FURNACE)
          && IColonyManager.getInstance().getColonyByPosFromWorld(level, pos) == hut.getColony();
    }

    private static List<BlockPos> validSites(final BuildingSmeltery hut, final ServerLevel level, final FurnaceUserModule module)
    {
        final var registered = module.getFurnaces();
        final var colony = hut.getColony();
        final var buildings = colony.getServerBuildingManager().getBuildings().values();
        if (registered.size() > MAX_FURNACES || buildings.size() > MAX_BUILDINGS) { return List.of(); }
        final var foreign = new HashSet<BlockPos>();
        for (final var other : buildings)
        {
            final var furnaces = other == hut ? null : other.getModule(BuildingModules.FURNACE);
            if (furnaces == null) { continue; }
            final var positions = furnaces.getFurnaces();
            if (positions.size() > MAX_FURNACES * 4) { return List.of(); }
            foreign.addAll(positions);
        }
        final var corners = hut.getCorners();
        final var min = corners.getA();
        final var max = corners.getB();
        final var protections = ProtectedZones.footprintsFor(colony);
        return registered.stream().distinct().filter(pos -> liveSite(hut, level, pos) && !foreign.contains(pos)
          && pos.getX() >= min.getX() && pos.getX() <= max.getX() && pos.getY() >= min.getY() && pos.getY() <= max.getY()
          && pos.getZ() >= min.getZ() && pos.getZ() <= max.getZ()
          && protections.stream().noneMatch(box -> box.intersects(pos.getX(), pos.getZ(), pos.getX(), pos.getZ()))).sorted().toList();
    }
}
