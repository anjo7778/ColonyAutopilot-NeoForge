// Colony Autopilot - created by Backwards - https://www.curseforge.com/members/backwards/projects - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import com.backwards.colonyautopilot.api.AddonApi;
import com.google.common.reflect.TypeToken;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.buildings.ISchematicProvider;
import com.minecolonies.api.colony.managers.interfaces.IStatisticsManager;
import com.minecolonies.api.colony.requestsystem.manager.IRequestManager;
import com.minecolonies.api.colony.requestsystem.request.IRequest;
import com.minecolonies.api.colony.requestsystem.request.RequestState;
import com.minecolonies.api.colony.requestsystem.requestable.IDeliverable;
import com.minecolonies.api.colony.requestsystem.requestable.StackList;
import com.minecolonies.api.colony.requestsystem.token.IToken;
import com.minecolonies.api.colony.requestsystem.token.StandardToken;
import com.minecolonies.api.crafting.ItemStorage;
import com.minecolonies.api.items.component.ColonyId;
import com.minecolonies.api.util.ItemStackUtils;
import com.minecolonies.core.colony.buildings.AbstractBuildingStructureBuilder;
import com.minecolonies.core.colony.buildings.modules.MinimumStockModule;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingBuilder;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingFarmer;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingUniversity;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingWareHouse;
import com.minecolonies.core.colony.crafting.CustomRecipeManager;
import com.minecolonies.core.colony.workorders.AbstractWorkOrder;
import com.minecolonies.core.colony.workorders.WorkOrderBuilding;
import com.minecolonies.core.tileentities.TileEntityRack;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.Map.Entry;
import java.util.function.Function;
import java.util.stream.Collectors;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import com.minecolonies.api.blocks.ModBlocks;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.ItemLike;
import net.minecraft.world.level.block.Block;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.common.crafting.SizedIngredient;
import net.neoforged.neoforge.event.OnDatapackSyncEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent.Post;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.IItemHandlerModifiable;
import com.minecolonies.api.util.constant.StatisticsConstants;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

final class ColonyEconomy {
   private static final int CADENCE = 200;
   private static final int MAX_MODELED_ITEMS = 12;
   static final int MAX_WAREHOUSE_SLOTS = 12288;
   private static final String INCOMPLETE_WAREHOUSE = "Warehouse stock review is incomplete (unavailable storage or storage scan limit)";
   private static final String CONTRACT_PREFIX = "Colony Autopilot production / ";
   private static final TypeToken<StackList> STACK_LIST = TypeToken.of(StackList.class);
   private final ConstructionPreflight construction;
   private final WorkshopDirector workshops;
   private final ResearchDirector research;
   private final ColonyRota rota = new ColonyRota();
   private final ColonyRota foundingWorkers = new ColonyRota();
   private final ColonyRota remedyWorkers = new ColonyRota();
   private final Map<ColonyId, String> foundingActivity = new HashMap<>();
   private final ColonyLogistics logistics = new ColonyLogistics();
   private final ProductionMonitoring monitoring = new ProductionMonitoring();
   private final Map<ColonyId, List<String>> reports = new HashMap<>();
   private final Map<ColonyId, ColonyEconomy.CitySupplies> citySupplies = new HashMap<>();
   private final Map<ColonyId, StrategicForecast.Economy> strategyForecasts = new HashMap<>();
   private final Map<ColonyId, List<String>> emergencyReports = new HashMap<>();
   private final Map<ColonyId, ColonyEconomy.ReserveReview> emergencyFloors = new HashMap<>();
   private final Map<ColonyId, ColonyEconomy.OperatingReview> operatingFloors = new HashMap<>();
   private final Map<ColonyId, ColonyEconomy.Activity> activity = new HashMap<>();
   private final Map<ColonyId, ColonyEconomy.WarehouseStock> warehouseScans = new HashMap<>();
   private int ticks;

   ColonyEconomy(ConstructionPreflight construction, WorkshopDirector workshops, ResearchDirector research) {
      this.construction = construction;
      this.workshops = workshops;
      this.research = research;
      construction.setWarehouseAvailability(this::adjustConstructionStock);
      workshops.setAvailableInputs(this::availableRecruitmentStock);
      HutRecipeProcurement.useEconomy(this);
      StockPolicyPickup.useEconomy(this);
      EarlyCitizenCare.useEconomy(this);
   }

   List<RegistryRecipes.Template> hutTableRecipes(ServerLevel level, ItemStack wanted) {
      return this.workshops.tableRecipes(level, wanted);
   }

   boolean preparingTavern(IColony colony) {
      var project = this.construction.priorityPreparation(colony);
      return project != null && project.hut() == ModBlocks.blockHutTavern;
   }

   ColonyEconomy.PreparedTable firstUniversityTable(IColony colony) {
      ConstructionPreflight.PreparedProject project = this.construction.priorityPreparation(colony);
      if (project == null) {
         return null;
      }

      // A single campfire competes with bulk furnace refills for the
      // same fuel. Only promote it while unreserved fuel is available.
      ItemStack fire = new ItemStack(Items.CAMPFIRE);
      int fires = project.missing().getOrDefault(key(fire), 0);
      if (fires > 0 && this.preparedTableEligible(colony, fire)) {
         var available = this.availableHutCraftStock(colony, null);
         if (available.getOrDefault(key(new ItemStack(Items.COAL)), 0) > 0
               || available.getOrDefault(key(new ItemStack(Items.CHARCOAL)), 0) > 0) {
            return new ColonyEconomy.PreparedTable(project, fire.copyWithCount(fires));
         }
      }

      for (Entry<ItemStorage, Integer> debt : project.missing()
         .entrySet()
         .stream()
         .sorted(
            Entry.<ItemStorage, Integer>comparingByValue()
               .reversed()
               .thenComparing(entry -> BuiltInRegistries.ITEM.getKey(((ItemStorage)entry.getKey()).getItemStack().getItem()))
         )
         .limit(12L)
         .toList()) {
         ItemStack wanted = debt.getKey().getItemStack().copyWithCount(debt.getValue());
         if (this.preparedTableEligible(colony, wanted)) {
            return new ColonyEconomy.PreparedTable(project, wanted);
         }
      }

      return null;
   }

   ColonyEconomy.PreparedTable currentPreparedTable(IColony colony, ColonyEconomy.PreparedTable expected) {
      if (expected == null) {
         return null;
      } else {
         ConstructionPreflight.PreparedProject project = this.construction.currentPreparedProject(colony, expected.project());
         ConstructionPreflight.PreparedProject essential = this.construction.priorityPreparation(colony);
         if (project != null && essential != null && essential.position().equals(project.position())) {
            int remaining = project.missing().getOrDefault(key(expected.wanted()), 0);
            return remaining > 0 && this.preparedTableEligible(colony, expected.wanted())
               ? new ColonyEconomy.PreparedTable(project, expected.wanted().copyWithCount(remaining))
               : null;
         } else {
            return null;
         }
      }
   }

   private boolean preparedTableEligible(IColony colony, ItemStack wanted) {
      return colony.getWorld() instanceof ServerLevel level
            && AutopilotConfig.live(colony, AutopilotConfig.DISCOVER_RECIPES)
            && wanted.getItem() instanceof BlockItem
            && (BuiltInRegistries.ITEM.getKey(wanted.getItem()).getNamespace().equals("minecraft") || wanted.is(ModBlocks.blockRack.asItem())
               || BuiltInRegistries.ITEM.getKey(wanted.getItem()).toString().equals("domum_ornamentum:blockbarreldeco_onside"))
            && ItemStack.isSameItemSameComponents(wanted, new ItemStack(wanted.getItem()))
            && this.hutTableRecipes(level, wanted).stream().anyMatch(ColonyEconomy::ordinaryPreparedTableRecipe)
         ? this.preparedHandCraft(colony, wanted)
         : false;
   }

   boolean preparedHandCraft(IColony colony, ItemStack wanted) {
      // The first extra Mine needs a rack before the colony can research
      // smithing. Knowing the rack alone does not make its nuggets available.
      return !this.preparedNativeWorkshopReady(colony, wanted)
         || wanted.is(ModBlocks.blockRack.asItem()) && !this.preparedNativeWorkshopReady(colony, new ItemStack(Items.IRON_NUGGET))
            && this.availableHutCraftStock(colony, null).getOrDefault(key(new ItemStack(Items.IRON_NUGGET)), 0) < 2;
   }

   boolean preparedNativeWorkshopReady(IColony colony, ItemStack wanted) {
      return this.workshops
         .recipeOptions(colony, wanted)
         .options()
         .stream()
         .anyMatch(option -> !DashboardSiteSettings.protectedBuilding(colony, option.building().getID()));
   }

   static boolean ordinaryPreparedTableRecipe(RegistryRecipes.Template recipe) {
      return recipe.recipe() instanceof CraftingRecipe
         && !recipe.recipe().isSpecial()
         && recipe.grid() <= 3
         && (recipe.id().getNamespace().equals("minecraft")
               && BuiltInRegistries.ITEM.getKey(recipe.output().getItem()).getNamespace().equals("minecraft")
               && CustomRecipeManager.getInstance().getRecipeByOutput(recipe.output().getItem()).isEmpty()
            || recipe.id().equals(BuiltInRegistries.ITEM.getKey(recipe.output().getItem()))
               && (recipe.id().toString().equals("minecolonies:blockminecoloniesrack")
                  || recipe.id().toString().equals("domum_ornamentum:blockbarreldeco_onside")
                  || recipe.id().toString().equals("structurize:sceptergold")));
   }

   String foundingWorkshop(IColony colony, ItemStack wanted) {
      ProductionRecipes.Query query = this.workshops.recipeOptions(colony, wanted);

      for (ProductionRecipes.Option option : query.options()) {
         if (!DashboardSiteSettings.protectedBuilding(colony, option.building().getID())) {
            if (option.alreadyKnown()) {
               return option.worker() + " knows the requested " + wanted.getHoverName().getString() + " recipe";
            }

            if (AutopilotConfig.productionPlanning(colony)
               && AutopilotConfig.live(colony, AutopilotConfig.DISCOVER_RECIPES)
               && GovernorSettings.permits(colony, StrategicPolicy.Category.SPENDING)) {
               ProductionRecipes.Result result = this.workshops.learnRecipe(colony, option);
               if (result.message() != null) {
                  return result.message();
               }
            }
         }
      }

      return query.reason() == null ? "waiting for an authorized workshop to learn " + wanted.getHoverName().getString() : query.reason();
   }

   List<Block> foundingMaterialWorkshops(IColony colony, ServerLevel level, ItemStack wanted) {
      return AutopilotConfig.live(colony, AutopilotConfig.DISCOVER_RECIPES) ? this.workshops.foundingMaterialWorkshops(level, wanted) : List.of();
   }

   ConstructionPreflight.Project foundingMaterialProject(IColony colony) {
      return this.construction.foundingMaterialProject(colony);
   }

   boolean currentFoundingMaterialProject(IColony colony, ConstructionPreflight.Project project) {
      return this.construction.currentFoundingMaterialProject(colony, project);
   }

   ConstructionPreflight.RawMaterialProject rawMaterialProject(IColony colony) {
      return this.construction.rawMaterialProject(colony);
   }

   ConstructionPreflight.RawMaterialProject currentRawMaterialProject(IColony colony, ConstructionPreflight.RawMaterialProject project) {
      return this.construction.currentRawMaterialProject(colony, project);
   }

   boolean rawMaterialSourceAllowed(IColony colony, BlockPos at) {
      return this.construction.rawMaterialSourceAllowed(colony, at);
   }

   void hutSupplyChanged(IColony colony) {
      this.warehouseScans.remove(ColonyAutopilot.colonyKey(colony));
      this.construction.invalidateStock(colony);
   }

   void subscribeToMineColonies() {
      this.logistics.subscribeToMineColonies(colony -> {
         ColonyId id = ColonyAutopilot.colonyKey(colony);
         this.warehouseScans.remove(id);
         this.reports.remove(id);
         this.citySupplies.remove(id);
         this.strategyForecasts.remove(id);
         this.emergencyFloors.remove(id);
         this.operatingFloors.remove(id);
         this.construction.invalidateStock(colony);
         if (colony.getWorld() instanceof ServerLevel level) {
            this.rota.add(level.getServer(), colony);
         }
      });
   }

   @SubscribeEvent
   public void start(ServerStartedEvent event) {
      HutRecipeProcurement.clearKitApproaches();
      CitizenWoodConversion.clear();
      this.foundingActivity.clear();
      this.reports.clear();
      this.citySupplies.clear();
      this.strategyForecasts.clear();
      this.emergencyReports.clear();
      this.emergencyFloors.clear();
      this.operatingFloors.clear();
      this.activity.clear();
      this.warehouseScans.clear();
      this.monitoring.clear();
      this.logistics.clear();
      this.ticks = 0;
   }

   @SubscribeEvent
   public void onDatapackSync(OnDatapackSyncEvent event) {
      if (event.getPlayer() == null) {
         HutRecipeProcurement.clearKitApproaches();
         CitizenWoodConversion.clear();
         this.construction.clear();
         this.reports.clear();
         this.citySupplies.clear();
         this.strategyForecasts.clear();
         this.emergencyFloors.clear();
         this.operatingFloors.clear();
         this.warehouseScans.clear();
         this.monitoring.clear();
         this.logistics.clear();
      }
   }

