package com.termux.app.baby;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Holds every {@link BabyRunSession} the user may still care about: sessions
 * that are running, plus finished sessions they have not looked at yet. The
 * session bar renders straight from this registry.
 */
public final class BabyRunSessionRegistry {

    public interface Listener {
        void onSessionsChanged();
    }

    /** Told when any run produced new output (no per-run detail; rate limit on the receiving side). */
    public interface OutputListener {
        void onAnyOutputChanged();
    }

    /**
     * Upper bound on finished sessions the user has not opened yet. Each can
     * hold ~200 KB of output, so a user who fires many background runs and
     * never looks at them must not grow memory and chips without limit: past
     * this cap the OLDEST unseen finished sessions are dropped.
     */
    static final int MAX_UNSEEN_FINISHED_RETAINED = 20;

    // Guarded by synchronized blocks on `sessions` itself: callbacks are
    // main-thread by construction today, but the registry must not silently
    // corrupt if that ever changes.
    private final List<BabyRunSession> sessions = new ArrayList<>();
    private final List<Listener> listeners = new CopyOnWriteArrayList<>();
    private final List<OutputListener> outputListeners = new CopyOnWriteArrayList<>();
    private long nextId = 1;

    private final BabyRunSession.Listener sessionForwarder = new BabyRunSession.Listener() {
        @Override
        public void onOutputChanged(@NonNull BabyRunSession session) {
            // Result sheets listen to live output directly.
            for (OutputListener listener : outputListeners) {
                try {
                    listener.onAnyOutputChanged();
                } catch (Throwable t) {
                    android.util.Log.e("BabyRunSessionRegistry", "output listener failed", t);
                }
            }
        }

        @Override
        public void onStateChanged(@NonNull BabyRunSession session) {
            notifyChanged();
            // A closed-while-running chip leaves only once it is really over
            // (the bookkeeping listeners above already ran for it).
            if (session.isDismissed() && !session.isRunning()) {
                removeNow(session);
            }
        }
    };

    public void addListener(@NonNull Listener listener) {
        if (!listeners.contains(listener)) {
            listeners.add(listener);
        }
    }

    public void addOutputListener(@NonNull OutputListener listener) {
        if (!outputListeners.contains(listener)) {
            outputListeners.add(listener);
        }
    }

    public void removeOutputListener(@NonNull OutputListener listener) {
        outputListeners.remove(listener);
    }

    public void removeListener(@NonNull Listener listener) {
        listeners.remove(listener);
    }

    @NonNull
    public BabyRunSession create(
        @NonNull String title,
        int iconResId,
        @NonNull String command,
        @NonNull BabyAction.OutputFormat outputFormat,
        int timeoutSeconds,
        @Nullable String displayName,
        @Nullable String sourceId
    ) {
        BabyRunSession session;
        synchronized (sessions) {
            session = new BabyRunSession(
                nextId++, title, iconResId, command, outputFormat, timeoutSeconds, displayName,
                sourceId
            );
            session.registry = this;
            session.addListener(sessionForwarder);
            sessions.add(session);
            pruneLocked();
        }
        notifyChanged();
        return session;
    }

    /**
     * Removes a session from the registry. A run that is still active is NOT
     * simply detached (that used to lose its completion bookkeeping, release
     * the wake lock while dpkg was still shutting down and hide it from the
     * queue): it is {@link #dismiss dismissed} instead.
     */
    public void remove(@NonNull BabyRunSession session) {
        if (session.hasStarted() && session.isRunning()) {
            dismiss(session);
        } else {
            removeNow(session);
        }
    }

    /**
     * The user closed the chip. A finished (or never started) session is
     * removed right away. An active one is stopped through the normal graceful
     * path and hidden from {@link #getSessions()}, but stays registered until
     * it reaches a terminal state, so every completion hook still runs and
     * {@link #hasRunning()} stays true while dpkg shuts down.
     */
    public void dismiss(@NonNull BabyRunSession session) {
        if (session.hasStarted() && session.isRunning()) {
            session.markDismissed();
            session.cancel();
            notifyChanged();
        } else {
            session.cancel(); // never started: make sure it never will
            removeNow(session);
        }
    }

    /**
     * Stops the session through the normal path and calls {@code onStopped}
     * (main thread) once it is truly finished and its bookkeeping is done.
     * See {@link BabyRunSession#stopAndAwait}.
     */
    public void stopAndAwait(@NonNull BabyRunSession session, @Nullable Runnable onStopped) {
        session.stopAndAwait(onStopped);
    }

