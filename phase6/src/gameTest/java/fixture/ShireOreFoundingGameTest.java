// GPL-3.0. Strict native start with three pre-start raw ore blocks outside Shire's Hall footprint.
package fixture;

import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("colonyautopilot_founding_shire_ore")
@PrefixGameTestTemplate(false)
public final class ShireOreFoundingGameTest
{
    @GameTest(template = "colony", timeoutTicks = 480_500)
    public static void emptyShireHallUsesRawOreForItsNativeFirstBuilder(final GameTestHelper test)
    {
        TownHallFoundingGameTest.runFounding(test, false, true, true, false, "Shire", true);
    }
}
