// GPL-3.0. This fixture is loaded only by the headless GameTest run.
package fixture;

import com.backwards.colonyautopilot.ColonySettings;
import com.backwards.colonyautopilot.GrowthDirector;
import com.backwards.colonyautopilot.api.AddonApi;
import com.ldtteam.structurize.storage.StructurePacks;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.buildings.HiringMode;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.workorders.WorkOrderType;
import com.minecolonies.api.research.IGlobalResearchTree;
import com.minecolonies.api.research.ILocalResearch;
import com.minecolonies.api.research.ILocalResearchTree;
import com.minecolonies.api.research.util.ResearchState;
import com.minecolonies.api.tileentities.AbstractTileEntityColonyBuilding;
import com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingTownHall;
import com.minecolonies.core.colony.workorders.WorkOrderBuilding;
import com.minecolonies.core.network.messages.server.colony.WorkOrderChangeMessage;
import com.minecolonies.core.tileentities.TileEntityRack;
import com.mojang.authlib.GameProfile;
import io.netty.buffer.Unpooled;
import net.minecraft.commands.CommandSource;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.items.IItemHandler;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

@GameTestHolder("colonyautopilot_emergency")
@PrefixGameTestTemplate(false)
public final class NativeStrategicGovernorGameTests
{
    private static final Logger LOGGER = LoggerFactory.getLogger(NativeStrategicGovernorGameTests.class);
    private static final String PACK = "Caledonia";
    private static final ResourceLocation TECHNOLOGY = ResourceLocation.parse("minecolonies:technology");
    private static final ResourceLocation WOODWORK = ResourceLocation.parse("minecolonies:technology/woodwork");
    private static final ResourceLocation HITTING_IRON = ResourceLocation.parse("minecolonies:technology/hittingiron");
    private static final ResourceLocation CIVILIAN = ResourceLocation.parse("minecolonies:civilian");
    private static final ResourceLocation STAMINA = ResourceLocation.parse("minecolonies:civilian/stamina");
    private static final ResourceLocation ADDON_WOODWORK = ResourceLocation.fromNamespaceAndPath(ColonyGameTests.NAMESPACE, "woodwork_verification");
    private static final ResourceLocation ADDON_LOCKED = ResourceLocation.fromNamespaceAndPath(ColonyGameTests.NAMESPACE, "locked_verification");

    @GameTest(template = "colony", batch = "native_addon_research", timeoutTicks = 4200)
    public static void authorizedAddonCompletesNativeWoodworkAndLeavesLockedResearchUnstarted(final GameTestHelper test)
    {
        final var globals = IGlobalResearchTree.getInstance();
        final var woodwork = globals.getResearch(TECHNOLOGY, WOODWORK);
        final var hittingIron = globals.getResearch(TECHNOLOGY, HITTING_IRON);
        if (StructurePacks.getStructurePack(PACK) == null || woodwork == null || hittingIron == null)
        {
            test.runAfterDelay(10, () -> authorizedAddonCompletesNativeWoodworkAndLeavesLockedResearchUnstarted(test));
            return;
        }
        final var level = test.getLevel();
        final var center = test.absolutePos(new BlockPos(3, 1, 3));
        final var manager = IColonyManager.getInstance();
        final var owner = FakePlayerFactory.get(level, new GameProfile(UUID.fromString("4fc36d9c-7545-4526-acc6-77498ea453de"), "AddonStudyOwner"));
        owner.setPos(center.getX() + 0.5, center.getY(), center.getZ() + 0.5);
        final var colony = manager.createColony(level, center, owner, "Disposable native addon research", PACK);
        test.assertTrue(colony != null, "Could not register the addon research colony");
        boolean started = false;
        try
        {
            set(test, colony, "growth.enabled", "false");
            set(test, colony, "growth.buildPaths", "false");
            set(test, colony, "autoupgrade.enabled", "false");
            set(test, colony, "tweaks.villageGolem", "false");
            set(test, colony, "economy.progressionMode", "false");
            set(test, colony, "planning.realisticProgression", "true");
            set(test, colony, "production.enabled", "false");
            set(test, colony, "providence.enabled", "false");
            set(test, colony, "research.autoResearch", "true");
            set(test, colony, "research.fullTree", "true");
            set(test, colony, "strategy.policy", "education");
            set(test, colony, "strategy.mode", "advisory");
            set(test, colony, "strategy.enabled", "true");
            hut(test, colony, ModBlocks.blockHutTownHall, center, "fundamentals/townhall", 2);
            final var moveIn = colony.getSettings().getSetting(BuildingTownHall.MOVE_IN);
            if (moveIn.getValue()) { moveIn.trigger(); }
            final var university = hut(test, colony, ModBlocks.blockHutUniversity, center.south(4), "education/university", 2);
            final var researchers = university.getModule(WorkerBuildingModule.class);
            researchers.setHiringMode(HiringMode.MANUAL);
            staff(test, colony, university, researchers, university.getID().east());
            staff(test, colony, university, researchers, university.getID().east().south());
            hut(test, colony, ModBlocks.blockHutLumberjack, center.east(6), "fundamentals/lumberjack", 3);
            hut(test, colony, ModBlocks.blockHutMiner, center.west(4).south(4), "fundamentals/miner", 1);
            test.assertTrue(woodwork.getResearchRequirements().stream().allMatch(requirement -> requirement.isFulfilled(colony))
                && hittingIron.getResearchRequirements().stream().anyMatch(requirement -> !requirement.isFulfilled(colony)),
              "Woodwork must be eligible and Hitting Iron must be truly grey-locked");

            final var stock = rack(test, university);
            test.assertTrue(stock.insertItem(0, new ItemStack(Items.OAK_PLANKS, 64), false).isEmpty()
                && stock.insertItem(1, new ItemStack(Items.ANVIL), false).isEmpty(), "Could not stock native University research materials");
            final var access = ColonyGameTests.researchAddon;
            test.assertTrue(access != null, "The native GameTest mod did not receive scoped SDK access");
            final var ref = new AddonApi.ColonyRef(colony.getDimension().location(), colony.getID());
            final var wanted = new AddonApi.Request(ref, ADDON_WOODWORK, 100, new AddonApi.Research(TECHNOLOGY, WOODWORK), null, List.of());
            final var locked = new AddonApi.Request(ref, ADDON_LOCKED, 95, new AddonApi.Research(TECHNOLOGY, HITTING_IRON), null, List.of());
            test.assertTrue(access.submit(wanted).state() == AddonApi.State.REJECTED, "The SDK admitted research before the owner granted consent");
            final var source = level.getServer().createCommandSourceStack().withLevel(level).withEntity(owner).withPermission(0).withSource(CommandSource.NULL);
            final int granted = level.getServer().getCommands().getDispatcher().execute(
              "colonyautopilot addons authorize " + ColonyGameTests.NAMESPACE + " research " + colony.getID(), source);
            test.assertTrue(granted == 1 && access.submit(wanted).state() == AddonApi.State.ACCEPTED
                && access.submit(locked).state() == AddonApi.State.ACCEPTED, "The owner could not authorize native SDK research review");
            final var scenario = new AddonResearchScenario(test, colony, owner, stock, access, wanted, locked);
            test.runAfterDelay(20, scenario::tick);
            started = true;
        }
        catch (final CommandSyntaxException failure)
        {
            throw new IllegalStateException("Could not authorize the SDK through the native command", failure);
        }
        finally
        {
            if (!started)
            {
                manager.deleteColonyByWorld(colony.getID(), false, level);
            }
        }
    }

