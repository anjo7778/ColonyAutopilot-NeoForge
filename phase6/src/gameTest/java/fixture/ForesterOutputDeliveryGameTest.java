// GPL-3.0. Finite native Forester recipe and original request-graph ownership.
package fixture;

import com.backwards.colonyautopilot.ColonySettings;
import com.ldtteam.structurize.storage.StructurePacks;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.requestsystem.request.RequestState;
import com.minecolonies.api.colony.requestsystem.requestable.Stack;
import com.minecolonies.api.colony.requestsystem.requestable.crafting.PublicCrafting;
import com.minecolonies.api.colony.requestsystem.requestable.deliveryman.Delivery;
import com.minecolonies.api.colony.requestsystem.token.IToken;
import com.minecolonies.api.entity.citizen.AbstractEntityCitizen;
import com.minecolonies.core.colony.Colony;
import com.minecolonies.core.colony.buildings.modules.BuildingModules;
import com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingBuilder;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingLumberjack;
import com.minecolonies.core.colony.jobs.JobLumberjack;
import com.minecolonies.core.tileentities.TileEntityRack;
import com.mojang.authlib.GameProfile;
import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.tick.EntityTickEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.IItemHandlerModifiable;

import java.util.List;
import java.util.Set;
import java.util.UUID;

