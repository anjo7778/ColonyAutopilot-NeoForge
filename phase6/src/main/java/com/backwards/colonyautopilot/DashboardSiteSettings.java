// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import com.minecolonies.api.colony.IColony;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.LongTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/** Colony-owned site controls applied before new Autopilot work is admitted. */
final class DashboardSiteSettings extends SavedData
{
    private static final String FILE = "colonyautopilot_dashboard_sites";
    private static final int MAX_BUILDINGS = 256;
    private static final int MAX_PLOTS = 32;
    private static final int MAX_REJECTED_PLOTS = 128;
    private static final int MAX_ROAD_PINS = 32;
    private static final int MAX_PIN_LENGTH = 32;
    private static final Factory<DashboardSiteSettings> FACTORY = new Factory<>(DashboardSiteSettings::new, DashboardSiteSettings::load, null);
    private final Map<Integer, Sites> colonies = new HashMap<>();

    private record Sites(Map<BlockPos, ResourceLocation> protectedHuts, Map<ResourceLocation, BlockPos> plots,
                         Set<Long> rejected, Set<RoadPin> roadPins)
    {
        private Sites() { this(new LinkedHashMap<>(), new LinkedHashMap<>(), new LinkedHashSet<>(), new LinkedHashSet<>()); }

        private boolean empty() { return protectedHuts.isEmpty() && plots.isEmpty() && rejected.isEmpty() && roadPins.isEmpty(); }
    }

    record RoadPin(BlockPos first, BlockPos last)
    {
        SiteSelector.Footprint footprint()
        {
            return new SiteSelector.Footprint(first.getX(), first.getZ(), last.getX(), last.getZ());
        }

        boolean covers(final int x, final int z)
        {
            return x >= first.getX() && x <= last.getX() && z >= first.getZ() && z <= last.getZ();
        }

        private static RoadPin from(final BlockPos a, final BlockPos b)
        {
            final long dx = (long) a.getX() - b.getX(), dz = (long) a.getZ() - b.getZ();
            final long length = Math.abs(dx) + Math.abs(dz) + 1;
            if (a.getY() != b.getY() || dx != 0 && dz != 0 || length < 2 || length > MAX_PIN_LENGTH) { return null; }
            return dx > 0 || dz > 0 ? new RoadPin(b.immutable(), a.immutable()) : new RoadPin(a.immutable(), b.immutable());
        }
    }

    private static DashboardSiteSettings find(final ServerLevel level)
    {
        return level.getDataStorage().get(FACTORY, FILE);
    }

    private static DashboardSiteSettings get(final ServerLevel level)
    {
        return level.getDataStorage().computeIfAbsent(FACTORY, FILE);
    }

    private static Sites find(final IColony colony)
    {
        final var data = colony.getWorld() instanceof ServerLevel level ? find(level) : null;
        return data == null ? null : data.colonies.get(colony.getID());
    }

    static boolean protectedBuilding(final IColony colony, final BlockPos pos)
    {
        final var sites = find(colony);
        final var type = sites == null ? null : sites.protectedHuts().get(pos);
        if (type == null)
        {
            return false;
        }
        final var building = colony.getServerBuildingManager().getBuilding(pos);
        return building != null && type.equals(ColonyPlanning.id(building.getBuildingType().getBuildingBlock()));
    }

    static boolean setBuilding(final IColony colony, final BlockPos pos, final ResourceLocation hut, final boolean shield)
    {
        if (!(colony.getWorld() instanceof ServerLevel level))
        {
            return false;
        }
        return update(get(level), colony.getID(), Sites::protectedHuts, pos.immutable(), shield ? hut : null, MAX_BUILDINGS);
    }

    static BlockPos preferred(final IColony colony, final ResourceLocation hut)
    {
        final var sites = find(colony);
        return sites == null ? null : sites.plots().get(hut);
    }

    static Map<ResourceLocation, BlockPos> plots(final IColony colony)
    {
        final var sites = find(colony);
        return sites == null ? Map.of() : Map.copyOf(sites.plots());
    }

    static boolean setPlot(final IColony colony, final ResourceLocation hut, final BlockPos pos)
    {
        if (!(colony.getWorld() instanceof ServerLevel level))
        {
            return false;
        }
        return update(get(level), colony.getID(), Sites::plots, hut, pos == null ? null : pos.immutable(), MAX_PLOTS);
    }

    static boolean rejectedPlot(final IColony colony, final BlockPos pos)
    {
        return rejectedColumns(colony).contains(ChunkPos.asLong(pos.getX(), pos.getZ()));
    }

    static Set<Long> rejectedColumns(final IColony colony)
    {
        final var sites = find(colony);
        return sites == null ? Set.of() : sites.rejected();
    }

