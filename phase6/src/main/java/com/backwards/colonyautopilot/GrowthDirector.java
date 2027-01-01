// Colony Autopilot - created by Backwards - https://www.curseforge.com/members/backwards/projects - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import com.backwards.colonyautopilot.api.AddonApi;
import com.backwards.colonyautopilot.api.MilitaryApi;
import com.ldtteam.structurize.api.RotationMirror;
import com.ldtteam.structurize.blueprints.v1.Blueprint;
import com.ldtteam.structurize.blueprints.v1.BlueprintTagUtils;
import com.ldtteam.structurize.storage.ServerFutureProcessor;
import com.ldtteam.structurize.storage.StructurePackMeta;
import com.ldtteam.structurize.storage.StructurePacks;
import com.ldtteam.structurize.storage.ServerFutureProcessor.BlueprintProcessingData;
import com.minecolonies.api.IMinecoloniesAPI;
import com.minecolonies.api.blocks.AbstractBlockHut;
import com.minecolonies.api.blocks.AbstractColonyBlock;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.buildingextensions.IBuildingExtension;
import com.minecolonies.api.colony.buildingextensions.plantation.IPlantationModule;
import com.minecolonies.api.colony.buildingextensions.registry.BuildingExtensionRegistries;
import com.minecolonies.api.colony.buildings.HiringMode;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.buildings.workerbuildings.ITownHall;
import com.minecolonies.api.colony.jobs.ModJobs;
import com.minecolonies.api.colony.jobs.registry.JobEntry;
import com.minecolonies.api.colony.managers.interfaces.ICitizenManager;
import com.minecolonies.api.colony.workorders.WorkOrderType;
import com.minecolonies.api.compatibility.newstruct.BlueprintMapping;
import com.minecolonies.api.eventbus.events.colony.ColonyDeletedModEvent;
import com.minecolonies.api.eventbus.events.colony.buildings.BuildingConstructionModEvent;
import com.minecolonies.api.eventbus.events.colony.buildings.BuildingRemovedModEvent;
import com.minecolonies.api.eventbus.events.colony.citizens.CitizenDiedModEvent;
import com.minecolonies.api.items.component.ColonyId;
import com.minecolonies.api.util.WorldUtil;
import com.minecolonies.core.blocks.BlockDecorationController;
import com.minecolonies.core.colony.buildingextensions.FarmField;
import com.minecolonies.core.colony.buildings.AbstractBuildingGuards;
import com.minecolonies.core.colony.buildings.modules.BuildingStatisticsModule;
import com.minecolonies.core.colony.buildings.modules.EnchanterStationsModule;
import com.minecolonies.core.colony.buildings.modules.GuardBuildingModule;
import com.minecolonies.core.colony.buildings.modules.MinimumStockModule;
import com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule;
import com.minecolonies.core.colony.buildings.modules.settings.BoolSetting;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingAlchemist;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingBuilder;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingComposter;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingConcreteMixer;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingFarmer;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingNetherWorker;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingPlantation;
import com.minecolonies.core.colony.workorders.WorkOrderBuilding;
import com.minecolonies.core.colony.workorders.WorkOrderDecoration;
import com.minecolonies.core.colony.workorders.WorkOrderPlantationField;
import com.minecolonies.core.tileentities.TileEntityColonyBuilding;
import com.minecolonies.core.util.BuildingUtils;
import java.lang.ref.WeakReference;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.Map.Entry;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.ToIntFunction;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.BlockPos.MutableBlockPos;
import net.minecraft.core.Direction.Axis;
import net.minecraft.core.Direction.Plane;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.tags.TagKey;
import net.minecraft.util.Tuple;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.level.material.Fluid;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent.Post;
import com.minecolonies.api.items.ModItems;
import com.minecolonies.api.util.InventoryUtils;
import com.minecolonies.api.util.constant.StatisticsConstants;
import com.mojang.authlib.GameProfile;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

public class GrowthDirector {
   private static final int EVALUATION_PERIOD_TICKS = 200;
   private static GrowthDirector instance;
   private List<GrowthDirector.ResolvedStep> plan = List.of();
   private List<GrowthDirector.ResolvedStep> gravesPlan = List.of();
   private int tickCounter = 27;
   private final ColonyRota rota = new ColonyRota();
   private final Map<ColonyId, Long> lastPlacement = new HashMap<>();
   private final Map<ColonyId, Long> pendingSince = new HashMap<>();
   private final Map<ColonyId, Map<BlockPos, SiteSelector.Footprint>> reservedPlots = new HashMap<>();
   private final Map<ColonyId, Set<BlockPos>> guardTowersSeen = new HashMap<>();
   private final Map<ColonyId, Set<BlockPos>> graveyardShellWarned = new HashMap<>();
   private final Map<ColonyId, Long> lastGuardBalance = new HashMap<>();
   private final Map<ColonyId, Long> barracksForDruidsAt = new HashMap<>();
   private static final long BARRACKS_FOR_DRUIDS_COOLDOWN = 48000L;
   private static final Map<ColonyId, Long> anticipationConversion = new HashMap<>();
   private final Map<ColonyId, Long> blockedUntil = new HashMap<>();
   private final Map<ColonyId, String> lastGateLogged = new HashMap<>();
   private final Map<ColonyId, String> housingHoldLogged = new HashMap<>();
   private final Map<ColonyId, Set<Block>> unavailableHuts = new HashMap<>();
   private final Map<ColonyId, GrowthDirector.DefaultStyle> observedDefaultStyles = new HashMap<>();
   private final Map<ColonyId, Map<Block, Long>> plotBlockedUntil = new HashMap<>();
   private final Map<ColonyId, Map<Block, GrowthDirector.MaterialPlacement>> materialPlacements = new HashMap<>();
   private static final ThreadLocal<GrowthDirector.KitGoal> CURRENT_KIT_GOAL = new ThreadLocal<>();
   private final Map<ColonyId, Set<Block>> researchLockLogged = new HashMap<>();
   private final Set<IBuilding> pendingRoadReconnects = new HashSet<>();
   private final Set<IBuilding> apronOwed = new HashSet<>();
   private final Map<ColonyId, Map<BlockPos, List<BlockPos>>> roadLedger = new HashMap<>();
   private final Set<ColonyId> roadsLoaded = new HashSet<>();
   private final Set<ColonyId> bootSwept = new HashSet<>();
   private static final int BOOT_SWEEP_AFTER_EVALUATIONS = 4;
   private static final int BOOT_SWEEP_PASSES = 4;
   private final Map<ColonyId, Integer> bootDelay = new HashMap<>();
   private final Map<ColonyId, Integer> bootPass = new HashMap<>();
   private final Set<ColonyId> bootChanged = new HashSet<>();
   private final Map<ColonyId, BlockPos> townHallAproned = new HashMap<>();
   private final Map<GlobalPos, Long> offsetLearning = new HashMap<>();
   private final Map<GlobalPos, Integer> offsetMisses = new HashMap<>();
   private final Map<ColonyId, Long> pondTended = new HashMap<>();
   private final Map<ColonyId, Long> ravineChecked = new HashMap<>();
   private final Map<ColonyId, Set<BlockPos>> roadsAwaitingGrade = new HashMap<>();
   private final Map<ColonyId, VillageGrounds.Sweep> groundsSweeps = new HashMap<>();
   private final Map<ColonyId, GrowthDirector.RavineSurvey> ravineSurveys = new HashMap<>();
   private final JobWatch jobWatch = new JobWatch();
   private final Map<ColonyId, List<BlockPos>> lavaDeathSpots = new HashMap<>();
   private final Map<ColonyId, List<BlockPos>> drownDeathSpots = new HashMap<>();
   private final Map<ColonyId, List<BlockPos>> fallDeathSpots = new HashMap<>();
   private final Map<ColonyId, Map<Block, Integer>> plotFailStrikes = new HashMap<>();
   private final Map<ColonyId, Map<Block, Integer>> fullParks = new HashMap<>();
   private final Map<ColonyId, GrowthDirector.Rescue> builderRescue = new HashMap<>();
   private final Map<ColonyId, GrowthDirector.StagedFrontier> rescueFrontier = new HashMap<>();
   private static final int COLD_PAD_TRIES = 10;
   private final Map<ColonyId, Map<Block, Integer>> coldPadTries = new HashMap<>();
   private final Map<String, String> designPaths = new HashMap<>();
   private final Map<ColonyId, Boolean> universityWidened = new HashMap<>();
   private final Map<ColonyId, Map<Block, SiteSelector.Footprint>> lastTerraform = new HashMap<>();
   private final Map<ColonyId, Map<BlockPos, Long>> stairRefused = new HashMap<>();
   private final Map<ColonyId, Map<BlockPos, Long>> stairLonger = new HashMap<>();
   private final Map<ColonyId, Map<BlockPos, Long>> walkRefused = new HashMap<>();
   private int lastCarveSpent;
   private static final int HEAVY_CARVE_EXPANSIONS = 10000;
   private final Map<ColonyId, Long> rescueRefusedAt = new HashMap<>();
   private final List<IBuilding> reconnectLater = new ArrayList<>();
   private final Map<ColonyId, Map<List<BlockPos>, Long>> requeuedAt = new HashMap<>();
   private final Map<ColonyId, Map<BlockPos, GrowthDirector.DeadRoad>> deadRoads = new HashMap<>();
   private final Set<ColonyId> liftedRoads = new HashSet<>();
   private final Map<ColonyId, Long> relaidAt = new HashMap<>();
   private final Map<ColonyId, Map<BlockPos, String>> lastBreak = new HashMap<>();
   private final Map<ColonyId, Map<Block, SiteSelector.Result>> terraformAnchors = new HashMap<>();
   private static final int MAX_BUILDER_HUTS = 4;
   private static final int MAX_RESCUE_BUILDER_HUTS = 12;
   private static final int BUILDINGS_PER_CREW = 15;
   private static final int DOORSTEP_DEPTH = 3;
   private Terraformer terraformer;
   private UpgradeDirector upgrades;
   private PublicWorks publicWorks;
   private ColonyPlanning planning;
   private HousingDirector housing;
   private static final ResourceLocation HUSCARL_JOB = ResourceLocation.fromNamespaceAndPath("minecolonies", "huscarl");
   private static final ResourceLocation MARKSMAN_JOB = ResourceLocation.fromNamespaceAndPath("minecolonies", "marksman");
   static final ResourceLocation HUSCARL_RESEARCH = ResourceLocation.fromNamespaceAndPath("minecolonies", "effects/huscarl");
   static final ResourceLocation MARKSMAN_RESEARCH = ResourceLocation.fromNamespaceAndPath("minecolonies", "effects/marksman");
   private static final int KNIGHTS_PER_HUSCARL = 2;
   private static final ResourceLocation GUNNER_JOB = ResourceLocation.fromNamespaceAndPath("minecolonies_compatibility", "gunner");
   private static final int RAVINE_HOLE_DEPTH = 5;
   private static final int RAVINE_CLUSTER_MIN = 30;
   private static final int RAVINE_GRADE_RANGE = 40;
   private static final int RAVINE_SURVEY_MARGIN = 8;
   private static final int RAVINE_MAX_WIDTH = 16;
   private static final int RAVINE_BANK_SLACK = 2;
   private static final int RAVINE_GASH_SHARE_PERCENT = 75;
   private static final int RAVINE_COLUMNS_PER_TICK = 128;
   private static final int DOORSTEP_EXIT = 4;
   private static final int SHORT_ROAD_SKIP = 7;
   private static final int DEAD_ROAD_CELLS = 3;

    public GrowthDirector()
    {
        instance = this;
    }

    static String reservedPadOverlapping(final IColony colony, final SiteSelector.Footprint box)
    {
        if (instance == null)
        {
            return null;
        }
        final Map<Block, SiteSelector.Footprint> pads = instance.lastTerraform.get(ColonyAutopilot.colonyKey(colony));
        if (pads != null)
        {
            for (final SiteSelector.Footprint pad : pads.values())
            {
                if (box.intersects(pad.minX(), pad.minZ(), pad.maxX(), pad.maxZ()))
                {
                    return "ground the village is levelling for a building";
                }
            }
        }
        return null;
    }

   List<SiteSelector.Footprint> reservedPads(IColony colony) {
      return List.copyOf(this.lastTerraform.getOrDefault(ColonyAutopilot.colonyKey(colony), Map.of()).values());
   }

   void queueOutfit(IBuilding building) {
      this.pendingRoadReconnects.add(building);
   }

   List<GrowthDirector.ResolvedStep> planFor(IColony colony) {
      return this.growthProfileView(colony).steps();
   }

   GrowthProfiles.View growthProfileView(IColony colony) {
      List<GrowthDirector.ResolvedStep> legacy = AutopilotConfig.live(AutopilotConfig.NO_GRAVES) && !AutopilotConfig.live(colony, AutopilotConfig.NO_GRAVES)
         ? this.gravesPlan
         : this.plan;
      return GrowthProfiles.view(colony, legacy);
   }

   void growthProfilesReloaded() {
      this.materialPlacements.values().forEach(holds -> holds.entrySet().removeIf(row -> row.getValue().kitGoal() != null));
      this.planning.clear();
      this.designPaths.clear();
      this.unavailableHuts.clear();
   }

   void growthProfileChanged(IColony colony) {
      ColonyId key = ColonyAutopilot.colonyKey(colony);
      this.planning.invalidate(key);
      ColonyDashboard.invalidate(colony);
      this.unavailableHuts.remove(key);
      this.plotBlockedUntil.remove(key);
      this.materialPlacements.remove(key);
   }

   void progressionChanged(IColony colony) {
      this.planning.invalidate(ColonyAutopilot.colonyKey(colony));
   }

   static int openingBuilderHuts(IColony colony) {
      GrowthDirector growth = active();
      GrowthDirector.ResolvedStep opening = growth == null ? null : growth.openingBuilderStep(growth.planFor(colony));
      return opening == null ? 1 : opening.targetCount();
   }

    private ResolvedStep openingBuilderStep(final List<ResolvedStep> steps)
    {
        return steps.stream().filter(step -> step.hut() == ModBlocks.blockHutBuilder && step.targetLevel() == 0).findFirst().orElse(null);
    }

   boolean earlyUniversityDue(IColony colony) {
      if (!AdaptiveDevelopment.enabled(colony)
         && AutopilotConfig.get(colony, AutopilotConfig.EARLY_UNIVERSITY)
         && AutopilotConfig.get(colony, AutopilotConfig.AUTO_RESEARCH)
         && !this.planningWaived(colony, ModBlocks.blockHutUniversity)
         && !this.planFor(colony).stream().noneMatch(step -> step.hut() == ModBlocks.blockHutUniversity)) {
         Collection<IBuilding> buildings = colony.getServerBuildingManager().getBuildings().values();
         return this.planFor(colony).stream().noneMatch(step -> step.hut() == ModBlocks.blockHutUniversity && step.origin() == null)
            ? false
            : wantsEarlyUniversity(
               buildings.stream()
                  .anyMatch(
                     building -> building instanceof BuildingBuilder
                        && building.getBuildingLevel() > 0
                        && !UpgradeDirector.tornDown(building)
                        && !building.getAllAssignedCitizen().isEmpty()
                  ),
               buildings.stream()
                  .anyMatch(
                     building -> building.getBuildingType().getBuildingBlock() == ModBlocks.blockHutUniversity
                        && building.getBuildingLevel() > 0
                        && !UpgradeDirector.tornDown(building)
                  )
            );
      } else {
         return false;
      }
   }

    static boolean wantsEarlyUniversity(final boolean functioningBuilder, final boolean builtUniversity)
    {
        return functioningBuilder && !builtUniversity;
    }

   int planRank(IColony colony, Block hut) {
      return this.growthProfileView(colony).ranks().getOrDefault(hut, Integer.MAX_VALUE);
   }

    static boolean foundingService(Block block){
        return block==ModBlocks.blockHutMiner || block==ModBlocks.blockHutLumberjack || block==ModBlocks.blockHutHome || block==ModBlocks.blockHutTavern
            || block==ModBlocks.blockHutFarmer || block==ModBlocks.blockHutFisherman || block==ModBlocks.blockHutUniversity
            || block==ModBlocks.blockHutWareHouse || block==ModBlocks.blockHutDeliveryman
            || block==ModBlocks.blockHutSawmill || block==ModBlocks.blockHutStonemason;
    }

   boolean foundingSitePending(IColony colony) {
      Long since = this.pendingSince.get(ColonyAutopilot.colonyKey(colony));
      long now = colony.getWorld().getGameTime();
      if (since != null && since <= now && now - since < 2400L) {
         return true;
      }

      for (Entry<Block, GrowthDirector.MaterialPlacement> entry : this.materialPlacements.getOrDefault(ColonyAutopilot.colonyKey(colony), Map.of()).entrySet()) {
         GrowthDirector.MaterialPlacement wait = entry.getValue();
         if (foundingService(entry.getKey())
            && wait.reason().contains("blueprint material estimate")
            && now <= wait.retryAt() + 40L
            && wait.retryAt() - now <= 300L) {
            return true;
         }
      }

      for (IBuilding site : colony.getServerBuildingManager().getBuildings().values()) {
         if (site.getBuildingLevel() == 0 && !UpgradeDirector.tornDown(site) && !DashboardSiteSettings.protectedBuilding(colony, site.getID())) {
            AbstractColonyBlock<? extends AbstractColonyBlock<?>> block = site.getBuildingType().getBuildingBlock();
            if (foundingService(block)
               && StrategicGovernor.managedPlacement(colony, site.getID(), ColonyPlanning.id(block))
               && this.upgrades != null
               && !this.upgrades.parked(colony, site.getID())
               && this.upgrades.orderable(colony, site)) {
               return true;
            }
         }
      }

      return false;
   }

   private boolean guardStaffingLive(IColony colony) {
      return AutopilotConfig.masterOn()
         && AutopilotConfig.get(colony, AutopilotConfig.GROWTH_ENABLED)
         && (AdaptiveDevelopment.enabled(colony) || !this.planFor(colony).isEmpty())
         && GovernorSettings.permits(colony, StrategicPolicy.Category.DEFENSE)
         && GovernorSettings.permits(colony, StrategicPolicy.Category.EMPLOYMENT);
   }

    static void grantAnticipationConversion(final IColony colony, final long gameDay)
    {
        anticipationConversion.put(ColonyAutopilot.colonyKey(colony), gameDay);
    }

   static GrowthDirector.KitGoal kitGoal(IColony colony, ServerLevel level, ItemStack wanted, AddonApi.Region region) {
      GrowthDirector.KitGoal goal = CURRENT_KIT_GOAL.get();
      return goal != null
            && ItemStack.matches(wanted, new ItemStack(goal.state().getBlock()))
            && Objects.equals(region, goal.region())
            && currentKitGoal(colony, level, goal)
         ? goal
         : null;
   }

   static boolean currentKitGoal(IColony colony, ServerLevel level, GrowthDirector.KitGoal goal) {
      if (instance != null
         && goal != null
         && colony.getWorld() == level
         && level.getServer().isSameThread()
         && colony.getServerBuildingManager().getBuildings().size() <= 512) {
         Block hut = goal.state().getBlock();
         GrowthDirector.MaterialPlacement hold = instance.materialPlacements.getOrDefault(ColonyAutopilot.colonyKey(colony), Map.of()).get(hut);
         if (CURRENT_KIT_GOAL.get() == goal || hold != null && hold.kitGoal() == goal && hold.site().equals(goal.site())) {
            StructurePackMeta pack = goal.packIdentity().get();
            List<WorkOrderBuilding> orders = colony.getWorkManager().getWorkOrdersOfType(WorkOrderBuilding.class);
            if (pack != null
               && ColonyStylePolicy.availablePack(goal.pack()) == pack
               && goal.path() != null
               && !goal.path().isBlank()
               && goal.rotation() != null
               && Objects.equals(colony.getStructurePack(), goal.defaultStyle())
               && goal.styles().equals(GrowthProfiles.stylePacks(colony, goal.step()))
               && Objects.equals(goal.preferred(), DashboardSiteSettings.preferred(colony, ColonyPlanning.id(hut)))
               && AutopilotConfig.hutProcurement(colony)
               && AutopilotConfig.live(colony, AutopilotConfig.GROWTH_ENABLED)
               && AutopilotConfig.live(colony, AutopilotConfig.EXPANSION_ENABLED)
               && GovernorSettings.mode(colony) == GovernorSettings.Mode.AUTO
               && GovernorSettings.delegated(colony, StrategicPolicy.Category.SPENDING)
               && GovernorSettings.delegated(colony, StrategicPolicy.Category.PLACEMENT)
               && (hut != ModBlocks.blockHutHome || GovernorSettings.delegated(colony, StrategicPolicy.Category.HOUSING))
               && GrowthProfiles.mayPlace(colony, hut, goal.step())
               && ColonyPlanning.unlocked(colony, hut, 1)
               && goal.step().hut() == hut
               && colony.getCitizenManager().getCurrentCitizenCount() >= goal.step().minCitizens()
               && !instance.unavailableHuts.getOrDefault(ColonyAutopilot.colonyKey(colony), Set.of()).contains(hut)
               && level.isLoaded(goal.site())
               && AddonRuntime.inside(goal.region(), goal.site())
               && level.getBlockState(goal.site()) == goal.siteState()
               && !DashboardSiteSettings.protectedBuilding(colony, goal.site())
               && !DashboardSiteSettings.rejectedPlot(colony, goal.site())
               && orders.size() <= 512
               && !orders.stream().anyMatch(order -> order.getLocation().equals(goal.site()))) {
               long standing = colony.getServerBuildingManager()
                  .getBuildings()
                  .values()
                  .stream()
                  .filter(building -> building.getBuildingType().getBuildingBlock() == hut && !UpgradeDirector.tornDown(building))
                  .count();
               if (standing == goal.standing()
                  && standing < goal.step().targetCount()
                  && (
                     goal.action() == null
                        || !AddonRuntime.external(goal.action())
                           && goal.action().equals(StrategicGovernor.placement(colony, hut, goal.step()))
                           && StrategicGovernor.permits(colony, goal.action())
                  )
                  && (goal.action() != null || !GovernorSettings.enabled(colony) && !AdaptiveDevelopment.enabled(colony))) {
                  SiteSelector.Footprint footprint = goal.footprint();
                  return ProtectedZones.footprintsFor(colony)
                        .stream()
                        .noneMatch(zone -> zone.intersects(footprint.minX(), footprint.minZ(), footprint.maxX(), footprint.maxZ()))
                     && HutPlacement.siteHold(colony, level, goal.site(), hut, HutPlacement.owner(colony, level)) == null;
               } else {
                  return false;
               }
            } else {
               return false;
            }
         } else {
            return false;
         }
      } else {
         return false;
      }
   }

   private void refreshDefaultStyle(IColony colony) {
      ColonyId key = ColonyAutopilot.colonyKey(colony);
      String name = colony.getStructurePack();
      StructurePackMeta pack = ColonyStylePolicy.availablePack(name);
      GrowthDirector.DefaultStyle prior = this.observedDefaultStyles.get(key);
      if (prior == null || !Objects.equals(prior.name(), name) || prior.pack() != pack) {
         this.observedDefaultStyles.put(key, new GrowthDirector.DefaultStyle(name, pack));
         if (prior != null) {
            this.unavailableHuts.remove(key);
            this.plotBlockedUntil.remove(key);
            this.plotFailStrikes.remove(key);
            this.materialPlacements.remove(key);
            this.blockedUntil.remove(key);
            if (this.planning != null) {
               this.planning.invalidate(key);
            }
         }
      }
   }

    void setTerraformer(final Terraformer terraformer)
    {
        this.terraformer = terraformer;
    }

   void setPublicWorks(PublicWorks works) {
      this.publicWorks = works;
   }

    void setPlanning(final ColonyPlanning planning)
    {
        this.planning = planning;
    }

    void setHousing(final HousingDirector housing)
    {
        this.housing = housing;
    }

   public static List<String> planningStatus(IColony colony) {
      return instance != null && instance.planning != null ? instance.planning.status(colony) : List.of();
   }

    static GrowthDirector active()
    {
        return instance;
    }

   ColonyPlanning colonyPlanning() {
      return this.planning;
   }

   boolean planningWaived(IColony colony, Block hut) {
      this.refreshDefaultStyle(colony);
      return this.unavailableHuts.getOrDefault(ColonyAutopilot.colonyKey(colony), Set.of()).contains(hut)
         || hut == ModBlocks.blockHutGraveyard && AutopilotConfig.live(colony, AutopilotConfig.NO_GRAVES);
   }

   String prerequisitePlacementHold(IColony colony, ServerLevel level, Block hut) {
      this.refreshDefaultStyle(colony);
      if (!AutopilotConfig.get(colony, AutopilotConfig.AUTO_UPGRADE_ENABLED)) {
         return "construction enabled (autoupgrade.enabled is off)";
      }

      if (AutopilotConfig.get(colony, AutopilotConfig.GROWTH_ENABLED)
         && AutopilotConfig.get(colony, AutopilotConfig.EXPANSION_ENABLED)
         && AutopilotConfig.get(colony, AutopilotConfig.PLAN_PLACE_PREREQUISITES)) {
         ColonyId key = ColonyAutopilot.colonyKey(colony);
         long now = level.getGameTime();
         if (this.plotBlockedUntil.getOrDefault(key, Map.of()).getOrDefault(hut, 0L) > now) {
            return DashboardSiteSettings.preferred(colony, ColonyPlanning.id(hut)) == null
               ? "a buildable plot (site search is waiting to retry)"
               : "a player-selected plot that passes the site checks";
         }

         if (hut == ModBlocks.blockHutGuardTower
            && colony.getServerBuildingManager()
                  .getBuildings()
                  .values()
                  .stream()
                  .filter(building -> building.getBuildingType().getBuildingBlock() == hut)
                  .count()
               >= AutopilotConfig.get(colony, AutopilotConfig.GUARD_TOWER_CAP)) {
            return "room under growth.guardTowerCap";
         }

         if (!canObtainHut(colony, hut)) {
            return "a crafted " + hut.getName().getString() + " hut item in colony storage";
         }

         if (ColonyStylePolicy.availablePack(colony.getStructurePack()) == null) {
            return "the Town Hall's default structure pack '" + colony.getStructurePack() + "' to load";
         }

         Long pending = this.pendingSince.get(key);
         if (pending != null && now - pending < 2400L) {
            return "the current site search to finish";
         }

         GrowthDirector.MaterialPlacement materials = this.materialPlacements.getOrDefault(key, Map.of()).get(hut);
         if (materials != null && now < materials.retryAt() && materialWaitApplies(colony, materials)) {
            return materials.reason();
         }

         if (hut != ModBlocks.blockHutBuilder
            && colony.getServerBuildingManager()
               .getBuildings()
               .values()
               .stream()
               .noneMatch(building -> building instanceof BuildingBuilder && !UpgradeDirector.tornDown(building) && !building.getAllAssignedCitizen().isEmpty())
            )
          {
            return "a staffed Builder's Hut";
         }

         if (hut == ModBlocks.blockHutUniversity) {
            String staffing = universityStaffingHold(colony);
            if (staffing != null) {
               return staffing;
            }
         }

         String workforce = WorkplaceFeasibility.placementHold(colony, hut);
         if (workforce != null) {
            return workforce;
         }

         Long last = this.lastPlacement.get(key);
         return last != null && now - last < AutopilotConfig.get(colony, AutopilotConfig.PLACEMENT_COOLDOWN_MINUTES) * 1200L
            ? "the colony's placement cooldown to finish"
            : null;
      } else {
         return "prerequisite placement enabled in the colony's settings";
      }
   }

   static String universityStaffingHold(IColony colony) {
      if (!AutopilotConfig.get(colony, AutopilotConfig.EARLY_UNIVERSITY) && !AdaptiveDevelopment.enabled(colony)) {
         return null;
      }

      ICitizenManager census = colony.getCitizenManager();
      int idle = census.getCitizens().stream().filter(citizen -> WorkforceDirector.availableAdult(colony, citizen)).limit(2L).mapToInt(citizen -> 1).sum();
      long unstaffedBuilders = colony.getServerBuildingManager()
         .getBuildings()
         .values()
         .stream()
         .filter(building -> building instanceof BuildingBuilder && !UpgradeDirector.tornDown(building) && building.getAllAssignedCitizen().isEmpty())
         .limit(1L)
         .count();
      return workplaceStaffingHold(idle, census.getCurrentCitizenCount(), census.getMaxCitizens(), unstaffedBuilders > 0L);
   }

   static String workplaceStaffingHold(int joblessAdults, int citizens, int housingCapacity, boolean builderVacancy) {
      if (joblessAdults > (builderVacancy ? 1 : 0)) {
         return null;
      } else if (citizens >= housingCapacity) {
         return "housing room and an available researcher";
      } else {
         return builderVacancy ? "an available researcher after staffing the Builder's Hut" : "an available researcher";
      }
   }

    private static HutPlacement.Supply hutSupply(final IColony colony, final Block hut)
    {
        return HutPlacement.find(colony, hut, null);
    }

    private static boolean canObtainHut(final IColony colony, final Block hut)
    {
        return !AutopilotConfig.requiresHutItem(colony) || AutopilotConfig.hutProcurement(colony) || hutSupply(colony, hut) != null;
    }

    void setUpgradeDirector(final UpgradeDirector upgrades)
    {
        this.upgrades = upgrades;
    }

   boolean hallRungDue(IColony colony, int hallLevel) {
      return this.hallRung(colony, hallLevel, false);
   }

   boolean hallRungAvailable(IColony colony, int hallLevel) {
      return this.hallRung(colony, hallLevel, true);
   }

   private boolean hallRung(IColony colony, int hallLevel, boolean withoutPlanStep) {
      for (GrowthDirector.ResolvedStep step : this.planFor(colony)) {
         if (step.hut() == ModBlocks.blockHutTownHall && step.targetLevel() > hallLevel && step.origin() == null) {
            return colony.getCitizenManager().getCurrentCitizenCount() >= step.minCitizens();
         }
      }

      GrowthDirector.ResolvedStep profile = GrowthProfiles.preferredLevelStep(colony, ModBlocks.blockHutTownHall);
      return profile == null ? withoutPlanStep : GrowthProfiles.hold(colony, profile.origin()) == null;
   }

   boolean planComplete(IColony colony) {
      this.refreshDefaultStyle(colony);
      List<GrowthDirector.ResolvedStep> walk = this.planFor(colony);
      if (walk.isEmpty()) {
         return false;
      }

      Map<Block, Integer> countByHut = new HashMap<>();
      Map<Block, Integer> maxLevelByHut = new HashMap<>();

      for (IBuilding building : colony.getServerBuildingManager().getBuildings().values()) {
         countByHut.merge(building.getBuildingType().getBuildingBlock(), 1, Integer::sum);
         maxLevelByHut.merge(building.getBuildingType().getBuildingBlock(), building.getBuildingLevel(), Integer::max);
      }

      ColonyId key = ColonyAutopilot.colonyKey(colony);
      Set<Block> unavailable = this.unavailableHuts.getOrDefault(key, Set.of());

      for (GrowthDirector.ResolvedStep step : walk) {
         if (step.origin() == null) {
            if (!unavailable.contains(step.hut()) && (step.hut() != ModBlocks.blockHutGraveyard || !AutopilotConfig.live(colony, AutopilotConfig.NO_GRAVES))) {
               int standing = countByHut.getOrDefault(step.hut(), 0)
                  + (step.hut() == ModBlocks.blockHutGuardTower ? countByHut.getOrDefault(ModBlocks.blockHutBarracks, 0) : 0);
               if (step.targetLevel() > 0 ? maxLevelByHut.getOrDefault(step.hut(), 0) < step.targetLevel() : standing < step.targetCount()) {
                  return false;
               }
            }
         } else if (!GrowthProfiles.satisfied(colony, step.origin())) {
            return false;
         }
      }

      return true;
   }

   String growthStatus(IColony colony) {
      this.refreshDefaultStyle(colony);
      if (AdaptiveDevelopment.enabled(colony)) {
         if (!AutopilotConfig.masterOn()
            || !AutopilotConfig.get(colony, AutopilotConfig.GROWTH_ENABLED)
            || !AutopilotConfig.get(colony, AutopilotConfig.EXPANSION_ENABLED)) {
            return "growth: needs-driven development is paused";
         }

         if (!AutopilotConfig.get(colony, AutopilotConfig.PLAN_RESEARCH)) {
            return "growth: needs-driven development is waiting for planning.researchAware";
         }

         List<ResearchPlanning.Focus> goals = this.planning.observedFocus(colony);
         return goals.isEmpty()
            ? "growth: needs-driven development is reviewing the colony or has no verified need"
            : "growth: " + goals.getFirst().goal() + " · " + goals.getFirst().decision().reason();
      } else {
         List<GrowthDirector.ResolvedStep> walk = this.planFor(colony);
         if (walk.isEmpty()) {
            return "growth: no active plan steps";
         }

         Map<Block, Integer> countByHut = new HashMap<>();
         Map<Block, Integer> maxLevelByHut = new HashMap<>();

         for (IBuilding building : colony.getServerBuildingManager().getBuildings().values()) {
            countByHut.merge(building.getBuildingType().getBuildingBlock(), 1, Integer::sum);
            maxLevelByHut.merge(building.getBuildingType().getBuildingBlock(), building.getBuildingLevel(), Integer::max);
         }

         ColonyId key = ColonyAutopilot.colonyKey(colony);
         Set<Block> unavailable = this.unavailableHuts.getOrDefault(key, Set.of());
         int met = 0;
         int waived = 0;
         GrowthDirector.ResolvedStep next = null;

         for (GrowthDirector.ResolvedStep step : walk) {
            if (step.origin() != null) {
               if (GrowthProfiles.satisfied(colony, step.origin())) {
                  met++;
               } else if (next == null) {
                  next = step;
               }
            } else if (unavailable.contains(step.hut())) {
               met++;
               waived++;
            } else if (step.hut() == ModBlocks.blockHutGraveyard && AutopilotConfig.live(colony, AutopilotConfig.NO_GRAVES)) {
               met++;
            } else if (step.targetLevel() > 0
               ? maxLevelByHut.getOrDefault(step.hut(), 0) < step.targetLevel()
               : countByHut.getOrDefault(step.hut(), 0)
                     + (step.hut() == ModBlocks.blockHutGuardTower ? countByHut.getOrDefault(ModBlocks.blockHutBarracks, 0) : 0)
                  < step.targetCount()) {
               if (next == null) {
                  next = step;
               }
            } else {
               met++;
            }
         }

         String off = !AutopilotConfig.masterOn()
            ? "the autopilot is OFF in this world — nothing is placed or upgraded until /colonyautopilot on"
            : (
               !AutopilotConfig.get(colony, AutopilotConfig.GROWTH_ENABLED)
                  ? "growth is OFF for this colony (growth.enabled) — nothing new is placed; upgrades follow autoupgrade.enabled"
                  : null
            );
         if (next == null) {
            return "growth: plan complete ("
               + met
               + "/"
               + walk.size()
               + " steps"
               + (waived > 0 ? ", " + waived + " waived — no blueprint for them" : "")
               + (
                  off != null
                     ? ") — " + off
                     : (
                        AutopilotConfig.get(colony, AutopilotConfig.EXPANSION_ENABLED)
                           ? ") — expansion and upgrades continue"
                           : ") — expansion is OFF ('/colonyautopilot expansion on' resumes it), upgrades continue"
                     )
               );
         }

         String why;
         if (off != null) {
            why = off;
         } else if (!AutopilotConfig.get(colony, AutopilotConfig.EXPANSION_ENABLED)) {
            why = "expansion is OFF — nothing new is placed; '/colonyautopilot expansion on' resumes it";
         } else if (next.hut() == ModBlocks.blockHutTownHall && next.targetLevel() == 0) {
            why = "no town hall stands — place yours; the plan never places one";
         } else if (colony.getCitizenManager().getCurrentCitizenCount() < next.minCitizens()) {
            why = "waiting for " + next.minCitizens() + " citizens (has " + colony.getCitizenManager().getCurrentCitizenCount() + ")";
         } else if (!ColonyPlanning.unlocked(colony, next.hut(), Math.max(1, next.targetLevel()))) {
            String policyHold = ProviderProgression.buildingHold(colony, next.hut(), Math.max(1, next.targetLevel()));
            why = policyHold == null ? "awaits university research" : policyHold;
         } else if (next.targetLevel() > 0) {
            why = "raising it from level " + maxLevelByHut.getOrDefault(next.hut(), 0) + " to " + next.targetLevel() + " — the plan waits on the hall";
         } else if (AutopilotConfig.requiresHutItem(colony) && hutSupply(colony, next.hut()) == null) {
            GrowthDirector.MaterialPlacement materials = this.materialPlacements.getOrDefault(key, Map.of()).get(next.hut());
            why = materials != null && materials.reason().startsWith("Hut item · ")
               ? materials.reason()
               : (
                  AutopilotConfig.hutProcurement(colony)
                     ? "reviewing the approved plot and paid hut recipe"
                     : "waiting for a crafted hut item in the Town Hall, a Builder's Hut or a Warehouse"
               );
         } else if (colony.getWorld() != null
            && this.plotBlockedUntil.getOrDefault(key, Map.of()).getOrDefault(next.hut(), 0L) > colony.getWorld().getGameTime()) {
            why = "no buildable plot yet (parked)";
         } else if (ColonyStylePolicy.availablePack(colony.getStructurePack()) == null) {
            why = "structure pack '" + colony.getStructurePack() + "' is not loaded";
         } else {
            why = "next up";
         }

         return "growth: " + met + "/" + walk.size() + " steps — next: " + next.name() + " (" + why + ")";
      }
   }

   List<SiteSelector.Footprint> reservedFootprints(IColony colony) {
      Map<BlockPos, SiteSelector.Footprint> reserved = this.reservedPlots.get(ColonyAutopilot.colonyKey(colony));
      if (reserved == null) {
         return List.of();
      }

      pruneReservations(colony, reserved);
      return List.copyOf(reserved.values());
   }

