// GPL-3.0. Natural terrain economic/autonomy acceptance; no artificial resource seeding.
package fixture;

import com.google.gson.GsonBuilder;
import com.ldtteam.structurize.storage.StructurePacks;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.tileentities.AbstractTileEntityColonyBuilding;
import com.minecolonies.core.MineColonies;
import com.minecolonies.core.colony.Colony;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingBuilder;
import com.mojang.authlib.GameProfile;
import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

@GameTestHolder(NaturalWorldBootstrap.NAMESPACE)
@PrefixGameTestTemplate(false)
public final class NaturalTerrainFoundingGameTest {
    private static final String STYLE = "Caledonia";
    private static final long DEADLINE = 480000L;

    @GameTest(template = "colony", timeoutTicks = 480500)
    public static void normalTerrainEmptyHallMeetsOriginalTwentyDayReadiness(GameTestHelper test) {
        test.assertTrue(NaturalWorldBootstrap.enabled(), "The natural fixture must explicitly enable its declared bootstrap");
        var pack = StructurePacks.getStructurePack(STYLE);
        if (pack == null) {
            test.runAfterDelay(10, () -> normalTerrainEmptyHallMeetsOriginalTwentyDayReadiness(test));
            return;
        }
        var level = test.getLevel();
        assertGenerator(test, level);
        NaturalRegistryObservation.assertAndRecord(test);
        test.assertTrue(Boolean.getBoolean("colonyautopilot.fixture.foundingNoTeleport"), "Natural acceptance requires the strict physical movement audit");
        test.assertTrue(MineColonies.getConfig().getServer().initialCitizenAmount.get() == 4, "Keep the native four-founder configuration");
        test.assertTrue(IColonyManager.getInstance().getAllColonies().stream().noneMatch(c -> c.getWorld() == level), "This is a fresh natural world, not a reset of an existing colony");
        long recipeCount = level.getRecipeManager().getAllRecipesFor(RecipeType.STONECUTTING).stream()
          .filter(recipe -> recipe.id().toString().startsWith("kubejs:universal_wood_v14/")).count();
        test.assertTrue(recipeCount == 89, "Expected exactly the declared supplied-script-derived 89-recipe profile");

        // Only visible height, support, fluids, collision and distance from the test shell are read here.
        // No blocks below the surface floor, material density, ores or entities influence selection.
        var selection = selectSurface(level, test.absolutePos(BlockPos.ZERO));
        test.assertTrue(selection != null, "No supported visible surface in the declared bounded site search; no flattening or seed retry is allowed");
        var center = selection.center();
        for (int x = (center.getX() - 48) >> 4; x <= (center.getX() + 48) >> 4; x++) {
            for (int z = (center.getZ() - 48) >> 4; z <= (center.getZ() + 48) >> 4; z++) level.setChunkForced(x, z, true);
        }
        final long foundingTime = level.getGameTime();
        test.assertTrue(foundingTime < DEADLINE, "Initialization must not consume or reset the unchanged twenty-day world deadline");
        var owner = FakePlayerFactory.get(level, new GameProfile(UUID.fromString("1ec162bf-6759-4667-a490-970492045692"), "FoundingOwner"));
        owner.setPos(center.getX() + 0.5, center.getY(), center.getZ() + 0.5);
        owner.setInvulnerable(true);
        level.addNewPlayer(owner);
        test.assertTrue(level.players().contains(owner), "The existing observer enables ordinary vegetation random ticks");
        level.getGameRules().getRule(GameRules.RULE_RANDOMTICKING).set(3, level.getServer());
        var colony = (Colony) IColonyManager.getInstance().createColony(level, center, owner, "Founding acceptance", STYLE);
        test.assertTrue(colony != null, "Native MineColonies initialization could not create the colony");
        test.assertTrue(colony.getCitizenManager().getCurrentCitizenCount() == 0, "Founders must arrive through native Hall initialization after placement");
        var growth = new NaturalGrowthObservation(test, colony);
        var movement = FoundingMovementAudit.start(test, colony, true);
        test.assertTrue(level.isEmptyBlock(center), "Initial Hall placement may not replace a natural resource or container");
        // The sole explicit block write in this new setup: the authorized empty starting Hall.
        level.setBlockAndUpdate(center, ModBlocks.blockHutTownHall.defaultBlockState());
        var tile = (AbstractTileEntityColonyBuilding) level.getBlockEntity(center);
        test.assertTrue(tile != null, "The initial Hall must have its native building tile");
        tile.setStructurePack(pack);
        tile.setBlueprintPath("fundamentals/townhall1.blueprint");
        var hall = colony.getServerBuildingManager().addNewBuilding(tile, level);
        test.assertTrue(hall != null && hall.getBuildingLevel() == 0, "The initial Hall must remain native level zero");
        test.assertTrue(java.util.stream.IntStream.range(0, tile.getInventory().getSlots()).allMatch(slot -> tile.getInventory().getStackInSlot(slot).isEmpty()),
          "The natural founding Hall must start with no inventory supplies");
        recordBootstrap(level, selection, foundingTime, recipeCount);
        var initialCheckpoint = new NaturalInitialCheckpoint(test, colony, growth);
        observeReadiness(test, colony, hall, owner, foundingTime, growth, movement, initialCheckpoint);
    }

