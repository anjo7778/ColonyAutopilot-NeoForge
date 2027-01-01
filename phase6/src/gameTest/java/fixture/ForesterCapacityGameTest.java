// GPL-3.0. Paid native output, complete source storage, and one physical capacity errand.
package fixture;

import com.backwards.colonyautopilot.ColonySettings;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.requestsystem.request.RequestState;
import com.minecolonies.api.colony.requestsystem.requestable.deliveryman.Delivery;
import com.minecolonies.api.colony.requestsystem.requestable.deliveryman.Pickup;
import com.minecolonies.api.colony.requestsystem.token.IToken;
import com.minecolonies.core.colony.buildings.modules.BuildingModules;
import com.minecolonies.api.colony.requestsystem.StandardFactoryController;
import com.minecolonies.core.colony.requestsystem.management.IStandardRequestManager;
import com.minecolonies.core.tileentities.TileEntityRack;
import com.mojang.logging.LogUtils;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static fixture.ForesterOutputDeliveryGameTest.*;

@GameTestHolder(ForesterCapacityGameTest.NAMESPACE)
@PrefixGameTestTemplate(false)
public final class ForesterCapacityGameTest {
    public static final String NAMESPACE="colonyautopilot_forester_capacity";
    private static final String PARCEL="colonyautopilot:first_builder_parcel";
    private static final String CAPACITY="colonyautopilot:founding_native_capacity";
    private static final String RECEIVER_CAPACITY="colonyautopilot:founding_native_receiver_capacity";
    private static final Map<UUID,Control> CONTROLS=new java.util.HashMap<>();

    @GameTest(template="colony",batch="forester_capacity_export",timeoutTicks=16000)
    public static void fullTwentySevenSlotSourceExportsOneWholeSurplusThenFinishesTheOriginalPaidRoundTrip(GameTestHelper test)throws Exception{start(test,Scenario.CAPACITY_EXPORT);}
    @GameTest(template="colony",batch="forester_capacity_full_hall",timeoutTicks=12000)
    public static void fullHallLeavesEverySourceSlotAndAllFiveBuilderItemsUntouched(GameTestHelper test)throws Exception{start(test,Scenario.CAPACITY_FULL_HALL);}
    @GameTest(template="colony",batch="forester_capacity_partial_hall",timeoutTicks=12000)
    public static void oneItemOfHallRoomCannotReceiveAWholeSurplusSlot(GameTestHelper test)throws Exception{start(test,Scenario.CAPACITY_PARTIAL_HALL);}
    @GameTest(template="colony",batch="forester_capacity_native_keep",timeoutTicks=12000)
    public static void nativeMinimumStockRetainsEveryFullSourceSlot(GameTestHelper test)throws Exception{start(test,Scenario.CAPACITY_NO_SURPLUS);}
    @GameTest(template="colony",batch="forester_capacity_component_claim",timeoutTicks=12000)
    public static void actualComponentDeliveryClaimPreventsExportingItsSourceItems(GameTestHelper test)throws Exception{start(test,Scenario.CAPACITY_DELIVERY_CLAIM);}
    @GameTest(template="colony",batch="forester_capacity_pickup_estimate",timeoutTicks=12000)
    public static void genericPickupEstimateMustRemainCoveredByActualUnreservedSourceSurplus(GameTestHelper test)throws Exception{start(test,Scenario.CAPACITY_PICKUP_ESTIMATE);}
    @GameTest(template="colony",batch="forester_capacity_unassigned_pickup",timeoutTicks=16000)
    public static void unassignedGenericPickupKeepsItsExactGraphAndEstimatedStockDuringOneCapacityErrand(GameTestHelper test)throws Exception{start(test,Scenario.CAPACITY_PICKUP_GENERIC);}
    @GameTest(template="colony",batch="forester_capacity_courier_takeover",timeoutTicks=16000)
    public static void realCourierPickupTakeoverReturnsTheWholeCapacityParcelWithoutBorrowingBuilderStock(GameTestHelper test)throws Exception{start(test,Scenario.CAPACITY_COURIER_TAKEOVER);}
    @GameTest(template="colony",batch="forester_capacity_lost_hall",timeoutTicks=16000)
    public static void HallCapacityLostDuringTravelRetainsTheWholeSurplusAndAllFiveBuilderItems(GameTestHelper test)throws Exception{start(test,Scenario.CAPACITY_LOST_HALL);}
    @GameTest(template="colony",batch="forester_capacity_observation_bound",timeoutTicks=16000)
    public static void oversizedNativeRequestRegistryCannotAuthorizeCapacityFromATruncatedObservation(GameTestHelper test)throws Exception{start(test,Scenario.CAPACITY_OBSERVATION_BOUND);}
    @GameTest(template="colony",batch="forester_capacity_both_ends",timeoutTicks=18000)
    public static void bothFullNativeEndpointsReceiveOneBoundedPhysicalCapacityErrandBeforeOriginalChildClosure(GameTestHelper test)throws Exception{start(test,Scenario.CAPACITY_BOTH_ENDS);}
    @GameTest(template="colony",batch="forester_receiver_full_hall",timeoutTicks=18000)
    public static void fullHallAfterSourceReturnKeepsAllFiveAtSourceAndAllReceiverSlotsUntouched(GameTestHelper test)throws Exception{start(test,Scenario.CAPACITY_RECEIVER_FULL_HALL);}
    @GameTest(template="colony",batch="forester_receiver_bill",timeoutTicks=18000)
    public static void activeBuilderBillPreventsReceiverCapacityExport(GameTestHelper test)throws Exception{start(test,Scenario.CAPACITY_RECEIVER_BILL);}
    @GameTest(template="colony",batch="forester_receiver_claim",timeoutTicks=18000)
    public static void competingReceiverComponentPromiseKeepsTheOriginalFiveAtTheirSource(GameTestHelper test)throws Exception{start(test,Scenario.CAPACITY_RECEIVER_CLAIM);}
    @GameTest(template="colony",batch="forester_receiver_pickup_estimate",timeoutTicks=18000)
    public static void receiverPickupEstimateMustRemainCoveredAfterItsWholeSlotExport(GameTestHelper test)throws Exception{start(test,Scenario.CAPACITY_RECEIVER_PICKUP_ESTIMATE);}
    @GameTest(template="colony",batch="forester_receiver_lost_hall",timeoutTicks=18000)
    public static void receiverParcelKeepsItsWholeCargoAndTheSourceFiveWhenHallFillsDuringTravel(GameTestHelper test)throws Exception{start(test,Scenario.CAPACITY_RECEIVER_LOST_HALL);}
    @GameTest(template="colony",batch="forester_receiver_courier",timeoutTicks=18000)
    public static void nativeCourierReceiverPickupTakeoverReturnsTheWholeSlotAndLeavesSourceFivePending(GameTestHelper test)throws Exception{start(test,Scenario.CAPACITY_RECEIVER_COURIER_TAKEOVER);}
    @GameTest(template="colony",batch="forester_receiver_no_receipt",timeoutTicks=14000)
    public static void nativeStockAloneWithoutAnObservedHistoricalReturnCannotStartReceiverCapacity(GameTestHelper test)throws Exception{start(test,Scenario.CAPACITY_RECEIVER_NO_RECEIPT);}

