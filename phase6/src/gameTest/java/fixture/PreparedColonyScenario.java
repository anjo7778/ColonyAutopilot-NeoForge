package fixture;

import com.backwards.colonyautopilot.AutopilotConfig;
import com.backwards.colonyautopilot.ColonySettings;
import com.backwards.colonyautopilot.GrowthDirector;
import com.backwards.colonyautopilot.api.AddonApi.Region;
import com.google.gson.GsonBuilder;
import com.ldtteam.structurize.api.RotationMirror;
import com.ldtteam.structurize.blocks.interfaces.ISpecialCreativeHandlerAnchorBlock;
import com.ldtteam.structurize.blueprints.v1.Blueprint;
import com.ldtteam.structurize.blueprints.v1.BlueprintTagUtils;
import com.ldtteam.structurize.operations.PlaceStructureOperation;
import com.ldtteam.structurize.placement.StructurePlacer;
import com.ldtteam.structurize.storage.StructurePacks;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.ICitizen;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.buildingextensions.IBuildingExtension;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.managers.interfaces.IStatisticsManager;
import com.minecolonies.api.colony.requestsystem.request.IRequest;
import com.minecolonies.api.colony.requestsystem.token.IToken;
import com.minecolonies.api.crafting.ItemStorage;
import com.minecolonies.api.entity.citizen.AbstractEntityCitizen;
import com.minecolonies.api.entity.citizen.citizenhandlers.ICitizenDiseaseHandler;
import com.minecolonies.api.research.IGlobalResearch;
import com.minecolonies.api.research.IGlobalResearchTree;
import com.minecolonies.api.research.util.ResearchState;
import com.minecolonies.core.blocks.BlockScarecrow;
import com.minecolonies.core.colony.Colony;
import com.minecolonies.core.colony.buildingextensions.FarmField;
import com.minecolonies.core.colony.buildingextensions.FarmField.Stage;
import com.minecolonies.core.colony.buildings.modules.BuildingModules;
import com.minecolonies.core.colony.buildings.modules.BuildingStatisticsModule;
import com.minecolonies.core.colony.buildings.modules.CourierAssignmentModule;
import com.minecolonies.core.colony.buildings.modules.LivingBuildingModule;
import com.minecolonies.core.colony.buildings.modules.RestaurantMenuModule;
import com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule;
import com.minecolonies.core.colony.buildings.modules.settings.BoolSetting;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingFarmer;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingTownHall;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingFarmer.FarmerFieldsModule;
import com.minecolonies.core.datalistener.model.Disease;
import com.minecolonies.core.entity.citizen.EntityCitizen;
import com.minecolonies.core.research.LocalResearch;
import com.minecolonies.core.research.LocalResearchTree;
import com.minecolonies.core.tileentities.TileEntityRack;
import com.mojang.authlib.GameProfile;
import com.mojang.logging.LogUtils;
import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.Map.Entry;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Registry;
import net.minecraft.core.Direction.Plane;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.data.worldgen.features.TreeFeatures;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.util.Tuple;
import net.minecraft.world.item.DiggerItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.GameRules.BooleanValue;
import net.minecraft.world.level.GameRules.IntegerValue;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.FarmBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.levelgen.feature.ConfiguredFeature;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.ItemHandlerHelper;

final class PreparedColonyScenario {
   private static final String PACK = "Caledonia";
   private static final String INPUT_REVISION = "prepared-colony-v2";
   private static final ResourceLocation WOODWORK = ResourceLocation.parse("minecolonies:technology/woodwork");
   private static final int INITIAL_ADULTS = 11;
   private static final int SEED_LIMIT = 24000;
   private static final int SMOKE_TICKS = 12000;
   private static final long GROWTH_TICKS = 960000L;
   private static final long MIN_GROWTH_TICKS = 480000L;
   private static final List<PreparedColonyScenario.Site> SITES = List.of(
      new PreparedColonyScenario.Site("hall", "fundamentals/townhall1.blueprint", 0, 0, 1, false),
      new PreparedColonyScenario.Site("warehouse", "craftsmanship/storage/warehouse1.blueprint", 0, -24, 1, false),
      new PreparedColonyScenario.Site("builder1", "fundamentals/builder1.blueprint", -24, -24, 1, true),
      new PreparedColonyScenario.Site("builder2", "fundamentals/builder1.blueprint", 24, -24, 1, true),
      new PreparedColonyScenario.Site("builder3", "fundamentals/builder1.blueprint", 24, 0, 1, true),
      new PreparedColonyScenario.Site("sawmill", "craftsmanship/carpentry/sawmill1.blueprint", -24, 0, 1, true),
      new PreparedColonyScenario.Site("courier1", "craftsmanship/storage/deliveryman1.blueprint", -24, 24, 1, true),
      new PreparedColonyScenario.Site("courier2", "craftsmanship/storage/deliveryman1.blueprint", 24, 24, 1, true),
      new PreparedColonyScenario.Site("mine", "fundamentals/miner1.blueprint", 48, -24, 1, true),
      new PreparedColonyScenario.Site("forester", "fundamentals/lumberjack1.blueprint", 48, 0, 1, true),
      new PreparedColonyScenario.Site("farm", "agriculture/horticulture/farmer1.blueprint", -48, 0, 1, true),
      new PreparedColonyScenario.Site("cook", "fundamentals/cook1.blueprint", 0, 24, 1, true),
      new PreparedColonyScenario.Site("home1", "fundamentals/residence2.blueprint", -48, -48, 2, false),
      new PreparedColonyScenario.Site("home2", "fundamentals/residence2.blueprint", -24, -48, 2, false),
      new PreparedColonyScenario.Site("home3", "fundamentals/residence2.blueprint", 0, -48, 2, false),
      new PreparedColonyScenario.Site("home4", "fundamentals/residence2.blueprint", 24, -48, 2, false),
      new PreparedColonyScenario.Site("home5", "fundamentals/residence2.blueprint", 48, -48, 2, false),
      new PreparedColonyScenario.Site("home6", "fundamentals/residence2.blueprint", -48, 24, 2, false)
   );

   private PreparedColonyScenario() {
   }

   static void start(GameTestHelper test, boolean growth) {
      start(test, growth, false);
   }

   static void start(GameTestHelper test, boolean growth, boolean continuation) {
      start(test, growth, continuation, false);
   }

   static void start(GameTestHelper test, boolean growth, boolean continuation, boolean lowFuel) {
      start(test, growth, continuation, lowFuel, false);
   }

   static void start(GameTestHelper test, boolean growth, boolean continuation, boolean lowFuel, boolean studyOnly) {
      start(test, growth, continuation, lowFuel, studyOnly, null);
   }

   static void start(GameTestHelper test, boolean growth, boolean continuation, boolean lowFuel, boolean studyOnly, EnduranceWindow endurance) {
      if (endurance != null && (!growth || !continuation || lowFuel || studyOnly)) {
         throw new IllegalArgumentException("Endurance requires the prepared growth setup");
      }
      if (StructurePacks.getStructurePack("Caledonia") == null) {
         test.assertTrue(test.getTick() < 1000L, "Prepared colony requires the installed Caledonia style");
         test.runAfterDelay(10L, () -> start(test, growth, continuation, lowFuel, studyOnly, endurance));
      } else {
         test.assertTrue(NaturalWorldBootstrap.economyIsolated(), "Launch prepared acceptance with -Dcolonyautopilot.fixture.economicIsolation=true");
         NaturalRegistryObservation.assertAndRecord(test);
         var scene = new PreparedColonyScenario.Scene(test, growth, continuation);
         scene.lowFuel = lowFuel;
         scene.endurance = endurance;
         if (studyOnly) {
            scene.studyOnly = true;
            scene.sites.add(new Site("studyUniversity", "education/university1.blueprint", 0, 52, 1, true));
            scene.sites.add(new Site("studyMine2", "fundamentals/miner1.blueprint", 48, 24, 1, false));
            scene.sites.add(new Site("studyMine3", "fundamentals/miner1.blueprint", 48, 48, 1, false));
         }
         scene.initialize();
      }
   }

   private static List<Item> toolsFor(String name) {
      if (name.startsWith("builder") || name.equals("mine")) {
         return List.of(Items.STONE_PICKAXE, Items.STONE_AXE, Items.STONE_SHOVEL);
      } else {
         return !name.equals("forester") && !name.equals("farm") ? List.of() : List.of(Items.STONE_AXE, Items.STONE_HOE);
      }
   }

