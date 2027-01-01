// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import com.backwards.colonyautopilot.api.MilitaryApi;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.buildings.HiringMode;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.jobs.ModJobs;
import com.minecolonies.api.equipment.ModEquipmentTypes;
import com.minecolonies.api.research.util.ResearchConstants;
import com.minecolonies.core.colony.buildings.AbstractBuildingGuards;
import com.minecolonies.core.colony.buildings.modules.GuardBuildingModule;
import com.minecolonies.core.colony.buildings.modules.settings.GuardTaskSetting;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingBarracks;
import com.minecolonies.core.colony.events.raid.RaidManager;
import com.minecolonies.core.colony.jobs.guard.JobCavalry;
import com.minecolonies.core.colony.jobs.guard.JobHuscarl;
import com.minecolonies.core.colony.jobs.guard.JobKnight;
import com.minecolonies.core.colony.jobs.guard.JobMarksman;
import com.minecolonies.core.colony.jobs.guard.JobRanger;
import com.minecolonies.core.entity.other.cavalry.CavalryHorseEntity;
import com.minecolonies.core.util.BuildingUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ArrowItem;
import net.minecraft.world.level.block.Blocks;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

final class EmergencyDefense
{
    private static final int SURVEY_TICKS = 80;
    private static final int MAX_BUILDINGS = 512;
    private static final int MAX_APPROACH_ROADS = 32;
    private static final int MAX_PRIORITY_SITES = 24;
    private static final int COVERAGE_HEIGHT = 10;
    private static final long RECENT_RAID_TICKS = 7L * 24_000;
    private static final Map<IColony, Cached> SURVEYS = new WeakHashMap<>();
    private static final ResourceLocation DRUID_RESEARCH = ResourceLocation.fromNamespaceAndPath("minecolonies", "effects/druid");

    private EmergencyDefense()
    {
    }

    enum Asset
    {
        RESIDENCE(4), INDUSTRY(3), LOGISTICS(5), APPROACH(2), FRONTIER(1), RECENT_RAID(6);

        private final int priority;

        Asset(final int priority)
        {
            this.priority = priority;
        }
    }

    record Site(BlockPos position, Asset type) {}

    record Assessment(boolean surveyed, boolean raidActive, int recentRaids, int assignedGuards, int readyGuards,
                      int weaponShortages, int availablePosts, int guardTowers, int barracks, int barracksSeats,
                      boolean barracksUnlocked, List<Site> exposed, Set<BlockPos> covered, List<String> military)
    {
        int exposedSites()
        {
            return exposed.size();
        }

        List<BlockPos> prioritySites()
        {
            return exposed.stream().filter(site -> site.type() != Asset.FRONTIER)
              .limit(MAX_PRIORITY_SITES).map(Site::position).distinct().toList();
        }

        boolean readyAt(final BlockPos position)
        {
            return EmergencyDefense.readyAt(covered, position);
        }

        int staffingPriority(final BlockPos post)
        {
            return exposed.stream().limit(MAX_PRIORITY_SITES).filter(site -> covers(post, site.position()))
              .mapToInt(site -> site.type().priority).sum();
        }

        List<String> report()
        {
            if (!surveyed)
            {
                return List.of("Defense · waiting for a loaded colony survey");
            }
            final List<String> lines = new ArrayList<>();
            lines.add("Defense · " + readyGuards + (military.isEmpty() ? " ready of " : " immediately available defenders; ")
              + assignedGuards + " native fighters assigned, "
              + guardTowers + " Guard Towers, " + barracks + " Barracks with " + barracksSeats + " built tower slots, "
              + availablePosts + " posts with a native vacancy");
            lines.add("Defense · " + (raidActive ? "native raid alert, " : "") + recentRaids + " recent raids, "
              + count(Asset.RESIDENCE) + " exposed residences, " + count(Asset.INDUSTRY) + " industrial sites, "
              + count(Asset.LOGISTICS) + " logistics sites, " + count(Asset.APPROACH) + " approaches, "
              + count(Asset.FRONTIER) + " sampled frontier points");
            lines.addAll(military);
            if (weaponShortages > 0)
            {
                lines.add("Defense · " + weaponShortages + " native fighters need compatible weapons or ammunition");
            }
            if (!exposed.isEmpty())
            {
                final Site first = exposed.getFirst();
                final String next = availablePosts > 0 ? "staff eligible existing vacancies"
                  : barracksUnlocked ? "consider a native Guard Tower or Barracks"
                  : "consider a native Guard Tower while Barracks research is locked";
                lines.add("Defense · priority near " + first.position().toShortString() + " · " + next);
            }
            return List.copyOf(lines);
        }

        private long count(final Asset asset)
        {
            return exposed.stream().filter(site -> site.type() == asset).count();
        }
    }

