package com.backwards.colonyautopilot;

import com.backwards.colonyautopilot.api.MilitaryApi;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.buildings.workerbuildings.ITownHall;
import com.minecolonies.api.colony.permissions.Action;
import com.minecolonies.api.colony.requestsystem.request.IRequest;
import com.minecolonies.api.entity.ai.statemachine.states.AIWorkerState;
import com.minecolonies.api.entity.ai.statemachine.states.CitizenAIState;
import com.minecolonies.api.entity.ai.statemachine.states.IState;
import com.minecolonies.api.entity.citizen.AbstractEntityCitizen;
import com.minecolonies.api.inventory.InventoryCitizen;
import com.minecolonies.api.util.FoodUtils;
import com.minecolonies.api.util.ItemStackUtils;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingBlacksmith;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingBuilder;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingFarmer;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingGuardTower;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingLumberjack;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingMiner;
import com.minecolonies.core.colony.jobs.JobBuilder;
import com.minecolonies.core.entity.ai.minimal.EntityAISleep.SleepState;
import com.minecolonies.core.entity.ai.workers.builder.EntityAIStructureBuilder;
import com.minecolonies.core.entity.citizen.EntityCitizen;
import com.minecolonies.core.tileentities.TileEntityRack;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.goal.WrappedGoal;
import net.minecraft.world.entity.ai.goal.Goal.Flag;
import net.minecraft.world.entity.animal.AbstractFish;
import net.minecraft.world.entity.animal.Cod;
import net.minecraft.world.entity.animal.Cow;
import net.minecraft.world.entity.animal.Salmon;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SweetBerryBushBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap.Types;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;
import net.neoforged.neoforge.items.IItemHandlerModifiable;
import net.neoforged.neoforge.items.ItemHandlerHelper;
import net.minecraft.world.level.levelgen.Heightmap;

public final class FoundingFood {
   private static final String LAST_ATTEMPT = "colonyautopilot:forage_status";

    private FoundingFood(){}

    private static void remember(ServerLevel level,IBuilding hall,String detail){
        var tile=level.getBlockEntity(hall.getID());
        if(tile!=null && !detail.equals(tile.getPersistentData().getString(LAST_ATTEMPT))){
            tile.getPersistentData().putString(LAST_ATTEMPT,detail);
            tile.setChanged();
        }
    }

    static String lastAttempt(ServerLevel level,IBuilding hall){
        var tile=level.getBlockEntity(hall.getID());
        return tile==null?"":tile.getPersistentData().getString(LAST_ATTEMPT);
    }

    private static boolean foundingSpecialist(com.minecolonies.api.colony.ICitizenData citizen){
        var workplace=citizen.getWorkBuilding();
        return workplace instanceof com.minecolonies.core.colony.buildings.workerbuildings.BuildingLumberjack
            || workplace instanceof com.minecolonies.core.colony.buildings.workerbuildings.BuildingGuardTower
            || workplace instanceof com.minecolonies.core.colony.buildings.workerbuildings.BuildingMiner
            || workplace instanceof com.minecolonies.core.colony.buildings.workerbuildings.BuildingFarmer
            || workplace instanceof com.minecolonies.core.colony.buildings.workerbuildings.BuildingBlacksmith;
    }

    static boolean canTendFoundingPlot(ServerLevel level,com.minecolonies.api.colony.ICitizenData citizen){
        return citizen.getJob()==null || citizen.getWorkBuilding() instanceof com.minecolonies.core.colony.buildings.workerbuildings.BuildingFarmer farm
            && level.isLoaded(farm.getID()) && !DashboardSiteSettings.protectedBuilding(farm.getColony(),farm.getID())
            && !FoundingFieldSite.foodReady(level,farm);
    }

    static boolean nativeResting(AbstractEntityCitizen actor){
        if(!(actor instanceof com.minecolonies.core.entity.citizen.EntityCitizen citizen)){return false;}
        var state=citizen.getCitizenAI().getState();
        return state==com.minecolonies.api.entity.ai.statemachine.states.CitizenAIState.SLEEP
            || state instanceof com.minecolonies.core.entity.ai.minimal.EntityAISleep.SleepState;
    }

    // A staffed workplace may have stopped feeding residents. Reuse only
    // a paid Hall loaf for an idle adult already within physical reach.
    static boolean reserveMealDue(IColony colony, ServerLevel level, IBuilding hall) {
        if (hall == null || !StrategicGovernor.foodResponse(colony) || !level.isLoaded(hall.getID())
              || !AdaptiveDevelopment.enabled(colony) || !AutopilotConfig.realisticProgression(colony)
              || !AutopilotConfig.productionPlanning(colony) || !AutopilotConfig.hutProcurement(colony)
              || GovernorSettings.mode(colony) != GovernorSettings.Mode.AUTO
              || !GovernorSettings.permits(colony, StrategicPolicy.Category.SPENDING)
              || EmergencyDirector.active(colony, EmergencyDirector.Kind.DEFENSE)
              || EmergencyDirector.active(colony, EmergencyDirector.Kind.MEDICAL)
              || DashboardSiteSettings.protectedBuilding(colony, hall.getID())
              || !(level.getBlockEntity(hall.getID()) instanceof com.minecolonies.core.tileentities.TileEntityRack rack)
              || !rack.getPersistentData().contains("colonyautopilot:founding_table")) { return false; }
        var stock = rack.getInventory();
        if (stock.getSlots() > 128) { return false; }
        for (int slot = 0; slot < stock.getSlots(); slot++) {
            var loaf = stock.extractItem(slot, 1, true);
            if (loaf.is(Items.BREAD)) {
                if (!SupplyAcquisitions.plain(loaf)) { return false; }
                var reserved = hall.reservedStacksExcluding(null);
                return reserved.size() <= 512 && reserved.entrySet().stream()
                    .noneMatch(e -> e.getValue() != 0 && e.getKey().getItemStack().is(Items.BREAD));
            }
        }
        return false;
    }

    static String serveReserve(IColony colony, ServerLevel level, IBuilding hall) {
        long now = level.getGameTime();
        var actor = mealCandidates(colony, level, hall, false, now)
            .filter(e -> e.getCitizenData().getJob() == null && e.getCitizenData().getWorkBuilding() == null
                && e.getCitizenData().getSaturation() < 6 && !e.getCitizenData().getCitizenDiseaseHandler().isSick()
                && !ownsMovement(e) && !hasHarvestErrand(e, now) && !hasSupplyErrand(e, now) && !hasHerdErrand(e, now)
                && !HutRecipeProcurement.onDelivery(e) && !FoundingTimber.carrying(e) && !FoundingTimber.dryCargoReturnPending(e)
                && !FoundingFarmField.carryingFieldTask(level, e) && !CitizenWoodConversion.carrying(e)
                && !CarpenterPrerequisite.carrying(e) && !e.getPersistentData().contains("colonyautopilot:pre_order_raw")
                && !e.getPersistentData().contains("colonyautopilot:food_storage_transfer")
                && HutRecipeProcurement.inReach(level, e, hall.getID())
                && ProviderMilitary.changeHold(e.getCitizenData(), MilitaryApi.CitizenOperation.ECONOMIC_WORK, null, hall.getID()) == null
                && NativeFarmerDump.allowed(colony, level, e.blockPosition())
                && e.getCitizenData().getInventory().getSlots() <= 128
                && IntStream.range(0, e.getCitizenData().getInventory().getSlots())
                    .noneMatch(i -> FoodUtils.EDIBLE.test(e.getCitizenData().getInventory().getStackInSlot(i)))
                && FoodUtils.canEat(new ItemStack(Items.BREAD), e.getCitizenData().getHomeBuilding(), null))
            .min(Comparator.comparingDouble(e -> e.getCitizenData().getSaturation())).orElse(null);
        if (actor == null) { return null; }
        return HutRecipeProcurement.foundingMealCraft(colony, level, hall, actor, new ItemStack(Items.BREAD), true, false);
    }

