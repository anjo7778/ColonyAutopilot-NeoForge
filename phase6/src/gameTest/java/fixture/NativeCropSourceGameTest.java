// GPL-3.0. Controlled native source/harvest proof, not an autonomous cultivation or greenhouse test.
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
import com.minecolonies.core.blocks.MinecoloniesCropBlock;
import com.minecolonies.core.colony.buildingextensions.FarmField;
import com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingFarmer;
import com.minecolonies.core.colony.jobs.JobFarmer;
import com.minecolonies.core.items.ItemCrop;
import com.mojang.authlib.GameProfile;
import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.items.IItemHandler;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

@GameTestHolder("colonyautopilot_native_crop")
@PrefixGameTestTemplate(false)
public final class NativeCropSourceGameTest
{
    @GameTest(template="colony", batch="native_crop_paid_harvest", timeoutTicks=400)
    public static void nativeCropSourceAgreesWithPaidNativePlantingAndHarvest(final GameTestHelper test)
    {
        run(test, "paid native harvest", scene -> {
            final var crop = nativeCrop(scene.seed());
            final var inventory = scene.worker().getInventory();
            test.assertTrue(inventory.insertItem(1, new ItemStack(scene.seed()), false).isEmpty(),
                "The original Farmer needs exactly one real selected planting seed");
            prepareSoil(scene, crop);
            final Object originalJob = scene.worker().getJob();
            final var entity = scene.worker().getEntity().orElseThrow();
            final var originalEntity = entity.getUUID();
            // This controlled subsystem fixture stages arrival, then calls the real native actions.
            // No pathfinding or autonomous growth claim is made by this test.
            entity.setPos(scene.cropPos().getX() + .5, scene.cropPos().getY(), scene.cropPos().getZ() - .5);
            final var job = (JobFarmer) originalJob;
            job.createAI();
            final var ai = job.getWorkerAI();
            final var plant = ai.getClass().getDeclaredMethod("plantCrop", ItemStack.class, BlockPos.class);
            plant.setAccessible(true);
            test.assertTrue(count(inventory, new ItemStack(scene.seed())) == 1, "Planting input must be physically held");
            plant.invoke(ai, new ItemStack(scene.seed()), scene.cropPos().below());
            test.assertTrue(scene.level().getBlockState(scene.cropPos()).is(crop)
                && !crop.isMaxAge(scene.level().getBlockState(scene.cropPos()))
                && count(inventory, new ItemStack(scene.seed())) == 0,
                "Native Farmer planting must consume exactly the one original seed and place its own immature crop");
            denied(test, scene, new ItemStack(scene.seed()), "a planted but immature native crop");

            // Maturity is an explicit fixture input. The observer must neither grow nor harvest it.
            scene.level().setBlockAndUpdate(scene.cropPos(), mature(crop));
            final var ready = inspectUnchanged(test, scene, new ItemStack(scene.seed()));
            test.assertTrue("AVAILABLE".equals(ready.state()) && ready.supplier() == scene.farm(),
                "A mature native MinecoloniesCropBlock with its selected seed, real Farmer and hoe was not recognized: " + ready);
            test.assertTrue(count(inventory, new ItemStack(scene.seed())) == 0,
                "Inspecting a source must not create harvest or refund the planting seed");

            final int before = scene.colony().getStatisticsManager().getStatTotal("crops_harvested");
            final var harvest = ai.getClass().getDeclaredMethod("harvestIfAble", BlockPos.class);
            harvest.setAccessible(true);
            for (int repeat = 0; repeat < 40 && !scene.level().isEmptyBlock(scene.cropPos()); repeat++)
            {
                harvest.invoke(ai, scene.cropPos().below());
            }
            final int held = count(inventory, new ItemStack(scene.seed()));
            final int dropped = scene.level().getEntitiesOfClass(ItemEntity.class, new AABB(scene.cropPos()).inflate(3))
                .stream().mapToInt(item -> ItemStack.isSameItemSameComponents(item.getItem(), new ItemStack(scene.seed()))
                    ? item.getItem().getCount() : 0).sum();
            test.assertTrue(scene.level().isEmptyBlock(scene.cropPos()) && held + dropped > 0
                && scene.colony().getStatisticsManager().getStatTotal("crops_harvested") == before + 1,
                "The same native Farmer must harvest exactly one cell into real native output; held=" + held + ", dropped=" + dropped);
            test.assertTrue(scene.worker().getJob() == originalJob
                && scene.worker().getEntity().orElseThrow().getUUID().equals(originalEntity)
                && scene.field().getBuildingId().equals(scene.farm().getID())
                && ItemStack.isSameItemSameComponents(scene.field().getSeed(), new ItemStack(scene.seed())),
                "Source observation and native harvest must preserve the original profession, entity, selected seed and field owner");
            denied(test, scene, new ItemStack(scene.seed()), "the harvested empty cell");
            LogUtils.getLogger().info("[NATIVE CROP] PASS paid native harvest crop={} biome={} seedConsumed=1 nativeHarvests=1 held={} dropped={} originalWorker={}",
                BuiltInRegistries.ITEM.getKey(scene.seed()), scene.level().getBiome(scene.cropPos()).unwrapKey(), held, dropped, originalEntity);
        });
    }

