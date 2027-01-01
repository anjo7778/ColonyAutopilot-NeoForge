// GPL-3.0. Loaded only in disposable headless GameTests.
package fixture;

import com.backwards.colonyautopilot.ColonySettings;
import com.ldtteam.structurize.api.RotationMirror;
import com.ldtteam.structurize.blueprints.v1.Blueprint;
import com.ldtteam.structurize.storage.StructurePacks;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.workorders.IBuilderWorkOrder;
import com.minecolonies.api.colony.workorders.WorkOrderType;
import com.minecolonies.api.entity.citizen.Skill;
import com.minecolonies.api.research.IGlobalResearchTree;
import com.minecolonies.api.tileentities.AbstractTileEntityColonyBuilding;
import com.minecolonies.core.colony.Colony;
import com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingBuilder;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingTownHall;
import com.minecolonies.core.colony.workorders.WorkOrderBuilding;
import com.minecolonies.core.tileentities.TileEntityRack;
import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.ItemHandlerHelper;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.stream.IntStream;

@GameTestHolder("colonyautopilot_gametest")
@PrefixGameTestTemplate(false)
public final class NativeSpatialUpgradeGameTests
{
    private static final String MOD = "com.backwards.colonyautopilot.";
    private static final String PACK = "Space Wars";
    private static final String FIRST = "craftsmanship/carpentry/fletcher1.blueprint";
    private static final String SECOND = "craftsmanship/carpentry/fletcher2.blueprint";
    private static final int LIMIT = 16000;

    @GameTest(template = "colony", batch = "a4_native_expanding_upgrade", timeoutTicks = LIMIT)
    public static void nativeUpgradeMovesItsApproachBeforeExpanding(final GameTestHelper test)
    {
        if (StructurePacks.getStructurePack(PACK) == null || StructurePacks.getStructurePack("Caledonia") == null)
        {
            test.runAfterDelay(5, () -> nativeUpgradeMovesItsApproachBeforeExpanding(test));
            return;
        }
        final var scene = new UpgradeScene(test);
        scene.tick();
    }

    private static final class UpgradeScene
    {
        private final GameTestHelper test;
        private final ServerLevel level;
        private final Colony colony;
        private final ServerPlayer owner;
        private final BlockPos hall;
        private final BlockPos site;
        private final BlockPos oldLanding;
        private final BlockPos newLanding;
        private final BlockPos road;
        private final long oldDayTime;
        private final List<ChunkPos> forced = new ArrayList<>();
        private final CompletableFuture<Blueprint> levelOne;
        private final CompletableFuture<Blueprint> levelTwo;
        private BuildingBuilder builder;
        private IBuilding shop;
        private ICitizenData worker;
        private Object original;
        private Object alternate;
        private WorkOrderBuilding order;
        private List<IItemHandler> stock;
        private boolean funded;
        private boolean checkedChest;
        private int suppliedCutSandstone;
        private int cancelledOrder;
        private int ticks;

        UpgradeScene(final GameTestHelper test)
        {
            this.test = test;
            level = test.getLevel();
            hall = test.absolutePos(new BlockPos(4, 12, 4));
            site = hall.east(26);
            oldLanding = site.offset(-1, 0, 6);
            newLanding = oldLanding.south();
            road = oldLanding.south(6);
            oldDayTime = level.getDayTime();
            owner = FakePlayerFactory.get(level,
              new GameProfile(UUID.fromString("191e9f12-5f52-4db5-8e1e-a103ae2949e8"), "UpgradeApproach"));
            owner.setPos(hall.getX() + .5, hall.getY(), hall.getZ() + .5);
            colony = (Colony) IColonyManager.getInstance().createColony(level, hall, owner, "Native replacement approach", PACK);
            test.assertTrue(colony != null, "Could not create the real upgrade fixture colony");
            levelOne = StructurePacks.getBlueprintFuture(PACK, FIRST, true, level.registryAccess());
            levelTwo = StructurePacks.getBlueprintFuture(PACK, SECOND, true, level.registryAccess());
        }

