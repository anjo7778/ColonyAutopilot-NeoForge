// GPL-3.0. Funded native food-haul controls; not an autonomous founding fixture.
package fixture;

import com.backwards.colonyautopilot.ColonySettings;
import com.backwards.colonyautopilot.FoundingFood;
import com.ldtteam.structurize.storage.StructurePacks;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.permissions.Action;
import com.minecolonies.api.entity.citizen.AbstractEntityCitizen;
import com.minecolonies.core.colony.Colony;
import com.minecolonies.core.colony.buildings.modules.BuildingExtensionsModule;
import com.minecolonies.core.colony.buildings.modules.MinimumStockModule;
import com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingFarmer;
import com.minecolonies.core.entity.ai.minimal.EntityAIEatTask;
import com.minecolonies.core.entity.citizen.EntityCitizen;
import com.minecolonies.core.tileentities.TileEntityRack;
import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.items.IItemHandler;

import java.lang.reflect.Method;
import java.util.Map;
import java.util.UUID;

@GameTestHolder("colonyautopilot_farm_food")
@PrefixGameTestTemplate(false)
public final class FarmFoodRecoveryGameTest {
    @GameTest(template="colony", batch="farm_food_actual_walk", timeoutTicks=1600)
    public static void remoteRegisteredHarvestWalksToHallAndWaitsForStorage(GameTestHelper test) throws Exception {
        if(StructurePacks.getStructurePack("Caledonia")==null){
            test.runAfterDelay(10,()->retry(test,true));return;
        }
        var s=scene(test,"FarmFoodWalk");
        s.source().getInventory().setStackInSlot(0,new ItemStack(Items.WHEAT,36));
        s.source().getInventory().setStackInSlot(1,new ItemStack(Items.WHEAT_SEEDS,64));
        for(int slot=0;slot<s.hallRack().getInventory().getSlots();slot++){
            s.hallRack().getInventory().setStackInSlot(slot,new ItemStack(Items.COBBLESTONE,64));
        }
        // A full Hall can legitimately relocate surplus to another workplace.
        // Fill the other native recipient too so this boundary is genuinely a
        // storage refusal, while all wheat still lives in the distant rack.
        for(int slot=0;slot<s.anchor().getInventory().getSlots();slot++){
            s.anchor().getInventory().setStackInSlot(slot,new ItemStack(Items.COBBLESTONE,64));
        }
        var holding=s.hall().getID().south(4);
        s.level().setBlockAndUpdate(holding,Blocks.CHEST.defaultBlockState());
        var container=(ChestBlockEntity)s.level().getBlockEntity(holding);
        test.assertTrue(count(s.anchor().getInventory(),Items.WHEAT)==0 && count(s.source().getInventory(),Items.WHEAT)==36,
            "Only the distant registered Farm rack may hold the seeded harvest");
        // The public food review must admit a healthy assigned Farmer to refill
        // a low Hall, before its ordinary >=16 saturation harvest branch.
        var first=(String)method("FoundingFood","review",IColony.class,ServerLevel.class,IBuilding.class)
            .invoke(null,s.colony(),s.level(),s.hall());
        test.assertTrue(first!=null && first.startsWith("walking") && count(s.source().getInventory(),Items.WHEAT)==36
            && count(s.person().getInventory(),Items.WHEAT)==0 && FoundingFood.ownsMealMovement(s.actor()),
            "A healthy Farmer must begin a real food-rack journey without remote extraction: "+first);
        assertNativeHungerKeepsPath(test,s);
        var state=new WalkState();
        state.previous=s.actor().position();state.lastTick=s.level().getGameTime();
        state.cobblestone=count(s.anchor().getInventory(),Items.COBBLESTONE)+count(s.hallRack().getInventory(),Items.COBBLESTONE);
        test.runAfterDelay(1,()->walk(test,s,container,state,0));
    }

