// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static com.backwards.colonyautopilot.DistrictPlanning.Type.*;
import static com.backwards.colonyautopilot.SettlementDevelopment.*;
import static org.junit.jupiter.api.Assertions.*;

class SettlementDevelopmentTest
{
    @Test
    void developmentalStagesRequireNativeServicesAsWellAsPopulation()
    {
        assertEquals(Stage.SETTLEMENT, stage(data(120, 0, 120, 0, 0, false)));
        assertEquals(Stage.VILLAGE, stage(data(12, 2, 10, 2, 2, true)));
        assertEquals(Stage.TOWN, stage(data(30, 2, 27, 2, 2, true)));
        assertEquals(Stage.CITY, stage(data(80, 2, 80, 2, 2, true)));
        assertEquals(Stage.CITY, stage(data(120, 2, 120, 2, 2, false)));
        assertEquals(Stage.CITY, stage(data(120, 2, 120, 2, 0, true)));
        assertEquals(Stage.METROPOLIS, stage(data(120, 2, 120, 2, 2, true)));
    }

    @Test
    void relatedWorkplacesNeedDistinctNearbyNativeAnchors()
    {
        final Hut university = hut(0, 0, "university", EDUCATIONAL, true, false);
        final Hut schoolBehindIt = hut(0, 0, "school", EDUCATIONAL, true, false);
        final Hut distantLibrary = hut(80, 0, "library", EDUCATIONAL, true, false);
        final Hut school = hut(18, 0, "school", EDUCATIONAL, true, false);
        final Hut otherLevel = new Hut(new BlockPos(10, 88, 2), "library", EDUCATIONAL, 0, true, false);
        final Hut warehouse = hut(12, 1, "warehouse", LOGISTICS, false, false);
        final Hut courier = hut(45, 3, "deliveryman", LOGISTICS, true, false);
        final var unsuitable = List.of(university, schoolBehindIt, distantLibrary);
        assertTrue(complexes(unsuitable).isEmpty());

        final var workplaces = List.of(university, school, distantLibrary, otherLevel, courier, warehouse);
        final var groups = complexes(workplaces);
        assertEquals(List.of(new Complex(Family.EDUCATION, List.of(university, school)),
          new Complex(Family.WAREHOUSE, List.of(warehouse, courier))), groups);
        assertEquals(groups, complexes(workplaces.reversed()));
    }

    @Test
    void recognizesNativeCompoundLinksWithoutFoldingDistinctHutsIntoOne()
    {
        final Hut barracks = hut(10, 0, "barracks", MILITARY, false, false);
        final Hut tower = hut(22, 0, "barrackstower", MILITARY, true, false);
        final Hut independentTower = hut(23, 0, "barrackstower", MILITARY, true, false);
        final Hut university = hut(10, 75, "university", EDUCATIONAL, true, false);
        final Hut school = hut(12, 77, "school", EDUCATIONAL, true, false);
        final var all = List.of(barracks, tower, independentTower, university, school);
        final var links = Map.of(barracks.at(), Set.of(tower.at(), barracks.at(), new BlockPos(400, 64, 0)),
          university.at(), Set.of(school.at()));
        assertEquals(List.of(new LinkedComplex(barracks, List.of(tower))), linkedComplexes(all, links, Map.of()));
        assertEquals(List.of(new LinkedComplex(barracks, List.of(tower)), new LinkedComplex(university, List.of(school))),
          linkedComplexes(all, links, Map.of(school.at(), university.at())));
    }

    @Test
    void recordsLocalNeedsAndRecognizesHousingAndOperatingServicesWhenAvailable()
    {
        final BlockPos origin = new BlockPos(0, 64, 0);
        final Hut home = new Hut(new BlockPos(7, 64, 7), "citizen", RESIDENTIAL, 4, false, false);
        final Hut mill = hut(15, 18, "sawmill", INDUSTRIAL, false, true);
        final Hut farm = hut(20, 18, "farmer", AGRICULTURAL, false, true);
        final var workers = List.of(new Resident(home.at(), null, true, false, false),
          new Resident(home.at(), null, true, false, false), new Resident(home.at(), null, true, false, false),
          new Resident(home.at(), null, true, false, false), new Resident(null, mill.at(), true, true, false));

        final var before = localNeeds(origin, List.of(home, mill, farm), workers, List.of()).getFirst();
        assertEquals(new DistrictPlanning.Cell(0, 0), before.cell());
        assertEquals(4, before.residents());
        assertEquals(2, before.vacancies());
        assertEquals(List.of(Need.HOUSING, Need.WORKERS, Need.FOOD, Need.DELIVERIES, Need.ROADS, Need.DEFENSE, Need.CARE), before.needs());

        final var homesAndServices = List.of(new Hut(home.at(), "citizen", RESIDENTIAL, 6, false, false),
          new Hut(mill.at(), "sawmill", INDUSTRIAL, 0, true, false),
          new Hut(farm.at(), "farmer", AGRICULTURAL, 0, true, false),
          hut(12, 15, "warehouse", LOGISTICS, false, false), hut(20, 20, "deliveryman", LOGISTICS, true, false),
          hut(12, 14, "guardtower", MILITARY, true, false), hut(12, 22, "hospital", CIVIC, true, false));
        assertTrue(localNeeds(origin, homesAndServices, workers, List.of(origin.offset(12, 0, 16))).isEmpty());
    }

    @Test
    void stageLimitsOnlySpeculativeAdditionsAndPromotesSpecificLocalServices()
    {
        final var village = data(12, 2, 10, 2, 2, true);
        final var town = data(35, 2, 35, 2, 2, true);
        final var funded = ColonyEconomy.ConstructionSupply.ACCOUNTED_FOR;
        assertNotNull(optionalExpansionHold("guardtower", village, funded, 2, 0));
        assertNull(optionalExpansionHold("guardtower", town, funded, 2, 0));
        assertNotNull(optionalExpansionHold("builder", village, funded, 0, 0));
        assertNull(optionalExpansionHold("builder", village, funded, 2, 0));
        assertNotNull(optionalExpansionHold("builder", town, ColonyEconomy.ConstructionSupply.BLOCKED, 2, 0));
        assertNull(optionalExpansionHold("university", village, ColonyEconomy.ConstructionSupply.BLOCKED, 0, 5));
        assertTrue(requested("farmer", List.of(Need.FOOD), Stage.SETTLEMENT));
        assertFalse(requested("hospital", List.of(Need.CARE), Stage.VILLAGE));
        assertTrue(requested("hospital", List.of(Need.CARE), Stage.TOWN));
    }

    private static Hut hut(final int x, final int z, final String role, final DistrictPlanning.Type type, final boolean active, final boolean vacant)
    {
        return new Hut(new BlockPos(x, 64, z), role, type, 0, active, vacant);
    }

    private static Development data(final int people, final int farms, final int housed, final int guards, final int land, final boolean reserve)
    {
        return new Development(people, 40, people - 2, people - 3, housed, 0, farms, guards, 5, 12, 10, true, true, reserve, land);
    }
}
