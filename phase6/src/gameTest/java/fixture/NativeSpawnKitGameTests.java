// GPL-3.0. Isolated first-login fixtures; never loaded in normal gameplay.
package fixture;

import com.backwards.colonyautopilot.AutopilotConfig;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.IColonyManager;
import com.mojang.authlib.GameProfile;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("colonyautopilot_spawnkit")
@PrefixGameTestTemplate(false)
public final class NativeSpawnKitGameTests {
    @GameTest(template="colony",timeoutTicks=100)
    public static void survivalKitHonorsOptOutAndDoesNotRepeat(GameTestHelper test) throws Exception {
        var level=test.getLevel();
        test.assertTrue(IColonyManager.getInstance().getAllColonies().isEmpty(),"Founding kit test requires its own empty disposable world");
        boolean survival=AutopilotConfig.SURVIVAL_MODE.get();
        boolean enabled=AutopilotConfig.SPAWN_STARTER_KIT.get();
        var first=FakePlayerFactory.get(level,new GameProfile(java.util.UUID.fromString("5ee01929-f2df-4022-adb2-3548bf967101"),"FirstFounder"));
        var second=FakePlayerFactory.get(level,new GameProfile(java.util.UUID.fromString("5ee01929-f2df-4022-adb2-3548bf967102"),"SecondFounder"));
        var type=Class.forName("com.backwards.colonyautopilot.SpawnKit");
        var constructor=type.getDeclaredConstructor();constructor.setAccessible(true);
        var handler=constructor.newInstance();
        var login=type.getDeclaredMethod("onPlayerLoggedIn",PlayerEvent.PlayerLoggedInEvent.class);login.setAccessible(true);
        var tool=com.ldtteam.structurize.items.ModItems.buildTool.get();
        try {
            AutopilotConfig.SURVIVAL_MODE.set(true);
            AutopilotConfig.SPAWN_STARTER_KIT.set(false);
            login.invoke(handler,new PlayerEvent.PlayerLoggedInEvent(first));
            test.assertTrue(count(first,ModBlocks.blockHutTownHall.asItem())==0 && count(first,tool)==0,"Explicit kit opt-out must remain effective");
            AutopilotConfig.SPAWN_STARTER_KIT.set(true);
            login.invoke(handler,new PlayerEvent.PlayerLoggedInEvent(first));
            test.assertTrue(count(first,ModBlocks.blockHutTownHall.asItem())==1 && count(first,tool)==1,"Survival founder receives exactly one Town Hall and Build Tool");
            login.invoke(handler,new PlayerEvent.PlayerLoggedInEvent(first));
            test.assertTrue(count(first,ModBlocks.blockHutTownHall.asItem())==1 && count(first,tool)==1,"Repeated login must not duplicate the kit");
            login.invoke(handler,new PlayerEvent.PlayerLoggedInEvent(second));
            test.assertTrue(count(second,ModBlocks.blockHutTownHall.asItem())==0 && count(second,tool)==1,"Later players receive tools, never another founding Town Hall");
            test.assertTrue(!AutopilotConfig.live(AutopilotConfig.ASSIST_HUT_ITEMS)
                && !AutopilotConfig.live(AutopilotConfig.ASSIST_RESEARCH_ITEMS)
                && !AutopilotConfig.live(AutopilotConfig.PROVIDENCE_BUILD_MATERIALS),"Starting kit must not enable generated progression supplies");
        } finally {
            AutopilotConfig.SURVIVAL_MODE.set(survival);
            AutopilotConfig.SPAWN_STARTER_KIT.set(enabled);
        }
        test.succeed();
    }

    private static int count(ServerPlayer player,Item item){
        int count=0;
        for(int i=0;i<player.getInventory().getContainerSize();i++){
            var stack=player.getInventory().getItem(i);
            if(stack.is(item)){count+=stack.getCount();}
        }
        return count;
    }
}
