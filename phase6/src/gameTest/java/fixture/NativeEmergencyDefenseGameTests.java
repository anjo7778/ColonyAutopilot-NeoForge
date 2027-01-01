// GPL-3.0. Loaded only by the headless GameTest run.
package fixture;

import com.backwards.colonyautopilot.ColonyDashboard;
import com.backwards.colonyautopilot.ColonyJournal;
import com.backwards.colonyautopilot.ColonySettings;
import com.backwards.colonyautopilot.GrowthDirector;
import com.ldtteam.structurize.storage.StructurePacks;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.buildings.HiringMode;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.colonyEvents.EventStatus;
import com.minecolonies.api.colony.jobs.ModJobs;
import com.minecolonies.api.colony.managers.interfaces.IRaiderManager;
import com.minecolonies.api.entity.mobs.AbstractEntityMinecoloniesRaider;
import com.minecolonies.api.tileentities.AbstractTileEntityColonyBuilding;
import com.minecolonies.core.colony.Colony;
import com.minecolonies.core.colony.buildings.AbstractBuildingGuards;
import com.minecolonies.core.colony.buildings.modules.GuardBuildingModule;
import com.minecolonies.core.colony.buildings.modules.settings.GuardTaskSetting;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingBarracks;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingTownHall;
import com.minecolonies.core.colony.events.raid.RaidManager;
import com.minecolonies.core.colony.events.raid.barbarianEvent.BarbarianRaidEvent;
import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.slf4j.LoggerFactory;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@GameTestHolder("colonyautopilot_gametest")
@PrefixGameTestTemplate(false)
public final class NativeEmergencyDefenseGameTests
{
    private static final String PACK = "Caledonia";
    private static final int RAIDERS = 4;
    private static final int RAID_NOTICE_LIMIT = 6;

    @GameTest(template = "colony", templateNamespace = "colonyautopilot_emergency", batch = "colony_full_raid", timeoutTicks = 9500)
    public static void nativeBarbarianRaidFightsToCompletion(final GameTestHelper test)
    {
        if (StructurePacks.getStructurePack(PACK) == null)
        {
            test.runAfterDelay(10, () -> nativeBarbarianRaidFightsToCompletion(test));
            return;
        }
        final var level = test.getLevel();
        // Keep guards and hostile pathfinding on the same height as the headless flat world.
        final var center = test.absolutePos(new BlockPos(3, 0, 3));
        final var manager = IColonyManager.getInstance();
        final var owner = FakePlayerFactory.get(level,
          new GameProfile(UUID.fromString("57c098f3-0481-44aa-befb-b6fd144b0a86"), "NativeRaidFixture"));
        owner.setPos(center.getX() + 0.5, center.getY(), center.getZ() + 0.5);
        final var colony = (Colony) manager.createColony(level, center, owner, "Disposable full Barbarian raid", PACK);
        final Set<ChunkPos> tickets = new HashSet<>();
        final Runnable cleanup = () -> {
            colony.getEventManager().getEvents().values().stream().filter(BarbarianRaidEvent.class::isInstance)
              .map(BarbarianRaidEvent.class::cast).forEach(event -> {
                  event.setStatus(EventStatus.DONE);
                  event.onFinish();
              });
            manager.deleteColonyByWorld(colony.getID(), false, level);
            tickets.forEach(chunk -> level.setChunkForced(chunk.x, chunk.z, false));
        };
        boolean pending = false;
        try
        {
            setting(test, colony, "growth.enabled", "false");
            setting(test, colony, "growth.buildPaths", "false");
            setting(test, colony, "growth.lightVillage", "false");
            setting(test, colony, "tweaks.villageGolem", "false");
            setting(test, colony, "autoupgrade.enabled", "false");
            setting(test, colony, "planning.emergencyManagement", "true");
            setting(test, colony, "planning.emergencyRecoveryTicks", "100");
            final var min = center.offset(-13, 0, -22);
            final var max = center.offset(40, 0, 22);
            // A retreating archer has been observed at x+52. Keep surrounding chunks
            // entity-ticking in the headless server, without expanding colony claims.
            var first=new ChunkPos(min);
            var last=new ChunkPos(max);
            for(int x=first.x-1;x<=last.x+2;x++){
                for(int z=first.z-1;z<=last.z+1;z++){
                    if(level.setChunkForced(x,z,true)){tickets.add(new ChunkPos(x,z));}
                }
            }
            for (int x = new ChunkPos(min).x; x <= new ChunkPos(max).x; x++)
            {
                for (int z = new ChunkPos(min).z; z <= new ChunkPos(max).z; z++)
                {
                    claim(test, colony, new BlockPos(x * 16 + 8, center.getY(), z * 16 + 8));
                }
            }
            for (final BlockPos cell : BlockPos.betweenClosed(min, max))
            {
                level.setBlockAndUpdate(cell.below(), Blocks.STONE.defaultBlockState());
            }
            hut(test, colony, ModBlocks.blockHutTownHall, center, "fundamentals/townhall1.blueprint");
            final var moveIn = colony.getSettings().getSetting(BuildingTownHall.MOVE_IN);
            if (moveIn.getValue())
            {
                moveIn.trigger();
            }
            colony.getPackageManager().getCloseSubscribers().add(owner);
            // Give the server time to promote the new arena chunks to entity ticking.
            test.runAfterDelay(30, () -> startRaid(test, colony, owner, cleanup));
            pending = true;
        }
        finally
        {
            if (!pending)
            {
                cleanup.run();
            }
        }
    }

