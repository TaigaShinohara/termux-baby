package com.termux.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.app.ProgressDialog;
import android.content.Context;
import android.os.Build;
import android.os.Environment;
import android.system.Os;
import android.util.Pair;
import android.view.WindowManager;

import androidx.annotation.Nullable;

import com.termux.R;
import com.termux.shared.file.FileUtils;
import com.termux.shared.termux.crash.TermuxCrashUtils;
import com.termux.shared.termux.file.TermuxFileUtils;
import com.termux.shared.interact.MessageDialogUtils;
import com.termux.shared.logger.Logger;
import com.termux.shared.markdown.MarkdownUtils;
import com.termux.shared.errors.Error;
import com.termux.shared.android.PackageUtils;
import com.termux.shared.termux.TermuxConstants;
import com.termux.shared.termux.TermuxUtils;
import com.termux.shared.termux.shell.command.environment.TermuxShellEnvironment;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.locks.ReentrantLock;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static com.termux.shared.termux.TermuxConstants.TERMUX_PREFIX_DIR;
import static com.termux.shared.termux.TermuxConstants.TERMUX_PREFIX_DIR_PATH;
import static com.termux.shared.termux.TermuxConstants.TERMUX_STAGING_PREFIX_DIR;
import static com.termux.shared.termux.TermuxConstants.TERMUX_STAGING_PREFIX_DIR_PATH;

/**
 * Install the Termux bootstrap packages if necessary by following the below steps:
 * <p/>
 * (1) If $PREFIX already exist and has an executable bin/sh, assume that it is correct and be done. Note that this
 * relies on that we do not create a broken $PREFIX directory below. A non-empty $PREFIX without bin/sh is never
 * wiped silently: the user is offered a confirmed repair that swaps in a fully extracted staging directory.
 * Only one install runs per process; recreated activities wait for it instead of starting a second one.
 * <p/>
 * (2) A progress dialog is shown with "Installing..." message and a spinner.
 * <p/>
 * (3) A staging directory, $STAGING_PREFIX, is cleared if left over from broken installation below.
 * <p/>
 * (4) The zip file is loaded from a shared library.
 * <p/>
 * (5) The zip, containing entries relative to the $PREFIX, is is downloaded and extracted by a zip input stream
 * continuously encountering zip file entries:
 * <p/>
 * (5.1) If the zip entry encountered is SYMLINKS.txt, go through it and remember all symlinks to setup.
 * <p/>
 * (5.2) For every other zip entry, extract it into $STAGING_PREFIX and set execute permissions if necessary.
 */
final class TermuxInstaller {

    private static final String LOG_TAG = "TermuxInstaller";

    /** Name of the directory the old prefix is parked in during a repair swap. */
    static final String OLD_PREFIX_DIR_NAME = "usr-replaced-old";

    /** Repair gate results, see {@link #repairBlockReason(int, boolean)}. */
    static final int REPAIR_OK = 0;
    static final int REPAIR_BLOCKED_BY_TASKS = 1;
    static final int REPAIR_BLOCKED_BY_RUNS = 2;

    /**
     * Process-wide, so that a recreated activity (language / dark-mode change
     * mid-extraction) joins the running install instead of starting a second
     * thread that would delete the first one's staging directory. This is the
     * only single-flight guard: the activity does not keep its own.
     */
    private static final BootstrapInstallCoordinator<InstallWaiter> INSTALL_COORDINATOR =
        new BootstrapInstallCoordinator<>();

    /**
     * Serialises everything that writes the prefix, staging or old-prefix
     * directories (the install thread and the orphan cleanup). UI-thread
     * callers only ever {@code tryLock()} it, so they never block on a long
     * delete or extraction.
     */
    private static final ReentrantLock FS_LOCK = new ReentrantLock();

    /** An activity waiting for the (single) running install to finish. */
    private static final class InstallWaiter {
        final Activity activity;
        final Runnable whenDone;
        volatile ProgressDialog progress;
        volatile boolean finished;

        InstallWaiter(Activity activity, Runnable whenDone) {
            this.activity = activity;
            this.whenDone = whenDone;
        }
    }

    /** A failed install step, carrying the markdown text that explains it. */
    private static final class InstallException extends Exception {
        final boolean outOfSpace;
        /** &gt; 0 when the failure is the repair free-space preflight: MB that must be free. */
        final long neededMb;

        InstallException(String message, boolean outOfSpace) {
            this(message, outOfSpace, 0L);
        }

        InstallException(String message, boolean outOfSpace, long neededMb) {
            super(message);
            this.outOfSpace = outOfSpace;
            this.neededMb = neededMb;
        }
    }

    /**
     * A failure that happened while no activity was alive to show it (the
     * activity was being recreated). The next activity that asks for setup
     * shows it, so the user always sees why the install failed.
     */
    private static final class PendingFailure {
        final String message;
        final boolean outOfSpace;
        final boolean wasRepair;
        final long neededMb;

        PendingFailure(String message, boolean outOfSpace, boolean wasRepair, long neededMb) {
            this.message = message;
            this.outOfSpace = outOfSpace;
            this.wasRepair = wasRepair;
            this.neededMb = neededMb;
        }
    }

    private static volatile PendingFailure sPendingFailure;

    /** The install work itself; replaceable so tests can drive the install flow without extracting a bootstrap. */
    interface InstallWork {
        void run(Context context, boolean replaceExisting) throws Exception;
    }

    @Nullable
    private static volatile InstallWork sInstallWorkForTesting;

