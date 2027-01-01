// Colony Autopilot - GPL-3.0
package com.backwards.colonyautopilot;

import com.backwards.colonyautopilot.api.MilitaryApi;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.buildings.workerbuildings.ITownHall;
import com.minecolonies.api.colony.permissions.Action;
import com.minecolonies.api.entity.citizen.AbstractEntityCitizen;
import com.minecolonies.api.inventory.InventoryCitizen;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingFarmer;
import com.minecolonies.core.tileentities.TileEntityRack;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap.Types;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.level.BlockEvent.BreakEvent;
import net.neoforged.neoforge.items.IItemHandlerModifiable;
import net.neoforged.neoforge.items.ItemHandlerHelper;
import net.minecraft.world.level.levelgen.Heightmap;

final class FoundingGrain {
   private static final String PLOTS = "colonyautopilot:founding_wheat_plots";
   private static final String BANK_HINT = "colonyautopilot:founding_bank_hint";
   private static final String BANK_WINDOW = "colonyautopilot:founding_bank_window";
   private static final String BANK_OFFSETS = "colonyautopilot:founding_bank_offsets";
   private static final String BANK_DEFERRED = "colonyautopilot:founding_bank_deferred";
   private static final String GRAIN_ROUTE = "colonyautopilot:founding_grain_route";
   private static final String GRAIN_PROGRESS = "colonyautopilot:founding_grain_progress";
   private static final String HARVEST = "colonyautopilot:founding_harvested_grain";
   private static final int BANK_RANGE = 96;
   private static final int WINDOW_WIDTH = 65;
   private static final int WINDOW_COLUMNS = 4225;
   private static final int[][] BANK_WINDOWS = new int[][]{{0, 0}, {-64, -64}, {0, -64}, {64, -64}, {-64, 0}, {64, 0}, {-64, 64}, {0, 64}, {64, 64}};
   private static final Map<AbstractEntityCitizen, FoundingGrain.BankReturn> bankReturns = new WeakHashMap<>();
   private static final Map<AbstractEntityCitizen, FoundingGrain.PlotApproach> plotApproaches = new WeakHashMap<>();
   private static final Map<AbstractEntityCitizen, Long> proofSearches = new WeakHashMap<>();

    private FoundingGrain(){}

   private static FoundingGrain.Harvest harvest(ServerLevel level, AbstractEntityCitizen actor) {
      CompoundTag saved = actor.getPersistentData();
      if (!saved.contains("colonyautopilot:founding_harvested_grain")) {
         return null;
      }

      CompoundTag data = saved.getCompound("colonyautopilot:founding_harvested_grain");
      ICitizenData person = actor.getCitizenData();
      ItemStack sample = ItemStack.parseOptional(level.registryAccess(), data.getCompound("item"));
      if (person != null
         && person.getColony() != null
         && data.getInt("colony") == person.getColony().getID()
         && data.getInt("citizen") == person.getId()
         && data.hasUUID("actor")
         && data.getUUID("actor").equals(actor.getUUID())
         && data.contains("hall")
         && data.contains("soil")
         && sample.is(Items.WHEAT)
         && data.getInt("count") > 0) {
         int actual = matching(actor, sample);
         int quantity = Math.min(actual, data.getInt("count"));
         if (quantity <= 0) {
            saved.remove("colonyautopilot:founding_harvested_grain");
            return null;
         }

         if (quantity < data.getInt("count")) {
            data.putInt("count", quantity);
         }

         return new FoundingGrain.Harvest(BlockPos.of(data.getLong("hall")), BlockPos.of(data.getLong("soil")), sample.copyWithCount(1), quantity);
      } else {
         saved.remove("colonyautopilot:founding_harvested_grain");
         return null;
      }
   }

   private static int matching(AbstractEntityCitizen actor, ItemStack sample) {
      int count = 0;
      InventoryCitizen bag = actor.getCitizenData().getInventory();

      for (int slot = 0; slot < bag.getSlots(); slot++) {
         ItemStack stack = bag.getStackInSlot(slot);
         if (ItemStack.isSameItemSameComponents(stack, sample)) {
            count += stack.getCount();
         }
      }

      return count;
   }

   private static void harvested(ServerLevel level, IBuilding hall, AbstractEntityCitizen actor, BlockPos soil, ItemStack collected) {
      if (collected.is(Items.WHEAT) && !collected.isEmpty()) {
         FoundingGrain.Harvest previous = harvest(level, actor);
         if (previous == null || previous.hall().equals(hall.getID()) && ItemStack.isSameItemSameComponents(previous.sample(), collected)) {
            int quantity = Math.min(matching(actor, collected), collected.getCount() + (previous == null ? 0 : previous.count()));
            if (quantity > 0) {
               CompoundTag data = new CompoundTag();
               ICitizenData person = actor.getCitizenData();
               data.putInt("colony", hall.getColony().getID());
               data.putInt("citizen", person.getId());
               data.putUUID("actor", actor.getUUID());
               data.putLong("hall", hall.getID().asLong());
               data.putLong("soil", (previous == null ? soil : previous.soil()).asLong());
               data.put("item", collected.copyWithCount(1).save(level.registryAccess()));
               data.putInt("count", quantity);
               actor.getPersistentData().put("colonyautopilot:founding_harvested_grain", data);
            }
         }
      }
   }

   private static void deliveredHarvest(ServerLevel level, AbstractEntityCitizen actor, ItemStack sample, int moved) {
      if (moved > 0) {
         CompoundTag saved = actor.getPersistentData();
         if (saved.contains("colonyautopilot:founding_harvested_grain")) {
            CompoundTag data = saved.getCompound("colonyautopilot:founding_harvested_grain");
            ItemStack recorded = ItemStack.parseOptional(level.registryAccess(), data.getCompound("item"));
            if (ItemStack.isSameItemSameComponents(recorded, sample)) {
               int remaining = Math.min(Math.max(0, data.getInt("count") - moved), matching(actor, recorded));
               if (remaining <= 0) {
                  saved.remove("colonyautopilot:founding_harvested_grain");
               } else {
                  data.putInt("count", remaining);
               }
            }
         }
      }
   }

   static boolean holdsNewWork(ServerLevel level, AbstractEntityCitizen actor) {
      if (harvest(level, actor) != null
         && !HutRecipeProcurement.onDelivery(actor)
         && !FoundingTimber.carrying(actor)
         && !FoundingTimber.dryCargoReturnPending(actor)) {
         ITownHall hall = (ITownHall)actor.getCitizenData().getColony().getServerBuildingManager().getTownHall();
         return hall == null
            || !level.isLoaded(hall.getID())
            || !(level.getBlockEntity(hall.getID()) instanceof TileEntityRack rack && FoundingProspecting.returnOwner(rack, actor));
      } else {
         return false;
      }
   }

   static String resumeHarvested(IColony colony, ServerLevel level, IBuilding hall) {
      String hold = null;

      for (ICitizenData person : colony.getCitizenManager().getCitizens().stream().limit(512L).toList()) {
         AbstractEntityCitizen actor = (AbstractEntityCitizen)person.getEntity().orElse(null);
         if (actor != null && actor.level() == level && !FoundingFood.ownsMovement(actor)) {
            FoundingGrain.Harvest paid = harvest(level, actor);
            if (paid != null && paid.hall().equals(hall.getID()) && harvestReturnAllowed(colony, level, hall, actor)) {
               int available = Math.min(paid.count(), HutRecipeProcurement.exportableFoundingGrain(actor, paid.sample()));
               if (available <= 0) {
                  if (hold == null) {
                     hold = "holding harvested wheat for its current native keep or output commitment";
                  }
               } else {
                  TileEntityRack rack = (TileEntityRack)level.getBlockEntity(hall.getID());
                  if (ItemHandlerHelper.insertItemStacked(rack.getInventory(), paid.sample().copyWithCount(available), true).getCount() == available) {
                     if (hold == null) {
                        hold = "holding harvested wheat until the Hall has real storage space";
                     }
                  } else {
                     String result = returnHarvested(colony, level, hall, actor);
                     if (result != null) {
                        return result;
                     }
                  }
               }
            }
         }
      }

      return hold;
   }

