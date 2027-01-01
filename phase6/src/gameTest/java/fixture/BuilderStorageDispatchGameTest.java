// GPL-3.0. Funded native dispatcher/receipt controls, separate from the settlement replay.
package fixture;

import com.backwards.colonyautopilot.FoundingFood;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.permissions.Action;
import com.minecolonies.api.entity.ai.statemachine.AITarget;
import com.minecolonies.api.entity.ai.statemachine.states.AIWorkerState;
import com.minecolonies.api.entity.ai.statemachine.states.CitizenAIState;
import com.minecolonies.core.colony.buildings.modules.BuildingModules;
import com.minecolonies.core.entity.ai.minimal.EntityAISleep;
import com.minecolonies.core.entity.ai.workers.CitizenAI;
import com.minecolonies.core.entity.citizen.EntityCitizen;
import com.minecolonies.core.tileentities.TileEntityRack;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("colonyautopilot_builder_storage")
@PrefixGameTestTemplate(false)
public final class BuilderStorageDispatchGameTest {
    private static final String PARCEL="colonyautopilot:first_builder_parcel";

    @GameTest(template="colony",batch="builder_storage_assigned")
    public static void assignedFullBuilderCarriesItsOwnSurplusAndResumesAfterRest(GameTestHelper test)throws Exception {
        var scene=scene(test);
        try {
            var level=test.getLevel();var actor=(EntityCitizen)scene.actor();
            var source=(TileEntityRack)level.getBlockEntity(scene.builder().getID());
            var hall=(TileEntityRack)level.getBlockEntity(scene.hall().getID());
            var bag=scene.person().getInventory();var job=scene.person().getJob();var order=scene.builder().getWorkOrder();
            test.assertTrue(scene.colony().getCitizenManager().getCitizens().stream().allMatch(c->c.getJob()!=null),
                "No unassigned founder or Courier may clear this deadlock");
            var action=supply(scene.colony(),level);
            var receipt=actor.getPersistentData().getCompound(PARCEL).copy();
            test.assertTrue(action!=null && receipt.getBoolean("storageOnly") && receipt.getInt("overflowSeeds")==64
                && count(bag,Items.WHEAT_SEEDS)==192 && count(hall.getInventory(),Items.WHEAT_SEEDS)==0
                && FoundingFood.ownsMovement(actor),
                "The ordinary dispatcher must reserve existing pocket surplus without remotely depositing or needing a free founder: "+action);
            test.assertTrue(receipt.getLong("overflowOrigin")==scene.builder().getID().asLong()
                && receipt.getLong("destination")==scene.builder().getID().asLong(),"The receipt must retain its original Builder storage identity");
            for(var state:java.util.List.of(AIWorkerState.START_WORKING,AIWorkerState.INVENTORY_FULL)){
                FoundingTableGameTest.builderTripState(test,scene,state);
                test.assertTrue(FoundingFood.ownsMovement(actor) && receipt.equals(actor.getPersistentData().getCompound(PARCEL)),
                    "A paid storage receipt must remain authoritative when native dump state changes: "+state);
            }
            var encoded=actor.saveWithoutId(new CompoundTag());actor.load(encoded);
            test.assertTrue(receipt.equals(actor.getPersistentData().getCompound(PARCEL)),"Native entity serialization must retain this exact owned stack");
            var ai=actor.getCitizenAI();
            test.assertTrue(ai.checkTransition(new AITarget<>(ai.getState(),EntityAISleep.SleepState.FIND_BED,0)),"The rest control must enter native bed search");
            supply(scene.colony(),level);
            test.assertTrue(!FoundingFood.ownsMovement(actor) && receipt.equals(actor.getPersistentData().getCompound(PARCEL))
                && count(bag,Items.WHEAT_SEEDS)==192 && count(hall.getInventory(),Items.WHEAT_SEEDS)==0,
                "Rest must release movement while preserving every paid item and the pending transfer");
            test.assertTrue(ai.checkTransition(new AITarget<>(ai.getState(),CitizenAIState.WORKING,0)),"Work must resume after native rest");
            supply(scene.colony(),level);
            test.assertTrue(FoundingFood.ownsMovement(actor) && count(hall.getInventory(),Items.WHEAT_SEEDS)==0,
                "Rest recovery may resume movement, but cannot deposit the stock from a distance");
            // Isolate the physical arrival boundary; the strict settlement replay
            // and the separate walking fixture measure terrain traversal.
            actor.getNavigation().stop();actor.setPos(Vec3.atBottomCenterOf(scene.hall().getID().south()));
            var delivered=supply(scene.colony(),level);supply(scene.colony(),level);
            test.assertTrue(delivered!=null && count(bag,Items.WHEAT_SEEDS)==128 && count(hall.getInventory(),Items.WHEAT_SEEDS)==64
                && bag.hasSpace() && !actor.getPersistentData().contains(PARCEL),
                "Actual in-reach arrival must release one pocket slot and settle the receipt exactly once: "+delivered);
            test.assertTrue(count(bag,Items.OAK_SLAB)==24*64 && count(source.getInventory(),Items.STONE_BRICK_SLAB)==source.getInventory().getSlots()*64
                && scene.person().getJob()==job && scene.builder().getWorkOrder()==order,
                "Storage relief must conserve the fully paid current bill, original full rack and native job/order");
            test.succeed();
        }finally{IColonyManager.getInstance().deleteColonyByWorld(scene.colony().getID(),false,test.getLevel());}
    }

