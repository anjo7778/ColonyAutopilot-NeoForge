// GPL-3.0. Native policy regression; the supplied homes and visitor are test setup, not autonomous growth.
package fixture;

import com.backwards.colonyautopilot.AutopilotConfig;
import com.backwards.colonyautopilot.ColonySettings;
import com.ldtteam.structurize.storage.StructurePacks;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.IVisitorData;
import com.minecolonies.core.tileentities.TileEntityRack;
import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.UUID;

@GameTestHolder("colonyautopilot_recruitment_integrity")
@PrefixGameTestTemplate(false)
public final class RecruitmentIntegrityGameTest
{
    @GameTest(template = "colony", timeoutTicks = 400)
    public static void realProgressionRejectsUnpaidVisitorConversionAndKeepsExplicitAssistance(final GameTestHelper test)
    {
        if (StructurePacks.getStructurePack("Caledonia") == null)
        {
            test.runAfterDelay(10, () -> realProgressionRejectsUnpaidVisitorConversionAndKeepsExplicitAssistance(test));
            return;
        }
        final var level = test.getLevel();
        final var center = test.absolutePos(new BlockPos(6, 6, 6));
        final var owner = FakePlayerFactory.get(level, new GameProfile(UUID.randomUUID(), "RecruitmentAudit"));
        owner.setPos(center.getX() + .5, center.getY(), center.getZ() + .5);
        final var manager = IColonyManager.getInstance();
        final var colony = manager.createColony(level, center, owner, "Native recruitment integrity", "Caledonia");
        final boolean survivalBefore = AutopilotConfig.SURVIVAL_MODE.get();
        try
        {
            test.assertTrue(colony != null, "Could not create native test colony");
            NativeStrategicGovernorGameTests.hut(test, colony, ModBlocks.blockHutTownHall, center,
              "fundamentals/townhall", 1);
            NativeStrategicGovernorGameTests.hut(test, colony, ModBlocks.blockHutHome, center.east(6),
              "fundamentals/residence", 1);
            colony.getCitizenManager().calculateMaxCitizens();
            test.assertTrue(colony.getCitizenManager().getMaxCitizens() > 0, "The native Residence supplies no capacity");
            final IVisitorData visitor = (IVisitorData) colony.getVisitorManager().createAndRegisterCivilianData();
            visitor.setRecruitCosts(new ItemStack(Items.EMERALD, 6));
            visitor.setLastPosition(center.south());
            test.assertTrue(!visitor.hasCustomTexture(), "Test visitor unexpectedly uses a protected custom texture");
            final var rack = ((TileEntityRack) level.getBlockEntity(center)).getInventory();
            rack.setStackInSlot(0, new ItemStack(Items.EMERALD, 17));
            final var originalCost = visitor.getRecruitCost().copy();
            final int originalPopulation = colony.getCitizenManager().getCurrentCitizenCount();
            final int originalCapacity = colony.getCitizenManager().getMaxCitizens();
            setting(test, colony, "providence.enabled", true);
            setting(test, colony, "providence.recruits", true);
            setting(test, colony, "providence.recruitVisitors", true);

            // Strict server mode and realistic colony mode independently forbid generated recruit costs.
            AutopilotConfig.SURVIVAL_MODE.set(false);
            setting(test, colony, "planning.realisticProgression", true);
            recruit(colony);
            unchanged(test, colony, visitor, originalPopulation, originalCost, originalCapacity);
            test.assertTrue(rack.getStackInSlot(0).getCount() == 17, "Realistic mode silently spent colony stock");

            setting(test, colony, "planning.realisticProgression", false);
            AutopilotConfig.SURVIVAL_MODE.set(true);
            recruit(colony);
            unchanged(test, colony, visitor, originalPopulation, originalCost, originalCapacity);
            test.assertTrue(!AutopilotConfig.get(colony, AutopilotConfig.PROVIDENCE_RECRUITS),
              "Survival Mode presents the free recruitment setting as effective");
            test.assertTrue(rack.getStackInSlot(0).getCount() == 17, "Survival mode silently spent colony stock");

            // Preserve an explicitly disabled recruit setting outside strict/realistic modes.
            AutopilotConfig.SURVIVAL_MODE.set(false);
            setting(test, colony, "providence.recruits", false);
            recruit(colony);
            unchanged(test, colony, visitor, originalPopulation, originalCost, originalCapacity);

            // The opt-in assisted mode retains its existing behavior and does not debit real inventories.
            setting(test, colony, "providence.recruits", true);
            recruit(colony);
            test.assertTrue(colony.getCitizenManager().getCurrentCitizenCount() == originalPopulation + 1,
              "The explicit assisted mode lost its existing visitor recruitment");
            test.assertTrue(!colony.getVisitorManager().getCivilianDataMap().containsKey(visitor.getId()),
              "The assisted path kept a duplicate visitor");
            test.assertTrue(colony.getCitizenManager().getMaxCitizens() == originalCapacity
              && rack.getStackInSlot(0).getCount() == 17, "The assisted path changed capacity or existing stock");
            test.succeed();
        }
        finally
        {
            AutopilotConfig.SURVIVAL_MODE.set(survivalBefore);
            if (colony != null) { manager.deleteColonyByWorld(colony.getID(), false, level); }
        }
    }

    private static void unchanged(final GameTestHelper test, final IColony colony, final IVisitorData visitor,
      final int population, final ItemStack cost, final int capacity)
    {
        test.assertTrue(colony.getCitizenManager().getCurrentCitizenCount() == population,
          "The free Providence path created a citizen while real progression was required");
        test.assertTrue(colony.getVisitorManager().getCivilianDataMap().get(visitor.getId()) == visitor
          && ItemStack.matches(visitor.getRecruitCost(), cost), "The held native visitor or recruitment price changed");
        test.assertTrue(colony.getCitizenManager().getMaxCitizens() == capacity, "The held path changed native capacity");
    }

    private static void setting(final GameTestHelper test, final IColony colony, final String key, final boolean value)
    {
        test.assertTrue(ColonySettings.set(colony, ColonySettings.key(key), Boolean.toString(value), "GameTest", false) == null,
          "Cannot set " + key);
    }

    private static void recruit(final IColony colony)
    {
        try
        {
            final var type = Class.forName("com.backwards.colonyautopilot.ProvidenceSweep");
            final var constructor = type.getDeclaredConstructor(com.backwards.colonyautopilot.WorkshopDirector.class);
            constructor.setAccessible(true);
            final var sweep = constructor.newInstance((Object) null);
            final var method = type.getDeclaredMethod("recruitVisitor", IColony.class);
            method.setAccessible(true);
            method.invoke(sweep, colony);
        }
        catch (final ReflectiveOperationException failure)
        {
            throw new IllegalStateException("Could not exercise the real recruitment entry point", failure);
        }
    }
}
