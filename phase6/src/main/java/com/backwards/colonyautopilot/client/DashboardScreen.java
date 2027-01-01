// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot.client;

import com.backwards.colonyautopilot.ColonyDashboard.Marker;
import com.backwards.colonyautopilot.ColonyDashboard.Section;
import com.backwards.colonyautopilot.ColonyAutopilot;
import com.backwards.colonyautopilot.LedgerFreshness;
import com.backwards.colonyautopilot.LedgerFreshness.Source;
import com.backwards.colonyautopilot.api.LedgerIntegration;
import com.backwards.colonyautopilot.net.DashboardPayloads.DashboardAction;
import com.backwards.colonyautopilot.net.DashboardPayloads.DashboardRequest;
import com.backwards.colonyautopilot.net.DashboardPayloads.DashboardSnapshot;
import com.backwards.colonyautopilot.net.LiveDashboardPayloads.Revision;
import com.backwards.colonyautopilot.net.LiveDashboardPayloads.WatchRequest;
import com.backwards.colonyautopilot.net.DashboardPayloads.Proposal;
import com.minecolonies.api.items.component.ColonyId;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;

/** A colony snapshot on demand; local tabs and map inspection do not make server requests. */
final class DashboardScreen extends Screen
{
    private static final String KEY = "colonyautopilot.dashboard.";
    private static final int REPLY_TIMEOUT_TICKS = 100;
    private static final int REQUEST_COOLDOWN_TICKS = 20;
    private static final int READ_RETRY_TICKS = REQUEST_COOLDOWN_TICKS + 5;
    private static final int WATCH_HEARTBEAT = 60;
    private static int nextWatch;
    private static final int BUTTON_HEIGHT = 20;
    private static final int MARGIN = 4;

    private enum Tab
    {
        OVERVIEW("overview"), MAP("map"), PROPOSALS("proposals"), HISTORY("history"),
        WORKERS("workers", "Population"), SUPPLIES("supplies", "Production"), RESEARCH("research", "Research"), ADDONS("addons");

        private final String key;
        private final String section;

        Tab(final String key)
        {
            this(key, "");
        }

        Tab(final String key, final String section)
        {
            this.key = key;
            this.section = section;
        }
    }

    private enum MapView { SCHEMATIC, LIST, COMMANDS }

    enum Layer
    {
        ALL, BUILDINGS, ACCESS, TERRAIN, PROTECTION, PROBLEMS;

        boolean includes(final String kind)
        {
            return switch (this)
            {
                case ALL -> true;
                case BUILDINGS -> switch (kind) { case "building", "planned_building", "protected_building", "planned", "construction", "rejected_plot" -> true; default -> false; };
                case ACCESS -> switch (kind) { case "road", "bridge", "tunnel", "corridor", "entrance", "road_pin" -> true; default -> false; };
                case TERRAIN -> switch (kind) { case "terrain", "expansion", "district" -> true; default -> false; };
                case PROTECTION -> switch (kind) { case "protected", "protected_building", "operating_area", "road_pin", "rejected_plot", "wall_preview" -> true; default -> false; };
                case PROBLEMS -> kind.equals("threat") || kind.equals("obstruction") || kind.equals("traffic");
            };
        }
    }

    private final ColonyId colony;
    private final String colonyName;
    private final Consumer<String> openSettings;
    private final boolean live;
    private final int watchNonce;
    private final Consumer<DashboardSnapshot> viewer = this::receiveUnversioned;
    private final Consumer<Revision> watcher = this::receiveRevision;
    private final Map<String, AbstractWidget> widgets = new LinkedHashMap<>();

    private DashboardSnapshot snapshot;
    private Tab tab = Tab.OVERVIEW;
    private MapView mapView = MapView.SCHEMATIC;
    private Layer layer = Layer.ALL;
    private String search = "";
    private boolean pendingSearch;
    private boolean detailedOverview;
    private List<Marker> shownMarkers = List.of();
    private List<Proposal> shownProposals = List.of();
    private int addonPage;
    private String proposalId;
    private BlockPos areaCorner;
    private int markerIndex;
    private int ticks;
    private int requestTick = -REQUEST_COOLDOWN_TICKS;
    private boolean issued, waiting;
    private boolean retryRead;
    private boolean waitingForAction;
    private long revision = -1;
    private LedgerFreshness observation;
    private int observedTick;
    private int revisionReceivedTick;
    private int actionNoticeUntil;
    private boolean dispatchingClick;
    private Runnable queuedClick;
    private Component feedback = Component.empty();

    private int left, top, bodyWidth, footer, fullBodyHeight;
    private int mapLeft, mapTop, mapWidth, mapHeight;
    private DashboardMap map;
    private Button refresh;

    DashboardScreen(final ColonyId colony, final String colonyName, final Consumer<String> openSettings)
    {
        this(colony, colonyName, openSettings, false);
    }

