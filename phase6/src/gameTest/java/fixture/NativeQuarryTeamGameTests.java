// GPL-3.0. This class is loaded only by the headless GameTest run.
package fixture;

import com.backwards.colonyautopilot.ColonySettings;
import com.ldtteam.structurize.blueprints.v1.BlueprintUtil;
import com.ldtteam.structurize.storage.StructurePacks;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.buildings.HiringMode;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.jobs.ModJobs;
import com.minecolonies.api.tileentities.AbstractTileEntityColonyBuilding;
import com.minecolonies.api.util.InventoryUtils;
import com.minecolonies.core.colony.Colony;
import com.minecolonies.core.colony.buildings.modules.QuarryModule;
import com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingMiner;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingTownHall;
import com.minecolonies.core.colony.jobs.JobQuarrier;
import com.minecolonies.core.colony.workorders.WorkOrderMiner;
import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.items.ItemHandlerHelper;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

@GameTestHolder("colonyautopilot_gametest")
@PrefixGameTestTemplate(false)
public final class NativeQuarryTeamGameTests
{
    private static final String PACK = "Minecolonies Original";
    private static final String QUARRY = "infrastructure/mineshafts/simplequarry";
    private static final String SHORT_SHAFT_PACK = "Autopilot test quarry";

    private record Station(IBuilding building, QuarryModule module) {}
    private record Worker(BuildingMiner mine, ICitizenData citizen) {}
    private record Workday(ServerPlayer owner, long originalDay, long startedAt)
    {
        void keepActive(final IColony colony)
        {
            colony.getPackageManager().getCloseSubscribers().add(owner);
        }

        void restore(final ServerLevel level)
        {
            level.setDayTime(originalDay + level.getGameTime() - startedAt);
        }
    }

    @GameTest(template = "colony", batch = "colony_native_quarry_teams", timeoutTicks = 400)
    public static void separateNativeQuarriersReceiveSeparateShafts(final GameTestHelper test)
    {
        start(test, false);
    }

    @GameTest(template = "colony", batch = "colony_native_quarry_excavation", timeoutTicks = 2200)
    public static void equippedQuarriersExcavateSeparateControlledShafts(final GameTestHelper test)
    {
        start(test, true);
    }

