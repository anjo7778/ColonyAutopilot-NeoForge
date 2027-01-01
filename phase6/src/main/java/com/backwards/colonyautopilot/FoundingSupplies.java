// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import com.minecolonies.api.blocks.AbstractBlockHut;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.requestsystem.requestable.Tool;
import com.minecolonies.api.colony.workorders.WorkOrderType;
import com.minecolonies.api.equipment.ModEquipmentTypes;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingBuilder;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingTownHall;
import com.minecolonies.core.colony.jobs.JobBuilder;
import com.minecolonies.core.colony.workorders.WorkOrderBuilding;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.neoforge.items.IItemHandler;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

/** A single optional issue into the active native Builder's own inventory, before Warehouse service. */
final class FoundingSupplies
{
    private static final int MAX_MATERIALS = 2048;
    private static final int MAX_RESOURCE_LINES = 512;
    private static final int MAX_FOOTPRINT_SPAN = 128;
    private static final int PENDING = -1;

    private record Entry(long site, int order, String pack, String path, String rotation, int committed)
    {
        static Entry from(final WorkOrderBuilding order)
        {
            return new Entry(order.getLocation().asLong(), order.getID(), order.getStructurePack(), order.getStructurePath(),
              order.getRotationMirror().name(), PENDING);
        }

        boolean matches(final WorkOrderBuilding candidate)
        {
            return candidate.getID() == order && candidate.getLocation().asLong() == site && nativeFirstBuild(candidate)
              && pack.equals(candidate.getStructurePack()) && path.equals(candidate.getStructurePath())
              && rotation.equals(candidate.getRotationMirror().name());
        }

        Entry commit(final int amount)
        {
            return new Entry(site, order, pack, path, rotation, amount);
        }
    }

    private record Read(Entry entry, boolean unreadable) {}
    private record Insert(int slot, ItemStack stack) {}

    // The cache is server-thread only. It is scoped to the actual level instance, including disposable worlds.
    private static final Map<ServerLevel, Map<Integer, Read>> BY_LEVEL = new WeakHashMap<>();
    private static final Read UNUSED = new Read(null, false);
    private static final Read UNREADABLE = new Read(null, true);

    private FoundingSupplies() {}

    private static boolean enabled(final IColony colony)
    {
        return AutopilotConfig.live(colony, AutopilotConfig.ASSIST_FOUNDING_SUPPLIES) && AutopilotConfig.realisticProgression(colony)
          && GovernorSettings.permits(colony, StrategicPolicy.Category.UPGRADES)
          && GovernorSettings.permits(colony, StrategicPolicy.Category.SPENDING);
    }

    static boolean canEnroll(final IColony colony, final IBuilding target)
    {
        return target instanceof BuildingBuilder hut && colony.getWorld() instanceof ServerLevel level && enabled(colony)
          && colony.getWorkManager().getWorkOrders().isEmpty() && foundingWorker(colony, level, hut) != null
          && ColonyStylePolicy.availablePack(hut.getStructurePack()) != null && entry(level, colony) == UNUSED;
    }

    static void enroll(final IColony colony, final WorkOrderBuilding order)
    {
        if (colony.getWorld() instanceof ServerLevel level && order.getID() > 0 && nativeFirstBuild(order)
              && colony.getWorkManager().getWorkOrder(order.getID()) == order && entry(level, colony) == UNUSED)
        {
            persist(level, colony, Entry.from(order));
        }
    }

    static boolean holdsLegacy(final BuildingBuilder hut)
    {
        if (hut.getBuildingLevel() != 0 || !(hut.getColony().getWorld() instanceof ServerLevel level)
              || !(hut.getWorkOrder() instanceof WorkOrderBuilding order) || !nativeFirstBuild(order) || !order.getLocation().equals(hut.getID()))
        {
            return false;
        }
        final var marker = entry(level, hut.getColony());
        return marker.unreadable() || marker.entry() != null && marker.entry().matches(order);
    }

    private static boolean nativeFirstBuild(final WorkOrderBuilding order)
    {
        return order.getClass() == WorkOrderBuilding.class && order.getWorkOrderType() == WorkOrderType.BUILD
          && order.getCurrentLevel() == 0 && order.getTargetLevel() == 1;
    }

