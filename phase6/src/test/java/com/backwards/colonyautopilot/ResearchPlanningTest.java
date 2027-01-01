// Colony Autopilot - created by Backwards - https://www.curseforge.com/members/backwards/projects - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.workorders.WorkOrderType;
import com.minecolonies.api.research.IGlobalResearch;
import com.minecolonies.api.research.ILocalResearch;
import com.minecolonies.api.research.ILocalResearchTree;
import com.minecolonies.api.research.util.ResearchState;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

import java.io.InputStreamReader;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;

import static com.backwards.colonyautopilot.DependencyResolver.Decision;
import static com.backwards.colonyautopilot.DependencyResolver.State;
import static com.backwards.colonyautopilot.ResearchPlanning.*;
import static org.junit.jupiter.api.Assertions.*;

class ResearchPlanningTest
{
    private static final ResourceLocation MINE = id("blockhutminer");
    private static final ResourceLocation SMELTERY = id("blockhutsmeltery");
    private static final ResourceLocation UNIVERSITY = id("blockhutuniversity");
    private static final ResourceLocation HALL = id("blockhuttownhall");
    private static final ResourceLocation BUILDER = id("blockhutbuilder");
    private static final ResourceLocation SAWMILL = id("blockhutsawmill");
    private static final ResourceLocation FORESTER = id("blockhutlumberjack");
    private static final ResourceLocation FARM = id("blockhutfarmer");
    private static final Research HOT = research("technology/hot");
    private static final Research WOODWORK = research("technology/woodwork");
    private static final Research CROSS = research("civilian/other");
    private static final BlockPos MINE_SITE = new BlockPos(15, 65, 15);
    private static final BlockPos FORESTER_SITE = new BlockPos(24, 65, 24);
    private static final BlockPos BUILDER_SITE = new BlockPos(20, 65, 20);
    private static final BlockPos HALL_SITE = new BlockPos(10, 65, 10);
    private static final Step SMELTERY_STEP = new Step(SMELTERY, "Smeltery", 0, 1, 0);
    private static final Step SAWMILL_STEP = new Step(SAWMILL, "Sawmill", 0, 1, 0);

    @Test
    void saveAllDeclaredPrerequisitesOfAnUnadmittedGoalAndRecheckThemLive()
    {
        final Scenario colony = new Scenario();
        final Research unavailableUniversity = research("civilian/unavailable_university");
        final Research uncheckedAlternative = research("civilian/unchosen_route");
        colony.tech(WOODWORK, List.of(List.of(unavailableUniversity), List.of(new BuildingLevel(FORESTER, 3, true), uncheckedAlternative)));
        colony.technologies.put(unavailableUniversity, new Technology(Decision.blocked("University missing")));
        colony.technologies.put(uncheckedAlternative, new Technology(() -> { throw new AssertionError("An unchosen readiness supplier ran"); },
          List.of(List.of(new Research(uncheckedAlternative.branch(), uncheckedAlternative.id())))));
        final var planner = new ResearchPlanning(colony, true);
        assertEquals(State.BLOCKED, planner.plan(List.of(SAWMILL_STEP), 4, List.of()).getFirst().decision().state());
        final var snapshot = planner.dependencyGraph(200);
        final String woodwork = ResearchGraphTrace.key(WOODWORK);
        final String university = ResearchGraphTrace.key(unavailableUniversity);
        final String forest = ResearchGraphTrace.key(new BuildingLevel(FORESTER, 3, true));
        final String alternate = ResearchGraphTrace.key(uncheckedAlternative);
        assertEquals("goal/legacy/" + SAWMILL + "/0/1", snapshot.goals().getFirst().id());
        assertEquals(List.of(List.of(university), List.of(forest, alternate)), snapshot.nodes().get(woodwork).requirements());
        assertEquals("UNREVIEWED", snapshot.nodes().get(forest).state());
        assertEquals(List.of(List.of(alternate)), snapshot.nodes().get(alternate).requirements());

        final var store = PlanningGraph.load(new net.minecraft.nbt.CompoundTag(), null);
        store.put(2, snapshot);
        final var copy = PlanningGraph.load(store.save(new net.minecraft.nbt.CompoundTag(), null), null);
        assertEquals(snapshot, copy.find(2));
        assertNull(copy.find(15));

        colony.effects.put(SAWMILL, 1);
        final var changedWorld = new ResearchPlanning(colony, true);
        assertTrue(changedWorld.plan(List.of(SAWMILL_STEP), 4, List.of()).isEmpty());
        assertTrue(changedWorld.dependencyGraph(400).goals().isEmpty());
        assertEquals(State.BLOCKED.name(), copy.find(2).nodes().get(woodwork).state());
    }

    @Test
    void aSavedProviderRequestSharesNativePrerequisitesWithoutBecomingPlannerWork()
    {
        final var colony = new Scenario();
        colony.technologies.put(WOODWORK, new Technology(() -> {
            throw new AssertionError("Provider projection must not evaluate live readiness");
        }, List.of(List.of(CROSS))));
        colony.technologies.put(CROSS, new Technology(Decision.waitFor("native parent has no worker")));
        final var planner = new ResearchPlanning(colony, true);
        final var request = ResourceLocation.parse("example:research_request");
        planner.recordProviderStudy("example", request, WOODWORK, 90, State.BLOCKED, "native parent has no worker");
        assertTrue(planner.plan(List.of(), 4, List.of()).isEmpty());
        final var graph = planner.dependencyGraph(250);
        final String goal = "goal/provider/example/" + request;
        assertEquals(goal, graph.goals().getFirst().id());
        assertEquals("Addon request · example", graph.goals().getFirst().authority());
        assertEquals("", graph.nodes().get(goal).action());
        assertEquals(List.of(List.of(ResearchGraphTrace.key(WOODWORK))), graph.nodes().get(goal).requirements());
        assertEquals(List.of(List.of(ResearchGraphTrace.key(CROSS))), graph.nodes().get(ResearchGraphTrace.key(WOODWORK)).requirements());
    }