   static boolean canReplant(AbstractEntityCitizen actor) {
      var bag = actor.getCitizenData().getInventory();
      return bag.getSlots() <= 128 && count(actor,Items.WHEAT) == 0 && count(actor,Items.WHEAT_SEEDS) > 1;
   }

   static String replantIdle(IColony colony, ServerLevel level, IBuilding hall, TileEntityRack rack, AbstractEntityCitizen actor,
         BlockPos original, boolean bankArrival) {
      var person = actor.getCitizenData();
      if (person.getJob() != null || person.getWorkBuilding() != null || person.getSaturation() < 16
            || person.getCitizenDiseaseHandler().isSick() || !canReplant(actor)
            || CitizenWoodConversion.carrying(actor) || CarpenterPrerequisite.carrying(actor)
            || actor.getPersistentData().contains("colonyautopilot:pre_order_raw")
            || actor.getPersistentData().contains("colonyautopilot:food_storage_transfer")
            || actor.getPersistentData().contains("colonyautopilot:raw_storage_transfer")
            || !rack.getPersistentData().contains("colonyautopilot:founding_table")
            || !harvestReturnAllowed(colony,level,hall,actor) || FoundingProspecting.returnOwner(rack,actor)
            || !GovernorSettings.delegated(colony,StrategicPolicy.Category.SPENDING)) { return null; }
      var plan = FoundingFood.provision(colony,level,hall);
      long[] plots = rack.getPersistentData().getLongArray(PLOTS);
      if (!plan.transition() || plots.length > plan.plotLimit(true)) { return null; }
      BlockPos nearest = null;
      int empty = 0;
      for (long key : plots) {
         var soil = BlockPos.of(key);
         if (!level.isLoaded(soil) || !level.getBlockState(soil).is(Blocks.FARMLAND)
               || !level.isEmptyBlock(soil.above()) || deferred(level,actor,soil)
               || !allowed(colony,level,soil) || !allowed(colony,level,soil.above())) { continue; }
         empty++;
         if (original != null) {
            if (original.equals(soil)) { nearest = soil; }
         } else if (nearest == null || actor.blockPosition().distSqr(soil) < actor.blockPosition().distSqr(nearest)) { nearest = soil; }
      }
      if (FoundingFood.earlyField(colony,level,hall)) { return null; }
      var bag = actor.getCitizenData().getInventory();
      // A stocked Hall may have only a few days of grain. Use a quiet turn
      // to start the next crop before travel from the Tavern becomes routine.
      if ((original == null || bankArrival) && !plan.refillPlots(plots.length,empty)
            && plots.length < plotLimit(colony,level,hall) && TickBudget.optional()) {
         var recorded = Arrays.stream(plots).boxed().collect(Collectors.toCollection(LinkedHashSet::new));
         if (recorded.size() != plots.length) { return null; }
         if (bankArrival) {
            var hint = actor.getPersistentData().getCompound(BANK_HINT);
            if (original == null || !hint.contains("soil") || hint.getLong("soil") != original.asLong()
                  || !HutRecipeProcurement.inReach(level,actor,original)) { return null; }
         }
         for (int slot = 0; slot < bag.getSlots(); slot++) {
            if (!bag.getStackInSlot(slot).is(ItemTags.HOES)) { continue; }
            var chosen = bank(colony,level,hall,rack,actor,recorded,pos -> allowed(colony,level,pos));
            if (chosen == null || bankArrival && !original.equals(chosen.soil())) { return null; }
            return workBank(colony,level,hall,rack,actor,HutPlacement.owner(colony,level),recorded,chosen,slot,true);
         }
         return null;
      }
      if (bankArrival || nearest == null || !plan.refillPlots(plots.length,empty)
            || original != null && !HutRecipeProcurement.inReach(level,actor,original)) { return null; }
      for (int slot = 0; slot < bag.getSlots(); slot++) {
         var item = bag.getStackInSlot(slot);
         if (item.is(Items.WHEAT_SEEDS) && SupplyAcquisitions.plain(item)) {
            var action = use(level,actor,HutPlacement.owner(colony,level),nearest,slot,"replanted an empty founding plot while meals were stocked");
            if (level.isEmptyBlock(nearest.above())) { FoundingFood.markReplant(actor,nearest); }
            else if (level.getBlockState(nearest.above()).is(Blocks.WHEAT)) {
               ColonyAutopilot.LOGGER.debug("Founding idle replant at {} with {} of {} plots empty before sowing",nearest,empty,plots.length);
            }
            return action;
         }
      }
      return null;
   }

   private static boolean harvestReturnAllowed(IColony colony, ServerLevel level, IBuilding hall, AbstractEntityCitizen actor) {
      ICitizenData person = actor.getCitizenData();
      if (person != null
         && person.getColony() == colony
         && actor.level() == level
         && actor.isAlive()
         && !person.isChild()
         && !person.isPaused()
         && !person.isAsleep()
         && !FoundingFood.nativeResting(actor)
         && !actor.isPassenger()
         && actor.getTarget() == null
         && (FoundingFood.canPrepareFoundingFood(level, person) || FoundingFood.canSelfProvision(level, person))
         && !WorkforceDirector.protectedEmployment(colony, person)
         && !CareerDirector.training(person)
         && ProviderMilitary.changeHold(person, MilitaryApi.CitizenOperation.ECONOMIC_WORK, null, hall.getID()) == null
         && AutopilotConfig.hutProcurement(colony)
         && AutopilotConfig.live(colony, AutopilotConfig.GROWTH_ENABLED)
         && GovernorSettings.mode(colony) == GovernorSettings.Mode.AUTO
         && GovernorSettings.permits(colony, StrategicPolicy.Category.SPENDING)
         && !EmergencyDirector.active(colony, EmergencyDirector.Kind.DEFENSE)
         && !EmergencyDirector.active(colony, EmergencyDirector.Kind.MEDICAL)
         && !HutRecipeProcurement.onDelivery(actor)
         && !FoundingTimber.carrying(actor)
         && !FoundingTimber.dryCargoReturnPending(actor)
         && !FoundingFood.hasProspectingErrand(actor, level.getGameTime())
         && !FoundingFood.hasWoolErrand(actor, level.getGameTime())
         && !FoundingFood.hasHerdErrand(actor, level.getGameTime())
         && hall == colony.getServerBuildingManager().getTownHall()
         && level.isLoaded(hall.getID())
         && !DashboardSiteSettings.protectedBuilding(colony, hall.getID())
         && level.getBlockEntity(hall.getID()) instanceof TileEntityRack rack
         && !FoundingProspecting.returnOwner(rack, actor)) {
         FakePlayer owner = HutPlacement.owner(colony, level);
         return colony.getPermissions().hasPermission(owner, Action.OPEN_CONTAINER)
            && colony.getPermissions().hasPermission(owner, Action.BREAK_BLOCKS)
            && colony.getPermissions().hasPermission(owner, Action.PLACE_BLOCKS)
            && level.mayInteract(owner, hall.getID())
            && DistrictPlanning.claimedAnchor(colony, level, hall.getID())
            && ProtectedZones.footprintsFor(colony)
               .stream()
               .noneMatch(z -> z.intersects(hall.getID().getX(), hall.getID().getZ(), hall.getID().getX(), hall.getID().getZ()));
      } else {
         return false;
      }
   }