    @GameTest(template="colony",batch="builder_storage_denials")
    public static void deniedOrFullDestinationRetainsEveryCarriedAndStoredItem(GameTestHelper test)throws Exception {
        var scene=scene(test);
        try {
            var level=test.getLevel();var hall=(TileEntityRack)level.getBlockEntity(scene.hall().getID());
            var rights=scene.colony().getPermissions();
            rights.setPermission(rights.getRankOwner(),Action.OPEN_CONTAINER,false);
            try{supply(scene.colony(),level);unchanged(test,scene,hall,"Denied container permission");}
            finally{rights.setPermission(rights.getRankOwner(),Action.OPEN_CONTAINER,true);}
            for(int i=0;i<hall.getInventory().getSlots();i++){hall.getInventory().setStackInSlot(i,new ItemStack(Items.STONE_BRICK_SLAB,64));}
            var held=supply(scene.colony(),level);
            test.assertTrue(held!=null && held.contains("all assigned"),"An impossible storage route must retain its honest dispatcher hold: "+held);
            unchanged(test,scene,hall,"Full destination");
            clear(hall.getInventory());
            scene.person().setPaused(true);
            supply(scene.colony(),level);unchanged(test,scene,hall,"Paused employment");scene.person().setPaused(false);
            scene.builder().getSetting(com.minecolonies.core.colony.buildings.workerbuildings.BuildingBuilder.MODE).trigger();
            supply(scene.colony(),level);unchanged(test,scene,hall,"Manual Builder");scene.builder().getSetting(com.minecolonies.core.colony.buildings.workerbuildings.BuildingBuilder.MODE).trigger();
            FoundingTableGameTest.builderTripState(test,scene,AIWorkerState.START_WORKING);
            supply(scene.colony(),level);unchanged(test,scene,hall,"An actively working Builder");
            test.succeed();
        }finally{IColonyManager.getInstance().deleteColonyByWorld(scene.colony().getID(),false,test.getLevel());}
    }

    @GameTest(template="colony",batch="builder_storage_bill")
    public static void fullCurrentBillAndExistingOwnedCargoCannotBecomeSurplus(GameTestHelper test)throws Exception {
        var scene=scene(test);
        try {
            var level=test.getLevel();var hall=(TileEntityRack)level.getBlockEntity(scene.hall().getID());
            scene.builder().getModule(BuildingModules.BUILDING_RESOURCES).addNeededResource(new ItemStack(Items.WHEAT_SEEDS),192);
            supply(scene.colony(),level);unchanged(test,scene,hall,"Every current-bill item");
            var mark=method("FoundingTimber","markCollectedSupply",com.minecolonies.api.entity.citizen.AbstractEntityCitizen.class,ItemStack.class);
            mark.invoke(null,scene.actor(),new ItemStack(Items.WHEAT_SEEDS,64));
            supply(scene.colony(),level);
            test.assertTrue(!scene.actor().getPersistentData().contains(PARCEL)
                && count(scene.person().getInventory(),Items.WHEAT_SEEDS)==192 && count(hall.getInventory(),Items.WHEAT_SEEDS)==0,
                "Existing raw ownership must not be replaced by a storage-only receipt");
            test.succeed();
        }finally{IColonyManager.getInstance().deleteColonyByWorld(scene.colony().getID(),false,test.getLevel());}
    }

