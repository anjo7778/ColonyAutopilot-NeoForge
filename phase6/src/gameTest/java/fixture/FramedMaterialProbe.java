package fixture;

import com.ldtteam.domumornamentum.client.model.data.MaterialTextureData;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.crafting.GenericRecipe;
import com.minecolonies.core.colony.buildings.modules.AbstractCraftingBuildingModule;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Uses the exact texture map recorded in the native Caledonia Residence bill. */
public final class FramedMaterialProbe {
    static ItemStack residenceMaterial(){
        var item=BuiltInRegistries.ITEM.get(ResourceLocation.parse("domum_ornamentum:framed"));
        var wanted=new ItemStack(item);
        new MaterialTextureData(Map.of(ResourceLocation.parse("minecraft:block/oak_planks"),Blocks.SPRUCE_PLANKS,
            ResourceLocation.parse("minecraft:block/dark_oak_planks"),Blocks.COBBLESTONE)).writeToItemStack(wanted);
        return wanted;
    }
    public static List<String> accepting(ServerLevel level,List<IBuilding> huts) throws ReflectiveOperationException{
        var wanted=residenceMaterial();
        var registry=Class.forName("com.backwards.colonyautopilot.RegistryRecipes");
        var constructor=registry.getDeclaredConstructor();constructor.setAccessible(true);
        var outputs=registry.getDeclaredMethod("forOutput",ServerLevel.class,ItemStack.class);outputs.setAccessible(true);
        var recipes=(List<?>)outputs.invoke(constructor.newInstance(),level,wanted);
        var template=Class.forName("com.backwards.colonyautopilot.RegistryRecipes$Template");
        var kind=template.getDeclaredMethod("craftingType");kind.setAccessible(true);
        var assemble=template.getDeclaredMethod("storage",ServerLevel.class,List.class);assemble.setAccessible(true);
        var variants=template.getDeclaredMethod("workplaceVariants",AbstractCraftingBuildingModule.class,java.util.function.ToIntFunction.class);variants.setAccessible(true);
        var result=new ArrayList<String>();
        for(var hut:huts){
            for(var module:hut.getModules(AbstractCraftingBuildingModule.class)){
                for(var recipe:recipes){
                    if(!module.canLearn((com.minecolonies.api.crafting.registry.CraftingType)kind.invoke(recipe))){continue;}
                    java.util.function.ToIntFunction<ItemStack> stock=s->64;
                    var choices=(List<?>)variants.invoke(recipe,module,stock);
                    com.mojang.logging.LogUtils.getLogger().info("Residence probe {} level {}: {} accepts cutter, {} ingredient combinations",hut.getBuildingDisplayName(),hut.getBuildingLevel(),module.getClass().getSimpleName(),choices.size());
                    for(var inputs:choices){
                        var storage=(com.minecolonies.api.crafting.IRecipeStorage)assemble.invoke(recipe,level,inputs);
                        com.mojang.logging.LogUtils.getLogger().info("Residence probe {} assembled {} from {}",hut.getBuildingDisplayName(),storage==null?"no exact output":storage.getPrimaryOutput(),inputs);
                        if(storage!=null && module.isRecipeCompatible(GenericRecipe.builder(storage).build())){
                            result.add(hut.getBuildingDisplayName()+" level "+hut.getBuildingLevel());break;
                        }
                    }
                }
            }
        }
        com.mojang.logging.LogUtils.getLogger().info("Caledonia Residence framed cobblestone: {} registered recipes; accepting native modules {}",recipes.size(),result);
        return result;
    }
}