   private static String returnHarvested(IColony colony, ServerLevel level, IBuilding hall, AbstractEntityCitizen actor) {
      FoundingGrain.Harvest paid = harvest(level, actor);
      if (paid != null && paid.hall().equals(hall.getID()) && harvestReturnAllowed(colony, level, hall, actor)) {
         int available = Math.min(paid.count(), HutRecipeProcurement.exportableFoundingGrain(actor, paid.sample()));
         if (available <= 0) {
            return "holding harvested wheat for its current native keep or output commitment";
         }

         TileEntityRack rack = (TileEntityRack)level.getBlockEntity(hall.getID());
         rememberRoute(actor, hall, paid.soil());
         if (!FoundingFood.approachGrainTask(level, actor, hall.getID())) {
            return "returning paid founding wheat to the Hall";
         }

         if (WorkstationWalk.activeDryFooting(level, actor) && harvestReturnAllowed(colony, level, hall, actor)) {
            available = Math.min(paid.count(), HutRecipeProcurement.exportableFoundingGrain(actor, paid.sample()));
            InventoryCitizen bag = actor.getCitizenData().getInventory();

            for (int slot = 0; available > 0 && slot < bag.getSlots(); slot++) {
               ItemStack stack = bag.getStackInSlot(slot);
               if (ItemStack.isSameItemSameComponents(stack, paid.sample())) {
                  int offered = Math.min(stack.getCount(), available);
                  ItemStack rest = ItemHandlerHelper.insertItemStacked(rack.getInventory(), stack.copyWithCount(offered), false);
                  int moved = offered - rest.getCount();
                  if (moved > 0) {
                     bag.setStackInSlot(slot, stack.copyWithCount(stack.getCount() - moved));
                     deliveredHarvest(level, actor, stack, moved);
                     rack.setChanged();
                     HutRecipeProcurement.stockChanged(colony);
                     if (count(actor, Items.WHEAT) == 0) {
                        actor.getPersistentData().remove("colonyautopilot:founding_grain_route");
                     }

                     return "stored paid founding wheat for bread";
                  }
               }
            }

            return "holding harvested wheat until the Hall has real storage space";
         } else {
            return "holding harvested wheat until its active Hall return is available";
         }
      } else {
         return null;
      }
   }

    static String status(ServerLevel level,IBuilding hall){
        var tile=level.getBlockEntity(hall.getID());
        if(tile==null){return "waiting for accessible founding food";}
        var plots=tile.getPersistentData().getLongArray(PLOTS);
        int growing=0,ready=0;
        for(int i=0;i<Math.min(96,plots.length);i++){
            var at=BlockPos.of(plots[i]).above();
            if(!level.isLoaded(at)){continue;}
            var state=level.getBlockState(at);
            if(state.is(Blocks.WHEAT)){
                if(((CropBlock)state.getBlock()).isMaxAge(state)){ready++;}else{growing++;}
            }
        }
        return plots.length==0?"looking for grass seeds, irrigable soil, a paid hoe or wild food"
            :"founding wheat plots: "+ready+" ripe, "+growing+" growing, "+plots.length+" plots recorded";
    }

   static String work(IColony colony, ServerLevel level, IBuilding hall, AbstractEntityCitizen actor) {
      if (level.getBlockEntity(hall.getID()) instanceof TileEntityRack rack) {
         if (harvest(level, actor) != null && HutRecipeProcurement.inReach(level, actor, hall.getID())) {
            return returnHarvested(colony, level, hall, actor);
         }

         FakePlayer owner = HutPlacement.owner(colony, level);
         if (colony.getPermissions().hasPermission(owner, Action.BREAK_BLOCKS) && colony.getPermissions().hasPermission(owner, Action.PLACE_BLOCKS)) {
            InventoryCitizen bag = actor.getCitizenData().getInventory();
            ItemStack seedStack = new ItemStack(Items.WHEAT_SEEDS);
            int carriedSeeds = 0;
            int freeSlots = 0;

            for (int slot = 0; slot < bag.getSlots(); slot++) {
               ItemStack stored = bag.getStackInSlot(slot);
               if (stored.isEmpty()) {
                  freeSlots++;
               } else if (ItemStack.isSameItemSameComponents(stored, seedStack)) {
                  carriedSeeds += stored.getCount();
               }
            }

            if (freeSlots >= 4
               && carriedSeeds <= 64
               && colony.getPermissions().hasPermission(owner, Action.OPEN_CONTAINER)
               && !DashboardSiteSettings.protectedBuilding(colony, hall.getID())
               && level.mayInteract(owner, hall.getID())
               && ProtectedZones.footprintsFor(colony)
                  .stream()
                  .noneMatch(zone -> zone.intersects(hall.getID().getX(), hall.getID().getZ(), hall.getID().getX(), hall.getID().getZ()))) {
               String recovered = relieveSeedStorage(level, colony, actor, rack, seedStack);
               if (recovered != null) {
                  return recovered;
               }
            }

            if (carriedSeeds > 64 && freeSlots < 4 && colony.getPermissions().hasPermission(owner, Action.OPEN_CONTAINER)) {
               ArrayList<TileEntityRack> stores = new ArrayList<>();
               IBuilding job = actor.getCitizenData().getWorkBuilding();
               if (job instanceof BuildingFarmer
                  && level.isLoaded(job.getID())
                  && !DashboardSiteSettings.protectedBuilding(colony, job.getID())
                  && level.mayInteract(owner, job.getID())
                  && ProtectedZones.footprintsFor(colony)
                     .stream()
                     .noneMatch(zone -> zone.intersects(job.getID().getX(), job.getID().getZ(), job.getID().getX(), job.getID().getZ()))
                  && level.getBlockEntity(job.getID()) instanceof TileEntityRack farm) {
                  stores.add(farm);
               }

               stores.add(rack);

               for (TileEntityRack store : stores) {
                  String action = storeSurplusSeed(level, colony, actor, store, seedStack, carriedSeeds);
                  if (action != null) {
                     return action;
                  }
               }
            }

            int seed = -1;
            int hoe = -1;
            int grain = 0;

            for (int i = 0; i < bag.getSlots(); i++) {
               if (bag.getStackInSlot(i).is(Items.WHEAT)) {
                  grain += bag.getStackInSlot(i).getCount();
               }
            }

            int storedGrain = EmergencySupplies.count(hall, s -> s.is(Items.WHEAT));
            boolean urgentMeal = grain > 0
               && storedGrain < 3
               && storedGrain + grain >= 3
               && EmergencySupplies.count(hall, s -> s.is(Items.BREAD)) == 0
               && colony.getCitizenManager().getCitizens().stream().limit(512L).anyMatch(c -> !c.isChild() && c.getSaturation() < 6.0);

            for (int i = 0; i < bag.getSlots(); i++) {
               ItemStack item = bag.getStackInSlot(i);
               if (item.is(Items.WHEAT) && (grain >= 9 || urgentMeal || HutRecipeProcurement.inReach(level, actor, hall.getID()))) {
                  if (!FoundingFood.approachGrainTask(level, actor, hall.getID())) {
                     return "taking harvested wheat to the Hall";
                  }

                  int keep = freeSlots < 2
                        && carriedSeeds > 64
                        && grain == item.getCount()
                        && EmergencySupplies.count(hall, s -> s.is(Items.WHEAT)) + grain > 3
                     ? 1
                     : 0;
                  int offered = item.getCount() - keep;
                  ItemStack rest = ItemHandlerHelper.insertItemStacked(rack.getInventory(), item.copyWithCount(offered), false);
                  if (rest.getCount() < offered) {
                     bag.setStackInSlot(i, item.copyWithCount(keep + rest.getCount()));
                     rack.setChanged();
                     HutRecipeProcurement.stockChanged(colony);
                     deliveredHarvest(level, actor, item, offered - rest.getCount());
                     if (count(actor, Items.WHEAT) == 0) {
                        actor.getPersistentData().remove("colonyautopilot:founding_grain_route");
                     }

                     return "stored harvested wheat for bread";
                  }

                  if (keep == 1 && offered == 0) {
                     grain = 0;
                  }
               }

               if (item.is(Items.WHEAT_SEEDS)) {
                  seed = i;
               }

               if (item.is(ItemTags.HOES)) {
                  hoe = i;
               }
            }

            LinkedHashSet<Long> plots = Arrays.stream(rack.getPersistentData().getLongArray("colonyautopilot:founding_wheat_plots"))
               .boxed()
               .collect(Collectors.toCollection(LinkedHashSet::new));
            List<SiteSelector.Footprint> zones = ProtectedZones.footprintsFor(colony);
            Predicate<BlockPos> allowed = px -> level.isLoaded(px)
               && level.mayInteract(owner, px)
               && DistrictPlanning.claimedAnchor(colony, level, px)
               && zones.stream().noneMatch(z -> z.intersects(px.getX(), px.getZ(), px.getX(), px.getZ()))
               && colony.getServerBuildingManager().getBuildings().values().stream().noneMatch(b -> b.isInBuilding(px));
            if (plots.removeIf(key -> {
               BlockPos soil = BlockPos.of(key);
               return level.isLoaded(soil) && (!allowed.test(soil) || !level.getBlockState(soil).is(Blocks.FARMLAND));
            })) {
               rack.getPersistentData().putLongArray("colonyautopilot:founding_wheat_plots", plots.stream().mapToLong(Long::longValue).toArray());
               rack.setChanged();
            }

            BlockPos ripe = null;
            BlockPos empty = null;
            double ripeCost = Double.MAX_VALUE;
            double emptyCost = Double.MAX_VALUE;

            for (long key : plots) {
               BlockPos soil = BlockPos.of(key);
               if (level.isLoaded(soil)
                  && allowed.test(soil.above())
                  && (
                     !dryPlot(actor, hall, soil)
                        || WorkstationWalk.entityActive(level, hall.getID())
                           && WorkstationWalk.entityActive(level, soil)
                           && WorkstationWalk.entityActive(level, soil.above())
                  )
                  && (
                     !dryPlot(actor, hall, soil)
                        || !deferred(level, actor, soil)
                        || WorkstationWalk.activeDryFooting(level, actor) && HutRecipeProcurement.inReach(level, actor, soil)
                  )) {
                  BlockState plant = level.getBlockState(soil.above());
                  double cost = actor.distanceToSqr(Vec3.atCenterOf(soil));
                  if (plant.is(Blocks.WHEAT) && ((CropBlock)plant.getBlock()).isMaxAge(plant) && cost < ripeCost) {
                     ripe = soil.above();
                     ripeCost = cost;
                  } else if (seed >= 0 && plant.isAir() && cost < emptyCost) {
                     empty = soil;
                     emptyCost = cost;
                  }
               }
            }

            if (empty != null && grain < 9 && actor.getCitizenData().getSaturation() >= 10.0 && HutRecipeProcurement.inReach(level, actor, empty)) {
               String planted = use(level, actor, owner, empty, seed, "planted wheat at the founding plot");
               if (level.getBlockState(empty.above()).is(Blocks.WHEAT)) {
                  FoundingFood.continueHarvest(level, actor, hall, empty.above());
                  return planted;
               }
            }

            if (ripe != null) {
               String result = gather(level, hall, actor, owner, ripe);
               if (result != null
                  && level.isEmptyBlock(ripe)
                  && level.getBlockState(ripe.below()).is(Blocks.FARMLAND)
                  && HutRecipeProcurement.inReach(level, actor, ripe.below())) {
                  for (int slot = 0; slot < bag.getSlots(); slot++) {
                     if (bag.getStackInSlot(slot).is(Items.WHEAT_SEEDS)) {
                        use(level, actor, owner, ripe.below(), slot, "replanted harvested wheat");
                        break;
                     }
                  }
               }

               if (result != null && !level.getBlockState(ripe).equals(Blocks.WHEAT.defaultBlockState().setValue(CropBlock.AGE, 7))) {
                  FoundingFood.continueHarvest(level, actor, hall, ripe);
               }

               return result;
            } else {
               if (grain > 0) {
                  FoundingFood.approachGrainTask(level, actor, hall.getID());
                  return "returning the harvested wheat to the Hall";
               }

               if (empty != null) {
                  return use(level, actor, owner, empty, seed, "planted wheat at the founding plot");
               }

               int limit = plotLimit(colony,level,hall);
               if (plots.size() >= limit) {
                  return null;
               }

               BlockPos center = hall.getID();
               BlockPos best = null;
               double distance = Double.MAX_VALUE;
               FoundingGrain.Bank bank = null;
               if (seed >= 0) {
                  bank = bank(colony, level, hall, rack, actor, plots, allowed);
                  if (bank != null) {
                     best = bank.soil();
                  }
               } else {
                  for (int x = center.getX() - 32; x <= center.getX() + 32; x++) {
                     for (int z = center.getZ() - 32; z <= center.getZ() + 32; z++) {
                        if (level.hasChunk(x >> 4, z >> 4)) {
                           BlockPos p = new BlockPos(x, level.getHeight(Types.WORLD_SURFACE, x, z) - 1, z);
                           BlockState state = level.getBlockState(p);
                           if (state.is(Blocks.SHORT_GRASS)) {
                              double cost = actor.blockPosition().distSqr(p);
                              if (cost < distance && allowed.test(p) && allowed.test(p.above())) {
                                 best = p;
                                 distance = cost;
                              }
                           }
                        }
                     }
                  }
               }

               if (best == null) {
                  return null;
               }

               if (seed < 0) {
                  return gather(level, hall, actor, owner, best);
               }

               return workBank(colony, level, hall, rack, actor, owner, plots, bank, hoe, false);
            }
         } else {
            return null;
         }
      } else {
         return null;
      }
   }

