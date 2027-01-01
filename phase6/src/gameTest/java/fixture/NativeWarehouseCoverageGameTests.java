// GPL-3.0. This fixture is loaded only by the headless GameTest run.
package fixture;

import com.backwards.colonyautopilot.ColonySettings;
import com.backwards.colonyautopilot.GrowthDirector;
import com.backwards.colonyautopilot.api.AddonApi;
import com.ldtteam.structurize.storage.StructurePacks;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.requestsystem.request.RequestState;
import com.minecolonies.api.colony.requestsystem.requestable.StackList;
import com.minecolonies.api.tileentities.AbstractTileEntityColonyBuilding;
import com.minecolonies.core.tileentities.TileEntityRack;
import com.mojang.authlib.GameProfile;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.commands.CommandSource;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.items.IItemHandler;

import java.lang.reflect.Method;
import java.util.List;
import java.util.UUID;

@GameTestHolder("colonyautopilot_gametest")
@PrefixGameTestTemplate(false)
public final class NativeWarehouseCoverageGameTests
{
    private static final String PACK = "Caledonia";

    @GameTest(template = "colony", batch = "native_partial_addon_reserve", timeoutTicks = 3400)
    public static void partialAddonReservationTopsUpReleasesAndRevalidatesAgainstRealRacks(final GameTestHelper test)
    {
        if (StructurePacks.getStructurePack(PACK) == null)
        {
            test.runAfterDelay(10, () -> partialAddonReservationTopsUpReleasesAndRevalidatesAgainstRealRacks(test));
            return;
        }
        final var level = test.getLevel();
        final var center = test.absolutePos(new BlockPos(6, 1, 6));
        final var owner = FakePlayerFactory.get(level, new GameProfile(UUID.fromString("aae0b0e5-0f5b-4fc2-8c44-3c2b3288a56e"), "ReserveFixture"));
        owner.setPos(center.getX() + .5, center.getY(), center.getZ() + .5);
        final var manager = IColonyManager.getInstance();
        final var colony = manager.createColony(level, center, owner, "Disposable partial addon reserve", PACK);
        test.assertTrue(colony != null, "Could not create the native reservation colony");
        boolean running = false;
        try
        {
            set(test, colony, "growth.enabled", "false");
            set(test, colony, "autoupgrade.enabled", "false");
            set(test, colony, "research.autoResearch", "false");
            set(test, colony, "production.enabled", "false");
            set(test, colony, "providence.enabled", "false");
            set(test, colony, "strategy.enabled", "true");
            set(test, colony, "strategy.mode", "auto");
            building(test, colony, center, ModBlocks.blockHutTownHall, "fundamentals/townhall");
            final var warehouse = building(test, colony, center.west(3), ModBlocks.blockHutWareHouse, "craftsmanship/storage/warehouse");
            final var at = warehouse.getID().north();
            level.setBlockAndUpdate(at, ModBlocks.blockRack.defaultBlockState());
            warehouse.registerBlockPosition(level.getBlockState(at), at, level);
            final var rack = ((TileEntityRack) level.getBlockEntity(at)).getInventory();
            test.assertTrue(rack.insertItem(0, new ItemStack(Items.AMETHYST_SHARD, 4), false).isEmpty(), "Could not stage the real Warehouse stock");
            final var access = ColonyGameTests.researchAddon;
            final var ref = new AddonApi.ColonyRef(colony.getDimension().location(), colony.getID());
            final var id = ResourceLocation.fromNamespaceAndPath(ColonyGameTests.NAMESPACE, "partial_amethyst");
            final var supply = new AddonApi.Resource(ResourceLocation.parse("minecraft:amethyst_shard"), 10, AddonApi.ResourceUse.RESERVE_PARTIAL, null);
            final var request = new AddonApi.Request(ref, id, 70, supply, null, List.of());
            final var source = level.getServer().createCommandSourceStack().withLevel(level).withEntity(owner).withPermission(0).withSource(CommandSource.NULL);
            final int granted = level.getServer().getCommands().getDispatcher().execute(
              "colonyautopilot addons authorize " + ColonyGameTests.NAMESPACE + " resources " + colony.getID(), source);
            test.assertTrue(granted == 1 && access.submit(request).state() == AddonApi.State.ACCEPTED, "Owner could not authorize a real native reservation");
            test.runAfterDelay(20, new PartialReserveRun(test, colony, owner, rack, access, request)::observe);
            running = true;
        }
        catch (final CommandSyntaxException ex)
        {
            throw new IllegalStateException("Could not authorize colony resources", ex);
        }
        finally
        {
            if (!running) { manager.deleteColonyByWorld(colony.getID(), false, level); }
        }
    }

    private static final class PartialReserveRun
    {
        private final GameTestHelper test;
        private final IColony colony;
        private final ServerPlayer owner;
        private final IItemHandler rack;
        private final AddonApi.Access access;
        private final AddonApi.Request request;
        private int stage;
        private long expiry;

