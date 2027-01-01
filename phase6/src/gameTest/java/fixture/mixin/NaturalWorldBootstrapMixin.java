// GPL-3.0. Pinned GameTestServer bootstrap overlay, disabled for every original fixture.
package fixture.mixin;

import fixture.NaturalWorldBootstrap;
import fixture.NaturalReplayHarness;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestServer;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPreset;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** These two GETSTATIC sites were verified against the pinned 1.21.1 runtime bytecode. */
@Mixin(GameTestServer.class)
abstract class NaturalWorldBootstrapMixin {
    @Shadow @Final private static WorldOptions WORLD_OPTIONS;

    /** The native random origin has already consumed both RNG draws at this unique STORE. */
    @ModifyVariable(method = "startTests", at = @At("STORE"), ordinal = 0, require = 1, remap = false)
    private BlockPos colonyautopilot$originalSavedShell(BlockPos randomized) {
        return NaturalReplayHarness.selectOriginalOrigin(randomized);
    }

    @Redirect(method = "lambda$create$1", at = @At(value = "FIELD",
      target = "Lnet/minecraft/world/level/levelgen/presets/WorldPresets;FLAT:Lnet/minecraft/resources/ResourceKey;"),
      require = 1, remap = false)
    private static ResourceKey<WorldPreset> colonyautopilot$declaredWorldPreset() {
        return NaturalWorldBootstrap.enabled() ? WorldPresets.NORMAL : WorldPresets.FLAT;
    }

    @Redirect(method = "lambda$create$1", at = @At(value = "FIELD",
      target = "Lnet/minecraft/gametest/framework/GameTestServer;WORLD_OPTIONS:Lnet/minecraft/world/level/levelgen/WorldOptions;"),
      require = 1, remap = false)
    private static WorldOptions colonyautopilot$declaredWorldOptions() {
        return NaturalWorldBootstrap.enabled() ? new WorldOptions(NaturalWorldBootstrap.SEED, true, false) : WORLD_OPTIONS;
    }
}
