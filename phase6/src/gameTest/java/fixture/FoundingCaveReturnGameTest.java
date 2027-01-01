// GPL-3.0. Declared finite cave geometry; not the cause of any historical natural-world failure.
package fixture;

import com.backwards.colonyautopilot.ColonySettings;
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
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestInfo;
import net.minecraft.gametest.framework.GameTestListener;
import net.minecraft.gametest.framework.GameTestRunner;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.items.IItemHandler;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/** The native movement/controller and paid transaction run; native minimal-AI and food clocks are held. */
@GameTestHolder("colonyautopilot_cave_return")
@PrefixGameTestTemplate(false)
public final class FoundingCaveReturnGameTest {
    private record Scene(GameTestHelper test,ServerLevel level,Colony colony,FakePlayer owner,IBuilding hall,
        TileEntityRack rack,AbstractEntityCitizen actor,BlockPos source,ItemStack pick,
        List<ChunkPos> forced,AtomicBoolean closed,List<Runnable> cleanup){}

    @GameTest(template="colony",batch="paid_cave_return_search",timeoutTicks=6000)
    public static void aPaidCaveLoadUsesItsBoundedReturnProofAndDepositsPhysically(GameTestHelper test)throws Exception {
        setup(test,0);
    }

    private static void setup(GameTestHelper test,int waited)throws Exception {
        var level=test.getLevel();var center=test.absolutePos(new BlockPos(58000,80,32));
        int minX=(center.getX()-64)>>4,maxX=(center.getX()+64)>>4;
        int minZ=(center.getZ()-64)>>4,maxZ=(center.getZ()+64)>>4;
        for(int x=minX-2;x<=maxX+2;x++)for(int z=minZ-2;z<=maxZ+2;z++){
            level.getChunk(x,z,net.minecraft.world.level.chunk.status.ChunkStatus.FULL,true);
        }
        var forced=new ArrayList<ChunkPos>();int active=0;
        for(int x=minX;x<=maxX;x++)for(int z=minZ;z<=maxZ;z++){
            level.getChunk(x,z);level.setChunkForced(x,z,true);forced.add(new ChunkPos(x,z));
            if(level.isPositionEntityTicking(new BlockPos(x*16+8,center.getY(),z*16+8))){active++;}
        }
        if(StructurePacks.getStructurePack("Caledonia")==null || active!=forced.size()){
            test.assertTrue(waited<160,"The finite cave fixture must become entity active before admission");
            test.runAfterDelay(5,()->{try{setup(test,waited+5);}catch(Exception e){throw fail(e);}});return;
        }
        var owner=FakePlayerFactory.get(level,new GameProfile(UUID.randomUUID(),"CaveReturnFixture"));
        owner.setPos(Vec3.atBottomCenterOf(center));owner.setInvulnerable(true);level.addNewPlayer(owner);
        var colony=(Colony)IColonyManager.getInstance().createColony(level,center,owner,"Finite cave return","Caledonia");
        for(var position:forced){
            var chunk=level.getChunk(position.x,position.z);
            var known=IColonyManager.getInstance().getClaimData(level.dimension(),position);
            var claim=known==null?colony.claimNewChunk(position):known;
            claim.addColony(colony.getID(),chunk);claim.setOwningColony(colony.getID(),chunk);
        }
        ground(level,center);
        for(var entry:Map.of("growth.enabled","false","planning.realisticProgression","true",
            "planning.hutProcurement","true","strategy.mode","auto","strategy.allowSpending","true",
            "providence.enabled","false","autoupgrade.enabled","false").entrySet()){
            setting(test,colony,entry.getKey(),entry.getValue());
        }
        level.setDayTime(6000);
        var hall=NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutTownHall,center,"fundamentals/townhall",0);
        var moveIn=colony.getSettings().getSetting(BuildingTownHall.MOVE_IN);if(moveIn.getValue()){moveIn.trigger();}
        var rack=(TileEntityRack)level.getBlockEntity(center);
        for(int slot=0;slot<rack.getInventory().getSlots();slot++){rack.getInventory().setStackInSlot(slot,ItemStack.EMPTY);}
        var source=center.offset(36,-15,0);var start=center.offset(35,-14,0);
        var person=colony.getCitizenManager().createAndRegisterCivilianData();
        colony.getCitizenManager().spawnOrCreateCivilian(person,level,List.of(start),true);
        var actor=person.getEntity().orElseThrow();actor.setPersistenceRequired();person.setSaturation(20);
        // One declared initial pose and one fixture-funded pick; no subsequent positioning or cargo grant.
        actor.setPos(Vec3.atBottomCenterOf(start));
        ((EntityCitizen)actor).getCitizenAI().setTickRate(0);
        for(int slot=0;slot<person.getInventory().getSlots();slot++){person.getInventory().setStackInSlot(slot,ItemStack.EMPTY);}
        var pick=new ItemStack(Items.WOODEN_PICKAXE);person.getInventory().setStackInSlot(0,pick);
        var scene=new Scene(test,level,colony,owner,hall,rack,actor,source,pick,forced,new AtomicBoolean(),new ArrayList<>());
        test.testInfo.addListener(new GameTestListener(){
            @Override public void testStructureLoaded(GameTestInfo info){}
            @Override public void testPassed(GameTestInfo info,GameTestRunner runner){cleanup(scene);}
            @Override public void testFailed(GameTestInfo info,GameTestRunner runner){cleanup(scene);}
            @Override public void testAddedForRerun(GameTestInfo oldTest,GameTestInfo next,GameTestRunner runner){cleanup(scene);}
        });
        test.runAfterDelay(20,()->{try{trial(scene);}catch(Throwable failure){cleanup(scene);throw fail(failure);}});
    }

    private static void ground(ServerLevel level,BlockPos hall){
        // Wide ordinary plateau; reverse search must consider its legal surface, not a hidden-ore pattern.
        for(var at:BlockPos.betweenClosed(hall.offset(-64,-2,-64),hall.offset(64,4,64))){
            level.setBlock(at,(at.getY()<hall.getY()?Blocks.DIRT:Blocks.AIR).defaultBlockState(),Block.UPDATE_CLIENTS);
        }
        // A solid three-block-wide shell creates a one-block-wide cave beneath that plateau.
        for(var at:BlockPos.betweenClosed(hall.offset(-50,-16,-1),hall.offset(37,-3,1))){
            level.setBlock(at,Blocks.STONE.defaultBlockState(),Block.UPDATE_CLIENTS);
        }
        for(int x=-35;x<=35;x++)for(int y=-14;y<=-13;y++){
            level.setBlock(hall.offset(x,y,0),Blocks.AIR.defaultBlockState(),Block.UPDATE_CLIENTS);
        }
        for(int x=-49;x<=-35;x++){
            int feet=-14+(-35-x);
            for(int y=feet;y<=feet+2;y++){
                level.setBlock(hall.offset(x,y,0),Blocks.AIR.defaultBlockState(),Block.UPDATE_CLIENTS);
            }
        }
        // A one-cell vertical opening exposes the source to the real heightmap survey but supplies no stair shortcut.
        for(int y=-14;y<=4;y++){
            level.setBlock(hall.offset(36,y,0),Blocks.AIR.defaultBlockState(),Block.UPDATE_CLIENTS);
        }
    }

    private static void trial(Scene s)throws Exception {
        setting(s.test(),s.colony(),"growth.enabled","true");
        s.test().assertTrue(s.actor().onGround() && s.level().getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
            s.source().getX(),s.source().getZ())-1==s.source().getY(),"The declared actor must have real footing beside the exposed source");
        s.test().assertTrue(s.colony().getServerBuildingManager().getBuildings().values().stream().noneMatch(b->b.isInBuilding(s.source())),
            "The one real source must lie outside every native building footprint");
        var cuts=new int[]{0};
        Consumer<BlockEvent.BreakEvent> observer=event->{if(event.getLevel()==s.level()){cuts[0]++;}};
        NeoForge.EVENT_BUS.addListener(observer);s.cleanup().add(()->NeoForge.EVENT_BUS.unregister(observer));
        var raw=Class.forName("com.backwards.colonyautopilot.FoundingTimber$Raw");
        var stone=java.util.Arrays.stream(raw.getEnumConstants()).filter(value->value.toString().equals("STONE")).findFirst().orElseThrow();
        String paid=(String)method("FoundingTimber","gather",IColony.class,ServerLevel.class,IBuilding.class,TileEntityRack.class,
            AbstractEntityCitizen.class,raw,ItemStack.class,boolean.class,BlockPos.class)
            .invoke(null,s.colony(),s.level(),s.hall(),s.rack(),s.actor(),stone,ItemStack.EMPTY,true,s.source());
        s.test().assertTrue(cuts[0]==1 && s.pick().getDamageValue()==1 && s.level().isEmptyBlock(s.source())
            && count(s.actor().getCitizenData().getInventory(),Items.COBBLESTONE)==1
            && s.actor().getPersistentData().getLong("colonyautopilot:founding_dry_cargo_hall")==s.hall().getID().asLong(),
            "The real mining transaction must pay exactly one cut, one wear and one original-Hall cargo: "+paid);
        var feet=(BlockPos)method("WorkstationWalk","standingCell",ServerLevel.class,AbstractEntityCitizen.class).invoke(null,s.level(),s.actor());
        var proof=method("FoundingQuarryAccess","fromActiveStand",IColony.class,ServerLevel.class,IBuilding.class,BlockPos.class)
            .invoke(null,s.colony(),s.level(),s.hall(),feet);
        s.test().assertTrue(proof!=null,"The existing bounded forward return proof must succeed on the unchanged declared cave");
        var legacy=method("WorkstationWalk","prepareDry",ServerLevel.class,AbstractEntityCitizen.class,BlockPos.class,boolean.class,boolean.class)
            .invoke(null,s.level(),s.actor(),s.hall().getID(),false,false);
        s.test().assertTrue(legacy==null,"The unchanged bounded reverse search must expose this controlled admission mismatch");
        String action=review(s);
        com.mojang.logging.LogUtils.getLogger().info("CAVE RETURN ADMISSION paid={} legacyEndpoint={} actualPaidReview={}",paid,legacy,action);
        s.test().assertTrue(action.startsWith("founding adult is carrying materials along a proved dry return"),
            "A paid carrier with a valid bounded Hall proof must receive its executable return: "+action);
        var audit=FoundingMovementAudit.start(s.test(),s.colony(),true,"paid-cave-return");
        var complete=FoundingMovementAudit.class.getDeclaredMethod("complete");complete.setAccessible(true);
        s.cleanup().add(()->{try{complete.invoke(audit);}catch(Exception e){throw fail(e);}});
        var previous=new Vec3[]{s.actor().position()};double[] walked={0};int[] ticks={0};String[] last={action};
        audit.onObservedTick(observed->{
            try{
                s.level().setDayTime(6000);s.colony().getPackageManager().getCloseSubscribers().add(s.owner());
                s.rack().getPersistentData().putLong("colonyautopilot:next_forage",s.level().getGameTime()+80);
                walked[0]+=previous[0].distanceTo(s.actor().position());previous[0]=s.actor().position();
                s.test().assertTrue(s.actor().isAlive() && !s.actor().isInWater(),"The paid return must remain physically alive and dry");
                int bag=count(s.actor().getCitizenData().getInventory(),Items.COBBLESTONE),stored=count(s.rack().getInventory(),Items.COBBLESTONE);
                s.test().assertTrue(bag+stored==1 && cuts[0]==1 && s.pick().getDamageValue()==1,
                    "The actual return must conserve its sole paid cut without another mining or tool payment");
                if(++ticks[0]%20==0){last[0]=review(s);}
                if(count(s.rack().getInventory(),Items.COBBLESTONE)==1){
                    s.test().assertTrue(walked[0]>115 && count(s.actor().getCitizenData().getInventory(),Items.COBBLESTONE)==0
                        && !s.actor().getPersistentData().contains("colonyautopilot:founding_log")
                        && !s.actor().getPersistentData().contains("colonyautopilot:founding_dry_cargo_hall")
                        && (boolean)method("HutRecipeProcurement","inReach",ServerLevel.class,AbstractEntityCitizen.class,BlockPos.class)
                            .invoke(null,s.level(),s.actor(),s.hall().getID()),
                        "One paid cargo must walk the actual cave ramp and deposit once at real Hall reach");
                    audit.finish();
                    com.mojang.logging.LogUtils.getLogger().info("CAVE RETURN PASS ticks={} walked={} paidCuts=1 toolWear=1 deposited=1 forwardProof=true legacyReverseAdmission=false minimalAiClockHeld=true",ticks[0],walked[0]);
                    cleanup(s);s.test().succeed();return;
                }
                s.test().assertTrue(ticks[0]<4800,"The controlled paid cave return did not finish: "+last[0]+" actor="+s.actor().position());
            }catch(Throwable failure){cleanup(s);throw fail(failure);}
        });
    }

    private static String review(Scene s)throws Exception {
        return (String)method("FoundingTimber","review",IColony.class,ServerLevel.class,IBuilding.class,TileEntityRack.class,AbstractEntityCitizen.class)
            .invoke(null,s.colony(),s.level(),s.hall(),s.rack(),s.actor());
    }
    private static int count(IItemHandler inventory,Item item){int total=0;for(int i=0;i<inventory.getSlots();i++){var stack=inventory.getStackInSlot(i);if(stack.is(item)){total+=stack.getCount();}}return total;}
    private static Method method(String type,String name,Class<?>...args)throws Exception {var method=Class.forName("com.backwards.colonyautopilot."+type).getDeclaredMethod(name,args);method.setAccessible(true);return method;}
    private static void setting(GameTestHelper test,Colony colony,String key,String value){test.assertTrue(ColonySettings.set(colony,ColonySettings.key(key),value,"GameTest",false)==null,"Could not set finite fixture option "+key);}
    private static RuntimeException fail(Throwable failure){return failure instanceof RuntimeException runtime?runtime:new IllegalStateException(failure);}
    private static void cleanup(Scene s){
        if(!s.closed().compareAndSet(false,true)){return;}
        for(var action:s.cleanup()){try{action.run();}catch(Throwable failure){com.mojang.logging.LogUtils.getLogger().error("Cave fixture observer cleanup failed",failure);}}
        try{IColonyManager.getInstance().deleteColonyByWorld(s.colony().getID(),false,s.level());}
        finally{s.owner().discard();for(var chunk:s.forced()){s.level().setChunkForced(chunk.x,chunk.z,false);}}
    }
}
