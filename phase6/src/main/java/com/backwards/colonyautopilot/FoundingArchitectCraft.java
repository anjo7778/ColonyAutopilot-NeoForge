// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import com.ldtteam.domumornamentum.block.IMateriallyTexturedBlock;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.permissions.Action;
import com.minecolonies.api.colony.workorders.WorkOrderType;
import com.minecolonies.api.crafting.GenericRecipe;
import com.minecolonies.api.entity.citizen.AbstractEntityCitizen;
import com.minecolonies.core.colony.buildings.modules.AbstractCraftingBuildingModule;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingBuilder;
import com.minecolonies.core.colony.workorders.WorkOrderBuilding;
import com.minecolonies.core.tileentities.TileEntityRack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

/** A founder's paid survival cutter use for a bounded, already approved native construction bill. */
final class FoundingArchitectCraft
{
    private static final String CUTTER = "colonyautopilot:founding_architect_cutter";
    private static final ResourceLocation CUTTER_ID = ResourceLocation.parse("domum_ornamentum:architectscutter");
    private static final RegistryRecipes RECIPES = new RegistryRecipes();

    private FoundingArchitectCraft() {}

    /**
     * Prepare only the physical facility and its ingredients for a current native
     * forecast. The planner owns live project identity and supplies its revalidation;
     * this method never cuts decoration before the native Builder bill exists.
     */
    static String prepareProject(final IColony colony, final ServerLevel level, final IBuilding hall, final TileEntityRack rack,
      final AbstractEntityCitizen actor, final ConstructionPreflight.Project project,
      final java.util.function.Predicate<ConstructionPreflight.Project> current)
    {
        if (project == null || current == null || !current.test(project) || !enabled(colony)
              || !preparationProject(colony, project.hut(), project.level(), project.position(), project.needed())
              || !ColonyPlanning.unlocked(colony, project.hut(), project.level())
              || DashboardSiteSettings.protectedBuilding(colony, project.position())
              || !permitted(colony, level, project.position()) || !access(colony, level, hall, rack)
              || !worker(colony, level, hall, actor)) { return null; }
        for (final var wanted : project.needed().stream().limit(128).toList())
        {
            if (wanted.isEmpty()) { continue; }
            final var recipe = recipe(level, wanted);
            if (recipe == null || nativeSupplier(colony, level, recipe) || count(rack, wanted) >= wanted.getCount()) { continue; }
            if (!current.test(project)) { return null; }
            final Block cutter = cutter();
            if (cutter == Blocks.AIR) { return null; }
            final var at = station(level, rack, cutter);
            if (at == null) { return prepareStation(colony, level, hall, rack, actor, cutter); }
            if (!permitted(colony, level, at)) { return "founding Architect's Cutter is protected"; }
            final var trial = new HutRecipeProcurement.Trial(rack.getInventory(), null);
            for (final var choices : recipe.slots())
            {
                if (!trial.take(choices.getFirst())) { return prepareInput(colony, level, hall, rack, actor, choices.getFirst()); }
            }
        }
        return null;
    }