    static String review(IColony colony,ServerLevel level,IBuilding hall){
        if(EmergencyDirector.active(colony,EmergencyDirector.Kind.DEFENSE) || EmergencyDirector.active(colony,EmergencyDirector.Kind.MEDICAL)){return null;}
        boolean prepare=earlyField(colony,level,hall);
        long now=level.getGameTime();
        var actor=mealCandidates(colony,level,hall,prepare,now)
            .min(java.util.Comparator.<AbstractEntityCitizen>comparingInt(e->mealPriority(e.getCitizenData().getSaturation(),e.getPersistentData().getLong("colonyautopilot:last_forage_turn"),now))
                .thenComparingLong(e->lastTurn(e.getPersistentData().getLong("colonyautopilot:last_forage_turn"),now))
                .thenComparingDouble(e->e.getCitizenData().getSaturation())).orElse(null);
        if (actor == null && !prepare && provision(colony,level,hall).transition()
            && level.getBlockEntity(hall.getID()) instanceof TileEntityRack rack
            && rack.getPersistentData().contains("colonyautopilot:founding_table")) {
            // A stocked Hall can leave the next crop unplanted. Take one idle
            // founder only, never interrupt a meal, the Builder or a paid trip.
            String key = "colonyautopilot:last_replant_check";
            long since = now - rack.getPersistentData().getLong(key);
            if (since >= 400 || since < 0) {
                rack.getPersistentData().putLong(key,now);
                if (colony.getCitizenManager().getCitizens().stream().limit(512).flatMap(c -> c.getEntity().stream())
                    .anyMatch(FoundingFood::ownsMealMovement)) { return null; }
                var idle = mealCandidates(colony,level,hall,true,now)
                    .filter(e -> e.getCitizenData().getJob() == null && e.getCitizenData().getWorkBuilding() == null
                        && e.getCitizenData().getSaturation() >= 16 && !e.getCitizenData().getCitizenDiseaseHandler().isSick()
                        && !ownsMovement(e) && !FoundingGrain.holdsNewWork(level,e)
                        && !CitizenWoodConversion.carrying(e) && !CarpenterPrerequisite.carrying(e)
                        && !e.getPersistentData().contains("colonyautopilot:pre_order_raw")
                        && !e.getPersistentData().contains("colonyautopilot:food_storage_transfer")
                        && !e.getPersistentData().contains("colonyautopilot:raw_storage_transfer")
                        && FoundingGrain.canReplant(e))
                    .min(Comparator.comparingLong(e -> lastTurn(e.getPersistentData().getLong("colonyautopilot:last_forage_turn"),now)))
                    .orElse(null);
                if (idle != null) {
                    String result = FoundingGrain.replantIdle(colony,level,hall,rack,idle,null,false);
                    if (result != null) {
                        idle.getPersistentData().putLong("colonyautopilot:last_forage_turn",now);
                        remember(level,hall,result);
                        return result;
                    }
                }
            }
        }
        return reviewMeal(colony,level,hall,actor,now);
    }

    static boolean urgentMealDue(IColony colony,ServerLevel level,IBuilding hall){
        return mealCandidates(colony,level,hall,earlyField(colony,level,hall),level.getGameTime())
            .anyMatch(actor->actor.getCitizenData().getSaturation()<6);
    }

    private static java.util.stream.Stream<AbstractEntityCitizen> mealCandidates(IColony colony,ServerLevel level,
        IBuilding hall,boolean prepare,long now){
        return colony.getCitizenManager().getCitizens().stream().limit(512)
            .filter(c->!c.isChild() && !c.isPaused() && !c.isAsleep() && !WorkforceDirector.protectedEmployment(colony,c) && !CareerDirector.training(c))
            .filter(c->(prepare || c.getSaturation()<16) && (canTendFoundingPlot(level,c)
                || prepare && canPrepareFoundingFood(level,c)
                || c.getSaturation()<8 && c.getWorkBuilding() instanceof com.minecolonies.core.colony.buildings.workerbuildings.BuildingBuilder
                || foundingSpecialist(c) && c.getSaturation()<8))
            .flatMap(c->c.getEntity().stream()).filter(e->e.level()==level && e.isAlive() && !e.isPassenger() && e.getTarget()==null && !nativeResting(e))
            .filter(e->!hasWoolErrand(e,now) && !hasProspectingErrand(e,now))
            .filter(e->e.getCitizenData().getSaturation()<8 || !FoundingFarmField.carryingFieldTask(level,e))
            .filter(e->e.getCitizenData().getSaturation()<8 || !HutRecipeProcurement.onDelivery(e) && !hasHarvestErrand(e,now)
                && !hasSupplyErrand(e,now) && !FoundingTimber.carrying(e) && !FoundingTimber.dryCargoReturnPending(e))
            .filter(e->e.getCitizenData().getSaturation()<8 || !hasHerdErrand(e,now)
                || EmergencySupplies.count(hall,s->s.is(Items.BREAD))==0);
    }

   private static String reviewMeal(IColony colony, ServerLevel level, IBuilding hall, AbstractEntityCitizen actor, long now) {
      if (actor == null) {
         return null;
      }

      actor.getPersistentData().putLong("colonyautopilot:last_forage_turn", level.getGameTime());
      if (actor.getCitizenData().getSaturation() >= 16.0) {
         String recovered = HutRecipeProcurement.recoverFoodGrain(colony, level, hall, actor);
         if (recovered != null) {
            remember(level, hall, recovered);
            return recovered;
         }

         int bakingTarget = provision(colony,level,hall).breadTarget(
            constructionNeedsHay(colony) || paidFieldNeedsGrain(colony, level, hall));
         if (EmergencySupplies.count(hall, s -> s.is(Items.BREAD)) < bakingTarget && EmergencySupplies.count(hall, s -> s.is(Items.WHEAT)) >= 3) {
            String baked = HutRecipeProcurement.foundingMealCraft(colony, level, hall, actor, new ItemStack(Items.BREAD), false);
            if (baked != null) {
               remember(level, hall, baked);
               return baked;
            }
         }

         String work = FoundingGrain.work(colony, level, hall, actor);
         if (work != null) {
            remember(level, hall, work);
         }

         return work;
      } else {
         InventoryCitizen inventory = actor.getCitizenData().getInventory();

         for (int slot = 0; slot < inventory.getSlots(); slot++) {
            ItemStack stack = inventory.getStackInSlot(slot);
            if (!stack.isEmpty() && FoodUtils.canEat(stack, actor.getCitizenData().getHomeBuilding(), actor.getCitizenData().getWorkBuilding())) {
               double before = actor.getCitizenData().getSaturation();
               ItemStackUtils.consumeFood(stack, actor, null);
               if (actor.getCitizenData().getSaturation() > before) {
                  return "founding citizen ate carried food";
               }
            }
         }

         if (actor.getCitizenData().getSaturation() < 8.0
            && EmergencySupplies.count(hall, s -> s.is(Items.WHEAT)) >= 3
            && EmergencySupplies.count(hall, s -> s.is(Items.BREAD)) == 0) {
            String prepared = HutRecipeProcurement.foundingMealCraft(colony, level, hall, actor, new ItemStack(Items.BREAD), false);
            if (prepared != null) {
               remember(level, hall, prepared);
               return prepared;
            }
         }

         if (foundingSpecialist(actor.getCitizenData())) {
            String recovered = HutRecipeProcurement.recoverFoodGrain(colony, level, hall, actor);
            if (recovered != null) {
               remember(level, hall, recovered);
               return recovered;
            }

            ItemStack loaf = new ItemStack(Items.BREAD);
            if (EmergencySupplies.count(hall, s -> s.is(Items.BREAD)) > 0) {
               return HutRecipeProcurement.foundingMealCraft(colony, level, hall, actor, loaf);
            }

            AbstractEntityCitizen cook = colony.getCitizenManager()
               .getCitizens()
               .stream()
               .limit(512L)
               .filter(
                  c -> canPrepareFoundingFood(level, c)
                     && !c.isChild()
                     && !c.isPaused()
                     && !c.isAsleep()
                     && !WorkforceDirector.protectedEmployment(colony, c)
                     && !CareerDirector.training(c)
               )
               .flatMap(c -> c.getEntity().stream())
               .filter(
                  e -> e.isAlive()
                     && !e.isPassenger()
                     && e.getTarget() == null
                     && !nativeResting(e)
                     && !HutRecipeProcurement.onDelivery(e)
                     && !FoundingTimber.carrying(e)
                     && !FoundingTimber.dryCargoReturnPending(e)
                     && !hasSupplyErrand(e, now)
                     && !hasHarvestErrand(e, now)
                     && !hasHerdErrand(e, now)
                     && !hasWoolErrand(e, now)
                     && !hasProspectingErrand(e, now)
               )
               .filter(
                  e -> EmergencySupplies.count(hall, s -> s.is(Items.WHEAT)) >= 3
                     || ItemHandlerHelper.insertItemStacked(e.getCitizenData().getInventory(), new ItemStack(Items.WHEAT), true).isEmpty()
                     || IntStream.range(0, e.getCitizenData().getInventory().getSlots())
                        .anyMatch(slot -> e.getCitizenData().getInventory().getStackInSlot(slot).is(Items.WHEAT))
               )
               .min(Comparator.comparingDouble(e -> e.blockPosition().distSqr(hall.getID())))
               .orElse(null);
            if (cook != null) {
               String meal = HutRecipeProcurement.foundingMealCraft(colony, level, hall, cook, loaf, false);
               return meal == null ? FoundingGrain.work(colony, level, hall, cook) : meal;
            }

            if (!canSelfProvision(level, actor.getCitizenData())) {
               return null;
            }

            String gathered = FoundingGrain.work(colony, level, hall, actor);
            if (gathered != null) {
               remember(level, hall, gathered);
            }

            return gathered;
         } else {
            String bread = HutRecipeProcurement.foundingMealCraft(colony, level, hall, actor, new ItemStack(Items.BREAD));
            if (bread != null) {
               return bread;
            }

            BlockPos berry = ripeBush(colony, level, hall.getID(), actor);
            if (berry == null) {
               String field = FoundingGrain.work(colony, level, hall, actor);
               if (field != null) {
                  remember(level, hall, field);
                  return field;
               }

               String fish = wildFish(colony, level, hall, actor);
               if (fish != null) {
                  return fish;
               }

               remember(level, hall, FoundingGrain.status(level, hall));
               return null;
            } else if (!FoundingTimber.approach(level, actor, berry)) {
               FoundingFood.ForageTrip tripGoal = actor.goalSelector
                  .getAvailableGoals()
                  .stream()
                  .map(g -> g.getGoal())
                  .filter(FoundingFood.ForageTrip.class::isInstance)
                  .map(FoundingFood.ForageTrip.class::cast)
                  .findFirst()
                  .orElse(null);
               if (tripGoal == null) {
                  tripGoal = new FoundingFood.ForageTrip(actor);
                  actor.goalSelector.addGoal(0, tripGoal);
               }

               tripGoal.offer(berry, hall.getID(), level.getGameTime());
               String trip = "citizen #"
                  + actor.getCitizenData().getId()
                  + " walking from "
                  + actor.blockPosition().toShortString()
                  + " to ripe berries at "
                  + berry.toShortString();
               remember(level, hall, trip);
               return trip;
            } else {
               return harvest(colony, level, hall, actor, berry);
            }
         }
      }
   }

