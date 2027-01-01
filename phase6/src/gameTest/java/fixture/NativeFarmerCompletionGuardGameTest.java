// GPL-3.0. Native completed-scan identity, authority, custody and real-clock controls.
package fixture;

import com.backwards.colonyautopilot.NativeFarmerDump;
import com.backwards.colonyautopilot.ProviderMilitary;
import com.backwards.colonyautopilot.api.MilitaryApi;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.buildings.HiringMode;
import com.minecolonies.api.colony.requestsystem.requestable.crafting.PublicCrafting;
import com.minecolonies.api.crafting.IRecipeStorage;
import com.minecolonies.api.crafting.ItemStorage;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.entity.ai.statemachine.AITarget;
import com.minecolonies.api.entity.ai.statemachine.basestatemachine.BasicStateMachine;
import com.minecolonies.api.entity.ai.statemachine.states.AIWorkerState;
import com.minecolonies.api.entity.ai.statemachine.tickratestatemachine.ITickingTransition;
import com.minecolonies.core.colony.buildingextensions.FarmField;
import com.minecolonies.core.colony.buildings.modules.BuildingExtensionsModule;
import com.minecolonies.core.colony.buildings.modules.BuildingModules;
import com.minecolonies.core.entity.ai.workers.production.agriculture.EntityAIWorkFarmer;
import com.minecolonies.core.entity.ai.workers.service.EntityAIWorkDeliveryman;
import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.IItemHandlerModifiable;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The shared setup earns one finite crop through the original native Farmer.
 * These controls then explicitly stage fields, authority and native states;
 * they do not claim that those control changes were naturally earned. Only an
 * actual original prepareForFarming invocation may publish a completion.
 * New production receipt types are referenced exclusively through Object and
 * reflection, so the complete fixture bundle remains discoverable on old54.
 */
@GameTestHolder("colonyautopilot_farmer_completion_guards")
@PrefixGameTestTemplate(false)
public final class NativeFarmerCompletionGuardGameTest
{
    private static final String RECEIPT = "colonyautopilot$scanCompletion";
    private record Setup(BlockPos offset, BlockPos previous, int cell, Object currentField,
                         Map<Object, Object> checked, List<ItemStack> bag, ItemStack seed, int actions) {}
    private record Custody(CompoundTag requests, CompoundTag job, List<Tag> bag, List<Tag> farm,
                           List<Tag> warehouse, List<Tag> courier, CompoundTag field, Object currentField,
                           BlockPos offset, BlockPos previous, Object workerState, Object actorState,
                           Object jobIdentity, Object aiIdentity, Object actorIdentity) {}

    @GameTest(template="colony", batch="native_farmer_completion_identity", timeoutTicks=4000)
    public static void onlyActualEarnedScanCompletionBindsOneOriginalNativeReturn(GameTestHelper test)
    {
        NativeFarmerResumeGameTest.open(test, 1, s -> run(() -> { identities(s); test.succeed(); }));
    }

    @GameTest(template="colony", batch="native_farmer_completion_authority", timeoutTicks=4000)
    public static void completedScanRetainsCurrentHungerAuthoritySeedKeepsAndNativeWorkCustody(GameTestHelper test)
    {
        NativeFarmerResumeGameTest.open(test, 2, s -> run(() -> { authority(s); test.succeed(); }));
    }

    @GameTest(template="colony", batch="native_farmer_completion_clock", timeoutTicks=30000)
    public static void realElapsedDayExpiresTheOriginalCompletionWithoutQueryRenewal(GameTestHelper test)
    {
        NativeFarmerResumeGameTest.open(test, 3, s -> run(() -> expiry(s)));
    }

