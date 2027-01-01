// GPL-3.0. This fixture runs only in the development GameTest world.
package fixture;

import com.backwards.colonyautopilot.LedgerFreshness;
import com.backwards.colonyautopilot.ColonyJournal;
import com.backwards.colonyautopilot.ColonySettings;
import com.backwards.colonyautopilot.PlanningGraph;
import com.backwards.colonyautopilot.net.DashboardPayloads;
import com.backwards.colonyautopilot.net.LedgerPayloads;
import com.backwards.colonyautopilot.net.LiveDashboardPayloads;
import com.ldtteam.structurize.storage.StructurePacks;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.permissions.Action;
import com.minecolonies.api.items.component.ColonyId;
import com.mojang.authlib.GameProfile;
import io.netty.buffer.Unpooled;
import io.netty.handler.codec.DecoderException;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("colonyautopilot_gametest")
@PrefixGameTestTemplate(false)
public final class LedgerAccessGameTests
{
    @GameTest(template = "colony", batch = "native_portable_ledger", timeoutTicks = 450)
    public static void nativePermissionsAndBoundedPayloadApplyAwayFromTownHall(final GameTestHelper test)
    {
        final String pack = "Caledonia";
        if (StructurePacks.getStructurePack(pack) == null)
        {
            test.runAfterDelay(10, () -> nativePermissionsAndBoundedPayloadApplyAwayFromTownHall(test));
            return;
        }
        final var level = test.getLevel();
        final var center = test.absolutePos(new BlockPos(6, 1, 6));
        final var owner = FakePlayerFactory.get(level,
          new GameProfile(UUID.fromString("d2fad45c-286b-4f7a-ae48-0c57ed26d7bf"), "LedgerOwner"));
        final var guest = FakePlayerFactory.get(level,
          new GameProfile(UUID.fromString("8c787572-64c4-4514-b3d5-4b2ba939f62c"), "LedgerGuest"));
        owner.setPos(center.getX() + 0.5, center.getY(), center.getZ() + 0.5);
        final var manager = IColonyManager.getInstance();
        final var colony = manager.createColony(level, center, owner, "Portable permissions test", pack);
        test.assertTrue(colony != null, "Could not create the disposable Ledger colony");
        try
        {
            final var neutral = colony.getPermissions().getRankNeutral();
            colony.getPermissions().setPermission(neutral, Action.ACCESS_HUTS, false);
            colony.getPermissions().setPermission(neutral, Action.MANAGE_HUTS, false);
            final var id = new ColonyId(colony.getID(), colony.getDimension());
            owner.setPos(center.getX() + 192.5, center.getY(), center.getZ() + 0.5);
            guest.setPos(owner.getX(), owner.getY(), owner.getZ());
            final int forcedChunks = level.getForcedChunks().size();
            final var choices = LedgerPayloads.class.getDeclaredMethod("choices", ServerPlayer.class);
            choices.setAccessible(true);
            final var reply = DashboardPayloads.class.getDeclaredMethod("reply", ServerPlayer.class, ColonyId.class,
              DashboardPayloads.DashboardAction.class);
            reply.setAccessible(true);
            final var roster = (LedgerPayloads.Choices) choices.invoke(null, owner);
            test.assertTrue(roster.colonies().stream().anyMatch(entry -> entry.colony().equals(id) && entry.loaded()),
              "A remote owner could not see the loaded colony");
            final var guestRoster = (LedgerPayloads.Choices) choices.invoke(null, guest);
            test.assertTrue(guestRoster.colonies().stream().noneMatch(entry -> entry.colony().equals(id)),
              "A guest saw the colony in the remote roster");
            final long dependencyTick = Math.max(0, level.getGameTime() - 33);
            final var dependencies = new PlanningGraph.Snapshot(dependencyTick, false, List.of(
              new PlanningGraph.Goal("ledger-fixture", "Test captured dependency observation", 1, "native")), Map.of());
            final var record = PlanningGraph.class.getDeclaredMethod("record", ServerLevel.class, int.class, PlanningGraph.Snapshot.class);
            record.setAccessible(true);
            record.invoke(null, level, colony.getID(), dependencies);
            final var ownerView = (DashboardPayloads.DashboardSnapshot) reply.invoke(null, owner, id, null);
            test.assertTrue(ownerView.canEdit(), "A remote owner lost existing Dashboard permissions");
            final var forged = new DashboardPayloads.DashboardAction(id, "resume", "unknown-proposal");
            final var guestView = (DashboardPayloads.DashboardSnapshot) reply.invoke(null, guest, id, forged);
            test.assertTrue(!guestView.allowed(), "A forged remote action bypassed colony permissions");
            verifyLiveObservation(test, owner, guest, id, (int) (level.getGameTime() - dependencyTick));
            test.assertTrue(level.getForcedChunks().size() == forcedChunks, "Viewing the Ledger forced additional chunks");

            final var wireCodec = LedgerPayloads.Choices.class.getDeclaredField("CODEC");
            wireCodec.setAccessible(true);
            @SuppressWarnings("unchecked")
            final var codec = (StreamCodec<RegistryFriendlyByteBuf, LedgerPayloads.Choices>) wireCodec.get(null);
            final var wire = new RegistryFriendlyByteBuf(Unpooled.buffer(), level.registryAccess());
            try
            {
                codec.encode(wire, roster);
                test.assertTrue(roster.equals(codec.decode(wire)) && !wire.isReadable(),
                  "The native colony roster did not survive the wire format");
                wire.clear();
                wire.writeVarInt(33);
                try
                {
                    codec.decode(wire);
                    test.fail("An oversized Ledger roster passed wire validation");
                }
                catch (final DecoderException expected) { test.succeed(); }
            }
            finally { wire.release(); }
        }
        catch (final ReflectiveOperationException failure)
        {
            throw new IllegalStateException("Could not exercise the native Ledger server path", failure);
        }
        finally { manager.deleteColonyByWorld(colony.getID(), false, level); }
    }

