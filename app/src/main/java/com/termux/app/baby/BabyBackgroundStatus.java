package com.termux.app.baby;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.List;
import java.util.Set;

/**
 * Decisions behind the "Baby is working in the background" notifications,
 * kept free of Android classes so they can be unit tested.
 *
 * <ul>
 *   <li>The foreground-service notification shows a "working" state while any
 *       Baby run is active ({@link BabyRunSession#isRunning()}), and a quiet
 *       state otherwise.</li>
 *   <li>A one-off completion notification is posted for a run that finished
 *       (success or failure) while the app was not on screen.</li>
 * </ul>
 */
public final class BabyBackgroundStatus {

    /** Longest output line shown in the notification text. */
    static final int MAX_LINE_CHARS = 80;

    /** Minimum gap between two notification refreshes caused by new output. */
    public static final long OUTPUT_REFRESH_MIN_INTERVAL_MS = 2000L;

    /** Completion notifications use ids in [BASE, BASE + COUNT). */
    public static final int DONE_NOTIFICATION_ID_BASE = 41000;
    public static final int DONE_NOTIFICATION_ID_COUNT = 1000;

    /** Notification id for a finished run's completion notification. */
    public static int doneNotificationId(long runId) {
        return DONE_NOTIFICATION_ID_BASE + (int) (runId % DONE_NOTIFICATION_ID_COUNT);
    }

    public static boolean isDoneNotificationId(int id) {
        return id >= DONE_NOTIFICATION_ID_BASE && id < DONE_NOTIFICATION_ID_BASE + DONE_NOTIFICATION_ID_COUNT;
    }

    private BabyBackgroundStatus() {
    }

    /**
     * True when a finished run deserves a completion notification: it really
     * started, ended by itself (a user-requested stop stays quiet), the user
     * is not already looking at the app, and it was not announced before.
     */
    public static boolean shouldNotifyCompletion(
        @NonNull BabyRunSession.State state, boolean started, boolean appVisible, boolean alreadyNotified) {
        if (alreadyNotified || appVisible || !started) return false;
        return state == BabyRunSession.State.SUCCESS || state == BabyRunSession.State.FAILED;
    }

    /**
     * Claims {@code session} for a completion notification. Returns true
     * exactly once per finished run that qualifies; every finished run is
     * remembered in {@code notified} even when it does not qualify, so a later
     * state change cannot announce it.
     */
    public static boolean claimCompletion(
        @NonNull BabyRunSession session, boolean appVisible, @NonNull Set<Long> notified) {
        if (session.isRunning()) return false;
        boolean already = !notified.add(session.id);
        return shouldNotifyCompletion(session.getState(), session.hasStarted(), appVisible, already);
    }

    /** The run to describe in the "working" notification: a RUNNING one first, else the first active one. */
    @Nullable
    public static BabyRunSession pickFeatured(@NonNull List<BabyRunSession> running) {
        BabyRunSession fallback = null;
        for (BabyRunSession session : running) {
            if (session.getState() == BabyRunSession.State.RUNNING) return session;
            if (fallback == null) fallback = session;
        }
        return fallback;
    }

    /** Last output line, trimmed and shortened for a notification; null when there is none. */
    @Nullable
    public static String shortLine(@Nullable String line) {
        if (line == null) return null;
        String trimmed = line.trim();
        if (trimmed.isEmpty()) return null;
        if (trimmed.length() <= MAX_LINE_CHARS) return trimmed;
        int end = MAX_LINE_CHARS - 1;
        if (Character.isHighSurrogate(trimmed.charAt(end - 1))) end--;
        return trimmed.substring(0, end) + "…";
    }

    /** Whether an output-driven refresh may happen now (rate limit). */
    public static boolean refreshAllowed(long nowMs, long lastRefreshMs) {
        return lastRefreshMs <= 0 || nowMs - lastRefreshMs >= OUTPUT_REFRESH_MIN_INTERVAL_MS
            || nowMs < lastRefreshMs;
    }
}