    private record AddonResearchScenario(GameTestHelper test, IColony colony, ServerPlayer owner, IItemHandler stock, AddonApi.Access access,
                                         AddonApi.Request wanted, AddonApi.Request locked)
    {
        private void tick()
        {
            boolean pending = false;
            try
            {
                colony.getPackageManager().getCloseSubscribers().add(owner);
                final var studies = colony.getResearchManager().getResearchTree();
                final var result = access.status(wanted.colony(), wanted.id());
                final var waiting = access.status(locked.colony(), locked.id());
                final var running = studies.getResearch(TECHNOLOGY, WOODWORK);
                test.assertTrue(studies.getResearch(TECHNOLOGY, HITTING_IRON) == null
                    && stock.getStackInSlot(1).is(Items.ANVIL) && stock.getStackInSlot(1).getCount() == 1,
                  "A grey-locked native study began or consumed its anvil");
                if (test.getTick() < 420)
                {
                    test.assertTrue(running == null && stock.getStackInSlot(0).getCount() == 64,
                      "Colony consent spent materials without Advisory approval for the exact objective");
                }
                else if (running == null && test.getTick() < 680)
                {
                    final var candidates = strategy(colony, "list");
                    final var ready = candidates.lines().stream().filter(line -> line.startsWith("research-")
                      && line.contains(wanted.id().toString()) && line.contains(" · ready · ")).findFirst();
                    if (ready.isPresent())
                    {
                        final String proposal = ready.orElseThrow().split(" · ", 2)[0];
                        final var approved = strategy(colony, "approve " + proposal);
                        test.assertTrue(approved.code() == 1, "Advisory Governor did not approve the exact SDK proposal: " + approved);
                    }
                }
                if (running != null)
                {
                    test.assertTrue(stock.getStackInSlot(0).isEmpty(), "The University did not consume exactly 64 real planks");
                    if (result.state() == AddonApi.State.STARTED && running.getState() == ResearchState.IN_PROGRESS)
                    {
                        final int duration = IGlobalResearchTree.getInstance().getBranchData(TECHNOLOGY).getBaseTime(running.getDepth());
                        running.setProgress(duration - 1);
                    }
                    if (result.state() == AddonApi.State.COMPLETED && running.getState() == ResearchState.FINISHED)
                    {
                        final var global = IGlobalResearchTree.getInstance().getResearch(TECHNOLOGY, WOODWORK);
                        test.assertTrue(studies.hasCompletedResearch(WOODWORK) && global.getEffects().stream().allMatch(effect ->
                            colony.getResearchManager().getResearchEffects().getEffectStrength(effect.getId()) >= effect.getEffect()),
                          "The native University did not apply Woodwork's unlock");
                        test.assertTrue(waiting.state() == AddonApi.State.BLOCKED && waiting.detail().contains("prerequisite"),
                          "The SDK did not report why the locked study stayed unstarted: " + waiting);
                        test.assertTrue(access.submit(wanted).state() == AddonApi.State.COMPLETED && stock.getStackInSlot(0).isEmpty(),
                          "Retry did not preserve completion or consumed further stock");
                        LOGGER.info("[ADDON RESEARCH FIXTURE] PASS: an authorized SDK request received Advisory project approval, consumed 64 planks and completed Woodwork; grey-locked Hitting Iron retained its anvil.");
                        test.succeed();
                        return;
                    }
                }
                if (test.getTick() >= 3800)
                {
                    test.assertTrue(false, "Native SDK study did not complete: " + result + " · locked: " + waiting + " · " + strategy(colony, "list"));
                }
                test.runAfterDelay(20, this::tick);
                pending = true;
            }
            finally
            {
                if (!pending)
                {
                    IColonyManager.getInstance().deleteColonyByWorld(colony.getID(), false, test.getLevel());
                }
            }
        }
    }

