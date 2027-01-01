// GPL-3.0. Paid native ladder/table integration; not full settlement acceptance.
package fixture;

import com.backwards.colonyautopilot.ColonySettings;
import com.ldtteam.structurize.storage.StructurePacks;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.entity.citizen.AbstractEntityCitizen;
import com.minecolonies.core.colony.Colony;
import com.minecolonies.core.entity.pathfinding.navigation.AbstractAdvancedPathNavigate;
import com.minecolonies.core.tileentities.TileEntityRack;
import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LadderBlock;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

@GameTestHolder("colonyautopilot_native_workstation")
@PrefixGameTestTemplate(false)
public final class NativeWorkstationApproachGameTest {
    @GameTest(template="colony", batch="native_table_sparse_poll", timeoutTicks=1600)
    public static void completedNativeApproachSurvivesFourWorkerReviewCadence(GameTestHelper test) throws Exception {
        var at=test.absolutePos(new BlockPos(32000,80,10));
        for(int x=(at.getX()-24)>>4;x<=(at.getX()+24)>>4;x++){
            for(int z=(at.getZ()-24)>>4;z<=(at.getZ()+24)>>4;z++){test.getLevel().getChunk(x,z);test.getLevel().setChunkForced(x,z,true);}
        }
        if(StructurePacks.getStructurePack("Caledonia")==null || !test.getLevel().isPositionEntityTicking(at)){
            test.runAfterDelay(10,()->{try{completedNativeApproachSurvivesFourWorkerReviewCadence(test);}catch(Exception e){throw new IllegalStateException(e);}});return;
        }
        var s=scene(test,at);long began=s.level().getGameTime();
        test.assertTrue(select(s,s.goals())==null,"The initial native search must be queued asynchronously");
        // The real founding rota can revisit one of four hungry workers only
        // every 4*200 ticks after a waiting result leaves its fast lane.
        test.runAfterDelay(800,()->{
            try{
                var selected=select(s,s.goals());
                test.assertTrue(selected!=null && selected.getY()==s.groundY(),"A completed native answer was discarded before the worker's ordinary 800-tick review: "+selected);
                test.assertTrue(s.level().getGameTime()>=began+800 && count(s,Items.WHEAT)==3 && count(s,Items.BREAD)==0,
                    "Sparse perception must preserve every paid ingredient while waiting");
                test.assertTrue(select(s,List.of())==null,"A retained answer must still yield immediately to changed candidate permissions");
                com.mojang.logging.LogUtils.getLogger().info("[NATIVE WORKSTATION] PASS completed answer retained across {} ticks; current permissions revalidated; wheat3 bread0",s.level().getGameTime()-began);
                test.succeed();
            }catch(Exception e){throw new IllegalStateException(e);}
            finally{IColonyManager.getInstance().deleteColonyByWorld(s.colony().getID(),false,s.level());s.owner().discard();}
        });
    }

    @GameTest(template="colony", timeoutTicks=2400)
    public static void nativeLadderApproachPreservesOwnershipAndPaysForBread(GameTestHelper test) throws Exception {
        var at=test.absolutePos(new BlockPos(22000,80,10));
        for(int x=(at.getX()-24)>>4;x<=(at.getX()+24)>>4;x++){
            for(int z=(at.getZ()-24)>>4;z<=(at.getZ()+24)>>4;z++){test.getLevel().getChunk(x,z);test.getLevel().setChunkForced(x,z,true);}
        }
        if(StructurePacks.getStructurePack("Caledonia")==null || !test.getLevel().isPositionEntityTicking(at)){
            test.runAfterDelay(10,()->retry(test));return;
        }
        var s=scene(test,at);
        var audit=FoundingMovementAudit.start(test,s.colony(),true);
        var state=new State(s.actor().position());
        audit.onObservedTick(observed->tick(test,s,observed,state));
    }

