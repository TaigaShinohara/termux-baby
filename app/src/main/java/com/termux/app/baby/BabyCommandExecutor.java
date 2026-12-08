package com.termux.app.baby;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.termux.shared.termux.TermuxConstants;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Safely executes beginner-friendly shell commands asynchronously using Termux's $PREFIX/bin/sh,
 * with timeout, cancellation, output size capping, and a bridge callback to Pro Terminal mode.
 */
public final class BabyCommandExecutor {

    public static final int DEFAULT_TIMEOUT_SECONDS = 20;
    /**
     * Package installs. The first {@code pkg} also probes mirrors, so Python
     * and its dependencies often need longer than three minutes.
     */
    public static final int INSTALL_TIMEOUT_SECONDS = 1800;
    /** Agent installs (npm global packages, proot distro downloads) can take many minutes. */
    public static final int AGENT_INSTALL_TIMEOUT_SECONDS = 1800;
    /** Grace period before SIGKILL for package managers (apt/dpkg/npm/proot). */
    static final long STOP_GRACE_PACKAGE_MS = 8000;
    /** Grace period before SIGKILL for everything else. */
    static final long STOP_GRACE_OTHER_MS = 1500;

    private static final String LOG_TAG = "BabyCommandExecutor";
    private static final int SIGINT = 2;
    private static final int SIGTERM = 15;
    private static final int SIGKILL = 9;
    private static final java.util.concurrent.atomic.AtomicLong RUN_COUNTER =
        new java.util.concurrent.atomic.AtomicLong();
    /** android.os.Process.sendSignal is a no-op stub on a plain JVM (unit tests). */
    private static final boolean ON_ANDROID_VM =
        "Dalvik".equals(System.getProperty("java.vm.name"));

    /**
     * Bridge for opening a command directly in the full Pro Terminal session.
     */
    public interface ProTerminalBridge {
        void openInProTerminal(@Nullable String commandToRun);

        /**
         * Shows the command in the Pro terminal for manual entry.
         */
        void openInProTerminalToType(@Nullable String commandToType);
    }

    /**
     * Result of a completed shell command execution. Pure Java for easy unit testing.
     */
    public static final class ExecutionResult {
        @NonNull
        public final String command;
        public final int exitCode;
        @NonNull
        public final String stdout;
        @NonNull
        public final String stderr;
        public final boolean timedOut;
        public final boolean cancelled;
        public final boolean bootstrapMissing;
        public final long durationMs;

        public ExecutionResult(
            @NonNull String command,
            int exitCode,
            @NonNull String stdout,
            @NonNull String stderr,
            boolean timedOut,
            boolean cancelled,
            boolean bootstrapMissing,
            long durationMs
        ) {
            this.command = command;
            this.exitCode = exitCode;
            this.stdout = stdout;
            this.stderr = stderr;
            this.timedOut = timedOut;
            this.cancelled = cancelled;
            this.bootstrapMissing = bootstrapMissing;
            this.durationMs = durationMs;
        }

        public boolean isSuccess() {
            return exitCode == 0 && !timedOut && !cancelled && !bootstrapMissing;
        }

        @NonNull
        public String getCombinedOutput() {
            if (stdout.isEmpty()) return stderr;
            if (stderr.isEmpty()) return stdout;
            return stdout + "\n" + stderr;
        }
    }

    /**
     * Callback invoked on the main thread during and after command execution.
     */
    public interface Callback {
        void onOutputChunk(@NonNull String output);

        void onComplete(@NonNull ExecutionResult result);

        /**
         * The run left the queue: it holds the executor now and its timeout
         * clock is about to start. Until this fires, a run submitted while
         * another one was in flight is only WAITING in line.
         */
        default void onStarted() {
        }
    }

    /**
     * Handle returned from {@link #executeAsync} allowing safe cancellation.
     * {@link #cancel()} only raises a flag: it is safe to call from the main
     * thread and returns immediately. The worker thread notices the flag
     * within ~50 ms and performs the (slow) graceful teardown itself.
     */
    public static final class ExecutionHandle {
        private final AtomicBoolean cancelled = new AtomicBoolean(false);
        private volatile Process process;
        private volatile File pidFile;
        /** Root shell pid, cached as soon as it is known (the pid file may be deleted later). */
        private volatile int rootPid = -1;

        void cacheRootPid(int pid) {
            if (pid > 1) this.rootPid = pid;
        }

        int getCachedRootPid() {
            return rootPid;
        }

        void attachPidFile(@Nullable File pidFile) {
            this.pidFile = pidFile;
        }

        void attachProcess(@NonNull Process process) {
            this.process = process;
        }

        public boolean isCancelled() {
            return cancelled.get();
        }

        public void cancel() {
            cancelled.set(true);
        }
    }

    // ---------------------------------------------------------------------
    // Process-tree teardown. Everything here runs on a worker thread only.
    // ---------------------------------------------------------------------

    /**
     * Forceful teardown: SIGKILL the wrapper and every process of the run.
     * Prefer {@link #stopProcessTree}, which tries to let apt/dpkg finish cleanly.
     */
    static void destroyProcessTree(@NonNull Process process) {
        destroyProcessTree(process, null);
    }

