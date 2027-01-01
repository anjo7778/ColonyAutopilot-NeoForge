// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.ArrayDeque;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.function.Predicate;

/** Owns only Autopilot claims. Native adapters verify work and keep ownership of physical inventory and world changes. */
final class CooperativeTasks extends SavedData
{
    private static final String FILE = "colonyautopilot_cooperation";
    private static final Factory<CooperativeTasks> FACTORY = new Factory<>(CooperativeTasks::new, CooperativeTasks::load, null);
    private static final int MAX_TASKS = 2_048;
    private static final int MAX_KEYS = 64;
    private static final int MAX_KEY_LENGTH = 192;

    enum State { QUEUED, ACTIVE, COMPLETED, CANCELLED }

    record Task(String id, String project, int priority, Set<String> claims, Set<String> prerequisites,
                State state, UUID worker, long expiresAt)
    {
        Task as(final State next, final UUID owner, final long expiry)
        {
            return new Task(id, project, priority, claims, prerequisites, next, owner, expiry);
        }
    }

    /** Transient authority for callbacks that can outlive a worker's original assignment. */
    record Lease(String task, UUID worker, long generation) {}

    /** Saved intent only. Resuming still requires the native orders, material bill and fresh cell checks. */
    record BuilderLoan(int origin, int destination, int citizen, UUID worker, ResourceLocation homeMaterial, ResourceLocation material, long until) {}

    private final Map<Integer, Ledger> colonies = new HashMap<>();
    private final Map<Integer, BuilderLoan> builderLoans = new HashMap<>();

    static CooperativeTasks get(final ServerLevel level)
    {
        return level.getDataStorage().computeIfAbsent(FACTORY, FILE);
    }

    static CooperativeTasks find(final ServerLevel level)
    {
        return level.getDataStorage().get(FACTORY, FILE);
    }

    Ledger ledger(final int colony)
    {
        return colonies.computeIfAbsent(colony, ignored -> new Ledger(this::setDirty));
    }

    void remove(final int colony)
    {
        final boolean hadLoan = builderLoans.remove(colony) != null;
        if (colonies.remove(colony) != null || hadLoan)
        {
            setDirty();
        }
    }

    BuilderLoan builderLoan(final int colony) { return builderLoans.get(colony); }

    void builderLoan(final int colony, final BuilderLoan loan)
    {
        if (loan == null)
        {
            if (builderLoans.remove(colony) != null) { setDirty(); }
        }
        else if (builderLoans.containsKey(colony) || builderLoans.size() < MAX_TASKS)
        {
            builderLoans.put(colony, loan);
            setDirty();
        }
    }

    static final class Ledger
    {
        private final Map<String, Task> tasks = new LinkedHashMap<>();
        private final Map<String, String> resources = new HashMap<>();
        private final Map<UUID, Task> workers = new HashMap<>();
        private final Map<String, Integer> projects = new HashMap<>();
        private final Map<String, Set<String>> dependents = new HashMap<>();
        private final Map<String, Lease> leases = new HashMap<>();
        private final Set<Task> queued = new TreeSet<>(Comparator.comparingInt(Task::priority).reversed().thenComparing(Task::id));
        private final Runnable onChange;
        private long generation;
        private long expiredAt = -1;

        Ledger(final Runnable onChange)
        {
            this.onChange = onChange;
        }

        Task task(final String id)
        {
            return tasks.get(id);
        }

        List<Task> tasks()
        {
            return List.copyOf(tasks.values());
        }

        List<Task> active()
        {
            return List.copyOf(workers.values());
        }

        List<Task> ready(final int limit)
        {
            return queued.stream().filter(this::ready).limit(Math.max(0, limit)).toList();
        }

