// Colony Autopilot - created by Backwards - https://www.curseforge.com/members/backwards/projects - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import com.backwards.colonyautopilot.api.MilitaryApi;
import com.minecolonies.api.IMinecoloniesAPI;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.jobs.ModJobs;
import com.minecolonies.api.entity.citizen.Skill;
import com.minecolonies.api.eventbus.events.colony.ColonyDeletedModEvent;
import com.minecolonies.api.eventbus.events.colony.citizens.CitizenAddedModEvent;
import com.minecolonies.api.items.component.ColonyId;
import com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingLibrary;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingSchool;
import com.minecolonies.core.datalistener.StudyItemListener;
import com.minecolonies.core.datalistener.model.StudyItem;
import com.minecolonies.core.util.BuildingUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import static com.backwards.colonyautopilot.CareerProgress.DAY;
import static com.backwards.colonyautopilot.CareerProgress.educationRole;

final class CareerDirector
{
    private static final int MAX_WORKPLACES = 384;
    private static final int MAX_OBSERVATIONS = 512;
    private static final long EDUCATION_TERM = 2 * DAY;
    private final Map<ColonyId, Snapshot> colonies = new HashMap<>();

    private static final class Snapshot
    {
        final Map<UUID, Observation> recent = new HashMap<>();
        int next;
        List<String> lines = List.of();
    }

    private record Observation(ResourceLocation profession, CareerProgress.NativeEvidence evidence, boolean active) {}
    private record Mentor(ICitizenData person, ResourceLocation role, CareerProgress.Role achievement) {}
    private record Course(BuildingLibrary library, WorkerBuildingModule module) {}

    void subscribeToMineColonies()
    {
        final var events = IMinecoloniesAPI.getInstance().getEventBus();
        events.subscribe(CitizenAddedModEvent.class, event -> {
            if (event.getSource() != CitizenAddedModEvent.CitizenAddedSource.RESURRECTED
                  && event.getCitizen() instanceof ICitizenData citizen && event.getColony().getWorld() instanceof ServerLevel world)
            {
                // MineColonies derives its UUID from the numeric ID, which can be reused after a death.
                final var records = CareerRecords.find(world);
                if (records != null)
                {
                    records.remove(event.getColony().getID(), citizen.getUUID());
                }
                final Snapshot state = colonies.get(ColonyAutopilot.colonyKey(event.getColony()));
                if (state != null)
                {
                    state.recent.remove(citizen.getUUID());
                }
            }
        });
        events.subscribe(ColonyDeletedModEvent.class, event -> {
            colonies.remove(ColonyAutopilot.colonyKey(event.getColony()));
            if (event.getColony().getWorld() instanceof ServerLevel level)
            {
                final var records = CareerRecords.find(level);
                if (records != null)
                {
                    records.removeColony(event.getColony().getID());
                }
            }
        });
    }

    void clear()
    {
        colonies.clear();
    }

    void retain(final Set<ColonyId> live)
    {
        colonies.keySet().retainAll(live);
    }

    List<String> status(final IColony colony)
    {
        final Snapshot snapshot = colonies.get(ColonyAutopilot.colonyKey(colony));
        return snapshot == null ? List.of() : snapshot.lines;
    }

    void update(final IColony colony, final int spareAdults)
    {
        if (!(colony.getWorld() instanceof ServerLevel level))
        {
            return;
        }
        update(colony, spareAdults, level, level.getGameTime());
    }

