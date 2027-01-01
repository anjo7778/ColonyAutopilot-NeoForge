// GPL-3.0. Declared native loaded/activity boundaries, not a natural growth claim.
package fixture;

import com.backwards.colonyautopilot.ColonySettings;
import com.ldtteam.structurize.storage.StructurePacks;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.entity.citizen.AbstractEntityCitizen;
import com.minecolonies.core.colony.Colony;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingTownHall;
import com.minecolonies.core.entity.citizen.EntityCitizen;
import com.minecolonies.core.tileentities.TileEntityRack;
import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.items.ItemHandlerHelper;
import net.neoforged.neoforge.items.IItemHandler;

import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@GameTestHolder("colonyautopilot_entity_active")
@PrefixGameTestTemplate(false)
public final class FoundingEntityActiveGameTest {
    private record Scene(GameTestHelper test,ServerLevel level,Colony colony,FakePlayer owner,IBuilding hall,
        TileEntityRack rack,AbstractEntityCitizen actor,ItemStack pick,BlockPos source,ChunkPos inactive,int kind) {}

    @GameTest(template="colony",batch="founding_full_only_admission",timeoutTicks=600)
    public static void fullLoadedTerrainDoesNotAdmitAnInactiveMiningJourney(GameTestHelper test)throws Exception {
        setup(test,0);
    }

    @GameTest(template="colony",batch="founding_active_alternate_and_return",timeoutTicks=5000)
    public static void anActiveAlternatePaysAndRetainsCargoAcrossReturnActivityLoss(GameTestHelper test)throws Exception {
        setup(test,1);
    }

    @GameTest(template="colony",batch="founding_inactive_hall_return",timeoutTicks=600)
    public static void activeWorkCannotPayWhenItsOnlyHallReturnIsInactive(GameTestHelper test)throws Exception {
        setup(test,2);
    }

