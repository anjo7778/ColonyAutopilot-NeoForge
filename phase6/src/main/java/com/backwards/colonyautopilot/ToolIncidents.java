// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import com.google.common.reflect.TypeToken;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.requestsystem.request.IRequest;
import com.minecolonies.api.colony.requestsystem.requestable.Tool;
import com.minecolonies.api.items.component.ColonyId;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;

/** Confirms worker-specific tool blockers using MineColonies' own requests and equipment matcher. */
public final class ToolIncidents
{
    private static final TypeToken<Tool> TOOL = TypeToken.of(Tool.class);
    private static final int TRACKED_LIMIT = 512;
    private static final int CHECKS_PER_TICK = 8;
    private static final int RECONCILE_TICKS = 80;
    private static final int RECOVERY_DISPLAY_TICKS = 200;
    private static final int BUILDING_LIMIT = 512;
    private static final int TOOL_LIMIT = 12;
    private static final Map<Key, Reading> readings = new LinkedHashMap<>();
    private static final LinkedHashSet<Key> dirty = new LinkedHashSet<>();
    private final ColonyRota survey = new ColonyRota();

    private record Key(ColonyId colony, int citizen) {}
    private record Subject(UUID citizen, BlockPos workplace, ResourceLocation profession) {}
    private record Reading(Subject subject, List<Tool> missing, List<Tool> replacement, List<Tool> watched,
                           long watchUntil, long sampled, long restored) {}
    private enum Condition { MISSING, WORN, READY }

    public static void requested(final ICitizenData citizen)
    {
        final IColony colony = citizen == null ? null : citizen.getColony();
        if (colony != null && colony.getWorld() instanceof ServerLevel level && level.getServer().isSameThread())
        {
            queue(new Key(ColonyAutopilot.colonyKey(colony), citizen.getId()));
        }
    }

    public static void inventoryChanged(final ICitizenData citizen)
    {
        final IColony colony = citizen == null ? null : citizen.getColony();
        if (colony == null || !(colony.getWorld() instanceof ServerLevel level) || !level.getServer().isSameThread()) { return; }
        final Key key = new Key(ColonyAutopilot.colonyKey(colony), citizen.getId());
        if (readings.containsKey(key)) { queue(key); }
    }

    private static void queue(final Key key)
    {
        if (dirty.size() < TRACKED_LIMIT) { dirty.add(key); }
    }

    @SubscribeEvent
    public void stopped(final ServerStoppedEvent event)
    {
        dirty.clear();
        readings.clear();
    }

    @SubscribeEvent
    public void tick(final ServerTickEvent.Post event)
    {
        if (!AutopilotConfig.masterOn())
        {
            dirty.clear();
            readings.clear();
            return;
        }
        final var server = event.getServer();
        if (server.getTickCount() % RECONCILE_TICKS == 0)
        {
            final var known = survey.fill(server);
            readings.keySet().removeIf(key -> !known.contains(key.colony()));
            readings.keySet().forEach(ToolIncidents::queue);
        }
        if (TickBudget.has())
        {
            final var colony = survey.next(server);
            if (colony != null && colony.getWorld() instanceof ServerLevel level && level.isLoaded(colony.getCenter()))
            {
                final var buildings = colony.getServerBuildingManager().getBuildings();
                TickBudget.spend(1 + Math.min(BUILDING_LIMIT, buildings.size()) / 8);
                buildings.values().stream().limit(BUILDING_LIMIT)
                  .filter(building -> level.isLoaded(building.getID()))
                  .forEach(building -> {
                      final var requests = building.getOpenRequestsByRequestableType().get(TOOL);
                      if (requests != null) { requests.stream().limit(16).forEach(token -> building.getCitizenForRequest(token).ifPresent(ToolIncidents::requested)); }
                  });
            }
        }
        for (int i = 0; i < CHECKS_PER_TICK && !dirty.isEmpty() && TickBudget.has(); i++)
        {
            final Key key = dirty.removeFirst();
            final ServerLevel level = server.getLevel(key.colony().dimension());
            final var colony = level == null ? null : IColonyManager.getInstance().getColonyByWorld(key.colony().id(), level);
            if (colony != null && level.isLoaded(colony.getCenter()))
            {
                TickBudget.spend(2);
                sample(colony, key, level);
            }
            else { readings.remove(key); }
        }
    }