    private static void start(final GameTestHelper test, final boolean excavate)
    {
        if (StructurePacks.getStructurePack(PACK) == null)
        {
            test.runAfterDelay(10, () -> start(test, excavate));
            return;
        }
        final var level = test.getLevel();
        final var center = test.absolutePos(new BlockPos(3, excavate ? 25 : 3, 3));
        final var colonies = IColonyManager.getInstance();
        final var owner = FakePlayerFactory.get(level, new GameProfile(UUID.fromString("83952e10-70bf-4a54-a4e2-fe2ce1d39ca3"), "QuarryTeamFixture"));
        owner.setPos(center.getX() + 0.5, center.getY(), center.getZ() + 0.5);
        final IColony colony = colonies.createColony(level, center, owner, "Headless Native Quarry Team", PACK);
        test.assertTrue(colony != null, "Could not register the disposable quarry colony");
        final Set<ChunkPos> tickets = new HashSet<>();
        final Workday workday = excavate ? new Workday(owner, level.getDayTime(), level.getGameTime()) : null;
        try
        {
            if (workday != null)
            {
                // Use a native workday, independent of how many tests have already advanced this shared fixture world.
                level.setDayTime(3000);
                authorShortShaft(level, center.north(6));
                workday.keepActive(colony);
            }
            setting(test, colony, "cooperation.enabled", "true");
            setting(test, colony, "cooperation.quarries", "true");
            setting(test, colony, "cooperation.reviewTicks", "20");
            setting(test, colony, "cooperation.serverTickLimitMs", "200");
            setting(test, colony, "growth.enabled", "false");
            setting(test, colony, "autoupgrade.enabled", "false");
            hut(test, colony, ModBlocks.blockHutTownHall, center, "fundamentals/townhall");
            final var moveIn = colony.getSettings().getSetting(BuildingTownHall.MOVE_IN);
            if (moveIn.getValue())
            {
                moveIn.trigger();
            }
            loadArea(test, (Colony) colony, tickets, center.west(35).south(15));
            loadArea(test, (Colony) colony, tickets, center.east(35).south(15));
            loadArea(test, (Colony) colony, tickets, center.south(45));
            final var west = staff(test, colony, center.west(32).north(15), center.north());
            final var east = staff(test, colony, center.east(32).north(15), center.north(2));
            final var spare = staff(test, colony, center.north(30), center.north(3));
            final String design = excavate ? SHORT_SHAFT_PACK : PACK;
            final var westSite = station(test, colony, center.west(35).south(15), design);
            final var eastSite = station(test, colony, center.east(35).south(15), design);
            final var protectedSite = station(test, colony, center.south(45), design);
            protect(colony, level, protectedSite.building().getID());
            for (final var site : List.of(westSite, eastSite, protectedSite))
            {
                site.module().onColonyTick(colony);
                test.assertTrue(site.module().getAssignedCitizen().isEmpty(), "Native selection raced the first quarry geometry review");
            }

            final Object director = Class.forName("com.backwards.colonyautopilot.NativeQuarryTeams").getConstructor().newInstance();
            if (excavate)
            {
                prepareShaft(level, westSite, west);
                prepareShaft(level, eastSite, east);
                prepareShaft(level, protectedSite, null);
            }
            verifyAfterReading(test, colony, director, west, east, spare, westSite, eastSite, protectedSite, tickets, 0, workday);
        }
        catch (final ReflectiveOperationException | IOException failure)
        {
            cleanup(colony, level, tickets, workday);
            throw new IllegalStateException("Could not initialize the headless quarry fixture", failure);
        }
        catch (final RuntimeException | AssertionError failure)
        {
            cleanup(colony, level, tickets, workday);
            throw failure;
        }
    }

    private static void verifyAfterReading(final GameTestHelper test, final IColony colony, final Object director, final Worker west,
      final Worker east, final Worker spare, final Station westSite, final Station eastSite, final Station protectedSite, final Set<ChunkPos> tickets,
      final int waits, final Workday workday)
    {
        boolean scheduled = false;
        try
        {
            final var review = director.getClass().getDeclaredMethod("review", IColony.class);
            review.setAccessible(true);
            if (workday != null)
            {
                workday.keepActive(colony);
            }
            review.invoke(director, colony);
            if (waits < 12 && (westSite.module().getAssignedCitizen().isEmpty() || eastSite.module().getAssignedCitizen().isEmpty()))
            {
                test.runAfterDelay(10, () -> verifyAfterReading(test, colony, director, west, east, spare, westSite, eastSite, protectedSite,
                  tickets, waits + 1, workday));
                scheduled = true;
                return;
            }
            final var status = director.getClass().getDeclaredMethod("status", IColony.class);
            status.setAccessible(true);
            final Object report = status.invoke(director, colony);
            test.assertTrue(westSite.module().getAssignedCitizen().contains(west.citizen())
                  && eastSite.module().getAssignedCitizen().contains(east.citizen()), "No distinct nearest native Quarriers: " + report);
            protectedSite.module().onColonyTick(colony);
            test.assertTrue(protectedSite.module().getAssignedCitizen().isEmpty(), "Native automatic allocation bypassed the opted-in protected site");
            review.invoke(director, colony);
            final WorkOrderMiner westOrder = nativeOrder(test, west, westSite);
            final WorkOrderMiner eastOrder = nativeOrder(test, east, eastSite);
            test.assertTrue(westOrder.getID() != eastOrder.getID() && colony.getWorkManager().getWorkOrdersOfType(WorkOrderMiner.class).size() == 2,
              "Repeat planning did not preserve two separate MineColonies work orders");
            if (workday != null)
            {
                protect(colony, test.getLevel(), sample(westSite));
                final var check = director.getClass().getMethod("holdExcavation", ICitizenData.class, BlockPos.class);
                test.assertTrue((boolean) check.invoke(null, west.citizen(), sample(westSite))
                      && !(boolean) check.invoke(null, east.citizen(), sample(eastSite)),
                  "A new protected plot did not isolate the already assigned native shaft");
                test.runAfterDelay(100, () -> resumeExcavation(test, colony, west, east, westSite, eastSite, protectedSite, tickets, westOrder, workday));
                scheduled = true;
                return;
            }

            setting(test, colony, "cooperation.quarries", "false");
            protectedSite.module().onColonyTick(colony);
            test.assertTrue(protectedSite.module().getAssignedCitizen().contains(spare.citizen())
                  && ((JobQuarrier) spare.citizen().getJob()).findQuarry() == protectedSite.building(),
              "Disabling team allocation did not restore ordinary MineColonies hiring");
            test.assertTrue(west.mine().getWorkOrder() == westOrder && east.mine().getWorkOrder() == eastOrder,
              "Changing allocation settings replaced an active native order");
            test.succeed();
        }
        catch (final ReflectiveOperationException failure)
        {
            throw new IllegalStateException("Could not check native quarry allocation", failure);
        }
        finally
        {
            if (!scheduled)
            {
                cleanup(colony, test.getLevel(), tickets, workday);
            }
        }
    }

