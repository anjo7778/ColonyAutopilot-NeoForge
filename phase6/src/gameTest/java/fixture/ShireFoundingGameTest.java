// GPL-3.0. Same strict valley start; only the selected native style changes.
package fixture;

import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("colonyautopilot_founding_shire")
@PrefixGameTestTemplate(false)
public final class ShireFoundingGameTest
{
    @GameTest(template = "colony", timeoutTicks = 480_500)
    public static void emptyShireTownHallCompletesItsNativeStaffedBuilder(final GameTestHelper test)
    {
        TownHallFoundingGameTest.runFounding(test, false, true, true, false, "Shire");
    }
}
