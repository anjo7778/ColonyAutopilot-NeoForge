// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;

/** Tracks exact governor actions. Native owners provide evidence and keep their own orders and reservations. */
final class StrategicProjects
{
    private static final int MAX_PROPOSALS = 32;
    private static final int MAX_APPROVALS = 12;
    private static final int MAX_DISPATCHED = 32;
    private static final int MAX_HISTORY = 24;
    private static final int MAX_DISMISSED = 32;
    private static final int MAX_KEY_LENGTH = 512;
    private static final int MAX_DETAIL_LENGTH = 320;
    private static final long APPROVAL_ABSENCE_TICKS = 24_000;
    private static final long MISSING_GRACE_TICKS = 400;

    enum Status { PROPOSED, APPROVED, DISPATCHED, COMPLETED, CANCELLED, VANISHED }

    enum Observation { ACTIVE, COMPLETED, CANCELLED, MISSING, UNKNOWN }

    record Proposal(String id, StrategicPolicy.Category category, String detail)
    {
        Proposal
        {
            id = key(id);
            Objects.requireNonNull(category);
            Objects.requireNonNull(detail);
            if (detail.length() > MAX_DETAIL_LENGTH)
            {
                detail = detail.substring(0, MAX_DETAIL_LENGTH);
            }
        }
    }

    record Identity(String type, String key)
    {
        Identity
        {
            type = StrategicProjects.key(type);
            key = StrategicProjects.key(key);
        }
    }

    record Entry(Proposal proposal, Status status, long changedAt, Identity identity) {}

    private record Pending(Entry entry, long absentSince) {}
    private record Dispatched(Entry entry, long missingSince) {}

    private final Map<String, Pending> pending = new LinkedHashMap<>();
    private final Map<String, Dispatched> dispatched = new LinkedHashMap<>();
    private final ArrayDeque<Entry> history = new ArrayDeque<>();
    private final Set<String> dismissed = new LinkedHashSet<>();
    private final Runnable changed;
    private Set<String> offered = Set.of();

    StrategicProjects(final Runnable changed)
    {
        this.changed = Objects.requireNonNull(changed);
    }

    /** Reconciles the observed proposals after a complete governor review. Drafts are refreshed, while approved exact actions survive short interruptions. */
    void propose(final Collection<Proposal> proposals, final long now)
    {
        final Map<String, Proposal> next = new LinkedHashMap<>();
        for (final Proposal proposal : proposals)
        {
            if (next.size() >= MAX_PROPOSALS)
            {
                break;
            }
            if (!dispatched.containsKey(proposal.id()))
            {
                next.putIfAbsent(proposal.id(), proposal);
            }
        }
        offered = Set.copyOf(next.keySet());

        final Map<String, Pending> adjusted = new LinkedHashMap<>();
        for (final var current : next.values())
        {
            final Pending previous = pending.get(current.id());
            final Entry before = previous == null ? null : previous.entry();
            final boolean sameCategory = before != null && before.proposal().category() == current.category();
            final Status status = sameCategory ? before.status() : Status.PROPOSED;
            final long changedAt = sameCategory ? before.changedAt() : now;
            adjusted.put(current.id(), new Pending(new Entry(current, status, changedAt, null), -1));
        }
        pending.forEach((id, previous) -> {
            if (!offered.contains(id) && previous.entry().status() == Status.APPROVED)
            {
                final long started = continuedSince(previous.absentSince(), now);
                if (now - started < APPROVAL_ABSENCE_TICKS)
                {
                    adjusted.put(id, new Pending(previous.entry(), started));
                }
            }
        });
        final boolean modified = !adjusted.equals(pending);
        pending.clear();
        pending.putAll(adjusted);
        if (modified)
        {
            changed.run();
        }
    }

    boolean approve(final String id, final long now)
    {
        final Pending previous = pending.get(id);
        if (previous == null || !offered.contains(id) || dismissed(id))
        {
            return false;
        }
        if (previous.entry().status() == Status.APPROVED)
        {
            return true;
        }
        if (pending.values().stream().filter(entry -> entry.entry().status() == Status.APPROVED).limit(MAX_APPROVALS).count() >= MAX_APPROVALS)
        {
            return false;
        }
        pending.put(id, new Pending(new Entry(previous.entry().proposal(), Status.APPROVED, now, null), -1));
        changed.run();
        return true;
    }

    boolean revoke(final String id, final long now)
    {
        if (!approved(id))
        {
            return false;
        }
        final Pending previous = pending.remove(id);
        if (offered.contains(id))
        {
            pending.put(id, new Pending(new Entry(previous.entry().proposal(), Status.PROPOSED, now, null), -1));
        }
        changed.run();
        return true;
    }

