// Colony Autopilot - created by Backwards - https://www.curseforge.com/members/backwards/projects - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import com.ldtteam.structurize.api.RotationMirror;
import com.ldtteam.structurize.blueprints.v1.Blueprint;
import com.ldtteam.structurize.placement.StructurePlacer;
import com.ldtteam.structurize.placement.structure.IStructureHandler;
import com.ldtteam.structurize.storage.StructurePacks;
import com.minecolonies.api.blocks.AbstractBlockHut;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.buildings.workerbuildings.ITownHall;
import com.minecolonies.api.colony.workorders.IBuilderWorkOrder;
import com.minecolonies.api.colony.workorders.WorkOrderType;
import com.minecolonies.api.crafting.ItemStorage;
import com.minecolonies.api.entity.ai.workers.util.IBuilderUndestroyable;
import com.minecolonies.api.items.component.ColonyId;
import com.minecolonies.api.util.LoadOnlyStructureHandler;
import com.minecolonies.core.colony.buildingextensions.FarmField;
import com.minecolonies.core.colony.buildings.AbstractSchematicProvider;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingBuilder;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingWareHouse;
import com.minecolonies.core.colony.workorders.AbstractWorkOrder;
import com.minecolonies.core.colony.workorders.WorkOrderBuilding;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.Map.Entry;
import java.util.concurrent.CompletableFuture;
import java.util.function.BiConsumer;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.fml.loading.FMLEnvironment;

final class ConstructionPreflight {
   private static final int MAX_CELLS = 65536;
   private static final int CELLS_PER_TICK = 768;
   private static final int MAX_PENDING = 4;
   private static final int MAX_CACHED = 128;
   private static final int MAX_LOAD_TICKS = 400;
   private static final int ESTIMATE_LIFETIME = 2400;
   private final Map<ConstructionPreflight.Site, ConstructionPreflight.Forecast> forecasts = new LinkedHashMap<>();
   private final Map<ConstructionPreflight.Site, ConstructionPreflight.Scan> pending = new LinkedHashMap<>();
   private final Map<ColonyId, ConstructionPreflight.Stock> stocks = new HashMap<>();
   private BiConsumer<IColony, Map<ItemStorage, Integer>> adjustWarehouse = (colony, stock) -> {};

   void setWarehouseAvailability(BiConsumer<IColony, Map<ItemStorage, Integer>> adjust) {
      this.adjustWarehouse = adjust;
   }

   void invalidateStock(IColony colony) {
      this.stocks.remove(ColonyAutopilot.colonyKey(colony));
   }

   String hold(IColony colony, IBuilding building) {
      if (colony.getWorld() instanceof ServerLevel level
         && building.getBuildingLevel() >= 0
         && building.getBuildingLevel() < building.getMaxBuildingLevel()
         && (hasLoadedWarehouse(colony) || foundingSpecialistBill(colony, building.getBuildingType().getBuildingBlock(), building.getBuildingLevel() + 1))) {
         WorkOrderType type = building.getBuildingLevel() == 0 ? WorkOrderType.BUILD : WorkOrderType.UPGRADE;
         WorkOrderBuilding order = WorkOrderBuilding.create(type, building);
         ConstructionPreflight.Design design = new ConstructionPreflight.Design(
            order.getStructurePack(),
            order.getStructurePath(),
            order.getRotationMirror(),
            order.getTargetLevel(),
            building.getBuildingType().getBuildingBlock()
         );
         return this.evaluate(colony, level, building.getID(), design, order::canBuild, false);
      } else {
         return null;
      }
   }

   ConstructionPreflight.MaterialCheck checkedMaterials(IColony colony, IBuilding building) {
      if (!(colony.getWorld() instanceof ServerLevel level)) {
         return null;
      } else {
         ConstructionPreflight.Forecast forecast = this.forecasts
            .get(new ConstructionPreflight.Site(ColonyAutopilot.colonyKey(colony), building.getID(), building.getBuildingType().getBuildingBlock()));
         return forecast != null
               && !forecast.pending
               && forecast.unavailable == null
               && forecast.stockCheckedAt == level.getGameTime()
               && forecast.design.level() == building.getBuildingLevel() + 1
            ? new ConstructionPreflight.MaterialCheck(forecast.needed, forecast.missing)
            : null;
      }
   }

   String infrastructureHold(IColony colony, ServerLevel level, IBuilderWorkOrder order) {
      Blueprint blueprint = order.getBlueprint();
      LoadOnlyStructureHandler handler = new LoadOnlyStructureHandler(level, order.getLocation(), blueprint, order.getRotationMirror());
      StructurePlacer placer = new StructurePlacer(handler);
      Map<ItemStorage, Integer> needed = new LinkedHashMap<>();

      for (BlockPos relative : BlockPos.betweenClosed(BlockPos.ZERO, new BlockPos(blueprint.getSizeX() - 1, blueprint.getSizeY() - 1, blueprint.getSizeZ() - 1))) {
         BlockState state = blueprint.getBlockState(relative);
         if (!state.isAir() && !(state.getBlock() instanceof IBuilderUndestroyable)) {
            BlockPos actual = handler.getProgressPosInWorld(relative);

            for (ItemStack item : placer.getResourceRequirements(level, actual, relative, state, blueprint.getTileEntityData(actual, relative))
               .getRequiredItems()) {
               add(needed, item, item.getCount());
            }
         }
      }

      ConstructionPreflight.Stock stock = this.collectStock(colony, level.getGameTime());
      Map<ItemStorage, Integer> best = null;

      for (Entry<BuildingBuilder, Map<ItemStorage, Integer>> entry : stock.builders().entrySet()) {
         if (level.isLoaded(entry.getKey().getID())
            && order.canBuild((IBuilding)entry.getKey())
            && !(entry.getKey().getID().distSqr(order.getLocation()) > 10000.0)) {
            Map<ItemStorage, Integer> missing = ConstructionStock.missing(needed, stock.warehouse(), entry.getValue());
            if (missing.isEmpty()) {
               return null;
            }

            if (best == null || ConstructionStock.total(missing) < ConstructionStock.total(best)) {
               best = missing;
            }
         }
      }

      return best == null ? "A loaded, idle and staffed Builder's Hut in reach is required" : shortageMessage(order.getTargetLevel(), best);
   }

   String holdPlacement(IColony colony, ServerLevel level, BlockPos pos, String pack, String levelOnePath, RotationMirror rotation, Block hut) {
      ColonyId colonyId = ColonyAutopilot.colonyKey(colony);
      Iterator<Entry<ConstructionPreflight.Site, ConstructionPreflight.Forecast>> obsolete = this.forecasts.entrySet().iterator();

      while (obsolete.hasNext()) {
         Entry<ConstructionPreflight.Site, ConstructionPreflight.Forecast> entry = obsolete.next();
         ConstructionPreflight.Site old = entry.getKey();
         if (entry.getValue().prePlacement
            && old.hut() == hut
            && old.colony().equals(colonyId)
            && !old.pos().equals(pos)
            && colony.getServerBuildingManager().getBuilding(old.pos()) == null) {
            this.cancel(old);
            obsolete.remove();
         }
      }

      return !hasLoadedWarehouse(colony) && !foundingSpecialistBill(colony, hut, 1)
         ? null
         : this.evaluate(
            colony,
            level,
            pos,
            new ConstructionPreflight.Design(pack, levelOnePath, rotation, 1, hut),
            crew -> crew.getPosition().distSqr(pos) <= 10000.0,
            true
         );
   }

