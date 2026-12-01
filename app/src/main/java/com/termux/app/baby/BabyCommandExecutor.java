package com.termux.app.baby;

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
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.ReentrantLock;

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
    private static final int MAX_OUTPUT_CHARS = 65536;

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
    }

    /**
     * Handle returned from {@link #executeAsync} allowing safe cancellation.
     */
    public static final class ExecutionHandle {
        private final AtomicBoolean cancelled = new AtomicBoolean(false);
        private volatile Process process;
        private volatile File pidFile;

        void attachPidFile(@Nullable File pidFile) {
            this.pidFile = pidFile;
        }

        void attachProcess(@NonNull Process process) {
            this.process = process;
            if (cancelled.get()) {
                destroyProcessTree(process, pidFile);
            }
        }

        public boolean isCancelled() {
            return cancelled.get();
        }

        public void cancel() {
            if (cancelled.compareAndSet(false, true)) {
                Process p = this.process;
                if (p != null) {
                    destroyProcessTree(p, pidFile);
                }
            }
        }
    }

    /**
     * Kills a process and its whole descendant tree. Killing only the
     * {@code sh -c} wrapper leaves children (pkg, npm, node…) alive: they keep
     * the dpkg/apt lock, so the next install fails, and they keep the output
     * pipes open, so the reader threads block forever. Descendants are found
     * by scanning /proc (same-UID children are readable) and SIGKILLed first,
     * then the wrapper itself is destroyed.
     */
    static void destroyProcessTree(@NonNull Process process) {
        destroyProcessTree(process, null);
    }

    /**
     * @param pidFile written by the shell with {@code echo $$} before the
     * user command. Used when the platform hides {@link Process}'s pid.
     */
    static void destroyProcessTree(@NonNull Process process, @Nullable File pidFile) {
        try {
            int pid = rootPid(process, pidFile);
            if (pid > 0) {
                // Several scan rounds: a child can fork a new process while
                // the first sweep is running, and a single /proc snapshot
                // would miss (and leave behind) that late descendant.
                java.util.Set<Integer> killed = new java.util.HashSet<>();
                for (int round = 0; round < 3; round++) {
                    boolean foundNew = false;
                    for (int descendant : collectDescendantPids(pid)) {
                        if (killed.add(descendant)) {
                            foundNew = true;
                            sigkill(descendant);
                        }
                    }
                    if (!foundNew) break;
                    try {
                        Thread.sleep(30);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        break;
                    }
                }
                sigkill(pid);
            }
        } catch (Exception ignored) {
        }
        try {
            process.destroyForcibly();
        } catch (Exception ignored) {
        }
        // Briefly wait for the root to actually die: destroy() alone is
        // only a signal, and an unreaped root lingers as a zombie still
        // holding the output pipes.
        long deadlineMs = System.currentTimeMillis() + 300;
        while (System.currentTimeMillis() < deadlineMs) {
            try {
                process.exitValue();
                break;
            } catch (IllegalThreadStateException stillRunning) {
                try {
                    Thread.sleep(20);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
        }
    }

    /**
     * Pid of the shell we started. The public {@code pid()} method is tried
     * first (no hidden API). The private field is the older Android path.
     * The pid file covers devices that block both.
     */
    static int rootPid(@NonNull Process process, @Nullable File pidFile) {
        int fromFile = readPidFile(pidFile);
        if (fromFile > 1) return fromFile;
        int fromApi = pidOf(process);
        return fromApi > 1 ? fromApi : -1;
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
        } catch (Exception e) {
            return -1;
        }
    }

    private static int pidOf(@NonNull Process process) {
        try {
            Method pidMethod = process.getClass().getMethod("pid");
            Object value = pidMethod.invoke(process);
            if (value instanceof Number) {
                long pid = ((Number) value).longValue();
                if (pid > 1 && pid <= Integer.MAX_VALUE) return (int) pid;
            }
        } catch (Exception ignored) {
        }
        try {
            java.lang.reflect.Field pidField = process.getClass().getDeclaredField("pid");
            pidField.setAccessible(true);
            int pid = pidField.getInt(process);
            if (pid > 1) return pid;
        } catch (Exception ignored) {
        }
        return -1;
    }

    /** SIGKILL one pid. {@code kill} covers JVM tests where the Android call is a stub. */
    private static void sigkill(int pid) {
        if (pid <= 1) return;
        try {
            android.os.Process.sendSignal(pid, 9);
        } catch (Throwable ignored) {
        }
        try {
            Process killer = new ProcessBuilder("kill", "-9", Integer.toString(pid)).start();
            killer.waitFor(1, TimeUnit.SECONDS);
        } catch (Exception ignored) {
        }
    }

    @Nullable
    private static File newPidFile(@NonNull File tmpDir) {
        if (!tmpDir.isDirectory() && !tmpDir.mkdirs()) return null;
        return new File(tmpDir, "baby-cmd-" + System.nanoTime() + ".pid");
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
                childrenByParent.computeIfAbsent(ppid, k -> new ArrayList<>()).add(pid);
            } catch (Exception ignored) {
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

    private final ExecutorService executor;
    private final Handler mainHandler;
    private final File prefixDir;
    private final File homeDir;

    /**
     * Serializes executions: package operations (pkg/dpkg/npm) corrupt or
     * lock each other out when two trees run at once, so Baby runs execute
     * strictly one at a time, in submission order. A queued run's timeout
     * clock only starts once it actually begins.
     */
    private final ReentrantLock executionLock = new ReentrantLock(true);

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
     * Runs a shell command asynchronously with the given timeout.
     */
    @NonNull
    public ExecutionHandle executeAsync(
        @NonNull String command,
        int timeoutSeconds,
        @NonNull Callback callback
    ) {
        final ExecutionHandle handle = new ExecutionHandle();
        final int effectiveTimeout = timeoutSeconds > 0 ? timeoutSeconds : DEFAULT_TIMEOUT_SECONDS;

        executor.execute(() -> {
            ExecutionResult result = executeBlocking(command, effectiveTimeout, handle, callback);
            dispatchToMain(() -> callback.onComplete(result));
        });

        return handle;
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
        long queueStartMs = System.currentTimeMillis();
        try {
            // Poll for the lock instead of one interruptible wait: a cancel
            // pressed while queued behind a long run (e.g. an install) must
            // take effect promptly, not when the run ahead finishes.
            while (!executionLock.tryLock(100, TimeUnit.MILLISECONDS)) {
                if (handle.isCancelled()) {
                    return new ExecutionResult(
                        command, 130, "", "", false, true, false,
                        System.currentTimeMillis() - queueStartMs
                    );
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new ExecutionResult(
                command, 130, "", "", false, true, false,
                System.currentTimeMillis() - queueStartMs
            );
        }
        try {
            return executeBlockingLocked(command, timeoutSeconds, handle, liveCallback);
        } finally {
            executionLock.unlock();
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

        if (!homeDir.exists()) {
            //noinspection ResultOfMethodCallIgnored
            homeDir.mkdirs();
        }
        File tmpDir = new File(prefixDir, "tmp");
        if (prefixDir.exists() && !tmpDir.exists()) {
            //noinspection ResultOfMethodCallIgnored
            tmpDir.mkdirs();
        }

        File pidFile = newPidFile(tmpDir);
        handle.attachPidFile(pidFile);
        String shellCommand = command;
        if (pidFile != null) {
            // Record the shell pid before the user command. Cancel can then
            // find children even when Process hides its pid.
            shellCommand = "echo $$ > "
                + BabyActionCatalog.shellQuote(pidFile.getAbsolutePath())
                + "; " + command;
        }
        ProcessBuilder pb = new ProcessBuilder(shellFile.getAbsolutePath(), "-c", shellCommand);
        if (homeDir.exists() && homeDir.isDirectory()) {
            pb.directory(homeDir);
        }

        Map<String, String> env = pb.environment();
        env.put("PREFIX", prefixDir.getAbsolutePath());
        env.put("HOME", homeDir.getAbsolutePath());
        env.put("TMPDIR", tmpDir.getAbsolutePath());
        env.put("PATH", binDir.getAbsolutePath() + ":/system/bin:/system/xbin");
        env.put("LANG", "en_US.UTF-8");
        env.put("TERM", "xterm-256color");

        StringBuilder stdoutBuilder = new StringBuilder();
        StringBuilder stderrBuilder = new StringBuilder();
        OutputDispatcher dispatcher = liveCallback != null ? new OutputDispatcher(liveCallback) : null;

        Process process = null;
        try {
            process = pb.start();
            handle.attachProcess(process);

            final Process runningProcess = process;
            Thread stdoutReader = new Thread(() -> readStream(
                runningProcess.getInputStream(), stdoutBuilder, dispatcher
            ), "baby-cmd-stdout");
            Thread stderrReader = new Thread(() -> readStream(
                runningProcess.getErrorStream(), stderrBuilder, dispatcher
            ), "baby-cmd-stderr");
            // Daemon: a reader stuck on a pipe a grandchild keeps open must
            // never be able to hold the app (or the test JVM) alive.
            stdoutReader.setDaemon(true);
            stderrReader.setDaemon(true);
            stdoutReader.start();
            stderrReader.start();

            boolean finished = waitForProcess(process, timeoutSeconds, handle);
            if (!finished) {
                // Cancelled or timed out: kill the whole tree, then reap
                // the readers with bounded joins.
                destroyProcessTree(process, pidFile);
                joinReaders(process, stdoutReader, stderrReader);
                if (dispatcher != null) dispatcher.finish();
                return new ExecutionResult(
                    command,
                    handle.isCancelled() ? 130 : 124,
                    snapshot(stdoutBuilder),
                    snapshot(stderrBuilder),
                    !handle.isCancelled(),
                    handle.isCancelled(),
                    false,
                    System.currentTimeMillis() - startMs
                );
            }

            joinReaders(process, stdoutReader, stderrReader);
            if (dispatcher != null) dispatcher.finish();
            int exitCode = process.exitValue();
            return new ExecutionResult(
                command,
                exitCode,
                snapshot(stdoutBuilder),
                snapshot(stderrBuilder),
                false,
                handle.isCancelled(),
                false,
                System.currentTimeMillis() - startMs
            );
        } catch (IOException e) {
            return new ExecutionResult(
                command,
                1,
                snapshot(stdoutBuilder),
                e.getMessage() != null ? e.getMessage() : "IO error",
                false,
                handle.isCancelled(),
                false,
                System.currentTimeMillis() - startMs
            );
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            if (process != null) {
                destroyProcessTree(process, pidFile);
            }
            return new ExecutionResult(
                command,
                130,
                snapshot(stdoutBuilder),
                snapshot(stderrBuilder),
                false,
                true,
                false,
                System.currentTimeMillis() - startMs
            );
        } finally {
            if (pidFile != null) {
                //noinspection ResultOfMethodCallIgnored
                pidFile.delete();
            }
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
    private static String snapshot(@NonNull StringBuilder builder) {
        synchronized (builder) {
            return builder.toString().trim();
        }
    }

    private static void closeQuietly(@Nullable java.io.Closeable closeable) {
        if (closeable == null) return;
        try {
            closeable.close();
        } catch (IOException ignored) {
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

        synchronized void offer(char[] buffer, int count) {
            if (finished) return;
            if (mainHandler == null) {
                callback.onOutputChunk(new String(buffer, 0, count));
                return;
            }
            int excess = pending.length() + count - MAX_PENDING_CHARS;
            if (excess > 0) pending.delete(0, excess);
            pending.append(buffer, 0, count);
            if (!flushScheduled) {
                flushScheduled = true;
                mainHandler.postDelayed(flushPending, FLUSH_DELAY_MS);
            }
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
            callback.onOutputChunk(BabyOutputFormatter.stripAnsi(batch));
        }
    }

    /**
     * API 21-compatible waitFor with timeout and cancellation polling.
     */
    private boolean waitForProcess(
        @NonNull Process process,
        int timeoutSeconds,
        @NonNull ExecutionHandle handle
    ) throws InterruptedException {
        long deadlineNanos = System.nanoTime() + TimeUnit.SECONDS.toNanos(timeoutSeconds);
        while (true) {
            try {
                process.exitValue();
                return true;
            } catch (IllegalThreadStateException stillRunning) {
                if (handle.isCancelled()) {
                    return false;
                }
                if (System.nanoTime() >= deadlineNanos) {
                    return false;
                }
                Thread.sleep(50);
            }
        }
    }

    private void readStream(
        @NonNull java.io.InputStream stream,
        @NonNull StringBuilder out,
        @Nullable OutputDispatcher dispatcher
    ) {
        try (BufferedReader reader = new BufferedReader(
            new InputStreamReader(stream, StandardCharsets.UTF_8)
        )) {
            char[] buffer = new char[4096];
            int count;
            while ((count = reader.read(buffer)) != -1) {
                synchronized (out) {
                    int remaining = MAX_OUTPUT_CHARS - out.length();
                    if (remaining > 0) out.append(buffer, 0, Math.min(remaining, count));
                }
                if (dispatcher != null) dispatcher.offer(buffer, count);
            }
        } catch (IOException ignored) {
            // Stream closed on process termination/cancellation.
        }
    }

    private void dispatchToMain(@NonNull Runnable runnable) {
        if (mainHandler != null) {
            mainHandler.post(runnable);
        } else {
            runnable.run();
        }
    }

    public void shutdown() {
        executor.shutdownNow();
    }
}
