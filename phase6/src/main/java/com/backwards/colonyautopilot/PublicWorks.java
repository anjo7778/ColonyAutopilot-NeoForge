// Colony Autopilot - created by Backwards - https://www.curseforge.com/members/backwards/projects - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import com.ldtteam.structurize.api.RotationMirror;
import com.ldtteam.structurize.blueprints.v1.Blueprint;
import com.ldtteam.structurize.blueprints.v1.BlueprintUtil;
import com.ldtteam.structurize.storage.StructurePacks;
import com.ldtteam.structurize.util.BlockUtils;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.permissions.Action;
import com.minecolonies.api.colony.workorders.IBuilderWorkOrder;
import com.minecolonies.api.colony.workorders.WorkOrderType;
import com.minecolonies.api.items.component.ColonyId;
import com.minecolonies.core.blocks.BlockDecorationController;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingBuilder;
import com.minecolonies.core.colony.workorders.WorkOrderDecoration;
import com.minecolonies.core.tileentities.TileEntityDecorationController;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.TorchBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.AABB;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

public final class PublicWorks
{
    private static final String LABEL = "Autopilot public works ";
    private static final String AUTOMATIC_LABEL = LABEL + "automatic repair ";
    private static final String CONNECTOR_LABEL = LABEL + "automatic connector ";
    private static final String WATER_BRIDGE_LABEL = LABEL + "water bridge ";
    private static final String COORDINATED_CROSSING_LABEL = WATER_BRIDGE_LABEL + "coordinated access ";
    private static final String COORDINATED_BRIDGE_PACK = "Urban Savanna";
    private static final String COORDINATED_BRIDGE_PATH = "infrastructure/bridge/straight1.blueprint";
    private static final int MAX_CROSSING_APPROACH = 26;
    private static final String CORRIDOR_LABEL = LABEL + "prepared corridor ";
    private static final String ARTILLERY_PACK = "Colony Overhaul - Artillery";
    private static final Set<String> ARTILLERY_PATHS = Set.of("infrastructure/artillery/oak1.blueprint",
      "infrastructure/artillery/spruce1.blueprint", "infrastructure/artillery/dark_oak1.blueprint");
    private static final int MAX_VOLUME = 2_048;
    private static final int MAX_AUTOMATIC_VOLUME = 256;
    private static final int ROAD_REVIEW_INTERVAL = 100;
    private static final int NETWORK_REVIEW_INTERVAL = 240;
    private static final int MAX_NETWORK_SITES = 32;
    private static final int SHORT_ROAD_LENGTH = 7;
    private static final int MAX_CONNECTION_PLACEMENTS = 4;
    private static final int CONNECTION_REVIEW_INTERVAL = 120;
    private static final int MAX_WIDTH = 32;
    private static final int MAX_HEIGHT = 24;
    private static final TagKey<Block> DANGEROUS = TagKey.create(Registries.BLOCK, ResourceLocation.fromNamespaceAndPath("minecolonies", "dangerousblocks"));
    private static final Pattern INFRASTRUCTURE_PATH = Pattern.compile("infrastructure/(roads|bridges?|stairs|subway|narrow|connectors|intersections|corridors|tunnels?)/(?:[a-zA-Z0-9_-]+/)*[a-zA-Z0-9_-]+\\.blueprint");
    private static final Pattern ROAD_TIER = Pattern.compile("(.+[^0-9])([1-8])\\.blueprint");
    private static final ResourceLocation ORNAMENT_TEXTURE = ResourceLocation.fromNamespaceAndPath("domum_ornamentum", "materially_retexturable");
    private static final Map<ColonyId, String> AUTOMATIC_HOLDS = new HashMap<>();
    private static final Map<ColonyId, String> CONNECTOR_HOLDS = new HashMap<>();
    private static final Map<ColonyId, String> BRIDGE_HOLDS = new HashMap<>();
    private static final Map<ColonyId, String> CORRIDOR_HOLDS = new HashMap<>();
    private final GrowthDirector growth;
    private final Set<ColonyId> approvals = new HashSet<>();
    private final Map<ColonyId, MaintenanceReview> maintenance = new HashMap<>();
    private final Map<ColonyId, NetworkReview> networks = new HashMap<>();
    private final Map<ColonyId, WallReview> walls = new HashMap<>();

    private static final class WallReview {
        List<FirstWall.Piece> pieces=List.of();
        BlockPos origin;
        String pack;
        int distance;
        int cursor;
        final java.util.Set<FirstWall.Piece> recorded=new java.util.HashSet<>();
        long next;
        CompletableFuture<Blueprint> future;
        String status="waiting for the first survey";
    }

    private record NetworkDesign(BlockPos anchor, PublicWorksSites.Design design, CompletableFuture<Blueprint> future)
    {
    }

    private static final class NetworkReview
    {
        long next;
        boolean capped;
        List<NetworkDesign> pending = List.of();
        Map<Integer, CompletableFuture<Blueprint>> connectors = Map.of();
        int connectionCandidate;
        int loadedPieces;
        int groups;
        int nearestGap;
        boolean surveyed;
        String connectionStatus = "waiting for the first road review";
        String status = "waiting for the first road review";
    }

    private static final class MaintenanceReview
    {
        private BlockPos previousAnchor;
        private BlockPos pendingAnchor;
        private long nextInspection;
        private PublicWorksSites.Design design;
        private CompletableFuture<Blueprint> future;
        private String status = "waiting for the first road inspection";
        private BlockPos damagedRoad;
        private long damageObserved;

        void pending(final BlockPos anchor, final PublicWorksSites.Design design, final ServerLevel level)
        {
            pendingAnchor = anchor;
            this.design = design;
            future = StructurePacks.getBlueprintFuture(design.pack(), design.path(), level.registryAccess()).orTimeout(10, TimeUnit.SECONDS);
            status = "reading the road design at " + anchor.toShortString();
        }

        void finish(final String outcome)
        {
            pendingAnchor = null;
            design = null;
            future = null;
            status = outcome;
        }
    }

    PublicWorks(final GrowthDirector growth)
    {
        this.growth = growth;
    }

    record Crossing(BlockPos anchor, BlockPos from, BlockPos to, BlockPos join, List<BlockPos> route,
                    RotationMirror rotation, SiteSelector.Footprint footprint, boolean complete, int cost)
    {
        Crossing { route = List.copyOf(route); }
    }

    /** Search for one authored span on the alignment of an otherwise-blocked entrance and a verified road. */
    static Crossing coordinatedCrossing(final IColony colony, final ServerLevel level, final BlockPos landing,
      final Direction outward, final Map<Long, Integer> roadFeet, final List<SiteSelector.Footprint> shields)
    {
        if (!COORDINATED_BRIDGE_PACK.equals(colony.getStructurePack()) || !CoordinatedSites.enabled(colony)
              || outward.getAxis().isVertical() || shields.size() > 512 || !TickBudget.optional())
        {
            return null;
        }
        final var distances = new ArrayList<Integer>();
        for (int offset = 4; offset <= MAX_CROSSING_APPROACH; offset++)
        {
            final var target = landing.relative(outward, offset);
            final var feetY = roadFeet.get(ChunkPos.asLong(target.getX(), target.getZ()));
            if (feetY != null && feetY == target.getY()) { distances.add(offset); }
        }
        if (distances.isEmpty()) { return null; }
        final Blueprint bridge = crossingBlueprint(level);
        if (bridge == null) { return null; }
        final var sites = PublicWorksSites.find(level);
        if (!waterBridgesEnabled(colony) && sites == null) { return null; }
        // A built deck may itself be tagged as road. Continue to a farther join if the nearest cell cannot close the full span.
        for (final int distance : distances)
        {
            if (!TickBudget.optional()) { return null; }
            TickBudget.spend(1);
            final var crossing = reviewCrossingToRoad(colony, level, landing, outward, shields, bridge, sites, distance);
            if (crossing != null) { return crossing; }
        }
        return null;
    }

    private static Crossing reviewCrossingToRoad(final IColony colony, final ServerLevel level, final BlockPos landing,
      final Direction outward, final List<SiteSelector.Footprint> shields, final Blueprint bridge, final PublicWorksSites sites, final int distance)
    {
        final var route = new ArrayList<BlockPos>(distance + 1);
        for (int step = 0; step <= distance; step++) { route.add(landing.relative(outward, step)); }
        final boolean alongX = outward.getAxis() == Direction.Axis.X;
        for (final var rotation : RotationMirror.NOT_MIRRORED)
        {
            bridge.setRotationMirror(rotation, level);
            final int length = alongX ? bridge.getSizeX() : bridge.getSizeZ();
            final int width = alongX ? bridge.getSizeZ() : bridge.getSizeX();
            if (length < 3 || length >= distance || width > 12) { continue; }
            for (int before = 1; before + length <= distance; before++)
            {
                if (!TickBudget.optional()) { return null; }
                final var from = route.get(before - 1);
                final var to = route.get(before + length);
                if (!naturalApproach(level, colony, from, outward, shields, null)
                      || !naturalApproach(level, colony, to, outward, shields, null)) { continue; }
                final var firstDeck = route.get(outward.getAxisDirection() == Direction.AxisDirection.POSITIVE ? before : before + length - 1).below();
                for (int lane = 0; lane < width; lane++)
                {
                    final BlockPos start = firstDeck.offset(alongX ? 0 : -lane, 0, alongX ? -lane : 0);
                    final BlockPos end = start.offset(bridge.getSizeX() - 1, bridge.getSizeY() - 1, bridge.getSizeZ() - 1);
                    final BlockPos anchor = start.offset(bridge.getPrimaryBlockOffset());
                    final var worksite = new SiteSelector.Footprint(start.getX(), start.getZ(), end.getX(), end.getZ());
                    final var site = sites == null ? null : sites.get(colony.getID(), anchor);
                    final var tracked = site == null ? null : site.current(COORDINATED_BRIDGE_PACK, COORDINATED_BRIDGE_PATH, rotation.name());
                    final boolean sameWork = tracked != null && start.equals(tracked.start()) && end.equals(tracked.end());
                    if (!colonyGround(colony, level, start, end) || shields.stream().anyMatch(shield -> intersects(worksite, shield)
                          && !(sameWork && worksite.equals(shield)))) { continue; }
                    if (!safeWaterLane(level, bridge, start, anchor, alongX, lane, length)) { continue; }
                    final boolean complete = sameWork && installedCrossing(colony, level, anchor, tracked, bridge);
                    if (!complete && (!waterBridgesEnabled(colony)
                          || !sameWork && checkWaterBridge(colony, level, anchor, start, end, bridge, false) != null)) { continue; }
                    boolean access = true;
                    for (int step = 0; step <= distance && access; step++)
                    {
                        if (step < before || step >= before + length)
                        {
                            access = naturalApproach(level, colony, route.get(step), outward, shields, sameWork ? worksite : null);
                        }
                    }
                    if (access)
                    {
                        return new Crossing(anchor, from, to, route.getLast(), route, rotation, worksite, complete,
                          distance + (complete ? 0 : 6 * length));
                    }
                }
                TickBudget.spend(4);
            }
        }
        return null;
    }

    String requestCoordinatedCrossing(final IColony colony, final ServerLevel level, final Crossing crossing)
    {
        final BlockPos anchor = crossing.anchor();
        final String label = "Crossing at " + anchor.toShortString() + " · ";
        if (crossing.complete()) { return label + "ready"; }
        if (!coordinatedCrossingEnabled(colony))
        {
            return label + "automatic crossing waits for colony planning and native bridge permission";
        }
        if (!TickBudget.optional() || !CooperationDirector.canSchedule(colony, level) || approvals.contains(ColonyAutopilot.colonyKey(colony)))
        {
            return label + "waiting for a native public works slot";
        }
        final var orders = colony.getWorkManager().getWorkOrdersOfType(WorkOrderDecoration.class);
        if (orders.stream().anyMatch(order -> order.getLocation().equals(anchor)))
        {
            return label + "waiting for the original native work order";
        }
        if (orders.stream().anyMatch(PublicWorks::coordinatedCrossingOrder))
        {
            return label + "another coordinated crossing is underway";
        }
        final var sites = PublicWorksSites.get(level);
        if (sites.attemptedCrossing(colony.getID(), anchor))
        {
            return label + "the prior crossing is absent or cancelled, review it in native public works";
        }
        if (!sites.canTrackCrossing(colony.getID())) { return label + "the saved crossing limit is reached"; }
        final var bridge = crossingBlueprint(level);
        if (bridge == null) { return label + "waiting for the authored Urban Savanna bridge"; }
        final var rotation = crossing.rotation();
        bridge.setRotationMirror(rotation, level);
        final BlockPos start = anchor.subtract(bridge.getPrimaryBlockOffset());
        final BlockPos end = start.offset(bridge.getSizeX() - 1, bridge.getSizeY() - 1, bridge.getSizeZ() - 1);
        if (!crossing.footprint().equals(new SiteSelector.Footprint(start.getX(), start.getZ(), end.getX(), end.getZ()))
              || !colonyGround(colony, level, start, end))
        {
            return label + "the native bridge footprint changed or is unavailable";
        }
        final var protection = CoordinatedSites.workShields(colony, level, null);
        final Direction direction = direction(crossing.route());
        if (direction == null || !approachClear(colony, level, crossing.route(), crossing.footprint(), direction, protection)
              || checkWaterBridge(colony, level, anchor, start, end, bridge, false) != null)
        {
            return label + "the surveyed bridge or dry approaches became blocked";
        }
        // The native order owns its blueprint. Later route surveys rotate their separate cached design.
        bridge.setRotationMirror(RotationMirror.NONE, level);
        final Blueprint nativeDesign = BlueprintUtil.readBlueprintFromNBT(BlueprintUtil.writeBlueprintToNBT(bridge), level.registryAccess())
          .setPackName(bridge.getPackName()).setFileName(bridge.getFileName()).setFilePath(bridge.getFilePath());
        final var refusal = commission(colony, level, COORDINATED_BRIDGE_PACK, COORDINATED_BRIDGE_PATH, anchor, rotation,
          new Schematics(nativeDesign, nativeDesign), null, Commission.COORDINATED_CROSSING);
        if (refusal != null) { return label + refusal; }
        sites.recordCrossing(colony.getID(), anchor);
        return label + "queued funded native bridge construction";
    }

