package fixture;

import com.backwards.colonyautopilot.AutopilotConfig;
import com.backwards.colonyautopilot.ColonySettings;
import com.backwards.colonyautopilot.ProvidenceSweep;
import com.ldtteam.common.network.PlayMessageType;
import com.ldtteam.structurize.storage.StructurePacks;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.ICitizen;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.permissions.Action;
import com.minecolonies.api.colony.permissions.IPermissions;
import com.minecolonies.api.colony.requestsystem.request.IRequest;
import com.minecolonies.api.colony.requestsystem.request.RequestState;
import com.minecolonies.api.colony.requestsystem.requestable.MinimumStack;
import com.minecolonies.api.colony.requestsystem.requestable.Stack;
import com.minecolonies.api.colony.requestsystem.token.IToken;
import com.minecolonies.api.crafting.ItemStorage;
import com.minecolonies.api.entity.citizen.AbstractEntityCitizen;
import com.minecolonies.api.inventory.InventoryCitizen;
import com.minecolonies.api.tileentities.AbstractTileEntityColonyBuilding;
import com.minecolonies.api.util.FoodUtils;
import com.minecolonies.api.util.Utils;
import com.minecolonies.core.blocks.BlockScarecrow;
import com.minecolonies.core.colony.Colony;
import com.minecolonies.core.colony.buildingextensions.FarmField;
import com.minecolonies.core.colony.buildings.modules.BuildingModules;
import com.minecolonies.core.colony.buildings.modules.RestaurantMenuModule;
import com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingFarmer;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingFarmer.FarmerFieldsModule;
import com.minecolonies.core.colony.jobs.JobCook;
import com.minecolonies.core.entity.ai.workers.service.EntityAIWorkCook;
import com.minecolonies.core.network.messages.server.colony.building.AlterRestaurantMenuItemMessage;
import com.minecolonies.core.tileentities.TileEntityRack;
import com.mojang.authlib.GameProfile;
import com.mojang.logging.LogUtils;
import io.netty.buffer.Unpooled;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.UUID;
import java.util.Map.Entry;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Direction.Plane;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.ShapelessRecipe;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.tick.ServerTickEvent.Post;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.IItemHandlerModifiable;
import net.neoforged.neoforge.items.ItemHandlerHelper;

@GameTestHolder("colonyautopilot_native_menu")
@PrefixGameTestTemplate(false)
public final class NativeMenuPreservationGameTest {
   private static final String BASE = "com.backwards.colonyautopilot.";

   @GameTest(template = "colony", batch = "native_menu_preservation", timeoutTicks = 240)
   public static void survivalPreservesNativeModdedChoicesComponentsAndSupplyRequest(GameTestHelper test) {
      run(
         test,
         scene -> {
            ItemStack soup = soup(test, scene);
            RestaurantMenuModule menu = menu(scene.cook());
            nativeEdit(scene, scene.owner(), scene.cook(), soup, true);
            ItemStack named = new ItemStack(Items.BREAD);
            named.set(DataComponents.CUSTOM_NAME, Component.literal("Owner's reserved loaf"));
            nativeEdit(scene, scene.owner(), scene.cook(), named, true);
            menu.addMenuItem(new ItemStack(Items.COOKIE));
            menu(scene.nether()).addMenuItem(soup.copy());
            test.assertTrue(
               menu.getMenu().size() == 3 && contains(menu, soup) && contains(menu, named),
               "Native authorized menu edits must admit the registered modded dish and exact named staple in Survival"
            );
            test.assertTrue(!ProvidenceSweep.postboxLocked(scene.colony()), "Survival must not lock the native menu editor");
            scene.cook().setBuildingLevel(5);
            test.assertTrue(!FoodUtils.canEatLevel(new ItemStack(Items.COOKIE), 4), "The temporary native eligibility control must be meaningful");
            IToken<?> request = scene.cook().createRequest(new Stack(soup.copyWithCount(3), 3, 1), true);
            IRequest<?> original = scene.colony().getRequestManager().getRequestForToken(request);
            test.assertTrue(original != null, "A genuine native soup supply request must exist");
            RequestState state = original.getState();
            ArrayList<ItemStorage> entries = new ArrayList<>(menu.getMenu());
            CompoundTag before = menuData(scene, menu);
            CompoundTag nether = menuData(scene, menu(scene.nether()));
            List<String> stock = inventory(scene);

            for (int pass = 0; pass < 3; pass++) {
               upkeep(scene);
            }

            test.assertTrue(
               before.equals(menuData(scene, menu))
                  && nether.equals(menuData(scene, menu(scene.nether())))
                  && entries.equals(new ArrayList(menu.getMenu()))
                  && entries.stream().allMatch(entry -> menu.getMenu().stream().anyMatch(current -> current == entry)),
               "Survival upkeep removed/replaced/reordered a real native menu choice or its exact components"
            );
            test.assertTrue(
               scene.colony().getRequestManager().getRequestForToken(request) == original && original.getState() == state,
               "Menu upkeep cancelled or replaced the original native soup request"
            );
            test.assertTrue(stock.equals(inventory(scene)), "Menu preservation changed real inventories");
            AutopilotConfig.SURVIVAL_MODE.set(false);
            setting(test, scene, "planning.realisticProgression", "true");
            upkeep(scene);
            test.assertTrue(
               before.equals(menuData(scene, menu))
                  && stock.equals(inventory(scene))
                  && original.getState() == state
                  && !ProvidenceSweep.postboxLocked(scene.colony()),
               "Realistic progression must preserve choices, paid stock and native edit authority independently"
            );
            LogUtils.getLogger()
               .info(
                  "[NATIVE MENU] PASS non-staple={} nativeRecipe=shapeless exactMenuEntries={} originalRequest={} state={} stockUnchanged=true",
                  new Object[]{BuiltInRegistries.ITEM.getKey(soup.getItem()), entries.size(), request, state}
               );
         }
      );
   }