    DashboardScreen(final ColonyId colony, final String colonyName, final Consumer<String> openSettings, final boolean live)
    {
        super(label("title"));
        this.colony = colony;
        this.colonyName = colonyName;
        this.openSettings = openSettings;
        this.live = live;
        watchNonce = live ? ++nextWatch : 0;
    }

    static boolean supported()
    {
        final var listener = Minecraft.getInstance().getConnection();
        return listener != null && listener.hasChannel(DashboardRequest.TYPE);
    }

    @Override
    protected void init()
    {
        ClientSettingsCache.presentDashboard(viewer);
        if (live) { ClientSettingsCache.presentDashboardWatch(watcher); }
        if (snapshot == null && !hasLiveChannel())
        {
            snapshot = ClientSettingsCache.latestDashboard(colony);
        }
        if (!issued && supported())
        {
            issued = true;
            request();
            return;
        }
        rebuild();
    }

    @Override
    public void removed()
    {
        ClientSettingsCache.withdrawDashboard(viewer);
        if (live)
        {
            ClientSettingsCache.withdrawDashboardWatch(watcher);
            requestWatch(false);
        }
    }

    @Override
    public void onClose()
    {
        backToSettings(null);
    }

    @Override
    public boolean isPauseScreen()
    {
        return false;
    }

    @Override
    public void tick()
    {
        ticks++;
        if (pendingSearch) { rebuild(); }
        if (waiting && ticks - requestTick >= REPLY_TIMEOUT_TICKS)
        {
            waiting = false;
            waitingForAction = false;
            feedback = label("timeout");
            rebuild();
        }
        else if (waiting && retryRead && ticks - requestTick >= READ_RETRY_TICKS && supported())
        {
            retryRead = false;
            // A rapid reopen can share the previous screen's server read cooldown.
            requestObservation();
        }
        if (refresh != null)
        {
            refresh.active = supported() && !waiting && ticks - requestTick >= REQUEST_COOLDOWN_TICKS;
        }
        if (live && ticks % WATCH_HEARTBEAT == 0) { requestWatch(true); }
    }

    private void requestWatch(final boolean active)
    {
        if (hasLiveChannel())
        {
            PacketDistributor.sendToServer(new WatchRequest(colony, watchNonce, active));
        }
    }

    private boolean hasLiveChannel()
    {
        final var listener = Minecraft.getInstance().getConnection();
        return live && listener != null && listener.hasChannel(WatchRequest.TYPE);
    }

    private void receiveRevision(final Revision update)
    {
        final var fresh = update.snapshot();
        if (!acceptsRevision(colony, watchNonce, revision, waitingForAction, update)) { return; }
        revision = update.sequence();
        observation = update.observation();
        LedgerClient.observed(fresh.allowed() ? observation : null);
        revisionReceivedTick = ticks;
        observedTick = ticks - Math.max(0, update.sampleAge());
        final var before = feedback;
        final boolean keepFeedback = ticks < actionNoticeUntil && fresh.feedback().isEmpty();
        ClientSettingsCache.rememberDashboardRevision(fresh);
        receive(fresh);
        if (keepFeedback) { feedback = before; }
    }

    static boolean acceptsRevision(final ColonyId colony, final int nonce, final long latest, final boolean waitingForAction, final Revision update)
    {
        return update.snapshot().colony().equals(colony) && update.nonce() == nonce && update.sequence() > latest
          && (!waitingForAction || !update.snapshot().allowed());
    }

    private void receiveUnversioned(final DashboardSnapshot fresh)
    {
        if (!fresh.colony().equals(colony)) { return; }
        if (!hasLiveChannel() && revision < 0)
        {
            receive(fresh);
        }
        else if (waitingForAction && !fresh.feedback().isEmpty())
        {
            // Legacy action replies still carry feedback. Refresh observation through the ordered channel.
            actionNoticeUntil = ticks + 80;
            waiting = false;
            waitingForAction = false;
            feedback = Component.literal(fresh.feedback());
            rebuild();
            requestWatch(true);
        }
    }

    private void backToSettings(final String section)
    {
        if (minecraft != null && minecraft.player != null)
        {
            openSettings.accept(section);
        }
        else
        {
            super.onClose();
        }
    }

    private void receive(final DashboardSnapshot fresh)
    {
        if (!fresh.colony().equals(colony))
        {
            return;
        }
        snapshot = fresh;
        if (waitingForAction) { actionNoticeUntil = ticks + 80; }
        waiting = false;
        waitingForAction = false;
        feedback = Component.literal(fresh.feedback());
        rebuild();
    }

    private void request()
    {
        if (!supported() || waiting || ticks - requestTick < REQUEST_COOLDOWN_TICKS)
        {
            return;
        }
        markWaiting();
        retryRead = true;
        requestObservation();
    }

    private void requestObservation()
    {
        if (hasLiveChannel()) { requestWatch(true); }
        else { PacketDistributor.sendToServer(new DashboardRequest(colony)); }
    }