    private static WorkOrderMiner nativeOrder(final GameTestHelper test, final Worker worker, final Station station)
    {
        final JobQuarrier job = (JobQuarrier) worker.citizen().getJob();
        test.assertTrue(job.findQuarry() == station.building() && worker.citizen().getWorkBuilding() == worker.mine(),
          "The native secondary assignment changed the citizen's original Mine job");
        if (worker.mine().getWorkOrder() == null)
        {
            job.createAI();
            job.getWorkerAI().loadRequirements();
        }
        final var order = worker.mine().getWorkOrder();
        test.assertTrue(order instanceof WorkOrderMiner shaft && station.building().getID().below(2).equals(order.getLocation())
              && worker.mine().getID().equals(order.getClaimedBy()) && shaft.getStructurePath().equals(QUARRY + "shaft1.blueprint"),
          "MineColonies did not create a separate shaft order with its own original Mine claim");
        return (WorkOrderMiner) order;
    }

    private static void authorShortShaft(final ServerLevel level, final BlockPos source) throws IOException
    {
        final Path pack = Files.createTempDirectory(level.getServer().getWorldPath(LevelResource.ROOT), "quarry-test-");
        final Path shafts = Files.createDirectories(pack.resolve("infrastructure/mineshafts"));
        Files.writeString(pack.resolve("pack.json"), """
          {"name":"Autopilot test quarry","icon":"","authors":["Disposable GameTest"],"desc":"Controlled native quarry shaft","mods":["structurize","minecolonies"],"version":"1","pack-format":"1"}
          """);
        for (final BlockPos cell : BlockPos.betweenClosed(source, source.offset(2, 4, 1)))
        {
            level.setBlockAndUpdate(cell, Blocks.AIR.defaultBlockState());
        }
        for (final BlockPos floor : BlockPos.betweenClosed(source.above(3), source.offset(2, 3, 1)))
        {
            level.setBlockAndUpdate(floor, Blocks.STONE.defaultBlockState());
        }
        final BlockPos anchor = source.above(2);
        level.setBlockAndUpdate(anchor, Blocks.OAK_PLANKS.defaultBlockState());
        try (final var out = Files.newOutputStream(shafts.resolve("simplequarryshaft1.blueprint")))
        {
            BlueprintUtil.writeToStream(out, BlueprintUtil.createBlueprint(level, source, false, (short) 3, (short) 5,
              (short) 2, "simplequarryshaft1", Optional.of(anchor)));
        }
        level.setBlockAndUpdate(anchor, Blocks.AIR.defaultBlockState());
        level.setBlockAndUpdate(source, ModBlocks.blockSimpleQuarry.defaultBlockState());
        try (final var out = Files.newOutputStream(shafts.resolve("simplequarry1.blueprint")))
        {
            BlueprintUtil.writeToStream(out, BlueprintUtil.createBlueprint(level, source, false, (short) 1, (short) 1,
              (short) 1, "simplequarry1", Optional.of(source)));
        }
        level.setBlockAndUpdate(source, Blocks.AIR.defaultBlockState());
        StructurePacks.discoverPackAtPath(pack, false, List.of("structurize", "minecolonies"), false, "colonyautopilot_gametest");
        if (StructurePacks.getStructurePack(SHORT_SHAFT_PACK) == null)
        {
            throw new IOException("The controlled quarry style pack was not loaded");
        }
    }

