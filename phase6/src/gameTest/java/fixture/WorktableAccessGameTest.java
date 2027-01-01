// GPL-3.0. Funded route/conservation regressions; not a full autonomous settlement.
package fixture;

import com.backwards.colonyautopilot.ColonySettings;
import com.ldtteam.structurize.storage.StructurePacks;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.entity.citizen.AbstractEntityCitizen;
import com.minecolonies.core.colony.Colony;
import com.minecolonies.core.tileentities.TileEntityRack;
import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.lang.reflect.Method;
import java.util.Map;
import java.util.UUID;
import java.util.function.Predicate;

@GameTestHolder("colonyautopilot_worktable_access")
@PrefixGameTestTemplate(false)
public final class WorktableAccessGameTest {
    @GameTest(template="colony",batch="worktable_paid_walk",timeoutTicks=2000)
    public static void hungryCitizenWalksBelowFloatingTableAndEatsPaidBread(GameTestHelper test) throws Exception {
        if(StructurePacks.getStructurePack("Caledonia")==null || !ready(test,"TablePaidWalk")){test.runAfterDelay(10,()->retry(test,true));return;}
        var s=scene(test,"TablePaidWalk");
        var stand=select(s,at->true);
        test.assertTrue(stand!=null && stand.getY()<s.table().getY() && !stand.equals(s.table().above()),
            "A citizen beyond the old local search radius needs a connected lower approach, not the isolated tabletop: "+stand);
        var audit=FoundingMovementAudit.start(test,s.colony(),true);
        var state=new WalkState(s.actor().position(),s.level().getGameTime());
        int[] ticks={0};
        audit.onObservedTick(observed->tick(test,s,observed,state,ticks[0]++));
    }

    private static void tick(GameTestHelper test,Scene s,FoundingMovementAudit audit,WalkState state,int ticks){
        boolean complete=false;
        try {
            s.level().setDayTime(6000); // Focused route test; the saved-colony replay retains the ordinary clock.
            s.colony().getPackageManager().getCloseSubscribers().add(s.owner());
            if(ticks>0){
                double step=s.actor().position().distanceTo(state.previous);
                // GameTest callbacks can start later than the scene's world
                // tick. The independent movement audit enforces contiguous
                // world-tick coverage; this callback checks the paid operation.
                test.assertTrue(step<=1.5,"Paid-food movement exceeded the observed walking boundary: "+step);
                state.distance+=step;state.maximum=Math.max(state.maximum,step);
            }
            state.previous=s.actor().position();state.tick=s.level().getGameTime();
            if(ticks%40==0){
                state.action=(String)method("FoundingFood","review",IColony.class,ServerLevel.class,IBuilding.class)
                    .invoke(null,s.colony(),s.level(),s.hall());
            }
            int wheat=count(s.rack(),Items.WHEAT),bread=count(s.rack(),Items.BREAD);
            if(wheat<state.wheat){
                test.assertTrue(inReach(s,s.table()) && inReach(s,s.hall().getID()),
                    "The native recipe may consume wheat only at both actual interaction positions");
                state.crafted=true;
            }
            state.wheat=wheat;
            test.assertTrue(wheat==3 || wheat==0,"Bread must consume exactly the three seeded wheat");
            test.assertTrue(bread<=1,"Only one paid loaf can be produced");
            if(s.actor().getCitizenData().getSaturation()>4){
                test.assertTrue(state.crafted && wheat==0 && bread==0 && state.distance>45
                    && s.actor().getCitizenData().getJob()==null,"The paid walking/crafting/eating chain must finish without donated meals or reassignment");
                audit.finish();complete=true;
                com.mojang.logging.LogUtils.getLogger().info("[WORKTABLE ACCESS] PASS paid lower approach: ticks={} walked={} maximumStep={} wheat=0 bread=0 saturation={}",
                    ticks,state.distance,state.maximum,s.actor().getCitizenData().getSaturation());
                test.succeed();return;
            }
            test.assertTrue(ticks<1900,"Paid table route did not finish: action="+state.action+" pos="+s.actor().position()+" wheat="+wheat+" bread="+bread);
        }catch(Throwable failure){complete=true;throw failure instanceof RuntimeException r?r:new IllegalStateException(failure);}
        finally {if(complete){remove(s);}}
    }

    @GameTest(template="colony",batch="worktable_unreachable_controls",timeoutTicks=300)
    public static void isolatedOrProtectedTabletopDoesNotConsumeWheat(GameTestHelper test) throws Exception {
        if(StructurePacks.getStructurePack("Caledonia")==null || !ready(test,"TableNoRoute")){test.runAfterDelay(10,()->retry(test,false));return;}
        var s=scene(test,"TableNoRoute");s.actor().setNoAi(true);
        try {
            test.assertTrue(select(s,at->false)==null,"Denied approach positions cannot be replaced by an unchecked fallback");
            // The old implementation returned the standable tabletop even though
            // it had no connected neighbors. Remove the lower interaction floor,
            // retaining the distant citizen, original wheat, Hall and real table.
            for(var p:BlockPos.betweenClosed(s.table().offset(-4,-4,-4),s.table().offset(4,-4,4))){s.level().setBlockAndUpdate(p,Blocks.AIR.defaultBlockState());}
            test.assertTrue(select(s,at->true)==null,"An isolated standable tabletop is not a reachable work position");
            for(int i=0;i<3;i++){
                var action=method("HutRecipeProcurement","foundingMealCraft",IColony.class,ServerLevel.class,IBuilding.class,
                    AbstractEntityCitizen.class,ItemStack.class).invoke(null,s.colony(),s.level(),s.hall(),s.actor(),new ItemStack(Items.BREAD));
                test.assertTrue(action!=null && action.toString().contains("reachable"),"Unreachable funded work must expose its actual hold: "+action);
                test.assertTrue(count(s.rack(),Items.WHEAT)==3 && count(s.rack(),Items.BREAD)==0,"A failed route must preserve every ingredient");
            }
            test.succeed();
        }finally{remove(s);}
    }