    @GameTest(template="colony", batch="native_crop_seed_climate", timeoutTicks=400)
    public static void exactSelectedSeedMaturityLootComponentsSoilAndClimateRemainRequired(final GameTestHelper test)
    {
        run(test, "seed, maturity, loot and climate gates", scene -> {
            final var crop = nativeCrop(scene.seed());
            prepareSoil(scene, crop);
            scene.level().setBlockAndUpdate(scene.cropPos(), crop.defaultBlockState());
            denied(test, scene, new ItemStack(scene.seed()), "immature native crop");
            scene.level().setBlockAndUpdate(scene.cropPos(), mature(crop));
            final var named = new ItemStack(scene.seed());
            named.set(DataComponents.CUSTOM_NAME, Component.literal("A different requested component"));
            denied(test, scene, named, "an output with components absent from the native loot");
            denied(test, scene, new ItemStack(Items.DIAMOND), "an output absent from this native crop's loot");

            scene.field().setSeed(new ItemStack(Items.WHEAT_SEEDS));
            denied(test, scene, new ItemStack(scene.seed()), "a different manually selected seed");
            scene.field().setSeed(new ItemStack(scene.seed()));
            scene.level().setBlock(scene.cropPos().below(), Blocks.STONE.defaultBlockState(), 2);
            scene.level().setBlock(scene.cropPos(), mature(crop), 2);
            test.assertTrue(!scene.level().getBlockState(scene.cropPos()).canSurvive(scene.level(), scene.cropPos()),
                "The invalid-soil control must really violate the native crop's survival rule");
            denied(test, scene, new ItemStack(scene.seed()), "a crop that cannot survive its current soil");

            final ItemCrop incompatible = nativeSeeds().stream()
                .filter(seed -> !seed.canBePlantedIn(scene.level().getBiome(scene.field().getPosition())))
                .findFirst().orElseThrow(() -> new IllegalStateException("The pinned native registry needs an actual climate-restricted negative crop"));
            final var incompatibleCrop = nativeCrop(incompatible);
            scene.field().setSeed(new ItemStack(incompatible));
            prepareSoil(scene, incompatibleCrop);
            scene.level().setBlock(scene.cropPos(), mature(incompatibleCrop), 2);
            denied(test, scene, new ItemStack(incompatible), "the selected native seed's incompatible current biome");
            LogUtils.getLogger().info("[NATIVE CROP] PASS selected-seed/maturity/exact-loot/components/soil gates; climate-denied crop={} biome={} nativeAllows=false",
                BuiltInRegistries.ITEM.getKey(incompatible), scene.level().getBiome(scene.field().getPosition()).unwrapKey());
        });
    }

