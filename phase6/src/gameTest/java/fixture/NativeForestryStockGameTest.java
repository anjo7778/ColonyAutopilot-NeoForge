// Colony Autopilot - GPL-3.0. Declared finite native harvesting, dumping and Courier transport.
package fixture;

import com.backwards.colonyautopilot.ColonySettings;
import com.google.common.reflect.TypeToken;
import com.ldtteam.structurize.storage.StructurePacks;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.buildings.HiringMode;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.requestsystem.StandardFactoryController;
import com.minecolonies.api.colony.requestsystem.request.IRequest;
import com.minecolonies.api.colony.requestsystem.requestable.deliveryman.Pickup;
import com.minecolonies.api.entity.citizen.AbstractEntityCitizen;
import com.minecolonies.core.colony.Colony;
import com.minecolonies.core.colony.buildings.modules.BuildingModules;
import com.minecolonies.core.colony.buildings.modules.CourierAssignmentModule;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingLumberjack;
import com.minecolonies.core.colony.jobs.JobDeliveryman;
import com.minecolonies.core.colony.jobs.JobLumberjack;
import com.minecolonies.core.entity.citizen.EntityCitizen;
import com.minecolonies.core.entity.ai.workers.service.EntityAIWorkDeliveryman;
import com.minecolonies.core.entity.ai.workers.util.Tree;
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
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.IItemHandlerModifiable;

import java.lang.reflect.Method;
import java.io.BufferedWriter;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.zip.GZIPOutputStream;

/**
 * Verification of existing behavior, not a counterfactual or a new gather contract.
 * All inputs and nine four-log oaks are declared before observation. Native replanting
 * is disabled through its ordinary setting for a closed, finite first cycle. The
 * native 32-action dump threshold, job state, task queue and Pickup choice are untouched.
 * Only normal economy reviews and daylight/subscriber maintenance run after setup;
 * no actor repositioning, tree-task injection, inventory grants, extraction or dump calls.
 */
@GameTestHolder(NativeForestryStockGameTest.NAMESPACE)
@PrefixGameTestTemplate(false)
public final class NativeForestryStockGameTest {
    public static final String NAMESPACE = "colonyautopilot_native_forestry_stock";
    private static final String POLICY_RECORD = "colonyautopilot:stock_policy_pickup";
    private static final int LOGS = 36;
    private static final int TARGET = 8;
    private static final int DEADLINE = 12000;

    @GameTest(template="colony", batch="native_forestry_stock", timeoutTicks=12500)
    public static void zeroStoredLogsReachTheWarehouseThroughNativeTreeSelectionHarvestDumpAndPickup(GameTestHelper test) {
        prepare(test);
    }