    /**
     * @param pidFile written by the shell with {@code echo $$} before the
     * user command. Used when the platform hides {@link Process}'s pid.
     */
    static void destroyProcessTree(@NonNull Process process, @Nullable File pidFile) {
        destroyProcessTree(process, pidFile, new BabyProcessTree(null), -1);
    }

    /**
     * @param tree every process already known for this run (survives the
     * root shell dying, unlike a fresh scan of the root's children)
     * @param knownRoot root pid cached at start, or -1
     */
    static void destroyProcessTree(
        @NonNull Process process,
        @Nullable File pidFile,
        @NonNull BabyProcessTree tree,
        int knownRoot
    ) {
        try {
            int root = knownRoot > 1 ? knownRoot : rootPid(process, pidFile);
            // Several rounds: a child can fork a new process while the first
            // sweep is running. Note: no "root is still running" guard. The
            // root is often already dead while its orphans are not.
            for (int round = 0; round < 4; round++) {
                tree.refresh(root, isProcessRunning(process), true);
                if (tree.signalAlive(SIGKILL) == 0) break;
                try {
                    Thread.sleep(30);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
        } catch (Throwable t) {
            logError("destroyProcessTree failed", t);
        }
        try {
            process.destroy(); // API 1; destroyForcibly() is API 26 only
        } catch (Throwable t) {
            logError("process.destroy failed", t);
        }
        // Briefly wait for the root to actually die: destroy() alone is
        // only a signal, and an unreaped root lingers as a zombie still
        // holding the output pipes.
        long deadlineMs = System.currentTimeMillis() + 300;
        while (System.currentTimeMillis() < deadlineMs && isProcessRunning(process)) {
            try {
                Thread.sleep(20);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
    }

    static void stopProcessTree(@NonNull Process process, @Nullable File pidFile, long graceMs) {
        stopProcessTree(process, pidFile, graceMs, new BabyProcessTree(null), -1);
    }

    /**
     * Graceful teardown: SIGINT (what Ctrl+C sends) to every process of the
     * run, then SIGTERM, then SIGKILL, waiting up to {@code graceMs} in
     * total. apt and dpkg handle SIGINT/SIGTERM by finishing the current
     * step, so a stopped install is far less likely to leave a half-configured
     * package or a held lock than an immediate SIGKILL.
     *
     * <p>Every phase signals the whole remembered set, not only the root's
     * current children: a process that survived SIGINT and was re-parented
     * when the root died still gets SIGTERM and SIGKILL.
     */
    static void stopProcessTree(
        @NonNull Process process,
        @Nullable File pidFile,
        long graceMs,
        @NonNull BabyProcessTree tree,
        int knownRoot
    ) {
        int root = -1;
        try {
            root = knownRoot > 1 ? knownRoot : rootPid(process, pidFile);
            tree.refresh(root, isProcessRunning(process), true);
            if (graceMs > 0 && (isProcessRunning(process) || tree.anyAlive())) {
                tree.signalAlive(SIGINT);
                if (awaitGone(process, tree, root, graceMs / 2)) return;
                tree.refresh(root, isProcessRunning(process), true);
                tree.signalAlive(SIGTERM);
                if (awaitGone(process, tree, root, graceMs / 2)) return;
            }
        } catch (Throwable t) {
            logError("stopProcessTree grace phase failed", t);
        }
        destroyProcessTree(process, pidFile, tree, root);
    }

    /** True once the root is reaped and no process of the run is alive. */
    private static boolean awaitGone(
        @NonNull Process process, @NonNull BabyProcessTree tree, int root, long waitMs
    ) {
        long deadline = System.currentTimeMillis() + Math.max(0, waitMs);
        while (true) {
            // Re-scan: a survivor may have forked a helper meanwhile.
            tree.refresh(root, isProcessRunning(process), false);
            if (!isProcessRunning(process) && !tree.anyAlive()) return true;
            if (System.currentTimeMillis() >= deadline) return false;
            try {
                Thread.sleep(50);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            }
        }
    }

    /** False once the process has been reaped (exitValue succeeds). */
    static boolean isProcessRunning(@NonNull Process process) {
        try {
            process.exitValue();
            return false;
        } catch (IllegalThreadStateException stillRunning) {
            return true;
        }
    }

    /** True while /proc/pid/stat exists and the process is not a zombie. */
    static boolean isPidAlive(int pid) {
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(
            new FileInputStream(new File("/proc/" + pid + "/stat")), StandardCharsets.UTF_8))) {
            String stat = reader.readLine();
            if (stat == null) return false;
            int closeParen = stat.lastIndexOf(')');
            if (closeParen < 0 || closeParen + 2 >= stat.length()) return false;
            char state = stat.charAt(closeParen + 2);
            return state != 'Z' && state != 'X';
        } catch (Throwable gone) {
            return false;
        }
    }

    /**
     * Pid of the shell we started. The {@link Process} itself is trusted
     * first (the pid file lives in a predictable location and the command can
     * overwrite it); the file is the fallback for devices that hide the pid.
     */
    static int rootPid(@NonNull Process process, @Nullable File pidFile) {
        int fromApi = pidOf(process);
        if (fromApi > 1) return fromApi;
        int fromFile = readPidFile(pidFile);
        return fromFile > 1 ? fromFile : -1;
    }

    static int readPidFile(@Nullable File pidFile) {
        if (pidFile == null || !pidFile.isFile()) return -1;
        try (BufferedReader reader = new BufferedReader(
            new InputStreamReader(new FileInputStream(pidFile), StandardCharsets.UTF_8)
        )) {
            String line = reader.readLine();
            if (line == null) return -1;
            int pid = Integer.parseInt(line.trim());
            return pid > 1 ? pid : -1;
        } catch (Throwable e) {
            return -1;
        }
    }

    private static int pidOf(@NonNull Process process) {
        try {
            // Declared on java.lang.Process itself (API 26+ / JDK 9+); looking
            // it up there avoids IllegalAccess on a non-public subclass.
            Method pidMethod = Process.class.getMethod("pid");
            Object value = pidMethod.invoke(process);
            if (value instanceof Number) {
                long pid = ((Number) value).longValue();
                if (pid > 1 && pid <= Integer.MAX_VALUE) return (int) pid;
            }
        } catch (Throwable ignored) {
            // NoSuchMethodException below API 26 is expected.
        }
        try {
            java.lang.reflect.Field pidField = process.getClass().getDeclaredField("pid");
            pidField.setAccessible(true);
            int pid = pidField.getInt(process);
            if (pid > 1) return pid;
        } catch (Throwable ignored) {
            // Hidden-API restrictions: fall back to the pid file.
        }
        return -1;
    }

    /** Sends one signal to one pid. Never throws. */
    static void signal(int pid, int signal) {
        if (pid <= 1 || pid == BabyProcessTree.selfPid()) return;
        try {
            android.os.Process.sendSignal(pid, signal);
        } catch (Throwable ignored) {
            // Stub on a plain JVM; handled below.
        }
        if (!ON_ANDROID_VM) {
            // JVM unit tests: the Android call above is not a real syscall.
            try {
                Process killer = new ProcessBuilder(
                    "kill", "-" + signal, Integer.toString(pid)).start();
                closeQuietly(killer.getOutputStream());
                long deadline = System.currentTimeMillis() + 1000;
                while (isProcessRunning(killer) && System.currentTimeMillis() < deadline) {
                    Thread.sleep(10);
                }
                if (isProcessRunning(killer)) killer.destroy();
            } catch (Throwable ignored) {
            }
        }
    }

    private static void logError(@NonNull String message, @Nullable Throwable t) {
        try {
            android.util.Log.e(LOG_TAG, message, t);
        } catch (Throwable ignored) {
            // android.util.Log may be unavailable in plain JVM tests.
        }
    }

    @Nullable
    private static File newPidFile(@NonNull File runDir) {
        if (!runDir.isDirectory() && !runDir.mkdirs()) return null;
        return new File(runDir, "baby-cmd-" + System.nanoTime() + ".pid");
    }

    /**
     * Directory for the pid file and the generated apt config. NOT under
     * $PREFIX/tmp: {@code TermuxService.onDestroy} (and the user) clear that
     * directory while an asynchronous stop may still be running, which used to
     * delete the pid file the teardown needs. The app cache dir is never
     * cleared by Termux. Falls back to the tmp dir without an app context
     * (plain JVM tests).
     */
    @NonNull
    private File runStateDir(@NonNull File tmpDir) {
        Context context = appContext;
        if (context != null) {
            try {
                File cache = context.getCacheDir();
                if (cache != null) {
                    File dir = new File(cache, "baby-run");
                    if (dir.isDirectory() || dir.mkdirs()) return dir;
                }
            } catch (Throwable ignored) {
            }
        }
        return tmpDir;
    }

    /** Pid files of runs from a previous process (crash, swipe-away) are garbage. */
    private static void deleteStalePidFiles(@NonNull File runDir) {
        try {
            File[] files = runDir.listFiles();
            if (files == null) return;
            long cutoff = System.currentTimeMillis() - 10 * 60 * 1000L;
            for (File file : files) {
                String name = file.getName();
                if (name.startsWith("baby-cmd-") && name.endsWith(".pid")
                    && file.lastModified() < cutoff) {
                    //noinspection ResultOfMethodCallIgnored
                    file.delete();
                }
            }
        } catch (Throwable ignored) {
        }
    }

    @NonNull
    static java.util.List<Integer> collectDescendantPids(int rootPid) {
        java.util.Map<Integer, java.util.List<Integer>> childrenByParent = new java.util.HashMap<>();
        File proc = new File("/proc");
        File[] entries = proc.listFiles();
        if (entries == null) return java.util.Collections.emptyList();
        for (File entry : entries) {
            String name = entry.getName();
            if (name.isEmpty() || !Character.isDigit(name.charAt(0))) continue;
            try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(new FileInputStream(new File(entry, "stat")), StandardCharsets.UTF_8)
            )) {
                String stat = reader.readLine();
                if (stat == null) continue;
                int closeParen = stat.lastIndexOf(')');
                if (closeParen < 0) continue;
                String[] fields = stat.substring(closeParen + 2).split(" ");
                // After "(comm)": fields[0]=state, fields[1]=ppid.
                int ppid = Integer.parseInt(fields[1]);
                int pid = Integer.parseInt(name);
                // Not computeIfAbsent: Map default methods are API 24.
                java.util.List<Integer> siblings = childrenByParent.get(ppid);
                if (siblings == null) {
                    siblings = new ArrayList<>();
                    childrenByParent.put(ppid, siblings);
                }
                siblings.add(pid);
            } catch (Throwable ignored) {
                // Unreadable or already gone — skip.
            }
        }
        java.util.List<Integer> descendants = new ArrayList<>();
        java.util.Deque<Integer> stack = new java.util.ArrayDeque<>();
        stack.push(rootPid);
        while (!stack.isEmpty()) {
            java.util.List<Integer> children = childrenByParent.get(stack.pop());
            if (children == null) continue;
            for (int child : children) {
                descendants.add(child);
                stack.push(child);
            }
        }
        return descendants;
    }