   private static Map<Item, Integer> seedStock() {
      LinkedHashMap<Item, Integer> items = new LinkedHashMap<>();
      items.put(Items.BREAD, 64);
      items.put(Items.OAK_LOG, 128);
      items.put(Items.SPRUCE_LOG, 128);
      items.put(Items.BIRCH_LOG, 64);
      items.put(Items.COBBLESTONE, 512);
      items.put(Items.STONE, 128);
      items.put(Items.DIORITE, 64);
      items.put(Items.GRAVEL, 64);
      items.put(Items.SAND, 64);
      items.put(Items.GLASS, 32);
      items.put(Items.COAL, 128);
      items.put(Items.IRON_INGOT, 64);
      items.put(Items.WHITE_WOOL, 32);
      items.put(Items.LEATHER, 16);
      items.put(Items.SUGAR_CANE, 64);
      items.put(Items.BOOK, 8);
      items.put(Items.POTATO, 64);
      items.put(Items.WHEAT_SEEDS, 32);
      items.put(Items.OAK_SAPLING, 16);
      items.put(Items.SPRUCE_SAPLING, 16);
      items.put(Items.BIRCH_SAPLING, 16);
      items.put(Items.TORCH, 64);
      items.put(Items.LADDER, 64);
      items.put(Items.STRING, 32);
      items.put(Items.STONE_PICKAXE, 4);
      items.put(Items.STONE_AXE, 4);
      items.put(Items.STONE_SHOVEL, 4);
      items.put(Items.STONE_HOE, 4);
      items.putAll(initialCareKit());
      return items;
   }

   private static Map<Item, Integer> initialCareKit() {
      LinkedHashMap<Item, Integer> items = new LinkedHashMap<>();
      items.put(Items.CARROT, 32);
      items.put(Items.POPPY, 8);
      items.put(Items.DANDELION, 8);
      items.put(Items.KELP, 8);
      items.put(Items.HONEY_BOTTLE, 2);
      items.put(Items.GOLDEN_APPLE, 2);
      return items;
   }

   private static void count(IItemHandler inventory, Map<String, Integer> result) {
      for (int slot = 0; slot < inventory.getSlots(); slot++) {
         ItemStack stack = inventory.getStackInSlot(slot);
         if (!stack.isEmpty()) {
            result.merge(BuiltInRegistries.ITEM.getKey(stack.getItem()).toString(), stack.getCount(), Integer::sum);
         }
      }
   }

   private record Footprint(String name, int minX, int maxX, int minZ, int maxZ) {
      boolean overlaps(PreparedColonyScenario.Footprint other) {
         return this.minX <= other.maxX && this.maxX >= other.minX && this.minZ <= other.maxZ && this.maxZ >= other.minZ;
      }
   }

   private static final class Scene {
      final GameTestHelper test;
      final ServerLevel level;
      final boolean growth;
      final boolean continuation;
      boolean lowFuel;
      boolean studyOnly;
      EnduranceWindow endurance;
      Path enduranceLog;
      boolean witnessedAdult;
      final List<Site> sites = new ArrayList<>(SITES);
      final BlockPos center;
      final FakePlayer owner;
      final Colony colony;
      final Map<String, IBuilding> buildings = new LinkedHashMap<>();
      final Map<String, BlockPos> anchors = new LinkedHashMap<>();
      final Map<BlockPos, Integer> initialLevels = new LinkedHashMap<>();
      final List<ICitizenData> founders = new ArrayList<>();
      final Map<Integer, UUID> identities = new LinkedHashMap<>();
      final Map<Integer, Long> hungrySince = new HashMap<>();
      final Set<String> completedSteps = new HashSet<>();
      final Set<Long> completionDays = new HashSet<>();
      final Set<ChunkPos> tickets = new HashSet<>();
      final List<Map<String, Object>> placements = new ArrayList<>();
      final List<Map<String, Object>> suppliedStations = new ArrayList<>();
      final Map<String, PreparedColonyScenario.Footprint> footprints = new LinkedHashMap<>();
      final long seedStarted;
      int nextSite;
      PlaceStructureOperation placing;
      PreparedColonyScenario.Site current;
      BlockPos placementAnchor;
      Blueprint placementBlueprint;
      long released = -1L;
      long lastReport = -1L;
      long initialTrees;
      long initialMined;
      long initialCrops;
      NaturalGrowthObservation population;
      FoundingMovementAudit movement;
      boolean finished;

      Scene(GameTestHelper test, boolean growth, boolean continuation) {
         this.continuation = continuation;
         this.test = test;
         this.level = test.getLevel();
         this.growth = growth;
         this.center = test.absolutePos(new BlockPos(512, 80, 512));
         this.owner = FakePlayerFactory.get(this.level, new GameProfile(UUID.randomUUID(), "PreparedOwner"));
         this.owner.setGameMode(GameType.CREATIVE);
         this.owner.setInvulnerable(true);
         this.owner.setPos(Vec3.atBottomCenterOf(this.center.offset(12, 0, 12)));
         this.level.addNewPlayer(this.owner);
         this.colony = (Colony)IColonyManager.getInstance().createColony(this.level, this.center, this.owner, "Prepared colony acceptance", "Caledonia");
         test.assertTrue(this.colony != null, "Native colony creation failed");
         this.seedStarted = this.level.getGameTime();
      }

      void initialize() {
         this.test.assertTrue(AutopilotConfig.survivalMode(), "Prepared acceptance retains strict Survival Mode");
         this.validateFootprints();

         for (String key : List.of("growth.enabled", "autoupgrade.enabled", "research.autoResearch", "providence.enabled", "providence.restaurantMenus")) {
            this.setting(key, "false");
         }

         this.setting("strategy.mode", "auto");
         this.setting("strategy.allowSpending", "true");
         this.setting("planning.realisticProgression", "true");
         this.setting("planning.hutProcurement", "true");
         this.setting("growth.needsDriven", "true");
         this.setting("growth.expansion", "true");

         for (String key : List.of(
            "research.fullTree", "research.freeBuildSpeed", "research.freeBlacksmith", "research.freeBarracks", "research.freePopulation"
         )) {
            this.setting(key, "false");
         }

         BoolSetting moveIn = (BoolSetting)this.colony.getSettings().getSetting(BuildingTownHall.MOVE_IN);
         if (moveIn.getValue()) {
            moveIn.trigger();
         }

         for (int x = this.center.getX() - 88 >> 4; x <= this.center.getX() + 88 >> 4; x++) {
            for (int z = this.center.getZ() - 88 >> 4; z <= this.center.getZ() + 88 >> 4; z++) {
               ChunkPos chunk = new ChunkPos(x, z);
               if (this.level.setChunkForced(x, z, true)) {
                  this.tickets.add(chunk);
               }

               this.level.getChunk(x, z);
            }
         }

         for (BlockPos at : BlockPos.betweenClosed(
            new BlockPos(this.center.getX() - 80, this.level.getMinBuildHeight(), this.center.getZ() - 80), this.center.offset(80, -1, 80)
         )) {
            int y = at.getY() - this.center.getY();
            int x = at.getX() - this.center.getX();
            int z = at.getZ() - this.center.getZ();
            Block block = at.getY() == this.level.getMinBuildHeight()
               ? Blocks.BEDROCK
               : (y == -1 ? Blocks.GRASS_BLOCK : (y >= -3 ? Blocks.DIRT : Blocks.STONE));
            if (at.getY() > this.level.getMinBuildHeight() && y < -4 && Math.floorMod(x, 13) < 2 && Math.floorMod(z, 11) < 2 && Math.floorMod(y, 7) == 0) {
               block = Math.floorMod(x + z, 3) == 0 ? Blocks.COAL_ORE : Blocks.IRON_ORE;
            }

            this.level.setBlock(at, block.defaultBlockState(), 2);
         }

         Registry<ConfiguredFeature<?, ?>> trees = this.level.registryAccess().registryOrThrow(Registries.CONFIGURED_FEATURE);
         RandomSource random = RandomSource.create(20261122L);

         for (int x = -64; x <= 64; x += 8) {
            for (int z : new int[]{64, 76}) {
               ResourceKey<ConfiguredFeature<?, ?>> key = x % 3 == 0 ? TreeFeatures.BIRCH : (x % 3 == 1 ? TreeFeatures.OAK : TreeFeatures.SPRUCE);
               ((ConfiguredFeature)trees.getHolderOrThrow(key).value())
                  .place(this.level, this.level.getChunkSource().getGenerator(), random, this.center.offset(x, 0, z));
            }
         }

         IGlobalResearch woodwork = IGlobalResearchTree.getInstance().getResearch(PreparedColonyScenario.WOODWORK);
         this.test.assertTrue(woodwork != null, "Installed native Woodwork research is required");
         LocalResearch historical = new LocalResearch(woodwork.getId(), woodwork.getBranch(), woodwork.getDepth());
         historical.setState(ResearchState.FINISHED);
         this.colony.getResearchManager().getResearchTree().addResearch(woodwork.getBranch(), historical);
         woodwork.getEffects().forEach(this.colony.getResearchManager().getResearchEffects()::applyEffect);
         this.test.runAfterDelay(10L, this::placeNext);
      }

