// GPL-3.0. Finite declared tools, stock, tree and huts; not an autonomous Town Hall-only growth claim.
package fixture;

import com.backwards.colonyautopilot.ColonySettings;
import com.ldtteam.structurize.storage.StructurePacks;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.permissions.Action;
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
import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestInfo;
import net.minecraft.gametest.framework.GameTestListener;
import net.minecraft.gametest.framework.GameTestRunner;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.IItemHandlerModifiable;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

@GameTestHolder("colonyautopilot_operating_inputs")
@PrefixGameTestTemplate(false)
public final class FoundingOperatingInputsGameTest {
    private static final String PARCEL="colonyautopilot:first_builder_parcel";
    private static final String DEMAND="colonyautopilot:founding_iron_demand";
    private record Scene(GameTestHelper test,ServerLevel level,Colony colony,FakePlayer owner,IBuilding hall,
        BuildingBuilder builder,TileEntityRack rack,TileEntityRack destination,AbstractEntityCitizen actor,
        WorkOrderBuilding order,BlockPos tree,ItemStack woodenPick,List<ChunkPos> tickets,AtomicBoolean closed,
        List<Runnable> cleanup,Runnable close){}

    @GameTest(template="colony",batch="operating_missing_timber",timeoutTicks=2200)
    public static void fundedStoneAndMissingSticksChooseTimberThenPayTheRealToolChain(GameTestHelper test){start(test,0);}

    @GameTest(template="colony",batch="operating_excess_delivery",timeoutTicks=2200)
    public static void oneStationBatchSurvivesTheBulkBillWhileItsExcessIsPhysicallyDelivered(GameTestHelper test){start(test,1);}

    @GameTest(template="colony",batch="operating_cancel_release",timeoutTicks=400)
    public static void cancelledWoodOrderReleasesItsOperatingStockToTheNewNativeBill(GameTestHelper test){start(test,2);}

    @GameTest(template="colony",batch="operating_wood_authority",timeoutTicks=400)
    public static void aRealWoodConversionPrerequisiteAuthorizesOnlyItsCurrentNativeIronDemand(GameTestHelper test){start(test,3);}

    @GameTest(template="colony",batch="operating_recipe_choice",timeoutTicks=400)
    public static void registeredStoneAlternativesChooseSurfaceStoneOnlyForRealCobbleDeficits(GameTestHelper test){start(test,4);}

    @GameTest(template="colony",templateNamespace="colonyautopilot_wood_preview",batch="wood_prospecting_yield",timeoutTicks=400)
    public static void leasedFirstIronWorkerCannotConsumeAnotherHelpersMaterialTurn(GameTestHelper test){start(test,5);}

    @GameTest(template="colony",templateNamespace="colonyautopilot_wood_preview",batch="wood_paid_iron_during_return",timeoutTicks=400)
    public static void returningFirstIronOwnerStillAllowsAnotherHelperToUsePaidOre(GameTestHelper test){start(test,6);}

