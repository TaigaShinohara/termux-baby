package com.termux.app.baby;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.termux.R;

import java.util.Collections;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Translates raw CLI failure codes and stderr text into calm, plain-language guidance
 * and optional 1-tap recovery actions (such as installing a missing package).
 * Core classification logic is pure Java for straightforward unit testing.
 */
public final class BabyErrorTranslator {

    // Matches only the shells' actual formats, anchored at end of line:
    // "foo: not found", "sh: foo: not found", "bash: foo: command not
    // found". The end anchor keeps unrelated output that merely contains
    // ": not found" mid-sentence (e.g. "config: not found, using
    // defaults") from being misread as a missing command.
    private static final Pattern NOT_FOUND_CMD_PATTERN = Pattern.compile(
        "(?:^|:\\s*)([a-zA-Z0-9._-]+):\\s*(?:command\\s+)?not\\s+found\\s*$",
        Pattern.CASE_INSENSITIVE | Pattern.MULTILINE
    );

    private static final Map<String, String> BINARY_TO_PACKAGE;

    static {
        Map<String, String> map = new HashMap<>();
        map.put("python", "python");
        map.put("python3", "python");
        map.put("pip", "python");
        map.put("git", "git");
        map.put("nano", "nano");
        map.put("tree", "tree");
        map.put("curl", "curl");
        map.put("wget", "wget");
        map.put("node", "nodejs");
        map.put("vim", "vim");
        BINARY_TO_PACKAGE = Collections.unmodifiableMap(map);
    }

    public enum ErrorCategory {
        COMMAND_NOT_FOUND,
        NETWORK_UNREACHABLE,
        /** A network check was blocked (socket permission), not a folder. */
        NETWORK_PERMISSION,
        PERMISSION_DENIED,
        FILE_NOT_FOUND,
        TIMEOUT,
        CANCELLED,
        BOOTSTRAP_NOT_READY,
        /** apt/dpkg was stopped half-way; run {@link #REPAIR_COMMAND} to finish it. */
        DPKG_INTERRUPTED,
        /** Another package install holds the dpkg/apt lock. Wait, then retry. */
        LOCK_HELD,
        /** The phone's storage is full ("No space left on device"). */
        STORAGE_FULL,
        /** The system ended the command (exit 137/143: low memory, phantom-process limit). */
        KILLED_BY_SYSTEM,
        /** {@code Unable to locate package}: package lists are stale or the name is wrong. */
        PACKAGE_NOT_FOUND,
        UNKNOWN
    }

    /** One-tap fix for {@link ErrorCategory#DPKG_INTERRUPTED}. */
    public static final String REPAIR_COMMAND = BabyInterruptedRunStore.REPAIR_COMMAND;

    /**
     * Pure-Java classification result.
     */
    public static final class TranslatedError {
        @NonNull
        public final ErrorCategory category;
        @Nullable
        public final String missingCommand;
        @Nullable
        public final String suggestedPackage;
        /**
         * Shell command that fixes the problem (offer it as a 1-tap
         * recovery), or null. Set for {@link ErrorCategory#DPKG_INTERRUPTED}
         * and {@link ErrorCategory#PACKAGE_NOT_FOUND}.
         */
        @Nullable
        public final String repairCommand;

        public TranslatedError(
            @NonNull ErrorCategory category,
            @Nullable String missingCommand,
            @Nullable String suggestedPackage
        ) {
            this(category, missingCommand, suggestedPackage, null);
        }

        public TranslatedError(
            @NonNull ErrorCategory category,
            @Nullable String missingCommand,
            @Nullable String suggestedPackage,
            @Nullable String repairCommand
        ) {
            this.category = category;
            this.missingCommand = missingCommand;
            this.suggestedPackage = suggestedPackage;
            this.repairCommand = repairCommand;
        }

        public boolean hasRepairAction() {
            return repairCommand != null && !repairCommand.isEmpty();
        }

        public boolean hasInstallAction() {
            return suggestedPackage != null && !suggestedPackage.isEmpty();
        }
    }