      void validateFootprints() {
         for (PreparedColonyScenario.Site site : this.sites) {
            Blueprint blueprint = StructurePacks.getBlueprint("Caledonia", site.blueprint(), true, this.level.registryAccess());
            this.test.assertTrue(blueprint != null, "Missing native prepared blueprint " + site.blueprint());
            int minX = site.x() - blueprint.getSizeX() / 2;
            int minZ = site.z() - blueprint.getSizeZ() / 2;
            PreparedColonyScenario.Footprint footprint = new PreparedColonyScenario.Footprint(
               site.name(), minX, minX + blueprint.getSizeX() - 1, minZ, minZ + blueprint.getSizeZ() - 1
            );
            this.test
               .assertTrue(
                  footprint.minX() >= -80 && footprint.maxX() <= 80 && footprint.minZ() >= -80 && footprint.maxZ() <= 80,
                  "Full prepared prefab exceeds the declared terrain: " + footprint
               );

            for (PreparedColonyScenario.Footprint prior : this.footprints.values()) {
               this.test.assertTrue(!footprint.overlaps(prior), "Full prepared prefabs overlap: " + footprint + " / " + prior);
            }

            this.footprints.put(site.name(), footprint);
         }

         PreparedColonyScenario.Footprint field = new PreparedColonyScenario.Footprint("potato field", -52, -44, -28, -20);

         for (PreparedColonyScenario.Footprint footprint : this.footprints.values()) {
            this.test.assertTrue(!field.overlaps(footprint), "Prepared field overlaps a full prefab: " + footprint);
         }
      }

      void placeNext() {
         this.guarded(
            () -> {
               this.colony.getPackageManager().getCloseSubscribers().add(this.owner);
               this.test.assertTrue(this.level.getGameTime() - this.seedStarted < 24000L, "Native prepared-building placement exceeded its declared bound");
               if (this.placing == null) {
                  if (this.nextSite == this.sites.size()) {
                     this.commission();
                     return;
                  }

                  this.current = this.sites.get(this.nextSite);
                  this.placementBlueprint = StructurePacks.getBlueprint("Caledonia", this.current.blueprint(), true, this.level.registryAccess());
                  this.test.assertTrue(this.placementBlueprint != null, "Missing native prepared blueprint " + this.current.blueprint());
                  BlockPos primary = this.placementBlueprint.getPrimaryBlockOffset();
                  BlockPos plot = this.center.offset(this.current.x(), 0, this.current.z());
                  this.placementAnchor = plot.offset(
                     primary.getX() - this.placementBlueprint.getSizeX() / 2,
                     BlueprintTagUtils.getGroundAnchorOffset(this.placementBlueprint, 1) - 1,
                     primary.getZ() - this.placementBlueprint.getSizeZ() / 2
                  );
                  this.placementBlueprint.setRotationMirror(RotationMirror.NONE, this.level);
                  BlockState anchorState = this.placementBlueprint.getBlockState(primary);
                  this.test
                     .assertTrue(
                        anchorState.getBlock() instanceof ISpecialCreativeHandlerAnchorBlock,
                        "Prepared blueprint lacks a native hut anchor: " + this.current.blueprint()
                     );
                  ISpecialCreativeHandlerAnchorBlock creative = (ISpecialCreativeHandlerAnchorBlock)anchorState.getBlock();
                  this.test
                     .assertTrue(
                        creative.setup(
                           this.owner,
                           this.level,
                           this.placementAnchor,
                           this.placementBlueprint,
                           RotationMirror.NONE,
                           true,
                           "Caledonia",
                           this.current.blueprint()
                        ),
                        "Native setup rejected " + this.current.blueprint()
                     );
                  this.placing = new PlaceStructureOperation(
                     new StructurePlacer(creative.getStructureHandler(this.level, this.placementAnchor, this.placementBlueprint, RotationMirror.NONE, true)),
                     this.owner
                  );
               }

               if (this.placing.apply(this.level)) {
                  IBuilding hut = (IBuilding)this.colony.getServerBuildingManager().getBuilding(this.placementAnchor);
                  this.test
                     .assertTrue(
                        hut != null && hut.isBuilt() && hut.getBuildingLevel() == this.current.level(),
                        "Native structure placement did not complete " + this.current.name()
                     );
                  this.test
                     .assertTrue(
                        "Caledonia".equals(hut.getStructurePack()) && this.current.blueprint().equals(hut.getBlueprintPath()),
                        "Prepared hut lost its exact installed blueprint identity"
                     );
                  PreparedColonyScenario.Footprint expected = this.footprints.get(this.current.name());
                  Tuple<BlockPos, BlockPos> corners = hut.getCorners();
                  this.test
                     .assertTrue(
                        ((BlockPos)corners.getA()).getX() == this.center.getX() + expected.minX()
                           && ((BlockPos)corners.getB()).getX() == this.center.getX() + expected.maxX()
                           && ((BlockPos)corners.getA()).getZ() == this.center.getZ() + expected.minZ()
                           && ((BlockPos)corners.getB()).getZ() == this.center.getZ() + expected.maxZ(),
                        "Native prefab footprint differs from its admitted full bounds: " + this.current.name()
                     );
                  this.buildings.put(this.current.name(), hut);
                  this.anchors.put(this.current.name(), this.placementAnchor);
                  this.placements
                     .add(
                        Map.of(
                           "name",
                           this.current.name(),
                           "blueprint",
                           this.current.blueprint(),
                           "level",
                           this.current.level(),
                           "anchor",
                           this.placementAnchor.toShortString(),
                           "containers",
                           hut.getContainers().size(),
                           "bounds",
                           ((BlockPos)hut.getCorners().getA()).toShortString() + " / " + ((BlockPos)hut.getCorners().getB()).toShortString()
                        )
                     );
                  LogUtils.getLogger()
                     .info(
                        "PREPARED_SEED placed {}/{} {} at {}",
                        new Object[]{this.nextSite + 1, this.sites.size(), this.current.name(), this.placementAnchor}
                     );
                  this.nextSite++;
                  this.placing = null;
               }

               this.test.runAfterDelay(1L, this::placeNext);
            }
         );
      }

