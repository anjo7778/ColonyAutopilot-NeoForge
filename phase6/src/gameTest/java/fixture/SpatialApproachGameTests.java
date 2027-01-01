// GPL-3.0. This fixture runs only on the headless disposable GameTest server.
package fixture;

import com.backwards.colonyautopilot.ColonySettings;
import com.ldtteam.structurize.storage.StructurePacks;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@GameTestHolder("colonyautopilot_gametest")
@PrefixGameTestTemplate(false)
public final class SpatialApproachGameTests
{
    private static final String PACKAGE = "com.backwards.colonyautopilot.";
    private static final String PACK = "Caledonia";

    @GameTest(template = "colony", batch = "a4_approach_geometry", timeoutTicks = 450)
    public static void walksAroundProtectedShouldersAndKeepsTheVerifiedJoin(final GameTestHelper test)
    {
        if (StructurePacks.getStructurePack(PACK) == null)
        {
            test.runAfterDelay(10, () -> walksAroundProtectedShouldersAndKeepsTheVerifiedJoin(test));
            return;
        }
        final ServerLevel level = test.getLevel();
        final BlockPos center = test.absolutePos(new BlockPos(7, 3, 7));
        final var manager = IColonyManager.getInstance();
        final var owner = FakePlayerFactory.get(level, new GameProfile(UUID.fromString("d202dd00-ccc4-4137-8bcf-fbaa706a5f8e"),
          "ApproachFixture"));
        owner.setPos(center.getX() + 0.5, center.getY(), center.getZ() + 0.5);
        final var colony = manager.createColony(level, center, owner, "Disposable spatial approach", PACK);
        test.assertTrue(colony != null, "Could not initialize the disposable approach colony");
        try
        {
            for (final BlockPos floor : BlockPos.betweenClosed(center.offset(-7, -1, -13), center.offset(19, -1, 13)))
            {
                final int worldSurface = level.getHeight(Heightmap.Types.MOTION_BLOCKING, floor.getX(), floor.getZ());
                level.setBlockAndUpdate(floor, Blocks.STONE.defaultBlockState());
                level.setBlockAndUpdate(floor.above(), (floor.getX() >= center.getX() + 12 ? Blocks.STONE : Blocks.AIR).defaultBlockState());
                for (int y = floor.getY() + 2; y < Math.max(worldSurface, floor.getY() + 5); y++)
                {
                    level.setBlockAndUpdate(new BlockPos(floor.getX(), y, floor.getZ()), Blocks.AIR.defaultBlockState());
                }
            }
            final BlockPos join = center.east(16).above();
            level.setBlockAndUpdate(join.below(), Blocks.DIRT_PATH.defaultBlockState());
            final var plot = box(center.offset(-3, 0, -3), center.offset(3, 0, 3));
            final var shield = box(center.offset(8, 0, -2), center.offset(11, 0, 2));
            final var protectedMarker = center.east(9);
            level.setBlockAndUpdate(protectedMarker, Blocks.BARREL.defaultBlockState());
            final Map<Long, Integer> joins = Map.of(ChunkPos.asLong(join.getX(), join.getZ()), join.getY());
            final var check = new ApproachCheck();
            final var plan = check.review(level, colony, center, plot, List.of(shield), joins, center.getY());
            test.assertTrue(plan.reason() == null && plan.landing().equals(center.east(4)) && plan.route().getLast().equals(join)
              && plan.cut() == 0 && plan.fill() == 0, "The safe sloped detour did not join the existing path: " + plan);
            test.assertTrue(plan.route().stream().filter(pos -> pos.getY() == center.getY() + 1).count() >= 3,
              "The approach did not walk across the elevated terrace: " + plan.route());
            verifyGradePreference(test, colony, center, plot, plan.route());
            test.assertTrue(plan.route().stream().anyMatch(pos -> Math.abs(pos.getZ() - center.getZ()) >= 4)
              && plan.route().stream().allMatch(pos -> Math.abs(pos.getZ() - center.getZ()) >= 4
                || pos.getX() < center.getX() + 7 || pos.getX() > center.getX() + 12),
              "A road shoulder entered the protected parcel: " + plan.route());
            test.assertTrue(check.hold(level, colony, plot, List.of(shield), joins, plan.route()) == null,
              "The planned route did not revalidate against the untouched world");
            test.assertTrue(level.getBlockState(protectedMarker).is(Blocks.BARREL) && level.getBlockState(join.below()).is(Blocks.DIRT_PATH),
              "The review changed the protected parcel or existing road");

            final BlockPos middle = plan.route().get(plan.route().size() / 2);
            level.setBlockAndUpdate(middle, Blocks.STONE.defaultBlockState());
            level.setBlockAndUpdate(middle.above(), Blocks.STONE.defaultBlockState());
            test.assertTrue(check.hold(level, colony, plot, List.of(shield), joins, plan.route()) != null,
              "A saved corridor accepted a new obstruction on its reserved route");
            level.setBlockAndUpdate(middle, Blocks.AIR.defaultBlockState());
            level.setBlockAndUpdate(middle.above(), Blocks.AIR.defaultBlockState());
            test.assertTrue(check.hold(level, colony, plot, List.of(shield), Map.of(), plan.route()) != null,
              "A saved corridor accepted a missing road join");

            level.setBlockAndUpdate(middle.below(), Blocks.WATER.defaultBlockState());
            test.assertTrue(check.hold(level, colony, plot, List.of(shield), joins, plan.route()) != null,
              "A water gap counted as a permanent approach");
            level.setBlockAndUpdate(middle.below(), Blocks.OAK_PLANKS.defaultBlockState());
            test.assertTrue(check.hold(level, colony, plot, List.of(shield), joins, plan.route()) == null,
              "The existing physical floor was not recognized after the path became walkable again");

            final var highEntrance = check.review(level, colony, center, plot, List.of(shield), joins, center.getY() + 4);
            test.assertTrue(highEntrance.reason() != null && highEntrance.route().isEmpty() && highEntrance.fill() == 3,
              "An inaccessible elevated entrance was accepted or its observed fill was lost: " + highEntrance);
            test.assertTrue(level.getBlockState(center.east(4)).isAir(), "A projected fill changed the disposable world");
            test.succeed();
        }
        catch (final ReflectiveOperationException failure)
        {
            throw new IllegalStateException("Could not exercise the native spatial approach", failure);
        }
        finally { manager.deleteColonyByWorld(colony.getID(), false, level); }
    }