    static boolean capacity(Scenario scenario){return scenario.name().startsWith("CAPACITY_");}
    private static boolean receiver(Scenario scenario){return scenario==Scenario.CAPACITY_BOTH_ENDS || scenario.name().startsWith("CAPACITY_RECEIVER_");}
    private static boolean receiverDenial(Scenario scenario){return List.of(Scenario.CAPACITY_RECEIVER_FULL_HALL,Scenario.CAPACITY_RECEIVER_BILL,Scenario.CAPACITY_RECEIVER_CLAIM,Scenario.CAPACITY_RECEIVER_PICKUP_ESTIMATE).contains(scenario);}

    static void prepare(Scene s){
        var sourceReserveAt=s.forester().getID().north(20);var hallReserveAt=s.forester().getID().north(24);
        s.level().setBlockAndUpdate(sourceReserveAt,ModBlocks.blockRack.defaultBlockState());
        s.level().setBlockAndUpdate(hallReserveAt,ModBlocks.blockRack.defaultBlockState());
        var sourceReserve=(TileEntityRack)s.level().getBlockEntity(sourceReserveAt);
        var hallReserve=(TileEntityRack)s.level().getBlockEntity(hallReserveAt);
        var hall=(TileEntityRack)s.level().getBlockEntity(s.hall().getID());
        for(int slot=0;slot<27;slot++){
            sourceReserve.getInventory().setStackInSlot(slot,new ItemStack(Items.COBBLESTONE,64));
            hallReserve.getInventory().setStackInSlot(slot,new ItemStack(Items.STONE,64));
            hall.getInventory().setStackInSlot(slot,ItemStack.EMPTY);
        }
        if(s.scenario()==Scenario.CAPACITY_PARTIAL_HALL){hall.getInventory().setStackInSlot(0,new ItemStack(Items.COBBLESTONE,63));}
        var control=new Control(sourceReserve,hallReserve,hall);
        if(receiver(s.scenario())){
            var pos=s.forester().getID().south(24);s.level().setBlockAndUpdate(pos,ModBlocks.blockRack.defaultBlockState());
            control.receiverReserve=(TileEntityRack)s.level().getBlockEntity(pos);
            for(int slot=0;slot<27;slot++){control.receiverReserve.getInventory().setStackInSlot(slot,new ItemStack(Items.WHEAT_SEEDS,64));}
        }
        CONTROLS.put(s.helper().getUUID(),control);
    }