    @Test
    void unknownDependencyGraphSchemaRemainsOpaqueAndCannotBeOverwritten()
    {
        final var raw = new CompoundTag();
        raw.putInt("schema", 9);
        final var extensions = new CompoundTag();
        extensions.putString("provider", "mod:new_fields");
        raw.put("extensions", extensions);

        final var store = PlanningGraph.load(raw, null);
        assertEquals("Saved dependencies · unsupported schema 9 · existing data preserved", store.saveIssue());
        final var replacement = new PlanningGraph.Snapshot(12, false,
          List.of(new PlanningGraph.Goal("goal", "An unrelated live need", 50, "local")), Map.of());
        store.put(1, replacement);
        assertNull(store.find(1));
        assertFalse(store.isDirty());
        final var copy = store.save(new CompoundTag(), null);
        assertEquals(raw, copy);
        copy.getCompound("extensions").putString("provider", "changed");
        assertEquals(raw, store.save(new CompoundTag(), null));
    }

    @Test
    void mineAtLevelOneQueuesTheUpgradeDefinedByMineColonies() throws Exception
    {
        final JsonObject hot;
        try (var input = new InputStreamReader(Objects.requireNonNull(getClass().getResourceAsStream(
          "/data/minecolonies/researches/technology/hot.json")), StandardCharsets.UTF_8))
        {
            hot = JsonParser.parseReader(input).getAsJsonObject();
        }
        final JsonObject requirement = hot.getAsJsonArray("requirements").get(0).getAsJsonObject();
        assertEquals("minecolonies:building", requirement.get("type").getAsString());
        assertEquals(id("miner"), ResourceLocation.parse(requirement.get("building").getAsString()));
        assertEquals(2, requirement.get("level").getAsInt());
        assertEquals("minecolonies:effects/blockhutsmeltery", hot.getAsJsonArray("effects").get(0).getAsJsonObject().get("id").getAsString());
        assertEquals(4, hot.getAsJsonArray("costs").get(0).getAsJsonObject().get("count").getAsInt());

        final Scenario colony = new Scenario();
        colony.add(MINE, MINE_SITE, 1, 0, true);
        colony.tech(HOT, List.of(List.of(new BuildingLevel(MINE, requirement.get("level").getAsInt(), true))));
        assertEquals(new Order(MINE_SITE, 2), colony.next().action());
    }

    @Test
    void woodworkQueuesBothForesterUpgradesAndCountsOnlyCompletedLevels() throws Exception
    {
        final Scenario colony = woodworkColony();
        colony.add(FORESTER, FORESTER_SITE, 1, 0, true);
        assertEquals(new Order(FORESTER_SITE, 2), colony.nextWoodwork().action());
        assertTrue(colony.nextWoodwork().reason().contains("1/3 completed levels"));

        colony.add(FORESTER, FORESTER_SITE, 1, 2, true);
        assertEquals(State.IN_PROGRESS, colony.nextWoodwork().state());
        assertTrue(colony.nextWoodwork().reason().contains("1/3 completed levels"));

        colony.add(FORESTER, FORESTER_SITE, 2, 0, true);
        assertEquals(new Order(FORESTER_SITE, 3), colony.nextWoodwork().action());
        assertTrue(colony.nextWoodwork().reason().contains("2/3 completed levels"));

        colony.add(FORESTER, FORESTER_SITE, 2, 3, true);
        assertEquals(State.IN_PROGRESS, colony.nextWoodwork().state());
        colony.add(FORESTER, FORESTER_SITE, 3, 0, true);
        assertEquals(State.ACTION, colony.nextWoodwork().state());
        assertEquals(new Study(WOODWORK), colony.nextWoodwork().action());
    }

    @Test
    void woodworkCanUseASecondForesterWhenUpgradesNeedTheLockedWorkshop() throws Exception{
        var colony=woodworkColony();
        colony.add(FORESTER,FORESTER_SITE,1,0,true);
        colony.materialHolds.put(FORESTER_SITE,"workshop dependency prevents an upgrade");
        assertEquals(State.WAIT,colony.nextWoodwork().state());
        colony.builderWorkshopHold=true;
        assertEquals(new Place(FORESTER),colony.nextWoodwork().action());
        colony.add(FORESTER,FORESTER_SITE.east(12),0,1,false);
        assertEquals(State.IN_PROGRESS,colony.nextWoodwork().state());
    }

    @Test
    void explicitProviderDenialDoesNotStartTheNativeResearchAlternative()
    {
        final Scenario colony = new Scenario();
        assertEquals(new Study(WOODWORK), colony.nextWoodwork().action());
        colony.unlockHolds.put(SAWMILL, "selected provider holds Sawmill level 1");
        final Decision<Action> denied = colony.nextWoodwork();
        assertEquals(State.BLOCKED, denied.state());
        assertNull(denied.action());
        assertTrue(denied.reason().contains("selected provider holds Sawmill level 1"));
        colony.unlockHolds.clear();
        assertEquals(new Study(WOODWORK), colony.nextWoodwork().action());
    }

