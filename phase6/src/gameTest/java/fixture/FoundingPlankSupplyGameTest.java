// GPL-3.0. Paid plank-only procurement through native log crafting and a registered conversion.
package fixture;

import com.backwards.colonyautopilot.ColonySettings;
import com.ldtteam.structurize.storage.StructurePacks;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.requestsystem.request.RequestState;
import com.minecolonies.api.colony.requestsystem.requestable.Stack;
import com.minecolonies.api.colony.requestsystem.token.IToken;
import com.minecolonies.api.colony.workorders.WorkOrderType;
import com.minecolonies.api.entity.ai.statemachine.AITarget;
import com.minecolonies.api.entity.ai.statemachine.states.AIWorkerState;
import com.minecolonies.api.entity.ai.statemachine.states.CitizenAIState;
import com.minecolonies.api.entity.citizen.AbstractEntityCitizen;
import com.minecolonies.core.colony.Colony;
import com.minecolonies.core.colony.buildings.modules.BuildingModules;
import com.minecolonies.core.colony.buildings.modules.MinimumStockModule;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingBuilder;
import com.minecolonies.core.colony.jobs.JobBuilder;
import com.minecolonies.core.colony.workorders.WorkOrderBuilding;
import com.minecolonies.core.tileentities.TileEntityRack;
import com.mojang.authlib.GameProfile;
import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.StonecutterRecipe;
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
import java.util.Set;
import java.util.UUID;

/** Paid specialist pickup, registered crafting/conversion and original native Builder receipt.
 * Generic native job clocks are held so wandering or native inventory work cannot replace the
 * production handoffs under observation. Entity movement and the native request manager remain
 * active. This focused fixture does not prove colony scheduling or native block placement. */
@GameTestHolder(FoundingPlankSupplyGameTest.NAMESPACE)
@PrefixGameTestTemplate(false)
public final class FoundingPlankSupplyGameTest
{
    public static final String NAMESPACE="colonyautopilot_plank_supply";
    private static final String CONVERSION="planning.citizenWoodConversion";
    private static final ResourceLocation RECIPE=ResourceLocation.fromNamespaceAndPath(NAMESPACE,"paid_spruce_to_birch");
    private enum Scenario { WALK, ABSENT, DISABLED, RESERVED, RATIO, STOCKED, SOURCE_RESERVED }
    private record Scene(GameTestHelper test,ServerLevel level,Colony colony,FakePlayer owner,IBuilding hall,
      IBuilding forester,BuildingBuilder builder,TileEntityRack source,TileEntityRack pantry,TileEntityRack destination,
      AbstractEntityCitizen actor,WorkOrderBuilding order,IToken<?> request,List<ItemStack> needs,Scenario scenario) {}

    @GameTest(template="colony",batch="plank_paid_walk",timeoutTicks=6000)
    public static void foresterLogWalksToHallBecomesExactPlanksAndReachesOriginalBuilder(GameTestHelper test)throws Exception { start(test,Scenario.WALK); }
    @GameTest(template="colony",batch="plank_absent_recipe",timeoutTicks=400)
    public static void noRegisteredConversionLeavesOtherSpeciesAtForester(GameTestHelper test)throws Exception { start(test,Scenario.ABSENT); }
    @GameTest(template="colony",batch="plank_disabled",timeoutTicks=400)
    public static void disabledConversionDoesNotBorrowOtherSpecies(GameTestHelper test)throws Exception { start(test,Scenario.DISABLED); }
    @GameTest(template="colony",batch="plank_native_reserve",timeoutTicks=400)
    public static void nativeForesterMinimumStockRemainsReserved(GameTestHelper test)throws Exception { start(test,Scenario.RESERVED); }
    @GameTest(template="colony",batch="plank_ratio",timeoutTicks=400)
    public static void realConversionRatioAndIntermediateBoardsBoundTheLogPickup(GameTestHelper test)throws Exception { start(test,Scenario.RATIO); }
    @GameTest(template="colony",batch="plank_stocked",timeoutTicks=400)
    public static void existingIntermediateBoardsAvoidAnotherLogWithdrawal(GameTestHelper test)throws Exception { start(test,Scenario.STOCKED); }
    @GameTest(template="colony",batch="plank_source_reserved",timeoutTicks=400)
    public static void intermediateBoardsOwedToTheSameBillAreNotSpentTwice(GameTestHelper test)throws Exception { start(test,Scenario.SOURCE_RESERVED); }

