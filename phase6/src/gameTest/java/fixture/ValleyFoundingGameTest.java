package fixture;

import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("colonyautopilot_founding_valley")
@PrefixGameTestTemplate(false)
public final class ValleyFoundingGameTest {
    @GameTest(template="colony",timeoutTicks=480500)
    public static void townHallOnSolidEarthCompletesFirstStaffedBuilder(GameTestHelper test){
        TownHallFoundingGameTest.runFounding(test,false,true,true);
    }
}