   private static String workBank(IColony colony, ServerLevel level, IBuilding hall, TileEntityRack rack,
         AbstractEntityCitizen actor, FakePlayer owner, java.util.Set<Long> plots, Bank bank, int hoe, boolean idle) {
      BlockPos best = bank.soil();
      if (bank.searched()) {
         return "proved a dry Hall return from an irrigated founding bank";
      }

      if (hoe < 0) {
         return HutRecipeProcurement.foundingMealCraft(colony, level, hall, actor, new ItemStack(Items.WOODEN_HOE));
      }

      BlockPos stand = best.above();
      if (WorkstationWalk.activeDryFooting(level, actor) && !(actor.position().distanceToSqr(Vec3.atBottomCenterOf(stand)) >= 0.4)) {
         rememberRoute(actor, hall, best);
         if (level.getBlockState(stand).is(Blocks.SHORT_GRASS)) {
            return gather(level, hall, actor, owner, stand);
         }

         String result = use(level, actor, owner, best, hoe, "tilled a founding wheat plot");
         if (level.getBlockState(best).is(Blocks.FARMLAND)) {
            plots.add(best.asLong());
            rack.getPersistentData().putLongArray("colonyautopilot:founding_wheat_plots", plots.stream().mapToLong(Long::longValue).toArray());
            rack.setChanged();
            clearHint(actor);
            if (idle) {
               ColonyAutopilot.LOGGER.debug("Founding reserve till at {} brings the recorded area to {} plots",best,plots.size());
               FoundingFood.continueHarvest(level,actor,hall,best.above());
            }
         }

         return result;
      } else if (!takeSearch(level, actor)) {
         return "waiting for the next bounded founding bank approach review";
      } else if (WorkstationWalk.prepareDry(level, actor, stand, true, false) == null) {
         defer(level, actor, best);
         clearHint(actor);
         return null;
      } else {
         rememberRoute(actor, hall, best);
         FoundingFood.walkForGrain(level, actor, new FoundingGrain.Journey(hall.getID(), best, stand, true, FoundingGrain.GrainTask.BANK));
         if (idle) { FoundingFood.markReplant(actor,best); }
         return "walking along the proved dry route to the founding wheat bank";
      }
   }

