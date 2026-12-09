package com.termux.app.baby;

import android.system.Os;
import android.system.OsConstants;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.io.File;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * How heavy is each session right now? Measures the CPU use and resident
 * memory of a session's whole process tree (the shell plus everything it
 * started) so the session bar can show it at a glance.
 *
 * <p>CPU is the share of ONE core over the time since the previous sample
 * (so a fully busy two-thread job reads about 200%). Memory is the summed
 * resident set of the tree. Both come from {@code /proc}, which an app can
 * always read for its own processes.
 *
 * <p>{@link Sampler} is not thread-safe: use it from one thread (the session
 * bar uses a single background thread, because walking {@code /proc} is too
 * slow to do on the UI thread every few seconds). Everything is best effort
 * and never throws.
 */
public final class BabySessionLoad {

    private BabySessionLoad() {
    }

    /** Coarse "how heavy" bucket; drives the meter colour and bar count. */
    public enum Level {
        /** Waiting for input, practically no work. */
        IDLE,
        LOW,
        MEDIUM,
        HIGH
    }

    // Thresholds are percentages of one core / bytes of resident memory.
    // They are deliberately generous: a phone keeps a few cores, and a
    // package install briefly peaking at 100% should not look alarming
    // unless it stays that way.
    static final float CPU_LOW_AT = 3f;
    static final float CPU_MEDIUM_AT = 25f;
    static final float CPU_HIGH_AT = 70f;
    static final long MEM_LOW_AT = 300L * 1024 * 1024;
    static final long MEM_MEDIUM_AT = 800L * 1024 * 1024;
    static final long MEM_HIGH_AT = 1536L * 1024 * 1024;

    /** One measurement of one session. */
    public static final class Reading {
        public final float cpuPercent;
        public final long rssBytes;
        public final int processCount;
        @NonNull
        public final Level level;

        Reading(float cpuPercent, long rssBytes, int processCount) {
            this.cpuPercent = cpuPercent;
            this.rssBytes = rssBytes;
            this.processCount = processCount;
            this.level = levelFor(cpuPercent, rssBytes);
        }
    }

    /** The bucket for a CPU share and a resident size; the heavier of the two wins. */
    @NonNull
    static Level levelFor(float cpuPercent, long rssBytes) {
        Level cpu = cpuPercent >= CPU_HIGH_AT ? Level.HIGH
            : cpuPercent >= CPU_MEDIUM_AT ? Level.MEDIUM
            : cpuPercent >= CPU_LOW_AT ? Level.LOW : Level.IDLE;
        Level mem = rssBytes >= MEM_HIGH_AT ? Level.HIGH
            : rssBytes >= MEM_MEDIUM_AT ? Level.MEDIUM
            : rssBytes >= MEM_LOW_AT ? Level.LOW : Level.IDLE;
        return cpu.ordinal() >= mem.ordinal() ? cpu : mem;
    }

    /** The bits of /proc/pid/stat this class needs. */
    static final class ProcStat {
        final int pid;
        final int ppid;
        /** utime + stime + cutime + cstime: CPU this process and its reaped children have used. */
        final long cpuTicks;
        final long rssPages;

        ProcStat(int pid, int ppid, long cpuTicks, long rssPages) {
            this.pid = pid;
            this.ppid = ppid;
            this.cpuTicks = cpuTicks;
            this.rssPages = rssPages;
        }
    }

    /** Parses one /proc/pid/stat line; null when it is malformed. */
    @Nullable
    static ProcStat parseStat(@Nullable String stat) {
        if (stat == null) return null;
        try {
            int open = stat.indexOf(' ');
            int closeParen = stat.lastIndexOf(')');
            if (open <= 0 || closeParen < 0 || closeParen + 2 >= stat.length()) return null;
            int pidStart = 0;
            int pidEnd = open;
            while (pidStart < pidEnd && stat.charAt(pidStart) <= ' ') pidStart++;
            while (pidEnd > pidStart && stat.charAt(pidEnd - 1) <= ' ') pidEnd--;
            int pid = BabyProcessTree.parseIntRange(stat, pidStart, pidEnd);
            // After "(comm) ": index = (man-page field number) - 3, so
            // ppid(4)=1, utime(14)=11, stime(15)=12, cutime(16)=13,
            // cstime(17)=14, rss(24)=21.
            int pos = closeParen + 2;
            int len = stat.length();
            int fieldIndex = 0;
            int ppid = 0;
            long ticks = 0;
            long rss = 0;
            boolean hasPpid = false;
            boolean hasRss = false;
            while (pos <= len && fieldIndex <= 21) {
                int space = stat.indexOf(' ', pos);
                int end = space < 0 ? len : space;
                if (fieldIndex == 1) {
                    ppid = BabyProcessTree.parseIntRange(stat, pos, end);
                    hasPpid = true;
                } else if (fieldIndex >= 11 && fieldIndex <= 14) {
                    ticks += BabyProcessTree.parseLongRange(stat, pos, end);
                } else if (fieldIndex == 21) {
                    rss = Math.max(0L, BabyProcessTree.parseLongRange(stat, pos, end));
                    hasRss = true;
                    break;
                }
                if (space < 0) break;
                pos = space + 1;
                fieldIndex++;
            }
            if (!hasPpid || !hasRss) return null;
            return new ProcStat(pid, ppid, ticks, rss);
        } catch (Throwable malformed) {
            return null;
        }
    }

