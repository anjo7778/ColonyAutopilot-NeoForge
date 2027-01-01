// GPL-3.0. Funded native dispatch regressions; recipes and buildings are explicit fixture inputs.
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
import com.minecolonies.core.colony.jobs.JobSawmill;
import com.minecolonies.core.colony.workorders.WorkOrderBuilding;
import com.minecolonies.core.tileentities.TileEntityRack;
import com.mojang.authlib.GameProfile;
import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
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
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Real paid pickup/work/return by two independent native Carpenters, with no actor relocation after release.
 * Generic native job transition clocks are held in this focused fixture; paid conversion goals, ordinary movement,
 * inventory operations and the native request manager remain active. This does not prove Courier delivery. */
@GameTestHolder("colonyautopilot_carpenter_independent")
@PrefixGameTestTemplate(false)
public final class CarpenterIndependentWorkersGameTest {
    private static final String TRIP="colonyautopilot:carpenter_trip";
    private static final String PREREQUISITE="colonyautopilot:carpenter_prerequisite";
    private static final String ENABLED="planning.citizenWoodConversion";

    @GameTest(template="colony",batch="independent_carpenter_paused",timeoutTicks=8500)
    public static void pausedPaidTripDoesNotBlockAnotherCarpenterAndResumes(GameTestHelper test){start(test,false);}

    @GameTest(template="colony",batch="independent_carpenter_busy",timeoutTicks=8500)
    public static void nativeTaskHoldsItsPaidTripWithoutBlockingAnotherCarpenter(GameTestHelper test){start(test,true);}

    private static void start(GameTestHelper test,boolean busy){
        if(StructurePacks.getStructurePack("Caledonia")==null){test.runAfterDelay(5,()->start(test,busy));return;}
        var level=test.getLevel();var center=test.absolutePos(new BlockPos(busy?1024:512,80,512));
        var owner=FakePlayerFactory.get(level,new GameProfile(UUID.randomUUID(),busy?"BusyWoodDispatch":"PausedWoodDispatch"));
        owner.setGameMode(GameType.SURVIVAL);owner.setInvulnerable(true);owner.setPos(Vec3.atBottomCenterOf(center.south(3)));level.addNewPlayer(owner);
        var tickets=new ArrayList<ChunkPos>();
        for(int x=(center.getX()-32)>>4;x<=(center.getX()+32)>>4;x++){
            for(int z=(center.getZ()-32)>>4;z<=(center.getZ()+32)>>4;z++){
                var chunk=new ChunkPos(x,z);if(!level.getForcedChunks().contains(chunk.toLong())){level.setChunkForced(x,z,true);tickets.add(chunk);}
            }
        }
        class Await {
            int polls;
            void check(){try{
                if(List.of(center.south(20),center.east(12).south(5),center.west(12).south(5),center.west(26).south())
                    .stream().anyMatch(p->!com.minecolonies.api.util.WorldUtil.isEntityBlockLoaded(level,p))){
                    test.assertTrue(polls++<200,"All native worker chunks must become entity-ticking");test.runAfterDelay(1,this::check);return;
                }
                begin(test,center,owner,tickets,busy);
            }catch(Throwable failure){closeObserver(level,owner,tickets);throw failure(failure);}}
        }
        test.runAfterDelay(1,new Await()::check);
    }

