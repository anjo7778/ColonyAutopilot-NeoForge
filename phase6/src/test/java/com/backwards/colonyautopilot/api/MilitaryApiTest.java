// GPL-3.0
package com.backwards.colonyautopilot.api;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

final class MilitaryApiTest
{
    private static final ResourceLocation ASSIGNMENT = ResourceLocation.parse("test_authority:assignment/1");
    private static MilitaryApi.Personnel person(final int id, final MilitaryApi.Availability availability, final boolean loaded, final boolean ready)
    {
        return new MilitaryApi.Personnel(id, new UUID(0, id), availability == MilitaryApi.Availability.LOCAL_DEFENDER ? null : ASSIGNMENT,
          null, availability, BlockPos.ZERO, loaded, ready, true, "observed");
    }
    private static MilitaryApi.Snapshot snapshot(final List<MilitaryApi.Personnel> people)
    {
        return new MilitaryApi.Snapshot(1, 4, 200, true, 3, people, List.of(), List.of());
    }

    @Test
    void separatesImmediateRecallableFixedAndAllAwayOrMedicalStates()
    {
        final var people = new ArrayList<MilitaryApi.Personnel>();
        int id = 1;
        for (final var state : MilitaryApi.Availability.values()) { people.add(person(id++, state, true, true)); }
        people.add(person(id++, MilitaryApi.Availability.LOCAL_DEFENDER, false, true));
        people.add(person(id, MilitaryApi.Availability.LOCAL_DEFENDER, true, false));
        final var snapshot = snapshot(people);
        assertEquals(1, snapshot.availableDefenders());
        assertEquals(2, snapshot.recallableDefenders());
        assertEquals(1, snapshot.fixedCrews());
        assertEquals(2, snapshot.defenceGap());
        assertEquals(5, snapshot.personnel().stream().filter(MilitaryApi.Personnel::retainedAbsence).count());
        assertTrue(snapshot.personnel().stream().allMatch(MilitaryApi.Personnel::explicitPlayerOrder));
    }

    @Test
    void duplicateCitizenOrIdentityCannotDoubleCountDefence()
    {
        final var first = person(1, MilitaryApi.Availability.LOCAL_DEFENDER, true, true);
        assertThrows(IllegalArgumentException.class, () -> snapshot(List.of(first, first)));
        final var sameIdentity = new MilitaryApi.Personnel(2, first.identity(), ASSIGNMENT, null,
          MilitaryApi.Availability.FIXED_BALLISTA_CREW, BlockPos.ZERO, true, true, false, "conflict");
        assertThrows(IllegalArgumentException.class, () -> snapshot(List.of(first, sameIdentity)));
    }

    @Test
    void emptyUncrewedOrUnarmedPlatformsCannotClaimReadyFirepower()
    {
        final var id = ResourceLocation.parse("test_authority:station/1");
        assertThrows(IllegalArgumentException.class, () -> new MilitaryApi.Station(id, null, BlockPos.ZERO, MilitaryApi.StationMode.MANUAL,
          MilitaryApi.Readiness.READY, 1, 1, 10, true, "empty"));
        assertThrows(IllegalArgumentException.class, () -> new MilitaryApi.Station(id, UUID.randomUUID(), BlockPos.ZERO, MilitaryApi.StationMode.ALWAYS_STAFFED,
          MilitaryApi.Readiness.READY, 0, 1, 10, false, "no crew"));
        assertThrows(IllegalArgumentException.class, () -> new MilitaryApi.Station(id, UUID.randomUUID(), BlockPos.ZERO, MilitaryApi.StationMode.STAFF_ON_ALARM,
          MilitaryApi.Readiness.READY, 1, 1, 0, false, "no ammunition"));
    }

    @Test
    void correctedEquipmentAndEnchantmentTargetsAreImmutableAndKeepTheirAuthorityIds()
    {
        final var target = new MilitaryApi.EquipmentTarget("chest", ResourceLocation.parse("test_authority:improved_iron_chestplate"),
          Map.of(ResourceLocation.parse("minecraft:protection"), 2));
        final var standard = new MilitaryApi.EquipmentStandard(ResourceLocation.parse("test_authority:qualified"), 7,
          ResourceLocation.parse("test_authority:heavy"), List.of(target), true, "awaiting rank equipment");
        assertTrue(standard.awaitingRankEquipment());
        assertEquals(target.item(), standard.targets().getFirst().item());
        assertThrows(UnsupportedOperationException.class, () -> target.enchantments().clear());
        assertThrows(IllegalArgumentException.class, () -> new MilitaryApi.EquipmentStandard(standard.id(), 7, standard.role(), List.of(target, target), true, "duplicate"));
    }

    @Test
    void oldProvidersDoNotImplicitlyBecomeMilitaryAuthorities()
    {
        final AddonApi.Provider old = () -> java.util.Set.of(AddonApi.Capability.WORKFORCE);
        assertEquals(0, old.militaryVersion());
        final var colony = new AddonApi.ColonyRef(ResourceLocation.parse("minecraft:overworld"), 1);
        assertTrue(old.military(colony).isEmpty());
        assertEquals(MilitaryApi.Disposition.UNAVAILABLE, old.citizenChange(colony,
          new MilitaryApi.CitizenQuery(1, new UUID(0, 1), MilitaryApi.CitizenOperation.STAFF, null, null)).disposition());
    }
}