    private static void walk(GameTestHelper test,Scene s,ChestBlockEntity container,WalkState state,int ticks){
        boolean done=false;
        try {
            // This focused haul fixture holds daytime; the separate settlement
            // continuation retains ordinary daylight, hunger and crop growth.
            s.level().setDayTime(6000);
            s.colony().getPackageManager().getCloseSubscribers().add(s.owner());
            var position=s.actor().position();
            double step=position.distanceTo(state.previous);
            test.assertTrue(s.level().getGameTime()==state.lastTick+1 && step<=1.5,
                "Food walk must be observed every tick without a teleport: step="+step+" from="+state.previous+" to="+position);
            state.walked+=step;state.maxStep=Math.max(state.maxStep,step);state.previous=position;state.lastTick=s.level().getGameTime();
            String action=recover(s);
            if(ticks%200==0){
                var job=(com.minecolonies.core.colony.jobs.JobFarmer)s.person().getJob();
                com.mojang.logging.LogUtils.getLogger().info("[FARM FOOD] walk tick={} pos={} nativeAI={} job={} nav={} done={} ownMeal={} action={} goals={}",
                    ticks,s.actor().position(),((EntityCitizen)s.actor()).getCitizenAI().getState(),job.getWorkerAI()==null?"none":job.getWorkerAI().getState(),
                    s.actor().getNavigation().getTargetPos(),s.actor().getNavigation().isDone(),FoundingFood.ownsMealMovement(s.actor()),action,
                    s.actor().goalSelector.getAvailableGoals().stream().filter(g->g.isRunning()).map(g->g.getGoal().toString()).toList());
            }
            int source=count(s.source().getInventory(),Items.WHEAT);
            int carried=count(s.person().getInventory(),Items.WHEAT);
            int hall=count(s.hallRack().getInventory(),Items.WHEAT);
            test.assertTrue(source+carried+hall==36,"Food haul changed the physical wheat total: "+source+"/"+carried+"/"+hall+"; "+action);
            int cobblestone=count(s.anchor().getInventory(),Items.COBBLESTONE)+count(s.hallRack().getInventory(),Items.COBBLESTONE)
                +count(s.source().getInventory(),Items.COBBLESTONE)+count(s.person().getInventory(),Items.COBBLESTONE);
            for(int slot=0;slot<container.getContainerSize();slot++){
                if(container.getItem(slot).is(Items.COBBLESTONE)){cobblestone+=container.getItem(slot).getCount();}
            }
            test.assertTrue(cobblestone==state.cobblestone,"The full-storage boundary must conserve every real blocker");
            test.assertTrue(count(s.source().getInventory(),Items.WHEAT_SEEDS)==64,"Food recovery took native planting seed");
            test.assertTrue(s.person().getJob()==s.job() && s.person().getWorkBuilding()==s.farm(),"Food recovery replaced the native Farmer's job");
            if(carried==12 && !state.pickedUp){
                state.pickedUp=true;
                test.assertTrue(source==24 && hall==0 && inReach(s,s.source().getBlockPos())
                    && s.actor().position().distanceToSqr(s.start())>64,"The exact twelve-wheat pickup must occur after a real distant walk");
                recover(s); // Establish the Hall-bound cargo journey, still at its source.
                test.assertTrue(count(s.hallRack().getInventory(),Items.WHEAT)==0 && FoundingFood.ownsMealMovement(s.actor()),
                    "Paid wheat must remain carried, and own meal navigation, until the return walk arrives");
                assertNativeHungerKeepsPath(test,s);
            }
            if(state.pickedUp && !state.freed && inReach(s,s.hall().getID())){
                test.assertTrue(carried==12 && hall==0 && source==24 && action!=null && action.contains("rack space"),
                    "An actually full Hall must reject the food without deleting or remotely inserting it: "+action);
                // Move one real blocker stack into a real chest; the test opens
                // receiving room without deleting any of the fixture's supplies.
                var moved=s.hallRack().getInventory().extractItem(0,64,false);
                test.assertTrue(moved.is(Items.COBBLESTONE) && moved.getCount()==64 && container.isEmpty(),"Storage relief must conserve its exact blocker stack");
                container.setItem(0,moved);container.setChanged();
                state.freed=true;
            }
            if(hall==12){
                test.assertTrue(state.pickedUp && state.freed && carried==0 && source==24 && inReach(s,s.hall().getID())
                    && container.getItem(0).is(Items.COBBLESTONE) && container.getItem(0).getCount()==64,
                    "The same paid batch must reach Hall only after the return walk and real storage relief");
                test.assertTrue(!(boolean)method("FoundingTimber","carrying",AbstractEntityCitizen.class).invoke(null,s.actor()),
                    "Completed wheat cargo must clear its physical receipt");
                test.assertTrue(recover(s)==null && count(s.hallRack().getInventory(),Items.WHEAT)==12
                    && count(s.source().getInventory(),Items.WHEAT)==24,"A filled twelve-wheat target must not request or duplicate a second batch");
                done=true;
                com.mojang.logging.LogUtils.getLogger().info("[FARM FOOD] PASS actual walk: registered rack36 ->24, carried12 ->0, Hall0 ->12; full-Hall refusal retained12; blocker64 conserved; seed64 unchanged; ticks={} distance={} maximumStep={}",ticks,state.walked,state.maxStep);
                test.succeed();return;
            }
            test.assertTrue(ticks<1500,"Native food walk did not finish: "+action+" source="+source+" bag="+carried+" Hall="+hall+" pos="+s.actor().position()+" owns="+FoundingFood.ownsMealMovement(s.actor())+" goals="+s.actor().goalSelector.getAvailableGoals());
            test.runAfterDelay(1,()->walk(test,s,container,state,ticks+1));
        } catch(Throwable error){done=true;throw failure(error);}
        finally {if(done){remove(s);}}
    }