    private static BlockPos sample(final Station station)
    {
        return station.building().getID().east(2);
    }

    private static void prepareShaft(final ServerLevel level, final Station station, final Worker worker)
    {
        final BlockPos site = station.building().getID();
        for (final BlockPos cell : BlockPos.betweenClosed(site.offset(-7, -1, -7), site.offset(7, -1, 7)))
        {
            level.setBlockAndUpdate(cell, Blocks.STONE.defaultBlockState());
        }
        // Put the deposit in the exposed top layer of the compact shaft, clear of the worker's walking surface.
        level.setBlockAndUpdate(sample(station), Blocks.COAL_ORE.defaultBlockState());
        level.setBlockAndUpdate(sample(station).above(), Blocks.AIR.defaultBlockState());
        level.setBlockAndUpdate(site.below(2), Blocks.OAK_PLANKS.defaultBlockState());
        if (worker != null)
        {
            final var entity = worker.citizen().getEntity().orElseThrow();
            final BlockPos approach = site.north(3);
            // Other batches can reuse nearby columns; keep the test worker's approach open.
            level.setBlockAndUpdate(approach, Blocks.AIR.defaultBlockState());
            level.setBlockAndUpdate(approach.above(), Blocks.AIR.defaultBlockState());
            entity.setPos(approach.getX() + 0.5, approach.getY(), approach.getZ() + 0.5);
            worker.citizen().getInventory().setStackInSlot(0, new ItemStack(Items.STONE_PICKAXE));
            ItemHandlerHelper.insertItem(worker.citizen().getInventory(), new ItemStack(Items.STONE, 16), false);
            ItemHandlerHelper.insertItem(worker.citizen().getInventory(), new ItemStack(Items.OAK_PLANKS, 16), false);
            ItemHandlerHelper.insertItem(worker.citizen().getInventory(), new ItemStack(Items.COBBLESTONE, 32), false);
        }
    }

    private static void awaitExcavation(final GameTestHelper test, final IColony colony, final Worker west, final Worker east,
      final Station westSite, final Station eastSite, final Station protectedSite, final Set<ChunkPos> tickets, final int waits, final Workday workday)
    {
        final ServerLevel level = test.getLevel();
        boolean scheduled = false;
        try
        {
            workday.keepActive(colony);
            test.assertTrue(level.getBlockState(sample(protectedSite)).is(Blocks.COAL_ORE), "Quarriers touched a protected deposit");
            final int blocks = colony.getStatisticsManager().getStatTotal("ores_mined");
            if (level.isEmptyBlock(sample(westSite)) && level.isEmptyBlock(sample(eastSite)) && blocks >= 2
                  && coal(west, westSite) > 0 && coal(east, eastSite) > 0)
            {
                test.succeed();
                return;
            }
            test.assertTrue(waits < 90, "Native excavation did not remove and yield both deposits: ores=" + blocks + ", workers="
              + workerStatus(west) + "/" + workerStatus(east)
              + ", coal=" + coal(west, westSite) + "/" + coal(east, eastSite));
            test.runAfterDelay(20, () -> awaitExcavation(test, colony, west, east, westSite, eastSite, protectedSite, tickets, waits + 1, workday));
            scheduled = true;
        }
        finally
        {
            if (!scheduled)
            {
                cleanup(colony, level, tickets, workday);
            }
        }
    }

