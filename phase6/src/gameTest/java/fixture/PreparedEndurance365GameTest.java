package fixture;

import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("colonyautopilot_prepared_endurance365")
@PrefixGameTestTemplate(false)
public final class PreparedEndurance365GameTest {
    @GameTest(template = "colony", timeoutTicks = 8800000)
    public static void continuousPaidObservation365(GameTestHelper test) {
        PreparedColonyScenario.start(test, true, true, false, false, new EnduranceWindow(365));
    }
}