    static void setInstallWorkForTesting(@Nullable InstallWork work) {
        sInstallWorkForTesting = work;
    }

    /** Forgets process-wide state between tests. */
    static void resetForTesting() {
        sInstallWorkForTesting = null;
        sPendingFailure = null;
        sShownDialog = new WeakReference<>(null);
        INSTALL_COORDINATOR.finish();
    }

    /** The dialog currently shown by the installer; replaced (never stacked) by the next one. */
    private static volatile WeakReference<Dialog> sShownDialog = new WeakReference<>(null);

    /**
     * True when {@code prefixDir} has a usable shell, {@code bin/sh}. A
     * non-empty prefix without it (interrupted package upgrade, storage full
     * during unpack, a stray {@code rm}, a dangling {@code sh} symlink) cannot
     * run any command, so it must not be treated as "installed".
     * {@code exists()} follows symlinks, so a dangling link is "not usable".
     */
    static boolean isPrefixUsable(File prefixDir) {
        File sh = new File(new File(prefixDir, "bin"), "sh");
        return sh.exists() && sh.canExecute();
    }

    /**
     * A non-empty prefix directory with no usable shell: what the repair
     * offer is about. An absent or empty prefix is a fresh install instead.
     */
    static boolean isPrefixBroken(File prefixDir) {
        return existsNoFollow(prefixDir) && prefixDir.isDirectory() && !isEmptyDirectory(prefixDir)
            && !isPrefixUsable(prefixDir);
    }

    /** True when the failure (or one of its causes) is "no space left on device". */
    static boolean isOutOfSpace(Throwable throwable) {
        int depth = 0;
        while (throwable != null && depth++ < 8) {
            String message = throwable.getMessage();
            if (message != null && (message.contains("ENOSPC") || message.contains("No space left"))) {
                return true;
            }
            throwable = throwable.getCause();
        }
        return false;
    }

    /**
     * Whether a repair may start now. A repair moves the whole prefix aside
     * and deletes it, so it must not run underneath background tasks (for
     * example a Termux:Boot {@code sshd}) or Baby runs executing from it.
     * Open terminal windows are only warned about, not blocked.
     */
    static int repairBlockReason(int backgroundTasks, boolean babyRunBusy) {
        if (backgroundTasks > 0) return REPAIR_BLOCKED_BY_TASKS;
        if (babyRunBusy) return REPAIR_BLOCKED_BY_RUNS;
        return REPAIR_OK;
    }

    /**
     * Free bytes needed to repair safely. The old prefix stays in place while
     * the new one is extracted next to it, so this is a (generous, text-heavy
     * archives compress ~3x) estimate of the extracted size, doubled for
     * headroom. A fresh install is not pre-checked: refusing a first run on
     * a guess would be worse than reporting a real out-of-space error.
     */
    static long requiredFreeBytesForRepair(long zipBytes) {
        return Math.max(0L, zipBytes) * 3L * 2L;
    }

    /** Performs bootstrap setup if necessary. */
    static void setupBootstrapIfNeeded(final Activity activity, final Runnable whenDone) {
        String bootstrapErrorMessage;
        Error filesDirectoryAccessibleError;

        // This will also call Context.getFilesDir(), which should ensure that termux files directory
        // is created if it does not already exist
        filesDirectoryAccessibleError = TermuxFileUtils.isTermuxFilesDirectoryAccessible(activity, true, true);
        boolean isFilesDirectoryAccessible = filesDirectoryAccessibleError == null;

        // Termux can only be run as the primary user (device owner) since only that
        // account has the expected file system paths. Verify that:
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && !PackageUtils.isCurrentUserThePrimaryUser(activity)) {
            bootstrapErrorMessage = activity.getString(R.string.bootstrap_error_not_primary_user_message,
                MarkdownUtils.getMarkdownCodeForString(TERMUX_PREFIX_DIR_PATH, false));
            Logger.logError(LOG_TAG, "isFilesDirectoryAccessible: " + isFilesDirectoryAccessible);
            Logger.logError(LOG_TAG, bootstrapErrorMessage);
            sendBootstrapCrashReportNotification(activity, bootstrapErrorMessage);
            MessageDialogUtils.exitAppWithErrorMessage(activity,
                activity.getString(R.string.bootstrap_error_title),
                bootstrapErrorMessage);
            return;
        }

        if (!isFilesDirectoryAccessible) {
            bootstrapErrorMessage = Error.getMinimalErrorString(filesDirectoryAccessibleError);
            //noinspection SdCardPath
            if (PackageUtils.isAppInstalledOnExternalStorage(activity) &&
                !TermuxConstants.TERMUX_FILES_DIR_PATH.equals(activity.getFilesDir().getAbsolutePath().replaceAll("^/data/user/0/", "/data/data/"))) {
                bootstrapErrorMessage += "\n\n" + activity.getString(R.string.bootstrap_error_installed_on_portable_sd,
                    MarkdownUtils.getMarkdownCodeForString(TERMUX_PREFIX_DIR_PATH, false));
            }

            Logger.logError(LOG_TAG, bootstrapErrorMessage);
            sendBootstrapCrashReportNotification(activity, bootstrapErrorMessage);
            MessageDialogUtils.showMessage(activity,
                activity.getString(R.string.bootstrap_error_title),
                bootstrapErrorMessage, null);
            return;
        }

        // The previous install failed while no activity was alive to say so.
        if (consumePendingFailure(activity, whenDone)) return;

