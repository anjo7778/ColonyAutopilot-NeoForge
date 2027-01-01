// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import com.backwards.colonyautopilot.api.MilitaryApi;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.workorders.WorkOrderType;
import com.minecolonies.core.colony.buildings.modules.BuildingModules;
import com.minecolonies.core.colony.buildings.modules.CourierAssignmentModule;
import com.minecolonies.core.colony.buildings.modules.LivingBuildingModule;
import com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule;
import com.minecolonies.core.colony.workorders.WorkOrderBuilding;
import com.minecolonies.core.util.BuildingUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.function.Predicate;

/** Produces bounded service goals from current observations. The shared native planners perform all actions. */
final class AdaptiveDevelopment
{
    private static final int OBSERVATION_LIMIT = 512;
    private static final int READINESS_INSPECTIONS = 6;
    // This is observation state, not a reservation. Keep only block identities
    // in each value so the weak colony key cannot retain an unloaded colony.
    private static final Map<IColony, ReadinessWindow<BlockPos>> foodReviews = new WeakHashMap<>();
    private static final Map<IColony, ReadinessWindow<BlockPos>> courierReviews = new WeakHashMap<>();
    private static final Map<IColony, ReadinessWindow<BlockPos>> newCourierReviews = new WeakHashMap<>();
    static boolean staffedFoodSource(IBuilding building){
        var id=ColonyPlanning.id(building.getBuildingType().getBuildingBlock());
        return building.getBuildingLevel()>0 && !building.isDeconstructed() && !building.getAllAssignedCitizen().isEmpty()
            && "minecolonies".equals(id.getNamespace()) && id.getPath().startsWith("blockhut")
            && FOOD_SOURCES.contains(id.getPath().substring("blockhut".length()));
    }

    private static final Set<String> FOOD_SOURCES = Set.of("farmer", "fisherman", "plantation", "baker", "kitchen", "beekeeper",
      "cowboy", "shepherd", "swineherder", "chickenherder", "rabbithutch");

    /** Rotate failed observations while rechecking a previously useful source first. */
    static final class ReadinessWindow<T>
    {
        private int next;
        private T lastReady;

        boolean ready(final List<T> candidates, final Predicate<T> inspect)
        {
            if (candidates.isEmpty())
            {
                next = 0;
                lastReady = null;
                return false;
            }
            final T previous = lastReady;
            lastReady = null;
            int inspected = 0;
            if (previous != null && candidates.contains(previous))
            {
                inspected++;
                if (inspect.test(previous))
                {
                    lastReady = previous;
                    return true;
                }
            }
            final int start = Math.floorMod(next, candidates.size());
            for (int offset = 0; offset < candidates.size() && inspected < READINESS_INSPECTIONS; offset++)
            {
                final int index = (start + offset) % candidates.size();
                final T candidate = candidates.get(index);
                next = (index + 1) % candidates.size();
                if (candidate.equals(previous)) { continue; }
                inspected++;
                if (inspect.test(candidate))
                {
                    lastReady = candidate;
                    return true;
                }
            }
            return false;
        }
    }

    record Target(ResourceLocation hut, int count, int level, BlockPos site)
    {
        Target(final ResourceLocation hut, final int count, final int level) { this(hut, count, level, null); }
    }
    record Goal(String id, String result, String observation, int urgency, List<Target> choices)
    {
        Goal
        {
            choices = List.copyOf(choices);
        }
    }

    record Capacity(int registered, int staffed, int pending) {}
    record Housing(int unhoused, int freeBeds, Target upgrade, int residences, int pendingResidences, int vacantJobs) {}
    record Food(int hungry, int observed, int workplaces, String commissioning, int readyMeals)
    {
        Food(final int hungry, final int observed, final int workplaces) { this(hungry, observed, workplaces, null, 0);
        }
        Food(int hungry,int observed,int workplaces,String commissioning){this(hungry,observed,workplaces,commissioning,0); }
    }
    record Deliveries(int warehouses, Capacity couriers, int waitingMaterials, int queued, int overdue,
                      int busyCouriers, int assignedCouriers, int availableCouriers, boolean automatic) {}
    record Observation(int townHall, Capacity builders, int readyAdults, Housing housing, Food food, Deliveries deliveries,
                       boolean raidCoverageMissing, boolean medicalCareMissing) {}

    private AdaptiveDevelopment() {}

    static boolean enabled(final IColony colony)
    {
        return AutopilotConfig.get(colony, AutopilotConfig.NEEDS_DRIVEN_GROWTH);
    }

    /** Current native food prerequisites plus observed native output, shared by early housing and defense. */
    static boolean earlyFoodReady(final IColony colony, final ServerLevel level)
    {
        final var buildings = colony.getServerBuildingManager().getBuildings();
        if (colony.getWorld() != level || buildings.size() > OBSERVATION_LIMIT) { return false; }
        // Unsupported food jobs cannot consume the expensive commissioning
        // budget. A fixed prefix of blocked sources must not hide a productive
        // seventh source forever as the settlement expands.
        // Include the Restaurant here only: its stocked meal service is valid
        // readiness evidence, but an empty Restaurant must not replace the
        // existing producer checks that keep founding food collection enabled.
        final var candidates = buildings.values().stream().filter(FoodCommissioning::supported)
          .filter(hut -> hut.getBuildingLevel() > 0 && !hut.isDeconstructed()
            && !hut.getAllAssignedCitizen().isEmpty() && level.isLoaded(hut.getID()))
          .map(IBuilding::getID).sorted().toList();
        if (candidates.isEmpty())
        {
            foodReviews.remove(colony);
            return false;
        }
        return foodReviews.computeIfAbsent(colony, unused -> new ReadinessWindow<>()).ready(candidates,
          at -> foodReady(colony, level, buildings.get(at)));
    }

    private static boolean foodReady(final IColony colony, final ServerLevel level, final IBuilding hut)
    {
        if (hut == null || hut.getAllAssignedCitizen().stream().noneMatch(citizen -> citizen.getWorkBuilding() == hut
              && citizen.getSaturation() >= 6 && SpecialistReadiness.activeWorker(level, citizen))) { return false; }
        final var reading = FoodCommissioning.trackedWorkplace(level, hut);
        if (reading == null) { return false; }
        if (reading.state() == FoodCommissioning.State.ACTIVE) { return true; }
        // The pinned Farmer records crop harvests on the colony. Its current
        // worker, field, hoe, seed and loaded route must also remain usable.
        return hut.getClass() == com.minecolonies.core.colony.buildings.workerbuildings.BuildingFarmer.class
          && reading.state() == FoodCommissioning.State.WAITING && colony.getStatisticsManager().getStatTotal(
            com.minecolonies.api.util.constant.StatisticsConstants.CROPS_HARVESTED) > 0;
    }