    @GameTest(template="colony", batch="native_crop_worker_owner", timeoutTicks=400)
    public static void nativeWorkerEquipmentOwnershipAndProtectedFieldRemainRequired(final GameTestHelper test)
    {
        run(test, "worker, tool, ownership and protection gates", scene -> {
            final var crop = nativeCrop(scene.seed());
            prepareSoil(scene, crop);
            scene.level().setBlockAndUpdate(scene.cropPos(), mature(crop));
            scene.worker().setPaused(true);
            denied(test, scene, new ItemStack(scene.seed()), "a paused native Farmer");
            scene.worker().setPaused(false);
            final var hoe = scene.worker().getInventory().extractItem(0, 1, false);
            test.assertTrue(hoe.is(Items.WOODEN_HOE), "The equipment control must remove the original real hoe");
            denied(test, scene, new ItemStack(scene.seed()), "a Farmer without the compatible native hoe");
            test.assertTrue(scene.worker().getInventory().insertItem(0, hoe, false).isEmpty(), "The same real hoe must be restored");

            protect(scene, true);
            denied(test, scene, new ItemStack(scene.seed()), "a player-protected native field footprint");
            protect(scene, false);
            final var fields = scene.farm().getModule(BuildingFarmer.FarmerFieldsModule.class);
            fields.freeExtension(scene.field());
            test.assertTrue(!scene.field().isTaken(), "The native field must actually be released");
            denied(test, scene, new ItemStack(scene.seed()), "a released native field");
            test.assertTrue(fields.assignExtension(scene.field()), "The same native field must be assignable again");
            final var workers = scene.farm().getModule(WorkerBuildingModule.class);
            test.assertTrue(workers.removeCitizen(scene.worker()), "The worker control must remove the actual native assignment");
            denied(test, scene, new ItemStack(scene.seed()), "a hut without its native Farmer");
            LogUtils.getLogger().info("[NATIVE CROP] PASS paused worker/missing hoe/protected footprint/released field/no native Farmer controls");
        });
    }

    @GameTest(template="colony", batch="native_crop_vanilla", timeoutTicks=400)
    public static void existingVanillaCropSeedLootRecognitionRemainsIntact(final GameTestHelper test)
    {
        run(test, "existing vanilla crop path", scene -> {
            scene.field().setSeed(new ItemStack(Items.WHEAT_SEEDS));
            scene.level().setBlockAndUpdate(scene.cropPos().below(), Blocks.FARMLAND.defaultBlockState());
            final var wheat = (CropBlock) Blocks.WHEAT;
            scene.level().setBlockAndUpdate(scene.cropPos(), wheat.getStateForAge(wheat.getMaxAge()));
            final var wheatResult = inspectUnchanged(test, scene, new ItemStack(Items.WHEAT));
            LogUtils.getLogger().info("[NATIVE CROP] VANILLA state={} soil={} selected={} canSeeSky={} brightness={} alive={} source={}",
                scene.level().getBlockState(scene.cropPos()), scene.level().getBlockState(scene.cropPos().below()), scene.field().getSeed(),
                scene.level().canSeeSky(scene.cropPos()), scene.level().getRawBrightness(scene.cropPos(), 0),
                scene.worker().getEntity().orElseThrow().isAlive(), wheatResult);
            // The pinned native analyzer chooses the unconditional seed alternative,
            // omitting the conditional mature-grain branch. Retain that conservative
            // catalog boundary; this native-crop patch does not invent grain support.
            final var nativeDrops = com.minecolonies.core.colony.crafting.LootTableAnalyzer.toDrops(
                scene.level().getServer().reloadableRegistries().get(), wheat.getLootTable());
            LogUtils.getLogger().info("[NATIVE CROP] VANILLA native analyzed drops={}",
                nativeDrops.stream().map(drop -> drop.getItemStacks() + "/probability=" + drop.getProbability()).toList());
            test.assertTrue("AVAILABLE".equals(inspectUnchanged(test, scene, new ItemStack(Items.WHEAT_SEEDS)).state()),
                "Existing native-analyzed vanilla wheat seed loot must remain available");
            denied(test, scene, new ItemStack(Items.BREAD), "a processed meal absent from the standing crop's native loot");
            scene.level().setBlockAndUpdate(scene.cropPos(), wheat.getStateForAge(0));
            denied(test, scene, new ItemStack(Items.WHEAT_SEEDS), "an immature vanilla field");
            LogUtils.getLogger().info("[NATIVE CROP] PASS existing vanilla wheat-seed source; no invented bread or immature harvest; grain catalog result={}", wheatResult.state());
        });
    }