    private static boolean foundingSpecialistBill(IColony colony,Block hut,int targetLevel){
        return foundingResidence(colony,hut,targetLevel) || hut==com.minecolonies.api.blocks.ModBlocks.blockHutTavern && targetLevel==1
            && AdaptiveDevelopment.enabled(colony) && AutopilotConfig.hutProcurement(colony) || hut==com.minecolonies.api.blocks.ModBlocks.blockHutBuilder
            && targetLevel==2 && AdaptiveDevelopment.enabled(colony) && AutopilotConfig.hutProcurement(colony)
            || hut==com.minecolonies.api.blocks.ModBlocks.blockHutLumberjack && targetLevel>=2 && targetLevel<=3
                && AdaptiveDevelopment.enabled(colony) && AutopilotConfig.hutProcurement(colony);
    }

   boolean heldBuilderUpgrade(IColony colony, IBuilding builder, long now) {
      ConstructionPreflight.Forecast forecast = this.forecasts
         .get(new ConstructionPreflight.Site(ColonyAutopilot.colonyKey(colony), builder.getID(), ModBlocks.blockHutBuilder));
      return builder.getBuildingLevel() == 1
         && forecast != null
         && forecast.design.level() == 2
         && now >= forecast.evaluated && now - forecast.evaluated < 2400L
         && (forecast.specialistHeld || warehouseSpecialistDebt(colony, forecast, now));
   }

   /** A warehouse is storage, not evidence that a specialist can supply the
    * current bill. Ignore pending scans, ordinary raw shortages and stale debt. */
   private static boolean warehouseSpecialistDebt(IColony colony, Forecast forecast, long now) {
      if (forecast.pending || forecast.unavailable != null || forecast.stockCheckedAt < 0
            || now < forecast.stockCheckedAt || now - forecast.stockCheckedAt >= 2400L
            || !hasLoadedWarehouse(colony) || !AdaptiveDevelopment.enabled(colony)
            || !AutopilotConfig.hutProcurement(colony)) { return false; }
      return forecast.missing.entrySet().stream().anyMatch(entry -> entry.getValue() > 0
            && entry.getKey().getItemStack().getItem() instanceof net.minecraft.world.item.BlockItem block
            && block.getBlock() instanceof com.ldtteam.domumornamentum.block.IMateriallyTexturedBlock);
   }

   private static boolean foundingResidence(IColony colony, Block hut, int targetLevel) {
      ITownHall hall = (ITownHall)colony.getServerBuildingManager().getTownHall();
      return hut == ModBlocks.blockHutHome && targetLevel == 1 && hall != null && AdaptiveDevelopment.enabled(colony) && AutopilotConfig.hutProcurement(colony);
   }

   private String evaluate(
      IColony colony, ServerLevel level, BlockPos pos, ConstructionPreflight.Design design, Predicate<BuildingBuilder> canBuild, boolean prePlacement
   ) {
      if (colony.getServerBuildingManager()
         .getBuildings()
         .values()
         .stream()
         .noneMatch(other -> other instanceof BuildingBuilder crew && idleCrew(crew) && canBuild.test(crew))) {
         return null;
      }

      ConstructionPreflight.Site site = new ConstructionPreflight.Site(ColonyAutopilot.colonyKey(colony), pos, design.hut());
      long now = level.getGameTime();
      ConstructionPreflight.Forecast forecast = this.forecasts.get(site);
      if (forecast == null || !design.equals(forecast.design) || !forecast.pending && now - forecast.started >= 2400L) {
         if (this.pending.size() >= 4 && !this.pending.containsKey(site)) {
            return "waiting for a blueprint material scan slot";
         }

         this.cancel(site);
         ConstructionPreflight.Forecast previous = forecast;
         forecast = new ConstructionPreflight.Forecast(design, now);
         if (previous != null && design.equals(previous.design)) {
            forecast.needed = previous.needed;
            forecast.missing = previous.missing;
            forecast.crew = previous.crew;
            forecast.crewStock = previous.crewStock;
            forecast.retained = previous.retained;
            forecast.stockCheckedAt = previous.stockCheckedAt;
         }

         this.forecasts.put(site, forecast);
         if (this.forecasts.size() > 128) {
            ConstructionPreflight.Site oldest = this.forecasts.keySet().iterator().next();
            this.cancel(oldest);
            this.forecasts.remove(oldest);
         }

         if (design.path() != null && !design.path().isBlank() && design.pack() != null && !design.pack().isBlank()) {
            this.pending.put(site, new ConstructionPreflight.Scan(level, design));
         } else {
            unavailable(forecast, "the blueprint path or pack is unavailable");
         }
      }

      forecast.prePlacement = prePlacement;
      forecast.evaluated = now;
      if (forecast.pending) {
         return "waiting for the level " + design.level() + " blueprint material estimate";
      }

      if (forecast.unavailable == null && !forecast.needed.isEmpty()) {
         if (foundingSpecialistBill(colony, design.hut(), design.level()) && !hasLoadedWarehouse(colony)) {
            forecast.specialistHeld = false;

            for (Entry<ItemStorage, Integer> line : forecast.needed.entrySet()) {
               ItemStack sample = line.getKey().getItemStack();
               String hold = HutRecipeProcurement.foundingMaterialHold(colony, level, sample, line.getValue());
               if (hold != null
                  && (
                     !FoundingArchitectCraft.preparationProject(colony, design.hut(), design.level(), pos, stacks(forecast.needed))
                        || !FoundingArchitectCraft.payableAtHall(colony, level, sample)
                  )) {
                  forecast.specialistHeld = true;
                  return hold;
               }
            }

            return null;
         } else {
            ConstructionPreflight.Stock previous = this.stocks.get(site.colony());
            ConstructionPreflight.Stock stock = previous != null && previous.tick() == now ? previous : this.collectStock(colony, now);
            this.stocks.put(site.colony(), stock);
            forecast.crew = null;
            forecast.crewStock = Map.of();
            forecast.missing = ConstructionStock.missing(forecast.needed, stock.warehouse(), Map.of());
            int mostCovered = 0;

            for (Entry<BuildingBuilder, Map<ItemStorage, Integer>> entry : stock.builders().entrySet()) {
               if (canBuild.test(entry.getKey())) {
                  Map<ItemStorage, Integer> shortage = ConstructionStock.missing(forecast.needed, stock.warehouse(), entry.getValue());
                  int covered = ConstructionStock.total(forecast.needed)
                     - ConstructionStock.total(ConstructionStock.missing(forecast.needed, Map.of(), entry.getValue()));
                  if (ConstructionStock.total(shortage) < ConstructionStock.total(forecast.missing)
                     || shortage.equals(forecast.missing) && covered > mostCovered) {
                     forecast.crew = entry.getKey().getID();
                     forecast.crewStock = Map.copyOf(entry.getValue());
                     forecast.missing = shortage;
                     mostCovered = covered;
                  }
               }
            }

            forecast.stockCheckedAt = now;
            return forecast.missing.isEmpty() ? null : shortageMessage(design.level(), forecast.missing);
         }
      } else {
         forecast.missing = Map.of();
         forecast.stockCheckedAt = now;
         return null;
      }
   }

