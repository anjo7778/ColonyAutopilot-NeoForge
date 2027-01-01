// GPL-3.0. Disposable runtime fixtures only.
package fixture;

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
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("colonyautopilot_founding_travel")
@PrefixGameTestTemplate(false)
public final class FoundingGravelGameTests {
    @GameTest(template="colony",batch="paid_gravel",timeoutTicks=4000)
    public static void carriedGravelUsesPaidPlacementAndNativeLoot(GameTestHelper test) throws Exception {
        var level=test.getLevel();
        var center=test.absolutePos(new BlockPos(11000,80,10));
        var owner=FakePlayerFactory.get(level,new GameProfile(java.util.UUID.fromString("bb173b68-2799-43ac-999f-7e635c43f792"),"PaidGravel"));
        owner.setPos(net.minecraft.world.phys.Vec3.atBottomCenterOf(center));
        level.addNewPlayer(owner);
        var manager=IColonyManager.getInstance();
        var colony=(Colony)manager.createColony(level,center,owner,"Paid gravel","Caledonia");
        NativeCoordinatedSiteGameTests.prepareGround(test,colony,center);
        for(int x=(center.getX()-16)>>4;x<=(center.getX()+16)>>4;x++){
            for(int z=(center.getZ()-16)>>4;z<=(center.getZ()+16)>>4;z++){level.setChunkForced(x,z,true);}
        }
        var hall=NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutTownHall,center,"fundamentals/townhall",1);
        var rack=(TileEntityRack)level.getBlockEntity(center);
        var person=colony.getCitizenManager().createAndRegisterCivilianData();
        colony.getCitizenManager().spawnOrCreateCivilian(person,level,java.util.List.of(center.east(),center.south(),center.west(),center.north()),true);
        person.setSaturation(20);
        var worker=person.getEntity().orElseThrow(()->new IllegalStateException("Native gravel worker did not spawn beside the loaded Town Hall"));
        worker.setPos(net.minecraft.world.phys.Vec3.atBottomCenterOf(center.east(10)));
        var bag=person.getInventory();
        bag.setStackInSlot(0,new ItemStack(Items.GRAVEL,2));
        var type=Class.forName("com.backwards.colonyautopilot.FoundingGravel");
        var spare=colony.getCitizenManager().createAndRegisterCivilianData();
        colony.getCitizenManager().spawnOrCreateCivilian(spare,level,java.util.List.of(center.west(),center.south(),center.north(),center.east()),true);
        spare.setSaturation(20);
        var idle=spare.getEntity().orElseThrow(()->new IllegalStateException("Native empty-handed comparison worker did not spawn beside the loaded Town Hall"));
        var carrier=type.getDeclaredMethod("carrier",IColony.class,ServerLevel.class,IBuilding.class,java.util.List.class,AbstractEntityCitizen.class);
        carrier.setAccessible(true);
        test.assertTrue(carrier.invoke(null,colony,level,hall,java.util.List.of(idle,worker),idle)==worker,
            "Choose the eligible citizen actually carrying gravel instead of requesting new supplies through an empty-handed helper");
        // The Builder's only gravel belongs to its native construction bill.
        var builder=(com.minecolonies.core.colony.buildings.workerbuildings.BuildingBuilder)
            NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutBuilder,center.west(26),"fundamentals/builder",1);
        var builderSeat=builder.getModule(com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule.class);
        test.assertTrue(builderSeat.assignCitizen(spare),"The comparison citizen must hold the real Builder job");
        builder.getModule(com.minecolonies.core.colony.buildings.modules.BuildingModules.BUILDING_RESOURCES)
            .addNeededResource(new ItemStack(Items.GRAVEL),1);
        spare.getInventory().setStackInSlot(0,new ItemStack(Items.GRAVEL));
        var surplus=type.getDeclaredMethod("availableGravel",AbstractEntityCitizen.class);
        surplus.setAccessible(true);
        test.assertTrue((int)surplus.invoke(null,idle)==0,"Construction-reserved gravel must not fund flint procurement");
        test.assertTrue(carrier.invoke(null,colony,level,hall,java.util.List.of(idle,worker),idle)==worker,
            "Prefer the founder's surplus over the Builder's reserved gravel");
        spare.getInventory().setStackInSlot(0,new ItemStack(Items.GRAVEL,3));
        test.assertTrue((int)surplus.invoke(null,idle)==2,"Only the surplus beyond the real bill may be reused");
        spare.getInventory().setStackInSlot(0,new ItemStack(Items.GRAVEL));
        var review=type.getDeclaredMethod("review",IColony.class,ServerLevel.class,IBuilding.class,TileEntityRack.class,AbstractEntityCitizen.class);
        review.setAccessible(true);
        var rawType=Class.forName("com.backwards.colonyautopilot.FoundingTimber$Raw");
        var flintTask=java.util.Arrays.stream(rawType.getEnumConstants()).filter(v->v.toString().equals("FLINT")).findFirst().orElseThrow();
        var gather=Class.forName("com.backwards.colonyautopilot.FoundingTimber").getDeclaredMethod("gather",IColony.class,ServerLevel.class,IBuilding.class,TileEntityRack.class,AbstractEntityCitizen.class,rawType);
        gather.setAccessible(true);
        boolean[] cancelled={false};
        int[] phase={0};
        boolean[] hired={false};
        String[] last={"not started"};
        java.util.function.Consumer<net.neoforged.neoforge.event.entity.player.PlayerInteractEvent.RightClickBlock> deny=e->{
            if(e.getEntity()==owner){cancelled[0]=true;e.setCanceled(true);}
        };
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(deny);
        test.succeedWhen(()->{
            colony.getPackageManager().getCloseSubscribers().add(owner);
            try{last[0]=phase[0]<2?(String)review.invoke(null,colony,level,hall,rack,worker):(String)gather.invoke(null,colony,level,hall,rack,worker,flintTask);}catch(ReflectiveOperationException e){throw new IllegalStateException(e);}
            if(phase[0]==0){
                test.assertTrue(cancelled[0],"Waiting to reach the worksite and exercise native cancellation: "+last[0]);
                test.assertTrue(bag.getStackInSlot(0).is(Items.GRAVEL) && bag.getStackInSlot(0).getCount()==2,
                    "Cancelled native placement must preserve the paid gravel");
                var at=BlockPos.of(worker.getPersistentData().getLong("colonyautopilot:gravel_worksite"));
                test.assertTrue(level.isEmptyBlock(at),"Cancelled placement must leave the world unchanged");
                net.neoforged.neoforge.common.NeoForge.EVENT_BUS.unregister(deny);
                phase[0]=1;
            }
            if(phase[0]==1){
                var at=BlockPos.of(worker.getPersistentData().getLong("colonyautopilot:gravel_worksite"));
                test.assertTrue(level.getBlockState(at).is(Blocks.GRAVEL),"Waiting for physical paid placement: "+last[0]);
                test.assertTrue(bag.getStackInSlot(0).is(Items.GRAVEL) && bag.getStackInSlot(0).getCount()==1,"Native placement must consume exactly one of the two carried blocks");
                // Round-trip saved metadata without manufacturing a block or stack.
                var memory=worker.getPersistentData().copy();
                worker.getPersistentData().remove("colonyautopilot:gravel_worksite");
                worker.getPersistentData().merge(memory);
                phase[0]=2;
            }
            int flint=0,gravel=0;
            for(int i=0;i<bag.getSlots();i++){
                var s=bag.getStackInSlot(i);
                if(s.is(Items.FLINT)){flint+=s.getCount();}
                if(s.is(Items.GRAVEL)){gravel+=s.getCount();}
            }
            if(flint>0 && !hired[0]){
                var tower=NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutGuardTower,center.east(26),"military/guardtower",1);
                var seat=tower.getModuleMatching(com.minecolonies.core.colony.buildings.modules.GuardBuildingModule.class,
                    module->module.getJobEntry()==com.minecolonies.api.colony.jobs.ModJobs.knight.get());
                test.assertTrue(seat!=null && seat.assignCitizen(person),"The real tower must hire the carrier during the supply handoff");
                hired[0]=true;
                try{
                    var food=Class.forName("com.backwards.colonyautopilot.FoundingFood").getDeclaredMethod("foundingSpecialist",com.minecolonies.api.colony.ICitizenData.class);
                    food.setAccessible(true);
                    test.assertTrue((boolean)food.invoke(null,person),"A newly hired guard must remain eligible for emergency founding meals");
                }catch(ReflectiveOperationException e){throw new IllegalStateException(e);}
            }
            int storedFlint=0,storedGravel=0;
            for(int i=0;i<rack.getInventory().getSlots();i++){
                var s=rack.getInventory().getStackInSlot(i);
                if(s.is(Items.FLINT)){storedFlint+=s.getCount();}
                if(s.is(Items.GRAVEL)){storedGravel+=s.getCount();}
            }
            int worldGravel=worker.getPersistentData().contains("colonyautopilot:gravel_worksite")
                && level.getBlockState(BlockPos.of(worker.getPersistentData().getLong("colonyautopilot:gravel_worksite"))).is(Blocks.GRAVEL)?1:0;
            if(flint+gravel+worldGravel+storedFlint+storedGravel>2){throw new IllegalStateException("Native gravel work duplicated its paid material");}
            test.assertTrue(hired[0] && storedFlint==1 && storedGravel==1 && flint==0 && gravel==0 && worldGravel==0,"Waiting for native flint and leftover gravel to reach Hall storage after hiring: "+last[0]+" at "+worker.blockPosition());
            test.assertTrue(!worker.getPersistentData().contains("colonyautopilot:gravel_worksite"),"Successful flint must release the saved worksite");
            manager.deleteColonyByWorld(colony.getID(),false,level);
        });
    }
}