    @GameTest(template = "colony", batch = "native_strategic_governor", timeoutTicks = 5100)
    public static void governorDelegationRespectsNativeResearchAndExistingWork(final GameTestHelper test)
    {
        final var globals = IGlobalResearchTree.getInstance();
        final var woodwork = globals.getResearch(TECHNOLOGY, WOODWORK);
        final var stamina = globals.getResearch(CIVILIAN, STAMINA);
        if (StructurePacks.getStructurePack(PACK) == null || woodwork == null || stamina == null)
        {
            test.runAfterDelay(10, () -> governorDelegationRespectsNativeResearchAndExistingWork(test));
            return;
        }
        final var level = test.getLevel();
        final var center = test.absolutePos(new BlockPos(3, 1, 3));
        final var manager = IColonyManager.getInstance();
        final var owner = FakePlayerFactory.get(level, new GameProfile(UUID.fromString("a1ed1867-35b7-4277-b9c9-1d850ee56a31"), "GovernorFixture"));
        owner.setPos(center.getX() + 0.5, center.getY(), center.getZ() + 0.5);
        final var colony = manager.createColony(level, center, owner, "Disposable strategic governor", PACK);
        test.assertTrue(colony != null, "Could not register disposable native colony");
        // Exercise explicit Sawmill plan approvals regardless of the server's default selector.
        set(test,colony,"growth.needsDriven","false");
        boolean started = false;
        try
        {
            set(test, colony, "growth.enabled", "false");
            set(test, colony, "growth.buildPaths", "false");
            set(test, colony, "autoupgrade.enabled", "false");
            set(test, colony, "tweaks.villageGolem", "false");
            set(test, colony, "economy.progressionMode", "false");
            set(test, colony, "planning.realisticProgression", "true");
            set(test, colony, "planning.researchAware", "true");
            set(test, colony, "planning.lookahead", "16");
            set(test, colony, "production.enabled", "false");
            set(test, colony, "providence.enabled", "false");
            set(test, colony, "research.autoResearch", "true");
            set(test, colony, "research.fullTree", "true");

            hut(test, colony, ModBlocks.blockHutTownHall, center, "fundamentals/townhall", 2);
            final var moveIn = colony.getSettings().getSetting(BuildingTownHall.MOVE_IN);
            if (moveIn.getValue())
            {
                moveIn.trigger();
            }
            final var university = hut(test, colony, ModBlocks.blockHutUniversity, center.south(4), "education/university", 2);
            final var researchers = university.getModule(WorkerBuildingModule.class);
            researchers.setHiringMode(HiringMode.MANUAL);
            staff(test, colony, university, researchers, university.getID().east());
            staff(test, colony, university, researchers, university.getID().east().south());
            for (int index = 0; index < 5; index++)
            {
                civilian(test, colony, university.getID().west()).getEntity().orElseThrow().setNoAi(true);
            }
            final var rack = rack(test, university);
            hut(test, colony, ModBlocks.blockHutLumberjack, center.east(6), "fundamentals/lumberjack", 1);
            final var mine = hut(test, colony, ModBlocks.blockHutMiner, center.west(4).south(4), "fundamentals/miner", 3);
            final var order = WorkOrderBuilding.create(WorkOrderType.UPGRADE, mine);
            colony.getWorkManager().addWorkOrder(order, false);
            test.assertTrue(colony.getWorkManager().getWorkOrder(order.getID()) == order, "Native Mine upgrade did not register");
            // Represent a preexisting native study without waiting for a separate gameplay session to start it.
            final var studies = colony.getResearchManager().getResearchTree();
            stamina.startResearch(studies);
            final var existingResearch = studies.getResearch(CIVILIAN, STAMINA);
            test.assertTrue(existingResearch != null, "Native study did not register");
            test.assertTrue(woodwork.getResearchRequirements().stream().anyMatch(requirement -> !requirement.isFulfilled(colony)),
              "Controlled level-one Forester did not reproduce the native Woodwork prerequisite");
            test.assertTrue(rack.insertItem(1, new ItemStack(Items.ANVIL), false).isEmpty(),
              "Could not stock the native University for the alternative Blacksmith research");
            test.assertTrue(governorStatus(colony).isEmpty(), "Governor was not opt-in for an existing colony");
            set(test, colony, "strategy.policy", "education");
            set(test, colony, "strategy.mode", "advisory");
            set(test, colony, "strategy.enabled", "true");

            final var scenario = new ResearchScenario(test, colony, owner, center, rack, order, existingResearch);
            test.runAfterDelay(20, scenario::tick);
            started = true;
        }
        finally
        {
            if (!started)
            {
                manager.deleteColonyByWorld(colony.getID(), false, level);
            }
        }
    }