    private void update(final IColony colony, final int spareAdults, final ServerLevel level, final long now)
    {
        final boolean tracksCareers = AutopilotConfig.get(colony, AutopilotConfig.CAREERS);
        final boolean education = AutopilotConfig.get(colony, AutopilotConfig.EDUCATION);
        final boolean internships = AutopilotConfig.get(colony, AutopilotConfig.INTERNSHIPS);
        final boolean apprenticeships = AutopilotConfig.get(colony, AutopilotConfig.APPRENTICESHIPS);
        final boolean newAssignments = GovernorSettings.permits(colony, StrategicPolicy.Category.EMPLOYMENT);
        final ColonyId key = ColonyAutopilot.colonyKey(colony);
        final boolean enabled = tracksCareers || education || internships || apprenticeships;
        final var saved = enabled ? CareerRecords.get(level) : CareerRecords.find(level);
        if (!enabled && (saved == null || !saved.hasProgramParticipants(colony.getID())))
        {
            colonies.remove(key);
            return;
        }

        final var state = colonies.computeIfAbsent(key, ignored -> new Snapshot());
        final var citizens = colony.getCitizenManager().getCitizens();
        final List<ICitizenData> window = observationWindow(citizens, state);
        final Map<UUID, ICitizenData> present = new HashMap<>();
        final Map<UUID, CareerProgress.Record> records = new HashMap<>();
        final Set<UUID> busyMentors = new HashSet<>();
        final Set<UUID> productive = new HashSet<>();
        int traineeCount = 0;
        int trainingPlaces = 0;
        int students = 0;
        int pupils = 0;
        int trained = 0;
        int qualified = 0;
        int experience = 0;
        int masters = 0;
        int nativeStudents = 0;
        for (final ICitizenData citizen : window)
        {
            final UUID identity = citizen.getUUID();
            present.put(identity, citizen);
            final var before = saved.read(colony.getID(), identity);
            final var profession = profession(citizen);
            final var evidence = evidence(citizen);
            final boolean active = operational(citizen);
            final var prior = state.recent.put(identity, new Observation(profession, evidence, active));
            final boolean growth = enabled && prior != null && prior.active() && Objects.equals(profession, prior.profession())
              && evidence.improvedFrom(prior.evidence());
            if (active && growth)
            {
                productive.add(identity);
            }
            var next = enabled ? observe(before, profession, evidence, active, growth, now) : before;
            next = educationCourse(next, citizen, education, now);
            records.put(identity, next);
            if (next.training() != null)
            {
                busyMentors.add(next.training().mentor());
                traineeCount++;
            }
            if (ModJobs.PUPIL_ID.equals(profession))
            {
                pupils++;
            }
            if (ModJobs.STUDENT_ID.equals(profession))
            {
                nativeStudents++;
            }
            if (next.libraryUntil() > 0)
            {
                students++;
            }
            if (inProgram(next))
            {
                trainingPlaces++;
            }
            trained += next.educationCompleted();
            final var rank = next.role(profession).rank();
            qualified += rank == CareerProgress.Rank.QUALIFIED ? 1 : 0;
            experience += rank == CareerProgress.Rank.EXPERIENCED ? 1 : 0;
            masters += rank == CareerProgress.Rank.MASTER ? 1 : 0;
        }
        if (citizens.size() <= MAX_OBSERVATIONS)
        {
            state.recent.keySet().retainAll(present.keySet());
        }
        else if (state.recent.size() > 2 * MAX_OBSERVATIONS)
        {
            state.recent.keySet().retainAll(present.keySet());
        }

        final int limit = AutopilotConfig.get(colony, AutopilotConfig.TRAINING_LIMIT);
        final var mentors = internships || apprenticeships ? mentors(window, records) : List.<Mentor>of();
        final List<String> placements = new ArrayList<>();
        for (final ICitizenData citizen : window)
        {
            final UUID identity = citizen.getUUID();
            final var before = records.get(identity);
            var next = reconcileTraining(colony, citizen, before, present, records, now, internships, apprenticeships,
              productive.contains(identity));
            if (before.training() != null && next.training() == null)
            {
                traineeCount--;
                busyMentors.remove(before.training().mentor());
                if (!inProgram(next))
                {
                    trainingPlaces--;
                }
            }
            if (newAssignments && (internships || apprenticeships) && citizens.size() <= MAX_OBSERVATIONS && limit > 0 && next.training() == null
                  && (next.libraryUntil() > 0 || trainingPlaces < limit))
            {
                next = enlist(colony, citizen, next, mentors, busyMentors, internships, apprenticeships, now);
                if (next.training() != null)
                {
                    traineeCount++;
                    if (next.libraryUntil() == 0)
                    {
                        trainingPlaces++;
                    }
                    busyMentors.add(next.training().mentor());
                }
            }
            if (next.training() != null && placements.size() < 3)
            {
                final var trainee = next.training();
                final var mentor = present.get(trainee.mentor());
                final String stage = trainee.stage() == CareerProgress.Stage.INTERNSHIP ? "internship" : "apprenticeship";
                placements.add(citizen.getName() + " · " + stage + " in " + trainee.target().getPath() + " with "
                  + (mentor == null ? "an unavailable mentor" : mentor.getName()) + " · "
                  + Math.ceilDiv(trainee.remaining(), DAY) + " days left" + (trainee.practiced() ? "" : ", awaiting observed activity"));
            }
            saved.write(colony.getID(), identity, next);
        }

        final List<String> lines = new ArrayList<>();
        if (tracksCareers || internships || apprenticeships)
        {
            lines.add("Careers · " + qualified + " qualified, " + experience + " experienced, " + masters + " masters");
        }
        if (internships || apprenticeships)
        {
            lines.add("Mentorship · " + traineeCount + " supervised trainees, " + mentors.size() + " qualified mentors");
            lines.addAll(placements);
        }
        if (education)
        {
            final var buildings = colony.getServerBuildingManager().getBuildings().values().stream().limit(MAX_WORKPLACES).toList();
            final long teachers = buildings.stream().filter(BuildingSchool.class::isInstance).filter(CareerDirector::operational)
              .mapToLong(school -> school.getModules(WorkerBuildingModule.class).stream().filter(module -> ModJobs.TEACHER_ID.equals(module.getJobEntry().getKey()))
                .mapToInt(module -> module.getAssignedCitizen().size()).sum()).sum();
            if (newAssignments && spareAdults > 0 && nativeStudents < limit && trainingPlaces < limit && citizens.size() <= MAX_OBSERVATIONS)
            {
                final Course course = availableCourse(buildings, level);
                if (course != null && enroll(colony, course, window, saved, now))
                {
                    students++;
                    nativeStudents++;
                    trainingPlaces++;
                }
            }
            lines.add("Education · " + teachers + " teachers, " + pupils + " pupils, " + nativeStudents + " library students (" + students
              + " managed courses), " + trained + " observed completions");
        }
        if (education || internships || apprenticeships)
        {
            lines.add("Training capacity · " + trainingPlaces + " of " + limit + " managed places occupied");
        }
        if (citizens.size() > MAX_OBSERVATIONS)
        {
            lines.add("Career diagnostics sample " + window.size() + " of " + citizens.size() + " citizens this pass");
        }
        state.lines = List.copyOf(lines);
    }

