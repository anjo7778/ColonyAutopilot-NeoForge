// GPL-3.0. Native partial request receipt, paid pickup, placement and remaining debt.
package fixture;

import com.backwards.colonyautopilot.ColonySettings;
import com.ldtteam.structurize.blueprints.v1.Blueprint;
import com.ldtteam.structurize.storage.StructurePacks;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.permissions.Action;
import com.minecolonies.api.colony.requestsystem.request.IRequest;
import com.minecolonies.api.colony.requestsystem.request.RequestState;
import com.minecolonies.api.colony.requestsystem.requestable.Stack;
import com.minecolonies.api.colony.requestsystem.requestable.crafting.PublicCrafting;
import com.minecolonies.api.colony.requestsystem.requestable.deliveryman.Delivery;
import com.minecolonies.api.colony.requestsystem.token.IToken;
import com.minecolonies.api.colony.workorders.WorkOrderType;
import com.minecolonies.api.crafting.IRecipeStorage;
import com.minecolonies.api.entity.ai.statemachine.AITarget;
import com.minecolonies.api.entity.ai.statemachine.states.AIWorkerState;
import com.minecolonies.api.entity.ai.statemachine.states.CitizenAIState;
import com.minecolonies.api.entity.citizen.AbstractEntityCitizen;
import com.minecolonies.core.colony.Colony;
import com.minecolonies.core.colony.buildings.modules.BuildingModules;
import com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingBuilder;
import com.minecolonies.core.colony.jobs.AbstractJobCrafter;
import com.minecolonies.core.colony.jobs.JobBuilder;
import com.minecolonies.core.colony.requestsystem.management.IStandardRequestManager;
import com.minecolonies.core.colony.workorders.WorkOrderBuilding;
import com.minecolonies.core.entity.ai.workers.builder.EntityAIStructureBuilder;
import com.minecolonies.core.entity.ai.workers.util.BuildingStructureHandler;
import com.minecolonies.core.tileentities.TileEntityRack;
import com.mojang.authlib.GameProfile;
import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.tick.EntityTickEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.IItemHandlerModifiable;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

@GameTestHolder(NativePartialBuilderReceiptGameTest.NAMESPACE)
@PrefixGameTestTemplate(false)
@EventBusSubscriber(modid="colonyautopilot_gametest")
public final class NativePartialBuilderReceiptGameTest
{
    public static final String NAMESPACE="colonyautopilot_partial_builder";
    private static final String BASE="com.backwards.colonyautopilot.";
    private static final Set<UUID> HELD=new java.util.HashSet<>();
    private static final java.util.Map<GameTestHelper,Integer> SITES=new java.util.IdentityHashMap<>();
    private record Scene(GameTestHelper test,ServerLevel level,Colony colony,FakePlayer owner,IBuilding hall,BuildingBuilder builder,
      ICitizenData citizen,AbstractEntityCitizen actor,EntityAIStructureBuilder ai,WorkOrderBuilding order,BlockPos site,List<BlockPos> cells,IToken<?> token) {}
    @FunctionalInterface private interface Check { void run(Scene scene)throws Exception; }

    @SubscribeEvent public static void holdSetupActors(EntityTickEvent.Pre event)
    {
        if(NAMESPACE.equals(System.getProperty("neoforge.enabledGameTestNamespaces")) && HELD.contains(event.getEntity().getUUID())){event.setCanceled(true);}
    }