        private PartialReserveRun(final GameTestHelper test, final IColony colony, final ServerPlayer owner, final IItemHandler rack,
          final AddonApi.Access access, final AddonApi.Request request)
        {
            this.test = test;
            this.colony = colony;
            this.owner = owner;
            this.rack = rack;
            this.access = access;
            this.request = request;
        }

        private void observe()
        {
            boolean running = false;
            try
            {
                colony.getPackageManager().getCloseSubscribers().add(owner);
                final var status = access.status(request.colony(), request.id());
                final var supply = (AddonApi.Resource) request.objective();
                final long held = status.measurements().getOrDefault("reserved", 0L);
                if (stage == 0 && held == 4)
                {
                    test.assertTrue(status.state() == AddonApi.State.STARTED && status.measurements().get("remaining") == 6L
                        && rack.getStackInSlot(0).getCount() == 4 && access.stock(request.colony(), supply, null).measurements().get("available") == 0L,
                      "Initial partial commitment changed inventory or left its stock available to a competitor");
                    expiry = status.measurements().get("expiresAt");
                    final var released = access.releaseReservation(request.colony(), request.id(), 2);
                    test.assertTrue(released.measurements().get("reserved") == 2L && released.measurements().get("released") == 2L
                        && access.stock(request.colony(), supply, null).measurements().get("available") == 2L,
                      "A partial release did not immediately free exactly two items");
                    test.assertTrue(access.releaseReservation(request.colony(), request.id(), 3).state() == AddonApi.State.REJECTED,
                      "A provider released more stock than it held");
                    rack.insertItem(0, new ItemStack(Items.AMETHYST_SHARD, 6), false);
                    stage++;
                }
                else if (stage == 1 && held == 8)
                {
                    test.assertTrue(status.measurements().get("remaining") == 0L && status.measurements().get("expiresAt") == expiry
                        && access.submit(request).equals(status) && rack.getStackInSlot(0).getCount() == 10
                        && access.stock(request.colony(), supply, null).measurements().get("available") == 2L,
                      "Top-up reclaimed released stock, extended the lease, or duplicated the request");
                    rack.extractItem(0, 7, false);
                    stage++;
                }
                else if (stage == 2 && held == 3)
                {
                    test.assertTrue(status.measurements().get("remaining") == 5L && status.measurements().get("expiresAt") == expiry,
                      "Reservation kept credit for missing physical stock");
                    test.assertTrue(access.cancel(request.colony(), request.id()).state() == AddonApi.State.CANCELLED
                        && access.stock(request.colony(), supply, null).measurements().get("available") == 3L
                        && rack.getStackInSlot(0).getCount() == 3, "Cancel did not release the remaining claim without moving items");
                    test.succeed();
                    return;
                }
                test.assertTrue(test.getTick() < 3000, "Partial reservation stalled at stage " + stage + " with " + status);
                test.runAfterDelay(20, this::observe);
                running = true;
            }
            finally
            {
                if (!running) { IColonyManager.getInstance().deleteColonyByWorld(colony.getID(), false, test.getLevel()); }
            }
        }
    }