    private static ICitizenData foundingWorker(final IColony colony, final ServerLevel level, final BuildingBuilder hut)
    {
        if (hut.getClass() != BuildingBuilder.class || hut.getColony() != colony || hut.getBuildingLevel() != 0 || hut.isDeconstructed()
              || !level.isLoaded(hut.getID()) || hut.getTileEntity() == null || hut.getAllAssignedCitizen().size() != 1
              || colony.getServerBuildingManager().getBuilding(hut.getID()) != hut
              || DashboardSiteSettings.protectedBuilding(colony, hut.getID()))
        {
            return null;
        }
        for (final IBuilding other : colony.getServerBuildingManager().getBuildings().values())
        {
            if (other != hut && (other instanceof BuildingBuilder
                  || other.getBuildingLevel() > 0 && !(other instanceof BuildingTownHall && other.getBuildingLevel() <= 1)))
            {
                return null;
            }
        }
        final var worker = hut.getAllAssignedCitizen().iterator().next();
        return worker.getWorkBuilding() == hut && worker.getJob() instanceof JobBuilder && SpecialistReadiness.activeWorker(level, worker)
          ? worker : null;
    }

    static void review(final IColony colony)
    {
        if (!(colony.getWorld() instanceof ServerLevel level) || !enabled(colony))
        {
            return;
        }
        final var grant = entry(level, colony).entry();
        if (grant == null || grant.committed() != PENDING
              || !(colony.getWorkManager().getWorkOrder(grant.order()) instanceof WorkOrderBuilding order) || !grant.matches(order)
              || !order.getLocation().equals(order.getClaimedBy()) || order.getBlueprint() == null || !order.isRequested()
              || !(colony.getServerBuildingManager().getBuilding(order.getLocation()) instanceof BuildingBuilder hut)
              || hut.getWorkOrder() != order || ColonyStylePolicy.availablePack(order.getStructurePack()) == null
              || !order.getStructurePack().equals(hut.getStructurePack()) || !allowedSite(colony, order)
              || !ColonyPlanning.unlocked(colony, hut.getBuildingType().getBuildingBlock(), 1))
        {
            return;
        }
        final var worker = foundingWorker(colony, level, hut);
        if (worker == null || worker.getInventory() == null)
        {
            return;
        }
        final var resources = hut.getNeededResources();
        if (resources.isEmpty() || resources.size() > MAX_RESOURCE_LINES)
        {
            return;
        }

        final IItemHandler inventory = worker.getInventory();
        final IItemHandler racks = hut.getItemHandlerCap();
        final Map<Item, List<ItemStack>> onHand = MaterialTrickle.onHand(hut);
        final List<Insert> insertions = new ArrayList<>();
        final Set<Integer> reserved = new HashSet<>();
        addTool(inventory, racks, new Tool(ModEquipmentTypes.axe.get(), 0, hut.getMaxEquipmentLevel()), Items.WOODEN_AXE, reserved, insertions);
        addTool(inventory, racks, new Tool(ModEquipmentTypes.pickaxe.get(), 0, hut.getMaxEquipmentLevel()), Items.WOODEN_PICKAXE, reserved, insertions);
        addTool(inventory, racks, new Tool(ModEquipmentTypes.shovel.get(), 0, hut.getMaxEquipmentLevel()), Items.WOODEN_SHOVEL, reserved, insertions);
        int remaining = MAX_MATERIALS;
        for (final var line : resources.entrySet().stream().sorted(Map.Entry.comparingByKey()).toList())
        {
            final var resource = line.getValue();
            final ItemStack wanted = resource.getItemStack();
            if (!allowedMaterial(wanted))
            {
                continue;
            }
            final int held = onHand.getOrDefault(wanted.getItem(), List.of()).stream()
              .filter(stack -> ItemStack.isSameItemSameComponents(stack, wanted)).mapToInt(ItemStack::getCount).sum();
            final int shortage = Math.max(0, resource.getAmount() - Math.max(held, resource.getAmountInDelivery()));
            remaining -= planInsert(inventory, wanted, Math.min(remaining, shortage), reserved, insertions);
            if (remaining == 0)
            {
                break;
            }
        }

        final int committed = insertions.stream().mapToInt(insertion -> insertion.stack().getCount()).sum();
        if (committed == 0 || !persist(level, colony, grant.commit(committed)))
        {
            return;
        }
        int delivered = 0;
        for (final Insert insertion : insertions)
        {
            delivered += insertion.stack().getCount() - inventory.insertItem(insertion.slot(), insertion.stack(), false).getCount();
        }
        ColonyAutopilot.LOGGER.info("[{}] Finite founding supplies issued {}/{} approved units to the native Builder for order #{}",
          colony.getName(), delivered, committed, order.getID());
    }