    @GameTest(template="colony", batch="native_farmer_batch", timeoutTicks=4000)
    public static void activeBatchNeedsSurplusAndAnAuthorizedFedWorker(GameTestHelper test)
    {
        NativeFarmerResumeGameTest.open(test, 4, s -> run(() -> {
            test.assertTrue(!NativeFarmerDump.harvestBatch(s.work, true) && !NativeFarmerDump.scanField(s.work, s.field),
              "The first harvest must retain its ordinary interrupted scan");
            s.job.incrementActionsDone(15);
            test.assertTrue(!NativeFarmerDump.harvestBatch(s.work, true), "Actions alone cannot authorize a small haul");
            var bag = s.person.getInventory();
            for (int slot = 0; slot < bag.getSlots(); slot++) {
                if (bag.getStackInSlot(slot).isEmpty()) {
                    bag.setStackInSlot(slot, new ItemStack(Items.POTATO, 16));
                    break;
                }
            }
            final var before = snapshot(s);
            test.assertTrue(!NativeFarmerDump.harvestBatch(s.work, false) && NativeFarmerDump.harvestBatch(s.work, true)
              && NativeFarmerDump.scanField(s.work, s.field) && !NativeFarmerDump.readyNextPass(s.work, s.field)
              && before.equals(snapshot(s)), "A funded batch is observable without changing stock or inventing another ripe crop");
            s.field.setFieldStage(FarmField.Stage.HOED);
            test.assertTrue(NativeFarmerDump.readyNextPass(s.work, s.field), "Empty tilled soil with seed permits planting");
            s.person.setSaturation(5.999);
            test.assertTrue(!NativeFarmerDump.readyNextPass(s.work, s.field), "A hungry farmer cannot chain shifts");
            s.field.setFieldStage(FarmField.Stage.PLANTED);
            test.assertTrue(!NativeFarmerDump.harvestBatch(s.work, true), "Preserve the meal threshold");
            s.courier.setSaturation(5);
            test.assertTrue(NativeFarmerDump.harvestBatch(s.work, true) && !NativeFarmerDump.scanField(s.work, s.field)
               && !NativeFarmerDump.readyNextPass(s.work, s.field), "A hungry neighbor permits only returning the earned food");
            s.person.setSaturation(2.5);
            test.assertTrue(!NativeFarmerDump.harvestBatch(s.work, true), "The farmer's own critical meal takes precedence");
            s.person.setSaturation(6);
            NativeFarmerResumeGameTest.setting(s, "strategy.allowSpending", "false");
            test.assertTrue(!NativeFarmerDump.harvestBatch(s.work, true) && !NativeFarmerDump.scanField(s.work, s.field),
              "Withdrawal of delegated authority stops batching and scanning");
            test.succeed();
        }));
    }