    static String holdCoordinatedCrossing(final IColony colony, final ServerLevel level, final BlockPos anchor, final List<BlockPos> route)
    {
        final Blueprint bridge = crossingBlueprint(level);
        final PublicWorksSites.Design design = installedSite(colony, level, anchor);
        final Direction direction = direction(route);
        if (bridge == null || direction == null || design == null || !compatibleWaterBridge(design.pack(), design.path()))
        {
            return "the reserved native crossing is unavailable";
        }
        bridge.setRotationMirror(RotationMirror.valueOf(design.rotation()), level);
        final var start = design.start();
        final var end = design.end();
        final var footprint = new SiteSelector.Footprint(start.getX(), start.getZ(), end.getX(), end.getZ());
        final var alongX = direction.getAxis() == Direction.Axis.X;
        final int lane = alongX ? route.getFirst().getZ() - start.getZ() : route.getFirst().getX() - start.getX();
        final int length = alongX ? bridge.getSizeX() : bridge.getSizeZ();
        final int width = alongX ? bridge.getSizeZ() : bridge.getSizeX();
        if (lane < 0 || lane >= width || contains(footprint, route.getFirst()) || contains(footprint, route.getLast())
              || route.getFirst().getY() != start.getY() + 1 || !installedCrossing(colony, level, anchor, design, bridge)
              || !safeWaterLane(level, bridge, start, anchor, alongX, lane, length)
              || !approachClear(colony, level, route, footprint, direction, ProtectedZones.footprintsFor(colony)))
        {
            return "the reserved crossing or its dry approaches changed";
        }
        return null;
    }

    private static Direction direction(final List<BlockPos> route)
    {
        if (route.size() < 2 || route.size() > MAX_CROSSING_APPROACH + 1) { return null; }
        final BlockPos first = route.getFirst();
        for (final Direction direction : Direction.Plane.HORIZONTAL)
        {
            if (!route.getLast().equals(first.relative(direction, route.size() - 1))) { continue; }
            for (int index = 1; index < route.size(); index++)
            {
                if (!route.get(index).equals(first.relative(direction, index))) { return null; }
            }
            return direction;
        }
        return null;
    }

    private static boolean approachClear(final IColony colony, final ServerLevel level, final List<BlockPos> route,
      final SiteSelector.Footprint footprint, final Direction direction, final List<SiteSelector.Footprint> shields)
    {
        int stepsThroughSpan = 0;
        for (final var feet : route)
        {
            if (contains(footprint, feet)) { stepsThroughSpan++; }
            else if (!naturalApproach(level, colony, feet, direction, shields, null)) { return false; }
        }
        return stepsThroughSpan == (direction.getAxis() == Direction.Axis.X ? footprint.maxX() - footprint.minX() + 1
          : footprint.maxZ() - footprint.minZ() + 1);
    }

    private static boolean naturalApproach(final ServerLevel level, final IColony colony, final BlockPos feet,
      final Direction direction, final List<SiteSelector.Footprint> shields, final SiteSelector.Footprint retainedWork)
    {
        final Direction across = direction.getClockWise();
        for (int lane = -1; lane <= 1; lane++)
        {
            final BlockPos column = feet.relative(across, lane);
            if (!DistrictPlanning.claimedAnchor(colony, level, column) || !HousingCommutes.standable(level, column)
                  || shields.stream().anyMatch(shield -> contains(shield, column) && !shield.equals(retainedWork)))
            {
                return false;
            }
        }
        return true;
    }

    private static boolean installedCrossing(final IColony colony, final ServerLevel level, final BlockPos anchor,
      final PublicWorksSites.Design design, final Blueprint bridge)
    {
        if (!design.equals(installedSite(colony, level, anchor)) || colony.getWorkManager()
              .getWorkOrdersOfType(WorkOrderDecoration.class).stream().anyMatch(order -> order.getLocation().equals(anchor))
              || checkWaterBridge(colony, level, anchor, design.start(), design.end(), bridge, true) != null)
        {
            return false;
        }
        for (final var relative : positions(bridge))
        {
            final var at = design.start().offset(relative);
            final var state = level.getBlockState(at);
            final var expected = bridge.getBlockState(relative);
            // These orders begin with a dry empty work volume. The native preserve cell leaves that air intact.
            if (expected.is(com.ldtteam.structurize.blocks.ModBlocks.blockSubstitution.get()) && state.isAir()) { continue; }
            if (!matchingBridgeBlock(state, expected, at.equals(anchor))) { return false; }
        }
        return true;
    }

    private static final Map<ServerLevel, CompletableFuture<Blueprint>> CROSSING_DESIGNS = new java.util.WeakHashMap<>();

    private static Blueprint crossingBlueprint(final ServerLevel level)
    {
        if (StructurePacks.getStructurePack(COORDINATED_BRIDGE_PACK) == null) { return null; }
        final var future = CROSSING_DESIGNS.computeIfAbsent(level, world -> StructurePacks.getBlueprintFuture(
          COORDINATED_BRIDGE_PACK, COORDINATED_BRIDGE_PATH, world.registryAccess()).orTimeout(10, TimeUnit.SECONDS));
        final Blueprint bridge = future.isCompletedExceptionally() ? null : future.getNow(null);
        return bridge != null && suitableSize(bridge) && bridge.getPrimaryBlockOffset().getY() == 1 ? bridge : null;
    }

    void subscribeToMineColonies()
    {
        com.minecolonies.api.IMinecoloniesAPI.getInstance().getEventBus().subscribe(com.minecolonies.api.eventbus.events.colony.ColonyDeletedModEvent.class, event -> {
            if (event.getColony() != null && event.getColony().getWorld() instanceof ServerLevel level)
            {
                final var sites = PublicWorksSites.find(level);
                if (sites != null)
                {
                    sites.removeColony(event.getColony().getID());
                }
                maintenance.remove(ColonyAutopilot.colonyKey(event.getColony()));
                networks.remove(ColonyAutopilot.colonyKey(event.getColony()));
                walls.remove(ColonyAutopilot.colonyKey(event.getColony()));
                AUTOMATIC_HOLDS.remove(ColonyAutopilot.colonyKey(event.getColony()));
                CONNECTOR_HOLDS.remove(ColonyAutopilot.colonyKey(event.getColony()));
                BRIDGE_HOLDS.remove(ColonyAutopilot.colonyKey(event.getColony()));
                CORRIDOR_HOLDS.remove(ColonyAutopilot.colonyKey(event.getColony()));
            }
        });
    }

    void clear()
    {
        approvals.clear();
        maintenance.clear();
        networks.clear();
        walls.clear();
        AUTOMATIC_HOLDS.clear();
        CONNECTOR_HOLDS.clear();
        BRIDGE_HOLDS.clear();
        CORRIDOR_HOLDS.clear();
    }

    void retain(final Set<ColonyId> live)
    {
        maintenance.keySet().retainAll(live);
        networks.keySet().retainAll(live);
        walls.keySet().retainAll(live);
        AUTOMATIC_HOLDS.keySet().retainAll(live);
        CONNECTOR_HOLDS.keySet().retainAll(live);
        BRIDGE_HOLDS.keySet().retainAll(live);
        CORRIDOR_HOLDS.keySet().retainAll(live);
    }

    private void reviewWall(final IColony colony)
    {
        var key=ColonyAutopilot.colonyKey(colony);
        if (!AutopilotConfig.get(colony,AutopilotConfig.BUILD_FIRST_WALL)) { walls.remove(key); return; }
        if (!(colony.getWorld() instanceof ServerLevel level)) { return; }
        var review=walls.computeIfAbsent(key,ignored->new WallReview());
        if (level.getGameTime()<review.next) { return; }
        review.next=level.getGameTime()+100;
        var hall=colony.getServerBuildingManager().getTownHall();
        if (hall==null || "open_settlement".equals(AutopilotConfig.get(colony,AutopilotConfig.WALL_LAYOUT))) {
            review.status="waiting for a Town Hall and a walled layout";
            return;
        }
        if (!enabled(colony) || !roadsDelegated(colony) || GovernorSettings.mode(colony)!=GovernorSettings.Mode.AUTO
              || !CooperationDirector.canSchedule(colony,level)) {
            review.status="waiting for Auto mode and delegated public works capacity";
            return;
        }
        String pack=AutopilotConfig.get(colony,AutopilotConfig.USE_CALEDONIA_WALLS)?"Caledonia":hall.getStructurePack();
        if (!"Caledonia".equals(pack)) {
            review.status="no verified wall pieces for "+pack+" · planning.useCaledoniaWalls authorizes Caledonia for walls";
            return;
        }
        int distance=WallSurvey.establishDistance(colony,level,hall.getID());
        if(distance<16){
            review.status="waiting for confirmed claim edges or a first-wall distance of at least 16 blocks";
            return;
        }
        if (!hall.getID().equals(review.origin) || distance!=review.distance || !pack.equals(review.pack)) {
            review.pieces=FirstWall.route(hall.getID(),distance);
            review.origin=hall.getID();
            review.pack=pack;
            review.distance=distance;
            review.cursor=0;
            review.recorded.clear();
            review.future=null;
        }
        if(review.recorded.size()==review.pieces.size()){
            review.status="all "+review.pieces.size()+" wall sections have been commissioned";
            return;
        }
        if (!colony.getWorkManager().getWorkOrders().isEmpty()) {
            review.status=review.recorded.size()+"/"+review.pieces.size()+" sections commissioned · waiting for active construction";
            return;
        }
        var piece=review.pieces.get(review.cursor);
        if (review.future==null) {
            review.future=StructurePacks.getBlueprintFuture(pack,piece.path(),level.registryAccess()).orTimeout(10,TimeUnit.SECONDS);
            return;
        }
        if (!review.future.isDone()) { return; }
        var future=review.future;
        review.future=null;
        review.cursor=(review.cursor+1)%review.pieces.size();
        var bp=future.isCompletedExceptionally()?null:future.getNow(null);
        if (bp==null) { review.status="style could not load "+piece.path(); return; }
        bp.setRotationMirror(RotationMirror.NONE,level);
        if (bp.getSizeX()!=piece.width() || bp.getSizeZ()!=piece.depth()) {
            review.status="style piece dimensions changed for "+piece.path();
            return;
        }
        var rotation=RotationMirror.NOT_MIRRORED[piece.turns()];
        bp.setRotationMirror(rotation,level);
        int x=piece.x()-bp.getSizeX()/2, z=piece.z()-bp.getSizeZ()/2;
        var start=new BlockPos(x,hall.getID().getY(),z);
        var end=start.offset(bp.getSizeX()-1,0,bp.getSizeZ()-1);
        var offset=bp.getPrimaryBlockOffset();
        var sites=PublicWorksSites.find(level);
        if(sites!=null && sites.recordedAt(colony.getID(),x+offset.getX(),z+offset.getZ(),pack,piece.path(),rotation.name())){
            review.recorded.add(piece);
            review.status=review.recorded.size()+"/"+review.pieces.size()+" commissioned sections found";
            return;
        }
        if (!colonyGround(colony,level,start,end)) { review.status="wall footprint is outside loaded colony land"; return; }
        int ground=SiteSelector.groundHeight(level,piece.x(),piece.z());
        for(int dx=0;dx<bp.getSizeX();dx++) {
            for(int dz=0;dz<bp.getSizeZ();dz++) {
                if(SiteSelector.groundHeight(level,x+dx,z+dz)!=ground) {
                    review.status="wall footprint needs level ground at "+start.toShortString();
                    return;
                }
            }
        }
        var anchor=new BlockPos(x+offset.getX(),ground+BlueprintGround.placementOffset(bp)-1,z+offset.getZ());
        if (PublicWorksSites.find(level)!=null && PublicWorksSites.find(level).get(colony.getID(),anchor)!=null) {
            review.status="wall section already recorded at "+anchor.toShortString();
            return;
        }
        var hold=commission(colony,level,pack,piece.path(),anchor,rotation,new Schematics(bp,bp),null,Commission.WALL);
        if(hold==null){review.recorded.add(piece);}
        review.status=hold==null?"commissioned "+piece.path()+" at "+anchor.toShortString():hold;
    }

    void review(final IColony colony)
    {
        reviewWall(colony);
        reviewNetwork(colony);
        final var key = ColonyAutopilot.colonyKey(colony);
        if (!automaticEnabled(colony) || !roadsDelegated(colony) || !(colony.getWorld() instanceof ServerLevel level))
        {
            maintenance.remove(key);
            return;
        }
        final var review = maintenance.computeIfAbsent(key, ignored -> new MaintenanceReview());
        final var sites = PublicWorksSites.find(level);
        if (sites == null)
        {
            review.finish("no tracked roads in this world");
            return;
        }
        if (approvals.contains(key) || !CooperationDirector.canSchedule(colony, level))
        {
            return;
        }
        final long now = level.getGameTime();
        if (review.future == null && now < review.nextInspection)
        {
            return;
        }
        if (colony.getWorkManager().getWorkOrdersOfType(WorkOrderDecoration.class).stream().anyMatch(PublicWorks::automaticOrder))
        {
            review.status = "a native automatic repair is already queued";
            review.nextInspection = now + ROAD_REVIEW_INTERVAL;
            return;
        }
        AUTOMATIC_HOLDS.remove(key);
        if (review.future != null)
        {
            if (review.future.isDone())
            {
                inspectRoad(colony, level, sites, review);
            }
            return;
        }
        review.nextInspection = now + ROAD_REVIEW_INTERVAL;
        final BlockPos anchor = sites.nextAnchor(colony.getID(), review.previousAnchor);
        if (anchor == null)
        {
            review.finish("no tracked roads in this colony");
            return;
        }
        review.previousAnchor = anchor;
        final var design = level.isLoaded(anchor) ? installed(colony, level, anchor) : null;
        if (design != null && kind(design.path()) == Kind.ROAD && automaticVolume(design)
              && com.minecolonies.api.util.Utils.getBlueprintLevel(design.path()) > 0)
        {
            review.pending(anchor, design, level);
        }
        else
        {
            review.status = "awaiting a loaded, compatible installed road";
        }
    }

    boolean emergencyDamage(final IColony colony)
    {
        if (!automaticEnabled(colony) || !(colony.getWorld() instanceof ServerLevel level))
        {
            return false;
        }
        final var review = maintenance.get(ColonyAutopilot.colonyKey(colony));
        return review != null && review.damagedRoad != null && level.getGameTime() - review.damageObserved <= 2400
          && level.isLoaded(review.damagedRoad) && installed(colony, level, review.damagedRoad) != null;
    }

