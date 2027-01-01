// GPL-3.0. Finite paid native dispatch controls; not an unattended colony acceptance.
package fixture;

import com.backwards.colonyautopilot.ColonySettings;
import com.google.common.reflect.TypeToken;
import com.ldtteam.structurize.storage.StructurePacks;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.requestsystem.requestable.Tool;
import com.minecolonies.api.colony.workorders.WorkOrderType;
import com.minecolonies.api.entity.citizen.AbstractEntityCitizen;
import com.minecolonies.api.equipment.ModEquipmentTypes;
import com.minecolonies.core.colony.Colony;
import com.minecolonies.core.colony.buildings.modules.BuildingModules;
import com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingBuilder;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingTownHall;
import com.minecolonies.core.colony.workorders.WorkOrderBuilding;
import com.minecolonies.core.entity.citizen.EntityCitizen;
import com.minecolonies.core.tileentities.TileEntityRack;
import com.mojang.authlib.GameProfile;
import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestInfo;
import net.minecraft.gametest.framework.GameTestListener;
import net.minecraft.gametest.framework.GameTestRunner;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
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
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

@GameTestHolder("colonyautopilot_turn_fairness")
@PrefixGameTestTemplate(false)
public final class FoundingTurnFairnessGameTest {
    private static final String PARCEL="colonyautopilot:first_builder_parcel";
    private static final String FORAGE="colonyautopilot:next_forage";
    private static final String TOOLS="colonyautopilot:next_specialist_tools";
    private static final String TURN="colonyautopilot:founding_supplies_turn";
    private record Scene(GameTestHelper test,ServerLevel level,Colony colony,FakePlayer owner,IBuilding hall,
        BuildingBuilder builder,TileEntityRack rack,TileEntityRack destination,ICitizenData builderWorker,
        AbstractEntityCitizen first,AbstractEntityCitizen second,WorkOrderBuilding order,Runnable close){}
    @FunctionalInterface private interface Check { void run(Scene scene)throws Exception; }

    @GameTest(template="colony",batch="turn_fairness_paid_lanes",timeoutTicks=600)
    public static void dueConstructionPickupLeavesTheVeryNextFoodReviewAvailable(GameTestHelper test){
        start(test,scene->{
            due(scene);constructionPickup(scene,"A due supplies-first review with two fed eligible adults");
            test.assertTrue(scene.rack().getPersistentData().getLong(FORAGE)==0,
                "Taking the construction turn must not postpone or fabricate a food cooldown");
            long now=scene.level().getGameTime();
            var response=supply(scene);
            test.assertTrue(scene.rack().getPersistentData().getLong(FORAGE)==now+80
                && count(scene.rack().getInventory(),Items.WHEAT)==15
                && count(scene.rack().getInventory(),Items.BREAD)==1
                && count(scene.first().getCitizenData().getInventory(),Items.DIRT)==1,
                "The immediately following food review must pay three real wheat for one loaf while preserving the existing construction parcel: "+response);
            test.assertTrue(scene.first().getPersistentData().getCompound(PARCEL).getInt("order")==scene.order().getID()
                && scene.builder().getWorkOrder()==scene.order() && scene.order().getClaimedBy().equals(scene.builder().getID()),
                "The food turn must preserve the exact native work order, claim and paid parcel");
        });
    }

    @GameTest(template="colony",batch="turn_fairness_urgent_food",timeoutTicks=600)
    public static void anEligibleHungryFounderEatsBeforeIndependentConstruction(GameTestHelper test){
        start(test,scene->{
            scene.first().getCitizenData().setSaturation(5);
            scene.first().getCitizenData().getInventory().setStackInSlot(0,new ItemStack(Items.BREAD));
            due(scene);var response=supply(scene);
            test.assertTrue(scene.first().getCitizenData().getSaturation()>5
                && count(scene.first().getCitizenData().getInventory(),Items.BREAD)==0
                && count(scene.rack().getInventory(),Items.DIRT)==1
                && count(scene.rack().getInventory(),Items.WHEAT)==18
                && !scene.second().getPersistentData().contains(PARCEL),
                "A real urgent meal must consume its declared loaf before the other eligible helper starts construction: "+response);
        });
    }

