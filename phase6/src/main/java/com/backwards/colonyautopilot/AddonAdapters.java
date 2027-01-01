// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import com.backwards.colonyautopilot.api.AddonApi.AdapterCapability;
import com.backwards.colonyautopilot.api.AddonApi.AdapterKind;
import com.backwards.colonyautopilot.api.AddonApi.AdapterRecipe;
import com.backwards.colonyautopilot.api.AddonApi.AdapterWork;
import com.backwards.colonyautopilot.api.AddonApi.Result;
import com.backwards.colonyautopilot.api.AddonApi.State;
import com.backwards.colonyautopilot.api.internal.AddonRegistry;
import com.minecolonies.api.colony.IColony;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.SingleRecipeInput;
import net.minecraft.world.item.crafting.SmeltingRecipe;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.items.IItemHandler;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;

/** Plans supported external machine jobs and observes physical evidence without writing to the machine inventories. */
final class AddonAdapters extends SavedData
{
    static final String NATIVE_KEY = "adapter";
    private static final String FILE = "colonyautopilot_adapter_work";
    private static final Factory<AddonAdapters> FACTORY = new Factory<>(AddonAdapters::new, AddonAdapters::load, null);
    private static final int MAX_PORT_SLOTS = 256;
    private static final int MAX_PORT_COUNT = MAX_PORT_SLOTS * 4_096;
    private static final int MAX_RUNS_PER_COLONY = 8;
    private static final int MAX_RUN_TICKS = 24_000;
    private static final int MAX_NATIVE_BUILDINGS = 512;
    private final Map<Identity, Baseline> running = new LinkedHashMap<>();

    record Identity(int colony, ResourceLocation id) {}
    record Input(int before, int required) {}
    record Baseline(BlockPos source, BlockPos destination, ResourceLocation item, ResourceLocation adapter, String contract,
                    int outputBefore, int outputRequired, Map<ResourceLocation, Input> inputs, long until)
    {
        Baseline { inputs = Map.copyOf(inputs); }

        boolean conflicts(final BlockPos start, final BlockPos end)
        {
            return source.equals(start) || source.equals(end) || destination.equals(start) || destination.equals(end);
        }

        boolean fulfilled(final Map<ResourceLocation, Integer> stock, final int output)
        {
            return output - outputBefore == outputRequired && inputs.entrySet().stream()
              .allMatch(entry -> stock.containsKey(entry.getKey())
                && entry.getValue().before() - stock.get(entry.getKey()) == entry.getValue().required());
        }

        boolean overdrawn(final Map<ResourceLocation, Integer> stock, final int output)
        {
            return output - outputBefore > outputRequired || inputs.entrySet().stream().anyMatch(row -> stock.containsKey(row.getKey())
              && row.getValue().before() - stock.get(row.getKey()) > row.getValue().required());
        }
    }

    private record Bill(ItemStack output, Map<ResourceLocation, Integer> inputs, String contract) {}
    private record Ports(IItemHandler source, IItemHandler destination) {}
    private record Plan(Baseline baseline, String refusal)
    {
        Plan(final String refusal) { this(null, refusal); }
    }

    static String hold(final IColony colony, final AddonOrders.Entry entry)
    {
        return plan(colony, entry).refusal();
    }

    static String start(final IColony colony, final AddonOrders.Entry entry)
    {
        final var plan = plan(colony, entry);
        if (plan.refusal() != null) { return null; }
        final var data = get((ServerLevel) colony.getWorld());
        final long now = colony.getWorld().getGameTime();
        data.running.entrySet().removeIf(row -> row.getKey().colony() == colony.getID() && row.getValue().until() <= now);
        data.running.put(identity(colony, entry), plan.baseline());
        data.setDirty();
        return NATIVE_KEY;
    }

    static boolean active(final IColony colony, final AddonOrders.Entry entry)
    {
        if (!(colony.getWorld() instanceof ServerLevel level)) { return false; }
        final var work = work(entry);
        final var baseline = baseline(level, colony, entry);
        final var descriptor = AddonRegistry.adapter(entry.key().owner(), work);
        if (baseline == null || baseline.until() <= level.getGameTime() || descriptor == null) { return false; }
        final var bill = bill(level, descriptor, work);
        final var ports = ports(colony, entry, work, descriptor);
        if (bill == null || !baseline.contract().equals(bill.contract()) || ports == null
              || work.kind() == AdapterKind.PRODUCTION && !AutopilotConfig.productionPlanning(colony)) { return false; }
        final var stock = read(ports.source(), bill.inputs().keySet());
        final int output = count(ports.destination(), bill.output().getItem());
        return output >= 0 && stock.size() == baseline.inputs().size() && !baseline.fulfilled(stock, output) && !baseline.overdrawn(stock, output);
    }