    private static boolean inProgram(final CareerProgress.Record record)
    {
        return record.libraryUntil() > 0 || record.training() != null;
    }

    private static List<ICitizenData> observationWindow(final List<ICitizenData> citizens, final Snapshot snapshot)
    {
        if (citizens.size() <= MAX_OBSERVATIONS)
        {
            return citizens;
        }
        final int start = Math.floorMod(snapshot.next, citizens.size());
        final var window = new ArrayList<ICitizenData>(MAX_OBSERVATIONS);
        for (int offset = 0; offset < MAX_OBSERVATIONS; offset++)
        {
            window.add(citizens.get((start + offset) % citizens.size()));
        }
        snapshot.next = (start + MAX_OBSERVATIONS) % citizens.size();
        return window;
    }

    static CareerProgress.Record observe(final CareerProgress.Record before, final ResourceLocation profession,
      final CareerProgress.NativeEvidence evidence, final boolean activelyAssigned, final boolean improved, final long now)
    {
        var roles = before.history();
        if (profession != null)
        {
            final var role = before.role(profession).observe(evidence, activelyAssigned && improved, now / DAY);
            if (!role.equals(roles.get(profession)))
            {
                final var changedRoles = new HashMap<>(roles);
                changedRoles.put(profession, role);
                roles = Map.copyOf(changedRoles);
            }
        }
        final boolean studied = improved && activelyAssigned && educationRole(profession);
        final int education = before.educationCompleted()
          + (before.educationEvidence() && educationRole(before.current()) && !Objects.equals(before.current(), profession) ? 1 : 0);
        final boolean learned = studied || before.educationEvidence() && Objects.equals(before.current(), profession);
        return new CareerProgress.Record(profession, roles, before.training(), education, before.libraryUntil(),
          before.librarySite(), learned, before.trainingRetryAt());
    }