    @GameTest(template="colony",batch="turn_fairness_tool_only",timeoutTicks=600)
    public static void anEmptyMaterialBillStillGivesItsBlockingNativeToolARealSupplyTurn(GameTestHelper test){
        start(test,scene->{
            scene.builder().getModule(BuildingModules.BUILDING_RESOURCES).resetNeededResources();
            scene.builderWorker().setPaused(false);
            var token=scene.builder().createRequest(scene.builderWorker(),new Tool(ModEquipmentTypes.axe.get(),0,1),false);
            var request=scene.colony().getRequestManager().getRequestForToken(token);
            test.assertTrue(scene.builder().getBuildingLevel()==0 && scene.builder().getNeededResources().isEmpty()
                && scene.builder().getOpenRequestsOfType(scene.builderWorker().getId(),TypeToken.of(Tool.class))
                    .stream().anyMatch(open->open==request)
                && (boolean)method("ToolIncidents","blocking",ICitizenData.class,com.minecolonies.api.colony.requestsystem.request.IRequest.class)
                    .invoke(null,scene.builderWorker(),request),
                "The unbuilt Builder must really own a blocking synchronous axe request despite its empty material bill");
            scene.rack().getInventory().setStackInSlot(2,new ItemStack(Items.JUNGLE_PLANKS,3));
            scene.rack().getInventory().setStackInSlot(3,new ItemStack(Items.COBBLESTONE,11));
            due(scene);var response=supply(scene);
            test.assertTrue(count(scene.rack().getInventory(),Items.JUNGLE_PLANKS)==1
                && count(scene.rack().getInventory(),Items.STICK)==4
                && count(scene.rack().getInventory(),Items.COBBLESTONE)==11
                && count(scene.rack().getInventory(),Items.WHEAT)==18
                && count(scene.rack().getInventory(),Items.BREAD)==0
                && count(scene.rack().getInventory(),Items.DIRT)==1,
                "The live tool-only bill must pay the registered stick prerequisite before optional food preparation: "+response);
            test.assertTrue(scene.colony().getRequestManager().getRequestForToken(token)==request
                && scene.builder().getWorkOrder()==scene.order() && scene.order().getClaimedBy().equals(scene.builder().getID()),
                "The tool-priority craft must retain the exact native request and original claimed work order");
        });
    }

    @GameTest(template="colony",batch="turn_fairness_protected_hunger",timeoutTicks=600)
    public static void aFoodIneligibleProtectedCitizenCannotReserveEveryConstructionTurn(GameTestHelper test){
        start(test,scene->{
            var held=helper(scene.test(),scene.colony(),scene.level(),scene.hall().getID().north(2));
            held.getCitizenData().setSaturation(5);
            setting(scene.test(),scene.colony(),"workforce.enabled","true");
            var saved=method("WorkforceAssignments","get",ServerLevel.class).invoke(null,scene.level());
            method("WorkforceAssignments","protect",int.class,UUID.class,boolean.class)
                .invoke(saved,scene.colony().getID(),held.getCitizenData().getUUID(),true);
            test.assertTrue((boolean)method("WorkforceDirector","protectedEmployment",IColony.class,ICitizenData.class)
                .invoke(null,scene.colony(),held.getCitizenData()),"The excluded hungry citizen must actually have native workforce protection");
            due(scene);constructionPickup(scene,"A protected citizen excluded from founding food work");
            test.assertTrue(held.getCitizenData().getSaturation()==5 && held.getCitizenData().getJob()==null
                && !held.getPersistentData().contains(PARCEL),"The competing construction task must preserve the protected citizen");
        });
    }