    static List<Goal> observe(final IColony colony, final ServerLevel level, final ColonyEconomy economy)
    {
        final var registry = colony.getServerBuildingManager().getBuildings();
        final var citizens = colony.getCitizenManager().getCitizens();
        final var orders = colony.getWorkManager().getWorkOrdersOfType(WorkOrderBuilding.class);
        if (registry.size() > OBSERVATION_LIMIT || citizens.size() > OBSERVATION_LIMIT || orders.size() > OBSERVATION_LIMIT)
        {
            return List.of(new Goal("observation_budget", "Review colony needs", "Observation budget exceeded", 100, List.of()));
        }
        TickBudget.spend(4 + (registry.size() + citizens.size() + orders.size()) / 16);
        final Set<BlockPos> pending = orders.stream()
          .filter(order -> order.getWorkOrderType() == WorkOrderType.BUILD || order.getWorkOrderType() == WorkOrderType.UPGRADE)
          .map(WorkOrderBuilding::getLocation).collect(java.util.stream.Collectors.toSet());
        final var huts = registry.values().stream().filter(hut -> !UpgradeDirector.tornDown(hut)).toList();
        final var hall = colony.getServerBuildingManager().getTownHall();
        final var builders = capacity(huts, ModBlocks.blockHutBuilder, level);
        final var couriers = capacity(huts, ModBlocks.blockHutDeliveryman, level);
        int freeBeds = 0;
        Target residenceUpgrade = null;
        int residences = 0;
        int pendingResidences = 0;
        int vacantJobs = 0;
        int foodSources = 0;
        int warehouses = 0;
        int guards = 0;
        int hospitals = 0;
        for (final IBuilding hut : huts)
        {
            final Block block = hut.getBuildingType().getBuildingBlock();
            final boolean loaded = level.isLoaded(hut.getID());
            if(block==ModBlocks.blockHutTavern){
                if (!loaded || hut.getBuildingLevel()==0 || pending.contains(hut.getID())) { pendingResidences++; }
                if (loaded && hut.getBuildingLevel()>0) {
                    var rooms=hut.getModule(LivingBuildingModule.class);
                    if(rooms!=null && HousingDirector.automatic(colony,rooms)){
                        freeBeds+=Math.max(0,rooms.getModuleMax()-rooms.getAssignedCitizen().size());
                    }
                }
            }
            if (block == ModBlocks.blockHutHome)
            {
                residences++;
                if (!loaded || hut.getBuildingLevel() == 0 || pending.contains(hut.getID())) { pendingResidences++; }
                if (loaded && hut.getBuildingLevel() > 0)
                {
                    final var housing = hut.getModule(LivingBuildingModule.class);
                    if (housing != null)
                    {
                        if (HousingDirector.automatic(colony, housing))
                        {
                            freeBeds += Math.max(0, housing.getModuleMax() - housing.getAssignedCitizen().size());
                        }
                        final int nextLevel = hut.getBuildingLevel() + 1;
                        if (nextLevel <= hut.getMaxBuildingLevel() && !DashboardSiteSettings.protectedBuilding(colony, hut.getID())
                              && HousingDirector.automatic(colony, housing) && GrowthProfiles.mayUpgrade(colony, hut)
                              && (residenceUpgrade == null || nextLevel < residenceUpgrade.level()
                                || nextLevel == residenceUpgrade.level() && hut.getID().compareTo(residenceUpgrade.site()) < 0))
                        {
                            residenceUpgrade = new Target(ColonyPlanning.id(block), 0, nextLevel, hut.getID().immutable());
                        }
                    }
                }
            }
            final var id = ColonyPlanning.id(block);
            if ("minecolonies".equals(id.getNamespace()) && id.getPath().startsWith("blockhut")
                  && FOOD_SOURCES.contains(id.getPath().substring("blockhut".length())))
            {
                foodSources++;
            }
            if (block == ModBlocks.blockHutWareHouse) { warehouses++; }
            if (block == ModBlocks.blockHutHospital) { hospitals++; }
            if (StrategicGovernor.defenseHut(block)) { guards++; }
            if (loaded && hut.getBuildingLevel() > 0 && hut.canAssignCitizens()
                  && hut.getModules(WorkerBuildingModule.class).stream().anyMatch(module -> !module.isFull()
                    && BuildingUtils.canAutoHire(hut, module.getHiringMode(), module.getJobEntry())))
            {
                vacantJobs++;
            }
        }
        int adults = 0;
        int observed = 0;
        int retainedAbsent = 0;
        int hungry = 0;
        int unhoused = 0;
        for (final var citizen : citizens)
        {
            if (citizen.getEntity().filter(entity -> entity.isAlive() && entity.level() == level).isEmpty())
            {
                if (ProviderMilitary.retainedAbsence(citizen)) { retainedAbsent++; }
                continue;
            }
            observed++;
            if (citizen.getHomeBuilding() == null) { unhoused++; }
            if (citizen.getSaturation() < 6) { hungry++; }
            if (!citizen.isPaused() && citizen.getSaturation() >= 6 && WorkforceDirector.availableAdult(colony, citizen)) { adults++; }
        }
        final var logistics = economy == null ? null : economy.dashboardLogistics(colony, true);
        final boolean routesKnown = logistics != null && !logistics.requestsLimited();
        final boolean urgentDefense = guards == 0 && EmergencyDirector.active(colony, EmergencyDirector.Kind.DEFENSE);
        final boolean urgentMedicine = hospitals == 0 && EmergencyDirector.active(colony, EmergencyDirector.Kind.MEDICAL);
        final String foodCommissioning = foodSources > 0 && observed > 0 && hungry >= 2 && hungry * 4 >= observed
          ? FoodCommissioning.describe(level, huts) : null;
        int readyMeals=0;
        if(economy!=null && warehouses>0 && hungry>=2 && hungry*4>=observed){
            readyMeals=economy.readyFoodForResidents(colony);
        }
        final List<Goal> result = new ArrayList<>(goals(new Observation(hall == null ? -1 : hall.getBuildingLevel(), builders, adults,
          new Housing(unhoused, freeBeds, residenceUpgrade, residences, pendingResidences, vacantJobs),
          new Food(hungry, observed * 2 >= citizens.size() - retainedAbsent ? observed : 0, foodSources, foodCommissioning,readyMeals),
          new Deliveries(warehouses, couriers, routesKnown ? logistics.awaitingSupply() : 0, routesKnown ? logistics.queuedDeliveries() : 0,
            routesKnown ? logistics.overdue() : 0, routesKnown ? logistics.busyCouriers() : 0,
            routesKnown ? logistics.couriers() : 0, routesKnown ? logistics.availableCouriers() : 0,
            automaticDeliveryService(colony, level, huts)), urgentDefense, urgentMedicine)));
        final var material = builders.staffed() > 0 && GrowthProfileSettings.get(colony).mode() != GrowthProfileSettings.Mode.REPLACE
          ? HutRecipeProcurement.materialWorkshopDemand(colony, level.getGameTime()) : null;
        final var workshopCapacity = economy != null && GrowthProfileSettings.get(colony).mode() != GrowthProfileSettings.Mode.REPLACE
          ? economy.workshopCapacityGoals(colony, adults, pending) : List.<Goal>of();
        final var laborHousing = laborHousing(colony, level, null, material == null ? List.of() : material.alternatives(), false);
        // Homeless residents still need their present homes. Growth seats instead
        // follow committed labor, including existing children and reserved capacity.
        if (unhoused == 0 || !automaticHousing(colony)) { result.removeIf(goal -> goal.id().equals("housing")); }
        else
        {
            final boolean foundingSupply = HutRecipeProcurement.withoutWarehouse(colony);
            final boolean tavern = firstShelterTavern(colony, level, huts, unhoused, pendingResidences);
            for (int index = 0; index < result.size(); index++)
            {
                final var existing = result.get(index);
                if (!existing.id().equals("housing") || pendingResidences > 0) { continue; }
                final List<Target> choices = new ArrayList<>();
                if (tavern) { choices.add(level("tavern", 1)); }
                if (residenceUpgrade != null && !foundingSupply
                      && automaticResidenceUpgrade(colony, level, registry.get(residenceUpgrade.site()))) { choices.add(residenceUpgrade); }
                if (GrowthProfiles.mayAutoTarget(colony, ModBlocks.blockHutHome))
                {
                    choices.add(new Target(id("citizen"), residences + 1, 0));
                }
                result.set(index, new Goal(existing.id(), existing.result(), tavern
                  ? "four existing founders need native shelter; a permitted Tavern supplies four beds before the first growth Residence"
                  : existing.observation() + (choices.isEmpty() && foundingSupply && residenceUpgrade != null
                    ? "; the housing limit leaves only an upgrade, which needs native Warehouse and material supply" : ""),
                  existing.urgency(), choices));
            }
        }
        // Pause only fresh capacity proposals. Existing projects, specialist
        // dependencies and beds for people without homes retain their authority.
        final boolean mealHold = hall != null && hall.getBuildingLevel() == 0 && pendingResidences == 0
          && residences == 0 && material == null && HutRecipeProcurement.withoutWarehouse(colony)
          && FoundingProvision.pauseNewSeat(citizens.size(), observed, hungry, unhoused, freeBeds);
        final boolean earlyGrowthSeat = !mealHold && unhoused == 0 && pendingResidences == 0 && automaticHousing(colony)
          && firstGrowthResidence(colony, level, huts, null, freeBeds);
        if (earlyGrowthSeat && automaticHousing(colony) && GrowthProfiles.mayAutoTarget(colony, ModBlocks.blockHutHome))
        {
            result.add(goal("housing", "Create usable residential capacity",
              "the full native Tavern and working food service can support one first Residence for native population growth",
              91, new Target(id("citizen"), 1, 0)));
        }
        // A full Tavern removes homelessness without creating room for another
        // native resident. Once all four founding services consume the adults,
        // waiting for two vacant workplaces deadlocks against their staffing gate.
        // Request only the first Residence; the ordinary planner still verifies
        // profile permissions, its paid hut item, materials, site and work order.
        // Keep an observed specialist dependency alive while the last founder
        // can still staff its workshop. Housing must not wait for that adult to
        // be hired into a later workplace before it resumes the same objective.
        if (!mealHold && hall != null && residences == 0 && pendingResidences == 0 && freeBeds == 0 && observed + retainedAbsent == citizens.size()
              && citizens.size() < colony.getCitizenManager().maxCitizensFromResearch()
              && builders.staffed() > 0 && automaticHousing(colony) && GrowthProfiles.mayAutoTarget(colony, ModBlocks.blockHutHome)
              && (adults == 0 && citizens.stream().allMatch(citizen -> !citizen.isChild() && !citizen.isPaused() && citizen.getJob() != null)
                  && huts.stream().anyMatch(AdaptiveDevelopment::staffedFoodSource)
                  && capacity(huts, ModBlocks.blockHutLumberjack, level).staffed() > 0
                  && capacity(huts, ModBlocks.blockHutMiner, level).staffed() > 0
                || material != null && adults <= 1 && huts.stream().anyMatch(hut -> hut.getBuildingType().getBuildingBlock() == ModBlocks.blockHutTavern
                  && hut.getBuildingLevel() > 0 && level.isLoaded(hut.getID())))
              && result.stream().noneMatch(goal -> goal.id().equals("housing")))
        {
            result.add(goal("housing", "Create usable residential capacity",
              material == null ? "the founding construction, food, timber and stone crew has no idle adult or spare native bed"
                : "the full Tavern has no growth seat; the first Residence still needs the observed specialist material "
                  + material.item().getHoverName().getString(),
              hall.getBuildingLevel() == 0 ? 92 : 86, new Target(id("citizen"), 1, 0)));
        }
        if (!mealHold && unhoused == 0 && laborHousing.needsBed() && result.stream().noneMatch(goal -> goal.id().equals("housing")))
        {
            final List<Target> choices = new ArrayList<>();
            // The paid founding supply lane services first-level residences.
            // Upgrades need the ordinary Warehouse/native-production route;
            // choosing one first here would strand the next worker behind it.
            final boolean foundingSupply = HutRecipeProcurement.withoutWarehouse(colony);
            boolean canPlace = GrowthProfiles.mayAutoTarget(colony, ModBlocks.blockHutHome);
            // An upgrade can itself require a higher-level Builder and a
            // specialist who cannot move in yet. Prefer a buildable new home
            // in that case, retaining the upgrade as a fallback.
            boolean preferPlacement = canPlace && residenceUpgrade != null && !foundingSupply
              && AutopilotConfig.hutProcurement(colony)
              && huts.stream().noneMatch(h -> h instanceof com.minecolonies.core.colony.buildings.workerbuildings.BuildingBuilder
                  && !UpgradeDirector.tornDown(h) && h.getBuildingLevel() > 1 && !h.getAllAssignedCitizen().isEmpty());
            // Several missing workers would otherwise require successive
            // one-bed builds. A first Tavern has four native living slots.
            final var director = GrowthDirector.active();
            // A temporary change in the guard vacancy should not divert a live
            // Tavern bill into a second housing design while beds are still needed.
            boolean committedTavern = !foundingSupply && economy != null && economy.preparingTavern(colony);
            if (!foundingSupply && (laborHousing.multipleSeats() || committedTavern) && pendingResidences == 0
                  && director != null && AutopilotConfig.hutProcurement(colony)
                  && GrowthProfileSettings.get(colony).mode() != GrowthProfileSettings.Mode.REPLACE
                  && huts.stream().noneMatch(h -> h.getBuildingType().getBuildingBlock() == ModBlocks.blockHutTavern)
                  && huts.stream().anyMatch(h -> h.getBuildingType().getBuildingBlock() == ModBlocks.blockHutUniversity
                     && h.getBuildingLevel() > 0 && level.isLoaded(h.getID()))
                  && GrowthProfiles.mayAutoTarget(colony, ModBlocks.blockHutTavern)
                  && ColonyPlanning.unlocked(colony, ModBlocks.blockHutTavern, 1)
                  && !director.planningWaived(colony, ModBlocks.blockHutTavern))
            {
                choices.add(level("tavern", 1));
            }
            boolean continueTavern = committedTavern && !choices.isEmpty();
            if (!continueTavern && preferPlacement) { choices.add(new Target(id("citizen"), residences + 1, 0)); }
            if (!continueTavern && residenceUpgrade != null && !foundingSupply)
            {
                final var home = registry.get(residenceUpgrade.site());
                if (automaticResidenceUpgrade(colony, level, home)) { choices.add(residenceUpgrade); }
            }
            if (!continueTavern && canPlace && !preferPlacement)
            {
                choices.add(new Target(id("citizen"), residences + 1, 0));
            }
            if (!choices.isEmpty() || foundingSupply && residenceUpgrade != null)
            {
                result.add(new Goal("housing", "Create usable residential capacity",
                  laborHousing.work() + " needs " + laborHousing.workers() + " future workers; " + laborHousing.futureWorkers()
                    + " existing children or idle adults and " + laborHousing.freeBeds() + " usable beds cover part of that demand"
                    + (choices.isEmpty() ? "; the housing limit leaves only an upgrade, which needs native Warehouse and material supply" : ""),
                  86, choices));
            }
        }
        if(hall!=null && hall.getBuildingLevel()==0 && builders.staffed()>0 && foodSources==0 && adults>0
            && !result.stream().anyMatch(g->g.id().equals("food")) && level.getBlockEntity(hall.getID()) instanceof com.minecolonies.core.tileentities.TileEntityRack rack
            && rack.getPersistentData().getLongArray("colonyautopilot:founding_wheat_plots").length>=8){
            result.add(goal("food","Establish dependable food production","citizens rely on a hand-tended founding plot and have no food workplace",91,
                level("farmer",1),level("fisherman",1)));
        }
        // A missing workshop can block the very Residence needed to recruit its worker.
        if (builders.staffed() > 0 && GrowthProfileSettings.get(colony).mode() != GrowthProfileSettings.Mode.REPLACE)
        {
            final var director = GrowthDirector.active();
            if (director != null)
            {
                final var profile = director.growthProfileView(colony);
                if(material!=null && freeBeds==0 && unhoused>0 && pendingResidences==0 && automaticHousing(colony)
                    && huts.stream().noneMatch(h->h.getBuildingType().getBuildingBlock()==ModBlocks.blockHutHome && h.getBuildingLevel()>0)
                    && huts.stream().noneMatch(h->h.getBuildingType().getBuildingBlock()==ModBlocks.blockHutTavern)
                    && !profile.exclusions().contains(ColonyPlanning.id(ModBlocks.blockHutTavern))
                    && !director.planningWaived(colony,ModBlocks.blockHutTavern)){
                    if (result.stream().noneMatch(goal -> goal.choices().stream().anyMatch(choice -> choice.hut().equals(id("tavern")))))
                    {
                        result.add(goal("founding_tavern","House the founders","the Residence needs specialist supplies; a completed Tavern can house four citizens",92,level("tavern",1)));
                    }
                }
                if(material!=null && material.alternatives().stream().noneMatch(block->huts.stream().anyMatch(h->h.getBuildingType().getBuildingBlock()==block))){
                    var alternatives=material.alternatives().stream().filter(block -> !profile.exclusions().contains(ColonyPlanning.id(block)) && !director.planningWaived(colony, block))
                        .map(block->new Target(ColonyPlanning.id(block),0,1)).toList();
                    if(!alternatives.isEmpty()){
                        result.add(new Goal("construction_artisan","Supply the Builder's specialist materials",
                            "the native bill requires "+material.item().getHoverName().getString()+" and the colony has no compatible workshop",94,alternatives));
                    }
                }
            }
        }
        if (builders.staffed() > 0 && adults > 0 && GrowthProfileSettings.get(colony).mode() != GrowthProfileSettings.Mode.REPLACE)
        {
            final var director = GrowthDirector.active();
            if (director != null)
            {
                final var profile = director.growthProfileView(colony);
                java.util.function.Predicate<Block> missingWorkplace = block -> !profile.profileHuts().contains(block)
                    && !profile.exclusions().contains(ColonyPlanning.id(block))
                    && !director.planningWaived(colony, block) && huts.stream().noneMatch(h -> h.getBuildingType().getBuildingBlock() == block);
                if (AutopilotConfig.get(colony, AutopilotConfig.EARLY_UNIVERSITY) && AutopilotConfig.get(colony, AutopilotConfig.AUTO_RESEARCH)
                    && missingWorkplace.test(ModBlocks.blockHutUniversity) && !com.minecolonies.api.research.IGlobalResearchTree.getInstance().getBranches().isEmpty())
                {
                    result.add(goal("university", "Establish research", "a staffed Builder and a prospective researcher are available", 83, level("university", 1)));
                }
                boolean timber = false, stone = false;
                for (final var hut : huts)
                {
                    if (!(hut instanceof com.minecolonies.core.colony.buildings.workerbuildings.BuildingBuilder builder) || !builder.hasWorkOrder()) { continue; }
                    for (final var line : builder.getNeededResources().values().stream().limit(64).toList())
                    {
                        if (line.getAmount() <= line.getAvailable() + line.getAmountInDelivery()) { continue; }
                        final var item = line.getItemStack();
                        timber |= CitizenWoodConversion.wood(item);
                        stone |= item.is(net.minecraft.tags.ItemTags.STONE_CRAFTING_MATERIALS) || item.is(net.minecraft.world.item.Items.STONE);
                        if (timber && stone) { break; }
                    }
                }
                var hallTile = hall == null || hall.getBuildingLevel() > 0 || !level.isLoaded(hall.getID()) ? null : level.getBlockEntity(hall.getID());
                boolean foundingWood = hallTile != null && hallTile.getPersistentData().getBoolean("colonyautopilot:founders_harvested_wood");
                boolean foundingStone = hallTile != null && hallTile.getPersistentData().getBoolean("colonyautopilot:founders_mined_stone");
                if ((timber || foundingWood) && missingWorkplace.test(ModBlocks.blockHutLumberjack))
                {
                    result.add(goal("construction_timber", "Establish a timber supply", foundingWood ? "founders have been cutting the colony's timber by hand" : "an active construction bill needs wood", foundingWood ? 83 : 79, level("lumberjack", 1)));
                }
                if ((stone || foundingStone) && missingWorkplace.test(ModBlocks.blockHutMiner))
                {
                    result.add(goal("construction_stone", "Establish a stone supply", foundingStone ? "founders have been mining the colony's construction stone" : "an active construction bill needs stone", foundingStone ? 82 : 78, level("miner", 1)));
                }
                boolean repeatedToolWork=HutRecipeProcurement.needsPermanentToolmaker(colony,level);
                if (missingWorkplace.test(ModBlocks.blockHutBlacksmith) && (ToolIncidents.needsSmith(colony, level) || repeatedToolWork))
                {
                    result.add(goal("worker_tools", "Establish a Blacksmith", "native workers need specialist tools or the founding worktable or sawmill has repeatedly supplied tools for an operating timber and stone economy", repeatedToolWork ? 91 : 84, level("blacksmith", 1)));
                }
            }
        }
        for (final IBuilding hut : huts)
        {
            if (hut.getBuildingLevel() != 0 || !level.isLoaded(hut.getID()) || pending.contains(hut.getID())) { continue; }
            final var kind = ColonyPlanning.id(hut.getBuildingType().getBuildingBlock());
            if (StrategicGovernor.managedPlacement(colony, hut.getID(), kind))
            {
                result.add(goal("commission/" + Long.toUnsignedString(hut.getID().asLong()), "Commission " + SiteSelector.plainName(hut),
                  "an admitted construction site awaits its first native work order", 91, new Target(kind, 0, 1, hut.getID().immutable())));
            }
        }
        result.addAll(WorkplaceCommissioning.pending(colony));
        ProviderMilitary.snapshot(colony).filter(MilitaryApi.Snapshot::complete).ifPresent(military -> {
            for (final var shortage : military.shortages().stream().limit(3).toList())
            {
                if (shortage.kind() == MilitaryApi.NeedKind.HOUSING || shortage.kind() == MilitaryApi.NeedKind.POPULATION) { continue; }
                result.add(new Goal("military_support/" + shortage.id(), "Support the military's diagnosed prerequisite",
                  shortage.kind().name().toLowerCase(java.util.Locale.ROOT).replace('_', ' ') + " · " + shortage.detail()
                    + (shortage.requestId() == null ? "" : " · request " + shortage.requestId()), 70, List.of()));
            }
        });
        if (result.stream().noneMatch(goal -> goal.id().equals("defense")))
        {
            final var preparation = ThreatReadiness.observe(colony, level);
            if (preparation != null) { result.add(preparation); }
        }
        result.addAll(workshopCapacity);
        return List.copyOf(result);
    }