    /** Resume the exact initial natural colony; do not repeat placement or initialization. */
    static void resumeReadiness(GameTestHelper test, long savedTime) {
        var level = test.getLevel();
        test.assertTrue(NaturalWorldBootstrap.enabled() && savedTime >= 0 && level.getGameTime() >= savedTime,
          "Natural readiness replay must restore the source clock before observing it");
        assertGenerator(test, level);
        NaturalRegistryObservation.assertAndRecord(test);
        test.assertTrue(Boolean.getBoolean("colonyautopilot.fixture.foundingNoTeleport"), "Natural replay requires strict physical movement");
        var colony = IColonyManager.getInstance().getAllColonies().stream().filter(c -> c.getWorld() == level && "Founding acceptance".equals(c.getName()))
          .map(Colony.class::cast).findFirst().orElseThrow(() -> new IllegalStateException("Missing original natural founding colony"));
        var hall = colony.getServerBuildingManager().getTownHall();
        test.assertTrue(hall != null && STYLE.equals(colony.getStructurePack()) && STYLE.equals(hall.getStructurePack()), "Preserve the native Caledonia Hall");
        long founded;
        try {
            var input = com.google.gson.JsonParser.parseString(Files.readString(Path.of("natural-world-bootstrap.json"))).getAsJsonObject();
            founded = input.get("foundingTime").getAsLong();
            test.assertTrue(input.get("declaredSeedBeforeGeneration").getAsLong() == NaturalWorldBootstrap.SEED
              && input.get("selectedHallPosition").getAsString().equals(hall.getID().toShortString()), "Resume the original fixed natural site");
        } catch (java.io.IOException failure) { throw new IllegalStateException("Missing immutable natural bootstrap observation", failure); }
        test.assertTrue(level.getGameTime() < DEADLINE, "Original absolute twenty-day readiness gate has already expired");
        var center = hall.getID();
        for (int x = (center.getX() - 48) >> 4; x <= (center.getX() + 48) >> 4; x++) {
            for (int z = (center.getZ() - 48) >> 4; z <= (center.getZ() + 48) >> 4; z++) level.setChunkForced(x, z, true);
        }
        var owner = FakePlayerFactory.get(level, new GameProfile(colony.getPermissions().getOwner(), colony.getPermissions().getOwnerName()));
        owner.setPos(center.getX() + 0.5, center.getY(), center.getZ() + 0.5);
        owner.setInvulnerable(true);
        level.addNewPlayer(owner);
        level.getGameRules().getRule(GameRules.RULE_RANDOMTICKING).set(3, level.getServer());
        var growth = new NaturalGrowthObservation(test, colony, savedTime);
        var movement = FoundingMovementAudit.start(test, colony, true);
        var milestone = NaturalInitialCheckpoint.firstPaidBuilder(test, colony, growth);
        LogUtils.getLogger().info("NATURAL_READINESS_REPLAY sourceTime={} observationStart={} originalFoundingTime={} unchangedAbsoluteDeadline={} population={} huts={} orders={}",
          savedTime, level.getGameTime(), founded, DEADLINE, colony.getCitizenManager().getCurrentCitizenCount(),
          colony.getServerBuildingManager().getBuildings().size(), colony.getWorkManager().getWorkOrders().size());
        observeReadiness(test, colony, hall, owner, founded, growth, movement, milestone);
    }

