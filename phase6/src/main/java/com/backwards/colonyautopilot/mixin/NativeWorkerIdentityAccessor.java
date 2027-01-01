package com.backwards.colonyautopilot.mixin;

import com.minecolonies.api.colony.jobs.IJob;
import com.minecolonies.api.entity.citizen.AbstractEntityCitizen;
import com.minecolonies.core.entity.ai.workers.AbstractAISkeleton;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(value = AbstractAISkeleton.class, remap = false)
public interface NativeWorkerIdentityAccessor {
   @Accessor("worker")
   AbstractEntityCitizen colonyautopilot$worker();

   @Accessor("job")
   IJob<?> colonyautopilot$job();
}