   // MineColonies can assign an unclaimed order to any crew. A bill paid
   // partly from a particular Builder's inventory is only ready for that crew.
   BlockPos fundedCrew(IColony colony, ServerLevel level, IBuilding building) {
      if (building.getBuildingLevel() != 0 || !hasLoadedWarehouse(colony)
            || !AutopilotConfig.hutProcurement(colony) || GovernorSettings.mode(colony) != GovernorSettings.Mode.AUTO
            || !GovernorSettings.permits(colony, StrategicPolicy.Category.SPENDING)) { return BlockPos.ZERO; }
      var site = new Site(ColonyAutopilot.colonyKey(colony), building.getID(), building.getBuildingType().getBuildingBlock());
      var forecast = currentForecast(colony, site);
      if (forecast == null || forecast.pending || !forecast.missing.isEmpty() || forecast.crew == null
            || forecast.stockCheckedAt != level.getGameTime() || !level.isLoaded(forecast.crew)
            || !(colony.getServerBuildingManager().getBuilding(forecast.crew) instanceof BuildingBuilder builder)
            || !idleCrew(builder) || builder.getManualMode() || DashboardSiteSettings.protectedBuilding(colony, builder.getID())
            || builder.getAllAssignedCitizen().stream().anyMatch(person -> person.isPaused() || WorkforceDirector.protectedEmployment(colony, person))
            || colony.getWorkManager().getWorkOrdersOfType(WorkOrderBuilding.class).stream()
               .anyMatch(other -> builder.getID().equals(other.getClaimedBy()))
            || !WorkOrderBuilding.create(WorkOrderType.BUILD, building).canBuild(builder)) { return BlockPos.ZERO; }
      var stock = this.stocks.get(site.colony());
      if (stock == null || stock.tick() != level.getGameTime() || !stock.builders().containsKey(builder)
            || ConstructionStock.missing(forecast.needed, stock.warehouse(), Map.of()).isEmpty()
            || !ConstructionStock.missing(forecast.needed, stock.warehouse(), stock.builders().get(builder)).isEmpty()) {
         return BlockPos.ZERO;
      }
      return builder.getID();
   }

   List<ItemStack> bill(IColony colony, BlockPos pos) {
      ConstructionPreflight.Forecast forecast = this.currentForecast(colony, pos);
      return forecast == null ? List.of() : stacks(forecast.needed);
   }

   List<ItemStack> shortages(IColony colony, BlockPos pos) {
      ConstructionPreflight.Forecast forecast = this.currentForecast(colony, pos);
      return forecast == null ? List.of() : stacks(forecast.missing);
   }

   List<ItemStack> shortages(IColony colony, BlockPos pos, Block hut) {
      ConstructionPreflight.Forecast forecast = this.currentForecast(colony, new ConstructionPreflight.Site(ColonyAutopilot.colonyKey(colony), pos, hut));
      return forecast == null ? List.of() : stacks(forecast.missing);
   }

   boolean competesWithUniversity(IColony colony, BlockPos site, Block hut, BlockPos university) {
      ColonyId key = ColonyAutopilot.colonyKey(colony);
      ConstructionPreflight.Forecast preferred = this.currentForecast(colony, new ConstructionPreflight.Site(key, university, ModBlocks.blockHutUniversity));
      ConstructionPreflight.Forecast candidate = this.currentForecast(colony, new ConstructionPreflight.Site(key, site, hut));
      return preferred != null && candidate != null && overlaps(preferred.needed, candidate.needed);
   }

    static boolean overlaps(final Map<?, Integer> first, final Map<?, Integer> second)
    {
        return first.keySet().stream().anyMatch(second::containsKey);
    }

   private ConstructionPreflight.Forecast currentForecast(IColony colony, BlockPos pos) {
      IBuilding building = (IBuilding)colony.getServerBuildingManager().getBuilding(pos);
      ColonyId key = ColonyAutopilot.colonyKey(colony);
      return building != null
         ? this.currentForecast(colony, new ConstructionPreflight.Site(key, pos, building.getBuildingType().getBuildingBlock()))
         : this.forecasts
            .entrySet()
            .stream()
            .filter(entry -> entry.getKey().colony().equals(key) && entry.getKey().pos().equals(pos))
            .map(Entry::getKey)
            .map(site -> this.currentForecast(colony, site))
            .filter(Objects::nonNull)
            .max(Comparator.comparingLong(forecast -> forecast.stockCheckedAt))
            .orElse(null);
   }

   private ConstructionPreflight.Forecast currentForecast(IColony colony, ConstructionPreflight.Site site) {
      ConstructionPreflight.Forecast forecast = this.forecasts.get(site);
      return forecast != null
            && forecast.unavailable == null
            && colony.getWorld() instanceof ServerLevel level
            && current(colony, site.pos(), forecast, level.getGameTime())
         ? forecast
         : null;
   }

   List<ConstructionPreflight.Project> upcoming(IColony colony, int limit) {
      if (limit > 0 && colony.getWorld() instanceof ServerLevel level) {
         ColonyId var9 = ColonyAutopilot.colonyKey(colony);
         long now = level.getGameTime();
         Set active = colony.getWorkManager()
            .getWorkOrdersOfType(WorkOrderBuilding.class)
            .stream()
            .map(AbstractWorkOrder::getLocation)
            .collect(Collectors.toSet());
         ConstructionPreflight.PreparedProject essential = this.priorityPreparation(colony);
         return this.forecasts
            .entrySet()
            .stream()
            .filter(
               entry -> entry.getKey().colony().equals(var9)
                  && !active.contains(entry.getKey().pos())
                  && current(colony, entry.getKey().pos(), entry.getValue(), now)
                  && entry.getValue().stockCheckedAt >= 0L
                  && entry.getValue().unavailable == null
            )
            .sorted(
               Comparator.<Entry<ConstructionPreflight.Site, ConstructionPreflight.Forecast>, Boolean>comparing(
                     entry -> essential == null || !entry.getKey().pos().equals(essential.position())
                  )
                  .thenComparing(
                     Comparator.<Entry<ConstructionPreflight.Site, ConstructionPreflight.Forecast>>comparingLong(entry -> entry.getValue().stockCheckedAt)
                        .reversed()
                  )
                  .thenComparing(entry -> ((ConstructionPreflight.Site)entry.getKey()).pos())
            )
            .limit(limit)
            .map(
               entry -> {
                  ConstructionPreflight.Forecast forecast = entry.getValue();
                  return new ConstructionPreflight.Project(
                     entry.getKey().pos(), forecast.design.level(), forecast.design.hut(), stacks(forecast.needed), forecast.crew, forecast.crewStock
                  );
               }
            )
            .toList();
      } else {
         return List.of();
      }
   }