    private static void observeReadiness(GameTestHelper test, Colony colony, com.minecolonies.api.colony.buildings.IBuilding hall,
      net.minecraft.server.level.ServerPlayer owner, long foundingTime, NaturalGrowthObservation growth,
      FoundingMovementAudit movement, NaturalInitialCheckpoint initialCheckpoint) {
        var level = test.getLevel();
        var center = hall.getID();

        movement.onObservedTick(observed -> {
            growth.observe();
            initialCheckpoint.observe();
            long now = level.getGameTime();
            if (now % 200 == 0) {
                colony.getPackageManager().getCloseSubscribers().add(owner);
                if (Files.exists(Path.of("request-diagnostic-checkpoint"))) {
                    growth.report();
                    observed.finish();
                    EarlyReadinessFoundingGameTest.progress(test, colony, foundingTime);
                    test.fail("Natural-world diagnostic checkpoint requested; original twenty-day acceptance remains incomplete");
                }
            }
            if (now % 400 == 0 && Boolean.getBoolean("colonyautopilot.fixture.supplyAudit")) {
                SettlementResumeGameTest.supplyDiagnostic(level, colony, hall);
            }
            if (now % 24000 == 0 && now < DEADLINE) {
                EarlyReadinessFoundingGameTest.progress(test, colony, foundingTime);
                growth.report();
            }
        });
        test.succeedWhen(() -> {
            test.assertTrue(level.getGameTime() % 200 == 0, "Waiting for the native readiness observation");
            test.assertTrue(level.isPositionEntityTicking(center), "The natural Hall and citizens must be ticking");
            test.assertTrue(STYLE.equals(colony.getStructurePack()) && STYLE.equals(hall.getStructurePack())
              && colony.getServerBuildingManager().getBuildings().values().stream().anyMatch(building -> building instanceof BuildingBuilder
                && building.getBuildingLevel() > 0 && !building.getAllAssignedCitizen().isEmpty() && STYLE.equals(building.getStructurePack())),
              "Awaiting the real completed and staffed Caledonia Builder");
            EarlyReadinessFoundingGameTest.check(test, colony, foundingTime, false);
            growth.report();
            movement.finish();
        });
        test.runAfterDelay(DEADLINE - level.getGameTime(), () -> {
            growth.report();
            movement.finish();
            EarlyReadinessFoundingGameTest.check(test, colony, foundingTime, true);
            test.succeed();
        });
    }

    private static void assertGenerator(GameTestHelper test, ServerLevel level) {
        var options = level.getServer().getWorldData().worldGenOptions();
        test.assertTrue(Level.OVERWORLD.equals(level.dimension()), "Use the normal overworld");
        test.assertTrue(options.seed() == NaturalWorldBootstrap.SEED && level.getSeed() == NaturalWorldBootstrap.SEED, "Actual native seed must equal the predeclared seed");
        test.assertTrue(options.generateStructures() && !options.generateBonusChest(), "Normal structures are enabled and no bonus chest is allowed");
        test.assertTrue(level.getChunkSource().getGenerator() instanceof NoiseBasedChunkGenerator, "GameTest must not silently retain its flat generator");
        var generator = (NoiseBasedChunkGenerator) level.getChunkSource().getGenerator();
        test.assertTrue(generator.stable(NoiseGeneratorSettings.OVERWORLD), "Expected native normal overworld noise settings");
        test.assertTrue(!generator.generatorSettings().value().disableMobGeneration(), "Native passive chunk generation must remain enabled");
        test.assertTrue(!level.getGameRules().getBoolean(GameRules.RULE_DOMOBSPAWNING)
          && !level.getGameRules().getBoolean(GameRules.RULE_WEATHER_CYCLE)
          && !level.getGameRules().getBoolean(GameRules.RULE_DOFIRETICK), "Keep the existing economic/autonomy environmental exclusions");
    }

