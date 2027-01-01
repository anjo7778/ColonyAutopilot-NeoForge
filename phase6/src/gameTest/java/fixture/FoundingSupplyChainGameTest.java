// GPL-3.0
package fixture;

import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("colonyautopilot_founding_supply")
@PrefixGameTestTemplate(false)
public final class FoundingSupplyChainGameTest {
    @GameTest(template="colony",batch="founding_quarry_surface_load",timeoutTicks=800)
    public static void onlyFreshPaidSurfaceCutsExtendLoad(GameTestHelper test) throws Exception {
        FoundingQuarryParcelGameTest.onlyFreshPaidSurfaceCutsExtendLoad(test);
    }

    @GameTest(template="colony",batch="prepared_table_board_dependencies",timeoutTicks=4500)
    public static void paidPlanksPreserveStairRequest(GameTestHelper test) {
        PreparedTableMaterialGameTest.paidPlanksPreserveStairRequest(test);
    }

    @GameTest(template="colony",batch="prepared_table_kitchen_dependencies",timeoutTicks=4500)
    public static void charcoalForTorchesCannotBlockKitchenFirewood(GameTestHelper test) {
        PreparedTableMaterialGameTest.charcoalForTorchesCannotBlockKitchenFirewood(test);
    }
}