    private static Bank bank(IColony colony,ServerLevel level,IBuilding hall,TileEntityRack rack,
        AbstractEntityCitizen actor,java.util.Set<Long> plots,java.util.function.Predicate<BlockPos> allowed){
        var saved=actor.getPersistentData();
        var hint=saved.getCompound(BANK_HINT);
        // Neighboring candidate soils share water reads for this synchronous
        // search only. A later movement or payment check always reads afresh.
        var hydrated=FoundingFieldSite.hydrationProbe(level);
        BlockPos soil=null;
        if(saved.contains(BANK_HINT)){
            if(hint.getInt("colony")!=colony.getID() || hint.getLong("hall")!=hall.getID().asLong() || !hint.contains("soil")){
                clearHint(actor);return null;
            }
            soil=BlockPos.of(hint.getLong("soil"));
            if(!bankSoil(level,hall,soil,plots,allowed,hydrated)){
                clearHint(actor);return null;
            }
        }else{
            var site=rack.getPersistentData();
            int window=Math.floorMod(site.getInt(BANK_WINDOW),BANK_WINDOWS.length);
            var offsets=site.getIntArray(BANK_OFFSETS);
            if(offsets.length!=BANK_WINDOWS.length){offsets=new int[BANK_WINDOWS.length];}
            int first=Math.floorMod(offsets[window],WINDOW_COLUMNS);
            var center=hall.getID().offset(BANK_WINDOWS[window][0],0,BANK_WINDOWS[window][1]);
            for(int checked=0;checked<WINDOW_COLUMNS;checked++){
                int cell=(first+checked)%WINDOW_COLUMNS;
                int x=center.getX()+cell/WINDOW_WIDTH-32,z=center.getZ()+cell%WINDOW_WIDTH-32;
                // No chunk is loaded by survey, and a coordinate outside the
                // existing finite walking domain is not a candidate.
                if(!level.hasChunk(x>>4,z>>4) || (long)(x-hall.getID().getX())*(x-hall.getID().getX())
                    +(long)(z-hall.getID().getZ())*(z-hall.getID().getZ())>BANK_RANGE*BANK_RANGE
                    || !DistrictPlanning.claimedAnchor(colony,level,new BlockPos(x,hall.getID().getY(),z))){continue;}
                var candidate=bankSurfaceSoil(level,x,z);
                if(deferred(level,actor,candidate) || !bankSoil(level,hall,candidate,plots,allowed,hydrated)){continue;}
                soil=candidate;offsets[window]=(cell+1)%WINDOW_COLUMNS;break;
            }
            site.putInt(BANK_WINDOW,(window+1)%BANK_WINDOWS.length);site.putIntArray(BANK_OFFSETS,offsets);rack.setChanged();
            if(soil==null){return null;}
            hint=new net.minecraft.nbt.CompoundTag();hint.putInt("colony",colony.getID());
            hint.putLong("hall",hall.getID().asLong());hint.putLong("soil",soil.asLong());saved.put(BANK_HINT,hint);
        }
        int ready=activeReturn(colony,level,hall,actor,soil,soil.above());
        if(ready<0){
            defer(level,actor,soil);clearHint(actor);return null;
        }
        return ready==0?null:new Bank(soil,ready==2);
    }

    private static boolean bankSoil(ServerLevel level,IBuilding hall,BlockPos soil,java.util.Set<Long> plots,
        java.util.function.Predicate<BlockPos> allowed){
        return bankSoil(level,hall,soil,plots,allowed,candidate->irrigated(level,candidate));
    }

    private static boolean bankSoil(ServerLevel level,IBuilding hall,BlockPos soil,java.util.Set<Long> plots,
        java.util.function.Predicate<BlockPos> allowed,java.util.function.Predicate<BlockPos> hydrated){
        if(soil.distSqr(hall.getID())>BANK_RANGE*BANK_RANGE || soil.above().distSqr(hall.getID())>BANK_RANGE*BANK_RANGE
            || !WorkstationWalk.entityActive(level,hall.getID()) || !WorkstationWalk.entityActive(level,soil)
            || !WorkstationWalk.entityActive(level,soil.above())
            || plots.contains(soil.asLong()) || !allowed.test(soil) || !allowed.test(soil.above())
            || !bankSurfaceSoil(level,soil.getX(),soil.getZ()).equals(soil)) {return false;}
        var state=level.getBlockState(soil);
        return (state.is(Blocks.GRASS_BLOCK) || state.is(Blocks.DIRT))
            && (level.isEmptyBlock(soil.above()) || level.getBlockState(soil.above()).is(Blocks.SHORT_GRASS))
            && hydrated.test(soil);
    }

    private static BlockPos bankSurfaceSoil(ServerLevel level,int x,int z){
        var surface=new BlockPos(x,level.getHeight(Heightmap.Types.WORLD_SURFACE,x,z)-1,z);
        return level.getBlockState(surface).is(Blocks.SHORT_GRASS)?surface.below():surface;
    }

    private static boolean irrigated(ServerLevel level,BlockPos soil){
        // Use the same loaded, real-water reach as paid native fields. Diagonal
        // water within four columns and water one block above the soil also
        // hydrate ordinary farmland; an existing planted row is not required.
        // Admission still proves the actual active dry stand and Hall return.
        return FoundingFieldSite.hydrated(level,soil);
    }

    private static boolean allowed(IColony colony,ServerLevel level,BlockPos at){
        return level.isLoaded(at) && level.mayInteract(HutPlacement.owner(colony,level),at)
            && DistrictPlanning.claimedAnchor(colony,level,at)
            && ProtectedZones.footprintsFor(colony).stream().noneMatch(z->z.intersects(at.getX(),at.getZ(),at.getX(),at.getZ()))
            && colony.getServerBuildingManager().getBuildings().values().stream().noneMatch(b->b.isInBuilding(at));
    }

    private static void clearHint(AbstractEntityCitizen actor){actor.getPersistentData().remove(BANK_HINT);bankReturns.remove(actor);}

    private static boolean deferred(ServerLevel level,AbstractEntityCitizen actor,BlockPos soil){
        var data=actor.getPersistentData().getCompound(BANK_DEFERRED);long now=level.getGameTime();
        var expired=new java.util.ArrayList<String>();
        for(var key:data.getAllKeys()){long deadline=data.getLong(key);if(deadline<=now || deadline-now>400){expired.add(key);}}
        for(var key:expired){data.remove(key);}
        return data.contains(Long.toString(soil.asLong()));
    }

    private static void defer(ServerLevel level,AbstractEntityCitizen actor,BlockPos soil){
        deferred(level,actor,soil);var data=actor.getPersistentData().getCompound(BANK_DEFERRED);
        if(data.size()>=32){data.getAllKeys().stream().min(java.util.Comparator.comparingLong(data::getLong)).ifPresent(data::remove);}
        data.putLong(Long.toString(soil.asLong()),level.getGameTime()+400);actor.getPersistentData().put(BANK_DEFERRED,data);
    }

    private static int count(AbstractEntityCitizen actor,net.minecraft.world.item.Item item){
        int count=0;var bag=actor.getCitizenData().getInventory();
        for(int i=0;i<bag.getSlots();i++){if(bag.getStackInSlot(i).is(item)){count+=bag.getStackInSlot(i).getCount();}}return count;
    }

    private static int plotLimit(IColony colony,ServerLevel level,IBuilding hall){
        boolean urgent=colony.getCitizenManager().getCitizens().stream().filter(c->!c.isChild() && c.getSaturation()<6).limit(2).count()>=2;
        var plan = FoundingFood.provision(colony,level,hall);
        boolean housed = plan.transition() && colony.getServerBuildingManager().getBuildings().values().stream()
            .anyMatch(hut -> !hut.isDeconstructed() && hut.getBuildingLevel() > 0 && level.isLoaded(hut.getID())
                && hut.getBuildingType().getBuildingBlock() == com.minecolonies.api.blocks.ModBlocks.blockHutTavern);
        if (urgent || housed || !plan.transition()) { return plan.plotLimit(urgent,housed); }
        return plan.reservePlotLimit(false,false,EmergencySupplies.count(hall,s -> s.is(Items.BREAD)),
            EmergencySupplies.count(hall,s -> s.is(Items.WHEAT)));
    }

    private static boolean hasHoe(AbstractEntityCitizen actor){
        var bag=actor.getCitizenData().getInventory();
        for(int i=0;i<bag.getSlots();i++){if(bag.getStackInSlot(i).is(ItemTags.HOES)){return true;}}return false;
    }

    private static boolean takeSearch(ServerLevel level,AbstractEntityCitizen actor){
        long now=level.getGameTime();var previous=proofSearches.get(actor);
        if(previous!=null && previous==now){return false;}
        proofSearches.put(actor,now);return true;
    }

    private static boolean activeReturnReady(IColony colony,ServerLevel level,IBuilding hall,
        AbstractEntityCitizen actor,BlockPos stand){
        var previous=bankReturns.get(actor);
        return previous!=null && previous.hall().equals(hall.getID()) && previous.stand().equals(stand)
            && previous.proof().validActive(colony,level);
    }

    private static int activeReturn(IColony colony,ServerLevel level,IBuilding hall,AbstractEntityCitizen actor,
        BlockPos soil,BlockPos stand){
        if(activeReturnReady(colony,level,hall,actor,stand)){return 1;}
        if(!takeSearch(level,actor)){return 0;}
        var proof=FoundingQuarryAccess.fromActiveStand(colony,level,hall,stand);
        if(proof==null || !proof.validActive(colony,level)){bankReturns.remove(actor);return -1;}
        bankReturns.put(actor,new BankReturn(hall.getID(),soil,stand,proof));return 2;
    }