    private record Cached(long time, boolean authoritative, long revision, Assessment assessment) {}

    static long dashboardSurveyTick(final IColony colony, final Assessment assessment)
    {
        final var sample = SURVEYS.get(colony);
        return sample != null && sample.assessment() == assessment ? sample.time() : -1;
    }

    static boolean activeRaid(final IColony colony)
    {
        return colony.getWorld() instanceof ServerLevel && colony.getRaiderManager().isRaided();
    }

    static Assessment assess(final IColony colony)
    {
        if (!AutopilotConfig.live(colony, AutopilotConfig.EMERGENCY_ENABLED))
        {
            return unavailable(false);
        }
        return dashboardAssessment(colony, true);
    }

    static Assessment dashboardAssessment(final IColony colony, final boolean allowSurvey)
    {
        final boolean raid = activeRaid(colony);
        if (!(colony.getWorld() instanceof ServerLevel level))
        {
            return unavailable(raid);
        }
        final long now = level.getGameTime();
        final boolean authoritative = ProviderMilitary.authoritative(colony);
        final var military = authoritative ? ProviderMilitary.snapshot(colony).filter(MilitaryApi.Snapshot::complete).orElse(null) : null;
        final long revision = military == null ? -1 : military.revision();
        final Cached previous = SURVEYS.get(colony);
        if (previous != null && now >= previous.time() && now - previous.time() < SURVEY_TICKS
              && previous.assessment().raidActive() == raid && previous.authoritative() == authoritative && previous.revision() == revision)
        {
            return previous.assessment();
        }
        final var buildings = colony.getServerBuildingManager().getBuildings().values();
        if (!allowSurvey || !level.isLoaded(colony.getCenter()) || buildings.size() > MAX_BUILDINGS || !TickBudget.has())
        {
            return unavailable(raid);
        }
        TickBudget.spend(24 + buildings.size());

        final Set<BlockPos> covered = new HashSet<>();
        final Map<BlockPos, Site> sites = new HashMap<>();
        final Set<Integer> assigned = new HashSet<>();
        final var effects = colony.getResearchManager().getResearchEffects();
        final boolean needsArrows = effects.getEffectStrength(ResearchConstants.ARCHER_USE_ARROWS) > 0;
        int ready = 0;
        int weapons = 0;
        int availability = 0;
        int towerCount = 0;
        int barracksCount = 0;
        int barracksSeats = 0;
        if (military != null)
        {
            for (final var person : military.personnel())
            {
                if (!person.availableDefender()) { continue; }
                final var citizen = colony.getCitizenManager().getCivilian(person.citizen());
                final var actor = citizen == null || !person.identity().equals(citizen.getUUID()) ? null : citizen.getEntity().orElse(null);
                if (actor == null || !actor.isAlive() || actor.level() != level || !local(colony, level, actor.blockPosition())) { continue; }
                ready++;
                // An old native post anchor cannot cover home while its owner is deployed.
                // Ballista coverage remains the General's verified tactical observation.
                cover(covered, actor.blockPosition());
            }
        }
        for (final IBuilding building : buildings)
        {
            if (building.getBuildingLevel() == 0 || building.isDeconstructed() || !local(colony, level, building.getID()))
            {
                continue;
            }
            final var block = building.getBuildingType().getBuildingBlock();
            if (building instanceof BuildingBarracks && block == ModBlocks.blockHutBarracks)
            {
                barracksCount++;
            }
            if (!(building instanceof AbstractBuildingGuards post)
                  || block != ModBlocks.blockHutGuardTower && block != ModBlocks.blockHutBarracksTower)
            {
                final Asset asset = switch (DistrictPlanning.type(BuiltInRegistries.BLOCK.getKey(block)))
                {
                    case RESIDENTIAL -> block == ModBlocks.blockHutHome ? Asset.RESIDENCE : null;
                    case INDUSTRIAL -> Asset.INDUSTRY;
                    case LOGISTICS -> Asset.LOGISTICS;
                    default -> null;
                };
                if (asset != null)
                {
                    add(sites, building.getID(), asset);
                }
                continue;
            }
            final List<GuardBuildingModule> modules = post.getModulesByType(GuardBuildingModule.class);
            if (block == ModBlocks.blockHutGuardTower)
            {
                towerCount++;
            }
            else
            {
                barracksSeats += modules.stream().mapToInt(GuardBuildingModule::getModuleMax).max().orElse(0);
            }
            if (!GrowthDirector.handHired(post) && modules.stream().anyMatch(module -> autoVacancy(colony, post, module)))
            {
                availability++;
            }
            for (final ICitizenData guard : post.getAllAssignedCitizen())
            {
                if (guard.getWorkBuilding() != post || !nativeFighter(guard) || !assigned.add(guard.getId()))
                {
                    continue;
                }
                if (authoritative) { continue; }
                final var entity = guard.getEntity().orElse(null);
                if (entity == null || !entity.isAlive() || entity.level() != level || !local(colony, level, entity.blockPosition())
                      || guard.isPaused() || guard.getCitizenDiseaseHandler().isSick())
                {
                    continue;
                }
                if (!weaponReady(post, guard, needsArrows))
                {
                    weapons++;
                    continue;
                }
                if (guard.getJob() instanceof JobCavalry cavalry
                      && (cavalry.isMissingMount() || !(level.getEntity(cavalry.getMount()) instanceof CavalryHorseEntity horse && horse.isAlive())))
                {
                    continue;
                }
                ready++;
                final BlockPos anchor = switch (post.getTask())
                {
                    case GuardTaskSetting.PATROL -> post.shallPatrolManually() ? entity.blockPosition() : post.getID();
                    case GuardTaskSetting.GUARD -> post.getGuardPos(entity);
                    default -> null;
                };
                if (anchor != null && local(colony, level, anchor))
                {
                    cover(covered, anchor);
                }
            }
        }

        for (final BlockPos road : ColonyGrounds.get(level).roadSamples(colony.getID(), MAX_APPROACH_ROADS))
        {
            if (local(colony, level, road) && (level.getBlockState(road).is(Blocks.DIRT_PATH) || level.getBlockState(road).is(Blocks.GLOWSTONE)))
            {
                add(sites, road.above(), Asset.APPROACH);
            }
        }
        for (final Direction direction : Direction.Plane.HORIZONTAL)
        {
            final BlockPos frontier = colony.getCenter().relative(direction, Math.min(64, AutopilotConfig.get(colony, AutopilotConfig.SEARCH_RADIUS_BLOCKS)));
            if (local(colony, level, frontier))
            {
                add(sites, frontier.atY(SiteSelector.groundHeight(level, frontier.getX(), frontier.getZ())), Asset.FRONTIER);
            }
        }
        final int recent;
        if (colony.getRaiderManager() instanceof RaidManager raids)
        {
            final var history = raids.getAllRaids();
            recent = (int) history.stream().filter(entry -> entry.raidTime <= now && now - entry.raidTime <= RECENT_RAID_TICKS).count();
            if (recent > 0)
            {
                raids.getLastSpawnPoints().stream().limit(8).filter(point -> local(colony, level, point))
                  .forEach(point -> add(sites, point, Asset.RECENT_RAID));
            }
        }
        else
        {
            recent = 0;
        }
        final List<Site> exposed = sites.values().stream().filter(site -> !readyAt(covered, site.position()))
          .sorted(Comparator.<Site>comparingInt(site -> site.type().priority).reversed()
            .thenComparingDouble(site -> site.position().distSqr(colony.getCenter())).thenComparing(Site::position)).toList();
        final Assessment result = new Assessment(true, raid, recent, assigned.size(), ready, weapons, availability, towerCount, barracksCount,
          barracksSeats, ColonyPlanning.unlocked(colony, ModBlocks.blockHutBarracks, 1), exposed, Set.copyOf(covered), militaryReport(authoritative, military, ready));
        SURVEYS.put(colony, new Cached(now, authoritative, revision, result));
        return result;
    }