    private void removeNow(@NonNull BabyRunSession session) {
        boolean removed;
        synchronized (sessions) {
            removed = sessions.remove(session);
        }
        if (removed) {
            session.removeListener(sessionForwarder);
            session.registry = null;
            notifyChanged();
        }
    }

    /** Drops finished sessions the user has already seen; running ones stay. */
    public void pruneSeenFinished() {
        if (pruneSeenFinishedQuietly()) {
            notifyChanged();
        }
    }

    /**
     * Same pruning without the change notification — for callers that are
     * already rebuilding their view in the same pass. Returns true if
     * anything was removed.
     */
    public boolean pruneSeenFinishedQuietly() {
        synchronized (sessions) {
            return pruneLocked();
        }
    }

    /**
     * Bounds registry growth. Finished sessions the user has already seen are
     * dropped; running ones always stay. Finished sessions the user has NOT
     * seen are kept (they are the bar's only record of that result) up to
     * {@link #MAX_UNSEEN_FINISHED_RETAINED}, oldest dropped first. Caller must
     * hold the sessions lock.
     */
    private boolean pruneLocked() {
        boolean changed = false;
        for (int i = sessions.size() - 1; i >= 0; i--) {
            BabyRunSession session = sessions.get(i);
            if (!session.isRunning() && (session.isFinishedSeen() || session.isDismissed())) {
                sessions.remove(i);
                detach(session);
                changed = true;
            }
        }
        int unseenFinished = 0;
        for (BabyRunSession session : sessions) {
            if (!session.isRunning()) unseenFinished++;
        }
        for (int i = 0; i < sessions.size() && unseenFinished > MAX_UNSEEN_FINISHED_RETAINED; i++) {
            BabyRunSession session = sessions.get(i);
            if (!session.isRunning()) {
                sessions.remove(i);
                detach(session);
                unseenFinished--;
                changed = true;
                i--;
            }
        }
        return changed;
    }

    private void detach(@NonNull BabyRunSession session) {
        session.removeListener(sessionForwarder);
        session.registry = null;
    }

    /**
     * The earlier run this queued session is waiting behind: the oldest
     * active session that has already left the queue. Null if none.
     */
    @Nullable
    public BabyRunSession findBlocker(@NonNull BabyRunSession waiting) {
        synchronized (sessions) {
            for (BabyRunSession session : sessions) {
                if (session == waiting) break;
                BabyRunSession.State state = session.getState();
                if ((state == BabyRunSession.State.RUNNING || state == BabyRunSession.State.STOPPING)
                    && !BabyInterruptedRunStore.runsBesideQueue(session.command)) {
                    return session;
                }
            }
        }
        return null;
    }

    /** Sessions the user can see (dismissed-but-still-stopping runs excluded). */
    @NonNull
    public List<BabyRunSession> getSessions() {
        synchronized (sessions) {
            List<BabyRunSession> visible = new ArrayList<>(sessions.size());
            for (BabyRunSession session : sessions) {
                if (!session.isDismissed()) visible.add(session);
            }
            return Collections.unmodifiableList(visible);
        }
    }

    /** Every registered session, including dismissed runs that are still stopping. */
    @NonNull
    List<BabyRunSession> getAllSessions() {
        synchronized (sessions) {
            return Collections.unmodifiableList(new ArrayList<>(sessions));
        }
    }

    /** Every run that is still active (queued, running or stopping), dismissed or not. */
    @NonNull
    public List<BabyRunSession> getRunningSessions() {
        synchronized (sessions) {
            List<BabyRunSession> running = new ArrayList<>();
            for (BabyRunSession session : sessions) {
                if (session.isRunning()) running.add(session);
            }
            return running;
        }
    }

    public boolean hasRunning() {
        synchronized (sessions) {
            for (BabyRunSession session : sessions) {
                if (session.isRunning()) return true;
            }
        }
        return false;
    }

    private void notifyChanged() {
        for (Listener listener : listeners) {
            try {
                listener.onSessionsChanged();
            } catch (Throwable t) {
                try {
                    android.util.Log.e("BabyRunSessionRegistry", "listener failed", t);
                } catch (Throwable ignored) {
                }
            }
        }
    }
}
