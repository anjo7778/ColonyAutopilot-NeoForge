// GPL-3.0. Declared route-expiry refusal controls; not an unmodified walk or natural colony proof.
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
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

@GameTestHolder("colonyautopilot_route_expiry_guards")
@PrefixGameTestTemplate(false)
public final class FoundingRouteExpiryGuardGameTest {
    private enum Change { LATER_SUPPORT, EXACT_TARGET }
    // Geometry phases the ordinary route lifetime; neither clock nor expiry is written.
    private static final int UPPER_RUNUP = 17;
    private static final int WHOLE_WALK_LIMIT = 400;
    private record Scene(GameTestHelper test,ServerLevel level,Colony colony,FakePlayer owner,
        AbstractEntityCitizen actor,UUID originalUuid,BlockPos start,BlockPos upper,BlockPos lower,
        BlockPos target,List<ChunkPos> forced,Change change){}

    @GameTest(template="colony",batch="native_unpaid_route_expiry_guards",timeoutTicks=900)
    public static void anExpiredDescentRejectsAWithdrawnLaterSupport(GameTestHelper test)throws Exception {
        setup(test,Change.LATER_SUPPORT,0);
    }

    @GameTest(template="colony",batch="native_unpaid_route_expiry_guards",timeoutTicks=900)
    public static void anExpiredDescentRejectsAndCannotReviveForAChangedExactTarget(GameTestHelper test)throws Exception {
        setup(test,Change.EXACT_TARGET,0);
    }