    @GameTest(template="colony",batch="builder_storage_walking",timeoutTicks=1600)
    public static void soleAssignedBuilderPhysicallyWalksItsSurplusToExistingStorage(GameTestHelper test)throws Exception {
        var level=test.getLevel();var at=test.absolutePos(new net.minecraft.core.BlockPos(64000,80,10));
        for(int x=(at.getX()-48)>>4;x<=(at.getX()+48)>>4;x++){
            for(int z=(at.getZ()-48)>>4;z<=(at.getZ()+48)>>4;z++){
                level.getChunk(x,z);level.setChunkForced(x,z,true);
            }
        }
        if(com.ldtteam.structurize.storage.StructurePacks.getStructurePack("Caledonia")==null || !level.isPositionEntityTicking(at)){
            test.runAfterDelay(10,()->{try{soleAssignedBuilderPhysicallyWalksItsSurplusToExistingStorage(test);}catch(Exception e){throw new IllegalStateException(e);}});return;
        }
        var owner=net.neoforged.neoforge.common.util.FakePlayerFactory.get(level,
            new com.mojang.authlib.GameProfile(java.util.UUID.randomUUID(),"BuilderStorageWalk"));
        owner.setPos(Vec3.atBottomCenterOf(at));level.addNewPlayer(owner);
        var colony=(com.minecolonies.core.colony.Colony)IColonyManager.getInstance().createColony(level,at,owner,"Assigned storage walk","Caledonia");
        NativeCoordinatedSiteGameTests.prepareGround(test,colony,at);
        var hall=NativeStrategicGovernorGameTests.hut(test,colony,com.minecolonies.api.blocks.ModBlocks.blockHutTownHall,at,"fundamentals/townhall",1);
        var builder=(com.minecolonies.core.colony.buildings.workerbuildings.BuildingBuilder)NativeStrategicGovernorGameTests.hut(test,colony,
            com.minecolonies.api.blocks.ModBlocks.blockHutBuilder,at.east(26),"fundamentals/builder",1);
        NativeStrategicGovernorGameTests.staff(test,colony,builder,builder.getModule(com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule.class),at.north(2));
        var person=builder.getAllAssignedCitizen().iterator().next();var actor=person.getEntity().orElseThrow();
        actor.setPos(Vec3.atBottomCenterOf(builder.getID().south()));actor.setPersistenceRequired();person.setSaturation(20);
        var home=NativeStrategicGovernorGameTests.hut(test,colony,com.minecolonies.api.blocks.ModBlocks.blockHutHome,at.east(26).south(8),"fundamentals/residence",0);
        var order=com.minecolonies.core.colony.workorders.WorkOrderBuilding.create(com.minecolonies.api.colony.workorders.WorkOrderType.BUILD,home);
        colony.getWorkManager().addWorkOrder(order,true);order.setClaimedBy(builder.getID());builder.setWorkOrder(order);
        for(var entry:java.util.Map.of("planning.realisticProgression","true","planning.hutProcurement","true","growth.enabled","true",
            "strategy.mode","auto","strategy.allowSpending","true").entrySet()){
            test.assertTrue(com.backwards.colonyautopilot.ColonySettings.set(colony,com.backwards.colonyautopilot.ColonySettings.key(entry.getKey()),entry.getValue(),"GameTest",false)==null,
                "The physical storage fixture must use ordinary survival automation settings");
        }
        var scene=new FoundingTableGameTest.BuilderTripScene(colony,hall,builder,person,actor);
        fill(test,scene);new CitizenAI((EntityCitizen)actor);
        var job=person.getJob();var rack=(TileEntityRack)level.getBlockEntity(hall.getID());
        String initial=supply(colony,level);
        test.assertTrue(actor.getPersistentData().contains(PARCEL) && FoundingFood.ownsMovement(actor)
            && count(rack.getInventory(),Items.WHEAT_SEEDS)==0,"The actual dispatcher must start the funded walking route: "+initial);
        var receipt=actor.getPersistentData().getCompound(PARCEL).copy();
        var audit=FoundingMovementAudit.start(test,colony,true);var state=new WalkState(actor.position());
        audit.onObservedTick(observed->{
            boolean finished=false;
            try {
                level.setDayTime(6000);colony.getPackageManager().getCloseSubscribers().add(owner);
                state.walked+=state.previous.distanceTo(actor.position());state.previous=actor.position();
                int stored=count(rack.getInventory(),Items.WHEAT_SEEDS),carried=count(person.getInventory(),Items.WHEAT_SEEDS);
                test.assertTrue(carried+stored==192 && count(person.getInventory(),Items.OAK_SLAB)==24*64
                    && person.getJob()==job && builder.getWorkOrder()==order,"The walking receipt must conserve all existing resources and its native job/order");
                if(stored==64){
                    test.assertTrue(carried==128 && person.getInventory().hasSpace() && state.walked>20
                        && (boolean)method("HutRecipeProcurement","inReach",ServerLevel.class,com.minecolonies.api.entity.citizen.AbstractEntityCitizen.class,net.minecraft.core.BlockPos.class)
                            .invoke(null,level,actor,hall.getID()),"The same assigned Builder must reach the real storage after a continuous physical walk");
                    observed.finish();finished=true;
                    com.mojang.logging.LogUtils.getLogger().info("[BUILDER STORAGE] PASS all assigned, ticks={} walked={} seeds192->bag128+Hall64 active bill/job/order retained",state.ticks,state.walked);
                    test.succeed();return;
                }
                test.assertTrue(stored==0 && carried==192 && receipt.equals(actor.getPersistentData().getCompound(PARCEL)),
                    "Every in-flight observation must retain the same receipt and unspent cargo");
                if(state.ticks%40==0){state.action=supply(colony,level);}
                test.assertTrue(state.ticks++<1400,"Assigned storage route did not arrive: "+state.action+" at "+actor.position());
            }catch(Throwable failure){finished=true;throw failure instanceof RuntimeException r?r:new IllegalStateException(failure);}
            finally{if(finished){IColonyManager.getInstance().deleteColonyByWorld(colony.getID(),false,level);owner.discard();}}
        });
    }

