// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot.mixin;

import com.backwards.colonyautopilot.NativeFarmerDump;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.minecolonies.api.entity.ai.statemachine.states.AIWorkerState;
import com.minecolonies.api.entity.ai.statemachine.states.IAIState;
import com.minecolonies.core.colony.buildingextensions.FarmField;
import com.minecolonies.core.entity.ai.workers.production.agriculture.EntityAIWorkFarmer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** The native field lease can end before its already-requested inventory return finishes. */
@Mixin(value = EntityAIWorkFarmer.class, remap = false)
abstract class FarmerDumpBeforeIdleMixin implements NativeFarmerDump.CompletionSource
{
    @Shadow protected abstract boolean wantInventoryDumped();
    @Shadow private boolean shouldDumpInventory;

    // A resumed scan can finish between native inventory polls. While the
    // original worker still holds that exact completion, give its inventory
    // decision a chance before the next long idle cycle.
    @Inject(method = "<init>", at = @At("RETURN"))
    private void colonyautopilot$pollCompletedScan(org.spongepowered.asm.mixin.injection.callback.CallbackInfo callback)
    {
        final var ai = (EntityAIWorkFarmer) (Object) this;
        ai.registerTarget(new com.minecolonies.api.entity.ai.statemachine.AIEventTarget<IAIState>(
          com.minecolonies.api.entity.ai.statemachine.states.AIBlockingEventType.STATE_BLOCKING,
          () -> colonyautopilot$scanCompletion != null && ai.canBeInterrupted()
            && !shouldDumpInventory && NativeFarmerDump.completedScanPending(ai)
            && NativeFarmerDump.shouldFinish(ai, false, false) && wantInventoryDumped(),
          AIWorkerState.INVENTORY_FULL, 5));
    }
    @Shadow private boolean didWork;
    @Unique private boolean colonyautopilot$finishingDump;
    @Unique private NativeFarmerDump.Scan colonyautopilot$preparingScan;
    @Unique private NativeFarmerDump.Completion colonyautopilot$scanCompletion;

    @Override
    public NativeFarmerDump.Completion colonyautopilot$scanCompletion()
    {
        return colonyautopilot$scanCompletion;
    }

    /** Capture didWork at method entry, before the native fourth-skip branch can manufacture that flag. */
    @WrapMethod(method = "prepareForFarming")
    private IAIState colonyautopilot$observeCompletedPreparation(final Operation<IAIState> original)
    {
        final var ai = (EntityAIWorkFarmer) (Object) this;
        colonyautopilot$retireCompletedScan(ai);
        final var previous = colonyautopilot$preparingScan;
        final var scan = NativeFarmerDump.beginScan(ai, didWork, shouldDumpInventory);
        colonyautopilot$preparingScan = scan;
        try
        {
            final var result = original.call();
            if (result == AIWorkerState.IDLE)
            {
                final var completion = NativeFarmerDump.completedScan(ai, scan, shouldDumpInventory);
                if (completion != null) { colonyautopilot$scanCompletion = completion; }
            }
            colonyautopilot$retireCompletedScan(ai);
            return result;
        }
        finally { colonyautopilot$preparingScan = previous; }
    }

    /** This existing native call is reached only after its PLANTED/EMPTY scan found no next operation. */
    @WrapOperation(method = "prepareForFarming", at = @At(value = "INVOKE",
      target = "Lcom/minecolonies/core/colony/buildingextensions/FarmField;nextState()V"), require = 1)
    private void colonyautopilot$observeNativeFieldAdvance(final FarmField field, final Operation<Void> original)
    {
        final var before = field.getFieldStage();
        original.call(field);
        NativeFarmerDump.advanced(colonyautopilot$preparingScan, field, before);
    }

    @WrapOperation(method = "workAtField", at = @At(value = "INVOKE",
      target = "Lcom/minecolonies/core/entity/ai/workers/production/agriculture/EntityAIWorkFarmer;nextValidCell(Lcom/minecolonies/core/colony/buildingextensions/FarmField;)Lnet/minecraft/core/BlockPos;"), require = 1)
    private net.minecraft.core.BlockPos colonyautopilot$scanSettledCells(final EntityAIWorkFarmer ai, final FarmField field,
      final Operation<net.minecraft.core.BlockPos> next)
    {
        var offset = next.call(ai, field);
        if (offset == null || !NativeFarmerDump.scanField(ai, field)) { return offset; }
        for (int checks = 0; checks < 16 && offset != null && NativeFarmerDump.settled(ai, field, offset); checks++)
        {
            offset = next.call(ai, field);
        }
        return offset;
    }

    @WrapOperation(method = "workAtField", at = @At(value = "INVOKE",
      target = "Lcom/minecolonies/core/colony/buildings/modules/BuildingExtensionsModule;resetCurrentExtension()V"), require = 1)
    private void colonyautopilot$continueReadyField(final com.minecolonies.core.colony.buildings.modules.BuildingExtensionsModule fields,
      final Operation<Void> release)
    {
        if (didWork && fields.getCurrentExtension() instanceof FarmField field
              && NativeFarmerDump.readyNextPass((EntityAIWorkFarmer) (Object) this, field)) { return; }
        release.call(fields);
    }

    @Inject(method = "canGoIdle", at = @At("RETURN"), cancellable = true)
    private void colonyautopilot$finishNativeReturn(final CallbackInfoReturnable<Boolean> result)
    {
        final var ai = (EntityAIWorkFarmer) (Object) this;
        // Also retire a receipt when the native full-bag/action threshold took
        // the event's short circuit and never called wantInventoryDumped.
        colonyautopilot$retireCompletedScan(ai);
        if (!shouldDumpInventory && ai.getState() != AIWorkerState.INVENTORY_FULL)
        {
            colonyautopilot$finishingDump = false;
        }
        if (!result.getReturnValueZ()) { return; }
        colonyautopilot$finishingDump = NativeFarmerDump.shouldFinish(ai, shouldDumpInventory, colonyautopilot$finishingDump);
        if (colonyautopilot$finishingDump) { result.setReturnValue(false); }
    }

    /** Let the original native inventory event consume the independently proven completion once. */
    @Inject(method = "wantInventoryDumped", at = @At("RETURN"), cancellable = true)
    private void colonyautopilot$consumeCompletedScan(final CallbackInfoReturnable<Boolean> result)
    {
        final var ai = (EntityAIWorkFarmer) (Object) this;
        if (result.getReturnValueZ())
        {
            colonyautopilot$scanCompletion = null;
            return;
        }
        colonyautopilot$retireCompletedScan(ai);
        if (NativeFarmerDump.harvestBatch(ai, didWork)
              || NativeFarmerDump.completedScanPending(ai) && NativeFarmerDump.shouldFinish(ai, false, false))
        {
            colonyautopilot$scanCompletion = null;
            colonyautopilot$finishingDump = true;
            result.setReturnValue(true);
        }
    }

    @Unique
    private void colonyautopilot$retireCompletedScan(final EntityAIWorkFarmer ai)
    {
        if (shouldDumpInventory || !NativeFarmerDump.current(ai, colonyautopilot$scanCompletion))
        {
            colonyautopilot$scanCompletion = null;
        }
    }
}