    private static void startRaid(final GameTestHelper test, final Colony colony, final net.minecraft.server.level.ServerPlayer owner,
      final Runnable cleanup)
    {
        boolean pending = false;
        try
        {
            final ServerLevel level = test.getLevel();
            final BlockPos center = colony.getCenter();
            final List<ICitizenData> knights = new ArrayList<>();
            for (final BlockPos post : List.of(center.offset(12, 0, -6), center.offset(16, 0, -5), center.offset(14, 0, 5),
              center.offset(18, 0, 6), center.offset(8, 0, 5)))
            {
                final var tower = (AbstractBuildingGuards) hut(test, colony, ModBlocks.blockHutGuardTower, post, "military/guardtower3.blueprint", 3);
                final var seat = tower.getModuleMatching(GuardBuildingModule.class, module -> module.getJobEntry() == ModJobs.knight.get());
                test.assertTrue(seat != null, "Native raid fixture could not find a Knight seat");
                seat.setHiringMode(HiringMode.MANUAL);
                tower.getSetting(AbstractBuildingGuards.GUARD_TASK).set(GuardTaskSetting.GUARD);
                tower.setGuardPos(post.west());
                final var knight = colony.getCitizenManager().createAndRegisterCivilianData();
                colony.getCitizenManager().spawnOrCreateCivilian(knight, level, List.of(post.west()), true);
                test.assertTrue(knight.getEntity().isPresent(), "Native Knight spawn failed in an arena chunk at " + post.west());
                knight.setSaturation(20);
                knight.getCitizenSkillHandler().getSkills().get(seat.getPrimarySkill()).setLevel(20);
                knight.getCitizenSkillHandler().getSkills().get(seat.getSecondarySkill()).setLevel(20);
                test.assertTrue(seat.assignCitizen(knight), "The native Knight seat rejected a live citizen at " + post);
                final List<Item> gear = List.of(Items.IRON_SWORD, Items.IRON_HELMET, Items.IRON_CHESTPLATE, Items.IRON_LEGGINGS, Items.IRON_BOOTS);
                for (int slot = 0; slot < gear.size(); slot++)
                {
                    test.assertTrue(knight.getInventory().insertItem(slot, new ItemStack(gear.get(slot)), false).isEmpty(),
                      "The native Knight rejected its staged gear");
                }
                knights.add(knight);
            }
            colony.getPackageManager().getCloseSubscribers().add(owner);
            final RaidManager raids = (RaidManager) colony.getRaiderManager();
            final BlockPos spawn = center.east(25);
            final var result = raids.raiderEvent(new IRaiderManager.RaidSettings(true,
              BarbarianRaidEvent.BARBARIAN_RAID_EVENT_TYPE_ID.getPath(), false, RAIDERS, spawn));
            test.assertTrue(result == IRaiderManager.RaidSpawnResult.SUCCESS, "Native raid did not queue: " + result);
            final var event = colony.getEventManager().getEvents().values().stream().filter(BarbarianRaidEvent.class::isInstance)
              .map(BarbarianRaidEvent.class::cast).findFirst().orElseThrow();
            final var detached = raids.getLastRaid();
            test.assertTrue(detached.raiderAmount == RAIDERS && detached.spawnData.size() == 1, "Native raid history omitted the declared horde");
            new RaidObservation(test, colony, owner, knights, event, detached, cleanup).schedule(2);
            pending = true;
        }
        finally
        {
            if (!pending)
            {
                cleanup.run();
            }
        }
    }

