// Colony Autopilot - GPL-3.0
package com.backwards.colonyautopilot;

/**
 * Reserve one genuinely due construction-review turn when food and founding
 * material work compete. Ordinary food scheduling resumes on its next review;
 * an urgent meal or emergency always retains first refusal.
 */
final class FoundingTurnFairness {
    private FoundingTurnFairness(){}

    static boolean constructionFirst(boolean bothDue,boolean supplyTurn,boolean liveBuilderBill,
        boolean hungryFounder,boolean emergency){
        return bothDue && supplyTurn && liveBuilderBill && !hungryFounder && !emergency;
    }
}