    @Test
    void woodworkSumsMatchingHutsAndNeedsOnlyOneUpgradeAcrossTwoLevelOneForesters() throws Exception
    {
        final Scenario colony = woodworkColony();
        colony.add(MINE, MINE_SITE, 3, 0, true);
        colony.add(FORESTER, FORESTER_SITE, 1, 0, true);
        colony.add(FORESTER, FORESTER_SITE.east(), 1, 0, true);
        assertEquals(new Order(FORESTER_SITE, 2), colony.nextWoodwork().action());
        assertTrue(colony.nextWoodwork().reason().contains("2/3 completed levels"));

        colony.add(FORESTER, FORESTER_SITE, 2, 0, true);
        assertEquals(new Study(WOODWORK), colony.nextWoodwork().action());
        colony.add(FORESTER, FORESTER_SITE, 1, 0, true);
        colony.add(FORESTER, FORESTER_SITE.west(), 1, 0, true);
        assertEquals(new Study(WOODWORK), colony.nextWoodwork().action());
    }

    @Test
    void aRepairDoesNotRaiseTheProjectedForesterLevel() throws Exception
    {
        final Scenario colony = woodworkColony();
        final int target = ColonyPlanning.levelRaisingTarget(WorkOrderType.REPAIR, 2);
        assertEquals(0, target);
        assertEquals(0, ColonyPlanning.levelRaisingTarget(WorkOrderType.REMOVE, 3));
        assertEquals(1, ColonyPlanning.levelRaisingTarget(WorkOrderType.BUILD, 1));
        assertEquals(3, ColonyPlanning.levelRaisingTarget(WorkOrderType.UPGRADE, 3));

        colony.add(FORESTER, FORESTER_SITE, 2, target, true);
        colony.siteHolds.put(FORESTER_SITE, "is waiting for repairs to finish");
        assertEquals(State.WAIT, colony.nextWoodwork().state());
        assertNull(colony.nextWoodwork().action());
        assertTrue(colony.nextWoodwork().reason().contains("2/3 completed levels"));
        assertTrue(colony.nextWoodwork().reason().contains("repairs"));
        colony.siteHolds.clear();
        assertEquals(new Order(FORESTER_SITE, 3), colony.nextWoodwork().action());
    }

    @Test
    void woodworkWaitsForAWorkerSlotAndSuppliesBeforeItCanStart() throws Exception
    {
        final Scenario colony = woodworkColony();
        colony.add(FORESTER, FORESTER_SITE, 3, 0, true);
        colony.researchers = 0;
        colony.inProgress = 1;
        colony.shortage = "64 planks";
        assertTrue(colony.nextWoodwork().reason().contains("researcher assigned"));
        assertNull(colony.nextWoodwork().action());

        colony.researchers = 1;
        assertTrue(colony.nextWoodwork().reason().contains("free University research slot"));
        assertNull(colony.nextWoodwork().action());

        colony.inProgress = 0;
        assertEquals(State.WAIT, colony.nextWoodwork().state());
        assertTrue(colony.nextWoodwork().reason().contains("64 planks"));
        colony.shortage = null;
        assertEquals(State.ACTION, colony.nextWoodwork().state());
        assertEquals(new Study(WOODWORK), colony.nextWoodwork().action());
    }

    @Test
    void researchSelectionRequiresTheParentToBeFinishedAndHonorsMineColoniesVeto()
    {
        final IBuilding university = fixture(IBuilding.class, "getBuildingLevel", 2);
        final IGlobalResearch allowed = researchEligibility(2, true);
        assertFalse(ResearchDirector.canSelectResearch(university, allowed, localResearch(null, false)));
        assertFalse(ResearchDirector.canSelectResearch(university, allowed, localResearch(ResearchState.IN_PROGRESS, false)));
        assertFalse(ResearchDirector.canSelectResearch(university, researchEligibility(2, false), localResearch(ResearchState.FINISHED, false)));
        assertTrue(ResearchDirector.canSelectResearch(university, allowed, localResearch(ResearchState.FINISHED, false)));
    }

    @Test
    void researchAboveTheUniversityLevelStaysLockedWhenTheBranchHasACapstone()
    {
        final IBuilding university = fixture(IBuilding.class, "getBuildingLevel", 5);
        final IGlobalResearch allowedByNativePredicate = researchEligibility(6, true);
        assertFalse(ResearchDirector.canSelectResearch(university, allowedByNativePredicate, localResearch(ResearchState.FINISHED, true)));
        assertTrue(ResearchDirector.canSelectResearch(university, allowedByNativePredicate, localResearch(ResearchState.FINISHED, false)));
    }

    @Test
    void slotCapacityIsLimitedByBothUniversityLevelAndAssignedWorkers()
    {
        assertFalse(ResearchDirector.hasResearchSlot(2, 0, 0));
        assertFalse(ResearchDirector.hasResearchSlot(3, 1, 1));
        assertFalse(ResearchDirector.hasResearchSlot(1, 3, 1));
        assertTrue(ResearchDirector.hasResearchSlot(3, 2, 1));
    }

    private static IGlobalResearch researchEligibility(final int depth, final boolean allowed)
    {
        return fixture(IGlobalResearch.class, method -> switch (method)
        {
            case "getBranch" -> WOODWORK.branch();
            case "getParent" -> WOODWORK.id();
            case "getDepth" -> depth;
            case "canResearch" -> allowed;
            default -> throw new AssertionError(method);
        });
    }

