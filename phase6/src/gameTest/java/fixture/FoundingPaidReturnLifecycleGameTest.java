// GPL-3.0. One declared finite lifecycle, not a whole-colony scheduler acceptance test.
package fixture;

import com.backwards.colonyautopilot.ColonySettings;
import com.google.gson.Gson;
import com.ldtteam.structurize.storage.StructurePacks;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.entity.citizen.AbstractEntityCitizen;
import com.minecolonies.core.colony.Colony;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingTownHall;
import com.minecolonies.core.entity.citizen.EntityCitizen;
import com.minecolonies.core.tileentities.TileEntityRack;
import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestInfo;
import net.minecraft.gametest.framework.GameTestListener;
import net.minecraft.gametest.framework.GameTestRunner;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.items.IItemHandler;

import java.io.BufferedWriter;
import java.io.OutputStreamWriter;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.zip.GZIPOutputStream;

/** Native CitizenAI runs normally; only unrelated Autopilot decision schedulers are isolated. */
@GameTestHolder("colonyautopilot_paid_return")
@PrefixGameTestTemplate(false)
public final class FoundingPaidReturnLifecycleGameTest {
    private static final String CARGO="colonyautopilot:founding_log";
    private static final String COUNT="colonyautopilot:founding_cargo_count";
    private static final String DRY_HALL="colonyautopilot:founding_dry_cargo_hall";
    private record Scene(GameTestHelper test,ServerLevel level,Colony colony,FakePlayer owner,IBuilding hall,
        TileEntityRack rack,AbstractEntityCitizen actor,BlockPos source,ItemStack pick,SchedulerIsolation isolation,
        List<AutoCloseable> cleanupHooks,java.util.concurrent.atomic.AtomicBoolean closed){}

    @GameTest(template="colony",batch="paid_return_native_lifecycle",timeoutTicks=5000)
    public static void aRealPaidCutIsRetriedWithNativeCitizenAiRunning(GameTestHelper test)throws Exception {
        start(test,0);
    }