    static Result observe(final IColony colony, final AddonOrders.Entry entry)
    {
        if (!(colony.getWorld() instanceof ServerLevel level)) { return new Result(State.STARTED, "Adapter dimension is not loaded"); }
        final var baseline = baseline(level, colony, entry);
        if (baseline == null) { return new Result(State.FAILED, "The physical adapter record could not be recovered"); }
        if (baseline.until() <= level.getGameTime()) { return new Result(State.FAILED, "The physical adapter job expired"); }
        final var work = work(entry);
        if (!baseline.source().equals(work.source()) || !baseline.destination().equals(work.destination())
              || !baseline.item().equals(work.item()) || !baseline.adapter().equals(work.adapter()) || baseline.outputRequired() != work.count())
        {
            return new Result(State.FAILED, "The saved physical adapter contract changed");
        }
        final var descriptor = AddonRegistry.adapter(entry.key().owner(), work);
        final var bill = descriptor == null ? null : bill(level, descriptor, work);
        if (bill == null || !baseline.contract().equals(bill.contract()))
        {
            return new Result(State.FAILED, "The installed adapter recipe or contract changed");
        }
        final var ports = ports(colony, entry, work, descriptor);
        if (ports == null) { return new Result(State.STARTED, "Waiting for both allowed physical adapter ports"); }
        final var stock = read(ports.source(), bill.inputs().keySet());
        final int currentOutput = count(ports.destination(), bill.output().getItem());
        if (currentOutput < 0 || stock.size() != baseline.inputs().size())
        {
            return new Result(State.STARTED, "Waiting for a verifiable physical inventory snapshot");
        }
        final int arrived = Math.min(work.count(), Math.max(0, currentOutput - baseline.outputBefore()));
        if (baseline.overdrawn(stock, currentOutput))
        {
            return new Result(State.FAILED, "Physical adapter inventory changed outside its approved quantity");
        }
        return baseline.fulfilled(stock, currentOutput) ? new Result(State.COMPLETED, "Verified physical adapter inputs and output",
          Map.of("requested", (long) work.count(), "arrived", (long) arrived)) : new Result(State.STARTED,
          "Physical adapter verified " + arrived + "/" + work.count() + " output · awaiting the complete physical receipt",
          Map.of("arrived", (long) arrived, "estimatedTicks", (long) descriptor.estimatedTicks()));
    }

    static void release(final IColony colony, final AddonOrders.Entry entry)
    {
        if (colony.getWorld() instanceof ServerLevel level)
        {
            final var data = find(level);
            if (data != null && data.running.remove(identity(colony, entry)) != null) { data.setDirty(); }
        }
    }

    static void forget(final IColony colony)
    {
        if (colony.getWorld() instanceof ServerLevel level)
        {
            final var data = find(level);
            if (data != null && data.running.keySet().removeIf(key -> key.colony() == colony.getID())) { data.setDirty(); }
        }
    }

    private static Plan plan(final IColony colony, final AddonOrders.Entry entry)
    {
        if (!(colony.getWorld() instanceof ServerLevel level)) { return new Plan("Adapter dimension is not loaded"); }
        final var work = work(entry);
        final var descriptor = AddonRegistry.adapter(entry.key().owner(), work);
        if (descriptor == null) { return new Plan("No registered physical adapter for this operation"); }
        if (work.kind() == AdapterKind.PRODUCTION && !AutopilotConfig.productionPlanning(colony))
        {
            return new Plan("Enable the colony's production planning for external machine work");
        }
        final var data = find(level);
        final long now = level.getGameTime();
        if (data != null)
        {
            int waiting = 0;
            for (final var row : data.running.entrySet())
            {
                if (row.getKey().colony() != colony.getID() || row.getValue().until() <= now) { continue; }
                if (row.getValue().conflicts(work.source(), work.destination()))
                {
                    return new Plan("Another active adapter job owns a source or destination port");
                }
                if (++waiting >= MAX_RUNS_PER_COLONY) { return new Plan("The colony's physical adapter job limit is reached"); }
            }
        }
        final var ports = ports(colony, entry, work, descriptor);
        if (ports == null) { return new Plan("Both registered ports must be distinct, loaded, claimed and unprotected in the requested region"); }
        final var bill = bill(level, descriptor, work);
        if (bill == null) { return new Plan("The installed recipe, exact item output, fuel or batch size is incompatible"); }
        final var stock = read(ports.source(), bill.inputs().keySet());
        final Map<ResourceLocation, Input> reserved = new LinkedHashMap<>();
        for (final var input : bill.inputs().entrySet())
        {
            final int available = stock.getOrDefault(input.getKey(), -1);
            if (available < input.getValue()) { return new Plan("Physical adapter source lacks uncommitted " + input.getKey()); }
            reserved.put(input.getKey(), new Input(available, input.getValue()));
        }
        final int current = count(ports.destination(), bill.output().getItem());
        if (current < 0 || !fits(ports.destination(), bill.output(), work.count()))
        {
            return new Plan("Physical adapter destination lacks verified capacity for the requested output");
        }
        return new Plan(new Baseline(work.source(), work.destination(), work.item(), work.adapter(), bill.contract(), current, work.count(),
          reserved, now + MAX_RUN_TICKS), null);
    }