    private static final class RaidObservation
    {
        private final GameTestHelper test;
        private final Colony colony;
        private final net.minecraft.server.level.ServerPlayer owner;
        private final List<ICitizenData> knights;
        private final Set<UUID> unitIds = new HashSet<>();
        private final BarbarianRaidEvent raid;
        private final RaidManager.RaidHistory history;
        private final Runnable cleanup;
        private final Map<UUID, AbstractEntityMinecoloniesRaider> mobs = new HashMap<>();
        private final Set<EntityType<?>> types = new HashSet<>();
        private final Set<UUID> killedByGuards = new HashSet<>();
        private final Set<BlockPos> camps = new HashSet<>();
        private boolean sawEmergency;
        private boolean sawPreparing;
        private boolean sawProgressing;
        private long raidFirstActive = -1;
        private long raidFirstInactive = -1;
        private long noticeOpened = -1;
        private long noticeClosed = -1;
        private long ended = -1;

        private RaidObservation(final GameTestHelper test, final Colony colony, final net.minecraft.server.level.ServerPlayer owner,
          final List<ICitizenData> knights, final BarbarianRaidEvent raid, final RaidManager.RaidHistory history, final Runnable cleanup)
        {
            this.test = test;
            this.colony = colony;
            this.owner = owner;
            this.knights = knights;
            this.raid = raid;
            this.history = history;
            this.cleanup = cleanup;
            knights.forEach(knight -> unitIds.add(knight.getEntity().orElseThrow().getUUID()));
        }

        private void schedule(final long ticks)
        {
            test.runAfterDelay(ticks, this::observe);
        }

