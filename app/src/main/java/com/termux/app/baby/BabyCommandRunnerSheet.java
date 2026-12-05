package com.termux.app.baby;

import android.content.Context;
import android.content.res.ColorStateList;
import android.os.Build;
import android.util.TypedValue;
import android.view.HapticFeedbackConstants;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.DrawableRes;
import androidx.annotation.NonNull;
import androidx.annotation.StringRes;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.core.content.ContextCompat;
import androidx.core.widget.ImageViewCompat;

import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.progressindicator.CircularProgressIndicator;
import com.google.android.material.progressindicator.LinearProgressIndicator;
import com.termux.R;

/**
 * Calm, beginner-friendly BottomSheetDialog that displays a {@link BabyRunSession}.
 * The learning loop lives here: the command is always visible at the top with
 * tappable part-by-part meanings, the friendly summary is the hero of the
 * result, the raw output sits one tap away behind 「生の結果をくわしく見る」
 * (auto-opened on failure), and the graduation row offers
 * "run in terminal" vs "type it myself" (typed, not executed).
 *
 * <p>The sheet is only a view: the session owns the execution, so closing this
 * sheet never kills running work — it continues in the background and can be
 * re-opened from the session bar. Stopping is the explicit 「とめる」 button.
 */
public final class BabyCommandRunnerSheet extends BottomSheetDialog {

    /**
     * Creates, registers and starts a run session. Implemented by
     * {@code BabyModeController} so every run is tracked by the registry.
     */
    public interface RunSessionHost {
        @NonNull
        BabyRunSession startRunSession(
            @NonNull String title,
            @DrawableRes int iconResId,
            @NonNull String command,
            @NonNull BabyAction.OutputFormat outputFormat,
            int timeoutSeconds,
            @Nullable String displayName,
            @Nullable String sourceId
        );
    }

    private final RunSessionHost runSessionHost;
    @Nullable
    private final BabyCommandExecutor.ProTerminalBridge proTerminalBridge;

    interface RunConfirmation {
        void confirm(@NonNull BabyRunSession session, @NonNull Runnable onConfirmed);
    }

    @Nullable
    private RunConfirmation runConfirmation;

    /** One guard per button: a double tap must not run, install or stop twice. */
    private final BabySheetSupport.ClickGuard openProGuard = new BabySheetSupport.ClickGuard();
    private final BabySheetSupport.ClickGuard typeMyselfGuard = new BabySheetSupport.ClickGuard();
    private final BabySheetSupport.ClickGuard secondaryGuard = new BabySheetSupport.ClickGuard();
    private final BabySheetSupport.ClickGuard primaryGuard = new BabySheetSupport.ClickGuard();
    private final BabySheetSupport.ClickGuard recoveryGuard = new BabySheetSupport.ClickGuard();
    /** The install confirmation currently showing; it dies with this sheet. */
    @Nullable
    private AlertDialog installConfirmDialog;
    /** The last run this sheet started, to drop an identical start fired twice. */
    @Nullable
    private String lastStartKey;
    private long lastStartAt;

    void setRunConfirmation(@NonNull RunConfirmation runConfirmation) {
        this.runConfirmation = runConfirmation;
    }

    private void confirmRun(@NonNull BabyRunSession current, @NonNull Runnable onConfirmed) {
        if (runConfirmation != null) runConfirmation.confirm(current, onConfirmed);
        else onConfirmed.run();
    }

    /**
     * Starts the interrupted-install repair as a tracked run. The controller
     * supplies {@code BabyRunSessions.startRepair()} here; without one the
     * sheet starts the same command through the {@link RunSessionHost}.
     */
    interface RepairStarter {
        @NonNull
        BabyRunSession startRepair();
    }

    @Nullable
    private RepairStarter repairStarter;

    void setRepairStarter(@Nullable RepairStarter repairStarter) {
        this.repairStarter = repairStarter;
    }

    /** The stop-install confirmation currently showing; it dies with this sheet. */
    @Nullable
    private AlertDialog stopConfirmDialog;
    /** What the screen reader was last told, so a state is announced once. */
    @Nullable
    private String lastAnnouncement;
    private final MaterialButton repairDismissButton;