    private static final class WalkState {Vec3 previous;double walked;int ticks;String action;WalkState(Vec3 at){previous=at;}}

    private static FoundingTableGameTest.BuilderTripScene scene(GameTestHelper test)throws Exception {
        var scene=FoundingTableGameTest.builderTripScene(test);var level=test.getLevel();
        scene.actor().setNoAi(true);scene.actor().setPos(Vec3.atBottomCenterOf(scene.builder().getID().south()));
        scene.person().setSaturation(20);new CitizenAI((EntityCitizen)scene.actor());
        fill(test,scene);
        return scene;
    }
    private static void fill(GameTestHelper test,FoundingTableGameTest.BuilderTripScene scene){
        var level=test.getLevel();
        var rack=(TileEntityRack)level.getBlockEntity(scene.builder().getID());
        var hall=(TileEntityRack)level.getBlockEntity(scene.hall().getID());clear(hall.getInventory());
        for(int slot=0;slot<rack.getInventory().getSlots();slot++){rack.getInventory().setStackInSlot(slot,new ItemStack(Items.STONE_BRICK_SLAB,64));}
        var bag=scene.person().getInventory();
        for(int slot=0;slot<bag.getSlots();slot++){bag.setStackInSlot(slot,new ItemStack(slot<3?Items.WHEAT_SEEDS:Items.OAK_SLAB,64));}
        scene.builder().getModule(BuildingModules.BUILDING_RESOURCES).addNeededResource(new ItemStack(Items.OAK_SLAB),24*64);
        FoundingTableGameTest.builderTripState(test,scene,AIWorkerState.INVENTORY_FULL);
        test.assertTrue(bag.getSlots()==27 && !bag.hasSpace() && rack.getFreeSlots()==0,
            "The regression must reproduce all 27 pockets and the native Builder rack being full");
    }
    private static void unchanged(GameTestHelper test,FoundingTableGameTest.BuilderTripScene scene,TileEntityRack hall,String label){
        test.assertTrue(!scene.actor().getPersistentData().contains(PARCEL) && count(scene.person().getInventory(),Items.WHEAT_SEEDS)==192
            && count(scene.person().getInventory(),Items.OAK_SLAB)==24*64 && count(hall.getInventory(),Items.WHEAT_SEEDS)==0
            && !FoundingFood.ownsMovement(scene.actor()),label+" must not create a transfer, move ingredients or take movement ownership");
    }
    private static String supply(IColony colony,ServerLevel level)throws Exception {
        var hall=(TileEntityRack)level.getBlockEntity(colony.getServerBuildingManager().getTownHall().getID());
        for(var key:java.util.List.of("colonyautopilot:next_forage","colonyautopilot:next_specialist_tools","colonyautopilot:next_paid_field")){
            hall.getPersistentData().putLong(key,level.getGameTime()+80);
        }
        return (String)method("HutRecipeProcurement","supplyFirstBuilder",IColony.class,ServerLevel.class).invoke(null,colony,level);
    }
    private static void clear(net.neoforged.neoforge.items.IItemHandlerModifiable bag){for(int i=0;i<bag.getSlots();i++){bag.setStackInSlot(i,ItemStack.EMPTY);}}
    private static int count(net.neoforged.neoforge.items.IItemHandler bag,net.minecraft.world.item.Item item){int n=0;for(int i=0;i<bag.getSlots();i++){var stack=bag.getStackInSlot(i);if(stack.is(item)){n+=stack.getCount();}}return n;}
    private static java.lang.reflect.Method method(String owner,String name,Class<?>...args)throws Exception{var m=Class.forName("com.backwards.colonyautopilot."+owner).getDeclaredMethod(name,args);m.setAccessible(true);return m;}
}