        private void observe()
        {
            boolean pending = false;
            try
            {
                colony.getPackageManager().getCloseSubscribers().add(owner);
                final long elapsed = test.getTick();
                final var active = colony.getRaiderManager().isRaided();
                sawPreparing |= raid.getStatus() == EventStatus.PREPARING;
                sawProgressing |= raid.getStatus() == EventStatus.PROGRESSING;
                if (active && !sawEmergency)
                {
                    test.assertTrue(reportsRaid(colony), "An actual active horde did not immediately raise an emergency warning");
                    sawEmergency = true;
                    raidFirstActive = elapsed;
                }
                observeNotices(active, elapsed);
                final BlockPos camp = raid.getRandomCampfire();
                if (camp != null)
                {
                    camps.add(camp);
                }
                for (final var entity : raid.getEntities())
                {
                    if (entity instanceof AbstractEntityMinecoloniesRaider raider)
                    {
                        mobs.put(raider.getUUID(), raider);
                        types.add(raider.getType());
                    }
                }
                for (final var raider : mobs.values())
                {
                    final var damage = raider.getLastDamageSource();
                    if (raider.isDeadOrDying() && damage != null && damage.getEntity() != null && unitIds.contains(damage.getEntity().getUUID()))
                    {
                        killedByGuards.add(raider.getUUID());
                    }
                }
                if (colony.getEventManager().getEventByID(raid.getID()) == null)
                {
                    if (ended < 0)
                    {
                        test.assertTrue(raid.getStatus() == EventStatus.DONE && !active, "Native horde disappeared without successful completion");
                        test.assertTrue(sawEmergency, "No emergency raid warning was observed");
                        test.assertTrue(sawPreparing && !camps.isEmpty(), "Native preparation or campfire was absent: " + camps);
                        test.assertTrue(mobs.size() >= RAIDERS && types.containsAll(List.of(raid.getNormalRaiderType(),
                          raid.getArcherRaiderType(), raid.getBossRaiderType())), "The full native horde did not spawn: " + types);
                        // Guards can intercept and defeat the horde before a separate progressing update becomes observable.
                        test.assertTrue(history.deadRaiders == RAIDERS && killedByGuards.size() == RAIDERS,
                          "Native guard kills were not recorded: " + history + ", observed guard kills=" + killedByGuards.size());
                        test.assertTrue(history.lostCitizens == 0 && knights.stream().allMatch(knight -> knight.getEntity()
                            .filter(entity -> entity.isAlive() && knight.getJob().getJobRegistryEntry() == ModJobs.knight.get()).isPresent()),
                          "The defended colony lost a Knight or its native assignment");
                        test.assertTrue(camps.stream().noneMatch(position -> test.getLevel().getBlockState(position).is(Blocks.CAMPFIRE)),
                          "The completed native raid did not clean up its campfires");
                        ended = elapsed;
                    }
                    if (elapsed >= ended + 500)
                    {
                        test.assertTrue(!reportsRaid(colony), "Emergency raid warning remained after native completion and recovery");
                        test.assertTrue(noticeOpened >= 0 && noticeClosed >= 0, "The native raid did not produce both emergency transitions");
                        LoggerFactory.getLogger(NativeEmergencyDefenseGameTests.class).info(
                          "Native Barbarian raid: {} raiders across {} roles defeated by a garrison of {} Knights, native event cleaned up, "
                            + "raid notices first seen within {} ticks of activation and {} ticks of recovery "
                            + "(progressing observed={}, campfires={})",
                          killedByGuards.size(), types.size(), knights.size(), noticeOpened - raidFirstActive, noticeClosed - raidFirstInactive,
                          sawProgressing, camps.size());
                        test.succeed();
                        return;
                    }
                }
                // The small arena uses the six-update camp countdown. Native slow updates are 500 ticks apart.
                // DONE may precede native removal from the event manager. Allow slow updates for cleanup.
                int deadline = raid.getStatus() == EventStatus.DONE ? 8900 : 6900;
                test.assertTrue(elapsed < deadline || ended >= 0, "Native horde did not finish: " + raid.getStatus() + ", spawned=" + mobs.size()
                  + ", guard kills=" + killedByGuards.size() + ", history=" + history + ", colony state=" + colony.getState()
                  + ", raiders=" + mobs.values().stream().map(entity -> entity.blockPosition() + " hp=" + entity.getHealth()).toList()
                  + ", knights=" + knights.stream().map(knight -> knight.getEntity()
                    .map(entity -> entity.blockPosition() + " hp=" + entity.getHealth()).orElse("missing")).toList());
                schedule(2);
                pending = true;
            }
            finally
            {
                if (!pending)
                {
                    cleanup.run();
                }
            }
        }