    private static List<String> militaryReport(final boolean authoritative, final MilitaryApi.Snapshot military, final int ready)
    {
        if (!authoritative) { return List.of(); }
        if (military == null) { return List.of("Military · the selected authority cannot verify availability; home defense is unconfirmed"); }
        final List<String> lines = new ArrayList<>();
        lines.add("Military · " + ready + " available here, " + military.recallableDefenders() + " recallable, "
          + military.fixedCrews() + " fixed crew, " + military.committed() + " committed; home reserve gap "
          + Math.max(0, military.minimumHomeDefenders() - ready));
        final long readyStations = military.stations().stream().filter(station -> station.readiness() == MilitaryApi.Readiness.READY).count();
        lines.add("Ballista · " + readyStations + " ready of " + military.stations().size() + " recorded stations");
        military.stations().stream().filter(station -> station.readiness() != MilitaryApi.Readiness.READY).limit(2)
          .forEach(station -> lines.add("Ballista · " + station.id() + " · " + station.detail()));
        return List.copyOf(lines);
    }

    private static Assessment unavailable(final boolean raid)
    {
        return new Assessment(false, raid, 0, 0, 0, 0, 0, 0, 0, 0, false, List.of(), Set.of(), List.of());
    }

    private static boolean local(final IColony colony, final ServerLevel level, final BlockPos position)
    {
        return level.isLoaded(position) && IColonyManager.getInstance().getColonyByPosFromWorld(level, position) == colony;
    }

