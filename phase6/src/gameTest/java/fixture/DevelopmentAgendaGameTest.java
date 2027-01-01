// GPL-3.0. Finite funded native-planning fixture; not a Town Hall autonomy or elapsed-time benchmark.
package fixture;

import com.backwards.colonyautopilot.ColonySettings;
import com.backwards.colonyautopilot.GrowthDirector;
import com.backwards.colonyautopilot.ResearchDirector;
import com.ldtteam.structurize.storage.StructurePacks;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.research.IGlobalResearch;
import com.minecolonies.api.research.IGlobalResearchTree;
import com.minecolonies.api.research.util.ResearchConstants;
import com.minecolonies.api.research.util.ResearchState;
import com.minecolonies.core.MineColonies;
import com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingUniversity;
import com.minecolonies.core.research.LocalResearchTree;
import com.mojang.authlib.GameProfile;
import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.items.IItemHandler;

import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@GameTestHolder("colonyautopilot_development_intent")
@PrefixGameTestTemplate(false)
public final class DevelopmentAgendaGameTest
{
    private static final String NAMESPACE = "colonyautopilot_development_intent";
    private static final ResourceLocation BRANCH = id("continuation");

    @GameTest(template = "colony", timeoutTicks = 400)
    public static void enabledIntentAdvancesTwoPaidNativeGoalsAndSurvivesSavedState(final GameTestHelper test) throws Exception
    {
        if (!packs(test, () -> enabledIntentAdvancesTwoPaidNativeGoalsAndSurvivesSavedState(test))) { return; }
        final var fixture = create(test, "2db77622-c779-41f7-b0ca-754852903101");
        try
        {
            final var colony = fixture.colony();
            final var local = colony.getResearchManager().getResearchTree();
            set(test, colony, "growth.endlessExpansion", "false");
            test.assertTrue(intents(refresh(fixture)).isEmpty(), "Configured endlessExpansion=false still created future-work roots");
            test.assertTrue(local.getResearchInProgress().isEmpty(), "An observation started native research");
            assertSavedSetting(test, colony, "false");
            set(test, colony, "growth.endlessExpansion", "true");
            final var first = named(intents(refresh(fixture)), "a_first");
            test.assertTrue(first != null && "ACTION".equals(state(first)), "Existing endlessExpansion intent did not create a real useful Study root");
            test.assertTrue("IMPROVEMENT".equals(property(first, "researchPriority").toString()), "Future study was promoted to planned spending priority");
            assertSavedSetting(test, colony, "true");
            final int orders = colony.getWorkManager().getWorkOrders().size();
            evaluate(fixture);
            final var paid = local.getResearch(BRANCH, id("a_first"));
            test.assertTrue(paid != null && paid.getState() == ResearchState.IN_PROGRESS, "Real ResearchDirector dispatch did not start the first native goal");
            test.assertTrue(fixture.stock().getStackInSlot(0).getCount() == 5 && fixture.stock().getStackInSlot(1).getCount() == 3,
              "First native study did not consume exactly four echo shards while preserving the second study's inputs");
            final var saved = new CompoundTag();
            local.writeToNBT(test.getLevel().registryAccess(), saved);
            final var restored = new LocalResearchTree(colony);
            restored.readFromNBT(test.getLevel().registryAccess(), saved, colony.getResearchManager().getResearchEffects());
            final var copy = restored.getResearch(BRANCH, id("a_first"));
            test.assertTrue(copy != null && copy.getProgress() == paid.getProgress() && copy.getState() == paid.getState(),
              "Native serialization changed the paid study state");
            set(test, colony, "strategy.enabled", "true");
            set(test, colony, "strategy.mode", "paused");
            final var held = named(intents(refresh(fixture)), "a_first");
            test.assertTrue(held != null && "IN_PROGRESS".equals(state(held)), "Authority pause hid or replaced an existing paid native study");
            evaluate(fixture);
            test.assertTrue(local.getResearch(BRANCH, id("a_first")) == paid && fixture.stock().getStackInSlot(0).getCount() == 5,
              "Paused review restarted, cancelled or charged existing native work");
            set(test, colony, "growth.endlessExpansion", "false");
            test.assertTrue(intents(refresh(fixture)).isEmpty() && local.getResearch(BRANCH, id("a_first")) == paid,
              "Turning the intent off changed native paid ownership");

            set(test, colony, "strategy.mode", "auto");
            set(test, colony, "strategy.enabled", "false");
            set(test, colony, "growth.endlessExpansion", "true");
            // The dedicated datapack branch is deliberately short. Invoke native University
            // colony ticks, never setProgress/finishResearch/effects or synthesize payment.
            // There is no setting change between first completion and selection/payment of the next goal.
            fixture.university().onColonyTick(colony);
            test.assertTrue(local.hasCompletedResearch(id("a_first")) && paid.getState() == ResearchState.FINISHED,
              "The native University did not complete the first funded fixture study");
            final var next = intents(refresh(fixture));
            test.assertTrue(named(next, "a_first") == null && named(next, "b_second") != null
                && "ACTION".equals(state(named(next, "b_second"))),
              "Native completion did not retire the first goal and expose a distinct second useful goal");
            evaluate(fixture);
            final var second = local.getResearch(BRANCH, id("b_second"));
            test.assertTrue(second != null && second.getState() == ResearchState.IN_PROGRESS
                && fixture.stock().getStackInSlot(1).isEmpty() && fixture.stock().getStackInSlot(0).getCount() == 5,
              "The second selected goal did not pay exactly three separate amethyst shards");
            fixture.university().onColonyTick(colony);
            test.assertTrue(local.hasCompletedResearch(id("b_second")) && colony.getResearchManager().getResearchEffects()
                .getEffectStrength(ResearchConstants.WALKING) == definition("b_second").getEffects().getFirst().getEffect(),
              "Native completion did not apply the second goal's registered useful effect");
            test.assertTrue(colony.getWorkManager().getWorkOrders().size() == orders && fixture.stock().getStackInSlot(2).getCount() == 4,
              "Research continuation created unrelated construction or consumed operating food");
            LogUtils.getLogger().info("[DEVELOPMENT AGENDA] TWO_GOALS PASS: existing endlessExpansion off/on, saved override and paid native reload; two distinct registered studies paid 4 echo shards then 3 amethyst shards; native University ticks completed both; four bread retained.");
            test.succeed();
        }
        finally { delete(test, fixture); }
    }

