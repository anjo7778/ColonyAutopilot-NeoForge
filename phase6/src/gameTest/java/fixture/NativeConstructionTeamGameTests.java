// GPL-3.0. This class is loaded only by the headless GameTest run.
package fixture;

import com.backwards.colonyautopilot.ColonySettings;
import com.backwards.colonyautopilot.GrowthDirector;
import com.ldtteam.structurize.blueprints.v1.BlueprintUtil;
import com.ldtteam.structurize.storage.StructurePacks;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.workorders.WorkOrderType;
import com.minecolonies.api.tileentities.AbstractTileEntityColonyBuilding;
import com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingBuilder;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingTownHall;
import com.minecolonies.core.colony.workorders.WorkOrderBuilding;
import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@GameTestHolder("colonyautopilot_gametest")
@PrefixGameTestTemplate(false)
public final class NativeConstructionTeamGameTests
{
    private static final String PACK = "Caledonia";

    @GameTest(template = "colony", batch = "colony_cooperative_construction", timeoutTicks = 400)
    public static void nativeBuildersTakeSeparateOrdersAndWaitForAnOverlappingSite(final GameTestHelper test)
    {
        if (StructurePacks.getStructurePack(PACK) == null)
        {
            test.runAfterDelay(10, () -> nativeBuildersTakeSeparateOrdersAndWaitForAnOverlappingSite(test));
            return;
        }
        final var level = test.getLevel();
        final var center = test.absolutePos(new BlockPos(3, 1, 4));
        final var manager = IColonyManager.getInstance();
        final var player = FakePlayerFactory.get(level,
          new GameProfile(UUID.fromString("97dd6e36-3291-480b-8d25-086524f211c9"), "ConstructionTeamFixture"));
        player.setPos(center.getX() + 0.5, center.getY(), center.getZ() + 0.5);
        final var colony = manager.createColony(level, center, player, "Headless Cooperative Construction", PACK);
        test.assertTrue(colony != null, "Could not register native construction colony");
        try
        {
            setting(test, colony, "cooperation.enabled", "true");
            setting(test, colony, "cooperation.reviewTicks", "20");
            setting(test, colony, "cooperation.serverTickLimitMs", "200");
            setting(test, colony, "growth.enabled", "false");
            setting(test, colony, "autoupgrade.enabled", "false");
            hut(test, colony, ModBlocks.blockHutTownHall, center, "fundamentals/townhall", 2);
            final var moveIn = colony.getSettings().getSetting(BuildingTownHall.MOVE_IN);
            if (moveIn.getValue())
            {
                moveIn.trigger();
            }
            final var left = hut(test, colony, ModBlocks.blockHutBuilder, center.west(2).north(2), "fundamentals/builder", 2);
            final var right = hut(test, colony, ModBlocks.blockHutBuilder, center.east(5).north(2), "fundamentals/builder", 2);
            final var third = hut(test, colony, ModBlocks.blockHutBuilder, center.east(8).north(2), "fundamentals/builder", 2);
            staff(test, colony, left);
            staff(test, colony, right);
            staff(test, colony, third);

            final var firstSite = hut(test, colony, ModBlocks.blockHutLumberjack, center.west(2).south(4), "craftsmanship/wood/lumberjack", 1);
            final var closeSite = hut(test, colony, ModBlocks.blockHutLumberjack, center.south(4), "craftsmanship/wood/lumberjack", 1);
            final var separateSite = hut(test, colony, ModBlocks.blockHutLumberjack, center.east(6).south(4), "craftsmanship/wood/lumberjack", 1);
            final var first = order(test, colony, firstSite, 50);
            final var conflict = order(test, colony, closeSite, 45);
            final var separate = order(test, colony, separateSite, 40);
            final var work = colony.getWorkManager();
            work.onColonyTick(colony);
            test.assertTrue(first.isClaimed() && separate.isClaimed() && !first.getClaimedBy().equals(separate.getClaimedBy()),
              "Distinct orders did not go to distinct native Builder huts");
            test.assertTrue(!conflict.isClaimed(), "A third free Builder claimed the overlapping native order");
            test.assertTrue(work.getWorkOrders().size() == 3, "Native work orders were duplicated or replaced");

            test.runAfterDelay(100, () -> {
                try
                {
                    final var lines = GrowthDirector.planningStatus(colony);
                    test.assertTrue(lines.stream().anyMatch(line -> line.contains("2 tracked native work orders")),
                      "Native assignments did not become cooperative claims: " + lines);
                    test.assertTrue(lines.stream().anyMatch(line -> line.contains("overlapping native worksite")),
                      "Status did not explain the waiting project: " + lines);
                    work.removeWorkOrder(first);
                    work.onColonyTick(colony);
                    test.assertTrue(conflict.isClaimed() && work.getWorkOrders().size() == 2,
                      "Waiting order did not acquire a native Builder after the overlapping order was cancelled");
                    test.succeed();
                }
                finally
                {
                    manager.deleteColonyByWorld(colony.getID(), false, level);
                }
            });
        }
        catch (final RuntimeException failure)
        {
            manager.deleteColonyByWorld(colony.getID(), false, level);
            throw failure;
        }
    }

