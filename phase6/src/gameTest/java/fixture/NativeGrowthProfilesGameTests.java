// GPL-3.0. Test-only fixture for profile datapack discovery and colony-scoped authorization.
package fixture;

import com.ldtteam.structurize.storage.StructurePacks;
import com.backwards.colonyautopilot.ColonySettings;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.tileentities.AbstractTileEntityColonyBuilding;
import com.minecolonies.core.colony.Colony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.permissions.Action;
import com.mojang.authlib.GameProfile;
import net.minecraft.commands.CommandSource;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

@GameTestHolder("colonyautopilot_gametest")
@PrefixGameTestTemplate(false)
public final class NativeGrowthProfilesGameTests
{
    private static final String PROFILE = "colonyautopilot_gametest:native_plan";

    @GameTest(template = "colony", batch = "native_growth_profiles", timeoutTicks = 350)
    public static void nativeDatapackProfileUsesModesAndChecksColonyAuthority(final GameTestHelper test)
    {
        final String pack = "Caledonia";
        if (StructurePacks.getStructurePack(pack) == null)
        {
            test.runAfterDelay(10, () -> nativeDatapackProfileUsesModesAndChecksColonyAuthority(test));
            return;
        }
        final var level = test.getLevel();
        final var center = test.absolutePos(new BlockPos(8, 1, 6));
        final var owner = FakePlayerFactory.get(level, new GameProfile(UUID.fromString("ebded8b8-41fa-44c3-9a1f-1fc79766d306"), "NativeProfileOwner"));
        owner.setPos(center.getX() + .5, center.getY(), center.getZ() + .5);
        final var manager = IColonyManager.getInstance();
        final var colony = manager.createColony(level, center, owner, "Disposable Growth Profiles", pack);
        test.assertTrue(colony != null, "Could not create the native disposable colony");
        try
        {
            final var readOnly = FakePlayerFactory.get(level, new GameProfile(UUID.fromString("c7d8ff37-c95c-47c4-92c8-219d346fa06f"), "ProfileReader"));
            final var rank = colony.getPermissions().getRankFriend();
            colony.getPermissions().addPlayer(readOnly.getGameProfile(), rank);
            colony.getPermissions().setPermission(rank, Action.ACCESS_HUTS, true);
            colony.getPermissions().setPermission(rank, Action.MANAGE_HUTS, false);
            final var feedback = new Feedback();
            final var admin = level.getServer().createCommandSourceStack().withLevel(level).withEntity(owner)
              .withPosition(Vec3.atCenterOf(center)).withSource(feedback).withPermission(0);
            final var viewer = admin.withEntity(readOnly).withPermission(0);
            final String id = " " + colony.getID();
            test.assertTrue(run(viewer, "available" + id, feedback) == 1 && feedback.contains(PROFILE),
              "Reload listener did not discover the real datapack profile");
            test.assertTrue(run(viewer, "add " + PROFILE + id, feedback) == 0 && feedback.contains("Manage Huts"),
              "A read-only member could modify colony growth profiles");
            test.assertTrue(run(admin, "mode replace" + id, feedback) == 0 && feedback.contains("Add an available"),
              "Replacement did not require an explicit selected profile");
            test.assertTrue(run(admin, "add " + PROFILE + id, feedback) == 1 && feedback.contains("Fixture Housing"),
              "EXTEND did not add the selected datapack objectives to native growth");
            test.assertTrue(run(admin, "mode replace" + id, feedback) == 1 && feedback.contains("2 steps")
                && feedback.contains("requires 120 citizens") && feedback.contains("Fixture School"),
              "Replacement missed an objective, failed to preserve its condition or kept the legacy plan");
            test.assertTrue(run(admin, "customize minecolonies:blockhutcitizen 0 90" + id, feedback) == 1
                && !feedback.contains("Fixture Housing") && feedback.contains("Fixture School"),
              "CUSTOMIZE did not apply the owner's specific exclusion");
            test.assertTrue(run(admin, "style minecolonies:blockhutschool Caledonia" + id, feedback) == 1
                && feedback.contains("preferred schematic pack Caledonia"),
              "Could not save and display a per-colony style preference");
            boolean adaptive=Boolean.TRUE.equals(ColonySettings.effective(colony,ColonySettings.key("growth.needsDriven")));
            test.assertTrue(run(admin, "reset" + id, feedback) == 1 && feedback.contains(adaptive?"needs-driven":"legacy plan") && !feedback.contains("Fixture School"),
              "Reset did not restore the original colony plan");
            test.succeed();
        }
        finally
        {
            manager.deleteColonyByWorld(colony.getID(), false, level);
        }
    }

