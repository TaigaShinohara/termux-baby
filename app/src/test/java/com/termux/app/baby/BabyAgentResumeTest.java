package com.termux.app.baby;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.List;

/** Guards the chat list: only confirmed resume flags, applied to each agent's launch command. */
public class BabyAgentResumeTest {

    private static BabyActionCatalog.AgentSpec agent(String id) {
        for (BabyActionCatalog.AgentSpec a : BabyActionCatalog.getInstallableAgents()) {
            if (a.id.equals(id)) return a;
        }
        throw new AssertionError("missing agent " + id);
    }

    private static String commands(String id) {
        StringBuilder sb = new StringBuilder();
        for (BabyAgentResume.Option o : BabyAgentResume.getOptions(id)) {
            sb.append(o.commandFor(agent(id))).append('\n');
        }
        return sb.toString();
    }

    @Test
    public void claude_hasPickerAndContinue_keepingLaunchPrefix() {
        String c = commands(BabyActionCatalog.AGENT_CLAUDE);
        assertTrue(c.contains("USE_BUILTIN_RIPGREP=0 claude --resume\n"));
        assertTrue(c.contains("USE_BUILTIN_RIPGREP=0 claude --continue\n"));
    }

    @Test
    public void gemini_resumesLatestAndListsSessions() {
        assertEquals("gemini --resume\ngemini --list-sessions\n", commands(BabyActionCatalog.AGENT_GEMINI));
    }

    @Test
    public void opencode_onlyConfirmedContinue() {
        assertEquals("opencode --continue\n", commands(BabyActionCatalog.AGENT_OPENCODE));
    }

    @Test
    public void agy_usesContinueFlag_notAnUnconfirmedPicker() {
        assertEquals(BabyActionCatalog.AGY_LAUNCH_COMMAND + " -c\n", commands(BabyActionCatalog.AGENT_AGY));
    }

    @Test
    public void everyCatalogAgentHasAtLeastOneOption() {
        for (BabyActionCatalog.AgentSpec a : BabyActionCatalog.getInstallableAgents()) {
            List<BabyAgentResume.Option> options = BabyAgentResume.getOptions(a.id);
            assertTrue(a.id, !options.isEmpty());
            for (BabyAgentResume.Option o : options) {
                assertEquals(a.id, o.agentId);
                assertTrue(!o.flags.trim().isEmpty());
            }
        }
    }

    @Test
    public void unknownAgent_hasNoOptions() {
        assertTrue(BabyAgentResume.getOptions("nope").isEmpty());
        assertTrue(BabyAgentResume.getOptions(null).isEmpty());
    }

    @Test
    public void detectAgent_findsEveryLaunchCommand_withSessionPrefixAndFlags() {
        for (BabyActionCatalog.AgentSpec a : BabyActionCatalog.getInstallableAgents()) {
            String prefixed = "[ -n \"$LD_PRELOAD\" ] || export LD_PRELOAD='/x/libtermux-exec.so'; " + a.launchCommand;
            assertEquals(a.id, BabyAgentResume.detectAgent(prefixed).id);
            assertEquals(a.id, BabyAgentResume.detectAgent(prefixed + " --resume").id);
            assertEquals(a.id, BabyAgentResume.detectAgent(a.launchCommand).id);
        }
    }

    @Test
    public void detectAgent_ignoresOtherCommands() {
        assertNull(BabyAgentResume.detectAgent(null));
        assertNull(BabyAgentResume.detectAgent("ls -la"));
        assertNull(BabyAgentResume.detectAgent("echo geminis"));
        assertNull(BabyAgentResume.detectAgent("myopencode"));
        assertNotNull(BabyAgentResume.detectAgent("opencode"));
    }
}
