// GPL-3.0. Observe existing native calls and keep every original result unchanged.
package fixture.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.minecolonies.api.entity.ai.statemachine.states.IAIState;
import com.minecolonies.core.entity.ai.workers.production.agriculture.EntityAIWorkFarmer;
import fixture.PreparedFarmerDumpObservation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

// Observe the actual native RETURN before FarmerDumpBeforeIdleMixin (priority1000,
// injection order1000) can replace it. The outer wrapper observes the final result.
@Mixin(value=EntityAIWorkFarmer.class,remap=false,priority=1100)
abstract class PreparedFarmerDumpObservationMixin
{
    @Inject(method="canGoIdle",at=@At("RETURN"),order=900,require=1,cancellable=false)
    private void colonyautopilot$observeNativeIdle(CallbackInfoReturnable<Boolean> result)
    {PreparedFarmerDumpObservation.nativeIdle((EntityAIWorkFarmer)(Object)this,result.getReturnValueZ());}

    @WrapMethod(method="canGoIdle")
    private boolean colonyautopilot$observeIdleBoundary(Operation<Boolean> original)
    {
        final var frame=PreparedFarmerDumpObservation.begin((EntityAIWorkFarmer)(Object)this,"canGoIdle");
        Boolean result=null;
        try{result=original.call();return result;}
        finally{PreparedFarmerDumpObservation.finish(frame,result);}
    }

    @WrapMethod(method="workAtField")
    private IAIState colonyautopilot$observeExistingFieldPass(Operation<IAIState> original)
    {
        final var frame=PreparedFarmerDumpObservation.begin((EntityAIWorkFarmer)(Object)this,"workAtField");
        IAIState result=null;
        try{result=original.call();return result;}
        finally{PreparedFarmerDumpObservation.finish(frame,result);}
    }

    @WrapMethod(method="wantInventoryDumped")
    private boolean colonyautopilot$observeExistingDumpDecision(Operation<Boolean> original)
    {
        final var frame=PreparedFarmerDumpObservation.begin((EntityAIWorkFarmer)(Object)this,"wantInventoryDumped");
        Boolean result=null;
        try{result=original.call();return result;}
        finally{PreparedFarmerDumpObservation.finish(frame,result);}
    }
}
