package com.termux.app.baby;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Which CLI agent (see {@link BabyActionCatalog#AGENT_OPENCODE} etc.) is running in a
 * terminal session, and which string-array resource holds that agent's own command
 * list for the command reference sheet.
 *
 * <p>The commands themselves live in res/values*&#47;baby_agent_commands.xml as
 * "baby_agent_cmds_&lt;agentId&gt;" ("command|description" rows, same format as the
 * normal command list). An agent without that array simply shows nothing extra, so
 * a command that could not be checked against official documentation is left out
 * instead of guessed. Adding an agent needs no change here: add the array.</p>
 */
public final class BabyAgentCommands {

    private BabyAgentCommands() {}

    /** Resource name of the command array for an agent id. */
    @NonNull
    static String arrayName(@NonNull String agentId) {
        return "baby_agent_cmds_" + agentId;
    }

    /**
     * Agent id for a process argv, or null. Only argv[0] and argv[1] are looked at
     * (binary, or interpreter + script such as "node /.../bin/claude"), so a file
     * merely named "gemini" passed to another tool further along is not a match.
     */
    @Nullable
    static String agentForArgv(@Nullable String[] argv, @NonNull List<String> knownAgentIds) {
        if (argv == null) return null;
        for (int i = 0; i < Math.min(2, argv.length); i++) {
            String arg = argv[i];
            if (arg == null) continue;
            int slash = arg.lastIndexOf('/');
            String base = slash >= 0 ? arg.substring(slash + 1) : arg;
            for (String id : knownAgentIds) {
                if (id.equals(base)) return id;
            }
        }
        return null;
    }

    /** Reads a process's argv; null when unavailable. */
    interface ArgvReader {
        @Nullable
        String[] read(int pid);
    }

    /**
     * Walks the process tree below {@code rootPid} (breadth first, shallowest match
     * wins) and returns the first agent id found, or null.
     */
    @Nullable
    static String findAgentInTree(
        @NonNull Map<Integer, BabyProcessTree.Proc> procs,
        int rootPid,
        @NonNull List<String> knownAgentIds,
        @NonNull ArgvReader reader
    ) {
        Deque<Integer> queue = new ArrayDeque<>();
        Set<Integer> seen = new HashSet<>();
        queue.add(rootPid);
        seen.add(rootPid);
        while (!queue.isEmpty()) {
            int parent = queue.poll();
            List<Integer> children = new ArrayList<>();
            for (BabyProcessTree.Proc p : procs.values()) {
                if (p.ppid == parent && !p.isZombie() && seen.add(p.pid)) children.add(p.pid);
            }
            for (int child : children) {
                String id = agentForArgv(reader.read(child), knownAgentIds);
                if (id != null) return id;
                queue.add(child);
            }
        }
        return null;
    }

    /** Agent running below the given shell pid, or null. Reads /proc; call off the UI thread. */
    @Nullable
    public static String detectRunningAgent(int shellPid) {
        if (shellPid <= 0) return null;
        List<String> ids = new ArrayList<>();
        for (BabyActionCatalog.AgentSpec spec : BabyActionCatalog.getInstallableAgents()) {
            ids.add(spec.id);
        }
        return findAgentInTree(
            BabyProcessTree.snapshotAll(), shellPid, ids, BabyAgentCommands::readArgv);
    }

    @Nullable
    private static String[] readArgv(int pid) {
        try (FileInputStream in = new FileInputStream(new File("/proc/" + pid + "/cmdline"))) {
            byte[] buf = new byte[4096];
            int n = in.read(buf);
            if (n <= 0) return null;
            return new String(buf, 0, n, StandardCharsets.UTF_8).split("\0");
        } catch (IOException | SecurityException e) {
            return null;
        }
    }
}
