// GPL-3.0. Staged native records exercise an optional authority contract, not an implemented expedition or earned settlement.
package fixture;

import com.backwards.colonyautopilot.ColonySettings;
import com.backwards.colonyautopilot.FoundingFood;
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
import com.minecolonies.api.colony.jobs.ModJobs;
import com.minecolonies.api.entity.citizen.AbstractEntityCitizen;
import com.minecolonies.core.colony.Colony;
import com.minecolonies.core.colony.buildings.AbstractBuildingGuards;
import com.minecolonies.core.colony.buildings.modules.GuardBuildingModule;
import com.minecolonies.core.colony.buildings.modules.LivingBuildingModule;
import com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingTownHall;
import com.minecolonies.core.tileentities.TileEntityRack;
import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

@GameTestHolder("colonyautopilot_military_consumer")
@PrefixGameTestTemplate(false)
public final class MilitaryConsumerGameTest
{
    private static final String BASE = "com.backwards.colonyautopilot.";
    private static final Map<AddonApi.ColonyRef, Policy> POLICIES = new HashMap<>();
    private record Person(ICitizenData nativeCitizen, MilitaryApi.Availability state, boolean ready) {}

    /** Test provider owns its records; no production registry is injected or replaced. */
    private static final class Policy
    {
        final IColony colony;
        final Map<Integer, Person> people = new LinkedHashMap<>();
        final Set<Integer> blockedStaff = new HashSet<>();
        final List<MilitaryApi.Shortage> shortages = new ArrayList<>();
        final List<MilitaryApi.Station> stations = new ArrayList<>();
        long revision;
        int decisions;
        int homeCommits;
        boolean denyHomeCommit;
        boolean unavailable;
        MilitaryApi.EquipmentStandard equipment = new MilitaryApi.EquipmentStandard(id("standard"),0,
          ResourceLocation.fromNamespaceAndPath("minecolonies","knight"),List.of(new MilitaryApi.EquipmentTarget("mainhand",
            ResourceLocation.fromNamespaceAndPath("minecraft","iron_sword"),Map.of())),
          List.of(new MilitaryApi.EquipmentTarget("mainhand",ResourceLocation.fromNamespaceAndPath("minecraft","stone_sword"),Map.of()),
            new MilitaryApi.EquipmentTarget("mainhand",ResourceLocation.fromNamespaceAndPath("minecraft","wooden_sword"),Map.of())),true,"Awaiting paid rank equipment");
        Policy(final IColony colony) { this.colony = colony; }
        void person(final ICitizenData citizen, final MilitaryApi.Availability state, final boolean ready)
        { people.put(citizen.getId(), new Person(citizen, state, ready)); revision++; }
        void changed()
        { revision++; require(ColonyGameTests.researchAddon.militaryChanged(ref(colony)), "Military invalidation was refused"); }
        MilitaryApi.Snapshot view()
        {
            return new MilitaryApi.Snapshot(1, revision, colony.getWorld().getGameTime(), true, 2,
              people.values().stream().map(person -> {
                  final var citizen = person.nativeCitizen();
                  return new MilitaryApi.Personnel(citizen.getId(), citizen.getUUID(), id("assignment/" + citizen.getId()), id("squad/one"),
                    person.state(), citizen.getHomeBuilding() == null ? null : citizen.getHomeBuilding().getID(),
                    citizen.getEntity().filter(Entity::isAlive).isPresent(), person.ready(),
                    person.state() == MilitaryApi.Availability.PLAYER_FOLLOW, person.state().name());
              }).toList(), stations, shortages);
        }
        MilitaryApi.Decision decide(final MilitaryApi.CitizenQuery query)
        {
            decisions++;
            final var actual = colony.getCitizenManager().getCivilian(query.citizen());
            if (unavailable || actual == null || !query.identity().equals(actual.getUUID())) { return MilitaryApi.Decision.UNAVAILABLE; }
            if (query.operation() == MilitaryApi.CitizenOperation.HOUSING && query.target() != null)
            {
                homeCommits++;
                if (denyHomeCommit) { return deny("Reservation appeared after the housing plan"); }
            }
            if (query.operation() == MilitaryApi.CitizenOperation.STAFF && blockedStaff.contains(query.citizen()))
            { return deny("Reservation appeared after workforce selection"); }
            final var person = people.get(query.citizen());
            if (person == null) { return MilitaryApi.Decision.ALLOW; }
            if (query.operation() == MilitaryApi.CitizenOperation.ECONOMIC_WORK
                  && person.state() == MilitaryApi.Availability.LOCAL_DEFENDER) { return MilitaryApi.Decision.ALLOW; }
            return deny("Original military assignment remains owned: " + person.state());
        }
    }

