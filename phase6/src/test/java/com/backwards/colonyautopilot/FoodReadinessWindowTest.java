// Colony Autopilot - GPL-3.0
package com.backwards.colonyautopilot;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;

class FoodReadinessWindowTest
{
    @Test
    void aBlockedPrefixCannotHideALaterWorkingFoodSource()
    {
        final var review = new AdaptiveDevelopment.ReadinessWindow<Integer>();
        final var sources = IntStream.range(0, 13).boxed().toList();
        final var visits = new ArrayList<Integer>();
        for (int pass = 0; pass < 2; pass++)
        {
            visits.clear();
            assertFalse(review.ready(sources, source -> { visits.add(source); return source == 12; }));
            assertEquals(6, visits.size(), "A review keeps the existing six-inspection bound");
        }
        visits.clear();
        assertTrue(review.ready(sources, source -> { visits.add(source); return source == 12; }));
        assertEquals(List.of(12), visits);
        visits.clear();
        assertTrue(review.ready(sources, source -> { visits.add(source); return source == 12; }));
        assertEquals(List.of(12), visits, "The next dispatch rechecks the useful source instead of forgetting it");
    }

    @Test
    void aPreviouslyWorkingSourceMustStillHaveCurrentFoodAndAnAvailableWorker()
    {
        final var review = new AdaptiveDevelopment.ReadinessWindow<Integer>();
        final var sources = IntStream.range(0, 10).boxed().toList();
        assertTrue(review.ready(sources, source -> source == 0));
        final var visits = new ArrayList<Integer>();
        assertFalse(review.ready(sources, source -> { visits.add(source); return false; }));
        assertEquals(0, visits.getFirst());
        assertEquals(6, visits.size(), "Rechecking the former success also spends one inspection");
        assertEquals(visits.size(), Set.copyOf(visits).size(), "A failed retained source is not inspected twice");
        assertTrue(review.ready(sources, source -> source == 8), "A later replacement may restore readiness");
    }

    @Test
    void removedAndReorderedSourcesCannotLeaveAStaleSuccess()
    {
        final var review = new AdaptiveDevelopment.ReadinessWindow<String>();
        assertTrue(review.ready(List.of("farm", "restaurant"), "restaurant"::equals));
        final var visits = new ArrayList<String>();
        assertFalse(review.ready(List.of("new-fishery", "farm"), source -> { visits.add(source); return false; }));
        assertFalse(visits.contains("restaurant"));
        assertEquals(Set.of("new-fishery", "farm"), Set.copyOf(visits));
        assertTrue(review.ready(List.of("farm", "new-fishery"), "new-fishery"::equals));
    }

    @Test
    void independentColoniesDoNotShareAReadinessDecision()
    {
        final var first = new AdaptiveDevelopment.ReadinessWindow<String>();
        final var second = new AdaptiveDevelopment.ReadinessWindow<String>();
        assertTrue(first.ready(List.of("same-position"), source -> true));
        assertFalse(second.ready(List.of("same-position"), source -> false));
        assertFalse(first.ready(List.of(), source -> { fail("An empty colony has no source to inspect"); return true; }));
        assertFalse(first.ready(List.of("same-position"), source -> false));
    }

    @Test
    void aLargeBlockedCatalogRemainsBoundedAndFair()
    {
        final var review = new AdaptiveDevelopment.ReadinessWindow<Integer>();
        final var sources = IntStream.range(0, 512).boxed().toList();
        final var observed = new java.util.HashSet<Integer>();
        for (int pass = 0; pass < 86; pass++)
        {
            final var visits = new ArrayList<Integer>();
            assertFalse(review.ready(sources, source -> { visits.add(source); observed.add(source); return false; }));
            assertTrue(visits.size() <= 6);
            assertEquals(visits.size(), Set.copyOf(visits).size());
        }
        assertEquals(Set.copyOf(sources), observed);
    }
}