    private void reviewNetwork(final IColony colony)
    {
        final var key = ColonyAutopilot.colonyKey(colony);
        if (!networkEnabled(colony) || !(colony.getWorld() instanceof ServerLevel level))
        {
            networks.remove(key);
            return;
        }
        if (!CooperationDirector.canSchedule(colony, level))
        {
            return;
        }
        final var review = networks.computeIfAbsent(key, ignored -> new NetworkReview());
        if (!review.pending.isEmpty())
        {
            if (review.pending.stream().allMatch(design -> design.future().isDone())
                  && review.connectors.values().stream().allMatch(CompletableFuture::isDone))
            {
                final var graph = readRoadNetwork(colony, level, review.pending, true);
                if (colony.getWorkManager().getWorkOrdersOfType(WorkOrderDecoration.class).stream().noneMatch(PublicWorks::automaticConnectorOrder))
                {
                    CONNECTOR_HOLDS.remove(key);
                }
                final var gap = graph.nearestGap();
                review.surveyed = true;
                review.loadedPieces = graph.roads();
                review.groups = graph.components();
                review.nearestGap = gap == null ? 0 : gap.missing();
                final var sites = PublicWorksSites.get(level);
                final Map<BlockPos, PublicWorksSites.Purpose> purposes = new HashMap<>();
                final Map<PublicWorksSites.Purpose, Integer> purposeCounts = new EnumMap<>(PublicWorksSites.Purpose.class);
                for (final var entry : review.pending)
                {
                    final var site = sites.get(colony.getID(), entry.anchor());
                    if (site != null)
                    {
                        purposes.put(entry.anchor(), site.purpose());
                        purposeCounts.merge(site.purpose(), 1, Integer::sum);
                    }
                }
                review.status = graph.roads() + " loaded road pieces, " + graph.components() + " walkable groups, " + graph.joins() + " matching edge cells"
                  + (review.capped ? " (first " + MAX_NETWORK_SITES + " available pieces)" : "")
                  + (purposeCounts.isEmpty() ? "" : " · Purposes: " + purposeCounts.entrySet().stream()
                    .map(entry -> entry.getKey().id() + " " + entry.getValue()).collect(java.util.stream.Collectors.joining(", ")))
                  + (gap == null ? "" : ". Closest open seam needs " + gap.missing() + " cells between "
                    + gap.first().position().toShortString() + " and " + gap.second().position().toShortString());
                if (autoConnectEnabled(colony) && roadsDelegated(colony))
                {
                    review.connectionStatus = connectAutomatically(colony, level, sites, review, graph, purposes);
                }
                review.pending = List.of();
                review.connectors = Map.of();
            }
            return;
        }
        final long now = level.getGameTime();
        if (now < review.next)
        {
            return;
        }
        review.next = now + (autoConnectEnabled(colony) ? CONNECTION_REVIEW_INTERVAL : NETWORK_REVIEW_INTERVAL);
        final var designs = loadedRoadDesigns(colony, level);
        review.capped = designs.size() > MAX_NETWORK_SITES;
        review.pending = loadRoadDesigns(level, designs.stream().limit(MAX_NETWORK_SITES).toList());
        if (autoConnectEnabled(colony) && roadsDelegated(colony) && !review.capped && review.pending.size() >= 2
              && "Caledonia".equals(colony.getStructurePack()))
        {
            final var sites = PublicWorksSites.get(level);
            final Map<PublicWorksSites.Purpose, Long> counts = designs.stream()
              .map(design -> sites.get(colony.getID(), design.getKey()).purpose())
              .collect(java.util.stream.Collectors.groupingBy(purpose -> purpose, java.util.stream.Collectors.counting()));
            final Map<Integer, CompletableFuture<Blueprint>> blueprints = new HashMap<>();
            for (final var entry : counts.entrySet())
            {
                if (entry.getValue() >= 2)
                {
                    final int tier = connectorTier(colony, entry.getKey());
                    blueprints.computeIfAbsent(tier, candidate -> StructurePacks.getBlueprintFuture(
                      colony.getStructurePack(), automaticConnectorPath(candidate), level.registryAccess()).orTimeout(10, TimeUnit.SECONDS));
                }
            }
            review.connectors = Map.copyOf(blueprints);
        }
        else if (autoConnectEnabled(colony))
        {
            review.connectionStatus = "requires two to " + MAX_NETWORK_SITES + " loaded tracked roads and the Caledonia style";
        }
        if (review.pending.isEmpty())
        {
            review.status = "waiting for loaded tracked roads with supported authored lanes";
        }
    }

    private static List<Map.Entry<BlockPos, PublicWorksSites.Design>> loadedRoadDesigns(final IColony colony, final ServerLevel level)
    {
        final var sites = PublicWorksSites.find(level);
        if (sites == null)
        {
            return List.of();
        }
        final var result = new ArrayList<Map.Entry<BlockPos, PublicWorksSites.Design>>();
        for (final BlockPos anchor : sites.anchors(colony.getID(), 256))
        {
            final var current = level.isLoaded(anchor) ? installed(colony, level, anchor) : null;
            if (current != null && PublicWorksNetwork.supported(current.pack(), current.path()))
            {
                result.add(Map.entry(anchor, current));
            }
            if (result.size() > MAX_NETWORK_SITES)
            {
                break;
            }
        }
        return List.copyOf(result);
    }

    private static List<NetworkDesign> loadRoadDesigns(final ServerLevel level,
      final List<Map.Entry<BlockPos, PublicWorksSites.Design>> sites)
    {
        return sites.stream().map(entry -> new NetworkDesign(entry.getKey(), entry.getValue(),
          StructurePacks.getBlueprintFuture(entry.getValue().pack(), entry.getValue().path(), level.registryAccess()).orTimeout(10, TimeUnit.SECONDS))).toList();
    }

    private static PublicWorksNetwork readRoadNetwork(final IColony colony, final ServerLevel level, final List<NetworkDesign> designs,
      final boolean chargeBudget)
    {
        final var roads = new ArrayList<PublicWorksNetwork.Road>();
        for (final var entry : designs)
        {
            if (entry.future().isCompletedExceptionally() || !level.isLoaded(entry.anchor())
                  || !entry.design().equals(installed(colony, level, entry.anchor())))
            {
                continue;
            }
            final Blueprint blueprint = entry.future().getNow(null);
            if (blueprint == null || !suitableSize(blueprint))
            {
                continue;
            }
            blueprint.setRotationMirror(RotationMirror.valueOf(entry.design().rotation()), level);
            final BlockPos start = entry.anchor().subtract(blueprint.getPrimaryBlockOffset());
            final BlockPos end = start.offset(blueprint.getSizeX() - 1, blueprint.getSizeY() - 1, blueprint.getSizeZ() - 1);
            if (!start.equals(entry.design().start()) || !end.equals(entry.design().end()) || !colonyGround(colony, level, start, end))
            {
                continue;
            }
            final var result = PublicWorksNetwork.usable(level, PublicWorksNetwork.authored(blueprint, entry.anchor()));
            if (!result.cells().isEmpty())
            {
                roads.add(result);
            }
            if (chargeBudget)
            {
                TickBudget.spend(blueprint.getSizeX() * blueprint.getSizeZ());
            }
        }
        return new PublicWorksNetwork(roads);
    }

    private static boolean networkEnabled(final IColony colony)
    {
        return enabled(colony) && AutopilotConfig.get(colony, AutopilotConfig.COOP_PUBLIC_WORKS_NETWORK);
    }

    private static boolean autoConnectEnabled(final IColony colony)
    {
        return networkEnabled(colony) && AutopilotConfig.get(colony, AutopilotConfig.COOP_PUBLIC_WORKS_AUTO_CONNECT);
    }

    private static boolean roadsDelegated(final IColony colony)
    {
        return GovernorSettings.permits(colony, StrategicPolicy.Category.ROADS)
          && GovernorSettings.permits(colony, StrategicPolicy.Category.SPENDING);
    }

    StrategicForecast.Roads strategyForecast(final IColony colony)
    {
        final var review = networks.get(ColonyAutopilot.colonyKey(colony));
        final boolean damage = emergencyDamage(colony);
        if (!networkEnabled(colony) || review == null || !review.surveyed || review.capped)
        {
            return damage ? new StrategicForecast.Roads(0, 0, 0, true) : null;
        }
        return new StrategicForecast.Roads(review.loadedPieces, review.groups, review.nearestGap, damage);
    }

    private static String automaticConnectorPath(final int tier)
    {
        return "infrastructure/roads/short" + tier + ".blueprint";
    }

    private static int connectorTier(final IColony colony, final PublicWorksSites.Purpose purpose)
    {
        final int override = switch (purpose) {
            case RURAL -> AutopilotConfig.get(colony, AutopilotConfig.COOP_PUBLIC_WORKS_RURAL_TIER);
            case RESIDENTIAL -> AutopilotConfig.get(colony, AutopilotConfig.COOP_PUBLIC_WORKS_RESIDENTIAL_TIER);
            case INDUSTRIAL -> AutopilotConfig.get(colony, AutopilotConfig.COOP_PUBLIC_WORKS_INDUSTRIAL_TIER);
            case MAIN -> AutopilotConfig.get(colony, AutopilotConfig.COOP_PUBLIC_WORKS_MAIN_TIER);
            case MILITARY -> AutopilotConfig.get(colony, AutopilotConfig.COOP_PUBLIC_WORKS_MILITARY_TIER);
            case CIVIC -> AutopilotConfig.get(colony, AutopilotConfig.COOP_PUBLIC_WORKS_CIVIC_TIER);
            case UNCLASSIFIED -> 0;
        };
        return override == 0 ? AutopilotConfig.get(colony, AutopilotConfig.COOP_PUBLIC_WORKS_CONNECT_TIER) : override;
    }

    private String connectAutomatically(final IColony colony, final ServerLevel level, final PublicWorksSites sites, final NetworkReview review,
      final PublicWorksNetwork graph, final Map<BlockPos, PublicWorksSites.Purpose> purposes)
    {
        if (colony.getWorkManager().getWorkOrdersOfType(WorkOrderDecoration.class).stream().anyMatch(PublicWorks::automaticConnectorOrder))
        {
            return "a native connector is already queued";
        }
        if (approvals.contains(ColonyAutopilot.colonyKey(colony)) || availability(colony) != null)
        {
            return "waiting for public works availability";
        }
        if (review.capped || !"Caledonia".equals(colony.getStructurePack()))
        {
            return review.capped ? "road review exceeds its supported size" : "waiting for a supported style";
        }
        if (!sites.canTrackConnection(colony.getID()))
        {
            return "the saved automatic connector limit is reached";
        }
        final Map<Integer, Blueprint> blueprints = new HashMap<>();
        final Map<Integer, List<PublicWorksNetwork.Road>> designs = new HashMap<>();
        for (final var entry : review.connectors.entrySet())
        {
            final var future = entry.getValue();
            final var blueprint = future.isCompletedExceptionally() ? null : future.getNow(null);
            if (blueprint == null || !suitableSize(blueprint))
            {
                continue;
            }
            final var rotations = Arrays.stream(RotationMirror.NOT_MIRRORED).map(rotation -> {
                blueprint.setRotationMirror(rotation, level);
                return PublicWorksNetwork.authored(blueprint, BlockPos.ZERO).road();
            }).toList();
            blueprints.put(entry.getKey(), blueprint);
            designs.put(entry.getKey(), rotations);
        }
        if (designs.isEmpty() && !review.connectors.isEmpty())
        {
            return "the selected authored connector is unavailable";
        }
        final Map<PublicWorksSites.Purpose, Integer> tiers = new EnumMap<>(PublicWorksSites.Purpose.class);
        purposes.values().forEach(purpose -> tiers.computeIfAbsent(purpose, key -> connectorTier(colony, key)));
        final var candidates = graph.exactPlacements(designs, SHORT_ROAD_LENGTH, sites.attemptedConnections(colony.getID()), purposes,
          purpose -> tiers.getOrDefault(purpose, 0), MAX_CONNECTION_PLACEMENTS);
        if (!candidates.isEmpty())
        {
            if (!TickBudget.has())
            {
                return review.connectionStatus;
            }
            final var candidate = candidates.get(Math.floorMod(review.connectionCandidate++, candidates.size()));
            final var blueprint = blueprints.get(candidate.tier());
            final String path = automaticConnectorPath(candidate.tier());
            final var rotation = RotationMirror.NOT_MIRRORED[candidate.rotation()];
            blueprint.setRotationMirror(rotation, level);
            TickBudget.spend(blueprint.getSizeX() * blueprint.getSizeY() * blueprint.getSizeZ());
            if (graph.linksSeparatedRoads(PublicWorksNetwork.authored(blueprint, candidate.anchor()).road()))
            {
                final var purpose = purposes.getOrDefault(candidate.connection().first(), PublicWorksSites.Purpose.UNCLASSIFIED);
                final String refusal = commission(colony, level, colony.getStructurePack(), path, candidate.anchor(), rotation,
                  new Schematics(blueprint, blueprint), null, Commission.CONNECTOR);
                if (refusal == null)
                {
                    sites.recordConnection(colony.getID(), candidate.connection());
                    sites.purpose(colony.getID(), candidate.anchor(), purpose);
                    return "queued " + purpose.id() + " " + name(path) + " at " + candidate.anchor().toShortString();
                }
                return candidate.anchor().toShortString() + " · " + refusal;
            }
        }
        return "waiting for an unattempted seven-cell seam between roads of the same purpose";
    }

