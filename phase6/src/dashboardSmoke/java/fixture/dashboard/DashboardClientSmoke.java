// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package fixture.dashboard;

import com.backwards.colonyautopilot.ColonyDashboard;
import com.backwards.colonyautopilot.ModItems;
import com.backwards.colonyautopilot.api.LedgerIntegration;
import com.ldtteam.structurize.storage.StructurePacks;
import com.minecolonies.api.blocks.ModBlocks;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.tileentities.AbstractTileEntityColonyBuilding;
import com.backwards.colonyautopilot.client.AutopilotWindow;
import com.backwards.colonyautopilot.client.ClientSettingsCache;
import com.backwards.colonyautopilot.net.DashboardPayloads;
import com.backwards.colonyautopilot.net.LiveDashboardPayloads;
import com.ldtteam.blockui.BOScreen;
import com.mojang.blaze3d.platform.InputConstants;
import com.minecolonies.api.colony.IColonyView;
import com.minecolonies.api.items.component.ColonyId;
import net.minecraft.client.Minecraft;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.gui.components.AbstractScrollWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.Difficulty;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.client.settings.KeyModifier;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import org.lwjgl.glfw.GLFW;

import java.io.IOException;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.UUID;

/** Tests the existing UI and the Ledger against a real colony in an isolated integrated server. */
@Mod(value = DashboardClientSmoke.MOD_ID, dist = Dist.CLIENT)
@EventBusSubscriber(modid = DashboardClientSmoke.MOD_ID, value = Dist.CLIENT)
public final class DashboardClientSmoke
{
    public static final String MOD_ID = "colonyautopilot_dashboard_smoke";
    private static final ColonyId COLONY = new ColonyId(1, Level.OVERWORLD);
    private static final BlockPos CENTER = new BlockPos(104, 70, 104);
    private static final BlockPos BUILDING = CENTER.east(24);
    private static Screen dashboard;
    private static int step;
    private static long worldStarted;
    private static long requestSent;
    private static long ledgerOpenedTick;
    private static volatile ColonyId portableColony;
    private static volatile BlockPos portableHall;
    private static volatile BlockPos liveBuilder;
    private static volatile int liveChangeTick;
    private static volatile Throwable portableFailure;
    private static volatile boolean serverSawUse;
    private static InputConstants.Key remappedLedgerKey;
    private static boolean remapRetry;
    private static int liveLatency;

    public DashboardClientSmoke()
    {
        NeoForge.EVENT_BUS.addListener((PlayerInteractEvent.RightClickItem event) -> {
            if (!event.getLevel().isClientSide() && event.getItemStack().is(ModItems.MANAGEMENT_LEDGER.get()))
            {
                serverSawUse = true;
            }
        });
    }

