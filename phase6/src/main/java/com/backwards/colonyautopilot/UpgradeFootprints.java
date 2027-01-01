// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import com.ldtteam.structurize.api.RotationMirror;
import com.ldtteam.structurize.blueprints.v1.Blueprint;
import com.ldtteam.structurize.storage.StructurePackMeta;
import com.ldtteam.structurize.storage.StructurePacks;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.workorders.WorkOrderType;
import com.minecolonies.api.util.WorldUtil;
import com.minecolonies.api.util.constant.Constants;
import com.minecolonies.core.colony.workorders.WorkOrderDecoration;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

import static com.backwards.colonyautopilot.SiteSelector.Footprint;

/** Reads installed blueprint geometry without changing native buildings, work orders or terrain. */
final class UpgradeFootprints
{
    private static final int MAX_FAMILIES = 512;
    private static final int MAX_PENDING_FAMILIES = 12;
    private static final int MAX_LOADS_PER_TICK = 2;
    private static final int RETRY_TICKS = 6_000;
    private static final int LOAD_TIMEOUT_SECONDS = 20;
    private static final int MAX_SIDE = 192;
    private static final int MAX_BUILDINGS = 512;
    private static final Pattern NUMBERED_BLUEPRINT = Pattern.compile(".+\\D[1-9]\\.blueprint");
    private static final Profile UNAVAILABLE = new Profile(List.of());
    private static final Map<Family, Loading> FAMILIES = new LinkedHashMap<>(32, 0.75f, true);
    private static final Map<IColony, StandingSurvey> SURVEYS = new WeakHashMap<>();
    private static final Map<IColony, ProposalReview> PROPOSALS = new WeakHashMap<>();
    private static WeakReference<MinecraftServer> server = new WeakReference<>(null);
    private static long lastTick;
    private static int starts;

    private UpgradeFootprints() {}

    private record Family(StructurePackMeta pack, String levelOnePath, Block anchor) {}

    private record Loading(long at, CompletableFuture<Profile> future, Profile previous)
    {
        boolean pending()
        {
            return !future.isDone();
        }

        Profile result()
        {
            return future.getNow(previous);
        }
    }

    record Profile(List<Footprint> levels)
    {
        Footprint atLevel(final int level)
        {
            return level > 0 && level <= levels.size() ? levels.get(level - 1) : null;
        }

        boolean hasMissing(final int first, final int last)
        {
            for (int level = first; level <= last; level++)
            {
                if (atLevel(level) == null)
                {
                    return true;
                }
            }
            return false;
        }

        Footprint relative(final Rotation rotation, final Mirror mirror, final int first, final int last)
        {
            Footprint result = null;
            for (int level = first; level <= last; level++)
            {
                result = union(result, atLevel(level));
            }
            // Right-angle rotations and mirrors preserve the union's axis-aligned extents.
            return result == null ? null : rotate(result, rotation, mirror);
        }
    }

    record Proposed(boolean pending, boolean incomplete, Map<Direction, Footprint> relative) {}

    private record ProposalReview(long expires, String message) {}

    private record Standing(IBuilding building, Footprint current, Footprint reserved, boolean pending, boolean incomplete) {}

    private record StandingSurvey(Object nativeBuildings, List<Standing> rows) {}

    static boolean enabled(final IColony colony)
    {
        return AutopilotConfig.live(colony, AutopilotConfig.PLAN_UPGRADE_FOOTPRINTS) || CoordinatedSites.enabled(colony);
    }

    static List<Footprint> existing(final IColony colony)
    {
        return existing(colony, null);
    }

    static List<Footprint> surveyed(final IColony colony)
    {
        final var review = SURVEYS.get(colony);
        return !enabled(colony) || review == null || review.nativeBuildings() != colony.getServerBuildingManager().getBuildings()
          ? List.of() : review.rows().stream().filter(row -> !row.current().equals(row.reserved())).map(Standing::reserved).toList();
    }

    static List<Footprint> existing(final IColony colony, final BlockPos exclude)
    {
        return standing(colony).stream().filter(row -> !row.building().getID().equals(exclude))
          .filter(row -> !row.current().equals(row.reserved())).map(Standing::reserved).toList();
    }

    static boolean awaitingExisting(final IColony colony)
    {
        return standing(colony).stream().anyMatch(Standing::pending);
    }