    private void inspectRoad(final IColony colony, final ServerLevel level, final PublicWorksSites sites, final MaintenanceReview review)
    {
        final BlockPos anchor = review.pendingAnchor;
        final var design = review.design;
        final Blueprint blueprint = review.future.isCompletedExceptionally() ? null : review.future.getNow(null);
        if (blueprint == null || !level.isLoaded(anchor) || !design.equals(installed(colony, level, anchor)))
        {
            review.finish("road or blueprint unavailable at " + anchor.toShortString());
            return;
        }
        if (!suitableSize(blueprint))
        {
            review.finish("unsupported automatic road design at " + anchor.toShortString());
            return;
        }
        final var rotation = RotationMirror.valueOf(design.rotation());
        blueprint.setRotationMirror(rotation, level);
        final var check = automaticCheck(colony, level, anchor, design, blueprint, false);
        if (check.problem() != null)
        {
            review.finish(check.problem());
            return;
        }
        if (check.missing() == 0)
        {
            if (anchor.equals(review.damagedRoad))
            {
                review.damagedRoad = null;
            }
            sites.automaticAttempted(colony.getID(), anchor, false);
            review.finish("road intact at " + anchor.toShortString());
            return;
        }
        if (check.missing() >= 3 || anchor.equals(review.damagedRoad))
        {
            review.damagedRoad = anchor;
            review.damageObserved = level.getGameTime();
        }
        final var site = sites.get(colony.getID(), anchor);
        if (site.automaticAttempted())
        {
            review.finish("repair at " + anchor.toShortString() + " was already attempted. Use the repair command to retry.");
            return;
        }
        final String refusal = commission(colony, level, design.pack(), design.path(), anchor, rotation,
          new Schematics(blueprint, blueprint), design, Commission.AUTOMATIC_REPAIR);
        if (refusal == null)
        {
            sites.automaticAttempted(colony.getID(), anchor, true);
        }
        review.finish(refusal == null ? "queued " + check.missing() + " missing road block(s) at " + anchor.toShortString() : refusal);
    }

    private enum Kind
    {
        ROAD("Road"), BRIDGE("Bridge"), UNDERGROUND("Stair or corridor"), WALL("First wall"), PLATFORM("Artillery platform");

        final String label;

        Kind(final String label)
        {
            this.label = label;
        }

        boolean enabled(final IColony colony)
        {
            return switch (this)
            {
                case ROAD, PLATFORM -> true;
                case WALL -> AutopilotConfig.get(colony,AutopilotConfig.BUILD_FIRST_WALL);
                case BRIDGE -> AutopilotConfig.get(colony, AutopilotConfig.COOP_PUBLIC_WORKS_BRIDGES);
                case UNDERGROUND -> AutopilotConfig.get(colony, AutopilotConfig.COOP_PUBLIC_WORKS_UNDERGROUND);
            };
        }
    }

    void register(final CommandDispatcher<CommandSourceStack> dispatcher)
    {
        final var works = Commands.literal("publicworks").requires(source -> AutopilotCommands.operator(source) || source.getPlayer() != null)
          .then(Commands.literal("approve").then(approveArguments(false)))
          .then(Commands.literal("connect").then(approveArguments(true)))
          .then(Commands.literal("purpose").then(Commands.argument("anchor", BlockPosArgument.blockPos())
            .then(Commands.argument("purpose", StringArgumentType.word()).suggests((context, builder) ->
              net.minecraft.commands.SharedSuggestionProvider.suggest(Arrays.stream(PublicWorksSites.Purpose.values()).map(PublicWorksSites.Purpose::id), builder))
              .executes(context -> setRoadPurpose(context.getSource(), BlockPosArgument.getLoadedBlockPos(context, "anchor"),
                StringArgumentType.getString(context, "purpose"))))))
          .then(Commands.literal("repair").then(Commands.argument("anchor", BlockPosArgument.blockPos())
            .executes(context -> maintain(context.getSource(), BlockPosArgument.getLoadedBlockPos(context, "anchor"), null))))
          .then(Commands.literal("upgrade").then(Commands.argument("road", StringArgumentType.string())
            .then(Commands.argument("anchor", BlockPosArgument.blockPos()).executes(context -> maintain(context.getSource(),
              BlockPosArgument.getLoadedBlockPos(context, "anchor"), StringArgumentType.getString(context, "road"))))));
        dispatcher.register(Commands.literal("colonyautopilot").then(works));
    }

    private com.mojang.brigadier.builder.RequiredArgumentBuilder<CommandSourceStack, String> approveArguments(final boolean connect)
    {
        return Commands.argument("road", StringArgumentType.string()).then(Commands.argument("anchor", BlockPosArgument.blockPos())
          .then(Commands.argument("quarterTurns", IntegerArgumentType.integer(0, 3))
            .executes(context -> approve(context.getSource(), StringArgumentType.getString(context, "road"),
              BlockPosArgument.getLoadedBlockPos(context, "anchor"), IntegerArgumentType.getInteger(context, "quarterTurns"), connect))));
    }

    private int approve(final CommandSourceStack source, final String path, final BlockPos anchor, final int turns, final boolean connect)
    {
        final Kind kind = kind(path);
        if (kind == null)
        {
            return refuse(source, "Use a quoted road, bridge, stair or corridor blueprint path under infrastructure in this colony's style pack.");
        }
        final ServerLevel level = source.getLevel();
        final IColony colony = IColonyManager.getInstance().getColonyByPosFromWorld(level, anchor);
        if (colony == null || !authorized(source, colony))
        {
            return refuse(source, "Manage Huts permission is required in the site's colony.");
        }
        final String hold = availability(colony);
        if (hold != null)
        {
            return refuse(source, hold);
        }
        if (!kind.enabled(colony))
        {
            return refuse(source, kind.label + " approvals are disabled for this colony.");
        }
        final List<NetworkDesign> connecting;
        if (connect)
        {
            if (!networkEnabled(colony) || kind != Kind.ROAD || !PublicWorksNetwork.supported(colony.getStructurePack(), path))
            {
                return refuse(source, "Enable the public works network and use a supported road from this colony's style pack.");
            }
            final var existing = loadedRoadDesigns(colony, level);
            if (existing.size() < 2 || existing.size() > MAX_NETWORK_SITES)
            {
                return refuse(source, "A road connector requires 2–" + MAX_NETWORK_SITES + " supported, loaded road pieces.");
            }
            connecting = loadRoadDesigns(level, existing);
        }
        else
        {
            connecting = List.of();
        }
        final var key = ColonyAutopilot.colonyKey(colony);
        if (!approvals.add(key))
        {
            return refuse(source, "A public works blueprint is already being checked for this colony.");
        }
        return loadApproval(source, colony, level, anchor, colony.getStructurePack(), path, RotationMirror.NOT_MIRRORED[turns], null, connecting);
    }

    String addonHold(final IColony colony, final com.backwards.colonyautopilot.api.AddonApi.Infrastructure works)
    {
        final String path = works.blueprint().getPath();
        final Kind selected = kind(path);
        if (selected == null || !selected.enabled(colony)) { return "A supported infrastructure path and enabled native public works are required"; }
        if (selected == Kind.PLATFORM && !works.blueprint().getNamespace().equals("colonyoverhaul")) { return "Only the exact registered artillery platform pack is admitted"; }
        if (colony.getWorld() instanceof ServerLevel level && installedSite(colony, level, works.anchor()) != null) { return null; }
        return availability(colony);
    }

    long countAddonWorks(final IColony colony, final net.minecraft.resources.ResourceLocation path, final com.backwards.colonyautopilot.api.AddonApi.Region region)
    {
        if (!(colony.getWorld() instanceof ServerLevel level)) { return 0; }
        return PublicWorksSites.get(level).anchors(colony.getID(), 64).stream().filter(anchor -> AddonRuntime.inside(region, anchor))
          .filter(anchor -> addonInfrastructureComplete(colony, new com.backwards.colonyautopilot.api.AddonApi.Infrastructure(path, anchor))).count();
    }

    boolean addonInfrastructureComplete(final IColony colony, final com.backwards.colonyautopilot.api.AddonApi.Infrastructure works)
    {
        if (!(colony.getWorld() instanceof ServerLevel level)) { return false; }
        final var installed = installedSite(colony, level, works.anchor());
        return installed != null && installed.path().equals(works.blueprint().getPath())
          && installed.rotation().equals(RotationMirror.NOT_MIRRORED[works.quarterTurns()].name())
          && (kind(installed.path()) != Kind.PLATFORM || installed.pack().equals(ARTILLERY_PACK)) && colony.getWorkManager()
          .getWorkOrdersOfType(WorkOrderDecoration.class).stream().noneMatch(order -> order.getLocation().equals(works.anchor()));
    }

    /** A removed order is not an indefinitely running project, nor authority over a replacement order. */
    String addonInfrastructureFailure(final IColony colony, final com.backwards.colonyautopilot.api.AddonApi.Infrastructure works,
      final String nativeIdentity)
    {
        if (!(colony.getWorld() instanceof ServerLevel level) || !level.isLoaded(works.anchor())) { return null; }
        final String[] parts = nativeIdentity.split("\\|", -1);
        try
        {
            if ((parts.length != 2 && parts.length != 3) || !parts[0].equals("infra")
                  || Long.parseLong(parts[1]) != works.anchor().asLong())
            {
                return "The original infrastructure identity does not match its approved site";
            }
            if (parts.length == 3)
            {
                final var original = colony.getWorkManager().getWorkOrder(Integer.parseInt(parts[2]));
                if (original != null)
                {
                    return original instanceof WorkOrderDecoration decoration && matchesAddonOrder(decoration, works)
                      ? null : "The original native infrastructure order no longer matches its approved design";
                }
                if (colony.getWorkManager().getWorkOrdersOfType(WorkOrderDecoration.class).stream()
                      .anyMatch(order -> order.getLocation().equals(works.anchor())))
                {
                    return "The original native infrastructure order ended; a replacement order is independently owned";
                }
            }
            else if (colony.getWorkManager().getWorkOrdersOfType(WorkOrderDecoration.class).stream()
                  .anyMatch(order -> matchesAddonOrder(order, works)))
            {
                // Legacy saves recorded only the site. Preserve the existing matching work without recreating it.
                return null;
            }
            return addonInfrastructureComplete(colony, works) ? null : "The original native infrastructure order ended without completing its approved site";
        }
        catch (final NumberFormatException invalid)
        {
            return "The original native infrastructure identity could not be verified";
        }
    }

    private static boolean matchesAddonOrder(final WorkOrderDecoration order,
      final com.backwards.colonyautopilot.api.AddonApi.Infrastructure works)
    {
        return order.getLocation().equals(works.anchor()) && order.getStructurePath() != null
          && order.getStructurePath().replace('\\', '/').equals(works.blueprint().getPath())
          && RotationMirror.NOT_MIRRORED[works.quarterTurns()].equals(order.getRotationMirror())
          && (kind(works.blueprint().getPath()) != Kind.PLATFORM || ARTILLERY_PACK.equals(order.getStructurePack()));
    }

    private static String addonInfrastructureIdentity(final IColony colony,
      final com.backwards.colonyautopilot.api.AddonApi.Infrastructure works)
    {
        final var original = colony.getWorkManager().getWorkOrdersOfType(WorkOrderDecoration.class).stream()
          .filter(order -> matchesAddonOrder(order, works)).findFirst().orElse(null);
        return "infra|" + works.anchor().asLong() + (original == null ? "" : "|" + original.getID());
    }

    void addonInfrastructure(final IColony colony, final com.backwards.colonyautopilot.api.AddonApi.Infrastructure works,
      final com.backwards.colonyautopilot.api.AddonApi.Region region, final java.util.function.BooleanSupplier allowed,
      final java.util.function.Consumer<String> completed)
    {
        if (!(colony.getWorld() instanceof ServerLevel level) || addonHold(colony, works) != null)
        {
            completed.accept(null);
            return;
        }
        final var key = ColonyAutopilot.colonyKey(colony);
        final var at = works.anchor();
        final var path = works.blueprint().getPath();
        final var nativeSite = installedSite(colony, level, at);
        if (nativeSite != null && nativeSite.path().equals(path)
              && nativeSite.rotation().equals(RotationMirror.NOT_MIRRORED[works.quarterTurns()].name())
              && (kind(path) != Kind.PLATFORM || nativeSite.pack().equals(ARTILLERY_PACK)))
        {
            completed.accept(addonInfrastructureIdentity(colony, works));
            return;
        }
        if (!approvals.add(key)) { completed.accept(null); return; }
        final String originalStyle = colony.getStructurePack();
        final String pack = kind(path) == Kind.PLATFORM ? ARTILLERY_PACK : originalStyle;
        final var pose = RotationMirror.NOT_MIRRORED[works.quarterTurns()];
        StructurePacks.getBlueprintFuture(pack, path, level.registryAccess()).orTimeout(10, TimeUnit.SECONDS)
          .whenComplete((blueprint, error) -> level.getServer().execute(() -> {
              approvals.remove(key);
              if (error != null || blueprint == null || !allowed.getAsBoolean() || !originalStyle.equals(colony.getStructurePack())
                    || !DistrictPlanning.claimedAnchor(colony, level, at))
              {
                  completed.accept(null);
                  return;
              }
              try
              {
                  blueprint.setRotationMirror(pose, level);
                  final var start = at.subtract(blueprint.getPrimaryBlockOffset());
                  final var end = start.offset(blueprint.getSizeX() - 1, blueprint.getSizeY() - 1, blueprint.getSizeZ() - 1);
                  final String refusal = !AddonRuntime.inside(region, start) || !AddonRuntime.inside(region, end) ? "Footprint outside region"
                    : commission(colony, level, pack, path, at, pose, new Schematics(blueprint, blueprint), null);
                  completed.accept(refusal == null ? addonInfrastructureIdentity(colony, works) : null);
              }
              catch (final RuntimeException invalid) { completed.accept(null); }
          }));
    }

    private int maintain(final CommandSourceStack source, final BlockPos anchor, final String upgrade)
    {
        final ServerLevel level = source.getLevel();
        final IColony colony = IColonyManager.getInstance().getColonyByPosFromWorld(level, anchor);
        if (colony == null || !authorized(source, colony))
        {
            return refuse(source, "Manage Huts permission is required in the site's colony.");
        }
        final String hold = availability(colony);
        if (hold != null)
        {
            return refuse(source, hold);
        }
        if (!AutopilotConfig.get(colony, AutopilotConfig.COOP_PUBLIC_WORKS_MAINTENANCE))
        {
            return refuse(source, "Public works maintenance is disabled for this colony.");
        }
        final var installed = installed(colony, level, anchor);
        if (installed == null || kind(installed.path()) != Kind.ROAD)
        {
            return refuse(source, "Select the controller of a previously approved road with a recognized schematic.");
        }
        if (upgrade != null && !nextTier(installed.path(), upgrade))
        {
            return refuse(source, "Use the next numbered tier for this road's existing blueprint family.");
        }
        if (!approvals.add(ColonyAutopilot.colonyKey(colony)))
        {
            return refuse(source, "A public works blueprint is already being checked for this colony.");
        }
        final String path = upgrade == null ? installed.path() : upgrade;
        return loadApproval(source, colony, level, anchor, installed.pack(), path, RotationMirror.valueOf(installed.rotation()), installed, List.of());
    }