    // ---------------------------------------------------------------------
    // Serialization gate (shared by every executor on the same $PREFIX)
    // ---------------------------------------------------------------------

    /**
     * Serializes executions: package operations (pkg/dpkg/npm) corrupt or
     * lock each other out when two trees run at once, so Baby runs execute
     * strictly one at a time, in SUBMISSION order (a ticket is taken in
     * {@code executeAsync}, on the caller's thread, so thread-pool start order
     * cannot reorder the queue). The gate is shared per prefix directory, so a
     * second executor instance (for example the onboarding one) queues behind
     * the app's runs instead of racing them.
     */
    private static final class Gate {
        private final Object monitor = new Object();
        private long nextTicket = 0;
        /** The ticket that may run now. */
        private long serving = 0;
        /** Tickets whose owner gave up (cancelled while queued) before their turn. */
        private final java.util.Set<Long> abandoned = new java.util.HashSet<>();
        /** Runs submitted through executeAsync and not yet finished. */
        final AtomicInteger pending = new AtomicInteger();

        long take() {
            synchronized (monitor) {
                return nextTicket++;
            }
        }

        /**
         * Waits for this ticket's turn. Returns false when the run was
         * cancelled while waiting (the caller must still call {@link #done}).
         */
        boolean await(long ticket, @NonNull ExecutionHandle handle) throws InterruptedException {
            synchronized (monitor) {
                while (serving != ticket) {
                    // Poll: a cancel pressed while queued behind a long run
                    // must take effect promptly, not when the run ahead ends.
                    if (handle.isCancelled()) return false;
                    monitor.wait(100);
                }
                return true;
            }
        }