    private static void verifyLiveObservation(final GameTestHelper test, final ServerPlayer owner, final ServerPlayer guest,
      final ColonyId id, final int dependencyAge) throws ReflectiveOperationException
    {
        final var observe = LiveDashboardPayloads.class.getDeclaredMethod("observe", ServerPlayer.class, ColonyId.class,
          int.class, long.class, boolean.class);
        observe.setAccessible(true);
        final var live = (LiveDashboardPayloads.Revision) observe.invoke(null, owner, id, 4, 31L, true);
        test.assertTrue(live.snapshot().allowed() && live.observation().age(LedgerFreshness.Source.NATIVE) == 0
              && live.observation().age(LedgerFreshness.Source.DEPENDENCIES) == dependencyAge
              && live.observation().age(LedgerFreshness.Source.FORECAST) == -1,
          "The modern Ledger presented assembly time as the age of older or missing source data");
        final var denied = (LiveDashboardPayloads.Revision) observe.invoke(null, guest, id, 4, 32L, true);
        test.assertTrue(!denied.snapshot().allowed() && denied.observation().state() == LedgerFreshness.State.UNAVAILABLE
              && denied.observation().ages().isEmpty(),
          "A denied modern watch exposed retained authorized observations");

        final var observedPacket = Class.forName(LiveDashboardPayloads.class.getName() + "$ObservedRevision");
        final var constructor = observedPacket.getDeclaredConstructor(LiveDashboardPayloads.Revision.class);
        constructor.setAccessible(true);
        final var modern = constructor.newInstance(live);
        verifyWire(test, observedPacket, modern, modern);
        final var legacy = new LiveDashboardPayloads.Revision(live.nonce(), live.sequence(), live.sampleAge(), live.snapshot());
        verifyWire(test, LiveDashboardPayloads.Revision.class, live, legacy);
    }

