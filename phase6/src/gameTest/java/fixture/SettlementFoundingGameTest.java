package fixture;

import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("colonyautopilot_settlement")
@PrefixGameTestTemplate(false)
public final class SettlementFoundingGameTest {
    @GameTest(template="colony",timeoutTicks=960500)
    public static void oneTownHallDevelopsWorkplacesHomesAndResearch(GameTestHelper test){
        TownHallFoundingGameTest.runFounding(test,false,true,true,true);
    }
}
