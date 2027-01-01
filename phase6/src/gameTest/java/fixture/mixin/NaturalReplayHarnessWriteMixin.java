// GPL-3.0. Passive argument-only recording of writes made inside native shell preparation.
package fixture.mixin;

import fixture.NaturalReplayHarness;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Level.class)
abstract class NaturalReplayHarnessWriteMixin {
    @Inject(method = "setBlock(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;II)Z",
        at = @At("HEAD"), require = 1, cancellable = false, remap = false)
    private void colonyautopilot$observeNativePreparationWrite(BlockPos position, BlockState state,
            int flags, int recursionLeft, CallbackInfoReturnable<Boolean> callback) {
        NaturalReplayHarness.observeNativeBlockWrite((Level) (Object) this, position, state);
    }
}
