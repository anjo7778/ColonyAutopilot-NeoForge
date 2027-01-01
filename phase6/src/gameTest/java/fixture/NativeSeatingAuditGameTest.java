// GPL-3.0. Native seating attribution and strict movement denial controls.
package fixture;

import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.core.entity.other.SittingEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("colonyautopilot_seating_audit")
@PrefixGameTestTemplate(false)
public final class NativeSeatingAuditGameTest
{
    @GameTest(template="colony",batch="seating_continuous",timeoutTicks=100)
    public static void actualNativeMountHasContinuousObservationsAndSeparateAccounting(GameTestHelper test)
    {
        var scene=FoundingTableGameTest.builderTripScene(test);
        var actor=scene.actor();
        test.getLevel().setDayTime(6000);
        final var job=scene.person().getJob();
        final var audit=FoundingMovementAudit.start(test,scene.colony(),true);
        final int[] phase={0};
        audit.onObservedTick(observed->{
            if(phase[0]++==0)
            {
                var source=actor.position();
                var seatBlock=BlockPos.containing(source).east(2);
                test.getLevel().setBlockAndUpdate(seatBlock,Blocks.SPRUCE_SLAB.defaultBlockState());
                actor.getNavigation().stop();actor.setDeltaMovement(Vec3.ZERO);
                test.assertTrue(SittingEntity.sitDown(seatBlock,actor,100),"Native seating must create its actual passenger entity");
                ((SittingEntity)actor.getVehicle()).positionRider(actor);
                test.assertTrue(!FoundingMovementAudit.ordinaryStep(actor.position().subtract(source),0),
                    "The regression must exercise a native seating adjustment beyond the original walking limit");
                return;
            }
            try
            {
                test.assertTrue(observed.nativeSeatMounts()==1 && scene.person().getJob()==job,
                    "Exactly one genuine native seating adjustment must be recorded without a gap, replacement or employment change");
                observed.finish();test.succeed();
            }
            finally{IColonyManager.getInstance().deleteColonyByWorld(scene.colony().getID(),false,test.getLevel());}
        });
    }

    @GameTest(template="colony",batch="seating_remote_denial")
    public static void remoteNativeSeatStillFailsTheMovementDecision(GameTestHelper test)
    {
        var scene=FoundingTableGameTest.builderTripScene(test);
        try
        {
            var actor=scene.actor();var before=actor.position();var seatBlock=actor.blockPosition().east(20);
            test.assertTrue(SittingEntity.sitDown(seatBlock,actor,100),"Remote denial must exercise the actual native method");
            ((SittingEntity)actor.getVehicle()).positionRider(actor);
            test.assertTrue(!FoundingMovementAudit.ordinaryStep(actor.position().subtract(before),0)
                && !NativeSeatingObservation.consumeMount(actor,before,Vec3.ZERO,test.getLevel().getGameTime()),
                "Native mounting must not excuse travel to a seat that was never reached locally");
            test.succeed();
        }
        finally{IColonyManager.getInstance().deleteColonyByWorld(scene.colony().getID(),false,test.getLevel());}
    }

    @GameTest(template="colony",batch="seating_direct_denial")
    public static void directPositionChangeAndReusedReceiptRemainDenied(GameTestHelper test)
    {
        var scene=FoundingTableGameTest.builderTripScene(test);
        try
        {
            var actor=scene.actor();var before=actor.position();actor.setPos(before.add(2,0,0));
            test.assertTrue(!FoundingMovementAudit.ordinaryStep(actor.position().subtract(before),0)
                && !NativeSeatingObservation.consumeMount(actor,before,Vec3.ZERO,test.getLevel().getGameTime()),
                "A direct position change has no genuine native mount receipt");
            before=actor.position();var seatBlock=actor.blockPosition().east(2);
            test.assertTrue(SittingEntity.sitDown(seatBlock,actor,100),"The reuse control must create a genuine local seat");
            ((SittingEntity)actor.getVehicle()).positionRider(actor);
            test.assertTrue(NativeSeatingObservation.consumeMount(actor,before,Vec3.ZERO,test.getLevel().getGameTime()),
                "The actual local native mount must be recognized once");
            test.assertTrue(!NativeSeatingObservation.consumeMount(actor,before,Vec3.ZERO,test.getLevel().getGameTime()),
                "A consumed native mount receipt cannot excuse a second jump");
            test.succeed();
        }
        finally{IColonyManager.getInstance().deleteColonyByWorld(scene.colony().getID(),false,test.getLevel());}
    }

    @GameTest(template="colony",batch="seating_moved_denial")
    public static void movingTheSeatCannotHideAnAdditionalJump(GameTestHelper test)
    {
        var scene=FoundingTableGameTest.builderTripScene(test);
        try
        {
            var actor=scene.actor();var before=actor.position();var seatBlock=actor.blockPosition().east(2);
            test.assertTrue(SittingEntity.sitDown(seatBlock,actor,100),"Moved-seat denial must start with a genuine native mount");
            var seat=(SittingEntity)actor.getVehicle();seat.setPos(seat.position().add(2,0,0));seat.positionRider(actor);
            test.assertTrue(!FoundingMovementAudit.ordinaryStep(actor.position().subtract(before),0)
                && !NativeSeatingObservation.consumeMount(actor,before,Vec3.ZERO,test.getLevel().getGameTime()),
                "A seat moved after the observed native mount is not the original animation endpoint");
            test.succeed();
        }
        finally{IColonyManager.getInstance().deleteColonyByWorld(scene.colony().getID(),false,test.getLevel());}
    }
}