        boolean offer(final String id, final String project, final int priority, final Set<String> claims, final Set<String> prerequisites)
        {
            final Task existing = task(id);
            if (existing != null)
            {
                return existing.project().equals(project) && existing.claims().equals(claims) && existing.prerequisites().equals(prerequisites)
                  && existing.state() != State.CANCELLED;
            }
            // Accept dependencies on existing tasks only. Dependency edges are immutable, so cycles cannot be introduced.
            if (tasks.size() >= MAX_TASKS || !validKey(id) || !validKey(project) || claims.size() > MAX_KEYS || prerequisites.size() > MAX_KEYS
                  || !claims.stream().allMatch(CooperativeTasks::validKey)
                  || prerequisites.stream().anyMatch(key -> !tasks.containsKey(key) || tasks.get(key).state() == State.CANCELLED))
            {
                return false;
            }
            final Task waiting = new Task(id, project, priority, Set.copyOf(claims), Set.copyOf(prerequisites), State.QUEUED, null, -1);
            tasks.put(id, waiting);
            queued.add(waiting);
            prerequisites.forEach(prerequisite -> dependents.computeIfAbsent(prerequisite, unused -> new LinkedHashSet<>()).add(id));
            onChange.run();
            return true;
        }

        private boolean ready(final Task task)
        {
            return task.state() == State.QUEUED && task.claims().stream().noneMatch(resources::containsKey)
              && task.prerequisites().stream().allMatch(id -> tasks.get(id).state() == State.COMPLETED);
        }

        boolean claim(final String id, final UUID worker, final long now, final long leaseTicks,
          final int maxProjects, final int maxWorkersPerProject)
        {
            return acquire(id, worker, now, leaseTicks, maxProjects, maxWorkersPerProject) != null;
        }

        Lease acquire(final String id, final UUID worker, final long now, final long leaseTicks,
          final int maxProjects, final int maxWorkersPerProject)
        {
            if (worker == null || now < 0 || now == Long.MAX_VALUE || now < expiredAt || leaseTicks <= 0 || maxProjects < 1 || maxWorkersPerProject < 1)
            {
                return null;
            }
            expire(now);
            final Task task = task(id);
            if (task == null)
            {
                return null;
            }
            final long expiry = now + Math.min(leaseTicks, Long.MAX_VALUE - now);
            if (task.state() == State.ACTIVE && worker.equals(task.worker()))
            {
                if (expiry > task.expiresAt())
                {
                    final Task renewed = task.as(State.ACTIVE, worker, expiry);
                    tasks.put(id, renewed);
                    workers.put(worker, renewed);
                }
                return leases.get(id);
            }
            final int projectWorkers = projects.getOrDefault(task.project(), 0);
            if (!ready(task) || workers.containsKey(worker) || projectWorkers >= maxWorkersPerProject
                  || projectWorkers == 0 && projects.size() >= maxProjects)
            {
                return null;
            }
            final Task assigned = task.as(State.ACTIVE, worker, expiry);
            tasks.put(id, assigned);
            queued.remove(task);
            workers.put(worker, assigned);
            projects.merge(task.project(), 1, Integer::sum);
            for (final String resource : task.claims())
            {
                resources.put(resource, id);
            }
            final Lease lease = new Lease(id, worker, ++generation);
            leases.put(id, lease);
            return lease;
        }

        /** Switch one live worker without losing the old lease when the new task cannot be claimed. */
        Lease exchange(final Lease source, final String destination, final Set<String> retainedClaims, final long now,
          final long leaseTicks, final int maxProjects, final int maxWorkersPerProject)
        {
            if (now < 0 || now == Long.MAX_VALUE || now < expiredAt || leaseTicks <= 0 || maxProjects < 1 || maxWorkersPerProject < 1)
            {
                return null;
            }
            expire(now);
            if (!owns(source)) { return null; }
            final Task from = task(source.task());
            final Task to = task(destination);
            if (to == null || to.state() != State.QUEUED || !from.claims().containsAll(retainedClaims)
                  || !to.claims().containsAll(retainedClaims)
                  || !to.prerequisites().stream().allMatch(id -> tasks.get(id).state() == State.COMPLETED))
            {
                return null;
            }
            for (final String claim : to.claims())
            {
                final String owner = resources.get(claim);
                if (owner != null && (!owner.equals(from.id()) || !retainedClaims.contains(claim))) { return null; }
            }
            final int workersAfterRelease = projects.getOrDefault(to.project(), 0) - (from.project().equals(to.project()) ? 1 : 0);
            final int projectsAfterRelease = projects.size() - (projects.get(from.project()) == 1 ? 1 : 0);
            if (workersAfterRelease >= maxWorkersPerProject || workersAfterRelease == 0 && projectsAfterRelease >= maxProjects)
            {
                return null;
            }
            change(from, State.QUEUED);
            return acquire(destination, source.worker(), now, leaseTicks, maxProjects, maxWorkersPerProject);
        }