   @GameTest(template = "colony", batch = "native_menu_preservation", timeoutTicks = 240)
   public static void emptyUnstockedMenuCreatesOnlyNativePaidSupplyDemand(GameTestHelper test) {
      run(
         test,
         scene -> {
            setting(test, scene, "economy.progressionMode", "false");
            List<String> stock = inventory(scene);
            test.assertTrue(menu(scene.cook()).getMenu().isEmpty(), "The Restaurant must begin with no menu or food");
            upkeep(scene);
            RestaurantMenuModule menu = menu(scene.cook());
            test.assertTrue(
               menu.getMenu().size() == 1 && contains(menu, new ItemStack(Items.BREAD)),
               "A permitted empty unstocked native menu must initialize one valid staple even without ColonyBucks progression"
            );
            test.assertTrue(stock.equals(inventory(scene)), "Empty-menu initialization granted food or changed inventory");
            menu.onColonyTick(scene.colony());
            List<IToken<?>> tokens = mealRequests(scene, new ItemStack(Items.BREAD));
            test.assertTrue(tokens.size() == 1, "The actual native menu must issue one ordinary MinimumStack food request: " + tokens);
            IRequest<?> demand = scene.colony().getRequestManager().getRequestForToken(tokens.getFirst());
            test.assertTrue(
               demand.getRequest() instanceof MinimumStack stack && stack.getCount() > 0,
               "The initialized menu must request a real bounded native food quantity"
            );
            upkeep(scene);
            menu.onColonyTick(scene.colony());
            test.assertTrue(
               tokens.equals(mealRequests(scene, new ItemStack(Items.BREAD))) && stock.equals(inventory(scene)),
               "Repeated upkeep duplicated the native paid demand or generated food before delivery"
            );
            test.assertTrue(menu.getMenu().size() <= scene.cook().getBuildingLevel() * 5, "Native menu capacity must remain in force");
            menu.addMenuItem(new ItemStack(Items.COBBLESTONE));
            test.assertTrue(menu.getMenu().size() == 1, "The real native menu must still reject a non-food item");
            LogUtils.getLogger()
               .info(
                  "[NATIVE MENU] PASS empty-unstocked nativeDemand={} quantity={} menuEntries=1 stockUnchanged=true",
                  tokens.getFirst(),
                  ((MinimumStack)demand.getRequest()).getCount()
               );
         }
      );
   }