    private static void run(final GameTestHelper test, final String name, final Check check)
    {
        if (StructurePacks.getStructurePack("Caledonia") == null)
        {
            test.runAfterDelay(5, () -> run(test, name, check));
            return;
        }
        final var level = test.getLevel();
        // Keep this compact native scene inside the template's entity-ticking
        // footprint. Block-loaded neighbors alone cannot spawn native citizens.
        final var center = test.absolutePos(new BlockPos(3, 2, 3));
        final var spawn = center.south();
        if (!com.minecolonies.api.util.WorldUtil.isEntityBlockLoaded(level, spawn))
        {
            test.runAfterDelay(2, () -> run(test, name, check));
            return;
        }
        final var owner = FakePlayerFactory.get(level, new GameProfile(UUID.randomUUID(), "NativeCropFixture"));
        owner.setPos(center.getX() + .5, center.getY(), center.getZ() + .5);
        final var colony = IColonyManager.getInstance().createColony(level, center, owner, "Native crop source control", "Caledonia");
        test.assertTrue(colony != null, "A disposable native colony is required");
        try
        {
            test.assertTrue(ColonySettings.set(colony, ColonySettings.key("zones.enabled"), "true", "GameTest", false) == null,
                "Native field protection must be enabled");
            hut(test, colony, ModBlocks.blockHutTownHall, center, "fundamentals/townhall");
            final var farm = (BuildingFarmer) hut(test, colony, ModBlocks.blockHutFarmer, center.east(4), "agriculture/horticulture/farmer");
            final var worker = colony.getCitizenManager().createAndRegisterCivilianData();
            level.setBlockAndUpdate(spawn.below(), Blocks.STONE.defaultBlockState());
            level.setBlockAndUpdate(spawn, Blocks.AIR.defaultBlockState());
            level.setBlockAndUpdate(spawn.above(), Blocks.AIR.defaultBlockState());
            colony.getCitizenManager().spawnOrCreateCivilian(worker, level, List.of(spawn), true);
            worker.setSaturation(20);
            final var workers = farm.getModule(WorkerBuildingModule.class);
            workers.setHiringMode(HiringMode.AUTO);
            final boolean entityPresent = worker.getEntity().isPresent();
            final boolean assigned = entityPresent && workers.assignCitizen(worker);
            LogUtils.getLogger().info("[NATIVE CROP] SPAWN control={} present={} assigned={} job={} nativeEntityBlockLoaded={} spawnPoint={}",
                name, entityPresent, assigned, worker.getJob(), com.minecolonies.api.util.WorldUtil.isEntityBlockLoaded(level, spawn),
                com.minecolonies.api.util.EntityUtils.getSpawnPoint(level, spawn));
            test.assertTrue(entityPresent && assigned && worker.getJob() instanceof JobFarmer,
                "A real living native Farmer assignment is required; present=" + entityPresent + ", assigned=" + assigned + ", job=" + worker.getJob());
            test.assertTrue(worker.getInventory().insertItem(0, new ItemStack(Items.WOODEN_HOE), false).isEmpty(),
                "The native Farmer must receive its explicit real compatible hoe");
            final var field = NativeFarmTeamGameTests.field(test, colony, farm.getID().south(4));
            final ItemCrop seed = nativeSeeds().stream().filter(item -> item.canBePlantedIn(level.getBiome(field.getPosition())))
                .findFirst().orElseThrow(() -> new IllegalStateException("No installed native crop accepts the unchanged test biome"));
            field.setSeed(new ItemStack(seed));
            final var fields = farm.getModule(BuildingFarmer.FarmerFieldsModule.class);
            fields.setAssignManually(true);
            test.assertTrue(fields.assignExtension(field) && farm.getID().equals(field.getBuildingId()),
                "The real manually selected native field must belong to this Farmer's Hut");
            final var scene = new Scene(level, colony, farm, worker, field, field.getPosition().east(), seed);
            LogUtils.getLogger().info("[NATIVE CROP] START {} selected={} biome={} ownedField={} worker={}", name,
                BuiltInRegistries.ITEM.getKey(seed), level.getBiome(field.getPosition()).unwrapKey(), field.getBuildingId(), worker.getId());
            check.check(scene);
            test.succeed();
        }
        catch (final Exception failure)
        {
            throw new IllegalStateException("Native crop control " + name + ": " + failure.getMessage(), failure);
        }
        finally
        {
            IColonyManager.getInstance().deleteColonyByWorld(colony.getID(), false, level);
            owner.discard();
        }
    }

