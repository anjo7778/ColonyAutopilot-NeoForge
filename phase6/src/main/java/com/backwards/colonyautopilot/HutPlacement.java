// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import com.backwards.colonyautopilot.api.AddonApi.Region;
import com.ldtteam.structurize.api.RotationMirror;
import com.ldtteam.structurize.storage.StructurePackMeta;
import com.minecolonies.api.blocks.AbstractBlockHut;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.permissions.Action;
import com.minecolonies.api.tileentities.AbstractTileEntityColonyBuilding;
import com.minecolonies.core.tileentities.TileEntityRack;
import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.common.util.BlockSnapshot;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.EventHooks;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.ItemHandlerHelper;

import java.util.Comparator;
import java.util.Set;

/** One funded hut anchor is installed through the native Build Tool registration callback. */
final class HutPlacement
{
    record Supply(BlockPos storage, BlockPos rack, IItemHandler inventory, int slot) {}

    private HutPlacement() {}

    static boolean authorizedStorage(final IColony colony, final ServerLevel level, final IBuilding storage, final Region region)
    {
        final Block block = storage.getBuildingType().getBuildingBlock();
        return (block == ModBlocks.blockHutTownHall || block == ModBlocks.blockHutWareHouse || block == ModBlocks.blockHutBuilder)
          && !storage.isDeconstructed() && DistrictPlanning.claimedAnchor(colony, level, storage.getID()) && storage.getTileEntity() != null
          && AddonRuntime.inside(region, storage.getID()) && !DashboardSiteSettings.protectedBuilding(colony, storage.getID());
    }

    static Supply find(final IColony colony, final Block block, final Region region)
    {
        if (!(colony.getWorld() instanceof ServerLevel level)) { return null; }
        final ItemStack plain = new ItemStack(block);
        for (final IBuilding storage : colony.getServerBuildingManager().getBuildings().values().stream()
          .filter(building -> authorizedStorage(colony, level, building, region)).sorted(Comparator.comparing(IBuilding::getID)).toList())
        {
            for (final BlockPos rack : storagePoints(storage).limit(128).toList())
            {
                final var supply = stock(storage.getID(), rack, inventory(colony, level, storage, rack, region), plain);
                if (supply != null && spendable(colony, storage, plain, region)) { return supply; }
            }
            if (storage.getContainers().isEmpty() && region == null)
            {
                final var supply = stock(storage.getID(), null, storage.getItemHandlerCap(), plain);
                if (supply != null && spendable(colony, storage, plain, null)) { return supply; }
            }
        }
        return null;
    }

    private static boolean spendable(final IColony colony, final IBuilding storage, final ItemStack item, final Region region)
    {
        return storage.getBuildingType().getBuildingBlock() != ModBlocks.blockHutWareHouse || HutRecipeProcurement.warehouseKitFree(colony, item, region);
    }

    private static Supply stock(final BlockPos owner, final BlockPos rack, final IItemHandler inventory, final ItemStack expected)
    {
        for (int slot = 0; inventory != null && slot < inventory.getSlots(); slot++)
        {
            if (ItemStack.matches(expected, inventory.extractItem(slot, 1, true))) { return new Supply(owner, rack, inventory, slot); }
        }
        return null;
    }

    static java.util.stream.Stream<BlockPos> storagePoints(final IBuilding storage)
    {
        final var racks = storage.getContainers().stream().sorted();
        return storage.getBuildingType().getBuildingBlock() == ModBlocks.blockHutTownHall
          ? java.util.stream.Stream.concat(java.util.stream.Stream.of(storage.getID()), racks.filter(at -> !at.equals(storage.getID()))) : racks;
    }

    static boolean ownsStorage(final IBuilding storage, final BlockPos at)
    {
        return storage.getContainers().contains(at) || storage.getBuildingType().getBuildingBlock() == ModBlocks.blockHutTownHall
          && storage.getID().equals(at) && storage.getTileEntity() != null && at.equals(storage.getTileEntity().getBlockPos());
    }

    static IItemHandler inventory(final IColony colony, final ServerLevel level, final IBuilding storage, final BlockPos rack, final Region region)
    {
        if (rack == null) { return region == null && storage.getContainers().isEmpty() ? storage.getItemHandlerCap() : null; }
        return AddonRuntime.inside(region, rack) && DistrictPlanning.claimedAnchor(colony, level, rack) && ownsStorage(storage, rack)
          && ProtectedZones.footprintsFor(colony).stream().noneMatch(zone -> zone.intersects(rack.getX(), rack.getZ(), rack.getX(), rack.getZ()))
          && level.getBlockEntity(rack) instanceof TileEntityRack tile ? tile.getInventory() : null;
    }

    static FakePlayer owner(final IColony colony, final ServerLevel level)
    {
        return FakePlayerFactory.get(level, new GameProfile(colony.getPermissions().getOwner(), colony.getPermissions().getOwnerName()));
    }

