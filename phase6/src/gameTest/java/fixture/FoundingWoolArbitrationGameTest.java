// GPL-3.0. Native planner arbitration for a paid wool errand, not direct collect-only polling.
package fixture;

import com.backwards.colonyautopilot.ColonySettings;
import com.ldtteam.structurize.storage.StructurePacks;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.entity.citizen.AbstractEntityCitizen;
import com.minecolonies.core.colony.Colony;
import com.minecolonies.core.colony.buildings.modules.BuildingModules;
import com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingBuilder;
import com.minecolonies.core.colony.workorders.WorkOrderBuilding;
import com.minecolonies.core.tileentities.TileEntityRack;
import com.mojang.authlib.GameProfile;
import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.animal.Sheep;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.items.IItemHandlerModifiable;

import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@GameTestHolder(FoundingWoolArbitrationGameTest.NAMESPACE)
@PrefixGameTestTemplate(false)
public final class FoundingWoolArbitrationGameTest {
    static final String NAMESPACE="colonyautopilot_wool_arbitration";
    private enum Scenario { FOOD, SUPPLY, RELEASE, OTHER_HELPER, WALK }
    private record Scene(GameTestHelper test,ServerLevel level,Colony colony,FakePlayer owner,IBuilding hall,
      BuildingBuilder builder,WorkOrderBuilding order,TileEntityRack pantry,AbstractEntityCitizen worker,Sheep sheep) {}

    @GameTest(template="colony",batch="wool_routine_food",timeoutTicks=400)
    public static void routineFoodReviewPreservesTheOriginalSheepApproach(GameTestHelper test)throws Exception {start(test,true);}

    @GameTest(template="colony",batch="wool_supply_cooldown",timeoutTicks=400)
    public static void supplyReviewCannotReplaceTheSheepApproachDuringItsCooldown(GameTestHelper test)throws Exception {start(test,false);}

    @GameTest(template="colony",batch="wool_release",timeoutTicks=400)
    public static void originalWoolIntentReleasesWhenAuthorityDemandOrTargetChanges(GameTestHelper test)throws Exception {start(test,Scenario.RELEASE);}

    @GameTest(template="colony",batch="wool_independent",timeoutTicks=400)
    public static void walkingShearerLeavesAnotherHelperAvailableForTheSameBill(GameTestHelper test)throws Exception {start(test,Scenario.OTHER_HELPER);}

    @GameTest(template="colony",batch="wool_paid_bed",timeoutTicks=8200)
    public static void originalPlannerShearsReturnsAndPaysForTheOriginalNativeBedRequest(GameTestHelper test)throws Exception {start(test,Scenario.WALK);}

