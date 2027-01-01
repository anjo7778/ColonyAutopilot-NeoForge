// GPL-3.0. Observe only existing native Farmer calls, retaining every result.
package fixture.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.minecolonies.api.entity.ai.statemachine.states.IAIState;
import com.minecolonies.core.entity.ai.workers.production.agriculture.EntityAIWorkFarmer;
import fixture.NativeFarmerResumeGameTest;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

@Mixin(value = EntityAIWorkFarmer.class, remap = false, priority = 1200)
abstract class NativeFarmerResumeObservationMixin
{
    @WrapMethod(method = "prepareForFarming")
    private IAIState observePreparation(Operation<IAIState> original)
    {
        final var frame = NativeFarmerResumeGameTest.beforePrepare((EntityAIWorkFarmer) (Object) this);
        final var result = original.call();
        NativeFarmerResumeGameTest.afterPrepare(frame, result);
        return result;
    }

    @WrapMethod(method = "wantInventoryDumped")
    private boolean observeDumpDecision(Operation<Boolean> original)
    {
        final boolean result = original.call();
        NativeFarmerResumeGameTest.observedWant((EntityAIWorkFarmer) (Object) this, result);
        return result;
    }

    @WrapMethod(method = "canGoIdle")
    private boolean observeIdle(Operation<Boolean> original)
    {
        final boolean result = original.call();
        NativeFarmerResumeGameTest.observedIdle((EntityAIWorkFarmer) (Object) this, result);
        return result;
    }

    @Inject(method = "onBlockDropReception", at = @At("RETURN"), require = 1, cancellable = false)
    private void observeActualDrops(List<ItemStack> drops, CallbackInfo callback)
    { NativeFarmerResumeGameTest.observedDrops((EntityAIWorkFarmer) (Object) this, drops); }
}