    @GameTest(template = "colony", timeoutTicks = 400)
    public static void authorityAndRealHungerHoldActualDispatchWhileOptionalFoodReserveRemainsProtected(final GameTestHelper test) throws Exception
    {
        if (!packs(test, () -> authorityAndRealHungerHoldActualDispatchWhileOptionalFoodReserveRemainsProtected(test))) { return; }
        final var fixture = create(test, "2db77622-c779-41f7-b0ca-754852903102");
        try
        {
            final var colony = fixture.colony();
            set(test, colony, "growth.endlessExpansion", "true");
            final var positive = named(intents(refresh(fixture)), "a_first");
            test.assertTrue(positive != null && "ACTION".equals(state(positive)), "Funded positive control had no actionable native Study");
            set(test, colony, "strategy.enabled", "true");
            for (final String mode : List.of("paused", "advisory"))
            {
                set(test, colony, "strategy.mode", mode);
                assertHeld(test, fixture, mode);
                evaluate(fixture);
                assertUntouched(test, fixture, mode);
            }
            set(test, colony, "strategy.mode", "auto");
            set(test, colony, "strategy.allowResearch", "false");
            assertHeld(test, fixture, "research delegation off");
            evaluate(fixture); assertUntouched(test, fixture, "research delegation off");
            set(test, colony, "strategy.allowResearch", "true");
            set(test, colony, "strategy.allowSpending", "false");
            assertHeld(test, fixture, "spending delegation off");
            evaluate(fixture); assertUntouched(test, fixture, "spending delegation off");
            set(test, colony, "strategy.allowSpending", "true");
            set(test, colony, "strategy.enabled", "false");
            final var hungry = fixture.university().getAllAssignedCitizen().iterator().next();
            hungry.setSaturation(2);
            assertHeld(test, fixture, "actual hungry researcher");
            evaluate(fixture); assertUntouched(test, fixture, "actual hunger");
            hungry.setSaturation(20);
            final var ready = named(intents(refresh(fixture)), "a_first");
            test.assertTrue(ready != null && "ACTION".equals(state(ready)), "Restored native wellbeing did not release the same continuing intent");

            set(test, colony, "production.foodReserve", "4");
            final var protectedType = Class.forName("com.backwards.colonyautopilot.ResearchDirector$ProtectedStudy");
            final Method hold = ResearchDirector.class.getDeclaredMethod("optionalStudyHold", IColony.class,
              BuildingUniversity.class, IGlobalResearch.class, protectedType, int.class, String.class);
            hold.setAccessible(true);
            final Object reserve = hold.invoke(fixture.research(), colony, fixture.university(), definition("c_food"), null, 1, null);
            test.assertTrue(reserve != null && reserve.toString().contains("reserve"),
              "The continuing study could spend the real University's last operating-food reserve: " + reserve);
            final var priorities = ResearchDirector.class.getDeclaredMethod("prioritizedResearch", IColony.class, List.class);
            priorities.setAccessible(true);
            final List<?> ranked = (List<?>) priorities.invoke(fixture.research(), colony, refresh(fixture));
            for (final var wanted : ranked)
            {
                if (id("a_first").equals(property(wanted, "id")) || id("c_food").equals(property(wanted, "id")))
                {
                    test.assertTrue("IMPROVEMENT".equals(property(wanted, "priority").toString()),
                      "Agenda projection bypassed optional reserve guards by converting a study to planned priority");
                }
            }
            assertUntouched(test, fixture, "reserve and authority observations");
            LogUtils.getLogger().info("[DEVELOPMENT AGENDA] GUARDS PASS: paused/advisory/research delegation/spending delegation/hunger checked real Study dispatch after an ACTION positive control; exact stocks/orders unchanged; typed optional food cost retains real reserve.");
            test.succeed();
        }
        finally { delete(test, fixture); }
    }