    private static void resumeExcavation(final GameTestHelper test, final IColony colony, final Worker west, final Worker east,
      final Station westSite, final Station eastSite, final Station protectedSite, final Set<ChunkPos> tickets, final WorkOrderMiner westOrder,
      final Workday workday)
    {
        final ServerLevel level = test.getLevel();
        try
        {
            final BlockPos cell = sample(westSite);
            test.assertTrue(level.getBlockState(cell).is(Blocks.COAL_ORE) && west.mine().getWorkOrder() == westOrder,
              "Protection must hold rather than replace the existing native quarry order");
            final var zones = Class.forName("com.backwards.colonyautopilot.ProtectedZones");
            final var get = zones.getDeclaredMethod("get", ServerLevel.class);
            get.setAccessible(true);
            final var remove = zones.getDeclaredMethod("removeAt", int.class, int.class, int.class);
            remove.setAccessible(true);
            test.assertTrue((int) remove.invoke(get.invoke(null, level), colony.getID(), cell.getX(), cell.getZ()) == 1,
              "Could not clear the disposable protection");
        }
        catch (final ReflectiveOperationException failure)
        {
            cleanup(colony, level, tickets, workday);
            throw new IllegalStateException("Could not clear test quarry protection", failure);
        }
        catch (final RuntimeException | AssertionError failure)
        {
            cleanup(colony, level, tickets, workday);
            throw failure;
        }
        awaitExcavation(test, colony, west, east, westSite, eastSite, protectedSite, tickets, 0, workday);
    }

    private static int coal(final Worker worker, final Station station)
    {
        return InventoryUtils.getItemCountInItemHandler(worker.citizen().getInventory(), Items.COAL)
          + InventoryUtils.getCountFromBuilding(station.building(), stack -> stack.is(Items.COAL));
    }

    private static String workerStatus(final Worker worker)
    {
        final var ai = ((JobQuarrier) worker.citizen().getJob()).getWorkerAI();
        return ai.getState() + " at " + worker.citizen().getEntity().orElseThrow().blockPosition()
          + ", native progress=" + ai.getProgressPos();
    }

    private static Station station(final GameTestHelper test, final IColony colony, final BlockPos pos, final String pack)
    {
        final var building = hut(test, colony, ModBlocks.blockSimpleQuarry, pos, QUARRY, pack);
        final var module = building.getModule(QuarryModule.class);
        module.setHiringMode(HiringMode.AUTO);
        return new Station(building, module);
    }