    @SubscribeEvent
    public static void frame(final RenderFrameEvent.Post event)
    {
        final Minecraft game = Minecraft.getInstance();
        if (step < 0 || game.getOverlay() != null || step == 0 && game.screen == null)
        {
            return;
        }
        try
        {
            if (step == 1 && (game.player == null || game.level == null || game.screen != null))
            {
                final long worldEntryLimit = Long.getLong("colonyautopilot.dashboardWorldEntryTimeoutSeconds", 60L);
                require(System.nanoTime() - worldStarted < Duration.ofSeconds(worldEntryLimit).toNanos(),
                  "The isolated integrated world did not reach a playable state");
                return;
            }
            if (step == 3 && ClientSettingsCache.latestDashboard(COLONY) == null)
            {
                require(System.nanoTime() - requestSent < Duration.ofSeconds(8).toNanos(),
                  "The integrated server did not reply to the Dashboard button's request");
                return;
            }
            if (step >= 10 && portableFailure != null)
            {
                throw new IllegalStateException("Could not prepare the native portable Ledger fixture", portableFailure);
            }
            if (step == 10 && (portableColony == null || !game.player.getMainHandItem().is(ModItems.MANAGEMENT_LEDGER.get())
                || game.player.blockPosition().distSqr(portableHall) < 120 * 120))
            {
                require(System.nanoTime() - requestSent < Duration.ofSeconds(60).toNanos(),
                  "The portable Ledger fixture player did not reach the remote site with the item");
                return;
            }
            if (step == 14 && !remapRetry && game.screen instanceof ChatScreen)
            {
                // An unexpected chat can intercept the disposable client's initial in-game key press.
                remapRetry = true;
                game.setScreen(null);
                KeyMapping.click(remappedLedgerKey);
                requestSent = System.nanoTime();
                return;
            }
            if ((step == 11 || step == 14) && (game.screen == null || !game.screen.getClass().getSimpleName().equals("DashboardScreen")
                || ClientSettingsCache.latestDashboard(portableColony) == null || !ClientSettingsCache.latestDashboard(portableColony).allowed()))
            {
                final var response = ClientSettingsCache.latestDashboard(portableColony);
                require(System.nanoTime() - requestSent < Duration.ofSeconds(12).toNanos(),
                  "The portable Ledger did not open an authorized native dashboard from outside the colony (server interaction=" + serverSawUse
                    + ", screen=" + (game.screen == null ? "none" : game.screen.getClass().getSimpleName())
                    + ", response=" + (response == null ? "none" : response.feedback()) + ")");
                return;
            }
            if (step == 13 && game.level.getGameTime() - ledgerOpenedTick < 25)
            {
                require(System.nanoTime() - requestSent < Duration.ofSeconds(12).toNanos(), "The test world stopped advancing after closing settings");
                return;
            }
            if (step == 14 && game.screen != null && liveRevision(game.screen) < 0)
            {
                require(System.nanoTime() - requestSent < Duration.ofSeconds(12).toNanos(), "The authorized Ledger did not start its live subscription");
                return;
            }
            if (step == 15 && !hasLiveBuilding())
            {
                require(System.nanoTime() - requestSent < Duration.ofSeconds(12).toNanos(), "An open Ledger did not receive the native building change");
                return;
            }
            if (step == 18 && (game.screen == null || !game.screen.getClass().getSimpleName().equals("DashboardScreen")
                  || ClientSettingsCache.latestDashboard(portableColony) == null || !ClientSettingsCache.latestDashboard(portableColony).allowed()))
            {
                require(System.nanoTime() - requestSent < Duration.ofSeconds(12).toNanos(), "The addon link did not return to an authorized Ledger");
                return;
            }
            switch (step++)
            {
                case 0 -> {
                    require(LedgerIntegration.register(ResourceLocation.fromNamespaceAndPath(MOD_ID, "ledger"), Component.literal("Fixture service"),
                      FixtureLink::new), "The independent development client's Ledger link was rejected");
                    game.options.guiScale().set(2);
                    game.resizeDisplay();
                    worldStarted = System.nanoTime();
                    game.createWorldOpenFlows().createFreshLevel("dashboard-smoke-" + UUID.randomUUID(),
                      new LevelSettings("Disposable dashboard", GameType.CREATIVE, false, Difficulty.PEACEFUL, true,
                        new GameRules(), WorldDataConfiguration.DEFAULT), new WorldOptions(9177L, false, false),
                      registries -> registries.registryOrThrow(Registries.WORLD_PRESET).getHolderOrThrow(WorldPresets.FLAT).value().createWorldDimensions(),
                      game.screen);
                }
                case 1 -> {
                    final var colony = (IColonyView) Proxy.newProxyInstance(IColonyView.class.getClassLoader(), new Class<?>[]{IColonyView.class},
                      (view, method, args) -> switch (method.getName())
                      {
                          case "getID" -> COLONY.id();
                          case "getDimension" -> COLONY.dimension();
                          case "getName" -> "Disposable dashboard";
                          default -> throw new UnsupportedOperationException(method.toString());
                      });
                    final var window = new AutopilotWindow(colony, null);
                    require(window.findPaneByID("dashboard") != null && window.findPaneByID("sections") != null
                      && window.findPaneByID("keys") != null, "Original settings layout did not load with the Dashboard button");
                    window.open();
                }
                case 2 -> {
                    require(game.screen instanceof BOScreen, "Autopilot settings did not open its native BlockUI window");
                    final var button = ((BOScreen) game.screen).getWindow().findPaneByID("dashboard");
                    require(button.isEnabled() && button.handleClick(1, 1), "Original settings Dashboard button did not invoke its action");
                    requestSent = System.nanoTime();
                    dashboard = game.screen;
                    require(dashboard.getClass().getSimpleName().equals("DashboardScreen"), "Original settings did not open the dashboard");
                }
                case 3 -> {
                    require(!ClientSettingsCache.latestDashboard(COLONY).allowed(), "A missing server colony exposed dashboard data");
                    ClientSettingsCache.onDashboardSnapshot(snapshot(true, true));
                }
                case 4 -> {
                    require(game.screen == dashboard && dashboard.children().stream().anyMatch(AbstractScrollWidget.class::isInstance),
                      "Overview did not render its scrollable facts");
                    press(dashboard, "Map");
                }
                case 5 -> {
                    final var inspect = dashboard.children().stream().filter(AbstractScrollWidget.class::isInstance).map(AbstractScrollWidget.class::cast)
                      .findFirst().orElseThrow();
                    require(inspect.getMessage().getString().equals("Selected map feature"), "Schematic did not expose marker inspection");
                    final int top = button(dashboard, "Next").getY() + 24;
                    final int width = inspect.getWidth() + 6;
                    final int height = inspect.getY() - top - 3;
                    final double scale = Math.min((width - 24) / 32.0, (height - 24) / 24.0);
                    // Move to the road first so a misdirected or empty-map click cannot pass by leaving the initial selection alone.
                    press(dashboard, "Next");
                    require(dashboard.mouseClicked(inspect.getX() + width / 2.0 + 16 * scale, top + height / 2.0, 0),
                      "Could not select a real projected building marker");
                    require(button(dashboard, "Block new Autopilot orders").active, "Editable building protection control is missing");
                    press(dashboard, "Text list");
                }
                case 6 -> {
                    final var list = dashboard.children().stream().filter(AbstractScrollWidget.class::isInstance).map(AbstractScrollWidget.class::cast)
                      .findFirst().orElseThrow();
                    require(list.getMessage().getString().equals("Text list"), "Accessible text map did not render");
                    dashboard.setFocused(list);
                    require(dashboard.keyPressed(GLFW.GLFW_KEY_RIGHT, 0, 0), "Could not inspect the next marker by keyboard");
                    press(dashboard, "Proposals");
                }
                case 7 -> {
                    require(button(dashboard, "Approve project").active && button(dashboard, "Reject project").active, "Ready proposal controls are missing");
                    ClientSettingsCache.onDashboardSnapshot(snapshot(true, false));
                    require(!button(dashboard, "Approve project").active && !button(dashboard, "Reject project").active, "Read-only snapshot exposed an edit control");
                    press(dashboard, "History");
                }
                case 8 -> {
                    require(dashboard.children().stream().anyMatch(AbstractScrollWidget.class::isInstance), "Decision history did not render");
                    ClientSettingsCache.onDashboardSnapshot(snapshot(false, false));
                }
                case 9 -> {
                    require(dashboard.children().stream().filter(AbstractScrollWidget.class::isInstance).count() == 1,
                      "Denied dashboard should show only the status panel");
                    game.setScreen(null);
                    requestSent = System.nanoTime();
                    preparePortableColony(game);
                }
                case 10 -> {
                    require(game.options.keyMappings != null && java.util.Arrays.stream(game.options.keyMappings)
                      .anyMatch(key -> key.getName().equals("key.colonyautopilot.ledger")), "The configurable Ledger key was not registered");
                    require(game.gameMode.useItem(game.player, InteractionHand.MAIN_HAND).consumesAction(),
                      "Using the real Ledger item did not start the normal interaction");
                    requestSent = System.nanoTime();
                }
                case 11 -> {
                    require(serverSawUse, "The client did not use the Ledger via vanilla item interaction");
                    final var actual = ClientSettingsCache.latestDashboard(portableColony);
                    require(actual.data().origin().equals(portableHall), "The Ledger opened a different colony");
                    ledgerOpenedTick = game.level.getGameTime();
                    press(game.screen, "Settings");
                }
                case 12 -> {
                    require(game.screen instanceof BOScreen && ((BOScreen) game.screen).getWindow().findPaneByID("sections") != null,
                      "The remote Ledger did not expose the original settings screen");
                    game.setScreen(null);
                    requestSent = System.nanoTime();
                }
                case 13 -> {
                    final var binding = java.util.Arrays.stream(game.options.keyMappings)
                      .filter(key -> key.getName().equals("key.colonyautopilot.ledger")).findFirst().orElseThrow();
                    require(binding.getDefaultKeyModifier() == KeyModifier.ALT && binding.getDefaultKey().getValue() == GLFW.GLFW_KEY_L,
                      "The displayed Ledger shortcut does not match its default binding");
                    remappedLedgerKey = InputConstants.Type.KEYSYM.getOrCreate(GLFW.GLFW_KEY_F13);
                    binding.setKeyModifierAndCode(KeyModifier.NONE, remappedLedgerKey);
                    KeyMapping.resetMapping();
                    KeyMapping.click(remappedLedgerKey);
                    requestSent = System.nanoTime();
                }
                case 14 -> {
                    require(ClientSettingsCache.latestDashboard(portableColony).data().origin().equals(portableHall),
                      "The remapped Ledger shortcut opened a different colony");
                    requestSent = System.nanoTime();
                    stageLiveBuilding(game);
                }
                case 15 -> {
                    final int latency = game.getSingleplayerServer().getTickCount() - liveChangeTick;
                    require(latency >= 0 && latency < 50, "The live building update took " + latency + " ticks and missed the dirty refresh");
                    final long applied = liveRevision(game.screen);
                    final int watch = (int) field(game.screen, "watchNonce");
                    final var stale = new DashboardPayloads.DashboardSnapshot(portableColony, false, false,
                      new ColonyDashboard.Snapshot(BlockPos.ZERO, List.of(), List.of()), List.of(), List.of(), "stale fixture");
                    ClientSettingsCache.onDashboardRevision(new LiveDashboardPayloads.Revision(watch, applied - 1, 0, stale));
                    require(hasLiveBuilding() && liveRevision(game.screen) == applied, "The Ledger accepted an out-of-order observation");
                    require(field(game.screen, "observation") != null, "The live client did not consume the modern freshness channel");
                    liveLatency = latency;
                    press(game.screen, "Map");
                    press(game.screen, "All layers");
                    search(game.screen, "this-test-resource-does-not-exist");
                    require(((List<?>) field(game.screen, "shownMarkers")).isEmpty(), "Search did not remove unrelated map records");
                    search(game.screen, "builder");
                    require(((List<?>) field(game.screen, "shownMarkers")).stream().map(ColonyDashboard.Marker.class::cast)
                      .anyMatch(marker -> marker.position().equals(liveBuilder)), "Layer and search did not preserve the live Builder marker");
                    search(game.screen, "");
                    press(game.screen, "Workers & Homes");
                }
                case 16 -> {
                    require(game.screen.children().stream().filter(AbstractScrollWidget.class::isInstance).map(AbstractScrollWidget.class::cast)
                      .anyMatch(panel -> panel.getMessage().getString().equals("Workers & Homes")), "The workers page did not render");
                    press(game.screen, "Addons");
                    press(game.screen, "Fixture service");
                }
                case 17 -> {
                    require(game.screen instanceof FixtureLink link && link.context.colony().equals(portableColony) && link.context.canManage(),
                      "The linked addon screen did not receive the authorized native colony context");
                    requestSent = System.nanoTime();
                    game.screen.onClose();
                }
                case 18 -> {
                    done(game, "PASS: legacy Dashboard, portable Ledger, remapped shortcut, native settings, searchable map layers, workers page, "
                      + "authorized addon link and return; live native building revision in " + liveLatency
                      + " server ticks; modern freshness received and stale revision rejected"
                      + (remapRetry ? "; remapped shortcut repeated once after a chat interruption" : ""), null);
                }
                default -> throw new IllegalStateException("Unexpected dashboard smoke stage");
            }
        }
        catch (final RuntimeException | AssertionError failure)
        {
            done(game, "FAIL at stage " + step + ": " + failure, failure);
        }
    }