    @GameTest(template = "colony", batch = "native_strategic_upgrade_approval", timeoutTicks = 4300)
    public static void governorUpgradeApprovalFilesOnlyItsExactNativeOrder(final GameTestHelper test)
    {
        if (StructurePacks.getStructurePack(PACK) == null)
        {
            test.runAfterDelay(10, () -> governorUpgradeApprovalFilesOnlyItsExactNativeOrder(test));
            return;
        }
        final var level = test.getLevel();
        final var center = test.absolutePos(new BlockPos(3, 1, 3));
        final var manager = IColonyManager.getInstance();
        final var owner = FakePlayerFactory.get(level, new GameProfile(UUID.fromString("03eba80c-af87-4af4-af40-a0911a9999f9"), "GovernorUpgrade"));
        owner.setPos(center.getX() + 0.5, center.getY(), center.getZ() + 0.5);
        final var colony = manager.createColony(level, center, owner, "Disposable strategic upgrade", PACK);
        test.assertTrue(colony != null, "Could not register the native upgrade colony");
        // Exercise explicit Sawmill plan approvals regardless of the server's default selector.
        set(test,colony,"growth.needsDriven","false");
        boolean started = false;
        try
        {
            set(test, colony, "growth.enabled", "false");
            set(test, colony, "growth.buildPaths", "false");
            set(test, colony, "autoupgrade.enabled", "true");
            set(test, colony, "tweaks.villageGolem", "false");
            set(test, colony, "economy.progressionMode", "false");
            set(test, colony, "planning.realisticProgression", "true");
            set(test, colony, "planning.researchAware", "true");
            set(test, colony, "planning.lookahead", "16");
            // This fixture exercises native supply requests after admission. Bill-of-material waits have separate tests.
            set(test, colony, "planning.constructionPreflight", "false");
            set(test, colony, "production.enabled", "false");
            set(test, colony, "providence.enabled", "false");
            set(test, colony, "research.autoResearch", "true");
            set(test, colony, "strategy.policy", "education");
            set(test, colony, "strategy.mode", "advisory");
            set(test, colony, "strategy.enabled", "true");
            hut(test, colony, ModBlocks.blockHutTownHall, center, "fundamentals/townhall", 2);
            final var moveIn = colony.getSettings().getSetting(BuildingTownHall.MOVE_IN);
            if (moveIn.getValue())
            {
                moveIn.trigger();
            }
            final var university = hut(test, colony, ModBlocks.blockHutUniversity, center.south(4), "education/university", 1);
            for (int index = 0; index < 5; index++)
            {
                civilian(test, colony, university.getID().west()).getEntity().orElseThrow().setNoAi(true);
            }
            final var builder = hut(test, colony, ModBlocks.blockHutBuilder, center.east(4), "fundamentals/builder", 2);
            final var builderWorkers = builder.getModule(WorkerBuildingModule.class);
            builderWorkers.setHiringMode(HiringMode.MANUAL);
            final var builderCitizen = civilian(test, colony, builder.getID().north());
            test.assertTrue(builderWorkers.assignCitizen(builderCitizen), "Could not staff the native Builder's Hut");
            builderCitizen.getEntity().orElseThrow().setNoAi(true);
            final var forester = hut(test, colony, ModBlocks.blockHutLumberjack, center.east(8), "fundamentals/lumberjack", 1);
            final var mine = hut(test, colony, ModBlocks.blockHutMiner, center.west(4).south(4), "fundamentals/miner", 1);
            civilian(test, colony, university.getID().north().east()).getEntity().orElseThrow().setNoAi(true);
            final var rack = rack(test, university);
            test.assertTrue(rack.insertItem(0, new ItemStack(Items.OAK_PLANKS, 64), false).isEmpty(), "Could not stock the untouched University supply");
            final var scenario = new UpgradeScenario(test, colony, owner, forester, mine, rack);
            test.runAfterDelay(20, scenario::tick);
            started = true;
        }
        finally
        {
            if (!started)
            {
                manager.deleteColonyByWorld(colony.getID(), false, level);
            }
        }
    }

    private static final class UpgradeScenario
    {
        private final GameTestHelper test;
        private final IColony colony;
        private final ServerPlayer owner;
        private final IBuilding forester;
        private final IBuilding mine;
        private final IItemHandler rack;
        private final long startedAt;
        private long cancelledAt;
        private String approval;
        private int stage;

        private UpgradeScenario(final GameTestHelper test, final IColony colony, final ServerPlayer owner,
          final IBuilding forester, final IBuilding mine, final IItemHandler rack)
        {
            this.test = test;
            this.colony = colony;
            this.owner = owner;
            this.forester = forester;
            this.mine = mine;
            this.rack = rack;
            this.startedAt = test.getTick();
        }

        private void tick()
        {
            boolean pending = false;
            try
            {
                colony.getPackageManager().getCloseSubscribers().add(owner);
                final long now = test.getTick() - startedAt;
                final var orders = colony.getWorkManager().getWorkOrdersOfType(WorkOrderBuilding.class);
                test.assertTrue(forester.getBuildingLevel() == 1 && mine.getBuildingLevel() == 1
                    && rack.getStackInSlot(0).is(Items.OAK_PLANKS) && rack.getStackInSlot(0).getCount() == 64,
                  "An advisory upgrade changed a building level or unrelated University stock");
                if (stage == 0 && now >= 720)
                {
                    test.assertTrue(orders.isEmpty(), "The governor filed native upgrades without player approval");
                    final var proposals = strategy(colony, "list");
                    approval = proposal(test, proposals, "upgrades", "ready", "sawmill", "lumberjack");
                    final String competing = proposal(test, proposals, "upgrades", "ready", "blacksmith", "mine");
                    test.assertTrue(!approval.equals(competing), "Two buildings shared a proposal ID");
                    final var result = strategy(colony, "approve " + approval);
                    test.assertTrue(result.code() == 1, "The native command did not approve the Forester: " + result);
                    stage++;
                }
                if (stage == 1 && !orders.isEmpty())
                {
                    test.assertTrue(orders.size() == 1, "Advisory approval filed more than one native work order");
                    final var order = orders.getFirst();
                    test.assertTrue(order.getWorkOrderType() == WorkOrderType.UPGRADE && order.getLocation().equals(forester.getID()) && order.getTargetLevel() == 2,
                      "Approval did not file the exact level-two Forester work order");
                    final var projects = strategy(colony, "list");
                    test.assertTrue(projects.lines().stream().anyMatch(line -> line.startsWith(approval + " · dispatched ·")),
                      "The accepted native work order was not recorded as dispatched: " + projects);
                    final var payload = cancellationPayload(test, colony, order);
                    try
                    {
                        new CancellationMessage(payload).onExecute(null, owner);
                    }
                    finally
                    {
                        payload.release();
                    }
                    test.assertTrue(colony.getWorkManager().getWorkOrder(order.getID()) == null, "Native owner could not cancel the exact work order");
                    final var history = strategy(colony, "history");
                    test.assertTrue(history.lines().stream().anyMatch(line -> line.startsWith(approval + " · cancelled ·")),
                      "Governor omitted the native cancellation from history: " + history);
                    cancelledAt = now;
                    stage++;
                }
                if (stage == 2 && now >= cancelledAt + 720)
                {
                    test.assertTrue(orders.isEmpty(), "Cancellation reused a consumed approval to recreate the native order");
                    LOGGER.info("[GOVERNOR UPGRADE FIXTURE] PASS: filed only the approved level-two Forester native work order. Mine and University stock stayed unchanged. Native cancellation entered history and did not recreate the order.");
                    test.succeed();
                    return;
                }
                test.assertTrue(now < 3700, "Exact upgrade approval did not reach the native work manager: " + strategy(colony, "list"));
                test.runAfterDelay(20, this::tick);
                pending = true;
            }
            finally
            {
                if (!pending)
                {
                    IColonyManager.getInstance().deleteColonyByWorld(colony.getID(), false, test.getLevel());
                }
            }
        }
    }

