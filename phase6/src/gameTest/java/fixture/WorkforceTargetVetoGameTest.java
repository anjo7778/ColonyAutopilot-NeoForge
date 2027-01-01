// GPL-3.0. Staged native huts, adults and skills test staffing authority, not earned settlement growth.
package fixture;

import com.backwards.colonyautopilot.ColonySettings;
import com.backwards.colonyautopilot.GrowthDirector;
import com.backwards.colonyautopilot.ProviderMilitary;
import com.backwards.colonyautopilot.WorkforceDirector;
import com.backwards.colonyautopilot.api.AddonApi;
import com.backwards.colonyautopilot.api.MilitaryApi;
import com.ldtteam.structurize.storage.StructurePacks;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.buildings.HiringMode;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.core.colony.Colony;
import com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingTownHall;
import com.mojang.authlib.GameProfile;
import net.minecraft.commands.CommandSource;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestInfo;
import net.minecraft.gametest.framework.GameTestListener;
import net.minecraft.gametest.framework.GameTestRunner;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

@GameTestHolder("colonyautopilot_workforce_target")
@PrefixGameTestTemplate(false)
public final class WorkforceTargetVetoGameTest
{
    private static final Map<AddonApi.ColonyRef, Policy> POLICIES = new HashMap<>();

    /** Scoped through the real registered fixture provider and the colony owner's public grant. */
    private static final class Policy
    {
        final IColony colony;
        final BlockPos workplace;
        final ResourceLocation job;
        final Set<Integer> denied = new HashSet<>();
        final Set<Integer> reserved = new HashSet<>();
        final Map<Integer, Integer> targetChecks = new HashMap<>();
        int lateVeto;

        Policy(final IColony colony, final WorkerBuildingModule seat)
        {
            this.colony = colony;
            workplace = seat.getBuilding().getID();
            job = seat.getJobEntry().getKey();
        }

        MilitaryApi.Snapshot view()
        {
            return new MilitaryApi.Snapshot(MilitaryApi.VERSION, 0, colony.getWorld().getGameTime(), true, 0,
              List.of(), List.of(), List.of());
        }

        MilitaryApi.Decision decide(final MilitaryApi.CitizenQuery query)
        {
            final var actual = colony.getCitizenManager().getCivilian(query.citizen());
            if (actual == null || !actual.getUUID().equals(query.identity())) { return MilitaryApi.Decision.UNAVAILABLE; }
            if (reserved.contains(query.citizen())) { return deny("The provider retains this citizen's existing reservation"); }
            if (query.operation() == MilitaryApi.CitizenOperation.STAFF
                  && workplace.equals(query.target()) && job.equals(query.targetJob()))
            {
                final int calls = targetChecks.merge(query.citizen(), 1, Integer::sum);
                if (denied.contains(query.citizen())) { return deny("This native workplace is reserved for a different adult"); }
                if (query.citizen() == lateVeto && calls > 1) { return deny("A reservation appeared after candidate selection"); }
            }
            // A target-specific veto deliberately leaves the ordinary availability query allowed.
            return MilitaryApi.Decision.ALLOW;
        }

        int checks(final ICitizenData citizen) { return targetChecks.getOrDefault(citizen.getId(), 0); }
    }

    public static boolean hasPolicy(final AddonApi.ColonyRef colony) { return POLICIES.containsKey(colony); }
    public static Optional<MilitaryApi.Snapshot> military(final AddonApi.ColonyRef colony)
    {
        final var policy = POLICIES.get(colony);
        return policy == null ? Optional.empty() : Optional.of(policy.view());
    }
    public static MilitaryApi.Decision citizenChange(final AddonApi.ColonyRef colony, final MilitaryApi.CitizenQuery query)
    {
        final var policy = POLICIES.get(colony);
        return policy == null ? MilitaryApi.Decision.UNAVAILABLE : policy.decide(query);
    }

    @GameTest(template="colony", batch="workforce_target_ordinary", timeoutTicks=240)
    public static void ordinaryStaffingSkipsHigherScoredTargetVeto(final GameTestHelper test)
    {
        run(test, "ordinary", scene -> {
            final var crew = crew(scene);
            staff(scene);
            hiredLowerCandidate(crew);
            require(crew.policy().checks(crew.high()) > 0 && crew.policy().checks(crew.low()) >= 2,
              "Staffing must ask about the actual job and workplace before ranking and again at commitment");
        });
    }