    private static CareerProgress.Record educationCourse(final CareerProgress.Record record, final ICitizenData citizen, final boolean enabled, final long now)
    {
        if (record.libraryUntil() == 0)
        {
            return record;
        }
        if (ModJobs.STUDENT_ID.equals(profession(citizen)) && citizen.getJob().getWorkModule() instanceof WorkerBuildingModule module
              && module.getBuilding() instanceof BuildingLibrary library
              && library.getID().equals(record.librarySite())
              && !WorkforceAssignments.get((ServerLevel) library.getColony().getWorld()).assignment(library.getColony().getID(), citizen.getUUID()).protectedJob())
        {
            if (!operational(library))
            {
                return record;
            }
            final var studyInternship = record.training();
            final boolean hasTimeLeft = now < record.libraryUntil()
              || studyInternship != null && !studyInternship.practical() && record.libraryUntil() + 2 * DAY > now;
            if (BuildingUtils.canAutoHire(library, module.getHiringMode(), module.getJobEntry()))
            {
                if (enabled && hasTimeLeft
                      || ProviderMilitary.changeHold(citizen, MilitaryApi.CitizenOperation.TRAIN, null, null) != null
                      || !module.removeCitizen(citizen))
                {
                    return record;
                }
                return new CareerProgress.Record(null, record.history(), record.training(),
                  record.educationCompleted() + (record.educationEvidence() ? 1 : 0), 0L, null, false, Math.max(record.trainingRetryAt(), now + DAY));
            }
        }
        return new CareerProgress.Record(record.current(), record.history(), record.training(), record.educationCompleted(),
          0, null, record.educationEvidence(), Math.max(record.trainingRetryAt(), now + DAY));
    }

    private static List<Mentor> mentors(final List<ICitizenData> citizens, final Map<UUID, CareerProgress.Record> records)
    {
        final List<Mentor> result = new ArrayList<>();
        for (final ICitizenData citizen : citizens)
        {
            final var entry = records.get(citizen.getUUID());
            final var role = entry.role(entry.current());
            if (!educationRole(entry.current()) && availableForTraining(citizen)
                  && role.rank().ordinal() >= CareerProgress.Rank.EXPERIENCED.ordinal())
            {
                result.add(new Mentor(citizen, entry.current(), role));
            }
        }
        return result.stream().sorted(Comparator.comparingInt((Mentor mentor) -> mentor.achievement().rank().ordinal()).reversed()
          .thenComparingInt(mentor -> mentor.person().getId())).toList();
    }

    private static CareerProgress.Record reconcileTraining(final IColony colony, final ICitizenData citizen, final CareerProgress.Record record,
      final Map<UUID, ICitizenData> present, final Map<UUID, CareerProgress.Record> records, final long now,
      final boolean internships, final boolean apprenticeships, final boolean performedActivity)
    {
        final var training = record.training();
        if (training == null)
        {
            return record;
        }
        final var mentor = present.get(training.mentor());
        final var mentorRecord = records.get(training.mentor());
        final boolean stopped = training.stage() == CareerProgress.Stage.INTERNSHIP ? !internships : !apprenticeships;
        final boolean stillTrainee = !citizen.isChild() && (training.practical() ? training.target().equals(record.current())
          : ModJobs.STUDENT_ID.equals(record.current()));
        if (stopped || !stillTrainee || training.expired(now) || mentor == null && colony.getCitizenManager().getCurrentCitizenCount() <= MAX_OBSERVATIONS
              || mentorRecord != null && !training.target().equals(mentorRecord.current()))
        {
            return endTraining(record, now + DAY);
        }
        final boolean supervised = mentor != null && availableForTraining(mentor) && availableForTraining(citizen)
          && (!training.practical() || citizen.getWorkBuilding() == mentor.getWorkBuilding());
        final var next = training.advance(now, supervised, performedActivity);
        if (next.completed())
        {
            final Map<ResourceLocation, CareerProgress.Role> history = new HashMap<>(record.history());
            history.put(training.target(), record.role(training.target()).complete(training.stage()));
            return new CareerProgress.Record(record.current(), Map.copyOf(history), null, record.educationCompleted(),
              record.libraryUntil(), record.librarySite(), record.educationEvidence(), now + DAY);
        }
        return new CareerProgress.Record(record.current(), record.history(), next, record.educationCompleted(), record.libraryUntil(),
          record.librarySite(), record.educationEvidence(), record.trainingRetryAt());
    }

