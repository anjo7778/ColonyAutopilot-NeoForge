// GPL-3.0. This fixture is loaded only by the headless GameTest run.
package fixture;

import com.backwards.colonyautopilot.ColonySettings;
import com.ldtteam.structurize.storage.StructurePacks;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.tileentities.AbstractTileEntityColonyBuilding;
import com.mojang.authlib.GameProfile;
import net.minecraft.commands.CommandSource;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

@GameTestHolder("colonyautopilot_gametest")
@PrefixGameTestTemplate(false)
public final class NativeDistrictGameTests
{
    private static final String PACK = "Caledonia";

    @GameTest(template = "colony", batch = "colony_native_districts", timeoutTicks = 360)
    public static void nativeHutsProduceDistrictDiagnosticsThroughStatus(final GameTestHelper test)
    {
        if (StructurePacks.getStructurePack(PACK) == null)
        {
            test.runAfterDelay(10, () -> nativeHutsProduceDistrictDiagnosticsThroughStatus(test));
            return;
        }
        final var level = test.getLevel();
        final var center = test.absolutePos(new BlockPos(3, 12, 3));
        final var owner = FakePlayerFactory.get(level,
          new GameProfile(UUID.fromString("bf79c778-33a1-4382-8c77-8909b3a74827"), "DistrictFixture"));
        owner.setPos(center.getX() + 0.5, center.getY(), center.getZ() + 0.5);
        final var manager = IColonyManager.getInstance();
        final IColony colony = manager.createColony(level, center, owner, "Disposable Native Districts", PACK);
        test.assertTrue(colony != null && colony.getCenter().equals(center), "Could not initialize the disposable district colony");
        try
        {
            set(test, colony, "growth.enabled", "false");
            set(test, colony, "autoupgrade.enabled", "false");
            set(test, colony, "planning.researchAware", "false");
            set(test, colony, "planning.districts", "false");
            hut(test, colony, ModBlocks.blockHutTownHall, center, "fundamentals/townhall1.blueprint", 1);
            hut(test, colony, ModBlocks.blockHutHome, center.west().south(10), "fundamentals/residence1.blueprint", 1);
            final var centralResidence = hut(test, colony, ModBlocks.blockHutHome, center.east(31).south(10), "fundamentals/residence1.blueprint", 1);
            hut(test, colony, ModBlocks.blockHutFarmer, center.east(32).south(16), "agriculture/horticulture/farmer1.blueprint", 1);
            hut(test, colony, ModBlocks.blockHutWareHouse, center.east(44).south(16), "craftsmanship/storage/warehouse1.blueprint", 0);

            final List<String> disabled = status(test);
            test.assertTrue(disabled.contains("Planning · Research planning is off"), "The command did not report the fixture's research setting: " + disabled);
            test.assertTrue(disabled.stream().noneMatch(line -> line.startsWith("Planning · District ")),
              "The district report appeared with the opt-in disabled: " + disabled);
            set(test, colony, "planning.districts", "true");

            final List<String> districtLines = districtStatus(test);
            test.assertTrue(districtLines.stream().anyMatch(line -> line.startsWith("Planning · District planning · 3 occupied districts")),
              "District status did not identify the three occupied cells: " + districtLines);
            expect(test, districtLines, "Residential", -1, 0, 1);
            expect(test, districtLines, "Mixed use", 0, 0, 2);
            expect(test, districtLines, "Agricultural", 1, 0, 1);
            test.assertTrue(districtLines.equals(districtStatus(test)), "Repeated status calls changed the district report");

            colony.getServerBuildingManager().removeBuilding(centralResidence, Set.of());
            final List<String> afterRemoval = districtStatus(test);
            expect(test, afterRemoval, "Civic", 0, 0, 1);
            test.assertTrue(afterRemoval.stream().noneMatch(line -> line.contains("District Mixed use at cell 0, 0")),
              "Removing a native residence left the cached mixed-use district in status: " + afterRemoval);

            set(test, colony, "planning.districts", "false");
            test.assertTrue(districtStatus(test).isEmpty(), "Disabling districts left a stale district report in status");
            test.succeed();
        }
        finally
        {
            manager.deleteColonyByWorld(colony.getID(), false, level);
        }
    }

    private static List<String> districtStatus(final GameTestHelper test)
    {
        return status(test).stream().filter(line -> line.startsWith("Planning · District ")).toList();
    }

    private static void expect(final GameTestHelper test, final List<String> status, final String category, final int x, final int z, final int count)
    {
        final String line = "Planning · District " + category + " at cell " + x + ", " + z + " · " + count + " building";
        test.assertTrue(status.stream().anyMatch(message -> message.startsWith(line)), "Missing expected district line " + line + " in " + status);
    }

    private static List<String> status(final GameTestHelper test)
    {
        final var server = test.getLevel().getServer();
        final var feedback = new StatusFeedback();
        server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withSource(feedback), "colonyautopilot status");
        return List.copyOf(feedback.lines);
    }

    private static void set(final GameTestHelper test, final IColony colony, final String key, final String value)
    {
        test.assertTrue(ColonySettings.set(colony, ColonySettings.key(key), value, "GameTest", false) == null,
          "Could not set the fixture option " + key);
    }

    private static IBuilding hut(final GameTestHelper test, final IColony colony, final Block block, final BlockPos pos,
      final String path, final int buildingLevel)
    {
        final var level = test.getLevel();
        level.getChunkAt(pos);
        level.setBlockAndUpdate(pos.below(), Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(pos, block.defaultBlockState());
        final var nativeTile = (AbstractTileEntityColonyBuilding) level.getBlockEntity(pos);
        nativeTile.setStructurePack(StructurePacks.getStructurePack(PACK));
        nativeTile.setBlueprintPath(path);
        nativeTile.setSchematicCorners(pos.west().north().below(), pos.east().south().above(2));
        final var building = colony.getServerBuildingManager().addNewBuilding(nativeTile, level);
        test.assertTrue(building != null, "Could not register native hut " + path);
        if (buildingLevel > 0)
        {
            building.setBuildingLevel(buildingLevel);
            building.onUpgradeComplete(null, buildingLevel);
        }
        return building;
    }

    private static final class StatusFeedback implements CommandSource
    {
        private final List<String> lines = new ArrayList<>();

        @Override public void sendSystemMessage(final Component message) { lines.add(message.getString()); }
        @Override public boolean acceptsSuccess() { return true; }
        @Override public boolean acceptsFailure() { return true; }
        @Override public boolean shouldInformAdmins() { return false; }
    }
}
