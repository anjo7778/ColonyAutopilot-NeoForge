// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import com.ldtteam.structurize.blueprints.v1.Blueprint;
import com.ldtteam.structurize.placement.BlockPlacementResult;
import com.ldtteam.structurize.placement.StructurePlacer;
import com.ldtteam.structurize.placement.handlers.placement.PlacementHandlers;
import com.ldtteam.structurize.placement.structure.AbstractStructureHandler;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.entity.citizen.AbstractEntityCitizen;
import com.minecolonies.api.util.InventoryUtils;
import com.minecolonies.api.util.StatsUtil;
import com.minecolonies.core.placementhandlers.GeneralBlockPlacementHandler;
import com.minecolonies.core.util.WorkerUtil;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.items.IItemHandler;

import java.util.List;
import java.util.Set;
import java.util.function.Function;

/** Places one assigned cell through Structurize without a second MineColonies work order or progress cursor. */
public final class NativeBuilderPlacement
{
    private static final Set<Block> SAFE_BLOCKS = Set.of(Blocks.STONE, Blocks.COBBLESTONE, Blocks.MOSSY_COBBLESTONE,
      Blocks.STONE_BRICKS, Blocks.MOSSY_STONE_BRICKS, Blocks.BRICKS, Blocks.OAK_PLANKS, Blocks.SPRUCE_PLANKS,
      Blocks.BIRCH_PLANKS, Blocks.JUNGLE_PLANKS, Blocks.ACACIA_PLANKS, Blocks.DARK_OAK_PLANKS, Blocks.MANGROVE_PLANKS,
      Blocks.CHERRY_PLANKS, Blocks.BAMBOO_PLANKS, Blocks.CRIMSON_PLANKS, Blocks.WARPED_PLANKS);

    private NativeBuilderPlacement() {}

    public static boolean plainSolid(final BlockState state)
    {
        return SAFE_BLOCKS.contains(state.getBlock());
    }

    public static boolean canReach(final AbstractEntityCitizen worker, final BlockPos target)
    {
        return worker.getEyePosition().distanceToSqr(Vec3.atCenterOf(target)) <= 16
          && worker.level().clip(new ClipContext(worker.getEyePosition(), Vec3.atCenterOf(target),
            ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, worker)).getType() == HitResult.Type.MISS;
    }

    public static boolean place(final AbstractEntityCitizen worker, final BlockPos target, final BlockState expected,
      final Blueprint rotated, final BlockPos anchor)
    {
        final var work = worker.getCitizenData().getWorkBuilding();
        if (!(worker.level() instanceof ServerLevel level) || work == null || !level.isLoaded(target) || !plainSolid(expected)
              || IColonyManager.getInstance().getColonyByPosFromWorld(level, target) != work.getColony()
              || !level.getBlockState(target).isAir() || level.getBlockEntity(target) != null || target.equals(anchor)
              || !level.getEntitiesOfClass(LivingEntity.class, new AABB(target)).isEmpty() || !canReach(worker, target))
        {
            return false;
        }
        final var placementHandler = PlacementHandlers.getHandler(level, target, expected).getClass();
        if (placementHandler != GeneralBlockPlacementHandler.class
              && placementHandler != PlacementHandlers.GeneralBlockPlacementHandler.class)
        {
            return false;
        }
        final BlockPos relative = target.subtract(anchor).offset(rotated.getPrimaryBlockOffset());
        final var cell = rotated.getBluePrintPositionInfo(relative, true);
        final var block = cell.getBlockInfo();
        if (block == null || block.hasTileEntityData() || block.getState() != expected || cell.getEntities().length != 0)
        {
            return false;
        }

        final var placement = new SingleCell(level, anchor, rotated, worker, new ItemStack(expected.getBlock().asItem()));
        boolean installed;
        try
        {
            final var result = new StructurePlacer(placement).handleBlockPlacement(level, target, null, block);
            installed = result.getResult() == BlockPlacementResult.Result.SUCCESS && level.getBlockState(target) == expected;
        }
        finally
        {
            if (level.getBlockState(target) != expected)
            {
                placement.refund();
            }
        }
        if (!installed || placement.paid.isEmpty())
        {
            return false;
        }

        worker.getCitizenExperienceHandler().addExperience(0.05);
        worker.queueSound(expected.getSoundType().getPlaceSound(), target, 10, 0);
        StatsUtil.trackStat(work, "blocks_placed", 1);
        final var colony = work.getColony();
        colony.getStatisticsManager().increment("blocks_placed", colony.getDay());
        return true;
    }