    private static CareerProgress.Record enlist(final IColony colony, final ICitizenData citizen, final CareerProgress.Record record,
      final List<Mentor> mentors, final Set<UUID> busyMentors, final boolean internships, final boolean apprenticeships, final long now)
    {
        if (!availableForTraining(citizen) || now < record.trainingRetryAt()
              || colony.getWorld() instanceof ServerLevel level
                && WorkforceAssignments.get(level).assignment(colony.getID(), citizen.getUUID()).protectedJob())
        {
            return record;
        }
        final boolean studying = ModJobs.STUDENT_ID.equals(record.current());
        if (!studying && record.role(record.current()).rank().ordinal() >= CareerProgress.Rank.EXPERIENCED.ordinal())
        {
            return record;
        }
        for (final Mentor mentor : mentors)
        {
            if (mentor.person() == citizen || busyMentors.contains(mentor.person().getUUID()))
            {
                continue;
            }
            final boolean practical = mentor.role().equals(record.current()) && citizen.getWorkBuilding() == mentor.person().getWorkBuilding();
            if (!practical && !(studying && record.libraryUntil() > now && internships))
            {
                continue;
            }
            final var target = record.role(mentor.role());
            if (target.rank().ordinal() >= CareerProgress.Rank.EXPERIENCED.ordinal() || target.apprenticeship())
            {
                continue;
            }
            final CareerProgress.Stage stage;
            if ((target.internship() || !internships) && practical && apprenticeships)
            {
                stage = CareerProgress.Stage.APPRENTICESHIP;
            }
            else if (!target.internship() && internships && target.rank() == CareerProgress.Rank.LEARNING)
            {
                stage = CareerProgress.Stage.INTERNSHIP;
            }
            else
            {
                continue;
            }
            final long days = AutopilotConfig.get(colony,
              stage == CareerProgress.Stage.INTERNSHIP ? AutopilotConfig.INTERNSHIP_DAYS : AutopilotConfig.APPRENTICESHIP_DAYS);
            if (ProviderMilitary.changeHold(citizen, MilitaryApi.CitizenOperation.TRAIN, mentor.role(), mentor.person().getWorkBuilding().getID()) != null
                  || ProviderMilitary.changeHold(mentor.person(), MilitaryApi.CitizenOperation.TRAIN, mentor.role(), mentor.person().getWorkBuilding().getID()) != null)
            {
                continue;
            }
            return new CareerProgress.Record(record.current(), record.history(),
              new CareerProgress.Training(stage, mentor.role(), mentor.person().getUUID(), days * DAY, now, now + (3 * days + 2) * DAY,
                false, practical),
              record.educationCompleted(), record.libraryUntil(), record.librarySite(), record.educationEvidence(), record.trainingRetryAt());
        }
        return record;
    }

    record TrainingReview(long matched, boolean ready) {}

    TrainingReview addonTraining(final IColony colony, final ResourceLocation role, final com.backwards.colonyautopilot.api.AddonApi.Region region,
      final BlockPos workplace, final int requested, final boolean dispatch)
    {
        if (!(colony.getWorld() instanceof ServerLevel level)) { return new TrainingReview(0, false); }
        final var citizens = colony.getCitizenManager().getCitizens();
        final var observed = citizens.stream().limit(MAX_OBSERVATIONS).toList();
        final var saved = CareerRecords.find(level);
        if (saved == null) { return new TrainingReview(0, false); }
        final Map<UUID, CareerProgress.Record> records = new HashMap<>();
        final Set<UUID> busyMentors = new HashSet<>();
        long matched = 0;
        int programs = 0;
        for (final var citizen : observed)
        {
            final var record = saved.read(colony.getID(), citizen.getUUID());
            records.put(citizen.getUUID(), record);
            if (inProgram(record)) { programs++; }
            final var training = record.training();
            if (training != null)
            {
                busyMentors.add(training.mentor());
                if (role.equals(training.target()) && addonWorkplace(citizen, region, workplace)) { matched++; }
            }
        }
        final boolean internships = AutopilotConfig.get(colony, AutopilotConfig.INTERNSHIPS);
        final boolean apprenticeships = AutopilotConfig.get(colony, AutopilotConfig.APPRENTICESHIPS);
        if (matched >= requested || citizens.size() > MAX_OBSERVATIONS || !internships && !apprenticeships
              || !GovernorSettings.permits(colony, StrategicPolicy.Category.EMPLOYMENT)
              || programs >= AutopilotConfig.get(colony, AutopilotConfig.TRAINING_LIMIT)) { return new TrainingReview(matched, false); }
        final var qualified = mentors(observed, records).stream().filter(mentor -> role.equals(mentor.role())
          && addonWorkplace(mentor.person(), region, workplace)).toList();
        for (final var citizen : observed)
        {
            final var before = records.get(citizen.getUUID());
            if (before.training() != null || !addonWorkplace(citizen, region, workplace)) { continue; }
            final var after = enlist(colony, citizen, before, qualified, busyMentors, internships, apprenticeships, level.getGameTime());
            if (after.training() != null)
            {
                if (dispatch)
                {
                    saved.write(colony.getID(), citizen.getUUID(), after);
                }
                return new TrainingReview(dispatch ? matched + 1 : matched, true);
            }
        }
        return new TrainingReview(matched, false);
    }