        /** Gives the turn back (finished) or forgets the ticket (never ran). Idempotent per ticket. */
        void done(long ticket) {
            synchronized (monitor) {
                if (ticket == serving) {
                    serving++;
                    while (abandoned.remove(serving)) serving++;
                    monitor.notifyAll();
                } else if (ticket > serving) {
                    abandoned.add(ticket);
                }
            }
        }

        boolean busy() {
            synchronized (monitor) {
                return serving < nextTicket;
            }
        }
    }

    private static final ConcurrentHashMap<String, Gate> GATES = new ConcurrentHashMap<>();

    @Nullable
    private static volatile Context appContext;

    /**
     * Gives the executor an application context so runs get the same
     * environment variables as the terminal ({@code TermuxShellEnvironment}).
     * Optional: without it the executor builds a minimal environment itself.
     */
    static void attachApplicationContext(@Nullable Context context) {
        appContext = context != null ? context.getApplicationContext() : null;
    }

    private final ExecutorService executor;
    private final Handler mainHandler;
    private final File prefixDir;
    private final File homeDir;
    private final Gate gate;

    public BabyCommandExecutor() {
        this(
            Executors.newCachedThreadPool(),
            new Handler(Looper.getMainLooper()),
            TermuxConstants.TERMUX_PREFIX_DIR,
            TermuxConstants.TERMUX_HOME_DIR
        );
    }

    /**
     * Package-private constructor for custom paths or testing.
     */
    BabyCommandExecutor(
        @NonNull ExecutorService executor,
        @Nullable Handler mainHandler,
        @NonNull File prefixDir,
        @NonNull File homeDir
    ) {
        this.executor = executor;
        this.mainHandler = mainHandler;
        this.prefixDir = prefixDir;
        this.homeDir = homeDir;
        String key = prefixDir.getAbsolutePath();
        Gate existing = GATES.get(key);
        if (existing == null) {
            Gate created = new Gate();
            existing = GATES.putIfAbsent(key, created);
            if (existing == null) existing = created;
        }
        this.gate = existing;
    }

    /** Number of runs submitted and not yet finished (running + waiting). */
    public int getPendingRunCount() {
        return gate.pending.get();
    }

    /** True when a run submitted now would have to wait for another one. */
    public boolean isBusy() {
        return gate.pending.get() > 0 || gate.busy();
    }

    /** True when {@code command}, submitted now, would have to wait. */
    boolean wouldWait(@NonNull String command) {
        return !BabyInterruptedRunStore.runsBesideQueue(command) && isBusy();
    }

    /** Ticket of a run that does not take part in the queue. */
    private static final long NO_TICKET = -1;

    private long takeTicket(@NonNull String command) {
        return BabyInterruptedRunStore.runsBesideQueue(command) ? NO_TICKET : gate.take();
    }

    /**
     * Returns true if Termux bootstrap shell ($PREFIX/bin/sh) is present and executable.
     */
    public boolean isBootstrapReady() {
        File sh = new File(new File(prefixDir, "bin"), "sh");
        return sh.exists() && sh.canExecute();
    }

