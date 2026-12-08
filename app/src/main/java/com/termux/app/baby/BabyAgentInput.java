package com.termux.app.baby;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

/**
 * Enter-key behaviour for agent CLIs (Claude Code, Gemini CLI, Antigravity ...) started
 * from Baby Home.
 *
 * <p>On a phone the soft keyboard's Enter key is the only way to type a line break, which
 * makes long prompts painful: every Enter submits. While an agent session is the current
 * terminal, soft-keyboard Enter inserts a newline instead and the line is sent with
 * <b>SHIFT (extra keys) then Enter</b>. Everything is scoped to that one terminal session
 * (by handle), so it ends together with the agent process; ordinary shell sessions are
 * never affected.</p>
 *
 * <p>Newline sequences are the ones the agents document themselves. A line feed
 * ({@code \n}, i.e. Ctrl+J) is documented as "insert newline without sending" by:
 * Claude Code (terminal-config / interactive-mode docs), Gemini CLI (keyboard-shortcuts
 * reference) and Antigravity CLI (docs "Prompting and interaction": Shift+Enter or Ctrl+J).
 * Shift+Enter and Alt+Enter are NOT used: Shift+Enter is not distinguishable from Enter
 * in many terminals, and Alt+Enter support differs per agent.</p>
 */
public final class BabyAgentInput {

    /** Terminal byte sequence that submits the prompt (Enter). */
    public static final String SUBMIT = "\r";

    /** Line feed (Ctrl+J): newline-without-submit in the agents listed above. */
    public static final String NEWLINE = "\n";

    private static final Set<String> SESSIONS = new HashSet<>();

    private BabyAgentInput() {}

    /**
     * The newline sequence to type into the agent {@code agentId}, or null when it is not
     * known to be supported (Enter then keeps its normal meaning).
     *
     * <p>OpenCode is deliberately NOT supported: its newline binding could not be confirmed
     * from its documentation while implementing this, so no sequence is guessed.</p>
     */
    @Nullable
    public static String newlineSequenceFor(@Nullable String agentId) {
        if (agentId == null) return null;
        switch (agentId) {
            case BabyActionCatalog.AGENT_CLAUDE:
            case BabyActionCatalog.AGENT_GEMINI:
            case BabyActionCatalog.AGENT_AGY:
                return NEWLINE;
            default:
                return null;
        }
    }

    /** Maps an exact catalog launch command back to its agent id, or null. */
    @Nullable
    public static String agentIdForLaunchCommand(@Nullable String command) {
        if (command == null) return null;
        String trimmed = command.trim();
        for (BabyActionCatalog.AgentSpec agent : BabyActionCatalog.getInstallableAgents()) {
            if (agent.launchCommand.equals(trimmed)) return agent.id;
        }
        return null;
    }

    /** Marks a terminal session (by handle) as running an agent that supports newline input. */
    public static synchronized void register(@Nullable String sessionHandle) {
        if (sessionHandle != null) SESSIONS.add(sessionHandle);
    }

    public static synchronized void unregister(@Nullable String sessionHandle) {
        if (sessionHandle != null) SESSIONS.remove(sessionHandle);
    }

    /** Test helper / hard reset. */
    public static synchronized void clear() {
        SESSIONS.clear();
    }

    @NonNull
    static synchronized Set<String> snapshot() {
        return Collections.unmodifiableSet(new HashSet<>(SESSIONS));
    }

    /**
     * What a soft-keyboard Enter should do right now.
     *
     * @param enabled         the user setting
     * @param registered      the session was started as a supported agent
     * @param sessionRunning  the agent process is still alive (false → plain Enter, so the
     *                        "press Enter to close" behaviour of finished sessions is kept)
     * @param shiftArmed      the SHIFT extra key is armed → send
     * @return {@link Action#PASS_THROUGH}, {@link Action#NEWLINE} or {@link Action#SUBMIT}
     */
    @NonNull
    public static Action decideEnter(boolean enabled, boolean registered, boolean sessionRunning,
                                     boolean shiftArmed) {
        if (!enabled || !registered || !sessionRunning) return Action.PASS_THROUGH;
        return shiftArmed ? Action.SUBMIT : Action.NEWLINE;
    }

    public static synchronized boolean isRegistered(@Nullable String sessionHandle) {
        return sessionHandle != null && SESSIONS.contains(sessionHandle);
    }

    public enum Action { PASS_THROUGH, NEWLINE, SUBMIT }
}
