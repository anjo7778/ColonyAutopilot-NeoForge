// GPL-3.0. Finite terrain/payment controls; not an empty-Hall growth claim.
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
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.items.ItemHandlerHelper;

@GameTestHolder("colonyautopilot_hillside")
@PrefixGameTestTemplate(false)
public final class FoundingHillsideGameTest {
    @GameTest(template="colony",batch="founding_hillside_connected",timeoutTicks=300)
    public static void exposedStoneBelowTheHallPaysOneCutOnAConnectedHillside(GameTestHelper test)throws Exception {
        run(test,false);
    }

    @GameTest(template="colony",batch="founding_hillside_last_step",timeoutTicks=300)
    public static void aLowerSurfaceCutStillPreservesTheWorkersLastReturnStep(GameTestHelper test)throws Exception {
        run(test,true);
    }

    private static void run(GameTestHelper test,boolean lastStep)throws Exception {run(test,lastStep,0);}

    private static void run(GameTestHelper test,boolean lastStep,int waited)throws Exception {
        var level=test.getLevel();
        var at=test.absolutePos(new BlockPos(lastStep?48512:48000,80,10));
        int minChunkX=(at.getX()-48)>>4,maxChunkX=(at.getX()+48)>>4;
        int minChunkZ=(at.getZ()-48)>>4,maxChunkZ=(at.getZ()+48)>>4;
        // Establish the native FULL neighborhood before any staged paid pose;
        // the original forced square and all terrain remain unchanged.
        for(int x=minChunkX-2;x<=maxChunkX+2;x++)for(int z=minChunkZ-2;z<=maxChunkZ+2;z++){
            level.getChunk(x,z,net.minecraft.world.level.chunk.status.ChunkStatus.FULL,true);
        }
        int active=0,total=(maxChunkX-minChunkX+1)*(maxChunkZ-minChunkZ+1);
        for(int x=minChunkX;x<=maxChunkX;x++)for(int z=minChunkZ;z<=maxChunkZ;z++){
            level.getChunk(x,z);level.setChunkForced(x,z,true);
            if(level.isPositionEntityTicking(new BlockPos(x*16+8,at.getY(),z*16+8))){active++;}
        }
        if(StructurePacks.getStructurePack("Caledonia")==null){
            test.runAfterDelay(5,()->{try{run(test,lastStep,waited);}catch(Exception e){throw new IllegalStateException(e);}});return;
        }
        com.mojang.logging.LogUtils.getLogger().info("[HILLSIDE FIXTURE ACTIVITY] lastStep={} waited={} activeChunks={}/{} fullHaloChunks=2 extraForcedChunks=0",lastStep,waited,active,total);
        if(active!=total){
            test.assertTrue(waited<100,"The original hillside fixture domain must become entity ticking before citizen creation; active="+active+"/"+total);
            test.runAfterDelay(5,()->{try{run(test,lastStep,waited+5);}catch(Exception e){throw new IllegalStateException(e);}});return;
        }
        var owner=FakePlayerFactory.get(level,new GameProfile(java.util.UUID.randomUUID(),"HillsideFixture"));
        owner.setPos(Vec3.atBottomCenterOf(at));level.addNewPlayer(owner);
        var colony=(Colony)IColonyManager.getInstance().createColony(level,at,owner,"Finite hillside control","Caledonia");
        test.assertTrue(colony!=null,"The hillside control needs a native colony");
        try {
            NativeCoordinatedSiteGameTests.prepareGround(test,colony,at);
            // Explicit fixture terrain: a six-block lower terrace, joined by
            // ordinary one-block walking steps. No actors move after setup.
            for(int x=20;x<=36;x++){
                int floor=-Math.min(6,x-18);
                for(int z=-5;z<=5;z++){
                    for(int y=-9;y<=4;y++){
                        level.setBlockAndUpdate(at.offset(x,y,z),(y<=floor?Blocks.DIRT:Blocks.AIR).defaultBlockState());
                    }
                }
            }
            var hall=NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutTownHall,at,"fundamentals/townhall",0);
            var rack=(TileEntityRack)level.getBlockEntity(at);
            for(var entry:java.util.Map.of("growth.enabled","false","planning.hutProcurement","true",
                "planning.realisticProgression","true","strategy.mode","auto","strategy.allowSpending","true").entrySet()){
                test.assertTrue(ColonySettings.set(colony,ColonySettings.key(entry.getKey()),entry.getValue(),"GameTest",false)==null,
                    "Could not set the transaction fixture option "+entry.getKey());
            }
            var target=at.east(32).below(lastStep?7:6);
            if(lastStep){level.setBlockAndUpdate(target.above(),Blocks.AIR.defaultBlockState());}
            level.setBlockAndUpdate(target,Blocks.STONE.defaultBlockState());
            var person=colony.getCitizenManager().createAndRegisterCivilianData();
            colony.getCitizenManager().spawnOrCreateCivilian(person,level,java.util.List.of(at.south()),true);
            var actor=person.getEntity().orElseThrow();
            actor.setNoAi(true);person.setSaturation(20);
            actor.setPos(Vec3.atBottomCenterOf(lastStep?target.above():target.north().above()));actor.setOnGround(true);
            var inventory=person.getInventory();
            for(int slot=0;slot<inventory.getSlots();slot++){inventory.setStackInSlot(slot,ItemStack.EMPTY);}
            for(int slot=0;slot<rack.getInventory().getSlots();slot++){rack.getInventory().setStackInSlot(slot,ItemStack.EMPTY);}
            // One declared fixture-funded tool, physically withdrawn once.
            rack.getInventory().setStackInSlot(0,new ItemStack(Items.WOODEN_PICKAXE));
            test.assertTrue(ItemHandlerHelper.insertItemStacked(inventory,rack.getInventory().extractItem(0,1,false),false).isEmpty(),
                "The finite paid tool must fit in the actual citizen inventory");
            var pick=(ItemStack)method("FoundingTimber","pickaxe",AbstractEntityCitizen.class).invoke(null,actor);
            test.assertTrue(target.getY()<at.getY()-1 && level.isEmptyBlock(target.above()) && !pick.isEmpty(),
                "The regression requires an exposed lower source and a real wooden tool");
            var before=method("FoundingQuarryAccess","fromStand",IColony.class,ServerLevel.class,IBuilding.class,BlockPos.class)
                .invoke(null,colony,level,hall,actor.blockPosition());
            test.assertTrue(before!=null,"The actor must have a real walking return before either proposed cut");
            var after=method("FoundingQuarryAccess","afterRemoval",ServerLevel.class,IBuilding.class,AbstractEntityCitizen.class,BlockPos.class)
                .invoke(null,level,hall,actor,target);
            test.assertTrue(lastStep?after==null:after!=null,"The controlled terrain must distinguish the actual post-cut return");
            var raw=Class.forName("com.backwards.colonyautopilot.FoundingTimber$Raw");
            var stone=java.util.Arrays.stream(raw.getEnumConstants()).filter(value->value.toString().equals("STONE")).findFirst().orElseThrow();
            var action=(String)method("FoundingTimber","gather",IColony.class,ServerLevel.class,IBuilding.class,
                TileEntityRack.class,AbstractEntityCitizen.class,raw,ItemStack.class,boolean.class,BlockPos.class)
                .invoke(null,colony,level,hall,rack,actor,stone,ItemStack.EMPTY,true,target);
            int cobble=0;for(int slot=0;slot<inventory.getSlots();slot++){
                var stack=inventory.getStackInSlot(slot);if(stack.is(Items.COBBLESTONE)){cobble+=stack.getCount();}
            }
            if(lastStep){
                test.assertTrue(action.contains("step intact") && level.getBlockState(target).is(Blocks.STONE)
                    && pick.getDamageValue()==0 && cobble==0,
                    "A lower last step must remain intact, without free drops or tool wear: "+action);
            }else{
                test.assertTrue(action.startsWith("founding adult gathered") && level.isEmptyBlock(target)
                    && pick.getDamageValue()==1 && cobble==1,
                    "A connected lower source must yield exactly one real cobblestone and one tool wear: "+action);
            }
            test.assertTrue(hall.getBuildingLevel()==0 && colony.getServerBuildingManager().getBuildings().size()==1,
                "The transaction cannot complete or grant a native building");
            com.mojang.logging.LogUtils.getLogger().info("[FOUNDING HILLSIDE] PASS lastStep={} belowHall={} toolWear={} cobble={} action={}",
                lastStep,at.getY()-target.getY(),pick.getDamageValue(),cobble,action);
            test.succeed();
        }finally{
            IColonyManager.getInstance().deleteColonyByWorld(colony.getID(),false,level);owner.discard();
        }
    }

    private static java.lang.reflect.Method method(String type,String name,Class<?>...args)throws Exception {
        var method=Class.forName("com.backwards.colonyautopilot."+type).getDeclaredMethod(name,args);method.setAccessible(true);return method;
    }
}