    static List<BlockPos> rejectedPlots(final IColony colony)
    {
        return rejectedColumns(colony).stream().map(column -> new BlockPos(ChunkPos.getX(column), colony.getCenter().getY(),
          ChunkPos.getZ(column))).toList();
    }

    static String changePlotRejection(final IColony colony, final BlockPos pos, final boolean reject)
    {
        if (!(colony.getWorld() instanceof ServerLevel level) || !level.getServer().isSameThread())
        {
            return "Plot restrictions can be changed only on the colony server.";
        }
        if (reject && (level.isOutsideBuildHeight(pos) || !DistrictPlanning.claimedAnchor(colony, level, pos)))
        {
            return "Choose a loaded plot in this colony's claims.";
        }
        if (reject && (colony.getServerBuildingManager().getBuildings().keySet().stream().anyMatch(hut -> AddonRuntime.sameColumn(hut, pos))
              || GrowthDirector.hasPreparedPlot(colony, pos)))
        {
            return "This column already belongs to a hut or a site undergoing preparation.";
        }
        final var data = reject ? get(level) : find(level);
        final var sites = data == null ? null : reject ? data.colonies.computeIfAbsent(colony.getID(), ignored -> new Sites())
          : data.colonies.get(colony.getID());
        final long column = ChunkPos.asLong(pos.getX(), pos.getZ());
        if (reject)
        {
            if (sites.rejected().contains(column)) { return "This plot column is already rejected."; }
            if (sites.rejected().size() >= MAX_REJECTED_PLOTS) { return "The rejected plot list is full."; }
            sites.rejected().add(column);
        }
        else
        {
            if (sites == null || !sites.rejected().remove(column)) { return "This plot column is not rejected."; }
            if (sites.empty()) { data.colonies.remove(colony.getID()); }
        }
        data.setDirty();
        GrowthDirector.playerPlotRejectionChanged(colony, pos);
        ColonyDashboard.invalidate(colony);
        return null;
    }

    static List<RoadPin> pinnedRoads(final IColony colony)
    {
        final var sites = find(colony);
        return sites == null ? List.of() : List.copyOf(sites.roadPins());
    }

    static List<SiteSelector.Footprint> pinnedRoadFootprints(final IColony colony)
    {
        return pinnedRoads(colony).stream().map(RoadPin::footprint).toList();
    }

    static boolean pinnedRoadColumn(final IColony colony, final BlockPos at)
    {
        final var sites = find(colony);
        return sites != null && sites.roadPins().stream().anyMatch(pin -> pin.covers(at.getX(), at.getZ()));
    }

    static String changeRoadPin(final IColony colony, final BlockPos firstFloor, final BlockPos lastFloor, final boolean pin)
    {
        if (!(colony.getWorld() instanceof ServerLevel level) || !level.getServer().isSameThread())
        {
            return "Road pins can be changed only on the colony server.";
        }
        final var road = RoadPin.from(firstFloor, lastFloor);
        if (road == null) { return "Choose two road floor blocks on the same straight, level segment of 2 to 32 blocks."; }
        if (pin)
        {
            final var zones = ProtectedZones.footprintsFor(colony);
            for (final BlockPos floor : BlockPos.betweenClosed(road.first(), road.last()))
            {
                if (level.isOutsideBuildHeight(floor) || !CoordinatedSites.usableRoad(level, colony, floor.above())
                      || zones.stream().anyMatch(zone -> zone.intersects(floor.getX(), floor.getZ(), floor.getX(), floor.getZ())))
                {
                    return "The whole segment must be a loaded, walkable road in this colony outside protected areas.";
                }
            }
        }
        final var data = pin ? get(level) : find(level);
        final var sites = data == null ? null : pin ? data.colonies.computeIfAbsent(colony.getID(), ignored -> new Sites())
          : data.colonies.get(colony.getID());
        if (pin)
        {
            if (sites.roadPins().contains(road)) { return "This road segment is already pinned."; }
            if (sites.roadPins().size() >= MAX_ROAD_PINS) { return "The road pin list is full."; }
            sites.roadPins().add(road);
        }
        else
        {
            if (sites == null || !sites.roadPins().remove(road)) { return "This exact road segment is not pinned."; }
            if (sites.empty()) { data.colonies.remove(colony.getID()); }
        }
        data.setDirty();
        GrowthDirector.playerPlotRejectionChanged(colony, firstFloor);
        ColonyDashboard.invalidate(colony);
        return null;
    }

    static void forget(final IColony colony)
    {
        final var data = colony.getWorld() instanceof ServerLevel level ? find(level) : null;
        if (data != null && data.colonies.remove(colony.getID()) != null)
        {
            data.setDirty();
        }
    }