    @GameTest(template="colony",batch="turn_fairness_live_authority",timeoutTicks=600)
    public static void manualSatisfiedWithdrawnAndProtectedOrdersLeavePaidFoodAvailable(GameTestHelper test){
        start(test,scene->{
            var mode=scene.builder().getSetting(BuildingBuilder.MODE);mode.trigger();
            test.assertTrue(scene.builder().getManualMode(),"The native Builder must really be in manual order mode");
            foodInstead(scene,1,"manual native Builder");mode.trigger();
            scene.builder().getModule(BuildingModules.BUILDING_RESOURCES).resetNeededResources();
            foodInstead(scene,2,"live first-level order with no unpaid bill or blocking tool");
            scene.builder().getModule(BuildingModules.BUILDING_RESOURCES).addNeededResource(new ItemStack(Items.DIRT),1);
            scene.order().setClaimedBy(BlockPos.ZERO);
            foodInstead(scene,3,"withdrawn original native claim");
            scene.order().setClaimedBy(scene.builder().getID());scene.builder().setWorkOrder(scene.order());
            test.assertTrue((boolean)method("DashboardSiteSettings","setBuilding",IColony.class,BlockPos.class,ResourceLocation.class,boolean.class)
                .invoke(null,scene.colony(),scene.builder().getID(),ResourceLocation.parse("minecolonies:blockhutbuilder"),true),
                "The native Builder protection must be recorded");
            foodInstead(scene,4,"protected native Builder");
            method("DashboardSiteSettings","setBuilding",IColony.class,BlockPos.class,ResourceLocation.class,boolean.class)
                .invoke(null,scene.colony(),scene.builder().getID(),ResourceLocation.parse("minecolonies:blockhutbuilder"),false);
            // Both food-preparing citizens can still perform their stationary
            // paid craft, but their actual health excludes them from hauling.
            scene.first().setHealth(scene.first().getMaxHealth()/2);
            scene.second().setHealth(scene.second().getMaxHealth()/2);
            foodInstead(scene,5,"no currently eligible construction carrier");
            test.assertTrue(scene.builder().getWorkOrder()==scene.order() && scene.order().getClaimedBy().equals(scene.builder().getID()),
                "Negative priority checks must preserve the restored native work order");
        });
    }

    @GameTest(template="colony",batch="turn_fairness_same_builder",timeoutTicks=600)
    public static void aLaterBuildersBillCannotReserveTheEarlierBuildersTurn(GameTestHelper test){
        start(test,scene->{
            var later=(BuildingBuilder)NativeStrategicGovernorGameTests.hut(test,scene.colony(),ModBlocks.blockHutBuilder,
                scene.hall().getID().east(16),"fundamentals/builder",0);
            NativeStrategicGovernorGameTests.staff(test,scene.colony(),later,later.getModule(WorkerBuildingModule.class),later.getID().south(2));
            var worker=later.getAllAssignedCitizen().iterator().next();worker.setPaused(true);
            worker.getEntity().orElseThrow().setNoAi(true);clear(worker.getInventory());
            var order=WorkOrderBuilding.create(WorkOrderType.BUILD,later);scene.colony().getWorkManager().addWorkOrder(order,true);
            order.setClaimedBy(later.getID());later.setWorkOrder(order);
            var bill=later.getModule(BuildingModules.BUILDING_RESOURCES);bill.resetNeededResources();bill.addNeededResource(new ItemStack(Items.DIRT),1);
            var rack=(TileEntityRack)scene.level().getBlockEntity(later.getID());clear(rack.getInventory());
            test.assertTrue(scene.builder().getID().compareTo(later.getID())<0 && later.getWorkOrder()==order,
                "The second unpaid native Builder must sort after the existing first order");
            var mode=scene.builder().getSetting(BuildingBuilder.MODE);mode.trigger();
            test.assertTrue(scene.builder().getManualMode(),"The earlier native order must actually be manual");
            foodInstead(scene,1,"a later automatic bill while the dispatcher selects an earlier manual Builder");
            mode.trigger();
            // This second declared item is already at the first destination;
            // the original Hall dirt remains available for the later bill.
            scene.destination().getInventory().setStackInSlot(0,new ItemStack(Items.DIRT));
            foodInstead(scene,2,"a later unpaid bill while the selected earlier Builder is already supplied");
            test.assertTrue(count(scene.destination().getInventory(),Items.DIRT)==1 && count(rack.getInventory(),Items.DIRT)==0,
                "Neither false-priority control may move stock between the two native destinations");
            scene.colony().getWorkManager().removeWorkOrder(scene.order());scene.builder().setWorkOrder(null);
            due(scene);var response=supply(scene);
            var parcel=scene.first().getPersistentData().getCompound(PARCEL);
            test.assertTrue(parcel.getInt("order")==order.getID() && parcel.getLong("destination")==later.getID().asLong()
                && count(scene.first().getCitizenData().getInventory(),Items.DIRT)==1
                && count(scene.rack().getInventory(),Items.DIRT)==0
                && count(scene.rack().getInventory(),Items.WHEAT)==12 && count(scene.rack().getInventory(),Items.BREAD)==2,
                "Once it is the selected current order, the later Builder must receive its own real paid pickup: "+response);
        });
    }

