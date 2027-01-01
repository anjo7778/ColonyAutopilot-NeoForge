package fixture.mixin;

import com.minecolonies.api.entity.citizen.AbstractEntityCitizen;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Test-only attribution for a strict movement failure; never changes a position or assertion. */
@Mixin(Entity.class)
abstract class FoundingMovementCauseMixin {


    @Inject(method="setPosRaw(DDD)V",at=@At("HEAD"))
    private void colonyautopilot$traceUnexpectedPosition(double x,double y,double z,CallbackInfo callback) {
        if(!Boolean.getBoolean("colonyautopilot.fixture.foundingNoTeleport")
            || !((Object)this instanceof AbstractEntityCitizen actor) || actor.level().isClientSide
            || actor.getCitizenData()==null || actor.tickCount<5){return;}
        double dx=x-actor.getX(),dy=y-actor.getY(),dz=z-actor.getZ();
        if(dx*dx+dz*dz<=0.25 && Math.abs(dy)<=1.5){return;}
        var calls=StackWalker.getInstance().walk(frames->frames.limit(18)
            .map(frame->frame.getClassName()+"."+frame.getMethodName()+":"+frame.getLineNumber()).toList());
        if (calls.stream().anyMatch(call -> call.startsWith("net.minecraft.world.entity.Entity.dismountTo:"))
              && calls.stream().anyMatch(call -> call.startsWith("net.minecraft.world.entity.LivingEntity.dismountVehicle:"))
              && calls.stream().anyMatch(call -> call.startsWith("dev.colonyoverhaul.civilian.CivilianLeisure.cancel:"))) {
            fixture.NativeSeatingObservation.leisureExit(actor, new net.minecraft.world.phys.Vec3(x,y,z));
        }
        com.mojang.logging.LogUtils.getLogger().info(
            "FOUNDING_MOVEMENT_CAUSE tick={} citizen={} from={} to=({}, {}, {}) asleep={} pose={} calls={}",
            actor.level().getGameTime(),actor.getCitizenData().getId(),actor.position(),x,y,z,
            actor.getCitizenData().isAsleep(),actor.getPose(),calls);
    }
}