    @GameTest(template="colony", batch="workforce_target_addon", timeoutTicks=240)
    public static void addonStaffingSkipsHigherScoredTargetVeto(final GameTestHelper test)
    {
        run(test, "addon", scene -> {
            final var crew = crew(scene);
            require(dispatch(scene, crew.seat()).state() == AddonApi.State.COMPLETED,
              "The actual addon staffing dispatch remained blocked behind a target-vetoed higher score");
            hiredLowerCandidate(crew);
            require(crew.policy().checks(crew.high()) > 0 && crew.policy().checks(crew.low()) >= 2,
              "Addon staffing bypassed either target-aware selection or the final live permission check");
        });
    }

    @GameTest(template="colony", batch="workforce_target_all_vetoed", timeoutTicks=240)
    public static void allVetoedCandidatesStayIdleUntilPermissionChanges(final GameTestHelper test)
    {
        run(test, "all-vetoed", scene -> {
            final var crew = crew(scene);
            crew.policy().denied.add(crew.low().getId());
            staff(scene);
            require(dispatch(scene, crew.seat()).state() == AddonApi.State.BLOCKED,
              "An all-vetoed native vacancy was reported as staffed");
            idle(crew.high()); idle(crew.low());
            require(crew.seat().getAssignedCitizen().isEmpty(), "An all-vetoed pool changed native employment");
            // No invalidation: citizen-change callbacks must be read live, never cached as grants or denials.
            crew.policy().denied.clear();
            staff(scene);
            require(crew.seat().hasAssignedCitizen(crew.high()) && crew.high().getWorkBuilding() == crew.seat().getBuilding(),
              "Releasing the reservation did not restore the best available native candidate");
            idle(crew.low());
        });
    }

    @GameTest(template="colony", batch="workforce_target_protected", timeoutTicks=240)
    public static void eligibleFallbackPreservesProtectedPausedInjuredReservedAndEmployedAdults(final GameTestHelper test)
    {
        run(test, "protected", scene -> {
            final var crew = crew(scene);
            final var protectedAdult = scene.citizen(-3, 3, crew.seat(), 30);
            require((boolean) method(WorkforceDirector.class, "setProtected", IColony.class, int.class, boolean.class)
              .invoke(workforce(), scene.colony(), protectedAdult.getId(), true), "Could not set native workforce protection");
            final var paused = scene.citizen(-4, 3, crew.seat(), 30); paused.setPaused(true);
            final var injured = scene.citizen(-5, 3, crew.seat(), 30);
            injured.getEntity().orElseThrow().setHealth(1);
            final var reserved = scene.citizen(-6, 3, crew.seat(), 30); crew.policy().reserved.add(reserved.getId());
            final var source = scene.hut(ModBlocks.blockHutLumberjack, -10, 0, "fundamentals/lumberjack");
            final var sourceSeat = source.getModule(WorkerBuildingModule.class); sourceSeat.setHiringMode(HiringMode.MANUAL);
            final var employed = scene.citizen(-7, 3, crew.seat(), 30);
            require(sourceSeat.assignCitizen(employed), "Could not stage an existing native manual job");
            final var originalJob = employed.getJob();
            final var manual = scene.hut(ModBlocks.blockHutBuilder, 10, 8, "fundamentals/builder")
              .getModule(WorkerBuildingModule.class); manual.setHiringMode(HiringMode.MANUAL);
            staff(scene);
            hiredLowerCandidate(crew);
            for (final var held : List.of(protectedAdult, paused, injured, reserved)) { idle(held); }
            require(employed.getJob() == originalJob && employed.getWorkBuilding() == source && sourceSeat.hasAssignedCitizen(employed),
              "Fallback staffing stole an occupied native job");
            require(manual.getAssignedCitizen().isEmpty() && dispatch(scene, manual).state() == AddonApi.State.BLOCKED,
              "Fallback staffing bypassed a manual hiring decision");
            require(crew.policy().checks(reserved) == 0, "A generic military reservation reached target ranking");
        });
    }

    @GameTest(template="colony", batch="workforce_target_late_veto", timeoutTicks=240)
    public static void newReservationAfterRankingStillVetoesNativeCommit(final GameTestHelper test)
    {
        run(test, "late-veto", scene -> {
            final var crew = crew(scene); crew.policy().lateVeto = crew.low().getId();
            staff(scene);
            require(crew.policy().checks(crew.low()) >= 2, "The selected adult was not checked again before native assignment");
            require(crew.seat().getAssignedCitizen().isEmpty(), "A selection-time permission bypassed the new commit-time reservation");
            idle(crew.high()); idle(crew.low());
        });
    }

    private record Crew(WorkerBuildingModule seat, ICitizenData high, ICitizenData low, Policy policy) {}