    private final ImageView actionIconView;
    private final TextView titleView;
    private final CircularProgressIndicator progressView;
    private final ImageView statusIconView;
    private final TextView statusHeadlineView;
    private final TextView summaryTextView;
    private final MaterialButton recoveryButton;
    private final View tokensSection;
    private final com.google.android.material.chip.ChipGroup tokenChips;
    private final TextView tokenMeaningView;
    private final TextView commandTextView;
    private final TextView rawOutputTextView;
    private final TextView rawToggleView;
    private final View rawScrollView;
    private final LinearProgressIndicator usageBar;
    private final float defaultSummaryTextSizePx;
    private boolean rawExpanded;
    private final View graduationRow;
    private final MaterialButton openProButton;
    private final MaterialButton typeMyselfButton;
    private final MaterialButton secondaryButton;
    private final MaterialButton primaryButton;

    @Nullable
    private BabyRunSession session;

    private final BabyRunSession.Listener sessionListener = new BabyRunSession.Listener() {
        @Override
        public void onOutputChanged(@NonNull BabyRunSession changed) {
            if (changed != session || !isShowing()) return;
            if (rawExpanded) scheduleRawRefresh();
            if (changed.isRunning()
                && changed.outputFormat == BabyAction.OutputFormat.INSTALL
                && changed.getLastLine() != null) {
                summaryTextView.setVisibility(View.VISIBLE);
                summaryTextView.setText(changed.getLastLine());
            }
        }

        @Override
        public void onStateChanged(@NonNull BabyRunSession changed) {
            if (changed != session || !isShowing()) return;
            if (!changed.isRunning() && changed.getResult() != null) {
                renderResult(changed.getResult());
            } else if (changed.isRunning()) {
                // Queued -> running -> stopping: keep the headline honest.
                renderRunningState();
            }
        }
    };

    public BabyCommandRunnerSheet(
        @NonNull Context context,
        @NonNull RunSessionHost runSessionHost,
        @Nullable BabyCommandExecutor.ProTerminalBridge proTerminalBridge
    ) {
        super(context, R.style.ThemeOverlay_TermuxBaby_BottomSheetDialog);
        this.runSessionHost = runSessionHost;
        this.proTerminalBridge = proTerminalBridge;

        View root = LayoutInflater.from(context).inflate(R.layout.sheet_baby_runner, null);
        setContentView(root);

        actionIconView = root.findViewById(R.id.runner_action_icon);
        titleView = root.findViewById(R.id.runner_title);
        ImageButton closeIcon = root.findViewById(R.id.runner_close_icon);
        progressView = root.findViewById(R.id.runner_progress);
        statusIconView = root.findViewById(R.id.runner_status_icon);
        statusHeadlineView = root.findViewById(R.id.runner_status_headline);
        summaryTextView = root.findViewById(R.id.runner_summary_text);
        recoveryButton = root.findViewById(R.id.runner_recovery_button);
        repairDismissButton = root.findViewById(R.id.runner_repair_dismiss_button);
        tokensSection = root.findViewById(R.id.runner_tokens_section);
        tokenChips = root.findViewById(R.id.runner_token_chips);
        tokenMeaningView = root.findViewById(R.id.runner_token_meaning);
        commandTextView = root.findViewById(R.id.runner_command_text);
        rawOutputTextView = root.findViewById(R.id.runner_raw_output_text);
        rawToggleView = root.findViewById(R.id.runner_raw_toggle);
        rawScrollView = root.findViewById(R.id.runner_raw_scroll);
        usageBar = root.findViewById(R.id.runner_usage_bar);
        defaultSummaryTextSizePx = summaryTextView.getTextSize();
        rawToggleView.setOnClickListener(v -> setRawExpanded(!rawExpanded));
        graduationRow = root.findViewById(R.id.runner_graduation_row);
        openProButton = root.findViewById(R.id.runner_open_pro_button);
        typeMyselfButton = root.findViewById(R.id.runner_type_myself_button);
        secondaryButton = root.findViewById(R.id.runner_secondary_button);
        primaryButton = root.findViewById(R.id.runner_primary_button);

        // Closing the sheet only detaches the view; the session keeps running.
        closeIcon.setOnClickListener(v -> dismiss());

        if (proTerminalBridge == null) {
            graduationRow.setVisibility(View.GONE);
        } else {
            openProButton.setOnClickListener(v -> {
                if (!openProGuard.tryAcquire()) return;
                BabyRunSession current = session;
                if (current == null) return;
                confirmRun(current, () -> {
                    dismiss();
                    proTerminalBridge.openInProTerminal(current.command);
                });
            });
            typeMyselfButton.setOnClickListener(v -> {
                if (!typeMyselfGuard.tryAcquire()) return;
                BabyRunSession current = session;
                // Typing practices the DISPLAY form (for the Python
                // calculator that is the learnable print() form, not the
                // internal safe-evaluator script). That form is shell-quoted
                // so pasting it cannot run a second command.
                String cmd = current != null ? current.displayCommand : null;
                if (current != null && current.isRunning()) {
                    current.cancel();
                }
                dismiss();
                proTerminalBridge.openInProTerminalToType(cmd);
            });
        }

        secondaryButton.setOnClickListener(v -> {
            if (!secondaryGuard.tryAcquire()) return;
            BabyRunSession current = session;
            if (current == null || current.isRunning()) return;
            confirmRun(current, () -> startExecution(
                current.title, current.iconResId, current.command, current.outputFormat,
                current.timeoutSeconds, current.displayName, current.sourceId));
        });

        primaryButton.setOnClickListener(v -> {
            if (!primaryGuard.tryAcquire()) return;
            BabyRunSession current = session;
            if (current != null && current.isRunning() && !current.isStopping()
                && isPackageRun(current) && current.hasStarted() && !current.isQueued()) {
                // Stopping a package command half-way can leave the package
                // system half-configured: say so before doing it.
                confirmStopInstall(current);
                return;
            }
            if (current != null && current.isRunning()) {
                if (current.isStopping()) return;
                current.cancel();
                if (current.isRunning()) {
                    // Stay open: the headline reads "Stopping safely…" until the run
                    // has really ended, then shows the stopped result.
                    primaryButton.setEnabled(false);
                    renderRunningState();
                    return;
                }
            }
            dismiss();
        });

        setOnDismissListener(dialog -> detachSession());
    }