    private static void begin(GameTestHelper test,BlockPos center,FakePlayer owner,List<ChunkPos> tickets,boolean busy) throws Exception {
        var level=test.getLevel();long oldDay=level.getDayTime();
        var colony=(Colony)IColonyManager.getInstance().createColony(level,center,owner,"Independent paid Carpenter dispatch","Caledonia");
        try{
            NativeCoordinatedSiteGameTests.prepareGround(test,colony,center);
            for(var at:BlockPos.betweenClosed(center.offset(-32,0,-32),center.offset(32,4,32))){level.setBlock(at,Blocks.AIR.defaultBlockState(),2);}
            level.setDayTime(2400);
            for(var key:List.of("growth.enabled","autoupgrade.enabled","providence.enabled","research.autoResearch",
                "workshops.warehouseStock","workshops.teachRecipes","production.enabled","tweaks.villageGolem",ENABLED)){
                setting(test,colony,key,"false");
            }
            setting(test,colony,"strategy.mode","auto");setting(test,colony,"strategy.allowSpending","true");
            var hall=NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutTownHall,center.north(24),"fundamentals/townhall",1);
            var warehouse=NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutWareHouse,center.south(24),"craftsmanship/storage/warehouse",2);
            NativeStrategicGovernorGameTests.rack(test,warehouse);
            var depot=NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutDeliveryman,center.south(19),"craftsmanship/storage/deliveryman",3);
            var courierModule=depot.getModule(BuildingModules.COURIER_WORK);courierModule.setHiringMode(HiringMode.MANUAL);
            NativeStrategicGovernorGameTests.staff(test,colony,depot,courierModule,depot.getID().south());
            var courier=depot.getAllAssignedCitizen().iterator().next();
            test.assertTrue(warehouse.getModule(CourierAssignmentModule.class).assignCitizen(courier),"A real native Courier must service the Warehouse");
            courier.getEntity().orElseThrow().setNoAi(true);
            var builder=(BuildingBuilder)NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutBuilder,center.west(26),"fundamentals/builder",1);
            NativeStrategicGovernorGameTests.staff(test,colony,builder,builder.getModule(BuildingModules.BUILDER_WORK),builder.getID().south());
            builder.getAllAssignedCitizen().iterator().next().getEntity().orElseThrow().setNoAi(true);
            var order=WorkOrderBuilding.create(WorkOrderType.UPGRADE,builder);
            colony.getWorkManager().addWorkOrder(order,true);order.setClaimedBy(builder.getID());builder.setWorkOrder(order);
            builder.getModule(BuildingModules.BUILDING_RESOURCES).addNeededResource(new ItemStack(Items.OAK_LOG),2);
            makeMill(test,colony,center.west(12),busy?2:1);makeMill(test,colony,center.east(12),busy?2:1);
            // Select the actual first review entry, rather than assuming building-map iteration order.
            var ordered=colony.getServerBuildingManager().getBuildings().values().stream()
                .filter(BuildingSawmill.class::isInstance).map(BuildingSawmill.class::cast).toList();
            test.assertTrue(ordered.size()==2,"The native scene must contain exactly two independent Sawmills");
            var first=new Worker(ordered.get(0));var second=new Worker(ordered.get(1));
            second.citizen.setPaused(true);
            var research=IGlobalResearchTree.getInstance().getResearch(ResourceLocation.parse("minecolonies:technology"),ResourceLocation.parse("minecolonies:technology/woodwork"));
            var effect=colony.getResearchManager().getResearchEffectIdFrom(ModBlocks.blockHutSawmill);
            research.getEffects().stream().filter(e->e.getId().equals(effect)).forEach(colony.getResearchManager().getResearchEffects()::applyEffect);
            if(busy){
                var recipe=RecipeStorage.builder().withGridSize(1).withPrimaryOutput(new ItemStack(Items.OAK_PLANKS,4))
                    .withInputs(List.of(new ItemStorage(new ItemStack(Items.OAK_LOG)))).withIntermediate(Blocks.AIR).build();
                var recipeId=IColonyManager.getInstance().getRecipeManager().checkOrAddRecipe(recipe);
                test.assertTrue(first.mill.getModule(BuildingModules.SAWMILL_CRAFT).addRecipe(recipeId),"Only the first Sawmill learns the explicit native Oak-plank recipe");
            }
            test.assertTrue(level.getRecipeManager().getAllRecipesFor(RecipeType.STONECUTTING).stream().anyMatch(holder->
                holder.id().equals(ResourceLocation.parse("colonyautopilot_gametest:fixture_paid_acacia_to_oak_log"))
                    && holder.value().matches(new SingleRecipeInput(new ItemStack(Items.ACACIA_LOG)),level)
                    && ItemStack.matches(holder.value().assemble(new SingleRecipeInput(new ItemStack(Items.ACACIA_LOG)),level.registryAccess()),new ItemStack(Items.OAK_LOG))),
                "The explicit fixture conversion must consume one real Acacia log for one exact Oak log");
            var scene=new Scene(test,colony,owner,tickets,center,hall,warehouse,builder,order.getID(),first,second,busy,oldDay);
            // MineColonies' generic citizen brain ticks independently of Mob.NoAI.
            // Hold that unrelated clock so native dumping/Courier pickups cannot
            // substitute for the paid goal's own observed pickup/work/return.
            for(var person:colony.getCitizenManager().getCitizens()){
                ((com.minecolonies.core.entity.citizen.EntityCitizen)person.getEntity().orElseThrow()).getCitizenAI().setTickRate(0);
            }
            scene.audit=FoundingMovementAudit.start(test,colony,true,busy?"busy-carpenter":"paused-carpenter");
            setting(test,colony,ENABLED,"true");first.actor.setNoAi(false);second.actor.setNoAi(false);
            scene.released=level.getGameTime();scene.audit.onObservedTick(ignored->watch(scene));
        }catch(Throwable failure){IColonyManager.getInstance().deleteColonyByWorld(colony.getID(),false,level);level.setDayTime(oldDay);throw failure(failure);}
    }

    private static void makeMill(GameTestHelper test,Colony colony,BlockPos at,int input){
        var level=test.getLevel();var mill=(BuildingSawmill)NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutSawmill,at,"craftsmanship/carpentry/sawmill",1);
        ((AbstractTileEntityColonyBuilding)level.getBlockEntity(at)).setSchematicCorners(at.offset(-9,-1,-9),at.offset(9,3,9));
        mill.setCorners(at.offset(-9,-1,-9),at.offset(9,3,9));
        var work=mill.getModule(BuildingModules.SAWMILL_WORK);work.setHiringMode(HiringMode.MANUAL);
        NativeStrategicGovernorGameTests.staff(test,colony,mill,work,at.south(5));
        var citizen=mill.getAllAssignedCitizen().iterator().next();citizen.getEntity().orElseThrow().setNoAi(true);
        citizen.getInventory().setStackInSlot(0,new ItemStack(Items.BREAD,16));
        var rack=at.north(8);level.setBlockAndUpdate(rack,ModBlocks.blockRack.defaultBlockState());mill.registerBlockPosition(level.getBlockState(rack),rack,level);
        ((TileEntityRack)level.getBlockEntity(rack)).getInventory().setStackInSlot(0,new ItemStack(Items.ACACIA_LOG,input));
    }

    private static void watch(Scene s){guarded(s,()->{
        s.colony.getPackageManager().getCloseSubscribers().add(s.owner);
        invariant(s);
        long elapsed=s.level.getGameTime()-s.released;
        s.test.assertTrue(elapsed<7800,"Independent Carpenter dispatch did not finish: "+trace(s));
        if(s.stage==0 && s.first.actor.getPersistentData().contains(TRIP)){
            var trip=s.first.actor.getPersistentData().getCompound(TRIP);
            s.test.assertTrue(count(s.first.citizen.getInventory(),Items.ACACIA_LOG)==1 && inReach(s,s.first,s.first.rack)
                && trip.getBoolean("sawmillWork") && trip.getInt("order")==s.orderId,"The first Carpenter must physically acquire its real paid construction input");
            s.held=trip.copy();s.heldItem=s.first.citizen.getInventory().getStackInSlot(trip.getInt("slot")).copy();
            if(s.busy){
                setting(s.test,s.colony,ENABLED,"false");
                s.nativeRoot=s.hall.createRequest(new Stack(new ItemStack(Items.OAK_PLANKS,4),4,4),false);
                s.stage=1;
            }else{
                s.first.citizen.setPaused(true);releaseSecond(s);
            }
        }
        if(s.stage==1){
            heldUnchanged(s);
            var root=s.colony.getRequestManager().getRequestForToken(s.nativeRoot);
            var craft=root==null?null:craftingChild(s,root,0);
            if(craft!=null && s.first.job.getAssignedTasksFromDataStore().contains(craft.getId())){
                s.nativeParent=craft;s.assigned=Set.copyOf(s.first.job.getAssignedTasksFromDataStore());s.queue=List.copyOf(s.first.job.getTaskQueue());
                setting(s.test,s.colony,ENABLED,"true");releaseSecond(s);
            }
            s.test.assertTrue(elapsed<1500,"A real unrelated native crafting parent must become assigned while the original paid trip is held: "+trace(s));
        }
        if(s.stage==2){
            heldUnchanged(s);
            if(s.busy){
                s.test.assertTrue(s.colony.getRequestManager().getRequestForToken(s.nativeRoot)!=null
                    && s.colony.getRequestManager().getRequestForToken(s.nativeParent.getId())==s.nativeParent
                    && s.assigned.equals(Set.copyOf(s.first.job.getAssignedTasksFromDataStore()))
                    && s.queue.equals(List.copyOf(s.first.job.getTaskQueue())),"Independent conversion must preserve the first Carpenter's native parent and task ownership");
            }else{s.test.assertTrue(s.first.citizen.isPaused(),"The first Carpenter must remain manually paused until explicitly resumed");}
            s.test.assertTrue(!s.first.actor.getPersistentData().contains(PREREQUISITE),"A held conversion receipt must not start a second prerequisite errand");
            observeSecond(s);
            s.test.assertTrue(s.level.getGameTime()-s.independentStarted<2400,"A held first trip must not block the independent second Carpenter: "+trace(s));
            if(s.secondReturned){
                s.second.citizen.setPaused(true);
                if(s.busy){s.passedAt=s.level.getGameTime();s.stage=4;}
                else{s.first.citizen.setPaused(false);s.stage=3;}
            }
        }
        if(s.stage==3){
            if(!s.firstWorked && count(s.first.citizen.getInventory(),Items.OAK_LOG)==1){
                s.test.assertTrue(inReach(s,s.first,s.first.mill.getID()) && !inReach(s,s.first,s.first.rack),"The resumed first Carpenter must perform real paid conversion at its Sawmill");s.firstWorked=true;
            }
            if(count(s.first.stock(s.level),Items.OAK_LOG)==1 && !s.first.actor.getPersistentData().contains(TRIP)){
                s.test.assertTrue(s.firstWorked && inReach(s,s.first,s.first.rack),"The resumed original receipt must return its exact paid output to the original rack");
                s.passedAt=s.level.getGameTime();s.stage=4;
            }
        }
        if(s.stage==4){
            if(s.busy){heldUnchanged(s);s.test.assertTrue(!s.first.actor.getPersistentData().contains(PREREQUISITE),"Repeated reviews must not create a second errand for the held native task");}
            if(s.level.getGameTime()-s.passedAt>=60){
                s.test.assertTrue(s.secondPicked && s.secondWorked && s.secondReturned,"The independent Carpenter must physically collect, convert and return the paid output");
                LogUtils.getLogger().info("CARPENTER_INDEPENDENT PASS mode={} ticks={} source={} output={} firstResumed={} originalOrder={}",
                    s.busy?"native-task":"paused",elapsed,countAll(s,Items.ACACIA_LOG),countAll(s,Items.OAK_LOG),!s.busy && s.firstWorked,s.orderId);
                s.audit.finish();s.test.succeed();s.close();return;
            }
        }
        if(s.stage!=1 && s.level.getGameTime()%5==0){var result=review(s);if(result!=null){s.last=result;}}
        if(elapsed%200==0){LogUtils.getLogger().info("CARPENTER_INDEPENDENT {}",trace(s));}
    });}

    private static void releaseSecond(Scene s) throws Exception {
        s.second.citizen.setPaused(false);
        setting(s.test,s.colony,"strategy.enabled","true");
        setting(s.test,s.colony,"strategy.mode","advisory");
        s.test.assertTrue(review(s)==null,"The global advisory policy must continue to hold all conversion work");heldUnchanged(s);
        setting(s.test,s.colony,"strategy.mode","auto");setting(s.test,s.colony,"strategy.allowSpending","false");
        s.test.assertTrue(review(s)==null,"The global spending opt-out must continue to hold all conversion work");heldUnchanged(s);
        setting(s.test,s.colony,"strategy.allowSpending","true");
        setting(s.test,s.colony,"strategy.enabled","false");
        s.test.assertTrue(!s.second.actor.getPersistentData().contains(TRIP),"Global holds may not start a second paid trip");
        s.stage=2;s.independentStarted=s.level.getGameTime();
    }

    private static void observeSecond(Scene s) throws Exception {
        if(!s.secondPicked && count(s.second.citizen.getInventory(),Items.ACACIA_LOG)==1){
            s.test.assertTrue(inReach(s,s.second,s.second.rack) && s.second.actor.getPersistentData().contains(TRIP),"The independent worker must physically collect its own paid input");s.secondPicked=true;
        }
        if(!s.secondWorked && count(s.second.citizen.getInventory(),Items.OAK_LOG)==1){
            s.test.assertTrue(s.secondPicked && inReach(s,s.second,s.second.mill.getID()) && !inReach(s,s.second,s.second.rack),"The independent worker must convert at its own Sawmill, after leaving its rack");s.secondWorked=true;
        }
        if(!s.secondReturned && count(s.second.stock(s.level),Items.OAK_LOG)==1){
            s.test.assertTrue(s.secondWorked && inReach(s,s.second,s.second.rack) && !s.second.actor.getPersistentData().contains(TRIP),"The independent worker must physically return its exact paid output");s.secondReturned=true;
        }
    }

    private static void heldUnchanged(Scene s){
        s.test.assertTrue(s.held.equals(s.first.actor.getPersistentData().getCompound(TRIP))
            && ItemStack.matches(s.heldItem,s.first.citizen.getInventory().getStackInSlot(s.held.getInt("slot"))),
            "The unavailable Carpenter's original cargo, slot and paid trip receipt must remain unchanged: "+trace(s));
    }

    private static void invariant(Scene s){
        s.test.assertTrue(s.builder.hasWorkOrder() && s.builder.getWorkOrder().getID()==s.orderId,"The same native Builder order must remain authoritative");
        for(var worker:List.of(s.first,s.second)){
            s.test.assertTrue(worker.citizen.getEntity().orElse(null)==worker.actor && worker.citizen.getWorkBuilding()==worker.mill && worker.citizen.getJob()==worker.job,
                "Each native Carpenter must keep its original entity, employment and job");
            s.test.assertTrue(worker.mill.getModule(BuildingModules.SAWMILL_WORK).getHiringMode()==HiringMode.MANUAL,"Manual staffing choices must remain unchanged");
        }
        s.test.assertTrue(countAll(s,Items.ACACIA_LOG)+countAll(s,Items.OAK_LOG)==(s.busy?4:2),"All real input/output logs must be conserved across bags, registered racks and drops: "+trace(s));
        s.test.assertTrue(countAll(s,Items.OAK_PLANKS)==0,"The unrelated unpaid crafting parent may not be marked complete or granted its output");
    }

    private static IRequest<?> craftingChild(Scene s,IRequest<?> request,int depth){
        if(depth>4){return null;}if(request.getRequest() instanceof PublicCrafting){return request;}
        for(var token:request.getChildren()){var child=s.colony.getRequestManager().getRequestForToken(token);if(child!=null){var found=craftingChild(s,child,depth+1);if(found!=null){return found;}}}return null;
    }
    private static String review(Scene s) throws Exception {
        s.test.assertTrue(count(s.warehouse.getItemHandlerCap(),Items.OAK_LOG)==0,"The held Courier keeps Warehouse output observation empty");
        return (String)method("CitizenWoodConversion","review",IColony.class,ServerLevel.class,Map.class).invoke(null,s.colony,s.level,Map.of());
    }
    private static boolean inReach(Scene s,Worker worker,BlockPos at) throws Exception {
        return (boolean)method("HutRecipeProcurement","inReach",ServerLevel.class,AbstractEntityCitizen.class,BlockPos.class).invoke(null,s.level,worker.actor,at);
    }
    private static int count(IItemHandler inventory,Item item){int count=0;for(int slot=0;slot<inventory.getSlots();slot++){var stack=inventory.getStackInSlot(slot);if(stack.is(item)){count+=stack.getCount();}}return count;}
    private static int countAll(Scene s,Item item){
        int count=0;var seen=new HashSet<BlockPos>();
        for(var citizen:s.colony.getCitizenManager().getCitizens()){count+=count(citizen.getInventory(),item);}
        for(var building:s.colony.getServerBuildingManager().getBuildings().values()){
            var points=new ArrayList<>(building.getContainers());points.add(building.getID());
            for(var pos:points){if(seen.add(pos) && s.level.getBlockEntity(pos) instanceof TileEntityRack rack){count+=count(rack.getInventory(),item);}}
        }
        for(var drop:s.level.getEntitiesOfClass(ItemEntity.class,s.area,e->e.isAlive() && e.getItem().is(item))){count+=drop.getItem().getCount();}return count;
    }
    private static String trace(Scene s){return "mode="+(s.busy?"busy":"paused")+" stage="+s.stage+" tick="+(s.level.getGameTime()-s.released)
        +" first="+s.first.actor.blockPosition()+" firstTrip="+s.first.actor.getPersistentData().contains(TRIP)+" second="+s.second.actor.blockPosition()
        +" secondTrip="+s.second.actor.getPersistentData().contains(TRIP)+" stages="+List.of(s.secondPicked,s.secondWorked,s.secondReturned)+" last="+s.last;}
    private static Method method(String type,String name,Class<?>... args) throws Exception {var method=Class.forName("com.backwards.colonyautopilot."+type).getDeclaredMethod(name,args);method.setAccessible(true);return method;}
    private static void setting(GameTestHelper test,IColony colony,String key,String value){test.assertTrue(ColonySettings.set(colony,ColonySettings.key(key),value,"GameTest",false)==null,"Cannot set "+key);}
    private static void guarded(Scene s,Checked action){try{action.run();}catch(Throwable failure){s.close();throw failure(failure);}}
    private static RuntimeException failure(Throwable failure){LogUtils.getLogger().error("Independent Carpenter fixture failed",failure);var cause=failure;while(cause.getCause()!=null){cause=cause.getCause();}if(cause instanceof RuntimeException runtime){return runtime;}if(cause instanceof Error error){throw error;}return new IllegalStateException(cause.getMessage(),failure);}
    private static void closeObserver(ServerLevel level,FakePlayer owner,List<ChunkPos> tickets){owner.discard();for(var chunk:tickets){level.setChunkForced(chunk.x,chunk.z,false);}}
    @FunctionalInterface private interface Checked {void run() throws Exception;}
    private static final class Worker {
        final BuildingSawmill mill;final ICitizenData citizen;final AbstractEntityCitizen actor;final JobSawmill job;final BlockPos rack;
        Worker(BuildingSawmill mill){this.mill=mill;citizen=mill.getAllAssignedCitizen().iterator().next();actor=citizen.getEntity().orElseThrow();job=(JobSawmill)citizen.getJob();rack=mill.getID().north(8);}
        IItemHandler stock(ServerLevel level){return ((TileEntityRack)level.getBlockEntity(rack)).getInventory();}
    }
    private static final class Scene {
        final GameTestHelper test;final ServerLevel level;final IColony colony;final FakePlayer owner;final List<ChunkPos> tickets;final BlockPos center;
        final IBuilding hall,warehouse;final BuildingBuilder builder;final int orderId;final Worker first,second;final boolean busy;final long oldDay;final AABB area;
        int stage;long released,independentStarted,passedAt;boolean secondPicked,secondWorked,secondReturned,firstWorked,closed;
        String last="not reviewed";CompoundTag held;ItemStack heldItem;IToken<?> nativeRoot;IRequest<?> nativeParent;Set<IToken<?>> assigned;List<IToken<?>> queue;FoundingMovementAudit audit;
        Scene(GameTestHelper test,IColony colony,FakePlayer owner,List<ChunkPos> tickets,BlockPos center,IBuilding hall,IBuilding warehouse,
            BuildingBuilder builder,int orderId,Worker first,Worker second,boolean busy,long oldDay){
            this.test=test;level=test.getLevel();this.colony=colony;this.owner=owner;this.tickets=tickets;this.center=center;this.hall=hall;this.warehouse=warehouse;
            this.builder=builder;this.orderId=orderId;this.first=first;this.second=second;this.busy=busy;this.oldDay=oldDay;
            area=new AABB(Vec3.atLowerCornerOf(center.offset(-33,-2,-33)),Vec3.atLowerCornerOf(center.offset(34,6,34)));
        }
        void close(){if(closed){return;}closed=true;if(audit!=null){audit.finish();}IColonyManager.getInstance().deleteColonyByWorld(colony.getID(),false,level);level.setDayTime(oldDay);closeObserver(level,owner,tickets);}
    }
}