    private static void rememberRoute(AbstractEntityCitizen actor,IBuilding hall,BlockPos soil){
        var data=new net.minecraft.nbt.CompoundTag();data.putLong("hall",hall.getID().asLong());data.putLong("soil",soil.asLong());
        actor.getPersistentData().put(GRAIN_ROUTE,data);
    }

    private static boolean dryPlot(AbstractEntityCitizen actor,IBuilding hall,BlockPos soil){
        var association=actor.getPersistentData().getCompound(GRAIN_ROUTE);
        return Math.abs(soil.getX()-hall.getID().getX())>32 || Math.abs(soil.getZ()-hall.getID().getZ())>32
            || association.contains("soil") && association.getLong("hall")==hall.getID().asLong() && association.getLong("soil")==soil.asLong();
    }

   static Boolean approachDryGrain(ServerLevel level, AbstractEntityCitizen actor, BlockPos target) {
      IColony colony = actor.getCitizenData().getColony();
      ITownHall hall = (ITownHall)colony.getServerBuildingManager().getTownHall();
      if (hall == null) {
         return null;
      }

      CompoundTag association = actor.getPersistentData().getCompound("colonyautopilot:founding_grain_route");
      boolean returning = target.equals(hall.getID())
         && count(actor, Items.WHEAT) > 0
         && association.contains("soil")
         && association.getLong("hall") == hall.getID().asLong();
      if (WorkstationWalk.entityActive(level, hall.getID()) || !returning && !dryPlot(actor, hall, target) && !dryPlot(actor, hall, target.below())) {
         if (level.getBlockEntity(hall.getID()) instanceof TileEntityRack rack) {
            long[] plots = rack.getPersistentData().getLongArray("colonyautopilot:founding_wheat_plots");
            BlockPos plot = Arrays.stream(plots).anyMatch(value -> value == target.asLong()) ? target : target.below();
            boolean recorded = Arrays.stream(plots).anyMatch(value -> value == plot.asLong());
            if (returning || recorded && dryPlot(actor, hall, plot)) {
               BlockPos soil = returning ? BlockPos.of(association.getLong("soil")) : plot;
               FoundingGrain.Harvest paid = returning ? harvest(level, actor) : null;
               boolean paidReturn = paid != null && paid.hall().equals(hall.getID());
               if (paidReturn) {
                  soil = paid.soil();
                  rememberRoute(actor, hall, soil);
               }

               FoundingGrain.Journey journey = new FoundingGrain.Journey(
                  hall.getID(),
                  soil,
                  target,
                  false,
                  returning ? (paidReturn ? FoundingGrain.GrainTask.PAID_RETURN : FoundingGrain.GrainTask.RETURN) : FoundingGrain.GrainTask.PLOT
               );
               if (!current(level, actor, journey)) {
                  return false;
               }

               if (WorkstationWalk.activeDryFooting(level, actor) && HutRecipeProcurement.inReach(level, actor, target)) {
                  if (returning) {
                     plotApproaches.remove(actor);
                     return true;
                  }

                  int ready = activeReturn(colony, level, hall, actor, soil, WorkstationWalk.standingCell(level, actor));
                  if (ready < 0) {
                     defer(level, actor, soil);
                  }

                  if (ready <= 0) {
                     return false;
                  }

                  rememberRoute(actor, hall, soil);
                  return true;
               } else {
                  if (deferred(level, actor, returning ? target : soil)) {
                     return false;
                  }

                  if (returning) {
                     plotApproaches.remove(actor);
                     if (!takeSearch(level, actor)) {
                        return false;
                     } else if (WorkstationWalk.prepareDry(level, actor, target, false, false) == null) {
                        defer(level, actor, target);
                        return false;
                     } else {
                        FoundingFood.walkForGrain(level, actor, journey);
                        return false;
                     }
                  } else {
                     FoundingGrain.PlotApproach plan = plotApproaches.get(actor);
                     if (plan != null && plan.hall().equals(hall.getID()) && plan.soil().equals(soil) && plan.work().equals(target)) {
                        if (WorkstationWalk.entityActive(level, plan.stand()) && HutRecipeProcurement.visibleFromStand(level, plan.stand(), target)) {
                           int ready = activeReturn(colony, level, hall, actor, soil, plan.stand());
                           if (ready < 0) {
                              defer(level, actor, soil);
                              plotApproaches.remove(actor);
                              return false;
                           } else if (ready != 1 || !takeSearch(level, actor)) {
                              return false;
                           } else if (WorkstationWalk.prepareDry(level, actor, plan.stand(), true, false) == null) {
                              defer(level, actor, soil);
                              plotApproaches.remove(actor);
                              return false;
                           } else {
                              rememberRoute(actor, hall, soil);
                              FoundingFood.walkForGrain(
                                 level, actor, new FoundingGrain.Journey(hall.getID(), soil, plan.stand(), true, FoundingGrain.GrainTask.PLOT)
                              );
                              return false;
                           }
                        } else {
                           defer(level, actor, soil);
                           plotApproaches.remove(actor);
                           return false;
                        }
                     } else if (!takeSearch(level, actor)) {
                        return false;
                     } else {
                        BlockPos stand = WorkstationWalk.prepareDry(level, actor, target, false, false);
                        if (stand == null) {
                           defer(level, actor, soil);
                           plotApproaches.remove(actor);
                           return false;
                        } else {
                           plotApproaches.put(actor, new FoundingGrain.PlotApproach(hall.getID(), soil, target, stand));
                           WorkstationWalk.forgetDry(actor);
                           return false;
                        }
                     }
                  }
               }
            } else {
               return null;
            }
         } else {
            return returning ? false : null;
         }
      } else {
         return false;
      }
   }

    static BlockPos plotWork(ServerLevel level,AbstractEntityCitizen actor,Journey journey){
        if(journey==null || !journey.exact() || journey.task()!=GrainTask.PLOT){return null;}
        var plan=plotApproaches.get(actor);
        return plan!=null && plan.hall().equals(journey.hall()) && plan.soil().equals(journey.soil())
            && plan.stand().equals(journey.target()) && current(level,actor,journey)?plan.work():null;
    }

    static boolean continueDryHarvest(ServerLevel level,AbstractEntityCitizen actor,IBuilding hall,BlockPos harvested){
        var soil=harvested.below();
        if(!dryPlot(actor,hall,soil) || !(level.getBlockEntity(hall.getID()) instanceof TileEntityRack rack)
            || java.util.Arrays.stream(rack.getPersistentData().getLongArray(PLOTS)).noneMatch(value->value==soil.asLong())){return false;}
        var stand=WorkstationWalk.standingCell(level,actor);
        if(WorkstationWalk.activeDryFooting(level,actor) && WorkstationWalk.entityActive(level,soil)
            && WorkstationWalk.entityActive(level,soil.above()) && activeReturnReady(actor.getCitizenData().getColony(),level,hall,actor,stand)
            // Exact current footing is the usable-start shortcut, not a second search.
            && WorkstationWalk.prepareDry(level,actor,stand,true,false)!=null){
            FoundingFood.walkForGrain(level,actor,new Journey(hall.getID(),soil,stand,true,GrainTask.REVIEW));
        }
        return true;
    }

