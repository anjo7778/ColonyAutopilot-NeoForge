// Colony Autopilot - created by Backwards - https://www.curseforge.com/members/backwards/projects - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import net.minecraft.resources.ResourceLocation;

import java.util.Map;
import java.util.UUID;

final class CareerProgress
{
    static final long DAY = 24_000;
    private static final long MAX_SAMPLE_GAP = DAY / 4;
    private static final ResourceLocation PUPIL = ResourceLocation.fromNamespaceAndPath("minecolonies", "pupil");
    private static final ResourceLocation STUDENT = ResourceLocation.fromNamespaceAndPath("minecolonies", "student");

    enum Rank
    {
        LEARNING, QUALIFIED, EXPERIENCED, MASTER
    }

    enum Stage
    {
        INTERNSHIP, APPRENTICESHIP
    }

    record NativeEvidence(int primary, int secondary, int combinedSkillLevels, double experience, int actions)
    {
        boolean improvedFrom(final NativeEvidence previous)
        {
            return previous != null && (primary > previous.primary || secondary > previous.secondary
              || combinedSkillLevels > previous.combinedSkillLevels || experience > previous.experience + 0.001 || actions > previous.actions);
        }
    }

    record Role(int productiveDays, long lastProductiveDay, int primary, int secondary, boolean internship, boolean apprenticeship)
    {
        static final Role NEW = new Role(0, -1, 0, 0, false, false);

        Role observe(final NativeEvidence evidence, final boolean productive, final long day)
        {
            final boolean newDay = productive && day > lastProductiveDay && productiveDays < Integer.MAX_VALUE;
            return new Role(productiveDays + (newDay ? 1 : 0), newDay ? day : lastProductiveDay, evidence.primary(),
              evidence.secondary(), internship, apprenticeship);
        }

        Rank rank()
        {
            if (primary >= 20 && secondary >= 12 && productiveDays >= 10)
            {
                return Rank.MASTER;
            }
            if (primary >= 10 && secondary >= 5 && productiveDays >= 4)
            {
                return Rank.EXPERIENCED;
            }
            return apprenticeship || productiveDays >= 2 && primary >= 4 ? Rank.QUALIFIED : Rank.LEARNING;
        }

        Role complete(final Stage stage)
        {
            return new Role(productiveDays, lastProductiveDay, primary, secondary, internship || stage == Stage.INTERNSHIP,
              apprenticeship || stage == Stage.APPRENTICESHIP);
        }
    }

    record Training(Stage stage, ResourceLocation target, UUID mentor, long remaining, long sampledAt, long deadline, boolean practiced,
                    boolean practical)
    {
        Training advance(final long now, final boolean supervised, final boolean observedWork)
        {
            final long interval = now - sampledAt;
            final long progress = supervised && interval > 0 && interval <= MAX_SAMPLE_GAP ? interval : 0L;
            return new Training(stage, target, mentor, Math.max(0, remaining - progress), now, deadline,
              practiced || supervised && progress > 0 && observedWork, practical);
        }

        boolean completed()
        {
            return remaining == 0 && practiced;
        }

        boolean expired(final long now)
        {
            return now >= deadline;
        }
    }

    record Record(ResourceLocation current, Map<ResourceLocation, Role> history, Training training, int educationCompleted,
                  long libraryUntil, net.minecraft.core.BlockPos librarySite, boolean educationEvidence, long trainingRetryAt)
    {
        static final Record EMPTY = new Record(null, Map.of(), null, 0, 0, null, false, 0);

        Role role(final ResourceLocation profession)
        {
            return profession == null ? Role.NEW : history.getOrDefault(profession, Role.NEW);
        }
    }

    private CareerProgress() {}

    static boolean educationRole(final ResourceLocation role)
    {
        return PUPIL.equals(role) || STUDENT.equals(role);
    }

    static int affinity(final Role role, final Training current, final ResourceLocation profession)
    {
        final int qualification = switch (role.rank())
        {
            case LEARNING -> role.internship() ? 2 : 0;
            case QUALIFIED -> 4;
            case EXPERIENCED -> 7;
            case MASTER -> 10;
        };
        return qualification + (current != null && current.target().equals(profession) ? 2 : 0);
    }
}
