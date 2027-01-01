// GPL-3.0. Isolated native counterfactual: real ticket activity, live bill, unchanged finite survey.
package fixture;

import com.backwards.colonyautopilot.ColonySettings;
import com.ldtteam.structurize.storage.StructurePacks;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.workorders.WorkOrderType;
import com.minecolonies.api.entity.citizen.AbstractEntityCitizen;
import com.minecolonies.core.colony.Colony;
import com.minecolonies.core.colony.buildings.modules.BuildingModules;
import com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingBuilder;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingTownHall;
import com.minecolonies.core.colony.workorders.WorkOrderBuilding;
import com.minecolonies.core.entity.citizen.EntityCitizen;
import com.minecolonies.core.tileentities.TileEntityRack;
import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.entity.ai.goal.WrappedGoal;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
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

@GameTestHolder("colonyautopilot_prospecting_route_activity")
@PrefixGameTestTemplate(false)
public final class FoundingProspectingRouteActivityGameTest {
    private static final String RECEIPT="colonyautopilot:founding_iron_prospect";
    private static final String CARGO="colonyautopilot:founding_log";
    private record Scene(GameTestHelper test,ServerLevel level,Colony colony,FakePlayer owner,IBuilding hall,
        BuildingBuilder builder,WorkOrderBuilding order,TileEntityRack rack,AbstractEntityCitizen actor,
        ItemStack pick,BlockPos portal,BlockPos first,ChunkPos cold,List<ChunkPos> forced,int kind){}

    @GameTest(template="colony",templateNamespace="colonyautopilot_prospecting_route_activity",batch="prospect_cold_entrance",timeoutTicks=1600)
    public static void aFullOnlySurfaceCannotAdmitAnUnpaidProspectingEntrance(GameTestHelper test)throws Exception{start(test,0);}

    @GameTest(template="colony",templateNamespace="colonyautopilot_prospecting_route_activity",batch="prospect_cold_route",timeoutTicks=3600)
    public static void anActiveProspectingEndpointCannotContinueThroughAColdRoute(GameTestHelper test)throws Exception{start(test,1);}

    @GameTest(template="colony",templateNamespace="colonyautopilot_prospecting_route_activity",batch="prospect_cold_cut",timeoutTicks=1600)
    public static void anActiveProspectorCannotPayAnAdjacentFullOnlyClearanceCut(GameTestHelper test)throws Exception{start(test,2);}