    private void act(final String action, final String target)
    {
        final var listener = Minecraft.getInstance().getConnection();
        if (!canEdit() || listener == null || !listener.hasChannel(DashboardAction.TYPE))
        {
            return;
        }
        markWaiting();
        waitingForAction = true;
        PacketDistributor.sendToServer(new DashboardAction(colony, action, target));
    }

    private boolean canEdit()
    {
        return snapshot != null && snapshot.allowed() && snapshot.canEdit() && !waiting;
    }

    private void markWaiting()
    {
        waiting = true;
        retryRead = false;
        requestTick = ticks;
        feedback = label("loading");
        rebuild();
    }

    private void rebuild()
    {
        pendingSearch = false;
        final String focus = widgets.entrySet().stream().filter(entry -> entry.getValue() == getFocused())
          .map(Map.Entry::getKey).findFirst().orElse(null);
        final int cursor = widgets.get("search") instanceof EditBox field ? field.getCursorPosition() : search.length();
        final Map<String, Double> scroll = new LinkedHashMap<>();
        widgets.forEach((id, widget) -> {
            if (widget instanceof DashboardText panel) { scroll.put(id, panel.scrollPosition()); }
        });
        refreshVisibleRecords();
        clearFocus();
        clearWidgets();
        widgets.clear();
        map = null;
        bodyWidth = Math.min(640, width - 20);
        left = (width - bodyWidth) / 2;
        top = 97;
        footer = height - 26;
        fullBodyHeight = Math.max(22, footer - top - 19);

        final boolean addonLinks = !LedgerIntegration.links().isEmpty();
        for (final Tab next : Tab.values())
        {
            if (next == Tab.ADDONS && !addonLinks) { continue; }
            final int index = next.ordinal();
            final int columns = index < 4 || addonLinks ? 4 : 3;
            final Button button = rowButton("tab_" + next.key, label(next.key), index % 4, columns, index < 4 ? 27 : 51, () -> {
                tab = next;
                rebuild();
            });
            button.active = tab != next;
        }
        rowButton("settings", label("settings"), 0, 4, footer, () -> backToSettings(null));
        rowButton("strategy", label("strategy.settings"), 1, 4, footer, () -> backToSettings("strategy"));
        rowButton("alerts", label("alert.settings"), 2, 4, footer, () -> backToSettings("dashboard"));
        refresh = rowButton("refresh", label("refresh"), 3, 4, footer, this::request);
        refresh.active = supported() && !waiting && ticks - requestTick >= REQUEST_COOLDOWN_TICKS;

        if (snapshot == null || !snapshot.allowed())
        {
            final Component status = snapshot != null ? label("denied") : supported() ? label("loading") : label("unsupported");
            text("status", top, fullBodyHeight, label("overview"), List.of(status));
        }
        else
        {
            addSearch(cursor);
            switch (tab)
            {
                case OVERVIEW -> overview();
                case MAP -> map();
                case PROPOSALS -> proposals();
                case HISTORY -> history();
                case WORKERS, SUPPLIES, RESEARCH -> section();
                case ADDONS -> addons();
            }
        }

        scroll.forEach((id, at) -> {
            if (widgets.get(id) instanceof DashboardText panel) { panel.restoreScroll(at); }
        });
        final AbstractWidget widget = widgets.get(focus);
        if (widget != null && widget.active)
        {
            setFocused(widget);
        }
    }

    private void addons()
    {
        final var entries = LedgerIntegration.links().stream().filter(link -> matches(search, link.title().getString(), link.id().toString())).toList();
        if (entries.isEmpty())
        {
            text("addons", top, fullBodyHeight, label("addons"), List.of(label("no_matches")));
            return;
        }
        final int capacity = Math.max(1, (fullBodyHeight - 24) / 23) * 2;
        addonPage = Math.clamp(addonPage, 0, (entries.size() - 1) / capacity);
        final int start = addonPage * capacity;
        for (int index = start; index < Math.min(start + capacity, entries.size()); index++)
        {
            final var link = entries.get(index);
            final int local = index - start;
            rowButton("addon_" + link.id(), link.title(), local % 2, 2, top + local / 2 * 23, () -> openAddon(link));
        }
        if (entries.size() > capacity)
        {
            rowButton("previous_addons", label("previous"), 0, 2, top + fullBodyHeight - BUTTON_HEIGHT, () -> {
                addonPage--;
                rebuild();
            }).active = addonPage > 0;
            rowButton("next_addons", label("next"), 1, 2, top + fullBodyHeight - BUTTON_HEIGHT, () -> {
                addonPage++;
                rebuild();
            }).active = start + capacity < entries.size();
        }
    }

    private void openAddon(final LedgerIntegration.Link link)
    {
        if (snapshot == null || !snapshot.allowed() || waiting) { return; }
        final Runnable back = () -> minecraft.setScreen(new DashboardScreen(colony, colonyName, openSettings, live));
        try
        {
            final Screen opened = link.create().apply(new LedgerIntegration.Context(colony, snapshot.canEdit(), back));
            if (opened == null) { feedback = label("addon_unavailable"); }
            else { minecraft.setScreen(opened); }
        }
        catch (final RuntimeException failure)
        {
            ColonyAutopilot.LOGGER.warn("Could not open Ledger screen {}", link.id(), failure);
            feedback = label("addon_unavailable");
        }
    }

