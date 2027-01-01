// GPL-3.0. Actual native wake-up attribution and denial controls.
package fixture;

import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.core.entity.citizen.citizenhandlers.CitizenSleepHandler;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("colonyautopilot_seating_audit")
@PrefixGameTestTemplate(false)
public final class NativeBedAuditGameTest
{
    private static CitizenSleepHandler sleep(final GameTestHelper test, final FoundingTableGameTest.BuilderTripScene scene)
    {
        final var bed = scene.actor().blockPosition();
        for (final var pos : BlockPos.betweenClosed(bed.offset(-4, -1, -4), bed.offset(4, -1, 4)))
        {
            test.getLevel().setBlockAndUpdate(pos, Blocks.STONE.defaultBlockState());
        }
        for (final var pos : BlockPos.betweenClosed(bed.offset(-1, 0, -1), bed.offset(1, 1, 1)))
        {
            if (!pos.equals(bed) && !pos.equals(bed.west()) && !pos.equals(bed.above()) && !pos.equals(bed.west().above()))
            {
                test.getLevel().setBlockAndUpdate(pos, Blocks.STONE.defaultBlockState());
            }
        }
        final var state = Blocks.RED_BED.defaultBlockState().setValue(BedBlock.FACING, Direction.EAST);
        test.getLevel().setBlockAndUpdate(bed.west(), state.setValue(BedBlock.PART, BedPart.FOOT));
        test.getLevel().setBlockAndUpdate(bed, state.setValue(BedBlock.PART, BedPart.HEAD));
        final var sleep = new CitizenSleepHandler(scene.actor());
        test.assertTrue(sleep.trySleep(bed), "The control must use a real native bed and native sleep handler");
        return sleep;
    }

    @GameTest(template="colony", batch="bed_native")
    public static void actualNativeWakeIsAttributedExactlyOnce(final GameTestHelper test)
    {
        final var scene = FoundingTableGameTest.builderTripScene(test);
        try
        {
            final var sleep = sleep(test, scene);
            final var before = scene.actor().position();
            final var job = scene.person().getJob();
            sleep.onWakeUp();
            test.assertTrue(!FoundingMovementAudit.ordinaryStep(scene.actor().position().subtract(before), 0),
              "The blocked bedside fixture must exercise a local wake-up displacement beyond the walking allowance");
            test.assertTrue(NativeBedObservation.consumeWake(scene.actor(), before, Vec3.ZERO, test.getLevel().getGameTime()),
              "The exact native bed wake-up must have an observation receipt");
            test.assertTrue(!NativeBedObservation.consumeWake(scene.actor(), before, Vec3.ZERO, test.getLevel().getGameTime())
              && scene.person().getJob() == job, "A native wake receipt is single-use and must not change employment");
            test.succeed();
        }
        finally { IColonyManager.getInstance().deleteColonyByWorld(scene.colony().getID(), false, test.getLevel()); }
    }

    @GameTest(template="colony", batch="bed_direct")
    public static void directBedsidePositionChangesHaveNoNativeWakeReceipt(final GameTestHelper test)
    {
        final var scene = FoundingTableGameTest.builderTripScene(test);
        try
        {
            sleep(test, scene);
            final var before = scene.actor().position();
            scene.actor().setPos(before.add(2, 0, 0));
            test.assertTrue(!NativeBedObservation.consumeWake(scene.actor(), before, Vec3.ZERO, test.getLevel().getGameTime()),
              "Being beside a real bed does not excuse an arbitrary position change");
            test.succeed();
        }
        finally { IColonyManager.getInstance().deleteColonyByWorld(scene.colony().getID(), false, test.getLevel()); }
    }

    @GameTest(template="colony", batch="bed_remote")
    public static void nativeWakeCannotExcuseRemoteBedTravel(final GameTestHelper test)
    {
        final var scene = FoundingTableGameTest.builderTripScene(test);
        try
        {
            final var sleep = sleep(test, scene);
            scene.actor().setPos(scene.actor().position().add(20, 0, 0));
            final var before = scene.actor().position();
            sleep.onWakeUp();
            test.assertTrue(!NativeBedObservation.consumeWake(scene.actor(), before, Vec3.ZERO, test.getLevel().getGameTime()),
              "The native call cannot excuse travel from a remote position to a saved bed");
            test.succeed();
        }
        finally { IColonyManager.getInstance().deleteColonyByWorld(scene.colony().getID(), false, test.getLevel()); }
    }

    @GameTest(template="colony", batch="bed_extra")
    public static void anExtraJumpAfterTheNativeWakeRemainsDenied(final GameTestHelper test)
    {
        final var scene = FoundingTableGameTest.builderTripScene(test);
        try
        {
            final var sleep = sleep(test, scene);
            final var before = scene.actor().position();
            sleep.onWakeUp();
            scene.actor().setPos(scene.actor().position().add(2, 0, 0));
            test.assertTrue(!NativeBedObservation.consumeWake(scene.actor(), before, Vec3.ZERO, test.getLevel().getGameTime()),
              "Only the observed native wake destination and ordinary subsequent motion may be attributed");
            test.succeed();
        }
        finally { IColonyManager.getInstance().deleteColonyByWorld(scene.colony().getID(), false, test.getLevel()); }
    }
}