    record LaborHousing(int workers, int futureWorkers, int freeBeds, int pendingBeds, int pendingProjects,
                                String work, int unhoused, boolean firstGrowthSeat, boolean growthAllowed, boolean continueCurrent)
    {
        private static final LaborHousing NONE = new LaborHousing(0, 0, 0, 0, 0, "", 0, false, false, false);
        boolean multipleSeats()
        {
            return needsBed() && growthAllowed && workers - futureWorkers - Math.max(0, freeBeds + pendingBeds - unhoused) > 1;
        }

        boolean needsBed()
        {
            return pendingProjects == 0 && (unhoused > freeBeds + pendingBeds || growthAllowed
              && (firstGrowthSeat || workers > futureWorkers + Math.max(0, freeBeds + pendingBeds - unhoused)));
        }
        boolean needsPopulationResearch() { return !growthAllowed && workers > futureWorkers; }
    }

    /** An empty bed cannot supply a future adult while the native research ceiling prevents move-in. */
    static String populationResearchDemand(final IColony colony, final ServerLevel level)
    {
        final var demand = laborHousing(colony, level, null, List.of(), false, true);
        return demand.needsPopulationResearch() ? demand.work() : null;
    }

    /**
     * Shared bound for existing homelessness, one first growth seat, or real
     * committed labor, and the exact admitted level-one Residence bill. The
     * existing entry-point name is retained for the paid native cutter callers.
     * Callers supply only workshops from a verified native debt.
     * This observation never calls procurement/planning, so cutter preflight can
     * consult it without recursing through material workshop discovery.
     */
    static boolean requiresLaborHousing(final IColony colony, final ServerLevel level, final BlockPos currentResidence,
      final List<Block> exactMaterialWorkshops)
    {
        final var demand = laborHousing(colony, level, currentResidence, exactMaterialWorkshops, false);
        return currentResidence == null ? demand.needsBed() && GrowthProfiles.mayAutoTarget(colony, ModBlocks.blockHutHome)
          : demand.continueCurrent();
    }

