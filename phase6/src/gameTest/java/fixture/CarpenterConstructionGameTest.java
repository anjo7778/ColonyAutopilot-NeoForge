// GPL-3.0. Funded native subsystem with an explicit fixture conversion recipe.
package fixture;

import com.backwards.colonyautopilot.ColonySettings;
import com.ldtteam.structurize.storage.StructurePacks;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.buildings.HiringMode;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.requestsystem.request.IRequest;
import com.minecolonies.api.colony.requestsystem.request.RequestState;
import com.minecolonies.api.colony.requestsystem.requestable.Stack;
import com.minecolonies.api.colony.requestsystem.requestable.crafting.PublicCrafting;
import com.minecolonies.api.colony.requestsystem.token.IToken;
import com.minecolonies.api.colony.workorders.WorkOrderType;
import com.minecolonies.api.crafting.ItemStorage;
import com.minecolonies.api.crafting.RecipeStorage;
import com.minecolonies.api.entity.citizen.AbstractEntityCitizen;
import com.minecolonies.api.research.IGlobalResearchTree;
import com.minecolonies.api.tileentities.AbstractTileEntityColonyBuilding;
import com.minecolonies.core.colony.Colony;
import com.minecolonies.core.colony.buildings.modules.BuildingModules;
import com.minecolonies.core.colony.buildings.modules.CourierAssignmentModule;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingBuilder;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingSawmill;
import com.minecolonies.core.colony.jobs.JobDeliveryman;
import com.minecolonies.core.colony.jobs.JobSawmill;
import com.minecolonies.core.colony.workorders.WorkOrderBuilding;
import com.minecolonies.core.tileentities.TileEntityRack;
import com.mojang.authlib.GameProfile;
import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.SingleRecipeInput;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.items.IItemHandler;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Real Carpenter travel and paid conversion; Builder/Courier are held for boundary observation, not delivery proof. */
@GameTestHolder("colonyautopilot_carpenter_prerequisite")
@PrefixGameTestTemplate(false)
public final class CarpenterConstructionGameTest {
    private static final String TRIP="colonyautopilot:carpenter_trip";
    private static final String ENABLED="planning.citizenWoodConversion";

    @GameTest(template="colony",batch="carpenter_builder_no_furniture",timeoutTicks=7000)
    public static void idleCarpenterFundsExistingBuilderBillWithoutStonecutter(GameTestHelper test){
        if(StructurePacks.getStructurePack("Caledonia")==null){
            test.runAfterDelay(5,()->idleCarpenterFundsExistingBuilderBillWithoutStonecutter(test));return;
        }
        var level=test.getLevel();
        // The adjacent template origins are much closer than these seeded yards.
        // Keep this scene separate from the exact-request fixture even if it fails with real drops.
        var center=test.absolutePos(new BlockPos(512,80,512));
        var owner=FakePlayerFactory.get(level,new GameProfile(UUID.randomUUID(),"BuilderWoodTest"));
        owner.setGameMode(GameType.SURVIVAL);owner.setInvulnerable(true);
        owner.setPos(Vec3.atBottomCenterOf(center.south(3)));
        var tickets=new ArrayList<ChunkPos>();
        level.addNewPlayer(owner);
        for(int x=(center.getX()-24)>>4;x<=(center.getX()+24)>>4;x++){
            for(int z=(center.getZ()-24)>>4;z<=(center.getZ()+24)>>4;z++){
                var chunk=new ChunkPos(x,z);
                if(!level.getForcedChunks().contains(chunk.toLong())){level.setChunkForced(x,z,true);tickets.add(chunk);}
            }
        }
        class Await {
            int polls;
            void check(){
                try{
                    var spawnPoints=List.of(center.south(5),center.east(14).south(),center.west(10).south(11));
                    if(spawnPoints.stream().anyMatch(p->!com.minecolonies.api.util.WorldUtil.isEntityBlockLoaded(level,p))){
                        test.assertTrue(polls++<200,"Native Carpenter/Builder/Courier spawn chunks must become entity-ticking");
                        test.runAfterDelay(1,this::check);return;
                    }
                    begin(test,center,owner,tickets);
                }catch(Throwable failure){closeObserver(level,owner,tickets);throw failure(failure);}
            }
        }
        test.runAfterDelay(1,new Await()::check);
    }