   static boolean canSelfProvision(ServerLevel level, ICitizenData citizen) {
      IColony colony = citizen.getColony();
      if (colony != null && foundingSpecialist(citizen) && !(citizen.getSaturation() >= 8.0) && HutRecipeProcurement.withoutWarehouse(colony)) {
         ITownHall hall = (ITownHall)colony.getServerBuildingManager().getTownHall();
         return hall != null
            && level.isLoaded(hall.getID())
            && !DashboardSiteSettings.protectedBuilding(colony, hall.getID())
            && level.getBlockEntity(hall.getID()) instanceof TileEntityRack rack
            && rack.getPersistentData().contains("colonyautopilot:founding_table")
            && colony.getServerBuildingManager()
               .getBuildings()
               .values()
               .stream()
               .filter(AdaptiveDevelopment::staffedFoodSource)
               .filter(building -> !(building instanceof BuildingFarmer farm && !FoundingFieldSite.foodReady(level, farm)))
               .allMatch(building -> building == citizen.getWorkBuilding());
      } else {
         return false;
      }
   }

    static boolean canPrepareFoundingFood(ServerLevel level,com.minecolonies.api.colony.ICitizenData citizen){
        if(canTendFoundingPlot(level,citizen)){return true;}
        if(citizen.getWorkBuilding() instanceof com.minecolonies.core.colony.buildings.workerbuildings.BuildingBuilder builder
            && !DashboardSiteSettings.protectedBuilding(builder.getColony(),builder.getID())){
            return !builder.hasWorkOrder() || citizen.getJob() instanceof com.minecolonies.core.colony.jobs.JobBuilder job
                && job.getWorkerAI()!=null && job.getWorkerAI().getState()==com.minecolonies.api.entity.ai.statemachine.states.AIWorkerState.NEEDS_ITEM;
        }
        return false;
    }

    static int mealPriority(double saturation,long recorded,long now){
        // A blocked starving citizen must not monopolize every food review while
        // the other founders still need a turn to harvest and cook the next meal.
        return saturation<6 && lastTurn(recorded,now)<=now-160?0:1;
    }

    static long lastTurn(long recorded,long now){
        return recorded>now ? Long.MIN_VALUE : recorded;
    }

    static FoundingProvision provision(IColony colony, ServerLevel level, IBuilding hall){
        int people=colony.getCitizenManager().getCurrentCitizenCount();
        var sites=colony.getServerBuildingManager().getBuildings().values();
        if(people!=4 || hall==null || hall.getBuildingLevel()!=0 || sites.size()>512
              || !HutRecipeProcurement.withoutWarehouse(colony)){
            return FoundingProvision.observe(people,false,false,false);
        }
        boolean shelter=sites.stream().anyMatch(hut->!hut.isDeconstructed() && level.isLoaded(hut.getID())
            && hut.getBuildingType().getBuildingBlock()==com.minecolonies.api.blocks.ModBlocks.blockHutTavern);
        boolean fed=sites.stream().filter(AdaptiveDevelopment::staffedFoodSource)
            .anyMatch(hut->!(hut instanceof BuildingFarmer farm) || FoundingFieldSite.foodReady(level,farm));
        return FoundingProvision.observe(people,true,shelter,fed);
    }

    // Only defer a non-urgent collection for a hungrier adult who can eat
    // this bread here now. A distant or blocked citizen cannot lock the rack.
    static boolean yieldLoaf(IColony colony, ServerLevel level, IBuilding hall, AbstractEntityCitizen actor) {
        double saturation = actor.getCitizenData().getSaturation();
        if (saturation < 10) { return false; }
        var plan = provision(colony,level,hall);
        if (!plan.transition()) { return false; }
        int stock = EmergencySupplies.count(hall, stack -> stack.is(Items.BREAD));
        if (stock <= 0 || stock >= plan.population()) { return false; }
        long hungry = mealCandidates(colony,level,hall,false,level.getGameTime())
            .filter(other -> other != actor && other.getCitizenData().getSaturation() < 8
                && HutRecipeProcurement.inReach(level,other,hall.getID())
                && ProviderMilitary.changeHold(other.getCitizenData(), MilitaryApi.CitizenOperation.ECONOMIC_WORK, null, hall.getID()) == null
                && FoodUtils.canEat(new ItemStack(Items.BREAD), other.getCitizenData().getHomeBuilding(), other.getCitizenData().getWorkBuilding())
                && IntStream.range(0,other.getCitizenData().getInventory().getSlots())
                    .noneMatch(slot -> FoodUtils.EDIBLE.test(other.getCitizenData().getInventory().getStackInSlot(slot))))
            .limit(stock).count();
        return plan.yieldLoaf(saturation,stock,hungry);
    }

    static String provisionStatus(IColony colony){
        var hall=colony.getServerBuildingManager().getTownHall();
        if(!(colony.getWorld() instanceof ServerLevel level) || hall==null || !level.isLoaded(hall.getID())
              || !AutopilotConfig.hutProcurement(colony) || DashboardSiteSettings.protectedBuilding(colony,hall.getID())
              || !(level.getBlockEntity(hall.getID()) instanceof com.minecolonies.core.tileentities.TileEntityRack rack)
              || !rack.getPersistentData().contains("colonyautopilot:founding_table")){return "";}
        var plan=provision(colony,level,hall);
        return plan.transition()?plan.describe(EmergencySupplies.count(hall,s->s.is(Items.BREAD)),
            EmergencySupplies.count(hall,s->s.is(Items.WHEAT)),constructionNeedsHay(colony) || paidFieldNeedsGrain(colony,level,hall)):"";
    }

    static boolean earlyField(IColony colony,ServerLevel level,IBuilding hall){
        if(hall==null || hall.getBuildingLevel()>0 && colony.getServerBuildingManager().getBuildings().values().stream().filter(AdaptiveDevelopment::staffedFoodSource)
            .anyMatch(hut->!(hut instanceof com.minecolonies.core.colony.buildings.workerbuildings.BuildingFarmer farm) || FoundingFieldSite.foodReady(level,farm)) || !(level.getBlockEntity(hall.getID()) instanceof com.minecolonies.core.tileentities.TileEntityRack rack)
            || !rack.getPersistentData().contains("colonyautopilot:founding_table")){return false;}
        int wheat=0,loaves=0;
        var inv=rack.getInventory();
        for(int i=0;i<inv.getSlots();i++){
            var item=inv.getStackInSlot(i);
            if(item.is(Items.WHEAT)){wheat+=item.getCount();}
            else if(item.is(Items.BREAD)){loaves+=item.getCount();}
        }
        return provision(colony,level,hall).tend(loaves,wheat,wheat<9
            && (constructionNeedsHay(colony) || paidFieldNeedsGrain(colony,level,hall)));
    }

