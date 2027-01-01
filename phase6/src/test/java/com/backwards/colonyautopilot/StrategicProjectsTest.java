// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import static com.backwards.colonyautopilot.StrategicPolicy.Category;
import static com.backwards.colonyautopilot.StrategicProjects.Identity;
import static com.backwards.colonyautopilot.StrategicProjects.Observation;
import static com.backwards.colonyautopilot.StrategicProjects.Proposal;
import static com.backwards.colonyautopilot.StrategicProjects.Status;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StrategicProjectsTest
{
    private static final HolderLookup.Provider REGISTRIES = HolderLookup.Provider.create(Stream.empty());

    @Test
    void adaptiveManualCancellationHoldsTheExactRequestAcrossReload()
    {
        final var store = new StrategicMemory();
        final var ledger = store.projects(9);
        final var proposal = placement("place/test/1");
        final var nativeIdentity = new Identity("upgrades", "4");
        assertTrue(ledger.dispatched(proposal, nativeIdentity, 100));
        assertTrue(ledger.finish(nativeIdentity, Observation.CANCELLED, 200));
        ledger.retainManualCancellation(proposal.id());
        final var restored = reload(store).findProjects(9);
        assertFalse(restored.canDispatch(proposal.id()));
        assertTrue(restored.resume(proposal.id()));
        assertTrue(restored.canDispatch(proposal.id()));
    }

    @Test
    void approvalsRoundTripAndAuthorizeAnExactOneOffAction()
    {
        final var untouched = new StrategicMemory();
        assertNull(untouched.findProjects(7));
        final var original = untouched.projects(7);
        assertFalse(untouched.isDirty());
        assertNull(reload(untouched).findProjects(7), "A status lookup should not create persistent state");
        final Proposal approved = placement("place/forester/2");
        final Proposal neighboring = placement("place/forester/3");
        original.propose(List.of(approved, neighboring), 100);
        assertTrue(original.approve(approved.id(), 110));
        assertFalse(original.approve("place/forester/4", 110));
        assertTrue(untouched.isDirty());

        final var saved = reload(untouched);
        final var loaded = saved.findProjects(7);
        assertNotNull(loaded);
        assertTrue(loaded.approved(approved.id()));
        assertFalse(loaded.approved(neighboring.id()));
        assertFalse(loaded.approve(neighboring.id(), 120), "A restored draft needs a fresh review before approval");
        final Identity work = new Identity("native-order", "7");
        assertTrue(loaded.dispatched(approved.id(), work, 120));
        assertTrue(saved.isDirty());
        assertFalse(loaded.approved(approved.id()));
        assertFalse(loaded.approve(approved.id(), 120));
        assertFalse(loaded.canDispatch(approved.id()));
        assertFalse(loaded.dispatched(neighboring, work, 125), "One native order cannot represent two active projects");

        final var rebuilt = reload(saved).findProjects(7);
        assertEquals(work, rebuilt.entry(approved.id()).identity());
        assertEquals(Status.DISPATCHED, rebuilt.entry(approved.id()).status());
        rebuilt.observe(entry -> Observation.ACTIVE, 200);
        assertFalse(rebuilt.canDispatch(approved.id()));
        assertTrue(rebuilt.finish(work, Observation.COMPLETED, 205));
        assertFalse(rebuilt.finish(work, Observation.CANCELLED, 206), "A repeated native completion/cancellation event must not replace history");
        assertNull(rebuilt.entry(approved.id()));
        assertEquals(List.of(Status.COMPLETED), rebuilt.history().stream().map(StrategicProjects.Entry::status).toList());
        rebuilt.propose(List.of(approved), 210);
        assertFalse(rebuilt.approved(approved.id()), "Finishing work must not restore a consumed approval");
    }

    @Test
    void aTemporaryFeasibilityGapKeepsApprovalAndRevocationAppliesImmediately()
    {
        final var projects = new StrategicMemory().projects(9);
        final var researched = placement("place/warehouse/1");
        final var disappeared = placement("place/builder/1");
        projects.propose(List.of(researched, disappeared), 100);
        assertTrue(projects.approve(researched.id(), 120));
        projects.propose(List.of(), 200);
        assertTrue(projects.approved(researched.id()));
        assertNull(projects.entry(disappeared.id()), "Unapproved stale recommendations can be discarded");
        assertFalse(projects.approve(disappeared.id(), 210));
        projects.propose(List.of(researched), 800);
        assertTrue(projects.approved(researched.id()));
        assertTrue(projects.revoke(researched.id(), 805));
        assertFalse(projects.approved(researched.id()));
        assertEquals(Status.PROPOSED, projects.entry(researched.id()).status());

        assertTrue(projects.approve(researched.id(), 810));
        projects.propose(List.of(), 1_000);
        projects.propose(List.of(), 24_999);
        assertTrue(projects.approved(researched.id()));
        projects.propose(List.of(), 25_000);
        assertNull(projects.entry(researched.id()), "An abandoned approval should not authorize the next unrelated planning cycle");
    }

    @Test
    void actualCompletionCancellationAndMissingOrdersRemainDistinctAfterReload()
    {
        final var starting = new StrategicMemory();
        final var original = starting.projects(12);
        final var lumber = placement("lumber");
        final var research = new Proposal("research/woodwork", Category.RESEARCH, "Woodwork");
        final var quarry = placement("quarry");
        assertTrue(original.dispatched(lumber, new Identity("native-order", "1"), 100));
        assertTrue(original.dispatched(research, new Identity("local-research", "technology/woodwork"), 110));
        assertTrue(original.dispatched(quarry, new Identity("native-order", "2"), 120));
        original.observe(entry -> entry.proposal().equals(quarry) ? Observation.MISSING : Observation.ACTIVE, 130);

        final var resumed = reload(starting);
        final var replay = resumed.findProjects(12);
        replay.observe(entry -> switch (entry.proposal().id())
        {
            case "lumber" -> Observation.CANCELLED;
            case "research/woodwork" -> Observation.COMPLETED;
            default -> Observation.UNKNOWN;
        }, 1_000);
        assertEquals(List.of(Status.COMPLETED, Status.CANCELLED), replay.history().stream().map(StrategicProjects.Entry::status).toList());
        assertEquals(Status.DISPATCHED, replay.entry(quarry.id()).status());

        replay.observe(entry -> Observation.MISSING, 1_100);
        replay.observe(entry -> Observation.MISSING, 1_499);
        assertNotNull(replay.entry(quarry.id()));
        replay.observe(entry -> Observation.MISSING, 1_500);
        final var savedAgain = reload(resumed).findProjects(12);
        assertNull(savedAgain.entry(quarry.id()));
        assertEquals(List.of(Status.VANISHED, Status.COMPLETED, Status.CANCELLED), savedAgain.history().stream().map(StrategicProjects.Entry::status).toList());
        assertEquals(quarry, savedAgain.history().getFirst().proposal());
    }

    @Test
    void stateIsBoundedAndIndependentForEachColony()
    {
        final var state = new StrategicMemory();
        final var first = state.projects(3);
        final var second = state.projects(4);
        final var proposals = IntStream.range(0, 50).mapToObj(index -> placement("placement/" + index)).toList();
        first.propose(proposals, 100);
        assertEquals(32, first.current().size());
        assertEquals(12, proposals.stream().filter(proposal -> first.approve(proposal.id(), 130)).count());
        assertFalse(second.approved(proposals.getFirst().id()));

        for (int index = 0; index < 32; index++)
        {
            assertTrue(second.dispatched(proposals.get(index), new Identity("native-order", "order-" + index), 140));
        }
        assertFalse(second.dispatched(proposals.getLast(), new Identity("native-order", "overflow"), 150));
        second.observe(entry -> Observation.CANCELLED, 180);
        final var reloaded = reload(state);
        assertEquals(24, reloaded.findProjects(4).history().size());
        assertEquals(proposals.get(31), reloaded.findProjects(4).history().getFirst().proposal());
        assertEquals(32, reloaded.findProjects(3).current().size());
        reloaded.remove(4);
        assertTrue(reloaded.isDirty());
        assertNull(reload(reloaded).findProjects(4));
        assertNotNull(reload(reloaded).findProjects(3));
    }

    @Test
    void dismissedProposalLosesApprovalAndRemainsPausedAcrossReviewsAndReload()
    {
        final var memory = new StrategicMemory();
        final var projects = memory.projects(2);
        final var a = placement("first");
        final var b = placement("second");
        projects.propose(List.of(a, b), 30);
        assertTrue(projects.approve(a.id(), 31));
        assertTrue(projects.dismiss(a.id(), 32));
        assertFalse(projects.approved(a.id()));
        assertFalse(projects.canDispatch(a.id()));
        assertFalse(projects.approve(a.id(), 33));
        assertTrue(projects.canDispatch(b.id()));
        projects.propose(List.of(b), 90);

        final var returned = reload(memory).findProjects(2);
        assertTrue(returned.dismissed(a.id()));
        returned.propose(List.of(a, b), 100);
        assertFalse(returned.dispatched(a, new Identity("native-order", "2"), 101));
        assertTrue(returned.resume(a.id()));
        assertFalse(returned.approved(a.id()), "Resuming review cannot grant approval");
        assertTrue(returned.approve(a.id(), 102));
        assertTrue(returned.dispatched(a, new Identity("native-order", "2"), 103));
        assertFalse(returned.dismiss(a.id(), 104), "A player must use MineColonies to cancel a native order");
    }

    @Test
    void oldCheckpointsAndUnknownSavedRecordsAreSafeToRead()
    {
        final var preview = new StrategicMemory();
        final var checkpoint = new StrategicMemory.Checkpoint("education", "focus/woodwork", List.of("focus/sawmill"));
        preview.record(3, checkpoint);
        final var save = preview.save(new CompoundTag(), REGISTRIES);
        save.remove("projects");
        final var fromPreview = StrategicMemory.load(save, REGISTRIES);
        assertEquals(checkpoint, fromPreview.read(3));
        assertNull(fromPreview.findProjects(3));

        final var record = new CompoundTag();
        record.putString("id", "look-ahead-project");
        record.putString("category", "FUTURE_CATEGORY");
        record.putString("status", Status.APPROVED.name());
        final var entries = new ListTag();
        entries.add(record);
        final var project = new CompoundTag();
        project.put("pending", entries);
        final var perColony = new CompoundTag();
        perColony.putInt("id", 3);
        perColony.put("state", project);
        final var data = new ListTag();
        data.add(perColony);
        save.put("projects", data);
        final var fromFuture = StrategicMemory.load(save, REGISTRIES);
        assertEquals(checkpoint, fromFuture.read(3));
        assertNull(fromFuture.findProjects(3));
    }

    private static Proposal placement(final String id)
    {
        return new Proposal(id, Category.PLACEMENT, id);
    }

    private static StrategicMemory reload(final StrategicMemory original)
    {
        return StrategicMemory.load(original.save(new CompoundTag(), REGISTRIES), REGISTRIES);
    }
}