    private int setRoadPurpose(final CommandSourceStack source, final BlockPos anchor, final String value)
    {
        final ServerLevel level = source.getLevel();
        final IColony colony = IColonyManager.getInstance().getColonyByPosFromWorld(level, anchor);
        if (colony == null || !authorized(source, colony))
        {
            return refuse(source, "Manage Huts permission is required in the site's colony.");
        }
        final var purpose = PublicWorksSites.Purpose.fromId(value);
        if (purpose == null)
        {
            return refuse(source, "Use rural, residential, industrial, main, military, civic, or unclassified.");
        }
        final var design = installed(colony, level, anchor);
        if (design == null || kind(design.path()) != Kind.ROAD)
        {
            return refuse(source, "Assign a purpose at an installed, tracked native road controller.");
        }
        PublicWorksSites.get(level).purpose(colony.getID(), anchor, purpose);
        source.sendSuccess(() -> Component.literal("Road at " + anchor.toShortString() + " classified as " + purpose.id() + "."), true);
        return 1;
    }

    private static PublicWorksSites.Design installed(final IColony colony, final ServerLevel level, final BlockPos anchor)
    {
        final var site = PublicWorksSites.get(level).get(colony.getID(), anchor);
        if (site == null || !(level.getBlockEntity(anchor) instanceof TileEntityDecorationController controller)
              || controller.getBlueprintPath() == null)
        {
            return null;
        }
        return site.current(controller.getPackName(), controller.getBlueprintPath().replace('\\', '/'), controller.getRotationMirror().name());
    }

    private int loadApproval(final CommandSourceStack source, final IColony colony, final ServerLevel level, final BlockPos anchor,
      final String pack, final String path, final RotationMirror rotation, final PublicWorksSites.Design previous,
      final List<NetworkDesign> connecting)
    {
        final var key = ColonyAutopilot.colonyKey(colony);
        final var requester = source.getPlayer();
        StructurePacks.getBlueprintFuture(pack, path, level.registryAccess()).orTimeout(10, TimeUnit.SECONDS)
          .thenCompose(blueprint -> {
              if (previous == null || previous.path().equals(path))
              {
                  return CompletableFuture.completedFuture(new Schematics(blueprint, blueprint));
              }
              return StructurePacks.getBlueprintFuture(pack, previous.path(), level.registryAccess()).orTimeout(10, TimeUnit.SECONDS)
                .thenApply(original -> new Schematics(blueprint, original));
          }).thenCombine(CompletableFuture.allOf(connecting.stream().map(NetworkDesign::future).toArray(CompletableFuture[]::new)),
            (schematics, ignored) -> schematics).whenComplete((schematics, failure) -> level.getServer().execute(() -> {
              approvals.remove(key);
              if (requester != null && level.getServer().getPlayerList().getPlayer(requester.getUUID()) != requester)
              {
                  return;
              }
              if (IColonyManager.getInstance().getColonyByPosFromWorld(level, anchor) != colony || !authorized(source, colony)
                    || (previous == null ? !pack.equals(colony.getStructurePack()) : !previous.equals(installed(colony, level, anchor))))
              {
                  refuse(source, "The site colony, style, or permission changed during the blueprint check.");
                  return;
              }
              if (failure != null || schematics.target() == null || schematics.original() == null)
              {
                  refuse(source, "The infrastructure blueprint is unavailable in " + pack + ".");
                  return;
              }
              try
              {
                  if (!connecting.isEmpty())
                  {
                      if (!networkEnabled(colony))
                      {
                          refuse(source, "The road network was disabled during approval.");
                          return;
                      }
                      final var target = schematics.target();
                      target.setRotationMirror(rotation, level);
                      final var route = PublicWorksNetwork.authored(target, anchor);
                      if (!readRoadNetwork(colony, level, connecting, false).linksSeparatedRoads(route.road()))
                      {
                          refuse(source, "This rotation and location do not join two distinct loaded road groups through a walkable lane.");
                          return;
                      }
                  }
                  final String refusal = commission(colony, level, pack, path, anchor, rotation, schematics, previous);
                  if (refusal == null)
                  {
                      source.sendSuccess(() -> Component.literal("Approved a native Builder work order for " + name(path) + " at "
                        + anchor.toShortString() + ". MineColonies will request the materials."), true);
                  }
                  else
                  {
                      refuse(source, refusal);
                  }
              }
              catch (final RuntimeException invalid)
              {
                  ColonyAutopilot.LOGGER.warn("Could not commission public works {} in {}", path, colony.getName(), invalid);
                  refuse(source, "The infrastructure blueprint or work order could not be validated.");
              }
          }));
        source.sendSuccess(() -> Component.literal("Checking the infrastructure blueprint and site for " + colony.getName() + "."), false);
        return 1;
    }

    private record Schematics(Blueprint target, Blueprint original)
    {
    }

    private static Kind kind(final String path)
    {
        if (path == null || path.length() > 160)
        {
            return null;
        }
        if (ARTILLERY_PATHS.contains(path)) { return Kind.PLATFORM; }
        final var matcher = INFRASTRUCTURE_PATH.matcher(path);
        if (!matcher.matches())
        {
            return null;
        }
        return switch (matcher.group(1))
        {
            case "bridge", "bridges" -> Kind.BRIDGE;
            case "roads" -> {
                final String file = name(path).toLowerCase(Locale.ROOT);
                yield file.contains("bridge") ? Kind.BRIDGE : file.contains("tunnel") ? Kind.UNDERGROUND : Kind.ROAD;
            }
            default -> Kind.UNDERGROUND;
        };
    }

    static String dashboardKind(final String path)
    {
        final Kind kind = kind(path == null ? null : path.replace('\\', '/'));
        if (kind == null)
        {
            return null;
        }
        return switch (kind)
        {
            case ROAD -> "road";
            case WALL -> "wall";
            case BRIDGE -> "bridge";
            case UNDERGROUND -> "tunnel";
            case PLATFORM -> "artillery platform";
        };
    }

    static PublicWorksSites.Design installedSite(final IColony colony, final ServerLevel level, final BlockPos anchor)
    {
        return level.isLoaded(anchor) ? installed(colony, level, anchor) : null;
    }

    static boolean nextTier(final String current, final String candidate)
    {
        if (kind(current) != Kind.ROAD || kind(candidate) != Kind.ROAD)
        {
            return false;
        }
        final var previous = ROAD_TIER.matcher(current);
        final var next = ROAD_TIER.matcher(candidate);
        return previous.matches() && next.matches() && previous.group(1).equals(next.group(1))
          && next.group(2).charAt(0) == previous.group(2).charAt(0) + 1;
    }

    private static boolean authorized(final CommandSourceStack source, final IColony colony)
    {
        return source.hasPermission(2) && source.getPlayer() == null || source.getPlayer() != null
          && (com.backwards.colonyautopilot.net.SettingsPayloads.mayAdminister(source.getPlayer())
              || colony.getPermissions().hasPermission(source.getPlayer(), Action.MANAGE_HUTS));
    }

    private static int refuse(final CommandSourceStack source, final String reason)
    {
        source.sendFailure(Component.literal(reason));
        return 0;
    }

    private static String name(final String path)
    {
        return path.substring(path.lastIndexOf('/') + 1, path.length() - ".blueprint".length());
    }

    private static boolean enabled(final IColony colony)
    {
        return AutopilotConfig.live(colony, AutopilotConfig.COOP_ENABLED) && AutopilotConfig.get(colony, AutopilotConfig.COOP_PUBLIC_WORKS);
    }

    private static boolean automaticEnabled(final IColony colony)
    {
        return enabled(colony) && AutopilotConfig.get(colony, AutopilotConfig.COOP_PUBLIC_WORKS_MAINTENANCE)
          && AutopilotConfig.get(colony, AutopilotConfig.COOP_PUBLIC_WORKS_AUTO_MAINTENANCE);
    }

    private static boolean owned(final WorkOrderDecoration order)
    {
        return order.getTranslationKey().startsWith(LABEL);
    }

    public static boolean automaticOrder(final IBuilderWorkOrder order)
    {
        return order instanceof WorkOrderDecoration && order.getWorkOrderType() == WorkOrderType.REPAIR
          && order.getTranslationKey().startsWith(AUTOMATIC_LABEL);
    }

    public static boolean automaticConnectorOrder(final IBuilderWorkOrder order)
    {
        return order instanceof WorkOrderDecoration && order.getWorkOrderType() == WorkOrderType.BUILD
          && order.getTranslationKey().startsWith(CONNECTOR_LABEL);
    }

    public static boolean waterBridgeOrder(final IBuilderWorkOrder order)
    {
        return order instanceof WorkOrderDecoration && order.getWorkOrderType() == WorkOrderType.BUILD
          && order.getTranslationKey().startsWith(WATER_BRIDGE_LABEL);
    }

    private static boolean coordinatedCrossingOrder(final IBuilderWorkOrder order)
    {
        return waterBridgeOrder(order) && order.getTranslationKey().startsWith(COORDINATED_CROSSING_LABEL);
    }

    public static boolean preparedCorridorOrder(final IBuilderWorkOrder order)
    {
        return order instanceof WorkOrderDecoration && order.getWorkOrderType() == WorkOrderType.BUILD
          && order.getTranslationKey().startsWith(CORRIDOR_LABEL);
    }

    private static boolean waterBridgesEnabled(final IColony colony)
    {
        return enabled(colony) && Kind.BRIDGE.enabled(colony) && AutopilotConfig.get(colony, AutopilotConfig.COOP_PUBLIC_WORKS_WATER_BRIDGES);
    }

    private static boolean coordinatedCrossingEnabled(final IColony colony)
    {
        return waterBridgesEnabled(colony) && CoordinatedSites.enabled(colony)
          && COORDINATED_BRIDGE_PACK.equals(colony.getStructurePack())
          && GovernorSettings.permits(colony, StrategicPolicy.Category.PLACEMENT)
          && GovernorSettings.permits(colony, StrategicPolicy.Category.ROADS);
    }

    private static boolean compatibleWaterBridge(final String pack, final String path)
    {
        return COORDINATED_BRIDGE_PACK.equals(pack) && COORDINATED_BRIDGE_PATH.equals(path);
    }

    private static String availability(final IColony colony)
    {
        if (!enabled(colony))
        {
            return "Native public works are disabled for this colony.";
        }
        return colony.getWorkManager().getWorkOrdersOfType(WorkOrderDecoration.class).stream().filter(PublicWorks::owned).count()
          >= AutopilotConfig.get(colony, AutopilotConfig.COOP_PUBLIC_WORKS_LIMIT) ? "The colony has reached its public works order limit." : null;
    }

    private String commission(final IColony colony, final ServerLevel level, final String pack, final String path, final BlockPos anchor,
      final RotationMirror rotation, final Schematics schematics, final PublicWorksSites.Design previous)
    {
        return commission(colony, level, pack, path, anchor, rotation, schematics, previous, Commission.MANUAL);
    }

    private enum Commission
    {
        MANUAL, AUTOMATIC_REPAIR, CONNECTOR, COORDINATED_CROSSING, WALL
    }