    private static void identities(NativeFarmerResumeGameTest.Scene s) throws Exception
    {
        final var setup = setup(s);
        s.test.assertTrue(receipt(s) == null, "Actual harvested surplus alone is not a completed native scan");
        query(s, false, "No existing prepare completion means no optional return");
        state(s, AIWorkerState.PREPARING);
        final var before = snapshot(s);
        final var scan = method(NativeFarmerDump.class, "beginScan", EntityAIWorkFarmer.class, boolean.class, boolean.class)
          .invoke(null, s.work, true, false);
        s.test.assertTrue(scan != null && before.equals(snapshot(s)) && receipt(s) == null,
          "A read-only eligible scan candidate cannot publish or mutate a completion");
        final var incomplete = method(NativeFarmerDump.class, "completedScan", EntityAIWorkFarmer.class, scan.getClass(), boolean.class)
          .invoke(null, s.work, scan, false);
        s.test.assertTrue(incomplete == null && receipt(s) == null && before.equals(snapshot(s)),
          "Without an actually observed native exhausted stage advance no completion can be published");

        restore(s, setup);
        NativeFarmerResumeGameTest.field("didWork").setBoolean(s.work, false);
        s.test.assertTrue(NativeFarmerResumeGameTest.exhaust(s) == AIWorkerState.IDLE
          && NativeFarmerResumeGameTest.field("didWork").getBoolean(s.work)
          && NativeFarmerResumeGameTest.field("skippedState").getInt(s.work) == 0 && receipt(s) == null,
          "The fourth native empty-scan skip may set didWork, but cannot borrow it retroactively as earned-entry proof");

        final Object first = arm(s, setup);
        final long issued = issued(first);
        query(s, true, "The actual earned original scan permits its normal native return");
        query(s, true, "Repeated pure admission must not consume or renew the same native completion");
        s.test.assertTrue(receipt(s) == first && issued(receipt(s)) == issued, "Read-only checks retain the exact fixed receipt identity/time");

        final int actions = s.job.getActionsDone();
        s.job.incrementActionsDone();
        s.test.assertTrue(!current(s.work, first), "New native actions invalidate the prior completed pass");
        query(s, false, "An old completion cannot cover newer native work");
        s.job.clearActionsDone(); s.job.incrementActionsDone(actions);
        s.test.assertTrue(current(s.work, first), "The explicit restored action-count control must restore its actual premise");
        final var stage = s.field.getFieldStage(); s.field.setFieldStage(FarmField.Stage.PLANTED);
        query(s, false, "A changed native field stage invalidates completed work"); s.field.setFieldStage(stage);
        final var previous = s.farm.getPrevPos(); s.farm.setPrevPos(previous.east());
        query(s, false, "A changed previous native work position invalidates the receipt"); s.farm.setPrevPos(previous);
        s.farm.setWorkingOffset(BlockPos.ZERO); query(s, false, "An active new scan cursor cannot reuse the old completed pass"); s.farm.setWorkingOffset(null);
        s.field.resetOwningBuilding(); query(s, false, "A field no longer owned by the original Farm cannot authorize a return"); s.field.setBuilding(s.farm.getID());

        final var seed = seed(s).copy(); final var named = seed.copy(); named.set(DataComponents.CUSTOM_NAME, Component.literal("Changed field seed"));
        s.field.setSeed(named); query(s, false, "Field seed components must retain the exact completed-pass identity"); s.field.setSeed(seed);
        seed(s).setCount(64);
        final var noncanonical = snapshot(s);
        query(s, false, "A noncanonical stored native seed sample cannot be normalized by a read-only admission");
        s.test.assertTrue(seed(s).getCount() == 64 && noncanonical.equals(snapshot(s)), "Even the native keeper must not normalize the live64-count seed during refusal");
        seed(s).setCount(1); query(s, true, "Restored exact native seed identity reestablishes the unchanged control");

        final var stock = snapshot(s);
        s.test.assertTrue(want(s) && receipt(s) == null && !NativeFarmerResumeGameTest.pending(s) && stock.equals(snapshot(s)),
          "The existing native false-return seam consumes one receipt without moving items, selecting an AI state or writing native pending");
        s.test.assertTrue(!want(s), "The same completion cannot make a second native dump request");

        arm(s, setup); NativeFarmerResumeGameTest.field("shouldDumpInventory").setBoolean(s.work, true);
        s.test.assertTrue(want(s) && !NativeFarmerResumeGameTest.pending(s) && receipt(s) == null,
          "An already-true ordinary native return retains its result and retires the redundant completion");

        arm(s, setup);
        for (int slot = 0; slot < s.person.getInventory().getSlots(); slot++)
            if (s.person.getInventory().getStackInSlot(slot).isEmpty()) s.person.getInventory().setStackInSlot(slot, new ItemStack(Items.COBBLESTONE, 64));
        s.test.assertTrue(s.actor.getCitizenInventoryHandler().isInventoryFull(), "The full-bag short-circuit premise must be actually native true");
        final var held = receipt(s); final int wants = s.nativeDumpWants;
        s.test.assertTrue((boolean) method(s.work.getClass(), "inventoryNeedsDump").invoke(s.work)
          && s.nativeDumpWants == wants && receipt(s) == held,
          "The actual native inventory event must short-circuit before wantInventoryDumped");
        // Apply the condition's native target only as an explicit guard stage;
        // the separate physical case owns naturally scheduled movement/debits.
        state(s, AIWorkerState.INVENTORY_FULL); s.work.canGoIdle();
        s.test.assertTrue(receipt(s) == null && !current(s.work, held), "Observed native INVENTORY_FULL retires a receipt even when want was skipped");
        state(s, AIWorkerState.IDLE);
        s.test.assertTrue(receipt(s) == null, "Leaving a short-circuit dump cannot resurrect the old completion");

        arm(s, setup);
        final var originalJob = s.job; final var originalAI = s.work; final Object originalReceipt = receipt(s);
        final var workers = s.farm.getModule(BuildingModules.FARMER_CRAFT);
        workers.removeCitizen(s.person);
        s.test.assertTrue(workers.assignCitizen(s.person) && s.person.getJob() != originalJob,
          "The lifetime refusal uses a genuine replacement native job on the original actor");
        s.test.assertTrue(!current(originalAI, originalReceipt) && !NativeFarmerDump.shouldFinish(originalAI, false, false),
          "A completion remains bound to the original job/AI/actor assignment and cannot cross actual reassignment");
        LogUtils.getLogger().info("[FARMER COMPLETION GUARDS] PASS actual scan-only publication, earned-entry witness, fixed identity/action/field/seed, one native consumption, true/fullbag retirement, original-job lifetime");
    }

