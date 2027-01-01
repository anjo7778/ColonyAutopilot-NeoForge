// Colony Autopilot - created by Backwards - https://www.curseforge.com/members/backwards/projects - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot.client;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.commands.CommandSourceStack;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;

class AutopilotMenuTest
{
    @Test
    void theOriginalClientMenuCommandDispatchesItsOpenHandler() throws CommandSyntaxException
    {
        final CommandDispatcher<CommandSourceStack> dispatcher = new CommandDispatcher<>();
        final AtomicBoolean opened = new AtomicBoolean();
        AutopilotMenu.register(dispatcher, context -> {
            opened.set(true);
            return 1;
        });

        assertEquals(1, dispatcher.execute("colonyautopilot menu", null));
        assertTrue(opened.get());
    }
}