    /** True while the $PREFIX directory itself still exists on disk. */
    public boolean isPrefixPresent() {
        return prefixDir.isDirectory();
    }

    /**
     * Returns true if a binary (e.g., "python3", "git", "nano", "tree") is installed in $PREFIX/bin.
     */
    public boolean isBinaryInstalled(@NonNull String binaryName) {
        if (binaryName.isEmpty() || binaryName.contains("/") || binaryName.contains("..")) {
            return false;
        }
        File bin = new File(new File(prefixDir, "bin"), binaryName);
        return bin.exists() && bin.canExecute();
    }

    /**
     * Runs a shell command asynchronously with the given timeout. The
     * callback's {@code onComplete} is ALWAYS delivered exactly once, even if
     * the worker throws or the executor has been shut down.
     */
    @NonNull
    public ExecutionHandle executeAsync(
        @NonNull String command,
        int timeoutSeconds,
        @NonNull Callback callback
    ) {
        final ExecutionHandle handle = new ExecutionHandle();
        final int effectiveTimeout = timeoutSeconds > 0 ? timeoutSeconds : DEFAULT_TIMEOUT_SECONDS;

        final long ticket = takeTicket(command);
        final boolean queued = ticket != NO_TICKET;
        if (queued) gate.pending.incrementAndGet();
        try {
            executor.execute(() -> {
                ExecutionResult result;
                try {
                    result = executeTicketed(command, effectiveTimeout, handle, callback, ticket);
                } catch (Throwable t) {
                    logError("executeBlocking failed", t);
                    result = failedResult(command, t, 0, "", "");
                } finally {
                    if (queued) gate.pending.decrementAndGet();
                }
                deliverComplete(callback, result);
            });
        } catch (Throwable rejected) {
            // Executor shut down (or out of threads): never leave the caller
            // waiting for a completion that cannot come.
            if (queued) {
                gate.pending.decrementAndGet();
                gate.done(ticket);
            }
            logError("executeAsync rejected", rejected);
            deliverComplete(callback, failedResult(command, rejected, 0, "", ""));
        }

        return handle;
    }

    private void deliverComplete(@NonNull Callback callback, @NonNull ExecutionResult result) {
        dispatchToMain(() -> {
            try {
                callback.onComplete(result);
            } catch (Throwable t) {
                logError("onComplete listener failed", t);
            }
        });
    }

    @NonNull
    static ExecutionResult failedResult(
        @NonNull String command,
        @NonNull Throwable t,
        long durationMs,
        @NonNull String stdout,
        @NonNull String stderr
    ) {
        String detail = t.getMessage() != null ? t.getMessage() : t.getClass().getSimpleName();
        String message = "Could not run the command: " + detail;
        return new ExecutionResult(
            command, 1, stdout,
            stderr.isEmpty() ? message : stderr + "\n" + message,
            false, false, false, durationMs
        );
    }

    /**
     * Runs a shell command synchronously. Intended for background threads or unit tests.
     */
    @NonNull
    public ExecutionResult executeBlocking(
        @NonNull String command,
        int timeoutSeconds,
        @NonNull ExecutionHandle handle,
        @Nullable Callback liveCallback
    ) {
        return executeTicketed(command, timeoutSeconds, handle, liveCallback, takeTicket(command));
    }

    /** Waits for {@code ticket}'s turn, runs, and always hands the turn back. */
    @NonNull
    private ExecutionResult executeTicketed(
        @NonNull String command,
        int timeoutSeconds,
        @NonNull ExecutionHandle handle,
        @Nullable Callback liveCallback,
        long ticket
    ) {
        long queueStartMs = System.currentTimeMillis();
        try {
            if (ticket != NO_TICKET && !gate.await(ticket, handle)) {
                return new ExecutionResult(
                    command, 130, "", "", false, true, false,
                    System.currentTimeMillis() - queueStartMs
                );
            }
            return executeBlockingLocked(command, timeoutSeconds, handle, liveCallback);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new ExecutionResult(
                command, 130, "", "", false, true, false,
                System.currentTimeMillis() - queueStartMs
            );
        } catch (Throwable t) {
            logError("executeBlockingLocked failed", t);
            return failedResult(command, t, System.currentTimeMillis() - queueStartMs, "", "");
        } finally {
            if (ticket != NO_TICKET) gate.done(ticket);
        }
    }

