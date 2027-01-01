// GPL-3.0. Declared native turn-and-rise boundary, not a natural colony proof.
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

@GameTestHolder("colonyautopilot_turn_rise")
@PrefixGameTestTemplate(false)
public final class FoundingTurnRiseGameTest {
    private record Scene(GameTestHelper test,ServerLevel level,Colony colony,FakePlayer owner,
        AbstractEntityCitizen actor,BlockPos start,BlockPos target,ChunkPos cold,List<ChunkPos> forced,boolean east,boolean dry){}

    @GameTest(template="colony",batch="dry_turn_rise_east",timeoutTicks=700)
    public static void aNorthwardDryRiseKeepsItsNativeBodyInsideTheEastActivityBoundary(GameTestHelper test)throws Exception {
        setup(test,true,true,0);
    }

    @GameTest(template="colony",batch="dry_turn_rise_west",timeoutTicks=700)
    public static void aMirroredNorthwardDryRiseKeepsItsNativeBodyInsideTheWestActivityBoundary(GameTestHelper test)throws Exception {
        setup(test,false,true,0);
    }

    @GameTest(template="colony",batch="ordinary_turn_rise_east",timeoutTicks=700)
    public static void anOrdinaryTimberApproachAlsoTurnsBeforeItsNativeEastBoundaryRise(GameTestHelper test)throws Exception {
        setup(test,true,false,0);
    }

    @GameTest(template="colony",batch="ordinary_turn_rise_west",timeoutTicks=700)
    public static void aMirroredTimberApproachAlsoTurnsBeforeItsNativeWestBoundaryRise(GameTestHelper test)throws Exception {
        setup(test,false,false,0);
    }