    private static AdapterWork work(final AddonOrders.Entry entry)
    {
        return (AdapterWork) AddonRuntime.unwrap(entry.request().objective());
    }

    private static Ports ports(final IColony colony, final AddonOrders.Entry entry, final AdapterWork work, final AdapterCapability descriptor)
    {
        final var level = (ServerLevel) colony.getWorld();
        if (!permittedPort(colony, entry, work.source()) || !permittedPort(colony, entry, work.destination())
              || !standalonePorts(colony, work.source(), work.destination())
              || !BuiltInRegistries.BLOCK.getKey(level.getBlockState(work.source()).getBlock()).equals(descriptor.sourceBlock())
              || !BuiltInRegistries.BLOCK.getKey(level.getBlockState(work.destination()).getBlock()).equals(descriptor.destinationBlock()))
        {
            return null;
        }
        final var source = level.getCapability(Capabilities.ItemHandler.BLOCK, work.source(), descriptor.sourceFace());
        final var destination = level.getCapability(Capabilities.ItemHandler.BLOCK, work.destination(), descriptor.destinationFace());
        return source == null || source == destination || destination == null ? null : new Ports(source, destination);
    }

    private static boolean standalonePorts(final IColony colony, final BlockPos source, final BlockPos destination)
    {
        final var buildings = colony.getServerBuildingManager().getBuildings();
        return buildings.size() <= MAX_NATIVE_BUILDINGS && !buildings.containsKey(source) && !buildings.containsKey(destination)
          && buildings.values().stream().noneMatch(hut -> hut.getContainers().contains(source) || hut.getContainers().contains(destination));
    }

    private static boolean permittedPort(final IColony colony, final AddonOrders.Entry entry, final BlockPos pos)
    {
        return AddonRuntime.inside(entry.request().region(), pos) && DistrictPlanning.claimedAnchor(colony, (ServerLevel) colony.getWorld(), pos)
          && !DashboardSiteSettings.protectedBuilding(colony, pos) && ProtectedZones.footprintsFor(colony).stream()
          .noneMatch(zone -> zone.intersects(pos.getX(), pos.getZ(), pos.getX(), pos.getZ()));
    }

