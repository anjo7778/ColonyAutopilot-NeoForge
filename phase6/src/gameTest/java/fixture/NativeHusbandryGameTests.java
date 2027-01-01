// GPL-3.0. Only included in the headless GameTest environment.
package fixture;

import com.backwards.colonyautopilot.ColonySettings;
import com.backwards.colonyautopilot.NativeHusbandryTeams;
import com.backwards.colonyautopilot.ProtectedZones;
import com.ldtteam.structurize.storage.StructurePacks;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.tileentities.AbstractTileEntityColonyBuilding;
import com.minecolonies.api.util.InventoryUtils;
import com.minecolonies.core.colony.Colony;
import com.minecolonies.core.colony.buildings.modules.AnimalHerdingModule;
import com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule;
import com.minecolonies.core.colony.buildings.AbstractBuilding;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingCowboy;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingShepherd;
import com.minecolonies.core.colony.jobs.AbstractJob;
import com.minecolonies.core.colony.jobs.JobCowboy;
import com.minecolonies.core.colony.jobs.JobShepherd;
import com.minecolonies.core.entity.ai.workers.production.herders.AbstractEntityAIHerder;
import com.minecolonies.core.entity.ai.workers.production.herders.EntityAIWorkShepherd;
import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.animal.Cow;
import net.minecraft.world.entity.animal.Sheep;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@GameTestHolder("colonyautopilot_gametest")
@PrefixGameTestTemplate(false)
public final class NativeHusbandryGameTests
{
    private static final String PACK = "Minecolonies Original";
    private record Worker(AbstractBuilding hut, ICitizenData citizen, AbstractEntityAIHerder<?, ?> ai) {}