    @GameTest(template="colony", batch="farm_food_reservation_controls", timeoutTicks=300)
    public static void nativeReservesFullCargoAndProtectedRacksRetainEveryItem(GameTestHelper test) throws Exception {
        if(StructurePacks.getStructurePack("Caledonia")==null){test.runAfterDelay(10,()->retry(test,false));return;}
        var s=scene(test,"FarmFoodControls");s.actor().setNoAi(true);
        try {
            s.hallRack().getInventory().setStackInSlot(0,new ItemStack(Items.WHEAT,2));
            s.anchor().getInventory().setStackInSlot(0,new ItemStack(Items.WHEAT,64));
            s.source().getInventory().setStackInSlot(0,new ItemStack(Items.WHEAT,33));
            s.source().getInventory().setStackInSlot(1,new ItemStack(Items.WHEAT_SEEDS,64));
            var field=NativeFarmTeamGameTests.field(test,s.colony(),s.farm().getID().north(4));
            test.assertTrue(s.farm().getModule(BuildingExtensionsModule.class).assignExtension(field),"Seed-reserve fixture needs a real configured native field");
            s.farm().getModule(MinimumStockModule.class).addMinimumStock(new ItemStack(Items.WHEAT),1);
            test.assertTrue(s.farm().getRequiredItemsAndAmount().entrySet().stream()
                .anyMatch(e->e.getKey().test(new ItemStack(Items.WHEAT_SEEDS)) && e.getValue().getA()==64),"A real native wheat field must reserve its 64 planting seeds");
            for(var protectedHut:java.util.List.of(s.farm(),s.hall())){
                shield(s,protectedHut,true);
                test.assertTrue(recover(s)==null && allWheat(s)==99,"Protected native hut must retain all existing food");
                shield(s,protectedHut,false);
            }
            var permissions=s.colony().getPermissions();
            permissions.setPermission(permissions.getRankOwner(),Action.OPEN_CONTAINER,false);
            try {test.assertTrue(recover(s)==null && allWheat(s)==99,"Denied native container permission must prevent food pickup");}
            finally {permissions.setPermission(permissions.getRankOwner(),Action.OPEN_CONTAINER,true);}
            protectRack(s,true);
            test.assertTrue(recover(s)==null && allWheat(s)==99,"A protected registered-container column must not surrender its harvest");
            protectRack(s,false);
            var bag=s.person().getInventory();
            for(int slot=0;slot<bag.getSlots();slot++){bag.setStackInSlot(slot,new ItemStack(Items.COBBLESTONE,64));}
            int blockers=count(bag,Items.COBBLESTONE);
            test.assertTrue(recover(s)==null && allWheat(s)==99 && count(bag,Items.COBBLESTONE)==blockers,
                "An actually full cargo inventory must leave every wheat and blocker where it was");
            // Move the actual cargo blockers into real test storage rather than
            // deleting them when opening room for the positive arrival control.
            var stores=new java.util.ArrayList<ChestBlockEntity>();
            for(int index=0;index<Math.ceilDiv(bag.getSlots(),27);index++){
                var pos=s.farm().getID().south(6).east(index*2);
                s.level().setBlockAndUpdate(pos,Blocks.CHEST.defaultBlockState());
                stores.add((ChestBlockEntity)s.level().getBlockEntity(pos));
            }
            for(int slot=0;slot<bag.getSlots();slot++){
                stores.get(slot/27).setItem(slot%27,bag.extractItem(slot,64,false));
            }
            test.assertTrue(stores.stream().mapToInt(chest->{int n=0;for(int i=0;i<chest.getContainerSize();i++){n+=chest.getItem(i).getCount();}return n;}).sum()==blockers
                && count(bag,Items.COBBLESTONE)==0,"Opening cargo space must conserve the actual full-inventory blockers");
            // These direct arrival controls use a NoAI actor. The other test is
            // the actual native movement and full receiving-storage control.
            s.actor().setPos(Vec3.atBottomCenterOf(s.source().getBlockPos().south()));
            var action=recover(s);
            test.assertTrue(action!=null && action.startsWith("collected 10") && count(bag,Items.WHEAT)==10
                && count(s.anchor().getInventory(),Items.WHEAT)==64 && count(s.source().getInventory(),Items.WHEAT)==23
                && count(s.source().getInventory(),Items.WHEAT_SEEDS)==64 && count(s.hallRack().getInventory(),Items.WHEAT)==2 && allWheat(s)==99,
                "Native keep rules across separate racks must preserve64 reserved wheat and64 seed while collecting only12 minus2 existing Hall wheat: "+action);
            recover(s);
            test.assertTrue(allWheat(s)==99 && count(s.hallRack().getInventory(),Items.WHEAT)==2 && count(bag,Items.WHEAT)==10,
                "A distant paid batch must not appear at the Hall before arrival");
            test.assertTrue(FoundingFood.ownsMealMovement(s.actor()),"Healthy Farmer's real Hall-bound food cargo must own its route");
            var wander=new com.minecolonies.core.entity.ai.minimal.EntityAICitizenWander((EntityCitizen)s.actor(),1);
            for(var name:java.util.List.of("leisureSite","walkTo")){
                var fieldTarget=wander.getClass().getDeclaredField(name);fieldTarget.setAccessible(true);fieldTarget.set(wander,s.farm().getID());
            }
            var current=((EntityCitizen)s.actor()).getCitizenAI().getState();
            var route=s.actor().getNavigation().getPathResult();
            for(var name:java.util.List.of("decide","goToLeisureSite","wanderAtLeisureSite","readABook")){
                var callback=wander.getClass().getDeclaredMethod(name);callback.setAccessible(true);
                test.assertTrue(callback.invoke(wander)==current && s.actor().getNavigation().getPathResult()==route && allWheat(s)==99,
                    "Native leisure callback must retain state/route/paid food while the errand owns movement: "+name);
            }
            setting(test,s.colony(),"strategy.mode","paused");
            test.assertTrue(!FoundingFood.ownsMealMovement(s.actor()),"Pausing Autopilot must release food-route authority");
            var leisure=wander.getClass().getDeclaredMethod("goToLeisureSite");leisure.setAccessible(true);leisure.invoke(wander);
            test.assertTrue(s.actor().getNavigation().getPathResult()!=route && allWheat(s)==99,
                "After pause the same native leisure target must resume navigation without altering paid food");
            setting(test,s.colony(),"strategy.mode","auto");
            s.actor().setPos(Vec3.atBottomCenterOf(s.hall().getID().south()));
            recover(s);
            test.assertTrue(count(s.hallRack().getInventory(),Items.WHEAT)==12 && count(bag,Items.WHEAT)==0 && allWheat(s)==99,
                "Arrival must transfer the same ten paid units exactly once");
            test.assertTrue(recover(s)==null && allWheat(s)==99,"A repeated filled-target review must not duplicate cargo");
            com.mojang.logging.LogUtils.getLogger().info("[FARM FOOD] PASS native controls:64 wheat reserve +64 planting seed protected; Hall2 + exact10 pickup ->12; protected huts/rack, denied container access, full cargo and pause respected; total99 wheat conserved");
            test.succeed();
        } finally {remove(s);}
    }

