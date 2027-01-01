package fixture;

import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.core.tileentities.TileEntityRack;
import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.SingleRecipeInput;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.items.IItemHandler;

/** Read-only diagnostic: never issues a job, moves an actor, or changes inventory. */
@EventBusSubscriber(modid = "colonyautopilot_gametest")
public final class WoodProfileReplayObservation {
    private static final Item[] ITEMS = { Items.SPRUCE_LOG, Items.SPRUCE_PLANKS, Items.BIRCH_LOG,
        Items.BIRCH_PLANKS, Items.OAK_LOG, Items.OAK_PLANKS, Items.STONE, Items.COBBLESTONE,
        Items.RAW_IRON, Items.IRON_INGOT, Items.STONECUTTER };
    private static final java.util.Map<Integer, String> previous = new java.util.HashMap<>();

    @SubscribeEvent
    public static void observe(ServerTickEvent.Post event) {
        if (!java.util.Set.of("colonyautopilot_early_readiness", "colonyautopilot_settlement_resume", NaturalWorldBootstrap.NAMESPACE).contains(System.getProperty("neoforge.enabledGameTestNamespaces", ""))) return;
        for (var colony : IColonyManager.getInstance().getAllColonies().stream().limit(4).toList()) {
            if (!(colony.getWorld() instanceof ServerLevel level)) continue;
            var hall = colony.getServerBuildingManager().getTownHall();
            if (hall == null || !level.isLoaded(hall.getID()) || !(level.getBlockEntity(hall.getID()) instanceof TileEntityRack rack)) continue;
            var views = new java.util.ArrayList<String>();
            for (var building : colony.getServerBuildingManager().getBuildings().values()) {
                if (level.isLoaded(building.getID()) && level.getBlockEntity(building.getID()) instanceof TileEntityRack stock) {
                    views.add(building.getBuildingType().getBuildingBlock() + "=" + counts(stock.getInventory()));
                }
            }
            for (var citizen : colony.getCitizenManager().getCitizens()) views.add("citizen#" + citizen.getId() + "=" + counts(citizen.getInventory()));
            var memory = rack.getPersistentData();
            BlockPos station = memory.contains("colonyautopilot:founding_stonecutter") ? BlockPos.of(memory.getLong("colonyautopilot:founding_stonecutter")) : null;
            String state = "station=" + station + " block=" + (station == null ? "none" : level.isLoaded(station) ? level.getBlockState(station) : "unloaded") + " stock=" + views;
            String before = previous.put(colony.getID(), state);
            if (before == null) {
                var recipes = level.getRecipeManager().getAllRecipesFor(RecipeType.STONECUTTING);
                long count = recipes.stream().filter(r -> r.id().toString().startsWith("kubejs:universal_wood_v14/")).count();
                LogUtils.getLogger().info("WOOD_PROFILE_REGISTRY tick={} recipes={} spruceLogToBirch={} sprucePlanksToBirch={}",
                    level.getGameTime(), count, recipe(level, Items.SPRUCE_LOG, Items.BIRCH_LOG), recipe(level, Items.SPRUCE_PLANKS, Items.BIRCH_PLANKS));
            }
            if (!state.equals(before)) {
                var actors = colony.getCitizenManager().getCitizens().stream().map(c -> "#" + c.getId() + " at=" + c.getEntity().map(e -> e.blockPosition().toShortString()).orElse("unloaded") + " job=" + (c.getJob() == null ? "none" : c.getJob().getClass().getSimpleName())).toList();
                LogUtils.getLogger().info("WOOD_PROFILE_STOCK tick={} {} actors={}", level.getGameTime(), state, actors);
            }
        }
    }

    private static String recipe(ServerLevel level, Item from, Item wanted) {
        var input = new SingleRecipeInput(new ItemStack(from));
        return level.getRecipeManager().getAllRecipesFor(RecipeType.STONECUTTING).stream()
            .filter(r -> r.value().matches(input, level) && r.value().assemble(input, level.registryAccess()).is(wanted))
            .map(r -> r.id() + " output=" + r.value().assemble(input, level.registryAccess())).toList().toString();
    }

    private static String counts(IItemHandler inventory) {
        var values = new java.util.ArrayList<String>();
        for (var wanted : ITEMS) {
            int count = 0;
            for (int i = 0; i < inventory.getSlots(); i++) if (inventory.getStackInSlot(i).is(wanted)) count += inventory.getStackInSlot(i).getCount();
            if (count > 0) values.add(BuiltInRegistries.ITEM.getKey(wanted) + "=" + count);
        }
        return values.toString();
    }
}
