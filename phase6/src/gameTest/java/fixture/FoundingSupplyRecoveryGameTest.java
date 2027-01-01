package fixture;

import com.backwards.colonyautopilot.ColonySettings;
import com.backwards.colonyautopilot.FoundingFood;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.entity.ai.statemachine.states.AIWorkerState;
import com.minecolonies.api.entity.citizen.AbstractEntityCitizen;
import com.minecolonies.core.colony.buildings.modules.BuildingModules;
import com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule;
import com.minecolonies.core.entity.ai.workers.AbstractEntityAIBasic;
import com.minecolonies.core.tileentities.TileEntityRack;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** Funded native subsystem regressions; continued settlement is tested separately. */
@GameTestHolder("colonyautopilot_founder_recovery")
@PrefixGameTestTemplate(false)
public final class FoundingSupplyRecoveryGameTest {
    @GameTest(template="colony",batch="founding_native_navigation",timeoutTicks=120)
    public static void pendingNativeRequestDoesNotRedirectAuthorizedFoundingTrip(GameTestHelper test) throws Exception {
        var scene=FoundingTableGameTest.builderTripScene(test);
        try {
            var actor=scene.actor();
            actor.setNoAi(true);
            actor.setPos(Vec3.atBottomCenterOf(scene.hall().getID().west(12)));
            var job=scene.person().getJob();
            var order=scene.builder().getWorkOrder();
            var token=scene.builder().createRequest(scene.person(),new com.minecolonies.api.colony.requestsystem.requestable.Stack(new ItemStack(Items.DIAMOND),1,1),false);
            var wait=AbstractEntityAIBasic.class.getDeclaredMethod("lookForRequests");wait.setAccessible(true);
            var ai=((com.minecolonies.core.colony.jobs.JobBuilder)job).getWorkerAI();
            var goalMethod=method("FoundingFood","walkToTask",ServerLevel.class,AbstractEntityCitizen.class,BlockPos.class);
            var target=scene.hall().getID().south(12);
            actor.getNavigation().moveTo(target.getX()+.5,target.getY(),target.getZ()+.5,1);
            var originalPath=actor.getNavigation().getPathResult();
            goalMethod.invoke(null,test.getLevel(),actor,target);
            test.assertTrue(FoundingFood.ownsMovement(actor),"The blocked Builder must own a valid founding errand");
            var state=wait.invoke(ai);
            test.assertTrue(state==AIWorkerState.NEEDS_ITEM && actor.getNavigation().getPathResult()==originalPath,
                "Native request polling must preserve the real errand's navigation, while still waiting for its original request");
            test.assertTrue(scene.colony().getRequestManager().getRequestForToken(token)!=null && scene.person().getJob()==job && scene.builder().getWorkOrder()==order,
                "Movement ownership must retain request, native job and construction order");
            ColonySettings.set(scene.colony(),ColonySettings.key("strategy.mode"),"paused","GameTest",false);
            test.assertTrue(!FoundingFood.ownsMovement(actor),"Pausing Autopilot must immediately release its movement authority");
            wait.invoke(ai);
            test.assertTrue(actor.getNavigation().getPathResult()!=originalPath,
                "Without a valid founding owner, native request navigation must run again");
            test.succeed();
        } finally {IColonyManager.getInstance().deleteColonyByWorld(scene.colony().getID(),false,test.getLevel());}
    }