        private void observeNotices(final boolean active, final long elapsed)
        {
            if (active && noticeOpened < 0)
            {
                if (ColonyJournal.history(colony).stream().anyMatch(line -> line.contains("Defense emergency confirmed")
                      && line.contains("MineColonies reports an active raid")))
                {
                    noticeOpened = elapsed;
                    test.assertTrue(dashboardReportsRaid(), "The dashboard did not display the confirmed native raid");
                }
                test.assertTrue(noticeOpened >= 0 || elapsed - raidFirstActive < RAID_NOTICE_LIMIT,
                  "The confirmed raid did not reach the emergency journal within " + RAID_NOTICE_LIMIT + " ticks");
            }
            if (!active && raidFirstActive >= 0 && noticeClosed < 0)
            {
                if (raidFirstInactive < 0)
                {
                    raidFirstInactive = elapsed;
                }
                if (ColonyJournal.history(colony).stream().anyMatch(line -> line.contains("Defense emergency cleared")
                      && line.contains("MineColonies reports no active raid")))
                {
                    noticeClosed = elapsed;
                    test.assertTrue(!dashboardReportsRaid(), "The dashboard retained a cached alert after the native raid ended");
                }
                test.assertTrue(noticeClosed >= 0 || elapsed - raidFirstInactive < RAID_NOTICE_LIMIT,
                  "Confirmed raid recovery did not reach the emergency journal within " + RAID_NOTICE_LIMIT + " ticks");
            }
        }

        private boolean dashboardReportsRaid()
        {
            return ColonyDashboard.capture(colony).sections().stream().flatMap(section -> section.lines().stream())
              .anyMatch(line -> line.contains("Native raid active"));
        }
    }

    @GameTest(template = "colony", batch = "colony_emergency_defense", timeoutTicks = 900)
    public static void nativeDefenseDistinguishesVacanciesEquipmentAndExposedApproaches(final GameTestHelper test)
    {
        if (StructurePacks.getStructurePack(PACK) == null)
        {
            test.runAfterDelay(10, () -> nativeDefenseDistinguishesVacanciesEquipmentAndExposedApproaches(test));
            return;
        }
        final ServerLevel level = test.getLevel();
        final BlockPos center = test.absolutePos(new BlockPos(3, 12, 3));
        final var manager = IColonyManager.getInstance();
        final var owner = FakePlayerFactory.get(level,
          new GameProfile(UUID.fromString("c628341d-b014-4096-81f0-9df409962a71"), "EmergencyDefenseFixture"));
        owner.setPos(center.getX() + 0.5, center.getY(), center.getZ() + 0.5);
        final var created = manager.createColony(level, center, owner, "Disposable emergency defense", PACK);
        test.assertTrue(created instanceof Colony, "Could not initialize a native defense colony");
        final var colony = (Colony) created;
        final Set<ChunkPos> tickets = new HashSet<>();
        final Runnable cleanup = () -> {
            manager.deleteColonyByWorld(colony.getID(), false, level);
            tickets.forEach(chunk -> level.setChunkForced(chunk.x, chunk.z, false));
        };
        boolean continuation = false;
        try
        {
            setting(test, colony, "growth.enabled", "false");
            setting(test, colony, "autoupgrade.enabled", "false");
            setting(test, colony, "planning.emergencyManagement", "true");
            setting(test, colony, "planning.emergencyRecoveryTicks", "100");
            final BlockPos post = center.east(7);
            final BlockPos near = center.east(13);
            final BlockPos far = center.east(70);
            final BlockPos road = far.south(4).below();
            for (final BlockPos point : List.of(center, post, near, far, road, center.south(15), center.south(19)))
            {
                final ChunkPos chunk = new ChunkPos(point);
                if (level.setChunkForced(chunk.x, chunk.z, true))
                {
                    tickets.add(chunk);
                }
                claim(test, colony, point);
            }
            hut(test, colony, ModBlocks.blockHutTownHall, center, "fundamentals/townhall1.blueprint");
            final var tower = (AbstractBuildingGuards) hut(test, colony, ModBlocks.blockHutGuardTower, post,
              "military/guardtower1.blueprint");
            hut(test, colony, ModBlocks.blockHutHome, near, "fundamentals/residence1.blueprint");
            hut(test, colony, ModBlocks.blockHutSawmill, far, "craftsmanship/carpentry/sawmill1.blueprint");
            final var barracks = (BuildingBarracks) hut(test, colony, ModBlocks.blockHutBarracks, center.south(19),
              "military/barracks1.blueprint");
            final var billet = hut(test, colony, ModBlocks.blockHutBarracksTower, center.south(15), "military/barrackstower1.blueprint");
            barracks.registerBlockPosition(level.getBlockState(billet.getID()), billet.getID(), level);
            level.setBlockAndUpdate(road, Blocks.DIRT_PATH.defaultBlockState());
            recordRoad(level, colony, road);

            final var knightPost = tower.getModuleMatching(GuardBuildingModule.class, module -> module.getJobEntry() == ModJobs.knight.get());
            test.assertTrue(knightPost != null, "The native tower does not expose a Knight seat");
            knightPost.setHiringMode(HiringMode.MANUAL);
            tower.getSetting(AbstractBuildingGuards.GUARD_TASK).set(GuardTaskSetting.GUARD);
            tower.setGuardPos(post);
            final BlockPos spawn = post.south();
            level.setBlockAndUpdate(spawn.below(), Blocks.STONE.defaultBlockState());
            final var citizen = colony.getCitizenManager().createAndRegisterCivilianData();
            colony.getCitizenManager().spawnOrCreateCivilian(citizen, level, List.of(spawn), true);
            test.assertTrue(knightPost.assignCitizen(citizen) && citizen.getEntity().isPresent(), "Could not staff a real native Knight");
            final Object before = assess(colony);
            test.assertTrue(value(before, "assignedGuards") == 1 && value(before, "readyGuards") == 0 && value(before, "weaponShortages") == 1,
              "An unarmed native guard was reported ready");
            test.assertTrue(value(before, "barracksSeats") > 0 && value(before, "barracks") == 1,
              "The native Barracks and its built tower slots were not assessed");
            test.assertTrue(!covers(before, near), "The unarmed post covered a residence");
            test.assertTrue(citizen.getInventory().insertItem(0, new ItemStack(Items.WOODEN_SWORD), false).isEmpty(),
              "The real Knight rejected a native weapon");
            test.runAfterDelay(90, () -> verifyArmed(test, colony, near, far, road, cleanup));
            continuation = true;
        }
        catch (final ReflectiveOperationException failure)
        {
            throw new IllegalStateException("Could not assess native guard coverage", failure);
        }
        finally
        {
            if (!continuation)
            {
                cleanup.run();
            }
        }
    }

