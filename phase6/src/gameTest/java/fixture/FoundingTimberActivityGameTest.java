// GPL-3.0. Native FULL-only boundaries around actual unpaid timber and paid log returns.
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
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.IItemHandlerModifiable;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@GameTestHolder("colonyautopilot_timber_activity")
@PrefixGameTestTemplate(false)
public final class FoundingTimberActivityGameTest {
    private static final String CARGO="colonyautopilot:founding_log";
    private record Scene(GameTestHelper test,ServerLevel level,Colony colony,FakePlayer owner,IBuilding hall,
        TileEntityRack rack,AbstractEntityCitizen actor,ItemStack axe,BlockPos tree,ChunkPos cold,List<ChunkPos> forced,int kind){}

    @GameTest(template="colony",batch="timber_cold_target",timeoutTicks=3000)
    public static void aFullOnlyTreeCannotAdmitWorkAndItsRealReactivationPaysOneLog(GameTestHelper test)throws Exception{start(test,0);}

    @GameTest(template="colony",batch="timber_target_activity_loss",timeoutTicks=3000)
    public static void anExistingUnpaidTimberTripReleasesItsColdTargetAndCanResume(GameTestHelper test)throws Exception{start(test,1);}

    @GameTest(template="colony",batch="timber_actor_activity_and_paid_return",timeoutTicks=3000)
    public static void aColdActorCannotCutButItsPreviouslyPaidLogRetainsTheRealReturn(GameTestHelper test)throws Exception{start(test,2);}

    @GameTest(template="colony",batch="timber_cached_cold_stripe",timeoutTicks=3500)
    public static void anActiveTimberTargetCannotPullAWorkerAcrossANewlyInactiveRoute(GameTestHelper test)throws Exception{start(test,3);}

