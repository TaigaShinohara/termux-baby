package com.termux.app;

import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.annotation.SuppressLint;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.ServiceConnection;
import android.content.res.Configuration;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.IBinder;
import android.util.TypedValue;
import android.view.ContextMenu;
import android.view.ContextMenu.ContextMenuInfo;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.RelativeLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.termux.R;
import com.termux.app.api.file.FileReceiverActivity;
import com.termux.app.baby.BabyAction;
import com.termux.app.baby.BabyAgentAttachment;
import com.termux.app.baby.BabyCommandExecutor;
import com.termux.app.baby.BabyLoadMeterView;
import com.termux.app.baby.BabyModeController;
import com.termux.app.baby.BabyRunSession;
import com.termux.app.baby.BabySessionLoad;
import com.termux.app.baby.BabyShellDefaults;
import com.termux.app.baby.BabyAgentInput;
import com.termux.app.baby.BabyPreferences;
import com.termux.app.baby.onboarding.BabyOnboardingActivity;
import com.termux.app.terminal.TermuxActivityRootView;
import com.termux.app.terminal.TermuxTerminalSessionActivityClient;
import com.termux.app.terminal.io.TermuxTerminalExtraKeys;
import com.termux.shared.activities.ReportActivity;
import com.termux.shared.activity.ActivityUtils;
import com.termux.shared.activity.media.AppCompatActivityUtils;
import com.termux.shared.data.IntentUtils;
import com.termux.shared.android.PermissionUtils;
import com.termux.shared.data.DataUtils;
import com.termux.shared.termux.TermuxConstants;
import com.termux.shared.termux.TermuxConstants.TERMUX_APP.TERMUX_ACTIVITY;
import com.termux.app.activities.HelpActivity;
import com.termux.app.activities.SettingsActivity;
import com.termux.shared.termux.crash.TermuxCrashUtils;
import com.termux.shared.termux.settings.preferences.TermuxAppSharedPreferences;
import com.termux.app.terminal.TermuxSessionsListViewController;
import com.termux.app.terminal.io.TerminalToolbarViewPager;
import com.termux.app.terminal.TermuxTerminalViewClient;
import com.termux.shared.termux.extrakeys.ExtraKeysView;
import com.termux.shared.termux.interact.TextInputDialogUtils;
import com.termux.shared.logger.Logger;
import com.termux.shared.termux.TermuxUtils;
import com.termux.shared.termux.settings.properties.TermuxAppSharedProperties;
import com.termux.shared.termux.theme.TermuxThemeUtils;
import com.termux.shared.theme.NightMode;
import com.termux.shared.view.KeyboardUtils;
import com.termux.shared.view.ViewUtils;
import com.termux.shared.termux.shell.TermuxShellManager;
import com.termux.shared.termux.shell.command.runner.terminal.TermuxSession;
import com.termux.terminal.TerminalSession;
import com.termux.terminal.TerminalSessionClient;
import com.termux.view.TerminalView;
import com.termux.view.TerminalViewClient;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import androidx.drawerlayout.widget.DrawerLayout;
import androidx.viewpager.widget.ViewPager;

import java.io.File;
import java.io.IOException;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;

/**
 * A terminal emulator activity.
 * <p/>
 * See
 * <ul>
 * <li>http://www.mongrel-phones.com.au/default/how_to_make_a_local_service_and_bind_to_it_in_android</li>
 * <li>https://code.google.com/p/android/issues/detail?id=6426</li>
 * </ul>
 * about memory leaks.
 */
public final class TermuxActivity extends AppCompatActivity implements ServiceConnection {

    /**
     * The connection to the {@link TermuxService}. Requested in {@link #onCreate(Bundle)} with a call to
     * {@link #bindService(Intent, ServiceConnection, int)}, and obtained and stored in
     * {@link #onServiceConnected(ComponentName, IBinder)}.
     */
    TermuxService mTermuxService;

    /**
     * The {@link TerminalView} shown in  {@link TermuxActivity} that displays the terminal.
     */
    TerminalView mTerminalView;

    /**
     *  The {@link TerminalViewClient} interface implementation to allow for communication between
     *  {@link TerminalView} and {@link TermuxActivity}.
     */
    TermuxTerminalViewClient mTermuxTerminalViewClient;

    /**
     *  The {@link TerminalSessionClient} interface implementation to allow for communication between
     *  {@link TerminalSession} and {@link TermuxActivity}.
     */
    TermuxTerminalSessionActivityClient mTermuxTerminalSessionActivityClient;

    /**
     * Termux app shared preferences manager.
     */
    private TermuxAppSharedPreferences mPreferences;

    /**
     * Termux app SharedProperties loaded from termux.properties
     */
    private TermuxAppSharedProperties mProperties;

    /**
     * The root view of the {@link TermuxActivity}.
     */
    TermuxActivityRootView mTermuxActivityRootView;

    /**
     * The space at the bottom of {@link @mTermuxActivityRootView} of the {@link TermuxActivity}.
     */
    View mTermuxActivityBottomSpaceView;

    /**
     * The terminal extra keys view.
     */
    ExtraKeysView mExtraKeysView;

    /**
     * The client for the {@link #mExtraKeysView}.
     */
    TermuxTerminalExtraKeys mTermuxTerminalExtraKeys;

    /** Last Extra Keys preset applied to {@link #mTermuxTerminalExtraKeys}. */
    private String mAppliedExtraKeysPreset;

    /**
     * The termux sessions list controller.
     */
    TermuxSessionsListViewController mTermuxSessionListViewController;

    /**
     * The {@link TermuxActivity} broadcast receiver for various things like terminal style configuration changes.
     */
    private final BroadcastReceiver mTermuxActivityBroadcastReceiver = new TermuxActivityBroadcastReceiver();

    /**
     * The last toast shown, used cancel current toast before showing new in {@link #showToast(String, boolean)}.
     */
    Toast mLastToast;

    /**
     * If between onResume() and onStop(). Note that only one session is in the foreground of the terminal view at the
     * time, so if the session causing a change is not in the foreground it should probably be treated as background.
     */
    private boolean mIsVisible;

    /**
     * Process-wide copy of {@link #mIsVisible} (between onStart and onStop), so the service
     * can tell whether the user is looking at the app when a background run finishes.
     */
    private static volatile boolean sIsAppVisible;

    public static boolean isAppVisible() {
        return sIsAppVisible;
    }

    /** The user is back in the app, so "task finished" notifications are no longer needed. */
    private void clearBabyDoneNotifications() {
        try {
            android.app.NotificationManager nm =
                (android.app.NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (nm == null) return;
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.M) {
                for (android.service.notification.StatusBarNotification n : nm.getActiveNotifications()) {
                    if (com.termux.app.baby.BabyBackgroundStatus.isDoneNotificationId(n.getId())) nm.cancel(n.getId());
                }
            } else {
                for (int i = 0; i < com.termux.app.baby.BabyBackgroundStatus.DONE_NOTIFICATION_ID_COUNT; i++) {
                    nm.cancel(com.termux.app.baby.BabyBackgroundStatus.DONE_NOTIFICATION_ID_BASE + i);
                }
            }
        } catch (Throwable t) {
            Logger.logStackTraceWithMessage(LOG_TAG, "Could not clear Baby completion notifications", t);
        }
    }

    /**
     * If onResume() was called after onCreate().
     */
    private boolean mIsOnResumeAfterOnCreate = false;

    /**
     * If activity was restarted like due to call to {@link #recreate()} after receiving
     * {@link TERMUX_ACTIVITY#ACTION_RELOAD_STYLE}, system dark night mode was changed or activity
     * was killed by android.
     */
    private boolean mIsActivityRecreated = false;

    /**
     * The {@link TermuxActivity} is in an invalid state and must not be run.
     */
    private boolean mIsInvalidState;

    private int mNavBarHeight;

    private float mTerminalToolbarDefaultHeight;

    /** Termux Baby mode controller and chrome views. */
    private BabyModeController mBabyModeController;
    private View mBabyTopBar;
    private TextView mBabyModeEasyTab;
    private TextView mBabyModeProTab;

    /** Session bar (now-running strip) views and its light poller. */
    private View mSessionBar;
    private android.widget.LinearLayout mSessionBarChips;
    private String mSessionBarSignature;
    private final android.os.Handler mSessionBarHandler = new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable mSessionBarPoll = new Runnable() {
        @Override
        public void run() {
            refreshSessionBar();
            sampleSessionLoad();
            mSessionBarHandler.postDelayed(this, 2500);
        }
    };

    /**
     * Load meters on the session chips: how heavy each session is. Walking
     * /proc is too slow for the UI thread, so one background thread samples
     * and posts the readings back; the chips are updated in place (no chip
     * rebuild) every poll.
     */
    private static final class LoadChip {
        final BabyLoadMeterView meter;
        final TextView text;
        final View chip;
        final String baseDescription;
        final TerminalSession terminal;
        final BabyRunSession run;
        boolean applied;
        boolean lastHasReading;
        @Nullable BabySessionLoad.Level lastLevel;
        int lastCpuRounded = Integer.MIN_VALUE;

        LoadChip(View chip, BabyLoadMeterView meter, TextView text, String baseDescription,
                 TerminalSession terminal, BabyRunSession run) {
            this.chip = chip;
            this.meter = meter;
            this.text = text;
            this.baseDescription = baseDescription;
            this.terminal = terminal;
            this.run = run;
        }

        /** Root pid of what this chip stands for, or -1 when it is not running. */
        int pid() {
            if (terminal != null) return terminal.isRunning() ? terminal.getPid() : -1;
            return run != null && run.isRunning() ? run.getRootPid() : -1;
        }
    }