    private static Scene scene(GameTestHelper test,String name) throws Exception {
        var level=test.getLevel();var at=test.absolutePos(new BlockPos(name.equals("TablePaidWalk")?6400:12800,80,10));
        var owner=FakePlayerFactory.get(level,new GameProfile(UUID.randomUUID(),name));owner.setPos(Vec3.atBottomCenterOf(at));level.addNewPlayer(owner);
        var colony=(Colony)IColonyManager.getInstance().createColony(level,at,owner,name,"Caledonia");
        test.assertTrue(colony!=null,"Could not register the native paid-route colony");
        NativeCoordinatedSiteGameTests.prepareGround(test,colony,at);
        for(var p:BlockPos.betweenClosed(at.offset(-56,-4,-10),at.offset(10,3,10))){
            level.setBlockAndUpdate(p,p.getY()==at.getY()-4?Blocks.GRASS_BLOCK.defaultBlockState():Blocks.AIR.defaultBlockState());
        }
        for(int x=(at.getX()-64)>>4;x<=(at.getX()+16)>>4;x++){
            for(int z=(at.getZ()-16)>>4;z<=(at.getZ()+16)>>4;z++){level.setChunkForced(x,z,true);}
        }
        var hall=NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutTownHall,at,"fundamentals/townhall",0);
        var table=at.south();level.setBlockAndUpdate(table,Blocks.CRAFTING_TABLE.defaultBlockState());
        var rack=(TileEntityRack)level.getBlockEntity(at);rack.getPersistentData().putLong("colonyautopilot:founding_table",table.asLong());
        rack.getInventory().setStackInSlot(0,new ItemStack(Items.WHEAT,3));
        var person=colony.getCitizenManager().createAndRegisterCivilianData();
        var start=at.west(52).below(3);
        // Native spawning requires an entity-ticking chunk. The nearby owner
        // supplies that initial boundary; only setup positions the new actor at
        // the distant route start, before any movement/conservation observation.
        colony.getCitizenManager().spawnOrCreateCivilian(person,level,java.util.List.of(at.north(2).below(3)),true);
        var actor=person.getEntity().orElseThrow(()->new IllegalStateException("Native route fixture citizen failed to spawn"));
        actor.setPos(Vec3.atBottomCenterOf(start));actor.setPersistenceRequired();person.setSaturation(4);
        for(int i=0;i<person.getInventory().getSlots();i++){person.getInventory().setStackInSlot(i,ItemStack.EMPTY);}
        for(var entry:Map.of("planning.realisticProgression","true","planning.hutProcurement","true","growth.enabled","true",
            "strategy.mode","auto","strategy.allowSpending","true").entrySet()){
            test.assertTrue(ColonySettings.set(colony,ColonySettings.key(entry.getKey()),entry.getValue(),"GameTest",false)==null,"Setting failed: "+entry.getKey());
        }
        return new Scene(level,colony,owner,hall,rack,table,actor);
    }
    private static boolean ready(GameTestHelper test,String name){
        var level=test.getLevel();var at=test.absolutePos(new BlockPos(name.equals("TablePaidWalk")?6400:12800,80,10));
        for(int x=(at.getX()-64)>>4;x<=(at.getX()+16)>>4;x++){
            for(int z=(at.getZ()-16)>>4;z<=(at.getZ()+16)>>4;z++){level.getChunk(x,z);level.setChunkForced(x,z,true);}
        }
        return level.isPositionEntityTicking(at) && level.isPositionEntityTicking(at.west(52));
    }
    private static BlockPos select(Scene s,Predicate<BlockPos> permitted) throws Exception {
        return (BlockPos)method("WorkstationWalk","reachableTableStand",ServerLevel.class,AbstractEntityCitizen.class,BlockPos.class,BlockPos.class,BlockPos.class,Predicate.class)
            .invoke(null,s.level(),s.actor(),s.table(),s.hall().getID(),s.table().above(),permitted);
    }
    private static boolean inReach(Scene s,BlockPos target) throws Exception {
        return (boolean)method("HutRecipeProcurement","inReach",ServerLevel.class,AbstractEntityCitizen.class,BlockPos.class).invoke(null,s.level(),s.actor(),target);
    }
    private static int count(TileEntityRack rack,net.minecraft.world.item.Item item){int count=0;for(int i=0;i<rack.getInventory().getSlots();i++){var stack=rack.getInventory().getStackInSlot(i);if(stack.is(item)){count+=stack.getCount();}}return count;}
    private static Method method(String type,String name,Class<?>...args) throws Exception {var m=Class.forName("com.backwards.colonyautopilot."+type).getDeclaredMethod(name,args);m.setAccessible(true);return m;}
    private static void remove(Scene s){IColonyManager.getInstance().deleteColonyByWorld(s.colony().getID(),false,s.level());s.owner().discard();}
    private static void retry(GameTestHelper test,boolean walk){try{if(walk){hungryCitizenWalksBelowFloatingTableAndEatsPaidBread(test);}else{isolatedOrProtectedTabletopDoesNotConsumeWheat(test);}}catch(Exception e){throw new IllegalStateException(e);}}
    private static final class WalkState {Vec3 previous;long tick;double distance,maximum;boolean crafted;int wheat=3;String action;WalkState(Vec3 p,long t){previous=p;tick=t;}}
    private record Scene(ServerLevel level,Colony colony,FakePlayer owner,IBuilding hall,TileEntityRack rack,BlockPos table,AbstractEntityCitizen actor){}
}
