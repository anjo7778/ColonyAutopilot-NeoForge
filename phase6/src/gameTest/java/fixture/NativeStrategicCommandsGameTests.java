// GPL-3.0. This fixture is loaded only by the headless GameTest run.
package fixture;

import com.ldtteam.structurize.storage.StructurePacks;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.permissions.Action;
import com.minecolonies.api.items.component.ColonyId;
import com.backwards.colonyautopilot.net.DashboardPayloads;
import io.netty.buffer.Unpooled;
import com.mojang.authlib.GameProfile;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.commands.CommandSource;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@GameTestHolder("colonyautopilot_emergency")
@PrefixGameTestTemplate(false)
public final class NativeStrategicCommandsGameTests
{
    @GameTest(template = "colony", batch = "native_strategy_permissions", timeoutTicks = 300)
    public static void nativeColonyPermissionsControlStrategyCommands(final GameTestHelper test)
    {
        final String pack = "Caledonia";
        if (StructurePacks.getStructurePack(pack) == null)
        {
            test.runAfterDelay(10, () -> nativeColonyPermissionsControlStrategyCommands(test));
            return;
        }
        final var level = test.getLevel();
        final var center = test.absolutePos(new BlockPos(3, 1, 3));
        final var owner = FakePlayerFactory.get(level,
          new GameProfile(UUID.fromString("5e48ae8f-fdd7-43df-8889-6cf81fb72a01"), "StrategyOwner"));
        owner.setPos(center.getX() + 0.5, center.getY(), center.getZ() + 0.5);
        final var colonies = IColonyManager.getInstance();
        final var colony = colonies.createColony(level, center, owner, "Disposable strategy permissions", pack);
        test.assertTrue(colony != null, "Could not create the disposable command colony");
        try
        {
            final var reader = FakePlayerFactory.get(level,
              new GameProfile(UUID.fromString("d6c1958f-22a4-4b2a-9fa5-eaac984a0483"), "StrategyReader"));
            final var visitor = FakePlayerFactory.get(level,
              new GameProfile(UUID.fromString("926afa66-f818-418c-8e3c-bf39e643d1ba"), "StrategyVisitor"));
            final var permissions = colony.getPermissions();
            final var friend = permissions.getRankFriend();
            permissions.setPermission(friend, Action.ACCESS_HUTS, true);
            permissions.setPermission(friend, Action.MANAGE_HUTS, false);
            permissions.setPermission(permissions.getRankNeutral(), Action.ACCESS_HUTS, false);
            permissions.setPermission(permissions.getRankNeutral(), Action.MANAGE_HUTS, false);
            permissions.addPlayer(reader.getGameProfile(), friend);
            test.assertTrue(permissions.hasPermission(reader, Action.ACCESS_HUTS) && !permissions.hasPermission(reader, Action.MANAGE_HUTS),
              "The native reader fixture did not have read-only access");

            final String id = " " + colony.getID();
            final var feedback = new Feedback();
            final var readSource = source(test, reader, 0, center, feedback);
            test.assertTrue(run(readSource, "strategy") == 1 && feedback.contains("strategy proposals"),
              "A reader within the colony could not list strategy proposals");
            test.assertTrue(run(readSource, "strategy history" + id) == 1 && feedback.contains("strategy history"),
              "A reader with Access Huts could not read strategy history by colony ID");
            test.assertTrue(run(readSource, "strategy approve unknown-proposal" + id) == 0 && feedback.contains("Manage Huts"),
              "A read-only member passed the strategy approval permission gate");
            test.assertTrue(run(readSource, "strategy revoke unknown-proposal" + id) == 0 && feedback.contains("Manage Huts"),
              "A read-only member passed the strategy revocation permission gate");
            test.assertTrue(run(source(test, visitor, 0, center, feedback), "strategy list" + id) == 0 && feedback.contains("Access Huts"),
              "An unrelated player bypassed the strategy read permission gate");

            final var manageSource = source(test, owner, 0, center, feedback);
            test.assertTrue(permissions.hasPermission(owner, Action.MANAGE_HUTS) && !manageSource.stack().hasPermission(2),
              "The native owner fixture did not have Manage Huts independently of operator permissions");
            test.assertTrue(run(manageSource, "strategy approve unknown-proposal" + id) == 0 && !feedback.contains("Manage Huts"),
              "The colony owner could not reach proposal validation without operator permissions");
            test.assertTrue(run(manageSource, "strategy revoke unknown-proposal" + id) == 0 && feedback.contains("No pending approval"),
              "The colony owner could not reach strategy revocation without operator permissions");
            final var console = source(test, null, 2, center, feedback);
            test.assertTrue(run(console, "strategy list" + id) == 1 && feedback.contains("strategy proposals"),
              "The operator console did not resolve the colony by ID");
            test.assertTrue(run(console, "strategy revoke unknown-proposal" + id) == 0 && feedback.contains("No pending approval"),
              "The operator console could not reach strategy revocation");
            verifyDashboard(test, colony, owner, reader, visitor, center, feedback);
            test.succeed();
        }
        finally
        {
            colonies.deleteColonyByWorld(colony.getID(), false, level);
        }
    }