    private static boolean allowedSite(final IColony colony, final WorkOrderBuilding order)
    {
        final var box = order.getBoundingBox();
        final int minX = Mth.floor(box.minX);
        final int minZ = Mth.floor(box.minZ);
        final int maxX = Mth.floor(box.maxX);
        final int maxZ = Mth.floor(box.maxZ);
        if (maxX - minX > MAX_FOOTPRINT_SPAN || maxZ - minZ > MAX_FOOTPRINT_SPAN || !box.contains(order.getLocation().getCenter())
              || ProtectedZones.footprintsFor(colony).stream().anyMatch(zone -> zone.intersects(minX, minZ, maxX, maxZ)))
        {
            return false;
        }
        for (int x = minX >> 4; x <= maxX >> 4; x++)
        {
            for (int z = minZ >> 4; z <= maxZ >> 4; z++)
            {
                final var claim = IColonyManager.getInstance().getClaimData(colony.getDimension(), new ChunkPos(x, z));
                if (claim == null || claim.getOwningColony() != colony.getID())
                {
                    return false;
                }
            }
        }
        return true;
    }

    private static boolean allowedMaterial(final ItemStack stack)
    {
        return stack.getItem() instanceof BlockItem block && !(block.getBlock() instanceof AbstractBlockHut)
          && !Treasury.isCurrency(stack) && !Treasury.holdsItems(stack) && !Treasury.neverConjured(stack)
          && !stack.has(DataComponents.BLOCK_ENTITY_DATA) && !stack.has(DataComponents.ENTITY_DATA);
    }

    private static void addTool(final IItemHandler inventory, final IItemHandler racks, final Tool request, final Item item,
      final Set<Integer> reserved, final List<Insert> insertions)
    {
        final ItemStack stack = new ItemStack(item);
        if (request.matches(stack) && !hasTool(inventory, request) && !hasTool(racks, request))
        {
            planInsert(inventory, stack, 1, reserved, insertions);
        }
    }

    private static boolean hasTool(final IItemHandler inventory, final Tool request)
    {
        if (inventory != null)
        {
            for (int slot = 0; slot < inventory.getSlots(); slot++)
            {
                if (request.matches(inventory.getStackInSlot(slot)))
                {
                    return true;
                }
            }
        }
        return false;
    }

    private static int planInsert(final IItemHandler inventory, final ItemStack stack, final int amount, final Set<Integer> reserved,
      final List<Insert> insertions)
    {
        int remaining = amount;
        for (int slot = 0; slot < inventory.getSlots() && remaining > 0; slot++)
        {
            if (reserved.contains(slot))
            {
                continue;
            }
            final var planned = stack.copyWithCount(Math.min(stack.getMaxStackSize(), remaining));
            final int inserted = planned.getCount() - inventory.insertItem(slot, planned, true).getCount();
            if (inserted > 0)
            {
                reserved.add(slot);
                insertions.add(new Insert(slot, planned.copyWithCount(inserted)));
                remaining -= inserted;
            }
        }
        return amount - remaining;
    }

