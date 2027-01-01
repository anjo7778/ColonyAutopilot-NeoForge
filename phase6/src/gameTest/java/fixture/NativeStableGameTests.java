// GPL-3.0. Only included in the headless GameTest environment.
package fixture;

import com.backwards.colonyautopilot.ColonySettings;
import com.backwards.colonyautopilot.NativeStableTeams;
import com.backwards.colonyautopilot.ProtectedZones;
import com.ldtteam.structurize.api.RotationMirror;
import com.ldtteam.structurize.storage.StructurePacks;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.entity.ai.statemachine.states.AIWorkerState;
import com.minecolonies.api.tileentities.AbstractTileEntityColonyBuilding;
import com.minecolonies.api.util.InventoryUtils;
import com.minecolonies.core.colony.Colony;
import com.minecolonies.core.colony.buildings.modules.BuildingModules;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingStable;
import com.minecolonies.core.colony.jobs.JobStablemaster;
import com.minecolonies.core.entity.ai.workers.production.herders.AbstractEntityAIHerder;
import com.minecolonies.core.entity.ai.workers.production.herders.EntityAIWorkStablemaster;
import com.minecolonies.core.entity.other.cavalry.CavalryHorseEntity;
import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.horse.AbstractHorse;
import net.minecraft.world.entity.animal.horse.Horse;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@GameTestHolder("colonyautopilot_gametest")
@PrefixGameTestTemplate(false)
public final class NativeStableGameTests
{
    private static final String PACK = "Minecolonies Original";
    private static final BlockPos STALL = new BlockPos(0, 0, 2);

    private record Stable(BuildingStable hut, ICitizenData citizen, EntityAIWorkStablemaster ai) {}

