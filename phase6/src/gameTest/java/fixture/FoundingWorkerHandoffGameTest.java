package fixture;

import com.backwards.colonyautopilot.ColonySettings;
import com.backwards.colonyautopilot.FoundingFood;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.requestsystem.requestable.Stack;
import com.minecolonies.api.entity.ai.statemachine.states.AIWorkerState;
import com.minecolonies.api.entity.citizen.AbstractEntityCitizen;
import com.minecolonies.core.colony.buildings.modules.BuildingModules;
import com.minecolonies.core.colony.jobs.JobBuilder;
import com.minecolonies.core.tileentities.TileEntityRack;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** Funded native dispatch boundary; the continued colony replay covers actual journeys. */
@GameTestHolder("colonyautopilot_founder_recovery")
@PrefixGameTestTemplate(false)
public final class FoundingWorkerHandoffGameTest
{
    @GameTest(template="colony", batch="founding_worker_handoff_pause", timeoutTicks=160)
    public static void activeNativeJobYieldsPaidMovementAndResumesAfterAutopilotPause(final GameTestHelper test) throws Exception
    {
        handoff(test, true);
    }

    @GameTest(template="colony", batch="founding_worker_handoff_cancel", timeoutTicks=160)
    public static void cancellingMovementResumesSameNativeJobWithoutReplacingItsPaidWork(final GameTestHelper test) throws Exception
    {
        handoff(test, false);
    }

    private static void handoff(final GameTestHelper test, final boolean pause) throws Exception
    {
        final var scene = FoundingTableGameTest.builderTripScene(test);
        final var level = test.getLevel();
        final long oldDay = level.getDayTime();
        try
        {
            level.setDayTime(2400);
            final var actor = scene.actor();
            // Keep world/path updates outside this dispatch boundary control.
            // We invoke the real native job tick; no replacement AI is installed.
            actor.setNoAi(true);
            scene.person().setSaturation(6);
            actor.setPos(Vec3.atBottomCenterOf(scene.hall().getID().south(8)));
            final var job = (JobBuilder) scene.person().getJob();
            final var order = scene.builder().getWorkOrder();
            final var resources = scene.builder().getModule(BuildingModules.BUILDING_RESOURCES);
            resources.addNeededResource(new ItemStack(Items.COBBLESTONE), 16);
            final var root = scene.builder().createRequest(scene.person(), new Stack(new ItemStack(Items.DIAMOND), 1, 1), false);
            final var request = scene.colony().getRequestManager().getRequestForToken(root);
            test.assertTrue(request != null && scene.builder().hasOpenSyncRequest(scene.person()),
                "The native working job needs its own real unresolved request for the resume control");

            final var source = ((TileEntityRack) level.getBlockEntity(scene.hall().getID())).getInventory();
            final var bag = scene.person().getInventory();
            source.setStackInSlot(0, new ItemStack(Items.COBBLESTONE, 8));
            final var paid = source.extractItem(0, 8, false);
            test.assertTrue(paid.getCount() == 8 && bag.insertItem(0, paid.copy(), false).isEmpty(),
                "The boundary fixture must physically move its finite paid cargo into the worker");
            method("FoundingTimber", "markCollectedSupply", AbstractEntityCitizen.class, ItemStack.class).invoke(null, actor, paid);

            // A native state transition is fixture setup, not simulated progress.
            // With no handoff the real checkIfNeedsItem event advances this active
            // state to NEEDS_ITEM; the request itself stays unresolved throughout.
            FoundingTableGameTest.builderTripState(test, scene, AIWorkerState.START_WORKING);
            final var ai = job.getWorkerAI();
            final int actions = job.getActionsDone();
            final var requestState = request.getState();
            final var children = java.util.List.copyOf(request.getChildren());
            final var identity = actor.getPersistentData().getString("colonyautopilot:founding_log");
            final int paidCount = actor.getPersistentData().getInt("colonyautopilot:founding_cargo_count");
            method("FoundingFood", "walkForMeal", ServerLevel.class, AbstractEntityCitizen.class, BlockPos.class, BlockPos.class, boolean.class, boolean.class)
                .invoke(null, level, actor, scene.hall().getID(), scene.hall().getID(), true, false);
            test.assertTrue(FoundingFood.ownsMovement(actor) && FoundingFood.ownsMealMovement(actor),
                "A hungry native worker must hold a currently valid physical meal trip");

            for (int tick = 0; tick < 40; tick++) { ai.tick(); }
            test.assertTrue(ai.getState() == AIWorkerState.START_WORKING && job.getActionsDone() == actions,
                "An active native worker must not advance its state machine while a valid founding trip owns movement");
            test.assertTrue(scene.colony().getRequestManager().getRequestForToken(root) == request
                && request.getState() == requestState && java.util.List.copyOf(request.getChildren()).equals(children),
                "Yielding work must preserve the exact native request object, state and child identities");

            if (pause)
            {
                test.assertTrue(ColonySettings.set(scene.colony(), ColonySettings.key("strategy.mode"), "paused", "GameTest", false) == null,
                    "The actual Autopilot setting must accept the pause control");
            }
            else
            {
                // Explicitly cancel only the movement goal, without touching its
                // original native order, request, physical cargo or saved receipt.
                for (final var goal : java.util.List.copyOf(actor.goalSelector.getAvailableGoals()))
                {
                    if (goal.getGoal().getClass().getName().equals("com.backwards.colonyautopilot.FoundingFood$ForageTrip"))
                    { actor.goalSelector.removeGoal(goal.getGoal()); }
                }
            }
            test.assertTrue(!FoundingFood.ownsMovement(actor), "Releasing the founding trip must immediately restore native work authority");
            for (int tick = 0; tick < 40 && ai.getState() != AIWorkerState.NEEDS_ITEM; tick++) { ai.tick(); }
            test.assertTrue(ai.getState() == AIWorkerState.NEEDS_ITEM,
                "After movement releases, the same native AI must execute its actual request-wait transition again: " + ai.getState());
            test.assertTrue(scene.person().getJob() == job && scene.person().getWorkBuilding() == scene.builder()
                && scene.builder().getWorkOrder() == order && order.getClaimedBy().equals(scene.builder().getID())
                && scene.colony().getRequestManager().getRequestForToken(root) == request
                && request.getState() == requestState && java.util.List.copyOf(request.getChildren()).equals(children),
                "Resuming native work cannot replace employment, the claimed order, or its unresolved request tree");
            test.assertTrue(ItemStack.matches(bag.getStackInSlot(0), paid) && source.getStackInSlot(0).isEmpty()
                && actor.getPersistentData().getString("colonyautopilot:founding_log").equals(identity)
                && actor.getPersistentData().getInt("colonyautopilot:founding_cargo_count") == paidCount
                && job.getActionsDone() == actions && scene.person().getSaturation() == 6
                && scene.builder().getNeededResources().values().stream()
                    .anyMatch(line -> line.getItemStack().is(Items.COBBLESTONE) && line.getAmount() == 16),
                "Movement handoff must preserve real cargo, its receipt, the bill and production counter without paying or feeding remotely");
            test.succeed();
        }
        finally
        {
            IColonyManager.getInstance().deleteColonyByWorld(scene.colony().getID(), false, level);
            level.setDayTime(oldDay);
        }
    }

    private static java.lang.reflect.Method method(final String owner, final String name, final Class<?>... parameters) throws Exception
    {
        final var method = Class.forName("com.backwards.colonyautopilot." + owner).getDeclaredMethod(name, parameters);
        method.setAccessible(true);
        return method;
    }
}
