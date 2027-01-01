// GPL-3.0. Reads pinned native progression and source catalogs without granting research or supplies.
package fixture;

import com.ldtteam.structurize.storage.StructurePacks;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.research.IGlobalResearchTree;
import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.UUID;

@GameTestHolder("colonyautopilot_nether_sources")
@PrefixGameTestTemplate(false)
public final class NetherInitialSourceGameTest
{
    @GameTest(template="colony",batch="nether_initial_source",timeoutTicks=400)
    public static void lockedExpeditionNamesItsRealCostsWithoutInventingGildedBlackstoneLoot(final GameTestHelper test)
    {
        if (StructurePacks.getStructurePack("Caledonia")==null)
        { test.runAfterDelay(5,()->lockedExpeditionNamesItsRealCostsWithoutInventingGildedBlackstoneLoot(test));return; }
        final var level=test.getLevel();
        final var center=test.absolutePos(new BlockPos(3,1,3));
        final var owner=FakePlayerFactory.get(level,new GameProfile(UUID.randomUUID(),"NetherSourceFixture"));
        owner.setPos(center.getX()+.5,center.getY(),center.getZ()+.5);
        final var colony=IColonyManager.getInstance().createColony(level,center,owner,"Disposable Nether source audit","Caledonia");
        test.assertTrue(colony!=null,"Could not create the native source-audit colony");
        try
        {
            final var tree=IGlobalResearchTree.getInstance();
            final var unlock=tree.getResearch(ResourceLocation.parse("minecolonies:technology"),ResourceLocation.parse("minecolonies:technology/opennether"));
            test.assertTrue(unlock!=null && unlock.getCostList().stream().anyMatch(cost->cost.count()==3
              && cost.ingredient().test(new ItemStack(Items.GILDED_BLACKSTONE))),"Pinned native initial unlock cost changed; review this audit");
            final var type=Class.forName("com.backwards.colonyautopilot.GatheringSources");
            final var create=type.getDeclaredConstructor(IColony.class);create.setAccessible(true);
            final var inspect=type.getDeclaredMethod("inspect",ItemStack.class);inspect.setAccessible(true);
            final Object sources=create.newInstance(colony);
            final Object nativeLoot=inspect.invoke(sources,new ItemStack(Items.NETHERRACK));
            final var state=nativeLoot.getClass().getDeclaredMethod("state");state.setAccessible(true);
            final var reason=nativeLoot.getClass().getDeclaredMethod("reason");reason.setAccessible(true);
            test.assertTrue(state.invoke(nativeLoot).toString().equals("BLOCKED"),"A locked native expedition was counted as ready");
            final String detail=(String)reason.invoke(nativeLoot);
            test.assertTrue(detail.contains(unlock.getId().toString()) && detail.contains("3 × "+new ItemStack(Items.GILDED_BLACKSTONE).getHoverName().getString())
              && detail.contains("independent supported source"),"The Ledger omitted the effective initial research cost: "+detail);
            final Object initial=inspect.invoke(sources,new ItemStack(Items.GILDED_BLACKSTONE));
            test.assertTrue(state.invoke(initial).toString().equals("UNKNOWN"),
              "The pinned expedition catalog must not invent Gilded Blackstone as a possible reward");
            final var effect=colony.getResearchManager().getResearchEffectIdFrom(ModBlocks.blockHutNetherWorker);
            test.assertTrue(colony.getResearchManager().getResearchEffects().getEffectStrength(effect)==0,
              "Inspecting the initial-source blocker granted the research effect");
            test.assertTrue(colony.getServerBuildingManager().getBuildings().isEmpty(),"A source observation fabricated operating infrastructure");
            test.succeed();
        }
        catch (final ReflectiveOperationException failure) { throw new IllegalStateException("Native Nether-source regression",failure); }
        finally { IColonyManager.getInstance().deleteColonyByWorld(colony.getID(),false,level); }
    }
}
