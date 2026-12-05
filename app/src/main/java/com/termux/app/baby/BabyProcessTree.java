package com.termux.app.baby;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Tracks every process that belongs to one Baby run, so stop/timeout can
 * reach all of them even after the root shell is gone.
 *
 * <p>Why not "descendants of the root pid, scanned at stop time": a process
 * that outlives the root (a {@code cmd &} job, or anything that survives
 * SIGINT) is re-parented to PID 1 the moment the root dies, and a later scan
 * of the root's children finds nothing. This class instead
 * <ul>
 *   <li>snapshots the descendants repeatedly while the run is alive and
 *       remembers every pid it has seen (with its start time, so a recycled
 *       pid is never signalled);</li>
 *   <li>on a "deep" refresh also finds processes that carry the per-run
 *       environment token {@link #ENV_KEY}: every child inherits the run's
 *       environment, so orphans stay identifiable.</li>
 * </ul>
 * All methods are thread-safe; they only read {@code /proc} and send
 * signals. Everything is best effort and never throws.
 */
final class BabyProcessTree {

    /** Environment variable set to a unique value for every Baby run. */
    static final String ENV_KEY = "BABY_RUN_TOKEN";

    /** One row of /proc/pid/stat. */
    static final class Proc {
        final int pid;
        final int ppid;
        final char state;
        final long startTime;

        Proc(int pid, int ppid, char state, long startTime) {
            this.pid = pid;
            this.ppid = ppid;
            this.state = state;
            this.startTime = startTime;
        }

        boolean isZombie() {
            return state == 'Z' || state == 'X';
        }
    }

    @Nullable
    private final String token;
    /** pid -> start time (jiffies since boot) of every process seen for this run. */
    private final Map<Integer, Long> known = new LinkedHashMap<>();

    BabyProcessTree(@Nullable String token) {
        this.token = token;
    }

    /**
     * Records the root and every current descendant of the root and of every
     * already-known process.
     *
     * @param rootIsOurs true while the root is still the process we started
     * (its pid cannot have been recycled). When false the root is only used
     * if it was recorded earlier with a matching start time.
     * @param deep also scan /proc/&lt;pid&gt;/environ for the run token, which
     * finds orphans that were re-parented away from the tree.
     */
    synchronized void refresh(int root, boolean rootIsOurs, boolean deep) {
        try {
            Map<Integer, Proc> all = snapshotAll();
            List<Integer> seeds = new ArrayList<>();
            if (root > 1) {
                Proc rootProc = all.get(root);
                Long recorded = known.get(root);
                if (rootProc != null && !rootProc.isZombie()
                    && (rootIsOurs || (recorded != null && recorded == rootProc.startTime))) {
                    known.put(root, rootProc.startTime);
                    seeds.add(root);
                }
            }
            for (Map.Entry<Integer, Long> entry : known.entrySet()) {
                Proc proc = all.get(entry.getKey());
                if (proc != null && proc.startTime == entry.getValue() && !proc.isZombie()) {
                    seeds.add(entry.getKey());
                }
            }
            Map<Integer, List<Integer>> children = new HashMap<>();
            for (Proc proc : all.values()) {
                List<Integer> siblings = children.get(proc.ppid);
                if (siblings == null) {
                    siblings = new ArrayList<>();
                    children.put(proc.ppid, siblings);
                }
                siblings.add(proc.pid);
            }
            Deque<Integer> stack = new ArrayDeque<>(seeds);
            while (!stack.isEmpty()) {
                List<Integer> kids = children.get(stack.pop());
                if (kids == null) continue;
                for (int kid : kids) {
                    Proc proc = all.get(kid);
                    if (proc == null || kid <= 1 || kid == selfPid()) continue;
                    if (known.get(kid) == null || known.get(kid) != proc.startTime) {
                        known.put(kid, proc.startTime);
                    }
                    stack.push(kid);
                }
            }
            if (deep && token != null) {
                String needle = ENV_KEY + "=" + token;
                for (Proc proc : all.values()) {
                    if (proc.pid <= 1 || proc.pid == selfPid() || proc.isZombie()) continue;
                    Long recorded = known.get(proc.pid);
                    if (recorded != null && recorded == proc.startTime) continue;
                    if (environContains(proc.pid, needle)) {
                        known.put(proc.pid, proc.startTime);
                    }
                }
            }
        } catch (Throwable ignored) {
        }
    }

    /** Known pids that are still the same live (non-zombie) process. */
    @NonNull
    synchronized List<Integer> alive() {
        List<Integer> result = new ArrayList<>();
        for (Map.Entry<Integer, Long> entry : known.entrySet()) {
            Proc proc = readProc(entry.getKey());
            if (proc != null && proc.startTime == entry.getValue() && !proc.isZombie()) {
                result.add(entry.getKey());
            }
        }
        return result;
    }

    synchronized boolean anyAlive() {
        return !alive().isEmpty();
    }

    /** True when {@code pid} was recorded for this run. */
    synchronized boolean knows(int pid) {
        return known.containsKey(pid);
    }

    /** Signals every live known process; returns how many were signalled. */
    synchronized int signalAlive(int signal) {
        int count = 0;
        for (int pid : alive()) {
            BabyCommandExecutor.signal(pid, signal);
            count++;
        }
        return count;
    }

    // ---------------------------------------------------------------------
    // /proc helpers (static: also used by BabyCommandExecutor and tests)
    // ---------------------------------------------------------------------

    private static volatile int selfPid = -1;

    static int selfPid() {
        int cached = selfPid;
        if (cached > 0) return cached;
        Proc self = readProc("self");
        if (self != null) selfPid = self.pid;
        return selfPid;
    }

    @Nullable
    static Proc readProc(int pid) {
        return readProc(Integer.toString(pid));
    }

    @Nullable
    private static Proc readProc(@NonNull String name) {
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(
            new FileInputStream(new File("/proc/" + name + "/stat")), StandardCharsets.UTF_8))) {
            return parseStat(reader.readLine());
        } catch (Throwable gone) {
            return null;
        }
    }

    /** Parses one /proc/pid/stat line; null when it is malformed. */
    @Nullable
    static Proc parseStat(@Nullable String stat) {
        if (stat == null) return null;
        try {
            int open = stat.indexOf(' ');
            int closeParen = stat.lastIndexOf(')');
            if (open <= 0 || closeParen < 0 || closeParen + 2 >= stat.length()) return null;
            int pid = Integer.parseInt(stat.substring(0, open).trim());
            // After "(comm) ": [0]=state(3) [1]=ppid(4) ... [19]=starttime(22)
            String[] fields = stat.substring(closeParen + 2).split(" ");
            if (fields.length < 20) return null;
            return new Proc(
                pid, Integer.parseInt(fields[1]), fields[0].charAt(0), Long.parseLong(fields[19]));
        } catch (Throwable malformed) {
            return null;
        }
    }

    @NonNull
    static Map<Integer, Proc> snapshotAll() {
        Map<Integer, Proc> all = new HashMap<>();
        File[] entries = new File("/proc").listFiles();
        if (entries == null) return all;
        for (File entry : entries) {
            String name = entry.getName();
            if (name.isEmpty() || !Character.isDigit(name.charAt(0))) continue;
            Proc proc = readProc(name);
            if (proc != null) all.put(proc.pid, proc);
        }
        return all;
    }

    /** True when {@code /proc/pid/environ} contains the NUL-delimited entry. */
    private static boolean environContains(int pid, @NonNull String entry) {
        try (InputStream in = new FileInputStream(new File("/proc/" + pid + "/environ"))) {
            byte[] buffer = new byte[16 * 1024];
            StringBuilder window = new StringBuilder();
            int count;
            long total = 0;
            while ((count = in.read(buffer)) > 0 && total < 512 * 1024) {
                total += count;
                window.append(new String(buffer, 0, count, StandardCharsets.ISO_8859_1));
                if (containsEntry(window, entry)) return true;
                // Keep a tail so an entry split across reads is still found.
                int keep = entry.length() + 1;
                if (window.length() > keep) window.delete(0, window.length() - keep);
            }
        } catch (Throwable unreadable) {
            // Other uid, already gone, or no permission: not ours.
        }
        return false;
    }

    private static boolean containsEntry(@NonNull CharSequence haystack, @NonNull String entry) {
        String text = haystack.toString();
        int from = 0;
        while (true) {
            int at = text.indexOf(entry, from);
            if (at < 0) return false;
            boolean startOk = at == 0 || text.charAt(at - 1) == '\0';
            int end = at + entry.length();
            boolean endOk = end == text.length() || text.charAt(end) == '\0';
            if (startOk && endOk) return true;
            from = at + 1;
        }
    }
}