    private static Bill bill(final ServerLevel level, final AdapterCapability descriptor, final AdapterWork work)
    {
        final Item item = registeredItem(work.item());
        if (item == Items.AIR) { return null; }
        if (work.kind() == AdapterKind.TRANSPORT)
        {
            return new Bill(new ItemStack(item), Map.of(work.item(), work.count()), fingerprint(descriptor, null, Map.of()));
        }
        final AdapterRecipe spec = descriptor.recipe();
        final var holder = level.getRecipeManager().byKey(spec.recipe()).orElse(null);
        if (holder == null || holder.value().isSpecial()) { return null; }
        final var grid = new ArrayList<ItemStack>(spec.cells().size());
        final Map<ResourceLocation, Integer> inputs = new LinkedHashMap<>();
        for (final var cell : spec.cells())
        {
            if (cell.item() == null) { grid.add(ItemStack.EMPTY); continue; }
            final var material = registeredItem(cell.item());
            if (material == Items.AIR) { return null; }
            grid.add(new ItemStack(material));
            inputs.merge(cell.item(), 1, Integer::sum);
        }

        final ItemStack output;
        int fuelTicks = 0;
        if (holder.value() instanceof CraftingRecipe crafting && spec.fuel() == null)
        {
            final var selected = CraftingInput.of(spec.width(), spec.height(), grid);
            if (!crafting.matches(selected, level) || crafting.getRemainingItems(selected).stream().anyMatch(stack -> !stack.isEmpty())) { return null; }
            output = crafting.assemble(selected, level.registryAccess());
        }
        else if (holder.value() instanceof SmeltingRecipe smelting && grid.size() == 1 && spec.fuel() != null)
        {
            final var selected = new SingleRecipeInput(grid.getFirst());
            if (!smelting.matches(selected, level)) { return null; }
            output = smelting.assemble(selected, level.registryAccess());
            fuelTicks = smelting.getCookingTime();
        }
        else { return null; }
        if (output.isEmpty() || !ItemStack.isSameItemSameComponents(new ItemStack(item), output) || work.count() % output.getCount() != 0)
        {
            return null;
        }
        final int batches = work.count() / output.getCount();
        inputs.replaceAll((id, perBatch) -> perBatch * batches);
        if (fuelTicks > 0)
        {
            final var fuel = new ItemStack(registeredItem(spec.fuel()));
            final int burnTime = fuel.getBurnTime(RecipeType.SMELTING);
            if (burnTime <= 0 || fuel.hasCraftingRemainingItem()) { return null; }
            final long count = ((long) fuelTicks * batches + burnTime - 1L) / burnTime;
            if (count <= 0 || count > MAX_PORT_COUNT) { return null; }
            inputs.merge(spec.fuel(), (int) count, Integer::sum);
        }
        return new Bill(output, inputs, fingerprint(descriptor, output, inputs));
    }

    private static Item registeredItem(final ResourceLocation id)
    {
        return BuiltInRegistries.ITEM.getOptional(id).orElse(Items.AIR);
    }

    private static String fingerprint(final AdapterCapability descriptor, final ItemStack output, final Map<ResourceLocation, Integer> inputs)
    {
        final String contract = descriptor.id() + "|" + descriptor.kind() + "|" + descriptor.sourceBlock() + "|" + descriptor.sourceFace()
          + "|" + descriptor.destinationBlock() + "|" + descriptor.destinationFace() + "|" + descriptor.recipe() + "|" + output + "|" + inputs;
        return java.util.UUID.nameUUIDFromBytes(contract.getBytes(java.nio.charset.StandardCharsets.UTF_8)).toString();
    }

    private static Map<ResourceLocation, Integer> read(final IItemHandler inventory, final java.util.Set<ResourceLocation> relevant)
    {
        final Map<ResourceLocation, Integer> stock = new LinkedHashMap<>();
        if (!bounded(inventory)) { return stock; }
        relevant.forEach(id -> stock.put(id, 0));
        for (int slot = 0, slots = inventory.getSlots(); slot < slots; slot++)
        {
            final ItemStack stack = inventory.getStackInSlot(slot);
            if (!stack.isEmpty() && ItemStack.isSameItemSameComponents(new ItemStack(stack.getItem()), stack))
            {
                stock.computeIfPresent(BuiltInRegistries.ITEM.getKey(stack.getItem()), (id, previous) -> sum(previous, stack.getCount()));
            }
        }
        stock.values().removeIf(value -> value < 0);
        return stock;
    }

    private static int count(final IItemHandler inventory, final Item item)
    {
        return read(inventory, java.util.Set.of(BuiltInRegistries.ITEM.getKey(item))).getOrDefault(BuiltInRegistries.ITEM.getKey(item), -1);
    }

    private static int sum(final int previous, final int count)
    {
        return previous < 0 || count < 0 || count > MAX_PORT_COUNT - previous ? -1 : previous + count;
    }

    static boolean fits(final IItemHandler inventory, final ItemStack output, final int count)
    {
        if (!bounded(inventory)) { return false; }
        int left = count;
        for (int slot = 0, slots = inventory.getSlots(); left > 0 && slot < slots; slot++)
        {
            final int sample = Math.min(left, output.getMaxStackSize());
            final ItemStack leftover = inventory.insertItem(slot, output.copyWithCount(sample), true);
            if (leftover != null && (leftover.isEmpty() || ItemStack.isSameItemSameComponents(output, leftover)))
            {
                left -= Math.max(0, sample - leftover.getCount());
            }
        }
        return left == 0;
    }

