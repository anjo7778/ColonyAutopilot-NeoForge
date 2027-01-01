// GPL-3.0. Funded native University subsystem tests; not a Town Hall autonomy fixture.
package fixture;

import com.backwards.colonyautopilot.ColonySettings;
import com.backwards.colonyautopilot.ResearchDirector;
import com.ldtteam.structurize.storage.StructurePacks;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.research.IGlobalResearch;
import com.minecolonies.api.research.IGlobalResearchTree;
import com.minecolonies.api.research.ILocalResearchTree;
import com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule;
import com.minecolonies.core.colony.buildings.modules.CourierAssignmentModule;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingUniversity;
import com.minecolonies.core.colony.jobs.JobDeliveryman;
import com.minecolonies.core.tileentities.TileEntityRack;
import com.minecolonies.core.research.LocalResearchTree;
import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.List;
import java.util.UUID;

@GameTestHolder("colonyautopilot_research_policy")
@PrefixGameTestTemplate(false)
public final class ResearchPolicyGameTest
{
    private static final ResourceLocation BRANCH = ResourceLocation.parse("minecolonies:technology");

    @GameTest(template = "colony", timeoutTicks = 400)
    public static void maskedNativeRecipeCapacityRetainsUsefulDescendantAndRechecksSettings(final GameTestHelper test) throws Exception
    {
        if (StructurePacks.getStructurePack("Caledonia") == null)
        {
            test.runAfterDelay(10, () -> retry(test, false));
            return;
        }
        final var level = test.getLevel();
        final var owner = FakePlayerFactory.get(level, new GameProfile(UUID.fromString("6938af21-6f5e-44f1-8346-b3db869b4d01"), "ResearchValue"));
        final var colony = IColonyManager.getInstance().createColony(level, test.absolutePos(new BlockPos(3, 1, 3)), owner, "Research value fixture", "Caledonia");
        test.assertTrue(colony != null, "Could not create native colony");
        try
        {
            set(test, colony, "research.fullTree", "true");
            set(test, colony, "production.unlimitedRecipes", "true");
            final var director = new ResearchDirector();
            final var choices = choices(director, colony, List.of());
            test.assertTrue(!contains(choices, "recipe_leaf"), "Unlimited recipes did not remove useless recipe-capacity leaf");
            test.assertTrue(contains(choices, "recipe_bridge") && contains(choices, "useful_child"), "A useful descendant lost its masked prerequisite");
            set(test, colony, "production.unlimitedRecipes", "false");
            test.assertTrue(contains(choices(director, colony, List.of()), "recipe_leaf"), "Changed effective capacity setting reused a stale selection");
            test.assertTrue(colony.getResearchManager().getResearchTree().getResearchInProgress().isEmpty(), "Planning started research or granted effects");
            test.succeed();
        }
        finally { IColonyManager.getInstance().deleteColonyByWorld(colony.getID(), false, level); }
    }

