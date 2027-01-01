// GPL-3.0. Disposable native compost/growth/harvest scenario.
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
public final class FoundingDyeGameTests {
    @GameTest(template="colony",batch="founding_dye",timeoutTicks=10000)
    public static void surplusSeedsFundNativeCompostFlowersAndDye(GameTestHelper test) throws Exception {
        var level=test.getLevel();
        var center=test.absolutePos(new BlockPos(17000,80,10));
        var owner=FakePlayerFactory.get(level,new GameProfile(java.util.UUID.fromString("8c910981-4e54-42a7-8aab-55b393f56b20"),"DyeFounder"));
        owner.setPos(net.minecraft.world.phys.Vec3.atBottomCenterOf(center));
        level.addNewPlayer(owner);
        var manager=IColonyManager.getInstance();
        var colony=(Colony)manager.createColony(level,center,owner,"Paid founding dye","Caledonia");
        com.backwards.colonyautopilot.ColonySettings.set(colony,
            com.backwards.colonyautopilot.ColonySettings.key("growth.expansion"),"false","GameTest",false);
        NativeCoordinatedSiteGameTests.prepareGround(test,colony,center);
        for(int x=(center.getX()-32)>>4;x<=(center.getX()+32)>>4;x++){
            for(int z=(center.getZ()-32)>>4;z<=(center.getZ()+32)>>4;z++){level.setChunkForced(x,z,true);}
        }
        var hall=NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutTownHall,center,"fundamentals/townhall",1);
        var rack=(TileEntityRack)level.getBlockEntity(center);
        level.setBlockAndUpdate(center.west(),Blocks.CRAFTING_TABLE.defaultBlockState());
        rack.getPersistentData().putLong("colonyautopilot:founding_table",center.west().asLong());
        rack.getInventory().setStackInSlot(0,new ItemStack(Items.OAK_PLANKS,16));
        var person=colony.getCitizenManager().createAndRegisterCivilianData();
        colony.getCitizenManager().spawnOrCreateCivilian(person,level,java.util.List.of(center.east(),center.north(),center.south()),true);
        person.setSaturation(20);
        var worker=person.getEntity().orElseThrow();
        for(int slot=0;slot<8;slot++){person.getInventory().setStackInSlot(slot,new ItemStack(Items.WHEAT_SEEDS,64));}
        var review=Class.forName("com.backwards.colonyautopilot.FoundingDyes").getDeclaredMethod("review",IColony.class,ServerLevel.class,IBuilding.class,TileEntityRack.class,AbstractEntityCitizen.class,java.util.List.class);
        review.setAccessible(true);
        var craft=Class.forName("com.backwards.colonyautopilot.HutRecipeProcurement").getDeclaredMethod("foundingMealCraft",IColony.class,ServerLevel.class,IBuilding.class,AbstractEntityCitizen.class,ItemStack.class,boolean.class);
        craft.setAccessible(true);
        var options=craft.getDeclaringClass().getDeclaredMethod("foundingDyeFlowers",ServerLevel.class,ItemStack.class);
        options.setAccessible(true);
        @SuppressWarnings("unchecked") var flowers=(java.util.List<ItemStack>)options.invoke(null,level,new ItemStack(Items.RED_DYE));
        test.assertTrue(flowers.stream().anyMatch(s->s.is(Items.POPPY)) && flowers.stream().anyMatch(s->s.is(Items.RED_TULIP)),
            "Padded empty crafting slots must not hide registered single-flower dye recipes");
        String[] action={"not started"};
        boolean[] grew={false};
        test.succeedWhen(()->{
            colony.getPackageManager().getCloseSubscribers().add(owner);
            if(level.getGameTime()%5==0){
                try{
                    if(count(rack.getInventory(),Items.POPPY)+count(rack.getInventory(),Items.RED_TULIP)>0){
                        action[0]=String.valueOf(craft.invoke(null,colony,level,hall,worker,new ItemStack(Items.RED_DYE),false));
                    }else{
                        action[0]=String.valueOf(review.invoke(null,colony,level,hall,rack,worker,flowers));
                        grew[0]|=action[0].contains("used actual bone meal");
                    }
                }catch(ReflectiveOperationException e){throw new IllegalStateException(e);}
            }
            int seeds=count(person.getInventory(),Items.WHEAT_SEEDS)+count(rack.getInventory(),Items.WHEAT_SEEDS);
            if(level.getGameTime()%1000==0){
                com.mojang.logging.LogUtils.getLogger().info("Founding dye: {} at {}, seeds {}, grew {}, biome {}, Hall {}",action[0],worker.blockPosition(),seeds,grew[0],level.getBiome(center).unwrapKey(),
                    java.util.stream.IntStream.range(0,rack.getInventory().getSlots()).mapToObj(rack.getInventory()::getStackInSlot).filter(s->!s.isEmpty()).toList());
            }
            test.assertTrue(seeds>=64,"Native compost must preserve a full planting reserve");
            test.assertTrue(grew[0] && count(rack.getInventory(),Items.RED_DYE)>0,"Waiting for paid compost, native flower growth/harvest and registered dye crafting: "+action[0]);
            test.assertTrue(seeds<512 && count(rack.getInventory(),Items.OAK_PLANKS)<16,"Real seeds and planks must pay for dye production and the composter");
            manager.deleteColonyByWorld(colony.getID(),false,level);
        });
    }
    private static int count(net.neoforged.neoforge.items.IItemHandler inv,net.minecraft.world.item.Item item){
        int sum=0;
        for(int i=0;i<inv.getSlots();i++){if(inv.getStackInSlot(i).is(item)){sum+=inv.getStackInSlot(i).getCount();}}
        return sum;
    }
}
