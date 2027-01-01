// GPL-3.0. This fixture queries the real registered MineColonies and Minecraft registries.
package fixture;

import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.buildings.registry.IBuildingRegistry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

@GameTestHolder("colonyautopilot_gametest")
@PrefixGameTestTemplate(false)
public final class RegisteredHutsGameTests
{
    @GameTest(template = "colony", batch = "registered_hut_ids")
    public static void resolvesRegisteredBuildingAndLegacyBlockIds(final GameTestHelper test) throws ReflectiveOperationException, java.io.IOException
    {
        final var registry = IBuildingRegistry.getInstance();
        final var nativeId = registry.stream().filter(row -> row.getBuildingBlock() == ModBlocks.blockHutLumberjack)
          .findFirst().orElseThrow().getRegistryName();
        final var legacyId = BuiltInRegistries.BLOCK.getKey(ModBlocks.blockHutLumberjack);
        final var resolver = declared(Class.forName("com.backwards.colonyautopilot.RegisteredHuts"), "resolve", String.class);
        final Object nativeLookup = resolver.invoke(null, nativeId.toString());
        final var block = declared(nativeLookup.getClass(), "block");
        test.assertTrue(block.invoke(nativeLookup) == ModBlocks.blockHutLumberjack
          && block.invoke(resolver.invoke(null, legacyId.toString())) == ModBlocks.blockHutLumberjack,
          "The real building and block registry IDs did not resolve to the same Forester hut");
        for (final String badId : new String[] {"minecraft:oak_planks", "optional_missing_addon:workshop", "BAD_ID"})
        {
            final Object refused = resolver.invoke(null, badId);
            final String reason = (String) declared(refused.getClass(), "refusal").invoke(refused);
            test.assertTrue(block.invoke(refused) == null && reason != null, "Invalid growth identifier passed native hut validation: " + badId);
        }
        final var load = declared(Class.forName("com.backwards.colonyautopilot.GrowthPlanLoader"), "loadOrCreate", Path.class);
        final Path file = Files.createTempFile(Path.of("."), "registered-hut-plan-", ".json");
        try
        {
            final String plan = "[{\"hut\":\"" + nativeId + "\",\"name\":\"Native\",\"targetCount\":2},"
              + "{\"hut\":\"missing_addon:workshop\"},{\"hut\":\"" + legacyId + "\",\"name\":\"Legacy\",\"targetLevel\":3}]";
            Files.writeString(file, plan);
            final List<?> steps = (List<?>) load.invoke(null, file);
            test.assertTrue(steps.size() == 2 && Files.readString(file).equals(plan), "Growth plan dropped legitimate steps or rewrote the author's file");
            final var first = steps.getFirst();
            final var last = steps.getLast();
            test.assertTrue("Native".equals(declared(first.getClass(), "name").invoke(first))
              && Integer.valueOf(2).equals(declared(first.getClass(), "targetCount").invoke(first))
              && "Legacy".equals(declared(last.getClass(), "name").invoke(last))
              && Integer.valueOf(3).equals(declared(last.getClass(), "targetLevel").invoke(last)), "Growth plan changed step order or targets");
            Files.writeString(file, "[]");
            test.assertTrue(((List<?>) load.invoke(null, file)).isEmpty(), "An explicitly empty legacy plan no longer stays idle");
        }
        finally
        {
            Files.deleteIfExists(file);
        }
        test.succeed();
    }

    private static Method declared(final Class<?> type, final String name, final Class<?>... parameters) throws ReflectiveOperationException
    {
        final var method = type.getDeclaredMethod(name, parameters);
        method.setAccessible(true);
        return method;
    }
}