    private static void verifyDashboard(final GameTestHelper test, final com.minecolonies.api.colony.IColony colony, final ServerPlayer owner,
      final ServerPlayer reader, final ServerPlayer visitor, final BlockPos center, final Feedback feedback)
    {
        final ColonyId id = new ColonyId(colony.getID(), colony.getDimension());
        final var invalid = new DashboardPayloads.DashboardAction(id, "resume", "unknown-proposal");
        final var visitorResult = dashboardReply(visitor, id, invalid);
        test.assertTrue(!visitorResult.allowed() && visitorResult.data().sections().isEmpty() && visitorResult.history().isEmpty(),
          "An unrelated player received private dashboard data");
        final var readerResult = dashboardReply(reader, id, invalid);
        test.assertTrue(readerResult.allowed() && !readerResult.canEdit() && readerResult.feedback().contains("Manage Huts")
            && readerResult.data().sections().size() == 6, "Dashboard read and edit permissions were not kept separate");
        final var wire = new RegistryFriendlyByteBuf(Unpooled.buffer(), test.getLevel().registryAccess());
        try
        {
            DashboardPayloads.DashboardAction.CODEC.encode(wire, invalid);
            test.assertTrue(invalid.equals(DashboardPayloads.DashboardAction.CODEC.decode(wire)) && !wire.isReadable(), "Dashboard action did not round trip");
            wire.clear();
            DashboardPayloads.DashboardSnapshot.CODEC.encode(wire, readerResult);
            test.assertTrue(readerResult.equals(DashboardPayloads.DashboardSnapshot.CODEC.decode(wire)) && !wire.isReadable(), "Authorized native snapshot did not round trip");
            wire.clear();
            DashboardPayloads.DashboardSnapshot.CODEC.encode(wire, visitorResult);
            test.assertTrue(visitorResult.equals(DashboardPayloads.DashboardSnapshot.CODEC.decode(wire)) && !wire.isReadable(), "Denied snapshot did not round trip");
        }
        finally
        {
            wire.release();
        }
        final var ownerResult = dashboardReply(owner, id, invalid);
        test.assertTrue(ownerResult.canEdit() && ownerResult.feedback().contains("has not been rejected"), "Dashboard owner did not reach action validation");
        test.assertTrue(run(source(test, reader, 0, center, feedback), "dashboard " + id.id()) == 1 && feedback.contains("Population"),
          "An authorized reader did not receive the dashboard fallback");
        test.assertTrue(run(source(test, visitor, 0, center, feedback), "dashboard " + id.id()) == 0 && feedback.contains("Access Huts"),
          "An unrelated player opened the textual dashboard");
        final String site = center.getX() + " " + center.getY() + " " + center.getZ();
        final String command = "dashboard plot set minecolonies:blockhutlumberjack " + site;
        test.assertTrue(run(source(test, reader, 0, center, feedback), command) == 0 && feedback.contains("Manage Huts"),
          "A read-only member set a plot override");
        test.assertTrue(run(source(test, owner, 0, center, feedback), command) == 1 && feedback.contains("Saved the plot"),
          "The owner could not set an exact plot override");
        test.assertTrue(run(source(test, owner, 0, center, feedback), "dashboard plot clear minecolonies:blockhutlumberjack") == 1,
          "An authorized manager could not clear the plot override");
        test.assertTrue(dashboardReply(owner, id, null).history().stream().anyMatch(row -> row.contains("cleared the selected plot")),
          "The dashboard did not record or return the player's tactical decision");
    }

    private static DashboardPayloads.DashboardSnapshot dashboardReply(final ServerPlayer player, final ColonyId id,
      final DashboardPayloads.DashboardAction action)
    {
        try
        {
            final var reply = DashboardPayloads.class.getDeclaredMethod("reply", ServerPlayer.class, ColonyId.class, DashboardPayloads.DashboardAction.class);
            reply.setAccessible(true);
            return (DashboardPayloads.DashboardSnapshot) reply.invoke(null, player, id, action);
        }
        catch (final ReflectiveOperationException failure)
        {
            throw new IllegalStateException("Dashboard reply could not be evaluated", failure);
        }
    }

    private record TestSource(CommandSourceStack stack, Feedback feedback) {}

    private static TestSource source(final GameTestHelper test, final ServerPlayer player, final int permission,
      final BlockPos center, final Feedback feedback)
    {
        final var level = test.getLevel();
        final var source = level.getServer().createCommandSourceStack().withLevel(level).withSource(feedback).withPosition(Vec3.atCenterOf(center));
        return new TestSource((player == null ? source : source.withEntity(player)).withPermission(permission), feedback);
    }

    private static int run(final TestSource source, final String command)
    {
        source.feedback().messages.clear();
        try
        {
            return source.stack().getServer().getCommands().getDispatcher().execute("colonyautopilot " + command, source.stack());
        }
        catch (final CommandSyntaxException e)
        {
            throw new IllegalStateException("The native strategy command did not parse: " + command, e);
        }
    }

    private static final class Feedback implements CommandSource
    {
        private final List<String> messages = new ArrayList<>();

        boolean contains(final String expected)
        {
            return messages.stream().anyMatch(text -> text.contains(expected));
        }

        @Override public void sendSystemMessage(final Component message) { messages.add(message.getString()); }
        @Override public boolean acceptsSuccess() { return true; }
        @Override public boolean acceptsFailure() { return true; }
        @Override public boolean shouldInformAdmins() { return false; }
    }
}