    private static void authority(NativeFarmerResumeGameTest.Scene s) throws Exception
    {
        final var setup = setup(s); final Object completion = arm(s, setup);
        s.test.assertTrue(workerSurplus(s) == s.earnedPotatoes && farmSurplus(s) == 0,
          "Actual earned crop is the only exportable stock above unchanged worker64 and Farm64 keeps");
        s.person.setSaturation(5.999); query(s, false, "A completed pass cannot bypass the existing food6 floor");
        s.person.setSaturation(6); query(s, true, "The existing exact food6 boundary remains sufficient"); s.person.setSaturation(35);
        final var bag = copies(s.person.getInventory());
        int remove = s.earnedPotatoes;
        for (int slot = s.person.getInventory().getSlots() - 1; slot >= 0 && remove > 0; slot--)
            if (s.person.getInventory().getStackInSlot(slot).is(Items.POTATO)) remove -= s.person.getInventory().extractItem(slot, remove, false).getCount();
        s.test.assertTrue(remove == 0 && NativeFarmerResumeGameTest.count(s.person.getInventory(), Items.POTATO) == 64,
          "The no-surplus control retains exactly the native64 worker seeds");
        query(s, false, "Changed physical seed custody invalidates completion");
        s.test.assertTrue(!NativeFarmerDump.shouldFinish(s.work, true, false), "Even a real native pending flag cannot export protected64 worker seeds");
        put(s.person.getInventory(), bag);
        s.person.setPaused(true); query(s, false, "Citizen pause remains binding"); s.person.setPaused(false);
        final var workers = s.farm.getModule(BuildingModules.FARMER_CRAFT);
        workers.setHiringMode(HiringMode.MANUAL); query(s, false, "Manual player employment remains binding"); workers.setHiringMode(HiringMode.AUTO);
        final var fields = s.farm.getModule(BuildingModules.FARMER_FIELDS);
        fields.setAssignManually(true); query(s, false, "Manual field control remains binding"); fields.setAssignManually(false);
        NativeFarmerResumeGameTest.setting(s, "strategy.allowSpending", "false"); query(s, false, "Explicit spending veto remains binding with optional strategy off");
        NativeFarmerResumeGameTest.setting(s, "strategy.allowSpending", "true");
        NativeFarmerResumeGameTest.setting(s, "growth.enabled", "false"); query(s, false, "Withdrawn ordinary growth authority remains binding");
        NativeFarmerResumeGameTest.setting(s, "growth.enabled", "true");

        final var policy = method(MilitaryConsumerGameTest.class, "select", GameTestHelper.class, IColony.class, ServerPlayer.class)
          .invoke(null, s.test, s.colony, s.owner);
        final var person = method(policy.getClass(), "person", ICitizenData.class, MilitaryApi.Availability.class, boolean.class);
        person.invoke(policy, s.person, MilitaryApi.Availability.EXPEDITION_RESERVED, false); method(policy.getClass(), "changed").invoke(policy);
        s.test.assertTrue(ProviderMilitary.changeHold(s.person, MilitaryApi.CitizenOperation.ECONOMIC_WORK,
          s.job.getJobRegistryEntry().getKey(), s.farm.getID()) != null, "The selected actual provider must reserve this original Farmer");
        query(s, false, "Selected provider custody cannot be repurposed by a field-completion receipt");
        person.invoke(policy, s.person, MilitaryApi.Availability.LOCAL_DEFENDER, true); method(policy.getClass(), "changed").invoke(policy);

        final var constructor = Class.forName("com.backwards.colonyautopilot.RegistryRecipes").getDeclaredConstructor(); constructor.setAccessible(true);
        final var registry = constructor.newInstance(); final var templates = (List<?>) method(registry.getClass(), "forOutput", ServerLevel.class, ItemStack.class)
          .invoke(registry, s.level, new ItemStack(Items.BAKED_POTATO));
        Object nativeRecipe = null;
        for (final var candidate : templates)
            if (ResourceLocation.parse("minecraft:baked_potato").equals(method(candidate.getClass(), "id").invoke(candidate))) nativeRecipe = candidate;
        s.test.assertTrue(nativeRecipe != null, "Custody uses the installed actual native Potato smelting recipe");
        final var storage = (IRecipeStorage) method(nativeRecipe.getClass(), "storage", ServerLevel.class, List.class)
          .invoke(nativeRecipe, s.level, List.of(new ItemStack(Items.POTATO)));
        final var recipeToken = IColonyManager.getInstance().getRecipeManager().checkOrAddRecipe(storage);
        final var token = s.colony.getRequestManager().createRequest(s.farm.getRequester(), new PublicCrafting(new ItemStack(Items.BAKED_POTATO), 4, recipeToken));
        final var request = s.colony.getRequestManager().getRequestForToken(token);
        s.job.onTaskBeingScheduled(token);
        s.test.assertTrue(s.job.getAssignedTasksFromDataStore().contains(token), "The actual native request must enter scheduled custody");
        query(s, false, "Scheduled real recipe work retains its original input custody");
        s.job.onTaskBeingResolved(token);
        s.test.assertTrue(s.job.hasTask() && s.job.getTaskQueue().equals(List.of(token)), "The actual request must enter the native work queue");
        query(s, false, "Current queued native work cannot be replaced by an optional field return");
        s.job.onTaskDeletion(token);
        s.test.assertTrue(s.colony.getRequestManager().getRequestForToken(token) == request, "Guard queries must retain the actual request identity");
        query(s, true, "Releasing separate native work custody restores the same completed-pass control");
        s.test.assertTrue(receipt(s) == completion && workerSurplus(s) == s.earnedPotatoes && farmSurplus(s) == 0,
          "Authority/custody probes neither renew the receipt nor relax either native64 seed keep");
        LogUtils.getLogger().info("[FARMER COMPLETION GUARDS] PASS current food6, exact stock, pause/manual/spending/growth/provider and genuine native request custody; worker64/Farm64 unchanged");
    }