   private static void pruneReservations(IColony colony, Map<BlockPos, SiteSelector.Footprint> reserved) {
      reserved.entrySet()
         .removeIf(
            entry -> {
               IBuilding building = (IBuilding)colony.getServerBuildingManager().getBuilding(entry.getKey());
               if (building == null) {
                  return true;
               }

               Tuple<BlockPos, BlockPos> corners = building.getCorners();
               return ((BlockPos)corners.getB()).getX() - ((BlockPos)corners.getA()).getX() >= 2
                  || ((BlockPos)corners.getB()).getZ() - ((BlockPos)corners.getA()).getZ() >= 2;
            }
         );
   }

   List<SiteSelector.Footprint> sacredGround(IColony colony) {
      return this.sacredGround(colony, null);
   }

   List<SiteSelector.Footprint> sacredGround(IColony colony, BlockPos excludedDecoration) {
      return this.sacredGround(colony, excludedDecoration, null);
   }

   private List<SiteSelector.Footprint> sacredGround(IColony colony, BlockPos excludedDecoration, BlockPos excludedHut) {
      return this.sacredGround(colony, excludedDecoration, excludedHut, null);
   }

   private List<SiteSelector.Footprint> sacredGround(IColony colony, BlockPos excludedDecoration, BlockPos excludedHut, BlockPos excludedField) {
      List<SiteSelector.Footprint> sacred = new ArrayList<>(this.reservedFootprints(colony));
      sacred.addAll(UpgradeFootprints.existing(colony, excludedHut));
      sacred.addAll(CoordinatedSites.protectedCorridors(colony, excludedHut));
      if (CoordinatedSites.enabled(colony) && colony.getWorld() instanceof ServerLevel spatialLevel) {
         sacred.addAll(CoordinatedSites.operatingAreas(colony, spatialLevel));
      }

      for (IBuildingExtension extension : colony.getServerBuildingManager()
         .getBuildingExtensions(
            ext -> ext.getBuildingExtensionType().equals(BuildingExtensionRegistries.farmField.get()) || ext.hasModule(IPlantationModule.class)
         )) {
         BlockPos pos = extension.getPosition();
         if (!(extension instanceof FarmField field && pos.equals(excludedField) && excludedHut != null)
            || !excludedHut.equals(extension.getBuildingId())
               && !(
                  colony.getServerBuildingManager().getBuilding(excludedHut) instanceof BuildingFarmer farm
                     && FoundingFarmField.recordedUnassignedField(farm, field)
               )) {
            int shield = extension instanceof FarmField field
               ? Math.max(
                     Math.max(field.getRadius(Direction.SOUTH), field.getRadius(Direction.WEST)),
                     Math.max(field.getRadius(Direction.NORTH), field.getRadius(Direction.EAST))
                  )
                  + 1
               : 9;
            sacred.add(new SiteSelector.Footprint(pos.getX() - shield, pos.getZ() - shield, pos.getX() + shield, pos.getZ() + shield));
         }
      }

      for (WorkOrderPlantationField order : colony.getWorkManager().getWorkOrdersOfType(WorkOrderPlantationField.class)) {
         BlockPos loc = order.getLocation();
         sacred.add(new SiteSelector.Footprint(loc.getX() - 9, loc.getZ() - 9, loc.getX() + 9, loc.getZ() + 9));
      }

      if (colony.getWorld() instanceof ServerLevel level) {
         for (IBuilding building : colony.getServerBuildingManager().getBuildings().values()) {
            if (building.getBuildingType().getBuildingBlock() == ModBlocks.blockHutFisherman) {
               List<BlockPos> waters = FishingPond.memorizedWaters(building);
               BlockPos trusted = FishingPond.findTrustedWater(level, FishingPond.groundAnchor(level, colony, building.getPosition()));
               if (trusted != null) {
                  waters.add(trusted);
               }

               for (BlockPos water : waters) {
                  sacred.add(new SiteSelector.Footprint(water.getX() - 6, water.getZ() - 6, water.getX() + 6, water.getZ() + 6));
               }

               sacred.addAll(FishingPond.dugPondShields(level, colony, building));
            }
         }
      }

      if (colony.getWorld() instanceof ServerLevel level) {
         ColonyGrounds grounds = ColonyGrounds.get(level);

         for (Entry<Long, int[]> ornament : grounds.decorations(colony.getID()).entrySet()) {
            BlockPos anchor = BlockPos.of(ornament.getKey());
            if (!anchor.equals(excludedDecoration)) {
               int[] box = ornament.getValue();
               BlockPos witness = box.length >= 7 ? new BlockPos(box[4], box[5], box[6]) : anchor;
               if (WorldUtil.isChunkLoaded(level, anchor.getX() >> 4, anchor.getZ() >> 4)
                  && WorldUtil.isChunkLoaded(level, witness.getX() >> 4, witness.getZ() >> 4)
                  && !(level.getBlockState(anchor).getBlock() instanceof BlockDecorationController)
                  && level.getBlockState(witness).canBeReplaced()
                  && colony.getWorkManager().getWorkOrdersOfType(WorkOrderDecoration.class).stream().noneMatch(order -> anchor.equals(order.getLocation()))) {
                  grounds.removeDecoration(colony.getID(), anchor);
               } else {
                  sacred.add(new SiteSelector.Footprint(box[0], box[1], box[2], box[3]));
               }
            }
         }
      }

      sacred.addAll(ProtectedZones.footprintsFor(colony));
      return sacred;
   }

   private boolean homePlacementHeld(
      IColony colony, ColonyId key, int homes, int lowestHomeLevel, int homeBlueprintMax, int townHallLevel, boolean bedCapped, int homesShallow
   ) {
      if (homes <= 1) {
         this.housingHoldLogged.remove(key);
         return false;
      }

      int cap = 3 + 2 * townHallLevel;
      int ceiling = Math.min(Math.max(1, homeBlueprintMax), townHallLevel + 1);
      String hold;
      if (lowestHomeLevel < ceiling) {
         if (bedCapped && homes < cap && homesShallow < 2) {
            this.housingHoldLogged.remove(key);
            return false;
         }

         hold = "deepen to " + ceiling;
      } else if (homes < cap) {
         hold = null;
      } else {
         if (bedCapped) {
            if (!("over " + homes).equals(this.housingHoldLogged.put(key, "over " + homes))) {
               ColonyAutopilot.LOGGER
                  .info(
                     "[{}] housing exceeds its cap: {} homes at cap {} (town hall level {}), all at ceiling {}, and beds still bind — placing one more",
                     new Object[]{colony.getName(), homes, cap, townHallLevel, ceiling}
                  );
            }

            return false;
         }

         hold = "cap " + cap;
      }

      if (hold == null) {
         this.housingHoldLogged.remove(key);
         return false;
      }

      if (!hold.equals(this.housingHoldLogged.put(key, hold))) {
         ColonyAutopilot.LOGGER
            .info(
               "[{}] housing holds at {} homes (cap {} at town hall level {}) — {}",
               new Object[]{
                  colony.getName(),
                  homes,
                  cap,
                  townHallLevel,
                  lowestHomeLevel < ceiling
                     ? "the standing homes upgrade to level " + ceiling + " before any new one is placed"
                     : "the town hall must rise before more homes do"
               }
            );
      }

      return true;
   }

   void groundReshaped(IColony colony, SiteSelector.Footprint pad, List<int[]> ramp) {
      if (colony.getWorld() instanceof ServerLevel level) {
         Map var14 = this.roadsOf(colony, level);

         for (IBuilding building : colony.getServerBuildingManager().getBuildings().values()) {
            List<BlockPos> road = (List<BlockPos>)var14.get(building.getPosition());
            if (building.getBuildingLevel() > 0 && road != null) {
               boolean touched = false;

               for (BlockPos block : road) {
                  if (pad.intersects(block.getX() - 3, block.getZ() - 3, block.getX() + 3, block.getZ() + 3)) {
                     touched = true;
                     break;
                  }

                  for (int[] tread : ramp) {
                     if (Math.abs(tread[0] - block.getX()) <= 2 && Math.abs(tread[1] - block.getZ()) <= 2) {
                        touched = true;
                        break;
                     }
                  }

                  if (touched) {
                     break;
                  }
               }

               if (touched) {
                  this.pendingRoadReconnects.add(building);
               }
            }
         }
      }
   }

   private void continueRoadPasses(IColony colony, ColonyId key) {
      if (this.bootPass.containsKey(key)
         && !this.pendingRoadReconnects.stream().anyMatch(building -> building.getColony() == colony)
         && !this.reconnectLater.stream().anyMatch(building -> building.getColony() == colony)) {
         int pass = this.bootPass.get(key);
         if (this.bootChanged.remove(key) && pass < 4) {
            this.bootPass.put(key, pass + 1);
            this.queueRoads(colony);
         } else {
            this.bootPass.remove(key);
         }
      }
   }

   int relayRoads(IColony colony) {
      ColonyId key = ColonyAutopilot.colonyKey(colony);
      this.liftedRoads.remove(key);
      if (colony.getWorld() instanceof ServerLevel level) {
         this.roadsOf(colony, level);
         this.relaidAt.put(key, level.getGameTime());
      }

      this.bootSwept.add(key);
      this.bootDelay.remove(key);
      this.bootChanged.remove(key);
      this.bootPass.put(key, 1);
      return this.queueRoads(colony);
   }

   public static String roadsRefused(IColony colony) {
      if (!AutopilotConfig.masterOn()) {
         return "The autopilot is off (/colonyautopilot on) — nothing lays roads until it is on.";
      } else if (!AutopilotConfig.get(colony, AutopilotConfig.BUILD_PATHS)) {
         return "Roads are off for " + colony.getName() + " (growth.buildPaths) — turn them on first.";
      } else {
         return instance.liftedRoads.contains(ColonyAutopilot.colonyKey(colony))
            ? "An operator took up the roads of "
               + colony.getName()
               + " ('roads lift') — none is laid until an operator's '/colonyautopilot colony roads' or the next restart."
            : "";
      }
   }

   public static Component relayRoadsPressed(IColony colony, String player) {
      String refused = roadsRefused(colony);
      if (!refused.isEmpty()) {
         return Component.literal(refused).withStyle(ChatFormatting.RED);
      }

      Long last = instance.relaidAt.get(ColonyAutopilot.colonyKey(colony));
      if (last != null && colony.getWorld().getGameTime() - last < 1200L) {
         return Component.literal("The roads of " + colony.getName() + " were sent to be laid again less than a game-minute ago — let that re-lay run first.")
            .withStyle(ChatFormatting.RED);
      }

      int queued = instance.relayRoads(colony);
      ColonyAutopilot.LOGGER
         .info("[{}] {} asked for the roads to be laid again (the Exchange page): {} building(s) queued", new Object[]{colony.getName(), player, queued});
      return Component.literal(
         queued == 0
            ? colony.getName() + " has no finished building with a road to lay."
            : "Laying the roads of "
               + queued
               + " building"
               + (queued == 1 ? "" : "s")
               + " of "
               + colony.getName()
               + " again, two a tick, in passes until they settle — the log names each door and any road that does not join up."
      );
   }

    int[] liftRoads(final IColony colony)
    {
        if (!(colony.getWorld() instanceof ServerLevel level))
        {
            return new int[] {0, 0};
        }
        final Map<BlockPos, List<BlockPos>> ledger = roadsOf(colony, level);
        int roads = 0;
        int blocks = 0;
        for (final Map.Entry<BlockPos, List<BlockPos>> entry : new ArrayList<>(ledger.entrySet()))
        {
            final List<BlockPos> left = VillagePaths.erase(level, colony, entry.getValue(), Set.of(), Set.of());
            blocks += entry.getValue().size() - left.size();
            roads++;
            if (left.isEmpty())
            {
                ledger.remove(entry.getKey());
            }
            else
            {
                ledger.put(entry.getKey(), left);
            }
        }

        final ColonyId key = ColonyAutopilot.colonyKey(colony);
        bootSwept.add(key);
        bootDelay.remove(key);
        bootPass.remove(key);
        bootChanged.remove(key);
        liftedRoads.add(key);
        saveRoads(colony, level);
        return new int[] {roads, blocks};
    }

   void plotFreed(ColonyId key, Block hut) {
      Map<Block, Long> blocked = this.plotBlockedUntil.get(key);
      if (blocked != null) {
         blocked.remove(hut);
      }
   }

   static void playerPlotChanged(IColony colony, Block hut) {
      if (instance != null) {
         ColonyId key = ColonyAutopilot.colonyKey(colony);
         instance.plotFreed(key, hut);
         Map<Block, GrowthDirector.MaterialPlacement> materials = instance.materialPlacements.get(key);
         if (materials != null) {
            materials.remove(hut);
         }

         if (instance.planning != null) {
            instance.planning.invalidate(key);
         }
      }
   }

    static boolean hasPreparedPlot(final IColony colony, final BlockPos at)
    {
        return instance != null && instance.terraformAnchors.getOrDefault(ColonyAutopilot.colonyKey(colony), Map.of()).values().stream()
          .anyMatch(site -> AddonRuntime.sameColumn(site.anchor(), at));
    }

   static void playerPlotRejectionChanged(IColony colony, BlockPos at) {
      if (instance != null) {
         ColonyId key = ColonyAutopilot.colonyKey(colony);
         instance.plotBlockedUntil.remove(key);
         Map<Block, GrowthDirector.MaterialPlacement> materials = instance.materialPlacements.get(key);
         if (materials != null) {
            materials.values().removeIf(hold -> AddonRuntime.sameColumn(hold.site(), at));
         }

         if (instance.planning != null) {
            instance.planning.invalidate(key);
         }
      }
   }

   void terraformAbandoned(ColonyId key, Block hut) {
      Map<Block, SiteSelector.Result> anchors = this.terraformAnchors.get(key);
      if (anchors != null) {
         anchors.remove(hut);
      }

      Map<Block, SiteSelector.Footprint> rects = this.lastTerraform.get(key);
      if (rects != null) {
         rects.remove(hut);
      }

      this.plotFreed(key, hut);
   }

   public void subscribeToMineColonies() {
      IMinecoloniesAPI.getInstance().getEventBus().subscribe(BuildingConstructionModEvent.class, this::onConstructionCompleted);
      IMinecoloniesAPI.getInstance().getEventBus().subscribe(BuildingRemovedModEvent.class, event -> this.invalidateDistricts(event.getColony()));
      IMinecoloniesAPI.getInstance().getEventBus().subscribe(CitizenDiedModEvent.class, this::onCitizenPerished);
      IMinecoloniesAPI.getInstance().getEventBus().subscribe(ColonyDeletedModEvent.class, this::onColonyDeleted);
   }

   private void onConstructionCompleted(BuildingConstructionModEvent event) {
      this.invalidateDistricts(event.getBuilding().getColony());
      if (event.getWorkOrder() != null
         && event.getWorkOrder().getWorkOrderType() != WorkOrderType.REMOVE
         && event.getWorkOrder().getWorkOrderType() != WorkOrderType.REPAIR) {
         this.pendingRoadReconnects.add(event.getBuilding());
         IBuilding built = event.getBuilding();
         if (event.getWorkOrder().getWorkOrderType() == WorkOrderType.BUILD
            && built.getBuildingType().getBuildingBlock() != ModBlocks.blockHutTownHall
            && built.getColony() != null
            && built.getColony().getWorld() instanceof ServerLevel world
            && !ColonyGrounds.get(world).hasAnchorOffset(built.getColony().getID(), built.getPosition())) {
            this.apronOwed.add(built);
         }

         if (built.getBuildingType().getBuildingBlock() == ModBlocks.blockHutTownHall
            && built.getColony() != null
            && built.getColony().getWorld() instanceof ServerLevel level) {
            ColonyGrounds.get(level).clearApronDone(built.getColony().getID());
            this.townHallAproned.remove(ColonyAutopilot.colonyKey(built.getColony()));
         }
      }
   }

   private void invalidateDistricts(IColony colony) {
      if (colony != null && this.planning != null) {
         this.planning.invalidateDistricts(ColonyAutopilot.colonyKey(colony));
      }
   }

   private void onCitizenPerished(CitizenDiedModEvent event) {
      if (event.getCitizen() instanceof ICitizenData fallen
         && AutopilotConfig.SPEC.isLoaded()
         && AutopilotConfig.masterOn()
         && !this.planFor(fallen.getColony()).isEmpty()
         && AutopilotConfig.get(fallen.getColony(), AutopilotConfig.GROWTH_ENABLED)) {
         try {
            this.staffGuardPosts(fallen.getColony());
         } catch (RuntimeException e) {
            ColonyAutopilot.LOGGER.warn("Posting the empty guard towers of colony {} afresh failed", fallen.getColony().getName(), e);
         }
      }

      DamageSource source = event.getDamageSource();
      boolean terrain = source.is(DamageTypeTags.IS_FALL) || source.is(DamageTypeTags.IS_FIRE) || source.is(DamageTypeTags.IS_DROWNING);
      if (terrain && source.getEntity() == null && event.getCitizen() instanceof ICitizenData citizen) {
         BlockPos var15 = citizen.getLastPosition();
         ColonyAutopilot.LOGGER
            .info(
               "[{}] {} died to the terrain ({}) at {}",
               new Object[]{citizen.getColony().getName(), citizen.getName(), source.getMsgId(), var15.toShortString()}
            );
         int villageTop = citizen.getColony().getCenter().getY();

         for (IBuilding built : citizen.getColony().getServerBuildingManager().getBuildings().values()) {
            villageTop = Math.max(villageTop, built.getPosition().getY());
         }

         if (var15.getY() <= villageTop + 24) {
            if (source.is(DamageTypeTags.IS_FIRE) && citizen.getColony().getWorld() instanceof ServerLevel level) {
               if (secondStrike(this.lavaDeathSpots, citizen.getColony(), var15)) {
                  drainFluidBody(level, citizen.getColony(), var15, true);
               } else {
                  sealLavaAround(level, citizen.getColony(), var15);
               }
            } else if (source.is(DamageTypeTags.IS_DROWNING) && citizen.getColony().getWorld() instanceof ServerLevel level) {
               if (secondStrike(this.drownDeathSpots, citizen.getColony(), var15)) {
                  if (nearFisherWater(citizen.getColony(), var15)) {
                     ColonyAutopilot.LOGGER
                        .info("[{}] the drowning water at {} is the fisher's — leaving it undrained", citizen.getColony().getName(), var15.toShortString());
                  } else {
                     drainFluidBody(level, citizen.getColony(), var15, false);
                  }
               }
            } else if (source.is(DamageTypeTags.IS_FALL) && citizen.getColony().getWorld() instanceof ServerLevel level) {
               padLanding(level, citizen.getColony(), var15);
               if (secondStrike(this.fallDeathSpots, citizen.getColony(), var15)) {
                  this.fillDeadlyDrop(level, citizen.getColony(), var15);
               }
            }

            ColonyId key = ColonyAutopilot.colonyKey(citizen.getColony());
            if (citizen.getColony().getWorld() instanceof ServerLevel
               && AutopilotConfig.live(citizen.getColony(), AutopilotConfig.BUILD_PATHS)
               && !this.liftedRoads.contains(key)
               && this.bootSwept.contains(key)) {
               try {
                  this.groundReshaped(
                     citizen.getColony(), new SiteSelector.Footprint(var15.getX() - 10, var15.getZ() - 10, var15.getX() + 10, var15.getZ() + 10), List.of()
                  );
               } catch (RuntimeException e) {
                  ColonyAutopilot.LOGGER
                     .warn(
                        "[{}] queueing the roads near the death at {} for a re-carve failed",
                        new Object[]{citizen.getColony().getName(), var15.toShortString(), e}
                     );
               }
            }
         }
      }
   }

    private static List<SiteSelector.Footprint> untouchableGround(final IColony colony)
    {
        final List<SiteSelector.Footprint> ground = new ArrayList<>(ProtectedZones.footprintsFor(colony));
        for (final IBuilding building : colony.getServerBuildingManager().getBuildings().values())
        {

            if (building.getBuildingLevel() > 0)
            {
                ground.add(SiteSelector.boxOf(building));
            }
        }
        return ground;
    }

    private static boolean shieldedColumn(final List<SiteSelector.Footprint> boxes, final int x, final int z)
    {
        for (final SiteSelector.Footprint box : boxes)
        {
            if (box.intersects(x, z, x, z))
            {
                return true;
            }
        }
        return false;
    }

   private static void sealLavaAround(ServerLevel level, IColony colony, BlockPos center) {
      if (AutopilotConfig.live(colony, AutopilotConfig.TERRAFORM_ENABLED)) {
         List<SiteSelector.Footprint> shields = untouchableGround(colony);
         int radius = 12;
         if (WorldUtil.isChunkLoaded(level, center.getX() - 12 >> 4, center.getZ() - 12 >> 4)
            && WorldUtil.isChunkLoaded(level, center.getX() + 12 >> 4, center.getZ() - 12 >> 4)
            && WorldUtil.isChunkLoaded(level, center.getX() - 12 >> 4, center.getZ() + 12 >> 4)
            && WorldUtil.isChunkLoaded(level, center.getX() + 12 >> 4, center.getZ() + 12 >> 4)) {
            int sealed = 0;
            MutableBlockPos pos = new MutableBlockPos();

            for (int x = center.getX() - 12; x <= center.getX() + 12; x++) {
               for (int z = center.getZ() - 12; z <= center.getZ() + 12; z++) {
                  if (!shieldedColumn(shields, x, z)) {
                     for (int y = center.getY() - 6; y <= center.getY() + 3; y++) {
                        if (level.getBlockState(pos.set(x, y, z)).getFluidState().is(FluidTags.LAVA)) {
                           BlockState above = level.getBlockState(pos.set(x, y + 1, z));
                           if (above.getFluidState().isEmpty() && (above.isAir() || above.canBeReplaced())) {
                              WorldUtil.setBlockState(level, pos.set(x, y, z), Blocks.COBBLESTONE.defaultBlockState());
                              sealed++;
                           }
                        }
                     }
                  }
               }
            }

            if (sealed > 0) {
               ColonyAutopilot.LOGGER
                  .info(
                     "[{}] capped {} lava blocks around the death spot at {} — that pool takes nobody else",
                     new Object[]{colony.getName(), sealed, center.toShortString()}
                  );
            }
         }
      }
   }

   private static boolean secondStrike(Map<ColonyId, List<BlockPos>> ledger, IColony colony, BlockPos where) {
      List<BlockPos> priors = ledger.computeIfAbsent(ColonyAutopilot.colonyKey(colony), k -> new ArrayList<>());
      boolean samePool = priors.stream().anyMatch(prior -> prior.distSqr(where) <= 1024.0);
      priors.add(where.immutable());
      if (priors.size() > 10) {
         priors.remove(0);
      }

      return samePool;
   }

   private static boolean nearFisherWater(IColony colony, BlockPos where) {
      for (IBuilding building : colony.getServerBuildingManager().getBuildings().values()) {
         if (building.getBuildingType().getBuildingBlock() == ModBlocks.blockHutFisherman
            && building.getBuildingLevel() > 0
            && building.getPosition().distSqr(where) <= 4096.0) {
            return true;
         }
      }

      return false;
   }

   private static void padLanding(ServerLevel level, IColony colony, BlockPos center) {
      if (!AutopilotConfig.live(colony, AutopilotConfig.TERRAFORM_ENABLED)) {
         ColonyAutopilot.LOGGER.debug("[{}] fall at {} not padded — terraforming is disabled", colony.getName(), center.toShortString());
      } else if (!WorldUtil.isChunkLoaded(level, center.getX() >> 4, center.getZ() >> 4)) {
         ColonyAutopilot.LOGGER.info("[{}] could not pad the fall at {} — its chunk is not loaded", colony.getName(), center.toShortString());
      } else {
         List<SiteSelector.Footprint> shields = untouchableGround(colony);
         if (shieldedColumn(shields, center.getX(), center.getZ())) {
            ColonyAutopilot.LOGGER
               .info("[{}] fall at {} not padded — inside a building's grounds or a protected zone", colony.getName(), center.toShortString());
         } else {
            int padded = 0;
            int hayed = 0;
            MutableBlockPos pos = new MutableBlockPos();

            for (int x = -1; x <= 1; x++) {
               for (int z = -1; z <= 1; z++) {
                  if (!shieldedColumn(shields, center.getX() + x, center.getZ() + z)
                     && WorldUtil.isChunkLoaded(level, center.getX() + x >> 4, center.getZ() + z >> 4)) {
                     for (int y = 0; y >= -3; y--) {
                        pos.set(center.getX() + x, center.getY() + y, center.getZ() + z);
                        BlockState floor = level.getBlockState(pos);
                        if (floor.isSolidRender(level, pos)) {
                           if (floor.is(Blocks.HAY_BLOCK)) {
                              hayed++;
                              break;
                           }

                           BlockState above = level.getBlockState(pos.move(Direction.UP));
                           if (above.isAir() || above.canBeReplaced() && above.getFluidState().isEmpty()) {
                              WorldUtil.setBlockState(level, pos, Blocks.HAY_BLOCK.defaultBlockState());
                              padded++;
                           }
                           break;
                        }
                     }
                  }
               }
            }

            if (padded == 0 && hayed > 0) {
               ColonyAutopilot.LOGGER.info("[{}] a fall death at {} — the landing is padded already", colony.getName(), center.toShortString());
            } else {
               if (padded == 0) {
                  for (int y = 0; y >= -1; y--) {
                     pos.set(center.getX(), center.getY() + y, center.getZ());
                     BlockState state = level.getBlockState(pos);
                     if (state.isAir() || state.canBeReplaced() && state.getFluidState().isEmpty()) {
                        WorldUtil.setBlockState(level, pos, Blocks.HAY_BLOCK.defaultBlockState());
                        padded++;
                     }
                  }

                  if (padded > 0) {
                     ColonyAutopilot.LOGGER
                        .info("[{}] a fall death at {} — no floor to pad, so hay plugs the crack itself", colony.getName(), center.toShortString());
                  }
               } else {
                  ColonyAutopilot.LOGGER
                     .info(
                        "[{}] a fall death — padded the landing at {} with {} hay bales so the next worker survives",
                        new Object[]{colony.getName(), center.toShortString(), padded}
                     );
               }

               if (padded == 0) {
                  for (int y = 1; y <= 3 && padded == 0; y++) {
                     for (int x = -1; x <= 1 && padded == 0; x++) {
                        for (int z = -1; z <= 1 && padded == 0; z++) {
                           if (!shieldedColumn(shields, center.getX() + x, center.getZ() + z)
                              && WorldUtil.isChunkLoaded(level, center.getX() + x >> 4, center.getZ() + z >> 4)) {
                              BlockPos cell = new BlockPos(center.getX() + x, center.getY() + y, center.getZ() + z);
                              BlockState state = level.getBlockState(cell);
                              if ((state.isAir() || state.canBeReplaced() && state.getFluidState().isEmpty())
                                 && level.getBlockState(cell.below()).isSolidRender(level, cell.below())) {
                                 WorldUtil.setBlockState(level, cell, Blocks.HAY_BLOCK.defaultBlockState());
                                 padded++;
                                 ColonyAutopilot.LOGGER
                                    .info(
                                       "[{}] a fall death at {} — the body lay embedded, so hay tops the ground above it",
                                       colony.getName(),
                                       center.toShortString()
                                    );
                              }
                           }
                        }
                     }
                  }
               }

               if (padded == 0) {
                  ColonyAutopilot.LOGGER
                     .warn(
                        "[{}] could not pad the fall at {} — solid or fluid in every fillable cell around the body", colony.getName(), center.toShortString()
                     );
               }
            }
         }
      }
   }

   private void fillDeadlyDrop(ServerLevel level, IColony colony, BlockPos center) {
      if (!AutopilotConfig.live(colony, AutopilotConfig.TERRAFORM_ENABLED)) {
         ColonyAutopilot.LOGGER.debug("[{}] the twice-deadly drop at {} stays — terraforming is disabled", colony.getName(), center.toShortString());
      } else {
         int radius = 4;
         if (WorldUtil.isChunkLoaded(level, center.getX() - 4 >> 4, center.getZ() - 4 >> 4)
            && WorldUtil.isChunkLoaded(level, center.getX() + 4 >> 4, center.getZ() - 4 >> 4)
            && WorldUtil.isChunkLoaded(level, center.getX() - 4 >> 4, center.getZ() + 4 >> 4)
            && WorldUtil.isChunkLoaded(level, center.getX() + 4 >> 4, center.getZ() + 4 >> 4)) {
            List<SiteSelector.Footprint> plots = untouchableGround(colony);
            Integer rim = null;
            MutableBlockPos pos = new MutableBlockPos();

            for (int x = center.getX() - 4; x <= center.getX() + 4; x++) {
               for (int z = center.getZ() - 4; z <= center.getZ() + 4; z++) {
                  if (x == center.getX() - 4 || x == center.getX() + 4 || z == center.getZ() - 4 || z == center.getZ() + 4) {
                     for (int y = center.getY() + 6; y >= center.getY() - 8; y--) {
                        if (level.getBlockState(pos.set(x, y, z)).isSolidRender(level, pos)) {
                           rim = rim == null ? y : Math.min(rim, y);
                           break;
                        }
                     }
                  }
               }
            }

            if (rim != null && rim > center.getY() - 8) {
               boolean fisherWater = nearFisherWater(colony, center);
               int leftForFisher = 0;
               int filled = 0;

               for (int x = center.getX() - 4; x <= center.getX() + 4; x++) {
                  label116:
                  for (int z = center.getZ() - 4; z <= center.getZ() + 4; z++) {
                     for (SiteSelector.Footprint plot : plots) {
                        if (x >= plot.minX() && x <= plot.maxX() && z >= plot.minZ() && z <= plot.maxZ()) {
                           continue label116;
                        }
                     }

                     for (int y = rim; fisherWater && y >= center.getY() - 8; y--) {
                        if (level.getBlockState(pos.set(x, y, z)).getFluidState().is(FluidTags.WATER)) {
                           leftForFisher++;
                           continue label116;
                        }
                     }

                     for (int y = rim; y >= center.getY() - 8; y--) {
                        BlockState state = level.getBlockState(pos.set(x, y, z));
                        if (state.isSolidRender(level, pos)) {
                           break;
                        }

                        if (state.isAir() || state.canBeReplaced() || !state.getFluidState().isEmpty()) {
                           WorldUtil.setBlockState(level, pos.set(x, y, z), Blocks.DIRT.defaultBlockState());
                           filled++;
                        }
                     }
                  }
               }

               if (filled > 0) {
                  ColonyAutopilot.LOGGER
                     .info(
                        "[{}] a second fall death at {} — filled the drop with {} blocks up to the surrounding grade; that crack takes nobody else",
                        new Object[]{colony.getName(), center.toShortString(), filled}
                     );
               } else {
                  ColonyAutopilot.LOGGER
                     .warn(
                        leftForFisher > 0
                           ? "[{}] the twice-deadly drop at {} could not be filled — its open columns hold water beside the fisher's hut (left whole for him) or belong to a building's plot"
                           : "[{}] the twice-deadly drop at {} could not be filled — every open column there belongs to a building's plot",
                        colony.getName(),
                        center.toShortString()
                     );
               }
            } else {
               ColonyAutopilot.LOGGER
                  .info("[{}] could not fill the twice-deadly drop at {} — no solid rim reads around it", colony.getName(), center.toShortString());
            }
         } else {
            ColonyAutopilot.LOGGER
               .info("[{}] could not fill the twice-deadly drop at {} — its ground is not fully loaded", colony.getName(), center.toShortString());
         }
      }
   }

   private static void drainFluidBody(ServerLevel level, IColony colony, BlockPos center, boolean lava) {
      if (AutopilotConfig.live(colony, AutopilotConfig.TERRAFORM_ENABLED)) {
         TagKey<Fluid> fluidTag = lava ? FluidTags.LAVA : FluidTags.WATER;
         int cap = lava ? 4096 : 600;
         ArrayDeque<BlockPos> frontier = new ArrayDeque<>();
         Set<BlockPos> body = new HashSet<>();
         boolean unseen = false;
         MutableBlockPos probe = new MutableBlockPos();

         for (int x = -3; x <= 3; x++) {
            for (int y = -3; y <= 3; y++) {
               for (int z = -3; z <= 3; z++) {
                  probe.set(center.getX() + x, center.getY() + y, center.getZ() + z);
                  if (WorldUtil.isChunkLoaded(level, probe.getX() >> 4, probe.getZ() >> 4) && level.getBlockState(probe).getFluidState().is(fluidTag)) {
                     BlockPos seed = probe.immutable();
                     if (body.add(seed)) {
                        frontier.add(seed);
                     }
                  }
               }
            }
         }

         if (body.isEmpty()) {
            if (lava) {
               sealLavaAround(level, colony, center);
            }
         } else {
            boolean bounded = true;

            while (!frontier.isEmpty()) {
               if (body.size() > cap) {
                  bounded = false;
                  break;
               }

               BlockPos pos = frontier.poll();

               for (Direction direction : Direction.values()) {
                  BlockPos next = pos.relative(direction);
                  if (!body.contains(next)) {
                     if (!WorldUtil.isChunkLoaded(level, next.getX() >> 4, next.getZ() >> 4)) {
                        unseen = true;
                     } else if (level.getBlockState(next).getFluidState().is(fluidTag)) {
                        body.add(next);
                        frontier.add(next);
                     }
                  }
               }
            }

            bounded &= !unseen;
            if (!bounded && !lava) {
               ColonyAutopilot.LOGGER
                  .info(
                     "[{}] the water at {} is part of a body too large to drain, or one that runs on into unloaded ground — leaving it (partial drains just flow back)",
                     colony.getName(),
                     center.toShortString()
                  );
            } else {
               List<SiteSelector.Footprint> shields = untouchableGround(colony);

               for (BlockPos pos : body) {
                  if (shieldedColumn(shields, pos.getX(), pos.getZ())) {
                     ColonyAutopilot.LOGGER
                        .info(
                           "[{}] the {} at {} reaches into a building's grounds or a protected zone — left alone",
                           new Object[]{colony.getName(), lava ? "lava" : "water", center.toShortString()}
                        );
                     return;
                  }
               }

               int cleared = 0;

               for (BlockPos pos : body) {
                  BlockState state = level.getBlockState(pos);
                  if (state.hasProperty(BlockStateProperties.WATERLOGGED) && (Boolean)state.getValue(BlockStateProperties.WATERLOGGED)) {
                     WorldUtil.setBlockState(level, pos, (BlockState)state.setValue(BlockStateProperties.WATERLOGGED, false));
                  } else {
                     WorldUtil.setBlockState(level, pos, bounded ? Blocks.AIR.defaultBlockState() : Blocks.COBBLESTONE.defaultBlockState());
                  }

                  cleared++;
               }

               ColonyAutopilot.LOGGER
                  .info(
                     "[{}] a second death in the same {} — {} {} blocks at {}{}",
                     new Object[]{
                        colony.getName(),
                        lava ? "lava pool" : "water",
                        bounded ? "cleared away" : "turned to stone",
                        cleared,
                        center.toShortString(),
                        bounded ? "" : " (body too large, or not all of it loaded, to remove safely — stone cannot creep back)"
                     }
                  );
            }
         }
      }
   }

   @SubscribeEvent
   public void onServerStarted(ServerStartedEvent event) {
      this.planning.clear();
      this.plan = List.copyOf(GrowthPlanLoader.loadOrCreateDefault());
      this.gravesPlan = this.plan.isEmpty() ? this.plan : GrowthPlanLoader.withGraveyard(this.plan);
      this.gravesPlan = List.copyOf(this.gravesPlan);
      this.pendingRoadReconnects.clear();
      this.lastPlacement.clear();
      this.pendingSince.clear();
      this.materialPlacements.clear();
      this.reservedPlots.clear();
      this.blockedUntil.clear();
      this.lastGateLogged.clear();
      this.housingHoldLogged.clear();
      this.unavailableHuts.clear();
      this.observedDefaultStyles.clear();
      this.plotBlockedUntil.clear();
      this.plotFailStrikes.clear();
      this.fullParks.clear();
      this.builderRescue.clear();
      this.rescueFrontier.clear();
      this.coldPadTries.clear();
      this.designPaths.clear();
      this.universityWidened.clear();
      this.lastTerraform.clear();
      this.terraformAnchors.clear();
      this.stairRefused.clear();
      this.stairLonger.clear();
      this.walkRefused.clear();
      this.rescueRefusedAt.clear();
      this.reconnectLater.clear();
      this.requeuedAt.clear();
      this.deadRoads.clear();
      this.liftedRoads.clear();
      this.relaidAt.clear();
      this.lastBreak.clear();
      this.researchLockLogged.clear();
      this.roadLedger.clear();
      this.roadsLoaded.clear();
      this.bootSwept.clear();
      this.bootDelay.clear();
      this.bootPass.clear();
      this.bootChanged.clear();
      this.pondTended.clear();
      FishingPond.clearThawScans();
      PlantationFields.clearDesigns();
      this.ravineChecked.clear();
      this.roadsAwaitingGrade.clear();
      this.groundsSweeps.clear();
      this.ravineSurveys.clear();
      this.jobWatch.clear();
      this.lavaDeathSpots.clear();
      this.drownDeathSpots.clear();
      this.fallDeathSpots.clear();
      this.lastGuardBalance.clear();
      this.guardTowersSeen.clear();
      this.graveyardShellWarned.clear();
      this.barracksForDruidsAt.clear();
      anticipationConversion.clear();
      BuilderCap.clear();
      this.townHallAproned.clear();
      this.offsetLearning.clear();
      this.offsetMisses.clear();
      ColonySettings.invalidateAll();
   }

   @SubscribeEvent
   public void onServerStopping(ServerStoppingEvent event) {
      this.planning.clear();
      GrowthProfiles.stopping();

      try {
         if (AutopilotConfig.SPEC.isLoaded()) {
            for (IColony colony : IColonyManager.getInstance().getAllColonies()) {
               if (!this.guardStaffingLive(colony)) {
                  releaseHeldGuardPosts(colony);
               }
            }
         }
      } catch (RuntimeException e) {
         ColonyAutopilot.LOGGER.warn("Handing the guard posts back at shutdown failed", e);
      }

      this.pendingRoadReconnects.clear();
      this.reconnectLater.clear();
      this.apronOwed.clear();
      this.groundsSweeps.clear();
      this.ravineSurveys.clear();
   }

