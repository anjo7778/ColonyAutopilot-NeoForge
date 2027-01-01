package fixture;

import com.google.gson.Gson;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.eventbus.events.colony.citizens.CitizenAddedModEvent;
import com.minecolonies.api.util.constant.StatisticsConstants;
import com.minecolonies.core.colony.buildingextensions.FarmField;
import com.minecolonies.core.colony.buildings.modules.BuildingExtensionsModule;
import com.minecolonies.core.colony.buildings.modules.BuildingStatisticsModule;
import com.minecolonies.core.colony.buildings.modules.LivingBuildingModule;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingBuilder;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingMiner;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingLumberjack;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingTownHall;
import com.minecolonies.core.colony.workorders.WorkOrderBuilding;
import com.minecolonies.core.tileentities.TileEntityRack;
import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.items.IItemHandler;

import java.io.BufferedWriter;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.zip.GZIPOutputStream;

/** Read-only candidate evidence. A BreakEvent alone is never counted as a successful cut. */
@EventBusSubscriber(modid = "colonyautopilot_gametest")
public final class CandidateResourceObservation {
    private record Pending(ServerLevel level, IColony colony, BlockPos position, BlockState before,
                           long tick, boolean canceled, String eventPlayer, List<Map<String, Object>> citizensBefore) {}
    private static final List<Pending> pending = new ArrayList<>();
    private static final Map<Integer, String> previous = new LinkedHashMap<>();
    private static final Gson gson = new Gson();
    private static BufferedWriter output;
    private static long confirmedChanges, confirmedOreChanges, canceledOrUnchanged;
    private static boolean citizenEventsSubscribed;

    private static boolean active() {
        return NaturalWorldBootstrap.NAMESPACE.equals(System.getProperty("neoforge.enabledGameTestNamespaces"))
            || "colonyautopilot_settlement_resume".equals(System.getProperty("neoforge.enabledGameTestNamespaces"))
              && System.getProperty("colonyautopilot.gameTestReport", "").contains("candidate");
    }

    @SubscribeEvent(priority = EventPriority.LOWEST, receiveCanceled = true)
    public static void proposedBreak(BlockEvent.BreakEvent event) {
        if (!active() || !(event.getLevel() instanceof ServerLevel level) || pending.size() >= 256) return;
        String block = BuiltInRegistries.BLOCK.getKey(event.getState().getBlock()).toString();
        if (!(block.endsWith("_ore") || block.endsWith("_log") || block.endsWith("_wood") || block.equals("minecraft:stone")
            || block.equals("minecraft:cobblestone") || block.equals("minecraft:dirt") || block.equals("minecraft:grass_block")
            || block.equals("minecraft:gravel") || block.equals("minecraft:deepslate"))) return;
        for (var colony : IColonyManager.getInstance().getAllColonies().stream().limit(4).toList()) {
            var hall = colony.getServerBuildingManager().getTownHall();
            if (colony.getWorld() != level || hall == null || Math.abs(event.getPos().getX() - hall.getID().getX()) > 96
                || Math.abs(event.getPos().getZ() - hall.getID().getZ()) > 96) continue;
            pending.add(new Pending(level, colony, event.getPos().immutable(), event.getState(), level.getGameTime(), event.isCanceled(),
                event.getPlayer().getName().getString(), citizens(colony, true)));
        }
    }

