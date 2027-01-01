// GPL-3.0. Real paid crafting pressure drives staged native housing/census controls; this is not elapsed colony growth.
package fixture;

import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.buildings.HiringMode;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.requestsystem.request.RequestState;
import com.minecolonies.api.colony.requestsystem.requestable.Stack;
import com.minecolonies.api.colony.workorders.WorkOrderType;
import com.minecolonies.core.MineColonies;
import com.minecolonies.core.colony.buildings.modules.BuildingModules;
import com.minecolonies.core.colony.buildings.modules.LivingBuildingModule;
import com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingSawmill;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingTownHall;
import com.minecolonies.core.colony.workorders.WorkOrderBuilding;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static fixture.EarlyHousingGameTest.*;

/** Runs inside the existing native paid-crafting fixture, reusing its measured output and original crafter. */
final class WorkshopHousingGameTest
{
    static void verify(final GameTestHelper test, final IColony colony, final BuildingSawmill mill, final Object review) throws Exception
    {
        final var center = mill.getID();
        final var peopleBefore = List.copyOf(colony.getCitizenManager().getCitizens());
        final var crafter = mill.getModule(BuildingModules.SAWMILL_WORK).getFirstCitizen();
        final var idle = new java.util.ArrayDeque<>(peopleBefore.stream().filter(person -> person != crafter).toList());
        test.assertTrue(crafter != null && peopleBefore.contains(crafter) && peopleBefore.size() <= 5
            && idle.stream().allMatch(person -> person.getJob() == null && !person.isChild()),
          "The paid-crafting scene must retain its original native crafter and at most four idle founding adults: " + peopleBefore);
        // Native colony ticking can already have spawned the other founding
        // adults. Reuse those people before staging only the missing workers.
        setting(test, colony, "growth.enabled", "true");
        setting(test, colony, "autoupgrade.enabled", "true");
        setting(test, colony, "growth.needsDriven", "true");
        setting(test, colony, "growth.expansion", "true");
        setting(test, colony, "planning.placePrerequisites", "true");
        final var builder = hut(test, colony, ModBlocks.blockHutBuilder, center.south(8), "fundamentals/builder", 1);
        final var farm = hut(test, colony, ModBlocks.blockHutFarmer, center.south(8).west(4), "agriculture/farmer", 1);
        final var forester = hut(test, colony, ModBlocks.blockHutLumberjack, center.north(8).west(4), "fundamentals/lumberjack", 1);
        final var university = hut(test, colony, ModBlocks.blockHutUniversity, center.north(8), "education/university", 1);
        for (final var workplace : List.of(builder, farm, forester, university))
        {
            final var workers = workplace.getModule(WorkerBuildingModule.class);
            workers.setHiringMode(HiringMode.AUTO);
            if (idle.isEmpty())
            { NativeStrategicGovernorGameTests.staff(test, colony, workplace, workers, workplace.getID().east()); }
            else
            { test.assertTrue(workers.assignCitizen(idle.removeFirst()), "Could not stage an existing founding adult's native job"); }
            workers.getFirstCitizen().setSaturation(20);
            workers.getFirstCitizen().getEntity().orElseThrow().setNoAi(true);
        }
        final var homes = new ArrayList<IBuilding>();
        for (final var person : colony.getCitizenManager().getCitizens())
        {
            final var home = hut(test, colony, ModBlocks.blockHutHome, center.north(12).east(homes.size() * 3), "fundamentals/residence", 1);
            test.assertTrue(home.getModule(LivingBuildingModule.class).assignCitizen(person), "Could not stage the existing worker's native home");
            homes.add(home);
        }
        colony.getCitizenManager().calculateMaxCitizens();
        test.assertTrue(homes.size() == 5 && colony.getCitizenManager().getMaxCitizens() == 5
            && colony.getCitizenManager().getCitizens().stream().allMatch(person -> person.getJob() != null),
          "The control needs five housed employed residents, including existing Residences, below the separate native research ceiling");
        final var type = Class.forName("com.backwards.colonyautopilot.WorkshopCapacity");
        final var constructor = type.getDeclaredConstructor(); constructor.setAccessible(true);
        final var monitor = constructor.newInstance();
        final var capacity = method(type, "goals", IColony.class, ServerLevel.class, List.class, int.class, Set.class);
        final Runnable publish = () -> {
            try { capacity.invoke(monitor, colony, test.getLevel(), List.of(review), 0, Set.of()); }
            catch (ReflectiveOperationException error) { throw new IllegalStateException(error); }
        };
        for (int turn = 0; turn < 3; turn++)
        {
            publish.run(); assertHousing(test, colony, true, "Repeated funded backlog must retain one missing labor bed after the first Residence");
        }
        final var workers = mill.getModule(BuildingModules.SAWMILL_WORK);
        workers.setHiringMode(HiringMode.MANUAL);
        assertHousing(test, colony, false, "A newly manual producer invalidates cached labor pressure");
        workers.setHiringMode(HiringMode.AUTO); publish.run();
        protect(colony, mill, true);
        assertHousing(test, colony, false, "A newly protected producer invalidates cached labor pressure");
        protect(colony, mill, false); publish.run();
        final var debt = mill.createRequest(workers.getFirstCitizen(), new Stack(new ItemStack(Items.DIAMOND), 1, 1), false);
        assertHousing(test, colony, false, "An unfunded native input/delivery request cannot demand another processing worker");
        colony.getRequestManager().updateRequestState(debt, RequestState.CANCELLED); publish.run();

        final var peer = hut(test, colony, ModBlocks.blockHutSawmill, center.east(16), "craftsmanship/carpentry/sawmill", 1);
        final var peerWorkers = peer.getModule(BuildingModules.SAWMILL_WORK);
        peerWorkers.setHiringMode(HiringMode.AUTO); protect(colony, peer, true); publish.run();
        assertHousing(test, colony, true, "An empty protected peer supplies neither labor nor usable capacity");
        protect(colony, peer, false); peerWorkers.setHiringMode(HiringMode.MANUAL); publish.run();
        assertHousing(test, colony, true, "An empty manual peer must not swallow the funded producer's missing labor");
        peerWorkers.setHiringMode(HiringMode.AUTO); publish.run();
        final var home = homes.getFirst();
        home.setBuildingLevel(2); home.onUpgradeComplete(null, 2); colony.getCitizenManager().calculateMaxCitizens();
        assertHousing(test, colony, false, "One native bed covers the one empty automatic service; the same backlog must not count a second worker");
        peerWorkers.setHiringMode(HiringMode.MANUAL); publish.run();
        assertHousing(test, colony, false, "A real spare native bed already covers the producer's next worker");
        final var child = colony.getCitizenManager().createAndRegisterCivilianData(); child.setIsChild(true);
        colony.getCitizenManager().spawnOrCreateCivilian(child, test.getLevel(), List.of(home.getID().east()), true);
        child.setSaturation(20); child.getEntity().orElseThrow().setNoAi(true);
        test.assertTrue(home.getModule(LivingBuildingModule.class).assignCitizen(child), "Could not stage the already existing native child");
        assertHousing(test, colony, false, "The housed child is already future labor");
        child.setIsChild(false);
        assertHousing(test, colony, false, "The same existing idle adult can take the additional job");
        final var fisher = hut(test, colony, ModBlocks.blockHutFisherman, center.south(12), "agriculture/husbandry/fisherman", 1);
        test.assertTrue(fisher.getModule(WorkerBuildingModule.class).assignCitizen(child), "Could not stage the later native employment state");
        publish.run();
        assertHousing(test, colony, true, "A later fully employed native census must still respond to the same unmet processing demand");
        final var configured = MineColonies.getConfig().getServer().maxCitizenPerColony;
        final int previousCap = configured.get();
        try
        {
            configured.set(colony.getCitizenManager().getCurrentCitizenCount());
            assertHousing(test, colony, false, "A funded backlog cannot raise the native population cap");
            final var previousProfile = profileCap(colony, homes.size());
            try
            {
                for (final var existing : homes) { protect(colony, existing, true); }
                test.assertTrue(populationDemand(colony, test.getLevel()) == null,
                  "Full profile-capped homes with protected upgrades cannot commit additional capacity");
                home.setBuildingLevel(3); home.onUpgradeComplete(null, 3); colony.getCitizenManager().calculateMaxCitizens();
                test.assertTrue(populationDemand(colony, test.getLevel()) != null,
                  "A usable existing bed can justify cap research despite the closed construction profile");
                assertHousing(test, colony, false, "The research-only exception cannot bypass the profile to construct another home");
                final var automatic = colony.getSettings().getSetting(BuildingTownHall.AUTO_HOUSING_MODE);
                automatic.trigger();
                try { test.assertTrue(populationDemand(colony, test.getLevel()) == null, "Disabled native automatic housing still suppresses the research labor root"); }
                finally { automatic.trigger(); }
                setting(test, colony, "strategy.enabled", "true");
                setting(test, colony, "strategy.allowHousing", "false");
                try { test.assertTrue(populationDemand(colony, test.getLevel()) == null, "A nondelegated housing policy cannot create a cap-research labor root"); }
                finally { setting(test, colony, "strategy.allowHousing", "true"); }
            }
            finally
            {
                home.setBuildingLevel(2); home.onUpgradeComplete(null, 2); colony.getCitizenManager().calculateMaxCitizens();
                for (final var existing : homes) { protect(colony, existing, false); }
                restoreProfile(colony, previousProfile);
            }
        }
        finally { configured.set(previousCap); }
        final var order = WorkOrderBuilding.create(WorkOrderType.UPGRADE, home);
        colony.getWorkManager().addWorkOrder(order, true);
        assertHousing(test, colony, false, "An admitted native housing project prevents duplicate housing");
        colony.getWorkManager().removeWorkOrder(order);
        publish.run(); assertHousing(test, colony, true, "The one demand remains after removal of the staged pending-order control");
        capacity.invoke(monitor, colony, test.getLevel(), List.of(), 0, Set.of());
        assertHousing(test, colony, false, "A complete observation with no processing backlog withdraws its labor demand");
        test.assertTrue(colony.getCitizenManager().getCurrentCitizenCount() == 6 && colony.getWorkManager().getWorkOrders().isEmpty()
            && crafter.getWorkBuilding() == mill && workers.getFirstCitizen() == crafter,
          "Observation must preserve the staged census, original crafter and native orders without granting construction or citizens");
        setting(test, colony, "growth.enabled", "false");
        com.mojang.logging.LogUtils.getLogger().info("CAPACITY_HOUSING PASS repeated paid pressure, native labor/bed/child/cap, manual/protected peers, input/pending and withdrawn-demand controls; staged census only");
    }