    @GameTest(template="colony",batch="partial_builder_paid",timeoutTicks=14000)
    public static void thirtyPaidSlabsCompleteOnlyTheirReceiptThenNativeBuilderPlacesAndRequestsRemainder(GameTestHelper test)throws Exception
    {
        start(test,30,1,scene->{
            final var original=request(scene); final var originalJob=scene.citizen().getJob();
            final int before=totalSlabs(scene); final var result=ack(scene);
            test.assertTrue(result!=null && original.getState()==RequestState.COMPLETED
              && original.getId().equals(scene.token()) && ((Stack)original.getRequest()).getCount()==108
              && original.getDeliveries().size()==1 && original.getDeliveries().getFirst().getCount()==30
              && totalSlabs(scene)==before && bill(scene)==108,
              "The original108/min1 request must record exactly the30 paid slabs without moving stock or reducing the bill: "+result+" state="+original.getState());
            final var repeated=ack(scene);LogUtils.getLogger().info("PARTIAL_BUILDER RECEIPT before={} after={} stock={} drops={} repeated={} original={}",before,totalSlabs(scene),stock(scene),drops(scene),repeated,original.getState());
            test.assertTrue(repeated==null && totalSlabs(scene)==30,"A second receipt cannot acknowledge or duplicate the original stock: before="+before+" after="+totalSlabs(scene)+" repeated="+repeated);
            final var audit=FoundingMovementAudit.start(test,scene.colony(),true);
            final long began=scene.level().getGameTime(); final Vec3 initial=scene.actor().position();
            HELD.remove(scene.actor().getUUID());
            class Poll { final Set<IToken<?>> seen=new java.util.HashSet<>(); void tick(){
                try {
                    int placed=placed(scene),held=stock(scene),dropped=drops(scene);
                    test.assertTrue(placed+held+dropped==30,"Each physical slab must be stored, carried, placed or dropped exactly once: "+placed+"/"+held+"/"+dropped);
                    test.assertTrue(scene.citizen().getJob()==originalJob && scene.builder().getWorkOrder()==scene.order(),"Native job and exact original work order changed");
                    var remainder=scene.builder().getOpenRequestsByRequestableType().values().stream().flatMap(java.util.Collection::stream)
                      .filter(token->!token.equals(scene.token())).map(scene.colony().getRequestManager()::getRequestForToken)
                      .filter(r->r!=null && r.getRequest() instanceof Stack wanted && wanted.matches(new ItemStack(Items.OAK_SLAB))).toList();
                    for(var next:remainder){if(seen.add(next.getId())){LogUtils.getLogger().info("PARTIAL_BUILDER native remainder created token={} count={} minimum={} placed={} held={} bill={} bucket={}",next.getId(),((Stack)next.getRequest()).getCount(),((Stack)next.getRequest()).getMinimumCount(),placed,held,bill(scene),scene.builder().getRequiredResources()==null?"null":scene.builder().getRequiredResources().getResourceMap());}}
                    if((scene.level().getGameTime()-began)%400==0){LogUtils.getLogger().info("PARTIAL_BUILDER tick={} placed={} held={} dropped={} bill={} worker={} state={} remainder={}",
                      scene.level().getGameTime()-began,placed,held,dropped,bill(scene),scene.actor().position(),scene.ai().getState(),remainder.stream().map(r->r.getId()+":"+((Stack)r.getRequest()).getCount()+":"+r.getState()).toList());}
                    if(placed==30 && held==0 && dropped==0 && bill(scene)==78 && !remainder.isEmpty()){
                        test.assertTrue(scene.actor().position().distanceTo(initial)>8,"The native Builder must really leave the original pickup approach");
                        test.assertTrue(remainder.stream().allMatch(r->((Stack)r.getRequest()).getCount()>0 && ((Stack)r.getRequest()).getCount()<=78
                          && ((Stack)r.getRequest()).getMinimumCount()==1),"Native remainder must stay bounded by the78 unplaced slabs");
                        test.assertTrue(original.getDeliveries().stream().mapToInt(ItemStack::getCount).sum()==30,"The original receipt was inflated later");
                        audit.finish();LogUtils.getLogger().info("PARTIAL_BUILDER PASS original={} requested=108 minimum=1 receipt=30 placed=30 remaining=78 requests={} originalState={}",
                          scene.token(),remainder.stream().map(r->r.getId()+":"+((Stack)r.getRequest()).getCount()).toList(),original.getState());
                        cleanup(scene);test.succeed();return;
                    }
                    if(scene.level().getGameTime()-began>13000){audit.finish();test.fail("Native paid partial stalled: placed="+placed+" held="+held+" bill="+bill(scene)+" state="+scene.ai().getState()+" remainder="+remainder.size());cleanup(scene);return;}
                    // The existing movement audit owns the sole per-tick scheduling chain.
                }catch(Throwable failure){LogUtils.getLogger().error("PARTIAL_BUILDER physical failure placed={} held={} bill={} state={} order={} originalOrder={}",placed(scene),stock(scene),bill(scene),scene.ai().getState(),scene.builder().getWorkOrder(),scene.order().getID(),failure);audit.finish();cleanup(scene);throw new IllegalStateException("Native partial physical proof",failure);}
            }}
            final var poll=new Poll();audit.onObservedTick(observed->poll.tick());
        },false);
    }