    /** Only a caller validating the current exact native preflight bill may prepare this already registered site. */
    static boolean requiresLaborHousingPreparation(final IColony colony, final ServerLevel level, final BlockPos currentResidence,
      final List<Block> exactMaterialWorkshops)
    {
        return currentResidence != null && laborHousing(colony, level, currentResidence, exactMaterialWorkshops, true).needsBed();
    }

    private static boolean automaticHousing(final IColony colony)
    {
        return enabled(colony) && AutopilotConfig.live(colony, AutopilotConfig.GROWTH_ENABLED)
          && AutopilotConfig.get(colony, AutopilotConfig.EXPANSION_ENABLED)
          && AutopilotConfig.get(colony, AutopilotConfig.AUTO_UPGRADE_ENABLED)
          && AutopilotConfig.get(colony, AutopilotConfig.PLAN_PLACE_PREREQUISITES)
          && GovernorSettings.mode(colony) == GovernorSettings.Mode.AUTO
          && GovernorSettings.permits(colony, StrategicPolicy.Category.SPENDING)
          && GovernorSettings.permits(colony, StrategicPolicy.Category.PLACEMENT)
          && GovernorSettings.permits(colony, StrategicPolicy.Category.HOUSING)
          && GrowthProfileSettings.get(colony).mode() != GrowthProfileSettings.Mode.REPLACE
          && colony.getSettings().getSetting(com.minecolonies.core.colony.buildings.workerbuildings.BuildingTownHall.MOVE_IN).getValue()
          && colony.getSettings().getSetting(com.minecolonies.core.colony.buildings.workerbuildings.BuildingTownHall.AUTO_HOUSING_MODE).getValue();
    }

