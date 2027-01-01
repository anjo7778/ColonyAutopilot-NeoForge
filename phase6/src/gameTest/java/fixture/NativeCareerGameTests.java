// GPL-3.0. This class is loaded only by the headless GameTest run.
package fixture;

import com.backwards.colonyautopilot.ColonySettings;
import com.backwards.colonyautopilot.api.AddonApi;
import com.ldtteam.structurize.storage.StructurePacks;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.buildings.HiringMode;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.jobs.ModJobs;
import com.minecolonies.api.research.IGlobalResearchTree;
import com.minecolonies.api.tileentities.AbstractTileEntityColonyBuilding;
import com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule;
import com.minecolonies.core.colony.buildings.modules.LivingBuildingModule;
import com.minecolonies.core.colony.buildings.modules.TavernBuildingModule;
import com.minecolonies.core.datalistener.DiseasesListener;
import com.minecolonies.core.tileentities.TileEntityRack;
import com.mojang.authlib.GameProfile;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.commands.CommandSource;
import net.minecraft.core.BlockPos;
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
import java.lang.reflect.Method;

@GameTestHolder("colonyautopilot_gametest")
@PrefixGameTestTemplate(false)
public final class NativeCareerGameTests
{
    private static final String PACK = "Caledonia";
    private static final long DAY = 24_000;

    @GameTest(template = "colony", batch = "colony_native_careers", timeoutTicks = 400)
    public static void tracksNativeResearchersAndMentoredApprenticeship(final GameTestHelper test)
    {
        if (StructurePacks.getStructurePack(PACK) == null)
        {
            test.runAfterDelay(10, () -> tracksNativeResearchersAndMentoredApprenticeship(test));
            return;
        }

        final var level = test.getLevel();
        final BlockPos center = test.absolutePos(new BlockPos(3, 1, 3));
        final var manager = IColonyManager.getInstance();
        final var owner = FakePlayerFactory.get(level,
          new GameProfile(UUID.fromString("3d146537-154c-4c66-a861-4d5c980ec942"), "CareerFixture"));
        owner.setPos(center.getX() + 0.5, center.getY(), center.getZ() + 0.5);
        final var colony = manager.createColony(level, center, owner, "Headless Native Careers", PACK);
        try
        {
            test.assertTrue(colony != null, "Could not create a native career colony");
            set(test, colony, "workforce.careers", "true");
            set(test, colony, "workforce.apprenticeships", "true");
            set(test, colony, "workforce.apprenticeshipDays", "1");
            hut(test, colony, ModBlocks.blockHutTownHall, center, "fundamentals/townhall", 2);
            final var university = hut(test, colony, ModBlocks.blockHutUniversity, center.south(4), "education/university", 2);
            final var workers = university.getModuleMatching(WorkerBuildingModule.class, module -> module.getJobEntry() == ModJobs.researcher.get());
            workers.setHiringMode(HiringMode.MANUAL);
            final var mentor = citizen(colony, level, university.getID().south());
            final var trainee = citizen(colony, level, university.getID().south(2));
            mentor.setSaturation(20);
            trainee.setSaturation(20);
            test.assertTrue(mentor.getEntity().isPresent() && trainee.getEntity().isPresent(), "Native citizen entities were unavailable");
            test.assertTrue(workers.assignCitizen(mentor) && workers.assignCitizen(trainee), "Native University assignment failed");

            // Controlled skill and action signals let the scenario cover game days without accelerating the server clock or Research AI.
            mentor.getCitizenSkillHandler().getSkills().get(workers.getPrimarySkill()).setLevel(25);
            mentor.getCitizenSkillHandler().getSkills().get(workers.getSecondarySkill()).setLevel(20);
            final var director = director();
            final var review = internal(director, "update", IColony.class, int.class, ServerLevel.class, long.class);
            final var status = internal(director, "status", IColony.class);
            final var affinity = internal(director, "workAffinity", ICitizenData.class, ResourceLocation.class);
            review.invoke(director, colony, 0, level, 0L);
            for (int day = 1; day <= 4; day++)
            {
                mentor.getJob().incrementActionsDone();
                review.invoke(director, colony, 0, level, day * DAY);
            }
            final String duringTraining = status.invoke(director, colony).toString();
            test.assertTrue(duringTraining.contains("1 experienced") && duringTraining.contains("1 supervised trainees"),
              "The native work signal did not open an apprenticeship: " + duringTraining);
            test.assertTrue((int) affinity.invoke(null, trainee, ModJobs.RESEARCHER_ID) == 2, "Active training lacked career affinity");

            mentor.setPaused(true);
            trainee.getJob().incrementActionsDone();
            review.invoke(director, colony, 0, level, 4 * DAY + 1_000);
            test.assertTrue(status.invoke(director, colony).toString().contains("awaiting observed activity"),
              "A paused mentor made a supervised placement progress or removed it");
            mentor.setPaused(false);
            for (long tick = 4 * DAY + 2_000; tick <= 5 * DAY + 1_000; tick += 1_000)
            {
                trainee.getJob().incrementActionsDone();
                review.invoke(director, colony, 0, level, tick);
            }
            test.assertTrue((int) affinity.invoke(null, trainee, ModJobs.RESEARCHER_ID) >= 4,
              "A completed apprenticeship did not qualify the native researcher");
            test.assertTrue(trainee.getWorkBuilding() == university && mentor.getWorkBuilding() == university
              && workers.getAssignedCitizen().size() == 2, "Native assignments changed during mentoring");
            test.assertTrue(workers.removeCitizen(trainee), "Could not leave the native profession");
            review.invoke(director, colony, 0, level, 5 * DAY + 1_000);
            test.assertTrue(trainee.getJob() == null && (int) affinity.invoke(null, trainee, ModJobs.RESEARCHER_ID) >= 4,
              "Previous profession qualification was lost on leaving the workplace");
            test.succeed();
        }
        catch (final ReflectiveOperationException failure)
        {
            throw new IllegalStateException("Could not exercise internal career review", failure);
        }
        finally
        {
            if (colony != null)
            {
                manager.deleteColonyByWorld(colony.getID(), false, level);
            }
        }
    }