    private BabyErrorTranslator() {
    }

    /**
     * Classifies a {@link BabyCommandExecutor.ExecutionResult} into a {@link TranslatedError}.
     */
    @NonNull
    public static TranslatedError classify(@NonNull BabyCommandExecutor.ExecutionResult result) {
        if (result.bootstrapMissing) {
            return new TranslatedError(ErrorCategory.BOOTSTRAP_NOT_READY, null, null);
        }
        return classify(result.exitCode, result.stdout, result.stderr, result.timedOut, result.cancelled);
    }

    /**
     * Pure-Java error classifier decoupled from Android framework types.
     */
    @NonNull
    public static TranslatedError classify(
        int exitCode,
        @Nullable String stdout,
        @Nullable String stderr,
        boolean timedOut,
        boolean cancelled
    ) {
        if (cancelled) {
            return new TranslatedError(ErrorCategory.CANCELLED, null, null);
        }
        if (timedOut) {
            return new TranslatedError(ErrorCategory.TIMEOUT, null, null);
        }

        String combined = BabyOutputFormatter.stripAnsi(
            (stderr != null ? stderr : "") + "\n" + (stdout != null ? stdout : "")
        );
        String lower = combined.toLowerCase(Locale.US);

        // 0. Package-manager states with unambiguous wording. Checked first:
        // the decisive line of a long install is its LAST line, and these
        // phrases are never produced by ordinary program output.
        if (lower.contains("dpkg was interrupted")
            || lower.contains("dpkg --configure -a")) {
            return new TranslatedError(
                ErrorCategory.DPKG_INTERRUPTED, null, null, REPAIR_COMMAND);
        }
        if (lower.contains("could not get lock")
            || lower.contains("unable to acquire the dpkg frontend lock")
            || lower.contains("unable to lock the administration directory")
            || lower.contains("unable to lock directory")
            || lower.contains("held by process")
            || lower.contains("is another process using it")) {
            return new TranslatedError(ErrorCategory.LOCK_HELD, null, null);
        }
        // Killed by a signal nobody on this side sent (our own stop/timeout
        // returned as cancelled/timedOut above): the low-memory killer or the
        // Android 12+ phantom-process limit. The exit code is hard evidence,
        // so it outranks every text heuristic below: an early harmless
        // "No such file or directory" warning in the log must not hide it.
        if (exitCode == 137 || exitCode == 143) {
            return new TranslatedError(ErrorCategory.KILLED_BY_SYSTEM, null, null);
        }
        if (lower.contains("no space left on device")
            || lower.contains("disk quota exceeded")
            || lower.contains("enospc")
            || lower.contains("not enough free space")
            || lower.contains("errno 28")
            || lower.contains("error=28")) {
            return new TranslatedError(ErrorCategory.STORAGE_FULL, null, null);
        }

        // 1. Command not found. Deliberately no bare ": not found"
        // substring test: it misfires on ordinary program output. Only
        // the exit code, the phrase "command not found", or the anchored
        // shell format above count as evidence.
        String missingCmd = extractMissingCommand(combined);
        if (exitCode == 127 || lower.contains("command not found") || missingCmd != null) {
            String pkg = missingCmd != null ? mapBinaryToPackage(missingCmd) : null;
            return new TranslatedError(ErrorCategory.COMMAND_NOT_FOUND, missingCmd, pkg);
        }

        // 2. Network issues
        if (lower.contains("temporary failure resolving")
            || lower.contains("network is unreachable")
            || lower.contains("could not resolve host")
            || lower.contains("unable to resolve host")
            || lower.contains("name or service not known")
            || lower.contains("failed to fetch")
            || lower.contains("100% packet loss")
            || lower.contains("0 received")
            || lower.contains("connection timed out")
            || lower.contains("bad address")) {
            return new TranslatedError(ErrorCategory.NETWORK_UNREACHABLE, null, null);
        }

        // 3. Network permission. ping on Android fails with
        // "socket: Permission denied", which is not a folder the user
        // can open from their home directory.
        if (isNetworkPermission(lower)) {
            return new TranslatedError(ErrorCategory.NETWORK_PERMISSION, null, null);
        }

        // 4. Permission denied (a file or folder)
        if (lower.contains("permission denied")
            || lower.contains("operation not permitted")
            || lower.contains("eacces")) {
            return new TranslatedError(ErrorCategory.PERMISSION_DENIED, null, null);
        }

        // 5. File / directory not found
        if (lower.contains("no such file or directory")
            || lower.contains("cannot access")
            || lower.contains("does not exist")) {
            return new TranslatedError(ErrorCategory.FILE_NOT_FOUND, null, null);
        }

        // 6. Package name unknown: the package lists are stale or the name
        // is mistyped. (After "not found" checks: "E: Unable to locate
        // package" is not a missing command.)
        if (lower.contains("unable to locate package")
            || lower.contains("has no installation candidate")) {
            return new TranslatedError(ErrorCategory.PACKAGE_NOT_FOUND, null, null, "pkg update");
        }

        return new TranslatedError(ErrorCategory.UNKNOWN, null, null);
    }

