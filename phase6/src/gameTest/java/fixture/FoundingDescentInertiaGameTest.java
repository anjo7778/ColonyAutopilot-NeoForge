// GPL-3.0. Declared native descent/inertia boundary, not a natural colony proof.
package fixture;

import com.backwards.colonyautopilot.ColonySettings;
import com.ldtteam.structurize.storage.StructurePacks;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.entity.citizen.AbstractEntityCitizen;
import com.minecolonies.core.colony.Colony;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingTownHall;
import com.minecolonies.core.entity.citizen.EntityCitizen;
import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.tick.EntityTickEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.io.BufferedWriter;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

@GameTestHolder("colonyautopilot_descent_inertia")
@PrefixGameTestTemplate(false)
public final class FoundingDescentInertiaGameTest {
    private record Scene(GameTestHelper test,ServerLevel level,Colony colony,FakePlayer owner,
        AbstractEntityCitizen actor,UUID originalUuid,BlockPos start,BlockPos turn,BlockPos target,
        ChunkPos cold,List<ChunkPos> forced,boolean east,boolean observedPhase){}

    @GameTest(template="colony",batch="descent_inertia_east",timeoutTicks=900)
    public static void anOrdinaryTimberDescentTurnsInsideItsEastActivityBoundary(GameTestHelper test)throws Exception {
        setup(test,true,false,0);
    }

    @GameTest(template="colony",batch="descent_inertia_west",timeoutTicks=900)
    public static void aMirroredTimberDescentTurnsInsideItsWestActivityBoundary(GameTestHelper test)throws Exception {
        setup(test,false,false,0);
    }

    @GameTest(template="colony",batch="descent_observed_phase_east",timeoutTicks=900)
    public static void anObservedPhaseTimberDescentTurnsInsideItsEastActivityBoundary(GameTestHelper test)throws Exception {
        setup(test,true,true,0);
    }

    @GameTest(template="colony",batch="descent_observed_phase_west",timeoutTicks=900)
    public static void aMirroredObservedPhaseTimberDescentTurnsInsideItsWestActivityBoundary(GameTestHelper test)throws Exception {
        setup(test,false,true,0);
    }