    @GameTest(template = "colony", batch = "native_ledger_unload", timeoutTicks = 900)
    public static void authorizedLedgerRetainsUnloadedDataAndResamplesAfterReload(final GameTestHelper test)
    {
        final String pack = "Caledonia";
        if (StructurePacks.getStructurePack(pack) == null)
        {
            test.runAfterDelay(10, () -> authorizedLedgerRetainsUnloadedDataAndResamplesAfterReload(test));
            return;
        }
        final var level = test.getLevel();
        final BlockPos center = test.absolutePos(new BlockPos(166, 1, 166));
        final var chunk = new ChunkPos(center);
        final var owner = FakePlayerFactory.get(level,
          new GameProfile(UUID.fromString("1d69590c-3af0-4d32-9dba-9a9880a2f7d9"), "LedgerFarOwner"));
        owner.setPos(center.getX() + 0.5, center.getY(), center.getZ() + 0.5);
        test.assertTrue(level.setChunkForced(chunk.x, chunk.z, true), "The separate Ledger fixture chunk was already forced");
        IColony colony = null;
        try
        {
            level.getChunk(center);
            colony = IColonyManager.getInstance().createColony(level, center, owner, "Unloading Ledger test", pack);
            test.assertTrue(colony != null && level.isLoaded(center), "Could not create the separate loaded Ledger colony");
            owner.setPos(center.getX() - 192.5, center.getY(), center.getZ());
            final var id = new ColonyId(colony.getID(), colony.getDimension());
            final var loaded = observe(owner, id, 1);
            test.assertTrue(loaded.snapshot().allowed() && loaded.snapshot().canEdit() && loaded.observation().age(LedgerFreshness.Source.NATIVE) == 0,
              "Could not retain the original authorized loaded view");

            test.startSequence()
              .thenWaitUntil(() -> test.assertTrue(!level.isLoaded(center), "The released remote native colony chunk has not unloaded yet"))
              .thenExecute(() -> {
                  try
                  {
                      final int forced = level.getForcedChunks().size();
                      final var unloaded = observe(owner, id, 2);
                      test.assertTrue(unloaded.snapshot().allowed() && !unloaded.snapshot().canEdit()
                            && unloaded.snapshot().data().equals(loaded.snapshot().data())
                            && unloaded.observation().state() == LedgerFreshness.State.UNLOADED
                            && unloaded.observation().age(LedgerFreshness.Source.NATIVE) > 0,
                        "The unloaded Ledger did not retain the authorized last physical view as read-only");
                      test.assertTrue(!level.isLoaded(center) && level.getForcedChunks().size() == forced,
                        "A read-only remote Ledger forced its unloaded colony chunk");

                      level.setChunkForced(chunk.x, chunk.z, true);
                      level.getChunk(center);
                      final var reloaded = observe(owner, id, 3);
                      test.assertTrue(reloaded.snapshot().canEdit() && reloaded.observation().state() != LedgerFreshness.State.UNLOADED
                            && reloaded.observation().age(LedgerFreshness.Source.NATIVE) == 0,
                        "The reloaded Ledger did not refresh native evidence");
                  }
                  finally
                  {
                      IColonyManager.getInstance().deleteColonyByWorld(id.id(), false, level);
                      level.setChunkForced(chunk.x, chunk.z, false);
                  }
              })
              .thenSucceed();
        }
        catch (final RuntimeException failure)
        {
            if (colony != null) { IColonyManager.getInstance().deleteColonyByWorld(colony.getID(), false, level); }
            throw failure;
        }
        finally { level.setChunkForced(chunk.x, chunk.z, false); }
    }

    private static LiveDashboardPayloads.Revision observe(final ServerPlayer owner, final ColonyId id, final long sequence)
    {
        try
        {
            final var observe = LiveDashboardPayloads.class.getDeclaredMethod("observe", ServerPlayer.class, ColonyId.class,
              int.class, long.class, boolean.class);
            observe.setAccessible(true);
            return (LiveDashboardPayloads.Revision) observe.invoke(null, owner, id, 41, sequence, true);
        }
        catch (final ReflectiveOperationException failure)
        {
            throw new IllegalStateException("Could not read the native Ledger observer", failure);
        }
    }

