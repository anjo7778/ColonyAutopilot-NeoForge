package fixture;

import com.backwards.colonyautopilot.AutopilotConfig;
import com.backwards.colonyautopilot.BuilderCap;
import com.backwards.colonyautopilot.GrowthDirector;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.ShapedRecipe;
import net.minecraft.world.item.crafting.CraftingInput;
import com.minecolonies.api.crafting.ModCraftingTypes;

import com.google.gson.GsonBuilder;
import com.ldtteam.structurize.api.RotationMirror;
import com.ldtteam.structurize.blueprints.v1.Blueprint;
import com.ldtteam.structurize.placement.StructurePlacer;
import com.ldtteam.structurize.storage.StructurePacks;
import com.minecolonies.api.blocks.AbstractBlockHut;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.crafting.ItemStorage;
import com.minecolonies.api.research.IGlobalResearchTree;
import com.minecolonies.api.util.LoadOnlyStructureHandler;
import com.minecolonies.core.colony.buildings.modules.AbstractCraftingBuildingModule;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingBuilder;
import com.minecolonies.core.colony.jobs.AbstractJobCrafter;
import com.minecolonies.core.colony.workorders.WorkOrderBuilding;
import com.minecolonies.core.tileentities.TileEntityRack;
import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.level.block.Block;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.items.IItemHandler;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/** Disposable read-only native blueprint/recipe probe; never calls placement, learning, crafting or order mutation. */
@EventBusSubscriber(modid = "colonyautopilot_gametest")
public final class SavedColonyBlueprintProbe {
    private static final Map<String, CompletableFuture<Blueprint>> pending = new LinkedHashMap<>();
    private static long firstTick = -1;
    private static boolean done;