      void commission() {
         this.seedBuilderStations();

         for (IBuilding hut : this.buildings.values()) {
            IItemHandler stock = hut.getItemHandlerCap();

            for (int slot = 0; slot < stock.getSlots(); slot++) {
               stock.extractItem(slot, Integer.MAX_VALUE, false);
            }

            this.initialLevels.put(hut.getID(), hut.getBuildingLevel());
         }

         this.test
            .assertTrue(this.colony.getCitizenManager().getCitizens().isEmpty(), "Move-in must remain off until the exact initial population is declared");

         for (int i = 0; i < 11; i++) {
            ICitizenData citizen = this.colony.getCitizenManager().createAndRegisterCivilianData();
            citizen.setIsChild(false);
            citizen.setGenderAndGenerateName(i % 2 != 0);
            BlockPos spawn = this.stand(this.center.offset(12 + i % 3, 0, 10 + i / 3));
            this.colony.getCitizenManager().spawnOrCreateCivilian(citizen, this.level, List.of(spawn), true);
            this.test.assertTrue(citizen.getEntity().isPresent(), "Declared prepared adult did not spawn");
            ((AbstractEntityCitizen)citizen.getEntity().orElseThrow()).setNoAi(true);
            citizen.setSaturation(20.0);
            this.founders.add(citizen);
            this.identities.put(citizen.getId(), ((AbstractEntityCitizen)citizen.getEntity().orElseThrow()).getUUID());
            IBuilding home = this.buildings.get("home" + (i / 2 + 1));
            this.test
               .assertTrue(
                  ((LivingBuildingModule)home.getModule(LivingBuildingModule.class)).assignCitizen(citizen), "Native home refused declared resident " + i
               );
         }

         int workerIndex = 0;
         IBuilding warehouse = this.buildings.get("warehouse");

         for (PreparedColonyScenario.Site site : this.sites) {
            if (this.studyOnly && site.name().startsWith("studyMine")) {
               this.buildings.get(site.name()).getModule(WorkerBuildingModule.class)
                     .setHiringMode(com.minecolonies.api.colony.buildings.HiringMode.MANUAL);
            }
            if (site.worker()) {
               IBuilding hut = this.buildings.get(site.name());
               ICitizenData citizen = this.founders.get(workerIndex++);
               WorkerBuildingModule jobs = site.name().equals("studyUniversity")
                     ? hut.getModuleMatching(WorkerBuildingModule.class, module -> module.getJobEntry() == com.minecolonies.api.colony.jobs.ModJobs.researcher.get())
                     : hut.getModule(WorkerBuildingModule.class);
               this.test.assertTrue(jobs != null && jobs.assignCitizen(citizen), "Native prepared job assignment failed: " + site.name());
               if (site.name().startsWith("courier")) {
                  this.test
                     .assertTrue(
                        ((CourierAssignmentModule)warehouse.getModule(CourierAssignmentModule.class)).assignCitizen(citizen),
                        "Native Warehouse must accept both initial Couriers"
                     );
               }

               for (Item tool : PreparedColonyScenario.toolsFor(site.name())) {
                  this.insert(citizen.getInventory(), tool, 1);
               }
            }
         }

         this.test.assertTrue(this.studyOnly ? workerIndex == 11 && this.founders.get(10).getWorkBuilding() == this.buildings.get("studyUniversity")
               : workerIndex == 10 && this.founders.get(10).getWorkBuilding() == null, "Verify the declared initial jobs and idle reserve");

         for (ICitizenData citizen : this.founders) {
            this.insert(citizen.getInventory(), Items.BREAD, 4);
         }

         IItemHandler stock = warehouse.getItemHandlerCap();

         for (Entry<Item, Integer> entry : PreparedColonyScenario.seedStock().entrySet()) {
            this.insert(stock, entry.getKey(), this.lowFuel && entry.getKey() == Items.COAL ? 16 : entry.getValue());
         }

         this.seedField();
         this.colony.getCitizenManager().calculateMaxCitizens();
         List<LivingBuildingModule> residents = this.buildings
            .values()
            .stream()
            .map(h -> (LivingBuildingModule)h.getModule(LivingBuildingModule.class))
            .filter(Objects::nonNull)
            .toList();
         int capacity = residents.stream().mapToInt(LivingBuildingModule::getModuleMax).sum();
         int beds = 0;

         for (PreparedColonyScenario.Site site : this.sites) {
            if (site.name().startsWith("home")) {
               IBuilding hut = this.buildings.get(site.name());
               Tuple<BlockPos, BlockPos> corners = hut.getCorners();
               beds += (int)BlockPos.betweenClosedStream((BlockPos)corners.getA(), (BlockPos)corners.getB())
                  .<BlockState>map(this.level::getBlockState)
                  .filter(s -> s.getBlock() instanceof BedBlock && s.getValue(BedBlock.PART) == BedPart.HEAD)
                  .count();
            }
         }

         this.test.assertTrue(capacity >= 12 && beds >= 12, "Prepared native homes must provide twelve actual usable places and physical beds");
         this.test
            .assertTrue(
               this.colony.getCitizenManager().getCurrentCitizenCount() < this.colony.getCitizenManager().getMaxCitizens()
                  && this.colony.getServerBuildingManager().getHouseWithSpareBed() != null
                  && this.founders.stream().anyMatch(ICitizen::isFemale)
                  && this.founders.stream().anyMatch(c -> !c.isFemale()),
               "Prepared native reproduction needs spare population capacity, an available home and both biological parent genders"
            );
         this.test
            .assertTrue(
               ((CourierAssignmentModule)warehouse.getModule(CourierAssignmentModule.class)).getAssignedCitizen().size() == 2,
               "Expected two actual Warehouse Courier assignments"
            );
         this.test
            .assertTrue(
               this.research().equals(Set.of(PreparedColonyScenario.WOODWORK)), "The sole supplied historical research must be Woodwork: " + this.research()
            );
         this.test
            .assertTrue(
               !this.buildings
                  .values()
                  .stream()
                  .anyMatch(
                     h -> h.getBuildingType().getBuildingBlock() == ModBlocks.blockHutBlacksmith
                        || !this.studyOnly && h.getBuildingType().getBuildingBlock() == ModBlocks.blockHutUniversity
                  ),
               "University and Blacksmith must be earned after release"
            );
         this.test
            .assertTrue(
               this.inventory().getOrDefault(BuiltInRegistries.ITEM.getKey(Items.BAKED_POTATO).toString(), 0) == 0,
               "Every baked potato must be earned after release; the prepared seed contains none"
            );
         this.validateBuilderStations();
         this.initialTrees = this.stat("trees_cut");
         this.initialMined = this.stat("blocks_mined");
         this.initialCrops = this.stat("crops_harvested");
         LinkedHashMap<String, Object> admission = new LinkedHashMap<>();
         admission.put("scenario", this.studyOnly && this.continuation ? "smith-only-staffed-university-three-initial-mines-two-manual" : this.studyOnly ? "research-only-staffed-university-three-initial-mines-two-manual" : this.lowFuel ? "prepared-low-fuel-16-coal" : this.continuation ? "prepared-colony-90-day-observation" : this.growth ? "prepared-colony-40-day-growth" : "prepared-colony-admission-and-native-smoke");
         admission.put("inputRevision", "prepared-colony-v2");
         admission.put("scope", "Declared prebuilt initial settlement; no bare-Town-Hall claim and no post-release fixture supplies");
         admission.put("preparedBuildings", this.placements);
         admission.put("initialAdults", 11);
         admission.put("initialJobs", this.studyOnly ? 11 : 10);
         admission.put("idleReserve", this.studyOnly ? 0 : 1);
         admission.put("livingCapacity", capacity);
         admission.put("physicalBedHeads", beds);
         admission.put("completePrefabFootprints", this.footprints.values());
         admission.put("nativeBirthPrerequisitesPresent", true);
         admission.put("suppliedEmptyBuilderStations", this.suppliedStations);
         admission.put("baselineResearch", List.of(PreparedColonyScenario.WOODWORK.toString()));
         admission.put("initialInventory", this.inventory());
         LinkedHashMap<String, Integer> careInputs = new LinkedHashMap<>();
         PreparedColonyScenario.initialCareKit().forEach((item, count) -> careInputs.put(BuiltInRegistries.ITEM.getKey(item).toString(), count));
         admission.put("finiteInitialCareKit", careInputs);
         admission.put(
            "careInputScope",
            "Added once to the initial Warehouse in v2; existing 64 Potatoes retained; no recurring supplies or claim of renewable Carrots or mixed-crop automation"
         );
         admission.put(
            "preparedTerrain",
            "Finite 161x161 plateau with continuous stone/ore strata down to world-bottom bedrock, vanilla tree features, one irrigated unplanted potato field"
         );
         admission.put("seedOnlyMutationEndsAt", this.level.getGameTime());
         admission.put("daylightCycle", true);
         admission.put("randomTickSpeed", 3);
         admission.put(
            "nativeMenuInitialization",
            "Paused only while assembling the declared seed; restored at release so Autopilot observes the complete initial food source before choosing an empty native menu"
         );
         admission.put("longRunTicks", this.continuation ? 2160000L : GROWTH_TICKS);
         admission.put("minimumSustainedTicks", 480000L);
         admission.put(
            "newGrowthGate",
            "At least three earned level completions on three days, new paid research, native crafted tools, 128 harvested crops and 128 Cook-served baked potatoes, native raw-material output, and an observed additional native adult"
         );
         if (this.endurance != null) {
            admission.put("scenario", "prepared-continuous-observation");
            admission.put("originalGrowthTicks", GROWTH_TICKS);
            admission.put("longRunTicks", this.endurance.deadline());
            admission.put("sampleIntervalTicks", EnduranceWindow.INTERVAL);
            try {
               this.enduranceLog = Path.of(System.getProperty("colonyautopilot.gameTestReport", "prepared.xml"))
                  .toAbsolutePath().resolveSibling("prepared-endurance.jsonl");
               Files.createDirectories(this.enduranceLog.getParent());
               Files.createFile(this.enduranceLog);
            } catch (IOException failure) {
               throw new IllegalStateException("Endurance requires a fresh evidence directory", failure);
            }
         }
         this.write("prepared-admission.json", admission);
         this.release();
      }

      void seedBuilderStations() {
         for (int i = 1; i <= 3; i++) {
            IBuilding hut = this.buildings.get("builder" + i);
            BlockPos rack = hut.getID().offset(-5, -1, 3);
            BlockPos table = rack.east();

            for (int upgrade = 1; upgrade <= 5; upgrade++) {
               Blueprint blueprint = StructurePacks.getBlueprint(
                  "Caledonia", "fundamentals/builder" + upgrade + ".blueprint", true, this.level.registryAccess()
               );
               this.test.assertTrue(blueprint != null, "Missing installed Builder upgrade blueprint " + upgrade);

               for (BlockPos position : List.of(rack, table)) {
                  BlockPos local = blueprint.getPrimaryBlockOffset().offset(position.subtract(hut.getID()));
                  this.test
                     .assertTrue(
                        blueprint.getBlockState(local).isAir() && blueprint.getBlockState(local.above()).isAir(),
                        "Supplied Builder workbench would replace an authored block or obstruct an upgrade: " + upgrade + " / " + position
                     );
               }
            }

            for (BlockPos position : List.of(rack, table)) {
               this.test
                  .assertTrue(
                     hut.isInBuilding(position)
                        && this.level.isEmptyBlock(position)
                        && this.level.isEmptyBlock(position.above())
                        && this.level.getBlockState(position.below()).isFaceSturdy(this.level, position.below(), Direction.UP),
                     "Supplied Builder workbench requires supported empty space owned by its Builder"
                  );
            }

            this.level.setBlockAndUpdate(rack, ModBlocks.blockRack.defaultBlockState());
            hut.registerBlockPosition(this.level.getBlockState(rack), rack, this.level);
            this.level.setBlockAndUpdate(table, Blocks.CRAFTING_TABLE.defaultBlockState());
            this.test
               .assertTrue(
                  hut.getContainers().contains(rack) && this.level.getBlockEntity(rack) instanceof TileEntityRack,
                  "Supplied empty rack must be registered to its actual Builder"
               );
         }
      }