   @SubscribeEvent
   public void tick(Post event) {
      if (AutopilotConfig.masterOn()) {
         if (++this.ticks >= 200) {
            this.ticks = 0;
            Set<ColonyId> live = this.rota.fill(event.getServer());
            this.reports.keySet().retainAll(live);
            this.foundingActivity.keySet().retainAll(live);
            this.citySupplies.keySet().retainAll(live);
            this.strategyForecasts.keySet().retainAll(live);
            this.emergencyReports.keySet().retainAll(live);
            this.emergencyFloors.keySet().retainAll(live);
            this.operatingFloors.keySet().retainAll(live);
            this.activity.keySet().retainAll(live);
            this.warehouseScans.keySet().retainAll(live);
            this.logistics.retainColonies(live);
            this.monitoring.retain(live);
         }

         if (event.getServer().getTickCount() % 20 == 0 && TickBudget.optional()) {
            HutRecipeProcurement.finishKitApproaches(event.getServer());
            IColony garden = this.remedyWorkers.next(event.getServer());
            if (garden != null && garden.getWorld() instanceof ServerLevel world && world.isLoaded(garden.getCenter())
                  && (AutopilotConfig.live(garden, AutopilotConfig.PAID_REMEDY_CROP)
                     || AutopilotConfig.live(garden, AutopilotConfig.RIPE_FIELD_PICKING)) && AutopilotConfig.productionPlanning(garden)) {
               try {
                  RemedyCrop.tend(this, garden, world);
                  this.remedyWorkers.add(event.getServer(), garden);
               } catch (RuntimeException e) {
                  ColonyAutopilot.LOGGER.warn("[{}] Remedy crop review interrupted", garden.getName(), e);
               }
            }
            IColony active = this.foundingWorkers.next(event.getServer());
            if (active != null
               && active.getWorld() instanceof ServerLevel level
               && level.isLoaded(active.getCenter())
               && AutopilotConfig.productionPlanning(active)) {
               String outcome;
               try (ColonyJobTrace.Job trace = ColonyJobTrace.begin("founding construction supplies")) {
                  outcome = HutRecipeProcurement.supplyFirstBuilder(active, level);
               } catch (RuntimeException e) {
                  ColonyAutopilot.LOGGER.warn("[{}] Founding supply review interrupted", active.getName(), e);
                  outcome = "waiting to retry the interrupted founding supply review";
               }

               ColonyId key = ColonyAutopilot.colonyKey(active);
               if (outcome != null) {
                  this.foundingActivity.put(key, outcome);
                  boolean hungryFounders = outcome.startsWith("waiting for an available founding adult")
                     && active.getCitizenManager()
                        .getCitizens()
                        .stream()
                        .limit(512L)
                        .anyMatch(
                           c -> !c.isChild()
                              && !c.isPaused()
                              && !c.isAsleep()
                              && (
                                 c.getSaturation() < 8.0
                                    || c.getWorkBuilding() instanceof BuildingFarmer
                                       && FoundingFood.canTendFoundingPlot(level, c)
                                       && FoundingFood.earlyField(active, level, (IBuilding)active.getServerBuildingManager().getTownHall())
                              )
                        );
                  if (hungryFounders || !outcome.startsWith("waiting") && !outcome.contains("needs reachable")) {
                     this.foundingWorkers.add(event.getServer(), active);
                  }
               } else {
                  this.foundingActivity.remove(key);
               }
            }
         }

         IColony colony = this.rota.next(event.getServer());
         if (colony != null && colony.getWorld() instanceof ServerLevel level && level.isLoaded(colony.getCenter())) {
            try (ColonyJobTrace.Job trace = ColonyJobTrace.begin("economy and logistics")) {
               if (EmergencyDirector.enabled(colony)) {
                  if (GovernorSettings.permits(colony, StrategicPolicy.Category.SPENDING)) {
                     this.emergencyReports.put(ColonyAutopilot.colonyKey(colony), this.respondToEmergency(colony));
                  }
               } else {
                  ColonyId id = ColonyAutopilot.colonyKey(colony);
                  this.emergencyReports.remove(id);
                  this.emergencyFloors.remove(id);
               }

               if (AutopilotConfig.productionPlanning(colony)) {
                  this.evaluate(colony);
               } else {
                  this.reports.remove(ColonyAutopilot.colonyKey(colony));
                  this.citySupplies.remove(ColonyAutopilot.colonyKey(colony));
                  this.strategyForecasts.remove(ColonyAutopilot.colonyKey(colony));
                  this.activity.remove(ColonyAutopilot.colonyKey(colony));
                  cancelObsolete(colony, List.of(), true);
               }
            } catch (RuntimeException e) {
               ColonyAutopilot.LOGGER.warn("Production planning failed for colony {}", colony.getName(), e);
            }
         }
      }
   }

   List<String> status(IColony colony) {
      if (!AutopilotConfig.productionPlanning(colony)) {
         return List.of();
      }

      List<String> lines = new ArrayList<>(this.reports.getOrDefault(ColonyAutopilot.colonyKey(colony), List.of()));
      lines.addAll(this.logistics.status(colony));
      return List.copyOf(lines);
   }

   ColonyLogistics.Snapshot emergencyLogistics(IColony colony) {
      return this.logistics.cached(colony);
   }

   ColonyLogistics.Snapshot dashboardLogistics(IColony colony, boolean allowScan) {
      return allowScan ? this.logistics.dashboardSnapshot(colony) : this.logistics.cached(colony);
   }

   long dashboardLogisticsTick(IColony colony, ColonyLogistics.Snapshot observed, long now) {
      return this.logistics.dashboardSnapshotTick(colony, observed, now);
   }

   List<String> observedProduction(IColony colony) {
      return AutopilotConfig.productionPlanning(colony) ? this.reports.getOrDefault(ColonyAutopilot.colonyKey(colony), List.of()) : List.of();
   }

   StrategicForecast.Economy strategyForecast(IColony colony) {
      StrategicForecast.Economy view = this.strategyForecasts.get(ColonyAutopilot.colonyKey(colony));
      return view != null && colony.getWorld().getGameTime() >= view.sampledAt()
            && colony.getWorld().getGameTime() - view.sampledAt() <= 600L ? view : null;
   }

   List<String> emergencySupplyStatus(IColony colony) {
      return EmergencyDirector.enabled(colony) ? this.emergencyReports.getOrDefault(ColonyAutopilot.colonyKey(colony), List.of()) : List.of();
   }

   ColonyEconomy.CitySupplies citySupplies(IColony colony) {
      return AutopilotConfig.productionPlanning(colony)
         ? this.citySupplies.getOrDefault(ColonyAutopilot.colonyKey(colony), ColonyEconomy.CitySupplies.UNKNOWN)
         : ColonyEconomy.CitySupplies.UNKNOWN;
   }

   void workScheduled(IColony colony, BlockPos site, List<ItemStack> bill) {
      if ((AutopilotConfig.productionPlanning(colony) || EmergencyDirector.enabled(colony))
         && !bill.isEmpty()
         && colony.getWorld() instanceof ServerLevel level) {
         ColonyGrounds.get(level).commitConstruction(colony.getID(), site, bill);
         this.construction.invalidateStock(colony);
      }
   }

   private void adjustConstructionStock(IColony colony, Map<ItemStorage, Integer> stock) {
      if (AutopilotConfig.productionPlanning(colony) || EmergencyDirector.enabled(colony)) {
         this.reservePendingWork(colony, stock);
         this.reserveOperatingFloors(colony, stock);
         this.reserveDeliveryStock(colony, stock);
         AddonRuntime.reserve(colony, stock, null);
      }
   }

   private void reservePendingWork(IColony colony, Map<ItemStorage, Integer> stock) {
      if (colony.getWorld() instanceof ServerLevel level) {
         ColonyGrounds grounds = ColonyGrounds.get(level);
         Map<BlockPos, List<ItemStack>> commitments = grounds.constructionCommitments(colony.getID());
         if (!commitments.isEmpty()) {
            Set<BlockPos> active = colony.getWorkManager()
               .getWorkOrdersOfType(WorkOrderBuilding.class)
               .stream()
               .<BlockPos>map(AbstractWorkOrder::getLocation)
               .collect(Collectors.toSet());
            Set<BlockPos> accounted = colony.getServerBuildingManager()
               .getBuildings()
               .values()
               .stream()
               .filter(AbstractBuildingStructureBuilder.class::isInstance)
               .map(AbstractBuildingStructureBuilder.class::cast)
               .filter(builder -> builder.hasWorkOrder() && !builder.getNeededResources().isEmpty())
               .map(builder -> builder.getWorkOrder().getLocation())
               .collect(Collectors.toSet());
            active.removeAll(accounted);
            grounds.retainConstruction(colony.getID(), active);
            commitments.values().forEach(bill -> ConstructionStock.reserve(stock, count((List<ItemStack>)bill)));
         }
      }
   }

    private void reserveDeliveryStock(final IColony colony, final Map<ItemStorage, Integer> stock)
    {
        if (!(colony.getWorld() instanceof ServerLevel level))
        {
            return;
        }
        // If a Courier has removed a stack from its rack already, it is outside warehouse stock.
        final var sharedStock = SharedSchematicBuilders.fundedStock(colony);
        final Map<BlockPos, Map<ItemStorage, Integer>> atRack = new HashMap<>();
        for (final var delivery : logistics.snapshot(colony).warehouseDeliveries())
        {
            final ItemStack cargo = delivery.stack();
            final ItemStorage item = key(cargo);
            if (colony.getServerBuildingManager().getBuilding(delivery.destination()) instanceof AbstractBuildingStructureBuilder builder
                  && builder.hasWorkOrder() && builder.getNeededResources().values().stream()
                       .filter(resource -> key(resource.getItemStack()).equals(item)).mapToInt(resource -> resource.getAmount()).sum()
                    > sharedStock.forLead().getOrDefault(builder, List.of()).stream()
                       .filter(stack -> key(stack).equals(item)).mapToInt(ItemStack::getCount).sum())
            {
                continue;
            }
            final BlockPos source = delivery.sourceRack();
            final Map<ItemStorage, Integer> available = atRack.computeIfAbsent(source, pos -> {
                final Map<ItemStorage, Integer> rackStock = new HashMap<>();
                if (level.isLoaded(pos) && level.getBlockEntity(pos) instanceof TileEntityRack rack)
                {
                    final var inventory = rack.getInventory();
                    for (int slot = 0; slot < inventory.getSlots(); slot++)
                    {
                        final ItemStack stack = inventory.getStackInSlot(slot);
                        if (!stack.isEmpty())
                        {
                            rackStock.merge(key(stack), stack.getCount(), Integer::sum);
                        }
                    }
                }
                return rackStock;
            });
            final int units = Math.min(available.getOrDefault(item, 0), cargo.getCount());
            available.put(item, available.getOrDefault(item, 0) - units);
            stock.computeIfPresent(item, (key, quantity) -> Math.max(0, quantity - units));
        }
    }

   private boolean logisticsHasCapacity(IColony colony) {
      ColonyLogistics.Snapshot storage = this.logistics.snapshot(colony);
      return !storage.storageLimited() && storage.emptySlots() > 0;
   }

   Map<Item, Integer> researchReserveTargets(IColony colony) {
      return Map.copyOf(this.essentialFloors(colony));
   }

    Map<Item, Integer> researchPolicyReserveTargets(final IColony colony)
    {
        return Map.copyOf(withStockPolicyFloors(colony, new HashMap<>()));
    }

   Map<ItemStorage, Integer> researchObservedStock(IColony colony) {
      ColonyEconomy.WarehouseStock snapshot = this.warehouseStock(colony);
      return snapshot.complete() ? Map.copyOf(snapshot.total()) : null;
   }

   private Map<Item, Integer> essentialFloors(IColony colony) {
      return withStockPolicyFloors(colony, this.automaticFloors(colony));
   }

    private static Map<Item, Integer> withStockPolicyFloors(final IColony colony, final Map<Item, Integer> floors)
    {
        if (colony.getWorld() instanceof ServerLevel level)
        {
            FiniteStockPolicy.reconcile(ColonyGrounds.get(level).stockPolicies(colony.getID()).values()).forEach((id, band) ->
              BuiltInRegistries.ITEM.getOptional(net.minecraft.resources.ResourceLocation.parse(id))
                .filter(item -> item != Items.AIR).ifPresent(item -> floors.merge(item, band.minimum(), Math::max)));
        }
        return floors;
    }

   private Map<Item, Integer> automaticFloors(IColony colony) {
      int scale = AutopilotConfig.get(colony, AutopilotConfig.SCALE_RESERVES) ? Math.max(1, (colony.getCitizenManager().getCurrentCitizenCount() + 9) / 10) : 1;
      int tools = scale * AutopilotConfig.get(colony, AutopilotConfig.TOOL_RESERVE);
      Map<Item, Integer> base = new HashMap<>(
         Map.of(
            Items.OAK_LOG,
            scale * AutopilotConfig.get(colony, AutopilotConfig.WOOD_RESERVE),
            Items.COBBLESTONE,
            scale * AutopilotConfig.get(colony, AutopilotConfig.STONE_RESERVE),
            Items.IRON_INGOT,
            scale * AutopilotConfig.get(colony, AutopilotConfig.IRON_RESERVE),
            Items.BREAD,
            scale * AutopilotConfig.get(colony, AutopilotConfig.FOOD_RESERVE),
            Items.COAL,
            scale * AutopilotConfig.get(colony, AutopilotConfig.FUEL_RESERVE)
         )
      );
      ToolProgression.reserveTools(colony).forEach(item -> base.put(item, tools));
      this.emergencyFloors(colony).forEach((item, amount) -> base.merge(item, amount, Math::max));
      if (!AutopilotConfig.get(colony, AutopilotConfig.ADAPT_RESERVES)) {
         return base;
      }

      Map<Item, Integer> projected = new HashMap<>();

      for (ConstructionPreflight.Project project : this.construction.upcoming(colony, AutopilotConfig.get(colony, AutopilotConfig.PROJECT_FORECAST_LIMIT))) {
         project.needed().forEach(stack -> projected.merge(stack.getItem(), stack.getCount(), Integer::sum));
      }

      Map<Item, Integer> floors = new HashMap<>();
      base.forEach((item, amount) -> floors.put(item, adaptiveFloor(amount, projected.getOrDefault(item, 0))));
      OperatingReserves.Review operating = this.operatingFloors(colony);
      operating.inputs().forEach((item, amount) -> floors.merge(item, amount, Math::max));
      int baseFood = base.get(Items.BREAD);
      floors.merge(Items.BREAD, baseFood + Math.min(baseFood, Math.ceilDiv(operating.breadServed(), 2)), Math::max);
      return floors;
   }

   private OperatingReserves.Review operatingFloors(IColony colony) {
      ColonyId key = ColonyAutopilot.colonyKey(colony);
      long now = colony.getWorld().getGameTime();
      ColonyEconomy.OperatingReview previous = this.operatingFloors.get(key);
      if (previous != null && previous.expires() > now) {
         return previous.snapshot();
      }

      OperatingReserves.Review floors = OperatingReserves.review(colony);
      this.operatingFloors.put(key, new ColonyEconomy.OperatingReview(now + 200L, floors));
      return floors;
   }

   private Map<Item, Integer> emergencyFloors(IColony colony) {
      if (!EmergencyDirector.enabled(colony)) {
         return Map.of();
      }

      ColonyId key = ColonyAutopilot.colonyKey(colony);
      long now = colony.getWorld().getGameTime();
      ColonyEconomy.ReserveReview previous = this.emergencyFloors.get(key);
      if (previous != null && previous.expires() > now) {
         return previous.floors();
      }

      Map<Item, Integer> sampled = new HashMap<>();
      EmergencySupplies.addReserveFloors(colony, sampled);
      Map<Item, Integer> floors = Map.copyOf(sampled);
      this.emergencyFloors.put(key, new ColonyEconomy.ReserveReview(now + 200L, floors));
      return floors;
   }