    /**
     * Whether stopping this run can leave the package database half-done.
     * Decided by what the run really executes, not only by the output
     * format: a custom {@code pkg upgrade -y} is a package run too.
     */
    static boolean isPackageRun(@NonNull BabyRunSession run) {
        return run.outputFormat == BabyAction.OutputFormat.INSTALL
            || run.outputFormat == BabyAction.OutputFormat.UPDATE
            || BabyInterruptedRunStore.isPackageCommand(run.command);
    }

    /** Asks before stopping a package install/update that is really running. */
    private void confirmStopInstall(@NonNull BabyRunSession target) {
        if (stopConfirmDialog != null && stopConfirmDialog.isShowing()) return;
        Context ctx = getContext();
        AlertDialog dialog = new AlertDialog.Builder(ctx)
            .setTitle(R.string.baby_p2_stop_install_title)
            .setMessage(R.string.baby_p1_stop_install_warning)
            .setNegativeButton(R.string.baby_p2_stop_install_keep, null)
            .setPositiveButton(R.string.baby_runner_cancel, (d, which) -> {
                // It may have finished while the question was open.
                if (target.isRunning()) target.cancel();
                if (isShowing()) dismiss();
            })
            .create();
        dialog.setOnDismissListener(d -> {
            if (stopConfirmDialog == d) stopConfirmDialog = null;
        });
        stopConfirmDialog = dialog;
        dialog.show();
    }

    /**
     * Tells the screen reader about a STATE change (started, finished,
     * failed) once. Live output lines never come through here, so a long
     * install is not read out line by line.
     */
    private void announceState(@NonNull CharSequence text) {
        String value = text.toString();
        if (value.isEmpty() || value.equals(lastAnnouncement) || !isShowing()) return;
        lastAnnouncement = value;
        try {
            statusHeadlineView.announceForAccessibility(value);
        } catch (RuntimeException ignored) {
            // Accessibility must never break the sheet.
        }
    }

    /** Shows the repair offer for a failed package run. */
    private void showRepairOffer(@Nullable BabyErrorTranslator.TranslatedError error) {
        final String updateCommand = error != null && error.hasRepairAction()
            && !BabyInterruptedRunStore.REPAIR_COMMAND.equals(error.repairCommand)
            ? error.repairCommand : null;
        final boolean packageListRepair = updateCommand != null;
        recoveryButton.setVisibility(View.VISIBLE);
        recoveryButton.setText(packageListRepair
            ? R.string.baby_p2_repair_update_list
            : R.string.baby_p1_repair_action);
        recoveryButton.setOnClickListener(v -> {
            if (!recoveryGuard.tryAcquire()) return;
            if (!isShowing()) return;
            startRepairRun(updateCommand);
        });
        if (!packageListRepair) {
            repairDismissButton.setVisibility(View.VISIBLE);
            repairDismissButton.setOnClickListener(v -> {
                if (!recoveryGuard.tryAcquire()) return;
                BabyInterruptedRunStore.clearRepair(getContext());
                dismiss();
            });
        }
    }

