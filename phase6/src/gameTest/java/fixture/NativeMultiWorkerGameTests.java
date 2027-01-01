// GPL-3.0. This class is loaded only by the headless GameTest run.
package fixture;

import com.backwards.colonyautopilot.ColonySettings;
import com.backwards.colonyautopilot.FarmTeamStaffing;
import com.backwards.colonyautopilot.ForesterTeamStaffing;
import com.backwards.colonyautopilot.GrowthDirector;
import com.backwards.colonyautopilot.NativeMultiWorker;
import com.backwards.colonyautopilot.WorkforceDirector;
import com.ldtteam.structurize.storage.StructurePacks;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.buildings.HiringMode;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.jobs.ModJobs;
import com.minecolonies.api.colony.jobs.registry.JobEntry;
import com.minecolonies.api.colony.requestsystem.manager.IRequestManager;
import com.minecolonies.api.colony.requestsystem.request.IRequest;
import com.minecolonies.api.colony.requestsystem.requestable.crafting.PublicCrafting;
import com.minecolonies.api.colony.requestsystem.requestable.StackList;
import com.minecolonies.api.colony.requestsystem.token.IToken;
import com.minecolonies.api.research.IGlobalResearchTree;
import com.minecolonies.api.tileentities.AbstractTileEntityColonyBuilding;
import com.minecolonies.api.util.constant.TypeConstants;
import com.minecolonies.core.colony.buildings.AbstractBuilding;
import com.minecolonies.core.colony.buildings.modules.BuildingModules;
import com.minecolonies.core.colony.buildings.modules.CourierAssignmentModule;
import com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingFarmer;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingLumberjack;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingTownHall;
import com.minecolonies.core.colony.eventhooks.citizenEvents.CitizenDiedEvent;
import com.minecolonies.core.colony.jobs.JobFarmer;
import com.minecolonies.core.colony.jobs.JobDeliveryman;
import com.minecolonies.core.colony.jobs.AbstractJobCrafter;
import com.minecolonies.core.colony.jobs.JobLumberjack;
import com.minecolonies.core.colony.requestsystem.resolvers.PublicWorkerCraftingProductionResolver;
import com.minecolonies.core.tileentities.TileEntityRack;
import com.mojang.authlib.GameProfile;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.List;
import java.util.UUID;

@GameTestHolder("colonyautopilot_gametest")
@PrefixGameTestTemplate(false)
public final class NativeMultiWorkerGameTests
{
    private static final String PACK = "Caledonia";

    @GameTest(template = "colony", batch = "a3_forester_capacity", timeoutTicks = 400)
    public static void foresterTeamStaffingKeepsNativeJobsAndSavedRoster(final GameTestHelper test)
    {
        if (StructurePacks.getStructurePack(PACK) == null)
        {
            test.runAfterDelay(10, () -> foresterTeamStaffingKeepsNativeJobsAndSavedRoster(test));
            return;
        }

        final var level = test.getLevel();
        final BlockPos center = test.absolutePos(new BlockPos(3, 1, 3));
        final var manager = IColonyManager.getInstance();
        final var owner = FakePlayerFactory.get(level, new GameProfile(UUID.fromString("1850d728-b4a5-463b-ad59-f23bdc75886f"), "ForesterCrewCapacity"));
        owner.setPos(center.getX() + 0.5, center.getY(), center.getZ() + 0.5);
        final var colony = manager.createColony(level, center, owner, "Disposable Forester Team Capacity", PACK);
        test.assertTrue(colony != null, "Could not create the native Forester staffing colony");
        try
        {
            hut(test, colony, ModBlocks.blockHutTownHall, center, "fundamentals/townhall", 2);
            disableAutomaticMoveIn(colony);
            final var forester = (BuildingLumberjack) hut(test, colony, ModBlocks.blockHutLumberjack, center.east(4), "fundamentals/lumberjack", 5);
            final var workers = forester.getModule(BuildingModules.FORESTER_WORK);
            setting(test, colony, "cooperation.enabled", "true");
            setting(test, colony, "cooperation.forestry", "true");
            test.assertTrue(workers.getModuleMax() == 1 && !ForesterTeamStaffing.guardsWork(forester), "Default native Forester gained extra seats");
            setting(test, colony, "cooperation.sameHutForesterTeams", "true");
            final int[] limits = {1, 1, 1, 2, 2, 3};
            for (int tier = 0; tier < limits.length; tier++)
            {
                forester.setBuildingLevel(tier);
                forester.onUpgradeComplete(null, tier);
                test.assertTrue(workers.getModuleMax() == limits[tier], "Wrong native Forester team ceiling at level " + tier);
            }
            test.assertTrue(ForesterTeamStaffing.capacity(workers, 4, false) == 4, "A higher native staffing limit was overwritten");
            forester.setBuildingLevel(3);
            forester.onUpgradeComplete(null, 3);
            final var first = citizen(test, colony, forester.getID());
            final var second = citizen(test, colony, forester.getID());
            final var third = citizen(test, colony, forester.getID());
            workers.setHiringMode(HiringMode.AUTO);
            test.assertTrue(workers.assignCitizen(first), "Primary native Forester assignment failed");
            setting(test, colony, "workforce.additionalWorkers", "2");
            workers.onColonyTick(colony);
            test.assertTrue(workers.getAssignedCitizen().equals(List.of(first)) && !NativeMultiWorker.canFillAdditional(forester, workers, 2),
              "Automatic hiring admitted an unevaluated extra Forester seat");
            workers.setHiringMode(HiringMode.MANUAL);
            test.assertTrue(workers.assignCitizen(second) && !workers.assignCitizen(third) && !workers.assignCitizen(first),
              "Native staffing exceeded Forester capacity or accepted a duplicate citizen");
            test.assertTrue(first.getWorkBuilding() == forester && second.getWorkBuilding() == forester && first.getJob() != second.getJob(),
              "Forester team members do not have individual native jobs");
            verifyNativeCraftingOwner(test, colony, forester, ModJobs.lumberjack.get(), (JobLumberjack) first.getJob(), (JobLumberjack) second.getJob());

            final var saved = new CompoundTag();
            workers.serializeNBT(level.registryAccess(), saved);
            setting(test, colony, "cooperation.foresterTeamLevel3", "1");
            test.assertTrue(workers.getModuleMax() == 1 && workers.getAssignedCitizen().size() == 2,
              "Lowering the ceiling removed an incumbent Forester");
            workers.removeCitizen(second);
            test.assertTrue(!workers.assignCitizen(third), "Native hiring admitted a new Forester above the lowered ceiling");
            setting(test, colony, "cooperation.sameHutForesterTeams", "false");
            workers.deserializeNBT(level.registryAccess(), saved);
            test.assertTrue(workers.getAssignedCitizen().equals(List.of(first, second)) && second.getWorkBuilding() == forester
              && workers.isFull() && ForesterTeamStaffing.guardsWork(forester) && ForesterTeamStaffing.workingLimit(forester) == 1,
              "Restoring saved Forester staff with the feature disabled lost a worker or re-enabled extra work");
            test.succeed();
        }
        finally
        {
            manager.deleteColonyByWorld(colony.getID(), false, level);
        }
    }