    static void begin(Scene s,IToken<?> parent,IToken<?> child)throws Exception{
        var c=CONTROLS.get(s.helper().getUUID());c.parent=parent;c.child=child;c.order=s.builder().getWorkOrder();c.job=s.helper().getCitizenData().getJob();
        s.test().assertTrue(s.stock().getInventory().getSlots()==27,"Use all 27 actual native Forester slots");
        for(int slot=0;slot<27;slot++){
            var stack=c.sourceReserve.getInventory().extractItem(slot,64,false);
            var unused=s.stock().getInventory().extractItem(slot,64,false);
            s.test().assertTrue(!unused.is(Items.COBBLESTONE) && c.sourceReserve.getInventory().insertItem(slot,unused,false).isEmpty(),"Retain every unused native-dumped supply in the emptied finite reserve slot");
            s.test().assertTrue(stack.is(Items.COBBLESTONE) && stack.getCount()==64 && s.stock().getInventory().insertItem(slot,stack,false).isEmpty(),"Move the finite predeclared full source stock into its real slots");
        }
        if(receiver(s.scenario())){
            s.test().assertTrue(s.destination().getInventory().getSlots()==27,"Use the complete real native Builder receiver");
            for(int slot=0;slot<27;slot++){
                var stack=c.receiverReserve.getInventory().extractItem(slot,64,false);
                var unused=s.destination().getInventory().extractItem(slot,64,false);
                s.test().assertTrue(c.receiverReserve.getInventory().insertItem(slot,unused,false).isEmpty()
                    && stack.is(Items.WHEAT_SEEDS) && stack.getCount()==64 && s.destination().getInventory().insertItem(slot,stack,false).isEmpty(),"Move finite declared receiver stock and retain every unused native item in its empty reserve slot");
            }
            c.seedTotal=count(s.destination().getInventory(),Items.WHEAT_SEEDS)+count(c.receiverReserve.getInventory(),Items.WHEAT_SEEDS);
            c.receiverPickup=s.builder().createRequest(new Pickup(10,s.colony().getDay(),s.scenario()==Scenario.CAPACITY_RECEIVER_PICKUP_ESTIMATE?27*64:264),true);
        }
        if(s.scenario()==Scenario.CAPACITY_FULL_HALL || s.scenario()==Scenario.CAPACITY_PARTIAL_HALL){fillHall(s,c);}
        if(s.scenario()==Scenario.CAPACITY_NO_SURPLUS){
            s.forester().getModule(com.minecolonies.core.colony.buildings.modules.MinimumStockModule.class).addMinimumStock(new ItemStack(Items.COBBLESTONE),27);
        }
        if(s.scenario()==Scenario.CAPACITY_DELIVERY_CLAIM){
            c.componentClaim=s.forester().createRequest(new Delivery(s.forester().getLocation(),s.hall().getLocation(),new ItemStack(Items.COBBLESTONE,64),5),true);
        }
        if(s.scenario()==Scenario.CAPACITY_PICKUP_ESTIMATE || s.scenario()==Scenario.CAPACITY_PICKUP_GENERIC || s.scenario()==Scenario.CAPACITY_COURIER_TAKEOVER){
            c.pickup=s.forester().createRequest(new Pickup(5,s.colony().getDay(),s.scenario()==Scenario.CAPACITY_PICKUP_ESTIMATE?27*64:32),true);
        }
        var manager=(IStandardRequestManager)s.colony().getRequestManager();
        if(s.scenario()==Scenario.CAPACITY_OBSERVATION_BOUND){
            for(int added=0;added<513 && manager.getRequestIdentitiesDataStore().getIdentities().size()<=512;added++){
                s.forester().createRequest(new com.minecolonies.api.colony.requestsystem.requestable.Stack(new ItemStack(Items.DIAMOND),1,1),true);
            }
            s.test().assertTrue(manager.getRequestIdentitiesDataStore().getIdentities().size()==513,"Exercise a real complete native registry just beyond the explicit observation bound");
        }
        for(var request:manager.getRequestIdentitiesDataStore().getIdentities().values()){
            if(request.getRequest() instanceof Pickup && (request.getRequester().getLocation().equals(s.forester().getLocation())
                || receiver(s.scenario()) && request.getRequester().getLocation().equals(s.builder().getLocation()))){
                s.test().assertTrue(request.getState()==RequestState.IN_PROGRESS && manager.getPlayerResolver().getAllAssignedRequests().contains(request.getId()),"Initial native generic Pickup must really be Player-owned");
                c.pickupSnapshots.put(request.getId(),StandardFactoryController.getInstance().serializeTag(s.level().registryAccess(),request).copy());
                c.pickupResolvers.put(request.getId(),manager.getResolverForRequest(request.getId()).getId());
            }
        }
        s.test().assertTrue(ColonySettings.set(s.colony(),ColonySettings.key("growth.enabled"),"true","GameTest",false)==null,"Run the production founding dispatcher and native carrier goal");
        if(s.scenario()==Scenario.CAPACITY_RECEIVER_NO_RECEIPT){
            var released=s.stock().getInventory().extractItem(0,64,false);
            s.test().assertTrue(net.neoforged.neoforge.items.ItemHandlerHelper.insertItemStacked(c.sourceReserve.getInventory(),released,false).isEmpty(),"Keep the freed declared source stock in its real reserve");
            var bag=s.helper().getCitizenData().getInventory();
            for(int slot=0;slot<bag.getSlots();slot++){
                if(bag.getStackInSlot(slot).is(Items.STRIPPED_SPRUCE_LOG)){
                    var five=bag.extractItem(slot,5,false);
                    s.test().assertTrue(five.getCount()==5 && s.stock().getInventory().insertItem(0,five,false).isEmpty(),"Physical setup stock is not a production-observed historical return receipt");
                }
            }
            dispatch(s,c);assertPaid(s,c);assertPickups(s,c);
            s.test().assertTrue(!s.helper().getPersistentData().contains(PARCEL) && count(s.stock().getInventory(),Items.STRIPPED_SPRUCE_LOG)==5
                && count(s.destination().getInventory(),Items.WHEAT_SEEDS)==27*64 && s.stock().getPersistentData().getCompound(RECEIVER_CAPACITY).isEmpty(),"Unreceipted source counts must not admit the historical receiver stage");
            LogUtils.getLogger().info("[FORESTER CAPACITY] PASS no observed source-return receipt original={} all5source, full receiver unchanged",child);
            ForesterOutputDeliveryGameTest.cleanup(s);s.test().succeed();return;
        }
        boolean denied=List.of(Scenario.CAPACITY_FULL_HALL,Scenario.CAPACITY_PARTIAL_HALL,Scenario.CAPACITY_NO_SURPLUS,Scenario.CAPACITY_DELIVERY_CLAIM,Scenario.CAPACITY_PICKUP_ESTIMATE,Scenario.CAPACITY_OBSERVATION_BOUND).contains(s.scenario());
        if(denied){
            // A close initial fixture position exercises the actual extraction
            // boundary immediately; it precedes the measured physical journey.
            s.helper().getNavigation().stop();s.helper().setPos(Vec3.atBottomCenterOf(s.forester().getID().south()));s.helper().setDeltaMovement(Vec3.ZERO);s.helper().setOnGround(true);
            dispatch(s,c);assertPaid(s,c);assertPickups(s,c);
            s.test().assertTrue(!s.helper().getPersistentData().contains(PARCEL) && count(s.stock().getInventory(),Items.COBBLESTONE)==27*64
                && count(s.helper().getCitizenData().getInventory(),Items.COBBLESTONE)==0 && s.stock().getPersistentData().getCompound(CAPACITY).isEmpty(),"Denied capacity relief must not reserve or withdraw any full source slot: "+c.action);
            if(c.componentClaim!=null){s.test().assertTrue(manager.getRequestForToken(c.componentClaim).getState()==RequestState.IN_PROGRESS,"Keep the competing native component contract pending");}
            if(s.scenario()==Scenario.CAPACITY_DELIVERY_CLAIM){assertCleanupOwnership(s,c);}
            LogUtils.getLogger().info("[FORESTER CAPACITY] PASS denial={} original={} source27 full, paidBuilder5 unchanged, action={}",s.scenario(),child,c.action);
            ForesterOutputDeliveryGameTest.cleanup(s);s.test().succeed();return;
        }
        c.last=s.helper().position();c.audit=FoundingMovementAudit.start(s.test(),s.colony(),true);
        c.audit.onObservedTick(a->tick(s,c));
    }