   @SubscribeEvent
   public void onServerTick(Post event) {
      if (!AutopilotConfig.masterOn()) {
         if (++this.tickCounter >= 200) {
            this.tickCounter = 0;
            releaseHeldGuardPosts();
         }
      } else {
         if (!this.pendingRoadReconnects.isEmpty()) {
            try (ColonyJobTrace.Job trace = ColonyJobTrace.begin("road maintenance")) {
               this.drainRoadReconnects();
            }
         }

         if (!this.groundsSweeps.isEmpty()) {
            this.groundsSweeps.entrySet().removeIf(entry -> !AutopilotConfig.get(entry.getValue().colony, AutopilotConfig.TERRAFORM_ENABLED));
         }

         if (!this.groundsSweeps.isEmpty()) {
            Iterator<Entry<ColonyId, VillageGrounds.Sweep>> sweeps = this.groundsSweeps.entrySet().iterator();

            while (sweeps.hasNext()) {
               try (ColonyJobTrace.Job trace = ColonyJobTrace.begin("grounds improvement")) {
                  if (VillageGrounds.drain(sweeps.next().getValue())) {
                     sweeps.remove();
                  }
               } catch (Exception e) {
                  sweeps.remove();
                  ColonyAutopilot.LOGGER.warn("Village grounds sweep failed", e);
               }
            }
         }

         if (!this.ravineSurveys.isEmpty()) {
            this.ravineSurveys.entrySet().removeIf(entry -> !AutopilotConfig.get(entry.getValue().colony, AutopilotConfig.TERRAFORM_ENABLED));
         }

         if (!this.ravineSurveys.isEmpty()) {
            Iterator<Entry<ColonyId, GrowthDirector.RavineSurvey>> surveys = this.ravineSurveys.entrySet().iterator();

            while (surveys.hasNext()) {
               try (ColonyJobTrace.Job trace = ColonyJobTrace.begin("terrain scan")) {
                  if (this.drainRavineSurvey(surveys.next().getValue())) {
                     surveys.remove();
                  }
               } catch (Exception e) {
                  surveys.remove();
                  ColonyAutopilot.LOGGER.warn("The ravine survey failed", e);
               }
            }
         }

         for (IColony colony : this.rota.take(event.getServer())) {
            if (colony.getWorld() instanceof ServerLevel level && HutKitReturns.waiting(colony, level) > 0) {
               HutKitReturns.reconcile(colony, level, null, null);
            }

            if ((AdaptiveDevelopment.enabled(colony) || !this.planFor(colony).isEmpty()) && AutopilotConfig.get(colony, AutopilotConfig.GROWTH_ENABLED)) {
               try (ColonyJobTrace.Job trace = ColonyJobTrace.begin("growth and placement")) {
                  this.evaluate(colony);
               } catch (Exception e) {
                  ColonyAutopilot.LOGGER.warn("Growth evaluation failed for colony {}", colony.getName(), e);
               }
            } else if (this.bootPass.containsKey(ColonyAutopilot.colonyKey(colony))) {
               try {
                  this.continueRoadPasses(colony, ColonyAutopilot.colonyKey(colony));
               } catch (Exception e) {
                  ColonyAutopilot.LOGGER.warn("The road passes failed for colony {}", colony.getName(), e);
               }
            }
         }

         if (++this.tickCounter >= 200) {
            this.tickCounter = 0;
            this.rota.fill(event.getServer());
            if (this.pendingRoadReconnects.isEmpty() && !this.reconnectLater.isEmpty()) {
               this.pendingRoadReconnects.addAll(this.reconnectLater);
               this.reconnectLater.clear();
            }

            for (IColony colony : IColonyManager.getInstance().getAllColonies()) {
               if (!this.guardStaffingLive(colony)) {
                  releaseHeldGuardPosts(colony);
               }
            }

            Set<ColonyId> live = new HashSet<>();

            for (IColony colony : IColonyManager.getInstance().getAllColonies()) {
               live.add(ColonyAutopilot.colonyKey(colony));
               if (colony.getWorld() instanceof ServerLevel level) {
                  try {
                     Decorator.recordPlacedDecorations(level, colony);
                  } catch (Exception e) {
                     ColonyAutopilot.LOGGER.warn("Reading the placed decorations of colony {} failed", colony.getName(), e);
                  }
               }
            }

            this.pruneColonyState(live, event.getServer());
         }
      }
   }

   private void pruneColonyState(Set<ColonyId> live, MinecraftServer server) {
      this.observedDefaultStyles.keySet().retainAll(live);
      this.materialPlacements.keySet().retainAll(live);
      ColonyAutopilot.retainColonies(
         live,
         this.lastPlacement,
         this.pendingSince,
         this.reservedPlots,
         this.blockedUntil,
         this.lastGateLogged,
         this.housingHoldLogged,
         this.unavailableHuts,
         this.plotBlockedUntil,
         this.plotFailStrikes,
         this.fullParks,
         this.builderRescue,
         this.rescueFrontier,
         this.coldPadTries,
         this.universityWidened,
         this.lastTerraform,
         this.terraformAnchors,
         this.stairRefused,
         this.stairLonger,
         this.walkRefused,
         this.rescueRefusedAt,
         this.requeuedAt,
         this.deadRoads,
         this.lastBreak,
         this.researchLockLogged,
         this.roadLedger,
         this.pondTended,
         this.ravineChecked,
         this.roadsAwaitingGrade,
         this.groundsSweeps,
         this.ravineSurveys,
         this.jobWatch.state(),
         this.lavaDeathSpots,
         this.drownDeathSpots,
         this.fallDeathSpots,
         this.lastGuardBalance,
         this.guardTowersSeen,
         this.graveyardShellWarned,
         this.barracksForDruidsAt,
         anticipationConversion,
         BuilderCap.placementWantedAt,
         BuilderCap.placementAdmittedAt,
         BuilderCap.placementHeld,
         BuilderCap.upgradeHeld,
         BuilderCap.quotaWaivedLogged
      );
      this.bootSwept.retainAll(live);
      this.bootDelay.keySet().retainAll(live);
      this.bootPass.keySet().retainAll(live);
      this.bootChanged.retainAll(live);
      this.liftedRoads.retainAll(live);
      this.relaidAt.keySet().retainAll(live);
      this.roadsLoaded.retainAll(live);
      this.townHallAproned.keySet().retainAll(live);

      for (ServerLevel level : server.getAllLevels()) {
         Set<Integer> ids = new HashSet<>();
         ColonyGrounds grounds = ColonyGrounds.get(level);

         for (IColony colony : IColonyManager.getInstance().getColonies(level)) {
            if (live.contains(ColonyAutopilot.colonyKey(colony))) {
               ids.add(colony.getID());
               Set<Long> anchors = new HashSet<>();

               for (BlockPos anchor : colony.getServerBuildingManager().getBuildings().keySet()) {
                  anchors.add(anchor.asLong());
               }

               grounds.retainAnchors(colony.getID(), anchors);
               Set<Long> scarecrows = new HashSet<>();

               for (IBuildingExtension extension : colony.getServerBuildingManager()
                  .getBuildingExtensions(ext -> ext.getBuildingExtensionType().equals(BuildingExtensionRegistries.farmField.get()))) {
                  scarecrows.add(extension.getPosition().asLong());
               }

               grounds.retainFields(colony.getID(), scarecrows);
            }
         }

         grounds.retain(ids);
         ProtectedZones.get(level).retain(ids);
      }
   }

   private void onColonyDeleted(ColonyDeletedModEvent event) {
      IColony colony = event.getColony();
      if (colony != null && colony.getWorld() instanceof ServerLevel level) {
         ColonyGrounds.get(level).forget(colony.getID());
         HutKitReturns.colonyRemoved(colony);
         ProtectedZones.get(level).forget(colony.getID());
         DistrictDesignations.forget(level, colony.getID());
         GrowthProfiles.forget(colony);
         ColonySettings.invalidate(colony);
         this.planning.forget(ColonyAutopilot.colonyKey(colony));
         PlanningGraph.remove(level, colony.getID());
         Treasury.forget(colony);
         Milestones.forget(colony);
         this.pendingRoadReconnects.removeIf(building -> building.getColony() == colony);
         HashSet var7 = new HashSet();

         for (IColony other : IColonyManager.getInstance().getAllColonies()) {
            if (other != colony) {
               var7.add(ColonyAutopilot.colonyKey(other));
            }
         }

         this.pruneColonyState(var7, level.getServer());
      }
   }

   private void evaluate(IColony colony) {
      if (colony.getWorld() instanceof ServerLevel level) {
         this.refreshDefaultStyle(colony);
         this.staffGuardPosts(colony);
         if (level.isLoaded(colony.getCenter())) {
            long now = level.getGameTime();
            ColonyId key = ColonyAutopilot.colonyKey(colony);
            IBuilding hall = (IBuilding)colony.getServerBuildingManager().getTownHall();
            if (AutopilotConfig.get(colony, AutopilotConfig.TERRAFORM_ENABLED) && hall != null && !hall.getPosition().equals(this.townHallAproned.get(key))) {
               ColonyGrounds grounds = ColonyGrounds.get(level);
               if (grounds.isApronDone(colony.getID(), hall.getPosition())) {
                  this.townHallAproned.put(key, hall.getPosition());
               } else if (hall.getBuildingLevel() > 0) {
                  if (!grounds.hasAnchorOffset(colony.getID(), hall.getPosition())) {
                     this.learnAnchorOffset(colony, level, hall);
                  } else {
                     this.townHallAproned.put(key, hall.getPosition());
                     List<SiteSelector.Footprint> others = new ArrayList<>(this.sacredGround(colony, null, hall.getID()));

                     for (IBuilding other : colony.getServerBuildingManager().getBuildings().values()) {
                        if (other != hall) {
                           others.add(SiteSelector.boxOf(other));
                        }
                     }

                     int ground = hall.getPosition().getY() - grounds.anchorOffset(colony.getID(), hall.getPosition(), 1);
                     VillageGrounds.SkirtResult skirt = VillageGrounds.smoothSkirt(
                        level, SiteSelector.boxOf(hall), ground, skirtKeepOut(level, colony, SiteSelector.boxOf(hall), others), this.roadBand(colony, level)
                     );
                     boolean converged = skirt.complete() && skirt.graded() == 0;
                     if (converged) {
                        grounds.markApronDone(colony.getID(), hall.getPosition());
                     }

                     if (skirt.total() > 0) {
                        ColonyAutopilot.LOGGER
                           .info(
                              "[{}] smoothed {} blocks around the town hall's plot ({} graded, {} re-grassed) — the founder's own hut gets its apron too{}",
                              new Object[]{
                                 colony.getName(), skirt.total(), skirt.graded(), skirt.recapped(), converged ? "; at grade now, that was the last pass" : ""
                              }
                           );
                     }
                  }
               }
            }

            Map<BlockPos, List<BlockPos>> ledger = this.roadsOf(colony, level);
            if (!ledger.isEmpty()) {
               Map<BlockPos, List<BlockPos>> orphaned = new HashMap<>();
               Iterator<Entry<BlockPos, List<BlockPos>>> doors = ledger.entrySet().iterator();

               while (doors.hasNext()) {
                  Entry<BlockPos, List<BlockPos>> entry = doors.next();
                  if (colony.getServerBuildingManager().getBuilding(entry.getKey()) == null) {
                     orphaned.put(entry.getKey(), entry.getValue());
                     doors.remove();
                  }
               }

               if (!orphaned.isEmpty()) {
                  Set<Long> liveBlocks = new HashSet<>();

                  for (List<BlockPos> road : ledger.values()) {
                     for (BlockPos block : road) {
                        liveBlocks.add(block.asLong());
                     }
                  }

                  boolean lifted = false;

                  for (Entry<BlockPos, List<BlockPos>> gone : orphaned.entrySet()) {
                     List<BlockPos> left = VillagePaths.erase(level, colony, gone.getValue(), liveBlocks, Set.of());
                     lifted |= left.size() != gone.getValue().size();
                     Set<BlockPos> stillStanding = new HashSet<>(left);
                     List<BlockPos> erased = new ArrayList<>();

                     for (BlockPos block : gone.getValue()) {
                        if (!liveBlocks.contains(block.asLong()) && !stillStanding.contains(block)) {
                           erased.add(block);
                        }
                     }

                     this.requeueDependents(colony, ledger, gone.getKey(), erased);
                     if (left.isEmpty()) {
                        ColonyAutopilot.LOGGER
                           .info("[{}] the building at {} is gone — its road was lifted neatly", colony.getName(), gone.getKey().toShortString());
                     } else {
                        ledger.put(gone.getKey(), left);
                     }
                  }

                  if (lifted) {
                     this.bootChanged.add(key);
                     this.saveRoads(colony, level);
                  }
               }
            }

            this.balanceGuardComposition(colony, level);
            Long persistedRound = ColonyGrounds.get(level).lastDailyRound(colony.getID());
            if (persistedRound != null) {
               this.ravineChecked.putIfAbsent(key, persistedRound);
               this.pondTended.putIfAbsent(key, persistedRound);
            }

            Long ravined = this.ravineChecked.get(key);
            if (ravined == null || now - ravined >= 24000L) {
               this.ravineChecked.put(key, now);

               try {
                  this.surveyRavines(colony, level);
               } catch (Exception e) {
                  ColonyAutopilot.LOGGER.warn("[{}] the ravine survey failed", colony.getName(), e);
               }
            }

            Long tended = this.pondTended.get(key);
            if (tended == null || now - tended >= 24000L) {
               this.pondTended.put(key, now);
               ColonyGrounds.get(level).setLastDailyRound(colony.getID(), now);
               long arrows = 0L;
               long visitors = 0L;

               for (IBuilding building : colony.getServerBuildingManager().getBuildings().values()) {
                  Block hut = building.getBuildingType().getBuildingBlock();
                  if (hut == ModBlocks.blockHutArchery || hut == ModBlocks.blockHutTavern) {
                     BuildingStatisticsModule stats = (BuildingStatisticsModule)building.getModule(BuildingStatisticsModule.class);
                     if (stats != null) {
                        if (hut == ModBlocks.blockHutArchery) {
                           arrows += stats.getBuildingStatisticsManager().getStatTotal("arrows_fired");
                        } else {
                           visitors += stats.getBuildingStatisticsManager().getStatTotal("new_visitors");
                        }
                     }
                  }
               }

               ColonyAutopilot.LOGGER
                  .info(
                     "[{}] day report: {} of {} citizens, {} job slots, {} open work orders, {} arrows fired in training, {} visitors greeted, {} items paid from the treasury",
                     new Object[]{
                        colony.getName(),
                        colony.getCitizenManager().getCurrentCitizenCount(),
                        colony.getCitizenManager().getMaxCitizens(),
                        totalJobSlots(colony),
                        colony.getWorkManager().getWorkOrders().size(),
                        arrows,
                        visitors,
                        Treasury.takeSpentToday(colony)
                     }
                  );
               if (roadsDelegated(colony) && AutopilotConfig.get(colony, AutopilotConfig.BUILD_PATHS) && !this.liftedRoads.contains(key)) {
                  this.requeueOrphanRoads(colony, level);
                  this.requeueDeadRoads(colony, level);
               }

               for (IBuilding building : colony.getServerBuildingManager().getBuildings().values()) {
                  if (building.getBuildingLevel() == 0
                     && building.getBuildingType().getBuildingBlock() == ModBlocks.blockHutGraveyard
                     && AutopilotConfig.live(colony, AutopilotConfig.NO_GRAVES)
                     && this.graveyardShellWarned.computeIfAbsent(key, k -> new HashSet<>()).add(building.getPosition())) {
                     ColonyAutopilot.LOGGER
                        .warn(
                           "[{}] a never-to-be-built graveyard shell from an older plan reserves its plot at {} — remove the hut block by hand to reclaim the ground (needs eyes)",
                           colony.getName(),
                           building.getPosition().toShortString()
                        );
                  }

                  if (building.getBuildingLevel() > 0 && WorldUtil.isChunkLoaded(level, building.getPosition().getX() >> 4, building.getPosition().getZ() >> 4)
                     )
                   {
                     try {
                        if (AutopilotConfig.get(colony, AutopilotConfig.STARTER_ANIMALS) && Paddocks.keepsAnimals(building)) {
                           Paddocks.ensure(level, colony, building);
                        }

                        if (building instanceof BuildingFarmer || building instanceof BuildingPlantation) {
                           this.outfitWorkplace(building);
                        }

                        if (!ColonyGrounds.get(level).hasAnchorOffset(colony.getID(), building.getPosition())) {
                           this.learnAnchorOffset(colony, level, building);
                        }

                        if (roadsDelegated(colony) && AutopilotConfig.get(colony, AutopilotConfig.BUILD_PATHS)) {
                           Set<Long> ownRoad = new HashSet<>();

                           for (BlockPos block : this.roadsOf(colony, level).getOrDefault(building.getPosition(), List.of())) {
                              ownRoad.add(block.asLong());
                           }

                           clearDoorsteps(level, building, ownRoad);
                        }

                        if (AutopilotConfig.get(colony, AutopilotConfig.GROWTH_KEEP_SETTINGS)) {
                           SettingsKeeper.keep(building);
                        }

                        if (AutopilotConfig.get(colony, AutopilotConfig.JOB_WATCH)) {
                           this.jobWatch.tend(colony, building);
                        }

                        if (AutopilotConfig.get(colony, AutopilotConfig.ENCHANTER_STATIONS)
                           && building.getBuildingType().getBuildingBlock() == ModBlocks.blockHutEnchanter) {
                           this.tendEnchanterStations(colony, building);
                        }
                     } catch (Exception e) {
                        ColonyAutopilot.LOGGER.warn("[{}] daily tending failed at the {}", new Object[]{colony.getName(), SiteSelector.plainName(building), e});
                     }
                  }
               }

               try {
                  if (GovernorSettings.permits(colony, StrategicPolicy.Category.EMPLOYMENT)) {
                     promoteTrainee(colony);
                  }
               } catch (Exception e) {
                  ColonyAutopilot.LOGGER.warn("[{}] the trainee promotion round failed", colony.getName(), e);
               }

               if (AutopilotConfig.get(colony, AutopilotConfig.TERRAFORM_ENABLED) && !this.groundsSweeps.containsKey(key)) {
                  VillageGrounds.Sweep sweep = VillageGrounds.plan(colony, this.sacredGround(colony));
                  if (sweep != null) {
                     this.groundsSweeps.put(key, sweep);
                  }
               }
            }

            if (!this.bootSwept.contains(key)) {
               if (this.bootDelay.merge(key, 1, Integer::sum) >= 4) {
                  this.bootSwept.add(key);
                  this.bootDelay.remove(key);
                  this.liftedRoads.remove(key);
                  this.roadsOf(colony, level);
                  this.queueRoads(colony);
                  this.bootPass.put(key, 1);
               }
            } else {
               this.continueRoadPasses(colony, key);
            }

            Long pending = this.pendingSince.get(key);
            if (pending == null || now - pending >= 2400L) {
               this.pendingSince.remove(key);
               Long blocked = this.blockedUntil.get(key);
               if (blocked == null || now >= blocked) {
                  Long last = this.lastPlacement.get(key);
                  if (last == null || now - last >= AutopilotConfig.get(colony, AutopilotConfig.PLACEMENT_COOLDOWN_MINUTES) * 1200L) {
                     if (AdaptiveDevelopment.enabled(colony)) {
                        this.placePrerequisite(colony, level);
                     } else {
                        Collection<IBuilding> buildings = colony.getServerBuildingManager().getBuildings().values();
                        int citizens = colony.getCitizenManager().getCurrentCitizenCount();
                        Map<Block, Integer> countByHut = new HashMap<>();
                        Map<Block, Integer> maxLevelByHut = new HashMap<>();
                        int builtCount = 0;
                        int lowestHomeLevel = Integer.MAX_VALUE;
                        int homeBlueprintMax = 0;
                        int homesShallow = 0;

                        for (IBuilding building : buildings) {
                           Block block = building.getBuildingType().getBuildingBlock();
                           countByHut.merge(block, 1, Integer::sum);
                           maxLevelByHut.merge(block, building.getBuildingLevel(), Integer::max);
                           if (block == ModBlocks.blockHutHome) {
                              lowestHomeLevel = Math.min(lowestHomeLevel, building.getBuildingLevel());
                              homeBlueprintMax = Math.max(homeBlueprintMax, building.getMaxBuildingLevel());
                              if (building.getBuildingLevel() <= 1) {
                                 homesShallow++;
                              }
                           }

                           if (building.getBuildingLevel() > 0) {
                              builtCount++;
                           }
                        }

                        int townHallLevel = maxLevelByHut.getOrDefault(ModBlocks.blockHutTownHall, 0);
                        ICitizenManager census = colony.getCitizenManager();
                        boolean bedCapped = census.getMaxCitizens() > 0
                           && citizens >= census.getMaxCitizens()
                           && census.getMaxCitizens() < census.maxCitizensFromResearch();
                        Set<Block> unavailable = this.unavailableHuts.getOrDefault(key, Set.of());
                        Map<Block, Long> plotBlocked = this.plotBlockedUntil.getOrDefault(key, Map.of());
                        List<GrowthDirector.ResolvedStep> walk = this.planFor(colony);
                        GrowthDirector.ResolvedStep openingBuilderStep = this.openingBuilderStep(walk);
                        boolean openingReachable = openingBuilderStep != null
                           && (openingBuilderStep.origin() == null || GrowthProfiles.hold(colony, openingBuilderStep.origin()) == null);

                        for (int i = 0; openingReachable && walk.get(i) != openingBuilderStep; i++) {
                           GrowthDirector.ResolvedStep earlier = walk.get(i);
                           Long earlierRetry = plotBlocked.get(earlier.hut());
                           int earlierStanding = countByHut.getOrDefault(earlier.hut(), 0)
                              + (earlier.hut() == ModBlocks.blockHutGuardTower ? countByHut.getOrDefault(ModBlocks.blockHutBarracks, 0) : 0);
                           openingReachable = earlier.targetLevel() > 0
                              ? maxLevelByHut.getOrDefault(earlier.hut(), 0) >= earlier.targetLevel()
                              : earlier.hut() == ModBlocks.blockHutTownHall
                                 || citizens >= earlier.minCitizens()
                                 || earlierStanding >= earlier.targetCount()
                                 || unavailable.contains(earlier.hut())
                                 || earlierRetry != null && now < earlierRetry
                                 || earlier.hut() == ModBlocks.blockHutGraveyard && AutopilotConfig.live(colony, AutopilotConfig.NO_GRAVES);
                        }

                        Long openingRetry = plotBlocked.get(ModBlocks.blockHutBuilder);
                        boolean openingBuildersDue = openingReachable
                           && AutopilotConfig.get(colony, AutopilotConfig.EXPANSION_ENABLED)
                           && countByHut.getOrDefault(ModBlocks.blockHutBuilder, 0) < openingBuilderStep.targetCount()
                           && countByHut.getOrDefault(ModBlocks.blockHutTownHall, 0) > 0
                           && citizens >= openingBuilderStep.minCitizens()
                           && !unavailable.contains(ModBlocks.blockHutBuilder)
                           && (openingRetry == null || now >= openingRetry)
                           && (citizens < census.getMaxCitizens() || census.getJoblessCitizen() != null)
                           && placementSupplied(colony, ModBlocks.blockHutBuilder);
                        EmergencyDefense.Assessment defense = EmergencyDirector.active(colony, EmergencyDirector.Kind.DEFENSE)
                           ? EmergencyDefense.assess(colony)
                           : null;
                        Long towerRetry = plotBlocked.get(ModBlocks.blockHutGuardTower);
                        if (GovernorSettings.permits(colony, StrategicPolicy.Category.DEFENSE)
                           && !openingBuildersDue
                           && GrowthProfiles.mayLegacyTarget(colony, ModBlocks.blockHutGuardTower)
                           && !unavailable.contains(ModBlocks.blockHutGuardTower)
                           && (towerRetry == null || now >= towerRetry)) {
                           int unguarded = 0;
                           int guardPosts = 0;
                           boolean guardPending = false;

                           for (IBuilding building : buildings) {
                              Block block = building.getBuildingType().getBuildingBlock();
                              if (block == ModBlocks.blockHutGuardTower || block == ModBlocks.blockHutBarracks) {
                                 guardPosts++;
                                 if (building.getBuildingLevel() == 0) {
                                    guardPending = true;
                                    break;
                                 }
                              } else if (!building.isGuardBuildingNear()) {
                                 unguarded++;
                              }
                           }

                           boolean uncoveredEmergency = defense != null
                              && defense.surveyed()
                              && defense.availablePosts() == 0
                              && defense.exposedSites() >= 2
                              && census.getJoblessCitizen() != null
                              && AutopilotConfig.requiresHutItem(colony);
                           if (!guardPending && (uncoveredEmergency || unguarded >= 3 && guardPosts * 5 <= buildings.size())) {
                              Long barracksRetry = plotBlocked.get(ModBlocks.blockHutBarracks);
                              if (GrowthProfiles.mayLegacyTarget(colony, ModBlocks.blockHutBarracks)
                                 && barracksDue(colony, countByHut, unavailable)
                                 && (barracksRetry == null || now >= barracksRetry)
                                 && placementSupplied(colony, ModBlocks.blockHutBarracks)
                                 && BuilderCap.mayPlace(colony, level, ModBlocks.blockHutBarracks)) {
                                 this.beginPlacement(
                                    colony, level, new GrowthDirector.ResolvedStep(ModBlocks.blockHutBarracks, "Barracks", 0, 0), ModBlocks.blockHutBarracks
                                 );
                                 return;
                              }

                              if (countByHut.getOrDefault(ModBlocks.blockHutGuardTower, 0) < AutopilotConfig.get(colony, AutopilotConfig.GUARD_TOWER_CAP)
                                 && placementSupplied(colony, ModBlocks.blockHutGuardTower)
                                 && BuilderCap.mayPlace(colony, level, ModBlocks.blockHutGuardTower)) {
                                 this.beginPlacement(
                                    colony,
                                    level,
                                    new GrowthDirector.ResolvedStep(ModBlocks.blockHutGuardTower, "Guard Tower", 0, 0),
                                    ModBlocks.blockHutGuardTower
                                 );
                                 return;
                              }
                           }
                        }

                        if (AutopilotConfig.get(colony, AutopilotConfig.EXPANSION_ENABLED)) {
                           if (GrowthProfiles.mayLegacyTarget(colony, ModBlocks.blockHutUniversity)
                              && this.earlyUniversityDue(colony)
                              && countByHut.getOrDefault(ModBlocks.blockHutUniversity, 0) == 0
                              && this.prerequisitePlacementHold(colony, level, ModBlocks.blockHutUniversity) == null
                              && ColonyPlanning.unlocked(colony, ModBlocks.blockHutUniversity, 1)
                              && BuilderCap.mayPlace(colony, level, ModBlocks.blockHutUniversity)) {
                              this.beginPlacement(
                                 colony,
                                 level,
                                 new GrowthDirector.ResolvedStep(ModBlocks.blockHutUniversity, "University", 0, 1),
                                 ModBlocks.blockHutUniversity,
                                 true
                              );
                           } else {
                              if (!openingBuildersDue && townHallLevel > 0 && AutopilotConfig.requiresHutItem(colony)) {
                                 for (Block emergencyHut : EmergencyDirector.priorityHuts(colony)) {
                                    if (GrowthProfiles.mayLegacyTarget(colony, emergencyHut)
                                       && countByHut.getOrDefault(emergencyHut, 0) == 0
                                       && !unavailable.contains(emergencyHut)
                                       && now >= plotBlocked.getOrDefault(emergencyHut, 0L)
                                       && ColonyPlanning.unlocked(colony, emergencyHut, 1)
                                       && this.prerequisitePlacementHold(colony, level, emergencyHut) == null) {
                                       this.beginPlacement(
                                          colony, level, new GrowthDirector.ResolvedStep(emergencyHut, emergencyHut.getName().getString(), 0, 1), emergencyHut
                                       );
                                       return;
                                    }
                                 }
                              }

                              if (this.upgrades != null && bedCapped && GrowthProfiles.mayLegacyTarget(colony, ModBlocks.blockHutHome)) {
                                 boolean anyUnbuilt = false;
                                 boolean allStruggling = true;

                                 for (IBuilding building : buildings) {
                                    if (building.getBuildingType().getBuildingBlock() == ModBlocks.blockHutHome && building.getBuildingLevel() == 0) {
                                       anyUnbuilt = true;
                                       if (!this.upgrades.struggling(colony, building.getID())) {
                                          allStruggling = false;
                                          break;
                                       }
                                    }
                                 }

                                 Long homeRetry = plotBlocked.get(ModBlocks.blockHutHome);
                                 if (anyUnbuilt
                                    && allStruggling
                                    && !unavailable.contains(ModBlocks.blockHutHome)
                                    && (homeRetry == null || now >= homeRetry)
                                    && placementSupplied(colony, ModBlocks.blockHutHome)
                                    && BuilderCap.mayPlace(colony, level, ModBlocks.blockHutHome)) {
                                    ColonyAutopilot.LOGGER
                                       .info(
                                          "[{}] every unbuilt residence stands on ground the builders keep refusing — placing a fresh one on better ground",
                                          colony.getName()
                                       );
                                    this.beginPlacement(
                                       colony, level, new GrowthDirector.ResolvedStep(ModBlocks.blockHutHome, "Residence", 0, 0), ModBlocks.blockHutHome
                                    );
                                    return;
                                 }
                              }

                              GrowthDirector.Rescue stranded = this.builderRescue.get(key);
                              boolean builderPending = false;

                              for (IBuilding building : buildings) {
                                 if (building.getBuildingType().getBuildingBlock() == ModBlocks.blockHutBuilder && building.getBuildingLevel() == 0) {
                                    builderPending = true;
                                    break;
                                 }
                              }

                              int builderHuts = countByHut.getOrDefault(ModBlocks.blockHutBuilder, 0);
                              Long builderRetry = plotBlocked.get(ModBlocks.blockHutBuilder);
                              boolean builderPlaceable = GrowthProfiles.mayLegacyTarget(colony, ModBlocks.blockHutBuilder)
                                 && !builderPending
                                 && !unavailable.contains(ModBlocks.blockHutBuilder)
                                 && (builderRetry == null || now >= builderRetry)
                                 && placementSupplied(colony, ModBlocks.blockHutBuilder);
                              IBuilding covering = null;
                              if (stranded != null) {
                                 for (IBuilding building : buildings) {
                                    if (building.getBuildingType().getBuildingBlock() == ModBlocks.blockHutBuilder
                                       && building.getPosition().distSqr(stranded.frontier()) <= 10000.0) {
                                       covering = building;
                                       break;
                                    }
                                 }
                              }

                              if (covering != null) {
                                 this.builderRescue.remove(key);
                                 ColonyAutopilot.LOGGER
                                    .info(
                                       covering.getAllAssignedCitizen().isEmpty()
                                          ? "[{}] the {} waits on the builder's hut at {}, which covers its land but has no crew — it needs a builder, not another hut"
                                          : "[{}] the {} is within reach of the builder's hut at {}, which has its crew again — no other hut needed",
                                       new Object[]{colony.getName(), stranded.stepName(), covering.getPosition().toShortString()}
                                    );
                              } else if (stranded != null && !builderPending && builderHuts >= 12) {
                                 this.builderRescue.remove(key);
                                 ColonyAutopilot.LOGGER
                                    .warn(
                                       "[{}] the frontier outgrew every builder's reach but the village already keeps {} builders' huts — the {} stays parked",
                                       new Object[]{colony.getName(), builderHuts, stranded.stepName()}
                                    );
                              } else if (stranded == null || !builderPlaceable || BuilderCap.mayPlace(colony, level, ModBlocks.blockHutBuilder)) {
                                 if (stranded != null && builderPlaceable) {
                                    ColonyAutopilot.LOGGER
                                       .info(
                                          "[{}] raising builder's hut #{} toward {} — the {} found land beyond every crew's reach",
                                          new Object[]{colony.getName(), builderHuts + 1, stranded.frontier().toShortString(), stranded.stepName()}
                                       );
                                    this.rescueFrontier.put(key, new GrowthDirector.StagedFrontier(stranded.frontier(), now + 2400L));
                                    this.beginPlacement(
                                       colony,
                                       level,
                                       new GrowthDirector.ResolvedStep(ModBlocks.blockHutBuilder, "Builder's Hut", 0, 0),
                                       ModBlocks.blockHutBuilder
                                    );
                                    return;
                                 }

                                 if (stranded == null || !builderPending && !unavailable.contains(ModBlocks.blockHutBuilder)) {
                                    if (builderPlaceable
                                       && builderHuts >= 2
                                       && builderHuts < Math.min(4, 2 + builtCount / 15)
                                       && !EmergencyDirector.deferOptional(colony)
                                       && this.planning.allowsOptionalExpansion(colony, ModBlocks.blockHutBuilder)
                                       && BuilderCap.mayPlace(colony, level, ModBlocks.blockHutBuilder)) {
                                       ColonyAutopilot.LOGGER
                                          .info(
                                             "[{}] raising builder's hut #{} — {} buildings outgrew {} crews",
                                             new Object[]{colony.getName(), builderHuts + 1, builtCount, builderHuts}
                                          );
                                       this.rescueFrontier.remove(key);
                                       this.beginPlacement(
                                          colony,
                                          level,
                                          new GrowthDirector.ResolvedStep(ModBlocks.blockHutBuilder, "Builder's Hut", 0, 0),
                                          ModBlocks.blockHutBuilder
                                       );
                                       return;
                                    }
                                 } else {
                                    this.builderRescue.remove(key);
                                 }
                              }

                              for (GrowthDirector.ResolvedStep planned : this.strategicWalk(colony, walk, openingBuildersDue)) {
                                 GrowthDirector.ResolvedStep step = planned;
                                 Block hutBlock = step.hut();
                                 if (planned.origin() != null) {
                                    if (this.placeProfileStep(colony, level, planned, unavailable, plotBlocked, now)) {
                                       return;
                                    }
                                 } else if (planned.targetLevel() > 0) {
                                    if (maxLevelByHut.getOrDefault(hutBlock, 0) < planned.targetLevel()) {
                                       if (citizens < planned.minCitizens()) {
                                          String gate = planned.name() + "@" + planned.minCitizens();
                                          if (!gate.equals(this.lastGateLogged.put(key, gate))) {
                                             ColonyAutopilot.LOGGER
                                                .info(
                                                   "[{}] growth waiting at {} — needs {} citizens, colony has {}",
                                                   new Object[]{colony.getName(), planned.name(), planned.minCitizens(), citizens}
                                                );
                                          }

                                          this.placeIndependentProfile(colony, level, walk, openingBuildersDue, unavailable, plotBlocked, now);
                                          return;
                                       }

                                       String gate = planned.name() + "@L" + planned.targetLevel();
                                       if (!gate.equals(this.lastGateLogged.put(key, gate))) {
                                          ColonyAutopilot.LOGGER
                                             .info(
                                                "[{}] growth waiting at the {} — it must reach level {} (level {} now) before the village grows further",
                                                new Object[]{colony.getName(), planned.name(), planned.targetLevel(), maxLevelByHut.getOrDefault(hutBlock, 0)}
                                             );
                                       }

                                       if (this.upgrades != null && hutBlock == ModBlocks.blockHutTownHall) {
                                          this.upgrades.driveTownHall(colony, level);
                                       } else if (!openingBuildersDue && this.placePrerequisite(colony, level)) {
                                          return;
                                       }

                                       this.placeIndependentProfile(colony, level, walk, openingBuildersDue, unavailable, plotBlocked, now);
                                       return;
                                    }
                                 } else if (hutBlock == ModBlocks.blockHutTownHall) {
                                    if (countByHut.getOrDefault(ModBlocks.blockHutTownHall, 0) <= 0) {
                                       String gate = "Town Hall@missing";
                                       if (!"Town Hall@missing".equals(this.lastGateLogged.put(key, "Town Hall@missing"))) {
                                          ColonyAutopilot.LOGGER
                                             .info("[{}] growth waits for the player to place the town hall — the plan never places one", colony.getName());
                                       }

                                       return;
                                    }
                                 } else {
                                    boolean towerStep = hutBlock == ModBlocks.blockHutGuardTower;
                                    if (towerStep && barracksDue(colony, countByHut, unavailable)) {
                                       step = new GrowthDirector.ResolvedStep(
                                          ModBlocks.blockHutBarracks, "Barracks", planned.minCitizens(), planned.targetCount()
                                       );
                                       hutBlock = ModBlocks.blockHutBarracks;
                                    }

                                    if (GrowthProfiles.mayAutoTarget(colony, hutBlock)
                                       && !unavailable.contains(hutBlock)
                                       && (hutBlock != ModBlocks.blockHutGraveyard || !AutopilotConfig.live(colony, AutopilotConfig.NO_GRAVES))) {
                                       Long retryAt = plotBlocked.get(hutBlock);
                                       if (retryAt == null || now >= retryAt) {
                                          int standing = countByHut.getOrDefault(planned.hut(), 0)
                                             + (towerStep ? countByHut.getOrDefault(ModBlocks.blockHutBarracks, 0) : 0);
                                          if (standing < planned.targetCount()
                                             && (!EmergencyDirector.deferOptional(colony) || EmergencyDirector.essentialBuilding(hutBlock))
                                             && placementDelegated(colony, hutBlock)) {
                                             if (citizens < step.minCitizens()) {
                                                String gate = step.name() + "@" + step.minCitizens();
                                                if (!gate.equals(this.lastGateLogged.put(key, gate))) {
                                                   ColonyAutopilot.LOGGER
                                                      .info(
                                                         "[{}] growth waiting at {} — needs {} citizens, colony has {}",
                                                         new Object[]{colony.getName(), step.name(), step.minCitizens(), citizens}
                                                      );
                                                }

                                                this.placeIndependentProfile(colony, level, walk, openingBuildersDue, unavailable, plotBlocked, now);
                                                return;
                                             }

                                             if (!ColonyPlanning.unlocked(colony, hutBlock, 1)) {
                                                if (this.researchLockLogged.computeIfAbsent(key, k -> new HashSet<>()).add(hutBlock)) {
                                                   String policyHold = ProviderProgression.buildingHold(colony, hutBlock, 1);
                                                   ColonyAutopilot.LOGGER
                                                      .info(
                                                         "[{}] {} · {}",
                                                         new Object[]{
                                                            colony.getName(), step.name(), policyHold == null ? "awaits university research" : policyHold
                                                         }
                                                      );
                                                }

                                                if (!openingBuildersDue && this.placePrerequisite(colony, level)) {
                                                   return;
                                                }
                                             } else {
                                                Set<Block> lockLogged = this.researchLockLogged.get(key);
                                                if (lockLogged != null) {
                                                   lockLogged.remove(hutBlock);
                                                }

                                                if ((
                                                      hutBlock != ModBlocks.blockHutHome
                                                         || !this.homePlacementHeld(
                                                            colony, key, standing, lowestHomeLevel, homeBlueprintMax, townHallLevel, bedCapped, homesShallow
                                                         )
                                                   )
                                                   && (
                                                      hutBlock == ModBlocks.blockHutHome
                                                         || hutBlock == ModBlocks.blockHutTownHall
                                                         || hutBlock == ModBlocks.blockHutTavern
                                                         || hutBlock == ModBlocks.blockHutUniversity
                                                         || citizens < colony.getCitizenManager().getMaxCitizens()
                                                         || colony.getCitizenManager().getJoblessCitizen() != null
                                                   )
                                                   && placementSupplied(colony, hutBlock)
                                                   && (hutBlock != ModBlocks.blockHutUniversity || universityStaffingHold(colony) == null)
                                                   && WorkplaceFeasibility.placementHold(colony, hutBlock) == null) {
                                                   this.beginPlacement(colony, level, step, hutBlock);
                                                   return;
                                                }
                                             }
                                          }
                                       }
                                    }
                                 }
                              }

                              if (openingBuildersDue || !this.placePrerequisite(colony, level)) {
                                 if (AutopilotConfig.get(colony, AutopilotConfig.ENDLESS_EXPANSION) && !EmergencyDirector.deferOptional(colony)) {
                                    if (AutopilotConfig.get(colony, AutopilotConfig.UPGRADES_BEFORE_EXPANSION)) {
                                       for (IBuilding building : buildings) {
                                          if (building.getBuildingLevel() < building.getMaxBuildingLevel()
                                             && !UpgradeDirector.tornDown(building)
                                             && (
                                                !AutopilotConfig.live(colony, AutopilotConfig.NO_GRAVES)
                                                   || building.getBuildingType().getBuildingBlock() != ModBlocks.blockHutGraveyard
                                             )
                                             && ColonyPlanning.unlocked(colony, building.getBuildingType().getBuildingBlock(), building.getBuildingLevel() + 1)
                                             )
                                           {
                                             return;
                                          }
                                       }
                                    }

                                    if (bedCapped) {
                                       int homes = countByHut.getOrDefault(ModBlocks.blockHutHome, 0);
                                       int towers = countByHut.getOrDefault(ModBlocks.blockHutGuardTower, 0);
                                       boolean needTower = GrowthProfiles.mayLegacyTarget(colony, ModBlocks.blockHutGuardTower)
                                          && homes > 0
                                          && towers * 3 < homes
                                          && towers < AutopilotConfig.get(colony, AutopilotConfig.GUARD_TOWER_CAP)
                                          && colony.getCitizenManager().getJoblessCitizen() != null;
                                       boolean homesAllowed = GrowthProfiles.mayLegacyTarget(colony, ModBlocks.blockHutHome)
                                          && colony.getCitizenManager().getCurrentCitizenCount() < totalJobSlots(colony);
                                       if (needTower
                                          || homesAllowed
                                             && !this.homePlacementHeld(
                                                colony, key, homes, lowestHomeLevel, homeBlueprintMax, townHallLevel, true, homesShallow
                                             )) {
                                          Block next = needTower ? ModBlocks.blockHutGuardTower : ModBlocks.blockHutHome;
                                          Long homeRetryAt = plotBlocked.get(next);
                                          if (!unavailable.contains(next) && (homeRetryAt == null || now >= homeRetryAt) && placementSupplied(colony, next)) {
                                             this.beginPlacement(
                                                colony, level, new GrowthDirector.ResolvedStep(next, needTower ? "Guard Tower" : "Residence", 0, 0), next
                                             );
                                             return;
                                          }
                                       }
                                    }

                                    if (this.upgrades == null || !this.upgrades.anyRepairPending(colony)) {
                                       int targetPerType = 1 + citizens / AutopilotConfig.get(colony, AutopilotConfig.CITIZENS_PER_EXTRA_PRODUCTION);
                                       if (targetPerType >= 2) {
                                          GrowthDirector.ResolvedStep tower = new GrowthDirector.ResolvedStep(ModBlocks.blockHutGuardTower, "Guard Tower", 0, 0);
                                          if (!unavailable.contains(tower.hut())) {
                                             Long retryAt = plotBlocked.get(tower.hut());
                                             if (retryAt == null || now >= retryAt) {
                                                int count = countByHut.getOrDefault(tower.hut(), 0);
                                                if (count > 0
                                                   && count < targetPerType
                                                   && count < AutopilotConfig.get(colony, AutopilotConfig.GUARD_TOWER_CAP)
                                                   && colony.getCitizenManager().getJoblessCitizen() != null
                                                   && this.planning.allowsOptionalExpansion(colony, tower.hut())) {
                                                   this.beginPlacement(colony, level, tower, tower.hut());
                                                }
                                             }
                                          }
                                       }
                                    }
                                 }
                              }
                           }
                        }
                     }
                  }
               }
            }
         }
      }
   }