   private List<String> respondToEmergency(IColony colony) {
      ColonyLogistics.Snapshot routeState = this.logistics.snapshot(colony);
      List<String> status = new ArrayList<>();
      Map<Item, Integer> addedFloors = this.emergencyFloors(colony);
      if (!addedFloors.isEmpty()) {
         status.add("Strategic reserves · " + addedFloors.size() + " medicine or replacement guard item types protected for colony planning");
      }

      if (!EmergencyDirector.active(colony, EmergencyDirector.Kind.MEDICAL) && !EmergencyDirector.active(colony, EmergencyDirector.Kind.FOOD)) {
         return List.copyOf(status);
      }

      if (!routeState.storageLimited() && !routeState.requestsLimited()) {
         ColonyEconomy.WarehouseStock warehouse = this.warehouseStock(colony);
         if (!warehouse.complete()) {
            status.add("Emergency supplies · Warehouse stock review is incomplete (unavailable storage or storage scan limit); new supply requests deferred");
            return List.copyOf(status);
         }

         Map<ItemStorage, Integer> stock = new LinkedHashMap<>(warehouse.total());
         this.reservePendingWork(colony, stock);
         reserveActiveBuilderNeeds(colony, stock);
         this.reserveDeliveryStock(colony, stock);
         EmergencySupplies.Review review = EmergencySupplies.review(colony, stock);
         status.addAll(review.status());
         if (review.orders().isEmpty()) {
            return List.copyOf(status);
         }

         if (routeState.availableCouriers() != 0 && routeState.warehouseCount() != 0) {
            for (EmergencySupplies.Order order : review.orders()) {
               String item = order.item().getHoverName().getString();
               int receiving = EmergencySupplies.freeSpace(order.destination(), order.item(), Math.min(order.shortage(), order.item().getMaxStackSize()));
               if (receiving <= 0) {
                  status.add("Emergency " + order.purpose() + " · " + item + " needs free space in the receiving hut");
               } else {
                  ResearchSupplyRequests.RequestPlan plan = researchStockRequest(List.of(order.item()), receiving, warehouse.byWarehouse(), stock);
                  if (plan.limit() > 0) {
                     submitEmergencyOrder(order, plan.limit(), plan.leaveBehind());
                     status.add("Emergency " + order.purpose() + " · requested " + plan.limit() + " × " + item + " through the native Courier");
                     break;
                  }

                  if (warehouse.total().getOrDefault(key(order.item()), 0) > 0) {
                     status.add("Emergency " + order.purpose() + " · " + item + " is committed to an outstanding project or delivery");
                  } else {
                     Map<ItemStorage, Integer> ingredients = new LinkedHashMap<>(stock);
                     this.reserveOperatingFloors(colony, ingredients);
                     SupplyChain.Decision<ProductionRecipes.Option> production = this.plan(colony, order.item().copyWithCount(receiving), ingredients, true);
                     if (production.deterministic() && !production.recipes().isEmpty() && this.activate(colony, production)) {
                        submitEmergencyOrder(order, receiving, 0);
                        status.add("Emergency " + order.purpose() + " · requested " + receiving + " × " + item + " from native production");
                        break;
                     }

                     status.add("Emergency " + order.purpose() + " · " + item + " · " + describe(production));
                     if (status.size() >= 5) {
                        break;
                     }
                  }
               }
            }

            return List.copyOf(status);
         } else {
            status.add("Emergency supplies · waiting for a loaded Warehouse and an available Courier");
            return List.copyOf(status);
         }
      } else {
         status.add("Emergency supplies · waiting for a complete Warehouse and request review");
         return List.copyOf(status);
      }
   }

   private static void submitEmergencyOrder(EmergencySupplies.Order order, int count, int leaveBehind) {
      String purpose = "Colony Autopilot emergency / " + order.purpose() + " / " + order.item().getDescriptionId();
      order.destination().createRequest(ResearchSupplyRequests.newRequest(List.of(order.item()), purpose, count, leaveBehind), true);
   }

    static int adaptiveFloor(final int base, final int projected)
    {
        return base + Math.min(base, Math.ceilDiv(Math.max(0, projected), 4));
    }

   static <T> void reserveFloors(Map<T, Integer> stock, Map<?, Integer> floors, Function<T, ?> group) {
      Map<Object, Integer> remaining = new HashMap<>((Map<? extends Object, ? extends Integer>)floors);
      stock.replaceAll((key, amount) -> {
         Object material = group.apply((T)key);
         int floor = remaining.getOrDefault(material, 0);
         int taken = Math.min(floor, amount);
         if (taken > 0) {
            remaining.put(material, floor - taken);
         }

         return amount - taken;
      });
   }

    private static void reserveFloors(final Map<ItemStorage, Integer> stock, final Map<Item, Integer> floors)
    {
        reserveFloors(stock, floors, ItemStorage::getItem);
    }

   private void reserveOperatingFloors(IColony colony, Map<ItemStorage, Integer> stock) {
      reserveOperatingFloors(stock, this.automaticFloors(colony), withStockPolicyFloors(colony, new HashMap<>()));
   }

   static void reserveOperatingFloors(Map<ItemStorage, Integer> stock, Map<Item, Integer> automatic, Map<Item, Integer> policies) {
      HashMap<Item, Integer> remaining = new HashMap<>(automatic);
      policies.forEach((item, floor) -> {
         ItemStorage sample = key(new ItemStack(item));
         int taken = Math.min(Math.max(0, stock.getOrDefault(sample, 0)), floor);
         if (taken > 0) {
            stock.computeIfPresent(sample, (ignored, amount) -> amount - taken);
            remaining.computeIfPresent(item, (ignored, amount) -> Math.max(0, amount - taken));
         }
      });
      reserveFloors(stock, remaining);
   }

    private static Map<ItemStorage, Integer> count(final List<ItemStack> stacks)
    {
        final Map<ItemStorage, Integer> counts = new LinkedHashMap<>();
        for (final ItemStack stack : stacks)
        {
            if (!stack.isEmpty())
            {
                counts.merge(key(stack), stack.getCount(), Integer::sum);
            }
        }
        return counts;
    }

    static ItemStorage key(final ItemStack stack)
    {
        return new ItemStorage(stack.copyWithCount(1), false, false);
    }

    private static List<IBuilding> warehouses(final IColony colony)
    {
        return registeredWarehouses(colony).stream().filter(warehouse -> warehouse.getTileEntity() != null && warehouse.getItemHandlerCap() != null).toList();
    }

   static List<IBuilding> registeredWarehouses(IColony colony) {
      return colony.getServerBuildingManager()
         .getBuildings()
         .values()
         .stream()
         .filter(building -> building instanceof BuildingWareHouse && building.getBuildingLevel() > 0 && !UpgradeDirector.tornDown(building))
         .sorted(Comparator.comparing(ISchematicProvider::getID))
         .toList();
   }

   private String monitorActivity(IColony colony, ColonyLogistics.Snapshot snapshot) {
      ColonyId id = ColonyAutopilot.colonyKey(colony);
      long now = colony.getWorld().getGameTime();
      IStatisticsManager stats = colony.getStatisticsManager();
      int crafted = stats.getStatTotal("items_crafted");
      int delivered = stats.getStatTotal("items_delivered");
      ColonyEconomy.Activity previous = this.activity.get(id);
      if (previous != null && now >= previous.tick() && crafted >= previous.crafted() && delivered >= previous.delivered()) {
         if (now - previous.tick() < 1200L) {
            return previous.text();
         }

         String report = activityReport(
            now - previous.tick(), crafted - previous.crafted(), delivered - previous.delivered(), snapshot.crafting(), snapshot.queuedDeliveries()
         );
         this.activity.put(id, new ColonyEconomy.Activity(now, crafted, delivered, report));
         return report;
      } else {
         this.activity.put(id, new ColonyEconomy.Activity(now, crafted, delivered, null));
         return null;
      }
   }

   static String activityReport(long ticks, int crafts, int delivered, int queuedCrafts, int queuedDeliveries) {
      String rate = "Native activity · " + crafts + " items crafted, " + delivered + " items delivered over " + ticks / 20L + " game seconds";
      if (queuedCrafts > 0 && crafts == 0) {
         return rate + " · crafting tasks pending with no recorded output";
      } else {
         return queuedDeliveries > 0 && delivered == 0 ? rate + " · Courier queues pending with no recorded delivery" : rate;
      }
   }

