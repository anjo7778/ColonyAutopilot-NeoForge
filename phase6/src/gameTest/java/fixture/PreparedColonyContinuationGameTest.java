package fixture;

import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("colonyautopilot_prepared_continuation")
@PrefixGameTestTemplate(false)
public final class PreparedColonyContinuationGameTest {
   @GameTest(template = "colony", timeoutTicks = 2200000)
   public static void observeExtendedPaidProgress(GameTestHelper test) {
      PreparedColonyScenario.start(test, true, true);
   }
}