    @GameTest(template = "colony", batch = "colony_native_education", timeoutTicks = 400)
    public static void recruitsSpareAdultOnlyWhenNativeLibraryIsReady(final GameTestHelper test)
    {
        if (StructurePacks.getStructurePack(PACK) == null)
        {
            test.runAfterDelay(10, () -> recruitsSpareAdultOnlyWhenNativeLibraryIsReady(test));
            return;
        }

        final var level = test.getLevel();
        final BlockPos center = test.absolutePos(new BlockPos(3, 1, 3));
        final var manager = IColonyManager.getInstance();
        final var owner = FakePlayerFactory.get(level,
          new GameProfile(UUID.fromString("ee4938be-4a87-4945-b3a5-96bc8e8650cb"), "EducationFixture"));
        owner.setPos(center.getX() + 0.5, center.getY(), center.getZ() + 0.5);
        final var colony = manager.createColony(level, center, owner, "Headless Native Education", PACK);
        try
        {
            test.assertTrue(colony != null, "Could not create a native education colony");
            set(test, colony, "workforce.education", "true");
            hut(test, colony, ModBlocks.blockHutTownHall, center, "fundamentals/townhall", 2);
            final var house = hut(test, colony, ModBlocks.blockHutHome, center.east(4), "fundamentals/residence", 3);
            final var study = hut(test, colony, ModBlocks.blockHutLibrary, center.south(4), "education/library", 1);
            final var library = (com.minecolonies.core.colony.buildings.workerbuildings.BuildingLibrary) study;
            final var students = library.getModuleMatching(WorkerBuildingModule.class, module -> module.getJobEntry() == ModJobs.student.get());
            students.setHiringMode(HiringMode.AUTO);
            final var target = citizen(colony, level, library.getID().south());
            target.setSaturation(20);
            test.assertTrue(house.getModule(LivingBuildingModule.class).assignCitizen(target), "The student candidate lacked native housing");
            final var shelfPos = library.getID().east();
            level.setBlockAndUpdate(shelfPos, Blocks.BOOKSHELF.defaultBlockState());
            library.registerBlockPosition(Blocks.BOOKSHELF, shelfPos, level);
            final var rackPos = library.getID().north();
            level.setBlockAndUpdate(rackPos, ModBlocks.blockRack.defaultBlockState());
            study.registerBlockPosition(level.getBlockState(rackPos), rackPos, level);
            final var rack = ((TileEntityRack) level.getBlockEntity(rackPos)).getInventory();
            final var director = director();
            final var review = internal(director, "update", IColony.class, int.class, ServerLevel.class, long.class);
            test.assertTrue(rack.insertItem(0, new ItemStack(Items.BOOK, 4), false).isEmpty(), "Could not stock the native Library rack");
            review.invoke(director, colony, 1, level, 0L);
            test.assertTrue(target.getJob() == null, "Education bypassed the Library research requirement");

            // Apply the completed research effect in the fixture to isolate Library selection from the research scenario.
            final var unlock = IGlobalResearchTree.getInstance().getResearch(ResourceLocation.parse("minecolonies:civilian"),
              ResourceLocation.parse("minecolonies:civilian/keen"));
            unlock.getEffects().forEach(colony.getResearchManager().getResearchEffects()::applyEffect);
            review.invoke(director, colony, 0, level, 1_000L);
            test.assertTrue(target.getJob() == null, "Education spent a reserved workforce slot");
            rack.extractItem(0, 4, false);
            review.invoke(director, colony, 1, level, 2_000L);
            test.assertTrue(target.getJob() == null, "Education enrolled without native study stock");
            rack.insertItem(0, new ItemStack(Items.BOOK, 4), false);
            review.invoke(director, colony, 1, level, 3_000L);
            test.assertTrue(students.hasAssignedCitizen(target) && target.getWorkBuilding() == library
              && ModJobs.STUDENT_ID.equals(target.getJob().getJobRegistryEntry().getKey()), "The eligible adult did not take the native Library seat");
            review.invoke(director, colony, 1, level, 2 * DAY + 3_000);
            test.assertTrue(!students.hasAssignedCitizen(target) && target.getJob() == null, "Managed Library course did not release its seat");
            test.succeed();
        }
        catch (final ReflectiveOperationException failure)
        {
            throw new IllegalStateException("Could not exercise internal education review", failure);
        }
        finally
        {
            if (colony != null)
            {
                manager.deleteColonyByWorld(colony.getID(), false, level);
            }
        }
    }