    private static boolean firstShelterTavern(final IColony colony, final ServerLevel level, final List<IBuilding> huts,
      final int unhoused, final int pendingHousing)
    {
        if (unhoused < 4 || pendingHousing > 0 || !automaticHousing(colony)
              || !GrowthProfiles.mayAutoTarget(colony, ModBlocks.blockHutTavern)
              || !ColonyPlanning.unlocked(colony, ModBlocks.blockHutTavern, 1)
              || huts.stream().anyMatch(hut -> hut.getBuildingType().getBuildingBlock() == ModBlocks.blockHutHome
                || hut.getBuildingType().getBuildingBlock() == ModBlocks.blockHutTavern)) { return false; }
        final var director = GrowthDirector.active();
        if (director == null || director.planningWaived(colony, ModBlocks.blockHutTavern)) { return false; }
        return huts.stream().noneMatch(hut -> level.isLoaded(hut.getID()) && hut.getBuildingLevel() > 0
          && hut.getModule(LivingBuildingModule.class) != null && hut.getModule(LivingBuildingModule.class).getModuleMax() > 0);
    }

    private static boolean firstGrowthResidence(final IColony colony, final ServerLevel level, final List<IBuilding> huts,
      final BlockPos currentResidence, final int freeBeds)
    {
        final var people = colony.getCitizenManager().getCitizens();
        if (people.size() < 4 || people.size() >= colony.getCitizenManager().maxCitizensFromResearch() || freeBeds > 0
              || colony.getCitizenManager().getMaxCitizens() > people.size()
              || capacity(huts, ModBlocks.blockHutBuilder, level).staffed() == 0
              || huts.stream().anyMatch(hut -> hut.getBuildingType().getBuildingBlock() == ModBlocks.blockHutHome
                && !hut.getID().equals(currentResidence))
              || people.stream().anyMatch(citizen -> citizen.isChild() || citizen.isPaused() || citizen.getSaturation() < 6
                || !SpecialistReadiness.activeWorker(level, citizen) || citizen.getHomeBuilding() == null
                || citizen.getHomeBuilding().getBuildingLevel() < 1 || !level.isLoaded(citizen.getHomeBuilding().getID())
                || citizen.getHomeBuilding().getModule(LivingBuildingModule.class) == null
                || !citizen.getHomeBuilding().getModule(LivingBuildingModule.class).hasAssignedCitizen(citizen))) { return false; }
        return huts.stream().anyMatch(hut -> hut.getBuildingType().getBuildingBlock() == ModBlocks.blockHutTavern
          && hut.getBuildingLevel() > 0 && level.isLoaded(hut.getID()) && hut.getModule(LivingBuildingModule.class) != null
          && HousingDirector.automatic(colony, hut.getModule(LivingBuildingModule.class))
          && hut.getModule(LivingBuildingModule.class).isFull()) && earlyFoodReady(colony, level);
    }

    private static boolean automaticResidenceUpgrade(final IColony colony, final ServerLevel level, final IBuilding home)
    {
        if (home == null || home.getBuildingType().getBuildingBlock() != ModBlocks.blockHutHome
              || home.getBuildingLevel() < 1 || home.getBuildingLevel() >= home.getMaxBuildingLevel()
              || !level.isLoaded(home.getID()) || UpgradeDirector.tornDown(home)
              || DashboardSiteSettings.protectedBuilding(colony, home.getID()) || !GrowthProfiles.mayUpgrade(colony, home)) { return false; }
        final var living = home.getModule(LivingBuildingModule.class);
        return living != null && HousingDirector.automatic(colony, living);
    }

    static boolean unstaffedLaborService(final IColony colony, final ServerLevel level, final IBuilding hut, final int plannedLevel)
    {
        if (!level.isLoaded(hut.getID()) || DashboardSiteSettings.protectedBuilding(colony, hut.getID())
              || !hut.getAllAssignedCitizen().isEmpty()) { return false; }
        final boolean built = hut.getBuildingLevel() > 0 && hut.canAssignCitizens();
        final boolean committed = hut.getBuildingLevel() == 0 && plannedLevel > 0;
        if (!built && !committed) { return false; }
        for (final var module : hut.getModules(WorkerBuildingModule.class))
        {
            final var hiring = module.getHiringMode();
            final boolean mayHire = built ? BuildingUtils.canAutoHire(hut, hiring, module.getJobEntry())
              : (hiring == com.minecolonies.api.colony.buildings.HiringMode.AUTO
                || hiring == com.minecolonies.api.colony.buildings.HiringMode.DEFAULT && colony.getSettings()
                  .getSetting(com.minecolonies.core.colony.buildings.workerbuildings.BuildingTownHall.AUTO_HIRING_MODE).getValue())
                && (module.getJobEntry() == null || BuildingUtils.getAllowedJobs(level, hut.getID()).test(module.getJobEntry()));
            if (mayHire && (!built || module.getModuleMax() > 0)) { return true; }
        }
        return false;
    }

    private static LaborHousing laborHousing(final IColony colony, final ServerLevel level, final BlockPos currentResidence,
      final List<Block> exactMaterialWorkshops, final boolean preparation)
    {
        return laborHousing(colony, level, currentResidence, exactMaterialWorkshops, preparation, false);
    }