   private void evaluate(IColony colony) {
      if (!(colony.getWorld() instanceof ServerLevel supplyLevel)) { return; }
      List<String> lines = new ArrayList<>();
      ColonyEconomy.WarehouseStock warehouse = this.warehouseStock(colony);
      if (!warehouse.complete()) {
         ColonyId id = ColonyAutopilot.colonyKey(colony);
         lines.add("Production · Warehouse stock review is incomplete (unavailable storage or storage scan limit); new forecasts and stock requests deferred");
         this.appendProductionObservations(colony, lines, this.monitoring.update(colony));
         this.reports.put(id, List.copyOf(lines));
         this.citySupplies.remove(id);
         this.strategyForecasts.remove(id);
      } else {
         List<IBuilding> warehouses = warehouse.warehouses();
         if (colony.getWorld() instanceof ServerLevel level && TickBudget.optional()) {
            if ((AutopilotConfig.live(colony, AutopilotConfig.PAID_REMEDY_CROP)
               || AutopilotConfig.live(colony, AutopilotConfig.RIPE_FIELD_PICKING)) && warehouses.size() == 1
                  && colony.getServerBuildingManager().getBuildings().values().stream().anyMatch(BuildingFarmer.class::isInstance)) {
               this.remedyWorkers.add(level.getServer(), colony);
            }
            boolean needsFounders = HutRecipeProcurement.foundingSupplyNeeded(colony, level) || HutRecipeProcurement.withoutWarehouse(colony);
            if (HutRecipeProcurement.hasParcel(colony)
               || HutRecipeProcurement.hasPreOrderRawWork(colony)
               || this.rawMaterialProject(colony) != null
               || this.foundingMaterialProject(colony) != null
               || this.firstUniversityTable(colony) != null
               || HutRecipeProcurement.kitchenFuelNeeded(colony, level)
               || FoundingFood.reserveMealDue(colony, level, (IBuilding)colony.getServerBuildingManager().getTownHall())
               || !needsFounders && HutRecipeProcurement.foundingToolsNeeded(colony, level)
               || needsFounders
                  && (
                     FoundingFood.earlyField(colony, level, (IBuilding)colony.getServerBuildingManager().getTownHall())
                        || colony.getCitizenManager().getCitizens().stream().anyMatch(c -> !c.isChild() && c.getSaturation() < 16.0)
                        || colony.getServerBuildingManager()
                           .getBuildings()
                           .values()
                           .stream()
                           .anyMatch(b -> b instanceof BuildingBuilder hut && hut.hasWorkOrder() && hut.getWorkOrder().getTargetLevel() == 1)
                  )) {
               this.foundingWorkers.add(level.getServer(), colony);
            }

            String founding = this.foundingActivity.get(ColonyAutopilot.colonyKey(colony));
            if (founding != null) {
               lines.add("First Builder supplies · " + founding);
            }

            if (warehouses.isEmpty()) {
               String field = FoundingFarmField.status(colony, level);
               if (field != null) {
                  lines.add(field);
               }
            }

            String conversion = CitizenWoodConversion.review(colony, level, warehouse.total());
            if (conversion != null) {
               lines.add("Citizen wood conversion · " + conversion);
            }
         }

         int horizon = AutopilotConfig.get(colony, AutopilotConfig.PROJECT_FORECAST_LIMIT);
         List<BuildingUniversity> universities = ResearchDirector.researchUniversities(colony);
         List<ConstructionPreflight.Project> projects = this.construction.upcoming(colony, horizon);
         boolean researchFirst = StrategicGovernor.researchFirst(colony);
         int constructionSlots = Math.min(projects.size(), researchFirst ? 1 : horizon - 1);
         List<ResearchDirector.ForecastCost> studies = universities.isEmpty() ? List.of() : this.research.forecastCosts(colony, horizon - constructionSlots);
         ConstructionPreflight.PreparedProject essential = this.construction.priorityPreparation(colony);
         // Budget for the active workplace first. A later Builder upgrade can
         // otherwise use the Mine's last logs on several stacks of slabs.
         boolean workplace = essential != null && !projects.isEmpty()
            && essential.position().equals(projects.getFirst().position())
            && (essential.hut() == ModBlocks.blockHutMiner || essential.hut() == ModBlocks.blockHutBlacksmith
               || essential.hut() == ModBlocks.blockHutHome || essential.hut() == ModBlocks.blockHutTavern
               || essential.hut() == ModBlocks.blockHutUniversity);
         // Don't pre-craft three sets of woodwork for upgrades that still
         // lack specialist components. Keep one real bill in the forecast
         // and let its textured components compete for workshop time first.
         boolean heldUpgrade = !workplace && !projects.isEmpty()
            && projects.getFirst().hut() == ModBlocks.blockHutBuilder && projects.getFirst().level() == 2
            && colony.getServerBuildingManager().getBuilding(projects.getFirst().position()) instanceof BuildingBuilder crew
            && this.construction.heldBuilderUpgrade(colony, crew, supplyLevel.getGameTime());
         List<ConstructionPreflight.Project> constructionProjects = projects.stream()
            .limit(ConstructionStock.projectLimit(horizon, studies.size(), workplace || heldUpgrade)).toList();
         Map<Item, Integer> automatic = this.automaticFloors(colony);
         Map<Item, Integer> policyMinimums = withStockPolicyFloors(colony, new HashMap<>());
         Map<Item, Integer> floors = new HashMap<>(automatic);
         policyMinimums.forEach((item, amount) -> floors.merge(item, amount, Math::max));
         if (AutopilotConfig.get(colony, AutopilotConfig.ADAPT_RESERVES)) {
            OperatingReserves.Review operating = this.operatingFloors(colony);
            if (!operating.inputs().isEmpty() || operating.breadServed() > 0) {
               lines.add(
                  "Operating reserves · "
                     + operating.inputs().size()
                     + " native input types, "
                     + operating.breadServed()
                     + " bread served in the current and previous colony day"
               );
            }
         }

         Map<ItemStorage, Integer> free = new LinkedHashMap<>(warehouse.total());
         this.reservePendingWork(colony, free);
         reserveActiveBuilderNeeds(colony, free);
         this.reserveDeliveryStock(colony, free);
         AddonRuntime.reserve(colony, free, null);
         Map<Item, Integer> countsByItem = totalByItem(free);
         Map<Item, Integer> policyCounts = policyStockCounts(free);
         int bread = countsByItem.getOrDefault(Items.BREAD, 0);
         List<ColonyEconomy.Demand> demands = new ArrayList<>();

         for (Entry<Item, Integer> reserve : automatic.entrySet()
            .stream()
            .sorted(Comparator.comparing(entry -> new ItemStack((ItemLike)entry.getKey()).getDescriptionId()))
            .toList()) {
            int count = countsByItem.getOrDefault(reserve.getKey(), 0);
            if (count < reserve.getValue()) {
               demands.add(new ColonyEconomy.Demand(new ItemStack((ItemLike)reserve.getKey(), reserve.getValue() - count), "emergency reserve", "emergency / "));
            }
         }

         int automaticReserveDemands = demands.size();
         // Only reorder an already approved reserve deficit. No new stock
         // target, production authority or exemption from the ordinary bill.
         var priorForecast = strategyForecast(colony);
         if (priorForecast != null && priorForecast.outlook().lowMenuStock() && GovernorSettings.enabled(colony)
               && AutopilotConfig.get(colony, AutopilotConfig.ADAPT_RESERVES)
               && this.operatingFloors(colony).breadServed() > 0
               && AdaptiveDevelopment.enabled(colony) && GovernorSettings.mode(colony) == GovernorSettings.Mode.AUTO
               && GovernorSettings.permits(colony, StrategicPolicy.Category.SPENDING)
               && !EmergencyDirector.active(colony, EmergencyDirector.Kind.DEFENSE)
               && !EmergencyDirector.active(colony, EmergencyDirector.Kind.MEDICAL)) {
            demands.sort(Comparator.comparing(demand -> !demand.stack().is(Items.BREAD)));
         }
         int reserveGaps = (int)floors.entrySet()
            .stream()
            .filter(
               entry -> countsByItem.getOrDefault(entry.getKey(), 0) < automatic.getOrDefault(entry.getKey(), 0)
                  || policyCounts.getOrDefault(entry.getKey(), 0) < policyMinimums.getOrDefault(entry.getKey(), 0)
            )
            .count();
         var operatingReview = AutopilotConfig.get(colony, AutopilotConfig.ADAPT_RESERVES)
               ? this.operatingFloors(colony) : OperatingReserves.Review.EMPTY;
         int seedGap = !operatingReview.complete() ? -1 : operatingReview.seeds().entrySet().stream()
               .mapToInt(row -> Math.max(0, row.getValue() - free.getOrDefault(key(new ItemStack(row.getKey())), 0))).sum();
         reserveOperatingFloors(free, automatic, policyMinimums);
         ProductionMonitoring.Snapshot observations = this.monitoring.update(colony);
         ProductionMonitoring.procurementTargets(observations, free).forEach(stack -> {
            String hold = ToolProgression.hold(colony, stack);
            if (hold == null) {
               demands.add(new ColonyEconomy.Demand(stack, "worker supply", "worker / "));
            } else if (!lines.contains(hold)) {
               lines.add(hold);
            }
         });
         int workerSupplyGaps = demands.size() - automaticReserveDemands;
         Map<ItemStorage, Integer> plannedFree = new LinkedHashMap<>(free);
         Map<BlockPos, Map<ItemStorage, Integer>> crewStock = new HashMap<>();
         List<Map<ItemStorage, Integer>> warehouseBills = new ArrayList<>();

         for (ConstructionPreflight.Project project : constructionProjects) {
            Map<ItemStorage, Integer> bill = count(project.needed());
            if (project.crew() == null) {
               warehouseBills.add(bill);
            } else {
               Map<ItemStorage, Integer> local = crewStock.computeIfAbsent(project.crew(), ignored -> new LinkedHashMap<>(project.crewStock()));
               warehouseBills.add(ConstructionStock.missing(bill, Map.of(), local));
               ConstructionStock.reserve(local, bill);
            }
         }

         Map<ItemStorage, Integer> onSite = universities.isEmpty() ? Map.of() : count(ResearchSupplies.localStock(colony, universities.getFirst()));
         ColonyEconomy.ProjectForecast portfolio = projectForecast(warehouseBills, studies, onSite, plannedFree, researchFirst);
         Map<ItemStorage, Integer> totalForecast = portfolio.construction();
         if (!constructionProjects.isEmpty()) {
            lines.add(
               "Forecast · "
                  + constructionProjects.size()
                  + " construction projects, "
                  + (totalForecast.isEmpty() ? "materials accounted for" : summarize(totalForecast))
            );
         }

         String missingResearch = "no modeled study";
         if (!studies.isEmpty()) {
            Map<ItemStorage, Integer> researchNeeds = portfolio.research();
            missingResearch = researchNeeds.isEmpty() ? "modeled costs accounted for" : summarize(researchNeeds);
            lines.add(
               "Research forecast · " + studies.size() + " projects, " + (researchNeeds.isEmpty() ? "modeled costs accounted for" : summarize(researchNeeds))
            );
            LinkedHashMap<ItemStorage, Integer> sharedAfterEarlierProjects = new LinkedHashMap<>(free);
            Map<ItemStorage, Integer> remainingOnSite = new LinkedHashMap<>();
            if (GovernorSettings.enabled(colony)) {
               remainingOnSite.putAll(onSite);
               if (!researchFirst) {
                  ConstructionStock.forecast(warehouseBills, sharedAfterEarlierProjects);
               }

               researchForecast(studies.subList(0, 1), remainingOnSite, sharedAfterEarlierProjects);
            }

            Map<ItemStorage, Integer> future = researchForecast(studies.subList(1, studies.size()), remainingOnSite, sharedAfterEarlierProjects);
            future.entrySet()
               .stream()
               .sorted(Entry.<ItemStorage, Integer>comparingByValue().reversed())
               .limit(3L)
               .forEach(
                  entry -> demands.add(
                     new ColonyEconomy.Demand(entry.getKey().getItemStack().copyWithCount(entry.getValue()), "future research stock", "research / ")
                  )
               );
         }

         Set<ItemStorage> priorityMaterials = essential == null ? Set.of() : essential.missing().keySet();
         var proposed = totalForecast;
         if (heldUpgrade) {
            var specialists = new LinkedHashMap<ItemStorage, Integer>();
            totalForecast.forEach((key, count) -> {
               if (key.getItemStack().getItem() instanceof BlockItem block
                     && block.getBlock() instanceof com.ldtteam.domumornamentum.block.IMateriallyTexturedBlock) {
                  specialists.put(key, count);
               }
            });
            if (!specialists.isEmpty()) { proposed = specialists; }
         }
         NativeForestryTeams.timberDemand(colony, supplyLevel, workplace ? totalForecast : Map.of(), plannedFree);
         boundedConstructionDemand(proposed, priorityMaterials, Math.max(0, 12 - demands.size()))
            .stream()
            .forEach(entry -> demands.add(new ColonyEconomy.Demand(entry.getKey().getItemStack().copyWithCount(entry.getValue()), "construction forecast")));
         List<String> wanted = new ArrayList<>();
         var acquisition = SupplyAcquisitions.get(supplyLevel);
         var desiredItems = new java.util.HashSet<ResourceLocation>();
         appendPolicyDemands(colony, policyCounts, automatic, demands, wanted, lines, acquisition, desiredItems);
         IBuilding destination = warehouses.isEmpty() ? null : warehouses.getFirst();
         boolean storageRoom = destination != null && this.logisticsHasCapacity(colony);
         List<ColonyEconomy.Demand> bounded = demands.stream().limit(12L).toList();
         SupplyChain<ItemStorage, ProductionRecipes.Option> chain = this.supplyChain(colony, plannedFree, true);
         List<SupplyChain.Decision<ProductionRecipes.Option>> results = chain.planProjects(
            bounded.stream().map(demandx -> count(List.of(demandx.stack()))).toList(),
            plannedFree,
            index -> "policy / ".equals(bounded.get(index).requestPurpose())
         );
         boolean procure = GovernorSettings.permits(colony, StrategicPolicy.Category.SPENDING);
         for (var need : demands) {
            if (SupplyAcquisitions.plain(need.stack())) { desiredItems.add(net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(need.stack().getItem())); }
         }
         acquisition.refresh(colony, supplyLevel, desiredItems, procure);
         boolean requestMade = false;
         // The production cap counts carried stock. Collect a paid lot independently
         // of whether there is still room to produce another unit.
         for (var type : desiredItems.stream().sorted().toList()) {
            var sample = BuiltInRegistries.ITEM.get(type).getDefaultInstance();
            var stock = acquisition.availableAtDepot(colony, sample);
            if (stock == null) { continue; }
            String collection = "Colony Autopilot production / acquisition / " + stock.request();
            wanted.add(collection);
            var receiver = warehouses.stream().filter(building -> stock.warehouse().equals(building.getID())).findFirst().orElse(null);
            if (!procure || !storageRoom || requestMade || stock.count() == 0 || receiver == null || hasCurrentRequest(receiver, sample)) { continue; }
            var ref = new com.backwards.colonyautopilot.api.AddonApi.ColonyRef(supplyLevel.dimension().location(), colony.getID());
            if (!com.backwards.colonyautopilot.api.internal.AddonRegistry.acquisitionProviders(supplyLevel.getServer(), ref).contains(stock.provider())) { continue; }
            int collected = stock.depot() == null
               ? (requestStock(colony, receiver, new Demand(sample.copyWithCount(stock.count()), "external supply collection"), collection) ? stock.count() : 0)
               : StockPolicyPickup.collectDeposited(colony, receiver, stock.depot(), sample, stock.count());
            if (collected > 0) {
               acquisition.routed(colony, sample, stock, collected);
               requestMade = true;
            }
         }
         boolean blockedConstruction = false;
         int reviewedConstruction = 0;
         int feasibleSupply = 0;

         for (int i = 0; i < bounded.size(); i++) {
            ColonyEconomy.Demand demand = bounded.get(i);
            SupplyChain.Decision<ProductionRecipes.Option> result = results.get(i);
            if (result.deterministic() && !result.recipes().isEmpty()) {
               feasibleSupply++;
            }

            if ("construction forecast".equals(demand.project())) {
               reviewedConstruction++;
               blockedConstruction |= !result.deterministic();
            }

            String name = demand.stack().getHoverName().getString();
            String description = demand.requestDescription();
            boolean external = acquisition.review(colony, supplyLevel, destination == null ? null : destination.getID(), demand.stack(),
                procure && storageRoom && !requestMade && !result.deterministic() && !hasCurrentRequest(destination, demand.stack()));
            if (external) {
               if (lines.size() < 4) { lines.add(demand.project() + " · external supply claim for " + name); }
               continue;
            }
            if (storageRoom && result.deterministic() && !result.recipes().isEmpty()) {
               wanted.add(description);
               if (procure && !requestMade && !hasCurrentRequest(destination, demand.stack()) && this.activate(colony, result)) {
                  requestMade = requestStock(colony, destination, demand, description);
               }
            }

            if (lines.size() < 4) {
               lines.add(demand.project() + " · " + demand.stack().getCount() + " × " + name + " · " + describe(result));
            }
         }

         if (procure && !EmergencyDirector.active(colony, EmergencyDirector.Kind.FOOD) && !EmergencyDirector.active(colony, EmergencyDirector.Kind.MEDICAL)) {
            cancelObsolete(colony, wanted, storageRoom);
         }

         if (!demands.isEmpty() && !storageRoom) {
            lines.add(destination == null ? "Stockpiling needs a loaded Warehouse" : "Stockpiling paused because Warehouse storage is full");
         }

         this.appendProductionObservations(colony, lines, observations);
         this.reports.put(ColonyAutopilot.colonyKey(colony), List.copyOf(lines));
         ColonyEconomy.ConstructionSupply constructionSupply = constructionProjects.isEmpty()
            ? ColonyEconomy.ConstructionSupply.UNKNOWN
            : (
               totalForecast.isEmpty()
                  ? ColonyEconomy.ConstructionSupply.ACCOUNTED_FOR
                  : (
                     blockedConstruction
                        ? ColonyEconomy.ConstructionSupply.BLOCKED
                        : (
                           reviewedConstruction == totalForecast.size()
                              ? ColonyEconomy.ConstructionSupply.PRODUCTION_NEEDED
                              : ColonyEconomy.ConstructionSupply.UNKNOWN
                        )
                  )
            );
         this.citySupplies
            .put(ColonyAutopilot.colonyKey(colony), new ColonyEconomy.CitySupplies(bread, floors.get(Items.BREAD), !warehouses.isEmpty(), constructionSupply));
         this.strategyForecasts
            .put(
               ColonyAutopilot.colonyKey(colony),
               new StrategicForecast.Economy(
                  constructionProjects.size(),
                  studies.size(),
                  constructionProjects.isEmpty() ? "no modeled project" : (totalForecast.isEmpty() ? "materials accounted for" : summarize(totalForecast)),
                  missingResearch,
                  reserveGaps,
                  workerSupplyGaps,
                  feasibleSupply,
                  storageRoom,
                  colony.getWorld().getGameTime(),
                  studies.stream().map(ResearchDirector.ForecastCost::name).toList(),
                  Map.copyOf(floors),
                  supplyOutlook(colony, operatingReview, seedGap, free, totalForecast, observations),
                  observations.cookingFuel()
               )
            );
      }
   }

   static <T> List<Entry<T, Integer>> boundedConstructionDemand(Map<T, Integer> forecast, Set<T> essential, int remainingBudget) {
      return forecast.entrySet()
         .stream()
         .filter(entry -> entry.getValue() > 0)
         .sorted(
            Comparator.<Entry<T, Integer>, Boolean>comparing(entry -> !essential.contains(entry.getKey()))
               .thenComparing(Entry.<T, Integer>comparingByValue().reversed())
         )
         .limit(Math.max(0, Math.min(12, remainingBudget)))
         .toList();
   }