    private static void dispatch(Scene s,Control c)throws Exception{
        for(var key:List.of("colonyautopilot:next_forage","colonyautopilot:next_specialist_tools","colonyautopilot:next_paid_field")){
            c.hall.getPersistentData().putLong(key,s.level().getGameTime()+80);
        }
        c.action=(String)method("supplyFirstBuilder",IColony.class,ServerLevel.class).invoke(null,s.colony(),s.level());
    }

    private static void tick(Scene s,Control c){
        boolean done=false;
        try{
            s.level().setDayTime(6000);s.colony().getPackageManager().getCloseSubscribers().add(s.owner());
            double step=s.helper().position().distanceTo(c.last);c.walked+=step;c.maxStep=Math.max(c.maxStep,step);c.last=s.helper().position();
            s.test().assertTrue(step<=1.5,"Capacity and return stages require ordinary physical movement");
            if(c.ticks%20==0){dispatch(s,c);}
            var parcel=s.helper().getPersistentData().getCompound(PARCEL);
            var receipt=s.stock().getPersistentData().getCompound(CAPACITY).getCompound(c.child.getIdentifier().toString());
            var receiverReceipt=s.stock().getPersistentData().getCompound(RECEIVER_CAPACITY).getCompound(c.child.getIdentifier().toString());
            if(parcel.contains("nativeCapacity")){
                s.test().assertTrue(parcel.getString("nativeCapacity").equals(c.child.getIdentifier().toString()) && !parcel.contains("nativeReturn") && !parcel.contains("nativeDelivery"),"A distinct saved capacity parcel must precede any paid Builder return");
                if(!c.picked){
                    c.picked=true;c.pickupWalk=c.walked;
                    s.test().assertTrue(count(s.stock().getInventory(),Items.COBBLESTONE)==26*64 && count(s.helper().getCitizenData().getInventory(),Items.COBBLESTONE)==64,"Withdraw exactly one whole physical slot");
                    var saved=new CompoundTag();s.helper().save(saved);
                    s.test().assertTrue(saved.toString().contains("nativeCapacity") && saved.toString().contains(c.child.getIdentifier().toString()),"The separate capacity claim survives normal native entity serialization");
                    LogUtils.getLogger().info("[FORESTER CAPACITY] picked whole64 original={} at={} walked={} Builder5 untouched",c.child,s.helper().position(),c.walked);
                }
                if(s.scenario()==Scenario.CAPACITY_LOST_HALL && !c.hallBlocked){fillHall(s,c);c.hallBlocked=true;}
                if(s.scenario()==Scenario.CAPACITY_COURIER_TAKEOVER && !c.takenOver && c.walked-c.pickupWalk>1.5){takeover(s,c);}
            }
            if(parcel.contains("nativeReceiverCapacity")){
                s.test().assertTrue(parcel.getString("nativeReceiverCapacity").equals(c.child.getIdentifier().toString())
                    && !parcel.contains("nativeCapacity") && !parcel.contains("nativeReturn") && !parcel.contains("nativeDelivery"),"Receiver capacity owns a distinct saved stage for the same child");
                if(!c.receiverPicked){
                    c.receiverPicked=true;c.receiverPickupWalk=c.walked;
                    s.test().assertTrue(c.returned && count(s.stock().getInventory(),Items.STRIPPED_SPRUCE_LOG)==5
                        && count(s.destination().getInventory(),Items.WHEAT_SEEDS)==26*64 && count(s.helper().getCitizenData().getInventory(),Items.WHEAT_SEEDS)==64,
                        "The receiver errand exports exactly one actual whole slot while all original five stay at source");
                    var saved=new CompoundTag();s.helper().save(saved);
                    s.test().assertTrue(saved.toString().contains("nativeReceiverCapacity") && saved.toString().contains(c.child.getIdentifier().toString()),"Native entity serialization must preserve the distinct original-child receiver claim");
                    LogUtils.getLogger().info("[FORESTER CAPACITY] receiver picked64 original={} source5 retained at={} walked={}",c.child,s.helper().position(),c.walked);
                }
                if(s.scenario()==Scenario.CAPACITY_RECEIVER_LOST_HALL && !c.receiverHallBlocked){fillHall(s,c);c.receiverHallBlocked=true;}
                if(s.scenario()==Scenario.CAPACITY_RECEIVER_COURIER_TAKEOVER && !c.takenOver && c.walked-c.receiverPickupWalk>1.5){takeover(s,c);}
            }
            if(c.hallBlocked && !c.hallRestored){
                s.test().assertTrue(count(s.helper().getCitizenData().getInventory(),Items.COBBLESTONE)==64 && count(c.hall.getInventory(),Items.COBBLESTONE)==0 && count(s.helper().getCitizenData().getInventory(),Items.STRIPPED_SPRUCE_LOG)==5,
                    "A Hall that loses capacity must retain the whole surplus parcel and all five Builder items");
                if(++c.blockedTicks>=80){unfillHall(s,c);c.hallRestored=true;}
            }
            if(c.receiverHallBlocked && !c.receiverHallRestored){
                s.test().assertTrue(count(s.helper().getCitizenData().getInventory(),Items.WHEAT_SEEDS)==64 && count(c.hall.getInventory(),Items.WHEAT_SEEDS)==0
                    && count(s.stock().getInventory(),Items.STRIPPED_SPRUCE_LOG)==5,"Lost Hall room must retain all receiver cargo and all original promised source items");
                if(++c.receiverBlockedTicks>=80){unfillHall(s,c);c.receiverHallRestored=true;}
            }
            if(receipt.getBoolean("deposited")){
                s.test().assertTrue(!receipt.getBoolean("returned"),"A deposited capacity receipt cannot also be a return");
                if(!c.deposited){s.test().assertTrue(count(c.hall.getInventory(),Items.COBBLESTONE)==64,"The first observed capacity receipt must correspond to real whole Hall insertion");}
                if(!c.deposited){LogUtils.getLogger().info("[FORESTER CAPACITY] observed Hall64 original={} sourceCobble={} Builder5={} at={}",c.child,count(s.stock().getInventory(),Items.COBBLESTONE),count(s.helper().getCitizenData().getInventory(),Items.STRIPPED_SPRUCE_LOG),receipt.getLong("settledAt"));}
                c.deposited=true;
            }
            if(receiverReceipt.getBoolean("deposited")){
                s.test().assertTrue(count(c.hall.getInventory(),Items.WHEAT_SEEDS)==64 && !receiverReceipt.getBoolean("returned"),"The second capacity receipt requires a real whole Hall insertion");
                if(!c.receiverDeposited){
                    s.test().assertTrue(c.receiverPicked && count(s.stock().getInventory(),Items.STRIPPED_SPRUCE_LOG)==5,"The original five remain physically at source until actual receiver-capacity Hall receipt");
                    LogUtils.getLogger().info("[FORESTER CAPACITY] receiver Hall64 receipt original={} source5 retained at={}",c.child,receiverReceipt.getLong("settledAt"));
                }
                c.receiverDeposited=true;
            }
            if(!c.deposited){
                s.test().assertTrue(count(s.helper().getCitizenData().getInventory(),Items.STRIPPED_SPRUCE_LOG)==5 && count(s.stock().getInventory(),Items.STRIPPED_SPRUCE_LOG)==0
                    && !parcel.contains("nativeReturn") && !parcel.contains("nativeDelivery"),"Borrowing must wait for actual Hall receipt and source capacity");
            }
            int cobble=count(s.stock().getInventory(),Items.COBBLESTONE)+count(s.helper().getCitizenData().getInventory(),Items.COBBLESTONE)+count(c.hall.getInventory(),Items.COBBLESTONE)+count(c.sourceReserve.getInventory(),Items.COBBLESTONE);
            s.test().assertTrue(cobble==27*64,"Every original surplus item remains conserved across actual inventories, including later native bill cargo");
            s.test().assertTrue(count(c.hallReserve.getInventory(),Items.STONE)+count(c.hall.getInventory(),Items.STONE)==27*64,"Hall blockers remain conserved across their finite reserve");
            if(receiver(s.scenario())){
                s.test().assertTrue(count(s.destination().getInventory(),Items.WHEAT_SEEDS)+count(s.helper().getCitizenData().getInventory(),Items.WHEAT_SEEDS)
                    +count(c.hall.getInventory(),Items.WHEAT_SEEDS)+count(c.receiverReserve.getInventory(),Items.WHEAT_SEEDS)==c.seedTotal,"Every receiver seed stays in an actual inventory");
                if(c.receiverPicked && !c.receiverDeposited){s.test().assertTrue(count(s.stock().getInventory(),Items.STRIPPED_SPRUCE_LOG)==5 && count(s.helper().getCitizenData().getInventory(),Items.STRIPPED_SPRUCE_LOG)==0,"Receiver transport cannot borrow or prematurely withdraw any of the original five at source");}
            }
            assertPaid(s,c);assertPickups(s,c);
            var manager=s.colony().getRequestManager();var child=manager.getRequestForToken(c.child);
            var returned=s.stock().getPersistentData().getCompound("colonyautopilot:founding_native_source_returns").getCompound(c.child.getIdentifier().toString());
            if(!returned.isEmpty()){
                s.test().assertTrue(c.deposited && child!=null && child.getState()==RequestState.IN_PROGRESS,"Only actual Hall receipt may precede the still-pending original source return");c.returned=true;
            }
            if(receiverDenial(s.scenario()) && c.returned){
                if(!c.receiverGuardApplied){
                    c.receiverGuardApplied=true;c.receiverHoldTick=c.ticks;
                    if(s.scenario()==Scenario.CAPACITY_RECEIVER_FULL_HALL){
                        fillHall(s,c);
                        var recovery=Class.forName("com.backwards.colonyautopilot.FoundingDeliveryRecovery").getDeclaredMethod("review",IColony.class,ServerLevel.class,com.minecolonies.api.colony.buildings.IBuilding.class,com.minecolonies.core.colony.buildings.workerbuildings.BuildingBuilder.class,com.minecolonies.api.entity.citizen.AbstractEntityCitizen.class);
                        recovery.setAccessible(true);
                        s.test().assertTrue(recovery.invoke(null,s.colony(),s.level(),s.hall(),s.builder(),s.helper())==null
                            && occupied(c.hall)==27 && !s.helper().getPersistentData().contains(PARCEL)
                            && s.stock().getPersistentData().getCompound(RECEIVER_CAPACITY).getCompound(c.child.getIdentifier().toString()).isEmpty()
                            && count(s.stock().getInventory(),Items.STRIPPED_SPRUCE_LOG)==5 && count(s.destination().getInventory(),Items.WHEAT_SEEDS)==27*64,
                            "The actual full Hall must refuse receiver withdrawal before another ordinary bill pickup can legitimately open Hall space");
                        finish(s,c,"full actual Hall denied receiver export; original source5 and receiver27 untouched");done=true;return;
                    }
                    if(s.scenario()==Scenario.CAPACITY_RECEIVER_BILL){s.builder().getModule(BuildingModules.BUILDING_RESOURCES).addNeededResource(new ItemStack(Items.WHEAT_SEEDS),1);}
                    if(s.scenario()==Scenario.CAPACITY_RECEIVER_CLAIM){c.componentClaim=s.builder().createRequest(new Delivery(s.builder().getLocation(),s.hall().getLocation(),new ItemStack(Items.WHEAT_SEEDS,64),5),true);}
                }
                s.test().assertTrue(!c.receiverPicked && !parcel.contains("nativeReceiverCapacity") && receiverReceipt.isEmpty()
                    && count(s.stock().getInventory(),Items.STRIPPED_SPRUCE_LOG)==5 && count(s.destination().getInventory(),Items.WHEAT_SEEDS)==27*64,
                    "Receiver denial must preserve source5, full real receiving storage and the pending original graph");
                if(c.ticks%20==0){LogUtils.getLogger().info("[FORESTER CAPACITY] refusal={} source5={} receiverSeeds={} HallCobble={} bagCobble={} targetCobble={} parcel={} action={}",s.scenario(),count(s.stock().getInventory(),Items.STRIPPED_SPRUCE_LOG),count(s.destination().getInventory(),Items.WHEAT_SEEDS),count(c.hall.getInventory(),Items.COBBLESTONE),count(s.helper().getCitizenData().getInventory(),Items.COBBLESTONE),count(s.destination().getInventory(),Items.COBBLESTONE),parcel,c.action);}
                if(c.ticks-c.receiverHoldTick>=100){finish(s,c,"receiver-capacity refusal after observed source return, original5 still pending at source");done=true;return;}
            }
            if(parcel.contains("nativeDelivery")){s.test().assertTrue(c.returned && (!receiver(s.scenario()) || c.receiverDeposited)
                && parcel.getString("nativeDelivery").equals(c.child.getIdentifier().toString()),"Forward pickup must follow actual source insertion and any required receiver-capacity receipt for the same child");c.forward=true;}
            if(c.takenOver && !receiver(s.scenario()) && receipt.getBoolean("returned") && parcel.isEmpty()){
                s.test().assertTrue(!c.deposited && count(s.stock().getInventory(),Items.COBBLESTONE)==27*64 && count(c.hall.getInventory(),Items.COBBLESTONE)==0
                    && count(s.helper().getCitizenData().getInventory(),Items.STRIPPED_SPRUCE_LOG)==5 && child!=null && child.getState()==RequestState.IN_PROGRESS,
                    "Courier takeover must restore the whole capacity slot without borrowing or acknowledging Builder items");
                finish(s,c,"courier takeover returned whole64, original native child and Pickup pending");done=true;return;
            }
            if(c.takenOver && receiver(s.scenario()) && receiverReceipt.getBoolean("returned") && parcel.isEmpty()){
                s.test().assertTrue(!c.receiverDeposited && count(s.destination().getInventory(),Items.WHEAT_SEEDS)==27*64 && count(c.hall.getInventory(),Items.WHEAT_SEEDS)==0
                    && count(s.stock().getInventory(),Items.STRIPPED_SPRUCE_LOG)==5 && child!=null && child.getState()==RequestState.IN_PROGRESS,
                    "Actual Courier takeover returns the whole receiver slot and preserves every original source item without acknowledgement");
                finish(s,c,"Courier receiver takeover restored whole64; source5 and original child pending");done=true;return;
            }
            if(count(s.destination().getInventory(),Items.STRIPPED_SPRUCE_LOG)==5 && parcel.isEmpty()){
                s.test().assertTrue(c.picked && c.deposited && c.returned && c.forward && c.walked>30 && child==null
                    && manager.getRequestForToken(c.parent)==null && manager.getRequestForToken(s.root()).getState()==RequestState.COMPLETED,
                    "Only the real complete three-stage physical route may close the original paid native graph");
                s.test().assertTrue(!s.stock().getPersistentData().getCompound(CAPACITY).contains(c.child.getIdentifier().toString()),"Final exact-child receipt retires only its one capacity ledger");
                if(receiver(s.scenario())){
                    s.test().assertTrue(c.receiverPicked && c.receiverDeposited && !s.stock().getPersistentData().getCompound(RECEIVER_CAPACITY).contains(c.child.getIdentifier().toString())
                        && count(c.hall.getInventory(),Items.WHEAT_SEEDS)==64 && count(s.destination().getInventory(),Items.WHEAT_SEEDS)==26*64,
                        "Exactly one separate receiver errand must finish before original native child closure");
                }
                if(s.scenario()==Scenario.CAPACITY_LOST_HALL){s.test().assertTrue(c.hallBlocked && c.hallRestored && c.blockedTicks>=80,"Exercise and recover an actual in-flight Hall capacity loss");}
                if(s.scenario()==Scenario.CAPACITY_RECEIVER_LOST_HALL){s.test().assertTrue(c.receiverHallBlocked && c.receiverHallRestored && c.receiverBlockedTicks>=80,"Keep the whole second parcel through an actual in-flight Hall capacity loss");}
                finish(s,c,"whole64 Hall receipt, paid5 original source return and exact-child delivery");done=true;return;
            }
            if(c.ticks%100==0){LogUtils.getLogger().info("[FORESTER CAPACITY] travel {} tick={} walked={} sourceCobble={} bagCobble={} HallCobble={} paidBag={} action={}",s.scenario(),c.ticks,c.walked,count(s.stock().getInventory(),Items.COBBLESTONE),count(s.helper().getCitizenData().getInventory(),Items.COBBLESTONE),count(c.hall.getInventory(),Items.COBBLESTONE),count(s.helper().getCitizenData().getInventory(),Items.STRIPPED_SPRUCE_LOG),c.action);}
            s.test().assertTrue(++c.ticks<2600,"The capacity/return route failed to finish: "+c.action);
        }catch(Throwable failure){
            done=true;
            try{retainTrace(s,c);}catch(Throwable traceFailure){failure.addSuppressed(traceFailure);}
            throw failure instanceof RuntimeException r?r:new IllegalStateException(failure);
        }
        finally{if(done){ForesterOutputDeliveryGameTest.cleanup(s);}}
    }

