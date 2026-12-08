package com.termux.app.baby;

import androidx.annotation.DrawableRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;

import com.termux.R;

import java.util.List;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * One background-capable Baby Mode run (a card action, a tool install, an agent
 * install). The session owns the execution and its output, independent of any
 * UI: the runner sheet is just a view onto a session, so closing the sheet no
 * longer kills the work — the session keeps running and can be re-opened from
 * the session bar. All callbacks arrive on the main thread (the executor
 * dispatches there), so listeners are always notified on the main thread.
 */
public final class BabyRunSession {

    public enum State {
        /**
         * Submitted while another Baby run was in flight: the command has
         * not started yet and its timeout clock is not running. Still an
         * active session ({@link #isRunning()} is true). Becomes RUNNING.
         */
        QUEUED,
        RUNNING,
        /**
         * Stop was requested and the process tree is being shut down
         * gracefully (SIGINT/SIGTERM, then SIGKILL after a grace period).
         * Still active; becomes CANCELLED (or a normal result if the
         * command finished by itself first).
         */
        STOPPING,
        SUCCESS,
        FAILED,
        CANCELLED
    }

    public interface Listener {
        void onOutputChanged(@NonNull BabyRunSession session);

        void onStateChanged(@NonNull BabyRunSession session);
    }

    public final long id;
    @NonNull
    public final String title;
    @DrawableRes
    public final int iconResId;
    @NonNull
    public final String command;
    @NonNull
    public final BabyAction.OutputFormat outputFormat;
    public final int timeoutSeconds;
    @Nullable
    public final String displayName;
    /**
     * Which home/catalog item started this run (a BabyAction id, a custom
     * command id, or an install id) — used to record learning progress
     * (run counts, last result) against that item. Null for ad-hoc runs.
     */
    @Nullable
    public final String sourceId;

    /**
     * What the UI shows as "the command": normally the executed command
     * itself, but for the Python calculator it is the teaching form
     * ({@code python3 -c 'print(式)'}) — the executed safe-evaluator script
     * is an implementation detail. Set by the controller at creation.
     */
    @NonNull
    public volatile String displayCommand;

    private final List<Listener> listeners = new CopyOnWriteArrayList<>();
    private final BabyOutputBuffer outputBuffer = new BabyOutputBuffer();

    // Volatile: callbacks are main-thread today only because the production
    // executor dispatches there; these fields must stay safe even if a
    // future executor delivers from a background thread.
    @NonNull
    private volatile State state = State.RUNNING;
    @Nullable
    private volatile String lastLine;
    @Nullable
    private volatile BabyCommandExecutor.ExecutionResult result;
    @Nullable
    private volatile BabyCommandExecutor.ExecutionHandle handle;
    private volatile boolean finishedSeen;
    private volatile boolean completionHandled;
    /** The run was stopped before start() was called. */
    private volatile boolean cancelRequested;
    /**
     * Set by BabyRunSessions once the "install in progress" marker was written
     * for THIS run (package commands only). The marker is only ended for runs
     * that began it.
     */
    volatile boolean markerBegun;
    /**
     * The user closed this run's chip while it was still active. It stays in
     * the registry (hidden) until it really finishes, so wake locks, the
     * interrupted-run marker and the queue keep seeing it.
     */
    private volatile boolean dismissed;
    private volatile int outputRevision;
    private final Queue<Runnable> finishCallbacks = new ConcurrentLinkedQueue<>();
    /** Back-reference used to name the run this one is waiting for. */
    @Nullable
    volatile BabyRunSessionRegistry registry;
    /** Re-entry guard: a session executes at most once. */
    private final AtomicBoolean started = new AtomicBoolean(false);

    BabyRunSession(
        long id,
        @NonNull String title,
        @DrawableRes int iconResId,
        @NonNull String command,
        @NonNull BabyAction.OutputFormat outputFormat,
        int timeoutSeconds,
        @Nullable String displayName,
        @Nullable String sourceId
    ) {
        this.id = id;
        this.title = title;
        this.iconResId = iconResId;
        this.command = command;
        this.outputFormat = outputFormat;
        this.timeoutSeconds = timeoutSeconds;
        this.displayName = displayName;
        this.sourceId = sourceId;
        this.displayCommand = command;
    }

    public void addListener(@NonNull Listener listener) {
        if (!listeners.contains(listener)) {
            listeners.add(listener);
        }
    }

