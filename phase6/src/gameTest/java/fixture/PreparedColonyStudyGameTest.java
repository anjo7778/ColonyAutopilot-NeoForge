package fixture;

import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("colonyautopilot_prepared_study")
@PrefixGameTestTemplate(false)
public final class PreparedColonyStudyGameTest {
   @GameTest(template = "colony", timeoutTicks = 990000)
   public static void paidUniversityStudy(GameTestHelper test) {
      PreparedColonyScenario.start(test, true, false, false, true);
   }
}