    private static void prepare(GameTestHelper test) {
        var level = test.getLevel();
        var at = test.absolutePos(new BlockPos(68000, 80, 40));
        var tickets = new ArrayList<ChunkPos>();
        for (int x=(at.getX()-48)>>4; x<=(at.getX()+48)>>4; x++) {
            for (int z=(at.getZ()-48)>>4; z<=(at.getZ()+48)>>4; z++) {
                level.getChunk(x,z); level.setChunkForced(x,z,true); tickets.add(new ChunkPos(x,z));
            }
        }
        if (StructurePacks.getStructurePack("Caledonia")==null || !level.isPositionEntityTicking(at)) {
            test.runAfterDelay(10,()->prepare(test)); return;
        }
        var owner = FakePlayerFactory.get(level,new GameProfile(UUID.randomUUID(),"NativeForestryStock"));
        owner.setPos(Vec3.atBottomCenterOf(at)); owner.setInvulnerable(true); level.addNewPlayer(owner);
        var colony = (Colony)IColonyManager.getInstance().createColony(level,at,owner,"Native finite forestry stock","Caledonia");
        test.assertTrue(colony!=null,"The finite native forestry colony must register");
        var closed = new AtomicBoolean();
        Runnable close = ()->{
            if (!closed.compareAndSet(false,true)) { return; }
            try { IColonyManager.getInstance().deleteColonyByWorld(colony.getID(),false,level); }
            finally { owner.discard(); tickets.forEach(chunk->level.setChunkForced(chunk.x,chunk.z,false)); }
        };
        test.testInfo.addListener(new GameTestListener(){
            @Override public void testStructureLoaded(GameTestInfo info) {}
            @Override public void testPassed(GameTestInfo info,GameTestRunner runner) { close.run(); }
            @Override public void testFailed(GameTestInfo info,GameTestRunner runner) { close.run(); }
            @Override public void testAddedForRerun(GameTestInfo before,GameTestInfo after,GameTestRunner runner) { close.run(); }
        });
        try {
            NativeCoordinatedSiteGameTests.prepareGround(test,colony,at);
            for (var pos:BlockPos.betweenClosed(at.offset(-30,0,-30),at.offset(30,8,30))) {
                level.setBlockAndUpdate(pos,Blocks.AIR.defaultBlockState());
            }
            level.setDayTime(6000); level.setWeatherParameters(20000,0,false,false);
            for (var entry:Map.ofEntries(Map.entry("growth.enabled","false"),Map.entry("autoupgrade.enabled","false"),
                Map.entry("providence.enabled","false"),Map.entry("research.autoResearch","false"),
                Map.entry("production.enabled","true"),Map.entry("workshops.warehouseStock","false"),
                Map.entry("workshops.teachRecipes","false"),Map.entry("strategy.enabled","true"),
                Map.entry("strategy.mode","auto"),Map.entry("strategy.allowSpending","true")).entrySet()) {
                setting(test,colony,entry.getKey(),entry.getValue());
            }
            var hall = NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutTownHall,at,"fundamentals/townhall",1);
            var arrival=colony.getSettings().getSetting(com.minecolonies.core.colony.buildings.workerbuildings.BuildingTownHall.MOVE_IN);
            if (arrival.getValue()) { arrival.trigger(); }
            var forester=(BuildingLumberjack)NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutLumberjack,at.west(16),"fundamentals/lumberjack",1);
            var warehouse=NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutWareHouse,at.east(16),"craftsmanship/storage/warehouse",1);
            var courierHut=NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutDeliveryman,at.south(16),"craftsmanship/storage/deliveryman",1);
            NativeStrategicGovernorGameTests.staff(test,colony,forester,forester.getModule(BuildingModules.FORESTER_WORK),forester.getID().south(2));
            NativeStrategicGovernorGameTests.staff(test,colony,courierHut,courierHut.getModule(BuildingModules.COURIER_WORK),courierHut.getID().north(2));
            var cutter=forester.getAllAssignedCitizen().iterator().next();
            var courier=courierHut.getAllAssignedCitizen().iterator().next();
            var links=warehouse.getModule(CourierAssignmentModule.class); links.setHiringMode(HiringMode.AUTO);
            test.assertTrue(links.assignCitizen(courier),"The original native Courier must belong to the receiving Warehouse");
            for (var person:colony.getCitizenManager().getCitizens()) {
                clear(person.getInventory()); person.setSaturation(20);
                var entity=person.getEntity().orElseThrow(); entity.setNoAi(false); entity.setPersistenceRequired();
            }
            var rackPos=warehouse.getID().north(2); level.setBlockAndUpdate(rackPos,ModBlocks.blockRack.defaultBlockState());
            warehouse.registerBlockPosition(level.getBlockState(rackPos),rackPos,level);
            for (var pos:containers(colony)) { clear(((TileEntityRack)level.getBlockEntity(pos)).getInventory()); }
            cutter.getInventory().setStackInSlot(0,new ItemStack(Items.STONE_AXE));
            cutter.getInventory().setStackInSlot(1,new ItemStack(Items.STONE_HOE));
            cutter.getInventory().setStackInSlot(2,new ItemStack(Items.BREAD,16));
            courier.getInventory().setStackInSlot(0,new ItemStack(Items.BREAD,16));
            test.assertTrue(colony.getResearchManager().getResearchEffects().getEffectStrength(
                com.minecolonies.api.research.util.ResearchConstants.TOOL_DURABILITY)==0
                && !cutter.getInventory().getStackInSlot(0).isEnchanted(),
                "The declared ordinary axe must have no research or enchantment damage waiver");
            forester.setRestrictedArea(at.offset(-28,0,-28),at.offset(-8,8,-8));
            if (forester.shouldReplant()) { forester.getSetting(BuildingLumberjack.REPLANT).trigger(); }
            test.assertTrue(forester.shouldRestrict() && !forester.shouldReplant(),"Use the ordinary restricted grove and explicitly finite no-replant setting");
            test.assertTrue(!forester.shouldDefoliate(),"Use the native default without deliberate canopy clearing in this exact log/tool accounting case");
            var roots=new LinkedHashSet<BlockPos>(); var logs=new LinkedHashSet<BlockPos>();
            for (int x:new int[]{-24,-18,-12}) {
                for (int z:new int[]{-24,-18,-12}) {
                    var root=at.offset(x,0,z); roots.add(root);
                    level.setBlockAndUpdate(root.below(),Blocks.DIRT.defaultBlockState());
                    for (int y=0;y<4;y++) { var pos=root.above(y); level.setBlockAndUpdate(pos,Blocks.OAK_LOG.defaultBlockState()); logs.add(pos); }
                    for (var leaf:BlockPos.betweenClosed(root.offset(-1,4,-1),root.offset(1,4,1))) {
                        level.setBlockAndUpdate(leaf,Blocks.OAK_LEAVES.defaultBlockState().setValue(LeavesBlock.DISTANCE,1).setValue(LeavesBlock.PERSISTENT,false));
                    }
                    // A read-only native recognizer validates real terrain. This Tree is never assigned to the job.
                    var tree=new Tree(level,root,null);
                    test.assertTrue(tree.isTree() && !tree.getSapling().isEmpty(),"MineColonies must recognize each declared oak as a real tree");
                }
            }
            test.assertTrue(logs.size()==LOGS && ((JobLumberjack)cutter.getJob()).getTree()==null
                && ((JobLumberjack)cutter.getJob()).getTaskQueue().isEmpty(),"Native tree selection must start with no assigned tree or injected crafting task");
            var command=new com.mojang.brigadier.CommandDispatcher<net.minecraft.commands.CommandSourceStack>();
            @SuppressWarnings("unchecked") var stock=(com.mojang.brigadier.builder.LiteralArgumentBuilder<net.minecraft.commands.CommandSourceStack>)method("StockPolicyCommands","register").invoke(null);
            command.register(net.minecraft.commands.Commands.literal("colonyautopilot").then(stock));
            test.assertTrue(command.execute("colonyautopilot stock set native_oak_buffer minecraft:oak_log 4 8 40",level.getServer().createCommandSourceStack()
                .withLevel(level).withPosition(Vec3.atCenterOf(at)).withPermission(4))==1,"Register only the real finite raw-log policy");
            var economyField=Class.forName("com.backwards.colonyautopilot.HutRecipeProcurement").getDeclaredField("economy"); economyField.setAccessible(true);
            var scene=new Scene(test,level,colony,owner,at,hall,forester,warehouse,courierHut,cutter,courier,roots,logs,economyField.get(null),close,closed);
            scene.previous=snapshot(scene);
            test.assertTrue(scene.previous.physical()==0 && scene.previous.cuts()==0 && scene.previous.axeWear()==0 && scene.previous.hoeWear()==0,
                "All actual citizen, source, Warehouse and loose-drop inventories must start with zero logs and two undamaged real tools");
            evaluate(scene);
            test.assertTrue(pickups(forester).isEmpty() && policy(scene).isEmpty() && ready(scene)==0,
                "A standing tree cannot create a source Pickup, policy extraction budget or ready Warehouse credit");
            scene.movement=new BufferedWriter(new OutputStreamWriter(new GZIPOutputStream(Files.newOutputStream(
                Path.of("native-forestry-stock-movement.tsv.gz"))),StandardCharsets.UTF_8));
            scene.movement.write("tick\tcitizen\tentity\tx\ty\tz\tdx\tdy\tdz\tprevious_vy\tlogs\n");
            scene.frames.add(frame(scene,"zero-stock-before-native-work")); writeEvidence(scene,"running");
            observe(scene,0);
        } catch (Throwable failure) { close.run(); throw problem(failure); }
    }

    private static void observe(Scene s,int elapsed) {
        if (s.closed.get()) { return; }
        try {
            s.elapsed=elapsed; s.colony.getPackageManager().getCloseSubscribers().add(s.owner);
            if (elapsed%20==0) { s.level.setDayTime(6000); }
            identity(s);
            observeMovement(s);
            var tree=s.cutterJob.getTree();
            if (tree!=null) {
                s.test.assertTrue(s.roots.contains(tree.getLocation()),"The untouched native job may only select a tree in the declared finite grove: "+tree.getLocation());
                s.selectedRoots.add(tree.getLocation());
            }
            observePickups(s);
            var now=snapshot(s);
            s.test.assertTrue(now.cuts()>=s.previous.cuts() && now.cuts()<=LOGS && now.physical()==now.cuts(),
                "Each real removed oak block must equal one conserved physical log, never projected output: "+now);
            s.test.assertTrue(now.axeWear()==now.cuts(),"The sole real axe must pay for every native oak cut: "+now);
            if (now.cuts()>s.previous.cuts()) {
                s.test.assertTrue(!s.selectedRoots.isEmpty(),"A real native tree choice must precede the first paid harvest");
                s.cutEvents.add(Map.of("tick",s.level.getGameTime(),"cuts",now.cuts(),"axeWear",now.axeWear(),"foresterLogs",now.forester(),
                    "position",position(s.cutterEntity),"jobState",String.valueOf(s.cutterJob.getWorkerAI().getState())));
            }
            if (now.source()>s.previous.source()) {
                s.test.assertTrue(now.forester()<s.previous.forester(),"Native source storage must rise through the original Forester's actual inventory dump");
                s.sawDump=true; s.dumped+=now.source()-s.previous.source();
            }
            if (!s.sawDump) {
                s.test.assertTrue(policy(s).isEmpty(),"Standing trees and the Forester's private harvest cannot fund a source export budget before its real dump");
            }
            var task=s.courierJob.getCurrentTask();
            if (task!=null && task.getRequest() instanceof Pickup) {
                var seen=s.pickups.get(id(task));
                if (seen!=null) { seen.nativeCourierOwned=true; }
            }
            if (now.courier()>s.previous.courier()) {
                s.test.assertTrue(task!=null && task.getRequest() instanceof Pickup && s.pickups.containsKey(id(task)),
                    "Every new carried log must belong to the original source-owned native Pickup on the original Courier");
                var seen=s.pickups.get(id(task)); int amount=now.courier()-s.previous.courier();
                seen.extracted+=amount; seen.nativeCourierOwned=true;
                s.test.assertTrue(seen.lastNativeSurplus>=amount,"The observed native keep/reservation allowance must cover the actual extraction");
                if (seen.policyOwned) {
                    s.test.assertTrue(seen.extracted<=seen.limit,"Only a policy-owned token is capped by its saved finite export allowance");
                }
                if (now.warehouse()==0) { s.test.assertTrue(ready(s)==0,"Courier cargo must remain unconfirmed transport, never ready Warehouse arrival"); }
            }
            if (now.warehouse()>s.previous.warehouse()) {
                s.test.assertTrue(now.courier()<s.previous.courier() && s.pickups.values().stream().anyMatch(value->value.extracted>0 && value.nativeCourierOwned),
                    "The Warehouse may gain real logs only through the observed original native Courier's physical cargo dump");
                s.arrived+=now.warehouse()-s.previous.warehouse();
            }
            if (elapsed%200==0) { evaluate(s); observePickups(s); }
            // Keep the pre-next-native-tick allowance; the observation at the top
            // of the next review must not replace it with post-extraction stock.
            for (var seen:s.pickups.values()) {
                if (!seen.closed) {
                    seen.lastNativeSurplus=EntityAIWorkDeliveryman.workerRequiresItem(s.forester,
                        new ItemStack(Items.OAK_LOG,countBuilding(s,s.forester,Items.OAK_LOG)),new ArrayList<>());
                }
            }
            if (!now.equals(s.previous) || elapsed%400==0) {
                s.frames.add(frame(s,"observed"));
                LogUtils.getLogger().info("[NATIVE FORESTRY STOCK] elapsed={} physical={} selected={} cutState={} actions={} courierState={} pickup={} policy={}",
                    elapsed,now,s.selectedRoots.size(),state(s.cutterJob),s.cutterJob.getActionsDone(),state(s.courierJob),task,policy(s));
            }
            s.previous=now;
            if (now.warehouse()>=TARGET && now.courier()==0 && s.sawDump && s.pickups.values().stream().anyMatch(value->value.extracted>0 && value.closed)) {
                s.test.assertTrue(s.arrived==now.warehouse() && s.arrived<=now.cuts() && s.cutterWalk>4 && s.courierWalk>16 && ready(s)>=TARGET,
                    "Only genuine paid harvest, original-worker travel and Warehouse insertion may satisfy the finite policy target");
                s.movement.close(); writeEvidence(s,"PASS");
                LogUtils.getLogger().info("[NATIVE FORESTRY STOCK] PASS declaredLogs={} cut={} wear={} actualWarehouse={} source={} forester={} courier={} selected={} pickups={} cutterWalk={} courierWalk={} replant=false noInjectedTreeOrOutput=true",
                    LOGS,now.cuts(),now.axeWear(),now.warehouse(),now.source(),now.forester(),now.courier(),s.selectedRoots.size(),s.pickups.size(),s.cutterWalk,s.courierWalk);
                s.close.run(); s.test.succeed(); return;
            }
            s.test.assertTrue(elapsed<DEADLINE,"Existing native forestry did not complete the finite stock chain; first live barrier: "+barrier(s,now));
            s.test.runAfterDelay(1,()->observe(s,elapsed+1));
        } catch (Throwable failure) {
            try { s.movement.close(); } catch (Throwable traceFailure) { failure.addSuppressed(traceFailure); }
            try { writeEvidence(s,"FAIL: "+failure.getMessage()); } catch (Throwable evidenceFailure) { failure.addSuppressed(evidenceFailure); }
            s.close.run(); throw problem(failure);
        }
    }

    /** Pure observation: retain even the native stuck handler, fail any unexplained jump or tick gap. */
    private static void observeMovement(Scene s) throws Exception {
        long now=s.level.getGameTime();
        s.test.assertTrue(s.elapsed==0 ? now==s.lastMovementTick : now==s.lastMovementTick+1,
            "Both original workers require continuous native per-tick movement observations");
        var cutterDelta=s.cutterEntity.position().subtract(s.lastCutter);
        var courierDelta=s.courierEntity.position().subtract(s.lastCourier);
        s.movement.write(movementRow(now,s.cutterEntity,cutterDelta,s.previousCutterVelocity));
        s.movement.write(movementRow(now,s.courierEntity,courierDelta,s.previousCourierVelocity));
        s.test.assertTrue(FoundingMovementAudit.ordinaryStep(cutterDelta,s.previousCutterVelocity)
            && FoundingMovementAudit.ordinaryStep(courierDelta,s.previousCourierVelocity),
            "An unexplained native movement jump cannot count as harvest or delivery travel: cutter="+cutterDelta+", courier="+courierDelta);
        s.cutterWalk+=cutterDelta.length(); s.courierWalk+=courierDelta.length();
        s.maximumCutterStep=Math.max(s.maximumCutterStep,cutterDelta.length()); s.maximumCourierStep=Math.max(s.maximumCourierStep,courierDelta.length());
        s.lastCutter=s.cutterEntity.position(); s.lastCourier=s.courierEntity.position();
        s.previousCutterVelocity=s.cutterEntity.getDeltaMovement().y; s.previousCourierVelocity=s.courierEntity.getDeltaMovement().y;
        s.lastMovementTick=now; s.movementObservations+=2;
        if (s.elapsed%200==0) { s.movement.flush(); }
    }
    private static String movementRow(long tick,AbstractEntityCitizen actor,Vec3 delta,double previousVelocity) {
        return tick+"\t"+actor.getCitizenData().getId()+"\t"+actor.getUUID()+"\t"+actor.getX()+"\t"+actor.getY()+"\t"+actor.getZ()
            +"\t"+delta.x+"\t"+delta.y+"\t"+delta.z+"\t"+previousVelocity+"\t"+count(actor.getCitizenData().getInventory(),Items.OAK_LOG)+"\n";
    }

    private static void observePickups(Scene s) {
        var live=pickups(s.forester); var data=policy(s);
        for (var request:live) {
            String token=id(request); boolean owned=token.equals(data.getString("request"));
            s.test.assertTrue(!request.hasParent() && request.getRequester().getId().equals(s.forester.getRequester().getId())
                && request.getRequester().getLocation().equals(s.forester.getLocation()),"Observed Pickup must retain its real source requester and root ownership");
            var seen=s.pickups.get(token);
            if (seen==null) {
                var pickup=(Pickup)request.getRequest();
                int actual=countBuilding(s,s.forester,Items.OAK_LOG);
                if (owned) {
                    s.test.assertTrue(actual>0 && data.getInt("limit")>0 && data.getInt("limit")<=Math.min(TARGET,actual)
                        && data.getInt("remaining")==data.getInt("limit"),"A policy Pickup must originate from actual dumped stock with a bounded unspent limit");
                }
                seen=new PickupSeen(request,owned,owned?data.getInt("limit"):0,s.level.getGameTime(),pickup.getQuantity(),pickup.getPriority(),pickup.getDay(),
                    StandardFactoryController.getInstance().serializeTag(s.level.registryAccess(),request).toString());
                s.pickups.put(token,seen);
            } else {
                s.test.assertTrue(seen.request==request && seen.policyOwned==owned,"Autopilot must neither replace the live native root nor adopt an unrelated generic Pickup");
            }
            seen.lastState=request.getState().toString();
        }
        var current=live.stream().map(NativeForestryStockGameTest::id).collect(java.util.stream.Collectors.toSet());
        for (var entry:s.pickups.entrySet()) {
            if (!current.contains(entry.getKey())) { entry.getValue().closed=true; entry.getValue().lastState=entry.getValue().request.getState().toString(); }
        }
    }

    private static void identity(Scene s) {
        s.test.assertTrue(s.colony.getCitizenManager().getCitizens().size()==2 && s.cutter.getEntity().orElse(null)==s.cutterEntity
            && s.courier.getEntity().orElse(null)==s.courierEntity && s.cutterEntity.isAlive() && s.courierEntity.isAlive()
            && s.cutter.getJob()==s.cutterJob && s.courier.getJob()==s.courierJob
            && s.cutter.getWorkBuilding()==s.forester && s.courier.getWorkBuilding()==s.courierHut
            && s.cutterJob.getTaskQueue().isEmpty(),"Original native citizens, jobs and workplaces must persist without injected tree/craft tasks");
    }
    private static Snapshot snapshot(Scene s) {
        int cuts=LOGS-(int)s.logs.stream().filter(pos->s.level.getBlockState(pos).is(Blocks.OAK_LOG)).count();
        int forester=count(s.cutter.getInventory(),Items.OAK_LOG),courier=count(s.courier.getInventory(),Items.OAK_LOG);
        int source=countBuilding(s,s.forester,Items.OAK_LOG),warehouse=countBuilding(s,s.warehouse,Items.OAK_LOG);
        int stored=containers(s.colony).stream().map(s.level::getBlockEntity).map(TileEntityRack.class::cast).mapToInt(rack->count(rack.getInventory(),Items.OAK_LOG)).sum();
        int dropped=s.level.getEntitiesOfClass(ItemEntity.class,AABB.encapsulatingFullBlocks(s.at.offset(-48,-4,-48),s.at.offset(49,12,49)),item->item.isAlive() && item.getItem().is(Items.OAK_LOG))
            .stream().mapToInt(item->item.getItem().getCount()).sum();
        return new Snapshot(cuts,damage(s,Items.STONE_AXE),damage(s,Items.STONE_HOE),forester,source,courier,warehouse,stored-source-warehouse,dropped);
    }
    private record Snapshot(int cuts,int axeWear,int hoeWear,int forester,int source,int courier,int warehouse,int otherStored,int looseDrops) {
        int physical() { return forester+source+courier+warehouse+otherStored+looseDrops; }
    }
    private static Map<String,Object> frame(Scene s,String stage) {
        var frame=new LinkedHashMap<String,Object>(); frame.put("stage",stage); frame.put("elapsed",s.elapsed); frame.put("gameTime",s.level.getGameTime());
        frame.put("physical",snapshot(s)); frame.put("cutterPosition",position(s.cutterEntity)); frame.put("courierPosition",position(s.courierEntity));
        frame.put("cutterState",state(s.cutterJob)); frame.put("courierState",state(s.courierJob)); frame.put("actions",s.cutterJob.getActionsDone());
        frame.put("cutterCitizenState",String.valueOf(((EntityCitizen)s.cutterEntity).getCitizenAI().getState()));
        frame.put("courierCitizenState",String.valueOf(((EntityCitizen)s.courierEntity).getCitizenAI().getState()));
        frame.put("selectedTree",s.cutterJob.getTree()==null?null:s.cutterJob.getTree().getLocation().toShortString());
        frame.put("sourcePolicyRecord",policy(s).toString()); return frame;
    }
    private static String barrier(Scene s,Snapshot now) {
        return "counts="+now+", selected="+s.selectedRoots+", cutterState="+state(s.cutterJob)+", actions="+s.cutterJob.getActionsDone()
            +", courierState="+state(s.courierJob)+", cutter="+s.cutterEntity.position()+", courier="+s.courierEntity.position()
            +", nativePickups="+pickups(s.forester)+", policy="+policy(s);
    }
    private static void writeEvidence(Scene s,String result) throws Exception {
        var report=new LinkedHashMap<String,Object>(); report.put("result",result); report.put("scope","Finite first-cycle existing-native-behavior probe; no new production or gather contract");
        report.put("declaredLogBlocks",LOGS); report.put("declaredTrees",9); report.put("nativeDumpActionThreshold",32); report.put("replant",false);
        report.put("policy",Map.of("minimum",4,"target",8,"maximum",40)); report.put("policyCapsGenericNativeWork",false);
        report.put("cutterId",s.cutter.getId()); report.put("cutterEntity",s.cutterEntity.getUUID().toString());
        report.put("courierId",s.courier.getId()); report.put("courierEntity",s.courierEntity.getUUID().toString());
        report.put("cutterWalk",s.cutterWalk); report.put("courierWalk",s.courierWalk); report.put("maximumCutterStep",s.maximumCutterStep); report.put("maximumCourierStep",s.maximumCourierStep);
        report.put("movementObservations",s.movementObservations); report.put("movementGate","Continuous original-entity samples; FoundingMovementAudit.ordinaryStep; no native handler/pose/velocity changes");
        report.put("actualDumpedLogs",s.dumped); report.put("actualWarehouseArrival",s.arrived); report.put("final",frame(s,"final"));
        var requests=new ArrayList<Map<String,Object>>();
        for (var entry:s.pickups.entrySet()) {
            var value=entry.getValue(); var row=new LinkedHashMap<String,Object>(); row.put("token",entry.getKey());
            row.put("owner",value.policyOwned?"Autopilot finite policy":"generic native Pickup"); row.put("policyLimit",value.limit);
            row.put("createdTick",value.createdTick); row.put("nativeQuantity",value.quantity); row.put("priority",value.priority); row.put("day",value.day);
            row.put("actualExtractedLogs",value.extracted); row.put("nativeCourierOwned",value.nativeCourierOwned); row.put("closed",value.closed);
            row.put("lastState",value.lastState); row.put("initialNativeRequest",value.initialNativeRequest); requests.add(row);
        }
        report.put("pickups",requests); report.put("cutEvents",s.cutEvents); report.put("frames",s.frames);
        Files.writeString(Path.of("native-forestry-stock-findings.json"),new com.google.gson.GsonBuilder().setPrettyPrinting().create().toJson(report)+"\n");
    }
    private static List<IRequest<?>> pickups(IBuilding source) { return source.getOpenRequestsByRequestableType().getOrDefault(TypeToken.of(Pickup.class),List.of()).stream()
        .map(source.getColony().getRequestManager()::getRequestForToken).filter(java.util.Objects::nonNull).toList(); }
    private static String id(IRequest<?> request) { return request.getId().getIdentifier().toString(); }
    private static CompoundTag policy(Scene s) { return ((TileEntityRack)s.level.getBlockEntity(s.forester.getID())).getPersistentData().getCompound(POLICY_RECORD); }
    private static void evaluate(Scene s) throws Exception { method("ColonyEconomy","evaluate",IColony.class).invoke(s.economy,s.colony); }
    private static int ready(Scene s) throws Exception { return (int)method("ColonyEconomy","readyPolicyStock",IColony.class,ItemStack.class).invoke(s.economy,s.colony,new ItemStack(Items.OAK_LOG)); }
    private static String state(JobLumberjack job) { return job.getWorkerAI()==null?"uninitialized":String.valueOf(job.getWorkerAI().getState()); }
    private static String state(JobDeliveryman job) { return job.getWorkerAI()==null?"uninitialized":String.valueOf(job.getWorkerAI().getState()); }
    private static List<Double> position(AbstractEntityCitizen actor) { return List.of(actor.getX(),actor.getY(),actor.getZ()); }
    private static Set<BlockPos> containers(IColony colony) {
        var positions=new LinkedHashSet<BlockPos>();
        for (var building:colony.getServerBuildingManager().getBuildings().values()) {
            positions.add(building.getID()); positions.addAll(building.getContainers());
        }
        positions.removeIf(pos->!(colony.getWorld().getBlockEntity(pos) instanceof TileEntityRack)); return positions;
    }
    private static int countBuilding(Scene s,IBuilding building,Item item) {
        var positions=new LinkedHashSet<BlockPos>(building.getContainers()); positions.add(building.getID());
        return positions.stream().map(s.level::getBlockEntity).filter(TileEntityRack.class::isInstance).map(TileEntityRack.class::cast)
            .mapToInt(rack->count(rack.getInventory(),item)).sum();
    }
    private static int damage(Scene s,Item tool) {
        var bags=new ArrayList<IItemHandler>(); s.colony.getCitizenManager().getCitizens().forEach(person->bags.add(person.getInventory()));
        containers(s.colony).forEach(pos->bags.add(((TileEntityRack)s.level.getBlockEntity(pos)).getInventory()));
        int count=0,damage=0;
        for (var bag:bags) { for (int slot=0;slot<bag.getSlots();slot++) { var stack=bag.getStackInSlot(slot); if (stack.is(tool)) { count+=stack.getCount(); damage+=stack.getDamageValue(); } } }
        s.test.assertTrue(count==1,"The one declared real tool must remain conserved: "+tool+" count="+count); return damage;
    }
    private static int count(IItemHandler bag,Item item) { int result=0; for (int slot=0;slot<bag.getSlots();slot++) { var stack=bag.getStackInSlot(slot); if (stack.is(item)) { result+=stack.getCount(); } } return result; }
    private static void clear(IItemHandlerModifiable bag) { for (int slot=0;slot<bag.getSlots();slot++) { bag.setStackInSlot(slot,ItemStack.EMPTY); } }
    private static Method method(String owner,String name,Class<?>...types) throws Exception { var method=Class.forName("com.backwards.colonyautopilot."+owner).getDeclaredMethod(name,types); method.setAccessible(true); return method; }
    private static void setting(GameTestHelper test,IColony colony,String key,String value) { test.assertTrue(ColonySettings.set(colony,ColonySettings.key(key),value,"GameTest",false)==null,"Invalid fixture setting "+key); }
    private static RuntimeException problem(Throwable failure) { while (failure instanceof java.lang.reflect.InvocationTargetException && failure.getCause()!=null) { failure=failure.getCause(); } LogUtils.getLogger().error("Native forestry stock probe failed",failure); return failure instanceof RuntimeException runtime?runtime:new IllegalStateException(failure); }

    private static final class PickupSeen {
        final IRequest<?> request; final boolean policyOwned; final int limit; final long createdTick; final int quantity,priority,day; final String initialNativeRequest;
        boolean nativeCourierOwned,closed; int extracted,lastNativeSurplus; String lastState;
        PickupSeen(IRequest<?> request,boolean owned,int limit,long tick,int quantity,int priority,int day,String serialized) {
            this.request=request; this.policyOwned=owned; this.limit=limit; this.createdTick=tick; this.quantity=quantity; this.priority=priority; this.day=day; this.initialNativeRequest=serialized;
        }
    }
    private static final class Scene {
        final GameTestHelper test; final ServerLevel level; final Colony colony; final FakePlayer owner; final BlockPos at;
        final IBuilding hall,warehouse,courierHut; final BuildingLumberjack forester; final ICitizenData cutter,courier;
        final AbstractEntityCitizen cutterEntity,courierEntity; final JobLumberjack cutterJob; final JobDeliveryman courierJob;
        final Set<BlockPos> roots,logs; final Set<BlockPos> selectedRoots=new LinkedHashSet<>(); final Object economy;
        final Runnable close; final AtomicBoolean closed; final Map<String,PickupSeen> pickups=new LinkedHashMap<>();
        final List<Map<String,Object>> frames=new ArrayList<>(),cutEvents=new ArrayList<>();
        Snapshot previous; Vec3 lastCutter,lastCourier; int elapsed,dumped,arrived; boolean sawDump;
        double cutterWalk,courierWalk,maximumCutterStep,maximumCourierStep;
        double previousCutterVelocity,previousCourierVelocity; long lastMovementTick,movementObservations; BufferedWriter movement;
        Scene(GameTestHelper test,ServerLevel level,Colony colony,FakePlayer owner,BlockPos at,IBuilding hall,BuildingLumberjack forester,IBuilding warehouse,IBuilding courierHut,
            ICitizenData cutter,ICitizenData courier,Set<BlockPos> roots,Set<BlockPos> logs,Object economy,Runnable close,AtomicBoolean closed) {
            this.test=test; this.level=level; this.colony=colony; this.owner=owner; this.at=at; this.hall=hall; this.forester=forester; this.warehouse=warehouse; this.courierHut=courierHut;
            this.cutter=cutter; this.courier=courier; this.cutterEntity=cutter.getEntity().orElseThrow(); this.courierEntity=courier.getEntity().orElseThrow();
            this.cutterJob=(JobLumberjack)cutter.getJob(); this.courierJob=(JobDeliveryman)courier.getJob(); this.roots=Set.copyOf(roots); this.logs=Set.copyOf(logs);
            this.economy=economy; this.close=close; this.closed=closed; this.lastCutter=cutterEntity.position(); this.lastCourier=courierEntity.position();
            this.previousCutterVelocity=cutterEntity.getDeltaMovement().y; this.previousCourierVelocity=courierEntity.getDeltaMovement().y; this.lastMovementTick=level.getGameTime();
        }
    }
}
