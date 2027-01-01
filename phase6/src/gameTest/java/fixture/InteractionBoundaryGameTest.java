package fixture;

import com.backwards.colonyautopilot.ColonySettings;
import com.backwards.colonyautopilot.FoundingFood;
import com.ldtteam.structurize.storage.StructurePacks;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.entity.citizen.AbstractEntityCitizen;
import com.minecolonies.core.colony.Colony;
import com.minecolonies.core.colony.buildings.modules.BuildingModules;
import com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingBuilder;
import com.minecolonies.core.tileentities.TileEntityRack;
import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** Real native movement and paid mining; the copied-save probe identifies its original coordinates. */
@GameTestHolder("colonyautopilot_interaction_boundary")
@PrefixGameTestTemplate(false)
public final class InteractionBoundaryGameTest {
    @GameTest(template="colony",batch="interaction_boundary_paid_walk",timeoutTicks=1600)
    public static void builderWalksInsideActualReachAndReturnsTheOneRealMinedBlock(GameTestHelper test)throws Exception {
        start(test,false);
    }
    @GameTest(template="colony",batch="interaction_boundary_native_denial",timeoutTicks=1600)
    public static void nativeBreakVetoStillPreservesTheTargetAndPaidTool(GameTestHelper test)throws Exception {
        start(test,true);
    }
    private static void start(GameTestHelper test,boolean denied)throws Exception {
        var level=test.getLevel();var at=test.absolutePos(new BlockPos(18000,80,10));
        for(int x=(at.getX()-48)>>4;x<=(at.getX()+48)>>4;x++){
            for(int z=(at.getZ()-48)>>4;z<=(at.getZ()+48)>>4;z++){level.getChunk(x,z);level.setChunkForced(x,z,true);}
        }
        if(StructurePacks.getStructurePack("Caledonia")==null || !level.isPositionEntityTicking(at)){
            test.runAfterDelay(10,()->{try{start(test,denied);}catch(Exception e){throw new IllegalStateException(e);}});return;
        }
        awaitNativeWorker(test,scene(test,at,denied),0);
    }
    private static void awaitNativeWorker(GameTestHelper test,Scene scene,int attempts)throws Exception {
        scene.level().setDayTime(6000);scene.colony().getPackageManager().getCloseSubscribers().add(scene.owner());
        var job=(com.minecolonies.core.colony.jobs.JobBuilder)scene.actor().getCitizenData().getJob();
        boolean ready=scene.actor().tickCount>=240 && job.getWorkerAI()!=null
            && job.getWorkerAI().getState()==com.minecolonies.api.entity.ai.statemachine.states.AIWorkerState.NEEDS_ITEM
            && ((com.minecolonies.core.entity.citizen.EntityCitizen)scene.actor()).getCitizenAI().getState()
                ==com.minecolonies.api.entity.ai.statemachine.states.CitizenAIState.WORKING;
        test.assertTrue(attempts<100,"Native Builder did not initialize into its real blocking request");
        if(!ready){test.runAfterDelay(10,()->{try{awaitNativeWorker(test,scene,attempts+1);}catch(Exception e){throw new IllegalStateException(e);}});return;}
        // Final scene positioning precedes every movement observation. Native
        // initialization has now finished; no state-machine shortcut is needed.
        var actor=scene.actor();var stand=scene.target().offset(-2,-1,-3);
        actor.getNavigation().stop();actor.setPos(stand.getX()+.5174941523,stand.getY(),stand.getZ()+.459503701);
        actor.setOnGround(true);actor.setDeltaMovement(Vec3.ZERO);
        test.assertTrue(ColonySettings.set(scene.colony(),ColonySettings.key("growth.enabled"),"true","GameTest",false)==null,"Enable the real owned errand");
        test.assertTrue((boolean)method("HutRecipeProcurement","visibleFromStand",ServerLevel.class,BlockPos.class,BlockPos.class).invoke(null,scene.level(),stand,scene.target())
            && !inReach(scene.level(),actor,scene.target()),"Recreate the real recorded grid/physical reach disagreement");
        var raw=Class.forName("com.backwards.colonyautopilot.FoundingTimber$Raw");var stone=raw.getDeclaredField("STONE");stone.setAccessible(true);
        var action=(String)method("FoundingTimber","gather",IColony.class,ServerLevel.class,IBuilding.class,TileEntityRack.class,AbstractEntityCitizen.class,raw,ItemStack.class,boolean.class,BlockPos.class)
            .invoke(null,scene.colony(),scene.level(),scene.hall(),scene.source(),actor,stone.get(null),ItemStack.EMPTY,false,scene.target());
        test.assertTrue(action.contains("walking") && FoundingFood.ownsMovement(actor),"The real funded Builder must own its exact stone errand: "+action);
        var audit=FoundingMovementAudit.start(test,scene.colony(),true);var state=new State(actor.position());
        audit.onObservedTick(observed->tick(test,scene,observed,state));
    }
    private static Scene scene(GameTestHelper test,BlockPos at,boolean denied)throws Exception {
        var level=test.getLevel();level.setDayTime(6000);
        var owner=FakePlayerFactory.get(level,new GameProfile(java.util.UUID.randomUUID(),"InteractionBoundary"));
        owner.setPos(Vec3.atBottomCenterOf(at));level.addNewPlayer(owner);
        var colony=(Colony)IColonyManager.getInstance().createColony(level,at,owner,"Interaction boundary","Caledonia");
        NativeCoordinatedSiteGameTests.prepareGround(test,colony,at);
        for(var p:BlockPos.betweenClosed(at.offset(-28,0,-28),at.offset(28,7,28))){level.setBlockAndUpdate(p,Blocks.AIR.defaultBlockState());}
        var hall=NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutTownHall,at,"fundamentals/townhall",1);
        var builder=(BuildingBuilder)NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutBuilder,at.offset(-20,0,-20),"fundamentals/builder",1);
        NativeStrategicGovernorGameTests.staff(test,colony,builder,builder.getModule(WorkerBuildingModule.class),at.south());
        var person=builder.getAllAssignedCitizen().iterator().next();var actor=person.getEntity().orElseThrow();person.setSaturation(20);
        actor.setNoAi(false);actor.setPersistenceRequired();clear(person.getInventory());
        var home=NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutHome,at.offset(-12,0,-20),"fundamentals/residence",0);
        var order=com.minecolonies.core.colony.workorders.WorkOrderBuilding.create(com.minecolonies.api.colony.workorders.WorkOrderType.BUILD,home);
        colony.getWorkManager().addWorkOrder(order,true);order.setClaimedBy(builder.getID());builder.setWorkOrder(order);
        builder.getModule(BuildingModules.BUILDING_RESOURCES).addNeededResource(new ItemStack(Items.COBBLESTONE),1);
        var blocked=builder.createRequest(person,new com.minecolonies.api.colony.requestsystem.requestable.Stack(new ItemStack(Items.DIAMOND),1,1),false);
        FoundingTableGameTest.builderTripState(test,new FoundingTableGameTest.BuilderTripScene(colony,hall,builder,person,actor),
            com.minecolonies.api.entity.ai.statemachine.states.AIWorkerState.NEEDS_ITEM);
        var source=(TileEntityRack)level.getBlockEntity(at);var destination=(TileEntityRack)level.getBlockEntity(builder.getID());
        clear(source.getInventory());clear(destination.getInventory());
        source.getInventory().setStackInSlot(0,new ItemStack(Items.BREAD,16));source.getInventory().setStackInSlot(1,new ItemStack(Items.WHEAT,32));
        person.getInventory().setStackInSlot(0,new ItemStack(Items.STONE_PICKAXE));
        for(var entry:java.util.Map.of("planning.realisticProgression","true","planning.hutProcurement","true","growth.enabled","false",
            "strategy.mode","auto","strategy.allowSpending","true","providence.enabled","false").entrySet()){
            test.assertTrue(ColonySettings.set(colony,ColonySettings.key(entry.getKey()),entry.getValue(),"GameTest",false)==null,"Fixture setting "+entry.getKey());
        }
        var target=at.offset(16,1,-12);level.setBlockAndUpdate(target.below(),Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(target,Blocks.STONE.defaultBlockState());var stand=target.offset(-2,-1,-3);
        actor.setPos(stand.getX()+.5174941523,stand.getY(),stand.getZ()+.459503701);actor.setOnGround(true);actor.setDeltaMovement(Vec3.ZERO);
        test.assertTrue((boolean)method("HutRecipeProcurement","visibleFromStand",ServerLevel.class,BlockPos.class,BlockPos.class).invoke(null,level,stand,target)
            && !inReach(level,actor,target),"Recreate the real recorded grid/physical reach disagreement");
        var vetoed=new boolean[]{false};
        java.util.function.Consumer<net.neoforged.neoforge.event.level.BlockEvent.BreakEvent> veto=event->{
            if(denied && event.getLevel()==level && event.getPos().equals(target)){vetoed[0]=true;event.setCanceled(true);}
        };
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(veto);
        return new Scene(level,colony,owner,hall,builder,source,destination,actor,target,person.getJob(),order,blocked,denied,vetoed,veto);
    }
    private static void tick(GameTestHelper test,Scene s,FoundingMovementAudit audit,State state){
        boolean done=false;
        try{
            s.level().setDayTime(6000);s.colony().getPackageManager().getCloseSubscribers().add(s.owner());
            double step=state.previous.distanceTo(s.actor().position());state.walked+=step;state.maximum=Math.max(state.maximum,step);state.previous=s.actor().position();
            test.assertTrue(step<=1.5,"The endpoint recovery must use ordinary physical movement: "+step);
            int bag=count(s.actor().getCitizenData().getInventory()),hall=count(s.source().getInventory()),stored=count(s.destination().getInventory());
            boolean mined=s.level().isEmptyBlock(s.target());
            var pick=s.actor().getCitizenData().getInventory().getStackInSlot(0);
            if(mined && !state.mined){
                test.assertTrue(inReach(s.level(),s.actor(),s.target()),"Mining must occur only inside the unchanged physical reach bound");
                state.mined=true;
            }
            test.assertTrue(bag+hall+stored==(mined?1:0) && pick.is(Items.STONE_PICKAXE) && pick.getDamageValue()==(mined?1:0),
                "One actual source block must account for every cobblestone and exactly one tool wear");
            test.assertTrue(s.actor().getCitizenData().getJob()==s.job() && s.builder().getWorkOrder()==s.order()
                && s.colony().getRequestManager().getRequestForToken(s.request())!=null,
                "Endpoint movement must preserve native employment, active work order and unrelated original request");
            if(s.denied() && s.vetoed()[0]){
                test.assertTrue(!mined && bag+hall+stored==0 && pick.getDamageValue()==0 && state.walked>0,
                    "The native veto must preserve source and paid tool after real approach movement");
                audit.finish();done=true;test.succeed();
                com.mojang.logging.LogUtils.getLogger().info("[INTERACTION BOUNDARY] PASS native denial ticks={} walked={} maxStep={} output=0 toolWear=0",state.ticks,state.walked,state.maximum);return;
            }
            test.assertTrue(state.ticks<80 || state.mined || s.vetoed()[0],
                "A supported local endpoint must enter real interaction range within80ticks; the original grid-only endpoint remains stationary");
            // Poll the raw errand's real continuation, isolating this movement
            // and conservation gate from unrelated planner scheduling choices.
            if(state.mined && state.ticks%20==0){state.action=(String)method("FoundingTimber","review",IColony.class,ServerLevel.class,IBuilding.class,TileEntityRack.class,AbstractEntityCitizen.class)
                .invoke(null,s.colony(),s.level(),s.hall(),s.source(),s.actor());}
            hall=count(s.source().getInventory());
            if(!s.denied() && hall==1){
                test.assertTrue(state.mined && state.walked>12 && count(s.actor().getCitizenData().getInventory())==0 && count(s.destination().getInventory())==0
                    && !s.actor().getPersistentData().contains("colonyautopilot:founding_cargo"),
                    "The one naturally mined block must physically reach the actual Hall rack and settle its raw cargo ownership");
                audit.finish();done=true;test.succeed();
                com.mojang.logging.LogUtils.getLogger().info("[INTERACTION BOUNDARY] PASS paid mining and delivery ticks={} walked={} maxStep={} output=1 toolWear=1",state.ticks,state.walked,state.maximum);return;
            }
            if(state.ticks%100==0){com.mojang.logging.LogUtils.getLogger().info("[INTERACTION BOUNDARY] tick={} denied={} at={} inReach={} mined={} bag={} hall={} stored={} action={} goals={}",
                state.ticks,s.denied(),s.actor().position(),inReach(s.level(),s.actor(),s.target()),mined,bag,hall,stored,state.action,
                s.actor().goalSelector.getAvailableGoals().stream().filter(g->g.isRunning()).map(g->g.getGoal().toString()).toList());}
            test.assertTrue(++state.ticks<1000,"Actual interaction/delivery did not finish: "+state.action+" at "+s.actor().position());
        }catch(Throwable failure){done=true;throw failure instanceof RuntimeException r?r:new IllegalStateException(failure);}
        finally{if(done){net.neoforged.neoforge.common.NeoForge.EVENT_BUS.unregister(s.veto());IColonyManager.getInstance().deleteColonyByWorld(s.colony().getID(),false,s.level());s.owner().discard();}}
    }
    private static boolean inReach(ServerLevel level,AbstractEntityCitizen actor,BlockPos target)throws Exception{return (boolean)method("HutRecipeProcurement","inReach",ServerLevel.class,AbstractEntityCitizen.class,BlockPos.class).invoke(null,level,actor,target);}
    private static int count(net.neoforged.neoforge.items.IItemHandler inv){int n=0;for(int i=0;i<inv.getSlots();i++){var s=inv.getStackInSlot(i);if(s.is(Items.COBBLESTONE)){n+=s.getCount();}}return n;}
    private static void clear(net.neoforged.neoforge.items.IItemHandlerModifiable inv){for(int i=0;i<inv.getSlots();i++){inv.setStackInSlot(i,ItemStack.EMPTY);}}
    private static java.lang.reflect.Method method(String type,String name,Class<?>...types)throws Exception{var m=Class.forName("com.backwards.colonyautopilot."+type).getDeclaredMethod(name,types);m.setAccessible(true);return m;}
    private static final class State{Vec3 previous;int ticks;double walked,maximum;boolean mined;String action;State(Vec3 p){previous=p;}}
    private record Scene(ServerLevel level,Colony colony,FakePlayer owner,IBuilding hall,BuildingBuilder builder,TileEntityRack source,TileEntityRack destination,
        AbstractEntityCitizen actor,BlockPos target,com.minecolonies.api.colony.jobs.IJob<?> job,com.minecolonies.core.colony.workorders.WorkOrderBuilding order,
        com.minecolonies.api.colony.requestsystem.token.IToken<?> request,boolean denied,boolean[] vetoed,
        java.util.function.Consumer<net.neoforged.neoforge.event.level.BlockEvent.BreakEvent> veto){}
}