    public static Optional<MilitaryApi.Snapshot> military(final AddonApi.ColonyRef ref)
    {
        final var policy = POLICIES.get(ref);
        return policy == null || policy.unavailable ? Optional.empty() : Optional.of(policy.view());
    }
    public static MilitaryApi.Decision citizenChange(final AddonApi.ColonyRef ref, final MilitaryApi.CitizenQuery query)
    {
        final var policy = POLICIES.get(ref);
        return policy == null ? MilitaryApi.Decision.UNAVAILABLE : policy.decide(query);
    }
    public static Optional<MilitaryApi.EquipmentStandard> equipment(final AddonApi.ColonyRef ref,final MilitaryApi.CitizenQuery query){
        final var policy=POLICIES.get(ref);return policy==null || policy.unavailable?Optional.empty():Optional.ofNullable(policy.equipment);
    }

    @GameTest(template="colony", batch="military_absence", timeoutTicks=240)
    public static void absentNativeGuardRetainsIdentityHomeAndOccupiedPost(final GameTestHelper test)
    {
        run(test, "absence", scene -> {
            final var post = scene.hut(ModBlocks.blockHutGuardTower, 7, 0, "military/guardtower", 1);
            final var seat = knight(post); seat.setHiringMode(HiringMode.AUTO);
            final var guard = scene.citizen(7, 2); require(seat.assignCitizen(guard), "Native Knight assignment failed");
            final var job = guard.getJob(); final var home = guard.getHomeBuilding(); final var identity = guard.getUUID();
            require(home == post && seat.isFull(), "The native live-in guard post must be occupied");
            final var free = scene.citizen(-4, 2);
            final var policy = scene.authority(); policy.person(guard, MilitaryApi.Availability.VOYAGER_MISSION, false); policy.changed();
            guard.getEntity().orElseThrow().remove(Entity.RemovalReason.UNLOADED_TO_CHUNK);
            require(guard.getEntity().isEmpty() && ProviderMilitary.retainedAbsence(guard), "The exact absent identity must remain accounted for");
            seat.onColonyTick(scene.colony());
            method(GrowthDirector.class,"staffGuardPosts",IColony.class).invoke(activeGrowth(),scene.colony());
            require(guard.getJob()==job && guard.getHomeBuilding()==home && guard.getWorkBuilding()==post
              && guard.getUUID().equals(identity) && seat.hasAssignedCitizen(guard) && seat.isFull(), "Absence erased an occupied native job/home");
            require(free.getJob()==null && scene.colony().getCitizenManager().getCurrentCitizenCount()==2, "A departed guard caused phantom replacement");
            require(value(assess(scene.colony()),"readyGuards")==0, "An absent guard counted as immediate defense");
        });
    }

    @GameTest(template="colony", batch="military_home_commit", timeoutTicks=240)
    public static void housingRechecksBothNativeHomesAtTheActualCommit(final GameTestHelper test)
    {
        run(test, "home-commit", scene -> {
            final var pair = homes(scene);
            final var policy = scene.authority(); policy.denyHomeCommit = true;
            housingReview(scene.colony());
            require(policy.homeCommits>0, "The control never reached an actual destination commit");
            pair.unchanged();
            policy.denyHomeCommit=false;
            housingReview(scene.colony());
            require(pair.one().getHomeBuilding()==pair.east() && pair.two().getHomeBuilding()==pair.west(), "Released native home swap did not execute");
            require(pair.one().getWorkBuilding()==pair.eastWork() && pair.two().getWorkBuilding()==pair.westWork(), "Housing changed native jobs");
        });
    }

    @GameTest(template="colony", batch="military_work_commit", timeoutTicks=240)
    public static void changedReservationVetoesASelectedNativeWorkerEvenWithSmartWorkforceOff(final GameTestHelper test)
    {
        run(test, "work-commit", scene -> {
            final var builder = scene.hut(ModBlocks.blockHutBuilder, 7, 0, "fundamentals/builder", 1);
            final var seat = builder.getModule(WorkerBuildingModule.class); seat.setHiringMode(HiringMode.AUTO);
            final var citizen = scene.citizen(4, 2);
            final var policy = scene.authority();
            require(WorkforceDirector.nativeCandidate(scene.colony().getCitizenManager(),seat,scene.colony())==citizen, "The planning selector did not find the eligible adult");
            final int before = policy.decisions;
            policy.blockedStaff.add(citizen.getId()); // Intentionally no cache invalidation: commitment must call live authority.
            require(!assign(builder,seat,citizen) && policy.decisions>before, "A cached selection bypassed the live commitment veto");
            require(citizen.getJob()==null && citizen.getWorkBuilding()==null && seat.getAssignedCitizen().isEmpty(), "Refusal changed native employment");
            policy.blockedStaff.clear();
            require(assign(builder,seat,citizen) && citizen.getWorkBuilding()==builder, "The authority's current permission did not permit native staffing");
        });
    }