        void tick()
        {
            boolean pending = false;
            try
            {
                ticks++;
                test.assertTrue(ticks < LIMIT / 5 - 4, "The native Fletcher upgrade did not finish. Stage "
                    + (order == null ? "not admitted" : order.getStage()) + ", funded " + funded);
                if (ticks == 1) { setup(); }
                level.setDayTime(3000);
                colony.getPackageManager().getCloseSubscribers().add(owner);
                worker.setSaturation(ICitizenData.MAX_SATURATION);
                if (worker.getEntity().isEmpty())
                {
                    colony.getCitizenManager().spawnOrCreateCivilian(worker, level, List.of(hall.north(9), hall.west(3)), true);
                }
                if (shop == null && levelOne.isDone() && levelTwo.isDone()) { installShop(); }
                if (shop != null && order == null) { reviewAccess(); }
                if (order != null)
                {
                    if (!funded && order.isRequested() && builder.getWorkOrder() == order && !builder.getNeededResources().isEmpty())
                    {
                        fundNativeBill();
                    }
                    if (shop.getBuildingLevel() == 2 && orders().isEmpty())
                    {
                        test.assertTrue(funded && alternate.equals(plan()), "The completed native upgrade did not commit the admitted approach");
                        final int surviving = stock.stream().mapToInt(UpgradeScene::cutSandstone).sum() + cutSandstone(worker.getInventory());
                        test.assertTrue(level.getBlockState(oldLanding.below()).is(Blocks.CUT_SANDSTONE) && surviving < suppliedCutSandstone,
                          "The Builder did not spend real cut sandstone and install the new native floor at the original apron");
                        test.assertTrue(level.getBlockState(road.below()).is(Blocks.DIRT_PATH), "The retained road was disturbed by construction");
                        test.succeed();
                        return;
                    }
                    test.assertTrue(orders().size() == 1 && orders().getFirst() == order,
                      "The paid native Fletcher upgrade was replaced or did not finish authoritatively");
                    test.assertTrue(alternate.equals(workPlan(order)) && original.equals(plan()),
                      "The replacement escaped its exact native work order or became permanent too early");
                }
                test.runAfterDelay(5, this::tick);
                pending = true;
            }
            catch (final ReflectiveOperationException failure)
            {
                throw new IllegalStateException("Could not exercise the coordinated native upgrade: " + failure, failure);
            }
            finally
            {
                if (!pending)
                {
                    level.setDayTime(oldDayTime);
                    IColonyManager.getInstance().deleteColonyByWorld(colony.getID(), false, level);
                    forced.forEach(chunk -> level.setChunkForced(chunk.x, chunk.z, false));
                }
            }
        }

