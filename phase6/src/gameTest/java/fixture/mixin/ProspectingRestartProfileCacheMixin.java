// GPL-3.0. Headless fixture compatibility; no production server or permissions changes.
package fixture.mixin;

import com.mojang.authlib.GameProfile;
import fixture.FoundingProspectingRestartGameTest;
import net.minecraft.gametest.framework.GameTestServer;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.players.GameProfileCache;
import net.minecraft.world.level.storage.LevelResource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Same native profile-cache facility as the existing saved-colony test helper. */
@Mixin(MinecraftServer.class)
abstract class ProspectingRestartProfileCacheMixin {
    @Unique private GameProfileCache colonyautopilot$prospectingFixtureProfiles;

    @Inject(method="getProfileCache",at=@At("RETURN"),cancellable=true)
    private void colonyautopilot$loadOriginalProspectingOwner(CallbackInfoReturnable<GameProfileCache> result){
        if(result.getReturnValue()!=null || !((Object)this instanceof GameTestServer server)
            || !FoundingProspectingRestartGameTest.NAMESPACE.equals(System.getProperty("neoforge.enabledGameTestNamespaces"))){return;}
        if(colonyautopilot$prospectingFixtureProfiles==null){
            var file=server.getWorldPath(LevelResource.ROOT).resolve("fixture-prospecting-usercache.json").toFile();
            var cache=new GameProfileCache((names,callback)->{},file);cache.setExecutor(server);
            // This is the exact owner declared during initial colony creation,
            // not a new player, rank, permission, citizen or work authority.
            cache.add(new GameProfile(FoundingProspectingRestartGameTest.OWNER,"ProspectRestart"));
            colonyautopilot$prospectingFixtureProfiles=cache;
        }
        result.setReturnValue(colonyautopilot$prospectingFixtureProfiles);
    }
}