    private static IBuilding hut(final GameTestHelper test, final IColony colony, final Block block, final BlockPos pos, final String path)
    {
        final var level = test.getLevel();
        level.setBlockAndUpdate(pos.below(), Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(pos, block.defaultBlockState());
        final var tile = (AbstractTileEntityColonyBuilding) level.getBlockEntity(pos);
        tile.setStructurePack(StructurePacks.getStructurePack("Caledonia"));
        tile.setBlueprintPath(path + "1.blueprint");
        tile.setSchematicCorners(pos.offset(-2, -1, -2), pos.offset(2, 3, 2));
        final var building = colony.getServerBuildingManager().addNewBuilding(tile, level);
        test.assertTrue(building != null, "The native hut must register: " + path);
        building.setBuildingLevel(1);
        building.onUpgradeComplete(null, 1);
        return building;
    }

    private static List<ItemCrop> nativeSeeds()
    {
        return BuiltInRegistries.ITEM.stream().filter(ItemCrop.class::isInstance).map(ItemCrop.class::cast)
            .filter(item -> BuiltInRegistries.ITEM.getKey(item).getNamespace().equals("minecolonies")
                && item.getBlock() instanceof MinecoloniesCropBlock)
            .sorted(Comparator.comparing(item -> BuiltInRegistries.ITEM.getKey(item).toString())).toList();
    }

    private static MinecoloniesCropBlock nativeCrop(final ItemCrop seed) { return (MinecoloniesCropBlock) seed.getBlock(); }

    private static BlockState mature(final MinecoloniesCropBlock crop)
    {
        return crop.defaultBlockState().setValue(MinecoloniesCropBlock.AGE,
            MinecoloniesCropBlock.AGE.getPossibleValues().stream().max(Integer::compareTo).orElseThrow());
    }

    private static void prepareSoil(final Scene scene, final MinecoloniesCropBlock crop)
    {
        scene.level().setBlockAndUpdate(scene.cropPos().below(2), Blocks.DIRT.defaultBlockState());
        scene.level().setBlockAndUpdate(scene.cropPos().below(), crop.getPreferredFarmland().defaultBlockState());
        scene.level().setBlockAndUpdate(scene.cropPos(), Blocks.AIR.defaultBlockState());
        scene.level().setBlockAndUpdate(scene.cropPos().above(), Blocks.AIR.defaultBlockState());
    }

    private static Result inspectUnchanged(final GameTestHelper test, final Scene scene, final ItemStack wanted) throws Exception
    {
        final var before = snapshot(scene);
        final var type = Class.forName("com.backwards.colonyautopilot.GatheringSources");
        final var constructor = type.getDeclaredConstructor(IColony.class);
        constructor.setAccessible(true);
        final var inspect = type.getDeclaredMethod("inspect", ItemStack.class);
        inspect.setAccessible(true);
        final Object result = inspect.invoke(constructor.newInstance(scene.colony()), wanted);
        final var state = result.getClass().getDeclaredMethod("state"); state.setAccessible(true);
        final var reason = result.getClass().getDeclaredMethod("reason"); reason.setAccessible(true);
        final var supplier = result.getClass().getDeclaredMethod("supplier"); supplier.setAccessible(true);
        test.assertTrue(before.equals(snapshot(scene)),
            "A passive source lookup must preserve native field/seed/owner, biome, crop, inventory, worker and harvest statistics");
        return new Result(state.invoke(result).toString(), reason.invoke(result).toString(), supplier.invoke(result));
    }

    private static void denied(final GameTestHelper test, final Scene scene, final ItemStack wanted, final String control) throws Exception
    {
        final var result = inspectUnchanged(test, scene, wanted);
        test.assertTrue(!"AVAILABLE".equals(result.state()), "Source must not be available for " + control + ": " + result);
        LogUtils.getLogger().info("[NATIVE CROP] DENIED {} -> {} ({})", control, result.state(), result.reason());
    }

    private static Snapshot snapshot(final Scene scene)
    {
        final var items = new ArrayList<String>();
        for (int slot = 0; slot < scene.worker().getInventory().getSlots(); slot++)
        {
            items.add(scene.worker().getInventory().getStackInSlot(slot).saveOptional(scene.level().registryAccess()).toString());
        }
        return new Snapshot(scene.field().serializeNBT(scene.level().registryAccess()).toString(), List.copyOf(items),
            scene.level().getBlockState(scene.cropPos()), scene.level().getBlockState(scene.cropPos().below()),
            scene.level().getBiome(scene.field().getPosition()), scene.level().getBiome(scene.cropPos()),
            scene.worker().getJob(), scene.worker().isPaused(), scene.worker().getWorkBuilding(),
            scene.worker().getEntity().orElseThrow().position(), scene.colony().getStatisticsManager().getStatTotal("crops_harvested"));
    }

    private static int count(final IItemHandler inventory, final ItemStack wanted)
    {
        int result = 0;
        for (int slot = 0; slot < inventory.getSlots(); slot++)
        {
            final var stack = inventory.getStackInSlot(slot);
            if (ItemStack.isSameItemSameComponents(stack, wanted)) { result += stack.getCount(); }
        }
        return result;
    }

    private static void protect(final Scene scene, final boolean enabled) throws Exception
    {
        final Object zones = method("ProtectedZones", "get", ServerLevel.class).invoke(null, scene.level());
        final var pos = scene.field().getPosition();
        if (enabled)
        {
            final var type = Class.forName("com.backwards.colonyautopilot.SiteSelector$Footprint");
            final var constructor = type.getDeclaredConstructor(int.class, int.class, int.class, int.class);
            constructor.setAccessible(true);
            method("ProtectedZones", "add", int.class, type).invoke(zones, scene.colony().getID(),
                constructor.newInstance(pos.getX(), pos.getZ(), pos.getX(), pos.getZ()));
        }
        else { method("ProtectedZones", "removeAt", int.class, int.class, int.class).invoke(zones, scene.colony().getID(), pos.getX(), pos.getZ()); }
    }

    private static Method method(final String type, final String name, final Class<?>... args) throws Exception
    {
        final var method = Class.forName("com.backwards.colonyautopilot." + type).getDeclaredMethod(name, args);
        method.setAccessible(true);
        return method;
    }

    @FunctionalInterface private interface Check { void check(Scene scene) throws Exception; }
    private record Result(String state, String reason, Object supplier) {}
    private record Scene(ServerLevel level, IColony colony, BuildingFarmer farm, ICitizenData worker, FarmField field,
        BlockPos cropPos, ItemCrop seed) {}
    private record Snapshot(String field, List<String> inventory, BlockState crop, BlockState soil, Object markerBiome,
        Object cropBiome, Object job, boolean paused, Object workBuilding, Object position, int harvested) {}
}
