// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.workorders.WorkOrderType;
import com.minecolonies.api.eventbus.events.colony.ColonyDeletedModEvent;
import com.minecolonies.api.items.component.ColonyId;
import com.minecolonies.core.colony.workorders.WorkOrderBuilding;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Reads the live colony and lends temporary priorities to the existing directors. */
public final class EmergencyDirector
{
    static final int REVIEW_INTERVAL = 100;
    private static final int MAX_GAP = REVIEW_INTERVAL * 4;
    private static final int MAX_COLONY_ENTRIES = 512;
    private static final int MAX_ORDERS = 256;
    private static final int MAX_DIRTY_RAIDS = 512;
    private static final int RAID_CHECKS_PER_TICK = 4;
    private static final Observation ACTIVE_RAID = new Observation(true, true, "MineColonies reports an active raid");
    private static final Observation RAID_ENDED = new Observation(false, false, "MineColonies reports no active raid");
    private static final Map<ColonyId, Map<Kind, EmergencyState>> STATES = new HashMap<>();
    private static final Set<ColonyId> ACTIVE_RAIDS = new HashSet<>();
    private static final Set<ColonyId> DIRTY_RAIDS = new LinkedHashSet<>();
    private static final Set<String> FOOD_JOBS = Set.of("farmer", "fisherman", "baker", "cook", "chef", "planter");
    private static final Set<String> INDUSTRY = Set.of("sawmill", "stonemason", "stonesmeltery", "blacksmith", "smeltery", "mechanic");
    private final Map<ColonyId, Long> next = new HashMap<>();
    private final ColonyRota rota = new ColonyRota();
    private final ColonyEconomy economy;
    private final PublicWorks publicWorks;
    private int ticks;

    enum Kind
    {
        DEFENSE("Defense", "Staff eligible native guard posts and prioritize defensive gear"),
        FOOD("Food", "Prioritize staffed food sources and native deliveries"),
        MEDICAL("Medical", "Prioritize native Hospital staffing and remedies"),
        INFRASTRUCTURE("Infrastructure", "Prioritize verified repair work through native Builders"),
        LOGISTICS("Logistics", "Restore staff and routes for existing Warehouse deliveries"),
        STAFFING("Essential staffing", "Fill eligible native workplaces from available adults"),
        HOUSING("Housing", "Prioritize usable residences and existing housing assignments"),
        MATERIALS("Materials", "Protect essential stock and resolve the construction forecast"),
        INDUSTRY("Industry", "Restore a staffed native production source"),
        CONSTRUCTION("Essential construction", "Prioritize feasible essential work through the native Builder");

        final String label;
        final String response;

        Kind(final String label, final String response)
        {
            this.label = label;
            this.response = response;
        }
    }

    record Observation(boolean severe, boolean immediate, String detail) {}

    EmergencyDirector(final ColonyEconomy economy, final PublicWorks publicWorks)
    {
        this.economy = economy;
        this.publicWorks = publicWorks;
    }

    static boolean enabled(final IColony colony)
    {
        return AutopilotConfig.live(colony, AutopilotConfig.EMERGENCY_ENABLED);
    }

    void subscribeToMineColonies()
    {
        com.minecolonies.api.IMinecoloniesAPI.getInstance().getEventBus().subscribe(ColonyDeletedModEvent.class, event -> {
            final var colony = event.getColony();
            if (colony != null)
            {
                final var key = ColonyAutopilot.colonyKey(colony);
                STATES.remove(key);
                ACTIVE_RAIDS.remove(key);
                DIRTY_RAIDS.remove(key);
                next.remove(key);
            }
        });
    }

    @SubscribeEvent
    public void stopped(final ServerStoppedEvent event)
    {
        STATES.clear();
        ACTIVE_RAIDS.clear();
        DIRTY_RAIDS.clear();
        next.clear();
        ticks = 0;
    }