    @GameTest(template="colony",batch="partial_builder_minimum")
    public static void nativeMinimumExactComponentsAndMissingStockAreRequired(GameTestHelper test)throws Exception
    {
        start(test,30,31,scene->{
            denied(scene,"native minimum31 exceeds30");
            clear(scene.citizen().getInventory());clear(rack(scene));
            denied(scene,"no paid inputs");
            var named=new ItemStack(Items.OAK_SLAB,64);named.set(DataComponents.CUSTOM_NAME,Component.literal("Reserved component variant"));
            rack(scene).setStackInSlot(0,named);rack(scene).setStackInSlot(1,new ItemStack(Items.OAK_SLAB,30));
            denied(scene,"different components cannot make up the native minimum");
            LogUtils.getLogger().info("PARTIAL_BUILDER minimum/components/no-input controls PASS");
        },true);
    }

    @GameTest(template="colony",batch="partial_builder_manual")
    public static void fullStockCannotBypassManualDisabledProtectedOrMissingAuthority(GameTestHelper test)throws Exception
    {
        start(test,108,1,scene->{
            scene.builder().getSetting(BuildingBuilder.MODE).trigger();denied(scene,"manual Builder with whole batch");scene.builder().getSetting(BuildingBuilder.MODE).trigger();
            scene.citizen().setPaused(true);denied(scene,"paused native worker");scene.citizen().setPaused(false);
            setting(scene,"planning.hutProcurement","false");denied(scene,"disabled procurement");setting(scene,"planning.hutProcurement","true");
            setting(scene,"strategy.mode","advisory");denied(scene,"observe governor");setting(scene,"strategy.mode","auto");
            setting(scene,"strategy.allowSpending","false");denied(scene,"spending denied");setting(scene,"strategy.allowSpending","true");
            final var rights=scene.colony().getPermissions();rights.setPermission(rights.getRankOwner(),Action.OPEN_CONTAINER,false);
            try{denied(scene,"native container authority denied");}finally{rights.setPermission(rights.getRankOwner(),Action.OPEN_CONTAINER,true);}
            var shield=method(Class.forName(BASE+"DashboardSiteSettings"),"setBuilding",IColony.class,BlockPos.class,ResourceLocation.class,boolean.class);
            shield.invoke(null,scene.colony(),scene.builder().getID(),BuiltInRegistries.BLOCK.getKey(ModBlocks.blockHutBuilder),true);
            try{denied(scene,"protected Builder");}finally{shield.invoke(null,scene.colony(),scene.builder().getID(),BuiltInRegistries.BLOCK.getKey(ModBlocks.blockHutBuilder),false);}
            LogUtils.getLogger().info("PARTIAL_BUILDER manual/disabled/authority controls PASS");
        },true);
    }