    @GameTest(template="colony",batch="founding_stalled_harvest",timeoutTicks=800)
    public static void stalledHarvestReleasesMovementAndPreservesPaidConstruction(GameTestHelper test) throws Exception {
        var scene=FoundingTableGameTest.builderTripScene(test);
        var actor=scene.actor();actor.setNoAi(true);
        test.getLevel().setChunkForced(actor.blockPosition().getX()>>4,actor.blockPosition().getZ()>>4,true);
        scene.person().setSaturation(20);
        scene.builder().createRequest(scene.person(),new com.minecolonies.api.colony.requestsystem.requestable.Stack(new ItemStack(Items.DIAMOND),1,1),false);
        var food=(TileEntityRack)test.getLevel().getBlockEntity(scene.hall().getID());
        food.getInventory().setStackInSlot(0,new ItemStack(Items.BREAD,16));
        food.getInventory().setStackInSlot(1,new ItemStack(Items.WHEAT,32));
        var paid=new ItemStack(Items.COBBLESTONE,8);
        scene.person().getInventory().setStackInSlot(0,paid.copy());
        scene.builder().getModule(BuildingModules.BUILDING_RESOURCES).addNeededResource(new ItemStack(Items.COBBLESTONE),16);
        method("FoundingTimber","markCollectedSupply",AbstractEntityCitizen.class,ItemStack.class).invoke(null,actor,paid.copy());
        var order=scene.builder().getWorkOrder();var job=scene.person().getJob();
        var target=actor.blockPosition().above(24);
        test.getLevel().setBlockAndUpdate(target,Blocks.STONE.defaultBlockState());
        var raw=Class.forName("com.backwards.colonyautopilot.FoundingTimber$Raw");
        var stone=raw.getDeclaredField("STONE");stone.setAccessible(true);
        method("FoundingFood","walkToSupply",ServerLevel.class,AbstractEntityCitizen.class,BlockPos.class,BlockPos.class,raw,ItemStack.class)
            .invoke(null,test.getLevel(),actor,target,scene.hall().getID(),stone.get(null),ItemStack.EMPTY);
        var goal=actor.goalSelector.getAvailableGoals().stream().map(g->g.getGoal())
            .filter(g->g.getClass().getSimpleName().equals("ForageTrip")).findFirst().orElseThrow();
        test.assertTrue(FoundingFood.ownsMovement(actor),"The funded waiting Builder's harvest trip must start");
        // This is a real partial paid batch being extended for the same bill.
        // NoAI and an overhead source isolate elapsed ticks without progress;
        // no saved timer, completion counter or delivery is rewritten.
        // Observe the release in the same real tick. The ordinary planner may
        // legitimately reuse this goal for a paid return trip on a later tick.
        // Waiting until tick 720 and rejecting every new movement conflates
        // successful recovery with a subsequent, useful delivery.
        boolean[] finished={false};
        for(int tick=1;tick<=700;tick++){
            test.runAtTickTime(tick,()->{
                if(finished[0]){return;}
                goal.tick();
                if(actor.getPersistentData().getCompound("colonyautopilot:founding_detours").getLong(Long.toString(target.asLong()))
                    <=test.getLevel().getGameTime()){return;}
                finished[0]=true;
                try {
                    test.assertTrue(!FoundingFood.ownsMovement(actor),"The stalled harvest must release movement when its exact target is deferred");
                    test.assertTrue(scene.person().getJob()==job && scene.builder().getWorkOrder()==order
                        && ItemStack.matches(paid,scene.person().getInventory().getStackInSlot(0)),
                        "Stall recovery must preserve the active order, employment and real paid cargo");
                    test.assertTrue(test.getLevel().getBlockState(target).is(Blocks.STONE),"A failed journey cannot remotely harvest its target");
                    test.succeed();
                } finally {IColonyManager.getInstance().deleteColonyByWorld(scene.colony().getID(),false,test.getLevel());}
            });
        }
        test.runAtTickTime(720,()->{
            if(finished[0]){return;}
            try {
                test.assertTrue(false,"A harvest with no progress must release and defer its target before the old long expiry: age="
                    +actor.tickCount+" time="+test.getLevel().getGameTime()+" position="+actor.position()+" goal="+goal+" memory="
                    +actor.getPersistentData().getCompound("colonyautopilot:founding_trip"));
            } finally {IColonyManager.getInstance().deleteColonyByWorld(scene.colony().getID(),false,test.getLevel());}
        });
    }