    private static void assertPaid(Scene s,Control c){
        int total=count(s.stock().getInventory(),Items.STRIPPED_SPRUCE_LOG)+count(s.helper().getCitizenData().getInventory(),Items.STRIPPED_SPRUCE_LOG)
            +count(s.destination().getInventory(),Items.STRIPPED_SPRUCE_LOG)+count(c.hall.getInventory(),Items.STRIPPED_SPRUCE_LOG);
        s.test().assertTrue(total==5 && s.builder().getWorkOrder()==c.order && s.helper().getCitizenData().getJob()==c.job,"Conserve all five native paid items and original Builder order/job");
        var manager=s.colony().getRequestManager();
        if(count(s.destination().getInventory(),Items.STRIPPED_SPRUCE_LOG)<5){
            s.test().assertTrue(manager.getRequestForToken(c.child)!=null && manager.getRequestForToken(c.child).getState()==RequestState.IN_PROGRESS
                && manager.getRequestForToken(c.parent).getState()==RequestState.FOLLOWUP_IN_PROGRESS
                && manager.getRequestForToken(s.root()).getState()==RequestState.IN_PROGRESS,"All original native obligations stay pending until actual destination receipt");
        }
        s.test().assertTrue(manager.getRequestForToken(s.unrelated())!=null && manager.getRequestForToken(s.unrelated()).getState()==RequestState.IN_PROGRESS,"Leave the unrelated original native request pending");
    }