    private static void start(GameTestHelper test,boolean food)throws Exception {start(test,food?Scenario.FOOD:Scenario.SUPPLY);}
    private static void start(GameTestHelper test,Scenario scenario)throws Exception {
        boolean food=scenario==Scenario.FOOD,walking=scenario==Scenario.WALK;
        var level=test.getLevel();var at=test.absolutePos(new BlockPos(44000+scenario.ordinal()*1000,80,0));
        for(int x=(at.getX()-48)>>4;x<=(at.getX()+48)>>4;x++){
            for(int z=(at.getZ()-48)>>4;z<=(at.getZ()+48)>>4;z++){level.getChunk(x,z);level.setChunkForced(x,z,true);}
        }
        if(StructurePacks.getStructurePack("Caledonia")==null || !level.isPositionEntityTicking(at)){
            test.runAfterDelay(5,()->{try{start(test,scenario);}catch(Throwable error){throw fail(error);}});return;
        }
        var owner=FakePlayerFactory.get(level,new GameProfile(UUID.randomUUID(),"WoolArbitration"));
        owner.setPos(Vec3.atBottomCenterOf(at));owner.setInvulnerable(true);level.addNewPlayer(owner);
        var colony=(Colony)IColonyManager.getInstance().createColony(level,at,owner,"Wool arbitration","Caledonia");
        Sheep sheep=null;boolean handedOff=false;
        try {
            NativeCoordinatedSiteGameTests.prepareGround(test,colony,at);
            for(var cell:BlockPos.betweenClosed(at.offset(-32,0,-32),at.offset(32,6,32))){level.setBlockAndUpdate(cell,Blocks.AIR.defaultBlockState());}
            level.setDayTime(6000);
            for(var entry:Map.of("planning.realisticProgression","true","planning.hutProcurement","true",
              "growth.enabled","true","strategy.mode","auto","strategy.enabled","true","strategy.allowSpending","true",
              "providence.enabled","false","workforce.enabled","false").entrySet()){setting(test,colony,entry.getKey(),entry.getValue());}
            var hall=NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutTownHall,at,"fundamentals/townhall",0);
            var moveIn=colony.getSettings().getSetting(com.minecolonies.core.colony.buildings.workerbuildings.BuildingTownHall.MOVE_IN);
            if(moveIn.getValue()){moveIn.trigger();}
            var builder=(BuildingBuilder)NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutBuilder,at.south(16),"fundamentals/builder",1);
            NativeStrategicGovernorGameTests.staff(test,colony,builder,builder.getModule(WorkerBuildingModule.class),at.south(17));
            var builderWorker=builder.getAllAssignedCitizen().iterator().next();builderWorker.setPaused(!walking);builderWorker.setSaturation(20);clear(builderWorker.getInventory());
            if(walking){
                // Explicit paid native Builder tools keep this wool fixture from
                // becoming a separate stone-tool procurement test.
                builderWorker.getInventory().setStackInSlot(0,new ItemStack(Items.STONE_PICKAXE));
                builderWorker.getInventory().setStackInSlot(1,new ItemStack(Items.STONE_AXE));
                builderWorker.getInventory().setStackInSlot(2,new ItemStack(Items.STONE_SHOVEL));
            }
            var home=NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutHome,at.south(24),"fundamentals/residence",0);
            var order=WorkOrderBuilding.create(com.minecolonies.api.colony.workorders.WorkOrderType.BUILD,home);
            colony.getWorkManager().addWorkOrder(order,true);order.setClaimedBy(builder.getID());builder.setWorkOrder(order);
            builder.getModule(BuildingModules.BUILDING_RESOURCES).addNeededResource(new ItemStack(Items.WHITE_BED),walking?1:4);
            if(!walking){builder.getModule(BuildingModules.BUILDING_RESOURCES).addNeededResource(new ItemStack(Items.COBBLESTONE),10);}
            var person=colony.getCitizenManager().createAndRegisterCivilianData();
            colony.getCitizenManager().spawnOrCreateCivilian(person,level,List.of(at.west(12).north(10)),true);
            person.setSaturation(food||walking?12:20);var worker=person.getEntity().orElseThrow();worker.setNoAi(!walking);
            worker.setPos(Vec3.atBottomCenterOf(at.west(12).north(10)));worker.setDeltaMovement(Vec3.ZERO);worker.setOnGround(true);
            clear(person.getInventory());person.getInventory().setStackInSlot(0,new ItemStack(Items.SHEARS));
            person.getInventory().setStackInSlot(1,new ItemStack(Items.WOODEN_PICKAXE));
            var pantry=(TileEntityRack)level.getBlockEntity(hall.getID());clear(pantry.getInventory());
            clear(((TileEntityRack)level.getBlockEntity(builder.getID())).getInventory());
            pantry.getInventory().setStackInSlot(0,new ItemStack(Items.BREAD,16));
            pantry.getInventory().setStackInSlot(1,new ItemStack(Items.OAK_PLANKS,3));
            var table=at.east();level.setBlockAndUpdate(table,Blocks.CRAFTING_TABLE.defaultBlockState());
            pantry.getPersistentData().putLong("colonyautopilot:founding_table",table.asLong());
            // The first supply call must dispatch the material errand. The food
            // case then invokes the real routine-food arbiter explicitly.
            for(var key:List.of("colonyautopilot:next_forage","colonyautopilot:next_specialist_tools","colonyautopilot:next_paid_field")){
                pantry.getPersistentData().putLong(key,level.getGameTime()+40);
            }
            level.setBlockAndUpdate(at.west(24).north(8),Blocks.STONE.defaultBlockState());
            sheep=net.minecraft.world.entity.EntityType.SHEEP.create(level);test.assertTrue(sheep!=null,"Native sheep must exist");
            sheep.setColor(net.minecraft.world.item.DyeColor.WHITE);sheep.setNoAi(true);sheep.setPos(Vec3.atBottomCenterOf(at.east(24)));
            level.addFreshEntity(sheep);
            var s=new Scene(test,level,colony,owner,hall,builder,order,pantry,worker,sheep);
            if(walking){
                for(int offset:List.of(-4,4)){
                    var extra=net.minecraft.world.entity.EntityType.SHEEP.create(level);
                    test.assertTrue(extra!=null,"Additional native wool source");extra.setColor(net.minecraft.world.item.DyeColor.WHITE);extra.setNoAi(true);
                    extra.setPos(Vec3.atBottomCenterOf(at.east(24).south(offset)));level.addFreshEntity(extra);
                }
                // The focused fixture holds generic MineColonies transition clocks.
                // Production goals, collision, navigation, shearing, inventory and
                // request resolution remain live. No teleport or arrival callback.
                for(var citizen:colony.getCitizenManager().getCitizens()){
                    var nativeActor=(com.minecolonies.core.entity.citizen.EntityCitizen)citizen.getEntity().orElseThrow();
                    new com.minecolonies.core.entity.ai.workers.CitizenAI(nativeActor);
                    nativeActor.getCitizenAI().setTickRate(0);
                }
                var request=prepareNativeBuilder(s);
                // Let native request ownership settle before the observed route.
                // No autonomous founding dispatch may start during this setup wait.
                setting(test,colony,"growth.enabled","false");
                test.runAfterDelay(20,()->{try{paidRoute(s,request);}catch(Throwable error){cleanup(s);throw fail(error);}});
                handedOff=true;return;
            }
            var first=supply(s);
            test.assertTrue("walking to shear a sheep for the Builder's bedding".equals(first) && interactionTarget(worker)==sheep,
              "The real supply planner must start the original paid-shears trip before arbitration: "+first);
            if(scenario==Scenario.RELEASE){releaseControls(s);test.succeed();return;}
            if(scenario==Scenario.OTHER_HELPER){independentHelper(s);test.succeed();return;}
            var goal=goal(worker);var job=person.getJob();var stock=pantry.getInventory().getStackInSlot(1).copy();
            var requestIds=List.copyOf(builder.getOpenRequestsByRequestableType().values().stream().flatMap(java.util.Collection::stream).toList());
            var result=food?method("FoundingFood","review",IColony.class,ServerLevel.class,IBuilding.class).invoke(null,colony,level,hall):supply(s);
            LogUtils.getLogger().info("WOOL_ARBITRATION kind={} dispatched={} reviewed={} targetAfter={} sheep={}",food?"food":"supply",first,result,interactionTarget(worker),sheep.getUUID());
            test.assertTrue(goal(worker)==goal && interactionTarget(worker)==sheep,
              "Routine "+(food?"food":"supply cooldown")+" arbitration must preserve the same live sheep approach; observed="+result);
            test.assertTrue(!sheep.isSheared() && person.getInventory().getStackInSlot(0).getDamageValue()==0
              && ItemStack.matches(stock,pantry.getInventory().getStackInSlot(1)) && builder.getWorkOrder()==order && person.getJob()==job
              && requestIds.equals(List.copyOf(builder.getOpenRequestsByRequestableType().values().stream().flatMap(java.util.Collection::stream).toList())),
              "Preserving an approach cannot grant wool, consume remote shears/boards or replace the original native order/requests");
            LogUtils.getLogger().info("WOOL_ARBITRATION PASS kind={}",food?"food":"supply");test.succeed();
        }finally{
            if(!handedOff){
                for(var animal:level.getEntitiesOfClass(Sheep.class,new net.minecraft.world.phys.AABB(at).inflate(42))){animal.discard();}
                IColonyManager.getInstance().deleteColonyByWorld(colony.getID(),false,level);
                level.removePlayerImmediately(owner,net.minecraft.world.entity.Entity.RemovalReason.DISCARDED);
            }
        }
    }

    @FunctionalInterface private interface Change {void run()throws Exception;}

    private static void releaseControls(Scene s)throws Exception {
        var person=s.worker().getCitizenData();
        setting(s.test(),s.colony(),"workforce.enabled","true");
        checkRelease(s,"pause",()->person.setPaused(true),()->person.setPaused(false));
        checkRelease(s,"sleep",()->person.setAsleep(true),()->person.setAsleep(false));
        // NoAI skips the first-tick installation of native transitions. Install
        // the same real CitizenAI first, as the existing native-rest fixture does.
        new com.minecolonies.core.entity.ai.workers.CitizenAI((com.minecolonies.core.entity.citizen.EntityCitizen)s.worker());
        var brain=((com.minecolonies.core.entity.citizen.EntityCitizen)s.worker()).getCitizenAI();
        var rest=com.minecolonies.core.entity.ai.minimal.EntityAISleep.SleepState.values()[0];
        checkRelease(s,"native rest before asleep",()->{
            s.test().assertTrue(brain.checkTransition(new com.minecolonies.api.entity.ai.statemachine.AITarget<>(brain.getState(),rest,0))
              && brain.getState()==rest && !person.isAsleep(),"Native rest must actually own the state before the asleep flag");
        },()->s.test().assertTrue(brain.checkTransition(new com.minecolonies.api.entity.ai.statemachine.AITarget<>(brain.getState(),
          com.minecolonies.api.entity.ai.statemachine.states.CitizenAIState.WORKING,0)),"Restore native work state"));
        checkRelease(s,"urgent hunger",()->{
            person.setSaturation(7);
            var meal=method("FoundingFood","review",IColony.class,ServerLevel.class,IBuilding.class).invoke(null,s.colony(),s.level(),s.hall());
            s.test().assertTrue(meal!=null,"Urgent food must take precedence over an unpaid wool approach");
        },()->person.setSaturation(20));
        checkRelease(s,"protected employment",()->protectWorker(s,true),()->protectWorker(s,false));
        checkRelease(s,"injury",()->s.worker().setHealth(s.worker().getMaxHealth()/2),()->s.worker().setHealth(s.worker().getMaxHealth()));
        checkRelease(s,"Hall protection",()->shield(s,s.hall(),true),()->shield(s,s.hall(),false));
        checkRelease(s,"Builder protection",()->shield(s,s.builder(),true),()->shield(s,s.builder(),false));
        checkRelease(s,"manual Builder",()->s.builder().getSetting(BuildingBuilder.MODE).set(BuildingBuilder.MANUAL_SETTING),
          ()->s.builder().getSetting(BuildingBuilder.MODE).set(BuildingBuilder.AUTO_SETTING));
        checkRelease(s,"global advisory mode",()->setting(s.test(),s.colony(),"strategy.mode","advisory"),
          ()->setting(s.test(),s.colony(),"strategy.mode","auto"));
        checkRelease(s,"spending disabled",()->setting(s.test(),s.colony(),"strategy.allowSpending","false"),
          ()->setting(s.test(),s.colony(),"strategy.allowSpending","true"));
        var permissions=s.colony().getPermissions();
        checkRelease(s,"native shear permission",()->permissions.setPermission(permissions.getRankOwner(),com.minecolonies.api.colony.permissions.Action.RIGHTCLICK_ENTITY,false),
          ()->permissions.setPermission(permissions.getRankOwner(),com.minecolonies.api.colony.permissions.Action.RIGHTCLICK_ENTITY,true));
        checkRelease(s,"removed wool bill with stone debt retained",()->{
            s.builder().getModule(BuildingModules.BUILDING_RESOURCES).resetNeededResources();
            s.builder().getModule(BuildingModules.BUILDING_RESOURCES).addNeededResource(new ItemStack(Items.COBBLESTONE),10);
        },()->s.builder().getModule(BuildingModules.BUILDING_RESOURCES).addNeededResource(new ItemStack(Items.WHITE_BED),4));
        checkRelease(s,"funded one-batch wool",()->s.pantry().getInventory().setStackInSlot(3,new ItemStack(Items.WHITE_WOOL,3)),
          ()->s.pantry().getInventory().setStackInSlot(3,ItemStack.EMPTY));
        checkRelease(s,"funded exact bed bill",()->{for(int i=3;i<7;i++){s.pantry().getInventory().setStackInSlot(i,new ItemStack(Items.WHITE_BED));}},
          ()->{for(int i=3;i<7;i++){s.pantry().getInventory().setStackInSlot(i,ItemStack.EMPTY);}});
        checkRelease(s,"original order unclaimed",()->s.order().setClaimedBy(BlockPos.ZERO),()->{
            // Native unclaim detaches the Builder and clears its bill. Restore
            // this fixture's original order/bill solely to test later revocations.
            s.order().setClaimedBy(s.builder().getID());s.builder().setWorkOrder(s.order());
            s.builder().getModule(BuildingModules.BUILDING_RESOURCES).resetNeededResources();
            s.builder().getModule(BuildingModules.BUILDING_RESOURCES).addNeededResource(new ItemStack(Items.WHITE_BED),4);
            s.builder().getModule(BuildingModules.BUILDING_RESOURCES).addNeededResource(new ItemStack(Items.COBBLESTONE),10);
        });
        checkRelease(s,"sheep already shorn",()->s.sheep().setSheared(true),()->s.sheep().setSheared(false));
        checkRelease(s,"named sheep",()->s.sheep().setCustomName(net.minecraft.network.chat.Component.literal("Protected sheep")),()->s.sheep().setCustomName(null));
        var old=s.sheep().position();
        checkRelease(s,"sheep outside founding range",()->s.sheep().setPos(Vec3.atBottomCenterOf(s.hall().getID().east(44))),()->s.sheep().setPos(old));
        checkRelease(s,"bounded expiry",()->{var field=goal(s.worker()).getClass().getDeclaredField("expires");field.setAccessible(true);field.setLong(goal(s.worker()),s.level().getGameTime()-1);},()->{});
        arm(s);
        var saved=new net.minecraft.nbt.CompoundTag();s.worker().saveWithoutId(saved);
        var loaded=(AbstractEntityCitizen)s.worker().getType().create(s.level());
        s.test().assertTrue(loaded!=null,"Native citizen reload fixture");loaded.load(saved);
        s.test().assertTrue(!ownsWool(loaded,s.level().getGameTime()) && loaded.goalSelector.getAvailableGoals().stream()
          .noneMatch(entry->entry.getGoal().getClass().getSimpleName().equals("ForageTrip")),
          "Unpaid entity-local intent must not survive native entity serialization as an orphan claim");
        loaded.discard();
        s.test().assertTrue(s.colony().getCitizenManager().getCivilian(person.getId())==person
          && person.getEntity().orElse(null)==s.worker(),"The detached native load probe may not replace the real citizen owner");
        checkRelease(s,"dead sheep",s.sheep()::discard,()->{});
        LogUtils.getLogger().info("WOOL_ARBITRATION PASS release controls=21 native entity save/load retains no unpaid claim; no shearing or cargo mutation");
    }

    private static void checkRelease(Scene s,String label,Change revoke,Change restore)throws Exception {
        if(!ownsWool(s.worker(),s.level().getGameTime())){arm(s);}
        var original=s.builder().getWorkOrder();var job=s.worker().getCitizenData().getJob();
        var requestIds=List.copyOf(s.builder().getOpenRequestsByRequestableType().values().stream().flatMap(java.util.Collection::stream).toList());
        revoke.run();
        if(label.equals("original order unclaimed")){
            // The native revocation is intentional. The wool release must leave
            // that resulting native ownership exactly as the native API set it.
            original=s.builder().getWorkOrder();
            requestIds=List.copyOf(s.builder().getOpenRequestsByRequestableType().values().stream().flatMap(java.util.Collection::stream).toList());
        }
        try{
            s.test().assertTrue(!ownsWool(s.worker(),s.level().getGameTime()) && interactionTarget(s.worker())==null,
              "Wool intent must release promptly for "+label);
            s.test().assertTrue(count(s.worker().getCitizenData().getInventory(),Items.WHITE_WOOL)==0
              && s.worker().getCitizenData().getInventory().getStackInSlot(0).is(Items.SHEARS)
              && s.worker().getCitizenData().getInventory().getStackInSlot(0).getDamageValue()==0
              && !s.worker().getPersistentData().contains("colonyautopilot:founding_log")
              && !s.worker().getPersistentData().contains("colonyautopilot:first_builder_parcel")
              && s.builder().getWorkOrder()==original && s.worker().getCitizenData().getJob()==job
              && requestIds.equals(List.copyOf(s.builder().getOpenRequestsByRequestableType().values().stream().flatMap(java.util.Collection::stream).toList())),
              "Releasing unpaid intent must preserve original job, order, requests, tools and cargo for "+label);
        }finally{restore.run();}
        s.test().assertTrue(!ownsWool(s.worker(),s.level().getGameTime()),"Restoring authority may not resurrect the old "+label+" claim without planner dispatch");
        LogUtils.getLogger().info("WOOL_RELEASE PASS {}",label);
    }

    private static void independentHelper(Scene s)throws Exception {
        var person=s.colony().getCitizenManager().createAndRegisterCivilianData();
        var at=s.hall().getID().west(16).north(10);
        s.colony().getCitizenManager().spawnOrCreateCivilian(person,s.level(),List.of(at),true);
        var actor=person.getEntity().orElseThrow();person.setSaturation(20);clear(person.getInventory());
        person.getInventory().setStackInSlot(0,new ItemStack(Items.WOODEN_PICKAXE));actor.setNoAi(true);
        actor.setPos(Vec3.atBottomCenterOf(at));actor.setDeltaMovement(Vec3.ZERO);actor.setOnGround(true);
        var result=supply(s);
        s.test().assertTrue(ownsWool(s.worker(),s.level().getGameTime()) && interactionTarget(s.worker())==s.sheep()
          && (Boolean)method("FoundingFood","hasHarvestErrand",AbstractEntityCitizen.class,long.class).invoke(null,actor,s.level().getGameTime())
          && result!=null && result.startsWith("founding adult is walking to surface stone"),
          "A sheep approach must preserve its worker while another founding adult starts the same bill's stone work: "+result);
        s.test().assertTrue(person.getInventory().getStackInSlot(0).getDamageValue()==0 && !s.sheep().isSheared()
          && count(s.pantry().getInventory(),Items.OAK_PLANKS)==3,"Independent dispatch grants no remote materials or wear");
        LogUtils.getLogger().info("WOOL_ARBITRATION PASS independent shearer={} stoneHelper={} action={}",s.worker().getCitizenData().getId(),person.getId(),result);
    }

    private static com.minecolonies.api.colony.requestsystem.token.IToken<?> prepareNativeBuilder(Scene s){
        var person=s.builder().getAllAssignedCitizen().iterator().next();
        var job=(com.minecolonies.core.colony.jobs.JobBuilder)person.getJob();if(job.getWorkerAI()==null){job.createAI();}
        var ai=job.getWorkerAI();
        s.test().assertTrue(ai.getStateAI().checkTransition(new com.minecolonies.api.entity.ai.statemachine.AITarget<>(ai.getState(),
          com.minecolonies.api.entity.ai.statemachine.states.AIWorkerState.NEEDS_ITEM,0)),"Native Builder must wait on its own bed material");
        var brain=((com.minecolonies.core.entity.citizen.EntityCitizen)person.getEntity().orElseThrow()).getCitizenAI();
        s.test().assertTrue(brain.checkTransition(new com.minecolonies.api.entity.ai.statemachine.AITarget<>(brain.getState(),
          com.minecolonies.api.entity.ai.statemachine.states.CitizenAIState.WORKING,0)),"Native Builder must retain its working job");
        var original=s.builder().getOpenRequestsOfType(person.getId(),com.google.common.reflect.TypeToken.of(com.minecolonies.api.colony.requestsystem.requestable.Stack.class))
          .stream().filter(request->request.getRequest().matches(new ItemStack(Items.WHITE_BED))).findFirst().orElse(null);
        return original==null?s.builder().createRequest(person,new com.minecolonies.api.colony.requestsystem.requestable.Stack(new ItemStack(Items.WHITE_BED),1,1),false):original.getId();
    }

    private static void paidRoute(Scene s,com.minecolonies.api.colony.requestsystem.token.IToken<?> token)throws Exception {
        var manager=s.colony().getRequestManager();var request=manager.getRequestForToken(token);
        var builderPerson=s.builder().getAllAssignedCitizen().iterator().next();var builderJob=builderPerson.getJob();
        s.test().assertTrue(request!=null && request.getState()==com.minecolonies.api.colony.requestsystem.request.RequestState.IN_PROGRESS
          && !request.hasParent() && request.getChildren().isEmpty() && request.getDeliveries().isEmpty()
          && s.builder().getCitizenForRequest(token).orElse(null)==builderPerson && !builderPerson.isRequestAsync(token),
          "Original native synchronous bed leaf must be live before the paid route");
        var requested=(com.minecolonies.api.colony.requestsystem.requestable.Stack)request.getRequest();
        int amount=requested.getCount(),minimum=requested.getMinimumCount();
        var sheep=s.level().getEntitiesOfClass(Sheep.class,new net.minecraft.world.phys.AABB(s.hall().getID()).inflate(40));
        var shorn=new java.util.HashSet<UUID>();var destination=(TileEntityRack)s.level().getBlockEntity(s.builder().getID());
        LogUtils.getLogger().info("WOOL_ROUTE setup health={}/{} saturation={} state={}",s.worker().getHealth(),s.worker().getMaxHealth(),
          s.worker().getCitizenData().getSaturation(),((com.minecolonies.core.entity.citizen.EntityCitizen)s.worker()).getCitizenAI().getState());
        s.test().assertTrue(s.worker().getHealth()>=s.worker().getMaxHealth()*.8F && total(s,Items.WHITE_WOOL)==0
          && total(s,Items.WHITE_BED)==0 && sheep.stream().noneMatch(Sheep::isSheared),"Observed route must begin before any wool production");
        setting(s.test(),s.colony(),"growth.enabled","true");
        arm(s);
        var audit=FoundingMovementAudit.start(s.test(),s.colony(),true,"wool-paid-bed");
        class Journey {
            int ticks,lastEquivalent,lastHallWool,lastHallBed,lastDelivered;String action;double walked;Vec3 previous=s.worker().position();
            void tick(){try{
                s.level().setDayTime(6000);s.colony().getPackageManager().getCloseSubscribers().add(s.owner());
                walked+=s.worker().position().distanceTo(previous);previous=s.worker().position();
                s.test().assertTrue(s.builder().getWorkOrder()==s.order() && s.colony().getWorkManager().getWorkOrder(s.order().getID())==s.order()
                  && s.worker().getCitizenData().getJob()==null && builderPerson.getJob()==builderJob && !builderPerson.isPaused(),
                  "Original native work order and both employment owners must survive the paid route");
                s.test().assertTrue(manager.getRequestForToken(token)==request && request.getRequest()==requested && requested.getCount()==amount
                  && requested.getMinimumCount()==minimum && request.getChildren().isEmpty() && !request.hasParent(),
                  "Shearing and delivery must preserve the exact original native bed request and quantity");
                int fresh=0;
                for(var animal:sheep){if(animal.isSheared() && shorn.add(animal.getUUID())){
                    fresh++;s.test().assertTrue(s.worker().distanceToSqr(animal)<=9 && s.worker().hasLineOfSight(animal),"Native shearing requires physical range and visibility");
                }}
                int hallWool=count(s.pantry().getInventory(),Items.WHITE_WOOL),hallBed=count(s.pantry().getInventory(),Items.WHITE_BED);
                int delivered=count(destination.getInventory(),Items.WHITE_BED),beds=total(s,Items.WHITE_BED);
                int equivalent=total(s,Items.WHITE_WOOL)+3*beds;
                s.test().assertTrue(equivalent-lastEquivalent>=fresh && equivalent-lastEquivalent<=3*fresh,
                  "Only each real sheared sheep may add 1–3 native wool; crafts and transport conserve it: old="+lastEquivalent+" new="+equivalent+" sheared="+fresh);
                s.test().assertTrue(total(s,Items.OAK_PLANKS)+3*beds==3 && beds<=1,"One paid three-board batch must yield at most the exact one-bed bill");
                var shears=s.worker().getCitizenData().getInventory().getStackInSlot(0);
                s.test().assertTrue(shears.is(Items.SHEARS) && shears.getDamageValue()==shorn.size(),"Each native shear consumes exactly one actual durability");
                if(fresh>0){
                    var cargo=(ItemStack)method("FoundingTimber","cargo",AbstractEntityCitizen.class).invoke(null,s.worker());
                    s.test().assertTrue(cargo.is(Items.WHITE_WOOL) && cargo.getCount()==count(s.worker().getCitizenData().getInventory(),Items.WHITE_WOOL),
                      "Native wool must enter the real carrier with its existing paid cargo receipt");
                }
                if(hallWool>lastHallWool){reached(s,s.hall().getID(),"wool return");}
                if(hallBed>lastHallBed){reached(s,s.hall().getID(),"paid bed craft source");reached(s,s.hall().getID().east(),"registered native bed recipe");}
                if(delivered>lastDelivered){reached(s,s.builder().getID(),"original Builder delivery");}
                lastEquivalent=equivalent;lastHallWool=hallWool;lastHallBed=hallBed;lastDelivered=delivered;
                if(ticks%10==0){
                    action=supply(s);
                    method("FoundingFood","review",IColony.class,ServerLevel.class,IBuilding.class).invoke(null,s.colony(),s.level(),s.hall());
                }
                if(delivered==1 && request.getState()==com.minecolonies.api.colony.requestsystem.request.RequestState.COMPLETED){
                    int accepted=request.getDeliveries().stream().filter(item->item.is(Items.WHITE_BED)).mapToInt(ItemStack::getCount).sum();
                    s.test().assertTrue(accepted==1 && walked>40 && shorn.size()>=1 && count(s.worker().getCitizenData().getInventory(),Items.WHITE_BED)==0,
                      "The original native token must acknowledge precisely the one physically delivered paid bed");
                    LogUtils.getLogger().info("WOOL_ARBITRATION PASS paidRoute ticks={} walked={} sheepSheared={} nativeWool={} exactBed=1 originalRequest={} accepted={} order={}",ticks,walked,shorn.size(),equivalent,token,accepted,s.order().getID());
                    audit.finish();cleanup(s);s.test().succeed();return;
                }
                if(ticks%200==0){LogUtils.getLogger().info("WOOL_ROUTE tick={} action={} at={} claim={} sheared={} wool={} HallWool={} HallBed={} delivered={} request={}",ticks,action,s.worker().blockPosition(),ownsWool(s.worker(),s.level().getGameTime()),shorn.size(),total(s,Items.WHITE_WOOL),hallWool,hallBed,delivered,request.getState());}
                s.test().assertTrue(ticks++<8000,"Paid wool route stalled: "+action+" state="+request.getState()+" position="+s.worker().position());
            }catch(Throwable error){audit.finish();cleanup(s);throw fail(error);}}
        }
        var journey=new Journey();audit.onObservedTick(ignored->journey.tick());
    }

    private static void arm(Scene s)throws Exception {
        for(var key:List.of("colonyautopilot:next_forage","colonyautopilot:next_specialist_tools","colonyautopilot:next_paid_field")){
            s.pantry().getPersistentData().putLong(key,s.level().getGameTime()+40);
        }
        s.pantry().getPersistentData().remove("colonyautopilot:next_bill_wool");
        var action=supply(s);
        if(!"walking to shear a sheep for the Builder's bedding".equals(action)){
            var why=java.util.Arrays.stream(Class.forName("com.backwards.colonyautopilot.HutRecipeProcurement").getDeclaredMethods())
              .filter(method->method.getName().equals("workerUnavailableReason")).findFirst().orElseThrow();why.setAccessible(true);
            for(var person:s.colony().getCitizenManager().getCitizens()){
                var actor=person.getEntity().orElseThrow();
                LogUtils.getLogger().info("WOOL_DISPATCH worker={} unavailable={} job={} workplace={} hp={}/{} sat={} state={} cargo={}",person.getId(),
                  why.invoke(null,s.colony(),s.level(),null,null,person),person.getJob(),person.getWorkBuilding(),actor.getHealth(),actor.getMaxHealth(),person.getSaturation(),
                  ((com.minecolonies.core.entity.citizen.EntityCitizen)actor).getCitizenAI().getState(),actor.getPersistentData());
            }
            LogUtils.getLogger().info("WOOL_DISPATCH bill={} nativeOrder={} managerOrder={} claimed={} manual={} sheep={}",
              s.builder().getNeededResources().values().stream().map(line->line.getItemStack()+":"+line.getAmount()+":"+line.getAvailable()+":"+line.getAmountInDelivery()).toList(),
              s.builder().getWorkOrder()==s.order(),s.colony().getWorkManager().getWorkOrder(s.order().getID())==s.order(),s.order().getClaimedBy(),s.builder().getManualMode(),
              s.level().getEntitiesOfClass(Sheep.class,new net.minecraft.world.phys.AABB(s.hall().getID()).inflate(40)).stream()
                .map(animal->animal.getUUID()+":"+animal.position()+":"+animal.readyForShearing()+":"+animal.getColor()).toList());
        }
        s.test().assertTrue("walking to shear a sheep for the Builder's bedding".equals(action) && ownsWool(s.worker(),s.level().getGameTime()),
          "A fresh real bill review must authorize the bounded sheep approach: "+action);
    }
    private static boolean ownsWool(AbstractEntityCitizen actor,long now)throws Exception {
        return (Boolean)method("FoundingFood","hasWoolErrand",AbstractEntityCitizen.class,long.class).invoke(null,actor,now);
    }
    private static void protectWorker(Scene s,boolean value)throws Exception {
        var assignments=method("WorkforceAssignments","get",ServerLevel.class).invoke(null,s.level());
        var protect=assignments.getClass().getDeclaredMethod("protect",int.class,UUID.class,boolean.class);protect.setAccessible(true);
        protect.invoke(assignments,s.colony().getID(),s.worker().getCitizenData().getUUID(),value);
    }
    private static void shield(Scene s,IBuilding building,boolean value)throws Exception {
        method("DashboardSiteSettings","setBuilding",IColony.class,BlockPos.class,net.minecraft.resources.ResourceLocation.class,boolean.class)
          .invoke(null,s.colony(),building.getID(),net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(building.getBuildingType().getBuildingBlock()),value);
    }
    private static int total(Scene s,net.minecraft.world.item.Item item){
        return count(s.pantry().getInventory(),item)+count(s.worker().getCitizenData().getInventory(),item)
          +count(((TileEntityRack)s.level().getBlockEntity(s.builder().getID())).getInventory(),item)
          +s.builder().getAllAssignedCitizen().stream().mapToInt(person->count(person.getInventory(),item)).sum();
    }
    private static int count(net.neoforged.neoforge.items.IItemHandler inventory,net.minecraft.world.item.Item item){
        int total=0;for(int slot=0;slot<inventory.getSlots();slot++){if(inventory.getStackInSlot(slot).is(item)){total+=inventory.getStackInSlot(slot).getCount();}}return total;
    }
    private static void reached(Scene s,BlockPos at,String action)throws Exception {
        s.test().assertTrue((Boolean)method("HutRecipeProcurement","inReach",ServerLevel.class,AbstractEntityCitizen.class,BlockPos.class)
          .invoke(null,s.level(),s.worker(),at),action+" must occur at the real physical rack or station");
    }
    private static void cleanup(Scene s){
        for(var animal:s.level().getEntitiesOfClass(Sheep.class,new net.minecraft.world.phys.AABB(s.hall().getID()).inflate(42))){animal.discard();}
        IColonyManager.getInstance().deleteColonyByWorld(s.colony().getID(),false,s.level());
        s.level().removePlayerImmediately(s.owner(),net.minecraft.world.entity.Entity.RemovalReason.DISCARDED);
    }

    private static String supply(Scene s)throws Exception{return (String)method("HutRecipeProcurement","supplyFirstBuilder",IColony.class,ServerLevel.class).invoke(null,s.colony(),s.level());}
    private static Object goal(AbstractEntityCitizen actor){return actor.goalSelector.getAvailableGoals().stream().map(g->g.getGoal()).filter(g->g.getClass().getSimpleName().equals("ForageTrip")).findFirst().orElseThrow();}
    private static Object interactionTarget(AbstractEntityCitizen actor)throws Exception {var goal=goal(actor);var field=goal.getClass().getDeclaredField("interactionTarget");field.setAccessible(true);return field.get(goal);}
    private static Method method(String owner,String name,Class<?>... types)throws Exception {var m=Class.forName("com.backwards.colonyautopilot."+owner).getDeclaredMethod(name,types);m.setAccessible(true);return m;}
    private static void setting(GameTestHelper test,IColony colony,String key,String value){test.assertTrue(ColonySettings.set(colony,ColonySettings.key(key),value,"GameTest",false)==null,"Setting "+key);}
    private static void clear(IItemHandlerModifiable inventory){for(int slot=0;slot<inventory.getSlots();slot++){inventory.setStackInSlot(slot,ItemStack.EMPTY);}}
    private static RuntimeException fail(Throwable error){if(error instanceof java.lang.reflect.InvocationTargetException invoked && invoked.getCause()!=null){return fail(invoked.getCause());}return error instanceof RuntimeException runtime?runtime:new IllegalStateException(error);}
}