    /** Return null for debt outside this bootstrap, or when the ordinary delivery/specialist route owns it. */
    static String review(final IColony colony, final ServerLevel level, final IBuilding hall, final TileEntityRack rack,
      final AbstractEntityCitizen actor, final BuildingBuilder builder, final ItemStack wanted, final int requested)
    {
        if (requested < 1 || !enabled(colony) || !debt(colony, level, builder, wanted)
              || !access(colony, level, hall, rack) || !worker(colony, level, hall, actor)) { return null; }
        final var recipe = recipe(level, wanted);
        if (recipe == null || nativeSupplier(colony, level, recipe)) { return null; }
        int remaining = builder.getNeededResources().values().stream()
          .filter(line -> ItemStack.isSameItemSameComponents(line.getItemStack(), wanted))
          .mapToInt(line -> Math.max(0, line.getAmount() - Math.max(line.getAvailable(),
            EmergencySupplies.count(builder, stack -> ItemStack.isSameItemSameComponents(stack, wanted)))
            - line.getAmountInDelivery())).sum();
        if (remaining < 1 || count(rack, wanted) >= remaining) { return null; }

        final Block cutter = cutter();
        if (cutter == Blocks.AIR) { return null; }
        final BlockPos at = station(level, rack, cutter);
        if (at == null) { return prepareStation(colony, level, hall, rack, actor, cutter); }
        if (!permitted(colony, level, at)) { return "founding Architect's Cutter is protected"; }

        final var original = new HutRecipeProcurement.Trial(rack.getInventory(), null);
        final var inputs = recipe.slots().stream().map(List::getFirst).map(ItemStack::copy).toList();
        final var trial = new HutRecipeProcurement.Trial(original);
        for (final var input : inputs)
        {
            if (!trial.take(input)) { return prepareInput(colony, level, hall, rack, actor, input); }
        }
        final var result = recipe.nativeCutterResult(level, inputs);
        if (result == null) { return "founding cutter recipe changed; retaining its materials"; }
        if (!trial.insert(result.output())) { return "Town Hall needs room for the exact cutter output"; }
        if (!nearBoth(colony, level, actor, hall.getID(), at)) { return "walking to the paid founding Architect's Cutter"; }
        // Native path completion may take many reviews. Revalidate authority, recipe and
        // the complete rack immediately before the one server-thread transaction.
        if (!debt(colony, level, builder, wanted) || !access(colony, level, hall, rack)
              || !permitted(colony, level, at) || !level.getBlockState(at).is(cutter)
              || recipe.nativeCutterResult(level, inputs) == null) { return null; }
        final var after = Arrays.stream(trial.slots).map(ItemStack::copy).toArray(ItemStack[]::new);
        if (!original.commit(rack.getInventory(), new HutRecipeProcurement.Step(result.output(), after)))
        {
            return "founding cutter materials changed before payment";
        }
        rack.setChanged();
        actor.swing(InteractionHand.MAIN_HAND);
        HutRecipeProcurement.stockChanged(colony);
        return "founding adult cut " + result.output().getCount() + " exact " + wanted.getHoverName().getString();
    }

    /** Read-only preflight: registry existence alone is insufficient to release a project. */
    static boolean payableAtHall(final IColony colony, final ServerLevel level, final ItemStack wanted)
    {
        if (!enabled(colony)) { return false; }
        final var hall = colony.getServerBuildingManager().getTownHall();
        if (hall == null || !(level.getBlockEntity(hall.getID()) instanceof TileEntityRack rack)
              || !access(colony, level, hall, rack)) { return false; }
        final var recipe = recipe(level, wanted);
        if (recipe == null || nativeSupplier(colony, level, recipe)) { return false; }
        final var trial = new HutRecipeProcurement.Trial(rack.getInventory(), null);
        final var at = station(level, rack, cutter());
        if (at == null || !permitted(colony, level, at)) { return false; }
        for (final var choices : recipe.slots()) { if (!trial.take(choices.getFirst())) { return false; } }
        final var output = recipe.nativeCutterResult(level, recipe.slots().stream().map(List::getFirst).toList());
        return output != null && trial.insert(output.output());
    }

    private static boolean enabled(final IColony colony)
    {
        return AutopilotConfig.hutProcurement(colony) && AutopilotConfig.live(colony, AutopilotConfig.GROWTH_ENABLED)
          && GovernorSettings.mode(colony) == GovernorSettings.Mode.AUTO
          && GovernorSettings.permits(colony, StrategicPolicy.Category.SPENDING);
    }

    private static boolean debt(final IColony colony, final ServerLevel level, final BuildingBuilder builder, final ItemStack wanted)
    {
        return !wanted.isEmpty() && wanted.getItem() instanceof BlockItem item && item.getBlock() instanceof IMateriallyTexturedBlock
          && eligibleBuilderOrder(colony, level, builder) && builder.getNeededResources().values().stream()
            .anyMatch(line -> line.getAmount() > 0 && ItemStack.isSameItemSameComponents(line.getItemStack(), wanted));
    }