    private static final class SingleCell extends AbstractStructureHandler
    {
        private final AbstractEntityCitizen worker;
        private final ItemStack material;
        private int slot = -1;
        private ItemStack paid = ItemStack.EMPTY;

        private SingleCell(final ServerLevel level, final BlockPos anchor, final Blueprint rotated,
          final AbstractEntityCitizen worker, final ItemStack material)
        {
            super(level, anchor, rotated, rotated.getRotationMirror());
            this.worker = worker;
            this.material = material;
        }

        @Override
        public IItemHandler getInventory()
        {
            return worker.getInventoryCitizen();
        }

        @Override
        public boolean hasRequiredItems(final List<ItemStack> required)
        {
            if (required.size() != 1 || !ItemStack.matches(material, required.getFirst()))
            {
                return false;
            }
            slot = InventoryUtils.findFirstSlotInItemHandlerWith(getInventory(), stack -> ItemStack.isSameItemSameComponents(stack, material));
            if (slot < 0 || !ItemStack.matches(material, getInventory().extractItem(slot, 1, true)))
            {
                return false;
            }
            // Reserve before the native handler mutates the world. A PASS result can bypass its consume callback.
            paid = getInventory().extractItem(slot, 1, false);
            return ItemStack.matches(material, paid);
        }

        @Override
        public void consume(final List<ItemStack> required) {}

        private void refund()
        {
            if (!paid.isEmpty())
            {
                var remaining = getInventory().insertItem(slot, paid, false);
                remaining = InventoryUtils.addItemStackToItemHandlerWithResult(getInventory(), remaining);
                if (!remaining.isEmpty())
                {
                    worker.spawnAtLocation(remaining);
                }
                paid = ItemStack.EMPTY;
            }
        }

        @Override
        public void prePlacementLogic(final BlockPos target, final BlockState state, final List<ItemStack> required)
        {
            WorkerUtil.faceBlock(target, worker);
            if (!getInventory().getStackInSlot(slot).isEmpty())
            {
                worker.getInventoryCitizen().setHeldItem(InteractionHand.MAIN_HAND, slot);
            }
            worker.swing(InteractionHand.MAIN_HAND);
        }

        @Override
        public void triggerEntitySuccess(final BlockPos pos, final List<ItemStack> required, final boolean placed) {}

        @Override
        public boolean isCreative()
        {
            return false;
        }

        @Override
        public int getStepsPerCall()
        {
            return 1;
        }

        @Override
        public int getMaxBlocksCheckedPerCall()
        {
            return 1;
        }

        @Override
        public boolean isStackFree(final ItemStack stack)
        {
            return false;
        }

        @Override
        public boolean allowReplace()
        {
            return false;
        }

        @Override
        public ItemStack getHeldItem()
        {
            return worker.getMainHandItem();
        }

        @Override
        public boolean replaceWithSolidBlock(final BlockState state)
        {
            return false;
        }

        @Override
        public boolean shouldBlocksBeConsideredEqual(final BlockState found, final BlockState desired)
        {
            return found == desired;
        }

        @Override
        public boolean fancyPlacement()
        {
            return true;
        }

        @Override
        public BlockState getSolidBlockForPos(final BlockPos pos, final Function<BlockPos, BlockState> fallback)
        {
            return fallback.apply(pos);
        }
    }
}
