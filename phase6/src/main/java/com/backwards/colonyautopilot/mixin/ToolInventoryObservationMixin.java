// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot.mixin;

import com.backwards.colonyautopilot.ToolIncidents;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.inventory.InventoryCitizen;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(InventoryCitizen.class)
abstract class ToolInventoryObservationMixin
{
    @Shadow private ICitizenData citizen;

    @Inject(method = "markDirty", at = @At("RETURN"))
    private void colonyautopilot$observeToolInventory(final CallbackInfo result)
    {
        ToolIncidents.inventoryChanged(citizen);
    }

    @Inject(method = "setStackInSlot", at = @At("RETURN"))
    private void colonyautopilot$observeDirectSlotChange(final int slot, final ItemStack stack, final CallbackInfo result)
    {
        // The native direct setter does not call markDirty.
        ToolIncidents.inventoryChanged(citizen);
    }
}