    @GameTest(template = "colony", batch = "colony_native_husbandry", timeoutTicks = 400)
    public static void nativeCowhandsBreedAndFeedOnlyOwnedCattle(final GameTestHelper test)
    {
        if (StructurePacks.getStructurePack(PACK) == null)
        {
            test.runAfterDelay(10, () -> nativeCowhandsBreedAndFeedOnlyOwnedCattle(test));
            return;
        }
        final ServerLevel level = test.getLevel();
        final BlockPos center = test.absolutePos(new BlockPos(3, 3, 3));
        final var manager = IColonyManager.getInstance();
        final var owner = FakePlayerFactory.get(level,
          new GameProfile(UUID.fromString("00fd2ca9-3c9a-4cd9-a371-5fe80fd85567"), "HerdingFixture"));
        owner.setPos(center.getX() + 0.5, center.getY(), center.getZ() + 0.5);
        final IColony colony = manager.createColony(level, center, owner, "Native Herding Test", PACK);
        test.assertTrue(colony != null, "Could not register a disposable colony");
        final List<Cow> animals = new ArrayList<>();
        try
        {
            setting(test, colony, "cooperation.enabled", "true");
            setting(test, colony, "cooperation.husbandry", "true");
            setting(test, colony, "cooperation.serverTickLimitMs", "200");
            setting(test, colony, "growth.enabled", "false");
            setting(test, colony, "autoupgrade.enabled", "false");
            final BlockPos seam = center.south(11);
            final Worker west = worker(test, colony, seam.offset(-5, 0, -4), center.north(),
              seam.offset(-8, -1, -6), seam.offset(2, 4, 6));
            final Worker east = worker(test, colony, seam.offset(5, 0, -4), center.north(2),
              seam.offset(-2, -1, -6), seam.offset(8, 4, 6));
            final Cow westFirst = cow(test, colony, animals, seam.offset(-2, 0, 2));
            final Cow westSecond = cow(test, colony, animals, seam.offset(-1, 0, 1));
            final Cow eastFirst = cow(test, colony, animals, seam.offset(2, 0, 2));
            final Cow eastSecond = cow(test, colony, animals, seam.offset(1, 0, 1));
            final Cow centerCow = cow(test, colony, animals, seam);
            centerCow.setPos(seam.getX() + 0.5, seam.getY(), seam.getZ() + 5.8);
            review(colony);
            test.assertTrue(NativeHusbandryTeams.managed(west.ai()) && NativeHusbandryTeams.managed(east.ai()), "Native pens were not managed");
            final var westCattle = west.ai().searchForAnimals(Cow.class::isInstance);
            final var eastCattle = east.ai().searchForAnimals(Cow.class::isInstance);
            test.assertTrue(westCattle.size() == 2 && westCattle.containsAll(List.of(westFirst, westSecond))
                  && eastCattle.size() == 2 && eastCattle.containsAll(List.of(eastFirst, eastSecond)),
              "Native search duplicated a shared cow or offered a straddling cow");

            breed(test, west, westFirst);
            test.assertTrue(westFirst.isInLove() && westSecond.isInLove() && !eastFirst.isInLove() && !eastSecond.isInLove()
                  && !centerCow.isInLove() && wheat(west) == 6 && wheat(east) == 8,
              "West worker should put its parents in love and consume exactly two wheat");
            breed(test, east, eastFirst);
            test.assertTrue(eastFirst.isInLove() && eastSecond.isInLove() && !centerCow.isInLove() && wheat(east) == 6,
              "East worker should put only its independently owned parents in love and pay");

            @SuppressWarnings("unchecked")
            final List<Cow> cached = (List<Cow>) field(west.ai(), "animalsToBreed");
            final Cow moved = cow(test, colony, animals, seam.offset(3, 0, 1));
            cached.add(moved);
            final var queuedBreed = AbstractEntityAIHerder.class.getDeclaredMethod("breedTwoAnimals");
            queuedBreed.setAccessible(true);
            queuedBreed.invoke(west.ai());
            test.assertTrue(!moved.isInLove() && cached.isEmpty() && wheat(west) == 6,
              "The old worker fed a cached parent after it moved across the boundary");

            final Cow fed = cow(test, colony, animals, seam.offset(-3, 0, 0));
            fed.setAge(-24_000);
            final var nativeFeed = AbstractEntityAIHerder.class.getDeclaredMethod("feedAnimal");
            nativeFeed.setAccessible(true);
            prepareNativeFeeding(west, fed, level.getGameTime());
            nativeFeed.invoke(west.ai());
            test.assertTrue(wheat(west) == 5 && !NativeHusbandryTeams.feedReady(fed), "Native feeding did not pay or start the shared cooldown");
            final BlockPos eastFood = seam.offset(3, 0, 0);
            fed.setPos(eastFood.getX() + 0.5, eastFood.getY(), eastFood.getZ() + 0.5);
            placeWorker(east, fed);
            prepareNativeFeeding(east, fed, level.getGameTime());
            nativeFeed.invoke(east.ai());
            test.assertTrue(wheat(east) == 6 && NativeHusbandryTeams.owns(east.ai(), fed),
              "Handoff allowed repeat feeding or did not move ordinary ownership");

            setting(test, colony, "cooperation.husbandry", "false");
            test.assertTrue(!NativeHusbandryTeams.managed(west.ai())
                  && west.ai().searchForAnimals(Cow.class::isInstance).contains(centerCow),
              "Turning cooperation off did not restore the native animal search");
            test.succeed();
        }
        catch (final ReflectiveOperationException failure)
        {
            throw new IllegalStateException("Could not invoke the original native herder actions", failure);
        }
        finally
        {
            animals.forEach(Cow::discard);
            manager.deleteColonyByWorld(colony.getID(), false, level);
        }
    }