    private static void start(GameTestHelper test,Scenario scenario)throws Exception
    {
        try{setup(test,scenario);}catch(Throwable failure){LogUtils.getLogger().error("PLANK_SUPPLY setup failed for "+scenario,failure);throw propagate(failure);}
    }

    private static void setup(GameTestHelper test,Scenario scenario)throws Exception
    {
        var level=test.getLevel();var at=test.absolutePos(new BlockPos(30000+scenario.ordinal()*256,80,48));
        for(int x=(at.getX()-48)>>4;x<=(at.getX()+48)>>4;x++){
            for(int z=(at.getZ()-48)>>4;z<=(at.getZ()+48)>>4;z++){level.getChunk(x,z);level.setChunkForced(x,z,true);}
        }
        if(StructurePacks.getStructurePack("Caledonia")==null || !level.isPositionEntityTicking(at)){
            test.runAfterDelay(5,()->{try{start(test,scenario);}catch(Exception failure){throw new IllegalStateException(failure);}});return;
        }
        var owner=FakePlayerFactory.get(level,new GameProfile(UUID.randomUUID(),"PlankSupply"));
        owner.setPos(Vec3.atBottomCenterOf(at));owner.setInvulnerable(true);level.addNewPlayer(owner);
        var colony=(Colony)IColonyManager.getInstance().createColony(level,at,owner,"Paid plank supply","Caledonia");
        NativeCoordinatedSiteGameTests.prepareGround(test,colony,at);
        for(var pos:BlockPos.betweenClosed(at.offset(-24,0,-24),at.offset(24,5,24))){level.setBlockAndUpdate(pos,Blocks.AIR.defaultBlockState());}
        level.setDayTime(6000);
        for(var entry:Map.of("planning.realisticProgression","true","planning.hutProcurement","true","growth.enabled","false",
          "strategy.mode","auto","strategy.allowSpending","true","providence.enabled","false",CONVERSION,scenario==Scenario.DISABLED?"false":"true").entrySet()){
            setting(test,colony,entry.getKey(),entry.getValue());
        }
        var hall=NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutTownHall,at.west(10),"fundamentals/townhall",0);
        var moveIn=colony.getSettings().getSetting(com.minecolonies.core.colony.buildings.workerbuildings.BuildingTownHall.MOVE_IN);
        if(moveIn.getValue()){moveIn.trigger();}
        var forester=NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutLumberjack,at.east(10),"fundamentals/lumberjack",1);
        forester.getModule(BuildingModules.FORESTER_WORK).setHiringMode(com.minecolonies.api.colony.buildings.HiringMode.MANUAL);
        var builder=(BuildingBuilder)NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutBuilder,at.south(12),"fundamentals/builder",1);
        NativeStrategicGovernorGameTests.staff(test,colony,builder,builder.getModule(com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule.class),builder.getID().south());
        var builderWorker=builder.getAllAssignedCitizen().iterator().next();
        clear(builderWorker.getInventory());builderWorker.setSaturation(20);
        var home=NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutHome,at.south(18),"fundamentals/residence",0);
        var order=WorkOrderBuilding.create(WorkOrderType.BUILD,home);
        colony.getWorkManager().addWorkOrder(order,true);order.setClaimedBy(builder.getID());builder.setWorkOrder(order);
        int wanted=scenario==Scenario.RATIO?18:4;
        var needs=new ArrayList<ItemStack>();needs.add(new ItemStack(Items.BIRCH_PLANKS,wanted));
        if(scenario==Scenario.SOURCE_RESERVED){needs.add(new ItemStack(Items.SPRUCE_PLANKS,4));}
        for(var need:needs){builder.getModule(BuildingModules.BUILDING_RESOURCES).addNeededResource(need.copyWithCount(1),need.getCount());}
        var builderJob=(JobBuilder)builderWorker.getJob();if(builderJob.getWorkerAI()==null){builderJob.createAI();}
        var builderAI=builderJob.getWorkerAI();
        test.assertTrue(builderAI.getStateAI().checkTransition(new AITarget<>(builderAI.getState(),AIWorkerState.NEEDS_ITEM,0)),
          "The original native Builder must be actively waiting for the bill, rather than paused");
        var builderBrain=((com.minecolonies.core.entity.citizen.EntityCitizen)builderWorker.getEntity().orElseThrow()).getCitizenAI();
        test.assertTrue(builderBrain.checkTransition(new AITarget<>(builderBrain.getState(),CitizenAIState.WORKING,0)),
          "The native citizen must retain its active Builder job");
        var original=builder.getOpenRequestsOfType(builderWorker.getId(),com.google.common.reflect.TypeToken.of(Stack.class)).stream()
          .filter(request->request.getRequest().matches(new ItemStack(Items.BIRCH_PLANKS))).findFirst().orElse(null);
        var request=original==null?builder.createRequest(builderWorker,new Stack(new ItemStack(Items.BIRCH_PLANKS,wanted),wanted,wanted),false):original.getId();
        var person=colony.getCitizenManager().createAndRegisterCivilianData();
        colony.getCitizenManager().spawnOrCreateCivilian(person,level,List.of(at.south(2)),true);
        person.setSaturation(20);var actor=person.getEntity().orElseThrow();actor.setPersistenceRequired();
        if(scenario!=Scenario.WALK){actor.setNoAi(true);actor.setPos(Vec3.atBottomCenterOf(forester.getID().south()));actor.setDeltaMovement(Vec3.ZERO);actor.setOnGround(true);}
        var source=(TileEntityRack)level.getBlockEntity(forester.getID());
        var pantry=(TileEntityRack)level.getBlockEntity(hall.getID());
        var destination=(TileEntityRack)level.getBlockEntity(builder.getID());
        clear(source.getInventory());clear(pantry.getInventory());clear(destination.getInventory());clear(person.getInventory());
        source.getInventory().setStackInSlot(0,new ItemStack(Items.SPRUCE_LOG,scenario==Scenario.RESERVED?64:3));
        pantry.getInventory().setStackInSlot(0,new ItemStack(Items.BREAD,8));
        if(scenario==Scenario.RATIO){pantry.getInventory().setStackInSlot(1,new ItemStack(Items.SPRUCE_PLANKS,5));}
        if(scenario==Scenario.STOCKED || scenario==Scenario.SOURCE_RESERVED){pantry.getInventory().setStackInSlot(1,new ItemStack(Items.SPRUCE_PLANKS,4));}
        if(scenario==Scenario.RESERVED){forester.getModule(MinimumStockModule.class).addMinimumStock(new ItemStack(Items.SPRUCE_LOG),1);}
        // Only this focused fixture replaces its own recipe ID. No conversion is
        // packaged in the runtime or automatically enabled in a settlement test.
        var recipes=new ArrayList<RecipeHolder<?>>(level.getRecipeManager().getRecipes());recipes.removeIf(r->r.id().equals(RECIPE));
        if(scenario!=Scenario.ABSENT){recipes.add(new RecipeHolder<>(RECIPE,new StonecutterRecipe("",Ingredient.of(Items.SPRUCE_PLANKS),new ItemStack(Items.BIRCH_PLANKS,scenario==Scenario.RATIO?2:1))));}
        level.getRecipeManager().replaceRecipes(recipes);method("CitizenWoodConversion","clear").invoke(null);
        var table=hall.getID().east();var cutter=hall.getID().north();
        level.setBlockAndUpdate(table,Blocks.CRAFTING_TABLE.defaultBlockState());pantry.getPersistentData().putLong("colonyautopilot:founding_table",table.asLong());
        level.setBlockAndUpdate(cutter,Blocks.STONECUTTER.defaultBlockState());pantry.getPersistentData().putLong("colonyautopilot:founding_stonecutter",cutter.asLong());
        // Mob.NoAI does not stop MineColonies' independent citizen state machine.
        // Hold its generic transition clock; production walking goals, physics,
        // inventory transactions and native request resolution still run normally.
        for(var citizen:colony.getCitizenManager().getCitizens()){
            ((com.minecolonies.core.entity.citizen.EntityCitizen)citizen.getEntity().orElseThrow()).getCitizenAI().setTickRate(0);
        }
        var scene=new Scene(test,level,colony,owner,hall,forester,builder,source,pantry,destination,actor,order,request,List.copyOf(needs),scenario);
        if(scenario==Scenario.WALK){
            test.runAfterDelay(20,()->{try{walk(scene);}catch(Throwable failure){cleanup(scene);throw propagate(failure);}});return;
        }
        try{
            var action=collect(scene);
            boolean pickup=scenario==Scenario.RATIO || scenario==Scenario.SOURCE_RESERVED;
            test.assertTrue(count(actor.getCitizenData().getInventory(),Items.SPRUCE_LOG)==(pickup?1:0)
              && count(source.getInventory(),Items.SPRUCE_LOG)==(scenario==Scenario.RESERVED?64:pickup?2:3),
              "The actual registered route, ratio, native reserve and held intermediate stock must determine pickup: "+scenario+" action="+action);
            test.assertTrue(count(pantry.getInventory(),Items.BIRCH_PLANKS)==0 && count(actor.getCitizenData().getInventory(),Items.BIRCH_PLANKS)==0,
              "Procurement must not manufacture output in the source rack or carrier");
            LogUtils.getLogger().info("PLANK_SUPPLY PASS scenario={} action={} sourceLogs={} carriedLogs={}",scenario,action,count(source.getInventory(),Items.SPRUCE_LOG),count(actor.getCitizenData().getInventory(),Items.SPRUCE_LOG));
            cleanup(scene);test.succeed();
        }catch(Throwable failure){cleanup(scene);throw propagate(failure);}
    }

    private static void walk(Scene s)
    {
        var manager=s.colony().getRequestManager();var original=manager.getRequestForToken(s.request());
        var builderWorker=s.builder().getAllAssignedCitizen().iterator().next();var builderJob=(JobBuilder)builderWorker.getJob();
        s.test().assertTrue(original!=null && original.getRequest() instanceof Stack && original.getState()==RequestState.IN_PROGRESS
          && !original.hasParent() && original.getChildren().isEmpty() && original.getDeliveries().isEmpty()
          && s.builder().getCitizenForRequest(s.request()).orElse(null)==builderWorker && !builderWorker.isRequestAsync(s.request())
          && (manager.getResolverForRequest(s.request())==manager.getPlayerResolver() || manager.getResolverForRequest(s.request())==manager.getRetryingRequestResolver()),
          "The same native synchronous Builder leaf must be fallback-owned before any paid movement: "+requestDescription(s));
        var wanted=(Stack)original.getRequest();int requested=wanted.getCount(),minimum=wanted.getMinimumCount();
        var audit=FoundingMovementAudit.start(s.test(),s.colony(),true);
        class Journey {
            int ticks,stage,converted,delivered;String action;double travelled;Vec3 previous=s.actor().position();
            void tick(){try{
                s.level().setDayTime(6000);s.colony().getPackageManager().getCloseSubscribers().add(s.owner());
                travelled+=s.actor().position().distanceTo(previous);previous=s.actor().position();
                s.test().assertTrue(s.builder().getWorkOrder()==s.order() && s.actor().getCitizenData().getJob()==null,"The original order and carrier employment must be preserved");
                s.test().assertTrue(manager.getRequestForToken(s.request())==original && original.getRequest()==wanted
                  && wanted.getCount()==requested && wanted.getMinimumCount()==minimum && original.getChildren().isEmpty() && !original.hasParent()
                  && builderWorker.getJob()==builderJob && builderWorker.getWorkBuilding()==s.builder() && !builderWorker.isPaused()
                  && builderJob.getWorkerAI().getState()==AIWorkerState.NEEDS_ITEM,
                  "Paid supply must preserve the original native request, job and material-blocked order: "+requestDescription(s));
                int logs=count(s.source().getInventory(),Items.SPRUCE_LOG)+count(s.pantry().getInventory(),Items.SPRUCE_LOG)+count(s.actor().getCitizenData().getInventory(),Items.SPRUCE_LOG);
                int planks=count(s.pantry().getInventory(),Items.SPRUCE_PLANKS)+count(s.pantry().getInventory(),Items.BIRCH_PLANKS)
                  +count(s.actor().getCitizenData().getInventory(),Items.SPRUCE_PLANKS)+count(s.actor().getCitizenData().getInventory(),Items.BIRCH_PLANKS)+count(s.destination().getInventory(),Items.BIRCH_PLANKS);
                s.test().assertTrue(logs*4+planks==12,"Each paid log or resulting plank must be conserved through the physical route: logs="+logs+" planks="+planks+" stage="+stage);
                if(stage==0){
                    action=collect(s);
                    if(count(s.actor().getCitizenData().getInventory(),Items.SPRUCE_LOG)==1){reached(s,s.forester().getID(),"paid Forester pickup");stage=1;}
                    if(ticks>=200 && action==null){s.test().assertTrue(false,"A plank-only bill with a registered paid conversion did not choose the exportable Forester log");}
                }else if(stage==1){
                    action=(String)method("FoundingTimber","review",IColony.class,ServerLevel.class,IBuilding.class,TileEntityRack.class,AbstractEntityCitizen.class)
                      .invoke(null,s.colony(),s.level(),s.hall(),s.pantry(),s.actor());
                    if(count(s.pantry().getInventory(),Items.SPRUCE_LOG)==1){reached(s,s.hall().getID(),"paid log return");stage=2;}
                }else if(stage==2){
                    action=(String)method("HutRecipeProcurement","foundingMealCraft",IColony.class,ServerLevel.class,IBuilding.class,AbstractEntityCitizen.class,ItemStack.class,boolean.class)
                      .invoke(null,s.colony(),s.level(),s.hall(),s.actor(),new ItemStack(Items.SPRUCE_PLANKS),false);
                    if(count(s.pantry().getInventory(),Items.SPRUCE_PLANKS)==4){reached(s,s.hall().getID().east(),"registered four-plank craft");stage=3;}
                }else if(stage==3){
                    action=(String)method("CitizenWoodConversion","foundingBill",IColony.class,ServerLevel.class,IBuilding.class,TileEntityRack.class,AbstractEntityCitizen.class,List.class)
                      .invoke(null,s.colony(),s.level(),s.hall(),s.pantry(),s.actor(),s.needs());
                    int output=count(s.pantry().getInventory(),Items.BIRCH_PLANKS);
                    if(output>converted){reached(s,s.hall().getID().north(),"registered exact-species conversion");converted=output;}
                    if(output==4){stage=4;}
                }else{
                    // Enable only this synchronous production review. The focused
                    // scene does not claim a complete colony scheduling pass.
                    setting(s.test(),s.colony(),"growth.enabled","true");
                    try{action=(String)method("HutRecipeProcurement","supplyFirstBuilder",IColony.class,ServerLevel.class).invoke(null,s.colony(),s.level());}
                    finally{setting(s.test(),s.colony(),"growth.enabled","false");}
                    int arrived=count(s.destination().getInventory(),Items.BIRCH_PLANKS);
                    if(arrived>delivered){reached(s,s.builder().getID(),"physical original-Builder delivery");delivered=arrived;}
                    var request=s.colony().getRequestManager().getRequestForToken(s.request());
                    if(count(s.destination().getInventory(),Items.BIRCH_PLANKS)==4 && request!=null && request.getState()==RequestState.COMPLETED){
                        int accepted=request.getDeliveries().stream().filter(item->item.is(Items.BIRCH_PLANKS)).mapToInt(ItemStack::getCount).sum();
                        s.test().assertTrue(accepted>=((Stack)request.getRequest()).getMinimumCount() && accepted<=4,
                          "The original native request must record only physically delivered planks within its actual minimum and the paid four-plank batch");
                        s.test().assertTrue(count(s.source().getInventory(),Items.SPRUCE_LOG)==2 && count(s.actor().getCitizenData().getInventory(),Items.BIRCH_PLANKS)==0 && travelled>20,
                          "One paid Forester log must finish its real round trip without a second withdrawal");
                        LogUtils.getLogger().info("PLANK_SUPPLY PASS WALK originalRequest={} accepted={} order={} ticks={} walked={} sourceLogs2 deliveredBirch4",s.request(),accepted,s.order().getID(),ticks,travelled);
                        audit.finish();cleanup(s);s.test().succeed();return;
                    }
                }
                if(ticks%200==0){LogUtils.getLogger().info("PLANK_SUPPLY WALK tick={} stage={} action={} position={} source={} HallLogs={} HallSpruce={} HallBirch={} BuilderBirch={} request={}",ticks,stage,action,s.actor().blockPosition(),count(s.source().getInventory(),Items.SPRUCE_LOG),count(s.pantry().getInventory(),Items.SPRUCE_LOG),count(s.pantry().getInventory(),Items.SPRUCE_PLANKS),count(s.pantry().getInventory(),Items.BIRCH_PLANKS),count(s.destination().getInventory(),Items.BIRCH_PLANKS),requestDescription(s));}
                s.test().assertTrue(ticks++<5000,"Paid plank route stalled at stage "+stage+" action="+action);
            }catch(Throwable failure){audit.finish();cleanup(s);throw propagate(failure);}}
        }
        var journey=new Journey();audit.onObservedTick(observed->journey.tick());
    }

    private static String collect(Scene s)throws Exception
    {
        return (String)method("HutRecipeProcurement","collectSpecialistOutput",IColony.class,ServerLevel.class,AbstractEntityCitizen.class,List.class,Set.class,boolean.class,boolean.class,boolean.class,IBuilding.class)
          .invoke(null,s.colony(),s.level(),s.actor(),s.needs(),Set.of(Items.BIRCH_PLANKS),false,false,false,s.builder());
    }
    private static void reached(Scene s,BlockPos at,String action)throws Exception {
        s.test().assertTrue((Boolean)method("HutRecipeProcurement","inReach",ServerLevel.class,AbstractEntityCitizen.class,BlockPos.class)
          .invoke(null,s.level(),s.actor(),at),action+" must occur at the physical rack or workstation");
    }
    private static String requestDescription(Scene s){
        var request=s.colony().getRequestManager().getRequestForToken(s.request());if(request==null){return "missing:"+s.request();}
        return request.getId()+":"+request.getState()+":wanted="+request.getRequest()+":children="+request.getChildren()
          +":delivered="+request.getDeliveries()+":citizen="+s.builder().getCitizenForRequest(s.request()).map(c->Integer.toString(c.getId())).orElse("none");
    }
    private static Method method(String owner,String name,Class<?>... types)throws Exception {var method=Class.forName("com.backwards.colonyautopilot."+owner).getDeclaredMethod(name,types);method.setAccessible(true);return method;}
    private static void setting(GameTestHelper test,IColony colony,String name,String value){test.assertTrue(ColonySettings.set(colony,ColonySettings.key(name),value,"GameTest",false)==null,"Setting "+name);}
    private static int count(IItemHandler handler,Item item){int result=0;for(int slot=0;slot<handler.getSlots();slot++){var stack=handler.getStackInSlot(slot);if(stack.is(item)){result+=stack.getCount();}}return result;}
    private static void clear(IItemHandlerModifiable handler){for(int slot=0;slot<handler.getSlots();slot++){handler.setStackInSlot(slot,ItemStack.EMPTY);}}
    private static RuntimeException propagate(Throwable failure){
        if(failure instanceof java.lang.reflect.InvocationTargetException invoked && invoked.getCause()!=null){return propagate(invoked.getCause());}
        return failure instanceof RuntimeException runtime?runtime:new IllegalStateException(failure);
    }
    private static void cleanup(Scene s){
        var recipes=new ArrayList<RecipeHolder<?>>(s.level().getRecipeManager().getRecipes());
        recipes.removeIf(recipe->recipe.id().equals(RECIPE));s.level().getRecipeManager().replaceRecipes(recipes);
        try{method("CitizenWoodConversion","clear").invoke(null);}catch(Exception failure){throw new IllegalStateException(failure);}
        IColonyManager.getInstance().deleteColonyByWorld(s.colony().getID(),false,s.level());
        s.level().removePlayerImmediately(s.owner(),net.minecraft.world.entity.Entity.RemovalReason.DISCARDED);
    }
}