    @SubscribeEvent
    public static void observe(ServerTickEvent.Post event) throws Exception {
        if (!active()) return;
        if (!citizenEventsSubscribed) {
            com.minecolonies.api.IMinecoloniesAPI.getInstance().getEventBus().subscribe(CitizenAddedModEvent.class, added -> {
                if (!(added.getCitizen() instanceof ICitizenData person) || !(person.getColony().getWorld() instanceof ServerLevel level)) return;
                var row = new LinkedHashMap<String, Object>();
                row.put("kind", "native-citizen-added-event"); row.put("tick", level.getGameTime()); row.put("colony", person.getColony().getID());
                row.put("source", added.getSource().toString()); row.put("citizen", person.getId()); row.put("child", person.isChild());
                row.put("home", person.getHomeBuilding() == null ? "none" : person.getHomeBuilding().getID().toShortString());
                row.put("population", person.getColony().getCitizenManager().getCurrentCitizenCount());
                try { emit(row); }
                catch (Exception failure) { LogUtils.getLogger().warn("Candidate birth observer could not write its evidence", failure); }
            });
            citizenEventsSubscribed = true;
        }
        for (var cut : List.copyOf(pending)) {
            var after = cut.level().getBlockState(cut.position());
            boolean changed = !after.equals(cut.before());
            if (changed && !cut.canceled()) {
                confirmedChanges++;
                boolean ore = BuiltInRegistries.BLOCK.getKey(cut.before().getBlock()).getPath().endsWith("iron_ore");
                if (ore) confirmedOreChanges++;
                var row = new LinkedHashMap<String, Object>();
                row.put("kind", "confirmed-native-block-change"); row.put("tick", cut.level().getGameTime()); row.put("eventTick", cut.tick());
                row.put("position", cut.position().toShortString()); row.put("before", cut.before().toString()); row.put("after", after.toString());
                row.put("eventPlayer", cut.eventPlayer()); row.put("eventCanceled", false); row.put("beforeCitizens", cut.citizensBefore());
                row.put("afterCitizens", citizens(cut.colony(), true));
                row.put("nearbyPhysicalItemEntities", cut.level().getEntitiesOfClass(ItemEntity.class, new AABB(cut.position()).inflate(3)).stream()
                    .map(item -> item.getUUID() + ":" + item.position() + ":" + item.getItem().save(cut.level().registryAccess())).toList());
                row.put("attributionLimit", "Verified event then changed saved-world block state and observed cargo/tool deltas; does not infer the citizen solely from the fake owner event player.");
                emit(row);
                LogUtils.getLogger().info("CANDIDATE_RESOURCE confirmedChange tick={} at={} before={} after={} total={} ironOre={}",
                    cut.level().getGameTime(), cut.position(), cut.before(), after, confirmedChanges, confirmedOreChanges);
            } else {
                canceledOrUnchanged++;
            }
        }
        pending.clear();
        for (var colony : IColonyManager.getInstance().getAllColonies().stream().limit(4).toList()) {
            if (!(colony.getWorld() instanceof ServerLevel level)) continue;
            var hall = colony.getServerBuildingManager().getTownHall();
            if (hall == null || !level.isLoaded(hall.getID()) || level.getGameTime() % 200 != 0) continue;
            var row = new LinkedHashMap<String, Object>();
            row.put("population", colony.getCitizenManager().getCurrentCitizenCount()); row.put("livingCapacity", colony.getCitizenManager().getMaxCitizens());
            row.put("nativePotentialCapacity", colony.getCitizenManager().getPotentialMaxCitizens());
            row.put("nativeResearchPopulationCap", colony.getCitizenManager().maxCitizensFromResearch());
            row.put("nativeConfiguredPopulationCap", com.minecolonies.core.MineColonies.getConfig().getServer().maxCitizenPerColony.get());
            row.put("nativeInitialCitizenAmount", com.minecolonies.core.MineColonies.getConfig().getServer().initialCitizenAmount.get());
            row.put("moveInEnabled", colony.getSettings().getSetting(BuildingTownHall.MOVE_IN).getValue());
            row.put("automaticHousing", colony.getSettings().getSetting(BuildingTownHall.AUTO_HOUSING_MODE).getValue());
            row.put("automaticHiring", colony.getSettings().getSetting(BuildingTownHall.AUTO_HIRING_MODE).getValue());
            row.put("citizens", citizens(colony, false));
            row.put("buildingStock", colony.getServerBuildingManager().getBuildings().values().stream().map(building -> building(level, building)).toList());
            row.put("orders", colony.getWorkManager().getWorkOrdersOfType(WorkOrderBuilding.class).stream().map(order -> {
                var detail = new LinkedHashMap<String, Object>(); detail.put("id", order.getID()); detail.put("position", order.getLocation().toShortString());
                detail.put("targetLevel", order.getTargetLevel()); detail.put("claimedBy", String.valueOf(order.getClaimedBy())); return detail;
            }).toList());
            row.put("builders", colony.getServerBuildingManager().getBuildings().values().stream().filter(BuildingBuilder.class::isInstance).map(BuildingBuilder.class::cast).map(builder -> {
                var detail = new LinkedHashMap<String, Object>(); detail.put("position", builder.getID().toShortString()); detail.put("order", builder.hasWorkOrder() ? builder.getWorkOrder().getID() : -1);
                var progress = builder.getProgress(); detail.put("progress", progress == null ? "none" : progress.getB() + ":" + progress.getA()); detail.put("nativeBill", builder.getNeededResources().values().stream().map(line ->
                    line.getItemStack().save(level.registryAccess()) + " needed=" + line.getAmount() + " available=" + line.getAvailable() + " inDelivery=" + line.getAmountInDelivery()).toList()); return detail;
            }).toList());
            row.put("nativeCropsHarvested", colony.getStatisticsManager().getStatTotal(StatisticsConstants.CROPS_HARVESTED));
            row.put("nativeLandTilled", colony.getStatisticsManager().getStatTotal(StatisticsConstants.LAND_TILLED));
            if (level.getBlockEntity(hall.getID()) instanceof TileEntityRack rack) {
                row.put("prospectingReceiptSupplementOnly", rack.getPersistentData().getCompound("colonyautopilot:founding_iron_prospect").toString());
                row.put("recordedProspectingDemand", rack.getPersistentData().getCompound("colonyautopilot:founding_iron_demand").toString());
                var furnaces = new ArrayList<Map<String, Object>>();
                for (String key : rack.getPersistentData().getAllKeys()) {
                    if (!key.contains("furnace") || !rack.getPersistentData().contains(key, Tag.TAG_LONG)) continue;
                    var at = BlockPos.of(rack.getPersistentData().getLong(key));
                    if (!level.isLoaded(at) || !(level.getBlockEntity(at) instanceof AbstractFurnaceBlockEntity furnace)) continue;
                    var detail = new LinkedHashMap<String, Object>(); detail.put("receiptKey", key); detail.put("position", at.toShortString());
                    detail.put("input", furnace.getItem(0).isEmpty() ? "empty" : furnace.getItem(0).save(level.registryAccess()).toString());
                    detail.put("fuel", furnace.getItem(1).isEmpty() ? "empty" : furnace.getItem(1).save(level.registryAccess()).toString());
                    detail.put("output", furnace.getItem(2).isEmpty() ? "empty" : furnace.getItem(2).save(level.registryAccess()).toString());
                    detail.put("litBlockState", level.getBlockState(at).toString()); furnaces.add(detail);
                }
                row.put("furnaces", furnaces);
            }
            row.put("loadedCattle", level.getEntitiesOfClass(net.minecraft.world.entity.animal.Cow.class, new AABB(hall.getID()).inflate(48, 12, 48)).stream().limit(16).map(cow -> {
                var detail = new LinkedHashMap<String, Object>(); detail.put("entity", cow.getUUID().toString()); detail.put("age", cow.getAge());
                detail.put("baby", cow.isBaby()); detail.put("inLove", cow.isInLove()); detail.put("health", cow.getHealth());
                detail.put("position", cow.blockPosition().toShortString()); detail.put("nativePersistentData", cow.getPersistentData().toString()); return detail;
            }).toList());
            String fingerprint = gson.toJson(row);
            if (fingerprint.equals(previous.put(colony.getID(), fingerprint)) && level.getGameTime() % 24000 != 0) continue;
            row.put("kind", "native-resource-and-progression-snapshot"); row.put("tick", level.getGameTime()); row.put("colony", colony.getID());
            row.put("confirmedBlockChanges", confirmedChanges); row.put("confirmedIronOreChanges", confirmedOreChanges); row.put("canceledOrUnchangedBreakEvents", canceledOrUnchanged);
            emit(row);
        }
    }

