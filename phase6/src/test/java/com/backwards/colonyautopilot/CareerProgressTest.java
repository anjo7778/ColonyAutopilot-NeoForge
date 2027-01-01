// Colony Autopilot - created by Backwards - https://www.curseforge.com/members/backwards/projects - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.UUID;

import static com.backwards.colonyautopilot.CareerProgress.DAY;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CareerProgressTest
{
    private static final ResourceLocation BUILDER = ResourceLocation.parse("minecolonies:builder");
    private static final ResourceLocation MINER = ResourceLocation.parse("minecolonies:miner");
    private static final ResourceLocation STUDENT = ResourceLocation.parse("minecolonies:student");
    private static final UUID CITIZEN = new UUID(0, 1);
    private static final UUID MENTOR = new UUID(0, 2);

    @Test
    void promotionsCountDistinctDaysWithObservedActivity()
    {
        final var skilled = new CareerProgress.NativeEvidence(24, 18, 0, 30, 1);
        var record = CareerDirector.observe(CareerProgress.Record.EMPTY, BUILDER, skilled, true, false, 0);
        for (int day = 1; day <= 10; day++)
        {
            record = CareerDirector.observe(record, BUILDER, skilled, true, false, day * DAY);
        }
        assertEquals(CareerProgress.Rank.LEARNING, record.role(BUILDER).rank());

        for (int day = 11; day <= 20; day++)
        {
            record = CareerDirector.observe(record, BUILDER, skilled, true, true, day * DAY);
            record = CareerDirector.observe(record, BUILDER, skilled, true, true, day * DAY + 100);
            final var expected = switch (day)
            {
                case 11 -> CareerProgress.Rank.LEARNING;
                case 12, 13 -> CareerProgress.Rank.QUALIFIED;
                case 20 -> CareerProgress.Rank.MASTER;
                default -> CareerProgress.Rank.EXPERIENCED;
            };
            assertEquals(expected, record.role(BUILDER).rank());
        }
        assertEquals(10, record.role(BUILDER).productiveDays());
        final var changed = CareerDirector.observe(record, MINER, skilled, false, true, 21 * DAY);
        assertEquals(MINER, changed.current());
        assertEquals(CareerProgress.Rank.MASTER, changed.role(BUILDER).rank());
        assertEquals(CareerProgress.Rank.LEARNING, changed.role(MINER).rank());
    }

    @Test
    void educationCompletionRequiresObservedLearningAndIsCountedOnce()
    {
        final var baseline = new CareerProgress.NativeEvidence(2, 3, 12, 0, 0);
        final var improvement = new CareerProgress.NativeEvidence(2, 3, 13, 0, 0);
        assertTrue(improvement.improvedFrom(baseline));
        assertFalse(baseline.improvedFrom(improvement));

        var record = CareerDirector.observe(CareerProgress.Record.EMPTY, STUDENT, baseline, true, false, 0);
        record = CareerDirector.observe(record, MINER, baseline, true, false, DAY);
        assertEquals(0, record.educationCompleted());
        record = CareerDirector.observe(record, STUDENT, baseline, true, false, 2 * DAY);
        record = CareerDirector.observe(record, STUDENT, improvement, true, true, 2 * DAY + 200);
        assertEquals(0, record.educationCompleted());
        record = CareerDirector.observe(record, MINER, baseline, false, false, 3 * DAY);
        record = CareerDirector.observe(record, MINER, improvement, true, true, 4 * DAY);
        assertEquals(1, record.educationCompleted());
    }

    @Test
    void trainingPausesDuringMissingSupervisionAndRequiresPractice()
    {
        var training = new CareerProgress.Training(CareerProgress.Stage.INTERNSHIP, BUILDER, MENTOR, 400, 100, 3 * DAY, false, true);
        training = training.advance(300, false, true);
        assertEquals(400, training.remaining());
        training = training.advance(DAY, true, true);
        assertEquals(400, training.remaining());
        assertFalse(training.practiced());
        training = training.advance(DAY + 400, true, false);
        assertEquals(0, training.remaining());
        assertFalse(training.completed());
        training = training.advance(DAY + 600, true, true);
        assertTrue(training.completed());
        assertTrue(training.expired(3 * DAY));
    }

    @Test
    void careerDataRoundTripsTrainingAndIsIsolatedByColonyAndCitizen()
    {
        final var learning = CareerProgress.Role.NEW.complete(CareerProgress.Stage.INTERNSHIP);
        final var qualified = learning.complete(CareerProgress.Stage.APPRENTICESHIP);
        assertEquals(CareerProgress.Rank.QUALIFIED, qualified.rank());
        final var apprenticeship = new CareerProgress.Training(CareerProgress.Stage.APPRENTICESHIP, BUILDER, MENTOR, DAY, 600,
          6 * DAY, true, true);
        assertEquals(4, CareerProgress.affinity(learning, apprenticeship, BUILDER));
        assertEquals(2, CareerProgress.affinity(learning, apprenticeship, MINER));

        final var record = new CareerProgress.Record(BUILDER, Map.of(BUILDER, learning, MINER, qualified), apprenticeship,
          2, 3 * DAY, new BlockPos(8, 64, -17), true, DAY);
        final var data = new CareerRecords();
        data.write(1, CITIZEN, record);
        final var loaded = CareerRecords.load(data.save(new CompoundTag(), null), null);
        assertEquals(record, loaded.read(1, CITIZEN));
        assertEquals(CareerProgress.Record.EMPTY, loaded.read(2, CITIZEN));
        assertEquals(CareerProgress.Record.EMPTY, loaded.read(1, MENTOR));
        assertTrue(loaded.hasProgramParticipants(1));
        assertTrue(loaded.isMentor(1, MENTOR));
        assertFalse(loaded.isMentor(2, MENTOR));
        assertNotNull(loaded.read(1, CITIZEN).training());
        loaded.remove(1, CITIZEN);
        assertEquals(CareerProgress.Record.EMPTY, loaded.read(1, CITIZEN));
        assertFalse(loaded.hasProgramParticipants(1));
        assertFalse(loaded.isMentor(1, MENTOR));
    }

    @Test
    void mentorIndexRemovesOnlyTheRelationshipThatEnded()
    {
        final UUID second = new UUID(0, 3);
        final UUID replacement = new UUID(0, 4);
        final var apprenticeship = new CareerProgress.Training(CareerProgress.Stage.APPRENTICESHIP, BUILDER, MENTOR, DAY, 600,
          6 * DAY, true, true);
        final var record = new CareerProgress.Record(BUILDER, Map.of(), apprenticeship, 0, 0, null, false, 0);
        final var data = new CareerRecords();
        data.write(1, CITIZEN, record);
        data.write(1, second, record);
        data.write(2, CITIZEN, record);
        data.remove(1, CITIZEN);
        assertTrue(data.isMentor(1, MENTOR));
        final var newMentor = new CareerProgress.Training(CareerProgress.Stage.APPRENTICESHIP, BUILDER, replacement, DAY, 600,
          6 * DAY, true, true);
        data.write(1, second, new CareerProgress.Record(BUILDER, Map.of(), newMentor, 0, 0, null, false, 0));
        assertFalse(data.isMentor(1, MENTOR));
        assertTrue(data.isMentor(1, replacement));
        assertTrue(data.isMentor(2, MENTOR));
        data.removeColony(2);
        assertFalse(data.isMentor(2, MENTOR));
    }
}
