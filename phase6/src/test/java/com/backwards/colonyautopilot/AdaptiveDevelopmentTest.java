// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import org.junit.jupiter.api.Test;

import java.util.List;

import static com.backwards.colonyautopilot.AdaptiveDevelopment.*;
import static org.junit.jupiter.api.Assertions.*;

class AdaptiveDevelopmentTest
{
    @Test
    void largerHousingOnlyForMultipleUncoveredFutureJobs()
    {
        assertTrue(new LaborHousing(3, 1, 0, 0, 0, "", 0, false, true, false).multipleSeats());
        assertFalse(new LaborHousing(3, 1, 1, 0, 0, "", 0, false, true, false).multipleSeats());
        assertFalse(new LaborHousing(3, 1, 0, 0, 1, "", 0, false, true, false).multipleSeats());
        assertFalse(new LaborHousing(3, 1, 0, 0, 0, "", 0, false, false, false).multipleSeats());
    }

    private static final Capacity NONE = new Capacity(0, 0, 0);
    private static final Capacity BASIC_BUILDERS = new Capacity(1, 1, 0);
    private static final Housing HOUSED = new Housing(0, 3, null, 1, 0, 0);
    private static final Food FED = new Food(0, 10, 0);
    private static final Deliveries QUIET = new Deliveries(0, NONE, 0, 0, 0, 0, 0, 0, true);

    @Test
    void restoringAnEarlierClockDoesNotStarveCitizensWaitingForFood(){
        assertTrue(FoundingFood.lastTurn(480000,20)<FoundingFood.lastTurn(19,20));
        assertTrue(FoundingFood.lastTurn(19,20)<FoundingFood.lastTurn(20,20));
    }

    @Test
    void blockedStarvingCitizenLeavesTurnsForOtherFoodWorkers(){
        assertEquals(0,FoundingFood.mealPriority(0,100,1000));
        assertEquals(1,FoundingFood.mealPriority(0,920,1000));
        assertEquals(1,FoundingFood.mealPriority(8,100,1000));
        assertEquals(0,FoundingFood.mealPriority(0,2000,1000));
    }

    @Test
    void foodAlreadyInWarehouseCallsForDeliveryBeforeMoreGrowers(){
        var result=goals(new Observation(1,BASIC_BUILDERS,2,HOUSED,new Food(4,8,0,null,40),QUIET,false,false));
        assertTrue(result.stream().anyMatch(g->g.id().equals("food_delivery")));
        assertTrue(result.stream().flatMap(g->g.choices().stream()).noneMatch(t->t.hut().getPath().equals("blockhutfarmer")));
    }

    @Test
    void aHealthyColonyHasNoAutomaticConstructionChecklist()
    {
        assertTrue(goals(new Observation(1, BASIC_BUILDERS, 5, HOUSED, FED, QUIET, false, false)).isEmpty());
    }

    @Test
    void bootstrapUsesAnAdultAndPrefersStaffingOverDuplicatingAnEmptyBuildersHut()
    {
        final var bootstrap = goals(new Observation(0, NONE, 2, HOUSED, FED, QUIET, false, false)).getFirst();
        assertEquals("builder", bootstrap.id());
        assertEquals("minecolonies:blockhutbuilder", bootstrap.choices().getFirst().hut().toString());

        final var standing = goals(new Observation(1, new Capacity(1, 0, 0), 2, HOUSED, FED, QUIET, false, false)).getFirst();
        assertEquals(bootstrap.id(), standing.id());
        assertTrue(standing.choices().isEmpty());
        assertTrue(standing.observation().contains("staff an existing"));
    }

    @Test
    void foodShortageComparesProducersAndYieldsToStandingOrCommittedWorkplaces()
    {
        final var urgent = goals(new Observation(1, BASIC_BUILDERS, 1, HOUSED, new Food(3, 10, 0), QUIET, false, false)).getFirst();
        assertEquals("food", urgent.id());
        assertEquals(List.of("minecolonies:blockhutfarmer", "minecolonies:blockhutfisherman"),
          urgent.choices().stream().map(choice -> choice.hut().toString()).toList());
        final var existing = goals(new Observation(1, BASIC_BUILDERS, 1, HOUSED, new Food(3, 10, 1), QUIET, false, false)).getFirst();
        assertEquals(urgent.id(), existing.id());
        assertTrue(existing.choices().isEmpty());
        assertTrue(goals(new Observation(1, BASIC_BUILDERS, 1, HOUSED, new Food(3, 0, 0), QUIET, false, false)).isEmpty());
    }

    @Test
    void housingUsesAnActualBedShortageAndExistingPendingHousing()
    {
        final var full = new Housing(2, 0, null, 1, 0, 0);
        final var plan = goals(new Observation(1, BASIC_BUILDERS, 2, full, FED, QUIET, false, false)).getFirst();
        assertEquals("housing", plan.id());
        assertEquals("minecolonies:blockhutcitizen", plan.choices().getFirst().hut().toString());
        assertEquals(2, plan.choices().getFirst().count());
        final var pending = new Housing(2, 0, null, 2, 1, 0);
        final var held = goals(new Observation(1, BASIC_BUILDERS, 2, pending, FED, QUIET, false, false)).getFirst();
        assertEquals(plan.id(), held.id());
        assertTrue(held.choices().isEmpty());
    }