    private void startRepairRun(@Nullable String updateCommand) {
        Context ctx = getContext();
        BabyRunSession created;
        try {
            if (updateCommand == null && repairStarter != null) {
                created = repairStarter.startRepair();
            } else if (updateCommand == null) {
                created = runSessionHost.startRunSession(
                    ctx.getString(R.string.baby_p1_repair_title),
                    R.drawable.ic_baby_sparkle,
                    BabyInterruptedRunStore.REPAIR_COMMAND,
                    BabyAction.OutputFormat.INSTALL,
                    BabyCommandExecutor.INSTALL_TIMEOUT_SECONDS,
                    null,
                    BabyInterruptedRunStore.REPAIR_SOURCE_ID);
            } else {
                created = runSessionHost.startRunSession(
                    ctx.getString(R.string.baby_p2_repair_update_list),
                    R.drawable.ic_baby_install,
                    updateCommand,
                    BabyAction.OutputFormat.UPDATE,
                    BabyCommandExecutor.INSTALL_TIMEOUT_SECONDS,
                    null,
                    "baby_repair_update");
            }
        } catch (RuntimeException e) {
            return;
        }
        bindSession(created);
    }

    /**
     * Starts a brand-new run session through the host and displays it.
     */
    public void startExecution(
        @NonNull String title,
        @DrawableRes int iconResId,
        @NonNull String command,
        @NonNull BabyAction.OutputFormat outputFormat,
        int timeoutSeconds,
        @Nullable String actionDisplayName,
        @Nullable String sourceId
    ) {
        // The same run asked for twice inside a moment (a double tap that got
        // past a button guard) starts once.
        String startKey = title + "\n" + command + "\n" + sourceId;
        long now = android.os.SystemClock.elapsedRealtime();
        if (startKey.equals(lastStartKey)
            && now - lastStartAt < BabySheetSupport.CLICK_GUARD_MS
            && session != null && session.isRunning()) {
            return;
        }
        lastStartKey = startKey;
        lastStartAt = now;
        // No safety block here: dangerous commands are confirmed by the
        // controller's danger gate before this sheet opens (and again by
        // the confirmation on sheet-internal re-runs), never silently
        // refused with a generic error.
        BabyRunSession created = runSessionHost.startRunSession(
            title, iconResId, command, outputFormat, timeoutSeconds, actionDisplayName, sourceId
        );
        bindSession(created);
    }

    /**
     * Shows the "what does this part do?" chips for the session's source
     * action. When the source has no catalog notes (installs, agent
     * setups), notes are derived from the command itself, so a
     * {@code pkg install} run explains its parts too. Hidden only when
     * neither source knows the command — it is still always visible.
     */
    private void bindTokens(@Nullable String sourceId, @Nullable String command) {
        java.util.List<BabyAction.TokenNote> notes = sourceId != null
            ? BabyActionCatalog.getTokenNotes(sourceId)
            : java.util.Collections.emptyList();
        if (notes.isEmpty()) {
            notes = BabyActionCatalog.getTokenNotesForCommand(command);
        }
        tokenChips.removeAllViews();
        tokenMeaningView.setVisibility(View.GONE);
        if (notes.isEmpty()) {
            tokensSection.setVisibility(View.GONE);
            return;
        }
        tokensSection.setVisibility(View.VISIBLE);
        Context ctx = getContext();
        float density = ctx.getResources().getDisplayMetrics().density;
        for (BabyAction.TokenNote note : notes) {
            com.google.android.material.chip.Chip chip =
                new com.google.android.material.chip.Chip(ctx);
            chip.setText(BabyActionCatalog.localizePlaceholders(ctx, note.token));
            chip.setCheckable(true);
            chip.setChipMinHeight(44 * density);
            chip.setEnsureMinTouchTargetSize(true);
            chip.setOnClickListener(v -> {
                tokenMeaningView.setText(note.meaningResId);
                tokenMeaningView.setVisibility(View.VISIBLE);
            });
            tokenChips.addView(chip);
        }
    }

    /** The live raw view shows at most this many trailing characters. */
    private static final int RAW_LIVE_TAIL_CHARS = 16 * 1024;
    /** At most one live raw refresh per this many milliseconds. */
    private static final long RAW_REFRESH_INTERVAL_MS = 300L;

    private int renderedRawRevision = -1;
    private boolean rawRefreshScheduled;
    private final Runnable rawRefresh = () -> {
        rawRefreshScheduled = false;
        refreshRawOutput();
    };