    @GameTest(template="colony", batch="military_home_absence", timeoutTicks=240)
    public static void aReservedUnloadedResidentKeepsItsOriginalHomeAndBed(final GameTestHelper test)
    {
        run(test, "home-absence", scene -> {
            final var pair = homes(scene); final var job = pair.one().getJob(); final var bed = pair.one().getBedPos();
            final var policy = scene.authority(); policy.person(pair.one(),MilitaryApi.Availability.DEPLOYED_AWAY,false); policy.changed();
            pair.one().getEntity().orElseThrow().remove(Entity.RemovalReason.UNLOADED_TO_CHUNK);
            housingReview(scene.colony()); pair.unchanged();
            require(pair.one().getJob()==job && java.util.Objects.equals(pair.one().getBedPos(),bed), "Absence changed a saved native bed/job");
        });
    }

    @GameTest(template="colony", batch="military_defense_counts", timeoutTicks=240)
    public static void committedPatrolCrewReturnAndMedicalStatesAreSeparateFromImmediateDefense(final GameTestHelper test)
    {
        run(test, "defense-counts", scene -> {
            final var policy=scene.authority();
            final var states=List.of(MilitaryApi.Availability.LOCAL_DEFENDER,MilitaryApi.Availability.LOCAL_PATROL,
              MilitaryApi.Availability.FIXED_BALLISTA_CREW,MilitaryApi.Availability.EXPEDITION_RESERVED,
              MilitaryApi.Availability.RETURNING_CHECK_IN,MilitaryApi.Availability.MEDICAL_UNAVAILABLE);
            final List<ICitizenData> guards=new ArrayList<>();
            for(int i=0;i<states.size();i++){
                final var post=scene.hut(ModBlocks.blockHutGuardTower,-10+i*4,8,"military/guardtower",1);
                final var guard=scene.citizen(-10+i*4,10); require(knight(post).assignCitizen(guard),"Could not stage a native guard");
                guard.getInventory().setStackInSlot(0,new ItemStack(Items.STONE_SWORD));
                policy.person(guard,states.get(i),i<3); guards.add(guard);
            }
            policy.stations.add(new MilitaryApi.Station(id("station/one"),UUID.randomUUID(),scene.center().south(12),MilitaryApi.StationMode.ALWAYS_STAFFED,
              MilitaryApi.Readiness.READY,1,1,3,false,"Staged authority readiness; no weapon installation claimed"));
            policy.changed();
            final var first=assess(scene.colony());
            require(value(first,"assignedGuards")==6 && value(first,"readyGuards")==1,"Total native membership was confused with immediate defense: "+first);
            final var report=property(first,"report").toString();
            require(report.contains("1 recallable") && report.contains("1 fixed crew") && report.contains("6 committed"),"The availability categories were collapsed: "+report);
            policy.person(guards.getFirst(),MilitaryApi.Availability.PLAYER_FOLLOW,true); policy.changed();
            require(value(assess(scene.colony()),"readyGuards")==0,"Same-tick authority revision did not invalidate the defense survey");
            policy.unavailable=true; policy.changed();
            require(value(assess(scene.colony()),"readyGuards")==0,"A missing selected authority fell back to native equipped-guard counts");
            require(scene.colony().getCitizenManager().getCurrentCitizenCount()==6,"A defensive observation recruited somebody");
        });
    }

    @GameTest(template="colony", batch="military_native_fallback", timeoutTicks=240)
    public static void noSelectedAuthorityRetainsNativeStaffingAndHousing(final GameTestHelper test)
    {
        run(test, "native-fallback", scene -> {
            require(!ProviderMilitary.authoritative(scene.colony()),"The fallback control must have no selected authority");
            final var pair=homes(scene); housingReview(scene.colony());
            require(pair.one().getHomeBuilding()==pair.east() && pair.two().getHomeBuilding()==pair.west(),"Native home optimization stopped without an addon");
            final var work=scene.hut(ModBlocks.blockHutLumberjack,0,10,"fundamentals/lumberjack",1);
            final var seat=work.getModule(WorkerBuildingModule.class);seat.setHiringMode(HiringMode.AUTO);
            final var idle=scene.citizen(0,12);
            require(WorkforceDirector.nativeCandidate(scene.colony().getCitizenManager(),seat,scene.colony())==idle
              && assign(work,seat,idle),"Native fallback hiring stopped without military authority");
        });
    }