    @GameTest(template = "colony", timeoutTicks = 400)
    public static void configuredNativeCeilingMasksOnlyUselessLeafAndPreservesChoiceAndProviderBoundaries(final GameTestHelper test) throws Exception
    {
        if (!packs(test, () -> configuredNativeCeilingMasksOnlyUselessLeafAndPreservesChoiceAndProviderBoundaries(test))) { return; }
        final var fixture = create(test, "2db77622-c779-41f7-b0ca-754852903103");
        final var maximum = MineColonies.getConfig().getServer().maxCitizenPerColony;
        final int previousMaximum = maximum.get();
        try
        {
            maximum.set(25);
            final var method = ResearchDirector.class.getDeclaredMethod("developmentStudies", IColony.class);
            method.setAccessible(true);
            List<?> goals = (List<?>) method.invoke(fixture.research(), fixture.colony());
            test.assertTrue(!containsGoal(goals, "d_cap_leaf") && containsGoal(goals, "e_cap_bridge") && containsGoal(goals, "f_after_cap"),
              "Configured native capacity did not remove the useless leaf while retaining its useful descendant's masked prerequisite");
            test.assertTrue(containsGoal(goals, "a_first") && !containsGoal(goals, "h_choice_left") && !containsGoal(goals, "i_choice_right"),
              "A population ceiling blocked useful working-service studies or crossed an unchosen native fork");
            observeAbsentProvider(test.getLevel(), true);
            goals = (List<?>) method.invoke(fixture.research(), fixture.colony());
            test.assertTrue(!containsGoal(goals, "j_provider_only"), "The continuing agenda adopted an absent provider's native research");
            maximum.set(250);
            goals = (List<?>) method.invoke(fixture.research(), fixture.colony());
            test.assertTrue(containsGoal(goals, "d_cap_leaf"), "A real configured cap increase reused stale masked usefulness");
            assertUntouched(test, fixture, "cap/fork/provider observation");
            LogUtils.getLogger().info("[DEVELOPMENT AGENDA] LIMITS PASS: native configured cap25 masks 50-cap-only leaf, keeps useful descendant bridge and service benefits; actual250 ceiling restores usefulness; unchosen fork and absent-provider study excluded.");
            test.succeed();
        }
        finally { maximum.set(previousMaximum); observeAbsentProvider(test.getLevel(), false); delete(test, fixture); }
    }

    private record Fixture(IColony colony, BuildingUniversity university, IItemHandler stock, Object planning,
                           GrowthDirector growth, ResearchDirector research) {}

