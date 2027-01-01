package fixture;

import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingBuilder;
import com.minecolonies.core.tileentities.TileEntityRack;
import com.mojang.logging.LogUtils;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.items.IItemHandler;

/** Test-only read-only observer. Never calls a planner, movement command, craft or inventory mutation. */
@EventBusSubscriber(modid = "colonyautopilot_gametest")
public final class DayTwentyHoldObservation {
    private static final java.util.Set<Integer> seen = new java.util.HashSet<>();

    @SubscribeEvent
    public static void observe(ServerTickEvent.Post event) throws ReflectiveOperationException {
        if (!"colonyautopilot_settlement_resume".equals(System.getProperty("neoforge.enabledGameTestNamespaces"))) return;
        for (var colony : IColonyManager.getInstance().getAllColonies().stream().limit(4).toList()) {
            if (!(colony.getWorld() instanceof ServerLevel level)) continue;
            var hall = colony.getServerBuildingManager().getTownHall();
            if (hall == null || !level.isLoaded(hall.getID())) continue;
            int interval = Integer.getInteger("colonyautopilot.fixture.replayDays", 20) > 1 ? 2400 : 400;
            if (!seen.add(colony.getID()) && level.getGameTime() % interval != 0) continue;
            for (var citizen : colony.getCitizenManager().getCitizens()) {
                var actor = citizen.getEntity().orElse(null);
                if (actor == null) continue;
                var trips = new java.util.ArrayList<String>();
                for (var wrapper : actor.goalSelector.getAvailableGoals()) {
                    var goal = wrapper.getGoal();
                    if (!goal.getClass().getName().equals("com.backwards.colonyautopilot.FoundingFood$ForageTrip")) continue;
                    var fields = new java.util.LinkedHashMap<String, Object>();
                    for (var key : java.util.List.of("bush", "expires", "rackPickup", "raw", "mealTrip", "travelOnly", "bakeForHall", "hallPos")) {
                        var field = goal.getClass().getDeclaredField(key); field.setAccessible(true); fields.put(key, field.get(goal));
                    }
                    trips.add("running=" + wrapper.isRunning() + " " + fields);
                }
                var data = actor.getPersistentData();
                LogUtils.getLogger().info("DAY20_HELPER tick={} citizen={} pos={} sat={} asleep={} nativeAI={} navigation={} done={} parcel={} approach={} rawTrip={} trips={}",
                    level.getGameTime(), citizen.getId(), actor.position(), citizen.getSaturation(), citizen.isAsleep(),
                    actor instanceof com.minecolonies.core.entity.citizen.EntityCitizen nativeActor ? nativeActor.getCitizenAI().getState() : "unknown",
                    actor.getNavigation().getTargetPos(), actor.getNavigation().isDone(), data.getCompound("colonyautopilot:first_builder_parcel"),
                    data.getCompound("colonyautopilot:founding_approach"), data.getCompound("colonyautopilot:founding_trip"), trips);
            }
            for (var building : colony.getServerBuildingManager().getBuildings().values()) {
                if (!(building instanceof BuildingBuilder builder) || !level.isLoaded(builder.getID())
                    || !(level.getBlockEntity(builder.getID()) instanceof TileEntityRack rack)) continue;
                var bill = builder.getNeededResources().values().stream().limit(256).map(line ->
                    BuiltInRegistries.ITEM.getKey(line.getItemStack().getItem()) + " amount=" + line.getAmount()
                    + " available=" + line.getAvailable() + " inDelivery=" + line.getAmountInDelivery()).toList();
                var kept = new java.util.ArrayList<com.minecolonies.api.crafting.ItemStorage>();
                var exportable = new java.util.LinkedHashMap<String, Integer>();
                var samples = new java.util.LinkedHashMap<String, ItemStack>();
                var inventory = rack.getInventory();
                for (int slot = 0; slot < inventory.getSlots(); slot++) {
                    var stack = inventory.getStackInSlot(slot);
                    if (stack.isEmpty()) continue;
                    int surplus = com.minecolonies.core.entity.ai.workers.service.EntityAIWorkDeliveryman.workerRequiresItem(builder, stack.copy(), kept);
                    if (!stack.is(net.minecraft.tags.ItemTags.LOGS) && !stack.is(net.minecraft.tags.ItemTags.PLANKS)) continue;
                    String key = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
                    samples.putIfAbsent(key, stack.copyWithCount(1)); exportable.merge(key, surplus, Integer::sum);
                }
                var balances = new java.util.ArrayList<String>();
                for (var entry : samples.entrySet()) {
                    var sample = entry.getValue();
                    int local = count(builder.getItemHandlerCap(), sample);
                    int carried = builder.getAllAssignedCitizen().stream().mapToInt(c -> count(c.getInventory(), sample)).sum();
                    int owed = builder.getNeededResources().values().stream().filter(line -> ItemStack.isSameItemSameComponents(line.getItemStack(), sample)).mapToInt(line -> line.getAmount()).sum();
                    balances.add(entry.getKey() + " storage=" + local + " assignedCitizen=" + carried + " directBillAmount=" + owed
                        + " nativeCourierExportable=" + exportable.get(entry.getKey()) + " afterDirectBillUpperBound=" + Math.min(exportable.get(entry.getKey()), Math.max(0, local + carried - owed)));
                }
                var progress = builder.getProgress();
                LogUtils.getLogger().info("DAY20_BILL tick={} builder={} order={} stage={} cursor={} bill={} storageReservations={}", level.getGameTime(), builder.getID(),
                    builder.hasWorkOrder() ? builder.getWorkOrder().getID() : -1, progress == null ? "none" : progress.getB(), progress == null ? "none" : progress.getA(), bill, balances);
            }
        }
    }

    private static int count(IItemHandler inventory, ItemStack wanted) {
        int result = 0;
        if (inventory == null) return result;
        for (int slot = 0; slot < inventory.getSlots(); slot++) if (ItemStack.isSameItemSameComponents(inventory.getStackInSlot(slot), wanted)) result += inventory.getStackInSlot(slot).getCount();
        return result;
    }
}