    /** Builds the native server payload without touching the client-only Town Hall view. */
    private static final class CancellationMessage extends WorkOrderChangeMessage
    {
        private CancellationMessage(final RegistryFriendlyByteBuf payload)
        {
            super(payload, TYPE);
        }
    }

    private static RegistryFriendlyByteBuf cancellationPayload(final GameTestHelper test, final IColony colony, final WorkOrderBuilding order)
    {
        final var buffer = new RegistryFriendlyByteBuf(Unpooled.buffer(128), test.getLevel().registryAccess());
        buffer.writeUtf(colony.getDimension().location().toString());
        buffer.writeInt(colony.getID());
        buffer.writeInt(order.getID());
        buffer.writeInt(order.getPriority());
        buffer.writeBoolean(true);
        return buffer;
    }

    @GameTest(template = "colony", batch = "native_strategic_approval", timeoutTicks = 5300)
    public static void governorApprovalStartsOnlyItsExactNativeStudyAndRecordsCompletion(final GameTestHelper test)
    {
        final var globals = IGlobalResearchTree.getInstance();
        final var woodwork = globals.getResearch(TECHNOLOGY, WOODWORK);
        final var hittingIron = globals.getResearch(TECHNOLOGY, HITTING_IRON);
        if (StructurePacks.getStructurePack(PACK) == null || woodwork == null || hittingIron == null)
        {
            test.runAfterDelay(10, () -> governorApprovalStartsOnlyItsExactNativeStudyAndRecordsCompletion(test));
            return;
        }
        final var level = test.getLevel();
        final var center = test.absolutePos(new BlockPos(3, 1, 3));
        final var manager = IColonyManager.getInstance();
        final var owner = FakePlayerFactory.get(level, new GameProfile(UUID.fromString("bab19e08-f26c-4e5b-b1ce-a83be693cd55"), "GovernorApproval"));
        owner.setPos(center.getX() + 0.5, center.getY(), center.getZ() + 0.5);
        final var colony = manager.createColony(level, center, owner, "Disposable strategic approval", PACK);
        test.assertTrue(colony != null, "Could not register the native approval colony");
        // Exercise explicit Sawmill plan approvals regardless of the server's default selector.
        set(test,colony,"growth.needsDriven","false");
        boolean started = false;
        try
        {
            set(test, colony, "growth.enabled", "false");
            set(test, colony, "growth.buildPaths", "false");
            set(test, colony, "autoupgrade.enabled", "false");
            set(test, colony, "tweaks.villageGolem", "false");
            set(test, colony, "economy.progressionMode", "false");
            set(test, colony, "planning.realisticProgression", "true");
            set(test, colony, "planning.researchAware", "true");
            set(test, colony, "planning.lookahead", "16");
            set(test, colony, "production.enabled", "false");
            set(test, colony, "providence.enabled", "false");
            set(test, colony, "research.autoResearch", "true");
            set(test, colony, "research.fullTree", "true");
            set(test, colony, "strategy.policy", "education");
            set(test, colony, "strategy.mode", "advisory");
            set(test, colony, "strategy.enabled", "true");
            hut(test, colony, ModBlocks.blockHutTownHall, center, "fundamentals/townhall", 2);
            final var moveIn = colony.getSettings().getSetting(BuildingTownHall.MOVE_IN);
            if (moveIn.getValue())
            {
                moveIn.trigger();
            }
            final var university = hut(test, colony, ModBlocks.blockHutUniversity, center.south(4), "education/university", 2);
            final var researchers = university.getModule(WorkerBuildingModule.class);
            researchers.setHiringMode(HiringMode.MANUAL);
            staff(test, colony, university, researchers, university.getID().east());
            staff(test, colony, university, researchers, university.getID().east().south());
            for (int index = 0; index < 5; index++)
            {
                civilian(test, colony, university.getID().west()).getEntity().orElseThrow().setNoAi(true);
            }
            hut(test, colony, ModBlocks.blockHutLumberjack, center.east(6), "fundamentals/lumberjack", 3);
            hut(test, colony, ModBlocks.blockHutMiner, center.west(4).south(4), "fundamentals/miner", 3);
            test.assertTrue(woodwork.getResearchRequirements().stream().allMatch(requirement -> requirement.isFulfilled(colony))
                && hittingIron.getResearchRequirements().stream().allMatch(requirement -> requirement.isFulfilled(colony)),
              "Scenario did not satisfy both studies' native building requirements");
            final var rack = rack(test, university);
            test.assertTrue(rack.insertItem(1, new ItemStack(Items.ANVIL), false).isEmpty(), "Could not stage native Hitting Iron supplies");
            final var scenario = new ApprovalScenario(test, colony, owner, rack);
            test.runAfterDelay(20, scenario::tick);
            started = true;
        }
        finally
        {
            if (!started)
            {
                manager.deleteColonyByWorld(colony.getID(), false, level);
            }
        }
    }