    private static void start(GameTestHelper test,int waited)throws Exception {
        var level=test.getLevel();var hallPos=test.absolutePos(new BlockPos(56000,80,32));
        int minX=(hallPos.getX()-48)>>4,maxX=(hallPos.getX()+48)>>4;
        int minZ=(hallPos.getZ()-48)>>4,maxZ=(hallPos.getZ()+48)>>4;
        for(int x=minX-2;x<=maxX+2;x++)for(int z=minZ-2;z<=maxZ+2;z++){
            level.getChunk(x,z,net.minecraft.world.level.chunk.status.ChunkStatus.FULL,true);
        }
        int active=0,total=(maxX-minX+1)*(maxZ-minZ+1);
        for(int x=minX;x<=maxX;x++)for(int z=minZ;z<=maxZ;z++){
            level.getChunk(x,z);level.setChunkForced(x,z,true);
            if(level.isPositionEntityTicking(new BlockPos(x*16+8,hallPos.getY(),z*16+8))){active++;}
        }
        if(StructurePacks.getStructurePack("Caledonia")==null){
            test.runAfterDelay(5,()->{try{start(test,waited);}catch(Exception e){throw fail(e);}});return;
        }
        if(active!=total){
            test.assertTrue(waited<100,"The declared original dry domain must become entity ticking before citizen creation");
            test.runAfterDelay(5,()->{try{start(test,waited+5);}catch(Exception e){throw fail(e);}});return;
        }
        var isolation=new SchedulerIsolation();
        FakePlayer owner=null;Colony colony=null;
        try{
            owner=FakePlayerFactory.get(level,new GameProfile(UUID.randomUUID(),"PaidReturnFixture"));
            owner.setPos(Vec3.atBottomCenterOf(hallPos));owner.setInvulnerable(true);level.addNewPlayer(owner);
            colony=(Colony)IColonyManager.getInstance().createColony(level,hallPos,owner,"Finite native paid return","Caledonia");
            NativeCoordinatedSiteGameTests.prepareGround(test,colony,hallPos);
            for(var at:BlockPos.betweenClosed(hallPos.offset(-48,0,-48),hallPos.offset(48,4,48))){
                level.setBlockAndUpdate(at,Blocks.AIR.defaultBlockState());
            }
            // The same finite connected water-detour shape as the existing dry round-trip control.
            for(var at:BlockPos.betweenClosed(hallPos.offset(8,-2,-7),hallPos.offset(20,-1,7))){
                level.setBlockAndUpdate(at,Blocks.WATER.defaultBlockState());
            }
            for(var entry:Map.of("growth.enabled","true","planning.realisticProgression","true",
                "planning.hutProcurement","true","strategy.mode","auto","strategy.allowSpending","true",
                "providence.enabled","false","autoupgrade.enabled","false").entrySet()){
                setting(test,colony,entry.getKey(),entry.getValue());
            }
            level.setDayTime(6000); // Initial day only. Never reset the native clock during the trial.
            var hall=NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutTownHall,hallPos,"fundamentals/townhall",0);
            var arrivals=colony.getSettings().getSetting(BuildingTownHall.MOVE_IN);
            if(arrivals.getValue()){arrivals.trigger();}
            var rack=(TileEntityRack)level.getBlockEntity(hallPos);
            for(int slot=0;slot<rack.getInventory().getSlots();slot++){rack.getInventory().setStackInSlot(slot,ItemStack.EMPTY);}
            var source=hallPos.east(24).below();level.setBlockAndUpdate(source,Blocks.STONE.defaultBlockState());
            var person=colony.getCitizenManager().createAndRegisterCivilianData();
            colony.getCitizenManager().spawnOrCreateCivilian(person,level,List.of(hallPos.north(2)),true);
            var actor=person.getEntity().orElseThrow();actor.setPersistenceRequired();
            for(int slot=0;slot<person.getInventory().getSlots();slot++){person.getInventory().setStackInSlot(slot,ItemStack.EMPTY);}
            var pick=new ItemStack(Items.WOODEN_PICKAXE);person.getInventory().setStackInSlot(0,pick);
            // No setTickRate(0), setNoAi, repeated saturation change, or post-setup positioning.
            var scene=new Scene(test,level,colony,owner,hall,rack,actor,source,pick,isolation,
                new ArrayList<>(),new java.util.concurrent.atomic.AtomicBoolean());
            // Native failure/timeout callbacks close observers and restore the
            // same scheduler objects without replacing the original failure.
            test.testInfo.addListener(new GameTestListener(){
                @Override public void testStructureLoaded(GameTestInfo info){}
                @Override public void testPassed(GameTestInfo info,GameTestRunner runner){cleanup(scene);}
                @Override public void testFailed(GameTestInfo info,GameTestRunner runner){cleanup(scene);}
                @Override public void testAddedForRerun(GameTestInfo oldTest,GameTestInfo newTest,GameTestRunner runner){cleanup(scene);}
            });
            test.runAfterDelay(20,()->{
                try{trial(scene);}catch(Throwable failure){cleanup(scene);throw fail(failure);}
            });
        }catch(Throwable failure){
            cleanupPartial(colony,owner,level,isolation);throw fail(failure);
        }
    }

    private static void trial(Scene s)throws Exception {
        s.test().assertTrue(s.actor() instanceof EntityCitizen && !s.actor().isNoAi(),"The actual native citizen AI must be enabled");
        s.test().assertTrue(s.colony().getServerBuildingManager().getBuildings().values().stream()
            .noneMatch(building->building.isInBuilding(s.source())),"The declared source must be outside native building footprints");
        s.test().assertTrue(count(s.actor().getCitizenData().getInventory(),Items.COBBLESTONE)==0
            && count(s.rack().getInventory(),Items.COBBLESTONE)==0 && s.pick().getDamageValue()==0,
            "Initial finite inputs must contain one undamaged wooden pick and no final cargo");
        var trace=new Trace(s);s.cleanupHooks().add(trace);trace.write("initial",null);
        final int[] breaks={0},ticks={0},reviews={0};final long[] cutTick={-1};
        final Vec3[] previous={s.actor().position()};final double[] walked={0};
        final String[] last={"not yet reviewed"};final Throwable[] observerFailure={null};
        Consumer<BlockEvent.BreakEvent> cutObserver=event->{
            if(event.getLevel()!=s.level()){return;}
            breaks[0]++;
            try{trace.write("break-before",event.getPos().toShortString());}
            catch(Throwable failure){observerFailure[0]=failure;}
        };
        NeoForge.EVENT_BUS.addListener(cutObserver);
        s.cleanupHooks().add(()->NeoForge.EVENT_BUS.unregister(cutObserver));
        FoundingMovementAudit audit;
        try{
            Class<?> raw=Class.forName("com.backwards.colonyautopilot.FoundingTimber$Raw");
            var stone=java.util.Arrays.stream(raw.getEnumConstants()).filter(v->v.toString().equals("STONE")).findFirst().orElseThrow();
            last[0]=(String)method("FoundingTimber","gather",IColony.class,ServerLevel.class,IBuilding.class,
                TileEntityRack.class,AbstractEntityCitizen.class,raw,ItemStack.class,boolean.class,BlockPos.class)
                .invoke(null,s.colony(),s.level(),s.hall(),s.rack(),s.actor(),stone,ItemStack.EMPTY,false,s.source());
            trace.write("after-outbound-offer",last[0]);
            var offered=s.actor().goalSelector.getAvailableGoals().stream()
                .map(entry->entry.getGoal()).filter(goal->goal.getClass().getSimpleName().equals("ForageTrip")).findFirst().orElse(null);
            s.test().assertTrue(offered!=null && s.source().equals(field(offered,"bush"))
                && String.valueOf(field(offered,"raw")).equals("STONE")
                && (long)field(offered,"expires")>s.level().getGameTime(),
                "The connected source must admit one real outbound raw trip");
            audit=FoundingMovementAudit.start(s.test(),s.colony(),true,"paid-return-native-lifecycle");
            // Close this test-only observer without its success-only coverage
            // assertions if the original trial fails or reaches its timeout.
            var completeAudit=FoundingMovementAudit.class.getDeclaredMethod("complete");completeAudit.setAccessible(true);
            s.cleanupHooks().add(()->completeAudit.invoke(audit));
        }catch(Throwable failure){cleanup(s);throw fail(failure);}
        audit.onObservedTick(observed->{
            boolean done=false;
            try{
                s.colony().getPackageManager().getCloseSubscribers().add(s.owner());
                walked[0]+=previous[0].distanceTo(s.actor().position());previous[0]=s.actor().position();
                trace.write("native-tick",null);
                s.test().assertTrue(observerFailure[0]==null,"The read-only lifecycle observer must remain valid");
                s.test().assertTrue(s.actor().isAlive() && !s.actor().isInWater()
                    && s.level().getFluidState(s.actor().blockPosition()).isEmpty(),"The paid native lifecycle must remain alive and dry");
                int bag=count(s.actor().getCitizenData().getInventory(),Items.COBBLESTONE);
                int stored=count(s.rack().getInventory(),Items.COBBLESTONE);
                s.test().assertTrue(bag+stored<=1 && breaks[0]<=1 && s.pick().getDamageValue()<=1,
                    "Only one declared source may pay one real cargo and one tool wear");
                if(bag==1 && cutTick[0]<0){
                    cutTick[0]=s.level().getGameTime();
                    s.test().assertTrue(s.level().isEmptyBlock(s.source()) && breaks[0]==1 && s.pick().getDamageValue()==1
                        && s.actor().getPersistentData().getString(CARGO).equals("minecraft:cobblestone")
                        && s.actor().getPersistentData().getInt(COUNT)==1
                        && s.actor().getPersistentData().getLong(DRY_HALL)==s.hall().getID().asLong(),
                        "The return must begin with actual paid cargo and its original Hall identity");
                    trace.write("first-paid-cargo",null);
                }
                if(++ticks[0]%200==0){
                    trace.write("before-real-retry",null);
                    last[0]=(String)method("HutRecipeProcurement","resumeDryFoundingCargo",IColony.class,
                        ServerLevel.class,IBuilding.class,TileEntityRack.class).invoke(null,s.colony(),s.level(),s.hall(),s.rack());
                    reviews[0]++;trace.write("after-real-retry",last[0]);
                    com.mojang.logging.LogUtils.getLogger().info("PAID RETURN LIFECYCLE REVIEW tick={} review={} result={}",s.level().getGameTime(),reviews[0],last[0]);
                }
                stored=count(s.rack().getInventory(),Items.COBBLESTONE);
                if(stored==1){
                    s.test().assertTrue(cutTick[0]>=0 && reviews[0]>0 && breaks[0]==1 && s.pick().getDamageValue()==1
                        && count(s.actor().getCitizenData().getInventory(),Items.COBBLESTONE)==0
                        && !s.actor().getPersistentData().contains(CARGO) && !s.actor().getPersistentData().contains(COUNT)
                        && !s.actor().getPersistentData().contains(DRY_HALL)
                        && (boolean)method("HutRecipeProcurement","inReach",ServerLevel.class,AbstractEntityCitizen.class,BlockPos.class)
                            .invoke(null,s.level(),s.actor(),s.hall().getID()) && walked[0]>45,
                        "Real retry selection must finish one physical Hall deposit and clear only exhausted cargo");
                    trace.write("complete",last[0]);audit.finish();done=true;cleanup(s);
                    s.test().assertTrue(s.isolation().restored(),"The exact isolated scheduler instances must be restored");
                    com.mojang.logging.LogUtils.getLogger().info("PAID RETURN LIFECYCLE PASS ticks={} walked={} reviews={} cutTick={} nativeCitizenAiRunning=true fixtureReviewInterval=200 paidCuts=1 toolWear=1 deposited=1 unrelatedSchedulersIsolated=true",
                        ticks[0],walked[0],reviews[0],cutTick[0]);
                    s.test().succeed();return;
                }
                s.test().assertTrue(ticks[0]<4400,"Paid return lifecycle did not finish; see lifecycle trace; last="+last[0]);
            }catch(Throwable failure){done=true;try{trace.write("failure",failure.toString());}catch(Throwable ignored){}throw fail(failure);}
            finally{if(done){cleanup(s);}}
        });
    }

    /** No observational canUse/ownsMovement/prepareDry/proof calls: those can mutate transient receipts. */
    private static final class Trace implements AutoCloseable {
        private final Scene s;private final Gson json=new Gson();private BufferedWriter writer;
        Trace(Scene scene)throws Exception {
            s=scene;Path report=Path.of(System.getProperty("colonyautopilot.gameTestReport","founding.xml")).toAbsolutePath();
            Path path=report.resolveSibling(report.getFileName().toString().replaceFirst("\\.xml$","")+"-paid-return-lifecycle.jsonl.gz");
            Files.createDirectories(path.getParent());writer=new BufferedWriter(new OutputStreamWriter(new GZIPOutputStream(Files.newOutputStream(path),true),StandardCharsets.UTF_8));
            Runtime.getRuntime().addShutdownHook(new Thread(this::close,"paid-return-lifecycle-trace"));
            com.mojang.logging.LogUtils.getLogger().info("PAID RETURN LIFECYCLE TRACE {}",path);
        }
        synchronized void write(String phase,String action)throws Exception {
            if(writer==null){return;}
            var actor=s.actor();var data=actor.getPersistentData();var person=actor.getCitizenData();
            var row=new LinkedHashMap<String,Object>();row.put("tick",s.level().getGameTime());row.put("dayTime",s.level().getDayTime());
            row.put("phase",phase);row.put("action",action);row.put("citizen",person.getId());row.put("entity",actor.getId());row.put("uuid",actor.getUUID().toString());
            row.put("position",List.of(actor.getX(),actor.getY(),actor.getZ()));row.put("velocity",actor.getDeltaMovement().toString());
            row.put("onGround",actor.onGround());row.put("actualCell",actor.blockPosition().toShortString());
            row.put("activeActualCell",s.level().isPositionEntityTicking(actor.blockPosition()));row.put("activeHall",s.level().isPositionEntityTicking(s.hall().getID()));
            row.put("nativeAI",((EntityCitizen)actor).getCitizenAI().getState().toString());row.put("paused",person.isPaused());row.put("asleep",person.isAsleep());
            row.put("job",person.getJob()==null?null:person.getJob().getClass().getSimpleName());
            row.put("workplace",person.getWorkBuilding()==null?null:person.getWorkBuilding().getID().toShortString());
            row.put("saturation",person.getSaturation());row.put("health",actor.getHealth());row.put("maxHealth",actor.getMaxHealth());
            row.put("combatTarget",actor.getTarget()==null?null:actor.getTarget().getUUID().toString());row.put("passenger",actor.isPassenger());
            row.put("navigationDone",actor.getNavigation().isDone());row.put("navigationTarget",actor.getNavigation().getPath()==null?null:actor.getNavigation().getPath().getTarget().toShortString());
            row.put("inventory",inventory(person.getInventory()));row.put("hallInventory",inventory(s.rack().getInventory()));row.put("pickDamage",s.pick().getDamageValue());
            row.put("cargo",data.getString(CARGO));row.put("cargoCount",data.getInt(COUNT));row.put("dryHall",data.contains(DRY_HALL)?data.getLong(DRY_HALL):null);
            row.put("outboundTrip",data.getCompound("colonyautopilot:founding_trip").toString());row.put("parcel",data.getCompound("colonyautopilot:first_builder_parcel").toString());
            row.put("returnCursor",s.rack().getPersistentData().getInt("colonyautopilot:dry_cargo_return_cursor"));
            row.put("source",s.source().toShortString());row.put("sourceState",s.level().getBlockState(s.source()).toString());
            var wrapped=actor.goalSelector.getAvailableGoals().stream().filter(g->g.getGoal().getClass().getSimpleName().equals("ForageTrip")).findFirst().orElse(null);
            var goal=new LinkedHashMap<String,Object>();
            if(wrapped!=null){goal.put("running",wrapped.isRunning());for(var name:List.of("bush","raw","expires","dryTrip","grainTrip","mealTrip","travelOnly","hallPos")){goal.put(name,String.valueOf(field(wrapped.getGoal(),name)));}}
            row.put("forageTrip",goal);
            // WeakHashMap.get/iteration can expunge entries. Do not inspect the
            // production route cache merely to observe this lifecycle.
            row.put("routeCacheSampled",false);row.put("eligibilityValidatorsSampled",false);
            row.put("schedulerIsolation",s.isolation().identities());
            writer.write(json.toJson(row));writer.newLine();writer.flush();
        }
        @Override public synchronized void close(){if(writer!=null){try{writer.close();}catch(Exception ignored){}writer=null;}}
    }

    /** Single-case server only: detach three decision tick subscribers, never any native CitizenAI. */
    private static final class SchedulerIsolation implements AutoCloseable {
        private final List<Object> detached=new ArrayList<>();
        private final List<String> identities=new ArrayList<>();
        SchedulerIsolation()throws Exception {
            var governor=staticField("StrategicGovernor","activeInstance");
            var economy=staticField("HutRecipeProcurement","economy");
            if(governor==null || economy==null){throw new IllegalStateException("Expected live Autopilot scheduler instances");}
            var growth=field(field(governor,"planning"),"growth");
            if(growth==null){throw new IllegalStateException("Expected live Autopilot growth scheduler");}
            try{for(var instance:List.of(governor,growth,economy)){
                NeoForge.EVENT_BUS.unregister(instance);detached.add(instance);
                identities.add(instance.getClass().getName()+"@"+System.identityHashCode(instance));
                com.mojang.logging.LogUtils.getLogger().info("PAID RETURN LIFECYCLE isolated scheduler={} identity={}",instance.getClass().getName(),System.identityHashCode(instance));
            }}
            catch(Throwable failure){close();throw fail(failure);}
        }
        List<String> identities(){return List.copyOf(identities);}
        boolean restored(){return detached.isEmpty();}
        @Override public void close(){
            for(var instance:new ArrayList<>(detached)){
                try{NeoForge.EVENT_BUS.register(instance);detached.remove(instance);
                    com.mojang.logging.LogUtils.getLogger().info("PAID RETURN LIFECYCLE restored scheduler={} identity={}",instance.getClass().getName(),System.identityHashCode(instance));}
                catch(Throwable failure){com.mojang.logging.LogUtils.getLogger().error("Could not restore isolated scheduler {}",instance.getClass().getName(),failure);}
            }
        }
    }

    private static Map<String,Integer> inventory(IItemHandler inv){
        var bag=new LinkedHashMap<String,Integer>();for(int slot=0;slot<inv.getSlots();slot++){
            var item=inv.getStackInSlot(slot);if(!item.isEmpty()){bag.merge(BuiltInRegistries.ITEM.getKey(item.getItem()).toString()
                +(item.isDamageableItem()?"@damage="+item.getDamageValue():""),item.getCount(),Integer::sum);}
        }return bag;
    }
    private static int count(IItemHandler inv,Item item){int result=0;for(int slot=0;slot<inv.getSlots();slot++){var stack=inv.getStackInSlot(slot);if(stack.is(item)){result+=stack.getCount();}}return result;}
    private static Object field(Object owner,String name)throws Exception {var f=owner.getClass().getDeclaredField(name);f.setAccessible(true);return f.get(owner);}
    private static Object staticField(String type,String name)throws Exception {var f=Class.forName("com.backwards.colonyautopilot."+type).getDeclaredField(name);f.setAccessible(true);return f.get(null);}
    private static Method method(String type,String name,Class<?>...args)throws Exception {var m=Class.forName("com.backwards.colonyautopilot."+type).getDeclaredMethod(name,args);m.setAccessible(true);return m;}
    private static void setting(GameTestHelper test,Colony colony,String key,String value){test.assertTrue(ColonySettings.set(colony,ColonySettings.key(key),value,"GameTest",false)==null,"Could not set fixture option "+key);}
    private static RuntimeException fail(Throwable failure){return failure instanceof RuntimeException runtime?runtime:new IllegalStateException(failure);}
    private static void cleanup(Scene s){
        try{
            if(s.closed().compareAndSet(false,true)){
                for(var hook:s.cleanupHooks()){try{hook.close();}catch(Throwable failure){com.mojang.logging.LogUtils.getLogger().error("Could not close lifecycle observer",failure);}}
                cleanupPartial(s.colony(),s.owner(),s.level(),s.isolation());
            }
        }finally{s.isolation().close();}
    }
    private static void cleanupPartial(Colony colony,FakePlayer owner,ServerLevel level,SchedulerIsolation isolation){
        try{
            if(colony!=null){try{IColonyManager.getInstance().deleteColonyByWorld(colony.getID(),false,level);}
                catch(Throwable failure){com.mojang.logging.LogUtils.getLogger().error("Could not delete lifecycle fixture colony",failure);}}
            if(owner!=null){try{owner.discard();}
                catch(Throwable failure){com.mojang.logging.LogUtils.getLogger().error("Could not discard lifecycle fixture owner",failure);}}
        }finally{
            // A secondary cleanup error must not overwrite the native failure.
            // close() retries only objects whose same-instance restore failed.
            isolation.close();
        }
    }
}