    private static List<Map<String, Object>> citizens(IColony colony, boolean positions) {
        return colony.getCitizenManager().getCitizens().stream().map(citizen -> {
            Map<String, Object> row = new LinkedHashMap<>(); row.put("id", citizen.getId()); row.put("child", citizen.isChild());
            row.put("female", citizen.isFemale()); row.put("paused", citizen.isPaused()); row.put("saturation", citizen.getSaturation());
            row.put("home", citizen.getHomeBuilding() == null ? "none" : citizen.getHomeBuilding().getID().toShortString());
            row.put("workplace", citizen.getWorkBuilding() == null ? "none" : citizen.getWorkBuilding().getID().toShortString());
            row.put("job", citizen.getJob() == null ? "none" : citizen.getJob().getClass().getSimpleName()); row.put("inventory", inventory(citizen.getInventory()));
            citizen.getEntity().ifPresent(actor -> {
                if (positions) row.put("position", actor.position().toString());
                var data = actor.getPersistentData();
                row.put("foundingCargo", data.getString("colonyautopilot:founding_log")); row.put("foundingCargoCount", data.getInt("colonyautopilot:founding_cargo_count"));
                row.put("builderParcel", data.getCompound("colonyautopilot:first_builder_parcel").toString());
            });
            return row;
        }).toList();
    }