    static List<String> status(final IColony colony)
    {
        if (!(colony.getWorld() instanceof ServerLevel level) || AutopilotConfig.survivalMode())
        {
            return List.of();
        }
        if (!AutopilotConfig.get(colony, AutopilotConfig.ASSIST_FOUNDING_SUPPLIES))
        {
            return List.of();
        }
        final Read marker = entry(level, colony);
        if (marker.unreadable())
        {
            return List.of("Founding supplies are waiting for readable, writable entitlement data");
        }
        if (marker == UNUSED)
        {
            return List.of("Founding supplies are available for an eligible first Builder's Hut order filed by Autopilot");
        }
        final Entry grant = marker.entry();
        if (grant.committed() != PENDING)
        {
            return List.of("Founding supplies spent the colony's one-time entitlement on Builder order #" + grant.order()
              + " (" + grant.committed() + " units committed)");
        }
        if (!(colony.getWorkManager().getWorkOrder(grant.order()) instanceof WorkOrderBuilding order) || !grant.matches(order))
        {
            return List.of("Founding supplies were reserved for Builder order #" + grant.order() + ", which is no longer active");
        }
        return List.of("Founding supplies reserved for Builder order #" + grant.order()
          + ", waiting for a verified site, native material list and Builder inventory space");
    }

    private static Path path(final ServerLevel level, final IColony colony)
    {
        return DimensionType.getStorageFolder(level.dimension(), level.getServer().getWorldPath(LevelResource.ROOT))
          .resolve("data").resolve("colonyautopilot_founding_" + colony.getID() + ".dat");
    }

    private static Read entry(final ServerLevel level, final IColony colony)
    {
        return BY_LEVEL.computeIfAbsent(level, ignored -> new HashMap<>()).computeIfAbsent(colony.getID(), ignored -> {
            try
            {
                final var data = NbtIo.readCompressed(path(level, colony), NbtAccounter.create(8192));
                final int units = data.getInt("committed");
                if (!data.contains("site", Tag.TAG_LONG) || !data.contains("committed", Tag.TAG_INT) || data.getInt("order") <= 0
                      || data.getString("pack").isBlank() || data.getString("path").isBlank() || data.getString("rotation").isBlank()
                      || units < PENDING || units > MAX_MATERIALS + 3)
                {
                    throw new IOException("Invalid founding supplies entry");
                }
                return new Read(new Entry(data.getLong("site"), data.getInt("order"), data.getString("pack"), data.getString("path"),
                  data.getString("rotation"), units), false);
            }
            catch (final NoSuchFileException missing)
            {
                return UNUSED;
            }
            catch (final IOException | RuntimeException failure)
            {
                ColonyAutopilot.LOGGER.warn("[{}] Could not read the founding supplies entitlement", colony.getName(), failure);
                return UNREADABLE;
            }
        });
    }

    /** Commit the marker before inserting anything. Recovery may forfeit an interrupted issue. */
    private static boolean persist(final ServerLevel level, final IColony colony, final Entry entry)
    {
        final var data = new CompoundTag();
        data.putLong("site", entry.site());
        data.putInt("order", entry.order());
        data.putString("pack", entry.pack());
        data.putString("path", entry.path());
        data.putString("rotation", entry.rotation());
        data.putInt("committed", entry.committed());
        final Path target = path(level, colony);
        final var cache = BY_LEVEL.computeIfAbsent(level, ignored -> new HashMap<>());
        try
        {
            final var compressed = new ByteArrayOutputStream();
            NbtIo.writeCompressed(data, compressed);
            Files.createDirectories(target.getParent());
            final Path temporary = Files.createTempFile(target.getParent(), "colonyautopilot_founding_", ".tmp");
            try
            {
                try (FileChannel output = FileChannel.open(temporary, StandardOpenOption.WRITE))
                {
                    final var bytes = ByteBuffer.wrap(compressed.toByteArray());
                    while (bytes.hasRemaining())
                    {
                        output.write(bytes);
                    }
                    output.force(true);
                }
                Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            }
            finally
            {
                Files.deleteIfExists(temporary);
            }
            cache.put(colony.getID(), new Read(entry, false));
            return true;
        }
        catch (final IOException | RuntimeException failure)
        {
            cache.put(colony.getID(), UNREADABLE);
            ColonyAutopilot.LOGGER.warn("[{}] Could not commit the founding supplies entitlement", colony.getName(), failure);
            return false;
        }
    }
}