    private static void search(final Screen screen, final String query)
    {
        final var field = screen.children().stream().filter(EditBox.class::isInstance).map(EditBox.class::cast).findFirst().orElseThrow();
        field.setValue(query);
        screen.tick();
    }

    private static final class FixtureLink extends Screen
    {
        final LedgerIntegration.Context context;

        private FixtureLink(final LedgerIntegration.Context context)
        {
            super(Component.literal("Fixture service details"));
            this.context = context;
        }

        @Override
        public void onClose() { context.returnToLedger().run(); }
    }

    private static boolean hasLiveBuilding()
    {
        final var view = ClientSettingsCache.latestDashboard(portableColony);
        return liveBuilder != null && liveChangeTick > 0 && view != null && view.allowed()
          && view.data().markers().stream().anyMatch(marker -> marker.kind().equals("planned_building") && marker.position().equals(liveBuilder));
    }

    private static long liveRevision(final Screen screen) { return (long) field(screen, "revision"); }

    private static Object field(final Screen screen, final String name)
    {
        try
        {
            final var field = screen.getClass().getDeclaredField(name);
            field.setAccessible(true);
            return field.get(screen);
        }
        catch (final ReflectiveOperationException failure) { throw new IllegalStateException("Could not inspect the open Ledger", failure); }
    }

