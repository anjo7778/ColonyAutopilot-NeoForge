// GPL-3.0. A normal server restart interrupts a real paid return trip.
package fixture;

import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.requestsystem.StandardFactoryController;
import com.minecolonies.api.colony.requestsystem.request.RequestState;
import com.minecolonies.api.colony.requestsystem.token.IToken;
import com.minecolonies.api.entity.citizen.AbstractEntityCitizen;
import com.minecolonies.core.colony.Colony;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingBuilder;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingLumberjack;
import com.minecolonies.core.colony.jobs.JobBuilder;
import com.minecolonies.core.colony.jobs.JobLumberjack;
import com.minecolonies.core.tileentities.TileEntityRack;
import com.mojang.authlib.GameProfile;
import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.UUID;

@GameTestHolder(ForesterReturnRestartGameTest.NAMESPACE)
@PrefixGameTestTemplate(false)
@EventBusSubscriber(modid="colonyautopilot_gametest")
public final class ForesterReturnRestartGameTest {
    public static final String NAMESPACE="colonyautopilot_forester_return_restart";
    public static final UUID OWNER=UUID.fromString("805f57c0-064c-4f2a-826c-1161370918bf");
    private static final UUID BOOT=UUID.randomUUID();
    private static final Path CHECKPOINT=Path.of("forester-return-checkpoint.nbt");
    private static final Path SAVED_CLOCK=Path.of("forester-return-level.dat");
    private static boolean holdCitizens=Files.exists(CHECKPOINT);
    private static long heldCitizenTicks,restoredTime=-1;
    private static final CompoundTag boundarySaved=readBoundary();
    private static Vec3 boundaryFirst,boundaryLast;
    private static double boundaryWalk,boundaryMax;
    private static long boundaryObservedTicks,builderHeldTicks;

    private static CompoundTag readBoundary(){
        try{return Files.exists(CHECKPOINT)?NbtIo.readCompressed(CHECKPOINT,NbtAccounter.create(32L*1024*1024)):new CompoundTag();}
        catch(Exception failure){throw new IllegalStateException(failure);}
    }

    @SubscribeEvent(priority=EventPriority.HIGHEST)
    public static void freezeBoundary(EntityTickEvent.Pre event){
        if(holdCitizens && NAMESPACE.equals(System.getProperty("neoforge.enabledGameTestNamespaces"))
            && event.getEntity() instanceof AbstractEntityCitizen citizen){
            if(boundarySaved.hasUUID("builderEntity") && citizen.getUUID().equals(boundarySaved.getUUID("builderEntity"))){
                if(boundaryFirst==null){boundaryFirst=citizen.position();boundaryLast=boundaryFirst;}
                if(citizen.getCitizenData()!=null){builderHeldTicks++;}
            }
            // Native citizens ignore vanilla NoAI. Hold registered citizen ticks
            // only at this test's actual save/load comparison boundary.
            if(citizen.getCitizenData()!=null){heldCitizenTicks++;event.setCanceled(true);}
        }
    }

    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void observeInitialRegistration(EntityTickEvent.Post event){
        if(holdCitizens && NAMESPACE.equals(System.getProperty("neoforge.enabledGameTestNamespaces"))
            && boundarySaved.hasUUID("builderEntity") && event.getEntity().getUUID().equals(boundarySaved.getUUID("builderEntity"))){
            // Registration must run before the native citizen can be held.
            // Observe that ordinary initial physics instead of changing the
            // saved velocity or resetting the actor's position for the test.
            var now=event.getEntity().position();double step=boundaryLast.distanceTo(now);
            boundaryWalk+=step;boundaryMax=Math.max(boundaryMax,step);boundaryLast=now;boundaryObservedTicks++;
        }
    }