    private static void expiry(NativeFarmerResumeGameTest.Scene s) throws Exception
    {
        final Object completion = arm(s, setup(s)); final long started = issued(completion);
        final var stable = snapshot(s, false); final int prepares = s.prepareCalls; final int wants = s.nativeDumpWants;
        delayMachines(s); s.person.setPaused(true); s.courier.setPaused(true);
        s.test.runAfterDelay(23_999, () -> run(() -> {
            expiryPremise(s, stable, completion, prepares, wants, started, 23_999);
            s.person.setPaused(false); query(s, true, "The actual original completion remains usable at23999 elapsed ticks");
            query(s, true, "Repeated current-eligibility reads near expiry cannot renew the completion");
            s.test.assertTrue(receipt(s) == completion && issued(completion) == started, "Near-expiry reads retain the original timestamp and identity");
            s.person.setPaused(true);
            s.test.runAfterDelay(1, () -> run(() -> {
                expiryPremise(s, stable, completion, prepares, wants, started, 24_000);
                s.person.setPaused(false); query(s, true, "The fixed native-day horizon includes its actual24000th tick"); s.person.setPaused(true);
                s.test.runAfterDelay(1, () -> run(() -> {
                    expiryPremise(s, stable, completion, prepares, wants, started, 24_001);
                    s.person.setPaused(false); query(s, false, "The original completion expires at24001 actual world ticks");
                    s.test.assertTrue(!want(s) && receipt(s) == null, "An ordinary native request after expiry retires the stale receipt without changing itsfalse result");
                    LogUtils.getLogger().info("[FARMER COMPLETION GUARDS] PASS fixed real23999/24000/24001 lifetime; no clock mutation, scan rerun, stock mutation or query renewal");
                    s.test.succeed();
                }));
            }));
        }));
    }

