package com.termux.app.baby;

import android.app.Dialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.os.Bundle;
import android.os.SystemClock;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.widget.ImageViewCompat;
import androidx.lifecycle.Lifecycle;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;
import com.termux.R;

import java.util.ArrayList;
import java.util.List;

/**
 * Main UI controller for Baby Mode Home ({@code view_baby_home.xml}).
 *
 * <p>Easy Mode's contract (redesign): beginners LEARN commands by using them,
 * and advanced users get one-tap shortcuts. The home grid is therefore a
 * pinned set of real commands — catalog actions and user-registered custom
 * commands — where every card shows its command, cards grow more
 * command-forward as their run count rises, and the "next to learn" slot
 * walks the curriculum. Sheets (Runner, Catalog, Quick Note, Tool
 * Installer) and the Pro handoff hang off this controller.
 */
public final class BabyModeController implements BabyCommandRunnerSheet.RunSessionHost {

    /**
     * Callbacks implemented by {@code TermuxActivity} to coordinate Baby/Pro mode switching.
     */
    public interface HostCallbacks {
        /**
         * Switches the UI to Pro Terminal mode, optionally sending a command into the active
         * terminal session.
         */
        void onSwitchToProMode(@Nullable String optionalCommandToRun);

        /**
         * Switches to Pro Terminal mode and TYPES the command without running
         * it — the user presses Enter themselves.
         */
        default void onTypeInProMode(@Nullable String commandToType) {
            onSwitchToProMode(commandToType);
        }

        /**
         * An agent from the installer is about to start in the Pro Terminal
         * (the attach button uses it to pick that agent's path notation).
         */
        default void onAgentLaunched(@NonNull String agentId) {
        }

        /**
         * Opens Termux Settings.
         */
        void onOpenSettings();

        /**
         * The set of tracked run sessions changed (started, output, finished) —
         * the host refreshes the session bar.
         */
        default void onRunSessionsChanged() {
        }

        /**
         * The user tapped the "Needs repair" status on Easy Home: lead into
         * the confirmed repair flow.
         */
        default void onRepairRequested() {
        }
    }

    /** Run count at which a card promotes its command to the primary line. */
    static final int MASTERY_RUN_COUNT = 3;

    private final AppCompatActivity activity;
    private final View babyHomeRoot;
    private final HostCallbacks hostCallbacks;
    private final BabyCommandExecutor executor;
    private final BabyRunSessionRegistry runSessionRegistry;

    private final BabyCommandExecutor.ProTerminalBridge proTerminalBridge =
        new BabyCommandExecutor.ProTerminalBridge() {
            @Override
            public void openInProTerminal(@Nullable String commandToRun) {
                hostCallbacks.onSwitchToProMode(commandToRun);
            }

            @Override
            public void openInProTerminalToType(@Nullable String commandToType) {
                hostCallbacks.onTypeInProMode(commandToType);
            }
        };

    private final View headerRow;
    private View statusBadge;
    private boolean needsRepair;
    private final ImageView statusIconView;
    private final TextView statusTextView;
    private final LinearLayout gridContainer;
    private int gridColumns;
    private final View homeEmptyView;
    private final View nextSection;
    private final View nextCardRoot;
    private final MaterialButton findActionButton;
    @Nullable
    private final View repairBanner;
    @Nullable
    private final TextView repairText;
    @Nullable
    private final View repairActionButton;
    @Nullable
    private final View repairDismissButton;
    private final BabyRunSessions runSessions;
    /** The open installer sheet, so run changes can refresh its "installing" rows. */
    @Nullable
    private BabyToolInstallerSheet installerSheet;

    @Nullable
    private Dialog activeSheet;

    /** Which sheet {@link #activeSheet} is, so it can be re-opened after recreation. */
    private static final int SHEET_NONE = 0;
    private static final int SHEET_HELPER = 1;
    private static final int SHEET_INSTALLER = 2;
    private static final int SHEET_NOTE = 3;
    private static final int SHEET_RUNNER = 4;
    private int activeSheetKind = SHEET_NONE;
    /** Run session shown by the runner sheet (valid while the kind is SHEET_RUNNER). */
    private long activeRunSessionId = -1L;

    private static final String STATE_SHEET_KIND = "baby_sheet_kind";
    private static final String STATE_SHEET_RUN_ID = "baby_sheet_run_id";
    private static final String STATE_CUSTOM_OPEN = "baby_custom_open";
    private static final String STATE_CUSTOM_LABEL = "baby_custom_label";
    private static final String STATE_CUSTOM_COMMAND = "baby_custom_command";
    private static final String STATE_INPUT_ACTION = "baby_input_action";
    private static final String STATE_INPUT_TEXT = "baby_input_text";

    /** Live input fields of dialogs whose drafts survive activity recreation. */
    @Nullable
    private EditText customLabelField;
    @Nullable
    private EditText customCommandField;
    @Nullable
    private EditText actionInputField;
    @Nullable
    private String actionInputActionId;

    /** Tap debounce for grid cards (a double-tap must not run a command twice). */
    private static final long CARD_TAP_DEBOUNCE_MS = 700L;
    private long lastCardTapUptime;
    @Nullable
    private String lastCardTapId;
    /** Confirm dialogs currently up, by command: at most one per command. */
    private final java.util.Set<String> pendingConfirmKeys = new java.util.HashSet<>();

    private boolean hasAnimatedEntrance = false;
    private boolean environmentReady;

    /** Registry listener, kept in a field so destroy() can unregister it. */
    private final BabyRunSessionRegistry.Listener registryListener;
    /** Snapshot of "id=state" pairs last forwarded to the host's session bar. */
    private String lastForwardedSessionStates = "";
    /** AlertDialogs currently shown by this controller, for teardown. */
    private final java.util.List<AlertDialog> activeDialogs = new java.util.ArrayList<>();

    public BabyModeController(
        @NonNull AppCompatActivity activity,
        @NonNull View babyHomeRoot,
        @NonNull HostCallbacks hostCallbacks
    ) {
        this(activity, babyHomeRoot, hostCallbacks,
            new BabyRunSessions(activity.getApplicationContext()));
    }

    public BabyModeController(
        @NonNull AppCompatActivity activity,
        @NonNull View babyHomeRoot,
        @NonNull HostCallbacks hostCallbacks,
        @NonNull BabyRunSessions runSessions
    ) {
        this.activity = activity;
        this.babyHomeRoot = babyHomeRoot;
        this.hostCallbacks = hostCallbacks;
        this.runSessions = runSessions;
        this.executor = runSessions.executor;
        this.runSessionRegistry = runSessions.registry;

        this.headerRow = babyHomeRoot.findViewById(R.id.baby_home_header_row);
        this.statusBadge = babyHomeRoot.findViewById(R.id.baby_home_status_badge);
        this.statusIconView = babyHomeRoot.findViewById(R.id.baby_home_status_icon);
        this.statusTextView = babyHomeRoot.findViewById(R.id.baby_home_status_text);
        this.gridContainer = babyHomeRoot.findViewById(R.id.baby_action_grid);
        // Termux handles rotation and multi-window resizing without recreation.
        gridContainer.addOnLayoutChangeListener((v, l, t, r, b, oldL, oldT, oldR, oldB) -> {
            if (r - l != oldR - oldL && gridColumns != homeColumnCount()) {
                gridContainer.post(() -> {
                    if (gridContainer.isAttachedToWindow() && gridColumns != homeColumnCount()) buildGrid();
                });
            }
        });
        this.homeEmptyView = babyHomeRoot.findViewById(R.id.baby_home_empty);
        this.nextSection = babyHomeRoot.findViewById(R.id.baby_next_section);
        this.nextCardRoot = babyHomeRoot.findViewById(R.id.baby_next_card);
        this.findActionButton = babyHomeRoot.findViewById(R.id.baby_home_find_action_button);
        this.repairBanner = babyHomeRoot.findViewById(R.id.baby_home_repair_banner);
        this.repairText = babyHomeRoot.findViewById(R.id.baby_home_repair_text);
        this.repairActionButton = babyHomeRoot.findViewById(R.id.baby_home_repair_action);
        this.repairDismissButton = babyHomeRoot.findViewById(R.id.baby_home_repair_dismiss);

        this.environmentReady = executor.isBootstrapReady();

        registryListener = () -> {
            StringBuilder snapshot = new StringBuilder();
            for (BabyRunSession session : runSessionRegistry.getSessions()) {
                snapshot.append(session.id).append('=').append(session.getState()).append(';');
            }
            if (!snapshot.toString().equals(lastForwardedSessionStates)) {
                lastForwardedSessionStates = snapshot.toString();
                buildGrid();
                refreshInstallerSheet();
                hostCallbacks.onRunSessionsChanged();
            }
            // Hidden/closed runs change hasRunning() and the pending repair
            // without changing the visible snapshot; the banner is cheap.
            updateRepairBanner();
        };
        runSessionRegistry.addListener(registryListener);

        findActionButton.setOnClickListener(v -> openCommandHelper());
        if (repairActionButton != null) {
            repairActionButton.setOnClickListener(v -> startRepairFromBanner());
        }
        if (repairDismissButton != null) {
            repairDismissButton.setOnClickListener(v -> {
                runSessions.dismissRepair();
                updateRepairBanner();
            });
        }
        MaterialButton addCustomButton = babyHomeRoot.findViewById(R.id.baby_add_custom_button);
        addCustomButton.setOnClickListener(v -> showAddCustomDialog());

        buildGrid();
        updateStatusBadge();
    }