   private static void appendPolicyDemands(
      IColony colony, Map<Item, Integer> available, Map<Item, Integer> automatic, List<ColonyEconomy.Demand> demands, List<String> wanted, List<String> lines,
      SupplyAcquisitions acquisition, Set<ResourceLocation> desiredItems
   ) {
      if (colony.getWorld() instanceof ServerLevel level) {
         ColonyGrounds data = ColonyGrounds.get(level);
         Map<String, FiniteStockPolicy.Band> policies = FiniteStockPolicy.reconcile(data.stockPolicies(colony.getID()).values());
         if (!policies.isEmpty()) {
            StockPolicyInventory.Snapshot physical = StockPolicyInventory.inspect(colony, policies.keySet());
            List<IRequest<?>> pending = warehouses(colony)
               .stream()
               .flatMap(warehouse -> requests(warehouse).stream())
               .filter(ColonyEconomy::ownRequest)
               .filter(request -> ((StackList)request.getRequest()).getDescription().startsWith("Colony Autopilot production / policy / "))
               .toList();

            for (IRequest<?> request : pending) {
               wanted.add(((StackList)request.getRequest()).getDescription());
            }

            // Existing provider ownership follows the warehouse target. An incomplete
            // snapshot cannot cancel paid work or start another batch.
            for (var entry : policies.entrySet()) {
               var type = ResourceLocation.parse(entry.getKey());
               var item = BuiltInRegistries.ITEM.get(type);
               var band = entry.getValue().withOperatingFloor(automatic.getOrDefault(item, 0));
               if (acquisition.keepWarehouseTarget(colony, item.getDefaultInstance(), physical.complete(), available.getOrDefault(item, 0), band.target())) {
                  desiredItems.add(type);
               }
            }
            if (!physical.complete()) {
               lines.add("Stock policies · waiting for a complete permitted inventory view; existing native deliveries retained");
            } else {
               List<Entry<String, FiniteStockPolicy.Band>> ordered = policies.entrySet().stream().sorted(Entry.comparingByKey()).toList();
               int offset = Math.floorMod((int)(level.getGameTime() / 200L), ordered.size());

               for (int index = 0; index < ordered.size(); index++) {
                  Entry<String, FiniteStockPolicy.Band> entry = ordered.get((index + offset) % ordered.size());
                  Item item = BuiltInRegistries.ITEM.getOptional(ResourceLocation.parse(entry.getKey())).orElse(Items.AIR);
                  if (item != Items.AIR) {
                     ItemStack sample = new ItemStack(item);
                     if (!releaseAutomaticStandingStock(colony, sample)) {
                        if (lines.size() < 10) {
                           lines.add(
                              "Stock policies · "
                                 + sample.getHoverName().getString()
                                 + " is controlled by a native minimum-stock preference or its existing delivery"
                           );
                        }
                     } else if (!pending.stream().anyMatch(request -> ((StackList)request.getRequest()).matches(sample))) {
                        FiniteStockPolicy.Band band = entry.getValue().withOperatingFloor(automatic.getOrDefault(item, 0));
                        int planned = (int)Math.min(
                           2147483647L,
                           demands.stream()
                              .filter(demand -> StockPolicyInventory.matches(sample, demand.stack()))
                              .mapToLong(demand -> demand.stack().getCount())
                              .sum()
                        );
                        FiniteStockPolicy.Decision decision = FiniteStockPolicy.decide(
                           band,
                           available.getOrDefault(item, 0),
                           physical.physical().getOrDefault(entry.getKey(), 0),
                           planned,
                           data.replenishingStock(colony.getID(), entry.getKey())
                        );
                        data.setReplenishingStock(colony.getID(), entry.getKey(), decision.replenishing());
                        int transport = acquisition.availableAtDepot(colony, sample) == null
                           ? StockPolicyPickup.review(colony, sample, band, available.getOrDefault(item, 0), planned, decision.replenishing()) : 0;
                        int order = (int)Math.min(
                           decision.order(), Math.max(0L, (long)band.target() - available.getOrDefault(item, 0).intValue() - planned - transport)
                        );
                        if (order > 0) {
                           demands.add(new ColonyEconomy.Demand(sample.copyWithCount(order), "finite stock target", "policy / "));
                        }

                        if (decision.capped() && lines.size() < 10) {
                           lines.add(
                              "Stock policies · " + sample.getHoverName().getString() + " at maximum or already committed; waiting for consumption/delivery"
                           );
                        }
                     }
                  }
               }

               lines.add("Stock policies · " + policies.size() + " distinct item targets; real stock, committed orders and transit counted once");
            }
         }
      }
   }

   private static boolean releaseAutomaticStandingStock(IColony colony, ItemStack sample) {
      if (!(colony.getWorld() instanceof ServerLevel level)) {
         return false;
      } else {
         ColonyGrounds var11 = ColonyGrounds.get(level);
         boolean free = true;

         for (IBuilding warehouse : warehouses(colony)) {
            MinimumStockModule module = (MinimumStockModule)warehouse.getModule(MinimumStockModule.class);
            if (module != null && module.isStocked(sample)) {
               if (level.isLoaded(warehouse.getID()) && !DashboardSiteSettings.protectedBuilding(colony, warehouse.getID())) {
                  int recorded = var11.stockLine(colony.getID(), warehouse.getID(), sample.getItem());
                  int[] current = new int[]{0};
                  module.alterItemsToBeKept((matches, amount, ignored) -> {
                     if (matches.test(sample)) {
                        current[0] = Math.max(current[0], amount);
                     }
                  });
                  boolean open = warehouse.getOpenRequestsByRequestableType()
                     .values()
                     .stream()
                     .flatMap(Collection::stream)
                     .distinct()
                     .<IRequest>map(colony.getRequestManager()::getRequestForToken)
                     .filter(Objects::nonNull)
                     .anyMatch(
                        request -> ColonyLogistics.isOpen(request.getState()) && request.getRequest() instanceof IDeliverable demand && demand.matches(sample)
                     );
                  if (recorded > 0
                     && current[0] == (long)recorded * sample.getMaxStackSize()
                     && !open
                     && GovernorSettings.permits(colony, StrategicPolicy.Category.SPENDING)) {
                     ProvidenceSweep.removeStockLine(warehouse, module, sample);
                  } else {
                     free = false;
                  }
               } else {
                  free = false;
               }
            }
         }

         return free;
      }
   }

   private void appendProductionObservations(IColony colony, List<String> lines, ProductionMonitoring.Snapshot observations) {
      String operations = this.monitorActivity(colony, this.logistics.snapshot(colony));
      if (operations != null) {
         lines.add(operations);
      }

      lines.addAll(observations.lines());
      lines.addAll(this.workshops.recipeStatus(colony).stream().limit(2L).toList());
   }

   List<AdaptiveDevelopment.Goal> workshopCapacityGoals(IColony colony, int availableAdults, Set<BlockPos> pending) {
      return this.monitoring.capacityGoals(colony, availableAdults, pending);
   }

   private static String summarize(Map<ItemStorage, Integer> materials) {
      return materials.entrySet()
         .stream()
         .sorted(Entry.<ItemStorage, Integer>comparingByValue().reversed())
         .limit(3L)
         .map(entry -> entry.getValue() + " × " + entry.getKey().getItemStack().getHoverName().getString())
         .collect(Collectors.joining(", "));
   }

    static Map<Item, Integer> policyStockCounts(final Map<ItemStorage, Integer> stock)
    {
        final Map<Item, Integer> counts = new java.util.IdentityHashMap<>();
        stock.forEach((item, count) -> {
            if (StockPolicyInventory.matches(new ItemStack(item.getItem()), item.getItemStack()))
            {
                counts.merge(item.getItem(), count, Integer::sum);
            }
        });
        return counts;
    }

   int readyPolicyStock(IColony colony, ItemStack sample) {
      this.warehouseScans.remove(ColonyAutopilot.colonyKey(colony));
      ColonyEconomy.WarehouseStock snapshot = this.warehouseStock(colony);
      if (!snapshot.complete()) {
         return -1;
      }

      LinkedHashMap<ItemStorage, Integer> free = new LinkedHashMap<>(snapshot.total());
      this.reservePendingWork(colony, free);
      reserveActiveBuilderNeeds(colony, free);
      this.reserveDeliveryStock(colony, free);
      AddonRuntime.reserve(colony, free, null);
      return policyStockCounts(free).getOrDefault(sample.getItem(), 0);
   }

   FiniteStockPolicy.Band pickupPolicyBand(IColony colony, ItemStack sample, FiniteStockPolicy.Band band) {
      return band.withOperatingFloor(this.automaticFloors(colony).getOrDefault(sample.getItem(), 0));
   }

    static Map<Item, Integer> totalByItem(final Map<ItemStorage, Integer> stock)
    {
        final Map<Item, Integer> counts = new java.util.IdentityHashMap<>();
        stock.forEach((item, count) -> counts.merge(item.getItem(), count, Integer::sum));
        return counts;
    }

   static Map<ItemStorage, Integer> researchForecast(
      List<ResearchDirector.ForecastCost> studies, Map<ItemStorage, Integer> onSite, Map<ItemStorage, Integer> available
   ) {
      Map<ItemStorage, Integer> deficits = new LinkedHashMap<>();

      for (ResearchDirector.ForecastCost study : studies) {
         for (SizedIngredient cost : study.ingredients()) {
            int missing = cost.count();

            for (Map<ItemStorage, Integer> source : List.of(onSite, available)) {
               for (Entry<ItemStorage, Integer> stock : source.entrySet()) {
                  if (missing > 0 && cost.ingredient().test(stock.getKey().getItemStack())) {
                     int draw = Math.min(missing, stock.getValue());
                     stock.setValue(stock.getValue() - draw);
                     missing -= draw;
                  }
               }
            }

            List<ItemStack> options = ResearchSupplyRequests.requestOptions(cost);
            if (missing > 0 && !options.isEmpty()) {
               deficits.merge(key(options.getFirst()), missing, Integer::sum);
            }
         }
      }

      return deficits;
   }

   static ColonyEconomy.ProjectForecast projectForecast(
      List<Map<ItemStorage, Integer>> bills,
      List<ResearchDirector.ForecastCost> studies,
      Map<ItemStorage, Integer> university,
      Map<ItemStorage, Integer> shared,
      boolean researchFirst
   ) {
      if (researchFirst) {
         Map<ItemStorage, Integer> research = researchForecast(studies, new LinkedHashMap<>(university), shared);
         return new ColonyEconomy.ProjectForecast(ConstructionStock.forecast(bills, shared), research);
      } else {
         Map<ItemStorage, Integer> construction = ConstructionStock.forecast(bills, shared);
         return new ColonyEconomy.ProjectForecast(construction, researchForecast(studies, new LinkedHashMap<>(university), shared));
      }
   }

   SupplyChain.Decision<ProductionRecipes.Option> plan(IColony colony, ItemStack target, Map<ItemStorage, Integer> stock, boolean considerGathering) {
      return this.supplyChain(colony, stock, considerGathering).plan(key(target), target.getCount(), stock);
   }

   private SupplyChain<ItemStorage, ProductionRecipes.Option> supplyChain(IColony colony, Map<ItemStorage, Integer> stock, boolean considerGathering) {
      GatheringSources gatheringSources = considerGathering ? new GatheringSources(colony) : null;
      return new SupplyChain<>(
         item -> {
            ItemStack stack = item.getItemStack();
            ProductionRecipes.Query query = this.workshops.recipeOptions(colony, stack, assembly -> stock.getOrDefault(key(assembly), 0));
            List<SupplyChain.Recipe<ItemStorage, ProductionRecipes.Option>> options = new ArrayList<>();

            for (ProductionRecipes.Option recipe : query.options().stream().limit(8L).toList()) {
               Map<ItemStorage, Integer> ingredients = count(recipe.ingredients());
               if (recipe.requiresFuel() && colony.getWorld() instanceof ServerLevel level) {
                  int cookTicks = ProductionMonitoring.smeltingBurnTicks(level, recipe.id(), recipe.storage());

                  for (ItemStack fuel : recipe.fuelOptions().stream().limit(6L).toList()) {
                     int burn = fuel.getBurnTime(RecipeType.SMELTING);
                     if (burn > 0) {
                        options.add(
                           new SupplyChain.Recipe<>(
                              recipe, recipe.output().getCount(), ingredients, key(fuel), batches -> ProductionMonitoring.fuelUnits(batches, cookTicks, burn)
                           )
                        );
                     }
                  }
               } else {
                  options.add(new SupplyChain.Recipe<>(recipe, recipe.output().getCount(), ingredients));
               }
            }

            return sourceOptions(stack, options, query, gatheringSources);
         },
         item -> item.getItemStack().getHoverName().getString()
      );
   }

   private static SupplyChain.Sources<ItemStorage, ProductionRecipes.Option> sourceOptions(
      ItemStack stack,
      List<SupplyChain.Recipe<ItemStorage, ProductionRecipes.Option>> options,
      ProductionRecipes.Query query,
      GatheringSources gatheringSources
   ) {
      if (gatheringSources != null) {
         GatheringSources.Result gathering = gatheringSources.inspect(stack);
         if (gathering.state() == GatheringSources.State.AVAILABLE) {
            return new SupplyChain.Sources<>(options, SupplyChain.State.PRODUCIBLE, gathering.reason());
         }

         if (gathering.state() == GatheringSources.State.BLOCKED) {
            return new SupplyChain.Sources<>(options, SupplyChain.State.BLOCKED_BY_PROGRESSION, gathering.reason());
         }

         if (gathering.state() == GatheringSources.State.PLAYER_ACTION_REQUIRED) {
            return new SupplyChain.Sources<>(options, SupplyChain.State.PLAYER_ACTION_REQUIRED, gathering.reason());
         }
      }

      String reason = query.reason() != null && !query.reason().isBlank() ? query.reason() : "no verified source for " + stack.getHoverName().getString();
      return new SupplyChain.Sources<>(options, query.fallback(), reason);
   }

   private static boolean hasCurrentRequest(IBuilding warehouse, ItemStack sample) {
      return requests(warehouse)
         .stream()
         .anyMatch(
            request -> request.getRequest() instanceof StackList stack
               && stack.getDescription().startsWith("Colony Autopilot production / ")
               && stack.matches(sample)
         );
   }

   private static List<IRequest<?>> requests(IBuilding warehouse) {
      return warehouse.getOpenRequestsByRequestableType()
         .getOrDefault(STACK_LIST, List.of())
         .stream()
         .<IRequest<?>>map(warehouse.getColony().getRequestManager()::getRequestForToken)
         .filter(Objects::nonNull)
         .filter(request -> !ProvidenceSweep.CLOSED.contains(request.getState()))
         .toList();
   }

   private int extraConstructionBatch(IColony colony, IBuilding warehouse, MinimumStockModule minimum, Demand demand) {
      ItemStack item = demand.stack();
      if (!"construction forecast".equals(demand.project()) || !(colony.getWorld() instanceof ServerLevel level)
            || !level.isLoaded(warehouse.getID()) || DashboardSiteSettings.protectedBuilding(colony, warehouse.getID())
            || !SupplyAcquisitions.plain(item) || !GovernorSettings.permits(colony, StrategicPolicy.Category.SPENDING)
            || registeredWarehouses(colony).size() != 1) { return 0; }
      var data = ColonyGrounds.get(level);
      int recorded = data.stockLine(colony.getID(), warehouse.getPosition(), item.getItem());
      if (recorded <= 0 || FiniteStockPolicy.reconcile(data.stockPolicies(colony.getID()).values())
            .containsKey(BuiltInRegistries.ITEM.getKey(item.getItem()).toString())) { return 0; }
      int[] floor = {0};
      minimum.alterItemsToBeKept((matches, amount, ignored) -> {
         if (matches.test(item)) { floor[0] = Math.max(floor[0], amount); }
      });
      if (warehouse.getOpenRequestsByRequestableType().values().stream().flatMap(Collection::stream)
            .distinct().map(token -> colony.getRequestManager().getRequestForToken(token))
            .anyMatch(req -> req == null || ColonyLogistics.isOpen(req.getState())
                  && req.getRequest() instanceof IDeliverable other && other.matches(item))) { return 0; }
      var project = this.construction.priorityPreparation(colony);
      if (project == null) { return 0; }
      var physical = this.warehouseStock(colony);
      if (!physical.complete()) { return 0; }
      return ConstructionStock.extraBatch(recorded, item.getMaxStackSize(), floor[0], physical.total().getOrDefault(key(item), 0),
            item.getCount(), project.missing().getOrDefault(key(item), 0));
   }