    private static void start(GameTestHelper test,int kind)throws Exception{
        var level=test.getLevel();var raw=test.absolutePos(new BlockPos(79000+kind*512,80,32));
        var at=new BlockPos((raw.getX()>>4)*16+8,raw.getY(),(raw.getZ()>>4)*16+8);
        for(int x=(at.getX()-96)>>4;x<=(at.getX()+96)>>4;x++)for(int z=(at.getZ()-96)>>4;z<=(at.getZ()+96)>>4;z++){
            level.getChunk(x,z,ChunkStatus.FULL,true);
        }
        var forced=new ArrayList<ChunkPos>();
        for(int x=(at.getX()-64)>>4;x<=(at.getX()+64)>>4;x++)for(int z=(at.getZ()-64)>>4;z<=(at.getZ()+64)>>4;z++){
            level.getChunk(x,z);level.setChunkForced(x,z,true);forced.add(new ChunkPos(x,z));
        }
        if(StructurePacks.getStructurePack("Caledonia")==null || !active(level,at)){
            test.runAfterDelay(5,()->{try{start(test,kind);}catch(Throwable failure){throw problem(failure);}});return;
        }
        var owner=FakePlayerFactory.get(level,new GameProfile(UUID.randomUUID(),"ProspectRoute"));
        owner.setPos(Vec3.atBottomCenterOf(at));owner.setInvulnerable(true);level.addNewPlayer(owner);
        var colony=(Colony)IColonyManager.getInstance().createColony(level,at,owner,"Native prospect route activity","Caledonia");
        test.assertTrue(colony!=null,"The route activity fixture needs a real native colony");
        NativeCoordinatedSiteGameTests.prepareGround(test,colony,at);
        // A declared glass terrace is walkable but is not prospecting terrain.
        // Only the two actual stone supports can pass the unchanged finite survey.
        for(var pos:BlockPos.betweenClosed(at.offset(-48,-1,-48),at.offset(48,-1,48))){level.setBlock(pos,Blocks.GLASS.defaultBlockState(),2);}
        for(var pos:BlockPos.betweenClosed(at.offset(-40,0,-32),at.offset(44,6,32))){level.setBlock(pos,Blocks.AIR.defaultBlockState(),2);}
        for(var entry:Map.of("growth.enabled","false","planning.realisticProgression","true","planning.hutProcurement","true",
            "strategy.mode","auto","strategy.allowSpending","true","providence.enabled","false","autoupgrade.enabled","false").entrySet()){
            setting(test,colony,entry.getKey(),entry.getValue());
        }
        level.setDayTime(6000);
        var hall=NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutTownHall,at,"fundamentals/townhall",0);
        var arrivals=colony.getSettings().getSetting(BuildingTownHall.MOVE_IN);if(arrivals.getValue()){arrivals.trigger();}
        var builder=(BuildingBuilder)NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutBuilder,at.south(12),"fundamentals/builder",1);
        NativeStrategicGovernorGameTests.staff(test,colony,builder,builder.getModule(WorkerBuildingModule.class),builder.getID().south());
        var nativeBuilder=builder.getAllAssignedCitizen().iterator().next();nativeBuilder.setPaused(true);clear(nativeBuilder.getInventory());
        var project=NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutHome,at.south(18),"fundamentals/residence",0);
        var order=WorkOrderBuilding.create(WorkOrderType.BUILD,project);colony.getWorkManager().addWorkOrder(order,true);
        order.setClaimedBy(builder.getID());builder.setWorkOrder(order);
        builder.getModule(BuildingModules.BUILDING_RESOURCES).resetNeededResources();
        builder.getModule(BuildingModules.BUILDING_RESOURCES).addNeededResource(new ItemStack(ModBlocks.blockRack),1);
        var rack=(TileEntityRack)level.getBlockEntity(at);clear(rack.getInventory());clear(((TileEntityRack)level.getBlockEntity(builder.getID())).getInventory());
        rack.getInventory().setStackInSlot(0,new ItemStack(Items.COBBLESTONE,16));
        rack.getInventory().setStackInSlot(1,new ItemStack(Items.STICK,4));
        rack.getInventory().setStackInSlot(2,new ItemStack(Items.OAK_PLANKS,16));
        rack.getInventory().setStackInSlot(3,new ItemStack(Items.BREAD,8));
        rack.getInventory().setStackInSlot(4,new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.parse("structurize:sceptergold"))));
        var table=at.east();level.setBlockAndUpdate(table,Blocks.CRAFTING_TABLE.defaultBlockState());
        rack.getPersistentData().putLong("colonyautopilot:founding_table",table.asLong());
        var portal=at.east(kind==0?16:kind==1?32:23);var first=portal.east().below();
        level.setBlockAndUpdate(portal.below(),Blocks.STONE.defaultBlockState());level.setBlockAndUpdate(first,Blocks.STONE.defaultBlockState());
        if(kind==1){
            // The only corridor exit is west; every physical route to the active
            // eastern endpoint crosses the middle chunk, with no forced path data.
            for(int x=3;x<=37;x++)for(int y=0;y<=4;y++){
                level.setBlockAndUpdate(at.offset(x,y,-4),Blocks.GLASS.defaultBlockState());
                level.setBlockAndUpdate(at.offset(x,y,4),Blocks.GLASS.defaultBlockState());
                if(x==37)for(int z=-3;z<=3;z++){level.setBlockAndUpdate(at.offset(x,y,z),Blocks.GLASS.defaultBlockState());}
            }
        }
        var person=colony.getCitizenManager().createAndRegisterCivilianData();var stand=kind==1?at.east(3):at.north(2);
        colony.getCitizenManager().spawnOrCreateCivilian(person,level,List.of(stand),true);
        var actor=person.getEntity().orElseThrow();clear(person.getInventory());person.setSaturation(20);
        actor.setPos(Vec3.atBottomCenterOf(stand));actor.setOnGround(true);actor.setPersistenceRequired();
        ((EntityCitizen)actor).getCitizenAI().setTickRate(0);
        var pick=new ItemStack(Items.STONE_PICKAXE);person.getInventory().setStackInSlot(0,pick);
        var cold=new ChunkPos(kind==0?portal:kind==1?at.east(16):first);
        var scene=new Scene(test,level,colony,owner,hall,builder,order,rack,actor,pick,portal,first,cold,List.copyOf(forced),kind);
        test.runAfterDelay(20,()->warm(scene,0));
    }

    private static void warm(Scene s,int waited){
        try{
            if(!active(s.level(),s.actor().blockPosition()) || !active(s.level(),s.portal()) || !active(s.level(),s.first()) || !active(s.level(),s.hall().getID())){
                s.test().assertTrue(waited<120,"Actor, Hall, real work and route must all tick before the native ticket transition");
                s.test().runAfterDelay(5,()->warm(s,waited+5));return;
            }
            setting(s.test(),s.colony(),"growth.enabled","true");
            var dispatched=supply(s);
            s.test().assertTrue(demand(s) && !receipt(s).contains("entrance"),
                "The actual supply dispatcher must record its live first-iron bill before the finite survey reaches the remote entrance: "+dispatched+" receipt="+receipt(s));
            s.test().assertTrue(proof(s,s.portal(),false)!=null && proof(s,s.portal(),true)!=null,
                "The declared surface needs real native claim, physical support and an active walking return before demotion");
            if(s.kind()!=0){
                survey(s);
                s.test().assertTrue(receipt(s).contains("entrance") && receipt(s).getLong("entrance")==s.portal().asLong()
                    && receipt(s).getInt("worker")==id(s) && receipt(s).getInt("cuts")==0 && s.pick().getDamageValue()==0 && !carrying(s),
                    "The unmodified finite surface survey must really admit the declared warm entrance, owner and unpaid lease: "+receipt(s));
                s.test().assertTrue(receipt(s).getIntArray("directions")[0]==net.minecraft.core.Direction.EAST.get3DDataValue(),
                    "The ordinary outward heading must select the declared eastern first clearance block");
                var entry=goal(s);s.test().assertTrue(entry!=null && entry.getGoal().canUse(),"The real admitted prospecting goal must be eligible");
                if(s.kind()==1){
                    entry.getGoal().tick();var steps=routeSteps(s);snapshot(s,"warm-route",steps);
                    s.test().assertTrue(!steps.isEmpty() && steps.stream().anyMatch(at->new ChunkPos(at).equals(s.cold())),
                        "The actual admitted goal must cache its own real warm route through the future cold stripe");
                }else{
                    // Declared transaction pose only: this case claims payment,
                    // not an observed outbound journey. No receipt/cargo is edited.
                    s.actor().setPos(Vec3.atBottomCenterOf(s.portal()));s.actor().setDeltaMovement(Vec3.ZERO);s.actor().setOnGround(true);
                    s.actor().getNavigation().stop();s.actor().getMoveControl().setWantedPosition(s.actor().getX(),s.actor().getY(),s.actor().getZ(),0);
                }
            }
            s.level().getChunkSource().addRegionTicket(TicketType.FORCED,s.cold(),0,s.cold());
            s.level().setChunkForced(s.cold().x,s.cold().z,false);cold(s,0);
        }catch(Throwable failure){cleanup(s);throw problem(failure);}
    }

    private static void cold(Scene s,int waited){
        try{
            var cell=s.cold().getWorldPosition().atY(s.hall().getID().getY());
            if(!s.level().isLoaded(cell) || active(s.level(),cell)){
                s.test().assertTrue(waited<160,"Real native tickets must establish loaded FULL-only work cells");
                s.test().runAfterDelay(1,()->cold(s,waited+1));return;
            }
            if(s.kind()==2 && !s.actor().onGround()){
                // Observe native collision after the declared transaction pose;
                // neither the activity flag nor the payment footing is forced.
                s.test().assertTrue(waited<160,"The original transaction actor must naturally regain supported footing before payment");
                s.test().runAfterDelay(1,()->cold(s,waited+1));return;
            }
            s.test().assertTrue(active(s.level(),s.actor().blockPosition()) && active(s.level(),s.hall().getID()) && demand(s)
                && s.actor().isAlive() && s.actor().getCitizenData().getEntity().orElseThrow()==s.actor(),
                "The original live actor and Hall must stay active while the same actual unpaid bill remains current");
            snapshot(s,"native-full-only",routeSteps(s));
            if(s.kind()==0){
                s.test().assertTrue(!active(s.level(),s.portal()) && proof(s,s.portal(),false)!=null && proof(s,s.portal(),true)==null,
                    "This entrance must remain geometrically reachable but genuinely non-ticking before admission");
                String action=survey(s);
                s.test().assertTrue(!receipt(s).contains("entrance") && !receipt(s).contains("worker") && !owns(s)
                    && receipt(s).getInt("cuts")==0 && s.pick().getDamageValue()==0 && !carrying(s)
                    && s.level().getBlockState(s.first()).is(Blocks.STONE),
                    "A FULL-only surface must not admit a fresh unpaid prospecting entrance or movement lease: "+action+" receipt="+receipt(s));
                finish(s);
            }else if(s.kind()==1){
                s.test().assertTrue(active(s.level(),s.portal()) && proof(s,s.portal(),false)!=null && proof(s,s.portal(),true)==null,
                    "Both endpoints must remain active with only the required route stripe inactive");
                observeRoute(s);
            }else{
                s.test().assertTrue(active(s.level(),s.portal()) && !active(s.level(),s.first())
                    && s.actor().position().distanceToSqr(Vec3.atBottomCenterOf(s.portal()))<.4 && s.actor().onGround(),
                    "The actual payment boundary needs an active standing actor beside a cold in-reach stone support");
                String action=review(s);
                com.mojang.logging.LogUtils.getLogger().info("[PROSPECT ROUTE PAYMENT] action={} block={} pickWear={} cobble={} cargo={} receipt={}",
                    action,s.level().getBlockState(s.first()),s.pick().getDamageValue(),count(s.actor().getCitizenData().getInventory(),Items.COBBLESTONE),carrying(s),receipt(s));
                s.test().assertTrue(s.level().getBlockState(s.first()).is(Blocks.STONE) && s.pick().getDamageValue()==0
                    && count(s.actor().getCitizenData().getInventory(),Items.COBBLESTONE)==0 && !carrying(s)
                    && receipt(s).getInt("cuts")==0 && receipt(s).getInt("lifetimeCuts")==0,
                    "An active prospector must not pay an adjacent FULL-only clearance block: "+action+" receipt="+receipt(s));
                promote(s,0);
            }
        }catch(Throwable failure){cleanup(s);throw problem(failure);}
    }

    private static void observeRoute(Scene s){
        var audit=FoundingMovementAudit.start(s.test(),s.colony(),true,"prospect-cold-route");var ticks=new int[]{0};
        audit.onObservedTick(observed->{
            boolean done=false;
            try{
                s.level().setDayTime(6000);s.colony().getPackageManager().getCloseSubscribers().add(s.owner());
                if(ticks[0]%5==0){review(s);}
                var entry=goal(s);var move=s.actor().getMoveControl();
                boolean admitted=entry!=null && entry.getGoal().canUse(),running=entry!=null && entry.isRunning();
                var wanted=move.hasWanted()?BlockPos.containing(move.getWantedX(),move.getWantedY(),move.getWantedZ()):null;
                if(ticks[0]%5==0 || wanted!=null && !active(s.level(),wanted)){snapshot(s,"cold-observed-tick-"+ticks[0],routeSteps(s));}
                s.test().assertTrue(!admitted || !running || wanted==null || active(s.level(),wanted),
                    "An unpaid prospecting route must remain entity-active: live wanted cell; admitted="+admitted+" running="+running+" actor="+s.actor().position()+" wanted="+wanted);
                if(!active(s.level(),s.actor().blockPosition())){snapshot(s,"actual-cold-cell-crossing",routeSteps(s));}
                s.test().assertTrue(active(s.level(),s.actor().blockPosition()),
                    "An unpaid prospecting route must remain entity-active: actual actor entered a FULL-only route cell; admitted="+admitted+" running="+running+" actor="+s.actor().position()+" cold="+s.cold());
                s.test().assertTrue(!carrying(s) && s.pick().getDamageValue()==0 && receipt(s).getInt("cuts")==0
                    && receipt(s).getInt("heading")==0 && !receipt(s).getBoolean("replan"),
                    "Holding a cold unpaid route must retain its unspent physical costs and finite geometry");
                if(++ticks[0]>=40){audit.finish();promote(s,0);}
            }catch(Throwable failure){audit.finish();done=true;throw problem(failure);}
            finally{if(done){cleanup(s);}}
        });
    }

    private static void promote(Scene s,int waited){
        try{
            if(waited==0){s.level().setChunkForced(s.cold().x,s.cold().z,true);}
            var cell=s.cold().getWorldPosition().atY(s.hall().getID().getY());
            if(!active(s.level(),cell)){
                s.test().assertTrue(waited<160,"Restoring the native ticket must reactivate the same declared work region");
                s.test().runAfterDelay(1,()->promote(s,waited+1));return;
            }
            paidJourney(s);
        }catch(Throwable failure){cleanup(s);throw problem(failure);}
    }

    private static void paidJourney(Scene s){
        var base=count(s.rack().getInventory(),Items.COBBLESTONE);var audit=FoundingMovementAudit.start(s.test(),s.colony(),true,"prospect-reactivated-return");
        var ticks=new int[]{0};var walked=new double[]{0};var previous=new Vec3[]{s.actor().position()};
        audit.onObservedTick(observed->{
            boolean done=false;
            try{
                s.level().setDayTime(6000);s.colony().getPackageManager().getCloseSubscribers().add(s.owner());
                walked[0]+=previous[0].distanceTo(s.actor().position());previous[0]=s.actor().position();
                if(ticks[0]%5==0 && (receipt(s).getInt("cuts")==0 || carrying(s))){review(s);}
                int cuts=receipt(s).getInt("cuts"),held=count(s.actor().getCitizenData().getInventory(),Items.COBBLESTONE),stored=count(s.rack().getInventory(),Items.COBBLESTONE);
                s.test().assertTrue(cuts<=1 && s.pick().getDamageValue()==cuts && held+stored==base+cuts
                    && receipt(s).getInt("lifetimeCuts")==cuts && s.actor().getCitizenData().getEntity().orElseThrow()==s.actor()
                    && s.actor().getCitizenData().getJob()==null && s.builder().getWorkOrder()==s.order()
                    && s.order().getClaimedBy().equals(s.builder().getID()) && s.level().getBlockState(s.portal().below()).is(Blocks.STONE),
                    "Reactivated work must conserve one real cut, native loot, exact wear, original actor and unchanged bill");
                if(stored==base+1){
                    s.test().assertTrue(cuts==1 && held==0 && !carrying(s) && s.level().isEmptyBlock(s.first()) && walked[0]>(s.kind()==1?35:10),
                        "The reactivated original prospector must physically complete its one paid Hall return");
                    com.mojang.logging.LogUtils.getLogger().info("[PROSPECT ROUTE RETURN] PASS kind={} ticks={} walked={} original={} cuts=1 pickWear=1 deposited=1",s.kind(),ticks[0],walked[0],id(s));
                    audit.finish();done=true;s.test().succeed();return;
                }
                s.test().assertTrue(++ticks[0]<2200,"The reactivated unchanged worker must finish one physical paid return; actor="+s.actor().position()+" receipt="+receipt(s));
            }catch(Throwable failure){audit.finish();done=true;throw problem(failure);}
            finally{if(done){cleanup(s);}}
        });
    }

    private static String survey(Scene s)throws Exception{
        String action="";int reviews=0;
        while(!receipt(s).contains("entrance") && reviews++<128){action=review(s);}
        com.mojang.logging.LogUtils.getLogger().info("[PROSPECT ROUTE SURVEY] kind={} nativeReviews={} action={} receipt={}",s.kind(),reviews,action,receipt(s));
        return action;
    }
    private static Object proof(Scene s,BlockPos stand,boolean active)throws Exception{
        return method("FoundingQuarryAccess",active?"fromActiveStand":"fromStand",IColony.class,ServerLevel.class,IBuilding.class,BlockPos.class)
            .invoke(null,s.colony(),s.level(),s.hall(),stand);
    }
    private static String supply(Scene s)throws Exception{
        for(var key:List.of("colonyautopilot:next_forage","colonyautopilot:next_specialist_tools","colonyautopilot:next_paid_field")){
            s.rack().getPersistentData().putLong(key,s.level().getGameTime()+80);
        }
        return (String)method("HutRecipeProcurement","supplyFirstBuilder",IColony.class,ServerLevel.class).invoke(null,s.colony(),s.level());
    }
    private static String review(Scene s)throws Exception{return (String)method("FoundingProspecting","review",IColony.class,ServerLevel.class,IBuilding.class,TileEntityRack.class,AbstractEntityCitizen.class).invoke(null,s.colony(),s.level(),s.hall(),s.rack(),s.actor());}
    private static boolean demand(Scene s)throws Exception{return (boolean)method("HutRecipeProcurement","prospectingDemandCurrent",IColony.class,ServerLevel.class,IBuilding.class,TileEntityRack.class).invoke(null,s.colony(),s.level(),s.hall(),s.rack());}
    private static boolean owns(Scene s)throws Exception{return (boolean)method("FoundingFood","ownsMovement",AbstractEntityCitizen.class).invoke(null,s.actor());}
    private static CompoundTag receipt(Scene s){return s.rack().getPersistentData().getCompound(RECEIPT);}
    private static int id(Scene s){return s.actor().getCitizenData().getId();}
    private static boolean carrying(Scene s){return s.actor().getPersistentData().contains(CARGO);}
    private static boolean active(ServerLevel level,BlockPos at){return level.isLoaded(at) && level.isPositionEntityTicking(at);}
    private static WrappedGoal goal(Scene s){return s.actor().goalSelector.getAvailableGoals().stream().filter(entry->entry.getGoal().getClass().getName().equals("com.backwards.colonyautopilot.FoundingFood$ForageTrip")).findFirst().orElse(null);}
    @SuppressWarnings("unchecked")
    private static List<BlockPos> routeSteps(Scene s)throws Exception{
        var field=Class.forName("com.backwards.colonyautopilot.WorkstationWalk").getDeclaredField("routes");field.setAccessible(true);
        var route=((Map<?,?>)field.get(null)).get(s.actor());if(route==null){return List.of();}
        var getter=route.getClass().getDeclaredMethod("steps");getter.setAccessible(true);
        return List.copyOf((java.util.Collection<BlockPos>)getter.invoke(route));
    }
    private static void snapshot(Scene s,String phase,List<BlockPos> steps){
        var entry=goal(s);var move=s.actor().getMoveControl();
        com.mojang.logging.LogUtils.getLogger().info("[PROSPECT ROUTE] kind={} phase={} actor={} actorActive={} portal={} portalActive={} first={} firstActive={} goal={} canUse={} running={} noAI={} onGround={} navDone={} hasWanted={} storedWanted={} steps={} receipt={}",
            s.kind(),phase,s.actor().position(),active(s.level(),s.actor().blockPosition()),s.portal(),active(s.level(),s.portal()),s.first(),active(s.level(),s.first()),
            entry==null?null:entry.getGoal(),entry!=null && entry.getGoal().canUse(),entry!=null && entry.isRunning(),s.actor().isNoAi(),s.actor().onGround(),s.actor().getNavigation().isDone(),
            move.hasWanted(),new Vec3(move.getWantedX(),move.getWantedY(),move.getWantedZ()),steps,receipt(s));
    }
    private static int count(IItemHandler bag,Item item){int n=0;for(int i=0;i<bag.getSlots();i++){if(bag.getStackInSlot(i).is(item)){n+=bag.getStackInSlot(i).getCount();}}return n;}
    private static void clear(IItemHandlerModifiable bag){for(int i=0;i<bag.getSlots();i++){bag.setStackInSlot(i,ItemStack.EMPTY);}}
    private static void setting(GameTestHelper test,IColony colony,String key,String value){test.assertTrue(ColonySettings.set(colony,ColonySettings.key(key),value,"GameTest",false)==null,"Invalid prospect route fixture setting "+key);}
    private static Method method(String owner,String name,Class<?>...args)throws Exception{var method=Class.forName("com.backwards.colonyautopilot."+owner).getDeclaredMethod(name,args);method.setAccessible(true);return method;}
    private static void finish(Scene s){s.test().succeed();cleanup(s);}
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