    private static final class ApprovalScenario
    {
        private final GameTestHelper test;
        private final IColony colony;
        private final ServerPlayer owner;
        private final IItemHandler rack;
        private final ILocalResearchTree studies;
        private final long startedAt;
        private long resumedAt;
        private String woodwork;
        private String hittingIron;
        private ILocalResearch running;
        private int stage;

        private ApprovalScenario(final GameTestHelper test, final IColony colony, final ServerPlayer owner, final IItemHandler rack)
        {
            this.test = test;
            this.colony = colony;
            this.owner = owner;
            this.rack = rack;
            this.studies = colony.getResearchManager().getResearchTree();
            this.startedAt = test.getTick();
        }

        private void tick()
        {
            boolean pending = false;
            try
            {
                colony.getPackageManager().getCloseSubscribers().add(owner);
                final long now = test.getTick() - startedAt;
                test.assertTrue(studies.getResearch(TECHNOLOGY, HITTING_IRON) == null && rack.getStackInSlot(1).is(Items.ANVIL),
                  "An approval consumed or started the unrelated native Hitting Iron research");
                if (stage == 0 && now >= 320)
                {
                    final var proposals = strategy(colony, "list");
                    woodwork = researchProposal(test, proposals, "blocked", "sawmill", "woodwork");
                    hittingIron = researchProposal(test, proposals, "ready", "blacksmith", "hitting iron");
                    test.assertTrue(!woodwork.equals(hittingIron), "Distinct native studies shared a proposal ID");
                    refuse("approve " + woodwork, "Approval was granted before the native University had Woodwork supplies");
                    refuse("approve research-unknown", "An unrecognized proposal ID was approved");
                    expectHeld(false);
                    test.assertTrue(rack.insertItem(0, new ItemStack(Items.OAK_PLANKS, 64), false).isEmpty(), "Could not restock native Woodwork supplies");
                    stage++;
                }
                if (stage == 1 && now >= 660)
                {
                    final var proposals = strategy(colony, "list");
                    test.assertTrue(researchProposal(test, proposals, "ready", "sawmill", "woodwork").equals(woodwork),
                      "Restocking changed the identity of the same native Woodwork proposal");
                    expectHeld(true);
                    accept("approve " + hittingIron);
                    accept("revoke " + hittingIron);
                    accept("reject " + woodwork);
                    refuse("approve " + woodwork, "A rejected project accepted a new approval before being resumed");
                    stage++;
                }
                if (stage == 2 && now >= 1380)
                {
                    expectHeld(true);
                    final var offered = strategy(colony, "list");
                    test.assertTrue(offered.lines().stream().anyMatch(row -> row.contains(woodwork + " · dismissed")),
                      "A fresh strategy review forgot the rejected native proposal");
                    accept("resume " + woodwork);
                    expectHeld(true);
                    accept("approve " + woodwork);
                    set(test, colony, "strategy.mode", "paused");
                    refuse("approve " + hittingIron, "A new project was approved while the governor was paused");
                    stage++;
                }
                if (stage == 3 && now >= 2100)
                {
                    expectHeld(true);
                    set(test, colony, "strategy.mode", "advisory");
                    resumedAt = now;
                    stage++;
                }
                if (stage == 4 && studies.getResearch(TECHNOLOGY, WOODWORK) != null)
                {
                    running = studies.getResearch(TECHNOLOGY, WOODWORK);
                    test.assertTrue(running.getState() == ResearchState.IN_PROGRESS && rack.getStackInSlot(0).isEmpty(),
                      "Approval did not start native Woodwork and consume its 64 planks exactly once");
                    // Skip the long research timer in the fixture only. MineColonies still performs the actual completion and applies the unlock.
                    final int duration = IGlobalResearchTree.getInstance().getBranchData(TECHNOLOGY).getBaseTime(running.getDepth());
                    running.setProgress(duration - 1);
                    stage++;
                }
                if (stage == 5 && now >= resumedAt + 1250 && running.getState() == ResearchState.FINISHED)
                {
                    final var global = IGlobalResearchTree.getInstance().getResearch(TECHNOLOGY, WOODWORK);
                    test.assertTrue(studies.hasCompletedResearch(WOODWORK) && global.getEffects().stream().allMatch(effect ->
                        colony.getResearchManager().getResearchEffects().getEffectStrength(effect.getId()) >= effect.getEffect()),
                      "The native University did not register completion and apply the Woodwork unlock");
                    final var history = strategy(colony, "history");
                    final var completed = history.lines().stream().map(line -> line.toLowerCase(Locale.ROOT))
                      .anyMatch(line -> line.contains("complet") && (line.contains(woodwork) || line.contains("woodwork") || line.contains("sawmill")));
                    test.assertTrue(completed, "Governor history omitted native Woodwork completion: " + history);
                    final var decisions = com.backwards.colonyautopilot.ColonyJournal.history(colony);
                    test.assertTrue(decisions.stream().filter(line -> line.contains("Research completed · " + WOODWORK)).count() == 1
                        && decisions.stream().anyMatch(line -> line.contains("strategy.mode changed from paused to advisory by GameTest")),
                      "Dashboard history omitted the University completion or effective policy edit: " + decisions);
                    refuse("approve " + woodwork, "A completed single-use project could be approved again");
                    LOGGER.info("[GOVERNOR APPROVAL FIXTURE] PASS: refused stale and unready proposals, revoked Hitting Iron, paid 64 planks for the exact advisory Woodwork proposal, and recorded native completion without starting the unapproved study.");
                    test.succeed();
                    return;
                }
                test.assertTrue(now < 4750, "Governor approval did not complete the native research workflow: " + stage + " " + strategy(colony, "list"));
                test.runAfterDelay(20, this::tick);
                pending = true;
            }
            finally
            {
                if (!pending)
                {
                    IColonyManager.getInstance().deleteColonyByWorld(colony.getID(), false, test.getLevel());
                }
            }
        }