        // An install is already running (this is a recreated activity): wait
        // for it and never inspect or touch the half-written prefix. Joining
        // is one atomic step, so an install that ends right now cannot leave
        // this caller waiting for a run that no longer exists.
        final InstallWaiter joining = new InstallWaiter(activity, whenDone);
        if (INSTALL_COORDINATOR.joinIfRunning(joining)) {
            Logger.logInfo(LOG_TAG, "A bootstrap install is already running; waiting for it.");
            attachProgress(joining);
            return;
        }

        recoverAndCleanOrphans();

        // If prefix directory exists, even if its a symlink to a valid directory and symlink is not broken/dangling
        if (FileUtils.directoryFileExists(TERMUX_PREFIX_DIR_PATH, true)) {
            if (TermuxFileUtils.isTermuxPrefixDirectoryEmpty()) {
                Logger.logInfo(LOG_TAG, "The termux prefix directory \"" + TERMUX_PREFIX_DIR_PATH + "\" exists but is empty or only contains specific unimportant files.");
            } else if (isPrefixUsable(TERMUX_PREFIX_DIR)) {
                whenDone.run();
                return;
            } else {
                // Non-empty but no usable shell: something got broken after the
                // install. Never wipe it silently; let the user decide.
                Logger.logWarn(LOG_TAG, "The termux prefix directory \"" + TERMUX_PREFIX_DIR_PATH + "\" is not empty but has no executable bin/sh.");
                showRepairDialog(activity, whenDone, false);
                return;
            }
        } else if (FileUtils.fileExists(TERMUX_PREFIX_DIR_PATH, false)) {
            Logger.logInfo(LOG_TAG, "The termux prefix directory \"" + TERMUX_PREFIX_DIR_PATH + "\" does not exist but another file exists at its destination.");
        }