    private record Selection(BlockPos center, int testedCandidates, int rejectedGeometry, int rejectedTestShell) {}

    private static Selection selectSurface(ServerLevel level, BlockPos testOrigin) {
        int tested = 0, geometry = 0, shell = 0;
        // Fixed square rings, then x/z ascending within each ring. No selection by resources.
        for (int radius = 0; radius <= NaturalWorldBootstrap.SITE_RADIUS; radius += NaturalWorldBootstrap.SITE_SPACING) {
            for (int dx = -radius; dx <= radius; dx += NaturalWorldBootstrap.SITE_SPACING) {
                for (int dz = -radius; dz <= radius; dz += NaturalWorldBootstrap.SITE_SPACING) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != radius) continue;
                    tested++;
                    int x = NaturalWorldBootstrap.SITE_ORIGIN_X + dx, z = NaturalWorldBootstrap.SITE_ORIGIN_Z + dz;
                    if ((long) (x - testOrigin.getX()) * (x - testOrigin.getX()) + (long) (z - testOrigin.getZ()) * (z - testOrigin.getZ()) < 128L * 128L) {
                        shell++; continue;
                    }
                    var candidate = level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, new BlockPos(x, 0, z));
                    if (walkableSurface(level, candidate)) return new Selection(candidate.immutable(), tested, geometry, shell);
                    geometry++;
                }
            }
        }
        return null;
    }

    private static boolean walkableSurface(ServerLevel level, BlockPos candidate) {
        if (!level.isEmptyBlock(candidate) || !level.isEmptyBlock(candidate.above())) return false;
        int width = NaturalWorldBootstrap.WALKABLE_RADIUS * 2 + 1;
        int[][] heights = new int[width][width];
        for (int dx = -NaturalWorldBootstrap.WALKABLE_RADIUS; dx <= NaturalWorldBootstrap.WALKABLE_RADIUS; dx++) {
            for (int dz = -NaturalWorldBootstrap.WALKABLE_RADIUS; dz <= NaturalWorldBootstrap.WALKABLE_RADIUS; dz++) {
                var at = level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, candidate.offset(dx, 0, dz));
                if (Math.abs(at.getY() - candidate.getY()) > 1) return false;
                var floor = level.getBlockState(at.below());
                if (floor.is(BlockTags.LEAVES) || !floor.getFluidState().isEmpty() || !floor.isFaceSturdy(level, at.below(), Direction.UP)) return false;
                for (var body : new BlockPos[] { at, at.above() }) {
                    var state = level.getBlockState(body);
                    if (!state.getFluidState().isEmpty() || !state.getCollisionShape(level, body).isEmpty()) return false;
                }
                heights[dx + NaturalWorldBootstrap.WALKABLE_RADIUS][dz + NaturalWorldBootstrap.WALKABLE_RADIUS] = at.getY();
            }
        }
        for (int x = 0; x < width; x++) for (int z = 0; z < width; z++) {
            if (x > 0 && Math.abs(heights[x][z] - heights[x - 1][z]) > 1) return false;
            if (z > 0 && Math.abs(heights[x][z] - heights[x][z - 1]) > 1) return false;
        }
        return true;
    }

    private static void recordBootstrap(ServerLevel level, Selection selection, long founded, long recipes) {
        var generator = (NoiseBasedChunkGenerator) level.getChunkSource().getGenerator();
        var options = level.getServer().getWorldData().worldGenOptions();
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("scope", "economic/autonomy acceptance; existing hostile-spawn, weather and fire exclusions retained");
        row.put("declaredSeedBeforeGeneration", NaturalWorldBootstrap.SEED);
        row.put("actualSeed", level.getSeed());
        row.put("generator", generator.getClass().getName());
        row.put("noiseSettings", generator.generatorSettings().unwrapKey().map(key -> key.location().toString()).orElse("unkeyed"));
        row.put("biomeSource", generator.getBiomeSource().getClass().getName());
        row.put("generateStructures", options.generateStructures());
        row.put("bonusChest", options.generateBonusChest());
        row.put("nativePassiveChunkGenerationEnabled", !generator.generatorSettings().value().disableMobGeneration());
        row.put("ongoingMobSpawning", level.getGameRules().getBoolean(GameRules.RULE_DOMOBSPAWNING));
        row.put("weatherCycle", level.getGameRules().getBoolean(GameRules.RULE_WEATHER_CYCLE));
        row.put("fireTick", level.getGameRules().getBoolean(GameRules.RULE_DOFIRETICK));
        row.put("randomTickSpeed", level.getGameRules().getInt(GameRules.RULE_RANDOMTICKING));
        row.put("difficulty", level.getDifficulty().toString());
        row.put("style", STYLE);
        row.put("sourceDerivedWoodRecipeCount", recipes);
        row.put("initialNativeFounderCount", MineColonies.getConfig().getServer().initialCitizenAmount.get());
        row.put("configuredNativePopulationMaximum", MineColonies.getConfig().getServer().maxCitizenPerColony.get());
        row.put("foundingTime", founded);
        row.put("unchangedReadinessWorldTickDeadline", DEADLINE);
        row.put("siteSearchOrigin", NaturalWorldBootstrap.SITE_ORIGIN_X + "," + NaturalWorldBootstrap.SITE_ORIGIN_Z);
        row.put("siteSearchRadius", NaturalWorldBootstrap.SITE_RADIUS);
        row.put("siteSearchSpacing", NaturalWorldBootstrap.SITE_SPACING);
        row.put("siteSearchRule", "First safe 5x5 visible-surface neighborhood in fixed square-ring/x/z order; no below-surface, ore, entity or resource-density selection");
        row.put("testedCandidates", selection.testedCandidates());
        row.put("rejectedSurfaceGeometry", selection.rejectedGeometry());
        row.put("rejectedFrameworkShellProximity", selection.rejectedTestShell());
        row.put("selectedHallPosition", selection.center().toShortString());
        row.put("explicitSetupBlockWrites", 1);
        row.put("explicitSetupBlock", "minecolonies:blockhuttownhall");
        row.put("artificialResourceSeedingCalls", 0);
        row.put("explicitCitizenSpawns", 0);
        row.put("explicitAnimalSpawns", 0);
        row.put("inventoryGrants", 0);
        row.put("initialHallInventoryWasEmptyBeforeFirstNativeWork", true);
        // This is recorded only after site selection and cannot affect that choice.
        var animals = new TreeMap<String, Integer>();
        for (var animal : level.getEntitiesOfClass(Animal.class, new AABB(selection.center()).inflate(48, 24, 48))) {
            animals.merge(BuiltInRegistries.ENTITY_TYPE.getKey(animal.getType()).toString(), 1, Integer::sum);
        }
        row.put("naturallyPresentAnimalsAfterSiteSelection", animals);
        try {
            Files.writeString(Path.of("natural-world-bootstrap.json"), new GsonBuilder().setPrettyPrinting().create().toJson(row) + "\n", StandardCharsets.UTF_8);
        } catch (java.io.IOException failure) {
            throw new IllegalStateException("Could not persist natural-world bootstrap evidence", failure);
        }
        LogUtils.getLogger().info("NATURAL_WORLD_BOOTSTRAP {}", row);
    }
}
