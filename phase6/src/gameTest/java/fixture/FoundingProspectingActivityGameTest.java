// GPL-3.0. Real native chunk-ticket transitions, not synthetic actor activity flags.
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
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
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

@GameTestHolder("colonyautopilot_prospecting_activity")
@PrefixGameTestTemplate(false)
public final class FoundingProspectingActivityGameTest {
    private static final String RECEIPT="colonyautopilot:founding_iron_prospect";
    private static final String CARGO="colonyautopilot:founding_log";
    private record Scene(GameTestHelper test,ServerLevel level,Colony colony,FakePlayer owner,IBuilding hall,
        BuildingBuilder builder,WorkOrderBuilding order,TileEntityRack rack,AbstractEntityCitizen original,
        AbstractEntityCitizen helper,ItemStack pick,BlockPos portal,BlockPos first,ChunkPos cold,List<ChunkPos> forced,int kind,Object[] cut){}

    @GameTest(template="colony",batch="prospecting_inactive_admission",timeoutTicks=900)
    public static void aLoadedInactiveFounderCannotAcquireAWorkLeaseAndAnActiveHelperCanProgress(GameTestHelper test)throws Exception{start(test,0);}

    @GameTest(template="colony",batch="prospecting_inactive_cached_cut",timeoutTicks=900)
    public static void nativeActivityLossRefusesTheCachedUnpaidCutAndDoesNotSpendAHeading(GameTestHelper test)throws Exception{start(test,1);}

    @GameTest(template="colony",batch="prospecting_inactive_paid_return",timeoutTicks=3500)
    public static void actualPaidCargoKeepsItsOwnerAcrossActivityLossAndWithdrawnDemand(GameTestHelper test)throws Exception{start(test,2);}