        private void expectHeld(final boolean stocked)
        {
            final var supplies = rack.getStackInSlot(0);
            test.assertTrue(studies.getResearch(TECHNOLOGY, WOODWORK) == null && (stocked
              ? supplies.is(Items.OAK_PLANKS) && supplies.getCount() == 64 : supplies.isEmpty()), "Woodwork started or its stock changed without a live approval");
        }

        private void accept(final String args)
        {
            final var result = strategy(colony, args);
            test.assertTrue(result.code() == 1, "Command did not accept " + args + " " + result);
        }

        private void refuse(final String args, final String message)
        {
            final var result = strategy(colony, args);
            test.assertTrue(result.code() == 0, message + " " + result);
        }
    }

    private static String researchProposal(final GameTestHelper test, final CommandResult result, final String state, final String firstTitle, final String secondTitle)
    {
        return proposal(test, result, "research", state, firstTitle, secondTitle);
    }

    private static String proposal(final GameTestHelper test, final CommandResult result, final String category,
      final String state, final String firstTitle, final String secondTitle)
    {
        final var matches = result.lines().stream().map(line -> line.toLowerCase(Locale.ROOT))
          .filter(line -> line.startsWith(category + "-") && line.contains(" · " + state + " · ") && (line.contains(firstTitle) || line.contains(secondTitle)))
          .map(line -> line.split(" · ", 2)[0]).toList();
        test.assertTrue(matches.size() == 1, "Could not locate one " + state + " native proposal for " + firstTitle + " from " + result);
        return matches.getFirst();
    }

    private static CommandResult strategy(final IColony colony, final String args)
    {
        final var level = (net.minecraft.server.level.ServerLevel) colony.getWorld();
        final List<String> lines = new ArrayList<>();
        final var feedback = new CommandSource()
        {
            @Override public void sendSystemMessage(final Component message) { lines.add(message.getString()); }
            @Override public boolean acceptsSuccess() { return true; }
            @Override public boolean acceptsFailure() { return true; }
            @Override public boolean shouldInformAdmins() { return false; }
        };
        final var server = level.getServer();
        final var source = server.createCommandSourceStack().withLevel(level).withSource(feedback).withPermission(2);
        try
        {
            final int code = server.getCommands().getDispatcher().execute("colonyautopilot strategy " + args + " " + colony.getID(), source);
            return new CommandResult(code, List.copyOf(lines));
        }
        catch (final CommandSyntaxException failure)
        {
            throw new IllegalStateException("Could not execute the native strategy command: " + args, failure);
        }
    }

    private record CommandResult(int code, List<String> lines) {}

    private static final class ResearchScenario
    {
        private final GameTestHelper test;
        private final IColony colony;
        private final ServerPlayer owner;
        private final BlockPos center;
        private final IItemHandler rack;
        private final WorkOrderBuilding order;
        private final ILocalResearch existingResearch;
        private final long startedAt;
        private int stage;
        private long autoAt = -1;

        private ResearchScenario(final GameTestHelper test, final IColony colony, final ServerPlayer owner, final BlockPos center,
          final IItemHandler rack, final WorkOrderBuilding order, final ILocalResearch existingResearch)
        {
            this.test = test;
            this.colony = colony;
            this.owner = owner;
            this.center = center;
            this.rack = rack;
            this.order = order;
            this.existingResearch = existingResearch;
            this.startedAt = test.getTick();
        }

        private void tick()
        {
            boolean pending = false;
            try
            {
                colony.getPackageManager().getCloseSubscribers().add(owner);
                final var studies = colony.getResearchManager().getResearchTree();
                test.assertTrue(colony.getWorkManager().getWorkOrder(order.getID()) == order, "Governor replaced the open native Mine upgrade");
                test.assertTrue(studies.getResearch(CIVILIAN, STAMINA) == existingResearch, "Governor replaced the original native study");
                final long now = test.getTick() - startedAt;
                if (stage == 0 && now >= 260)
                {
                    assertStatus(test, colony, "education", "advisory");
                    test.assertTrue(studies.getResearch(TECHNOLOGY, WOODWORK) == null, "Governor bypassed the cumulative Forester prerequisite");
                    assertGoal(test, colony, "blocked", "Sawmill");
                    assertGoal(test, colony, "recommendation", "Blacksmith");
                    test.assertTrue(rack.extractItem(1, 1, false).is(Items.ANVIL), "The competing advisory recommendation consumed its anvil");
                    hut(test, colony, ModBlocks.blockHutLumberjack, center.east(6).south(6), "fundamentals/lumberjack", 2);
                    final var requirements = IGlobalResearchTree.getInstance().getResearch(TECHNOLOGY, WOODWORK).getResearchRequirements();
                    test.assertTrue(requirements.stream().allMatch(requirement -> requirement.isFulfilled(colony)), "The native completed Forester levels do not satisfy Woodwork");
                    test.assertTrue(rack.insertItem(0, new ItemStack(Items.OAK_PLANKS, 64), false).isEmpty(),
                      "Could not stock the native University with Woodwork supplies");
                    stage++;
                }
                if (stage == 1 && now >= 980)
                {
                    assertStatus(test, colony, "education", "advisory");
                    assertGoal(test, colony, "recommendation", "Sawmill");
                    expectHeld(studies.getResearch(TECHNOLOGY, WOODWORK), "advisory");
                    set(test, colony, "strategy.policy", "defensive");
                    set(test, colony, "strategy.mode", "paused");
                    stage++;
                }
                if (stage == 2 && now >= 1700)
                {
                    assertStatus(test, colony, "defensive", "paused");
                    expectHeld(studies.getResearch(TECHNOLOGY, WOODWORK), "paused");
                    set(test, colony, "strategy.allowResearch", "false");
                    set(test, colony, "strategy.mode", "auto");
                    stage++;
                }
                if (stage == 3 && now >= 2420)
                {
                    assertStatus(test, colony, "defensive", "auto");
                    expectHeld(studies.getResearch(TECHNOLOGY, WOODWORK), "auto with research authority disabled");
                    set(test, colony, "strategy.allowResearch", "true");
                    autoAt = now;
                    stage++;
                }
                if (autoAt >= 0 && studies.getResearch(TECHNOLOGY, WOODWORK) != null)
                {
                    assertStatus(test, colony, "defensive", "auto");
                    test.assertTrue(rack.getStackInSlot(0).isEmpty(), "The automatic native start did not consume exactly 64 supplied oak planks");
                    set(test, colony, "strategy.enabled", "false");
                    test.assertTrue(governorStatus(colony).isEmpty() && studies.getResearch(TECHNOLOGY, WOODWORK) != null,
                      "Disabling the governor did not return to original planning status, or removed native research");
                    LOGGER.info("[GOVERNOR FIXTURE] PASS: research waited in advisory and paused modes and without research authority, then native Woodwork consumed 64 planks in Auto. Prior native order and study stayed registered.");
                    test.succeed();
                    return;
                }
                test.assertTrue(now <= 4450, "Auto did not resume the eligible native study: " + GrowthDirector.planningStatus(colony));
                test.runAfterDelay(20, this::tick);
                pending = true;
            }
            finally
            {
                if (!pending)
                {
                    IColonyManager.getInstance().deleteColonyByWorld(colony.getID(), false, test.getLevel());
                }
            }
        }