    @GameTest(template = "colony", batch = "native_growth_profile_placement", timeoutTicks = 8000)
    public static void realProfilePlacesOneHutInsideItsRegionUsingFallbackPack(final GameTestHelper test)
    {
        final String pack = "Caledonia";
        if (StructurePacks.getStructurePack(pack) == null)
        {
            test.runAfterDelay(10, () -> realProfilePlacesOneHutInsideItsRegionUsingFallbackPack(test));
            return;
        }
        final var level = test.getLevel();
        final BlockPos center = test.absolutePos(new BlockPos(3, 12, 3));
        final var player = FakePlayerFactory.get(level,
          new GameProfile(UUID.fromString("2d026db6-c4aa-48af-8ceb-a11ea653043a"), "ProfileSiteOwner"));
        player.setPos(center.getX() + .5, center.getY(), center.getZ() + .5);
        final var manager = IColonyManager.getInstance();
        final var colony = (Colony) manager.createColony(level, center, player, "Disposable constrained profile placement", pack);
        test.assertTrue(colony != null, "Could not register the disposable colony");
        boolean started = false;
        Runnable restoreCatalog = () -> {};
        try
        {
            set(test, colony, "growth.enabled", "true");
            set(test, colony, "growth.sitePaddingBlocks", "0");
            set(test, colony, "growth.searchRadiusBlocks", "28");
            set(test, colony, "growth.terraform", "false");
            set(test, colony, "growth.buildPaths", "false");
            set(test, colony, "growth.blueprintGroundOffset", "false");
            set(test, colony, "autoupgrade.enabled", "true");
            set(test, colony, "economy.progressionMode", "false");
            set(test, colony, "planning.realisticProgression", "false");
            set(test, colony, "planning.reserveUpgradeFootprints", "false");
            set(test, colony, "assistance.generateHutItems", "true");
            set(test, colony, "repair.autoRepairDamage", "false");
            set(test, colony, "strategy.enabled", "false");
            prepareGround(test, level, colony, center);
            level.setBlockAndUpdate(center, ModBlocks.blockHutTownHall.defaultBlockState());
            final var tile = (AbstractTileEntityColonyBuilding) level.getBlockEntity(center);
            tile.setStructurePack(StructurePacks.getStructurePack(pack));
            tile.setBlueprintPath("fundamentals/townhall1.blueprint");
            tile.setSchematicCorners(center.offset(-2, -1, -2), center.offset(2, 2, 2));
            final var hall = colony.getServerBuildingManager().addNewBuilding(tile, level);
            test.assertTrue(hall != null, "Could not register the native Town Hall");
            hall.setBuildingLevel(1);
            hall.onUpgradeComplete(null, 1);
            final var builder = NativeStrategicGovernorGameTests.hut(test, colony, ModBlocks.blockHutBuilder,
                center.west(6), "fundamentals/builder", 1);
            NativeStrategicGovernorGameTests.staff(test, colony, builder,
                builder.getModule(com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule.class), center.west(5));

            final var profileType = Class.forName("com.backwards.colonyautopilot.GrowthProfiles");
            final var registry = profileType.getDeclaredField("catalog");
            registry.setAccessible(true);
            final var parser = profileType.getDeclaredMethod("parse", String.class, net.minecraft.resources.ResourceLocation.class);
            parser.setAccessible(true);
            final String name = "colonyautopilot_gametest:regional_fixture";
            final int minX = com.backwards.colonyautopilot.AutopilotConfig.survivalMode()?center.getX():center.getX()+8;
            final int maxX = center.getX() + 31;
            final int minZ = center.getZ() - 15;
            final int maxZ = center.getZ() + 15;
            if(com.backwards.colonyautopilot.AutopilotConfig.survivalMode()){
                test.assertTrue(tile.getInventory().insertItem(0,new net.minecraft.world.item.ItemStack(ModBlocks.blockHutHome),false).isEmpty(),
                    "Could not fund the requested Residence inside the profile region");
                test.assertTrue(tile.getInventory().insertItem(1,FramedMaterialProbe.residenceMaterial().copyWithCount(32),false).isEmpty(),
                    "The regional placement fixture must fund the native specialty material bill");
            }
            final String json = """
                {"schemaVersion":1,"id":"%s","objectives":[
                {"id":"colonyautopilot_gametest:regional_home","hut":"minecolonies:blockhutcitizen","name":"Regional Residence",
                 "preferredPacks":["Missing Fixture Pack"],"fallbackPacks":["Caledonia"],
                 "region":{"minX":%d,"minZ":%d,"maxX":%d,"maxZ":%d}}]}
                """.formatted(name, minX, minZ, maxX, maxZ);
            final var key = net.minecraft.resources.ResourceLocation.parse(name);
            final Object profile = parser.invoke(null, json, key);
            @SuppressWarnings("unchecked")
            final var original = (java.util.Map<net.minecraft.resources.ResourceLocation, Object>) registry.get(null);
            final var temporary = new java.util.HashMap<>(original);
            temporary.put(key, profile);
            registry.set(null, java.util.Map.copyOf(temporary));
            final Runnable onFinish = () -> restoreCatalog(registry, original);
            restoreCatalog = onFinish;

            final var feedback = new Feedback();
            final var source = level.getServer().createCommandSourceStack().withLevel(level).withEntity(player)
              .withPosition(Vec3.atCenterOf(center)).withSource(feedback).withPermission(0);
            final String id = " " + colony.getID();
            test.assertTrue(run(source, "add " + name + id, feedback) == 1 && run(source, "mode replace" + id, feedback) == 1,
              "Could not select the disposable regional profile");
            final var growthType = Class.forName("com.backwards.colonyautopilot.GrowthDirector");
            final var getGrowth = growthType.getDeclaredMethod("active");
            getGrowth.setAccessible(true);
            final Object growth = getGrowth.invoke(null);
            final var plan = growthType.getDeclaredMethod("planFor", IColony.class);
            plan.setAccessible(true);
            final var steps = (List<?>) plan.invoke(growth, colony);
            test.assertTrue(steps.size() == 1, "Replacement did not select exactly the regional objective");
            final Object step = steps.getFirst();
            final var place = growthType.getDeclaredMethod("beginPlacement", IColony.class, ServerLevel.class, step.getClass(), Block.class);
            place.setAccessible(true);
            final var design = StructurePacks.getBlueprintFuture(pack, "fundamentals/residence1.blueprint", true, level.registryAccess());
            test.runAfterDelay(2, () -> dispatchPlacement(test, level, colony, onFinish, minX, minZ, maxX, maxZ, design,
              () -> place.invoke(growth, colony, level, step, ModBlocks.blockHutHome), 0));
            started = true;
        }
        catch (final ReflectiveOperationException error)
        {
            throw new IllegalStateException("Could not invoke the real profile placement path", error);
        }
        finally
        {
            if (!started)
            {
                restoreCatalog.run();
                manager.deleteColonyByWorld(colony.getID(), false, level);
            }
        }
    }