   @GameTest(template = "colony", batch = "native_menu_preservation", timeoutTicks = 240)
   public static void emptyMenuUsesTheExistingStaffedPotatoFarmAndNativeCookingDemand(GameTestHelper test) {
      run(
         test,
         scene -> {
            NativeMenuPreservationGameTest.FarmSource source = potatoField(test, scene);
            staff(test, scene, source.farm());
            test.assertTrue(
               ((FarmerFieldsModule)source.farm().getModule(FarmerFieldsModule.class)).assignExtension(source.field()),
               "The real staffed Farmer must own its registered potato field"
            );
            ICitizenData cook = staff(test, scene, scene.cook());
            EntityAIWorkCook nativeCook = ((JobCook)cook.getJob()).generateAI();
            Method smeltable = method(nativeCook.getClass(), "isSmeltable", ItemStack.class);
            test.assertTrue(
               !(Boolean)smeltable.invoke(nativeCook, new ItemStack(Items.POTATO)), "The native Cook must initially refuse potatoes when its menu is empty"
            );
            List<String> stock = inventory(scene);
            upkeep(scene);
            RestaurantMenuModule menu = menu(scene.cook());
            test.assertTrue(
               menu.getMenu().size() == 1
                  && contains(menu, new ItemStack(Items.BAKED_POTATO))
                  && !contains(menu, new ItemStack(Items.BREAD))
                  && (Boolean)smeltable.invoke(nativeCook, new ItemStack(Items.POTATO)),
               "An empty Restaurant must select the staffed Farm's native smelting result, enabling real potato cooking"
            );
            test.assertTrue(
               contains(menu(scene.nether()), new ItemStack(Items.BREAD)),
               "The source preference belongs to the Restaurant, not an unrelated Nether Mine ration policy"
            );
            menu.onColonyTick(scene.colony());
            List<IToken<?>> requests = mealRequests(scene, new ItemStack(Items.BAKED_POTATO));
            test.assertTrue(
               requests.size() == 1 && mealRequests(scene, new ItemStack(Items.BREAD)).isEmpty(),
               "The selected meal must create one actual native potato-meal MinimumStack demand"
            );

            for (int pass = 0; pass < 3; pass++) {
               upkeep(scene);
               menu.onColonyTick(scene.colony());
            }

            test.assertTrue(
               requests.equals(mealRequests(scene, new ItemStack(Items.BAKED_POTATO))) && stock.equals(inventory(scene)),
               "Source-aware initialization must preserve its native demand without granting food, fuel, tools or ingredients"
            );
            source.field().setSeed(new ItemStack(Items.WHEAT_SEEDS));
            upkeep(scene);
            test.assertTrue(
               contains(menu, new ItemStack(Items.BAKED_POTATO))
                  && requests.equals(mealRequests(scene, new ItemStack(Items.BAKED_POTATO)))
                  && stock.equals(inventory(scene)),
               "A later field reconfiguration must not replace an existing menu or cancel its paid native request"
            );
            LogUtils.getLogger()
               .info("[NATIVE MENU] PASS staffed potato source -> baked potato, nativeCookAcceptsRaw=true nativeRequest={} noGrantedItems=true", requests);
         }
      );
   }

