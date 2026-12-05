package com.termux.app.baby;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.termux.R;

/** Owns Easy Mode runs across activity instances within the Termux process. */
public final class BabyRunSessions {
    final BabyCommandExecutor executor;
    final BabyRunSessionRegistry registry = new BabyRunSessionRegistry();

    private final Context appContext;

    public BabyRunSessions(@NonNull Context context) {
        this(context, new BabyCommandExecutor());
    }

    /** Test seam: lets tests supply an executor with a temp prefix. */
    BabyRunSessions(@NonNull Context context, @NonNull BabyCommandExecutor executor) {
        this.executor = executor;
        Context appContext = context.getApplicationContext();
        this.appContext = appContext;
        // Runs get the terminal's environment (TERMUX_* variables etc.).
        BabyCommandExecutor.attachApplicationContext(appContext);
        // A marker still set at process start means the previous process
        // died in the middle of a package command.
        BabyInterruptedRunStore.recoverAfterProcessDeath(appContext);
        registry.addListener(() -> {
            // getAllSessions: a run whose chip was closed while it was still
            // stopping must keep getting its bookkeeping.
            for (BabyRunSession session : registry.getAllSessions()) {
                if (session.isRunning()) {
                    if (session.getState() == BabyRunSession.State.RUNNING
                        && session.hasStarted() && !session.markerBegun
                        && BabyInterruptedRunStore.isPackageCommand(session.command)) {
                        session.markerBegun = true;
                        BabyInterruptedRunStore.begin(appContext, session);
                    }
                    continue;
                }
                if (session.isCompletionHandled()) continue;
                session.markCompletionHandled();
                if (!session.hasStarted()) continue;
                // Only a run that really began the marker ends it: a queued
                // run that was cancelled never touched dpkg and must not
                // leave a repair offer.
                if (session.markerBegun) {
                    BabyInterruptedRunStore.end(
                        appContext, session, otherPackageRunLive(session));
                }
                recordCompletion(appContext, session);
            }
        });
    }

    /** Another package run that began its marker and has not finished yet. */
    private boolean otherPackageRunLive(@NonNull BabyRunSession finished) {
        for (BabyRunSession other : registry.getAllSessions()) {
            if (other != finished && other.markerBegun && other.isRunning()) return true;
        }
        return false;
    }

    /**
     * The "an install was interrupted, offer to repair" state, or null when
     * the package system is believed healthy. The UI shows a banner with
     * {@link #startRepair()} as its action and {@link #dismissRepair()} to
     * ignore it.
     */
    @Nullable
    public BabyInterruptedRunStore.RepairInfo getPendingRepair() {
        return BabyInterruptedRunStore.getPendingRepair(appContext);
    }

    /** The user chose to ignore the repair offer. */
    public void dismissRepair() {
        BabyInterruptedRunStore.clearRepair(appContext);
    }

    /**
     * Starts the repair command ({@code dpkg --configure -a} + fix-broken)
     * as a normal tracked run. A successful run clears the pending repair
     * automatically. Call on the main thread.
     */
    @NonNull
    public BabyRunSession startRepair() {
        BabyRunSession session = registry.create(
            appContext.getString(R.string.baby_p1_repair_title),
            R.drawable.ic_baby_sparkle,
            BabyInterruptedRunStore.REPAIR_COMMAND,
            BabyAction.OutputFormat.INSTALL,
            BabyCommandExecutor.INSTALL_TIMEOUT_SECONDS,
            null,
            BabyInterruptedRunStore.REPAIR_SOURCE_ID
        );
        session.start(executor);
        return session;
    }

    public BabyRunSessionRegistry getRegistry() {
        return registry;
    }

    public void cancelRunning() {
        for (BabyRunSession session : registry.getAllSessions()) {
            if (session.isRunning()) session.cancel();
        }
    }

    static boolean recordCompletion(@NonNull Context context, @NonNull BabyRunSession session) {
        if (session.getState() == BabyRunSession.State.CANCELLED) return false;
        boolean success = session.getState() == BabyRunSession.State.SUCCESS;
        if (success) {
            BabyPreferences.setFirstActionCompleted(context, true);
        }
        if (session.sourceId == null || session.getResult() == null) return false;
        if (success) {
            BabyPreferences.incrementRunCount(context, session.sourceId);
        }
        BabyPreferences.setLastResult(
            context, session.sourceId, success, summarizeSession(context, session));
        return true;
    }

    @Nullable
    private static String summarizeSession(@NonNull Context context, @NonNull BabyRunSession session) {
        BabyCommandExecutor.ExecutionResult result = session.getResult();
        if (result == null) return null;
        String text;
        if (result.isSuccess()) {
            BabyOutputFormatter.ParsedSummary summary = BabyOutputFormatter.parse(
                session.outputFormat, result.stdout, result.stderr, result.exitCode);
            text = BabyOutputFormatter.formatForDisplay(context, summary, session.displayName);
        } else {
            text = BabyErrorTranslator.getFriendlyMessage(
                context, BabyErrorTranslator.classify(result));
        }
        if (text == null) return null;
        int newline = text.indexOf('\n');
        if (newline >= 0) text = text.substring(0, newline);
        text = text.trim();
        if (text.length() > 42) text = text.substring(0, 42).trim() + "…";
        return text.isEmpty() ? null : text;
    }

}