    @GameTest(template = "colony", batch = "colony_native_demolition_guard", timeoutTicks = 400)
    public static void existingDemolitionOrdersRespectProtectedPlotsAndParallelWork(final GameTestHelper test)
    {
        if (StructurePacks.getStructurePack(PACK) == null)
        {
            test.runAfterDelay(10, () -> existingDemolitionOrdersRespectProtectedPlotsAndParallelWork(test));
            return;
        }
        final var level = test.getLevel();
        final var center = test.absolutePos(new BlockPos(3, 1, 4));
        final var manager = IColonyManager.getInstance();
        final var player = FakePlayerFactory.get(level,
          new GameProfile(UUID.fromString("6b86f315-93e3-4b2f-88fb-89944bf86444"), "NativeDemolitionFixture"));
        player.setPos(center.getX() + 0.5, center.getY(), center.getZ() + 0.5);
        final var colony = manager.createColony(level, center, player, "Headless Native Demolition Guard", PACK);
        test.assertTrue(colony != null, "Could not register the native demolition colony");
        try
        {
            setting(test, colony, "cooperation.enabled", "true");
            setting(test, colony, "growth.enabled", "false");
            setting(test, colony, "autoupgrade.enabled", "false");
            hut(test, colony, ModBlocks.blockHutTownHall, center, "fundamentals/townhall", 2);
            final var firstBuilder = hut(test, colony, ModBlocks.blockHutBuilder, center.west(2).north(2), "fundamentals/builder", 2);
            final var secondBuilder = hut(test, colony, ModBlocks.blockHutBuilder, center.east(4).north(2), "fundamentals/builder", 2);
            staff(test, colony, firstBuilder);
            staff(test, colony, secondBuilder);
            final var site = hut(test, colony, ModBlocks.blockHutLumberjack, center.east(30).south(4), "craftsmanship/wood/lumberjack", 1);
            final var separate = hut(test, colony, ModBlocks.blockHutLumberjack, center.west(31).south(4), "craftsmanship/wood/lumberjack", 1);
            final var neighbor = hut(test, colony, ModBlocks.blockHutLumberjack, site.getID().east(2), "craftsmanship/wood/lumberjack", 1);
            final BlockPos protectedBlock = site.getID().south();
            final var work = colony.getWorkManager();
            final var protections = protectDemolitionPlot(test, colony, protectedBlock);

            site.requestRemoval(player, BlockPos.ZERO);
            final var approved = work.getWorkOrdersOfType(WorkOrderBuilding.class).stream()
              .filter(order -> order.getLocation().equals(site.getID())).findFirst().orElseThrow();
            final var blueprint = BlueprintUtil.createBlueprint(level, site.getID(), false, (short) 3, (short) 1, (short) 3,
              "controlled-native-demolition", Optional.of(site.getID()));
            approved.setBlueprint(blueprint, level);
            approved.setPriority(50);
            final var unaffected = order(test, colony, separate, 40);
            work.onColonyTick(colony);
            test.assertTrue(approved.getWorkOrderType() == WorkOrderType.REMOVE && !approved.isClaimed() && unaffected.isClaimed(),
              "Protected demolition did not wait while the independent native order started");

            try
            {
                final var clear = protections.getClass().getDeclaredMethod("clear", int.class);
                clear.setAccessible(true);
                test.assertTrue(Integer.valueOf(1).equals(clear.invoke(protections, colony.getID())), "Could not clear the controlled protected plot");
            }
            catch (final ReflectiveOperationException failure)
            {
                throw new IllegalStateException("Could not clear the native demolition fixture protection", failure);
            }
            work.onColonyTick(colony);
            test.assertTrue(!approved.isClaimed() && work.getWorkOrder(approved.getID()) == approved,
              "A native demolition threatened the registered neighboring building or lost its original order");

            // Model the neighbor leaving service through its ordinary building API and retry the original player order.
            neighbor.setDeconstructed();
            work.onColonyTick(colony);
            test.assertTrue(approved.isClaimed() && work.getWorkOrder(approved.getID()) == approved
                  && !approved.getClaimedBy().equals(unaffected.getClaimedBy()) && work.getWorkOrders().size() == 2,
              "The safely separated, native demolition did not resume on its original order and its own Builder");
            test.succeed();
        }
        finally
        {
            manager.deleteColonyByWorld(colony.getID(), false, level);
        }
    }

