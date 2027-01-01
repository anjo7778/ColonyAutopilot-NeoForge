package fixture;

import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("colonyautopilot_prepared_low_fuel")
@PrefixGameTestTemplate(false)
public final class PreparedColonyFuelGameTest {
   @GameTest(template = "colony", timeoutTicks = 600000)
   public static void paidKitchenFuel(GameTestHelper test) {
      PreparedColonyScenario.start(test, true, false, true);
   }
}