    private static List<Standing> standing(final IColony colony)
    {
        if (!enabled(colony) || !(colony.getWorld() instanceof ServerLevel level))
        {
            return List.of();
        }
        prepareTick(level.getServer());
        final var buildings = colony.getServerBuildingManager().getBuildings();
        if (buildings.size() > MAX_BUILDINGS)
        {
            return List.of();
        }
        final StandingSurvey cached = SURVEYS.get(colony);
        if (cached != null && cached.nativeBuildings() == buildings)
        {
            return cached.rows();
        }
        final List<Standing> result = new ArrayList<>();
        for (final IBuilding building : buildings.values())
        {
            final int first = Math.max(1, building.getBuildingLevel());
            final int last = building.getMaxBuildingLevel();
            if (!building.isDeconstructed() && first < last)
            {
                final Footprint base = SiteSelector.boxOf(building);
                final Profile profile = profile(level, building.getStructurePack(), building.getBlueprintPath(),
                  building.getBuildingType().getBuildingBlock());
                final RotationMirror rotation = orientation(building, level);
                final boolean pending = profile == null;
                final Footprint extra = pending || rotation == null ? null : profile.relative(rotation.rotation(), rotation.mirror(), first, last);
                result.add(new Standing(building, base, union(base, translate(extra, building.getID())), pending,
                  !pending && (rotation == null || profile.hasMissing(first + 1, last))));
            }
        }
        SURVEYS.put(colony, new StandingSurvey(buildings, result));
        return result;
    }

    static List<String> status(final IColony colony)
    {
        if (!enabled(colony))
        {
            return List.of();
        }
        if (colony.getServerBuildingManager().getBuildings().size() > MAX_BUILDINGS)
        {
            return List.of("Upgrade footprints · building review exceeds " + MAX_BUILDINGS + " huts; using registered footprints");
        }
        final var rows = standing(colony);
        final long expanded = rows.stream().filter(row -> !row.current().equals(row.reserved())).count();
        final long pending = rows.stream().filter(Standing::pending).count();
        final long missing = rows.stream().filter(Standing::incomplete).count();
        final List<String> details = new ArrayList<>();
        details.add("Upgrade footprints · " + expanded + " expanded, " + pending + " awaiting blueprint review, " + missing
          + " with missing upgrade data");
        rows.stream().filter(Standing::incomplete).limit(2).forEach(row -> details.add(SiteSelector.plainName(row.building())
          + " at " + row.building().getID().toShortString() + " retains its registered and available upgrade footprints"));
        final ProposalReview prospect = PROPOSALS.get(colony);
        if (prospect != null && colony.getWorld() instanceof ServerLevel level && prospect.expires() > level.getGameTime())
        {
            details.add(prospect.message());
        }
        return List.copyOf(details);
    }

    static Proposed proposed(final IColony colony, final String pack, final String levelOnePath, final Block hut,
      final Map<Direction, RotationMirror> rotations)
    {
        if (!enabled(colony) || !(colony.getWorld() instanceof ServerLevel level))
        {
            return new Proposed(false, false, Map.of());
        }
        final Profile profile = profile(level, pack, levelOnePath, hut);
        if (profile == null)
        {
            return new Proposed(true, false, Map.of());
        }
        final Map<Direction, Footprint> result = new EnumMap<>(Direction.class);
        rotations.forEach((direction, rotation) -> {
            final Footprint relative = profile.relative(rotation.rotation(), rotation.mirror(), 1, Constants.MAX_BUILDING_LEVEL);
            if (relative != null)
            {
                result.put(direction, relative);
            }
        });
        return new Proposed(false, profile.hasMissing(2, Constants.MAX_BUILDING_LEVEL), Map.copyOf(result));
    }

    static void reviewProposal(final IColony colony, final ServerLevel level, final String name, final Proposed proposed,
      final boolean waiting)
    {
        if (!enabled(colony))
        {
            PROPOSALS.remove(colony);
        }
        else if (waiting || proposed.incomplete())
        {
            final String reason = waiting ? "awaits upgrade footprint review" : "has incomplete upgrade blueprints; using the available bounds";
            PROPOSALS.put(colony, new ProposalReview(level.getGameTime() + 1_200, "Upgrade footprints · " + name + " " + reason));
        }
        else
        {
            PROPOSALS.remove(colony);
        }
    }

    static String upgradeHold(final IColony colony, final IBuilding building)
    {
        return reviewUpgrade(colony, building).hold();
    }

    record UpgradeReview(String hold, SpatialCommitments.Plan replacement) {}