    /**
     * Re-draws the expanded raw view without re-rendering the whole output
     * on every flush: refreshes are throttled, skipped when nothing changed,
     * and only the tail is set while the run is live (the full text is
     * shown once it has finished).
     */
    private void scheduleRawRefresh() {
        if (rawRefreshScheduled) return;
        rawRefreshScheduled = true;
        rawOutputTextView.postDelayed(rawRefresh, RAW_REFRESH_INTERVAL_MS);
    }

    private void refreshRawOutput() {
        BabyRunSession current = session;
        if (current == null || !rawExpanded || !isShowing() || !current.isRunning()) return;
        int revision = current.getOutputRevision();
        if (revision == renderedRawRevision) return;
        renderedRawRevision = revision;
        rawOutputTextView.setText(current.getOutputTail(RAW_LIVE_TAIL_CHARS));
    }

    /** Collapses/expands the raw output block and swaps the toggle label. */
    private void setRawExpanded(boolean expanded) {
        rawExpanded = expanded;
        if (expanded && session != null && session.isRunning()) {
            renderedRawRevision = session.getOutputRevision();
            rawOutputTextView.setText(session.getOutputTail(RAW_LIVE_TAIL_CHARS));
        }
        rawScrollView.setVisibility(expanded ? View.VISIBLE : View.GONE);
        rawToggleView.setText(expanded
            ? R.string.baby_runner_raw_hide
            : R.string.baby_runner_raw_show);
    }

    /** Hides the storage meter and restores the summary's normal size. */
    private void resetSummaryChrome() {
        usageBar.setVisibility(View.GONE);
        summaryTextView.setTextSize(TypedValue.COMPLEX_UNIT_PX, defaultSummaryTextSizePx);
    }

    /**
     * The graduation row acts on the session, which would cancel a run
     * still in flight — so it is only offered once the run has finished
     * (and never when there is no Pro bridge or no session).
     */
    private void updateGraduationRow(boolean finished) {
        boolean show = finished && proTerminalBridge != null && session != null;
        graduationRow.setVisibility(show ? View.VISIBLE : View.GONE);
    }

    /**
     * Displays an existing session (live or finished) and shows the sheet.
     * Used when the user taps a chip on the session bar.
     */
    public void bindSession(@NonNull BabyRunSession newSession) {
        detachSession();
        this.session = newSession;
        newSession.addListener(sessionListener);

        actionIconView.setImageResource(newSession.iconResId);
        titleView.setText(newSession.title);
        commandTextView.setText(
            BabyActionCatalog.localizePlaceholders(getContext(), newSession.displayCommand));
        rawOutputTextView.setText(newSession.isRunning()
            ? newSession.getOutputTail(RAW_LIVE_TAIL_CHARS) : newSession.getOutputText());
        renderedRawRevision = newSession.getOutputRevision();
        primaryButton.setEnabled(true);
        setRawExpanded(false);
        resetSummaryChrome();

        bindTokens(newSession.sourceId, newSession.command);
        lastAnnouncement = null;
        repairDismissButton.setVisibility(View.GONE);
        recoveryButton.setVisibility(View.GONE);
        secondaryButton.setVisibility(View.GONE);

        if (newSession.isRunning()) {
            renderRunningState();
            if (newSession.outputFormat == BabyAction.OutputFormat.INSTALL
                && newSession.getLastLine() != null) {
                summaryTextView.setVisibility(View.VISIBLE);
                summaryTextView.setText(newSession.getLastLine());
            }
        } else if (newSession.getResult() != null) {
            renderResult(newSession.getResult());
        }

        if (!isShowing()) {
            show();
        }
    }

