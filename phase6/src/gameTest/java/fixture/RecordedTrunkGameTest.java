// GPL-3.0. Real founding cuts, original receipts and protection controls after canopy loss.
package fixture;

import com.ldtteam.structurize.storage.StructurePacks;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.entity.citizen.AbstractEntityCitizen;
import com.minecolonies.core.colony.Colony;
import com.minecolonies.core.tileentities.TileEntityRack;
import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.lang.reflect.Method;
import java.util.UUID;
import java.util.function.Consumer;

@GameTestHolder("colonyautopilot_recorded_trunk")
@PrefixGameTestTemplate(false)
@EventBusSubscriber(modid="colonyautopilot_gametest")
public final class RecordedTrunkGameTest
{
    private static final String UNFINISHED = "colonyautopilot:unfinished_tree_trunks";
    private static final java.util.Map<Integer, String> observations = new java.util.HashMap<>();

    /** Read-only trace of the original day-40 tree; never dispatches or alters a worker. */
    @SubscribeEvent
    public static void observeSavedTree(final ServerTickEvent.Post event)
    {
        if (!Boolean.getBoolean("colonyautopilot.fixture.trunkObservation")
          || !"colonyautopilot_settlement_resume".equals(System.getProperty("neoforge.enabledGameTestNamespaces"))) { return; }
        for (final var colony : IColonyManager.getInstance().getAllColonies().stream().limit(4).toList())
        {
            if (!(colony.getWorld() instanceof ServerLevel level)) { continue; }
            final var hall = colony.getServerBuildingManager().getTownHall();
            if (hall == null || !(level.getBlockEntity(hall.getID()) instanceof TileEntityRack rack)) { continue; }
            final var root = hall.getID().offset(24, 0, -20);
            final var blocks = new java.util.ArrayList<String>();
            for (int y = 0; y < 5; y++) { blocks.add(level.getBlockState(root.above(y)).toString()); }
            final var inventories = new java.util.ArrayList<String>();
            for (final var citizen : colony.getCitizenManager().getCitizens())
            {
                inventories.add(citizen.getId() + ":logs=" + count(citizen.getInventory(), Items.BIRCH_LOG)
                  + ":planks=" + count(citizen.getInventory(), Items.BIRCH_PLANKS)
                  + ":seeds=" + count(citizen.getInventory(), Items.BIRCH_SAPLING));
            }
            final String state = blocks + " receipts=" + rack.getPersistentData().getCompound(UNFINISHED).getString(Long.toString(root.above(2).asLong()))
              + "/" + rack.getPersistentData().getCompound(UNFINISHED).getString(Long.toString(root.above(3).asLong()))
              + " Hall=" + count(rack.getInventory(), Items.BIRCH_LOG) + "/" + count(rack.getInventory(), Items.BIRCH_PLANKS)
              + " citizens=" + inventories;
            final String previous = observations.put(colony.getID(), state);
            if (!state.equals(previous))
            {
                com.mojang.logging.LogUtils.getLogger().info("RECORDED_TRUNK_SAVED tick={} colony={} {}", level.getGameTime(), colony.getID(), state);
                if (previous == null)
                {
                    try
                    {
                        final var accepts = method("CitizenWoodConversion", "acceptsFoundingInput", ServerLevel.class, ItemStack.class, ItemStack.class);
                        com.mojang.logging.LogUtils.getLogger().info("RECORDED_TRUNK_ROUTES spruceLogToBirch={} spruceBoardsToBirch={}",
                          accepts.invoke(null, level, new ItemStack(Items.SPRUCE_LOG), new ItemStack(Items.BIRCH_LOG)),
                          accepts.invoke(null, level, new ItemStack(Items.SPRUCE_PLANKS), new ItemStack(Items.BIRCH_PLANKS)));
                    }
                    catch (final ReflectiveOperationException failure) { throw new IllegalStateException(failure); }
                    catch (final Exception failure) { throw new IllegalStateException(failure); }
                }
            }
        }
    }

    @GameTest(template="colony", batch="recorded_trunk_paid", timeoutTicks=300)
    public static void actualPaidFirstCutCanFinishAfterTheCanopyDisappears(final GameTestHelper test) throws Exception
    {
        run(test, 0);
    }

