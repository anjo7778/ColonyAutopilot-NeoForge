// GPL-3.0. Declared finite terrain and transaction positions; no natural walking or ore-discovery claim.
package fixture;

import com.backwards.colonyautopilot.ColonySettings;
import com.ldtteam.structurize.storage.StructurePacks;
import com.minecolonies.api.blocks.ModBlocks;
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
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.IItemHandlerModifiable;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

@GameTestHolder("colonyautopilot_prospecting_support")
@PrefixGameTestTemplate(false)
public final class FoundingProspectingSupportGameTest {
    private static final String RECEIPT="colonyautopilot:founding_iron_prospect";
    private static final String CARGO="colonyautopilot:founding_log";
    private record Scene(GameTestHelper test,ServerLevel level,Colony colony,FakePlayer owner,IBuilding hall,
        BuildingBuilder builder,TileEntityRack rack,AbstractEntityCitizen actor,AbstractEntityCitizen helper,
        WorkOrderBuilding order,BlockPos entrance,BlockPos next,BlockPos support,List<BlockPos> cuts,List<ChunkPos> forced) {}

    @GameTest(template="colony",batch="prospecting_support_prefix",timeoutTicks=700)
    public static void independentStoneCannotRemoveThePaidNextOrAdvancedStairSupport(GameTestHelper test)throws Exception {
        start(test,0);
    }

    @GameTest(template="colony",batch="prospecting_support_settlement",timeoutTicks=700)
    public static void paidStairSurvivesReloadAndWithdrawnDemandUntilItsRealOwnerSettles(GameTestHelper test)throws Exception {
        start(test,1);
    }

    @GameTest(template="colony",batch="prospecting_support_callback",timeoutTicks=700)
    public static void aRealFirstCutDuringTheNativeBreakEventProtectsItsNewStairSupport(GameTestHelper test)throws Exception {
        start(test,2);
    }