    public void removeListener(@NonNull Listener listener) {
        listeners.remove(listener);
    }

    @NonNull
    public State getState() {
        return state;
    }

    /** True while the session is active: queued, running or stopping. */
    public boolean isRunning() {
        State current = state;
        return current == State.RUNNING || current == State.QUEUED || current == State.STOPPING;
    }

    /** True from the moment {@link #start} was called (queued or executing). */
    boolean hasStarted() {
        return started.get();
    }

    public boolean isQueued() {
        return state == State.QUEUED;
    }

    /** True from the moment Stop was requested until the run is finished. */
    public boolean isStopping() {
        return state == State.STOPPING;
    }

    /**
     * Title of the run this one is waiting for, or null when it is not
     * queued (or the blocker is not known).
     */
    @Nullable
    public String getWaitingForTitle() {
        BabyRunSessionRegistry r = registry;
        if (r == null || state != State.QUEUED) return null;
        BabyRunSession blocker = r.findBlocker(this);
        return blocker != null ? blocker.title : null;
    }

    /** True once the run ended because it was stopped (by the user or on teardown). */
    public boolean isCancelled() {
        return state == State.CANCELLED;
    }

    /** True once the run reached a terminal state (success, failure or stopped). */
    public boolean isFinished() {
        return !isRunning();
    }

    /** Chip/session-bar caption for the current state, one per {@link State}. */
    @StringRes
    public int getStatusLabelRes() {
        switch (state) {
            case QUEUED:
                return R.string.baby_p1_status_queued;
            case STOPPING:
                return R.string.baby_p1_status_stopping;
            case SUCCESS:
                return R.string.baby_p1_status_done;
            case FAILED:
                return R.string.baby_p1_status_failed;
            case CANCELLED:
                return R.string.baby_p1_status_stopped;
            case RUNNING:
            default:
                return R.string.baby_p1_status_running;
        }
    }

    /** True after the user closed the chip of a still-active run (see registry). */
    public boolean isDismissed() {
        return dismissed;
    }

    void markDismissed() {
        dismissed = true;
    }

    /**
     * Changes whenever new output arrives. A view that already rendered
     * revision N and sees N again has nothing new to draw.
     */
    public int getOutputRevision() {
        return outputRevision;
    }

    /**
     * Only the last {@code maxChars} characters of the output (cut at a line
     * start when possible). Cheap alternative to {@link #getOutputText()} for
     * a live view that refreshes many times per second.
     */
    @NonNull
    public synchronized String getOutputTail(int maxChars) {
        String all = outputBuffer.toString();
        if (maxChars <= 0 || all.length() <= maxChars) return all;
        int cut = all.length() - maxChars;
        int newline = all.indexOf('\n', cut);
        if (newline >= 0 && newline + 1 < all.length()) cut = newline + 1;
        if (cut < all.length() && Character.isLowSurrogate(all.charAt(cut))) cut++;
        return all.substring(cut);
    }

    @Nullable
    public BabyCommandExecutor.ExecutionResult getResult() {
        return result;
    }

    @NonNull
    public synchronized String getOutputText() {
        return outputBuffer.toString();
    }

    @Nullable
    public synchronized String getLastLine() {
        return lastLine;
    }

    /** True once a finished session has been presented to the user. */
    public boolean isFinishedSeen() {
        return finishedSeen;
    }

    public void markFinishedSeen() {
        this.finishedSeen = true;
    }

    /** Bookkeeping guard so the controller reacts to completion exactly once. */
    public boolean isCompletionHandled() {
        return completionHandled;
    }

    public void markCompletionHandled() {
        this.completionHandled = true;
    }

