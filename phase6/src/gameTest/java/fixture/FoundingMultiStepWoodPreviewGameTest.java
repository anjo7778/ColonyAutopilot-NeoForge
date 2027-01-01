// GPL-3.0. Native recipe/TileEntityRack regression for paid founding wood previews.
package fixture;

import com.backwards.colonyautopilot.ColonySettings;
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
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.StonecutterRecipe;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.items.IItemHandlerModifiable;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * A two-stage registered conversion leaves three paid intermediate planks.
 * It cannot fit in a one-slot carried parcel, but it can fit in a Town Hall
 * rack. Preview must honor Hall slot limits, all reserved inputs and real
 * native recipes while leaving the rack and the actual Builder bill untouched.
 */
@GameTestHolder("colonyautopilot_wood_preview")
@PrefixGameTestTemplate(false)
public final class FoundingMultiStepWoodPreviewGameTest {
    private static Method method(String name, Class<?>... params) throws Exception {
        var m=Class.forName("com.backwards.colonyautopilot.CitizenWoodConversion")
            .getDeclaredMethod(name,params);
        m.setAccessible(true);
        return m;
    }

    private static void clear(IItemHandlerModifiable stock) {
        for(int i=0;i<stock.getSlots();i++){stock.setStackInSlot(i,ItemStack.EMPTY);}
    }