    @SubscribeEvent
    public static void restoreClock(ServerStartedEvent event)throws Exception{
        if(!NAMESPACE.equals(System.getProperty("neoforge.enabledGameTestNamespaces")) || !Files.exists(CHECKPOINT)){return;}
        var data=NbtIo.readCompressed(SAVED_CLOCK,NbtAccounter.create(32L*1024*1024)).getCompound("Data");
        if(!data.contains("Time") || !data.contains("DayTime")){throw new IllegalStateException("Missing actual first-process clock");}
        restoredTime=data.getLong("Time");
        var world=event.getServer().getWorldData().overworldData();world.setGameTime(restoredTime);world.setDayTime(data.getLong("DayTime"));
        LogUtils.getLogger().info("[FORESTER RETURN RESTART] restored native saved clock {} JVM {}",restoredTime,BOOT);
    }

    @GameTest(template="colony",timeoutTicks=12000)
    public static void paidReturnCargoAndItsOriginalNativeGraphSurviveAFullProcessRestart(GameTestHelper test)throws Exception{
        if(!Files.exists(CHECKPOINT)){ForesterOutputDeliveryGameTest.prepareReturnRestart(test);return;}
        var saved=NbtIo.readCompressed(CHECKPOINT,NbtAccounter.create(32L*1024*1024));
        test.assertTrue(!saved.getUUID("boot").equals(BOOT),"This must be a different JVM loading the same normally saved world");
        test.assertTrue(restoredTime>=saved.getLong("time") && test.getLevel().getGameTime()>=restoredTime,"Keep original native clock and request age");
        var level=test.getLevel();
        var colony=IColonyManager.getInstance().getAllColonies().stream().filter(c->c.getWorld()==level && c.getID()==saved.getInt("colony")).findFirst().orElseThrow();
        test.assertTrue(colony.getPermissions().getOwner().equals(OWNER),"Native permission loading must retain the original owner");
        var center=BlockPos.of(saved.getLong("source"));
        for(int x=(center.getX()-48)>>4;x<=(center.getX()+48)>>4;x++){
            for(int z=(center.getZ()-48)>>4;z<=(center.getZ()+48)>>4;z++){level.setChunkForced(x,z,true);}
        }
        var owner=FakePlayerFactory.get(level,new GameProfile(OWNER,"ForesterReceipt"));
        owner.setInvulnerable(true);owner.setPos(Vec3.atBottomCenterOf(center.north(3)));level.addNewPlayer(owner);
        awaitNativeLoad(test,colony,owner,saved,0);
    }

    static void checkpoint(ForesterOutputDeliveryGameTest.Scene s,ForesterOutputDeliveryGameTest.Journey journey,FoundingMovementAudit audit)throws Exception{
        var actor=s.helper();var parcel=actor.getPersistentData().getCompound("colonyautopilot:first_builder_parcel");
        s.test().assertTrue(journey.walked>4 && !journey.restored && parcel.getString("nativeReturn").equals(journey.delivery.getIdentifier().toString())
            && !parcel.contains("nativeDelivery") && count(s.stock())==0 && count(s.destination())==0 && bag(s.builderWorker())==5,
            "Interrupt the actual first return leg with all five paid items still carried and both original endpoints empty");
        var manager=s.colony().getRequestManager();
        s.test().assertTrue(manager.getRequestForToken(s.root()).getState()==RequestState.IN_PROGRESS
            && manager.getRequestForToken(journey.parent).getState()==RequestState.FOLLOWUP_IN_PROGRESS
            && manager.getRequestForToken(journey.delivery).getState()==RequestState.IN_PROGRESS,"No request may be acknowledged at the interrupted return boundary");
        holdCitizens=true;
        var saved=new CompoundTag();saved.putUUID("boot",BOOT);saved.putLong("jvmStart",java.lang.management.ManagementFactory.getRuntimeMXBean().getStartTime());
        saved.putLong("time",s.level().getGameTime());saved.putInt("colony",s.colony().getID());
        saved.putLong("source",s.forester().getID().asLong());saved.putLong("destination",s.builder().getID().asLong());saved.putLong("hall",s.hall().getID().asLong());
        saved.putInt("builder",s.builderWorker().getId());saved.putInt("forester",s.crafter().getId());
        saved.putUUID("builderEntity",actor.getUUID());saved.putUUID("foresterEntity",s.crafter().getEntity().orElseThrow().getUUID());
        saved.putDouble("x",actor.getX());saved.putDouble("y",actor.getY());saved.putDouble("z",actor.getZ());
        saved.putDouble("walked",journey.walked);saved.putDouble("maxStep",journey.maxStep);
        saved.putInt("order",s.builder().getWorkOrder().getID());saved.putLong("orderLocation",s.builder().getWorkOrder().getLocation().asLong());
        saved.putInt("targetLevel",s.builder().getWorkOrder().getTargetLevel());
        var factory=StandardFactoryController.getInstance();
        saved.put("root",factory.serializeTag(s.level().registryAccess(),s.root()));saved.put("parent",factory.serializeTag(s.level().registryAccess(),journey.parent));
        saved.put("delivery",factory.serializeTag(s.level().registryAccess(),journey.delivery));saved.put("unrelated",factory.serializeTag(s.level().registryAccess(),s.unrelated()));
        saved.put("graph",graph(s.colony(),s.level(),s.root(),s.unrelated()));
        saved.put("inventories",inventories(s.colony(),s.level()));saved.put("managerIds",managerIds(s.colony(),s.level()));
        saved.put("builderJob",s.builderWorker().getJob().serializeNBT(s.level().registryAccess()));
        saved.put("foresterJob",s.crafter().getJob().serializeNBT(s.level().registryAccess()));
        saved.put("parcel",parcel.copy());saved.put("owners",s.stock().getPersistentData().getCompound("colonyautopilot:founding_native_delivery_owners").copy());
        NbtIo.writeCompressed(saved,CHECKPOINT);manager.markDirty();s.colony().markDirty();s.stock().setChanged();
        audit.finish();copyTrace(s.colony(),"prepare");
        LogUtils.getLogger().info("[FORESTER RETURN RESTART] PREPARED JVM={} root={} parent={} child={} paid5 carried={} source0 target0 walked={} position={}; normal server shutdown follows",
            BOOT,s.root(),journey.parent,journey.delivery,actor.getUUID(),journey.walked,actor.position());
        s.test().succeed(); // Leave the actual colony, graph, jobs and cargo for normal native saving.
    }

