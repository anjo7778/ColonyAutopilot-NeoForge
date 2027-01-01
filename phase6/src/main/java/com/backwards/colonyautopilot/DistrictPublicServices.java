// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import net.minecraft.core.BlockPos;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/** Compares observed service capacity with demand from each occupied district. */
final class DistrictPublicServices
{
    private static final int SERVICE_REACH = 48;
    private static final int ROAD_REACH = 16;
    private static final int MAX_DETAIL_LINES = 3;
    private static final Set<String> FOOD_SERVICE = Set.of("cook", "kitchen");

    private DistrictPublicServices()
    {
    }

    record Resident(BlockPos at, boolean housed, boolean adult, boolean employed, boolean hungry, boolean unwell, boolean pupil) {}

    record Facility(BlockPos at, boolean staffed, int availablePlaces) {}

    record District(DistrictPlanning.Cell cell, int people, int unhoused, int spareBeds, int jobseekers, boolean hiring,
                    int hungry, boolean foodService, boolean foodHut, int unwell, int treatmentPlaces, boolean hospital,
                    int pupilsWaiting, int schoolPlaces, boolean school, int connectedSites, int securedSites, int sites)
    {
        int gaps()
        {
            return (unhoused > spareBeds ? 1 : 0) + (!foodService && people > 0 ? 1 : 0)
              + (people > 0 && treatmentPlaces < Math.max(1, unwell) ? 1 : 0)
              + (pupilsWaiting > schoolPlaces ? 1 : 0) + (jobseekers > 0 ? 1 : 0)
              + (connectedSites < sites ? 1 : 0) + (securedSites >= 0 && securedSites < sites ? 1 : 0);
        }

        String recommendation()
        {
            if (unwell > treatmentPlaces)
            {
                return hospital ? "staff the nearby Hospital or add treatment capacity" : "consider a Hospital within reach";
            }
            if (hungry > 0 && !foodService)
            {
                return foodHut ? "staff the nearby Restaurant or Kitchen" : "improve access to a Restaurant or Kitchen";
            }
            if (unhoused > 0)
            {
                return spareBeds >= unhoused ? "assign open native beds" : "add residences near the affected citizens";
            }
            if (pupilsWaiting > schoolPlaces)
            {
                return school ? "staff the School or add pupil places" : "consider a School for waiting pupils";
            }
            if (jobseekers > 0)
            {
                return hiring ? "fill eligible local vacancies" : "consider jobs within commuting distance";
            }
            if (connectedSites < sites)
            {
                return "review road access for uncovered sites";
            }
            if (securedSites >= 0 && securedSites < sites)
            {
                return "review native guard coverage for exposed sites";
            }
            return "";
        }

        boolean favors(final String role)
        {
            return switch (role)
            {
                case "citizen" -> unhoused > spareBeds;
                case "hospital" -> unwell > treatmentPlaces && !hospital;
                case "cook", "kitchen" -> hungry > 0 && !foodService && !foodHut;
                case "school" -> pupilsWaiting > schoolPlaces && !school;
                default -> false;
            };
        }
    }

