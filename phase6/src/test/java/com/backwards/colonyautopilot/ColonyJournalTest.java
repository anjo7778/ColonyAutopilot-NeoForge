// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;

import java.util.stream.Stream;

import static com.backwards.colonyautopilot.ColonyJournal.Event;
import static com.backwards.colonyautopilot.EmergencyDirector.Kind;
import static com.backwards.colonyautopilot.EmergencyDirector.Observation;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ColonyJournalTest
{
    private static final HolderLookup.Provider REGISTRIES = HolderLookup.Provider.create(Stream.empty());

    @Test
    void retainsOnlyTheLatestDecisionsForEachColonyWithoutCreatingRecordsOnRead()
    {
        final var journal = new ColonyJournal();
        assertTrue(journal.entries(3).isEmpty());
        assertFalse(journal.isDirty());
        for (int i = 0; i < 500; i++)
        {
            journal.append(3, Event.PLAYER, "Decision " + i, i, false);
        }
        journal.append(4, Event.DISTRICT, "New residential district", 500, false);
        final var loaded = reload(journal);
        final var history = loaded.entries(3);
        assertEquals(ColonyJournal.HISTORY_LIMIT, history.size());
        assertEquals("Decision 499", history.getFirst().text());
        assertEquals("Decision 468", history.getLast().text());
        assertEquals("New residential district", loaded.entries(4).getFirst().text());
        assertEquals("", loaded.takeNotice(3, 500, 300, true, true));
    }

    @Test
    void groupsOnlyThreeRecentEventsAndPersistsThrottleAcrossReload()
    {
        final var journal = new ColonyJournal();
        journal.append(1, Event.RESEARCH, "Woodwork finished", 100, true);
        assertEquals("Woodwork finished", journal.takeNotice(1, 110, 300, true, true));
        for (int i = 0; i < 5; i++)
        {
            journal.append(1, Event.CONSTRUCTION, "Builder upgrade " + i, 120 + i, true);
        }
        journal.append(1, Event.CONSTRUCTION, "Builder upgrade 4", 128, true);
        final var loaded = reload(journal);
        assertEquals(6, loaded.entries(1).size(), "An immediate duplicate should not add either a history row or a chat line");
        assertEquals("", loaded.takeNotice(1, 409, 300, true, true));
        assertEquals("Builder upgrade 4 | Builder upgrade 3 | Builder upgrade 2 | 2 further updates. See recent dashboard history.",
          loaded.takeNotice(1, 410, 300, true, true));
        assertEquals("", reload(loaded).takeNotice(1, 710, 300, true, true));
    }

    @Test
    void noChatWhenDisabledStaleOrNobodyHasPermission()
    {
        final var journal = new ColonyJournal();
        journal.append(1, Event.RESEARCH, "old", 10, true);
        journal.append(1, Event.CONSTRUCTION, "recent", 800, true);
        assertEquals("recent", journal.takeNotice(1, 810, 300, true, true));
        journal.append(1, Event.CONSTRUCTION, "disabled", 900, true);
        assertEquals("", journal.takeNotice(1, 910, 300, false, true));
        assertEquals("", reload(journal).takeNotice(1, 1300, 300, true, true));
        journal.append(1, Event.POLICY, "offline", 1320, true);
        assertEquals("", journal.takeNotice(1, 1330, 300, true, false));
        assertEquals("", journal.takeNotice(1, 1335, 300, true, true));
        assertEquals(4, journal.entries(1).size());
    }

    @Test
    void repeatedReviewsKeepInitialExplanationAndRecordOnlyNewPrioritiesAndPolicyChanges()
    {
        final var journal = new ColonyJournal();
        journal.review(1, "balanced", "work/workshop", "Train a carpenter to supply planks", 100, false);
        final var loaded = reload(journal);
        loaded.review(1, "balanced", "work/workshop", "Same project while training begins", 110, true);
        loaded.review(1, "balanced", null, "", 120, true);
        loaded.review(1, "balanced", "work/workshop", "Same project after pause", 125, true);
        assertEquals(1, loaded.entries(1).size());
        assertTrue(loaded.entries(1).getFirst().text().contains("supply planks"));
        loaded.review(1, "education", "work/woodwork", "Prioritize native research now that the University is staffed", 130, true);
        assertEquals(3, loaded.entries(1).size());
        assertEquals(Event.PRIORITY, loaded.entries(1).getFirst().event());
        assertEquals("Strategy changed from balanced to education", loaded.takeNotice(1, 140, 300, true, true));
    }

    @Test
    void recoversOnlyAfterFreshRepeatedHealthyEvidenceAcrossRestart()
    {
        final var journal = new ColonyJournal();
        final Observation shortage = new Observation(true, false, "Warehouse waiting on a Courier");
        final Observation healthy = new Observation(false, false, "Warehouse deliveries are moving");
        journal.incident(1, Kind.LOGISTICS, shortage, EmergencyState.CLEAR, 100, 400, 250, true);
        assertTrue(journal.entries(1).isEmpty());
        final EmergencyState confirmed = new EmergencyState(true, -1, 200, shortage.detail());
        journal.incident(1, Kind.LOGISTICS, shortage, confirmed, 200, 400, 250, true);
        journal.incident(1, Kind.LOGISTICS, healthy, confirmed, 300, 400, 250, true);
        final var loaded = reload(journal);
        loaded.incident(1, Kind.LOGISTICS, shortage, confirmed, 800, 400, 250, true);
        loaded.incident(1, Kind.LOGISTICS, healthy, EmergencyState.CLEAR, 1000, 400, 250, true);
        loaded.incident(1, Kind.LOGISTICS, healthy, EmergencyState.CLEAR, 1400, 400, 250, true);
        loaded.incident(1, Kind.LOGISTICS, healthy, EmergencyState.CLEAR, 1600, 400, 250, true);
        assertEquals(1, loaded.entries(1).size(), "A stale gap cannot become evidence of recovery");
        loaded.incident(1, Kind.LOGISTICS, healthy, EmergencyState.CLEAR, 1800, 400, 250, true);
        assertEquals(2, loaded.entries(1).size());
        assertEquals(Event.RECOVERY, loaded.entries(1).getFirst().event());
        assertTrue(loaded.entries(1).getFirst().text().contains("Logistics bottleneck resolved"));
    }

    private static ColonyJournal reload(final ColonyJournal journal)
    {
        return ColonyJournal.load(journal.save(new CompoundTag(), REGISTRIES), REGISTRIES);
    }

    @Test
    void stableEventIdentitySurvivesLongIntervalsAndReloadButAllowsNewStatesAndOtherColonies()
    {
        var journal = new ColonyJournal();
        assertTrue(journal.transition(1, Event.RESEARCH, "technology/woodwork", "completed", "Woodwork finished", 100, true));
        assertEquals("Woodwork finished", journal.takeNotice(1, 110, 300, true, true));
        journal = reload(journal);
        for (int day = 1; day <= 100; day++)
        {
            assertFalse(journal.transition(1, Event.RESEARCH, "technology/woodwork", "completed", "Woodwork finished", day * 24000L, true));
        }
        assertEquals(1, journal.entries(1).size());
        assertEquals("", journal.takeNotice(1, 2400001, 300, true, true));
        assertTrue(journal.transition(2, Event.RESEARCH, "technology/woodwork", "completed", "Woodwork finished", 2400002, true));
        assertTrue(journal.transition(1, Event.CONSTRUCTION, "hut/123", "build/8/1", "Builder complete", 2400003, true));
        assertTrue(journal.transition(1, Event.CONSTRUCTION, "hut/123", "upgrade/9/2", "Builder complete", 2400004, true),
          "Different native identities/states must survive identical display text");
        assertEquals(3, journal.entries(1).size());
        assertEquals(1, journal.entries(2).size());
    }

    @Test
    void providerDetailsStayCurrentWithoutRepeatingUnchangedStateOrKeepingSupersededChat()
    {
        var journal = new ColonyJournal();
        assertTrue(journal.transition(1, Event.PROVIDER, "example:study", "waiting/iron", "Needs 3 iron", 100, true));
        assertFalse(journal.transition(1, Event.PROVIDER, "example:study", "waiting/iron", "Needs 2 iron", 200, true));
        journal = reload(journal);
        assertFalse(journal.transition(1, Event.PROVIDER, "example:study", "waiting/iron", "Needs 2 iron", 300, true));
        assertTrue(journal.transition(1, Event.PROVIDER, "example:study", "working", "Study is running", 400, true));
        assertEquals("Study is running", journal.takeNotice(1, 401, 300, true, true));
        assertEquals(2, journal.entries(1).size());
        assertTrue(journal.transition(1, Event.PROVIDER, "example:provider", "selected/example", "Provider selection", 402, false));
        assertEquals("", journal.takeNotice(1, 702, 300, true, true), "Routine provider observations are Ledger-only");
    }

    @Test
    void persistedStateCollectionIsBoundedIndependentlyOfHistory()
    {
        final var journal = new ColonyJournal();
        for (int i = 0; i < 1000; i++)
        {
            journal.transition(1, Event.PROVIDER, "example:goal/" + i, "blocked", "Needs an input " + i, i, false);
        }
        final var saved = journal.save(new CompoundTag(), REGISTRIES);
        assertEquals(ColonyJournal.SIGNAL_LIMIT,
          saved.getList("colonies", net.minecraft.nbt.Tag.TAG_COMPOUND).getCompound(0).getList("signals", net.minecraft.nbt.Tag.TAG_COMPOUND).size());
        assertEquals(ColonyJournal.HISTORY_LIMIT, reload(journal).entries(1).size());
    }

    @Test
    void aQueuedProviderNoticeUsesItsLatestDetailAfterReloadWithoutANewEvent()
    {
        var journal = new ColonyJournal();
        assertTrue(journal.transition(1, Event.PROVIDER, "example:study", "waiting/iron", "Needs 3 iron", 100, true));
        assertFalse(journal.transition(1, Event.PROVIDER, "example:study", "waiting/iron", "Needs 2 iron", 200, true));
        journal = reload(journal);
        assertEquals("Needs 2 iron", journal.takeNotice(1, 201, 300, true, true));
        assertEquals(1, journal.entries(1).size(), "A live detail refresh must not create another historical transition");
        assertFalse(journal.transition(1, Event.PROVIDER, "example:study", "waiting/iron", "Needs 1 iron", 202, true));
        assertEquals("", journal.takeNotice(1, 502, 300, true, true), "A detail refresh must not requeue a sent phase");
    }

    @Test
    void supersedingTheWholePendingGroupClearsItsOldOverflowCountAcrossReload()
    {
        var journal = new ColonyJournal();
        for (int i = 0; i < 6; i++)
        {
            journal.transition(1, Event.PROVIDER, "example:study/" + i, "blocked", "Old blocker " + i, 100 + i, true);
        }
        for (int i = 0; i < 6; i++)
        {
            journal.transition(1, Event.PROVIDER, "example:study/" + i, "routine", "Routine status " + i, 110 + i, false);
        }
        journal = reload(journal);
        journal.append(1, Event.RECOVERY, "Fresh recovery", 120, true);
        assertEquals("Fresh recovery", journal.takeNotice(1, 121, 300, true, true));
    }
}
