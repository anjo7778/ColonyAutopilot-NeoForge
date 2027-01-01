// GPL-3.0. Declared finite native routes and transaction boundaries, not whole-colony acceptance.
package fixture;

import com.backwards.colonyautopilot.ColonySettings;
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
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingTownHall;
import com.minecolonies.core.colony.workorders.WorkOrderBuilding;
import com.minecolonies.api.colony.workorders.WorkOrderType;
import com.minecolonies.core.entity.citizen.EntityCitizen;
import com.minecolonies.core.tileentities.TileEntityRack;
import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.items.IItemHandler;

import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@GameTestHolder("colonyautopilot_dry_travel")
@PrefixGameTestTemplate(false)
public final class FoundingDryTravelGameTest {
    private static final String CARGO="colonyautopilot:founding_log";
    private static final String DRY_CARGO="colonyautopilot:founding_dry_cargo_hall";
    private record Scene(GameTestHelper test,ServerLevel level,Colony colony,FakePlayer owner,IBuilding hall,
        TileEntityRack rack,AbstractEntityCitizen actor,BlockPos target,ItemStack pick){}

    @GameTest(template="colony",batch="dry_mining_admission",timeoutTicks=400)
    public static void aWaterSeparatedSourceCannotReserveAnUnprovedMiningTrip(GameTestHelper test)throws Exception {start(test,0);}

    @GameTest(template="colony",batch="dry_mining_round_trip",timeoutTicks=5000)
    public static void onePaidCutWalksAroundWaterAndWaitsForItsActualDryReturn(GameTestHelper test)throws Exception {start(test,1);}

    @GameTest(template="colony",batch="dry_mining_airborne_arrival",timeoutTicks=400)
    public static void anInRangeAirborneArrivalRetainsItsExactRawWorkUntilLanding(GameTestHelper test)throws Exception {start(test,2);}

    @GameTest(template="colony",batch="dry_mining_held_arbitration",timeoutTicks=500)
    public static void aHeldPaidReturnCannotBatchMineOrBecomeAParcelWhileAnotherHelperWorks(GameTestHelper test)throws Exception {start(test,3);}

    @GameTest(template="colony",batch="dry_mining_descending_round_trip",timeoutTicks=5000)
    public static void aPaidMiningTripDescendsSeveralDryEdgesAndReturnsItsRealCargo(GameTestHelper test)throws Exception {start(test,4);}

    private static void start(GameTestHelper test,int kind)throws Exception {start(test,kind,0);}

