package fixture;

import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("colonyautopilot_founding_order")
@PrefixGameTestTemplate(false)
public final class FoundingOrderGameTest {
    @GameTest(template="colony",timeoutTicks=48500)
    public static void emptyTownHallProducesAClaimedBuilderOrder(GameTestHelper test) {
        TownHallFoundingGameTest.runFounding(test,true);
    }
}