        private void expectHeld(final ILocalResearch woodwork, final String mode)
        {
            test.assertTrue(woodwork == null && rack.getStackInSlot(0).is(Items.OAK_PLANKS) && rack.getStackInSlot(0).getCount() == 64,
              "Governor started new native research or spent its materials in " + mode + " mode");
        }
    }

    private static List<String> governorStatus(final IColony colony)
    {
        return GrowthDirector.planningStatus(colony).stream().filter(line -> line.startsWith("Governor · ")).toList();
    }

    private static void assertStatus(final GameTestHelper test, final IColony colony, final String policy, final String mode)
    {
        final var lines = governorStatus(colony);
        test.assertTrue(lines.stream().map(line -> line.toLowerCase(Locale.ROOT)).anyMatch(line -> line.contains(policy) && line.contains(mode)),
          "Expected governor status with " + policy + " and " + mode + ", got " + lines);
    }

    private static void assertGoal(final GameTestHelper test, final IColony colony, final String state, final String title)
    {
        final var lines = governorStatus(colony);
        test.assertTrue(lines.stream().anyMatch(line -> line.startsWith("Governor · " + state + " · ") && line.contains(title)),
          "Expected " + title + " to appear as " + state + ", got " + lines);
    }

    private static void set(final GameTestHelper test, final IColony colony, final String key, final String value)
    {
        final String error = ColonySettings.set(colony, ColonySettings.key(key), value, "GameTest", false);
        test.assertTrue(error == null, "Could not set " + key + ": " + error);
    }

    static IItemHandler rack(final GameTestHelper test, final IBuilding building)
    {
        final var level = test.getLevel();
        final var rackPos = building.getID().north();
        level.setBlockAndUpdate(rackPos, ModBlocks.blockRack.defaultBlockState());
        building.registerBlockPosition(level.getBlockState(rackPos), rackPos, level);
        return ((TileEntityRack) level.getBlockEntity(rackPos)).getInventory();
    }

    static IBuilding hut(final GameTestHelper test, final IColony colony, final Block block, final BlockPos at,
      final String path, final int buildingLevel)
    {
        final var level = test.getLevel();
        level.getChunkAt(at);
        level.setBlockAndUpdate(at.below(), Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(at, block.defaultBlockState());
        final var tile = (AbstractTileEntityColonyBuilding) level.getBlockEntity(at);
        tile.setStructurePack(StructurePacks.getStructurePack(PACK));
        tile.setBlueprintPath(path + "1.blueprint");
        tile.setSchematicCorners(at.offset(-1, -1, -1), at.offset(1, 2, 1));
        final var building = colony.getServerBuildingManager().addNewBuilding(tile, level);
        test.assertTrue(building != null, "Could not register " + path);
        building.setBuildingLevel(buildingLevel);
        building.onUpgradeComplete(null, buildingLevel);
        return building;
    }

    static void staff(final GameTestHelper test, final IColony colony, final IBuilding university, final WorkerBuildingModule module,
      final BlockPos spawn)
    {
        final var citizen = civilian(test, colony, spawn);
        test.assertTrue(module.assignCitizen(citizen) && citizen.getWorkBuilding() == university, "Native University did not accept a fixture researcher");
    }

    private static com.minecolonies.api.colony.ICitizenData civilian(final GameTestHelper test, final IColony colony, final BlockPos spawn)
    {
        final var level = test.getLevel();
        level.setBlockAndUpdate(spawn.below(), Blocks.STONE.defaultBlockState());
        final var citizen = colony.getCitizenManager().createAndRegisterCivilianData();
        colony.getCitizenManager().spawnOrCreateCivilian(citizen, level, List.of(spawn), true);
        test.assertTrue(citizen.getEntity().isPresent(), "Native fixture citizen did not spawn");
        citizen.setSaturation(20);
        return citizen;
    }
}