    @FunctionalInterface
    private interface Placement
    {
        void run() throws ReflectiveOperationException;
    }

    private static void dispatchPlacement(final GameTestHelper test, final ServerLevel level, final Colony colony, final Runnable restoreCatalog,
      final int minX, final int minZ, final int maxX, final int maxZ, final CompletableFuture<?> design, final Placement place, final int attempts)
    {
        boolean running = false;
        try
        {
            if (!design.isDone() && attempts < 40)
            {
                test.runAfterDelay(10, () -> dispatchPlacement(test, level, colony, restoreCatalog, minX, minZ, maxX, maxZ, design, place, attempts + 1));
                running = true;
                return;
            }
            test.assertTrue(design.isDone() && design.getNow(null) != null, "The stock Caledonia Residence blueprint was unavailable");
            place.run();
            test.runAfterDelay(5, () -> checkPlacement(test, level, colony, restoreCatalog, minX, minZ, maxX, maxZ, 0));
            running = true;
        }
        catch (final ReflectiveOperationException error)
        {
            throw new IllegalStateException("Could not dispatch real constrained growth placement", error);
        }
        finally
        {
            if (!running)
            {
                restoreCatalog.run();
                IColonyManager.getInstance().deleteColonyByWorld(colony.getID(), false, level);
            }
        }
    }