    private static Fixture create(final GameTestHelper test, final String identity) throws Exception
    {
        final var level = test.getLevel();
        final var center = test.absolutePos(new BlockPos(3, 1, 3));
        final var owner = FakePlayerFactory.get(level, new GameProfile(UUID.fromString(identity), "DevelopmentIntent"));
        owner.setPos(center.getX() + .5, center.getY(), center.getZ() + .5);
        final var colony = IColonyManager.getInstance().createColony(level, center, owner, "Development intent fixture", "Caledonia");
        test.assertTrue(colony != null, "Could not create native development fixture");
        set(test, colony, "research.fullTree", "true");
        set(test, colony, "research.autoResearch", "true");
        set(test, colony, "planning.earlyUniversity", "false");
        set(test, colony, "economy.progressionMode", "false");
        set(test, colony, "growth.needsDriven", "true");
        set(test, colony, "growth.enabled", "true");
        set(test, colony, "growth.expansion", "true");
        set(test, colony, "autoupgrade.enabled", "false");
        set(test, colony, "production.enabled", "true");
        set(test, colony, "providence.enabled", "false");
        set(test, colony, "strategy.enabled", "false");
        NativeStrategicGovernorGameTests.hut(test, colony, ModBlocks.blockHutTownHall, center, "fundamentals/townhall", 1);
        NativeStrategicGovernorGameTests.hut(test, colony, ModBlocks.blockHutHome, center.west(4), "fundamentals/residence", 5);
        final var builder = NativeStrategicGovernorGameTests.hut(test, colony, ModBlocks.blockHutBuilder,
          center.north(4), "fundamentals/builder", 1);
        NativeStrategicGovernorGameTests.staff(test, colony, builder, builder.getModule(WorkerBuildingModule.class), builder.getID().east());
        final var university = (BuildingUniversity) NativeStrategicGovernorGameTests.hut(test, colony, ModBlocks.blockHutUniversity,
          center.south(4), "education/university", 1);
        NativeStrategicGovernorGameTests.staff(test, colony, university, university.getModule(WorkerBuildingModule.class), university.getID().east());
        colony.getCitizenManager().getCitizens().forEach(citizen -> citizen.setSaturation(20));
        final var warehouse = NativeStrategicGovernorGameTests.hut(test, colony, ModBlocks.blockHutWareHouse,
          center.east(8), "craftsmanship/storage/warehouse", 1);
        NativeStrategicGovernorGameTests.rack(test, warehouse);
        final var stock = NativeStrategicGovernorGameTests.rack(test, university);
        test.assertTrue(stock.insertItem(0, new ItemStack(Items.ECHO_SHARD, 9), false).isEmpty()
            && stock.insertItem(1, new ItemStack(Items.AMETHYST_SHARD, 3), false).isEmpty()
            && stock.insertItem(2, new ItemStack(Items.BREAD, 4), false).isEmpty(), "Could not stage finite native research stocks");
        final var field = GrowthDirector.class.getDeclaredField("instance"); field.setAccessible(true);
        final var growth = (GrowthDirector) field.get(null);
        final var planningField = GrowthDirector.class.getDeclaredField("planning"); planningField.setAccessible(true);
        final var planning = planningField.get(growth);
        final var researchField = planning.getClass().getDeclaredField("research"); researchField.setAccessible(true);
        final var research = (ResearchDirector) researchField.get(planning);
        final var economyField = planning.getClass().getDeclaredField("economy"); economyField.setAccessible(true);
        final var economy = economyField.get(planning);
        final var observe = economy.getClass().getDeclaredMethod("evaluate", IColony.class); observe.setAccessible(true);
        observe.invoke(economy, colony); // Real cached stock/reserve observation; strict Survival Mode remains enabled.
        return new Fixture(colony, university, stock, planning, growth, research);
    }

    private static void assertHeld(final GameTestHelper test, final Fixture fixture, final String reason) throws Exception
    {
        final var goals = intents(refresh(fixture));
        test.assertTrue(!goals.isEmpty(), "Held continuing intent disappeared: " + reason);
        for (final var focus : goals)
        {
            test.assertTrue("WAIT".equals(state(focus)) && property(property(focus, "decision"), "action") == null,
              "New intent retained an executable/supply action during " + reason + ": " + focus);
        }
    }

    private static void assertUntouched(final GameTestHelper test, final Fixture fixture, final String reason)
    {
        test.assertTrue(fixture.stock().getStackInSlot(0).getCount() == 9 && fixture.stock().getStackInSlot(1).getCount() == 3
            && fixture.stock().getStackInSlot(2).getCount() == 4 && fixture.colony().getResearchManager().getResearchTree().getResearchInProgress().isEmpty()
            && fixture.colony().getWorkManager().getWorkOrders().isEmpty(), "Guard changed native stock, research or orders: " + reason);
    }

