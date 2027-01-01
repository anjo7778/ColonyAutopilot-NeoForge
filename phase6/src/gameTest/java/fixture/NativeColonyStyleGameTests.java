// GPL-3.0. This fixture is loaded only by the headless test server.
package fixture;

import com.ldtteam.structurize.api.RotationMirror;
import com.ldtteam.structurize.storage.StructurePackMeta;
import com.ldtteam.structurize.storage.StructurePacks;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.workorders.WorkOrderType;
import com.minecolonies.api.tileentities.AbstractTileEntityColonyBuilding;
import com.minecolonies.core.colony.workorders.WorkOrderBuilding;
import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.lang.reflect.Method;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@GameTestHolder("colonyautopilot_gametest")
@PrefixGameTestTemplate(false)
public final class NativeColonyStyleGameTests
{
    private static final String BASE = "com.backwards.colonyautopilot.";
    private static final String ORIGINAL = "Shire";
    private static final String DEFAULT = "Caledonia";
    private static final String REMOVED = "Unavailable GameTest Pack";
    private static final String TAVERN = "fundamentals/tavern";
    private static final RotationMirror ROTATION = RotationMirror.of(Rotation.CLOCKWISE_90, Mirror.FRONT_BACK);

    @GameTest(template = "colony", batch = "native_colony_style", timeoutTicks = 500)
    public static void townHallDefaultPreservesManualHutAndRetriesNativeStylePlanning(final GameTestHelper test)
    {
        final StructurePackMeta shire = StructurePacks.getStructurePack(ORIGINAL);
        final StructurePackMeta caledonia = StructurePacks.getStructurePack(DEFAULT);
        if (shire == null || caledonia == null)
        {
            test.runAfterDelay(10, () -> townHallDefaultPreservesManualHutAndRetriesNativeStylePlanning(test));
            return;
        }
        final var level = test.getLevel();
        final BlockPos center = test.absolutePos(new BlockPos(6, 4, 6));
        final var owner = FakePlayerFactory.get(level, new GameProfile(
          UUID.fromString("a766c85a-45d0-4b07-b972-ae3c8be97a75"), "NativeStyleOwner"));
        owner.setPos(center.getX() + .5, center.getY(), center.getZ() + .5);
        final var manager = IColonyManager.getInstance();
        final var colony = manager.createColony(level, center, owner, "Disposable Town Hall Style", ORIGINAL);
        test.assertTrue(colony != null, "Could not create the native disposable colony");
        try
        {
            final var hall = registerHut(test, colony, ModBlocks.blockHutTownHall, center, shire,
              "fundamentals/townhall1.blueprint", RotationMirror.NONE);
            final BlockPos tavernPos = center.east(5);
            final var tavern = registerHut(test, colony, ModBlocks.blockHutTavern, tavernPos, shire,
              TAVERN + "1.blueprint", ROTATION);

            final Class<?> growthClass = Class.forName(BASE + "GrowthDirector");
            final Object growth = method(growthClass, "active").invoke(null);
            final Method isWaived = method(growthClass, "planningWaived", IColony.class, Block.class);
            test.assertTrue(!(boolean) isWaived.invoke(growth, colony, ModBlocks.blockHutHome),
              "A fresh native choice was skipped before the test seeded a prior style observation");

            final var key = method(Class.forName(BASE + "ColonyAutopilot"), "colonyKey", IColony.class).invoke(null, colony);
            final var unavailableField = growthClass.getDeclaredField("unavailableHuts");
            unavailableField.setAccessible(true);
            @SuppressWarnings("unchecked")
            final var unavailable = (Map<Object, HashSet<Block>>) unavailableField.get(growth);
            unavailable.computeIfAbsent(key, ignored -> new HashSet<>()).add(ModBlocks.blockHutHome);
            test.assertTrue((boolean) isWaived.invoke(growth, colony, ModBlocks.blockHutHome),
              "The prior default should retain its own unavailable Residence observation");

            // This is the same native field changed by the Town Hall's style message.
            colony.setStructurePack(DEFAULT);
            test.assertTrue(!(boolean) isWaived.invoke(growth, colony, ModBlocks.blockHutHome),
              "The new native default retained the previous pack's unavailable Residence observation");
            final Class<?> policyClass = Class.forName(BASE + "ColonyStylePolicy");
            final var defaultMatches = method(policyClass, "matchesDefault", IColony.class, String.class, StructurePackMeta.class);
            test.assertTrue((boolean) defaultMatches.invoke(null, colony, DEFAULT, caledonia)
                && !(boolean) defaultMatches.invoke(null, colony, ORIGINAL, shire),
              "An uncommitted automatic design followed the old pack instead of the Town Hall preference");
            test.assertTrue(hall.getStructurePack().equals(ORIGINAL) && tavern.getStructurePack().equals(ORIGINAL)
                && tavern.getID().equals(tavernPos) && tavern.getBlueprintPath().equals(TAVERN + "1.blueprint")
                && tavern.getRotationMirror() == ROTATION && tavern.getBuildingLevel() == 1,
              "Updating the default changed a standing building or moved the manual Tavern");

            final Class<?> profiles = Class.forName(BASE + "GrowthProfiles");
            final var standing = method(profiles, "standing", IColony.class, ResourceLocation.class, int.class,
              Class.forName(BASE + "GrowthProfiles$Region"), List.class);
            final var tavernType = BuiltInRegistries.BLOCK.getKey(ModBlocks.blockHutTavern);
            test.assertTrue((int) standing.invoke(null, colony, tavernType, 1, null, List.of()) == 1,
              "An ordinary goal failed to count the manual Tavern as operational capacity");
            assertExactOrder(test, tavern, WorkOrderType.UPGRADE, "2", 2);
            assertExactOrder(test, tavern, WorkOrderType.REPAIR, "1", 1);

            final var upgradesField = growthClass.getDeclaredField("upgrades");
            upgradesField.setAccessible(true);
            final var upgrades = upgradesField.get(growth);
            final var hold = method(upgrades.getClass(), "addonUpgradeHold", IColony.class, IBuilding.class);
            final var recordedPack = Class.forName("com.minecolonies.core.colony.buildings.AbstractSchematicProvider")
              .getDeclaredField("structurePack");
            recordedPack.setAccessible(true);
            // Reproduce a saved hut whose pack is now absent. The native setter requires installed pack metadata.
            recordedPack.set(tavern, REMOVED);
            try
            {
                final String unavailableReason = (String) hold.invoke(upgrades, colony, tavern);
                test.assertTrue(unavailableReason != null && unavailableReason.contains(REMOVED)
                    && tavern.getStructurePack().equals(REMOVED) && tavern.getBlueprintPath().equals(TAVERN + "1.blueprint"),
                  "An unavailable recorded pack must be identified without substituting the colony default");
            }
            finally
            {
                recordedPack.set(tavern, ORIGINAL);
            }
            final Method recordedHold = method(policyClass, "recordedPackHold", IBuilding.class);
            test.assertTrue(recordedHold.invoke(null, tavern) == null, "Restoring the exact recorded pack did not clear the hold");
            test.succeed();
        }
        catch (final ReflectiveOperationException error)
        {
            throw new IllegalStateException("Could not exercise the style policy with a native colony", error);
        }
        finally
        {
            manager.deleteColonyByWorld(colony.getID(), false, level);
        }
    }