    @SubscribeEvent
    public static void observe(ServerTickEvent.Post event) throws Exception {
        if (done || !System.getProperty("colonyautopilot.gameTestReport", "").contains("day63-blueprint-probe")) return;
        for (var colony : IColonyManager.getInstance().getAllColonies().stream().limit(4).toList()) {
            if (!(colony.getWorld() instanceof ServerLevel level)) continue;
            var hall = colony.getServerBuildingManager().getTownHall();
            if (hall == null || !level.isLoaded(hall.getID()) || !level.isPositionEntityTicking(hall.getID())) continue;
            if (firstTick < 0) firstTick = level.getGameTime();
            if (pending.isEmpty()) {
                if (StructurePacks.getStructurePack("Caledonia") == null) continue;
                for (var path : List.of("fundamentals/miner1.blueprint", "education/university1.blueprint",
                        "craftsmanship/carpentry/sawmill1.blueprint", "agriculture/horticulture/farmer1.blueprint")) {
                    pending.put(path, StructurePacks.getBlueprintFuture("Caledonia", path, true, level.registryAccess()));
                }
            }
            if (level.getGameTime() - firstTick < 200 || pending.values().stream().anyMatch(f -> !f.isDone())) {
                if (level.getGameTime() - firstTick > 3000) throw new IllegalStateException("Read-only blueprint probe did not load in 3000 native ticks");
                continue;
            }
            done = true;
            var result = new LinkedHashMap<String, Object>();
            var before = state(colony, level);
            result.put("scope", "Unchanged saved-colony runtime; detached native blueprint requirements and recipe queries only. No placement, craft, recipe learning, job/order/research edit, grant, or time edit by this observer.");
            result.put("observedTick", level.getGameTime());
            result.put("firstObserverTick", firstTick);
            result.put("pack", "Caledonia");
            result.put("before", before);
            var billReports = new ArrayList<Map<String, Object>>();
            var rackVariants = new LinkedHashMap<String, ItemStack>();
            for (var entry : pending.entrySet()) {
                var blueprint = entry.getValue().join();
                if (blueprint == null) throw new IllegalStateException("Missing native blueprint " + entry.getKey());
                // The actual future placement site has not been selected. Air above the existing Hall
                // gives the full template bill without silently reusing existing terrain or buildings.
                var anchor = hall.getID().above(100);
                var handler = new LoadOnlyStructureHandler(level, anchor, blueprint, RotationMirror.NONE);
                var placer = new StructurePlacer(handler);
                var bill = new LinkedHashMap<ItemStorage, Integer>();
                var excludedAnchors = new ArrayList<String>();
                int substitutionCells = 0;
                for (var relative : BlockPos.betweenClosed(BlockPos.ZERO, new BlockPos(blueprint.getSizeX() - 1, blueprint.getSizeY() - 1, blueprint.getSizeZ() - 1))) {
                    var block = blueprint.getBlockState(relative);
                    if (block.isAir() && !blueprint.getCachedEntitiesAsMap().containsKey(relative)) continue;
                    if (block.getBlock() instanceof AbstractBlockHut<?>) {
                        excludedAnchors.add(BuiltInRegistries.BLOCK.getKey(block.getBlock()).toString());
                        continue;
                    }
                    if (block.is(com.ldtteam.structurize.blocks.ModBlocks.blockSolidSubstitution.get())) { substitutionCells++; continue; }
                    var actual = handler.getProgressPosInWorld(relative);
                    for (var stack : placer.getResourceRequirements(level, actual, relative, block, blueprint.getTileEntityData(actual, relative)).getRequiredItems()) {
                        if (stack.isEmpty()) continue;
                        var key = new ItemStorage(stack.copyWithCount(1), 1, false, true);
                        bill.merge(key, stack.getCount(), Integer::sum);
                        if (stack.is(ModBlocks.blockRack.asItem())) rackVariants.putIfAbsent(stack.save(level.registryAccess()).toString(), stack.copyWithCount(1));
                    }
                }
                var report = new LinkedHashMap<String, Object>();
                report.put("path", entry.getKey());
                report.put("blueprintFilename", blueprint.getFileName());
                report.put("dimensions", List.of(blueprint.getSizeX(), blueprint.getSizeY(), blueprint.getSizeZ()));
                report.put("hypotheticalAirAnchor", anchor.toShortString());
                report.put("siteSpecificCaveat", "Full native template bill at empty-air anchor; actual commissioned bill may reuse site blocks. Hut anchors and terrain solid substitutions are excluded exactly as separately funded placement/terrain concerns.");
                report.put("excludedHutAnchors", excludedAnchors);
                report.put("excludedSolidSubstitutionCells", substitutionCells);
                report.put("bill", bill.entrySet().stream().map(row -> {
                    var item = stack(row.getKey().getItemStack(), level); item.put("amount", row.getValue()); return item;
                }).toList());
                billReports.add(report);
            }
            result.put("blueprints", billReports);
            var variants = new ArrayList<Map<String, Object>>();
            for (var stack : rackVariants.values()) variants.add(recipes(colony, level, stack, hall.getItemHandlerCap()));
            if (rackVariants.isEmpty()) variants.add(recipes(colony, level, new ItemStack(ModBlocks.blockRack), hall.getItemHandlerCap()));
            result.put("nativeRackVariants", variants);
            var prerequisites = new ArrayList<Map<String, Object>>();
            for (Block hut : List.of(ModBlocks.blockHutMiner, ModBlocks.blockHutUniversity, ModBlocks.blockHutSawmill)) {
                var report = new LinkedHashMap<String, Object>();
                report.put("hut", BuiltInRegistries.BLOCK.getKey(hut).toString());
                var effect = colony.getResearchManager().getResearchEffectIdFrom(hut);
                report.put("nativeResearchEffect", effect.toString());
                report.put("nativeEffectExists", IGlobalResearchTree.getInstance().hasResearchEffect(effect));
                report.put("nativeEffectStrength", colony.getResearchManager().getResearchEffects().getEffectStrength(effect));
                report.put("nativeLevelOneUnlocked", !IGlobalResearchTree.getInstance().hasResearchEffect(effect) || colony.getResearchManager().getResearchEffects().getEffectStrength(effect) >= 1);
                var activeMethod = GrowthDirector.class.getDeclaredMethod("active"); activeMethod.setAccessible(true);
                var active = activeMethod.invoke(null);
                var holdMethod = GrowthDirector.class.getDeclaredMethod("prerequisitePlacementHold", IColony.class, ServerLevel.class, Block.class); holdMethod.setAccessible(true);
                report.put("prerequisitePlacementHold", active == null ? "director unavailable" : holdMethod.invoke(active, colony, level, hut));
                report.put("hutItemRecipe", recipes(colony, level, new ItemStack(hut), hall.getItemHandlerCap()));
                prerequisites.add(report);
            }
            result.put("candidatePrerequisites", prerequisites);
            result.put("cachedBuilderCapHold", BuilderCap.holdText(colony));
            result.put("configuredJobsPerBuilder", AutopilotConfig.ECONOMY_JOBS_PER_BUILDER.get());
            result.put("nativeBuilders", colony.getServerBuildingManager().getBuildings().values().stream().filter(BuildingBuilder.class::isInstance).map(b -> b.getID().toShortString() + " level=" + b.getBuildingLevel() + " workers=" + b.getAllAssignedCitizen().size()).toList());
            result.put("planningStatus", GrowthDirector.planningStatus(colony));
            if (level.getBlockEntity(hall.getID()) instanceof TileEntityRack rack) {
                result.put("hallPersistentStationKeys", rack.getPersistentData().getAllKeys().stream().filter(k -> k.contains("table") || k.contains("cutter") || k.contains("furnace")).collect(java.util.stream.Collectors.toMap(k -> k, k -> rack.getPersistentData().get(k).toString())));
            }
            var after = state(colony, level);
            result.put("after", after);
            result.put("observerLeftInventoriesBuildingsJobsOrdersResearchUnchanged", before.equals(after));
            if (!before.equals(after)) throw new IllegalStateException("Read-only observer changed captured native state");
            Files.writeString(Path.of("native-blueprint-probe.json"), new GsonBuilder().setPrettyPrinting().serializeNulls().create().toJson(result) + "\n");
            LogUtils.getLogger().info("NATIVE_BLUEPRINT_PROBE complete tick={} blueprints={} rackVariants={} stateUnchanged=true result=native-blueprint-probe.json", level.getGameTime(), billReports.size(), variants.size());
            Files.writeString(Path.of("request-diagnostic-checkpoint"), "Read-only native blueprint/recipe probe complete; preserve the original day63 checkpoint.\n");
        }
    }