    private static void start(GameTestHelper test,int kind)throws Exception {
        var level=test.getLevel();var at=test.absolutePos(new BlockPos(68000+kind*512,80,48));
        var forced=new ArrayList<ChunkPos>();
        for(int x=(at.getX()-48)>>4;x<=(at.getX()+48)>>4;x++){
            for(int z=(at.getZ()-48)>>4;z<=(at.getZ()+48)>>4;z++){
                level.getChunk(x,z);level.setChunkForced(x,z,true);forced.add(new ChunkPos(x,z));
            }
        }
        if(StructurePacks.getStructurePack("Caledonia")==null || !level.isPositionEntityTicking(at)){
            test.runAfterDelay(5,()->{try{start(test,kind);}catch(Throwable failure){throw problem(failure);}});return;
        }
        var owner=FakePlayerFactory.get(level,new GameProfile(UUID.randomUUID(),"PaidStairSupport"));
        owner.setPos(Vec3.atBottomCenterOf(at));owner.setInvulnerable(true);level.addNewPlayer(owner);
        var colony=(Colony)IColonyManager.getInstance().createColony(level,at,owner,"Keep the paid stair","Caledonia");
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
        // Only a declared zero-cut entrance is imported. Native bill admission,
        // all cuts, their drops/tool wear and every later phase are real calls.
        var entrance=at.west(14);var legacy=new CompoundTag();legacy.putLong("entrance",entrance.asLong());
        legacy.putInt("heading",0);legacy.putInt("segment",0);legacy.putInt("cuts",0);legacy.putInt("maxCutsGlobal",144);
        rack.getPersistentData().put(RECEIPT,legacy);
        var next=entrance.north().below();var cuts=List.of(next.above(2),next.above(),next);
        for(var pos:cuts){level.setBlockAndUpdate(pos,Blocks.STONE.defaultBlockState());}
        var support=next.below();level.setBlockAndUpdate(support,Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(support.below(),Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(entrance.below(),Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(entrance.below(2),Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(entrance.east(2).below(),Blocks.STONE.defaultBlockState());
        // An exposed body of the following clearance permits one genuine
        // continuation from the protected stand after the refusal control.
        level.setBlockAndUpdate(entrance.north(2).below(),Blocks.STONE.defaultBlockState());
        var scene=new Scene(test,level,colony,owner,hall,builder,rack,actor,helper,order,entrance,next,support,cuts,List.copyOf(forced));
        test.runAfterDelay(20,()->{
            try{
                for(var citizen:colony.getCitizenManager().getCitizens()){
                    citizen.setPaused(citizen!=actor.getCitizenData());
                    citizen.getEntity().ifPresent(entity->{entity.setNoAi(true);entity.setPersistenceRequired();});
                }
                setting(test,colony,"growth.enabled","true");quiet(scene);var action=supply(scene);
                test.assertTrue(demand(scene) && receipt(scene).getInt("worker")==actor.getCitizenData().getId()
                    && receipt(scene).getInt("cuts")==0,"The real native Rack bill must admit only the original unpaid prospector: "+action);
                position(actor,entrance);helper.getCitizenData().setPaused(false);position(helper,entrance.east());
                if(kind==2){callback(scene);}
                else{
                    for(int paid=1;paid<=3;paid++){
                        test.assertTrue(!level.isEmptyBlock(cuts.get(paid-1)) && receipt(scene).getInt("cuts")==paid-1,
                            "No scheduler or synthetic receipt may pay the next clearance before this actual call");
                        action=prospect(scene);paid(scene,paid,action);
                    }
                    if(kind==0){prefix(scene);}else{settlement(scene);}
                }
                test.succeed();
            }catch(Throwable failure){throw problem(failure);}
            finally{cleanup(scene);}
        });
    }

    private static void prefix(Scene s)throws Exception {
        s.test().assertTrue(receipt(s).getInt("segment")==0 && receipt(s).getLong("lastCut")==s.next().asLong(),
            "The first support control must precede the cursor advance, immediately after the real feet cut");
        held(s,"the actually paid next feet cell before cursor advancement");
        deliver(s,s.actor(),3,19);
        position(s.actor(),s.entrance());var action=prospect(s);
        s.test().assertTrue(receipt(s).getInt("segment")==1 && receipt(s).getInt("cuts")==3,
            "Only an actual production review may advance to the already opened standing cell: "+action);
        held(s,"the saved opened prefix after cursor advancement");
        var before=receipt(s).copy();position(s.helper(),s.entrance().east());
        action=stone(s,s.entrance().east(2).below());
        s.test().assertTrue(action.startsWith("founding adult gathered") && count(s.helper().getCitizenData().getInventory(),Items.COBBLESTONE)==1
            && pick(s.helper()).getDamageValue()==1 && before.equals(receipt(s)) && proof(s,s.next())!=null,
            "An independent ordinary stone source must still pay its real drop without stealing the paid stair or owner: "+action);
        position(s.actor(),s.next());action=prospect(s);
        s.test().assertTrue(receipt(s).getInt("cuts")==4 && receipt(s).getInt("lifetimeCuts")==4
            && receipt(s).getInt("segment")==1 && pick(s.actor()).getDamageValue()==4
            && count(s.actor().getCitizenData().getInventory(),Items.COBBLESTONE)==1
            && s.level().isEmptyBlock(s.entrance().north(2).below()),
            "Preserving the support must leave the original prospector's next legitimate paid clearance available: "+action);
        nativeOrder(s);
        System.out.println("[paid-stair-support] pending-next and advanced-prefix held; independent1cobble/1wear; original4realcuts/4wear; same native order and actors");
    }

    private static void settlement(Scene s)throws Exception {
        deliver(s,s.actor(),3,19);
        var genuine=receipt(s).copy();var bytes=new ByteArrayOutputStream();
        NbtIo.write(genuine,new DataOutputStream(bytes));
        var reloaded=NbtIo.read(new DataInputStream(new ByteArrayInputStream(bytes.toByteArray())),NbtAccounter.unlimitedHeap());
        s.rack().getPersistentData().put(RECEIPT,reloaded);s.rack().setChanged();
        s.test().assertTrue(genuine.equals(receipt(s)),"The actual paid receipt must survive a binary NBT round trip; this is not a full server restart");
        s.builder().getModule(BuildingModules.BUILDING_RESOURCES).resetNeededResources();
        var action=prospect(s);
        s.test().assertTrue(!demand(s) && !receipt(s).contains("worker") && "active".equals(receipt(s).getString("phase"))
            && receipt(s).getInt("cuts")==3,"Withdrawn native demand may release unpaid ownership, not erase the actual paid geometry: "+action);
        held(s,"withdrawn demand and released unpaid owner after the NBT round trip");
        // This is an explicit accepted no-cut return, through the same
        // production transition as an exhausted episode; no phase is forged.
        method("ProspectingEpisodes","beginReturn",CompoundTag.class,String.class)
            .invoke(null,receipt(s),"fixture requests settlement of the real three-cut episode");
        held(s,"the accepted no-cut return before its actual settlement is observed");
        position(s.actor(),s.hall().getID().north(2));
        action=(String)method("FoundingProspecting","returnIfNeeded",IColony.class,ServerLevel.class,IBuilding.class,TileEntityRack.class,AbstractEntityCitizen.class)
            .invoke(null,s.colony(),s.level(),s.hall(),s.rack(),s.actor());
        s.test().assertTrue("settled".equals(receipt(s).getString("phase")) && receipt(s).getInt("returnedBy")==s.actor().getCitizenData().getId()
            && receipt(s).contains("returnObservedAt") && receipt(s).getInt("cuts")==3
            && count(s.rack().getInventory(),Items.COBBLESTONE)==19 && count(s.actor().getCitizenData().getInventory(),Items.COBBLESTONE)==0,
            "Only the original owner's actual native Hall delivery and observed return may settle and release the paid episode: "+action);
        excludedReceipts(s,genuine);
        position(s.helper(),s.entrance());action=stone(s,s.support());
        s.test().assertTrue(action.startsWith("founding adult gathered") && s.level().isEmptyBlock(s.support())
            && count(s.helper().getCitizenData().getInventory(),Items.COBBLESTONE)==1 && pick(s.helper()).getDamageValue()==1
            && "settled".equals(receipt(s).getString("phase")) && receipt(s).getInt("cuts")==3,
            "A genuinely settled old episode must not permanently reserve ordinary stone or create another prospecting payment: "+action);
        deliver(s,s.helper(),1,20);nativeOrder(s);
        System.out.println("[paid-stair-support] real3cut receipt survived binaryNBT/withdrawn owner/accepted return; actual original Hall settlement released1real ordinary stone; Hall20");
    }

    private static void excludedReceipts(Scene s,CompoundTag genuine)throws Exception {
        // Pure defensive-input checks use copies of the genuinely paid record;
        // they never replace live state, authorize a cut, or assert a payment.
        var opened=method("FoundingProspectingSupports","opened",CompoundTag.class,BlockPos.class);
        var live=(java.util.Set<?>)opened.invoke(null,genuine,s.hall().getID());
        s.test().assertTrue(live.contains(s.support()),"The genuine paid control must still identify its actual next-step support");
        s.test().assertTrue(((java.util.Set<?>)opened.invoke(null,receipt(s),s.hall().getID())).isEmpty(),
            "The actual native SETTLED receipt must create no reservation despite retaining paid history");
        var invalid=new ArrayList<CompoundTag>();
        var changed=genuine.copy();changed.putLong("surveyAnchor",s.hall().getID().east().asLong());invalid.add(changed);
        changed=genuine.copy();changed.putInt("schema",99);invalid.add(changed);
        changed=genuine.copy();changed.putInt("lifetimeCuts",0);invalid.add(changed);
        changed=genuine.copy();changed.putString("lastCut","not a paid block coordinate");invalid.add(changed);
        changed=genuine.copy();changed.remove("lastCutAt");invalid.add(changed);
        changed=genuine.copy();changed.putInt("cuts",0);changed.putInt("lifetimeCuts",0);invalid.add(changed);
        for(var data:invalid){s.test().assertTrue(((java.util.Set<?>)opened.invoke(null,data,s.hall().getID())).isEmpty(),
            "A mismatched, invalid or unpaid saved record must not invent an independent terrain reservation");}
    }

    private static void callback(Scene s)throws Exception {
        var source=s.entrance().below();
        s.test().assertTrue(receipt(s).getInt("cuts")==0 && afterRemoval(s,s.helper(),source)!=null,
            "The callback control starts with no paid reservation and a real uphill helper return proof");
        int[] events={0};String[] paidAction={null};
        Consumer<BlockEvent.BreakEvent> listener=event->{
            if(event.getLevel()!=s.level() || !event.getPos().equals(source)){return;}
            events[0]++;
            try{paidAction[0]=prospect(s);paid(s,1,paidAction[0]);}
            catch(Exception failure){throw problem(failure);}
        };
        NeoForge.EVENT_BUS.addListener(listener);
        String action;
        try{action=stone(s,source);}finally{NeoForge.EVENT_BUS.unregister(listener);}
        s.test().assertTrue(events[0]==1 && receipt(s).getInt("cuts")==1 && s.level().isEmptyBlock(s.cuts().getFirst()),
            "The native BreakEvent must actually pay the first prospecting cut in its callback before the older source transaction resumes: "+paidAction[0]);
        s.test().assertTrue(s.level().getBlockState(source).is(Blocks.STONE) && pick(s.helper()).getDamageValue()==0
            && count(s.helper().getCitizenData().getInventory(),Items.COBBLESTONE)==0 && !s.helper().getPersistentData().contains(CARGO)
            && proof(s,s.entrance())!=null,
            "A real paid stair appearing inside the native BreakEvent must stop the older independent cut before it removes that support: "+action);
        nativeOrder(s);
        System.out.println("[paid-stair-support] native BreakEvent1 paid original cut1; stale helper source blocked after callback; helper0cargo/0wear; original support intact");
    }

    private static void held(Scene s,String reason)throws Exception {
        position(s.helper(),s.entrance());
        s.test().assertTrue(s.level().getBlockState(s.support()).is(Blocks.STONE) && proof(s,s.next())!=null
            && afterRemoval(s,s.helper(),s.support())!=null && count(s.helper().getCitizenData().getInventory(),Items.COBBLESTONE)==0,
            "The support refusal needs real intact frontier access and an independently valid uphill worker return for "+reason);
        var before=receipt(s).copy();int wear=pick(s.helper()).getDamageValue();var action=stone(s,s.support());
        s.test().assertTrue(s.level().getBlockState(s.support()).is(Blocks.STONE) && proof(s,s.next())!=null
            && count(s.helper().getCitizenData().getInventory(),Items.COBBLESTONE)==0 && pick(s.helper()).getDamageValue()==wear
            && !s.helper().getPersistentData().contains(CARGO) && before.equals(receipt(s)),
            "Independent raw gathering must preserve the actually paid prospecting stair support and original receipt for "+reason+": "+action);
        nativeOrder(s);
    }

    private static void deliver(Scene s,AbstractEntityCitizen actor,int cargo,int hallTotal)throws Exception {
        s.test().assertTrue(count(actor.getCitizenData().getInventory(),Items.COBBLESTONE)==cargo && actor.getPersistentData().contains(CARGO),
            "The Hall transaction may only deliver the exact previously paid physical cargo");
        // This fixture tests transaction and ownership scope. The position is
        // declared setup; existing batch/return fixtures audit actual walking.
        position(actor,s.hall().getID().north(2));
        var action=(String)method("FoundingTimber","review",IColony.class,ServerLevel.class,IBuilding.class,TileEntityRack.class,AbstractEntityCitizen.class)
            .invoke(null,s.colony(),s.level(),s.hall(),s.rack(),actor);
        s.test().assertTrue(count(actor.getCitizenData().getInventory(),Items.COBBLESTONE)==0 && !actor.getPersistentData().contains(CARGO)
            && count(s.rack().getInventory(),Items.COBBLESTONE)==hallTotal,
            "Native Hall extraction/insertion must conserve the real paid cargo: "+action);
    }

    private static void paid(Scene s,int cuts,String action){
        s.test().assertTrue(receipt(s).getInt("cuts")==cuts && receipt(s).getInt("lifetimeCuts")==cuts
            && receipt(s).getInt("worker")==s.actor().getCitizenData().getId() && receipt(s).getInt("segment")==0
            && pick(s.actor()).getDamageValue()==cuts && count(s.actor().getCitizenData().getInventory(),Items.COBBLESTONE)==cuts
            && s.actor().getPersistentData().getString(CARGO).equals("minecraft:cobblestone")
            && s.actor().getPersistentData().getInt("colonyautopilot:founding_cargo_count")==cuts,
            "Every admitted clearance must pay exactly one real drop/tool use on the original actor without synthetic counters: "+action);
        nativeOrder(s);
    }

    private static AbstractEntityCitizen adult(Colony colony,ServerLevel level,BlockPos at,Item pick){
        var person=colony.getCitizenManager().createAndRegisterCivilianData();
        colony.getCitizenManager().spawnOrCreateCivilian(person,level,List.of(at),true);
        var actor=person.getEntity().orElseThrow();clear(person.getInventory());person.setSaturation(20);
        person.getInventory().setStackInSlot(0,new ItemStack(pick));
        actor.setNoAi(true);actor.setPersistenceRequired();((EntityCitizen)actor).getCitizenAI().setTickRate(0);return actor;
    }
    private static void position(AbstractEntityCitizen actor,BlockPos at){actor.setPos(Vec3.atBottomCenterOf(at));actor.setDeltaMovement(Vec3.ZERO);actor.setOnGround(true);}
    private static void nativeOrder(Scene s){s.test().assertTrue(s.builder().getWorkOrder()==s.order()
        && s.colony().getWorkManager().getWorkOrder(s.order().getID())==s.order()
        && s.actor().getCitizenData().getEntity().orElseThrow()==s.actor() && s.helper().getCitizenData().getEntity().orElseThrow()==s.helper()
        && s.actor().getCitizenData().getJob()==null && s.helper().getCitizenData().getJob()==null,
        "Both original native adults and the exact claimed Builder order must retain their identity");}
    private static void quiet(Scene s){for(var key:List.of("colonyautopilot:next_forage","colonyautopilot:next_specialist_tools","colonyautopilot:next_paid_field")){
        s.rack().getPersistentData().putLong(key,s.level().getGameTime()+80);}}
    private static String supply(Scene s)throws Exception{return (String)method("HutRecipeProcurement","supplyFirstBuilder",IColony.class,ServerLevel.class).invoke(null,s.colony(),s.level());}
    private static String prospect(Scene s)throws Exception{return (String)method("FoundingProspecting","review",IColony.class,ServerLevel.class,IBuilding.class,TileEntityRack.class,AbstractEntityCitizen.class)
        .invoke(null,s.colony(),s.level(),s.hall(),s.rack(),s.actor());}
    private static boolean demand(Scene s)throws Exception{return (boolean)method("HutRecipeProcurement","prospectingDemandCurrent",IColony.class,ServerLevel.class,IBuilding.class,TileEntityRack.class)
        .invoke(null,s.colony(),s.level(),s.hall(),s.rack());}
    private static Object proof(Scene s,BlockPos at)throws Exception{return method("FoundingQuarryAccess","fromStand",IColony.class,ServerLevel.class,IBuilding.class,BlockPos.class)
        .invoke(null,s.colony(),s.level(),s.hall(),at);}
    private static Object afterRemoval(Scene s,AbstractEntityCitizen actor,BlockPos at)throws Exception{return method("FoundingQuarryAccess","afterRemovalActive",ServerLevel.class,IBuilding.class,AbstractEntityCitizen.class,BlockPos.class)
        .invoke(null,s.level(),s.hall(),actor,at);}
    @SuppressWarnings({"unchecked","rawtypes"})
    private static String stone(Scene s,BlockPos at)throws Exception{
        var raw=Class.forName("com.backwards.colonyautopilot.FoundingTimber$Raw");
        var value=Enum.valueOf((Class)raw,"STONE");
        return (String)method("FoundingTimber","gather",IColony.class,ServerLevel.class,IBuilding.class,TileEntityRack.class,
            AbstractEntityCitizen.class,raw,ItemStack.class,boolean.class,BlockPos.class)
            .invoke(null,s.colony(),s.level(),s.hall(),s.rack(),s.helper(),value,ItemStack.EMPTY,true,at);
    }
    private static CompoundTag receipt(Scene s){return s.rack().getPersistentData().getCompound(RECEIPT);}
    private static ItemStack pick(AbstractEntityCitizen actor){return actor.getCitizenData().getInventory().getStackInSlot(0);}
    private static void clear(IItemHandlerModifiable inventory){for(int slot=0;slot<inventory.getSlots();slot++){inventory.setStackInSlot(slot,ItemStack.EMPTY);}}
    private static int count(IItemHandler inventory,Item item){int count=0;for(int slot=0;slot<inventory.getSlots();slot++){
        var stack=inventory.getStackInSlot(slot);if(stack.is(item)){count+=stack.getCount();}}return count;}
    private static Method method(String type,String name,Class<?>...parameters)throws Exception{
        var result=Class.forName("com.backwards.colonyautopilot."+type).getDeclaredMethod(name,parameters);result.setAccessible(true);return result;}
    private static void setting(GameTestHelper test,Colony colony,String key,String value){test.assertTrue(
        ColonySettings.set(colony,ColonySettings.key(key),value,"GameTest",false)==null,"Fixture setting "+key+"="+value);}
    private static RuntimeException problem(Throwable failure){
        com.mojang.logging.LogUtils.getLogger().error("PAID STAIR SUPPORT fixture failure",failure);
        while(failure.getCause()!=null && failure.getCause()!=failure){failure=failure.getCause();}
        return failure instanceof RuntimeException runtime?runtime:new IllegalStateException(failure);
    }
    private static void cleanup(Scene s){IColonyManager.getInstance().deleteColonyByWorld(s.colony().getID(),false,s.level());s.owner().discard();
        for(var chunk:s.forced()){s.level().setChunkForced(chunk.x,chunk.z,false);}}
}