    @GameTest(template = "colony", batch = "a3_farm_capacity", timeoutTicks = 400)
    public static void farmTeamStaffingKeepsNativeJobsAndSavedRoster(final GameTestHelper test)
    {
        if (StructurePacks.getStructurePack(PACK) == null)
        {
            test.runAfterDelay(10, () -> farmTeamStaffingKeepsNativeJobsAndSavedRoster(test));
            return;
        }

        final var level = test.getLevel();
        final BlockPos center = test.absolutePos(new BlockPos(3, 1, 3));
        final var manager = IColonyManager.getInstance();
        final var owner = FakePlayerFactory.get(level, new GameProfile(UUID.fromString("81c55fc1-de22-4fa3-a4b2-f329e58219aa"), "FarmCrewCapacity"));
        owner.setPos(center.getX() + 0.5, center.getY(), center.getZ() + 0.5);
        final var colony = manager.createColony(level, center, owner, "Disposable Farm Team Capacity", PACK);
        test.assertTrue(colony != null, "Could not create the native Farm staffing colony");
        try
        {
            hut(test, colony, ModBlocks.blockHutTownHall, center, "fundamentals/townhall", 2);
            disableAutomaticMoveIn(colony);
            final var farm = (BuildingFarmer) hut(test, colony, ModBlocks.blockHutFarmer, center.east(4), "agriculture/horticulture/farmer", 5);
            final var workers = farm.getModule(BuildingModules.FARMER_CRAFT);
            setting(test, colony, "cooperation.enabled", "true");
            test.assertTrue(workers.getModuleMax() == 1 && !FarmTeamStaffing.guardsWork(farm), "Default native Farm gained extra seats");
            setting(test, colony, "cooperation.sameHutFarmTeams", "true");
            final int[] limits = {1, 1, 2, 2, 3, 4};
            for (int tier = 0; tier < limits.length; tier++)
            {
                farm.setBuildingLevel(tier);
                farm.onUpgradeComplete(null, tier);
                test.assertTrue(workers.getModuleMax() == limits[tier], "Wrong native Farm team ceiling at level " + tier);
            }
            farm.setBuildingLevel(2);
            farm.onUpgradeComplete(null, 2);
            final var first = citizen(test, colony, farm.getID());
            final var second = citizen(test, colony, farm.getID());
            final var third = citizen(test, colony, farm.getID());
            workers.setHiringMode(HiringMode.AUTO);
            test.assertTrue(workers.assignCitizen(first), "Primary native Farmer assignment failed");
            workers.onColonyTick(colony);
            test.assertTrue(workers.getAssignedCitizen().equals(List.of(first)), "Native hiring used an optional Farm seat");
            test.assertTrue(NativeMultiWorker.extraSlots(farm, workers, 5) == 1 && !NativeMultiWorker.canFillAdditional(farm, workers, 1),
              "Automatic extra staffing accepted a Farm with no verified fields");
            workers.setHiringMode(HiringMode.MANUAL);
            test.assertTrue(workers.assignCitizen(second) && !workers.assignCitizen(third) && !workers.assignCitizen(first),
              "Native staffing exceeded Farm capacity or accepted a duplicate citizen");
            test.assertTrue(first.getWorkBuilding() == farm && second.getWorkBuilding() == farm && first.getJob() != second.getJob(),
              "Farm team members do not have individual native jobs");
            verifyNativeCraftingOwner(test, colony, farm, ModJobs.farmer.get(), (JobFarmer) first.getJob(), (JobFarmer) second.getJob());

            final var saved = new CompoundTag();
            workers.serializeNBT(level.registryAccess(), saved);
            setting(test, colony, "cooperation.farmTeamLevel2", "1");
            test.assertTrue(workers.getModuleMax() == 1 && workers.getAssignedCitizen().size() == 2,
              "Lowering the ceiling removed an incumbent Farmer");
            workers.removeCitizen(second);
            test.assertTrue(!workers.assignCitizen(third), "Native hiring admitted a new citizen above the lowered ceiling");
            setting(test, colony, "cooperation.sameHutFarmTeams", "false");
            workers.deserializeNBT(level.registryAccess(), saved);
            test.assertTrue(workers.getAssignedCitizen().equals(List.of(first, second)) && second.getWorkBuilding() == farm
              && workers.isFull() && FarmTeamStaffing.guardsWork(farm) && FarmTeamStaffing.workingLimit(farm) == 1,
              "Restoring saved Farm staff with the feature disabled lost a worker or re-enabled extra field work");
            test.succeed();
        }
        finally
        {
            manager.deleteColonyByWorld(colony.getID(), false, level);
        }
    }