    private static void stageLiveBuilding(final Minecraft game)
    {
        final var server = game.getSingleplayerServer();
        server.execute(() -> {
            try
            {
                final var level = server.overworld();
                final var colony = IColonyManager.getInstance().getColonyByWorld(portableColony.id(), level);
                final BlockPos at = portableHall.south(4);
                liveBuilder = at;
                liveChangeTick = server.getTickCount();
                level.setBlockAndUpdate(at, ModBlocks.blockHutBuilder.defaultBlockState());
                final var hut = (AbstractTileEntityColonyBuilding) level.getBlockEntity(at);
                hut.setStructurePack(StructurePacks.getStructurePack("Caledonia"));
                hut.setBlueprintPath("fundamentals/builder1.blueprint");
                hut.setSchematicCorners(at.offset(-1, -1, -1), at.offset(1, 2, 1));
                require(colony.getServerBuildingManager().addNewBuilding(hut, level) != null, "Could not register a real Builder's Hut on the integrated server");
            }
            catch (final RuntimeException | AssertionError failure) { portableFailure = failure; }
        });
    }

    private static void preparePortableColony(final Minecraft game)
    {
        final var server = game.getSingleplayerServer();
        server.execute(() -> {
            try
            {
                final var owner = server.getPlayerList().getPlayers().getFirst();
                final var level = owner.serverLevel();
                final var center = owner.blockPosition();
                final var manager = IColonyManager.getInstance();
                final var pack = StructurePacks.getStructurePack("Caledonia");
                require(pack != null, "The installed Caledonia pack is unavailable");
                final var colony = manager.createColony(level, center, owner, "Portable Ledger Colony", pack.getName());
                require(colony != null, "The native colony could not be created");
                level.setBlockAndUpdate(center, ModBlocks.blockHutTownHall.defaultBlockState());
                require(level.getBlockEntity(center) instanceof AbstractTileEntityColonyBuilding, "The native Town Hall anchor is missing");
                final var hall = (AbstractTileEntityColonyBuilding) level.getBlockEntity(center);
                hall.setStructurePack(pack);
                hall.setBlueprintPath("fundamentals/townhall1.blueprint");
                require(colony.getServerBuildingManager().addNewBuilding(hall, level) != null, "Could not register the native Town Hall");
                require(server.getRecipeManager().byKey(net.minecraft.resources.ResourceLocation.parse("colonyautopilot:management_ledger")).isPresent(),
                  "The Ledger recipe is unavailable");
                owner.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(ModItems.MANAGEMENT_LEDGER.get()));
                owner.teleportTo(level, center.getX() + 192.5, center.getY() + 2.0, center.getZ() + 0.5, 0, 0);
                portableHall = center;
                portableColony = new ColonyId(colony.getID(), colony.getDimension());
            }
            catch (final RuntimeException | AssertionError failure) { portableFailure = failure; }
        });
    }

    private static DashboardPayloads.DashboardSnapshot snapshot(final boolean allowed, final boolean edit)
    {
        return new DashboardPayloads.DashboardSnapshot(COLONY, allowed, edit,
          new ColonyDashboard.Snapshot(CENTER, List.of(new ColonyDashboard.Section("Population", List.of("25 citizens · 12 open beds"))),
            List.of(new ColonyDashboard.Marker("building", BUILDING, BUILDING, "University", "Level 1 · required for Woodwork"),
              new ColonyDashboard.Marker("road", CENTER.north(12), CENTER.south(12), "Road", "Maintained route"))),
          List.of(new DashboardPayloads.Proposal("study:woodwork", "Woodwork", "64 oak planks are available", "ready")),
          List.of("Staffed the University to start research."), "");
    }

    private static Button button(final Screen screen, final String name)
    {
        return screen.children().stream().filter(Button.class::isInstance).map(Button.class::cast)
          .filter(button -> name.equals(button.getMessage().getString())).findFirst().orElseThrow(() -> new AssertionError("Missing button " + name));
    }

    private static void press(final Screen screen, final String name)
    {
        final Button button = button(screen, name);
        require(screen.mouseClicked(button.getX() + button.getWidth() / 2, button.getY() + 10, 0), "Could not press " + name);
        screen.mouseReleased(button.getX() + button.getWidth() / 2, button.getY() + 10, 0);
    }

    private static void require(final boolean condition, final String message)
    {
        if (!condition)
        {
            throw new AssertionError(message);
        }
    }

    private static void done(final Minecraft game, final String result, final Throwable failure)
    {
        step = -1;
        try
        {
            final var report = Path.of(System.getProperty("colonyautopilot.dashboardSmokeReport"));
            Files.createDirectories(report.getParent());
            Files.writeString(report, result + System.lineSeparator());
        }
        catch (final IOException error)
        {
            throw new IllegalStateException("Could not write the graphical smoke report", error);
        }
        finally
        {
            game.stop();
        }
        if (failure != null)
        {
            failure.printStackTrace();
        }
    }
}