        private void setup()
        {
            for (final String key : List.of("growth.enabled", "autoupgrade.enabled", "growth.buildPaths", "growth.terraform",
              "growth.lightVillage", "planning.constructionPreflight", "providence.enabled", "assistance.generateHutItems"))
            {
                set(key, "false");
            }
            set("planning.coordinatedSites", "true");
            set("planning.realisticProgression", "true");
            final var manager = IColonyManager.getInstance();
            for (int x = (hall.getX() - 14) >> 4; x <= (site.getX() + 15) >> 4; x++)
            {
                for (int z = (hall.getZ() - 20) >> 4; z <= (hall.getZ() + 16) >> 4; z++)
                {
                    final var chunk = level.getChunk(x, z);
                    final var position = chunk.getPos();
                    if (level.setChunkForced(x, z, true)) { forced.add(position); }
                    final var sample = new BlockPos(position.getMinBlockX(), hall.getY(), position.getMinBlockZ());
                    if (manager.getColonyByPosFromWorld(level, sample) == null)
                    {
                        final var known = manager.getClaimData(level.dimension(), position);
                        final var claim = known == null ? colony.claimNewChunk(position) : known;
                        claim.addColony(colony.getID(), chunk);
                        claim.setOwningColony(colony.getID(), chunk);
                    }
                    test.assertTrue(manager.getColonyByPosFromWorld(level, sample) == colony, "The upgrade fixture needs its exact native claim");
                }
            }
            for (final BlockPos p : BlockPos.betweenClosed(hall.offset(-12, -2, -17), site.offset(12, -2, 15)))
            {
                level.setBlock(p, Blocks.DIRT.defaultBlockState(), Block.UPDATE_CLIENTS);
                level.setBlock(p.above(), Blocks.GRASS_BLOCK.defaultBlockState(), Block.UPDATE_CLIENTS);
                for (int y = 2; y <= 5; y++) { level.setBlock(p.above(y), Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS); }
            }
            final var townHall = hut(hall, ModBlocks.blockHutTownHall, "Caledonia", "fundamentals/townhall2.blueprint", 2,
              hall.offset(-2, -1, -2), hall.offset(2, 2, 2));
            final var immigration = colony.getSettings().getSetting(BuildingTownHall.MOVE_IN);
            if (immigration.getValue()) { immigration.trigger(); }
            final var builderAt = hall.north(12);
            builder = (BuildingBuilder) hut(builderAt, ModBlocks.blockHutBuilder, "Caledonia", "fundamentals/builder3.blueprint", 3,
              builderAt.offset(-2, -1, -2), builderAt.offset(2, 2, 2));
            worker = colony.getCitizenManager().createAndRegisterCivilianData();
            test.assertTrue(builder.getModule(WorkerBuildingModule.class).assignCitizen(worker), "Could not assign a real native Builder");
            for (final Skill skill : List.of(Skill.Strength, Skill.Athletics, Skill.Adaptability)) { worker.getCitizenSkillHandler().incrementLevel(skill, 40); }
            for (final var tool : List.of(Items.IRON_AXE, Items.IRON_PICKAXE, Items.IRON_SHOVEL))
            {
                for (int i = 0; i < 3; i++) { ItemHandlerHelper.insertItemStacked(worker.getInventory(), new ItemStack(tool), false); }
            }
            stock = List.of(rack(builderAt.south(3)), rack(builderAt.south(4)), rack(builderAt.south(5)));
            test.assertTrue(townHall.getBuildingLevel() == 2, "The native town hall was not staged");
        }

        private IItemHandler rack(final BlockPos position)
        {
            level.setBlockAndUpdate(position, ModBlocks.blockRack.defaultBlockState());
            builder.registerBlockPosition(level.getBlockState(position), position, level);
            return ((TileEntityRack) level.getBlockEntity(position)).getInventory();
        }

        private IBuilding hut(final BlockPos at, final Block block, final String pack, final String path, final int tier,
          final BlockPos minimum, final BlockPos maximum)
        {
            level.setBlockAndUpdate(at, block.defaultBlockState());
            final var tile = (AbstractTileEntityColonyBuilding) level.getBlockEntity(at);
            tile.setStructurePack(StructurePacks.getStructurePack(pack));
            tile.setBlueprintPath(path);
            tile.setRotationMirror(RotationMirror.NONE);
            tile.setSchematicCorners(minimum, maximum);
            final var building = colony.getServerBuildingManager().addNewBuilding(tile, level);
            test.assertTrue(building != null, "Could not register native hut " + path);
            building.setRotationMirror(RotationMirror.NONE);
            building.setBuildingLevel(tier);
            building.onUpgradeComplete(null, tier);
            return building;
        }

