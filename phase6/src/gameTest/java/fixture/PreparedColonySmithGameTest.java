package fixture;

import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("colonyautopilot_prepared_smith")
@PrefixGameTestTemplate(false)
public final class PreparedColonySmithGameTest {
   @GameTest(template = "colony", timeoutTicks = 2190000)
   public static void paidStudyThenStaffedBlacksmithCraftsTool(GameTestHelper test) {
      PreparedColonyScenario.start(test, true, true, false, true);
   }
}
