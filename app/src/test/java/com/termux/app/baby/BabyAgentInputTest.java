package com.termux.app.baby;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;

import androidx.test.core.app.ApplicationProvider;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

@RunWith(RobolectricTestRunner.class)
public class BabyAgentInputTest {

    @After
    public void tearDown() {
        BabyAgentInput.clear();
    }

    @Test
    public void documentedAgentsUseLineFeed_openCodeIsNotGuessed() {
        assertEquals("\n", BabyAgentInput.newlineSequenceFor(BabyActionCatalog.AGENT_CLAUDE));
        assertEquals("\n", BabyAgentInput.newlineSequenceFor(BabyActionCatalog.AGENT_GEMINI));
        assertEquals("\n", BabyAgentInput.newlineSequenceFor(BabyActionCatalog.AGENT_AGY));
        assertNull(BabyAgentInput.newlineSequenceFor(BabyActionCatalog.AGENT_OPENCODE));
        assertNull(BabyAgentInput.newlineSequenceFor(null));
        assertNull(BabyAgentInput.newlineSequenceFor("bash"));
    }

    @Test
    public void everyCatalogLaunchCommandMapsBackToItsAgent() {
        for (BabyActionCatalog.AgentSpec agent : BabyActionCatalog.getInstallableAgents()) {
            assertEquals(agent.id, BabyAgentInput.agentIdForLaunchCommand(agent.launchCommand));
        }
        assertNull(BabyAgentInput.agentIdForLaunchCommand("ls -la"));
        assertNull(BabyAgentInput.agentIdForLaunchCommand(null));
    }

    @Test
    public void enterDecision() {
        assertEquals(BabyAgentInput.Action.NEWLINE, BabyAgentInput.decideEnter(true, true, true, false));
        assertEquals(BabyAgentInput.Action.SUBMIT, BabyAgentInput.decideEnter(true, true, true, true));
        // Setting off, plain shell, or finished agent: Enter is untouched.
        assertEquals(BabyAgentInput.Action.PASS_THROUGH, BabyAgentInput.decideEnter(false, true, true, false));
        assertEquals(BabyAgentInput.Action.PASS_THROUGH, BabyAgentInput.decideEnter(true, false, true, false));
        assertEquals(BabyAgentInput.Action.PASS_THROUGH, BabyAgentInput.decideEnter(true, true, false, true));
    }

    @Test
    public void registrationIsPerSessionAndRevertible() {
        assertFalse(BabyAgentInput.isRegistered("a"));
        BabyAgentInput.register("a");
        assertTrue(BabyAgentInput.isRegistered("a"));
        assertFalse(BabyAgentInput.isRegistered("b"));
        BabyAgentInput.unregister("a");
        assertFalse(BabyAgentInput.isRegistered("a"));
    }

    @Test
    public void preferenceDefaultsOnAndPersists() {
        Context context = ApplicationProvider.getApplicationContext();
        assertTrue(BabyPreferences.isAgentEnterNewline(context));
        BabyPreferences.setAgentEnterNewline(context, false);
        assertFalse(BabyPreferences.isAgentEnterNewline(context));
    }
}