    private static void awaitNativeLoad(GameTestHelper test,IColony colony,FakePlayer owner,CompoundTag saved,int polls){
        try{
            var level=test.getLevel();colony.getPackageManager().getCloseSubscribers().add(owner);
            var worker=citizen(colony,saved.getInt("builder"));var crafter=citizen(colony,saved.getInt("forester"));
            if(worker.getEntity().isEmpty() || crafter.getEntity().isEmpty() || heldCitizenTicks==0 || builderHeldTicks==0
                || !level.isPositionEntityTicking(BlockPos.of(saved.getLong("source")))){
                test.assertTrue(polls<1200,"Original citizen entities must load without reconstructing the colony, jobs or requests");
                test.runAfterDelay(1,()->awaitNativeLoad(test,colony,owner,saved,polls+1));return;
            }
            var actor=worker.getEntity().orElseThrow();var source=(BuildingLumberjack)colony.getServerBuildingManager().getBuilding(BlockPos.of(saved.getLong("source")));
            var builder=(BuildingBuilder)colony.getServerBuildingManager().getBuilding(BlockPos.of(saved.getLong("destination")));
            var hall=colony.getServerBuildingManager().getBuilding(BlockPos.of(saved.getLong("hall")));
            var stock=(TileEntityRack)level.getBlockEntity(source.getID());var destination=(TileEntityRack)level.getBlockEntity(builder.getID());
            var root=token(level,saved,"root");var unrelated=token(level,saved,"unrelated");
            test.assertTrue(holdCitizens && worker.getJob() instanceof JobBuilder && crafter.getJob() instanceof JobLumberjack
                && worker.getWorkBuilding()==builder && crafter.getWorkBuilding()==source,"Both original assigned professions and workplaces must load normally");
            test.assertTrue(actor.getUUID().equals(saved.getUUID("builderEntity")) && crafter.getEntity().orElseThrow().getUUID().equals(saved.getUUID("foresterEntity")),"Both original citizen entity UUIDs must persist");
            test.assertTrue(boundaryFirst!=null && boundaryFirst.distanceTo(new Vec3(saved.getDouble("x"),saved.getDouble("y"),saved.getDouble("z")))<1e-7
                && actor.position().distanceTo(boundaryLast)<1e-7 && boundaryMax<1.5,
                "The exact saved position must load and any required native registration physics must be continuously observed without repositioning");
            var loadedGraph=graph(colony,level,root,unrelated);var loadedInventories=inventories(colony,level);var loadedIds=managerIds(colony,level);
            var loaded=new CompoundTag();loaded.put("graph",loadedGraph);loaded.put("inventories",loadedInventories);loaded.put("managerIds",loadedIds);
            loaded.put("builderJob",worker.getJob().serializeNBT(level.registryAccess()));loaded.put("foresterJob",crafter.getJob().serializeNBT(level.registryAccess()));
            loaded.put("parcel",actor.getPersistentData().getCompound("colonyautopilot:first_builder_parcel").copy());
            loaded.put("owners",stock.getPersistentData().getCompound("colonyautopilot:founding_native_delivery_owners").copy());
            loaded.putLong("registrationTicks",boundaryObservedTicks);loaded.putDouble("registrationWalk",boundaryWalk);loaded.putDouble("registrationMaxStep",boundaryMax);
            loaded.putDouble("initialX",boundaryFirst.x);loaded.putDouble("initialY",boundaryFirst.y);loaded.putDouble("initialZ",boundaryFirst.z);
            loaded.putDouble("heldX",actor.getX());loaded.putDouble("heldY",actor.getY());loaded.putDouble("heldZ",actor.getZ());
            NbtIo.writeCompressed(loaded,Path.of("forester-return-loaded.nbt"));
            test.assertTrue(same(loadedGraph,saved.getCompound("graph")),"Every original request state, item, endpoint, requester and parent/child link must persist");
            test.assertTrue(loadedInventories.equals(saved.getCompound("inventories")),"Every actual citizen/rack stack must survive native save and reload exactly");
            test.assertTrue(same(loadedIds,saved.getCompound("managerIds")),"Original request-manager datastore identities must persist");
            test.assertTrue(same(loaded.getCompound("builderJob"),saved.getCompound("builderJob"))
                && same(loaded.getCompound("foresterJob"),saved.getCompound("foresterJob")),"Native jobs, pending async requests and crafter datastore identities must persist");
            test.assertTrue(loaded.getCompound("parcel").equals(saved.getCompound("parcel")) && loaded.getCompound("owners").equals(saved.getCompound("owners")),"Return cargo must keep the exact original native contract and sole source-local carrier ownership");
            test.assertTrue(builder.hasWorkOrder() && builder.getWorkOrder().getID()==saved.getInt("order")
                && builder.getWorkOrder().getLocation().asLong()==saved.getLong("orderLocation") && builder.getWorkOrder().getTargetLevel()==saved.getInt("targetLevel"),"The unchanged native construction order must survive restart");
            test.assertTrue(bag(worker)==5 && count(stock)==0 && count(destination)==0,"The five paid items must still be mid-return, without a receipt or duplicated stock");
            var scene=new ForesterOutputDeliveryGameTest.Scene(test,level,(Colony)colony,owner,hall,source,builder,crafter,worker,actor,stock,destination,null,root,unrelated,ForesterOutputDeliveryGameTest.Scenario.HISTORICAL_RESTART);
            var journey=new ForesterOutputDeliveryGameTest.Journey(actor.position(),token(level,saved,"parent"),token(level,saved,"delivery"),builder.getWorkOrder(),worker.getJob(),null);
            journey.historical=true;journey.reloaded=true;journey.walked=saved.getDouble("walked")+boundaryWalk;journey.maxStep=Math.max(saved.getDouble("maxStep"),boundaryMax);
            ForesterOutputDeliveryGameTest.HELD.add(crafter.getEntity().orElseThrow().getUUID());holdCitizens=false;
            LogUtils.getLogger().info("[FORESTER RETURN RESTART] RELOADED JVM={} previousJVM={} exact native graph, both jobs, all inventories, original saved position, return parcel and source ownership matched; {} citizen ticks held; initial native registration {} ticks walked={} maxStep={}",BOOT,saved.getUUID("boot"),heldCitizenTicks,boundaryObservedTicks,boundaryWalk,boundaryMax);
            var audit=FoundingMovementAudit.start(test,colony,true);audit.onObservedTick(observed->ForesterOutputDeliveryGameTest.journey(scene,observed,journey));
        }catch(Exception failure){throw new IllegalStateException(failure);}
    }