    @GameTest(template = "colony", batch = "colony_native_shepherds", timeoutTicks = 400)
    public static void nativeShepherdsShearOnlyTheirUnprotectedSheep(final GameTestHelper test)
    {
        if (StructurePacks.getStructurePack(PACK) == null)
        {
            test.runAfterDelay(10, () -> nativeShepherdsShearOnlyTheirUnprotectedSheep(test));
            return;
        }
        final var level = test.getLevel();
        final var center = test.absolutePos(new BlockPos(3, 3, 3));
        final var manager = IColonyManager.getInstance();
        final var owner = FakePlayerFactory.get(level,
          new GameProfile(UUID.fromString("f2ce6f74-e582-42a0-813a-22505f108cc4"), "ShepherdFixture"));
        owner.setPos(center.getX() + 0.5, center.getY(), center.getZ() + 0.5);
        final var colony = manager.createColony(level, center, owner, "Native Shepherd Test", PACK);
        test.assertTrue(colony != null, "Could not register a disposable Shepherd colony");
        final List<Sheep> animals = new ArrayList<>();
        try
        {
            setting(test, colony, "cooperation.enabled", "true");
            setting(test, colony, "cooperation.husbandry", "true");
            setting(test, colony, "zones.enabled", "true");
            final var seam = center.south(7);
            final var west = shepherd(test, colony, seam.offset(-4, 0, -3), center.north(),
              seam.offset(-7, -1, -5), seam.offset(2, 4, 5));
            final var east = shepherd(test, colony, seam.offset(4, 0, -3), center.north(2),
              seam.offset(-2, -1, -5), seam.offset(7, 4, 5));
            final var blue = animal(test, colony, animals, seam.west(), EntityType.SHEEP);
            blue.setColor(DyeColor.BLUE);
            final var orange = animal(test, colony, animals, seam.east(), EntityType.SHEEP);
            orange.setColor(DyeColor.ORANGE);
            final var protectedPos = seam.north(2);
            final var protectedSheep = animal(test, colony, animals, protectedPos, EntityType.SHEEP);
            protect(test, colony, protectedPos);
            review(colony);

            final var select = EntityAIWorkShepherd.class.getDeclaredMethod("findShearableSheep");
            select.setAccessible(true);
            final var shear = EntityAIWorkShepherd.class.getDeclaredMethod("shearSheep");
            shear.setAccessible(true);
            test.assertTrue(select.invoke(west.ai()) == blue && select.invoke(east.ai()) == orange,
              "The Shepherds did not select separate sheep or included a protected sheep");
            placeWorker(west, blue);
            shear.invoke(west.ai());
            test.assertTrue(blue.isSheared() && !orange.isSheared() && !protectedSheep.isSheared()
                  && InventoryUtils.getItemCountInItemHandler(west.citizen().getInventory(), Items.BLUE_WOOL) > 0
                  && west.citizen().getInventory().getStackInSlot(0).getDamageValue() == 1,
              "The west native Shepherd should collect blue wool with one unit of shears durability");
            placeWorker(east, orange);
            shear.invoke(east.ai());
            test.assertTrue(orange.isSheared() && !protectedSheep.isSheared()
                  && InventoryUtils.getItemCountInItemHandler(east.citizen().getInventory(), Items.ORANGE_WOOL) > 0
                  && east.citizen().getInventory().getStackInSlot(0).getDamageValue() == 1,
              "The east native Shepherd should collect orange wool with one unit of shears durability");
            test.assertTrue(select.invoke(west.ai()) == null && select.invoke(east.ai()) == null,
              "A sheared or protected sheep remained eligible for managed shearing");
            setting(test, colony, "cooperation.husbandry", "false");
            test.assertTrue(select.invoke(west.ai()) == protectedSheep,
              "Disabling cooperation did not restore native sheep selection");
            test.succeed();
        }
        catch (final ReflectiveOperationException failure)
        {
            throw new IllegalStateException("Could not run native Shepherd actions", failure);
        }
        finally
        {
            animals.forEach(Sheep::discard);
            manager.deleteColonyByWorld(colony.getID(), false, level);
        }
    }

