// Colony Autopilot - GPL-3.0. Finite collected stock and native Courier admission; no predictive gathering.
package fixture;

import com.backwards.colonyautopilot.ColonySettings;
import com.google.common.reflect.TypeToken;
import com.ldtteam.structurize.storage.StructurePacks;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.buildings.HiringMode;
import com.minecolonies.api.colony.requestsystem.request.IRequest;
import com.minecolonies.api.colony.requestsystem.request.RequestState;
import com.minecolonies.api.colony.requestsystem.requestable.deliveryman.Delivery;
import com.minecolonies.api.colony.requestsystem.requestable.deliveryman.Pickup;
import com.minecolonies.core.colony.Colony;
import com.minecolonies.core.colony.buildings.modules.BuildingModules;
import com.minecolonies.core.colony.buildings.modules.CourierAssignmentModule;
import com.minecolonies.core.colony.jobs.JobDeliveryman;
import com.minecolonies.core.entity.ai.workers.service.EntityAIWorkDeliveryman;
import com.minecolonies.core.tileentities.TileEntityRack;
import com.mojang.authlib.GameProfile;
import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestInfo;
import net.minecraft.gametest.framework.GameTestListener;
import net.minecraft.gametest.framework.GameTestRunner;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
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

@GameTestHolder("colonyautopilot_stock_pickup")
@PrefixGameTestTemplate(false)
public final class StockPolicyPickupGameTest {
    /** This first control proves real request admission, before any actor ticks or item transfer. */
    @GameTest(template="colony",batch="stock_existing_raw_pickup",timeoutTicks=600)
    public static void policyRequestsNativePickupOfCollectedLogsEvenAtPhysicalMaximum(GameTestHelper test){
        run(test,0);
    }

    @GameTest(template="colony",batch="stock_pickup_authority",timeoutTicks=600)
    public static void policyPickupHonorsSpendingManualProtectionClaimsAndStorage(GameTestHelper test){run(test,1);}

    @GameTest(template="colony",batch="stock_pickup_native_transport",timeoutTicks=2400)
    public static void nativeCourierMovesOnlyThePolicyDeficitAndCanReplenishAgain(GameTestHelper test){run(test,2);}

    @GameTest(template="colony",batch="stock_pickup_partial_withdrawal",timeoutTicks=2400)
    public static void partialPickupKeepsItsNativeRootAcrossNbtAndPolicyWithdrawal(GameTestHelper test){run(test,3);}

    @GameTest(template="colony",batch="stock_pickup_native_keep",timeoutTicks=2400)
    public static void collectedSaplingPickupRetainsTheForestersNativeMinimum(GameTestHelper test){run(test,4);}