    @GameTest(template = "colony", timeoutTicks = 400)
    public static void essentialSelectionPaysOnceAndSurvivesNativeSaveWithChangedPriority(final GameTestHelper test) throws Exception
    {
        if (StructurePacks.getStructurePack("Caledonia") == null)
        {
            test.runAfterDelay(10, () -> retry(test, true));
            return;
        }
        final var level = test.getLevel();
        clearFixtureOwnership(level);
        final var center = test.absolutePos(new BlockPos(3, 1, 3));
        final var owner = FakePlayerFactory.get(level, new GameProfile(UUID.fromString("6938af21-6f5e-44f1-8346-b3db869b4d02"), "ResearchPayment"));
        owner.setPos(center.getX() + .5, center.getY(), center.getZ() + .5);
        final var colony = IColonyManager.getInstance().createColony(level, center, owner, "Research payment fixture", "Caledonia");
        test.assertTrue(colony != null, "Could not create native colony");
        try
        {
            set(test, colony, "research.fullTree", "true");
            set(test, colony, "economy.progressionMode", "false");
            set(test, colony, "growth.enabled", "false");
            set(test, colony, "providence.enabled", "false");
            NativeStrategicGovernorGameTests.hut(test, colony, ModBlocks.blockHutTownHall, center, "fundamentals/townhall", 1);
            final var university = (BuildingUniversity) NativeStrategicGovernorGameTests.hut(test, colony, ModBlocks.blockHutUniversity,
              center.south(4), "education/university", 1);
            NativeStrategicGovernorGameTests.staff(test, colony, university, university.getModule(WorkerBuildingModule.class), university.getID().east());
            final var rack = NativeStrategicGovernorGameTests.rack(test, university);
            test.assertTrue(rack.insertItem(0, new ItemStack(Items.ECHO_SHARD, 9), false).isEmpty(), "Could not fund exact native research costs");
            test.assertTrue(rack.insertItem(1, new ItemStack(Items.REDSTONE, 4), false).isEmpty(), "Could not fund the competing optional study");
            final var director = new ResearchDirector();
            final var priority = List.of(focus("optional_paid", 50), focus("provider_paid", 95));
            final var ranked = choices(director, colony, priority);
            test.assertTrue(id("provider_paid").equals(property(ranked.getFirst(), "id")), "Upcoming/background work outranked essential research");
            test.assertTrue("ESSENTIAL".equals(property(ranked.getFirst(), "priority").toString()), "Missing explicit essential priority");
            final var research = IGlobalResearchTree.getInstance().getResearch(BRANCH, id("provider_paid"));
            test.assertTrue(research != null, "Native policy study definition was not loaded");
            final var local = colony.getResearchManager().getResearchTree();
            final Method start = ResearchDirector.class.getDeclaredMethod("tryBeginResearch", FakePlayer.class, IColony.class,
              BuildingUniversity.class, ILocalResearchTree.class, IGlobalResearch.class);
            start.setAccessible(true);
            test.assertTrue((boolean) start.invoke(null, owner, colony, university, local, research), "Eligible essential study did not start natively");
            test.assertTrue(rack.getStackInSlot(0).getCount() == 5, "Native study did not charge exactly four real echo shards");
            final var paid = local.getResearch(BRANCH, research.getId());
            final var saved = new CompoundTag();
            local.writeToNBT(level.registryAccess(), saved);
            final var restored = new LocalResearchTree(colony);
            restored.readFromNBT(level.registryAccess(), saved, colony.getResearchManager().getResearchEffects());
            final var copy = restored.getResearch(BRANCH, research.getId());
            test.assertTrue(copy != null && copy.getState() == paid.getState() && copy.getProgress() == paid.getProgress(), "Paid native state changed across serialization");
            choices(director, colony, List.of(focus("optional_paid", 99)));
            test.assertTrue(!(boolean) start.invoke(null, owner, colony, university, local, research), "Already-paid research was reported as newly started");
            test.assertTrue(!(boolean) start.invoke(null, owner, colony, university, restored, research), "Reloaded paid state was restarted");
            test.assertTrue(local.getResearch(BRANCH, research.getId()) == paid && rack.getStackInSlot(0).getCount() == 5,
              "Replanning or reload duplicated payment, replaced or cancelled the paid study");
            // Recreate the durable ownership knowledge read when a provider is absent on a later boot.
            // The paid native record and inventory are real; no study progress or effect is assigned here.
            final var ordersClass = Class.forName("com.backwards.colonyautopilot.AddonOrders");
            final var ordersGet = ordersClass.getDeclaredMethod("get", net.minecraft.server.level.ServerLevel.class);
            ordersGet.setAccessible(true);
            final var orders = ordersGet.invoke(null, level.getServer().overworld());
            final var observe = ordersClass.getDeclaredMethod("observeStudies", java.util.Map.class);
            observe.setAccessible(true);
            observe.invoke(orders, java.util.Map.of(research.getId(), research.getBranch()));
            test.assertTrue(com.backwards.colonyautopilot.ProviderResearch.parked(local, paid)
                && local.getResearchInProgress().stream().noneMatch(running -> research.getId().equals(running.getId())),
              "An absent provider did not park its paid native record outside usable research slots");
            final var absentSaved = new CompoundTag();
            local.writeToNBT(level.registryAccess(), absentSaved);
            final var absentReload = new LocalResearchTree(colony);
            absentReload.readFromNBT(level.registryAccess(), absentSaved, colony.getResearchManager().getResearchEffects());
            final var parkedCopy = absentReload.getResearch(BRANCH, research.getId());
            test.assertTrue(parkedCopy != null && parkedCopy.getState() == paid.getState() && parkedCopy.getProgress() == paid.getProgress()
                && com.backwards.colonyautopilot.ProviderResearch.parked(absentReload, parkedCopy)
                && !contains(choices(director, colony, List.of()), "provider_paid"),
              "Provider absence lost saved payment/progress or put an unavailable study back into automatic choices");
            test.assertTrue(!(boolean) start.invoke(null, owner, colony, university, absentReload, research)
                && local.getResearch(BRANCH, research.getId()) == paid && rack.getStackInSlot(0).getCount() == 5
                && colony.getResearchManager().getResearchEffects().getEffectStrength(
                    ResourceLocation.parse("minecolonies:effects/walkingmultiplier")) == 0,
              "Provider absence restarted, refunded, charged, finished or granted the paid study");
            test.succeed();
        }
        finally
        {
            IColonyManager.getInstance().deleteColonyByWorld(colony.getID(), false, level);
            clearFixtureOwnership(level);
        }
    }

