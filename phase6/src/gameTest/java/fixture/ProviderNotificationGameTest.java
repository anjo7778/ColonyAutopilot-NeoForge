// GPL-3.0. Disposable native colony and independently registered fixture provider; no user chat is filtered by its text.
package fixture;

import com.backwards.colonyautopilot.ColonyJournal;
import com.backwards.colonyautopilot.ColonySettings;
import com.backwards.colonyautopilot.api.AddonApi;
import com.ldtteam.structurize.storage.StructurePacks;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.mojang.authlib.GameProfile;
import net.minecraft.commands.CommandSource;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.UUID;

@GameTestHolder("colonyautopilot_notifications")
@PrefixGameTestTemplate(false)
public final class ProviderNotificationGameTest
{
    @GameTest(template="colony", batch="provider_notification_dispatch", timeoutTicks=800)
    public static void controlledNoticesReachOnlyNativeManagers(final GameTestHelper test)
    {
        NativeColonyJournalGameTests.dashboardSendsGroupedChatToAuthorizedColonyManagers(test);
    }

    @GameTest(template="colony", batch="provider_notification_states", timeoutTicks=600)
    public static void grantedProviderNotifiesOnlyActualChangesAcrossNativeSavedDataReload(final GameTestHelper test)
    {
        if (StructurePacks.getStructurePack("Caledonia") == null || ColonyGameTests.researchAddon == null)
        { test.runAfterDelay(5, () -> grantedProviderNotifiesOnlyActualChangesAcrossNativeSavedDataReload(test)); return; }
        final var level = test.getLevel();
        final var center = test.absolutePos(new BlockPos(3,1,3));
        final var owner = FakePlayerFactory.get(level, new GameProfile(UUID.randomUUID(), "NoticeFixture"));
        owner.setPos(center.getX()+.5,center.getY(),center.getZ()+.5);
        final var colony = IColonyManager.getInstance().createColony(level,center,owner,"Disposable provider notices","Caledonia");
        test.assertTrue(colony != null, "The notification test needs a native colony");
        final var access = ColonyGameTests.researchAddon;
        final var ref = new AddonApi.ColonyRef(level.dimension().location(),colony.getID());
        try
        {
            setting(test,colony,"dashboard.notifications","false");
            final var routine = notice("provider/selection","selected/core","Improvement studies · Autopilot provider selection",false);
            test.assertTrue(access.notifyState(ref,routine).state()==AddonApi.State.REJECTED,"An ungranted provider submitted a notice");
            grant(test,colony,owner,true);
            test.assertTrue(access.notifyState(ref,new AddonApi.Notification(ResourceLocation.parse("foreign:selection"),
              AddonApi.Capability.RESEARCH,"selected","Foreign notice",true)).state()==AddonApi.State.REJECTED,
              "Provider notification IDs must retain their registering namespace");
            test.assertTrue(access.notifyState(ref,new AddonApi.Notification(routine.id(),AddonApi.Capability.RESOURCES,
              "selected","Different ungranted capability",true)).state()==AddonApi.State.REJECTED,"A notification bypassed its capability grant");
            test.assertTrue(access.notifyState(ref,routine).state()==AddonApi.State.ACCEPTED,"A granted routine status was rejected");
            test.assertTrue(take(colony).isEmpty(),"Routine selection must stay silent");
            final var disabled = notice("study/materials","missing/iron","Research needs iron",true);
            access.notifyState(ref,disabled);
            test.assertTrue(take(colony).isEmpty(),"An actionable status ignored disabled colony notifications");
            setting(test,colony,"dashboard.notifications","true");
            final var blocked = notice("study/materials","missing/book","Research needs a book",true);
            access.notifyState(ref,blocked);
            final var latest = notice("study/materials","missing/book","Research needs two books",true);
            access.notifyState(ref,latest);
            test.assertTrue(take(colony).equals(latest.detail()),"The queued new blocker did not retain its latest detail");
            final int initial = ColonyJournal.history(colony).size();
            class Replay
            {
                int rounds;
                void tick()
                {
                    try
                    {
                        for (int i=0;i<20;i++)
                        {
                            final var result=access.notifyState(ref,notice("study/materials","missing/book","Research needs two books",true));
                            test.assertTrue(result.state()==AddonApi.State.ACCEPTED,"The normal provider call budget rejected a bounded replay");
                        }
                        test.assertTrue(take(colony).isEmpty() && ColonyJournal.history(colony).size()==initial,
                          "Unchanged provider state repeated chat/history during normal reviews");
                        if (++rounds<10) { test.runAfterDelay(1,this::tick);return; }
                        final var saved=journal(colony).save(new CompoundTag(),level.registryAccess());
                        final var load=ColonyJournal.class.getDeclaredMethod("load",CompoundTag.class,HolderLookup.Provider.class);
                        load.setAccessible(true);
                        level.getDataStorage().set("colonyautopilot_journal",(ColonyJournal)load.invoke(null,saved,level.registryAccess()));
                        access.notifyState(ref,blocked);
                        test.assertTrue(take(colony).isEmpty() && ColonyJournal.history(colony).size()==initial,
                          "Saved-data reload lost the prior notification identity/state");
                        final var completed=notice("study/materials","completed","Research supplies delivered",true);
                        access.notifyState(ref,completed);
                        test.assertTrue(take(colony).equals(completed.detail()),"A real state transition was hidden after reload");
                        final var revoked=notice("study/materials","missing/new_input","A later meaningful blocker",true);
                        access.notifyState(ref,revoked);
                        for(int i=0;i<4;i++) { access.notifyState(ref,notice("other/blocker/"+i,"blocked","Queued provider blocker "+i,true)); }
                        grant(test,colony,owner,false);
                        final var discard=ColonyJournal.class.getDeclaredMethod("discardUnauthorizedProviderNotices",IColony.class);
                        discard.setAccessible(true);discard.invoke(journal(colony),colony);
                        test.assertTrue(take(colony).isEmpty(),"A queued notice survived a revoked capability");
                        test.assertTrue(access.notifyState(ref,revoked).state()==AddonApi.State.REJECTED,"Revoked provider kept updating the Ledger");
                        grant(test,colony,owner,true);
                        final var fresh=notice("fresh/blocker","blocked","Fresh authorized blocker",true);
                        access.notifyState(ref,fresh);
                        test.assertTrue(take(colony).equals(fresh.detail()),"Revocation left a stale overflow count attached to a new notice");
                        test.assertTrue(java.util.concurrent.CompletableFuture.supplyAsync(()->access.notifyState(ref,routine)).join().state()
                          ==AddonApi.State.SUSPENDED,"An off-thread provider wrote native notification state");
                        test.succeed();
                    }
                    catch (final Exception failure) { throw new IllegalStateException("Provider notification regression",failure); }
                    finally
                    {
                        if (rounds>=10) { IColonyManager.getInstance().deleteColonyByWorld(colony.getID(),false,level); }
                    }
                }
            }
            test.runAfterDelay(1,new Replay()::tick);
        }
        catch (final Exception failure)
        {
            IColonyManager.getInstance().deleteColonyByWorld(colony.getID(),false,level);
            throw new IllegalStateException("Could not stage provider notification fixture",failure);
        }
    }

