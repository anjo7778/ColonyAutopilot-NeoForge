package fixture;

import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.entity.citizen.AbstractEntityCitizen;
import com.minecolonies.core.colony.buildings.modules.BuildingStatisticsModule;
import com.minecolonies.core.colony.buildings.modules.LivingBuildingModule;
import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/** Read-only continuation evidence: no planners, route searches, inventory writes or actor commands. */
@EventBusSubscriber(modid = "colonyautopilot_gametest")
public final class ContinuedColonyObservation {
    private static final java.util.Set<Integer> seen = new java.util.HashSet<>();
    private static final java.util.Map<String, Boolean> children = new java.util.HashMap<>();
    private static final java.util.Map<java.util.UUID, Long> quarryLogged = new java.util.HashMap<>();

    @SubscribeEvent
    public static void observe(ServerTickEvent.Post event) throws ReflectiveOperationException {
        if (!java.util.Set.of("colonyautopilot_settlement_resume", NaturalWorldBootstrap.NAMESPACE)
            .contains(System.getProperty("neoforge.enabledGameTestNamespaces", ""))) return;
        for (var colony : IColonyManager.getInstance().getAllColonies().stream().limit(4).toList()) {
            if (!(colony.getWorld() instanceof ServerLevel level)) continue;
            var hall = colony.getServerBuildingManager().getTownHall();
            if (hall == null || !level.isLoaded(hall.getID())) continue;
            if (seen.add(colony.getID()) || level.getGameTime() % 2400 == 0) progress(level, colony);
        }
        if (event.getServer().getTickCount() % 20 == 0) quarry();
    }

    private static void progress(ServerLevel level, IColony colony) {
        var people = colony.getCitizenManager().getCitizens();
        var census = new java.util.ArrayList<String>();
        for (var person : people) {
            String key = colony.getID() + ":" + person.getId();
            Boolean prior = children.put(key, person.isChild());
            if (prior == null || prior != person.isChild()) LogUtils.getLogger().info(
                "CONTINUATION_CENSUS tick={} citizen={} child={} priorChild={} entity={}", level.getGameTime(), person.getId(), person.isChild(), prior,
                person.getEntity().map(actor -> actor.getUUID().toString()).orElse("unloaded"));
            var home = person.getHomeBuilding();
            census.add("#" + person.getId() + " child=" + person.isChild() + " sat=" + person.getSaturation()
                + " home=" + (home == null ? "none" : home.getID() + ":level=" + home.getBuildingLevel())
                + " job=" + (person.getJob() == null ? "none" : person.getJob().getJobRegistryEntry().getKey())
                + " health=" + person.getEntity().map(actor -> actor.getHealth() + "/" + actor.getMaxHealth()).orElse("unloaded"));
        }
        int capacity = 0;
        var huts = new java.util.ArrayList<String>();
        var production = new java.util.ArrayList<String>();
        for (var hut : colony.getServerBuildingManager().getBuildings().values()) {
            var living = hut.getModule(LivingBuildingModule.class);
            if (living != null && hut.getBuildingLevel() > 0 && !hut.isDeconstructed()) capacity += living.getModuleMax();
            huts.add(hut.getBuildingType().getBuildingBlock() + ":level=" + hut.getBuildingLevel() + ":at=" + hut.getID()
                + ":workers=" + hut.getAllAssignedCitizen().stream().map(c -> c.getId()).toList());
            var stats = hut.getModule(BuildingStatisticsModule.class);
            if (stats != null) production.add(hut.getBuildingType().getBuildingBlock() + " " + stats.getBuildingStatisticsManager().getStatTypes().stream()
                .sorted().limit(64).map(id -> id + "=" + stats.getBuildingStatisticsManager().getStatTotal(id)).toList());
        }
        var completed = colony.getResearchManager().getResearchTree() instanceof com.minecolonies.core.research.LocalResearchTree tree
            ? tree.getCompletedList() : java.util.List.of();
        LogUtils.getLogger().info("CONTINUATION_PROGRESS tick={} day={} population={} adults={} children={} livingCapacity={} census={} huts={} orders={} nativeStats={} completedResearch={} researchInProgress={}",
            level.getGameTime(), level.getGameTime() / 24000, people.size(), people.stream().filter(p -> !p.isChild()).count(), people.stream().filter(p -> p.isChild()).count(),
            capacity, census, huts, colony.getWorkManager().getWorkOrders().values().stream().map(order -> "#" + order.getID() + " at=" + order.getLocation()
                + " level=" + order.getTargetLevel() + " claimed=" + order.isClaimed()).toList(), production, completed,
            colony.getResearchManager().getResearchTree().getResearchInProgress().stream().map(study -> study.getId() + "=" + study.getProgress()).toList());
    }