        Task claimNext(final UUID worker, final long now, final long leaseTicks, final int maxProjects, final int maxWorkers,
          final int budget, final Predicate<Task> eligible)
        {
            expire(now);
            for (final Task candidate : ready(budget))
            {
                if (eligible.test(candidate) && claim(candidate.id(), worker, now, leaseTicks, maxProjects, maxWorkers))
                {
                    return task(candidate.id());
                }
            }
            return null;
        }

        boolean complete(final String id, final UUID worker, final boolean verified)
        {
            return verified && changeOwned(id, worker, State.COMPLETED);
        }

        boolean complete(final Lease lease, final long now, final boolean verified)
        {
            if (now < 0 || now < expiredAt)
            {
                return false;
            }
            expire(now);
            return verified && owns(lease) && changeOwned(lease.task(), lease.worker(), State.COMPLETED);
        }

        boolean release(final Lease lease)
        {
            return owns(lease) && release(lease.task(), lease.worker());
        }

        boolean owns(final Lease lease)
        {
            return lease != null && leases.get(lease.task()) == lease;
        }

        boolean release(final String id, final UUID worker)
        {
            return changeOwned(id, worker, State.QUEUED);
        }

        boolean releaseWorker(final UUID worker)
        {
            final Task task = workers.get(worker);
            return task != null && release(task.id(), worker);
        }

        private boolean changeOwned(final String id, final UUID worker, final State newState)
        {
            final Task task = task(id);
            if (worker == null || task == null || task.state() != State.ACTIVE || !worker.equals(task.worker()))
            {
                return false;
            }
            change(task, newState);
            return true;
        }

        void expire(final long now)
        {
            if (now <= expiredAt)
            {
                return;
            }
            expiredAt = now;
            for (final Task task : List.copyOf(workers.values()))
            {
                if (task.expiresAt() <= now)
                {
                    change(task, State.QUEUED);
                }
            }
        }

        boolean cancel(final String id)
        {
            final Task task = task(id);
            if (task == null || task.state() == State.COMPLETED || task.state() == State.CANCELLED)
            {
                return false;
            }
            change(task, State.CANCELLED);
            final var waiting = new ArrayDeque<>(dependents.getOrDefault(id, Set.of()));
            while (!waiting.isEmpty())
            {
                final String child = waiting.removeFirst();
                final Task blocked = task(child);
                if (blocked.state() == State.QUEUED)
                {
                    change(blocked, State.CANCELLED);
                    waiting.addAll(dependents.getOrDefault(child, Set.of()));
                }
            }
            return true;
        }

        boolean forget(final String id)
        {
            final Task task = task(id);
            if (task == null || task.state() == State.ACTIVE || dependents.containsKey(id))
            {
                return false;
            }
            tasks.remove(id);
            queued.remove(task);
            task.prerequisites().forEach(prerequisite -> dependents.computeIfPresent(prerequisite, (key, children) -> {
                children.remove(id);
                return children.isEmpty() ? null : children;
            }));
            onChange.run();
            return true;
        }

        private void change(final Task task, final State state)
        {
            if (task.state() == State.ACTIVE)
            {
                workers.remove(task.worker(), task);
                leases.remove(task.id());
                projects.computeIfPresent(task.project(), (project, count) -> count == 1 ? null : count - 1);
                for (final String resource : task.claims())
                {
                    resources.remove(resource, task.id());
                }
            }
            queued.remove(task);
            final Task next = task.as(state, null, -1);
            tasks.put(task.id(), next);
            if (state == State.QUEUED)
            {
                queued.add(next);
            }
            if (state != State.QUEUED)
            {
                onChange.run();
            }
        }
    }