    @GameTest(template="colony",batch="turn_fairness_emergency",timeoutTicks=600)
    public static void confirmedMedicalEmergencyRetainsAuthorityOverBothFoundingLanes(GameTestHelper test){
        start(test,scene->{
            setting(test,scene.colony(),"planning.emergencyManagement","true");
            setting(test,scene.colony(),"planning.emergencyConfirmTicks","100");
            var patient=new CompoundTag();var disease=new CompoundTag();
            disease.putString("disease_id","minecolonies:influenza");patient.put("disease",disease);
            for(var actor:List.of(scene.first(),scene.second())){
                actor.getCitizenData().getCitizenDiseaseHandler().read(patient.copy());
                test.assertTrue(actor.getCitizenData().getCitizenDiseaseHandler().isSick(),"The native disease handler must load each declared patient");
            }
            var emergency=Class.forName("com.backwards.colonyautopilot.EmergencyDirector");
            var ctor=emergency.getDeclaredConstructor(Class.forName("com.backwards.colonyautopilot.ColonyEconomy"),
                Class.forName("com.backwards.colonyautopilot.PublicWorks"));ctor.setAccessible(true);
            var director=ctor.newInstance(null,null);long now=scene.level().getGameTime();
            method("EmergencyDirector","review",IColony.class,long.class).invoke(director,scene.colony(),now-100);
            method("EmergencyDirector","review",IColony.class,long.class).invoke(director,scene.colony(),now);
            var kind=Class.forName("com.backwards.colonyautopilot.EmergencyDirector$Kind");
            @SuppressWarnings({"rawtypes","unchecked"}) var medical=Enum.valueOf((Class)kind,"MEDICAL");
            test.assertTrue((boolean)method("EmergencyDirector","active",IColony.class,kind).invoke(null,scene.colony(),medical),
                "The actual repeated native disease observation must confirm the medical emergency");
            due(scene);var response=supply(scene);
            test.assertTrue(count(scene.rack().getInventory(),Items.DIRT)==1 && count(scene.rack().getInventory(),Items.WHEAT)==18
                && count(scene.rack().getInventory(),Items.BREAD)==0 && !scene.first().getPersistentData().contains(PARCEL)
                && !scene.second().getPersistentData().contains(PARCEL),
                "A medical emergency must keep founding construction and food work from borrowing its citizens: "+response);
        });
    }

    private static void constructionPickup(Scene s,String reason)throws Exception {
        var response=supply(s);
        s.test().assertTrue(count(s.rack().getInventory(),Items.DIRT)==0
            && count(s.first().getCitizenData().getInventory(),Items.DIRT)==1
            && count(s.destination().getInventory(),Items.DIRT)==0
            && count(s.rack().getInventory(),Items.WHEAT)==18 && count(s.rack().getInventory(),Items.BREAD)==0,
            reason+" must pick up the one real construction item before ordinary food crafting: "+response);
        var parcel=s.first().getPersistentData().getCompound(PARCEL);
        s.test().assertTrue(parcel.getInt("order")==s.order().getID() && parcel.getLong("destination")==s.builder().getID().asLong(),
            "The paid pickup must retain its original native order and destination");
    }

