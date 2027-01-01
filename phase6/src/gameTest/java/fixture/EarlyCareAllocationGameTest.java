package fixture;

import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("colonyautopilot_care_allocation")
@PrefixGameTestTemplate(false)
public final class EarlyCareAllocationGameTest {
   @GameTest(template = "colony", batch = "early_care_shared_seed_allocation", timeoutTicks = 24000)
   public static void nativeFarmerPlantsPartialSeedDeliveryThenTwoPatientsPayForSeparateNativeCures(GameTestHelper test) {
      EarlyCitizenCareGameTest.openAllocation(test);
   }

   @GameTest(template = "colony", batch = "early_care_shared_seed_guards", timeoutTicks = 1200)
   public static void nativeAllocationKeepsExactComponentsAndPlayerEmploymentStockAndBuilderAuthority(GameTestHelper test) {
      EarlyCitizenCareGameTest.openAllocationGuards(test);
   }
}