    private static void verifyNativeCraftingOwner(final GameTestHelper test, final IColony colony, final AbstractBuilding building,
      final JobEntry job, final AbstractJobCrafter<?, ?> primary, final AbstractJobCrafter<?, ?> helper)
    {
        final var manager = colony.getRequestManager();
        final IToken<?> recipe = manager.getFactoryController().getNewInstance(TypeConstants.ITOKEN);
        final IToken<?> first = manager.createRequest(building.getRequester(), new PublicCrafting(new ItemStack(Items.WHEAT), 1, recipe));
        final IToken<?> second = manager.createRequest(building.getRequester(), new PublicCrafting(new ItemStack(Items.CARROT), 1, recipe));
        final IToken<?> resolverId = manager.getFactoryController().getNewInstance(TypeConstants.ITOKEN);
        final var resolver = new PublicWorkerCraftingProductionResolver(building.getRequester().getLocation(), resolverId, job);
        primary.onTaskBeingScheduled(first);
        try
        {
            // Exercise the native assignment callback with an existing primary backlog. Vanilla would route the next token to the helper.
            final var method = PublicWorkerCraftingProductionResolver.class.getDeclaredMethod("onAssignedToThisResolverForBuilding",
              IRequestManager.class, IRequest.class, boolean.class, AbstractBuilding.class);
            method.setAccessible(true);
            method.invoke(resolver, manager, manager.getRequestForToken(second), false, building);
            test.assertTrue(primary.getAssignedTasks().contains(second) && !helper.getAssignedTasks().contains(second),
              "A new native crafting request was routed to an additional gathering worker");
        }
        catch (final ReflectiveOperationException failure)
        {
            throw new IllegalStateException("Could not exercise native workplace crafting assignment", failure);
        }
        finally
        {
            primary.onTaskDeletion(first);
            primary.onTaskDeletion(second);
        }
    }

    @GameTest(template = "colony", batch = "a2_builder_capacity", timeoutTicks = 400)
    public static void nativeBuilderCrewLimitsPreserveSavedAssignments(final GameTestHelper test)
    {
        if (StructurePacks.getStructurePack(PACK) == null)
        {
            test.runAfterDelay(10, () -> nativeBuilderCrewLimitsPreserveSavedAssignments(test));
            return;
        }

        final var level = test.getLevel();
        final BlockPos center = test.absolutePos(new BlockPos(3, 1, 3));
        final var manager = IColonyManager.getInstance();
        final var owner = FakePlayerFactory.get(level, new GameProfile(UUID.fromString("604d35f8-c8d5-440e-936d-d2b665157fe2"), "BuilderCrewCapacity"));
        owner.setPos(center.getX() + 0.5, center.getY(), center.getZ() + 0.5);
        final var colony = manager.createColony(level, center, owner, "Disposable Builder Crew Capacity", PACK);
        test.assertTrue(colony != null, "Could not create the native Builder capacity colony");
        try
        {
            hut(test, colony, ModBlocks.blockHutTownHall, center, "fundamentals/townhall", 2);
            disableAutomaticMoveIn(colony);
            final var hut = hut(test, colony, ModBlocks.blockHutBuilder, center.east(4), "fundamentals/builder", 0);
            final var workers = hut.getModule(WorkerBuildingModule.class);
            test.assertTrue(workers.getModuleMax() == 1, "Default native bootstrap capacity changed");
            setting(test, colony, "cooperation.enabled", "true");
            setting(test, colony, "cooperation.sharedSchematic", "true");
            setting(test, colony, "cooperation.sameHutBuilderCrews", "true");
            test.assertTrue(workers.getModuleMax() == 1, "Unbuilt bootstrap gained extra seats");
            final int[] ceilings = {1, 2, 3, 4, 6, 8};
            for (int tier = 1; tier < ceilings.length; tier++)
            {
                hut.setBuildingLevel(tier);
                hut.onUpgradeComplete(null, tier);
                test.assertTrue(workers.getModuleMax() == ceilings[tier], "Wrong native crew ceiling at level " + tier);
            }
            hut.setBuildingLevel(2);
            hut.onUpgradeComplete(null, 2);
            final var first = citizen(test, colony, hut.getID());
            final var second = citizen(test, colony, hut.getID());
            final var third = citizen(test, colony, hut.getID());
            final var fourth = citizen(test, colony, hut.getID());
            workers.setHiringMode(HiringMode.AUTO);
            test.assertTrue(workers.assignCitizen(first), "Native primary assignment failed");
            workers.onColonyTick(colony);
            test.assertTrue(workers.getAssignedCitizen().equals(List.of(first)), "Extra seats triggered automatic hiring without workforce opt-in");
            workers.setHiringMode(HiringMode.MANUAL);
            test.assertTrue(workers.assignCitizen(second) && workers.assignCitizen(third) && !workers.assignCitizen(fourth)
              && !workers.assignCitizen(first), "Native staffing exceeded its cap or duplicated a worker");
            test.assertTrue(first.getJob() != second.getJob() && second.getJob() != third.getJob()
              && third.getWorkBuilding() == hut, "Crew members do not have independent native jobs at the same hut");

            final var saved = new CompoundTag();
            workers.serializeNBT(level.registryAccess(), saved);
            setting(test, colony, "cooperation.builderCrewLevel2", "1");
            test.assertTrue(workers.getModuleMax() == 1 && workers.getAssignedCitizen().size() == 3,
              "Lowering the ceiling removed residents");
            workers.removeCitizen(second);
            workers.removeCitizen(third);
            test.assertTrue(!workers.assignCitizen(fourth), "A new worker exceeded the lowered capacity");
            workers.deserializeNBT(level.registryAccess(), saved);
            test.assertTrue(workers.getAssignedCitizen().equals(List.of(first, second, third)) && third.getWorkBuilding() == hut && workers.isFull(),
              "Loading the saved native resident array lost a crew member or opened an extra seat");
            test.succeed();
        }
        finally
        {
            manager.deleteColonyByWorld(colony.getID(), false, level);
        }
    }