    @NonNull
    private ExecutionResult executeBlockingLocked(
        @NonNull String command,
        int timeoutSeconds,
        @NonNull ExecutionHandle handle,
        @Nullable Callback liveCallback
    ) {
        long startMs = System.currentTimeMillis();

        if (handle.isCancelled()) {
            // Cancelled while queued (or before we even got here): never
            // start the process at all.
            return new ExecutionResult(
                command, 130, "", "", false, true, false,
                System.currentTimeMillis() - startMs
            );
        }

        File binDir = new File(prefixDir, "bin");
        File termuxSh = new File(binDir, "sh");
        File shellFile = termuxSh;
        if (!shellFile.exists() || !shellFile.canExecute()) {
            // Fallback to /system/bin/sh only if not on Android Termux prefix (or report bootstrap missing)
            File systemSh = new File("/system/bin/sh");
            if (prefixDir.getAbsolutePath().startsWith("/data/data/")) {
                return new ExecutionResult(
                    command,
                    127,
                    "",
                    "Termux environment is still setting up.",
                    false,
                    false,
                    true,
                    System.currentTimeMillis() - startMs
                );
            } else if (systemSh.exists() && systemSh.canExecute()) {
                shellFile = systemSh;
            } else {
                shellFile = new File("/bin/sh");
            }
        }

        // The run now owns the executor: leave the "waiting" state.
        if (liveCallback != null) {
            final Callback started = liveCallback;
            dispatchToMain(() -> {
                try {
                    started.onStarted();
                } catch (Throwable t) {
                    logError("onStarted listener failed", t);
                }
            });
        }

        if (!homeDir.exists()) {
            //noinspection ResultOfMethodCallIgnored
            homeDir.mkdirs();
        }
        File tmpDir = new File(prefixDir, "tmp");
        if (prefixDir.exists() && !tmpDir.exists()) {
            //noinspection ResultOfMethodCallIgnored
            tmpDir.mkdirs();
        }

        File runDir = runStateDir(tmpDir);
        deleteStalePidFiles(runDir);
        File pidFile = newPidFile(runDir);
        handle.attachPidFile(pidFile);
        final String runToken = Long.toString(System.nanoTime()) + "-" + RUN_COUNTER.incrementAndGet();
        final BabyProcessTree tree = new BabyProcessTree(runToken);
        // "exec </dev/null": belt and braces with the closed stdin pipe, so
        // a prompt (dpkg conffile question, "Ok to proceed?") reads EOF
        // instead of blocking until the timeout.
        String shellCommand = "exec </dev/null; " + command;
        if (pidFile != null) {
            // Record the shell pid before the user command. Used only when
            // the platform hides the Process pid. 2>/dev/null: a full disk
            // must not put a shell error into the user's result.
            shellCommand = "echo $$ > "
                + BabyActionCatalog.shellQuote(pidFile.getAbsolutePath())
                + " 2>/dev/null; " + shellCommand;
        }
        ProcessBuilder pb = new ProcessBuilder(shellFile.getAbsolutePath(), "-c", shellCommand);
        if (homeDir.exists() && homeDir.isDirectory()) {
            pb.directory(homeDir);
        }
        configureEnvironment(pb.environment(), binDir, tmpDir, runDir, runToken);

        BabyOutputBuffer stdoutBuffer = new BabyOutputBuffer();
        BabyOutputBuffer stderrBuffer = new BabyOutputBuffer();
        OutputDispatcher dispatcher = liveCallback != null ? new OutputDispatcher(liveCallback) : null;

        Process process = null;
        try {
            process = pb.start();
            handle.attachProcess(process);
            // Remember the root pid NOW: the pid file can vanish (tmp wipe)
            // and a dead root cannot be looked up later.
            handle.cacheRootPid(pidOf(process));
            tree.refresh(handle.getCachedRootPid(), true, false);
            // No input will ever come: EOF for anything that reads stdin.
            closeQuietly(process.getOutputStream());

            final Process runningProcess = process;
            Thread stdoutReader = new Thread(() -> readStream(
                runningProcess.getInputStream(), stdoutBuffer, dispatcher
            ), "baby-cmd-stdout");
            Thread stderrReader = new Thread(() -> readStream(
                runningProcess.getErrorStream(), stderrBuffer, dispatcher
            ), "baby-cmd-stderr");
            // Daemon: a reader stuck on a pipe a grandchild keeps open must
            // never be able to hold the app (or the test JVM) alive.
            stdoutReader.setDaemon(true);
            stderrReader.setDaemon(true);
            stdoutReader.start();
            stderrReader.start();

            boolean finished = waitForProcess(process, timeoutSeconds, handle, tree, pidFile);
            if (!finished) {
                // Cancelled or timed out: stop the whole tree gently (apt and
                // dpkg get a chance to finish their step), then reap the
                // readers with bounded joins.
                boolean cancelled = handle.isCancelled();
                long grace = BabyInterruptedRunStore.isPackageCommand(command)
                    ? STOP_GRACE_PACKAGE_MS : STOP_GRACE_OTHER_MS;
                stopProcessTree(process, pidFile, grace, tree, handle.getCachedRootPid());
                joinReaders(process, stdoutReader, stderrReader);
                return new ExecutionResult(
                    command,
                    cancelled ? 130 : 124,
                    snapshot(stdoutBuffer),
                    snapshot(stderrBuffer),
                    !cancelled,
                    cancelled,
                    false,
                    System.currentTimeMillis() - startMs
                );
            }

            joinReaders(process, stdoutReader, stderrReader);
            int exitCode = process.exitValue();
            // The process really finished by itself: report what happened,
            // even if Cancel was tapped at the same instant.
            return new ExecutionResult(
                command,
                exitCode,
                snapshot(stdoutBuffer),
                snapshot(stderrBuffer),
                false,
                false,
                false,
                System.currentTimeMillis() - startMs
            );
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            if (process != null) {
                destroyProcessTree(process, pidFile, tree, handle.getCachedRootPid());
            }
            return new ExecutionResult(
                command,
                130,
                snapshot(stdoutBuffer),
                snapshot(stderrBuffer),
                false,
                true,
                false,
                System.currentTimeMillis() - startMs
            );
        } catch (Throwable t) {
            // IOException from start() (ENOSPC, EACCES), SecurityException,
            // LinkageError, OutOfMemoryError…: always a terminal result.
            logError("command execution failed", t);
            if (process != null) {
                destroyProcessTree(process, pidFile, tree, handle.getCachedRootPid());
            }
            return failedResult(
                command, t, System.currentTimeMillis() - startMs,
                snapshot(stdoutBuffer), snapshot(stderrBuffer));
        } finally {
            // Always flush-then-finish before the result is posted, on every
            // path, so no output chunk can arrive after onComplete.
            if (dispatcher != null) dispatcher.finish();
            if (pidFile != null) {
                //noinspection ResultOfMethodCallIgnored
                pidFile.delete();
            }
        }
    }