    private final java.util.List<LoadChip> mLoadChips = new ArrayList<>();
    private java.util.Map<Integer, BabySessionLoad.Reading> mSessionLoad = java.util.Collections.emptyMap();
    private final BabySessionLoad.Sampler mSessionLoadSampler = BabySessionLoad.Sampler.forDevice();
    private final java.util.concurrent.atomic.AtomicBoolean mSessionLoadInFlight =
        new java.util.concurrent.atomic.AtomicBoolean(false);
    private final java.util.concurrent.ExecutorService mSessionLoadExecutor =
        java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
            Thread thread = new Thread(r, "BabySessionLoad");
            thread.setDaemon(true);
            return thread;
        });
    private boolean mIsBabyModeActive = false;

    /** Guards against re-entrant rebuilds (pruning notifies the list, which refreshes the bar). */
    private View mBabyChatListButton;
    private boolean mIsRefreshingSessionBar;

    /** Chip dot animators of the CURRENT chips, cancelled on rebuild and onStop. */
    private final List<ObjectAnimator> mDotPulseAnimators = new ArrayList<>();

    /** Dialogs this activity shows; dismissed in onDestroy so none leaks its window. */
    private final List<AlertDialog> mTrackedDialogs = new ArrayList<>();

    /**
     * Extra on the intent TermuxService uses to open this activity for a
     * session the user (or a plugin) explicitly asked to see. Notification
     * taps carry no such extra and therefore keep the current mode.
     */
    public static final String EXTRA_SHOW_SESSION = "com.termux.baby.SHOW_SESSION";

    /** Handles of sessions closed from the bar that were still dying (survives recreation). */
    private final Set<String> mCloseRequestedHandles = new HashSet<>();
    private static final String ARG_CLOSE_REQUESTED = "baby_close_requested";

    /**
     * Onboarding returned CANCELLED and its replacing new intent has not
     * arrived yet. Android delivers the result BEFORE onNewIntent when
     * singleTask destroys onboarding, so this pair decides re-showing.
     */
    private boolean mOnboardingCancelledAwaitingIntent;

    /**
     * The user left onboarding on purpose (Back on its first page) in this
     * activity instance. Scoped to the instance and its saved state, so a
     * recreation (dark mode, font, language) does not bring onboarding back,
     * but a fresh launcher start does until onboarding is completed.
     */
    private boolean mOnboardingUserExited;

    /** Optional extra a deliberate Back exit of onboarding may set; never re-shown then. */
    static final String EXTRA_ONBOARDING_USER_DISMISSED = BabyOnboardingActivity.EXTRA_ONBOARDING_USER_EXITED;

    /** The current touch gesture already switched modes: the children get CANCEL, not UP. */
    private boolean mModeSwitchedByThisGesture;

    /** Sessions closed from the bar while still running, waiting to exit. */
    private static final int CLOSE_WATCH_INTERVAL_MS = 100;
    private static final int CLOSE_WATCH_MAX_ATTEMPTS = 50;

    /** Retained, finished sessions the user has already looked at (by handle). */
    private final Set<String> mViewedFinishedSessions = new HashSet<>();

    /** A Pro-mode command requested before the service was bound / bootstrap done. */
    @Nullable
    private String mPendingProCommand;

    /** Agent last opened from the installer; picks the attach button's path notation. Null = plain path. */
    @Nullable private String mAttachAgentId;
    private View mBabyAttachButton;
    private static final int REQUEST_CODE_PICK_ATTACHMENT = 4711;

    /** The intent that opened an install-in-progress activity instance. */
    @Nullable
    private Intent mBootstrapIntent;

    // There is deliberately no activity-level install guard here: the single-flight
    // lock lives in TermuxInstaller, which joins every (re)created instance to the
    // running install and delivers its result to whichever instance is live.
    private static volatile WeakReference<TermuxActivity> sLiveInstance = new WeakReference<>(null);

    private boolean mIsOnboardingInProgress;
    private boolean mIsOnboardingRequested;
    private boolean mIsBabyEnvironmentReady;
    private static final String ARG_ONBOARDING_IN_PROGRESS = "onboarding_in_progress";
    private static final String ARG_ONBOARDING_USER_EXITED = "onboarding_user_exited";
    private boolean mIsBootstrapSetupRunning = false;
    /** When the "setup is incomplete" repair offer was last shown or declined (0 = never). */
    private long mRepairOfferAt = 0L;
    private static final long REPAIR_OFFER_COOLDOWN_MS = 2L * 60L * 1000L;
    private static final int CONTEXT_MENU_SELECT_URL_ID = 0;
    private static final int CONTEXT_MENU_SHARE_TRANSCRIPT_ID = 1;
    private static final int CONTEXT_MENU_SHARE_SELECTED_TEXT = 10;
    private static final int CONTEXT_MENU_AUTOFILL_USERNAME = 11;
    private static final int CONTEXT_MENU_AUTOFILL_PASSWORD = 2;
    private static final int CONTEXT_MENU_RESET_TERMINAL_ID = 3;
    private static final int CONTEXT_MENU_KILL_PROCESS_ID = 4;
    private static final int CONTEXT_MENU_STYLING_ID = 5;
    private static final int CONTEXT_MENU_TOGGLE_KEEP_SCREEN_ON = 6;
    private static final int CONTEXT_MENU_HELP_ID = 7;
    private static final int CONTEXT_MENU_SETTINGS_ID = 8;
    private static final int CONTEXT_MENU_REPORT_ID = 9;

    private static final String ARG_TERMINAL_TOOLBAR_TEXT_INPUT = "terminal_toolbar_text_input";
    private static final String ARG_ACTIVITY_RECREATED = "activity_recreated";

    private static final String LOG_TAG = "TermuxActivity";

    @Override
    public void onCreate(Bundle savedInstanceState) {
        Logger.logDebug(LOG_TAG, "onCreate");
        mIsOnResumeAfterOnCreate = true;

        if (savedInstanceState != null) {
            mIsActivityRecreated = savedInstanceState.getBoolean(ARG_ACTIVITY_RECREATED, false);
            mIsOnboardingInProgress = savedInstanceState.getBoolean(ARG_ONBOARDING_IN_PROGRESS);
            mOnboardingUserExited = savedInstanceState.getBoolean(ARG_ONBOARDING_USER_EXITED);
            String[] closing = savedInstanceState.getStringArray(ARG_CLOSE_REQUESTED);
            if (closing != null) mCloseRequestedHandles.addAll(Arrays.asList(closing));
        }

        // Delete ReportInfo serialized object files from cache older than 14 days
        ReportActivity.deleteReportInfoFilesOlderThanXDays(this, 14, false);

        // Load Termux app SharedProperties from disk
        mProperties = TermuxAppSharedProperties.getProperties();
        reloadProperties();

        setActivityTheme();

        super.onCreate(savedInstanceState);

        setContentView(R.layout.activity_termux);
        sLiveInstance = new WeakReference<>(this);

        // Load termux shared preferences
        // This will also fail if TermuxConstants.TERMUX_PACKAGE_NAME does not equal applicationId
        mPreferences = TermuxAppSharedPreferences.build(this, true);
        if (mPreferences == null) {
            // An AlertDialog should have shown to kill the app, so we don't continue running activity code
            mIsInvalidState = true;
            return;
        }

        setMargins();

        mTermuxActivityRootView = findViewById(R.id.activity_termux_root_view);
        mTermuxActivityRootView.setActivity(this);
        mTermuxActivityBottomSpaceView = findViewById(R.id.activity_termux_bottom_space_view);
        mTermuxActivityRootView.setOnApplyWindowInsetsListener(new TermuxActivityRootView.WindowInsetsListener());

        View content = findViewById(android.R.id.content);
        content.setOnApplyWindowInsetsListener((v, insets) -> {
            mNavBarHeight = insets.getSystemWindowInsetBottom();
            return insets;
        });

        if (mProperties.isUsingFullScreen()) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
        }

        setTermuxTerminalViewAndClients();

        setTerminalToolbarView(savedInstanceState);

        setSettingsButtonView();

        setNewSessionButtonView();

        setToggleKeyboardView();

        registerForContextMenu(mTerminalView);

        setBabyModeViews();
        if (mBabyModeController != null) mBabyModeController.restoreState(savedInstanceState);

        ensureHushLoginOnce();

        FileReceiverActivity.updateFileReceiverActivityComponentsState(this);

        try {
            // Start the {@link TermuxService} and make it run regardless of who is bound to it
            Intent serviceIntent = new Intent(this, TermuxService.class);
            startService(serviceIntent);

            // Attempt to bind to the service, this will call the {@link #onServiceConnected(ComponentName, IBinder)}
            // callback if it succeeds.
            if (!bindService(serviceIntent, this, 0))
                throw new RuntimeException("bindService() failed");
        } catch (Exception e) {
            Logger.logStackTraceWithMessage(LOG_TAG,"TermuxActivity failed to start TermuxService", e);
            Logger.showToast(this,
                getString(e.getMessage() != null && e.getMessage().contains("app is in background") ?
                    R.string.error_termux_service_start_failed_bg : R.string.error_termux_service_start_failed_general),
                true);
            mIsInvalidState = true;
            return;
        }

        // Send the {@link TermuxConstants#BROADCAST_TERMUX_OPENED} broadcast to notify apps that Termux
        // app has been opened.
        TermuxUtils.sendTermuxOpenedBroadcast(this);

        Intent launch = getIntent();
        boolean showSessionAsked = launch != null && launch.getBooleanExtra(EXTRA_SHOW_SESSION, false);
        mIsOnboardingRequested = !mIsOnboardingInProgress && !mOnboardingUserExited
            && !showSessionAsked
            && BabyOnboardingActivity.shouldShowOnboarding(this);
    }

    @Override
    public void onStart() {
        super.onStart();

        Logger.logDebug(LOG_TAG, "onStart");

        if (mIsInvalidState) return;

        mIsVisible = true;
        sIsAppVisible = true;
        clearBabyDoneNotifications();

        // The chip pulse animators were stopped in onStop; rebuild the bar so
        // live chips pulse again.
        mSessionBarSignature = null;

        if (mTermuxTerminalSessionActivityClient != null)
            mTermuxTerminalSessionActivityClient.onStart();

        if (mTermuxTerminalViewClient != null)
            mTermuxTerminalViewClient.onStart();

        if (mPreferences.isTerminalMarginAdjustmentEnabled())
            addTermuxActivityRootViewGlobalLayoutListener();

        registerTermuxActivityBroadcastReceiver();
    }

    @Override
    public void onResume() {
        super.onResume();

        Logger.logVerbose(LOG_TAG, "onResume");

        if (mIsInvalidState) return;

        // mIsOnboardingInProgress is NOT cleared here: onResume fires right
        // after onCreate launched onboarding, and clearing it would kill the
        // "do not finish while onboarding is up" guard in onServiceConnected.
        // It is cleared in onActivityResult when onboarding actually returns.

        // Session bar: refresh now and keep it fresh while the activity is up.
        refreshSessionBar();
        mSessionBarHandler.removeCallbacks(mSessionBarPoll);
        mSessionBarHandler.postDelayed(mSessionBarPoll, 2500);

        // Sync Baby/Pro mode state before terminal view client adjusts soft keyboard
        if (mBabyModeController != null) {
            boolean shouldBeBabyMode = BabyPreferences.isBabyMode(this);
            if (shouldBeBabyMode != mIsBabyModeActive) {
                applyModeUi(shouldBeBabyMode, false);
            } else if (mIsBabyModeActive) {
                mBabyModeController.refreshState();
                updateBabySystemBarsAppearance(true);
            }
        }
        // Whatever happened while we were away (service restarted, session
        // removed from the drawer), the bar and the visible session must
        // agree with the service again.
        ensureCurrentSessionAlive();

        // Reload Extra Keys immediately if the user changed the preset in Settings
        String currentExtraKeysPreset = BabyPreferences.getExtraKeysPreset(this);
        if (mAppliedExtraKeysPreset != null && !mAppliedExtraKeysPreset.equals(currentExtraKeysPreset)) {
            mAppliedExtraKeysPreset = currentExtraKeysPreset;
            reloadExtraKeysView();
        }

        if (mTermuxTerminalSessionActivityClient != null)
            mTermuxTerminalSessionActivityClient.onResume();

        if (mTermuxTerminalViewClient != null)
            mTermuxTerminalViewClient.onResume();

        if (mIsVisible && mTermuxService != null && mTermuxService.isTermuxSessionsEmpty()) {
            ensureBootstrapAndInitialSession(null);
        } else if (mIsVisible && mTermuxService != null) {
            joinRunningInstallIfAny();
        }
        showOnboardingWhenReady();
        // No replacing intent followed the cancelled onboarding: it was a
        // deliberate exit (Back), so it is not shown again until the next start.
        mOnboardingCancelledAwaitingIntent = false;
        sweepCloseRequestedSessions();

        // Check if a crash happened on last run of the app or if a plugin crashed and show a
        // notification with the crash details if it did
        TermuxCrashUtils.notifyAppCrashFromCrashLogFile(this, LOG_TAG);

        mIsOnResumeAfterOnCreate = false;
    }

    @Override
    protected void onStop() {
        super.onStop();

        Logger.logDebug(LOG_TAG, "onStop");

        if (mIsInvalidState) return;

        mIsVisible = false;
        sIsAppVisible = false;

        if (mTermuxTerminalSessionActivityClient != null)
            mTermuxTerminalSessionActivityClient.onStop();

        if (mTermuxTerminalViewClient != null)
            mTermuxTerminalViewClient.onStop();

        removeTermuxActivityRootViewGlobalLayoutListener();

        mSessionBarHandler.removeCallbacks(mSessionBarPoll);
        // A pulsing dot on an invisible activity only burns battery.
        cancelDotPulseAnimators();
        mSessionBarSignature = null; // restart live chips' pulse on the next start

        unregisterTermuxActivityBroadcastReceiver();
        DrawerLayout drawer = getDrawer();
        if (drawer != null) drawer.closeDrawers();
    }

    @Override
    public void onDestroy() {
        super.onDestroy();

        Logger.logDebug(LOG_TAG, "onDestroy");

        // Stop the session-bar poller here too (onStop alone is not a
        // guarantee — a destroy without a preceding stop would leak it).
        mSessionBarHandler.removeCallbacksAndMessages(null);
        mSessionLoadExecutor.shutdownNow();
        cancelDotPulseAnimators();
        dismissTrackedDialogs();

        if (sLiveInstance.get() == this) sLiveInstance = new WeakReference<>(null);

        if (mBabyModeController != null) {
            mBabyModeController.destroy();
            mBabyModeController = null;
        }

        if (mIsInvalidState) return;

        if (mTermuxService != null) {
            // Do not leave service and session clients with references to activity.
            mTermuxService.unsetTermuxTerminalSessionClient();
            mTermuxService = null;
        }

        try {
            unbindService(this);
        } catch (Exception e) {
            // ignore.
        }
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle savedInstanceState) {
        Logger.logVerbose(LOG_TAG, "onSaveInstanceState");

        super.onSaveInstanceState(savedInstanceState);
        saveTerminalToolbarTextInput(savedInstanceState);
        savedInstanceState.putBoolean(ARG_ACTIVITY_RECREATED, true);
        savedInstanceState.putBoolean(ARG_ONBOARDING_IN_PROGRESS, mIsOnboardingInProgress);
        savedInstanceState.putBoolean(ARG_ONBOARDING_USER_EXITED, mOnboardingUserExited);
        savedInstanceState.putStringArray(ARG_CLOSE_REQUESTED,
            mCloseRequestedHandles.toArray(new String[0]));
        // Open sheet / typed-but-unsent dialog text survive recreation (the
        // activity is recreated on dark-mode, font-scale and language changes).
        if (mBabyModeController != null) mBabyModeController.saveState(savedInstanceState);
    }

    /**
     * singleTask: a notification tap, launcher shortcut or plugin intent
     * arrives here instead of creating an instance.
     */
    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        Logger.logDebug(LOG_TAG, "onNewIntent");
        if (mIsInvalidState) return;

        // singleTask clears every activity above this one, which destroys a
        // running onboarding. If it was not completed, show it again once
        // this activity resumes (onResume -> showOnboardingWhenReady).
        // A session somebody explicitly asked to see wins: onboarding is not
        // forced back over it (it is offered again at the next start).
        final boolean showSessionAsked = intent != null
            && intent.getBooleanExtra(EXTRA_SHOW_SESSION, false);
        if ((mIsOnboardingInProgress || mOnboardingCancelledAwaitingIntent)
            && !BabyPreferences.isOnboardingCompleted(this)) {
            mIsOnboardingInProgress = false;
            mOnboardingCancelledAwaitingIntent = false;
            mIsOnboardingRequested = !showSessionAsked && !mOnboardingUserExited;
        }

        if (mTermuxService == null || mTermuxTerminalSessionActivityClient == null) {
            // Not bound yet: onServiceConnected consumes getIntent().
            setIntent(intent);
            return;
        }
        setIntent(null);

        if (intent != null && Intent.ACTION_RUN.equals(intent.getAction())) {
            // Launcher "New session" shortcut while the activity is alive.
            if (mTermuxService.isTermuxSessionsEmpty()) {
                ensureBootstrapAndInitialSession(intent);
            } else {
                boolean isFailSafe = intent.getBooleanExtra(TERMUX_ACTIVITY.EXTRA_FAILSAFE_SESSION, false);
                mTermuxTerminalSessionActivityClient.addNewSession(isFailSafe, null);
                showRequestedSessionInPro();
            }
        } else {
            // A RUN_COMMAND / session action asked for its session to be
            // shown (explicit extra): bring it to the front instead of
            // hiding it behind Easy Home. A plain notification tap carries
            // no extra and keeps the current mode.
            if (intent != null && intent.getBooleanExtra(EXTRA_SHOW_SESSION, false)) {
                showRequestedSessionInPro();
            }
        }
        refreshSessionBar();
    }

    /** A session was explicitly requested (shortcut, plugin): show the terminal, not Easy Home. */
    private void showRequestedSessionInPro() {
        if (mIsBabyModeActive) switchToProMode(null);
    }





    /**
     * Part of the {@link ServiceConnection} interface. The service is bound with
     * {@link #bindService(Intent, ServiceConnection, int)} in {@link #onCreate(Bundle)} which will cause a call to this
     * callback method.
     */
    @Override
    public void onServiceConnected(ComponentName componentName, IBinder service) {
        Logger.logDebug(LOG_TAG, "onServiceConnected");

        if (isFinishing() || isDestroyed()) return;
        mTermuxService = ((TermuxService.LocalBinder) service).service;

        setTermuxSessionsListView();

        final Intent intent = getIntent();
        setIntent(null);

        if (mTermuxService.isTermuxSessionsEmpty()) {
            if (mIsVisible || mIsOnboardingInProgress) {
                // Onboarding may already cover this activity (the bind arrived
                // after onStop): its "try" step needs the environment, so the
                // install must not wait until onboarding is closed.
                ensureBootstrapAndInitialSession(intent);
            } else {
                // The service connected while not in foreground - just bail out.
                finishActivityIfNotFinishing();
            }
        } else {
            ensureHushLoginOnce();
            BabyShellDefaults.ensureDefaultShellFiles();
            // An in-app repair started by an earlier instance (recreation):
            // wait for it here, whatever the number of sessions.
            joinRunningInstallIfAny();
            markBabyEnvironmentReady();

            // If termux was started from launcher "New session" shortcut and activity is recreated,
            // then the original intent will be re-delivered, resulting in a new session being re-added
            // each time.
            if (!mIsActivityRecreated && intent != null && Intent.ACTION_RUN.equals(intent.getAction())) {
                // Android 7.1 app shortcut from res/xml/shortcuts.xml.
                boolean isFailSafe = intent.getBooleanExtra(TERMUX_ACTIVITY.EXTRA_FAILSAFE_SESSION, false);
                mTermuxTerminalSessionActivityClient.addNewSession(isFailSafe, null);
                // The user asked for a session: do not hide it behind Easy Home.
                showRequestedSessionInPro();
            } else {
                mTermuxTerminalSessionActivityClient.setCurrentSession(mTermuxTerminalSessionActivityClient.getCurrentStoredSessionOrLast());
                // The service opened us for a session someone asked to see
                // (works however the instance came to exist, not only on a
                // process cold start). Not re-applied after a recreation.
                if (!mIsActivityRecreated && intent != null
                    && intent.getBooleanExtra(EXTRA_SHOW_SESSION, false)) {
                    showRequestedSessionInPro();
                }
            }
            showOnboardingWhenReady();
        }

        // Update the {@link TerminalSession} and {@link TerminalEmulator} clients.
        mTermuxService.setTermuxTerminalSessionClient(mTermuxTerminalSessionActivityClient);

        runPendingProCommand();
        sweepCloseRequestedSessions();
        refreshSessionBar();
    }

    @Override
    public void onServiceDisconnected(ComponentName name) {
        Logger.logDebug(LOG_TAG, "onServiceDisconnected");

        // Respect being stopped from the {@link TermuxService} notification action.
        mTermuxService = null;
        finishActivityIfNotFinishing();
    }






    private void reloadProperties() {
        mProperties.loadTermuxPropertiesFromDisk();

        if (mTermuxTerminalViewClient != null)
            mTermuxTerminalViewClient.onReloadProperties();
    }



    private void setActivityTheme() {
        // Update NightMode.APP_NIGHT_MODE
        TermuxThemeUtils.setAppNightMode(mProperties.getNightMode());

        // Set activity night mode. If NightMode.SYSTEM is set, then android will automatically
        // trigger recreation of activity when uiMode/dark mode configuration is changed so that
        // day or night theme takes affect.
        AppCompatActivityUtils.setNightMode(this, NightMode.getAppNightMode().getName(), true);
    }

    private void setMargins() {
        RelativeLayout relativeLayout = findViewById(R.id.activity_termux_root_relative_layout);
        if (mIsBabyModeActive) {
            ViewUtils.setLayoutMarginsInDp(relativeLayout, 0, 0, 0, 0);
            return;
        }
        int marginHorizontal = mProperties.getTerminalMarginHorizontal();
        int marginVertical = mProperties.getTerminalMarginVertical();
        ViewUtils.setLayoutMarginsInDp(relativeLayout, marginHorizontal, marginVertical, marginHorizontal, marginVertical);
    }



    public void addTermuxActivityRootViewGlobalLayoutListener() {
        getTermuxActivityRootView().getViewTreeObserver().addOnGlobalLayoutListener(getTermuxActivityRootView());
    }

    public void removeTermuxActivityRootViewGlobalLayoutListener() {
        if (getTermuxActivityRootView() != null)
            getTermuxActivityRootView().getViewTreeObserver().removeOnGlobalLayoutListener(getTermuxActivityRootView());
    }



    private void setTermuxTerminalViewAndClients() {
        // Set termux terminal view and session clients
        mTermuxTerminalSessionActivityClient = new TermuxTerminalSessionActivityClient(this);
        mTermuxTerminalViewClient = new TermuxTerminalViewClient(this, mTermuxTerminalSessionActivityClient);

        // Set termux terminal view
        mTerminalView = findViewById(R.id.terminal_view);
        mTerminalView.setTerminalViewClient(mTermuxTerminalViewClient);

        if (mTermuxTerminalViewClient != null)
            mTermuxTerminalViewClient.onCreate();

        if (mTermuxTerminalSessionActivityClient != null)
            mTermuxTerminalSessionActivityClient.onCreate();
    }

    private void setTermuxSessionsListView() {
        ListView termuxSessionsListView = findViewById(R.id.terminal_sessions_list);
        mTermuxSessionListViewController = new TermuxSessionsListViewController(this, mTermuxService.getTermuxSessions());
        termuxSessionsListView.setAdapter(mTermuxSessionListViewController);
        termuxSessionsListView.setOnItemClickListener(mTermuxSessionListViewController);
        termuxSessionsListView.setOnItemLongClickListener(mTermuxSessionListViewController);
    }



    private void setTerminalToolbarView(Bundle savedInstanceState) {
        mAppliedExtraKeysPreset = BabyPreferences.getExtraKeysPreset(this);
        mTermuxTerminalExtraKeys = new TermuxTerminalExtraKeys(this, mTerminalView,
            mTermuxTerminalViewClient, mTermuxTerminalSessionActivityClient);

        final ViewPager terminalToolbarViewPager = getTerminalToolbarViewPager();
        if (mPreferences.shouldShowTerminalToolbar()) terminalToolbarViewPager.setVisibility(View.VISIBLE);

        ViewGroup.LayoutParams layoutParams = terminalToolbarViewPager.getLayoutParams();
        mTerminalToolbarDefaultHeight = layoutParams.height;

        setTerminalToolbarHeight();

        String savedTextInput = null;
        if (savedInstanceState != null)
            savedTextInput = savedInstanceState.getString(ARG_TERMINAL_TOOLBAR_TEXT_INPUT);

        terminalToolbarViewPager.setAdapter(new TerminalToolbarViewPager.PageAdapter(this, savedTextInput));
        terminalToolbarViewPager.addOnPageChangeListener(new TerminalToolbarViewPager.OnPageChangeListener(this, terminalToolbarViewPager));
    }

    private void reloadExtraKeysView() {
        if (mTermuxTerminalExtraKeys != null) {
            mTermuxTerminalExtraKeys.setExtraKeys();
            if (mExtraKeysView != null) {
                mExtraKeysView.setButtonTextAllCaps(mProperties.shouldExtraKeysTextBeAllCaps());
                mExtraKeysView.reload(mTermuxTerminalExtraKeys.getExtraKeysInfo(), mTerminalToolbarDefaultHeight);
            }
        }
        setTerminalToolbarHeight();
    }

    private void setTerminalToolbarHeight() {
        final ViewPager terminalToolbarViewPager = getTerminalToolbarViewPager();
        if (terminalToolbarViewPager == null) return;

        int rowCount = (mTermuxTerminalExtraKeys == null || mTermuxTerminalExtraKeys.getExtraKeysInfo() == null)
            ? 0
            : mTermuxTerminalExtraKeys.getExtraKeysInfo().getMatrix().length;

        float baseHeightPx;
        if (rowCount <= 0) {
            baseHeightPx = 0f;
        } else if (rowCount == 1) {
            // Comfortable 1-row touch strip (~48dp from layout_height)
            baseHeightPx = mTerminalToolbarDefaultHeight;
        } else {
            // Spacious multi-row layout (48dp per row = Material minimum touch
            // target, ~96dp for 2 rows) so extra keys stay easy to tap on phones
            float multiRowHeightPx = TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, 48f, getResources().getDisplayMetrics());
            baseHeightPx = multiRowHeightPx * rowCount;
        }

        ViewGroup.LayoutParams layoutParams = terminalToolbarViewPager.getLayoutParams();
        layoutParams.height = Math.round(baseHeightPx * mProperties.getTerminalToolbarHeightScaleFactor());
        terminalToolbarViewPager.setLayoutParams(layoutParams);
    }

    public void toggleTerminalToolbar() {
        final ViewPager terminalToolbarViewPager = getTerminalToolbarViewPager();
        if (terminalToolbarViewPager == null) return;

        final boolean showNow = mPreferences.toogleShowTerminalToolbar();
        Logger.showToast(this, (showNow ? getString(R.string.msg_enabling_terminal_toolbar) : getString(R.string.msg_disabling_terminal_toolbar)), true);
        terminalToolbarViewPager.setVisibility((!mIsBabyModeActive && showNow) ? View.VISIBLE : View.GONE);
        if (!mIsBabyModeActive && showNow && isTerminalToolbarTextInputViewSelected()) {
            // Focus the text input view if just revealed.
            findViewById(R.id.terminal_toolbar_text_input).requestFocus();
        }
    }

    private void saveTerminalToolbarTextInput(Bundle savedInstanceState) {
        if (savedInstanceState == null) return;

        final EditText textInputView = findViewById(R.id.terminal_toolbar_text_input);
        if (textInputView != null) {
            String textInput = textInputView.getText().toString();
            if (!textInput.isEmpty()) savedInstanceState.putString(ARG_TERMINAL_TOOLBAR_TEXT_INPUT, textInput);
        }
    }



    private void setSettingsButtonView() {
        ImageButton settingsButton = findViewById(R.id.settings_button);
        settingsButton.setOnClickListener(v -> {
            ActivityUtils.startActivity(this, new Intent(this, SettingsActivity.class));
        });
    }

    private void setNewSessionButtonView() {
        View newSessionButton = findViewById(R.id.new_session_button);
        newSessionButton.setOnClickListener(v -> mTermuxTerminalSessionActivityClient.addNewSession(false, null));
        newSessionButton.setOnLongClickListener(v -> {
            TextInputDialogUtils.textInput(TermuxActivity.this, R.string.title_create_named_session, null,
                R.string.action_create_named_session_confirm, text -> mTermuxTerminalSessionActivityClient.addNewSession(false, text),
                R.string.action_new_session_failsafe, text -> mTermuxTerminalSessionActivityClient.addNewSession(true, text),
                -1, null, null);
            return true;
        });
    }

    private void setToggleKeyboardView() {
        findViewById(R.id.toggle_keyboard_button).setOnClickListener(v -> {
            mTermuxTerminalViewClient.onToggleSoftKeyboardRequest();
            getDrawer().closeDrawers();
        });

        findViewById(R.id.toggle_keyboard_button).setOnLongClickListener(v -> {
            toggleTerminalToolbar();
            return true;
        });
    }

    private void setBabyModeViews() {
        mBabyTopBar = findViewById(R.id.baby_top_bar);
        mBabyModeEasyTab = findViewById(R.id.baby_mode_easy_tab);
        mBabyModeProTab = findViewById(R.id.baby_mode_pro_tab);
        View babySettingsButton = findViewById(R.id.baby_settings_button);
        View babyHomeRoot = findViewById(R.id.baby_home_root);

        if (babyHomeRoot != null) {
            mBabyModeController = new BabyModeController(this, babyHomeRoot, new BabyModeController.HostCallbacks() {
                @Override
                public void onSwitchToProMode(@Nullable String optionalCommandToRun) {
                    switchToProMode(optionalCommandToRun);
                }

                @Override
                public void onTypeInProMode(@Nullable String commandToType) {
                    typeCommandInProTerminal(commandToType);
                }

                @Override
                public void onAgentLaunched(@NonNull String agentId) {
                    mAttachAgentId = agentId;
                }

                @Override
                public void onOpenSettings() {
                    ActivityUtils.startActivity(TermuxActivity.this, new Intent(TermuxActivity.this, SettingsActivity.class));
                }

                @Override
                public void onRunSessionsChanged() {
                    refreshSessionBar();
                }

                @Override
                public void onRepairRequested() {
                    // An explicit tap: no cooldown.
                    mRepairOfferAt = 0L;
                    startUserRepair();
                }
            }, ((TermuxApplication) getApplication()).getBabyRunSessions());
        }

        if (mBabyModeEasyTab != null) {
            mBabyModeEasyTab.setOnClickListener(v -> switchToBabyMode());
        }
        if (mBabyModeProTab != null) {
            mBabyModeProTab.setOnClickListener(v -> switchToProMode(null));
        }
        mSessionBar = findViewById(R.id.baby_session_bar);
        mSessionBarChips = findViewById(R.id.baby_session_bar_chips);
        setUpModeSwipe();
        refreshSessionBar();
        if (babySettingsButton != null) {
            babySettingsButton.setOnClickListener(v ->
                ActivityUtils.startActivity(this, new Intent(this, SettingsActivity.class))
            );
        }

        mBabyAttachButton = findViewById(R.id.baby_attach_button);
        if (mBabyAttachButton != null) {
            mBabyAttachButton.setOnClickListener(v -> pickAttachment());
        }

        View babyCommandListButton = findViewById(R.id.baby_command_list_button);
        if (babyCommandListButton != null) {
            babyCommandListButton.setOnClickListener(v -> {
                if (isFinishing() || isDestroyed()) return;
                // Find a running CLI agent off the UI thread (reads /proc), then show
                // its own commands above the normal list.
                TerminalSession agentSession = getCurrentSession();
                final int shellPid = agentSession == null ? -1 : agentSession.getPid();
                new Thread(() -> {
                    String agentId = com.termux.app.baby.BabyAgentCommands.detectRunningAgent(shellPid);
                    runOnUiThread(() -> {
                        if (isFinishing() || isDestroyed()) return;
                        new com.termux.app.baby.BabyCommandReferenceSheet(this, agentId).show();
                    });
                }, "BabyAgentDetect").start();
            });
        }

        mBabyChatListButton = findViewById(R.id.baby_chat_list_button);
        if (mBabyChatListButton != null) {
            mBabyChatListButton.setOnClickListener(v -> {
                if (isFinishing() || isDestroyed()) return;
                com.termux.app.baby.BabyActionCatalog.AgentSpec agent = getRunningAgent();
                if (agent == null) return;
                new com.termux.app.baby.BabyChatListSheet(this, agent,
                    command -> switchToProMode(command)).show();
            });
        }

        applyModeUi(BabyPreferences.isBabyMode(this), false);
    }

    /** The CLI agent running in the terminal tab on screen (Pro mode), or null. */
    @Nullable
    private com.termux.app.baby.BabyActionCatalog.AgentSpec getRunningAgent() {
        if (mIsBabyModeActive || mTermuxService == null) return null;
        TerminalSession current = getCurrentSession();
        if (current == null || !current.isRunning()) return null;
        TermuxSession ts = mTermuxService.getTermuxSessionForTerminalSession(current);
        if (ts == null) return null;
        String[] args = ts.getExecutionCommand().arguments;
        if (args == null || args.length < 2) return null;
        return com.termux.app.baby.BabyAgentResume.detectAgent(args[1]);
    }

    /** The chat list button shows only while an agent is running on screen. */
    private void updateChatListButton() {
        if (mBabyChatListButton == null) return;
        mBabyChatListButton.setVisibility(getRunningAgent() != null ? View.VISIBLE : View.GONE);
    }

    /** Shows a dialog that is dismissed with the activity (no leaked window). */
    private void showTrackedDialog(@NonNull AlertDialog dialog) {
        if (isFinishing() || isDestroyed()) return;
        mTrackedDialogs.add(dialog);
        dialog.setOnDismissListener(d -> mTrackedDialogs.remove(dialog));
        try {
            dialog.show();
        } catch (RuntimeException e) {
            mTrackedDialogs.remove(dialog);
        }
    }

    private void dismissTrackedDialogs() {
        for (AlertDialog dialog : new ArrayList<>(mTrackedDialogs)) {
            try {
                dialog.setOnDismissListener(null);
                if (dialog.isShowing()) dialog.dismiss();
            } catch (RuntimeException ignored) {
            }
        }
        mTrackedDialogs.clear();
    }

    /**
     * The close (X) button of a terminal chip. A session that is already
     * finished and is NOT the last one has nothing left to lose, so it just
     * goes. A running one, or the last one (closing it exits the app), asks
     * first. After the confirmation a running process is actually killed
     * (SIGKILL, same as the drawer's "Kill process") and the session leaves
     * the service list as soon as it has exited.
     */
    private void requestCloseTerminalSession(@NonNull TerminalSession terminalSession) {
        TermuxService service = mTermuxService;
        if (service == null || service.getIndexOfSession(terminalSession) < 0) {
            // Already gone (stale chip): just redraw.
            mSessionBarSignature = null;
            refreshSessionBar();
            return;
        }
        final boolean running = terminalSession.isRunning();
        final boolean isLast = service.getTermuxSessionsSize() <= 1;
        if (!running && !isLast) {
            removeTerminalSession(terminalSession);
            return;
        }
        String message = getString(running
            ? R.string.baby_session_close_terminal_message
            : R.string.baby_p3_session_close_ended_message);
        if (running) message += "\n" + getString(R.string.baby_p3_session_close_tree_note);
        if (isLast) {
            message += "\n" + getString(R.string.baby_session_close_last_message);
        }
        showTrackedDialog(new AlertDialog.Builder(this)
            .setTitle(R.string.baby_session_close_title)
            .setMessage(message)
            .setNegativeButton(R.string.baby_install_confirm_cancel, null)
            .setPositiveButton(R.string.baby_session_close_button,
                (dialog, which) -> closeTerminalSessionNow(terminalSession))
            .create());
    }

    private void closeTerminalSessionNow(@NonNull TerminalSession terminalSession) {
        TermuxService service = mTermuxService;
        if (service == null || service.getIndexOfSession(terminalSession) < 0) {
            mSessionBarSignature = null;
            refreshSessionBar();
            return;
        }
        if (terminalSession.isRunning()) {
            mCloseRequestedHandles.add(terminalSession.mHandle);
            // Stops the whole process tree, not only the shell: background
            // jobs, nohup'd and setsid'd children belong to this session too.
            TerminalSessionKiller.killSessionTree(terminalSession);
            watchSessionExitThenRemove(terminalSession, 0);
        } else {
            removeTerminalSession(terminalSession);
        }
    }

    /**
     * SIGKILL is delivered asynchronously: the session only reports
     * "finished" once the process exit has been observed. Poll briefly (main
     * thread, cancelled with the activity) and remove it then.
     */
    private void watchSessionExitThenRemove(@NonNull TerminalSession terminalSession, int attempt) {
        mSessionBarHandler.postDelayed(() -> {
            if (isFinishing() || isDestroyed()) return;
            if (!terminalSession.isRunning()) {
                removeTerminalSession(terminalSession);
            } else if (attempt < CLOSE_WATCH_MAX_ATTEMPTS) {
                watchSessionExitThenRemove(terminalSession, attempt + 1);
            } else {
                showToast(getString(R.string.baby_p3_session_close_failed), true);
                mSessionBarSignature = null;
                refreshSessionBar();
            }
        }, CLOSE_WATCH_INTERVAL_MS);
    }

    /**
     * Removes a FINISHED terminal session. Unlike the Enter-key path used by
     * the terminal ({@code removeFinishedSession}, written for "Enter on the
     * session on screen"), this only moves the visible session when the
     * removed one WAS the visible one; closing any other chip never changes
     * what the user is looking at. If it was the last session the app exits
     * (the confirmation already said so).
     */
    private void removeTerminalSession(@NonNull TerminalSession terminalSession) {
        TermuxService service = mTermuxService;
        if (service == null) return;

        TerminalSession before = getCurrentSession();
        boolean wasCurrent = before == terminalSession;
        int index = service.removeTermuxSession(terminalSession);
        if (index < 0) {
            mSessionBarSignature = null;
            refreshSessionBar();
            return;
        }
        if (service.getIndexOfSession(terminalSession) >= 0) {
            // finish() ignores a session whose process is still alive.
            mSessionBarSignature = null;
            refreshSessionBar();
            return;
        }
        mViewedFinishedSessions.remove(terminalSession.mHandle);
        mCloseRequestedHandles.remove(terminalSession.mHandle);

        int size = service.getTermuxSessionsSize();
        if (size == 0) {
            finishActivityIfNotFinishing();
            return;
        }
        if (wasCurrent || before == null || service.getIndexOfSession(before) < 0) {
            TermuxSession next = service.getTermuxSession(Math.min(index, size - 1));
            if (next != null && mTermuxTerminalSessionActivityClient != null) {
                mTermuxTerminalSessionActivityClient.setCurrentSession(next.getTerminalSession());
            }
        }
        termuxSessionListNotifyUpdated();
        mSessionBarSignature = null;
        refreshSessionBar();
    }

    /**
     * A session closed from the bar is removed once it has exited. When the
     * activity was recreated (dark mode, font size) within the watch window
     * the polling callbacks were lost, so finish the job here.
     */
    private void sweepCloseRequestedSessions() {
        TermuxService service = mTermuxService;
        if (service == null || mCloseRequestedHandles.isEmpty()) return;
        for (String handle : new ArrayList<>(mCloseRequestedHandles)) {
            TerminalSession session = service.getTerminalSessionForHandle(handle);
            if (session == null) {
                mCloseRequestedHandles.remove(handle);
            } else if (!session.isRunning()) {
                removeTerminalSession(session);
                mCloseRequestedHandles.remove(handle);
            } else {
                watchSessionExitThenRemove(session, 0);
            }
        }
    }

    /**
     * Keeps the visible terminal attached to a session the service still
     * holds. Covers a service that restarted, or a session removed from the
     * drawer, while the activity was in the background.
     */
    private void ensureCurrentSessionAlive() {
        TermuxService service = mTermuxService;
        if (service == null || mTermuxTerminalSessionActivityClient == null) return;
        TerminalSession current = getCurrentSession();
        if (current != null && service.getIndexOfSession(current) >= 0) return;
        TermuxSession last = service.getLastTermuxSession();
        if (last != null) {
            mTermuxTerminalSessionActivityClient.setCurrentSession(last.getTerminalSession());
        }
    }

    /** Asks before the bar's close button stops a still-running Baby run. */
    private void confirmCloseRunSession(@NonNull BabyRunSession runSession) {
        showTrackedDialog(new AlertDialog.Builder(this)
            .setTitle(R.string.baby_session_close_title)
            .setMessage(getString(R.string.baby_session_close_run_message, runSession.title)
                + (runSession.outputFormat == BabyAction.OutputFormat.INSTALL
                        || com.termux.app.baby.BabyInterruptedRunStore.isPackageCommand(runSession.command)
                    ? "\n" + getString(R.string.baby_p1_stop_install_warning) : ""))
            .setNegativeButton(R.string.baby_install_confirm_cancel, null)
            .setPositiveButton(R.string.baby_session_close_button, (dialog, which) -> {
                if (mBabyModeController != null) {
                    mBabyModeController.dismissRunSession(runSession);
                }
                refreshSessionBar();
            })
            .create());
    }

    /**
     * The session bar lives in ONE place in both modes: a strip in the
     * root column directly under the top bar (the top of the screen is
     * identical in Easy and Pro, user decision 2026-11-25). Earlier Pro
     * placements floated it over the terminal, where it covered output
     * and collided with the mode pill — both problems disappear when the
     * bar simply stays in the column.
     */
    static void placeSessionBarForMode(@NonNull View sessionBar, @Nullable View topBar) {
        if (topBar == null || topBar.getParent() == null) return;
        ViewGroup root = (ViewGroup) topBar.getParent();
        if (sessionBar.getParent() != root) {
            ViewGroup old = (ViewGroup) sessionBar.getParent();
            if (old != null) old.removeView(sessionBar);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            root.addView(sessionBar, root.indexOfChild(topBar) + 1, lp);
        }
        sessionBar.setBackgroundColor(
            ContextCompat.getColor(sessionBar.getContext(), R.color.baby_bg));
        sessionBar.setElevation(0f);
    }

    private void placeSessionBar() {
        if (mSessionBar == null) return;
        placeSessionBarForMode(mSessionBar, mBabyTopBar);
    }

    /**
     * Decides whether a horizontal fling switches modes. Deliberately
     * strict — a fast, long, mostly-horizontal fling only — so terminal
     * text selection, scrolling and drawer gestures never trigger it.
     * Swipe left goes forward to Pro; swipe right comes back to Easy.
     *
     * @return the target mode (TRUE = Easy, FALSE = Pro), or null when
     * the fling is not a mode switch.
     */
    @Nullable
    static Boolean swipeTargetMode(boolean babyMode, float deltaX, float deltaY,
                                   float velocityX, float minDistancePx, float minVelocityPx) {
        if (Math.abs(deltaX) < minDistancePx) return null;
        if (Math.abs(velocityX) < minVelocityPx) return null;
        if (Math.abs(deltaX) < 2f * Math.abs(deltaY)) return null;
        if (deltaX < 0 && babyMode) return Boolean.FALSE;
        if (deltaX > 0 && !babyMode) return Boolean.TRUE;
        return null;
    }

    private GestureDetector mModeSwipeDetector;

    /**
     * True while the current gesture started on a view that owns horizontal
     * swipes itself (session chip bar, toolbar pager) or on the drawer's
     * open edge — those gestures must never also switch modes.
     */
    private boolean mModeSwipeGestureBlocked;

    /** Left-edge width (px) treated as a drawer-open swipe, not a mode swipe. */
    private float modeSwipeDrawerEdgePx() {
        return 32f * getResources().getDisplayMetrics().density;
    }

    /**
     * Hit test in screen coordinates, the same space as
     * {@link View#getLocationOnScreen}. A window-relative Y sits higher
     * than the screen Y by the status-bar inset, so it misses this rect.
     */
    static boolean containsScreenPoint(
        int screenLeft, int screenTop, int width, int height, float rawX, float rawY
    ) {
        return rawX >= screenLeft && rawX < screenLeft + width
            && rawY >= screenTop && rawY < screenTop + height;
    }

    private static boolean isPointInView(@Nullable View view, float rawX, float rawY) {
        if (view == null || view.getVisibility() != View.VISIBLE) return false;
        int[] location = new int[2];
        view.getLocationOnScreen(location);
        return containsScreenPoint(
            location[0], location[1], view.getWidth(), view.getHeight(), rawX, rawY);
    }

    private boolean isModeSwipeBlockedStart(@NonNull MotionEvent ev) {
        // The drawer's open edge is the left of this window, so window X.
        if (ev.getX() <= modeSwipeDrawerEdgePx()) return true;
        if (!mIsBabyModeActive && mTerminalView != null) {
            // Dragging a text selection handle, or a swipe an app in the
            // terminal (tmux, vim with mouse on) receives as mouse events,
            // is not a request to switch modes.
            if (mTerminalView.isSelectingText()) return true;
            TerminalSession session = getCurrentSession();
            if (session != null && session.getEmulator() != null
                && session.getEmulator().isMouseTrackingActive()) return true;
        }
        // The chip bar and extra keys are located on screen, so raw X/Y.
        if (isPointInView(mSessionBar, ev.getRawX(), ev.getRawY())) return true;
        return isPointInView(getTerminalToolbarViewPager(), ev.getRawX(), ev.getRawY());
    }

    private void setUpModeSwipe() {
        final float density = getResources().getDisplayMetrics().density;
        final float minDistancePx = 96f * density;
        final float minVelocityPx = 550f * density;
        mModeSwipeDetector = new GestureDetector(this,
            new GestureDetector.SimpleOnGestureListener() {
                @Override
                public boolean onFling(MotionEvent e1, MotionEvent e2,
                                       float velocityX, float velocityY) {
                    if (e1 == null || e2 == null) return false;
                    Boolean target = swipeTargetMode(mIsBabyModeActive,
                        e2.getX() - e1.getX(), e2.getY() - e1.getY(),
                        velocityX, minDistancePx, minVelocityPx);
                    if (target == null) return false;
                    if (target) {
                        switchToBabyMode();
                    } else {
                        switchToProMode(null);
                    }
                    animateModeSwitch(target);
                    // The same UP must not also click the view under the
                    // finger: dispatchTouchEvent turns it into CANCEL.
                    mModeSwitchedByThisGesture = true;
                    return false;
                }
            });
    }

    /** Slides the freshly switched content in from the swipe's side. */
    private void animateModeSwitch(boolean toBaby) {
        View content = findViewById(R.id.activity_termux_root_relative_layout);
        if (content == null || content.getWidth() == 0) return;
        content.animate().cancel(); // a rapid second switch restarts cleanly
        float from = (toBaby ? -1f : 1f) * content.getWidth() * 0.22f;
        content.setTranslationX(from);
        content.setAlpha(0.55f);
        content.animate()
            .translationX(0f)
            .alpha(1f)
            .setDuration(230L)
            .setInterpolator(new android.view.animation.DecelerateInterpolator())
            .start();
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent ev) {
        if (ev.getActionMasked() == MotionEvent.ACTION_DOWN) {
            // Decide from where the gesture STARTS: a fling that began on
            // the chip bar / toolbar pager / drawer edge belongs to those
            // views, even if it ends over the terminal.
            mModeSwipeGestureBlocked = isModeSwipeBlockedStart(ev);
        }
        if (ev.getActionMasked() == MotionEvent.ACTION_DOWN) {
            mModeSwitchedByThisGesture = false;
        }
        if (mModeSwipeDetector != null && !mModeSwipeGestureBlocked) {
            mModeSwipeDetector.onTouchEvent(ev);
        }
        boolean gestureEnds = ev.getActionMasked() == MotionEvent.ACTION_UP
            || ev.getActionMasked() == MotionEvent.ACTION_CANCEL;
        if (gestureEnds) mModeSwipeGestureBlocked = false;
        if (mModeSwitchedByThisGesture) {
            // A recognised mode-switch swipe is a navigation gesture, not a
            // tap: cancel whatever view the finger started on, so it never
            // runs a command or opens a sheet as a side effect.
            if (gestureEnds) mModeSwitchedByThisGesture = false;
            MotionEvent cancel = MotionEvent.obtain(ev);
            try {
                cancel.setAction(MotionEvent.ACTION_CANCEL);
                super.dispatchTouchEvent(cancel);
            } finally {
                cancel.recycle();
            }
            return true;
        }
        return super.dispatchTouchEvent(ev);
    }

    /** Gentle alpha pulse for a live session chip's dot; stops on detach. */
    static ObjectAnimator startSessionDotPulse(@NonNull final View dot) {
        final ObjectAnimator animator = ObjectAnimator.ofFloat(dot, View.ALPHA, 1f, 0.25f);
        animator.setDuration(950L);
        animator.setRepeatMode(ValueAnimator.REVERSE);
        animator.setRepeatCount(ValueAnimator.INFINITE);
        dot.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override
            public void onViewAttachedToWindow(View v) {
            }

            @Override
            public void onViewDetachedFromWindow(View v) {
                animator.cancel();
                v.removeOnAttachStateChangeListener(this);
            }
        });
        animator.start();
        return animator;
    }

    private void cancelDotPulseAnimators() {
        for (ObjectAnimator animator : mDotPulseAnimators) animator.cancel();
        mDotPulseAnimators.clear();
    }

    /**
     * Rebuilds the session bar chips from the two session sources: Baby run
     * sessions (installs and card actions tracked by the controller registry)
     * and live terminal sessions from TermuxService. The bar shows in BOTH
     * modes; in Pro mode the session currently on screen gets a chip too,
     * marked "showing". A cheap signature check avoids rebuilding on every
     * poll.
     */
    private void refreshSessionBar() {
        if (mSessionBar == null || mSessionBarChips == null) return;
        if (mIsRefreshingSessionBar) return; // pruning below re-notifies the list
        mIsRefreshingSessionBar = true;
        try {
            refreshSessionBarInternal();
        } finally {
            mIsRefreshingSessionBar = false;
        }
    }

    private void refreshSessionBarInternal() {
        updateChatListButton();
        if (mBabyModeController != null) {
            // Finished sessions the user already saw (e.g. watched to
            // completion in the runner sheet) leave the bar here.
            mBabyModeController.getRunSessionRegistry().pruneSeenFinishedQuietly();
        }

        java.util.List<BabyRunSession> runSessions = mBabyModeController != null
            ? mBabyModeController.getRunSessionRegistry().getSessions()
            : java.util.Collections.emptyList();

        pruneViewedFinishedSessions();

        // The bar shows in BOTH modes (it is also the terminal tab's session
        // switcher): every terminal session gets a chip, including the one
        // currently on screen in Pro mode, which is marked "showing". A
        // finished session stays (as "done"/"failed") until the user closes
        // it: it still counts toward the session limit and is otherwise
        // unreachable in Easy mode.
        final TerminalSession currentSession = mIsBabyModeActive ? null : getCurrentSession();
        java.util.List<TerminalSession> terminalSessions = new java.util.ArrayList<>();
        if (mTermuxService != null) {
            // Copy: the service list is mutated by other callbacks.
            for (TermuxSession termuxSession : new ArrayList<>(mTermuxService.getTermuxSessions())) {
                TerminalSession terminalSession = termuxSession.getTerminalSession();
                if (terminalSession == null) continue;
                terminalSessions.add(terminalSession);
            }
        }

        StringBuilder signature = new StringBuilder();
        for (BabyRunSession s : runSessions) {
            signature.append('r').append(s.id).append(':').append(s.getState())
                .append(':').append(s.title).append(';');
        }
        for (TerminalSession t : terminalSessions) {
            signature.append('t').append(System.identityHashCode(t));
            // Include the name: renaming a session must rebuild its chip.
            signature.append(':').append(t.mSessionName).append(':').append(t.isRunning());
            if (!t.isRunning()) signature.append(':').append(t.getExitStatus());
            if (t == currentSession) signature.append('*');
            signature.append(';');
        }
        String newSignature = signature.toString();
        if (newSignature.equals(mSessionBarSignature)) return;
        mSessionBarSignature = newSignature;

        cancelDotPulseAnimators();
        mSessionBarChips.removeAllViews();
        mLoadChips.clear();
        android.view.LayoutInflater inflater = android.view.LayoutInflater.from(this);

        for (BabyRunSession runSession : runSessions) {
            View chip = inflater.inflate(R.layout.item_baby_session_chip, mSessionBarChips, false);
            View spinner = chip.findViewById(R.id.chip_spinner);
            android.widget.ImageView icon = chip.findViewById(R.id.chip_icon);
            TextView title = chip.findViewById(R.id.chip_title);
            TextView state = chip.findViewById(R.id.chip_state);

            title.setText(runSession.title);
            if (runSession.isRunning()) {
                spinner.setVisibility(View.VISIBLE);
                icon.setVisibility(View.GONE);
                state.setText(runChipStateRes(runSession.getState()));
            } else {
                spinner.setVisibility(View.GONE);
                icon.setVisibility(View.VISIBLE);
                boolean success = runSession.getState() == BabyRunSession.State.SUCCESS;
                icon.setImageResource(success ? R.drawable.ic_baby_check : R.drawable.ic_baby_warning);
                state.setText(runChipStateRes(runSession.getState()));
            }
            chip.setContentDescription(runSession.title + ". " + state.getText());
            registerLoadChip(chip, runSession.title + ". " + state.getText(), null, runSession);
            chip.setOnClickListener(v -> {
                if (mBabyModeController != null) {
                    mBabyModeController.openRunSession(runSession);
                }
            });
            View runClose = chip.findViewById(R.id.chip_close);
            runClose.setOnClickListener(v -> {
                if (runSession.isRunning()) {
                    confirmCloseRunSession(runSession);
                } else if (mBabyModeController != null) {
                    mBabyModeController.dismissRunSession(runSession);
                    refreshSessionBar();
                }
            });
            mSessionBarChips.addView(chip);
        }

        for (TerminalSession terminalSession : terminalSessions) {
            View chip = inflater.inflate(R.layout.item_baby_session_chip, mSessionBarChips, false);
            View spinner = chip.findViewById(R.id.chip_spinner);
            android.widget.ImageView icon = chip.findViewById(R.id.chip_icon);
            TextView title = chip.findViewById(R.id.chip_title);
            TextView state = chip.findViewById(R.id.chip_state);

            String name = terminalSession.mSessionName;
            title.setText(name != null && !name.trim().isEmpty()
                ? name
                : getString(R.string.baby_session_bar_terminal));
            spinner.setVisibility(View.GONE);
            icon.setVisibility(View.VISIBLE);
            icon.setImageResource(R.drawable.ic_baby_terminal);
            // A live terminal session gets a gently pulsing dot, so the chip
            // itself shows that something is alive behind it.
            View dot = chip.findViewById(R.id.chip_dot);
            boolean running = terminalSession.isRunning();
            if (dot != null && running) {
                dot.setVisibility(View.VISIBLE);
                mDotPulseAnimators.add(startSessionDotPulse(dot));
            }
            boolean isCurrent = terminalSession == currentSession;
            if (running) {
                state.setText(isCurrent ? R.string.baby_session_bar_current : R.string.baby_session_bar_running);
            } else {
                state.setText(terminalSession.getExitStatus() == 0
                    ? R.string.baby_session_bar_done : R.string.baby_session_bar_failed);
            }
            chip.setContentDescription(title.getText() + ". " + state.getText());
            registerLoadChip(chip, title.getText() + ". " + state.getText(), terminalSession, null);
            chip.setOnClickListener(v -> {
                TermuxService service = mTermuxService;
                if (service == null || service.getIndexOfSession(terminalSession) < 0) {
                    // The chip is stale (session exited or was removed): never
                    // attach a session the service no longer holds.
                    mSessionBarSignature = null;
                    refreshSessionBar();
                    return;
                }
                // Decided NOW, not when the chip was built: the user may have
                // switched sessions from the drawer or by swiping since.
                if (!mIsBabyModeActive && terminalSession == getCurrentSession()) return;
                if (mTermuxTerminalSessionActivityClient != null) {
                    mTermuxTerminalSessionActivityClient.setCurrentSession(terminalSession);
                }
                switchToProMode(null);
            });
            View termClose = chip.findViewById(R.id.chip_close);
            termClose.setOnClickListener(v -> requestCloseTerminalSession(terminalSession));
            mSessionBarChips.addView(chip);
        }

        mSessionBar.setVisibility(mSessionBarChips.getChildCount() > 0 ? View.VISIBLE : View.GONE);
        // New chips start with the latest readings instead of blank meters.
        applySessionLoad();
    }

    private void registerLoadChip(View chip, String baseDescription,
                                  TerminalSession terminal, BabyRunSession run) {
        BabyLoadMeterView meter = chip.findViewById(R.id.chip_load);
        TextView text = chip.findViewById(R.id.chip_load_text);
        if (meter == null || text == null) return;
        LoadChip loadChip = new LoadChip(chip, meter, text, baseDescription, terminal, run);
        mLoadChips.add(loadChip);
        chip.setOnLongClickListener(v -> {
            BabySessionLoad.Reading reading = mSessionLoad.get(loadChip.pid());
            if (reading != null) {
                Toast.makeText(this, loadDetailText(reading), Toast.LENGTH_LONG).show();
            }
            return reading != null;
        });
    }

    /** Samples every running session's process tree off the UI thread. */
    private void sampleSessionLoad() {
        if (mLoadChips.isEmpty()) return;
        java.util.List<Integer> pids = new ArrayList<>();
        for (LoadChip loadChip : mLoadChips) {
            int pid = loadChip.pid();
            if (pid > 1) pids.add(pid);
        }
        if (pids.isEmpty()) {
            mSessionLoad = java.util.Collections.emptyMap();
            applySessionLoad();
            return;
        }
        if (!mSessionLoadInFlight.compareAndSet(false, true)) return;
        try {
            mSessionLoadExecutor.execute(() -> {
                java.util.Map<Integer, BabySessionLoad.Reading> readings =
                    mSessionLoadSampler.sample(pids, android.os.SystemClock.elapsedRealtime());
                mSessionBarHandler.post(() -> {
                    mSessionLoadInFlight.set(false);
                    mSessionLoad = readings;
                    applySessionLoad();
                });
            });
        } catch (java.util.concurrent.RejectedExecutionException shuttingDown) {
            mSessionLoadInFlight.set(false);
        }
    }

    /** Pushes the latest readings into the chips' meters in place. */
    private void applySessionLoad() {
        for (LoadChip loadChip : mLoadChips) {
            BabySessionLoad.Reading reading = mSessionLoad.get(loadChip.pid());
            if (reading == null) {
                if (loadChip.applied && !loadChip.lastHasReading) continue;
                loadChip.applied = true;
                loadChip.lastHasReading = false;
                loadChip.lastLevel = null;
                loadChip.lastCpuRounded = Integer.MIN_VALUE;
                loadChip.meter.setVisibility(View.GONE);
                loadChip.text.setVisibility(View.GONE);
                loadChip.chip.setContentDescription(loadChip.baseDescription);
                continue;
            }
            boolean busy = reading.level != BabySessionLoad.Level.IDLE;
            int cpuRounded = busy ? Math.round(reading.cpuPercent) : Integer.MIN_VALUE;
            boolean levelChanged = !loadChip.applied || !loadChip.lastHasReading
                || loadChip.lastLevel != reading.level;
            boolean cpuChanged = busy && (levelChanged || loadChip.lastCpuRounded != cpuRounded);
            if (!levelChanged && !cpuChanged) continue;
            if (!loadChip.applied || !loadChip.lastHasReading) {
                loadChip.meter.setVisibility(View.VISIBLE);
            }
            if (levelChanged) {
                loadChip.meter.setLevel(reading.level);
                loadChip.text.setVisibility(busy ? View.VISIBLE : View.GONE);
                loadChip.chip.setContentDescription(loadChip.baseDescription + ". "
                    + getString(R.string.baby_load_a11y, loadLevelLabel(reading.level)));
            }
            if (cpuChanged) {
                loadChip.text.setText(getString(R.string.baby_load_percent, cpuRounded));
            }
            loadChip.applied = true;
            loadChip.lastHasReading = true;
            loadChip.lastLevel = reading.level;
            loadChip.lastCpuRounded = cpuRounded;
        }
    }

    private String loadLevelLabel(BabySessionLoad.Level level) {
        switch (level) {
            case HIGH:
                return getString(R.string.baby_load_high);
            case MEDIUM:
                return getString(R.string.baby_load_medium);
            case LOW:
                return getString(R.string.baby_load_low);
            case IDLE:
            default:
                return getString(R.string.baby_load_idle);
        }
    }

    private String loadDetailText(BabySessionLoad.Reading reading) {
        return getString(R.string.baby_load_detail,
            loadLevelLabel(reading.level),
            Math.round(reading.cpuPercent),
            android.text.format.Formatter.formatShortFileSize(this, reading.rssBytes),
            reading.processCount);
    }

    /** Label for a run chip: queued / stopping / cancelled are not "Running" or "Failed". */
    static int runChipStateRes(@NonNull BabyRunSession.State state) {
        switch (state) {
            case QUEUED:
                return R.string.baby_p3_bar_queued;
            case STOPPING:
                return R.string.baby_p3_bar_stopping;
            case SUCCESS:
                return R.string.baby_session_bar_done;
            case CANCELLED:
            case FAILED:
                return R.string.baby_session_bar_failed;
            case RUNNING:
            default:
                return R.string.baby_session_bar_running;
        }
    }

    /**
     * Retained command sessions (agent launches, "Open in Pro" runs) are
     * never auto-removed on exit, so they would pile up to the session
     * limit. Once the user has looked at a finished one and moved on, it is
     * removed. Never touches a running session, the visible/current session
     * or the last remaining session.
     */
    private void pruneViewedFinishedSessions() {
        TermuxService service = mTermuxService;
        if (service == null) return;
        TerminalSession current = getCurrentSession();
        if (!mIsBabyModeActive && current != null && !current.isRunning()) {
            TermuxSession ts = service.getTermuxSessionForTerminalSession(current);
            if (ts != null && ts.shouldRetainTranscriptOnExit()) {
                mViewedFinishedSessions.add(current.mHandle);
            }
        }
        if (mViewedFinishedSessions.isEmpty()) return;
        for (TermuxSession ts : new ArrayList<>(service.getTermuxSessions())) {
            TerminalSession t = ts.getTerminalSession();
            if (t == null || t == current || t.isRunning()) continue;
            if (!mViewedFinishedSessions.contains(t.mHandle)) continue;
            if (service.getTermuxSessionsSize() <= 1) break;
            service.removeTermuxSession(t);
            if (service.getIndexOfSession(t) < 0) mViewedFinishedSessions.remove(t.mHandle);
        }
    }

    /**
     * Makes room for one more session when the list is full, by dropping the
     * oldest FINISHED session that is not on screen. A running session is
     * never removed.
     */
    private void makeRoomForNewSession() {
        TermuxService service = mTermuxService;
        if (service == null || service.getTermuxSessionsSize() < MAX_SESSIONS_FOR_ROOM) return;
        TerminalSession current = getCurrentSession();
        TermuxSession victim = null;
        for (TermuxSession ts : service.getTermuxSessions()) {
            TerminalSession t = ts.getTerminalSession();
            if (t == null || t == current || t.isRunning()) continue;
            if (victim == null || (ts.shouldRetainTranscriptOnExit()
                && !victim.shouldRetainTranscriptOnExit())) {
                victim = ts;
            }
        }
        if (victim != null) service.removeTermuxSession(victim.getTerminalSession());
    }

    /** Mirrors TermuxTerminalSessionActivityClient.MAX_SESSIONS (8). */
    private static final int MAX_SESSIONS_FOR_ROOM = 8;

    public boolean isBabyModeActive() {
        return mIsBabyModeActive;
    }

    public void switchToBabyMode() {
        // Rapid taps / flings on the mode switcher: already there, nothing to do.
        if (mIsBabyModeActive) return;
        BabyPreferences.setBabyMode(this, true);
        applyModeUi(true, false);
    }

    public void switchToProMode(@Nullable String optionalCommandToRun) {
        if (mIsBabyModeActive) {
            BabyPreferences.setBabyMode(this, false);
            applyModeUi(false, true);
        }
        if (optionalCommandToRun == null || optionalCommandToRun.trim().isEmpty()) return;

        File shell = new File(TermuxConstants.TERMUX_BIN_PREFIX_DIR, "sh");
        if (mTermuxService == null || mTermuxTerminalSessionActivityClient == null
            || mIsBootstrapSetupRunning) {
            // Not bound yet (just after a recreation) or the environment is
            // still being installed: remember the command and run it as soon
            // as it can, instead of dropping it.
            mPendingProCommand = optionalCommandToRun;
            showToast(getString(R.string.baby_home_status_preparing), false);
            return;
        }
        if (!shell.canExecute()) {
            offerRepairInsteadOfQueueing();
            return;
        }
        startProCommandSession(shell, optionalCommandToRun);
    }

    /** The shell is not usable: say why and lead to the repair, never silently wait. */
    private void offerRepairInsteadOfQueueing() {
        if (!TermuxInstaller.isInstallRunning() && !mIsBootstrapSetupRunning
            && TermuxInstaller.isPrefixBroken(TermuxConstants.TERMUX_PREFIX_DIR)) {
            mRepairOfferAt = 0L;
            offerRepairIfBroken();
        } else {
            showToast(getString(R.string.baby_home_status_preparing), false);
        }
    }

    private void startProCommandSession(@NonNull File shell, @NonNull String command) {
        if (mTermuxService == null || mTermuxTerminalSessionActivityClient == null) return;
        makeRoomForNewSession();
        mTermuxTerminalSessionActivityClient.addCommandSession(
            shell.getAbsolutePath(), command,
            TermuxConstants.TERMUX_HOME_DIR.getAbsolutePath());
        registerAgentSessionIfAgent(command);
        refreshSessionBar();
        maybeOfferKeepAlive();
    }

    /**
     * If the command just started is a supported agent's launch command, mark its (now
     * current) terminal session so soft-keyboard Enter inserts a newline there. The mark is
     * per session, so it ends with the agent and never touches ordinary shells.
     */
    private void registerAgentSessionIfAgent(@NonNull String command) {
        if (!BabyPreferences.isAgentEnterNewline(this)) return;
        String agentId = BabyAgentInput.agentIdForLaunchCommand(command);
        if (BabyAgentInput.newlineSequenceFor(agentId) == null) return;
        TerminalSession session = getCurrentSession();
        if (session == null) return;
        BabyAgentInput.register(session.mHandle);
        showToast(getString(R.string.baby_agent_enter_newline_hint), true);
    }

    /**
     * A command started from Easy Home runs in a terminal session, which (unlike
     * Easy runs) holds no wake lock: with the screen off the device can sleep
     * and stall a long job such as Claude Code. Offered once, never forced.
     */
    private void maybeOfferKeepAlive() {
        if (isFinishing() || isDestroyed() || BabyPreferences.isKeepAliveOffered(this)) return;
        BabyPreferences.setKeepAliveOffered(this, true);
        showTrackedDialog(new AlertDialog.Builder(this)
            .setTitle(R.string.baby_keepalive_title)
            .setMessage(R.string.baby_keepalive_message)
            .setNegativeButton(R.string.baby_keepalive_later, null)
            .setPositiveButton(R.string.baby_keepalive_enable, (dialog, which) -> {
                try {
                    startService(new Intent(this, TermuxService.class)
                        .setAction(TermuxConstants.TERMUX_APP.TERMUX_SERVICE.ACTION_WAKE_LOCK));
                    if (!PermissionUtils.checkIfBatteryOptimizationsDisabled(this)) {
                        PermissionUtils.requestDisableBatteryOptimizations(this);
                    }
                } catch (Exception e) {
                    showToast(getString(R.string.baby_keepalive_failed), true);
                }
            })
            .create());
    }

    /** Runs a command queued by {@link #switchToProMode} once the service is bound. */
    private void runPendingProCommand() {
        final String command = mPendingProCommand;
        if (command == null || mTermuxService == null || mIsBootstrapSetupRunning) return;
        File shell = new File(TermuxConstants.TERMUX_BIN_PREFIX_DIR, "sh");
        if (!shell.canExecute()) {
            // Queued only while something is actually going to make the shell
            // usable; a broken prefix with no install would hold it forever.
            if (!TermuxInstaller.isInstallRunning()
                && TermuxInstaller.isPrefixBroken(TermuxConstants.TERMUX_PREFIX_DIR)) {
                mPendingProCommand = null;
                offerRepairInsteadOfQueueing();
            }
            return;
        }
        mPendingProCommand = null;
        if (mIsBabyModeActive) {
            BabyPreferences.setBabyMode(this, false);
            applyModeUi(false, true);
        }
        startProCommandSession(shell, command);
    }

    /**
     * Opens Android's document picker (no storage permission needed: the user
     * grants just the one file they choose) so a picture or file can be handed
     * to the agent running in the terminal.
     */
    private void pickAttachment() {
        if (isFinishing() || isDestroyed()) return;
        TerminalSession session = getCurrentSession();
        if (session == null || !session.isRunning()) {
            showToast(getString(R.string.baby_attach_no_session), true);
            return;
        }
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .setType("*/*");
        try {
            startActivityForResult(intent, REQUEST_CODE_PICK_ATTACHMENT);
        } catch (RuntimeException e) {
            showToast(getString(R.string.baby_attach_failed), true);
        }
    }

    /** Copies the picked document under $PREFIX/tmp and types its path into the prompt. */
    private void attachPickedFile(@NonNull Uri uri) {
        final android.content.ContentResolver resolver = getContentResolver();
        final String agentId = mAttachAgentId;
        final android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());
        new Thread(() -> {
            File copy = null;
            boolean tooLarge = false;
            try {
                String name = null;
                try (android.database.Cursor c = resolver.query(uri,
                    new String[]{android.provider.OpenableColumns.DISPLAY_NAME}, null, null, null)) {
                    if (c != null && c.moveToFirst()) name = c.getString(0);
                } catch (RuntimeException ignored) {
                    // Falls back to a generic name.
                }
                File dir = BabyAgentAttachment.attachmentDir(TermuxConstants.TERMUX_TMP_PREFIX_DIR);
                long now = System.currentTimeMillis();
                BabyAgentAttachment.cleanOld(dir, now);
                try (java.io.InputStream in = resolver.openInputStream(uri)) {
                    if (in == null) throw new java.io.IOException("no stream");
                    copy = BabyAgentAttachment.copyInto(dir, name, in, now);
                }
            } catch (BabyAgentAttachment.TooLargeException e) {
                tooLarge = true;
            } catch (java.io.IOException | RuntimeException e) {
                Logger.logStackTraceWithMessage(LOG_TAG, "attachPickedFile failed", e);
            }
            final File result = copy;
            final boolean large = tooLarge;
            main.post(() -> {
                if (isFinishing() || isDestroyed()) return;
                TerminalSession session = getCurrentSession();
                if (result == null) {
                    showToast(getString(large ? R.string.baby_attach_too_large : R.string.baby_attach_failed), true);
                } else if (session == null || !session.isRunning() || session.getEmulator() == null) {
                    showToast(getString(R.string.baby_attach_no_session), true);
                } else {
                    // paste(): honors bracketed paste, so the TUI sees one paste, not typing.
                    session.getEmulator().paste(BabyAgentAttachment.promptText(agentId, result));
                    showToast(getString(R.string.baby_attach_done), false);
                }
            });
        }, "baby-attach").start();
    }

    /**
     * Shows the command for manual entry without writing to an existing terminal.
     */
    public void typeCommandInProTerminal(@Nullable String commandToType) {
        if (mIsBabyModeActive) {
            BabyPreferences.setBabyMode(this, false);
            applyModeUi(false, true);
        }
        if (commandToType != null && !commandToType.trim().isEmpty()) {
            AlertDialog preview = new AlertDialog.Builder(this)
                .setTitle(R.string.baby_runner_type_myself)
                .setMessage(commandToType)
                .setPositiveButton(android.R.string.ok, null)
                .create();
            showTrackedDialog(preview);
            TextView commandPreview = preview.findViewById(android.R.id.message);
            if (commandPreview != null) commandPreview.setTextIsSelectable(true);
        }
    }

    /**
     * Termux Baby: an earlier Pro design floated a "back to Easy" pill over
     * the terminal and reserved a top strip for it via this margin. The
     * pill is gone (the top bar is shared by both modes now), so the inset
     * is always 0; the method stays so both mode branches reset it.
     */
    private void setProReturnPillTopInset(boolean proMode) {
        if (mTerminalView == null) return;
        ViewGroup.LayoutParams params = mTerminalView.getLayoutParams();
        if (!(params instanceof FrameLayout.LayoutParams)) return;
        FrameLayout.LayoutParams frameParams = (FrameLayout.LayoutParams) params;
        int topPx = proMode
            ? (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 42, getResources().getDisplayMetrics())
            : 0;
        if (frameParams.topMargin != topPx) {
            frameParams.topMargin = topPx;
            mTerminalView.setLayoutParams(frameParams);
        }
    }

    private void applyModeUi(boolean babyMode, boolean restoreSoftKeyboard) {
        mIsBabyModeActive = babyMode;
        updateChatListButton();
        DrawerLayout drawer = getDrawer();
        ViewPager toolbarPager = getTerminalToolbarViewPager();

        if (babyMode) {
            if (drawer != null) {
                drawer.closeDrawers();
                drawer.setDrawerLockMode(DrawerLayout.LOCK_MODE_LOCKED_CLOSED);
            }
            if (mBabyTopBar != null) mBabyTopBar.setVisibility(View.VISIBLE);
            setProReturnPillTopInset(false);
            updateModeSwitcherTabs(true);

            if (mBabyModeController != null) {
                mBabyModeController.showBabyHome();
            }
            if (toolbarPager != null) {
                toolbarPager.setVisibility(View.GONE);
            }
            setMargins();

            lockTerminalForBabyMode(true);
            getWindow().getDecorView().setBackgroundColor(ContextCompat.getColor(this, R.color.baby_bg));
            updateBabySystemBarsAppearance(true);
        } else {
            // The top of the screen is IDENTICAL in both modes (user
            // decision 2026-11-25): the top bar with the mode switcher
            // stays, and there is no separate floating Pro pill anymore.
            if (mBabyTopBar != null) mBabyTopBar.setVisibility(View.VISIBLE);
            setProReturnPillTopInset(false);
            updateModeSwitcherTabs(false);

            if (mBabyModeController != null) {
                mBabyModeController.hideBabyHome();
            }
            if (drawer != null) {
                drawer.setDrawerLockMode(DrawerLayout.LOCK_MODE_UNLOCKED);
            }
            lockTerminalForBabyMode(false);
            setMargins();
            if (toolbarPager != null && mPreferences != null) {
                toolbarPager.setVisibility(mPreferences.shouldShowTerminalToolbar() ? View.VISIBLE : View.GONE);
            }

            updateBabySystemBarsAppearance(false);
            if (mTermuxTerminalSessionActivityClient != null) {
                mTermuxTerminalSessionActivityClient.updateBackgroundColor();
            }
            if (mTerminalView != null) {
                mTerminalView.requestFocus();
                mTerminalView.onScreenUpdated();
            }
            if (restoreSoftKeyboard && mTermuxTerminalViewClient != null) {
                mTermuxTerminalViewClient.setSoftKeyboardState(false, false);
            }
        }

        // Attaching only makes sense where a prompt can receive the path.
        if (mBabyAttachButton != null) {
            mBabyAttachButton.setVisibility(babyMode ? View.GONE : View.VISIBLE);
        }
        placeSessionBar();
        refreshSessionBar();
    }

    /**
     * Makes the terminal truly inert while Easy Home is shown: it is
     * INVISIBLE (no touches, no focus, no IME connection, skipped by
     * TalkBack) and not focusable, any text selection is ended, and the
     * keyboard is hidden. Pro mode reverses all of it. Without this the live
     * terminal sat under Easy Home and received taps in uncovered strips,
     * hardware keys, paste and accessibility actions.
     */
    private void lockTerminalForBabyMode(boolean locked) {
        if (mTerminalView == null) return;
        if (locked) {
            if (mTerminalView.isSelectingText()) mTerminalView.stopTextSelectionMode();
            KeyboardUtils.hideSoftKeyboard(this, mTerminalView);
            mTerminalView.clearFocus();
            mTerminalView.setFocusable(false);
            mTerminalView.setFocusableInTouchMode(false);
            mTerminalView.setImportantForAccessibility(
                View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
            mTerminalView.setVisibility(View.INVISIBLE);
            closeContextMenuQuietly();
        } else {
            mTerminalView.setVisibility(View.VISIBLE);
            mTerminalView.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_AUTO);
            mTerminalView.setFocusable(true);
            mTerminalView.setFocusableInTouchMode(true);
        }
    }

    private void closeContextMenuQuietly() {
        try {
            closeContextMenu();
        } catch (RuntimeException ignored) {
        }
    }

    private void updateModeSwitcherTabs(boolean babyActive) {
        if (mBabyModeEasyTab != null && mBabyModeProTab != null) {
            mBabyModeEasyTab.setSelected(babyActive);
            mBabyModeProTab.setSelected(!babyActive);
            int onPrimary = ContextCompat.getColor(this, R.color.baby_on_primary);
            int secondary = ContextCompat.getColor(this, R.color.baby_text_secondary);
            if (babyActive) {
                mBabyModeEasyTab.setBackgroundResource(R.drawable.baby_pill_selected);
                mBabyModeEasyTab.setTextColor(onPrimary);
                mBabyModeProTab.setBackground(null);
                mBabyModeProTab.setTextColor(secondary);
            } else {
                mBabyModeEasyTab.setBackground(null);
                mBabyModeEasyTab.setTextColor(secondary);
                mBabyModeProTab.setBackgroundResource(R.drawable.baby_pill_selected);
                mBabyModeProTab.setTextColor(onPrimary);
            }
        }
    }

    private void updateBabySystemBarsAppearance(boolean babyMode) {
        Window window = getWindow();
        if (window == null) return;
        window.clearFlags(
            WindowManager.LayoutParams.FLAG_TRANSLUCENT_STATUS
                | WindowManager.LayoutParams.FLAG_TRANSLUCENT_NAVIGATION
        );
        window.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);

        WindowInsetsControllerCompat controller = new WindowInsetsControllerCompat(window, window.getDecorView());
        if (babyMode) {
            int babyBg = ContextCompat.getColor(this, R.color.baby_bg);
            window.setStatusBarColor(babyBg);
            window.setNavigationBarColor(babyBg);

            int nightMask = getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
            boolean isNight = (nightMask == Configuration.UI_MODE_NIGHT_YES);
            controller.setAppearanceLightStatusBars(!isNight);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                controller.setAppearanceLightNavigationBars(!isNight);
            }
        } else {
            int proBarColor = 0xFF161920;
            TerminalSession session = getCurrentSession();
            if (session != null && session.getEmulator() != null) {
                proBarColor = session.getEmulator().mColors.mCurrentColors[com.termux.terminal.TextStyle.COLOR_INDEX_BACKGROUND];
            }
            window.setStatusBarColor(proBarColor);
            window.setNavigationBarColor(proBarColor);

            controller.setAppearanceLightStatusBars(false);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                controller.setAppearanceLightNavigationBars(false);
            }
        }
    }

    /**
     * Joins an install or repair that another (destroyed) instance started,
     * or shows its parked failure in this live activity. True when this
     * instance now waits for it.
     */
    private boolean joinRunningInstallIfAny() {
        if (mIsBootstrapSetupRunning) return true;
        if (mTermuxService == null || isFinishing() || isDestroyed()) return false;
        mIsBootstrapSetupRunning = true;
        if (TermuxInstaller.joinRunningInstallOrReportFailure(this,
            () -> runOnUiThread(TermuxActivity.this::onBootstrapReady))) {
            return true;
        }
        mIsBootstrapSetupRunning = false;
        return false;
    }

    private void ensureBootstrapAndInitialSession(@Nullable final Intent intent) {
        // One request per instance. Whether an install is already running
        // (an earlier instance before a recreation) is decided atomically by
        // TermuxInstaller, which then makes this instance wait for it and
        // reports to it - including errors - when it ends.
        if (mIsBootstrapSetupRunning) return;

        mIsBootstrapSetupRunning = true;
        mBootstrapIntent = intent;
        TermuxInstaller.setupBootstrapIfNeeded(TermuxActivity.this,
            () -> runOnUiThread(TermuxActivity.this::onBootstrapReady));
    }

    /** The bootstrap finished (or was already present): create the first session. */
    private void onBootstrapReady() {
        mIsBootstrapSetupRunning = false;
        final Intent intent = mBootstrapIntent;
        mBootstrapIntent = null;
        if (mTermuxService == null || mTermuxTerminalSessionActivityClient == null
            || isFinishing() || isDestroyed()) return; // Activity might have been destroyed.
        ensureHushLoginOnce();
        BabyShellDefaults.ensureDefaultShellFiles();
        // The user was just offered a repair at start-up and chose "Keep as
        // is": do not ask again right away (see REPAIR_OFFER_COOLDOWN_MS).
        if (!TermuxInstaller.isPrefixUsable(TermuxConstants.TERMUX_PREFIX_DIR)) {
            mRepairOfferAt = android.os.SystemClock.elapsedRealtime();
        }
        markBabyEnvironmentReady();
        try {
            boolean launchFailsafe = false;
            if (intent != null && intent.getExtras() != null) {
                launchFailsafe = intent.getExtras().getBoolean(TERMUX_ACTIVITY.EXTRA_FAILSAFE_SESSION, false);
            }
            if (mTermuxService.isTermuxSessionsEmpty()) {
                mTermuxTerminalSessionActivityClient.addNewSession(launchFailsafe, null);
                // A failsafe shell was asked for explicitly: show it.
                if (launchFailsafe) showRequestedSessionInPro();
            }
            showOnboardingWhenReady();
            runPendingProCommand();
        } catch (WindowManager.BadTokenException e) {
            // Activity finished - ignore.
        }
    }

    private void ensureHushLoginOnce() {
        try {
            if (BabyPreferences.isHushLoginInitialized(getApplicationContext())) {
                return;
            }
            File homeDir = TermuxConstants.TERMUX_HOME_DIR;
            if (homeDir != null && (homeDir.isDirectory() || homeDir.mkdirs())) {
                File hushLogin = new File(homeDir, ".hushlogin");
                // Only record success when the file is actually there;
                // flagging a failed creation would disable retry forever
                // and the login banner would keep appearing.
                boolean created = hushLogin.exists() || hushLogin.createNewFile();
                if (created) {
                    BabyPreferences.setHushLoginInitialized(getApplicationContext(), true);
                }
            }
        } catch (IOException | SecurityException e) {
            Logger.logDebug(LOG_TAG, "Skipping ~/.hushlogin initialization: " + e.getMessage());
        }
    }

    private void markBabyEnvironmentReady() {
        mIsBabyEnvironmentReady = TermuxInstaller.isPrefixUsable(TermuxConstants.TERMUX_PREFIX_DIR);
        if (mBabyModeController != null) {
            mBabyModeController.setEnvironmentReady(mIsBabyEnvironmentReady);
            mBabyModeController.setNeedsRepair(!mIsBabyEnvironmentReady && !mIsBootstrapSetupRunning
                && !TermuxInstaller.isInstallRunning()
                && TermuxInstaller.isPrefixBroken(TermuxConstants.TERMUX_PREFIX_DIR));
        }
        offerRepairIfBroken();
    }

    /**
     * The way back to repair once the start-up offer is gone (after "Keep as
     * is", or when {@code bin/sh} broke while the app was running): when the
     * shell is missing and nothing is installing, say so with a dismissible
     * dialog that leads into the same confirmed repair. Not modal-forever:
     * "Not now" closes it, and it is re-checked on every resume.
     */
    private void offerRepairIfBroken() {
        if (mIsBabyEnvironmentReady || mIsBootstrapSetupRunning || TermuxInstaller.isInstallRunning()
            || !mIsVisible || isFinishing() || isDestroyed() || mTermuxService == null) return;
        long now = android.os.SystemClock.elapsedRealtime();
        if (mRepairOfferAt != 0L && now - mRepairOfferAt < REPAIR_OFFER_COOLDOWN_MS) return;
        if (!TermuxInstaller.isPrefixBroken(TermuxConstants.TERMUX_PREFIX_DIR)) return;

        mRepairOfferAt = now;
        showTrackedDialog(new AlertDialog.Builder(this)
            .setTitle(R.string.baby_p4_repair_title)
            .setMessage(R.string.baby_p4_repair_entry_message)
            .setPositiveButton(R.string.baby_p4_repair_entry_action, (dialog, which) -> {
                dialog.dismiss();
                startUserRepair();
            })
            .setNegativeButton(R.string.baby_p4_repair_not_now, (dialog, which) -> dialog.dismiss())
            .create());
    }

    /** "Try again" after a failed in-app repair: re-enter the repair gate (round-4 L-1). */
    void retryUserRepair() {
        // The failed install has ended; its flag would otherwise block the gate.
        mIsBootstrapSetupRunning = false;
        startUserRepair();
    }

    private void startUserRepair() {
        if (mTermuxService == null || mIsBootstrapSetupRunning || isFinishing() || isDestroyed()) return;
        int tasks = TermuxShellManager.getShellManager().mTermuxTasks.size();
        boolean babyRunBusy = BabyCommandExecutor.isDefaultPrefixBusy();
        mIsBootstrapSetupRunning = true;
        TermuxInstaller.startUserRepair(this, tasks, babyRunBusy, mTermuxService.getTermuxSessionsSize(),
            () -> runOnUiThread(this::onBootstrapReady), () -> {
                // Refused or declined: nothing was started, so nothing is pending.
                mIsBootstrapSetupRunning = false;
                mRepairOfferAt = android.os.SystemClock.elapsedRealtime();
            });
    }

    private void showOnboardingWhenReady() {
        // Re-check the shell on every resume (this runs from onResume): it may
        // have broken or been fixed while the app was alive. This also offers
        // the repair when it is broken and nothing is installing.
        if (mTermuxService != null && !mIsBootstrapSetupRunning) markBabyEnvironmentReady();
        // Onboarding is only held back while an install is running; with a
        // broken shell it still opens (its try step reports "not ready").
        if (!mIsOnboardingRequested || mIsBootstrapSetupRunning || !mIsVisible
            || isFinishing() || isDestroyed()) return;

        mIsOnboardingRequested = false;
        mIsOnboardingInProgress = true;
        startActivityForResult(BabyOnboardingActivity.createIntent(this),
            BabyOnboardingActivity.REQUEST_CODE_ONBOARDING);
    }

    @SuppressLint("RtlHardcoded")
    @Override
    public void onBackPressed() {
        if (getDrawer().isDrawerOpen(Gravity.LEFT)) {
            getDrawer().closeDrawers();
        } else {
            super.onBackPressed();
        }
    }

    public void finishActivityIfNotFinishing() {
        // prevent duplicate calls to finish() if called from multiple places
        if (!TermuxActivity.this.isFinishing()) {
            finish();
        }
    }

    /** Show a toast and dismiss the last one if still visible. */
    public void showToast(String text, boolean longDuration) {
        if (text == null || text.isEmpty()) return;
        if (mLastToast != null) mLastToast.cancel();
        mLastToast = Toast.makeText(TermuxActivity.this, text, longDuration ? Toast.LENGTH_LONG : Toast.LENGTH_SHORT);
        mLastToast.setGravity(Gravity.TOP, 0, 0);
        mLastToast.show();
    }



    @Override
    public void onCreateContextMenu(ContextMenu menu, View v, ContextMenuInfo menuInfo) {
        // No terminal menu (paste, share transcript, kill) over Easy Home.
        if (mIsBabyModeActive) return;
        TerminalSession currentSession = getCurrentSession();
        if (currentSession == null) return;

        boolean autoFillEnabled = mTerminalView.isAutoFillEnabled();

        menu.add(Menu.NONE, CONTEXT_MENU_SELECT_URL_ID, Menu.NONE, R.string.action_select_url);
        menu.add(Menu.NONE, CONTEXT_MENU_SHARE_TRANSCRIPT_ID, Menu.NONE, R.string.action_share_transcript);
        if (!DataUtils.isNullOrEmpty(mTerminalView.getStoredSelectedText()))
            menu.add(Menu.NONE, CONTEXT_MENU_SHARE_SELECTED_TEXT, Menu.NONE, R.string.action_share_selected_text);
        if (autoFillEnabled)
            menu.add(Menu.NONE, CONTEXT_MENU_AUTOFILL_USERNAME, Menu.NONE, R.string.action_autofill_username);
        if (autoFillEnabled)
            menu.add(Menu.NONE, CONTEXT_MENU_AUTOFILL_PASSWORD, Menu.NONE, R.string.action_autofill_password);
        menu.add(Menu.NONE, CONTEXT_MENU_RESET_TERMINAL_ID, Menu.NONE, R.string.action_reset_terminal);
        menu.add(Menu.NONE, CONTEXT_MENU_KILL_PROCESS_ID, Menu.NONE, getResources().getString(R.string.action_kill_process, getCurrentSession().getPid())).setEnabled(currentSession.isRunning());
        menu.add(Menu.NONE, CONTEXT_MENU_STYLING_ID, Menu.NONE, R.string.action_style_terminal);
        menu.add(Menu.NONE, CONTEXT_MENU_TOGGLE_KEEP_SCREEN_ON, Menu.NONE, R.string.action_toggle_keep_screen_on).setCheckable(true).setChecked(mPreferences.shouldKeepScreenOn());
        menu.add(Menu.NONE, CONTEXT_MENU_HELP_ID, Menu.NONE, R.string.action_open_help);
        menu.add(Menu.NONE, CONTEXT_MENU_SETTINGS_ID, Menu.NONE, R.string.action_open_settings);
        menu.add(Menu.NONE, CONTEXT_MENU_REPORT_ID, Menu.NONE, R.string.action_report_issue);
    }

    /** Hook system menu to show context menu instead. */
    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        if (!mIsBabyModeActive && mTerminalView != null) mTerminalView.showContextMenu();
        return false;
    }

    @Override
    public boolean onContextItemSelected(MenuItem item) {
        if (mIsBabyModeActive) return true;
        TerminalSession session = getCurrentSession();

        switch (item.getItemId()) {
            case CONTEXT_MENU_SELECT_URL_ID:
                mTermuxTerminalViewClient.showUrlSelection();
                return true;
            case CONTEXT_MENU_SHARE_TRANSCRIPT_ID:
                mTermuxTerminalViewClient.shareSessionTranscript();
                return true;
            case CONTEXT_MENU_SHARE_SELECTED_TEXT:
                mTermuxTerminalViewClient.shareSelectedText();
                return true;
            case CONTEXT_MENU_AUTOFILL_USERNAME:
                mTerminalView.requestAutoFillUsername();
                return true;
            case CONTEXT_MENU_AUTOFILL_PASSWORD:
                mTerminalView.requestAutoFillPassword();
                return true;
            case CONTEXT_MENU_RESET_TERMINAL_ID:
                onResetTerminalSession(session);
                return true;
            case CONTEXT_MENU_KILL_PROCESS_ID:
                showKillSessionDialog(session);
                return true;
            case CONTEXT_MENU_STYLING_ID:
                showStylingDialog();
                return true;
            case CONTEXT_MENU_TOGGLE_KEEP_SCREEN_ON:
                toggleKeepScreenOn();
                return true;
            case CONTEXT_MENU_HELP_ID:
                ActivityUtils.startActivity(this, new Intent(this, HelpActivity.class));
                return true;
            case CONTEXT_MENU_SETTINGS_ID:
                ActivityUtils.startActivity(this, new Intent(this, SettingsActivity.class));
                return true;
            case CONTEXT_MENU_REPORT_ID:
                mTermuxTerminalViewClient.reportIssueFromTranscript();
                return true;
            default:
                return super.onContextItemSelected(item);
        }
    }

    @Override
    public void onContextMenuClosed(Menu menu) {
        super.onContextMenuClosed(menu);
        // onContextMenuClosed() is triggered twice if back button is pressed to dismiss instead of tap for some reason
        if (mTerminalView != null) mTerminalView.onContextMenuClosed(menu);
    }

    private void showKillSessionDialog(TerminalSession session) {
        if (session == null) return;

        final AlertDialog.Builder b = new AlertDialog.Builder(this);
        b.setIcon(android.R.drawable.ic_dialog_alert);
        b.setMessage(R.string.title_confirm_kill_process);
        b.setPositiveButton(android.R.string.yes, (dialog, id) -> {
            dialog.dismiss();
            session.finishIfRunning();
        });
        b.setNegativeButton(android.R.string.no, null);
        showTrackedDialog(b.create());
    }

    private void onResetTerminalSession(TerminalSession session) {
        if (session != null) {
            session.reset();
            showToast(getResources().getString(R.string.msg_terminal_reset), true);

            if (mTermuxTerminalSessionActivityClient != null)
                mTermuxTerminalSessionActivityClient.onResetTerminalSession();
        }
    }

    private void showStylingDialog() {
        Intent stylingIntent = new Intent();
        stylingIntent.setClassName(TermuxConstants.TERMUX_STYLING_PACKAGE_NAME, TermuxConstants.TERMUX_STYLING_APP.TERMUX_STYLING_ACTIVITY_NAME);
        try {
            startActivity(stylingIntent);
        } catch (ActivityNotFoundException | IllegalArgumentException e) {
            // The startActivity() call is not documented to throw IllegalArgumentException.
            // However, crash reporting shows that it sometimes does, so catch it here.
            showTrackedDialog(new AlertDialog.Builder(this).setMessage(getString(R.string.error_styling_not_installed))
                .setPositiveButton(R.string.action_styling_install,
                    (dialog, which) -> ActivityUtils.startActivity(this, new Intent(Intent.ACTION_VIEW, Uri.parse(TermuxConstants.TERMUX_STYLING_FDROID_PACKAGE_URL))))
                .setNegativeButton(android.R.string.cancel, null).create());
        }
    }
    private void toggleKeepScreenOn() {
        if (mTerminalView.getKeepScreenOn()) {
            mTerminalView.setKeepScreenOn(false);
            mPreferences.setKeepScreenOn(false);
        } else {
            mTerminalView.setKeepScreenOn(true);
            mPreferences.setKeepScreenOn(true);
        }
    }



    /**
     * For processes to access primary external storage (/sdcard, /storage/emulated/0, ~/storage/shared),
     * termux needs to be granted legacy WRITE_EXTERNAL_STORAGE or MANAGE_EXTERNAL_STORAGE permissions
     * if targeting targetSdkVersion 30 (android 11) and running on sdk 30 (android 11) and higher.
     */
    public void requestStoragePermission(boolean isPermissionCallback) {
        new Thread() {
            @Override
            public void run() {
                // Do not ask for permission again
                int requestCode = isPermissionCallback ? -1 : PermissionUtils.REQUEST_GRANT_STORAGE_PERMISSION;

                // If permission is granted, then also setup storage symlinks.
                if(PermissionUtils.checkAndRequestLegacyOrManageExternalStoragePermission(
                    TermuxActivity.this, requestCode, !isPermissionCallback)) {
                    if (isPermissionCallback)
                        Logger.logInfoAndShowToast(TermuxActivity.this, LOG_TAG,
                            getString(com.termux.shared.R.string.msg_storage_permission_granted_on_request));

                    TermuxInstaller.setupStorageSymlinks(TermuxActivity.this);
                } else {
                    if (isPermissionCallback)
                        Logger.logInfoAndShowToast(TermuxActivity.this, LOG_TAG,
                            getString(com.termux.shared.R.string.msg_storage_permission_not_granted_on_request));
                }
            }
        }.start();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, @Nullable Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        Logger.logVerbose(LOG_TAG, "onActivityResult: requestCode: " + requestCode + ", resultCode: "  + resultCode + ", data: "  + IntentUtils.getIntentString(data));
        if (requestCode == REQUEST_CODE_PICK_ATTACHMENT) {
            if (resultCode == RESULT_OK && data != null && data.getData() != null) {
                attachPickedFile(data.getData());
            }
        } else if (requestCode == PermissionUtils.REQUEST_GRANT_STORAGE_PERMISSION) {
            requestStoragePermission(true);
        } else if (requestCode == BabyOnboardingActivity.REQUEST_CODE_ONBOARDING) {
            mIsOnboardingInProgress = false;
            // singleTask destroys a running onboarding and delivers its
            // CANCELLED result BEFORE the new intent: remember it so the
            // intent (onNewIntent) decides, unless it was a deliberate exit.
            boolean userDismissed = data != null
                && data.getBooleanExtra(EXTRA_ONBOARDING_USER_DISMISSED, false);
            if (userDismissed) mOnboardingUserExited = true;
            mOnboardingCancelledAwaitingIntent = resultCode == RESULT_CANCELED
                && !userDismissed && !BabyPreferences.isOnboardingCompleted(this);
            applyModeUi(BabyPreferences.isBabyMode(this), false);
            showOnboardingWhenReady();
            if (mBabyModeController != null) {
                mBabyModeController.refreshState();
            }
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        Logger.logVerbose(LOG_TAG, "onRequestPermissionsResult: requestCode: " + requestCode + ", permissions: "  + Arrays.toString(permissions) + ", grantResults: "  + Arrays.toString(grantResults));
        if (requestCode == PermissionUtils.REQUEST_GRANT_STORAGE_PERMISSION) {
            requestStoragePermission(true);
        }
    }



    public int getNavBarHeight() {
        return mNavBarHeight;
    }

    public TermuxActivityRootView getTermuxActivityRootView() {
        return mTermuxActivityRootView;
    }

    public View getTermuxActivityBottomSpaceView() {
        return mTermuxActivityBottomSpaceView;
    }

    public ExtraKeysView getExtraKeysView() {
        return mExtraKeysView;
    }

    public TermuxTerminalExtraKeys getTermuxTerminalExtraKeys() {
        return mTermuxTerminalExtraKeys;
    }

    public void setExtraKeysView(ExtraKeysView extraKeysView) {
        mExtraKeysView = extraKeysView;
    }

    public DrawerLayout getDrawer() {
        return (DrawerLayout) findViewById(R.id.drawer_layout);
    }


    public ViewPager getTerminalToolbarViewPager() {
        return (ViewPager) findViewById(R.id.terminal_toolbar_view_pager);
    }

    public float getTerminalToolbarDefaultHeight() {
        return mTerminalToolbarDefaultHeight;
    }

    public boolean isTerminalViewSelected() {
        return getTerminalToolbarViewPager().getCurrentItem() == 0;
    }

    public boolean isTerminalToolbarTextInputViewSelected() {
        return getTerminalToolbarViewPager().getCurrentItem() == 1;
    }


    public void termuxSessionListNotifyUpdated() {
        if (android.os.Looper.myLooper() != android.os.Looper.getMainLooper()) {
            runOnUiThread(this::termuxSessionListNotifyUpdated);
            return;
        }
        if (mTermuxSessionListViewController != null)
            mTermuxSessionListViewController.notifyDataSetChanged();
        // The bar must follow the service list immediately, not on the next
        // 2.5 s poll, so a removed/exited session never keeps a live chip.
        refreshSessionBar();
    }

    public boolean isVisible() {
        return mIsVisible;
    }

    public boolean isOnResumeAfterOnCreate() {
        return mIsOnResumeAfterOnCreate;
    }

    public boolean isActivityRecreated() {
        return mIsActivityRecreated;
    }



    public TermuxService getTermuxService() {
        return mTermuxService;
    }

    public TerminalView getTerminalView() {
        return mTerminalView;
    }

    public TermuxTerminalViewClient getTermuxTerminalViewClient() {
        return mTermuxTerminalViewClient;
    }

    public TermuxTerminalSessionActivityClient getTermuxTerminalSessionClient() {
        return mTermuxTerminalSessionActivityClient;
    }

    @Nullable
    public TerminalSession getCurrentSession() {
        if (mTerminalView != null)
            return mTerminalView.getCurrentSession();
        else
            return null;
    }

    public TermuxAppSharedPreferences getPreferences() {
        return mPreferences;
    }

    public TermuxAppSharedProperties getProperties() {
        return mProperties;
    }




    public static void updateTermuxActivityStyling(Context context, boolean recreateActivity) {
        // Make sure that terminal styling is always applied.
        Intent stylingIntent = new Intent(TERMUX_ACTIVITY.ACTION_RELOAD_STYLE);
        stylingIntent.putExtra(TERMUX_ACTIVITY.EXTRA_RECREATE_ACTIVITY, recreateActivity);
        context.sendBroadcast(stylingIntent);
    }

    private void registerTermuxActivityBroadcastReceiver() {
        IntentFilter intentFilter = new IntentFilter();
        intentFilter.addAction(TERMUX_ACTIVITY.ACTION_NOTIFY_APP_CRASH);
        intentFilter.addAction(TERMUX_ACTIVITY.ACTION_RELOAD_STYLE);
        intentFilter.addAction(TERMUX_ACTIVITY.ACTION_REQUEST_PERMISSIONS);

        registerReceiver(mTermuxActivityBroadcastReceiver, intentFilter);
    }

    private void unregisterTermuxActivityBroadcastReceiver() {
        unregisterReceiver(mTermuxActivityBroadcastReceiver);
    }

    private void fixTermuxActivityBroadcastReceiverIntent(Intent intent) {
        if (intent == null) return;

        String extraReloadStyle = intent.getStringExtra(TERMUX_ACTIVITY.EXTRA_RELOAD_STYLE);
        if ("storage".equals(extraReloadStyle)) {
            intent.removeExtra(TERMUX_ACTIVITY.EXTRA_RELOAD_STYLE);
            intent.setAction(TERMUX_ACTIVITY.ACTION_REQUEST_PERMISSIONS);
        }
    }

    class TermuxActivityBroadcastReceiver extends BroadcastReceiver {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (intent == null) return;

            if (mIsVisible) {
                fixTermuxActivityBroadcastReceiverIntent(intent);

                switch (intent.getAction()) {
                    case TERMUX_ACTIVITY.ACTION_NOTIFY_APP_CRASH:
                        Logger.logDebug(LOG_TAG, "Received intent to notify app crash");
                        TermuxCrashUtils.notifyAppCrashFromCrashLogFile(context, LOG_TAG);
                        return;
                    case TERMUX_ACTIVITY.ACTION_RELOAD_STYLE:
                        Logger.logDebug(LOG_TAG, "Received intent to reload styling");
                        reloadActivityStyling(intent.getBooleanExtra(TERMUX_ACTIVITY.EXTRA_RECREATE_ACTIVITY, true));
                        return;
                    case TERMUX_ACTIVITY.ACTION_REQUEST_PERMISSIONS:
                        Logger.logDebug(LOG_TAG, "Received intent to request storage permissions");
                        requestStoragePermission(false);
                        return;
                    default:
                }
            }
        }
    }

    private void reloadActivityStyling(boolean recreateActivity) {
        if (mProperties != null) {
            reloadProperties();

            if (mTermuxTerminalExtraKeys != null) {
                mAppliedExtraKeysPreset = BabyPreferences.getExtraKeysPreset(this);
                mTermuxTerminalExtraKeys.setExtraKeys();
            }

            if (mExtraKeysView != null) {
                mExtraKeysView.setButtonTextAllCaps(mProperties.shouldExtraKeysTextBeAllCaps());
                mExtraKeysView.reload(mTermuxTerminalExtraKeys.getExtraKeysInfo(), mTerminalToolbarDefaultHeight);
            }

            // Update NightMode.APP_NIGHT_MODE
            TermuxThemeUtils.setAppNightMode(mProperties.getNightMode());
        }

        setMargins();
        setTerminalToolbarHeight();

        FileReceiverActivity.updateFileReceiverActivityComponentsState(this);

        if (mTermuxTerminalSessionActivityClient != null)
            mTermuxTerminalSessionActivityClient.onReloadActivityStyling();

        if (mTermuxTerminalViewClient != null)
            mTermuxTerminalViewClient.onReloadActivityStyling();

        // To change the activity and drawer theme, activity needs to be recreated.
        // It will destroy the activity, including all stored variables and views, and onCreate()
        // will be called again. Extra keys input text, terminal sessions and transcripts will be preserved.
        if (recreateActivity) {
            Logger.logDebug(LOG_TAG, "Recreating activity");
            TermuxActivity.this.recreate();
        }
    }



    public static void startTermuxActivity(@NonNull final Context context) {
        ActivityUtils.startActivity(context, newInstance(context));
    }

    /**
     * Opens the activity for a session that was explicitly requested (plugin
     * RUN_COMMAND with "switch to new session"): the activity shows the
     * terminal instead of Easy Home. See {@link #EXTRA_SHOW_SESSION}.
     */
    public static void startTermuxActivityShowingSession(@NonNull final Context context) {
        Intent intent = newInstance(context);
        intent.putExtra(EXTRA_SHOW_SESSION, true);
        ActivityUtils.startActivity(context, intent);
    }

    public static Intent newInstance(@NonNull final Context context) {
        Intent intent = new Intent(context, TermuxActivity.class);
        intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        return intent;
    }

}