    private static boolean constructionNeedsHay(IColony colony){
        return colony.getServerBuildingManager().getBuildings().values().stream()
            .filter(com.minecolonies.core.colony.buildings.workerbuildings.BuildingBuilder.class::isInstance)
            .map(com.minecolonies.core.colony.buildings.workerbuildings.BuildingBuilder.class::cast)
            .filter(builder->!builder.getAllAssignedCitizen().isEmpty() && builder.getWorkOrder()!=null)
            .flatMap(builder->builder.getNeededResources().values().stream())
            .anyMatch(resource->resource.getItemStack().is(Items.HAY_BLOCK) && resource.getAmount()>resource.getAvailable()+resource.getAmountInDelivery());
    }

    private static boolean paidFieldNeedsGrain(IColony colony,ServerLevel level,IBuilding hall){
        if(!AutopilotConfig.live(colony,AutopilotConfig.FOUNDING_PAID_FIELD) || !HutRecipeProcurement.withoutWarehouse(colony)){return false;}
        return colony.getServerBuildingManager().getBuildings().values().stream().anyMatch(b->b instanceof com.minecolonies.core.colony.buildings.workerbuildings.BuildingFarmer farm
            && farm.getBuildingLevel()>0 && !farm.getAllAssignedCitizen().isEmpty() && level.isLoaded(farm.getID())
            && FoodCommissioning.configuredFields(level,farm).isEmpty())
            && HutRecipeProcurement.fieldNeedsLocalLeather(colony,level,hall,new ItemStack(com.minecolonies.api.blocks.ModBlocks.blockScarecrow));
    }

