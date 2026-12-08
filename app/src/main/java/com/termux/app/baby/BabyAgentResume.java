package com.termux.app.baby;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;

import com.termux.R;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * "Chat list" support for the CLI agents: how each agent lists / resumes its
 * past conversations from the command line.
 *
 * <p>Kept separate from {@link BabyActionCatalog} on purpose (small, conflict-free
 * addition). Each option is just the flags appended to the agent's own launch
 * command, so any environment prefix of the launch command (e.g. Claude's
 * ripgrep settings) is kept.</p>
 *
 * <p>Only flags confirmed in the agents' official docs are listed (checked
 * 2026-12). Anything not confirmed is deliberately absent:</p>
 * <ul>
 *   <li>claude: {@code --resume} opens the picker, {@code --continue} resumes the latest.</li>
 *   <li>gemini: {@code --resume} resumes the latest, {@code --list-sessions} prints the list.</li>
 *   <li>opencode: {@code --continue} resumes the latest. There is no CLI flag that opens
 *       a picker at startup (requested upstream, not available), so none is offered.</li>
 *   <li>agy: {@code -c} resumes the latest of the current folder. The picker exists only as
 *       the in-app {@code /resume} command, not as a CLI flag, so none is offered.</li>
 * </ul>
 */
public final class BabyAgentResume {

    private BabyAgentResume() {
    }

    /** One way to get back to a past chat. */
    public static final class Option {
        @NonNull
        public final String agentId;
        @StringRes
        public final int labelResId;
        /** Flags appended to the agent's launch command. */
        @NonNull
        public final String flags;

        Option(@NonNull String agentId, @StringRes int labelResId, @NonNull String flags) {
            this.agentId = agentId;
            this.labelResId = labelResId;
            this.flags = flags;
        }

        /** The full command to run for this option. */
        @NonNull
        public String commandFor(@NonNull BabyActionCatalog.AgentSpec agent) {
            return agent.launchCommand + " " + flags;
        }
    }

    /** Resume options for an agent id; empty when none are confirmed. */
    @NonNull
    public static List<Option> getOptions(@Nullable String agentId) {
        if (agentId == null) return Collections.emptyList();
        List<Option> out = new ArrayList<>();
        switch (agentId) {
            case BabyActionCatalog.AGENT_CLAUDE:
                out.add(new Option(agentId, R.string.baby_chatlist_pick, "--resume"));
                out.add(new Option(agentId, R.string.baby_chatlist_latest, "--continue"));
                break;
            case BabyActionCatalog.AGENT_GEMINI:
                out.add(new Option(agentId, R.string.baby_chatlist_latest, "--resume"));
                out.add(new Option(agentId, R.string.baby_chatlist_show_list, "--list-sessions"));
                break;
            case BabyActionCatalog.AGENT_OPENCODE:
                out.add(new Option(agentId, R.string.baby_chatlist_latest, "--continue"));
                break;
            case BabyActionCatalog.AGENT_AGY:
                out.add(new Option(agentId, R.string.baby_chatlist_latest, "-c"));
                break;
            default:
                break;
        }
        return Collections.unmodifiableList(out);
    }

    /**
     * Finds which catalog agent a shell command launches, or null. The command
     * may carry a prefix (the terminal session adds an LD_PRELOAD setup before
     * it) and flags after it (a resumed chat).
     */
    @Nullable
    public static BabyActionCatalog.AgentSpec detectAgent(@Nullable String command) {
        if (command == null) return null;
        for (BabyActionCatalog.AgentSpec agent : BabyActionCatalog.getInstallableAgents()) {
            int idx = command.lastIndexOf(agent.launchCommand);
            if (idx < 0) continue;
            boolean startOk = idx == 0 || " ;".indexOf(command.charAt(idx - 1)) >= 0;
            int end = idx + agent.launchCommand.length();
            boolean endOk = end == command.length() || command.charAt(end) == ' ';
            if (startOk && endOk) return agent;
        }
        return null;
    }
}