    @GameTest(template = "colony", batch = "colony_native_construction_priority", timeoutTicks = 400)
    public static void nativeConstructionUsesQualifiedLeadAndRespectsPlayerAssignments(final GameTestHelper test)
    {
        if (StructurePacks.getStructurePack(PACK) == null)
        {
            test.runAfterDelay(10, () -> nativeConstructionUsesQualifiedLeadAndRespectsPlayerAssignments(test));
            return;
        }
        final var level = test.getLevel();
        final var center = test.absolutePos(new BlockPos(3, 1, 4));
        final var manager = IColonyManager.getInstance();
        final var player = FakePlayerFactory.get(level,
          new GameProfile(UUID.fromString("48eebdba-c127-4e46-a575-2fac753438ee"), "ConstructionLeadFixture"));
        player.setPos(center.getX() + 0.5, center.getY(), center.getZ() + 0.5);
        final var colony = manager.createColony(level, center, player, "Headless Construction Lead", PACK);
        test.assertTrue(colony != null, "Could not register the native lead fixture colony");
        try
        {
            setting(test, colony, "cooperation.enabled", "true");
            setting(test, colony, "cooperation.sharedSchematic", "true");
            setting(test, colony, "cooperation.serverTickLimitMs", "200");
            setting(test, colony, "workforce.careers", "true");
            setting(test, colony, "growth.enabled", "false");
            setting(test, colony, "autoupgrade.enabled", "false");
            final var hall = hut(test, colony, ModBlocks.blockHutTownHall, center, "fundamentals/townhall", 2);
            final var near = (BuildingBuilder) hut(test, colony, ModBlocks.blockHutBuilder, center.west(2).north(2), "fundamentals/builder", 2);
            final var far = (BuildingBuilder) hut(test, colony, ModBlocks.blockHutBuilder, center.east(6).north(2), "fundamentals/builder", 2);
            final var site = hut(test, colony, ModBlocks.blockHutLumberjack, center.west(2).south(4), "craftsmanship/wood/lumberjack", 1);
            final var nearWorker = staff(test, colony, near);
            final var farWorker = staff(test, colony, far);
            final var work = colony.getWorkManager();
            final var baseline = schedulingOrder(test, colony, site, WorkOrderType.UPGRADE, 50);
            work.onColonyTick(colony);
            test.assertTrue(baseline.isClaimed(), "Native baseline lacked an eligible Builder");
            final var ordinary = baseline.getClaimedBy().equals(near.getID()) ? near : far;
            final var qualified = ordinary == near ? far : near;
            seedBuilderCareer(test, colony, qualified == near ? nearWorker : farWorker);
            work.removeWorkOrder(baseline);

            final var project = schedulingOrder(test, colony, site, WorkOrderType.UPGRADE, 50);
            work.onColonyTick(colony);
            test.assertTrue(project.getClaimedBy().equals(qualified.getID()), "A genuinely qualified Builder did not win automatic leadership");
            work.removeWorkOrder(project);

            final var mode = qualified.getSetting(BuildingBuilder.MODE);
            mode.trigger();
            test.assertTrue(qualified.getManualMode(), "Fixture could not switch the qualified Builder to manual orders");
            final var manual = schedulingOrder(test, colony, site, WorkOrderType.UPGRADE, 50);
            work.onColonyTick(colony);
            test.assertTrue(manual.getClaimedBy().equals(ordinary.getID()), "Automatic leadership violated a native manual-mode hut");
            work.removeWorkOrder(manual);
            mode.trigger();

            final var explicitlyAssigned = schedulingOrder(test, colony, site, WorkOrderType.UPGRADE, 50);
            explicitlyAssigned.setClaimedBy(ordinary.getID());
            work.onColonyTick(colony);
            test.assertTrue(explicitlyAssigned.getClaimedBy().equals(ordinary.getID()) && ordinary.getWorkOrder() == explicitlyAssigned,
              "Autopilot replaced an explicitly claimed native Builder");
            work.removeWorkOrder(explicitlyAssigned);

            qualified.getSetting(BuildingBuilder.MODE).trigger();
            final var optional = schedulingOrder(test, colony, site, WorkOrderType.UPGRADE, 50);
            final var essential = schedulingOrder(test, colony, hall, WorkOrderType.REPAIR, 50);
            work.onColonyTick(colony);
            test.assertTrue(essential.isClaimed() && !optional.isClaimed(), "Equal-priority Town Hall repair did not lead the optional upgrade");
            work.removeWorkOrder(essential);
            work.removeWorkOrder(optional);

            final var lowerRepair = schedulingOrder(test, colony, hall, WorkOrderType.REPAIR, 50);
            final var playerPriority = schedulingOrder(test, colony, site, WorkOrderType.UPGRADE, 51);
            work.onColonyTick(colony);
            test.assertTrue(playerPriority.isClaimed() && !lowerRepair.isClaimed(), "Essential repair replaced a higher explicit native priority");
            test.succeed();
        }
        finally
        {
            manager.deleteColonyByWorld(colony.getID(), false, level);
        }
    }