    /**
     * Shows a calm 1-tap install prompt (for example when Python is not yet installed).
     */
    public void showInstallPrompt(
        @NonNull String title,
        @DrawableRes int iconResId,
        @NonNull String friendlyMessage,
        @NonNull String packageName,
        @NonNull String displayToolName
    ) {
        detachSession();
        lastAnnouncement = null;
        repairDismissButton.setVisibility(View.GONE);

        String promptCommand = BabyActionCatalog.buildPackageInstallCommand(packageName);

        actionIconView.setImageResource(iconResId);
        titleView.setText(title);
        commandTextView.setText(promptCommand);
        rawOutputTextView.setText("");
        bindTokens(null, promptCommand);
        updateGraduationRow(false);

        progressView.setVisibility(View.GONE);
        statusIconView.setVisibility(View.VISIBLE);
        statusIconView.setImageResource(R.drawable.ic_baby_install);
        ImageViewCompat.setImageTintList(
            statusIconView,
            ColorStateList.valueOf(ContextCompat.getColor(getContext(), R.color.baby_primary))
        );
        statusHeadlineView.setText(title);
        statusHeadlineView.setTextColor(ContextCompat.getColor(getContext(), R.color.baby_text_primary));
        summaryTextView.setVisibility(View.VISIBLE);
        summaryTextView.setText(friendlyMessage);
        resetSummaryChrome();
        setRawExpanded(false);

        recoveryButton.setVisibility(View.VISIBLE);
        recoveryButton.setText(R.string.baby_runner_install_now);
        recoveryButton.setOnClickListener(v -> confirmAndInstall(
            displayToolName,
            packageName
        ));

        secondaryButton.setVisibility(View.GONE);
        primaryButton.setText(R.string.baby_runner_close);

        if (!isShowing()) {
            show();
        }
    }

    private void renderRunningState() {
        progressView.setVisibility(View.VISIBLE);
        statusIconView.setVisibility(View.GONE);
        BabyRunSession current = session;
        if (current != null && current.isStopping()) {
            statusHeadlineView.setText(R.string.baby_p1_runner_stopping);
        } else if (current != null && current.isQueued()) {
            String waitingFor = current.getWaitingForTitle();
            if (waitingFor != null) {
                statusHeadlineView.setText(
                    getContext().getString(R.string.baby_p1_runner_waiting_for, waitingFor));
            } else {
                statusHeadlineView.setText(R.string.baby_p1_runner_waiting);
            }
        } else {
            statusHeadlineView.setText(R.string.baby_runner_running);
        }
        statusHeadlineView.setTextColor(ContextCompat.getColor(getContext(), R.color.baby_text_primary));
        summaryTextView.setText("");
        summaryTextView.setVisibility(View.GONE);
        resetSummaryChrome();
        primaryButton.setText(R.string.baby_runner_cancel);
        updateGraduationRow(false);
        announceState(statusHeadlineView.getText());
    }

    private void renderResult(@NonNull BabyCommandExecutor.ExecutionResult result) {
        primaryButton.setEnabled(true);
        rawOutputTextView.removeCallbacks(rawRefresh);
        rawRefreshScheduled = false;
        try {
            renderResultUnsafe(result);
        } catch (RuntimeException e) {
            // A result the formatter cannot read must never crash the sheet or
            // leave it spinning: show a plain failure with whatever output exists.
            renderResultFallback(result);
        }
    }

    private void renderResultFallback(@NonNull BabyCommandExecutor.ExecutionResult result) {
        progressView.setVisibility(View.GONE);
        statusIconView.setVisibility(View.VISIBLE);
        statusIconView.setImageResource(R.drawable.ic_baby_error);
        int tint = ContextCompat.getColor(getContext(), R.color.baby_error);
        ImageViewCompat.setImageTintList(statusIconView, ColorStateList.valueOf(tint));
        statusHeadlineView.setText(R.string.baby_runner_error_title);
        statusHeadlineView.setTextColor(tint);
        summaryTextView.setVisibility(View.VISIBLE);
        summaryTextView.setText(R.string.baby_error_generic);
        String raw;
        try {
            raw = BabyOutputFormatter.stripAnsi(result.getCombinedOutput()).trim();
        } catch (RuntimeException ignored) {
            raw = "";
        }
        if (raw.isEmpty()) rawOutputTextView.setText(R.string.baby_runner_empty_output);
        else rawOutputTextView.setText(raw);
        setRawExpanded(true);
        recoveryButton.setVisibility(View.GONE);
        repairDismissButton.setVisibility(View.GONE);
        secondaryButton.setVisibility(session != null ? View.VISIBLE : View.GONE);
        primaryButton.setText(R.string.baby_runner_close);
        updateGraduationRow(true);
        announceState(getContext().getString(R.string.baby_runner_error_title));
    }