    @GameTest(template="colony",batch="partial_builder_ownership")
    public static void originalLeafAndSynchronousRequestOwnershipCannotUseLegacyFallback(GameTestHelper test)throws Exception
    {
        start(test,108,1,scene->{
            final var request=request(scene);final var job=(JobBuilder)scene.citizen().getJob();
            job.getAsyncRequests().add(scene.token());denied(scene,"asynchronous citizen request");job.getAsyncRequests().remove(scene.token());
            scene.actor().getPersistentData().put("colonyautopilot:first_builder_parcel",new net.minecraft.nbt.CompoundTag());
            denied(scene,"owned paid Autopilot parcel");scene.actor().getPersistentData().remove("colonyautopilot:first_builder_parcel");
            ((Stack)request.getRequest()).setCanBeResolvedByBuilding(false);denied(scene,"native building resolution forbidden");((Stack)request.getRequest()).setCanBeResolvedByBuilding(true);
            var child=scene.hall().createRequest(new Stack(new ItemStack(Items.DIAMOND),1,1),true);
            scene.colony().getRequestManager().getRequestForToken(child).setParent(scene.token());request.addChild(child);denied(scene,"active child must not be cancelled by override");request.removeChild(child);scene.colony().getRequestManager().getRequestForToken(child).setParent(null);
            request.setParent(child);denied(scene,"parent-owned request");request.setParent(null);
            request.overrideCurrentDeliveries(com.google.common.collect.ImmutableList.of(new ItemStack(Items.OAK_SLAB,1)));denied(scene,"pre-existing receipt");request.overrideCurrentDeliveries(com.google.common.collect.ImmutableList.of());
            final var manager=(IStandardRequestManager)scene.colony().getRequestManager();
            final var retry=manager.getRetryingRequestResolver();
            final var owners=manager.getRequestResolverRequestAssignmentDataStore().getAssignments();
            final var originalOwner=manager.getResolverForRequest(scene.token());
            final var other=originalOwner==retry?manager.getPlayerResolver():retry;
            final boolean already=owners.getOrDefault(other.getId(),List.of()).contains(scene.token());
            test.assertTrue(!already,"Contradictory-owner control needs exactly one original fallback owner");
            final boolean hadOther=owners.containsKey(other.getId());
            owners.computeIfAbsent(other.getId(),ignored->new ArrayList<>()).add(scene.token());
            try{denied(scene,"contradictory native resolver assignment");}finally{owners.get(other.getId()).remove(scene.token());if(!hadOther){owners.remove(other.getId());}}
            scene.colony().getRequestManager().updateRequestState(child,RequestState.CANCELLED);
            LogUtils.getLogger().info("PARTIAL_BUILDER leaf/synchronous/parcel/assignment controls PASS");
        },true);
    }

    @GameTest(template="colony",batch="partial_builder_min_stock")
    public static void wholeBatchCannotStealManualMinimumStock(GameTestHelper test)throws Exception
    {
        start(test,108,1,scene->{
            var stock=scene.builder().getModule(BuildingModules.MIN_STOCK);stock.addMinimumStock(new ItemStack(Items.OAK_SLAB),1);
            denied(scene,"native minimum stock line");
            LogUtils.getLogger().info("PARTIAL_BUILDER manual native minimum-stock control PASS");
        },true);
    }

    @GameTest(template="colony",batch="partial_builder_other_stack")
    public static void wholeBatchCannotStealAnotherNativeRequest(GameTestHelper test)throws Exception
    {
        start(test,108,1,scene->{
            final var manager=scene.colony().getRequestManager();
            var other=manager.createRequest(scene.hall().getRequester(),new Stack(new ItemStack(Items.OAK_SLAB),5,1));
            test.assertTrue(other!=scene.token() && manager.getRequestForToken(other)!=null,"Competing native registry token must be distinct");
            denied(scene,"other registered native Stack owner");
            LogUtils.getLogger().info("PARTIAL_BUILDER competing native Stack control PASS");
        },true);
    }