    private static void protect(final GameTestHelper test, final IColony colony, final BlockPos pos) throws ReflectiveOperationException
    {
        final var get = ProtectedZones.class.getDeclaredMethod("get", ServerLevel.class);
        get.setAccessible(true);
        final var footprint = Class.forName("com.backwards.colonyautopilot.SiteSelector$Footprint");
        final var box = footprint.getDeclaredConstructor(int.class, int.class, int.class, int.class);
        box.setAccessible(true);
        final var add = ProtectedZones.class.getDeclaredMethod("add", int.class, footprint);
        add.setAccessible(true);
        test.assertTrue(Boolean.TRUE.equals(add.invoke(get.invoke(null, test.getLevel()), colony.getID(),
          box.newInstance(pos.getX(), pos.getZ(), pos.getX(), pos.getZ()))), "Could not register the protected sheep's plot");
    }

    private static void breed(final GameTestHelper test, final Worker worker, final Cow cow) throws ReflectiveOperationException
    {
        placeWorker(worker, cow);
        setModule(worker, cow);
        final var breed = AbstractEntityAIHerder.class.getDeclaredMethod("breedAnimals");
        breed.setAccessible(true);
        final var queued = (List<?>) field(worker.ai(), "animalsToBreed");
        for (int attempt = 0; attempt < 3 && wheat(worker) > 6; attempt++)
        {
            if (!queued.isEmpty() && queued.getFirst() instanceof Cow next)
            {
                placeWorker(worker, next);
            }
            breed.invoke(worker.ai());
        }
        test.assertTrue(wheat(worker) == 6, "Native breeding did not use both paid items, remaining " + wheat(worker));
    }

    private static void setModule(final Worker worker, final Cow cow) throws ReflectiveOperationException
    {
        final var field = AbstractEntityAIHerder.class.getDeclaredField("current_module");
        field.setAccessible(true);
        field.set(worker.ai(), worker.hut().getModulesByType(AnimalHerdingModule.class).stream().filter(m -> m.isCompatible(cow)).findFirst().orElseThrow());
    }

    private static Object field(final AbstractEntityAIHerder<?, ?> ai, final String name) throws ReflectiveOperationException
    {
        final var field = AbstractEntityAIHerder.class.getDeclaredField(name);
        field.setAccessible(true);
        return field.get(ai);
    }

    @SuppressWarnings("unchecked")
    private static void prepareNativeFeeding(final Worker worker, final Cow fed, final long time) throws ReflectiveOperationException
    {
        // The native AI ignores feeding until game tick 6001. Only set its test-side candidate clock.
        final Map<UUID, Long> nativeHistory = (Map<UUID, Long>) field(worker.ai(), "fedRecently");
        for (final var candidate : worker.ai().searchForAnimals(Cow.class::isInstance))
        {
            nativeHistory.put(candidate.getUUID(), candidate == fed ? time - 6_001 : time);
        }
        setModule(worker, fed);
        placeWorker(worker, fed);
    }

    private static void placeWorker(final Worker worker, final Animal target)
    {
        final var citizen = worker.citizen().getEntity().orElseThrow();
        citizen.getNavigation().stop();
        citizen.setPos(target.getX(), target.getY(), target.getZ() + 0.25);
    }

    private static int wheat(final Worker worker)
    {
        return InventoryUtils.getItemCountInItemHandler(worker.citizen().getInventory(), Items.WHEAT);
    }

    private static Cow cow(final GameTestHelper test, final IColony colony, final List<Cow> animals, final BlockPos at)
    {
        return animal(test, colony, animals, at, EntityType.COW);
    }