   ConstructionPreflight.RawMaterialProject rawMaterialProject(IColony colony) {
      ColonyId id = ColonyAutopilot.colonyKey(colony);

      for (Entry<ConstructionPreflight.Site, ConstructionPreflight.Forecast> row : this.forecasts
         .entrySet()
         .stream()
         .filter(entry -> entry.getKey().colony().equals(id))
         .sorted(
            Comparator.<Entry<ConstructionPreflight.Site, ConstructionPreflight.Forecast>>comparingLong(entry -> entry.getValue().evaluated)
               .reversed()
               .thenComparing(entry -> ((ConstructionPreflight.Site)entry.getKey()).pos())
         )
         .toList()) {
         ConstructionPreflight.RawMaterialProject project = this.rawMaterialProject(colony, row.getKey(), row.getValue());
         if (project != null) {
            return project;
         }
      }

      return null;
   }

   ConstructionPreflight.RawMaterialProject currentRawMaterialProject(IColony colony, ConstructionPreflight.RawMaterialProject expected) {
      if (expected == null) {
         return null;
      } else {
         ConstructionPreflight.Site site = new ConstructionPreflight.Site(ColonyAutopilot.colonyKey(colony), expected.position(), expected.hut());
         ConstructionPreflight.Forecast forecast = this.forecasts.get(site);
         if (forecast != null && forecast.design.level() == expected.level() && rawDesign(forecast.design).equals(expected.design())) {
            this.stocks.remove(site.colony());
            return this.rawMaterialProject(colony, site, forecast, expected.crew());
         } else {
            return null;
         }
      }
   }

   private ConstructionPreflight.RawMaterialProject rawMaterialProject(IColony colony, ConstructionPreflight.Site site, ConstructionPreflight.Forecast forecast) {
      return this.rawMaterialProject(colony, site, forecast, null);
   }

   private ConstructionPreflight.RawMaterialProject rawMaterialProject(
      IColony colony, ConstructionPreflight.Site site, ConstructionPreflight.Forecast forecast, BlockPos requiredCrew
   ) {
      ItemStorage soil = materialKey(new ItemStack(Items.DIRT));
      if (forecast.needed.getOrDefault(soil, 0) <= 0) {
         return null;
      }

      ConstructionPreflight.PreparedProject project = this.preparedProject(colony, site, forecast, requiredCrew == null ? forecast.crew : requiredCrew);
      return project != null && project.missing().getOrDefault(soil, 0) > 0
         ? new ConstructionPreflight.RawMaterialProject(
            project.position(), project.level(), project.hut(), project.design(), project.crew(), project.missing().get(soil)
         )
         : null;
   }

   // Placement only spends the hut item. Keep the admitted blueprint ahead
   // of speculative sites until an actual work order owns its remaining bill.
   ConstructionPreflight.PreparedProject priorityPreparation(IColony colony) {
      boolean educated = colony.getServerBuildingManager()
         .getBuildings()
         .values()
         .stream()
         .anyMatch(
            building -> building.getBuildingType().getBuildingBlock() == ModBlocks.blockHutUniversity
               && building.getBuildingLevel() > 0
               && !UpgradeDirector.tornDown(building)
         );

      ColonyId id = ColonyAutopilot.colonyKey(colony);
      ConstructionPreflight.PreparedProject first = this.forecasts
         .entrySet()
         .stream()
         .filter(row -> row.getKey().colony().equals(id) && row.getValue().design.level() == 1
            && (educated ? (row.getValue().design.hut() == ModBlocks.blockHutBlacksmith
                  || row.getValue().design.hut() == ModBlocks.blockHutMiner
                  || row.getValue().design.hut() == ModBlocks.blockHutHome
                  || row.getValue().design.hut() == ModBlocks.blockHutTavern
                  || row.getValue().design.hut() == ModBlocks.blockHutGuardTower)
               : row.getValue().design.hut() == ModBlocks.blockHutUniversity))
         .sorted(
            Comparator.<Entry<ConstructionPreflight.Site, ConstructionPreflight.Forecast>, Boolean>comparing(
                  row -> row.getValue().prePlacement)
               .thenComparingInt(row -> row.getValue().design.hut() == ModBlocks.blockHutGuardTower ? 2
                     : row.getValue().design.hut() == ModBlocks.blockHutHome || row.getValue().design.hut() == ModBlocks.blockHutTavern ? 1 : 0)
               .thenComparing(Comparator.<Entry<ConstructionPreflight.Site, ConstructionPreflight.Forecast>>comparingLong(
                  row -> row.getValue().evaluated).reversed())
               .thenComparing(row -> row.getKey().pos())
         )
         .map(row -> this.preparedProject(colony, row.getKey(), row.getValue(), null))
         .filter(Objects::nonNull)
         .findFirst()
         .orElse(null);
      return first;
   }

   ConstructionPreflight.PreparedProject currentPreparedProject(IColony colony, ConstructionPreflight.PreparedProject expected) {
      if (expected == null) {
         return null;
      } else {
         ConstructionPreflight.Site site = new ConstructionPreflight.Site(ColonyAutopilot.colonyKey(colony), expected.position(), expected.hut());
         ConstructionPreflight.Forecast forecast = this.forecasts.get(site);
         if (forecast != null && forecast.design.level() == expected.level() && rawDesign(forecast.design).equals(expected.design())) {
            this.stocks.remove(site.colony());
            return this.preparedProject(colony, site, forecast, expected.crew());
         } else {
            return null;
         }
      }
   }

