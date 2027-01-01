// GPL-3.0. Observe the native preparation call without replacing it.
package fixture.mixin;

import fixture.NaturalReplayHarness;
import net.minecraft.gametest.framework.GameTestInfo;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(GameTestInfo.class)
abstract class NaturalReplayHarnessPreparationMixin {
    @Inject(method = "prepareTestStructure", at = @At("HEAD"), require = 1, cancellable = false, remap = false)
    private void colonyautopilot$beforeOriginalShell(CallbackInfoReturnable<GameTestInfo> callback) {
        NaturalReplayHarness.beforeNativePreparation((GameTestInfo) (Object) this);
    }

    @Inject(method = "prepareTestStructure", at = @At("RETURN"), require = 1, cancellable = false, remap = false)
    private void colonyautopilot$afterOriginalShell(CallbackInfoReturnable<GameTestInfo> callback) {
        NaturalReplayHarness.afterNativePreparation((GameTestInfo) (Object) this);
    }
}