    @SubscribeEvent
    public void tick(final ServerTickEvent.Post event)
    {
        if (!AutopilotConfig.masterOn())
        {
            STATES.clear();
            ACTIVE_RAIDS.clear();
            DIRTY_RAIDS.clear();
            next.clear();
            return;
        }
        checkDirtyRaids(event.getServer());
        if (++ticks >= REVIEW_INTERVAL)
        {
            ticks = 0;
            final var live = rota.fill(event.getServer());
            STATES.keySet().retainAll(live);
            ACTIVE_RAIDS.retainAll(live);
            next.keySet().retainAll(live);
        }
        final IColony colony = rota.next(event.getServer());
        if (colony == null || !(colony.getWorld() instanceof ServerLevel level) || !level.isLoaded(colony.getCenter()))
        {
            return;
        }
        final ColonyId id = ColonyAutopilot.colonyKey(colony);
        final long now = level.getGameTime();
        if (!enabled(colony))
        {
            forgetIncidents(colony, id);
            next.remove(id);
        }
        else if (now >= next.getOrDefault(id, 0L) && TickBudget.has())
        {
            next.put(id, now + REVIEW_INTERVAL);
            try (var trace = ColonyJobTrace.begin("emergency"))
            {
                review(colony, now);
            }
            catch (final RuntimeException failure)
            {
                ColonyAutopilot.LOGGER.warn("Emergency review failed for colony {}", colony.getName(), failure);
            }
        }
    }

    /** A native raid changed state. Read authoritative colony-wide raid state on the server tick. */
    public static void raidChanged(final IColony colony)
    {
        if (colony.getWorld() instanceof ServerLevel level && level.getServer().isSameThread()
              && DIRTY_RAIDS.size() < MAX_DIRTY_RAIDS && enabled(colony))
        {
            DIRTY_RAIDS.add(ColonyAutopilot.colonyKey(colony));
        }
    }

    private static void checkDirtyRaids(final MinecraftServer server)
    {
        final var pending = DIRTY_RAIDS.iterator();
        for (int checks = 0; checks < RAID_CHECKS_PER_TICK && pending.hasNext() && TickBudget.has(); checks++)
        {
            final ColonyId id = pending.next();
            pending.remove();
            TickBudget.spend(1);
            final ServerLevel level = server.getLevel(id.dimension());
            final IColony colony = level == null ? null : IColonyManager.getInstance().getColonyByWorld(id.id(), level);
            if (colony != null && level.isLoaded(colony.getCenter()) && enabled(colony))
            {
                try
                {
                    reviewRaid(colony, id, level.getGameTime());
                }
                catch (final RuntimeException failure)
                {
                    ColonyAutopilot.LOGGER.warn("Native raid review failed for colony {}", colony.getName(), failure);
                }
            }
        }
    }

    private static boolean reviewRaid(final IColony colony, final ColonyId id, final long now)
    {
        final boolean raided = EmergencyDefense.activeRaid(colony);
        final boolean changed = raided ? ACTIVE_RAIDS.add(id) : ACTIVE_RAIDS.remove(id);
        if (changed)
        {
            ColonyDashboard.invalidate(colony);
            final var risk = STATES.getOrDefault(id, Map.of()).get(Kind.DEFENSE);
            if (raided || !freshAndActive(risk, now))
            {
                final Observation reading = raided ? ACTIVE_RAID : RAID_ENDED;
                final var state = EmergencyState.CLEAR.observe(now, reading, 0, 0, MAX_GAP);
                ColonyJournal.observeEmergencies(colony, Map.of(Kind.DEFENSE, reading), Map.of(Kind.DEFENSE, state), now, 0, MAX_GAP);
            }
        }
        return raided;
    }

    private static void forgetIncidents(final IColony colony, final ColonyId id)
    {
        final var states = STATES.remove(id);
        if (ACTIVE_RAIDS.remove(id) || states != null && states.values().stream().anyMatch(EmergencyState::active))
        {
            ColonyDashboard.invalidate(colony);
        }
    }