    private static void verifyGradePreference(final GameTestHelper test, final IColony colony, final BlockPos center, final Object plot,
      final List<BlockPos> route) throws ReflectiveOperationException
    {
        final Class<?> footprint = plot.getClass();
        final var spatial = constructor("SpatialCommitments$Plan", BlockPos.class, ResourceLocation.class, String.class,
          footprint, footprint, List.class, boolean.class, int.class, int.class, BlockPos.class)
          .newInstance(center, ResourceLocation.parse("minecolonies:blockhutcitizen"), PACK, plot, plot, route, true, 0, 0, null);
        final var cost = method(Class.forName(PACKAGE + "CoordinatedSites"), "cost", spatial.getClass(), IColony.class);
        final var key = ColonySettings.key("planning.coordinatedTerrain");
        test.assertTrue(ColonySettings.set(colony, key, "balanced", "GameTest", false) == null, "Could not select Balanced Terraces");
        final int balanced = (int) cost.invoke(null, spatial, colony);
        test.assertTrue(ColonySettings.set(colony, key, "flatter", "GameTest", false) == null, "Could not select Flatter Settlement");
        final int flatter = (int) cost.invoke(null, spatial, colony);
        int grade = 0;
        for (int step = 1; step < route.size(); step++) { grade += Math.abs(route.get(step).getY() - route.get(step - 1).getY()); }
        test.assertTrue(grade > 0 && flatter - balanced == 4 * grade, "Flatter Settlement did not penalize the verified sloped approach");
    }

    private static Object box(final BlockPos min, final BlockPos max) throws ReflectiveOperationException
    {
        return constructor("SiteSelector$Footprint", int.class, int.class, int.class, int.class)
          .newInstance(min.getX(), min.getZ(), max.getX(), max.getZ());
    }

    private static Constructor<?> constructor(final String name, final Class<?>... types) throws ReflectiveOperationException
    {
        final var constructor = Class.forName(PACKAGE + name).getDeclaredConstructor(types);
        constructor.setAccessible(true);
        return constructor;
    }

    private static Method method(final Class<?> owner, final String name, final Class<?>... types) throws ReflectiveOperationException
    {
        final var method = owner.getDeclaredMethod(name, types);
        method.setAccessible(true);
        return method;
    }

    private record Plan(List<BlockPos> route, BlockPos landing, int cut, int fill, String reason) {}

    private record ApproachCheck(Method review, Method validate, Constructor<?> site, Constructor<?> placement)
    {
        ApproachCheck() throws ReflectiveOperationException
        {
            this(method(Class.forName(PACKAGE + "SpatialApproach"), "review", ServerLevel.class, IColony.class,
                Class.forName(PACKAGE + "SiteSelector$Result"), Class.forName(PACKAGE + "SiteSelector$Placement"),
                Class.forName(PACKAGE + "SiteSelector$Footprint"), List.class, Map.class, int.class),
              method(Class.forName(PACKAGE + "SpatialApproach"), "hold", ServerLevel.class, IColony.class, List.class,
                Class.forName(PACKAGE + "SiteSelector$Footprint"), List.class, Map.class),
              constructor("SiteSelector$Result", BlockPos.class, Direction.class),
              constructor("SiteSelector$Placement", int.class, int.class, int.class, int.class, int.class, int.class));
        }

        @SuppressWarnings("unchecked")
        Plan review(final ServerLevel level, final IColony colony, final BlockPos at, final Object plot, final List<?> shields,
          final Map<Long, Integer> joins, final int doorY) throws ReflectiveOperationException
        {
            final Object result = review.invoke(null, level, colony, site.newInstance(at, Direction.EAST),
              placement.newInstance(7, 7, 3, 3, 2, 0), plot, shields, joins, doorY);
            final var type = result.getClass();
            return new Plan((List<BlockPos>) method(type, "route").invoke(result), (BlockPos) method(type, "landing").invoke(result),
              (int) method(type, "cut").invoke(result), (int) method(type, "fill").invoke(result), (String) method(type, "reason").invoke(result));
        }

        String hold(final ServerLevel level, final IColony colony, final Object plot, final List<?> shields,
          final Map<Long, Integer> joins, final List<BlockPos> route) throws ReflectiveOperationException
        {
            return (String) validate.invoke(null, level, colony, route, plot, shields, joins);
        }
    }
}