    @GameTest(template = "colony", batch = "native_incident_isolation", timeoutTicks = 1100)
    public static void overlappingNativeWarningsRecoverIndependently(final GameTestHelper test)
    {
        final String pack = "Caledonia";
        if (StructurePacks.getStructurePack(pack) == null)
        {
            test.runAfterDelay(10, () -> overlappingNativeWarningsRecoverIndependently(test));
            return;
        }
        final var level = test.getLevel();
        final var manager = IColonyManager.getInstance();
        final var center = test.absolutePos(new BlockPos(6, 1, 6));
        final var neighbor = center.offset(560, 0, 560);
        final var chunk = new ChunkPos(neighbor);
        final var owner = FakePlayerFactory.get(level, new GameProfile(UUID.fromString("2e24ce95-48a7-439b-8f22-3754f710744e"), "WarningOwner"));
        final var otherOwner = FakePlayerFactory.get(level, new GameProfile(UUID.fromString("3ea77bed-1745-4a85-845d-22c9927e525f"), "OtherWarningOwner"));
        owner.setPos(center.getX() + 0.5, center.getY(), center.getZ() + 0.5);
        otherOwner.setPos(neighbor.getX() + 0.5, neighbor.getY(), neighbor.getZ() + 0.5);
        final boolean ownTicket = level.setChunkForced(chunk.x, chunk.z, true);
        level.getChunk(neighbor);
        final var first = manager.createColony(level, center, owner, "First native warning", pack);
        final var second = manager.createColony(level, neighbor, otherOwner, "Second native warning", pack);
        final Runnable cleanup = () -> {
            if (first != null) { manager.deleteColonyByWorld(first.getID(), false, level); }
            if (second != null) { manager.deleteColonyByWorld(second.getID(), false, level); }
            if (ownTicket) { level.setChunkForced(chunk.x, chunk.z, false); }
        };
        boolean scheduled = false;
        try
        {
            test.assertTrue(first != null && second != null, "Could not stage both loaded native colonies");
            for (final var colony : List.of(first, second))
            {
                test.assertTrue(ColonySettings.set(colony, ColonySettings.key("planning.emergencyManagement"), "true", "GameTest", false) == null,
                  "Could not enable observation for one native colony");
            }
            final var firstId = new ColonyId(first.getID(), first.getDimension());
            final var secondId = new ColonyId(second.getID(), second.getDimension());
            test.assertTrue(!mentionsNativeWarning(observe(owner, firstId, 1)) && !mentionsNativeWarning(observe(otherOwner, secondId, 1)),
              "The initial Ledger observations already showed a warning");
            first.getRaiderManager().setPassThroughRaid();
            final long firstStarted = level.getGameTime();
            test.startSequence()
              .thenWaitUntil(() -> {
                  test.assertTrue(confirmedWarning(first), "The first warning has not been journaled");
                  test.assertTrue(level.getGameTime() - firstStarted <= 105 && !confirmedWarning(second)
                      && mentionsNativeWarning(observe(owner, firstId, 2)) && !mentionsNativeWarning(observe(otherOwner, secondId, 2)),
                    "The first warning exceeded one review or leaked into the other colony");
              })
              .thenExecuteAfter(120, () -> second.getRaiderManager().setPassThroughRaid())
              .thenWaitUntil(() -> test.assertTrue(confirmedWarning(second) && first.getRaiderManager().isRaided(),
                "The independently triggered warning did not overlap the first one"))
              .thenWaitUntil(() -> test.assertTrue(!first.getRaiderManager().isRaided() && clearedWarning(first),
                "The first warning did not clear in its own journal"))
              .thenExecute(() -> test.assertTrue(second.getRaiderManager().isRaided() && !clearedWarning(second)
                  && !mentionsNativeWarning(observe(owner, firstId, 3)) && mentionsNativeWarning(observe(otherOwner, secondId, 3)),
                "Clearing one warning cleared the other colony or left stale Ledger state"))
              .thenWaitUntil(() -> test.assertTrue(!second.getRaiderManager().isRaided() && clearedWarning(second)
                  && !mentionsNativeWarning(observe(otherOwner, secondId, 4)), "The second Ledger observation did not recover"))
              .thenExecute(cleanup)
              .thenSucceed();
            scheduled = true;
        }
        finally { if (!scheduled) { cleanup.run(); } }
    }

    private static boolean mentionsNativeWarning(final LiveDashboardPayloads.Revision view)
    {
        return view.snapshot().data().sections().stream().flatMap(section -> section.lines().stream())
          .anyMatch(line -> line.contains("Native raid active"));
    }

    private static boolean confirmedWarning(final IColony colony)
    {
        return ColonyJournal.history(colony).stream().anyMatch(line -> line.contains("Defense emergency confirmed")
          && line.contains("MineColonies reports an active raid"));
    }

    private static boolean clearedWarning(final IColony colony)
    {
        return ColonyJournal.history(colony).stream().anyMatch(line -> line.contains("Defense emergency cleared")
          && line.contains("MineColonies reports no active raid"));
    }

