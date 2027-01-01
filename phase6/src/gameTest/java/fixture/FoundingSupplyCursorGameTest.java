// GPL-3.0. Declared finite native bill, terrain and tools; not a full autonomous colony claim.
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
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.level.BlockEvent;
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

@GameTestHolder("colonyautopilot_supply_cursor")
@PrefixGameTestTemplate(false)
public final class FoundingSupplyCursorGameTest {
    private static final String CURSOR="colonyautopilot:supply_cursor";
    private static final String REVISION="colonyautopilot:supply_cursor_revision";
    private static final String PARCEL="colonyautopilot:first_builder_parcel";
    private record Scene(GameTestHelper test,ServerLevel level,Colony colony,FakePlayer owner,IBuilding hall,
        BuildingBuilder builder,TileEntityRack rack,TileEntityRack destination,AbstractEntityCitizen actor,
        WorkOrderBuilding order,BlockPos firstStone,BlockPos secondStone,BlockPos soil,ItemStack pick,
        List<Runnable> cleanup,Runnable close){}

    @GameTest(template="colony",batch="supply_cursor_interleave",timeoutTicks=2400)
    public static void delayedPaidStoneRotatesToSoilBeforeAnotherAvailableStone(GameTestHelper test){start(test,0);}

    @GameTest(template="colony",batch="supply_cursor_denied",timeoutTicks=1200)
    public static void aDeniedNativeCutCannotCreditWalkingAdmissionAsPayment(GameTestHelper test){start(test,1);}

    @GameTest(template="colony",batch="supply_cursor_cancelled",timeoutTicks=2400)
    public static void aCancelledOrderKeepsItsRealCargoButCannotAdvanceTheNextOrder(GameTestHelper test){start(test,2);}

    @GameTest(template="colony",batch="supply_cursor_generation",timeoutTicks=1200)
    public static void latePaidGatherCannotOverwriteANewerSavedCursorGeneration(GameTestHelper test){start(test,3);}

    @GameTest(template="colony",batch="supply_cursor_replaced",timeoutTicks=1200)
    public static void replacingTheUnpaidGoalDropsOnlyItsOldSupplyReceipt(GameTestHelper test){start(test,4);}

