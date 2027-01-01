// GPL-3.0. Focused entry point; the underlying regression remains in the default suite.
package fixture;

import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("colonyautopilot_style")
@PrefixGameTestTemplate(false)
public final class StyleCompatibilityGameTest
{
    @GameTest(template = "colony", batch = "style_compatibility", timeoutTicks = 500)
    public static void preservesShireHutsAfterCaledoniaDefaultSelection(final GameTestHelper test)
    {
        NativeColonyStyleGameTests.townHallDefaultPreservesManualHutAndRetriesNativeStylePlanning(test);
    }
}