    @GameTest(template="colony", batch="military_housing_capacity", timeoutTicks=240)
    public static void diagnosedCapacityCountsBedsOnceAndAbsenceDoesNotFreezeCivilianHousing(final GameTestHelper test)
    {
        run(test, "housing-capacity", scene -> {
            for(final var key:List.of("growth.enabled","growth.expansion","growth.needsDriven","autoupgrade.enabled","planning.placePrerequisites"))scene.setting(key,"true");
            final var moveIn=scene.colony().getSettings().getSetting(BuildingTownHall.MOVE_IN);if(!moveIn.getValue())moveIn.trigger();
            final var work=scene.hut(ModBlocks.blockHutBuilder,7,0,"fundamentals/builder",1);
            final var home=scene.hut(ModBlocks.blockHutHome,7,-5,"fundamentals/residence",1);
            final var worker=scene.citizen(7,2);require(work.getModule(WorkerBuildingModule.class).assignCitizen(worker)
              && home.getModule(LivingBuildingModule.class).assignCitizen(worker),"Could not establish the civilian worker/home");
            final var post=scene.hut(ModBlocks.blockHutGuardTower,-7,0,"military/guardtower",1);
            final var guard=scene.citizen(-7,2);require(knight(post).assignCitizen(guard),"Could not establish the guard's native home/job");
            scene.colony().getCitizenManager().calculateMaxCitizens();
            final var policy=scene.authority();policy.person(guard,MilitaryApi.Availability.VOYAGER_MISSION,false);policy.changed();
            guard.getEntity().orElseThrow().remove(Entity.RemovalReason.UNLOADED_TO_CHUNK);
            require(!laborHousing(scene.colony(),scene.level()),"Temporary absence alone requested replacement housing");
            policy.shortages.add(new MilitaryApi.Shortage(id("housing"),MilitaryApi.NeedKind.HOUSING,2,id("recruiting"),"Two proposed additional service seats"));
            policy.shortages.add(new MilitaryApi.Shortage(id("population"),MilitaryApi.NeedKind.POPULATION,2,id("recruiting"),"Same two proposed recruits"));policy.changed();
            require(laborHousing(scene.colony(),scene.level()),"Verified absence froze an actual diagnosed civilian housing need");
            scene.hut(ModBlocks.blockHutHome,14,-5,"fundamentals/residence",1);
            scene.hut(ModBlocks.blockHutHome,-14,-5,"fundamentals/residence",1);
            require(!laborHousing(scene.colony(),scene.level()),"Two actual spare beds were subtracted twice or the two shortage labels doubled demand");
            require(scene.colony().getCitizenManager().getCurrentCitizenCount()==2 && scene.colony().getWorkManager().getWorkOrders().isEmpty(),"Observation fabricated people or construction");
        });
    }

    @GameTest(template="colony", batch="military_future_authority", timeoutTicks=240)
    public static void unreadableSavedAuthorityHoldsNativeCitizensWithoutOverwritingItsRecords(final GameTestHelper test)
    {
        run(test, "future-authority", scene -> {
            final var pair = homes(scene);
            final var workplace = scene.hut(ModBlocks.blockHutLumberjack, 0, 10, "fundamentals/lumberjack", 1);
            final var seat = workplace.getModule(WorkerBuildingModule.class);
            seat.setHiringMode(HiringMode.AUTO);
            final var idle = scene.citizen(0, 12);
            final var policy = scene.authority();
            policy.person(pair.one(), MilitaryApi.Availability.DEPLOYED_AWAY, false);
            policy.changed();
            final var type = Class.forName(BASE + "AddonOrders");
            final var original = (net.minecraft.world.level.saveddata.SavedData) method(type, "get", ServerLevel.class).invoke(null, scene.level());
            final var future = original.save(new net.minecraft.nbt.CompoundTag(), scene.level().registryAccess());
            future.putInt("format", 999);
            future.putString("futureMilitaryReceipt", "retained deployed citizen and paid mission");
            final var expected = future.copy();
            final var unreadable = (net.minecraft.world.level.saveddata.SavedData) method(type, "read", net.minecraft.nbt.CompoundTag.class,
              net.minecraft.core.HolderLookup.Provider.class).invoke(null, future, scene.level().registryAccess());
            scene.level().getDataStorage().set("colonyautopilot_addon_orders", unreadable);
            try
            {
                // Exercise the actual mutation paths, not just the serializer's unsupported flag.
                require(!assign(workplace, seat, idle), "An unreadable military ledger authorized native staffing");
                require(idle.getJob() == null && idle.getWorkBuilding() == null && seat.getAssignedCitizen().isEmpty(),
                  "The incompatible saved authority changed native employment");
                housingReview(scene.colony());
                pair.unchanged();
                require(ProviderMilitary.authoritative(scene.colony()) && ProviderMilitary.snapshot(scene.colony()).isEmpty(),
                  "An unreadable selected authority was interpreted as native control");
                require(ProviderMilitary.changeHold(idle, MilitaryApi.CitizenOperation.ECONOMIC_WORK, null, null) != null,
                  "An incompatible military ledger permitted an economic worker commitment");
                require(!ColonyGameTests.researchAddon.claimMilitaryAuthority(ref(scene.colony())),
                  "A provider replaced an unreadable saved authority");
                require(unreadable.save(new net.minecraft.nbt.CompoundTag(), scene.level().registryAccess()).equals(expected),
                  "The consumer overwrote opaque future military/payment records");
            }
            finally
            {
                scene.level().getDataStorage().set("colonyautopilot_addon_orders", original);
                policy.changed();
            }
            require(assign(workplace, seat, idle), "Restoring the readable authority did not restore permitted native staffing");
            require(pair.one().getWorkBuilding() == pair.eastWork() && pair.two().getWorkBuilding() == pair.westWork(),
              "Authority recovery changed existing native jobs");
        });
    }