    private void refreshVisibleRecords()
    {
        final Marker selected = marker();
        if (snapshot == null || !snapshot.allowed())
        {
            shownMarkers = List.of();
            shownProposals = List.of();
            markerIndex = 0;
            return;
        }
        shownMarkers = snapshot.data().markers().stream()
          .filter(entry -> layer.includes(entry.kind()) && matches(search, entry.kind(), entry.title(), entry.detail(), xyz(entry.position())))
          .toList();
        shownProposals = snapshot.proposals().stream()
          .filter(entry -> matches(search, entry.id(), entry.title(), entry.detail(), entry.status())).toList();
        final int found = selected == null ? -1 : DashboardMap.indexOf(shownMarkers, selected);
        markerIndex = found >= 0 ? found : Math.clamp(markerIndex, 0, Math.max(0, shownMarkers.size() - 1));
    }

    private void addSearch(final int cursor)
    {
        final var searchField = new EditBox(font, left, top - 25, bodyWidth, BUTTON_HEIGHT, label("search"));
        searchField.setHint(label("search"));
        searchField.setMaxLength(80);
        searchField.setValue(search);
        searchField.moveCursorTo(Math.min(cursor, search.length()), false);
        searchField.setResponder(value -> {
            search = value;
            pendingSearch = true;
        });
        widgets.put("search", searchField);
        addRenderableWidget(searchField);
    }

    static boolean matches(final String query, final String... fields)
    {
        if (query.isBlank()) { return true; }
        final String haystack = String.join(" ", fields).toLowerCase(Locale.ROOT);
        for (final String term : query.strip().toLowerCase(Locale.ROOT).split("\\s+"))
        {
            if (!haystack.contains(term)) { return false; }
        }
        return true;
    }

    private void overview()
    {
        final List<Component> rows = new ArrayList<>();
        rows.add(label(snapshot.canEdit() ? "manage" : "read_only").withStyle(ChatFormatting.GRAY));
        if (observation != null)
        {
            rows.add(freshness(Source.NATIVE).withStyle(ChatFormatting.GRAY));
        }
        final boolean compact = !detailedOverview && search.isBlank();
        if (compact)
        {
            final var project = overviewProject(snapshot.proposals());
            if (project != null)
            {
                rows.add(Component.literal(project.title()).withStyle(ChatFormatting.AQUA, ChatFormatting.BOLD));
                rows.add(Component.translatableWithFallback(KEY + "status." + project.status(), project.status()));
                rows.add(Component.literal(project.detail()));
            }
        }
        boolean found = false;
        for (final Section section : snapshot.data().sections())
        {
            if (compact && !section.title().equals("Strategy") && !section.title().equals("Construction")) { continue; }
            final var facts = section.lines().stream().filter(line -> matches(search, section.title(), line)).toList();
            if (facts.isEmpty()) { continue; }
            found = true;
            rows.add(Component.empty());
            rows.add(Component.literal(section.title()).withStyle(ChatFormatting.AQUA, ChatFormatting.BOLD));
            facts.stream().limit(compact ? 1 : facts.size()).forEach(line -> rows.add(Component.literal(line)));
        }
        if (!found && !search.isBlank()) { rows.add(label("no_matches")); }
        text("overview", top, fullBodyHeight - 23, label("overview"), rows);
        rowButton("overview_detail", label(detailedOverview ? "show_summary" : "show_details"), 0, 1,
          top + fullBodyHeight - BUTTON_HEIGHT, () -> { detailedOverview = !detailedOverview; rebuild(); }).active = search.isBlank();
    }

    static Proposal overviewProject(final List<Proposal> proposals)
    {
        return proposals.stream().filter(entry -> !entry.status().equals("dismissed")).findFirst().orElse(null);
    }

    private void section()
    {
        final List<Component> facts = snapshot.data().sections().stream().filter(section -> section.title().equals(tab.section))
          .flatMap(section -> section.lines().stream()).filter(line -> matches(search, tab.section, line))
          .<Component>map(Component::literal).toList();
        final List<Component> rows = new ArrayList<>();
        if (observation != null)
        {
            rows.add(freshness(tab == Tab.SUPPLIES ? Source.SUPPLIES : Source.NATIVE).withStyle(ChatFormatting.GRAY));
            if (tab == Tab.SUPPLIES) { rows.add(freshness(Source.FORECAST).withStyle(ChatFormatting.GRAY)); }
            if (tab == Tab.RESEARCH) { rows.add(freshness(Source.DEPENDENCIES).withStyle(ChatFormatting.GRAY)); }
        }
        rows.addAll(facts.isEmpty() ? List.of(label(search.isBlank() ? "no_section" : "no_matches")) : facts);
        text(tab.key, top, fullBodyHeight, label(tab.key), rows);
    }