    private static IBuilding registerHut(final GameTestHelper test, final IColony colony, final Block block,
      final BlockPos pos, final StructurePackMeta pack, final String path, final RotationMirror rotation)
    {
        final var level = test.getLevel();
        level.setBlockAndUpdate(pos, block.defaultBlockState());
        final var tile = (AbstractTileEntityColonyBuilding) level.getBlockEntity(pos);
        tile.setStructurePack(pack);
        tile.setBlueprintPath(path);
        tile.setRotationMirror(rotation);
        tile.setSchematicCorners(pos.offset(-1, -1, -1), pos.offset(1, 2, 1));
        final var hut = colony.getServerBuildingManager().addNewBuilding(tile, level);
        test.assertTrue(hut != null, "Could not register a native hut at " + pos);
        hut.setRotationMirror(rotation);
        hut.setBuildingLevel(1);
        hut.onUpgradeComplete(null, 1);
        return hut;
    }

    private static void assertExactOrder(final GameTestHelper test, final IBuilding tavern, final WorkOrderType type,
      final String pathLevel, final int targetLevel)
    {
        final var order = WorkOrderBuilding.create(type, tavern);
        final var path = order.getStructurePath().replace('\\', '/');
        test.assertTrue(order.getStructurePack().equals(ORIGINAL) && path.equals(TAVERN + pathLevel + ".blueprint")
            && order.getLocation().equals(tavern.getID()) && order.getRotationMirror() == ROTATION
            && order.getTargetLevel() == targetLevel,
          "Native " + type + " changed the Tavern's exact family, level, anchor or orientation");
    }

    private static Method method(final Class<?> owner, final String name, final Class<?>... parameters) throws NoSuchMethodException
    {
        final var method = owner.getDeclaredMethod(name, parameters);
        method.setAccessible(true);
        return method;
    }
}