   private ConstructionPreflight.PreparedProject preparedProject(
      IColony colony, ConstructionPreflight.Site site, ConstructionPreflight.Forecast forecast, BlockPos requiredCrew
   ) {
      if (colony.getWorld() instanceof ServerLevel level
         && AutopilotConfig.hutProcurement(colony)
         && AutopilotConfig.productionPlanning(colony)
         && AutopilotConfig.live(colony, AutopilotConfig.GROWTH_ENABLED)
         && AutopilotConfig.get(colony, AutopilotConfig.CONSTRUCTION_PREFLIGHT)
         && AdaptiveDevelopment.enabled(colony)
         && GovernorSettings.mode(colony) == GovernorSettings.Mode.AUTO
         && GovernorSettings.permits(colony, StrategicPolicy.Category.SPENDING)
         && hasLoadedWarehouse(colony)
         && !forecast.pending
         && forecast.unavailable == null
         && forecast.footprint != null
         && forecast.stockCheckedAt >= 0L
         && level.getGameTime() >= forecast.evaluated
         && current(colony, site.pos(), forecast, level.getGameTime())
         && level.isLoaded(site.pos())
         && colony.isCoordInColony(level, site.pos())
         && !DashboardSiteSettings.protectedBuilding(colony, site.pos())
         && !DashboardSiteSettings.rejectedPlot(colony, site.pos())
         && !ProtectedZones.footprintsFor(colony)
            .stream()
            .anyMatch(zone -> zone.intersects(forecast.footprint.minX(), forecast.footprint.minZ(), forecast.footprint.maxX(), forecast.footprint.maxZ()))
         && !colony.getWorkManager().getWorkOrdersOfType(WorkOrderBuilding.class).stream().anyMatch(orderx -> orderx.getLocation().equals(site.pos()))) {
         ConstructionPreflight.Design design = forecast.design;
         if (ColonyPlanning.unlocked(colony, design.hut(), design.level())
            && ColonyStylePolicy.availablePack(design.pack()) != null
            && (design.hut() != ModBlocks.blockHutHome && design.hut() != ModBlocks.blockHutTavern
               || GovernorSettings.permits(colony, StrategicPolicy.Category.HOUSING))) {
            IBuilding existing = (IBuilding)colony.getServerBuildingManager().getBuilding(site.pos());
            WorkOrderBuilding order;
            if (existing == null) {
               if (!forecast.prePlacement
                  || !AutopilotConfig.live(colony, AutopilotConfig.EXPANSION_ENABLED)
                  || !GovernorSettings.permits(colony, StrategicPolicy.Category.PLACEMENT)
                  || !GrowthProfiles.mayAutoTarget(colony, design.hut())
                  || !Objects.equals(colony.getStructurePack(), design.pack())) {
                  return null;
               }

               order = null;
            } else {
               if (!AutopilotConfig.live(colony, AutopilotConfig.AUTO_UPGRADE_ENABLED)
                  || !GovernorSettings.permits(colony, StrategicPolicy.Category.UPGRADES)
                  || !GrowthProfiles.mayUpgrade(colony, existing)) {
                  return null;
               }

               order = WorkOrderBuilding.create(existing.getBuildingLevel() == 0 ? WorkOrderType.BUILD : WorkOrderType.UPGRADE, existing);
               if (!design.equals(
                  new ConstructionPreflight.Design(
                     order.getStructurePack(),
                     order.getStructurePath(),
                     order.getRotationMirror(),
                     order.getTargetLevel(),
                     existing.getBuildingType().getBuildingBlock()
                  )
               )) {
                  return null;
               }
            }

            long now = level.getGameTime();
            ConstructionPreflight.Stock stock = this.stocks.get(site.colony());
            if (stock == null || stock.tick() != now) {
               stock = this.collectStock(colony, now);
               this.stocks.put(site.colony(), stock);
            }

            int missing = Integer.MAX_VALUE;
            BlockPos selected = null;
            Map<ItemStorage, Integer> selectedDebt = Map.of();

            for (Entry<BuildingBuilder, Map<ItemStorage, Integer>> crew : stock.builders()
               .entrySet()
               .stream()
               .sorted(Entry.comparingByKey(Comparator.comparing(AbstractSchematicProvider::getID)))
               .toList()) {
               if ((requiredCrew == null || requiredCrew.equals(crew.getKey().getID()))
                  && level.isLoaded(crew.getKey().getID())
                  && !DashboardSiteSettings.protectedBuilding(colony, crew.getKey().getID())
                  && !(crew.getKey().getID().distSqr(site.pos()) > 10000.0)
                  && (order == null || order.canBuild((IBuilding)crew.getKey()))) {
                  Map<ItemStorage, Integer> debt = ConstructionStock.missing(forecast.needed, stock.warehouse(), crew.getValue());
                  // The same crew must cover the entire bill. Another Builder's private
                  // dirt cannot close this crew's gap without a physical delivery.
                  int amount = ConstructionStock.total(debt);
                  // The smith needs ordinary dirt and gravel as well as the
                  // crafted variant. Prefer a bench which can fund both uses.
                  // Only direct stock still authorizes the actual work order.
                  int coarse = debt.getOrDefault(materialKey(new ItemStack(Items.COARSE_DIRT)), 0);
                  if (coarse > 0 && design.hut() == ModBlocks.blockHutBlacksmith) {
                     var soil = materialKey(new ItemStack(Items.DIRT));
                     var gravel = materialKey(new ItemStack(Items.GRAVEL));
                     int gap = ConstructionStock.coarseDirtInputGap(coarse, forecast.needed.getOrDefault(soil, 0),
                           forecast.needed.getOrDefault(gravel, 0),
                           (long)stock.warehouse().getOrDefault(soil, 0) + crew.getValue().getOrDefault(soil, 0),
                           (long)stock.warehouse().getOrDefault(gravel, 0) + crew.getValue().getOrDefault(gravel, 0));
                     amount = (int)Math.min(Integer.MAX_VALUE - 1L, (long)amount + gap);
                  }
                  if (amount < missing) {
                     missing = amount;
                     selected = crew.getKey().getID();
                     selectedDebt = debt;
                  }
               }
            }

            return missing == Integer.MAX_VALUE
               ? null
               : new ConstructionPreflight.PreparedProject(site.pos(), design.level(), design.hut(), rawDesign(design), selected, Map.copyOf(selectedDebt));
         } else {
            return null;
         }
      } else {
         return null;
      }
   }

   private static String rawDesign(ConstructionPreflight.Design design) {
      return design.pack() + "\n" + design.path() + "\n" + design.orientation();
   }

   boolean rawMaterialSourceAllowed(IColony colony, BlockPos at) {
      ColonyId id = ColonyAutopilot.colonyKey(colony);

      for (Entry<ConstructionPreflight.Site, ConstructionPreflight.Forecast> row : this.forecasts.entrySet()) {
         if (row.getKey().colony().equals(id)) {
            ConstructionPreflight.Forecast forecast = row.getValue();
            if (forecast.pending && forecast.footprint == null) {
               return false;
            }

            SiteSelector.Footprint box = forecast.footprint;
            if (box != null && box.intersects(at.getX() - 1, at.getZ() - 1, at.getX() + 1, at.getZ() + 1)) {
               return false;
            }
         }
      }

      SpatialCommitments saved = colony.getWorld() instanceof ServerLevel level ? SpatialCommitments.find(level) : null;
      return saved != null
            && saved.protections(colony)
               .stream()
               .anyMatch(
                  plan -> plan.envelope().intersects(at.getX() - 1, at.getZ() - 1, at.getX() + 1, at.getZ() + 1)
                     || plan.route().stream().anyMatch(step -> Math.abs(step.getX() - at.getX()) <= 1 && Math.abs(step.getZ() - at.getZ()) <= 1)
               )
         ? false
         : colony.getServerBuildingManager()
            .getBuildingExtensions(extension -> true)
            .stream()
            .noneMatch(
               extension -> {
                  BlockPos pos = extension.getPosition();
                  SiteSelector.Footprint boxx = extension instanceof FarmField field
                     ? new SiteSelector.Footprint(
                        pos.getX() - field.getRadius(Direction.WEST),
                        pos.getZ() - field.getRadius(Direction.NORTH),
                        pos.getX() + field.getRadius(Direction.EAST),
                        pos.getZ() + field.getRadius(Direction.SOUTH)
                     )
                     : SiteSelector.extensionFootprint(extension);
                  return boxx.intersects(at.getX() - 1, at.getZ() - 1, at.getX() + 1, at.getZ() + 1);
               }
            );
   }