    private void history()
    {
        final List<Component> rows = snapshot.history().stream().filter(line -> matches(search, line)).<Component>map(Component::literal).toList();
        text("history", top, fullBodyHeight - 23, label("history"),
          rows.isEmpty() ? List.of(label(search.isBlank() ? "no_history" : "no_matches")) : rows);
        rowButton("copy_diagnostics", label("copy_diagnostics"), 0, 1, top + fullBodyHeight - BUTTON_HEIGHT, () -> {
            minecraft.keyboardHandler.setClipboard(diagnostics(snapshot, observation));
            feedback = label("diagnostics_copied");
        });
    }

    static String diagnostics(final DashboardSnapshot view, final LedgerFreshness observation)
    {
        final List<String> result = new ArrayList<>();
        result.add("Colony Autopilot Ledger");
        if (observation != null)
        {
            result.add("World state: " + observation.state());
            for (final var source : Source.values())
            {
                final int age = observation.age(source);
                result.add(source + " observation: " + (age < 0 ? "unavailable" : age + " ticks old"));
            }
        }
        result.add("Sections: " + view.data().sections().size());
        result.add("Mapped locations: " + view.data().markers().size());
        result.add("Projects: " + view.proposals().size());
        result.add("History entries: " + view.history().size());
        return String.join(System.lineSeparator(), result);
    }

    private Proposal proposal()
    {
        if (shownProposals.isEmpty())
        {
            return null;
        }
        return shownProposals.stream().filter(entry -> entry.id().equals(proposalId)).findFirst().orElse(shownProposals.getFirst());
    }

    private void proposals()
    {
        final Proposal proposal = proposal();
        final var crews = snapshot.data().sections().stream().filter(section -> section.title().equals("Construction")).findFirst();
        if (proposal == null)
        {
            final List<Component> facts = new ArrayList<>(List.of(label(search.isBlank() ? "no_proposals" : "no_matches")));
            crews.ifPresent(section -> section.lines().stream().filter(line -> matches(search, section.title(), line))
              .map(Component::literal).forEach(facts::add));
            text("project", top, fullBodyHeight, label("proposals"), facts);
            return;
        }
        final List<Proposal> projects = shownProposals;
        final int index = projects.indexOf(proposal);
        final boolean editable = canEdit();
        final ProposalControls controls = ProposalControls.forStatus(proposal.status());
        final Button previous = rowButton("prev_proposal", label("previous"), 0, 2, top, () -> shiftProposal(index - 1));
        final Button next = rowButton("next_proposal", label("next"), 1, 2, top, () -> shiftProposal(index + 1));
        previous.active = index > 0;
        next.active = index < projects.size() - 1;
        final List<Component> facts = new ArrayList<>(List.of(
          label("entry", index + 1, projects.size()).withStyle(ChatFormatting.GRAY),
          Component.literal(proposal.title()).withStyle(ChatFormatting.AQUA, ChatFormatting.BOLD),
          Component.translatableWithFallback(KEY + "status." + proposal.status(), proposal.status()),
          Component.literal(proposal.detail()),
          Component.literal(proposal.id()).withStyle(ChatFormatting.GRAY)));
        crews.ifPresent(section -> {
            facts.add(Component.empty());
            facts.add(label("native_crews").withStyle(ChatFormatting.AQUA));
            section.lines().stream().filter(line -> matches(search, section.title(), line)).map(Component::literal).forEach(facts::add);
        });
        text("project", top + 24, fullBodyHeight - 48, label("proposals"), facts);

        if (controls.primary() != null)
        {
            rowButton("approve", label(controls.primary()), 0, 2, top + fullBodyHeight - BUTTON_HEIGHT,
              () -> act(controls.primary(), proposal.id())).active = editable;
        }
        if (controls.secondary() != null)
        {
            rowButton("reject", label(controls.secondary()), 1, 2, top + fullBodyHeight - BUTTON_HEIGHT,
              () -> act(controls.secondary(), proposal.id())).active = editable;
        }
    }

    record ProposalControls(String primary, String secondary)
    {
        static ProposalControls forStatus(final String status)
        {
            return switch (status)
            {
                case "ready" -> new ProposalControls("approve", "reject");
                case "approved" -> new ProposalControls("revoke", "reject");
                case "blocked" -> new ProposalControls(null, "reject");
                case "dismissed" -> new ProposalControls("resume", null);
                default -> new ProposalControls(null, null);
            };
        }
    }

    private void shiftProposal(final int index)
    {
        proposalId = shownProposals.get(index).id();
        rebuild();
    }

    private Marker marker()
    {
        return markerIndex < shownMarkers.size() ? shownMarkers.get(markerIndex) : null;
    }