    private static LaborHousing laborHousing(final IColony colony, final ServerLevel level, final BlockPos currentResidence,
      final List<Block> exactMaterialWorkshops, final boolean preparation, final boolean populationObservation)
    {
        if (colony.getWorld() != level || !automaticHousing(colony) || exactMaterialWorkshops == null
              || exactMaterialWorkshops.size() > 8) { return LaborHousing.NONE; }
        final var registry = colony.getServerBuildingManager().getBuildings();
        final var people = colony.getCitizenManager().getCitizens();
        final var orders = colony.getWorkManager().getWorkOrdersOfType(WorkOrderBuilding.class);
        if (registry.size() > OBSERVATION_LIMIT || people.isEmpty() || people.size() > OBSERVATION_LIMIT
              || orders.size() > OBSERVATION_LIMIT || people.stream().anyMatch(citizen -> citizen.getEntity()
                .filter(entity -> entity.isAlive() && entity.level() == level).isEmpty()
                  && !ProviderMilitary.retainedAbsence(citizen))) { return LaborHousing.NONE; }
        final var huts = registry.values().stream().filter(hut -> !UpgradeDirector.tornDown(hut)).toList();
        if (capacity(huts, ModBlocks.blockHutBuilder, level).staffed() == 0) { return LaborHousing.NONE; }
        final var director = GrowthDirector.active();
        if (director == null) { return LaborHousing.NONE; }
        final var profile = director.growthProfileView(colony);
        final var homeType = ColonyPlanning.id(ModBlocks.blockHutHome);
        if (profile.exclusions().contains(homeType)) { return LaborHousing.NONE; }
        final var planned = orders.stream()
          .filter(order -> order.getWorkOrderType() == WorkOrderType.BUILD || order.getWorkOrderType() == WorkOrderType.UPGRADE)
          .collect(java.util.stream.Collectors.toMap(WorkOrderBuilding::getLocation, WorkOrderBuilding::getTargetLevel, Math::max));
        final var current = currentResidence == null ? null : registry.get(currentResidence);
        final var currentOrders = currentResidence == null ? List.<WorkOrderBuilding>of() : orders.stream()
          .filter(order -> currentResidence.equals(order.getLocation())).toList();
        if (currentResidence != null && (current == null || current.getBuildingType().getBuildingBlock() != ModBlocks.blockHutHome
              || current.getBuildingLevel() != 0 || UpgradeDirector.tornDown(current)
              || (preparation ? !currentOrders.isEmpty() : currentOrders.size() != 1 || planned.getOrDefault(currentResidence, 0) != 1)
              || !level.isLoaded(currentResidence) || DashboardSiteSettings.protectedBuilding(colony, currentResidence)
              || current.getModule(LivingBuildingModule.class) == null
              || !HousingDirector.automatic(colony, current.getModule(LivingBuildingModule.class)))) { return LaborHousing.NONE; }
        int homes = 0, free = 0, pendingBeds = 0, pendingHomes = 0, workers = 0, militaryVacancies = 0;
        final List<String> services = new ArrayList<>();
        for (final var hut : huts)
        {
            final var kind = hut.getBuildingType().getBuildingBlock();
            final boolean loaded = level.isLoaded(hut.getID());
            if (kind == ModBlocks.blockHutHome)
            {
                homes++;
                if (!hut.getID().equals(currentResidence) && (!loaded || hut.getBuildingLevel() == 0 || planned.containsKey(hut.getID())))
                {
                    pendingHomes++;
                    pendingBeds += Math.max(1, planned.getOrDefault(hut.getID(), 1) - hut.getBuildingLevel());
                }
            }
            else if (kind == ModBlocks.blockHutTavern && (!loaded || hut.getBuildingLevel() == 0 || planned.containsKey(hut.getID())))
            {
                pendingHomes++;
                pendingBeds += hut.getBuildingLevel() == 0 ? 4 : 0;
            }
            final var living = hut.getModule(LivingBuildingModule.class);
            if (loaded && hut.getBuildingLevel() > 0 && living != null && HousingDirector.automatic(colony, living))
            {
                free += Math.max(0, living.getModuleMax() - living.getAssignedCitizen().size());
            }
            if (unstaffedLaborService(colony, level, hut, planned.getOrDefault(hut.getID(), 0)))
            {
                // An unstaffed committed service needs its first worker. Spare
                // crew slots in an already operating Mine/Builder are capacity,
                // not proof that another resident is needed.
                workers++;
                if (hut instanceof com.minecolonies.core.colony.buildings.AbstractBuildingGuards) { militaryVacancies++; }
                services.add(SiteSelector.plainName(hut));
            }
        }
        final var homeOverride = profile.overrides().get(homeType);
        if (currentResidence != null && homeOverride != null && homeOverride.cap() >= 0 && homes > homeOverride.cap()) { return LaborHousing.NONE; }
        final int unhoused = (int) people.stream().filter(citizen -> citizen.getHomeBuilding() == null
          && !ProviderMilitary.retainedAbsence(citizen)).count();
        if (currentResidence == null && !GrowthProfiles.mayAutoTarget(colony, ModBlocks.blockHutHome)
              && huts.stream().noneMatch(hut -> automaticResidenceUpgrade(colony, level, hut))
              && !(populationObservation && free > unhoused)) { return LaborHousing.NONE; }
        final boolean automaticHiring = colony.getSettings()
          .getSetting(com.minecolonies.core.colony.buildings.workerbuildings.BuildingTownHall.AUTO_HIRING_MODE).getValue()
          && GovernorSettings.permits(colony, StrategicPolicy.Category.EMPLOYMENT);
        if (automaticHiring && !exactMaterialWorkshops.isEmpty()
              && huts.stream().noneMatch(hut -> exactMaterialWorkshops.contains(hut.getBuildingType().getBuildingBlock()))
              && exactMaterialWorkshops.stream().anyMatch(workshop -> GrowthProfiles.mayAutoTarget(colony, workshop)
                && !director.planningWaived(colony, workshop)))
        {
            workers++;
            services.add("the native bill's missing specialist workshop");
        }
        // A second mine can hire the last spare adult before smithing opens.
        // Count the future smith once as soon as actual tool production
        // establishes demand, while the first new bed can still be planned.
        if (automaticHiring && !exactMaterialWorkshops.contains(ModBlocks.blockHutBlacksmith)
              && GrowthProfileSettings.get(colony).mode() != GrowthProfileSettings.Mode.REPLACE
              && huts.stream().noneMatch(hut -> hut.getBuildingType().getBuildingBlock() == ModBlocks.blockHutBlacksmith)
              && !profile.profileHuts().contains(ModBlocks.blockHutBlacksmith)
              && GrowthProfiles.mayAutoTarget(colony, ModBlocks.blockHutBlacksmith)
              && !director.planningWaived(colony, ModBlocks.blockHutBlacksmith)
              && HutRecipeProcurement.needsPermanentToolmaker(colony, level))
        {
            workers++;
            services.add("an indicated Blacksmith for repeated tool production");
        }
        final String processingLabor = automaticHiring ? WorkshopCapacity.laborDemand(colony, level) : null;
        if (processingLabor != null)
        {
            workers++;
            services.add(processingLabor);
        }
        final boolean courierLabor = automaticHiring && courierLaborDemand(colony, level, huts, planned);
        final boolean newCourierLabor = automaticHiring && !courierLabor && newCourierHutLaborDemand(colony, level, huts, planned);
        if (courierLabor || newCourierLabor)
        {
            workers++;
            services.add(courierLabor ? "the funded native Courier backlog" : "the funded native backlog's next Courier hut");
        }
        final int guard = automaticHiring ? ThreatReadiness.missingGuardLabor(colony, level) : 0;
        if (guard > 0) { workers += guard; services.add("the first native guard post"); }
        final int militaryCapacity = automaticHiring ? militaryHousingDemand(colony) : 0;
        if (militaryCapacity > 0)
        {
            // The same proposed recruit can appear as both a housing shortage
            // and an existing native guard vacancy. Charge its capacity once.
            workers += Math.max(0, militaryCapacity - militaryVacancies - guard);
            services.add("the military authority's diagnosed staffing capacity");
        }
        // Existing children and reserved/temporarily unavailable jobless adults
        // are future labor, not reasons to create replacement residents.
        final boolean militaryAuthority = ProviderMilitary.authoritative(colony);
        int future = (int) people.stream().filter(citizen -> citizen.isChild() || citizen.getJob() == null
          && (!militaryAuthority || WorkforceDirector.availableAdult(colony, citizen))).count();
        if (courierLabor)
        {
            final int eligibleIdle = (int) people.stream().filter(citizen -> WorkforceDirector.availableAdult(colony, citizen)).count();
            future = courierFutureWorkers(future, workers - 1, eligibleIdle,
              AutopilotConfig.get(colony, AutopilotConfig.WORKFORCE_RESERVE));
        }
        // Beds for people who already exist do not consume a new population slot.
        // Growth must use the research/config ceiling, not today's housing maximum.
        final boolean growthAllowed = people.size() < colony.getCitizenManager().maxCitizensFromResearch();
        final boolean firstGrowth = growthAllowed && firstGrowthResidence(colony, level, huts, currentResidence, free);
        final String work = unhoused > free ? unhoused + " existing citizens need native housing"
          : firstGrowth ? "the full Tavern and current native food service need one first growth seat"
            : String.join(", ", services.stream().distinct().limit(3).toList());
        return new LaborHousing(workers, future, free, pendingBeds, pendingHomes, work, unhoused, firstGrowth, growthAllowed,
          currentResidence != null && pendingHomes == 0 && (unhoused > free || growthAllowed && (firstGrowth || workers > 0)));
    }