    private static void seedBuilderCareer(final GameTestHelper test, final IColony colony, final ICitizenData citizen)
    {
        try
        {
            final var progress = "com.backwards.colonyautopilot.CareerProgress$";
            final var role = Class.forName(progress + "Role");
            final var roleCtor = role.getDeclaredConstructor(int.class, long.class, int.class, int.class, boolean.class, boolean.class);
            roleCtor.setAccessible(true);
            final Object experienced = roleCtor.newInstance(6, 6L, 14, 8, true, true);
            final var training = Class.forName(progress + "Training");
            final var record = Class.forName(progress + "Record");
            final var recordCtor = record.getDeclaredConstructor(ResourceLocation.class, Map.class, training, int.class, long.class,
              BlockPos.class, boolean.class, long.class);
            recordCtor.setAccessible(true);
            final var job = citizen.getJob().getJobRegistryEntry().getKey();
            final Object career = recordCtor.newInstance(job, Map.of(job, experienced), null, 0, 0L, null, false, 0L);
            final var records = Class.forName("com.backwards.colonyautopilot.CareerRecords");
            final var get = records.getDeclaredMethod("get", net.minecraft.server.level.ServerLevel.class);
            final var write = records.getDeclaredMethod("write", int.class, UUID.class, record);
            get.setAccessible(true);
            write.setAccessible(true);
            write.invoke(get.invoke(null, test.getLevel()), colony.getID(), citizen.getUUID(), career);
        }
        catch (final ReflectiveOperationException failure)
        {
            throw new IllegalStateException("Could not seed an experienced Builder's career fixture", failure);
        }
    }