    /**
     * Rebuilds the home grid (pins may have changed) and updates the
     * readiness banner.
     */
    public void refreshState() {
        if (executor.isBootstrapReady()) {
            this.environmentReady = true;
        } else if (this.environmentReady && !executor.isPrefixPresent()) {
            // The environment was wiped while the app is running (the user
            // removed $PREFIX in Pro mode, or a reset ran): stop claiming
            // "ready" so the home returns to the preparing state instead of
            // every card failing with bootstrap-missing errors.
            this.environmentReady = false;
        }
        buildGrid();
        updateStatusBadge();
        updateRepairBanner();
    }

    /**
     * Allows {@code TermuxActivity} to update the preparing banner while
     * bootstrap is installing versus ready.
     */
    public void setEnvironmentReady(boolean ready) {
        this.environmentReady = ready;
        if (ready) this.needsRepair = false;
        updateStatusBadge();
    }

    /**
     * The environment is not ready and nothing is installing: the shell is
     * broken. Easy Home then says so and offers the repair instead of an
     * endless "Getting ready…".
     */
    public void setNeedsRepair(boolean needsRepair) {
        this.needsRepair = needsRepair && !environmentReady;
        updateStatusBadge();
    }

    /**
     * Shows the Baby Mode Home view and runs a gentle staggered entrance animation once.
     */
    public void showBabyHome() {
        babyHomeRoot.setVisibility(View.VISIBLE);
        refreshState();
        if (!hasAnimatedEntrance) {
            hasAnimatedEntrance = true;
            animateCardEntranceIfEnabled();
        }
    }

    /**
     * Hides the Baby Mode Home view (when switching to Pro Terminal mode).
     */
    public void hideBabyHome() {
        // Anything still open belongs to Easy Home: a confirm dialog left up
        // would start a run behind the terminal the user just switched to.
        dismissActiveDialogs();
        dismissActiveSheet();
        babyHomeRoot.setVisibility(View.GONE);
    }

    public boolean isBabyHomeVisible() {
        return babyHomeRoot.getVisibility() == View.VISIBLE;
    }

    /**
     * Opens the command catalog (formerly "Find an action"): every catalog
     * item with its real command, pinnable to the home grid, plus the note
     * utility.
     */
    public void openCommandHelper() {
        if (!isEasyShowable()) return;
        dismissActiveSheet();
        BabyCommandHelperSheet sheet = new BabyCommandHelperSheet(
            activity,
            new BabyCommandHelperSheet.OnRecipeSelectedListener() {
                @Override
                public void onRecipeRun(@NonNull BabyAction action, @Nullable String resolvedCommand) {
                    if (action.actionType == BabyAction.ActionType.TOOL_INSTALLER) {
                        openToolInstaller();
                    } else if (action.actionType == BabyAction.ActionType.QUICK_NOTE) {
                        openQuickNote();
                    } else if (resolvedCommand != null) {
                        runCommandInSheet(
                            activity.getString(action.titleResId),
                            action.iconResId,
                            resolvedCommand,
                            action.outputFormat,
                            action.timeoutSeconds,
                            activity.getString(action.titleResId),
                            action.id
                        );
                    } else {
                        // The catalog asked for the Python install prompt.
                        runAction(action);
                    }
                }

                @Override
                public boolean isPythonInstalled() {
                    return executor.isBinaryInstalled("python3");
                }

                @Override
                public void onNoteRequested() {
                    openQuickNote();
                }

                @Override
                public void onPinsChanged() {
                    buildGrid();
                }
            }
        );
        setActiveSheet(sheet, SHEET_HELPER);
        sheet.show();
    }

    /**
     * Opens the guided 1-tap Tool Installer sheet.
     */
    public void openToolInstaller() {
        if (!isEasyShowable()) return;
        dismissActiveSheet();
        BabyToolInstallerSheet sheet = new BabyToolInstallerSheet(
            activity,
            executor,
            new BabyToolInstallerSheet.OnToolActionListener() {
                @Override
                public void onInstallTool(@NonNull BabyActionCatalog.ToolSpec tool) {
                    String toolName = activity.getString(tool.nameResId);
                    runCommandInSheet(
                        activity.getString(R.string.baby_installer_install) + " " + toolName,
                        tool.iconResId,
                        tool.buildInstallCommand(),
                        BabyAction.OutputFormat.INSTALL,
                        BabyCommandExecutor.INSTALL_TIMEOUT_SECONDS,
                        toolName,
                        "install:" + tool.packageName,
                        true
                    );
                }

                @Override
                public void onTryTool(@NonNull BabyActionCatalog.ToolSpec tool) {
                    if (tool.tryCommand == null) return;
                    String toolName = activity.getString(tool.nameResId);
                    runCommandInSheet(
                        toolName,
                        tool.iconResId,
                        tool.tryCommand,
                        tool.tryOutputFormat,
                        BabyCommandExecutor.DEFAULT_TIMEOUT_SECONDS,
                        toolName,
                        "try:" + tool.packageName,
                        true
                    );
                }

                @Override
                public void onInstallAgent(@NonNull BabyActionCatalog.AgentSpec agent) {
                    String agentName = activity.getString(agent.nameResId);
                    runCommandInSheet(
                        activity.getString(R.string.baby_installer_install) + " " + agentName,
                        agent.iconResId,
                        agent.installCommand,
                        BabyAction.OutputFormat.INSTALL,
                        BabyCommandExecutor.AGENT_INSTALL_TIMEOUT_SECONDS,
                        agentName,
                        "agent:" + agent.id,
                        // agy runs Google's installer as administrator inside
                        // Debian. Its own confirm names that. If the command
                        // also matches a danger word, ask again.
                        !BabyActionCatalog.AGENT_AGY.equals(agent.id)
                    );
                }

                @Override
                public void onLaunchAgent(@NonNull BabyActionCatalog.AgentSpec agent) {
                    // Agents are interactive TUIs: run them in the Pro Terminal session.
                    if (!isEasyInteractive()) return;
                    hostCallbacks.onAgentLaunched(agent.id);
                    hostCallbacks.onSwitchToProMode(agent.launchCommand);
                }
            }
        );
        installerSheet = sheet;
        sheet.setInstallingChecker(src -> findRunningSessionForSource(src) != null);
        setActiveSheet(sheet, SHEET_INSTALLER);
        sheet.show();
    }

    /**
     * Opens the Quick Note sheet.
     */
    public void openQuickNote() {
        if (!isEasyShowable()) return;
        dismissActiveSheet();
        BabyQuickNoteSheet sheet = new BabyQuickNoteSheet(activity, this::refreshState);
        setActiveSheet(sheet, SHEET_NOTE);
        sheet.show();
    }