    static List<District> assess(final BlockPos origin, final List<SettlementDevelopment.Hut> huts,
      final List<Resident> residents, final List<Facility> hospitals, final List<Facility> schools,
      final List<BlockPos> roads, final Predicate<BlockPos> secured)
    {
        final var cells = new HashMap<DistrictPlanning.Cell, List<SettlementDevelopment.Hut>>();
        for (final var hut : huts)
        {
            cells.computeIfAbsent(DistrictPlanning.Cell.forPosition(origin, hut.at()), ignored -> new ArrayList<>()).add(hut);
        }
        final var people = new HashMap<DistrictPlanning.Cell, List<Resident>>();
        for (final var person : residents)
        {
            people.computeIfAbsent(DistrictPlanning.Cell.forPosition(origin, person.at()), ignored -> new ArrayList<>()).add(person);
        }
        final var reviewed = new java.util.HashSet<>(cells.keySet());
        reviewed.addAll(people.keySet());
        final List<District> result = new ArrayList<>();
        for (final var cell : reviewed)
        {
            final var localHuts = cells.getOrDefault(cell, List.of());
            final var localPeople = people.getOrDefault(cell, List.of());
            final var sites = localHuts.stream().map(SettlementDevelopment.Hut::at).collect(Collectors.toSet());
            localPeople.stream().map(Resident::at).forEach(sites::add);
            final int connected = (int) sites.stream().filter(at -> roads.stream().anyMatch(road -> near(at, road, ROAD_REACH))).count();
            final int protectedSites = secured == null ? -1 : (int) sites.stream().filter(secured).count();
            final var foodHuts = huts.stream().filter(hut -> FOOD_SERVICE.contains(hut.role()) && near(sites, hut.at(), SERVICE_REACH)).toList();
            final var nearbyHospitals = hospitals.stream().filter(hut -> near(sites, hut.at(), SERVICE_REACH)).toList();
            final var nearbySchools = schools.stream().filter(hut -> near(sites, hut.at(), SERVICE_REACH)).toList();
            final int unhoused = count(localPeople, person -> !person.housed());
            final int availableBeds = Math.max(0, localHuts.stream().mapToInt(SettlementDevelopment.Hut::beds).sum()
              - (localPeople.size() - unhoused));
            result.add(new District(cell, localPeople.size(), unhoused, availableBeds,
              count(localPeople, person -> person.adult() && !person.employed()),
              huts.stream().anyMatch(hut -> hut.vacant() && near(sites, hut.at(), SERVICE_REACH)),
              count(localPeople, Resident::hungry), foodHuts.stream().anyMatch(SettlementDevelopment.Hut::active), !foodHuts.isEmpty(),
              count(localPeople, Resident::unwell), availablePlaces(nearbyHospitals), !nearbyHospitals.isEmpty(),
              count(localPeople, person -> !person.adult() && !person.pupil()), availablePlaces(nearbySchools), !nearbySchools.isEmpty(),
              connected, protectedSites, sites.size()));
        }
        return result.stream().sorted(Comparator.comparingInt(District::gaps).reversed().thenComparing(
          Comparator.comparingInt(District::people).reversed()).thenComparingInt(district -> district.cell().x())
          .thenComparingInt(district -> district.cell().z())).toList();
    }

    static List<String> status(final List<District> districts)
    {
        if (districts.isEmpty())
        {
            return List.of("Public services · waiting for occupied districts to review");
        }
        final List<String> lines = new ArrayList<>();
        lines.add("Public services · " + districts.size() + " districts observed · nearby capacity and loaded approaches");
        for (final var district : districts.stream().limit(MAX_DETAIL_LINES).toList())
        {
            final String response = district.recommendation();
            lines.add("Public services at cell " + district.cell().x() + ", " + district.cell().z()
              + " · food " + (district.foodService() ? "staffed" : district.foodHut() ? "unstaffed nearby" : "no local meal service observed")
              + ", " + district.hungry() + " hungry · housing " + district.unhoused() + " unhoused, " + district.spareBeds() + " spare beds"
              + " · healthcare " + district.unwell() + " unwell, " + district.treatmentPlaces() + " staffed places near the district"
              + " · education " + district.pupilsWaiting() + " children without a School assignment, " + district.schoolPlaces() + " places near the district"
              + " · employment " + district.jobseekers() + " adults without a job, " + (district.hiring() ? "local vacancies" : "no local vacancy observed")
              + " · transport " + district.connectedSites() + "/" + district.sites() + " near tracked roads"
              + " · security " + (district.securedSites() < 0 ? "awaits a loaded guard survey"
                : district.securedSites() + "/" + district.sites() + " within assessed guard range")
              + (response.isEmpty() ? "" : " · " + response));
        }
        return List.copyOf(lines);
    }

    private static boolean near(final Set<BlockPos> sites, final BlockPos service, final int distance)
    {
        return sites.stream().anyMatch(site -> near(site, service, distance));
    }

    private static boolean near(final BlockPos site, final BlockPos service, final int distance)
    {
        return Math.abs(site.getY() - service.getY()) <= 10 && site.distSqr(service) <= (long) distance * distance;
    }

    private static int count(final List<Resident> people, final Predicate<Resident> test)
    {
        return (int) people.stream().filter(test).count();
    }

    private static int availablePlaces(final List<Facility> facilities)
    {
        return facilities.stream().filter(Facility::staffed).mapToInt(Facility::availablePlaces).sum();
    }
}