        private void installShop() throws ReflectiveOperationException
        {
            final var old = levelOne.join();
            final var next = levelTwo.join();
            test.assertTrue(old != null && next != null, "Missing pinned Space Wars Fletcher upgrades");
            old.setRotationMirror(RotationMirror.NONE, level);
            next.setRotationMirror(RotationMirror.NONE, level);
            final BlockPos minimum = site.subtract(old.getPrimaryBlockOffset());
            final BlockPos maximum = minimum.offset(old.getSizeX() - 1, old.getSizeY() - 1, old.getSizeZ() - 1);
            final BlockPos upgradeMin = site.subtract(next.getPrimaryBlockOffset());
            final BlockPos upgradeMax = upgradeMin.offset(next.getSizeX() - 1, next.getSizeY() - 1, next.getSizeZ() - 1);
            test.assertTrue(maximum.getZ() + 1 == oldLanding.getZ() && upgradeMax.getZ() + 1 == newLanding.getZ(),
              "Pinned native level two should consume the original exterior landing");
            for (final BlockPos cell : BlockPos.betweenClosed(minimum, maximum))
            {
                final BlockPos relative = cell.subtract(minimum);
                final var state = old.getBlockState(relative);
                if (cell.equals(site) || state.getBlock() == com.ldtteam.structurize.blocks.ModBlocks.blockSubstitution.get()
                  || state.getBlock() == com.ldtteam.structurize.blocks.ModBlocks.blockSolidSubstitution.get()
                  || state.getBlock() == com.ldtteam.structurize.blocks.ModBlocks.blockFluidSubstitution.get()) { continue; }
                level.setBlock(cell, state, Block.UPDATE_CLIENTS);
                final var data = old.getTileEntityData(relative, cell);
                final var tile = level.getBlockEntity(cell);
                if (data != null && tile != null) { tile.loadCustomOnly(data, level.registryAccess()); }
            }
            shop = hut(site, ModBlocks.blockHutFletcher, PACK, FIRST, 1, minimum, maximum);
            final ResourceLocation branch = ResourceLocation.parse("minecolonies:technology");
            final var stringwork = IGlobalResearchTree.getInstance().getResearch(branch, branch.withPath("technology/stringwork"));
            final var gate = colony.getResearchManager().getResearchEffectIdFrom(ModBlocks.blockHutFletcher);
            final var effects = colony.getResearchManager().getResearchEffects();
            stringwork.getEffects().stream().filter(effect -> gate.equals(effect.getId())).forEach(effects::applyEffect);
            test.assertTrue(effects.getEffectStrength(gate) >= 1, "The native Stringwork prerequisite was not staged for this existing shop");
            for (int i = -2; i <= 2; i++)
            {
                level.setBlock(road.east(i).below(), Blocks.DIRT_PATH.defaultBlockState(), Block.UPDATE_CLIENTS);
            }
            final var footprint = type("SiteSelector$Footprint");
            final var box = footprint.getDeclaredConstructor(int.class, int.class, int.class, int.class);
            box.setAccessible(true);
            final Object plot = box.newInstance(minimum.getX(), minimum.getZ(), maximum.getX(), maximum.getZ());
            final Object reserve = box.newInstance(Math.min(minimum.getX(), upgradeMin.getX()), Math.min(minimum.getZ(), upgradeMin.getZ()),
              Math.max(maximum.getX(), upgradeMax.getX()), Math.max(maximum.getZ(), upgradeMax.getZ()));
            final var planType = type("SpatialCommitments$Plan");
            final var create = planType.getDeclaredConstructor(BlockPos.class, ResourceLocation.class, String.class, footprint, footprint,
              List.class, boolean.class, int.class, int.class, BlockPos.class);
            create.setAccessible(true);
            final var nativeId = net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(ModBlocks.blockHutFletcher);
            original = create.newInstance(site, nativeId, PACK, plot, reserve,
              IntStream.rangeClosed(0, 6).mapToObj(oldLanding::south).toList(), true, 0, 0, null);
            final var store = type("SpatialCommitments");
            method(store, "put", int.class, planType).invoke(method(store, "get", ServerLevel.class).invoke(null, level), colony.getID(), original);
            test.assertTrue(original.equals(plan()) && oldHold() == null, "The original saved approach must be continuous and safe");
            level.setBlockAndUpdate(oldLanding, Blocks.DIRT.defaultBlockState());
            level.setBlockAndUpdate(oldLanding.above(), Blocks.DIRT.defaultBlockState());
            for (int i = -1; i <= 1; i++)
            {
                level.setBlockAndUpdate(newLanding.east(i), Blocks.GLASS.defaultBlockState());
                level.setBlockAndUpdate(newLanding.east(i).above(), Blocks.GLASS.defaultBlockState());
            }
        }