    boolean approved(final String id)
    {
        final Pending previous = pending.get(id);
        return previous != null && previous.entry().status() == Status.APPROVED;
    }

    boolean dismiss(final String id, final long now)
    {
        if (!offered.contains(id) || dispatched.containsKey(id) || dismissed.size() >= MAX_DISMISSED || !dismissed.add(id))
        {
            return false;
        }
        revoke(id, now);
        changed.run();
        return true;
    }

    boolean resume(final String id)
    {
        if (!dismissed.remove(id))
        {
            return false;
        }
        changed.run();
        return true;
    }

    boolean dismissed(final String id)
    {
        return dismissed.contains(id);
    }

    void retainManualCancellation(final String id)
    {
        if (dismissed.size() < MAX_DISMISSED && dismissed.add(id))
        {
            changed.run();
        }
    }

    List<String> dismissed()
    {
        return List.copyOf(dismissed);
    }

    boolean canDispatch(final String id)
    {
        return dispatched.size() < MAX_DISPATCHED && !dispatched.containsKey(id) && !dismissed(id);
    }

    boolean dispatched(final String id, final Identity identity, final long now)
    {
        final Pending previous = pending.get(id);
        return previous != null && dispatched(previous.entry().proposal(), identity, now);
    }

    /** Only call after the owner accepts the validated action and returns its exact native identity. */
    boolean dispatched(final Proposal proposal, final Identity identity, final long now)
    {
        Objects.requireNonNull(identity);
        if (!canDispatch(proposal.id()) || hasIdentity(identity))
        {
            return false;
        }
        pending.remove(proposal.id());
        dispatched.put(proposal.id(), new Dispatched(new Entry(proposal, Status.DISPATCHED, now, identity), -1));
        changed.run();
        return true;
    }

    /** Applies a native completion or cancellation event to the corresponding dispatched action once. */
    boolean finish(final Identity identity, final Observation evidence, final long now)
    {
        final Status status = switch (evidence)
        {
            case COMPLETED -> Status.COMPLETED;
            case CANCELLED -> Status.CANCELLED;
            default -> null;
        };
        if (status == null)
        {
            return false;
        }
        final var iterator = dispatched.values().iterator();
        while (iterator.hasNext())
        {
            final Entry entry = iterator.next().entry();
            if (entry.identity().equals(identity))
            {
                iterator.remove();
                terminal(entry, status, now);
                return true;
            }
        }
        return false;
    }

    void observe(final Function<Entry, Observation> nativeEvidence, final long now)
    {
        final var iterator = dispatched.entrySet().iterator();
        while (iterator.hasNext())
        {
            final var slot = iterator.next();
            final Dispatched previous = slot.getValue();
            final Entry entry = previous.entry();
            final Observation evidence = nativeEvidence.apply(entry);
            final long since = evidence == Observation.MISSING ? continuedSince(previous.missingSince(), now) : -1;
            final Status terminal = switch (evidence)
            {
                case COMPLETED -> Status.COMPLETED;
                case CANCELLED -> Status.CANCELLED;
                case MISSING -> now - since >= MISSING_GRACE_TICKS ? Status.VANISHED : null;
                case ACTIVE, UNKNOWN -> null;
            };
            if (terminal != null)
            {
                iterator.remove();
                terminal(entry, terminal, now);
            }
            else if (since != previous.missingSince())
            {
                slot.setValue(new Dispatched(entry, since));
                changed.run();
            }
        }
    }

    Entry entry(final String id)
    {
        final Dispatched open = dispatched.get(id);
        if (open != null)
        {
            return open.entry();
        }
        final Pending proposal = pending.get(id);
        return proposal == null ? null : proposal.entry();
    }

    List<Entry> current()
    {
        final List<Entry> result = new ArrayList<>(pending.size() + dispatched.size());
        dispatched.values().forEach(entry -> result.add(entry.entry()));
        pending.values().forEach(entry -> result.add(entry.entry()));
        return List.copyOf(result);
    }

    /** Latest terminal decisions appear first. */
    List<Entry> history()
    {
        return List.copyOf(history);
    }

    boolean empty()
    {
        return pending.isEmpty() && dispatched.isEmpty() && history.isEmpty() && dismissed.isEmpty();
    }

    boolean hasIdentity(final Identity identity)
    {
        return dispatched.values().stream().anyMatch(entry -> identity.equals(entry.entry().identity()));
    }

    private void terminal(final Entry entry, final Status status, final long now)
    {
        history.addFirst(new Entry(entry.proposal(), status, now, entry.identity()));
        if (history.size() > MAX_HISTORY)
        {
            history.removeLast();
        }
        changed.run();
    }

