// GPL-3.0. This fixture is loaded only by the headless test server.
package fixture;

import com.ldtteam.structurize.blueprints.v1.Blueprint;
import com.ldtteam.structurize.storage.StructurePackMeta;
import com.ldtteam.structurize.storage.StructurePacks;
import com.minecolonies.api.blocks.ModBlocks;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.Block;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.lang.reflect.Method;
import java.util.concurrent.CompletableFuture;

@GameTestHolder("colonyautopilot_gametest")
@PrefixGameTestTemplate(false)
public final class NativeSchematicSelectionGameTests
{
    private static final String PACK = "Caledonia";
    private static final String MAIN = "fundamentals/residence1.blueprint";
    private static final String UPGRADE = "fundamentals/residence2.blueprint";

    @GameTest(template = "colony", batch = "native_schematic_selection", timeoutTicks = 400)
    public static void nativePlacementVerifiesPrimaryAnchorAndAuthoredLevel(final GameTestHelper test)
    {
        final StructurePackMeta pack = StructurePacks.getStructurePack(PACK);
        if (pack == null)
        {
            test.runAfterDelay(10, () -> nativePlacementVerifiesPrimaryAnchorAndAuthoredLevel(test));
            return;
        }
        final var registry = test.getLevel().registryAccess();
        final var firstLevel = StructurePacks.getBlueprintFuture(PACK, MAIN, true, registry);
        final var secondLevel = StructurePacks.getBlueprintFuture(PACK, UPGRADE, true, registry);
        test.succeedWhen(() -> {
            final Blueprint first = loaded(test, firstLevel);
            final Blueprint second = loaded(test, secondLevel);
            test.assertTrue(MAIN.equals(path(pack, first, ModBlocks.blockHutHome)),
              "A real level-one Residence did not retain its exact usable style path");
            test.assertTrue(path(pack, first, ModBlocks.blockHutBuilder) == null
              && path(pack, second, ModBlocks.blockHutHome) == null,
              "An incompatible primary hut or level-two native blueprint passed the placement check");
            final String filename = second.getFileName();
            try
            {
                // A misleading filename does not make the primary block entity a level-one blueprint.
                second.setFileName(first.getFileName());
                test.assertTrue(path(pack, second, ModBlocks.blockHutHome) == null,
                  "A level-two native blueprint renamed to level one passed the placement check");
            }
            finally
            {
                second.setFileName(filename);
            }
        });
    }

    private static Blueprint loaded(final GameTestHelper test, final CompletableFuture<Blueprint> future)
    {
        test.assertTrue(future.isDone(), "Waiting for the native structure pack");
        final Blueprint blueprint = future.getNow(null);
        test.assertTrue(blueprint != null, "Expected native schematic is unavailable");
        return blueprint;
    }

    private static String path(final StructurePackMeta pack, final Blueprint blueprint, final Block expected)
    {
        try
        {
            final Class<?> helper = Class.forName("com.backwards.colonyautopilot.PlacementDesign");
            final Method method = helper.getDeclaredMethod("levelOnePath", StructurePackMeta.class, Blueprint.class, Block.class);
            method.setAccessible(true);
            return (String) method.invoke(null, pack, blueprint, expected);
        }
        catch (final ReflectiveOperationException e)
        {
            throw new IllegalStateException("Could not call the native placement verifier", e);
        }
    }
}