    private static Crew crew(final Scene scene) throws Exception
    {
        final var seat = scene.hut(ModBlocks.blockHutBuilder, 8, 0, "fundamentals/builder").getModule(WorkerBuildingModule.class);
        seat.setHiringMode(HiringMode.AUTO);
        final var high = scene.citizen(-1, 3, seat, 20);
        final var low = scene.citizen(-2, 3, seat, 1);
        final var policy = authority(scene, seat); policy.denied.add(high.getId());
        scene.setting("workforce.enabled", "true");
        final var available = method(WorkforceDirector.class, "availableAdult", IColony.class, ICitizenData.class);
        require((boolean) available.invoke(null, scene.colony(), high) && (boolean) available.invoke(null, scene.colony(), low),
          "Both controls must be genuinely available for ordinary staffing before a target is selected");
        require(seat.getAssignedCitizen().isEmpty() && scene.colony().getCitizenManager().getCurrentCitizenCount() == 2,
          "The fixture must start with one empty native vacancy and exactly two adults");
        return new Crew(seat, high, low, policy);
    }

    private static void hiredLowerCandidate(final Crew crew)
    {
        require(crew.seat().getAssignedCitizen().size() == 1 && crew.seat().hasAssignedCitizen(crew.low())
          && crew.low().getWorkBuilding() == crew.seat().getBuilding() && crew.low().getJob() != null,
          "A higher-scored target veto hid the lower-scored eligible adult from native staffing");
        idle(crew.high());
    }

    private static void idle(final ICitizenData citizen)
    { require(citizen.getJob() == null && citizen.getWorkBuilding() == null, "A held or unselected adult acquired native employment"); }

    private static void staff(final Scene scene) throws Exception
    {
        method(WorkforceDirector.class, "staff", IColony.class, ServerLevel.class, long.class, boolean.class,
          boolean.class, boolean.class, boolean.class, int.class).invoke(workforce(), scene.colony(), scene.level(),
            scene.level().getGameTime(), true, false, true, false, 0);
    }

    private static AddonApi.Result dispatch(final Scene scene, final WorkerBuildingModule seat) throws Exception
    {
        final var target = new AddonApi.Workforce(seat.getJobEntry().getKey(), 1, AddonApi.WorkforceUse.STAFF, seat.getBuilding().getID());
        return (AddonApi.Result) method(WorkforceDirector.class, "addonWorkforce", IColony.class, AddonApi.Workforce.class,
          AddonApi.Region.class, boolean.class).invoke(workforce(), scene.colony(), target, null, true);
    }

    private static Object workforce() throws Exception
    {
        final var growth = method(GrowthDirector.class, "active").invoke(null);
        final var planning = method(GrowthDirector.class, "colonyPlanning").invoke(growth);
        final var field = planning.getClass().getDeclaredField("workforce"); field.setAccessible(true);
        return field.get(planning);
    }

    private record Scene(GameTestHelper test, ServerLevel level, Colony colony, ServerPlayer owner, BlockPos center,
                         Set<ChunkPos> tickets, AtomicBoolean cleaned)
    {
        IBuilding hut(final Block block, final int x, final int z, final String path)
        { return NativeStrategicGovernorGameTests.hut(test, colony, block, center.offset(x, 0, z), path, 1); }
        ICitizenData citizen(final int x, final int z, final WorkerBuildingModule seat, final int skill)
        {
            final var citizen = colony.getCitizenManager().createAndRegisterCivilianData();
            colony.getCitizenManager().spawnOrCreateCivilian(citizen, level, List.of(center.offset(x, 0, z)), true);
            require(citizen.getEntity().isPresent(), "Native adult did not spawn"); citizen.setSaturation(20);
            citizen.getCitizenSkillHandler().getSkills().get(seat.getPrimarySkill()).setLevel(skill);
            citizen.getCitizenSkillHandler().getSkills().get(seat.getSecondarySkill()).setLevel(skill);
            return citizen;
        }
        void setting(final String key, final String value)
        { require(ColonySettings.set(colony, ColonySettings.key(key), value, "Target-veto fixture", false) == null, "Setting refused: " + key); }
    }

    @FunctionalInterface private interface Check { void run(Scene scene) throws Exception; }