    /** One shared bound for dispatcher admission and the physical cutter transaction. */
    static boolean eligibleBuilderOrder(final IColony colony, final ServerLevel level, final BuildingBuilder builder)
    {
        if (!enabled(colony) || builder == null || !builder.hasWorkOrder()
              || !(builder.getWorkOrder() instanceof WorkOrderBuilding order)
              || colony.getWorkManager().getWorkOrder(order.getID()) != order
              || !builder.getID().equals(order.getClaimedBy())
              || colony.getServerBuildingManager().getBuilding(builder.getID()) != builder
              || DashboardSiteSettings.protectedBuilding(colony, builder.getID())
              || DashboardSiteSettings.protectedBuilding(colony, order.getLocation())
              || !level.isLoaded(builder.getID()) || !level.isLoaded(order.getLocation())
              || !permitted(colony, level, builder.getID()) || !permitted(colony, level, order.getLocation())
              || order.getWorkOrderType() != WorkOrderType.BUILD && order.getWorkOrderType() != WorkOrderType.UPGRADE)
        {
            return false;
        }
        final var target = colony.getServerBuildingManager().getBuilding(order.getLocation());
        if (target == null || target.isDeconstructed()) { return false; }
        final var block = target.getBuildingType().getBuildingBlock();
        final int tier = order.getTargetLevel();
        final var nativeBill = builder.getNeededResources().values().stream().filter(line -> line.getAmount() > 0)
          .limit(128).map(line -> line.getItemStack().copyWithCount(line.getAmount())).toList();
        return basicProject(colony, block, tier, target.getID(), nativeBill) && ColonyPlanning.unlocked(colony, block, tier)
          && (tier == 1 || GovernorSettings.permits(colony, StrategicPolicy.Category.UPGRADES));
    }

    static boolean basicProject(final IColony colony, final Block block, final int tier, final BlockPos at)
    {
        return basicProject(colony, block, tier, at, List.of());
    }

    /** Shared active-bill scope; a paid Residence may finish only its exact live native order. */
    static boolean basicProject(final IColony colony, final Block block, final int tier, final BlockPos at,
      final List<ItemStack> nativeBill)
    {
        return boundedProject(colony, block, tier, at, nativeBill, false);
    }

    /** Current forecast preparation may also recover its registered, still unordered Residence site. */
    static boolean preparationProject(final IColony colony, final Block block, final int tier, final BlockPos at,
      final List<ItemStack> nativeBill)
    {
        return boundedProject(colony, block, tier, at, nativeBill, true);
    }

    private static boolean boundedProject(final IColony colony, final Block block, final int tier, final BlockPos at,
      final List<ItemStack> nativeBill, final boolean preparation)
    {
        if (tier < 1 || tier > 1 && !GovernorSettings.permits(colony, StrategicPolicy.Category.UPGRADES)) { return false; }
        if (block == ModBlocks.blockHutBuilder && tier <= 2 || block == ModBlocks.blockHutLumberjack && tier <= 3) { return true; }
        if (block != ModBlocks.blockHutHome || tier != 1 || !GovernorSettings.permits(colony, StrategicPolicy.Category.HOUSING)
              || !(colony.getWorld() instanceof ServerLevel level) || nativeBill == null || nativeBill.size() > 128) { return false; }
        final var buildings = colony.getServerBuildingManager().getBuildings();
        if (buildings.values().stream().noneMatch(building -> !building.getID().equals(at)
              && building.getBuildingType().getBuildingBlock() == ModBlocks.blockHutHome && !building.isDeconstructed())) { return true; }
        final var alternatives = materialWorkshopGroup(colony, level, nativeBill);
        final var current = buildings.get(at);
        if (current != null)
        {
            if (current.getBuildingType().getBuildingBlock() != ModBlocks.blockHutHome || current.getBuildingLevel() != 0) { return false; }
            return preparation ? AdaptiveDevelopment.requiresLaborHousingPreparation(colony, level, at, alternatives)
              : AdaptiveDevelopment.requiresLaborHousing(colony, level, at, alternatives);
        }
        return AdaptiveDevelopment.requiresLaborHousing(colony, level, null, alternatives);
    }

    /** One verified material debt represents alternative workshops, never multiple hypothetical jobs. */
    private static List<Block> materialWorkshopGroup(final IColony colony, final ServerLevel level, final List<ItemStack> nativeBill)
    {
        for (final var wanted : nativeBill)
        {
            if (wanted.isEmpty()) { continue; }
            final var template = recipe(level, wanted);
            if (template == null || nativeSupplier(colony, level, template)) { continue; }
            final var inputs = template.slots().stream().map(List::getFirst).toList();
            final var carpenter = com.minecolonies.core.colony.buildings.workerbuildings.BuildingSawmill.DOCraftingModule.getStaticIngredientValidator();
            final var mason = com.minecolonies.core.colony.buildings.workerbuildings.BuildingStonemason.DOCraftingModule.getStaticIngredientValidator();
            final var alternatives = new java.util.ArrayList<Block>(2);
            if (inputs.stream().anyMatch(input -> carpenter.test(input).orElse(false))) { alternatives.add(ModBlocks.blockHutSawmill); }
            if (inputs.stream().anyMatch(input -> mason.test(input).orElse(false))) { alternatives.add(ModBlocks.blockHutStonemason); }
            if (!alternatives.isEmpty()) { return List.copyOf(alternatives); }
        }
        return List.of();
    }