    private static void expiryPremise(NativeFarmerResumeGameTest.Scene s, Custody stable, Object completion,
      int prepares, int wants, long start, long elapsed) throws Exception
    {
        s.test.assertTrue(s.level.getGameTime() - start == elapsed && receipt(s) == completion
          && issued(completion) == start && s.prepareCalls == prepares && s.nativeDumpWants == wants
          && stable.equals(snapshot(s, false)),
          "Real elapsed-clock staging must preserve the actual completion, original controllers, field, stock and native call counts through" + elapsed);
        s.test.assertTrue(!s.person.isAsleep() && !s.person.getCitizenDiseaseHandler().isSick()
          && NativeCookHungryContinuationGameTest.originalController(s.actor) == s.controller,
          "The declared isolated expiry stage must retain its original healthy awake native actor");
        s.person.setSaturation(35); s.person.setJustAte(true);
    }

    private static void delayMachines(NativeFarmerResumeGameTest.Scene s) throws Exception
    {
        for (final var actor : List.of(s.actor, s.carrier))
        {
            final Set<ITickingTransition<?>> transitions = Collections.newSetFromMap(new IdentityHashMap<>());
            for (final var name : List.of("transitionMap", "eventTransitionMap"))
            {
                final var map = (Map<?, ?>) field(BasicStateMachine.class, name).get(actor.getCitizenAI());
                s.test.assertTrue(map.size() <= 128, "Bound the explicit original-machine delay control");
                for (final var group : map.values()) for (final var transition : (List<?>) group)
                {
                    s.test.assertTrue(transition instanceof ITickingTransition<?>, "Delay only registered native ticking transitions");
                    transitions.add((ITickingTransition<?>) transition);
                }
            }
            s.test.assertTrue(!transitions.isEmpty() && transitions.size() <= 256, "Every original actor must expose bounded real native transitions");
            final int delay = Math.multiplyExact(30_000, Math.max(1, actor.getCitizenAI().getTickRate()));
            for (final var transition : transitions) transition.setTicksToUpdate(delay);
        }
    }

    private static Object arm(NativeFarmerResumeGameTest.Scene s, Setup initial) throws Exception
    {
        restore(s, initial);
        s.test.assertTrue(NativeFarmerResumeGameTest.exhaust(s) == AIWorkerState.IDLE, "The original preparation must actually returnIDLE after scanning the remaining field");
        state(s, AIWorkerState.IDLE);
        final Object completion = receipt(s);
        s.test.assertTrue(completion != null && current(s.work, completion) && !NativeFarmerResumeGameTest.pending(s)
          && s.field.getFieldStage() == FarmField.Stage.EMPTY && s.farm.getWorkingOffset() == null
          && s.farm.getModule(BuildingModules.FARMER_FIELDS).getCurrentExtension() == null
          && s.job.getActionsDone() == initial.actions(),
          "Only the actual earned native scan completion may arm while preserving native pending/action/field results");
        query(s, true, "The real completed scan must pass its positive native admission premise");
        return completion;
    }

