// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot.mixin;

import com.backwards.colonyautopilot.NativeConstructionTeams;
import com.minecolonies.api.util.constant.Constants;
import com.minecolonies.core.colony.workorders.AbstractWorkOrder;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

@Mixin(AbstractWorkOrder.class)
abstract class WorkOrderBoundsAccessor implements NativeConstructionTeams.Worksite
{
    @Shadow protected AABB box;
    @Unique private AABB colonyautopilot$submittedBounds;

    @Override
    public AABB colonyautopilot$knownBounds()
    {
        return box == null || box == Constants.EMPTY_AABB ? colonyautopilot$submittedBounds : box;
    }

    @Override
    public void colonyautopilot$rememberBounds(final AABB bounds)
    {
        colonyautopilot$submittedBounds = bounds;
    }
}
