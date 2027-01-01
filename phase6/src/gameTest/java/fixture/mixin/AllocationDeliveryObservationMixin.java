package fixture.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.minecolonies.api.entity.ai.statemachine.states.IAIState;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingDeliveryman;
import com.minecolonies.core.colony.jobs.JobDeliveryman;
import com.minecolonies.core.entity.ai.workers.AbstractEntityAIInteract;
import com.minecolonies.core.entity.ai.workers.service.EntityAIWorkDeliveryman;
import fixture.EarlyCitizenCareGameTest;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = EntityAIWorkDeliveryman.class, remap = false)
abstract class AllocationDeliveryObservationMixin extends AbstractEntityAIInteract<JobDeliveryman, BuildingDeliveryman> {
   private AllocationDeliveryObservationMixin(JobDeliveryman job) {
      super(job);
   }

   @WrapMethod(method = "deliver")
   private IAIState colonyautopilot$observeAllocationDeposit(Operation<IAIState> original) {
      Object before = EarlyCitizenCareGameTest.beginAllocationDelivery(this.worker, this);
      IAIState result = (IAIState)original.call(new Object[0]);
      EarlyCitizenCareGameTest.finishedAllocationDelivery(before);
      return result;
   }
}