    private void map()
    {
        final boolean compact = fullBodyHeight < 99;
        final boolean schematic = !compact && mapView == MapView.SCHEMATIC;
        rowButton("map_view", label(schematic ? "text_list" : "show_map"), 0, 5, top, () ->
          setMapView(schematic ? MapView.LIST : MapView.SCHEMATIC)).active = !compact;
        rowButton("map_help", label(mapView == MapView.COMMANDS ? "show_map" : "map_tools"), 1, 5, top, () ->
          setMapView(mapView == MapView.COMMANDS ? MapView.SCHEMATIC : MapView.COMMANDS));
        final int count = shownMarkers.size();
        rowButton("map_layer", label("layer." + layer.name().toLowerCase(Locale.ROOT)), 2, 5, top, () -> {
            layer = Layer.values()[(layer.ordinal() + 1) % Layer.values().length];
            rebuild();
        }).active = mapView != MapView.COMMANDS;
        rowButton("prev_marker", label("previous"), 3, 5, top, () -> shiftMarker(markerIndex - 1)).active = markerIndex > 0 && mapView != MapView.COMMANDS;
        rowButton("next_marker", label("next"), 4, 5, top, () -> shiftMarker(markerIndex + 1)).active = markerIndex < count - 1 && mapView != MapView.COMMANDS;

        if (mapView == MapView.COMMANDS)
        {
            final List<Component> tools = new ArrayList<>(List.of(label("map_tools.intro"),
              Component.empty(), label("map_legend").withStyle(ChatFormatting.BOLD)));
            for (final String category : List.of("building", "construction", "district", "road", "bridge", "tunnel",
              "entrance", "corridor", "road_pin", "terrain", "rejected_plot", "protected", "operating_area", "obstruction", "traffic", "threat"))
            {
                tools.add(Component.literal("■ ").withColor(markerColor(category) & 0xffffff).append(label("kind." + category)));
            }
            tools.addAll(List.of(Component.empty(), label("map_tools.area"), Component.literal("/colonyautopilot dashboard area <corner1> <corner2>"),
              Component.literal("/colonyautopilot zone wand"), Component.empty(), label("map_tools.plot"),
              Component.literal("/colonyautopilot dashboard plot set <hutRegistryId> <pos>"),
              Component.literal("/colonyautopilot dashboard plot clear <hutRegistryId>"), Component.empty(), label("map_tools.review")));
            text("map_help_text", top + 24, fullBodyHeight - 24, label("map_tools"), tools);
            return;
        }

        final Marker marker = marker();
        if (marker == null)
        {
            text("map_empty", top + 24, fullBodyHeight - 24, label("map"),
              List.of(label(search.isBlank() && layer == Layer.ALL ? "no_markers" : "no_matches")));
            return;
        }
        final int mapBodyHeight = Math.max(22, fullBodyHeight - 24);
        mapLeft = left;
        mapTop = top + 24;
        mapWidth = bodyWidth;
        mapHeight = Math.max(29, mapBodyHeight - (fullBodyHeight < 139 ? 46 : 84));
        final List<Component> inspected = markerText(marker, count);
        if (schematic)
        {
            map = DashboardMap.project(snapshot.data().origin(), shownMarkers, mapLeft, mapTop, mapWidth, mapHeight);
            text("inspect", mapTop + mapHeight + 3, Math.max(23, mapBodyHeight - mapHeight - 26), label("map_inspect"), inspected);
        }
        else
        {
            final List<Component> list = new ArrayList<>(inspected);
            list.add(Component.empty());
            list.add(label("all_markers").withStyle(ChatFormatting.AQUA));
            for (int i = 0; i < count; i++)
            {
                final Marker item = shownMarkers.get(i);
                list.add(Component.empty().append("#" + (i + 1) + " ").append(kind(item)).append(" · " + item.title() + " · " + xyz(item.position())));
            }
            text("inspect", mapTop, mapBodyHeight - 23, label("text_list"), list);
        }

        final int controlsY = top + fullBodyHeight - BUTTON_HEIGHT;
        rowButton("copy", label("copy"), 0, 4, controlsY, () -> {
            minecraft.keyboardHandler.setClipboard(xyz(marker.position()));
            feedback = label("copied", xyz(marker.position()));
        });
        if (DashboardMap.building(marker))
        {
            final String target = Long.toString(marker.position().asLong());
            final boolean protectedHut = marker.kind().equals("protected_building");
            rowButton("protect", label(protectedHut ? "unprotect" : "protect"), 1, 4, controlsY,
              () -> act(protectedHut ? "unprotect_building" : "protect_building", target)).active = canEdit();
        }
        else if (marker.kind().equals("planned") || marker.kind().equals("rejected_plot"))
        {
            final boolean rejected = marker.kind().equals("rejected_plot");
            rowButton("reject_plot", label(rejected ? "allow_plot" : "reject_plot"), 1, 4, controlsY,
              () -> act(rejected ? "allow_plot" : "reject_plot", Long.toString(marker.position().asLong()))).active = canEdit();
        }
        else if (marker.kind().equals("road_pin") || marker.kind().equals("road") && !marker.position().equals(marker.end()))
        {
            final boolean pinned = marker.kind().equals("road_pin");
            rowButton("pin_road", label(pinned ? "unpin_road" : "pin_road"), 1, 4, controlsY,
              () -> act(pinned ? "unpin_road" : "pin_road", marker.position().asLong() + "|" + marker.end().asLong())).active = canEdit();
        }
        if (areaCorner != null)
        {
            final BlockPos corner = areaCorner;
            rowButton("clear_area", label("clear_area"), 2, 4, controlsY, () -> {
                areaCorner = null;
                rebuild();
            });
            rowButton("protect_area", label("protect_area"), 3, 4, controlsY,
              () -> act("protect_area", corner.asLong() + "|" + marker.end().asLong())).active = canEdit();
        }
        else
        {
            rowButton("mark_area", label("mark_area"), 3, 4, controlsY, () -> {
                areaCorner = marker.position();
                feedback = label("marked_area", xyz(areaCorner));
                rebuild();
            }).active = canEdit();
        }
    }