    static int courierFutureWorkers(final int future, final int otherLabor, final int eligibleIdle, final int reserve)
    {
        // Optional Courier hiring cannot spend the current adult reserve. Only
        // retain eligible adults left after already committed labor; children,
        // unavailable adults and the existing essential-vacancy demand stay as
        // they were. An unfilled reserve is not a new population objective.
        final int retained = Math.min(Math.max(0, reserve), Math.max(0, eligibleIdle - otherLabor));
        return Math.max(0, future - retained);
    }

    /** One existing opted-in crew seat, justified by current native work rather than spare hut capacity. */
    private static boolean courierLaborDemand(final IColony colony, final ServerLevel level, final List<IBuilding> huts,
      final Map<BlockPos, Integer> planned)
    {
        final int additional = AutopilotConfig.get(colony, AutopilotConfig.ADDITIONAL_WORKERS);
        if (!WorkforceDirector.enabled(colony) || additional <= 0 || GrowthProfiles.excluded(colony, id("deliveryman"))
              || huts.stream().anyMatch(hut -> hut.getBuildingType().getBuildingBlock() == ModBlocks.blockHutDeliveryman
                && (hut.getBuildingLevel() < 1 || !level.isLoaded(hut.getID()) || planned.containsKey(hut.getID())
                  || hut.getAllAssignedCitizen().isEmpty())))
        {
            courierReviews.remove(colony);
            return false;
        }
        final var candidates = huts.stream()
          .filter(hut -> hut.getBuildingType().getBuildingBlock() == ModBlocks.blockHutDeliveryman
            && !DashboardSiteSettings.protectedBuilding(colony, hut.getID()))
          .map(IBuilding::getID).sorted().toList();
        if (candidates.isEmpty())
        {
            courierReviews.remove(colony);
            return false;
        }
        // This independent cursor shares only the bounded selection algorithm
        // with food readiness. Every remembered proof is rechecked against live
        // stock, native queue ownership, routes and manual hiring authority.
        final var buildings = colony.getServerBuildingManager().getBuildings();
        return courierReviews.computeIfAbsent(colony, unused -> new ReadinessWindow<>()).ready(candidates, at ->
        {
            final var hut = buildings.get(at);
            final var workers = hut == null ? null : hut.getModule(BuildingModules.COURIER_WORK);
            return CourierTeamStaffing.supported(hut, workers) && WorkforceDirector.canHire(colony, hut, workers)
              && NativeMultiWorker.canFillAdditional(hut, workers, additional);
        });
    }

    /** Aggregate queue pressure cannot establish an automatic shortage in a manually held service. */
    private static boolean automaticDeliveryService(final IColony colony, final ServerLevel level, final List<IBuilding> huts)
    {
        for (final var hut : huts)
        {
            final var type = hut.getBuildingType().getBuildingBlock();
            if (type != ModBlocks.blockHutDeliveryman && type != ModBlocks.blockHutWareHouse) { continue; }
            if (!level.isLoaded(hut.getID()) || DashboardSiteSettings.protectedBuilding(colony, hut.getID())) { return false; }
            if (type == ModBlocks.blockHutDeliveryman)
            {
                final var workers = hut.getModule(BuildingModules.COURIER_WORK);
                if (!CourierTeamStaffing.supported(hut, workers)
                      || !BuildingUtils.canAutoHire(hut, workers.getHiringMode(), workers.getJobEntry())) { return false; }
            }
            else
            {
                final var links = hut.getModule(CourierAssignmentModule.class);
                if (links == null || !BuildingUtils.canAutoHire(hut, links.getHiringMode(), links.getJobEntry())) { return false; }
            }
        }
        return true;
    }

    /** One future primary worker only when current native delivery capacity is exhausted. */
    private static boolean newCourierHutLaborDemand(final IColony colony, final ServerLevel level, final List<IBuilding> huts,
      final Map<BlockPos, Integer> planned)
    {
        final var director = GrowthDirector.active();
        if (!WorkforceDirector.enabled(colony) || director == null
              || !GrowthProfiles.mayAutoTarget(colony, ModBlocks.blockHutDeliveryman)
              || !ColonyPlanning.unlocked(colony, ModBlocks.blockHutDeliveryman, 1)
              || director.planningWaived(colony, ModBlocks.blockHutDeliveryman)
              || !automaticDeliveryService(colony, level, huts))
        {
            newCourierReviews.remove(colony);
            return false;
        }
        final List<BlockPos> candidates = new ArrayList<>();
        int assigned = 0;
        for (final var hut : huts)
        {
            if (hut.getBuildingType().getBuildingBlock() != ModBlocks.blockHutDeliveryman) { continue; }
            final var workers = hut.getModule(BuildingModules.COURIER_WORK);
            if (hut.getBuildingLevel() < 1 || !level.isLoaded(hut.getID()) || planned.containsKey(hut.getID())
                  || !CourierTeamStaffing.supported(hut, workers) || !hut.canAssignCitizens()
                  || workers.getModuleMax() < 1 || !workers.isFull()
                  || workers.getAssignedCitizen().size() != workers.getModuleMax()
                  || workers.getAssignedCitizen().stream().anyMatch(citizen -> citizen.getWorkBuilding() != hut
                    || !SpecialistReadiness.activeWorker(level, citizen)))
            {
                newCourierReviews.remove(colony);
                return false;
            }
            assigned += workers.getAssignedCitizen().size();
            candidates.add(hut.getID().immutable());
        }
        if (candidates.isEmpty())
        {
            newCourierReviews.remove(colony);
            return false;
        }
        // Use the bounded native observer without its cache or age mutations.
        // Current tokens, availability and persisted ages must still support the
        // same pressure that admits normal new-hut planning after an adult exists.
        final var logistics = new ColonyLogistics().dashboardSnapshot(colony);
        if (logistics == null || logistics.requestsLimited() || logistics.warehouseCount() < 1
              || logistics.couriers() != assigned || logistics.availableCouriers() != assigned
              || logistics.busyCouriers() != assigned || logistics.queuedDeliveries() < 2 * assigned
              || logistics.overdue() < 1) { return false; }
        candidates.sort(BlockPos::compareTo);
        final var buildings = colony.getServerBuildingManager().getBuildings();
        return newCourierReviews.computeIfAbsent(colony, unused -> new ReadinessWindow<>()).ready(candidates, at ->
        {
            final var hut = buildings.get(at);
            final var workers = hut == null ? null : hut.getModule(BuildingModules.COURIER_WORK);
            return CourierHiring.supportingNewHut(workers, null) != null;
        });
    }