    void review(final IColony colony, final long now)
    {
        final var key = ColonyAutopilot.colonyKey(colony);
        if (!enabled(colony))
        {
            forgetIncidents(colony, key);
            return;
        }
        final var registry = colony.getServerBuildingManager().getBuildings();
        final var census = colony.getCitizenManager();
        final var readings = new EnumMap<Kind, Observation>(Kind.class);
        final boolean raid = reviewRaid(colony, key, now);
        if (registry.size() <= MAX_COLONY_ENTRIES && census.getCurrentCitizenCount() <= MAX_COLONY_ENTRIES
              && colony.getWorld() instanceof ServerLevel level)
        {
            TickBudget.spend(12 + (registry.size() + census.getCurrentCitizenCount()) / 8);
            sample(colony, level, readings, raid);
        }
        final var prior = STATES.computeIfAbsent(key, ignored -> new EnumMap<>(Kind.class));
        final int confirm = AutopilotConfig.get(colony, AutopilotConfig.EMERGENCY_CONFIRM_TICKS);
        final int recover = AutopilotConfig.get(colony, AutopilotConfig.EMERGENCY_RECOVERY_TICKS);
        for (final Kind kind : Kind.values())
        {
            final Observation observation = readings.get(kind);
            final var previous = prior.getOrDefault(kind, EmergencyState.CLEAR);
            final var state = previous.observe(now, observation, confirm, recover, MAX_GAP);
            prior.put(kind, state);
            if (previous.active() != state.active())
            {
                ColonyDashboard.invalidate(colony);
            }
        }
        ColonyJournal.observeEmergencies(colony, readings, prior, now, recover, MAX_GAP);
    }

    private void sample(final IColony colony, final ServerLevel level, final Map<Kind, Observation> readings, final boolean raid)
    {
        if (!raid)
        {
            final var defense = EmergencyDefense.assess(colony);
            condition(readings, Kind.DEFENSE, defense.recentRaids() >= 2 && defense.exposedSites() >= 2,
              defense.recentRaids() + " recent raids and " + defense.exposedSites() + " exposed sites");
        }
        final var citizens = colony.getCitizenManager().getCitizens();
        int checked = 0;
        int hungry = 0;
        int sick = 0;
        int unhoused = 0;
        for (final var citizen : citizens)
        {
            if (citizen.getEntity().filter(entity -> entity.isAlive() && entity.level() == level).isEmpty())
            {
                continue;
            }
            checked++;
            hungry += citizen.getSaturation() < 6 ? 1 : 0;
            sick += citizen.getCitizenDiseaseHandler() != null && citizen.getCitizenDiseaseHandler().isSick() ? 1 : 0;
            unhoused += citizen.getHomeBuilding() == null ? 1 : 0;
        }
        if (checked >= 3 && checked * 2 >= colony.getCitizenManager().getCurrentCitizenCount())
        {
            condition(readings, Kind.FOOD, serious(hungry, checked, 2, 4), hungry + "/" + checked + " loaded citizens are very hungry");
            condition(readings, Kind.MEDICAL, serious(sick, checked, 2, 5), sick + "/" + checked + " loaded citizens are ill");
        }
        if (checked >= 8 && checked * 2 >= colony.getCitizenManager().getCurrentCitizenCount())
        {
            condition(readings, Kind.HOUSING, serious(unhoused, checked, 4, 3), unhoused + "/" + checked + " loaded citizens lack a home");
        }

        int essentialVacancies = 0;
        int industryBuilt = 0;
        int industryStaffed = 0;
        for (final var hut : colony.getServerBuildingManager().getBuildings().values())
        {
            if (hut.getBuildingLevel() < 1 || hut.isDeconstructed() || !level.isLoaded(hut.getID()))
            {
                continue;
            }
            final Block block = hut.getBuildingType().getBuildingBlock();
            final boolean staffed = hut.getAllAssignedCitizen().stream().anyMatch(citizen ->
              citizen.getWorkBuilding() == hut && !citizen.isPaused()
                && (citizen.getCitizenDiseaseHandler() == null || !citizen.getCitizenDiseaseHandler().isSick()));
            if (!staffed && criticalWorkplace(block, hungry, sick))
            {
                essentialVacancies++;
            }
            if (INDUSTRY.stream().anyMatch(name -> nativeHut(block, name)))
            {
                industryBuilt++;
                industryStaffed += staffed ? 1 : 0;
            }
        }
        condition(readings, Kind.STAFFING, essentialVacancies >= 2, essentialVacancies + " built essential workplaces have no available worker");

        final var logistics = economy == null ? null : economy.emergencyLogistics(colony);
        if (logistics != null)
        {
            if (!logistics.requestsLimited())
            {
                final boolean stalled = logistics.deliveries() > 0
                  && (logistics.overdue() >= 2 || logistics.availableCouriers() == 0);
                condition(readings, Kind.LOGISTICS, stalled, logistics.deliveries() + " open deliveries (" + logistics.overdue()
                  + " overdue) and " + logistics.availableCouriers() + " available Couriers");
                condition(readings, Kind.INDUSTRY, industryBuilt > 0 && industryStaffed == 0 && logistics.crafting() > 0,
                  logistics.crafting() + " native crafting requests are open with no available industrial staff");
            }
        }
        final var supply = economy == null ? ColonyEconomy.CitySupplies.UNKNOWN : economy.citySupplies(colony);
        if (supply.construction() != ColonyEconomy.ConstructionSupply.UNKNOWN)
        {
            condition(readings, Kind.MATERIALS, supply.construction() == ColonyEconomy.ConstructionSupply.BLOCKED
              && (essentialVacancies > 0 || logistics != null && logistics.awaitingSupply() >= 4),
              "construction supply is blocked while essential staffing or multiple native supply requests are waiting");
        }

        final var work = colony.getWorkManager().getWorkOrdersOfType(WorkOrderBuilding.class);
        if (work.size() <= MAX_ORDERS)
        {
            final var grounds = ColonyGrounds.get(level);
            final int repairs = (int) colony.getServerBuildingManager().getBuildings().values().stream()
              .filter(hut -> essentialBuilding(hut.getBuildingType().getBuildingBlock()) && grounds.owesRepair(colony.getID(), hut.getID())).count();
            final boolean road = publicWorks != null && publicWorks.emergencyDamage(colony);
            final boolean repairsOpen = work.stream().anyMatch(order -> order.getWorkOrderType() == WorkOrderType.REPAIR
              && essentialAt(colony, order.getLocation()));
            condition(readings, Kind.INFRASTRUCTURE, repairs > 0 || repairsOpen || road,
              road ? "an approved road has confirmed damage" : "an essential building requires native repair");
            final boolean essentialWaiting = work.stream().anyMatch(order -> order.getWorkOrderType() != WorkOrderType.REMOVE
              && order.getWorkOrderType() != WorkOrderType.REPAIR && essentialAt(colony, order.getLocation()) && !order.isClaimed());
            condition(readings, Kind.CONSTRUCTION, essentialWaiting, "an essential native work order is unclaimed or lacks feasible supplies");
        }
    }