   ConstructionPreflight.Project foundingMaterialProject(IColony colony) {
      if (colony.getWorld() instanceof ServerLevel level
         && AutopilotConfig.hutProcurement(colony)
         && AutopilotConfig.live(colony, AutopilotConfig.GROWTH_ENABLED)
         && AutopilotConfig.get(colony, AutopilotConfig.CONSTRUCTION_PREFLIGHT)
         && AdaptiveDevelopment.enabled(colony)
         && HutRecipeProcurement.withoutWarehouse(colony)
         && GovernorSettings.mode(colony) == GovernorSettings.Mode.AUTO
         && GovernorSettings.permits(colony, StrategicPolicy.Category.SPENDING)) {
         ColonyId key = ColonyAutopilot.colonyKey(colony);
         long now = level.getGameTime();
         Set<BlockPos> active = colony.getWorkManager()
            .getWorkOrdersOfType(WorkOrderBuilding.class)
            .stream()
            .<BlockPos>map(AbstractWorkOrder::getLocation)
            .collect(Collectors.toSet());

         for (Entry<ConstructionPreflight.Site, ConstructionPreflight.Forecast> entry : this.forecasts
            .entrySet()
            .stream()
            .filter(row -> row.getKey().colony().equals(key))
            .sorted(
               Comparator.<Entry<ConstructionPreflight.Site, ConstructionPreflight.Forecast>>comparingLong(row -> row.getValue().evaluated)
                  .reversed()
                  .thenComparing(row -> ((ConstructionPreflight.Site)row.getKey()).pos())
            )
            .toList()) {
            ConstructionPreflight.Site site = entry.getKey();
            ConstructionPreflight.Forecast forecast = entry.getValue();
            ConstructionPreflight.Design design = forecast.design;
            boolean home = foundingResidence(colony, design.hut(), design.level());
            if (forecast.specialistHeld
               && !forecast.pending
               && (!home || GovernorSettings.permits(colony, StrategicPolicy.Category.HOUSING))
               && forecast.unavailable == null
               && !forecast.needed.isEmpty()
               && now >= forecast.evaluated
               && FoundingArchitectCraft.preparationProject(colony, design.hut(), design.level(), site.pos(), stacks(forecast.needed))
               && current(colony, site.pos(), forecast, now)
               && !active.contains(site.pos())
               && level.isLoaded(site.pos())
               && colony.isCoordInColony(level, site.pos())
               && !DashboardSiteSettings.protectedBuilding(colony, site.pos())
               && !DashboardSiteSettings.rejectedPlot(colony, site.pos())
               && !ProtectedZones.footprintsFor(colony)
                  .stream()
                  .anyMatch(zone -> zone.intersects(site.pos().getX(), site.pos().getZ(), site.pos().getX(), site.pos().getZ()))
               && ColonyPlanning.unlocked(colony, design.hut(), design.level())
               && ColonyStylePolicy.availablePack(design.pack()) != null) {
               IBuilding existing = (IBuilding)colony.getServerBuildingManager().getBuilding(site.pos());
               WorkOrderBuilding order;
               if (existing == null) {
                  if (!forecast.prePlacement
                     || !AutopilotConfig.live(colony, AutopilotConfig.EXPANSION_ENABLED)
                     || !GovernorSettings.permits(colony, StrategicPolicy.Category.PLACEMENT)
                     || !GrowthProfiles.mayAutoTarget(colony, design.hut())
                     || !Objects.equals(colony.getStructurePack(), design.pack())) {
                     continue;
                  }

                  order = null;
               } else {
                  if (!AutopilotConfig.live(colony, AutopilotConfig.AUTO_UPGRADE_ENABLED)
                     || !GovernorSettings.permits(colony, StrategicPolicy.Category.UPGRADES)
                     || !GrowthProfiles.mayUpgrade(colony, existing)
                     || !Objects.equals(existing.getStructurePack(), design.pack())) {
                     continue;
                  }

                  order = WorkOrderBuilding.create(existing.getBuildingLevel() == 0 ? WorkOrderType.BUILD : WorkOrderType.UPGRADE, existing);
                  if (!design.equals(
                     new ConstructionPreflight.Design(
                        order.getStructurePack(),
                        order.getStructurePath(),
                        order.getRotationMirror(),
                        order.getTargetLevel(),
                        existing.getBuildingType().getBuildingBlock()
                     )
                  )) {
                     continue;
                  }
               }

               BuildingBuilder crew = colony.getServerBuildingManager()
                  .getBuildings()
                  .values()
                  .stream()
                  .filter(BuildingBuilder.class::isInstance)
                  .map(BuildingBuilder.class::cast)
                  .filter(
                     candidate -> idleCrew(candidate)
                        && level.isLoaded(candidate.getID())
                        && !DashboardSiteSettings.protectedBuilding(colony, candidate.getID())
                        && candidate.getPosition().distSqr(site.pos()) <= 10000.0
                        && (order == null || order.canBuild(candidate))
                  )
                  .min(Comparator.comparing(AbstractSchematicProvider::getID))
                  .orElse(null);
               if (crew != null) {
                  return new ConstructionPreflight.Project(site.pos(), design.level(), design.hut(), stacks(forecast.needed), crew.getID(), Map.of());
               }
            }
         }

         return null;
      } else {
         return null;
      }
   }

   boolean currentFoundingMaterialProject(IColony colony, ConstructionPreflight.Project project) {
      if (project == null) {
         return false;
      }

      ConstructionPreflight.Project current = this.foundingMaterialProject(colony);
      if (current != null
         && current.position().equals(project.position())
         && current.level() == project.level()
         && current.hut() == project.hut()
         && Objects.equals(current.crew(), project.crew())
         && current.needed().size() == project.needed().size()) {
         for (int index = 0; index < current.needed().size(); index++) {
            if (!ItemStack.matches(current.needed().get(index), project.needed().get(index))) {
               return false;
            }
         }

         return true;
      } else {
         return false;
      }
   }

   String unavailableStatus(IColony colony, IBuilding building) {
      return this.unavailableStatus(colony, building.getID(), building.getBuildingLevel() + 1, building.getBuildingType().getBuildingBlock());
   }

