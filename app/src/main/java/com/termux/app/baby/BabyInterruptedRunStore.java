package com.termux.app.baby;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Persists an "install in progress" marker so the app can tell, after a
 * cancel, a timeout, a system kill or a full process death, that the package
 * database may have been left half-configured, and offer a one-tap repair.
 *
 * <p>Lifecycle: {@link #begin} when a package-touching run really starts,
 * {@link #end} when it reaches a terminal state, {@link #recoverAfterProcessDeath}
 * once at process start (a marker that is still set then means the process
 * died mid-run). All methods swallow storage errors: bookkeeping must never
 * break a run.
 */
public final class BabyInterruptedRunStore {

    /** Why a repair is being offered. */
    public enum Reason {
        /** The user stopped a package command. */
        CANCELLED,
        /** A package command hit its time limit. */
        TIMED_OUT,
        /** The app process died (swiped away, low memory, force stop) mid-run. */
        PROCESS_DIED,
        /** The system killed the command (exit 137/143). */
        KILLED_BY_SYSTEM,
        /** dpkg itself reported "was interrupted". */
        DPKG_INTERRUPTED
    }

    /** What the UI needs to show a repair banner. */
    public static final class RepairInfo {
        @NonNull
        public final Reason reason;
        @Nullable
        public final String sourceId;
        public final long atMs;

        RepairInfo(@NonNull Reason reason, @Nullable String sourceId, long atMs) {
            this.reason = reason;
            this.sourceId = sourceId;
            this.atMs = atMs;
        }
    }

    /**
     * Finishes a half-done package install and repairs missing dependencies.
     * Safe to run when nothing is wrong. {@code ;} (not {@code &&}) so the
     * second step still runs when the first has nothing to do.
     */
    public static final String REPAIR_COMMAND =
        "dpkg --configure -a; apt-get -y --fix-broken install";

    /** Source id used for repair runs started by {@link BabyRunSessions#startRepair}. */
    public static final String REPAIR_SOURCE_ID = "baby_repair";

    private static final String PREFS = "baby_p1_run_marker";
    private static final String K_IN_PROGRESS = "in_progress";
    private static final String K_SOURCE = "ip_source";
    private static final String K_STARTED = "ip_started";
    private static final String K_REPAIR = "repair_needed";
    private static final String K_REASON = "repair_reason";
    private static final String K_REPAIR_SOURCE = "repair_source";
    private static final String K_REPAIR_AT = "repair_at";

    private static final Pattern RISKY = Pattern.compile(
        "(^|[^a-z0-9_-])(pkg|apt|apt-get|aptitude|dpkg|npm|npx|pnpm|yarn|pip|pip3|proot-distro)([^a-z0-9_-]|$)");

    private BabyInterruptedRunStore() {
    }

    /**
     * True for commands that can leave the package database half-done when
     * killed (package managers and the installers built on them).
     */
    public static boolean isPackageCommand(@Nullable String command) {
        if (command == null) return false;
        return RISKY.matcher(command.toLowerCase(Locale.US)).find();
    }

    public static void begin(@NonNull Context context, @NonNull BabyRunSession session) {
        if (!isPackageCommand(session.command)) return;
        try {
            prefs(context).edit()
                .putBoolean(K_IN_PROGRESS, true)
                .putString(K_SOURCE, session.sourceId)
                .putLong(K_STARTED, System.currentTimeMillis())
                .apply();
        } catch (Throwable ignored) {
        }
    }

    /**
     * Records the outcome of a finished run. Success clears everything;
     * stop/timeout/kill leaves a repair offer; a plain failure only clears
     * the in-progress flag (dpkg exited on its own, so it is consistent).
     */
    public static void end(
        @NonNull Context context, @NonNull BabyRunSession session, boolean otherRunsActive
    ) {
        if (!isPackageCommand(session.command)) return;
        try {
            SharedPreferences.Editor editor = prefs(context).edit();
            // Another package run is still live: keep the process-death
            // marker armed for it.
            if (!otherRunsActive) editor.putBoolean(K_IN_PROGRESS, false);
            BabyRunSession.State state = session.getState();
            BabyCommandExecutor.ExecutionResult result = session.getResult();
            if (state == BabyRunSession.State.SUCCESS) {
                editor.putBoolean(K_REPAIR, false);
            } else if (state == BabyRunSession.State.CANCELLED) {
                setRepair(editor, Reason.CANCELLED, session.sourceId);
            } else if (result != null && result.timedOut) {
                setRepair(editor, Reason.TIMED_OUT, session.sourceId);
            } else if (result != null) {
                BabyErrorTranslator.ErrorCategory category =
                    BabyErrorTranslator.classify(result).category;
                if (category == BabyErrorTranslator.ErrorCategory.DPKG_INTERRUPTED) {
                    setRepair(editor, Reason.DPKG_INTERRUPTED, session.sourceId);
                } else if (category == BabyErrorTranslator.ErrorCategory.KILLED_BY_SYSTEM) {
                    setRepair(editor, Reason.KILLED_BY_SYSTEM, session.sourceId);
                }
            }
            editor.apply();
        } catch (Throwable ignored) {
        }
    }

    /** Call once when the process starts: a leftover marker means it died mid-run. */
    public static void recoverAfterProcessDeath(@NonNull Context context) {
        try {
            SharedPreferences prefs = prefs(context);
            if (!prefs.getBoolean(K_IN_PROGRESS, false)) return;
            SharedPreferences.Editor editor = prefs.edit();
            setRepair(editor, Reason.PROCESS_DIED, prefs.getString(K_SOURCE, null));
            editor.putBoolean(K_IN_PROGRESS, false);
            editor.apply();
        } catch (Throwable ignored) {
        }
    }

    /** The pending repair offer, or null when the package state is believed fine. */
    @Nullable
    public static RepairInfo getPendingRepair(@NonNull Context context) {
        try {
            SharedPreferences prefs = prefs(context);
            if (!prefs.getBoolean(K_REPAIR, false)) return null;
            Reason reason;
            try {
                reason = Reason.valueOf(prefs.getString(K_REASON, Reason.PROCESS_DIED.name()));
            } catch (IllegalArgumentException e) {
                reason = Reason.PROCESS_DIED;
            }
            return new RepairInfo(
                reason, prefs.getString(K_REPAIR_SOURCE, null), prefs.getLong(K_REPAIR_AT, 0L));
        } catch (Throwable t) {
            return null;
        }
    }

    /** The user dismissed the repair offer, or a repair finished. */
    public static void clearRepair(@NonNull Context context) {
        try {
            prefs(context).edit().putBoolean(K_REPAIR, false).apply();
        } catch (Throwable ignored) {
        }
    }

    private static void setRepair(
        @NonNull SharedPreferences.Editor editor, @NonNull Reason reason, @Nullable String source) {
        editor.putBoolean(K_REPAIR, true)
            .putString(K_REASON, reason.name())
            .putString(K_REPAIR_SOURCE, source)
            .putLong(K_REPAIR_AT, System.currentTimeMillis());
    }

    @NonNull
    private static SharedPreferences prefs(@NonNull Context context) {
        return context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}
