// GPL-3.0. This class is loaded only by the headless GameTest run.
package fixture;

import com.backwards.colonyautopilot.ColonySettings;
import com.ldtteam.structurize.storage.StructurePacks;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.buildings.HiringMode;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.tileentities.AbstractTileEntityColonyBuilding;
import com.minecolonies.core.colony.buildings.modules.LivingBuildingModule;
import com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule;
import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.List;
import java.util.OptionalInt;
import java.util.UUID;

@GameTestHolder("colonyautopilot_gametest")
@PrefixGameTestTemplate(false)
public final class HousingGameTests
{
    private static final String PACK = "Caledonia";

    @GameTest(template = "colony", batch = "colony_housing", timeoutTicks = 400)
    public static void swapsRealFullHomesAndRespectsProtectionAndCooldown(final GameTestHelper test)
    {
        if (StructurePacks.getStructurePack(PACK) == null)
        {
            test.runAfterDelay(10, () -> swapsRealFullHomesAndRespectsProtectionAndCooldown(test));
            return;
        }
        final var level = test.getLevel();
        final var manager = IColonyManager.getInstance();
        final BlockPos center = test.absolutePos(new BlockPos(3, 1, 3));
        final var owner = FakePlayerFactory.get(level, new GameProfile(UUID.fromString("80734686-bab0-4b27-8156-10e7378c5e79"), "HousingFixture"));
        owner.setPos(center.getX() + 0.5, center.getY(), center.getZ() + 0.5);
        final var colony = manager.createColony(level, center, owner, "Headless Smart Housing", PACK);
        try
        {
            test.assertTrue(colony != null, "Could not create a native housing colony");
            hut(test, colony, ModBlocks.blockHutTownHall, center, "fundamentals/townhall");
            final var west = hut(test, colony, ModBlocks.blockHutHome, center.west(12), "fundamentals/residence");
            final var east = hut(test, colony, ModBlocks.blockHutHome, center.east(12), "fundamentals/residence");
            final var westWork = hut(test, colony, ModBlocks.blockHutBuilder, west.getID().south(4), "fundamentals/builder");
            final var eastWork = hut(test, colony, ModBlocks.blockHutUniversity, east.getID().south(4), "education/university");
            final var westHome = west.getModule(LivingBuildingModule.class);
            final var eastHome = east.getModule(LivingBuildingModule.class);
            westHome.setHiringMode(HiringMode.AUTO);
            eastHome.setHiringMode(HiringMode.AUTO);
            final var westJob = westWork.getModule(WorkerBuildingModule.class);
            final var eastJob = eastWork.getModule(WorkerBuildingModule.class);
            final var alex = citizen(test, colony, eastWork.getID());
            final var blair = citizen(test, colony, westWork.getID());
            test.assertTrue(westHome.assignCitizen(alex) && eastHome.assignCitizen(blair), "Initial native homes could not be assigned");
            test.assertTrue(eastJob.assignCitizen(alex) && westJob.assignCitizen(blair), "Initial native jobs could not be assigned");
            test.assertTrue(westHome.isFull() && eastHome.isFull(), "The native homes were not full");
            setting(test, colony, "housing.enabled", "true");
            setting(test, colony, "housing.minGain", "4");
            setting(test, colony, "housing.routeChecks", "0");

            final var firstReview = director();
            test.assertTrue((Boolean) invoke(firstReview, "setProtected", new Class<?>[]{IColony.class, int.class, boolean.class},
              colony, alex.getId(), true), "Protection flag could not be stored");
            review(firstReview, colony);
            test.assertTrue(alex.getHomeBuilding() == west && blair.getHomeBuilding() == east,
              "Protected housing was bypassed for one member of a swap");
            invoke(firstReview, "setProtected", new Class<?>[]{IColony.class, int.class, boolean.class}, colony, alex.getId(), false);

            westHome.setHiringMode(HiringMode.MANUAL);
            review(director(), colony);
            test.assertTrue(alex.getHomeBuilding() == west && blair.getHomeBuilding() == east, "A manually managed residence was moved");
            westHome.setHiringMode(HiringMode.AUTO);
            review(director(), colony);
            test.assertTrue(eastHome.hasAssignedCitizen(alex) && alex.getHomeBuilding() == east
              && westHome.hasAssignedCitizen(blair) && blair.getHomeBuilding() == west, "Mutual commute improvement did not swap both native homes");
            test.assertTrue(westHome.getAssignedCitizen().size() == 1 && eastHome.getAssignedCitizen().size() == 1,
              "The swap exceeded native housing capacity");
            test.assertTrue(alex.getWorkBuilding() == eastWork && blair.getWorkBuilding() == westWork, "The home swap changed a workplace");

            eastJob.removeCitizen(alex);
            westJob.removeCitizen(blair);
            test.assertTrue(westJob.assignCitizen(alex) && eastJob.assignCitizen(blair), "Could not reverse jobs to test the cooldown");
            review(director(), colony);
            test.assertTrue(alex.getHomeBuilding() == east && blair.getHomeBuilding() == west,
              "A new planning instance missed the native citizens' active cooldowns");
            test.succeed();
        }
        finally
        {
            if (colony != null)
            {
                manager.deleteColonyByWorld(colony.getID(), false, level);
            }
        }
    }

