package fixture;

import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("colonyautopilot_university_kit")
@PrefixGameTestTemplate(false)
public final class PreparedUniversityKitGameTest {
   @GameTest(template = "colony", batch = "university_paid_kit", timeoutTicks = 18000)
   public static void warehouseOakFundsNativeUniversityKitInsteadOfUnavailableAcacia(GameTestHelper test) {
      PreparedProcurementGameTest.university(test, false, false);
   }

   @GameTest(template = "colony", batch = "university_kit_authority", timeoutTicks = 2400)
   public static void pausedOrProtectedBuildersCannotSpendUniversityInputs(GameTestHelper test) {
      PreparedProcurementGameTest.university(test, true, false);
   }

   @GameTest(template = "colony", batch = "university_kit_missing_books", timeoutTicks = 4800)
   public static void remoteStockPreferenceCannotManufactureMissingBooks(GameTestHelper test) {
      PreparedProcurementGameTest.university(test, false, true);
   }
}