    @GameTest(template = "colony", timeoutTicks = 400)
    public static void nativeDeliveryProtectsLastSlotThenExpiresWithoutSpendingOperatingFood(final GameTestHelper test) throws Exception
    {
        if (StructurePacks.getStructurePack("Caledonia") == null)
        {
            test.runAfterDelay(10, () -> {
                try { nativeDeliveryProtectsLastSlotThenExpiresWithoutSpendingOperatingFood(test); }
                catch (final Exception failure) { throw new RuntimeException(failure); }
            });
            return;
        }
        final var level = test.getLevel();
        final var center = test.absolutePos(new BlockPos(3, 1, 3));
        final var owner = FakePlayerFactory.get(level, new GameProfile(UUID.fromString("6938af21-6f5e-44f1-8346-b3db869b4d03"), "ResearchDelivery"));
        owner.setPos(center.getX() + .5, center.getY(), center.getZ() + .5);
        final var colony = IColonyManager.getInstance().createColony(level, center, owner, "Research delivery fixture", "Caledonia");
        test.assertTrue(colony != null, "Could not create native colony");
        boolean continued = false;
        try
        {
            set(test, colony, "growth.enabled", "false");
            set(test, colony, "autoupgrade.enabled", "false");
            set(test, colony, "research.autoResearch", "false");
            set(test, colony, "providence.enabled", "false");
            set(test, colony, "production.enabled", "true");
            set(test, colony, "production.foodReserve", "4");
            NativeStrategicGovernorGameTests.hut(test, colony, ModBlocks.blockHutTownHall, center, "fundamentals/townhall", 1);
            final var university = (BuildingUniversity) NativeStrategicGovernorGameTests.hut(test, colony, ModBlocks.blockHutUniversity,
              center.south(4), "education/university", 1);
            NativeStrategicGovernorGameTests.staff(test, colony, university, university.getModule(WorkerBuildingModule.class), university.getID().east());
            final var warehouse = NativeStrategicGovernorGameTests.hut(test, colony, ModBlocks.blockHutWareHouse,
              center.east(5), "craftsmanship/storage/warehouse", 1);
            final var courierHut = NativeStrategicGovernorGameTests.hut(test, colony, ModBlocks.blockHutDeliveryman,
              center.east(5).south(5), "craftsmanship/storage/deliveryman", 1);
            NativeStrategicGovernorGameTests.staff(test, colony, courierHut, courierHut.getModule(WorkerBuildingModule.class), courierHut.getID().east());
            final var courier = courierHut.getAllAssignedCitizen().stream().findFirst().orElseThrow();
            test.assertTrue(warehouse.getModule(CourierAssignmentModule.class).assignCitizen(courier), "Native Warehouse did not accept its Courier");
            colony.getCitizenManager().getCitizens().forEach(citizen -> citizen.getEntity().ifPresent(entity -> entity.setNoAi(true)));
            final var localRack = NativeStrategicGovernorGameTests.rack(test, university);
            final var sharedRack = NativeStrategicGovernorGameTests.rack(test, warehouse);
            test.assertTrue(localRack.insertItem(0, new ItemStack(Items.REDSTONE, 4), false).isEmpty()
                && localRack.insertItem(1, new ItemStack(Items.BREAD, 4), false).isEmpty()
                && sharedRack.insertItem(0, new ItemStack(Items.ECHO_SHARD, 4), false).isEmpty(), "Could not fund the exact native stocks");

            final var global = IGlobalResearchTree.getInstance();
            final var essential = global.getResearch(BRANCH, id("essential_paid"));
            final var optional = global.getResearch(BRANCH, id("optional_paid"));
            final var food = global.getResearch(BRANCH, id("food_paid"));
            final var requests = Class.forName("com.backwards.colonyautopilot.ResearchSupplyRequests");
            final var plan = Class.forName(requests.getName() + "$RequestPlan");
            final var planCtor = plan.getDeclaredConstructor(List.class, int.class, int.class);
            planCtor.setAccessible(true);
            final var update = requests.getDeclaredMethod("update", IColony.class, BuildingUniversity.class, IGlobalResearch.class,
              net.neoforged.neoforge.common.crafting.SizedIngredient.class, plan);
            update.setAccessible(true);
            update.invoke(null, colony, university, essential, essential.getCostList().getFirst(),
              planCtor.newInstance(List.of(new ItemStack(Items.ECHO_SHARD)), 4, 0));
            final var incoming = requests.getDeclaredMethod("incoming", IColony.class, BuildingUniversity.class, IGlobalResearch.class);
            incoming.setAccessible(true);
            final List<?> deliveries = (List<?>) incoming.invoke(null, colony, university, essential);
            test.assertTrue(deliveries.size() == 1 && ((ItemStack) deliveries.getFirst()).getCount() == 4,
              "Real stock did not create the expected native research Delivery child");
            final var route = ((JobDeliveryman) courier.getJob()).getCurrentTask();
            test.assertTrue(route != null && route.getRequest() instanceof com.minecolonies.api.colony.requestsystem.requestable.deliveryman.Delivery,
              "Native Courier did not own the actual research delivery");

            final var director = new ResearchDirector();
            final var growth = Class.forName("com.backwards.colonyautopilot.GrowthDirector");
            final var instance = growth.getDeclaredField("instance"); instance.setAccessible(true);
            final var plannerField = growth.getDeclaredField("planning"); plannerField.setAccessible(true);
            final var planner = plannerField.get(instance.get(null));
            final var economyField = planner.getClass().getDeclaredField("economy"); economyField.setAccessible(true);
            final var economy = economyField.get(planner);
            final var bind = ResearchDirector.class.getDeclaredMethod("setEconomy", economy.getClass()); bind.setAccessible(true);
            bind.invoke(director, economy);
            final var protect = ResearchDirector.class.getDeclaredMethod("protectApproachingStudy", IColony.class, BuildingUniversity.class, IGlobalResearch.class);
            protect.setAccessible(true);
            final var approaching = protect.invoke(director, colony, university, essential);
            test.assertTrue(approaching != null && (boolean) property(approaching, "slotProtected"), "Funded in-flight essential delivery did not protect the last slot");
            final var hold = ResearchDirector.class.getDeclaredMethod("optionalStudyHold", IColony.class, BuildingUniversity.class,
              IGlobalResearch.class, approaching.getClass(), int.class, String.class);
            hold.setAccessible(true);
            test.assertTrue(hold.invoke(director, colony, university, optional, approaching, 1, null) != null,
              "Optional research occupied the only slot while essential ingredients were arriving");
            test.assertTrue(hold.invoke(director, colony, university, optional, approaching, 2, null) == null,
              "A reserved slot also blocked an independent funded study in spare capacity");

            // Load an aged, unchanged reservation as a saved world would; no clock, item or research counters are advanced.
            final var memory = ((TileEntityRack) level.getBlockEntity(university.getID())).getPersistentData();
            final String memoryKey = "colonyautopilot:research_slot_wait";
            final var aged = memory.getCompound(memoryKey).copy();
            aged.putLong("since", level.getGameTime() - 6_001);
            memory.put(memoryKey, aged);
            final var expired = protect.invoke(director, colony, university, essential);
            test.assertTrue(expired != null && !(boolean) property(expired, "slotProtected")
                && hold.invoke(director, colony, university, optional, expired, 1, null) == null,
              "An unchanged stalled native delivery idled the last slot indefinitely");
            final var clear = requests.getDeclaredMethod("clear", IColony.class); clear.setAccessible(true);
            clear.invoke(null, colony);
            test.assertTrue(((JobDeliveryman) courier.getJob()).getCurrentTask() == route
                && ((List<?>) incoming.invoke(null, colony, university, essential)).size() == 1,
              "A policy review cancelled the native in-flight delivery");
            test.assertTrue(hold.invoke(director, colony, university, food, null, 1, null) != null,
              "Optional research could consume the colony's last operating-food reserve from University racks");
            test.assertTrue(localRack.getStackInSlot(1).getCount() == 4 && localRack.getStackInSlot(0).getCount() == 4
                && sharedRack.getStackInSlot(0).getCount() == 4, "Guard checks changed native inventories");
            final var tool = global.getResearch(BRANCH, id("tool_paid"));
            final var damaged = new ItemStack(Items.IRON_PICKAXE); damaged.setDamageValue(20);
            test.assertTrue(localRack.insertItem(2, new ItemStack(Items.IRON_PICKAXE), false).isEmpty()
                && sharedRack.insertItem(2, damaged, false).isEmpty(), "Could not stage finite fresh and damaged tool controls");
            final var commandSource = level.getServer().createCommandSourceStack().withLevel(level).withEntity(owner)
              .withPosition(net.minecraft.world.phys.Vec3.atCenterOf(center))
              .withPermission(0).withSource(net.minecraft.commands.CommandSource.NULL);
            test.assertTrue(level.getServer().getCommands().getDispatcher().execute(
              "colonyautopilot stock set tools minecraft:iron_pickaxe 1 1 2", commandSource) == 1,
              "The native colony owner could not set the fresh-tool reserve policy");
            // The first local observation may precede the added Warehouse tool this tick. The next-tick
            // control below observes both real tool buckets before checking the native matching policy.
            test.assertTrue(sharedRack.insertItem(1, new ItemStack(Items.BREAD, 2), false).isEmpty(), "Could not stage real additional food for the surplus control");
            test.runAfterDelay(1, () -> {
                try
                {
                    test.assertTrue(hold.invoke(director, colony, university, food, null, 1, null) == null,
                      "Real surplus food did not release the optional research reserve hold");
                    final Object toolHold = hold.invoke(director, colony, university, tool, null, 1, null);
                    test.assertTrue(toolHold != null && toolHold.toString().contains("matching the colony stock policy"),
                      "A damaged Warehouse tool incorrectly covered the fresh University tool's explicit policy minimum");
                    test.assertTrue(localRack.getStackInSlot(2).getDamageValue() == 0
                        && sharedRack.getStackInSlot(2).getDamageValue() == 20, "Policy checks changed tool damage or consumed the fixture inputs");
                    test.assertTrue(colony.getResearchManager().getResearchTree().getResearchInProgress().isEmpty(), "Guard checks started or granted native research");
                    test.succeed();
                }
                catch (final Exception failure) { throw new RuntimeException(failure); }
                finally { IColonyManager.getInstance().deleteColonyByWorld(colony.getID(), false, level); }
            });
            continued = true;
        }
        finally { if (!continued) { IColonyManager.getInstance().deleteColonyByWorld(colony.getID(), false, level); } }
    }