    private static void verifyArmed(final GameTestHelper test, final IColony colony, final BlockPos near, final BlockPos far,
      final BlockPos road, final Runnable cleanup)
    {
        boolean continuation = false;
        try
        {
            final Object after = assess(colony);
            test.assertTrue(value(after, "readyGuards") == 1 && value(after, "weaponShortages") == 0,
              "A properly equipped native Knight was missed: " + after);
            test.assertTrue(covers(after, near) && !covers(after, far) && !covers(after, near.above(16)),
              "Guard coverage did not respect the post position, exposed workshop or vertical separation");
            final Object targets = method(after.getClass(), "prioritySites").invoke(after);
            test.assertTrue(targets instanceof List<?> sites && sites.contains(far) && sites.contains(road.above()),
              "Far industry and a tracked road approach were omitted: " + after + ", far chunk loaded=" + test.getLevel().isLoaded(far)
                + ", road chunk loaded=" + test.getLevel().isLoaded(road));
            colony.getRaiderManager().setPassThroughRaid();
            test.assertTrue(Boolean.TRUE.equals(method(assess(colony).getClass(), "raidActive").invoke(assess(colony))),
              "Native raid alert did not invalidate the defense survey");
            test.assertTrue(reportsRaid(colony), "The emergency planner missed the immediate native raid warning");
            test.runAfterDelay(650, () -> verifyAlertExpired(test, colony, cleanup));
            continuation = true;
        }
        catch (final ReflectiveOperationException failure)
        {
            throw new IllegalStateException("Could not verify armed coverage and native raid signals", failure);
        }
        finally
        {
            if (!continuation)
            {
                cleanup.run();
            }
        }
    }