    @GameTest(template = "colony", batch = "colony_housing_route", timeoutTicks = 100)
    public static void measuresARealWalkableDetourAroundABarrier(final GameTestHelper test)
    {
        final ServerLevel level = test.getLevel();
        final BlockPos from = test.absolutePos(new BlockPos(3, 4, 3));
        final BlockPos to = from.east(10);
        for (int x = -2; x <= 12; x++)
        {
            for (int z = -5; z <= 5; z++)
            {
                level.setBlockAndUpdate(from.offset(x, -1, z), Blocks.STONE.defaultBlockState());
            }
        }
        final int open = route(level, from, to).orElseThrow();
        for (int z = -2; z <= 2; z++)
        {
            for (int y = 0; y < 3; y++)
            {
                level.setBlockAndUpdate(from.offset(5, y, z), Blocks.STONE.defaultBlockState());
            }
        }
        final int detour = route(level, from, to).orElseThrow();
        test.assertTrue(open == 10 && detour >= open + 4, "The walkway estimate ignored the physical detour around a wall");
        test.succeed();
    }

    @GameTest(template = "colony", batch = "colony_housing_family", timeoutTicks = 400)
    public static void fillsNewNativeVacancyAndKeepsFamilyTogether(final GameTestHelper test)
    {
        if (StructurePacks.getStructurePack(PACK) == null)
        {
            test.runAfterDelay(10, () -> fillsNewNativeVacancyAndKeepsFamilyTogether(test));
            return;
        }
        final var level = test.getLevel();
        final var manager = IColonyManager.getInstance();
        final BlockPos center = test.absolutePos(new BlockPos(3, 1, 3));
        final var owner = FakePlayerFactory.get(level, new GameProfile(UUID.fromString("7a4d1a06-bd10-4d6d-80f3-ee3438f88dd7"), "FamilyFixture"));
        owner.setPos(center.getX() + 0.5, center.getY(), center.getZ() + 0.5);
        final var colony = manager.createColony(level, center, owner, "Headless Housing Families", PACK);
        try
        {
            test.assertTrue(colony != null, "Could not create a native family housing colony");
            hut(test, colony, ModBlocks.blockHutTownHall, center, "fundamentals/townhall");
            final var distant = hut(test, colony, ModBlocks.blockHutHome, center.west(12), "fundamentals/residence");
            distant.setBuildingLevel(2);
            distant.onUpgradeComplete(null, 2);
            final var work = hut(test, colony, ModBlocks.blockHutBuilder, center.east(10).south(4), "fundamentals/builder");
            final var incumbentHome = distant.getModule(LivingBuildingModule.class);
            incumbentHome.setHiringMode(HiringMode.AUTO);
            final var worker = citizen(test, colony, work.getID());
            final var relative = citizen(test, colony, distant.getID());
            worker.addChildren(relative.getId());
            test.assertTrue(incumbentHome.assignCitizen(worker) && incumbentHome.assignCitizen(relative), "Could not establish the native family home");
            test.assertTrue(work.getModule(WorkerBuildingModule.class).assignCitizen(worker), "Could not establish the native workplace");
            final var nearer = hut(test, colony, ModBlocks.blockHutHome, work.getID().north(4), "fundamentals/residence");
            final var vacancy = nearer.getModule(LivingBuildingModule.class);
            vacancy.setHiringMode(HiringMode.AUTO);
            setting(test, colony, "housing.enabled", "true");
            setting(test, colony, "housing.minGain", "4");
            setting(test, colony, "housing.routeChecks", "0");
            review(director(), colony);
            test.assertTrue(worker.getHomeBuilding() == distant && relative.getHomeBuilding() == distant && !vacancy.hasAssignedCitizen(),
              "An individual relocation split a MineColonies household");

            final var manualHome = hut(test, colony, ModBlocks.blockHutHome, distant.getID().south(4), "fundamentals/residence")
              .getModule(LivingBuildingModule.class);
            manualHome.setHiringMode(HiringMode.MANUAL);
            test.assertTrue(manualHome.assignCitizen(relative), "Could not manually assign the relative to another native home");
            review(director(), colony);
            test.assertTrue(vacancy.hasAssignedCitizen(worker) && worker.getHomeBuilding() == nearer
              && incumbentHome.getAssignedCitizen().isEmpty() && manualHome.hasAssignedCitizen(relative),
              "The eligible worker did not move to the new vacancy after the household was assigned elsewhere");
            test.succeed();
        }
        finally
        {
            if (colony != null)
            {
                manager.deleteColonyByWorld(colony.getID(), false, level);
            }
        }
    }

