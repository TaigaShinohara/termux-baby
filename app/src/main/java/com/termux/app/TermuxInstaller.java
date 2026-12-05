package com.termux.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.ProgressDialog;
import android.content.Context;
import android.os.Build;
import android.os.Environment;
import android.system.Os;
import android.util.Pair;
import android.view.WindowManager;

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
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.List;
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

    /**
     * Process-wide, so that a recreated activity (language / dark-mode change
     * mid-extraction) joins the running install instead of starting a second
     * thread that would delete the first one's staging directory.
     */
    private static final BootstrapInstallCoordinator<InstallWaiter> INSTALL_COORDINATOR =
        new BootstrapInstallCoordinator<>();

    /** An activity waiting for the (single) running install to finish. */
    private static final class InstallWaiter {
        final Activity activity;
        final Runnable whenDone;
        final ProgressDialog progress;

        InstallWaiter(Activity activity, Runnable whenDone, ProgressDialog progress) {
            this.activity = activity;
            this.whenDone = whenDone;
            this.progress = progress;
        }
    }

    /** A failed install step, carrying the markdown text that explains it. */
    private static final class InstallException extends Exception {
        final boolean outOfSpace;

        InstallException(String message, boolean outOfSpace) {
            super(message);
            this.outOfSpace = outOfSpace;
        }
    }

    /**
     * True when {@code prefixDir} has a usable shell, {@code bin/sh}. A
     * non-empty prefix without it (interrupted package upgrade, storage full
     * during unpack, a stray {@code rm}) cannot run any command, so it must
     * not be treated as "installed".
     */
    static boolean isPrefixUsable(File prefixDir) {
        File sh = new File(new File(prefixDir, "bin"), "sh");
        return sh.exists() && sh.canExecute();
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

        // An install is already running (this is a recreated activity): wait
        // for it, never inspect or touch the half-written prefix.
        if (INSTALL_COORDINATOR.isRunning()) {
            startInstall(activity, whenDone, false);
            return;
        }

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
                showRepairDialog(activity, whenDone);
                return;
            }
        } else if (FileUtils.fileExists(TERMUX_PREFIX_DIR_PATH, false)) {
            Logger.logInfo(LOG_TAG, "The termux prefix directory \"" + TERMUX_PREFIX_DIR_PATH + "\" does not exist but another file exists at its destination.");
        }

        startInstall(activity, whenDone, false);
    }

    /**
     * Explains that the environment is incomplete and offers a repair. The
     * repair is a reinstall of the base environment, so it needs an explicit,
     * second confirmation that warns about backing up; "keep as is" leaves
     * everything untouched.
     */
    private static void showRepairDialog(final Activity activity, final Runnable whenDone) {
        activity.runOnUiThread(() -> {
            try {
                new AlertDialog.Builder(activity)
                    .setTitle(R.string.baby_p4_repair_title)
                    .setMessage(R.string.baby_p4_repair_body)
                    .setCancelable(false)
                    .setPositiveButton(R.string.baby_p4_repair_action, (dialog, which) -> {
                        dialog.dismiss();
                        showRepairConfirmDialog(activity, whenDone);
                    })
                    .setNegativeButton(R.string.baby_p4_repair_keep, (dialog, which) -> {
                        dialog.dismiss();
                        whenDone.run();
                    })
                    .show();
            } catch (WindowManager.BadTokenException e) {
                // Activity already dismissed - it will ask again when it is recreated.
            }
        });
    }

    private static void showRepairConfirmDialog(final Activity activity, final Runnable whenDone) {
        try {
            new AlertDialog.Builder(activity)
                .setTitle(R.string.baby_p4_repair_confirm_title)
                .setMessage(R.string.baby_p4_repair_confirm_body)
                .setCancelable(false)
                .setPositiveButton(R.string.baby_p4_repair_confirm_yes, (dialog, which) -> {
                    dialog.dismiss();
                    startInstall(activity, whenDone, true);
                })
                .setNegativeButton(R.string.baby_p4_repair_confirm_no, (dialog, which) -> {
                    dialog.dismiss();
                    showRepairDialog(activity, whenDone);
                })
                .show();
        } catch (WindowManager.BadTokenException e) {
            // Activity already dismissed - ignore.
        }
    }

    /**
     * Registers this activity for the install and starts the work if nobody
     * else has. {@code replaceExisting} is the confirmed repair: the old
     * prefix is only swapped out after the new one extracted completely.
     */
    private static void startInstall(final Activity activity, final Runnable whenDone, final boolean replaceExisting) {
        ProgressDialog progress = null;
        try {
            progress = ProgressDialog.show(activity, null, activity.getString(R.string.bootstrap_installer_body), true, false);
        } catch (RuntimeException e) {
            // Activity already dismissed - the install still runs without a dialog.
        }

        final boolean mustStart = INSTALL_COORDINATOR.join(new InstallWaiter(activity, whenDone, progress));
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

                final List<InstallWaiter> waiters = INSTALL_COORDINATOR.finish();
                for (final InstallWaiter waiter : waiters) {
                    waiter.activity.runOnUiThread(() -> {
                        try {
                            if (waiter.progress != null) waiter.progress.dismiss();
                        } catch (RuntimeException e) {
                            // Activity already dismissed - ignore.
                        }
                    });
                }
                if (waiters.isEmpty()) return;

                if (failure == null) {
                    for (InstallWaiter waiter : waiters) {
                        waiter.activity.runOnUiThread(waiter.whenDone);
                    }
                } else {
                    // Only the newest activity is still on screen.
                    InstallWaiter latest = waiters.get(waiters.size() - 1);
                    showBootstrapErrorDialog(latest.activity, latest.whenDone, failure.getMessage(),
                        replaceExisting, failure.outOfSpace);
                }
            }
        }.start();
    }

    private static void performInstall(Context context, boolean replaceExisting) throws Exception {
        Logger.logInfo(LOG_TAG, "Installing " + TermuxConstants.TERMUX_APP_NAME + " bootstrap packages.");

        Error error;

        // Delete prefix staging directory or any file at its destination
        error = FileUtils.deleteFile("termux prefix staging directory", TERMUX_STAGING_PREFIX_DIR_PATH, true);
        if (error != null) throw new InstallException(Error.getErrorMarkdownString(error), false);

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

        final byte[] zipBytes = loadZipBytes();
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
            swapStagingIntoPlace();
        } else if (!TERMUX_STAGING_PREFIX_DIR.renameTo(TERMUX_PREFIX_DIR)) {
            throw new RuntimeException("Moving termux prefix staging to prefix directory failed");
        }

        Logger.logInfo(LOG_TAG, "Bootstrap packages installed successfully.");

        // Recreate env file since termux prefix was wiped earlier
        TermuxShellEnvironment.writeEnvironmentToFile(context);
    }

    /**
     * Replaces an existing (broken) prefix with the fully extracted staging
     * directory. The old prefix is only moved aside, and moved back if the
     * swap fails, so an error never leaves the user with neither.
     */
    private static void swapStagingIntoPlace() throws Exception {
        File parent = TERMUX_PREFIX_DIR.getAbsoluteFile().getParentFile();
        File oldPrefix = new File(parent, "usr-replaced-old");

        Error error = FileUtils.deleteFile("termux old prefix", oldPrefix.getAbsolutePath(), true);
        if (error != null) throw new InstallException(Error.getErrorMarkdownString(error), false);

        if (!TERMUX_PREFIX_DIR.renameTo(oldPrefix)) {
            throw new RuntimeException("Moving the existing termux prefix aside failed");
        }
        if (!TERMUX_STAGING_PREFIX_DIR.renameTo(TERMUX_PREFIX_DIR)) {
            if (!oldPrefix.renameTo(TERMUX_PREFIX_DIR)) {
                Logger.logError(LOG_TAG, "Could not move the old termux prefix back after a failed swap.");
            }
            throw new RuntimeException("Moving termux prefix staging to prefix directory failed");
        }

        // The new prefix is in place; the old copy is only disk space now.
        error = FileUtils.deleteFile("termux old prefix", oldPrefix.getAbsolutePath(), true);
        if (error != null) {
            Logger.logWarn(LOG_TAG, "Could not remove the old termux prefix: " + Error.getMinimalErrorString(error));
        }
    }

    public static void showBootstrapErrorDialog(Activity activity, Runnable whenDone, String message) {
        showBootstrapErrorDialog(activity, whenDone, message, false, false);
    }

    private static void showBootstrapErrorDialog(final Activity activity, final Runnable whenDone, String message,
                                                 final boolean wasRepair, final boolean outOfSpace) {
        Logger.logErrorExtended(LOG_TAG, "Bootstrap Error:\n" + message);

        // Send a notification with the exception so that the user knows why bootstrap setup failed
        sendBootstrapCrashReportNotification(activity, message);

        activity.runOnUiThread(() -> {
            try {
                String body = activity.getString(R.string.bootstrap_error_body);
                if (outOfSpace) {
                    body += "\n\n" + activity.getString(R.string.baby_p4_bootstrap_no_space);
                }
                new AlertDialog.Builder(activity).setTitle(R.string.bootstrap_error_title).setMessage(body)
                    .setNegativeButton(R.string.bootstrap_error_abort, (dialog, which) -> {
                        dialog.dismiss();
                        activity.finish();
                    })
                    .setPositiveButton(R.string.bootstrap_error_try_again, (dialog, which) -> {
                        dialog.dismiss();
                        // After a failed repair the old prefix is intact and is
                        // not ours to delete; setup asks the user again.
                        if (!wasRepair) {
                            FileUtils.deleteFile("termux prefix directory", TERMUX_PREFIX_DIR_PATH, true);
                        }
                        TermuxInstaller.setupBootstrapIfNeeded(activity, whenDone);
                    }).show();
            } catch (WindowManager.BadTokenException e1) {
                // Activity already dismissed - ignore.
            }
        });
    }

    private static void sendBootstrapCrashReportNotification(Activity activity, String message) {
        final String title = TermuxConstants.TERMUX_APP_NAME + " Bootstrap Error";

        // Add info of all install Termux plugin apps as well since their target sdk or installation
        // on external/portable sd card can affect Termux app files directory access or exec.
        TermuxCrashUtils.sendCrashReportNotification(activity, LOG_TAG,
            title, null, "## " + title + "\n\n" + message + "\n\n" +
                TermuxUtils.getTermuxDebugMarkdownString(activity),
            true, false, TermuxUtils.AppInfoMode.TERMUX_AND_PLUGIN_PACKAGES, true);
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