    private String commission(final IColony colony, final ServerLevel level, final String pack, final String path, final BlockPos anchor,
      final RotationMirror rotation, final Schematics schematics, final PublicWorksSites.Design previous, final Commission mode)
    {
        final String hold = availability(colony);
        if (hold != null)
        {
            return hold;
        }
        final Kind kind = mode == Commission.WALL ? Kind.WALL : kind(path);
        if (kind == null || !kind.enabled(colony))
        {
            return "This infrastructure type is disabled for the colony.";
        }
        final Blueprint blueprint = schematics.target();
        if (!suitableSize(blueprint))
        {
            return "The blueprint exceeds the infrastructure size limit.";
        }
        if (blueprint.getMissingMods() != null && blueprint.getMissingMods().length > 0)
        {
            return "The blueprint requires missing mods: " + String.join(", ", blueprint.getMissingMods());
        }
        if (blueprint.getEntities().length != 0)
        {
            return "The infrastructure blueprint contains entities.";
        }
        final WorkOrderType operation = previous == null ? WorkOrderType.BUILD
          : path.equals(previous.path()) ? WorkOrderType.REPAIR : WorkOrderType.UPGRADE;
        if (previous != null && !AutopilotConfig.get(colony, AutopilotConfig.COOP_PUBLIC_WORKS_MAINTENANCE))
        {
            return "Public works maintenance is disabled for this colony.";
        }
        blueprint.setRotationMirror(rotation, level);
        final BlockPos start = anchor.subtract(blueprint.getPrimaryBlockOffset());
        final BlockPos end = start.offset(blueprint.getSizeX() - 1, blueprint.getSizeY() - 1, blueprint.getSizeZ() - 1);
        final var worksite = new SiteSelector.Footprint(start.getX(), start.getZ(), end.getX(), end.getZ());
        if (protectedPlot(colony, level, worksite, previous == null ? null : anchor) || !colonyGround(colony, level, start, end))
        {
            return "The rotated footprint overlaps reserved land, a native work order, a protected area, or unloaded land.";
        }
        if (previous != null && (!start.equals(previous.start()) || !end.equals(previous.end())))
        {
            return "The blueprint's rotated footprint no longer matches the original approval.";
        }
        boolean waterBridge = false;
        String unsafe = mode == Commission.COORDINATED_CROSSING ? checkWaterBridge(colony, level, anchor, start, end, blueprint, false)
          : mode == Commission.AUTOMATIC_REPAIR ? null : previous == null ? checkSite(level, blueprint, start, anchor, kind)
          : checkMaintenance(level, schematics, start, anchor, rotation);
        if (unsafe == null && mode == Commission.CONNECTOR)
        {
            unsafe = connectorObstruction(level, blueprint, start, anchor);
        }
        if (unsafe != null && mode != Commission.COORDINATED_CROSSING && previous == null && kind == Kind.BRIDGE
              && waterBridgesEnabled(colony) && compatibleWaterBridge(pack, path))
        {
            unsafe = checkWaterBridge(colony, level, anchor, start, end, blueprint, false);
            waterBridge = unsafe == null;
        }
        if (unsafe != null)
        {
            return unsafe;
        }
        final int oldTier = previous == null ? 0 : com.minecolonies.api.util.Utils.getBlueprintLevel(previous.path());
        final String label = switch (mode)
        {
            case AUTOMATIC_REPAIR -> AUTOMATIC_LABEL;
            case CONNECTOR -> CONNECTOR_LABEL;
            case WALL -> LABEL + "first wall ";
            case COORDINATED_CROSSING -> COORDINATED_CROSSING_LABEL;
            case MANUAL -> waterBridge ? WATER_BRIDGE_LABEL : kind == Kind.UNDERGROUND ? CORRIDOR_LABEL : LABEL;
        };
        final var order = WorkOrderDecoration.create(operation, pack, path, label + name(path), anchor,
          rotation, Math.max(oldTier, 0));
        order.setBlueprint(blueprint, level);
        if (colony.getServerBuildingManager().getBuildings().values().stream().noneMatch(building -> building instanceof BuildingBuilder builder
              && level.isLoaded(builder.getID()) && !UpgradeDirector.tornDown(builder) && !builder.getAllAssignedCitizen().isEmpty()
              && order.canBuild(builder) && builder.getID().distSqr(anchor) <= SiteSelector.BUILDER_RANGE_SQ))
        {
            return "A loaded, staffed Builder's Hut in reach is required.";
        }
        if (mode == Commission.COORDINATED_CROSSING || mode == Commission.WALL || kind == Kind.PLATFORM)
        {
            final var planning = growth.colonyPlanning();
            final String materials = planning == null ? "waiting for native construction stock" : planning.constructionForecast().infrastructureHold(colony, level, order);
            if (materials != null) { return materials; }
        }
        final var sites = PublicWorksSites.get(level);
        final var grounds = ColonyGrounds.get(level);
        sites.prune(colony.getID(), grounds.decorations(colony.getID()).keySet());
        if (!sites.hasRoom(colony.getID(), anchor))
        {
            return "The colony has reached its saved public works site limit.";
        }
        colony.getWorkManager().addWorkOrder(order, false);
        if (order.getID() <= 0 || colony.getWorkManager().getWorkOrder(order.getID()) != order)
        {
            return "MineColonies declined the native public works order.";
        }
        final var design = new PublicWorksSites.Design(pack, path, rotation.name(), start, end);
        if (previous == null)
        {
            final BlockPos witness = witness(level, blueprint, start, anchor);
            grounds.addDecoration(colony.getID(), anchor, start.getX(), start.getZ(), end.getX(), end.getZ(),
              witness.getX(), witness.getY(), witness.getZ());
            sites.put(colony.getID(), anchor, new PublicWorksSites.Site(design, null));
        }
        else if (operation == WorkOrderType.UPGRADE)
        {
            final var current = sites.get(colony.getID(), anchor);
            sites.put(colony.getID(), anchor, new PublicWorksSites.Site(previous, design, false,
              current == null ? PublicWorksSites.Purpose.UNCLASSIFIED : current.purpose()));
        }
        return null;
    }

    private static boolean suitableSize(final Blueprint blueprint)
    {
        final int width = blueprint.getSizeX();
        final int height = blueprint.getSizeY();
        final int depth = blueprint.getSizeZ();
        return width > 0 && width <= MAX_WIDTH && height > 0 && height <= MAX_HEIGHT && depth > 0 && depth <= MAX_WIDTH
          && (long) width * height * depth <= MAX_VOLUME;
    }

    private static boolean automaticVolume(final PublicWorksSites.Design design)
    {
        final long x = 1L + design.end().getX() - design.start().getX();
        final long y = 1L + design.end().getY() - design.start().getY();
        final long z = 1L + design.end().getZ() - design.start().getZ();
        return x > 0 && y > 0 && z > 0 && x <= MAX_WIDTH && y <= MAX_HEIGHT && z <= MAX_WIDTH && x * y * z <= MAX_AUTOMATIC_VOLUME;
    }

    private record RoadDamage(int missing, String problem)
    {
    }

    private static RoadDamage automaticCheck(final IColony colony, final ServerLevel level, final BlockPos anchor,
      final PublicWorksSites.Design design, final Blueprint blueprint, final boolean active)
    {
        if (!automaticVolume(design) || !suitableSize(blueprint) || blueprint.getEntities().length != 0
              || blueprint.getMissingMods() != null && blueprint.getMissingMods().length != 0
              || blueprint.getRotationMirror() != RotationMirror.valueOf(design.rotation())
              || !(blueprint.getBlockState(blueprint.getPrimaryBlockOffset()).getBlock() instanceof BlockDecorationController))
        {
            return new RoadDamage(0, "unsupported automatic road design at " + anchor.toShortString());
        }
        final BlockPos start = anchor.subtract(blueprint.getPrimaryBlockOffset());
        final BlockPos end = start.offset(blueprint.getSizeX() - 1, blueprint.getSizeY() - 1, blueprint.getSizeZ() - 1);
        if (!start.equals(design.start()) || !end.equals(design.end()) || !colonyGround(colony, level, start, end))
        {
            return new RoadDamage(0, "road footprint changed or its land is unavailable at " + anchor.toShortString());
        }
        if (ProtectedZones.get(level).boxesFor(colony.getID()).stream().anyMatch(plot ->
              plot.intersects(start.getX(), start.getZ(), end.getX(), end.getZ())))
        {
            return new RoadDamage(0, "protected road plot at " + anchor.toShortString());
        }
        if (!active)
        {
            TickBudget.spend(blueprint.getSizeX() * blueprint.getSizeY() * blueprint.getSizeZ());
        }
        int missing = 0;
        for (final BlockPos relative : positions(blueprint))
        {
            final BlockPos at = start.offset(relative);
            if (at.equals(anchor))
            {
                continue;
            }
            final var before = level.getBlockState(at);
            final var expected = blueprint.getBlockState(relative);
            if (invalidBlueprintBlock(blueprint, relative, expected, false, false) || expected.getBlock() instanceof FallingBlock
                  || !before.getFluidState().isEmpty() || before.is(DANGEROUS) || before.hasBlockEntity())
            {
                return new RoadDamage(0, "unsafe block prevents automatic road repair at " + at.toShortString());
            }
            if (before == expected || before.isAir() && expected.isAir())
            {
                continue;
            }
            if (expected.is(com.ldtteam.structurize.blocks.ModBlocks.blockSubstitution.get())
                  && (before.isAir() || naturalGround(before))
                  || expected.is(com.ldtteam.structurize.blocks.ModBlocks.blockSolidSubstitution.get())
                  && naturalGround(before) && BlockUtils.isGoodFloorBlock(before))
            {
                continue;
            }
            if (active && before.is(ModBlocks.blockConstructionTape) && expected.isAir())
            {
                continue;
            }
            if (before.isAir() && !expected.isAir() && !placeholder(expected)
                  && BuiltInRegistries.BLOCK.getKey(expected.getBlock()).getNamespace().equals("minecraft")
                  && (expected.getBlock() instanceof SlabBlock || expected.getBlock() instanceof StairBlock
                  || expected.getBlock() instanceof TorchBlock || expected.is(Blocks.WALL_TORCH)
                  || Block.isShapeFullBlock(expected.getCollisionShape(level, at))) && expected.canSurvive(level, at))
            {
                missing++;
                continue;
            }
            return new RoadDamage(0, "player addition, unsafe missing block or changed support at " + at.toShortString());
        }
        return new RoadDamage(missing, null);
    }

    public static boolean mayContinueAutomaticRepair(final BuildingBuilder builder, final IBuilderWorkOrder order)
    {
        final IColony colony = builder.getColony();
        if (!(colony.getWorld() instanceof ServerLevel level))
        {
            return false;
        }
        final var key = ColonyAutopilot.colonyKey(colony);
        final BlockPos anchor = order.getLocation();
        if (!automaticEnabled(colony))
        {
            AUTOMATIC_HOLDS.put(key, "automatic road repair is paused while disabled");
            return false;
        }
        final var design = level.isLoaded(anchor) ? installed(colony, level, anchor) : null;
        final Blueprint blueprint = order.getBlueprint();
        if (design == null || blueprint == null || !design.path().equals(order.getStructurePath().replace('\\', '/'))
              || !design.pack().equals(order.getStructurePack()) || !design.rotation().equals(order.getRotationMirror().name()))
        {
            AUTOMATIC_HOLDS.put(key, "waiting for its original loaded road at " + anchor.toShortString());
            return false;
        }
        final String problem = !order.isClaimed() || !builder.getID().equals(order.getClaimedBy())
          || colony.getWorkManager().getWorkOrder(order.getID()) != order ? "waiting for native ownership at " + anchor.toShortString()
          : automaticCheck(colony, level, anchor, design, blueprint, true).problem();
        if (problem != null)
        {
            AUTOMATIC_HOLDS.put(key, problem);
            return false;
        }
        AUTOMATIC_HOLDS.remove(key);
        return true;
    }

    public static boolean mayContinueWaterBridge(final BuildingBuilder builder, final IBuilderWorkOrder order)
    {
        final IColony colony = builder.getColony();
        if (!(colony.getWorld() instanceof ServerLevel level))
        {
            return false;
        }
        final var key = ColonyAutopilot.colonyKey(colony);
        final BlockPos anchor = order.getLocation();
        final Blueprint blueprint = order.getBlueprint();
        final var sites = PublicWorksSites.find(level);
        final var site = sites == null ? null : sites.get(colony.getID(), anchor);
        final String path = order.getStructurePath().replace('\\', '/');
        final var design = site == null ? null : site.current(order.getStructurePack(), path, order.getRotationMirror().name());
        final String problem;
        if (!waterBridgesEnabled(colony) || coordinatedCrossingOrder(order) && !coordinatedCrossingEnabled(colony))
        {
            problem = "dry-deck bridge work is paused while disabled";
        }
        else if (design == null || blueprint == null || !compatibleWaterBridge(design.pack(), design.path())
              || !builder.getID().equals(order.getClaimedBy()) || colony.getWorkManager().getWorkOrder(order.getID()) != order
              || blueprint.getRotationMirror() != order.getRotationMirror())
        {
            problem = "waiting for the original dry-deck bridge at " + anchor.toShortString();
        }
        else
        {
            problem = checkWaterBridge(colony, level, anchor, design.start(), design.end(), blueprint, true);
            if (problem == null && coordinatedCrossingOrder(order)
                  && CoordinatedSites.workShields(colony, level, null).stream().anyMatch(footprint ->
                    footprint.intersects(design.start().getX(), design.start().getZ(), design.end().getX(), design.end().getZ())))
            {
                BRIDGE_HOLDS.put(key, "the coordinated bridge enters protected operating land");
                return false;
            }
        }
        if (problem != null)
        {
            BRIDGE_HOLDS.put(key, problem);
            return false;
        }
        BRIDGE_HOLDS.remove(key);
        return true;
    }

    public static boolean mayContinuePreparedCorridor(final BuildingBuilder builder, final IBuilderWorkOrder order)
    {
        return mayContinuePreparedWork(builder, order, false);
    }

    public static boolean mayContinueAutomaticConnector(final BuildingBuilder builder, final IBuilderWorkOrder order)
    {
        return mayContinuePreparedWork(builder, order, true);
    }

    private static boolean mayContinuePreparedWork(final BuildingBuilder builder, final IBuilderWorkOrder order, final boolean connector)
    {
        final IColony colony = builder.getColony();
        if (!(colony.getWorld() instanceof ServerLevel level))
        {
            return false;
        }
        final var key = ColonyAutopilot.colonyKey(colony);
        final BlockPos anchor = order.getLocation();
        final var sites = PublicWorksSites.find(level);
        final var site = sites == null ? null : sites.get(colony.getID(), anchor);
        final Blueprint blueprint = order.getBlueprint();
        final var design = site == null ? null : site.current(order.getStructurePack(), order.getStructurePath().replace('\\', '/'),
          order.getRotationMirror().name());
        final String problem;
        if (connector ? !autoConnectEnabled(colony) : !enabled(colony) || !Kind.UNDERGROUND.enabled(colony))
        {
            problem = "waiting because " + (connector ? "automatic connectors are disabled" : "prepared corridors are disabled");
        }
        else if (design == null || blueprint == null || !suitableSize(blueprint) || blueprint.getRotationMirror() != order.getRotationMirror()
              || !builder.getID().equals(order.getClaimedBy()) || colony.getWorkManager().getWorkOrder(order.getID()) != order)
        {
            problem = "waiting for the original approved native order at " + anchor.toShortString();
        }
        else
        {
            final BlockPos start = anchor.subtract(blueprint.getPrimaryBlockOffset());
            final BlockPos end = start.offset(blueprint.getSizeX() - 1, blueprint.getSizeY() - 1, blueprint.getSizeZ() - 1);
            final var footprint = new SiteSelector.Footprint(start.getX(), start.getZ(), end.getX(), end.getZ());
            if (!start.equals(design.start()) || !end.equals(design.end()) || !colonyGround(colony, level, start, end)
                  || ProtectedZones.get(level).boxesFor(colony.getID()).stream().anyMatch(plot -> intersects(footprint, plot)))
            {
                problem = "the original footprint is unloaded or protected";
            }
            else
            {
                problem = connector ? connectorObstruction(level, blueprint, start, anchor) : corridorObstruction(level, blueprint, start);
            }
        }
        final var holds = connector ? CONNECTOR_HOLDS : CORRIDOR_HOLDS;
        if (problem == null)
        {
            holds.remove(key);
            return true;
        }
        holds.put(key, problem);
        return false;
    }

    private static String connectorObstruction(final ServerLevel level, final Blueprint blueprint, final BlockPos start, final BlockPos anchor)
    {
        if (!protectedFromFallingBlocks(level, blueprint, start))
        {
            return "the connector needs stable terrain supports";
        }
        for (final BlockPos relative : positions(blueprint))
        {
            final BlockPos at = start.offset(relative);
            final var before = level.getBlockState(at);
            final var expected = blueprint.getBlockState(relative);
            if (!before.getFluidState().isEmpty() || before.is(DANGEROUS) || before.hasBlockEntity() && !at.equals(anchor)
                  || !before.isAir() && !matchingBridgeBlock(before, expected, at.equals(anchor))
                  && !matchingNativeRoadShape(before, expected)
                  && !(naturalGround(before) && (placeholder(expected) || at.getY() < anchor.getY()
                    && (!expected.isAir() || at.getY() == anchor.getY() - 1))))
            {
                return "the prepared road would disturb a block at " + at.toShortString();
            }
        }
        return null;
    }