    /**
     * Executes any {@link BabyAction} from the home grid or external trigger.
     */
    public void runAction(@NonNull BabyAction action) {
        if (!isEasyShowable()) return;
        switch (action.actionType) {
            case TOOL_INSTALLER:
                openToolInstaller();
                break;
            case QUICK_NOTE:
                openQuickNote();
                break;
            case COMMAND_WITH_INPUT:
                if (BabyActionCatalog.needsPythonInstallFirst(
                    action, executor.isBinaryInstalled("python3"))) {
                    showPythonMissing(action);
                    break;
                }
                showInputDialog(action);
                break;
            case TRY_PYTHON:
                handleTryPython(action);
                break;
            case DIRECT_COMMAND:
            default:
                if (action.commandTemplate != null) {
                    runCommandInSheet(
                        activity.getString(action.titleResId),
                        action.iconResId,
                        action.commandTemplate,
                        action.outputFormat,
                        action.timeoutSeconds,
                        activity.getString(action.titleResId),
                        action.id
                    );
                }
                break;
        }
    }

    /** Runs a user-registered custom shortcut command. */
    public void runCustomCommand(@NonNull BabyCustomCommand custom) {
        if (!isEasyShowable()) return;
        // Only the TIMEOUT follows the command: a package manager killed after
        // 20 s leaves dpkg half-done (round-3 A HIGH-1). The output format stays
        // GENERIC so the user's output is visible; INSTALL would replace it with
        // "<name> is ready to use!" even for `pkg list-installed` (round-4 M-1).
        final boolean pkg = BabyInterruptedRunStore.isLongRunningCommand(custom.command);
        confirmCommand(custom.label, custom.command, true, () -> openRunnerSheet(
            custom.label, R.drawable.ic_baby_terminal, custom.command,
            BabyAction.OutputFormat.GENERIC,
            pkg ? BabyCommandExecutor.INSTALL_TIMEOUT_SECONDS
                : BabyCommandExecutor.DEFAULT_TIMEOUT_SECONDS,
            custom.label, custom.id));
    }

    private void confirmCommand(String title, String command, boolean custom, Runnable onConfirmed) {
        if (!isEasyShowable()) return;
        confirmCommandChecked(title, command, custom, onConfirmed);
    }

    /**
     * The confirm flow without the Easy Home gate. Callers gate on what fits
     * their entry point: Home cards need Easy Home; a tap inside a visible
     * runner sheet (also one opened from a Pro-mode chip) needs only the sheet.
     */
    private void confirmCommandChecked(String title, String command, boolean custom, Runnable onConfirmed) {
        if (!canShowUi()) return;
        String danger = dangerMatch(command);
        if (danger != null) {
            showDangerConfirmDialog(danger, command, onConfirmed);
        } else if (custom) {
            // One confirm per command: a double-tap on a custom card must not
            // stack two dialogs that would run a side-effecting command twice.
            final String key = "custom:" + command;
            if (!pendingConfirmKeys.add(key)) return;
            AlertDialog dialog = new AlertDialog.Builder(activity)
                .setTitle(title)
                .setMessage(activity.getString(R.string.baby_custom_confirm_run, command))
                .setNegativeButton(R.string.baby_helper_input_cancel, null)
                .setPositiveButton(R.string.baby_helper_run, (d, which) -> onConfirmed.run())
                .create();
            if (!showTracked(dialog, () -> pendingConfirmKeys.remove(key))) {
                pendingConfirmKeys.remove(key);
            }
        } else {
            onConfirmed.run();
        }
    }

    /**
     * Detaches this activity's views and listeners. The app continues tracking active runs.
     */
    public void destroy() {
        runSessionRegistry.removeListener(registryListener);
        dismissActiveDialogs();
        dismissActiveSheet();
    }

    /** False once the host activity is going away: no window may be added then. */
    private boolean canShowUi() {
        return !activity.isFinishing() && !activity.isDestroyed();
    }

    /**
     * True only while Easy Home is on screen AND the activity is resumed. Every
     * entry point a tap can reach (cards, re-run, repair, sheets) checks this, so
     * a gesture that also switched to Pro, or a late callback after the user
     * left, can never run a command or open a sheet over the terminal.
     */
    private boolean isEasyInteractive() {
        return canShowUi() && isBabyHomeVisible()
            && activity.getLifecycle().getCurrentState().isAtLeast(Lifecycle.State.RESUMED);
    }

    /**
     * Like {@link #isEasyInteractive()} but also true while the activity is only
     * started (state restoration runs before the first resume).
     */
    private boolean isEasyShowable() {
        return canShowUi() && isBabyHomeVisible()
            && activity.getLifecycle().getCurrentState().isAtLeast(Lifecycle.State.STARTED);
    }

    /**
     * Shows a dialog and registers it for teardown in destroy(). Returns
     * false (and shows nothing) when the activity is already finishing, so a
     * late callback can never throw BadTokenException.
     */
    private boolean showTracked(@NonNull AlertDialog dialog, @Nullable Runnable onDismiss) {
        if (!canShowUi()) return false;
        activeDialogs.add(dialog);
        dialog.setOnDismissListener(d -> {
            activeDialogs.remove(dialog);
            if (onDismiss != null) onDismiss.run();
        });
        try {
            dialog.show();
        } catch (RuntimeException e) {
            activeDialogs.remove(dialog);
            return false;
        }
        return true;
    }

    private void dismissActiveDialogs() {
        for (AlertDialog dialog : new java.util.ArrayList<>(activeDialogs)) {
            if (dialog.isShowing()) dialog.dismiss();
        }
        activeDialogs.clear();
        pendingConfirmKeys.clear();
        customLabelField = null;
        customCommandField = null;
        actionInputField = null;
        actionInputActionId = null;
    }

    private void setActiveSheet(@NonNull Dialog sheet, int kind) {
        activeSheet = sheet;
        activeSheetKind = kind;
        if (kind != SHEET_RUNNER) activeRunSessionId = -1L;
    }

    /**
     * Writes what must survive an activity recreation (language change, font
     * scale, dark mode, process restore): which sheet is open and any text
     * the user was typing into the add-command / action-input dialogs.
     */
    public void saveState(@NonNull Bundle out) {
        boolean sheetShowing = activeSheet != null && activeSheet.isShowing();
        out.putInt(STATE_SHEET_KIND, sheetShowing ? activeSheetKind : SHEET_NONE);
        out.putLong(STATE_SHEET_RUN_ID, activeRunSessionId);
        if (customLabelField != null && customCommandField != null) {
            out.putBoolean(STATE_CUSTOM_OPEN, true);
            out.putString(STATE_CUSTOM_LABEL, customLabelField.getText().toString());
            out.putString(STATE_CUSTOM_COMMAND, customCommandField.getText().toString());
        }
        if (actionInputField != null && actionInputActionId != null) {
            out.putString(STATE_INPUT_ACTION, actionInputActionId);
            out.putString(STATE_INPUT_TEXT, actionInputField.getText().toString());
        }
    }

    /**
     * Re-opens what {@link #saveState} recorded. Runs after the first layout
     * pass so windows attach to a live activity; does nothing unless Easy
     * Home is the visible mode (sheets never belong to the terminal).
     */
    public void restoreState(@Nullable Bundle saved) {
        if (saved == null) return;
        final int kind = saved.getInt(STATE_SHEET_KIND, SHEET_NONE);
        final long runId = saved.getLong(STATE_SHEET_RUN_ID, -1L);
        final boolean customOpen = saved.getBoolean(STATE_CUSTOM_OPEN, false);
        final String customLabel = saved.getString(STATE_CUSTOM_LABEL, "");
        final String customCommand = saved.getString(STATE_CUSTOM_COMMAND, "");
        final String inputAction = saved.getString(STATE_INPUT_ACTION);
        final String inputText = saved.getString(STATE_INPUT_TEXT, "");
        babyHomeRoot.post(() -> {
            if (!isEasyShowable()) return;
            if (customOpen) {
                showAddCustomDialog(customLabel, customCommand);
            } else if (inputAction != null) {
                BabyAction action = BabyActionCatalog.findById(inputAction);
                if (action != null) showInputDialog(action, inputText);
            } else if (kind == SHEET_HELPER) {
                openCommandHelper();
            } else if (kind == SHEET_INSTALLER) {
                openToolInstaller();
            } else if (kind == SHEET_NOTE) {
                openQuickNote();
            } else if (kind == SHEET_RUNNER && runId >= 0) {
                BabyRunSession session = findRunSession(runId);
                if (session != null) openRunSession(session);
            }
        });
    }