    private static int militaryHousingDemand(final IColony colony)
    {
        final var military = ProviderMilitary.snapshot(colony).filter(MilitaryApi.Snapshot::complete).orElse(null);
        if (military == null) { return 0; }
        long homes = 0, people = 0;
        for (final var shortage : military.shortages())
        {
            if (shortage.kind() == MilitaryApi.NeedKind.HOUSING) { homes += shortage.missing(); }
            if (shortage.kind() == MilitaryApi.NeedKind.POPULATION) { people += shortage.missing(); }
        }
        return (int) Math.min(OBSERVATION_LIMIT, Math.max(homes, people));
    }

    private static Capacity capacity(final List<IBuilding> huts, final Block type, final ServerLevel level)
    {
        int registered = 0;
        int staffed = 0;
        int pending = 0;
        for (final IBuilding hut : huts)
        {
            if (hut.getBuildingType().getBuildingBlock() != type) { continue; }
            registered++;
            if (hut.getBuildingLevel() < 1 || !level.isLoaded(hut.getID())) { pending++; }
            else if (hut.getAllAssignedCitizen().stream().anyMatch(worker -> worker.getWorkBuilding() == hut && !worker.isPaused()
                  && worker.getEntity().filter(entity -> entity.isAlive() && entity.level() == level).isPresent())) { staffed++; }
        }
        return new Capacity(registered, staffed, pending);
    }

    static List<Goal> goals(final Observation facts)
    {
        if (facts.townHall() < 0)
        {
            return List.of(waitFor("found_colony", "Establish the colony", "the founder needs to place the Town Hall", 100));
        }
        if (facts.builders().staffed() == 0)
        {
            final var builder = facts.builders();
            return List.of(builder.registered() == 0 && facts.readyAdults() > 0
              ? goal("builder", "Establish a working construction crew", "no Builder's Hut stands and an adult is available", 100, level("builder", 1))
              : builder.pending() > 0
                ? goal("builder", "Establish a working construction crew", "a Builder's Hut is awaiting construction or loading", 100, level("builder", 1))
                : waitFor("builder", "Establish a working construction crew", builder.registered() == 0
                  ? "a healthy, unassigned adult is needed before placing a Builder's Hut"
                  : "staff an existing Builder's Hut before creating additional capacity", 100));
        }
        final List<Goal> goals = new ArrayList<>();
        final var food = facts.food();
        boolean foodEmergency=food.observed()>0 && food.hungry()>=2 && food.hungry()*4>=food.observed();
        if (facts.townHall() == 0)
        {
            goals.add(foodEmergency && food.workplaces()==0
                ? waitFor("town_hall","Open the Town Hall","founding crew needs a dependable food supply before Hall construction",90)
                : goal("town_hall", "Open the Town Hall", "the colony has a staffed crew and its Town Hall is unfinished", 90, level("townhall", 1)));
        }
        if (foodEmergency)
        {
            final String shortage = food.hungry() + " of " + food.observed() + " loaded citizens are hungry";
            final var service=facts.deliveries();
            goals.add(food.readyMeals()>=food.hungry()*2
              ? service.couriers().registered()==0 && facts.readyAdults()>0
                ? goal("food_delivery","Deliver stored food",food.readyMeals()+" unreserved menu items in Warehouse stock; no Courier workplace",95,level("deliveryman",1))
                : waitFor("food_delivery","Deliver stored food",food.readyMeals()+" unreserved menu items in Warehouse stock; "
                    +(service.couriers().staffed()==0?"staff an existing Courier or make an adult available":
                       "check Restaurant supply and outstanding native deliveries ("+service.queued()+" queued)"),95)
              : food.workplaces() > 0
              ? waitFor("food", "Restore local food supply", shortage + " · " + (food.commissioning() == null
                ? "check existing or committed food workplaces, their inputs and deliveries" : food.commissioning()), 95)
              : facts.readyAdults() == 0 ? waitFor("food", "Restore local food supply", shortage + " · an available adult is needed", 95)
                : goal("food", "Restore local food supply", shortage, 95, level("farmer", 1), level("fisherman", 1)));
        }
        if (facts.medicalCareMissing())
        {
            goals.add(facts.readyAdults() > 0 ? goal("care", "Restore access to care", "an active medical incident has no Hospital", 94, level("hospital", 1))
              : waitFor("care", "Restore access to care", "the medical incident needs an available worker before opening a Hospital", 94));
        }
        if (facts.raidCoverageMissing())
        {
            goals.add(facts.readyAdults() > 0 ? goal("defense", "Staff the exposed settlement", "a defense incident has no registered guard post", 92, level("guardtower", 1))
              : waitFor("defense", "Staff the exposed settlement", "the exposed settlement needs an available guard", 92));
        }
        final var housing = facts.housing();
        if (food.observed() > 0 && housing.freeBeds() == 0 && (housing.unhoused() > 0 || housing.vacantJobs() >= 2 && facts.readyAdults() == 0))
        {
            final var expansion = new Target(id("citizen"), housing.residences() + 1, 0);
            int housingPriority=86;
            if(facts.townHall()==0 && housing.residences()==0 && housing.unhoused()>=2 && housing.unhoused()*2>=food.observed()){
                housingPriority=facts.readyAdults()-housing.vacantJobs()<=1 ? 92 : 91;
            }
            goals.add(housing.pendingResidences() > 0 ? waitFor("housing", "Create usable residential capacity", "an existing residence is pending or unloaded", housingPriority)
              : housing.upgrade() != null ? goal("housing", "Create usable residential capacity", "there are no free native residence beds", housingPriority,
                  housing.upgrade(), expansion)
                : goal("housing", "Create usable residential capacity", "there are no free native residence beds", housingPriority, expansion));
        }
        final var deliveries = facts.deliveries();
        if (deliveries.warehouses() == 0 && deliveries.waitingMaterials() >= 2)
        {
            goals.add(goal("storage", "Provide a local delivery source", deliveries.waitingMaterials() + " requests await supply and no Warehouse stands", 74,
              level("warehouse", 1)));
        }
        if (deliveries.warehouses() > 0 && deliveries.queued() >= 2 && deliveries.overdue() > 0)
        {
            final var couriers = deliveries.couriers();
            final String backlog = deliveries.queued() + " queued deliveries, " + deliveries.overdue() + " overdue";
            final int workers = deliveries.assignedCouriers();
            goals.add(couriers.pending() > 0 || couriers.staffed() < couriers.registered() || facts.readyAdults() == 0
                  || !deliveries.automatic() || couriers.registered() > 0 && workers == 0
                  || deliveries.availableCouriers() < workers
              ? waitFor("delivery", "Clear the native delivery backlog", backlog + " · use current facilities and available staffing first", 72)
              : workers == 0 || deliveries.busyCouriers() == workers && deliveries.queued() >= 2 * workers
                ? goal("delivery", "Clear the native delivery backlog", backlog, 72, new Target(id("deliveryman"), couriers.registered() + 1, 0))
                : waitFor("delivery", "Clear the native delivery backlog", backlog + " · a loaded Courier remains available", 72));
        }
        return List.copyOf(goals);
    }

    private static Goal waitFor(final String id, final String result, final String observation, final int priority)
    {
        return goal(id, result, observation, priority);
    }

    private static Goal goal(final String id, final String result, final String observation, final int priority, final Target... targets)
    {
        return new Goal(id, result, observation, priority, List.of(targets));
    }

    private static Target level(final String hut, final int level) { return new Target(id(hut), 0, level); }

    private static ResourceLocation id(final String hut) { return ResourceLocation.fromNamespaceAndPath("minecolonies", "blockhut" + hut); }
}