    private static boolean worker(final IColony colony, final ServerLevel level, final IBuilding hall, final AbstractEntityCitizen actor)
    {
        if (actor == null || actor.level() != level || !actor.isAlive() || actor.getCitizenData() == null) { return false; }
        final var citizen = actor.getCitizenData();
        return citizen.getColony() == colony && !citizen.isChild() && !citizen.isPaused() && !citizen.isAsleep()
          && citizen.getSaturation() >= 6 && !actor.isSleeping() && !actor.isPassenger() && actor.getTarget() == null
          && actor.getHealth() >= actor.getMaxHealth() * 0.8F && !FoundingFood.nativeResting(actor)
          && !CareerDirector.training(citizen) && !WorkforceDirector.protectedEmployment(colony, citizen)
          && !EmergencyDirector.active(colony, EmergencyDirector.Kind.DEFENSE)
          && !EmergencyDirector.active(colony, EmergencyDirector.Kind.MEDICAL)
          && !HutRecipeProcurement.onDelivery(actor) && !FoundingTimber.carrying(actor)
          && !FoundingFood.hasHarvestErrand(actor, level.getGameTime()) && !FoundingFood.hasHerdErrand(actor, level.getGameTime())
          && !FoundingFood.hasSupplyErrand(actor, level.getGameTime()) && !FoundingFood.ownsMealMovement(actor)
          && HutRecipeProcurement.mayFinishFoundingPickup(colony, level, hall, actor);
    }

    private static boolean access(final IColony colony, final ServerLevel level, final IBuilding hall, final TileEntityRack rack)
    {
        return hall != null && hall == colony.getServerBuildingManager().getTownHall() && rack != null
          && level.getBlockEntity(hall.getID()) == rack && rack.getBlockPos().equals(hall.getID())
          && !DashboardSiteSettings.protectedBuilding(colony, hall.getID()) && permitted(colony, level, hall.getID())
          && colony.getPermissions().hasPermission(colony.getPermissions().getRankOwner(), Action.OPEN_CONTAINER)
          && colony.getPermissions().hasPermission(colony.getPermissions().getRankOwner(), Action.RIGHTCLICK_BLOCK);
    }

    private static boolean permitted(final IColony colony, final ServerLevel level, final BlockPos at)
    {
        return level.isLoaded(at) && DistrictPlanning.claimedAnchor(colony, level, at)
          && level.mayInteract(HutPlacement.owner(colony, level), at)
          && ProtectedZones.footprintsFor(colony).stream().noneMatch(zone -> zone.intersects(at.getX(), at.getZ(), at.getX(), at.getZ()));
    }

    private static RegistryRecipes.Template recipe(final ServerLevel level, final ItemStack wanted)
    {
        return RegistryRecipes.nativeCutterTemplates(level, wanted).stream()
          .filter(template -> template.nativeCutterResult(level, template.slots().stream().map(List::getFirst).toList()) != null)
          .findFirst().orElse(null);
    }

    private static boolean nativeSupplier(final IColony colony, final ServerLevel level, final RegistryRecipes.Template template)
    {
        final var inputs = template.slots().stream().map(List::getFirst).toList();
        final var storage = template.storage(level, inputs);
        if (storage == null) { return false; }
        final var manager = com.minecolonies.api.colony.IColonyManager.getInstance().getRecipeManager();
        for (final var building : colony.getServerBuildingManager().getBuildings().values().stream().limit(128).toList())
        {
            if (building.getBuildingLevel() <= 0 || building.isDeconstructed()) { continue; }
            for (final var module : building.getModules(AbstractCraftingBuildingModule.class))
            {
                for (final var token : module.getRecipes())
                {
                    final var installed = manager.getRecipe(token);
                    if (installed == null || !ItemStack.isSameItemSameComponents(installed.getPrimaryOutput(), template.output())
                          || !module.isRecipeCompatible(GenericRecipe.builder(installed).build())) { continue; }
                    // A player-disabled exact recipe keeps its manual authority;
                    // founders must not silently replace that production decision.
                    if (module.isDisabled(token)) { return true; }
                    final boolean registered = installed.getRecipeSource() == null ? RegistryRecipes.sameLesson(storage, installed)
                      : com.minecolonies.core.colony.crafting.CustomRecipeManager.getInstance().getRecipeByOutput(template.output().getItem())
                        .stream().anyMatch(nativeRecipe -> nativeRecipe.getCrafter().equals(module.getCustomRecipeKey())
                          && nativeRecipe.getRecipeId().equals(installed.getRecipeSource()) && nativeRecipe.isValidForBuilding(building));
                    if (registered && module.canLearn(template.craftingType())
                          && SpecialistReadiness.workshop(level, building, module) == null) { return true; }
                }
            }
        }
        return false;
    }

