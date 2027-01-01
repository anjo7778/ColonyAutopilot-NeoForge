// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;

import java.util.List;

import static com.backwards.colonyautopilot.DistrictPlanning.Type.CIVIC;
import static com.backwards.colonyautopilot.DistrictPlanning.Type.INDUSTRIAL;
import static com.backwards.colonyautopilot.DistrictPlanning.Type.RESIDENTIAL;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DistrictPublicServicesTest
{
    @Test
    void anUnstaffedHospitalAndASchoolAboveTheDistrictDoNotProvideCapacity()
    {
        final var origin = new BlockPos(0, 64, 0);
        final var home = origin.north(64);
        final var huts = List.of(new SettlementDevelopment.Hut(home, "citizen", RESIDENTIAL, 1, false, false),
          new SettlementDevelopment.Hut(home.east(6), "cook", CIVIC, 0, false, true));
        final var residents = List.of(new DistrictPublicServices.Resident(home, true, true, false, true, true, false),
          new DistrictPublicServices.Resident(home, false, false, false, false, false, false));
        final var hospital = new DistrictPublicServices.Facility(home.north(8), false, 4);
        final var remoteSchool = new DistrictPublicServices.Facility(home.above(15), true, 4);
        final var district = DistrictPublicServices.assess(origin, huts, residents, List.of(hospital), List.of(remoteSchool),
          List.of(home.above(15)), site -> false).getFirst();

        assertEquals(new DistrictPlanning.Cell(0, -2), district.cell());
        assertEquals(1, district.unhoused());
        assertEquals(0, district.spareBeds());
        assertFalse(district.foodService());
        assertEquals(0, district.treatmentPlaces());
        assertEquals(0, district.schoolPlaces());
        assertEquals(0, district.connectedSites());
        assertEquals(0, district.securedSites());
        assertEquals("staff the nearby Hospital or add treatment capacity", district.recommendation());
        assertTrue(district.favors("school"));
        assertFalse(district.favors("hospital"));
    }

    @Test
    void localFacilitiesAndWalkableApproachesChangeTheRecommendation()
    {
        final var origin = new BlockPos(0, 64, 0);
        final var work = origin.east(5);
        final var huts = List.of(new SettlementDevelopment.Hut(origin, "citizen", RESIDENTIAL, 4, false, false),
          new SettlementDevelopment.Hut(work, "sawmill", INDUSTRIAL, 0, false, true),
          new SettlementDevelopment.Hut(origin.south(), "kitchen", CIVIC, 0, true, false));
        final var residents = List.of(new DistrictPublicServices.Resident(origin, true, true, false, false, true, false),
          new DistrictPublicServices.Resident(origin, true, false, false, false, false, false));
        final var district = DistrictPublicServices.assess(origin, huts, residents,
          List.of(new DistrictPublicServices.Facility(origin.east(12), true, 2)),
          List.of(new DistrictPublicServices.Facility(origin.west(10), true, 3)), List.of(work), site -> site.equals(origin))
          .getFirst();

        assertEquals(2, district.spareBeds());
        assertEquals(2, district.treatmentPlaces());
        assertEquals(3, district.schoolPlaces());
        assertEquals(3, district.connectedSites());
        assertEquals(1, district.securedSites());
        assertTrue(district.foodService());
        assertEquals("fill eligible local vacancies", district.recommendation());
    }

    @Test
    void missingGuardSurveyStaysUnknownAndDoesNotCreateASecurityRecommendation()
    {
        final var origin = new BlockPos(0, 64, 0);
        final var hall = new SettlementDevelopment.Hut(origin, "townhall", CIVIC, 0, false, false);
        final var districts = DistrictPublicServices.assess(origin, List.of(hall), List.of(), List.of(), List.of(),
          List.of(origin), null);

        assertEquals(0, districts.getFirst().gaps());
        assertTrue(districts.getFirst().recommendation().isEmpty());
        assertTrue(DistrictPublicServices.status(districts).getLast().contains("security awaits a loaded guard survey"));
    }
}