    @GameTest(template="colony", batch="military_promotion", timeoutTicks=240)
    public static void authorityPreventsAutopilotFromReplacingAStandingGuardWithATrainee(final GameTestHelper test)
    {
        run(test, "promotion", scene -> {
            final var post=(AbstractBuildingGuards)scene.hut(ModBlocks.blockHutGuardTower,7,0,"military/guardtower",1);
            for(final var module:post.getModulesByType(GuardBuildingModule.class))module.setHiringMode(module.getJobEntry()==ModJobs.knight.get()?HiringMode.AUTO:HiringMode.MANUAL);
            final var seat=knight(post);final var guard=scene.citizen(7,2);require(seat.assignCitizen(guard),"Native standing Knight assignment failed");
            final var school=scene.hut(ModBlocks.blockHutCombatAcademy,-7,0,"education/combatacademy",1);
            final var training=school.getModuleMatching(WorkerBuildingModule.class,module->module.getJobEntry()==ModJobs.knightInTraining.get());
            require(training!=null,"The native Combat Academy must expose a Knight trainee module");
            final var pupil=scene.citizen(-7,2);require(training.assignCitizen(pupil),"Native trainee assignment failed");
            guard.getCitizenSkillHandler().getSkills().get(seat.getPrimarySkill()).setLevel(1);
            pupil.getCitizenSkillHandler().getSkills().get(seat.getPrimarySkill()).setLevel(20);
            final var hireTrainee=post.getSetting(AbstractBuildingGuards.HIRE_TRAINEE);if(!hireTrainee.getValue())hireTrainee.trigger();
            final var guardJob=guard.getJob();final var pupilJob=pupil.getJob();final var home=guard.getHomeBuilding();
            final var policy=scene.authority();policy.person(guard,MilitaryApi.Availability.LOCAL_DEFENDER,true);policy.person(pupil,MilitaryApi.Availability.INTERRUPTIBLE_TRAINING,true);policy.changed();
            method(GrowthDirector.class,"promoteTrainee",IColony.class).invoke(null,scene.colony());
            method(GrowthDirector.class,"balanceGuardTower",IColony.class,IBuilding.class).invoke(activeGrowth(),scene.colony(),post);
            require(guard.getJob()==guardJob && guard.getHomeBuilding()==home && seat.hasAssignedCitizen(guard)
              && pupil.getJob()==pupilJob && training.hasAssignedCitizen(pupil),"AP replaced or promoted an authority-owned soldier");
        });
    }

    @GameTest(template="colony", batch="military_guard_errand", timeoutTicks=240)
    public static void aNewReservationStopsTheOriginalPaidGuardErrandWithoutSpendingOrResettingItsRequest(final GameTestHelper test)
    {
        if(StructurePacks.getStructurePack("Caledonia")==null){test.runAfterDelay(5,()->aNewReservationStopsTheOriginalPaidGuardErrandWithoutSpendingOrResettingItsRequest(test));return;}
        Object scene=null;IColony colony=null;
        try{
            scene=method(FoundingGuardToolGameTest.class,"scene",GameTestHelper.class,int.class,boolean.class,boolean.class).invoke(null,test,41,false,true);
            colony=(IColony)property(scene,"colony");final var guard=(ICitizenData)property(scene,"guard");
            final var actor=(AbstractEntityCitizen)property(scene,"actor");final var rack=(TileEntityRack)property(scene,"rack");
            final var request=(com.minecolonies.api.colony.requestsystem.request.IRequest<?>)property(scene,"request");
            rack.getInventory().setStackInSlot(0,new ItemStack(Items.COBBLESTONE,2));rack.getInventory().setStackInSlot(1,new ItemStack(Items.STICK));
            final var policy=select(test,colony,(ServerPlayer)property(scene,"owner"));policy.person(guard,MilitaryApi.Availability.LOCAL_DEFENDER,true);policy.changed();
            method(FoundingGuardToolGameTest.class,"review",scene.getClass()).invoke(null,scene);
            require(FoundingFood.ownsMovement(actor),"The permitted local guard did not retain its existing paid errand");
            final var job=guard.getJob();final var state=request.getState();final var children=List.copyOf(request.getChildren());
            policy.person(guard,MilitaryApi.Availability.EXPEDITION_RESERVED,false);policy.changed();
            require(!FoundingFood.ownsMovement(actor),"An active economy walk retained movement after an authoritative reservation");
            require(guard.getJob()==job && colony.getRequestManager().getRequestForToken(request.getId())==request && request.getState()==state
              && request.getChildren().equals(children) && rack.getInventory().getStackInSlot(0).getCount()==2
              && rack.getInventory().getStackInSlot(1).getCount()==1,"Holding the trip reset a native request or spent its paid ingredients");
            test.succeed();
        }catch(Throwable failure){throw problem(failure);}
        finally{if(colony!=null)POLICIES.remove(ref(colony));if(scene!=null)try{method(FoundingGuardToolGameTest.class,"cleanup",scene.getClass()).invoke(null,scene);}catch(Exception failure){throw problem(failure);}}
    }

