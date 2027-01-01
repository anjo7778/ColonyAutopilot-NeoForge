// Colony Autopilot - created by Backwards - https://www.curseforge.com/members/backwards/projects - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import com.minecolonies.api.IMinecoloniesAPI;
import com.minecolonies.api.MinecoloniesAPIProxy;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.jobs.ModJobs;
import com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule;
import com.minecolonies.api.colony.buildings.registry.BuildingEntry;
import com.minecolonies.api.colony.buildings.registry.IBuildingRegistry;
import com.minecolonies.api.eventbus.events.colony.ColonyDeletedModEvent;
import com.minecolonies.api.items.component.ColonyId;
import com.minecolonies.api.research.IGlobalResearch;
import com.minecolonies.api.research.IGlobalResearchTree;
import com.minecolonies.api.research.ILocalResearch;
import com.minecolonies.api.research.ILocalResearchTree;
import com.minecolonies.api.research.IResearchEffect;
import com.minecolonies.api.research.IResearchRequirement;
import com.minecolonies.api.research.requirements.BuildingResearchRequirement;
import com.minecolonies.api.research.requirements.ResearchResearchRequirement;
import com.minecolonies.api.research.util.ResearchConstants;
import com.minecolonies.api.research.util.ResearchState;
import com.minecolonies.api.util.InventoryUtils;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingUniversity;
import com.minecolonies.core.research.LocalResearch;
import com.minecolonies.core.research.GlobalResearchEffect;
import com.minecolonies.core.tileentities.TileEntityRack;
import com.backwards.colonyautopilot.api.internal.AddonRegistry;
import com.mojang.authlib.GameProfile;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.common.crafting.SizedIngredient;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.OnDatapackSyncEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.items.IItemHandler;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class ResearchDirector
{
    private static final int PERIOD_TICKS = 600;
    private ColonyPlanning planning;

    void setPlanning(final ColonyPlanning planning)
    {
        this.planning = planning;
        planning.setResearch(this);
    }

    private record WantedResearch(ResourceLocation branch, ResourceLocation id, int depth, Block unlocks, int tier,
                                  ResearchPolicy.Priority priority, String reason)
    {
        WantedResearch(final ResourceLocation branch, final ResourceLocation id, final int depth, final Block unlocks, final int tier)
        {
            this(branch, id, depth, unlocks, tier, ResearchPolicy.Priority.BACKGROUND, "useful configured research during spare capacity");
        }
    }

    private record SupplyChoice(BuildingUniversity university, IGlobalResearch research, ResearchSupplies.Readiness demand,
                                ColonyEconomy.ResearchSupply supply, int rank, WantedResearch wanted) {}
    private record ProtectedStudy(BuildingUniversity university, IGlobalResearch research, boolean slotProtected) {}
    record ResearchSite(BuildingUniversity university, ResearchSupplies.Readiness readiness, boolean inFlight) {}

    private enum Start
    {
        STARTED, REFUSED, WAITS_FOR_FUNDS, SAVING
    }

    private int tickCounter = 20;

    private final ColonyRota rota = new ColonyRota();
    private final ColonyRota workbenchReviews = new ColonyRota();

    private final Map<String, List<WantedResearch>> wantedBySignature = new HashMap<>();

    private final Set<Map.Entry<ColonyId, ResourceLocation>> neverConjuredLogged = new HashSet<>();

    private final Set<ResourceLocation> vetoWarned = new HashSet<>();
    private final Map<ColonyId, String> supplyWaiting = new HashMap<>();
    private ColonyEconomy economy;

    void setEconomy(final ColonyEconomy economy)
    {
        this.economy = economy;
    }

    private static String planSignature(final IColony colony)
    {
        return AutopilotConfig.live(colony, AutopilotConfig.NO_GRAVES) + "|" + AutopilotConfig.get(colony, AutopilotConfig.RESEARCH_FULL_TREE)
                 + "|" + AutopilotConfig.RESEARCH_CAPSTONES.get() + "|" + AutopilotConfig.RESEARCH_FORKS.get()
                 + "|" + AutopilotConfig.live(colony, AutopilotConfig.UNLIMITED_RECIPES)
                 + "|" + ProviderProgression.selected(colony) + "|" + AddonRegistry.researchStudies().hashCode();
    }

    private List<WantedResearch> planFor(final IColony colony)
    {
        if (wantedBySignature.size() > 64) { wantedBySignature.clear(); }
        return wantedBySignature.computeIfAbsent(planSignature(colony), signature -> computeWanted(colony));
    }

    @SubscribeEvent
    public void onServerStarted(final ServerStartedEvent event)
    {

        wantedBySignature.clear();
        neverConjuredLogged.clear();
        vetoWarned.clear();
        supplyWaiting.clear();
    }

    @SubscribeEvent
    public void onDatapackSync(final OnDatapackSyncEvent event)
    {
        if (event.getPlayer() == null)
        {
            wantedBySignature.clear();
            if (planning != null) { planning.clear(); }
        }
    }

    public void subscribeToMineColonies()
    {
        IMinecoloniesAPI.getInstance().getEventBus().subscribe(ColonyDeletedModEvent.class, this::onColonyDeleted);
    }

    private void onColonyDeleted(final ColonyDeletedModEvent event)
    {
        final IColony colony = event.getColony();
        if (colony == null)
        {
            return;
        }
        final ColonyId key = ColonyAutopilot.colonyKey(colony);
        neverConjuredLogged.removeIf(entry -> entry.getKey().equals(key));
        supplyWaiting.remove(key);
    }

    @SubscribeEvent
    public void onServerTick(final ServerTickEvent.Post event)
    {
        if (!AutopilotConfig.masterOn())
        {
            Treasury.clearWaitingResearch();
            return;
        }
        if (++tickCounter >= PERIOD_TICKS)
        {
            tickCounter = 0;

            supplyWaiting.keySet().retainAll(rota.fill(event.getServer()));
        }
        // Recheck the active workbench while its worker still has a route.
        // Reuse the normal review so all authority and native costs are checked again.
        if (tickCounter % 40 == 0) {
            var waiting = workbenchReviews.next(event.getServer());
            if (waiting != null) { rota.add(event.getServer(), waiting); }
        }
        for (final IColony colony : rota.take(event.getServer()))
        {
            if (!StrategicGovernor.mayDispatch(colony, StrategicPolicy.Category.RESEARCH))
            {
                // Leave native and already submitted supply work with its owners.
                continue;
            }

            try
            {
                if (GovernorSettings.permits(colony, StrategicPolicy.Category.RESEARCH)
                      && GovernorSettings.permits(colony, StrategicPolicy.Category.SPENDING))
                {
                    grantFreeResearch(colony);
                }
            }
            catch (final Exception e)
            {
                ColonyAutopilot.LOGGER.warn("Free research grant failed for colony {}", colony.getName(), e);
            }
            try (var trace = ColonyJobTrace.begin("research"))
            {
                if (AutopilotConfig.get(colony, AutopilotConfig.AUTO_RESEARCH))
                {
                    evaluate(colony);
                }
                else
                {
                    ResearchSupplyRequests.clear(colony);
                    supplyWaiting.remove(ColonyAutopilot.colonyKey(colony));
                    Treasury.setWaitingResearch(colony, 0);
                    Treasury.clearReserve(colony, "the university's research is switched off");
                }
            }
            catch (final Exception e)
            {
                ColonyAutopilot.LOGGER.warn("Research evaluation failed for colony {}", colony.getName(), e);
            }
        }
    }

    private void grantFreeResearch(final IColony colony)
    {
        if (AutopilotConfig.realisticProgression(colony))
        {
            return;
        }
        final boolean freeSpeed = AutopilotConfig.live(colony, AutopilotConfig.RESEARCH_FREE_BUILD_SPEED);
        final boolean freeBarracks = AutopilotConfig.live(colony, AutopilotConfig.RESEARCH_FREE_BARRACKS);
        final boolean freeBlacksmith = AutopilotConfig.live(colony, AutopilotConfig.RESEARCH_FREE_BLACKSMITH);
        final boolean freePopulation = AutopilotConfig.live(colony, AutopilotConfig.RESEARCH_FREE_POPULATION);
        final boolean freeDruid = AutopilotConfig.live(colony, AutopilotConfig.RESEARCH_FREE_DRUID);
        if (!freeSpeed && !freeBarracks && !freeBlacksmith && !freePopulation && !freeDruid)
        {
            return;
        }
        final List<BuildingUniversity> universities = researchUniversities(colony);
        if (universities.isEmpty())
        {
            return;
        }
        final ResourceLocation barracksEffect = freeBarracks
          ? colony.getResearchManager().getResearchEffectIdFrom(ModBlocks.blockHutBarracks) : null;
        final ResourceLocation blacksmithEffect = freeBlacksmith
          ? colony.getResearchManager().getResearchEffectIdFrom(ModBlocks.blockHutBlacksmith) : null;
        final ILocalResearchTree local = colony.getResearchManager().getResearchTree();
        final IGlobalResearchTree tree = IGlobalResearchTree.getInstance();
        int granted = 0;

        final Set<String> grantedFor = new LinkedHashSet<>();
        for (final ResourceLocation branch : tree.getBranches())
        {
            final Deque<ResourceLocation> queue = new ArrayDeque<>(tree.getPrimaryResearch(branch));
            final Set<ResourceLocation> visited = new HashSet<>();
            while (!queue.isEmpty())
            {
                final ResourceLocation id = queue.poll();
                if (!visited.add(id))
                {
                    continue;
                }
                final IGlobalResearch research = tree.getResearch(branch, id);
                if (research == null || ProviderResearch.owner(colony, branch, id) != null)
                {
                    continue;
                }
                queue.addAll(research.getChildren());
                String wantedFor = null;
                for (final IResearchEffect effect : research.getEffects())
                {
                    if (freeSpeed && (ResearchConstants.BLOCK_PLACE_SPEED.equals(effect.getId()) || ResearchConstants.BLOCK_BREAK_SPEED.equals(effect.getId())))
                    {
                        wantedFor = "build speed";
                    }
                    else if (barracksEffect != null && barracksEffect.equals(effect.getId()))
                    {
                        wantedFor = "barracks";
                    }
                    else if (blacksmithEffect != null && blacksmithEffect.equals(effect.getId()))
                    {
                        wantedFor = "blacksmith";
                    }
                    else if (freePopulation && ResearchConstants.CITIZEN_CAP.equals(effect.getId()))
                    {
                        wantedFor = "population";
                    }
                    else if (freeDruid && ResearchConstants.DRUID_USE_POTIONS.equals(effect.getId()))
                    {
                        wantedFor = "druid potions";
                    }
                    if (wantedFor != null)
                    {
                        break;
                    }
                }
                if (wantedFor == null)
                {
                    continue;
                }

                final Deque<IGlobalResearch> line = new ArrayDeque<>();
                final Set<ResourceLocation> ancestry = new HashSet<>();
                IGlobalResearch node = research;
                while (node != null && ancestry.add(node.getId()))
                {
                    line.push(node);
                    node = node.getParent() == null ? null : tree.getResearch(branch, node.getParent());
                }
                if (node != null)
                {
                    continue;
                }
                final int before = granted;
                for (final IGlobalResearch step : line)
                {
                    if (ProviderResearch.owner(colony, step.getBranch(), step.getId()) != null) { break; }
                    final ILocalResearch entry = local.getResearch(branch, step.getId());
                    if (entry != null)
                    {
                        if (entry.getState() != ResearchState.FINISHED)
                        {
                            break;
                        }
                        continue;
                    }
                    final BuildingUniversity university = researchUniversity(universities, step, local);
                    if (university == null || !hasResearchSlot(university.getBuildingLevel(), researcherCount(university), local.getResearchInProgress().size())
                          || !requirementsFulfilled(colony, step))
                    {
                        break;
                    }
                    final LocalResearch done = new LocalResearch(step.getId(), branch, step.getDepth());
                    done.setState(ResearchState.FINISHED);
                    done.setProgress(tree.getBranchData(branch).getBaseTime(step.getDepth()));
                    local.addResearch(branch, done);
                    for (final IResearchEffect effect : step.getEffects())
                    {
                        colony.getResearchManager().getResearchEffects().applyEffect(effect);
                    }
                    granted++;
                }
                if (granted > before)
                {
                    grantedFor.add(wantedFor);
                }
            }
        }
        if (granted > 0)
        {
            colony.getResearchManager().markDirty();
            planning.invalidate(ColonyAutopilot.colonyKey(colony));
            ColonyAutopilot.LOGGER.info("[{}] {} researches granted free ({}, with prerequisites)", colony.getName(), granted, String.join(" + ", grantedFor));
        }
    }

    private void evaluate(final IColony colony)
    {

        Treasury.setWaitingResearch(colony, 0);

        if (!(colony.getWorld() instanceof ServerLevel level))
        {
            return;
        }

        if (!AutopilotConfig.progressionMode(colony))
        {
            Treasury.clearReserve(colony, "Progression Mode is off");
        }

        final List<BuildingUniversity> universities = researchUniversities(colony);
        if (universities.isEmpty())
        {
            supplyWaiting.remove(ColonyAutopilot.colonyKey(colony));
            Treasury.clearReserve(colony, "no university stands");
            return;
        }

        final BuildingUniversity hiringUniversity = universities.getFirst();
        final WorkerBuildingModule researchers = researcherModule(hiringUniversity);
        if (GovernorSettings.permits(colony, StrategicPolicy.Category.EMPLOYMENT)
              && researchers != null && !researchers.isFull() && !WorkforceDirector.manages(colony, researchers)
              && com.minecolonies.core.util.BuildingUtils.canAutoHire(hiringUniversity, researchers.getHiringMode(), researchers.getJobEntry()))
        {
            final ICitizenData jobless = WorkforceDirector.automaticCandidate(colony, researchers);
            if (jobless != null && WorkforceDirector.assignmentAllowed(jobless, researchers) && researchers.assignCitizen(jobless))
            {
                ColonyAutopilot.LOGGER.info("[{}] assigned {} to the university ({}/{} researcher slots staffed) — each filled slot runs one more concurrent research",
                  colony.getName(), jobless.getName(), researchers.getAssignedCitizen().size(), researchers.getModuleMax());
                planning.invalidate(ColonyAutopilot.colonyKey(colony));
            }
        }

        final ILocalResearchTree localTree = colony.getResearchManager().getResearchTree();

        final int inProgress = localTree.getResearchInProgress().size();

        final ColonyGrounds.Reserve reserve = ColonyGrounds.get(level).reserve(colony.getID());
        if (reserve != null)
        {
            final ResourceLocation reserved = ResourceLocation.tryParse(reserve.id());
            if (reserved != null && (localTree.hasCompletedResearch(reserved)
                                       || localTree.getResearchInProgress().stream().anyMatch(running -> reserved.equals(running.getId()))))
            {
                Treasury.clearReserve(colony, "it already began");
            }
            else if (universities.stream().noneMatch(building -> researcherCount(building) > 0))
            {
                Treasury.clearReserve(colony, "no researcher works at the university");
            }
        }
        final ColonyId key = ColonyAutopilot.colonyKey(colony);
        final boolean supplied = AutopilotConfig.requiresResearchItems(colony);
        final boolean nativeRequests = supplied && AutopilotConfig.researchSupplyRequests(colony);
        final boolean directTransfer = !nativeRequests && !AutopilotConfig.survivalMode();
        if (!nativeRequests)
        {
            ResearchSupplyRequests.clear(colony);
            supplyWaiting.remove(key);
        }
        if (universities.stream().noneMatch(building -> hasResearchSlot(building.getBuildingLevel(), researcherCount(building), inProgress)))
        {
            final var running = localTree.getResearchInProgress().stream().limit(3).map(study -> {
                final var definition = IGlobalResearchTree.getInstance().getResearch(study.getBranch(), study.getId());
                final var branch = IGlobalResearchTree.getInstance().getBranchData(study.getBranch());
                final String name = definition == null ? study.getId().toString() : MutableComponent.create(definition.getName()).getString();
                return name + " " + study.getProgress() + (branch == null ? "" : "/" + branch.getBaseTime(study.getDepth()));
            }).collect(java.util.stream.Collectors.joining(" · "));
            if (!running.isEmpty()) { supplyWaiting.put(key, "Paid research in progress · " + running); }
            else { supplyWaiting.put(key, "Research needs an available staffed University slot"); }
            return;
        }

        final List<WantedResearch> wanted = prioritizedResearch(colony);

        // Once an export pays for a specific study, the normal warehouse view no
        // longer includes ingredients already being moved to the workbench.
        // Keep that study first without extending the time limit on each scan.
        final String receiptKey = "colonyautopilot:study_export";
        WantedResearch funded = null;
        if (nativeRequests && reserve != null && Treasury.credits(colony) >= reserve.credits()
              && AutopilotConfig.progressionMode(colony) && AutopilotConfig.live(colony, AutopilotConfig.RESEARCH_CROP_SALE))
        {
            for (var university : universities)
            {
                if (DashboardSiteSettings.protectedBuilding(colony, university.getID())
                      || !(level.getBlockEntity(university.getID()) instanceof TileEntityRack rack)
                      || !rack.getPersistentData().contains(receiptKey)) { continue; }
                var receipt = ResearchPolicy.SlotWait.load(rack.getPersistentData().getCompound(receiptKey));
                if (reserve.id().equals(receipt.study()) && ResearchPolicy.deliveryWindow(receipt.since(), level.getGameTime()))
                {
                    funded = wanted.stream().filter(w -> w.id().toString().equals(receipt.study())
                          && StrategicGovernor.permits(colony, StrategicAction.study(w.branch(), w.id()))).findFirst().orElse(null);
                    if (funded != null) { break; }
                }
            }
        }
        final String downtime = downtimeHold(colony);
        final int freeSlots = universities.stream().mapToInt(building -> Math.min(building.getBuildingLevel(), researcherCount(building)))
          .max().orElse(0) - inProgress;
        final boolean plansResearch = AutopilotConfig.get(colony, AutopilotConfig.PLAN_RESEARCH);
        int waitingForFunds = 0;
        int fundsPriority = Integer.MAX_VALUE;

        boolean picked = false;
        String refusedStudy = null;
        SupplyChoice supplyChoice = null;
        ProtectedStudy approaching = null;
        String optionalHold = null;
        int supplyProbes = 0;
        for (final WantedResearch want : wanted)
        {
            if (funded != null && funded != want) { continue; }
            final var action = StrategicAction.study(want.branch(), want.id());
            if (!StrategicGovernor.permits(colony, action))
            {
                continue;
            }
            if (want.priority().ordinal() > fundsPriority)
            {
                break;
            }
            if (localTree.getResearch(want.branch(), want.id()) != null)
            {
                continue;
            }
            final IGlobalResearch research = IGlobalResearchTree.getInstance().getResearch(want.branch(), want.id());
            if (research == null || plansResearch && !permitsAutomatedChoice(colony, research))
            {
                continue;
            }
            final boolean providerStudy = ProviderResearch.owner(colony, want.branch(), want.id()) != null;
            if (providerStudy && (!ProviderResearch.available(colony, want.branch(), want.id())
              || ProviderResearch.definitionHold(research) != null || AddonRuntime.claimsStudy(colony, want.branch(), want.id())))
            {
                continue;
            }
            final boolean useSupplies = supplied || providerStudy;
            final boolean allowDirectTransfer = directTransfer && !providerStudy;
            if (!requirementsFulfilled(colony, research))
            {
                continue;
            }
            final ResearchSite site = useSupplies && nativeRequests
              ? suppliedUniversity(colony, universities, research, localTree, inProgress) : null;
            final BuildingUniversity university = useSupplies && nativeRequests
              ? site == null ? null : site.university() : researchUniversity(universities, research, localTree);
            if (university == null || !hasResearchSlot(university.getBuildingLevel(), researcherCount(university), inProgress))
            {
                continue;
            }

            if (funded != want && !want.priority().planned())
            {
                final String hold = optionalStudyHold(colony, university, research, approaching, freeSlots, downtime);
                if (hold != null)
                {
                    if (optionalHold == null) { optionalHold = want.priority().label + " research waits · " + hold; }
                    continue;
                }
            }

            if (useSupplies && !allowDirectTransfer)
            {
                final var demand = site == null ? ResearchSupplies.readiness(colony, university, research, false) : site.readiness();
                if (demand.shortage() != null)
                {
                    if (nativeRequests && demand.cost() != null)
                    {
                        if (AutopilotConfig.progressionMode(colony) && Treasury.credits(colony) < fee(research))
                        {
                            if (picked || supplyChoice != null || !want.priority().planned() || economy == null
                                  || providerStudy || DashboardSiteSettings.protectedBuilding(colony, university.getID())
                                  || reserve != null && !reserve.id().equals(want.id().toString())
                                  || !(level.getBlockEntity(university.getID()) instanceof TileEntityRack receiptRack)
                                  || !economy.fundStudy(colony, level, fee(research))) {
                                if (want.priority().planned() && optionalHold == null) {
                                    optionalHold = want.id() + " needs a funded research fee before procurement";
                                }
                                continue;
                            }
                            long now = level.getGameTime();
                            receiptRack.getPersistentData().put(receiptKey,
                                  new ResearchPolicy.SlotWait(want.id().toString(), 0, now, now).save());
                            receiptRack.setChanged();
                            Treasury.reserve(colony, level, fee(research), fee(research), null, want.id().toString(),
                                  MutableComponent.create(research.getName()).getString(), reserve);
                            funded = want;
                        }
                        final boolean planningSupply = economy != null && AutopilotConfig.productionPlanning(colony);
                        final boolean inFlight = planningSupply && site != null && site.inFlight();
                        if (inFlight || supplyChoice == null || planningSupply && supplyChoice.rank() == 0 && supplyProbes < 6)
                        {
                            final var options = ResearchSupplyRequests.requestOptions(demand.cost());
                            final var supply = planningSupply && !inFlight
                              ? economy.prepareResearch(colony, options, demand.missing())
                              : new ColonyEconomy.ResearchSupply(ResearchSupplyRequests.RequestPlan.unrestricted(options, demand.missing()), null, false);
                            supplyProbes++;
                            final int rank = supplyRank(inFlight, supply.actionable());


                            if (want.priority().planned() && rank > 0 && approaching == null)
                            {
                                approaching = protectApproachingStudy(colony, university, research);
                            }
                            if (supplyChoice == null || want.priority().ordinal() < supplyChoice.wanted().priority().ordinal()
                              || want.priority() == supplyChoice.wanted().priority() && rank > supplyChoice.rank()
                              || supplyChoice.rank() == 0 && rank > 0)
                            {
                                supplyChoice = new SupplyChoice(university, research, demand, supply, rank, want);
                                // The ordinary workshop planner scores the unlocking anvil as
                                // impossible. Try its paid workbench before spending this fee on
                                // a lower priority study. Keep an existing native route first.
                                if (funded == want) { break; }
                                if (!picked && want.priority().planned() && !providerStudy && !supply.deferred()
                                      && options.size() == 1 && options.getFirst().is(net.minecraft.world.item.Items.ANVIL)
                                      && research.getEffects().stream().anyMatch(effect -> effect.getId().equals(
                                            colony.getResearchManager().getResearchEffectIdFrom(ModBlocks.blockHutBlacksmith)))
                                      && !DashboardSiteSettings.protectedBuilding(colony, university.getID())
                                      && (rank > 0 || economy != null && economy.availableRecruitmentStock(colony)
                                            .getOrDefault(ColonyEconomy.key(new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.IRON_INGOT)), 0) >= 31)) {
                                    break;
                                }
                            }
                        }
                    }
                    continue;
                }
            }
            final Start start = useSupplies
              ? beginSuppliedResearch(colony, level, university, localTree, research, want, !picked, allowDirectTransfer)
              : beginResearch(colony, level, university, localTree, research, want, waitingForFunds == 0, !picked);
            if (start == Start.STARTED)
            {
                refusedStudy = null;
                StrategicGovernor.dispatched(colony, action, MutableComponent.create(research.getName()).getString(), level.getGameTime(), action.key());
                planning.invalidate(key);
                supplyWaiting.put(key, want.priority().label + " · " + MutableComponent.create(research.getName()).getString()
                  + " · " + want.reason() + " · paid native research started");
                picked = true;
                break;
            }
            if (start == Start.REFUSED && refusedStudy == null)
            {
                refusedStudy = want.id() + " · University start declined; rechecking supplies, native rules and addon restrictions next review";
            }
            if (start == Start.WAITS_FOR_FUNDS || start == Start.SAVING)
            {
                picked |= start == Start.SAVING;
                waitingForFunds++;
                fundsPriority = want.priority().ordinal();
            }
        }
        if (supplyChoice != null)
        {
            final var choice = supplyChoice;
            // A research item can require the very profession it unlocks.
            // Supply only the selected, eligible, unpaid native study. The
            // University must still receive and spend the actual result.
            String bench = null;
            if (!picked && choice.rank() == 0 && !choice.supply().deferred() && choice.demand().missing() == 1
                  && choice.supply().request().limit() == 1 && choice.supply().request().options().size() == 1
                  && choice.supply().request().options().getFirst().is(net.minecraft.world.item.Items.ANVIL)
                  && choice.research().getEffects().stream().anyMatch(effect -> effect.getId().equals(
                     colony.getResearchManager().getResearchEffectIdFrom(ModBlocks.blockHutBlacksmith)))
                  && ProviderResearch.owner(colony, choice.wanted().branch(), choice.wanted().id()) == null
                  && !DashboardSiteSettings.protectedBuilding(colony, choice.university().getID())) {
                // An empty university order would reserve the very anvil its
                // builder still needs to make. Do not create that circular claim.
                ResearchSupplyRequests.deferUnstarted(choice.university(), choice.research());
                bench = HutRecipeProcurement.prepareResearchAnvil(colony, level);
                if (bench != null) {
                    workbenchReviews.add(level.getServer(), colony);
                } else {
                    bench = "waiting for a staffed Builder's workbench to prepare the anvil";
                }
                ColonyAutopilot.LOGGER.debug("Anvil study bench={}", bench);
            }
            final String delivery = bench != null ? bench : choice.supply().deferred() ? "existing native requests retained" : ResearchSupplyRequests.update(
              colony, choice.university(), choice.research(), choice.demand().cost(), choice.supply().request());
            final String name = MutableComponent.create(choice.research().getName()).getString();
            supplyWaiting.put(key, choice.wanted().priority().label + " · " + name + " · " + choice.wanted().reason()
              + " → " + choice.demand().shortage() + " · " + delivery
              + (choice.supply().detail() == null ? "" : " · " + choice.supply().detail()));
        }
        else if (nativeRequests)
        {
            ResearchSupplyRequests.clear(colony);
            if (!picked) { supplyWaiting.remove(key); }
        }
        if (supplyChoice == null && refusedStudy != null)
        {
            supplyWaiting.put(key, refusedStudy);
        }
        else if (supplyChoice == null && !picked && optionalHold != null)
        {
            supplyWaiting.put(key, optionalHold);
        }
        Treasury.setWaitingResearch(colony, waitingForFunds);
        if (!picked && (funded == null || supplyChoice == null || supplyChoice.wanted() != funded))
        {
            Treasury.clearReserve(colony, "nothing the university can start waits for money");
        }
    }

    static int supplyRank(final boolean inFlight, final boolean actionable)
    {
        return inFlight ? 2 : actionable ? 1 : 0;
    }

    static boolean hasStandingChoice(final IColony colony, final ResourceLocation id)
    {
        return AutopilotConfig.get(colony, AutopilotConfig.RESEARCH_FULL_TREE) && chosenResearchIds().contains(id);
    }

    private static boolean permitsAutomatedChoice(final IColony colony, final IGlobalResearch research)
    {
        final ResourceLocation parentId = research.getParent();
        final IGlobalResearch parent = parentId == null ? null : IGlobalResearchTree.getInstance().getResearch(research.getBranch(), parentId);
        return !(research.getDepth() >= ResearchConstants.MAX_DEPTH || parent != null && parent.hasOnlyChild())
          || hasStandingChoice(colony, research.getId());
    }

    static List<BuildingUniversity> researchUniversities(final IColony colony)
    {
        return colony.getServerBuildingManager().getBuildings().values().stream()
          .filter(building -> building instanceof BuildingUniversity && building.getBuildingLevel() > 0 && !UpgradeDirector.tornDown(building))
          .map(BuildingUniversity.class::cast)
          .sorted(Comparator.comparingInt(ResearchDirector::universityResearchDepth).reversed()
            .thenComparing(Comparator.comparingInt(BuildingUniversity::getBuildingLevel).reversed())
            .thenComparing(Comparator.comparingInt(ResearchDirector::researcherCount).reversed()).thenComparing(IBuilding::getID))
          .toList();
    }

    static BuildingUniversity researchUniversity(final List<BuildingUniversity> universities, final IGlobalResearch research,
      final ILocalResearchTree local)
    {
        return universities.stream().filter(university -> canSelectResearch(university, research, local))
          .max(Comparator.comparingInt(university -> Math.min(university.getBuildingLevel(), researcherCount(university))))
          .orElse(null);
    }

    static ResearchSite suppliedUniversity(final IColony colony, final List<BuildingUniversity> universities,
      final IGlobalResearch research, final ILocalResearchTree local, final int inProgress)
    {
        ResearchSite best = null;
        int bestRank = -1;
        for (final BuildingUniversity university : universities)
        {
            if (!hasResearchSlot(university.getBuildingLevel(), researcherCount(university), inProgress)
                  || !canSelectResearch(university, research, local))
            {
                continue;
            }
            final var demand = ResearchSupplies.readiness(colony, university, research, false);
            if (demand.shortage() == null)
            {
                return new ResearchSite(university, demand, false);
            }
            final boolean delivering = ResearchSupplyRequests.alreadyDelivering(colony, university, research);
            final int capacity = demand.cost() == null ? 0 : ResearchSupplyRequests.receivingSpace(colony, university, demand.cost(), demand.missing());
            final int rank = universitySupplyRank(delivering, capacity);
            if (rank > bestRank)
            {
                best = new ResearchSite(university, demand, delivering);
                bestRank = rank;
            }
        }
        return best;
    }

    static int universitySupplyRank(final boolean inFlight, final int receivingSpace)
    {
        return inFlight ? Integer.MAX_VALUE : receivingSpace;
    }

    static boolean canSelectResearch(final IBuilding university, final IGlobalResearch research, final ILocalResearchTree local)
    {
        final ResourceLocation parentId = research.getParent();
        if (parentId != null)
        {
            final ILocalResearch parent = local.getResearch(research.getBranch(), parentId);
            if (parent == null || parent.getState() != ResearchState.FINISHED)
            {
                return false;
            }
        }
        // The research window also disables projects above the University's level after a branch capstone.
        return (research.getDepth() <= university.getBuildingLevel() || !local.branchFinishedHighestLevel(research.getBranch()))
          && research.canResearch(university, local);
    }

    static boolean hasResearchSlot(final int universityLevel, final int workers, final int inProgress)
    {
        return inProgress < Math.min(universityLevel, workers);
    }

    com.backwards.colonyautopilot.api.AddonApi.Result addonResearch(final IColony colony,
      final com.backwards.colonyautopilot.api.AddonApi.Research wanted, final AddonOrders.Key owner, final boolean dispatch)
    {
        final String guard = ProviderResearch.admissionHold(colony, owner == null ? null : owner.owner(), wanted.branch(), wanted.study());
        if (guard != null)
        {
            return new com.backwards.colonyautopilot.api.AddonApi.Result(com.backwards.colonyautopilot.api.AddonApi.State.BLOCKED, guard);
        }
        final var state = colony.getResearchManager().getResearchTree();
        final var existing = state.getResearch(wanted.branch(), wanted.study());
        if (existing != null)
        {
            return new com.backwards.colonyautopilot.api.AddonApi.Result(existing.getState() == ResearchState.FINISHED
              ? com.backwards.colonyautopilot.api.AddonApi.State.COMPLETED : com.backwards.colonyautopilot.api.AddonApi.State.STARTED,
              "Study already registered in the native University");
        }
        final var study = IGlobalResearchTree.getInstance().getResearch(wanted.branch(), wanted.study());
        final boolean providerStudy = ProviderResearch.owner(colony, wanted.branch(), wanted.study()) != null;
        final String definition = providerStudy ? ProviderResearch.definitionHold(study) : null;
        if (definition != null)
        {
            return new com.backwards.colonyautopilot.api.AddonApi.Result(com.backwards.colonyautopilot.api.AddonApi.State.BLOCKED, definition);
        }
        if (!AutopilotConfig.live(colony, AutopilotConfig.AUTO_RESEARCH) || !(colony.getWorld() instanceof ServerLevel level)
              || !level.isLoaded(colony.getCenter()) || study == null || (!providerStudy && !permitsAutomatedChoice(colony, study))
              || !requirementsFulfilled(colony, study))
        {
            return new com.backwards.colonyautopilot.api.AddonApi.Result(com.backwards.colonyautopilot.api.AddonApi.State.BLOCKED,
              "Study is disabled, unavailable or gated by a MineColonies prerequisite");
        }
        final var parentId = study.getParent();
        if (providerStudy && parentId != null && !state.hasCompletedResearch(parentId))
        {
            return new com.backwards.colonyautopilot.api.AddonApi.Result(com.backwards.colonyautopilot.api.AddonApi.State.BLOCKED,
              "Complete the native prerequisite " + parentId);
        }
        final var site = suppliedUniversity(colony, researchUniversities(colony), study, state, state.getResearchInProgress().size());
        if (site == null)
        {
            return new com.backwards.colonyautopilot.api.AddonApi.Result(com.backwards.colonyautopilot.api.AddonApi.State.BLOCKED,
              "A staffed, eligible University needs an open research slot");
        }
        final var university = site.university();
        if (site.readiness().shortage() != null)
        {
            final var demand = site.readiness();
            if (owner == null || demand.cost() == null || economy == null || !AutopilotConfig.productionPlanning(colony)
                  || !AutopilotConfig.researchSupplyRequests(colony))
            {
                return new com.backwards.colonyautopilot.api.AddonApi.Result(com.backwards.colonyautopilot.api.AddonApi.State.BLOCKED,
                  demand.shortage());
            }
            if (!dispatch)
            {
                return new com.backwards.colonyautopilot.api.AddonApi.Result(com.backwards.colonyautopilot.api.AddonApi.State.ACCEPTED,
                  "Ready to plan native supply · " + demand.shortage());
            }
            final var supply = economy.prepareResearch(colony, ResearchSupplyRequests.requestOptions(demand.cost()), demand.missing());
            final String delivery = supply.deferred() ? "existing deliveries retained"
              : ResearchSupplyRequests.addonUpdate(colony, university, demand.cost(), supply.request(), owner);
            return new com.backwards.colonyautopilot.api.AddonApi.Result(com.backwards.colonyautopilot.api.AddonApi.State.BLOCKED,
              demand.shortage() + " · " + delivery + (supply.detail() == null ? "" : " · " + supply.detail()));
        }
        if (!dispatch)
        {
            final String funding = providerStudy ? planningShortage(colony, study, (String) null) : null;
            return new com.backwards.colonyautopilot.api.AddonApi.Result(funding == null ? com.backwards.colonyautopilot.api.AddonApi.State.ACCEPTED
              : com.backwards.colonyautopilot.api.AddonApi.State.BLOCKED, funding == null ? "Ready for native research" : funding);
        }
        final var next = new WantedResearch(wanted.branch(), wanted.study(), study.getDepth(), null, -2);
        final var start = beginSuppliedResearch(colony, level, university, state, study, next, false, false);
        if (start == Start.STARTED)
        {
            if (owner != null) { ResearchSupplyRequests.cancelAddon(colony, owner); }
            planning.invalidate(ColonyAutopilot.colonyKey(colony));
            return new com.backwards.colonyautopilot.api.AddonApi.Result(com.backwards.colonyautopilot.api.AddonApi.State.STARTED, "Native research began with real materials");
        }
        return new com.backwards.colonyautopilot.api.AddonApi.Result(com.backwards.colonyautopilot.api.AddonApi.State.BLOCKED, "Native research or treasury checks refused the study");
    }

    private static boolean requirementsFulfilled(final IColony colony, final IGlobalResearch research)
    {
        return research.getResearchRequirements().stream().allMatch(requirement -> requirement.isFulfilled(colony));
    }

    static int universityResearchDepth(final BuildingUniversity university)
    {
        return university.getBuildingLevel() >= university.getMaxBuildingLevel() ? Integer.MAX_VALUE : university.getBuildingLevel();
    }

    private static WorkerBuildingModule researcherModule(final BuildingUniversity university)
    {
        return university == null ? null : university.getModuleMatching(WorkerBuildingModule.class, module -> module.getJobEntry() == ModJobs.researcher.get());
    }

    static int researcherCount(final BuildingUniversity university)
    {
        final WorkerBuildingModule researchers = researcherModule(university);
        return researchers == null ? 0 : researchers.getAssignedCitizen().size();
    }

    static String planningShortage(final IColony colony, final BuildingUniversity university, final IGlobalResearch research)
    {
        if (!AutopilotConfig.requiresResearchItems(colony))
        {
            return null;
        }
        final boolean directTransfer = !AutopilotConfig.researchSupplyRequests(colony);
        return planningShortage(colony, research, ResearchSupplies.readiness(colony, university, research, directTransfer).shortage());
    }

    static String planningShortage(final IColony colony, final IGlobalResearch research, final String shortage)
    {
        if (shortage != null)
        {
            return shortage;
        }
        final long available = Treasury.spendable(colony) + Treasury.reservedCredits(colony);
        if (AutopilotConfig.progressionMode(colony) && available < fee(research))
        {
            return (fee(research) / AutopilotConfig.ECONOMY_ITEMS_PER_BUCK.get()) + " ColonyBucks for the research fee";
        }
        return null;
    }

    String supplyStatus(final IColony colony)
    {
        return supplyWaiting.get(ColonyAutopilot.colonyKey(colony));
    }

    private List<WantedResearch> prioritizedResearch(final IColony colony)
    {
        final List<ResearchPlanning.Focus> focusList = planning == null ? List.of()
          : StrategicGovernor.orderFocus(colony, planning.current(colony));
        return prioritizedResearch(colony, focusList);
    }

    private List<WantedResearch> prioritizedResearch(final IColony colony, final List<ResearchPlanning.Focus> focusList)
    {
        final List<WantedResearch> background = usefulBackground(colony);
        if (focusList.isEmpty())
        {
            return background;
        }
        final List<WantedResearch> priority = new ArrayList<>();
        final Map<ResourceLocation, WantedResearch> previouslyWanted = new HashMap<>();
        background.forEach(research -> previouslyWanted.put(research.id(), research));
        for (final ResearchPlanning.Focus focus : focusList)
        {
            if (focus.decision().action() instanceof ResearchPlanning.Study study)
            {
                final var key = study.research();
                final IGlobalResearch research = IGlobalResearchTree.getInstance().getResearch(key.branch(), key.id());
                if (research != null)
                {
                    final WantedResearch existing = previouslyWanted.get(key.id());
                    final Block hut = existing == null ? null : existing.unlocks();
                    final var urgency = ResearchPolicy.priority(focus);
                    priority.add(new WantedResearch(key.branch(), key.id(), research.getDepth(), hut,
                      urgency == ResearchPolicy.Priority.ESSENTIAL ? -2 : -1, urgency, focus.goal()));
                }
            }
        }
        priority.sort(Comparator.comparing(WantedResearch::priority));
        return priority.isEmpty() ? background : ResearchPlanning.prefer(priority, background, WantedResearch::id);
    }

    /** Read-only future work. Native state, configured choices and provider ownership remain authoritative. */
    List<DevelopmentAgenda.Goal> developmentStudies(final IColony colony)
    {
        return usefulBackground(colony, true).stream().filter(wanted -> {
            final var entry = colony.getResearchManager().getResearchTree().getResearch(wanted.branch(), wanted.id());
            return entry == null || entry.getState() != ResearchState.FINISHED;
        }).map(wanted -> {
            final var definition = IGlobalResearchTree.getInstance().getResearch(wanted.branch(), wanted.id());
            final String name = MutableComponent.create(definition.getName()).getString();
            return new DevelopmentAgenda.Goal(ResourceLocation.fromNamespaceAndPath("colonyautopilot",
              "development/research/" + wanted.id().getNamespace() + "/" + wanted.id().getPath()),
              "Develop " + name, wanted.reason(), new ResearchPlanning.Research(wanted.branch(), wanted.id()), wanted.priority());
        }).toList();
    }

    private List<WantedResearch> usefulBackground(final IColony colony)
    {
        return usefulBackground(colony, false);
    }

    private List<WantedResearch> usefulBackground(final IColony colony, final boolean observeRunning)
    {
        final var tree = IGlobalResearchTree.getInstance();
        final var local = colony.getResearchManager().getResearchTree();
        final Map<ResourceLocation, WantedResearch> candidates = new java.util.LinkedHashMap<>();
        planFor(colony).forEach(wanted -> candidates.put(wanted.id(), wanted));
        // Native cross-branch requirements are prerequisites too, even if they have no direct effect.
        final var pending = new ArrayDeque<>(candidates.values());
        final List<ResearchPolicy.Value<ResourceLocation>> values = new ArrayList<>();
        final Set<ResourceLocation> seen = new HashSet<>();
        while (!pending.isEmpty() && seen.size() < 2048)
        {
            final var wanted = pending.removeFirst();
            if (!seen.add(wanted.id())) { continue; }
            final var research = tree.getResearch(wanted.branch(), wanted.id());
            if (research == null || ProviderResearch.owner(colony, wanted.branch(), wanted.id()) != null) { continue; }
            final List<ResourceLocation> prerequisites = new ArrayList<>();
            if (research.getParent() != null) { prerequisites.add(research.getParent()); }
            research.getResearchRequirements().stream().filter(ResearchResearchRequirement.class::isInstance)
              .map(ResearchResearchRequirement.class::cast).map(ResearchResearchRequirement::getResearchId).forEach(prerequisites::add);
            for (final var id : prerequisites)
            {
                final var required = tree.getResearch(id);
                if (required == null || candidates.containsKey(id) || ProviderResearch.owner(colony, required.getBranch(), id) != null) { continue; }
                final var entry = new WantedResearch(required.getBranch(), id, required.getDepth(), null, wanted.tier());
                candidates.put(id, entry);
                pending.addLast(entry);
            }
            final boolean permitted = permitsAutomatedChoice(colony, research)
              && !(AutopilotConfig.live(colony, AutopilotConfig.NO_GRAVES) && gravebound(research));
            values.add(new ResearchPolicy.Value<>(research.getId(), List.copyOf(prerequisites),
              (local.getResearch(research.getBranch(), research.getId()) == null
                || observeRunning && local.getResearch(research.getBranch(), research.getId()).getState() != ResearchState.FINISHED)
                  && usefulEffect(colony, research), permitted));
        }
        final Set<ResourceLocation> useful = ResearchPolicy.usefulClosure(values);
        final Set<Block> staffed = new HashSet<>();
        colony.getServerBuildingManager().getBuildings().values().stream().limit(512)
          .filter(building -> building.getBuildingLevel() > 0 && !building.getAllAssignedCitizen().isEmpty())
          .map(building -> building.getBuildingType().getBuildingBlock()).forEach(staffed::add);
        return candidates.values().stream().filter(wanted -> useful.contains(wanted.id()))
          .map(wanted -> {
              final var research = tree.getResearch(wanted.branch(), wanted.id());
              final boolean working = research != null && improvesWorkingService(colony, research, staffed);
              return new WantedResearch(wanted.branch(), wanted.id(), wanted.depth(), wanted.unlocks(), wanted.tier(),
                working ? ResearchPolicy.Priority.IMPROVEMENT : ResearchPolicy.Priority.BACKGROUND,
                working ? "improves an operating colony service" : "useful effect or prerequisite of a useful configured study");
          }).sorted(Comparator.comparing(WantedResearch::priority).thenComparingInt(WantedResearch::tier)
            .thenComparingInt(WantedResearch::depth).thenComparing(WantedResearch::branch).thenComparing(WantedResearch::id)).toList();
    }

    static boolean usefulEffect(final IColony colony, final IGlobalResearch research)
    {
        final boolean unlimited = AutopilotConfig.live(colony, AutopilotConfig.UNLIMITED_RECIPES);
        return research.getEffects().stream().anyMatch(effect ->
          !(unlimited && ResearchConstants.RECIPES.equals(effect.getId()))
            && (ResearchConstants.CITIZEN_CAP.equals(effect.getId())
              ? ResearchPolicy.raisesPopulationCapacity(colony.getResearchManager().getResearchEffects().getEffectStrength(effect.getId()),
                  effect.getEffect(), com.minecolonies.core.MineColonies.getConfig().getServer().maxCitizenPerColony.get())
              : effect.getClass() != GlobalResearchEffect.class || Math.abs(effect.getEffect())
                  > Math.abs(colony.getResearchManager().getResearchEffects().getEffectStrength(effect.getId()))));
    }

    private static boolean improvesWorkingService(final IColony colony, final IGlobalResearch research, final Set<Block> staffed)
    {
        if (staffed.isEmpty()) { return false; }
        for (final var effect : research.getEffects())
        {
            final var id = effect.getId();
            if (ResearchConstants.WALKING.equals(id) || ResearchConstants.TOOL_DURABILITY.equals(id)
              || ResearchConstants.CITIZEN_INV_SLOTS.equals(id) || ResearchConstants.WORKING_IN_RAIN.equals(id)) { return true; }
            if (ResearchConstants.BLOCK_PLACE_SPEED.equals(id) && staffed.contains(ModBlocks.blockHutBuilder)) { return true; }
            if ((ResearchConstants.BLOCK_BREAK_SPEED.equals(id) || ResearchConstants.MORE_ORES.equals(id))
              && (staffed.contains(ModBlocks.blockHutMiner) || staffed.contains(ModBlocks.blockHutBuilder))) { return true; }
            if (ResearchConstants.FARMING.equals(id) && staffed.contains(ModBlocks.blockHutFarmer)) { return true; }
            if (combatEffects().contains(id) && staffed.stream().anyMatch(StrategicGovernor::defenseHut)) { return true; }
            if (ResearchConstants.CITIZEN_CAP.equals(id) && colony.getCitizenManager().getCurrentCitizenCount()
              >= colony.getCitizenManager().maxCitizensFromResearch() - 2) { return true; }
        }
        return false;
    }

    private String downtimeHold(final IColony colony)
    {
        return DevelopmentAgenda.downtimeHold(colony, economy, planning == null ? List.of() : planning.current(colony));
    }

    private String optionalStudyHold(final IColony colony, final BuildingUniversity university, final IGlobalResearch research,
      final ProtectedStudy approaching, final int freeSlots, final String downtime)
    {
        if (downtime != null) { return downtime; }
        if (approaching != null && approaching.slotProtected() && freeSlots <= 1)
        {
            return "keep the last research slot for " + MutableComponent.create(approaching.research().getName()).getString()
              + " while its verified supplies arrive";
        }
        if (economy == null) { return null; }
        final var observed = economy.researchObservedStock(colony);
        final var localStock = ResearchSupplies.localStock(colony, university);
        final String reserve = observed == null ? "await a complete stock observation"
          : ResearchSupplies.reserveShortage(research.getCostList(), localStock, observed, economy.researchReserveTargets(colony),
            economy.researchPolicyReserveTargets(colony));
        if (reserve != null) { return reserve; }
        return approaching != null && approaching.university() == university
          && !ResearchSupplies.canSpendAfterProtection(approaching.research().getCostList(), research.getCostList(),
            ResearchSupplies.withStock(localStock, economy.availableRecruitmentStock(colony)))
              ? "preserve the committed inputs for " + MutableComponent.create(approaching.research().getName()).getString() : null;
    }

    private ProtectedStudy protectApproachingStudy(final IColony colony, final BuildingUniversity university,
      final IGlobalResearch research)
    {
        if (economy == null || !(colony.getWorld() instanceof ServerLevel level)
          || !(level.getBlockEntity(university.getID()) instanceof TileEntityRack rack)) { return null; }
        final var local = ResearchSupplies.localStock(colony, university);
        final var potential = ResearchSupplies.withStock(local, economy.availableRecruitmentStock(colony));
        potential.addAll(ResearchSupplyRequests.incoming(colony, university, research));
        if (ResearchSupplies.missingUnits(research.getCostList(), potential) != 0) { return null; }
        final long cost = research.getCostList().stream().mapToLong(SizedIngredient::count).sum();
        final int supplied = (int) Math.min(Integer.MAX_VALUE, cost - ResearchSupplies.missingUnits(research.getCostList(), local));
        final var memory = rack.getPersistentData();
        final String key = "colonyautopilot:research_slot_wait";
        final var previous = ResearchPolicy.SlotWait.load(memory.getCompound(key));
        final var observed = previous.observe(research.getBranch() + "/" + research.getId(), supplied, level.getGameTime());
        if (!observed.equals(previous)) { memory.put(key, observed.save()); rack.setChanged(); }
        return new ProtectedStudy(university, research, observed.protect(level.getGameTime()));
    }

    record ForecastCost(String name, List<net.neoforged.neoforge.common.crafting.SizedIngredient> ingredients) {}

    List<ForecastCost> forecastCosts(final IColony colony, final int limit)
    {
        if (limit <= 0 || !AutopilotConfig.get(colony, AutopilotConfig.AUTO_RESEARCH)
              || !AutopilotConfig.requiresResearchItems(colony))
        {
            return List.of();
        }
        final var local = colony.getResearchManager().getResearchTree();
        final var tree = IGlobalResearchTree.getInstance();
        final List<ForecastCost> costs = new ArrayList<>();
        final String downtime = downtimeHold(colony);
        int inspected = 0;
        for (final var next : prioritizedResearch(colony))
        {
            if (costs.size() >= limit || ++inspected > 48)
            {
                break;
            }
            if (local.getResearch(next.branch(), next.id()) != null)
            {
                continue;
            }
            if (!next.priority().planned() && downtime != null) { continue; }
            final var research = tree.getResearch(next.branch(), next.id());
            if (research == null || !permitsAutomatedChoice(colony, research) || !requirementsFulfilled(colony, research)
                  || ProviderResearch.owner(colony, next.branch(), next.id()) != null
                  || research.getCostList().isEmpty())
            {
                continue;
            }
            final ResourceLocation parent = research.getParent();
            if (parent != null && !local.hasCompletedResearch(parent))
            {
                continue;
            }
            costs.add(new ForecastCost(MutableComponent.create(research.getName()).getString(), List.copyOf(research.getCostList())));
        }
        return List.copyOf(costs);
    }

    static List<ResearchPlanning.Research> populationResearch(final IColony colony)
    {
        final var effects = IGlobalResearchTree.getInstance().getResearchForEffect(ResearchConstants.CITIZEN_CAP);
        if (effects == null)
        {
            return List.of();
        }
        final double strength = colony.getResearchManager().getResearchEffects().getEffectStrength(ResearchConstants.CITIZEN_CAP);
        return effects.stream().filter(research -> ProviderResearch.owner(colony, research.getBranch(), research.getId()) == null)
          .filter(research -> research.getEffects().stream().anyMatch(effect ->
          effect.getId().equals(ResearchConstants.CITIZEN_CAP) && effect.getEffect() > strength))
          .sorted(Comparator.comparingInt(IGlobalResearch::getDepth).thenComparing(IGlobalResearch::getId))
          .map(research -> new ResearchPlanning.Research(research.getBranch(), research.getId())).toList();
    }

    private static long fee(final IGlobalResearch research)
    {
        return (long) AutopilotConfig.ECONOMY_RESEARCH_FEE_PER_TIER.get() * research.getDepth() * AutopilotConfig.ECONOMY_ITEMS_PER_BUCK.get();
    }

    private Start beginSuppliedResearch(final IColony colony, final ServerLevel level, final BuildingUniversity university,
      final ILocalResearchTree localTree, final IGlobalResearch research, final WantedResearch wanted, final boolean pick,
      final boolean directTransfer)
    {
        final String name = MutableComponent.create(research.getName()).getString();
        final long price = fee(research);
        final ColonyGrounds.Reserve previous = pick && AutopilotConfig.progressionMode(colony) ? Treasury.releaseReserve(colony, level) : null;
        if (!Treasury.canAfford(colony, level, price))
        {
            if (directTransfer && ResearchSupplies.shortage(colony, university, research) != null)
            {
                return Start.REFUSED;
            }
            if (pick)
            {
                Treasury.reserve(colony, level, price, price, null, wanted.id().toString(), name, previous);
                return Start.SAVING;
            }
            return Start.WAITS_FOR_FUNDS;
        }

        final FakePlayer actor = FakePlayerFactory.get(level,
          new GameProfile(colony.getPermissions().getOwner(), colony.getPermissions().getOwnerName()));
        if (actor.isCreative())
        {
            return Start.REFUSED;
        }
        actor.getInventory().clearContent();
        if (directTransfer && ResearchSupplies.prepare(colony, university, research) != null
              || !tryBeginResearch(actor, colony, university, localTree, research))
        {
            return Start.REFUSED;
        }
        Treasury.charge(colony, level, price, Treasury.Line.RESEARCH);
        ColonyAutopilot.LOGGER.info("[{}] the University began researching '{}' using its supplies", colony.getName(), name);
        if (wanted.unlocks() != null)
        {
            Milestones.say(colony, "colonyautopilot.milestone.research", name);
        }
        return Start.STARTED;
    }

    private static boolean tryBeginResearch(final FakePlayer actor, final IColony colony, final BuildingUniversity university,
      final ILocalResearchTree local, final IGlobalResearch research)
    {
        if (actor.isCreative() || local.getResearch(research.getBranch(), research.getId()) != null
              || !canSelectResearch(university, research, local)
              || !hasResearchSlot(university.getBuildingLevel(), researcherCount(university), local.getResearchInProgress().size())
              || !requirementsFulfilled(colony, research) || !research.hasEnoughResources(actor, university.getPosition()))
        {
            return false;
        }
        ProviderResearch.begin(local, actor, colony, university, research);
        return local.getResearch(research.getBranch(), research.getId()) != null;
    }

    Map<Block, Integer> researchBlockedLevels(final IColony colony)
    {
        if (!AutopilotConfig.live(colony, AutopilotConfig.AUTO_RESEARCH))
        {
            return Map.of();
        }
        int universityLevel = 0;
        for (final IBuilding building : colony.getServerBuildingManager().getBuildings().values())
        {
            if (building instanceof BuildingUniversity && building.getBuildingLevel() > universityLevel)
            {
                universityLevel = building.getBuildingLevel();
            }
        }
        if (universityLevel <= 0)
        {
            return Map.of();
        }
        final List<WantedResearch> wanted = usefulBackground(colony);
        final ILocalResearchTree localTree = colony.getResearchManager().getResearchTree();
        final Map<Block, Integer> blocked = new HashMap<>();
        int deepestWanted = 0;
        for (final WantedResearch want : wanted)
        {
            if (localTree.getResearch(want.branch(), want.id()) != null)
            {
                continue;
            }
            deepestWanted = Math.max(deepestWanted, want.depth());
            final IGlobalResearch research = IGlobalResearchTree.getInstance().getResearch(want.branch(), want.id());
            if (research == null)
            {
                continue;
            }
            for (final IResearchRequirement requirement : research.getResearchRequirements())
            {
                if (requirement instanceof BuildingResearchRequirement building && !requirement.isFulfilled(colony))
                {
                    final BuildingEntry entry = IBuildingRegistry.getInstance().get(building.getBuilding());
                    if (entry != null)
                    {
                        blocked.merge(entry.getBuildingBlock(), building.getBuildingLevel(), Integer::max);
                    }
                }
            }
        }

        if (deepestWanted > universityLevel)
        {
            blocked.merge(ModBlocks.blockHutUniversity, deepestWanted, Integer::max);
        }
        return blocked;
    }

    private Start beginResearch(
      final IColony colony,
      final ServerLevel level,
      final BuildingUniversity university,
      final ILocalResearchTree localTree,
      final IGlobalResearch research,
      final WantedResearch want,
      final boolean logWait,
      final boolean pick)
    {
        final FakePlayer actor = FakePlayerFactory.get(level,
          new GameProfile(colony.getPermissions().getOwner(), colony.getPermissions().getOwnerName()));
        if (actor.isCreative())
        {
            return Start.REFUSED;
        }
        actor.getInventory().clearContent();
        final boolean progression = AutopilotConfig.progressionMode(colony);
        long conjured = 0;
        long conjuredCredits = 0;
        long familyCredits = 0;
        ItemStack familyGood = ItemStack.EMPTY;
        for (final SizedIngredient cost : research.getCostList())
        {
            final ItemStack[] candidates = cost.getItems();
            if (cost.count() <= 0 || candidates == null || candidates.length == 0)
            {
                continue;
            }

            int inRacks = Math.min(cost.count(), InventoryUtils.hasBuildingEnoughElseCount(university,
              item -> IGlobalResearch.isUniversityResearchMatch(item, cost), cost.count()));

            if (pick && progression && inRacks < cost.count())
            {
                inRacks += stockFromWarehouse(colony, university, cost, cost.count() - inRacks, research);
            }
            final int missing = cost.count() - inRacks;
            if (missing <= 0)
            {
                continue;
            }

            ItemStack conjurable = ItemStack.EMPTY;
            for (final ItemStack candidate : candidates)
            {
                if (!Treasury.isCurrency(candidate) && !(progression && Treasury.neverConjured(candidate)))
                {
                    conjurable = candidate;
                    break;
                }
            }
            if (conjurable.isEmpty())
            {
                actor.getInventory().clearContent();
                if (neverConjuredLogged.add(Map.entry(ColonyAutopilot.colonyKey(colony), want.id())))
                {
                    ColonyAutopilot.LOGGER.info("[{}] research '{}' needs {}x {}, which the autopilot never conjures (ColonyBucks; in Progression Mode also spawners, vaults, trial keys, spawn eggs and Mystical Agriculture's seeds) — it waits for the university's racks to hold them",
                      colony.getName(), MutableComponent.create(research.getName()).getString(), missing, candidates[0].getHoverName().getString());
                }
                return Start.WAITS_FOR_FUNDS;
            }
            final ItemStack stack = conjurable.copy();
            stack.setCount(missing);

            conjuredCredits += Treasury.cost(stack);
            if (Exchange.familyValue(stack.getItem()) > 0)
            {
                familyCredits += Treasury.cost(stack);
                if (familyGood.isEmpty() || Treasury.cost(stack) > Treasury.cost(familyGood))
                {
                    familyGood = stack.copy();
                }
            }
            actor.getInventory().add(stack);
            conjured += missing;
        }

        final String researchName = MutableComponent.create(research.getName()).getString();

        if (!research.hasEnoughResources(actor, university.getPosition()))
        {
            actor.getInventory().clearContent();
            ColonyAutopilot.LOGGER.debug("[{}] could not begin research '{}'", colony.getName(), want.id());
            return Start.REFUSED;
        }
        final int itemsPerBuck = AutopilotConfig.ECONOMY_ITEMS_PER_BUCK.get();
        final long depthFee = (long) AutopilotConfig.ECONOMY_RESEARCH_FEE_PER_TIER.get() * research.getDepth() * itemsPerBuck;
        final long price = depthFee + conjuredCredits;

        final ColonyGrounds.Reserve saved = pick && progression ? Treasury.releaseReserve(colony, level) : null;
        if (!Treasury.canAfford(colony, level, price))
        {
            actor.getInventory().clearContent();
            if (logWait)
            {
                ColonyAutopilot.LOGGER.debug("[{}] research '{}' waits for {} bucks (fee for depth {} + {} cost items conjured) — the treasury cannot pay it yet",
                  colony.getName(), researchName, (price + itemsPerBuck - 1) / itemsPerBuck, research.getDepth(), conjured);
            }
            if (pick && progression)
            {
                Treasury.reserve(colony, level, price, price - familyCredits, familyGood.isEmpty() ? null : familyGood.getItem(), want.id().toString(),
                  researchName, saved);
                return Start.SAVING;
            }
            return Start.WAITS_FOR_FUNDS;
        }

        final boolean started = tryBeginResearch(actor, colony, university, localTree, research);
        actor.getInventory().clearContent();

        if (!started)
        {
            if (AutopilotConfig.progressionMode(colony) && vetoWarned.add(want.id()))
            {

                ColonyAutopilot.LOGGER.warn("[{}] research '{}' did not begin despite passing every check — retried next cadence; please report this",
                  colony.getName(), researchName);
            }
            else
            {

                ColonyAutopilot.LOGGER.debug("[{}] could not begin research '{}'", colony.getName(), want.id());
            }
            return Start.REFUSED;
        }

        Treasury.charge(colony, level, price, Treasury.Line.RESEARCH);
        if (saved != null)
        {
            ColonyAutopilot.LOGGER.debug("[{}] research '{}' is bought — the treasury saved for {} and saves for nothing now", colony.getName(), researchName,
              saved.id().equals(want.id().toString()) ? "it" : "research '" + saved.name() + "' before");
        }
        if (price > 0 && AutopilotConfig.progressionMode(colony))
        {

            ColonyAutopilot.LOGGER.info("[{}] the treasury paid {} bucks and {} items to begin research '{}' (fee for depth {} + {} cost items conjured)",
              colony.getName(), price / itemsPerBuck, price % itemsPerBuck, researchName, research.getDepth(), conjured);
        }
        if (want.unlocks() != null)
        {
            ColonyAutopilot.LOGGER.info("[{}] the university began researching '{}' — unlocks the {}",
              colony.getName(), researchName, want.unlocks().getName().getString());
        }
        else
        {
            ColonyAutopilot.LOGGER.info("[{}] the university began researching '{}' (prerequisite on the way to a new building)",
              colony.getName(), researchName);
        }
        if (want.unlocks() != null
              && !(AutopilotConfig.live(colony, AutopilotConfig.NO_GRAVES) && want.unlocks() == ModBlocks.blockHutGraveyard))
        {

            Milestones.say(colony, "colonyautopilot.milestone.research", researchName);
        }
        return Start.STARTED;
    }

    private static int stockFromWarehouse(final IColony colony, final BuildingUniversity university, final SizedIngredient cost, final int wanted,
      final IGlobalResearch research)
    {
        final IItemHandler racks = university.getItemHandlerCap();
        if (racks == null)
        {
            return 0;
        }
        int moved = 0;
        ItemStack sample = ItemStack.EMPTY;
        for (final IBuilding building : colony.getServerBuildingManager().getBuildings().values())
        {
            if (building.getBuildingType().getBuildingBlock() != ModBlocks.blockHutWareHouse || building.getBuildingLevel() <= 0 || building.getTileEntity() == null)
            {
                continue;
            }
            final IItemHandler stock = building.getItemHandlerCap();
            for (int slot = 0; stock != null && slot < stock.getSlots() && moved < wanted; slot++)
            {
                final ItemStack held = stock.getStackInSlot(slot);
                if (held.isEmpty() || Exchange.familyValue(held.getItem()) <= 0 || !IGlobalResearch.isUniversityResearchMatch(held, cost))
                {
                    continue;
                }
                final ItemStack taken = stock.extractItem(slot, Math.min(wanted - moved, held.getCount()), false);
                final ItemStack left = InventoryUtils.addItemStackToItemHandlerWithResult(racks, taken.copy());
                moved += taken.getCount() - left.getCount();
                if (sample.isEmpty())
                {
                    sample = taken.copy();
                }
                if (!left.isEmpty())
                {

                    InventoryUtils.addItemStackToItemHandler(stock, left);
                    break;
                }
            }
        }
        if (moved > 0)
        {
            ColonyAutopilot.LOGGER.info("[{}] the university took {}x {} from the warehouse for research '{}' — paid in kind, not charged",
              colony.getName(), moved, sample.getHoverName().getString(), MutableComponent.create(research.getName()).getString());
        }
        return moved;
    }

    private static Set<ResourceLocation> chosenResearchIds()
    {
        final Set<ResourceLocation> ids = new HashSet<>();
        for (final String list : new String[] {AutopilotConfig.RESEARCH_CAPSTONES.get(), AutopilotConfig.RESEARCH_FORKS.get()})
        {
            for (final String entry : list.split(","))
            {
                final String trimmed = entry.trim();
                if (!trimmed.isEmpty())
                {
                    final ResourceLocation id = ResourceLocation.tryParse(trimmed);
                    if (id != null)
                    {
                        ids.add(id);
                    }
                }
            }
        }
        return ids;
    }

    private static boolean gravebound(final IGlobalResearch research)
    {
        for (final IResearchRequirement requirement : research.getResearchRequirements())
        {
            if (requirement instanceof BuildingResearchRequirement building)
            {
                final BuildingEntry entry = IBuildingRegistry.getInstance().get(building.getBuilding());
                if (entry != null && entry.getBuildingBlock() == ModBlocks.blockHutGraveyard)
                {
                    return true;
                }
            }
        }
        return false;
    }

    private List<WantedResearch> computeWanted(final IColony colony)
    {
        final Set<ResourceLocation> hutEffects = new HashSet<>();
        final Map<ResourceLocation, Block> hutByEffect = new HashMap<>();
        for (final Block hut : ModBlocks.getHuts())
        {
            final ResourceLocation effectId = colony.getResearchManager().getResearchEffectIdFrom(hut);
            if (MinecoloniesAPIProxy.getInstance().getGlobalResearchTree().hasResearchEffect(effectId))
            {
                hutEffects.add(effectId);
                hutByEffect.put(effectId, hut);
            }
        }

        final boolean fullTree = AutopilotConfig.get(colony, AutopilotConfig.RESEARCH_FULL_TREE);
        final Set<ResourceLocation> chosenResearch = chosenResearchIds();
        final IGlobalResearchTree tree = IGlobalResearchTree.getInstance();

        for (final ResourceLocation chosen : chosenResearch)
        {
            if (!tree.hasResearch(chosen))
            {
                ColonyAutopilot.LOGGER.warn("research.forks/research.capstones entry '{}' matches no research — that either/or is left to the player", chosen);
            }
        }
        final Map<ResourceLocation, WantedResearch> found = new HashMap<>();
        for (final ResourceLocation branch : tree.getBranches())
        {
            final Deque<ResourceLocation> queue = new ArrayDeque<>(tree.getPrimaryResearch(branch));
            final Set<ResourceLocation> visited = new HashSet<>();
            while (!queue.isEmpty())
            {
                final ResourceLocation id = queue.poll();
                if (!visited.add(id))
                {
                    continue;
                }
                final IGlobalResearch research = tree.getResearch(branch, id);
                if (research == null)
                {
                    continue;
                }
                if (AutopilotConfig.live(colony, AutopilotConfig.NO_GRAVES) && gravebound(research))
                {
                    continue;
                }
                queue.addAll(research.getChildren());
                if (ProviderResearch.owner(colony, branch, id) != null) { continue; }

                Block unlocked = null;
                boolean raisesCap = false;
                boolean combat = false;
                boolean doctrine = false;
                for (final IResearchEffect effect : research.getEffects())
                {

                    if (GrowthDirector.HUSCARL_RESEARCH.equals(effect.getId()) || GrowthDirector.MARKSMAN_RESEARCH.equals(effect.getId()))
                    {
                        doctrine = true;
                    }
                    if (hutEffects.contains(effect.getId()))
                    {
                        unlocked = hutByEffect.get(effect.getId());
                        break;
                    }
                    if (ResearchConstants.CITIZEN_CAP.equals(effect.getId()))
                    {
                        raisesCap = true;
                    }
                    if (combatEffects().contains(effect.getId()))
                    {
                        combat = true;
                    }
                }

                final int tier;
                if (doctrine)
                {
                    tier = -1;
                }
                else if (unlocked != null)
                {
                    tier = 0;
                }
                else if (raisesCap)
                {

                    tier = 0;
                }
                else if (fullTree)
                {

                    final IGlobalResearch parent = research.getParent() == null ? null : tree.getResearch(branch, research.getParent());
                    if (!chosenResearch.contains(id)
                          && ((parent != null && parent.hasOnlyChild()) || research.getDepth() >= ResearchConstants.MAX_DEPTH))
                    {
                        continue;
                    }
                    tier = combat ? 1 : 2;
                }
                else
                {
                    continue;
                }

                want(found, branch, id, research.getDepth(), unlocked, tier);

                final Set<ResourceLocation> ancestors = new HashSet<>();
                ancestors.add(id);
                ResourceLocation parentId = research.getParent();
                while (parentId != null && ancestors.add(parentId))
                {
                    final IGlobalResearch parent = tree.getResearch(branch, parentId);
                    if (parent == null || ProviderResearch.owner(colony, branch, parentId) != null)
                    {
                        break;
                    }

                    final IGlobalResearch grandparent = parent.getParent() == null ? null : tree.getResearch(branch, parent.getParent());
                    if (tier >= 1 && !chosenResearch.contains(parentId)
                          && ((grandparent != null && grandparent.hasOnlyChild()) || parent.getDepth() >= ResearchConstants.MAX_DEPTH))
                    {
                        break;
                    }
                    want(found, branch, parentId, parent.getDepth(), null, tier);
                    parentId = parent.getParent();
                }
            }
        }

        final List<WantedResearch> result = new ArrayList<>(found.values());
        result.sort(Comparator.comparingInt(WantedResearch::tier).thenComparingInt(WantedResearch::depth)
          .thenComparing(WantedResearch::branch).thenComparing(WantedResearch::id));
        ColonyAutopilot.LOGGER.info("Research plan assembled: {} researches ({} unlock buildings, population chain and the open tree behind them)",
          result.size(), result.stream().filter(want -> want.unlocks() != null).count());
        return result;
    }

    private static void want(final Map<ResourceLocation, WantedResearch> found, final ResourceLocation branch,
      final ResourceLocation id, final int depth, final Block unlocks, final int tier)
    {
        final WantedResearch existing = found.get(id);
        if (existing == null || tier < existing.tier())
        {
            found.put(id, new WantedResearch(branch, id, depth,
              existing != null && existing.unlocks() != null ? existing.unlocks() : unlocks, tier));
        }
    }

    private static Set<ResourceLocation> combatEffects;

    private static Set<ResourceLocation> combatEffects()
    {
        if (combatEffects == null)
        {
            combatEffects = Set.of(
              ResearchConstants.WALKING, ResearchConstants.SOFT_SHOES, ResearchConstants.FLEEING_SPEED,
              ResearchConstants.MELEE_ARMOR, ResearchConstants.ARCHER_ARMOR, ResearchConstants.PLATE_ARMOR,
              ResearchConstants.ARMOR_DURABILITY, ResearchConstants.HEALTH_BOOST, ResearchConstants.BLOCK_ATTACKS,
              ResearchConstants.SHIELD_USAGE, ResearchConstants.KNIGHT_TAUNT, ResearchConstants.RETREAT,
              ResearchConstants.FLEEING_DAMAGE, ResearchConstants.FIRE_RES, ResearchConstants.REGENERATION,
              ResearchConstants.MELEE_DAMAGE, ResearchConstants.ARCHER_DAMAGE, ResearchConstants.ARROW_PIERCE,
              ResearchConstants.DOUBLE_ARROWS, ResearchConstants.ARCHER_USE_ARROWS, ResearchConstants.GUARD_CRIT,
              ResearchConstants.KNIGHT_WHIRLWIND, ResearchConstants.LOOTING);
        }
        return combatEffects;
    }
}