    static void assertNoHousing(final GameTestHelper test, final IColony colony, final String reason) throws Exception
    {
        setting(test, colony, "growth.enabled", "true");
        try { assertHousing(test, colony, false, reason); }
        finally { setting(test, colony, "growth.enabled", "false"); }
    }

    private static void assertHousing(final GameTestHelper test, final IColony colony, final boolean expected, final String reason) throws Exception
    {
        final var observed = goals(test, colony);
        final var housing = observed.stream().filter(goal -> "housing".equals(property(goal, "id"))).toList();
        final boolean action = housing.stream().anyMatch(goal -> !((List<?>) property(goal, "choices")).isEmpty());
        test.assertTrue(action == expected && housing.size() <= 1, reason + ": " + observed);
    }

    private static void protect(final IColony colony, final IBuilding hut, final boolean protectedSite) throws Exception
    {
        method(Class.forName("com.backwards.colonyautopilot.DashboardSiteSettings"), "setBuilding", IColony.class,
          BlockPos.class, ResourceLocation.class, boolean.class).invoke(null, colony, hut.getID(),
            BuiltInRegistries.BLOCK.getKey(hut.getBuildingType().getBuildingBlock()), protectedSite);
    }

    private static String populationDemand(final IColony colony, final ServerLevel level) throws Exception
    {
        return (String) method(Class.forName("com.backwards.colonyautopilot.AdaptiveDevelopment"), "populationResearchDemand",
          IColony.class, ServerLevel.class).invoke(null, colony, level);
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static Object profileCap(final IColony colony, final int cap) throws Exception
    {
        final var type = Class.forName("com.backwards.colonyautopilot.GrowthProfileSettings");
        final var selectionType = Class.forName(type.getName() + "$Selection");
        final var modeType = Class.forName(type.getName() + "$Mode");
        final var overrideType = Class.forName(type.getName() + "$Override");
        final var prior = method(type, "get", IColony.class).invoke(null, colony);
        final var override = overrideType.getDeclaredConstructor(int.class, int.class); override.setAccessible(true);
        final var selection = selectionType.getDeclaredConstructor(modeType, List.class, Map.class); selection.setAccessible(true);
        method(type, "change", IColony.class, selectionType).invoke(null, colony,
          selection.newInstance(Enum.valueOf((Class) modeType, "CUSTOMIZE"), List.of(),
            Map.of(ResourceLocation.parse("minecolonies:blockhutcitizen"), override.newInstance(cap, -1))));
        return prior;
    }

    private static void restoreProfile(final IColony colony, final Object profile) throws Exception
    {
        method(Class.forName("com.backwards.colonyautopilot.GrowthProfileSettings"), "change", IColony.class,
          profile.getClass()).invoke(null, colony, profile);
    }
}