    private static void assertSavedSetting(final GameTestHelper test, final IColony colony, final String expected) throws Exception
    {
        final var type = Class.forName("com.backwards.colonyautopilot.ColonyGrounds");
        final var get = type.getDeclaredMethod("get", ServerLevel.class); get.setAccessible(true);
        final var store = get.invoke(null, test.getLevel());
        final var save = type.getDeclaredMethod("save", CompoundTag.class, net.minecraft.core.HolderLookup.Provider.class); save.setAccessible(true);
        final var load = type.getDeclaredMethod("load", CompoundTag.class, net.minecraft.core.HolderLookup.Provider.class); load.setAccessible(true);
        final var copy = load.invoke(null, save.invoke(store, new CompoundTag(), test.getLevel().registryAccess()), test.getLevel().registryAccess());
        final var overrides = type.getDeclaredMethod("overrides", int.class); overrides.setAccessible(true);
        test.assertTrue(expected.equals(((Map<?, ?>) overrides.invoke(copy, colony.getID())).get("growth.endlessExpansion")),
          "Existing colony intent override did not survive SavedData serialization");
    }

    private static void observeAbsentProvider(final ServerLevel level, final boolean absent) throws Exception
    {
        final var type = Class.forName("com.backwards.colonyautopilot.AddonOrders");
        final var get = type.getDeclaredMethod("get", ServerLevel.class); get.setAccessible(true);
        final var store = get.invoke(null, level.getServer().overworld());
        if (absent)
        {
            final var observe = type.getDeclaredMethod("observeStudies", Map.class); observe.setAccessible(true);
            observe.invoke(store, Map.of(id("j_provider_only"), BRANCH));
        }
        else
        {
            final var known = type.getDeclaredField("knownStudies"); known.setAccessible(true);
            ((Map<?, ?>) known.get(store)).remove(id("j_provider_only"));
            ((net.minecraft.world.level.saveddata.SavedData) store).setDirty();
        }
    }

    private static List<?> refresh(final Fixture fixture) throws Exception
    {
        final var method = fixture.planning().getClass().getDeclaredMethod("refreshStrategyChoices", IColony.class);
        method.setAccessible(true); return (List<?>) method.invoke(fixture.planning(), fixture.colony());
    }

    private static void evaluate(final Fixture fixture) throws Exception
    {
        final var method = ResearchDirector.class.getDeclaredMethod("evaluate", IColony.class);
        method.setAccessible(true); method.invoke(fixture.research(), fixture.colony());
    }

    private static List<?> intents(final List<?> focus) throws Exception
    {
        final var result = new java.util.ArrayList<Object>();
        for (final var entry : focus)
        {
            final var id = property(entry, "objectiveId");
            if (id != null && id.toString().startsWith("colonyautopilot:development/")) { result.add(entry); }
        }
        return List.copyOf(result);
    }

    private static Object named(final List<?> focus, final String suffix) throws Exception
    {
        for (final var entry : focus) { if (property(entry, "objectiveId").toString().endsWith("/" + suffix)) { return entry; } }
        return null;
    }

    private static boolean containsGoal(final List<?> goals, final String suffix) throws Exception
    {
        for (final var goal : goals) { if (property(goal, "id").toString().endsWith("/" + suffix)) { return true; } }
        return false;
    }

    private static String state(final Object focus) throws Exception { return property(property(focus, "decision"), "state").toString(); }
    private static Object property(final Object value, final String name) throws Exception
    {
        final var method = value.getClass().getDeclaredMethod(name); method.setAccessible(true); return method.invoke(value);
    }
    private static ResourceLocation id(final String path) { return ResourceLocation.fromNamespaceAndPath(NAMESPACE, path); }
    private static IGlobalResearch definition(final String study) { return IGlobalResearchTree.getInstance().getResearch(BRANCH, id(study)); }
    private static void set(final GameTestHelper test, final IColony colony, final String key, final String value)
    {
        final var error = ColonySettings.set(colony, ColonySettings.key(key), value, "Explicit continuing-development native fixture", false);
        test.assertTrue(error == null, "Could not set " + key + ": " + error);
    }
    private static void delete(final GameTestHelper test, final Fixture fixture)
    {
        IColonyManager.getInstance().deleteColonyByWorld(fixture.colony().getID(), false, test.getLevel());
    }
    @FunctionalInterface private interface Checked { void run() throws Exception; }
    private static boolean packs(final GameTestHelper test, final Checked retry)
    {
        if (StructurePacks.getStructurePack("Caledonia") != null) { return true; }
        test.runAfterDelay(10, () -> { try { retry.run(); } catch (final Exception error) { throw new RuntimeException(error); } });
        return false;
    }
}
