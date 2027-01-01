// GPL-3.0. Observe the real method without altering its destination or behavior.
package fixture.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.minecolonies.api.entity.citizen.AbstractEntityCitizen;
import com.minecolonies.core.entity.citizen.citizenhandlers.CitizenSleepHandler;
import fixture.NativeBedObservation;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(value = CitizenSleepHandler.class, remap = false)
abstract class NativeBedObservationMixin
{
    @Shadow @Final private AbstractEntityCitizen citizen;
    @Shadow public abstract BlockPos getBedLocation();

    @WrapMethod(method = "spawnCitizenFromBed")
    private void colonyautopilot$observeActualWake(final Operation<Void> original)
    {
        final var bed = getBedLocation();
        final var before = citizen.position();
        final boolean valid = citizen.getCitizenData() != null && citizen.getCitizenData().isAsleep()
          && !bed.equals(BlockPos.ZERO) && citizen.level().isLoaded(bed) && citizen.level().getBlockState(bed).is(BlockTags.BEDS);
        original.call();
        NativeBedObservation.woke(citizen, bed, before, valid);
    }
}