    static void forgetBuilding(final IColony colony, final BlockPos pos)
    {
        final var data = colony.getWorld() instanceof ServerLevel level ? find(level) : null;
        if (data != null)
        {
            update(data, colony.getID(), Sites::protectedHuts, pos, null, MAX_BUILDINGS);
        }
    }

    private static <K, V> boolean update(final DashboardSiteSettings data, final int id, final Function<Sites, Map<K, V>> table,
      final K key, final V value, final int limit)
    {
        final Sites sites = value == null ? data.colonies.get(id) : data.colonies.computeIfAbsent(id, ignored -> new Sites());
        if (sites == null)
        {
            return false;
        }
        final var map = table.apply(sites);
        if (value == null)
        {
            if (map.remove(key) == null)
            {
                return false;
            }
            if (sites.empty())
            {
                data.colonies.remove(id);
            }
            data.setDirty();
        }
        else
        {
            if (map.size() >= limit && !map.containsKey(key))
            {
                return false;
            }
            if (!value.equals(map.put(key, value)))
            {
                data.setDirty();
            }
        }
        return true;
    }

    private static DashboardSiteSettings load(final CompoundTag root, final HolderLookup.Provider registries)
    {
        final var data = new DashboardSiteSettings();
        for (final Tag raw : root.getList("colonies", Tag.TAG_COMPOUND))
        {
            final var row = (CompoundTag) raw;
            final int id = row.getInt("id");
            if (id <= 0)
            {
                continue;
            }
            final var sites = new Sites();
            loadSites(row, "buildings", MAX_BUILDINGS, sites.protectedHuts()::putIfAbsent);
            loadSites(row, "plots", MAX_PLOTS, (pos, hut) -> sites.plots().putIfAbsent(hut, pos));
            row.getList("rejected", Tag.TAG_LONG).stream().limit(MAX_REJECTED_PLOTS).map(LongTag.class::cast)
              .forEach(column -> sites.rejected().add(column.getAsLong()));
            row.getList("roadPins", Tag.TAG_COMPOUND).stream().limit(MAX_ROAD_PINS).map(CompoundTag.class::cast)
              .filter(pin -> pin.contains("first", Tag.TAG_LONG) && pin.contains("last", Tag.TAG_LONG)).forEach(pin -> {
                  final var road = RoadPin.from(BlockPos.of(pin.getLong("first")), BlockPos.of(pin.getLong("last")));
                  if (road != null) { sites.roadPins().add(road); }
              });
            if (!sites.empty())
            {
                data.colonies.put(id, sites);
            }
        }
        return data;
    }

    private static void loadSites(final CompoundTag row, final String key, final int limit,
      final java.util.function.BiConsumer<BlockPos, ResourceLocation> receive)
    {
        row.getList(key, Tag.TAG_COMPOUND).stream().limit(limit).map(CompoundTag.class::cast).forEach(site -> {
            final var hut = ResourceLocation.tryParse(site.getString("hut"));
            if (hut != null && site.contains("pos", Tag.TAG_LONG))
            {
                receive.accept(BlockPos.of(site.getLong("pos")), hut);
            }
        });
    }

    @Override
    public CompoundTag save(final CompoundTag root, final HolderLookup.Provider registries)
    {
        final var entries = new ListTag();
        colonies.forEach((id, sites) -> {
            final var row = new CompoundTag();
            row.putInt("id", id);
            final var buildings = new ListTag();
            sites.protectedHuts().forEach((pos, hut) -> buildings.add(saveSite(pos, hut)));
            row.put("buildings", buildings);
            final var plots = new ListTag();
            sites.plots().forEach((hut, pos) -> plots.add(saveSite(pos, hut)));
            row.put("plots", plots);
            if (!sites.rejected().isEmpty())
            {
                final var rejected = new ListTag();
                sites.rejected().forEach(column -> rejected.add(LongTag.valueOf(column)));
                row.put("rejected", rejected);
            }
            if (!sites.roadPins().isEmpty())
            {
                final var pins = new ListTag();
                sites.roadPins().forEach(pin -> {
                    final var saved = new CompoundTag();
                    saved.putLong("first", pin.first().asLong());
                    saved.putLong("last", pin.last().asLong());
                    pins.add(saved);
                });
                row.put("roadPins", pins);
            }
            entries.add(row);
        });
        root.put("colonies", entries);
        return root;
    }

    private static CompoundTag saveSite(final BlockPos pos, final ResourceLocation hut)
    {
        final var entry = new CompoundTag();
        entry.putLong("pos", pos.asLong());
        entry.putString("hut", hut.toString());
        return entry;
    }
}