    @GameTest(template = "colony", batch = "colony_native_stables", timeoutTicks = 400)
    public static void nativeStablemastersRetrieveTrainAndSupplyOnlyEligibleMounts(final GameTestHelper test)
    {
        if (StructurePacks.getStructurePack(PACK) == null)
        {
            test.runAfterDelay(10, () -> nativeStablemastersRetrieveTrainAndSupplyOnlyEligibleMounts(test));
            return;
        }
        final var level = test.getLevel();
        final var center = test.absolutePos(new BlockPos(3, 3, 3));
        final var manager = IColonyManager.getInstance();
        final var owner = FakePlayerFactory.get(level,
          new GameProfile(UUID.fromString("882151ae-b5da-4983-adf9-1339559590e1"), "StableFixture"));
        owner.setPos(center.getX() + 0.5, center.getY(), center.getZ() + 0.5);
        final IColony colony = manager.createColony(level, center, owner, "Native Stable Test", PACK);
        test.assertTrue(colony != null, "Could not create a disposable Stable colony");
        final var animals = new ArrayList<AbstractHorse>();
        try
        {
            setting(test, colony, "cooperation.enabled", "true");
            setting(test, colony, "cooperation.stables", "true");
            setting(test, colony, "cooperation.serverTickLimitMs", "200");
            setting(test, colony, "zones.enabled", "true");
            final var west = staff(test, colony, center.west(5), center.north());
            final var east = staff(test, colony, center.east(5), center.north(2));
            final var loose = horse(test, colony, animals, center.west(2).south(6));
            final var playerHorse = horse(test, colony, animals, center.west(2).north(5));
            playerHorse.setTamed(true);
            playerHorse.setOwnerUUID(owner.getUUID());
            final var protectedHorse = horse(test, colony, animals, center.west(5).south(6));
            protect(test, colony, protectedHorse.blockPosition());

            test.assertTrue(west.ai().findNearbyUnstabledHorses().equals(List.of(loose)) && east.ai().findNearbyUnstabledHorses().isEmpty(),
              "A native roundup duplicated a target or offered a protected or player-owned horse");
            field(west, "wanderingHorses", new ArrayList<>(List.of(loose)));
            field(east, "wanderingHorses", new ArrayList<>(List.of(loose)));
            test.assertTrue(west.ai().gatherMounts() == AIWorkerState.HERDER_GATHER_MOUNTS && east.ai().gatherMounts() == AIWorkerState.DECIDE,
              "The round-up task was not assigned to one native Stablemaster");
            place(west, loose.blockPosition());
            west.ai().gatherMounts();
            test.assertTrue(loose.getLeashHolder() == west.citizen().getEntity().orElseThrow(), "The native Stablemaster failed to attach its lead");
            test.assertTrue(NativeStableTeams.team(east.ai(), east.citizen()).claim(loose, NativeStableTeams.Work.RETRIEVE, null) == null,
              "A second worker was able to acquire an in-progress native roundup");

            // Drive the physical-arrival precondition of the native state machine without waiting for AI navigation.
            final BlockPos stall = west.hut().stallPositions().getFirst();
            place(west, stall);
            loose.setPos(stall.getX() + 0.5, stall.getY(), stall.getZ() + 0.5);
            test.assertTrue(west.ai().gatherMounts() == AIWorkerState.DECIDE && !loose.isLeashed(),
              "Native completion did not release the horse at its stable stall");

            final var convert = EntityAIWorkStablemaster.class.getDeclaredMethod("convertMount");
            convert.setAccessible(true);
            test.assertTrue(convert.invoke(west.ai()) == AIWorkerState.HERDER_TRAIN, "Native training did not select the returned horse");
            test.assertTrue(convert.invoke(west.ai()) == AIWorkerState.DECIDE && loose.isRemoved(), "Native training did not transform the horse");
            final var converted = level.getEntitiesOfClass(CavalryHorseEntity.class, new AABB(stall).inflate(2));
            animals.addAll(converted);
            test.assertTrue(converted.size() == 1 && converted.getFirst().getAnimalData() != null
                  && converted.getFirst().getAnimalData().getHomeBuilding() == west.hut(),
              "Native training did not set the sole cavalry mount's stable ownership");

            final var mount = converted.getFirst();
            mount.setHealth(mount.getMaxHealth());
            mount.getAnimalData().setCombatCooldown(40);
            final var maintain = EntityAIWorkStablemaster.class.getDeclaredMethod("readyMountForCombat");
            maintain.setAccessible(true);
            field(east, "horseToGetReady", mount);
            maintain.invoke(east.ai());
            test.assertTrue(mount.getCombatCooldown() == 40 && armor(east) == 1, "A different stable paid for or serviced this mount");
            field(west, "horseToGetReady", mount);
            mount.reserve(owner);
            maintain.invoke(west.ai());
            test.assertTrue(mount.getCombatCooldown() == 40 && armor(west) == 1, "Native rider reservation was ignored");
            mount.clearReservation();
            field(west, "horseToGetReady", mount);
            maintain.invoke(west.ai());
            test.assertTrue(mount.getCombatCooldown() == 0 && armor(west) == 0 && armor(east) == 1,
              "Native readiness did not use the assigned stable's real leather horse armor");

            final var westParent = horse(test, colony, animals, stall.west());
            final var eastParent = horse(test, colony, animals, stall.east());
            westParent.setTamed(true);
            eastParent.setTamed(true);
            // Use two native colony mounts. Vanilla horses without owners still cannot mate unless tamed.
            final var firstParent = CavalryHorseEntity.createFromVanilla(colony, level, westParent);
            final var secondParent = CavalryHorseEntity.createFromVanilla(colony, level, eastParent);
            test.assertTrue(firstParent != null && secondParent != null, "Could not set up real colony breeding parents");
            animals.add(firstParent);
            animals.add(secondParent);
            firstParent.getAnimalData().setHomeBuilding(west.hut());
            secondParent.getAnimalData().setHomeBuilding(west.hut());
            test.assertTrue(west.citizen().getInventory().insertItem(5, new ItemStack(Items.GOLDEN_APPLE, 2), false).isEmpty(),
              "Could not stock native breeding items");
            firstParent.setAge(0);
            secondParent.setAge(0);
            final var currentModule = AbstractEntityAIHerder.class.getDeclaredField("current_module");
            currentModule.setAccessible(true);
            currentModule.set(west.ai(), west.hut().getModule(BuildingModules.STABLEMASTER_HERDING));
            final var breed = EntityAIWorkStablemaster.class.getDeclaredMethod("breedAnimals");
            breed.setAccessible(true);
            mount.setAge(1_000);
            place(west, stall);
            breed.invoke(west.ai());
            test.assertTrue(firstParent.isInLove() && secondParent.isInLove() && !protectedHorse.isInLove()
                  && InventoryUtils.getItemCountInItemHandler(west.citizen().getInventory(), Items.GOLDEN_APPLE) == 0,
              "Native breeding did not use both live parents and consume two golden apples");

            setting(test, colony, "cooperation.stables", "false");
            final var nativeSelection = west.ai().findNearbyUnstabledHorses();
            test.assertTrue(nativeSelection.contains(playerHorse) && nativeSelection.contains(protectedHorse),
              "Disabling cooperation did not restore MineColonies' usual roundup search");
            test.succeed();
        }
        catch (final ReflectiveOperationException failure)
        {
            throw new IllegalStateException("Could not drive native Stablemaster states", failure);
        }
        finally
        {
            animals.forEach(AbstractHorse::discard);
            manager.deleteColonyByWorld(colony.getID(), false, level);
        }
    }