   private void placeIndependentProfile(
      IColony colony,
      ServerLevel level,
      List<GrowthDirector.ResolvedStep> walk,
      boolean openingBuildersDue,
      Set<Block> unavailable,
      Map<Block, Long> parked,
      long now
   ) {
      if (!openingBuildersDue && !walk.stream().noneMatch(stepx -> stepx.origin() != null)) {
         for (GrowthDirector.ResolvedStep step : walk) {
            if (step.origin() != null && this.placeProfileStep(colony, level, step, unavailable, parked, now)) {
               return;
            }
         }
      }
   }

   private boolean placeProfileStep(
      IColony colony, ServerLevel level, GrowthDirector.ResolvedStep step, Set<Block> unavailable, Map<Block, Long> parked, long now
   ) {
      GrowthProfiles.Objective goal = step.origin();
      Block hut = step.hut();
      if (hut != ModBlocks.blockHutTownHall
         && hut != ModBlocks.blockHutBarracksTower
         && GrowthProfiles.mayAutoTarget(colony, hut)
         && !GrowthProfiles.satisfied(colony, goal)
         && GrowthProfiles.hold(colony, goal) == null
         && (step.targetLevel() <= 0 || GrowthProfiles.standing(colony, goal.hut(), 0, goal.region(), goal.packs()) <= 0)
         && placementDelegated(colony, hut)
         && !unavailable.contains(hut)
         && now >= parked.getOrDefault(hut, 0L)
         && placementSupplied(colony, hut)
         && (hut != ModBlocks.blockHutUniversity || universityStaffingHold(colony) == null)
         && ColonyPlanning.unlocked(colony, hut, 1)
         && (!EmergencyDirector.deferOptional(colony) || EmergencyDirector.essentialBuilding(hut))) {
         this.beginPlacement(colony, level, step, hut);
         return true;
      } else {
         return false;
      }
   }

   private static boolean barracksDue(IColony colony, Map<Block, Integer> countByHut, Set<Block> unavailable) {
      return countByHut.getOrDefault(ModBlocks.blockHutBarracks, 0) <= 0 && !unavailable.contains(ModBlocks.blockHutBarracks)
         ? ColonyPlanning.unlocked(colony, ModBlocks.blockHutBarracks, 1)
         : false;
   }

   private boolean placePrerequisite(IColony colony, ServerLevel level) {
      if (!StrategicGovernor.mayDispatch(colony, StrategicPolicy.Category.PLACEMENT)) {
         return false;
      }

      for (ResearchPlanning.Focus focus : StrategicGovernor.orderFocus(colony, this.planning.current(colony))) {
         if (focus.decision().state() == DependencyResolver.State.ACTION && focus.decision().action() instanceof ResearchPlanning.Place place) {
            Block hut = (Block)BuiltInRegistries.BLOCK.get(place.hut());
            if (placementDelegated(colony, hut)
               && this.prerequisitePlacementHold(colony, level, hut) == null
               && ColonyPlanning.unlocked(colony, hut, 1)
               && BuilderCap.mayPlace(colony, level, hut)) {
               GrowthDirector.ResolvedStep profile = focus.objectiveId() == null ? null : GrowthProfiles.placementStep(colony, hut, focus.objectiveId());
               if (profile != null || GrowthProfiles.mayLegacyTarget(colony, hut)) {
                  ColonyAutopilot.LOGGER.info("[{}] planning {} to advance {}", new Object[]{colony.getName(), hut.getName().getString(), focus.goal()});
                  this.beginPlacement(
                     colony, level, profile == null ? new GrowthDirector.ResolvedStep(hut, hut.getName().getString(), 0, 1) : profile, hut, true
                  );
                  return true;
               }
            }
         }
      }

      return false;
   }

   private static boolean placementSupplied(IColony colony, Block hut) {
      return !(colony.getWorld() instanceof ServerLevel level && instance != null && instance.placementWaiting(colony, level, hut))
         && canObtainHut(colony, hut);
   }

   private void beginPlacement(IColony colony, ServerLevel level, GrowthDirector.ResolvedStep step, Block hutBlock) {
      this.beginPlacement(colony, level, step, hutBlock, false);
   }

    private void beginPlacement(final IColony colony, final ServerLevel level, final ResolvedStep step, final Block hutBlock,
      final boolean prerequisite)
    {
        refreshDefaultStyle(colony);

        final StrategicAction action = GovernorSettings.enabled(colony) || AdaptiveDevelopment.enabled(colony)
          ? StrategicGovernor.placement(colony, hutBlock, step) : null;
        if (action != null && !StrategicGovernor.permits(colony, action)
              || !AutopilotConfig.live(colony, AutopilotConfig.GROWTH_ENABLED) || !ColonyPlanning.unlocked(colony, hutBlock, 1)
              || !canObtainHut(colony, hutBlock))
        {
            return;
        }

        if (placementWaiting(colony, level, hutBlock) || !BuilderCap.mayPlace(colony, level, hutBlock))
        {
            return;
        }
        if (WorkplaceFeasibility.placementHold(colony, hutBlock) != null || !GrowthProfiles.mayPlace(colony, hutBlock, step))
        {
            return;
        }

        final var packs = GrowthProfiles.stylePacks(colony, step);
        final var region = GrowthProfiles.region(step);
        var foundingHall=colony.getServerBuildingManager().getTownHall();
        boolean foundingProject=hutBlock==ModBlocks.blockHutBuilder
            ? colony.getServerBuildingManager().getBuildings().values().stream().noneMatch(BuildingBuilder.class::isInstance)
            : foundingHall!=null && (foundingHall.getBuildingLevel()==0 || HutRecipeProcurement.withoutWarehouse(colony))
                && foundingService(hutBlock);
        if (foundingProject && region == null && step.origin() == null
              && AutopilotConfig.hutProcurement(colony) && hutSupply(colony,hutBlock)==null)
        {
            final String progress=HutRecipeProcurement.review(colony,level,hutBlock);
            if(hutSupply(colony,hutBlock)==null)
            {
                final var previous = materialPlacements.getOrDefault(ColonyAutopilot.colonyKey(colony), Map.of()).get(hutBlock);
                if (previous == null || !previous.reason().equals("Hut item · " + progress))
                {
                    ColonyAutopilot.LOGGER.info("[{}] {} placement waits: {}", colony.getName(), step.name(), progress);
                }
                materialPlacements.computeIfAbsent(ColonyAutopilot.colonyKey(colony), ignored -> new HashMap<>())
                  .put(hutBlock,new MaterialPlacement(level.getGameTime()+40,"Hut item · "+progress,colony.getCenter()));
                return;
            }
        }
        if (!packs.isEmpty() || region != null)
        {
            final var context = new PlacementConstraint(null, region == null ? null : new com.backwards.colonyautopilot.api.AddonApi.Region(
              ResourceLocation.fromNamespaceAndPath(ColonyAutopilot.MOD_ID, "profile"), new BlockPos(region.minX(), level.getMinBuildHeight(), region.minZ()),
              new BlockPos(region.maxX(), level.getMaxBuildHeight() - 1, region.maxZ())), false);
            constrainedPlacement(colony, level, step, hutBlock, action, packs, context,
              () -> GrowthProfiles.mayPlace(colony, hutBlock, step) && packs.equals(GrowthProfiles.stylePacks(colony, step))
                && (action == null || StrategicGovernor.permits(colony, action)), ignored -> {});
            return;
        }

        try
        {
            final ColonyId key = ColonyAutopilot.colonyKey(colony);
            final String packName = colony.getStructurePack();
            final StructurePackMeta pack = ColonyStylePolicy.availablePack(packName);
            if (pack == null)
            {

                final String gate = "pack:" + packName;
                if (!gate.equals(lastGateLogged.put(key, gate)))
                {
                    ColonyAutopilot.LOGGER.warn("[{}] structure pack '{}' is not loaded — growth waits until it is (removed or renamed from the modpack?)", colony.getName(), packName);
                }
                blockedUntil.put(key, level.getGameTime() + 1200);

                BuilderCap.placementAbandoned(colony);
                return;
            }

            pendingSince.put(key, level.getGameTime());

            final String designKey = packName + "|" + BuiltInRegistries.BLOCK.getKey(hutBlock);
            final String known = designPaths.get(designKey);

            final String hutName = hutBlock instanceof AbstractBlockHut<?> hut ? hut.getBlueprintName() : null;
            final String mappedFile = hutName == null || BlueprintMapping.getPathMapping("", hutName) == null
                                        ? null : "/" + BlueprintMapping.getPathMapping("", hutName) + "1.blueprint";
            final List<Design> designs = Collections.synchronizedList(new ArrayList<>());
            final CompletableFuture<Blueprint> future = known != null
              ? StructurePacks.getBlueprintFuture(packName, known, true, level.registryAccess())
              : StructurePacks.findBlueprintFuture(packName, bp -> {
                  final String path = PlacementDesign.levelOnePath(pack, bp, hutBlock);
                  if (path != null)
                  {
                      final String file = bp.getFileName();
                      final boolean invisible = BlueprintTagUtils.getBlueprintTags(bp).getOrDefault(BlockPos.ZERO, List.of()).contains("invisible");
                      designs.add(new Design(invisible, file.equals(hutName + "1") ? 0 : file.startsWith("alt") ? 2 : 1,
                        mappedFile != null && ("/" + path).endsWith(mappedFile), "/" + path, bp));
                  }
                  return false;
              }, level.registryAccess());
            future.whenComplete((found, failure) -> {
                if (failure != null)
                {

                    ColonyAutopilot.LOGGER.warn("[{}] the search of pack '{}' for {} failed", colony.getName(), packName, step.name(), failure);
                }
            });

            ServerFutureProcessor.queueBlueprint(new ServerFutureProcessor.BlueprintProcessingData(future, level, loaded -> {
                pendingSince.remove(key);

                if (!ColonyStylePolicy.matchesDefault(colony, packName, pack)
                      || !AutopilotConfig.live(colony, AutopilotConfig.GROWTH_ENABLED) || !ColonyPlanning.unlocked(colony, hutBlock, 1)
                      || !currentPlacementGoal(colony, step, hutBlock)
                      || !GrowthProfiles.mayPlace(colony, hutBlock, step) || !packs.equals(GrowthProfiles.stylePacks(colony, step))
                      || GovernorSettings.enabled(colony) && (action == null || !action.equals(StrategicGovernor.placement(colony, hutBlock, step))
                        || !StrategicGovernor.permits(colony, action)))
                {
                    BuilderCap.placementAbandoned(colony);
                    return;
                }
                if (WorkplaceFeasibility.placementHold(colony, hutBlock) != null)
                {
                    BuilderCap.placementAbandoned(colony);
                    return;
                }

                if (prerequisite && (!AutopilotConfig.get(colony, AutopilotConfig.PLAN_RESEARCH)
                      || prerequisitePlacementHold(colony, level, hutBlock) != null))
                {
                    BuilderCap.placementAbandoned(colony);
                    return;
                }
                try
                {

                    final Blueprint blueprint = known != null || designs.isEmpty() ? loaded : Collections.min(designs).blueprint();
                    final String verifiedPath = PlacementDesign.levelOnePath(pack, blueprint, hutBlock);
                    if (known != null && !known.equals(verifiedPath))
                    {
                        designPaths.remove(designKey, known);

                        BuilderCap.placementAbandoned(colony);
                        beginPlacement(colony, level, step, hutBlock, prerequisite);
                    }
                    else
                    {
                        if (verifiedPath != null)
                        {
                            designPaths.put(designKey, verifiedPath);
                        }
                        completePlacement(colony, level, step, hutBlock, pack, blueprint, action);

                        BuilderCap.placementAbandoned(colony);
                    }
                }
                catch (final Exception e)
                {
                    ColonyAutopilot.LOGGER.warn("[{}] placement of {} failed", colony.getName(), step.name(), e);

                    BuilderCap.placementAbandoned(colony);
                }
            }));
        }
        catch (final RuntimeException e)
        {
            BuilderCap.placementAbandoned(colony);
            throw e;
        }
    }

   private List<GrowthDirector.ResolvedStep> strategicWalk(IColony colony, List<GrowthDirector.ResolvedStep> walk, boolean openingBuildersDue) {
      GrowthProfiles.View profiles = this.growthProfileView(colony);
      if ((GovernorSettings.enabled(colony) || !profiles.overrides().isEmpty()) && !openingBuildersDue && walk.size() >= 2) {
         List<GrowthDirector.ResolvedStep> ordered = new ArrayList<>(walk);
         ToIntFunction<Block> priority = StrategicGovernor.hutPriority(colony, StrategicPolicy.Category.PLACEMENT);
         int from = 0;

         while (from < ordered.size()) {
            GrowthDirector.ResolvedStep first = ordered.get(from);
            if (first.targetLevel() <= 0 && first.hut() != ModBlocks.blockHutTownHall && first.origin() == null) {
               int to = from + 1;

               while (
                  to < ordered.size()
                     && ordered.get(to).targetLevel() == 0
                     && ordered.get(to).hut() != ModBlocks.blockHutTownHall
                     && ordered.get(to).minCitizens() == first.minCitizens()
                     && ordered.get(to).origin() == null
               ) {
                  to++;
               }

               ordered.subList(from, to)
                  .sort(
                     Comparator.<GrowthDirector.ResolvedStep>comparingInt(step -> GrowthProfiles.priority(profiles, step))
                        .thenComparingInt(step -> priority.applyAsInt(step.hut()))
                        .reversed()
                  );
               from = to;
            } else {
               from++;
            }
         }

         return ordered;
      } else {
         return walk;
      }
   }

    private static boolean placementDelegated(final IColony colony, final Block hut)
    {
        return !GovernorSettings.enabled(colony) || StrategicGovernor.permits(colony, StrategicGovernor.placement(colony, hut));
    }

   private boolean currentPlacementGoal(IColony colony, GrowthDirector.ResolvedStep step, Block hut) {
      return !AdaptiveDevelopment.enabled(colony)
         || this.planning
            .refreshStrategyChoices(colony)
            .stream()
            .anyMatch(
               focus -> focus.decision().state() == DependencyResolver.State.ACTION
                  && focus.decision().action() instanceof ResearchPlanning.Place place
                  && place.hut().equals(ColonyPlanning.id(hut))
                  && (step.origin() == null || step.origin().id().equals(focus.objectiveId()))
            );
   }

   private boolean placementWaiting(IColony colony, ServerLevel level, Block hut) {
      GrowthDirector.MaterialPlacement materials = this.materialPlacements.getOrDefault(ColonyAutopilot.colonyKey(colony), Map.of()).get(hut);
      return materials != null && materialWaitApplies(colony, materials) && level.getGameTime() < materials.retryAt();
   }

    private static boolean materialWaitApplies(final IColony colony, final MaterialPlacement materials)
    {
        return AutopilotConfig.productionPlanning(colony) || UpgradeFootprints.enabled(colony) || EmergencyDirector.enabled(colony)
          || AutopilotConfig.requiresHutItem(colony) && materials.reason().startsWith("Hut item · ");
    }

   List<String> hutItemStatus(IColony colony) {
      if (colony.getWorld() instanceof ServerLevel level && AutopilotConfig.requiresHutItem(colony)) {
         List<String> lines = new ArrayList<>();
         int returns = HutKitReturns.waiting(colony, level);
         if (returns > 0) {
            lines.add("Hut items · " + returns + " paid items waiting to return to colony storage");
         }

         this.materialPlacements
            .getOrDefault(ColonyAutopilot.colonyKey(colony), Map.of())
            .values()
            .stream()
            .filter(waiting -> waiting.reason().startsWith("Hut item · "))
            .sorted(Comparator.comparing(GrowthDirector.MaterialPlacement::site))
            .limit(4L)
            .map(waiting -> waiting.reason() + " at " + waiting.site().toShortString())
            .forEach(lines::add);
         return List.copyOf(lines);
      } else {
         return List.of();
      }
   }

   private static String paidHutPlacement(
      IColony colony,
      ServerLevel level,
      BlockPos at,
      BlockState state,
      StructurePackMeta pack,
      String path,
      RotationMirror rotation,
      StrategicAction action,
      AddonApi.Region region
   ) {
      if (StrategicGovernor.mayDispatch(colony, StrategicPolicy.Category.PLACEMENT) && (action == null || StrategicGovernor.permits(colony, action))) {
         FakePlayer owner = HutPlacement.owner(colony, level);
         Block hut = state.getBlock();
         String siteHold = HutPlacement.siteHold(colony, level, at, hut, owner);
         if (siteHold != null) {
            return siteHold;
         }

         if (HutKitReturns.reconcile(colony, level, hut, region)) {
            return "returning an existing paid hut item to its colony storage";
         }

         HutPlacement.Supply supply = HutPlacement.find(colony, hut, region);
         if (supply == null) {
            if (!AutopilotConfig.hutProcurement(colony)
               || !AutopilotConfig.live(colony, AutopilotConfig.GROWTH_ENABLED)
               || !AutopilotConfig.get(colony, AutopilotConfig.EXPANSION_ENABLED)) {
               return "waiting for a crafted hut item in authorized colony storage";
            }

            String procurement = HutRecipeProcurement.review(colony, level, hut, region);
            supply = HutPlacement.find(colony, hut, region);
            if (supply == null) {
               return procurement == null ? "waiting for the crafted hut item" : procurement;
            }
         }

         return HutPlacement.place(colony, level, at, state, pack, path, rotation, owner, supply);
      } else {
         return "the project's placement and spending must be authorized";
      }
   }

   private boolean placeAssistedHut(
      IColony colony,
      ServerLevel level,
      BlockPos at,
      BlockState state,
      StructurePackMeta pack,
      String path,
      RotationMirror rotation,
      boolean verifyRegistration
   ) {
      BlockState before = level.getBlockState(at);
      if (!level.setBlockAndUpdate(at, state)) {
         return false;
      }

      if (level.getBlockEntity(at) instanceof TileEntityColonyBuilding hut) {
         hut.setStructurePack(pack);
         hut.setBlueprintPath(path);
         if (UpgradeFootprints.enabled(colony)) {
            hut.setRotationMirror(rotation);
         }

         state.getBlock().setPlacedBy(level, at, state, HutPlacement.owner(colony, level), new ItemStack(state.getBlock()));
         if (verifyRegistration && colony.getServerBuildingManager().getBuilding(at) == null) {
            level.setBlockAndUpdate(at, before);
            return false;
         } else {
            return true;
         }
      } else {
         ColonyAutopilot.LOGGER.warn("[{}] hut block at {} produced no colony building tile entity", colony.getName(), at.toShortString());
         this.plotBlockedUntil
            .computeIfAbsent(ColonyAutopilot.colonyKey(colony), ignored -> new HashMap<>())
            .put(state.getBlock(), level.getGameTime() + 6000L);
         return false;
      }
   }

   void addonPlacement(
      IColony colony,
      Block hut,
      AddonApi.Construction build,
      AddonApi.Region region,
      StrategicAction action,
      BooleanSupplier allowed,
      Consumer<String> completed
   ) {
      if (colony.getWorld() instanceof ServerLevel level) {
         this.constrainedPlacement(
            colony,
            level,
            new GrowthDirector.ResolvedStep(hut, hut.getName().getString(), 0, build.count()),
            hut,
            action,
            build.styles(),
            new GrowthDirector.PlacementConstraint(build.anchor(), region, true),
            allowed,
            completed
         );
      } else {
         completed.accept(null);
      }
   }

   private void constrainedPlacement(
      IColony colony,
      ServerLevel level,
      GrowthDirector.ResolvedStep step,
      Block hut,
      StrategicAction action,
      List<String> packs,
      GrowthDirector.PlacementConstraint constraint,
      BooleanSupplier allowed,
      Consumer<String> completed
   ) {
      this.refreshDefaultStyle(colony);
      ColonyId key = ColonyAutopilot.colonyKey(colony);
      long now = level.getGameTime();
      String style = colony.getStructurePack();
      if (packs.isEmpty() && ColonyStylePolicy.availablePack(style) == null) {
         completed.accept(null);
      } else if (allowed.getAsBoolean()
         && placementAllowedByProfile(colony, hut, step, constraint)
         && !this.placementWaiting(colony, level, hut)
         && BuilderCap.mayPlace(colony, level, hut)
         && !this.pendingSince.containsKey(key)
         && ColonyPlanning.unlocked(colony, hut, 1)) {
         this.pendingSince.put(key, now);
         List<String> choices = packs.isEmpty() ? List.of(style) : packs;
         this.findConstrainedDesign(level, hut, choices, 0)
            .orTimeout(9L, TimeUnit.SECONDS)
            .whenComplete(
               (design, error) -> level.getServer()
                  .execute(
                     () -> {
                        if (!this.pendingSince.remove(key, now)) {
                           ColonyAutopilot.LOGGER.debug("[{}] site search for {} expired before its schematic loaded", colony.getName(), step.name());
                           completed.accept(null);
                        } else {
                           try {
                              if (error != null || design == null) {
                                 ColonyAutopilot.LOGGER
                                    .debug("[{}] no compatible schematic for {} in {}", new Object[]{colony.getName(), step.name(), choices, error});
                                 completed.accept(null);
                                 return;
                              }

                              if (!allowed.getAsBoolean()
                                 || !constraint.external() && !this.currentPlacementGoal(colony, step, hut)
                                 || packs.isEmpty() && !ColonyStylePolicy.matchesDefault(colony, style, design.pack())
                                 || !placementAllowedByProfile(colony, hut, step, constraint)
                                 || ColonyStylePolicy.availablePack(design.pack().getName()) != design.pack()
                                 || !AutopilotConfig.live(colony, AutopilotConfig.GROWTH_ENABLED)
                                 || !AutopilotConfig.get(colony, AutopilotConfig.EXPANSION_ENABLED)
                                 || WorkplaceFeasibility.placementHold(colony, hut) != null
                                 || !BuilderCap.mayPlace(colony, level, hut)) {
                                 ColonyAutopilot.LOGGER.debug("[{}] active plan or feasibility changed while loading {}", colony.getName(), step.name());
                                 completed.accept(null);
                                 return;
                              }

                              Set<BlockPos> existing = Set.copyOf(colony.getServerBuildingManager().getBuildings().keySet());
                              this.completePlacement(colony, level, step, hut, design.pack(), design.blueprint(), action, constraint);
                              IBuilding registered = colony.getServerBuildingManager()
                                 .getBuildings()
                                 .values()
                                 .stream()
                                 .filter(building -> !existing.contains(building.getID()) && building.getBuildingType().getBuildingBlock() == hut)
                                 .findFirst()
                                 .orElse(null);
                              completed.accept(registered == null ? null : "build|-1|" + registered.getID().asLong() + "|1");
                           } finally {
                              BuilderCap.placementAbandoned(colony);
                           }
                        }
                     }
                  )
            );
      } else {
         completed.accept(null);
      }
   }

    private static boolean placementAllowedByProfile(final IColony colony, final Block hut, final ResolvedStep step,
      final PlacementConstraint constraint)
    {
        return constraint != null && constraint.external() ? GrowthProfiles.mayAutoTarget(colony, hut) : GrowthProfiles.mayPlace(colony, hut, step);
    }

   private CompletableFuture<GrowthDirector.ExactDesign> findConstrainedDesign(ServerLevel level, Block hut, List<String> packs, int index) {
      if (index >= packs.size()) {
         return CompletableFuture.completedFuture(null);
      }

      String name = packs.get(index);
      StructurePackMeta pack = ColonyStylePolicy.availablePack(name);
      if (pack == null) {
         return this.findConstrainedDesign(level, hut, packs, index + 1);
      }

      String cacheKey = name + "|" + BuiltInRegistries.BLOCK.getKey(hut);
      String cached = this.designPaths.get(cacheKey);
      String blueprintName = hut instanceof AbstractBlockHut<?> hutBlock ? hutBlock.getBlueprintName() : null;
      String mapped = blueprintName == null ? null : BlueprintMapping.getPathMapping("", blueprintName);
      String path = cached != null ? cached : (mapped == null ? null : mapped + "1.blueprint");
      CompletableFuture<Blueprint> preferred = path == null
         ? CompletableFuture.completedFuture(null)
         : StructurePacks.getBlueprintFuture(name, path, true, level.registryAccess());
      return preferred.thenCompose(
            blueprint -> PlacementDesign.levelOnePath(pack, blueprint, hut) != null
               ? CompletableFuture.completedFuture(blueprint)
               : StructurePacks.findBlueprintFuture(name, other -> PlacementDesign.levelOnePath(pack, other, hut) != null, level.registryAccess())
         )
         .thenComposeAsync(
            result -> result == null
               ? this.findConstrainedDesign(level, hut, packs, index + 1)
               : CompletableFuture.completedFuture(new GrowthDirector.ExactDesign(pack, result)),
            level.getServer()
         );
   }

   private void completePlacement(
      IColony colony, ServerLevel level, GrowthDirector.ResolvedStep step, Block hutBlock, StructurePackMeta pack, Blueprint blueprint, StrategicAction action
   ) {
      this.completePlacement(colony, level, step, hutBlock, pack, blueprint, action, null);
   }

