package fixture.mixin;

import com.mojang.authlib.GameProfile;
import java.util.UUID;
import net.minecraft.gametest.framework.GameTestServer;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.players.GameProfileCache;
import net.minecraft.world.level.storage.LevelResource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Vanilla headless tests omit the profile cache that MineColonies reads when restoring permissions. */
@Mixin(MinecraftServer.class)
abstract class SavedColonyProfileCacheMixin {
    @Unique private GameProfileCache colonyautopilot$fixtureProfiles;

    @Inject(method = "getProfileCache", at = @At("RETURN"), cancellable = true)
    private void colonyautopilot$loadFixtureOwner(CallbackInfoReturnable<GameProfileCache> result) {
        if (result.getReturnValue() != null || !((Object) this instanceof GameTestServer server)
            || !("colonyautopilot_settlement_resume".equals(System.getProperty("neoforge.enabledGameTestNamespaces"))
                || fixture.NaturalWorldBootstrap.NAMESPACE.equals(System.getProperty("neoforge.enabledGameTestNamespaces"))
                || fixture.CarpenterRestartGameTest.NAMESPACE.equals(System.getProperty("neoforge.enabledGameTestNamespaces"))
                || fixture.ForesterReturnRestartGameTest.NAMESPACE.equals(System.getProperty("neoforge.enabledGameTestNamespaces")))) return;
        if (colonyautopilot$fixtureProfiles == null) {
            var file = server.getWorldPath(LevelResource.ROOT).resolve("fixture-usercache.json").toFile();
            var cache = new GameProfileCache((names, callback) -> {}, file);
            cache.setExecutor(server);
            cache.add(new GameProfile(UUID.fromString("1ec162bf-6759-4667-a490-970492045692"), "FoundingOwner"));
            cache.add(new GameProfile(fixture.CarpenterRestartGameTest.OWNER, "CarpenterRestart"));
            cache.add(new GameProfile(fixture.ForesterReturnRestartGameTest.OWNER, "ForesterReceipt"));
            colonyautopilot$fixtureProfiles = cache;
        }
        result.setReturnValue(colonyautopilot$fixtureProfiles);
    }
}