    @GameTest(template="colony",templateNamespace="colonyautopilot_wood_preview",
        batch="founding_multi_step_wood_preview",timeoutTicks=600)
    public static void hallPreviewAllowsLeftoversButNeverSpendsReservedOrOverflowingStock(GameTestHelper test) throws Exception {
        var level=test.getLevel();
        var manager=IColonyManager.getInstance();
        var at=test.absolutePos(new BlockPos(5,3,5));
        var owner=FakePlayerFactory.get(level,new GameProfile(UUID.randomUUID(),"WoodPreview"));
        Colony colony=null;
        var oldRecipes=new ArrayList<RecipeHolder<?>>(level.getRecipeManager().getRecipes());
        Method clearCache=method("clear");
        try {
            colony=(Colony)manager.createColony(level,at,owner,"Wood preview","Caledonia");
            NativeCoordinatedSiteGameTests.prepareGround(test,colony,at);
            NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutTownHall,at,
                "fundamentals/townhall",0);
            var rack=(TileEntityRack)level.getBlockEntity(at);
            test.assertTrue(rack!=null,"The native Town Hall rack must exist");
            var inv=rack.getInventory();
            clear(inv);
            var from=new ItemStack(Items.OAK_LOG);
            var intermediate=new ItemStack(Items.SPRUCE_PLANKS,4);
            var wanted=new ItemStack(Items.BIRCH_STAIRS);
            var first=ResourceLocation.fromNamespaceAndPath("colonyautopilot_wood_preview","oak_to_four_spruce");
            var second=ResourceLocation.fromNamespaceAndPath("colonyautopilot_wood_preview","spruce_to_birch_stairs");
            var recipes=new ArrayList<RecipeHolder<?>>(oldRecipes);
            recipes.add(new RecipeHolder<>(first,new StonecutterRecipe("",
                Ingredient.of(Items.OAK_LOG),intermediate)));
            recipes.add(new RecipeHolder<>(second,new StonecutterRecipe("",
                Ingredient.of(Items.SPRUCE_PLANKS),wanted)));
            level.getRecipeManager().replaceRecipes(recipes);
            clearCache.invoke(null);

            var carried=method("carriedResult",ServerLevel.class,ItemStack.class,ItemStack.class);
            var station=method("foundingStationInput",ServerLevel.class,TileEntityRack.class,List.class);
            var convert=method("convert",ServerLevel.class,IItemHandlerModifiable.class,
                ItemStack.class,Predicate.class);
            Predicate<ItemStack> spare=item->true;

            test.assertTrue(((ItemStack)carried.invoke(null,level,from,wanted)).isEmpty(),
                "The Carpenter one-slot carry must still reject intermediate leftovers");
            inv.setStackInSlot(0,from.copy());
            var planned=(ItemStack)station.invoke(null,level,rack,List.of(wanted));
            test.assertTrue(ItemStack.isSameItemSameComponents(planned,from)
                    && inv.getStackInSlot(0).getCount()==1
                    && inv.getStackInSlot(1).isEmpty(),
                "A valid Hall station demand must not consume or materialize any input/output");

            planned=(ItemStack)station.invoke(null,level,rack,List.of(from,wanted));
            test.assertTrue(planned.isEmpty() && inv.getStackInSlot(0).getCount()==1,
                "A native bill reserving the sole log must prevent conversion");
            inv.setStackInSlot(0,from.copyWithCount(2));
            planned=(ItemStack)station.invoke(null,level,rack,List.of(from,wanted));
            test.assertTrue(ItemStack.isSameItemSameComponents(planned,from)
                    && inv.getStackInSlot(0).getCount()==2,
                "One physically spare log must fund the route without spending the reserved log");

            for(int slot=0;slot<inv.getSlots();slot++){
                inv.setStackInSlot(slot,new ItemStack(Items.COBBLESTONE,64));
            }
            inv.setStackInSlot(0,from.copyWithCount(64));
            test.assertTrue(((ItemStack)station.invoke(null,level,rack,List.of(wanted))).isEmpty()
                    && inv.getStackInSlot(0).getCount()==64,
                "A full Hall rack cannot preview a route whose two outputs have nowhere to fit");

            clear(inv);
            inv.setStackInSlot(0,from.copy());
            test.assertTrue(convert.invoke(null,level,inv,wanted,spare)!=null,
                "The rack transaction must commit the same exact registered recipe admitted by its preview");
            int logs=0,planks=0,stairs=0;
            for(int slot=0;slot<inv.getSlots();slot++){
                var item=inv.getStackInSlot(slot);
                if(item.is(Items.OAK_LOG)){logs+=item.getCount();}
                if(item.is(Items.SPRUCE_PLANKS)){planks+=item.getCount();}
                if(item.is(Items.BIRCH_STAIRS)){stairs+=item.getCount();}
            }
            test.assertTrue(logs==0 && planks==3 && stairs==1,
                "One paid log must leave exactly 3 intermediate planks and 1 finished stair");
            test.succeed();
        } finally {
            level.getRecipeManager().replaceRecipes(oldRecipes);
            clearCache.invoke(null);
            if(colony!=null){manager.deleteColonyByWorld(colony.getID(),false,level);}
        }
    }

    /**
     * This finite-input control exercises the real founding entry point and a
     * paid station installation. Actor positions are arranged at interaction
     * boundaries; it does not claim a naturally scheduled journey or startup.
     */
    @GameTest(template="colony",templateNamespace="colonyautopilot_wood_preview",
        batch="founding_multi_step_paid_station",timeoutTicks=600)
    public static void foundingBillInstallsPaidStationAndHonorsSpendingBeforeConversion(GameTestHelper test) throws Exception {
        var level=test.getLevel();
        var manager=IColonyManager.getInstance();
        var at=test.absolutePos(new BlockPos(5,3,5));
        var owner=FakePlayerFactory.get(level,new GameProfile(UUID.randomUUID(),"WoodStation"));
        Colony colony=null;
        var oldRecipes=new ArrayList<RecipeHolder<?>>(level.getRecipeManager().getRecipes());
        Method clearCache=method("clear");
        try {
            colony=(Colony)manager.createColony(level,at,owner,"Wood station","Caledonia");
            NativeCoordinatedSiteGameTests.prepareGround(test,colony,at);
            var hall=NativeStrategicGovernorGameTests.hut(test,colony,ModBlocks.blockHutTownHall,at,
                "fundamentals/townhall",0);
            var rack=(TileEntityRack)level.getBlockEntity(at);
            var inv=rack.getInventory();
            clear(inv);
            var from=new ItemStack(Items.OAK_LOG);
            var wanted=new ItemStack(Items.BIRCH_STAIRS);
            var recipes=new ArrayList<RecipeHolder<?>>(oldRecipes);
            recipes.add(new RecipeHolder<>(ResourceLocation.fromNamespaceAndPath("colonyautopilot_wood_preview","station_oak_to_four_spruce"),
                new StonecutterRecipe("",Ingredient.of(Items.OAK_LOG),new ItemStack(Items.SPRUCE_PLANKS,4))));
            recipes.add(new RecipeHolder<>(ResourceLocation.fromNamespaceAndPath("colonyautopilot_wood_preview","station_spruce_to_birch_stairs"),
                new StonecutterRecipe("",Ingredient.of(Items.SPRUCE_PLANKS),wanted)));
            level.getRecipeManager().replaceRecipes(recipes);
            clearCache.invoke(null);

            var person=colony.getCitizenManager().createAndRegisterCivilianData();
            var stand=at.south().east();
            colony.getCitizenManager().spawnOrCreateCivilian(person,level,List.of(stand),true);
            var actor=person.getEntity().orElseThrow();
            person.setSaturation(20);actor.setNoAi(true);
            actor.setPos(stand.getX()+0.5,stand.getY(),stand.getZ()+0.5);
            clear(person.getInventory());
            inv.setStackInSlot(0,from.copyWithCount(2));
            inv.setStackInSlot(1,new ItemStack(Items.STONECUTTER));
            var bill=List.of(from,wanted);
            var review=method("foundingBill",IColony.class,ServerLevel.class,IBuilding.class,
                TileEntityRack.class,AbstractEntityCitizen.class,List.class);
            setting(test,colony,"strategy.enabled","true");
            setting(test,colony,"strategy.mode","auto");
            setting(test,colony,"planning.citizenWoodConversion","true");
            setting(test,colony,"strategy.allowSpending","false");
            var unchanged=snapshot(inv);
            test.assertTrue(review.invoke(null,colony,level,hall,rack,actor,bill)==null
                    && matches(inv,unchanged) && !rack.getPersistentData().contains("colonyautopilot:founding_stonecutter"),
                "Withheld spending must prevent both station placement and paid conversion");

            setting(test,colony,"strategy.allowSpending","true");
            setting(test,colony,"planning.citizenWoodConversion","false");
            test.assertTrue(review.invoke(null,colony,level,hall,rack,actor,bill)==null
                    && matches(inv,unchanged) && !rack.getPersistentData().contains("colonyautopilot:founding_stonecutter"),
                "Disabled citizen wood conversion must preserve the paid station and both logs");
            setting(test,colony,"planning.citizenWoodConversion","true");
            var action=review.invoke(null,colony,level,hall,rack,actor,bill);
            test.assertTrue(count(inv,Items.STONECUTTER)==0 && count(inv,Items.OAK_LOG)==2
                    && rack.getPersistentData().contains("colonyautopilot:founding_stonecutter"),
                "The eligible multistep bill must install exactly its one paid station before spending wood: "+action);
            var cutter=BlockPos.of(rack.getPersistentData().getLong("colonyautopilot:founding_stonecutter"));
            test.assertTrue(level.getBlockState(cutter).is(Blocks.STONECUTTER),
                "A consumed station item must correspond to its actual native placed block");
            actor.setPos(cutter.getX()+0.5,cutter.getY()+1,cutter.getZ()+0.5);
            action=review.invoke(null,colony,level,hall,rack,actor,bill);
            test.assertTrue(count(inv,Items.OAK_LOG)==1 && count(inv,Items.SPRUCE_PLANKS)==3
                    && count(inv,Items.BIRCH_STAIRS)==1 && count(inv,Items.STONECUTTER)==0,
                "The real founding station must spend one spare log and retain its reserved log plus exact leftovers: "+action);
            unchanged=snapshot(inv);
            test.assertTrue(review.invoke(null,colony,level,hall,rack,actor,bill)==null && matches(inv,unchanged),
                "An already funded bill must not repeat the conversion or consume its reserved log");
            test.succeed();
        } finally {
            level.getRecipeManager().replaceRecipes(oldRecipes);
            clearCache.invoke(null);
            if(colony!=null){manager.deleteColonyByWorld(colony.getID(),false,level);}
        }
    }

    private static List<ItemStack> snapshot(IItemHandlerModifiable stock){
        var result=new ArrayList<ItemStack>();
        for(int slot=0;slot<stock.getSlots();slot++){result.add(stock.getStackInSlot(slot).copy());}
        return result;
    }

    private static boolean matches(IItemHandlerModifiable stock,List<ItemStack> before){
        if(stock.getSlots()!=before.size()){return false;}
        for(int slot=0;slot<stock.getSlots();slot++){
            if(!ItemStack.matches(stock.getStackInSlot(slot),before.get(slot))){return false;}
        }
        return true;
    }

    private static int count(IItemHandlerModifiable stock,net.minecraft.world.item.Item item){
        int result=0;
        for(int slot=0;slot<stock.getSlots();slot++){
            var present=stock.getStackInSlot(slot);
            if(present.is(item)){result+=present.getCount();}
        }
        return result;
    }

    private static void setting(GameTestHelper test,IColony colony,String key,String value){
        test.assertTrue(ColonySettings.set(colony,ColonySettings.key(key),value,"GameTest",false)==null,
            "Invalid wood fixture setting: "+key);
    }
}