   static boolean current(ServerLevel level, AbstractEntityCitizen actor, FoundingGrain.Journey journey) {
      ICitizenData person = actor.getCitizenData();
      IColony colony = person == null ? null : person.getColony();
      ITownHall hall = colony == null ? null : (ITownHall)colony.getServerBuildingManager().getTownHall();
      if (hall == null
         || !hall.getID().equals(journey.hall())
         || !WorkstationWalk.entityActive(level, journey.hall())
         || !WorkstationWalk.entityActive(level, journey.target())
         || !WorkstationWalk.entityActive(level, WorkstationWalk.standingCell(level, actor))
         || DashboardSiteSettings.protectedBuilding(colony, journey.hall())
         || !(
            level.getBlockEntity(journey.hall()) instanceof TileEntityRack rack
               && colony.getPermissions().hasPermission(colony.getPermissions().getRankOwner(), Action.BREAK_BLOCKS)
               && colony.getPermissions().hasPermission(colony.getPermissions().getRankOwner(), Action.PLACE_BLOCKS)
         )) {
         return false;
      }

      if (journey.returning()) {
         CompoundTag association = actor.getPersistentData().getCompound("colonyautopilot:founding_grain_route");
         FoundingGrain.Harvest paid = journey.task() == FoundingGrain.GrainTask.PAID_RETURN ? harvest(level, actor) : null;
         return journey.task() != FoundingGrain.GrainTask.PAID_RETURN
               || paid != null
                  && paid.hall().equals(journey.hall())
                  && paid.soil().equals(journey.soil())
                  && harvestReturnAllowed(colony, level, hall, actor)
                  && HutRecipeProcurement.exportableFoundingGrain(actor, paid.sample()) > 0
            ? journey.target().equals(hall.getID())
               && count(actor, Items.WHEAT) > 0
               && association.getLong("hall") == hall.getID().asLong()
               && association.getLong("soil") == journey.soil().asLong()
               && colony.getPermissions().hasPermission(colony.getPermissions().getRankOwner(), Action.OPEN_CONTAINER)
               && level.mayInteract(HutPlacement.owner(colony, level), hall.getID())
               && ProtectedZones.footprintsFor(colony)
                  .stream()
                  .noneMatch(z -> z.intersects(hall.getID().getX(), hall.getID().getZ(), hall.getID().getX(), hall.getID().getZ()))
            : false;
      }

      BlockPos soil = journey.soil();
      if (WorkstationWalk.entityActive(level, soil)
         && WorkstationWalk.entityActive(level, soil.above())
         && allowed(colony, level, soil)
         && allowed(colony, level, soil.above())) {
         Set<Long> plots = Arrays.stream(rack.getPersistentData().getLongArray("colonyautopilot:founding_wheat_plots")).boxed().collect(Collectors.toSet());
         if (journey.bank()) {
            CompoundTag hint = actor.getPersistentData().getCompound("colonyautopilot:founding_bank_hint");
            return journey.exact()
               && journey.target().equals(soil.above())
               && hint.getInt("colony") == colony.getID()
               && hint.getLong("hall") == hall.getID().asLong()
               && hint.getLong("soil") == soil.asLong()
               && count(actor, Items.WHEAT_SEEDS) > 0
               && hasHoe(actor)
               && plots.size() < plotLimit(colony,level,hall)
               && activeReturnReady(colony, level, hall, actor, journey.target())
               && bankSoil(level, hall, soil, plots, p -> allowed(colony, level, p));
         }

         if (!plots.contains(soil.asLong()) || !level.getBlockState(soil).is(Blocks.FARMLAND)) {
            return false;
         }

         if (journey.task() == FoundingGrain.GrainTask.REVIEW) {
            return journey.exact() && journey.target().distSqr(soil) <= 25.0 && activeReturnReady(colony, level, hall, actor, journey.target());
         }

         BlockPos work = journey.target();
         if (journey.exact()) {
            FoundingGrain.PlotApproach plan = plotApproaches.get(actor);
            if (plan == null
               || !plan.hall().equals(hall.getID())
               || !plan.soil().equals(soil)
               || !plan.stand().equals(journey.target())
               || !HutRecipeProcurement.visibleFromStand(level, plan.stand(), plan.work())
               || !activeReturnReady(colony, level, hall, actor, plan.stand())) {
               return false;
            }

            work = plan.work();
         }

         BlockState crop = level.getBlockState(soil.above());
         return work.equals(soil) && crop.isAir() && count(actor, Items.WHEAT_SEEDS) > 0
            || work.equals(soil.above()) && crop.is(Blocks.WHEAT) && ((CropBlock)crop.getBlock()).isMaxAge(crop);
      } else {
         return false;
      }
   }

    static boolean continueJourney(ServerLevel level,AbstractEntityCitizen actor,Journey journey){
        var data=actor.getPersistentData().getCompound(GRAIN_PROGRESS);long now=level.getGameTime();
        var feet=WorkstationWalk.standingCell(level,actor);
        if(data.contains("tick") && data.getLong("tick")==now){return true;}
        if(!data.contains("tick") || data.getLong("tick")!=now-1 || data.getLong("target")!=journey.target().asLong()
            || data.getLong("hall")!=journey.hall().asLong() || data.getLong("feet")!=feet.asLong()
            || data.getLong("soil")!=journey.soil().asLong() || !data.getString("task").equals(journey.task().name())){
            data=new net.minecraft.nbt.CompoundTag();
        }
        data.putLong("tick",now);data.putLong("hall",journey.hall().asLong());data.putLong("target",journey.target().asLong());data.putLong("feet",feet.asLong());
        data.putLong("soil",journey.soil().asLong());data.putString("task",journey.task().name());
        int ticks=data.getInt("ticks")+1;
        if(ticks>=20){ticks=0;data.putInt("observations",data.getInt("observations")+1);}
        data.putInt("ticks",ticks);actor.getPersistentData().put(GRAIN_PROGRESS,data);
        if(data.getInt("observations")<24){return true;}
        unavailable(level,actor,journey);return false;
    }

    static void unavailable(ServerLevel level,AbstractEntityCitizen actor,Journey journey){
        defer(level,actor,journey.returning()?journey.target():journey.soil());
        if(journey.bank()){clearHint(actor);}
        plotApproaches.remove(actor);
        actor.getPersistentData().remove(GRAIN_PROGRESS);WorkstationWalk.forgetDry(actor);
    }

    private static BlockPos strictWorkSoil(ServerLevel level,AbstractEntityCitizen actor,BlockPos at){
        var colony=actor.getCitizenData().getColony();var hall=colony.getServerBuildingManager().getTownHall();
        if(hall==null || !(level.getBlockEntity(hall.getID()) instanceof TileEntityRack rack)){return null;}
        var plots=rack.getPersistentData().getLongArray(PLOTS);
        var plot=java.util.Arrays.stream(plots).anyMatch(value->value==at.asLong())?at:at.below();
        boolean registered=java.util.Arrays.stream(plots).anyMatch(value->value==plot.asLong());
        var hint=actor.getPersistentData().getCompound(BANK_HINT);
        var hinted=hint.contains("soil")?BlockPos.of(hint.getLong("soil")):null;
        boolean bank=hint.getInt("colony")==colony.getID() && hint.getLong("hall")==hall.getID().asLong()
            && hinted!=null && (hinted.equals(at)
                || hinted.above().equals(at) && level.getBlockState(at).is(Blocks.SHORT_GRASS));
        var soil=bank?hinted:plot;
        return bank || registered && dryPlot(actor,hall,soil)?soil:null;
    }

    private static boolean paidWorkReady(ServerLevel level,AbstractEntityCitizen actor,BlockPos at,boolean maySearch){
        var soil=strictWorkSoil(level,actor,at);
        if(soil==null){return true;}
        var colony=actor.getCitizenData().getColony();var hall=colony.getServerBuildingManager().getTownHall();
        if(!WorkstationWalk.activeDryFooting(level,actor) || !WorkstationWalk.entityActive(level,hall.getID())
            || !WorkstationWalk.entityActive(level,soil) || !WorkstationWalk.entityActive(level,soil.above())
            || DashboardSiteSettings.protectedBuilding(colony,hall.getID())
            || !colony.getPermissions().hasPermission(colony.getPermissions().getRankOwner(),Action.BREAK_BLOCKS)
            || !colony.getPermissions().hasPermission(colony.getPermissions().getRankOwner(),Action.PLACE_BLOCKS)
            || !allowed(colony,level,soil) || !allowed(colony,level,soil.above())){return false;}
        var stand=WorkstationWalk.standingCell(level,actor);
        return maySearch?activeReturn(colony,level,hall,actor,soil,stand)>0:activeReturnReady(colony,level,hall,actor,stand);
    }

