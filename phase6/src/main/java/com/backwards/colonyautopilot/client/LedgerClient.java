// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot.client;

import com.backwards.colonyautopilot.AutopilotConfig;
import com.backwards.colonyautopilot.ColonyAutopilot;
import com.backwards.colonyautopilot.LedgerFreshness;
import com.backwards.colonyautopilot.net.LedgerPayloads.Choices;
import com.backwards.colonyautopilot.net.LedgerPayloads.Entry;
import com.backwards.colonyautopilot.net.LedgerPayloads.OpenLedger;
import com.mojang.blaze3d.platform.InputConstants;
import java.util.List;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.client.settings.KeyConflictContext;
import net.neoforged.neoforge.client.settings.KeyModifier;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

@EventBusSubscriber(modid = ColonyAutopilot.MOD_ID, value = Dist.CLIENT)
public final class LedgerClient
{
    private static final KeyMapping OPEN = new KeyMapping("key.colonyautopilot.ledger", KeyConflictContext.IN_GAME, KeyModifier.ALT,
      InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_L, "key.categories.colonyautopilot");
    private static final KeyMapping INDICATOR = new KeyMapping("key.colonyautopilot.ledgerIndicator", KeyConflictContext.IN_GAME,
      KeyModifier.NONE, InputConstants.Type.KEYSYM, InputConstants.UNKNOWN.getValue(), "key.categories.colonyautopilot");
    private static final int INDICATOR_TICKS = 200;
    private static Indicator last;

    private record Indicator(ResourceKey<Level> dimension, long at, LedgerFreshness.State state) {}

    private LedgerClient() {}

    @EventBusSubscriber(modid = ColonyAutopilot.MOD_ID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
    public static final class Bindings
    {
        @SubscribeEvent
        static void register(final RegisterKeyMappingsEvent event)
        {
            event.register(OPEN);
            event.register(INDICATOR);
        }
    }

    @SubscribeEvent
    static void tick(final ClientTickEvent.Post event)
    {
        final var game = Minecraft.getInstance();
        while (INDICATOR.consumeClick())
        {
            if (!AutopilotConfig.CLIENT_SPEC.isLoaded()) { continue; }
            final boolean enabled = !AutopilotConfig.LEDGER_INDICATOR.get();
            AutopilotConfig.LEDGER_INDICATOR.set(enabled);
            AutopilotConfig.LEDGER_INDICATOR.save();
            if (game.player != null) { game.player.displayClientMessage(text(enabled ? "indicator_enabled" : "indicator_disabled"), true); }
        }
        boolean pressed = false;
        while (OPEN.consumeClick()) { pressed = true; }
        if (!pressed || game.player == null || game.screen != null) { return; }
        final var network = game.getConnection();
        if (network != null && network.hasChannel(OpenLedger.TYPE))
        {
            PacketDistributor.sendToServer(new OpenLedger());
        }
        else { game.player.sendSystemMessage(text("unsupported")); }
    }

    static void observed(final LedgerFreshness reading)
    {
        final var world = Minecraft.getInstance().level;
        last = reading == null || world == null ? null : new Indicator(world.dimension(), world.getGameTime(), reading.state());
    }

    @SubscribeEvent
    static void logout(final ClientPlayerNetworkEvent.LoggingOut ignored) { last = null; }

    @SubscribeEvent
    static void showIndicator(final RenderGuiEvent.Post event)
    {
        final var game = Minecraft.getInstance();
        final var sample = last;
        if (sample == null || game.level == null || !game.level.dimension().equals(sample.dimension()) || game.screen != null || game.options.hideGui
              || !AutopilotConfig.CLIENT_SPEC.isLoaded() || !AutopilotConfig.LEDGER_INDICATOR.get()) { return; }
        final long age = game.level.getGameTime() - sample.at();
        if (age < 0 || age >= INDICATOR_TICKS) { return; }
        final var state = Component.translatable("colonyautopilot.dashboard.observed." + sample.state().name().toLowerCase(java.util.Locale.ROOT));
        event.getGuiGraphics().drawString(game.font, Component.translatable("colonyautopilot.ledger.last_status", state), 7, 7, 0xffdee4eb);
    }

    public static void show(final Choices choices)
    {
        final var game = Minecraft.getInstance();
        if (game.player == null) { return; }
        if (choices.colonies().isEmpty())
        {
            game.player.sendSystemMessage(text("empty"));
            return;
        }
        if (choices.colonies().size() == 1) { open(choices.colonies().getFirst()); }
        else { game.setScreen(new Selection(choices.colonies())); }
    }

    private static void open(final Entry selected)
    {
        Minecraft.getInstance().setScreen(new DashboardScreen(selected.colony(), selected.name(), section ->
          new AutopilotWindow(selected.colony(), selected.name(), null, section).open(), true));
    }

    private static Component text(final String key) { return Component.translatable("colonyautopilot.ledger." + key); }

    private static final class Selection extends Screen
    {
        private final List<Entry> colonies;
        private int page;

        private Selection(final List<Entry> colonies)
        {
            super(text("title"));
            this.colonies = colonies;
        }

        @Override
        protected void init()
        {
            final int pageSize = Math.max(1, (height - 64) / 24);
            final int last = (colonies.size() - 1) / pageSize;
            page = Math.min(page, last);
            final int buttonWidth = Math.min(360, width - 20);
            for (int i = page * pageSize; i < Math.min(colonies.size(), (page + 1) * pageSize); i++)
            {
                final Entry entry = colonies.get(i);
                final Component label = Component.translatable("colonyautopilot.ledger." + (entry.loaded() ? "colony" : "unloaded"),
                  entry.name(), entry.colony().dimension().location().toString(), entry.colony().id());
                addRenderableWidget(Button.builder(label, button -> open(entry))
                  .bounds((width - buttonWidth) / 2, 26 + (i % pageSize) * 24, buttonWidth, 20).build());
            }
            if (last > 0)
            {
                addRenderableWidget(Button.builder(text("previous"), button -> changePage(-1))
                  .bounds(width / 2 - 104, height - 28, 100, 20).build()).active = page > 0;
                addRenderableWidget(Button.builder(text("next"), button -> changePage(1))
                  .bounds(width / 2 + 4, height - 28, 100, 20).build()).active = page < last;
            }
        }

        private void changePage(final int offset)
        {
            page += offset;
            rebuildWidgets();
        }

        @Override
        public void render(final GuiGraphics graphics, final int mouseX, final int mouseY, final float partialTick)
        {
            super.render(graphics, mouseX, mouseY, partialTick);
            graphics.drawCenteredString(font, title, width / 2, 11, 0xFFFFFF);
        }

        @Override public boolean isPauseScreen() { return false; }
    }
}