    static UpgradeReview reviewUpgrade(final IColony colony, final IBuilding building)
    {
        final boolean enabled = enabled(colony);
        final var pinnedRoads = DashboardSiteSettings.pinnedRoadFootprints(colony);
        if ((!enabled && pinnedRoads.isEmpty()) || !(colony.getWorld() instanceof ServerLevel level)
              || building.getBuildingLevel() >= building.getMaxBuildingLevel())
        {
            return new UpgradeReview(null, null);
        }
        final int target = building.getBuildingLevel() + 1;
        final Profile profile = profile(level, building.getStructurePack(), building.getBlueprintPath(),
          building.getBuildingType().getBuildingBlock());
        final RotationMirror rotation = orientation(building, level);
        if (profile == null)
        {
            return new UpgradeReview("awaiting level " + target + " upgrade footprint", null);
        }
        if (profile.atLevel(target) == null || rotation == null)
        {
            return new UpgradeReview("cannot verify the level " + target + " blueprint footprint", null);
        }
        final BlockPos anchor = building.getID();
        final Footprint planned = translate(profile.relative(rotation.rotation(), rotation.mirror(), target, target), anchor);
        if (pinnedRoads.stream().anyMatch(road -> overlaps(road, planned)))
        {
            return new UpgradeReview("level " + target + " overlaps a player-pinned road", null);
        }
        if (!enabled) { return new UpgradeReview(null, null); }
        if (!insideClaim(level, colony, anchor, planned))
        {
            return new UpgradeReview("level " + target + " would extend outside loaded colony claims", null);
        }
        if (ProtectedZones.footprintsFor(colony).stream().anyMatch(zone -> overlaps(zone, planned)))
        {
            return new UpgradeReview("level " + target + " overlaps a protected zone", null);
        }
        final Footprint current = SiteSelector.boxOf(building);
        for (final IBuilding neighbor : colony.getServerBuildingManager().getBuildings().values())
        {
            if (neighbor != building && !neighbor.isDeconstructed() && overlaps(SiteSelector.boxOf(neighbor), planned))
            {
                final Footprint other = SiteSelector.boxOf(neighbor);
                final boolean linked = anchor.equals(neighbor.getParent()) || neighbor.getID().equals(building.getParent());
                if (!linked || extensionsIntersect(planned, current, other))
                {
                    return new UpgradeReview("level " + target + " overlaps " + SiteSelector.plainName(neighbor) + " at " + neighbor.getID().toShortString(), null);
                }
            }
        }
        if (standing(colony).stream().anyMatch(row -> row.building() != building && !row.current().equals(row.reserved())
              && extensionsIntersect(planned, current, row.reserved())))
        {
            return new UpgradeReview("level " + target + " overlaps a neighbor's upgrade reservation", null);
        }
        final String obstacle = growthObstacle(colony, level, planned, current, anchor);
        if (obstacle != null) { return new UpgradeReview("level " + target + " extends into " + obstacle, null); }
        if (building.getBuildingLevel() > 0 && !contains(current, planned) && CoordinatedSites.ownCorridors(colony, anchor).stream()
              .anyMatch(area -> extensionsIntersect(planned, current, area)))
        {
            return SpatialUpgradeAccess.review(colony, level, building, planned);
        }
        return new UpgradeReview(CoordinatedSites.workHold(colony, building), null);
    }

    static String addonRegionHold(final IColony colony, final IBuilding building, final com.backwards.colonyautopilot.api.AddonApi.Region region)
    {
        if (region == null) { return null; }
        if (!(colony.getWorld() instanceof ServerLevel level)) { return "Native upgrade territory is unavailable"; }
        final Profile profile = profile(level, building.getStructurePack(), building.getBlueprintPath(), building.getBuildingType().getBuildingBlock());
        final var rotation = orientation(building, level);
        final int target = building.getBuildingLevel() + 1;
        if (profile == null || profile.atLevel(target) == null || rotation == null)
        {
            return "Awaiting a verifiable native upgrade footprint";
        }
        final var anchor = building.getID();
        final var bounds = translate(profile.relative(rotation.rotation(), rotation.mirror(), target, target), anchor);
        if (bounds.minX() < region.min().getX() || bounds.minZ() < region.min().getZ()
              || bounds.maxX() > region.max().getX() || bounds.maxZ() > region.max().getZ())
        {
            return "The native upgrade footprint extends outside the territory";
        }
        // The footprint cache currently reports horizontal extents. Require a full-height claim for an upgrade.
        return region.min().getY() <= level.getMinBuildHeight() && region.max().getY() >= level.getMaxBuildHeight() - 1
          ? null : "A territory-limited upgrade needs the full world height to validate vertical clearance";
    }