    private static void run(final GameTestHelper test, final String name, final Check check)
    {
        if (StructurePacks.getStructurePack("Caledonia") == null) { test.runAfterDelay(5, () -> run(test, name, check)); return; }
        final var level = test.getLevel(); final var center = test.absolutePos(new BlockPos(3, 0, 3));
        final var owner = FakePlayerFactory.get(level, new GameProfile(UUID.randomUUID(), "WorkforceFixture"));
        owner.setPos(center.getX() + .5, center.getY(), center.getZ() + .5);
        final var colony = (Colony) IColonyManager.getInstance().createColony(level, center, owner, "Workforce target " + name, "Caledonia");
        final var scene = new Scene(test, level, colony, owner, center, new HashSet<>(), new AtomicBoolean());
        test.testInfo.addListener(new GameTestListener() {
            @Override public void testStructureLoaded(final GameTestInfo info) {}
            @Override public void testPassed(final GameTestInfo info, final GameTestRunner runner) { cleanup(scene); }
            @Override public void testFailed(final GameTestInfo info, final GameTestRunner runner) { cleanup(scene); }
            @Override public void testAddedForRerun(final GameTestInfo oldTest, final GameTestInfo newTest, final GameTestRunner runner) { cleanup(scene); }
        });
        try
        {
            for (int x = (center.getX() - 32) >> 4; x <= (center.getX() + 32) >> 4; x++)
            {
                for (int z = (center.getZ() - 32) >> 4; z <= (center.getZ() + 32) >> 4; z++)
                {
                    final var chunk = level.getChunk(x, z);
                    if (level.setChunkForced(x, z, true)) { scene.tickets().add(chunk.getPos()); }
                    final var claim = colony.claimNewChunk(chunk.getPos()); claim.addColony(colony.getID(), chunk); claim.setOwningColony(colony.getID(), chunk);
                }
            }
            for (final var at : BlockPos.betweenClosed(center.offset(-24, -1, -16), center.offset(24, -1, 16)))
            { level.setBlockAndUpdate(at, Blocks.STONE.defaultBlockState()); }
            for (final var key : List.of("growth.enabled", "autoupgrade.enabled", "providence.enabled", "providence.recruits",
              "workforce.enabled", "workforce.reassign", "planning.hutProcurement", "planning.earlyUniversity", "strategy.enabled"))
            { scene.setting(key, "false"); }
            scene.setting("workforce.reserve", "0"); scene.setting("workforce.additionalWorkers", "0");
            final var moveIn = colony.getSettings().getSetting(BuildingTownHall.MOVE_IN); if (moveIn.getValue()) { moveIn.trigger(); }
            test.runAfterDelay(30, () -> {
                try
                {
                    scene.hut(ModBlocks.blockHutTownHall, 0, 0, "fundamentals/townhall");
                    check.run(scene);
                    com.mojang.logging.LogUtils.getLogger().info("WORKFORCE_TARGET PASS {} nativePeople={}", name, colony.getCitizenManager().getCurrentCitizenCount());
                    test.succeed();
                }
                catch (final Throwable failure) { throw problem(failure); }
                finally { cleanup(scene); }
            });
        }
        catch (final Throwable failure) { cleanup(scene); throw problem(failure); }
    }

    private static Policy authority(final Scene scene, final WorkerBuildingModule seat) throws Exception
    {
        require(ColonyGameTests.researchAddon != null, "Fixture addon access is unavailable");
        final var policy = new Policy(scene.colony(), seat); POLICIES.put(ref(scene.colony()), policy);
        final var source = scene.level().getServer().createCommandSourceStack().withLevel(scene.level()).withEntity(scene.owner())
          .withPermission(0).withSource(CommandSource.NULL);
        require(scene.level().getServer().getCommands().getDispatcher().execute("colonyautopilot addons authorize "
          + ColonyGameTests.NAMESPACE + " military " + scene.colony().getID(), source) == 1, "The actual colony owner could not authorize military observations");
        require(ColonyGameTests.researchAddon.claimMilitaryAuthority(ref(scene.colony())) && ProviderMilitary.authoritative(scene.colony()),
          "The publicly authorized provider could not claim this colony's military authority");
        return policy;
    }

    private static void cleanup(final Scene scene)
    {
        if (!scene.cleaned().compareAndSet(false, true)) { return; }
        POLICIES.remove(ref(scene.colony()));
        try { IColonyManager.getInstance().deleteColonyByWorld(scene.colony().getID(), false, scene.level()); }
        finally { scene.tickets().forEach(chunk -> scene.level().setChunkForced(chunk.x, chunk.z, false)); }
    }

    private static AddonApi.ColonyRef ref(final IColony colony)
    { return new AddonApi.ColonyRef(colony.getWorld().dimension().location(), colony.getID()); }
    private static MilitaryApi.Decision deny(final String detail) { return new MilitaryApi.Decision(MilitaryApi.Disposition.DENY, detail); }
    private static Method method(final Class<?> type, final String name, final Class<?>... arguments) throws NoSuchMethodException
    { final var method = type.getDeclaredMethod(name, arguments); method.setAccessible(true); return method; }
    private static void require(final boolean condition, final String message) { if (!condition) { throw new IllegalStateException(message); } }
    private static RuntimeException problem(final Throwable error)
    {
        if (error instanceof java.lang.reflect.InvocationTargetException invocation && invocation.getCause() != null) { return problem(invocation.getCause()); }
        return error instanceof RuntimeException failure ? failure : new IllegalStateException(error);
    }
}