    @GameTest(template="colony",batch="partial_builder_delivery")
    public static void unreceivedNativeDeliveryLifecycleKeepsItsPaidClaim(GameTestHelper test)throws Exception
    {
        start(test,108,1,scene->{
            final var manager=scene.colony().getRequestManager();
            final var token=manager.createRequest(scene.hall().getRequester(),new Delivery(scene.builder().getLocation(),scene.hall().getLocation(),new ItemStack(Items.OAK_SLAB,5),5));
            final var other=manager.getRequestForToken(token);
            denied(scene,"new native Delivery claim");
            // Reconstruct each native persisted unreceived lifecycle boundary;
            // do not execute/cancel its delivery or modify the current Builder.
            other.overrideCurrentDeliveries(com.google.common.collect.ImmutableList.of(new ItemStack(Items.OAK_SLAB,5)));
            for(var state:List.of(RequestState.RESOLVED,RequestState.COMPLETED,RequestState.OVERRULED,RequestState.FINALIZING)){
                other.setState(manager,state);denied(scene,"unreceived native output in "+state);
                test.assertTrue(other.getState()==state && ((Delivery)other.getRequest()).getStack().getCount()==5,"Recovery changed an alternate native lifecycle boundary");
            }
            LogUtils.getLogger().info("PARTIAL_BUILDER paid Delivery RESOLVED/COMPLETED/OVERRULED/FINALIZING controls PASS");
        },true);
    }

    @GameTest(template="colony",batch="partial_builder_completed")
    public static void anotherActuallyCompletedNativeReceiptCannotReuseTheSameStock(GameTestHelper test)throws Exception
    {
        start(test,108,1,scene->{
            final var manager=scene.colony().getRequestManager();
            final var completed=scene.builder().createRequest(scene.citizen(),new Stack(new ItemStack(Items.OAK_SLAB),5,1),false);
            final var other=manager.getRequestForToken(completed);
            test.assertTrue(other!=null && other.getState()==RequestState.COMPLETED,"Paid local stock must produce a native completed-but-unreceived receipt");
            denied(scene,"actual completed but unreceived native stock claim");
            test.assertTrue(other.getState()==RequestState.COMPLETED && stock(scene)==108,"The competing native receipt or physical stock changed");
            LogUtils.getLogger().info("PARTIAL_BUILDER actual completed-unreceived native receipt control PASS");
        },true);
    }

    @GameTest(template="colony",batch="partial_builder_recipe_reservation")
    public static void realNativeRecipeReservationsAreSubtractedBeforeReceipt(GameTestHelper test)throws Exception
    {
        start(test,30,1,scene->{
            final var mill=NativeStrategicGovernorGameTests.hut(test,scene.colony(),ModBlocks.blockHutSawmill,scene.builder().getID().north(18),"craftsmanship/sawmill",1);
            NativeStrategicGovernorGameTests.staff(test,scene.colony(),mill,mill.getModule(WorkerBuildingModule.class),mill.getID().east());
            final var crafter=mill.getAllAssignedCitizen().iterator().next();HELD.add(crafter.getEntity().orElseThrow().getUUID());
            final var registry=Class.forName(BASE+"RegistryRecipes").getDeclaredConstructor();registry.setAccessible(true);final var recipes=registry.newInstance();
            final var templates=(List<?>)method(recipes.getClass(),"forOutput",ServerLevel.class,ItemStack.class).invoke(recipes,scene.level(),new ItemStack(Items.CHISELED_BOOKSHELF));
            Object chosen=null;
            for(final var candidate:templates){if(ResourceLocation.parse("minecraft:chiseled_bookshelf").equals(method(candidate.getClass(),"id").invoke(candidate))){chosen=candidate;break;}}
            test.assertTrue(chosen!=null,"Recipe reservation needs the actual installed vanilla chiseled bookshelf recipe");
            final var ingredients=new ArrayList<ItemStack>();for(int i=0;i<9;i++){ingredients.add(new ItemStack(i>=3 && i<=5?Items.OAK_SLAB:Items.OAK_PLANKS));}
            final var storage=(IRecipeStorage)method(chosen.getClass(),"storage",ServerLevel.class,List.class).invoke(chosen,scene.level(),ingredients);
            test.assertTrue(storage!=null,"Native storage must represent the installed paid recipe");
            final var recipe=IColonyManager.getInstance().getRecipeManager().checkOrAddRecipe(storage);
            test.assertTrue(mill.getModule(BuildingModules.SAWMILL_CRAFT).addRecipe(recipe),"Native Carpenter must admit the actual recipe for reservation control");
            final var production=mill.createRequest(crafter,new PublicCrafting(new ItemStack(Items.CHISELED_BOOKSHELF),10,recipe),false);
            test.assertTrue(((AbstractJobCrafter)crafter.getJob()).getTaskQueue().contains(production) || ((AbstractJobCrafter)crafter.getJob()).getAssignedTasks().contains(production),"Native resolver must have queued the actual recipe task");
            @SuppressWarnings("unchecked") final var reserved=mill.reservedStacksExcluding((IRequest<Stack>)request(scene));
            final int slabs=reserved.entrySet().stream().filter(entry->entry.getKey().getItemStack().is(Items.OAK_SLAB)).mapToInt(java.util.Map.Entry::getValue).sum();
            test.assertTrue(slabs==30,"Actual native queued recipe must reserve exactly30 paid slabs, got "+slabs);
            denied(scene,"native queued recipe reserves all30 slabs");
            LogUtils.getLogger().info("PARTIAL_BUILDER native registered recipe reservation=30 paid stock=30 PASS");
        },true);
    }