    private static String harvest(IColony colony,ServerLevel level,IBuilding hall,AbstractEntityCitizen actor,BlockPos berry){
        var inventory=actor.getCitizenData().getInventory();
        var owner=HutPlacement.owner(colony,level);
        var area=new AABB(berry).inflate(1);
        var old=level.getEntitiesOfClass(ItemEntity.class,area).stream().map(ItemEntity::getId).collect(java.util.stream.Collectors.toSet());
        var previous=owner.getMainHandItem();
        try{
            owner.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);
            owner.gameMode.useItemOn(owner,level,ItemStack.EMPTY,InteractionHand.MAIN_HAND,
                new BlockHitResult(Vec3.atCenterOf(berry),Direction.UP,berry,false));
        }finally{owner.setItemInHand(InteractionHand.MAIN_HAND,previous);}
        int collected=0;
        for(var drop:level.getEntitiesOfClass(ItemEntity.class,area)){
            if(old.contains(drop.getId()) || !drop.getItem().is(Items.SWEET_BERRIES)){continue;}
            var remainder=ItemHandlerHelper.insertItemStacked(inventory,drop.getItem().copy(),false);
            collected+=drop.getItem().getCount()-remainder.getCount();
            if(remainder.isEmpty()){drop.discard();}else{drop.setItem(remainder);}
        }
        if(collected==0){remember(level,hall,"berry harvest yielded no collectible food at "+berry.toShortString());return null;}
        actor.swing(InteractionHand.MAIN_HAND);
        remember(level,hall,"citizen #"+actor.getCitizenData().getId()+" harvested "+collected+" berries");
        return "founding citizen gathered "+collected+" berries";
    }

    static boolean approachFoundingTask(ServerLevel level,AbstractEntityCitizen actor,BlockPos target){
        if(FoundingTimber.approach(level,actor,target)){return true;}
        walkToTask(level,actor,target);
        return false;
    }

    static boolean approachFieldTask(ServerLevel level,AbstractEntityCitizen actor,BlockPos target,IBuilding farm){
        if(!FoundingFarmField.mayContinueTask(level,actor,farm)){return false;}
        if(FoundingTimber.approach(level,actor,target)){return true;}
        taskGoal(level,actor,target).fieldWorkplace=farm;
        return false;
    }

    static boolean approachSupplyRack(ServerLevel level,AbstractEntityCitizen actor,BlockPos rack){
        if(WorkstationWalk.approach(level,actor,rack)){return true;}
        var trip=taskGoal(level,actor,rack);
        trip.rackPickup=true;
        // Rack access may require walking around the completed hut. The straight-line
        // harvesting deadline can expire before a native citizen rounds that wall.
        trip.expires=level.getGameTime()+Math.clamp(400L+96L*actor.blockPosition().distManhattan(rack),1200L,4800L);
        return false;
    }

    static void walkForMeal(ServerLevel level,AbstractEntityCitizen actor,BlockPos target,BlockPos hall,boolean exact,boolean bakeForHall){
        var goal=taskGoal(level,actor,target);
        goal.exact=exact;
        goal.mealTrip=true;
        goal.bakeForHall=bakeForHall;
        goal.hallPos=hall;
    }

    static void continueBaking(ServerLevel level,AbstractEntityCitizen actor,BlockPos stand,IBuilding hall){
        if(!canPrepareFoundingFood(level,actor.getCitizenData()) || actor.getCitizenData().getSaturation()<8
            || EmergencySupplies.count(hall,s->s.is(Items.WHEAT))<3
            || EmergencySupplies.count(hall,s->s.is(Items.BREAD))>=Math.clamp(hall.getColony().getCitizenManager().getCurrentCitizenCount(),2,8)){return;}
        var goal=taskGoal(level,actor,stand);
        goal.exact=true;
        goal.mealTrip=true;
        goal.bakeForHall=true;
        goal.hallPos=hall.getID();
        goal.nextHarvest=level.getGameTime()+20;
    }

    static void walkToStand(ServerLevel level,AbstractEntityCitizen actor,BlockPos stand){
        taskGoal(level,actor,stand).exact=true;
    }

    static void walkToProspectingStand(ServerLevel level,AbstractEntityCitizen actor,BlockPos stand,BlockPos hall){
        var trip=taskGoal(level,actor,stand);
        trip.exact=true;
        trip.prospectingHall=hall.immutable();
        trip.prospectingPurpose=ProspectingPurpose.ACCEPTED_RETURN;
    }

    static void walkToProspectingWorkStand(ServerLevel level,AbstractEntityCitizen actor,BlockPos stand,BlockPos hall){
        var trip=taskGoal(level,actor,stand);
        trip.exact=true;
        trip.prospectingHall=hall.immutable();
        trip.prospectingPurpose=ProspectingPurpose.UNPAID_WORK;
    }

    static void walkToProspectingHall(ServerLevel level,AbstractEntityCitizen actor,BlockPos hall){
        var trip=taskGoal(level,actor,hall);
        trip.prospectingHall=hall.immutable();
        trip.prospectingPurpose=ProspectingPurpose.ACCEPTED_RETURN;
    }

    static void walkToDryTask(ServerLevel level,AbstractEntityCitizen actor,BlockPos target){
        var goal=taskGoal(level,actor,target);goal.dryTrip=true;
        actor.getNavigation().stop();actor.getMoveControl().setWantedPosition(actor.getX(),actor.getY(),actor.getZ(),0);
    }

    static void walkForGrain(ServerLevel level,AbstractEntityCitizen actor,FoundingGrain.Journey journey){
        var goal=taskGoal(level,actor,journey.target());
        goal.grainTrip=true;goal.grainJourney=journey;goal.hallPos=journey.hall();goal.exact=journey.exact();
        if(journey.task()==FoundingGrain.GrainTask.REVIEW){goal.nextHarvest=level.getGameTime()+10;}
        actor.getNavigation().stop();actor.getMoveControl().setWantedPosition(actor.getX(),actor.getY(),actor.getZ(),0);
    }

    static void allowOwnToolTrip(AbstractEntityCitizen actor,IBuilding hall,com.minecolonies.api.colony.requestsystem.request.IRequest<?> request){
        for(var entry:actor.goalSelector.getAvailableGoals()){
            if(entry.getGoal() instanceof ForageTrip trip && trip.travelOnly && !trip.grainTrip && !trip.mealTrip && trip.raw==null
                && trip.bush!=null && (trip.bush.distSqr(hall.getID())<=25 || hall.getColony().getServerBuildingManager().getBuildings().values().stream()
                    .anyMatch(building->building.getID().equals(trip.bush) || building.getContainers().contains(trip.bush)))){
                trip.rackPickup=false;
                trip.ownTool=request;
                trip.toolWorkplace=actor.getCitizenData().getWorkBuilding();
                trip.ownGuardTool=trip.toolWorkplace instanceof com.minecolonies.core.colony.buildings.workerbuildings.BuildingGuardTower
                    && actor.level() instanceof ServerLevel level?HutRecipeProcurement.guardToolTrip(level,actor,request):null;
                if(trip.toolWorkplace instanceof com.minecolonies.core.colony.buildings.workerbuildings.BuildingGuardTower
                    && trip.ownGuardTool==null){trip.bush=null;trip.ownTool=null;}
            }
        }
    }

    static void walkToTask(ServerLevel level,AbstractEntityCitizen actor,BlockPos target){
        taskGoal(level,actor,target);
    }

    static boolean hasHerdErrand(AbstractEntityCitizen actor,long now){
        return actor.goalSelector.getAvailableGoals().stream().anyMatch(entry->entry.getGoal() instanceof ForageTrip trip
            && trip.herdTrip && trip.bush!=null && trip.expires>=now);
    }

    static boolean hasWoolErrand(AbstractEntityCitizen actor,long now){
        for(var entry:actor.goalSelector.getAvailableGoals()){
            if(entry.getGoal() instanceof ForageTrip trip && trip.woolTrip!=null){
                if(trip.expires>=now && trip.canUse()){return true;}
                trip.releaseWool();
            }
        }
        return false;
    }

    static boolean hasProspectingErrand(AbstractEntityCitizen actor,long now){
        if(FoundingTimber.carrying(actor) || !(actor.level() instanceof ServerLevel level)){return false;}
        var person=actor.getCitizenData();var colony=person==null?null:person.getColony();
        var hall=colony==null?null:colony.getServerBuildingManager().getTownHall();
        return hall!=null && FoundingProspecting.current(level,actor,hall.getID());
    }

    static boolean hasHarvestErrand(AbstractEntityCitizen actor,long now){
        return actor.goalSelector.getAvailableGoals().stream().anyMatch(entry->entry.getGoal() instanceof ForageTrip trip
            && trip.bush!=null && trip.expires>=now && (trip.raw!=null && trip.timberActivityCurrent()
                || (trip.grainJourney!=null || trip.dryTrip) && trip.canUse()));
    }

    static boolean hasSupplyErrand(AbstractEntityCitizen actor,long now){
        return actor.goalSelector.getAvailableGoals().stream().anyMatch(entry->entry.getGoal() instanceof ForageTrip trip
            && trip.rackPickup && trip.bush!=null && trip.expires>=now);
    }

    public static boolean ownsMovement(AbstractEntityCitizen actor){
        return actor!=null && actor.goalSelector.getAvailableGoals().stream()
            .anyMatch(entry->entry.getGoal() instanceof ForageTrip trip && trip.bush!=null && trip.canUse());
    }

    public static boolean ownsMealMovement(AbstractEntityCitizen actor){
        return actor!=null && actor.goalSelector.getAvailableGoals().stream()
            .anyMatch(entry->entry.getGoal() instanceof ForageTrip trip && trip.bush!=null
                && (trip.mealTrip || trip.grainTrip || trip.foodSupplyTrip || !trip.travelOnly
                    || trip.travelOnly && FoundingTimber.cargo(actor).is(Items.WHEAT)
                        && actor.getCitizenData()!=null && actor.getCitizenData().getColony()!=null
                        && actor.getCitizenData().getColony().getServerBuildingManager().getTownHall()!=null
                        && trip.bush.equals(actor.getCitizenData().getColony().getServerBuildingManager().getTownHall().getID()))
                && trip.canUse());
    }

    static void markMealSupplyTrip(AbstractEntityCitizen actor){
        for(var entry:actor.goalSelector.getAvailableGoals()){
            if(entry.getGoal() instanceof ForageTrip trip && trip.rackPickup && trip.bush!=null){trip.foodSupplyTrip=true;}
        }
    }

    static void walkForHerd(ServerLevel level,AbstractEntityCitizen actor,BlockPos target,BlockPos hall){
        var goal=taskGoal(level,actor,target);
        goal.herdTrip=true;
        goal.hallPos=hall;
    }

    static void leadHerd(ServerLevel level,AbstractEntityCitizen actor,BlockPos meeting,BlockPos hall,
        net.minecraft.world.entity.animal.Cow cow,net.minecraft.world.entity.animal.Cow mate){
        var goal=taskGoal(level,actor,meeting);
        goal.herdTrip=true;
        goal.hallPos=hall;
        goal.leadingCow=cow;
        goal.leadingMate=mate;
    }

    static void markReplant(AbstractEntityCitizen actor, BlockPos soil) {
        for (var entry : actor.goalSelector.getAvailableGoals()) {
            if (entry.getGoal() instanceof ForageTrip trip && trip.grainTrip && trip.bush != null) {
                trip.replantSoil = soil.immutable();
            }
        }
    }

    static void continueHarvest(ServerLevel level,AbstractEntityCitizen actor,IBuilding hall,BlockPos harvested){
        if(FoundingGrain.continueDryHarvest(level,actor,hall,harvested)){return;}
        var goal=taskGoal(level,actor,harvested);
        goal.grainTrip=true;
        goal.hallPos=hall.getID();
        goal.nextHarvest=level.getGameTime()+10;
    }

    static boolean approachGrainTask(ServerLevel level,AbstractEntityCitizen actor,BlockPos target){
        var dry=FoundingGrain.approachDryGrain(level,actor,target);
        if(dry!=null){return dry;}
        if(FoundingTimber.approach(level,actor,target)){return true;}
        var hall=actor.getCitizenData().getColony().getServerBuildingManager().getTownHall();
        if(hall!=null){
            var goal=taskGoal(level,actor,target);
            goal.grainTrip=true;
            goal.hallPos=hall.getID();
        }
        return false;
    }

    static void walkToEntity(ServerLevel level,AbstractEntityCitizen actor,net.minecraft.world.entity.LivingEntity target){
        var goal=taskGoal(level,actor,target.blockPosition());
        goal.interactionTarget=target;
        goal.exact=true;
    }

    static void walkForWool(ServerLevel level,AbstractEntityCitizen actor,FoundingWool.Trip trip){
        var goal=taskGoal(level,actor,trip.sheep().blockPosition());
        goal.interactionTarget=trip.sheep();
        goal.woolTrip=trip;
        goal.hallPos=trip.hall().getID();
        goal.exact=true;
    }

    static void walkToSupply(ServerLevel level,AbstractEntityCitizen actor,BlockPos target,BlockPos store,FoundingTimber.Raw raw,ItemStack wanted){
        var goal=taskGoal(level,actor,target);
        goal.raw=raw;
        goal.wanted=wanted.copy();
        goal.hallPos=store;
        if(FoundingTimber.dryGathering(raw)){
            actor.getNavigation().stop();actor.getMoveControl().setWantedPosition(actor.getX(),actor.getY(),actor.getZ(),0);
        }
    }

    static void afterSupplyGather(ServerLevel level,AbstractEntityCitizen actor,BlockPos store,FoundingTimber.Raw raw,
        ItemStack wanted,java.util.function.Consumer<String> completion){
        if(actor.level()!=level){return;}
        for(var entry:actor.goalSelector.getAvailableGoals()){
            if(entry.getGoal() instanceof ForageTrip trip && trip.raw==raw && trip.travelOnly && !trip.dryTrip
                && trip.bush!=null && trip.expires>=level.getGameTime() && store.equals(trip.hallPos)
                && ItemStack.isSameItemSameComponents(trip.wanted,wanted)){
                trip.supplyGatherCompletion=completion;
                return;
            }
        }
    }

   private static FoundingFood.ForageTrip taskGoal(ServerLevel level, AbstractEntityCitizen actor, BlockPos target) {
      FoundingFood.ForageTrip goal = actor.goalSelector
         .getAvailableGoals()
         .stream()
         .map(g -> g.getGoal())
         .filter(FoundingFood.ForageTrip.class::isInstance)
         .map(FoundingFood.ForageTrip.class::cast)
         .findFirst()
         .orElse(null);
      if (goal == null) {
         goal = new FoundingFood.ForageTrip(actor);
         actor.goalSelector.addGoal(0, goal);
      }

      goal.bush = target.immutable();
      goal.travelOnly = true;
      goal.exact = false;
      goal.ownTool = null;
      goal.ownGuardTool = null;
      goal.fieldWorkplace = null;
      goal.herdTrip = false;
      goal.leadingCow = goal.leadingMate = null;
      goal.interactionTarget = null;
      goal.woolTrip = null;
      goal.prospectingHall = null;
      goal.prospectingPurpose = null;
      goal.prospectingArrivalUntil = 0L;
      goal.dryTrip = false;
      goal.grainJourney = null;
      goal.rackPickup = false;
      goal.foodSupplyTrip = false;
      goal.arrivedAtRack = 0L;
      goal.mealTrip = false;
      goal.grainTrip = false;
      goal.replantSoil = null;
      goal.nextHarvest = 0L;
      goal.raw = null;
      goal.supplyGatherCompletion = null;
      int distance = actor.blockPosition().distManhattan(target);
      goal.expires = level.getGameTime() + Math.clamp(160L + 32L * distance, 240L, 2400L);
      return goal;
   }

    private static String wildFish(IColony colony,ServerLevel level,IBuilding hall,AbstractEntityCitizen actor){
        var zones=ProtectedZones.footprintsFor(colony);
        var fish=level.getEntitiesOfClass(net.minecraft.world.entity.animal.AbstractFish.class,
            new AABB(hall.getID()).inflate(40,8,40),f->f.isAlive() && !f.fromBucket() && !f.hasCustomName()
                && (f instanceof net.minecraft.world.entity.animal.Cod || f instanceof net.minecraft.world.entity.animal.Salmon)
                && DistrictPlanning.claimedAnchor(colony,level,f.blockPosition())
                && zones.stream().noneMatch(p->p.intersects(f.getBlockX(),f.getBlockZ(),f.getBlockX(),f.getBlockZ()))
                && colony.getServerBuildingManager().getBuildings().values().stream().noneMatch(b->b.isInBuilding(f.blockPosition())))
            .stream().min(java.util.Comparator.comparingDouble(actor::distanceToSqr)).orElse(null);
        if(fish==null || !level.mayInteract(HutPlacement.owner(colony,level),fish.blockPosition())){return null;}
        if(!approachFoundingTask(level,actor,fish.blockPosition())){return "founding citizen approaching wild fish";}
        if(actor.distanceToSqr(fish)>12 || !actor.hasLineOfSight(fish)){return null;}
        if(net.neoforged.neoforge.common.NeoForge.EVENT_BUS.post(new net.neoforged.neoforge.event.entity.player.AttackEntityEvent(HutPlacement.owner(colony,level),fish)).isCanceled()){return null;}
        var area=fish.getBoundingBox().inflate(1.5);
        var existing=level.getEntitiesOfClass(ItemEntity.class,area).stream().map(ItemEntity::getUUID).collect(java.util.stream.Collectors.toSet());
        var attack=net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_DAMAGE;
        float strength=actor.getAttributes().hasAttribute(attack)?(float)actor.getAttributeValue(attack):1;
        if(!fish.hurt(level.damageSources().mobAttack(actor),strength)){return null;}
        actor.swing(InteractionHand.MAIN_HAND);
        for(var drop:level.getEntitiesOfClass(ItemEntity.class,area)){
            if(existing.contains(drop.getUUID()) || !(drop.getItem().is(Items.COD) || drop.getItem().is(Items.SALMON))){continue;}
            var rest=ItemHandlerHelper.insertItemStacked(actor.getCitizenData().getInventory(),drop.getItem().copy(),false);
            if(rest.isEmpty()){drop.discard();}else{drop.setItem(rest);}
        }
        remember(level,hall,"citizen #"+actor.getCitizenData().getId()+" caught or struck a wild fish");
        return "founding citizen fishing in reach of shore";
    }

    private static BlockPos ripeBush(IColony colony,ServerLevel level,BlockPos hall,AbstractEntityCitizen actor){
        var zones=ProtectedZones.footprintsFor(colony);
        var owner=HutPlacement.owner(colony,level);
        double nearest=Double.MAX_VALUE;
        BlockPos best=null;
        for(int x=hall.getX()-12;x<=hall.getX()+12;x++){
            for(int z=hall.getZ()-12;z<=hall.getZ()+12;z++){
                if(!level.hasChunk(x>>4,z>>4)){continue;}
                var pos=new BlockPos(x,level.getHeight(Heightmap.Types.WORLD_SURFACE,x,z)-1,z);
                var state=level.getBlockState(pos);
                if(!state.is(Blocks.SWEET_BERRY_BUSH) || state.getValue(SweetBerryBushBlock.AGE)<2
                    || !DistrictPlanning.claimedAnchor(colony,level,pos) || !level.mayInteract(owner,pos)
                    || zones.stream().anyMatch(p->p.intersects(pos.getX(),pos.getZ(),pos.getX(),pos.getZ()))
                    || colony.getServerBuildingManager().getBuildings().values().stream().anyMatch(b->b.isInBuilding(pos))){continue;}
                double distance=actor.blockPosition().distSqr(pos);
                if(distance<nearest){nearest=distance;best=pos;}
            }
        }
        return best;
    }

   private static final class ForageTrip extends Goal {
      private final AbstractEntityCitizen actor;
      private BlockPos bush;
      private BlockPos hallPos;
      private long expires;
      private long nextHarvest;
      private boolean travelOnly;
      private boolean grainTrip;
      private BlockPos replantSoil;
      private boolean exact;
      private boolean mealTrip;
      private boolean bakeForHall;
      private boolean herdTrip;
      private Cow leadingCow;
      private Cow leadingMate;
      private LivingEntity interactionTarget;
      private FoundingWool.Trip woolTrip;
      private BlockPos prospectingHall;
      private FoundingFood.ProspectingPurpose prospectingPurpose;
      private long prospectingArrivalUntil;
      private boolean rackPickup;
      private boolean foodSupplyTrip;
      private boolean dryTrip;
      private FoundingGrain.Journey grainJourney;
      private long arrivedAtRack;
      private IRequest<?> ownTool;
      private HutRecipeProcurement.GuardToolTrip ownGuardTool;
      private IBuilding toolWorkplace;
      private IBuilding fieldWorkplace;
      private FoundingTimber.Raw raw;
      private ItemStack wanted = ItemStack.EMPTY;
      private Consumer<String> supplyGatherCompletion;

        ForageTrip(AbstractEntityCitizen actor){
            this.actor=actor;
            setFlags(java.util.EnumSet.of(Flag.MOVE));
        }

      void offer(BlockPos bush, BlockPos hall, long now) {
         this.leadingCow = this.leadingMate = null;
         this.interactionTarget = null;
         this.woolTrip = null;
         this.prospectingHall = null;
         this.prospectingPurpose = null;
         this.prospectingArrivalUntil = 0L;
         this.dryTrip = false;
         this.grainJourney = null;
         this.ownTool = null;
         this.ownGuardTool = null;
         this.fieldWorkplace = null;
         this.herdTrip = false;
         this.rackPickup = false;
         this.foodSupplyTrip = false;
         this.travelOnly = false;
         this.exact = false;
         this.mealTrip = false;
         this.grainTrip = false;
         this.raw = null;
         this.supplyGatherCompletion = null;
         this.bush = bush;
         this.hallPos = hall;
         this.expires = now + 240L;
      }

      public boolean canUse() {
         if (this.supplyGatherCompletion != null && (this.raw == null || this.bush == null || this.actor.level().getGameTime() > this.expires)) {
            this.supplyGatherCompletion = null;
         }

         if (this.woolTrip == null
            || this.bush != null
               && this.actor.level() instanceof ServerLevel level
               && level.getGameTime() <= this.expires
               && FoundingWool.current(level, this.actor, this.woolTrip)) {
            if (this.prospectingHall == null
               || this.actor.level() instanceof ServerLevel level
                  && (
                     this.prospectingArrivalUntil > 0L
                        ? this.prospectingPurpose == FoundingFood.ProspectingPurpose.UNPAID_WORK
                           && FoundingProspecting.unpaidArrivalLease(level, this.actor, this.prospectingHall, this.bush) == this.prospectingArrivalUntil
                        : FoundingProspecting.current(level, this.actor, this.prospectingHall)
                  )) {
               if (this.grainJourney == null || this.actor.level() instanceof ServerLevel level && FoundingGrain.current(level, this.actor, this.grainJourney)) {
                  if (this.raw != FoundingTimber.Raw.SURFACE_SOIL
                     || this.actor.level() instanceof ServerLevel level && HutRecipeProcurement.preOrderSoilCurrent(level, this.actor, this.hallPos)) {
                     if (this.dryTrip && !FoundingTimber.dryCargo(this.actor, this.bush)) {
                        this.releaseDryGoal();
                        return false;
                     }

                     long until = this.prospectingArrivalUntil > 0L ? this.prospectingArrivalUntil : this.expires;
                     if (this.bush == null
                        || !(
                           this.actor.level() instanceof ServerLevel level
                              && level.getGameTime() <= until
                              && this.actor.getTarget() == null
                              && !this.actor.isPassenger()
                        )) {
                        return false;
                     }

                     if (!this.timberActivityCurrent()) {
                        return false;
                     }

                     if (this.interactionTarget == null || this.interactionTarget.isAlive() && this.interactionTarget.level() == level) {
                        ICitizenData citizen = this.actor.getCitizenData();
                        if (citizen == null
                           || citizen.isChild()
                           || citizen.isPaused()
                           || citizen.isAsleep()
                           || citizen.getSaturation() >= 16.0 && !this.travelOnly) {
                           return false;
                        } else if (FoundingFood.nativeResting(this.actor)) {
                           return false;
                        } else if (ProviderMilitary.changeHold(citizen, MilitaryApi.CitizenOperation.ECONOMIC_WORK, null, this.bush) != null) {
                           return false;
                        } else if (this.ownGuardTool != null && !HutRecipeProcurement.guardToolTripCurrent(level, this.actor, this.ownGuardTool)) {
                           this.bush = null;
                           return false;
                        } else if (this.fieldWorkplace != null && !FoundingFarmField.mayContinueTask(level, this.actor, this.fieldWorkplace)) {
                           this.bush = null;
                           return false;
                        } else if (!this.builderTripStillNeeded(level, citizen)) {
                           this.bush = null;
                           return false;
                        } else {
                           IColony colony = citizen.getColony();
                           return colony != null
                              && AutopilotConfig.hutProcurement(colony)
                              && AutopilotConfig.live(colony, AutopilotConfig.GROWTH_ENABLED)
                              && GovernorSettings.mode(colony) == GovernorSettings.Mode.AUTO
                              && GovernorSettings.permits(colony, StrategicPolicy.Category.SPENDING)
                              && (
                                 this.fieldWorkplace != null
                                    || FoundingFood.canTendFoundingPlot(level, citizen)
                                    || citizen.getWorkBuilding() instanceof BuildingBuilder
                                    || this.travelOnly
                                       && FoundingTimber.carrying(this.actor)
                                       && colony.getServerBuildingManager().getTownHall() != null
                                       && ((ITownHall)colony.getServerBuildingManager().getTownHall()).getID().equals(this.bush)
                                    || this.travelOnly && HutRecipeProcurement.preOrderPaidReturn(this.actor, this.bush)
                                    || this.travelOnly
                                       && this.ownTool != null
                                       && this.toolWorkplace == citizen.getWorkBuilding()
                                       && citizen.getJob() != null
                                       && citizen.getSaturation() >= 8.0
                                       && ToolIncidents.blocking(citizen, this.ownTool)
                                    || this.travelOnly && this.grainTrip && FoundingFood.canSelfProvision(level, citizen)
                                    || this.travelOnly
                                       && FoundingFood.foundingSpecialist(citizen)
                                       && citizen.getSaturation() < 8.0
                                       && colony.getServerBuildingManager().getTownHall() != null
                                       && (
                                          ((ITownHall)colony.getServerBuildingManager().getTownHall()).getID().equals(this.bush)
                                             || this.mealTrip
                                                && this.hallPos != null
                                                && this.hallPos.equals(((ITownHall)colony.getServerBuildingManager().getTownHall()).getID())
                                       )
                              )
                              && !WorkforceDirector.protectedEmployment(colony, citizen)
                              && !CareerDirector.training(citizen)
                              && !EmergencyDirector.active(colony, EmergencyDirector.Kind.DEFENSE)
                              && !EmergencyDirector.active(colony, EmergencyDirector.Kind.MEDICAL);
                        }
                     } else {
                        this.interactionTarget = null;
                        this.bush = null;
                        return false;
                     }
                  } else {
                     this.releaseDryGoal();
                     return false;
                  }
               } else {
                  this.releaseDryGoal();
                  return false;
               }
            } else {
               this.prospectingHall = null;
               this.prospectingPurpose = null;
               this.prospectingArrivalUntil = 0L;
               this.bush = null;
               return false;
            }
         } else {
            this.releaseWool();
            return false;
         }
      }

        private boolean timberActivityCurrent(){
            if(raw!=FoundingTimber.Raw.TIMBER || bush==null || FoundingTimber.carrying(actor)){return true;}
            if(actor.level() instanceof ServerLevel level && WorkstationWalk.entityActive(level,actor.blockPosition())
                && WorkstationWalk.entityActive(level,bush)){return true;}
            // Only this unpaid timber intent is withdrawn. Paid Hall returns
            // use raw=null and keep their original owner and physical cargo.
            bush=null;raw=null;supplyGatherCompletion=null;
            FoundingTimber.releaseGatheringTrip(actor);
            actor.getNavigation().stop();actor.getMoveControl().setWantedPosition(actor.getX(),actor.getY(),actor.getZ(),0);
            return false;
        }

        private boolean builderTripStillNeeded(ServerLevel level,com.minecolonies.api.colony.ICitizenData citizen){
            if(!(citizen.getWorkBuilding() instanceof com.minecolonies.core.colony.buildings.workerbuildings.BuildingBuilder builder)
                || !builder.hasWorkOrder()){return true;}
            return citizen.getSaturation()<8 || canPrepareFoundingFood(level,citizen)
                || travelOnly && (HutRecipeProcurement.onDelivery(actor) || FoundingTimber.carrying(actor)
                    || ownTool!=null && toolWorkplace==citizen.getWorkBuilding() && citizen.getJob()!=null
                        && ToolIncidents.blocking(citizen,ownTool));
        }

      public void tick() {
         ServerLevel level = (ServerLevel)this.actor.level();
         if (this.prospectingArrivalUntil <= 0L || this.canUse()) {
            if (this.grainJourney == null || this.canUse()) {
               if (this.woolTrip != null) {
                  if (!this.canUse()) {
                     return;
                  }

                  if (this.actor.distanceToSqr(this.woolTrip.sheep()) <= 9.0 && this.actor.hasLineOfSight(this.woolTrip.sheep())) {
                     FoundingWool.Trip trip = this.woolTrip;
                     this.releaseWool();
                     FoundingWool.finish(level, this.actor, trip);
                     return;
                  }
               }

               if (this.interactionTarget != null) {
                  if (!this.interactionTarget.isAlive()
                     || this.interactionTarget.level() != level
                     || this.actor.distanceToSqr(this.interactionTarget) <= 9.0 && this.actor.hasLineOfSight(this.interactionTarget)) {
                     this.interactionTarget = null;
                     this.bush = null;
                     return;
                  }

                  this.bush = this.interactionTarget.blockPosition();
               }

               if (this.raw != null
                  && this.bush != null
                  && this.actor.tickCount % 20 == 0
                  && !FoundingTimber.continueGatheringTrip(level, this.actor, this.bush)) {
                  this.bush = null;
                  this.raw = null;
                  this.supplyGatherCompletion = null;
               } else {
                  if (this.herdTrip && this.leadingCow != null && this.actor.tickCount % 10 == 0) {
                     InventoryCitizen bag = this.actor.getCitizenData().getInventory();

                     for (int slot = 0; slot < bag.getSlots(); slot++) {
                        if (bag.getStackInSlot(slot).is(Items.WHEAT)) {
                           this.actor.getInventoryCitizen().setHeldItem(InteractionHand.MAIN_HAND, slot);
                           break;
                        }
                     }

                     FoundingLivestock.lead(this.leadingCow, this.leadingMate, this.actor);
                     FoundingLivestock.lead(this.leadingMate, this.leadingCow, this.actor);
                  }

                  if (!this.grainTrip && !this.mealTrip && !this.herdTrip || level.getGameTime() >= this.nextHarvest) {
                     if (!this.rackPickup || this.bush == null) {
                        boolean strict = this.grainJourney != null || this.dryTrip || FoundingTimber.dryGathering(this.raw);
                        if (strict || this.bush == null || !this.grainTrip && !this.mealTrip || !FoundingAccess.approach(level, this.actor, this.bush)) {
                           if (this.bush != null) {
                              if (strict) {
                                 WorkstationWalk.DryStatus progress;
                                 if (this.grainJourney != null && this.grainJourney.exact() && this.grainJourney.task() == FoundingGrain.GrainTask.PLOT) {
                                    BlockPos work = FoundingGrain.plotWork(level, this.actor, this.grainJourney);
                                    progress = work != null && this.exact && this.bush.equals(this.grainJourney.target())
                                       ? WorkstationWalk.approachDryToWork(level, this.actor, this.bush, work)
                                       : WorkstationWalk.DryStatus.UNAVAILABLE;
                                 } else {
                                    progress = WorkstationWalk.approachDry(level, this.actor, this.bush, this.exact, this.raw == FoundingTimber.Raw.TIMBER);
                                 }

                                 if (progress == WorkstationWalk.DryStatus.UNAVAILABLE) {
                                    if (this.grainJourney != null) {
                                       FoundingGrain.unavailable(level, this.actor, this.grainJourney);
                                    } else if (!this.dryTrip && FoundingTimber.dryGathering(this.raw)) {
                                       // A lost outbound path must not immediately reclaim movement.
                                       // Keep the return journey and its paid cargo available.
                                       FoundingTimber.deferGathering(level, this.actor, this.bush, 400);
                                    }

                                    this.releaseDryGoal();
                                    return;
                                 }

                                 if (progress == WorkstationWalk.DryStatus.WALKING) {
                                    if (this.grainJourney != null && !FoundingGrain.continueJourney(level, this.actor, this.grainJourney)) {
                                       this.releaseDryGoal();
                                    }

                                    return;
                                 }
                              } else if (this.prospectingPurpose == FoundingFood.ProspectingPurpose.UNPAID_WORK) {
                                 if (!WorkstationWalk.approachProspectingWork(level, this.actor, this.bush)) {
                                    return;
                                 }

                                 if (this.prospectingArrivalUntil == 0L) {
                                    this.prospectingArrivalUntil = FoundingProspecting.unpaidArrivalLease(level, this.actor, this.prospectingHall, this.bush);
                                 }

                                 if (this.prospectingArrivalUntil > 0L) {
                                    return;
                                 }
                              } else if (!WorkstationWalk.approach(level, this.actor, this.bush, this.exact, this.raw == FoundingTimber.Raw.TIMBER)) {
                                 return;
                              }

                              if (this.raw == null || WorkstationWalk.dryFooting(level, this.actor)) {
                                 if (this.herdTrip && this.actor.position().distanceToSqr(Vec3.atBottomCenterOf(this.bush)) > 4.0) {
                                    if (this.actor.tickCount % 10 == 0) {
                                       this.actor.getNavigation().moveTo(this.bush.getX() + 0.5, this.bush.getY(), this.bush.getZ() + 0.5, 1.0);
                                    }
                                 } else if (this.travelOnly) {
                                    BlockPos reached = this.bush;
                                    this.bush = null;
                                    if (this.dryTrip) {
                                       this.dryTrip = false;
                                    } else {
                                       if (this.herdTrip) {
                                          this.herdTrip = false;
                                          ICitizenData person = this.actor.getCitizenData();
                                          IColony colony = person.getColony();
                                          ITownHall hall = (ITownHall)colony.getServerBuildingManager().getTownHall();
                                          if (hall != null
                                             && hall.getID().equals(this.hallPos)
                                             && (
                                                FoundingFood.canTendFoundingPlot(level, person)
                                                   || HutRecipeProcurement.mayFinishFoundingPickup(colony, level, hall, this.actor)
                                             )
                                             && !DashboardSiteSettings.protectedBuilding(colony, this.hallPos)
                                             && HutRecipeProcurement.withoutWarehouse(colony)
                                             && level.getBlockEntity(this.hallPos) instanceof TileEntityRack rack) {
                                             FoundingLivestock.collect(colony, level, hall, rack, this.actor);
                                          }
                                       } else if (this.ownTool != null) {
                                          IRequest<?> request = this.ownTool;
                                          HutRecipeProcurement.GuardToolTrip guardRequest = this.ownGuardTool;
                                          this.ownTool = null;
                                          this.ownGuardTool = null;
                                          ICitizenData person = this.actor.getCitizenData();
                                          if (person.getWorkBuilding() == this.toolWorkplace
                                             && person.getJob() != null
                                             && ToolIncidents.blocking(person, request)) {
                                             HutRecipeProcurement.completeOwnToolTrip(level, this.actor, guardRequest);
                                          }
                                       } else if (this.raw != null) {
                                          FoundingTimber.Raw material = this.raw;
                                          this.raw = null;
                                          Consumer<String> completion = this.supplyGatherCompletion;
                                          this.supplyGatherCompletion = null;
                                          IColony colony = this.actor.getCitizenData().getColony();
                                          IBuilding building = material == FoundingTimber.Raw.SURFACE_SOIL
                                             ? HutRecipeProcurement.preOrderReceivingBuilding(colony, level, this.actor, this.hallPos)
                                             : (IBuilding)colony.getServerBuildingManager().getBuilding(this.hallPos);
                                          if (building != null
                                             && (
                                                HutRecipeProcurement.mayFinishFoundingPickup(colony, level, building, this.actor)
                                                   || material == FoundingTimber.Raw.SURFACE_SOIL
                                                      && HutRecipeProcurement.preOrderSoilCurrent(level, this.actor, this.hallPos)
                                             )
                                             && this.actor.getCitizenData().getSaturation() >= 6.0
                                             && !FoundingTimber.carrying(this.actor)
                                             && !HutRecipeProcurement.onDelivery(this.actor)
                                             && !DashboardSiteSettings.protectedBuilding(colony, this.hallPos)
                                             && level.getBlockEntity(this.hallPos) instanceof TileEntityRack rack) {
                                             String outcome = FoundingTimber.gather(
                                                colony, level, building, rack, this.actor, material, this.wanted, true, reached
                                             );
                                             if (completion != null) {
                                                completion.accept(outcome);
                                             }
                                          }
                                       } else if (this.mealTrip) {
                                          this.mealTrip = false;
                                          IColony colony = this.actor.getCitizenData().getColony();
                                          ITownHall hall = (ITownHall)colony.getServerBuildingManager().getTownHall();
                                          if (hall != null
                                             && hall.getID().equals(this.hallPos)
                                             && (
                                                this.actor.getCitizenData().getSaturation() < 16.0
                                                   || this.bakeForHall && FoundingFood.earlyField(colony, level, hall)
                                             )
                                             && !DashboardSiteSettings.protectedBuilding(colony, this.hallPos)
                                             && colony.getPermissions().hasPermission(colony.getPermissions().getRankOwner(), Action.OPEN_CONTAINER)) {
                                             String progress = HutRecipeProcurement.foundingMealCraft(
                                                colony, level, hall, this.actor, new ItemStack(Items.BREAD), !this.bakeForHall
                                             );
                                             if (progress != null) {
                                                FoundingFood.remember(level, hall, progress);
                                             }
                                          }
                                       } else if (this.grainTrip) {
                                          boolean bankArrival = this.grainJourney != null && this.grainJourney.bank();
                                          this.grainTrip = false;
                                          this.grainJourney = null;
                                          IColony colony = this.actor.getCitizenData().getColony();
                                          ITownHall hall = (ITownHall)colony.getServerBuildingManager().getTownHall();
                                          if (hall != null
                                             && hall.getID().equals(this.hallPos)
                                             && !DashboardSiteSettings.protectedBuilding(colony, this.hallPos)
                                             && colony.getPermissions().hasPermission(colony.getPermissions().getRankOwner(), Action.OPEN_CONTAINER)) {
                                             BlockPos original = this.replantSoil;
                                             this.replantSoil = null;
                                             String result = original == null ? FoundingGrain.work(colony, level, hall, this.actor)
                                                : level.getBlockEntity(hall.getID()) instanceof TileEntityRack rack
                                                   ? FoundingGrain.replantIdle(colony,level,hall,rack,this.actor,original,bankArrival) : null;
                                             if (result != null) {
                                                FoundingFood.remember(level, hall, result);
                                             }
                                          }
                                       } else {
                                          HutRecipeProcurement.finishParcelArrival(level, this.actor, reached);
                                       }
                                    }
                                 } else {
                                    IColony colony = this.actor.getCitizenData().getColony();
                                    ITownHall hall = (ITownHall)colony.getServerBuildingManager().getTownHall();
                                    if (hall != null
                                       && hall.getID().equals(this.hallPos)
                                       && !DashboardSiteSettings.protectedBuilding(colony, this.hallPos)
                                       && colony.getPermissions().hasPermission(colony.getPermissions().getRankOwner(), Action.RIGHTCLICK_BLOCK)
                                       && this.bush.equals(FoundingFood.ripeBush(colony, level, this.hallPos, this.actor))) {
                                       FoundingFood.harvest(colony, level, hall, this.actor, this.bush);
                                    }

                                    this.bush = null;
                                 }
                              }
                           }
                        }
                     } else if (WorkstationWalk.approach(level, this.actor, this.bush)) {
                        if (this.arrivedAtRack == 0L) {
                           this.arrivedAtRack = level.getGameTime();
                        }

                        if (level.getGameTime() - this.arrivedAtRack >= 80L || FoundingTimber.carrying(this.actor)) {
                           this.rackPickup = false;
                           this.bush = null;
                        }
                     }
                  }
               }
            }
         }
      }

      public boolean requiresUpdateEveryTick() {
         return true;
      }

      public String toString() {
         return "ForageTrip["
            + (
               this.woolTrip != null
                  ? "wool"
                  : (
                     this.rackPickup
                        ? "rack"
                        : (this.grainTrip ? "grain" : (this.mealTrip ? "meal" : (this.herdTrip ? "herd" : (this.raw != null ? this.raw : "task"))))
                  )
            )
            + " target="
            + (this.bush == null ? "none" : this.bush.toShortString())
            + " remaining="
            + (this.expires - this.actor.level().getGameTime())
            + "]";
      }

      public void stop() {
         this.actor.getNavigation().stop();
         if (this.grainJourney != null || this.dryTrip || FoundingTimber.dryGathering(this.raw)) {
            this.releaseDryGoal();
         }
      }

        private void releaseDryGoal(){
            actor.getNavigation().stop();
            actor.getMoveControl().setWantedPosition(actor.getX(),actor.getY(),actor.getZ(),0);
            WorkstationWalk.forgetDry(actor);
            grainJourney=null;dryTrip=false;grainTrip=false;bush=null;
            supplyGatherCompletion=null;
            if(FoundingTimber.dryGathering(raw)){raw=null;}
        }

        private void releaseWool(){woolTrip=null;interactionTarget=null;bush=null;}
   }

   private enum ProspectingPurpose {
      UNPAID_WORK,
      ACCEPTED_RETURN;
   }
}