    private static void start(GameTestHelper test,int kind)throws Exception{
        var level=test.getLevel();var raw=test.absolutePos(new BlockPos(70000+kind*512,80,32));
        var at=new BlockPos((raw.getX()>>4)*16+8,raw.getY(),(raw.getZ()>>4)*16+8);
        for(int x=(at.getX()-96)>>4;x<=(at.getX()+96)>>4;x++)for(int z=(at.getZ()-96)>>4;z<=(at.getZ()+96)>>4;z++){
            level.getChunk(x,z,ChunkStatus.FULL,true);
        }
        var forced=new ArrayList<ChunkPos>();
        for(int x=(at.getX()-64)>>4;x<=(at.getX()+64)>>4;x++)for(int z=(at.getZ()-64)>>4;z<=(at.getZ()+64)>>4;z++){
            level.getChunk(x,z);level.setChunkForced(x,z,true);forced.add(new ChunkPos(x,z));
        }
        if(StructurePacks.getStructurePack("Caledonia")==null || !level.isPositionEntityTicking(at)){
            test.runAfterDelay(5,()->{try{start(test,kind);}catch(Throwable failure){throw problem(failure);}});return;
        }
        var owner=FakePlayerFactory.get(level,new GameProfile(UUID.randomUUID(),"TimberActivity"));
        owner.setPos(Vec3.atBottomCenterOf(at));owner.setInvulnerable(true);level.addNewPlayer(owner);
        var colony=(Colony)IColonyManager.getInstance().createColony(level,at,owner,"Native timber activity","Caledonia");
        test.assertTrue(colony!=null,"The timber boundary needs a real native colony");
        NativeCoordinatedSiteGameTests.prepareGround(test,colony,at);
        for(var pos:BlockPos.betweenClosed(at.offset(-40,0,-32),at.offset(40,6,32))){level.setBlockAndUpdate(pos,Blocks.AIR.defaultBlockState());}
        for(var entry:Map.of("growth.enabled","false","planning.realisticProgression","true","planning.hutProcurement","true",
            "strategy.mode","auto","strategy.allowSpending","true","providence.enabled","false","autoupgrade.enabled","false").entrySet()){
            setting(test,colony,entry.getKey(),entry.getValue());
        }
        level.setDayTime(6000);
        var hall=NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutTownHall,at,"fundamentals/townhall",0);
        var arrivals=colony.getSettings().getSetting(BuildingTownHall.MOVE_IN);if(arrivals.getValue()){arrivals.trigger();}
        var rack=(TileEntityRack)level.getBlockEntity(at);clear(rack.getInventory());
        var tree=at.east(kind==2?23:kind==3?24:16);
        for(int y=0;y<3;y++){level.setBlockAndUpdate(tree.above(y),Blocks.OAK_LOG.defaultBlockState());}
        for(var pos:BlockPos.betweenClosed(tree.offset(-1,3,-1),tree.offset(1,3,1))){
            level.setBlockAndUpdate(pos,Blocks.OAK_LEAVES.defaultBlockState().setValue(LeavesBlock.DISTANCE,1));
        }
        if(kind==3){
            // One real corridor exit. Both endpoints remain active, but every
            // geometric route between them must cross the demoted middle chunk.
            for(int x=3;x<=28;x++)for(int y=0;y<=4;y++){
                level.setBlockAndUpdate(at.offset(x,y,-4),Blocks.GLASS.defaultBlockState());
                level.setBlockAndUpdate(at.offset(x,y,4),Blocks.GLASS.defaultBlockState());
                if(x==28)for(int z=-3;z<=3;z++){level.setBlockAndUpdate(at.offset(x,y,z),Blocks.GLASS.defaultBlockState());}
            }
        }
        var person=colony.getCitizenManager().createAndRegisterCivilianData();
        var stand=kind==2?at.east(24).south():kind==3?at.east(6):at.north(2);
        colony.getCitizenManager().spawnOrCreateCivilian(person,level,List.of(stand),true);
        var actor=person.getEntity().orElseThrow();clear(person.getInventory());person.setSaturation(20);
        actor.setPos(Vec3.atBottomCenterOf(stand));actor.setOnGround(true);actor.setNoAi(true);actor.setPersistenceRequired();
        ((EntityCitizen)actor).getCitizenAI().setTickRate(0);
        var axe=new ItemStack(Items.WOODEN_AXE);person.getInventory().setStackInSlot(0,axe);
        var cold=new ChunkPos(kind==2?stand:kind==3?at.east(16):tree);
        var scene=new Scene(test,level,colony,owner,hall,rack,actor,axe,tree,cold,List.copyOf(forced),kind);
        test.runAfterDelay(20,()->warm(scene,0));
    }

    private static void warm(Scene s,int waited){
        try{
            if(!active(s,s.actor().blockPosition()) || !active(s,s.tree()) || !active(s,s.hall().getID())){
                s.test().assertTrue(waited<120,"The real native tree, actor and Hall must be active before demotion");
                s.test().runAfterDelay(5,()->warm(s,waited+5));return;
            }
            boolean natural=(boolean)method("ForesterGrove","isTree",ServerLevel.class,IColony.class,int.class,int.class,int.class)
                .invoke(null,s.level(),s.colony(),s.tree().getX(),s.tree().getY()+2,s.tree().getZ());
            boolean claimed=(boolean)method("DistrictPlanning","claimedAnchor",IColony.class,ServerLevel.class,BlockPos.class)
                .invoke(null,s.colony(),s.level(),s.tree());
            boolean outside=s.colony().getServerBuildingManager().getBuildings().values().stream().noneMatch(b->b.isInBuilding(s.tree()));
            s.test().assertTrue(natural && claimed && outside,
                "The finite tree must satisfy real natural canopy, native claim and outside-building conditions: natural="+natural+" claimed="+claimed+" outside="+outside);
            setting(s.test(),s.colony(),"growth.enabled","true");
            if(s.kind()==1 || s.kind()==3){
                var action=gather(s,false,s.tree());
                s.test().assertTrue(owns(s) && harvest(s) && !carrying(s) && standing(s)==3,
                    "The warm ordinary dispatcher must really admit this unpaid tree before its activity changes: "+action);
                // Exercise the actual admitted goal to populate its real route
                // while the actor remains at the declared transaction setup.
                for(var entry:s.actor().goalSelector.getAvailableGoals()){
                    if(entry.getGoal().getClass().getName().equals("com.backwards.colonyautopilot.FoundingFood$ForageTrip")){entry.getGoal().tick();}
                }
                s.test().assertTrue(!carrying(s),"Building the warm route cannot harvest at a distance");
                if(s.kind()==3){
                    var steps=routeSteps(s);
                    routeSnapshot(s,"warm-cache",steps);
                    s.test().assertTrue(!steps.isEmpty() && steps.stream().anyMatch(at->new ChunkPos(at).equals(s.cold())),
                        "The actual warm timber goal must cache a real route through the declared stripe before its tickets change: "+steps);
                }
            }
            demote(s,()->cold(s,0,0));
        }catch(Throwable failure){cleanup(s);throw problem(failure);}
    }

    private static void demote(Scene s,Runnable next){
        s.level().getChunkSource().addRegionTicket(TicketType.FORCED,s.cold(),0,s.cold());
        s.level().setChunkForced(s.cold().x,s.cold().z,false);next.run();
    }

    private static void cold(Scene s,int waited,int phase){
        try{
            var cell=s.cold().getWorldPosition().atY(s.hall().getID().getY());
            if(!s.level().isLoaded(cell) || active(s,cell)){
                s.test().assertTrue(waited<160,"Native ticket demotion must establish FULL loaded but non-entity-ticking cells");
                s.test().runAfterDelay(5,()->cold(s,waited+5,phase));return;
            }
            s.test().assertTrue(active(s,s.hall().getID()) && s.actor().isAlive()
                && s.actor().getCitizenData().getEntity().orElseThrow()==s.actor(),
                "The exact original actor must remain loaded and alive with an active native Hall");
            com.mojang.logging.LogUtils.getLogger().info("[TIMBER ACTIVITY] kind={} phase={} actor={} actorActive={} tree={} treeActive={} cold={} coldLoaded={} coldActive={} cargo={}",
                s.kind(),phase,s.actor().position(),active(s,s.actor().blockPosition()),s.tree(),active(s,s.tree()),cell,s.level().isLoaded(cell),active(s,cell),carrying(s));
            if(s.kind()==0){
                var action=gather(s,false,s.tree());
                s.test().assertTrue(active(s,s.actor().blockPosition()) && !active(s,s.tree()) && standing(s)==3
                    && !carrying(s) && !owns(s) && !harvest(s) && s.axe().getDamageValue()==0,
                    "A FULL-only tree must not acquire an unpaid harvest goal or terrain payment: "+action);
                promote(s,()->journey(s,false));
            }else if(s.kind()==1){
                s.test().assertTrue(active(s,s.actor().blockPosition()) && !active(s,s.tree()),"Only the already-admitted tree's activity may be lost");
                s.test().assertTrue(!harvest(s) && !owns(s) && !carrying(s) && standing(s)==3 && s.axe().getDamageValue()==0,
                    "An existing unpaid timber goal must release its FULL-only target without spending wood or tool wear");
                s.test().assertTrue(!s.actor().getPersistentData().contains("colonyautopilot:founding_trip"),
                    "Releasing unpaid activity must not leave an old timer that penalizes an unobserved cold interval");
                promote(s,()->journey(s,false));
            }else if(s.kind()==2 && phase==0){
                s.test().assertTrue(!active(s,s.actor().blockPosition()) && active(s,s.tree()),"Only the near actor cell must be non-ticking at the actual payment boundary");
                var action=gather(s,true,s.tree());
                s.test().assertTrue(standing(s)==3 && !carrying(s) && count(s.actor().getCitizenData().getInventory(),Items.OAK_LOG)==0
                    && s.axe().getDamageValue()==0,
                    "A loaded inactive actor must not pay an in-reach timber cut: "+action);
                promote(s,()->paidThenCold(s));
            }else if(s.kind()==2){
                var action=gather(s,false,null);
                s.test().assertTrue(!active(s,s.actor().blockPosition()) && carrying(s) && owns(s)
                    && count(s.actor().getCitizenData().getInventory(),Items.OAK_LOG)==1 && count(s.rack().getInventory(),Items.OAK_LOG)==0
                    && standing(s)==2 && s.axe().getDamageValue()==0,
                    "The same inactive paid log owner must retain its existing Hall return and exact physical cost: "+action);
                promote(s,()->journey(s,true));
            }else{
                s.test().assertTrue(active(s,s.actor().blockPosition()) && active(s,s.tree()),
                    "The cached-route control needs active endpoints on opposite sides of a real cold stripe");
                // The ordinary first dispatcher must not bypass the route guard
                // by starting native navigation before the admitted goal ticks.
                gather(s,false,s.tree());
                for(var entry:s.actor().goalSelector.getAvailableGoals()){
                    if(entry.getGoal().getClass().getName().equals("com.backwards.colonyautopilot.FoundingFood$ForageTrip")){entry.getGoal().tick();}
                }
                var steps=routeSteps(s);
                routeSnapshot(s,"cold-cache-recheck",steps);
                s.test().assertTrue(steps.stream().allMatch(at->active(s,at)),
                    "An unpaid timber route must discard inactive cached steps between active endpoints: "+steps);
                observeColdRoute(s);
            }
        }catch(Throwable failure){cleanup(s);throw problem(failure);}
    }

    private static void paidThenCold(Scene s){
        try{
            var action=gather(s,true,s.tree());
            s.test().assertTrue(standing(s)==2 && carrying(s) && count(s.actor().getCitizenData().getInventory(),Items.OAK_LOG)==1
                && count(s.rack().getInventory(),Items.OAK_LOG)==0 && s.axe().getDamageValue()==0,
                "The paid return must begin with one real permitted block and its registered native loot: "+action);
            demote(s,()->cold(s,0,1));
        }catch(Throwable failure){cleanup(s);throw problem(failure);}
    }

    private static void promote(Scene s,Runnable next){
        s.level().setChunkForced(s.cold().x,s.cold().z,true);awaitPromotion(s,0,next);
    }

    private static void awaitPromotion(Scene s,int waited,Runnable next){
        try{
            var cell=s.cold().getWorldPosition().atY(s.hall().getID().getY());
            if(!active(s,cell)){
                s.test().assertTrue(waited<160,"Restoring the native ticket must promote the same work region");
                s.test().runAfterDelay(5,()->awaitPromotion(s,waited+5,next));return;
            }
            next.run();
        }catch(Throwable failure){cleanup(s);throw problem(failure);}
    }

    private static void observeColdRoute(Scene s){
        s.actor().setNoAi(false);
        var audit=FoundingMovementAudit.start(s.test(),s.colony(),true,"timber-cold-route");
        var ticks=new int[]{0};
        audit.onObservedTick(observed->{
            boolean done=false;
            try{
                s.level().setDayTime(6000);s.colony().getPackageManager().getCloseSubscribers().add(s.owner());
                s.test().assertTrue(active(s,s.actor().blockPosition()),
                    "An unpaid timber route must not enter a FULL-only cell between active endpoints");
                s.test().assertTrue(standing(s)==3 && !carrying(s) && s.axe().getDamageValue()==0,
                    "The cold stripe cannot be bypassed by paying for a distant log");
                if(++ticks[0]>=140){
                    audit.finish();done=true;s.actor().setNoAi(true);
                    promote(s,()->journey(s,false));
                }
            }catch(Throwable failure){done=true;cleanup(s);throw problem(failure);}
        });
    }

    private static void journey(Scene s,boolean paid){
        try{
            var action=gather(s,false,paid?null:s.tree());
            // A refused source advances the existing nine-window survey. Let
            // those real bounded reviews revisit this tree after promotion;
            // never rewrite its cursor or invent a replacement work receipt.
            for(int reviewed=1;!paid && !owns(s) && reviewed<9;reviewed++){action=gather(s,false,s.tree());}
            s.test().assertTrue(owns(s) && (paid?carrying(s):harvest(s)),
                "Reactivation must reuse the same worker for actual admitted work or its paid return: "+action);
            s.actor().setNoAi(false);
            var audit=FoundingMovementAudit.start(s.test(),s.colony(),true,"timber-active-return-"+s.kind());
            var previous=new Vec3[]{s.actor().position()};var walked=new double[]{0};var ticks=new int[]{0};
            audit.onObservedTick(observed->{
                boolean done=false;
                try{
                    s.level().setDayTime(6000);s.colony().getPackageManager().getCloseSubscribers().add(s.owner());
                    walked[0]+=previous[0].distanceTo(s.actor().position());previous[0]=s.actor().position();
                    if(carrying(s) && ticks[0]%5==0){gather(s,false,null);}
                    s.test().assertTrue(standing(s)+count(s.actor().getCitizenData().getInventory(),Items.OAK_LOG)+count(s.rack().getInventory(),Items.OAK_LOG)==3
                        && s.axe().getDamageValue()==0 && s.actor().getCitizenData().getJob()==null
                        && s.actor().getCitizenData().getEntity().orElseThrow()==s.actor(),
                        "Every actual log must remain either standing, carried or deposited by its unchanged native owner");
                    if(count(s.rack().getInventory(),Items.OAK_LOG)==1){
                        s.test().assertTrue(standing(s)==2 && count(s.actor().getCitizenData().getInventory(),Items.OAK_LOG)==0 && !carrying(s)
                            && walked[0]>(paid?3:15),"Only one real cut and the original actor's physical Hall return may complete this journey");
                        audit.finish();done=true;
                        com.mojang.logging.LogUtils.getLogger().info("[TIMBER ACTIVITY] PASS kind={} ticks={} walked={} original={} standing=2 deposited=1 axeWear=0 paidBeforeReturn={}",
                            s.kind(),ticks[0],walked[0],s.actor().getCitizenData().getId(),paid);
                        s.test().succeed();return;
                    }
                    s.test().assertTrue(++ticks[0]<2200,"The reactivated original timber worker must finish one real paid Hall return; position="+s.actor().position()+" cargo="+carrying(s));
                }catch(Throwable failure){done=true;throw problem(failure);}
                finally{if(done){cleanup(s);}}
            });
        }catch(Throwable failure){cleanup(s);throw problem(failure);}
    }

    @SuppressWarnings({"rawtypes","unchecked"})
    private static String gather(Scene s,boolean withinReach,BlockPos destination)throws Exception{
        var raw=Class.forName("com.backwards.colonyautopilot.FoundingTimber$Raw");
        return (String)method("FoundingTimber","gather",IColony.class,ServerLevel.class,IBuilding.class,TileEntityRack.class,
            AbstractEntityCitizen.class,raw,ItemStack.class,boolean.class,BlockPos.class)
            .invoke(null,s.colony(),s.level(),s.hall(),s.rack(),s.actor(),Enum.valueOf((Class)raw,"TIMBER"),new ItemStack(Items.OAK_LOG),withinReach,destination);
    }
    private static boolean active(Scene s,BlockPos at){return s.level().isLoaded(at) && s.level().isPositionEntityTicking(at);}
    private static boolean carrying(Scene s){return s.actor().getPersistentData().contains(CARGO);}
    private static boolean owns(Scene s)throws Exception{return (boolean)method("FoundingFood","ownsMovement",AbstractEntityCitizen.class).invoke(null,s.actor());}
    private static boolean harvest(Scene s)throws Exception{return (boolean)method("FoundingFood","hasHarvestErrand",AbstractEntityCitizen.class,long.class).invoke(null,s.actor(),s.level().getGameTime());}
    @SuppressWarnings("unchecked")
    private static List<BlockPos> routeSteps(Scene s)throws Exception{
        var field=Class.forName("com.backwards.colonyautopilot.WorkstationWalk").getDeclaredField("routes");field.setAccessible(true);
        var route=((Map<?,?>)field.get(null)).get(s.actor());if(route==null){return List.of();}
        var accessor=route.getClass().getDeclaredMethod("steps");accessor.setAccessible(true);
        return List.copyOf((java.util.Collection<BlockPos>)accessor.invoke(route));
    }
    private static void routeSnapshot(Scene s,String phase,List<BlockPos> steps){
        var movement=s.actor().getMoveControl();
        for(var entry:s.actor().goalSelector.getAvailableGoals()){
            if(!entry.getGoal().getClass().getName().equals("com.backwards.colonyautopilot.FoundingFood$ForageTrip")){continue;}
            com.mojang.logging.LogUtils.getLogger().info("[TIMBER ROUTE] phase={} goal={} canUse={} running={} noAI={} actor={} navigationDone={} wanted={} steps={}",
                phase,entry.getGoal(),entry.getGoal().canUse(),entry.isRunning(),s.actor().isNoAi(),s.actor().position(),s.actor().getNavigation().isDone(),
                movement.hasWanted()?new Vec3(movement.getWantedX(),movement.getWantedY(),movement.getWantedZ()):"none",steps);
        }
    }
    private static int standing(Scene s){int count=0;for(int y=0;y<3;y++){if(s.level().getBlockState(s.tree().above(y)).is(Blocks.OAK_LOG)){count++;}}return count;}
    private static int count(IItemHandler inventory,Item item){int count=0;for(int slot=0;slot<inventory.getSlots();slot++){if(inventory.getStackInSlot(slot).is(item)){count+=inventory.getStackInSlot(slot).getCount();}}return count;}
    private static void clear(IItemHandlerModifiable inventory){for(int slot=0;slot<inventory.getSlots();slot++){inventory.setStackInSlot(slot,ItemStack.EMPTY);}}
    private static void setting(GameTestHelper test,IColony colony,String key,String value){test.assertTrue(ColonySettings.set(colony,ColonySettings.key(key),value,"GameTest",false)==null,"Invalid timber fixture setting "+key);}
    private static Method method(String owner,String name,Class<?>...args)throws Exception{var method=Class.forName("com.backwards.colonyautopilot."+owner).getDeclaredMethod(name,args);method.setAccessible(true);return method;}
    private static void cleanup(Scene s){
        s.level().getChunkSource().removeRegionTicket(TicketType.FORCED,s.cold(),0,s.cold());
        IColonyManager.getInstance().deleteColonyByWorld(s.colony().getID(),false,s.level());s.owner().discard();
        for(var chunk:s.forced()){s.level().setChunkForced(chunk.x,chunk.z,false);}
    }
    private static RuntimeException problem(Throwable failure){
        while(failure.getCause()!=null && failure.getCause()!=failure){failure=failure.getCause();}
        return failure instanceof RuntimeException runtime?runtime:new IllegalStateException(failure);
    }
}