    private static void sample(final IColony colony, final Key key, final ServerLevel level)
    {
        final long now = level.getGameTime();
        final ICitizenData citizen = colony.getCitizenManager().getCivilian(key.citizen());
        final Subject subject = citizen == null ? null : subject(citizen, level);
        if (subject == null)
        {
            final var removed = readings.remove(key);
            if (removed != null)
            {
                publish(colony, key, !removed.missing().isEmpty());
            }
            return;
        }
        final var previous = readings.get(key);
        final Reading old = previous != null && previous.subject().equals(subject) ? previous : null;
        final var tools = citizen.getWorkBuilding().getOpenRequestsOfType(citizen.getId(), TOOL).stream()
          .filter(request -> blocking(citizen, request)).limit(TOOL_LIMIT)
          .<Tool>map(IRequest::getRequest).distinct().toList();
        final List<Tool> retained = old != null && now <= old.watchUntil() ? old.watched() : List.of();
        final List<Tool> watched = Stream.concat(tools.stream(), retained.stream()).distinct().limit(TOOL_LIMIT).toList();
        final long watchUntil = !tools.isEmpty() ? now + RECOVERY_DISPLAY_TICKS : old == null ? -1 : old.watchUntil();
        final Map<Tool, Condition> conditions = new LinkedHashMap<>();
        watched.forEach(tool -> conditions.put(tool, condition(citizen, tool)));
        final var missing = tools.stream().filter(tool -> conditions.get(tool) == Condition.MISSING).toList();
        final var replacement = AutopilotConfig.get(colony, AutopilotConfig.FORECAST_TOOLS_AND_FUEL)
          ? watched.stream().filter(tool -> conditions.get(tool) == Condition.WORN).toList() : List.<Tool>of();
        final boolean recovered = old != null && !old.missing().isEmpty() && missing.isEmpty()
          && old.missing().stream().allMatch(tool -> hasTool(citizen, tool));
        final long restored = recovered ? now : old == null || !missing.isEmpty() ? -1 : old.restored();
        if (recovered) { ColonyJournal.recordEquipmentRecovery(colony, key.citizen(), names(old.missing())); }
        if (watched.isEmpty() && (restored < 0 || now - restored > RECOVERY_DISPLAY_TICKS)) { readings.remove(key); }
        else if (previous != null || readings.size() < TRACKED_LIMIT)
        {
            readings.put(key, new Reading(subject, missing, replacement, watched, watchUntil, now, restored));
        }
        final boolean blockerChanged = previous == null ? !missing.isEmpty()
          : old == null || !missing.equals(old.missing());
        if (blockerChanged || (old == null ? !replacement.isEmpty() : !replacement.equals(old.replacement()) || restored != old.restored()))
        {
            publish(colony, key, blockerChanged);
        }
    }

    private static void publish(final IColony colony, final Key key, final boolean blockerChanged)
    {
        final var growth = GrowthDirector.active();
        if (blockerChanged && growth != null && growth.colonyPlanning() != null)
        {
            growth.colonyPlanning().invalidateReadiness(key.colony());
        }
        ColonyDashboard.invalidate(colony);
    }

    private static Subject subject(final ICitizenData citizen, final ServerLevel level)
    {
        final var building = citizen.getWorkBuilding();
        return citizen.getJob() == null || building == null || building.getBuildingLevel() < 1
          || !level.isLoaded(building.getID()) || UpgradeDirector.tornDown(building) || !SpecialistReadiness.activeWorker(level, citizen)
          ? null : new Subject(citizen.getUUID(), building.getID(), citizen.getJob().getJobRegistryEntry().getKey());
    }

    static boolean blocking(final ICitizenData citizen, final IRequest<?> request)
    {
        return !ProvidenceSweep.CLOSED.contains(request.getState()) && !citizen.getJob().getAsyncRequests().contains(request.getId());
    }

    static boolean hasTool(final ICitizenData citizen, final Tool tool)
    {
        return condition(citizen, tool) != Condition.MISSING;
    }

    private static Condition condition(final ICitizenData citizen, final Tool tool)
    {
        final var inventory = citizen.getInventory();
        Condition result = Condition.MISSING;
        for (int slot = 0; slot < inventory.getSlots(); slot++)
        {
            final var stack = inventory.getStackInSlot(slot);
            if (stack.isEmpty() || !tool.matches(stack)) { continue; }
            if (!stack.isDamageableItem()) { return Condition.READY; }
            final int remaining = stack.getMaxDamage() - stack.getDamageValue();
            if (remaining > 0)
            {
                if (tool.isArmor() || !ProductionMonitoring.needsReplacement(remaining, stack.getMaxDamage(), 0, 0)) { return Condition.READY; }
                result = Condition.WORN;
            }
        }
        return result;
    }