    static void completed(ForesterOutputDeliveryGameTest.Scene s,ForesterOutputDeliveryGameTest.Journey journey)throws Exception{
        var record=new CompoundTag();record.putUUID("boot",BOOT);record.putLong("time",s.level().getGameTime());
        record.putInt("source",count(s.stock()));record.putInt("bag",bag(s.builderWorker()));record.putInt("target",count(s.destination()));
        record.putString("root",s.root().getIdentifier().toString());record.putString("parent",journey.parent.getIdentifier().toString());record.putString("delivery",journey.delivery.getIdentifier().toString());
        record.putBoolean("actualSourceInsertionObserved",journey.restored);record.putBoolean("subsequentExactWithdrawalObserved",journey.forwardObserved);
        record.putDouble("walkedAcrossBothProcesses",journey.walked);record.putDouble("maxStep",journey.maxStep);
        NbtIo.writeCompressed(record,Path.of("forester-return-completed.nbt"));
        LogUtils.getLogger().info("[FORESTER RETURN RESTART] COMPLETED original={} physical source0 bag0 destination5; return insertion then exact native receipt; walked={}",journey.delivery,journey.walked);
    }

    private static ICitizenData citizen(IColony colony,int id){return colony.getCitizenManager().getCitizens().stream().filter(c->c.getId()==id).findFirst().orElseThrow();}
    private static IToken<?> token(ServerLevel level,CompoundTag saved,String key){return StandardFactoryController.getInstance().deserializeTag(level.registryAccess(),saved.getCompound(key));}
    private static int bag(ICitizenData citizen){return count(citizen.getInventory());}
    private static int count(TileEntityRack rack){return count(rack.getInventory());}
    private static int count(net.neoforged.neoforge.items.IItemHandler inventory){int n=0;for(int slot=0;slot<inventory.getSlots();slot++){if(inventory.getStackInSlot(slot).is(Items.STRIPPED_SPRUCE_LOG)){n+=inventory.getStackInSlot(slot).getCount();}}return n;}
    private static CompoundTag graph(IColony colony,ServerLevel level,IToken<?> root,IToken<?> unrelated)throws Exception{return (CompoundTag)prior("graph",new Class<?>[]{IColony.class,ServerLevel.class,IToken.class,IToken.class},colony,level,root,unrelated);}
    private static CompoundTag inventories(IColony colony,ServerLevel level)throws Exception{return (CompoundTag)prior("inventories",new Class<?>[]{IColony.class,ServerLevel.class},colony,level);}
    private static CompoundTag managerIds(IColony colony,ServerLevel level)throws Exception{return (CompoundTag)prior("managerIds",new Class<?>[]{IColony.class,ServerLevel.class},colony,level);}
    private static boolean same(Tag left,Tag right)throws Exception{return (boolean)prior("samePersistentData",new Class<?>[]{Tag.class,Tag.class},left,right);}
    private static Object prior(String name,Class<?>[] types,Object...args)throws Exception{
        // Reuse the already-reviewed exact inventory/graph serializer and the
        // native StandardToken wrapper-only canonical comparison. No state is loaded through it.
        var method=CarpenterRestartGameTest.class.getDeclaredMethod(name,types);method.setAccessible(true);return method.invoke(null,args);
    }
    private static void copyTrace(IColony colony,String phase)throws Exception{
        var report=Path.of(System.getProperty("colonyautopilot.gameTestReport","founding.xml")).toAbsolutePath();
        var trace=report.resolveSibling(report.getFileName().toString().replaceFirst("\\.xml$","")+"-colony-"+colony.getID()+"-movement.tsv.gz");
        Files.copy(trace,trace.resolveSibling(trace.getFileName().toString().replace("-movement.tsv.gz","-"+phase+"-movement.tsv.gz")),StandardCopyOption.REPLACE_EXISTING);
    }
}