    private static void condition(final Map<Kind, Observation> readings, final Kind kind, final boolean severe, final String detail)
    {
        readings.put(kind, new Observation(severe, false, detail));
    }

    static boolean serious(final int affected, final int observed, final int minimum, final int denominator)
    {
        return affected >= minimum && (long) affected * denominator >= observed;
    }

    private static boolean nativeHut(final Block block, final String id)
    {
        final var name = BuiltInRegistries.BLOCK.getKey(block);
        return "minecolonies".equals(name.getNamespace()) && name.getPath().equals("blockhut" + id);
    }

    private static boolean criticalWorkplace(final Block hut, final int hungry, final int sick)
    {
        return hut == ModBlocks.blockHutBuilder || hut == ModBlocks.blockHutDeliveryman
          || hungry >= 2 && (hut == ModBlocks.blockHutFarmer || hut == ModBlocks.blockHutBaker || hut == ModBlocks.blockHutCook)
          || sick >= 2 && hut == ModBlocks.blockHutHospital;
    }

    private static boolean essentialAt(final IColony colony, final BlockPos site)
    {
        final IBuilding hut = colony.getServerBuildingManager().getBuilding(site);
        return hut != null && essentialBuilding(hut.getBuildingType().getBuildingBlock());
    }

    static boolean essentialBuilding(final Block hut)
    {
        return criticalWorkplace(hut, 2, 2) || hut == ModBlocks.blockHutTownHall || hut == ModBlocks.blockHutWareHouse
          || hut == ModBlocks.blockHutHome || hut == ModBlocks.blockHutGuardTower || hut == ModBlocks.blockHutBarracks
          || hut == ModBlocks.blockHutUniversity || hut == ModBlocks.blockHutFisherman;
    }