    private static String growthObstacle(final IColony colony, final ServerLevel level, final Footprint planned, final Footprint current,
      final BlockPos anchor)
    {
        if (contains(current, planned))
        {
            return null;
        }
        if (colony.getServerBuildingManager().getBuildingExtensions(extension -> true).stream()
              .map(SiteSelector::extensionFootprint).anyMatch(area -> extensionsIntersect(planned, current, area)))
        {
            return "a registered field or building extension";
        }
        final ColonyGrounds grounds = ColonyGrounds.get(level);
        if (grounds.decorations(colony.getID()).values().stream().filter(box -> box.length >= 4)
              .map(box -> new Footprint(box[0], box[1], box[2], box[3]))
              .anyMatch(area -> extensionsIntersect(planned, current, area)))
        {
            return "a tracked decoration";
        }
        for (final WorkOrderDecoration order : colony.getWorkManager().getWorkOrdersOfType(WorkOrderDecoration.class))
        {
            if (order.getWorkOrderType() == WorkOrderType.REMOVE)
            {
                continue;
            }
            final var bounds = order.getBoundingBox();
            final BlockPos location = order.getLocation();
            final Footprint site = bounds == null || bounds.getXsize() == 0 || bounds.getZsize() == 0
              ? new Footprint(location.getX() - 8, location.getZ() - 8, location.getX() + 8, location.getZ() + 8)
              : new Footprint((int) Math.floor(bounds.minX), (int) Math.floor(bounds.minZ),
                (int) Math.ceil(bounds.maxX) - 1, (int) Math.ceil(bounds.maxZ) - 1);
            if (extensionsIntersect(planned, current, site))
            {
                return "an active native decoration worksite";
            }
        }
        if (CoordinatedSites.protectedCorridors(colony, anchor).stream().anyMatch(area -> extensionsIntersect(planned, current, area)))
        {
            return "a reserved coordinated access corridor";
        }
        return null;
    }

    private static boolean extensionsIntersect(final Footprint next, final Footprint current, final Footprint other)
    {
        if (!overlaps(next, other))
        {
            return false;
        }
        return Math.max(next.minX(), other.minX()) < current.minX() || Math.max(next.minZ(), other.minZ()) < current.minZ()
          || Math.min(next.maxX(), other.maxX()) > current.maxX() || Math.min(next.maxZ(), other.maxZ()) > current.maxZ();
    }

    private static RotationMirror orientation(final IBuilding building, final ServerLevel level)
    {
        final var tile = level.isLoaded(building.getID()) ? building.getTileEntity() : null;
        return tile == null ? building.getRotationMirror() : tile.getRotationMirror();
    }

    static boolean insideClaim(final ServerLevel level, final IColony colony, final BlockPos anchor, final Footprint box)
    {
        for (int cx = box.minX() >> 4; cx <= box.maxX() >> 4; cx++)
        {
            for (int cz = box.minZ() >> 4; cz <= box.maxZ() >> 4; cz++)
            {
                if (!WorldUtil.isChunkLoaded(level, cx, cz)
                      || IColonyManager.getInstance().getColonyByPosFromWorld(level,
                        new BlockPos(cx << 4, anchor.getY(), cz << 4)) != colony)
                {
                    return false;
                }
            }
        }
        return true;
    }