    private static void checkPlacement(final GameTestHelper test, final ServerLevel level, final Colony colony,
      final Runnable restoreCatalog, final int minX, final int minZ, final int maxX, final int maxZ, final int attempts)
    {
        boolean retry = false;
        try
        {
            final var built = colony.getServerBuildingManager().getBuildings().values().stream()
              .filter(hut -> hut.getBuildingType().getBuildingBlock() == ModBlocks.blockHutHome).toList();
            if (built.isEmpty() && attempts < 280)
            {
                test.runAfterDelay(20, () -> checkPlacement(test, level, colony, restoreCatalog, minX, minZ, maxX, maxZ, attempts + 1));
                retry = true;
                return;
            }
            test.assertTrue(built.size() == 1, "One constrained objective must register exactly one native Residence: "
                +com.backwards.colonyautopilot.GrowthDirector.planningStatus(colony));
            final var home = built.getFirst();
            final var site = home.getID();
            test.assertTrue("Caledonia".equals(home.getStructurePack()) && level.getBlockState(site).is(ModBlocks.blockHutHome)
                  && site.getX() >= minX && site.getX() <= maxX && site.getZ() >= minZ && site.getZ() <= maxZ,
              "The actual hut is missing, outside its region, or did not use its explicit fallback pack");
            test.succeed();
        }
        finally
        {
            if (!retry)
            {
                restoreCatalog.run();
                IColonyManager.getInstance().deleteColonyByWorld(colony.getID(), false, level);
            }
        }
    }

    private static void restoreCatalog(final java.lang.reflect.Field registry, final Object original)
    {
        try
        {
            registry.set(null, original);
        }
        catch (final IllegalAccessException error)
        {
            throw new IllegalStateException(error);
        }
    }

    private static void prepareGround(final GameTestHelper test, final ServerLevel level, final Colony colony, final BlockPos center)
    {
        final int radius = 32;
        final var manager = IColonyManager.getInstance();
        for (int x = (center.getX() - radius) >> 4; x <= (center.getX() + radius) >> 4; x++)
        {
            for (int z = (center.getZ() - radius) >> 4; z <= (center.getZ() + radius) >> 4; z++)
            {
                final var chunk = level.getChunk(x, z);
                final var chunkPos = chunk.getPos();
                final var sample = new BlockPos(x << 4, center.getY(), z << 4);
                if (manager.getColonyByPosFromWorld(level, sample) == null)
                {
                    final var previous = manager.getClaimData(level.dimension(), chunkPos);
                    final var claim = previous == null ? colony.claimNewChunk(chunkPos) : previous;
                    claim.addColony(colony.getID(), chunk);
                    claim.setOwningColony(colony.getID(), chunk);
                }
                test.assertTrue(manager.getColonyByPosFromWorld(level, sample) == colony, "The profile fixture could not claim its site");
            }
        }
        for (final BlockPos pos : BlockPos.betweenClosed(center.offset(-radius, -1, -radius), center.offset(radius, -1, radius)))
        {
            level.setBlock(pos, Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
        }
    }

    private static void set(final GameTestHelper test, final IColony colony, final String path, final String value)
    {
        final String error = ColonySettings.set(colony, ColonySettings.key(path), value, "GameTest", false);
        test.assertTrue(error == null, "Could not set the disposable option " + path + " · " + error);
    }

    private static int run(final CommandSourceStack source, final String args, final Feedback feedback)
    {
        feedback.messages.clear();
        try
        {
            return source.getServer().getCommands().getDispatcher().execute("colonyautopilot profiles " + args, source);
        }
        catch (final com.mojang.brigadier.exceptions.CommandSyntaxException failure)
        {
            throw new IllegalStateException("Could not reach the registered profile command: " + args, failure);
        }
    }

    private static final class Feedback implements CommandSource
    {
        private final List<String> messages = new ArrayList<>();
        private boolean contains(final String text) { return messages.stream().anyMatch(message -> message.contains(text)); }
        @Override public void sendSystemMessage(final Component message) { messages.add(message.getString()); }
        @Override public boolean acceptsSuccess() { return true; }
        @Override public boolean acceptsFailure() { return true; }
        @Override public boolean shouldInformAdmins() { return false; }
    }
}
