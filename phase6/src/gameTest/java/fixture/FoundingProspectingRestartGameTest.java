// GPL-3.0. Real native save/load of an actually paid batch; no claim about a natural colony start.
package fixture;

import com.backwards.colonyautopilot.ColonySettings;
import com.ldtteam.structurize.storage.StructurePacks;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.workorders.WorkOrderType;
import com.minecolonies.api.entity.citizen.AbstractEntityCitizen;
import com.minecolonies.core.colony.Colony;
import com.minecolonies.core.colony.buildings.modules.BuildingModules;
import com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingBuilder;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingTownHall;
import com.minecolonies.core.colony.workorders.WorkOrderBuilding;
import com.minecolonies.core.entity.citizen.EntityCitizen;
import com.minecolonies.core.tileentities.TileEntityRack;
import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.IItemHandlerModifiable;

import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@GameTestHolder(FoundingProspectingRestartGameTest.NAMESPACE)
@PrefixGameTestTemplate(false)
@EventBusSubscriber(modid="colonyautopilot_gametest")
public final class FoundingProspectingRestartGameTest {
    public static final String NAMESPACE="colonyautopilot_prospecting_restart";
    public static final UUID OWNER=UUID.fromString("5d4029c5-9814-49ed-8f1d-2e20255507ea");
    private static final UUID BOOT=UUID.randomUUID();
    private static final String RECEIPT="colonyautopilot:founding_iron_prospect";
    private static final String CARGO="colonyautopilot:founding_log";
    private static final String CARGO_COUNT="colonyautopilot:founding_cargo_count";
    private static final String BATCH="colonyautopilot:founding_prospecting_batch";
    private static final Path CHECKPOINT=Path.of("prospecting-restart-checkpoint.nbt");
    private static final Path SAVED_CLOCK=Path.of("prospecting-restart-level.dat");
    private static final CompoundTag SAVED=readCheckpoint();
    private static boolean holdCitizens=Files.exists(CHECKPOINT);
    private static long heldCitizenTicks,actorHeldTicks,restoredTime=-1,registrationTicks;
    private static Vec3 firstPosition,lastPosition;
    private static double registrationWalk,registrationMax;
    private static CompoundTag firstActorData;

    private record Scene(GameTestHelper test,ServerLevel level,Colony colony,FakePlayer owner,IBuilding hall,
        BuildingBuilder builder,TileEntityRack rack,AbstractEntityCitizen actor,AbstractEntityCitizen helper,
        WorkOrderBuilding order,BlockPos entrance,BlockPos next,BlockPos support,List<BlockPos> cuts,List<ChunkPos> forced) {}

    private static CompoundTag readCheckpoint(){
        try{return Files.exists(CHECKPOINT)?NbtIo.readCompressed(CHECKPOINT,NbtAccounter.create(32L*1024*1024)):new CompoundTag();}
        catch(Exception failure){throw new IllegalStateException(failure);}
    }
    private static boolean enabled(){return NAMESPACE.equals(System.getProperty("neoforge.enabledGameTestNamespaces"));}
    private static boolean originalActor(AbstractEntityCitizen actor){return SAVED.hasUUID("actorEntity") && actor.getUUID().equals(SAVED.getUUID("actorEntity"));}

    @SubscribeEvent(priority=EventPriority.HIGHEST)
    public static void observeNativeEntityLoad(EntityJoinLevelEvent event){
        if(enabled() && holdCitizens && event.getEntity() instanceof AbstractEntityCitizen actor && originalActor(actor)
            && firstActorData==null){
            // Observe actual native entity NBT before registration or any work.
            // This copy is evidence only; it is never merged into live state.
            firstActorData=actor.getPersistentData().copy();firstPosition=actor.position();lastPosition=firstPosition;
        }
    }
    @SubscribeEvent(priority=EventPriority.HIGHEST)
    public static void freezeComparisonBoundary(EntityTickEvent.Pre event){
        if(enabled() && holdCitizens && event.getEntity() instanceof AbstractEntityCitizen actor){
            // Native citizens ignore vanilla NoAI. Permit initial registration,
            // then pause actual native ticks at this declared comparison boundary.
            if(actor.getCitizenData()!=null){heldCitizenTicks++;if(originalActor(actor)){actorHeldTicks++;}event.setCanceled(true);}
        }
    }
    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void observeInitialRegistration(EntityTickEvent.Post event){
        if(enabled() && holdCitizens && event.getEntity() instanceof AbstractEntityCitizen actor && originalActor(actor)){
            if(lastPosition==null){throw new IllegalStateException("Original native entity must be observed joining before its registration tick");}
            double step=lastPosition.distanceTo(actor.position());registrationWalk+=step;registrationMax=Math.max(registrationMax,step);
            lastPosition=actor.position();registrationTicks++;
        }
    }
    @SubscribeEvent
    public static void restoreActualClock(ServerStartedEvent event)throws Exception {
        if(!enabled() || !Files.exists(CHECKPOINT)){return;}
        // GameTestServer replaces its clock. The driver copies the first JVM's
        // actual level.dat after normal shutdown; no synthetic age is supplied.
        var data=NbtIo.readCompressed(SAVED_CLOCK,NbtAccounter.create(32L*1024*1024)).getCompound("Data");
        if(!data.contains("Time") || !data.contains("DayTime")){throw new IllegalStateException("Missing original native saved clock");}
        restoredTime=data.getLong("Time");var world=event.getServer().getWorldData().overworldData();
        world.setGameTime(restoredTime);world.setDayTime(data.getLong("DayTime"));
        System.out.println("[prospecting-restart] restored actual saved clock="+restoredTime+" boot="+BOOT);
    }