    private static Stable staff(final GameTestHelper test, final IColony colony, final BlockPos pos, final BlockPos spawn)
    {
        final ServerLevel level = test.getLevel();
        ground(colony, level, pos);
        level.setBlockAndUpdate(pos, ModBlocks.blockHutStable.defaultBlockState());
        final var tile = (AbstractTileEntityColonyBuilding) level.getBlockEntity(pos);
        tile.setStructurePack(StructurePacks.getStructurePack(PACK));
        tile.setBlueprintPath("military/stable1.blueprint");
        tile.setRotationMirror(RotationMirror.NONE);
        tile.setPositionedTags(Map.of(STALL, List.of("stall")));
        final var min = pos.offset(-3, -1, -2);
        final var max = pos.offset(3, 4, 4);
        tile.setSchematicCorners(min, max);
        final var hut = (BuildingStable) colony.getServerBuildingManager().addNewBuilding(tile, level);
        test.assertTrue(hut != null, "Could not register a real Stable");
        hut.setBuildingLevel(1);
        hut.onUpgradeComplete(null, 1);
        hut.setCorners(min, max);
        test.assertTrue(hut.stallPositions().equals(List.of(pos.offset(STALL))), "Native stall tag did not resolve relative to its Stable");
        ground(colony, level, pos.offset(STALL));
        ground(colony, level, spawn);
        final var citizen = colony.getCitizenManager().createAndRegisterCivilianData();
        colony.getCitizenManager().spawnOrCreateCivilian(citizen, level, List.of(spawn), true);
        citizen.setSaturation(20);
        test.assertTrue(citizen.getEntity().isPresent() && hut.getModule(BuildingModules.STABLEMASTER_WORK).assignCitizen(citizen)
              && citizen.getJob() instanceof JobStablemaster, "Could not hire a real Stablemaster");
        test.assertTrue(citizen.getInventory().insertItem(0, new ItemStack(Items.LEAD), false).isEmpty()
              && citizen.getInventory().insertItem(1, new ItemStack(Items.LEATHER_HORSE_ARMOR), false).isEmpty(),
          "Could not stock native supplies");
        final var job = (JobStablemaster) citizen.getJob();
        job.createAI();
        return new Stable(hut, citizen, job.getWorkerAI());
    }

    private static Horse horse(final GameTestHelper test, final IColony colony, final List<AbstractHorse> animals, final BlockPos pos)
    {
        final ServerLevel level = test.getLevel();
        ground(colony, level, pos);
        final var horse = EntityType.HORSE.create(level);
        test.assertTrue(horse != null, "Could not create a real horse");
        horse.setPos(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5);
        test.assertTrue(level.addFreshEntity(horse), "Could not load a real horse");
        animals.add(horse);
        return horse;
    }

    private static void ground(final IColony colony, final ServerLevel level, final BlockPos pos)
    {
        final var chunkPos = new ChunkPos(pos);
        final var chunk = level.getChunk(chunkPos.x, chunkPos.z);
        final var manager = IColonyManager.getInstance();
        if (manager.getColonyByPosFromWorld(level, pos) == null)
        {
            final var old = manager.getClaimData(level.dimension(), chunkPos);
            final var claim = old == null ? ((Colony) colony).claimNewChunk(chunkPos) : old;
            claim.addColony(colony.getID(), chunk);
            claim.setOwningColony(colony.getID(), chunk);
        }
        if (manager.getColonyByPosFromWorld(level, pos) != colony)
        {
            throw new IllegalStateException("Fixture cell is outside the Stable colony: " + pos.toShortString());
        }
        level.setBlockAndUpdate(pos.below(), Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState());
        level.setBlockAndUpdate(pos.above(), Blocks.AIR.defaultBlockState());
    }

    private static void place(final Stable stable, final BlockPos pos)
    {
        final var worker = stable.citizen().getEntity().orElseThrow();
        worker.getNavigation().stop();
        worker.setPos(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5);
    }

    private static int armor(final Stable stable)
    {
        return InventoryUtils.getItemCountInItemHandler(stable.citizen().getInventory(), Items.LEATHER_HORSE_ARMOR);
    }

    private static void field(final Stable stable, final String name, final Object value) throws ReflectiveOperationException
    {
        final var field = EntityAIWorkStablemaster.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(stable.ai(), value);
    }

    private static void protect(final GameTestHelper test, final IColony colony, final BlockPos pos) throws ReflectiveOperationException
    {
        final var get = ProtectedZones.class.getDeclaredMethod("get", ServerLevel.class);
        get.setAccessible(true);
        final Class<?> footprint = Class.forName("com.backwards.colonyautopilot.SiteSelector$Footprint");
        final var box = footprint.getDeclaredConstructor(int.class, int.class, int.class, int.class);
        box.setAccessible(true);
        final var add = ProtectedZones.class.getDeclaredMethod("add", int.class, footprint);
        add.setAccessible(true);
        test.assertTrue(Boolean.TRUE.equals(add.invoke(get.invoke(null, test.getLevel()), colony.getID(),
          box.newInstance(pos.getX(), pos.getZ(), pos.getX(), pos.getZ()))), "Could not protect the fixture horse");
    }

    private static void setting(final GameTestHelper test, final IColony colony, final String key, final String value)
    {
        test.assertTrue(ColonySettings.set(colony, ColonySettings.key(key), value, "GameTest", false) == null, "Could not set " + key);
    }
}
