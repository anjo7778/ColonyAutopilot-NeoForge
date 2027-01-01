package fixture;

import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("colonyautopilot_wall_ring")
@PrefixGameTestTemplate(false)
public final class WallRingGameTest {
    @GameTest(template="colony",timeoutTicks=650000)
    public static void nativeBuilderCompletesAllSixteenSections(GameTestHelper test) {
        FirstWallGameTest.run(test,true,16);
    }
}