    @GameTest(templateNamespace=NAMESPACE,template="colony",timeoutTicks=6000)
    public static void genuinelyPaidBatchAndStairSurviveAFullProcessRestartWithoutRecreatingDemand(GameTestHelper test)throws Exception {
        if(!Files.exists(CHECKPOINT)){prepare(test);return;}
        test.assertTrue(!SAVED.getUUID("boot").equals(BOOT),"The return must run in a genuinely different JVM");
        test.assertTrue(restoredTime>=SAVED.getLong("time") && test.getLevel().getGameTime()>=restoredTime,
            "Native load must preserve the actual saved clock and paid witness age");
        var level=test.getLevel();
        var colony=IColonyManager.getInstance().getAllColonies().stream()
            .filter(value->value.getWorld()==level && value.getID()==SAVED.getInt("colony")).findFirst().orElseThrow();
        test.assertTrue(colony.getPermissions().getOwner().equals(OWNER),"The original native colony permission owner must load");
        var at=BlockPos.of(SAVED.getLong("hall"));var forced=forceDomain(level,at);
        var owner=FakePlayerFactory.get(level,new GameProfile(OWNER,"ProspectRestart"));
        owner.setInvulnerable(true);owner.setPos(Vec3.atBottomCenterOf(at.north(3)));level.addNewPlayer(owner);
        awaitNativeLoad(test,(Colony)colony,owner,forced,0);
    }