    @NonNull
    static Map<Integer, ProcStat> snapshotAll() {
        Map<Integer, ProcStat> all = new HashMap<>();
        File[] entries = new File("/proc").listFiles();
        if (entries == null) return all;
        byte[] buffer = new byte[1024];
        for (File entry : entries) {
            String name = entry.getName();
            if (name.isEmpty() || !Character.isDigit(name.charAt(0))) continue;
            ProcStat proc = parseStat(BabyProcessTree.readFileLine(new File(entry, "stat"), buffer));
            if (proc != null) all.put(proc.pid, proc);
        }
        return all;
    }

    /** Samples session process trees and turns them into {@link Reading}s. */
    public static final class Sampler {
        private final long ticksPerSecond;
        private final long pageSizeBytes;
        /** root pid -> {tree ticks at last sample, elapsed-realtime ms of it}. */
        private final Map<Integer, long[]> previous = new HashMap<>();

        Sampler(long ticksPerSecond, long pageSizeBytes) {
            this.ticksPerSecond = Math.max(1L, ticksPerSecond);
            this.pageSizeBytes = Math.max(1L, pageSizeBytes);
        }

        /** A sampler using this device's clock-tick rate and page size. */
        @NonNull
        public static Sampler forDevice() {
            long tps = 100;
            long page = 4096;
            try {
                tps = Os.sysconf(OsConstants._SC_CLK_TCK);
                page = Os.sysconf(OsConstants._SC_PAGESIZE);
            } catch (Throwable useDefaults) {
            }
            return new Sampler(tps, page);
        }

        /**
         * Measures the process tree under each root pid.
         *
         * @param nowMs a monotonic clock in ms ({@code SystemClock.elapsedRealtime()})
         * @return root pid -> reading, only for roots that are alive. The
         * first reading of a root has CPU 0 (there is no earlier sample to
         * compare against).
         */
        @NonNull
        public Map<Integer, Reading> sample(@NonNull Collection<Integer> roots, long nowMs) {
            try {
                return sample(snapshotAll(), roots, nowMs);
            } catch (Throwable ignored) {
                return Collections.emptyMap();
            }
        }

        @NonNull
        Map<Integer, Reading> sample(
            @NonNull Map<Integer, ProcStat> all, @NonNull Collection<Integer> roots, long nowMs) {
            Map<Integer, List<Integer>> children = new HashMap<>();
            for (ProcStat proc : all.values()) {
                List<Integer> siblings = children.get(proc.ppid);
                if (siblings == null) {
                    siblings = new ArrayList<>();
                    children.put(proc.ppid, siblings);
                }
                siblings.add(proc.pid);
            }

            Map<Integer, Reading> result = new HashMap<>();
            Set<Integer> live = new HashSet<>();
            for (int root : roots) {
                if (root <= 1 || !all.containsKey(root)) continue;
                long ticks = 0;
                long pages = 0;
                int count = 0;
                Set<Integer> seen = new HashSet<>();
                Deque<Integer> stack = new ArrayDeque<>();
                stack.push(root);
                seen.add(root);
                while (!stack.isEmpty()) {
                    int pid = stack.pop();
                    ProcStat proc = all.get(pid);
                    if (proc == null) continue;
                    ticks += proc.cpuTicks;
                    pages += proc.rssPages;
                    count++;
                    List<Integer> kids = children.get(pid);
                    if (kids == null) continue;
                    for (int kid : kids) {
                        if (kid > 1 && seen.add(kid)) stack.push(kid);
                    }
                }

                float cpu = 0f;
                long[] before = previous.get(root);
                if (before != null && nowMs > before[1]) {
                    // A child that was reaped moves its time into its parent's
                    // cutime, so the sum normally only grows; clamp anyway for
                    // orphans re-parented out of the tree.
                    long delta = Math.max(0L, ticks - before[0]);
                    double seconds = (nowMs - before[1]) / 1000.0;
                    cpu = (float) (delta * 100.0 / ticksPerSecond / seconds);
                }
                previous.put(root, new long[]{ticks, nowMs});
                live.add(root);
                result.put(root, new Reading(cpu, pages * pageSizeBytes, count));
            }
            previous.keySet().retainAll(live);
            return result;
        }
    }
}