    private static Worker staff(final GameTestHelper test, final IColony colony, final BlockPos pos, final BlockPos spawn)
    {
        final var mine = (BuildingMiner) hut(test, colony, ModBlocks.blockHutMiner, pos, "fundamentals/miner");
        final var module = mine.getModuleMatching(WorkerBuildingModule.class, candidate -> candidate.getJobEntry() == ModJobs.quarrier.get());
        test.assertTrue(module != null, "Could not find the native Quarrier job module at a Mine");
        module.setHiringMode(HiringMode.AUTO);
        final var citizen = colony.getCitizenManager().createAndRegisterCivilianData();
        final var level = test.getLevel();
        level.setBlockAndUpdate(spawn.below(), Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(spawn, Blocks.AIR.defaultBlockState());
        level.setBlockAndUpdate(spawn.above(), Blocks.AIR.defaultBlockState());
        colony.getCitizenManager().spawnOrCreateCivilian(citizen, level, List.of(spawn), true);
        citizen.setSaturation(20);
        test.assertTrue(citizen.getEntity().isPresent() && module.assignCitizen(citizen) && citizen.getJob() instanceof JobQuarrier,
          "Could not assign a real citizen as a native Quarrier");
        test.assertTrue(citizen.getInventory().insertItem(0, new ItemStack(Items.WOODEN_PICKAXE), false).isEmpty(),
          "Could not stock the native Quarrier's pickaxe");
        return new Worker(mine, citizen);
    }

    private static IBuilding hut(final GameTestHelper test, final IColony colony, final Block block, final BlockPos pos, final String path)
    {
        return hut(test, colony, block, pos, path, PACK);
    }

    private static IBuilding hut(final GameTestHelper test, final IColony colony, final Block block, final BlockPos pos, final String path, final String pack)
    {
        final var level = test.getLevel();
        level.setBlockAndUpdate(pos.below(), Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(pos, block.defaultBlockState());
        final var tile = (AbstractTileEntityColonyBuilding) level.getBlockEntity(pos);
        tile.setStructurePack(StructurePacks.getStructurePack(pack));
        tile.setBlueprintPath(path + "1.blueprint");
        tile.setSchematicCorners(pos.offset(-2, -1, -2), pos.offset(2, 3, 2));
        final var building = colony.getServerBuildingManager().addNewBuilding(tile, level);
        test.assertTrue(building != null, "Native colony did not register " + path);
        building.setBuildingLevel(1);
        building.onUpgradeComplete(null, 1);
        return building;
    }

    private static void loadArea(final GameTestHelper test, final Colony colony, final Set<ChunkPos> tickets, final BlockPos site)
    {
        final var level = test.getLevel();
        final var colonies = IColonyManager.getInstance();
        for (int x = (site.getX() - 20) >> 4; x <= (site.getX() + 20) >> 4; x++)
        {
            for (int z = (site.getZ() - 20) >> 4; z <= (site.getZ() + 20) >> 4; z++)
            {
                final var pos = new ChunkPos(x, z);
                final var chunk = level.getChunk(x, z);
                final BlockPos cell = new BlockPos(pos.getMinBlockX(), site.getY(), pos.getMinBlockZ());
                final IColony previous = colonies.getColonyByPosFromWorld(level, cell);
                if (previous == null)
                {
                    final var existing = colonies.getClaimData(level.dimension(), pos);
                    final var claim = existing == null ? colony.claimNewChunk(pos) : existing;
                    claim.addColony(colony.getID(), chunk);
                    claim.setOwningColony(colony.getID(), chunk);
                }
                test.assertTrue(colonies.getColonyByPosFromWorld(level, cell) == colony, "Fixture chunk belongs to a separate colony: " + pos);
                if (level.setChunkForced(x, z, true))
                {
                    tickets.add(pos);
                }
            }
        }
    }

    private static void cleanup(final IColony colony, final ServerLevel level, final Set<ChunkPos> tickets, final Workday workday)
    {
        for (final var pos : tickets)
        {
            level.setChunkForced(pos.x, pos.z, false);
        }
        final var manager = IColonyManager.getInstance();
        if (manager.getColonyByWorld(colony.getID(), level) == colony)
        {
            if (workday != null)
            {
                workday.restore(level);
            }
            manager.deleteColonyByWorld(colony.getID(), false, level);
        }
    }

    private static void protect(final IColony colony, final ServerLevel level, final BlockPos pos) throws ReflectiveOperationException
    {
        final var zones = Class.forName("com.backwards.colonyautopilot.ProtectedZones");
        final var get = zones.getDeclaredMethod("get", ServerLevel.class);
        get.setAccessible(true);
        final var footprint = Class.forName("com.backwards.colonyautopilot.SiteSelector$Footprint");
        final var box = footprint.getDeclaredConstructor(int.class, int.class, int.class, int.class);
        box.setAccessible(true);
        final var add = zones.getDeclaredMethod("add", int.class, footprint);
        add.setAccessible(true);
        add.invoke(get.invoke(null, level), colony.getID(), box.newInstance(pos.getX(), pos.getZ(), pos.getX(), pos.getZ()));
    }

    private static void setting(final GameTestHelper test, final IColony colony, final String key, final String value)
    {
        test.assertTrue(ColonySettings.set(colony, ColonySettings.key(key), value, "GameTest", false) == null, "Could not set " + key);
    }
}