   String unavailableStatus(IColony colony, BlockPos pos, int level, Block hut) {
      ConstructionPreflight.Forecast forecast = this.forecasts.get(new ConstructionPreflight.Site(ColonyAutopilot.colonyKey(colony), pos, hut));
      if (forecast != null && forecast.design.level() == level) {
         return forecast.unavailable == null ? null : "level " + forecast.design.level() + " material estimate unavailable (" + forecast.unavailable + ")";
      } else {
         return null;
      }
   }

   int retainedAmount(IColony colony, Item item) {
      if (colony.getWorld() instanceof ServerLevel level) {
         ColonyId var12 = ColonyAutopilot.colonyKey(colony);
         long now = level.getGameTime();
         int retained = 0;

         for (Entry<ConstructionPreflight.Site, ConstructionPreflight.Forecast> entry : this.forecasts.entrySet()) {
            ConstructionPreflight.Forecast forecast = entry.getValue();
            int amount = forecast.retained.getOrDefault(item, 0);
            if (amount > retained && entry.getKey().colony().equals(var12) && current(colony, entry.getKey().pos(), forecast, now)) {
               retained = amount;
            }
         }

         return retained;
      } else {
         return 0;
      }
   }

   void tick() {
      this.stocks.clear();
      if (!this.pending.isEmpty()) {
         Iterator<Entry<ConstructionPreflight.Site, ConstructionPreflight.Scan>> iterator = this.pending.entrySet().iterator();
         int remaining = 768;

         while (iterator.hasNext() && remaining > 0) {
            Entry<ConstructionPreflight.Site, ConstructionPreflight.Scan> entry = iterator.next();
            ConstructionPreflight.Scan scan = entry.getValue();
            ConstructionPreflight.Forecast forecast = this.forecasts.get(entry.getKey());

            try {
               if (scan.placer == null) {
                  initialize(entry.getKey().pos(), forecast, scan);
               }

               if (forecast.pending && scan.placer != null && TickBudget.has()) {
                  int before = scan.index;
                  inspect(forecast, scan, remaining);
                  int used = scan.index - before;
                  TickBudget.spend(used);
                  remaining -= used;
               }
            } catch (RuntimeException e) {
               unavailable(forecast, "could not read the blueprint requirements");
               ColonyAutopilot.LOGGER.debug("Construction forecast failed for {} in {}", new Object[]{forecast.design.path(), forecast.design.pack(), e});
            }

            if (!forecast.pending) {
               scan.loading.cancel(false);
               iterator.remove();
            }
         }
      }
   }

   void clear() {
      this.pending.values().forEach(scan -> scan.loading.cancel(false));
      this.pending.clear();
      this.forecasts.clear();
      this.stocks.clear();
   }

   private void cancel(ConstructionPreflight.Site site) {
      ConstructionPreflight.Scan scan = this.pending.remove(site);
      if (scan != null) {
         scan.loading.cancel(false);
      }
   }

   private static boolean current(IColony colony, BlockPos pos, ConstructionPreflight.Forecast forecast, long now) {
      if (now - forecast.evaluated >= 2400L) {
         return false;
      }

      IBuilding building = (IBuilding)colony.getServerBuildingManager().getBuilding(pos);
      return building == null
         ? forecast.prePlacement
         : building.getBuildingLevel() + 1 == forecast.design.level()
            && building.getBuildingType().getBuildingBlock() == forecast.design.hut()
            && !UpgradeDirector.tornDown(building);
   }

    private static boolean hasLoadedWarehouse(final IColony colony)
    {
        final List<BuildingWareHouse> warehouses = colony.getServerBuildingManager().getBuildings().values().stream()
          .filter(BuildingWareHouse.class::isInstance).map(BuildingWareHouse.class::cast)
          .filter(warehouse -> warehouse.getBuildingLevel() > 0 && !UpgradeDirector.tornDown(warehouse)).toList();
        return !warehouses.isEmpty() && warehouses.stream().allMatch(warehouse -> warehouse.getTileEntity() != null
                 && warehouse.getItemHandlerCap() != null);
    }

    private static boolean idleCrew(final BuildingBuilder crew)
    {
        return crew.getBuildingLevel() > 0 && !crew.hasWorkOrder() && !crew.getAllAssignedCitizen().isEmpty() && !UpgradeDirector.tornDown(crew);
    }

   private static void initialize(BlockPos site, ConstructionPreflight.Forecast forecast, ConstructionPreflight.Scan scan) {
      if (!scan.loading.isDone()) {
         if (scan.level.getGameTime() - forecast.started >= 400L) {
            unavailable(forecast, "loading the blueprint timed out");
         }
      } else {
         Blueprint blueprint = scan.loading.join();
         if (blueprint == null) {
            unavailable(forecast, "the blueprint is unavailable");
         } else {
            long volume = (long)blueprint.getSizeX() * blueprint.getSizeY() * blueprint.getSizeZ();
            if (volume <= 0L || volume > 65536L) {
               unavailable(forecast, "the blueprint exceeds the forecast size limit");
            } else if (blueprint.getMissingMods() != null && blueprint.getMissingMods().length > 0) {
               unavailable(forecast, "the blueprint references missing mods");
            } else {
               RotationMirror rotation = forecast.design.orientation();
               blueprint.setRotationMirror(rotation, scan.level);
               scan.placer = new StructurePlacer(new LoadOnlyStructureHandler(scan.level, site, blueprint, rotation));
               BlockPos corner = scan.placer.getHandler().getProgressPosInWorld(BlockPos.ZERO);
               forecast.footprint = new SiteSelector.Footprint(
                  corner.getX(), corner.getZ(), corner.getX() + blueprint.getSizeX() - 1, corner.getZ() + blueprint.getSizeZ() - 1
               );
               scan.volume = (int)volume;
            }
         }
      }
   }

   private static void inspect(ConstructionPreflight.Forecast forecast, ConstructionPreflight.Scan scan, int budget) {
      IStructureHandler handler = scan.placer.getHandler();
      Blueprint blueprint = handler.getBluePrint();
      int width = blueprint.getSizeX();
      int depth = blueprint.getSizeZ();

      for (int limit = Math.min(scan.index + budget, scan.volume); scan.index < limit; scan.index++) {
         BlockPos relative = new BlockPos(scan.index % width, scan.index / (width * depth), scan.index / width % depth);
         BlockState state = blueprint.getBlockState(relative);
         if (!state.isAir() || blueprint.getCachedEntitiesAsMap().containsKey(relative)) {
            BlockPos actual = handler.getProgressPosInWorld(relative);
            if (!scan.level.isLoaded(actual)) {
               unavailable(forecast, "the work site has unloaded chunks");
               return;
            }

            BlockState existing = scan.level.getBlockState(actual);
            if (!(existing.getBlock() instanceof IBuilderUndestroyable)
               && !existing.is(Blocks.BEDROCK)
               && !ConstructionStock.hutAnchor(
                  actual.equals(handler.getCenterPos()),
                  state.getBlock() instanceof AbstractBlockHut,
                  existing.getBlock() instanceof AbstractBlockHut,
                  forecast.prePlacement
               )
               && !state.is((Block)com.ldtteam.structurize.blocks.ModBlocks.blockSolidSubstitution.get())) {
               for (ItemStack item : scan.placer
                  .getResourceRequirements(scan.level, actual, relative, state, blueprint.getTileEntityData(actual, relative))
                  .getRequiredItems()) {
                  add(scan.needed, item, item.getCount());
               }
            }
         }
      }

      if (scan.index == scan.volume) {
         forecast.pending = false;
         forecast.needed = Collections.unmodifiableMap(new LinkedHashMap<>(scan.needed));
         Map<Item, Integer> totals = new HashMap<>();
         forecast.needed.forEach((itemx, amount) -> totals.merge(itemx.getItem(), amount, Integer::sum));
         forecast.retained = Map.copyOf(totals);
      }
   }