    @GameTest(template = "colony", batch = "a3_tavern_recruitment", timeoutTicks = 400)
    public static void recruitmentAdviceUsesRealTavernOfferHousingAndWarehouseStock(final GameTestHelper test)
    {
        if (StructurePacks.getStructurePack(PACK) == null)
        {
            test.runAfterDelay(10, () -> recruitmentAdviceUsesRealTavernOfferHousingAndWarehouseStock(test));
            return;
        }
        final var level = test.getLevel();
        final BlockPos center = test.absolutePos(new BlockPos(6, 1, 6));
        final var manager = IColonyManager.getInstance();
        final var owner = FakePlayerFactory.get(level,
          new GameProfile(UUID.fromString("bbb87732-4227-42ec-bc9a-7afc1f5ab3df"), "TavernOfferFixture"));
        owner.setPos(center.getX() + 0.5, center.getY(), center.getZ() + 0.5);
        final var colony = manager.createColony(level, center, owner, "Disposable native Tavern recruitment", PACK);
        test.assertTrue(colony != null, "Could not create the Tavern recruitment colony");
        boolean scheduled = false;
        try
        {
            quietColony(test, colony);
            set(test, colony, "workforce.enabled", "true");
            hut(test, colony, ModBlocks.blockHutTownHall, center, "fundamentals/townhall", 1);
            final var builder = hut(test, colony, ModBlocks.blockHutBuilder, center.south(3), "fundamentals/builder", 1);
            final var workers = builder.getModule(WorkerBuildingModule.class);
            workers.setHiringMode(HiringMode.AUTO);
            final var tavern = hut(test, colony, ModBlocks.blockHutTavern, center.east(3), "fundamentals/tavern", 1);
            final var visitor = tavern.getModule(TavernBuildingModule.class).spawnVisitor();
            test.assertTrue(visitor != null && visitor.getEntity().isPresent() && !visitor.getRecruitCost().isEmpty(),
              "The built Tavern did not spawn a real loaded visitor with a native offer");
            final var price = visitor.getRecruitCost().copy();
            final int originalPopulation = colony.getCitizenManager().getCurrentCitizenCount();
            final var director = workforce();
            test.assertTrue(recruitment(director, colony, level).contains("needs an available native Residence seat"),
              "Temporary Tavern accommodation satisfied the native Residence requirement");
            final var home = hut(test, colony, ModBlocks.blockHutHome, center.west(3), "fundamentals/residence", 2);
            home.getModule(LivingBuildingModule.class).setHiringMode(HiringMode.AUTO);
            colony.getCitizenManager().calculateMaxCitizens();
            final var warehouse = hut(test, colony, ModBlocks.blockHutWareHouse, center.north(3), "craftsmanship/storage/warehouse", 1);
            final var rackPos = warehouse.getID().north();
            level.setBlockAndUpdate(rackPos, ModBlocks.blockRack.defaultBlockState());
            warehouse.registerBlockPosition(level.getBlockState(rackPos), rackPos, level);
            final var rack = ((TileEntityRack) level.getBlockEntity(rackPos)).getInventory();
            final String unfunded = recruitment(director, colony, level);
            test.assertTrue(unfunded.contains(visitor.getName()) && unfunded.contains("Funding awaits verified stock"),
              "Native offer did not wait for the offered price: " + unfunded);
            test.assertTrue(rack.insertItem(0, price, false).isEmpty(), "Could not stage the exact native recruitment price in a real rack");
            test.runAfterDelay(2, () -> {
                try
                {
                    final String funded = recruitment(director, colony, level);
                    test.assertTrue(funded.contains(visitor.getName()) && funded.contains("Uncommitted stock covers the price"),
                      "The exact native offer never became funded: " + funded);
                    test.assertTrue(colony.getVisitorManager().getVisitor(visitor.getId()) == visitor && workers.getAssignedCitizen().isEmpty()
                      && colony.getCitizenManager().getCurrentCitizenCount() == originalPopulation
                      && ItemStack.matches(rack.getStackInSlot(0), price), "Recruitment advice spent funds or recruited outside the real Tavern interaction");
                    test.succeed();
                }
                catch (final ReflectiveOperationException failure)
                {
                    throw new IllegalStateException("Could not verify funded Tavern advice", failure);
                }
                finally { manager.deleteColonyByWorld(colony.getID(), false, level); }
            });
            scheduled = true;
        }
        catch (final ReflectiveOperationException failure)
        {
            throw new IllegalStateException("Could not exercise native Tavern recruitment advice", failure);
        }
        finally
        {
            if (!scheduled) { manager.deleteColonyByWorld(colony.getID(), false, level); }
        }
    }