    @GameTest(template="colony",batch="founding_stair_supply",timeoutTicks=120)
    public static void nativeStairBillCollectsAvailableForesterInputs(GameTestHelper test) throws Exception {
        var scene=FoundingTableGameTest.builderTripScene(test);
        try {
            var level=test.getLevel();var colony=scene.colony();var hall=scene.hall();
            var source=(TileEntityRack)level.getBlockEntity(hall.getID());
            source.getInventory().setStackInSlot(0,new ItemStack(Items.BREAD,16));
            source.getInventory().setStackInSlot(1,new ItemStack(Items.WHEAT,32));
            var forester=NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutLumberjack,hall.getID().west(6),"fundamentals/lumberjack",1);
            // Keep native fixture spawning inside the entity-ticking test box;
            // the registered source may sit in a merely loaded adjacent chunk.
            NativeStrategicGovernorGameTests.staff(test,colony,forester,forester.getModule(WorkerBuildingModule.class),hall.getID().south(2));
            var rack=(TileEntityRack)level.getBlockEntity(forester.getID());
            rack.getInventory().setStackInSlot(0,new ItemStack(Items.SPRUCE_LOG,47));
            var actor=scene.actor();actor.setNoAi(true);scene.person().setSaturation(20);
            actor.setPos(Vec3.atBottomCenterOf(forester.getID().south()));
            var resources=scene.builder().getModule(BuildingModules.BUILDING_RESOURCES);
            resources.addNeededResource(new ItemStack(Items.SPRUCE_LOG),52);
            resources.addNeededResource(new ItemStack(Items.SPRUCE_STAIRS),74);
            resources.addNeededResource(new ItemStack(Items.WHITE_BED),4);
            scene.person().getInventory().setStackInSlot(0,new ItemStack(Items.SPRUCE_LOG,52));
            scene.person().getInventory().setStackInSlot(1,new ItemStack(Items.SPRUCE_STAIRS,16));
            var result=method("HutRecipeProcurement","supplyFirstBuilder",IColony.class,ServerLevel.class).invoke(null,colony,level);
            test.assertTrue(rack.getInventory().getStackInSlot(0).getCount()<47,
                "Real stored spruce must supply the unpaid stair ingredients before another wild-tree trip: "+result);
            test.assertTrue(scene.person().getInventory().getStackInSlot(0).getCount()>=52 && scene.builder().getNeededResources().values().stream()
                .anyMatch(line->line.getItemStack().is(Items.SPRUCE_LOG) && line.getAmount()==52),
                "The direct 52-log construction bill must remain funded and unchanged");
            test.succeed();
        } finally {IColonyManager.getInstance().deleteColonyByWorld(scene.colony().getID(),false,test.getLevel());}
    }

    @GameTest(template="colony",batch="founding_entity_reach",timeoutTicks=120)
    public static void sheepErrandContinuesPastBlockReachUntilShearingRange(GameTestHelper test) throws Exception {
        var scene=FoundingTableGameTest.builderTripScene(test);
        try {
            var level=test.getLevel();var actor=scene.actor();actor.setNoAi(true);scene.person().setSaturation(20);
            var sheep=net.minecraft.world.entity.EntityType.SHEEP.create(level);
            test.assertTrue(sheep!=null,"Native sheep must be available");
            var at=scene.hall().getID().west(12).south(16);
            sheep.setPos(Vec3.atBottomCenterOf(at));sheep.setNoAi(true);level.addFreshEntity(sheep);
            actor.setPos(sheep.position().add(0,0,-3.2));
            scene.person().getInventory().setStackInSlot(0,new ItemStack(Items.SHEARS));
            test.assertTrue(actor.distanceToSqr(sheep)>9 && (boolean)method("HutRecipeProcurement","inReach",ServerLevel.class,AbstractEntityCitizen.class,BlockPos.class)
                .invoke(null,level,actor,sheep.blockPosition()),"The regression needs block reach but insufficient real entity interaction range");
            var result=method("FoundingWool","collect",IColony.class,ServerLevel.class,com.minecolonies.api.colony.buildings.IBuilding.class,AbstractEntityCitizen.class)
                .invoke(null,scene.colony(),level,scene.hall(),actor);
            var goal=actor.goalSelector.getAvailableGoals().stream().map(g->g.getGoal())
                .filter(g->g.getClass().getSimpleName().equals("ForageTrip")).findFirst().orElseThrow();
            goal.tick();
            test.assertTrue(FoundingFood.ownsMovement(actor),"The unpaid wool errand must keep walking at the old block-reach stopping point: "+result);
            test.assertTrue(!sheep.isSheared() && scene.person().getInventory().getStackInSlot(0).getDamageValue()==0,
                "Starting a distant shearing errand must not create wool or spend tool durability remotely");
            sheep.discard();
            test.assertTrue(!FoundingFood.ownsMovement(actor),"A vanished animal must release its errand immediately");
            test.succeed();
        } finally {IColonyManager.getInstance().deleteColonyByWorld(scene.colony().getID(),false,test.getLevel());}
    }

    @GameTest(template="colony",batch="founding_native_meal_navigation",timeoutTicks=120)
    public static void nativeHungerPreservesTheErrandThatMakesItsMissingMeal(GameTestHelper test) throws Exception {
        var scene=FoundingTableGameTest.builderTripScene(test);
        try {
            var actor=scene.actor();actor.setNoAi(true);scene.person().setSaturation(6);
            actor.setPos(Vec3.atBottomCenterOf(scene.hall().getID().west(12)));
            var task=new com.minecolonies.core.entity.ai.minimal.EntityAIEatTask((com.minecolonies.core.entity.citizen.EntityCitizen)actor);
            var check=task.getClass().getDeclaredMethod("goToHut");check.setAccessible(true);
            var target=scene.hall().getID().south(12);
            actor.getNavigation().moveTo(target.getX()+.5,target.getY(),target.getZ()+.5,1);
            var originalPath=actor.getNavigation().getPathResult();
            method("FoundingFood","walkForMeal",ServerLevel.class,AbstractEntityCitizen.class,BlockPos.class,BlockPos.class,boolean.class,boolean.class)
                .invoke(null,test.getLevel(),actor,target,scene.hall().getID(),true,true);
            test.assertTrue(FoundingFood.ownsMealMovement(actor),"The hungry founder must own its physical meal-preparation route");
            check.invoke(task);
            test.assertTrue(actor.getNavigation().getPathResult()==originalPath,
                "Native hunger navigation must not redirect the errand that obtains its missing meal");
            test.assertTrue(scene.person().getSaturation()==6,"A walking handoff must not feed the citizen or invent food");
            ColonySettings.set(scene.colony(),ColonySettings.key("strategy.mode"),"paused","GameTest",false);
            test.assertTrue(!FoundingFood.ownsMealMovement(actor),"Paused Autopilot must release food navigation to native eating");
            check.invoke(task);
            test.assertTrue(actor.getNavigation().getPathResult()!=originalPath,"The native hunger route must run when the founding owner releases it");
            test.succeed();
        } finally {IColonyManager.getInstance().deleteColonyByWorld(scene.colony().getID(),false,test.getLevel());}
    }

    @GameTest(template="colony",batch="founding_urgent_grain",timeoutTicks=120)
    public static void hungryColonyReceivesTheSmallLoadThatAlreadyFundsAMeal(GameTestHelper test) throws Exception {
        var scene=FoundingTableGameTest.builderTripScene(test);
        try {
            var level=test.getLevel();var actor=scene.actor();actor.setNoAi(true);
            var hall=scene.hall();var rack=(TileEntityRack)level.getBlockEntity(hall.getID());
            rack.getInventory().setStackInSlot(0,new ItemStack(Items.WHEAT,2));
            var bag=scene.person().getInventory();
            bag.setStackInSlot(0,new ItemStack(Items.WHEAT,2));
            bag.setStackInSlot(1,new ItemStack(Items.WHEAT_SEEDS,8));
            bag.setStackInSlot(2,new ItemStack(Items.WOODEN_HOE));
            actor.setPos(Vec3.atBottomCenterOf(hall.getID().west(12)));
            var soil=hall.getID().west(24).below();
            level.setBlockAndUpdate(soil,Blocks.FARMLAND.defaultBlockState().setValue(net.minecraft.world.level.block.FarmBlock.MOISTURE,7));
            level.setBlockAndUpdate(soil.above(),Blocks.WHEAT.defaultBlockState().setValue(net.minecraft.world.level.block.CropBlock.AGE,7));
            rack.getPersistentData().putLongArray("colonyautopilot:founding_wheat_plots",new long[]{soil.asLong()});
            var work=method("FoundingGrain","work",IColony.class,ServerLevel.class,com.minecolonies.api.colony.buildings.IBuilding.class,AbstractEntityCitizen.class);
            scene.person().setSaturation(12);
            work.invoke(null,scene.colony(),level,hall,actor);
            var trip=actor.goalSelector.getAvailableGoals().stream().map(g->g.getGoal())
                .filter(g->g.getClass().getSimpleName().equals("ForageTrip")).findFirst().orElseThrow();
            var target=trip.getClass().getDeclaredField("bush");target.setAccessible(true);
            test.assertTrue(soil.above().equals(target.get(trip)),"A fed colony must retain its ordinary harvest batching");
            scene.person().setSaturation(0);
            var action=work.invoke(null,scene.colony(),level,hall,actor);
            test.assertTrue(hall.getID().equals(target.get(trip)),
                "The real two-wheat load plus two at the Hall must return for an urgent payable meal before harvesting again: "+action);
            test.assertTrue(bag.getStackInSlot(0).getCount()==2 && rack.getInventory().getStackInSlot(0).getCount()==2
                && level.getBlockState(soil.above()).getValue(net.minecraft.world.level.block.CropBlock.AGE)==7,
                "Choosing the urgent journey must not transfer grain remotely, feed the citizen or harvest the other source");
            actor.setPos(Vec3.atBottomCenterOf(hall.getID().south()));
            work.invoke(null,scene.colony(),level,hall,actor);
            test.assertTrue(bag.getStackInSlot(0).isEmpty() && rack.getInventory().getStackInSlot(0).getCount()==4
                && scene.person().getSaturation()==0,"Arrival must transfer the exact paid load and leave meal crafting/consumption separate");
            test.succeed();
        } finally {IColonyManager.getInstance().deleteColonyByWorld(scene.colony().getID(),false,test.getLevel());}
    }

    @GameTest(template="colony",batch="founding_native_rest_handoff",timeoutTicks=120)
    public static void nativeJourneyToBedTemporarilyOwnsMovementWithoutLosingPaidCargo(GameTestHelper test) throws Exception {
        var scene=FoundingTableGameTest.builderTripScene(test);
        try {
            var actor=(com.minecolonies.core.entity.citizen.EntityCitizen)scene.actor();
            actor.setNoAi(true);scene.person().setSaturation(6);
            // NoAI isolates the handoff, so initialize the actual native high-level
            // transitions that a normally ticking citizen installs on its first tick.
            new com.minecolonies.core.entity.ai.workers.CitizenAI(actor);
            actor.setPos(Vec3.atBottomCenterOf(scene.hall().getID().west(12)));
            var paid=new ItemStack(Items.WHEAT,3);scene.person().getInventory().setStackInSlot(0,paid.copy());
            var order=scene.builder().getWorkOrder();var job=scene.person().getJob();
            var target=scene.hall().getID();
            method("FoundingFood","walkForMeal",ServerLevel.class,AbstractEntityCitizen.class,BlockPos.class,BlockPos.class,boolean.class,boolean.class)
                .invoke(null,test.getLevel(),actor,target,target,false,false);
            test.assertTrue(FoundingFood.ownsMealMovement(actor),"The active meal trip must initially own its route");
            var nativeAI=actor.getCitizenAI();
            for(var rest:com.minecolonies.core.entity.ai.minimal.EntityAISleep.SleepState.values()){
                test.assertTrue(nativeAI.checkTransition(new com.minecolonies.api.entity.ai.statemachine.AITarget<>(nativeAI.getState(),rest,0)),
                    "The fixture must enter the actual native rest state "+rest);
                test.assertTrue(nativeAI.getState()==rest,"The native scheduler must retain the requested rest state");
                test.assertTrue(!scene.person().isAsleep() && !FoundingFood.ownsMovement(actor) && !FoundingFood.ownsMealMovement(actor),
                    "Native rest must own movement even before the citizen is physically asleep: wanted="+rest+" actual="+nativeAI.getState()
                        +" asleep="+scene.person().isAsleep()+" owns="+FoundingFood.ownsMovement(actor)+" meal="+FoundingFood.ownsMealMovement(actor));
            }
            test.assertTrue(nativeAI.checkTransition(new com.minecolonies.api.entity.ai.statemachine.AITarget<>(nativeAI.getState(),
                com.minecolonies.api.entity.ai.statemachine.states.CitizenAIState.WORKING,0)),"Native work state must resume");
            test.assertTrue(FoundingFood.ownsMealMovement(actor) && ItemStack.matches(paid,scene.person().getInventory().getStackInSlot(0))
                && scene.person().getJob()==job && scene.builder().getWorkOrder()==order,
                "An unexpired meal trip may resume after rest without changing paid stock, native job or work order");
            test.succeed();
        } finally {IColonyManager.getInstance().deleteColonyByWorld(scene.colony().getID(),false,test.getLevel());}
    }

    private static java.lang.reflect.Method method(String owner,String name,Class<?>...parameters)throws Exception{
        var method=Class.forName("com.backwards.colonyautopilot."+owner).getDeclaredMethod(name,parameters);
        method.setAccessible(true);return method;
    }
}