    /**
     * Environment for Baby runs: the terminal's own environment when
     * available, plus non-interactive package-manager defaults so a prompt
     * can never block an install.
     */
    private void configureEnvironment(
        @NonNull Map<String, String> env,
        @NonNull File binDir,
        @NonNull File tmpDir,
        @NonNull File runDir,
        @NonNull String runToken
    ) {
        Context context = appContext;
        if (context != null) {
            try {
                Map<String, String> termuxEnv =
                    new com.termux.shared.termux.shell.command.environment
                        .TermuxShellEnvironment().getEnvironment(context, false);
                if (termuxEnv != null) {
                    for (Map.Entry<String, String> entry : termuxEnv.entrySet()) {
                        if (entry.getKey() != null && entry.getValue() != null) {
                            env.put(entry.getKey(), entry.getValue());
                        }
                    }
                }
            } catch (Throwable t) {
                logError("TermuxShellEnvironment unavailable, using minimal environment", t);
            }
        }
        env.put("PREFIX", prefixDir.getAbsolutePath());
        env.put("HOME", homeDir.getAbsolutePath());
        env.put("TMPDIR", tmpDir.getAbsolutePath());
        env.put("PATH", binDir.getAbsolutePath() + ":/system/bin:/system/xbin");
        env.put("LANG", "en_US.UTF-8");
        // No terminal is attached: "dumb" keeps progress bars and colour
        // codes out of the captured log.
        env.put("TERM", "dumb");
        File termuxExec = new File(new File(prefixDir, "lib"), "libtermux-exec.so");
        if (termuxExec.isFile()) {
            // Makes #!/usr/bin/env and #!/bin/sh shebangs resolve.
            env.put("LD_PRELOAD", termuxExec.getAbsolutePath());
        }
        // Never block on a question nobody can answer.
        env.put("DEBIAN_FRONTEND", "noninteractive");
        env.put("APT_LISTCHANGES_FRONTEND", "none");
        env.put("npm_config_yes", "true");
        env.put("npm_config_update_notifier", "false");
        // Inherited by every descendant: lets teardown find orphans that were
        // re-parented away from the process tree (see BabyProcessTree).
        env.put(BabyProcessTree.ENV_KEY, runToken);
        File aptConf = writeAptConfig(runDir);
        if (aptConf != null) {
            env.put("APT_CONFIG", aptConf.getAbsolutePath());
        }
    }

    /**
     * How long apt waits for the dpkg/apt lock before failing with
     * "Could not get lock". A Pro-terminal {@code pkg} (which Baby cannot
     * serialize) or a lingering process may hold it for a short while; waiting
     * is far kinder than failing at once. apt 1.9.11+ (Termux ships 2.x).
     */
    static final int APT_LOCK_TIMEOUT_SECONDS = 120;

    /** Content of the generated {@code APT_CONFIG} file. */
    @NonNull
    static String aptConfigContents() {
        return "Dpkg::Options:: \"--force-confdef\";\n"
            + "Dpkg::Options:: \"--force-confold\";\n"
            + "DPkg::Lock::Timeout \"" + APT_LOCK_TIMEOUT_SECONDS + "\";\n";
    }

    /**
     * dpkg conffile policy: keep the user's modified config files and never
     * ask, and wait for the package lock instead of failing. apt reads the
     * APT_CONFIG file first and then its normal configuration, so this only
     * adds options. (A bare {@code dpkg} never reads it: the repair command
     * passes the conffile flags explicitly.)
     */
    @Nullable
    private static File writeAptConfig(@NonNull File runDir) {
        if (!runDir.isDirectory()) return null;
        File conf = new File(runDir, "baby-apt.conf");
        try (java.io.FileOutputStream out = new java.io.FileOutputStream(conf)) {
            out.write(aptConfigContents().getBytes(StandardCharsets.UTF_8));
            return conf;
        } catch (Throwable t) {
            logError("could not write apt config", t);
            return null;
        }
    }