    private static Map<String, Object> recipes(IColony colony, ServerLevel level, ItemStack wanted, IItemHandler hall) {
        var report = stack(wanted, level);
        var recipes = new ArrayList<Map<String, Object>>();
        for (var holder : level.getRecipeManager().getAllRecipesFor(RecipeType.CRAFTING)) {
            var recipe = holder.value();
            var output = recipe.getResultItem(level.registryAccess());
            if (output.isEmpty() || !output.is(wanted.getItem())) continue;
            var row = new LinkedHashMap<String, Object>();
            int width = recipe instanceof ShapedRecipe shaped ? shaped.getWidth() : 3;
            int height = recipe instanceof ShapedRecipe shaped ? shaped.getHeight() : 3;
            row.put("id", holder.id().toString()); row.put("grid", List.of(width, height)); row.put("output", stack(output, level));
            row.put("componentsMatchBlueprintDemand", ItemStack.isSameItemSameComponents(output, wanted));
            row.put("slots", recipe.getIngredients().stream().map(ingredient -> java.util.Arrays.stream(ingredient.getItems()).map(item -> BuiltInRegistries.ITEM.getKey(item.getItem()).toString()).toList()).toList());
            var variant = new ArrayList<ItemStack>();
            for (var ingredient : recipe.getIngredients()) {
                variant.add(java.util.Arrays.stream(ingredient.getItems()).max(java.util.Comparator.comparingInt(item -> count(hall, item))).map(item -> item.copyWithCount(1)).orElse(ItemStack.EMPTY));
            }
            while (variant.size() < width * height) variant.add(ItemStack.EMPTY);
            var needed = new LinkedHashMap<ItemStorage, Integer>();
            for (var item : variant) if (!item.isEmpty()) needed.merge(new ItemStorage(item.copyWithCount(1), 1, false, true), item.getCount(), Integer::sum);
            row.put("directStockCheck", needed.entrySet().stream().map(entry -> {
                var item = stack(entry.getKey().getItemStack(), level); item.put("needed", entry.getValue()); item.put("hallStored", count(hall, entry.getKey().getItemStack())); return item;
            }).toList());
            var input = CraftingInput.of(width, height, variant);
            boolean matches = recipe.matches(input, level);
            var assembled = matches ? recipe.assemble(input, level.registryAccess()) : ItemStack.EMPTY;
            row.put("detachedRegisteredAssemblyMatches", matches && ItemStack.isSameItemSameComponents(assembled, wanted));
            row.put("detachedRemainders", matches ? recipe.getRemainingItems(input).stream().filter(item -> !item.isEmpty()).map(item -> stack(item, level)).toList() : List.of());
            var type = width <= 2 && height <= 2 ? ModCraftingTypes.SMALL_CRAFTING.get() : ModCraftingTypes.LARGE_CRAFTING.get();
            row.put("nativeWorkshops", colony.getServerBuildingManager().getBuildings().values().stream().flatMap(building -> building.getModules(AbstractCraftingBuildingModule.class).stream().map(module -> {
                var state = new LinkedHashMap<String, Object>(); state.put("building", building.getBuildingDisplayName()); state.put("level", building.getBuildingLevel()); state.put("module", module.getClass().getName());
                state.put("nativeCrafterJob", module.getCraftingJob() instanceof AbstractJobCrafter); state.put("canLearnCraftingType", module.canLearn(type)); return state;
            })).toList());
            recipes.add(row);
        }
        report.put("registeredTableRecipes", recipes);
        return report;
    }

