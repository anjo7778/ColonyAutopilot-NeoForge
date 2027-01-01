package fixture.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.minecolonies.api.entity.citizen.citizenhandlers.ICitizenSleepHandler;
import com.minecolonies.core.entity.ai.minimal.EntityAISleep;
import com.minecolonies.core.entity.ai.minimal.EntityAISleep.SleepState;
import com.minecolonies.core.entity.citizen.EntityCitizen;
import fixture.NativeBedObservation;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(value = EntityAISleep.class, remap = false)
abstract class NativeBedEntryObservationMixin {
   @Shadow
   @Final
   private EntityCitizen citizen;

   @WrapOperation(
      method = "findBedAndTryToSleep",
      at = @At(value = "INVOKE", target = "Lcom/minecolonies/api/entity/citizen/citizenhandlers/ICitizenSleepHandler;trySleep(Lnet/minecraft/core/BlockPos;)Z")
   )
   private boolean colonyautopilot$observeActualSleepEntry(ICitizenSleepHandler handler, BlockPos bed, Operation<Boolean> original) {
      Vec3 before = this.citizen.position();
      boolean actual = handler == this.citizen.getCitizenSleepHandler()
         && this.citizen.getCitizenData() != null
         && !this.citizen.getCitizenData().isAsleep()
         && this.citizen.getCitizenAI().getState() == SleepState.FIND_BED;
      boolean result = (Boolean)original.call(new Object[]{handler, bed});
      NativeBedObservation.entered(this.citizen, bed, before, actual && result);
      return result;
   }
}
