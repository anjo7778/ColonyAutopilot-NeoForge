// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot.api;

import com.minecolonies.api.items.component.ColonyId;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;

import java.util.List;
import java.util.Objects;
import java.util.TreeMap;
import java.util.function.Function;

/** Client-only links from the authorized Ledger to screens supplied by another installed mod. */
@OnlyIn(Dist.CLIENT)
public final class LedgerIntegration
{
    private static final int MAX_LINKS = 12;
    private static final TreeMap<ResourceLocation, Link> LINKS = new TreeMap<>();

    /** The edit bit reflects the last Ledger reply. Addons must validate their own server actions. */
    public record Context(ColonyId colony, boolean canManage, Runnable returnToLedger) {}

    public record Link(ResourceLocation id, Component title, Function<Context, Screen> create) {}

    private LedgerIntegration() {}

    /** Call from client setup using an ID in the calling mod's namespace. */
    public static synchronized boolean register(final ResourceLocation id, final Component title, final Function<Context, Screen> create)
    {
        Objects.requireNonNull(id);
        Objects.requireNonNull(title);
        Objects.requireNonNull(create);
        if (LINKS.size() >= MAX_LINKS || LINKS.containsKey(id) || title.getString().isBlank()) { return false; }
        LINKS.put(id, new Link(id, title.copy(), create));
        return true;
    }

    public static synchronized List<Link> links() { return List.copyOf(LINKS.values()); }
}