    /** Exact one-batch native material costs for the normal physical supplier pickup lane. */
    static List<ItemStack> requiredInputs(final ServerLevel level, final ItemStack wanted)
    {
        final var recipe = recipe(level, wanted);
        return recipe == null ? List.of() : recipe.slots().stream().map(List::getFirst).map(ItemStack::copy).toList();
    }

    private static Block cutter() { return BuiltInRegistries.BLOCK.get(CUTTER_ID); }

    private static BlockPos station(final ServerLevel level, final TileEntityRack rack, final Block cutter)
    {
        if (!rack.getPersistentData().contains(CUTTER) || cutter == Blocks.AIR) { return null; }
        final var at = BlockPos.of(rack.getPersistentData().getLong(CUTTER));
        return at.distSqr(rack.getBlockPos()) <= 4 && level.isLoaded(at) && level.getBlockState(at).is(cutter) ? at : null;
    }

    private static String prepareStation(final IColony colony, final ServerLevel level, final IBuilding hall, final TileEntityRack rack,
      final AbstractEntityCitizen actor, final Block cutter)
    {
        final var item = new ItemStack(cutter);
        for (int slot = 0; slot < rack.getInventory().getSlots(); slot++)
        {
            if (ItemStack.isSameItemSameComponents(rack.getInventory().getStackInSlot(slot), item))
            {
                return FoundingSmelting.install(colony, level, hall, rack, actor, slot, cutter, CUTTER);
            }
        }
        // No hard-coded conversion: the table planner pays the installed shaped recipe,
        // including changed pack costs. Unsupported prerequisites remain an explicit hold.
        final var stationRecipes = RECIPES.forOutput(level, item).stream()
          .filter(template -> template.recipe() instanceof net.minecraft.world.item.crafting.CraftingRecipe).limit(16).toList();
        if (stationRecipes.isEmpty()) { return "no registered survival recipe for the Architect's Cutter"; }
        final var made = HutRecipeProcurement.foundingMealCraft(colony, level, hall, actor, item, false);
        if (made != null) { return made; }
        for (final var template : stationRecipes)
        {
            for (final var inputs : RegistryRecipes.variants(template, stack -> true, stack -> count(rack, stack)))
            {
                final var trial = new HutRecipeProcurement.Trial(rack.getInventory(), null);
                for (int index = 0; index < inputs.size(); index++)
                {
                    final var input = inputs.get(index);
                    if (!input.isEmpty() && !trial.take(input))
                    {
                        // The station's ordinary log tag accepts any species. This
                        // does not loosen the exact skin inputs of a decorative bill.
                        final var choices = template.slots().get(index);
                        if (choices.size() > 1 && choices.stream().allMatch(stack -> stack.is(ItemTags.LOGS)))
                        {
                            return FoundingTimber.gather(colony, level, hall, rack, actor, FoundingTimber.Raw.TIMBER);
                        }
                        return prepareInput(colony, level, hall, rack, actor, input);
                    }
                }
            }
        }
        return "waiting for a payable native Architect's Cutter recipe";
    }