    private static void setup(GameTestHelper test,boolean east,boolean dry,int waited)throws Exception {
        var level=test.getLevel();var raw=test.absolutePos(new BlockPos(68000+(dry?0:1024)+(east?0:512),80,32));
        var hallPos=new BlockPos((raw.getX()>>4)*16+8,raw.getY(),(raw.getZ()>>4)*16+8);
        // The finite fixture first promotes a bounded square using real native
        // tickets, then demotes just the declared outside column to FULL only.
        for(int x=(hallPos.getX()-96)>>4;x<=(hallPos.getX()+96)>>4;x++)for(int z=(hallPos.getZ()-96)>>4;z<=(hallPos.getZ()+96)>>4;z++){
            level.getChunk(x,z,ChunkStatus.FULL,true);
        }
        var forced=new ArrayList<ChunkPos>();
        for(int x=(hallPos.getX()-64)>>4;x<=(hallPos.getX()+64)>>4;x++)for(int z=(hallPos.getZ()-64)>>4;z<=(hallPos.getZ()+64)>>4;z++){
            level.getChunk(x,z);level.setChunkForced(x,z,true);forced.add(new ChunkPos(x,z));
        }
        if(StructurePacks.getStructurePack("Caledonia")==null || !level.isPositionEntityTicking(hallPos)){
            test.assertTrue(waited<120,"Finite turn/rise fixture activity promotion did not complete");
            test.runAfterDelay(5,()->{try{setup(test,east,dry,waited+5);}catch(Throwable failure){throw problem(failure);}});return;
        }
        var owner=FakePlayerFactory.get(level,new GameProfile(UUID.randomUUID(),"TurnRiseBoundary"));
        owner.setPos(Vec3.atBottomCenterOf(hallPos));owner.setInvulnerable(true);level.addNewPlayer(owner);
        var colony=(Colony)IColonyManager.getInstance().createColony(level,hallPos,owner,"Native turn before rise","Caledonia");
        test.assertTrue(colony!=null,"The turn/rise fixture needs a registered native colony");
        NativeCoordinatedSiteGameTests.prepareGround(test,colony,hallPos);
        for(var pos:BlockPos.betweenClosed(hallPos.offset(-48,0,-48),hallPos.offset(48,5,48))){level.setBlockAndUpdate(pos,Blocks.AIR.defaultBlockState());}
        for(var entry:Map.of("growth.enabled","false","planning.realisticProgression","true","planning.hutProcurement","true",
            "strategy.mode","auto","strategy.allowSpending","true","providence.enabled","false","autoupgrade.enabled","false").entrySet()){
            test.assertTrue(ColonySettings.set(colony,ColonySettings.key(entry.getKey()),entry.getValue(),"GameTest",false)==null,
                "Could not set the declared turn/rise fixture option "+entry.getKey());
        }
        level.setDayTime(6000);
        NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutTownHall,hallPos,"fundamentals/townhall",0);
        var arrivals=colony.getSettings().getSetting(BuildingTownHall.MOVE_IN);if(arrivals.getValue()){arrivals.trigger();}
        var cold=new ChunkPos(east?hallPos.east(48):hallPos.west(48));
        int startX=east?cold.getMinBlockX()-1:cold.getMaxBlockX()+1;
        var start=new BlockPos(startX,hallPos.getY(),hallPos.getZ()+2);var target=start.north().above();
        // The upper terrace physically extends outside the activity boundary.
        // A wrong native heading can cross it; no wall hides the overshoot.
        for(var pos:BlockPos.betweenClosed(start.offset(-3,0,-4),start.offset(3,0,-1))){level.setBlockAndUpdate(pos,Blocks.DIRT.defaultBlockState());}
        var person=colony.getCitizenManager().createAndRegisterCivilianData();
        colony.getCitizenManager().spawnOrCreateCivilian(person,level,List.of(hallPos.north(2)),true);
        var actor=person.getEntity().orElseThrow();actor.setPersistenceRequired();actor.setNoAi(true);person.setSaturation(20);
        ((EntityCitizen)actor).getCitizenAI().setTickRate(0);
        var scene=new Scene(test,level,colony,owner,actor,start,target,cold,List.copyOf(forced),east,dry);
        test.runAfterDelay(20,()->warm(scene,0));
    }

    private static void warm(Scene s,int waited){
        try{
            var outside=s.east()?s.start().east():s.start().west();
            if(!s.level().isPositionEntityTicking(s.start()) || !s.level().isPositionEntityTicking(s.target())
                || !s.level().isPositionEntityTicking(outside)){
                s.test().assertTrue(waited<120,"Declared start, target and outside terrace must first become native entity ticking");
                s.test().runAfterDelay(5,()->warm(s,waited+5));return;
            }
            s.level().getChunkSource().addRegionTicket(TicketType.FORCED,s.cold(),0,s.cold());
            s.level().setChunkForced(s.cold().x,s.cold().z,false);
            awaitBoundary(s,0);
        }catch(Throwable failure){cleanup(s);throw problem(failure);}
    }

    private static void awaitBoundary(Scene s,int waited){
        try{
            var outside=s.east()?s.start().east():s.start().west();
            if(!s.level().isLoaded(outside) || s.level().isPositionEntityTicking(outside)){
                s.test().assertTrue(waited<120,"The adjacent declared terrace must become FULL loaded but not entity ticking");
                s.test().runAfterDelay(5,()->awaitBoundary(s,waited+5));return;
            }
            s.test().assertTrue(s.level().isPositionEntityTicking(s.start()) && s.level().isPositionEntityTicking(s.target()),
                "Both actual start and intended one-block ascent must remain entity ticking after demotion");
            // Final declared setup only. The walking interval never assigns a
            // position, rotation, velocity, support, world block or ticket.
            double fraction=s.east()?.4346998563044:.5653001436956;
            s.actor().setPos(s.start().getX()+fraction,s.start().getY(),s.start().getZ()+.30624392042245);
            s.actor().setYRot(0);s.actor().setYHeadRot(0);s.actor().setYBodyRot(0);
            s.actor().setDeltaMovement(Vec3.ZERO);s.actor().setOnGround(true);
            s.test().assertTrue((boolean)method("activeDryFooting",ServerLevel.class,AbstractEntityCitizen.class).invoke(null,s.level(),s.actor()),
                "The mirrored initial pose must have actual supported dry footing inside the warm column");
            var goal=new RiseGoal(s);s.actor().goalSelector.addGoal(0,goal);s.actor().setNoAi(false);
            new Run(s,goal).start();
        }catch(Throwable failure){cleanup(s);throw problem(failure);}
    }

    /** Native goal scheduling owns the normal move and jump controllers. */
    private static final class RiseGoal extends Goal {
        private final Scene s;
        private boolean enabled,prepared,done;
        private String status="WAITING_FOR_FIRST_AUDIT",failure;
        private int calls;
        RiseGoal(Scene scene){s=scene;setFlags(EnumSet.of(Flag.MOVE,Flag.JUMP));}
        @Override public boolean canUse(){return !done;}
        @Override public boolean canContinueToUse(){return !done;}
        @Override public boolean requiresUpdateEveryTick(){return true;}
        @Override public void start(){s.actor().getNavigation().stop();}
        @Override public void tick(){
            if(!enabled || done || failure!=null){return;}
            try{
                if(!prepared){
                    // Let the native gravity/contact step establish its actual
                    // first landing after the declared zero-velocity setup.
                    // This waits; it never repairs the actor's pose or footing.
                    if(!s.actor().onGround()){status="WAITING_FOR_NATIVE_FOOTING";return;}
                    if(s.dry()){
                        var endpoint=(BlockPos)method("prepareDry",ServerLevel.class,AbstractEntityCitizen.class,BlockPos.class,boolean.class,boolean.class)
                            .invoke(null,s.level(),s.actor(),s.target(),true,false);
                        if(!s.target().equals(endpoint)){failure="The finite warm ascent was not admitted: "+endpoint;return;}
                        var route=route(s.actor(),true);
                        @SuppressWarnings("unchecked") var steps=(java.util.ArrayDeque<BlockPos>)field(route,"steps");
                        if(!s.start().equals(field(route,"from")) || steps.size()!=1 || !steps.getFirst().equals(s.target())
                            || steps.stream().anyMatch(p->!s.level().isPositionEntityTicking(p))){
                            failure="The fixture must admit exactly the declared active northward rising edge";return;
                        }
                    }
                    prepared=true;
                }
                calls++;
                if(s.dry()){
                    status=method("approachDry",ServerLevel.class,AbstractEntityCitizen.class,BlockPos.class,boolean.class,boolean.class)
                        .invoke(null,s.level(),s.actor(),s.target(),true,false).toString();
                }else{
                    boolean near=(boolean)method("approach",ServerLevel.class,AbstractEntityCitizen.class,BlockPos.class,boolean.class,boolean.class)
                        .invoke(null,s.level(),s.actor(),s.target(),true,true);
                    // The ordinary helper's distance result is permitted in
                    // midair; fixture success still needs a real native landing.
                    status=near?(s.actor().onGround()?"ARRIVED":"NEAR_AWAITING_LANDING"):"WALKING";
                    if(calls==1){
                        var route=route(s.actor(),false);
                        @SuppressWarnings("unchecked") var steps=route==null?null:(java.util.ArrayDeque<BlockPos>)field(route,"steps");
                        if(steps==null || steps.size()!=1 || !steps.getFirst().equals(s.target())){
                            failure="The ordinary helper must select the same declared warm rising edge";return;
                        }
                    }
                }
                if("UNAVAILABLE".equals(status)){failure="Admitted native rise left its proved edge before arrival";}
            }catch(Throwable error){failure=error.toString();}
        }
    }

    private static final class Run {
        private final Scene s;private final RiseGoal goal;
        private final Consumer<EntityTickEvent.Pre> pre;
        private final Consumer<EntityTickEvent.Post> post;
        private BufferedWriter output;private FoundingMovementAudit audit;
        private boolean closed,sawAirborne;private int elapsed;private String observationFailure;
        Run(Scene scene,RiseGoal controller){
            s=scene;goal=controller;
            pre=event->{if(event.getEntity()==s.actor()){observe("pre");}};
            post=event->{if(event.getEntity()==s.actor()){observe("post");}};
        }
        void start()throws Exception {
            String side=(s.dry()?"dry-":"ordinary-")+(s.east()?"east":"west");
            var report=Path.of(System.getProperty("colonyautopilot.gameTestReport","founding.xml")).toAbsolutePath();
            var path=report.resolveSibling(report.getFileName().toString().replaceFirst("\\.xml$","")+"-turn-rise-"+side+".jsonl");
            Files.createDirectories(path.getParent());output=Files.newBufferedWriter(path);
            Runtime.getRuntime().addShutdownHook(new Thread(this::closeQuietly,"turn-rise-observer-"+side));
            NeoForge.EVENT_BUS.addListener(pre);NeoForge.EVENT_BUS.addListener(post);
            audit=FoundingMovementAudit.start(s.test(),s.colony(),true,"turn-rise-"+side);
            audit.onObservedTick(observed->{
                try{
                    elapsed++;
                    s.test().assertTrue(s.actor().isAlive() && !s.actor().isRemoved(),"The native rise must retain its original living actor");
                    s.test().assertTrue(s.level().isPositionEntityTicking(s.start()) && s.level().isPositionEntityTicking(s.target())
                        && s.level().isLoaded(s.cold().getWorldPosition()) && !s.level().isPositionEntityTicking(s.cold().getWorldPosition()),
                        "The declared warm edge and FULL-only neighboring chunk must retain their activity throughout the walk");
                    s.test().assertTrue(s.level().isPositionEntityTicking(s.actor().blockPosition()),"Native turn/rise crossed into an inactive cell: "+s.actor().position());
                    s.test().assertTrue(observationFailure==null,"Read-only turn/rise observation failed: "+observationFailure);
                    s.test().assertTrue(goal.failure==null,"Native turn/rise failed before arrival: "+goal.failure);
                    if("ARRIVED".equals(goal.status)){
                        s.test().assertTrue(sawAirborne && s.actor().onGround() && s.actor().blockPosition().equals(s.target())
                            && (boolean)method("activeDryFooting",ServerLevel.class,AbstractEntityCitizen.class).invoke(null,s.level(),s.actor()),
                            "Arrival must follow a real native jump onto the exact warm supported target");
                        goal.done=true;audit.finish();closeQuietly();
                        com.mojang.logging.LogUtils.getLogger().info("TURN RISE PASS side={} nativeCalls={} ticks={} nativeJump=true unchangedActor=true poseWritesAfterSetup=0 trace={}",side,goal.calls,elapsed,path);
                        cleanup(s);s.test().succeed();return;
                    }
                    s.test().assertTrue(elapsed<160,"Native turn/rise did not finish its one declared edge before the finite deadline");
                    goal.enabled=true;
                }catch(Throwable failure){goal.done=true;closeQuietly();cleanup(s);throw problem(failure);}
            });
            com.mojang.logging.LogUtils.getLogger().info("TURN RISE START side={} from={} target={} outside={} fromActive={} targetActive={} outsideLoaded={} outsideActive=false initialYaw=0 poseWritesAfterSetup=0 trace={}",
                side,s.start(),s.target(),s.cold(),s.level().isPositionEntityTicking(s.start()),s.level().isPositionEntityTicking(s.target()),
                s.level().isLoaded(s.cold().getWorldPosition()),path);
        }
        private void observe(String phase){
            if(closed){return;}
            try{
                var actor=s.actor();var move=actor.getMoveControl();var data=new java.util.LinkedHashMap<String,Object>();
                data.put("tick",s.level().getGameTime());data.put("phase",phase);data.put("side",s.east()?"east":"west");data.put("dry",s.dry());
                data.put("position",List.of(actor.getX(),actor.getY(),actor.getZ()));
                var velocity=actor.getDeltaMovement();data.put("velocity",List.of(velocity.x,velocity.y,velocity.z));
                data.put("yRot",actor.getYRot());data.put("headYaw",actor.getYHeadRot());data.put("bodyYaw",actor.yBodyRot);
                data.put("onGround",actor.onGround());data.put("entityTicking",s.level().isPositionEntityTicking(actor.blockPosition()));
                data.put("startActive",s.level().isPositionEntityTicking(s.start()));data.put("targetActive",s.level().isPositionEntityTicking(s.target()));
                data.put("outsideLoaded",s.level().isLoaded(s.cold().getWorldPosition()));data.put("outsideActive",s.level().isPositionEntityTicking(s.cold().getWorldPosition()));
                data.put("wanted",List.of(move.getWantedX(),move.getWantedY(),move.getWantedZ()));data.put("speed",move.getSpeedModifier());
                data.put("operation",String.valueOf(field(move,"operation")));data.put("jumpingTicks",field(move,"jumpingticks"));
                data.put("queuedJump",field(actor.getJumpControl(),"jump"));data.put("actorJumping",field(actor,"jumping"));
                data.put("nativeNavigationDone",actor.getNavigation().isDone());data.put("nativeSupport",String.valueOf(field(actor,"mainSupportingBlockPos")));
                data.put("status",goal.status);data.put("nativeGoalCalls",goal.calls);
                var route=route(actor,s.dry());data.put("routePresent",route!=null);
                if(route!=null){if(s.dry()){data.put("routeFrom",((BlockPos)field(route,"from")).toShortString());}data.put("steps",String.valueOf(field(route,"steps")));}
                if(!actor.onGround() && actor.getY()>s.start().getY()+.1){sawAirborne=true;}
                output.write(new com.google.gson.Gson().toJson(data));output.newLine();output.flush();
            }catch(Throwable failure){observationFailure=failure.toString();}
        }
        private synchronized void closeQuietly(){
            if(closed){return;}closed=true;NeoForge.EVENT_BUS.unregister(pre);NeoForge.EVENT_BUS.unregister(post);
            try{if(output!=null){output.close();}}catch(java.io.IOException ignored){}
        }
    }

    private static Object route(AbstractEntityCitizen actor,boolean dry)throws Exception {
        var field=Class.forName("com.backwards.colonyautopilot.WorkstationWalk").getDeclaredField(dry?"dryRoutes":"routes");field.setAccessible(true);
        return ((Map<?,?>)field.get(null)).get(actor);
    }
    private static Object field(Object instance,String name)throws Exception {
        for(Class<?> type=instance.getClass();type!=null;type=type.getSuperclass()){
            try{Field field=type.getDeclaredField(name);field.setAccessible(true);return field.get(instance);}
            catch(NoSuchFieldException ignored){}
        }
        throw new NoSuchFieldException(name);
    }
    private static Method method(String name,Class<?>...parameters)throws Exception {
        var method=Class.forName("com.backwards.colonyautopilot.WorkstationWalk").getDeclaredMethod(name,parameters);method.setAccessible(true);return method;
    }
    private static RuntimeException problem(Throwable failure){return failure instanceof RuntimeException r?r:new IllegalStateException(failure);}
    private static void cleanup(Scene s){
        s.level().getChunkSource().removeRegionTicket(TicketType.FORCED,s.cold(),0,s.cold());
        IColonyManager.getInstance().deleteColonyByWorld(s.colony().getID(),false,s.level());s.owner().discard();
        for(var chunk:s.forced()){s.level().setChunkForced(chunk.x,chunk.z,false);}
    }
}