    private static OptionalInt route(final ServerLevel level, final BlockPos from, final BlockPos to)
    {
        try
        {
            final var type = Class.forName("com.backwards.colonyautopilot.HousingCommutes");
            final var route = type.getDeclaredMethod("route", ServerLevel.class, BlockPos.class, BlockPos.class);
            route.setAccessible(true);
            return (OptionalInt) route.invoke(null, level, from, to);
        }
        catch (final ReflectiveOperationException failure)
        {
            throw new IllegalStateException("Cannot invoke the production commute route", failure);
        }
    }

    private static Object director()
    {
        try
        {
            final var ctor = Class.forName("com.backwards.colonyautopilot.HousingDirector").getDeclaredConstructor();
            ctor.setAccessible(true);
            return ctor.newInstance();
        }
        catch (final ReflectiveOperationException failure)
        {
            throw new IllegalStateException("Cannot create a production housing review", failure);
        }
    }

    private static void review(final Object director, final IColony colony)
    {
        invoke(director, "update", new Class<?>[]{IColony.class}, colony);
    }

    private static Object invoke(final Object director, final String name, final Class<?>[] types, final Object... args)
    {
        try
        {
            final var method = director.getClass().getDeclaredMethod(name, types);
            method.setAccessible(true);
            return method.invoke(director, args);
        }
        catch (final ReflectiveOperationException failure)
        {
            throw new IllegalStateException("Cannot run the production housing review", failure);
        }
    }

    private static void setting(final GameTestHelper test, final IColony colony, final String key, final String value)
    {
        test.assertTrue(ColonySettings.set(colony, ColonySettings.key(key), value, "GameTest", false) == null, "Could not set " + key);
    }

    private static IBuilding hut(final GameTestHelper test, final IColony colony, final Block block, final BlockPos pos, final String stylePath)
    {
        final var level = test.getLevel();
        level.setBlockAndUpdate(pos.below(), Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(pos, block.defaultBlockState());
        final var tile = (AbstractTileEntityColonyBuilding) level.getBlockEntity(pos);
        tile.setStructurePack(StructurePacks.getStructurePack(PACK));
        tile.setBlueprintPath(stylePath + "1.blueprint");
        final var hut = colony.getServerBuildingManager().addNewBuilding(tile, level);
        test.assertTrue(hut != null, "Could not register " + stylePath);
        hut.setBuildingLevel(1);
        hut.onUpgradeComplete(null, 1);
        return hut;
    }

    private static ICitizenData citizen(final GameTestHelper test, final IColony colony, final BlockPos workplace)
    {
        final var citizen = colony.getCitizenManager().createAndRegisterCivilianData();
        colony.getCitizenManager().spawnOrCreateCivilian(citizen, test.getLevel(), List.of(workplace.south()), true);
        return citizen;
    }
}