   private void completePlacement(
      IColony colony,
      ServerLevel level,
      GrowthDirector.ResolvedStep step,
      Block hutBlock,
      StructurePackMeta pack,
      Blueprint blueprint,
      StrategicAction action,
      GrowthDirector.PlacementConstraint constraint
   ) {
      if (ColonyPlanning.unlocked(colony, hutBlock, 1) && placementAllowedByProfile(colony, hutBlock, step, constraint) && canObtainHut(colony, hutBlock)) {
         ColonyId key = ColonyAutopilot.colonyKey(colony);
         String levelOnePath = PlacementDesign.levelOnePath(pack, blueprint, hutBlock);
         if (levelOnePath == null) {
            ColonyAutopilot.LOGGER
               .warn("[{}] pack '{}' has no compatible level-one blueprint for {}", new Object[]{colony.getName(), pack.getName(), step.name()});
            if (constraint == null) {
               this.unavailableHuts.computeIfAbsent(key, k -> new HashSet<>()).add(hutBlock);
            }
         } else {
            Long placed = this.lastPlacement.get(key);
            if (placed == null || level.getGameTime() - placed >= AutopilotConfig.get(colony, AutopilotConfig.PLACEMENT_COOLDOWN_MINUTES) * 1200L) {
               blueprint.setRotationMirror(RotationMirror.NONE, level);
               FortressGate fortress = FortressGate.forHall((IBuilding)colony.getServerBuildingManager().getTownHall());
               boolean alignedGate = fortress != null
                  && constraint == null
                  && hutBlock == ModBlocks.blockHutBarracks
                  && "Fortress".equalsIgnoreCase(pack.getName())
                  && levelOnePath.replace('\\', '/').endsWith("military/barracks1.blueprint")
                  && DashboardSiteSettings.preferred(colony, ColonyPlanning.id(hutBlock)) == null
                  && colony.getServerBuildingManager()
                     .getBuildings()
                     .values()
                     .stream()
                     .noneMatch(b -> b.getBuildingType().getBuildingBlock() == ModBlocks.blockHutBarracks);
               int groundOffset = BlueprintGround.placementOffset(blueprint);
               int anchorOffset = AutopilotConfig.get(colony, AutopilotConfig.BLUEPRINT_GROUND_OFFSET) ? groundOffset : 1;
               int lift = anchorOffset - 1;
               BlockState anchorState = blueprint.getBlockState(blueprint.getPrimaryBlockOffset());
               Direction authoredFacing = anchorState != null && anchorState.hasProperty(AbstractBlockHut.FACING)
                  ? (Direction)anchorState.getValue(AbstractBlockHut.FACING)
                  : Direction.SOUTH;
               BlueprintGround.Front front = alignedGate
                  ? new BlueprintGround.Front(Direction.WEST, new BlockPos(-44, 0, 2))
                  : BlueprintGround.front(blueprint, groundOffset);
               int frontRotation = (front != null ? front.side() : authoredFacing).get2DDataValue();
               Map<Direction, SiteSelector.Placement> options = new EnumMap<>(Direction.class);
               Map<Direction, RotationMirror> rotations = new EnumMap<>(Direction.class);

               for (Direction facing : new Direction[]{Direction.SOUTH, Direction.WEST, Direction.NORTH, Direction.EAST}) {
                  int steps = (4 + facing.get2DDataValue() - frontRotation) % 4;
                  RotationMirror rotation = RotationMirror.of(Rotation.values()[steps], Mirror.NONE);
                  rotations.put(facing, rotation);
                  blueprint.setRotationMirror(rotation, level);
                  BlockPos door = front != null ? front.doorOffset().rotate(Rotation.values()[steps]) : BlockPos.ZERO;
                  options.put(
                     facing,
                     new SiteSelector.Placement(
                        blueprint.getSizeX(),
                        blueprint.getSizeZ(),
                        blueprint.getPrimaryBlockOffset().getX(),
                        blueprint.getPrimaryBlockOffset().getZ(),
                        door.getX(),
                        door.getZ(),
                        AutopilotConfig.requiresHutItem(colony) ? lift : null
                     )
                  );
               }

               if (alignedGate) {
                  RotationMirror pose = fortress.orientation();
                  Direction side = front == null ? authoredFacing : front.side();
                  Direction facing = pose.rotation().rotate(pose.mirror().mirror(side));
                  blueprint.setRotationMirror(pose, level);
                  BlockPos door = front == null
                     ? BlockPos.ZERO
                     : StructureTemplate.transform(front.doorOffset(), pose.mirror(), pose.rotation(), BlockPos.ZERO);
                  options.clear();
                  rotations.clear();
                  rotations.put(facing, pose);
                  options.put(
                     facing,
                     new SiteSelector.Placement(
                        blueprint.getSizeX(),
                        blueprint.getSizeZ(),
                        blueprint.getPrimaryBlockOffset().getX(),
                        blueprint.getPrimaryBlockOffset().getZ(),
                        door.getX(),
                        door.getZ(),
                        AutopilotConfig.requiresHutItem(colony) ? lift : null
                     )
                  );
               }

               UpgradeFootprints.Proposed expansion = UpgradeFootprints.proposed(colony, pack.getName(), levelOnePath, hutBlock, rotations);
               boolean footprintPending = expansion.pending() || UpgradeFootprints.awaitingExisting(colony);
               UpgradeFootprints.reviewProposal(colony, level, step.name(), expansion, footprintPending);
               if (footprintPending) {
                  this.materialPlacements
                     .computeIfAbsent(key, ignored -> new HashMap<>())
                     .put(
                        hutBlock, new GrowthDirector.MaterialPlacement(level.getGameTime() + 100L, "waiting for upgrade footprint review", colony.getCenter())
                     );
               } else {
                  Map<Block, GrowthDirector.MaterialPlacement> placementHolds = this.materialPlacements.get(key);
                  GrowthDirector.MaterialPlacement previousFootprintHold = placementHolds == null ? null : placementHolds.get(hutBlock);
                  if (previousFootprintHold != null && previousFootprintHold.reason().equals("waiting for upgrade footprint review")) {
                     placementHolds.remove(hutBlock);
                  }

                  Map<Direction, SiteSelector.Footprint> futureFootprints = expansion.relative();
                  Map<BlockPos, SiteSelector.Footprint> reserved = this.reservedPlots.computeIfAbsent(key, k -> new HashMap<>());
                  pruneReservations(colony, reserved);
                  List<BlockPos> spreadFrom = new ArrayList<>();
                  List<BlockPos> coverFrom = new ArrayList<>();
                  boolean guardPost = hutBlock == ModBlocks.blockHutGuardTower || hutBlock == ModBlocks.blockHutBarracks;
                  List<BlockPos> spokenFor = new ArrayList<>();
                  if (guardPost) {
                     for (IBuilding building : colony.getServerBuildingManager().getBuildings().values()) {
                        Block block = building.getBuildingType().getBuildingBlock();
                        if ((block == ModBlocks.blockHutGuardTower || block == ModBlocks.blockHutBarracks) && building.getBuildingLevel() == 0) {
                           spokenFor.add(building.getPosition());
                        }
                     }
                  }

                  for (IBuilding building : colony.getServerBuildingManager().getBuildings().values()) {
                     if (hutBlock == ModBlocks.blockHutBuilder && building.getBuildingType().getBuildingBlock() == ModBlocks.blockHutBuilder) {
                        spreadFrom.add(building.getPosition());
                     }

                     if (guardPost
                        && !building.isGuardBuildingNear()
                        && spokenFor.stream().noneMatch(post -> SiteSelector.withinGuardClaim(post, building.getPosition()))) {
                        coverFrom.add(building.getPosition());
                     }
                  }

                  if (guardPost && EmergencyDirector.active(colony, EmergencyDirector.Kind.DEFENSE)) {
                     List<BlockPos> exposed = EmergencyDefense.assess(colony).prioritySites();
                     if (!exposed.isEmpty()) {
                        coverFrom.clear();
                        coverFrom.addAll(exposed);
                     }
                  }

                  boolean selfBuilding = hutBlock == ModBlocks.blockHutBuilder;
                  boolean firstBuilder = selfBuilding && spreadFrom.isEmpty();
                  if (firstBuilder) {
                     spreadFrom.add(colony.getCenter());
                  }

                  GrowthDirector.StagedFrontier staged = selfBuilding ? this.rescueFrontier.remove(key) : null;
                  BlockPos frontier = staged != null && level.getGameTime() <= staged.until() ? staged.frontier() : null;
                  boolean wooded = hutBlock == ModBlocks.blockHutLumberjack;
                  boolean keystone = hutBlock == ModBlocks.blockHutUniversity;
                  boolean fisher = hutBlock == ModBlocks.blockHutFisherman;
                  boolean farm = hutBlock == ModBlocks.blockHutFarmer;
                  int configRadius = AutopilotConfig.get(colony, AutopilotConfig.SEARCH_RADIUS_BLOCKS);
                  int parkedBefore = this.fullParks.getOrDefault(key, Map.of()).getOrDefault(hutBlock, 0);
                  int searchedRadius = keystone
                     ? (this.universityWidened.containsKey(key) ? configRadius : Math.min(configRadius, 50))
                     : Math.min(200, configRadius + configRadius / 2 * Math.min(parkedBefore, 2));
                  List<SiteSelector.Footprint> sacred = this.sacredGround(colony);
                  GrowthDirector.MaterialPlacement recentSite = this.materialPlacements.getOrDefault(key, Map.of()).get(hutBlock);
                  if (recentSite != null
                     && recentSite.site() != null
                     && recentSite.reason().startsWith("Hut item")
                     && DashboardSiteSettings.preferred(colony, ColonyPlanning.id(hutBlock)) == null
                     && constraint == null
                     && !alignedGate) {
                     BlockPos pos = recentSite.site();
                     if (level.isLoaded(pos)
                        && (!level.getBlockState(pos).canBeReplaced() || !level.getFluidState(pos).isEmpty() || level.getBlockEntity(pos) != null)) {
                        sacred.add(new SiteSelector.Footprint(pos.getX(), pos.getZ(), pos.getX(), pos.getZ()));
                     }
                  }

                  if (fortress != null
                     && hutBlock != ModBlocks.blockHutBarracks
                     && DashboardSiteSettings.preferred(colony, ColonyPlanning.id(ModBlocks.blockHutBarracks)) == null) {
                     sacred.add(fortress.footprint());
                  }

                  List<SiteSelector.Footprint> doorsteps = this.doorstepZones(colony, level, alignedGate ? fortress.hut() : null);
                  Map<Block, SiteSelector.Footprint> pendingPads = this.lastTerraform.get(key);
                  if (pendingPads != null) {
                     for (Entry<Block, SiteSelector.Footprint> pad : pendingPads.entrySet()) {
                        if (!pad.getKey().equals(hutBlock)) {
                           sacred.add(pad.getValue());
                        }
                     }
                  }

                  ResourceLocation hutId = ColonyPlanning.id(hutBlock);
                  ITownHall townHall = (ITownHall)colony.getServerBuildingManager().getTownHall();
                  boolean openingBuilder = constraint == null && firstBuilder && townHall != null && townHall.getBuildingLevel() == 0;
                  CoordinatedSites.Search coordinated = CoordinatedSites.enabled(colony) && !openingBuilder
                     ? new CoordinatedSites.Search(
                        colony,
                        level,
                        options,
                        rotations,
                        futureFootprints,
                        blueprint,
                        hutId,
                        pack.getName(),
                        lift,
                        front,
                        sacred,
                        CoordinatedSites.townHallApron(colony, level)
                     )
                     : null;
                  ToIntFunction<SiteSelector.Result> approachCost = coordinated == null ? null : coordinated::score;
                  BlockPos playerSite = DashboardSiteSettings.preferred(colony, hutId);
                  if (constraint == null
                     || playerSite == null
                     || AddonRuntime.inside(constraint.region(), playerSite)
                        && (constraint.anchor() == null || AddonRuntime.sameColumn(constraint.anchor(), playerSite))) {
                     BlockPos preferredSite = alignedGate ? fortress.anchor() : (playerSite == null && constraint != null ? constraint.anchor() : playerSite);
                     SiteSelector.Result selectedSite = preferredSite == null
                        ? null
                        : SiteSelector.atPreferredSite(
                           level,
                           colony,
                           preferredSite,
                           options,
                           sacred,
                           doorsteps,
                           keystone,
                           selfBuilding,
                           fisher,
                           farm,
                           !farm && !fisher ? Set.of() : this.roadBand(colony, level),
                           futureFootprints,
                           approachCost,
                           alignedGate
                        );
                     if (alignedGate && selectedSite != null && selectedSite.anchor().getY() + lift != fortress.anchor().getY()) {
                        selectedSite = null;
                     }

                     if (preferredSite == null && constraint != null && constraint.region() != null) {
                        selectedSite = SiteSelector.atRegionalSite(
                           level,
                           colony,
                           constraint.region(),
                           options,
                           sacred,
                           doorsteps,
                           keystone,
                           selfBuilding,
                           fisher,
                           farm,
                           !farm && !fisher ? Set.of() : this.roadBand(colony, level),
                           futureFootprints,
                           approachCost
                        );
                        if (selectedSite == null) {
                           ColonyAutopilot.LOGGER.debug("[{}] {} has no eligible site in its selected region", colony.getName(), step.name());
                           return;
                        }
                     }

                     if (preferredSite != null && selectedSite == null) {
                        String hold = alignedGate
                           ? "Fortress main gate needs a clear, accessible plot aligned with the Town Hall entrance and floor"
                           : (
                              DashboardSiteSettings.rejectedPlot(colony, preferredSite)
                                 ? "the player rejected this plot column"
                                 : (
                                    coordinated == null
                                       ? "player-selected plot fails current site checks"
                                       : (constraint == null ? coordinated.preparingAccess(this.publicWorks) : coordinated.reason())
                                 )
                           );
                        this.materialPlacements
                           .computeIfAbsent(key, ignored -> new HashMap<>())
                           .put(hutBlock, new GrowthDirector.MaterialPlacement(level.getGameTime() + 200L, hold, preferredSite));
                        if (coordinated != null) {
                           CoordinatedSites.report(colony, step.name() + " · " + hold);
                        }

                        this.plotBlockedUntil.computeIfAbsent(key, ignored -> new HashMap<>()).put(hutBlock, level.getGameTime() + 200L);
                     } else {
                        SiteSelector.Result site = null;
                        Map<Block, SiteSelector.Result> readyAnchors = this.terraformAnchors.get(key);
                        if (coordinated == null && readyAnchors != null && selectedSite == null) {
                           site = readyAnchors.remove(hutBlock);
                           Set<Long> cold = new HashSet<>();
                           if (site != null) {
                              SiteSelector.Placement pad = options.get(site.facing());
                              int padX = site.anchor().getX() - pad.offsetX();
                              int padZ = site.anchor().getZ() - pad.offsetZ();

                              for (int cx = padX - 3 >> 4; cx <= padX + pad.sizeX() + 2 >> 4; cx++) {
                                 for (int cz = padZ - 3 >> 4; cz <= padZ + pad.sizeZ() + 2 >> 4; cz++) {
                                    if (!WorldUtil.isChunkLoaded(level, cx, cz)) {
                                       cold.add(ChunkPos.asLong(cx, cz));
                                    }
                                 }
                              }
                           }

                           if (!cold.isEmpty()) {
                              int tries = this.coldPadTries.computeIfAbsent(key, k -> new HashMap<>()).merge(hutBlock, 1, Integer::sum);
                              if (tries <= 10) {
                                 readyAnchors.put(hutBlock, site);
                                 if (frontier != null) {
                                    this.rescueFrontier.put(key, new GrowthDirector.StagedFrontier(frontier, level.getGameTime() + 1200L + 2400L));
                                 }

                                 ChunkKeeper.requestFrontier(level, cold);
                                 if (tries == 1) {
                                    ColonyAutopilot.LOGGER
                                       .info(
                                          "[{}] the pad cleared for {} at {} is not loaded right now — trying again each game-minute",
                                          new Object[]{colony.getName(), step.name(), site.anchor().toShortString()}
                                       );
                                 }

                                 this.plotBlockedUntil.computeIfAbsent(key, k -> new HashMap<>()).put(hutBlock, level.getGameTime() + 1200L);
                                 return;
                              }

                              this.coldPadTries.get(key).remove(hutBlock);
                              ColonyAutopilot.LOGGER
                                 .info(
                                    "[{}] the pad cleared for {} at {} never loaded — giving it up and choosing the plot again",
                                    new Object[]{colony.getName(), step.name(), site.anchor().toShortString()}
                                 );
                              this.terraformAbandoned(key, hutBlock);
                              site = null;
                           } else if (site != null && this.coldPadTries.containsKey(key)) {
                              this.coldPadTries.get(key).remove(hutBlock);
                           }

                           if (site != null && SiteSelector.groundHeight(level, site.anchor().getX(), site.anchor().getZ()) != site.anchor().getY()) {
                              ColonyAutopilot.LOGGER
                                 .info(
                                    "[{}] the pad cleared for {} at {} is not at its graded level — choosing the plot again",
                                    new Object[]{colony.getName(), step.name(), site.anchor().toShortString()}
                                 );
                              site = null;
                           }
                        }

                        if (site != null) {
                           SiteSelector.Placement anchored = options.get(site.facing());
                           int zeroX = site.anchor().getX() - anchored.offsetX();
                           int zeroZ = site.anchor().getZ() - anchored.offsetZ();
                           SiteSelector.Footprint anchoredPlot = withDoorstep(
                              new SiteSelector.Footprint(zeroX, zeroZ, zeroX + anchored.sizeX() - 1, zeroZ + anchored.sizeZ() - 1), site.facing()
                           );
                           List<SiteSelector.Footprint> closed = new ArrayList<>(sacred);
                           closed.addAll(doorsteps);
                           closed.addAll(DashboardSiteSettings.pinnedRoadFootprints(colony));
                           SiteSelector.Footprint future = futureFootprints.get(site.facing());
                           if (future != null) {
                              closed.addAll(SiteSelector.occupiedGround(colony));
                              closed.addAll(ProtectedZones.footprintsFor(colony));
                           }

                           boolean futureClear = SiteSelector.futureFootprintClear(level, colony, site.anchor(), future, closed);
                           if (!futureClear || closed.stream().anyMatch(zone -> anchoredPlot.intersects(zone.minX(), zone.minZ(), zone.maxX(), zone.maxZ()))) {
                              ColonyAutopilot.LOGGER
                                 .info(
                                    "[{}] the terraformed pad reserved for the {} is no longer free — choosing a different plot", colony.getName(), step.name()
                                 );
                              site = null;
                              Map<Block, SiteSelector.Footprint> abandonRects = this.lastTerraform.get(key);
                              if (abandonRects != null) {
                                 abandonRects.remove(hutBlock);
                              }
                           }
                        }

                        boolean onPad = site != null;
                        if (selectedSite != null) {
                           site = selectedSite;
                        }

                        BlockPos housingDemand = hutBlock == ModBlocks.blockHutHome && this.housing != null ? this.housing.housingDemand(colony) : null;
                        if (site == null && housingDemand != null) {
                           site = SiteSelector.findSite(
                              level,
                              colony,
                              options,
                              sacred,
                              doorsteps,
                              List.of(),
                              List.of(),
                              false,
                              null,
                              searchedRadius,
                              false,
                              false,
                              false,
                              false,
                              Set.of(),
                              housingDemand,
                              null,
                              futureFootprints,
                              approachCost
                           );
                        }

                        if (site == null) {
                           ToIntFunction<BlockPos> districtPreference = this.planning != null && !keystone && !selfBuilding && housingDemand == null
                              ? this.planning.districtPreference(colony, hutBlock)
                              : null;
                           site = SiteSelector.findSite(
                              level,
                              colony,
                              options,
                              sacred,
                              doorsteps,
                              spreadFrom,
                              coverFrom,
                              wooded,
                              frontier,
                              searchedRadius,
                              keystone,
                              selfBuilding,
                              fisher,
                              farm,
                              !farm && !fisher ? Set.of() : this.roadBand(colony, level),
                              null,
                              districtPreference,
                              futureFootprints,
                              approachCost
                           );
                        }

                        if (site == null) {
                           if (coordinated != null) {
                              CoordinatedSites.report(
                                 colony, step.name() + " · " + (constraint == null ? coordinated.preparingAccess(this.publicWorks) : coordinated.reason())
                              );
                              this.plotBlockedUntil.computeIfAbsent(key, ignored -> new HashMap<>()).put(hutBlock, level.getGameTime() + 200L);
                           } else {
                              int strikeCount = this.plotFailStrikes.computeIfAbsent(key, k -> new HashMap<>()).merge(hutBlock, 1, Integer::sum);
                              Long rescueRefused = this.rescueRefusedAt.get(key);
                              SiteSelector.Result probe = strikeCount >= 2
                                    && !selfBuilding
                                    && (rescueRefused == null || level.getGameTime() - rescueRefused >= 24000L)
                                 ? SiteSelector.findSite(
                                    level,
                                    colony,
                                    options,
                                    sacred,
                                    doorsteps,
                                    List.of(),
                                    List.of(),
                                    false,
                                    null,
                                    searchedRadius,
                                    keystone,
                                    true,
                                    fisher,
                                    farm,
                                    !farm && !fisher ? Set.of() : this.roadBand(colony, level),
                                    null,
                                    null,
                                    futureFootprints
                                 )
                                 : null;
                              if (probe != null) {
                                 ColonyAutopilot.LOGGER
                                    .info(
                                       "[{}] the {} has buildable land beyond every builder's reach — a builder's hut will bridge the frontier",
                                       colony.getName(),
                                       step.name()
                                    );
                                 this.builderRescue.put(key, new GrowthDirector.Rescue(step.name(), probe.anchor()));
                                 this.plotFailStrikes.get(key).remove(hutBlock);
                                 this.plotBlockedUntil.computeIfAbsent(key, k -> new HashMap<>()).put(hutBlock, level.getGameTime() + 24000L);
                              } else if (strikeCount >= 2 && AutopilotConfig.get(colony, AutopilotConfig.TERRAFORM_ENABLED) && this.terraformer != null) {
                                 Collection<SiteSelector.Footprint> avoid = sacred;
                                 SiteSelector.Footprint lastRect = this.lastTerraform.getOrDefault(key, Map.of()).get(hutBlock);
                                 if (lastRect != null) {
                                    avoid = new ArrayList<>(avoid);
                                    avoid.add(lastRect);
                                 }

                                 SiteSelector.TerraformSite flatten = SiteSelector.findTerraformSite(
                                    level,
                                    colony,
                                    options,
                                    avoid,
                                    doorsteps,
                                    spreadFrom,
                                    frontier,
                                    searchedRadius,
                                    selfBuilding,
                                    false,
                                    fisher,
                                    fisher ? this.roadBand(colony, level) : Set.of(),
                                    futureFootprints
                                 );
                                 if (flatten != null && this.terraformer.begin(colony, level, hutBlock, step.name(), flatten)) {
                                    this.lastTerraform
                                       .computeIfAbsent(key, k -> new HashMap<>())
                                       .put(
                                          hutBlock,
                                          withDoorstep(
                                             new SiteSelector.Footprint(flatten.minX(), flatten.minZ(), flatten.maxX(), flatten.maxZ()),
                                             flatten.site().facing()
                                          )
                                       );
                                    this.terraformAnchors.computeIfAbsent(key, k -> new HashMap<>()).put(hutBlock, flatten.site());
                                    this.plotBlockedUntil.computeIfAbsent(key, k -> new HashMap<>()).put(hutBlock, level.getGameTime() + 120000L);
                                 } else if (flatten != null) {
                                    this.plotBlockedUntil.computeIfAbsent(key, k -> new HashMap<>()).put(hutBlock, level.getGameTime() + 6000L);
                                 } else {
                                    Map<Block, SiteSelector.Footprint> rects = this.lastTerraform.get(key);
                                    if (rects != null) {
                                       rects.remove(hutBlock);
                                    }

                                    if (keystone && this.universityWidened.putIfAbsent(key, Boolean.TRUE) == null) {
                                       ColonyAutopilot.LOGGER
                                          .info(
                                             "[{}] no ground for the {} within {} blocks even for the terraformer — widening its search to the full {} blocks",
                                             new Object[]{colony.getName(), step.name(), 50, AutopilotConfig.get(colony, AutopilotConfig.SEARCH_RADIUS_BLOCKS)}
                                          );
                                       this.plotBlockedUntil.computeIfAbsent(key, k -> new HashMap<>()).put(hutBlock, level.getGameTime() + 6000L);
                                    } else {
                                       SiteSelector.Placement south = options.get(Direction.SOUTH);
                                       int strikes = this.fullParks.computeIfAbsent(key, k -> new HashMap<>()).merge(hutBlock, 1, Integer::sum);
                                       if (strikes >= 3) {
                                          SiteSelector.TerraformSite forced = SiteSelector.findTerraformSite(
                                             level,
                                             colony,
                                             options,
                                             avoid,
                                             doorsteps,
                                             spreadFrom,
                                             frontier,
                                             searchedRadius,
                                             selfBuilding,
                                             true,
                                             fisher,
                                             Set.of(),
                                             futureFootprints
                                          );
                                          if (forced != null && this.terraformer.begin(colony, level, hutBlock, step.name(), forced)) {
                                             this.lastTerraform
                                                .computeIfAbsent(key, k -> new HashMap<>())
                                                .put(
                                                   hutBlock,
                                                   withDoorstep(
                                                      new SiteSelector.Footprint(forced.minX(), forced.minZ(), forced.maxX(), forced.maxZ()),
                                                      forced.site().facing()
                                                   )
                                                );
                                             this.terraformAnchors.computeIfAbsent(key, k -> new HashMap<>()).put(hutBlock, forced.site());
                                             this.fullParks.get(key).remove(hutBlock);
                                             this.plotBlockedUntil.computeIfAbsent(key, k -> new HashMap<>()).put(hutBlock, level.getGameTime() + 120000L);
                                             ColonyAutopilot.LOGGER
                                                .info(
                                                   "[{}] no natural or normally-terraformable plot for the {} within {} blocks — force-carving its footprint flat at colony level as a last resort; it WILL build there",
                                                   new Object[]{colony.getName(), step.name(), searchedRadius}
                                                );
                                          } else if (forced != null) {
                                             this.plotBlockedUntil.computeIfAbsent(key, k -> new HashMap<>()).put(hutBlock, level.getGameTime() + 6000L);
                                          } else {
                                             ColonyAutopilot.LOGGER
                                                .warn(
                                                   "[{}] the {} has no claimed, in-reach, building-clear ground within {} blocks to even force-carve (needs a ~{}x{} plot) — retrying, it will NOT be skipped",
                                                   new Object[]{colony.getName(), step.name(), searchedRadius, south.sizeX(), south.sizeZ()}
                                                );
                                             this.plotBlockedUntil.computeIfAbsent(key, k -> new HashMap<>()).put(hutBlock, level.getGameTime() + 48000L);
                                          }
                                       } else {
                                          ColonyAutopilot.LOGGER
                                             .info(
                                                "[{}] no buildable plot and no terraformable land for {} within {} blocks (needs a ~{}x{} plot) — parked for 40 game-minutes; strike {} of 3, the next search runs wider",
                                                new Object[]{colony.getName(), step.name(), searchedRadius, south.sizeX(), south.sizeZ(), strikes}
                                             );
                                          this.plotBlockedUntil.computeIfAbsent(key, k -> new HashMap<>()).put(hutBlock, level.getGameTime() + 48000L);
                                       }
                                    }
                                 }
                              } else {
                                 ColonyAutopilot.LOGGER
                                    .info(
                                       "[{}] no buildable plot for {} within {} blocks — later plan steps continue, retrying it in 5 game-minutes",
                                       new Object[]{colony.getName(), step.name(), searchedRadius}
                                    );
                                 this.plotBlockedUntil.computeIfAbsent(key, k -> new HashMap<>()).put(hutBlock, level.getGameTime() + 6000L);
                              }
                           }
                        } else if (frontier != null && site.anchor().distSqr(frontier) > 10000.0) {
                           ColonyAutopilot.LOGGER
                              .info(
                                 "[{}] no plot for a builder's hut within reach of the stranded land at {} (the nearest, {}, is {} blocks short of covering it) — no hut raised; the stranded building takes the terraformer's ladder instead",
                                 new Object[]{
                                    colony.getName(),
                                    frontier.toShortString(),
                                    site.anchor().toShortString(),
                                    (int)Math.ceil(Math.sqrt(site.anchor().distSqr(frontier)) - Math.sqrt(10000.0))
                                 }
                              );
                           this.plotBlockedUntil.computeIfAbsent(key, k -> new HashMap<>()).put(hutBlock, level.getGameTime() + 24000L);
                           if (onPad) {
                              this.terraformAbandoned(key, hutBlock);
                           }

                           this.rescueRefusedAt.put(key, level.getGameTime());
                           this.builderRescue.remove(key);
                        } else {
                           SiteSelector.Result hutSite = lift == 0 ? site : new SiteSelector.Result(site.anchor().above(lift), site.facing());
                           if (!DashboardSiteSettings.rejectedPlot(colony, hutSite.anchor())) {
                              SpatialCommitments.Plan commitment = coordinated == null ? null : coordinated.plan(site);
                              if (coordinated == null || commitment != null) {
                                 if (commitment == null
                                    || constraint == null
                                    || constraint.region() == null
                                    || !commitment.route().stream().anyMatch(pos -> !constraint.region().contains(pos))) {
                                    RotationMirror chosenPose = rotations.get(site.facing());
                                    if (this.upgrades != null
                                       && (AutopilotConfig.productionPlanning(colony) || EmergencyDirector.enabled(colony))
                                       && AutopilotConfig.get(colony, AutopilotConfig.CONSTRUCTION_PREFLIGHT)) {
                                       String hold = this.upgrades
                                          .constructionPreflight()
                                          .holdPlacement(colony, level, hutSite.anchor(), pack.getName(), levelOnePath, chosenPose, hutBlock);
                                       Map<Block, GrowthDirector.MaterialPlacement> materialHolds = this.materialPlacements
                                          .computeIfAbsent(key, ignored -> new HashMap<>());
                                       if (hold != null) {
                                          GrowthDirector.MaterialPlacement previous = materialHolds.put(
                                             hutBlock, new GrowthDirector.MaterialPlacement(level.getGameTime() + 300L, hold, hutSite.anchor())
                                          );
                                          if (previous == null || !hold.equals(previous.reason())) {
                                             ColonyAutopilot.LOGGER
                                                .info(
                                                   "[{}] {} postponed at {} · {}",
                                                   new Object[]{colony.getName(), step.name(), hutSite.anchor().toShortString(), hold}
                                                );
                                          }

                                          this.planning.invalidate(key);
                                          return;
                                       }

                                       GrowthDirector.MaterialPlacement universityWait = materialHolds.get(ModBlocks.blockHutUniversity);
                                       if (hutBlock != ModBlocks.blockHutUniversity
                                          && hutBlock != ModBlocks.blockHutBuilder
                                          && hutBlock != ModBlocks.blockHutHome
                                          && universityWait != null
                                          && this.earlyUniversityDue(colony)
                                          && universityStaffingHold(colony) == null
                                          && hutSupply(colony, ModBlocks.blockHutUniversity) != null
                                          && this.upgrades
                                             .constructionPreflight()
                                             .competesWithUniversity(colony, hutSite.anchor(), hutBlock, universityWait.site())) {
                                          return;
                                       }

                                       materialHolds.remove(hutBlock);
                                    }

                                    BlockState state = (BlockState)hutBlock.defaultBlockState()
                                       .setValue(AbstractColonyBlock.FACING, chosenPose.rotation().rotate(chosenPose.mirror().mirror(authoredFacing)));
                                    if (constraint == null
                                       || SiteSelector.insideRegion(
                                          constraint.region(),
                                          hutSite.anchor(),
                                          options.get(site.facing()),
                                          futureFootprints.get(site.facing()),
                                          blueprint.getSizeY()
                                       )) {
                                       boolean realistic = AutopilotConfig.realisticProgression(colony);
                                       boolean requiresHutItem = AutopilotConfig.requiresHutItem(colony);
                                       if (requiresHutItem) {
                                          AddonApi.Region region = constraint == null ? null : constraint.region();
                                          SiteSelector.Placement kitPlot = options.get(site.facing());
                                          SiteSelector.Footprint future = futureFootprints.get(site.facing());
                                          int kitMinX = Math.min(
                                             hutSite.anchor().getX() - kitPlot.offsetX(),
                                             future == null ? Integer.MAX_VALUE : hutSite.anchor().getX() + future.minX()
                                          );
                                          int kitMinZ = Math.min(
                                             hutSite.anchor().getZ() - kitPlot.offsetZ(),
                                             future == null ? Integer.MAX_VALUE : hutSite.anchor().getZ() + future.minZ()
                                          );
                                          int kitMaxX = Math.max(
                                             hutSite.anchor().getX() - kitPlot.offsetX() + kitPlot.sizeX() - 1,
                                             future == null ? Integer.MIN_VALUE : hutSite.anchor().getX() + future.maxX()
                                          );
                                          int kitMaxZ = Math.max(
                                             hutSite.anchor().getZ() - kitPlot.offsetZ() + kitPlot.sizeZ() - 1,
                                             future == null ? Integer.MIN_VALUE : hutSite.anchor().getZ() + future.maxZ()
                                          );
                                          GrowthDirector.KitGoal kitGoal = constraint != null && constraint.external()
                                             ? null
                                             : new GrowthDirector.KitGoal(
                                                hutSite.anchor().immutable(),
                                                state,
                                                level.getBlockState(hutSite.anchor()),
                                                pack.getName(),
                                                levelOnePath,
                                                rotations.get(site.facing()),
                                                action,
                                                region,
                                                step,
                                                List.copyOf(GrowthProfiles.stylePacks(colony, step)),
                                                colony.getStructurePack(),
                                                DashboardSiteSettings.preferred(colony, hutId),
                                                (int)colony.getServerBuildingManager()
                                                   .getBuildings()
                                                   .values()
                                                   .stream()
                                                   .filter(
                                                      building -> building.getBuildingType().getBuildingBlock() == hutBlock
                                                         && !UpgradeDirector.tornDown(building)
                                                   )
                                                   .count(),
                                                new SiteSelector.Footprint(kitMinX, kitMinZ, kitMaxX, kitMaxZ),
                                                new WeakReference<>(pack)
                                             );
                                          GrowthDirector.KitGoal previousGoal = CURRENT_KIT_GOAL.get();

                                          String hold;
                                          try {
                                             CURRENT_KIT_GOAL.set(kitGoal);
                                             hold = paidHutPlacement(
                                                colony, level, hutSite.anchor(), state, pack, levelOnePath, rotations.get(site.facing()), action, region
                                             );
                                          } finally {
                                             if (previousGoal == null) {
                                                CURRENT_KIT_GOAL.remove();
                                             } else {
                                                CURRENT_KIT_GOAL.set(previousGoal);
                                             }
                                          }

                                          if (hold != null) {
                                             this.materialPlacements
                                                .computeIfAbsent(key, ignored -> new HashMap<>())
                                                .put(
                                                   hutBlock,
                                                   new GrowthDirector.MaterialPlacement(
                                                      level.getGameTime() + 120L, "Hut item · " + hold, hutSite.anchor(), kitGoal
                                                   )
                                                );
                                             this.planning.invalidate(key);
                                             return;
                                          }

                                          Map<Block, GrowthDirector.MaterialPlacement> holds = this.materialPlacements.get(key);
                                          if (holds != null) {
                                             holds.remove(hutBlock);
                                          }
                                       } else if (!this.placeAssistedHut(
                                          colony,
                                          level,
                                          hutSite.anchor(),
                                          state,
                                          pack,
                                          levelOnePath,
                                          rotations.get(site.facing()),
                                          constraint != null || commitment != null
                                       )) {
                                          return;
                                       }

                                       if (commitment != null) {
                                          SpatialCommitments.get(level).put(colony.getID(), commitment);
                                          CoordinatedSites.report(
                                             colony, step.name() + " · reserved site, native foundation and access to " + commitment.join().toShortString()
                                          );
                                       }

                                       this.planning.invalidate(key);
                                       if (action != null && colony.getServerBuildingManager().getBuilding(hutSite.anchor()) != null) {
                                          StrategicGovernor.dispatched(
                                             colony,
                                             action,
                                             step.name(),
                                             level.getGameTime(),
                                             hutSite.anchor().asLong()
                                                + "|"
                                                + ColonyPlanning.id(hutBlock)
                                                + (AdaptiveDevelopment.enabled(colony) ? "|1|-1" : "|0|-1")
                                          );
                                       }

                                       if (selectedSite != null
                                          && playerSite != null
                                          && playerSite.equals(DashboardSiteSettings.preferred(colony, hutId))
                                          && colony.getServerBuildingManager().getBuilding(hutSite.anchor()) != null) {
                                          DashboardSiteSettings.setPlot(colony, hutId, null);
                                          ColonyDashboard.invalidate(colony);
                                       }

                                       SiteSelector.Placement chosen = options.get(site.facing());
                                       int zeroX = site.anchor().getX() - chosen.offsetX();
                                       int zeroZ = site.anchor().getZ() - chosen.offsetZ();
                                       SiteSelector.Footprint plot = new SiteSelector.Footprint(
                                          zeroX, zeroZ, zeroX + chosen.sizeX() - 1, zeroZ + chosen.sizeZ() - 1
                                       );
                                       List<SiteSelector.Footprint> obstacles = new ArrayList<>(this.sacredGround(colony, null, hutSite.anchor()));

                                       for (IBuilding building : colony.getServerBuildingManager().getBuildings().values()) {
                                          if (!building.getPosition().equals(hutSite.anchor())) {
                                             obstacles.add(SiteSelector.boxOf(building));
                                          }
                                       }

                                       reserved.put(hutSite.anchor(), plot);
                                       ColonyGrounds.get(level).setAnchorOffset(colony.getID(), hutSite.anchor(), anchorOffset);
                                       ColonyGrounds.get(level).setFront(colony.getID(), hutSite.anchor(), site.facing());
                                       Map<Block, Integer> strikesForColony = this.plotFailStrikes.get(key);
                                       if (strikesForColony != null && !onPad) {
                                          strikesForColony.remove(hutBlock);
                                       }

                                       Map<Block, Integer> parksForColony = this.fullParks.get(key);
                                       if (parksForColony != null) {
                                          parksForColony.remove(hutBlock);
                                       }

                                       if (selfBuilding) {
                                          this.rescueRefusedAt.remove(key);
                                          this.builderRescue.remove(key);
                                       } else {
                                          GrowthDirector.Rescue held = this.builderRescue.get(key);
                                          if (held != null && held.stepName().equals(step.name())) {
                                             this.builderRescue.remove(key);
                                          }
                                       }

                                       if (keystone) {
                                          this.universityWidened.remove(key);
                                       }

                                       Map<Block, SiteSelector.Footprint> terraformRects = this.lastTerraform.get(key);
                                       if (terraformRects != null) {
                                          terraformRects.remove(hutBlock);
                                       }

                                       Map<Block, SiteSelector.Result> placedAnchors = this.terraformAnchors.get(key);
                                       if (placedAnchors != null) {
                                          placedAnchors.remove(hutBlock);
                                       }

                                       this.lastPlacement.put(key, level.getGameTime());
                                       BuilderCap.started(colony, level, BuilderCap.Kind.PLACEMENT);
                                       Direction towardCentre = SiteSelector.facingToward(colony.getCenter(), hutSite.anchor().getX(), hutSite.anchor().getZ());
                                       ColonyAutopilot.LOGGER
                                          .info(
                                             "[{}] placed {} at {}, its {} {}{}",
                                             new Object[]{
                                                colony.getName(),
                                                step.name(),
                                                hutSite.anchor().toShortString(),
                                                front != null ? "entrance" : "hut face",
                                                site.facing() == towardCentre
                                                   ? "toward the centre (" + site.facing() + ")"
                                                   : "to the " + site.facing() + " (the centre lies " + towardCentre + " — no rotation toward it fit the plot)",
                                                lift == 0 ? "" : " (" + (lift > 0 ? "lifted " + lift : "sunk " + -lift) + " for the style's ground line)"
                                             }
                                          );
                                       if (commitment == null) {
                                          int evicted = 0;
                                          Map<BlockPos, List<BlockPos>> roads = this.roadsOf(colony, level);

                                          for (Entry<BlockPos, List<BlockPos>> road : roads.entrySet()) {
                                             List<BlockPos> inside = new ArrayList<>();

                                             for (BlockPos block : road.getValue()) {
                                                if (plot.intersects(block.getX(), block.getZ(), block.getX(), block.getZ())) {
                                                   inside.add(block);
                                                }
                                             }

                                             if (!inside.isEmpty()) {
                                                Set<BlockPos> kept = new HashSet<>(VillagePaths.erase(level, colony, inside, Set.of(), Set.of()));
                                                List<BlockPos> lifted = new ArrayList<>();

                                                for (BlockPos block : inside) {
                                                   if (!kept.contains(block)) {
                                                      lifted.add(block);
                                                   }
                                                }

                                                road.getValue().removeAll(lifted);
                                                evicted += lifted.size();
                                                this.requeueDependents(colony, roads, road.getKey(), lifted);
                                                IBuilding roadOwner = (IBuilding)colony.getServerBuildingManager().getBuilding(road.getKey());
                                                if (roadOwner != null && roadOwner.getBuildingLevel() > 0) {
                                                   this.pendingRoadReconnects.add(roadOwner);
                                                }
                                             }
                                          }

                                          if (evicted > 0) {
                                             this.bootChanged.add(key);
                                             this.saveRoads(colony, level);
                                          }

                                          for (int ex = plot.minX() - 1; ex <= plot.maxX() + 1; ex++) {
                                             for (int ez = plot.minZ() - 1; ez <= plot.maxZ() + 1; ez++) {
                                                if (WorldUtil.isChunkLoaded(level, ex >> 4, ez >> 4)) {
                                                   BlockPos cap = new BlockPos(ex, SiteSelector.groundHeight(level, ex, ez) - 1, ez);
                                                   if (VillagePaths.dismantleLamp(level, cap, false)) {
                                                      evicted += 4;
                                                   }
                                                }
                                             }
                                          }

                                          if (evicted > 0) {
                                             ColonyAutopilot.LOGGER
                                                .debug(
                                                   "[{}] cleared {} blocks of the village's own roads and lamps from the {}'s plot — nothing stands where the walls will",
                                                   new Object[]{colony.getName(), evicted, step.name()}
                                                );
                                          }

                                          if (AutopilotConfig.get(colony, AutopilotConfig.TERRAFORM_ENABLED)) {
                                             VillageGrounds.SkirtResult skirt = VillageGrounds.smoothSkirt(
                                                level,
                                                plot,
                                                site.anchor().getY() - 1,
                                                skirtKeepOut(level, colony, plot, obstacles),
                                                this.roadBand(colony, level)
                                             );
                                             if (skirt.total() > 0) {
                                                ColonyAutopilot.LOGGER
                                                   .debug(
                                                      "[{}] smoothed {} blocks around the {}'s plot — walkable from the first day",
                                                      new Object[]{colony.getName(), skirt.total(), step.name()}
                                                   );
                                             }
                                          }

                                          if (roadsDelegated(colony)
                                             && AutopilotConfig.get(colony, AutopilotConfig.BUILD_PATHS)
                                             && !this.liftedRoads.contains(key)) {
                                             BlockPos doorColumn = front != null
                                                ? site.anchor()
                                                   .offset(
                                                      StructureTemplate.transform(front.doorOffset(), chosenPose.mirror(), chosenPose.rotation(), BlockPos.ZERO)
                                                   )
                                                : site.anchor();

                                             int toFrontEdge = switch (site.facing()) {
                                                case NORTH -> doorColumn.getZ() - zeroZ;
                                                case SOUTH -> zeroZ + chosen.sizeZ() - 1 - doorColumn.getZ();
                                                case WEST -> doorColumn.getX() - zeroX;
                                                case EAST -> zeroX + chosen.sizeX() - 1 - doorColumn.getX();
                                                default -> Math.max(chosen.sizeX(), chosen.sizeZ()) / 2;
                                             };
                                             BlockPos pathStart = new BlockPos(doorColumn.getX(), site.anchor().getY(), doorColumn.getZ())
                                                .relative(site.facing(), toFrontEdge + 1);
                                             IBuilding hall = (IBuilding)colony.getServerBuildingManager().getTownHall();
                                             BlockPos centre = colony.getCenter();
                                             SiteSelector.Footprint hallBox = hall != null ? SiteSelector.boxOf(hall) : null;
                                             this.carveDoorstepRoad(
                                                colony,
                                                level,
                                                hutSite.anchor(),
                                                pathStart,
                                                site.facing(),
                                                plot,
                                                centre,
                                                SiteSelector.yardTop(level, ColonyGrounds.get(level), colony.getID(), centre, hallBox),
                                                hallBox,
                                                obstacles,
                                                8,
                                                false
                                             );
                                          }

                                          if (hutBlock == ModBlocks.blockHutFisherman) {
                                             List<SiteSelector.Footprint> pondObstacles = new ArrayList<>(obstacles);
                                             pondObstacles.addAll(doorsteps);
                                             FishingPond.ensure(
                                                level, colony, hutSite.anchor(), plot, site.facing(), pondObstacles, this.roadBand(colony, level)
                                             );
                                          }

                                          IBuilding placedFarm = hutBlock == ModBlocks.blockHutFarmer
                                                && AutopilotConfig.get(colony, AutopilotConfig.FARM_FIELDS)
                                             ? (IBuilding)colony.getServerBuildingManager().getBuilding(hutSite.anchor())
                                             : null;
                                          if (placedFarm != null) {
                                             List<SiteSelector.Footprint> fieldObstacles = new ArrayList<>(obstacles);
                                             fieldObstacles.add(plot);
                                             fieldObstacles.addAll(doorsteps);
                                             FarmFields.layNaturalField(level, colony, placedFarm, fieldObstacles, this.roadBand(colony, level));
                                          }

                                          if (hutBlock == ModBlocks.blockHutLumberjack) {
                                             ForesterGrove.ensure(level, colony, site.anchor(), plot, obstacles);
                                          }

                                          if (!realistic
                                             && hutBlock == ModBlocks.blockHutUniversity
                                             && AutopilotConfig.get(colony, AutopilotConfig.INSTANT_UNIVERSITY)
                                             && AutopilotConfig.get(colony, AutopilotConfig.AUTO_UPGRADE_ENABLED)) {
                                             this.grantFirstLevel(colony, level, hutSite.anchor(), pack, levelOnePath, chosenPose);
                                          }
                                       }
                                    }
                                 }
                              }
                           }
                        }
                     }
                  }
               }
            }
         }
      }
   }

