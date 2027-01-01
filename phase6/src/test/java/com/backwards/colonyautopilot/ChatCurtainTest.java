// Colony Autopilot - GPL-3.0
package com.backwards.colonyautopilot;

import net.minecraft.network.chat.Component;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ChatCurtainTest
{
    @Test
    void controlledNoticesHaveAnExplicitMarkerWithoutMatchingArbitraryLiteralChat()
    {
        final var notice = ColonyJournal.noticeComponent("Test colony", "Research finished");
        assertEquals("[Test colony Autopilot] Research finished", notice.getString());
        assertTrue(ChatCurtain.isColonyChatter(notice));
        assertTrue(ChatCurtain.isColonyChatter(Component.empty().append(notice)));
        assertFalse(ChatCurtain.isColonyChatter(Component.literal("[Test colony Autopilot] Research finished")));
        assertFalse(ChatCurtain.isColonyChatter(Component.literal("Improvement studies · Autopilot provider selection")));
        assertFalse(ChatCurtain.isColonyChatter(Component.literal("A player is talking about minecolonies.")));
    }
}