    @GameTest(template="colony", batch="military_equipment_standard", timeoutTicks=240)
    public static void currentStandardsAndEnchantmentsGateTheActualPaidGuardReceipt(final GameTestHelper test)
    {
        if(StructurePacks.getStructurePack("Caledonia")==null){test.runAfterDelay(5,()->currentStandardsAndEnchantmentsGateTheActualPaidGuardReceipt(test));return;}
        Object scene=null;IColony colony=null;
        try{
            scene=method(FoundingGuardToolGameTest.class,"scene",GameTestHelper.class,int.class,boolean.class,boolean.class).invoke(null,test,42,false,false);
            colony=(IColony)property(scene,"colony");final var guard=(ICitizenData)property(scene,"guard");
            final var actor=(AbstractEntityCitizen)property(scene,"actor");final var rack=(TileEntityRack)property(scene,"rack");
            final var request=(com.minecolonies.api.colony.requestsystem.request.IRequest<?>)property(scene,"request");
            rack.getInventory().setStackInSlot(0,new ItemStack(Items.STONE_SWORD));
            rack.getInventory().setStackInSlot(1,new ItemStack(Items.COBBLESTONE,2));rack.getInventory().setStackInSlot(2,new ItemStack(Items.STICK));
            final var policy=select(test,colony,(ServerPlayer)property(scene,"owner"));policy.person(guard,MilitaryApi.Availability.LOCAL_DEFENDER,true);policy.changed();
            final var procurement=Class.forName(BASE+"HutRecipeProcurement");
            final var trip=method(procurement,"guardToolTrip",ServerLevel.class,AbstractEntityCitizen.class,
              com.minecolonies.api.colony.requestsystem.request.IRequest.class).invoke(null,test.getLevel(),actor,request);
            require(trip!=null,"The original paid basic-weapon request was not admitted under its approved fallback");
            final var originalState=request.getState();
            // The standard changes after the admitted ticket, before its actual nearby receipt.
            // No route or elapsed physical travel is claimed by this transaction control.
            policy.equipment=new MilitaryApi.EquipmentStandard(id("standard"),1,ResourceLocation.fromNamespaceAndPath("minecolonies","knight"),
              List.of(new MilitaryApi.EquipmentTarget("mainhand",ResourceLocation.fromNamespaceAndPath("minecraft","diamond_sword"),Map.of())),List.of(),true,"The former fallback is no longer approved");
            method(procurement,"completeOwnToolTrip",ServerLevel.class,AbstractEntityCitizen.class,trip.getClass()).invoke(null,test.getLevel(),actor,trip);
            require(rack.getInventory().getStackInSlot(0).getCount()==1 && request.getState()==originalState,
              "A stale admitted ticket collected a weapon no longer approved by the military");
            final var sharp=ResourceLocation.fromNamespaceAndPath("minecraft","sharpness");
            policy.equipment=new MilitaryApi.EquipmentStandard(id("standard"),2,ResourceLocation.fromNamespaceAndPath("minecolonies","knight"),
              policy.equipment.targets(),List.of(new MilitaryApi.EquipmentTarget("mainhand",ResourceLocation.fromNamespaceAndPath("minecraft","stone_sword"),Map.of(sharp,1))),true,"A real enchanted fallback is required");
            method(procurement,"completeOwnToolTrip",ServerLevel.class,AbstractEntityCitizen.class,trip.getClass()).invoke(null,test.getLevel(),actor,trip);
            require(rack.getInventory().getStackInSlot(0).getCount()==1 && rack.getInventory().getStackInSlot(1).getCount()==2
              && rack.getInventory().getStackInSlot(2).getCount()==1 && request.getState()==originalState,
              "Plain stock or a plain crafting recipe satisfied an unmet enchantment requirement");
            final var enchantment=test.getLevel().registryAccess().registryOrThrow(net.minecraft.core.registries.Registries.ENCHANTMENT)
              .getHolderOrThrow(net.minecraft.world.item.enchantment.Enchantments.SHARPNESS);
            rack.getInventory().getStackInSlot(0).enchant(enchantment,1); // Explicit fixture input, never supplied by production.
            method(procurement,"completeOwnToolTrip",ServerLevel.class,AbstractEntityCitizen.class,trip.getClass()).invoke(null,test.getLevel(),actor,trip);
            int matching=0;
            for(int slot=0;slot<guard.getInventory().getSlots();slot++){
                final var stack=guard.getInventory().getStackInSlot(slot);
                if(stack.is(Items.STONE_SWORD) && stack.getEnchantmentLevel(enchantment)>=1)matching+=stack.getCount();
            }
            require(matching==1 && rack.getInventory().getStackInSlot(0).isEmpty() && rack.getInventory().getStackInSlot(1).getCount()==2
              && rack.getInventory().getStackInSlot(2).getCount()==1,"The exact approved paid item did not transfer once with its components intact");
            test.succeed();
        }catch(Throwable failure){throw problem(failure);}
        finally{if(colony!=null)POLICIES.remove(ref(colony));if(scene!=null)try{method(FoundingGuardToolGameTest.class,"cleanup",scene.getClass()).invoke(null,scene);}catch(Exception failure){throw problem(failure);}}
    }

