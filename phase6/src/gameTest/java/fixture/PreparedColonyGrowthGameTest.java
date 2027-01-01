package fixture;

import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("colonyautopilot_prepared_growth")
@PrefixGameTestTemplate(false)
public final class PreparedColonyGrowthGameTest {
   @GameTest(template = "colony", timeoutTicks = 1000000)
   public static void preparedSettlementReplenishesSuppliesAndEarnsFurtherGrowth(GameTestHelper test) {
      PreparedColonyScenario.start(test, true);
   }
}