    @Nullable
    private BabyRunSession findRunSession(long id) {
        for (BabyRunSession session : runSessionRegistry.getSessions()) {
            if (session.id == id) return session;
        }
        return null;
    }

    /** The still-running session started from this card/command id, if any. */
    @Nullable
    private BabyRunSession findRunningSessionForSource(@Nullable String sourceId) {
        if (sourceId == null) return null;
        for (BabyRunSession session : runSessionRegistry.getSessions()) {
            if (session.isRunning() && sourceId.equals(session.sourceId)) return session;
        }
        return null;
    }

    private void handleTryPython(@NonNull BabyAction action) {
        if (executor.isBinaryInstalled("python3")) {
            runCommandInSheet(
                activity.getString(action.titleResId),
                action.iconResId,
                BabyActionCatalog.PYTHON_HELLO_COMMAND,
                BabyAction.OutputFormat.PYTHON,
                action.timeoutSeconds,
                activity.getString(R.string.baby_tool_python_name),
                action.id
            );
        } else {
            showPythonMissing(action);
        }
    }

    private void showPythonMissing(@NonNull BabyAction action) {
        if (!isEasyShowable()) return;
        dismissActiveSheet();
        BabyCommandRunnerSheet sheet = createRunnerSheet();
        setActiveSheet(sheet, SHEET_NONE);
        sheet.showInstallPrompt(
            activity.getString(action.titleResId),
            action.iconResId,
            activity.getString(R.string.baby_summary_python_missing),
            "python",
            activity.getString(R.string.baby_tool_python_name)
        );
    }

    /**
     * Input prompt for COMMAND_WITH_INPUT actions (folder name, search word,
     * an expression): shows the REAL resolved command live as the user types
     * — no fake shortened previews.
     */
    private void showInputDialog(@NonNull BabyAction action) {
        showInputDialog(action, "");
    }

    private void showInputDialog(@NonNull BabyAction action, @NonNull String draft) {
        if (action.commandTemplate == null || !isEasyShowable()) return;
        Context ctx = activity;
        int pad = Math.round(20 * ctx.getResources().getDisplayMetrics().density);
        int topPad = Math.round(12 * ctx.getResources().getDisplayMetrics().density);

        LinearLayout container = new LinearLayout(ctx);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setPadding(pad, topPad, pad, 0);

        EditText input = new EditText(ctx);
        input.setSingleLine(true);
        if (action.inputHintResId != 0) {
            input.setHint(action.inputHintResId);
        }
        input.setBackgroundResource(R.drawable.baby_input_bg);
        int innerPad = Math.round(12 * ctx.getResources().getDisplayMetrics().density);
        input.setPadding(innerPad, innerPad, innerPad, innerPad);
        if (!draft.isEmpty()) input.setText(draft);
        container.addView(input);

        TextView previewView = new TextView(ctx);
        previewView.setPadding(0, topPad, 0, 0);
        previewView.setTextAppearance(ctx, R.style.TextAppearance_Baby_Code);
        previewView.setText(ctx.getString(
            R.string.baby_helper_command_preview,
            BabyActionCatalog.localizePlaceholders(
                ctx, BabyActionCatalog.getDisplayCommandPreview(action))
        ));
        container.addView(previewView);

        input.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                String value = s != null ? s.toString() : "";
                String preview = isBlankInput(action, value)
                    ? BabyActionCatalog.getDisplayCommandPreview(action)
                    : BabyActionCatalog.truncateForDisplay(
                        BabyActionCatalog.buildDisplayCommand(action.commandTemplate, value.trim()));
                previewView.setText(ctx.getString(R.string.baby_helper_command_preview,
                    BabyActionCatalog.localizePlaceholders(ctx, preview)));
            }