    @GameTest(template="colony", batch="recorded_trunk_unrecorded", timeoutTicks=300)
    public static void unrelatedBareLogsAndTheOldUntypedPointerRemainUntouched(final GameTestHelper test) throws Exception
    {
        run(test, 1);
    }

    @GameTest(template="colony", batch="recorded_trunk_replaced", timeoutTicks=300)
    public static void aDifferentSpeciesCannotReuseTheOldTreeReceipt(final GameTestHelper test) throws Exception
    {
        run(test, 2);
    }

    @GameTest(template="colony", batch="recorded_trunk_veto", timeoutTicks=300)
    public static void aCancelledNativeBreakRetainsTheTreeAndOriginalCargo(final GameTestHelper test) throws Exception
    {
        run(test, 3);
    }

    @GameTest(template="colony", batch="recorded_trunk_zone", timeoutTicks=300)
    public static void aNewProtectedZoneBlocksEvenTheRecordedUpperTrunk(final GameTestHelper test) throws Exception
    {
        run(test, 4);
    }

    @GameTest(template="colony", batch="recorded_trunk_reach", timeoutTicks=300)
    public static void theReceiptCannotBreakAnUpperLogBeyondPhysicalReach(final GameTestHelper test) throws Exception
    {
        run(test, 5);
    }

    @GameTest(template="colony", batch="recorded_trunk_strip", timeoutTicks=300)
    public static void paidStrippingKeepsTheExactRemainingTrunkHarvestable(final GameTestHelper test) throws Exception
    {
        run(test, 6);
    }

    @GameTest(template="colony", batch="recorded_trunk_strip_denied", timeoutTicks=300)
    public static void aCancelledStripCannotRewriteTheSavedTreeReceipt(final GameTestHelper test) throws Exception
    {
        run(test, 7);
    }