    static boolean needsSmith(final IColony colony, final ServerLevel level)
    {
        final var id = ColonyAutopilot.colonyKey(colony);
        final var blockedWorkplaces = new LinkedHashSet<net.minecraft.core.BlockPos>();
        final long now = level.getGameTime();
        for (var entry : readings.entrySet())
        {
            var reading = entry.getValue();
            if (!entry.getKey().colony().equals(id) || reading.sampled() > now || now - reading.sampled() > 2 * RECONCILE_TICKS) { continue; }
            var worker = colony.getCitizenManager().getCivilian(entry.getKey().citizen());
            if (worker == null || !reading.subject().equals(subject(worker, level))) { continue; }
            if (reading.missing().stream().anyMatch(tool -> smithTool(tool) && !hasTool(worker, tool))) { return true; }
            // Two independent workplaces halted for the same implement are
            // evidence of demand even before the first replacement is made.
            if (worker.getWorkBuilding() != null && !worker.isPaused()
                  && reading.missing().stream().anyMatch(tool -> tool.matches(new ItemStack(Items.STONE_HOE))
                     && !hasTool(worker, tool))) {
                blockedWorkplaces.add(worker.getWorkBuilding().getID());
                if (blockedWorkplaces.size() >= 2) { return true; }
            }
        }
        return false;
    }

    private static boolean smithTool(Tool request)
    {
        return needsMetal(request, Items.STONE_PICKAXE, Items.IRON_PICKAXE, Items.DIAMOND_PICKAXE)
            || needsMetal(request, Items.STONE_AXE, Items.IRON_AXE, Items.DIAMOND_AXE)
            || needsMetal(request, Items.STONE_SHOVEL, Items.IRON_SHOVEL, Items.DIAMOND_SHOVEL)
            || needsMetal(request, Items.STONE_HOE, Items.IRON_HOE, Items.DIAMOND_HOE);
    }

    private static boolean needsMetal(Tool request, Item stone, Item iron, Item diamond)
    {
        return !request.matches(new ItemStack(stone))
            && (request.matches(new ItemStack(iron)) || request.matches(new ItemStack(diamond)));
    }

    static List<String> lines(final IColony colony)
    {
        if (!(colony.getWorld() instanceof ServerLevel level) || !level.isLoaded(colony.getCenter())) { return List.of(); }
        final ColonyId id = ColonyAutopilot.colonyKey(colony);
        final long now = level.getGameTime();
        final var current = readings.entrySet().stream().filter(entry -> entry.getKey().colony().equals(id))
          .filter(entry -> entry.getValue().sampled() <= now && now - entry.getValue().sampled() <= RECONCILE_TICKS * 2)
          .filter(entry -> !entry.getValue().missing().isEmpty() || !entry.getValue().replacement().isEmpty()
            || entry.getValue().restored() >= 0 && now - entry.getValue().restored() <= RECOVERY_DISPLAY_TICKS)
          .filter(entry -> {
              final var citizen = colony.getCitizenManager().getCivilian(entry.getKey().citizen());
              return citizen != null && entry.getValue().subject().equals(subject(citizen, level));
          }).toList();
        final List<String> lines = new ArrayList<>();
        current.stream().filter(entry -> !entry.getValue().missing().isEmpty()).limit(3)
          .forEach(entry -> lines.add("Worker #" + entry.getKey().citizen() + " · missing usable " + names(entry.getValue().missing())));
        current.stream().filter(entry -> !entry.getValue().replacement().isEmpty() && now <= entry.getValue().watchUntil()).limit(1)
          .forEach(entry -> lines.add("Worker #" + entry.getKey().citizen() + " · replacement risk · carried " + names(entry.getValue().replacement())
            + " usable now, low on durability"));
        current.stream().filter(entry -> entry.getValue().restored() >= 0 && now - entry.getValue().restored() <= RECOVERY_DISPLAY_TICKS).limit(1)
          .forEach(entry -> lines.add("Worker #" + entry.getKey().citizen() + " · equipment recovered"));
        return List.copyOf(lines);
    }

    private static String names(final List<Tool> tools)
    {
        return String.join(", ", tools.stream().map(tool -> tool.getEquipmentType().getDisplayName().getString()).distinct().toList());
    }
}