    static boolean active(final IColony colony, final Kind kind)
    {
        if (!enabled(colony) || !(colony.getWorld() instanceof ServerLevel level))
        {
            return false;
        }
        if (kind == Kind.DEFENSE && EmergencyDefense.activeRaid(colony))
        {
            return true;
        }
        final var state = STATES.getOrDefault(ColonyAutopilot.colonyKey(colony), Map.of()).get(kind);
        return freshAndActive(state, level.getGameTime());
    }

    private static boolean freshAndActive(final EmergencyState state, final long now)
    {
        return state != null && state.active() && now >= state.lastObserved() && now - state.lastObserved() <= MAX_GAP;
    }

    static int staffingBoost(final IColony colony, final String job)
    {
        if (("healer".equals(job) || "doctor".equals(job)) && active(colony, Kind.MEDICAL))
        {
            return 100;
        }
        if (FOOD_JOBS.contains(job) && active(colony, Kind.FOOD) || "deliveryman".equals(job) && active(colony, Kind.LOGISTICS)
              || "builder".equals(job) && (active(colony, Kind.INFRASTRUCTURE) || active(colony, Kind.CONSTRUCTION)))
        {
            return 70;
        }
        return 0;
    }

    static List<Block> priorityHuts(final IColony colony)
    {
        final List<Block> priorities = new ArrayList<>();
        if (active(colony, Kind.MEDICAL))
        {
            priorities.add(ModBlocks.blockHutHospital);
        }
        if (active(colony, Kind.FOOD))
        {
            priorities.add(ModBlocks.blockHutFarmer);
            priorities.add(ModBlocks.blockHutCook);
        }
        if (active(colony, Kind.LOGISTICS))
        {
            priorities.add(ModBlocks.blockHutWareHouse);
            priorities.add(ModBlocks.blockHutDeliveryman);
        }
        if (active(colony, Kind.INDUSTRY))
        {
            priorities.add(ModBlocks.blockHutSawmill);
        }
        if (active(colony, Kind.HOUSING))
        {
            priorities.add(ModBlocks.blockHutHome);
        }
        return priorities;
    }

    static boolean deferOptional(final IColony colony)
    {
        return active(colony, Kind.FOOD) || active(colony, Kind.MEDICAL) || active(colony, Kind.DEFENSE)
          || active(colony, Kind.INFRASTRUCTURE) || active(colony, Kind.LOGISTICS) || active(colony, Kind.MATERIALS);
    }

    static boolean prioritizeConstruction(final IColony colony, final WorkOrderBuilding order)
    {
        if (order.getWorkOrderType() == WorkOrderType.REMOVE)
        {
            return false;
        }
        return order.getWorkOrderType() == WorkOrderType.REPAIR ? active(colony, Kind.INFRASTRUCTURE)
          && essentialAt(colony, order.getLocation()) : active(colony, Kind.CONSTRUCTION) && essentialAt(colony, order.getLocation());
    }

    static List<String> status(final IColony colony)
    {
        if (!enabled(colony))
        {
            return List.of();
        }
        final var states = STATES.getOrDefault(ColonyAutopilot.colonyKey(colony), Map.of());
        final List<String> lines = new ArrayList<>();
        for (final Kind kind : Kind.values())
        {
            if (active(colony, kind))
            {
                final var state = states.getOrDefault(kind, EmergencyState.CLEAR);
                final String evidence = kind == Kind.DEFENSE && EmergencyDefense.activeRaid(colony)
                  ? ACTIVE_RAID.detail() : state.evidence();
                lines.add("Emergency · " + kind.label + " · " + evidence + " · " + kind.response);
            }
        }
        if (lines.isEmpty())
        {
            final long watching = states.values().stream().filter(state -> !state.active() && state.changingSince() >= 0).count();
            lines.add(states.isEmpty() ? "Emergency management · awaiting the first review"
              : watching == 0 ? "Emergency management · normal priorities" : "Emergency management · confirming " + watching + " possible issues");
        }
        return List.copyOf(lines);
    }
}