    private List<Component> markerText(final Marker marker, final int count)
    {
        final String coordinates = xyz(marker.position()) + (marker.position().equals(marker.end()) ? "" : " → " + xyz(marker.end()));
        final List<Component> rows = new ArrayList<>(List.of(Component.empty().append(label("entry", markerIndex + 1, count)).append(" · ").append(kind(marker))
          .append(" · " + marker.title()).withStyle(ChatFormatting.AQUA, ChatFormatting.BOLD),
          Component.literal(coordinates).withStyle(ChatFormatting.GRAY), Component.literal(marker.detail())));
        if (areaCorner != null) { rows.add(label("marked_area", xyz(areaCorner)).withStyle(ChatFormatting.GRAY)); }
        if (observation != null)
        {
            final Source source = marker.kind().equals("threat") ? Source.DEFENSE
              : marker.kind().equals("expansion") || marker.kind().equals("district") ? Source.SITES : Source.NATIVE;
            rows.add(freshness(source).withStyle(ChatFormatting.GRAY));
        }
        return rows;
    }

    private static String xyz(final BlockPos position)
    {
        return position.getX() + " " + position.getY() + " " + position.getZ();
    }

    private static Component kind(final Marker marker)
    {
        return Component.translatableWithFallback(KEY + "kind." + marker.kind(), marker.kind());
    }

    private void setMapView(final MapView view)
    {
        mapView = view;
        rebuild();
    }

    private void shiftMarker(final int index)
    {
        markerIndex = index;
        rebuild();
    }

    private Button rowButton(final String id, final Component message, final int column, final int columns, final int y, final Runnable action)
    {
        final int space = bodyWidth - MARGIN * (columns - 1);
        final int x = left + column * MARGIN + space * column / columns;
        final int span = space * (column + 1) / columns - space * column / columns;
        final Button button = Button.builder(message, ignored -> {
            if (dispatchingClick)
            {
                // Minecraft sets mouse focus after invoking a widget. Replace the widgets only after it does so.
                queuedClick = action;
            }
            else
            {
                action.run();
            }
        }).bounds(x, y, span, BUTTON_HEIGHT).build();
        widgets.put(id, button);
        return addRenderableWidget(button);
    }

    private void text(final String id, final int y, final int height, final Component title, final List<Component> lines)
    {
        final var widget = new DashboardText(font, left, y, bodyWidth - 6, Math.max(10, height), title, lines);
        widgets.put(id, widget);
        addRenderableWidget(widget);
    }

    private static MutableComponent label(final String key, final Object... arguments)
    {
        return Component.translatable(KEY + key, arguments);
    }