    @GameTest(template = "colony", batch = "colony_native_multiworker", timeoutTicks = 400)
    public static void staffedUniversityAdvancesTwoNativeProjects(final GameTestHelper test)
    {
        if (StructurePacks.getStructurePack(PACK) == null)
        {
            test.runAfterDelay(10, () -> staffedUniversityAdvancesTwoNativeProjects(test));
            return;
        }

        final var level = test.getLevel();
        final BlockPos center = test.absolutePos(new BlockPos(3, 1, 3));
        final var manager = IColonyManager.getInstance();
        final var owner = FakePlayerFactory.get(level, new GameProfile(UUID.fromString("7299d180-6e8e-4eb2-9dd6-b3f14df337af"), "WorkforceFixture"));
        owner.setPos(center.getX() + 0.5, center.getY(), center.getZ() + 0.5);
        final var colony = manager.createColony(level, center, owner, "Headless Native Workforce", PACK);
        try
        {
            test.assertTrue(colony != null, "Could not create a native colony");
            hut(test, colony, ModBlocks.blockHutTownHall, center, "fundamentals/townhall", 2);
            final IBuilding university = hut(test, colony, ModBlocks.blockHutUniversity, center.south(4), "education/university", 1);
            final IBuilding builder = hut(test, colony, ModBlocks.blockHutBuilder, center.east(4), "fundamentals/builder", 2);
            final var researchers = university.getModuleMatching(WorkerBuildingModule.class, mod -> mod.getJobEntry() == ModJobs.researcher.get());
            final var builders = builder.getModule(WorkerBuildingModule.class);
            test.assertTrue(builders.getModuleMax() == 1 && NativeMultiWorker.extraSlots(builder, builders, 5) == 0,
              "A level-two Builder's Hut gained extra staffing");
            test.assertTrue(NativeMultiWorker.extraSlots(university, researchers, 5) == 0, "A level-one University gained extra staffing");

            university.setBuildingLevel(2);
            university.onUpgradeComplete(null, 2);
            researchers.setHiringMode(HiringMode.AUTO);
            test.assertTrue(researchers.getModuleMax() == 2 && NativeMultiWorker.extraSlots(university, researchers, 5) == 1,
              "The planner did not honor the native University capacity");
            test.assertTrue(!NativeMultiWorker.canFillAdditional(university, researchers, 1), "Extra assignment preceded the primary researcher");
            final ICitizenData first = citizen(test, colony, university.getID());
            test.assertTrue(researchers.assignCitizen(first), "Primary native researcher assignment failed");
            test.assertTrue(NativeMultiWorker.canFillAdditional(university, researchers, 1)
              && !NativeMultiWorker.canFillAdditional(university, researchers, 0), "Extra staffing did not honor opt-in");
            researchers.setHiringMode(HiringMode.MANUAL);
            test.assertTrue(!NativeMultiWorker.canFillAdditional(university, researchers, 1), "Manual hiring allowed automatic staffing");

            // Seed two already-running native projects to isolate the effect of actual researcher assignments on progression.
            final var researchTree = colony.getResearchManager().getResearchTree();
            final var global = IGlobalResearchTree.getInstance();
            final ResourceLocation branch = ResourceLocation.parse("minecolonies:technology");
            final ResourceLocation woodwork = ResourceLocation.parse("minecolonies:technology/woodwork");
            final ResourceLocation hot = ResourceLocation.parse("minecolonies:technology/hot");
            global.getResearch(branch, woodwork).startResearch(researchTree);
            global.getResearch(branch, hot).startResearch(researchTree);
            final var firstProject = researchTree.getResearch(branch, woodwork);
            final var secondProject = researchTree.getResearch(branch, hot);
            final int firstBefore = firstProject.getProgress();
            final int secondBefore = secondProject.getProgress();
            university.onColonyTick(colony);
            final int firstAfter = firstProject.getProgress();
            final int secondAfter = secondProject.getProgress();
            test.assertTrue((firstAfter > firstBefore) != (secondAfter > secondBefore), "One researcher did not advance exactly one project");

            final ICitizenData second = citizen(test, colony, university.getID());
            researchers.setHiringMode(HiringMode.AUTO);
            test.assertTrue(NativeMultiWorker.canFillAdditional(university, researchers, 1) && researchers.assignCitizen(second),
              "Second native researcher assignment failed");
            test.assertTrue(first.getWorkBuilding() == university && second.getWorkBuilding() == university
              && first.getJob() != null && second.getJob() != null && first.getJob() != second.getJob(), "Native jobs were not independent");
            test.assertTrue(!researchers.assignCitizen(first) && researchers.getAssignedCitizen().size() == 2,
              "Duplicate assignment changed native occupancy");
            final ICitizenData third = citizen(test, colony, university.getID());
            test.assertTrue(!NativeMultiWorker.canFillAdditional(university, researchers, 5) && !researchers.assignCitizen(third)
              && third.getJob() == null, "A third researcher exceeded the native capacity");
            university.onColonyTick(colony);
            test.assertTrue(firstProject.getProgress() > firstAfter && secondProject.getProgress() > secondAfter,
              "Two native researchers did not advance two projects in the same colony tick");
            test.succeed();
        }
        finally
        {
            if (colony != null)
            {
                manager.deleteColonyByWorld(colony.getID(), false, level);
            }
        }
    }