    private static void foodInstead(Scene s,int loaves,String reason)throws Exception {
        due(s);var response=supply(s);
        s.test().assertTrue(count(s.rack().getInventory(),Items.BREAD)==loaves
            && count(s.rack().getInventory(),Items.WHEAT)==18-3*loaves
            && count(s.rack().getInventory(),Items.DIRT)==1
            && !s.first().getPersistentData().contains(PARCEL) && !s.second().getPersistentData().contains(PARCEL),
            reason+" must leave the due real food craft available without touching construction stock: "+response);
    }

    private static void due(Scene s){
        // Independent finite dispatcher inputs. Only the positive two-call
        // control tests cadence; it does not reset these markers between calls.
        var state=s.rack().getPersistentData();state.putBoolean(TURN,false);
        state.putLong(FORAGE,0);state.putLong(TOOLS,0);s.rack().setChanged();
    }
    private static String supply(Scene s)throws Exception {
        return (String)method("HutRecipeProcurement","supplyFirstBuilder",IColony.class,ServerLevel.class).invoke(null,s.colony(),s.level());
    }

    private static void start(GameTestHelper test,Check check){
        if(StructurePacks.getStructurePack("Caledonia")==null){test.runAfterDelay(5,()->start(test,check));return;}
        var level=test.getLevel();var at=test.absolutePos(new BlockPos(5,5,5));
        var owner=FakePlayerFactory.get(level,new GameProfile(UUID.randomUUID(),"TurnFairness"));
        owner.setPos(Vec3.atBottomCenterOf(at));owner.setInvulnerable(true);level.addNewPlayer(owner);
        var colony=(Colony)IColonyManager.getInstance().createColony(level,at,owner,"Finite paid dispatch","Caledonia");
        test.assertTrue(colony!=null,"The finite native dispatcher colony must register");
        var tickets=new ArrayList<ChunkPos>();var closed=new AtomicBoolean();
        Consumer<Boolean> cleanup=release->{
            if(!closed.compareAndSet(false,true)){return;}
            try{IColonyManager.getInstance().deleteColonyByWorld(colony.getID(),false,level);}
            finally{owner.discard();if(release){tickets.forEach(chunk->level.setChunkForced(chunk.x,chunk.z,false));}}
        };
        Runnable close=()->cleanup.accept(true);
        test.testInfo.addListener(new GameTestListener(){
            @Override public void testStructureLoaded(GameTestInfo info){}
            @Override public void testPassed(GameTestInfo info,GameTestRunner runner){cleanup.accept(false);}
            @Override public void testFailed(GameTestInfo info,GameTestRunner runner){cleanup.accept(false);}
            @Override public void testAddedForRerun(GameTestInfo before,GameTestInfo after,GameTestRunner runner){cleanup.accept(false);}
        });
        try{
            NativeCoordinatedSiteGameTests.prepareGround(test,colony,at);
            for(int x=(at.getX()-32)>>4;x<=(at.getX()+32)>>4;x++)for(int z=(at.getZ()-32)>>4;z<=(at.getZ()+32)>>4;z++){
                if(level.setChunkForced(x,z,true)){tickets.add(new ChunkPos(x,z));}
            }
            for(var block:BlockPos.betweenClosed(at.offset(-24,0,-24),at.offset(24,4,24))){level.setBlockAndUpdate(block,Blocks.AIR.defaultBlockState());}
            for(var entry:Map.of("growth.enabled","false","production.enabled","false","autoupgrade.enabled","false",
                "providence.enabled","false","planning.realisticProgression","true","planning.hutProcurement","true",
                "strategy.mode","auto","strategy.allowSpending","true").entrySet()){
                setting(test,colony,entry.getKey(),entry.getValue());
            }
            var arrivals=colony.getSettings().getSetting(BuildingTownHall.MOVE_IN);if(arrivals.getValue()){arrivals.trigger();}
            test.runAfterDelay(160,()->{
                try{
                    level.setDayTime(6000);
                    var hall=NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutTownHall,at,"fundamentals/townhall",0);
                    var builder=(BuildingBuilder)NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutBuilder,at.east(8),"fundamentals/builder",0);
                    NativeStrategicGovernorGameTests.staff(test,colony,builder,builder.getModule(WorkerBuildingModule.class),builder.getID().south(2));
                    var worker=builder.getAllAssignedCitizen().iterator().next();worker.setPaused(true);worker.setSaturation(20);
                    worker.getEntity().orElseThrow().setNoAi(true);clear(worker.getInventory());
                    var order=WorkOrderBuilding.create(WorkOrderType.BUILD,builder);colony.getWorkManager().addWorkOrder(order,true);
                    order.setClaimedBy(builder.getID());builder.setWorkOrder(order);
                    var bill=builder.getModule(BuildingModules.BUILDING_RESOURCES);bill.resetNeededResources();bill.addNeededResource(new ItemStack(Items.DIRT),1);
                    var rack=(TileEntityRack)level.getBlockEntity(at);var destination=(TileEntityRack)level.getBlockEntity(builder.getID());
                    clear(rack.getInventory());clear(destination.getInventory());
                    rack.getInventory().setStackInSlot(0,new ItemStack(Items.DIRT));
                    rack.getInventory().setStackInSlot(1,new ItemStack(Items.WHEAT,18));
                    var table=at.east();level.setBlockAndUpdate(table,Blocks.CRAFTING_TABLE.defaultBlockState());
                    rack.getPersistentData().putLong("colonyautopilot:founding_table",table.asLong());rack.setChanged();
                    var first=helper(test,colony,level,at.north());var second=helper(test,colony,level,at.north().east());
                    var scene=new Scene(test,level,colony,owner,hall,builder,rack,destination,worker,first,second,order,close);
                    setting(test,colony,"growth.enabled","true");check.run(scene);
                    LogUtils.getLogger().info("TURN FAIRNESS PASS nativeOrder={} hallDirt={} hallWheat={} hallBread={} firstParcel={} secondParcel={}",
                        order.getID(),count(rack.getInventory(),Items.DIRT),count(rack.getInventory(),Items.WHEAT),count(rack.getInventory(),Items.BREAD),
                        first.getPersistentData().contains(PARCEL),second.getPersistentData().contains(PARCEL));
                    close.run();test.succeed();
                }catch(Throwable failure){close.run();throw problem(failure);}
            });
        }catch(Throwable failure){close.run();throw problem(failure);}
    }

    private static AbstractEntityCitizen helper(GameTestHelper test,Colony colony,ServerLevel level,BlockPos at){
        var citizen=colony.getCitizenManager().createAndRegisterCivilianData();
        colony.getCitizenManager().spawnOrCreateCivilian(citizen,level,List.of(at),true);
        test.assertTrue(citizen.getEntity().isPresent(),"The declared loaded window must permit a real native helper");
        var actor=citizen.getEntity().orElseThrow();actor.setPersistenceRequired();citizen.setSaturation(20);
        actor.setPos(Vec3.atBottomCenterOf(at));actor.setOnGround(true);clear(citizen.getInventory());
        ((EntityCitizen)actor).getCitizenAI().setTickRate(0);return actor;
    }
    private static int count(IItemHandler inventory,Item item){int count=0;for(int slot=0;slot<inventory.getSlots();slot++){
        var stack=inventory.getStackInSlot(slot);if(stack.is(item)){count+=stack.getCount();}}return count;}
    private static void clear(IItemHandlerModifiable inventory){for(int slot=0;slot<inventory.getSlots();slot++){inventory.setStackInSlot(slot,ItemStack.EMPTY);}}
    private static Method method(String owner,String name,Class<?>...parameters)throws Exception {
        var method=Class.forName("com.backwards.colonyautopilot."+owner).getDeclaredMethod(name,parameters);method.setAccessible(true);return method;
    }
    private static void setting(GameTestHelper test,IColony colony,String key,String value){test.assertTrue(
        ColonySettings.set(colony,ColonySettings.key(key),value,"GameTest",false)==null,"Invalid finite dispatch setting: "+key);}
    private static RuntimeException problem(Throwable failure){Throwable cause=failure;
        while(cause.getCause()!=null && cause.getCause()!=cause){cause=cause.getCause();}
        LogUtils.getLogger().error("TURN FAIRNESS fixture failure: {}",cause.toString(),failure);
        return new IllegalStateException("Native turn-fairness control failed: "+cause,failure);
    }
}