    @Override
    public boolean mouseClicked(final double x, final double y, final int button)
    {
        final boolean handled;
        dispatchingClick = true;
        try
        {
            handled = super.mouseClicked(x, y, button);
        }
        finally
        {
            dispatchingClick = false;
        }
        if (queuedClick != null)
        {
            final Runnable action = queuedClick;
            queuedClick = null;
            action.run();
        }
        if (handled)
        {
            return true;
        }
        if (button == 0 && map != null && x >= mapLeft && x < mapLeft + mapWidth && y >= mapTop && y < mapTop + mapHeight)
        {
            final int index = map.hit(x, y);
            if (index >= 0)
            {
                shiftMarker(index);
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean keyPressed(final int key, final int scan, final int modifiers)
    {
        final int direction = key == GLFW.GLFW_KEY_LEFT ? -1 : key == GLFW.GLFW_KEY_RIGHT ? 1 : 0;
        if (direction != 0 && snapshot != null && snapshot.allowed() && getFocused() instanceof DashboardText)
        {
            if (tab == Tab.MAP && mapView != MapView.COMMANDS && marker() != null)
            {
                shiftMarker(Math.clamp(markerIndex + direction, 0, shownMarkers.size() - 1));
                return true;
            }
            if (tab == Tab.PROPOSALS && proposal() != null)
            {
                final int index = shownProposals.indexOf(proposal());
                shiftProposal(Math.clamp(index + direction, 0, shownProposals.size() - 1));
                return true;
            }
        }
        return super.keyPressed(key, scan, modifiers);
    }

    @Override
    public void render(final GuiGraphics graphics, final int mouseX, final int mouseY, final float partialTick)
    {
        super.render(graphics, mouseX, mouseY, partialTick);
        graphics.drawCenteredString(font, font.substrByWidth(label("title_colony", colonyName), bodyWidth).getString(), width / 2, 12, 0xfff2f4f8);
        final Component footerText = revision >= 0 && snapshot != null && snapshot.allowed() && feedback.getString().isEmpty()
          ? observation == null ? label("observation_age", Math.max(0, ticks - observedTick) / 20)
            : label("observed." + observation.state().name().toLowerCase(Locale.ROOT)).append(" · ").append(freshness(Source.NATIVE))
          : feedback;
        graphics.drawString(font, font.substrByWidth(footerText, bodyWidth).getString(), left, footer - 13, 0xffe2dbbb);
        if (map != null)
        {
            drawMap(graphics);
        }
    }

    private MutableComponent freshness(final Source source)
    {
        final int age = observation.age(source);
        final var name = label("source." + source.name().toLowerCase(Locale.ROOT));
        if (age < 0) { return label("source_unknown", name); }
        final int elapsed = observation.state() == LedgerFreshness.State.LIVE ? Math.max(0, ticks - revisionReceivedTick) : 0;
        return label("source_age", name, ((long) age + elapsed) / 20);
    }

    private void drawMap(final GuiGraphics g)
    {
        g.fill(mapLeft, mapTop, mapLeft + mapWidth, mapTop + mapHeight, 0xff16252d);
        g.renderOutline(mapLeft, mapTop, mapWidth, mapHeight, 0xff84949d);
        g.enableScissor(mapLeft + 1, mapTop + 1, mapLeft + mapWidth - 1, mapTop + mapHeight - 1);
        for (final DashboardMap.Geometry geometry : DashboardMap.Geometry.values())
        {
            for (final DashboardMap.Feature feature : map.features())
            {
                if (feature.geometry() == geometry)
                {
                    drawFeature(g, feature, markerColor(feature.marker().kind()));
                }
            }
        }
        final DashboardMap.Point center = map.origin();
        g.fill(center.x() - 4, center.y(), center.x() + 5, center.y() + 1, 0xffe4e8ef);
        g.fill(center.x(), center.y() - 4, center.x() + 1, center.y() + 5, 0xffe4e8ef);
        drawFeature(g, map.features().get(markerIndex), 0xffffffff);
        g.disableScissor();
        g.drawString(font, label("map_north"), mapLeft + 4, mapTop + 4, 0xffffffff);
    }

    private static void drawFeature(final GuiGraphics g, final DashboardMap.Feature feature, final int color)
    {
        final DashboardMap.Point a = feature.start();
        final DashboardMap.Point b = feature.end();
        switch (feature.geometry())
        {
            case AREA -> g.renderOutline(Math.min(a.x(), b.x()), Math.min(a.y(), b.y()), 1 + Math.abs(a.x() - b.x()), 1 + Math.abs(a.y() - b.y()), color);
            case LINE -> line(g, a, b, color);
            case POINT -> g.fill(a.x() - 2, a.y() - 2, a.x() + 3, a.y() + 3, color);
        }
    }

    private static void line(final GuiGraphics g, final DashboardMap.Point a, final DashboardMap.Point b, final int color)
    {
        final double dx = b.x() - a.x(), dy = b.y() - a.y();
        final int steps = (int) Math.max(Math.abs(dx), Math.abs(dy));
        if (steps == 0)
        {
            g.fill(a.x(), a.y(), a.x() + 2, a.y() + 2, color);
            return;
        }
        final var pose = g.pose();
        pose.pushPose();
        pose.translate(a.x(), a.y(), 0);
        pose.mulPose(com.mojang.math.Axis.ZP.rotation((float) Math.atan2(dy, dx)));
        g.fill(0, -1, (int) Math.ceil(Math.hypot(dx, dy)), 1, color);
        pose.popPose();
    }

    private static int markerColor(final String kind)
    {
        return switch (kind)
        {
            case "building" -> 0xff87d9ff;
            case "planned", "planned_building" -> 0xffffd382;
            case "construction" -> 0xffff9f68;
            case "district" -> 0xffa9b3e4;
            case "road" -> 0xff8ea5a8;
            case "bridge" -> 0xffd4bd95;
            case "tunnel" -> 0xffb79ad4;
            case "corridor", "entrance", "road_pin" -> 0xff5dcdcc;
            case "wall_preview" -> 0xffe9b96b;
            case "protected", "protected_building", "operating_area" -> 0xff56d2a2;
            case "threat", "obstruction", "traffic", "rejected_plot" -> 0xffff827e;
            case "expansion", "terrain" -> 0xffe0ca85;
            default -> 0xffd5dbe0;
        };
    }
}