    CompoundTag save()
    {
        final ListTag proposals = new ListTag();
        pending.values().forEach(entry -> proposals.add(save(entry.entry(), entry.absentSince())));
        final ListTag active = new ListTag();
        dispatched.values().forEach(entry -> active.add(save(entry.entry(), entry.missingSince())));
        final ListTag terminal = new ListTag();
        history.forEach(entry -> terminal.add(save(entry, -1)));
        final var result = new CompoundTag();
        result.put("pending", proposals);
        result.put("active", active);
        result.put("history", terminal);
        final ListTag rejected = new ListTag();
        dismissed.forEach(id -> rejected.add(net.minecraft.nbt.StringTag.valueOf(id)));
        result.put("dismissed", rejected);
        return result;
    }

    static StrategicProjects load(final CompoundTag root, final Runnable changed)
    {
        final var result = new StrategicProjects(changed);
        root.getList("active", Tag.TAG_COMPOUND).stream().limit(MAX_DISPATCHED).map(CompoundTag.class::cast).forEach(tag -> {
            final Entry entry = loadEntry(tag);
            if (entry != null && entry.status() == Status.DISPATCHED && entry.identity() != null && !result.hasIdentity(entry.identity()))
            {
                result.dispatched.putIfAbsent(entry.proposal().id(), new Dispatched(entry, loadSince(tag)));
            }
        });
        int approvals = 0;
        int drafts = 0;
        for (final Tag child : root.getList("pending", Tag.TAG_COMPOUND).stream().limit(MAX_PROPOSALS + MAX_APPROVALS).toList())
        {
            final CompoundTag tag = (CompoundTag) child;
            final Entry entry = loadEntry(tag);
            if (entry == null || result.entry(entry.proposal().id()) != null || entry.identity() != null)
            {
                continue;
            }
            final boolean include = switch (entry.status())
            {
                case PROPOSED -> drafts++ < MAX_PROPOSALS;
                case APPROVED -> approvals++ < MAX_APPROVALS;
                default -> false;
            };
            if (include)
            {
                result.pending.put(entry.proposal().id(), new Pending(entry, loadSince(tag)));
            }
        }
        root.getList("history", Tag.TAG_COMPOUND).stream().limit(MAX_HISTORY).map(CompoundTag.class::cast).forEach(tag -> {
            final Entry entry = loadEntry(tag);
            if (entry != null && entry.identity() != null && (entry.status() == Status.COMPLETED || entry.status() == Status.CANCELLED
                  || entry.status() == Status.VANISHED))
            {
                result.history.addLast(entry);
            }
        });
        root.getList("dismissed", Tag.TAG_STRING).stream().limit(MAX_DISMISSED).map(Tag::getAsString)
          .filter(id -> !id.isBlank() && id.length() <= MAX_KEY_LENGTH && !result.dispatched.containsKey(id))
          .forEach(result.dismissed::add);
        return result;
    }

    private static CompoundTag save(final Entry entry, final long since)
    {
        final var tag = new CompoundTag();
        final var proposal = entry.proposal();
        tag.putString("id", proposal.id());
        tag.putString("category", proposal.category().name());
        tag.putString("detail", proposal.detail());
        tag.putString("status", entry.status().name());
        tag.putLong("changed_at", entry.changedAt());
        if (since >= 0)
        {
            tag.putLong("since", since);
        }
        if (entry.identity() != null)
        {
            tag.putString("owner_type", entry.identity().type());
            tag.putString("owner_key", entry.identity().key());
        }
        return tag;
    }

    private static Entry loadEntry(final CompoundTag tag)
    {
        try
        {
            final var proposal = new Proposal(tag.getString("id"), StrategicPolicy.Category.valueOf(tag.getString("category")), tag.getString("detail"));
            final var status = Status.valueOf(tag.getString("status"));
            final boolean linked = tag.contains("owner_type", Tag.TAG_STRING) || tag.contains("owner_key", Tag.TAG_STRING);
            final var identity = linked ? new Identity(tag.getString("owner_type"), tag.getString("owner_key")) : null;
            return new Entry(proposal, status, Math.max(0, tag.getLong("changed_at")), identity);
        }
        catch (final IllegalArgumentException ignored)
        {
            // Saves from an older or newer format can omit or introduce categories and states.
            return null;
        }
    }

    private static long loadSince(final CompoundTag tag)
    {
        return tag.contains("since", Tag.TAG_LONG) ? Math.max(-1, tag.getLong("since")) : -1;
    }

    private static long continuedSince(final long since, final long now)
    {
        return since < 0 || since > now ? now : since;
    }

    private static String key(final String input)
    {
        if (input == null || input.isBlank() || input.length() > MAX_KEY_LENGTH)
        {
            throw new IllegalArgumentException("Invalid strategic project key");
        }
        return input;
    }
}