    @GameTest(template = "colony", batch = "native_warehouse_coverage", timeoutTicks = 400)
    public static void researchDoesNotTreatUnloadedWarehouseStockAsMissing(final GameTestHelper test)
    {
        if (StructurePacks.getStructurePack(PACK) == null)
        {
            test.runAfterDelay(10, () -> researchDoesNotTreatUnloadedWarehouseStockAsMissing(test));
            return;
        }
        final var level = test.getLevel();
        final BlockPos center = test.absolutePos(new BlockPos(6, 1, 6));
        final var owner = FakePlayerFactory.get(level,
          new GameProfile(UUID.fromString("ca42103f-6bd9-4a1c-a375-d4219def8d8d"), "WarehouseCoverage"));
        final var manager = IColonyManager.getInstance();
        final var colony = manager.createColony(level, center, owner, "Disposable Warehouse coverage", PACK);
        test.assertTrue(colony != null, "Could not create the native Warehouse coverage colony");
        boolean staged = false;
        try
        {
            set(test, colony, "growth.enabled", "false");
            set(test, colony, "autoupgrade.enabled", "false");
            set(test, colony, "research.autoResearch", "false");
            set(test, colony, "production.enabled", "true");
            set(test, colony, "providence.enabled", "false");
            set(test, colony, "workshops.warehouseStock", "false");
            final var warehouse = building(test, colony, center.west(3), ModBlocks.blockHutWareHouse, "craftsmanship/storage/warehouse");
            final var university = building(test, colony, center.east(3), ModBlocks.blockHutUniversity, "education/university");
            final BlockPos rackPosition = warehouse.getID().north();
            level.setBlockAndUpdate(rackPosition, ModBlocks.blockRack.defaultBlockState());
            warehouse.registerBlockPosition(level.getBlockState(rackPosition), rackPosition, level);
            final var rack = ((TileEntityRack) level.getBlockEntity(rackPosition)).getInventory();
            test.assertTrue(rack.insertItem(0, new ItemStack(Items.OAK_PLANKS, 32), false).isEmpty(), "Could not stock a real Warehouse rack");
            final var materials = List.of(new ItemStack(Items.OAK_PLANKS));

            // The native Warehouse lists a registered container whose chunk is unavailable. The review must not load it.
            final BlockPos unloaded = warehouse.getID().offset(2048, 0, 2048);
            test.assertTrue(!level.isLoaded(unloaded), "The incomplete Warehouse scenario needs an unloaded rack location");
            warehouse.addContainerPosition(unloaded);
            final var request = university.createRequest(new StackList(materials, "University fixture supply", 12), true);
            final var requestManager = colony.getRequestManager();
            final var before = requestManager.getRequestForToken(request);
            test.assertTrue(before != null, "Could not register a real native University request");
            final RequestState originalState = before.getState();
            final Object economy = economy();
            final Method prepare = method(economy.getClass(), "prepareResearch", IColony.class, List.class, int.class);
            final Object partial = prepare.invoke(economy, colony, materials, 32);
            final Method detail = method(partial.getClass(), "detail");
            final Method actionable = method(partial.getClass(), "actionable");
            final Method deferred = method(partial.getClass(), "deferred");
            test.assertTrue(Boolean.TRUE.equals(deferred.invoke(partial)) && Boolean.FALSE.equals(actionable.invoke(partial))
                && detail.invoke(partial).toString().startsWith("UNKNOWN · Warehouse stock review is incomplete"),
              "A partial native Warehouse review reported stock as missing or dispatched procurement: " + detail.invoke(partial));
            method(economy.getClass(), "evaluate", IColony.class).invoke(economy, colony);
            test.assertTrue(GrowthDirector.planningStatus(colony).stream().anyMatch(line -> line.contains("Warehouse stock review is incomplete")),
              "The incomplete native Warehouse release decision did not appear in the planning diagnostics");
            final var retained = requestManager.getRequestForToken(request);
            test.assertTrue(retained != null && retained.getState() == originalState && rack.getStackInSlot(0).getCount() == 32
                && !level.isLoaded(unloaded), "Stock review disturbed a native order, changed stock, or loaded the remote chunk");
            warehouse.removeContainerPosition(unloaded);

            test.runAfterDelay(1, () -> {
                try
                {
                    final Object complete = prepare.invoke(economy, colony, materials, 32);
                    test.assertTrue(Boolean.FALSE.equals(deferred.invoke(complete)) && Boolean.TRUE.equals(actionable.invoke(complete))
                        && detail.invoke(complete).toString().startsWith("AVAILABLE · matching unreserved Warehouse stock"),
                      "Research did not resume once Warehouse coverage became complete: " + detail.invoke(complete));
                    test.succeed();
                }
                catch (final ReflectiveOperationException failure)
                {
                    throw new IllegalStateException("Could not reevaluate native research stock", failure);
                }
                finally
                {
                    manager.deleteColonyByWorld(colony.getID(), false, level);
                }
            });
            staged = true;
        }
        catch (final ReflectiveOperationException failure)
        {
            throw new IllegalStateException("Could not evaluate native research stock", failure);
        }
        finally
        {
            if (!staged)
            {
                manager.deleteColonyByWorld(colony.getID(), false, level);
            }
        }
    }

    private static Object economy() throws ReflectiveOperationException
    {
        final Object growth = method(GrowthDirector.class, "active").invoke(null);
        final Object planning = method(GrowthDirector.class, "colonyPlanning").invoke(growth);
        return method(planning.getClass(), "economy").invoke(planning);
    }

    private static Method method(final Class<?> owner, final String name, final Class<?>... types) throws ReflectiveOperationException
    {
        final Method method = owner.getDeclaredMethod(name, types);
        method.setAccessible(true);
        return method;
    }

    private static com.minecolonies.api.colony.buildings.IBuilding building(final GameTestHelper test, final IColony colony,
      final BlockPos at, final Block block, final String path)
    {
        final var level = test.getLevel();
        level.setBlockAndUpdate(at, block.defaultBlockState());
        final var tile = (AbstractTileEntityColonyBuilding) level.getBlockEntity(at);
        tile.setStructurePack(StructurePacks.getStructurePack(PACK));
        tile.setBlueprintPath(path + "1.blueprint");
        final var building = colony.getServerBuildingManager().addNewBuilding(tile, level);
        test.assertTrue(building != null, "Could not register " + path);
        building.setBuildingLevel(1);
        building.onUpgradeComplete(null, 1);
        return building;
    }

    private static void set(final GameTestHelper test, final IColony colony, final String path, final String value)
    {
        final String error = ColonySettings.set(colony, ColonySettings.key(path), value, "GameTest", false);
        test.assertTrue(error == null, "Could not set " + path + ": " + error);
    }
}
