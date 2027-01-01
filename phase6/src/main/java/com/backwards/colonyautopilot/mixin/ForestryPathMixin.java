// GPL-3.0
package com.backwards.colonyautopilot.mixin;

import com.backwards.colonyautopilot.NativeForestryTeams;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.crafting.ItemStorage;
import com.minecolonies.api.entity.citizen.AbstractEntityCitizen;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingLumberjack;
import com.minecolonies.core.entity.pathfinding.pathjobs.PathJobFindTree;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;
import java.util.function.Predicate;

@Mixin(value = PathJobFindTree.class, remap = false)
abstract class ForestryPathMixin
{
    @Unique private Predicate<BlockPos> colonyautopilot$allowedRoots;
    @Unique private net.minecraft.world.level.block.Block colonyautopilot$preferred;

    @com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation(method = "isTree", at = @At(value = "INVOKE",
      target = "Lcom/minecolonies/core/entity/ai/workers/util/Tree;checkIfInColony(Lnet/minecraft/core/BlockPos;Lcom/minecolonies/api/colony/IColony;Lnet/minecraft/world/level/LevelReader;Z)Z"))
    private boolean colonyautopilot$preferNeededWood(BlockPos pos, IColony colony, net.minecraft.world.level.LevelReader world,
      boolean restricted, com.llamalad7.mixinextras.injector.wrapoperation.Operation<Boolean> original)
    {
        return (colonyautopilot$preferred == null || world.getBlockState(pos).is(colonyautopilot$preferred))
          && original.call(pos, colony, world, restricted);
    }

    @Inject(method = "<init>(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/BlockPos;Ljava/util/List;ILcom/minecolonies/api/colony/IColony;Lnet/minecraft/world/entity/Mob;)V", at = @At("RETURN"))
    private void colonyautopilot$copyRootRestrictions(final Level level, final BlockPos start, final BlockPos target,
      final BlockPos first, final BlockPos last, final List<ItemStorage> excludedTrees, final int dynamicSize, final IColony colony,
      final Mob mob, final CallbackInfo callback)
    {
        colonyautopilot$captureForest(level, mob);
    }

    @Inject(method = "<init>(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/BlockPos;ILjava/util/List;ILcom/minecolonies/api/colony/IColony;Lnet/minecraft/world/entity/Mob;)V", at = @At("RETURN"))
    private void colonyautopilot$copyRadiusSearch(final Level level, final BlockPos start, final BlockPos target,
      final int radius, final List<ItemStorage> excludedTrees, final int dynamicSize, final IColony colony,
      final Mob mob, final CallbackInfo callback)
    {
        colonyautopilot$captureForest(level, mob);
    }

    @Unique private void colonyautopilot$captureForest(final Level level, final Mob mob)
    {
        if (level instanceof ServerLevel server && server.getServer().isSameThread() && mob instanceof AbstractEntityCitizen entity)
        {
            final var citizen = entity.getCitizenData();
            if (citizen != null && citizen.getWorkBuilding() instanceof BuildingLumberjack hut)
            {
                colonyautopilot$allowedRoots = NativeForestryTeams.searchFilter(hut, citizen);
                colonyautopilot$preferred = NativeForestryTeams.preferredLog(hut, server);
            }
        }
    }

    @Inject(method = "isTree", at = @At("HEAD"), cancellable = true)
    private void colonyautopilot$skipRestrictedRoot(final BlockPos pos, final CallbackInfoReturnable<Boolean> result)
    {
        if (colonyautopilot$allowedRoots != null && !colonyautopilot$allowedRoots.test(pos)) { result.setReturnValue(false); }
    }
}