    private static boolean addonWorkplace(final ICitizenData citizen, final com.backwards.colonyautopilot.api.AddonApi.Region region, final BlockPos workplace)
    {
        final var work = citizen.getWorkBuilding();
        return work != null && AddonRuntime.inside(region, work.getID()) && (workplace == null || workplace.equals(work.getID()));
    }

    private static CareerProgress.Record endTraining(final CareerProgress.Record record, final long retryAt)
    {
        return new CareerProgress.Record(record.current(), record.history(), null, record.educationCompleted(), record.libraryUntil(),
          record.librarySite(), record.educationEvidence(), retryAt);
    }

    private static Course availableCourse(final List<IBuilding> buildings, final ServerLevel level)
    {
        // The native Student AI reads item values; datapack entry ids need not be item ids.
        final Set<Item> studyItems = StudyItemListener.INSTANCE.getEntries().values().stream()
          .map(StudyItem::item).collect(Collectors.toSet());
        if (studyItems.isEmpty())
        {
            return null;
        }
        for (final IBuilding building : buildings)
        {
            if (!(building instanceof BuildingLibrary library) || !operational(library)
                  || !ColonyPlanning.unlocked(library.getColony(), library.getBuildingType().getBuildingBlock(), library.getBuildingLevel()))
            {
                continue;
            }
            final var shelves = library.getRandomBookShelf();
            if (!level.isLoaded(shelves) || !level.getBlockState(shelves).is(net.neoforged.neoforge.common.Tags.Blocks.BOOKSHELVES))
            {
                continue;
            }
            final var module = library.getModuleMatching(WorkerBuildingModule.class,
              slot -> ModJobs.STUDENT_ID.equals(slot.getJobEntry().getKey()));
            if (module != null && !module.isFull() && BuildingUtils.canAutoHire(library, module.getHiringMode(), module.getJobEntry())
                  && com.minecolonies.api.util.InventoryUtils.hasBuildingEnoughElseCount(library, stack -> studyItems.contains(stack.getItem()), 1) > 0)
            {
                return new Course(library, module);
            }
        }
        return null;
    }

    private static boolean enroll(final IColony colony, final Course course, final List<ICitizenData> citizens, final CareerRecords records, final long now)
    {
        final var candidate = citizens.stream().filter(citizen -> !citizen.isChild() && !citizen.isPaused() && citizen.getJob() == null
                 && citizen.getHomeBuilding() != null && citizen.getCitizenDiseaseHandler() != null && !citizen.getCitizenDiseaseHandler().isSick()
                 && citizen.getSaturation() >= 6 && citizen.getEntity().filter(net.minecraft.world.entity.Entity::isAlive).isPresent())
          .filter(citizen -> records.read(colony.getID(), citizen.getUUID()).trainingRetryAt() <= now)
          .filter(citizen -> !WorkforceAssignments.get((ServerLevel) colony.getWorld()).assignment(colony.getID(), citizen.getUUID()).protectedJob())
          .filter(citizen -> ProviderMilitary.changeHold(citizen, MilitaryApi.CitizenOperation.TRAIN, ModJobs.STUDENT_ID, course.library().getID()) == null)
          .min(Comparator.comparingInt((ICitizenData citizen) -> citizen.getCitizenSkillHandler().getLevel(Skill.Intelligence))
            .thenComparingDouble(citizen -> citizen.getHomePosition().distSqr(course.library().getPosition())).thenComparingInt(ICitizenData::getId))
          .orElse(null);
        if (candidate == null || candidate.getJob() != null
              || ProviderMilitary.changeHold(candidate, MilitaryApi.CitizenOperation.TRAIN, ModJobs.STUDENT_ID, course.library().getID()) != null
              || !course.module().assignCitizen(candidate))
        {
            return false;
        }
        final var previous = records.read(colony.getID(), candidate.getUUID());
        final long length = AutopilotConfig.get(colony, AutopilotConfig.INTERNSHIPS)
          ? Math.max(EDUCATION_TERM, AutopilotConfig.get(colony, AutopilotConfig.INTERNSHIP_DAYS) * DAY + DAY) : EDUCATION_TERM;
        records.write(colony.getID(), candidate.getUUID(), new CareerProgress.Record(ModJobs.STUDENT_ID, previous.history(), null,
          previous.educationCompleted(), now + length, course.library().getID(), false, previous.trainingRetryAt()));
        return true;
    }