    private static void tick(GameTestHelper test,Scene s,FoundingMovementAudit audit,State state){
        boolean finished=false;
        try {
            s.level().setDayTime(6000);
            s.colony().getPackageManager().getCloseSubscribers().add(s.owner());
            var current=s.actor().position();
            double step=current.distanceTo(state.previous);
            state.distance+=step;state.maximum=Math.max(state.maximum,step);state.previous=current;
            test.assertTrue(step<=1.5,"The controlled ladder journey must remain continuously walked: "+step);
            if(state.phase<2){
                var navigator=(AbstractAdvancedPathNavigate)s.actor().getNavigation();
                var before=s.actor().position();var path=navigator.getPath();var result=navigator.getPathResult();var target=navigator.getTargetPos();
                var chosen=select(s,s.goals());
                test.assertTrue(s.actor().position().equals(before) && navigator.getPath()==path
                    && navigator.getPathResult()==result && Objects.equals(navigator.getTargetPos(),target),
                    "A read-only approach search must not replace unrelated native movement");
                test.assertTrue(count(s,Items.WHEAT)==3 && count(s,Items.BREAD)==0,"Pending path selection must not consume or grant food");
                if(chosen!=null){
                    test.assertTrue(chosen.getY()==s.groundY() && s.goals().contains(chosen),
                        "Native search must choose a permitted lower stand, not the disconnected table perch: "+chosen);
                    test.assertTrue(chosen.equals(select(s,s.goals())),"A validated approach should reuse its completed cache");
                    if(state.phase==0){
                        test.assertTrue(select(s,List.of())==null,"Newly denied candidate permissions must invalidate a cached answer");
                        state.phase=1;
                    }else{
                        setting(test,s.colony(),"growth.enabled","true");
                        s.actor().setNoAi(false); // End the perception control; no actor positions change after initial scene setup.
                        state.phase=2;
                    }
                }
            }else{
                var p=s.actor().blockPosition();
                if(p.getX()==s.ladder().getX() && p.getZ()==s.ladder().getZ() && p.getY()>s.groundY() && p.getY()<s.groundY()+4){state.descended=true;}
                if(state.ticks%40==0){
                    state.action=(String)method("FoundingFood","review",IColony.class,ServerLevel.class,IBuilding.class)
                        .invoke(null,s.colony(),s.level(),s.hall());
                }
                int wheat=count(s,Items.WHEAT),bread=count(s,Items.BREAD);
                if(wheat<state.wheat){
                    test.assertTrue(inReach(s,s.table()) && inReach(s,s.hall().getID()),"Paid baking requires the actual table and ingredient store to be in reach");
                    state.crafted=true;
                }
                state.wheat=wheat;
                test.assertTrue((wheat==3||wheat==0)&&bread<=1,"The one loaf must consume exactly three real wheat");
                if(s.actor().getCitizenData().getSaturation()>4){
                    test.assertTrue(state.descended && state.crafted && wheat==0 && bread==0 && state.distance>14
                        && s.actor().getCitizenData().getJob()==null && carried(s,Items.BREAD)==0,"The paid chain must descend the native ladder, walk to the lower stand, craft and eat without grants or reassignment");
                    audit.finish();finished=true;
                    com.mojang.logging.LogUtils.getLogger().info("[NATIVE WORKSTATION] PASS async permission/cache controls and paid ladder walk: ticks={} walked={} maximumStep={} wheat=0 bread=0 saturation={}",
                        state.ticks,state.distance,state.maximum,s.actor().getCitizenData().getSaturation());
                    test.succeed();return;
                }
            }
            if(state.ticks%200==0){com.mojang.logging.LogUtils.getLogger().info("[NATIVE WORKSTATION] tick={} phase={} at={} ladder={} action={} goals={}",state.ticks,state.phase,s.actor().position(),state.descended,state.action,
                s.actor().goalSelector.getAvailableGoals().stream().filter(g->g.isRunning()).map(g->g.getGoal().toString()).toList());}
            test.assertTrue(++state.ticks<2200,"Native ladder/table journey stalled: phase="+state.phase+" action="+state.action+" at="+s.actor().position());
        }catch(Throwable failure){finished=true;throw failure instanceof RuntimeException r?r:new IllegalStateException(failure);}
        finally {if(finished){IColonyManager.getInstance().deleteColonyByWorld(s.colony().getID(),false,s.level());s.owner().discard();}}
    }

