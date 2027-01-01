// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;

/** One edge per verified, single-input native hut request. Never owns any token. */
final class HutOrderGraph {
    static final int MAX_OPEN = 12;
    record Edge(String product, String input) {}
    enum Decision { ORDINARY, STOCK_ONLY, DUPLICATE, CYCLE, UNRELATED, UNKNOWN }

    private HutOrderGraph() {}

    // The implied step is supplied only by the kitchen when an installed
    // furnace is a prerequisite for charcoal. It grants no crafting rights.
    static Decision assess(List<Edge> live, Edge proposal, String impliedProduct) {
        if (live == null || live.size() >= MAX_OPEN || invalid(proposal)) { return Decision.UNKNOWN; }
        if (proposal.product().equals(proposal.input())) { return Decision.CYCLE; }
        if (live.isEmpty()) { return Decision.ORDINARY; }

        var needs = new HashMap<String,String>();
        for (var edge : live) {
            if (invalid(edge)) { return Decision.UNKNOWN; }
            if (needs.putIfAbsent(edge.product(), edge.input()) != null) { return Decision.DUPLICATE; }
        }
        if (needs.containsKey(proposal.product())) { return Decision.DUPLICATE; }
        if (impliedProduct != null && (impliedProduct.isBlank()
              || needs.putIfAbsent(impliedProduct, proposal.product()) != null)) { return Decision.UNKNOWN; }

        // Each open path must end at this exact missing product. Reject
        // unrelated work, cycles already present and back-edges introduced
        // by the proposed input. At most 11 roots, each at most 12 steps.
        boolean unrelated = false;
        for (var edge : live) {
            var seen = new HashSet<String>();
            String current = edge.product();
            while (needs.containsKey(current)) {
                if (!seen.add(current)) { return Decision.CYCLE; }
                current = needs.get(current);
            }
            if (!current.equals(proposal.product())) { unrelated = true; }
            else if (seen.contains(proposal.input())) { return Decision.CYCLE; }
        }
        if (unrelated) { return Decision.UNRELATED; }
        if (needs.containsKey(proposal.input())) { return Decision.CYCLE; }
        if (needs.containsValue(proposal.input())) { return Decision.DUPLICATE; }
        return Decision.STOCK_ONLY;
    }

    private static boolean invalid(Edge edge) {
        return edge == null || edge.product() == null || edge.product().isBlank()
            || edge.input() == null || edge.input().isBlank();
    }
}