   @GameTest(template = "colony", batch = "native_menu_preservation", timeoutTicks = 240)
   public static void emptySourcedMenuAdmitsRealWarehouseBreadWithoutReplacingNativeCookingOrOwnerChoices(GameTestHelper test) {
      run(
         test,
         scene -> {
            NativeMenuPreservationGameTest.FarmSource source = potatoField(test, scene);
            staff(test, scene, source.farm());
            test.assertTrue(
               ((FarmerFieldsModule)source.farm().getModule(FarmerFieldsModule.class)).assignExtension(source.field()),
               "The original staffed Farmer must own the native potato source"
            );
            ICitizenData cook = staff(test, scene, scene.cook());
            EntityAIWorkCook nativeCook = ((JobCook)cook.getJob()).generateAI();
            Method smeltable = method(nativeCook.getClass(), "isSmeltable", ItemStack.class);
            IBuilding warehouse = hut(test, scene.colony(), ModBlocks.blockHutWareHouse, scene.hall().getID().west(10), "craftsmanship/storage/warehouse");
            IItemHandler storage = warehouse.getItemHandlerCap();
            test.assertTrue(
               storage != null && ItemHandlerHelper.insertItemStacked(storage, new ItemStack(Items.BREAD, 32), false).isEmpty(),
               "Declared finite starter Bread must occupy actual native Warehouse storage"
            );
            test.assertTrue(
               (Boolean)method(
                     Class.forName("com.backwards.colonyautopilot.DistrictPlanning"), "claimedAnchor", IColony.class, ServerLevel.class, BlockPos.class
                  )
                  .invoke(null, scene.colony(), scene.level(), warehouse.getID()),
               "The declared starter storage must be loaded inside the real colony claim"
            );
            List<String> stock = inventory(scene);
            RestaurantMenuModule menu = menu(scene.cook());
            IPermissions rights = scene.colony().getPermissions();
            boolean mayOpen = rights.hasPermission(rights.getRankOwner(), Action.OPEN_CONTAINER);
            test.assertTrue(mayOpen, "The native storage permission control must begin authorized");
            rights.setPermission(rights.getRankOwner(), Action.OPEN_CONTAINER, false);

            try {
               upkeep(scene);
               test.assertTrue(
                  menu.getMenu().size() == 1
                     && contains(menu, new ItemStack(Items.BAKED_POTATO))
                     && !contains(menu, new ItemStack(Items.BREAD))
                     && stock.equals(inventory(scene)),
                  "Inaccessible starter storage must not broaden the renewable menu or change its actual food"
               );
            } finally {
               rights.setPermission(rights.getRankOwner(), Action.OPEN_CONTAINER, mayOpen);
            }

            nativeEdit(scene, scene.owner(), scene.cook(), new ItemStack(Items.BAKED_POTATO), false);
            test.assertTrue(menu.getMenu().isEmpty(), "The authorized native editor must establish a new empty menu");
            upkeep(scene);
            test.assertTrue(
               menu.getMenu().size() == 2
                  && contains(menu, new ItemStack(Items.BAKED_POTATO))
                  && contains(menu, new ItemStack(Items.BREAD))
                  && (Boolean)smeltable.invoke(nativeCook, new ItemStack(Items.POTATO))
                  && menu.getMenu().size() <= scene.cook().getBuildingLevel() * 5,
               "An empty sourced menu must retain native potato cooking and admit its actual stocked Bread bridge within native capacity"
            );
            test.assertTrue(stock.equals(inventory(scene)), "Observing the starter food or initializing its menu granted or consumed items");
            menu.onColonyTick(scene.colony());
            List<IToken<?>> bread = mealRequests(scene, new ItemStack(Items.BREAD));
            List<IToken<?>> potatoes = mealRequests(scene, new ItemStack(Items.BAKED_POTATO));
            test.assertTrue(
               bread.size() == 1 && potatoes.size() == 1,
               "Both supported dishes must create their own real native MinimumStack demand: bread=" + bread + ", potatoes=" + potatoes
            );

            for (IToken<? extends Object> token : List.of(bread.getFirst(), potatoes.getFirst())) {
               IRequest<?> request = scene.colony().getRequestManager().getRequestForToken(token);
               test.assertTrue(
                  request.getRequest() instanceof MinimumStack stack && stack.getCount() > 0,
                  "Each bridge or renewable meal must still require an actual paid native food quantity"
               );
            }

            CompoundTag configured = menuData(scene, menu);

            for (int pass = 0; pass < 3; pass++) {
               upkeep(scene);
               menu.onColonyTick(scene.colony());
            }

            test.assertTrue(
               configured.equals(menuData(scene, menu))
                  && bread.equals(mealRequests(scene, new ItemStack(Items.BREAD)))
                  && potatoes.equals(mealRequests(scene, new ItemStack(Items.BAKED_POTATO)))
                  && stock.equals(inventory(scene)),
               "Repeated upkeep must retain both exact native requests and menu choices without granting food, fuel or ingredients"
            );
            nativeEdit(scene, scene.owner(), scene.cook(), new ItemStack(Items.BREAD), false);
            upkeep(scene);
            test.assertTrue(
               menu.getMenu().size() == 1
                  && contains(menu, new ItemStack(Items.BAKED_POTATO))
                  && !contains(menu, new ItemStack(Items.BREAD))
                  && potatoes.equals(mealRequests(scene, new ItemStack(Items.BAKED_POTATO)))
                  && stock.equals(inventory(scene)),
               "An owner's removal of the stocked bridge must persist without cancelling the other dish's native cooking demand"
            );
            LogUtils.getLogger()
               .info(
                  "[NATIVE MENU] PASS potato source plus real Warehouse Bread=32 nativeRequests=2 storagePermissionHonored=true ownerEditPreserved=true noGrantedItems=true"
               );
         }
      );
   }

   @GameTest(template = "colony", batch = "native_menu_preservation", timeoutTicks = 240)
   public static void unstaffedAndUnassignedFieldsKeepFallbackWithoutReplacingExistingMenus(GameTestHelper test) {
      run(
         test,
         scene -> {
            NativeMenuPreservationGameTest.FarmSource source = potatoField(test, scene);
            upkeep(scene);
            test.assertTrue(
               contains(menu(scene.cook()), new ItemStack(Items.BREAD)),
               "A registered but unassigned and unstaffed field must not invent an operating potato source"
            );
            menu(scene.cook()).removeMenuItem(new ItemStack(Items.BREAD));
            test.assertTrue(
               ((FarmerFieldsModule)source.farm().getModule(FarmerFieldsModule.class)).assignExtension(source.field()),
               "The native field ownership control must register"
            );
            upkeep(scene);
            test.assertTrue(contains(menu(scene.cook()), new ItemStack(Items.BREAD)), "An owned field without a Farmer must retain the existing fallback");
            staff(test, scene, source.farm());
            List<String> stock = inventory(scene);
            CompoundTag configured = menuData(scene, menu(scene.cook()));
            upkeep(scene);
            test.assertTrue(
               configured.equals(menuData(scene, menu(scene.cook()))) && stock.equals(inventory(scene)),
               "Staffing a new potato source cannot replace an already configured Bread menu"
            );
            nativeEdit(scene, scene.owner(), scene.cook(), new ItemStack(Items.BREAD), false);
            upkeep(scene);
            test.assertTrue(
               contains(menu(scene.cook()), new ItemStack(Items.BAKED_POTATO)) && stock.equals(inventory(scene)),
               "Only clearing the menu through the authorized native editor may admit a new source-aware first choice"
            );
            LogUtils.getLogger().info("[NATIVE MENU] PASS no-source fallback, unstaffed hold, configured-menu preservation, authorized empty-menu adaptation");
         }
      );
   }