   private void learnAnchorOffset(IColony colony, ServerLevel level, IBuilding building) {
      BlockPos anchor = building.getPosition();
      GlobalPos here = GlobalPos.of(level.dimension(), anchor);
      long now = level.getGameTime();
      Long retryAt = this.offsetLearning.get(here);
      if (retryAt == null || now >= retryAt) {
         this.offsetLearning.put(here, now + 6000L);
         int colonyId = colony.getID();
         String blueprintPath = DamageWatch.pathForLevel(building.getBlueprintPath(), Math.max(1, building.getBuildingLevel()));
         ServerFutureProcessor.queueBlueprint(
            new BlueprintProcessingData(
               StructurePacks.getBlueprintFuture(building.getStructurePack(), blueprintPath, true, level.registryAccess()).exceptionally(failure -> null),
               level,
               blueprint -> {
                  try {
                     if (blueprint == null) {
                        int misses = this.offsetMisses.merge(here, 1, Integer::sum);
                        if (misses >= 3) {
                           this.offsetLearning.put(here, Long.MAX_VALUE);
                           ColonyAutopilot.LOGGER
                              .warn(
                                 "[{}] the {}'s blueprint cannot be read (pack '{}', path '{}') — its ground line stays unknown this session; grading and doorstep work assume the block under the hut (fix the pack or path)",
                                 new Object[]{colony.getName(), SiteSelector.plainName(building), building.getStructurePack(), blueprintPath}
                              );
                           if (building.getBuildingType().getBuildingBlock() == ModBlocks.blockHutTownHall) {
                              this.townHallAproned.put(ColonyAutopilot.colonyKey(colony), anchor);
                           }
                        } else {
                           ColonyAutopilot.LOGGER
                              .debug(
                                 "[{}] could not read the {}'s blueprint (pack '{}', path '{}') — its ground line stays unknown; retrying in five game-minutes",
                                 new Object[]{colony.getName(), building.getBuildingDisplayName(), building.getStructurePack(), blueprintPath}
                              );
                        }

                        return;
                     }

                     this.offsetLearning.remove(here);
                     this.offsetMisses.remove(here);
                     int offset = BlueprintTagUtils.getGroundAnchorOffset(blueprint, 1);
                     ColonyGrounds.get(level).setAnchorOffset(colonyId, anchor, offset);
                     if (offset != 1) {
                        ColonyAutopilot.LOGGER
                           .info(
                              "[{}] the {} stands {} block(s) above its ground line (its style's blueprint says so) — grading and doorstep work use that line from now on",
                              new Object[]{colony.getName(), building.getBuildingDisplayName(), offset}
                           );
                     }

                     if ((AutopilotConfig.get(colony, AutopilotConfig.BUILD_PATHS) || this.apronOwed.contains(building)) && building.getBuildingLevel() > 0) {
                        this.pendingRoadReconnects.add(building);
                     }
                  } catch (Exception e) {
                     ColonyAutopilot.LOGGER
                        .warn("[{}] learning the {}'s ground line failed", new Object[]{colony.getName(), SiteSelector.plainName(building), e});
                  }
               }
            )
         );
      }
   }

   private void grantFirstLevel(IColony colony, ServerLevel level, BlockPos anchor, StructurePackMeta pack, String blueprintPath, RotationMirror rotationMirror) {
      ServerFutureProcessor.queueBlueprint(
         new BlueprintProcessingData(
            StructurePacks.getBlueprintFuture(pack.getName(), blueprintPath, level.registryAccess()),
            level,
            loaded -> {
               try {
                  IBuilding building = (IBuilding)colony.getServerBuildingManager().getBuilding(anchor);
                  if (loaded == null || building == null || building.getBuildingLevel() > 0) {
                     return;
                  }

                  building.setRotationMirror(rotationMirror);
                  building.setBuildingLevel(1);
                  building.onUpgradeComplete(loaded, 1);

                  for (WorkOrderBuilding order : List.copyOf(colony.getWorkManager().getWorkOrdersOfType(WorkOrderBuilding.class))) {
                     if (order.getLocation().equals(anchor)) {
                        colony.getWorkManager().removeWorkOrder(order.getID());
                     }
                  }

                  if (this.upgrades != null) {
                     this.upgrades.scheduleRepair(colony, building.getID());
                  }

                  this.pendingRoadReconnects.add(building);
                  ColonyAutopilot.LOGGER
                     .info(
                        "[{}] the {} opened at level 1 — research starts now, and the builders raise its walls around the scholars",
                        colony.getName(),
                        building.getBuildingDisplayName()
                     );
               } catch (Exception e) {
                  ColonyAutopilot.LOGGER.warn("[{}] opening the university at level 1 failed at {}", new Object[]{colony.getName(), anchor.toShortString(), e});
               }
            }
         )
      );
   }

   List<SiteSelector.Footprint> doorstepZones(IColony colony, ServerLevel level) {
      return this.doorstepZones(colony, level, null);
   }

   private List<SiteSelector.Footprint> doorstepZones(IColony colony, ServerLevel level, BlockPos sharedGateEntrance) {
      List<SiteSelector.Footprint> zones = new ArrayList<>();
      ColonyGrounds grounds = ColonyGrounds.get(level);
      Map<BlockPos, SiteSelector.Footprint> reserved = this.reservedPlots.getOrDefault(ColonyAutopilot.colonyKey(colony), Map.of());
      Map<BlockPos, List<BlockPos>> roads = this.roadsOf(colony, level);

      for (IBuilding building : colony.getServerBuildingManager().getBuildings().values()) {
         BlockPos anchor = building.getPosition();
         if (!anchor.equals(sharedGateEntrance)) {
            SiteSelector.Footprint box = reserved.containsKey(anchor) ? reserved.get(anchor) : SiteSelector.boxOf(building);
            Direction front = null;
            List<BlockPos> road = roads.get(anchor);
            if (road != null && !road.isEmpty()) {
               BlockPos first = road.get(0);
               boolean withinX = first.getX() >= box.minX() && first.getX() <= box.maxX();
               boolean withinZ = first.getZ() >= box.minZ() && first.getZ() <= box.maxZ();
               if (withinX && first.getZ() >= box.minZ() - 2 && first.getZ() < box.minZ()) {
                  front = Direction.NORTH;
               } else if (withinX && first.getZ() <= box.maxZ() + 2 && first.getZ() > box.maxZ()) {
                  front = Direction.SOUTH;
               } else if (withinZ && first.getX() >= box.minX() - 2 && first.getX() < box.minX()) {
                  front = Direction.WEST;
               } else if (withinZ && first.getX() <= box.maxX() + 2 && first.getX() > box.maxX()) {
                  front = Direction.EAST;
               }
            }

            if (front == null) {
               BlockState hut = WorldUtil.isChunkLoaded(level, anchor.getX() >> 4, anchor.getZ() >> 4) ? level.getBlockState(anchor) : null;
               front = grounds.front(
                  colony.getID(), anchor, hut != null && hut.hasProperty(AbstractBlockHut.FACING) ? (Direction)hut.getValue(AbstractBlockHut.FACING) : null
               );
            }

            if (front != null) {
               zones.add(switch (front) {
                  case NORTH -> new SiteSelector.Footprint(box.minX(), box.minZ() - 8, box.maxX(), box.minZ() - 1);
                  case SOUTH -> new SiteSelector.Footprint(box.minX(), box.maxZ() + 1, box.maxX(), box.maxZ() + 8);
                  case WEST -> new SiteSelector.Footprint(box.minX() - 8, box.minZ(), box.minX() - 1, box.maxZ());
                  default -> new SiteSelector.Footprint(box.maxX() + 1, box.minZ(), box.maxX() + 8, box.maxZ());
               });
            }
         }
      }

      return zones;
   }

   private static SiteSelector.Footprint withDoorstep(SiteSelector.Footprint plot, Direction facing) {
      return switch (facing) {
         case NORTH -> new SiteSelector.Footprint(plot.minX(), plot.minZ() - 8, plot.maxX(), plot.maxZ());
         case SOUTH -> new SiteSelector.Footprint(plot.minX(), plot.minZ(), plot.maxX(), plot.maxZ() + 8);
         case WEST -> new SiteSelector.Footprint(plot.minX() - 8, plot.minZ(), plot.maxX(), plot.maxZ());
         default -> new SiteSelector.Footprint(plot.minX(), plot.minZ(), plot.maxX() + 8, plot.maxZ());
      };
   }

   Set<Long> roadBand(IColony colony, ServerLevel level) {
      Set<Long> band = new HashSet<>();

      for (List<BlockPos> road : this.roadsOf(colony, level).values()) {
         for (BlockPos block : road) {
            for (int dx = -1; dx <= 1; dx++) {
               for (int dz = -1; dz <= 1; dz++) {
                  band.add(BlockPos.asLong(block.getX() + dx, 0, block.getZ() + dz));
               }
            }
         }
      }

      return band;
   }

   private int queueRoads(IColony colony) {
      int queued = 0;

      for (IBuilding building : colony.getServerBuildingManager().getBuildings().values()) {
         if (building.getBuildingLevel() > 0) {
            this.pendingRoadReconnects.add(building);
            queued++;
         }
      }

      return queued;
   }

   private void drainRoadReconnects() {
      if (!this.reconnectLater.isEmpty()) {
         this.pendingRoadReconnects.addAll(this.reconnectLater);
         this.reconnectLater.clear();
      }

      Iterator<IBuilding> queue = this.pendingRoadReconnects.iterator();
      int budget = 2;

      while (queue.hasNext() && budget-- > 0) {
         IBuilding building = queue.next();
         queue.remove();
         if (building.getColony() != null
            && building.getColony().getServerBuildingManager().getBuilding(building.getPosition()) == building
            && IColonyManager.getInstance().getColonyByWorld(building.getColony().getID(), building.getColony().getWorld()) == building.getColony()) {
            this.lastCarveSpent = 0;

            try {
               if ((!CoordinatedSites.enabled(building.getColony()) || SpatialCommitments.plan(building.getColony(), building.getID()) == null)
                  && this.apronOwed.contains(building)
                  && this.apronFirstBuild(building)) {
                  this.apronOwed.remove(building);
               }

               if (roadsDelegated(building.getColony())
                  && AutopilotConfig.get(building.getColony(), AutopilotConfig.BUILD_PATHS)
                  && !this.liftedRoads.contains(ColonyAutopilot.colonyKey(building.getColony()))) {
                  this.reconnectRoad(building);
               }

               this.outfitWorkplace(building);
            } catch (Exception e) {
               ColonyAutopilot.LOGGER.warn("Road reconnect / workplace outfit failed for {}", building.getID(), e);
            }

            if (this.lastCarveSpent > 10000) {
               break;
            }
         }
      }
   }

    private static List<SiteSelector.Footprint> skirtKeepOut(final ServerLevel level, final IColony colony,
      final SiteSelector.Footprint plot, final List<SiteSelector.Footprint> boxes)
    {
        final List<SiteSelector.Footprint> keepOut = new ArrayList<>(boxes);
        keepOut.addAll(SiteSelector.foreignClaims(level, colony, plot.minX() - 40, plot.minZ() - 40, plot.maxX() + 40, plot.maxZ() + 40));
        return keepOut;
    }

   private boolean apronFirstBuild(IBuilding building) {
      IColony colony = building.getColony();
      if (colony != null && AutopilotConfig.get(colony, AutopilotConfig.TERRAFORM_ENABLED) && colony.getWorld() instanceof ServerLevel level) {
         ColonyGrounds grounds = ColonyGrounds.get(level);
         if (!grounds.hasAnchorOffset(colony.getID(), building.getPosition())) {
            this.learnAnchorOffset(colony, level, building);
            return false;
         }

         List<SiteSelector.Footprint> others = new ArrayList<>(this.sacredGround(colony, null, building.getID()));

         for (IBuilding other : colony.getServerBuildingManager().getBuildings().values()) {
            if (other != building) {
               others.add(SiteSelector.boxOf(other));
            }
         }

         int ground = building.getPosition().getY() - grounds.anchorOffset(colony.getID(), building.getPosition(), 1);
         VillageGrounds.SkirtResult skirt = VillageGrounds.smoothSkirt(
            level, SiteSelector.boxOf(building), ground, skirtKeepOut(level, colony, SiteSelector.boxOf(building), others), this.roadBand(colony, level)
         );
         if (skirt.total() > 0) {
            ColonyAutopilot.LOGGER
               .info(
                  "[{}] smoothed {} blocks around the {} you placed — a hand-placed hut gets its apron once its first level stands",
                  new Object[]{colony.getName(), skirt.total(), building.getBuildingDisplayName()}
               );
         }

         return true;
      } else {
         return true;
      }
   }

   private void outfitWorkplace(IBuilding building) {
      if (building.getBuildingLevel() > 0
         && building.getColony() != null
         && building.getColony().getWorld() instanceof ServerLevel level
         && WorldUtil.isChunkLoaded(level, building.getPosition().getX() >> 4, building.getPosition().getZ() >> 4)) {
         IColony colony = building.getColony();
         if (AutopilotConfig.get(colony, AutopilotConfig.FARM_FIELDS) && building instanceof BuildingFarmer) {
            FarmFields.ensure(level, colony, building, this.obstaclesAround(building), this.roadBand(colony, level));
         } else if (AutopilotConfig.get(colony, AutopilotConfig.FARM_FIELDS) && building instanceof BuildingPlantation) {
            PlantationFields.ensure(level, colony, building, this.obstaclesAround(building), this.roadBand(colony, level));
         } else if (AutopilotConfig.get(colony, AutopilotConfig.STARTER_ANIMALS) && Paddocks.keepsAnimals(building)) {
            Paddocks.ensure(level, colony, building);
         } else if (building.getBuildingType().getBuildingBlock() == ModBlocks.blockHutGuardTower) {
            this.balanceGuardTower(colony, building);
         } else if (building.getBuildingType().getBuildingBlock() == ModBlocks.blockHutBarracksTower && this.guardStaffingLive(colony) && !handHired(building)) {
            setAutopilotPosts(building);
         } else if (building.getBuildingType().getBuildingBlock() == ModBlocks.blockHutFisherman) {
            BlockState hutState = level.getBlockState(building.getPosition());
            if (hutState.hasProperty(AbstractBlockHut.FACING)) {
               FishingPond.ensure(
                  level,
                  colony,
                  building.getPosition(),
                  SiteSelector.boxOf(building),
                  ColonyGrounds.get(level).front(colony.getID(), building.getPosition(), (Direction)hutState.getValue(AbstractBlockHut.FACING)),
                  this.obstaclesAround(building),
                  this.roadBand(colony, level)
               );
            }
         } else if (building.getBuildingType().getBuildingBlock() == ModBlocks.blockHutSifter) {
            MinimumStockModule stock = (MinimumStockModule)building.getModule(MinimumStockModule.class);
            if (stock != null) {
               ProvidenceSweep.addStockLine(building, stock, new ItemStack(com.minecolonies.api.items.ModItems.sifterMeshString), 1);
               ProvidenceSweep.addStockLine(building, stock, new ItemStack(Items.SAND), 2);
               ProvidenceSweep.addStockLine(building, stock, new ItemStack(Items.GRAVEL), 2);
               ColonyAutopilot.LOGGER.info("[{}] the sifter's supplies are on standing order — mesh, sand and gravel", colony.getName());
            }
         } else if (building.getBuildingType().getBuildingBlock() == ModBlocks.blockHutNetherWorker
            && building instanceof BuildingNetherWorker nether
            && nether.getPortalLocation() == null) {
            ColonyAutopilot.LOGGER
               .warn(
                  "[{}] the nether worker's hut has NO portal tag in its blueprint — he will never travel; the structure pack needs a 'portal' tag",
                  colony.getName()
               );
         }

         if (building.getBuildingType().getBuildingBlock() == ModBlocks.blockHutLumberjack) {
            MinimumStockModule stock = (MinimumStockModule)building.getModule(MinimumStockModule.class);
            if (stock != null) {
               ProvidenceSweep.addStockLine(building, stock, new ItemStack(Items.OAK_SAPLING), 1);
            }

            ForesterGrove.ensure(level, colony, building.getPosition(), SiteSelector.boxOf(building), this.obstaclesAround(building));
         }

         if (building.getBuildingType().getBuildingBlock() == ModBlocks.blockHutHospital) {
            MinimumStockModule stock = (MinimumStockModule)building.getModule(MinimumStockModule.class);
            if (stock != null) {
               ProvidenceSweep.addStockLine(building, stock, new ItemStack(Items.POPPY), 1);
               ProvidenceSweep.addStockLine(building, stock, new ItemStack(Items.DANDELION), 1);
               ProvidenceSweep.addStockLine(building, stock, new ItemStack(Items.HONEY_BOTTLE), 1);
               ProvidenceSweep.addStockLine(building, stock, new ItemStack(Items.GOLDEN_APPLE), 1);
               ColonyAutopilot.LOGGER
                  .info("[{}] the hospital's cure cabinet is on standing order — every disease's items wait before anyone falls ill", colony.getName());
            }
         }

         if (building.getBuildingType().getBuildingBlock() == ModBlocks.blockHutGraveyard) {
            if (AutopilotConfig.live(colony, AutopilotConfig.NO_GRAVES)) {
               WorkerBuildingModule crew = (WorkerBuildingModule)building.getModule(WorkerBuildingModule.class);
               if (crew != null) {
                  for (ICitizenData undertaker : crew.getAssignedCitizen()) {
                     if (ProviderMilitary.changeHold(undertaker, MilitaryApi.CitizenOperation.TRANSFER, null, null) == null) {
                        crew.removeCitizen(undertaker);
                     }
                  }

                  crew.setHiringMode(HiringMode.LOCKED);
               }
            } else {
               WorkerBuildingModule crew = (WorkerBuildingModule)building.getModule(WorkerBuildingModule.class);
               if (crew != null && crew.getHiringMode() == HiringMode.LOCKED) {
                  crew.setHiringMode(HiringMode.DEFAULT);
               }
            }
         }

         if (building instanceof BuildingComposter composter && composter.getBarrels().isEmpty()) {
            ColonyAutopilot.LOGGER
               .warn(
                  "[{}] the composter's hut has NO barrels in its blueprint — he can never compost; the structure pack needs blockBarrel positions",
                  colony.getName()
               );
         }

         if (building instanceof BuildingConcreteMixer mixer && mixer.getMaxConcretePlaced() == 0) {
            ColonyAutopilot.LOGGER
               .warn(
                  "[{}] the concrete mixer's hut has NO flowing-water channel in its blueprint — powder can never harden; the structure pack needs water positions",
                  colony.getName()
               );
         }

         if (building instanceof BuildingAlchemist alchemist) {
            if (alchemist.getAllSoilPositions().isEmpty()) {
               ColonyAutopilot.LOGGER
                  .warn(
                     "[{}] the alchemist's hut has NO soul sand plots in its blueprint — netherwart can never grow; the structure pack needs soul sand positions",
                     colony.getName()
                  );
            }

            if (alchemist.getAllBrewingStandPositions().isEmpty()) {
               ColonyAutopilot.LOGGER
                  .warn(
                     "[{}] the alchemist's hut has NO brewing stands in its blueprint — potions can never brew; the structure pack needs brewing stands",
                     colony.getName()
                  );
            }
         }

         if (building.getBuildingType().getBuildingBlock() == ModBlocks.blockHutEnchanter) {
            MinimumStockModule stock = (MinimumStockModule)building.getModule(MinimumStockModule.class);
            if (stock != null) {
               ProvidenceSweep.addStockLine(building, stock, new ItemStack(Items.BOOK), 1);
            }
         }

         enrollEnchanterStations(colony, building);
      }
   }

   private static void enrollEnchanterStations(IColony colony, IBuilding completed) {
      if (AutopilotConfig.get(colony, AutopilotConfig.ENCHANTER_STATIONS)) {
         if (completed.getBuildingType().getBuildingBlock() != ModBlocks.blockHutEnchanter) {
            if (stationEligible(completed)) {
               for (IBuilding other : colony.getServerBuildingManager().getBuildings().values()) {
                  if (other.getBuildingType().getBuildingBlock() == ModBlocks.blockHutEnchanter && other.getBuildingLevel() > 0) {
                     EnchanterStationsModule stations = (EnchanterStationsModule)other.getModule(EnchanterStationsModule.class);
                     if (stations != null && !stations.getBuildingsToGatherFrom().contains(completed.getID())) {
                        stations.addWorker(completed.getID());
                     }
                  }
               }
            }
         } else {
            EnchanterStationsModule stations = (EnchanterStationsModule)completed.getModule(EnchanterStationsModule.class);
            if (stations != null) {
               Set<BlockPos> held = stations.getBuildingsToGatherFrom();
               int enrolled = 0;

               for (IBuilding colleague : colony.getServerBuildingManager().getBuildings().values()) {
                  if (stationEligible(colleague) && !held.contains(colleague.getID())) {
                     stations.addWorker(colleague.getID());
                     enrolled++;
                  }
               }

               if (enrolled > 0) {
                  ColonyAutopilot.LOGGER.info("[{}] the enchanter now draws experience from {} more workplace(s)", colony.getName(), enrolled);
               }
            }
         }
      }
   }

    private static boolean stationEligible(final IBuilding building)
    {
        return building.getBuildingLevel() > 0
              && building.getBuildingType().getBuildingBlock() != ModBlocks.blockHutEnchanter
              && !(building instanceof BuildingBuilder)
              && !(building instanceof AbstractBuildingGuards)
              && building.getModule(WorkerBuildingModule.class) != null;
    }

   private void tendEnchanterStations(IColony colony, IBuilding enchanter) {
      EnchanterStationsModule stations = (EnchanterStationsModule)enchanter.getModule(EnchanterStationsModule.class);
      if (stations != null) {
         Set<BlockPos> assigned = stations.getBuildingsToGatherFrom();
         int enrolled = 0;

         for (IBuilding colleague : colony.getServerBuildingManager().getBuildings().values()) {
            if (stationEligible(colleague) && !assigned.contains(colleague.getID()) && !colleague.getAllAssignedCitizen().isEmpty()) {
               stations.addWorker(colleague.getID());
               enrolled++;
            }
         }

         if (enrolled > 0) {
            ColonyAutopilot.LOGGER.debug("[{}] the enchanter's station list had lost {} workplaces — re-enrolled them", colony.getName(), enrolled);
         }
      }
   }

   private void balanceGuardTower(IColony colony, IBuilding tower) {
      if (!ProviderMilitary.authoritative(colony)) {
         JobEntry standing = decidedGuardType(tower);
         if (standing != null) {
            if (tower.getAllAssignedCitizen().isEmpty() && !onAuto(tower, standing)) {
               this.postGuardTower(colony, tower, standing);
            }
         } else {
            JobEntry kept = null;
            JobEntry onDuty = null;
            int openStamped = 0;
            boolean anyClosed = false;
            boolean newerClosed = false;

            for (GuardBuildingModule module : tower.getModulesByType(GuardBuildingModule.class)) {
               boolean everyVersion = module.getJobEntry() == ModJobs.knight.get() || module.getJobEntry() == ModJobs.archer.get();
               if (module.getHiringMode() == HiringMode.MANUAL) {
                  anyClosed = true;
                  newerClosed |= !everyVersion;
               } else if (everyVersion) {
                  openStamped++;
                  kept = module.getJobEntry();
               } else if (!module.getAssignedCitizen().isEmpty()) {
                  onDuty = module.getJobEntry();
               }
            }

            if (openStamped == 0 && onDuty != null) {
               kept = onDuty;
               openStamped = 1;
               newerClosed = false;
            }

            if (anyClosed && openStamped == 1 && !newerClosed) {
               for (GuardBuildingModule module : tower.getModulesByType(GuardBuildingModule.class)) {
                  if (module.getJobEntry() != kept) {
                     module.setHiringMode(HiringMode.MANUAL);
                  }
               }

               tower.markDirty();
               ColonyAutopilot.LOGGER
                  .info(
                     "[{}] the guard tower at {} gained guard posts in an update — closed them again around its standing {}",
                     new Object[]{colony.getName(), tower.getPosition().toShortString(), kept.getKey().getPath()}
                  );
            } else {
               for (GuardBuildingModule module : tower.getModulesByType(GuardBuildingModule.class)) {
                  if (module.getHiringMode() != HiringMode.DEFAULT) {
                     return;
                  }
               }

               this.postGuardTower(colony, tower, null);
            }
         }
      }
   }

   private void postGuardTower(IColony colony, IBuilding tower, JobEntry standing) {
      if (!ProviderMilitary.authoritative(colony)) {
         GrowthDirector.GuardCensus stamped = new GrowthDirector.GuardCensus();

         for (IBuilding other : colony.getServerBuildingManager().getBuildings().values()) {
            if (other != tower && other.getBuildingLevel() > 0 && other.getBuildingType().getBuildingBlock() == ModBlocks.blockHutGuardTower) {
               stamped.add(decidedGuardType(other), 1, true);
            }
         }

         JobEntry posted = nextFighter(colony, tower, stamped);
         if (posted != standing) {
            HiringMode open = this.guardStaffingLive(colony) ? HiringMode.LOCKED : HiringMode.DEFAULT;

            for (GuardBuildingModule module : tower.getModulesByType(GuardBuildingModule.class)) {
               module.setHiringMode(module.getJobEntry() == posted ? open : HiringMode.MANUAL);
            }

            tower.markDirty();
            ColonyAutopilot.LOGGER
               .info(
                  "[{}] the {}guard tower at {} posts a {} ({} melee and {} ranged towers stand already)",
                  new Object[]{
                     colony.getName(),
                     standing == null ? "" : "empty " + standing.getKey().getPath() + "'s ",
                     tower.getPosition().toShortString(),
                     posted.getKey().getPath(),
                     stamped.melee(),
                     stamped.ranged()
                  }
               );
         }
      }
   }

   private static JobEntry researchedPost(IColony colony, IBuilding post, ResourceLocation job, ResourceLocation research) {
      if (colony.getResearchManager().getResearchEffects().getEffectStrength(research) <= 0.0) {
         return null;
      }

      for (GuardBuildingModule module : post.getModulesByType(GuardBuildingModule.class)) {
         if (job.equals(module.getJobEntry().getKey())) {
            return module.getJobEntry();
         }
      }

      return null;
   }

   private static JobEntry nextRanged(IColony colony, IBuilding post, GrowthDirector.GuardCensus count) {
      JobEntry gunner = gunnerJob(post);
      JobEntry marksman = researchedPost(colony, post, MARKSMAN_JOB, MARKSMAN_RESEARCH);
      if (gunner != null && marksman != null) {
         return count.gunners <= count.marksmen ? gunner : marksman;
      } else {
         return gunner != null ? gunner : (marksman != null ? marksman : (JobEntry)ModJobs.archer.get());
      }
   }

   private static JobEntry nextFighter(IColony colony, IBuilding post, GrowthDirector.GuardCensus count) {
      if (count.melee() >= AutopilotConfig.get(colony, AutopilotConfig.KNIGHTS_PER_ARCHER) * (count.ranged() + 1)) {
         return nextRanged(colony, post, count);
      }

      JobEntry huscarl = researchedPost(colony, post, HUSCARL_JOB, HUSCARL_RESEARCH);
      return huscarl != null && count.knights >= 2 * (count.huscarls + 1) ? huscarl : (JobEntry)ModJobs.knight.get();
   }

   private void staffGuardPosts(IColony colony) {
      if (GovernorSettings.permits(colony, StrategicPolicy.Category.DEFENSE) && GovernorSettings.permits(colony, StrategicPolicy.Category.EMPLOYMENT)) {
         if (ProviderMilitary.authoritative(colony)) {
            Map<BlockPos, IBuilding> buildings = colony.getServerBuildingManager().getBuildings();
            if (buildings.size() <= 512) {
               int hires = 0;

               for (IBuilding post : buildings.values()) {
                  if (post instanceof AbstractBuildingGuards
                     && post.getBuildingLevel() >= 1
                     && !post.isDeconstructed()
                     && colony.getWorld() != null
                     && colony.getWorld().isLoaded(post.getID())
                     && !DashboardSiteSettings.protectedBuilding(colony, post.getID())
                     && staffAuthoritativePost(colony, post, null)) {
                     if (++hires >= 4) {
                        break;
                     }
                  }
               }
            }
         } else {
            EmergencyDefense.Assessment defense = EmergencyDirector.active(colony, EmergencyDirector.Kind.DEFENSE) ? EmergencyDefense.assess(colony) : null;
            Comparator<IBuilding> threatened = defense == null
               ? (left, right) -> 0
               : Comparator.<IBuilding>comparingInt(post -> defense.staffingPriority(post.getID())).reversed();
            List<IBuilding> towers = new ArrayList<>();
            List<IBuilding> billets = new ArrayList<>();

            for (IBuilding building : colony.getServerBuildingManager().getBuildings().values()) {
               if (building.getBuildingLevel() > 0
                  && colony.getWorld() != null
                  && WorldUtil.isChunkLoaded(colony.getWorld(), building.getPosition().getX() >> 4, building.getPosition().getZ() >> 4)) {
                  Block block = building.getBuildingType().getBuildingBlock();
                  if (block == ModBlocks.blockHutGuardTower) {
                     boolean firstSight = this.guardTowersSeen
                        .computeIfAbsent(ColonyAutopilot.colonyKey(colony), k -> new HashSet<>())
                        .add(building.getPosition());
                     if (decidedGuardType(building) != null) {
                        holdStampedPost(colony, building);
                        if (building.getAllAssignedCitizen().isEmpty() && defense == null) {
                           this.balanceGuardTower(colony, building);
                        }

                        towers.add(building);
                     } else if (!firstSight || !repairStampedTower(colony, building)) {
                        releaseHeldPosts(colony, building);
                     }
                  } else if (block == ModBlocks.blockHutBarracksTower) {
                     if (handHired(building)) {
                        reserveForPlayer(colony, building);
                     } else {
                        setAutopilotPosts(building);
                        billets.add(building);
                     }
                  }
               }
            }

            if (defense != null) {
               towers.sort(threatened);

               for (IBuilding tower : towers) {
                  if (tower.getAllAssignedCitizen().isEmpty()) {
                     this.balanceGuardTower(colony, tower);
                  }
               }
            }

            int sweeps = 0;

            boolean hired;
            do {
               hired = false;

               for (IBuilding tower : towers) {
                  JobEntry decided = decidedGuardType(tower);
                  if (decided != null && tower.getAllAssignedCitizen().isEmpty()) {
                     hired |= staffGuardPost(colony, tower, Set.of(decided));
                  }
               }

               billets.sort(threatened.thenComparingInt(billetx -> billetx.getAllAssignedCitizen().size()));

               for (IBuilding billet : billets) {
                  if (billet.getAllAssignedCitizen().size() < billet.getBuildingLevel()) {
                     hired |= seatBillet(colony, billet);
                  }
               }
            } while (hired && ++sweeps < 32);
         }
      }
   }

   private static void holdStampedPost(IColony colony, IBuilding tower) {
      if (!ProviderMilitary.authoritative(colony)) {
         for (GuardBuildingModule module : tower.getModulesByType(GuardBuildingModule.class)) {
            if (module.getHiringMode() == HiringMode.DEFAULT) {
               module.setHiringMode(HiringMode.LOCKED);
               tower.markDirty();
               ColonyAutopilot.LOGGER
                  .info(
                     "[{}] the doctrine holds the {} post of the guard tower at {} now — MineColonies' own hiring stands aside",
                     new Object[]{colony.getName(), module.getJobEntry().getKey().getPath(), tower.getPosition().toShortString()}
                  );
            }
         }
      }
   }

    static void releaseHeldGuardPosts()
    {
        for (final IColony colony : IColonyManager.getInstance().getAllColonies())
        {
            releaseHeldGuardPosts(colony);
        }
    }

    static void releaseHeldGuardPosts(final IColony colony)
    {
        int released = 0;
        for (final IBuilding building : colony.getServerBuildingManager().getBuildings().values())
        {
            final Block block = building.getBuildingType().getBuildingBlock();
            if (block == ModBlocks.blockHutGuardTower || block == ModBlocks.blockHutBarracksTower)
            {
                released += releaseHeldPosts(colony, building);
            }
        }
        if (released > 0)
        {
            ColonyAutopilot.LOGGER.info("[{}] the autopilot's guard staffing is off — the {} guard post(s) it held go back to MineColonies' own hiring",
              colony.getName(), released);
        }
    }

   private static int releaseHeldPosts(IColony colony, IBuilding tower) {
      if (ProviderMilitary.authoritative(colony)) {
         return 0;
      }

      int released = 0;

      for (GuardBuildingModule module : tower.getModulesByType(GuardBuildingModule.class)) {
         if (module.getHiringMode() == HiringMode.LOCKED) {
            module.setHiringMode(HiringMode.DEFAULT);
            tower.markDirty();
            released++;
         }
      }

      if (released > 0 && tower.getBuildingType().getBuildingBlock() == ModBlocks.blockHutGuardTower && decidedGuardType(tower) == null) {
         ColonyAutopilot.LOGGER
            .info(
               "[{}] the guard tower at {} is yours now — its {} held post(s) went back to MineColonies' own hiring",
               new Object[]{colony.getName(), tower.getPosition().toShortString(), released}
            );
      }

      return released;
   }

    private static boolean onAuto(final IBuilding tower, final JobEntry job)
    {
        for (final GuardBuildingModule module : tower.getModulesByType(GuardBuildingModule.class))
        {
            if (module.getJobEntry() == job)
            {
                return module.getHiringMode() == HiringMode.AUTO;
            }
        }
        return false;
    }

    private static JobEntry postJob(final IBuilding post, final ResourceLocation key)
    {
        for (final GuardBuildingModule module : post.getModulesByType(GuardBuildingModule.class))
        {
            if (key.equals(module.getJobEntry().getKey()))
            {
                return module.getJobEntry();
            }
        }
        return null;
    }

   private static boolean repairStampedTower(IColony colony, IBuilding tower) {
      if (ProviderMilitary.authoritative(colony)) {
         return false;
      }

      GuardBuildingModule stamp = null;
      List<GuardBuildingModule> added = new ArrayList<>();

      for (GuardBuildingModule module : tower.getModulesByType(GuardBuildingModule.class)) {
         switch (module.getHiringMode()) {
            case LOCKED:
               if (stamp != null) {
                  return false;
               }

               stamp = module;
               break;
            case DEFAULT:
               if (module.getAssignedCitizen().isEmpty() && module.getJobEntry() != ModJobs.knight.get() && module.getJobEntry() != ModJobs.archer.get()) {
                  added.add(module);
                  break;
               }

               return false;
            case AUTO:
               return false;
         }
      }

      if (stamp != null && !added.isEmpty()) {
         for (GuardBuildingModule module : added) {
            module.setHiringMode(HiringMode.MANUAL);
         }

         tower.markDirty();
         ColonyAutopilot.LOGGER
            .info(
               "[{}] the guard tower at {} gained {} guard post(s) in an update — closed them again around its standing {}",
               new Object[]{colony.getName(), tower.getPosition().toShortString(), added.size(), stamp.getJobEntry().getKey().getPath()}
            );
         return true;
      } else {
         return false;
      }
   }

    private static JobEntry decidedGuardType(final IBuilding tower)
    {
        JobEntry open = null;
        int openCount = 0;
        for (final GuardBuildingModule module : tower.getModulesByType(GuardBuildingModule.class))
        {
            if (module.getHiringMode() != HiringMode.MANUAL)
            {
                openCount++;
                open = module.getJobEntry();
            }
        }
        return openCount == 1 ? open : null;
    }

   private static boolean seatBillet(IColony colony, IBuilding tower) {
      int perDruid = AutopilotConfig.get(colony, AutopilotConfig.GUARDS_PER_DRUID);
      if (perDruid > 0 && underDruidQuota(colony, perDruid) && staffGuardPost(colony, tower, Set.of((JobEntry)ModJobs.druid.get()))) {
         return true;
      }

      JobEntry wanted = nextFighter(colony, tower, censusGuards(colony, true));
      if (!seatable(tower, wanted)) {
         for (JobEntry next : fallbackPosts(colony, tower, wanted)) {
            if (next != wanted && seatable(tower, next)) {
               return staffGuardPost(colony, tower, Set.of(next), false);
            }
         }

         return false;
      } else {
         return staffGuardPost(colony, tower, Set.of(wanted), false) || staffGuardPost(colony, tower, Set.of(wanted), true);
      }
   }

   private static List<JobEntry> fallbackPosts(IColony colony, IBuilding tower, JobEntry wanted) {
      List<JobEntry> ranged = new ArrayList<>();

      for (JobEntry job : new JobEntry[]{gunnerJob(tower), researchedPost(colony, tower, MARKSMAN_JOB, MARKSMAN_RESEARCH), (JobEntry)ModJobs.archer.get()}) {
         if (job != null) {
            ranged.add(job);
         }
      }

      List<JobEntry> melee = new ArrayList<>();
      melee.add((JobEntry)ModJobs.knight.get());
      JobEntry huscarl = researchedPost(colony, tower, HUSCARL_JOB, HUSCARL_RESEARCH);
      if (huscarl != null) {
         melee.add(huscarl);
      }

      List<JobEntry> chain = new ArrayList<>();
      if (ranged.contains(wanted)) {
         chain.addAll(ranged);
         chain.addAll(melee);
      } else {
         chain.addAll(melee);
         chain.addAll(ranged);
      }

      return chain;
   }