    @GameTest(template = "colony", batch = "native_ledger_isolation", timeoutTicks = 700)
    public static void twoLiveColoniesKeepLedgerAuthorityAndPauseSeparate(final GameTestHelper test)
    {
        final String pack = "Caledonia";
        if (StructurePacks.getStructurePack(pack) == null)
        {
            test.runAfterDelay(10, () -> twoLiveColoniesKeepLedgerAuthorityAndPauseSeparate(test));
            return;
        }
        final var level = test.getLevel();
        final var center = test.absolutePos(new BlockPos(6, 1, 6));
        final var other = center.offset(560, 0, 560);
        final var chunk = new ChunkPos(other);
        final var firstOwner = FakePlayerFactory.get(level,
          new GameProfile(UUID.fromString("067e829e-a08c-4c97-b27a-faa811c6c11e"), "LedgerFirstOwner"));
        final var secondOwner = FakePlayerFactory.get(level,
          new GameProfile(UUID.fromString("9281e6e8-cd58-4674-8768-3b996bc8ff71"), "LedgerSecondOwner"));
        firstOwner.setPos(center.getX() + 0.5, center.getY(), center.getZ() + 0.5);
        secondOwner.setPos(other.getX() + 0.5, other.getY(), other.getZ() + 0.5);
        final var manager = IColonyManager.getInstance();
        final boolean ownTicket = level.setChunkForced(chunk.x, chunk.z, true);
        IColony first = null;
        IColony second = null;
        try
        {
            level.getChunk(other);
            first = manager.createColony(level, center, firstOwner, "Paused isolated Ledger colony", pack);
            second = manager.createColony(level, other, secondOwner, "Running isolated Ledger colony", pack);
            test.assertTrue(first != null && second != null && first.getID() != second.getID(), "Could not create two real independent colonies");
            for (final var colony : List.of(first, second))
            {
                final var neutral = colony.getPermissions().getRankNeutral();
                colony.getPermissions().setPermission(neutral, Action.ACCESS_HUTS, false);
                colony.getPermissions().setPermission(neutral, Action.MANAGE_HUTS, false);
            }
            test.assertTrue(ColonySettings.set(first, ColonySettings.key("strategy.enabled"), "true", "GameTest", false) == null
              && ColonySettings.set(first, ColonySettings.key("strategy.mode"), "paused", "GameTest", false) == null,
              "Could not pause only the first colony");
            final var firstId = new ColonyId(first.getID(), first.getDimension());
            final var secondId = new ColonyId(second.getID(), second.getDimension());
            final int forced = level.getForcedChunks().size();
            final var firstView = observe(firstOwner, firstId, 1);
            final var secondView = observe(secondOwner, secondId, 2);
            final var forbiddenFirst = observe(secondOwner, firstId, 3);
            final var forbiddenSecond = observe(firstOwner, secondId, 4);
            test.assertTrue(firstView.snapshot().canEdit() && firstView.snapshot().data().origin().equals(center)
                  && firstView.observation().state() == LedgerFreshness.State.PAUSED,
              "The first owner did not receive the paused view scoped to the first colony");
            test.assertTrue(secondView.snapshot().canEdit() && secondView.snapshot().data().origin().equals(other)
                  && secondView.observation().state() == LedgerFreshness.State.LIVE,
              "The second colony inherited the first colony's pause or observation");
            test.assertTrue(!forbiddenFirst.snapshot().allowed() && !forbiddenSecond.snapshot().allowed()
                  && forbiddenFirst.snapshot().data().sections().isEmpty() && forbiddenSecond.snapshot().data().markers().isEmpty()
                  && level.getForcedChunks().size() == forced,
              "A second colony crossed the Ledger's authority or chunk-loading boundary");
            test.succeed();
        }
        finally
        {
            if (second != null) { manager.deleteColonyByWorld(second.getID(), false, level); }
            if (first != null) { manager.deleteColonyByWorld(first.getID(), false, level); }
            if (ownTicket) { level.setChunkForced(chunk.x, chunk.z, false); }
        }
    }

    private static void verifyWire(final GameTestHelper test, final Class<?> packetType, final Object value, final Object expected)
      throws ReflectiveOperationException
    {
        final var field = packetType.getDeclaredField("CODEC");
        field.setAccessible(true);
        @SuppressWarnings("unchecked")
        final var codec = (StreamCodec<RegistryFriendlyByteBuf, Object>) field.get(null);
        final var wire = new RegistryFriendlyByteBuf(Unpooled.buffer(), test.getLevel().registryAccess());
        try
        {
            codec.encode(wire, value);
            test.assertTrue(expected.equals(codec.decode(wire)) && !wire.isReadable(),
              "The " + packetType.getSimpleName() + " packet changed on the wire");
        }
        finally { wire.release(); }
    }
}