    private static void prepare(GameTestHelper test)throws Exception {
        var level=test.getLevel();var at=test.absolutePos(new BlockPos(72000,80,48));var forced=forceDomain(level,at);
        if(StructurePacks.getStructurePack("Caledonia")==null || !level.isPositionEntityTicking(at)){
            test.runAfterDelay(5,()->{try{prepare(test);}catch(Throwable failure){throw problem(failure);}});return;
        }
        var owner=FakePlayerFactory.get(level,new GameProfile(OWNER,"ProspectRestart"));
        owner.setPos(Vec3.atBottomCenterOf(at));owner.setInvulnerable(true);level.addNewPlayer(owner);
        var colony=(Colony)IColonyManager.getInstance().createColony(level,at,owner,"Paid prospecting restart","Caledonia");
        NativeCoordinatedSiteGameTests.prepareGround(test,colony,at);
        for(var pos:BlockPos.betweenClosed(at.offset(-32,0,-24),at.offset(32,4,40))){level.setBlockAndUpdate(pos,Blocks.AIR.defaultBlockState());}
        for(var entry:Map.of("growth.enabled","false","planning.realisticProgression","true","planning.hutProcurement","true",
            "strategy.enabled","true","strategy.mode","auto","strategy.allowSpending","true","providence.enabled","false","autoupgrade.enabled","false").entrySet()){
            setting(test,colony,entry.getKey(),entry.getValue());
        }
        level.setDayTime(6000);
        var hall=NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutTownHall,at,"fundamentals/townhall",0);
        var arrivals=colony.getSettings().getSetting(BuildingTownHall.MOVE_IN);if(arrivals.getValue()){arrivals.trigger();}
        var builder=(BuildingBuilder)NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutBuilder,at.south(24),"fundamentals/builder",1);
        NativeStrategicGovernorGameTests.staff(test,colony,builder,builder.getModule(WorkerBuildingModule.class),builder.getID().south());
        var project=NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutHome,at.south(36),"fundamentals/residence",0);
        var order=WorkOrderBuilding.create(WorkOrderType.BUILD,project);colony.getWorkManager().addWorkOrder(order,true);
        order.setClaimedBy(builder.getID());builder.setWorkOrder(order);
        // Declared initial native demand. MineColonies does not serialize this
        // resource map. The second JVM must NOT recreate it from fixture data.
        builder.getModule(BuildingModules.BUILDING_RESOURCES).addNeededResource(new ItemStack(ModBlocks.blockRack),1);
        var rack=(TileEntityRack)level.getBlockEntity(at);clear(rack.getInventory());
        clear(((TileEntityRack)level.getBlockEntity(builder.getID())).getInventory());
        rack.getInventory().setStackInSlot(0,new ItemStack(Items.COBBLESTONE,16));
        rack.getInventory().setStackInSlot(1,new ItemStack(Items.STICK,4));
        rack.getInventory().setStackInSlot(2,new ItemStack(Items.OAK_PLANKS,16));
        rack.getInventory().setStackInSlot(3,new ItemStack(Items.BREAD,8));
        rack.getInventory().setStackInSlot(4,new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.parse("structurize:sceptergold"))));
        var table=at.east();level.setBlockAndUpdate(table,Blocks.CRAFTING_TABLE.defaultBlockState());
        rack.getPersistentData().putLong("colonyautopilot:founding_table",table.asLong());
        var actor=adult(colony,level,at.north(2),Items.STONE_PICKAXE);
        var helper=adult(colony,level,at.north(3),Items.WOODEN_PICKAXE);
        // Only zero-cut legacy geometry is setup; the native bill must admit
        // the owner, and all paid counters/cargo/witnesses come from real cuts.
        var entrance=at.west(14);var legacy=new CompoundTag();legacy.putLong("entrance",entrance.asLong());
        legacy.putInt("heading",0);legacy.putInt("segment",0);legacy.putInt("cuts",0);legacy.putInt("maxCutsGlobal",144);
        rack.getPersistentData().put(RECEIPT,legacy);
        var next=entrance.north().below();var cuts=List.of(next.above(2),next.above(),next);
        for(var pos:cuts){level.setBlockAndUpdate(pos,Blocks.STONE.defaultBlockState());}
        var support=next.below();level.setBlockAndUpdate(support,Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(support.below(),Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(entrance.below(),Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(entrance.below(2),Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(entrance.north(2).below(),Blocks.STONE.defaultBlockState());
        var scene=new Scene(test,level,colony,owner,hall,builder,rack,actor,helper,order,entrance,next,support,cuts,forced);
        test.runAfterDelay(20,()->{
            try{
                for(var citizen:colony.getCitizenManager().getCitizens()){
                    citizen.setPaused(citizen!=actor.getCitizenData());
                    citizen.getEntity().ifPresent(entity->{entity.setNoAi(true);entity.setPersistenceRequired();});
                }
                setting(test,colony,"growth.enabled","true");quiet(scene);var action=supply(scene);
                test.assertTrue(demand(scene) && receipt(scene).getInt("worker")==actor.getCitizenData().getId()
                    && receipt(scene).getInt("cuts")==0,"The real unpaid native bill must select the original actor: "+action);
                // Declared first-process transaction setup only. No actor is
                // repositioned, recreated or assigned cargo after native load.
                positionForSetup(actor,entrance);positionForSetup(helper,entrance.east());
                for(int paid=1;paid<=3;paid++){
                    test.assertTrue(level.getBlockState(cuts.get(paid-1)).is(Blocks.STONE),"The next actual cut must still be unpaid terrain");
                    action=paid==1?prospect(scene):supply(scene);
                    assertPaid(scene,paid,action);
                }
                helper.getCitizenData().setPaused(false);
                assertSupportRefusal(scene,"before native save");checkpoint(scene);
            }catch(Throwable failure){throw problem(failure);}
        });
    }

    private static void checkpoint(Scene s)throws Exception {
        var batch=s.actor().getPersistentData().getCompound(BATCH);var data=receipt(s);
        s.test().assertTrue(data.getString("phase").equals("active") && data.getLong("lastCut")==s.next().asLong()
            && s.cuts().stream().allMatch(s.level()::isEmptyBlock) && batch.getInt("firstCut")==1 && batch.getInt("lastCut")==3
            && batch.getUUID("entity").equals(s.actor().getUUID()) && count(s.rack().getInventory(),Items.COBBLESTONE)==16,
            "The checkpoint must contain three real paid cuts and the unconsumed original witness before any Hall return");
        holdCitizens=true;
        var saved=new CompoundTag();saved.putUUID("boot",BOOT);saved.putLong("jvmStart",java.lang.management.ManagementFactory.getRuntimeMXBean().getStartTime());
        saved.putLong("time",s.level().getGameTime());saved.putInt("colony",s.colony().getID());saved.putLong("hall",s.hall().getID().asLong());
        saved.putLong("builder",s.builder().getID().asLong());saved.putInt("order",s.order().getID());
        saved.putLong("project",s.order().getLocation().asLong());saved.putInt("targetLevel",s.order().getTargetLevel());
        saved.putInt("actor",s.actor().getCitizenData().getId());saved.putInt("helper",s.helper().getCitizenData().getId());
        saved.putUUID("actorEntity",s.actor().getUUID());saved.putUUID("helperEntity",s.helper().getUUID());
        saved.putLong("entrance",s.entrance().asLong());saved.putLong("next",s.next().asLong());saved.putLong("support",s.support().asLong());
        saved.putDouble("x",s.actor().getX());saved.putDouble("y",s.actor().getY());saved.putDouble("z",s.actor().getZ());
        saved.put("receipt",data.copy());saved.put("batch",batch.copy());saved.put("inventories",inventories(s.colony(),s.level()));
        saved.put("roster",roster(s.colony()));saved.putString("cargo",s.actor().getPersistentData().getString(CARGO));
        saved.putInt("cargoCount",s.actor().getPersistentData().getInt(CARGO_COUNT));saved.putLongArray("supports",supports(s).stream().sorted().mapToLong(BlockPos::asLong).toArray());
        NbtIo.writeCompressed(saved,CHECKPOINT);s.colony().getRequestManager().markDirty();s.colony().markDirty();s.rack().setChanged();
        var facts=facts(s,"prepared");facts.put("witnessFirstCut",1);facts.put("witnessLastCut",3);facts.put("normalShutdownRequired",true);
        writeFacts("prepared",facts);
        System.out.println("[prospecting-restart] PREPARED boot="+BOOT+" original="+s.actor().getUUID()+" cuts3 wear3 cargo3 Hall16; normal world save follows");
        s.test().succeed(); // Do not delete the colony, clear cargo, replace a bill, or inject a phase.
    }

    private static void awaitNativeLoad(GameTestHelper test,Colony colony,FakePlayer owner,List<ChunkPos> forced,int polls){
        try{
            var level=test.getLevel();colony.getPackageManager().getCloseSubscribers().add(owner);
            if(colony.getCitizenManager().getCitizens().stream().anyMatch(person->person.getEntity().isEmpty())
                || actorHeldTicks==0 || heldCitizenTicks==0 || !level.isPositionEntityTicking(BlockPos.of(SAVED.getLong("hall")))){
                test.assertTrue(polls<1200,"Every original native citizen must register without replacement or reconstruction");
                test.runAfterDelay(1,()->awaitNativeLoad(test,colony,owner,forced,polls+1));return;
            }
            var actor=citizen(colony,SAVED.getInt("actor")).getEntity().orElseThrow();
            var helper=citizen(colony,SAVED.getInt("helper")).getEntity().orElseThrow();
            var hall=colony.getServerBuildingManager().getTownHall();
            var builder=(BuildingBuilder)colony.getServerBuildingManager().getBuilding(BlockPos.of(SAVED.getLong("builder")));
            var rack=(TileEntityRack)level.getBlockEntity(hall.getID());
            var entrance=BlockPos.of(SAVED.getLong("entrance"));var next=BlockPos.of(SAVED.getLong("next"));
            var scene=new Scene(test,level,colony,owner,hall,builder,rack,actor,helper,(WorkOrderBuilding)builder.getWorkOrder(),
                entrance,next,BlockPos.of(SAVED.getLong("support")),List.of(next.above(2),next.above(),next),forced);
            test.assertTrue(hall.getID().asLong()==SAVED.getLong("hall") && roster(colony).equals(SAVED.getCompound("roster")),
                "The same native citizen ids, entity UUIDs, jobs, workplaces and paused Builder must load");
            test.assertTrue(inventories(colony,level).equals(SAVED.getCompound("inventories")),
                "Every original real citizen and building stack must survive native world loading exactly");
            test.assertTrue(receipt(scene).equals(SAVED.getCompound("receipt")),"The complete durable paid episode must load without budget, owner or geometry changes");
            test.assertTrue(firstActorData!=null && firstActorData.getCompound(BATCH).equals(SAVED.getCompound("batch"))
                && firstActorData.getString(CARGO).equals(SAVED.getString("cargo")) && firstActorData.getInt(CARGO_COUNT)==3,
                "Native entity loading must preserve the exact witness and paid cargo identity before any new review");
            test.assertTrue(actor.getPersistentData().getCompound(BATCH).equals(SAVED.getCompound("batch")),
                "The comparison boundary must still hold the genuine saved witness, without rebuilding or resetting its age");
            test.assertTrue(firstPosition!=null && firstPosition.distanceTo(new Vec3(SAVED.getDouble("x"),SAVED.getDouble("y"),SAVED.getDouble("z")))<1e-7
                && lastPosition!=null && actor.position().distanceTo(lastPosition)<1e-7 && registrationMax<1.5,
                "The actual saved pose and continuously observed native registration physics must load without repositioning");
            test.assertTrue(java.util.Arrays.equals(supports(scene).stream().sorted().mapToLong(BlockPos::asLong).toArray(),SAVED.getLongArray("supports"))
                && scene.cuts().stream().allMatch(level::isEmptyBlock) && level.getBlockState(scene.support()).is(Blocks.STONE),
                "The new JVM must derive the same real opened stair from the durable receipt and actual terrain");
            nativeOrder(scene);
            test.assertTrue(builder.getNeededResources().isEmpty() && !demand(scene),
                "The native resource map is rebuilt after loading: missing demand must remain withdrawn, never reinserted by the fixture");
            assertPaid(scene,3,"actual native reload");assertSupportRefusal(scene,"after native load with withdrawn demand");
            var loaded=new CompoundTag();loaded.put("receipt",receipt(scene).copy());loaded.put("batch",actor.getPersistentData().getCompound(BATCH).copy());
            loaded.put("inventories",inventories(colony,level));loaded.put("roster",roster(colony));loaded.put("firstActorData",firstActorData.copy());
            loaded.putLong("registrationTicks",registrationTicks);loaded.putDouble("registrationWalk",registrationWalk);loaded.putDouble("registrationMaxStep",registrationMax);
            NbtIo.writeCompressed(loaded,Path.of("prospecting-restart-loaded.nbt"));
            var facts=facts(scene,"loaded");facts.put("previousBoot",SAVED.getUUID("boot").toString());facts.put("restoredTime",restoredTime);
            facts.put("witnessAge",level.getGameTime()-actor.getPersistentData().getCompound(BATCH).getLong("startedAt"));
            facts.put("registrationTicks",registrationTicks);facts.put("registrationWalk",registrationWalk);facts.put("registrationMaxStep",registrationMax);
            facts.put("exactInventories",true);facts.put("exactReceipt",true);facts.put("exactWitness",true);facts.put("exactOriginalRoster",true);
            facts.put("billReinserted",false);facts.put("liveDemand",false);facts.put("supportRefusedWithoutCharge",true);writeFacts("loaded",facts);
            holdCitizens=false;actor.setNoAi(false);returnPhysically(scene);
        }catch(Throwable failure){throw problem(failure);}
    }

    private static void returnPhysically(Scene s)throws Exception {
        quiet(s);var action=supply(s);
        s.test().assertTrue(!demand(s) && !s.actor().getPersistentData().contains(BATCH),
            "Ordinary dispatch must close the saved batch and retain paid cargo when no live bill authorizes more work: "+action);
        var audit=FoundingMovementAudit.start(s.test(),s.colony(),true,"prospecting-process-restart-return");
        var previous=new Vec3[]{s.actor().position()};var walked=new double[]{0};var maximum=new double[]{0};var ticks=new int[]{0};
        audit.onObservedTick(observed->{
            try{
                s.colony().getPackageManager().getCloseSubscribers().add(s.owner());
                double step=previous[0].distanceTo(s.actor().position());walked[0]+=step;maximum[0]=Math.max(maximum[0],step);previous[0]=s.actor().position();
                if(ticks[0]%20==0){quiet(s);supply(s);}
                s.test().assertTrue(!demand(s) && s.builder().getNeededResources().isEmpty() && !s.actor().getPersistentData().contains(BATCH)
                    && receipt(s).getInt("cuts")==3 && receipt(s).getInt("lifetimeCuts")==3 && receipt(s).getInt("episode")==0
                    && receipt(s).getInt("heading")==0 && receipt(s).getInt("segment")==0 && pick(s.actor()).getDamageValue()==3
                    && count(s.actor().getCitizenData().getInventory(),Items.COBBLESTONE)+count(s.rack().getInventory(),Items.COBBLESTONE)==19
                    && count(s.helper().getCitizenData().getInventory(),Items.COBBLESTONE)==0 && pick(s.helper()).getDamageValue()==0
                    && s.cuts().stream().allMatch(s.level()::isEmptyBlock) && s.level().getBlockState(s.support()).is(Blocks.STONE)
                    && s.level().getBlockState(s.entrance().north(2).below()).is(Blocks.STONE) && supports(s).contains(s.support()),
                    "The real post-restart return must conserve the three paid drops, tool wear and stair without new cuts, bill injection or budget renewal");
                nativeOrder(s);
                if(!s.actor().getPersistentData().contains(CARGO)){
                    s.test().assertTrue(count(s.actor().getCitizenData().getInventory(),Items.COBBLESTONE)==0
                        && count(s.rack().getInventory(),Items.COBBLESTONE)==19 && walked[0]>8
                        && (boolean)method("HutRecipeProcurement","inReach",ServerLevel.class,AbstractEntityCitizen.class,BlockPos.class)
                            .invoke(null,s.level(),s.actor(),s.hall().getID()),
                        "Only the original actor's real walk and native Hall interaction may deliver its saved paid load");
                    audit.finish();var result=facts(s,"completed");result.put("previousBoot",SAVED.getUUID("boot").toString());
                    result.put("walked",walked[0]);result.put("maximumStep",maximum[0]);result.put("observedTicks",ticks[0]);
                    result.put("billReinserted",false);result.put("newCutsAfterLoad",0);result.put("delivered",3);result.put("supportRetained",true);
                    writeFacts("completed",result);
                    System.out.println("[prospecting-restart] PASS boot="+BOOT+" previous="+SAVED.getUUID("boot")+" original="+s.actor().getUUID()
                        +" cuts3 wear3 cargo0 Hall19 noNewCuts=true supportIntact=true walked="+walked[0]+" ticks="+ticks[0]);
                    s.test().succeed();return;
                }
                s.test().assertTrue(++ticks[0]<3000,"The same loaded carrier must physically return its already-paid batch: "+receipt(s));
            }catch(Throwable failure){audit.finish();throw problem(failure);}
        });
    }

    private static void assertSupportRefusal(Scene s,String context)throws Exception {
        s.test().assertTrue(supports(s).contains(s.support()) && proof(s,s.next())!=null
            && (boolean)method("HutRecipeProcurement","inReach",ServerLevel.class,AbstractEntityCitizen.class,BlockPos.class)
                .invoke(null,s.level(),s.helper(),s.support())
            && method("FoundingQuarryAccess","afterRemovalActive",ServerLevel.class,IBuilding.class,AbstractEntityCitizen.class,BlockPos.class)
                .invoke(null,s.level(),s.hall(),s.helper(),s.support())!=null,
            "The protected source must otherwise have a real active uphill return and opened stair: "+context);
        var before=receipt(s).copy();var inventoryBefore=inventory(s.level(),s.helper().getCitizenData().getInventory());
        var raw=Class.forName("com.backwards.colonyautopilot.FoundingTimber$Raw");
        var stone=java.util.Arrays.stream(raw.getEnumConstants()).filter(value->((Enum<?>)value).name().equals("STONE")).findFirst().orElseThrow();
        var action=(String)method("FoundingTimber","gather",IColony.class,ServerLevel.class,IBuilding.class,TileEntityRack.class,
            AbstractEntityCitizen.class,raw,ItemStack.class,boolean.class,BlockPos.class)
            .invoke(null,s.colony(),s.level(),s.hall(),s.rack(),s.helper(),stone,ItemStack.EMPTY,true,s.support());
        s.test().assertTrue(s.level().getBlockState(s.support()).is(Blocks.STONE) && before.equals(receipt(s))
            && inventoryBefore.equals(inventory(s.level(),s.helper().getCitizenData().getInventory())) && !s.helper().getPersistentData().contains(CARGO)
            && pick(s.helper()).getDamageValue()==0 && proof(s,s.next())!=null,
            "Independent native stone gathering must refuse the actual paid stair without damage, cargo or receipt change: "+context+" "+action);
    }

    private static void assertPaid(Scene s,int cuts,String action){
        s.test().assertTrue(receipt(s).getInt("cuts")==cuts && receipt(s).getInt("lifetimeCuts")==cuts
            && receipt(s).getInt("worker")==s.actor().getCitizenData().getId() && receipt(s).getInt("heading")==0
            && receipt(s).getInt("segment")==0 && receipt(s).getInt("episode")==0 && pick(s.actor()).getDamageValue()==cuts
            && count(s.actor().getCitizenData().getInventory(),Items.COBBLESTONE)==cuts
            && s.actor().getPersistentData().getString(CARGO).equals("minecraft:cobblestone")
            && s.actor().getPersistentData().getInt(CARGO_COUNT)==cuts,
            "Every claimed payment must be one real terrain cut, drop and tool use on the original owner: "+action);
        nativeOrder(s);
    }
    private static void nativeOrder(Scene s){s.test().assertTrue(s.builder().getWorkOrder()==s.order()
        && s.colony().getWorkManager().getWorkOrder(s.order().getID())==s.order() && s.order().getClaimedBy().equals(s.builder().getID())
        && s.actor().getCitizenData().getEntity().orElseThrow()==s.actor() && s.helper().getCitizenData().getEntity().orElseThrow()==s.helper()
        && s.actor().getCitizenData().getJob()==null && s.helper().getCitizenData().getJob()==null
        && (SAVED.isEmpty() || s.order().getID()==SAVED.getInt("order") && s.order().getLocation().asLong()==SAVED.getLong("project")
            && s.order().getTargetLevel()==SAVED.getInt("targetLevel") && s.actor().getUUID().equals(SAVED.getUUID("actorEntity"))
            && s.helper().getUUID().equals(SAVED.getUUID("helperEntity"))),
        "The actual original native adults, jobs and claimed Builder order must retain identity");}
    private static CompoundTag inventory(ServerLevel level,IItemHandler bag){var result=new CompoundTag();result.putInt("slots",bag.getSlots());var stacks=new ListTag();
        for(int slot=0;slot<bag.getSlots();slot++){stacks.add(bag.getStackInSlot(slot).saveOptional(level.registryAccess()));}result.put("stacks",stacks);return result;}
    private static CompoundTag inventories(IColony colony,ServerLevel level){var result=new CompoundTag();
        for(var person:colony.getCitizenManager().getCitizens()){result.put("citizen:"+person.getId(),inventory(level,person.getInventory()));}
        for(var building:colony.getServerBuildingManager().getBuildings().values()){
            if(level.getBlockEntity(building.getID()) instanceof TileEntityRack rack){result.put("rack:"+building.getID().asLong(),inventory(level,rack.getInventory()));}}
        return result;}
    private static CompoundTag roster(IColony colony){var result=new CompoundTag();
        for(var person:colony.getCitizenManager().getCitizens()){
            var row=new CompoundTag();row.putUUID("entity",person.getEntity().orElseThrow().getUUID());
            row.putString("job",person.getJob()==null?"":person.getJob().getClass().getName());row.putBoolean("paused",person.isPaused());
            if(person.getWorkBuilding()!=null){row.putLong("workplace",person.getWorkBuilding().getID().asLong());}result.put(Integer.toString(person.getId()),row);}
        return result;}
    private static Map<String,Object> facts(Scene s,String stage){var facts=new LinkedHashMap<String,Object>();facts.put("stage",stage);facts.put("boot",BOOT.toString());
        facts.put("jvmStart",java.lang.management.ManagementFactory.getRuntimeMXBean().getStartTime());facts.put("gameTime",s.level().getGameTime());
        facts.put("colony",s.colony().getID());facts.put("actor",s.actor().getCitizenData().getId());facts.put("entity",s.actor().getUUID().toString());
        facts.put("order",s.order().getID());facts.put("phase",receipt(s).getString("phase"));facts.put("cuts",receipt(s).getInt("cuts"));
        facts.put("lifetimeCuts",receipt(s).getInt("lifetimeCuts"));facts.put("pickWear",pick(s.actor()).getDamageValue());
        facts.put("carried",count(s.actor().getCitizenData().getInventory(),Items.COBBLESTONE));facts.put("hall",count(s.rack().getInventory(),Items.COBBLESTONE));return facts;}
    private static void writeFacts(String stage,Map<String,Object> facts)throws Exception {
        Files.writeString(Path.of("prospecting-restart-"+stage+".json"),new com.google.gson.GsonBuilder().setPrettyPrinting().create().toJson(facts)+"\n");}
    private static List<ChunkPos> forceDomain(ServerLevel level,BlockPos at){var forced=new ArrayList<ChunkPos>();
        for(int x=(at.getX()-48)>>4;x<=(at.getX()+48)>>4;x++){for(int z=(at.getZ()-48)>>4;z<=(at.getZ()+48)>>4;z++){
            level.getChunk(x,z);level.setChunkForced(x,z,true);forced.add(new ChunkPos(x,z));}}return List.copyOf(forced);}
    private static AbstractEntityCitizen adult(Colony colony,ServerLevel level,BlockPos at,Item tool){var person=colony.getCitizenManager().createAndRegisterCivilianData();
        colony.getCitizenManager().spawnOrCreateCivilian(person,level,List.of(at),true);var actor=person.getEntity().orElseThrow();
        clear(person.getInventory());person.setSaturation(20);person.getInventory().setStackInSlot(0,new ItemStack(tool));
        actor.setNoAi(true);actor.setPersistenceRequired();((EntityCitizen)actor).getCitizenAI().setTickRate(0);return actor;}
    private static void positionForSetup(AbstractEntityCitizen actor,BlockPos at){actor.setPos(Vec3.atBottomCenterOf(at));actor.setDeltaMovement(Vec3.ZERO);actor.setOnGround(true);}
    private static ICitizenData citizen(IColony colony,int id){return colony.getCitizenManager().getCitizens().stream().filter(person->person.getId()==id).findFirst().orElseThrow();}
    private static CompoundTag receipt(Scene s){return s.rack().getPersistentData().getCompound(RECEIPT);}
    @SuppressWarnings("unchecked") private static Set<BlockPos> supports(Scene s)throws Exception{return (Set<BlockPos>)method("FoundingProspecting","paidStairSupports",IBuilding.class,TileEntityRack.class).invoke(null,s.hall(),s.rack());}
    private static Object proof(Scene s,BlockPos at)throws Exception{return method("FoundingQuarryAccess","fromStand",IColony.class,ServerLevel.class,IBuilding.class,BlockPos.class).invoke(null,s.colony(),s.level(),s.hall(),at);}
    private static boolean demand(Scene s)throws Exception{return (boolean)method("HutRecipeProcurement","prospectingDemandCurrent",IColony.class,ServerLevel.class,IBuilding.class,TileEntityRack.class).invoke(null,s.colony(),s.level(),s.hall(),s.rack());}
    private static String supply(Scene s)throws Exception{return (String)method("HutRecipeProcurement","supplyFirstBuilder",IColony.class,ServerLevel.class).invoke(null,s.colony(),s.level());}
    private static String prospect(Scene s)throws Exception{return (String)method("FoundingProspecting","review",IColony.class,ServerLevel.class,IBuilding.class,TileEntityRack.class,AbstractEntityCitizen.class).invoke(null,s.colony(),s.level(),s.hall(),s.rack(),s.actor());}
    private static void quiet(Scene s){for(var key:List.of("colonyautopilot:next_forage","colonyautopilot:next_specialist_tools","colonyautopilot:next_paid_field")){s.rack().getPersistentData().putLong(key,s.level().getGameTime()+80);}}
    private static ItemStack pick(AbstractEntityCitizen actor){return actor.getCitizenData().getInventory().getStackInSlot(0);}
    private static void clear(IItemHandlerModifiable bag){for(int slot=0;slot<bag.getSlots();slot++){bag.setStackInSlot(slot,ItemStack.EMPTY);}}
    private static int count(IItemHandler bag,Item item){int count=0;for(int slot=0;slot<bag.getSlots();slot++){if(bag.getStackInSlot(slot).is(item)){count+=bag.getStackInSlot(slot).getCount();}}return count;}
    private static Method method(String owner,String name,Class<?>...types)throws Exception{var method=Class.forName("com.backwards.colonyautopilot."+owner).getDeclaredMethod(name,types);method.setAccessible(true);return method;}
    private static void setting(GameTestHelper test,IColony colony,String key,String value){test.assertTrue(ColonySettings.set(colony,ColonySettings.key(key),value,"GameTest",false)==null,"Invalid fixture setting "+key);}
    private static RuntimeException problem(Throwable failure){com.mojang.logging.LogUtils.getLogger().error("PROSPECTING RESTART fixture failure",failure);
        while(failure.getCause()!=null && failure.getCause()!=failure){failure=failure.getCause();}return failure instanceof RuntimeException runtime?runtime:new IllegalStateException(failure);}
}