    private static Map<String, Object> building(ServerLevel level, IBuilding building) {
        var row = new LinkedHashMap<String, Object>(); row.put("building", BuiltInRegistries.BLOCK.getKey(building.getBuildingType().getBuildingBlock()).toString());
        row.put("position", building.getID().toShortString()); row.put("level", building.getBuildingLevel()); row.put("nativeMaxLevel", building.getMaxBuildingLevel());
        row.put("loaded", level.isLoaded(building.getID())); row.put("workers", building.getAllAssignedCitizen().stream().map(ICitizenData::getId).toList());
        row.put("stock", inventory(building.getItemHandlerCap()));
        var living = building.getModule(LivingBuildingModule.class);
        if (living != null) {
            row.put("livingCapacity", living.getModuleMax()); row.put("housingMode", living.getHiringMode().toString());
            row.put("residents", living.getAssignedCitizen().stream().map(ICitizenData::getId).toList());
        }
        var stats = building.getModule(BuildingStatisticsModule.class);
        if (stats != null) {
            var counters = new TreeMap<String, Integer>();
            for (String name : stats.getBuildingStatisticsManager().getStatTypes().stream().sorted().limit(64).toList()) counters.put(name, stats.getBuildingStatisticsManager().getStatTotal(name));
            row.put("nativeBuildingStatistics", counters);
        }
        var extensions = building.getModule(BuildingExtensionsModule.class);
        if (extensions != null) {
            row.put("assignFieldsManually", extensions.assignManually());
            row.put("nativeFields", extensions.getOwnedExtensions().stream().filter(FarmField.class::isInstance).map(FarmField.class::cast).limit(8).map(field -> {
                var detail = new LinkedHashMap<String, Object>(); detail.put("position", field.getPosition().toShortString());
                detail.put("loaded", level.isLoaded(field.getPosition())); detail.put("stage", field.getFieldStage().toString());
                detail.put("taken", field.isTaken()); detail.put("building", String.valueOf(field.getBuildingId()));
                detail.put("seed", field.getSeed().isEmpty() ? "empty" : field.getSeed().save(level.registryAccess()).toString()); return detail;
            }).toList());
        }
        if (building instanceof BuildingMiner mine) row.put("nativeMineShaft", String.valueOf(mine.getLadderLocation()));
        if (building instanceof BuildingLumberjack forester) {
            row.put("foresterRestricted", forester.shouldRestrict()); row.put("foresterReplants", forester.shouldReplant());
            row.put("foresterAreaStart", String.valueOf(forester.getStartRestriction())); row.put("foresterAreaEnd", String.valueOf(forester.getEndRestriction()));
        }
        return row;
    }

    private static Map<String, Integer> inventory(IItemHandler inventory) {
        var counts = new TreeMap<String, Integer>();
        if (inventory == null) return counts;
        for (int slot = 0; slot < inventory.getSlots(); slot++) {
            ItemStack stack = inventory.getStackInSlot(slot); if (stack.isEmpty()) continue;
            String id = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
            if (stack.isDamageableItem()) id += "@damage=" + stack.getDamageValue();
            counts.merge(id, stack.getCount(), Integer::sum);
        }
        return counts;
    }

    private static synchronized void emit(Map<String, Object> row) throws Exception {
        if (output == null) {
            output = new BufferedWriter(new OutputStreamWriter(new GZIPOutputStream(Files.newOutputStream(Path.of("candidate-resource-observations.jsonl.gz")), true), StandardCharsets.UTF_8));
            Runtime.getRuntime().addShutdownHook(new Thread(() -> { try { synchronized (CandidateResourceObservation.class) { if (output != null) output.close(); } } catch (Exception ignored) {} }, "candidate-resource-observer"));
        }
        output.write(gson.toJson(row)); output.newLine(); output.flush();
    }
}