        private void reviewAccess() throws ReflectiveOperationException
        {
            final String hold = upgradeHold();
            // Admission also waits for asynchronous native blueprint/profile loading.
            // Preserve the obstruction assertions while allowing a bounded load window.
            test.assertTrue(ticks < 900, "The native upgrade did not pass the real coordinated admission check: " + hold
                + "; worker loaded=" + worker.getEntity().isPresent() + "; orders=" + orders().size()
                + "; site=" + coordinatedStatus());
            if (level.getBlockState(newLanding).is(Blocks.GLASS))
            {
                test.assertTrue(hold != null, "Both obstructed approaches passed the upgrade footprint guard");
                if (!hold.contains("no verified alternate approach")) { return; }
                test.assertTrue(oldHold() != null && !request() && orders().isEmpty(),
                  "The planner admitted an upgrade while both the obsolete and replacement approaches were blocked");
                for (int i = -1; i <= 1; i++)
                {
                    level.setBlockAndUpdate(newLanding.east(i), Blocks.AIR.defaultBlockState());
                    level.setBlockAndUpdate(newLanding.east(i).above(), Blocks.AIR.defaultBlockState());
                }
            }
            if (cancelledOrder != 0 && coordinatedStatus().contains("alternate for native upgrade #" + cancelledOrder))
            {
                throw new IllegalStateException("The cancelled native order still holds the displayed replacement approach");
            }
            if (hold != null) { return; }
            if (!checkedChest) { verifyProtectedChest(); }
            if (worker.getEntity().isEmpty() || !request()) { return; }
            test.assertTrue(orders().size() == 1, "Native upgrade admission did not retain one authoritative job");
            order = orders().getFirst();
            test.assertTrue(order.getWorkOrderType() == WorkOrderType.UPGRADE && order.getTargetLevel() == 2
              && SECOND.equals(order.getStructurePath()) && PACK.equals(order.getStructurePack()), "Upgrade targeted the wrong native blueprint");
            alternate = workPlan(order);
            test.assertTrue(alternate != null && !original.equals(alternate) && original.equals(plan()),
              "The obsolete route was not replaced for this native work order alone");
            test.assertTrue(coordinatedStatus().contains("alternate for native upgrade #" + order.getID()),
              "The active native alternate is missing from the site diagnostics");
            if (cancelledOrder == 0)
            {
                cancelledOrder = order.getID();
                colony.getWorkManager().removeWorkOrder(cancelledOrder);
                test.assertTrue(orders().isEmpty() && original.equals(plan()), "Native cancellation did not retain the original standing plan");
                verifyReusedId();
                order = null;
                return;
            }
            test.assertTrue(order.getID() != cancelledOrder, "The fresh native order reused its cancelled in-process ID");
            final var steps = (List<?>) method(alternate.getClass(), "route").invoke(alternate);
            test.assertTrue(newLanding.equals(steps.getFirst()) && !steps.contains(oldLanding), "The replacement still enters the expanded footprint");
            final var store = type("SpatialCommitments");
            final var savedData = (SavedData) method(store, "get", ServerLevel.class).invoke(null, level);
            final var encoded = savedData.save(new CompoundTag(), level.registryAccess());
            final var restored = method(store, "load", CompoundTag.class, HolderLookup.Provider.class).invoke(null, encoded, level.registryAccess());
            final var restoredAccess = method(store, "getWorkPlan", int.class, BlockPos.class, int.class, int.class);
            test.assertTrue(alternate.equals(restoredAccess.invoke(restored, colony.getID(), site, order.getID(), 2))
                && original.equals(restoredAccess.invoke(restored, colony.getID(), site, cancelledOrder, 2)),
              "The saved alternate did not belong exclusively to the accepted native order");
        }

        private void verifyProtectedChest() throws ReflectiveOperationException
        {
            final var dirt = level.getBlockState(oldLanding);
            level.setBlockAndUpdate(oldLanding, Blocks.CHEST.defaultBlockState());
            try
            {
                final var chest = (ChestBlockEntity) level.getBlockEntity(oldLanding);
                chest.setItem(0, new ItemStack(Items.DIAMOND));
                final String hold = upgradeHold();
                test.assertTrue(hold != null && hold.contains("nonnatural block") && !request() && orders().isEmpty()
                    && chest.getItem(0).is(Items.DIAMOND),
                  "An otherwise clear replacement allowed the upgrade to cover the stocked chest on its obsolete apron: " + hold);
                checkedChest = true;
            }
            finally { level.setBlockAndUpdate(oldLanding, dirt); }
        }