    @Test
    void widespreadHomelessnessAndPendingHiresPrioritizeFirstResidenceOverHall(){
        var homeless=new Housing(4,0,null,0,0,0);
        for(int available:List.of(1,3)){
            var plans=goals(new Observation(0,BASIC_BUILDERS,available,homeless,new Food(0,4,0),QUIET,false,false));
            var house=plans.stream().filter(g->g.id().equals("housing")).findFirst().orElseThrow();
            var hall=plans.stream().filter(g->g.id().equals("town_hall")).findFirst().orElseThrow();
            assertTrue(house.urgency()>hall.urgency());
            assertEquals(available==1?92:91,house.urgency());
        }
    }

    @Test
    void hungryFoundersCanPlanFoodWhileTheTownHallNeedsConstruction()
    {
        var plans=goals(new Observation(0,BASIC_BUILDERS,2,HOUSED,new Food(3,4,0),QUIET,false,false));
        var hall=plans.stream().filter(g->g.id().equals("town_hall")).findFirst().orElseThrow();
        var food=plans.stream().filter(g->g.id().equals("food")).findFirst().orElseThrow();
        assertTrue(food.urgency()>hall.urgency());
        assertTrue(hall.choices().isEmpty(),"An unfunded Hall excavation would occupy the only construction crew during starvation");
    }

    @Test
    void expandsDeliveryCapacityOnlyWhenTheExistingFullyStaffedServiceIsOverloaded()
    {
        final var courier = new Capacity(1, 1, 0);
        final var logistics = new Deliveries(1, courier, 0, 4, 2, 1, 1, 1, true);
        final var plan = goals(new Observation(1, BASIC_BUILDERS, 2, HOUSED, FED, logistics, false, false)).getFirst();
        assertEquals("delivery", plan.id());
        assertEquals(2, plan.choices().getFirst().count());
        final var withVacancy = new Deliveries(1, new Capacity(2, 1, 0), 0, 4, 2, 1, 1, 1, true);
        assertTrue(goals(new Observation(1, BASIC_BUILDERS, 2, HOUSED, FED, withVacancy, false, false)).getFirst().choices().isEmpty());
    }

    @Test
    void oneIdleMemberOfAnExistingCourierTeamPreventsAnotherHut()
    {
        final var team = new Deliveries(1, new Capacity(1, 1, 0), 0, 6, 2, 2, 3, 3, true);
        assertTrue(deliveryGoal(team).choices().isEmpty(), "Two busy workers do not exhaust a three-worker native crew");
    }

    @Test
    void fullyBusyCourierTeamsNeedTwoQueuedDeliveriesPerCitizenBeforeExpanding()
    {
        final var hut = new Capacity(1, 1, 0);
        assertTrue(deliveryGoal(new Deliveries(1, hut, 0, 5, 2, 3, 3, 3, true)).choices().isEmpty());
        final var overloaded = deliveryGoal(new Deliveries(1, hut, 0, 6, 2, 3, 3, 3, true));
        assertEquals(2, overloaded.choices().getFirst().count());
    }

    @Test
    void unavailableOrManualCourierServiceDoesNotTurnQueuePressureIntoNewConstruction()
    {
        final var hut = new Capacity(1, 1, 0);
        assertTrue(deliveryGoal(new Deliveries(1, hut, 0, 6, 2, 3, 3, 2, true)).choices().isEmpty());
        assertTrue(deliveryGoal(new Deliveries(1, hut, 0, 6, 2, 3, 3, 3, false)).choices().isEmpty());
        assertTrue(deliveryGoal(new Deliveries(1, hut, 0, 6, 2, 0, 0, 0, true)).choices().isEmpty(),
          "A staffed hut without an observed linked native Courier needs repair before expansion");
    }

    @Test
    void multipleWorkersInOneHutDoNotConcealAnExistingVacantOrPendingHut()
    {
        for (final var huts : List.of(new Capacity(2, 1, 0), new Capacity(2, 1, 1)))
        {
            assertTrue(deliveryGoal(new Deliveries(1, huts, 0, 6, 2, 3, 3, 3, true)).choices().isEmpty());
        }
        assertEquals(1, deliveryGoal(new Deliveries(1, NONE, 0, 2, 1, 0, 0, 0, true)).choices().getFirst().count());
    }

    @Test
    void provenExtraCourierDemandRetainsOnlyTheExistingEligibleAdultReserve()
    {
        assertEquals(0, courierFutureWorkers(0, 0, 0, 1), "An empty reserve cannot invent another population target");
        assertEquals(0, courierFutureWorkers(1, 0, 1, 1), "One idle adult is retained by the default reserve");
        assertEquals(1, courierFutureWorkers(2, 0, 2, 1), "A second eligible adult can fill the one proven Courier seat");
        assertEquals(1, courierFutureWorkers(1, 0, 1, 0), "Disabling the reserve exposes the existing adult");
    }

    @Test
    void courierReserveDoesNotConsumeChildrenUnavailableAdultsOrAlreadyCommittedLabor()
    {
        assertEquals(2, courierFutureWorkers(3, 0, 1, 8), "Only the one eligible adult may belong to the reserve");
        assertEquals(1, courierFutureWorkers(1, 1, 1, 1), "The sole existing adult still covers a committed essential vacancy");
        assertEquals(1, courierFutureWorkers(2, 1, 2, 1), "Retain an idle reserve only after covering the existing vacancy");
    }

    private static Goal deliveryGoal(final Deliveries deliveries)
    {
        return goals(new Observation(1, BASIC_BUILDERS, 2, HOUSED, FED, deliveries, false, false)).stream()
          .filter(goal -> goal.id().equals("delivery")).findFirst().orElseThrow();
    }
}