    private static void start(GameTestHelper test,int kind,int waited)throws Exception {
        var level=test.getLevel();var at=test.absolutePos(new BlockPos(52000+kind*512,80,32));
        int minChunkX=(at.getX()-48)>>4,maxChunkX=(at.getX()+48)>>4;
        int minChunkZ=(at.getZ()-48)>>4,maxChunkZ=(at.getZ()+48)>>4;
        // Complete only the native radius-two FULL prerequisite around the
        // existing fixture domain; no extra chunk receives a forced ticket.
        for(int x=minChunkX-2;x<=maxChunkX+2;x++)for(int z=minChunkZ-2;z<=maxChunkZ+2;z++){
            level.getChunk(x,z,net.minecraft.world.level.chunk.status.ChunkStatus.FULL,true);
        }
        int active=0,total=(maxChunkX-minChunkX+1)*(maxChunkZ-minChunkZ+1);
        for(int x=minChunkX;x<=maxChunkX;x++)for(int z=minChunkZ;z<=maxChunkZ;z++){
            level.getChunk(x,z);level.setChunkForced(x,z,true);
            if(level.isPositionEntityTicking(new BlockPos(x*16+8,at.getY(),z*16+8))){active++;}
        }
        if(StructurePacks.getStructurePack("Caledonia")==null){
            test.runAfterDelay(5,()->{try{start(test,kind,waited);}catch(Exception failure){throw fail(failure);}});return;
        }
        com.mojang.logging.LogUtils.getLogger().info("[DRY FIXTURE ACTIVITY] kind={} waited={} activeChunks={}/{} fullHaloChunks=2 extraForcedChunks=0",kind,waited,active,total);
        if(active!=total){
            test.assertTrue(waited<100,"The original dry fixture domain must become entity ticking before citizen creation; active="+active+"/"+total);
            test.runAfterDelay(5,()->{try{start(test,kind,waited+5);}catch(Exception failure){throw fail(failure);}});return;
        }
        var owner=FakePlayerFactory.get(level,new GameProfile(UUID.randomUUID(),"DryTravelFixture"));
        owner.setPos(Vec3.atBottomCenterOf(at));owner.setInvulnerable(true);level.addNewPlayer(owner);
        var colony=(Colony)IColonyManager.getInstance().createColony(level,at,owner,"Finite paid dry route","Caledonia");
        NativeCoordinatedSiteGameTests.prepareGround(test,colony,at);
        for(var pos:BlockPos.betweenClosed(at.offset(-48,0,-48),at.offset(48,4,48))){level.setBlockAndUpdate(pos,Blocks.AIR.defaultBlockState());}
        // A real water shortcut lies between the Hall and the exposed source.
        // The success case has existing dry ground around either end. The
        // admission control's island has no dry connection in any direction.
        if(kind<2){
            int minX=kind==0?8:8,maxX=kind==0?30:20,minZ=kind==0?-12:-7,maxZ=kind==0?12:7;
            for(var pos:BlockPos.betweenClosed(at.offset(minX,-2,minZ),at.offset(maxX,-1,maxZ))){
                level.setBlockAndUpdate(pos,Blocks.WATER.defaultBlockState());
            }
            if(kind==0){
                for(var pos:BlockPos.betweenClosed(at.offset(20,-2,-2),at.offset(26,-1,2))){
                    level.setBlockAndUpdate(pos,(pos.getY()==at.getY()-1?Blocks.GRASS_BLOCK:Blocks.DIRT).defaultBlockState());
                }
            }
        }
        if(kind==4){descendingGround(level,at);}
        for(var entry:Map.of("growth.enabled","false","planning.realisticProgression","true","planning.hutProcurement","true",
            "strategy.mode","auto","strategy.allowSpending","true","providence.enabled","false","autoupgrade.enabled","false").entrySet()){
            setting(test,colony,entry.getKey(),entry.getValue());
        }
        level.setDayTime(6000);
        var hall=NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutTownHall,at,"fundamentals/townhall",0);
        var arrivals=colony.getSettings().getSetting(BuildingTownHall.MOVE_IN);if(arrivals.getValue()){arrivals.trigger();}
        var rack=(TileEntityRack)level.getBlockEntity(at);
        for(int slot=0;slot<rack.getInventory().getSlots();slot++){rack.getInventory().setStackInSlot(slot,ItemStack.EMPTY);}
        var target=kind==4?at.offset(44,-6,0):at.east(24).below();level.setBlockAndUpdate(target,Blocks.STONE.defaultBlockState());
        if(kind==4){level.setBlockAndUpdate(target.below(),Blocks.DIRT.defaultBlockState());}
        var person=colony.getCitizenManager().createAndRegisterCivilianData();
        colony.getCitizenManager().spawnOrCreateCivilian(person,level,List.of(at.north(2)),true);
        var actor=person.getEntity().orElseThrow();actor.setPersistenceRequired();person.setSaturation(20);
        for(int slot=0;slot<person.getInventory().getSlots();slot++){person.getInventory().setStackInSlot(slot,ItemStack.EMPTY);}
        // One declared fixture-funded native wooden pick, never replenished.
        var pick=new ItemStack(Items.WOODEN_PICKAXE);person.getInventory().setStackInSlot(0,pick);
        ((EntityCitizen)actor).getCitizenAI().setTickRate(0);
        if(kind!=1 && kind!=4){actor.setNoAi(true);}
        var scene=new Scene(test,level,colony,owner,hall,rack,actor,target,pick);
        test.runAfterDelay(20,()->{
            boolean asynchronous=false;
            try{
                setting(test,colony,"growth.enabled","true");
                colony.getPackageManager().getCloseSubscribers().add(owner);
                if(kind==0){refused(scene);}
                else if(kind==2){airborne(scene);}
                else if(kind==3){arbitration(scene);}
                else if(kind==4){descendingTrip(scene);asynchronous=true;}
                else{roundTrip(scene);asynchronous=true;}
            }catch(Throwable failure){throw fail(failure);}
            finally{if(!asynchronous){cleanup(scene);}}
        });
    }

    /** Generic declared terraces, unrelated to any natural-world resource location. */
    private static void descendingGround(ServerLevel level,BlockPos hall){
        for(var pos:BlockPos.betweenClosed(hall.offset(12,-9,-5),hall.offset(48,4,5))){
            level.setBlockAndUpdate(pos,Blocks.AIR.defaultBlockState());
        }
        for(int x=12;x<=48;x++){
            int drop=Math.clamp((x-14)/5,0,5),floor=hall.getY()-1-drop;
            for(int z=-3;z<=3;z++){
                level.setBlockAndUpdate(new BlockPos(hall.getX()+x,floor,hall.getZ()+z),Blocks.DIRT.defaultBlockState());
            }
            // Existing declared glass walls exclude a shortcut across the high
            // outside plateau; they never move, excavate or assist the actor.
            for(int y=floor;y<=hall.getY()+3;y++){
                level.setBlockAndUpdate(new BlockPos(hall.getX()+x,y,hall.getZ()-4),Blocks.GLASS.defaultBlockState());
                level.setBlockAndUpdate(new BlockPos(hall.getX()+x,y,hall.getZ()+4),Blocks.GLASS.defaultBlockState());
                if(x==48){for(int z=-3;z<=3;z++){
                    level.setBlockAndUpdate(new BlockPos(hall.getX()+x,y,hall.getZ()+z),Blocks.GLASS.defaultBlockState());
                }}
            }
        }
    }

    private static void descendingTrip(Scene s)throws Exception {
        descendingTrip(s,0);
    }

    private static void descendingTrip(Scene s,int surveyReview)throws Exception {
        s.test().assertTrue(s.colony().getServerBuildingManager().getBuildings().values().stream()
            .noneMatch(building->building.isInBuilding(s.target())),"The declared downhill source must be outside every native building footprint");
        s.test().assertTrue(s.level().getBlockState(s.target().below()).isFaceSturdy(s.level(),s.target().below(),net.minecraft.core.Direction.UP),
            "The declared exposed source must have the real sturdy support required by native mining");
        var initial=gather(s,false);
        if(!harvestErrand(s) && surveyReview<8){
            // The real ordinary surface survey rotates one finite window per
            // review. Do not inject a cursor merely to select the fixture source.
            s.test().runAfterDelay(20,()->{try{descendingTrip(s,surveyReview+1);}catch(Throwable failure){cleanup(s);throw fail(failure);}});
            return;
        }
        s.test().assertTrue(harvestErrand(s),"The declared supported terraces must admit a dry mining trip: "+initial);
        var observer=new DescentObserver(s);
        s.test().assertTrue(observer.plannedDescents()>=3,"The admitted route must contain several actual descending edges");
        var audit=FoundingMovementAudit.start(s.test(),s.colony(),true,"paid-dry-descent-round-trip");
        var previous=new Vec3[]{s.actor().position()};double[] walked={0},minimumY={s.actor().getY()};int[] ticks={0},breaks={0};
        String[] action={initial};
        java.util.function.Consumer<BlockEvent.BreakEvent> cuts=event->{if(event.getLevel()==s.level()){breaks[0]++;}};
        NeoForge.EVENT_BUS.addListener(cuts);
        audit.onObservedTick(observed->{
            boolean done=false;
            try{
                s.level().setDayTime(6000);s.colony().getPackageManager().getCloseSubscribers().add(s.owner());
                walked[0]+=previous[0].distanceTo(s.actor().position());previous[0]=s.actor().position();
                minimumY[0]=Math.min(minimumY[0],s.actor().getY());
                s.test().assertTrue(observer.failure==null,"The read-only descent observer failed: "+observer.failure);
                s.test().assertTrue(observer.invalidation==null,
                    "The paid dry trip lost its accepted route before acquisition; observed guard/edge: "+observer.invalidation);
                s.test().assertTrue(s.actor().isAlive() && !s.actor().isInWater()
                    && s.level().getFluidState(s.actor().blockPosition()).isEmpty(),"The actual descent must remain alive and dry");
                int bag=count(s.actor().getCitizenData().getInventory(),Items.COBBLESTONE),stored=count(s.rack().getInventory(),Items.COBBLESTONE);
                s.test().assertTrue(bag+stored<=1 && s.pick().getDamageValue()<=1 && breaks[0]<=1,
                    "The downhill journey must preserve one actual paid source and native tool/cargo accounting");
                if(bag==1 && ticks[0]%20==0){action[0]=review(s);}
                stored=count(s.rack().getInventory(),Items.COBBLESTONE);
                if(stored==1){
                    s.test().assertTrue(breaks[0]==1 && s.pick().getDamageValue()==1
                        && count(s.actor().getCitizenData().getInventory(),Items.COBBLESTONE)==0
                        && !s.actor().getPersistentData().contains(CARGO) && !s.actor().getPersistentData().contains(DRY_CARGO)
                        && observer.completedDescents>=3 && minimumY[0]<=s.hall().getID().getY()-4 && walked[0]>60
                        && (boolean)method("HutRecipeProcurement","inReach",ServerLevel.class,AbstractEntityCitizen.class,BlockPos.class)
                            .invoke(null,s.level(),s.actor(),s.hall().getID()),
                        "Multiple actual native descents, one paid cut and the real uphill return must finish before deposit: "+action[0]);
                    audit.finish();done=true;
                    com.mojang.logging.LogUtils.getLogger().info("DRY DESCENT ROUND TRIP PASS ticks={} walked={} completedDescents={} minimumY={} nativeCuts=1 toolWear=1 deposited=1 minimalAiClockHeld=true",
                        ticks[0],walked[0],observer.completedDescents,minimumY[0]);
                    s.test().succeed();return;
                }
                s.test().assertTrue(++ticks[0]<4500,"The declared native downhill round trip did not finish: action="+action[0]
                    +" actor="+s.actor().position()+" bag="+bag+" stored="+stored+" observer="+observer.last);
            }catch(Throwable failure){done=true;throw fail(failure);}
            finally{if(done){observer.closeQuietly();NeoForge.EVENT_BUS.unregister(cuts);cleanup(s);}}
        });
    }

    /** Reads existing route state and pure predicates; never calls a movement method or canUse(). */
    private static final class DescentObserver {
        private final Scene s;
        private final java.io.BufferedWriter trace;
        private final com.google.gson.Gson json=new com.google.gson.GsonBuilder().serializeNulls().create();
        private final java.util.function.Consumer<net.neoforged.neoforge.event.tick.EntityTickEvent.Pre> pre;
        private final java.util.function.Consumer<net.neoforged.neoforge.event.tick.EntityTickEvent.Post> post;
        private Map<String,Object> before,last;
        private BlockPos previousFrom;
        private boolean closed;
        private String invalidation,failure;
        private int completedDescents;
        DescentObserver(Scene s)throws Exception {
            this.s=s;
            var report=java.nio.file.Path.of(System.getProperty("colonyautopilot.gameTestReport","founding.xml")).toAbsolutePath();
            var path=report.resolveSibling(report.getFileName().toString().replaceFirst("\\.xml$","")+"-dry-descent-observations.jsonl.gz");
            java.nio.file.Files.createDirectories(path.getParent());
            trace=new java.io.BufferedWriter(new java.io.OutputStreamWriter(new java.util.zip.GZIPOutputStream(java.nio.file.Files.newOutputStream(path),true),java.nio.charset.StandardCharsets.UTF_8));
            pre=event->{if(event.getEntity()==s.actor()){sample(true);}};
            post=event->{if(event.getEntity()==s.actor()){sample(false);}};
            NeoForge.EVENT_BUS.addListener(pre);NeoForge.EVENT_BUS.addListener(post);
            Runtime.getRuntime().addShutdownHook(new Thread(this::closeQuietly,"dry-descent-observer"));
            com.mojang.logging.LogUtils.getLogger().info("DRY DESCENT OBSERVER path={} scope=read-only-entity-pre-post routeReturnTokenObserved=false",path);
        }
        private Object route()throws Exception {
            var field=Class.forName("com.backwards.colonyautopilot.WorkstationWalk").getDeclaredField("dryRoutes");field.setAccessible(true);
            return ((Map<?,?>)field.get(null)).get(s.actor());
        }
        @SuppressWarnings("unchecked") int plannedDescents()throws Exception {
            var route=route();if(route==null){return 0;}
            var previous=(BlockPos)field(route,"from");int count=0;
            for(var next:(java.util.ArrayDeque<BlockPos>)field(route,"steps")){if(next.getY()<previous.getY()){count++;}previous=next;}
            return count;
        }
        private void sample(boolean entering){
            if(closed){return;}
            try{
                var current=snapshot(entering?"pre":"post");
                trace.write(json.toJson(current));trace.newLine();trace.flush();last=current;
                if(entering){before=current;return;}
                if(before!=null && Boolean.TRUE.equals(before.get("routePresent")) && !Boolean.TRUE.equals(current.get("routePresent"))
                    && count(s.actor().getCitizenData().getInventory(),Items.COBBLESTONE)==0 && count(s.rack().getInventory(),Items.COBBLESTONE)==0){
                    invalidation="tick="+before.get("tick")+" from="+before.get("from")+" next="+before.get("next")
                        +" position="+before.get("position")+" guard="+before.get("guardVerdict")+" afterRoute="+current.get("routePresent");
                    // Keep the native failure-book message short; complete
                    // original pre/post data remains in this log and JSONL.
                    com.mojang.logging.LogUtils.getLogger().info("DRY DESCENT ROUTE REMOVED before={} after={}",json.toJson(before),json.toJson(current));
                }
            }catch(Throwable problem){failure=problem.toString();}
        }
        private Map<String,Object> snapshot(String phase)throws Exception {
            var result=new java.util.LinkedHashMap<String,Object>();var actor=s.actor();var level=s.level();var actual=actor.blockPosition();
            result.put("tick",level.getGameTime());result.put("phase",phase);result.put("position",List.of(actor.getX(),actor.getY(),actor.getZ()));
            result.put("onGround",actor.onGround());result.put("actualCell",actual.toShortString());
            result.put("actualFloor",level.getBlockState(actual.below()).toString());result.put("velocity",actor.getDeltaMovement().toString());
            result.put("nativeAI",((EntityCitizen)actor).getCitizenAI().getState().toString());
            var wrapped=actor.goalSelector.getAvailableGoals().stream().filter(entry->entry.getGoal().getClass().getSimpleName().equals("ForageTrip")).findFirst().orElse(null);
            var goal=wrapped==null?null:wrapped.getGoal();result.put("goal",goal==null?null:goal.toString());result.put("goalRunning",wrapped!=null && wrapped.isRunning());
            var route=route();result.put("routePresent",route!=null);
            if(route==null){result.put("guardVerdict","NO_ROUTE");return result;}
            var from=(BlockPos)field(route,"from");
            @SuppressWarnings("unchecked") var steps=(java.util.ArrayDeque<BlockPos>)field(route,"steps");
            var next=steps.isEmpty()?from:steps.getFirst();
            var target=goal==null?null:(BlockPos)field(goal,"bush");boolean exact=goal!=null && (boolean)field(goal,"exact");
            boolean matches=(boolean)method("WorkstationWalk","matches",route.getClass(),BlockPos.class,boolean.class,boolean.class,long.class)
                .invoke(null,route,target,exact,false,level.getGameTime());
            boolean retained=(boolean)method("WorkstationWalk","retainedDryPosition",ServerLevel.class,AbstractEntityCitizen.class,route.getClass()).invoke(null,level,actor,route);
            boolean edge=(boolean)method("WorkstationWalk","dryEdge",ServerLevel.class,BlockPos.class,BlockPos.class).invoke(null,level,from,next);
            boolean fromSupport=(boolean)method("WorkstationWalk","standable",ServerLevel.class,BlockPos.class).invoke(null,level,from);
            boolean nextSupport=(boolean)method("WorkstationWalk","standable",ServerLevel.class,BlockPos.class).invoke(null,level,next);
            boolean column=actual.getX()==from.getX() && actual.getZ()==from.getZ() || actual.getX()==next.getX() && actual.getZ()==next.getZ();
            boolean vertical=actor.getY()>=Math.min(from.getY(),next.getY())-.65 && actor.getY()<=Math.max(from.getY(),next.getY())+1.6;
            boolean fluid=level.getFluidState(actual).isEmpty() && level.getFluidState(actual.above()).isEmpty();
            result.put("from",from.toShortString());result.put("next",next.toShortString());result.put("remainingSteps",steps.size());
            result.put("routeTarget",((BlockPos)field(route,"target")).toShortString());result.put("routeExpiry",field(route,"expires"));
            result.put("matches",matches);result.put("retained",retained);result.put("edgeValid",edge);result.put("fromSupport",fromSupport);result.put("nextSupport",nextSupport);
            result.put("withinFromOrNextColumn",column);result.put("withinVerticalBounds",vertical);result.put("dryActualCells",fluid);
            result.put("fromFloor",level.getBlockState(from.below()).toString());result.put("nextFloor",level.getBlockState(next.below()).toString());
            result.put("guardVerdict",!matches?"MATCH_OR_EXPIRY_REFUSAL":!fromSupport?"FROM_SUPPORT_REFUSAL":!fluid?"FLUID_REFUSAL":!edge?"EDGE_REFUSAL":!column?"OFF_EDGE_COLUMN_REFUSAL":!vertical?"VERTICAL_REFUSAL":!retained?"OTHER_POSITION_REFUSAL":"VALID_RETAINED_EDGE");
            if(((BlockPos)field(route,"target")).equals(s.target())){
                if(previousFrom!=null && from.getY()<previousFrom.getY()){completedDescents++;}previousFrom=from;
            }
            return result;
        }
        private static Object field(Object value,String name)throws Exception {var field=value.getClass().getDeclaredField(name);field.setAccessible(true);return field.get(value);}
        private synchronized void closeQuietly(){
            if(closed){return;}closed=true;
            NeoForge.EVENT_BUS.unregister(pre);NeoForge.EVENT_BUS.unregister(post);
            try{trace.close();}catch(java.io.IOException ignored){}
        }
    }

    private static void refused(Scene s)throws Exception {
        var feet=(BlockPos)method("WorkstationWalk","standingCell",ServerLevel.class,AbstractEntityCitizen.class)
            .invoke(null,s.level(),s.actor());
        s.test().assertTrue(s.actor().onGround() && (boolean)method("WorkstationWalk","standable",ServerLevel.class,BlockPos.class)
            .invoke(null,s.level(),feet),"The water admission control must start on actual supported dry ground");
        var action=gather(s,false);
        s.test().assertTrue(action.startsWith("founding adult needs reachable ") && action.contains("proved dry walk") && !harvestErrand(s)
            && s.level().getBlockState(s.target()).is(Blocks.STONE) && s.pick().getDamageValue()==0
            && count(s.actor().getCitizenData().getInventory(),Items.COBBLESTONE)==0 && count(s.rack().getInventory(),Items.COBBLESTONE)==0
            && !s.actor().getPersistentData().contains(CARGO),
            "Visible stone across water cannot reserve a native swimming trip, grant cargo or wear a tool: "+action);
        com.mojang.logging.LogUtils.getLogger().info("DRY MINING ADMISSION PASS nativeCuts=0 toolWear=0 reservedTrip=false action={}",action);
        s.test().succeed();
    }

    private static void airborne(Scene s)throws Exception {
        // Declared synchronous boundary setup, matching the observed native
        // in-range/onGround=false failure. This does not claim an elapsed jump.
        s.test().assertTrue(s.colony().getServerBuildingManager().getBuildings().values().stream()
            .noneMatch(building->building.isInBuilding(s.target())),
            "The staged airborne source must be outside the actual native building footprint: target="+s.target()
                +" HallContains="+s.hall().isInBuilding(s.target()));
        s.actor().setPos(Vec3.atBottomCenterOf(s.target().north().above()));s.actor().setOnGround(true);
        var prepared=method("WorkstationWalk","prepareDry",ServerLevel.class,AbstractEntityCitizen.class,BlockPos.class,boolean.class,boolean.class)
            .invoke(null,s.level(),s.actor(),s.target(),false,false);
        s.test().assertTrue(prepared!=null,"The arrival boundary starts with an admitted dry interaction stand");
        method("FoundingFood","walkToSupply",ServerLevel.class,AbstractEntityCitizen.class,BlockPos.class,BlockPos.class,raw(),ItemStack.class)
            .invoke(null,s.level(),s.actor(),s.target(),s.hall().getID(),stone(),ItemStack.EMPTY);
        var goal=s.actor().goalSelector.getAvailableGoals().stream().map(entry->entry.getGoal())
            .filter(value->value.getClass().getSimpleName().equals("ForageTrip")).findFirst().orElseThrow();
        s.actor().setOnGround(false);goal.tick();
        s.test().assertTrue(harvestErrand(s) && s.level().getBlockState(s.target()).is(Blocks.STONE)
            && s.pick().getDamageValue()==0 && count(s.actor().getCitizenData().getInventory(),Items.COBBLESTONE)==0,
            "A temporarily airborne arrival must retain its original raw intent and cannot cut before landing");
        s.actor().setOnGround(true);goal.tick();
        s.test().assertTrue(!harvestErrand(s) && s.level().isEmptyBlock(s.target()) && s.pick().getDamageValue()==1
            && count(s.actor().getCitizenData().getInventory(),Items.COBBLESTONE)==1,
            "The unchanged raw intent must pay exactly one native cut after real footing is restored: goal="+goal
                +" source="+s.level().getBlockState(s.target())+" wear="+s.pick().getDamageValue()
                +" cargo="+count(s.actor().getCitizenData().getInventory(),Items.COBBLESTONE));
        com.mojang.logging.LogUtils.getLogger().info("DRY MINING ARRIVAL PASS stagedAirborneBoundary=true elapsedJumpClaim=false nativeCuts=1 toolWear=1");
        s.test().succeed();
    }

    private static void roundTrip(Scene s)throws Exception {
        var initial=gather(s,false);
        s.test().assertTrue(harvestErrand(s),"The connected detour must admit a real raw trip: "+initial);
        var audit=FoundingMovementAudit.start(s.test(),s.colony(),true,"paid-dry-mining-round-trip");
        var previous=new Vec3[]{s.actor().position()};double[] walked={0};int[] ticks={0},breaks={0};
        int[] blockedAt={-1};boolean[] restored={false};String[] action={initial};
        java.util.function.Consumer<BlockEvent.BreakEvent> observer=event->{if(event.getLevel()==s.level()){breaks[0]++;}};
        NeoForge.EVENT_BUS.addListener(observer);
        audit.onObservedTick(observed->{
            boolean done=false;
            try{
                s.level().setDayTime(6000);s.colony().getPackageManager().getCloseSubscribers().add(s.owner());
                walked[0]+=previous[0].distanceTo(s.actor().position());previous[0]=s.actor().position();
                s.test().assertTrue(s.actor().isAlive() && !s.actor().isInWater()
                    && s.level().getFluidState(s.actor().blockPosition()).isEmpty(),"The admitted native journey must never take the wet shortcut");
                int bag=count(s.actor().getCitizenData().getInventory(),Items.COBBLESTONE),stored=count(s.rack().getInventory(),Items.COBBLESTONE);
                s.test().assertTrue(bag+stored<=1 && s.pick().getDamageValue()<=1 && breaks[0]<=1,
                    "The route may pay exactly one real source, never manufacture or double-deliver it");
                if(bag==1 && blockedAt[0]<0){
                    s.test().assertTrue(s.level().isEmptyBlock(s.target()) && s.pick().getDamageValue()==1 && breaks[0]==1
                        && s.actor().getPersistentData().getLong(DRY_CARGO)==s.hall().getID().asLong(),
                        "The strict return must follow the actual native paid cut and exact cargo identity");
                    // A declared later world obstruction closes both dry
                    // detours, without moving the actor or touching its cargo.
                    wall(s,true);blockedAt[0]=ticks[0];
                    action[0]=review(s);
                    s.test().assertTrue(action[0].startsWith("holding paid mining cargo"),
                        "Changed geometry must hold the paid carrier rather than invoke quarry/native fallback: "+action[0]);
                }
                if(blockedAt[0]>=0 && !restored[0]){
                    s.test().assertTrue(bag==1 && stored==0 && s.pick().getDamageValue()==1 && breaks[0]==1,
                        "An unproved return must preserve exact cargo and cause no further terrain/tool/payment change");
                    if(ticks[0]-blockedAt[0]>=40){wall(s,false);restored[0]=true;}
                }
                if(blockedAt[0]>=0 && ticks[0]%20==0){action[0]=review(s);}
                stored=count(s.rack().getInventory(),Items.COBBLESTONE);
                if(stored==1){
                    s.test().assertTrue(restored[0] && count(s.actor().getCitizenData().getInventory(),Items.COBBLESTONE)==0
                        && !s.actor().getPersistentData().contains(CARGO) && !s.actor().getPersistentData().contains(DRY_CARGO)
                        && (boolean)method("HutRecipeProcurement","inReach",ServerLevel.class,AbstractEntityCitizen.class,BlockPos.class)
                            .invoke(null,s.level(),s.actor(),s.hall().getID()) && walked[0]>45,
                        "One real dry return must deposit once at actual Hall reach and clear only its exhausted cargo marker: "+action[0]);
                    audit.finish();done=true;
                    com.mojang.logging.LogUtils.getLogger().info("DRY MINING ROUND TRIP PASS ticks={} walked={} nativeCuts=1 toolWear=1 deposited=1 blockedNativeTicks=40 wetSamples=0",ticks[0],walked[0]);
                    s.test().succeed();return;
                }
                s.test().assertTrue(++ticks[0]<4500,"The actual dry round trip did not finish: action="+action[0]+" actor="+s.actor().position()+" bag="+bag+" stored="+stored);
            }catch(Throwable failure){done=true;throw fail(failure);}
            finally{if(done){NeoForge.EVENT_BUS.unregister(observer);cleanup(s);}}
        });
    }

    private static void arbitration(Scene s)throws Exception {
        var at=s.hall().getID();
        var builder=(BuildingBuilder)NativeStrategicGovernorGameTests.hut(s.test(),s.colony(),ModBlocks.blockHutBuilder,
            at.south(12),"fundamentals/builder",1);
        NativeStrategicGovernorGameTests.staff(s.test(),s.colony(),builder,builder.getModule(WorkerBuildingModule.class),builder.getID().south());
        var project=NativeStrategicGovernorGameTests.hut(s.test(),s.colony(),ModBlocks.blockHutHome,at.south(18),"fundamentals/residence",0);
        var order=WorkOrderBuilding.create(WorkOrderType.BUILD,project);s.colony().getWorkManager().addWorkOrder(order,true);
        order.setClaimedBy(builder.getID());builder.setWorkOrder(order);
        builder.getModule(BuildingModules.BUILDING_RESOURCES).addNeededResource(new ItemStack(Items.COBBLESTONE),16);
        var destination=(TileEntityRack)s.level().getBlockEntity(builder.getID());
        for(int slot=0;slot<destination.getInventory().getSlots();slot++){destination.getInventory().setStackInSlot(slot,ItemStack.EMPTY);}
        var person=s.colony().getCitizenManager().createAndRegisterCivilianData();
        s.colony().getCitizenManager().spawnOrCreateCivilian(person,s.level(),List.of(at.south()),true);
        var helper=person.getEntity().orElseThrow();helper.setNoAi(true);person.setSaturation(20);
        helper.setPos(Vec3.atBottomCenterOf(at.south()));helper.setOnGround(true);
        for(int slot=0;slot<person.getInventory().getSlots();slot++){person.getInventory().setStackInSlot(slot,ItemStack.EMPTY);}
        for(var citizen:s.colony().getCitizenManager().getCitizens()){
            citizen.setPaused(citizen!=person && citizen!=s.actor().getCitizenData());
            citizen.getEntity().ifPresent(entity->entity.setNoAi(true));
        }
        s.rack().getInventory().setStackInSlot(0,new ItemStack(Items.COBBLESTONE,16));
        // Declared native arbitration pose. The carrier's cargo itself comes
        // from the actual harvest below, with ordinary loot and tool wear.
        s.actor().setPos(Vec3.atBottomCenterOf(s.target().north().above()));s.actor().setOnGround(true);
        var paid=gather(s,true);
        s.test().assertTrue(paid.startsWith("founding adult gathered") && s.pick().getDamageValue()==1
            && count(s.actor().getCitizenData().getInventory(),Items.COBBLESTONE)==1
            && s.actor().getPersistentData().contains(DRY_CARGO),"The held carrier must first pay a real native source: "+paid);
        var extra=s.target().north(2);s.level().setBlockAndUpdate(extra,Blocks.STONE.defaultBlockState());
        s.test().assertTrue((boolean)method("HutRecipeProcurement","inReach",ServerLevel.class,AbstractEntityCitizen.class,BlockPos.class)
            .invoke(null,s.level(),s.actor(),extra),"The forbidden second batch source must actually be in reach");
        wall(s,true);
        for(var key:List.of("colonyautopilot:next_forage","colonyautopilot:next_specialist_tools","colonyautopilot:next_paid_field")){
            s.rack().getPersistentData().putLong(key,s.level().getGameTime()+80);
        }
        int[] breaks={0};java.util.function.Consumer<BlockEvent.BreakEvent> observer=event->{if(event.getLevel()==s.level()){breaks[0]++;}};
        NeoForge.EVENT_BUS.addListener(observer);String action;
        try{action=(String)method("HutRecipeProcurement","supplyFirstBuilder",IColony.class,ServerLevel.class).invoke(null,s.colony(),s.level());}
        finally{NeoForge.EVENT_BUS.unregister(observer);}
        var parcel=helper.getPersistentData().getCompound("colonyautopilot:first_builder_parcel");
        s.test().assertTrue(breaks[0]==0 && s.level().getBlockState(extra).is(Blocks.STONE) && s.pick().getDamageValue()==1
            && count(s.actor().getCitizenData().getInventory(),Items.COBBLESTONE)==1 && s.actor().getPersistentData().contains(DRY_CARGO)
            && !s.actor().getPersistentData().contains("colonyautopilot:first_builder_parcel")
            && parcel.getInt("order")==order.getID() && parcel.getLong("destination")==builder.getID().asLong()
            && count(person.getInventory(),Items.COBBLESTONE)==16 && count(s.rack().getInventory(),Items.COBBLESTONE)==0
            && builder.getWorkOrder()==order && s.colony().getWorkManager().getWorkOrder(order.getID())==order,
            "The exact held return must stay out of batch/parcel work while an independent helper serves the unchanged paid bill: "+action);
        // A separate declared transaction pose tests Hall capacity, not elapsed
        // movement. The eligible Builder rack makes the old surplus transfer a
        // real alternative; a strict return may not withdraw that second load.
        s.actor().setPos(Vec3.atBottomCenterOf(at.north()));s.actor().setOnGround(true);
        for(int slot=0;slot<s.rack().getInventory().getSlots();slot++){
            s.rack().getInventory().setStackInSlot(slot,new ItemStack(Items.WHEAT_SEEDS,64));
        }
        int seeds=count(s.rack().getInventory(),Items.WHEAT_SEEDS);
        s.test().assertTrue((boolean)method("HutRecipeProcurement","inReach",ServerLevel.class,AbstractEntityCitizen.class,BlockPos.class)
            .invoke(null,s.level(),s.actor(),at) && destination.getInventory().getSlots()>=3,
            "The capacity control needs actual Hall reach and a native surplus receiver");
        var transfer=new net.minecraft.nbt.CompoundTag();
        s.test().assertTrue(method("HutRecipeProcurement","surplusStorageTarget",IColony.class,ServerLevel.class,TileEntityRack.class,
            net.minecraft.nbt.CompoundTag.class,ItemStack.class,int.class).invoke(null,s.colony(),s.level(),s.rack(),transfer,new ItemStack(Items.WHEAT_SEEDS),64)!=null,
            "The full Hall must have a genuinely eligible alternate native storage target");
        action=review(s);
        s.test().assertTrue(action.contains("rack space for paid mining cargo") && count(s.rack().getInventory(),Items.WHEAT_SEEDS)==seeds
            && count(s.actor().getCitizenData().getInventory(),Items.WHEAT_SEEDS)==0
            && count(s.actor().getCitizenData().getInventory(),Items.COBBLESTONE)==1 && s.pick().getDamageValue()==1
            && s.actor().getPersistentData().contains(DRY_CARGO) && !s.actor().getPersistentData().contains("colonyautopilot:raw_storage_transfer"),
            "A full Hall must hold the exact paid return instead of collecting surplus and starting an unproved second journey: "+action);
        com.mojang.logging.LogUtils.getLogger().info("DRY MINING ARBITRATION PASS stagedPose=true paidCuts=1 additionalBreaks=0 heldCargo=1 independentParcel=16 overflowWithdrawals=0 sameNativeOrder={}",order.getID());
        s.test().succeed();
    }

    private static void wall(Scene s,boolean closed){
        var at=s.hall().getID();
        for(var pos:BlockPos.betweenClosed(at.offset(5,0,-48),at.offset(5,4,48))){s.level().setBlockAndUpdate(pos,(closed?Blocks.GLASS:Blocks.AIR).defaultBlockState());}
    }
    private static String review(Scene s)throws Exception {
        return (String)method("FoundingTimber","review",IColony.class,ServerLevel.class,IBuilding.class,TileEntityRack.class,AbstractEntityCitizen.class)
            .invoke(null,s.colony(),s.level(),s.hall(),s.rack(),s.actor());
    }
    private static String gather(Scene s,boolean nearby)throws Exception {
        return (String)method("FoundingTimber","gather",IColony.class,ServerLevel.class,IBuilding.class,TileEntityRack.class,
            AbstractEntityCitizen.class,raw(),ItemStack.class,boolean.class,BlockPos.class)
            .invoke(null,s.colony(),s.level(),s.hall(),s.rack(),s.actor(),stone(),ItemStack.EMPTY,nearby,s.target());
    }
    private static Class<?> raw()throws Exception{return Class.forName("com.backwards.colonyautopilot.FoundingTimber$Raw");}
    private static Object stone()throws Exception{return java.util.Arrays.stream(raw().getEnumConstants()).filter(value->value.toString().equals("STONE")).findFirst().orElseThrow();}
    private static boolean harvestErrand(Scene s)throws Exception{return (boolean)method("FoundingFood","hasHarvestErrand",AbstractEntityCitizen.class,long.class).invoke(null,s.actor(),s.level().getGameTime());}
    private static int count(IItemHandler inventory,Item item){int total=0;for(int slot=0;slot<inventory.getSlots();slot++){var stack=inventory.getStackInSlot(slot);if(stack.is(item)){total+=stack.getCount();}}return total;}
    private static void setting(GameTestHelper test,Colony colony,String key,String value){test.assertTrue(ColonySettings.set(colony,ColonySettings.key(key),value,"GameTest",false)==null,"Could not set fixture option "+key);}
    private static Method method(String type,String name,Class<?>...args)throws Exception{var method=Class.forName("com.backwards.colonyautopilot."+type).getDeclaredMethod(name,args);method.setAccessible(true);return method;}
    private static RuntimeException fail(Throwable failure){return failure instanceof RuntimeException runtime?runtime:new IllegalStateException(failure);}
    private static void cleanup(Scene s){IColonyManager.getInstance().deleteColonyByWorld(s.colony().getID(),false,s.level());s.owner().discard();}
}
