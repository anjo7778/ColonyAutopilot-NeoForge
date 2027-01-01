package fixture;

import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("colonyautopilot_founding_hills")
@PrefixGameTestTemplate(false)
public final class ResourceRichFoundingGameTest {
    @GameTest(template="colony",timeoutTicks=193000)
    public static void firstBuilderCompletesBesideTimberStoneAndSoil(GameTestHelper test) {
        TownHallFoundingGameTest.runFounding(test,false,true);
    }
}