    private static void setup(GameTestHelper test,boolean east,boolean observedPhase,int waited)throws Exception {
        var level=test.getLevel();var raw=test.absolutePos(new BlockPos(72000+(east?0:512)+(observedPhase?1024:0),80,32));
        var hallPos=new BlockPos((raw.getX()>>4)*16+8,raw.getY(),(raw.getZ()>>4)*16+8);
        for(int x=(hallPos.getX()-96)>>4;x<=(hallPos.getX()+96)>>4;x++)for(int z=(hallPos.getZ()-96)>>4;z<=(hallPos.getZ()+96)>>4;z++){
            level.getChunk(x,z,ChunkStatus.FULL,true);
        }
        var forced=new ArrayList<ChunkPos>();
        for(int x=(hallPos.getX()-64)>>4;x<=(hallPos.getX()+64)>>4;x++)for(int z=(hallPos.getZ()-64)>>4;z<=(hallPos.getZ()+64)>>4;z++){
            level.getChunk(x,z);level.setChunkForced(x,z,true);forced.add(new ChunkPos(x,z));
        }
        if(StructurePacks.getStructurePack("Caledonia")==null || !level.isPositionEntityTicking(hallPos)){
            test.assertTrue(waited<120,"Finite descent fixture activity promotion did not complete");
            test.runAfterDelay(5,()->{try{setup(test,east,observedPhase,waited+5);}catch(Throwable failure){throw problem(failure);}});return;
        }
        var owner=FakePlayerFactory.get(level,new GameProfile(UUID.randomUUID(),"DescentBoundary"));
        owner.setPos(Vec3.atBottomCenterOf(hallPos));owner.setInvulnerable(true);level.addNewPlayer(owner);
        var colony=(Colony)IColonyManager.getInstance().createColony(level,hallPos,owner,"Native descent before turn","Caledonia");
        test.assertTrue(colony!=null,"The descent fixture needs a registered native colony");
        NativeCoordinatedSiteGameTests.prepareGround(test,colony,hallPos);
        for(var pos:BlockPos.betweenClosed(hallPos.offset(-48,0,-48),hallPos.offset(48,5,48))){level.setBlockAndUpdate(pos,Blocks.AIR.defaultBlockState());}
        for(var entry:Map.of("growth.enabled","false","planning.realisticProgression","true","planning.hutProcurement","true",
            "strategy.mode","auto","strategy.allowSpending","true","providence.enabled","false","autoupgrade.enabled","false").entrySet()){
            test.assertTrue(ColonySettings.set(colony,ColonySettings.key(entry.getKey()),entry.getValue(),"GameTest",false)==null,
                "Could not set the declared descent fixture option "+entry.getKey());
        }
        level.setDayTime(6000);
        NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutTownHall,hallPos,"fundamentals/townhall",0);
        var arrivals=colony.getSettings().getSetting(BuildingTownHall.MOVE_IN);if(arrivals.getValue()){arrivals.trigger();}
        var cold=new ChunkPos(east?hallPos.east(48):hallPos.west(48));
        int lastWarmX=east?cold.getMinBlockX()-1:cold.getMaxBlockX()+1;
        var turn=new BlockPos(lastWarmX,hallPos.getY(),hallPos.getZ()+2);
        var outward=east?Direction.EAST:Direction.WEST;
        var start=turn.relative(outward.getOpposite(),6).above();var target=turn.south(8);
        // A finite, single-cell run-up reproduces the final observed edge:
        // upper terrace -> one-block descent in the last active column -> turn.
        // The outside lower terrace is physically supported, with no wall to
        // conceal outward native inertia. The surrounding gap forbids shortcuts.
        int lowX=Math.min(start.getX(),turn.getX())-4,highX=Math.max(start.getX(),turn.getX())+4;
        for(var pos:BlockPos.betweenClosed(new BlockPos(lowX,turn.getY()-4,turn.getZ()-3),
            new BlockPos(highX,turn.getY()+5,turn.getZ()+11))){level.setBlockAndUpdate(pos,Blocks.AIR.defaultBlockState());}
        for(int n=1;n<=6;n++){
            var feet=turn.relative(outward.getOpposite(),n).above();level.setBlockAndUpdate(feet.below(),Blocks.GRASS_BLOCK.defaultBlockState());
        }
        for(int z=0;z<=8;z++){level.setBlockAndUpdate(turn.south(z).below(),Blocks.GRASS_BLOCK.defaultBlockState());}
        for(int x=1;x<=3;x++)for(int z=-2;z<=10;z++){
            level.setBlockAndUpdate(turn.relative(outward,x).south(z).below(),Blocks.GRASS_BLOCK.defaultBlockState());
        }
        level.setBlockAndUpdate(target,Blocks.OAK_LOG.defaultBlockState());
        var person=colony.getCitizenManager().createAndRegisterCivilianData();
        colony.getCitizenManager().spawnOrCreateCivilian(person,level,List.of(hallPos.north(2)),true);
        var actor=person.getEntity().orElseThrow();actor.setPersistenceRequired();actor.setNoAi(true);person.setSaturation(20);
        ((EntityCitizen)actor).getCitizenAI().setTickRate(0);
        var scene=new Scene(test,level,colony,owner,actor,actor.getUUID(),start,turn,target,cold,List.copyOf(forced),east,observedPhase);
        test.runAfterDelay(20,()->warm(scene,0));
    }

    private static void warm(Scene s,int waited){
        try{
            var outside=s.turn().relative(s.east()?Direction.EAST:Direction.WEST);
            if(!s.level().isPositionEntityTicking(s.start()) || !s.level().isPositionEntityTicking(s.target())
                || !s.level().isPositionEntityTicking(outside)){
                s.test().assertTrue(waited<120,"Declared start, target and outside terrace must first become native entity ticking");
                s.test().runAfterDelay(5,()->warm(s,waited+5));return;
            }
            s.level().getChunkSource().addRegionTicket(TicketType.FORCED,s.cold(),0,s.cold());
            s.level().setChunkForced(s.cold().x,s.cold().z,false);awaitBoundary(s,0);
        }catch(Throwable failure){cleanup(s);throw problem(failure);}
    }

    private static void awaitBoundary(Scene s,int waited){
        try{
            var outside=s.turn().relative(s.east()?Direction.EAST:Direction.WEST);
            if(!s.level().isLoaded(outside) || s.level().isPositionEntityTicking(outside)){
                s.test().assertTrue(waited<120,"The adjacent descent terrace must become FULL loaded but not entity ticking");
                s.test().runAfterDelay(5,()->awaitBoundary(s,waited+5));return;
            }
            s.test().assertTrue(s.level().isPositionEntityTicking(s.start()) && s.level().isPositionEntityTicking(s.turn())
                && s.level().isPositionEntityTicking(s.target()),"Declared run-up, lower turning cell and tree must remain active after demotion");
            // This is the last declared setup. The audited interval never writes
            // position, orientation, velocity, ground flags, blocks or tickets.
            // The second declared phase is .035 block inward from center. It
            // exercises the natural replay's airborne waypoint-tolerance phase;
            // no pose or velocity is changed after this common setup boundary.
            double phase=s.observedPhase()?-.035:0;
            s.actor().setPos(Vec3.atBottomCenterOf(s.start()).add((s.east()?1:-1)*phase,0,0));
            float yaw=s.east()?270:90;s.actor().setYRot(yaw);s.actor().setYHeadRot(yaw);s.actor().setYBodyRot(yaw);
            s.actor().setDeltaMovement(Vec3.ZERO);s.actor().setOnGround(true);
            s.test().assertTrue(activeFooting(s),"The initial upper run-up must have supported native dry footing");
            var goal=new DescentGoal(s);s.actor().goalSelector.addGoal(0,goal);s.actor().setNoAi(false);new Run(s,goal).start();
        }catch(Throwable failure){cleanup(s);throw problem(failure);}
    }

    /** A native Goal owns only the ordinary production approach calls. */
    private static final class DescentGoal extends Goal {
        private final Scene s;private boolean enabled,prepared,done,routeAdmitted,airborneWaypointAdvance;
        private String status="WAITING_FOR_FIRST_AUDIT",failure;private int calls;private List<BlockPos> admitted=List.of();
        DescentGoal(Scene scene){s=scene;setFlags(EnumSet.of(Flag.MOVE));}
        @Override public boolean canUse(){return !done;}
        @Override public boolean canContinueToUse(){return !done;}
        @Override public boolean requiresUpdateEveryTick(){return true;}
        @Override public void start(){s.actor().getNavigation().stop();}
        @Override public void tick(){
            if(!enabled || done || failure!=null){return;}
            try{
                if(!prepared){if(!s.actor().onGround()){status="WAITING_FOR_NATIVE_FOOTING";return;}prepared=true;}
                var before=nextStep(s.actor());calls++;
                boolean near=(boolean)method("approach",ServerLevel.class,AbstractEntityCitizen.class,BlockPos.class,boolean.class,boolean.class)
                    .invoke(null,s.level(),s.actor(),s.target(),false,true);
                var after=nextStep(s.actor());
                if(s.turn().equals(before) && s.turn().south().equals(after) && !s.actor().onGround()){airborneWaypointAdvance=true;}
                status=near?(activeFooting(s)?"ARRIVED":"NEAR_AWAITING_LANDING"):"WALKING";
                if(calls==1){
                    var route=route(s.actor());
                    @SuppressWarnings("unchecked") var steps=route==null?null:(java.util.ArrayDeque<BlockPos>)field(route,"steps");
                    if(steps==null){failure="The declared ordinary descent did not receive a production route";return;}
                    admitted=List.copyOf(steps);int at=admitted.indexOf(s.turn());
                    var predecessor=s.turn().relative(s.east()?Direction.WEST:Direction.EAST).above();
                    if(at<=0 || at+1>=admitted.size() || !admitted.get(at-1).equals(predecessor)
                        || !admitted.get(at+1).equals(s.turn().south()) || admitted.stream().anyMatch(p->!s.level().isPositionEntityTicking(p))){
                        failure="The production route must contain the exact active upper-run-up/descent/turn sequence: "+admitted;return;
                    }
                    for(var p:admitted){
                        boolean upper=p.getZ()==s.turn().getZ() && p.getY()==s.start().getY()
                            && p.getX()>=Math.min(s.start().getX(),predecessor.getX()) && p.getX()<=Math.max(s.start().getX(),predecessor.getX());
                        boolean lower=p.getX()==s.turn().getX() && p.getY()==s.turn().getY()
                            && p.getZ()>=s.turn().getZ() && p.getZ()<s.target().getZ();
                        if(!upper && !lower){failure="The production route used an undeclared shortcut: "+p;return;}
                    }
                    routeAdmitted=true;
                }
            }catch(Throwable error){failure=error.toString();}
        }
    }

    private static final class Run {
        private final Scene s;private final DescentGoal goal;private final Consumer<EntityTickEvent.Pre> pre;
        private final Consumer<EntityTickEvent.Post> post;private BufferedWriter output;private FoundingMovementAudit audit;
        private boolean closed,sawDescent,sawRunUp;private int elapsed,settledArrival;private String observationFailure;
        Run(Scene scene,DescentGoal controller){s=scene;goal=controller;pre=e->{if(e.getEntity()==s.actor()){observe("pre");}};post=e->{if(e.getEntity()==s.actor()){observe("post");}};}
        void start()throws Exception {
            String side=(s.observedPhase()?"observed-phase-":"centered-")+(s.east()?"east":"west");
            var report=Path.of(System.getProperty("colonyautopilot.gameTestReport","founding.xml")).toAbsolutePath();
            var path=report.resolveSibling(report.getFileName().toString().replaceFirst("\\.xml$","")+"-descent-inertia-"+side+".jsonl");
            Files.createDirectories(path.getParent());output=Files.newBufferedWriter(path);
            Runtime.getRuntime().addShutdownHook(new Thread(this::closeQuietly,"descent-observer-"+side));
            NeoForge.EVENT_BUS.addListener(pre);NeoForge.EVENT_BUS.addListener(post);
            audit=FoundingMovementAudit.start(s.test(),s.colony(),true,"descent-inertia-"+side);
            audit.onObservedTick(observed->{
                try{
                    elapsed++;
                    s.test().assertTrue(s.actor().isAlive() && !s.actor().isRemoved() && s.actor().getUUID().equals(s.originalUuid())
                        && s.actor().getCitizenData().getEntity().orElse(null)==s.actor(),"The native descent must retain its original living actor");
                    s.test().assertTrue(s.level().isPositionEntityTicking(s.start()) && s.level().isPositionEntityTicking(s.turn())
                        && s.level().isPositionEntityTicking(s.target()) && s.level().isLoaded(s.cold().getWorldPosition())
                        && !s.level().isPositionEntityTicking(s.cold().getWorldPosition()),"Declared warm route and FULL-only neighbor must retain native activity throughout the walk");
                    s.test().assertTrue(s.level().isPositionEntityTicking(s.actor().blockPosition()),
                        "Native descent/inertia crossed into an inactive cell: "+s.actor().position());
                    s.test().assertTrue(observationFailure==null,"Read-only descent observation failed: "+observationFailure);
                    s.test().assertTrue(goal.failure==null,"Native descent failed before arrival: "+goal.failure);
                    if("ARRIVED".equals(goal.status) && activeFooting(s)){
                        s.test().assertTrue(sawRunUp && sawDescent && goal.routeAdmitted
                            && s.actor().blockPosition().getX()==s.turn().getX() && s.actor().getY()==s.turn().getY()
                            && s.actor().getZ()>s.turn().getZ()+3,"Arrival must follow the admitted native run-up, descent and lower-column turn");
                        if(++settledArrival>=12){
                            goal.done=true;audit.finish();closeQuietly();
                            com.mojang.logging.LogUtils.getLogger().info("DESCENT INERTIA PASS side={} nativeCalls={} ticks={} airborneAdvance={} unchangedActor=true poseWritesAfterSetup=0 trace={}",side,goal.calls,elapsed,goal.airborneWaypointAdvance,path);
                            cleanup(s);s.test().succeed();return;
                        }
                    }else{settledArrival=0;}
                    s.test().assertTrue(elapsed<240,"Native descent did not finish its finite admitted path before the deadline");
                    goal.enabled=true;
                }catch(Throwable failure){goal.done=true;closeQuietly();cleanup(s);throw problem(failure);}
            });
            com.mojang.logging.LogUtils.getLogger().info("DESCENT INERTIA START side={} start={} turn={} target={} outside={} poseWritesAfterSetup=0 trace={}",side,s.start(),s.turn(),s.target(),s.cold(),path);
        }
        private void observe(String phase){
            if(closed){return;}
            try{
                var actor=s.actor();var move=actor.getMoveControl();var data=new java.util.LinkedHashMap<String,Object>();
                data.put("tick",s.level().getGameTime());data.put("phase",phase);data.put("side",s.east()?"east":"west");data.put("observedInitialPhase",s.observedPhase());
                data.put("uuid",actor.getUUID());data.put("nativeEntityId",actor.getId());data.put("position",List.of(actor.getX(),actor.getY(),actor.getZ()));
                var velocity=actor.getDeltaMovement();data.put("velocity",List.of(velocity.x,velocity.y,velocity.z));
                data.put("yRot",actor.getYRot());data.put("sprinting",actor.isSprinting());data.put("forwardInput",actor.zza);
                data.put("onGround",actor.onGround());data.put("entityTicking",s.level().isPositionEntityTicking(actor.blockPosition()));
                data.put("start",s.start().toShortString());data.put("turn",s.turn().toShortString());data.put("target",s.target().toShortString());
                data.put("startActive",s.level().isPositionEntityTicking(s.start()));data.put("turnActive",s.level().isPositionEntityTicking(s.turn()));
                data.put("targetActive",s.level().isPositionEntityTicking(s.target()));data.put("outsideLoaded",s.level().isLoaded(s.cold().getWorldPosition()));
                data.put("outsideActive",s.level().isPositionEntityTicking(s.cold().getWorldPosition()));
                data.put("wanted",List.of(move.getWantedX(),move.getWantedY(),move.getWantedZ()));data.put("speed",move.getSpeedModifier());
                data.put("operation",String.valueOf(field(move,"operation")));data.put("jumpingTicks",field(move,"jumpingticks"));
                data.put("queuedJump",field(actor.getJumpControl(),"jump"));data.put("actorJumping",field(actor,"jumping"));
                data.put("nativeNavigationDone",actor.getNavigation().isDone());data.put("nativeSupport",String.valueOf(field(actor,"mainSupportingBlockPos")));
                data.put("status",goal.status);data.put("calls",goal.calls);data.put("routeAdmitted",goal.routeAdmitted);data.put("admittedSteps",goal.admitted.toString());
                data.put("airborneWaypointAdvance",goal.airborneWaypointAdvance);data.put("nextStep",String.valueOf(nextStep(actor)));
                var route=route(actor);data.put("remainingSteps",route==null?"none":String.valueOf(field(route,"steps")));
                if(!actor.onGround() && actor.getY()<s.start().getY()-.01 && actor.getY()>s.turn().getY()){sawDescent=true;}
                if(move.getSpeedModifier()>.99 && velocity.x*(s.east()?1:-1)>.06 && actor.getY()>=s.start().getY()-.01){sawRunUp=true;}
                output.write(new com.google.gson.Gson().toJson(data));output.newLine();output.flush();
            }catch(Throwable failure){observationFailure=failure.toString();}
        }
        private synchronized void closeQuietly(){if(closed){return;}closed=true;NeoForge.EVENT_BUS.unregister(pre);NeoForge.EVENT_BUS.unregister(post);try{if(output!=null){output.close();}}catch(java.io.IOException ignored){}}
    }

    private static boolean activeFooting(Scene s)throws Exception {return (boolean)method("activeDryFooting",ServerLevel.class,AbstractEntityCitizen.class).invoke(null,s.level(),s.actor());}
    private static Object route(AbstractEntityCitizen actor)throws Exception {var f=Class.forName("com.backwards.colonyautopilot.WorkstationWalk").getDeclaredField("routes");f.setAccessible(true);return ((Map<?,?>)f.get(null)).get(actor);}
    private static BlockPos nextStep(AbstractEntityCitizen actor)throws Exception {var r=route(actor);if(r==null){return null;}@SuppressWarnings("unchecked") var q=(java.util.ArrayDeque<BlockPos>)field(r,"steps");return q.peekFirst();}
    private static Object field(Object instance,String name)throws Exception {for(Class<?> type=instance.getClass();type!=null;type=type.getSuperclass()){try{Field f=type.getDeclaredField(name);f.setAccessible(true);return f.get(instance);}catch(NoSuchFieldException ignored){}}throw new NoSuchFieldException(name);}
    private static Method method(String name,Class<?>...parameters)throws Exception {var m=Class.forName("com.backwards.colonyautopilot.WorkstationWalk").getDeclaredMethod(name,parameters);m.setAccessible(true);return m;}
    private static RuntimeException problem(Throwable failure){return failure instanceof RuntimeException r?r:new IllegalStateException(failure);}
    private static void cleanup(Scene s){s.level().getChunkSource().removeRegionTicket(TicketType.FORCED,s.cold(),0,s.cold());IColonyManager.getInstance().deleteColonyByWorld(s.colony().getID(),false,s.level());s.owner().discard();for(var c:s.forced()){s.level().setChunkForced(c.x,c.z,false);}}
}