    private static void run(final GameTestHelper test, final int control) throws Exception
    {
        final var at = test.absolutePos(new BlockPos(8000, 80, 10));
        if (StructurePacks.getStructurePack("Caledonia") == null || !ready(test, at))
        {
            test.runAfterDelay(10, () -> {
                try { run(test, control); }
                catch (final Exception failure) { throw new IllegalStateException(failure); }
            });
            return;
        }
        final var scene = scene(test, at);
        try
        {
            final var level = test.getLevel();
            final var rack = scene.rack();
            final var actor = scene.actor();
            final var root = scene.root();
            if (control == 1)
            {
                clearCanopy(level, root);
                rack.getPersistentData().putLong("colonyautopilot:founding_next_trunk", root.asLong());
                final String action = gather(scene, root, Items.BIRCH_LOG);
                test.assertTrue(level.getBlockState(root).is(Blocks.BIRCH_LOG) && logs(actor) == 0
                  && rack.getPersistentData().getCompound(UNFINISHED).isEmpty(),
                  "A bare unrecorded log must not be accepted because an old untyped pointer names it: " + action);
                test.succeed();
                return;
            }
            final String first = gather(scene, root, Items.BIRCH_LOG);
            test.assertTrue(first.startsWith("founding adult gathered") && level.isEmptyBlock(root) && logs(actor) == 1,
              "The fixture's only receipt must originate from a real permitted first cut and its actual natural log drop: " + first);
            test.assertTrue(rack.getPersistentData().getCompound(UNFINISHED).getString(Long.toString(root.above().asLong()))
              .equals("minecraft:birch_log"), "The real cut must record its exact next log and species");
            clearCanopy(level, root); // Deterministic canopy-loss condition, never an invented log or sapling.
            final var receipt = rack.getPersistentData().getCompound(UNFINISHED).copy();
            if (control == 6 || control == 7)
            {
                // This fixture checks synchronous paid transactions, not travel.
                // Set up each interaction at real reach; deposit the original
                // log through production code before asking for another item.
                final var stand = actor.position();
                actor.setPos(Vec3.atBottomCenterOf(scene.hall().getID().south()));
                actor.setOnGround(true);
                final String delivered = (String) method("FoundingTimber", "review", IColony.class, ServerLevel.class,
                  IBuilding.class, TileEntityRack.class, AbstractEntityCitizen.class)
                  .invoke(null, scene.colony(), level, scene.hall(), rack, actor);
                test.assertTrue(count(rack.getInventory(), Items.BIRCH_LOG) == 1 && logs(actor) == 0
                  && !actor.getPersistentData().contains("colonyautopilot:founding_log"),
                  "The first actual log must settle once before the stripping transaction: " + delivered);
                actor.setPos(stand);
                actor.setOnGround(true);
                // Declared finite fixture equipment; the native action must wear it.
                final var axe = new ItemStack(Items.WOODEN_AXE);
                test.assertTrue(net.neoforged.neoforge.items.ItemHandlerHelper.insertItemStacked(
                  actor.getCitizenData().getInventory(), axe, false).isEmpty(), "Fixture axe must fit the real inventory");
                final boolean[] vetoed = {false};
                final Consumer<BlockEvent.BreakEvent> veto = event -> {
                    if (event.getLevel() == level && event.getPos().equals(root.above()))
                    { vetoed[0] = true; event.setCanceled(true); }
                };
                if (control == 7) { NeoForge.EVENT_BUS.addListener(veto); }
                final String stripped;
                try { stripped = gather(scene, root.above(), Items.STRIPPED_BIRCH_LOG); }
                finally { if (control == 7) { NeoForge.EVENT_BUS.unregister(veto); } }
                final var tool = java.util.stream.IntStream.range(0, actor.getCitizenData().getInventory().getSlots())
                  .mapToObj(actor.getCitizenData().getInventory()::getStackInSlot)
                  .filter(item -> item.is(Items.WOODEN_AXE)).findFirst().orElseThrow();
                if (control == 7)
                {
                    test.assertTrue(vetoed[0] && level.getBlockState(root.above()).is(Blocks.BIRCH_LOG)
                      && tool.getDamageValue() == 0 && receipt.equals(rack.getPersistentData().getCompound(UNFINISHED))
                      && count(actor.getCitizenData().getInventory(), Items.STRIPPED_BIRCH_LOG) == 0,
                      "A cancelled native action must preserve the exact receipt, tool and standing log: " + stripped);
                }
                else
                {
                    test.assertTrue(level.getBlockState(root.above()).is(Blocks.STRIPPED_BIRCH_LOG) && tool.getDamageValue() == 1
                      && count(actor.getCitizenData().getInventory(), Items.STRIPPED_BIRCH_LOG) == 0,
                      "Stripping must transform the real block and charge exactly one axe use, without producing a log: " + stripped);
                    test.assertTrue(rack.getPersistentData().getCompound(UNFINISHED).getString(Long.toString(root.above().asLong()))
                      .equals("minecraft:stripped_birch_log"), "The successful paid strip must update its matching original tree receipt");
                    final String harvested = gather(scene, root.above(), Items.STRIPPED_BIRCH_LOG);
                    test.assertTrue(level.isEmptyBlock(root.above())
                      && count(actor.getCitizenData().getInventory(), Items.STRIPPED_BIRCH_LOG) == 1
                      && count(rack.getInventory(), Items.BIRCH_LOG) == 1
                      && actor.getPersistentData().getInt("colonyautopilot:founding_cargo_count") == 1
                      && rack.getPersistentData().getCompound(UNFINISHED).getString(Long.toString(root.above(2).asLong()))
                        .equals("minecraft:birch_log"),
                      "The stripped suspended log must yield one actual item and retain the next unstripped trunk: " + harvested);
                    gather(scene, root.above(), Items.STRIPPED_BIRCH_LOG);
                    test.assertTrue(count(actor.getCitizenData().getInventory(), Items.STRIPPED_BIRCH_LOG) == 1,
                      "A completed paid strip and harvest cannot be replayed for another log");
                }
            }
            else if (control == 2)
            {
                level.setBlockAndUpdate(root.above(), Blocks.OAK_LOG.defaultBlockState());
                level.setBlockAndUpdate(root.above(2), Blocks.OAK_LOG.defaultBlockState());
                final String action = gather(scene, root.above(), Items.OAK_LOG);
                test.assertTrue(level.getBlockState(root.above()).is(Blocks.OAK_LOG) && logs(actor) == 1
                  && count(actor.getCitizenData().getInventory(), Items.OAK_LOG) == 0
                  && receipt.equals(rack.getPersistentData().getCompound(UNFINISHED)),
                  "Replacing a recorded birch with oak cannot authorize the bare replacement: " + action);
            }
            else if (control == 3)
            {
                final boolean[] observed = {false};
                final Consumer<BlockEvent.BreakEvent> veto = event -> {
                    if (event.getLevel() == level && event.getPos().equals(root.above()))
                    { observed[0] = true; event.setCanceled(true); }
                };
                NeoForge.EVENT_BUS.addListener(veto);
                final String action;
                try { action = gather(scene, root.above(), Items.BIRCH_LOG); }
                finally { NeoForge.EVENT_BUS.unregister(veto); }
                test.assertTrue(observed[0] && level.getBlockState(root.above()).is(Blocks.BIRCH_LOG) && logs(actor) == 1
                  && receipt.equals(rack.getPersistentData().getCompound(UNFINISHED)),
                  "The recorded continuation still needs a successful native break event without spending or duplicating cargo: " + action);
            }
            else if (control == 4)
            {
                final var type = Class.forName("com.backwards.colonyautopilot.SiteSelector$Footprint");
                final var constructor = type.getDeclaredConstructor(int.class, int.class, int.class, int.class);
                constructor.setAccessible(true);
                final var zone = constructor.newInstance(root.getX(), root.getZ(), root.getX(), root.getZ());
                final Object zones = method("ProtectedZones", "get", ServerLevel.class).invoke(null, level);
                test.assertTrue((boolean) method("ProtectedZones", "add", int.class, type).invoke(zones, scene.colony().getID(), zone),
                  "The protection control needs a real persisted protected zone");
                final String action = gather(scene, root.above(), Items.BIRCH_LOG);
                test.assertTrue(level.getBlockState(root.above()).is(Blocks.BIRCH_LOG) && logs(actor) == 1
                  && receipt.equals(rack.getPersistentData().getCompound(UNFINISHED)),
                  "A new protected zone must override the older tree receipt without consuming it: " + action);
            }
            else if (control == 5)
            {
                // This is a synchronous reach control; no walking claim is made.
                actor.setPos(Vec3.atBottomCenterOf(root.south(12)));
                actor.setOnGround(true);
                final String action = gather(scene, root.above(), Items.BIRCH_LOG);
                test.assertTrue(level.getBlockState(root.above()).is(Blocks.BIRCH_LOG) && logs(actor) == 1
                  && receipt.equals(rack.getPersistentData().getCompound(UNFINISHED)),
                  "An original receipt cannot grant remote harvest or extra loot: " + action);
            }
            else
            {
                final String second = gather(scene, root.above(), Items.BIRCH_LOG);
                test.assertTrue(second.startsWith("founding adult gathered") && level.isEmptyBlock(root.above()) && logs(actor) == 2,
                  "After canopy loss, the exact previously recorded log must become one real item: " + second);
                final String third = gather(scene, root.above(2), Items.BIRCH_LOG);
                test.assertTrue(third.startsWith("founding adult gathered") && level.isEmptyBlock(root.above(2)) && logs(actor) == 3
                  && rack.getPersistentData().getCompound(UNFINISHED).isEmpty()
                  && actor.getPersistentData().getInt("colonyautopilot:founding_cargo_count") == 3,
                  "The final actual cut must close the continuation receipt and conserve exactly three logs: " + third);
                gather(scene, root.above(2), Items.BIRCH_LOG);
                test.assertTrue(logs(actor) == 3 && count(rack.getInventory(), Items.BIRCH_LOG) == 0,
                  "Repeating a completed harvest cannot synthesize a fourth log or acknowledge a remote delivery");
            }
            test.succeed();
        }
        finally
        {
            IColonyManager.getInstance().deleteColonyByWorld(scene.colony().getID(), false, test.getLevel());
            scene.owner().discard();
        }
    }