    @GameTest(template = "colony", batch = "a3_addon_training", timeoutTicks = 400)
    public static void scopedAddonTrainingPreviewsAndReservesOneNativeMentor(final GameTestHelper test)
    {
        final var influenza = DiseasesListener.getDisease(ResourceLocation.parse("minecolonies:influenza"));
        if (StructurePacks.getStructurePack(PACK) == null || influenza == null)
        {
            test.runAfterDelay(10, () -> scopedAddonTrainingPreviewsAndReservesOneNativeMentor(test));
            return;
        }
        final var level = test.getLevel();
        final BlockPos center = test.absolutePos(new BlockPos(4, 1, 4));
        final var manager = IColonyManager.getInstance();
        final var owner = FakePlayerFactory.get(level,
          new GameProfile(UUID.fromString("3df61422-cca3-4571-b7a7-a08b2eced5c9"), "TrainingAddonFixture"));
        owner.setPos(center.getX() + 0.5, center.getY(), center.getZ() + 0.5);
        final var colony = manager.createColony(level, center, owner, "Disposable addon training", PACK);
        test.assertTrue(colony != null, "Could not create the addon training colony");
        try
        {
            quietColony(test, colony);
            set(test, colony, "strategy.enabled", "true");
            set(test, colony, "strategy.mode", "auto");
            set(test, colony, "workforce.careers", "true");
            set(test, colony, "workforce.apprenticeships", "false");
            set(test, colony, "workforce.internships", "false");
            hut(test, colony, ModBlocks.blockHutTownHall, center, "fundamentals/townhall", 2);
            final var university = hut(test, colony, ModBlocks.blockHutUniversity, center.south(3), "education/university", 3);
            final var workers = university.getModuleMatching(WorkerBuildingModule.class, module -> module.getJobEntry() == ModJobs.researcher.get());
            workers.setHiringMode(HiringMode.MANUAL);
            final var mentor = citizen(colony, level, university.getID().east());
            final var trainee = citizen(colony, level, university.getID().west());
            final var other = citizen(colony, level, university.getID().south());
            final var roster = List.of(mentor, trainee, other);
            for (final var resident : roster)
            {
                test.assertTrue(resident.getEntity().isPresent() && workers.assignCitizen(resident), "Could not staff the native research workplace");
                resident.setSaturation(20);
            }
            mentor.getCitizenSkillHandler().getSkills().get(workers.getPrimarySkill()).setLevel(25);
            mentor.getCitizenSkillHandler().getSkills().get(workers.getSecondarySkill()).setLevel(20);
            final var director = director();
            final var observe = internal(director, "update", IColony.class, int.class, ServerLevel.class, long.class);
            observe.invoke(director, colony, 0, level, 0L);
            // Use native work-action evidence with controlled review dates to represent prior experience on this assignment.
            for (int day = 1; day <= 4; day++)
            {
                mentor.getJob().incrementActionsDone();
                observe.invoke(director, colony, 0, level, day * DAY);
            }
            set(test, colony, "workforce.apprenticeships", "true");
            final var access = ColonyGameTests.researchAddon;
            final var target = new AddonApi.ColonyRef(colony.getDimension().location(), colony.getID());
            final var region = new AddonApi.Region(fixtureId("university_training"), university.getID(), university.getID());
            final var distant = new AddonApi.Region(fixtureId("training_outside_scope"), center, center);
            final var placement = new AddonApi.Workforce(ModJobs.RESEARCHER_ID, 1, AddonApi.WorkforceUse.TRAIN, university.getID());
            final var request = new AddonApi.Request(target, fixtureId("native_mentorship"), 65, placement, region, List.of());
            test.assertTrue(access.submit(request).state() == AddonApi.State.REJECTED, "Training accepted without colony consent");
            final var source = level.getServer().createCommandSourceStack().withLevel(level).withEntity(owner).withPermission(0).withSource(CommandSource.NULL);
            for (final String capability : List.of("workforce", "regions"))
            {
                test.assertTrue(level.getServer().getCommands().getDispatcher().execute(
                  "colonyautopilot addons authorize " + ColonyGameTests.NAMESPACE + " " + capability + " " + colony.getID(), source) == 1,
                  "The colony owner could not consent to the test addon's " + capability);
            }
            test.assertTrue(access.workforce(target, placement, distant).state() == AddonApi.State.BLOCKED,
              "Out-of-scope workplace was accepted by the training preview");
            final var patientData = new CompoundTag();
            final var disease = new CompoundTag();
            disease.putString("disease_id", influenza.id().toString());
            patientData.put("disease", disease);
            mentor.getCitizenDiseaseHandler().read(patientData);
            test.assertTrue(mentor.getCitizenDiseaseHandler().isSick()
              && access.workforce(target, placement, region).state() == AddonApi.State.BLOCKED,
              "The only mentor was on sick leave and still offered in the training preview");
            mentor.getCitizenDiseaseHandler().cure();
            final var workforce = workforce();
            final var protect = internal(workforce, "setProtected", IColony.class, int.class, boolean.class);
            protect.invoke(workforce, colony, trainee.getId(), true);
            protect.invoke(workforce, colony, other.getId(), true);
            observe.invoke(director, colony, 0, level, 4 * DAY + 1_000);
            final var protectedReview = access.workforce(target, placement, region);
            test.assertTrue(protectedReview.state() == AddonApi.State.BLOCKED
              && protectedReview.measurements().getOrDefault("assigned", -1L) == 0,
              "Protected staff were eligible for either automatic or addon enrollment: " + protectedReview);
            protect.invoke(workforce, colony, trainee.getId(), false);
            for (int retry = 0; retry < 2; retry++)
            {
                final var preview = access.workforce(target, placement, region);
                test.assertTrue(preview.state() == AddonApi.State.ACCEPTED && preview.measurements().getOrDefault("assigned", -1L) == 0,
                  "Preview did not leave the eligible apprenticeship uncommitted: " + preview);
            }
            test.assertTrue(access.submit(request).state() == AddonApi.State.ACCEPTED, "The authorized training request was refused");
            dispatchTraining(colony, request.id());
            test.assertTrue(access.status(target, request.id()).state() == AddonApi.State.COMPLETED
              && access.submit(request).state() == AddonApi.State.COMPLETED, "The native placement was not completed idempotently");
            protect.invoke(workforce, colony, other.getId(), false);
            final var larger = new AddonApi.Workforce(ModJobs.RESEARCHER_ID, 2, AddonApi.WorkforceUse.TRAIN, university.getID());
            final var held = access.workforce(target, larger, region);
            test.assertTrue(held.state() == AddonApi.State.BLOCKED && held.measurements().getOrDefault("assigned", -1L) == 1,
              "One qualified mentor was allocated to two trainees: " + held);
            test.assertTrue(workers.getAssignedCitizen().size() == roster.size() && roster.stream().allMatch(citizen -> citizen.getWorkBuilding() == university),
              "Addon training reassigned native employment or consumed additional adults");
            test.succeed();
        }
        catch (final ReflectiveOperationException | CommandSyntaxException failure)
        {
            throw new IllegalStateException("Could not exercise the authorized native training path", failure);
        }
        finally { manager.deleteColonyByWorld(colony.getID(), false, level); }
    }

