// GPL-3.0. A strict empty-Hall integration gate; no people, items, research or completed huts are supplied.
package fixture;

import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.core.colony.Colony;
import com.minecolonies.core.colony.buildings.modules.LivingBuildingModule;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("colonyautopilot_early_readiness")
@PrefixGameTestTemplate(false)
public final class EarlyReadinessFoundingGameTest
{
    @GameTest(template="colony",timeoutTicks=480500)
    public static void emptyTownHallProvidesGrowthFoodAndDefenseByTwentyDays(final GameTestHelper test)
    {
        TownHallFoundingGameTest.runEarlyReadiness(test);
    }

    static void check(final GameTestHelper test, final Colony colony, final long founded, final boolean report)
    {
        inspect(test, colony, founded, report, true, 480000L, "EARLY_READINESS");
    }

    /** Read-only daily evidence; the original day-20 assertions remain unchanged. */
    static void progress(final GameTestHelper test, final Colony colony, final long founded)
    {
        inspect(test, colony, founded, true, false, 480000L, "EARLY_READINESS");
    }

    /** Separate later gate; a day-40 pass never replaces the original day-20 result. */
    static void checkDayForty(final GameTestHelper test, final Colony colony, final long founded, final boolean report)
    {
        inspect(test, colony, founded, report, true, 960000L, "DAY40_SETTLEMENT");
    }

    static void progressDayForty(final GameTestHelper test, final Colony colony, final long started)
    {
        inspect(test, colony, started, true, false, 960000L, "DAY40_SETTLEMENT");
    }