    private static Scene scene(final GameTestHelper test, final BlockPos at)
    {
        final var level = test.getLevel();
        final var owner = FakePlayerFactory.get(level, new GameProfile(UUID.randomUUID(), "RecordedTrunk"));
        owner.setPos(Vec3.atBottomCenterOf(at));
        level.addNewPlayer(owner);
        final var colony = (Colony) IColonyManager.getInstance().createColony(level, at, owner, "Paid recorded trunk", "Caledonia");
        test.assertTrue(colony != null, "Could not create the native tree-harvest colony");
        NativeCoordinatedSiteGameTests.prepareGround(test, colony, at);
        final var hall = NativeStrategicGovernorGameTests.hut(test, colony, ModBlocks.blockHutTownHall, at, "fundamentals/townhall", 0);
        final var rack = (TileEntityRack) level.getBlockEntity(at);
        for (int slot = 0; slot < rack.getInventory().getSlots(); slot++) { rack.getInventory().setStackInSlot(slot, ItemStack.EMPTY); }
        final var root = at.offset(24, 0, -20);
        for (final var pos : BlockPos.betweenClosed(root.offset(-2, 0, -2), root.offset(2, 5, 3)))
        { level.setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState()); }
        for (int y = 0; y < 3; y++) { level.setBlockAndUpdate(root.above(y), Blocks.BIRCH_LOG.defaultBlockState()); }
        for (final var pos : BlockPos.betweenClosed(root.offset(-1, 3, -1), root.offset(1, 3, 1)))
        { level.setBlockAndUpdate(pos, Blocks.BIRCH_LEAVES.defaultBlockState().setValue(LeavesBlock.DISTANCE, 1)); }
        final var citizen = colony.getCitizenManager().createAndRegisterCivilianData();
        colony.getCitizenManager().spawnOrCreateCivilian(citizen, level, java.util.List.of(root.south(2)), true);
        final var actor = citizen.getEntity().orElseThrow();
        actor.setPos(Vec3.atBottomCenterOf(root.south(2)));
        actor.setDeltaMovement(Vec3.ZERO);
        actor.setOnGround(true);
        citizen.setSaturation(20);
        for (int slot = 0; slot < citizen.getInventory().getSlots(); slot++) { citizen.getInventory().setStackInSlot(slot, ItemStack.EMPTY); }
        return new Scene(colony, owner, hall, rack, actor, root);
    }

    private static boolean ready(final GameTestHelper test, final BlockPos at)
    {
        final var level = test.getLevel();
        for (int x = (at.getX() - 48) >> 4; x <= (at.getX() + 48) >> 4; x++)
        { for (int z = (at.getZ() - 48) >> 4; z <= (at.getZ() + 48) >> 4; z++) { level.setChunkForced(x, z, true); } }
        return level.isPositionEntityTicking(at) && level.isPositionEntityTicking(at.offset(24, 0, -20));
    }

    private static void clearCanopy(final ServerLevel level, final BlockPos root)
    {
        for (final var pos : BlockPos.betweenClosed(root.offset(-1, 3, -1), root.offset(1, 3, 1)))
        { level.setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState()); }
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static String gather(final Scene scene, final BlockPos target, final net.minecraft.world.item.Item item) throws Exception
    {
        final var raw = Class.forName("com.backwards.colonyautopilot.FoundingTimber$Raw");
        return (String) method("FoundingTimber", "gather", IColony.class, ServerLevel.class, IBuilding.class, TileEntityRack.class,
          AbstractEntityCitizen.class, raw, ItemStack.class, boolean.class, BlockPos.class).invoke(null, scene.colony(),
          scene.owner().serverLevel(), scene.hall(), scene.rack(), scene.actor(), Enum.valueOf((Class) raw, "TIMBER"),
          new ItemStack(item), true, target);
    }

    private static int logs(final AbstractEntityCitizen actor) { return count(actor.getCitizenData().getInventory(), Items.BIRCH_LOG); }
    private static int count(final IItemHandler inventory, final net.minecraft.world.item.Item item)
    {
        int result = 0;
        for (int slot = 0; slot < inventory.getSlots(); slot++)
        { final var stack = inventory.getStackInSlot(slot); if (stack.is(item)) { result += stack.getCount(); } }
        return result;
    }
    private static Method method(final String type, final String name, final Class<?>... parameters) throws Exception
    {
        final var method = Class.forName("com.backwards.colonyautopilot." + type).getDeclaredMethod(name, parameters);
        method.setAccessible(true);
        return method;
    }
    private record Scene(Colony colony, FakePlayer owner, IBuilding hall, TileEntityRack rack, AbstractEntityCitizen actor, BlockPos root) {}
}