    private static void assertPickups(Scene s,Control c){
        var manager=s.colony().getRequestManager();
        for(var entry:c.pickupSnapshots.entrySet()){
            var request=manager.getRequestForToken(entry.getKey());
            s.test().assertTrue(request!=null && StandardFactoryController.getInstance().serializeTag(s.level().registryAccess(),request).equals(entry.getValue()),"Preserve exact native Pickup token, state, quantity, day, requester and graph");
            s.test().assertTrue(manager.getResolverForRequest(entry.getKey()).getId().equals(c.pickupResolvers.get(entry.getKey())),"Preserve actual native Pickup resolver ownership");
        }
    }

    private static void assertCleanupOwnership(Scene s,Control c)throws Exception{
        var manager=(IStandardRequestManager)s.colony().getRequestManager();
        var request=manager.getRequestForToken(c.componentClaim);
        var type=Class.forName("com.backwards.colonyautopilot.FoundingDeliveryRecovery");
        var allowance=type.getDeclaredMethod("capacityAllowance",IColony.class,ServerLevel.class,com.minecolonies.api.colony.buildings.IBuilding.class,TileEntityRack.class,int.class,ItemStack.class,String.class);allowance.setAccessible(true);
        var claimed=type.getDeclaredMethod("componentClaimed",List.class,ItemStack.class);claimed.setAccessible(true);
        var offered=new ItemStack(Items.COBBLESTONE,64);
        // These are declared native persistence/cleanup boundaries, set on a
        // real registered request, not a claim that they arise in this order.
        for(var state:List.of(RequestState.RESOLVED,RequestState.OVERRULED,RequestState.FINALIZING)){
            request.setState(manager,state);
            s.test().assertTrue(request.getState()==state && manager.getRequestForToken(c.componentClaim)==request
                && allowance.invoke(null,s.colony(),s.level(),s.forester(),s.stock(),0,offered,c.child.getIdentifier().toString())==null,
                "Native "+state+" output cleanup must still protect the offered component");
        }
        request.setState(manager,RequestState.IN_PROGRESS);
        // Delivery and Pickup request classes deliberately return no output
        // list. A registered native Stack really retains recorded deliveries.
        var recorded=s.builder().createRequest(s.builderWorker(),new com.minecolonies.api.colony.requestsystem.requestable.Stack(new ItemStack(Items.DIAMOND),1,1),false);
        var output=manager.getRequestForToken(recorded);output.addDelivery(offered.copy());
        s.test().assertTrue(!output.getDeliveries().isEmpty() && !output.hasParent(),"Use an actual native recorded-output leaf for the cleanup boundary");
        for(var state:List.of(RequestState.IN_PROGRESS,RequestState.RESOLVED,RequestState.OVERRULED,RequestState.FINALIZING,RequestState.CANCELLED,RequestState.FAILED)){
            output.setState(manager,state);
            s.test().assertTrue((boolean)claimed.invoke(null,List.of(output),offered),"Recorded native output must reserve its exact component in "+state+" even when its requestable does not match that item");
        }
        output.resetDeliveries();output.setState(manager,RequestState.CANCELLED);
        s.test().assertTrue(!(boolean)claimed.invoke(null,List.of(output),offered),"An actually empty cancelled cleanup no longer reserves that component");
        // The generic Pickup is not an item promise. Nonsettled states remain
        // a hold; only a sole Player/retry IN_PROGRESS leaf gets the exception.
        request.setState(manager,RequestState.CANCELLED);
        var token=s.forester().createRequest(new Pickup(5,s.colony().getDay(),32),true);
        var pickup=manager.getRequestForToken(token);
        s.test().assertTrue(allowance.invoke(null,s.colony(),s.level(),s.forester(),s.stock(),0,offered,c.child.getIdentifier().toString())!=null,"Healthy unassigned generic Pickup has enough remaining native surplus");
        for(var state:List.of(RequestState.RESOLVED,RequestState.OVERRULED,RequestState.FINALIZING)){
            pickup.setState(manager,state);
            s.test().assertTrue(allowance.invoke(null,s.colony(),s.level(),s.forester(),s.stock(),0,offered,c.child.getIdentifier().toString())==null,"Generic Pickup "+state+" is not an unowned surplus allowance");
        }
        pickup.addChild(recorded);output.setParent(token);
        for(var state:List.of(RequestState.CANCELLED,RequestState.FAILED)){
            pickup.setState(manager,state);
            s.test().assertTrue(allowance.invoke(null,s.colony(),s.level(),s.forester(),s.stock(),0,offered,c.child.getIdentifier().toString())==null,"Generic Pickup cleanup remains owned in "+state);
        }
        pickup.removeChildren(recorded);output.setParent(null);pickup.setState(manager,RequestState.IN_PROGRESS);request.setState(manager,RequestState.IN_PROGRESS);
        LogUtils.getLogger().info("[FORESTER CAPACITY] cleanup controls PASS component, recorded output and generic Pickup lifecycles; original child={} unchanged",c.child);
    }