    private static String prepareInput(final IColony colony, final ServerLevel level, final IBuilding hall, final TileEntityRack rack,
      final AbstractEntityCitizen actor, final ItemStack input)
    {
        final var crafted = HutRecipeProcurement.foundingMealCraft(colony, level, hall, actor, input, false);
        if (crafted != null) { return crafted; }
        if (input.is(ItemTags.LOGS))
        {
            final boolean stripping = BuiltInRegistries.BLOCK.getTag(net.minecraft.tags.BlockTags.LOGS).stream()
              .flatMap(holders -> holders.stream()).map(holder -> net.minecraft.world.item.AxeItem.getAxeStrippingState(holder.value().defaultBlockState()))
              .anyMatch(state -> state != null && state.getBlock().asItem() == input.getItem());
            if (stripping && FoundingTimber.tool(actor, ItemTags.AXES).isEmpty())
            {
                final var tool = HutRecipeProcurement.foundingMealCraft(colony, level, hall, actor, new ItemStack(Items.WOODEN_AXE));
                return tool != null ? tool : FoundingTimber.gather(colony, level, hall, rack, actor, FoundingTimber.Raw.TIMBER);
            }
            return FoundingTimber.gather(colony, level, hall, rack, actor, FoundingTimber.Raw.TIMBER, input);
        }
        if (input.is(ItemTags.PLANKS))
        {
            for (final var template : RECIPES.forOutput(level, input).stream().limit(16).toList())
            {
                for (final var inputs : RegistryRecipes.variants(template, stack -> stack.is(ItemTags.LOGS), stack -> count(rack, stack)))
                {
                    if (template.tableResult(level, inputs) != null)
                    {
                        final var log = inputs.stream().filter(stack -> !stack.isEmpty()).findFirst();
                        if (log.isPresent()) { return FoundingTimber.gather(colony, level, hall, rack, actor, FoundingTimber.Raw.TIMBER, log.get()); }
                    }
                }
            }
        }
        if (input.is(Items.IRON_INGOT)) { return FoundingSmelting.fire(colony, level, hall, rack, actor, Items.IRON_INGOT); }
        if (input.is(Items.COBBLESTONE) || input.is(Items.STONE) || input.is(Items.STONE_SLAB) || input.is(Items.DIORITE))
        {
            if (FoundingTimber.pickaxe(actor).isEmpty())
            {
                final var tool = HutRecipeProcurement.foundingMealCraft(colony, level, hall, actor, new ItemStack(Items.WOODEN_PICKAXE));
                return tool != null ? tool : FoundingTimber.gather(colony, level, hall, rack, actor, FoundingTimber.Raw.TIMBER);
            }
            if (input.is(Items.STONE) || input.is(Items.STONE_SLAB)) { return FoundingSmelting.fire(colony, level, hall, rack, actor, Items.STONE); }
            return FoundingTimber.gather(colony, level, hall, rack, actor,
              input.is(Items.DIORITE) ? FoundingTimber.Raw.DIORITE : FoundingTimber.Raw.STONE);
        }
        if (input.is(Items.GLASS)) { return FoundingSmelting.fire(colony, level, hall, rack, actor, Items.GLASS); }
        if (input.is(Items.DIRT)) { return FoundingTimber.gather(colony, level, hall, rack, actor, FoundingTimber.Raw.SOIL); }
        return "founding cutter needs the exact registered ingredient " + input.getHoverName().getString();
    }

    private static int count(final TileEntityRack rack, final ItemStack sample)
    {
        int count = 0;
        for (int slot = 0; slot < rack.getInventory().getSlots(); slot++)
        {
            final var held = rack.getInventory().getStackInSlot(slot);
            if (ItemStack.isSameItemSameComponents(held, sample)) { count += held.getCount(); }
        }
        return count;
    }

    private static boolean nearBoth(final IColony colony, final ServerLevel level, final AbstractEntityCitizen actor,
      final BlockPos rack, final BlockPos cutter)
    {
        if (HutRecipeProcurement.inReach(level, actor, rack) && HutRecipeProcurement.inReach(level, actor, cutter)) { return true; }
        final var fallback = BlockPos.betweenClosedStream(cutter.offset(-3, -2, -3), cutter.offset(3, 1, 3))
          .filter(at -> permitted(colony, level, at) && WorkstationWalk.standable(level, at)
            && visible(level, actor, at, rack) && visible(level, actor, at, cutter))
          .map(BlockPos::immutable).min(Comparator.comparingDouble(at -> at.distSqr(actor.blockPosition()))).orElse(null);
        if (fallback == null) { return false; }
        final var stand = WorkstationWalk.reachableTableStand(level, actor, cutter, rack, fallback, at -> permitted(colony, level, at));
        if (stand != null) { FoundingFood.walkToStand(level, actor, stand); }
        return false;
    }

    private static boolean visible(final ServerLevel level, final AbstractEntityCitizen actor, final BlockPos stand, final BlockPos target)
    {
        final var eyes = Vec3.atBottomCenterOf(stand).add(0, actor.getEyeHeight(), 0);
        final var center = Vec3.atCenterOf(target);
        return eyes.distanceToSqr(center) <= 12.5 && level.clip(new ClipContext(eyes, center,
          ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, actor)).getBlockPos().equals(target);
    }
}