    private record Scene(GameTestHelper test,ServerLevel level,Colony colony,ServerPlayer owner,BlockPos center)
    {
        IBuilding hut(Block block,int x,int z,String path,int tier){return NativeStrategicGovernorGameTests.hut(test,colony,block,center.offset(x,0,z),path,tier);}
        ICitizenData citizen(int x,int z){
            final var citizen=colony.getCitizenManager().createAndRegisterCivilianData();
            colony.getCitizenManager().spawnOrCreateCivilian(citizen,level,List.of(center.offset(x,0,z)),true);
            require(citizen.getEntity().isPresent(),"Native citizen did not spawn");citizen.setSaturation(20);return citizen;
        }
        void setting(String name,String value){require(ColonySettings.set(colony,ColonySettings.key(name),value,"Military consumer fixture",false)==null,"Setting refused: "+name);}
        Policy authority()throws Exception{return select(test,colony,owner);}
    }
    private record Homes(ICitizenData one,ICitizenData two,IBuilding west,IBuilding east,IBuilding westWork,IBuilding eastWork)
    {
        void unchanged(){require(one.getHomeBuilding()==west && two.getHomeBuilding()==east
          && west.getModule(LivingBuildingModule.class).getAssignedCitizen().size()==1
          && east.getModule(LivingBuildingModule.class).getAssignedCitizen().size()==1,"A held swap moved or lost a native resident");}
    }
    private static Homes homes(Scene s){
        final var west=s.hut(ModBlocks.blockHutHome,-12,0,"fundamentals/residence",1);
        final var east=s.hut(ModBlocks.blockHutHome,12,0,"fundamentals/residence",1);
        final var westWork=s.hut(ModBlocks.blockHutBuilder,-12,4,"fundamentals/builder",1);
        final var eastWork=s.hut(ModBlocks.blockHutUniversity,12,4,"education/university",1);
        final var one=s.citizen(12,6);final var two=s.citizen(-12,6);
        west.getModule(LivingBuildingModule.class).setHiringMode(HiringMode.AUTO);east.getModule(LivingBuildingModule.class).setHiringMode(HiringMode.AUTO);
        require(west.getModule(LivingBuildingModule.class).assignCitizen(one)&&east.getModule(LivingBuildingModule.class).assignCitizen(two)
          && eastWork.getModule(WorkerBuildingModule.class).assignCitizen(one)&&westWork.getModule(WorkerBuildingModule.class).assignCitizen(two),"Could not stage native crossed home/work assignments");
        s.setting("housing.enabled","true");s.setting("housing.minGain","4");s.setting("housing.routeChecks","0");
        return new Homes(one,two,west,east,westWork,eastWork);
    }
    @FunctionalInterface private interface Check{void run(Scene scene)throws Exception;}
    private static void run(GameTestHelper test,String name,Check check){
        if(StructurePacks.getStructurePack("Caledonia")==null){test.runAfterDelay(5,()->run(test,name,check));return;}
        final var level=test.getLevel();final var center=test.absolutePos(new BlockPos(3,0,3));
        final var owner=FakePlayerFactory.get(level,new GameProfile(UUID.randomUUID(),"MilitaryFixture"));owner.setPos(center.getX()+.5,center.getY(),center.getZ()+.5);
        final var colony=(Colony)IColonyManager.getInstance().createColony(level,center,owner,"Military consumer "+name,"Caledonia");
        final Set<ChunkPos> tickets=new HashSet<>();
        for(int x=(center.getX()-32)>>4;x<=(center.getX()+32)>>4;x++)for(int z=(center.getZ()-32)>>4;z<=(center.getZ()+32)>>4;z++){
            final var chunk=level.getChunk(x,z);if(level.setChunkForced(x,z,true))tickets.add(chunk.getPos());
            final var claim=colony.claimNewChunk(chunk.getPos());claim.addColony(colony.getID(),chunk);claim.setOwningColony(colony.getID(),chunk);
        }
        for(var floor:BlockPos.betweenClosed(center.offset(-24,-1,-16),center.offset(24,-1,16)))level.setBlockAndUpdate(floor,Blocks.STONE.defaultBlockState());
        final var scene=new Scene(test,level,colony,owner,center);
        for(var key:List.of("growth.enabled","autoupgrade.enabled","providence.enabled","providence.recruits","workforce.enabled","workforce.reassign","planning.hutProcurement","planning.earlyUniversity","strategy.enabled"))scene.setting(key,"false");
        scene.setting("planning.emergencyManagement","true");scene.setting("workforce.reserve","0");
        final var moveIn=colony.getSettings().getSetting(BuildingTownHall.MOVE_IN);if(moveIn.getValue())moveIn.trigger();
        test.runAfterDelay(30,()->{
            try{scene.hut(ModBlocks.blockHutTownHall,0,0,"fundamentals/townhall",1);check.run(scene);
                com.mojang.logging.LogUtils.getLogger().info("MILITARY_CONSUMER PASS {} nativePeople={} authority={}",name,colony.getCitizenManager().getCurrentCitizenCount(),ProviderMilitary.authoritative(colony));test.succeed();}
            catch(Throwable failure){throw problem(failure);}
            finally{POLICIES.remove(ref(colony));IColonyManager.getInstance().deleteColonyByWorld(colony.getID(),false,level);tickets.forEach(chunk->level.setChunkForced(chunk.x,chunk.z,false));}
        });
    }
    private static Policy select(GameTestHelper test,IColony colony,ServerPlayer owner)throws Exception{
        require(ColonyGameTests.researchAddon!=null,"Fixture addon access is unavailable");final var policy=new Policy(colony);POLICIES.put(ref(colony),policy);
        final var level=(ServerLevel)colony.getWorld();final var source=level.getServer().createCommandSourceStack().withLevel(level).withEntity(owner).withPermission(0).withSource(net.minecraft.commands.CommandSource.NULL);
        require(level.getServer().getCommands().getDispatcher().execute("colonyautopilot addons authorize "+ColonyGameTests.NAMESPACE+" military "+colony.getID(),source)==1,"The actual owner could not grant military observations");
        require(ColonyGameTests.researchAddon.claimMilitaryAuthority(ref(colony)),"The granted provider could not select its authority");return policy;
    }
    private static Object assess(IColony colony)throws Exception{return method(Class.forName(BASE+"EmergencyDefense"),"assess",IColony.class).invoke(null,colony);}
    private static boolean laborHousing(IColony colony,ServerLevel level)throws Exception{return (boolean)method(Class.forName(BASE+"AdaptiveDevelopment"),"requiresLaborHousing",IColony.class,ServerLevel.class,BlockPos.class,List.class).invoke(null,colony,level,null,List.of());}
    private static void housingReview(IColony colony)throws Exception{final var type=Class.forName(BASE+"HousingDirector");final var ctor=type.getDeclaredConstructor();ctor.setAccessible(true);method(type,"update",IColony.class).invoke(ctor.newInstance(),colony);}
    private static boolean assign(IBuilding building,WorkerBuildingModule module,ICitizenData citizen)throws Exception{
        final var type=Class.forName(BASE+"WorkforceDirector$Vacancy");final var ctor=type.getDeclaredConstructor(IBuilding.class,WorkerBuildingModule.class,int.class);ctor.setAccessible(true);
        return (boolean)method(WorkforceDirector.class,"assign",type,ICitizenData.class,AddonApi.Region.class).invoke(null,ctor.newInstance(building,module,95),citizen,null);
    }
    private static Object activeGrowth()throws Exception{return method(GrowthDirector.class,"active").invoke(null);}
    private static GuardBuildingModule knight(IBuilding post){return post.getModuleMatching(GuardBuildingModule.class,module->module.getJobEntry()==ModJobs.knight.get());}
    private static AddonApi.ColonyRef ref(IColony colony){return new AddonApi.ColonyRef(colony.getWorld().dimension().location(),colony.getID());}
    private static ResourceLocation id(String path){return ResourceLocation.fromNamespaceAndPath(ColonyGameTests.NAMESPACE,path);}
    private static MilitaryApi.Decision deny(String reason){return new MilitaryApi.Decision(MilitaryApi.Disposition.DENY,reason);}
    private static int value(Object object,String name)throws Exception{return (int)property(object,name);}
    private static Object property(Object object,String name)throws Exception{return method(object.getClass(),name).invoke(object);}
    private static Method method(Class<?> type,String name,Class<?>... parameters)throws NoSuchMethodException{final var method=type.getDeclaredMethod(name,parameters);method.setAccessible(true);return method;}
    private static void require(boolean condition,String message){if(!condition)throw new IllegalStateException(message);}
    private static RuntimeException problem(Throwable error){if(error instanceof java.lang.reflect.InvocationTargetException invocation && invocation.getCause()!=null)return problem(invocation.getCause());return error instanceof RuntimeException failure?failure:new IllegalStateException(error);}
}