    private static boolean seatable(final IBuilding post, final JobEntry job)
    {
        for (final GuardBuildingModule module : post.getModulesByType(GuardBuildingModule.class))
        {
            if (module.getJobEntry() == job && !module.isFull() && canSeat(post, module))
            {
                return true;
            }
        }
        return false;
    }

    static boolean handHired(final IBuilding tower)
    {
        if (tower.getBuildingType().getBuildingBlock() != ModBlocks.blockHutBarracksTower)
        {
            return false;
        }
        for (final GuardBuildingModule module : tower.getModulesByType(GuardBuildingModule.class))
        {
            if (module.getHiringMode() == HiringMode.MANUAL || module.getHiringMode() == HiringMode.AUTO)
            {
                return true;
            }
        }
        return false;
    }

   private static JobEntry gunnerJob(IBuilding post) {
      if (ModList.get().isLoaded("tacz") && AutopilotConfig.get(post.getColony(), AutopilotConfig.GUNNER_GUARDS)) {
         for (GuardBuildingModule module : post.getModulesByType(GuardBuildingModule.class)) {
            if (GUNNER_JOB.equals(module.getJobEntry().getKey())) {
               return module.getJobEntry();
            }
         }

         return null;
      } else {
         return null;
      }
   }

   private static void reserveForPlayer(IColony colony, IBuilding tower) {
      if (!ProviderMilitary.authoritative(colony)) {
         int closed = 0;

         for (GuardBuildingModule module : tower.getModulesByType(GuardBuildingModule.class)) {
            if (module.getHiringMode() == HiringMode.DEFAULT) {
               module.setHiringMode(HiringMode.LOCKED);
               closed++;
            }
         }

         if (closed > 0) {
            tower.markDirty();
            ColonyAutopilot.LOGGER
               .info(
                  "[{}] the barracks tower at {} is staffed by hand — its other {} guard post(s) were locked, so nothing fills the slot you reserved; set your manual post(s) back to default and the autopilot takes the tower back",
                  new Object[]{colony.getName(), tower.getPosition().toShortString(), closed}
               );
         }
      }
   }

   private static void setAutopilotPosts(IBuilding tower) {
      if (!ProviderMilitary.authoritative(tower.getColony())) {
         for (GuardBuildingModule module : tower.getModulesByType(GuardBuildingModule.class)) {
            if (module.getHiringMode() == HiringMode.DEFAULT) {
               module.setHiringMode(HiringMode.LOCKED);
               tower.markDirty();
            }
         }
      }
   }

    static GuardCensus censusGuards(final IColony colony, final boolean withVacantStamps)
    {
        final GuardCensus census = new GuardCensus();
        for (final IBuilding building : colony.getServerBuildingManager().getBuildings().values())
        {
            final Block hut = building.getBuildingType().getBuildingBlock();

            final boolean tower = hut == ModBlocks.blockHutGuardTower || hut == ModBlocks.blockHutBarracksTower;
            for (final GuardBuildingModule module : building.getModulesByType(GuardBuildingModule.class))
            {
                census.add(module.getJobEntry(), module.getAssignedCitizen().size(), tower);
            }
            if (withVacantStamps && hut == ModBlocks.blockHutGuardTower && building.getBuildingLevel() > 0
                  && building.getAllAssignedCitizen().isEmpty())
            {
                census.add(decidedGuardType(building), 1, true);
            }
        }
        return census;
    }

   private static int totalJobSlots(IColony colony) {
      int slots = 0;

      for (IBuilding building : colony.getServerBuildingManager().getBuildings().values()) {
         if (building.getBuildingLevel() > 0) {
            int guardSlots = 0;

            for (GuardBuildingModule guard : building.getModulesByType(GuardBuildingModule.class)) {
               guardSlots = Math.max(guardSlots, guard.getModuleMax());
            }

            slots += guardSlots;

            for (WorkerBuildingModule crew : building.getModulesByType(WorkerBuildingModule.class)) {
               if (!(crew instanceof GuardBuildingModule)) {
                  slots += crew.getModuleMax();
               }
            }
         }
      }

      return slots;
   }

    private static boolean underDruidQuota(final IColony colony, final int perGuards)
    {
        final GuardCensus c = censusGuards(colony, true);
        return (c.druids + 1) * perGuards <= c.fighters();
    }

   private void balanceGuardComposition(IColony colony, ServerLevel level) {
      if (!ProviderMilitary.authoritative(colony)) {
         if (!colony.getRaiderManager().isRaided()) {
            GrowthDirector.GuardCensus c = censusGuards(colony, false);
            if (c.total() != 0) {
               ColonyId key = ColonyAutopilot.colonyKey(colony);
               long now = level.getGameTime();
               Long last = this.lastGuardBalance.get(key);
               boolean canConvert = last == null || now - last >= 24000L;
               boolean bonusConvert = !canConvert && anticipationConversion.getOrDefault(key, -1L) == now / 24000L;
               if (bonusConvert) {
                  canConvert = true;
               }

               if (canConvert) {
                  int moved = 0;
                  int perDruid = AutopilotConfig.get(colony, AutopilotConfig.GUARDS_PER_DRUID);

                  for (int targetDruids = perDruid > 0 ? c.total() / (perDruid + 1) : 0; c.druids < targetDruids; c = censusGuards(colony, false)) {
                     if (!convertBarracksGuard(colony, (JobEntry)ModJobs.druid.get(), GrowthDirector::isFighter)) {
                        boolean anyTower = false;
                        boolean anyAutoTower = false;
                        boolean freeAutoBed = false;

                        for (IBuilding tower : colony.getServerBuildingManager().getBuildings().values()) {
                           if (tower.getBuildingType().getBuildingBlock() == ModBlocks.blockHutBarracksTower) {
                              anyTower = true;
                              anyAutoTower |= !handHired(tower);
                              freeAutoBed |= !handHired(tower)
                                 && tower.getBuildingLevel() > 0
                                 && tower.getAllAssignedCitizen().size() < tower.getBuildingLevel();
                           }
                        }

                        if ((!anyTower || anyAutoTower) && !freeAutoBed) {
                           this.queueBarracksForDruids(colony, level, key, now);
                        }
                        break;
                     }

                     moved++;
                  }

                  c = censusGuards(colony, true);
                  IBuilding barracks = null;

                  for (IBuilding building : colony.getServerBuildingManager().getBuildings().values()) {
                     if (barracks == null
                        && building.getBuildingLevel() > 0
                        && building.getBuildingType().getBuildingBlock() == ModBlocks.blockHutBarracksTower
                        && !handHired(building)) {
                        barracks = building;
                     }
                  }

                  if (barracks != null) {
                     JobEntry huscarl = researchedPost(colony, barracks, HUSCARL_JOB, HUSCARL_RESEARCH);
                     JobEntry marksman = researchedPost(colony, barracks, MARKSMAN_JOB, MARKSMAN_RESEARCH);
                     JobEntry gunner = gunnerJob(barracks);
                     JobEntry archer = (JobEntry)ModJobs.archer.get();
                     JobEntry[] jobs = new JobEntry[]{
                        (JobEntry)ModJobs.knight.get(), postJob(barracks, HUSCARL_JOB), archer, postJob(barracks, MARKSMAN_JOB), postJob(barracks, GUNNER_JOB)
                     };

                     for (int move = 0; move <= c.total(); move++) {
                        int fighters = c.melee() + c.ranged();
                        int wantRanged = fighters / (AutopilotConfig.get(colony, AutopilotConfig.KNIGHTS_PER_ARCHER) + 1);
                        int wantHuscarls = huscarl == null ? 0 : (fighters - wantRanged) / 3;
                        int wantMarksmen = marksman == null ? 0 : (gunner == null ? wantRanged : wantRanged / 2);
                        int wantGunners = gunner == null ? 0 : wantRanged - wantMarksmen;
                        int[] over = new int[]{
                           c.knights - (fighters - wantRanged - wantHuscarls),
                           c.huscarls - wantHuscarls,
                           c.archers - (wantRanged - wantMarksmen - wantGunners),
                           c.marksmen - wantMarksmen,
                           c.gunners - wantGunners
                        };
                        boolean retired = c.archers > 0 && (gunner != null || marksman != null);
                        boolean[] movable = movableTypes(colony, jobs);
                        int most = -1;
                        int least = 0;

                        for (int i = 0; i < jobs.length; i++) {
                           if (jobs[i] != null) {
                              if (movable[i] && (!retired || i != 2) && (most < 0 || over[i] > over[most])) {
                                 most = i;
                              }

                              if (over[i] < over[least]) {
                                 least = i;
                              }
                           }
                        }

                        if (over[least] >= 0 || most < 0) {
                           break;
                        }

                        JobEntry surplus = jobs[most];
                        boolean made = retired && convertBarracksGuard(colony, jobs[least], job -> job == archer)
                           || over[most] - over[least] >= 2 && convertBarracksGuard(colony, jobs[least], job -> job == surplus);
                        if (!made) {
                           break;
                        }

                        moved++;
                        c = censusGuards(colony, true);
                     }
                  }

                  if (moved > 0) {
                     this.lastGuardBalance.put(key, now);
                     if (bonusConvert) {
                        anticipationConversion.remove(key);
                     }
                  }
               }
            }
         }
      }
   }

   private static boolean[] movableTypes(IColony colony, JobEntry[] jobs) {
      boolean[] movable = new boolean[jobs.length];

      for (IBuilding building : colony.getServerBuildingManager().getBuildings().values()) {
         if (building.getBuildingLevel() > 0 && building.getBuildingType().getBuildingBlock() == ModBlocks.blockHutBarracksTower && !handHired(building)) {
            for (GuardBuildingModule module : building.getModulesByType(GuardBuildingModule.class)) {
               for (int i = 0; i < jobs.length; i++) {
                  movable[i] |= jobs[i] != null && module.getJobEntry() == jobs[i] && !module.getAssignedCitizen().isEmpty();
               }
            }
         }
      }

      return movable;
   }

    private static boolean isFighter(final JobEntry job)
    {
        return job != ModJobs.druid.get();
    }

   private static boolean convertBarracksGuard(IColony colony, JobEntry toJob, Predicate<JobEntry> from) {
      if (ProviderMilitary.authoritative(colony)) {
         return false;
      }

      for (IBuilding building : colony.getServerBuildingManager().getBuildings().values()) {
         if (building.getBuildingType().getBuildingBlock() == ModBlocks.blockHutBarracksTower && !handHired(building)) {
            GuardBuildingModule target = null;

            for (GuardBuildingModule module : building.getModulesByType(GuardBuildingModule.class)) {
               if (module.getJobEntry() == toJob) {
                  target = module;
               }
            }

            if (target != null) {
               GuardBuildingModule sourceModule = null;
               ICitizenData victim = null;

               for (GuardBuildingModule module : building.getModulesByType(GuardBuildingModule.class)) {
                  if (module != target && from.test(module.getJobEntry())) {
                     for (ICitizenData guard : module.getAssignedCitizen()) {
                        if (!WorkforceDirector.protectedEmployment(colony, guard) && (victim == null || skillOf(guard, target) > skillOf(victim, target))) {
                           victim = guard;
                           sourceModule = module;
                        }
                     }
                  }
               }

               if (victim != null) {
                  sourceModule.removeCitizen(victim);
                  victim.setJob(null);
                  if (target.assignCitizen(victim)) {
                     if (GUNNER_JOB.equals(sourceModule.getJobEntry().getKey())) {
                        ProvidenceSweep.reclaimIssuedKit(victim, building);
                     }

                     ColonyAutopilot.LOGGER
                        .info(
                           "[{}] reassigned {} from {} to {} to hold the militia's balance",
                           new Object[]{colony.getName(), victim.getName(), sourceModule.getJobEntry().getKey().getPath(), toJob.getKey().getPath()}
                        );
                     return true;
                  }

                  sourceModule.assignCitizen(victim);
                  return false;
               }
            }
         }
      }

      return false;
   }

   private void queueBarracksForDruids(IColony colony, ServerLevel level, ColonyId key, long now) {
      if (!ProviderMilitary.authoritative(colony)) {
         if (!AdaptiveDevelopment.enabled(colony)) {
            if (AutopilotConfig.live(colony, AutopilotConfig.EXPANSION_ENABLED) && !this.pendingSince.containsKey(key)) {
               if (ColonyPlanning.unlocked(colony, ModBlocks.blockHutBarracks, 1)) {
                  Long parked = this.plotBlockedUntil.getOrDefault(key, Map.of()).get(ModBlocks.blockHutBarracks);
                  if (!this.unavailableHuts.getOrDefault(key, Set.of()).contains(ModBlocks.blockHutBarracks) && (parked == null || now >= parked)) {
                     Long last = this.barracksForDruidsAt.get(key);
                     if (last == null || now - last >= 48000L) {
                        for (IBuilding standing : colony.getServerBuildingManager().getBuildings().values()) {
                           Block hut = standing.getBuildingType().getBuildingBlock();
                           if ((hut == ModBlocks.blockHutBarracks || hut == ModBlocks.blockHutBarracksTower) && standing.getBuildingLevel() == 0) {
                              return;
                           }
                        }

                        Long lastPlaced = this.lastPlacement.get(key);
                        if (lastPlaced == null || now - lastPlaced >= AutopilotConfig.get(colony, AutopilotConfig.PLACEMENT_COOLDOWN_MINUTES) * 1200L) {
                           if (GrowthProfiles.mayLegacyTarget(colony, ModBlocks.blockHutBarracks)
                              && placementSupplied(colony, ModBlocks.blockHutBarracks)
                              && BuilderCap.mayPlace(colony, level, ModBlocks.blockHutBarracks)) {
                              this.barracksForDruidsAt.put(key, now);
                              ColonyAutopilot.LOGGER
                                 .info(
                                    "[{}] the militia wants more druids than the barracks can billet — queuing another barracks (build it, or lower growth.guardsPerDruid)",
                                    colony.getName()
                                 );
                              this.beginPlacement(
                                 colony, level, new GrowthDirector.ResolvedStep(ModBlocks.blockHutBarracks, "Barracks", 0, 0), ModBlocks.blockHutBarracks
                              );
                           }
                        }
                     }
                  }
               }
            }
         }
      }
   }

    private static boolean staffGuardPost(final IColony colony, final IBuilding post, final Set<JobEntry> allowed)
    {
        return staffGuardPost(colony, post, allowed, false);
    }

   private static boolean staffGuardPost(IColony colony, IBuilding post, Set<JobEntry> allowed, boolean anySchool) {
      if (!ProviderMilitary.authoritative(colony)) {
         GuardBuildingModule neediest = null;
         int fewest = Integer.MAX_VALUE;

         for (GuardBuildingModule module : post.getModulesByType(GuardBuildingModule.class)) {
            if (allowed.contains(module.getJobEntry()) && !module.isFull() && canSeat(post, module)) {
               int staffed = module.getAssignedCitizen().size();
               if (staffed < fewest) {
                  fewest = staffed;
                  neediest = module;
               }
            }
         }

         if (neediest == null) {
            return false;
         }

         ICitizenData jobless = ((BoolSetting)post.getSetting(AbstractBuildingGuards.HIRE_TRAINEE)).getValue() ? bestPupil(colony, neediest, anySchool) : null;
         if (jobless != null) {
            if (ProviderMilitary.changeHold(jobless, MilitaryApi.CitizenOperation.TRANSFER, neediest.getJobEntry().getKey(), post.getID()) != null) {
               return false;
            }

            jobless.setJob(null);
         } else {
            if (anySchool) {
               return false;
            }

            if (WorkforceDirector.reserveFoundingAdult(colony.getCitizenManager(), neediest, colony)) {
               return false;
            }

            jobless = WorkforceDirector.enabled(colony)
               ? colony.getCitizenManager()
                  .getCitizens()
                  .stream()
                  .filter(citizen -> WorkforceDirector.availableAdult(colony, citizen))
                  .findFirst()
                  .orElse(null)
               : WorkforceDirector.automaticCandidate(colony, neediest);
         }

         if (jobless != null && WorkforceDirector.assignmentAllowed(jobless, neediest) && neediest.assignCitizen(jobless)) {
            ColonyAutopilot.LOGGER
               .info(
                  "[{}] {} takes up the {} post at the {}",
                  new Object[]{colony.getName(), jobless.getName(), neediest.getJobEntry().getKey().getPath(), post.getBuildingDisplayName()}
               );
            return true;
         } else {
            return false;
         }
      } else {
         return !anySchool && staffAuthoritativePost(colony, post, allowed);
      }
   }

   private static boolean staffAuthoritativePost(IColony colony, IBuilding post, Set<JobEntry> allowed) {
      if (post instanceof AbstractBuildingGuards
         && post.getBuildingLevel() >= 1
         && !post.isDeconstructed()
         && colony.getWorld() != null
         && colony.getWorld().isLoaded(post.getID())
         && !DashboardSiteSettings.protectedBuilding(colony, post.getID())) {
         for (GuardBuildingModule module : post.getModulesByType(GuardBuildingModule.class)) {
            if ((allowed == null || allowed.contains(module.getJobEntry()))
               && !module.isFull()
               && WorkforceDirector.canHire(colony, post, module)
               && !WorkforceDirector.reserveFoundingAdult(colony.getCitizenManager(), module, colony)) {
               ICitizenData citizen = WorkforceDirector.automaticCandidate(colony, module);
               if (citizen != null
                  && citizen.getJob() == null
                  && citizen.getWorkBuilding() == null
                  && WorkforceDirector.assignmentAllowed(citizen, module)
                  && module.assignCitizen(citizen)) {
                  return true;
               }
            }
         }

         return false;
      } else {
         return false;
      }
   }

    private static boolean canSeat(final IBuilding post, final GuardBuildingModule module)
    {
        final HiringMode mode = module.getHiringMode() == HiringMode.LOCKED ? HiringMode.DEFAULT : module.getHiringMode();
        return BuildingUtils.canAutoHire(post, mode, module.getJobEntry());
    }

   private static JobEntry schoolOf(JobEntry post) {
      if (post != ModJobs.archer.get() && !MARKSMAN_JOB.equals(post.getKey()) && !GUNNER_JOB.equals(post.getKey())) {
         return post != ModJobs.knight.get() && !HUSCARL_JOB.equals(post.getKey()) ? null : (JobEntry)ModJobs.knightInTraining.get();
      } else {
         return (JobEntry)ModJobs.archerInTraining.get();
      }
   }

    private static ICitizenData bestPupil(final IColony colony, final GuardBuildingModule module)
    {
        return bestPupil(colony, module, false);
    }

   private static ICitizenData bestPupil(IColony colony, GuardBuildingModule module, boolean anySchool) {
      if (ProviderMilitary.authoritative(colony)) {
         return null;
      }

      JobEntry school = schoolOf(module.getJobEntry());
      ICitizenData best = null;

      for (ICitizenData citizen : colony.getCitizenManager().getCitizens()) {
         if (school != null && citizen.getJob() != null && !WorkforceDirector.protectedEmployment(colony, citizen)) {
            JobEntry job = citizen.getJob().getJobRegistryEntry();
            boolean pupil = job.equals(school) || anySchool && (job.equals(ModJobs.archerInTraining.get()) || job.equals(ModJobs.knightInTraining.get()));
            if (pupil && (best == null || skillOf(citizen, module) > skillOf(best, module))) {
               best = citizen;
            }
         }
      }

      return best;
   }

   private static void promoteTrainee(IColony colony) {
      if (!ProviderMilitary.authoritative(colony)) {
         if (!colony.getRaiderManager().isRaided()) {
            for (IBuilding post : colony.getServerBuildingManager().getBuildings().values()) {
               if (post.getBuildingLevel() > 0
                  && !handHired(post)
                  && (post.getBuildingType().getBuildingBlock() != ModBlocks.blockHutGuardTower || decidedGuardType(post) != null)) {
                  for (GuardBuildingModule module : post.getModulesByType(GuardBuildingModule.class)) {
                     if (schoolOf(module.getJobEntry()) != null
                        && (module.getJobEntry() != ModJobs.archer.get() || nextRanged(colony, post, new GrowthDirector.GuardCensus()) == ModJobs.archer.get())
                        && module.isFull()
                        && canSeat(post, module)
                        && ((BoolSetting)post.getSetting(AbstractBuildingGuards.HIRE_TRAINEE)).getValue()) {
                        ICitizenData graduate = bestPupil(colony, module);
                        ICitizenData weakest = null;

                        for (ICitizenData guard : module.getAssignedCitizen()) {
                           if (weakest == null || skillOf(guard, module) < skillOf(weakest, module)) {
                              weakest = guard;
                           }
                        }

                        if (graduate != null && weakest != null && skillOf(graduate, module) > skillOf(weakest, module) + 2) {
                           int gradSkill = skillOf(graduate, module);
                           int weakSkill = skillOf(weakest, module);
                           graduate.setJob(null);
                           module.removeCitizen(weakest);
                           if (GUNNER_JOB.equals(module.getJobEntry().getKey())) {
                              ProvidenceSweep.reclaimIssuedKit(weakest, post);
                           }

                           if (module.assignCitizen(graduate)) {
                              ColonyAutopilot.LOGGER
                                 .info(
                                    "[{}] promoted {} into the {} — they out-skill {} ({} to {}), who steps down to find other work",
                                    new Object[]{colony.getName(), graduate.getName(), post.getBuildingDisplayName(), weakest.getName(), gradSkill, weakSkill}
                                 );
                           }

                           return;
                        }
                     }
                  }
               }
            }
         }
      }
   }

    private static int skillOf(final ICitizenData citizen, final GuardBuildingModule module)
    {
        return citizen.getCitizenSkillHandler().getLevel(module.getPrimarySkill());
    }

   private void surveyRavines(IColony colony, ServerLevel level) {
      if (AutopilotConfig.live(colony, AutopilotConfig.TERRAFORM_ENABLED) && this.terraformer != null) {
         ColonyId key = ColonyAutopilot.colonyKey(colony);
         if (!this.ravineSurveys.containsKey(key)) {
            ColonyGrounds grounds = ColonyGrounds.get(level);
            List<int[]> anchors = new ArrayList<>();

            for (IBuilding building : colony.getServerBuildingManager().getBuildings().values()) {
               if (building.getBuildingLevel() > 0 && grounds.hasAnchorOffset(colony.getID(), building.getPosition())) {
                  BlockPos pos = building.getPosition();
                  anchors.add(new int[]{pos.getX(), pos.getZ(), pos.getY() - grounds.anchorOffset(colony.getID(), pos, 1)});
               }
            }

            if (anchors.size() >= 2) {
               int minX = Integer.MAX_VALUE;
               int maxX = Integer.MIN_VALUE;
               int minZ = Integer.MAX_VALUE;
               int maxZ = Integer.MIN_VALUE;

               for (int[] anchor : anchors) {
                  minX = Math.min(minX, anchor[0]);
                  maxX = Math.max(maxX, anchor[0]);
                  minZ = Math.min(minZ, anchor[1]);
                  maxZ = Math.max(maxZ, anchor[1]);
               }

               minX -= 8;
               maxX += 8;
               minZ -= 8;
               maxZ += 8;
               List<SiteSelector.Footprint> shields = new ArrayList<>(this.sacredGround(colony));

               for (IBuilding building : colony.getServerBuildingManager().getBuildings().values()) {
                  shields.add(SiteSelector.boxOf(building));
               }

               Map<Long, BlockPos> roadOwner = new HashMap<>();

               for (Entry<BlockPos, List<BlockPos>> road : this.roadsOf(colony, level).entrySet()) {
                  for (BlockPos block : road.getValue()) {
                     roadOwner.put(BlockPos.asLong(block.getX(), 0, block.getZ()), road.getKey());
                  }
               }

               this.ravineSurveys
                  .put(key, new GrowthDirector.RavineSurvey(colony, level, minX, minZ, maxX - minX + 1, maxZ - minZ + 1, anchors, shields, roadOwner));
            }
         }
      }
   }

   private boolean drainRavineSurvey(GrowthDirector.RavineSurvey survey) {
      if (!(survey.colony.getWorld() instanceof ServerLevel)) {
         return true;
      }

      ServerLevel level = survey.level;

      for (int visited = 0; visited < 128 && TickBudget.has(); visited++) {
         TickBudget.spend(1);
         if (survey.cursor >= survey.width * survey.depth) {
            if (!survey.judged) {
               survey.judged = true;
               judgePatches(survey);
            }

            if (survey.holes.size() >= 30 && this.terraformer != null) {
               if (!this.terraformer.beginGrading(survey.colony, level, survey.holes)) {
                  if (!survey.waitingForTerraformer) {
                     survey.waitingForTerraformer = true;
                     ColonyAutopilot.LOGGER
                        .debug(
                           "[{}] {} sunken column(s) wait for the terraformer to finish the pad it is cutting — the causeway follows",
                           survey.colony.getName(),
                           survey.holes.size()
                        );
                  }

                  return false;
               }

               this.roadsAwaitingGrade.put(ColonyAutopilot.colonyKey(survey.colony), survey.buriedRoads);
            }

            return true;
         }

         int x = survey.minX + survey.cursor % survey.width;
         int z = survey.minZ + survey.cursor / survey.width;
         survey.cursor++;
         if (WorldUtil.isChunkLoaded(level, x >> 4, z >> 4) && !shielded(survey, x, z)) {
            int grade = gradeAt(survey, x, z);
            if (grade != Integer.MIN_VALUE && grade - surfaceAt(survey, x, z) >= 5) {
               survey.probeReads = 0;
               boolean gash = gashAcross(survey, x, z, 1, 0) || gashAcross(survey, x, z, 0, 1);
               TickBudget.spend(survey.probeReads);
               survey.sunken.put(BlockPos.asLong(x, 0, z), new int[]{x, z, grade, gash ? 1 : 0});
            }
         }
      }

      return false;
   }

   private static void judgePatches(GrowthDirector.RavineSurvey survey) {
      Set<Long> seen = new HashSet<>();
      ArrayDeque<int[]> open = new ArrayDeque<>();

      for (Entry<Long, int[]> start : survey.sunken.entrySet()) {
         if (seen.add(start.getKey())) {
            List<int[]> patch = new ArrayList<>();
            int gashColumns = 0;
            open.add(start.getValue());

            while (!open.isEmpty()) {
               int[] column = open.poll();
               patch.add(column);
               gashColumns += column[3];

               for (Direction way : Plane.HORIZONTAL) {
                  long next = BlockPos.asLong(column[0] + way.getStepX(), 0, column[1] + way.getStepZ());
                  int[] neighbour = survey.sunken.get(next);
                  if (neighbour != null && seen.add(next)) {
                     open.add(neighbour);
                  }
               }
            }

            if (gashColumns * 100 >= patch.size() * 75) {
               for (int[] column : patch) {
                  survey.holes.add(new int[]{column[0], column[1], column[2]});
                  BlockPos road = survey.roadOwner.get(BlockPos.asLong(column[0], 0, column[1]));
                  if (road != null) {
                     survey.buriedRoads.add(road);
                  }
               }
            }
         }
      }
   }

    private static boolean shielded(final RavineSurvey survey, final int x, final int z)
    {
        for (final SiteSelector.Footprint shield : survey.shields)
        {
            if (shield.intersects(x, z, x, z))
            {
                return true;
            }
        }
        return false;
    }

   private static int gradeAt(GrowthDirector.RavineSurvey survey, int x, int z) {
      return survey.grades.computeIfAbsent(BlockPos.asLong(x, 0, z), k -> {
         double blend = 0.0;
         double weight = 0.0;
         int near = 0;

         for (int[] anchor : survey.anchors) {
            long dx = x - anchor[0];
            long dz = z - anchor[1];
            long distSq = dx * dx + dz * dz;
            if (distSq <= 1600L) {
               double w = 1.0 / (distSq + 1L);
               blend += w * anchor[2];
               weight += w;
               near++;
            }
         }

         return near < 2 ? Integer.MIN_VALUE : (int)Math.round(blend / weight);
      });
   }

    private static int surfaceAt(final RavineSurvey survey, final int x, final int z)
    {
        return survey.heights.computeIfAbsent(BlockPos.asLong(x, 0, z), k -> {
            survey.probeReads++;
            return VillagePaths.surfaceY(survey.level, x, z);
        });
    }

   private static boolean gashAcross(GrowthDirector.RavineSurvey survey, int x, int z, int stepX, int stepZ) {
      int ahead = stepsToBank(survey, x, z, stepX, stepZ);
      int behind = ahead == 0 ? 0 : stepsToBank(survey, x, z, -stepX, -stepZ);
      return ahead != 0 && behind != 0 && ahead + behind - 1 <= 16;
   }

   private static int stepsToBank(GrowthDirector.RavineSurvey survey, int x, int z, int stepX, int stepZ) {
      int grade = gradeAt(survey, x, z);
      int overFloor = surfaceAt(survey, x, z) + 5 - 2;

      for (int step = 1; step <= 16; step++) {
         int bx = x + stepX * step;
         int bz = z + stepZ * step;
         if (!WorldUtil.isChunkLoaded(survey.level, bx >> 4, bz >> 4)) {
            return 0;
         }

         int bankGrade = gradeAt(survey, bx, bz);
         int bankSurface = surfaceAt(survey, bx, bz);
         if (!shielded(survey, bx, bz) && bankSurface >= overFloor && bankSurface >= (bankGrade == Integer.MIN_VALUE ? grade : bankGrade) - 2) {
            return step;
         }
      }

      return 0;
   }

   void gradingFinished(IColony colony) {
      Set<BlockPos> anchors = this.roadsAwaitingGrade.remove(ColonyAutopilot.colonyKey(colony));
      if (anchors != null && !anchors.isEmpty()) {
         int queued = 0;

         for (BlockPos anchor : anchors) {
            IBuilding building = (IBuilding)colony.getServerBuildingManager().getBuilding(anchor);
            if (building != null) {
               this.pendingRoadReconnects.add(building);
               queued++;
            }
         }

         if (queued > 0) {
            ColonyAutopilot.LOGGER.info("[{}] re-carving {} road(s) across the freshly graded ground", colony.getName(), queued);
         }
      }
   }

   static BlockPos foundingFieldSoil(ServerLevel level, IBuilding farm) {
      FoundingFieldSite.Site site = foundingFieldSite(level, farm, null);
      return site == null ? null : site.soil();
   }

    static FoundingFieldSite.Site foundingFieldSite(ServerLevel level,IBuilding farm,BlockPos excludedField){
        return instance==null?null:FoundingFieldSite.find(level,farm,excludedField,
            instance.paidFieldObstacles(farm,excludedField),instance.roadBand(farm.getColony(),level));
    }

    static boolean validFoundingFieldSite(ServerLevel level,IBuilding farm,FoundingFieldSite.Site site,BlockPos excludedField,boolean installed){
        return instance!=null && FoundingFieldSite.valid(level,farm.getColony(),site,
            instance.paidFieldObstacles(farm,excludedField),instance.roadBand(farm.getColony(),level),installed);
    }

   private List<SiteSelector.Footprint> paidFieldObstacles(IBuilding farm, BlockPos excludedField) {
      IColony colony = farm.getColony();
      ArrayList<SiteSelector.Footprint> obstacles = new ArrayList<>(this.sacredGround(colony, null, farm.getID(), excludedField));

      for (IBuilding building : colony.getServerBuildingManager().getBuildings().values()) {
         obstacles.add(SiteSelector.boxOf(building));
      }

      obstacles.addAll(ProtectedZones.footprintsFor(colony));
      return obstacles;
   }

   List<SiteSelector.Footprint> obstaclesAround(IBuilding building) {
      IColony colony = building.getColony();
      List<SiteSelector.Footprint> obstacles = new ArrayList<>(this.sacredGround(colony, null, building.getID()));

      for (IBuilding other : colony.getServerBuildingManager().getBuildings().values()) {
         obstacles.add(SiteSelector.boxOf(other));
      }

      return obstacles;
   }

   private void reconnectRoad(IBuilding building) {
      IColony colony = building.getColony();
      if (colony != null && colony.getWorld() instanceof ServerLevel level && building.getBuildingLevel() > 0) {
         BlockPos anchor = building.getPosition();
         if (!CoordinatedSites.enabled(colony) || SpatialCommitments.plan(colony, anchor) == null) {
            if (WorldUtil.isChunkLoaded(level, anchor.getX() >> 4, anchor.getZ() >> 4)) {
               BlockState hutState = level.getBlockState(anchor);
               if (hutState.hasProperty(AbstractBlockHut.FACING)) {
                  Direction facing = (Direction)hutState.getValue(AbstractBlockHut.FACING);
                  ColonyGrounds grounds = ColonyGrounds.get(level);
                  if (!grounds.hasAnchorOffset(colony.getID(), anchor)) {
                     this.learnAnchorOffset(colony, level, building);
                  } else {
                     int groundY = anchor.getY() - grounds.anchorOffset(colony.getID(), anchor, 1);
                     Tuple<BlockPos, BlockPos> corners = building.getCorners();
                     Direction recorded = grounds.front(colony.getID(), anchor, facing);
                     GrowthDirector.Entrance entrance = builtEntrance(level, corners, groundY, recorded);
                     Direction exit = entrance != null ? entrance.side() : recorded;
                     BlockPos from = entrance != null ? entrance.door() : anchor;
                     if (entrance != null && exit != recorded) {
                        grounds.setFront(colony.getID(), anchor, exit);
                     }
                     int toFrontEdge = switch (exit) {
                        case NORTH -> from.getZ() - ((BlockPos)corners.getA()).getZ();
                        case SOUTH -> ((BlockPos)corners.getB()).getZ() - from.getZ();
                        case WEST -> from.getX() - ((BlockPos)corners.getA()).getX();
                        default -> ((BlockPos)corners.getB()).getX() - from.getX();
                     };
                     BlockPos pathStart = new BlockPos(from.getX(), groundY + 1, from.getZ()).relative(exit, toFrontEdge + 1);
                     BlockPos target = colony.getCenter();
                     IBuilding hall = (IBuilding)colony.getServerBuildingManager().getTownHall();
                     SiteSelector.Footprint targetBox = hall != null ? SiteSelector.boxOf(hall) : null;
                     Integer roadTop = null;
                     boolean stub = false;
                     if (building.getBuildingType().getBuildingBlock() == ModBlocks.blockHutTownHall) {
                        target = null;
                        targetBox = null;
                        Map<BlockPos, List<BlockPos>> roads = this.roadsOf(colony, level);
                        List<BlockPos> own = roads.getOrDefault(anchor, List.of());
                        List<List<BlockPos>> leadOn = new ArrayList<>();

                        for (Entry<BlockPos, List<BlockPos>> entry : roads.entrySet()) {
                           if (!entry.getKey().equals(anchor) && !entry.getValue().isEmpty()) {
                              leadOn.add(entry.getValue());
                           }
                        }

                        double best = Double.MAX_VALUE;

                        for (List<BlockPos> road : leadOn) {
                           for (BlockPos block : road) {
                              if (WorldUtil.isChunkLoaded(level, block.getX() >> 4, block.getZ() >> 4) && level.getBlockState(block).is(Blocks.DIRT_PATH)) {
                                 for (BlockPos mine : own) {
                                    if (Math.abs(mine.getX() - block.getX()) <= 1
                                       && Math.abs(mine.getZ() - block.getZ()) <= 1
                                       && Math.abs(mine.getY() - block.getY()) <= 1) {
                                       double away = mine.distSqr(pathStart);
                                       if (away < best) {
                                          best = away;
                                          target = block;
                                       }
                                       break;
                                    }
                                 }
                              }
                           }
                        }

                        if (target == null) {
                           for (List<BlockPos> road : leadOn) {
                              for (BlockPos block : road) {
                                 double away = (double)(block.getX() - pathStart.getX()) * (block.getX() - pathStart.getX())
                                    + (double)(block.getZ() - pathStart.getZ()) * (block.getZ() - pathStart.getZ());
                                 if (away < best
                                    && WorldUtil.isChunkLoaded(level, block.getX() >> 4, block.getZ() >> 4)
                                    && level.getBlockState(block).is(Blocks.DIRT_PATH)) {
                                    best = away;
                                    target = block;
                                 }
                              }
                           }
                        }

                        if (target == null) {
                           if (this.pendingRoadReconnects.stream().anyMatch(otherx -> otherx != building && otherx.getColony() == colony)) {
                              this.reconnectLater.add(building);
                           }

                           stub = true;
                           target = pathStart.relative(exit, 4);
                           roadTop = pathStart.getY() - 1;
                        } else {
                           roadTop = target.getY();
                        }
                     }

                     List<SiteSelector.Footprint> obstacles = new ArrayList<>(this.sacredGround(colony, null, anchor));

                     for (IBuilding other : colony.getServerBuildingManager().getBuildings().values()) {
                        if (!other.getPosition().equals(anchor)) {
                           obstacles.add(SiteSelector.boxOf(other));
                        }
                     }

                     int targetTop = roadTop != null ? roadTop : SiteSelector.yardTop(level, grounds, colony.getID(), target, targetBox);
                     if (this.carveDoorstepRoad(
                        colony,
                        level,
                        anchor,
                        pathStart,
                        exit,
                        SiteSelector.boxOf(building),
                        target,
                        targetTop,
                        targetBox,
                        obstacles,
                        roadTop != null ? 0 : 8,
                        stub
                     )) {
                        ColonyAutopilot.LOGGER.debug("[{}] road re-carved from the {}'s door", colony.getName(), building.getBuildingDisplayName());
                     }
                  }
               }
            }
         }
      }
   }

    private static boolean roadsDelegated(final IColony colony)
    {
        return GovernorSettings.permits(colony, StrategicPolicy.Category.ROADS)
          && GovernorSettings.permits(colony, StrategicPolicy.Category.SPENDING);
    }