    private static void begin(GameTestHelper test,BlockPos center,FakePlayer owner,List<ChunkPos> tickets) throws Exception {
        var level=test.getLevel();
        var colony=(Colony)IColonyManager.getInstance().createColony(level,center,owner,"Funded Builder wood recovery","Caledonia");
        long oldDay=level.getDayTime();
        try{
            NativeCoordinatedSiteGameTests.prepareGround(test,colony,center);
            for(var at:BlockPos.betweenClosed(center.offset(-24,0,-24),center.offset(24,4,24))){level.setBlock(at,Blocks.AIR.defaultBlockState(),2);}
            level.setDayTime(2400);
            for(var key:List.of("growth.enabled","autoupgrade.enabled","providence.enabled","research.autoResearch",
                "workshops.warehouseStock","workshops.teachRecipes","production.enabled","tweaks.villageGolem",ENABLED)){
                setting(test,colony,key,"false");
            }
            setting(test,colony,"strategy.mode","auto");setting(test,colony,"strategy.allowSpending","true");
            var hall=NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutTownHall,center.west(14),"fundamentals/townhall",1);
            var warehouse=NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutWareHouse,center.south(12),"craftsmanship/storage/warehouse",2);
            NativeStrategicGovernorGameTests.rack(test,warehouse);
            var depot=NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutDeliveryman,center.west(10).south(10),"craftsmanship/storage/deliveryman",3);
            var courierModule=depot.getModule(BuildingModules.COURIER_WORK);courierModule.setHiringMode(HiringMode.MANUAL);
            NativeStrategicGovernorGameTests.staff(test,colony,depot,courierModule,depot.getID().south());
            var courier=depot.getAllAssignedCitizen().iterator().next();
            test.assertTrue(courier.getJob() instanceof JobDeliveryman && warehouse.getModule(CourierAssignmentModule.class).assignCitizen(courier),
                "A real native Courier must be assigned to the real Warehouse");
            courier.getEntity().orElseThrow().setNoAi(true);
            var builder=(BuildingBuilder)NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutBuilder,center.east(14),"fundamentals/builder",1);
            NativeStrategicGovernorGameTests.staff(test,colony,builder,builder.getModule(BuildingModules.BUILDER_WORK),builder.getID().south());
            builder.getAllAssignedCitizen().iterator().next().getEntity().orElseThrow().setNoAi(true);
            var order=WorkOrderBuilding.create(WorkOrderType.UPGRADE,builder);
            test.assertTrue(order!=null,"An actual native Builder work order must exist before conversion");
            colony.getWorkManager().addWorkOrder(order,true);order.setClaimedBy(builder.getID());builder.setWorkOrder(order);
            builder.getModule(BuildingModules.BUILDING_RESOURCES).addNeededResource(new ItemStack(Items.OAK_LOG),1);
            var mill=(BuildingSawmill)NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutSawmill,center,"craftsmanship/carpentry/sawmill",1);
            ((AbstractTileEntityColonyBuilding)level.getBlockEntity(center)).setSchematicCorners(center.offset(-10,-1,-10),center.offset(10,3,10));
            mill.setCorners(center.offset(-10,-1,-10),center.offset(10,3,10));
            var millWorkers=mill.getModule(BuildingModules.SAWMILL_WORK);millWorkers.setHiringMode(HiringMode.MANUAL);
            NativeStrategicGovernorGameTests.staff(test,colony,mill,millWorkers,center.south(5));
            var carpenter=mill.getAllAssignedCitizen().iterator().next();
            test.assertTrue(carpenter.getJob() instanceof JobSawmill,"The fixture needs a real native Carpenter");
            carpenter.getEntity().orElseThrow().setNoAi(true);
            carpenter.getInventory().setStackInSlot(0,new ItemStack(Items.BREAD,16));
            var research=IGlobalResearchTree.getInstance().getResearch(ResourceLocation.parse("minecolonies:technology"),ResourceLocation.parse("minecolonies:technology/woodwork"));
            var effect=colony.getResearchManager().getResearchEffectIdFrom(ModBlocks.blockHutSawmill);
            research.getEffects().stream().filter(e->e.getId().equals(effect)).forEach(colony.getResearchManager().getResearchEffects()::applyEffect);
            // A real but deliberately blocked vanilla ladder order is only the busy-worker negative control.
            var crafting=mill.getModule(BuildingModules.SAWMILL_CRAFT);
            var ladder=RecipeStorage.builder().withGridSize(3).withPrimaryOutput(new ItemStack(Items.LADDER,3))
                .withInputs(List.of(new ItemStorage(new ItemStack(Items.STICK,7)))).withIntermediate(Blocks.AIR).build();
            var recipeId=IColonyManager.getInstance().getRecipeManager().checkOrAddRecipe(ladder);
            test.assertTrue(crafting.addRecipe(recipeId),"The native Sawmill must accept its explicit vanilla ladder recipe");
            // More than twice interaction reach from the Sawmill anchor: the
            // native worker must actually carry the input between both places.
            var rack=center.west(9).north(2);
            level.setBlockAndUpdate(rack,ModBlocks.blockRack.defaultBlockState());mill.registerBlockPosition(level.getBlockState(rack),rack,level);
            ((TileEntityRack)level.getBlockEntity(rack)).getInventory().setStackInSlot(0,new ItemStack(Items.ACACIA_LOG));
            test.assertTrue(level.getRecipeManager().getAllRecipesFor(RecipeType.STONECUTTING).stream().anyMatch(holder->
                holder.id().equals(ResourceLocation.parse("colonyautopilot_gametest:fixture_paid_acacia_to_oak_log"))
                    && holder.value().matches(new SingleRecipeInput(new ItemStack(Items.ACACIA_LOG)),level)
                    && ItemStack.matches(holder.value().assemble(new SingleRecipeInput(new ItemStack(Items.ACACIA_LOG)),level.registryAccess()),new ItemStack(Items.OAK_LOG))),
                "The explicit fixture recipe must consume one real Acacia log and output one exact Oak log");
            var busyRoot=hall.createRequest(new Stack(new ItemStack(Items.LADDER,3),3,3),false);
            var scene=new Scene(test,colony,owner,tickets,center,hall,warehouse,builder,mill,carpenter,rack,busyRoot,order.getID(),oldDay);
            assertLogs(scene,1,0);assertNoFurniture(scene);
            waitForBusy(scene,0);
        }catch(Throwable failure){
            IColonyManager.getInstance().deleteColonyByWorld(colony.getID(),false,level);level.setDayTime(oldDay);throw failure(failure);
        }
    }

    private static void waitForBusy(Scene s,int polls){
        guarded(s,()->{
            s.colony.getPackageManager().getCloseSubscribers().add(s.owner);
            var root=s.colony.getRequestManager().getRequestForToken(s.busyRoot);
            var parent=root==null?null:craftingChild(s,root,0);
            if(parent==null || !s.job.getAssignedTasksFromDataStore().contains(parent.getId()) && !s.job.getTaskQueue().contains(parent.getId())){
                s.test.assertTrue(polls<200,"The staged ladder request must make the same native Carpenter busy: "+root);
                s.test.runAfterDelay(2,()->waitForBusy(s,polls+1));return;
            }
            setting(s.test,s.colony,ENABLED,"true");
            var assigned=new HashSet<>(s.job.getAssignedTasksFromDataStore());
            var queued=new ArrayList<>(s.job.getTaskQueue());
            s.last=review(s);
            s.test.assertTrue(assigned.equals(new HashSet<>(s.job.getAssignedTasksFromDataStore()))
                    && queued.equals(new ArrayList<>(s.job.getTaskQueue()))
                    && s.colony.getRequestManager().getRequestForToken(s.busyRoot)!=null
                    && s.colony.getRequestManager().getRequestForToken(parent.getId())==parent,
                "Builder-demand conversion must not cancel, replace or steal a native busy Carpenter's existing task");
            unchangedSource(s,"A natively assigned busy Carpenter must not touch the conversion input");
            // Release only this deliberately staged negative-control request, using native cancellation.
            s.colony.getRequestManager().updateRequestState(s.busyRoot,RequestState.CANCELLED);
            waitForIdle(s,0);
        });
    }

    private static IRequest<?> craftingChild(Scene s,IRequest<?> request,int depth){
        if(depth>4){return null;}if(request.getRequest() instanceof PublicCrafting){return request;}
        for(var token:request.getChildren()){
            var child=s.colony.getRequestManager().getRequestForToken(token);
            if(child!=null){var found=craftingChild(s,child,depth+1);if(found!=null){return found;}}
        }
        return null;
    }

    private static void waitForIdle(Scene s,int polls){
        guarded(s,()->{
            if(s.job.hasTask() || !s.job.getAssignedTasksFromDataStore().isEmpty() || !s.job.getTaskQueue().isEmpty()){
                s.test.assertTrue(polls<100,"Native cancellation must release only the staged busy control");
                s.test.runAfterDelay(2,()->waitForIdle(s,polls+1));return;
            }
            setting(s.test,s.colony,ENABLED,"false");review(s);unchangedSource(s,"Feature opt-out must retain the real input");
            setting(s.test,s.colony,ENABLED,"true");
            s.carpenter.setPaused(true);review(s);unchangedSource(s,"A paused idle Carpenter must retain the real input");s.carpenter.setPaused(false);
            s.test.assertTrue(!inReach(s,s.rack),"The positive movement proof must start outside registered-rack interaction reach");
            s.last=review(s);unchangedSource(s,"A distant Carpenter must physically approach before extracting input");
            s.actor.setNoAi(false);
            // Only the original Carpenter now walks and works. No actor repositioning,
            // item additions, direct native AI ticks or work-state writes occur below.
            s.released=s.level.getGameTime();watch(s);
        });
    }

    private static void watch(Scene s){
        guarded(s,()->{
            s.colony.getPackageManager().getCloseSubscribers().add(s.owner);
            if(s.level.getGameTime()%5==0){var result=review(s);if(result!=null){s.last=result;}}
            sameWorker(s);
            if(s.level.getGameTime()%100==0){assertNoFurniture(s);}
            int acacia=countAll(s,Items.ACACIA_LOG),oak=countAll(s,Items.OAK_LOG);
            s.test.assertTrue(acacia+oak==1,"Conversion must conserve exactly one paid log across racks, citizens and real drops: "+trace(s));
            var trip=s.actor.getPersistentData().getCompound(TRIP);
            int carriedAcacia=count(s.carpenter.getInventory(),Items.ACACIA_LOG),carriedOak=count(s.carpenter.getInventory(),Items.OAK_LOG);
            if(!s.picked && carriedAcacia==1){
                assertNoFurniture(s);
                s.test.assertTrue(count(s.stock(),Items.ACACIA_LOG)==0 && inReach(s,s.rack),"Physical pickup must occur beside the registered source rack: "+trace(s));
                s.test.assertTrue(trip.getBoolean("sawmillWork") && trip.getLong("mill")==s.mill.getID().asLong()
                        && trip.getLong("cutter")==s.mill.getID().asLong(),
                    "The paid trip must retain its original Sawmill and use native Sawmill work, not furniture");
                s.picked=true;
            }
            if(!s.worked && carriedOak==1){
                assertNoFurniture(s);
                s.test.assertTrue(s.picked && carriedAcacia==0 && acacia==0 && s.mill.isInBuilding(s.actor.blockPosition())
                        && inReach(s,s.mill.getID()) && !inReach(s,s.rack),
                    "The same Carpenter must carry the input from its rack and perform paid work at its own Sawmill: "+trace(s));
                s.worked=true;
            }
            if(!s.returned && count(s.stock(),Items.OAK_LOG)==1){
                assertNoFurniture(s);
                s.test.assertTrue(s.worked && carriedOak==0 && inReach(s,s.rack) && !s.actor.getPersistentData().contains(TRIP),
                    "The actual Carpenter must physically return its exact Oak log to the original registered rack: "+trace(s));
                s.returned=true;s.returnedAt=s.level.getGameTime();
            }
            if(s.returned){
                s.test.assertTrue(acacia==0 && oak==1 && !s.actor.getPersistentData().contains(TRIP),"Repeated review must not start a second paid conversion after the one-log bill is buffered");
                if(s.level.getGameTime()-s.returnedAt>=100){
                    s.test.assertTrue(s.picked && s.worked && s.returned,"All three physical paid-work stages must be observed");
                    LogUtils.getLogger().info("[CARPENTER BUILDER FIXTURE] PASS: original Carpenter collected, worked and returned one exact Oak log without a placed stonecutter; no repeat conversion");
                    s.test.succeed();s.close();return;
                }
            }
            var trace=trace(s);
            if(!trace.equals(s.lastTrace)){LogUtils.getLogger().info("[CARPENTER BUILDER FIXTURE] tick {} {}",s.level.getGameTime()-s.released,trace);s.lastTrace=trace;}
            s.test.assertTrue(s.level.getGameTime()-s.released<6000,"Paid no-furniture Builder conversion stalled: "+trace);
            s.test.runAfterDelay(1,()->watch(s));
        });
    }

    private static void unchangedSource(Scene s,String reason){
        sameWorker(s);assertLogs(s,1,0);assertNoFurniture(s);
        s.test.assertTrue(count(s.stock(),Items.ACACIA_LOG)==1 && count(s.carpenter.getInventory(),Items.ACACIA_LOG)==0
            && !s.actor.getPersistentData().contains(TRIP),reason+": "+s.last);
    }

    private static void sameWorker(Scene s){
        s.test.assertTrue(s.carpenter.getJob()==s.job && s.carpenter.getWorkBuilding()==s.mill
            && s.carpenter.getEntity().orElse(null)==s.actor,"The original native Carpenter, job and Sawmill must stay unchanged");
        s.test.assertTrue(s.builder.hasWorkOrder() && s.builder.getWorkOrder().getID()==s.orderId,
            "Conversion must retain the original active native Builder order");
    }

    private static void assertLogs(Scene s,int acacia,int oak){
        s.test.assertTrue(countAll(s,Items.ACACIA_LOG)==acacia && countAll(s,Items.OAK_LOG)==oak,
            "The funded scene must contain exactly "+acacia+" Acacia and "+oak+" Oak log(s)");
    }

    private static void assertNoFurniture(Scene s){
        for(var at:BlockPos.betweenClosed(s.center.offset(-24,0,-24),s.center.offset(24,4,24))){
            s.test.assertTrue(!s.level.getBlockState(at).is(Blocks.STONECUTTER) && !s.level.getBlockState(at).is(Blocks.CRAFTING_TABLE),
                "This native Sawmill conversion must work without any placed stonecutter or crafting-table furniture");
        }
        s.test.assertTrue(countAll(s,Items.STONECUTTER)==0 && countAll(s,Items.CRAFTING_TABLE)==0,
            "The scene must not contain a furniture kit that could be installed implicitly");
    }

    private static String review(Scene s) throws Exception {
        return (String)method("CitizenWoodConversion","review",IColony.class,ServerLevel.class,Map.class)
            .invoke(null,s.colony,s.level,warehouseStock(s));
    }

    private static Map<ItemStorage,Integer> warehouseStock(Scene s){
        var result=new HashMap<ItemStorage,Integer>();var seen=new HashSet<BlockPos>();
        s.test.assertTrue(s.level.isLoaded(s.warehouse.getID()) && s.warehouse.getItemHandlerCap()!=null,"Warehouse observation must be complete");
        var positions=new ArrayList<>(s.warehouse.getContainers());positions.add(s.warehouse.getID());
        for(var pos:positions){
            if(!seen.add(pos)){continue;}s.test.assertTrue(s.level.isLoaded(pos),"Warehouse inventory may not be inferred from an unloaded rack");
            if(s.level.getBlockEntity(pos) instanceof TileEntityRack rack){
                var inventory=rack.getInventory();
                for(int slot=0;slot<inventory.getSlots();slot++){
                    var stack=inventory.getStackInSlot(slot);
                    if(!stack.isEmpty()){result.merge(new ItemStorage(stack.copyWithCount(1),false,false),stack.getCount(),Integer::sum);}
                }
            }
        }
        return result;
    }

    private static boolean inReach(Scene s,BlockPos target) throws Exception {
        return (boolean)method("HutRecipeProcurement","inReach",ServerLevel.class,AbstractEntityCitizen.class,BlockPos.class)
            .invoke(null,s.level,s.actor,target);
    }

    private static int countAll(Scene s,Item item){
        int count=0;var seen=new HashSet<BlockPos>();
        for(var citizen:s.colony.getCitizenManager().getCitizens()){count+=count(citizen.getInventory(),item);}
        for(var building:s.colony.getServerBuildingManager().getBuildings().values()){
            var positions=new ArrayList<>(building.getContainers());positions.add(building.getID());
            for(var pos:positions){if(seen.add(pos) && s.level.getBlockEntity(pos) instanceof TileEntityRack rack){count+=count(rack.getInventory(),item);}}
        }
        for(var drop:s.level.getEntitiesOfClass(ItemEntity.class,s.area,e->e.isAlive() && e.getItem().is(item))){count+=drop.getItem().getCount();}
        return count;
    }

    private static int count(IItemHandler inventory,Item item){
        int count=0;for(int slot=0;slot<inventory.getSlots();slot++){var stack=inventory.getStackInSlot(slot);if(stack.is(item)){count+=stack.getCount();}}return count;
    }

    private static String trace(Scene s){
        var trip=s.actor.getPersistentData().getCompound(TRIP);
        return "position="+s.actor.blockPosition()+" input="+countAll(s,Items.ACACIA_LOG)+" output="+countAll(s,Items.OAK_LOG)
            +" carried="+java.util.stream.IntStream.range(0,s.carpenter.getInventory().getSlots()).mapToObj(s.carpenter.getInventory()::getStackInSlot)
                .filter(stack->!stack.isEmpty()).map(stack->stack.getCount()+"x"+BuiltInRegistries.ITEM.getKey(stack.getItem())).toList()
            +" phase="+(trip.isEmpty()?"none":trip.getBoolean("return")?"return":"work")+" sawmillWork="+trip.getBoolean("sawmillWork")
            +" stages="+List.of(s.picked,s.worked,s.returned)+" navDone="+s.actor.getNavigation().isDone()+" last="+s.last;
    }

    private static Method method(String type,String name,Class<?>... arguments) throws Exception {
        var method=Class.forName("com.backwards.colonyautopilot."+type).getDeclaredMethod(name,arguments);method.setAccessible(true);return method;
    }
    private static void setting(GameTestHelper test,IColony colony,String key,String value){
        test.assertTrue(ColonySettings.set(colony,ColonySettings.key(key),value,"GameTest",false)==null,"Cannot set "+key);
    }
    private static void guarded(Scene s,Checked action){try{action.run();}catch(Throwable failure){s.close();throw failure(failure);}}
    private static RuntimeException failure(Throwable failure){
        LogUtils.getLogger().error("Funded Carpenter construction fixture failed",failure);
        var cause=failure;while(cause.getCause()!=null){cause=cause.getCause();}
        if(cause instanceof RuntimeException runtime){return runtime;}if(cause instanceof Error error){throw error;}
        return new IllegalStateException(cause.getMessage(),failure);
    }
    private static void closeObserver(ServerLevel level,FakePlayer owner,List<ChunkPos> tickets){
        owner.discard();for(var chunk:tickets){level.setChunkForced(chunk.x,chunk.z,false);}
    }
    @FunctionalInterface private interface Checked {void run() throws Exception;}

    private static final class Scene {
        final GameTestHelper test;final ServerLevel level;final IColony colony;final FakePlayer owner;final List<ChunkPos> tickets;
        final BlockPos center,rack;final AABB area;final IBuilding hall,warehouse;final BuildingBuilder builder;final BuildingSawmill mill;
        final ICitizenData carpenter;final AbstractEntityCitizen actor;final JobSawmill job;final IToken<?> busyRoot;final int orderId;final long oldDay;
        boolean picked,worked,returned,closed;long released,returnedAt;String last="not reviewed",lastTrace="";
        Scene(GameTestHelper test,IColony colony,FakePlayer owner,List<ChunkPos> tickets,BlockPos center,IBuilding hall,IBuilding warehouse,
              BuildingBuilder builder,BuildingSawmill mill,ICitizenData carpenter,BlockPos rack,IToken<?> busyRoot,int orderId,long oldDay){
            this.test=test;this.level=test.getLevel();this.colony=colony;this.owner=owner;this.tickets=tickets;this.center=center;this.hall=hall;
            this.warehouse=warehouse;this.builder=builder;this.mill=mill;this.carpenter=carpenter;this.rack=rack;this.busyRoot=busyRoot;
            this.orderId=orderId;this.oldDay=oldDay;this.actor=carpenter.getEntity().orElseThrow();this.job=(JobSawmill)carpenter.getJob();
            this.area=new AABB(Vec3.atLowerCornerOf(center.offset(-24,-2,-24)),Vec3.atLowerCornerOf(center.offset(25,6,25)));
        }
        IItemHandler stock(){return ((TileEntityRack)level.getBlockEntity(rack)).getInventory();}
        void close(){
            if(closed){return;}closed=true;IColonyManager.getInstance().deleteColonyByWorld(colony.getID(),false,level);
            level.setDayTime(oldDay);closeObserver(level,owner,tickets);
        }
    }
}