   @GameTest(template = "colony", batch = "native_menu_preservation", timeoutTicks = 240)
   public static void disabledManualProtectedAndNativeAuthorityDenyInitialization(GameTestHelper test) {
      run(test, scene -> {
         List<String> stock = inventory(scene);
         setting(test, scene, "providence.restaurantMenus", "false");
         denied(test, scene, "disabled menu automation");
         setting(test, scene, "providence.restaurantMenus", "true");

         for (String mode : List.of("advisory", "paused")) {
            setting(test, scene, "strategy.mode", mode);
            denied(test, scene, mode + " governor");
         }

         setting(test, scene, "strategy.mode", "auto");
         setting(test, scene, "strategy.allowSpending", "false");
         denied(test, scene, "undelegated food spending");
         setting(test, scene, "strategy.allowSpending", "true");
         IPermissions rights = scene.colony().getPermissions();
         rights.setPermission(rights.getRankOwner(), Action.MANAGE_HUTS, false);

         try {
            denied(test, scene, "missing native hut-management authority");
         } finally {
            rights.setPermission(rights.getRankOwner(), Action.MANAGE_HUTS, true);
         }

         shield(scene, true);

         try {
            denied(test, scene, "manually protected Restaurant");
         } finally {
            shield(scene, false);
         }

         zone(scene, true);

         try {
            denied(test, scene, "protected Restaurant site");
         } finally {
            zone(scene, false);
         }

         scene.cook().setBuildingLevel(0);

         try {
            denied(test, scene, "unbuilt native hut with zero menu capacity");
         } finally {
            scene.cook().setBuildingLevel(1);
         }

         AutopilotConfig.MASTER_ENABLED.set(false);

         try {
            denied(test, scene, "disabled master");
         } finally {
            AutopilotConfig.MASTER_ENABLED.set(true);
         }

         FakePlayer var41 = FakePlayerFactory.get(scene.level(), new GameProfile(UUID.randomUUID(), "NoMenuAuthority"));
         rights.setPermission(rights.getRankNeutral(), Action.MANAGE_HUTS, false);
         nativeEdit(scene, var41, scene.cook(), soup(test, scene), true);
         test.assertTrue(menu(scene.cook()).getMenu().isEmpty(), "Native packet handling must still reject an unauthorized player's menu edit");
         test.assertTrue(stock.equals(inventory(scene)), "Denied menu operations changed real stock");
         upkeep(scene);
         test.assertTrue(menu(scene.cook()).getMenu().size() == 1, "Restored authority must admit exactly the pending empty menu initialization");
         LogUtils.getLogger().info("[NATIVE MENU] PASS denial controls=10 authorityRestored=true stockUnchanged=true");
      });
   }

   @GameTest(template = "colony", batch = "native_menu_preservation", timeoutTicks = 240)
   public static void expresslyAssistedProgressionKeepsItsSeparateNativeMenuPolicy(GameTestHelper test) {
      run(
         test,
         scene -> {
            ItemStack soup = soup(test, scene);
            menu(scene.cook()).addMenuItem(soup);
            List<String> stock = inventory(scene);
            AutopilotConfig.SURVIVAL_MODE.set(false);
            setting(test, scene, "planning.realisticProgression", "false");
            setting(test, scene, "economy.progressionMode", "true");
            setting(test, scene, "providence.restaurantMenus", "false");
            method(ProvidenceSweep.class, "ensureRestaurantMenus", IColony.class).invoke(null, scene.colony());
            RestaurantMenuModule menu = menu(scene.cook());
            test.assertTrue(
               !contains(menu, soup) && menu.getMenu().size() == 5 && ProvidenceSweep.postboxLocked(scene.colony()),
               "The explicitly assisted Progression policy and its native menu lock must remain scoped and unchanged"
            );
            nativeEdit(scene, scene.owner(), scene.cook(), new ItemStack(Items.BREAD), false);
            test.assertTrue(contains(menu, new ItemStack(Items.BREAD)), "The existing assisted-mode UI interceptor must still deny manual removal");
            test.assertTrue(stock.equals(inventory(scene)), "Testing legacy menu policy must not invoke free stock delivery");
            LogUtils.getLogger().info("[NATIVE MENU] PASS legacy-assisted menuEntries={} nativeEditorLocked=true stockUnchanged=true", menu.getMenu().size());
         }
      );
   }