    private static void setup(GameTestHelper test,Change change,int waited)throws Exception {
        var level=test.getLevel();var raw=test.absolutePos(new BlockPos(80000+change.ordinal()*8192,80,32));
        var hallPos=new BlockPos((raw.getX()>>4)*16+8,raw.getY(),(raw.getZ()>>4)*16+8);
        var forced=new ArrayList<ChunkPos>();
        for(int x=(hallPos.getX()-64)>>4;x<=(hallPos.getX()+64)>>4;x++){
            for(int z=(hallPos.getZ()-64)>>4;z<=(hallPos.getZ()+64)>>4;z++){
                level.getChunk(x,z);level.setChunkForced(x,z,true);forced.add(new ChunkPos(x,z));
            }
        }
        if(StructurePacks.getStructurePack("Caledonia")==null || !level.isPositionEntityTicking(hallPos)){
            test.assertTrue(waited<120,"Finite expiry fixture activity promotion did not complete");
            test.runAfterDelay(5,()->{try{setup(test,change,waited+5);}catch(Throwable failure){throw problem(failure);}});return;
        }
        var owner=FakePlayerFactory.get(level,new GameProfile(UUID.randomUUID(),"ExpiryGuard"));
        owner.setPos(Vec3.atBottomCenterOf(hallPos));owner.setInvulnerable(true);level.addNewPlayer(owner);
        var colony=(Colony)IColonyManager.getInstance().createColony(level,hallPos,owner,"Native unpaid route expiry guard "+change,"Caledonia");
        test.assertTrue(colony!=null,"The expiry fixture needs a registered native colony");
        NativeCoordinatedSiteGameTests.prepareGround(test,colony,hallPos);
        for(var pos:BlockPos.betweenClosed(hallPos.offset(-48,0,-48),hallPos.offset(48,5,48))){level.setBlockAndUpdate(pos,Blocks.AIR.defaultBlockState());}
        for(var entry:Map.of("growth.enabled","false","planning.realisticProgression","true","planning.hutProcurement","true",
            "strategy.mode","auto","strategy.allowSpending","true","providence.enabled","false","autoupgrade.enabled","false").entrySet()){
            test.assertTrue(ColonySettings.set(colony,ColonySettings.key(entry.getKey()),entry.getValue(),"GameTest",false)==null,
                "Could not set the declared expiry fixture option "+entry.getKey());
        }
        level.setDayTime(6000);
        NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutTownHall,hallPos,"fundamentals/townhall",0);
        var arrivals=colony.getSettings().getSetting(BuildingTownHall.MOVE_IN);if(arrivals.getValue()){arrivals.trigger();}
        var upper=hallPos.east(24).north(24);var lower=upper.north().below();
        var start=upper.south(UPPER_RUNUP);var target=lower.north(5);
        for(var pos:BlockPos.betweenClosed(upper.offset(-3,-4,-8),upper.offset(3,4,UPPER_RUNUP+3))){
            level.setBlockAndUpdate(pos,Blocks.AIR.defaultBlockState());
        }
        for(int x=-1;x<=1;x++){
            for(int n=0;n<=UPPER_RUNUP;n++){
                var at=upper.offset(x,0,n);level.setBlockAndUpdate(at.below(2),Blocks.DIRT.defaultBlockState());
                level.setBlockAndUpdate(at.below(),Blocks.GRASS_BLOCK.defaultBlockState());
            }
            for(int n=0;n<=5;n++){
                var at=lower.offset(x,0,-n);level.setBlockAndUpdate(at.below(),Blocks.GRASS_BLOCK.defaultBlockState());
            }
        }
        // The center support/headroom matches unchanged original5354/terminal
        // cells(126,70..74,107..108). The west adjacent upper shelf and east
        // noncolliding short grass also match the saved local neighborhood.
        level.setBlockAndUpdate(lower.west().below(),Blocks.DIRT.defaultBlockState());
        level.setBlockAndUpdate(upper.west().north().below(),Blocks.GRASS_BLOCK.defaultBlockState());
        level.setBlockAndUpdate(lower.east(),Blocks.SHORT_GRASS.defaultBlockState());
        level.setBlockAndUpdate(upper.east(),Blocks.SHORT_GRASS.defaultBlockState());
        var person=colony.getCitizenManager().createAndRegisterCivilianData();
        colony.getCitizenManager().spawnOrCreateCivilian(person,level,List.of(hallPos.north(2)),true);
        var actor=person.getEntity().orElseThrow();actor.setPersistenceRequired();actor.setNoAi(true);person.setSaturation(20);
        ((EntityCitizen)actor).getCitizenAI().setTickRate(0);
        var scene=new Scene(test,level,colony,owner,actor,actor.getUUID(),start,upper,lower,target,List.copyOf(forced),change);
        test.runAfterDelay(20,()->begin(scene,0));
    }

    private static void begin(Scene s,int waited){
        try{
            if(!s.level().isPositionEntityTicking(s.start()) || !s.level().isPositionEntityTicking(s.upper())
                || !s.level().isPositionEntityTicking(s.lower()) || !s.level().isPositionEntityTicking(s.target())){
                s.test().assertTrue(waited<120,"Declared expiry route must become native entity ticking");
                s.test().runAfterDelay(5,()->begin(s,waited+5));return;
            }
            for(var p:List.of(s.start(),s.upper(),s.lower(),s.target())){
                s.test().assertTrue(claimed(s,p),"Every declared expiry route endpoint must be within the native claim: "+p);
            }
            // Last setup pose. No clock, cache expiry, position, velocity,
            // orientation, ground flag or ticket writes occur in the walk.
            // The later-support case makes its one declared block withdrawal
            // only after witnessing the original route expire at the ledge.
            s.actor().setPos(Vec3.atBottomCenterOf(s.start()));s.actor().setYRot(180);s.actor().setYHeadRot(180);s.actor().setYBodyRot(180);
            s.actor().setDeltaMovement(Vec3.ZERO);s.actor().setOnGround(true);
            s.test().assertTrue(activeFooting(s),"The initial run-up must have supported native dry footing");
            var goal=new ExpiryGoal(s);s.actor().goalSelector.addGoal(0,goal);s.actor().setNoAi(false);new Run(s,goal).start();
        }catch(Throwable failure){cleanup(s);throw problem(failure);}
    }

    /** Native Goal calls the production entry point; only declared test inputs change. */
    private static final class ExpiryGoal extends Goal {
        private final Scene s;private Run observer;private boolean enabled,done,arrived,routeAdmitted;
        private boolean changed,removedAtChange,zeroAtChange,originalTargetRestored,witnessEdgesValid;
        private String failure;private int calls,heldCalls;private long admittedAt,initialExpires,changeAt,restoredAt;
        private List<BlockPos> admitted=List.of();private Object initialRoute;private BlockPos requestedTarget;
        private BlockPos withdrawnSupport;private String withdrawnBlock;
        ExpiryGoal(Scene scene){s=scene;requestedTarget=s.target();setFlags(EnumSet.of(Flag.MOVE));}
        @Override public boolean canUse(){return !done;}
        @Override public boolean canContinueToUse(){return !done;}
        @Override public boolean requiresUpdateEveryTick(){return true;}
        @Override public void start(){s.actor().getNavigation().stop();}
        @Override public void tick(){
            if(!enabled || done || failure!=null){return;}
            try{
                if(calls==0 && !activeFooting(s)){
                    if(observer!=null){observer.observe("awaiting-initial-native-footing");}return;
                }
                var before=route(s.actor());long now=s.level().getGameTime();
                boolean expired=before!=null && ((Number)field(before,"expires")).longValue()<now;
                boolean witness=!changed && expired && overlapsUpperSupport(s) && !activeFooting(s);
                if(observer!=null){observer.observe("goal-before");}
                if(witness){
                    @SuppressWarnings("unchecked")var pending=(java.util.ArrayDeque<BlockPos>)field(before,"steps");
                    if(before!=initialRoute || ((Number)field(before,"expires")).longValue()!=initialExpires
                        || !s.upper().equals(field(before,"from")) || !s.lower().equals(pending.peekFirst())
                        || !s.target().equals(field(before,"target")) || !Boolean.TRUE.equals(field(before,"exact"))
                        || !Boolean.FALSE.equals(field(before,"timber")) || !Boolean.TRUE.equals(field(before,"activeWork"))
                        || !remainingEdgesValid(s,before)){
                        failure="UNREPRODUCED: guard needs the original valid route, timer and unsupported descending edge";return;
                    }
                    witnessEdgesValid=true;changeAt=now;
                    if(s.change()==Change.LATER_SUPPORT){
                        var later=s.lower().north(3);withdrawnSupport=later.below();
                        if(!pending.contains(later) || later.distManhattan(s.lower())<3
                            || !dryEdge(s,s.upper(),s.lower()) || !s.level().getBlockState(withdrawnSupport).is(Blocks.GRASS_BLOCK)){
                            failure="UNREPRODUCED: declared distant support was not on the valid remaining path";return;
                        }
                        withdrawnBlock=s.level().getBlockState(withdrawnSupport).toString();
                        // Declared environment withdrawal, not a mining transaction.
                        // It changes neither the current edge nor any actor/cache/clock.
                        s.level().setBlockAndUpdate(withdrawnSupport,Blocks.AIR.defaultBlockState());
                        if(!s.level().getBlockState(withdrawnSupport).isAir() || !dryEdge(s,s.upper(),s.lower())
                            || remainingEdgesValid(s,before)){
                            failure="UNREPRODUCED: the distant withdrawal did not isolate a later invalid edge";return;
                        }
                    }else{
                        var alternative=s.target().east();
                        if(!claimed(s,alternative) || !dryEdge(s,s.target(),alternative)
                            || s.actor().position().distanceToSqr(Vec3.atBottomCenterOf(alternative))<.4){
                            failure="UNREPRODUCED: changed exact target must be distinct, active and supported";return;
                        }
                        requestedTarget=alternative;
                        if(!remainingEdgesValid(s,before)){
                            failure="UNREPRODUCED: target change must leave the original path physically valid";return;
                        }
                    }
                    changed=true;
                    if(observer!=null){observer.observe("declared-change-before-production");}
                }
                // Returning to the original request within the proposed finite grace
                // cannot revive a route that the target change already withdrew.
                if(changed && s.change()==Change.EXACT_TARGET && !originalTargetRestored && now-changeAt>=12){
                    requestedTarget=s.target();originalTargetRestored=true;restoredAt=now;
                    if(observer!=null){observer.observe("declared-original-target-request-restored");}
                }
                if(changed && (activeFooting(s) || !overlapsUpperSupport(s))){
                    failure="UNREPRODUCED: guard observation left its actual unsupported upper-support overlap";return;
                }
                calls++;
                arrived=(boolean)walkMethod("approachProspectingWork",ServerLevel.class,AbstractEntityCitizen.class,BlockPos.class)
                    .invoke(null,s.level(),s.actor(),requestedTarget);
                var after=route(s.actor());
                if(calls==1){
                    if(after==null){failure="UNREPRODUCED: the declared guard corridor received no production route";return;}
                    @SuppressWarnings("unchecked")var steps=(java.util.ArrayDeque<BlockPos>)field(after,"steps");
                    admitted=List.copyOf(steps);initialRoute=after;admittedAt=now;initialExpires=((Number)field(after,"expires")).longValue();
                    int lowerIndex=admitted.indexOf(s.lower());
                    if(initialExpires-now!=100 || lowerIndex<=0 || !admitted.get(lowerIndex-1).equals(s.upper())
                        || !admitted.getLast().equals(s.target()) || admitted.stream().anyMatch(p->!s.level().isPositionEntityTicking(p))){
                        failure="UNREPRODUCED: guard needs the normal100-tick exact upper/lower/target path: "+admitted;return;
                    }
                    for(var p:admitted){
                        boolean upper=p.getX()==s.upper().getX() && p.getY()==s.upper().getY()
                            && p.getZ()>=s.upper().getZ() && p.getZ()<=s.start().getZ();
                        boolean lower=p.getX()==s.lower().getX() && p.getY()==s.lower().getY()
                            && p.getZ()>=s.target().getZ() && p.getZ()<=s.lower().getZ();
                        if((!upper && !lower) || !claimed(s,p)){
                            failure="UNREPRODUCED: guard route used a shortcut or unclaimed cell: "+p;return;
                        }
                    }
                    routeAdmitted=true;
                }
                if(changed){
                    var move=s.actor().getMoveControl();
                    boolean zero=move.getSpeedModifier()==0 && move.getWantedX()==s.actor().getX()
                        && move.getWantedY()==s.actor().getY() && move.getWantedZ()==s.actor().getZ();
                    if(heldCalls==0){removedAtChange=after==null;zeroAtChange=zero;}
                    if(after!=null || !zero || arrived || !s.actor().getNavigation().isDone()){
                        failure="Expired unpaid route must withdraw and hold zero input after "+s.change()+
                            "; routePresent="+(after!=null)+" zero="+zero+" arrived="+arrived;
                    }else{heldCalls++;}
                }else if(arrived){
                    failure="UNREPRODUCED: guard arrived without the original expiry-overlap witness";
                }
                if(observer!=null){observer.observe("goal-after");}
            }catch(Throwable error){failure=error.toString();}
        }
    }

    private static final class Run {
        private final Scene s;private final ExpiryGoal goal;private final Consumer<EntityTickEvent.Pre> pre;
        private final Consumer<EntityTickEvent.Post> post;private BufferedWriter output;private FoundingMovementAudit audit;
        private boolean closed;private int elapsed,heldFrames;private String observationFailure;
        Run(Scene scene,ExpiryGoal controller){s=scene;goal=controller;controller.observer=this;
            pre=e->{if(e.getEntity()==s.actor()){observe("pre");}};post=e->{if(e.getEntity()==s.actor()){observe("post");}};}
        void start()throws Exception {
            var report=Path.of(System.getProperty("colonyautopilot.gameTestReport","founding.xml")).toAbsolutePath();
            var path=report.resolveSibling(report.getFileName().toString().replaceFirst("\\.xml$","")+"-route-expiry-guard-"+s.change()+".jsonl");
            Files.createDirectories(path.getParent());output=Files.newBufferedWriter(path);
            Runtime.getRuntime().addShutdownHook(new Thread(this::closeQuietly,"expiry-guard-observer-"+s.change()));
            NeoForge.EVENT_BUS.addListener(pre);NeoForge.EVENT_BUS.addListener(post);
            audit=FoundingMovementAudit.start(s.test(),s.colony(),true,"route-expiry-guard-"+s.change().name().toLowerCase(java.util.Locale.ROOT).replace('_','-'));
            audit.onObservedTick(observed->{
                try{
                    elapsed++;
                    s.test().assertTrue(s.actor().isAlive() && !s.actor().isRemoved() && s.actor().getUUID().equals(s.originalUuid())
                        && s.actor().getCitizenData().getEntity().orElse(null)==s.actor(),"Expiry guards must retain the original living native actor");
                    s.test().assertTrue(s.level().isPositionEntityTicking(s.actor().blockPosition())
                        && s.level().isPositionEntityTicking(s.start()) && s.level().isPositionEntityTicking(s.target()),
                        "Expiry guards cannot attribute a hold to inactive endpoints or actor");
                    s.test().assertTrue(observationFailure==null,"Read-only expiry guard observation failed: "+observationFailure);
                    s.test().assertTrue(goal.failure==null,"Native expiry guard fixture: "+goal.failure);
                    if(goal.changed){
                        s.test().assertTrue(goal.routeAdmitted && goal.witnessEdgesValid && goal.removedAtChange && goal.zeroAtChange,
                            "Both guards require the original valid expiry phase and immediate route withdrawal/zero command");
                        s.test().assertTrue(!activeFooting(s) && overlapsUpperSupport(s) && dryEdge(s,s.upper(),s.lower()),
                            "The unchanged current edge must keep the original actor in unsupported overlap throughout the refusal");
                        s.test().assertTrue(route(s.actor())==null && !goal.arrived && s.actor().getNavigation().isDone(),
                            "No route or native fallback may revive while the actor lacks supported admission footing");
                        if(++heldFrames>=60 && goal.heldCalls>=60){
                            s.test().assertTrue(s.change()!=Change.EXACT_TARGET || goal.originalTargetRestored
                                && goal.restoredAt-goal.changeAt==12,
                                "The exact-target guard must also refuse the restored original request within the finite expiry grace");
                            goal.done=true;audit.finish();closeQuietly();
                            com.mojang.logging.LogUtils.getLogger().info("ROUTE EXPIRY GUARD PASS change={} ticks={} calls={} heldCalls={} heldFrames={} admittedAt={} originalExpires={} changedAt={} restoredAt={} support={} oldBlock={} poseWritesAfterSetup=0 cacheClockExpiryWrites=0 trace={}",
                                s.change(),elapsed,goal.calls,goal.heldCalls,heldFrames,goal.admittedAt,goal.initialExpires,goal.changeAt,goal.restoredAt,goal.withdrawnSupport,goal.withdrawnBlock,path);
                            cleanup(s);s.test().succeed();return;
                        }
                    }
                    s.test().assertTrue(elapsed<WHOLE_WALK_LIMIT,"UNREPRODUCED: expiry guard missed its actual phase or finite observation limit");
                    goal.enabled=true;
                }catch(Throwable failure){goal.done=true;closeQuietly();cleanup(s);throw problem(failure);}
            });
            com.mojang.logging.LogUtils.getLogger().info("ROUTE EXPIRY GUARD START change={} runup={} start={} upper={} lower={} target={} declaredEnvironmentOrTargetChange=true routeExpiryWrites=0 poseWritesAfterSetup=0 trace={}",
                s.change(),UPPER_RUNUP,s.start(),s.upper(),s.lower(),s.target(),path);
        }
        private void observe(String phase){
            if(closed){return;}
            try{
                var actor=s.actor();var move=actor.getMoveControl();var row=new LinkedHashMap<String,Object>();
                row.put("tick",s.level().getGameTime());row.put("phase",phase);row.put("case",s.change());row.put("calls",goal.calls);
                row.put("uuid",actor.getUUID());row.put("nativeEntityId",actor.getId());
                row.put("position",List.of(actor.getX(),actor.getY(),actor.getZ()));var velocity=actor.getDeltaMovement();
                row.put("velocity",List.of(velocity.x,velocity.y,velocity.z));row.put("yRot",actor.getYRot());
                row.put("sprinting",actor.isSprinting());row.put("forwardInput",actor.zza);row.put("onGround",actor.onGround());
                row.put("entityTicking",s.level().isPositionEntityTicking(actor.blockPosition()));row.put("activeDryFooting",activeFooting(s));
                row.put("upperSupportOverlap",overlapsUpperSupport(s));row.put("nativeSupport",String.valueOf(field(actor,"mainSupportingBlockPos")));
                row.put("standingCell",walkMethod("standingCell",ServerLevel.class,AbstractEntityCitizen.class).invoke(null,s.level(),actor).toString());
                row.put("wanted",List.of(move.getWantedX(),move.getWantedY(),move.getWantedZ()));row.put("speed",move.getSpeedModifier());
                row.put("operation",String.valueOf(field(move,"operation")));row.put("queuedJump",field(actor.getJumpControl(),"jump"));
                row.put("nativeNavigationDone",actor.getNavigation().isDone());row.put("route",describeRoute(actor));
                row.put("admittedAt",goal.admittedAt);row.put("initialExpires",goal.initialExpires);row.put("changed",goal.changed);
                row.put("changeAt",goal.changeAt);row.put("requestedTarget",goal.requestedTarget.toString());
                row.put("removedAtChange",goal.removedAtChange);row.put("zeroAtChange",goal.zeroAtChange);
                row.put("witnessEdgesValidBeforeChange",goal.witnessEdgesValid);row.put("heldCalls",goal.heldCalls);row.put("heldFrames",heldFrames);
                row.put("originalTargetRestored",goal.originalTargetRestored);row.put("restoredAt",goal.restoredAt);
                row.put("withdrawnSupport",String.valueOf(goal.withdrawnSupport));row.put("withdrawnBlock",goal.withdrawnBlock);
                row.put("arrived",goal.arrived);row.put("failure",goal.failure);
                output.write(new com.google.gson.Gson().toJson(row));output.newLine();output.flush();
            }catch(Throwable failure){observationFailure=failure.toString();}
        }
        private synchronized void closeQuietly(){if(closed){return;}closed=true;NeoForge.EVENT_BUS.unregister(pre);NeoForge.EVENT_BUS.unregister(post);try{if(output!=null){output.close();}}catch(java.io.IOException ignored){}}
    }

    private static boolean dryEdge(Scene s,BlockPos from,BlockPos next)throws Exception {
        return (boolean)walkMethod("dryEdge",ServerLevel.class,BlockPos.class,BlockPos.class).invoke(null,s.level(),from,next);
    }

    private static boolean overlapsUpperSupport(Scene s){
        var actor=s.actor();var box=actor.getBoundingBox();
        return actor.onGround() && actor.blockPosition().equals(s.lower().above()) && Math.abs(actor.getY()-s.upper().getY())<1e-9
            && box.maxZ>s.upper().getZ() && box.minZ<s.upper().getZ()+1
            && box.maxX>s.upper().getX() && box.minX<s.upper().getX()+1;
    }
    private static boolean activeFooting(Scene s)throws Exception {return (boolean)walkMethod("activeDryFooting",ServerLevel.class,AbstractEntityCitizen.class).invoke(null,s.level(),s.actor());}
    /** Read-only current geometry/activity checks; this does not create or renew any route. */
    private static boolean remainingEdgesValid(Scene s,Object route)throws Exception {
        var from=(BlockPos)field(route,"from");
        if(!s.level().isPositionEntityTicking(s.target()) || !s.level().isPositionEntityTicking(from)){return false;}
        @SuppressWarnings("unchecked")var pending=(java.util.ArrayDeque<BlockPos>)field(route,"steps");
        if(pending.isEmpty()){return false;}
        for(var next:pending){
            if(!s.level().isPositionEntityTicking(next) || !claimed(s,next)
                || !(boolean)walkMethod("dryEdge",ServerLevel.class,BlockPos.class,BlockPos.class).invoke(null,s.level(),from,next)){return false;}
            from=next;
        }
        return from.equals(s.target());
    }
    private static boolean claimed(Scene s,BlockPos pos)throws Exception {
        var method=Class.forName("com.backwards.colonyautopilot.DistrictPlanning").getDeclaredMethod("claimedAnchor",com.minecolonies.api.colony.IColony.class,ServerLevel.class,BlockPos.class);
        method.setAccessible(true);return (boolean)method.invoke(null,s.colony(),s.level(),pos);
    }
    private static Map<String,Object> describeRoute(AbstractEntityCitizen actor)throws Exception {
        var route=route(actor);if(route==null){return Map.of("present",false);}
        var row=new LinkedHashMap<String,Object>();row.put("present",true);row.put("identity",System.identityHashCode(route));
        for(var name:List.of("target","from","steps","exact","timber","activeWork","expires")){
            var value=field(route,name);row.put(name,value instanceof Number || value instanceof Boolean?value:String.valueOf(value));
        }
        return row;
    }
    private static Object route(AbstractEntityCitizen actor)throws Exception {var field=Class.forName("com.backwards.colonyautopilot.WorkstationWalk").getDeclaredField("routes");field.setAccessible(true);return ((Map<?,?>)field.get(null)).get(actor);}
    private static Object field(Object instance,String name)throws Exception {for(Class<?> type=instance.getClass();type!=null;type=type.getSuperclass()){try{Field field=type.getDeclaredField(name);field.setAccessible(true);return field.get(instance);}catch(NoSuchFieldException ignored){}}throw new NoSuchFieldException(name);}
    private static Method walkMethod(String name,Class<?>...parameters)throws Exception {var method=Class.forName("com.backwards.colonyautopilot.WorkstationWalk").getDeclaredMethod(name,parameters);method.setAccessible(true);return method;}
    private static RuntimeException problem(Throwable failure){return failure instanceof RuntimeException error?error:new IllegalStateException(failure);}
    private static void cleanup(Scene s){IColonyManager.getInstance().deleteColonyByWorld(s.colony().getID(),false,s.level());s.owner().discard();for(var chunk:s.forced()){s.level().setChunkForced(chunk.x,chunk.z,false);}}
}
