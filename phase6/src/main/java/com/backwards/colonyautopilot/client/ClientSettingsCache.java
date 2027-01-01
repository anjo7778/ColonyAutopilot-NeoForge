// Colony Autopilot - created by Backwards - https://www.curseforge.com/members/backwards/projects - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot.client;

import com.backwards.colonyautopilot.net.SettingsPayloads.SettingsSnapshot;
import com.backwards.colonyautopilot.net.SettingsPayloads.PlanningSnapshot;
import com.backwards.colonyautopilot.net.DashboardPayloads.DashboardSnapshot;
import com.backwards.colonyautopilot.net.LiveDashboardPayloads.Revision;
import com.minecolonies.api.items.component.ColonyId;

import java.util.HashMap;
import java.util.Map;
import java.util.function.Consumer;

public final class ClientSettingsCache
{
    private static final Map<ColonyId, SettingsSnapshot> latest = new HashMap<>();

    private static Consumer<SettingsSnapshot> presenter = snapshot -> {};
    private static Consumer<PlanningSnapshot> planningPresenter = snapshot -> {};
    private static DashboardSnapshot dashboard;
    private static boolean dashboardRevisionBacked;
    private static Consumer<DashboardSnapshot> dashboardPresenter = snapshot -> {};
    private static Consumer<Revision> dashboardWatch = revision -> {};

    private ClientSettingsCache()
    {
    }

    public static void onSnapshot(final SettingsSnapshot snapshot)
    {
        latest.put(snapshot.colony(), snapshot);
        presenter.accept(snapshot);
    }

    public static SettingsSnapshot latest(final ColonyId colony)
    {
        return latest.get(colony);
    }

    public static void present(final Consumer<SettingsSnapshot> viewer)
    {
        presenter = viewer;
    }

    public static void onPlanningSnapshot(final PlanningSnapshot snapshot)
    {
        planningPresenter.accept(snapshot);
    }

    static void presentPlanning(final Consumer<PlanningSnapshot> viewer)
    {
        planningPresenter = viewer;
    }

    static void withdrawPlanning(final Consumer<PlanningSnapshot> viewer)
    {
        if (planningPresenter == viewer)
        {
            planningPresenter = snapshot -> {};
        }
    }

    public static void onDashboardSnapshot(final DashboardSnapshot snapshot)
    {
        if (!dashboardRevisionBacked) { dashboard = snapshot; }
        dashboardPresenter.accept(snapshot);
    }

    public static void onDashboardRevision(final Revision revision) { dashboardWatch.accept(revision); }

    static void presentDashboardWatch(final Consumer<Revision> watcher) { dashboardWatch = watcher; }

    static void withdrawDashboardWatch(final Consumer<Revision> watcher)
    {
        if (dashboardWatch == watcher) { dashboardWatch = revision -> {}; }
    }

    static void rememberDashboardRevision(final DashboardSnapshot snapshot)
    {
        dashboard = snapshot;
        dashboardRevisionBacked = true;
    }

    public static DashboardSnapshot latestDashboard(final ColonyId colony)
    {
        return dashboard != null && dashboard.colony().equals(colony) ? dashboard : null;
    }

    static void presentDashboard(final Consumer<DashboardSnapshot> viewer)
    {
        dashboardPresenter = viewer;
    }

    static void withdrawDashboard(final Consumer<DashboardSnapshot> viewer)
    {
        if (dashboardPresenter == viewer)
        {
            dashboardPresenter = snapshot -> {};
            dashboard = null;
            dashboardRevisionBacked = false;
        }
    }

    public static void withdraw(final Consumer<SettingsSnapshot> viewer)
    {
        if (presenter == viewer)
        {
            presenter = snapshot -> {};
        }
    }

    public static void clear()
    {
        latest.clear();
        presenter = snapshot -> {};
        planningPresenter = snapshot -> {};
        dashboard = null;
        dashboardRevisionBacked = false;
        dashboardPresenter = snapshot -> {};
        dashboardWatch = revision -> {};
    }
}
