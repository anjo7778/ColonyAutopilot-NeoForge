// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import com.backwards.colonyautopilot.api.MilitaryApi;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.IColony;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.fml.ModList;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Plans the first real defense service before an incident; never changes a spawn timer or grants a guard. */
final class ThreatReadiness
{
    private record Arrival(String name, int day) {}

    private ThreatReadiness() {}

    /** A named missing service, counted once by housing; registered guard capacity is counted by native vacancy logic. */
    static int missingGuardLabor(final IColony colony, final ServerLevel level)
    {
        if (!AdaptiveDevelopment.enabled(colony) || !AutopilotConfig.live(colony, AutopilotConfig.GROWTH_ENABLED)
              || !AutopilotConfig.live(colony, AutopilotConfig.EXPANSION_ENABLED)
              || GovernorSettings.mode(colony) != GovernorSettings.Mode.AUTO
              || !GovernorSettings.permits(colony, StrategicPolicy.Category.DEFENSE)
              || !GovernorSettings.permits(colony, StrategicPolicy.Category.EMPLOYMENT)
              || !GovernorSettings.permits(colony, StrategicPolicy.Category.PLACEMENT)
              || !GovernorSettings.permits(colony, StrategicPolicy.Category.SPENDING)
              || !colony.getSettings().getSetting(com.minecolonies.core.colony.buildings.workerbuildings.BuildingTownHall.AUTO_HIRING_MODE).getValue()
              || GrowthProfileSettings.get(colony).mode() == GrowthProfileSettings.Mode.REPLACE
              || !GrowthProfiles.mayAutoTarget(colony, ModBlocks.blockHutGuardTower)
              || !ColonyPlanning.unlocked(colony, ModBlocks.blockHutGuardTower, 1)) { return 0; }
        final var director = GrowthDirector.active();
        if (director == null || director.planningWaived(colony, ModBlocks.blockHutGuardTower)) { return 0; }
        final var citizens = colony.getCitizenManager().getCitizens();
        final var huts = colony.getServerBuildingManager().getBuildings().values();
        if (huts.size() > 512 || citizens.size() < 4 || citizens.size() > 512
              || huts.stream().anyMatch(hut -> !hut.isDeconstructed() && StrategicGovernor.defenseHut(hut.getBuildingType().getBuildingBlock()))
              || citizens.stream().anyMatch(citizen -> citizen.getEntity().filter(entity -> entity.isAlive() && entity.level() == level).isEmpty()
                ? !ProviderMilitary.retainedAbsence(citizen) : citizen.getSaturation() < 6)) { return 0; }
        final var operational = huts.stream().filter(hut -> hut.getBuildingLevel() > 0 && !hut.isDeconstructed()
          && level.isLoaded(hut.getID()) && !hut.getAllAssignedCitizen().isEmpty()).toList();
        final boolean shelter = citizens.stream().allMatch(citizen -> citizen.getHomeBuilding() != null
          && citizen.getHomeBuilding().getBuildingLevel() > 0 && !citizen.getHomeBuilding().isDeconstructed()
          && level.isLoaded(citizen.getHomeBuilding().getID())
          && citizen.getHomeBuilding().getAllAssignedCitizen().contains(citizen));
        final boolean core = operational.stream().anyMatch(hut -> hut.getBuildingType().getBuildingBlock() == ModBlocks.blockHutBuilder)
          && AdaptiveDevelopment.earlyFoodReady(colony, level);
        return core && shelter ? 1 : 0;
    }

    static AdaptiveDevelopment.Goal observe(final IColony colony, final ServerLevel level)
    {
        if (missingGuardLabor(colony, level) == 0)
        {
            final var military = ProviderMilitary.snapshot(colony).filter(MilitaryApi.Snapshot::complete).orElse(null);
            if (military == null || military.defenceGap() == 0) { return null; }
            return new AdaptiveDevelopment.Goal("military_readiness", "Maintain the military's home defense reserve",
              military.availableDefenders() + " immediately available, " + military.recallableDefenders() + " recallable, "
                + military.fixedCrews() + " fixed crew; the authority reports a gap of " + military.defenceGap()
                + ". Follow its diagnosed prerequisites and preserve explicit player orders.", 72, List.of());
        }
        final Arrival arrival = nextKnownArrival();
        final long readyAt = arrival == null ? Long.MAX_VALUE : readinessTick(arrival.day());
        final int urgency = arrival == null ? 91 : readinessUrgency(level.getGameTime(), arrival.day());
        final boolean available = colony.getCitizenManager().getCitizens().stream()
          .anyMatch(citizen -> citizen.getSaturation() >= 6 && WorkforceDirector.availableAdult(colony, citizen));
        final String timing = arrival == null ? "the sheltered colony has a construction crew and operating food service but no guard post"
          : arrival.day() == 0 ? arrival.name() + " has no configured natural-spawn grace period"
          : arrival.name() + " natural-spawn hold ends at elapsed world day " + arrival.day()
              + "; defense preparation is due by elapsed world day " + (readyAt / 24_000L)
              + " (20-minute units at normal tick rate, independent of daylight length)";
        return new AdaptiveDevelopment.Goal("defense_preparation", "Prepare a staffed and equipped guard post",
          timing + (available ? "; an adult is available for the native guard job" : "; reserve housing and one additional native worker"),
          urgency, available ? List.of(new AdaptiveDevelopment.Target(ColonyPlanning.id(ModBlocks.blockHutGuardTower), 0, 1)) : List.of());
    }

    static long readinessTick(final int arrivalDay)
    {
        return Math.max(0L, (long) arrivalDay - 5L) * 24_000L;
    }

    static int readinessUrgency(final long elapsedWorldTicks, final int arrivalDay)
    {
        final long due = readinessTick(arrivalDay);
        return elapsedWorldTicks >= due ? 93 : elapsedWorldTicks >= Math.max(0L, due - 10L * 24_000L) ? 91 : 82;
    }

    private static Arrival nextKnownArrival()
    {
        final var mods = ModList.get();
        if (mods == null || !AutopilotConfig.SPEC.isLoaded()) { return null; }
        final List<Arrival> known = new ArrayList<>();
        if (mods.isLoaded(Arrivals.BORN_IN_CHAOS)) { known.add(new Arrival("Born in Chaos", AutopilotConfig.ARRIVALS_BORN_IN_CHAOS_DAY.get())); }
        if (mods.isLoaded(Arrivals.MUTATIONCRAFT)) { known.add(new Arrival("Mutationcraft", AutopilotConfig.ARRIVALS_MUTANTS_DAY.get())); }
        return known.stream().min(Comparator.comparingInt(Arrival::day)).orElse(null);
    }
}