    @Override
    public CompoundTag save(final CompoundTag root, final HolderLookup.Provider registries)
    {
        final ListTag rows = new ListTag();
        colonies.forEach((id, ledger) -> ledger.tasks.values().forEach(task -> {
            final CompoundTag row = new CompoundTag();
            row.putInt("colony", id);
            row.putString("id", task.id());
            row.putString("project", task.project());
            row.putInt("priority", task.priority());
            row.putString("state", task.state() == State.ACTIVE ? State.QUEUED.name() : task.state().name());
            row.put("claims", strings(task.claims()));
            row.put("dependencies", strings(task.prerequisites()));
            rows.add(row);
        }));
        root.put("tasks", rows);
        final var loans = new ListTag();
        builderLoans.forEach((colony, loan) -> {
            final var row = new CompoundTag();
            row.putInt("colony", colony);
            row.putInt("origin", loan.origin());
            row.putInt("destination", loan.destination());
            row.putInt("citizen", loan.citizen());
            row.putUUID("worker", loan.worker());
            row.putString("homeMaterial", loan.homeMaterial().toString());
            row.putString("material", loan.material().toString());
            row.putLong("until", loan.until());
            loans.add(row);
        });
        root.put("builderLoans", loans);
        return root;
    }

    static CooperativeTasks load(final CompoundTag root, final HolderLookup.Provider registries)
    {
        final CooperativeTasks data = new CooperativeTasks();
        for (final Tag entry : root.getList("builderLoans", Tag.TAG_COMPOUND).stream().limit(MAX_TASKS).toList())
        {
            final var row = (CompoundTag) entry;
            final int colony = row.getInt("colony"), origin = row.getInt("origin"), destination = row.getInt("destination"), citizen = row.getInt("citizen");
            final long until = row.getLong("until");
            final var homeMaterial = ResourceLocation.tryParse(row.getString("homeMaterial"));
            final var material = ResourceLocation.tryParse(row.getString("material"));
            if (colony > 0 && origin > 0 && destination > 0 && origin != destination && citizen > 0 && until > 0
                  && row.hasUUID("worker") && homeMaterial != null && material != null && !homeMaterial.equals(material))
            {
                data.builderLoans.putIfAbsent(colony, new BuilderLoan(origin, destination, citizen, row.getUUID("worker"), homeMaterial, material, until));
            }
        }
        final Map<Integer, Map<String, State>> states = new HashMap<>();
        for (final Tag entry : root.getList("tasks", Tag.TAG_COMPOUND))
        {
            if (!(entry instanceof CompoundTag row) || !row.contains("colony", Tag.TAG_INT))
            {
                continue;
            }
            final Ledger ledger = data.ledger(row.getInt("colony"));
            final String id = row.getString("id");
            if (ledger.task(id) != null || !ledger.offer(id, row.getString("project"), row.getInt("priority"),
                  strings(row.getList("claims", Tag.TAG_STRING)), strings(row.getList("dependencies", Tag.TAG_STRING))))
            {
                continue;
            }
            final State state = switch (row.getString("state"))
            {
                case "COMPLETED" -> State.COMPLETED;
                case "CANCELLED" -> State.CANCELLED;
                default -> State.QUEUED;
            };
            states.computeIfAbsent(row.getInt("colony"), unused -> new HashMap<>()).put(id, state);
        }
        states.forEach((coloniesId, tasks) -> {
            final var ledger = data.ledger(coloniesId);
            tasks.forEach((id, state) -> ledger.change(ledger.task(id), state));
        });
        data.setDirty(false);
        return data;
    }

    private static boolean validKey(final String value)
    {
        return value != null && !value.isBlank() && value.length() <= MAX_KEY_LENGTH;
    }

    private static ListTag strings(final Set<String> values)
    {
        final ListTag tags = new ListTag();
        values.stream().sorted().map(StringTag::valueOf).forEach(tags::add);
        return tags;
    }

    private static Set<String> strings(final ListTag tags)
    {
        final Set<String> values = new LinkedHashSet<>();
        for (int index = 0; index < tags.size() && index <= MAX_KEYS; index++)
        {
            values.add(tags.getString(index));
        }
        return values;
    }
}