    private static void verifyAlertExpired(final GameTestHelper test, final IColony colony, final Runnable cleanup)
    {
        try
        {
            test.assertTrue(!colony.getRaiderManager().isRaided() && !reportsRaid(colony),
              "The emergency planner retained a short native raid alert after the recovery window");
            test.succeed();
        }
        finally
        {
            cleanup.run();
        }
    }

    private static boolean reportsRaid(final IColony colony)
    {
        return GrowthDirector.planningStatus(colony).stream().anyMatch(line -> line.startsWith("Emergency · Defense ·")
          && line.contains("MineColonies reports an active raid"));
    }

    private static Object assess(final IColony colony) throws ReflectiveOperationException
    {
        return method(Class.forName("com.backwards.colonyautopilot.EmergencyDefense"), "assess", IColony.class).invoke(null, colony);
    }

    private static int value(final Object assessment, final String property) throws ReflectiveOperationException
    {
        return (int) method(assessment.getClass(), property).invoke(assessment);
    }

    private static boolean covers(final Object assessment, final BlockPos position) throws ReflectiveOperationException
    {
        return (boolean) method(assessment.getClass(), "readyAt", BlockPos.class).invoke(assessment, position);
    }

    private static void recordRoad(final ServerLevel level, final IColony colony, final BlockPos position) throws ReflectiveOperationException
    {
        final var type = Class.forName("com.backwards.colonyautopilot.ColonyGrounds");
        final Object grounds = method(type, "get", ServerLevel.class).invoke(null, level);
        method(type, "setRoads", int.class, Map.class).invoke(grounds, colony.getID(), Map.of(position.above(), List.of(position)));
    }

    private static Method method(final Class<?> owner, final String name, final Class<?>... parameters) throws ReflectiveOperationException
    {
        final Method method = owner.getDeclaredMethod(name, parameters);
        method.setAccessible(true);
        return method;
    }

    private static IBuilding hut(final GameTestHelper test, final IColony colony, final Block block, final BlockPos pos, final String path)
    {
        return hut(test, colony, block, pos, path, 1);
    }

    private static IBuilding hut(final GameTestHelper test, final IColony colony, final Block block, final BlockPos pos, final String path, final int tier)
    {
        final var level = test.getLevel();
        level.setBlockAndUpdate(pos.below(), Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(pos, block.defaultBlockState());
        final var tile = (AbstractTileEntityColonyBuilding) level.getBlockEntity(pos);
        tile.setStructurePack(StructurePacks.getStructurePack(PACK));
        tile.setBlueprintPath(path);
        tile.setSchematicCorners(pos.offset(-1, -1, -1), pos.offset(1, 2, 1));
        final IBuilding building = colony.getServerBuildingManager().addNewBuilding(tile, level);
        test.assertTrue(building != null, "Could not register native hut " + path);
        building.setBuildingLevel(tier);
        building.onUpgradeComplete(null, tier);
        return building;
    }

    private static void claim(final GameTestHelper test, final Colony colony, final BlockPos pos)
    {
        final ServerLevel level = test.getLevel();
        final var manager = IColonyManager.getInstance();
        final var chunk = level.getChunkAt(pos);
        if (manager.getColonyByPosFromWorld(level, pos) == null)
        {
            final var previous = manager.getClaimData(level.dimension(), chunk.getPos());
            final var claim = previous == null ? colony.claimNewChunk(chunk.getPos()) : previous;
            claim.addColony(colony.getID(), chunk);
            claim.setOwningColony(colony.getID(), chunk);
        }
        test.assertTrue(manager.getColonyByPosFromWorld(level, pos) == colony, "Defense fixture plot is outside its colony claim");
    }

    private static void setting(final GameTestHelper test, final IColony colony, final String key, final String value)
    {
        test.assertTrue(ColonySettings.set(colony, ColonySettings.key(key), value, "GameTest", false) == null, "Could not set " + key);
    }
}