    private static void add(final Map<BlockPos, Site> sites, final BlockPos position, final Asset type)
    {
        sites.merge(position, new Site(position, type), (previous, next) -> next.type().priority > previous.type().priority ? next : previous);
    }

    private static void cover(final Set<BlockPos> covered, final BlockPos anchor)
    {
        for (int x = (anchor.getX() >> 4) - 2; x <= (anchor.getX() >> 4) + 2; x++)
        {
            for (int z = (anchor.getZ() >> 4) - 2; z <= (anchor.getZ() >> 4) + 2; z++)
            {
                covered.add(new BlockPos(x, anchor.getY(), z));
            }
        }
    }

    private static boolean readyAt(final Set<BlockPos> covered, final BlockPos position)
    {
        for (int dy = -COVERAGE_HEIGHT; dy <= COVERAGE_HEIGHT; dy++)
        {
            if (covered.contains(new BlockPos(position.getX() >> 4, position.getY() + dy, position.getZ() >> 4)))
            {
                return true;
            }
        }
        return false;
    }

    static boolean covers(final BlockPos anchor, final BlockPos position)
    {
        return Math.abs(anchor.getY() - position.getY()) <= COVERAGE_HEIGHT && SiteSelector.withinGuardClaim(anchor, position);
    }

    private static boolean autoVacancy(final IColony colony, final IBuilding post, final GuardBuildingModule module)
    {
        final var job = module.getJobEntry().getKey();
        final var research = colony.getResearchManager().getResearchEffects();
        final boolean eligible = job.equals(ModJobs.KNIGHT_ID) || job.equals(ModJobs.ARCHER_ID)
          || job.equals(ModJobs.HUSCARL_ID) && research.getEffectStrength(ResearchConstants.HUSCARL) > 0
          || job.equals(ModJobs.MARKSMAN_ID) && research.getEffectStrength(ResearchConstants.MARKSMAN) > 0
          || job.equals(ModJobs.DRUID_ID) && research.getEffectStrength(DRUID_RESEARCH) > 0;
        final HiringMode mode = module.getHiringMode() == HiringMode.LOCKED ? HiringMode.DEFAULT : module.getHiringMode();
        return eligible && !module.isFull() && BuildingUtils.canAutoHire(post, mode, module.getJobEntry());
    }

    private static boolean nativeFighter(final ICitizenData guard)
    {
        if (guard.getJob() == null)
        {
            return false;
        }
        final Class<?> job = guard.getJob().getClass();
        return job == JobKnight.class || job == JobHuscarl.class || job == JobRanger.class || job == JobMarksman.class || job == JobCavalry.class;
    }

    private static boolean weaponReady(final IBuilding post, final ICitizenData guard, final boolean needsArrows)
    {
        final int maxTier = post.getMaxEquipmentLevel();
        return switch (guard.getJob())
        {
            case JobHuscarl ignored -> GatheringSources.hasEquipment(guard.getInventory(), ModEquipmentTypes.axe.get(), maxTier);
            case JobKnight ignored -> GatheringSources.hasEquipment(guard.getInventory(), ModEquipmentTypes.sword.get(), maxTier);
            case JobRanger ranged -> GatheringSources.hasEquipment(guard.getInventory(), ranged.getEquipmentType(), maxTier)
              && (!needsArrows || hasArrow(guard));
            case JobCavalry ignored -> GatheringSources.hasEquipment(guard.getInventory(), JobCavalry.getWeaponType(), maxTier);
            default -> false;
        };
    }

    private static boolean hasArrow(final ICitizenData guard)
    {
        for (int slot = 0; slot < guard.getInventory().getSlots(); slot++)
        {
            if (guard.getInventory().getStackInSlot(slot).getItem() instanceof ArrowItem)
            {
                return true;
            }
        }
        return false;
    }
}