    private static String use(ServerLevel level,AbstractEntityCitizen actor,net.minecraft.server.level.ServerPlayer owner,BlockPos at,int slot,String action){
        if(!FoundingFood.approachGrainTask(level,actor,at)){return "walking to the founding wheat plot";}
        if(!paidWorkReady(level,actor,at,true)){return "waiting for an active dry Hall return before working the founding wheat plot";}
        var bag=actor.getCitizenData().getInventory();
        var old=owner.getMainHandItem();
        try{
            owner.setItemInHand(InteractionHand.MAIN_HAND,bag.getStackInSlot(slot).copy());
            var used=owner.gameMode.useItemOn(owner,level,owner.getMainHandItem(),InteractionHand.MAIN_HAND,
                new BlockHitResult(Vec3.atCenterOf(at).add(0,.49,0),Direction.UP,at,false));
            bag.setStackInSlot(slot,owner.getMainHandItem().copy());
            if(used.consumesAction()){actor.swing(InteractionHand.MAIN_HAND);return action;}
            return null;
        }finally{owner.setItemInHand(InteractionHand.MAIN_HAND,old);}
    }

    private static String relieveSeedStorage(ServerLevel level,IColony colony,AbstractEntityCitizen actor,TileEntityRack rack,ItemStack seedStack){
        var storage=rack.getInventory();
        int seeds=0,empty=0;
        for(int slot=0;slot<storage.getSlots();slot++){
            var stack=storage.getStackInSlot(slot);
            if(stack.isEmpty()){empty++;}
            else if(ItemStack.isSameItemSameComponents(stack,seedStack)){seeds+=stack.getCount();}
        }
        if(empty>=2 || seeds<=128){return null;}
        var bag=actor.getCitizenData().getInventory();
        for(int slot=0;slot<storage.getSlots();slot++){
            var stack=storage.getStackInSlot(slot);
            if(!ItemStack.isSameItemSameComponents(stack,seedStack) || seeds-stack.getCount()<128
                || !ItemHandlerHelper.insertItemStacked(bag,stack.copy(),true).isEmpty()){continue;}
            if(!FoundingFood.approachGrainTask(level,actor,rack.getBlockPos())){return "walking to collect surplus seed and free Hall working storage";}
            var taken=storage.extractItem(slot,stack.getCount(),false);
            var remainder=ItemHandlerHelper.insertItemStacked(bag,taken,false);
            if(!remainder.isEmpty()){storage.insertItem(slot,remainder,false);}
            rack.setChanged();HutRecipeProcurement.stockChanged(colony);
            return "collected surplus seed; preserved the Hall planting reserve and freed working storage";
        }
        return null;
    }

    private static String storeSurplusSeed(ServerLevel level,IColony colony,AbstractEntityCitizen actor,TileEntityRack rack,ItemStack seedStack,int carriedSeeds){
        var storage=rack.getInventory();
        var bag=actor.getCitizenData().getInventory();
        int storedSeeds=0,empty=0;
        for(int slot=0;slot<storage.getSlots();slot++){
            var stack=storage.getStackInSlot(slot);
            if(stack.isEmpty()){empty++;}
            if(ItemStack.isSameItemSameComponents(stack,seedStack)){storedSeeds+=stack.getCount();}
        }
        boolean noGrainRoom=!ItemHandlerHelper.insertItemStacked(bag,new ItemStack(Items.WHEAT),true).isEmpty();
        // Keep two empty storage slots for grain and meals, but do not strand a
        // starving harvester merely because fewer than five slots remain.
        int movable=Math.min(carriedSeeds-64,noGrainRoom && empty>2?64:128-storedSeeds);
        for(int slot=0;movable>0 && slot<bag.getSlots();slot++){
            var stack=bag.getStackInSlot(slot);
            if(!ItemStack.isSameItemSameComponents(stack,seedStack)){continue;}
            var offer=stack.copyWithCount(Math.min(stack.getCount(),movable));
            int room=offer.getCount()-ItemHandlerHelper.insertItemStacked(storage,offer,true).getCount();
            if(room<=0){break;}
            if(!FoundingFood.approachGrainTask(level,actor,rack.getBlockPos())){return "returning surplus seed to colony storage";}
            var rest=ItemHandlerHelper.insertItemStacked(storage,offer.copyWithCount(room),false);
            int moved=room-rest.getCount();
            if(moved>0){
                bag.setStackInSlot(slot,stack.copyWithCount(stack.getCount()-moved));
                rack.setChanged();HutRecipeProcurement.stockChanged(colony);
                return "stored surplus seed to make room for the wheat harvest";
            }
        }
        return null;
    }

   private static String gather(ServerLevel level, IBuilding hall, AbstractEntityCitizen actor, ServerPlayer owner, BlockPos at) {
      if (level.getBlockState(at).is(Blocks.WHEAT)
         && !ItemHandlerHelper.insertItemStacked(actor.getCitizenData().getInventory(), new ItemStack(Items.WHEAT), true).isEmpty()) {
         return "waiting for room to carry wheat; leaving the ripe crop intact";
      }

      if (!FoundingFood.approachGrainTask(level, actor, at)) {
         return "citizen #"
            + actor.getCitizenData().getId()
            + " walking from "
            + actor.blockPosition().toShortString()
            + " to "
            + (level.getBlockState(at).is(Blocks.WHEAT) ? "ripe wheat" : "wild grass")
            + " at "
            + at.toShortString();
      }

      boolean strict = strictWorkSoil(level, actor, at) != null;
      if (!paidWorkReady(level, actor, at, true)) {
         return "waiting for an active dry Hall return before harvesting the founding wheat plot";
      }

      BlockState state = level.getBlockState(at);
      if (level.getGameRules().getBoolean(GameRules.RULE_DOBLOCKDROPS)
         && !((BreakEvent)NeoForge.EVENT_BUS.post(new BreakEvent(level, at, state, owner))).isCanceled()
         && level.getBlockState(at) == state) {
         if ((!strict || strictWorkSoil(level, actor, at) != null) && paidWorkReady(level, actor, at, false)) {
            List<ItemStack> drops = Block.getDrops(state, level, at, null, actor, ItemStack.EMPTY);
            if (!level.destroyBlock(at, false, actor)) {
               return null;
            }

            for (ItemStack drop : drops) {
               InventoryCitizen inventory = actor.getCitizenData().getInventory();
               int collect = drop.getCount();
               if (drop.is(Items.WHEAT_SEEDS)) {
                  int seeds = 0;

                  for (int slot = 0; slot < inventory.getSlots(); slot++) {
                     ItemStack stack = inventory.getStackInSlot(slot);
                     if (stack.is(Items.WHEAT_SEEDS)) {
                        seeds += stack.getCount();
                     }
                  }

                  collect = Math.clamp(64 - seeds, 0, collect);
               }

               ItemStack excess = ItemHandlerHelper.insertItemStacked(inventory, drop.copyWithCount(collect), false);
               if (state.is(Blocks.WHEAT) && drop.is(Items.WHEAT) && collect > excess.getCount()) {
                  harvested(level, hall, actor, at.below(), drop.copyWithCount(collect - excess.getCount()));
               }

               ItemStack rest = drop.copyWithCount(drop.getCount() - collect + excess.getCount());
               if (!rest.isEmpty()) {
                  Block.popResource(level, at, rest);
               }
            }

            actor.swing(InteractionHand.MAIN_HAND);
            return state.is(Blocks.WHEAT) ? "harvested the founding wheat plot" : "gathered wild grass for wheat seeds";
         } else {
            return "holding the founding crop until its active Hall return is restored";
         }
      } else {
         return null;
      }
   }

   private record Bank(BlockPos soil, boolean searched) {
   }

   private record BankReturn(BlockPos hall, BlockPos soil, BlockPos stand, FoundingQuarryAccess.Proof proof) {
   }

   enum GrainTask {
      BANK,
      PLOT,
      RETURN,
      PAID_RETURN,
      REVIEW;
   }

   private record Harvest(BlockPos hall, BlockPos soil, ItemStack sample, int count) {
   }

   record Journey(BlockPos hall, BlockPos soil, BlockPos target, boolean exact, FoundingGrain.GrainTask task) {
        boolean bank(){return task==GrainTask.BANK;}

      boolean returning() {
         return this.task == FoundingGrain.GrainTask.RETURN || this.task == FoundingGrain.GrainTask.PAID_RETURN;
      }
   }

   private record PlotApproach(BlockPos hall, BlockPos soil, BlockPos work, BlockPos stand) {
   }
}
