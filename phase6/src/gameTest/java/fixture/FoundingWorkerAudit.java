// GPL-3.0. Read-only observation loaded only by the headless test mod.
package fixture;

import com.backwards.colonyautopilot.api.AddonApi;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.entity.citizen.AbstractEntityCitizen;
import com.minecolonies.core.entity.citizen.EntityCitizen;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/** Observe exclusions and the native task state without invoking or changing an AI decision. */
@EventBusSubscriber(modid="colonyautopilot_gametest")
public final class FoundingWorkerAudit
{
    private FoundingWorkerAudit() {}

    @SubscribeEvent
    public static void observe(final ServerTickEvent.Post event)
    {
        if(!Boolean.getBoolean("colonyautopilot.fixture.supplyAudit")
            || !"colonyautopilot_founding_valley".equals(System.getProperty("neoforge.enabledGameTestNamespaces"))
            || event.getServer().getTickCount()%400!=0){return;}
        try
        {
            final var procurement=Class.forName("com.backwards.colonyautopilot.HutRecipeProcurement");
            final var unavailable=procurement.getDeclaredMethod("workerUnavailableReason",IColony.class,ServerLevel.class,
                AddonApi.Region.class,AbstractEntityCitizen.class,ICitizenData.class);
            unavailable.setAccessible(true);
            for(final var colony:IColonyManager.getInstance().getAllColonies().stream().limit(4).toList())
            {
                if(!(colony.getWorld() instanceof ServerLevel level)){continue;}
                for(final var citizen:colony.getCitizenManager().getCitizens().stream().limit(8).toList())
                {
                    final var actor=citizen.getEntity().orElse(null);
                    if(actor==null){continue;}
                    final var goals=new java.util.ArrayList<String>();
                    for(final var wrapper:actor.goalSelector.getAvailableGoals())
                    {
                        final var goal=wrapper.getGoal();
                        if(!goal.getClass().getSimpleName().equals("ForageTrip")){continue;}
                        final var field=goal.getClass().getDeclaredField("bush");field.setAccessible(true);
                        final var target=(BlockPos)field.get(goal);
                        goals.add(goal+" running="+wrapper.isRunning()+" source="
                            +(target==null?"none":level.getBlockState(target).toString()));
                    }
                    final var move=actor.getMoveControl();
                    com.mojang.logging.LogUtils.getLogger().info(
                        "FOUNDING_WORKER_AUDIT tick={} dayTime={} colony={} citizen={} unavailable={} position={} saturation={} nativeState={} nativeJob={} navigation={} navigationDone={} moveWanted={} goals={} rawProgress={}",
                        level.getGameTime(),level.getDayTime(),colony.getID(),citizen.getId(),
                        unavailable.invoke(null,colony,level,null,null,citizen),actor.position(),citizen.getSaturation(),
                        actor instanceof EntityCitizen nativeActor?nativeActor.getCitizenAI().getState():"unknown",
                        citizen.getJob()==null?"unassigned":citizen.getJob().getWorkerAI()==null?"no AI":citizen.getJob().getWorkerAI().getState(),
                        actor.getNavigation().getTargetPos(),actor.getNavigation().isDone(),
                        move.hasWanted()?new net.minecraft.world.phys.Vec3(move.getWantedX(),move.getWantedY(),move.getWantedZ()):"none",goals,
                        actor.getPersistentData().getCompound("colonyautopilot:founding_trip"));
                }
            }
        }
        catch(ReflectiveOperationException failure)
        {
            throw new IllegalStateException("Could not observe native founding eligibility",failure);
        }
    }
}