        private void verifyReusedId() throws ReflectiveOperationException
        {
            final var manager = colony.getWorkManager();
            // Reproduce native ID reuse before the next colony tick with an actual native add callback.
            final var highWaterMark = manager.getClass().getDeclaredField("topWorkOrderId");
            highWaterMark.setAccessible(true);
            highWaterMark.setInt(manager, cancelledOrder - 1);
            shop.requestUpgrade(owner, BlockPos.ZERO);
            test.assertTrue(orders().size() == 1 && orders().getFirst().getID() == cancelledOrder,
              "The isolated native work queue did not exercise reuse of the cancelled ID");
            final var reused = orders().getFirst();
            test.assertTrue(original.equals(workPlan(reused)) && !coordinatedStatus().contains("alternate for native upgrade #" + cancelledOrder),
              "A new manual order inherited the cancelled automatic order's alternate on native ID reuse");
            manager.removeWorkOrder(reused.getID());
        }

        private void fundNativeBill()
        {
            for (final var needed : List.copyOf(builder.getNeededResources().values()))
            {
                final var required = needed.getItemStack();
                int remaining = needed.getAmount();
                if (required.isEmpty()) { continue; }
                if (required.is(Items.CUT_SANDSTONE)) { suppliedCutSandstone += remaining; }
                while (remaining > 0)
                {
                    final int count = Math.min(remaining, required.getMaxStackSize());
                    var stack = required.copyWithCount(count);
                    for (final var rack : stock) { stack = ItemHandlerHelper.insertItemStacked(rack, stack, false); }
                    test.assertTrue(stack.isEmpty(), "The fixture could not store the exact native construction bill");
                    remaining -= count;
                }
            }
            funded = true;
        }

        private static int cutSandstone(final IItemHandler inventory)
        {
            int count = 0;
            for (int slot = 0; slot < inventory.getSlots(); slot++)
            {
                final var stack = inventory.getStackInSlot(slot);
                if (stack.is(Items.CUT_SANDSTONE)) { count += stack.getCount(); }
            }
            return count;
        }

        private boolean request() throws ReflectiveOperationException
        {
            final var growth = type("GrowthDirector");
            final var field = growth.getDeclaredField("upgrades");
            field.setAccessible(true);
            final Object upgrades = field.get(method(growth, "active").invoke(null));
            final var actionType = type("StrategicAction");
            final var id = net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(ModBlocks.blockHutFletcher);
            final var action = method(actionType, "upgrade", BlockPos.class, ResourceLocation.class, int.class).invoke(null, site, id, 2);
            return (boolean) method(upgrades.getClass(), "request", IColony.class, ServerLevel.class, IBuilding.class, boolean.class, actionType)
              .invoke(upgrades, colony, level, shop, false, action);
        }

        private List<WorkOrderBuilding> orders()
        {
            return colony.getWorkManager().getWorkOrdersOfType(WorkOrderBuilding.class).stream().filter(candidate -> site.equals(candidate.getLocation())).toList();
        }

        private Object plan() throws ReflectiveOperationException
        {
            return method(type("SpatialCommitments"), "plan", IColony.class, BlockPos.class).invoke(null, colony, site);
        }

        private Object workPlan(final WorkOrderBuilding nativeOrder) throws ReflectiveOperationException
        {
            return method(type("SpatialCommitments"), "workPlan", IColony.class, IBuilderWorkOrder.class).invoke(null, colony, nativeOrder);
        }

        private Object oldHold() throws ReflectiveOperationException
        {
            return method(type("CoordinatedSites"), "workHold", IColony.class, IBuilding.class).invoke(null, colony, shop);
        }

        private String upgradeHold() throws ReflectiveOperationException
        {
            return (String) method(type("UpgradeFootprints"), "upgradeHold", IColony.class, IBuilding.class).invoke(null, colony, shop);
        }

        private String coordinatedStatus() throws ReflectiveOperationException
        {
            return String.valueOf(method(type("CoordinatedSites"), "status", IColony.class).invoke(null, colony));
        }

        private void set(final String key, final String value)
        {
            test.assertTrue(ColonySettings.set(colony, ColonySettings.key(key), value, "GameTest", false) == null, "Could not set fixture key " + key);
        }
    }

    private static Class<?> type(final String name) throws ClassNotFoundException { return Class.forName(MOD + name); }

    private static Method method(final Class<?> owner, final String name, final Class<?>... parameters) throws ReflectiveOperationException
    {
        final var selected = owner.getDeclaredMethod(name, parameters);
        selected.setAccessible(true);
        return selected;
    }
}