    private static void start(GameTestHelper test,int kind)throws Exception{
        var level=test.getLevel();var raw=test.absolutePos(new BlockPos(58000+kind*512,80,32));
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
        var owner=FakePlayerFactory.get(level,new GameProfile(UUID.randomUUID(),"ProspectActivity"));
        owner.setPos(Vec3.atBottomCenterOf(at));owner.setInvulnerable(true);level.addNewPlayer(owner);
        var colony=(Colony)IColonyManager.getInstance().createColony(level,at,owner,"Native prospecting activity","Caledonia");
        test.assertTrue(colony!=null,"The ticket transition needs a real registered colony");
        NativeCoordinatedSiteGameTests.prepareGround(test,colony,at);
        for(var pos:BlockPos.betweenClosed(at.offset(-40,0,-32),at.offset(50,4,32))){level.setBlockAndUpdate(pos,Blocks.AIR.defaultBlockState());}
        for(var entry:Map.of("growth.enabled","false","planning.realisticProgression","true","planning.hutProcurement","true",
            "strategy.mode","auto","strategy.allowSpending","true","providence.enabled","false","autoupgrade.enabled","false").entrySet()){
            setting(test,colony,entry.getKey(),entry.getValue());
        }
        level.setDayTime(6000);
        var hall=NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutTownHall,at,"fundamentals/townhall",0);
        var arrivals=colony.getSettings().getSetting(BuildingTownHall.MOVE_IN);if(arrivals.getValue()){arrivals.trigger();}
        var builder=(BuildingBuilder)NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutBuilder,at.south(12),"fundamentals/builder",1);
        NativeStrategicGovernorGameTests.staff(test,colony,builder,builder.getModule(WorkerBuildingModule.class),builder.getID().south());
        var nativeBuilder=builder.getAllAssignedCitizen().iterator().next();nativeBuilder.setPaused(true);
        nativeBuilder.getEntity().orElseThrow().setNoAi(true);clear(nativeBuilder.getInventory());
        var project=NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutHome,at.south(18),"fundamentals/residence",0);
        var order=WorkOrderBuilding.create(WorkOrderType.BUILD,project);colony.getWorkManager().addWorkOrder(order,true);
        order.setClaimedBy(builder.getID());builder.setWorkOrder(order);
        builder.getModule(BuildingModules.BUILDING_RESOURCES).resetNeededResources();
        builder.getModule(BuildingModules.BUILDING_RESOURCES).addNeededResource(new ItemStack(ModBlocks.blockRack),1);
        var rack=(TileEntityRack)level.getBlockEntity(at);clear(rack.getInventory());
        clear(((TileEntityRack)level.getBlockEntity(builder.getID())).getInventory());
        rack.getInventory().setStackInSlot(0,new ItemStack(Items.COBBLESTONE,16));
        rack.getInventory().setStackInSlot(1,new ItemStack(Items.STICK,4));
        rack.getInventory().setStackInSlot(2,new ItemStack(Items.OAK_PLANKS,16));
        rack.getInventory().setStackInSlot(3,new ItemStack(Items.BREAD,8));
        rack.getInventory().setStackInSlot(4,new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.parse("structurize:sceptergold"))));
        var table=at.east();level.setBlockAndUpdate(table,Blocks.CRAFTING_TABLE.defaultBlockState());
        rack.getPersistentData().putLong("colonyautopilot:founding_table",table.asLong());
        var coldCell=at.east(48);var portal=kind==0?at.west(8):coldCell;var first=portal.north().below();
        level.setBlockAndUpdate(first,Blocks.STONE.defaultBlockState());
        var legacy=new CompoundTag();legacy.putLong("entrance",portal.asLong());legacy.putInt("heading",0);
        legacy.putInt("segment",0);legacy.putInt("cuts",0);legacy.putInt("maxCutsGlobal",144);
        rack.getPersistentData().put(RECEIPT,legacy);
        var original=adult(colony,level,coldCell.south(3));var helper=adult(colony,level,at.north(2));
        helper.getCitizenData().setPaused(true);
        var pick=new ItemStack(Items.STONE_PICKAXE);original.getCitizenData().getInventory().setStackInSlot(0,pick);
        helper.getCitizenData().getInventory().setStackInSlot(0,new ItemStack(Items.STONE_PICKAXE));
        var scene=new Scene(test,level,colony,owner,hall,builder,order,rack,original,helper,pick,portal,first,new ChunkPos(coldCell),List.copyOf(forced),kind,new Object[1]);
        test.runAfterDelay(20,()->warm(scene,0));
    }

    private static void warm(Scene s,int waited){
        try{
            if(!active(s,s.original()) || !active(s,s.helper()) || !s.level().isPositionEntityTicking(s.hall().getID())){
                s.test().assertTrue(waited<120,"Native actor/Hall activity must be real before the ticket transition");
                s.test().runAfterDelay(5,()->warm(s,waited+5));return;
            }
            if(s.kind()!=0){
                setting(s.test(),s.colony(),"growth.enabled","true");var action=supply(s);
                s.test().assertTrue(receipt(s).getInt("worker")==id(s.original()) && demand(s),
                    "The original active actor must acquire a lease from the real native Rack bill: "+action);
                s.original().setPos(Vec3.atBottomCenterOf(s.portal()));s.original().setOnGround(true);
                if(s.kind()==1){
                    var proof=method("FoundingQuarryAccess","afterRemoval",ServerLevel.class,IBuilding.class,AbstractEntityCitizen.class,BlockPos.class)
                        .invoke(null,s.level(),s.hall(),s.original(),s.first());
                    s.test().assertTrue(proof!=null,"The cached candidate must have a real geometric paid-return proof before demotion");
                    var cutType=Class.forName("com.backwards.colonyautopilot.FoundingProspecting$Cut");
                    var constructor=cutType.getDeclaredConstructor(BlockPos.class,BlockPos.class,BlockState.class,proof.getClass());constructor.setAccessible(true);
                    s.cut()[0]=constructor.newInstance(s.first(),s.portal(),s.level().getBlockState(s.first()),proof);
                    s.test().assertTrue((boolean)method("FoundingProspecting","validCut",IColony.class,ServerLevel.class,IBuilding.class,TileEntityRack.class,AbstractEntityCitizen.class,cutType)
                        .invoke(null,s.colony(),s.level(),s.hall(),s.rack(),s.original(),s.cut()[0]),"The exact cached cut must really be payable while its actor is ticking");
                }else{
                    action=prospect(s,s.original());
                    s.test().assertTrue(s.level().isEmptyBlock(s.first()) && count(s.original(),Items.COBBLESTONE)==1
                        && s.pick().getDamageValue()==1 && receipt(s).getInt("cuts")==1 && receipt(s).getInt("lifetimeCuts")==1
                        && carrying(s.original()),"Paid ownership must begin with actual native block loot and tool wear: "+action);
                }
                setting(s.test(),s.colony(),"growth.enabled","false");
            }
            s.level().getChunkSource().addRegionTicket(TicketType.FORCED,s.cold(),0,s.cold());
            s.level().setChunkForced(s.cold().x,s.cold().z,false);
            cold(s,0);
        }catch(Throwable failure){cleanup(s);throw problem(failure);}
    }

    private static void cold(Scene s,int waited){
        boolean continuing=false;
        try{
            if(!s.level().isLoaded(s.original().blockPosition()) || active(s,s.original())){
                s.test().assertTrue(waited<160,"Native tickets must establish a loaded actor cell without entity ticking");
                continuing=true;s.test().runAfterDelay(5,()->cold(s,waited+5));return;
            }
            s.test().assertTrue(active(s,s.helper()) && s.level().isPositionEntityTicking(s.hall().getID())
                && s.original().isAlive() && s.original().getCitizenData().getEntity().orElseThrow()==s.original(),
                "The same original entity must be loaded/inactive while its real helper and Hall remain active");
            com.mojang.logging.LogUtils.getLogger().info("[PROSPECT ACTIVITY] kind={} loaded={} ticking={} original={} uuid={} position={} helperActive={} receipt={}",
                s.kind(),s.level().isLoaded(s.original().blockPosition()),active(s,s.original()),id(s.original()),s.original().getUUID(),
                s.original().position(),active(s,s.helper()),receipt(s));
            setting(s.test(),s.colony(),"growth.enabled","true");
            if(s.kind()==0){fresh(s);}
            else if(s.kind()==1){cached(s);}
            else{paid(s);continuing=true;}
        }catch(Throwable failure){throw problem(failure);}
        finally{if(!continuing){cleanup(s);}}
    }

    private static void fresh(Scene s)throws Exception{
        var action=supply(s);
        s.test().assertTrue(demand(s),"A real native construction bill must reach the unpaid first-iron path: "+action);
        s.test().assertTrue(!receipt(s).contains("worker") && !receipt(s).contains("leaseUntil")
            && receipt(s).getInt("cuts")==0 && s.pick().getDamageValue()==0 && !carrying(s.original())
            && s.level().getBlockState(s.first()).is(Blocks.STONE),
            "A loaded non-ticking founder must not acquire a new unpaid prospecting lease: "+action+" receipt="+receipt(s));
        s.helper().getCitizenData().setPaused(false);action=supply(s);
        s.test().assertTrue(receipt(s).getInt("worker")==id(s.helper()) && active(s,s.helper())
            && !active(s,s.original()),"The actual supply dispatcher must offer its active helper after refusing the inactive founder: "+action+" receipt="+receipt(s));
        s.helper().setPos(Vec3.atBottomCenterOf(s.portal()));s.helper().setOnGround(true);
        action=prospect(s,s.helper());
        s.test().assertTrue(s.level().isEmptyBlock(s.first()) && count(s.helper(),Items.COBBLESTONE)==1
            && s.helper().getCitizenData().getInventory().getStackInSlot(0).getDamageValue()==1
            && receipt(s).getInt("cuts")==1 && receipt(s).getInt("lifetimeCuts")==1
            && s.pick().getDamageValue()==0 && count(s.original(),Items.COBBLESTONE)==0
            && s.builder().getWorkOrder()==s.order() && s.order().getClaimedBy().equals(s.builder().getID()),
            "The active helper must pay one real cut for the unchanged native bill without replacing or charging the inactive founder: "+action);
        s.test().succeed();
    }

    private static void cached(Scene s)throws Exception{
        var cutType=Class.forName("com.backwards.colonyautopilot.FoundingProspecting$Cut");
        var action=(String)method("FoundingTimber","prospect",IColony.class,ServerLevel.class,IBuilding.class,TileEntityRack.class,AbstractEntityCitizen.class,cutType)
            .invoke(null,s.colony(),s.level(),s.hall(),s.rack(),s.original(),s.cut()[0]);
        s.test().assertTrue(s.level().getBlockState(s.first()).is(Blocks.STONE) && s.pick().getDamageValue()==0
            && count(s.original(),Items.COBBLESTONE)==0 && !carrying(s.original()) && receipt(s).getInt("cuts")==0,
            "The native payment boundary must refuse a previously valid cut after its actor stops ticking: "+action);
        // Advance the existing real lease to its declared observed-expiry edge;
        // no paid cuts, completed headings, stock, or actors are fabricated.
        var data=receipt(s);data.putLong("leaseUntil",s.level().getGameTime()-1);data.putLong("lastReviewedAt",s.level().getGameTime()-1);
        s.rack().getPersistentData().put(RECEIPT,data);s.helper().getCitizenData().setPaused(false);
        action=prospect(s,s.helper());
        s.test().assertTrue(receipt(s).getInt("worker")==id(s.helper()) && !receipt(s).getBoolean("replan")
            && !receipt(s).getBoolean("stalled") && receipt(s).getInt("heading")==0 && receipt(s).getInt("cuts")==0
            && receipt(s).getLong("entrance")==s.portal().asLong() && !carrying(s.original()),
            "An inactive review gap must release only unpaid intent, retaining geometry without spending a heading: "+action);
        s.test().succeed();
    }

    private static void paid(Scene s)throws Exception{
        s.helper().getCitizenData().setPaused(false);
        var owner=method("FoundingProspecting","smeltingWorker",IColony.class,ServerLevel.class,IBuilding.class,TileEntityRack.class,AbstractEntityCitizen.class)
            .invoke(null,s.colony(),s.level(),s.hall(),s.rack(),s.helper());
        s.test().assertTrue(owner==s.original(),"An inactive paid carrier must retain its exact ownership instead of lending its cargo to another helper");
        s.builder().getModule(BuildingModules.BUILDING_RESOURCES).resetNeededResources();
        s.test().assertTrue(!demand(s),"The original native material demand must actually be withdrawn");
        method("FoundingProspecting","releaseUnpaid",TileEntityRack.class).invoke(null,s.rack());
        conserved(s);
        var data=receipt(s);
        method("ProspectingEpisodes","beginReturn",CompoundTag.class,String.class).invoke(null,data,"fixture ends this genuinely paid leg after native activity loss");
        s.rack().getPersistentData().put(RECEIPT,data);returning(s);
        conserved(s);
        s.test().assertTrue(receipt(s).getString("phase").equals("returning") || receipt(s).getString("phase").equals("return_hold"),
            "The accepted no-cut return must keep its paid episode while the original actor is inactive");
        s.helper().getCitizenData().setPaused(true);
        s.level().setChunkForced(s.cold().x,s.cold().z,true);promoted(s,0);
    }

    private static void conserved(Scene s){
        s.test().assertTrue(count(s.original(),Items.COBBLESTONE)==1 && count(s.helper(),Items.COBBLESTONE)==0
            && count(s.rack().getInventory(),Items.COBBLESTONE)==16 && s.pick().getDamageValue()==1
            && carrying(s.original()) && receipt(s).getInt("cuts")==1 && receipt(s).getInt("lifetimeCuts")==1
            && receipt(s).getInt(receipt(s).contains("worker")?"worker":"lastOwner")==id(s.original()),
            "Activity loss and demand withdrawal must preserve the exact paid owner, one actual cobble, tool wear and paid history");
    }

    private static void promoted(Scene s,int waited){
        try{
            if(!active(s,s.original())){
                s.test().assertTrue(waited<160,"Restoring the real forced ticket must promote the same actor cell");
                s.test().runAfterDelay(5,()->promoted(s,waited+5));return;
            }
            conserved(s);s.original().setNoAi(false);
            var audit=FoundingMovementAudit.start(s.test(),s.colony(),true,"prospecting-activity-return");
            var previous=new Vec3[]{s.original().position()};var walked=new double[]{0};var ticks=new int[]{0};
            audit.onObservedTick(observed->{
                boolean done=false;
                try{
                    s.level().setDayTime(6000);s.colony().getPackageManager().getCloseSubscribers().add(s.owner());
                    walked[0]+=previous[0].distanceTo(s.original().position());previous[0]=s.original().position();
                    if(ticks[0]%10==0){returning(s);}
                    s.test().assertTrue(count(s.original(),Items.COBBLESTONE)+count(s.rack().getInventory(),Items.COBBLESTONE)==17
                        && s.pick().getDamageValue()==1 && receipt(s).getInt("cuts")==1 && receipt(s).getInt("lifetimeCuts")==1,
                        "The resumed no-cut return must conserve actual paid inventory and tool wear");
                    if(receipt(s).getString("phase").equals("settled")){
                        s.test().assertTrue(receipt(s).getInt("returnedBy")==id(s.original()) && count(s.original(),Items.COBBLESTONE)==0
                            && count(s.rack().getInventory(),Items.COBBLESTONE)==17 && !carrying(s.original()) && walked[0]>35
                            && s.original().getCitizenData().getEntity().orElseThrow()==s.original(),
                            "Only the same original carrier's actual walk and Hall deposit may settle the paid return");
                        audit.finish();done=true;
                        com.mojang.logging.LogUtils.getLogger().info("[PROSPECT ACTIVITY] PASS actual paid return original={} ticks={} walked={} cuts=1 wear=1 deposited=1 withdrawnDemand=true",id(s.original()),ticks[0],walked[0]);
                        s.test().succeed();return;
                    }
                    s.test().assertTrue(++ticks[0]<2500,"The reactivated original paid carrier must finish its actual Hall return: "+receipt(s));
                }catch(Throwable failure){done=true;throw problem(failure);}
                finally{if(done){cleanup(s);}}
            });
        }catch(Throwable failure){cleanup(s);throw problem(failure);}
    }

    private static AbstractEntityCitizen adult(Colony colony,ServerLevel level,BlockPos at){
        var person=colony.getCitizenManager().createAndRegisterCivilianData();colony.getCitizenManager().spawnOrCreateCivilian(person,level,List.of(at),true);
        var actor=person.getEntity().orElseThrow();clear(person.getInventory());person.setSaturation(20);
        actor.setPos(Vec3.atBottomCenterOf(at));actor.setOnGround(true);actor.setNoAi(true);actor.setPersistenceRequired();
        ((EntityCitizen)actor).getCitizenAI().setTickRate(0);return actor;
    }
    private static int id(AbstractEntityCitizen actor){return actor.getCitizenData().getId();}
    private static boolean active(Scene s,AbstractEntityCitizen actor){return s.level().isPositionEntityTicking(actor.blockPosition());}
    private static boolean carrying(AbstractEntityCitizen actor){return actor.getPersistentData().contains(CARGO);}
    private static CompoundTag receipt(Scene s){return s.rack().getPersistentData().getCompound(RECEIPT);}
    private static boolean demand(Scene s)throws Exception{return (boolean)method("HutRecipeProcurement","prospectingDemandCurrent",IColony.class,ServerLevel.class,IBuilding.class,TileEntityRack.class).invoke(null,s.colony(),s.level(),s.hall(),s.rack());}
    private static String prospect(Scene s,AbstractEntityCitizen actor)throws Exception{return (String)method("FoundingProspecting","review",IColony.class,ServerLevel.class,IBuilding.class,TileEntityRack.class,AbstractEntityCitizen.class).invoke(null,s.colony(),s.level(),s.hall(),s.rack(),actor);}
    private static String returning(Scene s)throws Exception{return (String)method("FoundingProspecting","returnIfNeeded",IColony.class,ServerLevel.class,IBuilding.class,TileEntityRack.class,AbstractEntityCitizen.class).invoke(null,s.colony(),s.level(),s.hall(),s.rack(),s.helper());}
    private static String supply(Scene s)throws Exception{
        for(var key:List.of("colonyautopilot:next_forage","colonyautopilot:next_specialist_tools","colonyautopilot:next_paid_field")){
            s.rack().getPersistentData().putLong(key,s.level().getGameTime()+80);
        }
        return (String)method("HutRecipeProcurement","supplyFirstBuilder",IColony.class,ServerLevel.class).invoke(null,s.colony(),s.level());
    }
    private static int count(AbstractEntityCitizen actor,Item item){return count(actor.getCitizenData().getInventory(),item);}
    private static int count(IItemHandler bag,Item item){int count=0;for(int slot=0;slot<bag.getSlots();slot++){if(bag.getStackInSlot(slot).is(item)){count+=bag.getStackInSlot(slot).getCount();}}return count;}
    private static void clear(IItemHandlerModifiable bag){for(int slot=0;slot<bag.getSlots();slot++){bag.setStackInSlot(slot,ItemStack.EMPTY);}}
    private static void setting(GameTestHelper test,IColony colony,String key,String value){test.assertTrue(ColonySettings.set(colony,ColonySettings.key(key),value,"GameTest",false)==null,"Invalid activity fixture setting "+key);}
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