    private static Object protectDemolitionPlot(final GameTestHelper test, final IColony colony, final BlockPos pos)
    {
        try
        {
            final var zones = Class.forName("com.backwards.colonyautopilot.ProtectedZones");
            final var get = zones.getDeclaredMethod("get", net.minecraft.server.level.ServerLevel.class);
            get.setAccessible(true);
            final var data = get.invoke(null, test.getLevel());
            final var footprint = Class.forName("com.backwards.colonyautopilot.SiteSelector$Footprint");
            final var ctor = footprint.getDeclaredConstructor(int.class, int.class, int.class, int.class);
            ctor.setAccessible(true);
            final var add = zones.getDeclaredMethod("add", int.class, footprint);
            add.setAccessible(true);
            test.assertTrue(Boolean.TRUE.equals(add.invoke(data, colony.getID(), ctor.newInstance(pos.getX(), pos.getZ(), pos.getX(), pos.getZ()))),
              "Could not create the controlled protected area");
            return data;
        }
        catch (final ReflectiveOperationException failure)
        {
            throw new IllegalStateException("Could not use the native demolition fixture protection", failure);
        }
    }

    private static WorkOrderBuilding order(final GameTestHelper test, final IColony colony, final IBuilding site, final int priority)
    {
        return registerOrder(test, colony, site, WorkOrderType.UPGRADE, priority, false);
    }

    private static WorkOrderBuilding schedulingOrder(final GameTestHelper test, final IColony colony, final IBuilding site, final WorkOrderType type,
      final int priority)
    {
        // Focus this fixture on scheduling rather than footprint admission, exercised by the other construction tests.
        return registerOrder(test, colony, site, type, priority, true);
    }

    private static WorkOrderBuilding registerOrder(final GameTestHelper test, final IColony colony, final IBuilding site, final WorkOrderType type,
      final int priority, final boolean trustedFixtureOrder)
    {
        final var order = WorkOrderBuilding.create(type, site);
        final var blueprint = BlueprintUtil.createBlueprint(test.getLevel(), site.getID(), false, (short) 3, (short) 1, (short) 3,
          "controlled-forester", Optional.of(site.getID()));
        order.setBlueprint(blueprint, test.getLevel());
        order.setPriority(priority);
        colony.getWorkManager().addWorkOrder(order, trustedFixtureOrder);
        test.assertTrue(colony.getWorkManager().getWorkOrder(order.getID()) == order, "Native work manager did not retain the order");
        return order;
    }

    private static void setting(final GameTestHelper test, final IColony colony, final String key, final String value)
    {
        test.assertTrue(ColonySettings.set(colony, ColonySettings.key(key), value, "GameTest", false) == null, "Could not set " + key);
    }

    private static IBuilding hut(final GameTestHelper test, final IColony colony, final Block block, final BlockPos pos, final String path,
      final int buildingLevel)
    {
        final var level = test.getLevel();
        level.setBlockAndUpdate(pos.below(), Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(pos, block.defaultBlockState());
        final var tile = (AbstractTileEntityColonyBuilding) level.getBlockEntity(pos);
        tile.setStructurePack(StructurePacks.getStructurePack(PACK));
        tile.setBlueprintPath(path + "1.blueprint");
        final var hut = colony.getServerBuildingManager().addNewBuilding(tile, level);
        test.assertTrue(hut != null, "Native colony did not register " + path);
        hut.setBuildingLevel(buildingLevel);
        hut.onUpgradeComplete(null, buildingLevel);
        return hut;
    }

    private static ICitizenData staff(final GameTestHelper test, final IColony colony, final IBuilding hut)
    {
        final var citizen = colony.getCitizenManager().createAndRegisterCivilianData();
        citizen.setSaturation(20);
        colony.getCitizenManager().spawnOrCreateCivilian(citizen, test.getLevel(), List.of(hut.getID().south()), true);
        test.assertTrue(hut.getModule(WorkerBuildingModule.class).assignCitizen(citizen), "Native Builder assignment failed");
        return citizen;
    }
}
