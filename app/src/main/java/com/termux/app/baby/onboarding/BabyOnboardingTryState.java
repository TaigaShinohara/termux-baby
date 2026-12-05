package com.termux.app.baby.onboarding;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * State of the onboarding "try it" run, owned by
 * {@link BabyOnboardingActivity} and shared with the pager adapter.
 *
 * It lives outside the adapter on purpose: the adapter (and its pages) are
 * recreated when the activity is, and the try state must survive that —
 * otherwise a rotation would reset the page and let the user run (and
 * count) the try command a second time.
 *
 * Every result remembers WHICH action produced it ({@link #ranActionId}), so
 * the page can never show one command next to another command's output.
 * Successful runs are only staged here ({@link #pendingCredits}); they are
 * written to preferences once, when onboarding completes, so backing out of
 * a replay leaves no trace and nothing is counted twice.
 *
 * Plain Java (no Android types) so the rules can be unit tested directly.
 */
public final class BabyOnboardingTryState {

    /** Longest raw output kept (shown and saved in instance state). */
    public static final int MAX_RAW_CHARS = 300;

    /** Longest friendly summary kept. */
    public static final int MAX_SUMMARY_CHARS = 600;

    /** A try run is currently in flight. */
    public boolean running;

    /** The try run succeeded; the page is done and must not run again. */
    public boolean done;

    /** The last try run failed; the page offers a retry. */
    public boolean failed;

    /** The environment was not ready yet; the page says it is preparing. */
    public boolean notReady;

    /** Friendly one-line outcome of the last finished run, if any. */
    @Nullable
    public String summary;

    /** Raw output of the last finished run (already truncated), if any. */
    @Nullable
    public String rawOutput;

    /** Id of the action that produced {@link #summary}/{@link #done}/{@link #failed}. */
    @Nullable
    public String ranActionId;

    /** Id of the action that is running right now. */
    @Nullable
    public String runningActionId;

    /**
     * Successful runs not yet written to preferences: action id to the
     * one-line result shown on its Home card. One entry per action, so the
     * same action is never credited twice.
     */
    @NonNull
    public final Map<String, String> pendingCredits = new LinkedHashMap<>();

    /** True if the stored result (or failure) belongs to {@code actionId}. */
    public boolean hasResultFor(@Nullable String actionId) {
        return ranActionId != null && ranActionId.equals(actionId);
    }

    /** Forgets the result, e.g. because another command is now shown. */
    public void resetResult() {
        done = false;
        failed = false;
        summary = null;
        rawOutput = null;
        ranActionId = null;
    }

    /**
     * Makes the state consistent with the command currently shown: a result
     * that belongs to a different action is dropped, so the page offers a
     * fresh run of the command it displays.
     */
    public void syncToAction(@Nullable String shownActionId) {
        if (ranActionId != null && !ranActionId.equals(shownActionId)) {
            resetResult();
        }
    }

    public void startRun(@NonNull String actionId) {
        running = true;
        runningActionId = actionId;
        failed = false;
        notReady = false;
    }

    /** Drops an in-flight run (goal changed, screen closing) without any result. */
    public void cancelRun() {
        running = false;
        runningActionId = null;
    }

    /**
     * Records the outcome of a finished run. A success is staged as a pending
     * credit unless that action was already credited in this onboarding.
     */
    public void finishRun(@NonNull String actionId, @NonNull String summary,
                          @Nullable String rawOutput, boolean success, @Nullable String oneLine) {
        running = false;
        runningActionId = null;
        notReady = false;
        done = success;
        failed = !success;
        ranActionId = actionId;
        this.summary = truncate(summary, MAX_SUMMARY_CHARS);
        this.rawOutput = rawOutput == null ? null : truncate(rawOutput.trim(), MAX_RAW_CHARS);
        if (success && !pendingCredits.containsKey(actionId)) {
            pendingCredits.put(actionId, oneLine == null ? "" : oneLine);
        }
    }

    public void markNotReady() {
        running = false;
        runningActionId = null;
        failed = false;
        notReady = true;
    }

    /** First line of a summary, trimmed: what the Home card shows. */
    @NonNull
    public static String firstLine(@NonNull String summary) {
        String line = summary;
        int newline = line.indexOf('\n');
        if (newline >= 0) line = line.substring(0, newline);
        return line.trim();
    }

    @NonNull
    static String truncate(@NonNull String value, int max) {
        if (value.length() <= max) return value;
        return value.substring(0, max) + "…";
    }
}