    @GameTest(template = "colony", batch = "colony_workforce_staffing", timeoutTicks = 550)
    public static void managedStaffingRanksCitizensAndKeepsTheAdultReserve(final GameTestHelper test)
    {
        if (StructurePacks.getStructurePack(PACK) == null)
        {
            test.runAfterDelay(10, () -> managedStaffingRanksCitizensAndKeepsTheAdultReserve(test));
            return;
        }

        final var level = test.getLevel();
        final BlockPos center = test.absolutePos(new BlockPos(3, 1, 3));
        final var manager = IColonyManager.getInstance();
        final var owner = FakePlayerFactory.get(level, new GameProfile(UUID.fromString("a959151a-da7b-48a0-8525-cd98b431dc8c"), "HiringFixture"));
        owner.setPos(center.getX() + 0.5, center.getY(), center.getZ() + 0.5);
        final var colony = manager.createColony(level, center, owner, "Headless Workforce Decisions", PACK);
        test.assertTrue(colony != null, "Could not create the workforce colony");
        hut(test, colony, ModBlocks.blockHutTownHall, center, "fundamentals/townhall", 2);
        disableAutomaticMoveIn(colony);
        final IBuilding university = hut(test, colony, ModBlocks.blockHutUniversity, center.south(4), "education/university", 3);
        final var researchers = university.getModuleMatching(WorkerBuildingModule.class, mod -> mod.getJobEntry() == ModJobs.researcher.get());
        setting(test, colony, "workforce.enabled", "true");
        setting(test, colony, "workforce.reviewTicks", "100");
        setting(test, colony, "workforce.additionalWorkers", "1");
        setting(test, colony, "workforce.reserve", "1");

        // Create the poorly matched candidate first so native first-available hiring would select the wrong citizen.
        final ICitizenData junior = citizen(test, colony, university.getID());
        final ICitizenData senior = citizen(test, colony, university.getID());
        junior.setSaturation(20);
        senior.setSaturation(20);
        junior.getCitizenSkillHandler().incrementLevel(researchers.getPrimarySkill(), -98);
        junior.getCitizenSkillHandler().incrementLevel(researchers.getPrimarySkill(), 2);
        junior.getCitizenSkillHandler().incrementLevel(researchers.getSecondarySkill(), -98);
        senior.getCitizenSkillHandler().incrementLevel(researchers.getPrimarySkill(), 98);
        senior.getCitizenSkillHandler().incrementLevel(researchers.getSecondarySkill(), 98);
        researchers.setHiringMode(HiringMode.LOCKED);
        researchers.onColonyTick(colony);
        test.assertTrue(researchers.getAssignedCitizen().isEmpty(), "Native locked hiring accepted a citizen");
        researchers.setHiringMode(HiringMode.AUTO);
        researchers.onColonyTick(colony);
        test.assertTrue(researchers.getAssignedCitizen().isEmpty(), "Native automatic hiring raced the enabled Autopilot review");

        final ICitizenData underqualified = citizen(test, colony, university.getID());
        underqualified.setSaturation(20);
        underqualified.getCitizenSkillHandler().incrementLevel(researchers.getPrimarySkill(), -98);
        underqualified.getCitizenSkillHandler().incrementLevel(researchers.getSecondarySkill(), 98);
        setting(test, colony, "workforce.reserve", "2");
        test.runAfterDelay(220, () -> {
            try
            {
                test.assertTrue(senior.getWorkBuilding() == university && junior.getJob() == null
                  && underqualified.getJob() == null && researchers.getAssignedCitizen().size() == 1,
                  "Managed staffing missed the better candidate or spent the adult reserve");
                researchers.onColonyTick(colony);
                test.assertTrue(junior.getJob() == null, "Native hiring took the reserve adult from an opted-in extra slot");
                setting(test, colony, "workforce.reserve", "0");
            }
            catch (final RuntimeException failure)
            {
                manager.deleteColonyByWorld(colony.getID(), false, level);
                throw failure;
            }
            test.runAfterDelay(220, () -> {
                try
                {
                    test.assertTrue(junior.getWorkBuilding() == university && underqualified.getJob() == null
                      && researchers.getAssignedCitizen().size() == 2,
                      "The managed extra slot ignored the Knowledge qualification after the reserve was released");
                    test.assertTrue(!researchers.isFull() && NativeMultiWorker.extraSlots(university, researchers, 1) == 1,
                      "The staffing cap changed the native three-slot capacity");
                    researchers.onColonyTick(colony);
                    test.assertTrue(underqualified.getJob() == null && researchers.getAssignedCitizen().size() == 2,
                      "Native automatic hiring exceeded the opt-in staffing cap");
                    setting(test, colony, "workforce.additionalWorkers", "0");
                    researchers.onColonyTick(colony);
                    test.assertTrue(researchers.getAssignedCitizen().size() == 3 && underqualified.getWorkBuilding() == university,
                      "Disabling extra staffing did not return the vacancy to native automatic hiring");
                    test.succeed();
                }
                finally
                {
                    manager.deleteColonyByWorld(colony.getID(), false, level);
                }
            });
        });
    }