    private void renderResultUnsafe(@NonNull BabyCommandExecutor.ExecutionResult result) {
        BabyRunSession current = session;
        if (current != null) {
            // The user is looking at the finished result right now, so the
            // session bar must not keep a stale "finished" chip for it.
            current.markFinishedSeen();
        }
        updateGraduationRow(true);
        BabyAction.OutputFormat format = current != null ? current.outputFormat : BabyAction.OutputFormat.GENERIC;
        String displayName = current != null ? current.displayName : null;

        String combinedClean = BabyOutputFormatter.stripAnsi(result.getCombinedOutput()).trim();
        if (combinedClean.isEmpty()) {
            rawOutputTextView.setText(R.string.baby_runner_empty_output);
        } else {
            rawOutputTextView.setText(combinedClean);
        }

        if (result.isSuccess()) {
            BabyOutputFormatter.ParsedSummary summary = BabyOutputFormatter.parse(
                format, result.stdout, result.stderr, result.exitCode
            );
            String friendlyText = BabyOutputFormatter.formatForDisplay(
                getContext(), summary, displayName
            );

            progressView.setVisibility(View.GONE);
            statusIconView.setVisibility(View.VISIBLE);
            statusIconView.setImageResource(R.drawable.ic_baby_check);
            ImageViewCompat.setImageTintList(
                statusIconView,
                ColorStateList.valueOf(ContextCompat.getColor(getContext(), R.color.baby_success))
            );
            statusHeadlineView.setText(R.string.baby_runner_done);
            statusHeadlineView.setTextColor(ContextCompat.getColor(getContext(), R.color.baby_success));
            summaryTextView.setVisibility(View.VISIBLE);
            summaryTextView.setText(friendlyText);
            if (summary.kind == BabyOutputFormatter.SummaryKind.DEVICE_INFO) {
                // The free-space answer is the hero of its sheet: bigger
                // type, and the used percent as a meter (warning colour
                // once the phone is nearly full).
                summaryTextView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 19f);
                if (summary.usedPercent >= 0) {
                    usageBar.setVisibility(View.VISIBLE);
                    usageBar.setProgressCompat(summary.usedPercent, false);
                    usageBar.setIndicatorColor(ContextCompat.getColor(
                        getContext(),
                        summary.usedPercent >= 90
                            ? R.color.baby_warning
                            : R.color.baby_primary));
                } else {
                    usageBar.setVisibility(View.GONE);
                }
            } else {
                resetSummaryChrome();
            }

            recoveryButton.setVisibility(View.GONE);
            repairDismissButton.setVisibility(View.GONE);
            secondaryButton.setVisibility(View.VISIBLE);
            primaryButton.setText(R.string.baby_runner_close);

            announceState(getContext().getString(R.string.baby_runner_done) + ". " + friendlyText);
            performSuccessHaptic();
        } else {
            BabyErrorTranslator.TranslatedError error = BabyErrorTranslator.classify(result);
            showErrorState(error, combinedClean);
        }
    }

    @StringRes
    private static int packageCutShortMessage(@NonNull BabyErrorTranslator.ErrorCategory category) {
        switch (category) {
            case TIMEOUT:
                return R.string.baby_p2_error_timeout_package;
            case KILLED_BY_SYSTEM:
                return R.string.baby_p2_error_killed_package;
            default:
                return R.string.baby_p2_error_cancelled_package;
        }
    }

    private void showErrorState(
        @NonNull BabyErrorTranslator.TranslatedError error,
        @NonNull String rawOutput
    ) {
        progressView.setVisibility(View.GONE);
        statusIconView.setVisibility(View.VISIBLE);

        boolean isWarning = error.category == BabyErrorTranslator.ErrorCategory.NETWORK_UNREACHABLE
            || error.category == BabyErrorTranslator.ErrorCategory.NETWORK_PERMISSION
            || error.category == BabyErrorTranslator.ErrorCategory.TIMEOUT
            || error.category == BabyErrorTranslator.ErrorCategory.BOOTSTRAP_NOT_READY
            || error.category == BabyErrorTranslator.ErrorCategory.CANCELLED;

        statusIconView.setImageResource(isWarning ? R.drawable.ic_baby_warning : R.drawable.ic_baby_error);
        int tintColor = ContextCompat.getColor(
            getContext(),
            isWarning ? R.color.baby_warning : R.color.baby_error
        );
        ImageViewCompat.setImageTintList(statusIconView, ColorStateList.valueOf(tintColor));

        statusHeadlineView.setText(R.string.baby_runner_error_title);
        statusHeadlineView.setTextColor(tintColor);

        BabyRunSession failed = session;
        // A package command that was cut short (timeout, stop, Android killing it) can
        // leave the package system half-done: never tell the user to "just try again"
        // without the Repair button next to it. Decided from the command that ran.
        boolean packageRun = failed != null && isPackageRun(failed);
        boolean cutShort = packageRun && (error.category == BabyErrorTranslator.ErrorCategory.TIMEOUT
            || error.category == BabyErrorTranslator.ErrorCategory.CANCELLED
            || error.category == BabyErrorTranslator.ErrorCategory.KILLED_BY_SYSTEM);
        String friendlyMessage = cutShort
            ? getContext().getString(packageCutShortMessage(error.category))
            : BabyErrorTranslator.getFriendlyMessage(getContext(), error);
        summaryTextView.setVisibility(View.VISIBLE);
        summaryTextView.setText(friendlyMessage);
        resetSummaryChrome();
        // On failure the raw detail IS the explanation — open it instead
        // of leaving the beginner with only the friendly line.
        setRawExpanded(true);

        if (rawOutput.isEmpty()) {
            rawOutputTextView.setText(R.string.baby_runner_empty_output);
        } else {
            rawOutputTextView.setText(rawOutput);
        }

        repairDismissButton.setVisibility(View.GONE);
        // The persisted marker says a package command was cut short earlier:
        // offer the repair even when this particular error does not name it.
        boolean pendingRepair = cutShort || (packageRun
            && BabyInterruptedRunStore.getPendingRepair(getContext()) != null);
        if (error.hasInstallAction() && error.suggestedPackage != null) {
            final String pkg = error.suggestedPackage;
            recoveryButton.setVisibility(View.VISIBLE);
            recoveryButton.setText(R.string.baby_runner_install_now);
            recoveryButton.setOnClickListener(v -> confirmAndInstall(pkg, pkg));
        } else if (error.hasRepairAction() || pendingRepair) {
            showRepairOffer(error);
        } else {
            recoveryButton.setVisibility(View.GONE);
        }

        // The re-run button restarts the bound session; with no session
        // bound it would be a dead button, so keep it hidden then.
        secondaryButton.setVisibility(session != null ? View.VISIBLE : View.GONE);
        primaryButton.setText(R.string.baby_runner_close);
        updateGraduationRow(true);
        announceState(getContext().getString(R.string.baby_runner_error_title) + ". " + friendlyMessage);
    }

    /**
     * Installing downloads data and can take minutes, so the one-tap
     * "Install now" asks first, exactly like the Tool Installer does.
     */
    private void confirmAndInstall(@NonNull String displayName, @NonNull String packageName) {
        if (!recoveryGuard.tryAcquire()) return;
        final String command;
        try {
            command = BabyActionCatalog.buildPackageInstallCommand(packageName);
        } catch (IllegalArgumentException e) {
            return;
        }
        if (installConfirmDialog != null && installConfirmDialog.isShowing()) return;
        Context ctx = getContext();
        AlertDialog dialog = new AlertDialog.Builder(ctx)
            .setTitle(ctx.getString(R.string.baby_install_confirm_title, displayName))
            .setMessage(R.string.baby_install_confirm_message)
            .setNegativeButton(R.string.baby_install_confirm_cancel, null)
            .setPositiveButton(R.string.baby_runner_install_now, (d, which) -> {
                if (!isShowing()) return;
                startExecution(
                    displayName,
                    R.drawable.ic_baby_install,
                    command,
                    BabyAction.OutputFormat.INSTALL,
                    BabyCommandExecutor.INSTALL_TIMEOUT_SECONDS,
                    displayName,
                    "install:" + packageName
                );
            })
            .create();
        dialog.setOnDismissListener(d -> {
            if (installConfirmDialog == d) installConfirmDialog = null;
        });
        installConfirmDialog = dialog;
        dialog.show();
    }

    @Override
    protected void onStart() {
        super.onStart();
        BabySheetSupport.expand(this);
    }

    @Override
    public void dismiss() {
        if (installConfirmDialog != null && installConfirmDialog.isShowing()) {
            installConfirmDialog.dismiss();
        }
        installConfirmDialog = null;
        if (stopConfirmDialog != null && stopConfirmDialog.isShowing()) {
            stopConfirmDialog.dismiss();
        }
        stopConfirmDialog = null;
        super.dismiss();
    }

    private void detachSession() {
        rawOutputTextView.removeCallbacks(rawRefresh);
        rawRefreshScheduled = false;
        renderedRawRevision = -1;
        if (session != null) {
            session.removeListener(sessionListener);
            session = null;
        }
    }

    private void performSuccessHaptic() {
        View decor = getWindow() != null ? getWindow().getDecorView() : null;
        if (decor == null) return;
        int feedback = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
            ? HapticFeedbackConstants.CONFIRM
            : HapticFeedbackConstants.VIRTUAL_KEY;
        decor.performHapticFeedback(feedback);
    }
}