      void validateBuilderStations() {
         try {
            Class<?> type = Class.forName("com.backwards.colonyautopilot.HutRecipeProcurement");
            Method scan = type.getDeclaredMethod("stations", IColony.class, ServerLevel.class, Region.class);
            scan.setAccessible(true);
            List<?> stations = (List<?>)scan.invoke(null, this.colony, this.level, null);

            for (int i = 1; i <= 3; i++) {
               IBuilding hut = this.buildings.get("builder" + i);
               Object admitted = null;

               for (Object station : stations) {
                  if (this.component(station, "owner") == hut) {
                     admitted = station;
                     break;
                  }
               }

               this.test.assertTrue(admitted != null, "Production hut procurement did not admit supplied Builder station " + i);
               Method valid = type.getDeclaredMethod("validStation", IColony.class, ServerLevel.class, admitted.getClass(), Region.class);
               valid.setAccessible(true);
               this.test
                  .assertTrue(
                     Boolean.TRUE.equals(valid.invoke(null, this.colony, this.level, admitted, null)),
                     "Production Builder station ownership/permission validation failed: " + i
                  );
               TileEntityRack rack = (TileEntityRack)this.component(admitted, "rack");
               BlockPos table = (BlockPos)this.component(admitted, "table");
               this.test
                  .assertTrue(
                     rack.getBlockPos().equals(hut.getID().offset(-5, -1, 3)) && table.equals(rack.getBlockPos().east()),
                     "Production station must use the exact declared empty rack and table"
                  );
               this.test
                  .assertTrue(
                     IntStream.range(0, rack.getInventory().getSlots()).allMatch(slot -> rack.getInventory().getStackInSlot(slot).isEmpty()),
                     "Builder station inputs must arrive later through paid native logistics"
                  );
               this.suppliedStations
                  .add(
                     Map.of(
                        "builder",
                        "builder" + i,
                        "rack",
                        rack.getBlockPos().toShortString(),
                        "table",
                        table.toShortString(),
                        "nativeStand",
                        ((BlockPos)this.component(admitted, "stand")).toShortString(),
                        "initialRackContents",
                        0,
                        "productionStationAdmitted",
                        true
                     )
                  );
            }

            LogUtils.getLogger().info("PREPARED_SEED supplied empty Builder stations {}", this.suppliedStations);
         } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("Could not validate supplied stations through production hut procurement", failure);
         }
      }

      Object component(Object record, String name) throws ReflectiveOperationException {
         Method accessor = record.getClass().getDeclaredMethod(name);
         accessor.setAccessible(true);
         return accessor.invoke(record);
      }

      void seedField() {
         BlockPos pos = this.center.offset(-48, 0, -24);

         for (BlockPos soil : BlockPos.betweenClosed(pos.offset(-4, -1, -4), pos.offset(4, -1, 4))) {
            this.level.setBlock(soil, (BlockState)Blocks.FARMLAND.defaultBlockState().setValue(FarmBlock.MOISTURE, 7), 2);
         }

         this.level.setBlock(pos.below(), Blocks.DIRT.defaultBlockState(), 2);

         for (BlockPos water : List.of(pos.offset(-4, -1, 0), pos.offset(4, -1, 0))) {
            this.level.setBlock(water, Blocks.WATER.defaultBlockState(), 2);
         }

         BlockState marker = ModBlocks.blockScarecrow.defaultBlockState();
         this.level.setBlockAndUpdate(pos, marker);
         this.level.setBlockAndUpdate(pos.above(), (BlockState)marker.setValue(BlockScarecrow.HALF, DoubleBlockHalf.UPPER));
         FarmField field = FarmField.create(pos, this.level);

         for (Direction direction : Plane.HORIZONTAL) {
            field.setRadius(direction, 4);
         }

         field.setSeed(new ItemStack(Items.POTATO));
         field.setFieldStage(Stage.HOED);
         this.colony.getServerBuildingManager().addBuildingExtension(field);
         this.test
            .assertTrue(
               ((FarmerFieldsModule)((BuildingFarmer)this.buildings.get("farm")).getModule(FarmerFieldsModule.class)).assignExtension(field),
               "Prepared Farmer must own its one actual irrigated field"
            );
      }

      void release() {
         this.owner.setGameMode(GameType.SURVIVAL);
         ((BooleanValue)this.level.getGameRules().getRule(GameRules.RULE_DAYLIGHT)).set(true, this.level.getServer());
         ((IntegerValue)this.level.getGameRules().getRule(GameRules.RULE_RANDOMTICKING)).set(3, this.level.getServer());
         this.level.setDayTime(1000L);

         for (ICitizenData citizen : this.founders) {
            ((AbstractEntityCitizen)citizen.getEntity().orElseThrow()).setNoAi(false);
         }

         BoolSetting moveIn = (BoolSetting)this.colony.getSettings().getSetting(BuildingTownHall.MOVE_IN);
         if (!moveIn.getValue()) {
            moveIn.trigger();
         }

         for (String key : List.of("growth.enabled", "autoupgrade.enabled", "research.autoResearch", "providence.restaurantMenus")) {
            this.setting(key, "true");
         }

         NativeCookObservation.reset(this.colony);
         PreparedConstructionObservation.start(this.test, this.colony, this.growth);
         PreparedFarmerDumpObservation.start(this.test, this.colony, this.growth);
         this.released = this.level.getGameTime();
         this.population = new NaturalGrowthObservation(this.test, this.colony);
         this.movement = FoundingMovementAudit.start(this.test, this.colony, true, this.growth ? "prepared-growth" : "prepared-smoke");
         this.movement.onObservedTick(audit -> {
            if ((this.level.getGameTime() - this.released) % 200L == 0L) {
               this.observe();
            }
         });
         LogUtils.getLogger()
            .info(
               "PREPARED_RELEASE tick={} initialAdults={} nativeBuildings={} frozenInventory={}",
               new Object[]{this.released, 11, this.buildings.size(), this.inventory()}
            );
      }