    private static void takeover(Scene s,Control c){
        var warehouse=NativeStrategicGovernorGameTests.hut(s.test(),s.colony(),ModBlocks.blockHutWareHouse,s.forester().getID().south(16),"craftsmanship/storage/warehouse",2);
        var depot=NativeStrategicGovernorGameTests.hut(s.test(),s.colony(),ModBlocks.blockHutDeliveryman,s.forester().getID().south(12).west(8),"craftsmanship/storage/deliveryman",3);
        NativeStrategicGovernorGameTests.staff(s.test(),s.colony(),depot,depot.getModule(BuildingModules.COURIER_WORK),depot.getID().east());
        c.courier=depot.getAllAssignedCitizen().iterator().next();c.courier.setSaturation(20);HELD.add(c.courier.getEntity().orElseThrow().getUUID());
        s.test().assertTrue(warehouse.getModule(com.minecolonies.core.colony.buildings.modules.CourierAssignmentModule.class).assignCitizen(c.courier),"Commission a real native Courier route after capacity pickup");
        var token=receiver(s.scenario())?c.receiverPickup:c.pickup;
        var manager=s.colony().getRequestManager();manager.reassignRequest(token,List.of());
        s.test().assertTrue(!manager.getPlayerResolver().getAllAssignedRequests().contains(token) && !manager.getRetryingRequestResolver().getAllAssignedRequests().contains(token)
            && warehouse.getModule(BuildingModules.WAREHOUSE_REQUEST_QUEUE).getMutableRequestList().contains(token),"The same original Pickup must actually acquire a native Warehouse queue owner");
        for(var requestToken:c.pickupResolvers.keySet()){c.pickupResolvers.put(requestToken,manager.getResolverForRequest(requestToken).getId());}
        c.takenOver=true;
    }