    private static void start(GameTestHelper test,int mode){
        if(StructurePacks.getStructurePack("Caledonia")==null){test.runAfterDelay(5,()->start(test,mode));return;}
        var level=test.getLevel();var at=test.absolutePos(new BlockPos(5,5,5));
        var owner=FakePlayerFactory.get(level,new GameProfile(UUID.randomUUID(),"SupplyCursorFixture"));
        owner.setPos(Vec3.atBottomCenterOf(at));owner.setInvulnerable(true);level.addNewPlayer(owner);
        var colony=(Colony)IColonyManager.getInstance().createColony(level,at,owner,"Finite material interleaving","Caledonia");
        test.assertTrue(colony!=null,"The finite native supply fixture must register");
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
        test.runAtTickTime(mode==0 || mode==2?2399:1199,()->{
            if(!closed.get()){close.run();test.fail("The finite supply-cursor fixture reached its cleanup boundary");}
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
            test.runAfterDelay(30,()->{
                try{
                    level.setDayTime(6000);
                    var hall=NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutTownHall,at,"fundamentals/townhall",0);
                    var builder=(BuildingBuilder)NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutBuilder,at.east(8),"fundamentals/builder",0);
                    NativeStrategicGovernorGameTests.staff(test,colony,builder,builder.getModule(WorkerBuildingModule.class),builder.getID().south(2));
                    var worker=builder.getAllAssignedCitizen().iterator().next();worker.setPaused(true);worker.getEntity().orElseThrow().setNoAi(true);clear(worker.getInventory());
                    var order=WorkOrderBuilding.create(WorkOrderType.BUILD,builder);colony.getWorkManager().addWorkOrder(order,true);
                    order.setClaimedBy(builder.getID());builder.setWorkOrder(order);
                    var bill=builder.getModule(BuildingModules.BUILDING_RESOURCES);bill.resetNeededResources();
                    bill.addNeededResource(new ItemStack(Items.COBBLESTONE),4);bill.addNeededResource(new ItemStack(Items.DIRT),1);
                    var rack=(TileEntityRack)level.getBlockEntity(at);var destination=(TileEntityRack)level.getBlockEntity(builder.getID());
                    clear(rack.getInventory());clear(destination.getInventory());
                    var table=at.east();level.setBlockAndUpdate(table,Blocks.CRAFTING_TABLE.defaultBlockState());
                    rack.getPersistentData().putLong("colonyautopilot:founding_table",table.asLong());
                    var first=at.west(12);var second=at.west(20).north(3);var soil=at.west(12).south(8);
                    level.setBlockAndUpdate(first,Blocks.STONE.defaultBlockState());
                    level.setBlockAndUpdate(second,Blocks.STONE.defaultBlockState());
                    level.setBlockAndUpdate(soil,Blocks.DIRT.defaultBlockState());
                    var start=at.north(2);var citizen=colony.getCitizenManager().createAndRegisterCivilianData();
                    colony.getCitizenManager().spawnOrCreateCivilian(citizen,level,List.of(start),true);
                    test.assertTrue(citizen.getEntity().isPresent(),"The declared finite forced window must permit a real helper spawn");
                    var actor=citizen.getEntity().orElseThrow();actor.setPersistenceRequired();citizen.setSaturation(20);
                    actor.setPos(Vec3.atBottomCenterOf(start));actor.setOnGround(true);clear(citizen.getInventory());
                    var pick=new ItemStack(Items.WOODEN_PICKAXE);citizen.getInventory().setStackInSlot(0,pick);
                    ((EntityCitizen)actor).getCitizenAI().setTickRate(0);
                    var scene=new Scene(test,level,colony,owner,hall,builder,rack,destination,actor,order,first,second,soil,pick,cleanup,close);
                    setting(test,colony,"growth.enabled","true");run(scene,mode);
                }catch(Throwable failure){close.run();throw problem(failure);}
            });
        }catch(Throwable failure){close.run();throw problem(failure);}
    }

    private static void run(Scene s,int mode)throws Exception {
        int[] breaks={0};WorkOrderBuilding[] replacement={null};
        Consumer<BlockEvent.BreakEvent> control=event->{
            if(event.getLevel()!=s.level() || !event.getPos().equals(s.firstStone())){return;}
            breaks[0]++;
            if(mode==1){event.setCanceled(true);}
            if(mode==2){
                s.colony().getWorkManager().removeWorkOrder(s.order());s.builder().setWorkOrder(null);
                var next=WorkOrderBuilding.create(WorkOrderType.BUILD,s.builder());s.colony().getWorkManager().addWorkOrder(next,true);
                next.setClaimedBy(s.builder().getID());s.builder().setWorkOrder(next);replacement[0]=next;
            }
            if(mode==3){
                // Deliberately model a newer *saved bookkeeping generation*,
                // not a second material payment or a purported concurrent cut.
                // The integer has wrapped to its original value (the ABA case).
                s.rack().getPersistentData().putInt(CURSOR,0);
                s.rack().getPersistentData().putLong(REVISION,7);s.rack().setChanged();
            }
        };
        NeoForge.EVENT_BUS.addListener(control);s.cleanup().add(()->NeoForge.EVENT_BUS.unregister(control));
        String initial=supply(s);
        s.test().assertTrue(initial!=null && initial.startsWith("founding adult is walking ") && initial.contains("stone")
            && s.level().getBlockState(s.firstStone()).is(Blocks.STONE) && s.level().getBlockState(s.secondStone()).is(Blocks.STONE)
            && s.level().getBlockState(s.soil()).is(Blocks.DIRT) && total(s,Items.COBBLESTONE)==0 && total(s,Items.DIRT)==0
            && s.pick().getDamageValue()==0 && cursor(s)==0 && revision(s)==0,
            "Only real STONE walking may be admitted initially, with no paid stock, wear or cursor change: "+initial);
        if(mode==4){
            // The independent soil task uses the real existing goal API but
            // deliberately has no supply-lane completion receipt of its own.
            var rawType=Class.forName("com.backwards.colonyautopilot.FoundingTimber$Raw");
            var soil=java.util.Arrays.stream(rawType.getEnumConstants()).filter(raw->raw.toString().equals("SOIL")).findFirst().orElseThrow();
            method("FoundingFood","walkToSupply",ServerLevel.class,AbstractEntityCitizen.class,BlockPos.class,BlockPos.class,rawType,ItemStack.class)
                .invoke(null,s.level(),s.actor(),s.soil(),s.hall().getID(),soil,ItemStack.EMPTY);
        }
        var audit=FoundingMovementAudit.start(s.test(),s.colony(),true,"supply-cursor-"+mode);s.cleanup().add(audit::finish);
        int[] ticks={0};boolean[] paid={false},deposited={false},delivered={false};String[] last={initial};
        audit.onObservedTick(observed->{
            try{
                s.level().setDayTime(6000);s.colony().getPackageManager().getCloseSubscribers().add(s.owner());ticks[0]++;
                s.test().assertTrue(s.level().getBlockState(s.secondStone()).is(Blocks.STONE),
                    "A second available stone must not be taken before the declared soil turn; cursor="+cursor(s)+" last="+last[0]);
                s.test().assertTrue(s.actor().isAlive() && s.actor().getCitizenData().getJob()==null
                    && s.colony().getCitizenManager().getCitizens().size()==2,"The same finite helper and paused Builder must retain their native identities");
                if(mode==1 && breaks[0]>0){
                    s.test().assertTrue(s.level().getBlockState(s.firstStone()).is(Blocks.STONE) && total(s,Items.COBBLESTONE)==0
                        && total(s,Items.DIRT)==0 && s.pick().getDamageValue()==0 && cursor(s)==0 && revision(s)==0,
                        "The native veto must leave the exact cut, tool, cargo and cursor untouched");
                    finish(s,"DENIED",ticks[0]);return;
                }
                if(mode==4 && s.level().isEmptyBlock(s.soil())){
                    s.test().assertTrue(s.level().getBlockState(s.firstStone()).is(Blocks.STONE) && total(s,Items.COBBLESTONE)==0
                        && total(s,Items.DIRT)==1 && s.pick().getDamageValue()==0 && cursor(s)==0 && revision(s)==0,
                        "A different admitted goal may acquire its own physical soil without inheriting the old stone receipt");
                    finish(s,"REPLACED",ticks[0]);return;
                }
                if(s.level().isEmptyBlock(s.firstStone())){
                    paid[0]=true;
                    s.test().assertTrue(total(s,Items.COBBLESTONE)==1 && s.pick().getDamageValue()==1,
                        "The one actual stone block must account for one real cobble and one wooden-pick use");
                    if(mode==0 && !s.level().isEmptyBlock(s.soil())){s.test().assertTrue(cursor(s)==1 && revision(s)==1,
                        "The delayed paid first stone must credit its own raw turn exactly once before planner re-entry; cursor="+cursor(s)+" revision="+revision(s));}
                    if(mode==2){
                        s.test().assertTrue(replacement[0]!=null && replacement[0].getID()!=s.order().getID()
                            && s.builder().getWorkOrder()==replacement[0] && cursor(s)==0 && revision(s)==0,
                            "A paid late result may keep its cargo but cannot advance the replacement native order's cursor");
                        // The paid dry return remains independent of fresh order
                        // planning. Do not give its stock directly to the new bill.
                        if(ticks[0]%20==0){last[0]=(String)method("FoundingTimber","review",IColony.class,ServerLevel.class,
                            IBuilding.class,TileEntityRack.class,AbstractEntityCitizen.class)
                            .invoke(null,s.colony(),s.level(),s.hall(),s.rack(),s.actor());}
                        if(count(s.rack().getInventory(),Items.COBBLESTONE)==1){
                            s.test().assertTrue(count(s.destination().getInventory(),Items.COBBLESTONE)==0
                                && !s.actor().getPersistentData().contains(PARCEL),"The cancelled-order cargo must physically return to Hall without a replacement parcel");
                            finish(s,"CANCELLED_RETURN",ticks[0]);return;
                        }
                    }
                    if(mode==3){
                        s.test().assertTrue(cursor(s)==0 && revision(s)==7,"A late receipt must not overwrite the wrapped cursor's newer saved generation");
                        finish(s,"STALE_GENERATION",ticks[0]);return;
                    }
                }
                if(mode==0){
                    deposited[0]|=count(s.rack().getInventory(),Items.COBBLESTONE)==1;
                    delivered[0]|=count(s.destination().getInventory(),Items.COBBLESTONE)==1;
                    if(s.level().isEmptyBlock(s.soil())){
                        // The soil payment itself returns the two-lane cursor
                        // to zero. Its generation records the second real cut.
                        s.test().assertTrue(paid[0] && deposited[0] && delivered[0] && total(s,Items.DIRT)==1
                            && total(s,Items.COBBLESTONE)==1 && cursor(s)==0 && revision(s)==2
                            && s.builder().getWorkOrder()==s.order() && s.order().getClaimedBy().equals(s.builder().getID()),
                            "The same unpaid four-cobble bill must deliver one real stone, then take soil while another stone is available");
                        finish(s,"INTERLEAVED",ticks[0]);return;
                    }
                    if(ticks[0]%20==0){last[0]=supply(s);}
                }
                if(ticks[0]%200==0){LogUtils.getLogger().info("SUPPLY CURSOR mode={} ticks={} cursor={} revision={} firstPaid={} actor={} last={}",
                    mode,ticks[0],cursor(s),revision(s),paid[0],s.actor().position(),last[0]);}
                s.test().assertTrue(ticks[0]<(mode==0 || mode==2?2100:1000),"The finite native cursor control must close within its behavioral deadline: mode="+mode+" last="+last[0]);
            }catch(Throwable failure){s.close().run();throw problem(failure);}
        });
    }

    private static void finish(Scene s,String verdict,int ticks){
        LogUtils.getLogger().info("SUPPLY CURSOR PASS mode={} ticks={} cursor={} revision={} paidCobble={} paidSoil={} pickWear={}",
            verdict,ticks,cursor(s),revision(s),total(s,Items.COBBLESTONE),total(s,Items.DIRT),s.pick().getDamageValue());
        s.close().run();s.test().succeed();
    }
    private static String supply(Scene s)throws Exception {
        // Isolate material rotation from the independent meal/tool/field lanes;
        // these finite cadence markers create no inventory, work or completion.
        for(var key:List.of("colonyautopilot:next_forage","colonyautopilot:next_specialist_tools","colonyautopilot:next_paid_field")){
            s.rack().getPersistentData().putLong(key,s.level().getGameTime()+80);
        }
        return (String)method("HutRecipeProcurement","supplyFirstBuilder",IColony.class,ServerLevel.class).invoke(null,s.colony(),s.level());
    }
    private static int cursor(Scene s){return s.rack().getPersistentData().getInt(CURSOR);}
    private static long revision(Scene s){return s.rack().getPersistentData().getLong(REVISION);}
    private static int total(Scene s,Item item){return count(s.rack().getInventory(),item)+count(s.destination().getInventory(),item)
        +s.colony().getCitizenManager().getCitizens().stream().mapToInt(citizen->count(citizen.getInventory(),item)).sum();}
    private static int count(IItemHandler inventory,Item item){int count=0;for(int slot=0;slot<inventory.getSlots();slot++){
        var stack=inventory.getStackInSlot(slot);if(stack.is(item)){count+=stack.getCount();}}return count;}
    private static void clear(IItemHandlerModifiable inventory){for(int slot=0;slot<inventory.getSlots();slot++){inventory.setStackInSlot(slot,ItemStack.EMPTY);}}
    private static Method method(String owner,String name,Class<?>...parameters)throws Exception {
        var method=Class.forName("com.backwards.colonyautopilot."+owner).getDeclaredMethod(name,parameters);method.setAccessible(true);return method;
    }
    private static void setting(GameTestHelper test,IColony colony,String key,String value){test.assertTrue(
        ColonySettings.set(colony,ColonySettings.key(key),value,"GameTest",false)==null,"Invalid finite fixture setting: "+key);}
    private static RuntimeException problem(Throwable failure){Throwable cause=failure;
        while(cause.getCause()!=null && cause.getCause()!=cause){cause=cause.getCause();}
        LogUtils.getLogger().error("SUPPLY CURSOR fixture failure: {}",cause.toString(),failure);
        return new IllegalStateException("Native supply-cursor control failed: "+cause,failure);
    }
}