    private static void run(GameTestHelper test,int mode){
        if(StructurePacks.getStructurePack("Caledonia")==null){
            test.runAfterDelay(5,()->run(test,mode));return;
        }
        var level=test.getLevel();var at=test.absolutePos(new BlockPos(5,5,5));
        var owner=FakePlayerFactory.get(level,new GameProfile(UUID.randomUUID(),"StockPickupFixture"));
        owner.setPos(Vec3.atBottomCenterOf(at));owner.setInvulnerable(true);level.addNewPlayer(owner);
        var colony=(Colony)IColonyManager.getInstance().createColony(level,at,owner,"Collected stock pickup","Caledonia");
        test.assertTrue(colony!=null,"The native stock fixture colony must register");
        var tickets=new ArrayList<ChunkPos>();var closed=new AtomicBoolean();
        java.util.function.Consumer<Boolean> cleanup=releaseTickets->{
            if(!closed.compareAndSet(false,true)){return;}
            try{IColonyManager.getInstance().deleteColonyByWorld(colony.getID(),false,level);}
            finally{
                owner.discard();
                if(releaseTickets){tickets.forEach(chunk->level.setChunkForced(chunk.x,chunk.z,false));}
            }
        };
        Runnable close=()->cleanup.accept(true);
        test.testInfo.addListener(new GameTestListener(){
            @Override public void testStructureLoaded(GameTestInfo info){}
            @Override public void testPassed(GameTestInfo info,GameTestRunner runner){cleanup.accept(false);}
            @Override public void testFailed(GameTestInfo info,GameTestRunner runner){cleanup.accept(false);}
            @Override public void testAddedForRerun(GameTestInfo before,GameTestInfo after,GameTestRunner runner){cleanup.accept(false);}
        });
        test.runAtTickTime(mode>=2?2399:599,()->{if(!closed.get()){close.run();test.fail("The finite stock fixture reached its cleanup deadline");}});
        try{
            NativeCoordinatedSiteGameTests.prepareGround(test,colony,at);
            for(int x=(at.getX()-32)>>4;x<=(at.getX()+32)>>4;x++)for(int z=(at.getZ()-32)>>4;z<=(at.getZ()+32)>>4;z++){
                if(level.setChunkForced(x,z,true)){tickets.add(new ChunkPos(x,z));}
            }
            for(var pos:BlockPos.betweenClosed(at.offset(-28,0,-28),at.offset(28,5,28))){level.setBlockAndUpdate(pos,Blocks.AIR.defaultBlockState());}
            for(var setting:Map.ofEntries(Map.entry("growth.enabled","false"),Map.entry("autoupgrade.enabled","false"),
                Map.entry("providence.enabled","false"),Map.entry("research.autoResearch","false"),
                Map.entry("production.enabled","true"),Map.entry("workshops.warehouseStock","false"),
                Map.entry("workshops.teachRecipes","false"),Map.entry("strategy.enabled","true"),
                Map.entry("strategy.mode","auto"),Map.entry("strategy.allowSpending","true")).entrySet()){
                setting(test,colony,setting.getKey(),setting.getValue());
            }
            test.runAfterDelay(30,()->{
                try{
                    level.setDayTime(6000);
                    var hall=NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutTownHall,at,"fundamentals/townhall",1);
                    var arrival=colony.getSettings().getSetting(com.minecolonies.core.colony.buildings.workerbuildings.BuildingTownHall.MOVE_IN);
                    if(arrival.getValue()){arrival.trigger();}
                    var forester=NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutLumberjack,at.west(16),"fundamentals/lumberjack",1);
                    var warehouse=NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutWareHouse,at.east(16),"craftsmanship/storage/warehouse",1);
                    var courierHut=NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutDeliveryman,at.south(16),"craftsmanship/storage/deliveryman",1);
                    NativeStrategicGovernorGameTests.staff(test,colony,forester,forester.getModule(BuildingModules.FORESTER_WORK),forester.getID().south(2));
                    NativeStrategicGovernorGameTests.staff(test,colony,courierHut,courierHut.getModule(BuildingModules.COURIER_WORK),
                        mode==3?forester.getID().south(2):courierHut.getID().north(2));
                    var courier=courierHut.getAllAssignedCitizen().iterator().next();
                    var links=warehouse.getModule(CourierAssignmentModule.class);links.setHiringMode(HiringMode.AUTO);
                    test.assertTrue(links.assignCitizen(courier),"The real Courier must belong to the receiving native Warehouse");
                    for(var person:colony.getCitizenManager().getCitizens()){
                        person.setSaturation(20);clear(person.getInventory());person.getEntity().orElseThrow().setNoAi(true);
                    }
                    var source=(TileEntityRack)level.getBlockEntity(forester.getID());clear(source.getInventory());
                    clear(((TileEntityRack)level.getBlockEntity(hall.getID())).getInventory());
                    clear(((TileEntityRack)level.getBlockEntity(warehouse.getID())).getInventory());
                    clear(((TileEntityRack)level.getBlockEntity(courierHut.getID())).getInventory());
                    var rackPos=warehouse.getID().north(2);level.setBlockAndUpdate(rackPos,ModBlocks.blockRack.defaultBlockState());
                    warehouse.registerBlockPosition(level.getBlockState(rackPos),rackPos,level);
                    var receiving=(TileEntityRack)level.getBlockEntity(rackPos);clear(receiving.getInventory());
                    var item=mode==4?Items.OAK_SAPLING:Items.OAK_LOG;
                    int declared=mode==4?68:12;int expected=mode==4?4:8;
                    source.getInventory().setStackInSlot(0,new ItemStack(item,mode==3?4:mode==4?64:12));
                    if(mode==3||mode==4){source.getInventory().setStackInSlot(1,new ItemStack(item,mode==4?4:8));}
                    var retained=new ArrayList<com.minecolonies.api.crafting.ItemStorage>();
                    int nativeExport=EntityAIWorkDeliveryman.workerRequiresItem(forester,source.getInventory().getStackInSlot(0),retained);
                    if(mode==3||mode==4){nativeExport+=EntityAIWorkDeliveryman.workerRequiresItem(forester,source.getInventory().getStackInSlot(1),retained);}
                    test.assertTrue(forester.getPickUpPriority()>0 && nativeExport==(mode==4?4:12),
                        "The declared collected stock must expose exactly its real native surplus; actual="+nativeExport);
                    var command=new com.mojang.brigadier.CommandDispatcher<net.minecraft.commands.CommandSourceStack>();
                    @SuppressWarnings("unchecked")
                    var stock=(com.mojang.brigadier.builder.LiteralArgumentBuilder<net.minecraft.commands.CommandSourceStack>)
                        method("StockPolicyCommands","register").invoke(null);
                    command.register(net.minecraft.commands.Commands.literal("colonyautopilot").then(stock));
                    test.assertTrue(command.execute("colonyautopilot stock set raw_buffer "+BuiltInRegistries.ITEM.getKey(item)+" 4 8 "+declared,
                        level.getServer().createCommandSourceStack().withLevel(level).withPosition(Vec3.atCenterOf(at)).withPermission(4))==1,
                        "The finite raw-stock policy must be registered through its actual command");
                    var economyField=Class.forName("com.backwards.colonyautopilot.HutRecipeProcurement").getDeclaredField("economy");
                    economyField.setAccessible(true);var economy=economyField.get(null);
                    var evaluate=method("ColonyEconomy","evaluate",IColony.class);
                    test.assertTrue(pickups(forester).isEmpty(),"No prior native Pickup may mask the policy's admission");
                    if(mode==1){admissionControls(test,colony,hall,forester,warehouse,source,economy,evaluate);}
                    evaluate.invoke(economy,colony);
                    var requests=pickups(forester);
                    test.assertTrue(requests.size()==1,
                        "An active raw-stock policy must request native Pickup of already collected exportable logs even when physical stock equals its maximum; actual pickups="+requests.size());
                    var root=requests.getFirst();var pickup=(Pickup)root.getRequest();
                    test.assertTrue(root.getRequester().getLocation().equals(forester.getLocation()) && !root.hasParent()
                            && pickup.getQuantity()==expected && pickup.getPriority()==forester.getPickUpPriority(),
                        "The policy must submit one native source-owned Pickup for the observed deficit/surplus at its ordinary priority");
                    evaluate.invoke(economy,colony);
                    test.assertTrue(pickups(forester).size()==1 && pickups(forester).getFirst()==root
                            && count(source.getInventory(),item)==declared && count(receiving.getInventory(),item)==0
                            && count(courier.getInventory(),item)==0,
                        "Repeated planning must retain the exact native Pickup and leave real transfer to the Courier");
                    if(mode>=2){
                        if(mode==3){partialWithdrawal(test,colony,hall,forester,warehouse,source,courier,root,economy,evaluate,command);}
                        courier.getEntity().orElseThrow().setNoAi(false);
                        watchTransport(test,colony,forester,warehouse,source,courier,root,item,declared,mode==3?4:expected,mode,
                            economy,evaluate,close,closed,0);
                        return;
                    }
                    LogUtils.getLogger().info("STOCK RAW PICKUP ADMISSION PASS source={} warehouse={} nativePickup={} declaredLogs=12 deficit=8 physicalMaximum=12 sourceUnchanged=true",
                        forester.getID(),warehouse.getID(),root.getId());
                    close.run();test.succeed();
                }catch(Throwable failure){close.run();throw failure(failure);}
            });
        }catch(Throwable failure){close.run();throw failure(failure);}
    }

    private static void admissionControls(GameTestHelper test,IColony colony,IBuilding hall,IBuilding source,IBuilding warehouse,
        TileEntityRack rack,Object economy,Method evaluate)throws Exception{
        setting(test,colony,"strategy.allowSpending","false");
        noPickup(test,colony,source,rack,economy,evaluate,"Spending withdrawal");
        setting(test,colony,"strategy.allowSpending","true");
        int priority=source.getPickUpPriority();source.alterPickUpPriority(-priority);
        noPickup(test,colony,source,rack,economy,evaluate,"Native Never-pickup preference");
        source.alterPickUpPriority(priority);
        var seat=source.getModule(BuildingModules.FORESTER_WORK);var hiring=seat.getHiringMode();seat.setHiringMode(HiringMode.MANUAL);
        noPickup(test,colony,source,rack,economy,evaluate,"Manual supplier employment");seat.setHiringMode(hiring);
        protect(colony,source,true);noPickup(test,colony,source,rack,economy,evaluate,"Protected supplier");protect(colony,source,false);
        protect(colony,warehouse,true);noPickup(test,colony,source,rack,economy,evaluate,"Protected native Warehouse");protect(colony,warehouse,false);
        for(var pos:warehouse.getContainers()){
            var inventory=((TileEntityRack)colony.getWorld().getBlockEntity(pos)).getInventory();
            for(int slot=0;slot<inventory.getSlots();slot++){inventory.setStackInSlot(slot,new ItemStack(Items.DIRT,64));}
        }
        noPickup(test,colony,source,rack,economy,evaluate,"Full native receiving storage");
        for(var pos:warehouse.getContainers()){clear(((TileEntityRack)colony.getWorld().getBlockEntity(pos)).getInventory());}
        var token=source.createRequest(new Delivery(source.getLocation(),hall.getLocation(),new ItemStack(Items.OAK_LOG),source.getPickUpPriority()),true);
        var promised=colony.getRequestManager().getRequestForToken(token);
        noPickup(test,colony,source,rack,economy,evaluate,"Existing native output promise");
        test.assertTrue(colony.getRequestManager().getRequestForToken(token)==promised,"Stock policy must preserve the exact older native output request");
        colony.getRequestManager().updateRequestState(token,RequestState.CANCELLED);
        test.assertTrue(source.createPickupRequest(3,false),"The fixture must create a genuine earlier generic Pickup");
        var generic=pickups(source).getFirst();evaluate.invoke(economy,colony);
        test.assertTrue(pickups(source).size()==1 && pickups(source).getFirst()==generic && ((Pickup)generic.getRequest()).getQuantity()==3
                && count(rack.getInventory(),Items.OAK_LOG)==12 && rack.getPersistentData().getCompound("colonyautopilot:stock_policy_pickup").isEmpty(),
            "Existing generic Pickup must retain its exact owner, estimate and ordinary semantics");
        colony.getRequestManager().updateRequestState(generic.getId(),RequestState.CANCELLED);
    }

    private static void noPickup(GameTestHelper test,IColony colony,IBuilding source,TileEntityRack rack,Object economy,Method evaluate,String guard)throws Exception{
        evaluate.invoke(economy,colony);
        test.assertTrue(pickups(source).isEmpty() && count(rack.getInventory(),Items.OAK_LOG)==12,guard+" must hold the optional stock Pickup and preserve paid logs");
    }

    private static void partialWithdrawal(GameTestHelper test,IColony colony,IBuilding hall,IBuilding source,IBuilding warehouse,
        TileEntityRack rack,ICitizenData courier,IRequest<?> root,Object economy,Method evaluate,
        com.mojang.brigadier.CommandDispatcher<net.minecraft.commands.CommandSourceStack> command)throws Exception{
        var job=(JobDeliveryman)courier.getJob();if(job.getWorkerAI()==null){job.createAI();}
        test.assertTrue(job.getCurrentTask()==root && courier.getEntity().orElseThrow().blockPosition().distManhattan(source.getID())<=3,
            "The actual native Courier must own this Pickup and start beside the declared source");
        var pickup=EntityAIWorkDeliveryman.class.getDeclaredMethod("pickupFromBuilding",IBuilding.class);pickup.setAccessible(true);
        // Invoke the native slot action once, with a real queued root and nearby
        // actor. The remainder of the trip and dump run through ordinary AI.
        pickup.invoke(job.getWorkerAI(),source);
        var key="colonyautopilot:stock_policy_pickup";var before=rack.getPersistentData().getCompound(key).copy();
        test.assertTrue(count(rack.getInventory(),Items.OAK_LOG)==8 && count(courier.getInventory(),Items.OAK_LOG)==4
                && before.getInt("remaining")==4 && before.getString("request").equals(root.getId().getIdentifier().toString()),
            "A real partial native extraction must charge only its four returned logs against the original eight-log budget");
        method("StockPolicyPickup","extracted",JobDeliveryman.class,IBuilding.class,ItemStack.class,boolean.class)
            .invoke(null,job,source,new ItemStack(Items.OAK_LOG,2),true);
        test.assertTrue(rack.getPersistentData().getCompound(key).equals(before),"A simulated extraction must not spend any persisted budget");
        var saved=rack.saveWithFullMetadata(test.getLevel().registryAccess());rack.getPersistentData().remove(key);
        rack.loadWithComponents(saved,test.getLevel().registryAccess());
        test.assertTrue(rack.getPersistentData().getCompound(key).equals(before),"Native rack NBT must restore exact token, item and partial budget");
        evaluate.invoke(economy,colony);
        test.assertTrue(pickups(source).size()==1 && pickups(source).getFirst()==root && rack.getPersistentData().getCompound(key).equals(before),
            "Partial carried stock and remaining budget must prevent a duplicate Pickup after NBT restore");
        var claim=source.createRequest(new Delivery(source.getLocation(),hall.getLocation(),new ItemStack(Items.OAK_LOG),source.getPickUpPriority()),true);
        pickup.invoke(job.getWorkerAI(),source);
        test.assertTrue(count(rack.getInventory(),Items.OAK_LOG)==8 && count(courier.getInventory(),Items.OAK_LOG)==4
                && rack.getPersistentData().getCompound(key).equals(before),"A later native output claim must stop further extraction without rewriting the original Pickup");
        colony.getRequestManager().updateRequestState(claim,RequestState.CANCELLED);
        setting(test,colony,"strategy.allowSpending","false");pickup.invoke(job.getWorkerAI(),source);
        test.assertTrue(count(rack.getInventory(),Items.OAK_LOG)==8 && rack.getPersistentData().getCompound(key).equals(before),
            "Spending withdrawal must stop new extraction while preserving the paid Courier cargo");
        setting(test,colony,"strategy.allowSpending","true");
        test.assertTrue(command.execute("colonyautopilot stock remove raw_buffer",test.getLevel().getServer().createCommandSourceStack()
            .withLevel(test.getLevel()).withPosition(Vec3.atCenterOf(hall.getID())).withPermission(4))==1,"The actual policy removal command must withdraw further pickup authority");
        pickup.invoke(job.getWorkerAI(),source);
        test.assertTrue(count(rack.getInventory(),Items.OAK_LOG)==8 && count(courier.getInventory(),Items.OAK_LOG)==4
                && rack.getPersistentData().getCompound(key).equals(before) && job.getCurrentTask()==root,
            "Removing the policy must retain both the exact native root and its already-carried four logs, without new extraction");
    }

    private static void watchTransport(GameTestHelper test,IColony colony,IBuilding source,IBuilding warehouse,TileEntityRack rack,
        ICitizenData courier,IRequest<?> root,Item item,int declared,int expected,int mode,Object economy,Method evaluate,
        Runnable close,AtomicBoolean closed,int elapsed){
        if(closed.get()){return;}
        try{
            int stored=warehouseCount(colony,warehouse,item);int remaining=count(rack.getInventory(),item);int bag=count(courier.getInventory(),item);
            test.assertTrue(stored+remaining+bag==declared,"Native policy transport must conserve all declared real stock; stored="+stored+", source="+remaining+", courier="+bag);
            test.assertTrue(stored<=expected && bag<=expected,"Native policy extraction may not exceed the declared deficit/surplus limit");
            if(stored==expected && remaining==declared-expected && bag==0){
                test.assertTrue(pickups(source).isEmpty(),"The native Courier must close its original Pickup through its own completion path");
                evaluate.invoke(economy,colony);
                test.assertTrue(pickups(source).isEmpty(),"Completed native transfer must not schedule a duplicate optional Pickup");
                if(mode==2){
                    for(var pos:warehouse.getContainers()){clear(((TileEntityRack)colony.getWorld().getBlockEntity(pos)).getInventory());}
                    // Explicit fixture consumption of the eight delivered logs
                    // starts a second finite cycle; no replacement stock is added.
                    courier.getEntity().orElseThrow().setNoAi(true);
                    test.runAfterDelay(5,()->{
                        try{
                            evaluate.invoke(economy,colony);
                            test.assertTrue(pickups(source).size()==1 && pickups(source).getFirst()!=root
                                    && ((Pickup)pickups(source).getFirst().getRequest()).getQuantity()==4 && count(rack.getInventory(),item)==4,
                                "After actual delivery and declared consumption, a new native Pickup must claim only the four remaining collected logs");
                            transportPassed(test,mode,item,declared,expected,remaining,root,elapsed,close);
                        }catch(Throwable failure){close.run();throw failure(failure);}
                    });
                    return;
                }
                transportPassed(test,mode,item,declared,expected,remaining,root,elapsed,close);return;
            }
            if(elapsed>=2100){
                var job=(JobDeliveryman)courier.getJob();
                test.fail("Native stock transfer did not finish: mode="+mode+", warehouse="+stored+", source="+remaining+", courier="+bag
                    +", position="+courier.getEntity().orElseThrow().blockPosition()+", state="+job.getWorkerAI().getState()+", requestState="+root.getState()
                    +", ownership="+rack.getPersistentData().getCompound("colonyautopilot:stock_policy_pickup"));
            }
            test.runAfterDelay(5,()->watchTransport(test,colony,source,warehouse,rack,courier,root,item,declared,expected,mode,economy,evaluate,close,closed,elapsed+5));
        }catch(Throwable failure){close.run();throw failure(failure);}
    }

    private static void transportPassed(GameTestHelper test,int mode,Item item,int declared,int expected,int remaining,
        IRequest<?> root,int elapsed,Runnable close){
        LogUtils.getLogger().info("STOCK RAW PICKUP TRANSPORT PASS mode={} item={} declared={} nativeDelivered={} sourceRemaining={} nativeRoot={} elapsed={} noSyntheticOutput=true",
            mode,BuiltInRegistries.ITEM.getKey(item),declared,expected,remaining,root.getId(),elapsed);
        close.run();test.succeed();
    }

    private static int warehouseCount(IColony colony,IBuilding warehouse,Item item){return warehouse.getContainers().stream().distinct()
        .map(colony.getWorld()::getBlockEntity).filter(TileEntityRack.class::isInstance).map(TileEntityRack.class::cast)
        .mapToInt(rack->count(rack.getInventory(),item)).sum();}
    private static void protect(IColony colony,IBuilding building,boolean value)throws Exception{
        method("DashboardSiteSettings","setBuilding",IColony.class,BlockPos.class,ResourceLocation.class,boolean.class)
            .invoke(null,colony,building.getID(),BuiltInRegistries.BLOCK.getKey(building.getBuildingType().getBuildingBlock()),value);
    }

    private static RuntimeException failure(Throwable failure){
        while(failure instanceof java.lang.reflect.InvocationTargetException && failure.getCause()!=null){failure=failure.getCause();}
        LogUtils.getLogger().error("Finite native stock-pickup fixture failed",failure);
        return failure instanceof RuntimeException runtime?runtime:new IllegalStateException(failure.getMessage(),failure);
    }

    private static List<IRequest<?>> pickups(IBuilding source){
        return source.getOpenRequestsByRequestableType().getOrDefault(TypeToken.of(Pickup.class),List.of()).stream()
            .map(source.getColony().getRequestManager()::getRequestForToken).filter(java.util.Objects::nonNull).toList();
    }
    private static int count(IItemHandler inventory,Item item){int total=0;for(int slot=0;slot<inventory.getSlots();slot++){
        if(inventory.getStackInSlot(slot).is(item)){total+=inventory.getStackInSlot(slot).getCount();}}return total;}
    private static void clear(IItemHandlerModifiable inventory){for(int slot=0;slot<inventory.getSlots();slot++){inventory.setStackInSlot(slot,ItemStack.EMPTY);}}
    private static Method method(String type,String name,Class<?>...arguments)throws Exception{
        var method=Class.forName("com.backwards.colonyautopilot."+type).getDeclaredMethod(name,arguments);method.setAccessible(true);return method;}
    private static void setting(GameTestHelper test,IColony colony,String key,String value){test.assertTrue(
        ColonySettings.set(colony,ColonySettings.key(key),value,"GameTest",false)==null,"Invalid stock fixture setting: "+key);}
}
