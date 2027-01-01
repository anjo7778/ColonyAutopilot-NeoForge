// GPL-3.0. Requires the actual Ars Nouveau mod in the disposable runtime.
package fixture;

@net.neoforged.neoforge.gametest.GameTestHolder("colonyautopilot_archwood")
@net.neoforged.neoforge.gametest.PrefixGameTestTemplate(false)
public final class ArchwoodGameTests {
    @net.minecraft.gametest.framework.GameTest(template="colony",timeoutTicks=500)
    public static void carpenterLearnsRegisteredArchwoodSticks(net.minecraft.gametest.framework.GameTestHelper test) throws Exception {
        var planks=net.minecraft.core.registries.BuiltInRegistries.ITEM.getOptional(
            net.minecraft.resources.ResourceLocation.parse("ars_nouveau:archwood_planks")).orElseThrow();
        var log=net.minecraft.core.registries.BuiltInRegistries.ITEM.getOptional(
            net.minecraft.resources.ResourceLocation.parse("ars_nouveau:red_archwood_log")).orElseThrow();
        var input=net.minecraft.world.item.crafting.CraftingInput.of(1,1,java.util.List.of(new net.minecraft.world.item.ItemStack(log)));
        var recipe=test.getLevel().getRecipeManager().getRecipeFor(net.minecraft.world.item.crafting.RecipeType.CRAFTING,input,test.getLevel()).orElseThrow();
        var result=recipe.value().assemble(input,test.getLevel().registryAccess());
        test.assertTrue(result.is(planks) && result.getCount()==4,"Actual Blazing Archwood recipe must yield four tagged planks");
        test.assertTrue(result.is(net.minecraft.tags.ItemTags.PLANKS),"Archwood planks must participate in the loaded planks tag");
        FoundingTableGameTest.verifyLocalStickLesson(test,planks);
    }
}