    static String siteHold(final IColony colony, final ServerLevel level, final BlockPos pos, final Block block, final FakePlayer owner)
    {
        if (!(block instanceof AbstractBlockHut<?> nativeHut) || !DistrictPlanning.claimedAnchor(colony, level, pos)
              || !colony.getPermissions().hasPermission(owner, Action.PLACE_HUTS) || !level.mayInteract(owner, pos)
              || !colony.getServerBuildingManager().canPlaceAt(block, pos, owner) || !nativeHut.canPlaceAt(pos, owner))
        {
            return "the native claim or owner does not authorize this hut placement";
        }
        final var occupied = level.getBlockState(pos);
        if (colony.getServerBuildingManager().getBuilding(pos) != null || level.getBlockEntity(pos) != null) {
            return "the hut anchor already contains a building or block entity";
        }
        if (!occupied.canBeReplaced() || !occupied.getFluidState().isEmpty()) {
            return "the hut anchor is occupied by " + occupied.getBlock().getName().getString();
        }
        if (!level.getEntitiesOfClass(LivingEntity.class, new AABB(pos)).isEmpty()) {
            return "a living entity is standing on the hut anchor";
        }
        if (ProtectedZones.footprintsFor(colony).stream().anyMatch(zone -> zone.intersects(pos.getX(), pos.getZ(), pos.getX(), pos.getZ()))) {
            return "the hut anchor lies in a protected area";
        }
        return null;
    }

    static String place(final IColony colony, final ServerLevel level, final BlockPos pos, final BlockState state,
      final StructurePackMeta pack, final String path, final RotationMirror rotation, final FakePlayer owner, final Supply supply)
    {
        final String hold = siteHold(colony, level, pos, state.getBlock(), owner);
        if (hold != null) { return hold; }
        final var recovery = HutKitReturns.get(level);
        if (!recovery.hasRoom(colony.getID())) { return "waiting for previous hut items to return to storage"; }
        final ItemStack expected = new ItemStack(state.getBlock());
        final var inventory = supply.inventory();
        if (!ItemStack.matches(expected, inventory.extractItem(supply.slot(), 1, true))) { return "the reserved hut item is unavailable"; }
        final BlockState before = level.getBlockState(pos);
        final var snapshot = BlockSnapshot.create(level.dimension(), level, pos);
        final ItemStack paid = inventory.extractItem(supply.slot(), 1, false);
        boolean installed = false;
        try
        {
            if (!ItemStack.matches(expected, paid)) { return "the reserved hut item changed during withdrawal"; }
            if (!level.setBlockAndUpdate(pos, state) || !(level.getBlockEntity(pos) instanceof AbstractTileEntityColonyBuilding tile))
            {
                return "the hut block did not create its native building tile";
            }
            if (EventHooks.onBlockPlace(owner, snapshot, Direction.UP)) { return "a server block placement rule denied the hut"; }
            if (level.getBlockEntity(pos) != tile || !level.getBlockState(pos).is(state.getBlock())) { return "the hut anchor changed during placement"; }
            ((AbstractBlockHut<?>) state.getBlock()).onBlockPlacedByBuildTool(level, pos, state, owner, paid.copy(), rotation, pack.getName(), path);
            installed = matches(colony, level, pos, state, pack.getName(), path);
            return installed ? null : "MineColonies did not register the requested hut and blueprint";
        }
        catch (final RuntimeException failure)
        {
            installed = matches(colony, level, pos, state, pack.getName(), path);
            ColonyAutopilot.LOGGER.warn("[{}] Native hut placement at {} threw an exception", colony.getName(), pos.toShortString(), failure);
            return installed ? null : "the native hut registration failed";
        }
        finally
        {
            if (!installed)
            {
                final boolean restored = restore(colony, level, pos, state, before, snapshot);
                ItemStack remainder = paid;
                if (restored && !paid.isEmpty())
                {
                    remainder = inventory.insertItem(supply.slot(), paid, false);
                    remainder = ItemHandlerHelper.insertItemStacked(inventory, remainder, false);
                }
                if (!remainder.isEmpty()) { recovery.retain(colony.getID(), supply.storage(), supply.rack(), restored ? null : pos, remainder); }
            }
            if (!paid.isEmpty()) { HutRecipeProcurement.stockChanged(colony); }
        }
    }

    private static boolean matches(final IColony colony, final ServerLevel level, final BlockPos site, final BlockState state,
      final String pack, final String path)
    {
        final var hut = colony.getServerBuildingManager().getBuilding(site);
        return hut != null && hut.getColony() == colony && hut.getBuildingType().getBuildingBlock() == state.getBlock()
          && level.getBlockState(site).is(state.getBlock()) && pack.equals(hut.getStructurePack()) && path.equals(hut.getBlueprintPath());
    }

    private static boolean restore(final IColony colony, final ServerLevel level, final BlockPos site, final BlockState attempted,
      final BlockState before, final BlockSnapshot snapshot)
    {
        try
        {
            final var nativeBuilding = colony.getServerBuildingManager().getBuilding(site);
            final boolean remove = nativeBuilding != null && nativeBuilding.getBuildingType().getBuildingBlock() == attempted.getBlock();
            if (remove)
            {
                colony.getServerBuildingManager().removeBuilding(nativeBuilding, Set.of());
            }
            final BlockState current = level.getBlockState(site);
            if (current.is(attempted.getBlock()) || remove && current.isAir() && !before.isAir()) { snapshot.restore(); }
            return colony.getServerBuildingManager().getBuilding(site) == null && level.getBlockState(site) == before;
        }
        catch (final RuntimeException failure)
        {
            ColonyAutopilot.LOGGER.warn("[{}] Hut placement recovery needs the anchor at {} cleared", colony.getName(), site.toShortString(), failure);
            return false;
        }
    }
}