    private static boolean operational(final ICitizenData citizen)
    {
        return citizen.getJob() != null && operational(citizen.getWorkBuilding()) && !citizen.isPaused()
          && citizen.getEntity().filter(net.minecraft.world.entity.Entity::isAlive).isPresent();
    }

    private static boolean availableForTraining(final ICitizenData citizen)
    {
        return citizen.getJob() != null && operational(citizen.getWorkBuilding()) && citizen.getSaturation() >= 6
          && citizen.getColony().getWorld() instanceof ServerLevel level && SpecialistReadiness.activeWorker(level, citizen)
          && citizen.getEntity().filter(entity -> entity.getHealth() * 2 >= entity.getMaxHealth()).isPresent()
          && ProviderMilitary.changeHold(citizen, MilitaryApi.CitizenOperation.TRAIN,
            citizen.getJob().getJobRegistryEntry().getKey(), citizen.getWorkBuilding().getID()) == null;
    }

    private static boolean operational(final IBuilding building)
    {
        return building != null && building.getBuildingLevel() > 0 && !UpgradeDirector.tornDown(building)
          && building.getColony().getWorld() instanceof ServerLevel level && level.isLoaded(building.getPosition());
    }

    private static ResourceLocation profession(final ICitizenData citizen)
    {
        return citizen.getJob() == null ? null : citizen.getJob().getJobRegistryEntry().getKey();
    }

    private static CareerProgress.NativeEvidence evidence(final ICitizenData citizen)
    {
        final var skills = citizen.getCitizenSkillHandler();
        final var job = citizen.getJob();
        if (job == null || skills == null)
        {
            return new CareerProgress.NativeEvidence(0, 0, 0, 0, 0);
        }
        if (job.getWorkModule() instanceof WorkerBuildingModule module)
        {
            final Skill first = module.getPrimarySkill();
            final Skill second = module.getSecondarySkill();
            final var nativeSkills = skills.getSkills();
            final var primary = first == null ? null : nativeSkills.get(first);
            final var secondary = second == null ? null : nativeSkills.get(second);
            final double trainingXp = educationRole(profession(citizen)) ? skills.getTotalXP()
              : (primary == null ? 0 : primary.getExperience()) + (secondary == null ? 0 : secondary.getExperience());
            final int total = educationRole(profession(citizen))
              ? nativeSkills.values().stream().mapToInt(skill -> skill.getLevel()).sum() : 0;
            return new CareerProgress.NativeEvidence(first == null ? 0 : skills.getLevel(first), second == null ? 0 : skills.getLevel(second),
              total, trainingXp, job.getActionsDone());
        }
        return new CareerProgress.NativeEvidence(0, 0, 0, skills.getTotalXP(), job.getActionsDone());
    }

    static int workAffinity(final ICitizenData citizen, final ResourceLocation profession)
    {
        if (!enabled(citizen) || !(citizen.getColony().getWorld() instanceof ServerLevel level))
        {
            return 0;
        }
        final var career = CareerRecords.get(level).read(citizen.getColony().getID(), citizen.getUUID());
        return CareerProgress.affinity(career.role(profession), career.training(), profession);
    }

    static boolean training(final ICitizenData citizen)
    {
        if (educationRole(profession(citizen)))
        {
            return true;
        }
        if (!enabled(citizen) || !(citizen.getColony().getWorld() instanceof ServerLevel level))
        {
            return false;
        }
        final var records = CareerRecords.get(level);
        return records.read(citizen.getColony().getID(), citizen.getUUID()).training() != null
          || records.isMentor(citizen.getColony().getID(), citizen.getUUID());
    }

    private static boolean enabled(final ICitizenData citizen)
    {
        final IColony colony = citizen.getColony();
        return AutopilotConfig.get(colony, AutopilotConfig.CAREERS) || AutopilotConfig.get(colony, AutopilotConfig.EDUCATION)
          || AutopilotConfig.get(colony, AutopilotConfig.INTERNSHIPS) || AutopilotConfig.get(colony, AutopilotConfig.APPRENTICESHIPS);
    }
}