    private static void fillHall(Scene s,Control c){
        for(int slot=s.scenario()==Scenario.CAPACITY_PARTIAL_HALL?1:0;slot<27;slot++){
            if(!c.hall.getInventory().getStackInSlot(slot).isEmpty()){continue;}
            var stack=c.hallReserve.getInventory().extractItem(slot,64,false);
            s.test().assertTrue(stack.is(Items.STONE) && stack.getCount()==64 && c.hall.getInventory().insertItem(slot,stack,false).isEmpty(),"Move finite paid blockers into Hall without changing any output or request");
        }
    }
    private static int occupied(TileEntityRack rack){int count=0;for(int i=0;i<rack.getInventory().getSlots();i++){if(!rack.getInventory().getStackInSlot(i).isEmpty()){count++;}}return count;}
    private static void unfillHall(Scene s,Control c){
        for(int slot=0;slot<27;slot++){
            if(!c.hall.getInventory().getStackInSlot(slot).is(Items.STONE)){continue;}
            var stack=c.hall.getInventory().extractItem(slot,64,false);
            s.test().assertTrue(stack.is(Items.STONE) && stack.getCount()==64 && c.hallReserve.getInventory().insertItem(slot,stack,false).isEmpty(),"Restore the same Hall blockers to their finite reserve");
        }
    }
    private static void finish(Scene s,Control c,String result)throws java.io.IOException{
        retainTrace(s,c);
        LogUtils.getLogger().info("[FORESTER CAPACITY] PASS {} originalRoot={} parent={} child={} ticks={} walked={} maxStep={} result={}",s.scenario(),s.root(),c.parent,c.child,c.ticks,c.walked,c.maxStep,result);
        s.test().succeed();
    }
    private static void retainTrace(Scene s,Control c)throws java.io.IOException{
        c.audit.finish();
        var report=java.nio.file.Path.of(System.getProperty("colonyautopilot.gameTestReport","founding.xml")).toAbsolutePath();
        var trace=report.resolveSibling(report.getFileName().toString().replaceFirst("\\.xml$","")+"-colony-"+s.colony().getID()+"-movement.tsv.gz");
        java.nio.file.Files.copy(trace,trace.resolveSibling(trace.getFileName().toString().replace("-movement.tsv.gz","-"+s.scenario()+"-movement.tsv.gz")),java.nio.file.StandardCopyOption.REPLACE_EXISTING);
    }
    static void cleanup(Scene s){var c=CONTROLS.remove(s.helper().getUUID());if(c!=null && c.courier!=null){HELD.remove(c.courier.getEntity().orElseThrow().getUUID());}}
    private static final class Control{
        final TileEntityRack sourceReserve,hallReserve,hall;TileEntityRack receiverReserve;
        final Map<IToken<?>,CompoundTag> pickupSnapshots=new java.util.HashMap<>();
        final Map<IToken<?>,IToken<?>> pickupResolvers=new java.util.HashMap<>();
        IToken<?> parent,child,componentClaim,pickup,receiverPickup;Object order,job;ICitizenData courier;FoundingMovementAudit audit;
        Vec3 last;int ticks,blockedTicks,receiverBlockedTicks,receiverHoldTick,seedTotal;double walked,maxStep,pickupWalk,receiverPickupWalk;String action;
        boolean picked,deposited,returned,forward,hallBlocked,hallRestored,takenOver,receiverPicked,receiverDeposited,receiverHallBlocked,receiverHallRestored,receiverGuardApplied;
        Control(TileEntityRack sourceReserve,TileEntityRack hallReserve,TileEntityRack hall){this.sourceReserve=sourceReserve;this.hallReserve=hallReserve;this.hall=hall;}
    }
}