        startInstall(activity, whenDone, false);
    }

    /** True while a bootstrap install or repair is running (any activity may be waiting for it). */
    static boolean isInstallRunning() {
        return INSTALL_COORDINATOR.isRunning();
    }

    /**
     * Lets an activity that did NOT start the work take part in it, whatever
     * the number of open terminal sessions: shows a failure that was parked
     * while no activity was alive, or joins a running install or repair (with
     * a progress dialog; success and failure then reach this activity).
     * Never inspects or touches the prefix.
     *
     * @return true when this activity is now waiting for, or just reported, an install
     */
    static boolean joinRunningInstallOrReportFailure(final Activity activity, final Runnable whenDone) {
        if (consumePendingFailure(activity, whenDone)) return true;
        final InstallWaiter joining = new InstallWaiter(activity, whenDone);
        if (INSTALL_COORDINATOR.joinIfRunning(joining)) {
            Logger.logInfo(LOG_TAG, "A bootstrap install is already running; waiting for it.");
            attachProgress(joining);
            return true;
        }
        return false;
    }

    /** Shows a failure that happened while no activity was alive; true when there was one. */
    static boolean consumePendingFailure(final Activity activity, final Runnable whenDone) {
        final PendingFailure pending = sPendingFailure;
        if (pending == null || INSTALL_COORDINATOR.isRunning()) return false;
        sPendingFailure = null;
        showBootstrapErrorDialog(activity, whenDone, pending.message, pending.wasRepair,
            pending.outOfSpace, pending.neededMb);
        return true;
    }

    /**
     * The in-app way back to repair (after "Keep as is", or when {@code sh}
     * broke while the app was running). Goes through the same two-step
     * confirmation as the start-up offer; "Keep as is" here only closes the
     * dialog. Refuses while background tasks or Baby runs use the prefix.
     *
     * @param backgroundTasks number of running background tasks (plugin shells)
     * @param babyRunBusy     whether a Baby command run is in flight
     * @param openSessions    number of open terminal windows (only warned about)
     * @param whenDone        runs on the UI thread after a successful repair
     * @param onNotStarted    runs when the user (or the gate) ended it without starting a repair
     */
    static void startUserRepair(final Activity activity, int backgroundTasks, boolean babyRunBusy,
                                int openSessions, final Runnable whenDone, final Runnable onNotStarted) {
        int block = repairBlockReason(backgroundTasks, babyRunBusy);
        if (block != REPAIR_OK) {
            final int message = block == REPAIR_BLOCKED_BY_TASKS
                ? R.string.baby_p4_repair_blocked_tasks : R.string.baby_p4_repair_blocked_runs;
            showDialog(activity, new AlertDialog.Builder(activity)
                .setTitle(R.string.baby_p4_repair_title)
                .setMessage(message)
                .setCancelable(false)
                .setPositiveButton(android.R.string.ok, (dialog, which) -> {
                    dialog.dismiss();
                    onNotStarted.run();
                }));
            return;
        }
        showRepairDialog(activity, whenDone, true, openSessions, onNotStarted);
    }

    static void showRepairDialog(final Activity activity, final Runnable whenDone, boolean userInitiated) {
        showRepairDialog(activity, whenDone, userInitiated, 0, null);
    }

    /**
     * Explains that the environment is incomplete and offers a repair. The
     * repair is a reinstall of the base environment, so it needs an explicit,
     * second confirmation that warns about backing up; "keep as is" leaves
     * everything untouched (it never touches the prefix on any path).
     */
    private static void showRepairDialog(final Activity activity, final Runnable whenDone,
                                         final boolean userInitiated, final int openSessions,
                                         @Nullable final Runnable onNotStarted) {
        activity.runOnUiThread(() -> showDialog(activity, new AlertDialog.Builder(activity)
            .setTitle(R.string.baby_p4_repair_title)
            .setMessage(R.string.baby_p4_repair_body)
            .setCancelable(false)
            .setPositiveButton(R.string.baby_p4_repair_action, (dialog, which) -> {
                dialog.dismiss();
                showRepairConfirmDialog(activity, whenDone, userInitiated, openSessions, onNotStarted);
            })
            .setNegativeButton(R.string.baby_p4_repair_keep, (dialog, which) -> {
                dialog.dismiss();
                // Start-up offer: carry on with what is there. In-app entry:
                // nothing is running on our behalf, so there is nothing to resume.
                if (!userInitiated) whenDone.run();
                else if (onNotStarted != null) onNotStarted.run();
            })));
    }

    private static void showRepairConfirmDialog(final Activity activity, final Runnable whenDone,
                                                final boolean userInitiated, final int openSessions,
                                                @Nullable final Runnable onNotStarted) {
        String body = activity.getString(R.string.baby_p4_repair_confirm_body);
        if (openSessions > 0) {
            body += "\n\n" + activity.getString(R.string.baby_p4_repair_sessions_warning);
        }
        showDialog(activity, new AlertDialog.Builder(activity)
            .setTitle(R.string.baby_p4_repair_confirm_title)
            .setMessage(body)
            .setCancelable(false)
            .setPositiveButton(R.string.baby_p4_repair_confirm_yes, (dialog, which) -> {
                dialog.dismiss();
                startInstall(activity, whenDone, true);
            })
            .setNegativeButton(R.string.baby_p4_repair_confirm_no, (dialog, which) -> {
                // Going back changes nothing.
                dialog.dismiss();
                showRepairDialog(activity, whenDone, userInitiated, openSessions, onNotStarted);
            }));
    }

    /**
     * Shows a dialog, replacing (not stacking on) the one this installer showed
     * before: after a recreation the previous one belongs to a dead activity.
     */
    private static void showDialog(Activity activity, AlertDialog.Builder builder) {
        Dialog previous = sShownDialog.get();
        if (previous != null) {
            try {
                previous.dismiss();
            } catch (RuntimeException e) {
                // Its window is gone with its activity - ignore.
            }
        }
        try {
            sShownDialog = new WeakReference<>(builder.show());
        } catch (WindowManager.BadTokenException e) {
            // Activity already dismissed - the next instance asks again.
        }
    }

    /** Shows the "getting ready" dialog for a waiter; safe if the install already ended. */
    private static void attachProgress(final InstallWaiter waiter) {
        try {
            ProgressDialog progress = ProgressDialog.show(waiter.activity, null,
                waiter.activity.getString(R.string.bootstrap_installer_body), true, false);
            waiter.progress = progress;
            if (waiter.finished) progress.dismiss();
        } catch (RuntimeException e) {
            // Activity already dismissed - the install still runs without a dialog.
        }
    }

    private static boolean isLive(Activity activity) {
        return !activity.isFinishing() && !activity.isDestroyed();
    }

    /**
     * Registers this activity for the install and starts the work if nobody
     * else has. {@code replaceExisting} is the confirmed repair: the old
     * prefix is only swapped out after the new one extracted completely.
     */
    static void startInstall(final Activity activity, final Runnable whenDone, final boolean replaceExisting) {
        final InstallWaiter waiter = new InstallWaiter(activity, whenDone);
        final boolean mustStart = INSTALL_COORDINATOR.join(waiter);
        attachProgress(waiter);
        if (!mustStart) {
            Logger.logInfo(LOG_TAG, "A bootstrap install is already running; waiting for it.");
            return;
        }

        new Thread("termux-bootstrap-install") {
            @Override
            public void run() {
                InstallException failure = null;
                try {
                    performInstall(activity.getApplicationContext(), replaceExisting);
                } catch (InstallException e) {
                    failure = e;
                } catch (Throwable t) {
                    failure = new InstallException(
                        Logger.getStackTracesMarkdownString(null, Logger.getStackTracesStringArray(t)),
                        isOutOfSpace(t));
                }

                if (failure != null) {
                    // A half-extracted staging directory is only wasted space
                    // (and the very thing that makes "storage full" worse).
                    FS_LOCK.lock();
                    try {
                        deleteRecursivelyQuietly(TERMUX_STAGING_PREFIX_DIR);
                    } finally {
                        FS_LOCK.unlock();
                    }
                }

                final List<InstallWaiter> waiters = INSTALL_COORDINATOR.finish();
                final List<InstallWaiter> live = new ArrayList<>();
                for (final InstallWaiter w : waiters) {
                    w.finished = true;
                    try {
                        w.activity.runOnUiThread(() -> {
                            try {
                                if (w.progress != null) w.progress.dismiss();
                            } catch (RuntimeException e) {
                                // Activity already dismissed - ignore.
                            }
                        });
                    } catch (RuntimeException e) {
                        // Activity already dismissed - ignore.
                    }
                    if (isLive(w.activity)) live.add(w);
                }

                if (failure == null) {
                    // A recreated activity that asks later sees a usable
                    // prefix and carries on by itself.
                    for (InstallWaiter w : live) {
                        w.activity.runOnUiThread(w.whenDone);
                    }
                } else if (live.isEmpty()) {
                    // Nobody is on screen right now (recreation in progress):
                    // keep the failure for the next activity that asks.
                    sPendingFailure = new PendingFailure(failure.getMessage(), failure.outOfSpace,
                        replaceExisting, failure.neededMb);
                } else {
                    // The newest live activity is the one on screen.
                    InstallWaiter newest = live.get(live.size() - 1);
                    showBootstrapErrorDialog(newest.activity, newest.whenDone, failure.getMessage(),
                        replaceExisting, failure.outOfSpace, failure.neededMb);
                }
            }
        }.start();
    }

    private static void performInstall(Context context, boolean replaceExisting) throws Exception {
        final InstallWork fake = sInstallWorkForTesting;
        if (fake != null) {
            fake.run(context, replaceExisting);
            return;
        }
        FS_LOCK.lock();
        try {
            performInstallLocked(context, replaceExisting);
        } finally {
            FS_LOCK.unlock();
        }
    }

    private static void performInstallLocked(Context context, boolean replaceExisting) throws Exception {
        // A caller that inspected the prefix a moment before another install
        // finished must not wipe what that install just put in place.
        if (!replaceExisting && isPrefixUsable(TERMUX_PREFIX_DIR)) {
            Logger.logInfo(LOG_TAG, "The prefix became usable while waiting to install; nothing to do.");
            return;
        }

        Logger.logInfo(LOG_TAG, "Installing " + TermuxConstants.TERMUX_APP_NAME + " bootstrap packages.");

        Error error;

        // Delete prefix staging directory or any file at its destination
        error = FileUtils.deleteFile("termux prefix staging directory", TERMUX_STAGING_PREFIX_DIR_PATH, true);
        if (error != null) throw new InstallException(Error.getErrorMarkdownString(error), false);

        final byte[] zipBytes = loadZipBytes();

        if (replaceExisting) {
            // The old prefix stays until the new one is complete, so both
            // exist side by side for a while: refuse up front, with a clear
            // message, instead of failing half-way on a full disk.
            long needed = requiredFreeBytesForRepair(zipBytes.length);
            File stagingParent = TERMUX_STAGING_PREFIX_DIR.getAbsoluteFile().getParentFile();
            long free = stagingParent == null ? Long.MAX_VALUE : stagingParent.getUsableSpace();
            if (free < needed) {
                long neededMb = (needed + 1024L * 1024L - 1L) / (1024L * 1024L);
                throw new InstallException("Not enough free storage to repair: " + free + " bytes free, "
                    + needed + " needed.", true, neededMb);
            }
        }

        if (!replaceExisting) {
            // Delete prefix directory or any file at its destination (it is
            // empty or absent here: a non-empty broken prefix only gets
            // replaced through the confirmed repair path).
            error = FileUtils.deleteFile("termux prefix directory", TERMUX_PREFIX_DIR_PATH, true);
            if (error != null) throw new InstallException(Error.getErrorMarkdownString(error), false);
        }

        // Create prefix staging directory if it does not already exist and set required permissions
        error = TermuxFileUtils.isTermuxPrefixStagingDirectoryAccessible(true, true);
        if (error != null) throw new InstallException(Error.getErrorMarkdownString(error), false);

        if (!replaceExisting) {
            // Create prefix directory if it does not already exist and set required permissions
            error = TermuxFileUtils.isTermuxPrefixDirectoryAccessible(true, true);
            if (error != null) throw new InstallException(Error.getErrorMarkdownString(error), false);
        }

        Logger.logInfo(LOG_TAG, "Extracting bootstrap zip to prefix staging directory \"" + TERMUX_STAGING_PREFIX_DIR_PATH + "\".");

        final String stagingCanonicalPath = TERMUX_STAGING_PREFIX_DIR.getCanonicalPath();
        final byte[] buffer = new byte[8096];
        final List<Pair<String, String>> symlinks = new ArrayList<>(50);

        try (ZipInputStream zipInput = new ZipInputStream(new ByteArrayInputStream(zipBytes))) {
            ZipEntry zipEntry;
            while ((zipEntry = zipInput.getNextEntry()) != null) {
                if (zipEntry.getName().equals("SYMLINKS.txt")) {
                    BufferedReader symlinksReader = new BufferedReader(new InputStreamReader(zipInput));
                    String line;
                    while ((line = symlinksReader.readLine()) != null) {
                        String[] parts = line.split("←");
                        if (parts.length != 2)
                            throw new RuntimeException("Malformed symlink line: " + line);
                        String oldPath = parts[0];
                        String newPath = TERMUX_STAGING_PREFIX_DIR_PATH + "/" + parts[1];
                        symlinks.add(Pair.create(oldPath, newPath));

                        error = ensureDirectoryExists(new File(newPath).getParentFile());
                        if (error != null) throw new InstallException(Error.getErrorMarkdownString(error), false);
                    }
                } else {
                    String zipEntryName = zipEntry.getName();
                    File targetFile = new File(TERMUX_STAGING_PREFIX_DIR_PATH, zipEntryName);
                    // Never let an entry write outside the staging directory.
                    String targetCanonicalPath = targetFile.getCanonicalPath();
                    if (!targetCanonicalPath.equals(stagingCanonicalPath)
                        && !targetCanonicalPath.startsWith(stagingCanonicalPath + File.separator)) {
                        throw new RuntimeException("Bootstrap zip entry escapes the staging directory: " + zipEntryName);
                    }
                    boolean isDirectory = zipEntry.isDirectory();

                    error = ensureDirectoryExists(isDirectory ? targetFile : targetFile.getParentFile());
                    if (error != null) throw new InstallException(Error.getErrorMarkdownString(error), false);

                    if (!isDirectory) {
                        try (FileOutputStream outStream = new FileOutputStream(targetFile)) {
                            int readBytes;
                            while ((readBytes = zipInput.read(buffer)) != -1)
                                outStream.write(buffer, 0, readBytes);
                        }
                        if (zipEntryName.startsWith("bin/") || zipEntryName.startsWith("libexec") ||
                            zipEntryName.startsWith("lib/apt/apt-helper") || zipEntryName.startsWith("lib/apt/methods")) {
                            //noinspection OctalInteger
                            Os.chmod(targetFile.getAbsolutePath(), 0700);
                        }
                    }
                }
            }
        }

        if (symlinks.isEmpty())
            throw new RuntimeException("No SYMLINKS.txt encountered");
        for (Pair<String, String> symlink : symlinks) {
            Os.symlink(symlink.first, symlink.second);
        }

        // A truncated or wrong archive must never be moved into place.
        if (!isPrefixUsable(TERMUX_STAGING_PREFIX_DIR)) {
            throw new RuntimeException("The extracted bootstrap has no executable bin/sh");
        }

        Logger.logInfo(LOG_TAG, "Moving termux prefix staging to prefix directory.");

        if (replaceExisting) {
            swapStagingIntoPlace(TERMUX_PREFIX_DIR, TERMUX_STAGING_PREFIX_DIR, oldPrefixDir());
        } else if (!TERMUX_STAGING_PREFIX_DIR.renameTo(TERMUX_PREFIX_DIR)) {
            throw new RuntimeException("Moving termux prefix staging to prefix directory failed");
        }

        Logger.logInfo(LOG_TAG, "Bootstrap packages installed successfully.");

        // Recreate env file since termux prefix was wiped earlier
        TermuxShellEnvironment.writeEnvironmentToFile(context);
    }

    /** Where the old prefix is parked during a repair swap: next to the prefix. */
    static File oldPrefixDir() {
        return new File(TERMUX_PREFIX_DIR.getAbsoluteFile().getParentFile(), OLD_PREFIX_DIR_NAME);
    }

    /**
     * Replaces an existing (broken) prefix with the fully extracted staging
     * directory. The old prefix is only moved aside, and moved back if the
     * swap fails, so an error never leaves the user with neither. The old
     * copy is deleted only after the new prefix is in place.
     */
    static void swapStagingIntoPlace(File prefix, File staging, File oldPrefix) throws IOException {
        // Left over from an earlier, interrupted repair; the prefix still exists here.
        deleteRecursively(oldPrefix);

        if (!prefix.renameTo(oldPrefix)) {
            throw new IOException("Moving the existing termux prefix aside failed");
        }
        if (!staging.renameTo(prefix)) {
            if (!oldPrefix.renameTo(prefix)) {
                Logger.logError(LOG_TAG, "Could not move the old termux prefix back after a failed swap.");
            }
            throw new IOException("Moving termux prefix staging to prefix directory failed");
        }

        // The new prefix is in place; the old copy is only disk space now.
        try {
            deleteRecursively(oldPrefix);
        } catch (IOException e) {
            Logger.logWarn(LOG_TAG, "Could not remove the old termux prefix: " + e.getMessage());
        }
    }

    /**
     * Heals a swap that the process did not survive. If the prefix is gone
     * (or empty) and the parked old copy exists, the old copy is the user's
     * environment: put it back. Cheap (a rename), so it runs on the UI thread.
     *
     * @return true when the old prefix was restored
     */
    static boolean recoverInterruptedSwap(File prefix, File oldPrefix) throws IOException {
        if (!existsNoFollow(oldPrefix)) return false;
        boolean prefixAbsentOrEmpty = !existsNoFollow(prefix)
            || (prefix.isDirectory() && !isSymlink(prefix) && isEmptyDirectory(prefix));
        if (!prefixAbsentOrEmpty) return false;
        if (existsNoFollow(prefix)) deleteRecursively(prefix); // empty directory
        return oldPrefix.renameTo(prefix);
    }

    /**
     * Deletes what a finished or crashed repair/install left behind and is
     * only wasted space: the staging directory always (nothing is running),
     * the parked old prefix only when the current prefix is usable (otherwise
     * it may be the only copy of the user's environment).
     */
    static void cleanupOrphans(File prefix, File staging, File oldPrefix) throws IOException {
        deleteRecursively(staging);
        if (isPrefixUsable(prefix)) deleteRecursively(oldPrefix);
    }

    private static volatile boolean sOrphanCleanupScheduled = false;

    /** Restores an interrupted swap now; deletes orphaned directories in the background. */
    private static void recoverAndCleanOrphans() {
        if (FS_LOCK.tryLock()) {
            try {
                if (recoverInterruptedSwap(TERMUX_PREFIX_DIR, oldPrefixDir())) {
                    Logger.logWarn(LOG_TAG, "Restored the termux prefix from an interrupted repair.");
                }
            } catch (IOException | RuntimeException e) {
                Logger.logWarn(LOG_TAG, "Could not recover an interrupted repair: " + e.getMessage());
            } finally {
                FS_LOCK.unlock();
            }
        }

        if (sOrphanCleanupScheduled) return;
        if (!existsNoFollow(oldPrefixDir()) && !existsNoFollow(TERMUX_STAGING_PREFIX_DIR)) return;
        sOrphanCleanupScheduled = true;
        new Thread("termux-bootstrap-cleanup") {
            @Override
            public void run() {
                FS_LOCK.lock();
                try {
                    // A new install may have been joined meanwhile and owns the directories.
                    if (INSTALL_COORDINATOR.isRunning()) return;
                    cleanupOrphans(TERMUX_PREFIX_DIR, TERMUX_STAGING_PREFIX_DIR, oldPrefixDir());
                } catch (IOException | RuntimeException e) {
                    Logger.logWarn(LOG_TAG, "Could not remove leftover install directories: " + e.getMessage());
                } finally {
                    FS_LOCK.unlock();
                    sOrphanCleanupScheduled = false;
                }
            }
        }.start();
    }

    // ---- file helpers (java.io only, so they work on API 21 and in unit tests) ----

    static boolean isSymlink(File file) {
        try {
            File parent = file.getAbsoluteFile().getParentFile();
            File inParent = parent == null ? file.getAbsoluteFile()
                : new File(parent.getCanonicalFile(), file.getName());
            return !inParent.getCanonicalFile().equals(inParent.getAbsoluteFile());
        } catch (IOException e) {
            return false;
        }
    }

    /** exists() that also reports a dangling symlink. */
    static boolean existsNoFollow(File file) {
        if (file.exists()) return true;
        // A dangling link is not "found" by exists() nor reliably by canonical
        // paths, but its parent still lists it.
        File parent = file.getAbsoluteFile().getParentFile();
        String[] names = parent == null ? null : parent.list();
        if (names == null) return false;
        for (String name : names) {
            if (name.equals(file.getName())) return true;
        }
        return false;
    }

    private static boolean isEmptyDirectory(File dir) {
        String[] children = dir.list();
        return children != null && children.length == 0;
    }

    /** Deletes a file or directory tree without ever following a symlink out of it. */
    static void deleteRecursively(File file) throws IOException {
        if (!existsNoFollow(file)) return;
        if (file.isDirectory() && !isSymlink(file)) {
            File[] children = file.listFiles();
            if (children != null) {
                for (File child : children) deleteRecursively(child);
            }
        }
        if (!file.delete() && existsNoFollow(file)) {
            throw new IOException("Could not delete " + file.getAbsolutePath());
        }
    }

    private static void deleteRecursivelyQuietly(File file) {
        try {
            deleteRecursively(file);
        } catch (IOException | RuntimeException e) {
            Logger.logWarn(LOG_TAG, "Could not remove " + file + ": " + e.getMessage());
        }
    }

    public static void showBootstrapErrorDialog(Activity activity, Runnable whenDone, String message) {
        showBootstrapErrorDialog(activity, whenDone, message, false, false, 0L);
    }

    private static void showBootstrapErrorDialog(final Activity activity, final Runnable whenDone, String message,
                                                 final boolean wasRepair, final boolean outOfSpace,
                                                 final long neededMb) {
        Logger.logErrorExtended(LOG_TAG, "Bootstrap Error:\n" + message);

        // Send a notification with the exception so that the user knows why bootstrap setup failed
        sendBootstrapCrashReportNotification(activity, message);

        activity.runOnUiThread(() -> {
            String body = activity.getString(R.string.bootstrap_error_body);
            if (neededMb > 0) {
                body += "\n\n" + activity.getString(R.string.baby_p4_repair_no_space, neededMb);
            } else if (outOfSpace) {
                body += "\n\n" + activity.getString(R.string.baby_p4_bootstrap_no_space);
            }
            showDialog(activity, new AlertDialog.Builder(activity).setTitle(R.string.bootstrap_error_title).setMessage(body)
                .setNegativeButton(wasRepair ? R.string.baby_p4_repair_keep : R.string.bootstrap_error_abort,
                    (dialog, which) -> {
                    dialog.dismiss();
                    // A failed repair leaves the old prefix in place and the
                    // app usable: keep it as is instead of closing the app.
                    if (wasRepair) whenDone.run();
                    else activity.finish();
                })
                .setPositiveButton(R.string.bootstrap_error_try_again, (dialog, which) -> {
                    dialog.dismiss();
                    // Nothing is deleted here: setup looks at the prefix again
                    // and only an empty one is installed into. A kept or
                    // broken prefix is offered for repair, with confirmation.
                    // After a failed repair, go back through the same gate as the
                    // first attempt (background tasks, Baby runs, open windows).
                    if (wasRepair && activity instanceof TermuxActivity) {
                        ((TermuxActivity) activity).retryUserRepair();
                        return;
                    }
                    TermuxInstaller.setupBootstrapIfNeeded(activity, whenDone);
                }));
        });
    }

    private static void sendBootstrapCrashReportNotification(Activity activity, String message) {
        final String title = TermuxConstants.TERMUX_APP_NAME + " Bootstrap Error";

        // Add info of all install Termux plugin apps as well since their target sdk or installation
        // on external/portable sd card can affect Termux app files directory access or exec.
        try {
            TermuxCrashUtils.sendCrashReportNotification(activity, LOG_TAG,
                title, null, "## " + title + "\n\n" + message + "\n\n" +
                    TermuxUtils.getTermuxDebugMarkdownString(activity),
                true, false, TermuxUtils.AppInfoMode.TERMUX_AND_PLUGIN_PACKAGES, true);
        } catch (RuntimeException e) {
            // A failing report must never keep the error dialog (the user's way out) from showing.
            Logger.logWarn(LOG_TAG, "Could not send the bootstrap crash report: " + e.getMessage());
        }
    }

    static void setupStorageSymlinks(final Context context) {
        final String LOG_TAG = "termux-storage";
        final String title = TermuxConstants.TERMUX_APP_NAME + " Setup Storage Error";

        Logger.logInfo(LOG_TAG, "Setting up storage symlinks.");

        new Thread() {
            public void run() {
                try {
                    Error error;
                    File storageDir = TermuxConstants.TERMUX_STORAGE_HOME_DIR;

                    error = FileUtils.clearDirectory("~/storage", storageDir.getAbsolutePath());
                    if (error != null) {
                        Logger.logErrorAndShowToast(context, LOG_TAG, error.getMessage());
                        Logger.logErrorExtended(LOG_TAG, "Setup Storage Error\n" + error.toString());
                        TermuxCrashUtils.sendCrashReportNotification(context, LOG_TAG, title, null,
                            "## " + title + "\n\n" + Error.getErrorMarkdownString(error),
                            true, false, TermuxUtils.AppInfoMode.TERMUX_PACKAGE, true);
                        return;
                    }

                    Logger.logInfo(LOG_TAG, "Setting up storage symlinks at ~/storage/shared, ~/storage/downloads, ~/storage/dcim, ~/storage/pictures, ~/storage/music and ~/storage/movies for directories in \"" + Environment.getExternalStorageDirectory().getAbsolutePath() + "\".");

                    // Get primary storage root "/storage/emulated/0" symlink
                    File sharedDir = Environment.getExternalStorageDirectory();
                    Os.symlink(sharedDir.getAbsolutePath(), new File(storageDir, "shared").getAbsolutePath());

                    File documentsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS);
                    Os.symlink(documentsDir.getAbsolutePath(), new File(storageDir, "documents").getAbsolutePath());

                    File downloadsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
                    Os.symlink(downloadsDir.getAbsolutePath(), new File(storageDir, "downloads").getAbsolutePath());

                    File dcimDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DCIM);
                    Os.symlink(dcimDir.getAbsolutePath(), new File(storageDir, "dcim").getAbsolutePath());

                    File picturesDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES);
                    Os.symlink(picturesDir.getAbsolutePath(), new File(storageDir, "pictures").getAbsolutePath());

                    File musicDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC);
                    Os.symlink(musicDir.getAbsolutePath(), new File(storageDir, "music").getAbsolutePath());

                    File moviesDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES);
                    Os.symlink(moviesDir.getAbsolutePath(), new File(storageDir, "movies").getAbsolutePath());

                    File podcastsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PODCASTS);
                    Os.symlink(podcastsDir.getAbsolutePath(), new File(storageDir, "podcasts").getAbsolutePath());

                    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                        File audiobooksDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_AUDIOBOOKS);
                        Os.symlink(audiobooksDir.getAbsolutePath(), new File(storageDir, "audiobooks").getAbsolutePath());
                    }

                    // Dir 0 should ideally be for primary storage
                    // https://cs.android.com/android/platform/superproject/+/android-12.0.0_r32:frameworks/base/core/java/android/app/ContextImpl.java;l=818
                    // https://cs.android.com/android/platform/superproject/+/android-12.0.0_r32:frameworks/base/core/java/android/os/Environment.java;l=219
                    // https://cs.android.com/android/platform/superproject/+/android-12.0.0_r32:frameworks/base/core/java/android/os/Environment.java;l=181
                    // https://cs.android.com/android/platform/superproject/+/android-12.0.0_r32:frameworks/base/services/core/java/com/android/server/StorageManagerService.java;l=3796
                    // https://cs.android.com/android/platform/superproject/+/android-7.0.0_r36:frameworks/base/services/core/java/com/android/server/MountService.java;l=3053

                    // Create "Android/data/com.termux" symlinks
                    File[] dirs = context.getExternalFilesDirs(null);
                    if (dirs != null && dirs.length > 0) {
                        for (int i = 0; i < dirs.length; i++) {
                            File dir = dirs[i];
                            if (dir == null) continue;
                            String symlinkName = "external-" + i;
                            Logger.logInfo(LOG_TAG, "Setting up storage symlinks at ~/storage/" + symlinkName + " for \"" + dir.getAbsolutePath() + "\".");
                            Os.symlink(dir.getAbsolutePath(), new File(storageDir, symlinkName).getAbsolutePath());
                        }
                    }

                    // Create "Android/media/com.termux" symlinks
                    dirs = context.getExternalMediaDirs();
                    if (dirs != null && dirs.length > 0) {
                        for (int i = 0; i < dirs.length; i++) {
                            File dir = dirs[i];
                            if (dir == null) continue;
                            String symlinkName = "media-" + i;
                            Logger.logInfo(LOG_TAG, "Setting up storage symlinks at ~/storage/" + symlinkName + " for \"" + dir.getAbsolutePath() + "\".");
                            Os.symlink(dir.getAbsolutePath(), new File(storageDir, symlinkName).getAbsolutePath());
                        }
                    }

                    Logger.logInfo(LOG_TAG, "Storage symlinks created successfully.");
                } catch (Exception e) {
                    Logger.logErrorAndShowToast(context, LOG_TAG, e.getMessage());
                    Logger.logStackTraceWithMessage(LOG_TAG, "Setup Storage Error: Error setting up link", e);
                    TermuxCrashUtils.sendCrashReportNotification(context, LOG_TAG, title, null,
                        "## " + title + "\n\n" + Logger.getStackTracesMarkdownString(null, Logger.getStackTracesStringArray(e)),
                        true, false, TermuxUtils.AppInfoMode.TERMUX_PACKAGE, true);
                }
            }
        }.start();
    }

    private static Error ensureDirectoryExists(File directory) {
        return FileUtils.createDirectoryFile(directory.getAbsolutePath());
    }

    public static byte[] loadZipBytes() {
        // Only load the shared library when necessary to save memory usage.
        System.loadLibrary("termux-bootstrap");
        return getZip();
    }

    public static native byte[] getZip();

}