    private static Profile profile(final ServerLevel level, final String pack, final String path, final Block anchor)
    {
        final StructurePackMeta meta = pack == null || pack.isBlank() ? null : StructurePacks.getStructurePack(pack);
        final String familyPath = familyPath(path);
        if (meta == null || meta.isDisabled() || familyPath == null)
        {
            return UNAVAILABLE;
        }
        final long now = prepareTick(level.getServer());
        final var key = new Family(meta, familyPath, anchor);
        final Loading known = FAMILIES.get(key);
        if (known != null && (known.pending() || now - known.at() < RETRY_TICKS))
        {
            return known.result();
        }
        if (starts >= MAX_LOADS_PER_TICK || FAMILIES.values().stream().filter(Loading::pending).count() >= MAX_PENDING_FAMILIES)
        {
            return known == null ? null : known.result();
        }
        if (known == null && FAMILIES.size() >= MAX_FAMILIES && !evict())
        {
            return null;
        }
        final List<CompletableFuture<Footprint>> loads = new ArrayList<>();
        for (int target = 1; target <= Constants.MAX_BUILDING_LEVEL; target++)
        {
            final String upgraded = DamageWatch.pathForLevel(familyPath, target);
            loads.add(StructurePacks.getBlueprintFuture(meta.getName(), upgraded, true, level.registryAccess())
              .handle((blueprint, failure) -> failure == null ? geometry(blueprint, anchor) : null)
              .exceptionally(failure -> null));
        }
        final Profile previous = known == null ? null : known.result();
        final CompletableFuture<Profile> result = CompletableFuture.allOf(loads.toArray(CompletableFuture<?>[]::new))
          .thenApply(ignored -> new Profile(loads.stream().map(future -> future.getNow(null)).toList()))
          .completeOnTimeout(previous == null ? UNAVAILABLE : previous, LOAD_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        FAMILIES.put(key, new Loading(now, result, previous));
        starts++;
        return previous;
    }

    private static long prepareTick(final MinecraftServer current)
    {
        final long now = current.getTickCount();
        if (server.get() != current)
        {
            FAMILIES.clear();
            PROPOSALS.clear();
            server = new WeakReference<>(current);
            lastTick = Long.MIN_VALUE;
        }
        if (lastTick != now)
        {
            SURVEYS.clear();
            lastTick = now;
            starts = 0;
        }
        return now;
    }

    private static boolean evict()
    {
        final Iterator<Loading> rows = FAMILIES.values().iterator();
        while (rows.hasNext())
        {
            if (!rows.next().pending())
            {
                rows.remove();
                return true;
            }
        }
        return false;
    }

    static String familyPath(final String input)
    {
        if (input == null)
        {
            return null;
        }
        final String normalized = input.replace('\\', '/');
        int first = 0;
        while (first < normalized.length() && normalized.charAt(first) == '/')
        {
            first++;
        }
        final String path = normalized.substring(first);
        if (path.contains(":") || path.startsWith("../") || path.contains("/../")
              || !NUMBERED_BLUEPRINT.matcher(path).matches())
        {
            return null;
        }
        return path.endsWith("1.blueprint") ? path : DamageWatch.pathForLevel(path, 1);
    }

    private static Footprint geometry(final Blueprint blueprint, final Block hut)
    {
        if (blueprint == null || blueprint.getSizeX() < 1 || blueprint.getSizeX() > MAX_SIDE
              || blueprint.getSizeZ() < 1 || blueprint.getSizeZ() > MAX_SIDE)
        {
            return null;
        }
        final BlockPos anchor = blueprint.getPrimaryBlockOffset();
        if (!blueprint.getBlockState(anchor).is(hut))
        {
            return null;
        }
        return new Footprint(-anchor.getX(), -anchor.getZ(), blueprint.getSizeX() - 1 - anchor.getX(),
          blueprint.getSizeZ() - 1 - anchor.getZ());
    }

    static Footprint rotate(final Footprint box, final Rotation rotation, final Mirror mirror)
    {
        // Translation used by the rotated blueprint cancels out when both positions are measured from its hut anchor.
        final BlockPos first = StructureTemplate.transform(new BlockPos(box.minX(), 0, box.minZ()), mirror, rotation, BlockPos.ZERO);
        final BlockPos last = StructureTemplate.transform(new BlockPos(box.maxX(), 0, box.maxZ()), mirror, rotation, BlockPos.ZERO);
        return new Footprint(Math.min(first.getX(), last.getX()), Math.min(first.getZ(), last.getZ()),
          Math.max(first.getX(), last.getX()), Math.max(first.getZ(), last.getZ()));
    }

    static Footprint translate(final Footprint box, final BlockPos anchor)
    {
        return box == null ? null : new Footprint(anchor.getX() + box.minX(), anchor.getZ() + box.minZ(),
          anchor.getX() + box.maxX(), anchor.getZ() + box.maxZ());
    }

    private static Footprint union(final Footprint first, final Footprint second)
    {
        if (first == null || second == null)
        {
            return first == null ? second : first;
        }
        return new Footprint(Math.min(first.minX(), second.minX()), Math.min(first.minZ(), second.minZ()),
          Math.max(first.maxX(), second.maxX()), Math.max(first.maxZ(), second.maxZ()));
    }

    private static boolean overlaps(final Footprint first, final Footprint second)
    {
        return first.intersects(second.minX(), second.minZ(), second.maxX(), second.maxZ());
    }

    private static boolean contains(final Footprint outer, final Footprint inner)
    {
        return inner.minX() >= outer.minX() && inner.minZ() >= outer.minZ()
          && inner.maxX() <= outer.maxX() && inner.maxZ() <= outer.maxZ();
    }
}
