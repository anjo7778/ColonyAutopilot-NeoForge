package fixture.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.minecolonies.api.entity.ai.statemachine.states.IAIState;
import com.minecolonies.api.entity.citizen.AbstractEntityCitizen;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingCook;
import com.minecolonies.core.colony.jobs.JobCook;
import com.minecolonies.core.entity.ai.workers.AbstractEntityAIUsesFurnace;
import com.minecolonies.core.entity.ai.workers.service.EntityAIWorkCook;
import fixture.NativeCookObservation;
import java.util.Queue;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(value = EntityAIWorkCook.class, remap = false)
abstract class NativeCookObservationMixin extends AbstractEntityAIUsesFurnace<JobCook, BuildingCook> {
   @Shadow
   @Final
   private Queue<AbstractEntityCitizen> citizenToServe;

   private NativeCookObservationMixin(JobCook job) {
      super(job);
   }

   @WrapMethod(method = "serveFoodToCitizen")
   private IAIState colonyautopilot$observeActualServing(Operation<IAIState> original) {
      NativeCookObservation.Witness witness = NativeCookObservation.begin(this.worker, this.citizenToServe.peek(), this);
      IAIState result = (IAIState)original.call(new Object[0]);
      NativeCookObservation.finished(witness);
      return result;
   }
}
