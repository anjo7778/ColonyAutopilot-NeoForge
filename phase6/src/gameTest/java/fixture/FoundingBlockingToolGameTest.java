// GPL-3.0. Finite native tool request and declared stock; not a complete autonomous settlement claim.
package fixture;

import com.backwards.colonyautopilot.ColonySettings;
import com.google.common.reflect.TypeToken;
import com.ldtteam.structurize.storage.StructurePacks;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.permissions.Action;
import com.minecolonies.api.colony.requestsystem.request.IRequest;
import com.minecolonies.api.colony.requestsystem.request.RequestState;
import com.minecolonies.api.colony.requestsystem.requestable.Tool;
import com.minecolonies.api.colony.requestsystem.requestable.deliveryman.Delivery;
import com.minecolonies.api.colony.workorders.WorkOrderType;
import com.minecolonies.api.crafting.ItemStorage;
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
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeType;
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

@GameTestHolder("colonyautopilot_blocking_tool")
@PrefixGameTestTemplate(false)
public final class FoundingBlockingToolGameTest {
    private static final String PARCEL="colonyautopilot:first_builder_parcel";
    private static final TypeToken<Tool> TOOL=TypeToken.of(Tool.class);
    private record Scene(GameTestHelper test,ServerLevel level,Colony colony,FakePlayer owner,IBuilding hall,
        BuildingBuilder builder,TileEntityRack rack,TileEntityRack destination,ICitizenData worker,
        AbstractEntityCitizen actor,WorkOrderBuilding order,IRequest<?> request,List<Runnable> cleanup,Runnable close){}

    @GameTest(template="colony",batch="blocking_tool_funded_choice",timeoutTicks=1600)
    public static void threePlanksAndElevenCobblePayTheAllowedNativeAxeBeforeFutureStations(GameTestHelper test){start(test,0);}

    @GameTest(template="colony",batch="blocking_tool_withdrawal",timeoutTicks=1600)
    public static void withdrawnAxeParcelReturnsToHallDespiteAnIdenticalReplacementRequest(GameTestHelper test){start(test,1);}

    @GameTest(template="colony",batch="blocking_tool_authority",timeoutTicks=400)
    public static void shortStockTierCustodyAndAuthorityCannotSpendTheEssentialToolBudget(GameTestHelper test){start(test,2);}

    @GameTest(template="colony",batch="blocking_tool_raw_only",timeoutTicks=1600)
    public static void anUnfundedNativeToolStillGathersRealTimberWithAnEmptyConstructionBill(GameTestHelper test){start(test,3);}