@GameTestHolder(ForesterOutputDeliveryGameTest.NAMESPACE)
@PrefixGameTestTemplate(false)
@EventBusSubscriber(modid="colonyautopilot_gametest")
public final class ForesterOutputDeliveryGameTest {
    public static final String NAMESPACE="colonyautopilot_forester_delivery";
    enum Scenario { DELIVER, GENERIC_PICKUP, FULL_RECEIVER, HISTORICAL, CANCELLED, OWN_BUILDER, COURIER_HANDOFF, SPLIT_CAPACITY, HISTORICAL_ROUND_TRIP, HISTORICAL_COMPETING, HISTORICAL_RESTART, HISTORICAL_MANUAL,
        CAPACITY_EXPORT, CAPACITY_FULL_HALL, CAPACITY_PARTIAL_HALL, CAPACITY_NO_SURPLUS, CAPACITY_DELIVERY_CLAIM, CAPACITY_PICKUP_ESTIMATE, CAPACITY_PICKUP_GENERIC, CAPACITY_COURIER_TAKEOVER, CAPACITY_LOST_HALL, CAPACITY_OBSERVATION_BOUND,
        CAPACITY_BOTH_ENDS, CAPACITY_RECEIVER_FULL_HALL, CAPACITY_RECEIVER_BILL, CAPACITY_RECEIVER_CLAIM, CAPACITY_RECEIVER_PICKUP_ESTIMATE,
        CAPACITY_RECEIVER_LOST_HALL, CAPACITY_RECEIVER_COURIER_TAKEOVER, CAPACITY_RECEIVER_NO_RECEIPT }
    static final Set<UUID> HELD=new java.util.HashSet<>();
    @SubscribeEvent
    public static void holdControlledActors(EntityTickEvent.Pre event){
        if((java.util.Arrays.asList(System.getProperty("neoforge.enabledGameTestNamespaces","").split(",")).contains(NAMESPACE)
            || java.util.Arrays.asList(System.getProperty("neoforge.enabledGameTestNamespaces","").split(",")).contains(ForesterCapacityGameTest.NAMESPACE)
            || ForesterReturnRestartGameTest.NAMESPACE.equals(System.getProperty("neoforge.enabledGameTestNamespaces"))) && HELD.contains(event.getEntity().getUUID())){event.setCanceled(true);}
    }
    @GameTest(template="colony",batch="forester_output_reservation",timeoutTicks=10000)
    public static void promisedNativeForesterOutputIsNeverReclassifiedAsUnownedRawCargo(GameTestHelper test)throws Exception{
        start(test,Scenario.DELIVER);
    }
    @GameTest(template="colony",batch="forester_generic_output_reservation",timeoutTicks=10000)
    public static void genericRawPickupCannotStealARecordedNativeOutputPromise(GameTestHelper test)throws Exception{start(test,Scenario.GENERIC_PICKUP);}
    @GameTest(template="colony",batch="forester_full_output_reservation",timeoutTicks=10000)
    public static void fullActualReceivingRackKeepsTheNativeOutputAtItsSource(GameTestHelper test)throws Exception{start(test,Scenario.FULL_RECEIVER);}
    @GameTest(template="colony",batch="forester_historical_output",timeoutTicks=10000)
    public static void unreceiptedDestinationStockCannotAcknowledgeAnOlderNativeDelivery(GameTestHelper test)throws Exception{start(test,Scenario.HISTORICAL);}
    @GameTest(template="colony",batch="forester_cancelled_output",timeoutTicks=10000)
    public static void cancelledOriginalRequestReturnsItsActualParcelWithoutCompletingAnotherRequest(GameTestHelper test)throws Exception{start(test,Scenario.CANCELLED);}
    @GameTest(template="colony",batch="forester_own_builder_receipt",timeoutTicks=12000)
    public static void allAssignedBuilderKeepsTheNativeReceiptWhileFetchingItsOwnRequestedOutput(GameTestHelper test)throws Exception{start(test,Scenario.OWN_BUILDER);}
    @GameTest(template="colony",batch="forester_courier_handoff",timeoutTicks=16000)
    public static void nativeCourierReassignmentGetsItsPromisedSourceStockBackAndFinishesTheSameChild(GameTestHelper test)throws Exception{start(test,Scenario.COURIER_HANDOFF);}
    @GameTest(template="colony",batch="forester_atomic_capacity",timeoutTicks=12000)
    public static void splitTwoPlusThreeParcelWaitsForFullArrivalCapacityAndInsertsAllFiveTogether(GameTestHelper test)throws Exception{start(test,Scenario.SPLIT_CAPACITY);}
    @GameTest(template="colony",batch="forester_historical_round_trip",timeoutTicks=12000)
    public static void oldSourceEmptyDestinationFiveMakesAnObservedPaidRoundTripBeforeItsOriginalChildCompletes(GameTestHelper test)throws Exception{start(test,Scenario.HISTORICAL_ROUND_TRIP);}
    @GameTest(template="colony",batch="forester_historical_competitor",timeoutTicks=12000)
    public static void aCompetingManualDeliveryReservationPreventsHistoricalStockBorrowing(GameTestHelper test)throws Exception{start(test,Scenario.HISTORICAL_COMPETING);}
    @GameTest(template="colony",batch="forester_historical_manual",timeoutTicks=12000)
    public static void manuallyControlledBuilderKeepsItsPaidStockAndOriginalRequest(GameTestHelper test)throws Exception{start(test,Scenario.HISTORICAL_MANUAL);}
    static void prepareReturnRestart(GameTestHelper test)throws Exception{start(test,Scenario.HISTORICAL_RESTART);}
    private static boolean own(Scenario scenario){return scenario==Scenario.OWN_BUILDER || historical(scenario);}
    private static boolean historical(Scenario scenario){return scenario==Scenario.HISTORICAL_ROUND_TRIP || scenario==Scenario.HISTORICAL_COMPETING || scenario==Scenario.HISTORICAL_RESTART || scenario==Scenario.HISTORICAL_MANUAL || ForesterCapacityGameTest.capacity(scenario);}
    static void start(GameTestHelper test,Scenario scenario)throws Exception{
        var level=test.getLevel();var at=test.absolutePos(new BlockPos(22000+scenario.ordinal()*256,80,40));
        for(int x=(at.getX()-48)>>4;x<=(at.getX()+48)>>4;x++){
            for(int z=(at.getZ()-48)>>4;z<=(at.getZ()+48)>>4;z++){level.getChunk(x,z);level.setChunkForced(x,z,true);}
        }
        if(StructurePacks.getStructurePack("Caledonia")==null || !level.isPositionEntityTicking(at)){
            test.runAfterDelay(10,()->{try{start(test,scenario);}catch(Exception e){throw new IllegalStateException(e);}});return;
        }
        var owner=FakePlayerFactory.get(level,new GameProfile(scenario==Scenario.HISTORICAL_RESTART?ForesterReturnRestartGameTest.OWNER:UUID.randomUUID(),"ForesterReceipt"));
        owner.setPos(Vec3.atBottomCenterOf(at));owner.setInvulnerable(true);level.addNewPlayer(owner);
        var colony=(Colony)IColonyManager.getInstance().createColony(level,at,owner,"Native Forester receipt","Caledonia");
        NativeCoordinatedSiteGameTests.prepareGround(test,colony,at);
        for(var pos:BlockPos.betweenClosed(at.offset(-28,0,-28),at.offset(28,5,28))){level.setBlockAndUpdate(pos,Blocks.AIR.defaultBlockState());}
        level.setDayTime(6000);
        for(var entry:java.util.Map.of("planning.realisticProgression","true","planning.hutProcurement","true","growth.enabled","false",
            "strategy.mode","auto","strategy.allowSpending","true","providence.enabled","false","workshops.teachRecipes","false").entrySet()){
            test.assertTrue(ColonySettings.set(colony,ColonySettings.key(entry.getKey()),entry.getValue(),"GameTest",false)==null,"Fixture setting "+entry.getKey());
        }
        var hall=NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutTownHall,at.west(14),"fundamentals/townhall",scenario==Scenario.HISTORICAL_RESTART?0:1);
        var moveIn=colony.getSettings().getSetting(com.minecolonies.core.colony.buildings.workerbuildings.BuildingTownHall.MOVE_IN);
        if(moveIn.getValue()){moveIn.trigger();}
        var forester=(BuildingLumberjack)NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutLumberjack,at,"fundamentals/lumberjack",1);
        NativeStrategicGovernorGameTests.staff(test,colony,forester,forester.getModule(BuildingModules.FORESTER_WORK),at.south(2));
        var crafter=forester.getAllAssignedCitizen().iterator().next();crafter.setSaturation(20);
        if(own(scenario)){HELD.add(crafter.getEntity().orElseThrow().getUUID());}
        clear(crafter.getInventory());crafter.getInventory().setStackInSlot(0,new ItemStack(Items.STONE_AXE));
        crafter.getInventory().setStackInSlot(1,new ItemStack(Items.BREAD,16));
        var stock=(TileEntityRack)level.getBlockEntity(at);clear(stock.getInventory());
        var craft=forester.getModule(BuildingModules.FORESTER_CRAFT);craft.checkForWorkerSpecificRecipes();
        test.assertTrue(craft.getFirstRecipe(new ItemStack(Items.STRIPPED_SPRUCE_LOG))!=null,"Use the real native Forester stripping recipe");
        var builder=(BuildingBuilder)NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutBuilder,at.east(16),"fundamentals/builder",1);
        NativeStrategicGovernorGameTests.staff(test,colony,builder,builder.getModule(WorkerBuildingModule.class),builder.getID().south());
        var builderWorker=builder.getAllAssignedCitizen().iterator().next();builderWorker.setSaturation(20);builderWorker.setPaused(!own(scenario));clear(builderWorker.getInventory());
        if(!own(scenario)){HELD.add(builderWorker.getEntity().orElseThrow().getUUID());}
        var destination=(TileEntityRack)level.getBlockEntity(builder.getID());clear(destination.getInventory());
        TileEntityRack capacityReserve=null;
        if(scenario==Scenario.SPLIT_CAPACITY){
            level.setBlockAndUpdate(at.north(20),ModBlocks.blockRack.defaultBlockState());
            capacityReserve=(TileEntityRack)level.getBlockEntity(at.north(20));
            for(int slot=0;slot<destination.getInventory().getSlots();slot++){capacityReserve.getInventory().setStackInSlot(slot,new ItemStack(Items.STONE,64));}
        }
        var home=NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutHome,at.east(24).south(8),"fundamentals/residence",0);
        var order=com.minecolonies.core.colony.workorders.WorkOrderBuilding.create(com.minecolonies.api.colony.workorders.WorkOrderType.BUILD,scenario==Scenario.HISTORICAL_RESTART?hall:home);
        colony.getWorkManager().addWorkOrder(order,true);order.setClaimedBy(builder.getID());builder.setWorkOrder(order);
        if(scenario!=Scenario.HISTORICAL_RESTART){builder.getModule(BuildingModules.BUILDING_RESOURCES).addNeededResource(new ItemStack(Items.STRIPPED_SPRUCE_LOG),5);}
        var person=own(scenario)?builderWorker:colony.getCitizenManager().createAndRegisterCivilianData();
        if(!own(scenario)){colony.getCitizenManager().spawnOrCreateCivilian(person,level,List.of(at.south()),true);}
        person.setSaturation(20);clear(person.getInventory());
        var helper=person.getEntity().orElseThrow();helper.setPos(Vec3.atBottomCenterOf(at.south()));helper.setOnGround(true);helper.setDeltaMovement(Vec3.ZERO);helper.setPersistenceRequired();
        var s=new Scene(test,level,colony,owner,hall,forester,builder,crafter,builderWorker,helper,stock,destination,capacityReserve,null,null,scenario);
        if(ForesterCapacityGameTest.capacity(scenario)){ForesterCapacityGameTest.prepare(s);}
        awaitBuilder(s,0);
    }
    private static void awaitBuilder(Scene s,int ticks){
        try{
            s.level.setDayTime(6000);s.colony.getPackageManager().getCloseSubscribers().add(s.owner);
            var job=(com.minecolonies.core.colony.jobs.JobBuilder)s.builderWorker.getJob();
            boolean ready=!own(s.scenario) || s.helper.tickCount>=240 && job.getWorkerAI()!=null
                && job.getWorkerAI().getState()==com.minecolonies.api.entity.ai.statemachine.states.AIWorkerState.NEEDS_ITEM
                && ((com.minecolonies.core.entity.citizen.EntityCitizen)s.helper).getCitizenAI().getState()==com.minecolonies.api.entity.ai.statemachine.states.CitizenAIState.WORKING;
            s.test.assertTrue(ticks<1600,"Native assigned Builder did not reach a real blocked item state: "+(job.getWorkerAI()==null?null:job.getWorkerAI().getState()));
            if(!ready){s.test.runAfterDelay(10,()->awaitBuilder(s,ticks+10));return;}
            // Hold only the Forester's controlled initialization while the
            // assigned carrier initializes. Then native crafting runs normally.
            HELD.remove(s.crafter.getEntity().orElseThrow().getUUID());
            // All declared paid inputs precede the request and measured route.
            if(s.scenario==Scenario.HISTORICAL_RESTART){
                s.test.assertTrue(s.builder.getNeededResources().values().stream().anyMatch(line->line.getAmount()>0 && line.getItemStack().is(Items.STRIPPED_SPRUCE_LOG)),"The restart must use an actual native Town Hall bill that rebuilds after reload: "+s.builder.getNeededResources().values().stream().map(line->line.getItemStack()+" x"+line.getAmount()).toList());
            }else if(historical(s.scenario)){s.builder.getModule(BuildingModules.BUILDING_RESOURCES).addNeededResource(new ItemStack(Items.STRIPPED_SPRUCE_LOG),5);}
            s.stock.getInventory().setStackInSlot(0,new ItemStack(Items.SPRUCE_LOG,5));
            var unrelated=s.builder.createRequest(s.builderWorker,new Stack(new ItemStack(Items.DIAMOND),1,1),false);
            var existing=s.scenario==Scenario.HISTORICAL_RESTART?s.builder.getOpenRequestsOfType(s.builderWorker.getId(),com.google.common.reflect.TypeToken.of(Stack.class)).stream()
                .filter(request->request.getRequest().matches(new ItemStack(Items.STRIPPED_SPRUCE_LOG))).findFirst().orElse(null):null;
            var root=existing==null?s.builder.createRequest(s.builderWorker,new Stack(new ItemStack(Items.STRIPPED_SPRUCE_LOG,5),5,5),false):existing.getId();
            waitForOutput(new Scene(s.test,s.level,s.colony,s.owner,s.hall,s.forester,s.builder,s.crafter,s.builderWorker,s.helper,s.stock,s.destination,s.capacityReserve,root,unrelated,s.scenario),0);
        }catch(Throwable failure){cleanup(s);throw failure instanceof RuntimeException r?r:new IllegalStateException(failure);}
    }
    private static void waitForOutput(Scene s,int ticks){
        try{
            s.level.setDayTime(6000);s.colony.getPackageManager().getCloseSubscribers().add(s.owner);
            var manager=s.colony.getRequestManager();var root=manager.getRequestForToken(s.root);
            var parent=root==null?null:root.getChildren().stream().map(manager::getRequestForToken)
                .filter(r->r!=null && r.getRequest() instanceof PublicCrafting).findFirst().orElse(null);
            var delivery=parent==null?null:parent.getChildren().stream().map(manager::getRequestForToken)
                .filter(r->r!=null && r.getRequest() instanceof Delivery).findFirst().orElse(null);
            int stored=count(s.stock.getInventory(),Items.STRIPPED_SPRUCE_LOG);
            if(ticks%200==0){LogUtils.getLogger().info("[FORESTER DELIVERY] preparing tick={} root={} parent={} delivery={} source={} worker={} state={}",ticks,root,parent,delivery,stored,count(s.crafter.getInventory(),Items.STRIPPED_SPRUCE_LOG),((JobLumberjack)s.crafter.getJob()).getWorkerAI()==null?null:((JobLumberjack)s.crafter.getJob()).getWorkerAI().getState());}
            s.test.assertTrue(ticks<8000,"Native Forester did not produce and dump paid output: "+root+" parent="+parent+" state="+((JobLumberjack)s.crafter.getJob()).getWorkerAI().getState());
            if(delivery==null || stored!=5){s.test.runAfterDelay(10,()->waitForOutput(s,ticks+10));return;}
            s.test.assertTrue(parent.getState()==RequestState.FOLLOWUP_IN_PROGRESS && delivery.getRequest() instanceof Delivery nativeDelivery
                && nativeDelivery.getStart().equals(s.forester.getLocation()) && nativeDelivery.getTarget().equals(s.builder.getLocation())
                && nativeDelivery.getStack().is(Items.STRIPPED_SPRUCE_LOG) && nativeDelivery.getStack().getCount()==5,
                "The original native five-log Delivery must own the actual output");
            s.test.assertTrue(count(s.stock.getInventory(),Items.SPRUCE_LOG)+count(s.crafter.getInventory(),Items.SPRUCE_LOG)==0
                && count(s.crafter.getInventory(),Items.STRIPPED_SPRUCE_LOG)==0,"Exactly five real logs fund the native crafted output");
            int axeWear=java.util.stream.IntStream.range(0,s.crafter.getInventory().getSlots()).mapToObj(s.crafter.getInventory()::getStackInSlot)
                .filter(stack->stack.is(Items.STONE_AXE)).mapToInt(ItemStack::getDamageValue).sum();
            s.test.assertTrue(axeWear==5,"Native stripping must spend five uses of the one paid axe: "+axeWear);
            if(own(s.scenario)){s.test.assertTrue(s.helper.getCitizenData()==s.builderWorker && s.colony.getCitizenManager().getCitizens().stream().allMatch(c->c.getJob()!=null),"This native receipt must work with every adult assigned");}
            if(historical(s.scenario)){beginHistorical(s,parent.getId(),delivery.getId());return;}
            s.helper.getNavigation().stop();s.helper.setPos(Vec3.atBottomCenterOf(s.forester.getID().south()));s.helper.setOnGround(true);s.helper.setDeltaMovement(Vec3.ZERO);
            HELD.add(s.crafter.getEntity().orElseThrow().getUUID());
            if(s.scenario==Scenario.FULL_RECEIVER){for(int slot=0;slot<s.destination.getInventory().getSlots();slot++){s.destination.getInventory().setStackInSlot(slot,new ItemStack(Items.COBBLESTONE,64));}}
            if(s.scenario==Scenario.HISTORICAL){
                // Deliberately reconstruct the already-swept historical state by
                // moving the five genuinely crafted items. It has no delivery
                // receipt; neither aggregate stock nor this fixture operation
                // is permission to claim that native delivery was observed.
                for(int slot=0;slot<s.stock.getInventory().getSlots();slot++){
                    if(s.stock.getInventory().getStackInSlot(slot).is(Items.STRIPPED_SPRUCE_LOG)){
                        var paid=s.stock.getInventory().extractItem(slot,5,false);
                        s.test.assertTrue(net.neoforged.neoforge.items.ItemHandlerHelper.insertItemStacked(s.destination.getInventory(),paid,false).isEmpty(),"Seed historical state by real physical stock transfer");
                    }
                }
            }
            var call=method("collectSpecialistOutput",IColony.class,ServerLevel.class,AbstractEntityCitizen.class,List.class,Set.class,boolean.class,boolean.class,boolean.class,IBuilding.class);
            var action=(String)call.invoke(null,s.colony,s.level,s.helper,List.of(new ItemStack(Items.STRIPPED_SPRUCE_LOG,5)),Set.of(),false,false,false,s.scenario==Scenario.GENERIC_PICKUP?null:s.builder);
            LogUtils.getLogger().info("[FORESTER DELIVERY] source transaction action={} root={} parent={} delivery={} source={} helper={} rawCargo={} parcel={}",
                action,s.root,parent.getId(),delivery.getId(),count(s.stock.getInventory(),Items.STRIPPED_SPRUCE_LOG),count(s.helper.getCitizenData().getInventory(),Items.STRIPPED_SPRUCE_LOG),
                s.helper.getPersistentData().getString("colonyautopilot:founding_log"),s.helper.getPersistentData().getCompound("colonyautopilot:first_builder_parcel"));
            s.test.assertTrue(!s.helper.getPersistentData().contains("colonyautopilot:founding_log")
                && (s.scenario==Scenario.HISTORICAL || count(s.stock.getInventory(),Items.STRIPPED_SPRUCE_LOG)==5
                    || s.helper.getPersistentData().getCompound("colonyautopilot:first_builder_parcel").contains("nativeDelivery")),
                "Already-promised native output must never become raw cargo with no original Delivery receipt");
            s.test.assertTrue(manager.getRequestForToken(delivery.getId())==delivery && delivery.getState()==RequestState.IN_PROGRESS
                && parent.getState()==RequestState.FOLLOWUP_IN_PROGRESS,"Collection must preserve the same original pending native graph");
            if(s.scenario==Scenario.GENERIC_PICKUP || s.scenario==Scenario.FULL_RECEIVER || s.scenario==Scenario.HISTORICAL){
                s.test.assertTrue(count(s.helper.getCitizenData().getInventory(),Items.STRIPPED_SPRUCE_LOG)==0
                    && count(s.stock.getInventory(),Items.STRIPPED_SPRUCE_LOG)==(s.scenario==Scenario.HISTORICAL?0:5)
                    && count(s.destination.getInventory(),Items.STRIPPED_SPRUCE_LOG)==(s.scenario==Scenario.HISTORICAL?5:0)
                    && !s.helper.getPersistentData().contains("colonyautopilot:first_builder_parcel"),"Denied or unrecorded output cannot acquire a false physical receipt");
                // The actual receipt-review path must also reject historical counts.
                method("acknowledgeDeliveredBill",IColony.class,BuildingBuilder.class).invoke(null,s.colony,s.builder);
                s.test.assertTrue(manager.getRequestForToken(delivery.getId())==delivery && delivery.getState()==RequestState.IN_PROGRESS,"Existing stock must not close an unobserved native Delivery");
                LogUtils.getLogger().info("[FORESTER DELIVERY] PASS {} paid5 preserved original root={} parent={} delivery={}",s.scenario,s.root,parent.getId(),delivery.getId());
                cleanup(s);s.test.succeed();return;
            }
            var receipt=s.helper.getPersistentData().getCompound("colonyautopilot:first_builder_parcel");
            s.test.assertTrue(receipt.getString("nativeDelivery").equals(delivery.getId().getIdentifier().toString())
                && receipt.getString("nativeProduction").equals(parent.getId().getIdentifier().toString())
                && receipt.getLong("nativeSource")==s.forester.getID().asLong() && receipt.getLong("destination")==s.builder.getID().asLong()
                && count(s.stock.getInventory(),Items.STRIPPED_SPRUCE_LOG)==0 && count(s.helper.getCitizenData().getInventory(),Items.STRIPPED_SPRUCE_LOG)==5,
                "The exact original native Delivery must accompany its observed five-item withdrawal");
            if(s.scenario==Scenario.SPLIT_CAPACITY){
                var bag=s.helper.getCitizenData().getInventory();
                int paidSlot=java.util.stream.IntStream.range(0,bag.getSlots()).filter(i->bag.getStackInSlot(i).is(Items.STRIPPED_SPRUCE_LOG)).findFirst().orElseThrow();
                int empty=java.util.stream.IntStream.range(0,bag.getSlots()).filter(i->bag.getStackInSlot(i).isEmpty()).findFirst().orElseThrow();
                var three=bag.extractItem(paidSlot,3,false);bag.setStackInSlot(empty,three);
                s.test.assertTrue(bag.getStackInSlot(paidSlot).getCount()==2 && bag.getStackInSlot(empty).getCount()==3,"Split only the same five actual paid items as 2+3");
            }
            // Copy the actual persistent receipt through normal native entity
            // serialization; no request or inventory is reconstructed here.
            var serialized=new net.minecraft.nbt.CompoundTag();s.helper.save(serialized);
            s.test.assertTrue(serialized.toString().contains(delivery.getId().getIdentifier().toString()),"The exact token must survive native entity saving");
            if(s.scenario==Scenario.CANCELLED){
                manager.updateRequestState(s.root,RequestState.CANCELLED);
                // Keep this original cancellation transaction observable. With
                // the same construction bill still active, the ordinary next
                // planning pass may immediately pay a new parcel from Hall.
                // Protect only that site; leave its original job/order and all
                // cargo untouched while the existing return finishes.
                var site=s.colony.getServerBuildingManager().getBuilding(s.builder.getWorkOrder().getLocation());
                var shield=Class.forName("com.backwards.colonyautopilot.DashboardSiteSettings").getDeclaredMethod("setBuilding",IColony.class,BlockPos.class,net.minecraft.resources.ResourceLocation.class,boolean.class);
                shield.setAccessible(true);
                s.test.assertTrue((boolean)shield.invoke(null,s.colony,site.getID(),net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(site.getBuildingType().getBuildingBlock()),true),"Hold new construction demand at the cancelled request's site while observing its actual Hall return");
            }
            ICitizenData courier=null;
            if(s.scenario==Scenario.COURIER_HANDOFF){
                // A native Courier is commissioned after the founding pickup.
                // This is declared subsystem setup, not autonomous construction.
                var warehouse=NativeStrategicGovernorGameTests.hut(s.test,s.colony,ModBlocks.blockHutWareHouse,s.forester.getID().south(16),"craftsmanship/storage/warehouse",2);
                var depot=NativeStrategicGovernorGameTests.hut(s.test,s.colony,ModBlocks.blockHutDeliveryman,s.forester.getID().south(12).west(8),"craftsmanship/storage/deliveryman",3);
                NativeStrategicGovernorGameTests.staff(s.test,s.colony,depot,depot.getModule(BuildingModules.COURIER_WORK),depot.getID().east());
                courier=depot.getAllAssignedCitizen().iterator().next();courier.setSaturation(20);
                HELD.add(courier.getEntity().orElseThrow().getUUID());
                s.test.assertTrue(warehouse.getModule(com.minecolonies.core.colony.buildings.modules.CourierAssignmentModule.class).assignCitizen(courier),"Native Warehouse must employ the real Courier");
                manager.reassignRequest(delivery.getId(),List.of());
                s.test.assertTrue(!manager.getPlayerResolver().getAllAssignedRequests().contains(delivery.getId())
                    && !manager.getRetryingRequestResolver().getAllAssignedRequests().contains(delivery.getId())
                    && manager.getRequestForToken(delivery.getId())==delivery && delivery.getParent().equals(parent.getId()),
                    "Native reassignment must retain the same child and parent but acquire actual Courier ownership");
            }
            s.test.assertTrue(ColonySettings.set(s.colony,ColonySettings.key("growth.enabled"),"true","GameTest",false)==null,"Allow the real parcel movement goal");
            var audit=FoundingMovementAudit.start(s.test,s.colony,true);
            var state=new Journey(s.helper.position(),parent.getId(),delivery.getId(),s.builder.getWorkOrder(),s.helper.getCitizenData().getJob(),courier);
            audit.onObservedTick(observed->journey(s,observed,state));
        }catch(Throwable e){cleanup(s);throw e instanceof RuntimeException r?r:new IllegalStateException(e);}
    }
    private static void beginHistorical(Scene s,IToken<?> parent,IToken<?> delivery)throws Exception{
        HELD.add(s.crafter.getEntity().orElseThrow().getUUID());
        // Reconstruct the closed-save precondition with the same five items
        // that this real native Forester just paid five logs/axe uses to make.
        for(int slot=0;slot<s.stock.getInventory().getSlots();slot++){
            if(s.stock.getInventory().getStackInSlot(slot).is(Items.STRIPPED_SPRUCE_LOG)){
                var paid=s.stock.getInventory().extractItem(slot,5,false);
                s.test.assertTrue(net.neoforged.neoforge.items.ItemHandlerHelper.insertItemStacked(s.helper.getCitizenData().getInventory(),paid,false).isEmpty(),"Retain all five historically swept paid items at the original Builder destination");
            }
        }
        s.helper.getNavigation().stop();s.helper.setPos(Vec3.atBottomCenterOf(s.builder.getID().south()));s.helper.setOnGround(true);s.helper.setDeltaMovement(Vec3.ZERO);
        s.test.assertTrue(count(s.stock.getInventory(),Items.STRIPPED_SPRUCE_LOG)==0 && count(s.helper.getCitizenData().getInventory(),Items.STRIPPED_SPRUCE_LOG)==5
            && !s.helper.getPersistentData().contains("colonyautopilot:first_builder_parcel") && !s.helper.getPersistentData().contains("colonyautopilot:founding_log"),
            "The historical precondition has real destination stock and no observed source-withdrawal receipt");
        if(ForesterCapacityGameTest.capacity(s.scenario)){ForesterCapacityGameTest.begin(s,parent,delivery);return;}
        if(s.scenario==Scenario.HISTORICAL_MANUAL){s.builder.getSetting(BuildingBuilder.MODE).set(BuildingBuilder.MANUAL_SETTING);s.test.assertTrue(s.builder.getManualMode(),"Use the actual native Builder manual-mode setting");}
        IToken<?> competitor=null;
        if(s.scenario==Scenario.HISTORICAL_COMPETING){
            competitor=s.builder.createRequest(new Delivery(s.builder.getLocation(),s.hall.getLocation(),new ItemStack(Items.STRIPPED_SPRUCE_LOG,5),5),false);
            s.test.assertTrue(s.colony.getRequestManager().getRequestForToken(competitor).getState()==RequestState.IN_PROGRESS,"Create a real competing manual native Delivery for these same paid destination items");
        }
        s.test.assertTrue(ColonySettings.set(s.colony,ColonySettings.key("growth.enabled"),"true","GameTest",false)==null,"Allow the real historical return controller");
        var hallRack=(TileEntityRack)s.level.getBlockEntity(s.hall.getID());
        for(var key:List.of("colonyautopilot:next_forage","colonyautopilot:next_specialist_tools","colonyautopilot:next_paid_field")){hallRack.getPersistentData().putLong(key,s.level.getGameTime()+80);}
        String action=(String)method("supplyFirstBuilder",IColony.class,ServerLevel.class).invoke(null,s.colony,s.level);
        var parcel=s.helper.getPersistentData().getCompound("colonyautopilot:first_builder_parcel");
        if(competitor!=null || s.scenario==Scenario.HISTORICAL_MANUAL){
            s.test.assertTrue(parcel.isEmpty() && count(s.helper.getCitizenData().getInventory(),Items.STRIPPED_SPRUCE_LOG)==5
                && count(s.stock.getInventory(),Items.STRIPPED_SPRUCE_LOG)==0
                && s.colony.getRequestManager().getRequestForToken(delivery).getState()==RequestState.IN_PROGRESS
                && (competitor==null || s.colony.getRequestManager().getRequestForToken(competitor).getState()==RequestState.IN_PROGRESS),
                "A competing reservation or manually controlled Builder must refuse the historical return without altering native obligations: "+action);
            LogUtils.getLogger().info("[FORESTER HISTORICAL] PASS protected stock scenario={} original={} competing={} paid destination5 unchanged",s.scenario,delivery,competitor);
            cleanup(s);s.test.succeed();return;
        }
        s.test.assertTrue(parcel.getString("nativeReturn").equals(delivery.getIdentifier().toString()) && !parcel.contains("nativeDelivery")
            && parcel.getString("nativeRoot").equals(s.root.getIdentifier().toString()),
            "Historical recovery must begin a distinct paid return stage, never invent the original receipt: "+action);
        var audit=FoundingMovementAudit.start(s.test,s.colony,true);
        var state=new Journey(s.helper.position(),parent,delivery,s.builder.getWorkOrder(),s.helper.getCitizenData().getJob(),null);
        state.historical=true;
        audit.onObservedTick(observed->journey(s,observed,state));
    }
    static void journey(Scene s,FoundingMovementAudit audit,Journey state){
        boolean done=false;
        try{
            s.level.setDayTime(6000);s.colony.getPackageManager().getCloseSubscribers().add(s.owner);
            double step=state.last.distanceTo(s.helper.position());state.walked+=step;state.maxStep=Math.max(state.maxStep,step);state.last=s.helper.position();
            s.test.assertTrue(step<=1.5,"Delivery must use ordinary physical citizen movement");
            var hallRack=(TileEntityRack)s.level.getBlockEntity(s.hall.getID());
            if(s.scenario==Scenario.SPLIT_CAPACITY){
                if(!state.capacityLost && state.walked>4){
                    for(int slot=0;slot<s.destination.getInventory().getSlots();slot++){
                        var block=s.capacityReserve.getInventory().extractItem(slot,64,false);
                        s.test.assertTrue(block.is(Items.STONE) && block.getCount()==64 && s.destination.getInventory().insertItem(slot,block,false).isEmpty(),"Move the finite predeclared blockers into the receiver during the trip");
                    }
                    state.capacityLost=true;
                }
                if(state.capacityLost && !state.capacityRestored
                    && (state.arrivalSeen || (boolean)method("inReach",ServerLevel.class,AbstractEntityCitizen.class,BlockPos.class).invoke(null,s.level,s.helper,s.builder.getID()))){
                    state.arrivalSeen=true;
                    s.test.assertTrue(count(s.helper.getCitizenData().getInventory(),Items.STRIPPED_SPRUCE_LOG)==5
                        && count(s.destination.getInventory(),Items.STRIPPED_SPRUCE_LOG)==0,"Loss of arrival capacity must retain the complete native parcel");
                    if(++state.blockedTicks>=80){
                        for(int slot=0;slot<s.destination.getInventory().getSlots();slot++){
                            var block=s.destination.getInventory().extractItem(slot,64,false);
                            s.test.assertTrue(block.is(Items.STONE) && block.getCount()==64 && s.capacityReserve.getInventory().insertItem(slot,block,false).isEmpty(),"Return the same blockers to their finite reserve");
                        }
                        state.capacityRestored=true;
                    }
                }
                s.test.assertTrue(count(s.capacityReserve.getInventory(),Items.STONE)+count(s.destination.getInventory(),Items.STONE)==64*s.destination.getInventory().getSlots(),"Capacity changes must conserve every declared blocker");
            }
            for(var key:List.of("colonyautopilot:next_forage","colonyautopilot:next_specialist_tools","colonyautopilot:next_paid_field")){hallRack.getPersistentData().putLong(key,s.level.getGameTime()+80);}
            if(state.ticks%20==0){state.action=(String)method("supplyFirstBuilder",IColony.class,ServerLevel.class).invoke(null,s.colony,s.level);}
            int origin=count(s.stock.getInventory(),Items.STRIPPED_SPRUCE_LOG),bag=count(s.helper.getCitizenData().getInventory(),Items.STRIPPED_SPRUCE_LOG);
            int target=count(s.destination.getInventory(),Items.STRIPPED_SPRUCE_LOG),hall=count(hallRack.getInventory(),Items.STRIPPED_SPRUCE_LOG);
            int courierBag=state.courier==null?0:count(state.courier.getInventory(),Items.STRIPPED_SPRUCE_LOG);
            int warehouse=s.colony.getServerBuildingManager().getBuildings().values().stream().filter(com.minecolonies.core.colony.buildings.workerbuildings.BuildingWareHouse.class::isInstance)
                .map(b->s.level.getBlockEntity(b.getID())).filter(TileEntityRack.class::isInstance).map(TileEntityRack.class::cast).mapToInt(r->count(r.getInventory(),Items.STRIPPED_SPRUCE_LOG)).sum();
            s.test.assertTrue(origin+bag+target+hall+courierBag+warehouse==5 && warehouse==0,"The exact five paid native outputs must remain conserved at every observed tick");
            if(s.scenario==Scenario.SPLIT_CAPACITY){s.test.assertTrue(target==0 || target==5,"An unchanged native five-item contract cannot leave a partial destination receipt: "+target);}
            s.test.assertTrue(s.builder.getWorkOrder()==state.order && s.helper.getCitizenData().getJob()==state.job,"Physical delivery must preserve original work and employment");
            var other=s.colony.getRequestManager().getRequestForToken(s.unrelated);
            s.test.assertTrue(other!=null && other.getState()==RequestState.IN_PROGRESS && other.getRequest() instanceof Stack wanted && wanted.getStack().is(Items.DIAMOND),
                "A real unrelated original native request must remain pending and unchanged");
            var manager=s.colony.getRequestManager();var delivery=manager.getRequestForToken(state.delivery);
            if(state.historical){
                var returnReceipt=s.stock.getPersistentData().getCompound("colonyautopilot:founding_native_source_returns").getCompound(state.delivery.getIdentifier().toString());
                if(!returnReceipt.isEmpty()){
                    s.test.assertTrue(ItemStack.matches(ItemStack.parseOptional(s.level.registryAccess(),returnReceipt.getCompound("stack")),new ItemStack(Items.STRIPPED_SPRUCE_LOG,5))
                        && returnReceipt.getUUID("worker").equals(s.helper.getUUID()) && delivery!=null && delivery.getState()==RequestState.IN_PROGRESS,
                        "The actual complete source insertion must retain the original pending child and exact paid return receipt");
                    if(!state.restored){LogUtils.getLogger().info("[FORESTER HISTORICAL] observed actual source return5 original={} at={} source={} bag={}",state.delivery,returnReceipt.getLong("at"),origin,bag);}
                    state.restored=true;
                }
                var parcel=s.helper.getPersistentData().getCompound("colonyautopilot:first_builder_parcel");
                if(parcel.contains("nativeDelivery")){
                    s.test.assertTrue(state.restored && parcel.getString("nativeDelivery").equals(state.delivery.getIdentifier().toString()),"Only an observed source return may precede the new actual withdrawal for the original child");
                    state.forwardObserved=true;
                }
            }
            if(s.scenario==Scenario.HISTORICAL_RESTART && !state.reloaded && state.walked>4 && !state.restored){
                ForesterReturnRestartGameTest.checkpoint(s,state,audit);return;
            }
            if(s.scenario!=Scenario.CANCELLED && target<5){s.test.assertTrue(delivery!=null && delivery.getState()==RequestState.IN_PROGRESS
                && manager.getRequestForToken(state.parent)!=null && manager.getRequestForToken(state.parent).getState()==RequestState.FOLLOWUP_IN_PROGRESS,
                "No native child or parent completion may precede the last actual destination insertion");}
            if(s.scenario==Scenario.COURIER_HANDOFF && !state.handedBack && !s.helper.getPersistentData().contains("colonyautopilot:first_builder_parcel")){
                s.test.assertTrue(origin==5 && bag==0 && target==0 && hall==0 && delivery!=null && delivery.getState()==RequestState.IN_PROGRESS,
                    "A new native Courier owner must receive the actual promised source stock, with the same child still pending");
                state.handedBack=true;HELD.remove(state.courier.getEntity().orElseThrow().getUUID());
                LogUtils.getLogger().info("[FORESTER DELIVERY] native Courier handback source5 original child={} parent={}",state.delivery,state.parent);
            }
            boolean arrived=s.scenario==Scenario.CANCELLED?hall==5:target==5;
            if(arrived && !s.helper.getPersistentData().contains("colonyautopilot:first_builder_parcel")){
                s.test.assertTrue((state.walked>8 || s.scenario==Scenario.COURIER_HANDOFF && state.handedBack) && bag==0 && origin==0 && courierBag==0,"The paid parcel must physically leave its source and arrive once");
                if(s.scenario!=Scenario.CANCELLED){
                    var root=manager.getRequestForToken(s.root);
                    s.test.assertTrue(delivery==null && manager.getRequestForToken(state.parent)==null && root!=null && root.getState()==RequestState.COMPLETED,
                        "The original native Delivery must propagate completion to its original parent and root: root="+(root==null?null:root.getState()));
                }else{s.test.assertTrue(target==0,"A cancelled delivery must return the actual items rather than falsely complete its old target");}
                s.test.assertTrue(!s.stock.getPersistentData().getCompound("colonyautopilot:founding_native_delivery_owners").contains(state.delivery.getIdentifier().toString()),"Settled physical cargo must release its source-local ownership");
                if(state.historical){s.test.assertTrue(state.restored && state.forwardObserved && state.walked>23,"The same five paid logs must make the complete physical round trip before native completion");}
                if(s.scenario==Scenario.SPLIT_CAPACITY){s.test.assertTrue(state.capacityLost && state.capacityRestored && state.blockedTicks>=80,"The full parcel must survive the actual capacity loss during travel");}
                LogUtils.getLogger().info("[FORESTER DELIVERY] PASS {} paid5 actualTarget={} Hall={} root={} parent={} delivery={} ticks={} walked={} maxStep={}",s.scenario,target,hall,s.root,state.parent,state.delivery,state.ticks,state.walked,state.maxStep);
                if(s.scenario==Scenario.HISTORICAL_RESTART){ForesterReturnRestartGameTest.completed(s,state);}
                audit.finish();
                var report=java.nio.file.Path.of(System.getProperty("colonyautopilot.gameTestReport","founding.xml")).toAbsolutePath();
                var trace=report.resolveSibling(report.getFileName().toString().replaceFirst("\\.xml$","")+"-colony-"+s.colony.getID()+"-movement.tsv.gz");
                java.nio.file.Files.copy(trace,trace.resolveSibling(trace.getFileName().toString().replace("-movement.tsv.gz","-"+s.scenario+"-movement.tsv.gz")),java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                done=true;s.test.succeed();return;
            }
            if(state.ticks%100==0){LogUtils.getLogger().info("[FORESTER DELIVERY] travel {} tick={} position={} source={} bag={} target={} Hall={} action={}",s.scenario,state.ticks,s.helper.position(),origin,bag,target,hall,state.action);}
            s.test.assertTrue(++state.ticks<(s.scenario==Scenario.COURIER_HANDOFF?9000:1600),"The physical original-token parcel did not finish: "+state.action);
        }catch(Throwable failure){done=true;throw failure instanceof RuntimeException r?r:new IllegalStateException(failure);}
        finally{if(done){if(state.courier!=null){HELD.remove(state.courier.getEntity().orElseThrow().getUUID());}cleanup(s);}}
    }
    static final class Journey{
        Vec3 last;final IToken<?> parent,delivery;final Object order,job;final ICitizenData courier;boolean handedBack,capacityLost,capacityRestored,arrivalSeen,historical,restored,forwardObserved,reloaded;int ticks,blockedTicks;double walked,maxStep;String action;
        Journey(Vec3 at,IToken<?> parent,IToken<?> delivery,Object order,Object job,ICitizenData courier){last=at;this.parent=parent;this.delivery=delivery;this.order=order;this.job=job;this.courier=courier;}
    }
    static java.lang.reflect.Method method(String name,Class<?>...args)throws Exception{var m=Class.forName("com.backwards.colonyautopilot.HutRecipeProcurement").getDeclaredMethod(name,args);m.setAccessible(true);return m;}
    static int count(IItemHandler inventory,Item item){int n=0;for(int i=0;i<inventory.getSlots();i++){var stack=inventory.getStackInSlot(i);if(stack.is(item)){n+=stack.getCount();}}return n;}
    private static void clear(IItemHandlerModifiable inventory){for(int i=0;i<inventory.getSlots();i++){inventory.setStackInSlot(i,ItemStack.EMPTY);}}
    static void cleanup(Scene s){ForesterCapacityGameTest.cleanup(s);HELD.remove(s.helper.getUUID());HELD.remove(s.crafter.getEntity().orElseThrow().getUUID());HELD.remove(s.builderWorker.getEntity().orElseThrow().getUUID());IColonyManager.getInstance().deleteColonyByWorld(s.colony.getID(),false,s.level);s.owner.discard();}
    record Scene(GameTestHelper test,ServerLevel level,Colony colony,FakePlayer owner,IBuilding hall,BuildingLumberjack forester,BuildingBuilder builder,
        ICitizenData crafter,ICitizenData builderWorker,AbstractEntityCitizen helper,TileEntityRack stock,TileEntityRack destination,TileEntityRack capacityReserve,IToken<?> root,IToken<?> unrelated,Scenario scenario){}
}