    @SuppressWarnings("unchecked")
    private static Setup setup(NativeFarmerResumeGameTest.Scene s) throws Exception
    {
        final var fields = s.farm.getModule(BuildingModules.FARMER_FIELDS);
        return new Setup(s.farm.getWorkingOffset(), s.farm.getPrevPos(), s.farm.getCell(),
          field(BuildingExtensionsModule.class, "currentExtensionId").get(fields),
          Map.copyOf((Map<Object, Object>) field(BuildingExtensionsModule.class, "checkedExtensions").get(fields)),
          copies(s.person.getInventory()), seed(s).copy(), s.job.getActionsDone());
    }

    @SuppressWarnings("unchecked")
    private static void restore(NativeFarmerResumeGameTest.Scene s, Setup initial) throws Exception
    {
        // Explicit synchronous test staging restores the same earned stock and
        // actual actors. No artificial Completion/Scan object is ever stored.
        field(s.work.getClass(), RECEIPT).set(s.work, null);
        field(s.work.getClass(), "colonyautopilot$finishingDump").setBoolean(s.work, false);
        NativeFarmerResumeGameTest.field("shouldDumpInventory").setBoolean(s.work, false);
        NativeFarmerResumeGameTest.field("didWork").setBoolean(s.work, true);
        NativeFarmerResumeGameTest.field("skippedState").setInt(s.work, 3);
        s.job.clearActionsDone(); s.job.incrementActionsDone(initial.actions());
        s.field.setBuilding(s.farm.getID()); s.field.setSeed(initial.seed()); s.field.setFieldStage(FarmField.Stage.PLANTED);
        final var fields = s.farm.getModule(BuildingModules.FARMER_FIELDS);
        field(BuildingExtensionsModule.class, "currentExtensionId").set(fields, initial.currentField());
        final var checked = (Map<Object, Object>) field(BuildingExtensionsModule.class, "checkedExtensions").get(fields);
        checked.clear(); checked.putAll(initial.checked());
        s.farm.setCell(initial.cell()); s.farm.setWorkingOffset(initial.offset()); s.farm.setPrevPos(initial.previous());
        put(s.person.getInventory(), initial.bag()); s.person.setPaused(false); s.person.setSaturation(35); s.person.setJustAte(true);
        state(s, AIWorkerState.FARMER_HARVEST);
    }

    private static void query(NativeFarmerResumeGameTest.Scene s, boolean expected, String reason) throws Exception
    {
        final var before = snapshot(s); final Object original = receipt(s); final long time = original == null ? -1 : issued(original);
        final boolean actual = NativeFarmerDump.shouldFinish(s.work, false, false);
        s.test.assertTrue(actual == expected, reason + ": actual=" + actual);
        s.test.assertTrue(before.equals(snapshot(s)) && receipt(s) == original && (original == null || issued(original) == time),
          reason + " must preserve native stock, requests, field, actors, job, AI and receipt identity/time");
    }

    private static Custody snapshot(NativeFarmerResumeGameTest.Scene s) throws Exception
    {
        return snapshot(s, true);
    }