    private static void quietColony(final GameTestHelper test, final IColony colony)
    {
        for (final String key : List.of("growth.enabled", "autoupgrade.enabled", "providence.enabled", "research.autoResearch"))
        {
            set(test, colony, key, "false");
        }
    }

    private static Object workforce() throws ReflectiveOperationException
    {
        final var getActive = Class.forName("com.backwards.colonyautopilot.GrowthDirector").getDeclaredMethod("active");
        getActive.setAccessible(true);
        final var growth = getActive.invoke(null);
        final var planning = internal(growth, "colonyPlanning").invoke(growth);
        final var field = planning.getClass().getDeclaredField("workforce");
        field.setAccessible(true);
        return field.get(planning);
    }

    private static String recruitment(final Object director, final IColony colony, final ServerLevel level) throws ReflectiveOperationException
    {
        internal(director, "review", IColony.class, ServerLevel.class, long.class).invoke(director, colony, level, level.getGameTime());
        return internal(director, "status", IColony.class).invoke(director, colony).toString();
    }

    private static void dispatchTraining(final IColony colony, final ResourceLocation id) throws ReflectiveOperationException
    {
        final var runtime = Class.forName("com.backwards.colonyautopilot.AddonRuntime");
        final var candidates = runtime.getDeclaredMethod("candidates", IColony.class);
        candidates.setAccessible(true);
        for (final var candidate : (List<?>) candidates.invoke(null, colony))
        {
            if (!id.toString().equals(internal(candidate, "title").invoke(candidate))) { continue; }
            final var action = internal(candidate, "action").invoke(candidate);
            final var dispatch = runtime.getDeclaredMethod("dispatch", IColony.class, action.getClass());
            dispatch.setAccessible(true);
            dispatch.invoke(null, colony, action);
            return;
        }
        throw new IllegalStateException("The governor did not receive the native training candidate");
    }

    private static ResourceLocation fixtureId(final String path)
    {
        return ResourceLocation.fromNamespaceAndPath(ColonyGameTests.NAMESPACE, path);
    }

    private static Object director() throws ReflectiveOperationException
    {
        final var constructor = Class.forName("com.backwards.colonyautopilot.CareerDirector").getDeclaredConstructor();
        constructor.setAccessible(true);
        return constructor.newInstance();
    }

    private static Method internal(final Object director, final String name, final Class<?>... arguments) throws ReflectiveOperationException
    {
        final var method = director.getClass().getDeclaredMethod(name, arguments);
        method.setAccessible(true);
        return method;
    }

    private static ICitizenData citizen(final IColony colony, final ServerLevel level, final BlockPos spawn)
    {
        final var citizens = colony.getCitizenManager();
        final var citizen = citizens.createAndRegisterCivilianData();
        citizen.setIsChild(false);
        citizens.spawnOrCreateCivilian(citizen, level, List.of(spawn), true);
        return citizen;
    }

    private static void set(final GameTestHelper test, final IColony colony, final String path, final String value)
    {
        test.assertTrue(ColonySettings.set(colony, ColonySettings.key(path), value, "GameTest", false) == null,
          "Could not set the fixture option " + path);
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
}