    /**
     * True when a permission failure is about opening a network socket
     * (ping, icmp) rather than a file or folder.
     */
    static boolean isNetworkPermission(@NonNull String lower) {
        boolean denied = lower.contains("permission denied")
            || lower.contains("operation not permitted")
            || lower.contains("eacces");
        if (!denied) return false;
        return lower.contains("socket")
            || lower.contains("icmp")
            || lower.contains("network")
            || lower.contains("ping:");
    }

    @Nullable
    static String extractMissingCommand(@NonNull String text) {
        Matcher matcher = NOT_FOUND_CMD_PATTERN.matcher(text);
        if (matcher.find()) {
            String cmd = matcher.group(1);
            if (cmd != null && !cmd.isEmpty()) {
                // Ignore shell name prefixes like "sh" or "bash"
                String lower = cmd.toLowerCase(Locale.US);
                if (!"sh".equals(lower) && !"bash".equals(lower)) {
                    return cmd;
                }
            }
        }
        return null;
    }

    @Nullable
    public static String mapBinaryToPackage(@NonNull String binaryName) {
        return BINARY_TO_PACKAGE.get(binaryName.toLowerCase(Locale.US));
    }

    /**
     * Resolves a calm, localized plain-language message for the given translated error.
     */
    @NonNull
    public static String getFriendlyMessage(@NonNull Context context, @NonNull TranslatedError error) {
        switch (error.category) {
            case COMMAND_NOT_FOUND:
                return context.getString(R.string.baby_error_command_not_found);
            case NETWORK_UNREACHABLE:
                return context.getString(R.string.baby_error_network);
            case NETWORK_PERMISSION:
                return context.getString(R.string.baby_error_network_permission);
            case PERMISSION_DENIED:
                return context.getString(R.string.baby_error_permission);
            case FILE_NOT_FOUND:
                return context.getString(R.string.baby_error_not_found);
            case TIMEOUT:
                return context.getString(R.string.baby_error_timeout);
            case BOOTSTRAP_NOT_READY:
                return context.getString(R.string.baby_home_status_preparing);
            case DPKG_INTERRUPTED:
                return context.getString(R.string.baby_p1_error_dpkg_interrupted);
            case LOCK_HELD:
                return context.getString(R.string.baby_p1_error_lock_held);
            case STORAGE_FULL:
                return context.getString(R.string.baby_p1_error_storage_full);
            case KILLED_BY_SYSTEM:
                return context.getString(R.string.baby_p1_error_killed);
            case PACKAGE_NOT_FOUND:
                return context.getString(R.string.baby_p1_error_package_not_found);
            case CANCELLED:
                return context.getString(R.string.baby_p1_error_cancelled);
            case UNKNOWN:
            default:
                return context.getString(R.string.baby_error_generic);
        }
    }
}
