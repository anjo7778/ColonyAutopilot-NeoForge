// GPL-3.0. Record only admission checks that the production helper already executes.
package fixture.mixin;

import com.backwards.colonyautopilot.NativeFarmerDump;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingFarmer;
import com.minecolonies.core.colony.jobs.JobFarmer;
import com.minecolonies.core.entity.ai.workers.production.agriculture.EntityAIWorkFarmer;
import fixture.PreparedFarmerDumpObservation;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value=NativeFarmerDump.class,remap=false)
abstract class PreparedFarmerAdmissionObservationMixin
{
    @Inject(method="shouldFinish",at=@At("RETURN"),require=1,cancellable=false)
    private static void admission(EntityAIWorkFarmer ai,boolean pending,boolean admitted,CallbackInfoReturnable<Boolean> result)
    {PreparedFarmerDumpObservation.admission(ai,pending,admitted,result.getReturnValueZ());}

    @Inject(method="storage",at=@At("RETURN"),require=1,cancellable=false)
    private static void storage(IColony colony,ServerLevel level,BuildingFarmer farm,CallbackInfoReturnable<Boolean> result)
    {PreparedFarmerDumpObservation.check("storage",farm.getID(),result.getReturnValueZ());}

    @Inject(method="surplus",at=@At("RETURN"),require=1,cancellable=false)
    private static void surplus(BuildingFarmer farm,JobFarmer job,ServerLevel level,CallbackInfoReturnable<Boolean> result)
    {PreparedFarmerDumpObservation.check("nativeSurplus",farm.getID(),result.getReturnValueZ());}

    @Inject(method="allowed",at=@At("RETURN"),require=1,cancellable=false)
    private static void allowed(IColony colony,ServerLevel level,BlockPos at,CallbackInfoReturnable<Boolean> result)
    {PreparedFarmerDumpObservation.check("allowed",at,result.getReturnValueZ());}
}
