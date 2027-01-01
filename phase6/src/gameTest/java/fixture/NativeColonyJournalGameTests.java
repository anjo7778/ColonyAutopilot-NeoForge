// GPL-3.0. This fixture is loaded only by the headless GameTest run.
package fixture;

import com.backwards.colonyautopilot.ColonyJournal;
import com.backwards.colonyautopilot.ColonySettings;
import com.ldtteam.structurize.storage.StructurePacks;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.permissions.Action;
import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@GameTestHolder("colonyautopilot_emergency")
@PrefixGameTestTemplate(false)
public final class NativeColonyJournalGameTests
{
    @GameTest(template = "colony", batch = "native_dashboard_notices", timeoutTicks = 800)
    public static void dashboardSendsGroupedChatToAuthorizedColonyManagers(final GameTestHelper test)
    {
        final String pack = "Caledonia";
        if (StructurePacks.getStructurePack(pack) == null)
        {
            test.runAfterDelay(10, () -> dashboardSendsGroupedChatToAuthorizedColonyManagers(test));
            return;
        }
        final var level = test.getLevel();
        final var center = test.absolutePos(new BlockPos(3, 1, 3));
        final var owner = new ChatCapture(level, "1cfe5407-bc63-4bac-b773-dad01febda5d", "JournalManager");
        final var visitor = new ChatCapture(level, "3766066a-c583-4336-afc3-c1c5416bba83", "JournalVisitor");
        owner.setPos(center.getX() + 0.5, center.getY(), center.getZ() + 0.5);
        final var manager = IColonyManager.getInstance();
        final var colony = manager.createColony(level, center, owner, "Disposable dashboard notices", pack);
        test.assertTrue(colony != null, "Could not create the native notification colony");
        final var list = level.getServer().getPlayerList();
        boolean retained = false;
        try
        {
            final var permissions = colony.getPermissions();
            permissions.setPermission(permissions.getRankNeutral(), Action.MANAGE_HUTS, false);
            test.assertTrue(permissions.hasPermission(owner, Action.MANAGE_HUTS) && !permissions.hasPermission(visitor, Action.MANAGE_HUTS),
              "Native notification roles did not distinguish manager and visitor");
            setting(test, colony, "dashboard.notifications", "true");
            setting(test, colony, "dashboard.notificationIntervalSeconds", "60");
            setting(test, colony, "strategy.policy", "defensive");
            setting(test, colony, "strategy.mode", "paused");
            setting(test, colony, "strategy.placementPriority", "80");
            setting(test, colony, "strategy.researchPriority", "80");

            // A test-only roster override exists only during a synchronous dispatcher call. Native player login and
            // colony processing never see these connections.
            final Class<?> dispatchType = Class.forName("com.backwards.colonyautopilot.ColonyJournal$Notices");
            final var constructor = dispatchType.getDeclaredConstructor();
            constructor.setAccessible(true);
            final var tick = dispatchType.getDeclaredMethod("tick", net.neoforged.neoforge.event.tick.ServerTickEvent.Post.class);
            tick.setAccessible(true);
            final List<ServerPlayer> online = roster(list);
            dispatch(level, online, List.of(owner, visitor), constructor, tick);
            test.runAfterDelay(225, () -> {
                try
                {
                    setting(test, colony, "strategy.roadsPriority", "70");
                    dispatch(level, online, List.of(owner, visitor), constructor, tick);
                    final var managerChat = owner.notices;
                    test.assertTrue(managerChat.size() == 1, "Expected exactly one grouped notice for the native manager: " + managerChat);
                    test.assertTrue(managerChat.getFirst().contains("strategy.researchPriority changed")
                        && managerChat.getFirst().contains("1 further update"), "Chat did not summarize the bounded group: " + managerChat);
                    test.assertTrue(visitor.notices.isEmpty(), "An unrelated player received the colony's strategic changes");
                    test.assertTrue(owner.marked, "Core notices must carry the explicit translation marker used by the mute setting");
                    test.assertTrue(ColonyJournal.history(colony).stream().anyMatch(row -> row.contains("strategy.policy changed")),
                      "The history lost the oldest event omitted by grouped chat");
                    test.succeed();
                }
                catch (final ReflectiveOperationException failure)
                {
                    throw new IllegalStateException("Could not replay dashboard notification dispatch", failure);
                }
                finally
                {
                    manager.deleteColonyByWorld(colony.getID(), false, level);
                }
            });
            retained = true;
        }
        catch (final ReflectiveOperationException failure)
        {
            throw new IllegalStateException("Could not stage disposable notification recipients", failure);
        }
        finally
        {
            if (!retained)
            {
                manager.deleteColonyByWorld(colony.getID(), false, level);
            }
        }
    }

    private static void dispatch(final ServerLevel level, final List<ServerPlayer> roster, final List<ServerPlayer> recipients,
      final java.lang.reflect.Constructor<?> constructor, final java.lang.reflect.Method tick) throws ReflectiveOperationException
    {
        final Object dispatcher = constructor.newInstance();
        final var event = new net.neoforged.neoforge.event.tick.ServerTickEvent.Post(() -> true, level.getServer());
        roster.addAll(recipients);
        try
        {
            final int turns = IColonyManager.getInstance().getAllColonies().size();
            for (int i = 0; i < turns; i++)
            {
                tick.invoke(dispatcher, event);
            }
        }
        finally
        {
            roster.removeAll(recipients);
        }
    }

    @SuppressWarnings("unchecked")
    private static List<ServerPlayer> roster(final PlayerList list) throws ReflectiveOperationException
    {
        final Field field = PlayerList.class.getDeclaredField("players");
        field.setAccessible(true);
        return (List<ServerPlayer>) field.get(list);
    }

    private static void setting(final GameTestHelper test, final com.minecolonies.api.colony.IColony colony, final String key, final String value)
    {
        final String error = ColonySettings.set(colony, ColonySettings.key(key), value, "GameTest", false);
        test.assertTrue(error == null, "Could not set " + key + ": " + error);
    }

    private static final class ChatCapture extends FakePlayer
    {
        final List<String> notices = new ArrayList<>();
        boolean marked;

        ChatCapture(final ServerLevel level, final String id, final String name)
        {
            super(level, new GameProfile(UUID.fromString(id), name));
        }

        @Override
        public void sendSystemMessage(final Component message)
        {
            if (message.getString().startsWith("[Disposable dashboard notices Autopilot]"))
            {
                notices.add(message.getString());
                marked = message.getContents() instanceof net.minecraft.network.chat.contents.TranslatableContents contents
                  && contents.getKey().equals("colonyautopilot.journal.notice");
            }
        }
    }
}