    private static ILocalResearchTree localResearch(final ResearchState parent, final boolean capstone)
    {
        return fixture(ILocalResearchTree.class, method -> switch (method)
        {
            case "getResearch" -> parent == null ? null : fixture(ILocalResearch.class, "getState", parent);
            case "branchFinishedHighestLevel" -> capstone;
            default -> throw new AssertionError(method);
        });
    }

    private static <T> T fixture(final Class<T> type, final String method, final Object value)
    {
        return fixture(type, name ->
        {
            assertEquals(method, name);
            return value;
        });
    }

    private static <T> T fixture(final Class<T> type, final Function<String, Object> methods)
    {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type}, (proxy, method, args) -> methods.apply(method.getName())));
    }

    private Scenario woodworkColony() throws Exception
    {
        final JsonObject woodwork;
        try (var input = new InputStreamReader(Objects.requireNonNull(getClass().getResourceAsStream(
          "/data/minecolonies/researches/technology/woodwork.json")), StandardCharsets.UTF_8))
        {
            woodwork = JsonParser.parseReader(input).getAsJsonObject();
        }
        final JsonObject requirement = woodwork.getAsJsonArray("requirements").get(0).getAsJsonObject();
        assertEquals("minecolonies:building", requirement.get("type").getAsString());
        assertEquals(id("lumberjack"), ResourceLocation.parse(requirement.get("building").getAsString()));
        assertEquals(3, requirement.get("level").getAsInt());
        assertEquals("minecolonies:effects/blockhutsawmill", woodwork.getAsJsonArray("effects").get(0).getAsJsonObject().get("id").getAsString());
        assertEquals(64, woodwork.getAsJsonArray("costs").get(0).getAsJsonObject().get("count").getAsInt());

        final Scenario colony = new Scenario();
        colony.add(HALL, HALL_SITE, 2, 0, false);
        colony.add(BUILDER, BUILDER_SITE, 3, 0, true);
        colony.tech(WOODWORK, List.of(List.of(new BuildingLevel(FORESTER, requirement.get("level").getAsInt(), true))));
        return colony;
    }

    @Test
    void missingMineIsPlacedBeforeItsResearch()
    {
        assertEquals(new Place(MINE), new Scenario().next().action());
    }

    @Test
    void observedObjectiveComparesLegalAlternativesAndPreservesItsIdentity()
    {
        final var colony = new Scenario();
        final var goal = new AdaptiveDevelopment.Goal("foundry", "Open working foundry", "available worker and unmet production",
          80, List.of(new AdaptiveDevelopment.Target(SMELTERY, 0, 1), new AdaptiveDevelopment.Target(FARM, 0, 1)));
        colony.placementHolds.put(MINE, "missing a crafted Mine block");
        final var alternative = new ResearchPlanning(colony).observedNeed(goal);
        assertEquals(new Place(FARM), alternative.decision().action());
        assertEquals(80, alternative.priority());
        colony.placementHolds.clear();
        final var prerequisite = new ResearchPlanning(colony).observedNeed(goal);
        assertEquals(new Place(MINE), prerequisite.decision().action());
        assertEquals(alternative.objectiveId(), prerequisite.objectiveId());
    }

    @Test
    void materialBlockedUpgradeResumesOnceStockArrivesWithoutBlockingAnotherGoal()
    {
        final Scenario colony = new Scenario();
        colony.add(MINE, MINE_SITE, 1, 0, true);
        colony.materialHolds.put(MINE_SITE, "level 2 blueprint needs 12 × Stone");
        var plan = colony.plan(List.of(SMELTERY_STEP, SAWMILL_STEP), 2);
        assertEquals(State.WAIT, plan.getFirst().decision().state());
        assertTrue(plan.getFirst().decision().reason().contains("12 × Stone"));
        assertEquals(new Study(WOODWORK), plan.getLast().decision().action());

        colony.materialHolds.clear();
        assertEquals(new Order(MINE_SITE, 2), colony.next().action());
    }

    @Test
    void anEarlyUniversityNeedsAFunctioningBuilderAndAnAvailableWorker()
    {
        assertFalse(GrowthDirector.wantsEarlyUniversity(false, false));
        assertFalse(GrowthDirector.wantsEarlyUniversity(true, true));
        assertTrue(GrowthDirector.wantsEarlyUniversity(true, false));
        assertTrue(GrowthDirector.workplaceStaffingHold(0, 4, 4, false).contains("housing"));
        assertTrue(GrowthDirector.workplaceStaffingHold(1, 4, 5, true).contains("staffing the Builder"));
        assertNull(GrowthDirector.workplaceStaffingHold(1, 4, 4, false));
        assertNull(GrowthDirector.workplaceStaffingHold(2, 4, 4, true));
    }

    @Test
    void missingUniversityCanBePlacedBeforeItsResearch()
    {
        final Scenario colony = new Scenario();
        colony.add(MINE, MINE_SITE, 2, 0, true);
        colony.tech(HOT, List.of(List.of(new BuildingLevel(UNIVERSITY, 1, false))));
        assertEquals(new Place(UNIVERSITY), colony.next().action());
    }

    @Test
    void missingCraftedHutItemDoesNotProposePlacement()
    {
        final Scenario colony = new Scenario();
        colony.placementHolds.put(MINE, "a crafted Mine hut item");
        assertEquals(State.WAIT, colony.next().state());
        assertNull(colony.next().action());
        assertTrue(colony.next().reason().contains("crafted Mine hut item"));
    }

    @Test
    void aStandingLevelZeroPrerequisiteGetsAConstructionOrder()
    {
        final Scenario colony = new Scenario();
        colony.add(MINE, MINE_SITE, 0, 0, false);
        assertEquals(new Order(MINE_SITE, 1), colony.next().action());
    }

    @Test
    void existingMineUpgradeIsAllowedToFinish()
    {
        final Scenario colony = new Scenario();
        colony.add(MINE, MINE_SITE, 1, 2, true);
        assertEquals(State.IN_PROGRESS, colony.next().state());
        assertTrue(colony.next().reason().contains("work order to reach level 2"));
    }

    @Test
    void mineLevelTwoPrioritizesHotOverLaterGrowthResearch()
    {
        final Scenario colony = new Scenario();
        colony.add(MINE, MINE_SITE, 2, 0, true);
        final var plan = colony.plan(List.of(SMELTERY_STEP, SAWMILL_STEP), 2);
        assertEquals(List.of(new Study(HOT), new Study(WOODWORK)), plan.stream().map(focus -> focus.decision().action()).toList());
    }

    @Test
    void activeGoalResearchPrecedesBackgroundAndRemovesDuplicates()
    {
        assertEquals(List.of(HOT, CROSS, WOODWORK),
          ResearchPlanning.prefer(List.of(HOT, CROSS, HOT), List.of(WOODWORK, HOT), Research::id));
    }

    @Test
    void populationResearchCanResolveItsPrerequisiteAtTheCitizenCap()
    {
        final Scenario colony = new Scenario();
        colony.tech(CROSS, List.of(List.of(new BuildingLevel(FARM, 1, false))));
        final var plan = new ResearchPlanning(colony).plan(List.of(new Step(SMELTERY, "Smeltery", 11, 1, 0)), 6, List.of(CROSS));
        assertEquals("Population capacity", plan.getFirst().goal());
        assertEquals(new Place(FARM), plan.getFirst().decision().action());
    }

    @Test
    void observedLaborAtThePopulationCapPlansPaidResearchWithoutALegacyBuildList()
    {
        final Scenario colony = new Scenario();
        colony.tech(CROSS, List.of(List.of(new BuildingLevel(FARM, 1, false))));
        final var planner = new ResearchPlanning(colony, true);
        assertTrue(planner.plan(List.of(), 6, List.of()).isEmpty());
        final var capacity = planner.observedPopulation(List.of(CROSS), "the funded Carpenter processing backlog");
        assertEquals(new Place(FARM), capacity.decision().action());
        assertEquals(ResearchPolicy.Priority.ESSENTIAL, ResearchPolicy.priority(capacity));
        assertEquals(ResourceLocation.parse("colonyautopilot:need/population_capacity"), capacity.objectiveId());
        assertEquals("goal/observed/population_capacity", planner.dependencyGraph(200).goals().getFirst().id());

        colony.add(FARM, new BlockPos(30, 65, 30), 1, 0, true);
        assertEquals(new Study(CROSS), new ResearchPlanning(colony).observedPopulation(List.of(CROSS), "needed worker").decision().action());
        colony.shortage = "requires the real registered research materials";
        final var unpaid = new ResearchPlanning(colony).observedPopulation(List.of(CROSS), "needed worker");
        assertEquals(State.WAIT, unpaid.decision().state());
        assertTrue(unpaid.decision().reason().contains(colony.shortage));
        colony.shortage = null;
        colony.researchers = 0;
        final var unstaffed = new ResearchPlanning(colony).observedPopulation(List.of(CROSS), "needed worker");
        assertEquals(State.WAIT, unstaffed.decision().state());
        assertNull(unstaffed.decision().action());
    }

    @Test
    void observedPopulationDependencyPreservesRunningResearchAndWithdrawsWithoutDemand()
    {
        final Scenario colony = new Scenario();
        colony.technologies.put(CROSS, new Technology(Decision.inProgress("native paid study is already running")));
        final var running = new ResearchPlanning(colony).observedPopulation(List.of(CROSS), "needed worker");
        assertEquals(State.IN_PROGRESS, running.decision().state());
        assertNull(running.decision().action());
        assertNull(new ResearchPlanning(colony).observedPopulation(List.of(CROSS), null));
        assertNull(new ResearchPlanning(colony).observedPopulation(List.of(), "needed worker"));
        colony.technologies.put(CROSS, new Technology(Decision.done()));
        final var applyingEffect = new ResearchPlanning(colony).observedPopulation(List.of(CROSS), "needed worker");
        assertEquals(State.WAIT, applyingEffect.decision().state());
        assertNull(applyingEffect.decision().action());
        assertTrue(applyingEffect.decision().reason().contains("population-cap effect"));
    }

    @Test
    void combinedMiningGateCanUseAnotherSiteOnlyWhenUpgradeIsBlocked()
    {
        final Scenario colony = new Scenario();
        colony.tech(HOT, List.of(List.of(new BuildingLevel(MINE, 3, true))));
        colony.add(MINE, MINE_SITE, 1, 0, true);
        colony.materialHolds.put(MINE_SITE, "missing specialist materials");
        assertEquals(State.WAIT, colony.next().state());
        colony.builderWorkshopHold = true;
        assertEquals(new Place(MINE), colony.next().action());
        colony.add(MINE, MINE_SITE.east(), 0, 1, false);
        assertEquals(State.IN_PROGRESS, colony.next().state());
        colony.add(MINE, MINE_SITE.east(), 1, 0, true);
        colony.materialHolds.put(MINE_SITE.east(), "missing specialist materials");
        assertEquals(new Place(MINE), colony.next().action());
        colony.add(MINE, MINE_SITE.west(), 1, 0, true);
        colony.materialHolds.put(MINE_SITE.west(), "missing specialist materials");
        assertEquals(new Study(HOT), colony.next().action());
        colony.tech(HOT, List.of(List.of(new BuildingLevel(MINE, 3, false))));
        assertEquals(State.WAIT, colony.next().state());
    }

    @Test
    void totalBuildingLevelsSatisfyACombinedRequirement()
    {
        final Scenario colony = new Scenario();
        colony.add(MINE, MINE_SITE, 1, 0, true);
        colony.add(MINE, MINE_SITE.east(), 1, 0, true);
        assertEquals(new Study(HOT), colony.next().action());
    }

    @Test
    void oneBuildingMustReachLevelForASingleBuildingRequirement()
    {
        final Scenario colony = new Scenario();
        colony.add(MINE, MINE_SITE, 1, 0, true);
        colony.add(MINE, MINE_SITE.east(), 1, 0, true);
        colony.tech(HOT, List.of(List.of(new BuildingLevel(MINE, 2, false))));
        assertEquals(new Order(MINE_SITE, 2), colony.next().action());
    }

    @Test
    void missingResearchWorkerIsReportedBeforeLookingForItems()
    {
        final Scenario colony = new Scenario();
        colony.add(MINE, MINE_SITE, 2, 0, true);
        colony.researchers = 0;
        colony.shortage = "four lava buckets";
        assertEquals(State.WAIT, colony.next().state());
        assertTrue(colony.next().reason().contains("researcher assigned"));
    }

    @Test
    void missingResearchSuppliesAreReported()
    {
        final Scenario colony = new Scenario();
        colony.add(MINE, MINE_SITE, 2, 0, true);
        colony.shortage = "four lava buckets";
        assertEquals(State.WAIT, colony.next().state());
        assertTrue(colony.next().reason().contains("four lava buckets"));
        assertEquals(new Study(HOT), colony.next().action());
    }

    @Test
    void missingBuilderIsReported()
    {
        final Scenario colony = new Scenario();
        colony.add(BUILDER, BUILDER_SITE, 2, 0, false);
        colony.add(MINE, MINE_SITE, 1, 0, true);
        assertTrue(colony.next().reason().contains("needs a staffed builder"));
    }

    @Test
    void aBuilderThatIsTooLowLevelsUpFirst()
    {
        final Scenario colony = new Scenario();
        colony.add(BUILDER, BUILDER_SITE, 1, 0, true);
        colony.add(MINE, MINE_SITE, 1, 0, true);
        assertEquals(new Order(BUILDER_SITE, 2), colony.next().action());
    }

    @Test
    void aRequiredTownHallUpgradeIsPlannedFirst()
    {
        final Scenario colony = new Scenario();
        colony.add(BUILDER, BUILDER_SITE, 3, 0, true);
        colony.add(MINE, MINE_SITE, 2, 0, true);
        colony.tech(HOT, List.of(List.of(new BuildingLevel(MINE, 3, false))));
        assertEquals(new Order(HALL_SITE, 2), colony.next().action());
    }

    @Test
    void townHallPopulationMilestoneIsRespected()
    {
        final Scenario colony = new Scenario();
        colony.add(BUILDER, BUILDER_SITE, 3, 0, true);
        colony.add(MINE, MINE_SITE, 2, 0, true);
        colony.tech(HOT, List.of(List.of(new BuildingLevel(MINE, 3, false))));
        colony.siteHolds.put(HALL_SITE, "is waiting for the next population milestone");
        assertEquals(State.WAIT, colony.next().state());
        assertTrue(colony.next().reason().contains("population milestone"));
    }

    @Test
    void aDeepChainReportsTheScanLimitWithoutRecursingIndefinitely()
    {
        final Scenario colony = new Scenario();
        Research predecessor = HOT;
        for (int index = 0; index < 60; index++)
        {
            final Research successor = research("technology/long_" + index);
            colony.tech(predecessor, List.of(List.of(successor)));
            predecessor = successor;
        }
        colony.tech(predecessor, List.of());
        assertEquals(State.WAIT, colony.next().state());
        assertTrue(colony.next().reason().contains("scan limit"));
    }

    @Test
    void unfinishedCrossBranchResearchHoldsTheUnlock()
    {
        final Scenario colony = new Scenario();
        colony.tech(HOT, List.of(List.of(CROSS)));
        colony.technologies.put(CROSS, new Technology(Decision.inProgress("Cross-branch research is in progress")));
        assertEquals(State.IN_PROGRESS, colony.next().state());
        assertTrue(colony.next().reason().contains("Cross-branch research"));
        colony.technologies.put(CROSS, new Technology(Decision.done()));
        assertEquals(new Study(HOT), colony.next().action());
    }

    @Test
    void constructionUnlockWaitsUntilTheEffectIsApplied()
    {
        final Scenario colony = new Scenario();
        colony.add(MINE, MINE_SITE, 2, 0, true);
        colony.technologies.put(HOT, new Technology(Decision.inProgress("Hot! is in progress")));
        assertEquals(State.IN_PROGRESS, colony.next().state());
        colony.technologies.put(HOT, new Technology(Decision.done()));
        assertEquals(State.WAIT, colony.next().state());
        colony.effects.put(SMELTERY, 1);
        assertTrue(colony.plan(List.of(SMELTERY_STEP), 1).isEmpty());
    }

    @Test
    void buildingUnlockStrengthMustPermitTheRequestedLevel()
    {
        assertFalse(ColonyPlanning.effectAllows(0, 1));
        assertFalse(ColonyPlanning.effectAllows(0.5, 1));
        assertTrue(ColonyPlanning.effectAllows(1, 1));
        assertFalse(ColonyPlanning.effectAllows(1, 2));
        assertTrue(ColonyPlanning.effectAllows(2, 2));
    }

    @Test
    void detectsResearchCycleAndStillOffersAnUnrelatedGoal()
    {
        final Scenario colony = new Scenario();
        colony.tech(HOT, List.of(List.of(CROSS)));
        colony.tech(CROSS, List.of(List.of(HOT)));
        final var plan = colony.plan(List.of(SMELTERY_STEP, SAWMILL_STEP), 2);
        assertEquals(State.BLOCKED, plan.get(0).decision().state());
        assertTrue(plan.get(0).decision().reason().contains("dependency cycle"));
        assertEquals(new Study(WOODWORK), plan.get(1).decision().action());
    }

    @Test
    void detectsBuildingResearchCycleAndCanUseAnAlternateRequirement()
    {
        final Scenario colony = new Scenario();
        colony.sources.put(MINE, List.of(HOT));
        assertEquals(State.BLOCKED, colony.next().state());
        assertTrue(colony.next().reason().contains("dependency cycle"));
        colony.tech(HOT, List.of(List.of(new BuildingLevel(MINE, 2, false), new BuildingLevel(FARM, 1, false))));
        assertEquals(new Place(FARM), colony.next().action());
    }

    @Test
    void anExistingOrderWinsOverAnAlternativeThatWouldPlaceAnotherHut()
    {
        final Scenario colony = new Scenario();
        colony.add(MINE, MINE_SITE, 1, 2, true);
        colony.tech(HOT, List.of(List.of(new BuildingLevel(FARM, 1, false), new BuildingLevel(MINE, 2, false))));
        assertEquals(State.IN_PROGRESS, colony.next().state());
    }

    @Test
    void existingGrowthPlansKeepTheirCountPopulationAndLookaheadSemantics()
    {
        final Scenario colony = new Scenario();
        colony.add(MINE, MINE_SITE, 0, 0, false);
        final Step placedMine = new Step(MINE, "Mine", 0, 1, 0);
        final Step populationGate = new Step(FARM, "Farm", 99, 1, 0);
        assertTrue(colony.plan(List.of(placedMine, populationGate, SMELTERY_STEP), 6).isEmpty());
        assertTrue(colony.plan(List.of(new Step(FARM, "Farm", 0, 1, 0), SMELTERY_STEP), 1).isEmpty());
        assertEquals("Smeltery", colony.plan(List.of(placedMine, SMELTERY_STEP, SAWMILL_STEP), 1).getFirst().goal());
        assertTrue(colony.plan(List.of(), 6).isEmpty());
    }

    @Test
    void futureResearchHoldsBothConstructionAndSupplyActionsWithoutCancellingNativeWork()
    {
        final var colony = new Scenario();
        colony.add(MINE, MINE_SITE, 1, 0, true);
        final var goal = new DevelopmentAgenda.Goal(id("future/hot"), "Improve a working mine", "useful future production",
          HOT, ResearchPolicy.Priority.IMPROVEMENT);
        final var missingMine = new Scenario();
        assertEquals(new Place(MINE), new ResearchPlanning(missingMine).observedIntent(goal, null).decision().action());
        assertNull(new ResearchPlanning(missingMine).observedIntent(goal, "restore operating reserves").decision().action(),
          "Optional future research must not place a missing prerequisite through the reserve hold");
        final var ready = new ResearchPlanning(colony, true).observedIntent(goal, null);
        assertEquals(new Order(MINE_SITE, 2), ready.decision().action());
        assertEquals(ResearchPolicy.Priority.IMPROVEMENT, ResearchPolicy.priority(ready));
        final var heldPlanner = new ResearchPlanning(colony, true);
        final var held = heldPlanner.observedIntent(goal, "restore critical operating reserves");
        assertEquals(State.WAIT, held.decision().state());
        assertNull(held.decision().action(), "An optional prerequisite must not remain executable through upgrade dispatch");
        assertEquals("WAIT", heldPlanner.dependencyGraph(10).nodes().get("goal/intent/" + goal.id()).state());

        colony.add(MINE, MINE_SITE, 1, 2, true);
        final var running = new ResearchPlanning(colony).observedIntent(goal, "automatic authority is paused");
        assertEquals(State.IN_PROGRESS, running.decision().state(), "The real native order remains observed during a hold");
        assertEquals(2, colony.hut(MINE_SITE).orderedLevel());

        colony.add(MINE, MINE_SITE, 2, 0, true);
        colony.shortage = "two native ingredients";
        final var supplies = new ResearchPlanning(colony).observedIntent(goal, null);
        assertEquals(State.WAIT, supplies.decision().state());
        assertEquals(new Study(HOT), supplies.decision().action());
        final var heldSupplies = new ResearchPlanning(colony).observedIntent(goal, "restore critical operating reserves");
        assertNull(heldSupplies.decision().action(), "A held optional Study must not create fresh material requests");
        colony.technologies.put(HOT, new Technology(Decision.inProgress("the paid native study is running")));
        assertEquals(State.IN_PROGRESS, new ResearchPlanning(colony).observedIntent(goal, "paused").decision().state());
        colony.technologies.put(HOT, new Technology(Decision.done()));
        assertNull(new ResearchPlanning(colony).observedIntent(goal, null), "Completed native work must retire this agenda goal");
    }

    @Test
    void futureResearchCannotBuildThroughAnExcludedOrProtectedPrerequisite()
    {
        final var colony = new Scenario();
        colony.add(MINE, MINE_SITE, 1, 0, true);
        colony.siteHolds.put(MINE_SITE, "the owner protected this site");
        final var goal = new DevelopmentAgenda.Goal(id("future/hot"), "Improve production", "a useful configured study",
          HOT, ResearchPolicy.Priority.BACKGROUND);
        final var focus = new ResearchPlanning(colony).observedIntent(goal, null);
        assertNull(focus.decision().action());
        assertTrue(focus.decision().reason().contains("protected"));
        assertEquals(ResearchPolicy.Priority.BACKGROUND, ResearchPolicy.priority(focus));
        assertFalse(ResearchPolicy.priority(focus).planned());
    }

    private static ResourceLocation id(final String path)
    {
        return ResourceLocation.fromNamespaceAndPath("minecolonies", path);
    }

    private static Research research(final String path)
    {
        return new Research(id(path.substring(0, path.indexOf('/'))), id(path));
    }

    private static final class Scenario implements ResearchPlanning.Colony
    {
        private final Map<BlockPos, Hut> huts = new HashMap<>();
        private final Map<ResourceLocation, Integer> effects = new HashMap<>();
        private final Map<ResourceLocation, String> unlockHolds = new HashMap<>();
        private final Map<ResourceLocation, List<Research>> sources = new HashMap<>(Map.of(SMELTERY, List.of(HOT), SAWMILL, List.of(WOODWORK)));
        private final Map<Research, Technology> technologies = new HashMap<>();
        private final Map<ResourceLocation, String> placementHolds = new HashMap<>();
        private final Map<BlockPos, String> siteHolds = new HashMap<>();
        private final Map<BlockPos, String> materialHolds = new HashMap<>();
        private int researchers = 1;
        private int inProgress;
        private boolean builderWorkshopHold;
        @Override public boolean builderNeedsMissingWorkshop(){return builderWorkshopHold;}
        private String shortage;

        Scenario()
        {
            add(HALL, HALL_SITE, 1, 0, false);
            add(BUILDER, BUILDER_SITE, 2, 0, true);
            tech(HOT, List.of(List.of(new BuildingLevel(MINE, 2, true))));
            tech(WOODWORK, List.of());
        }

        void tech(final Research key, final List<List<Need>> requirements)
        {
            technologies.put(key, new Technology(() -> readyToStudy(key, key.equals(HOT) ? "Hot!" : key.id().getPath(), researchers,
              ResearchDirector.hasResearchSlot(1, researchers, inProgress),
              () -> shortage), requirements));
        }

        void add(final ResourceLocation type, final BlockPos pos, final int level, final int order, final boolean staffed)
        {
            huts.put(pos, new Hut(type, pos, level, 5, order, staffed, false));
        }

        List<Focus> plan(final List<Step> steps, final int lookahead)
        {
            return new ResearchPlanning(this).plan(steps, lookahead, List.of());
        }

        Decision<Action> next()
        {
            return plan(List.of(SMELTERY_STEP), 1).getFirst().decision();
        }

        Decision<Action> nextWoodwork()
        {
            return plan(List.of(SAWMILL_STEP), 1).getFirst().decision();
        }

        @Override public List<Hut> huts(final ResourceLocation type) { return huts.values().stream().filter(h -> h.type().equals(type)).toList(); }
        @Override public Hut hut(final BlockPos pos) { return huts.get(pos); }
        @Override public int count(final ResourceLocation type) { return huts(type).size(); }
        @Override public boolean waived(final ResourceLocation type) { return false; }
        @Override public boolean unlocked(final ResourceLocation type, final int level) { return !sources.containsKey(type) || effects.getOrDefault(type, 0) >= level; }
        @Override public String unlockHold(final ResourceLocation type, final int level) { return unlockHolds.get(type); }
        @Override public List<Research> unlocks(final ResourceLocation type, final int level) { return sources.getOrDefault(type, List.of()); }
        @Override public Technology technology(final Research research) { return technologies.get(research); }
        @Override public String name(final ResourceLocation type) { return type.getPath().replace("blockhut", ""); }
        @Override public int citizens() { return 10; }
        @Override public ResourceLocation townHall() { return HALL; }
        @Override public ResourceLocation builderHut() { return BUILDER; }
        @Override public boolean canBuild(final BlockPos builder, final BlockPos site) { return true; }
        @Override public String siteHold(final Hut hut) { return siteHolds.get(hut.pos()); }
        @Override public String materialHold(final Hut hut) { return materialHolds.get(hut.pos()); }
        @Override public boolean upgradesEnabled() { return true; }
        @Override
        public Decision<Action> placement(final ResourceLocation type)
        {
            final String hold = placementHolds.get(type);
            return hold == null ? Decision.act(new Place(type), "place " + name(type)) : Decision.waitFor(hold);
        }
        @Override public String orderProgress(final BlockPos site) { return ""; }
    }
}