   private boolean requestStock(IColony colony, IBuilding warehouse, ColonyEconomy.Demand demand, String description) {
      if (ResearchSupplyRequests.hasWarehouseCourier(colony) && !requests(warehouse).stream().anyMatch(ColonyEconomy::ownRequest)) {
         ItemStack item = demand.stack();
         MinimumStockModule minimum = (MinimumStockModule)warehouse.getModule(MinimumStockModule.class);
         // Never edit the standing line. The native warehouse request only
         // covers the part of this construction bill above replenished stock.
         boolean standing = minimum != null && minimum.isStocked(item);
         int count = standing ? extraConstructionBatch(colony, warehouse, minimum, demand)
               : Math.min(item.getCount(), item.getMaxStackSize());
         if (standing && count > 0) {
            ColonyAutopilot.LOGGER.debug("Construction requests {} additional {} above stocked minimum", count, item.getItem());
         }
         if (count <= 0) {
            return false;
         }

         warehouse.createRequest(new StackList(List.of(item.copyWithCount(1)), true, true, false, ItemStack.EMPTY, description, count, 1, 0), true);
         return true;
      } else {
         return false;
      }
   }

   private static boolean ownRequest(IRequest<?> request) {
      return request.getRequest() instanceof StackList stack && stack.getDescription().startsWith("Colony Autopilot production / ");
   }

    private static void cancelObsolete(final IColony colony, final List<String> wanted, final boolean allow)
    {
        for (final IBuilding warehouse : warehouses(colony))
        {
            for (final IRequest<?> request : requests(warehouse))
            {
                if (ownRequest(request) && (allow && !wanted.contains(((StackList) request.getRequest()).getDescription())
                     || !allow && request.getState().ordinal() <= RequestState.ASSIGNED.ordinal())
                     && request.getState().ordinal() < RequestState.RESOLVED.ordinal() && !request.hasChildren())
                {
                    colony.getRequestManager().updateRequestState(request.getId(), RequestState.CANCELLED);
                }
            }
        }
    }

   ColonyEconomy.ResearchSupply prepareCare(IColony colony, List<ItemStack> alternatives, int missing) {
      ResearchSupplyRequests.RequestPlan empty = ResearchSupplyRequests.RequestPlan.unrestricted(List.of(), 0);
      if (missing != 1 || alternatives.size() != 1 || !EarlyCitizenCare.needsWarehouseSupply(colony, alternatives.getFirst())) {
         return new ResearchSupply(empty, "BLOCKED · no verified personal native remedy need", false);
      }
      return spareRemedy(colony, alternatives.getFirst());
   }

   ResearchSupply spareRemedy(IColony colony, ItemStack remedy) {
      var empty = ResearchSupplyRequests.RequestPlan.unrestricted(List.of(), 0);
      var alternatives = List.of(remedy);
      this.warehouseScans.remove(ColonyAutopilot.colonyKey(colony));
      this.logistics.invalidate(colony);
      ColonyLogistics.Snapshot routes = this.logistics.snapshot(colony);
      if (!routes.storageLimited() && !routes.requestsLimited()) {
         ColonyEconomy.WarehouseStock warehouses = this.warehouseStock(colony);
         if (!warehouses.complete()) {
            return new ColonyEconomy.ResearchSupply(
               empty, "UNKNOWN · Warehouse stock review is incomplete (unavailable storage or storage scan limit)", false, true
            );
         }

         Map<ItemStorage, Integer> stock = new LinkedHashMap<>(warehouses.total());
         this.reservePendingWork(colony, stock);
         reserveActiveBuilderNeeds(colony, stock);
         this.reserveDeliveryStock(colony, stock);
         reserveOperatingFloors(stock, Map.of(), withStockPolicyFloors(colony, new HashMap<>()));
         AddonRuntime.reserve(colony, stock, null);
         ResearchSupplyRequests.RequestPlan plan = researchStockRequest(alternatives, 1, warehouses.byWarehouse(), stock);
         return new ColonyEconomy.ResearchSupply(
            plan,
            plan.limit() > 0 ? "AVAILABLE · real uncommitted native remedy" : "BLOCKED · native remedy is unavailable or already committed",
            plan.limit() > 0
         );
      } else {
         return new ColonyEconomy.ResearchSupply(empty, "UNKNOWN · native remedy needs a complete delivery review", false, true);
      }
   }

   // A second native order must see delivery commitments made since the
   // previous cached scan. Refresh once per review, not once per candidate.
   boolean refreshHutCommitments(IColony colony) {
      if (!(colony.getWorld() instanceof ServerLevel level) || !level.isLoaded(colony.getCenter())) { return false; }
      this.warehouseScans.remove(ColonyAutopilot.colonyKey(colony));
      this.logistics.invalidate(colony);
      var routes = this.logistics.snapshot(colony);
      return routes.warehouseCount() > 0 && !routes.storageLimited() && !routes.requestsLimited();
   }

   ColonyEconomy.ResearchSupply prepareResearch(IColony colony, List<ItemStack> alternatives, int missing) {
      return prepareResearch(colony, alternatives, missing, false);
   }

   ColonyEconomy.ResearchSupply prepareResearch(IColony colony, List<ItemStack> alternatives, int missing, boolean stockOnly) {
      if (alternatives.isEmpty()) {
         return new ColonyEconomy.ResearchSupply(
            ResearchSupplyRequests.RequestPlan.unrestricted(alternatives, 0), "PLAYER_ACTION_REQUIRED · research needs an exact ingredient", false
         );
      }

      ColonyEconomy.WarehouseStock warehouses = this.warehouseStock(colony);
      if (!warehouses.complete()) {
         return new ColonyEconomy.ResearchSupply(
            ResearchSupplyRequests.RequestPlan.unrestricted(alternatives, 0),
            "UNKNOWN · Warehouse stock review is incomplete (unavailable storage or storage scan limit)",
            false,
            true
         );
      }

      Map<ItemStorage, Integer> total = warehouses.total();
      Map<ItemStorage, Integer> stock = new LinkedHashMap<>(total);
      this.reservePendingWork(colony, stock);
      reserveActiveBuilderNeeds(colony, stock);
      this.reserveDeliveryStock(colony, stock);
      this.reserveOperatingFloors(colony, stock);
      AddonRuntime.reserve(colony, stock, null);
      ResearchSupplyRequests.RequestPlan stocked = researchStockRequest(alternatives, missing, warehouses.byWarehouse(), stock);
      if (stocked.limit() > 0) {
         return new ColonyEconomy.ResearchSupply(stocked, "AVAILABLE · matching unreserved Warehouse stock", true);
      }

      // A nested physical dependency may only end in already paid stock.
      // Starting a second production chain here could recreate the cycle.
      if (stockOnly) {
         return new ColonyEconomy.ResearchSupply(stocked, "waiting for unreserved stock for a live prerequisite", false);
      }
      List<ItemStack> producible = alternatives.stream().filter(optionx -> total.getOrDefault(key(optionx), 0) == 0).toList();
      if (producible.isEmpty()) {
         return new ColonyEconomy.ResearchSupply(stocked, "BLOCKED · matching Warehouse stock is committed to another project or reserve", false);
      }

      SupplyChain<ItemStorage, ProductionRecipes.Option> chain = this.supplyChain(colony, stock, true);
      SupplyChain.Decision<ProductionRecipes.Option> best = null;

      for (ItemStack option : producible.stream().limit(16L).toList()) {
         SupplyChain.Decision<ProductionRecipes.Option> route = chain.plan(key(option), missing, stock);
         if (route.deterministic()) {
            if (this.activate(colony, route)) {
               return new ColonyEconomy.ResearchSupply(ResearchSupplyRequests.RequestPlan.unrestricted(List.of(option), missing), describe(route), true);
            }

            return new ColonyEconomy.ResearchSupply(stocked, "BLOCKED_BY_PROGRESSION · workshop cannot accept another compatible recipe", false);
         }

         if (best == null || route.state().ordinal() < best.state().ordinal()) {
            best = route;
         }
      }

      return new ColonyEconomy.ResearchSupply(
         ResearchSupplyRequests.RequestPlan.unrestricted(producible, missing), best == null ? "UNKNOWN · no verified source" : describe(best), false
      );
   }

   static ResearchSupplyRequests.RequestPlan researchStockRequest(
      List<ItemStack> alternatives, int missing, List<Map<ItemStorage, Integer>> byWarehouse, Map<ItemStorage, Integer> unreserved
   ) {
      ResearchSupplyRequests.RequestPlan best = ResearchSupplyRequests.RequestPlan.unrestricted(List.of(), 0);

      for (ItemStack option : alternatives) {
         ItemStorage item = key(option);
         int free = unreserved.getOrDefault(item, 0);
         if (free > best.limit()) {
            List<Integer> counts = byWarehouse.stream().map(warehouse -> warehouse.getOrDefault(item, 0)).toList();
            int committed = Math.max(0, counts.stream().mapToInt(Integer::intValue).sum() - free);
            WarehouseReserves.Draw draw = WarehouseReserves.draw(counts, committed);
            int limit = Math.min(missing, draw.availableFromOneWarehouse());
            if (limit > best.limit()) {
               best = new ResearchSupplyRequests.RequestPlan(List.of(option), limit, draw.leaveBehind());
            }
         }
      }

      return best;
   }

   private static void reserveActiveBuilderNeeds(IColony colony, Map<ItemStorage, Integer> stock) {
      SharedSchematicBuilders.StockReservations sharedStock = SharedSchematicBuilders.fundedStock(colony);

      for (IBuilding building : colony.getServerBuildingManager().getBuildings().values()) {
         if (building instanceof AbstractBuildingStructureBuilder builder && builder.hasWorkOrder()) {
            List<ItemStack> held = MaterialTrickle.onHand(builder).values().stream().flatMap(Collection::stream).toList();
            Map<ItemStorage, Integer> funded = count(held);
            sharedStock.forLead().getOrDefault(builder, List.of()).forEach(stack -> funded.merge(key(stack), stack.getCount(), Integer::sum));
            Map<ItemStorage, Integer> bill = new HashMap<>();
            builder.getNeededResources().values().forEach(resource -> bill.merge(key(resource.getItemStack()), resource.getAmount(), Integer::sum));
            ConstructionStock.reserve(stock, ConstructionStock.missing(bill, Map.of(), funded));
         }
      }
   }

   private Map<ItemStorage, Integer> stockBeforeAddonCommitments(IColony colony, ColonyEconomy.WarehouseStock snapshot) {
      Map<ItemStorage, Integer> free = new LinkedHashMap<>(snapshot.total());
      this.reservePendingWork(colony, free);
      reserveActiveBuilderNeeds(colony, free);
      this.reserveDeliveryStock(colony, free);
      this.reserveOperatingFloors(colony, free);
      return free;
   }

   private Map<ItemStorage, Integer> committedStockView(IColony colony, ColonyEconomy.WarehouseStock snapshot, AddonOrders.Key ignore) {
      Map<ItemStorage, Integer> free = this.stockBeforeAddonCommitments(colony, snapshot);
      AddonRuntime.reserve(colony, free, ignore);
      return free;
   }

   ColonyEconomy.ReservationStock reservationStock(IColony colony) {
      return new ColonyEconomy.ReservationStock(colony, this.warehouseStock(colony));
   }

   int addonStock(IColony colony, ItemStack item, AddonApi.Region region, AddonOrders.Key ignore) {
      ColonyEconomy.WarehouseStock stock = this.warehouseStock(colony, region != null);
      return !stock.complete() ? -1 : scopedStock(stock, this.committedStockView(colony, stock, ignore), key(item), region);
   }

   private SupplyOutlook supplyOutlook(IColony colony, OperatingReserves.Review operating, int seedGap,
         Map<ItemStorage,Integer> free, Map<ItemStorage,Integer> building, ProductionMonitoring.Snapshot production) {
      var routes = this.logistics.snapshot(colony);
      var previous = this.strategyForecasts.get(ColonyAutopilot.colonyKey(colony));
      var last = previous == null ? null : previous.outlook();
      var watched = last == null ? null : last.sample().route();
      var orders = routes.warehouseDeliveries();
      // Keep observing the same token when native queue iteration changes.
      var grounds = colony.getWorld() instanceof ServerLevel level ? ColonyGrounds.find(level) : null;
      var ages = grounds == null ? Map.<String,Long>of() : grounds.logisticsFirstSeen(colony.getID());
      var route = orders.stream().min(Comparator
            .comparing((ColonyLogistics.WarehouseDelivery order) -> watched == null || !order.token().equals(watched.token()))
            .thenComparingLong(order -> ages.getOrDefault(order.token(), Long.MAX_VALUE))
            .thenComparing(ColonyLogistics.WarehouseDelivery::token)).orElse(null);
      SupplyOutlook.Route current = null;
      if (route != null) {
         var item = route.stack();
         current = new SupplyOutlook.Route(route.token(), item.getCount() + " " + BuiltInRegistries.ITEM.getKey(item.getItem())
            + " to " + route.destination().toShortString(), route.cargoDistance());
      }
      int matched = (int)orders.stream().filter(ColonyLogistics.WarehouseDelivery::matchingCargo).count();
      int fuel = Math.clamp((long)free.getOrDefault(key(new ItemStack(Items.COAL)), 0)
            + free.getOrDefault(key(new ItemStack(Items.CHARCOAL)), 0), 0, Integer.MAX_VALUE);
      int missing = Math.clamp(building.values().stream().mapToLong(n -> Math.max(n,0)).sum(), 0, Integer.MAX_VALUE);
      int shortfall = !AutopilotConfig.live(colony, AutopilotConfig.FORECAST_TOOLS_AND_FUEL)
            || production.partial() ? -1 : production.cookingFuel().values().stream().mapToInt(Integer::intValue).sum();
      boolean partial = routes.requestsLimited() || routes.storageLimited() || routes.warehouseCount() == 0;
      var sample = new SupplyOutlook.Sample(partial ? -1 : menuStock(colony,free), operating.servedYesterday(),
            seedGap, fuel, shortfall, missing, orders.size(), matched, routes.routing().unavailableRoutes(),
            routes.availableCouriers(), partial, current);
      var next = SupplyOutlook.update(last, colony.getWorld().getGameTime(), sample);
      // One read-only refresh per unchanged native route. No cancellation,
      // job reset, pickup creation, reassignment or deadline extension.
      if (next.refreshDue(last)) { this.reviewStalledRoute(colony); }
      return next;
   }