    private static void quarry() throws ReflectiveOperationException {
        var owner = Class.forName("com.backwards.colonyautopilot.FoundingQuarryAccess");
        var field = owner.getDeclaredField("attempts"); field.setAccessible(true);
        var attempts = (java.util.Map<?, ?>) field.get(null);
        var walk = Class.forName("com.backwards.colonyautopilot.WorkstationWalk");
        var standing = method(walk, "standingCell", ServerLevel.class, AbstractEntityCitizen.class);
        var standable = method(walk, "standable", ServerLevel.class, BlockPos.class);
        var permitted = method(owner, "permittedGoal", IColony.class, ServerLevel.class, BlockPos.class);
        var visible = method(Class.forName("com.backwards.colonyautopilot.HutRecipeProcurement"), "visibleFromStand", ServerLevel.class, BlockPos.class, BlockPos.class);
        for (var entry : attempts.entrySet()) {
            if (!(entry.getKey() instanceof AbstractEntityCitizen actor) || !(actor.level() instanceof ServerLevel level)) continue;
            long now = level.getGameTime();
            if (now - quarryLogged.getOrDefault(actor.getUUID(), Long.MIN_VALUE / 2) < 400) continue;
            var attempt = entry.getValue();
            long expires = (Long) method(attempt.getClass(), "expires").invoke(attempt);
            var review = method(attempt.getClass(), "review").invoke(attempt);
            if (review == null || expires < now) continue;
            String hold = (String) method(review.getClass(), "hold").invoke(review);
            if (!hold.contains("bounded route search is incomplete")) continue;
            var colony = actor.getCitizenData().getColony();
            var hall = colony.getServerBuildingManager().getTownHall();
            if (hall == null) continue;
            var start = (BlockPos) method(attempt.getClass(), "start").invoke(attempt);
            var target = (BlockPos) method(attempt.getClass(), "target").invoke(attempt);
            var current = (BlockPos) standing.invoke(null, level, actor);
            var goals = new java.util.ArrayList<BlockPos>();
            for (var at : BlockPos.betweenClosed(hall.getID().offset(-3, -4, -3), hall.getID().offset(3, 1, 3))) {
                if ((Boolean) permitted.invoke(null, colony, level, at) && (Boolean) standable.invoke(null, level, at)
                    && (Boolean) visible.invoke(null, level, at, hall.getID())) goals.add(at.immutable());
            }
            quarryLogged.put(actor.getUUID(), now);
            LogUtils.getLogger().info("QUARRY_INCOMPLETE_OBSERVATION tick={} citizen={} position={} onGround={} cachedStart={} currentStandingCell={} startStandable={} currentStandable={} hall={} target={} distanceSquared={} goalCount={} goals={} cacheExpires={} startBlock={} below={} head={} hold={}",
                now, actor.getCitizenData().getId(), actor.position(), actor.onGround(), start, current, standable.invoke(null, level, start),
                standable.invoke(null, level, current), hall.getID(), target, start.distSqr(hall.getID()), goals.size(), goals, expires,
                level.getBlockState(start), level.getBlockState(start.below()), level.getBlockState(start.above()), hold);
        }
    }

    private static java.lang.reflect.Method method(Class<?> owner, String name, Class<?>... args) throws NoSuchMethodException {
        var result = owner.getDeclaredMethod(name, args); result.setAccessible(true); return result;
    }
}
