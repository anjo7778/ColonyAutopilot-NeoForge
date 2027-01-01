// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot.client;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractScrollWidget;
import net.minecraft.client.gui.narration.NarratedElementType;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;

/** Read-only, keyboard-scrollable view for the text shown next to planning controls. */
final class DashboardText extends AbstractScrollWidget
{
    private static final int PADDING = 6;
    private final Font font;
    private final Component narrative;
    private final List<FormattedCharSequence> lines = new ArrayList<>();

    DashboardText(final Font font, final int x, final int y, final int width, final int height, final Component label,
      final List<Component> text)
    {
        super(x, y, width, height, label);
        this.font = font;
        narrative = Component.empty().append(label).append(". ").append(String.join(". ", text.stream().map(Component::getString).toList()));
        for (final Component line : text)
        {
            if (line.getString().isEmpty())
            {
                lines.add(FormattedCharSequence.EMPTY);
            }
            else
            {
                lines.addAll(font.split(line, Math.max(1, width - 2 * PADDING)));
            }
        }
    }

    @Override
    protected int getInnerHeight()
    {
        return lines.size() * (font.lineHeight + 2) + PADDING * 2;
    }

    @Override
    protected double scrollRate()
    {
        return (font.lineHeight + 2) * 2;
    }

    double scrollPosition() { return scrollAmount(); }

    void restoreScroll(final double position) { setScrollAmount(position); }

    @Override
    protected void renderContents(final GuiGraphics graphics, final int mouseX, final int mouseY, final float partialTick)
    {
        final int step = font.lineHeight + 2;
        final int first = Math.max(0, ((int) scrollAmount() - PADDING) / step);
        final int end = Math.min(lines.size(), first + getHeight() / step + 2);
        for (int i = first; i < end; i++)
        {
            graphics.drawString(font, lines.get(i), getX() + PADDING, getY() + PADDING + i * step, 0xffeceff2);
        }
    }

    @Override
    public boolean keyPressed(final int key, final int scan, final int modifiers)
    {
        final double delta = switch (key)
        {
            case GLFW.GLFW_KEY_UP -> -scrollRate();
            case GLFW.GLFW_KEY_DOWN -> scrollRate();
            case GLFW.GLFW_KEY_PAGE_UP -> -getHeight();
            case GLFW.GLFW_KEY_PAGE_DOWN -> getHeight();
            case GLFW.GLFW_KEY_HOME -> -getMaxScrollAmount();
            case GLFW.GLFW_KEY_END -> getMaxScrollAmount();
            default -> 0;
        };
        if (delta == 0)
        {
            return super.keyPressed(key, scan, modifiers);
        }
        setScrollAmount(scrollAmount() + delta);
        return true;
    }

    @Override
    protected void updateWidgetNarration(final NarrationElementOutput output)
    {
        output.add(NarratedElementType.TITLE, narrative);
        if (getMaxScrollAmount() > 0)
        {
            output.add(NarratedElementType.USAGE, Component.translatable("colonyautopilot.dashboard.narration.scroll"));
        }
    }
}