    /** Test-only provider identity must not leak into a later run that reuses the disposable world. */
    private static void clearFixtureOwnership(final net.minecraft.server.level.ServerLevel level) throws Exception
    {
        final var ordersClass = Class.forName("com.backwards.colonyautopilot.AddonOrders");
        final var get = ordersClass.getDeclaredMethod("get", net.minecraft.server.level.ServerLevel.class); get.setAccessible(true);
        final var orders = get.invoke(null, level.getServer().overworld());
        final var known = ordersClass.getDeclaredField("knownStudies"); known.setAccessible(true);
        if (((java.util.Map<?, ?>) known.get(orders)).remove(id("provider_paid")) != null)
        {
            ((net.minecraft.world.level.saveddata.SavedData) orders).setDirty();
        }
    }

    private static void retry(final GameTestHelper test, final boolean payment)
    {
        try { if (payment) { essentialSelectionPaysOnceAndSurvivesNativeSaveWithChangedPriority(test); }
              else { maskedNativeRecipeCapacityRetainsUsefulDescendantAndRechecksSettings(test); } }
        catch (final Exception failure) { throw new RuntimeException(failure); }
    }

    private static ResourceLocation id(final String name) { return ResourceLocation.parse("colonyautopilot_research_policy:" + name); }

    private static Object focus(final String study, final int urgency) throws Exception
    {
        final var research = Class.forName("com.backwards.colonyautopilot.ResearchPlanning$Research");
        final var researchCtor = research.getDeclaredConstructor(ResourceLocation.class, ResourceLocation.class);
        researchCtor.setAccessible(true);
        final var action = Class.forName("com.backwards.colonyautopilot.ResearchPlanning$Study");
        final var actionCtor = action.getDeclaredConstructor(research);
        actionCtor.setAccessible(true);
        final var decision = Class.forName("com.backwards.colonyautopilot.DependencyResolver$Decision");
        final var act = decision.getDeclaredMethod("act", Object.class, String.class);
        act.setAccessible(true);
        final var focus = Class.forName("com.backwards.colonyautopilot.ResearchPlanning$Focus");
        final Constructor<?> focusCtor = focus.getDeclaredConstructor(String.class, decision, ResourceLocation.class, int.class);
        focusCtor.setAccessible(true);
        return focusCtor.newInstance("Test live objective " + study, act.invoke(null,
          actionCtor.newInstance(researchCtor.newInstance(BRANCH, id(study))), "native supplies ready"), null, urgency);
    }

    private static List<?> choices(final ResearchDirector director, final IColony colony, final List<?> focus) throws Exception
    {
        final var method = ResearchDirector.class.getDeclaredMethod("prioritizedResearch", IColony.class, List.class);
        method.setAccessible(true);
        return (List<?>) method.invoke(director, colony, focus);
    }

    private static Object property(final Object value, final String property) throws Exception
    {
        final var method = value.getClass().getDeclaredMethod(property);
        method.setAccessible(true);
        return method.invoke(value);
    }

    private static boolean contains(final List<?> choices, final String study) throws Exception
    {
        for (final var choice : choices) { if (id(study).equals(property(choice, "id"))) { return true; } }
        return false;
    }

    private static void set(final GameTestHelper test, final IColony colony, final String key, final String value)
    {
        final String error = ColonySettings.set(colony, ColonySettings.key(key), value, "Research policy GameTest", false);
        test.assertTrue(error == null, "Could not set " + key + ": " + error);
    }
}
