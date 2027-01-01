// Colony Autopilot - created by Backwards - https://www.curseforge.com/members/backwards/projects - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.commands.CommandSource;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.ModConfigSpec;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class AutopilotCommandsTest
{
    @Test
    void freshConfigurationStartsNeedsDrivenGrowthWithPaidSupplies()
    {
        assertEquals(true, AutopilotConfig.MASTER_ENABLED.getDefault());
        assertEquals(true, AutopilotConfig.GROWTH_ENABLED.getDefault());
        assertEquals(true, AutopilotConfig.NEEDS_DRIVEN_GROWTH.getDefault());
        assertEquals(true, AutopilotConfig.SURVIVAL_MODE.getDefault());
        assertEquals(true, AutopilotConfig.AUTO_RESEARCH.getDefault());
    }

    private static final String ROOT = "colonyautopilot ";
    private static final List<String> PUBLIC = List.of("status", "report", "problems", "problems goto 1 2 3", "settings", "settings growth",
      "settings research.autoResearch", "zone wand", "zone list", "exchange", "treasury", "treasury 3", "guide");
    private static final List<String> OPERATOR = List.of("on", "off", "expansion on", "expansion off", "golems on", "golems off",
      "problems on", "problems off", "set growth.enabled false", "zone clear",
      "colony settings", "colony settings research", "colony set growth.enabled false", "colony reset growth.enabled",
      "colony roads", "colony roads lift", "colony treasury add 2", "colony 3 settings", "colony 3 settings growth",
      "colony 3 set growth.enabled false", "colony 3 reset growth.enabled", "colony 3 roads", "colony 3 roads lift", "colony 3 treasury add 2");

    @Test
    void allOriginalServerCommandsHaveExecutablePathsAndPreservePermissions()
    {
        final var dispatcher = dispatcher();
        final var visitor = source(new Feedback(), 0);
        final var operator = source(new Feedback(), 2);
        for (final String command : PUBLIC)
        {
            assertExecutable(dispatcher, visitor, command);
        }
        for (final String command : OPERATOR)
        {
            assertExecutable(dispatcher, operator, command);
            assertThrows(CommandSyntaxException.class, () -> dispatcher.execute(ROOT + command, visitor), command);
        }
        assertThrows(CommandSyntaxException.class, () -> dispatcher.execute(ROOT + "treasury 0", visitor));
    }

    @Test
    void theSettingsCommandListsOriginalSectionsAndPlanning() throws CommandSyntaxException
    {
        final Feedback output = new Feedback();
        assertEquals(1, dispatcher().execute(ROOT + "settings", source(output, 0)));
        for (final String section : List.of("growth", "autoupgrade", "economy", "research", "planning", "assistance", "strategy", "dashboard"))
        {
            assertTrue(output.messages.stream().anyMatch(line -> line.startsWith(section + "  (")), section);
        }
        for (final String path : List.of("research.autoResearch", "research.freeBarracks", "autoupgrade.enabled", "growth.expansion",
          "planning.emergencyManagement", "planning.emergencyConfirmTicks", "planning.emergencyRecoveryTicks",
          "planning.researchAware", "planning.placePrerequisites", "planning.realisticProgression", "planning.lookahead",
          "planning.survivalMode", "planning.earlyUniversity", "planning.constructionPreflight", "research.requestSupplies",
          "assistance.generateResearchIngredients", "assistance.generateHutItems"))
        {
            assertNotNull(AutopilotConfig.SPEC.getSpec().get(path), path);
        }
    }

    @Test
    void strategyChoicesUseExistingSettingsCommandsAndTheirOriginalPermissions()
    {
        final var dispatcher = dispatcher();
        final var visitor = source(new Feedback(), 0);
        final var operator = source(new Feedback(), 2);
        for (final String command : List.of("settings strategy", "settings strategy.policy", "settings strategy.mode"))
        {
            assertExecutable(dispatcher, visitor, command);
        }
        for (final String command : List.of("set strategy.policy self-sufficiency", "colony set strategy.mode advisory",
          "colony 3 set strategy.allowResearch false", "colony reset strategy.mode"))
        {
            assertExecutable(dispatcher, operator, command);
            assertThrows(CommandSyntaxException.class, () -> dispatcher.execute(ROOT + command, visitor), command);
        }
    }

    @Test
    void strategyProposalCommandsHaveContextAndExplicitColonyForms()
    {
        final var dispatcher = dispatcher();
        final var operator = source(new Feedback(), 2);
        final var visitor = source(new Feedback(), 0);
        for (final String command : List.of("strategy", "strategy list", "strategy list 3", "strategy history", "strategy history 3",
          "strategy approve research-ab123f", "strategy approve research-ab123f 3", "strategy revoke research-ab123f", "strategy revoke research-ab123f 3",
          "strategy reject research-ab123f", "strategy reject research-ab123f 3", "strategy resume research-ab123f", "strategy resume research-ab123f 3"))
        {
            assertExecutable(dispatcher, operator, command);
            assertThrows(CommandSyntaxException.class, () -> dispatcher.execute(ROOT + command, visitor), command);
        }
    }

    @Test
    void dashboardKeepsReadAndEditPathsAvailableToTheServer()
    {
        final var commands = dispatcher();
        final var console = source(new Feedback(), 2);
        for (final String route : List.of("dashboard", "dashboard 3", "dashboard map", "dashboard map 3", "dashboard history 3",
          "dashboard building protect 2 64 3", "dashboard building unprotect 2 64 3", "dashboard area 2 64 3 5 64 6",
          "dashboard plot set minecolonies:blockhutlumberjack 10 65 20", "dashboard plot clear minecolonies:blockhutlumberjack"))
        {
            assertExecutable(commands, console, route);
        }
    }

    @Test
    void survivalOverridesMaterialShortcutsAndKeepsRealProgressionAvailable()
    {
        for (final var option : List.of(AutopilotConfig.ASSIST_HUT_ITEMS, AutopilotConfig.ASSIST_RESEARCH_ITEMS,
          AutopilotConfig.ASSIST_FOUNDING_SUPPLIES, AutopilotConfig.TRICKLE_ENABLED,
          AutopilotConfig.PROVIDENCE_BUILD_MATERIALS, AutopilotConfig.PROVIDENCE_RECRUITS,
          AutopilotConfig.RESEARCH_FREE_BLACKSMITH, AutopilotConfig.INSTANT_UNIVERSITY,
          AutopilotConfig.TEACH_RECIPES, AutopilotConfig.BUILD_PATHS, AutopilotConfig.AUTO_REPAIR_DAMAGE))
        {
            assertFalse(AutopilotConfig.permitsSetting(option, true));
            assertTrue(AutopilotConfig.permitsSetting(option, false));
        }
        assertTrue(AutopilotConfig.permitsSetting(AutopilotConfig.SPAWN_STARTER_KIT, true));
        assertTrue(AutopilotConfig.permitsSetting(AutopilotConfig.AUTO_RESEARCH, true));
        assertTrue(AutopilotConfig.permitsSetting(AutopilotConfig.AUTO_UPGRADE_ENABLED, true));
        assertTrue(AutopilotConfig.supplyRequestsEnabled(true, false));
        assertTrue(AutopilotConfig.supplyRequestsEnabled(false, true));
        assertFalse(AutopilotConfig.supplyRequestsEnabled(false, false));
    }

    @Test
    void originalClientChatCommandsStillHaveExecutablePaths()
    {
        final CommandDispatcher<CommandSourceStack> dispatcher = new CommandDispatcher<>();
        ChatCurtain.registerCommands(dispatcher);
        assertExecutable(dispatcher, source(new Feedback(), 0), "chat on");
        assertExecutable(dispatcher, source(new Feedback(), 0), "chat off");
    }

    @Test
    void phaseThreeProtectionCommandsAndSettingsAreAdditive()
    {
        final var dispatcher = dispatcher();
        final var operator = source(new Feedback(), 2);
        for (final String command : List.of("workforce protect 1", "workforce unprotect 1 4", "housing protect 7 4", "housing unprotect 7"))
        {
            assertExecutable(dispatcher, operator, command);
        }
        for (final String path : List.of("workforce.enabled", "workforce.reassign", "workforce.reserve", "workforce.reviewTicks",
          "workforce.careers", "workforce.education", "workforce.internshipDays", "workforce.apprenticeshipDays", "workforce.additionalWorkers",
          "housing.enabled", "housing.minGain", "housing.cooldownDays", "housing.swaps", "housing.routeChecks", "housing.maxMoves"))
        {
            assertNotNull(AutopilotConfig.SPEC.getSpec().get(path), path);
        }
    }

    @Test
    void districtCommandsAndTheirPlanningSettingsAreAdditive() throws CommandSyntaxException
    {
        final var dispatcher = dispatcher();
        final var operator = source(new Feedback(), 2);
        final var nonPlayer = source(new Feedback(), 0);
        for (final String command : List.of("district set industrial 28 64 -4", "district clear 28 64 -4",
          "district clear 28 64 -4 7", "district list", "district list 28 64 -4"))
        {
            assertExecutable(dispatcher, operator, command);
            assertThrows(CommandSyntaxException.class, () -> dispatcher.execute(ROOT + command, nonPlayer), command);
        }
        final var parsed = dispatcher.parse(ROOT + "district set ind", operator);
        final var suggestions = dispatcher.getCompletionSuggestions(parsed).join().getList();
        assertTrue(suggestions.stream().anyMatch(suggestion -> suggestion.getText().equals("industrial")));
        for (final String path : List.of("planning.districts", "planning.reserveUpgradeFootprints"))
        {
            assertExecutable(dispatcher, nonPlayer, "settings " + path);
            final Object specification = AutopilotConfig.SPEC.getSpec().get(path);
            assertInstanceOf(ModConfigSpec.ValueSpec.class, specification, path);
            assertEquals(false, ((ModConfigSpec.ValueSpec) specification).getDefault(), path);
        }
    }

    @Test
    void originalColonySettingsCommandStillExplainsHowToSelectAColony() throws CommandSyntaxException
    {
        final Feedback output = new Feedback();
        assertEquals(0, dispatcher().execute(ROOT + "colony settings", source(output, 2)));
        assertTrue(output.messages.stream().anyMatch(line -> line.contains("From the console give the colony's id")));
    }

    @Test
    void cooperationAddsOptionsAndApprovedPublicWorksCommand()
    {
        final var dispatcher = dispatcher();
        new PublicWorks(null).register(dispatcher);
        final var operator = source(new Feedback(), 2);
        assertExecutable(dispatcher, operator, "publicworks approve \"infrastructure/roads/road1.blueprint\" 25 64 30 0");
        assertExecutable(dispatcher, operator, "publicworks repair 25 64 30");
        assertExecutable(dispatcher, operator, "publicworks upgrade \"infrastructure/roads/road2.blueprint\" 25 64 30");
        assertExecutable(dispatcher, operator, "publicworks connect \"infrastructure/roads/road1.blueprint\" 25 64 30 0");
        assertExecutable(dispatcher, operator, "publicworks purpose 25 64 30 civic");
        assertExecutable(dispatcher, operator, "status");
        for (final String option : List.of("enabled", "farming", "forestry", "workshops", "quarries", "construction", "sharedSchematic",
          "husbandry", "stables", "mineBranches", "apiaries", "publicWorks", "publicWorksBridges", "publicWorksWaterBridges", "publicWorksUnderground", "publicWorksMaintenance",
          "publicWorksAutoMaintain", "publicWorksNetwork", "publicWorksAutoConnect", "publicWorksConnectTier",
          "publicWorksRuralTier", "publicWorksResidentialTier", "publicWorksIndustrialTier", "publicWorksMainTier",
          "publicWorksMilitaryTier", "publicWorksCivicTier",
          "publicWorksLimit", "maxProjects",
          "maxWorkersPerProject", "tasksPerReview", "builderPathsPerTick", "builderPathInterval", "reviewTicks", "serverTickLimitMs"))
        {
            assertNotNull(AutopilotConfig.SPEC.getSpec().get("cooperation." + option), option);
        }
    }

    private static CommandDispatcher<CommandSourceStack> dispatcher()
    {
        final CommandDispatcher<CommandSourceStack> dispatcher = new CommandDispatcher<>();
        new AutopilotCommands(null, null).register(dispatcher);
        return dispatcher;
    }

    private static CommandSourceStack source(final Feedback feedback, final int permission)
    {
        return new CommandSourceStack(feedback, Vec3.ZERO, Vec2.ZERO, null, permission, "Test",
          Component.literal("Test"), null, null);
    }

    private static void assertExecutable(final CommandDispatcher<CommandSourceStack> dispatcher, final CommandSourceStack source, final String command)
    {
        final var parsed = dispatcher.parse(ROOT + command, source);
        assertFalse(parsed.getReader().canRead(), command);
        assertNotNull(parsed.getContext().getCommand(), command);
    }

    private static final class Feedback implements CommandSource
    {
        private final List<String> messages = new ArrayList<>();

        @Override public void sendSystemMessage(final Component message) { messages.add(message.getString()); }
        @Override public boolean acceptsSuccess() { return true; }
        @Override public boolean acceptsFailure() { return true; }
        @Override public boolean shouldInformAdmins() { return false; }
    }
}