    private static void start(GameTestHelper test,int mode){
        if(StructurePacks.getStructurePack("Caledonia")==null){test.runAfterDelay(5,()->start(test,mode));return;}
        var level=test.getLevel();var at=test.absolutePos(new BlockPos(5,5,5));
        var owner=FakePlayerFactory.get(level,new GameProfile(UUID.randomUUID(),"BlockingToolFixture"));
        owner.setPos(Vec3.atBottomCenterOf(at));owner.setInvulnerable(true);level.addNewPlayer(owner);
        var colony=(Colony)IColonyManager.getInstance().createColony(level,at,owner,"Finite native blocking tool","Caledonia");
        test.assertTrue(colony!=null,"The finite native tool fixture must register");
        var tickets=new ArrayList<ChunkPos>();var cleanup=new ArrayList<Runnable>();var closed=new AtomicBoolean();
        Consumer<Boolean> closeResources=release->{
            if(!closed.compareAndSet(false,true)){return;}
            try{cleanup.forEach(Runnable::run);}
            finally{try{IColonyManager.getInstance().deleteColonyByWorld(colony.getID(),false,level);}
                finally{owner.discard();if(release){tickets.forEach(chunk->level.setChunkForced(chunk.x,chunk.z,false));}}}
        };
        Runnable close=()->closeResources.accept(true);
        test.testInfo.addListener(new GameTestListener(){
            @Override public void testStructureLoaded(GameTestInfo info){}
            @Override public void testPassed(GameTestInfo info,GameTestRunner runner){closeResources.accept(false);}
            @Override public void testFailed(GameTestInfo info,GameTestRunner runner){closeResources.accept(false);}
            @Override public void testAddedForRerun(GameTestInfo before,GameTestInfo after,GameTestRunner runner){closeResources.accept(false);}
        });
        test.runAtTickTime(mode==2?399:1599,()->{
            if(!closed.get()){close.run();test.fail("The finite blocking-tool fixture reached its cleanup boundary");}
        });
        try{
            NativeCoordinatedSiteGameTests.prepareGround(test,colony,at);
            for(int x=(at.getX()-32)>>4;x<=(at.getX()+32)>>4;x++)for(int z=(at.getZ()-32)>>4;z<=(at.getZ()+32)>>4;z++){
                if(level.setChunkForced(x,z,true)){tickets.add(new ChunkPos(x,z));}
            }
            for(var block:BlockPos.betweenClosed(at.offset(-24,0,-24),at.offset(24,4,24))){level.setBlockAndUpdate(block,Blocks.AIR.defaultBlockState());}
            for(var entry:Map.of("growth.enabled","false","production.enabled","false","autoupgrade.enabled","false",
                "providence.enabled","false","planning.realisticProgression","true","planning.hutProcurement","true",
                "planning.citizenWoodConversion","true","strategy.mode","auto","strategy.allowSpending","true").entrySet()){
                setting(test,colony,entry.getKey(),entry.getValue());
            }
            var arrivals=colony.getSettings().getSetting(BuildingTownHall.MOVE_IN);if(arrivals.getValue()){arrivals.trigger();}
            test.runAfterDelay(30,()->{
                try{
                    level.setDayTime(6000);
                    var hall=NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutTownHall,at,"fundamentals/townhall",0);
                    var builder=(BuildingBuilder)NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutBuilder,at.east(8),"fundamentals/builder",0);
                    NativeStrategicGovernorGameTests.staff(test,colony,builder,builder.getModule(WorkerBuildingModule.class),builder.getID().south(2));
                    var worker=builder.getAllAssignedCitizen().iterator().next();worker.setPaused(false);worker.setSaturation(20);
                    worker.getEntity().orElseThrow().setNoAi(true);clear(worker.getInventory());
                    var order=WorkOrderBuilding.create(WorkOrderType.BUILD,builder);colony.getWorkManager().addWorkOrder(order,true);
                    order.setClaimedBy(builder.getID());builder.setWorkOrder(order);
                    var bill=builder.getModule(BuildingModules.BUILDING_RESOURCES);bill.resetNeededResources();
                    bill.addNeededResource(new ItemStack(Items.COBBLESTONE),64);bill.addNeededResource(new ItemStack(Items.SPRUCE_PLANKS),8);
                    var rack=(TileEntityRack)level.getBlockEntity(at);var destination=(TileEntityRack)level.getBlockEntity(builder.getID());
                    clear(rack.getInventory());clear(destination.getInventory());
                    rack.getInventory().setStackInSlot(0,new ItemStack(Items.JUNGLE_PLANKS,3));
                    rack.getInventory().setStackInSlot(1,new ItemStack(Items.COBBLESTONE,11));
                    var table=at.east();level.setBlockAndUpdate(table,Blocks.CRAFTING_TABLE.defaultBlockState());
                    rack.getPersistentData().putLong("colonyautopilot:founding_table",table.asLong());
                    var start=at.north(2);var person=colony.getCitizenManager().createAndRegisterCivilianData();
                    colony.getCitizenManager().spawnOrCreateCivilian(person,level,List.of(start),true);
                    test.assertTrue(person.getEntity().isPresent(),"The finite forced window must permit a real helper spawn");
                    var actor=person.getEntity().orElseThrow();actor.setPersistenceRequired();person.setSaturation(20);
                    actor.setPos(Vec3.atBottomCenterOf(start));actor.setOnGround(true);clear(person.getInventory());
                    person.getInventory().setStackInSlot(0,new ItemStack(Items.WOODEN_PICKAXE));
                    ((EntityCitizen)actor).getCitizenAI().setTickRate(0);
                    var token=builder.createRequest(worker,new Tool(ModEquipmentTypes.axe.get(),0,1),false);
                    var request=colony.getRequestManager().getRequestForToken(token);
                    var scene=new Scene(test,level,colony,owner,hall,builder,rack,destination,worker,actor,order,request,cleanup,close);
                    setting(test,colony,"growth.enabled","true");assertPreconditions(scene);
                    if(mode==2){controls(scene);}else if(mode==3){rawOnly(scene);}else{journey(scene,mode==1);}
                }catch(Throwable failure){close.run();throw problem(failure);}
            });
        }catch(Throwable failure){close.run();throw problem(failure);}
    }

    private static void assertPreconditions(Scene s)throws Exception {
        var tool=(Tool)s.request().getRequest();
        s.test().assertTrue(s.builder().getBuildingLevel()==0 && s.builder().getWorkOrder()==s.order()
            && s.colony().getWorkManager().getWorkOrder(s.order().getID())==s.order()
            && s.builder().getID().equals(s.order().getClaimedBy()) && open(s.request())
            && s.builder().getOpenRequestsOfType(s.worker().getId(),TOOL).stream().anyMatch(r->r==s.request())
            && !s.worker().getJob().getAsyncRequests().contains(s.request().getId()) && s.request().getChildren().isEmpty()
            && tool.matches(new ItemStack(Items.WOODEN_AXE)) && tool.matches(new ItemStack(Items.STONE_AXE))
            && !(boolean)method("ToolIncidents","hasTool",ICitizenData.class,Tool.class).invoke(null,s.worker(),tool),
            "The original unbuilt Builder must own the real blocking native axe request accepting wooden and stone tiers");
        var sticks=CraftingInput.of(1,2,List.of(new ItemStack(Items.JUNGLE_PLANKS),new ItemStack(Items.JUNGLE_PLANKS)));
        var stickResult=s.level().getRecipeManager().getRecipeFor(RecipeType.CRAFTING,sticks,s.level()).orElseThrow().value().assemble(sticks,s.level().registryAccess());
        var axe=CraftingInput.of(2,3,List.of(new ItemStack(Items.COBBLESTONE),new ItemStack(Items.COBBLESTONE),
            new ItemStack(Items.COBBLESTONE),new ItemStack(Items.STICK),ItemStack.EMPTY,new ItemStack(Items.STICK)));
        var axeResult=s.level().getRecipeManager().getRecipeFor(RecipeType.CRAFTING,axe,s.level()).orElseThrow().value().assemble(axe,s.level().registryAccess());
        s.test().assertTrue(stickResult.is(Items.STICK) && stickResult.getCount()==4 && axeResult.is(Items.STONE_AXE)
            && axeResult.getCount()==1,"The actual registry must charge two planks for four sticks and three cobble/two sticks for one axe");
        var reserved=reserve(s);
        s.test().assertTrue(held(reserved,Items.COBBLESTONE)>0 && held(reserved,Items.JUNGLE_PLANKS)>0,
            "The same real wood-cutter/iron operating bill must retain physical ingredients before the native blocker is prioritized: "+reserved);
        LogUtils.getLogger().info("BLOCKING TOOL INITIAL order={} request={} tier=0..1 hallPlanks=3 hallCobble=11 reserved={} worker={} helper={}",
            s.order().getID(),s.request().getId(),reserved,s.worker().getId(),s.actor().getCitizenData().getId());
    }

    private static void journey(Scene s,boolean withdraw)throws Exception {
        var job=s.worker().getJob();var workerEntity=s.worker().getEntity().orElseThrow();var helper=s.actor().getCitizenData();
        var audit=FoundingMovementAudit.start(s.test(),s.colony(),true,withdraw?"blocking-tool-withdrawal":"blocking-tool-paid");
        s.cleanup().add(audit::finish);
        int[] ticks={0};boolean[] sawSticks={false},sawAxe={false},picked={false};IRequest<?>[] replacement={null};
        var actions=new ArrayList<String>();
        audit.onObservedTick(observed->{
            try{
                s.level().setDayTime(6000);s.colony().getPackageManager().getCloseSubscribers().add(s.owner());ticks[0]++;
                // An ordinary background review can finish a paid step after
                // the previous audit callback. Observe that stock before this
                // callback's explicit review consumes the next recipe/pickup.
                sawSticks[0]|=total(s,Items.STICK)==4;sawAxe[0]|=count(s.rack().getInventory(),Items.STONE_AXE)==1;
                if(ticks[0]%10==0){
                    String action=replacement[0]==null?supply(s):s.actor().getPersistentData().contains(PARCEL)?resume(s):null;
                    if(action!=null && (actions.isEmpty() || !actions.getLast().equals(action))){
                        actions.add(action);LogUtils.getLogger().info("BLOCKING TOOL ACTION withdraw={} tick={} action={} planks={} cobble={} sticks={} axes={} parcel={}",
                            withdraw,ticks[0],action,total(s,Items.JUNGLE_PLANKS),total(s,Items.COBBLESTONE),total(s,Items.STICK),total(s,Items.STONE_AXE),s.actor().getPersistentData().getCompound(PARCEL));
                    }
                }
                sawSticks[0]|=total(s,Items.STICK)==4;sawAxe[0]|=count(s.rack().getInventory(),Items.STONE_AXE)==1;
                s.test().assertTrue(s.worker().getJob()==job && s.worker().getEntity().orElse(null)==workerEntity
                    && s.worker().getWorkBuilding()==s.builder() && helper.getJob()==null && helper.getEntity().orElse(null)==s.actor()
                    && s.builder().getWorkOrder()==s.order() && s.colony().getCitizenManager().getCitizens().size()==2,
                    "Native employment, recipients, order and finite actor identities must survive crafting and delivery");
                s.test().assertTrue(total(s,Items.WOODEN_AXE)==0 && total(s,Items.STONE_PICKAXE)==0
                    && total(s,Items.FURNACE)==0 && total(s,Items.STONECUTTER)==0,
                    "The paid blocking axe must precede a helper pick or future station, without choosing the unfunded wooden axe: "+actions);
                if(count(helper.getInventory(),Items.STONE_AXE)>0){
                    var parcel=s.actor().getPersistentData().getCompound(PARCEL);
                    s.test().assertTrue(s.actor().getPersistentData().contains(PARCEL)
                        && parcel.getInt("order")==s.order().getID() && parcel.getLong("destination")==s.builder().getID().asLong()
                        && (open(s.request()) || replacement[0]!=null),
                        "The paid axe in a helper bag must remain a native Builder parcel, never personal helper equipment");
                    picked[0]=true;
                    if(withdraw && replacement[0]==null){
                        s.colony().getRequestManager().updateRequestState(s.request().getId(),RequestState.CANCELLED);
                        var next=s.builder().createRequest(s.worker(),new Tool(ModEquipmentTypes.axe.get(),0,1),false);
                        replacement[0]=s.colony().getRequestManager().getRequestForToken(next);
                        s.test().assertTrue(replacement[0]!=null && open(replacement[0]) && !next.equals(s.request().getId()),
                            "The control must create an identical live native request with a different token after withdrawal");
                    }
                }
                boolean delivered=count(s.destination().getInventory(),Items.STONE_AXE)+count(s.worker().getInventory(),Items.STONE_AXE)==1;
                boolean returned=withdraw && replacement[0]!=null && count(s.rack().getInventory(),Items.STONE_AXE)==1
                    && !s.actor().getPersistentData().contains(PARCEL);
                if(withdraw){s.test().assertTrue(!delivered,"A cancelled request's paid parcel must not serve the identical replacement token");}
                if((!withdraw && delivered && !open(s.request())) || returned){
                    LogUtils.getLogger().info("BLOCKING TOOL FINAL withdraw={} sawSticks={} sawHallAxe={} sawPickup={} planks={} cobble={} sticks={} axes={} helperAxes={} woodenPicks={}",
                        withdraw,sawSticks[0],sawAxe[0],picked[0],total(s,Items.JUNGLE_PLANKS),total(s,Items.COBBLESTONE),total(s,Items.STICK),
                        total(s,Items.STONE_AXE),count(helper.getInventory(),Items.STONE_AXE),total(s,Items.WOODEN_PICKAXE));
                    s.test().assertTrue(sawSticks[0] && sawAxe[0] && picked[0] && total(s,Items.JUNGLE_PLANKS)==1
                        && total(s,Items.COBBLESTONE)==8 && total(s,Items.STICK)==2 && total(s,Items.STONE_AXE)==1
                        && count(helper.getInventory(),Items.STONE_AXE)==0 && total(s,Items.WOODEN_PICKAXE)==1,
                        "The complete real payment must conserve one plank, eight cobble, two sticks and exactly one paid axe: "+actions);
                    if(withdraw){s.test().assertTrue(open(replacement[0]),"Returning the original parcel must leave the replacement request unresolved");}
                    LogUtils.getLogger().info("BLOCKING TOOL PASS withdraw={} ticks={} remainingPlanks=1 remainingCobble=8 remainingSticks=2 stoneAxes=1 actions={}",withdraw,ticks[0],actions);
                    s.close().run();s.test().succeed();return;
                }
                s.test().assertTrue(ticks[0]<1200,"The finite paid axe route must resolve within its declared native deadline: "+actions);
            }catch(Throwable failure){s.close().run();throw problem(failure);}
        });
    }

    private static void controls(Scene s)throws Exception {
        var manager=s.colony().getRequestManager();var initialReserve=reserve(s);
        s.rack().getInventory().setStackInSlot(0,new ItemStack(Items.JUNGLE_PLANKS));
        denied(s,"One plank cannot pay the complete axe plan");
        s.rack().getInventory().setStackInSlot(0,new ItemStack(Items.JUNGLE_PLANKS,3));
        var committed=s.builder().createRequest(new Delivery(s.hall().getLocation(),s.builder().getLocation(),new ItemStack(Items.COBBLESTONE,11),11),false);
        denied(s,"An independent native Hall delivery owns the otherwise funded cobble");manager.updateRequestState(committed,RequestState.CANCELLED);
        var table=s.hall().getID().east();s.level().setBlockAndUpdate(table,Blocks.AIR.defaultBlockState());
        s.rack().getInventory().setStackInSlot(4,new ItemStack(Items.OAK_PLANKS,4));
        var tableStock=s.builder().createRequest(new Delivery(s.hall().getLocation(),s.builder().getLocation(),new ItemStack(Items.OAK_PLANKS,4),4),false);
        denied(s,"A missing worktable cannot spend another native delivery's four oak planks while this axe is otherwise payable");
        s.test().assertTrue(s.level().isEmptyBlock(table) && total(s,Items.CRAFTING_TABLE)==0,
            "The essential tool lane must not bypass native stock ownership through worktable setup");
        manager.updateRequestState(tableStock,RequestState.CANCELLED);s.rack().getInventory().setStackInSlot(4,ItemStack.EMPTY);
        s.level().setBlockAndUpdate(table,Blocks.CRAFTING_TABLE.defaultBlockState());
        var delivery=s.builder().createRequest(new Delivery(s.hall().getLocation(),s.builder().getLocation(),new ItemStack(Items.STONE_AXE),1),false);
        var child=manager.getRequestForToken(delivery);s.request().addChild(delivery);child.setParent(s.request().getId());
        denied(s,"An accepted native delivery child owns the requested output");
        fullEntryDenied(s,"An accepted native child must also block legacy pickup and helper equipment");
        s.request().removeChildren(delivery);child.setParent(null);manager.updateRequestState(delivery,RequestState.CANCELLED);
        s.request().addDelivery(new ItemStack(Items.STONE_AXE));denied(s,"Recorded native output must not be duplicated");s.request().resetDeliveries();
        s.worker().setPaused(true);denied(s,"Paused recipient");fullEntryDenied(s,"Paused recipient must also block legacy pickup and helper equipment");s.worker().setPaused(false);
        s.order().setClaimedBy(s.hall().getID());fullEntryDenied(s,"Changed native claim must not reactivate legacy tool pickup");
        s.test().assertTrue(!s.builder().hasWorkOrder(),"The native Builder must release its assignment after the claim changes");
        // Native getWorkOrder clears workOrderId on a mismatched claim. Restore
        // both declared fixture authorities before testing unrelated controls;
        // no inventory, recipe output or completed request is reset here.
        s.order().setClaimedBy(s.builder().getID());s.builder().setWorkOrder(s.order());
        s.test().assertTrue(s.builder().getWorkOrder()==s.order() && s.colony().getWorkManager().getWorkOrder(s.order().getID())==s.order(),
            "Later controls must again observe the original registered native order and assignment");
        boolean governor=(boolean)method("GovernorSettings","enabled",IColony.class).invoke(null,s.colony());
        setting(s.test(),s.colony(),"strategy.enabled","true");setting(s.test(),s.colony(),"strategy.allowSpending","false");
        var category=Class.forName("com.backwards.colonyautopilot.StrategicPolicy$Category");
        var spending=java.util.Arrays.stream(category.getEnumConstants()).filter(value->value.toString().equals("SPENDING")).findFirst().orElseThrow();
        s.test().assertTrue(!(boolean)method("GovernorSettings","permits",IColony.class,category).invoke(null,s.colony(),spending),
            "The optional governor must actually deny spending before this authority control");
        denied(s,"Spending authority withdrawn");
        setting(s.test(),s.colony(),"strategy.allowSpending","true");
        setting(s.test(),s.colony(),"strategy.enabled",Boolean.toString(governor));
        var permissions=s.colony().getPermissions();var rank=permissions.getRankOwner();
        permissions.setPermission(rank,Action.OPEN_CONTAINER,false);denied(s,"Native container permission withdrawn");permissions.setPermission(rank,Action.OPEN_CONTAINER,true);
        manager.updateRequestState(s.request().getId(),RequestState.CANCELLED);denied(s,"Original native request cancelled");
        var maxWood=s.builder().createRequest(s.worker(),new Tool(ModEquipmentTypes.axe.get(),0,0),false);
        denied(s,"Maximum wooden tier cannot accept the otherwise funded stone axe");manager.updateRequestState(maxWood,RequestState.CANCELLED);
        var high=s.builder().createRequest(s.worker(),new Tool(ModEquipmentTypes.axe.get(),2,2),false);
        s.rack().getInventory().setStackInSlot(2,new ItemStack(Items.IRON_AXE));
        denied(s,"Higher native tier cannot bypass the real colony's tool progression");
        s.rack().getInventory().setStackInSlot(2,ItemStack.EMPTY);manager.updateRequestState(high,RequestState.CANCELLED);
        var async=s.builder().createRequest(s.worker(),new Tool(ModEquipmentTypes.axe.get(),0,1),true);
        s.test().assertTrue(s.worker().getJob().getAsyncRequests().contains(async),"The asynchronous control must really be native upkeep");
        denied(s,"Asynchronous upkeep has no blocking-tool priority");manager.updateRequestState(async,RequestState.CANCELLED);
        var currentReserve=reserve(s);
        LogUtils.getLogger().info("BLOCKING TOOL CONTROL FINAL initialReserve={} currentReserve={} planks={} cobble={} sticks={} stoneAxes={} stonePicks={} originalOrder={} currentOrder={} claim={} builder={} manual={} bill={}",
            initialReserve,currentReserve,total(s,Items.JUNGLE_PLANKS),total(s,Items.COBBLESTONE),total(s,Items.STICK),total(s,Items.STONE_AXE),total(s,Items.STONE_PICKAXE),
            s.order().getID(),s.builder().hasWorkOrder()?s.builder().getWorkOrder().getID():null,s.order().getClaimedBy(),s.builder().getID(),s.builder().getManualMode(),
            s.builder().getNeededResources().values().stream().map(line->line.getItemStack()+" amount="+line.getAmount()+" available="+line.getAvailable()+" delivering="+line.getAmountInDelivery()).toList());
        s.test().assertTrue(initialReserve.equals(currentReserve) && total(s,Items.JUNGLE_PLANKS)==3 && total(s,Items.COBBLESTONE)==11
            && total(s,Items.STICK)==0 && total(s,Items.STONE_AXE)==0,
            "With no live blocking request the original operating reserve and all declared stock must remain unchanged");
        LogUtils.getLogger().info("BLOCKING TOOL CONTROLS PASS shortStock tier custody permission cancelled async oldReserve={}",initialReserve);
        s.close().run();s.test().succeed();
    }

    private static void rawOnly(Scene s)throws Exception {
        // A separate finite starting stock: the actual native axe request is
        // the only demand, and one plank cannot fund its stick batch yet.
        s.builder().getModule(BuildingModules.BUILDING_RESOURCES).resetNeededResources();
        s.rack().getInventory().setStackInSlot(0,new ItemStack(Items.JUNGLE_PLANKS));
        var tree=s.hall().getID().west(12);
        s.level().setBlockAndUpdate(tree,Blocks.JUNGLE_LOG.defaultBlockState());
        s.level().setBlockAndUpdate(tree.above(),Blocks.JUNGLE_LOG.defaultBlockState());
        for(var leaf:BlockPos.betweenClosed(tree.offset(-1,2,-1),tree.offset(1,2,1))){
            s.level().setBlockAndUpdate(leaf,Blocks.JUNGLE_LEAVES.defaultBlockState().setValue(net.minecraft.world.level.block.LeavesBlock.DISTANCE,1));
        }
        var initial=supply(s);
        s.test().assertTrue(initial!=null && initial.startsWith("founding adult is walking ")
            && s.level().getBlockState(tree).is(Blocks.JUNGLE_LOG) && total(s,Items.JUNGLE_LOG)==0
            && total(s,Items.STICK)==0 && total(s,Items.STONE_AXE)==0 && s.builder().getNeededResources().isEmpty(),
            "An unfunded native tool alone must admit real raw gathering without paying or inventing stock at admission: "+initial);
        var audit=FoundingMovementAudit.start(s.test(),s.colony(),true,"blocking-tool-raw-only");s.cleanup().add(audit::finish);
        int[] ticks={0};String[] last={initial};
        audit.onObservedTick(observed->{
            try{
                s.level().setDayTime(6000);s.colony().getPackageManager().getCloseSubscribers().add(s.owner());ticks[0]++;
                if(s.level().isEmptyBlock(tree)){
                    s.test().assertTrue(s.level().getBlockState(tree.above()).is(Blocks.JUNGLE_LOG)
                        && total(s,Items.JUNGLE_LOG)==1 && total(s,Items.JUNGLE_PLANKS)==1 && total(s,Items.COBBLESTONE)==11
                        && total(s,Items.STICK)==0 && total(s,Items.STONE_AXE)==0 && open(s.request())
                        && s.builder().getWorkOrder()==s.order() && s.order().getClaimedBy().equals(s.builder().getID()),
                        "The empty bill's live native tool request must pay exactly one real trunk cut while preserving the original order and declared stock: "+last[0]);
                    LogUtils.getLogger().info("BLOCKING TOOL RAW ONLY PASS ticks={} nativeRequest={} paidLogs=1 declaredPlanks=1 declaredCobble=11",ticks[0],s.request().getId());
                    s.close().run();s.test().succeed();return;
                }
                if(ticks[0]%20==0){last[0]=supply(s);}
                s.test().assertTrue(ticks[0]<1200,"The native tool-only raw route must close within its finite deadline: "+last[0]);
            }catch(Throwable failure){s.close().run();throw problem(failure);}
        });
    }

    private static void fullEntryDenied(Scene s,String reason)throws Exception {
        // The ordinary log bill makes the helper want this very axe. Preserve
        // that real demand while verifying the full entry cannot claim it.
        var bill=s.builder().getModule(BuildingModules.BUILDING_RESOURCES);bill.resetNeededResources();
        bill.addNeededResource(new ItemStack(Items.OAK_LOG),1);
        s.rack().getInventory().setStackInSlot(3,new ItemStack(Items.STONE_AXE));
        var action=supply(s);
        LogUtils.getLogger().info("BLOCKING TOOL FULL ENTRY reason={} action={} planks={} cobble={} sticks={} stoneAxes={} hallAxes={} helperAxes={} stonePicks={} reserve={}",
            reason,action,total(s,Items.JUNGLE_PLANKS),total(s,Items.COBBLESTONE),total(s,Items.STICK),total(s,Items.STONE_AXE),
            count(s.rack().getInventory(),Items.STONE_AXE),count(s.actor().getCitizenData().getInventory(),Items.STONE_AXE),total(s,Items.STONE_PICKAXE),reserve(s));
        s.test().assertTrue(count(s.rack().getInventory(),Items.STONE_AXE)==1 && count(s.actor().getCitizenData().getInventory(),Items.STONE_AXE)==0
            && count(s.destination().getInventory(),Items.STONE_AXE)==0 && !s.actor().getPersistentData().contains(PARCEL),
            reason+": "+action);
        s.rack().getInventory().setStackInSlot(3,ItemStack.EMPTY);
        bill.resetNeededResources();bill.addNeededResource(new ItemStack(Items.COBBLESTONE),64);bill.addNeededResource(new ItemStack(Items.SPRUCE_PLANKS),8);
    }

    private static void denied(Scene s,String reason)throws Exception {
        var before=inventory(s,s.rack().getInventory());var bag=inventory(s,s.actor().getCitizenData().getInventory());
        var result=method("HutRecipeProcurement","supplyBlockingBuilderTool",IColony.class,ServerLevel.class,IBuilding.class,
            TileEntityRack.class,BuildingBuilder.class,AbstractEntityCitizen.class).invoke(null,s.colony(),s.level(),s.hall(),s.rack(),s.builder(),s.actor());
        LogUtils.getLogger().info("BLOCKING TOOL DENIED reason={} result={} planks={} cobble={} sticks={} stoneAxes={}",
            reason,result,total(s,Items.JUNGLE_PLANKS),total(s,Items.COBBLESTONE),total(s,Items.STICK),total(s,Items.STONE_AXE));
        s.test().assertTrue(before.equals(inventory(s,s.rack().getInventory())) && bag.equals(inventory(s,s.actor().getCitizenData().getInventory()))
            && !s.actor().getPersistentData().contains(PARCEL),reason+" must leave both physical inventories and the parcel untouched: "+result);
    }
    @SuppressWarnings("unchecked") private static Map<ItemStorage,Integer> reserve(Scene s)throws Exception {
        return (Map<ItemStorage,Integer>)method("HutRecipeProcurement","foundingOperatingReserve",IColony.class,ServerLevel.class,
            IBuilding.class,TileEntityRack.class,BuildingBuilder.class,AbstractEntityCitizen.class,List.class)
            .invoke(null,s.colony(),s.level(),s.hall(),s.rack(),s.builder(),s.actor(),List.of(new ItemStack(Items.WOODEN_AXE),new ItemStack(Items.COBBLESTONE,64),new ItemStack(Items.SPRUCE_PLANKS,8)));
    }
    private static int held(Map<ItemStorage,Integer> reserve,Item item){return reserve.entrySet().stream().filter(e->e.getKey().getItemStack().is(item)).mapToInt(Map.Entry::getValue).sum();}
    private static String supply(Scene s)throws Exception {
        for(var key:List.of("colonyautopilot:next_forage","colonyautopilot:next_specialist_tools","colonyautopilot:next_paid_field")){
            s.rack().getPersistentData().putLong(key,s.level().getGameTime()+80);
        }
        return (String)method("HutRecipeProcurement","supplyFirstBuilder",IColony.class,ServerLevel.class).invoke(null,s.colony(),s.level());
    }
    private static String resume(Scene s)throws Exception {return (String)method("HutRecipeProcurement","resumeParcel",IColony.class,
        ServerLevel.class,AbstractEntityCitizen.class,IBuilding.class).invoke(null,s.colony(),s.level(),s.actor(),s.hall());}
    private static boolean open(IRequest<?> request){return request!=null && !List.of(RequestState.COMPLETED,RequestState.OVERRULED,
        RequestState.RECEIVED,RequestState.FINALIZING,RequestState.CANCELLED,RequestState.FAILED).contains(request.getState());}
    private static List<net.minecraft.nbt.Tag> inventory(Scene s,IItemHandler handler){var result=new ArrayList<net.minecraft.nbt.Tag>();
        for(int slot=0;slot<handler.getSlots();slot++){var item=handler.getStackInSlot(slot);result.add(item.isEmpty()?new net.minecraft.nbt.CompoundTag():item.save(s.level().registryAccess()));}return List.copyOf(result);}
    private static int total(Scene s,Item item){return count(s.rack().getInventory(),item)+count(s.destination().getInventory(),item)
        +s.colony().getCitizenManager().getCitizens().stream().mapToInt(citizen->count(citizen.getInventory(),item)).sum();}
    private static int count(IItemHandler inventory,Item item){int count=0;for(int slot=0;slot<inventory.getSlots();slot++){
        var stack=inventory.getStackInSlot(slot);if(stack.is(item)){count+=stack.getCount();}}return count;}
    private static void clear(IItemHandlerModifiable inventory){for(int slot=0;slot<inventory.getSlots();slot++){inventory.setStackInSlot(slot,ItemStack.EMPTY);}}
    private static Method method(String type,String name,Class<?>...parameters)throws Exception {var result=Class.forName("com.backwards.colonyautopilot."+type).getDeclaredMethod(name,parameters);result.setAccessible(true);return result;}
    private static void setting(GameTestHelper test,IColony colony,String key,String value){test.assertTrue(ColonySettings.set(colony,ColonySettings.key(key),value,"GameTest",false)==null,"Invalid fixture setting: "+key);}
    private static RuntimeException problem(Throwable failure){var cause=failure;while(cause.getCause()!=null && cause.getCause()!=cause){cause=cause.getCause();}
        LogUtils.getLogger().error("BLOCKING TOOL fixture failure: {}",cause.toString(),failure);return cause instanceof RuntimeException runtime?runtime:new IllegalStateException(cause);}
}