   private static void run(GameTestHelper test, NativeMenuPreservationGameTest.Check check) {
      if (StructurePacks.getStructurePack("Caledonia") == null) {
         test.runAfterDelay(10L, () -> run(test, check));
      } else {
         ServerLevel level = test.getLevel();
         BlockPos at = test.absolutePos(new BlockPos(3, 2, 3));
         FakePlayer owner = FakePlayerFactory.get(level, new GameProfile(UUID.randomUUID(), "NativeMenuAudit"));
         owner.setPos(at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
         IColonyManager manager = IColonyManager.getInstance();
         IColony colony = manager.createColony(level, at, owner, "Disposable native menu", "Caledonia");
         boolean survival = (Boolean)AutopilotConfig.SURVIVAL_MODE.get();
         boolean master = (Boolean)AutopilotConfig.MASTER_ENABLED.get();

         try {
            test.assertTrue(colony != null, "Could not create native menu colony");
            AutopilotConfig.SURVIVAL_MODE.set(true);
            AutopilotConfig.MASTER_ENABLED.set(true);
            IBuilding hall = hut(test, colony, ModBlocks.blockHutTownHall, at, "fundamentals/townhall");
            IBuilding cook = hut(test, colony, ModBlocks.blockHutCook, at.offset(3, 0, 3), "fundamentals/cook");
            IBuilding nether = hut(test, colony, ModBlocks.blockHutNetherWorker, at.offset(6, 0, 6), "mystic/netherworker");
            NativeMenuPreservationGameTest.Scene scene = new NativeMenuPreservationGameTest.Scene(level, colony, owner, hall, cook, nether);

            for (Entry<String, String> entry : Map.ofEntries(
                  Map.entry("growth.enabled", "false"),
                  Map.entry("autoupgrade.enabled", "false"),
                  Map.entry("production.enabled", "false"),
                  Map.entry("providence.enabled", "false"),
                  Map.entry("providence.restaurantMenus", "true"),
                  Map.entry("economy.progressionMode", "true"),
                  Map.entry("planning.realisticProgression", "false"),
                  Map.entry("strategy.enabled", "true"),
                  Map.entry("strategy.mode", "auto"),
                  Map.entry("strategy.allowSpending", "true"),
                  Map.entry("zones.enabled", "true")
               )
               .entrySet()) {
               setting(test, scene, entry.getKey(), entry.getValue());
            }

            test.assertTrue(menu(cook).getMenu().isEmpty() && menu(nether).getMenu().isEmpty(), "New native menus must be empty");
            check.run(scene);
            test.succeed();
         } catch (Exception failure) {
            throw new IllegalStateException("Native menu control failed", failure);
         } finally {
            AutopilotConfig.SURVIVAL_MODE.set(survival);
            AutopilotConfig.MASTER_ENABLED.set(master);
            if (colony != null) {
               manager.deleteColonyByWorld(colony.getID(), false, level);
            }
         }
      }
   }

   private static IBuilding hut(GameTestHelper test, IColony colony, Block block, BlockPos pos, String path) {
      ServerLevel level = test.getLevel();
      level.setBlockAndUpdate(pos.below(), Blocks.STONE.defaultBlockState());
      level.setBlockAndUpdate(pos, block.defaultBlockState());
      AbstractTileEntityColonyBuilding tile = (AbstractTileEntityColonyBuilding)level.getBlockEntity(pos);
      tile.setStructurePack(StructurePacks.getStructurePack("Caledonia"));
      tile.setBlueprintPath(path + "1.blueprint");
      IBuilding hut = colony.getServerBuildingManager().addNewBuilding(tile, level);
      test.assertTrue(hut != null, "Could not register native menu hut " + path);
      hut.setBuildingLevel(1);
      hut.onUpgradeComplete(null, 1);
      return hut;
   }

   private static ItemStack soup(GameTestHelper test, NativeMenuPreservationGameTest.Scene scene) {
      Item item = (Item)BuiltInRegistries.ITEM.get(ResourceLocation.parse("minecolonies:potato_soup"));
      ItemStack stack = new ItemStack(item);
      Recipe<?> recipe = ((RecipeHolder)scene.level().getRecipeManager().byKey(ResourceLocation.parse("minecolonies:potato_soup")).orElseThrow()).value();
      test.assertTrue(
         recipe.getClass() == ShapelessRecipe.class
            && recipe.getResultItem(scene.level().registryAccess()).is(item)
            && FoodUtils.EDIBLE.test(stack)
            && FoodUtils.canEatLevel(stack, 0)
            && scene.cook().canEat(stack),
         "The non-staple control must be a genuine registered native edible meal with an actual supported shapeless recipe"
      );
      return stack;
   }

   private static RestaurantMenuModule menu(IBuilding hut) {
      return (RestaurantMenuModule)hut.getModule(
         hut.getBuildingType().getBuildingBlock() == ModBlocks.blockHutCook ? BuildingModules.RESTAURANT_MENU : BuildingModules.NETHERMINER_MENU
      );
   }

   private static boolean contains(RestaurantMenuModule menu, ItemStack stack) {
      return menu.getMenu().stream().anyMatch(entry -> ItemStack.isSameItemSameComponents(entry.getItemStack(), stack));
   }

   private static CompoundTag menuData(NativeMenuPreservationGameTest.Scene scene, RestaurantMenuModule menu) {
      CompoundTag data = new CompoundTag();
      menu.serializeNBT(scene.level().registryAccess(), data);
      return data;
   }

   private static List<String> inventory(NativeMenuPreservationGameTest.Scene scene) {
      List<String> result = new ArrayList<>();
      TreeSet<BlockPos> positions = new TreeSet<>();

      for (IBuilding hut : scene.colony().getServerBuildingManager().getBuildings().values()) {
         positions.add(hut.getID());
         positions.addAll(hut.getContainers());
      }

      for (BlockPos at : positions) {
         if (scene.level().getBlockEntity(at) instanceof TileEntityRack rack) {
            IItemHandlerModifiable bag = rack.getInventory();

            for (int slot = 0; slot < bag.getSlots(); slot++) {
               result.add(bag.getStackInSlot(slot).saveOptional(scene.level().registryAccess()).toString());
            }
         }
      }

      for (ICitizenData person : scene.colony().getCitizenManager().getCitizens().stream().sorted(Comparator.comparingInt(ICitizen::getId)).toList()) {
         InventoryCitizen bag = person.getInventory();

         for (int slot = 0; slot < bag.getSlots(); slot++) {
            result.add(bag.getStackInSlot(slot).saveOptional(scene.level().registryAccess()).toString());
         }
      }

      return result;
   }

   private static NativeMenuPreservationGameTest.FarmSource potatoField(GameTestHelper test, NativeMenuPreservationGameTest.Scene scene) {
      BlockPos at = scene.hall().getID();
      NativeCoordinatedSiteGameTests.prepareGround(test, (Colony)scene.colony(), at);
      BuildingFarmer farm = (BuildingFarmer)hut(test, scene.colony(), ModBlocks.blockHutFarmer, at.east(12), "agriculture/horticulture/farmer");
      BlockPos marker = at.east(12).north(6);
      BlockState state = ModBlocks.blockScarecrow.defaultBlockState();
      scene.level().setBlockAndUpdate(marker, state);
      scene.level().setBlockAndUpdate(marker.above(), (BlockState)state.setValue(BlockScarecrow.HALF, DoubleBlockHalf.UPPER));
      FarmField field = FarmField.create(marker, scene.level());

      for (Direction direction : Plane.HORIZONTAL) {
         field.setRadius(direction, 2);
      }

      field.setSeed(new ItemStack(Items.POTATO));
      scene.colony().getServerBuildingManager().addBuildingExtension(field);
      return new NativeMenuPreservationGameTest.FarmSource(farm, field);
   }

   private static ICitizenData staff(GameTestHelper test, NativeMenuPreservationGameTest.Scene scene, IBuilding building) {
      WorkerBuildingModule jobs = (WorkerBuildingModule)building.getModule(WorkerBuildingModule.class);
      NativeStrategicGovernorGameTests.staff(test, scene.colony(), building, jobs, building.getID().south());
      ICitizenData person = jobs.getFirstCitizen();
      ((AbstractEntityCitizen)person.getEntity().orElseThrow()).setNoAi(true);
      return person;
   }

   private static void upkeep(NativeMenuPreservationGameTest.Scene scene) throws Exception {
      Constructor<?> constructor = ProvidenceSweep.class.getDeclaredConstructors()[0];
      constructor.setAccessible(true);
      ProvidenceSweep service = (ProvidenceSweep)constructor.newInstance(new Object[] {null});
      Field rotaField = ProvidenceSweep.class.getDeclaredField("rota");
      rotaField.setAccessible(true);
      Object rota = rotaField.get(service);
      method(rota.getClass(), "add", MinecraftServer.class, IColony.class).invoke(rota, scene.level().getServer(), scene.colony());
      service.onServerTick(new Post(() -> true, scene.level().getServer()));
   }

   private static void denied(GameTestHelper test, NativeMenuPreservationGameTest.Scene scene, String why) throws Exception {
      upkeep(scene);
      test.assertTrue(menu(scene.cook()).getMenu().isEmpty(), "Menu initialization ignored " + why);
   }

   private static List<IToken<?>> mealRequests(NativeMenuPreservationGameTest.Scene scene, ItemStack sample) {
      return scene.cook().getOpenRequestsByRequestableType().values().stream().flatMap(Collection::stream).distinct().filter(token -> {
         IRequest<?> request = scene.colony().getRequestManager().getRequestForToken(token);
         return request != null && request.getRequest() instanceof MinimumStack stack && stack.matches(sample);
      }).toList();
   }

   private static void nativeEdit(NativeMenuPreservationGameTest.Scene scene, ServerPlayer player, IBuilding hut, ItemStack dish, boolean add) throws Exception {
      int runtime = -1;

      for (int i = 0; i < 128; i++) {
         if (hut.getModule(i) == menu(hut)) {
            runtime = i;
            break;
         }
      }

      if (runtime < 0) {
         throw new IllegalStateException("Native menu runtime module ID was not found");
      }

      RegistryFriendlyByteBuf buffer = new RegistryFriendlyByteBuf(Unpooled.buffer(), scene.level().registryAccess());

      try {
         buffer.writeUtf(scene.level().dimension().location().toString());
         buffer.writeInt(scene.colony().getID());
         buffer.writeBlockPos(hut.getID());
         Utils.serializeCodecMess(buffer, dish);
         buffer.writeInt(runtime);
         buffer.writeBoolean(add);
         Constructor<AlterRestaurantMenuItemMessage> constructor = AlterRestaurantMenuItemMessage.class
            .getDeclaredConstructor(RegistryFriendlyByteBuf.class, PlayMessageType.class);
         constructor.setAccessible(true);
         AlterRestaurantMenuItemMessage message = constructor.newInstance(buffer, AlterRestaurantMenuItemMessage.TYPE);
         message.onExecute(null, player);
      } finally {
         buffer.release();
      }
   }

   private static void shield(NativeMenuPreservationGameTest.Scene scene, boolean value) throws Exception {
      method(
            Class.forName("com.backwards.colonyautopilot.DashboardSiteSettings"),
            "setBuilding",
            IColony.class,
            BlockPos.class,
            ResourceLocation.class,
            boolean.class
         )
         .invoke(null, scene.colony(), scene.cook().getID(), BuiltInRegistries.BLOCK.getKey(ModBlocks.blockHutCook), value);
   }

   private static void zone(NativeMenuPreservationGameTest.Scene scene, boolean value) throws Exception {
      Class<?> zones = Class.forName("com.backwards.colonyautopilot.ProtectedZones");
      Object data = method(zones, "get", ServerLevel.class).invoke(null, scene.level());
      if (!value) {
         method(zones, "forget", int.class).invoke(data, scene.colony().getID());
      } else {
         Class<?> footprint = Class.forName("com.backwards.colonyautopilot.SiteSelector$Footprint");
         Constructor<?> make = footprint.getDeclaredConstructor(int.class, int.class, int.class, int.class);
         make.setAccessible(true);
         BlockPos pos = scene.cook().getID();
         method(zones, "add", int.class, footprint)
            .invoke(data, scene.colony().getID(), make.newInstance(pos.getX() - 1, pos.getZ() - 1, pos.getX() + 1, pos.getZ() + 1));
      }
   }

   private static Method method(Class<?> type, String name, Class<?>... params) throws Exception {
      Method method = type.getDeclaredMethod(name, params);
      method.setAccessible(true);
      return method;
   }

   private static void setting(GameTestHelper test, NativeMenuPreservationGameTest.Scene scene, String key, String value) {
      test.assertTrue(ColonySettings.set(scene.colony(), ColonySettings.key(key), value, "GameTest", false) == null, "Could not set " + key);
   }

   @FunctionalInterface
   private interface Check {
      void run(NativeMenuPreservationGameTest.Scene var1) throws Exception;
   }

   private record FarmSource(BuildingFarmer farm, FarmField field) {
   }

   private record Scene(ServerLevel level, IColony colony, ServerPlayer owner, IBuilding hall, IBuilding cook, IBuilding nether) {
   }
}