   boolean reviewStalledRoute(IColony colony) {
      if (!(colony.getWorld() instanceof ServerLevel level) || !level.getServer().isSameThread()
            || !level.isLoaded(colony.getCenter()) || !AutopilotConfig.masterOn()
            || !AutopilotConfig.get(colony, AutopilotConfig.JOB_WATCH)
            || !AutopilotConfig.productionPlanning(colony) || !AdaptiveDevelopment.enabled(colony)
            || !GovernorSettings.enabled(colony) || GovernorSettings.mode(colony) != GovernorSettings.Mode.AUTO
            || !GovernorSettings.permits(colony, StrategicPolicy.Category.SPENDING)) { return false; }
      this.logistics.invalidate(colony);
      this.hutSupplyChanged(colony);
      this.rota.add(level.getServer(), colony);
      return true;
   }

   int queuedKitchenFuel(IColony colony, BlockPos site) {
      var forecast = strategyForecast(colony);
      if (forecast == null || forecast.outlook().sample().partial()
            || forecast.outlook().sample().kitchenShortfall() < 1) { return 0; }
      // A live native fuel trip takes precedence over an extra buffer. Do
      // not credit its contents to inventory or change its delivery token.
      var routes = this.logistics.snapshot(colony);
      if (routes.requestsLimited() || routes.storageLimited() || routes.warehouseDeliveries().stream()
            .anyMatch(order -> order.destination().equals(site)
            && (order.stack().is(Items.CHARCOAL) || order.stack().is(Items.COAL)))) { return 0; }
      return forecast.kitchenFuel().getOrDefault(site, 0);
   }

   int readyFoodForResidents(IColony colony) {
      ColonyEconomy.WarehouseStock stock = this.warehouseStock(colony);
      if (!stock.complete()) {
         return 0;
      }

      LinkedHashMap<ItemStorage, Integer> available = new LinkedHashMap<>(stock.total());
      this.reservePendingWork(colony, available);
      reserveActiveBuilderNeeds(colony, available);
      this.reserveDeliveryStock(colony, available);
      AddonRuntime.reserve(colony, available, null);
      return Math.max(0, menuStock(colony, available));
   }

   private static int menuStock(IColony colony, Map<ItemStorage,Integer> available) {
      // Edible crops in storage are not proof of a servable meal. Count
      // only native menu entries from staffed, loaded, accessible kitchens.
      if (!(colony.getWorld() instanceof ServerLevel level)) { return -1; }
      var sites = colony.getServerBuildingManager().getBuildings().values();
      if (sites.size() > 512) { return -1; }
      var choices = new java.util.HashSet<ItemStorage>();
      for (var site : sites) {
         if (!(site instanceof com.minecolonies.core.colony.buildings.workerbuildings.BuildingCook cook)
               || !cook.isBuilt() || UpgradeDirector.tornDown(cook) || !level.isLoaded(cook.getID())
               || DashboardSiteSettings.protectedBuilding(colony, cook.getID())
               || cook.getAllAssignedCitizen().stream().noneMatch(c -> !c.isPaused()
                  && c.getJob() instanceof com.minecolonies.core.colony.jobs.JobCook
                  && c.getEntity().filter(e -> e.isAlive() && e.level() == level).isPresent())) { continue; }
         var menu = cook.getModule(com.minecolonies.core.colony.buildings.modules.BuildingModules.RESTAURANT_MENU);
         if (menu == null || menu.getMenu().size() > 64) { return -1; }
         choices.addAll(menu.getMenu());
         if (choices.size() > 256) { return -1; }
      }
      return (int)Math.min(Integer.MAX_VALUE, available.entrySet().stream()
            .filter(e -> choices.contains(new ItemStorage(e.getKey().getItemStack().copyWithCount(1)))
               && com.minecolonies.api.util.FoodUtils.EDIBLE.test(e.getKey().getItemStack()))
            .mapToLong(e -> Math.max(0, e.getValue())).sum());
   }

   // One earned harvest sale for an eligible first-tier research bill.
   // No player inventory, market price changes or standing export orders.
   boolean fundStudy(IColony colony, ServerLevel level, long fee) {
      if (!level.getServer().isSameThread() || level != colony.getWorld() || !AutopilotConfig.masterOn()
            || !AutopilotConfig.live(colony, AutopilotConfig.RESEARCH_CROP_SALE) || !AutopilotConfig.ECONOMY_EXCHANGE.get()
            || !AutopilotConfig.progressionMode(colony) || !AutopilotConfig.realisticProgression(colony)
            || !AutopilotConfig.productionPlanning(colony) || !AdaptiveDevelopment.enabled(colony)
            || GovernorSettings.mode(colony) != GovernorSettings.Mode.AUTO
            || !GovernorSettings.permits(colony, StrategicPolicy.Category.RESEARCH)
            || !GovernorSettings.permits(colony, StrategicPolicy.Category.SPENDING)
            || fee != AutopilotConfig.ECONOMY_ITEMS_PER_BUCK.get() || Treasury.credits(colony) != 0
            || EmergencyDirector.active(colony, EmergencyDirector.Kind.DEFENSE)
            || !ResearchSupplyRequests.hasWarehouseCourier(colony)
            || colony.getStatisticsManager().getStatTotal(com.minecolonies.api.util.constant.StatisticsConstants.CROPS_HARVESTED) < 256) {
         return false;
      }
      var people = colony.getCitizenManager().getCitizens();
      if (people.isEmpty() || people.size() > 128 || people.stream().anyMatch(c -> !(c.getSaturation() >= 5))) { return false; }
      var id = ColonyAutopilot.colonyKey(colony);
      this.logistics.invalidate(colony);
      this.warehouseScans.remove(id);
      var routes = this.logistics.snapshot(colony);
      if (routes.storageLimited() || routes.requestsLimited()) { return false; }
      var stock = this.warehouseStock(colony, true);
      if (!stock.complete() || stock.warehouses().size() != 1) { return false; }
      var warehouse = stock.warehouses().getFirst();
      var sample = new ItemStack(Items.POTATO);
      var free = this.committedStockView(colony, stock, null).getOrDefault(key(sample), 0);
      if (free < 128 + Math.max(128, people.size() * 8)
            || DashboardSiteSettings.protectedBuilding(colony, warehouse.getID())
            || !NativeFarmerDump.allowed(colony, level, warehouse.getID())
            || warehouse.getContainers().size() > 128
            || warehouse.reservedStacksExcluding(null).getOrDefault(key(sample), 0) > 0
            || colony.getServerBuildingManager().getBuildings().values().stream().noneMatch(h ->
               h instanceof com.minecolonies.core.colony.buildings.workerbuildings.BuildingCook
               && !h.getAllAssignedCitizen().isEmpty()
               && EmergencySupplies.count(h, stack -> stack.is(Items.BAKED_POTATO)) >= 2 * people.size())) { return false; }
      var racks = new ArrayList<TileEntityRack>();
      int slots = 0;
      for (var entry : stock.racks().entrySet()) {
         if (entry.getValue().stock().getOrDefault(key(sample), 0) <= 0) { continue; }
         var at = entry.getKey();
         if (!NativeFarmerDump.allowed(colony, level, at) || !warehouse.isInBuilding(at)
               || !HutPlacement.ownsStorage(warehouse, at) || !(level.getBlockEntity(at) instanceof TileEntityRack rack)
               || !warehouse.getID().equals(((com.backwards.colonyautopilot.mixin.RackOwnerAccessor)rack).colonyautopilot$buildingPosition())
               || (slots += rack.getInventory().getSlots()) > 4096) { return false; }
         racks.add(rack);
      }
      if (racks.isEmpty()) { return false; }
      var inventory = new net.neoforged.neoforge.items.wrapper.CombinedInvWrapper(racks.stream()
            .map(TileEntityRack::getInventory).toArray(net.neoforged.neoforge.items.IItemHandlerModifiable[]::new));
      var before = new HutRecipeProcurement.Trial(inventory, null);
      var after = new HutRecipeProcurement.Trial(before);
      if (before.count(sample) < free || !after.take(sample.copyWithCount(64)) || !after.take(sample.copyWithCount(64))
            || !before.commit(inventory, new HutRecipeProcurement.Step(ItemStack.EMPTY, after.slots))) { return false; }
      racks.forEach(TileEntityRack::setChanged);
      this.warehouseScans.remove(id);
      this.logistics.invalidate(colony);
      Treasury.deposit(colony, level, 1, Treasury.Line.EXCHANGE);
      ColonyAutopilot.LOGGER.info("Study sale paid 128 harvested potatoes from {} free, rack balance {} -> {}, treasury now {}",
            free, before.count(sample), after.count(sample), Treasury.credits(colony));
      return true;
   }

   Map<ItemStorage, Integer> availableRecruitmentStock(IColony colony) {
      ColonyEconomy.WarehouseStock snapshot = this.warehouseStock(colony);
      return snapshot.complete() ? this.committedStockView(colony, snapshot, null) : Map.of();
   }

   Map<ItemStorage, Integer> availableHutCraftStock(IColony colony, AddonApi.Region region) {
      if (region == null) {
         return this.availableRecruitmentStock(colony);
      }

      ColonyEconomy.WarehouseStock snapshot = this.warehouseStock(colony, true);
      if (!snapshot.complete()) {
         return Map.of();
      }

      Map<ItemStorage, Integer> free = this.committedStockView(colony, snapshot, null);
      Map<ItemStorage, Integer> local = new LinkedHashMap<>();

      for (Entry<BlockPos, ColonyEconomy.RackStock> rack : snapshot.racks().entrySet()) {
         if (region.contains(rack.getKey()) && region.contains(rack.getValue().warehouse().getID())) {
            rack.getValue().stock().forEach((item, count) -> local.merge(item, count, Integer::sum));
         }
      }

      local.replaceAll((item, count) -> Math.max(0, count - snapshot.total().getOrDefault(item, 0) + free.getOrDefault(item, 0)));
      return local;
   }

    private static int scopedStock(final WarehouseStock stock, final Map<ItemStorage, Integer> uncommitted, final ItemStorage key,
      final com.backwards.colonyautopilot.api.AddonApi.Region region)
    {
        final int free = uncommitted.getOrDefault(key, 0);
        if (region == null) { return free; }
        final int local = stock.racks().entrySet().stream().filter(rack -> region.contains(rack.getValue().warehouse().getID())
          && region.contains(rack.getKey())).mapToInt(rack -> rack.getValue().stock().getOrDefault(key, 0)).sum();
        return Math.max(0, local - (stock.total().getOrDefault(key, 0) - free));
    }

   private ColonyEconomy.AddonDelivery addonDeliveryPlan(IColony colony, AddonApi.Resource request, AddonApi.Region region, AddonOrders.Key key) {
      Item item = BuiltInRegistries.ITEM.getOptional(request.item()).orElse(Items.AIR);
      if (item != Items.AIR && colony.getWorld() instanceof ServerLevel level && ResearchSupplyRequests.hasWarehouseCourier(colony)) {
         ColonyEconomy.WarehouseStock ware = this.warehouseStock(colony, region != null);
         if (!ware.complete()) {
            return null;
         }

         IBuilding target = request.destination() != null
            ? (IBuilding)colony.getServerBuildingManager().getBuilding(request.destination())
            : ware.warehouses().stream().filter(at -> AddonRuntime.inside(region, at.getID())).findFirst().orElse(null);
         if (target != null
            && target.getBuildingLevel() >= 1
            && level.isLoaded(target.getID())
            && !DashboardSiteSettings.protectedBuilding(colony, target.getID())) {
            ItemStack stack = new ItemStack(item);
            Map<ItemStorage, Integer> free = this.committedStockView(colony, ware, key);
            if (region != null) {
               return regionalDeliveryPlan(colony, request, region, ware, target, stack, free);
            }

            List<Map<ItemStorage, Integer>> sources = new ArrayList<>();

            for (int index = 0; index < ware.warehouses().size(); index++) {
               IBuilding source = ware.warehouses().get(index);
               if (source != target && AddonRuntime.inside(region, source.getID())) {
                  sources.add(ware.byWarehouse().get(index));
               }
            }

            ItemStorage itemKey = key(stack);
            int total = ware.total().getOrDefault(itemKey, 0);
            int local = sources.stream().mapToInt(source -> source.getOrDefault(itemKey, 0)).sum();
            int available = Math.max(0, local - total + free.getOrDefault(itemKey, 0));
            int receiving = ResearchSupplyRequests.freeRackSpace(colony, target, stack, request.count());
            ResearchSupplyRequests.RequestPlan plan = researchStockRequest(
               List.of(stack), Math.min(receiving, request.count()), sources, Map.of(itemKey, available)
            );
            return plan.limit() > 0 ? new ColonyEconomy.AddonDelivery(target, stack, plan.limit(), plan.leaveBehind(), null, null) : null;
         } else {
            return null;
         }
      } else {
         return null;
      }
   }

   private static ColonyEconomy.AddonDelivery regionalDeliveryPlan(
      IColony colony,
      AddonApi.Resource request,
      AddonApi.Region region,
      ColonyEconomy.WarehouseStock stock,
      IBuilding target,
      ItemStack item,
      Map<ItemStorage, Integer> free
   ) {
      if (request.destination() != null && AddonDeliveryRoute.destinationAllowed(colony, target, region)) {
         int receiving = ResearchSupplyRequests.freeRackSpace(colony, target, item, request.count());
         if (receiving == 0) {
            return null;
         }

         ItemStorage indexed = key(item);
         int available = free.getOrDefault(indexed, 0);
         if (available == 0) {
            return null;
         }

         int floor = Math.max(0, stock.total().getOrDefault(indexed, 0) - available);
         int limit = Math.min(available, receiving);
         ColonyEconomy.AddonDelivery best = null;

         for (Entry<BlockPos, ColonyEconomy.RackStock> entry : stock.racks().entrySet().stream().sorted(Entry.comparingByKey()).toList()) {
            BlockPos rack = entry.getKey();
            ColonyEconomy.RackStock inventory = entry.getValue();
            int count = Math.min(limit, inventory.stock().getOrDefault(indexed, 0) - floor);
            if (count > (best == null ? 0 : best.count())
               && inventory.warehouse() != target
               && inventory.warehouse() instanceof BuildingWareHouse warehouse
               && AddonDeliveryRoute.sourceAllowed(colony, warehouse, region)
               && AddonDeliveryRoute.rackAllowed(colony, warehouse, rack, region)) {
               best = new ColonyEconomy.AddonDelivery(target, item, count, floor, warehouse.getID(), rack);
               if (count == limit) {
                  return best;
               }
            }
         }

         return best;
      } else {
         return null;
      }
   }

