// GPL-3.0. Select an unchanged native test for an isolated test-server process.
package fixture.mixin;

import com.mojang.logging.LogUtils;
import net.minecraft.gametest.framework.GameTestRegistry;
import net.minecraft.gametest.framework.TestFunction;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Collection;
import java.util.List;

/** No registration, test body, batch, timeout or native preparation is replaced. */
@Mixin(GameTestRegistry.class)
abstract class ExactGameTestSelectionMixin {
    @Unique private static final String colonyautopilot$selectionProperty="colonyautopilot.gameTestCase";
    @Unique private static String colonyautopilot$loggedSelection;

    // Pinned Minecraft 1.21.1 / NeoForge 21.1.259 descriptor. A missing hook
    // fails mixin application instead of silently running the complete suite.
    @Inject(method="getAllTestFunctions()Ljava/util/Collection;",at=@At("RETURN"),
        cancellable=true,require=1,remap=false)
    private static void colonyautopilot$selectExactNativeTest(CallbackInfoReturnable<Collection<TestFunction>> callback){
        final String requested=System.getProperty(colonyautopilot$selectionProperty);
        if(requested==null){return;}
        final int separator=requested.indexOf(':');
        if(requested.isBlank() || separator<=0 || separator!=requested.lastIndexOf(':')
            || separator==requested.length()-1 || !requested.equals(requested.strip())){
            throw new IllegalArgumentException(colonyautopilot$selectionProperty
                +" must explicitly name one exact namespace:testName; received '"+requested+"'");
        }
        final var registered=callback.getReturnValue();
        TestFunction selected=null;
        int matches=0;
        for(final var test:registered){
            final String identity=ResourceLocation.parse(test.structureName()).getNamespace()+":"+test.testName();
            if(requested.equals(identity)){selected=test;matches++;}
        }
        if(matches!=1){
            throw new IllegalArgumentException("Exact GameTest selection '"+requested+"' matched "+matches
                +" of "+registered.size()+" registered tests; check the full namespace:testName and enabled namespaces");
        }
        if(!requested.equals(colonyautopilot$loggedSelection)){
            LogUtils.getLogger().info("EXACT GAMETEST SELECTION id={} originalRegistered={} selected=1 unchangedNativeFunction=true",
                requested,registered.size());
            colonyautopilot$loggedSelection=requested;
        }
        // Preserve the identical TestFunction object, including its original
        // callback, batch, timeout, requiredness and structure metadata.
        callback.setReturnValue(List.of(selected));
    }
}