    private static void unavailable(final Forecast forecast, final String reason)
    {
        forecast.pending = false;
        forecast.unavailable = reason;
        forecast.needed = Map.of();
        forecast.missing = Map.of();
        forecast.retained = Map.of();
    }

   private ConstructionPreflight.Stock collectStock(IColony colony, long now) {
      Map<ItemStorage, Integer> warehouse = new HashMap<>();
      ProvidenceSweep.warehouseStacks(colony).forEach(stack -> add(warehouse, stack, stack.getCount()));
      SharedSchematicBuilders.StockReservations sharedStock = SharedSchematicBuilders.fundedStock(colony);
      Map<BuildingBuilder, Map<ItemStorage, Integer>> builders = new LinkedHashMap<>();

      for (IBuilding building : colony.getServerBuildingManager().getBuildings().values()) {
         if (building instanceof BuildingBuilder builder && builder.getBuildingLevel() > 0 && !UpgradeDirector.tornDown(builder)) {
            Map<ItemStorage, Integer> carried = new HashMap<>();
            MaterialTrickle.onHand(builder).values().forEach(items -> items.forEach(stack -> add(carried, stack, stack.getCount())));
            if (builder.hasWorkOrder()) {
               sharedStock.forLead().getOrDefault(builder, List.of()).forEach(stack -> add(carried, stack, stack.getCount()));
               Map<ItemStorage, Integer> needed = new HashMap<>();
               builder.getNeededResources().values().forEach(resource -> add(needed, resource.getItemStack(), resource.getAmount()));
               ConstructionStock.reserve(warehouse, ConstructionStock.missing(needed, Map.of(), carried));
            } else if (idleCrew(builder)) {
               ItemStack pledged = sharedStock.fromHelper().get(builder);
               if (pledged != null) {
                  ConstructionStock.reserve(carried, Map.of(materialKey(pledged), pledged.getCount()));
               }

               builders.put(builder, carried);
            }
         }
      }

      this.adjustWarehouse.accept(colony, warehouse);
      return new ConstructionPreflight.Stock(now, warehouse, builders);
   }

    private static void add(final Map<ItemStorage, Integer> counts, final ItemStack stack, final int amount)
    {
        if (!stack.isEmpty() && amount > 0)
        {
            counts.merge(materialKey(stack), amount, Integer::sum);
        }
    }

    private static ItemStorage materialKey(final ItemStack stack)
    {
        return new ItemStorage(stack.copyWithCount(1), false, false);
    }

   private static String shortageMessage(int level, Map<ItemStorage, Integer> missing) {
      List<Entry<ItemStorage, Integer>> list = new ArrayList<>(missing.entrySet());
      list.sort(Entry.<ItemStorage, Integer>comparingByValue().reversed().thenComparing(entry -> entry.getKey().getItemStack().getHoverName().getString()));
      String summary = list.stream()
         .limit(3L)
         .map(entry -> entry.getValue() + " × " + entry.getKey().getItemStack().getHoverName().getString())
         .collect(Collectors.joining(", "));
      return "level " + level + " blueprint needs " + summary + (list.size() > 3 ? " and " + (list.size() - 3) + " other items" : "");
   }

    private static List<ItemStack> stacks(final Map<ItemStorage, Integer> amounts)
    {
        return amounts.entrySet().stream().sorted(Map.Entry.<ItemStorage, Integer>comparingByValue().reversed()
              .thenComparing(entry -> entry.getKey().getItemStack().getHoverName().getString()))
          .map(entry -> entry.getKey().getItemStack().copyWithCount(entry.getValue())).toList();
    }

   private record Design(String pack, String path, RotationMirror orientation, int level, Block hut) {
      private Design {
         if (path != null) {
            path = path.replace('\\', '/');
            if (path.startsWith("/")) {
               path = path.substring(1);
            }
         }

         if (orientation == null) {
            orientation = RotationMirror.NONE;
         }
      }
   }

   private static final class Forecast {
      final ConstructionPreflight.Design design;
      final long started;
      Map<ItemStorage, Integer> needed = Map.of();
      Map<ItemStorage, Integer> missing = Map.of();
      BlockPos crew;
      Map<ItemStorage, Integer> crewStock = Map.of();
      Map<Item, Integer> retained = Map.of();
      boolean specialistHeld;
      boolean prePlacement;
      boolean pending = true;
      long evaluated;
      long stockCheckedAt = -1L;
      String unavailable;
      SiteSelector.Footprint footprint;

      Forecast(ConstructionPreflight.Design design, long started) {
         this.design = design;
         this.started = started;
         this.evaluated = started;
      }
   }

   record MaterialCheck(Map<ItemStorage, Integer> needed, Map<ItemStorage, Integer> missing) {
   }

   record PreparedProject(BlockPos position, int level, Block hut, String design, BlockPos crew, Map<ItemStorage, Integer> missing) {
   }

   record Project(BlockPos position, int level, Block hut, List<ItemStack> needed, BlockPos crew, Map<ItemStorage, Integer> crewStock) {
   }

   record RawMaterialProject(BlockPos position, int level, Block hut, String design, BlockPos crew, int missing) {
   }

   private static final class Scan {
      final ServerLevel level;
      final CompletableFuture<Blueprint> loading;
      final Map<ItemStorage, Integer> needed = new LinkedHashMap<>();
      StructurePlacer placer;
      int volume;
      int index;

      Scan(ServerLevel level, ConstructionPreflight.Design design) {
         this.level = level;
         this.loading = StructurePacks.getBlueprintFuture(design.pack(), design.path(), FMLEnvironment.production, level.registryAccess());
      }
   }

   record Site(ColonyId colony, BlockPos pos, Block hut) {
      Site {
         pos = pos.immutable();
      }
   }

   private record Stock(long tick, Map<ItemStorage, Integer> warehouse, Map<BuildingBuilder, Map<ItemStorage, Integer>> builders) {
   }
}