    @GameTest(template = "colony", batch = "a3_courier_admission", timeoutTicks = 400)
    public static void automaticCourierRequiresIndependentNativeWorkAndAdultReserve(final GameTestHelper test)
    {
        if (StructurePacks.getStructurePack(PACK) == null)
        {
            test.runAfterDelay(10, () -> automaticCourierRequiresIndependentNativeWorkAndAdultReserve(test));
            return;
        }

        final var level = test.getLevel();
        final BlockPos center = test.absolutePos(new BlockPos(6, 2, 6));
        final var manager = IColonyManager.getInstance();
        final var owner = FakePlayerFactory.get(level, new GameProfile(UUID.fromString("311c5a25-573f-4020-b6ab-71eba09b1e3f"), "CourierHireTest"));
        owner.setPos(center.getX() + 0.5, center.getY(), center.getZ() + 0.5);
        final var colony = manager.createColony(level, center, owner, "Disposable Courier Staffing", PACK);
        test.assertTrue(colony != null, "Could not create the Courier staffing colony");
        try
        {
            for (final String key : List.of("cooperation.enabled", "cooperation.sameHutCourierTeams", "workforce.enabled"))
            {
                setting(test, colony, key, "true");
            }
            for (final String key : List.of("growth.enabled", "autoupgrade.enabled", "providence.enabled", "research.autoResearch"))
            {
                setting(test, colony, key, "false");
            }
            setting(test, colony, "workforce.reviewTicks", "100");
            setting(test, colony, "workforce.additionalWorkers", "1");
            setting(test, colony, "workforce.reserve", "2");
            for (final BlockPos floor : BlockPos.betweenClosed(center.offset(-8, -1, -8), center.offset(8, -1, 8)))
            {
                level.setBlockAndUpdate(floor, Blocks.STONE.defaultBlockState());
                level.setBlockAndUpdate(floor.above(), Blocks.AIR.defaultBlockState());
                level.setBlockAndUpdate(floor.above(2), Blocks.AIR.defaultBlockState());
            }
            final var hall = hut(test, colony, ModBlocks.blockHutTownHall, center, "fundamentals/townhall", 2);
            disableAutomaticMoveIn(colony);
            final var warehouse = hut(test, colony, ModBlocks.blockHutWareHouse, center.east(5), "craftsmanship/storage/warehouse", 1);
            final var university = hut(test, colony, ModBlocks.blockHutUniversity, center.west(5).south(3), "education/university", 1);
            final var courierHut = hut(test, colony, ModBlocks.blockHutDeliveryman, center.south(5), "craftsmanship/storage/deliveryman", 3);
            university.getModule(WorkerBuildingModule.class).setHiringMode(HiringMode.LOCKED);
            final var workers = courierHut.getModule(BuildingModules.COURIER_WORK);
            final var links = warehouse.getModule(CourierAssignmentModule.class);
            workers.setHiringMode(HiringMode.AUTO);
            links.setHiringMode(HiringMode.AUTO);
            final var primary = citizen(test, colony, courierHut.getID());
            final var recruit = citizen(test, colony, courierHut.getID().west());
            final var reserve = citizen(test, colony, courierHut.getID().east());
            for (final var citizen : List.of(primary, recruit, reserve))
            {
                citizen.setIsChild(false);
                citizen.setSaturation(ICitizenData.MAX_SATURATION);
            }
            recruit.getCitizenSkillHandler().incrementLevel(workers.getPrimarySkill(), 98);
            reserve.getCitizenSkillHandler().incrementLevel(workers.getPrimarySkill(), -98);
            test.assertTrue(workers.assignCitizen(primary) && links.assignCitizen(primary), "Could not connect the primary native Courier");
            final var source = courierRack(test, warehouse).getInventory();
            courierRack(test, hall);
            courierRack(test, university);
            test.assertTrue(source.insertItem(0, new ItemStack(Items.COBBLESTONE, 3), false).isEmpty()
              && source.insertItem(1, new ItemStack(Items.OAK_PLANKS, 5), false).isEmpty(), "Could not stock the native Warehouse");
            hall.createRequest(new StackList(List.of(new ItemStack(Items.COBBLESTONE)), "Courier staff Hall", 3), false);
            final var primaryJob = (JobDeliveryman) primary.getJob();
            setting(test, colony, "cooperation.autoCourierTeams", "true");
            test.assertTrue(!NativeMultiWorker.canFillAdditional(courierHut, workers, 1), "A queue with a free Courier permitted another hire");
            final var primaryOrder = primaryJob.getCurrentTask();
            test.assertTrue(primaryOrder != null && !NativeMultiWorker.canFillAdditional(courierHut, workers, 1),
              "An active delivery without a second destination permitted another hire");
            university.createRequest(new StackList(List.of(new ItemStack(Items.OAK_PLANKS)), "Courier staff University", 5), false);
            final var queue = warehouse.getModule(BuildingModules.WAREHOUSE_REQUEST_QUEUE).getMutableRequestList();
            test.assertTrue(queue.size() == 1, "Expected a separate pending native delivery");
            final var pendingOrder = queue.getFirst();
            links.setHiringMode(HiringMode.LOCKED);
            test.assertTrue(!NativeMultiWorker.canFillAdditional(courierHut, workers, 1), "Locked native Warehouse hiring was overridden");
            links.setHiringMode(HiringMode.AUTO);
            final var cargo = source.extractItem(1, 5, false);
            test.assertTrue(!NativeMultiWorker.canFillAdditional(courierHut, workers, 1), "Unstocked queued work justified an extra hire");
            test.assertTrue(source.insertItem(1, cargo, false).isEmpty(), "Could not restock the native delivery");
            for (final var direction : Direction.Plane.HORIZONTAL)
            {
                final var entrance = university.getID().relative(direction);
                level.setBlockAndUpdate(entrance.above(), Blocks.STONE.defaultBlockState());
            }
            test.assertTrue(!NativeMultiWorker.canFillAdditional(courierHut, workers, 1), "An unreachable endpoint justified an extra hire");
            for (final var direction : Direction.Plane.HORIZONTAL)
            {
                level.setBlockAndUpdate(university.getID().relative(direction).above(), Blocks.AIR.defaultBlockState());
            }
            setting(test, colony, "cooperation.autoCourierTeams", "false");
            test.assertTrue(!NativeMultiWorker.canFillAdditional(courierHut, workers, 1), "An automatic extra seat ignored its opt-in");
            setting(test, colony, "cooperation.autoCourierTeams", "true");
            test.assertTrue(NativeMultiWorker.canFillAdditional(courierHut, workers, 1)
              && primaryJob.getTaskQueue().equals(List.of(primaryOrder.getId())) && queue.equals(List.of(pendingOrder)),
              "Staffing failed to read a stocked, reachable second delivery without claiming it");
            // Compare the same live request state before and after releasing the reserve in two production reviews.
            final var workforce = registeredWorkforce();
            final var review = WorkforceDirector.class.getDeclaredMethod("review", IColony.class, ServerLevel.class, long.class);
            review.setAccessible(true);
            review.invoke(workforce, colony, level, level.getGameTime());
            test.assertTrue(workers.getAssignedCitizen().equals(List.of(primary)) && recruit.getJob() == null
              && reserve.getJob() == null && queue.equals(List.of(pendingOrder)), "The workforce review spent the adult reserve or changed request custody");
            setting(test, colony, "workforce.reserve", "1");
            review.invoke(workforce, colony, level, level.getGameTime());
            final var status = WorkforceDirector.class.getDeclaredMethod("status", IColony.class);
            status.setAccessible(true);
            test.assertTrue(workers.getAssignedCitizen().containsAll(List.of(primary, recruit)) && workers.getAssignedCitizen().size() == 2
              && links.getAssignedCitizen().size() == 2 && recruit.getJob() instanceof JobDeliveryman second
              && second.findWareHouse() == warehouse && reserve.getJob() == null,
              "Workforce did not appoint and link only the qualified spare adult. " + status.invoke(workforce, colony));
            final var secondOrder = ((JobDeliveryman) recruit.getJob()).getCurrentTask();
            test.assertTrue(secondOrder != null && secondOrder.getId().equals(pendingOrder)
              && primaryJob.getTaskQueue().equals(List.of(primaryOrder.getId())), "Additional staffing did not preserve independent native deliveries");
            test.succeed();
        }
        catch (final ReflectiveOperationException failure)
        {
            throw new IllegalStateException("Could not run the registered workforce review", failure);
        }
        finally
        {
            manager.deleteColonyByWorld(colony.getID(), false, level);
        }
    }