    private static void setup(GameTestHelper test,int kind)throws Exception {
        var level=test.getLevel();var raw=test.absolutePos(new BlockPos(62000+kind*512,80,32));
        // Align the source to the middle of a declared chunk: every legal
        // nearby interaction stand must lie in that same inactive column.
        var at=new BlockPos((raw.getX()>>4)*16+8,raw.getY(),(raw.getZ()>>4)*16+8);
        if(kind>0){
            // Native prepareEntityTickingChunk awaits a radius-two FULL
            // neighborhood. Load that halo synchronously for these positive
            // controls; only the original inner square receives active tickets.
            for(int x=(at.getX()-96)>>4;x<=(at.getX()+96)>>4;x++){
                for(int z=(at.getZ()-96)>>4;z<=(at.getZ()+96)>>4;z++){
                    level.getChunk(x,z,net.minecraft.world.level.chunk.status.ChunkStatus.FULL,true);
                }
            }
            com.mojang.logging.LogUtils.getLogger().info("[ENTITY ACTIVE HALO] kind={} hall={} fullOnlyHaloChunkRadius=6 forcedChunkRadius=4 addedForcedHaloTickets=0",kind,at);
        }
        for(int x=(at.getX()-64)>>4;x<=(at.getX()+64)>>4;x++){
            for(int z=(at.getZ()-64)>>4;z<=(at.getZ()+64)>>4;z++){
                level.getChunk(x,z);level.setChunkForced(x,z,true);
            }
        }
        if(StructurePacks.getStructurePack("Caledonia")==null || !level.isPositionEntityTicking(at)){
            test.runAfterDelay(5,()->{try{setup(test,kind);}catch(Exception failure){throw fail(failure);}});return;
        }
        var owner=FakePlayerFactory.get(level,new GameProfile(UUID.randomUUID(),"ActiveBoundary"));
        owner.setPos(Vec3.atBottomCenterOf(at));owner.setInvulnerable(true);level.addNewPlayer(owner);
        var colony=(Colony)IColonyManager.getInstance().createColony(level,at,owner,"Finite native activity boundary","Caledonia");
        test.assertTrue(colony!=null,"The activity boundary needs a real native colony");
        NativeCoordinatedSiteGameTests.prepareGround(test,colony,at);
        if(kind>0){
            // Explicitly claim the same bounded outer fixture ground through
            // the native claim API. Production receives no additional claims.
            var manager=IColonyManager.getInstance();
            for(int x=(at.getX()-64)>>4;x<=(at.getX()+64)>>4;x++)for(int z=(at.getZ()-64)>>4;z<=(at.getZ()+64)>>4;z++){
                var chunk=level.getChunk(x,z);var sample=chunk.getPos().getWorldPosition().atY(at.getY());
                if(manager.getColonyByPosFromWorld(level,sample)==null){
                    var known=manager.getClaimData(level.dimension(),chunk.getPos());
                    var claim=known==null?colony.claimNewChunk(chunk.getPos()):known;
                    claim.addColony(colony.getID(),chunk);claim.setOwningColony(colony.getID(),chunk);
                }
                test.assertTrue(manager.getColonyByPosFromWorld(level,sample)==colony,"The declared outer fixture ground must be natively owned");
            }
        }
        int sourceDistance=kind==0?48:64,end=sourceDistance+4;
        for(var pos:BlockPos.betweenClosed(at.offset(-48,0,-48),at.offset(end,4,48))){level.setBlockAndUpdate(pos,Blocks.AIR.defaultBlockState());}
        // Complete only the declared flat fixture terrace past prepareGround's
        // normal edge. Neither the target nor this dirt comes from a world scan.
        for(var pos:BlockPos.betweenClosed(at.offset(44,-2,kind==0?-5:-48),at.offset(end,-1,kind==0?5:48))){level.setBlockAndUpdate(pos,Blocks.DIRT.defaultBlockState());}
        var source=at.east(sourceDistance).below();level.setBlockAndUpdate(source,Blocks.STONE.defaultBlockState());
        if(kind==2){
            // The declared four-high corridor has one geometric Hall exit. It
            // cannot walk around the cold middle chunk or jump over a wall.
            for(int x=12;x<=end;x++)for(int y=0;y<=4;y++){
                level.setBlockAndUpdate(at.offset(x,y,-4),Blocks.GLASS.defaultBlockState());
                level.setBlockAndUpdate(at.offset(x,y,4),Blocks.GLASS.defaultBlockState());
                if(x==end)for(int z=-3;z<=3;z++){level.setBlockAndUpdate(at.offset(x,y,z),Blocks.GLASS.defaultBlockState());}
            }
        }
        for(var entry:Map.of("growth.enabled","false","planning.realisticProgression","true","planning.hutProcurement","true",
            "strategy.mode","auto","strategy.allowSpending","true","providence.enabled","false","autoupgrade.enabled","false").entrySet()){
            test.assertTrue(ColonySettings.set(colony,ColonySettings.key(entry.getKey()),entry.getValue(),"GameTest",false)==null,
                "Could not set the finite boundary fixture option "+entry.getKey());
        }
        level.setDayTime(6000);
        var hall=NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutTownHall,at,"fundamentals/townhall",0);
        var arrivals=colony.getSettings().getSetting(BuildingTownHall.MOVE_IN);if(arrivals.getValue()){arrivals.trigger();}
        var rack=(TileEntityRack)level.getBlockEntity(at);
        for(int slot=0;slot<rack.getInventory().getSlots();slot++){rack.getInventory().setStackInSlot(slot,ItemStack.EMPTY);}
        var person=colony.getCitizenManager().createAndRegisterCivilianData();
        colony.getCitizenManager().spawnOrCreateCivilian(person,level,List.of(at.north(2)),true);
        var actor=person.getEntity().orElseThrow();actor.setPersistenceRequired();actor.setNoAi(true);person.setSaturation(20);
        if(kind==2){actor.setPos(Vec3.atBottomCenterOf(source.west(2).above()));actor.setOnGround(true);}
        for(int slot=0;slot<person.getInventory().getSlots();slot++){person.getInventory().setStackInSlot(slot,ItemStack.EMPTY);}
        rack.getInventory().setStackInSlot(0,new ItemStack(Items.WOODEN_PICKAXE));
        test.assertTrue(ItemHandlerHelper.insertItemStacked(person.getInventory(),rack.getInventory().extractItem(0,1,false),false).isEmpty(),
            "The single fixture-funded pick must be physically withdrawn and carried");
        var pick=(ItemStack)method("FoundingTimber","pickaxe",AbstractEntityCitizen.class).invoke(null,actor);
        ((EntityCitizen)actor).getCitizenAI().setTickRate(0);
        var inactive=kind==0?new ChunkPos(source):new ChunkPos(at.east(48));
        var scene=new Scene(test,level,colony,owner,hall,rack,actor,pick,source,inactive,kind);
        test.runAfterDelay(20,()->awaitInitialActivity(scene,0));
    }

    private static void awaitInitialActivity(Scene s,int waited){
        try{
            activitySnapshot(s,"before-demotion",waited);
            var middle=s.inactive().getWorldPosition().atY(s.hall().getID().getY());
            if(s.kind()!=0 && (!s.level().isPositionEntityTicking(s.source()) || !s.level().isPositionEntityTicking(s.actor().blockPosition())
                || !s.level().isPositionEntityTicking(s.hall().getID()) || !s.level().isPositionEntityTicking(middle))){
                s.test().assertTrue(waited<100,"Fixture active source/actor/Hall/middle promotion did not complete before the declared ticket transition");
                s.test().runAfterDelay(5,()->awaitInitialActivity(s,waited+5));return;
            }
            // Positive cases first prove all four regions actually active.
            // The original negative contract needs only FULL-loaded inactive
            // terrain at admission; its previous activity is irrelevant.
            s.level().getChunkSource().addRegionTicket(TicketType.FORCED,s.inactive(),0,s.inactive());
            s.level().setChunkForced(s.inactive().x,s.inactive().z,false);
            awaitBoundary(s,0);
        }catch(Throwable failure){cleanup(s);throw fail(failure);}
    }

    private static void awaitBoundary(Scene s,int waited){
        try{
            activitySnapshot(s,"after-demotion",waited);
            var check=s.inactive().getWorldPosition().atY(s.hall().getID().getY());
            if(!s.level().isLoaded(check) || s.level().isPositionEntityTicking(check)){
                s.test().assertTrue(waited<100,"Fixture could not establish FULL loaded but non-entity-ticking source terrain");
                s.test().runAfterDelay(5,()->awaitBoundary(s,waited+5));return;
            }
            if(s.kind()==0){verifyBoundary(s);}
            else if(s.kind()==1){activeAlternate(s);}
            else{inactiveReturn(s);}
        }catch(Throwable failure){cleanup(s);throw fail(failure);}
    }

    private static void activitySnapshot(Scene s,String phase,int waited){
        var data=new java.util.LinkedHashMap<String,Object>();
        data.put("kind",s.kind());data.put("phase",phase);data.put("waited",waited);data.put("time",s.level().getGameTime());
        for(var entry:Map.of("source",s.source(),"actor",s.actor().blockPosition(),"hall",s.hall().getID(),
            "middle",s.inactive().getWorldPosition().atY(s.hall().getID().getY())).entrySet()){
            var p=entry.getValue();var chunk=new ChunkPos(p);
            data.put(entry.getKey(),Map.of("pos",List.of(p.getX(),p.getY(),p.getZ()),"chunk",List.of(chunk.x,chunk.z),
                "loaded",s.level().isLoaded(p),"active",s.level().isPositionEntityTicking(p),
                "forced",s.level().getForcedChunks().contains(chunk.toLong())));
        }
        com.mojang.logging.LogUtils.getLogger().info("[ENTITY ACTIVE SETUP] {}",new com.google.gson.Gson().toJson(data));
    }

    private static void verifyBoundary(Scene s)throws Exception {
        var test=s.test();var level=s.level();var actor=s.actor();var source=s.source();
        var stand=source.west(2).above();
        test.assertTrue(level.isPositionEntityTicking(actor.blockPosition()) && level.isPositionEntityTicking(s.hall().getID())
            && level.isLoaded(source) && !level.isPositionEntityTicking(source)
            && level.isLoaded(stand) && !level.isPositionEntityTicking(stand),
            "The live actor and Hall must remain active while the declared work and approach cells are only FULL loaded");
        test.assertTrue((boolean)method("WorkstationWalk","dryFooting",ServerLevel.class,AbstractEntityCitizen.class).invoke(null,level,actor)
            && level.isEmptyBlock(source.above()) && s.pick().isCorrectToolForDrops(level.getBlockState(source))
            && s.colony().getServerBuildingManager().getBuildings().values().stream().noneMatch(b->b.isInBuilding(source))
            && (boolean)method("DistrictPlanning","claimedAnchor",IColony.class,ServerLevel.class,BlockPos.class).invoke(null,s.colony(),level,source),
            "The source must otherwise be visible, funded, owned, outside native buildings and reached from real dry footing");
        var proof=method("FoundingQuarryAccess","fromStand",IColony.class,ServerLevel.class,IBuilding.class,BlockPos.class)
            .invoke(null,s.colony(),level,s.hall(),stand);
        test.assertTrue(proof!=null && (boolean)method("FoundingQuarryAccess$Proof","valid",IColony.class,ServerLevel.class)
            .invoke(proof,s.colony(),level),"Unchanged geometric proof must exist before testing entity-active admission");
        var before=actor.position();
        var admitted=(BlockPos)method("WorkstationWalk","prepareDry",ServerLevel.class,AbstractEntityCitizen.class,BlockPos.class,boolean.class,boolean.class)
            .invoke(null,level,actor,source,false,false);
        com.mojang.logging.LogUtils.getLogger().info("[ENTITY ACTIVE CONTROL] source={} sourceLoaded={} sourceEntityTicking={} actor={} actorEntityTicking={} geometricReturn={} admitted={} admittedEntityTicking={}",
            source,level.isLoaded(source),level.isPositionEntityTicking(source),before,level.isPositionEntityTicking(actor.blockPosition()),proof!=null,
            admitted,admitted!=null && level.isPositionEntityTicking(admitted));
        test.assertTrue(before.equals(actor.position()) && s.pick().getDamageValue()==0 && level.getBlockState(source).is(Blocks.STONE)
            && !(boolean)method("FoundingTimber","carrying",AbstractEntityCitizen.class).invoke(null,actor),
            "Read-only admission cannot move, mine, wear the tool or grant a cargo receipt");
        test.assertTrue(admitted==null,"Strict dry admission accepted FULL-only inactive terrain; actual endpoint="+admitted);
        cleanup(s);test.succeed();
    }

    private static void activeAlternate(Scene s)throws Exception {
        setting(s,"growth.enabled","true");s.colony().getPackageManager().getCloseSubscribers().add(s.owner());
        s.test().assertTrue(s.level().isPositionEntityTicking(s.source()) && s.level().isPositionEntityTicking(s.actor().blockPosition()),
            "The alternate fixture needs an active worker and funded source on opposite sides of the cold chunk");
        sourceEligible(s);
        var probe=s.source().west(2).above();
        var geometric=proof(s,"fromStand",probe);
        s.test().assertTrue(geometric!=null && proofSteps(geometric).stream().anyMatch(p->!s.level().isPositionEntityTicking(p)),
            "The shorter ordinary geometric return must actually cross the declared inactive shortcut");
        var active=proof(s,"fromActiveStand",probe);
        s.test().assertTrue(active!=null && validActive(s,active) && proofSteps(active).size()>proofSteps(geometric).size(),
            "The unchanged bounded active search must find a longer real alternate, not reject the first geometric path");
        startAlternate(s,0);
    }

    private static void startAlternate(Scene s,int review)throws Exception {
        var initial=gather(s,false);
        if(!harvest(s) && review<8){
            // The ordinary native survey retains its own cursor; the fixture
            // only schedules another review, never writes a target window.
            s.test().runAfterDelay(20,()->{try{startAlternate(s,review+1);}catch(Throwable failure){cleanup(s);throw fail(failure);}});return;
        }
        var route=route(s.actor());
        s.test().assertTrue(harvest(s) && route!=null && routeSteps(route).stream().allMatch(s.level()::isPositionEntityTicking),
            "Ordinary paid gathering must install only active outbound cells: "+initial);
        s.actor().setNoAi(false);new ActiveTrip(s,initial).start();
    }

    private static void inactiveReturn(Scene s)throws Exception {
        var at=s.actor().blockPosition();
        sourceEligible(s);
        s.test().assertTrue(s.level().isPositionEntityTicking(at) && s.level().isPositionEntityTicking(s.source())
            && s.level().isPositionEntityTicking(s.hall().getID())
            && (boolean)method("WorkstationWalk","activeDryFooting",ServerLevel.class,AbstractEntityCitizen.class).invoke(null,s.level(),s.actor()),
            "The cut control needs active dry actual footing, source and Hall; only the connecting route is cold");
        var geometric=method("FoundingQuarryAccess","afterRemoval",ServerLevel.class,IBuilding.class,AbstractEntityCitizen.class,BlockPos.class)
            .invoke(null,s.level(),s.hall(),s.actor(),s.source());
        var active=method("FoundingQuarryAccess","afterRemovalActive",ServerLevel.class,IBuilding.class,AbstractEntityCitizen.class,BlockPos.class)
            .invoke(null,s.level(),s.hall(),s.actor(),s.source());
        s.test().assertTrue(geometric!=null && !validActive(s,geometric) && active==null,
            "The actual post-cut geometric return must exist only through inactive cells");
        var position=s.actor().position();var action=gather(s,true);
        s.test().assertTrue(action.contains("step intact") && s.level().getBlockState(s.source()).is(Blocks.STONE)
            && s.pick().getDamageValue()==0 && count(s.actor().getCitizenData().getInventory(),Items.COBBLESTONE)==0
            && position.equals(s.actor().position()),"An inactive actual Hall return must prevent the paid transaction: "+action);
        s.level().setChunkForced(s.inactive().x,s.inactive().z,true);
        // Honor the real 400-tick source deferral after the refused return.
        s.test().runAfterDelay(405,()->completeReturnControl(s,0));
    }

    private static void completeReturnControl(Scene s,int waited){
        try{
            if(!s.level().isPositionEntityTicking(s.inactive().getWorldPosition())){
                s.test().assertTrue(waited<100,"The fixture must restore native activity before retrying the exact unchanged cut");
                s.test().runAfterDelay(5,()->completeReturnControl(s,waited+5));return;
            }
            var action=gather(s,true);
            s.test().assertTrue(s.level().isEmptyBlock(s.source()) && s.pick().getDamageValue()==1
                && count(s.actor().getCitizenData().getInventory(),Items.COBBLESTONE)==1,
                "Restoring native activity and waiting the real deferral must permit the same actor's funded cut: "+action);
            com.mojang.logging.LogUtils.getLogger().info("[ENTITY ACTIVE RETURN] PASS stagedTransactionPose=true inactiveCuts=0 activeCuts=1 toolWear=1 cargo=1 physicalReturnClaim=false");
            cleanup(s);s.test().succeed();
        }catch(Throwable failure){cleanup(s);throw fail(failure);}
    }

    private static final class ActiveTrip {
        final Scene s;final List<ChunkPos> stripe=new java.util.ArrayList<>();
        final java.util.function.Consumer<BlockEvent.BreakEvent> cuts;
        final java.io.BufferedWriter trace;
        final com.google.gson.Gson json=new com.google.gson.Gson();
        Vec3 previous,coldPosition;double walked,maxColdDrift;int ticks,breaks,coldAt=-1,requestedAt=-1;boolean restored,done,routeCleared;
        String action;
        ActiveTrip(Scene s,String initial)throws Exception {
            this.s=s;this.action=initial;previous=s.actor().position();var hall=new ChunkPos(s.hall().getID());
            for(int z=(s.hall().getID().getZ()-64)>>4;z<=(s.hall().getID().getZ()+64)>>4;z++){stripe.add(new ChunkPos(hall.x+3,z));}
            cuts=event->{if(event.getLevel()==s.level() && event.getPos().equals(s.source())){breaks++;}};
            trace=new java.io.BufferedWriter(new java.io.OutputStreamWriter(new java.util.zip.GZIPOutputStream(
                java.nio.file.Files.newOutputStream(java.nio.file.Path.of("entity-active-trip-colony-"+s.colony().getID()+".jsonl.gz"))),java.nio.charset.StandardCharsets.UTF_8));
        }
        void start(){
            NeoForge.EVENT_BUS.addListener(cuts);
            var audit=FoundingMovementAudit.start(s.test(),s.colony(),true,"active-alternate-paid-return");
            audit.onObservedTick(observed->{
                try{
                    s.level().setDayTime(6000);s.colony().getPackageManager().getCloseSubscribers().add(s.owner());
                    s.rack().getPersistentData().putLong("colonyautopilot:next_forage",s.level().getGameTime()+80);
                    walked+=previous.distanceTo(s.actor().position());previous=s.actor().position();
                    int bag=count(s.actor().getCitizenData().getInventory(),Items.COBBLESTONE),stored=count(s.rack().getInventory(),Items.COBBLESTONE);
                    s.test().assertTrue(s.actor().isAlive() && !s.actor().isInWater() && s.level().isPositionEntityTicking(s.actor().blockPosition()),
                        "The original actor must physically remain dry and in entity-ticking terrain");
                    s.test().assertTrue(bag+stored<=1 && s.pick().getDamageValue()<=1 && breaks<=1,
                        "Activity changes cannot grant a second source, tool or cargo payment");
                    if(bag==1 && requestedAt<0 && (boolean)method("WorkstationWalk","activeDryFooting",ServerLevel.class,AbstractEntityCitizen.class)
                        .invoke(null,s.level(),s.actor())){
                        action=review(s);var accepted=route(s.actor());
                        s.test().assertTrue(accepted!=null && routeSteps(accepted).stream().anyMatch(p->stripe.contains(new ChunkPos(p)))
                            && s.actor().getPersistentData().getLong("colonyautopilot:founding_dry_cargo_hall")==s.hall().getID().asLong(),
                            "The real paid return must first have an admitted route through the later fixture activity barrier: "+action);
                        for(var chunk:stripe){
                            s.level().getChunkSource().addRegionTicket(TicketType.FORCED,chunk,0,chunk);
                            s.level().setChunkForced(chunk.x,chunk.z,false);
                        }
                        requestedAt=ticks;
                    }
                    if(requestedAt>=0 && coldAt<0 && stripe.stream().allMatch(c->!s.level().isPositionEntityTicking(c.getWorldPosition()))){
                        coldAt=ticks;coldPosition=s.actor().position();
                    }
                    s.test().assertTrue(requestedAt<0 || coldAt>=0 || ticks-requestedAt<100,
                        "The declared return barrier must actually lose native entity activity before claiming invalidation");
                    if(coldAt>=0 && !restored){
                        maxColdDrift=Math.max(maxColdDrift,coldPosition.distanceTo(s.actor().position()));
                        routeCleared|=route(s.actor())==null;
                        s.test().assertTrue(bag==1 && stored==0 && breaks==1 && s.pick().getDamageValue()==1
                            && stripe.stream().noneMatch(c->c.equals(new ChunkPos(s.actor().blockPosition()))),
                            "The cold return must preserve the exact paid load and refuse the inactive boundary");
                        if(ticks%20==0){action=review(s);}
                        if(ticks-coldAt>=40){
                            s.test().assertTrue(routeCleared && maxColdDrift<1 && action.startsWith("holding paid mining cargo"),
                                "The invalidated return must visibly hold without native fallback; drift="+maxColdDrift+" action="+action);
                            for(var chunk:stripe){if(!chunk.equals(s.inactive())){s.level().setChunkForced(chunk.x,chunk.z,true);}}restored=true;
                        }
                    }
                    if(restored && bag==1 && ticks%20==0){action=review(s);}
                    var snapshot=new java.util.LinkedHashMap<String,Object>();
                    snapshot.put("time",s.level().getGameTime());snapshot.put("elapsed",ticks);snapshot.put("actor",List.of(s.actor().getX(),s.actor().getY(),s.actor().getZ()));
                    snapshot.put("actorEntityTicking",s.level().isPositionEntityTicking(s.actor().blockPosition()));snapshot.put("routePresent",route(s.actor())!=null);
                    snapshot.put("sourceEntityTicking",s.level().isPositionEntityTicking(s.source()));snapshot.put("cargo",bag);snapshot.put("stored",stored);
                    snapshot.put("nativeCuts",breaks);snapshot.put("toolWear",s.pick().getDamageValue());snapshot.put("requestedAt",requestedAt);
                    snapshot.put("coldAt",coldAt);snapshot.put("restored",restored);snapshot.put("action",action);trace.write(json.toJson(snapshot));trace.newLine();
                    stored=count(s.rack().getInventory(),Items.COBBLESTONE);
                    if(stored==1){
                        s.test().assertTrue(restored && coldAt>=0 && routeCleared && walked>90 && breaks==1 && s.pick().getDamageValue()==1
                            && count(s.actor().getCitizenData().getInventory(),Items.COBBLESTONE)==0
                            && !(boolean)method("FoundingTimber","carrying",AbstractEntityCitizen.class).invoke(null,s.actor())
                            && !s.actor().getPersistentData().contains("colonyautopilot:founding_dry_cargo_hall")
                            && (boolean)method("HutRecipeProcurement","inReach",ServerLevel.class,AbstractEntityCitizen.class,BlockPos.class)
                                .invoke(null,s.level(),s.actor(),s.hall().getID()),
                            "The same actor must complete one real active alternate, paid cut, retained hold and physical Hall deposit");
                        audit.finish();done=true;
                        com.mojang.logging.LogUtils.getLogger().info("[ENTITY ACTIVE TRIP] PASS ticks={} walked={} nativeCuts=1 toolWear=1 deposited=1 coldTicks=40 maxColdDrift={} routeCleared={} minimalAiClockHeld=true",ticks,walked,maxColdDrift,routeCleared);
                        s.test().succeed();return;
                    }
                    s.test().assertTrue(++ticks<4500,"The active alternate paid return did not finish: "+action+" actor="+s.actor().position());
                }catch(Throwable failure){done=true;throw fail(failure);}
                finally{if(done){close();cleanup(s);}}
            });
        }
        void close(){
            NeoForge.EVENT_BUS.unregister(cuts);
            for(var chunk:stripe){s.level().getChunkSource().removeRegionTicket(TicketType.FORCED,chunk,0,chunk);}
            try{trace.close();}catch(java.io.IOException failure){throw new IllegalStateException(failure);}
        }
    }

    private static Object proof(Scene s,String name,BlockPos stand)throws Exception {
        return method("FoundingQuarryAccess",name,IColony.class,ServerLevel.class,IBuilding.class,BlockPos.class)
            .invoke(null,s.colony(),s.level(),s.hall(),stand);
    }
    private static void sourceEligible(Scene s)throws Exception {
        s.test().assertTrue(s.level().isEmptyBlock(s.source().above())
            && s.level().getBlockState(s.source().below()).isFaceSturdy(s.level(),s.source().below(),net.minecraft.core.Direction.UP)
            && s.pick().isCorrectToolForDrops(s.level().getBlockState(s.source()))
            && s.colony().getServerBuildingManager().getBuildings().values().stream().noneMatch(b->b.isInBuilding(s.source()))
            && (boolean)method("DistrictPlanning","claimedAnchor",IColony.class,ServerLevel.class,BlockPos.class).invoke(null,s.colony(),s.level(),s.source()),
            "The declared paid source must be exposed, correctly supported, owned, tool-eligible and outside every native building");
    }
    private static boolean validActive(Scene s,Object proof)throws Exception {
        return (boolean)method("FoundingQuarryAccess$Proof","validActive",IColony.class,ServerLevel.class).invoke(proof,s.colony(),s.level());
    }
    @SuppressWarnings("unchecked") private static List<BlockPos> proofSteps(Object proof)throws Exception {
        return (List<BlockPos>)method("FoundingQuarryAccess$Proof","steps").invoke(proof);
    }
    private static Object route(AbstractEntityCitizen actor)throws Exception {
        var field=Class.forName("com.backwards.colonyautopilot.WorkstationWalk").getDeclaredField("dryRoutes");field.setAccessible(true);
        return ((Map<?,?>)field.get(null)).get(actor);
    }
    @SuppressWarnings("unchecked") private static List<BlockPos> routeSteps(Object route)throws Exception {
        var field=route.getClass().getDeclaredField("steps");field.setAccessible(true);
        return List.copyOf((java.util.ArrayDeque<BlockPos>)field.get(route));
    }
    private static String gather(Scene s,boolean nearby)throws Exception {
        var raw=Class.forName("com.backwards.colonyautopilot.FoundingTimber$Raw");
        var stone=java.util.Arrays.stream(raw.getEnumConstants()).filter(v->v.toString().equals("STONE")).findFirst().orElseThrow();
        return (String)method("FoundingTimber","gather",IColony.class,ServerLevel.class,IBuilding.class,TileEntityRack.class,
            AbstractEntityCitizen.class,raw,ItemStack.class,boolean.class,BlockPos.class)
            .invoke(null,s.colony(),s.level(),s.hall(),s.rack(),s.actor(),stone,ItemStack.EMPTY,nearby,s.source());
    }
    private static String review(Scene s)throws Exception {
        return (String)method("FoundingTimber","review",IColony.class,ServerLevel.class,IBuilding.class,TileEntityRack.class,AbstractEntityCitizen.class)
            .invoke(null,s.colony(),s.level(),s.hall(),s.rack(),s.actor());
    }
    private static boolean harvest(Scene s)throws Exception {
        return (boolean)method("FoundingFood","hasHarvestErrand",AbstractEntityCitizen.class,long.class).invoke(null,s.actor(),s.level().getGameTime());
    }
    private static int count(IItemHandler inventory,Item item){int n=0;for(int i=0;i<inventory.getSlots();i++){var stack=inventory.getStackInSlot(i);if(stack.is(item)){n+=stack.getCount();}}return n;}
    private static void setting(Scene s,String key,String value){s.test().assertTrue(ColonySettings.set(s.colony(),ColonySettings.key(key),value,"GameTest",false)==null,"Could not set finite fixture option "+key);}

    private static void cleanup(Scene s){
        s.level().getChunkSource().removeRegionTicket(TicketType.FORCED,s.inactive(),0,s.inactive());
        IColonyManager.getInstance().deleteColonyByWorld(s.colony().getID(),false,s.level());s.owner().discard();
    }
    private static Method method(String type,String name,Class<?>...args)throws Exception {
        var method=Class.forName("com.backwards.colonyautopilot."+type).getDeclaredMethod(name,args);method.setAccessible(true);return method;
    }
    private static RuntimeException fail(Throwable failure){return failure instanceof RuntimeException r?r:new IllegalStateException(failure);}
}