    private static AddonApi.Notification notice(final String id,final String state,final String detail,final boolean actionable)
    {
        return new AddonApi.Notification(ResourceLocation.fromNamespaceAndPath(ColonyGameTests.NAMESPACE,id),
          AddonApi.Capability.RESEARCH,state,detail,actionable);
    }

    private static ColonyJournal journal(final IColony colony) throws ReflectiveOperationException
    {
        final var get=ColonyJournal.class.getDeclaredMethod("get",net.minecraft.server.level.ServerLevel.class);
        get.setAccessible(true);return (ColonyJournal)get.invoke(null,colony.getWorld());
    }

    private static String take(final IColony colony) throws ReflectiveOperationException
    {
        final var take=ColonyJournal.class.getDeclaredMethod("takeNotice",int.class,long.class,long.class,boolean.class,boolean.class);
        take.setAccessible(true);
        return (String)take.invoke(journal(colony),colony.getID(),colony.getWorld().getGameTime(),0L,true,true);
    }

    private static void setting(final GameTestHelper test,final IColony colony,final String key,final String value)
    {
        test.assertTrue(ColonySettings.set(colony,ColonySettings.key(key),value,"GameTest",false)==null,"Could not set "+key);
    }

    private static void grant(final GameTestHelper test,final IColony colony,final ServerPlayer owner,final boolean allow) throws Exception
    {
        final var level=test.getLevel();
        final var source=level.getServer().createCommandSourceStack().withLevel(level).withEntity(owner).withPermission(0).withSource(CommandSource.NULL);
        final var command="colonyautopilot addons "+(allow?"authorize":"revoke")+" "+ColonyGameTests.NAMESPACE+" research "+colony.getID();
        test.assertTrue(level.getServer().getCommands().getDispatcher().execute(command,source)==1,"Native notification grant did not update");
    }
}