    private static void inspect(final GameTestHelper test, final Colony colony, final long founded,
      final boolean report, final boolean enforce, final long deadline, final String label)
    {
        final var level = test.getLevel();
        final var citizens = colony.getCitizenManager().getCitizens();
        final long adults = citizens.stream().filter(citizen -> !citizen.isChild()).count();
        final long children = citizens.size() - adults;
        int residenceBeds = 0;
        int livingCapacity = 0;
        boolean harvest = false;
        final var residences = new java.util.ArrayList<BlockPos>();
        for (final var hut : colony.getServerBuildingManager().getBuildings().values())
        {
            if (hut.getBuildingLevel() < 1 || hut.isDeconstructed() || !level.isLoaded(hut.getID())) { continue; }
            final var living = hut.getModule(LivingBuildingModule.class);
            if (living != null) { livingCapacity += living.getModuleMax(); }
            if (hut.getBuildingType().getBuildingBlock() == ModBlocks.blockHutHome && living != null)
            {
                residences.add(hut.getID());
                final var corners = hut.getCorners();
                final long width = Math.abs((long) corners.getA().getX() - corners.getB().getX()) + 1;
                final long height = Math.abs((long) corners.getA().getY() - corners.getB().getY()) + 1;
                final long depth = Math.abs((long) corners.getA().getZ() - corners.getB().getZ()) + 1;
                if (width * height * depth <= 65536)
                {
                    final long beds = BlockPos.betweenClosedStream(corners.getA(), corners.getB()).filter(level::isLoaded)
                      .map(level::getBlockState).filter(state -> state.getBlock() instanceof BedBlock && state.getValue(BedBlock.PART) == BedPart.FOOT).count();
                    residenceBeds += Math.min(living.getModuleMax(), (int) beds);
                }
            }
            if (hut.getBuildingType().getBuildingBlock() == ModBlocks.blockHutFarmer && !hut.getAllAssignedCitizen().isEmpty())
            {
                harvest |= colony.getStatisticsManager().getStatTotal(com.minecolonies.api.util.constant.StatisticsConstants.CROPS_HARVESTED) > 0
                  && currentFarmReady(level, hut);
            }
        }
        final boolean fed = !citizens.isEmpty() && citizens.stream().allMatch(citizen -> citizen.getSaturation() >= 8
          && citizen.getEntity().map(entity -> entity.isAlive() && entity.getHealth() >= entity.getMaxHealth() * 0.8F).orElse(false));
        final int guards;
        final boolean guardCoverage;
        try
        {
            final var assess = Class.forName("com.backwards.colonyautopilot.EmergencyDefense").getDeclaredMethod("assess", IColony.class);
            assess.setAccessible(true);
            final Object result = assess.invoke(null, colony);
            final var ready = result.getClass().getDeclaredMethod("readyGuards");
            ready.setAccessible(true);
            guards = (Integer) ready.invoke(result);
            final var covers = result.getClass().getDeclaredMethod("readyAt", BlockPos.class);
            covers.setAccessible(true);
            final var hall = colony.getServerBuildingManager().getTownHall();
            boolean covered = hall != null && (Boolean) covers.invoke(result, hall.getID());
            for (final var home : residences) { covered &= (Boolean) covers.invoke(result, home); }
            guardCoverage = covered;
        }
        catch (final ReflectiveOperationException failure)
        {
            throw new IllegalStateException("Native defense assessment unavailable", failure);
        }
        final boolean housed = citizens.stream().allMatch(citizen -> citizen.getHomeBuilding() != null
          && citizen.getHomeBuilding().getBuildingLevel() > 0 && !citizen.getHomeBuilding().isDeconstructed()
          && citizen.getHomeBuilding().getAllAssignedCitizen().contains(citizen));
        final boolean onTime = level.getGameTime() <= deadline;
        final boolean adultGrowth = deadline < 960000L || adults > 4;
        final boolean complete = onTime && citizens.size() > 4 && adultGrowth && residenceBeds > 0 && livingCapacity >= citizens.size()
          && housed && fed && harvest && guards > 0 && guardCoverage;
        final String result = label + " worldTicks=" + level.getGameTime() + " observationStart=" + founded
          + " elapsedSinceObservationStart=" + (level.getGameTime() - founded)
          + " dayTime=" + level.getDayTime() + " colonyDay=" + colony.getDay() + " population=" + citizens.size()
          + " adults=" + adults + " children=" + children + " realResidenceBeds=" + residenceBeds + " nativeLivingCapacity=" + livingCapacity
          + " deadlineWorldTicks=" + deadline + " withinDeadline=" + onTime + " adultGrowthGate=" + adultGrowth + " allNativeHomeAssignments=" + housed
          + " allFedAndHealthy=" + fed + " currentNativeFarmAndHarvest=" + harvest + " nativeReadyGuards=" + guards
          + " hallAndResidenceGuardCoverage=" + guardCoverage
          + " jobs=" + citizens.stream().map(citizen -> citizen.getId() + ":" + (citizen.getJob() == null ? "none" : citizen.getJob().getJobRegistryEntry().getKey())).toList()
          + " huts=" + colony.getServerBuildingManager().getBuildings().values().stream().map(hut -> net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(hut.getBuildingType().getBuildingBlock())
            + ":" + hut.getBuildingLevel() + ":" + hut.getID()).toList()
          + " construction=" + colony.getWorkManager().getWorkOrders().values().stream().map(order -> order.getID()
            + ":" + order.getLocation() + ":" + order.getTargetLevel() + ":claimed=" + order.isClaimed()).toList();
        if (report || complete)
        {
            com.mojang.logging.LogUtils.getLogger().info("{}", result);
            if (!complete)
            {
                com.mojang.logging.LogUtils.getLogger().warn("{} planner={}", label, com.backwards.colonyautopilot.GrowthDirector.planningStatus(colony));
            }
        }
        if (enforce) { test.assertTrue(complete, result); }
    }

    private static boolean currentFarmReady(final net.minecraft.server.level.ServerLevel level,
      final com.minecolonies.api.colony.buildings.IBuilding hut)
    {
        try
        {
            final var inspect = Class.forName("com.backwards.colonyautopilot.FoodCommissioning").getDeclaredMethod(
              "trackedWorkplace", net.minecraft.server.level.ServerLevel.class, com.minecolonies.api.colony.buildings.IBuilding.class);
            inspect.setAccessible(true);
            final Object reading = inspect.invoke(null, level, hut);
            if (reading == null) { return false; }
            final var state = reading.getClass().getDeclaredMethod("state");
            state.setAccessible(true);
            // Farm output is recorded on the colony in the pinned MineColonies build.
            // Its current native worker, field, seed, hoe and walking-route checks
            // must pass as well; an old colony harvest alone cannot satisfy this gate.
            final String value = state.invoke(reading).toString();
            return value.equals("ACTIVE") || value.equals("WAITING");
        }
        catch (final ReflectiveOperationException failure)
        {
            throw new IllegalStateException("Current native Farm readiness unavailable", failure);
        }
    }
}