    private static WorkforceDirector registeredWorkforce() throws ReflectiveOperationException
    {
        final var active = GrowthDirector.class.getDeclaredMethod("active");
        active.setAccessible(true);
        final var planning = GrowthDirector.class.getDeclaredMethod("colonyPlanning");
        planning.setAccessible(true);
        final var planner = planning.invoke(active.invoke(null));
        final var workforce = planner.getClass().getDeclaredField("workforce");
        workforce.setAccessible(true);
        return (WorkforceDirector) workforce.get(planner);
    }

    private static TileEntityRack courierRack(final GameTestHelper test, final IBuilding building)
    {
        final var level = test.getLevel();
        final var position = building.getID().north();
        level.setBlockAndUpdate(position, ModBlocks.blockRack.defaultBlockState());
        building.registerBlockPosition(level.getBlockState(position), position, level);
        return (TileEntityRack) level.getBlockEntity(position);
    }

    @GameTest(template = "colony", batch = "colony_workforce_replacement", timeoutTicks = 350)
    public static void essentialReplacementHonorsWorkforceProtection(final GameTestHelper test)
    {
        if (StructurePacks.getStructurePack(PACK) == null)
        {
            test.runAfterDelay(10, () -> essentialReplacementHonorsWorkforceProtection(test));
            return;
        }

        final var level = test.getLevel();
        final BlockPos center = test.absolutePos(new BlockPos(3, 1, 3));
        final var manager = IColonyManager.getInstance();
        final var owner = FakePlayerFactory.get(level, new GameProfile(UUID.fromString("32ec8197-dc7e-4de6-b2f9-9bd8381fe571"), "ReplaceFixture"));
        owner.setPos(center.getX() + 0.5, center.getY(), center.getZ() + 0.5);
        final var colony = manager.createColony(level, center, owner, "Headless Workforce Replacement", PACK);
        test.assertTrue(colony != null, "Could not create the replacement colony");
        hut(test, colony, ModBlocks.blockHutTownHall, center, "fundamentals/townhall", 2);
        disableAutomaticMoveIn(colony);
        final IBuilding builder = hut(test, colony, ModBlocks.blockHutBuilder, center.east(4), "fundamentals/builder", 1);
        final var builders = builder.getModule(WorkerBuildingModule.class);
        builders.setHiringMode(HiringMode.AUTO);
        setting(test, colony, "workforce.enabled", "true");
        setting(test, colony, "workforce.reviewTicks", "100");

        final ICitizenData incumbent = citizen(test, colony, builder.getID());
        final ICitizenData protectedCandidate = citizen(test, colony, builder.getID());
        final ICitizenData available = citizen(test, colony, builder.getID());
        test.assertTrue(builders.assignCitizen(incumbent), "Could not assign the original native Builder");
        protectedCandidate.setSaturation(20);
        available.setSaturation(20);
        protectedCandidate.getCitizenSkillHandler().incrementLevel(builders.getPrimarySkill(), 98);
        protectedCandidate.getCitizenSkillHandler().incrementLevel(builders.getSecondarySkill(), 98);
        available.getCitizenSkillHandler().incrementLevel(builders.getPrimarySkill(), -98);
        available.getCitizenSkillHandler().incrementLevel(builders.getSecondarySkill(), -98);

        final var server = level.getServer();
        try
        {
            final int result = server.getCommands().getDispatcher().execute(
              "colonyautopilot workforce protect " + protectedCandidate.getId() + " " + colony.getID(), server.createCommandSourceStack());
            test.assertTrue(result == 1, "The registered workforce protection command did not succeed");
        }
        catch (final CommandSyntaxException failure)
        {
            throw new IllegalStateException("Could not invoke workforce protection", failure);
        }

        final var incumbentEntity = incumbent.getEntity().orElseThrow();
        // MineColonies caps each hit at 20% of maximum health, even for genericKill damage.
        incumbentEntity.setHealth(1.0f);
        test.assertTrue(incumbentEntity.hurt(level.damageSources().genericKill(), incumbentEntity.getMaxHealth()) && !incumbentEntity.isAlive(),
          "The native Builder did not die from Minecraft damage");
        test.assertTrue(colony.getCitizenManager().getCivilian(incumbent.getId()) == null && builders.getAssignedCitizen().isEmpty(),
          "Native death did not remove the citizen and vacate the essential Builder slot");
        test.assertTrue(colony.getEventDescriptionManager().getEventDescriptions().stream().anyMatch(event ->
            event instanceof CitizenDiedEvent death && incumbent.getName().equals(death.getCitizenName())),
          "MineColonies did not record the native Builder death");
        test.runAfterDelay(220, () -> {
            try
            {
                test.assertTrue(available.getWorkBuilding() == builder && builders.getAssignedCitizen().equals(List.of(available))
                  && protectedCandidate.getJob() == null, "The essential vacancy did not fill with the unprotected citizen");
                test.succeed();
            }
            finally
            {
                manager.deleteColonyByWorld(colony.getID(), false, level);
            }
        });
    }