    private static void start(GameTestHelper test,int mode){
        if(StructurePacks.getStructurePack("Caledonia")==null){test.runAfterDelay(5,()->start(test,mode));return;}
        var level=test.getLevel();var at=test.absolutePos(new BlockPos(5,5,5));
        var owner=FakePlayerFactory.get(level,new GameProfile(UUID.randomUUID(),"OperatingInputFixture"));
        owner.setPos(Vec3.atBottomCenterOf(at));owner.setInvulnerable(true);level.addNewPlayer(owner);
        var colony=(Colony)IColonyManager.getInstance().createColony(level,at,owner,"Finite operating inputs","Caledonia");
        test.assertTrue(colony!=null,"The native finite fixture colony must register");
        var tickets=new ArrayList<ChunkPos>();var closed=new AtomicBoolean();var cleanup=new ArrayList<Runnable>();
        java.util.function.Consumer<Boolean> closeResources=releaseTickets->{
            if(!closed.compareAndSet(false,true)){return;}
            try{cleanup.forEach(Runnable::run);}
            finally{
                try{IColonyManager.getInstance().deleteColonyByWorld(colony.getID(),false,level);}
                finally{
                    owner.discard();
                    if(releaseTickets){tickets.forEach(chunk->level.setChunkForced(chunk.x,chunk.z,false));}
                }
            }
        };
        Runnable close=()->closeResources.accept(true);
        test.testInfo.addListener(new GameTestListener(){
            @Override public void testStructureLoaded(GameTestInfo info){}
            // Native completion listeners clear the old batch's forced chunks
            // and prepare the next shell before this later-added listener runs.
            // A fallback may close our entities/trace, never unforce that new shell.
            @Override public void testPassed(GameTestInfo info,GameTestRunner runner){closeResources.accept(false);}
            @Override public void testFailed(GameTestInfo info,GameTestRunner runner){closeResources.accept(false);}
            @Override public void testAddedForRerun(GameTestInfo before,GameTestInfo after,GameTestRunner runner){closeResources.accept(false);}
        });
        // Preserve every behavioral deadline below, while closing owned tickets
        // before the framework's final timeout can notify completion listeners.
        test.runAtTickTime(mode<2?2199:399,()->{
            if(!closed.get()){
                close.run();
                test.fail("The finite operating-input fixture reached its final cleanup boundary");
            }
        });
        try{
            NativeCoordinatedSiteGameTests.prepareGround(test,colony,at);
            for(int x=(at.getX()-32)>>4;x<=(at.getX()+32)>>4;x++)for(int z=(at.getZ()-32)>>4;z<=(at.getZ()+32)>>4;z++){
                if(level.setChunkForced(x,z,true)){tickets.add(new ChunkPos(x,z));}
            }
            for(var position:BlockPos.betweenClosed(at.offset(-24,0,-24),at.offset(24,4,24))){
                level.setBlockAndUpdate(position,Blocks.AIR.defaultBlockState());
            }
            for(var entry:Map.of("growth.enabled","false","production.enabled","false","autoupgrade.enabled","false",
                "providence.enabled","false","planning.realisticProgression","true","planning.hutProcurement","true",
                "planning.citizenWoodConversion","true","strategy.mode","auto","strategy.allowSpending","true").entrySet()){
                setting(test,colony,entry.getKey(),entry.getValue());
            }
            var arrivals=colony.getSettings().getSetting(BuildingTownHall.MOVE_IN);if(arrivals.getValue()){arrivals.trigger();}
            // FULL block loads alone do not permit native citizen spawning.
            // Only this finite 5x5 window is forced; only newly owned tickets are released.
            test.runAfterDelay(30,()->{
                try{
                    level.setDayTime(6000);
                    var hall=NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutTownHall,at,"fundamentals/townhall",0);
                    // The paid-station control needs a separate native Builder
                    // footprint, leaving a permitted station beside the Hall.
                    var builder=(BuildingBuilder)NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutBuilder,
                        at.east(mode==6?24:8),"fundamentals/builder",0);
                    NativeStrategicGovernorGameTests.staff(test,colony,builder,builder.getModule(WorkerBuildingModule.class),builder.getID().south(2));
                    var builderPerson=builder.getAllAssignedCitizen().iterator().next();builderPerson.setPaused(true);
                    builderPerson.getEntity().orElseThrow().setNoAi(true);clear(builderPerson.getInventory());
                    var order=WorkOrderBuilding.create(WorkOrderType.BUILD,builder);colony.getWorkManager().addWorkOrder(order,true);
                    order.setClaimedBy(builder.getID());builder.setWorkOrder(order);
                    bill(builder,true);
                    var rack=(TileEntityRack)level.getBlockEntity(at);var destination=(TileEntityRack)level.getBlockEntity(builder.getID());
                    clear(rack.getInventory());clear(destination.getInventory());
                    int stone=mode==1?40:mode==2?14:mode==3 || mode>=5?0:3;
                    if(stone>0){rack.getInventory().setStackInSlot(0,new ItemStack(Items.COBBLESTONE,stone));}
                    rack.getInventory().setStackInSlot(1,new ItemStack(Items.JUNGLE_PLANKS));
                    var table=at.east();level.setBlockAndUpdate(table,Blocks.CRAFTING_TABLE.defaultBlockState());
                    rack.getPersistentData().putLong("colonyautopilot:founding_table",table.asLong());
                    var tree=at.west(20);
                    if(mode==0){
                        level.setBlockAndUpdate(tree,Blocks.JUNGLE_LOG.defaultBlockState());
                        level.setBlockAndUpdate(tree.above(),Blocks.JUNGLE_LOG.defaultBlockState());
                        for(var leaf:BlockPos.betweenClosed(tree.offset(-1,2,-1),tree.offset(1,2,1))){
                            level.setBlockAndUpdate(leaf,Blocks.JUNGLE_LEAVES.defaultBlockState().setValue(LeavesBlock.DISTANCE,1));
                        }
                        level.setBlockAndUpdate(tree.north(4),Blocks.STONE.defaultBlockState());
                    }
                    var start=mode==0?tree.east():at.north(2);
                    var citizen=colony.getCitizenManager().createAndRegisterCivilianData();
                    colony.getCitizenManager().spawnOrCreateCivilian(citizen,level,List.of(start),true);
                    test.assertTrue(citizen.getEntity().isPresent(),"The finite forced window must permit the native helper to spawn");
                    var actor=citizen.getEntity().orElseThrow();actor.setPersistenceRequired();citizen.setSaturation(20);
                    actor.setPos(Vec3.atBottomCenterOf(start));actor.setOnGround(true);clear(citizen.getInventory());
                    var pick=new ItemStack(Items.WOODEN_PICKAXE);citizen.getInventory().setStackInSlot(0,pick);
                    ((EntityCitizen)actor).getCitizenAI().setTickRate(0);
                    var scene=new Scene(test,level,colony,owner,hall,builder,rack,destination,actor,order,tree,pick,tickets,closed,cleanup,close);
                    setting(test,colony,"growth.enabled","true");
                    assertRecipes(scene);
                    if(mode==0){toolChain(scene);}else if(mode==1){excess(scene);}else if(mode==2){cancel(scene);}
                    else if(mode==3){authority(scene);}else if(mode==4){recipeChoices(scene);}else{prospectingYield(scene,mode==6);}
                }catch(Throwable failure){close.run();throw problem(failure);}
            });
        }catch(Throwable failure){close.run();throw problem(failure);}
    }

    private static void toolChain(Scene s)throws Exception {
        int[] vetoes={0};Consumer<BlockEvent.BreakEvent> veto=event->{
            if(event.getLevel()==s.level() && event.getPos().equals(s.tree())){vetoes[0]++;event.setCanceled(true);}
        };
        NeoForge.EVENT_BUS.addListener(veto);String refused;
        try{refused=smelt(s);}finally{NeoForge.EVENT_BUS.unregister(veto);}
        LogUtils.getLogger().info("OPERATING TIMBER negative-control result={} timberVetoes={} cobble={} logs={}",
            refused,vetoes[0],total(s,Items.COBBLESTONE),total(s,Items.JUNGLE_LOG));
        s.test().assertTrue(vetoes[0]==1 && s.level().getBlockState(s.tree()).is(Blocks.JUNGLE_LOG)
            && total(s,Items.COBBLESTONE)==3 && total(s,Items.JUNGLE_LOG)==0 && s.woodenPick().getDamageValue()==0,
            "Funded stone but missing stick timber must attempt TIMBER, with native denial spending nothing; actual="+refused);
        var action=smelt(s);
        s.test().assertTrue(s.level().isEmptyBlock(s.tree()) && total(s,Items.JUNGLE_LOG)==1
            && s.level().getBlockState(s.tree().above()).is(Blocks.JUNGLE_LOG) && total(s,Items.COBBLESTONE)==3,
            "Retry must acquire exactly one actual declared trunk drop, preserving paid stone: "+action);
        // This is a cargo NBT round trip, not a claimed server/world reload.
        var cargo=roundTrip(s.actor().getPersistentData());s.actor().getPersistentData().merge(cargo);
        var audit=FoundingMovementAudit.start(s.test(),s.colony(),true,"operating-tool-inputs");s.cleanup().add(audit::finish);
        int[] ticks={0};boolean[] boards={false},sticks={false};String[] last={action};
        audit.onObservedTick(observed->{
            try{
                s.level().setDayTime(6000);s.colony().getPackageManager().getCloseSubscribers().add(s.owner());
                // Native background reviews also advance the paid chain.
                // Sample their output before our next explicit review can
                // consume it, and stop requesting work once the paid pick is
                // already carried instead of entering a new mining episode.
                boards[0]|=total(s,Items.JUNGLE_PLANKS)==5;
                sticks[0]|=total(s,Items.STICK)==4;
                if(++ticks[0]%10==0 && count(s.actor().getCitizenData().getInventory(),Items.STONE_PICKAXE)==0){
                    LogUtils.getLogger().info("OPERATING TOOL BEFORE tick={} planks={} sticks={} logs={} cobble={} picks={} sawBoards={} sawSticks={}",
                        ticks[0],total(s,Items.JUNGLE_PLANKS),total(s,Items.STICK),total(s,Items.JUNGLE_LOG),total(s,Items.COBBLESTONE),total(s,Items.STONE_PICKAXE),boards[0],sticks[0]);
                    last[0]=smelt(s);
                    LogUtils.getLogger().info("OPERATING TOOL AFTER tick={} action={} planks={} sticks={} logs={} cobble={} picks={}",
                        ticks[0],last[0],total(s,Items.JUNGLE_PLANKS),total(s,Items.STICK),total(s,Items.JUNGLE_LOG),total(s,Items.COBBLESTONE),total(s,Items.STONE_PICKAXE));
                }
                boards[0]|=total(s,Items.JUNGLE_PLANKS)==5;
                sticks[0]|=total(s,Items.STICK)==4;
                s.test().assertTrue(s.woodenPick().getDamageValue()==0 && s.level().getBlockState(s.tree().above()).is(Blocks.JUNGLE_LOG),
                    "Tool bootstrap must not mine extra stone or take the undeclared second trunk payment");
                if(count(s.actor().getCitizenData().getInventory(),Items.STONE_PICKAXE)==1){
                    LogUtils.getLogger().info("OPERATING TOOL FINAL tick={} sawBoards={} sawSticks={} logs={} planks={} sticks={} cobble={} picks={} originalOrder={} currentOrder={} helperJob={} woodPickDamage={}",
                        ticks[0],boards[0],sticks[0],total(s,Items.JUNGLE_LOG),total(s,Items.JUNGLE_PLANKS),total(s,Items.STICK),total(s,Items.COBBLESTONE),total(s,Items.STONE_PICKAXE),
                        s.order().getID(),s.builder().hasWorkOrder()?s.builder().getWorkOrder().getID():null,s.actor().getCitizenData().getJob(),s.woodenPick().getDamageValue());
                    s.test().assertTrue(boards[0] && sticks[0] && total(s,Items.JUNGLE_LOG)==0
                        && total(s,Items.JUNGLE_PLANKS)==3 && total(s,Items.STICK)==2 && total(s,Items.COBBLESTONE)==0
                        && total(s,Items.STONE_PICKAXE)==1 && s.builder().getWorkOrder()==s.order()
                        && s.actor().getCitizenData().getJob()==null,
                        "One physically returned log must pay 4 planks, then 4 sticks, then one 3-cobble/2-stick pick; last="+last[0]);
                    LogUtils.getLogger().info("OPERATING TOOL PASS ticks={} declaredCobble=3 declaredPlanks=1 paidLogs=1 remainingPlanks=3 remainingSticks=2 stonePicks=1",ticks[0]);
                    s.close().run();s.test().succeed();return;
                }
                s.test().assertTrue(ticks[0]<1800,"The paid log/tool chain must finish through actual movement: "+last[0]+" actor="+s.actor().position());
            }catch(Throwable failure){s.close().run();throw problem(failure);}
        });
    }

    private static void excess(Scene s)throws Exception {
        var action=supply(s);var parcel=s.actor().getPersistentData().getCompound(PARCEL);
        s.test().assertTrue(count(s.rack().getInventory(),Items.COBBLESTONE)==14
            && count(s.actor().getCitizenData().getInventory(),Items.COBBLESTONE)==26
            && parcel.getInt("order")==s.order().getID() && parcel.getLong("destination")==s.builder().getID().asLong()
            && count(s.destination().getInventory(),Items.COBBLESTONE)==0,
            "Only the exact 3-pick + 8-furnace + 3-smelted-stone batch may remain; all 26 excess must enter its native-order parcel: "+action);
        var audit=FoundingMovementAudit.start(s.test(),s.colony(),true,"operating-excess-delivery");s.cleanup().add(audit::finish);
        int[] ticks={0};String[] last={action};
        audit.onObservedTick(observed->{
            try{
                s.level().setDayTime(6000);s.colony().getPackageManager().getCloseSubscribers().add(s.owner());
                if(++ticks[0]%10==0){last[0]=(String)method("HutRecipeProcurement","resumeParcel",IColony.class,ServerLevel.class,
                    AbstractEntityCitizen.class,IBuilding.class).invoke(null,s.colony(),s.level(),s.actor(),s.hall());}
                s.test().assertTrue(total(s,Items.COBBLESTONE)==40 && count(s.rack().getInventory(),Items.COBBLESTONE)==14,
                    "A reserved operating batch and the original paid excess parcel must conserve all 40 supplied cobble");
                if(count(s.destination().getInventory(),Items.COBBLESTONE)==26 && !s.actor().getPersistentData().contains(PARCEL)){
                    s.test().assertTrue(s.builder().getWorkOrder()==s.order() && s.actor().getCitizenData().getJob()==null,
                        "Actual excess delivery must preserve order and helper identities");
                    observed.finish();
                    // Fresh allocation requires actual Hall reach; walk there using the ordinary supply review.
                    s.colony().getPermissions().setPermission(s.colony().getPermissions().getRankOwner(),Action.BREAK_BLOCKS,false);
                    deniedReturn(s,0);
                    return;
                }
                s.test().assertTrue(ticks[0]<1400,"The excess parcel must be physically delivered: "+last[0]);
            }catch(Throwable failure){s.close().run();throw problem(failure);}
        });
    }

    private static void deniedReturn(Scene s,int ticks){
        try{
            var action=supply(s);
            if(count(s.actor().getCitizenData().getInventory(),Items.COBBLESTONE)==14){
                s.test().assertTrue(count(s.rack().getInventory(),Items.COBBLESTONE)==0
                    && count(s.destination().getInventory(),Items.COBBLESTONE)==26 && total(s,Items.COBBLESTONE)==40,
                    "Withdrawn native break permission must release the hold without stealing any delivered or carried stock");
                LogUtils.getLogger().info("OPERATING EXCESS PASS providedCobble=40 operatingBatch=14 deliveredExcess=26 deniedHoldReleased=14");
                s.close().run();s.test().succeed();return;
            }
            s.test().assertTrue(ticks<500,"Permission withdrawal must release operating stock after the actual Hall approach: "+action);
            s.test().runAfterDelay(10,()->deniedReturn(s,ticks+10));
        }catch(Throwable failure){s.close().run();throw problem(failure);}
    }

    private static void cancel(Scene s)throws Exception {
        var action=supply(s);
        s.test().assertTrue(count(s.rack().getInventory(),Items.COBBLESTONE)==14
            && count(s.actor().getCitizenData().getInventory(),Items.COBBLESTONE)==0,
            "The exact live wood order must retain its one operating batch before cancellation: "+action);
        s.colony().getWorkManager().removeWorkOrder(s.order());s.builder().setWorkOrder(null);
        var next=WorkOrderBuilding.create(WorkOrderType.BUILD,s.builder());s.colony().getWorkManager().addWorkOrder(next,true);
        next.setClaimedBy(s.builder().getID());s.builder().setWorkOrder(next);bill(s.builder(),false);
        s.test().assertTrue(next.getID()!=s.order().getID(),"The cancellation control needs a distinct native order identity");
        action=supply(s);var parcel=s.actor().getPersistentData().getCompound(PARCEL);
        s.test().assertTrue(count(s.rack().getInventory(),Items.COBBLESTONE)==0
            && count(s.actor().getCitizenData().getInventory(),Items.COBBLESTONE)==14
            && parcel.getInt("order")==next.getID() && !demandCurrent(s),
            "Cancelled wood demand must release all 14 real inputs to the new cobble-only order, never revive iron authority: "+action);
        LogUtils.getLogger().info("OPERATING CANCELLATION PASS oldOrder={} newOrder={} releasedCobble=14",s.order().getID(),next.getID());
        s.close().run();s.test().succeed();
    }

    private static void authority(Scene s)throws Exception {
        var action=supply(s);var demand=s.rack().getPersistentData().getCompound(DEMAND);
        s.test().assertTrue(demandCurrent(s) && "wood_stonecutter".equals(demand.getString("prerequisite"))
            && demand.getInt("order")==s.order().getID() && demand.getLong("builder")==s.builder().getID().asLong()
            && s.builder().getNeededResources().values().stream().noneMatch(line->line.getItemStack().is(Items.IRON_INGOT)),
            "The installed 1:1 wood recipe and actual unpaid spruce bill must justify its one missing iron station input: "+action+" demand="+demand);
        s.rack().getPersistentData().put(DEMAND,roundTrip(demand));
        s.test().assertTrue(demandCurrent(s),"A saved demand must revalidate the same actual native order and payable conversion");
        var permissions=s.colony().getPermissions();
        for(var permission:List.of(Action.BREAK_BLOCKS,Action.PLACE_BLOCKS)){
            permissions.setPermission(permissions.getRankOwner(),permission,false);
            s.test().assertTrue(!demandCurrent(s),"Revoked "+permission+" must withdraw station-prerequisite iron authority");
            permissions.setPermission(permissions.getRankOwner(),permission,true);
        }
        for(var item:List.of(Items.IRON_INGOT,Items.RAW_IRON,Items.STONECUTTER)){
            s.rack().getInventory().setStackInSlot(5,new ItemStack(item));
            s.test().assertTrue(!demandCurrent(s),"An actually funded "+item+" must stop more prerequisite iron exploration");
            s.rack().getInventory().setStackInSlot(5,ItemStack.EMPTY);
        }
        var input=s.rack().getInventory().extractItem(1,1,false);
        s.test().assertTrue(!demandCurrent(s),"No physical convertible input means no speculative station iron permission");
        s.rack().getInventory().setStackInSlot(1,input);
        s.destination().getInventory().setStackInSlot(5,new ItemStack(Items.SPRUCE_PLANKS,8));
        s.test().assertTrue(!demandCurrent(s),"The paid native wood bill must withdraw its station prerequisite immediately");
        s.destination().getInventory().setStackInSlot(5,ItemStack.EMPTY);
        s.test().assertTrue(demandCurrent(s),"Only the same restored unpaid native wood bill may reactivate the saved prerequisite");
        s.colony().getWorkManager().removeWorkOrder(s.order());s.builder().setWorkOrder(null);
        s.test().assertTrue(!demandCurrent(s),"Cancellation must invalidate the saved iron authority without a new order callback");
        LogUtils.getLogger().info("OPERATING AUTHORITY PASS nativeWoodBill=true directIronBill=false orderBound=true paidInput=true savedReceiptRevalidated=true denials=7");
        s.close().run();s.test().succeed();
    }

    private static void recipeChoices(Scene s)throws Exception {
        var guardId=net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("colonyautopilot_operating_inputs","exact_blackstone_choice_guard");
        var guard=s.level().getRecipeManager().getAllRecipesFor(RecipeType.CRAFTING).stream()
            .filter(recipe->recipe.id().equals(guardId)).findFirst().orElseThrow();
        var blackstone=CraftingInput.of(1,1,List.of(new ItemStack(Items.BLACKSTONE)));
        var cobble=CraftingInput.of(1,1,List.of(new ItemStack(Items.COBBLESTONE)));
        var guarded=guard.value().assemble(blackstone,s.level().registryAccess());
        s.test().assertTrue(guard.value().matches(blackstone,s.level()) && !guard.value().matches(cobble,s.level())
            && guarded.is(Items.ECHO_SHARD) && guarded.getCount()==1
            && s.level().getRecipeManager().getAllRecipesFor(RecipeType.CRAFTING).stream()
                .filter(recipe->recipe.value().getResultItem(s.level().registryAccess()).is(Items.ECHO_SHARD)).count()==1,
            "The registered guard must have exactly one real blackstone-only recipe, with no cobble alternative");
        for(var paidStones:List.of(List.of(Items.BLACKSTONE,Items.BLACKSTONE,Items.BLACKSTONE),
            List.of(Items.COBBLESTONE,Items.BLACKSTONE,Items.COBBLED_DEEPSLATE))){
            var grid=CraftingInput.of(3,3,List.of(new ItemStack(paidStones.get(0)),new ItemStack(paidStones.get(1)),new ItemStack(paidStones.get(2)),
                ItemStack.EMPTY,new ItemStack(Items.STICK),ItemStack.EMPTY,ItemStack.EMPTY,new ItemStack(Items.STICK),ItemStack.EMPTY));
            var paidTool=s.level().getRecipeManager().getRecipeFor(RecipeType.CRAFTING,grid,s.level()).orElseThrow().value()
                .assemble(grid,s.level().registryAccess());
            s.test().assertTrue(paidTool.is(Items.STONE_PICKAXE) && paidTool.getCount()==1,
                "The real registered pick recipe must accept the declared funded blackstone/mixed alternatives");
        }
        // Each sample is declared fixture stock. These synchronous calls only
        // inspect registered costs; they do not claim gathering or production.
        for(int stones:List.of(0,1,2,3)){
            recipeChoice(s,Items.STONE_PICKAXE,stones,2,stones<3?"STONE":null);
        }
        for(int stones:List.of(0,7,8)){
            recipeChoice(s,Items.FURNACE,stones,0,stones<8?"STONE":null);
        }
        recipeChoice(s,Items.STONE_PICKAXE,0,3,0,2,null);
        recipeChoice(s,Items.STONE_PICKAXE,1,1,1,2,null);
        recipeChoice(s,Items.ECHO_SHARD,8,0,null);
        LogUtils.getLogger().info("OPERATING RECIPE CHOICE PASS stonePickCobble=[0,1,2,3] fundedSticks=2 furnaceCobble=[0,7,8] fundedBlackstone=3 fundedMixed=[1cobble,1blackstone,1deepslate] exactBlackstoneRejectsCobble=true planningChangedStock=false");
        s.close().run();s.test().succeed();
    }

    /** A dispatcher admission control; native movement/conservation have separate fixtures. */
    private static void prospectingYield(Scene s,boolean paidIronDuringReturn)throws Exception {
        clear(s.actor().getCitizenData().getInventory());
        s.actor().getCitizenData().getInventory().setStackInSlot(0,new ItemStack(Items.STONE_PICKAXE));
        if(paidIronDuringReturn){
            // Arrange this actor's initial position before the native lease is
            // admitted. It must later need a real return from outside Hall reach.
            s.actor().setPos(Vec3.atBottomCenterOf(s.hall().getID().north(12)));
        }
        var leased=method("FoundingProspecting","leasedWorker",IColony.class,ServerLevel.class,IBuilding.class,TileEntityRack.class);
        String initial=null;
        for(int review=0;review<16 && leased.invoke(null,s.colony(),s.level(),s.hall(),s.rack())==null;review++){
            initial=supply(s);
        }
        var receipt=s.rack().getPersistentData().getCompound("colonyautopilot:founding_iron_prospect").copy();
        s.test().assertTrue(leased.invoke(null,s.colony(),s.level(),s.hall(),s.rack())==s.actor()
                && demandCurrent(s) && receipt.getString("phase").equals("active") && receipt.getInt("cuts")==0,
            "The first helper must own an actual admitted, unpaid first-iron walking episode: "+initial+" receipt="+receipt);

        var stone=s.hall().getID().west(12).south(8);
        if(!paidIronDuringReturn){s.level().setBlockAndUpdate(stone,Blocks.STONE.defaultBlockState());}
        var start=paidIronDuringReturn?s.hall().getID().south().east():stone.north(4);
        var person=s.colony().getCitizenManager().createAndRegisterCivilianData();
        s.colony().getCitizenManager().spawnOrCreateCivilian(person,s.level(),List.of(start),true);
        var independent=person.getEntity().orElseThrow();
        independent.setPersistenceRequired();person.setSaturation(20);
        independent.setPos(Vec3.atBottomCenterOf(start));independent.setOnGround(true);
        ((EntityCitizen)independent).getCitizenAI().setTickRate(0);
        clear(person.getInventory());person.getInventory().setStackInSlot(0,new ItemStack(Items.WOODEN_PICKAXE));
        if(paidIronDuringReturn){
            paidIronWhileOwnerReturns(s,independent,receipt);
            return;
        }
        // The existing persisted material turn selects the real stone deficit;
        // no inventory, current native request or exploration history is reset.
        s.rack().getPersistentData().putInt("colonyautopilot:supply_cursor",1);
        String action=supply(s);
        boolean stoneGoal=false;
        for(var wrapped:independent.goalSelector.getAvailableGoals()){
            var goal=wrapped.getGoal();
            if(!goal.getClass().getSimpleName().equals("ForageTrip")){continue;}
            var raw=goal.getClass().getDeclaredField("raw");raw.setAccessible(true);
            var target=goal.getClass().getDeclaredField("bush");target.setAccessible(true);
            if("STONE".equals(String.valueOf(raw.get(goal))) && stone.equals(target.get(goal))){stoneGoal=true;}
        }
        s.test().assertTrue(stoneGoal && action!=null && action.startsWith("founding adult is walking ")
                && action.contains("stone"),
            "An already reviewed first-iron owner must not swallow the independent helper's native material turn: "+action);
        var after=s.rack().getPersistentData().getCompound("colonyautopilot:founding_iron_prospect");
        s.test().assertTrue(after.getInt("worker")==s.actor().getCitizenData().getId()
                && after.getLong("entrance")==receipt.getLong("entrance") && after.getInt("cuts")==0
                && s.builder().getWorkOrder()==s.order() && s.order().getClaimedBy().equals(s.builder().getID())
                && count(s.rack().getInventory(),Items.JUNGLE_PLANKS)==1 && total(s,Items.COBBLESTONE)==0
                && total(s,Items.IRON_INGOT)==0 && total(s,Items.STONECUTTER)==0
                && s.level().getBlockState(stone).is(Blocks.STONE)
                && person.getInventory().getStackInSlot(0).getDamageValue()==0,
            "Dispatch must preserve the original prospecting/order owners and leave every uncut or uncrafted resource unpaid");
        LogUtils.getLogger().info("WOOD PROSPECTING YIELD PASS prospector={} independentHelper={} order={} source={} action={}",
            s.actor().getCitizenData().getId(),person.getId(),s.order().getID(),stone,action);
        s.close().run();s.test().succeed();
    }

    private static void paidIronWhileOwnerReturns(Scene s,AbstractEntityCitizen independent,CompoundTag admitted)throws Exception {
        var receipt=s.rack().getPersistentData().getCompound("colonyautopilot:founding_iron_prospect");
        method("ProspectingEpisodes","beginReturn",CompoundTag.class,String.class)
            .invoke(null,receipt,"finite fixture requests the admitted owner's no-cut return");
        // These are declared finite fixture inputs, not claimed prospecting
        // output. Native installation and furnace loading must pay them once.
        s.rack().getInventory().setStackInSlot(3,new ItemStack(Items.RAW_IRON));
        s.rack().getInventory().setStackInSlot(4,new ItemStack(Items.COAL));
        s.rack().getInventory().setStackInSlot(5,new ItemStack(Items.FURNACE));
        var initialPosition=s.actor().position();
        s.test().assertTrue(s.colony().getServerBuildingManager().getBuildings().values().stream()
                .noneMatch(building->building!=s.hall() && building.isInBuilding(s.hall().getID().south())),
            "The paid-station fixture must leave its Hall interaction site outside every other native building footprint");
        var action=supply(s);
        s.test().assertTrue(s.rack().getPersistentData().contains("colonyautopilot:founding_furnace")
                && total(s,Items.FURNACE)==0 && count(s.rack().getInventory(),Items.RAW_IRON)==1
                && count(s.rack().getInventory(),Items.COAL)==1,
            "An independently funded furnace must install while the exact original prospector returns: "+action);
        var at=BlockPos.of(s.rack().getPersistentData().getLong("colonyautopilot:founding_furnace"));
        s.test().assertTrue(s.level().getBlockState(at).is(Blocks.FURNACE)
                && s.level().getBlockEntity(at) instanceof net.minecraft.world.level.block.entity.FurnaceBlockEntity,
            "The one consumed furnace item must have a real native block entity");
        var furnace=(net.minecraft.world.level.block.entity.FurnaceBlockEntity)s.level().getBlockEntity(at);
        action=supply(s);
        var after=s.rack().getPersistentData().getCompound("colonyautopilot:founding_iron_prospect");
        s.test().assertTrue(furnace.getItem(0).is(Items.RAW_IRON) && furnace.getItem(0).getCount()==1
                && furnace.getItem(1).is(Items.COAL) && furnace.getItem(1).getCount()==1
                && furnace.getItem(2).isEmpty() && total(s,Items.RAW_IRON)==0 && total(s,Items.COAL)==0
                && total(s,Items.IRON_INGOT)==0 && count(s.rack().getInventory(),Items.JUNGLE_PLANKS)==1,
            "The independent helper must transfer one paid ore and fuel into the native furnace without inventing an ingot: "+action);
        s.test().assertTrue(after.getString("phase").equals("returning") && after.getInt("cuts")==0
                && after.getLong("entrance")==admitted.getLong("entrance")
                && after.getInt("worker")==s.actor().getCitizenData().getId()
                && s.actor().position().equals(initialPosition) && s.builder().getWorkOrder()==s.order()
                && s.colony().getCitizenManager().getCitizens().size()==3,
            "Paid furnace work must preserve the other actor's pending return, exact ownership, position and original work order");
        LogUtils.getLogger().info("WOOD PAID IRON RETURN PASS prospector={} independentHelper={} order={} declaredOre=1 declaredCoal=1 declaredFurnace=1 nativeFurnace={} action={}",
            s.actor().getCitizenData().getId(),independent.getCitizenData().getId(),s.order().getID(),at,action);
        s.close().run();s.test().succeed();
    }

    private static void recipeChoice(Scene s,Item wanted,int cobble,int sticks,String expected)throws Exception {
        recipeChoice(s,wanted,cobble,0,0,sticks,expected);
    }

    private static void recipeChoice(Scene s,Item wanted,int cobble,int blackstone,int deepslate,int sticks,String expected)throws Exception {
        var inventory=s.rack().getInventory();clear(inventory);
        if(cobble>0){inventory.setStackInSlot(0,new ItemStack(Items.COBBLESTONE,cobble));}
        if(sticks>0){inventory.setStackInSlot(1,new ItemStack(Items.STICK,sticks));}
        if(blackstone>0){inventory.setStackInSlot(2,new ItemStack(Items.BLACKSTONE,blackstone));}
        if(deepslate>0){inventory.setStackInSlot(3,new ItemStack(Items.COBBLED_DEEPSLATE,deepslate));}
        var before=new ArrayList<ItemStack>();
        for(int slot=0;slot<inventory.getSlots();slot++){before.add(inventory.getStackInSlot(slot).copy());}
        var chosen=method("HutRecipeProcurement","foundingRecipeMaterial",ServerLevel.class,TileEntityRack.class,ItemStack.class)
            .invoke(null,s.level(),s.rack(),new ItemStack(wanted));
        String actual=chosen==null?null:((Enum<?>)chosen).name();
        for(int slot=0;slot<inventory.getSlots();slot++){
            s.test().assertTrue(ItemStack.matches(before.get(slot),inventory.getStackInSlot(slot)),
                "Recipe-material inspection must not spend, replace or create any declared inventory slot");
        }
        LogUtils.getLogger().info("OPERATING RECIPE CHOICE wanted={} declaredCobble={} declaredBlackstone={} declaredDeepslate={} declaredSticks={} expected={} actual={}",
            wanted,cobble,blackstone,deepslate,sticks,expected,actual);
        s.test().assertTrue(java.util.Objects.equals(expected,actual),
            "Registered recipe source choice must use its legitimate missing cobble alternative only: wanted="+wanted
                +" declaredCobble="+cobble+" declaredBlackstone="+blackstone+" declaredDeepslate="+deepslate
                +" declaredSticks="+sticks+" expected="+expected+" actual="+actual);
    }

    private static void assertRecipes(Scene s){
        var log=CraftingInput.of(1,1,List.of(new ItemStack(Items.JUNGLE_LOG)));
        var boards=s.level().getRecipeManager().getRecipeFor(RecipeType.CRAFTING,log,s.level()).orElseThrow().value().assemble(log,s.level().registryAccess());
        var stick=CraftingInput.of(1,2,List.of(new ItemStack(Items.JUNGLE_PLANKS),new ItemStack(Items.JUNGLE_PLANKS)));
        var sticks=s.level().getRecipeManager().getRecipeFor(RecipeType.CRAFTING,stick,s.level()).orElseThrow().value().assemble(stick,s.level().registryAccess());
        var pick=CraftingInput.of(3,3,List.of(new ItemStack(Items.COBBLESTONE),new ItemStack(Items.COBBLESTONE),new ItemStack(Items.COBBLESTONE),
            ItemStack.EMPTY,new ItemStack(Items.STICK),ItemStack.EMPTY,ItemStack.EMPTY,new ItemStack(Items.STICK),ItemStack.EMPTY));
        var tool=s.level().getRecipeManager().getRecipeFor(RecipeType.CRAFTING,pick,s.level()).orElseThrow().value().assemble(pick,s.level().registryAccess());
        var furnaceGrid=CraftingInput.of(3,3,List.of(new ItemStack(Items.COBBLESTONE),new ItemStack(Items.COBBLESTONE),new ItemStack(Items.COBBLESTONE),
            new ItemStack(Items.COBBLESTONE),ItemStack.EMPTY,new ItemStack(Items.COBBLESTONE),
            new ItemStack(Items.COBBLESTONE),new ItemStack(Items.COBBLESTONE),new ItemStack(Items.COBBLESTONE)));
        var furnace=s.level().getRecipeManager().getRecipeFor(RecipeType.CRAFTING,furnaceGrid,s.level()).orElseThrow().value().assemble(furnaceGrid,s.level().registryAccess());
        var cutterGrid=CraftingInput.of(3,2,List.of(ItemStack.EMPTY,new ItemStack(Items.IRON_INGOT),ItemStack.EMPTY,
            new ItemStack(Items.STONE),new ItemStack(Items.STONE),new ItemStack(Items.STONE)));
        var cutter=s.level().getRecipeManager().getRecipeFor(RecipeType.CRAFTING,cutterGrid,s.level()).orElseThrow().value().assemble(cutterGrid,s.level().registryAccess());
        var cobble=new net.minecraft.world.item.crafting.SingleRecipeInput(new ItemStack(Items.COBBLESTONE));
        var stone=s.level().getRecipeManager().getRecipeFor(RecipeType.SMELTING,cobble,s.level()).orElseThrow().value().assemble(cobble,s.level().registryAccess());
        boolean conversion=s.level().getRecipeManager().getAllRecipesFor(RecipeType.STONECUTTING).stream().anyMatch(recipe->
            recipe.value().getIngredients().getFirst().test(new ItemStack(Items.JUNGLE_PLANKS))
                && recipe.value().getResultItem(s.level().registryAccess()).is(Items.SPRUCE_PLANKS)
                && recipe.value().getResultItem(s.level().registryAccess()).getCount()==1);
        s.test().assertTrue(boards.is(Items.JUNGLE_PLANKS) && boards.getCount()==4 && sticks.is(Items.STICK) && sticks.getCount()==4
            && tool.is(Items.STONE_PICKAXE) && tool.getCount()==1 && furnace.is(Items.FURNACE) && furnace.getCount()==1
            && cutter.is(Items.STONECUTTER) && cutter.getCount()==1 && stone.is(Items.STONE) && stone.getCount()==1 && conversion,
            "The fixture's conservation/14-cobble assertions require actual registered tool, furnace, cutter, smelting and paid wood quantities");
    }

    private static void bill(BuildingBuilder builder,boolean wood){
        var resources=builder.getModule(BuildingModules.BUILDING_RESOURCES);resources.resetNeededResources();
        resources.addNeededResource(new ItemStack(Items.COBBLESTONE),64);
        if(wood){resources.addNeededResource(new ItemStack(Items.SPRUCE_PLANKS),8);}
    }
    private static String supply(Scene s)throws Exception {
        for(var key:List.of("colonyautopilot:next_forage","colonyautopilot:next_specialist_tools","colonyautopilot:next_paid_field")){
            s.rack().getPersistentData().putLong(key,s.level().getGameTime()+80);
        }
        return (String)method("HutRecipeProcurement","supplyFirstBuilder",IColony.class,ServerLevel.class).invoke(null,s.colony(),s.level());
    }
    private static String smelt(Scene s)throws Exception{return (String)method("FoundingSmelting","review",IColony.class,ServerLevel.class,
        IBuilding.class,TileEntityRack.class,AbstractEntityCitizen.class).invoke(null,s.colony(),s.level(),s.hall(),s.rack(),s.actor());}
    private static boolean demandCurrent(Scene s)throws Exception{return (boolean)method("HutRecipeProcurement","prospectingDemandCurrent",
        IColony.class,ServerLevel.class,IBuilding.class,TileEntityRack.class).invoke(null,s.colony(),s.level(),s.hall(),s.rack());}
    private static CompoundTag roundTrip(CompoundTag tag)throws Exception {var bytes=new ByteArrayOutputStream();NbtIo.writeCompressed(tag,bytes);
        return NbtIo.readCompressed(new ByteArrayInputStream(bytes.toByteArray()),NbtAccounter.unlimitedHeap());}
    private static Method method(String type,String name,Class<?>...arguments)throws Exception {
        var result=Class.forName("com.backwards.colonyautopilot."+type).getDeclaredMethod(name,arguments);result.setAccessible(true);return result;
    }
    private static int total(Scene s,Item item){return count(s.rack().getInventory(),item)+count(s.destination().getInventory(),item)
        +s.colony().getCitizenManager().getCitizens().stream().mapToInt(citizen->count(citizen.getInventory(),item)).sum();}
    private static int count(IItemHandler inventory,Item item){int result=0;for(int slot=0;slot<inventory.getSlots();slot++){
        var stack=inventory.getStackInSlot(slot);if(stack.is(item)){result+=stack.getCount();}}return result;}
    private static void clear(IItemHandlerModifiable inventory){for(int slot=0;slot<inventory.getSlots();slot++){inventory.setStackInSlot(slot,ItemStack.EMPTY);}}
    private static void setting(GameTestHelper test,IColony colony,String key,String value){test.assertTrue(
        ColonySettings.set(colony,ColonySettings.key(key),value,"GameTest",false)==null,"Invalid finite fixture setting: "+key);}
    private static RuntimeException problem(Throwable failure){Throwable cause=failure;
        while(cause.getCause()!=null && cause.getCause()!=cause){cause=cause.getCause();}
        LogUtils.getLogger().error("OPERATING INPUT fixture failure: {}",cause.toString(),failure);
        return new IllegalStateException("Native operating-input control failed: "+cause,failure);
    }
}