      void observe() {
         this.guarded(
            () -> {
               if (!this.finished) {
                  this.colony.getPackageManager().getCloseSubscribers().add(this.owner);
                  PreparedFarmerDumpObservation.sample(this.colony);
                  this.population.observe();
                  long now = this.level.getGameTime();
                  long elapsed = now - this.released;
                  this.test
                     .assertTrue(
                        NativeCookObservation.tally(this.colony).invalid() == 0L,
                        "Native Cook serving must have exact conserved inventory or direct-feeding evidence"
                     );
                  this.test
                     .assertTrue(
                        this.level.getGameRules().getBoolean(GameRules.RULE_DAYLIGHT) && this.level.getGameRules().getInt(GameRules.RULE_RANDOMTICKING) == 3,
                        "Growth must retain ordinary day/night and random ticks"
                     );

                  for (ICitizenData citizen : this.founders) {
                     AbstractEntityCitizen actor = (AbstractEntityCitizen)citizen.getEntity().orElse(null);
                     this.test
                        .assertTrue(
                           actor != null && actor.isAlive() && this.identities.get(citizen.getId()).equals(actor.getUUID()),
                           "A declared initial adult disappeared or was replaced: " + citizen.getId()
                        );
                     if (citizen.getSaturation() <= 0.0) {
                        this.hungrySince.putIfAbsent(citizen.getId(), now);
                        if ((now - this.hungrySince.get(citizen.getId())) % 2400L == 0 && actor instanceof EntityCitizen hungry) {
                           var bag = new TreeMap<String, Integer>();
                           PreparedColonyScenario.count(citizen.getInventory(), bag);
                           LogUtils.getLogger().info("HUNGRY {} id={} {} position={} state={} justAte={} working={} queue={} inventory={} custody={}",
                               elapsed, citizen.getId(), citizen.getJob() == null ? "none" : citizen.getJob().getClass().getSimpleName(),
                               actor.blockPosition(), hungry.getCitizenAI().getState(), citizen.justAte(), citizen.isWorking(),
                               citizen.getJob() instanceof com.minecolonies.core.colony.jobs.JobDeliveryman job ? job.getTaskQueue() : "-", bag,
                               citizen.getJob() instanceof com.backwards.colonyautopilot.CourierMealCustody.NativeJob access
                                     ? access.colonyautopilot$mealCustody() : "-");
                        }
                     } else {
                        this.hungrySince.remove(citizen.getId());
                     }

                     this.test
                        .assertTrue(
                           !this.hungrySince.containsKey(citizen.getId()) || now - this.hungrySince.get(citizen.getId()) < 24000L,
                           "Prepared colony left worker " + citizen.getId() + " without food for a full day"
                        );
                  }

                  for (IBuilding hut : this.colony.getServerBuildingManager().getBuildings().values()) {
                     int baseline = this.initialLevels.getOrDefault(hut.getID(), 0);
                     if (hut.isBuilt() && hut.getBuildingLevel() > baseline && this.completedSteps.add(hut.getID().asLong() + ":" + hut.getBuildingLevel())) {
                        this.completionDays.add(elapsed / 24000L);
                     }
                  }

                  Map<String, Object> snapshot = this.snapshot(elapsed);
                  if (this.lastReport < 0L || elapsed - this.lastReport >= 24000L) {
                     this.lastReport = elapsed;
                     this.write("prepared-progress.json", snapshot);
                     LogUtils.getLogger().info("PREPARED_PROGRESS {}", snapshot);
                  }

                  if (!this.growth) {
                     boolean output = this.stat("trees_cut") > this.initialTrees
                        || this.stat("blocks_mined") > this.initialMined
                        || this.stat("crops_harvested") > this.initialCrops;
                     if (elapsed >= 2400L && output && this.founders.stream().allMatch(c -> c.getSaturation() > 0.0)) {
                        this.finish("PASS_SEED_AND_NATIVE_WORK_ONLY", snapshot);
                        return;
                     }

                     this.test.assertTrue(elapsed < 12000L, "Prepared native smoke produced no continuing work within its bound: " + snapshot);
                  } else {
                     HashSet<ResourceLocation> freshResearch = new HashSet<>(this.research());
                     freshResearch.remove(PreparedColonyScenario.WOODWORK);
                     boolean tools = this.nativeCraftedTool();
                     boolean food = this.stat("crops_harvested") - this.initialCrops >= 128L && this.nativeServedBakedPotatoes() >= 128L;
                     boolean fed = this.colony
                        .getCitizenManager()
                        .getCitizens()
                        .stream()
                        .allMatch(c -> c.getSaturation() >= 5.0 && c.getHomeBuilding() != null);
                     long adults = this.colony.getCitizenManager().getCitizens().stream().filter(c -> !c.isChild()).count();
                     boolean complete = elapsed >= 480000L
                        && this.completedSteps.size() >= 3
                        && this.completionDays.size() >= 3
                        && !freshResearch.isEmpty()
                        && tools
                        && food
                        && fed
                        && adults > 11L
                        && this.stat("trees_cut") > this.initialTrees
                        && this.stat("blocks_mined") > this.initialMined;
                     if (this.studyOnly && this.continuation) {
                        if (tools && fed && food && freshResearch.stream().anyMatch(id -> id.getPath().endsWith("hittingiron"))) {
                           this.finish("PAID_STUDY_AND_SMITH_ONLY", snapshot);
                           return;
                        }
                        this.test.assertTrue(elapsed < 2160000L, "No staffed smith tool after study by day 90");
                        return;
                     }
                     if (this.studyOnly) {
                        if (freshResearch.stream().anyMatch(id -> id.getPath().endsWith("hittingiron"))) {
                           this.finish("PAID_STUDY_ONLY", snapshot);
                           return;
                        }
                        this.test.assertTrue(elapsed < GROWTH_TICKS, "No completed Hitting Iron within 40 days");
                        return;
                     }
                     if (this.lowFuel) {
                        if (elapsed >= 480000L && food && fed && this.nativeServedBakedPotatoes() >= 200) {
                           this.finish("LOW_FUEL_FOOD_ONLY",snapshot);
                           return;
                        }
                        this.test.assertTrue(elapsed < 576000L, "Kitchen failed to sustain 200 cooked meals from 16 initial coal: " + snapshot);
                        return;
                     }
                     if (this.endurance != null) {
                        if (complete && !this.witnessedAdult) {
                           this.population.requireAdditionalAdult();
                           this.witnessedAdult = true;
                        }
                        var day = this.endurance.observe(elapsed, this.stat("crops_harvested") - this.initialCrops,
                           this.nativeServedBakedPotatoes(), fed, complete);
                        if (day != null) {
                           snapshot.put("continuousObservation", day);
                           if (elapsed == GROWTH_TICKS || day.day() == 90 || day.day() == 365) {
                              this.write("prepared-day" + day.day() + ".json", snapshot);
                           }
                           try {
                              Files.writeString(this.enduranceLog, new GsonBuilder().create().toJson(day) + "\n",
                                 StandardCharsets.UTF_8, java.nio.file.StandardOpenOption.APPEND);
                           } catch (IOException failure) {
                              throw new IllegalStateException("Cannot preserve continuous evidence", failure);
                           }
                           if (elapsed == this.endurance.deadline()) {
                              this.test.assertTrue(day.reachedBy40(), "Missed the original prepared growth deadline at day 40");
                              this.test.assertTrue(day.growthNow(), "Prepared growth criteria missing at the endurance endpoint");
                              this.finish("PREPARED_ENDURANCE_OBSERVED", snapshot);
                           }
                        }
                        return;
                     }
                     if (complete) {
                        this.population.requireAdditionalAdult();
                        this.finish(this.continuation ? "CONTINUATION_TARGETS_OBSERVED" : "PASS_PREPARED_GROWTH", snapshot);
                        return;
                     }

                     if (this.continuation) {
                        if (elapsed == GROWTH_TICKS) { this.write("prepared-day40.json", snapshot); }
                        this.test.assertTrue(elapsed < 2160000L, "Extended observation did not reach the growth criteria by day 90: " + snapshot);
                     } else {
                        this.test.assertTrue(elapsed < GROWTH_TICKS, "Prepared colony did not meet the declared forty-day growth gate: " + snapshot);
                     }
                  }
               }
            }
         );
      }

      Map<String, Object> snapshot(long elapsed) {
         LinkedHashMap<String, Object> row = new LinkedHashMap<>();
         row.put("tick", this.level.getGameTime());
         row.put("elapsedTicks", elapsed);
         row.put("inputRevision", "prepared-colony-v2");
         row.put("initialAdults", 11);
         row.put(
            "citizens",
            this.colony
               .getCitizenManager()
               .getCitizens()
               .stream()
               .map(
                  c -> "#"
                     + c.getId()
                     + " child="
                     + c.isChild()
                     + " food="
                     + c.getSaturation()
                     + " home="
                     + (c.getHomeBuilding() != null)
                     + " job="
                     + (c.getJob() == null ? "none" : c.getJob().getClass().getSimpleName())
                     + " state="
                     + (c.getJob() != null && c.getJob().getWorkerAI() != null ? c.getJob().getWorkerAI().getState() : "none")
               )
               .toList()
         );
         row.put("earnedLevelCompletions", this.completedSteps.stream().sorted().toList());
         row.put("completionDays", this.completionDays.stream().sorted().toList());
         row.put("research", this.research().stream().map(Object::toString).sorted().toList());
         row.put("study", this.colony.getResearchManager().getResearchTree().getResearchInProgress().stream()
               .map(study -> study.getId() + "@" + study.getProgress()).toList());
         row.put("treesCut", this.stat("trees_cut") - this.initialTrees);
         row.put("blocksMined", this.stat("blocks_mined") - this.initialMined);
         row.put("cropsHarvested", this.stat("crops_harvested") - this.initialCrops);
         row.put("nativeServedBakedPotatoes", this.nativeServedBakedPotatoes());
         row.put("nativeReportedBakedPotatoes", this.nativeReportedBakedPotatoes());
         row.put("nativeCookTransferEvidence", NativeCookObservation.tally(this.colony));
         row.put("nativeCraftedTool", this.nativeCraftedTool());
         var toolHistory = new TreeMap<String, Integer>();
         for (IBuilding hut : this.colony.getServerBuildingManager().getBuildings().values()) {
            if (hut.getBuildingType().getBuildingBlock() != ModBlocks.blockHutSawmill
                  && hut.getBuildingType().getBuildingBlock() != ModBlocks.blockHutBlacksmith) continue;
            var module = hut.getModule(BuildingStatisticsModule.class);
            if (module == null) continue;
            var stats = module.getBuildingStatisticsManager();
            for (String type : stats.getStatTypes()) {
               if (type.startsWith("items_crafted_detail;")) toolHistory.put(type, (int) stats.getStatTotal(type));
            }
         }
         row.put("workshopOutput", toolHistory);
         row.put("inventory", this.inventory());
         row.put("planning", GrowthDirector.planningStatus(this.colony));
         row.put("constructionProjects", this.constructionObservation());
         row.put("builders", this.colony.getCitizenManager().getCitizens().stream()
            .filter(person -> person.getWorkBuilding() instanceof com.minecolonies.core.colony.buildings.workerbuildings.BuildingBuilder)
            .flatMap(person -> person.getEntity().stream().map(actor -> "#" + person.getId() + " hut="
               + person.getWorkBuilding().getID().toShortString() + " pos=" + actor.blockPosition().toShortString()
               + " navigationDone=" + actor.getNavigation().isDone() + " leisure=" + person.getLeisureTime()))
            .toList());
         var carpenterOrders = new java.util.ArrayList<String>();
         for (var person : this.colony.getCitizenManager().getCitizens()) {
            if (person.getJob() instanceof com.minecolonies.core.colony.jobs.JobSawmill job) {
               var tasks = new java.util.LinkedHashSet<>(job.getTaskQueue());
               tasks.addAll(job.getAssignedTasks());
               for (var token : tasks.stream().limit(12).toList()) {
                  var request = this.colony.getRequestManager().getRequestForToken(token);
                  if (request != null && request.getRequest() instanceof com.minecolonies.api.colony.requestsystem.requestable.crafting.AbstractCrafting craft) {
                     carpenterOrders.add(token + " " + request.getState() + " " + craft.getCount() + " " + craft.getStack()
                        + " queued=" + job.getTaskQueue().contains(token) + " inputs=" + this.recipeInputs(request, 0));
                  }
               }
            }
         }
         row.put("carpenterOrders", carpenterOrders);
         var buildCargo = new java.util.ArrayList<Map<String,Object>>();
         for (var person : this.colony.getCitizenManager().getCitizens()) {
            if (person.getWorkBuilding() instanceof com.minecolonies.core.colony.buildings.workerbuildings.BuildingBuilder hut
                  && hut.hasWorkOrder()) {
               var held = new TreeMap<String, Integer>();
               var atHut = new TreeMap<String, Integer>();
               PreparedColonyScenario.count(person.getInventory(), held);
               PreparedColonyScenario.count(hut.getItemHandlerCap(), atHut);
               buildCargo.add(Map.of("worker", person.getId(), "held", held, "atHut", atHut,
                  "remaining",hut.getNeededResources().values().stream().limit(64)
                       .map(part -> part.getAmount() + "x " + part.getItemStack()).toList()));
            }
         }
         row.put("buildCargo", buildCargo);
         row.put("deepBuilderTerrain", this.colony.getCitizenManager().getCitizens().stream()
            .filter(person -> person.getWorkBuilding() instanceof com.minecolonies.core.colony.buildings.workerbuildings.BuildingBuilder)
            .flatMap(person -> person.getEntity().stream())
            .filter(actor -> actor.blockPosition().getY() + 3 < actor.getCitizenData().getWorkBuilding().getID().getY()
               && actor.getNavigation().isDone())
            .limit(3).map(actor -> {
               var origin = actor.blockPosition();
               var layers = new java.util.ArrayList<String>();
               for (int dy = -1; dy <= 7; dy++) {
                  var layer = new StringBuilder();
                  for (int dz = -5; dz <= 5; dz++) {
                     if (dz != -5) { layer.append('/'); }
                     for (int dx = -5; dx <= 5; dx++) {
                        var at = origin.offset(dx, dy, dz);
                        if (!this.level.isLoaded(at)) { layer.append('?'); continue; }
                        var state = this.level.getBlockState(at);
                        layer.append(state.isAir() ? '.' : state.is(net.minecraft.world.level.block.Blocks.LADDER) ? 'L'
                           : state.is(net.minecraft.tags.BlockTags.STAIRS) ? 'S' : state.is(net.minecraft.tags.BlockTags.DIRT) ? 'D'
                           : state.is(net.minecraft.world.level.block.Blocks.STONE) ? '#' : 'X');
                     }
                  }
                  layers.add(layer.toString());
               }
               return Map.of("position",origin.toShortString(),"layers",layers);
            }).toList());
         row.put("nativeOpenRequests", this.requestObservation());
         try {
            var service = Class.forName("com.backwards.colonyautopilot.HutRecipeProcurement").getDeclaredField("economy");
            service.setAccessible(true);
            var economy = service.get(null);
            var activity = economy.getClass().getDeclaredField("foundingActivity");
            activity.setAccessible(true);
            row.put("tableActivity", String.valueOf(activity.get(economy)));
         } catch (ReflectiveOperationException error) {
            throw new IllegalStateException(error);
         }
         row.put("nativeFoodService", this.foodObservation());
         row.put("nativePatients", this.patientObservation());
         row.put(
            "workOrders",
            this.colony
               .getWorkManager()
               .getWorkOrders()
               .values()
               .stream()
               .map(o -> o.getID() + ":" + o.getLocation() + ":level=" + o.getTargetLevel())
               .toList()
         );
         return row;
      }