    /**
     * Waits for the output readers with bounded joins. Normally they exit
     * at EOF once the process dies; a grandchild that inherited the pipes
     * keeps them open forever, so after a short grace period the streams
     * are closed from this side to wake the readers up. Any reader still
     * stuck after that is a daemon thread and is left behind deliberately
     * rather than blocking the result.
     */
    private static void joinReaders(
        @NonNull Process process,
        @NonNull Thread stdoutReader,
        @NonNull Thread stderrReader
    ) {
        try {
            stdoutReader.join(1000);
            stderrReader.join(1000);
            if (stdoutReader.isAlive() || stderrReader.isAlive()) {
                closeQuietly(process.getInputStream());
                closeQuietly(process.getErrorStream());
                stdoutReader.join(250);
                stderrReader.join(250);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /** Thread-safe snapshot: reader threads may still be appending. */
    @NonNull
    private static String snapshot(@NonNull BabyOutputBuffer buffer) {
        return buffer.toString().trim();
    }

    private static void closeQuietly(@Nullable java.io.Closeable closeable) {
        if (closeable == null) return;
        try {
            closeable.close();
        } catch (Throwable ignored) {
        }
    }

    /** Delivers at most one bounded live update per interval to the UI. */
    private final class OutputDispatcher {
        private static final long FLUSH_DELAY_MS = 120;
        private static final int MAX_PENDING_CHARS = 8192;

        private final Callback callback;
        private final StringBuilder pending = new StringBuilder();
        private final Runnable flushPending = this::flush;
        private boolean flushScheduled;
        private boolean finished;

        OutputDispatcher(@NonNull Callback callback) {
            this.callback = callback;
        }

        void offer(@NonNull String text) {
            if (text.isEmpty()) return;
            if (mainHandler == null) {
                synchronized (this) {
                    if (finished) return;
                }
                deliver(text);
                return;
            }
            synchronized (this) {
                if (finished) return;
                pending.append(text);
                int excess = pending.length() - MAX_PENDING_CHARS;
                if (excess > 0) trimFront(excess);
                if (!flushScheduled) {
                    flushScheduled = true;
                    mainHandler.postDelayed(flushPending, FLUSH_DELAY_MS);
                }
            }
        }

        /** Drops old live text at a line boundary (never inside a surrogate pair). */
        private void trimFront(int excess) {
            int newline = pending.indexOf("\n", excess);
            int cut = newline >= 0 ? newline + 1 : excess;
            if (cut < pending.length() && Character.isLowSurrogate(pending.charAt(cut))) cut++;
            pending.delete(0, Math.min(cut, pending.length()));
        }

        synchronized void finish() {
            finished = true;
            if (mainHandler != null) {
                mainHandler.removeCallbacks(flushPending);
                mainHandler.post(flushPending);
            }
        }

        private void flush() {
            String batch;
            synchronized (this) {
                if (pending.length() == 0) {
                    flushScheduled = false;
                    return;
                }
                batch = pending.toString();
                pending.setLength(0);
                flushScheduled = false;
            }
            deliver(batch);
        }

        private void deliver(@NonNull String text) {
            try {
                callback.onOutputChunk(text);
            } catch (Throwable t) {
                logError("onOutputChunk listener failed", t);
            }
        }
    }

    /**
     * API 21-compatible waitFor with timeout and cancellation polling. While
     * the run is alive it also (about once a second) remembers the process
     * tree, so processes that later get re-parented to init stay addressable.
     */
    private boolean waitForProcess(
        @NonNull Process process,
        int timeoutSeconds,
        @NonNull ExecutionHandle handle,
        @NonNull BabyProcessTree tree,
        @Nullable File pidFile
    ) throws InterruptedException {
        long deadlineNanos = System.nanoTime() + TimeUnit.SECONDS.toNanos(timeoutSeconds);
        long nextSnapshotNanos = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(300);
        while (true) {
            if (!isProcessRunning(process)) {
                return true;
            }
            if (handle.isCancelled()) {
                return false;
            }
            long now = System.nanoTime();
            if (now >= deadlineNanos) {
                return false;
            }
            if (now >= nextSnapshotNanos) {
                nextSnapshotNanos = now + TimeUnit.SECONDS.toNanos(1);
                try {
                    if (handle.getCachedRootPid() <= 1) {
                        // The Process pid is hidden on some devices: pick it up
                        // from the pid file once the shell has written it.
                        handle.cacheRootPid(readPidFile(pidFile));
                    }
                    tree.refresh(handle.getCachedRootPid(), true, false);
                } catch (Throwable ignored) {
                }
            }
            Thread.sleep(50);
        }
    }

    /**
     * Reads one stream to EOF: ANSI is stripped as the bytes arrive (escape
     * sequences split across reads are handled), then the clean text goes
     * to the bounded head+tail buffer and to the live-output dispatcher.
     */
    private void readStream(
        @NonNull java.io.InputStream stream,
        @NonNull BabyOutputBuffer out,
        @Nullable OutputDispatcher dispatcher
    ) {
        BabyAnsiStreamFilter filter = new BabyAnsiStreamFilter();
        try (BufferedReader reader = new BufferedReader(
            new InputStreamReader(stream, StandardCharsets.UTF_8)
        )) {
            char[] buffer = new char[4096];
            int count;
            while ((count = reader.read(buffer)) != -1) {
                String text = filter.filter(buffer, 0, count);
                if (text.isEmpty()) continue;
                out.append(text);
                if (dispatcher != null) dispatcher.offer(text);
            }
        } catch (IOException ignored) {
            // Stream closed on process termination/cancellation.
        } catch (Throwable t) {
            logError("output reader failed", t);
        }
    }

    private void dispatchToMain(@NonNull Runnable runnable) {
        if (mainHandler != null) {
            if (!mainHandler.post(runnable)) {
                // Looper is quitting: still deliver, never drop a completion.
                runnable.run();
            }
        } else {
            runnable.run();
        }
    }

    public void shutdown() {
        executor.shutdownNow();
    }
}