    private static Scene scene(GameTestHelper test,BlockPos origin) throws Exception {
        var level=test.getLevel();var hallPos=origin.south(9).above(2);
        var owner=FakePlayerFactory.get(level,new GameProfile(UUID.randomUUID(),"NativeTableLadder"));owner.setPos(Vec3.atBottomCenterOf(origin));level.addNewPlayer(owner);
        var colony=(Colony)IColonyManager.getInstance().createColony(level,hallPos,owner,"Native table ladder","Caledonia");
        test.assertTrue(colony!=null,"Could not register a native ladder/table colony");
        NativeCoordinatedSiteGameTests.prepareGround(test,colony,origin);
        for(var p:BlockPos.betweenClosed(origin.offset(-18,-1,-18),origin.offset(18,8,18))){
            level.setBlockAndUpdate(p,p.getY()==origin.getY()-1?Blocks.GRASS_BLOCK.defaultBlockState():Blocks.AIR.defaultBlockState());
        }
        var roof=origin.north(8).above(4);var ladder=roof.north(2);
        for(int x=-2;x<=2;x++){for(int z=-2;z<=2;z++){
            var p=roof.offset(x,0,z);level.setBlockAndUpdate(p.below(),Blocks.OAK_PLANKS.defaultBlockState());
            if(Math.abs(x)==2 || Math.abs(z)==2){level.setBlockAndUpdate(p,Blocks.OAK_FENCE.defaultBlockState());}
        }}
        for(int y=origin.getY();y<=roof.getY()+1;y++){
            var p=new BlockPos(ladder.getX(),y,ladder.getZ());
            level.setBlockAndUpdate(p.north(),Blocks.STONE.defaultBlockState());
            if(y<=roof.getY()){level.setBlockAndUpdate(p,Blocks.LADDER.defaultBlockState().setValue(LadderBlock.FACING,Direction.SOUTH));}
        }
        var hall=NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutTownHall,hallPos,"fundamentals/townhall",0);
        level.setBlockAndUpdate(hallPos.below(),Blocks.AIR.defaultBlockState());
        var table=hallPos.south();level.setBlockAndUpdate(table,Blocks.CRAFTING_TABLE.defaultBlockState());
        var rack=(TileEntityRack)level.getBlockEntity(hallPos);rack.getPersistentData().putLong("colonyautopilot:founding_table",table.asLong());
        rack.getInventory().setStackInSlot(0,new ItemStack(Items.WHEAT,3));
        var person=colony.getCitizenManager().createAndRegisterCivilianData();
        colony.getCitizenManager().spawnOrCreateCivilian(person,level,List.of(origin),true);
        var actor=person.getEntity().orElseThrow(()->new IllegalStateException("Native ladder citizen did not spawn"));
        actor.setPos(Vec3.atBottomCenterOf(roof));actor.setDeltaMovement(Vec3.ZERO);actor.setNoAi(true);actor.setPersistenceRequired();person.setSaturation(4);
        for(int i=0;i<person.getInventory().getSlots();i++){person.getInventory().setStackInSlot(i,ItemStack.EMPTY);}
        for(var entry:Map.of("planning.realisticProgression","true","planning.hutProcurement","true","growth.enabled","false",
            "providence.enabled","false","research.autoResearch","false","strategy.mode","auto","strategy.allowSpending","true").entrySet()){
            setting(test,colony,entry.getKey(),entry.getValue());
        }
        var candidates=new ArrayList<BlockPos>();
        for(var p:BlockPos.betweenClosed(table.offset(-3,-4,-3),table.offset(3,1,3))){
            if((boolean)method("WorkstationWalk","standable",ServerLevel.class,BlockPos.class).invoke(null,level,p)
                && (boolean)method("HutRecipeProcurement","visibleFromStand",ServerLevel.class,BlockPos.class,BlockPos.class).invoke(null,level,p,table)
                && (boolean)method("HutRecipeProcurement","visibleFromStand",ServerLevel.class,BlockPos.class,BlockPos.class).invoke(null,level,p,hallPos)){
                candidates.add(p.immutable());
            }
        }
        test.assertTrue(candidates.stream().anyMatch(p->p.getY()==origin.getY()) && candidates.contains(table.above()),"Fixture needs real lower approaches and the tempting disconnected perch: "+candidates);
        return new Scene(level,colony,owner,hall,rack,table,actor,ladder,origin.getY(),List.copyOf(candidates));
    }

    private static BlockPos select(Scene s,List<BlockPos> candidates) throws Exception {return (BlockPos)method("NativeWorkstationApproach","select",ServerLevel.class,AbstractEntityCitizen.class,BlockPos.class,BlockPos.class,List.class).invoke(null,s.level(),s.actor(),s.table(),s.hall().getID(),candidates);}
    private static boolean inReach(Scene s,BlockPos target) throws Exception {return (boolean)method("HutRecipeProcurement","inReach",ServerLevel.class,AbstractEntityCitizen.class,BlockPos.class).invoke(null,s.level(),s.actor(),target);}
    private static int carried(Scene s,net.minecraft.world.item.Item item){int total=0;var inventory=s.actor().getCitizenData().getInventory();for(int i=0;i<inventory.getSlots();i++){var stack=inventory.getStackInSlot(i);if(stack.is(item)){total+=stack.getCount();}}return total;}
    private static int count(Scene s,net.minecraft.world.item.Item item){int total=0;for(int i=0;i<s.rack().getInventory().getSlots();i++){var stack=s.rack().getInventory().getStackInSlot(i);if(stack.is(item)){total+=stack.getCount();}}return total;}
    private static void setting(GameTestHelper test,Colony colony,String key,String value){test.assertTrue(ColonySettings.set(colony,ColonySettings.key(key),value,"GameTest",false)==null,"Could not set "+key);}
    private static Method method(String type,String name,Class<?>...types) throws Exception {var method=Class.forName("com.backwards.colonyautopilot."+type).getDeclaredMethod(name,types);method.setAccessible(true);return method;}
    private static void retry(GameTestHelper test){try{nativeLadderApproachPreservesOwnershipAndPaysForBread(test);}catch(Exception e){throw new IllegalStateException(e);}}
    private static final class State {Vec3 previous;int phase,ticks,wheat=3;double distance,maximum;boolean descended,crafted;String action;State(Vec3 position){previous=position;}}
    private record Scene(ServerLevel level,Colony colony,FakePlayer owner,IBuilding hall,TileEntityRack rack,BlockPos table,AbstractEntityCitizen actor,BlockPos ladder,int groundY,List<BlockPos> goals){}
}