    private static int count(IItemHandler inventory, ItemStack wanted) {
        int total = 0;
        if (inventory != null) for (int slot = 0; slot < inventory.getSlots(); slot++) if (ItemStack.isSameItemSameComponents(inventory.getStackInSlot(slot), wanted)) total += inventory.getStackInSlot(slot).getCount();
        return total;
    }

    private static Map<String, Object> stack(ItemStack item, ServerLevel level) {
        var row = new LinkedHashMap<String, Object>();
        row.put("item", BuiltInRegistries.ITEM.getKey(item.getItem()).toString()); row.put("count", item.getCount()); row.put("savedComponents", item.save(level.registryAccess()).toString());
        return row;
    }

    private static List<String> inventory(IItemHandler inventory, ServerLevel level) {
        var result = new ArrayList<String>();
        if (inventory != null) for (int slot = 0; slot < inventory.getSlots(); slot++) if (!inventory.getStackInSlot(slot).isEmpty()) result.add(slot + ":" + inventory.getStackInSlot(slot).save(level.registryAccess()));
        return result;
    }

    private static Map<String, Object> state(IColony colony, ServerLevel level) {
        var state = new LinkedHashMap<String, Object>();
        state.put("buildings", colony.getServerBuildingManager().getBuildings().values().stream().map(b -> b.getID().toShortString() + ":" + b.getBuildingType().getRegistryName() + ":" + b.getBuildingLevel() + ":" + b.getAllAssignedCitizen().stream().map(c -> c.getId()).sorted().toList() + ":" + inventory(b.getItemHandlerCap(), level)).sorted().toList());
        state.put("citizens", colony.getCitizenManager().getCitizens().stream().map(c -> c.getId() + ":" + (c.getJob() == null ? "none" : c.getJob().getClass().getName()) + ":" + inventory(c.getInventory(), level)).sorted().toList());
        state.put("orders", colony.getWorkManager().getWorkOrdersOfType(WorkOrderBuilding.class).stream().map(o -> o.getID() + ":" + o.getLocation().toShortString() + ":" + o.getTargetLevel() + ":" + o.getClaimedBy()).sorted().toList());
        state.put("researchInProgress", colony.getResearchManager().getResearchTree().getResearchInProgress().stream().map(r -> r.getId() + ":" + r.getProgress()).sorted().toList());
        return state;
    }
}