    private static <T extends Animal> T animal(final GameTestHelper test, final IColony colony, final List<T> animals,
      final BlockPos at, final EntityType<T> type)
    {
        final ServerLevel level = test.getLevel();
        final var chunkPos = new ChunkPos(at);
        final var chunk = level.getChunk(chunkPos.x, chunkPos.z);
        final var manager = IColonyManager.getInstance();
        if (manager.getColonyByPosFromWorld(level, at) == null)
        {
            final var old = manager.getClaimData(level.dimension(), chunkPos);
            final var claim = old == null ? ((Colony) colony).claimNewChunk(chunkPos) : old;
            claim.addColony(colony.getID(), chunk);
            claim.setOwningColony(colony.getID(), chunk);
        }
        level.setBlockAndUpdate(at.below(), Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(at, Blocks.AIR.defaultBlockState());
        level.setBlockAndUpdate(at.above(), Blocks.AIR.defaultBlockState());
        test.assertTrue(manager.getColonyByPosFromWorld(level, at) == colony, "Animal is outside the disposable colony");
        final T animal = type.create(level);
        test.assertTrue(animal != null, "Could not create a real " + type.toShortString());
        animal.setPos(at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
        test.assertTrue(level.addFreshEntity(animal), "Could not load a real " + type.toShortString());
        animals.add(animal);
        return animal;
    }

    private static Worker worker(final GameTestHelper test, final IColony colony, final BlockPos pos, final BlockPos spawn,
      final BlockPos min, final BlockPos max)
    {
        return worker(test, colony, pos, spawn, min, max, ModBlocks.blockHutCowboy, "cowboy1.blueprint",
          BuildingCowboy.class, JobCowboy.class, new ItemStack(Items.WHEAT, 8));
    }

    private static Worker shepherd(final GameTestHelper test, final IColony colony, final BlockPos pos, final BlockPos spawn,
      final BlockPos min, final BlockPos max)
    {
        return worker(test, colony, pos, spawn, min, max, ModBlocks.blockHutShepherd, "shepherd1.blueprint",
          BuildingShepherd.class, JobShepherd.class, new ItemStack(Items.SHEARS));
    }

    private static Worker worker(final GameTestHelper test, final IColony colony, final BlockPos pos, final BlockPos spawn,
      final BlockPos min, final BlockPos max, final Block block, final String blueprint, final Class<? extends AbstractBuilding> buildingType,
      final Class<? extends AbstractJob<?, ?>> jobType, final ItemStack supplies)
    {
        final ServerLevel level = test.getLevel();
        level.setBlockAndUpdate(pos.below(), Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(pos, block.defaultBlockState());
        final var tile = (AbstractTileEntityColonyBuilding) level.getBlockEntity(pos);
        tile.setStructurePack(StructurePacks.getStructurePack(PACK));
        tile.setBlueprintPath("agriculture/husbandry/" + blueprint);
        tile.setSchematicCorners(min, max);
        final var building = colony.getServerBuildingManager().addNewBuilding(tile, level);
        test.assertTrue(buildingType.isInstance(building), "Could not register a native husbandry workplace");
        final AbstractBuilding hut = buildingType.cast(building);
        hut.setBuildingLevel(1);
        hut.onUpgradeComplete(null, 1);
        hut.setCorners(min, max);
        level.setBlockAndUpdate(spawn.below(), Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(spawn, Blocks.AIR.defaultBlockState());
        level.setBlockAndUpdate(spawn.above(), Blocks.AIR.defaultBlockState());
        final ICitizenData citizen = colony.getCitizenManager().createAndRegisterCivilianData();
        colony.getCitizenManager().spawnOrCreateCivilian(citizen, level, List.of(spawn), true);
        test.assertTrue(citizen.getEntity().isPresent(), "Native herder did not spawn in the GameTest chunk");
        citizen.setSaturation(20);
        test.assertTrue(hut.getModule(WorkerBuildingModule.class).assignCitizen(citizen) && jobType.isInstance(citizen.getJob()),
          "Could not employ a native herder");
        test.assertTrue(citizen.getInventory().insertItem(0, supplies, false).isEmpty(), "Could not stock native worker supplies");
        final var job = jobType.cast(citizen.getJob());
        job.createAI();
        return new Worker(hut, citizen, (AbstractEntityAIHerder<?, ?>) job.getWorkerAI());
    }

    private static void setting(final GameTestHelper test, final IColony colony, final String key, final String value)
    {
        test.assertTrue(ColonySettings.set(colony, ColonySettings.key(key), value, "GameTest", false) == null, "Could not set " + key);
    }

    private static void review(final IColony colony) throws ReflectiveOperationException
    {
        final var review = NativeHusbandryTeams.class.getDeclaredMethod("review", IColony.class);
        review.setAccessible(true);
        review.invoke(null, colony);
    }
}