    public static boolean mayExcavateConnectorGround(final BuildingBuilder builder, final IBuilderWorkOrder order, final BlockPos target)
    {
        final var blueprint = order.getBlueprint();
        final var anchor = order.getLocation();
        if (target == null || blueprint == null || target.getY() >= anchor.getY()
              || !mayContinueAutomaticConnector(builder, order) || !(builder.getColony().getWorld() instanceof ServerLevel level))
        {
            return false;
        }
        final var relative = target.subtract(anchor.subtract(blueprint.getPrimaryBlockOffset()));
        return relative.getX() >= 0 && relative.getX() < blueprint.getSizeX()
          && relative.getY() >= 0 && relative.getY() < blueprint.getSizeY()
          && relative.getZ() >= 0 && relative.getZ() < blueprint.getSizeZ()
          && naturalGround(level.getBlockState(target)) && !placeholder(blueprint.getBlockState(relative))
          && (!blueprint.getBlockState(relative).isAir() || target.getY() == anchor.getY() - 1);
    }

    private static boolean matchingNativeRoadShape(final BlockState live, final BlockState expected)
    {
        if (!live.is(expected.getBlock()))
        {
            return false;
        }
        // Native neighbor updates recompute connection shapes while the rest of the road is still under construction.
        if (live.getBlock() instanceof net.minecraft.world.level.block.WallBlock)
        {
            return live.setValue(BlockStateProperties.UP, expected.getValue(BlockStateProperties.UP))
              .setValue(BlockStateProperties.NORTH_WALL, expected.getValue(BlockStateProperties.NORTH_WALL))
              .setValue(BlockStateProperties.EAST_WALL, expected.getValue(BlockStateProperties.EAST_WALL))
              .setValue(BlockStateProperties.SOUTH_WALL, expected.getValue(BlockStateProperties.SOUTH_WALL))
              .setValue(BlockStateProperties.WEST_WALL, expected.getValue(BlockStateProperties.WEST_WALL)) == expected;
        }
        if (live.getBlock() instanceof net.minecraft.world.level.block.IronBarsBlock)
        {
            return live.setValue(BlockStateProperties.NORTH, expected.getValue(BlockStateProperties.NORTH))
              .setValue(BlockStateProperties.EAST, expected.getValue(BlockStateProperties.EAST))
              .setValue(BlockStateProperties.SOUTH, expected.getValue(BlockStateProperties.SOUTH))
              .setValue(BlockStateProperties.WEST, expected.getValue(BlockStateProperties.WEST)) == expected;
        }
        return live.is(Blocks.RAIL) && live.setValue(BlockStateProperties.RAIL_SHAPE, expected.getValue(BlockStateProperties.RAIL_SHAPE)) == expected;
    }

    private static String corridorObstruction(final ServerLevel level, final Blueprint blueprint, final BlockPos start)
    {
        if (!protectedFromFallingBlocks(level, blueprint, start))
        {
            return "the prepared corridor needs stable supports";
        }
        for (final BlockPos relative : positions(blueprint))
        {
            final BlockPos at = start.offset(relative);
            final var before = level.getBlockState(at);
            if (before.isAir())
            {
                continue;
            }
            final var expected = blueprint.getBlockState(relative);
            if (!before.getFluidState().isEmpty() || before.is(DANGEROUS)
                  || !matchingBridgeBlock(before, expected, false) && !(placeholder(expected) && naturalGround(before))
                  || before.hasBlockEntity() && !matchingCorridorData(level, blueprint, at, relative))
            {
                return "the prepared corridor would disturb a block at " + at.toShortString();
            }
        }
        return null;
    }

    private static boolean matchingCorridorData(final ServerLevel level, final Blueprint blueprint, final BlockPos world, final BlockPos relative)
    {
        final var expected = blueprint.getTileEntityData(world, relative);
        final var installed = level.getBlockEntity(world);
        if (expected == null || installed == null || !ORNAMENT_TEXTURE.toString().equals(expected.getString("id")))
        {
            return false;
        }
        final var found = installed.saveWithFullMetadata(level.registryAccess());
        return ORNAMENT_TEXTURE.toString().equals(found.getString("id")) && expected.getCompound("textureData").equals(found.getCompound("textureData"));
    }

    private boolean protectedPlot(final IColony colony, final ServerLevel level, final SiteSelector.Footprint site, final BlockPos ownSite)
    {
        if (colony.getServerBuildingManager().getBuildings().values().stream().map(SiteSelector::boxOf).anyMatch(box -> intersects(site, box))
              || growth.sacredGround(colony, ownSite).stream().anyMatch(box -> intersects(site, box))
              || growth.doorstepZones(colony, level).stream().anyMatch(box -> intersects(site, box))
              || ProtectedZones.get(level).boxesFor(colony.getID()).stream().anyMatch(box -> intersects(site, box))
              || DashboardSiteSettings.pinnedRoadFootprints(colony).stream().anyMatch(box -> intersects(site, box)))
        {
            return true;
        }
        if (ColonyGrounds.get(level).roads(colony.getID()).values().stream().flatMap(List::stream)
              .anyMatch(road -> contains(site, road)))
        {
            return true;
        }
        return colony.getWorkManager().getWorkOrders().values().stream().anyMatch(order -> {
            final AABB bounds = order.getBoundingBox();
            return bounds.getXsize() == 0 && bounds.getZsize() == 0
              ? site.intersects(order.getLocation().getX() - MAX_WIDTH, order.getLocation().getZ() - MAX_WIDTH,
                order.getLocation().getX() + MAX_WIDTH, order.getLocation().getZ() + MAX_WIDTH)
              : site.intersects((int) Math.floor(bounds.minX), (int) Math.floor(bounds.minZ), (int) Math.floor(bounds.maxX), (int) Math.floor(bounds.maxZ));
        });
    }

    private static boolean intersects(final SiteSelector.Footprint first, final SiteSelector.Footprint second)
    {
        return first.intersects(second.minX(), second.minZ(), second.maxX(), second.maxZ());
    }

    private static boolean contains(final SiteSelector.Footprint site, final BlockPos pos)
    {
        return site.intersects(pos.getX(), pos.getZ(), pos.getX(), pos.getZ());
    }

    private static boolean colonyGround(final IColony colony, final ServerLevel level, final BlockPos start, final BlockPos end)
    {
        if (level.isOutsideBuildHeight(start) || level.isOutsideBuildHeight(end) || !level.getWorldBorder().isWithinBounds(start)
              || !level.getWorldBorder().isWithinBounds(end))
        {
            return false;
        }
        for (int x = start.getX() >> 4; x <= end.getX() >> 4; x++)
        {
            for (int z = start.getZ() >> 4; z <= end.getZ() >> 4; z++)
            {
                final BlockPos cell = new BlockPos(x << 4, start.getY(), z << 4);
                if (!level.isLoaded(cell) || IColonyManager.getInstance().getColonyByPosFromWorld(level, cell) != colony)
                {
                    return false;
                }
            }
        }
        return true;
    }

    private static String checkSite(final ServerLevel level, final Blueprint blueprint, final BlockPos start, final BlockPos anchor, final Kind kind)
    {
        if (!level.getBlockState(anchor).isAir() || kind != Kind.UNDERGROUND && kind != Kind.WALL
              && !(blueprint.getBlockState(blueprint.getPrimaryBlockOffset()).getBlock() instanceof BlockDecorationController))
        {
            return "This infrastructure needs a prepared, empty anchor.";
        }
        if (kind == Kind.BRIDGE)
        {
            return checkBridge(level, blueprint, start, anchor);
        }
        if (kind == Kind.UNDERGROUND && !protectedFromFallingBlocks(level, blueprint, start))
        {
            return "A prepared corridor needs support for each falling blueprint block.";
        }
        for (final BlockPos relative : BlockPos.betweenClosed(BlockPos.ZERO,
          new BlockPos(blueprint.getSizeX() - 1, blueprint.getSizeY() - 1, blueprint.getSizeZ() - 1)))
        {
            final BlockPos at = start.offset(relative);
            final BlockState before = level.getBlockState(at);
            final BlockState after = blueprint.getBlockState(relative);
            final boolean controller = anchor.equals(at);
            if (kind == Kind.PLATFORM && at.getY() == anchor.getY()
                  && (!level.isLoaded(at.below()) || !level.getBlockState(at.below()).getFluidState().isEmpty()
                      || !level.getBlockState(at.below()).isFaceSturdy(level, at.below(), Direction.UP)))
            {
                return "The paid platform needs a stable loaded foundation below " + at.toShortString() + ".";
            }
            if (!before.getFluidState().isEmpty() || before.hasBlockEntity() || before.is(DANGEROUS)
                  || invalidBlueprintBlock(blueprint, relative, after, controller, kind == Kind.UNDERGROUND || kind == Kind.WALL)
                  || (!before.isAir() && !naturalGround(before)))
            {
                return "Unsafe terrain, an existing structure, or an unsupported blueprint block at " + at.toShortString() + ".";
            }
            if (kind == Kind.UNDERGROUND && !before.isAir() && (after.isAir() || !placeholder(after) && !before.is(after.getBlock())))
            {
                return "The prepared underground corridor would require excavation at " + at.toShortString() + ".";
            }
            if (kind == Kind.ROAD && before.isAir() && at.getY() < anchor.getY() - 1 && !after.isAir()
                  && !after.is(com.ldtteam.structurize.blocks.ModBlocks.blockSubstitution.get()))
            {
                return "This road would span a cavity below " + at.toShortString() + ".";
            }
            if (kind == Kind.ROAD && !after.isAir() && at.getY() == anchor.getY() - 1 && !before.isFaceSturdy(level, at, Direction.UP))
            {
                final BlockPos support = at.below();
                if (level.isOutsideBuildHeight(support) || !level.getBlockState(support).isFaceSturdy(level, support, Direction.UP))
                {
                    return "The road lacks a ground surface at " + at.toShortString() + ".";
                }
            }
        }
        return null;
    }

    private static boolean protectedFromFallingBlocks(final ServerLevel level, final Blueprint blueprint, final BlockPos start)
    {
        for (final BlockPos relative : positions(blueprint))
        {
            if (!(blueprint.getBlockState(relative).getBlock() instanceof FallingBlock))
            {
                continue;
            }
            final BlockPos lower = relative.below();
            final BlockPos worldSupport = start.offset(lower);
            final var nativeSupport = level.getBlockState(worldSupport);
            if (nativeSupport.isFaceSturdy(level, worldSupport, Direction.UP))
            {
                continue;
            }
            if (lower.getY() < 0 || !blueprint.getBlockState(lower).isFaceSturdy(level, worldSupport, Direction.UP))
            {
                return false;
            }
        }
        return true;
    }

    private static String checkBridge(final ServerLevel level, final Blueprint bridge, final BlockPos start, final BlockPos anchor)
    {
        final var offset = bridge.getPrimaryBlockOffset();
        final int deckY = offset.getY() - 1;
        if (deckY < 0 || bridge.getSizeX() > 12 || bridge.getSizeZ() > 12)
        {
            return "The bridge needs an identifiable short straight deck immediately below its controller.";
        }
        if (start.getY() + deckY - 2 < level.getMinBuildHeight() || start.getY() + deckY + 2 >= level.getMaxBuildHeight())
        {
            return "The bridge needs space above and below its deck.";
        }
        boolean safeLane = false;
        for (final Direction.Axis axis : List.of(Direction.Axis.X, Direction.Axis.Z))
        {
            final boolean alongX = axis == Direction.Axis.X;
            final int length = alongX ? bridge.getSizeX() : bridge.getSizeZ();
            final int width = alongX ? bridge.getSizeZ() : bridge.getSizeX();
            for (int lane = 0; !safeLane && lane < width && length >= 3; lane++)
            {
                safeLane = safeBridgeLane(level, bridge, start, anchor, deckY, alongX, lane, length);
            }
        }
        if (!safeLane)
        {
            return "The bridge needs an unobstructed deck lane, solid banks and approaches, and a shallow, dry gap.";
        }
        for (final BlockPos relative : positions(bridge))
        {
            final BlockPos at = start.offset(relative);
            final var before = level.getBlockState(at);
            final var after = bridge.getBlockState(relative);
            if (!before.isAir() || invalidBlueprintBlock(bridge, relative, after, at.equals(anchor), false)
                  || after.getBlock() instanceof FallingBlock || after.is(com.ldtteam.structurize.blocks.ModBlocks.blockSolidSubstitution.get()))
            {
                return "Bridge work would alter existing terrain or use an unsupported block at " + at.toShortString() + ".";
            }
        }
        return null;
    }

    private static boolean safeBridgeLane(final ServerLevel level, final Blueprint bridge, final BlockPos start, final BlockPos anchor,
      final int deckY, final boolean alongX, final int lane, final int length)
    {
        boolean gap = false;
        int gapLength = 0;
        for (int along = 0; along < length; along++)
        {
            final BlockPos relative = alongX ? new BlockPos(along, deckY, lane) : new BlockPos(lane, deckY, along);
            final var deck = bridge.getBlockState(relative);
            final BlockPos at = start.offset(relative);
            if (!(deck.getBlock() instanceof SlabBlock || deck.getBlock() instanceof StairBlock || deck.isFaceSturdy(level, at, Direction.UP))
                  || placeholder(deck) || deck.getBlock() instanceof FallingBlock
                  || !clearDeckHeadroom(bridge, relative.above(), start, anchor)
                  || !clearDeckHeadroom(bridge, relative.above(2), start, anchor))
            {
                return false;
            }
            final BlockPos support = at.below();
            final boolean bank = safeSupport(level, support);
            if (along == 0 || along == length - 1)
            {
                final Direction outward = alongX ? (along == 0 ? Direction.WEST : Direction.EAST)
                  : (along == 0 ? Direction.NORTH : Direction.SOUTH);
                final BlockPos approach = at.relative(outward);
                if (!bank || !level.isLoaded(approach) || !safeSupport(level, approach)
                      || !level.isEmptyBlock(approach.above()) || !level.isEmptyBlock(approach.above(2)))
                {
                    return false;
                }
            }
            gapLength = bank ? 0 : gapLength + 1;
            gap |= gapLength > 0;
            if (gapLength > 8 || !bank && (!level.getBlockState(support).isAir() || !safeSupport(level, support.below())))
            {
                return false;
            }
        }
        return gap;
    }