    private static Scene scene(GameTestHelper test,String name) throws Exception {
        var level=test.getLevel();
        // A remote source must be outside the vanilla GameTest barrier box as
        // well as outside item reach; use the established native travel setup.
        var at=test.absolutePos(new BlockPos(6400,80,10));
        var owner=FakePlayerFactory.get(level,new GameProfile(UUID.randomUUID(),name));
        owner.setPos(Vec3.atBottomCenterOf(at));level.addNewPlayer(owner);
        var colony=(Colony)IColonyManager.getInstance().createColony(level,at,owner,name,"Caledonia");
        test.assertTrue(colony!=null,"Could not create funded native food-haul colony");
        NativeCoordinatedSiteGameTests.prepareGround(test,colony,at);
        var hall=NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutTownHall,at,"fundamentals/townhall",0);
        var farm=(BuildingFarmer)NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutFarmer,at.east(10),"agriculture/horticulture/farmer",1);
        var rackPos=at.east(17);
        level.setBlockAndUpdate(rackPos,ModBlocks.blockRack.defaultBlockState());
        farm.registerBlockPosition(level.getBlockState(rackPos),rackPos,level);
        test.assertTrue(farm.getContainers().contains(rackPos),"Native Farmer must own the actual remote source rack");
        var start=Vec3.atBottomCenterOf(at.north(2));
        NativeStrategicGovernorGameTests.staff(test,colony,farm,farm.getModule(WorkerBuildingModule.class),at.north(2));
        var person=farm.getAllAssignedCitizen().iterator().next();var actor=person.getEntity().orElseThrow();
        actor.setPos(start);actor.setPersistenceRequired();person.setSaturation(20);
        for(int slot=0;slot<person.getInventory().getSlots();slot++){person.getInventory().setStackInSlot(slot,ItemStack.EMPTY);}
        person.getInventory().setStackInSlot(0,new ItemStack(Items.WOODEN_HOE));
        for(var entry:Map.of("planning.realisticProgression","true","planning.hutProcurement","true",
            "growth.enabled","true","strategy.mode","auto","strategy.allowSpending","true").entrySet()){
            setting(test,colony,entry.getKey(),entry.getValue());
        }
        var hallRack=(TileEntityRack)level.getBlockEntity(hall.getID());
        level.setBlockAndUpdate(at.west(),Blocks.CRAFTING_TABLE.defaultBlockState());
        hallRack.getPersistentData().putLong("colonyautopilot:founding_table",at.west().asLong());
        return new Scene(level,colony,owner,hall,farm,person,actor,(TileEntityRack)level.getBlockEntity(rackPos),
            (TileEntityRack)level.getBlockEntity(farm.getID()),hallRack,start,person.getJob());
    }

    private static void assertNativeHungerKeepsPath(GameTestHelper test,Scene s) throws Exception {
        var task=new EntityAIEatTask((EntityCitizen)s.actor());
        var check=task.getClass().getDeclaredMethod("goToHut");check.setAccessible(true);
        var path=s.actor().getNavigation().getPathResult();
        check.invoke(task);
        test.assertTrue(s.actor().getNavigation().getPathResult()==path,"Native hunger must not redirect the authorized rack or Hall-bound food trip");
    }
    private static String recover(Scene s) throws Exception {
        return (String)method("HutRecipeProcurement","recoverFoodGrain",IColony.class,ServerLevel.class,IBuilding.class,AbstractEntityCitizen.class)
            .invoke(null,s.colony(),s.level(),s.hall(),s.actor());
    }
    private static boolean inReach(Scene s,BlockPos position) throws Exception {
        return (boolean)method("HutRecipeProcurement","inReach",ServerLevel.class,AbstractEntityCitizen.class,BlockPos.class).invoke(null,s.level(),s.actor(),position);
    }
    private static int count(IItemHandler inventory,Item item){int n=0;for(int slot=0;slot<inventory.getSlots();slot++){var stack=inventory.getStackInSlot(slot);if(stack.is(item)){n+=stack.getCount();}}return n;}
    private static int allWheat(Scene s){return count(s.anchor().getInventory(),Items.WHEAT)+count(s.source().getInventory(),Items.WHEAT)+count(s.hallRack().getInventory(),Items.WHEAT)+count(s.person().getInventory(),Items.WHEAT);}
    private static void shield(Scene s,IBuilding building,boolean enabled) throws Exception {
        method("DashboardSiteSettings","setBuilding",IColony.class,BlockPos.class,ResourceLocation.class,boolean.class)
            .invoke(null,s.colony(),building.getID(),BuiltInRegistries.BLOCK.getKey(building.getBuildingType().getBuildingBlock()),enabled);
    }
    private static void protectRack(Scene s,boolean enabled) throws Exception {
        var zones=method("ProtectedZones","get",ServerLevel.class).invoke(null,s.level());
        var pos=s.source().getBlockPos();
        if(enabled){
            var type=Class.forName("com.backwards.colonyautopilot.SiteSelector$Footprint");
            var constructor=type.getDeclaredConstructor(int.class,int.class,int.class,int.class);constructor.setAccessible(true);
            var add=zones.getClass().getDeclaredMethod("add",int.class,type);add.setAccessible(true);
            add.invoke(zones,s.colony().getID(),constructor.newInstance(pos.getX(),pos.getZ(),pos.getX(),pos.getZ()));
        }else{
            var remove=zones.getClass().getDeclaredMethod("removeAt",int.class,int.class,int.class);remove.setAccessible(true);remove.invoke(zones,s.colony().getID(),pos.getX(),pos.getZ());
        }
    }
    private static void setting(GameTestHelper test,IColony colony,String key,String value){test.assertTrue(ColonySettings.set(colony,ColonySettings.key(key),value,"GameTest",false)==null,"Could not set "+key);}
    private static Method method(String type,String name,Class<?>...args) throws Exception {var m=Class.forName("com.backwards.colonyautopilot."+type).getDeclaredMethod(name,args);m.setAccessible(true);return m;}
    private static void remove(Scene s){IColonyManager.getInstance().deleteColonyByWorld(s.colony().getID(),false,s.level());s.owner().discard();}
    private static RuntimeException failure(Throwable error){return error instanceof RuntimeException runtime?runtime:new IllegalStateException(error);}
    private static void retry(GameTestHelper test,boolean walk){try{if(walk){remoteRegisteredHarvestWalksToHallAndWaitsForStorage(test);}else{nativeReservesFullCargoAndProtectedRacksRetainEveryItem(test);}}catch(Exception e){throw failure(e);}}
    private static final class WalkState {boolean pickedUp,freed;Vec3 previous;long lastTick;int cobblestone;double walked,maxStep;}
    private record Scene(ServerLevel level,Colony colony,FakePlayer owner,IBuilding hall,BuildingFarmer farm,ICitizenData person,
        AbstractEntityCitizen actor,TileEntityRack source,TileEntityRack anchor,TileEntityRack hallRack,Vec3 start,Object job){}
}