      List<Map<String, Object>> patientObservation() {
         ArrayList<Map<String, Object>> result = new ArrayList<>();

         for (ICitizenData person : this.colony.getCitizenManager().getCitizens()) {
            ICitizenDiseaseHandler health = person.getCitizenDiseaseHandler();
            if (health != null && health.isSick() && health.getDisease() != null) {
               Disease disease = health.getDisease();
               AbstractEntityCitizen actor = (AbstractEntityCitizen)person.getEntity().orElse(null);
               TreeMap<String, Integer> bag = new TreeMap<>();
               PreparedColonyScenario.count(person.getInventory(), bag);
               LinkedHashMap<String, Object> row = new LinkedHashMap<>();
               row.put("citizen", person.getId());
               row.put("disease", disease.id().toString());
               row.put("food", person.getSaturation());
               row.put("work", person.getWorkBuilding() == null ? null : person.getWorkBuilding().getID().toShortString());
               row.put("home", person.getHomeBuilding() == null ? null : person.getHomeBuilding().getID().toShortString());
               row.put("position", actor == null ? null : actor.position().toString());
               row.put("inventory", bag);
               row.put("cures", this.stackObservation(disease.cureItems().stream().map(ItemStorage::getItemStack).toList()));
               if (actor instanceof EntityCitizen patient) {
                  row.put("citizenAI", patient.getCitizenAI() == null ? "uninitialized" : String.valueOf(patient.getCitizenAI().getState()));
                  row.put("careReceipts", patient.getPersistentData().getList("colonyautopilot:early_care_requests", 10).toString());
               }

               result.add(row);
            }
         }

         return result;
      }

      List<Map<String, Object>> constructionObservation() {
         ArrayList<Map<String, Object>> result = new ArrayList<>();

         try {
            Field instance = GrowthDirector.class.getDeclaredField("instance");
            instance.setAccessible(true);
            Object director = instance.get(null);
            if (director == null) {
               return result;
            }

            Field upgradesField = GrowthDirector.class.getDeclaredField("upgrades");
            upgradesField.setAccessible(true);
            Object upgrades = upgradesField.get(director);
            if (upgrades == null) {
               return result;
            }

            Method supply = upgrades.getClass().getDeclaredMethod("researchSupplyStatus", IColony.class);
            supply.setAccessible(true);
            result.add(Map.of("researchSupply", String.valueOf(supply.invoke(upgrades, this.colony))));
            Method getter = upgrades.getClass().getDeclaredMethod("constructionPreflight");
            getter.setAccessible(true);
            Object preflight = getter.invoke(upgrades);
            Method upcoming = preflight.getClass().getDeclaredMethod("upcoming", IColony.class, int.class);
            upcoming.setAccessible(true);
            Method shortages = preflight.getClass().getDeclaredMethod("shortages", IColony.class, BlockPos.class, Block.class);
            shortages.setAccessible(true);

            for (Object project : (List)upcoming.invoke(preflight, this.colony, 16)) {
               BlockPos position = (BlockPos)this.component(project, "position");
               Block hut = (Block)this.component(project, "hut");
               LinkedHashMap<String, Object> row = new LinkedHashMap<>();
               row.put("position", position.toShortString());
               row.put("building", BuiltInRegistries.BLOCK.getKey(hut).toString());
               row.put("level", this.component(project, "level"));
               row.put("crew", String.valueOf(this.component(project, "crew")));
               row.put("bill", this.stackObservation((List<?>)this.component(project, "needed")));
               row.put("missing", this.stackObservation((List<?>)shortages.invoke(preflight, this.colony, position, hut)));
               result.add(row);
            }
         } catch (ReflectiveOperationException failure) {
            result.add(Map.of("observationError", failure.toString()));
         }

         return result;
      }

      List<Map<String, Object>> stackObservation(List<?> stacks) {
         return stacks.stream()
            .filter(ItemStack.class::isInstance)
            .map(ItemStack.class::cast)
            .map(
               stack -> Map.<String, Object>of(
                  "count", stack.getCount(), "sample", stack.isEmpty() ? "empty" : stack.copyWithCount(1).save(this.level.registryAccess()).toString()
               )
            )
            .toList();
      }

      List<Map<String, Object>> requestObservation() {
         ArrayList<Map<String, Object>> result = new ArrayList<>();
         HashSet<String> seen = new HashSet<>();

         for (IBuilding hut : this.colony.getServerBuildingManager().getBuildings().values()) {
            for (Collection<IToken<?>> tokens : hut.getOpenRequestsByRequestableType().values()) {
               for (IToken<?> token : tokens) {
                  if (result.size() >= 64) {
                     return result;
                  }

                  IRequest<?> request = this.colony.getRequestManager().getRequestForToken(token);
                  if (request != null && seen.add(token.toString())) {
                     LinkedHashMap<String, Object> row = new LinkedHashMap<>();
                     row.put("building", hut.getID().toShortString());
                     row.put("token", token.toString());
                     row.put("type", request.getRequest().getClass().getSimpleName());
                     row.put("state", request.getState().toString());
                     row.put("description", request.getShortDisplayString().getString());
                     if (request.getRequest() instanceof com.minecolonies.api.colony.requestsystem.requestable.StackList list
                           && list.getDescription().endsWith(".burnable")) {
                        row.put("fuel", List.of(list.getCount(), list.getMinimumCount(), list.getLeftOver(),
                            list.getRequestedItems().size(), request.getRequester().getId().equals(hut.getRequester().getId()) ? 1 : 0));
                     }
                     row.put("items", this.stackObservation(request.getDisplayStacks().stream().limit(8L).toList()));
                     result.add(row);
                  }
               }
            }
         }

         return result;
      }