    private static void disableAutomaticMoveIn(final IColony colony)
    {
        final var setting = colony.getSettings().getSetting(BuildingTownHall.MOVE_IN);
        if (setting.getValue())
        {
            setting.trigger();
        }
    }

    private static void setting(final GameTestHelper test, final IColony colony, final String key, final String value)
    {
        test.assertTrue(ColonySettings.set(colony, ColonySettings.key(key), value, "GameTest", false) == null,
          "Could not set " + key);
    }

    private static IBuilding hut(final GameTestHelper test, final IColony colony, final Block block, final BlockPos pos,
      final String stylePath, final int level)
    {
        final var world = test.getLevel();
        world.setBlockAndUpdate(pos.below(), Blocks.STONE.defaultBlockState());
        world.setBlockAndUpdate(pos, block.defaultBlockState());
        final var tile = (AbstractTileEntityColonyBuilding) world.getBlockEntity(pos);
        tile.setStructurePack(StructurePacks.getStructurePack(PACK));
        tile.setBlueprintPath(stylePath + "1.blueprint");
        final IBuilding building = colony.getServerBuildingManager().addNewBuilding(tile, world);
        test.assertTrue(building != null, "Could not register " + stylePath);
        building.setBuildingLevel(level);
        building.onUpgradeComplete(null, level);
        return building;
    }

    private static ICitizenData citizen(final GameTestHelper test, final IColony colony, final BlockPos workplace)
    {
        final var citizen = colony.getCitizenManager().createAndRegisterCivilianData();
        colony.getCitizenManager().spawnOrCreateCivilian(citizen, test.getLevel(), List.of(workplace.south()), true);
        return citizen;
    }
}