    private static boolean bounded(final IItemHandler handler)
    {
        final int slots = handler.getSlots();
        return slots > 0 && slots <= MAX_PORT_SLOTS;
    }

    private static Identity identity(final IColony colony, final AddonOrders.Entry entry)
    {
        return new Identity(colony.getID(), entry.key().id());
    }

    private static AddonAdapters get(final ServerLevel level) { return level.getDataStorage().computeIfAbsent(FACTORY, FILE); }
    private static AddonAdapters find(final ServerLevel level) { return level.getDataStorage().get(FACTORY, FILE); }

    private static Baseline baseline(final ServerLevel level, final IColony colony, final AddonOrders.Entry entry)
    {
        final var data = find(level);
        return data == null ? null : data.running.get(identity(colony, entry));
    }

    @Override
    public CompoundTag save(final CompoundTag root, final HolderLookup.Provider registries)
    {
        root.putInt("format", 1);
        final var work = new ListTag();
        running.forEach((key, value) -> {
            final var tag = new CompoundTag();
            tag.putInt("colony", key.colony());
            tag.putString("id", key.id().toString());
            tag.putLong("source", value.source().asLong());
            tag.putLong("dest", value.destination().asLong());
            tag.putString("item", value.item().toString());
            tag.putString("adapter", value.adapter().toString());
            tag.putString("contract", value.contract());
            tag.putInt("before", value.outputBefore());
            tag.putInt("required", value.outputRequired());
            tag.putLong("until", value.until());
            final var inputs = new ListTag();
            value.inputs().forEach((item, evidence) -> {
                final var row = new CompoundTag();
                row.putString("item", item.toString());
                row.putInt("before", evidence.before());
                row.putInt("required", evidence.required());
                inputs.add(row);
            });
            tag.put("inputs", inputs);
            work.add(tag);
        });
        root.put("jobs", work);
        return root;
    }

    static AddonAdapters load(final CompoundTag root, final HolderLookup.Provider registries)
    {
        final var data = new AddonAdapters();
        if (root.getInt("format") != 1) { return data; }
        final Map<Integer, Integer> byColony = new LinkedHashMap<>();
        for (final Tag raw : root.getList("jobs", Tag.TAG_COMPOUND))
        {
            final var tag = (CompoundTag) raw;
            final int colony = tag.getInt("colony");
            final var id = ResourceLocation.tryParse(tag.getString("id"));
            final var item = ResourceLocation.tryParse(tag.getString("item"));
            final var adapter = ResourceLocation.tryParse(tag.getString("adapter"));
            final var source = BlockPos.of(tag.getLong("source"));
            final var dest = BlockPos.of(tag.getLong("dest"));
            final String contract = tag.getString("contract");
            final int required = tag.getInt("required");
            final int before = tag.getInt("before");
            final long until = tag.getLong("until");
            if (colony <= 0 || byColony.getOrDefault(colony, 0) >= MAX_RUNS_PER_COLONY || id == null || item == null || adapter == null
                  || !id.getNamespace().equals(adapter.getNamespace()) || contract.length() != 36 || before < 0 || before > MAX_PORT_COUNT
                  || required < 1 || required > com.backwards.colonyautopilot.api.AddonApi.MAX_STACKED_ITEMS || source.equals(dest) || until <= 0
                  || !tag.contains("source", Tag.TAG_LONG) || !tag.contains("dest", Tag.TAG_LONG)) { continue; }
            final Map<ResourceLocation, Input> inputs = new LinkedHashMap<>();
            final var rows = tag.getList("inputs", Tag.TAG_COMPOUND);
            if (rows.isEmpty() || rows.size() > 10) { continue; }
            for (final Tag input : rows)
            {
                final var row = (CompoundTag) input;
                final var inputId = ResourceLocation.tryParse(row.getString("item"));
                final int units = row.getInt("required");
                final int quantity = row.getInt("before");
                if (inputId != null && units > 0 && quantity >= units && quantity <= MAX_PORT_COUNT)
                {
                    inputs.putIfAbsent(inputId, new Input(quantity, units));
                }
            }
            if (inputs.size() != rows.size()) { continue; }
            if (data.running.putIfAbsent(new Identity(colony, id), new Baseline(source, dest, item, adapter, contract, before, required, inputs, until)) == null)
            {
                byColony.merge(colony, 1, Integer::sum);
            }
        }
        return data;
    }
}
