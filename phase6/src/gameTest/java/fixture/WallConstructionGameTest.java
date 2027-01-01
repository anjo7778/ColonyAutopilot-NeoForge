package fixture;

import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("colonyautopilot_wall_build")
@PrefixGameTestTemplate(false)
public final class WallConstructionGameTest {
    @GameTest(template="colony",timeoutTicks=48000)
    public static void nativeBuilderFinishesWallSection(GameTestHelper test) {
        FirstWallGameTest.run(test,true);
    }
}