   static GrowthDirector.Entrance builtEntrance(ServerLevel level, Tuple<BlockPos, BlockPos> corners, int groundY, Direction preferred) {
      int minX = ((BlockPos)corners.getA()).getX();
      int maxX = ((BlockPos)corners.getB()).getX();
      int minZ = ((BlockPos)corners.getA()).getZ();
      int maxZ = ((BlockPos)corners.getB()).getZ();
      MutableBlockPos pos = new MutableBlockPos();
      GrowthDirector.Entrance bestDoor = null;
      GrowthDirector.Entrance gate = null;

      for (int y = groundY; y <= groundY + 6 && bestDoor == null; y++) {
         for (int z = minZ; z <= maxZ; z++) {
            for (int x = minX; x <= maxX; x++) {
               if (WorldUtil.isChunkLoaded(level, x >> 4, z >> 4)) {
                  BlockState state = level.getBlockState(pos.set(x, y, z));
                  boolean door = state.getBlock() instanceof DoorBlock
                     && state.hasProperty(DoorBlock.HALF)
                     && state.getValue(DoorBlock.HALF) == DoubleBlockHalf.LOWER;
                  boolean isGate = !door && state.getBlock() instanceof FenceGateBlock;
                  if ((door || isGate) && (!isGate || gate == null) && state.hasProperty(HorizontalDirectionalBlock.FACING)) {
                     Direction axis = (Direction)state.getValue(HorizontalDirectionalBlock.FACING);
                     Direction way = null;
                     int shortest = Integer.MAX_VALUE;

                     for (Direction out : new Direction[]{axis, axis.getOpposite()}) {
                        BlockPos step = pos.immutable().relative(out);
                        int run = 0;
                        boolean open = true;

                        while (step.getX() >= minX && step.getX() <= maxX && step.getZ() >= minZ && step.getZ() <= maxZ) {
                           if (!WorldUtil.isChunkLoaded(level, step.getX() >> 4, step.getZ() >> 4)
                              || !level.getBlockState(step).getCollisionShape(level, step).isEmpty()) {
                              open = false;
                              break;
                           }

                           run++;
                           step = step.relative(out);
                        }

                        if (open && run < shortest) {
                           shortest = run;
                           way = out;
                        }
                     }

                     if (way != null) {
                        GrowthDirector.Entrance found = new GrowthDirector.Entrance(pos.immutable(), way);
                        if (!door) {
                           gate = found;
                        } else if (bestDoor == null || way == preferred && bestDoor.side() != preferred) {
                           bestDoor = found;
                        }
                     }
                  }
               }
            }
         }
      }

      return bestDoor != null ? bestDoor : gate;
   }

   private void requeueOrphanRoads(IColony colony, ServerLevel level) {
      Map<BlockPos, List<BlockPos>> ledger = this.roadsOf(colony, level);
      if (ledger.size() >= 2) {
         IBuilding hall = (IBuilding)colony.getServerBuildingManager().getTownHall();
         SiteSelector.Footprint hallBox = hall != null ? SiteSelector.boxOf(hall) : null;
         int hallYard = hall != null ? SiteSelector.yardTop(level, ColonyGrounds.get(level), colony.getID(), colony.getCenter(), hallBox) : 0;
         BlockPos centre = colony.getCenter();
         Map<Long, List<BlockPos>> columns = new HashMap<>();

         for (List<BlockPos> road : ledger.values()) {
            for (BlockPos block : road) {
               columns.computeIfAbsent(BlockPos.asLong(block.getX(), 0, block.getZ()), k -> new ArrayList<>()).add(block);
            }
         }

         for (Entry<BlockPos, List<BlockPos>> entry : ledger.entrySet()) {
            IBuilding owner = (IBuilding)colony.getServerBuildingManager().getBuilding(entry.getKey());
            List<BlockPos> blocks = entry.getValue();
            if (owner != null
               && owner.getBuildingLevel() > 0
               && !blocks.isEmpty()
               && !this.reconnectLater.contains(owner)
               && !this.pendingRoadReconnects.contains(owner)) {
               Set<Long> own = new HashSet<>();

               for (BlockPos block : blocks) {
                  own.add(block.asLong());
               }

               boolean joined = false;
               boolean loaded = true;

               for (BlockPos block : blocks) {
                  if (!WorldUtil.isChunkLoaded(level, block.getX() >> 4, block.getZ() >> 4)) {
                     loaded = false;
                     break;
                  }

                  if (hallBox != null
                     && hallBox.intersects(block.getX() - 1, block.getZ() - 1, block.getX() + 1, block.getZ() + 1)
                     && !entry.getKey().equals(hall.getPosition())) {
                     joined = true;
                     break;
                  }

                  if (hall != null
                     && !entry.getKey().equals(hall.getPosition())
                     && Math.abs(block.getX() - centre.getX()) <= 9
                     && Math.abs(block.getZ() - centre.getZ()) <= 9
                     && Math.abs(block.getY() - hallYard) <= 1) {
                     joined = true;
                     break;
                  }

                  for (int dx = -1; dx <= 1 && !joined; dx++) {
                     for (int dz = -1; dz <= 1 && !joined; dz++) {
                        List<BlockPos> beside = columns.get(BlockPos.asLong(block.getX() + dx, 0, block.getZ() + dz));
                        if (beside != null) {
                           for (BlockPos other : beside) {
                              if (!own.contains(other.asLong())
                                 && Math.abs(other.getY() - block.getY()) <= 1
                                 && (!WorldUtil.isChunkLoaded(level, other.getX() >> 4, other.getZ() >> 4) || level.getBlockState(other).is(Blocks.DIRT_PATH))) {
                                 joined = true;
                                 break;
                              }
                           }
                        }
                     }
                  }

                  if (joined) {
                     break;
                  }
               }

               if (loaded && !joined) {
                  ColonyAutopilot.LOGGER
                     .info(
                        "[{}] the road from the {}'s door does not touch the village — queued for a re-carve", colony.getName(), SiteSelector.plainName(owner)
                     );
                  this.reconnectLater.add(owner);
               }
            }
         }
      }
   }

   private void requeueDeadRoads(IColony colony, ServerLevel level) {
      Map<BlockPos, List<BlockPos>> roads = this.roadsOf(colony, level);
      Map<Long, List<BlockPos>> byColumn = new HashMap<>();

      for (List<BlockPos> blocks : roads.values()) {
         for (BlockPos block : blocks) {
            byColumn.computeIfAbsent(BlockPos.asLong(block.getX(), 0, block.getZ()), k -> new ArrayList<>()).add(block);
         }
      }

      Map<BlockPos, GrowthDirector.DeadRoad> memo = this.deadRoads.computeIfAbsent(ColonyAutopilot.colonyKey(colony), k -> new HashMap<>());

      for (Entry<BlockPos, List<BlockPos>> entry : roads.entrySet()) {
         IBuilding owner = (IBuilding)colony.getServerBuildingManager().getBuilding(entry.getKey());
         if (owner != null && owner.getBuildingLevel() > 0 && !this.reconnectLater.contains(owner) && !this.pendingRoadReconnects.contains(owner)) {
            Set<Long> own = new HashSet<>();

            for (BlockPos block : entry.getValue()) {
               own.add(block.asLong());
            }

            int dead = 0;

            for (BlockPos block : entry.getValue()) {
               if (WorldUtil.isChunkLoaded(level, block.getX() >> 4, block.getZ() >> 4)
                  && deadRoadCell(level, block)
                  && !crossedHere(level, block, own, byColumn.get(BlockPos.asLong(block.getX(), 0, block.getZ())))) {
                  dead++;
               }
            }

            if (dead <= 3) {
               memo.remove(entry.getKey());
            } else {
               GrowthDirector.DeadRoad last = memo.get(entry.getKey());
               if (last == null || last.cells() != dead) {
                  memo.put(entry.getKey(), new GrowthDirector.DeadRoad(dead, false));
                  ColonyAutopilot.LOGGER
                     .info(
                        "[{}] the road from the {}'s door has lost more than {} of its blocks — queued for a re-carve",
                        new Object[]{colony.getName(), SiteSelector.plainName(owner), 3}
                     );
                  this.reconnectLater.add(owner);
               } else if (!last.told()) {
                  memo.put(entry.getKey(), new GrowthDirector.DeadRoad(dead, true));
                  ColonyAutopilot.LOGGER
                     .info(
                        "[{}] the road from the {}'s door was re-carved and is still {} cells short, where its carve cannot lay them (most often at a junction) — not queued again until that changes",
                        new Object[]{colony.getName(), SiteSelector.plainName(owner), dead}
                     );
               }
            }
         }
      }
   }

    private static boolean crossedHere(final ServerLevel level, final BlockPos cell, final Set<Long> own, final List<BlockPos> column)
    {
        for (final BlockPos other : column)
        {
            if (!own.contains(other.asLong()) && Math.abs(other.getY() - cell.getY()) <= 1
                  && (level.getBlockState(other).is(Blocks.DIRT_PATH) || level.getBlockState(other).is(Blocks.GLOWSTONE)))
            {
                return true;
            }
        }
        return false;
    }

   private static boolean keepJunctionBlock(ServerLevel level, BlockPos block, List<SiteSelector.Footprint> obstacles) {
      if (!WorldUtil.isChunkLoaded(level, block.getX() >> 4, block.getZ() >> 4)) {
         return true;
      }

      BlockState state = level.getBlockState(block);
      if (!state.is(Blocks.DIRT_PATH) && !state.is(Blocks.GLOWSTONE) && !state.is(Blocks.COBBLESTONE)) {
         if (deadRoadCell(level, block) && !shieldedColumn(obstacles, block.getX(), block.getZ())) {
            for (int up = 1; up <= 4; up++) {
               if (level.getBlockState(block.above(up)).is(Blocks.DIRT_PATH)) {
                  return false;
               }
            }

            WorldUtil.setBlockState(level, block, Blocks.DIRT_PATH.defaultBlockState());
            return true;
         } else {
            return false;
         }
      } else {
         return true;
      }
   }

    private static boolean deadRoadCell(final ServerLevel level, final BlockPos block)
    {
        final BlockState state = level.getBlockState(block);
        if (!state.canBeReplaced() && !VillageGrounds.isEarth(state.getBlock()) && !SporeCompat.isInfection(state.getBlock()))
        {
            return false;
        }
        final BlockPos under = block.below();
        final BlockState ground = level.getBlockState(under);
        return ground.isFaceSturdy(level, under, Direction.UP) && !SporeCompat.isInfection(ground.getBlock());
    }

    private static boolean endsOn(final List<BlockPos> other, final List<BlockPos> blocks, final Set<Long> shared)
    {
        final BlockPos last = other.get(other.size() - 1);
        for (final BlockPos block : blocks)
        {
            if (!shared.contains(block.asLong()) && Math.abs(block.getX() - last.getX()) <= 2 && Math.abs(block.getZ() - last.getZ()) <= 2
                  && Math.abs(block.getY() - last.getY()) <= 1)
            {
                return true;
            }
        }
        return false;
    }

   private void requeueSharers(IColony colony, Map<BlockPos, List<BlockPos>> ledger, BlockPos anchor, List<BlockPos> erased) {
      Map<Long, Integer> columns = new HashMap<>();

      for (BlockPos block : erased) {
         columns.merge(BlockPos.asLong(block.getX(), 0, block.getZ()), block.getY(), Math::max);
      }

      label65:
      for (Entry<BlockPos, List<BlockPos>> entry : ledger.entrySet()) {
         if (!entry.getKey().equals(anchor)) {
            IBuilding other = (IBuilding)colony.getServerBuildingManager().getBuilding(entry.getKey());
            if (other != null && !this.reconnectLater.contains(other)) {
               for (BlockPos block : entry.getValue()) {
                  for (int dx = -1; dx <= 1; dx++) {
                     for (int dz = -1; dz <= 1; dz++) {
                        Integer y = columns.get(BlockPos.asLong(block.getX() + dx, 0, block.getZ() + dz));
                        if (y != null && Math.abs(y - block.getY()) <= 1) {
                           if (this.mayRequeue(colony, anchor, other)) {
                              this.reconnectLater.add(other);
                           }
                           continue label65;
                        }
                     }
                  }
               }
            }
         }
      }
   }

   private void requeueDependents(IColony colony, Map<BlockPos, List<BlockPos>> ledger, BlockPos anchor, List<BlockPos> erased) {
      if (!erased.isEmpty()) {
         this.requeueSharers(colony, ledger, anchor, erased);

         for (IBuilding other : colony.getServerBuildingManager().getBuildings().values()) {
            if (!other.getPosition().equals(anchor) && other.getBuildingLevel() > 0 && !ledger.containsKey(other.getPosition())) {
               SiteSelector.Footprint box = SiteSelector.boxOf(other);

               for (BlockPos block : erased) {
                  if (box.intersects(block.getX() - 7 - 2, block.getZ() - 7 - 2, block.getX() + 7 + 2, block.getZ() + 7 + 2)) {
                     if (this.mayRequeue(colony, anchor, other)) {
                        this.reconnectLater.add(other);
                     }
                     break;
                  }
               }
            }
         }
      }
   }

   private boolean mayRequeue(IColony colony, BlockPos from, IBuilding other) {
      long now = colony.getWorld().getGameTime();
      Map<List<BlockPos>, Long> pairs = this.requeuedAt.computeIfAbsent(ColonyAutopilot.colonyKey(colony), k -> new HashMap<>());
      List<BlockPos> pair = List.of(from, other.getPosition());
      Long at = pairs.get(pair);
      if (at != null && now - at < 24000L) {
         return false;
      }

      pairs.put(pair, now);
      return true;
   }

   private boolean carveDoorstepRoad(
      IColony colony,
      ServerLevel level,
      BlockPos anchor,
      BlockPos pathStart,
      Direction facing,
      SiteSelector.Footprint ownGrounds,
      BlockPos target,
      int targetTop,
      SiteSelector.Footprint targetBox,
      List<SiteSelector.Footprint> obstacles,
      int reach,
      boolean stub
   ) {
      if (AutopilotConfig.survivalMode()) {
         return false;
      }

      Map<BlockPos, List<BlockPos>> ledger = this.roadsOf(colony, level);
      List<BlockPos> previous = ledger.get(anchor);
      Set<Long> liveRoads = new HashSet<>();
      Set<Long> liveBlocks = new HashSet<>();
      Map<Long, Integer> junctions = new HashMap<>();
      Map<Long, Integer> throughRoads = new HashMap<>();
      long doorDx = target.getX() - pathStart.getX();
      long doorDz = target.getZ() - pathStart.getZ();
      double onward = Math.sqrt(doorDx * doorDx + doorDz * doorDz) - 7.0;

      for (Entry<BlockPos, List<BlockPos>> entry : ledger.entrySet()) {
         if (!entry.getKey().equals(anchor)) {
            boolean leadsOn = false;
            boolean reaches = false;

            for (BlockPos block : entry.getValue()) {
               if (WorldUtil.isChunkLoaded(level, block.getX() >> 4, block.getZ() >> 4)) {
                  BlockState standing = level.getBlockState(block);
                  if (!standing.is(Blocks.DIRT_PATH) && !standing.is(Blocks.GLOWSTONE) && !standing.is(Blocks.COBBLESTONE)) {
                     continue;
                  }
               }

               liveRoads.add(BlockPos.asLong(block.getX(), 0, block.getZ()));
               liveBlocks.add(block.asLong());
               long dx = target.getX() - block.getX();
               long dz = target.getZ() - block.getZ();
               leadsOn |= onward > 0.0 && dx * dx + dz * dz < onward * onward;
               reaches |= Math.abs(block.getY() - targetTop) <= 1
                  && (
                     Math.abs(dx) <= reach + 1 && Math.abs(dz) <= reach + 1
                        || targetBox != null && targetBox.intersects(block.getX() - 2, block.getZ() - 2, block.getX() + 2, block.getZ() + 2)
                  );
            }

            if (leadsOn) {
               for (BlockPos block : entry.getValue()) {
                  throughRoads.merge(BlockPos.asLong(block.getX(), 0, block.getZ()), block.getY(), Math::min);
               }
            }

            if (reaches) {
               for (BlockPos block : entry.getValue()) {
                  if (WorldUtil.isChunkLoaded(level, block.getX() >> 4, block.getZ() >> 4) && !level.getBlockState(block).is(Blocks.COBBLESTONE)) {
                     junctions.merge(BlockPos.asLong(block.getX(), 0, block.getZ()), block.getY(), Math::max);
                  }
               }
            }
         }
      }

      int doorTop = pathStart.getY() - 1;
      BlockPos yard = pathStart.relative(facing.getOpposite());
      if (WorldUtil.isChunkLoaded(level, yard.getX() >> 4, yard.getZ() >> 4)) {
         int yardTop = VillagePaths.surfaceY(level, yard.getX(), yard.getZ());
         if (Math.abs(yardTop - doorTop) <= 1) {
            doorTop = yardTop;
         }
      }

      boolean adjacent = !stub
         && Math.abs(target.getX() - pathStart.getX()) <= 7
         && Math.abs(target.getZ() - pathStart.getZ()) <= 7
         && Math.abs(targetTop - doorTop) <= 1;

      for (int dx = -7; !stub && !adjacent && dx <= 7; dx++) {
         for (int dz = -7; dz <= 7; dz++) {
            Integer roadY = throughRoads.get(BlockPos.asLong(pathStart.getX() + dx, 0, pathStart.getZ() + dz));
            if (roadY != null
               && Math.abs(roadY - doorTop) <= 1
               && VillagePaths.walkable(level, pathStart, new BlockPos(pathStart.getX() + dx, roadY, pathStart.getZ() + dz))) {
               adjacent = true;
               break;
            }
         }
      }

      if (adjacent) {
         if (previous != null) {
            int joined = 0;

            for (Entry<BlockPos, List<BlockPos>> entry : ledger.entrySet()) {
               if (!entry.getKey().equals(anchor) && !entry.getValue().isEmpty() && endsOn(entry.getValue(), previous, liveBlocks)) {
                  joined++;
               }
            }

            if (joined > 0) {
               ColonyAutopilot.LOGGER
                  .debug(
                     "[{}] the door at {} opens onto the village, but {} road(s) join its own road — that stays",
                     new Object[]{colony.getName(), anchor.toShortString(), joined}
                  );
               return false;
            }

            List<BlockPos> left = VillagePaths.erase(level, colony, previous, liveBlocks, Set.of());
            if (left.isEmpty()) {
               ledger.remove(anchor);
            } else {
               ledger.put(anchor, left);
            }

            if (left.size() != previous.size()) {
               this.bootChanged.add(ColonyAutopilot.colonyKey(colony));
               this.saveRoads(colony, level);
               List<BlockPos> erased = new ArrayList<>();

               for (BlockPos block : previous) {
                  if (!liveBlocks.contains(block.asLong()) && !left.contains(block)) {
                     erased.add(block);
                  }
               }

               this.requeueDependents(colony, ledger, anchor, erased);
            }
         }

         BlockPos beside = pathStart.relative(facing.getClockWise());
         String lit = "no room for a lamp post beside it";
         boolean lampShielded = !WorldUtil.isChunkLoaded(level, beside.getX() >> 4, beside.getZ() >> 4);

         for (SiteSelector.Footprint shield : this.sacredGround(colony)) {
            if (lampShielded || shield.intersects(beside.getX(), beside.getZ(), beside.getX(), beside.getZ())) {
               lampShielded = true;
               break;
            }
         }

         if (!lampShielded) {
            BlockPos lamp = new BlockPos(beside.getX(), VillagePaths.surfaceY(level, beside.getX(), beside.getZ()), beside.getZ());
            int spacing = AutopilotConfig.get(colony, AutopilotConfig.LAMP_SPACING);
            if (Math.abs(lamp.getY() - (pathStart.getY() - 1)) <= 2) {
               if (VillagePaths.standingPost(level, lamp)) {
                  lit = "lamplit";
               } else if (VillagePaths.crowded(
                  lamp, VillagePaths.postsIn(level, lamp.getX() - spacing, lamp.getZ() - spacing, lamp.getX() + spacing, lamp.getZ() + spacing), spacing
               )) {
                  lit = "a lamp post stands within " + spacing + " blocks";
               } else if (VillagePaths.lamp(level, lamp)) {
                  lit = "lamplit";
               }
            }
         }

         ColonyAutopilot.LOGGER
            .debug("[{}] the door at {} opens onto the village — {}, no road stub carved", new Object[]{colony.getName(), anchor.toShortString(), lit});
         return false;
      } else {
         BlockPos elbow = pathStart.relative(facing, 4);
         List<SiteSelector.Footprint> guarded = new ArrayList<>(obstacles);
         guarded.add(ownGrounds);
         Set<Long> lastCarve = null;
         if (previous != null) {
            lastCarve = new HashSet<>();

            for (BlockPos block : previous) {
               lastCarve.add(block.asLong());
            }

            lastCarve.removeAll(liveBlocks);
         }

         RoadRouter.Survey survey = new RoadRouter.Survey(60000);
         survey.own = lastCarve;
         Set<Long> blind = new HashSet<>();
         int lampSpacing = AutopilotConfig.get(colony, AutopilotConfig.LAMP_SPACING);
         List<BlockPos> painted = VillagePaths.connect(
            level, colony, pathStart, true, elbow, obstacles, guarded, liveRoads, junctions, lastCarve, null, null, blind, reach, lampSpacing
         );
         Set<Long> fresh = new HashSet<>();

         for (BlockPos block : painted) {
            fresh.add(block.asLong());
         }

         for (int back = 0; back <= 4; back++) {
            BlockPos at = elbow.relative(facing.getOpposite(), back);
            boolean laid = false;

            for (BlockPos block : painted) {
               if (block.getX() == at.getX() && block.getZ() == at.getZ()) {
                  laid = true;
                  break;
               }
            }

            if (laid) {
               elbow = at;
               break;
            }
         }

         Set<Long> onwardPrevious = null;
         if (lastCarve != null) {
            onwardPrevious = new HashSet<>(lastCarve);
            onwardPrevious.removeAll(fresh);
         }

         if (!stub) {
            ColonyId key = ColonyAutopilot.colonyKey(colony);
            long now = level.getGameTime();
            Map<BlockPos, Long> refusedWalks = this.walkRefused.computeIfAbsent(key, k -> new HashMap<>());
            Long walkRefusedAt = refusedWalks.get(anchor);
            boolean walkFresh = walkRefusedAt != null && now - walkRefusedAt < 24000L;
            List<int[]> route = walkFresh
               ? null
               : RoadRouter.route(level, colony, elbow, target, targetTop, targetBox, reach, guarded, junctions, fresh, survey, 60000);
            int span = Math.max(Math.abs(target.getX() - elbow.getX()), Math.abs(target.getZ() - elbow.getZ()));
            Map<BlockPos, Long> refusedStairs = this.stairRefused.computeIfAbsent(key, k -> new HashMap<>());
            Map<BlockPos, Long> longerStairs = this.stairLonger.computeIfAbsent(key, k -> new HashMap<>());
            Long refusedAt = refusedStairs.get(anchor);
            Long longerAt = longerStairs.get(anchor);
            boolean freshLonger = longerAt != null && now - longerAt < 24000L;
            if ((route == null || route.size() > 2 * (span + reach) && !freshLonger) && (refusedAt == null || now - refusedAt >= 24000L)) {
               List<int[]> stair = RoadRouter.routeStair(level, colony, elbow, target, targetTop, targetBox, reach, guarded, junctions, fresh, survey, 60000);
               if (stair == null) {
                  refusedStairs.put(anchor, now);
                  if (route == null && !walkFresh) {
                     refusedWalks.put(anchor, now);
                  }
               } else if (route != null && stair.size() >= route.size()) {
                  longerStairs.put(anchor, now);
               } else {
                  refusedStairs.remove(anchor);
                  longerStairs.remove(anchor);
                  if (!stair.isEmpty()) {
                     ColonyAutopilot.LOGGER
                        .info(
                           "[{}] a stair from {} to {}: {} columns cut into the ground or filled against it, one block a column{}",
                           new Object[]{
                              colony.getName(),
                              elbow.toShortString(),
                              target.toShortString(),
                              stair.size(),
                              route == null ? "" : " (the walk round was " + route.size() + ")"
                           }
                        );
                  }

                  route = stair;
               }
            }

            if (route != null) {
               refusedWalks.remove(anchor);
            }

            if (route == null) {
               ColonyAutopilot.LOGGER
                  .info(
                     "[{}] no routed road from {} to {} — the straight line is carved (the router's debug line says why)",
                     new Object[]{colony.getName(), elbow.toShortString(), target.toShortString()}
                  );
            } else if (route.isEmpty()) {
               route = null;
            }

            painted.addAll(
               VillagePaths.connect(
                  level, colony, elbow, false, target, guarded, guarded, liveRoads, junctions, onwardPrevious, route, fresh, blind, reach, lampSpacing
               )
            );
            if (painted.isEmpty()) {
               route = RoadRouter.route(level, colony, pathStart, target, targetTop, targetBox, reach, guarded, junctions, null, survey, 60000);
               painted.addAll(
                  VillagePaths.connect(
                     level,
                     colony,
                     pathStart,
                     true,
                     target,
                     guarded,
                     guarded,
                     liveRoads,
                     junctions,
                     lastCarve,
                     route != null && !route.isEmpty() ? route : null,
                     null,
                     blind,
                     reach,
                     lampSpacing
                  )
               );
            }
         }

         this.lastCarveSpent = 60000 - survey.budgetLeft();
         if (painted.isEmpty()) {
            return false;
         }

         int roadEnd = painted.size();
         if (previous != null) {
            Set<Long> spare = new HashSet<>(liveBlocks);

            for (BlockPos block : painted) {
               spare.add(block.asLong());
            }

            IBuilding hallBuilding = (IBuilding)colony.getServerBuildingManager().getTownHall();

            for (Entry<BlockPos, List<BlockPos>> entry : ledger.entrySet()) {
               if (!entry.getKey().equals(anchor) && !entry.getValue().isEmpty()) {
                  BlockPos last = entry.getValue().get(entry.getValue().size() - 1);
                  boolean hallsRoad = hallBuilding != null && entry.getKey().equals(hallBuilding.getPosition());

                  for (BlockPos block : previous) {
                     if (!spare.contains(block.asLong())
                        && Math.abs(block.getX() - last.getX()) <= 2
                        && Math.abs(block.getZ() - last.getZ()) <= 2
                        && Math.abs(block.getY() - last.getY()) <= 1) {
                        if (hallsRoad) {
                           if (!this.reconnectLater.contains(hallBuilding) && this.mayRequeue(colony, anchor, hallBuilding)) {
                              this.reconnectLater.add(hallBuilding);
                           }
                           break;
                        }

                        if (!DashboardSiteSettings.pinnedRoadColumn(colony, block) && keepJunctionBlock(level, block, obstacles)) {
                           spare.add(block.asLong());
                           painted.add(block);
                        }
                     }
                  }
               }
            }

            List<BlockPos> kept = VillagePaths.erase(level, colony, previous, spare, blind);
            painted.addAll(kept);
            Set<Long> stillStanding = new HashSet<>();

            for (BlockPos block : kept) {
               stillStanding.add(block.asLong());
            }

            List<BlockPos> erased = new ArrayList<>();

            for (BlockPos block : previous) {
               if (!spare.contains(block.asLong()) && !stillStanding.contains(block.asLong())) {
                  erased.add(block);
               }
            }

            this.requeueDependents(colony, ledger, anchor, erased);
         }

         boolean changed = previous == null || previous.size() != painted.size() || !new HashSet<>(previous).containsAll(painted);
         if (changed) {
            this.bootChanged.add(ColonyAutopilot.colonyKey(colony));
         }

         ledger.put(anchor, painted);
         this.saveRoads(colony, level);
         if (blind.isEmpty()) {
            String broken = VillagePaths.breakIn(level, painted, roadEnd, pathStart);
            IBuilding owner = (IBuilding)colony.getServerBuildingManager().getBuilding(anchor);
            String door = owner != null ? SiteSelector.plainName(owner) : "building at " + anchor.toShortString();
            Map<BlockPos, String> breaks = this.lastBreak.computeIfAbsent(ColonyAutopilot.colonyKey(colony), k -> new HashMap<>());
            if (broken == null) {
               breaks.remove(anchor);
               ColonyAutopilot.LOGGER
                  .debug("[{}] the road from the {}'s door joins up end to end ({} blocks judged)", new Object[]{colony.getName(), door, roadEnd});
            } else if (!broken.equals(breaks.put(anchor, broken))) {
               ColonyAutopilot.LOGGER.warn("[{}] the road from the {}'s door does not join up: {}", new Object[]{colony.getName(), door, broken});
            }
         }

         return true;
      }
   }

   private Map<BlockPos, List<BlockPos>> roadsOf(IColony colony, ServerLevel level) {
      ColonyId key = ColonyAutopilot.colonyKey(colony);
      if (this.roadsLoaded.add(key)) {
         Map<BlockPos, List<BlockPos>> saved = ColonyGrounds.get(level).roads(colony.getID());
         if (!saved.isEmpty()) {
            this.roadLedger.put(key, saved);
         }
      }

      return this.roadLedger.computeIfAbsent(key, k -> new HashMap<>());
   }

   Set<Long> roadBlocks(IColony colony, ServerLevel level) {
      if (AutopilotConfig.get(colony, AutopilotConfig.BUILD_PATHS) && !this.liftedRoads.contains(ColonyAutopilot.colonyKey(colony))) {
         Set<Long> blocks = new HashSet<>();

         for (List<BlockPos> road : this.roadsOf(colony, level).values()) {
            for (BlockPos block : road) {
               blocks.add(block.asLong());
            }
         }

         return blocks;
      } else {
         return Set.of();
      }
   }

   Set<Long> roadEnds(IColony colony, ServerLevel level) {
      Set<Long> ends = new HashSet<>();

      for (List<BlockPos> road : this.roadsOf(colony, level).values()) {
         if (!road.isEmpty()) {
            ends.add(road.get(road.size() - 1).asLong());
         }
      }

      return ends;
   }

   void forgetLamp(IColony colony, ServerLevel level, BlockPos footing) {
      boolean changed = false;

      for (List<BlockPos> road : this.roadsOf(colony, level).values()) {
         changed |= road.removeIf(footing::equals);
      }

      if (changed) {
         this.saveRoads(colony, level);
      }
   }

   private void saveRoads(IColony colony, ServerLevel level) {
      ColonyGrounds.get(level).setRoads(colony.getID(), this.roadLedger.getOrDefault(ColonyAutopilot.colonyKey(colony), Map.of()));
   }

   private static void clearDoorsteps(ServerLevel level, IBuilding building, Set<Long> ownRoad) {
      Tuple<BlockPos, BlockPos> corners = building.getCorners();
      BlockPos hut = building.getPosition();
      int groundY = hut.getY() - ColonyGrounds.get(level).anchorOffset(building.getColony().getID(), hut, 1);
      int minX = ((BlockPos)corners.getA()).getX();
      int maxX = ((BlockPos)corners.getB()).getX();
      int minZ = ((BlockPos)corners.getA()).getZ();
      int maxZ = ((BlockPos)corners.getB()).getZ();
      MutableBlockPos pos = new MutableBlockPos();

      for (int x = minX; x <= maxX; x++) {
         for (int z = minZ; z <= maxZ; z++) {
            int dWest = x - minX;
            int dEast = maxX - x;
            int dNorth = z - minZ;
            int dSouth = maxZ - z;
            if (Math.min(Math.min(dWest, dEast), Math.min(dNorth, dSouth)) <= 3 && WorldUtil.isChunkLoaded(level, x >> 4, z >> 4)) {
               for (int y = groundY; y <= groundY + 6; y++) {
                  BlockState state = level.getBlockState(pos.set(x, y, z));
                  if (state.getBlock() instanceof DoorBlock
                     && state.hasProperty(DoorBlock.HALF)
                     && state.getValue(DoorBlock.HALF) == DoubleBlockHalf.LOWER
                     && state.hasProperty(HorizontalDirectionalBlock.FACING)) {
                     Direction axis = (Direction)state.getValue(HorizontalDirectionalBlock.FACING);
                     int alongAxis = axis.getAxis() == Axis.X ? dEast : dSouth;
                     int againstAxis = axis.getAxis() == Axis.X ? dWest : dNorth;
                     Direction positive = axis.getAxis() == Axis.X ? Direction.EAST : Direction.SOUTH;
                     Direction out = alongAxis <= againstAxis ? positive : positive.getOpposite();
                     int dug = 0;

                     for (int step = 1; step <= 2; step++) {
                        BlockPos base = pos.immutable().relative(out, step);
                        if (!DashboardSiteSettings.pinnedRoadColumn(building.getColony(), base)
                           && (!level.getBlockState(base).is(Blocks.DIRT_PATH) || !ownRoad.contains(base.asLong()))
                           && (!level.getBlockState(base.above()).is(Blocks.DIRT_PATH) || !ownRoad.contains(base.above().asLong()))) {
                           for (int height = 0; height <= 1; height++) {
                              BlockPos front = pos.immutable().relative(out, step).above(height);
                              BlockState blocking = level.getBlockState(front);
                              if (VillageGrounds.isEarth(blocking.getBlock()) || blocking.is(Blocks.DIRT_PATH) || blocking.is(Blocks.GRAVEL)) {
                                 WorldUtil.setBlockState(level, front, Blocks.AIR.defaultBlockState());
                                 dug++;
                              }
                           }
                        }
                     }

                     if (dug > 0) {
                        ColonyAutopilot.LOGGER
                           .info(
                              "[{}] dug the {}'s doorway at {} back out — {} block(s) had buried it",
                              new Object[]{building.getColony().getName(), building.getBuildingDisplayName(), pos.toShortString(), dug}
                           );
                     }
                  }
               }
            }
         }
      }
   }

   private record DeadRoad(int cells, boolean told) {
   }

   private record DefaultStyle(String name, StructurePackMeta pack) {
   }

   private record Design(boolean invisible, int tier, boolean mapped, String path, Blueprint blueprint) implements Comparable<GrowthDirector.Design> {
      public int compareTo(GrowthDirector.Design other) {
         int order = Boolean.compare(this.invisible, other.invisible);
         order = order != 0 ? order : Integer.compare(this.tier, other.tier);
         order = order != 0 ? order : Boolean.compare(other.mapped, this.mapped);
         order = order != 0 ? order : Boolean.compare(other.path.contains("/default/"), this.path.contains("/default/"));
         order = order != 0 ? order : Integer.compare(this.path.length(), other.path.length());
         return order != 0 ? order : this.path.compareTo(other.path);
      }
   }

   record Entrance(BlockPos door, Direction side) {
   }

   private record ExactDesign(StructurePackMeta pack, Blueprint blueprint) {
   }

   static final class GuardCensus {
      int knights;
      int huscarls;
      int archers;
      int marksmen;
      int gunners;
      int druids;
      int others;

      void add(JobEntry job, int heads, boolean countUnknown) {
         if (job != null) {
            if (job == ModJobs.knight.get()) {
               this.knights += heads;
            } else if (job == ModJobs.archer.get()) {
               this.archers += heads;
            } else if (job == ModJobs.druid.get()) {
               this.druids += heads;
            } else if (GrowthDirector.HUSCARL_JOB.equals(job.getKey())) {
               this.huscarls += heads;
            } else if (GrowthDirector.MARKSMAN_JOB.equals(job.getKey())) {
               this.marksmen += heads;
            } else if (GrowthDirector.GUNNER_JOB.equals(job.getKey())) {
               this.gunners += heads;
            } else if (countUnknown) {
               this.others += heads;
            }
         }
      }

      int melee() {
         return this.knights + this.huscarls;
      }

      int ranged() {
         return this.archers + this.marksmen + this.gunners;
      }

      int fighters() {
         return this.melee() + this.ranged() + this.others;
      }

      int total() {
         return this.fighters() + this.druids;
      }
   }

   record KitGoal(
      BlockPos site,
      BlockState state,
      BlockState siteState,
      String pack,
      String path,
      RotationMirror rotation,
      StrategicAction action,
      AddonApi.Region region,
      GrowthDirector.ResolvedStep step,
      List<String> styles,
      String defaultStyle,
      BlockPos preferred,
      int standing,
      SiteSelector.Footprint footprint,
      WeakReference<StructurePackMeta> packIdentity
   ) {
   }

   private record MaterialPlacement(long retryAt, String reason, BlockPos site, GrowthDirector.KitGoal kitGoal) {
      private MaterialPlacement(long retryAt, String reason, BlockPos site) {
         this(retryAt, reason, site, null);
      }
   }

   private record PlacementConstraint(BlockPos anchor, AddonApi.Region region, boolean external) {
   }

   private static final class RavineSurvey {
      final IColony colony;
      final ServerLevel level;
      final int minX;
      final int minZ;
      final int width;
      final int depth;
      final List<int[]> anchors;
      final List<SiteSelector.Footprint> shields;
      final Map<Long, BlockPos> roadOwner;
      final List<int[]> holes = new ArrayList<>();
      final Set<BlockPos> buriedRoads = new HashSet<>();
      final Map<Long, Integer> heights = new HashMap<>();
      final Map<Long, Integer> grades = new HashMap<>();
      final Map<Long, int[]> sunken = new HashMap<>();
      int probeReads;
      boolean judged;
      int cursor = 0;
      boolean waitingForTerraformer;

        RavineSurvey(final IColony colony, final ServerLevel level, final int minX, final int minZ, final int width, final int depth,
          final List<int[]> anchors, final List<SiteSelector.Footprint> shields, final Map<Long, BlockPos> roadOwner)
        {
            this.colony = colony;
            this.level = level;
            this.minX = minX;
            this.minZ = minZ;
            this.width = width;
            this.depth = depth;
            this.anchors = anchors;
            this.shields = shields;
            this.roadOwner = roadOwner;
        }
   }

   private record Rescue(String stepName, BlockPos frontier) {
   }

   record ResolvedStep(Block hut, String name, int minCitizens, int targetCount, int targetLevel, GrowthProfiles.Objective origin) {
        ResolvedStep(final Block hut, final String name, final int minCitizens, final int targetCount)
        {
            this(hut, name, minCitizens, targetCount, 0);
        }

        ResolvedStep(final Block hut, final String name, final int minCitizens, final int targetCount, final int targetLevel)
        {
            this(hut, name, minCitizens, targetCount, targetLevel, null);
        }
   }

   private record StagedFrontier(BlockPos frontier, long until) {
   }
}