    private static boolean clearDeckHeadroom(final Blueprint bridge, final BlockPos relative, final BlockPos start, final BlockPos anchor)
    {
        if (relative.getY() >= bridge.getSizeY() || start.offset(relative).equals(anchor))
        {
            return true;
        }
        final var state = bridge.getBlockState(relative);
        return state.isAir() || state.getBlock() instanceof TorchBlock || state.is(Blocks.WALL_TORCH);
    }

    private static boolean safeSupport(final ServerLevel level, final BlockPos at)
    {
        final var state = level.getBlockState(at);
        return !state.hasBlockEntity() && !state.is(DANGEROUS) && state.getFluidState().isEmpty()
          && state.isFaceSturdy(level, at, Direction.UP);
    }

    private static String checkWaterBridge(final IColony colony, final ServerLevel level, final BlockPos anchor, final BlockPos start,
      final BlockPos end, final Blueprint bridge, final boolean active)
    {
        final BlockPos actualStart = anchor.subtract(bridge.getPrimaryBlockOffset());
        final BlockPos actualEnd = actualStart.offset(bridge.getSizeX() - 1, bridge.getSizeY() - 1, bridge.getSizeZ() - 1);
        if (bridge.getSizeX() > 12 || bridge.getSizeZ() > 12 || bridge.getSizeY() > 8 || bridge.getEntities().length != 0
              || !start.equals(actualStart) || !end.equals(actualEnd) || !colonyGround(colony, level, start, end)
              || level.isOutsideBuildHeight(start.below(2))
              || ProtectedZones.get(level).boxesFor(colony.getID()).stream().anyMatch(plot ->
                plot.intersects(start.getX(), start.getZ(), end.getX(), end.getZ())))
        {
            return "The dry-deck bridge footprint is unavailable or protected.";
        }
        if (bridge.getPrimaryBlockOffset().getY() != 1
              || !(bridge.getBlockState(bridge.getPrimaryBlockOffset()).getBlock() instanceof BlockDecorationController))
        {
            return "The bridge needs an identifiable lowest deck under its controller.";
        }
        for (final BlockPos relative : positions(bridge))
        {
            final BlockPos at = start.offset(relative);
            final var before = level.getBlockState(at);
            final var expected = bridge.getBlockState(relative);
            final boolean controller = anchor.equals(at);
            if (invalidBlueprintBlock(bridge, relative, expected, controller, false)
                  || expected.is(com.ldtteam.structurize.blocks.ModBlocks.blockSolidSubstitution.get())
                  || expected.getBlock() instanceof FallingBlock || !before.getFluidState().isEmpty() || before.is(DANGEROUS)
                  || !before.isAir() && (!active || !matchingBridgeBlock(before, expected, controller)))
            {
                return "Bridge work would disturb a block or fluid at " + at.toShortString() + ".";
            }
        }
        for (final Direction.Axis axis : List.of(Direction.Axis.X, Direction.Axis.Z))
        {
            final boolean alongX = axis == Direction.Axis.X;
            final int length = alongX ? bridge.getSizeX() : bridge.getSizeZ();
            final int width = alongX ? bridge.getSizeZ() : bridge.getSizeX();
            for (int lane = 0; lane < width && length >= 3; lane++)
            {
                if (safeWaterLane(level, bridge, start, anchor, alongX, lane, length))
                {
                    return null;
                }
            }
        }
        return "The bridge needs a clear lowest deck, two dry banks and approaches, and a shallow source-water gap completely below it.";
    }

    private static boolean matchingBridgeBlock(final BlockState before, final BlockState expected, final boolean controller)
    {
        if (before == expected || controller && before.is(expected.getBlock()))
        {
            return true;
        }
        if (!before.is(expected.getBlock()))
        {
            return false;
        }
        // Native placement and ordinary neighbor updates can change these shape properties.
        if (before.getBlock() instanceof StairBlock)
        {
            return before.setValue(StairBlock.SHAPE, expected.getValue(StairBlock.SHAPE)) == expected;
        }
        if (before.getBlock() instanceof net.minecraft.world.level.block.FenceBlock)
        {
            return before.setValue(BlockStateProperties.NORTH, expected.getValue(BlockStateProperties.NORTH))
              .setValue(BlockStateProperties.EAST, expected.getValue(BlockStateProperties.EAST))
              .setValue(BlockStateProperties.SOUTH, expected.getValue(BlockStateProperties.SOUTH))
              .setValue(BlockStateProperties.WEST, expected.getValue(BlockStateProperties.WEST)) == expected;
        }
        return false;
    }

    private static boolean safeWaterLane(final ServerLevel level, final Blueprint bridge, final BlockPos start, final BlockPos anchor,
      final boolean alongX, final int lane, final int length)
    {
        int water = 0;
        for (int along = 0; along < length; along++)
        {
            final BlockPos relative = alongX ? new BlockPos(along, 0, lane) : new BlockPos(lane, 0, along);
            final var deck = bridge.getBlockState(relative);
            final BlockPos at = start.offset(relative);
            final BlockPos below = at.below();
            if (!(deck.getBlock() instanceof SlabBlock || deck.getBlock() instanceof StairBlock || deck.isFaceSturdy(level, at, Direction.UP))
                  || !clearDeckHeadroom(bridge, relative.above(), start, anchor)
                  || !clearDeckHeadroom(bridge, relative.above(2), start, anchor))
            {
                return false;
            }
            if (along == 0 || along == length - 1)
            {
                final Direction outward = alongX ? (along == 0 ? Direction.WEST : Direction.EAST)
                  : (along == 0 ? Direction.NORTH : Direction.SOUTH);
                final BlockPos approach = at.relative(outward);
                if (!safeSupport(level, below) || !level.isLoaded(approach) || !safeSupport(level, approach)
                      || !level.isEmptyBlock(approach.above()) || !level.isEmptyBlock(approach.above(2)))
                {
                    return false;
                }
            }
            else if (!safeSupport(level, below))
            {
                final var state = level.getBlockState(below).getFluidState();
                if (!state.isSource() || !state.is(FluidTags.WATER) || !safeSupport(level, below.below()) || ++water > 8)
                {
                    return false;
                }
            }
        }
        return water > 0;
    }

    private static String checkMaintenance(final ServerLevel level, final Schematics schematics, final BlockPos start,
      final BlockPos anchor, final RotationMirror rotation)
    {
        final Blueprint target = schematics.target();
        final Blueprint original = schematics.original();
        original.setRotationMirror(rotation, level);
        if (original.getSizeX() != target.getSizeX() || original.getSizeY() != target.getSizeY() || original.getSizeZ() != target.getSizeZ()
              || !original.getPrimaryBlockOffset().equals(target.getPrimaryBlockOffset())
              || !(target.getBlockState(target.getPrimaryBlockOffset()).getBlock() instanceof BlockDecorationController))
        {
            return "The existing and replacement road designs must share the same controller and full rotated footprint.";
        }
        boolean changes = false;
        for (final BlockPos relative : positions(target))
        {
            final BlockPos at = start.offset(relative);
            final var before = level.getBlockState(at);
            final var after = target.getBlockState(relative);
            final var prior = original.getBlockState(relative);
            if (at.equals(anchor))
            {
                continue;
            }
            if (invalidBlueprintBlock(target, relative, after, false, false) || !before.getFluidState().isEmpty()
                  || before.is(DANGEROUS) || before.hasBlockEntity())
            {
                return "A protected or unsupported block prevents road maintenance at " + at.toShortString() + ".";
            }
            if (before == after || before == prior || before.isAir() || placeholder(after) && naturalGround(before))
            {
                changes |= !after.isAir() && !placeholder(after) && before != after;
                continue;
            }
            // The old solid support token delegates this cell's natural terrain to the schematic; the new tier owns its replacement.
            if (prior.is(com.ldtteam.structurize.blocks.ModBlocks.blockSolidSubstitution.get()) && naturalGround(before))
            {
                changes |= !placeholder(after) && before != after;
                continue;
            }
            return "A player alteration or unmatched block prevents road maintenance at " + at.toShortString() + ".";
        }
        return changes ? null : "The native road already matches this design.";
    }

    private static Iterable<BlockPos> positions(final Blueprint blueprint)
    {
        return BlockPos.betweenClosed(BlockPos.ZERO, new BlockPos(blueprint.getSizeX() - 1, blueprint.getSizeY() - 1, blueprint.getSizeZ() - 1));
    }

    private static boolean invalidBlueprintBlock(final Blueprint blueprint, final BlockPos relative, final BlockState after,
      final boolean anchor, final boolean allowOrnamentTexture)
    {
        if (!after.getFluidState().isEmpty() || after.is(DANGEROUS) || after.is(Blocks.JIGSAW) || after.is(Blocks.STRUCTURE_BLOCK)
              || after.is(com.ldtteam.structurize.blocks.ModBlocks.blockFluidSubstitution.get()))
        {
            return true;
        }
        if (!after.hasBlockEntity())
        {
            return false;
        }
        if (anchor && after.getBlock() instanceof BlockDecorationController)
        {
            return false;
        }
        final var data = blueprint.getTileEntityData(BlockPos.ZERO, relative);
        return !allowOrnamentTexture || data == null || !data.getString("id").equals(ORNAMENT_TEXTURE.toString())
          || !BuiltInRegistries.BLOCK.getKey(after.getBlock()).getNamespace().equals("domum_ornamentum");
    }

    private static boolean placeholder(final BlockState state)
    {
        return state.is(com.ldtteam.structurize.blocks.ModBlocks.blockSubstitution.get())
          || state.is(com.ldtteam.structurize.blocks.ModBlocks.blockSolidSubstitution.get());
    }

    private static boolean naturalGround(final BlockState state)
    {
        return state.is(BlockTags.DIRT) || state.is(Blocks.STONE) || state.is(Blocks.DEEPSLATE)
          || state.is(Blocks.ANDESITE) || state.is(Blocks.DIORITE) || state.is(Blocks.GRANITE);
    }

    private static BlockPos witness(final ServerLevel level, final Blueprint blueprint, final BlockPos start, final BlockPos anchor)
    {
        for (final BlockPos relative : BlockPos.betweenClosed(BlockPos.ZERO,
          new BlockPos(blueprint.getSizeX() - 1, blueprint.getSizeY() - 1, blueprint.getSizeZ() - 1)))
        {
            final BlockPos at = start.offset(relative);
            final BlockState state = blueprint.getBlockState(relative);
            if (!at.equals(anchor) && level.isEmptyBlock(at) && !state.isAir() && !state.canBeReplaced()
                  && !state.is(com.ldtteam.structurize.blocks.ModBlocks.blockSubstitution.get())
                  && !state.is(com.ldtteam.structurize.blocks.ModBlocks.blockSolidSubstitution.get()))
            {
                return at;
            }
        }
        return anchor;
    }

    List<String> status(final IColony colony)
    {
        final List<String> lines = new ArrayList<>();
        if (AutopilotConfig.get(colony, AutopilotConfig.BUILD_FIRST_WALL)) {
            var wall=walls.get(ColonyAutopilot.colonyKey(colony));
            lines.add("First wall · "+(wall==null?"waiting for public works review":wall.status));
        }
        final var orders = colony.getWorkManager().getWorkOrdersOfType(WorkOrderDecoration.class).stream().filter(PublicWorks::owned).toList();
        if (!enabled(colony) && orders.isEmpty())
        {
            return lines;
        }
        lines.add("Public works · " + orders.size() + " approved native infrastructure orders"
          + (approvals.contains(ColonyAutopilot.colonyKey(colony)) ? ", checking one blueprint" : ""));
        final var key = ColonyAutopilot.colonyKey(colony);
        final String bridgeHold = BRIDGE_HOLDS.get(key);
        if (bridgeHold != null && orders.stream().anyMatch(PublicWorks::waterBridgeOrder))
        {
            lines.add("Dry-deck bridge · " + bridgeHold);
        }
        final String corridorHold = CORRIDOR_HOLDS.get(key);
        if (corridorHold != null && orders.stream().anyMatch(PublicWorks::preparedCorridorOrder))
        {
            lines.add("Prepared corridor · " + corridorHold);
        }
        if (automaticEnabled(colony) || orders.stream().anyMatch(PublicWorks::automaticOrder))
        {
            final var review = maintenance.get(key);
            final String hold = AUTOMATIC_HOLDS.get(key);
            final String status = review == null ? "waiting for the first road inspection" : review.status;
            lines.add("Automatic road maintenance · " + (hold == null ? status : hold));
        }
        if (networkEnabled(colony))
        {
            final var network = networks.get(key);
            lines.add("Public works network · " + (network == null ? "waiting for the first road review" : network.status));
        }
        final var connectorHold = CONNECTOR_HOLDS.get(key);
        if (autoConnectEnabled(colony) || orders.stream().anyMatch(PublicWorks::automaticConnectorOrder))
        {
            final var network = networks.get(key);
            lines.add("Automatic road connection · " + (connectorHold != null ? connectorHold
              : network == null ? "waiting for the first road review" : network.connectionStatus));
        }
        for (final WorkOrderDecoration order : orders)
        {
            final var builder = order.isClaimed() ? colony.getServerBuildingManager().getBuilding(order.getClaimedBy()) : null;
            String waiting = " · waiting for a native Builder";
            if (builder instanceof BuildingBuilder crew)
            {
                waiting = " · Builder at " + crew.getID().toShortString();
                if (!crew.getNeededResources().isEmpty())
                {
                    waiting += " · " + crew.getNeededResources().size() + " material lines tracked at the Builder's Hut";
                }
            }
            final String path = order.getStructurePath().replace('\\', '/');
            final Kind kind = kind(path);
            lines.add((kind == null ? "Infrastructure" : kind.label) + " · " + order.getWorkOrderType().name().toLowerCase(Locale.ROOT)
              + " " + name(path) + " at " + order.getLocation().toShortString() + " · " + order.getStage() + waiting);
        }
        return List.copyOf(lines);
    }
}
