package com.termux.app;

import android.system.ErrnoException;
import android.system.Os;
import android.system.OsConstants;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.termux.terminal.TerminalSession;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Stops a terminal session together with everything it started.
 *
 * <p>{@link TerminalSession#finishIfRunning()} only sends SIGKILL to the shell.
 * Jobs started with {@code &}, {@code nohup} programs and detached children
 * keep running as orphans. The shell is the session leader of its tty, so
 * every process that did not start a new session of its own has
 * {@code sid == shellPid}, and everything the shell started is reachable
 * through the parent chain while it is alive. Both are collected BEFORE the
 * shell dies (afterwards the parent chain is gone), asked to stop with
 * SIGTERM, and killed after a short grace period if still alive.
 *
 * <p>Limit: a program that <em>daemonized on purpose</em> (forked, the parent
 * exited and it called {@code setsid()}: sshd, a tmux server, {@code setsid
 * -f}) was reparented away from the shell when it started, so nothing links
 * it to the session any more. It cannot be found reliably and keeps running;
 * the close dialog says so.
 */
final class TerminalSessionKiller {

    /** The parts of /proc/&lt;pid&gt;/stat this class needs. */
    static final class Proc {
        final int pid;
        final int ppid;
        final int pgrp;
        final int sid;
        /** Clock ticks after boot: tells a reused pid from the original process. */
        final long startTime;

        Proc(int pid, int ppid, int pgrp, int sid, long startTime) {
            this.pid = pid;
            this.ppid = ppid;
            this.pgrp = pgrp;
            this.sid = sid;
            this.startTime = startTime;
        }
    }

    private static final long GRACE_MS = 1500L;
    // Scheduled, so the SIGKILL sweep of one session never blocks (sleeps on)
    // the worker that the next closed session needs right away.
    private static final ScheduledExecutorService EXECUTOR = Executors.newScheduledThreadPool(1, r -> {
        Thread t = new Thread(r, "session-killer");
        t.setDaemon(true);
        return t;
    });

    private TerminalSessionKiller() {
    }

    /**
     * Kills the session's whole process tree. Returns immediately; the
     * caller keeps polling {@link TerminalSession#isRunning()} to learn when
     * the shell is gone (as it did for the plain SIGKILL).
     */
    static void killSessionTree(@NonNull TerminalSession session) {
        final int shellPid = session.getPid();
        if (shellPid <= 1) {
            session.finishIfRunning();
            return;
        }
        // Descendants must be snapshotted BEFORE the shell dies (the parent
        // chain disappears with it), so the worker scans, then kills the shell
        // straight away; nothing on this path sleeps. If the worker cannot
        // start, fall back to the plain shell kill.
        try {
            EXECUTOR.execute(() -> killTree(shellPid));
        } catch (RuntimeException e) {
            session.finishIfRunning();
        }
    }

    private static void killTree(int shellPid) {
        List<Proc> before = readAllProcs();
        List<Proc> targets = collectTree(shellPid, before);
        boolean shellFound = false;
        for (Proc p : before) {
            if (p.pid == shellPid) {
                shellFound = true;
                break;
            }
        }
        // Children first, politely, so they can clean up, then the shell.
        for (Proc p : targets) signal(p.pid, OsConstants.SIGTERM);
        if (shellFound) signal(shellPid, OsConstants.SIGKILL);

        if (targets.isEmpty()) return;
        try {
            EXECUTOR.schedule(() -> sweep(targets), GRACE_MS, TimeUnit.MILLISECONDS);
        } catch (RuntimeException e) {
            sweep(targets);
        }
    }

    /**
     * Whatever ignored SIGTERM goes now. Only the very same processes (pid
     * AND start time) are touched, never a reused pid.
     */
    private static void sweep(@NonNull List<Proc> targets) {
        List<Proc> after = readAllProcs();
        for (Proc p : targets) {
            for (Proc q : after) {
                if (q.pid == p.pid && q.startTime == p.startTime) {
                    signal(p.pid, OsConstants.SIGKILL);
                    break;
                }
            }
        }
    }

    private static void signal(int pid, int signal) {
        if (pid <= 1) return;
        try {
            Os.kill(pid, signal);
        } catch (ErrnoException ignored) {
            // Already gone, or not ours: nothing to do.
        } catch (RuntimeException ignored) {
        }
    }

    /**
     * All processes belonging to the shell's session: same session id, or a
     * descendant through the parent chain. The shell itself is excluded.
     */
    @NonNull
    static List<Proc> collectTree(int shellPid, @NonNull List<Proc> all) {
        Set<Integer> members = new HashSet<>();
        members.add(shellPid);
        List<Proc> result = new ArrayList<>();
        // Parent chain can be deeper than one sweep (sorted by pid is no
        // guarantee children have larger pids): iterate to a fixed point.
        boolean changed = true;
        while (changed) {
            changed = false;
            for (Proc p : all) {
                if (p.pid <= 1 || members.contains(p.pid)) continue;
                if (p.sid == shellPid || members.contains(p.ppid)) {
                    members.add(p.pid);
                    result.add(p);
                    changed = true;
                }
            }
        }
        return result;
    }

    /**
     * Parses one /proc/&lt;pid&gt;/stat line ({@code pid (comm) state ppid
     * pgrp session ...}); the command name may contain spaces and
     * parentheses, so fields are counted from the LAST closing parenthesis.
     * Returns null for anything malformed.
     */
    @Nullable
    static Proc parseStat(@Nullable String line) {
        if (line == null) return null;
        int open = line.indexOf('(');
        int close = line.lastIndexOf(')');
        if (open <= 0 || close < open) return null;
        try {
            int pid = Integer.parseInt(line.substring(0, open).trim());
            String[] f = line.substring(close + 1).trim().split("\\s+");
            // f[0]=state f[1]=ppid f[2]=pgrp f[3]=session ... f[19]=starttime
            if (f.length < 20) return null;
            return new Proc(pid, Integer.parseInt(f[1]), Integer.parseInt(f[2]),
                Integer.parseInt(f[3]), Long.parseLong(f[19]));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    @NonNull
    private static List<Proc> readAllProcs() {
        List<Proc> list = new ArrayList<>();
        String[] names = new File("/proc").list();
        if (names == null) return list;
        for (String name : names) {
            if (name.isEmpty() || name.charAt(0) < '1' || name.charAt(0) > '9') continue;
            try (BufferedReader reader = new BufferedReader(
                new FileReader("/proc/" + name + "/stat"))) {
                Proc p = parseStat(reader.readLine());
                if (p != null) list.add(p);
            } catch (IOException | RuntimeException ignored) {
                // The process exited while scanning, or is not readable.
            }
        }
        return list;
    }
}