    // Native fertilizer retry timers advance across a day. Keep the complete
    // request snapshot for each synchronous query, including at all three boundaries.
    private static Custody snapshot(NativeFarmerResumeGameTest.Scene s, boolean includeRequests) throws Exception
    {
        return new Custody(includeRequests ? s.colony.getRequestManager().serializeNBT(s.level.registryAccess()).copy() : new CompoundTag(),
          s.job.serializeNBT(s.level.registryAccess()).copy(), inventory(s, s.person.getInventory()), inventory(s, s.farm.getItemHandlerCap()),
          inventory(s, s.warehouse.getItemHandlerCap()), inventory(s, s.courier.getInventory()), s.field.serializeNBT(s.level.registryAccess()).copy(),
          s.farm.getModule(BuildingModules.FARMER_FIELDS).getCurrentExtension(), s.farm.getWorkingOffset(), s.farm.getPrevPos(),
          s.work.getState(), s.actor.getCitizenAI().getState(), s.person.getJob(), s.job.getWorkerAI(), s.person.getEntity().orElse(null));
    }
    private static Object receipt(NativeFarmerResumeGameTest.Scene s) throws Exception
    { return field(s.work.getClass(), RECEIPT).get(s.work); }
    private static long issued(Object completion) throws Exception { return (long) method(completion.getClass(), "issued").invoke(completion); }
    private static boolean current(EntityAIWorkFarmer ai, Object completion) throws Exception
    { return completion != null && (boolean) method(NativeFarmerDump.class, "current", EntityAIWorkFarmer.class, completion.getClass()).invoke(null, ai, completion); }
    private static boolean want(NativeFarmerResumeGameTest.Scene s) throws Exception
    { return (boolean) method(s.work.getClass(), "wantInventoryDumped").invoke(s.work); }
    private static ItemStack seed(NativeFarmerResumeGameTest.Scene s) throws Exception
    { return (ItemStack) field(FarmField.class, "seed").get(s.field); }
    private static void state(NativeFarmerResumeGameTest.Scene s, AIWorkerState state)
    { s.test.assertTrue(s.work.getStateAI().checkTransition(new AITarget<>(s.work.getState(), state, 0)) && s.work.getState() == state, "Stage the declared native worker control:" + state); }
    private static int workerSurplus(NativeFarmerResumeGameTest.Scene s)
    {
        final var kept = new ArrayList<ItemStorage>(); int total = 0;
        for (int slot = 0; slot < s.person.getInventory().getSlots(); slot++)
        { final var stack = s.person.getInventory().getStackInSlot(slot); if (stack.is(Items.POTATO)) total += s.farm.buildingRequiresCertainAmountOfItem(stack, kept, true, s.job.getJobRegistryEntry()); }
        return total;
    }
    private static int farmSurplus(NativeFarmerResumeGameTest.Scene s)
    {
        final var kept = new ArrayList<ItemStorage>(); int total = 0; final var inventory = s.farm.getItemHandlerCap();
        for (int slot = 0; slot < inventory.getSlots(); slot++)
        { final var stack = inventory.getStackInSlot(slot); if (stack.is(Items.POTATO)) total += EntityAIWorkDeliveryman.workerRequiresItem(s.farm, stack, kept); }
        return total;
    }
    private static List<Tag> inventory(NativeFarmerResumeGameTest.Scene s, IItemHandler bag)
    { final var result = new ArrayList<Tag>(); for (int slot = 0; slot < bag.getSlots(); slot++) result.add(bag.getStackInSlot(slot).saveOptional(s.level.registryAccess()).copy()); return List.copyOf(result); }
    private static List<ItemStack> copies(IItemHandler bag)
    { final var result = new ArrayList<ItemStack>(); for (int slot = 0; slot < bag.getSlots(); slot++) result.add(bag.getStackInSlot(slot).copy()); return List.copyOf(result); }
    private static void put(IItemHandlerModifiable bag, List<ItemStack> stacks)
    { for (int slot = 0; slot < bag.getSlots(); slot++) bag.setStackInSlot(slot, stacks.get(slot).copy()); }
    private static Field field(Class<?> owner, String name) throws NoSuchFieldException
    {
        for (var type = owner; type != null; type = type.getSuperclass())
            try { final var result = type.getDeclaredField(name); result.setAccessible(true); return result; }
            catch (NoSuchFieldException ignored) { }
        throw new NoSuchFieldException(owner.getName() + "." + name);
    }
    private static Method method(Class<?> owner, String name, Class<?>... parameters) throws NoSuchMethodException
    {
        for (var type = owner; type != null; type = type.getSuperclass())
            try { final var result = type.getDeclaredMethod(name, parameters); result.setAccessible(true); return result; }
            catch (NoSuchMethodException ignored) { }
        throw new NoSuchMethodException(owner.getName() + "." + name);
    }
    @FunctionalInterface private interface Checked { void run() throws Exception; }
    private static void run(Checked body)
    { try { body.run(); } catch (Throwable error) { throw NativeFarmerResumeGameTest.failure(error); } }
}
