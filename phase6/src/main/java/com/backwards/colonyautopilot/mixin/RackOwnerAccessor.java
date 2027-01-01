package com.backwards.colonyautopilot.mixin;

import com.minecolonies.api.tileentities.AbstractTileEntityRack;
import net.minecraft.core.BlockPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(value = AbstractTileEntityRack.class, remap = false)
public interface RackOwnerAccessor {
   @Accessor("buildingPos")
   BlockPos colonyautopilot$buildingPosition();
}