    @GameTest(template="colony",batch="partial_builder_exact_minimum")
    public static void existingSplitReceiptHonorsItsNativeMinimumAndToolIdentity(GameTestHelper test)throws Exception
    {
        FoundingTableGameTest.builderConfirmsSplitDeliveryOnlyOnceAndOnlyWhenFullyFunded(test);
    }

    private static void start(GameTestHelper test,int quantity,int minimum,Check check,boolean synchronous)throws Exception
    {
        final var level=test.getLevel();final var at=test.absolutePos(new BlockPos(112000+SITES.computeIfAbsent(test,key->SITES.size())*512,80,0));
        for(int x=(at.getX()-48)>>4;x<=(at.getX()+48)>>4;x++){for(int z=(at.getZ()-48)>>4;z<=(at.getZ()+48)>>4;z++){level.getChunk(x,z);level.setChunkForced(x,z,true);}}
        if(StructurePacks.getStructurePack("Caledonia")==null || !level.isPositionEntityTicking(at)){
            test.runAfterDelay(10,()->{try{start(test,quantity,minimum,check,synchronous);}catch(Exception e){throw new IllegalStateException(e);}});return;
        }
        final var owner=FakePlayerFactory.get(level,new GameProfile(UUID.randomUUID(),"PartialBuilder"));owner.setPos(Vec3.atBottomCenterOf(at));owner.setInvulnerable(true);level.addNewPlayer(owner);
        final var colony=(Colony)IColonyManager.getInstance().createColony(level,at,owner,"Native partial Builder","Caledonia");
        NativeCoordinatedSiteGameTests.prepareGround(test,colony,at);
        for(var pos:BlockPos.betweenClosed(at.offset(-30,0,-30),at.offset(30,6,30))){level.setBlockAndUpdate(pos,Blocks.AIR.defaultBlockState());}
        level.setDayTime(6000);
        final var hall=NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutTownHall,at.west(18),"fundamentals/townhall",1);
        final var builder=(BuildingBuilder)NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutBuilder,at,"fundamentals/builder",1);
        NativeStrategicGovernorGameTests.staff(test,colony,builder,builder.getModule(WorkerBuildingModule.class),at.west(12).north(3));
        final var citizen=builder.getAllAssignedCitizen().iterator().next();final var actor=citizen.getEntity().orElseThrow();
        actor.setPos(Vec3.atBottomCenterOf(at.west(12).north(3)));actor.setPersistenceRequired();citizen.setSaturation(30);HELD.add(actor.getUUID());
        clear(citizen.getInventory());clear(((TileEntityRack)level.getBlockEntity(at)).getInventory());
        final var target=NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutHome,at.east(10).south(3),"fundamentals/residence",0);
        final var order=WorkOrderBuilding.create(WorkOrderType.BUILD,target);colony.getWorkManager().addWorkOrder(order,true);order.setClaimedBy(builder.getID());builder.setWorkOrder(order);
        final var blueprint=new Blueprint((short)10,(short)1,(short)12,level.registryAccess());blueprint.setCachePrimaryOffset(BlockPos.ZERO);
        blueprint.addBlockState(BlockPos.ZERO,ModBlocks.blockHutHome.defaultBlockState());
        for(int x=1;x<=9;x++){for(int z=0;z<12;z++){blueprint.addBlockState(new BlockPos(x,0,z),Blocks.OAK_SLAB.defaultBlockState());}}
        order.setBlueprint(blueprint,level);order.setCleared(true);order.setRequested(true);
        final var job=(JobBuilder)citizen.getJob();if(job.getWorkerAI()==null){job.createAI();}final var ai=(EntityAIStructureBuilder)job.getWorkerAI();
        final var stages=new com.minecolonies.core.entity.ai.workers.util.BuildingProgressStage[]{com.minecolonies.core.entity.ai.workers.util.BuildingProgressStage.BUILD_SOLID,com.minecolonies.core.entity.ai.workers.util.BuildingProgressStage.WEAK_SOLID};
        final var handler=new BuildingStructureHandler<>(level,order,ai,stages);ai.setStructurePlacer(handler);
        // This reconstructs an active material-blocked order, with the native
        // unstarted cursor in its actual stage. A null progress would make the
        // native resource bucket unavailable during its first consumption.
        builder.setProgressPos(com.ldtteam.structurize.placement.AbstractBlueprintIterator.NULL_POS,stages[0]);
        final var cells=new ArrayList<BlockPos>();final var rotated=handler.getBluePrint();
        for(var relative:BlockPos.betweenClosed(BlockPos.ZERO,new BlockPos(rotated.getSizeX()-1,rotated.getSizeY()-1,rotated.getSizeZ()-1))){
            if(rotated.getBlockState(relative).is(Blocks.OAK_SLAB)){cells.add(handler.getProgressPosInWorld(relative).immutable());}
        }
        test.assertTrue(cells.size()==108 && cells.stream().distinct().count()==108,"Native rotated blueprint must expose exactly108 distinct paid slab cells");
        LogUtils.getLogger().info("PARTIAL_BUILDER native authored cells={} first={} last={} rotation={}",cells.size(),cells.getFirst(),cells.getLast(),order.getRotationMirror());
        builder.getModule(BuildingModules.BUILDING_RESOURCES).resetNeededResources();builder.getModule(BuildingModules.BUILDING_RESOURCES).addNeededResource(new ItemStack(Items.OAK_SLAB),108);
        test.assertTrue(ai.getStateAI().checkTransition(new AITarget<>(ai.getState(),AIWorkerState.NEEDS_ITEM,0)),"Native Builder must enter NEEDS_ITEM");
        test.assertTrue(((com.minecolonies.core.entity.citizen.EntityCitizen)actor).getCitizenAI().checkTransition(new AITarget<>(((com.minecolonies.core.entity.citizen.EntityCitizen)actor).getCitizenAI().getState(),CitizenAIState.WORKING,0)),"Native citizen must work");
        final var token=builder.createRequest(citizen,new Stack(new ItemStack(Items.OAK_SLAB),108,minimum),false);
        final var scene=new Scene(test,level,colony,owner,hall,builder,citizen,actor,ai,order,target.getID(),List.copyOf(cells),token);
        for(var entry:java.util.Map.of("planning.realisticProgression","true","planning.hutProcurement","true","growth.enabled","false","strategy.mode","auto","strategy.enabled","true","strategy.allowSpending","true","providence.enabled","false","workshops.teachRecipes","false").entrySet()){setting(scene,entry.getKey(),entry.getValue());}
        final var moveIn=colony.getSettings().getSetting(com.minecolonies.core.colony.buildings.workerbuildings.BuildingTownHall.MOVE_IN);if(moveIn.getValue()){moveIn.trigger();}
        test.runAfterDelay(20,()->{
            try{
                final var manager=colony.getRequestManager();test.assertTrue(request(scene).getState()==RequestState.IN_PROGRESS &&
                  (manager.getResolverForRequest(token)==manager.getPlayerResolver() || manager.getResolverForRequest(token)==manager.getRetryingRequestResolver()),"Setup must retain a native fallback-owned original request before paid fixture stock arrives");
                for(int left=quantity,slot=0;left>0;slot++){int part=Math.min(64,left);rack(scene).setStackInSlot(slot,new ItemStack(Items.OAK_SLAB,part));left-=part;}
                check.run(scene);if(synchronous){cleanup(scene);test.succeed();}
            }catch(Throwable error){cleanup(scene);LogUtils.getLogger().error("PARTIAL_BUILDER fixture failure",error);throw new IllegalStateException("Native partial Builder control",error);}
        });
    }

    private static String ack(Scene s)throws Exception{return (String)method(Class.forName(BASE+"HutRecipeProcurement"),"acknowledgeDeliveredBill",IColony.class,BuildingBuilder.class).invoke(null,s.colony(),s.builder());}
    private static IRequest<?> request(Scene s){return s.colony().getRequestManager().getRequestForToken(s.token());}
    private static IItemHandlerModifiable rack(Scene s){return ((TileEntityRack)s.level().getBlockEntity(s.builder().getID())).getInventory();}
    private static int count(IItemHandler inventory){int result=0;for(int i=0;i<inventory.getSlots();i++){var stack=inventory.getStackInSlot(i);if(stack.is(Items.OAK_SLAB)){result+=stack.getCount();}}return result;}
    private static int stock(Scene s){return count(s.citizen().getInventory())+count(rack(s));}
    private static int placed(Scene s){return (int)s.cells().stream().filter(pos->s.level().getBlockState(pos).is(Blocks.OAK_SLAB)).count();}
    private static int drops(Scene s){return s.level().getEntitiesOfClass(ItemEntity.class,new AABB(s.builder().getID()).inflate(48)).stream().map(ItemEntity::getItem).filter(stack->stack.is(Items.OAK_SLAB)).mapToInt(ItemStack::getCount).sum();}
    private static int totalSlabs(Scene s){return stock(s)+placed(s)+drops(s);}
    private static int bill(Scene s){return s.builder().getNeededResources().values().stream().filter(line->line.getItemStack().is(Items.OAK_SLAB)).mapToInt(line->line.getAmount()).sum();}
    private static void clear(IItemHandlerModifiable inventory){for(int i=0;i<inventory.getSlots();i++){inventory.setStackInSlot(i,ItemStack.EMPTY);}}
    private static void denied(Scene s,String reason)throws Exception{
        var request=request(s);var children=Set.copyOf(request.getChildren());var parent=request.getParent();var deliveries=request.getDeliveries().stream().map(ItemStack::copy).toList();
        int held=totalSlabs(s),remaining=bill(s);var result=ack(s);
        s.test().assertTrue(result==null && request(s)==request && request.getState()==RequestState.IN_PROGRESS && Set.copyOf(request.getChildren()).equals(children)
          && java.util.Objects.equals(parent,request.getParent()) && request.getDeliveries().size()==deliveries.size() && java.util.stream.IntStream.range(0,deliveries.size()).allMatch(i->ItemStack.matches(deliveries.get(i),request.getDeliveries().get(i))) && totalSlabs(s)==held && bill(s)==remaining,
          reason+" must preserve exact original request, graph, stock and bill through the real entry: "+result);
    }
    private static void setting(Scene s,String key,String value){s.test().assertTrue(ColonySettings.set(s.colony(),ColonySettings.key(key),value,"GameTest",false)==null,"Cannot set "+key+"="+value);}
    private static Method method(Class<?> type,String name,Class<?>... parameters)throws Exception{var m=type.getDeclaredMethod(name,parameters);m.setAccessible(true);return m;}
    private static void cleanup(Scene s){for(var c:s.colony().getCitizenManager().getCitizens()){c.getEntity().ifPresent(a->HELD.remove(a.getUUID()));}IColonyManager.getInstance().deleteColonyByWorld(s.colony().getID(),false,s.level());s.level().removePlayerImmediately(s.owner(),net.minecraft.world.entity.Entity.RemovalReason.DISCARDED);}
}
