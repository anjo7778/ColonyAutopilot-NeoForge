package fixture;

import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("colonyautopilot_prepared")
@PrefixGameTestTemplate(false)
public final class PreparedColonyGameTest {
   @GameTest(template = "colony", timeoutTicks = 40000)
   public static void preparedSettlementAdmitsItsDeclaredSeedAndStartsNativeWork(GameTestHelper test) {
      PreparedColonyScenario.start(test, false);
   }
}
