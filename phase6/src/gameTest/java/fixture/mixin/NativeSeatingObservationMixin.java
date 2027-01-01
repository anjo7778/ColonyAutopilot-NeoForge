package fixture.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.minecolonies.core.entity.other.SittingEntity;
import fixture.NativeSeatingObservation;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Mob;
import org.spongepowered.asm.mixin.Mixin;

/** Observe the native call; preserve its result and all of its behavior. */
@Mixin(value = SittingEntity.class, remap = false)
abstract class NativeSeatingObservationMixin
{
    @org.spongepowered.asm.mixin.injection.Inject(method = "getDismountLocationForPassenger", at = @org.spongepowered.asm.mixin.injection.At("RETURN"))
    private void colonyautopilot$observeExit(net.minecraft.world.entity.LivingEntity passenger,
          org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<net.minecraft.world.phys.Vec3> result) {
        if (passenger instanceof com.minecolonies.api.entity.citizen.AbstractEntityCitizen actor && !actor.level().isClientSide) {
            NativeSeatingObservation.landing(actor, (SittingEntity)(Object)this, result.getReturnValue());
        }
    }

    @WrapMethod(method = "sitDown")
    private static boolean colonyautopilot$observeNativeMount(final BlockPos pos, final Mob citizen,
        final int lifetime, final Operation<Boolean> original)
    {
        final var source = citizen.position();
        final var priorVehicle = citizen.getVehicle();
        final boolean result = original.call(pos, citizen, lifetime);
        if (result) { NativeSeatingObservation.mounted(pos, citizen, source, priorVehicle); }
        return result;
    }
}