            @Override
            public void afterTextChanged(Editable s) {
            }
        });

        AlertDialog dialog = new AlertDialog.Builder(ctx)
            .setTitle(action.inputLabelResId != 0 ? action.inputLabelResId : action.titleResId)
            .setView(container)
            .setNegativeButton(R.string.baby_helper_input_cancel, null)
            .setPositiveButton(R.string.baby_helper_run, null)
            .create();

        final boolean[] submitted = {false};
        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE)
            .setOnClickListener(v -> {
                if (submitted[0]) return; // double-tap on Run
                String value = input.getText() != null ? input.getText().toString().trim() : "";
                if (isBlankInput(action, value)) {
                    input.setError(ctx.getString(action.inputHintResId != 0
                        ? action.inputHintResId : R.string.baby_note_empty_error));
                    return;
                }
                if (!isEasyInteractive()) return;
                String resolved;
                try {
                    resolved = BabyActionCatalog.buildSafeCommand(action.commandTemplate, value);
                } catch (RuntimeException e) {
                    // Whatever the normaliser rejects (full-width space,
                    // zero-width characters, ...): keep the box open and say so.
                    input.setError(ctx.getString(R.string.baby_p3_input_invalid));
                    return;
                }
                // Only after the command was built: a rejected input must not
                // leave the Run button dead.
                submitted[0] = true;
                dialog.dismiss();
                runCommandInSheet(
                    activity.getString(action.titleResId),
                    action.iconResId,
                    resolved,
                    action.outputFormat,
                    action.timeoutSeconds,
                    activity.getString(action.titleResId),
                    action.id
                );
            }));

        actionInputField = input;
        actionInputActionId = action.id;
        showTracked(dialog, () -> {
            if (actionInputField == input) {
                actionInputField = null;
                actionInputActionId = null;
            }
        });
    }

    /**
     * True when the typed text would resolve to nothing: empty, only
     * whitespace (including U+3000, which {@code String.trim()} keeps) or only
     * invisible characters. The calculator additionally folds full-width forms.
     */
    public static boolean isBlankInput(@NonNull BabyAction action, @Nullable String raw) {
        if (raw == null) return true;
        if (BabyActionCatalog.isPythonCalculator(action)
            && BabyActionCatalog.normalizeCalcExpression(raw).isEmpty()) {
            return true;
        }
        return isBlankText(raw);
    }

    public static boolean isBlankText(@Nullable String raw) {
        if (raw == null) return true;
        for (int i = 0; i < raw.length(); ) {
            int cp = raw.codePointAt(i);
            i += Character.charCount(cp);
            if (Character.isWhitespace(cp) || Character.isSpaceChar(cp)) continue;
            int type = Character.getType(cp);
            if (type == Character.FORMAT || type == Character.CONTROL
                || type == Character.UNASSIGNED) continue;
            return false;
        }
        return true;
    }

    private void runCommandInSheet(
        @NonNull String title,
        int iconResId,
        @NonNull String command,
        @NonNull BabyAction.OutputFormat outputFormat,
        int timeoutSeconds,
        @Nullable String displayName,
        @Nullable String sourceId
    ) {
        runCommandInSheet(title, iconResId, command, outputFormat, timeoutSeconds,
            displayName, sourceId, false);
    }

    /**
     * @param skipDangerGate for installer-sheet runs: those commands are
     * fixed catalog entries that already passed the installer's own
     * confirmation dialog, so the danger gate must not ask a second time.
     */
    private void runCommandInSheet(
        @NonNull String title,
        int iconResId,
        @NonNull String command,
        @NonNull BabyAction.OutputFormat outputFormat,
        int timeoutSeconds,
        @Nullable String displayName,
        @Nullable String sourceId,
        boolean skipDangerGate
    ) {
        if (!isEasyShowable()) return;
        if (!skipDangerGate) {
            String danger = dangerMatch(command);
            if (danger != null) {
                showDangerConfirmDialog(danger, command, () ->
                    openRunnerSheet(title, iconResId, command, outputFormat,
                        timeoutSeconds, displayName, sourceId));
                return;
            }
        }
        openRunnerSheet(title, iconResId, command, outputFormat, timeoutSeconds,
            displayName, sourceId);
    }

    private void openRunnerSheet(
        @NonNull String title,
        int iconResId,
        @NonNull String command,
        @NonNull BabyAction.OutputFormat outputFormat,
        int timeoutSeconds,
        @Nullable String displayName,
        @Nullable String sourceId
    ) {
        if (!isEasyShowable()) return;
        dismissActiveSheet();
        BabyCommandRunnerSheet sheet = createRunnerSheet();
        setActiveSheet(sheet, SHEET_RUNNER);
        sheet.startExecution(title, iconResId, command, outputFormat, timeoutSeconds,
            displayName, sourceId);
    }

    /**
     * Returns the matched danger pattern when the command is dangerous AND
     * the confirmation setting is on; null otherwise (safe, or the user
     * turned confirmations off in Settings).
     */
    @Nullable
    private String dangerMatch(@NonNull String command) {
        if (!BabyPreferences.isDangerConfirmEnabled(activity)) return null;
        return BabyActionCatalog.assessDanger(
            command, BabyPreferences.getDangerPatterns(activity));
    }

    /** Asks "this command is dangerous — run it anyway?" before a run. */
    private void showDangerConfirmDialog(
        @NonNull String matchedPattern,
        @NonNull String command,
        @NonNull Runnable onConfirmed
    ) {
        final String key = "danger:" + command;
        if (!pendingConfirmKeys.add(key)) return; // already asking about this command
        AlertDialog dialog = new AlertDialog.Builder(activity)
            .setTitle(R.string.baby_danger_title)
            .setMessage(activity.getString(
                R.string.baby_danger_message, command, matchedPattern))
            .setNegativeButton(R.string.baby_helper_input_cancel, null)
            .setPositiveButton(R.string.baby_danger_run, (d, which) -> onConfirmed.run())
            .create();
        if (!showTracked(dialog, () -> pendingConfirmKeys.remove(key))) {
            pendingConfirmKeys.remove(key);
        }
    }

    @NonNull
    private BabyCommandRunnerSheet createRunnerSheet() {
        BabyCommandRunnerSheet sheet = new BabyCommandRunnerSheet(activity, this, proTerminalBridge);
        sheet.setRunConfirmation((session, onConfirmed) -> {
            // A tap inside THIS visible sheet is a deliberate action even when
            // the sheet was opened over the terminal from a Pro-mode chip. A
            // stale swipe cannot get here: the sheet must be the live, shown
            // sheet and the activity resumed.
            if (activeSheet != sheet || !sheet.isShowing()
                || !activity.getLifecycle().getCurrentState().isAtLeast(Lifecycle.State.RESUMED)) {
                return;
            }
            confirmCommandChecked(session.title, session.command,
                session.sourceId != null && session.sourceId.startsWith("custom_"), onConfirmed);
        });
        return sheet;
    }

    /**
     * Creates, registers and starts a run session. Called by the runner sheet;
     * the session keeps running even if the sheet is closed afterwards.
     */
    @NonNull
    @Override
    public BabyRunSession startRunSession(
        @NonNull String title,
        int iconResId,
        @NonNull String command,
        @NonNull BabyAction.OutputFormat outputFormat,
        int timeoutSeconds,
        @Nullable String displayName,
        @Nullable String sourceId
    ) {
        // Never run the same card/command twice at once: a second request for
        // a source that is still running just shows the existing run. This is
        // the single choke point for every start path (cards, re-run, sheet).
        BabyRunSession alreadyRunning = findRunningSessionForSource(sourceId);
        if (alreadyRunning != null && command.equals(alreadyRunning.command)) {
            activeRunSessionId = alreadyRunning.id;
            return alreadyRunning;
        }
        BabyRunSession session = runSessionRegistry.create(
            title, iconResId, command, outputFormat, timeoutSeconds, displayName, sourceId
        );
        activeRunSessionId = session.id;
        BabyAction source = sourceId != null ? BabyActionCatalog.findById(sourceId) : null;
        if (source != null) {
            session.displayCommand =
                BabyActionCatalog.getDisplayCommandForResolved(source, command);
        }
        session.start(executor);
        return session;
    }

    @NonNull
    public BabyRunSessionRegistry getRunSessionRegistry() {
        return runSessionRegistry;
    }

    /**
     * Re-opens the runner sheet for an existing session (session bar tap).
     * A finished session counts as seen once presented, so its chip goes away.
     */
    public void openRunSession(@NonNull BabyRunSession session) {
        if (!session.isRunning()) {
            session.markFinishedSeen();
            runSessionRegistry.pruneSeenFinished();
        }
        if (!canShowUi()) return;
        dismissActiveSheet();
        BabyCommandRunnerSheet sheet = createRunnerSheet();
        setActiveSheet(sheet, SHEET_RUNNER);
        activeRunSessionId = session.id;
        sheet.bindSession(session);
    }

    /**
     * Closes a run session from the session bar: a running session is cancelled
     * first, then the session leaves the registry (and the bar) immediately.
     */
    public void dismissRunSession(@NonNull BabyRunSession session) {
        if (session.isRunning()) {
            session.cancel();
        }
        runSessionRegistry.remove(session);
    }

    boolean recordCompletion(@NonNull BabyRunSession session) {
        return BabyRunSessions.recordCompletion(activity, session);
    }

    // --- Home grid ---

    /** One resolved grid entry: either a catalog action or a custom command. */
    private static final class GridItem {
        @NonNull final String id;
        @Nullable final BabyAction action;
        @Nullable final BabyCustomCommand custom;

        GridItem(@NonNull BabyAction action) {
            this.id = action.id;
            this.action = action;
            this.custom = null;
        }

        GridItem(@NonNull BabyCustomCommand custom) {
            this.id = custom.id;
            this.action = null;
            this.custom = custom;
        }
    }

    @NonNull
    private List<GridItem> resolvePinnedItems() {
        List<GridItem> items = new ArrayList<>();
        // The custom commands are parsed from JSON ONCE per grid build, not
        // once per pinned custom id.
        List<BabyCustomCommand> customs = null;
        for (String id : BabyPreferences.getPinnedIds(activity)) {
            BabyAction action = BabyActionCatalog.findById(id);
            if (action != null) {
                items.add(new GridItem(action));
                continue;
            }
            if (customs == null) customs = BabyPreferences.getCustomCommands(activity);
            for (BabyCustomCommand custom : customs) {
                if (custom.id.equals(id)) {
                    items.add(new GridItem(custom));
                    break;
                }
            }
        }
        return items;
    }

    private int homeColumnCount() {
        // Two 149dp cards, a 12dp gap and 20dp gutters.
        android.content.res.Configuration config = activity.getResources().getConfiguration();
        return config.screenWidthDp < 350 || config.fontScale > 1.25f ? 1 : 2;
    }

    private void buildGrid() {
        gridContainer.removeAllViews();
        List<GridItem> items = resolvePinnedItems();
        if (homeEmptyView != null) {
            homeEmptyView.setVisibility(items.isEmpty() ? View.VISIBLE : View.GONE);
        }
        float density = activity.getResources().getDisplayMetrics().density;
        LayoutInflater inflater = LayoutInflater.from(activity);

        gridColumns = homeColumnCount();
        for (int rowStart = 0; rowStart < items.size(); rowStart += gridColumns) {
            LinearLayout row = new LinearLayout(activity);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setBaselineAligned(false);
            LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (rowStart > 0) rowParams.topMargin = Math.round(12 * density);
            row.setLayoutParams(rowParams);

            for (int col = 0; col < gridColumns; col++) {
                int index = rowStart + col;
                if (index >= items.size()) {
                    // Keep the surviving card at half width on an odd row.
                    View spacer = new View(activity);
                    spacer.setLayoutParams(new LinearLayout.LayoutParams(0, 1, 1f));
                    row.addView(spacer);
                    break;
                }
                GridItem item = items.get(index);
                View cardView = inflater.inflate(R.layout.item_baby_action_card, row, false);
                LinearLayout.LayoutParams cardParams = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
                if (gridColumns == 2 && col == 0) {
                    cardParams.setMarginEnd(Math.round(6 * density));
                } else if (gridColumns == 2) {
                    cardParams.setMarginStart(Math.round(6 * density));
                }
                cardView.setLayoutParams(cardParams);
                bindCard(cardView, item, index, items.size());
                row.addView(cardView);
            }
            gridContainer.addView(row);
        }

        bindNextCard(items);
    }

    /**
     * Binds one card. The emphasis is the lesson: at first the Japanese
     * title leads and the command supports it; after
     * {@link #MASTERY_RUN_COUNT} runs the command takes the lead, the
     * Japanese shrinks to a caption, and a learned badge appears.
     */
    private void bindCard(@NonNull View cardRoot, @NonNull GridItem item, int index, int total) {
        if (!(cardRoot instanceof MaterialCardView)) return;
        MaterialCardView card = (MaterialCardView) cardRoot;

        ImageView iconView = card.findViewById(R.id.baby_card_icon);
        TextView titleView = card.findViewById(R.id.baby_card_title);
        TextView commandView = card.findViewById(R.id.baby_card_command);
        TextView subtitleView = card.findViewById(R.id.baby_card_subtitle);
        TextView badgeView = card.findViewById(R.id.baby_card_recommended_badge);
        View lastRow = card.findViewById(R.id.baby_card_last_row);
        TextView lastResultView = card.findViewById(R.id.baby_card_last_result);
        ImageButton rerunButton = card.findViewById(R.id.baby_card_rerun);

        String title;
        String subtitle;
        String command;
        int iconResId;
        boolean directRunnable;
        if (item.action != null) {
            title = activity.getString(item.action.titleResId);
            // Keep context that changes the decision (e.g. what an update does).
            // The catalog retains every description for browsing and search.
            switch (item.id) {
                case BabyActionCatalog.ACTION_SEE_FILES:
                case BabyActionCatalog.ACTION_CHECK_NETWORK:
                case BabyActionCatalog.ACTION_TRY_PYTHON:
                case "recipe_pwd":
                case "recipe_mkdir":
                case "recipe_date":
                    subtitle = "";
                    break;
                default:
                    subtitle = activity.getString(item.action.subtitleResId);
            }
            if (item.action.commandTemplate != null) {
                command = BabyActionCatalog.localizePlaceholders(
                    activity, BabyActionCatalog.getDisplayCommandPreview(item.action));
            } else if (item.action.actionType == BabyAction.ActionType.TOOL_INSTALLER) {
                // The installer has no single command, but the card must
                // not be the one blank card on the grid: show what it does
                // in command form.
                command = activity.getString(R.string.baby_card_install_command);
            } else {
                command = null;
            }
            iconResId = item.action.iconResId;
            directRunnable = item.action.actionType == BabyAction.ActionType.DIRECT_COMMAND;
        } else {
            title = item.custom.label;
            subtitle = "";
            command = item.custom.command;
            iconResId = R.drawable.ic_baby_terminal;
            directRunnable = true;
        }

        int runCount = BabyPreferences.getRunCount(activity, item.id);
        boolean mastered = command != null && runCount >= MASTERY_RUN_COUNT;

        iconView.setImageResource(iconResId);
        titleView.setText(title);
        subtitleView.setText(subtitle);
        subtitleView.setVisibility(subtitle.isEmpty() ? View.GONE : View.VISIBLE);

        if (command != null) {
            commandView.setVisibility(View.VISIBLE);
            commandView.setText(command);
            if (mastered) {
                commandView.setTextSize(15);
                commandView.setTextColor(
                    ContextCompat.getColor(activity, R.color.baby_text_primary));
                titleView.setTextSize(13);
            } else if (runCount >= 1) {
                commandView.setTextSize(13);
                commandView.setTextColor(
                    ContextCompat.getColor(activity, R.color.baby_primary));
                titleView.setTextSize(16);
            } else {
                commandView.setTextSize(12);
                commandView.setTextColor(
                    ContextCompat.getColor(activity, R.color.baby_text_secondary));
                titleView.setTextSize(16);
            }
        } else {
            commandView.setVisibility(View.GONE);
            titleView.setTextSize(16);
        }

        boolean isNextToLearn = item.action != null
            && item.id.equals(findNextToLearnId());
        card.setStrokeColor(ContextCompat.getColor(activity,
            isNextToLearn ? R.color.baby_primary : R.color.baby_border));
        if (mastered) {
            badgeView.setText(R.string.baby_card_mastered);
            badgeView.setVisibility(View.VISIBLE);
        } else if (isNextToLearn) {
            badgeView.setText(R.string.baby_home_next_title);
            badgeView.setVisibility(View.VISIBLE);
        } else {
            badgeView.setVisibility(View.GONE);
        }

        BabyRunSession activeForCard = findRunningSessionForSource(item.id);
        boolean running = activeForCard != null;
        String lastSummary = BabyPreferences.getLastResultSummary(activity, item.id);
        if (running) {
            lastRow.setVisibility(View.VISIBLE);
            lastResultView.setText(activeForCard.isStopping()
                ? R.string.baby_p3_card_stopping
                : activeForCard.isQueued()
                    ? R.string.baby_p3_card_waiting
                    : R.string.baby_card_running);
            rerunButton.setVisibility(View.GONE);
        } else if (lastSummary != null) {
            lastRow.setVisibility(View.VISIBLE);
            boolean ok = BabyPreferences.getLastResultOk(activity, item.id);
            lastResultView.setText((ok ? "✓ " : "✗ ") + lastSummary);
            rerunButton.setVisibility(directRunnable ? View.VISIBLE : View.GONE);
            // Re-run is the shortcut gesture: no sheet, the result comes
            // back to this card (and the session bar while it runs).
            rerunButton.setOnClickListener(v -> {
                if (!isEasyInteractive()) return;
                if (acceptCardTap(item.id)) runGridItemDirect(item);
            });
        } else {
            lastRow.setVisibility(View.GONE);
        }

        card.setContentDescription(title + (command != null ? ". " + command : "")
            + (subtitle.isEmpty() ? "" : ". " + subtitle)
            + (badgeView.getVisibility() == View.VISIBLE && index >= 0 ? ". " + badgeView.getText() : "")
            + (lastRow.getVisibility() == View.VISIBLE ? ". " + lastResultView.getText() : ""));
        card.setOnClickListener(v -> {
            if (!isEasyInteractive()) return;
            if (!acceptCardTap(item.id)) return;
            // A run of this card is already going: show it instead of
            // starting a second one.
            BabyRunSession activeRun = findRunningSessionForSource(item.id);
            if (activeRun != null) {
                openRunSession(activeRun);
                return;
            }
            animateCardPressIfEnabled(card);
            // A mastered card IS the shortcut: tapping runs it in place.
            // Before mastery, the tap opens the runner sheet, where the
            // meanings and the full output teach the command.
            if (mastered && directRunnable) {
                runGridItemDirect(item);
            } else {
                runGridItem(item);
            }
        });
        card.setOnLongClickListener(v -> {
            if (!isEasyInteractive()) return false;
            showCardMenu(item, index, total);
            return true;
        });
    }

    private void runGridItem(@NonNull GridItem item) {
        if (item.action != null) {
            runAction(item.action);
        } else if (item.custom != null) {
            runCustomCommand(item.custom);
        }
    }

    /** Debounces taps on one card: false for a repeat within {@link #CARD_TAP_DEBOUNCE_MS}. */
    private boolean acceptCardTap(@NonNull String itemId) {
        long now = SystemClock.uptimeMillis();
        if (itemId.equals(lastCardTapId) && now - lastCardTapUptime < CARD_TAP_DEBOUNCE_MS) {
            return false;
        }
        lastCardTapId = itemId;
        lastCardTapUptime = now;
        return true;
    }

    private boolean isSourceRunning(@NonNull String sourceId) {
        for (BabyRunSession session : runSessionRegistry.getSessions()) {
            if (session.isRunning() && sourceId.equals(session.sourceId)) {
                return true;
            }
        }
        return false;
    }

    /**
     * The shortcut path: starts the run WITHOUT opening the runner sheet.
     * The session bar shows it while it runs; the result lands back on the
     * card. Used by the re-run button and by taps on mastered cards.
     */
    private void runGridItemDirect(@NonNull GridItem item) {
        if (!isEasyInteractive()) return;
        BabyRunSession running = findRunningSessionForSource(item.id);
        if (running != null) {
            openRunSession(running);
            return;
        }
        // The shortcut path skips the runner sheet, so the danger gate
        // lives here: a dangerous command asks first, even on this path.
        if (item.custom != null) {
            runCustomCommand(item.custom);
            return;
        }
        String command = item.action != null ? item.action.commandTemplate : null;
        if (command == null) return;
        String danger = dangerMatch(command);
        if (danger != null) {
            showDangerConfirmDialog(danger, command, () -> runGridItemDirectUngated(item));
            return;
        }
        runGridItemDirectUngated(item);
    }

    private void runGridItemDirectUngated(@NonNull GridItem item) {
        if (item.action != null) {
            BabyAction action = item.action;
            if (action.commandTemplate == null) return;
            startRunSession(
                activity.getString(action.titleResId),
                action.iconResId,
                action.commandTemplate,
                action.outputFormat,
                action.timeoutSeconds,
                activity.getString(action.titleResId),
                action.id
            );
        }
        buildGrid();
    }

    /**
     * The curriculum's next unmastered item: the onboarding goal's lead
     * item goes first while it is unlearned (the goal keeps shaping the
     * path beyond the first run), then plain curriculum order.
     */
    @Nullable
    private String findNextToLearnId() {
        String lead = BabyPreferences.getGoalLeadActionId(activity);
        if (lead != null
            && BabyPreferences.getRunCount(activity, lead) < MASTERY_RUN_COUNT) {
            return lead;
        }
        for (String id : BabyActionCatalog.getCurriculumIds()) {
            if (BabyPreferences.getRunCount(activity, id) < MASTERY_RUN_COUNT) {
                return id;
            }
        }
        return null;
    }

    private void bindNextCard(@NonNull List<GridItem> pinnedItems) {
        String nextId = findNextToLearnId();
        BabyAction next = nextId != null ? BabyActionCatalog.findById(nextId) : null;
        if (next == null) {
            nextSection.setVisibility(View.GONE);
            return;
        }
        // If the next item is already on the grid, its badge says so instead.
        for (GridItem item : pinnedItems) {
            if (item.id.equals(nextId)) {
                nextSection.setVisibility(View.GONE);
                return;
            }
        }
        nextSection.setVisibility(View.VISIBLE);
        bindCard(nextCardRoot, new GridItem(next), -1, -1);
        // The section heading already says "next to learn"; the card's own
        // badge would say the same words twice on one screen.
        View badge = nextCardRoot.findViewById(R.id.baby_card_recommended_badge);
        if (badge != null) badge.setVisibility(View.GONE);
    }

    private void showCardMenu(@NonNull GridItem item, int index, int total) {
        if (!isEasyShowable()) return;
        List<String> labels = new ArrayList<>();
        List<Runnable> actions = new ArrayList<>();

        String typeableCommand = null;
        if (item.action != null
            && item.action.actionType == BabyAction.ActionType.DIRECT_COMMAND) {
            typeableCommand = item.action.commandTemplate;
        } else if (item.custom != null) {
            typeableCommand = item.custom.command;
        }
        if (typeableCommand != null) {
            final String cmd = typeableCommand;
            labels.add(activity.getString(R.string.baby_card_menu_type));
            actions.add(() -> hostCallbacks.onTypeInProMode(cmd));
        }
        // Meanings are learnable BEFORE running, not only inside the
        // runner sheet after a run has started.
        java.util.List<BabyAction.TokenNote> notes = item.action != null
            ? BabyActionCatalog.getTokenNotes(item.action.id)
            : BabyActionCatalog.getTokenNotesForCommand(
                item.custom != null ? item.custom.command : null);
        if (!notes.isEmpty()) {
            labels.add(activity.getString(R.string.baby_card_menu_meanings));
            actions.add(() -> {
                StringBuilder message = new StringBuilder();
                for (BabyAction.TokenNote note : notes) {
                    if (message.length() > 0) message.append('\n');
                    message.append(BabyActionCatalog.localizePlaceholders(activity, note.token))
                        .append(" — ")
                        .append(activity.getString(note.meaningResId));
                }
                AlertDialog explainDialog = new AlertDialog.Builder(activity)
                    .setTitle(item.action != null
                        ? activity.getString(item.action.titleResId) : item.custom.label)
                    .setMessage(message.toString())
                    .setPositiveButton(R.string.baby_runner_close, null)
                    .create();
                showTracked(explainDialog, null);
            });
        }
        if (index > 0) {
            labels.add(activity.getString(R.string.baby_card_menu_up));
            actions.add(() -> movePinned(item.id, -1));
        }
        if (index >= 0 && index < total - 1) {
            labels.add(activity.getString(R.string.baby_card_menu_down));
            actions.add(() -> movePinned(item.id, 1));
        }
        if (index >= 0) {
            labels.add(activity.getString(R.string.baby_card_menu_unpin));
            actions.add(() -> {
                List<String> ids = BabyPreferences.getPinnedIds(activity);
                ids.remove(item.id);
                BabyPreferences.setPinnedIds(activity, ids);
                buildGrid();
            });
        }
        if (item.custom != null) {
            labels.add(activity.getString(R.string.baby_card_menu_delete));
            actions.add(() -> {
                // One write: the command, its pin and its run count / last
                // result keys all go together.
                BabyPreferences.removeCustomCommand(activity, item.custom.id);
                buildGrid();
            });
        }
        if (labels.isEmpty()) return;

        String title = item.action != null
            ? activity.getString(item.action.titleResId) : item.custom.label;
        AlertDialog menuDialog = new AlertDialog.Builder(activity)
            .setTitle(title)
            .setItems(labels.toArray(new CharSequence[0]),
                (dialog, which) -> actions.get(which).run())
            .create();
        showTracked(menuDialog, null);
    }

    private void movePinned(@NonNull String id, int delta) {
        List<String> ids = BabyPreferences.getPinnedIds(activity);
        int from = ids.indexOf(id);
        int to = from + delta;
        if (from < 0 || to < 0 || to >= ids.size()) return;
        ids.remove(from);
        ids.add(to, id);
        BabyPreferences.setPinnedIds(activity, ids);
        buildGrid();
    }

    private void showAddCustomDialog() {
        showAddCustomDialog("", "");
    }

    private void showAddCustomDialog(@NonNull String labelDraft, @NonNull String commandDraft) {
        if (!isEasyShowable()) return;
        Context ctx = activity;
        int pad = Math.round(20 * ctx.getResources().getDisplayMetrics().density);
        int topPad = Math.round(12 * ctx.getResources().getDisplayMetrics().density);

        LinearLayout container = new LinearLayout(ctx);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setPadding(pad, topPad, pad, 0);

        EditText labelInput = new EditText(ctx);
        labelInput.setSingleLine(true);
        labelInput.setHint(R.string.baby_custom_label_hint);
        labelInput.setBackgroundResource(R.drawable.baby_input_bg);
        int innerPad = Math.round(12 * ctx.getResources().getDisplayMetrics().density);
        labelInput.setPadding(innerPad, innerPad, innerPad, innerPad);
        if (!labelDraft.isEmpty()) labelInput.setText(labelDraft);
        container.addView(labelInput);

        EditText commandInput = new EditText(ctx);
        commandInput.setSingleLine(true);
        commandInput.setHint(R.string.baby_custom_command_hint);
        commandInput.setBackgroundResource(R.drawable.baby_input_bg);
        commandInput.setPadding(innerPad, innerPad, innerPad, innerPad);
        LinearLayout.LayoutParams commandParams = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        commandParams.topMargin = topPad;
        commandInput.setLayoutParams(commandParams);
        if (!commandDraft.isEmpty()) commandInput.setText(commandDraft);
        container.addView(commandInput);

        AlertDialog dialog = new AlertDialog.Builder(ctx)
            .setTitle(R.string.baby_custom_title)
            .setView(container)
            .setNegativeButton(R.string.baby_helper_input_cancel, null)
            .setPositiveButton(R.string.baby_custom_add, null)
            .create();

        final boolean[] added = {false};
        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE)
            .setOnClickListener(v -> {
                if (added[0]) return; // double-tap on Add
                String label = labelInput.getText() != null
                    ? labelInput.getText().toString().trim() : "";
                String command = commandInput.getText() != null
                    ? commandInput.getText().toString().trim() : "";
                if (label.isEmpty() || command.isEmpty()) {
                    commandInput.setError(ctx.getString(R.string.baby_custom_empty));
                    return;
                }
                // Dangerous commands may be registered: they are not
                // blocked here, they ask for confirmation at run time
                // (the danger gate), which is the moment that matters.
                added[0] = true;
                List<BabyCustomCommand> customs = BabyPreferences.getCustomCommands(activity);
                String id = "custom_" + System.currentTimeMillis();
                // Same-millisecond ids would merge two commands' state.
                for (int n = 1; containsCustomId(customs, id); n++) {
                    id = "custom_" + System.currentTimeMillis() + "_" + n;
                }
                customs.add(new BabyCustomCommand(id, label, command));
                BabyPreferences.setCustomCommands(activity, customs);
                List<String> ids = BabyPreferences.getPinnedIds(activity);
                ids.add(id);
                BabyPreferences.setPinnedIds(activity, ids);
                dialog.dismiss();
                buildGrid();
            }));

        customLabelField = labelInput;
        customCommandField = commandInput;
        showTracked(dialog, () -> {
            if (customLabelField == labelInput) {
                customLabelField = null;
                customCommandField = null;
            }
        });
    }

    private static boolean containsCustomId(
        @NonNull List<BabyCustomCommand> customs, @NonNull String id
    ) {
        for (BabyCustomCommand c : customs) {
            if (c.id.equals(id)) return true;
        }
        return false;
    }

    private void updateStatusBadge() {
        // The header row is a preparing banner only: once the environment
        // is ready it leaves the home entirely (no permanent greeting noise
        // on a shortcut surface).
        headerRow.setVisibility(environmentReady ? View.GONE : View.VISIBLE);
        if (statusBadge != null) {
            boolean tappable = !environmentReady && needsRepair;
            // setOnClickListener() makes the view clickable: set it first.
            statusBadge.setOnClickListener(tappable ? v -> {
                if (isEasyInteractive()) hostCallbacks.onRepairRequested();
            } : null);
            statusBadge.setClickable(tappable);
            // >= 48dp touch target only while it is a button (round-4 L-3).
            statusBadge.setMinimumHeight(tappable
                ? Math.round(48 * activity.getResources().getDisplayMetrics().density) : 0);
            statusBadge.setContentDescription(tappable
                ? activity.getString(R.string.baby_r4_status_needs_repair_desc) : null);
        }
        if (!environmentReady) {
            statusTextView.setText(needsRepair
                ? R.string.baby_r3_status_needs_repair : R.string.baby_home_status_preparing);
            statusIconView.setImageResource(R.drawable.ic_baby_sparkle);
            ImageViewCompat.setImageTintList(
                statusIconView,
                ColorStateList.valueOf(
                    ContextCompat.getColor(activity, R.color.baby_on_primary_container))
            );
        }
    }

    private void animateCardEntranceIfEnabled() {
        if (!BabyPreferences.areAnimationsEnabled(activity)) {
            return;
        }
        float translateY = 12f * activity.getResources().getDisplayMetrics().density;
        DecelerateInterpolator interpolator = new DecelerateInterpolator();
        int delayIndex = 0;
        for (int i = 0; i < gridContainer.getChildCount(); i++) {
            View row = gridContainer.getChildAt(i);
            if (!(row instanceof LinearLayout)) continue;
            LinearLayout rowLayout = (LinearLayout) row;
            for (int j = 0; j < rowLayout.getChildCount(); j++) {
                View card = rowLayout.getChildAt(j);
                if (!(card instanceof MaterialCardView)) continue;
                card.setAlpha(0f);
                card.setTranslationY(translateY);
                card.animate()
                    .alpha(1f)
                    .translationY(0f)
                    .setStartDelay(delayIndex * 60L)
                    .setDuration(220L)
                    .setInterpolator(interpolator)
                    .start();
                delayIndex++;
            }
        }
    }

    private void animateCardPressIfEnabled(@NonNull View card) {
        if (!BabyPreferences.areAnimationsEnabled(activity)) {
            return;
        }
        card.animate()
            .scaleX(0.97f)
            .scaleY(0.97f)
            .setDuration(90L)
            .withEndAction(() -> card.animate()
                .scaleX(1f)
                .scaleY(1f)
                .setDuration(110L)
                .start())
            .start();
    }

    private void dismissActiveSheet() {
        if (activeSheet != null && activeSheet.isShowing()) {
            activeSheet.dismiss();
        }
        activeSheet = null;
        installerSheet = null;
        activeSheetKind = SHEET_NONE;
        activeRunSessionId = -1L;
    }

    /** Re-evaluates the installer sheet's "installing" rows after a run changed. */
    private void refreshInstallerSheet() {
        BabyToolInstallerSheet sheet = installerSheet;
        if (sheet == null || activeSheet != sheet || !sheet.isShowing()) return;
        sheet.setInstallingChecker(src -> findRunningSessionForSource(src) != null);
    }

    // --- Repair offer ---

    /** Shows or hides the interrupted-install banner on Easy Home. */
    private void updateRepairBanner() {
        if (repairBanner == null || repairText == null) return;
        BabyInterruptedRunStore.RepairInfo info = null;
        // While any run is active the package system is in use (and a repair
        // may be the very run in progress): offer nothing until it settles.
        if (!runSessionRegistry.hasRunning()) {
            try {
                info = runSessions.getPendingRepair();
            } catch (RuntimeException ignored) {
                info = null;
            }
        }
        if (info == null) {
            repairBanner.setVisibility(View.GONE);
            return;
        }
        repairText.setText(repairBannerText(info.reason));
        repairBanner.setVisibility(View.VISIBLE);
    }

    public static int repairBannerTextRes(@NonNull BabyInterruptedRunStore.Reason reason) {
        switch (reason) {
            case CANCELLED:
                return R.string.baby_p1_repair_banner_cancelled;
            case TIMED_OUT:
                return R.string.baby_p1_repair_banner_timed_out;
            case PROCESS_DIED:
                return R.string.baby_p1_repair_banner_died;
            case KILLED_BY_SYSTEM:
                return R.string.baby_p1_repair_banner_killed;
            case DPKG_INTERRUPTED:
            default:
                return R.string.baby_p1_repair_banner_dpkg;
        }
    }

    @NonNull
    private String repairBannerText(@NonNull BabyInterruptedRunStore.Reason reason) {
        return activity.getString(repairBannerTextRes(reason));
    }

    private void startRepairFromBanner() {
        if (!isEasyInteractive()) return;
        BabyRunSession existing = findRunningSessionForSource(
            BabyInterruptedRunStore.REPAIR_SOURCE_ID);
        if (existing != null) {
            openRunSession(existing);
            return;
        }
        // The banner is hidden while anything runs, but a stale tap could
        // still arrive: never start a repair on top of another run.
        if (runSessionRegistry.hasRunning()) return;
        openRunSession(runSessions.startRepair());
        updateRepairBanner();
    }
}