      List<Map<String, Object>> foodObservation() {
         ArrayList<Map<String, Object>> result = new ArrayList<>();

         for (IBuilding hut : this.colony.getServerBuildingManager().getBuildings().values()) {
            var localStock = new java.util.TreeMap<String, Integer>();
            PreparedColonyScenario.count(hut.getItemHandlerCap(), localStock);
            localStock.keySet().retainAll(java.util.Set.of("minecraft:potato", "minecraft:bread", "minecraft:coal", "minecraft:charcoal", "minecraft:furnace", "minecraft:baked_potato",
               "minecraft:dirt", "minecraft:gravel", "minecraft:coarse_dirt", "minecraft:iron_ingot",
               "minecraft:campfire", "minecraft:stick", "minecraft:spruce_log", "minecraft:spruce_planks", "minecraft:spruce_stairs",
               "minecraft:spruce_fence", "minecraft:oak_log", "minecraft:oak_planks", "minecraft:carrot"));
            if (hut == this.colony.getServerBuildingManager().getTownHall()) {
               localStock.clear();
               PreparedColonyScenario.count(hut.getItemHandlerCap(), localStock);
               if (this.level.getBlockEntity(hut.getID()) instanceof TileEntityRack hallRack) {
                  result.add(Map.of("paidTools", hallRack.getPersistentData().getInt("colonyautopilot:founding_tools_crafted")));
               }
            }
            if (!localStock.isEmpty()) result.add(Map.of("hut", hut.getClass().getSimpleName(), "held", localStock));
            RestaurantMenuModule menu = (RestaurantMenuModule)hut.getModule(BuildingModules.RESTAURANT_MENU);
            if (menu != null) {
               result.add(
                  Map.of(
                     "building", hut.getID().toShortString(), "menu", this.stackObservation(menu.getMenu().stream().map(ItemStorage::getItemStack).toList())
                  )
               );
            }

            if (hut instanceof BuildingFarmer farm) {
               FarmerFieldsModule fields = (FarmerFieldsModule)farm.getModule(FarmerFieldsModule.class);

               for (IBuildingExtension extension : fields.getOwnedExtensions()) {
                  if (extension instanceof FarmField field) {
                     int planted = 0;
                     int mature = 0;
                     BlockPos at = field.getPosition();

                     for (BlockPos cell : BlockPos.betweenClosed(
                        at.offset(-field.getRadius(Direction.WEST), 0, -field.getRadius(Direction.NORTH)),
                        at.offset(field.getRadius(Direction.EAST), 0, field.getRadius(Direction.SOUTH))
                     )) {
                        if (this.level.isLoaded(cell)) {
                           BlockState state = this.level.getBlockState(cell);
                           if (state.getBlock() instanceof CropBlock crop) {
                              planted++;
                              if (crop.isMaxAge(state)) {
                                 mature++;
                              }
                           }
                        }
                     }

                     result.add(
                        Map.of(
                           "farmer",
                           hut.getID().toShortString(),
                           "field",
                           at.toShortString(),
                           "stage",
                           field.getFieldStage().toString(),
                           "observedCropBlocks",
                           planted,
                           "observedMatureCropBlocks",
                           mature
                        )
                     );
                  }
               }
            }
         }

         return result;
      }

      long nativeServedBakedPotatoes() {
         return NativeCookObservation.tally(this.colony).served();
      }

      long nativeReportedBakedPotatoes() {
         ItemStack meal = new ItemStack(Items.BAKED_POTATO);
         List<String> keys = Stream.of(meal.getDescriptionId(), meal.getHoverName().getString()).distinct().map(name -> "food_served_detail;" + name).toList();
         return this.colony
            .getServerBuildingManager()
            .getBuildings()
            .values()
            .stream()
            .filter(h -> h.getBuildingType().getBuildingBlock() == ModBlocks.blockHutCook)
            .map(h -> (BuildingStatisticsModule)h.getModule(BuildingStatisticsModule.class))
            .filter(Objects::nonNull)
            .mapToLong(module -> keys.stream().mapToLong(key -> module.getBuildingStatisticsManager().getStatTotal(key)).sum())
            .sum();
      }

      String recipeInputs(com.minecolonies.api.colony.requestsystem.request.IRequest<?> parent, int depth) {
         if (depth >= 4 || !parent.hasChildren()) { return ""; }
         var manager = this.colony.getRequestManager();
         return parent.getChildren().stream().limit(4).map(t -> {
            var input = manager.getRequestForToken(t);
            if (input == null) { return "missing"; }
            var kind = input.getRequest() instanceof com.minecolonies.api.colony.requestsystem.requestable.Stack item
               ? item.getStack() + " x " + item.getCount() : input.getRequest().getClass().getSimpleName();
            return kind + " " + input.getState() + " " + (manager.getPlayerResolver().getAllAssignedRequests().contains(t)
               ? "player" : manager.getRetryingRequestResolver().getAllAssignedRequests().contains(t) ? "retry" : "native")
               + this.recipeInputs(input, depth + 1);
         }).toList().toString();
      }

      boolean nativeCraftedTool() {
         List<String> toolKeys = BuiltInRegistries.ITEM
            .stream()
            .filter(item -> item instanceof DiggerItem)
            .map(item -> "items_crafted_detail;" + new ItemStack(item).getHoverName().getString())
            .toList();
         return this.colony
            .getServerBuildingManager()
            .getBuildings()
            .values()
            .stream()
            .filter(h -> h.getBuildingType().getBuildingBlock() == ModBlocks.blockHutBlacksmith && h.isBuilt() && !h.getAllAssignedCitizen().isEmpty())
            .map(h -> (BuildingStatisticsModule)h.getModule(BuildingStatisticsModule.class))
            .filter(Objects::nonNull)
            .anyMatch(module -> {
               IStatisticsManager stats = module.getBuildingStatisticsManager();
               return toolKeys.stream().anyMatch(k -> stats.getStatTotal(k) > 0);
            });
      }

      Map<String, Integer> inventory() {
         TreeMap<String, Integer> all = new TreeMap<>();

         for (IBuilding hut : this.colony.getServerBuildingManager().getBuildings().values()) {
            PreparedColonyScenario.count(hut.getItemHandlerCap(), all);
         }

         for (ICitizenData citizen : this.colony.getCitizenManager().getCitizens()) {
            PreparedColonyScenario.count(citizen.getInventory(), all);
         }

         return all;
      }

      Set<ResourceLocation> research() {
         return new HashSet<>(((LocalResearchTree)this.colony.getResearchManager().getResearchTree()).getCompletedList());
      }

      long stat(String key) {
         return this.colony.getStatisticsManager().getStatTotal(key);
      }

      void setting(String key, String value) {
         this.test
            .assertTrue(
               ColonySettings.set(this.colony, ColonySettings.key(key), value, "Prepared fixture", false) == null, "Unknown/invalid prepared setting " + key
            );
      }

      BlockPos stand(BlockPos near) {
         return BlockPos.withinManhattanStream(near, 6, 3, 6)
            .filter(
               p -> this.level.isEmptyBlock(p)
                  && this.level.isEmptyBlock(p.above())
                  && this.level.getBlockState(p.below()).isFaceSturdy(this.level, p.below(), Direction.UP)
            )
            .findFirst()
            .orElseThrow()
            .immutable();
      }

      void insert(IItemHandler stock, Item item, int count) {
         this.test
            .assertTrue(
               ItemHandlerHelper.insertItemStacked(stock, new ItemStack(item, count), false).isEmpty(),
               "Finite prepared stock did not fit: " + item + " x" + count
            );
      }

      void write(String filename, Object value) {
         try {
            Path report = Path.of(System.getProperty("colonyautopilot.gameTestReport", "prepared.xml")).toAbsolutePath();
            Files.createDirectories(report.getParent());
            Files.writeString(report.resolveSibling(filename), new GsonBuilder().setPrettyPrinting().create().toJson(value) + "\n", StandardCharsets.UTF_8);
         } catch (IOException failure) {
            throw new IllegalStateException("Could not retain prepared-colony evidence", failure);
         }
      }

      void guarded(Runnable action) {
         try {
            action.run();
         } catch (RuntimeException failure) {
            this.finished = true;
            if (this.movement != null) {
               this.movement.finish();
            }

            this.write(
               "prepared-result.json",
               Map.of(
                  "result",
                  "FAIL",
                  "message",
                  String.valueOf(failure.getMessage()),
                  "releasedTick",
                  this.released,
                  "inputRevision",
                  "prepared-colony-v2",
                  "scope",
                  "Prepared scenario only; retain this disposable world for diagnosis"
               )
            );
            throw failure;
         }
      }

      void finish(String status, Map<String, Object> snapshot) {
         this.finished = true;
         this.movement.finish();
         this.population.report();
         LinkedHashMap<String, Object> result = new LinkedHashMap<>(snapshot);
         result.put("result", status);
         result.put("noPostReleaseFixtureItemsCitizensResearchOrConstruction", true);
         result.put("strictMovementAudit", "Native stuck teleports disabled; no test positioning after release");
         result.put("fullPreparedGrowthAccepted", this.growth && !this.continuation && !this.lowFuel && !this.studyOnly);
         result.put("bareTownHallAccepted", false);
         this.write("prepared-result.json", result);
         LogUtils.getLogger().info("PREPARED_RESULT {}", status);
         this.test.succeed();
      }
   }

   private record Site(String name, String blueprint, int x, int z, int level, boolean worker) {
   }
}