   String addonDeliveryHold(IColony colony, AddonApi.Resource request, AddonApi.Region region, AddonOrders.Key key) {
      if (this.addonDeliveryPlan(colony, request, region, key) != null) {
         return null;
      } else {
         return region == null
            ? "Needs complete uncommitted stock, a Courier and a loaded destination rack"
            : "Regional delivery needs uncommitted stock in an eligible regional rack, its assigned Courier and a loaded regional destination with space";
      }
   }

   ColonyEconomy.NativeAddonDelivery addonDelivery(IColony colony, AddonApi.Resource request, AddonApi.Region region, AddonOrders.Key key) {
      this.warehouseScans.remove(ColonyAutopilot.colonyKey(colony));
      ColonyEconomy.AddonDelivery plan = this.addonDeliveryPlan(colony, request, region, key);
      if (plan == null) {
         return null;
      }

      boolean regional = plan.rack() != null;
      String description = regional ? AddonDeliveryRoute.description(key, plan.warehouse(), plan.rack()) : "Colony Autopilot addon supply / " + key.id();
      StackList delivery = new StackList(
         List.of(plan.item()), regional, regional, false, ItemStack.EMPTY, description, plan.count(), plan.count(), plan.floor()
      );
      IToken<? extends Object> token = plan.rack() == null
         ? plan.destination().createRequest(delivery, true)
         : AddonDeliveryRoute.create(plan.destination(), delivery);
      this.logistics.invalidate(colony);
      return token != null && token.getIdentifier() instanceof UUID id ? new ColonyEconomy.NativeAddonDelivery(id.toString(), plan.count()) : null;
   }

   String addonProduction(IColony colony, AddonApi.Resource request, AddonOrders.Key owner, boolean dispatch) {
      if (AutopilotConfig.productionPlanning(colony) && ResearchSupplyRequests.hasWarehouseCourier(colony)) {
         Item item = BuiltInRegistries.ITEM.getOptional(request.item()).orElse(Items.AIR);
         if (item == Items.AIR) {
            return "Missing item registration";
         }

         ColonyEconomy.WarehouseStock snapshot = this.warehouseStock(colony);
         if (!snapshot.complete()) {
            return "Warehouse stock review is incomplete (unavailable storage or storage scan limit)";
         }

         IBuilding target = snapshot.warehouses()
            .stream()
            .filter(warehouse -> !DashboardSiteSettings.protectedBuilding(colony, warehouse.getID()))
            .filter(warehouse -> ResearchSupplyRequests.freeRackSpace(colony, warehouse, new ItemStack(item), 1) > 0)
            .findFirst()
            .orElse(null);
         if (target == null) {
            return "Production needs free space in a loaded Warehouse rack";
         }

         Map<ItemStorage, Integer> stock = this.committedStockView(colony, snapshot, owner);
         ItemStack sample = new ItemStack(item);
         ItemStorage itemKey = key(sample);
         if (snapshot.total().getOrDefault(itemKey, 0) > stock.getOrDefault(itemKey, 0)) {
            return "Matching stock is committed to another project or reserve";
         }

         if (requests(target).stream().anyMatch(existing -> existing.getRequest() instanceof StackList list && list.matches(sample))) {
            return "Waiting for an existing native Warehouse request";
         }

         int batch = Math.min(sample.getMaxStackSize(), request.count() - stock.getOrDefault(itemKey, 0));
         if (batch <= 0) {
            return null;
         }

         SupplyChain.Decision<ProductionRecipes.Option> route = this.supplyChain(colony, stock, true)
            .plan(itemKey, stock.getOrDefault(itemKey, 0) + batch, stock);
         if (!route.deterministic() || route.recipes().isEmpty()) {
            return describe(route) + " · awaiting a verified native supply chain";
         }

         if (!dispatch) {
            return null;
         }

         if (!this.activate(colony, route)) {
            return "A native workshop could not accept a compatible recipe";
         }

         target.createRequest(
            new StackList(List.of(sample), true, true, false, ItemStack.EMPTY, "Colony Autopilot addon supply / " + owner.id(), batch, 1, 0), true
         );
         return "Native Warehouse production requested · " + describe(route);
      } else {
         return "Needs production planning and an assigned Warehouse Courier";
      }
   }

   private static IRequest<?> addonRequest(IColony colony, String token, AddonOrders.Key key) {
      try {
         StandardToken id = new StandardToken(UUID.fromString(token));
         IRequest<?> request = colony.getRequestManager().getRequestForToken(id);
         return request != null && request.getRequest() instanceof StackList list && key.id().equals(AddonDeliveryRoute.requestId(list)) ? request : null;
      } catch (IllegalArgumentException invalid) {
         return null;
      }
   }

   String addonDeliveryHoldWhileActive(IColony colony, String token, AddonOrders.Key key) {
      IRequest<?> request = addonRequest(colony, token, key);
      if (request != null && AddonDeliveryRoute.regional(request) && !request.hasChildren() && request.getDeliveries().isEmpty()) {
         AddonDeliveryRoute.Route route = AddonDeliveryRoute.parse(((StackList)request.getRequest()).getDescription());
         if (route == null) {
            return "Missing or invalid regional delivery route";
         }

         String hold = AddonDeliveryRoute.routeHold(colony, request, route);
         if (hold != null) {
            return hold;
         }

         IRequestManager manager = colony.getRequestManager();
         return Objects.equals(manager.getResolverForRequest(request.getId()), manager.getRetryingRequestResolver())
            ? "Regional delivery is waiting for its native source; retrying from eligible racks"
            : null;
      } else {
         return null;
      }
   }

   boolean addonDeliveryDispatched(IColony colony, String token, AddonOrders.Key key) {
      IRequest<?> request = addonRequest(colony, token, key);
      return request != null && (request.hasChildren() || !request.getDeliveries().isEmpty());
   }

   AddonApi.State addonDeliveryState(IColony colony, String token, AddonOrders.Key key) {
      IRequest<?> nativeRequest = addonRequest(colony, token, key);
      if (nativeRequest == null) {
         return AddonApi.State.FAILED;
      }

      return switch (nativeRequest.getState()) {
         case COMPLETED, RECEIVED -> AddonApi.State.COMPLETED;
         case CANCELLED, FAILED -> AddonApi.State.FAILED;
         default -> AddonApi.State.STARTED;
      };
   }

   void cancelAddonDelivery(IColony colony, String token, AddonOrders.Key key) {
      IRequest<?> request = addonRequest(colony, token, key);
      if (request != null && ColonyLogistics.isOpen(request.getState())) {
         colony.getRequestManager().updateRequestState(request.getId(), RequestState.CANCELLED);
         this.logistics.invalidate(colony);
      }
   }

   void cancelAddonProduction(IColony colony, AddonOrders.Key key) {
      String description = "Colony Autopilot addon supply / " + key.id();

      for (IBuilding warehouse : warehouses(colony)) {
         for (IRequest<?> request : requests(warehouse)) {
            if (request.getRequest() instanceof StackList list && list.getDescription().equals(description) && ColonyLogistics.isOpen(request.getState())) {
               colony.getRequestManager().updateRequestState(request.getId(), RequestState.CANCELLED);
            }
         }
      }
   }

   private ColonyEconomy.WarehouseStock warehouseStock(IColony colony) {
      return this.warehouseStock(colony, false);
   }

   private ColonyEconomy.WarehouseStock warehouseStock(IColony colony, boolean perRack) {
      if (!(colony.getWorld() instanceof ServerLevel level)) {
         return new ColonyEconomy.WarehouseStock(0L, Map.of(), List.of(), List.of(), Map.of(), false);
      } else {
         ColonyId var22 = ColonyAutopilot.colonyKey(colony);
         long now = level.getGameTime();
         ColonyEconomy.WarehouseStock previous = this.warehouseScans.get(var22);
         if (previous == null || previous.tick() != now || perRack && previous.racks() == null) {
            Map<ItemStorage, Integer> counts = new LinkedHashMap<>();
            List<Map<ItemStorage, Integer>> byWarehouse = new ArrayList<>();
            List<IBuilding> observedWarehouses = new ArrayList<>();
            Map<BlockPos, ColonyEconomy.RackStock> racks = perRack ? new LinkedHashMap<>() : null;
            HashSet<BlockPos> seen = new HashSet<>();
            ColonyEconomy.WarehouseScanBudget slots = new ColonyEconomy.WarehouseScanBudget();
            boolean complete = true;

            label62:
            for (IBuilding warehouse : registeredWarehouses(colony)) {
               if (level.isLoaded(warehouse.getID()) && warehouse.getTileEntity() != null && warehouse.getItemHandlerCap() != null) {
                  Map<ItemStorage, Integer> local = new LinkedHashMap<>();
                  observedWarehouses.add(warehouse);
                  byWarehouse.add(local);

                  for (BlockPos pos : warehouse.getContainers()) {
                     if (seen.add(pos)) {
                        if (!level.isLoaded(pos)) {
                           complete = false;
                        } else if (level.getBlockEntity(pos) instanceof TileEntityRack rack) {
                           Map<ItemStorage, Integer> contents = perRack ? new LinkedHashMap<>() : local;
                           if (!slots.read(rack.getInventory(), counts, contents)) {
                              complete = false;
                              break label62;
                           }

                           if (perRack && !contents.isEmpty()) {
                              contents.forEach((item, amount) -> local.merge(item, amount, Integer::sum));
                              racks.put(pos, new ColonyEconomy.RackStock(warehouse, contents));
                           }
                        }
                     }
                  }
               } else {
                  complete = false;
               }
            }

            ColonyEconomy.WarehouseStock snapshot = new ColonyEconomy.WarehouseStock(now, counts, byWarehouse, List.copyOf(observedWarehouses), racks, complete);
            this.warehouseScans.put(var22, snapshot);
            return snapshot;
         } else {
            return previous;
         }
      }
   }

   private boolean activate(IColony colony, SupplyChain.Decision<ProductionRecipes.Option> route) {
      for (ProductionRecipes.Option recipe : route.recipes()) {
         if (!this.workshops.learnRecipe(colony, recipe).available()) {
            return false;
         }
      }

      return true;
   }

   private static String describe(SupplyChain.Decision<ProductionRecipes.Option> outcome) {
      String chain = outcome.recipes().stream().map(recipe -> recipe.building().getBuildingDisplayName()).distinct().collect(Collectors.joining(" → "));
      return outcome.state() + (chain.isEmpty() ? (outcome.why().isEmpty() ? "" : " · " + outcome.why()) : " · " + chain);
   }

   private record Activity(long tick, int crafted, int delivered, String text) {
   }

   private record AddonDelivery(IBuilding destination, ItemStack item, int count, int floor, BlockPos warehouse, BlockPos rack) {
   }

   record CitySupplies(int bread, int breadTarget, boolean hasWarehouse, ColonyEconomy.ConstructionSupply construction) {
      static final ColonyEconomy.CitySupplies UNKNOWN = new ColonyEconomy.CitySupplies(0, 0, false, ColonyEconomy.ConstructionSupply.UNKNOWN);

      boolean foodReserveMet() {
         return this.hasWarehouse && this.bread > 0 && this.bread >= this.breadTarget;
      }
   }

   enum ConstructionSupply {
      UNKNOWN,
      ACCOUNTED_FOR,
      PRODUCTION_NEEDED,
      BLOCKED;
   }

   private record Demand(ItemStack stack, String project, String requestPurpose) {
        Demand(final ItemStack stack, final String project)
        {
            this(stack, project, "");
        }

      String requestDescription() {
         return "Colony Autopilot production / " + this.requestPurpose + this.stack.getDescriptionId();
      }
   }

   record NativeAddonDelivery(String token, int count) {
   }

   private record OperatingReview(long expires, OperatingReserves.Review snapshot) {
   }

   record PreparedTable(ConstructionPreflight.PreparedProject project, ItemStack wanted) {
   }

   record ProjectForecast(Map<ItemStorage, Integer> construction, Map<ItemStorage, Integer> research) {
   }

   private record RackStock(IBuilding warehouse, Map<ItemStorage, Integer> stock) {
   }

   record ResearchSupply(ResearchSupplyRequests.RequestPlan request, String detail, boolean actionable, boolean deferred) {
        ResearchSupply(final ResearchSupplyRequests.RequestPlan request, final String detail, final boolean actionable)
        {
            this(request, detail, actionable, false);
        }
   }

   final class ReservationStock {
      private final IColony colony;
      private final ColonyEconomy.WarehouseStock snapshot;
      private final Map<ItemStorage, Integer> free;

      private ReservationStock(final IColony colony, final ColonyEconomy.WarehouseStock snapshot) {
         this.colony = colony;
         this.snapshot = snapshot;
         this.free = snapshot.complete() ? ColonyEconomy.this.stockBeforeAddonCommitments(colony, snapshot) : Map.of();
      }

      int verify(ItemStack stack, AddonApi.Region region, int held) {
         if (!this.snapshot.complete()) {
            return -1;
         }

         ItemStorage item = ColonyEconomy.key(stack);
         ColonyEconomy.WarehouseStock observed = region == null ? this.snapshot : ColonyEconomy.this.warehouseStock(this.colony, true);
         if (!observed.complete()) {
            return -1;
         }

         int retained = Math.min(held, ColonyEconomy.scopedStock(observed, this.free, item, region));
         if (retained > 0) {
            this.free.computeIfPresent(item, (ignored, before) -> before - retained);
         }

         return retained;
      }
   }

   private record ReserveReview(long expires, Map<Item, Integer> floors) {
   }

   static final class WarehouseScanBudget {
      private int remaining = 12288;

      boolean read(IItemHandler rack, Map<ItemStorage, Integer> total, Map<ItemStorage, Integer> local) {
         int slots = rack.getSlots();
         int read = Math.min(this.remaining, slots);

         for (int slot = 0; slot < read; slot++) {
            ItemStack stack = rack.getStackInSlot(slot);
            if (!stack.isEmpty()) {
               ItemStorage item = ColonyEconomy.key(stack);
               total.merge(item, stack.getCount(), Integer::sum);
               local.merge(item, stack.getCount(), Integer::sum);
            }
         }

         this.remaining -= read;
         return read == slots;
      }
   }

   private record WarehouseStock(
      long tick,
      Map<ItemStorage, Integer> total,
      List<Map<ItemStorage, Integer>> byWarehouse,
      List<IBuilding> warehouses,
      Map<BlockPos, ColonyEconomy.RackStock> racks,
      boolean complete
   ) {
   }
}