    public void start(@NonNull BabyCommandExecutor executor) {
        // A second start() (double tap, rebind race) must not run the
        // command twice or overwrite the live handle.
        if (!started.compareAndSet(false, true)) return;
        // A run that has to wait for another one is shown as QUEUED, not as
        // "running": its timeout clock only starts when it really begins.
        boolean mustWait = executor.wouldWait(command);
        if (mustWait) {
            state = State.QUEUED;
        }
        // Always announce the start: observers (session bar, interrupted-run
        // marker) learn that this session is now live, queued or running.
        notifyStateChanged();
        try {
            handle = executor.executeAsync(command, timeoutSeconds, new BabyCommandExecutor.Callback() {
                @Override
                public void onStarted() {
                    if (state == State.QUEUED) {
                        state = State.RUNNING;
                        notifyStateChanged();
                    }
                }

                @Override
                public void onOutputChunk(@NonNull String output) {
                    synchronized (BabyRunSession.this) {
                        outputBuffer.append(output);
                        outputRevision++;
                        String latest = output.trim();
                        int lineStart = Math.max(latest.lastIndexOf('\n'), latest.lastIndexOf('\r')) + 1;
                        if (!latest.isEmpty()) lastLine = latest.substring(lineStart);
                    }
                    for (Listener listener : listeners) {
                        try {
                            listener.onOutputChanged(BabyRunSession.this);
                        } catch (Throwable t) {
                            logListenerError(t);
                        }
                    }
                }

                @Override
                public void onComplete(@NonNull BabyCommandExecutor.ExecutionResult executionResult) {
                    finish(executionResult);
                }
            });
        } catch (Throwable t) {
            // executeAsync itself failed: still reach a terminal state.
            finish(BabyCommandExecutor.failedResult(command, t, 0, "", ""));
            return;
        }
        if (cancelRequested) {
            cancel();
        }
    }

    private void finish(@NonNull BabyCommandExecutor.ExecutionResult executionResult) {
        result = executionResult;
        handle = null;
        if (executionResult.cancelled) {
            state = State.CANCELLED;
        } else if (executionResult.isSuccess()) {
            state = State.SUCCESS;
        } else {
            state = State.FAILED;
        }
        notifyStateChanged();
        // After the listeners (registry bookkeeping, marker, locks) ran.
        drainFinishCallbacks();
    }

    private void drainFinishCallbacks() {
        Runnable callback;
        while ((callback = finishCallbacks.poll()) != null) {
            try {
                callback.run();
            } catch (Throwable t) {
                logListenerError(t);
            }
        }
    }

    /**
     * Stops the run through the NORMAL path and reports when it is really
     * over: the process tree is shut down gracefully, the result is
     * recorded, the registry bookkeeping (interrupted-run marker, learning
     * progress, wake locks) has run, and only then is {@code onStopped}
     * invoked (on the main thread, or immediately when already finished).
     * A run that never started becomes CANCELLED at once. Safe to call twice.
     */
    public void stopAndAwait(@Nullable Runnable onStopped) {
        if (!isRunning()) {
            if (onStopped != null) {
                try {
                    onStopped.run();
                } catch (Throwable t) {
                    logListenerError(t);
                }
            }
            return;
        }
        if (onStopped != null) finishCallbacks.add(onStopped);
        if (!started.get() && started.compareAndSet(false, true)) {
            // Never launched: nothing to tear down, just reach a terminal state.
            cancelRequested = true;
            finish(new BabyCommandExecutor.ExecutionResult(
                command, 130, "", "", false, true, false, 0));
            return;
        }
        cancel();
        // Finished between the check and the registration: do not strand it.
        if (!isRunning()) drainFinishCallbacks();
    }

    private void notifyStateChanged() {
        for (Listener listener : listeners) {
            try {
                listener.onStateChanged(BabyRunSession.this);
            } catch (Throwable t) {
                logListenerError(t);
            }
        }
    }

    private static void logListenerError(@NonNull Throwable t) {
        try {
            android.util.Log.e("BabyRunSession", "listener failed", t);
        } catch (Throwable ignored) {
        }
    }

    /**
     * Pid of the run's root shell, or -1 while it is queued / not started /
     * finished. Only for observing the run (the session bar's load meter).
     */
    public int getRootPid() {
        BabyCommandExecutor.ExecutionHandle h = handle;
        return h != null ? h.getCachedRootPid() : -1;
    }

    /**
     * Asks the run to stop. Returns immediately (safe on the main thread):
     * the session switches to STOPPING and the worker shuts the process tree
     * down gracefully. Calling it again is harmless.
     */
    public void cancel() {
        BabyCommandExecutor.ExecutionHandle h = handle;
        if (h == null) {
            // Not started yet: remember, start() will stop it right away.
            if (!started.get()) cancelRequested = true;
            return;
        }
        State current = state;
        if (current == State.RUNNING || current == State.QUEUED) {
            state = State.STOPPING;
            notifyStateChanged();
        }
        h.cancel();
    }
}
