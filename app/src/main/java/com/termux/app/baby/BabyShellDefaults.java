package com.termux.app.baby;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.termux.shared.termux.TermuxConstants;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Maintains the Termux Baby default shell setup (~/.bashrc + ~/.profile), so a
 * fresh terminal is readable from the first prompt: a bold, colorful prompt
 * (with a green/red dot showing whether the last command worked) and colorized
 * output for everyday commands instead of plain white text.
 *
 * <p>Ownership rule: the app only ever edits the block between the
 * {@code # >>> Termux Baby … >>>} and {@code # <<< Termux Baby <<<} markers.
 * Anything the user writes outside the block is theirs and survives upgrades.
 * Files with no Baby markers at all are never touched. Files created by the
 * v1 template (whole-file, no block) are migrated once: the known v1 lines
 * are replaced by the block and every other line is preserved below it.
 * Writes go through a temp file plus rename, so a crash mid-write cannot
 * leave a broken shell config.
 */
public final class BabyShellDefaults {

    static final String SETUP_MARKER = "Termux Baby default shell setup";
    static final String SETUP_VERSION = "v2";

    private static final String BLOCK_BEGIN_PREFIX = "# >>> Termux Baby";
    private static final String BLOCK_BEGIN = BLOCK_BEGIN_PREFIX + " " + SETUP_VERSION + " >>>";
    private static final String BLOCK_END = "# <<< Termux Baby <<<";

    private static final String BASHRC_HEADER =
        "# Termux Baby がお世話する設定は下のブロックの中だけです。\n" +
        "# 自分の設定はブロックの外に書いてね（アップデートで消えません）。\n";

    /** The managed .bashrc block: prompt + colors (v2 template). */
    private static final List<String> BASHRC_BLOCK = Arrays.asList(
        "# Prompt: green dot = last command worked, red dot = it failed.",
        "# Everything bold: magenta time, teal user, green folder, yellow $.",
        "__baby_ps1() {",
        "    local ec=$?",
        "    local dot",
        "    if [ $ec -eq 0 ]; then",
        "        dot='\\[\\e[1;32m\\]●\\[\\e[0m\\]'",
        "    else",
        "        dot='\\[\\e[1;31m\\]●\\[\\e[0m\\]'",
        "    fi",
        "    PS1=\"$dot \\[\\e[1;35m\\]\\t\\[\\e[0m\\] \\[\\e[1;36m\\]\\u\\[\\e[0m\\] \\[\\e[1;32m\\]\\w\\[\\e[0m\\] \\[\\e[1;33m\\]$\\[\\e[0m\\] \"",
        "}",
        "PROMPT_COMMAND=__baby_ps1",
        "__baby_ps1",
        "",
        "# Colors for everyday commands.",
        "alias ls='ls --color=auto'",
        "alias ll='ls -lh --color=auto'",
        "alias grep='grep --color=auto'",
        "alias egrep='egrep --color=auto'",
        "alias diff='diff --color=auto'",
        "alias ip='ip -color=auto'",
        "export LS_COLORS='di=1;36:ln=1;35:ex=1;32:or=1;31:mi=1;31:*.tar=31:*.gz=31:*.zip=31:*.7z=31:*.jpg=35:*.jpeg=35:*.png=35:*.gif=35:*.mp3=33:*.wav=33:*.mp4=33:*.mkv=33:*.pdf=34:*.md=36:*.txt=36:*.json=33:*.sh=1;32'",
        "export GREP_COLORS='ms=1;31:mc=1;31:sl=:cx=:fn=35:ln=32:bn=32:se=36'",
        "export GCC_COLORS='error=1;31:warning=1;33:note=1;36:caret=1;32:locus=1;34:quote=1;35'"
    );

    /** Exact lines of the v1 whole-file .bashrc template (commit d0a2009f). */
    private static final Set<String> BASHRC_V1_LINES = new HashSet<>(Arrays.asList(
        "# " + SETUP_MARKER + " — created once, edit freely.",
        "# Colored prompt: teal user, green path, yellow $ marker.",
        "PS1='\\[\\e[1;36m\\]\\u\\[\\e[0m\\] \\[\\e[1;32m\\]\\w\\[\\e[0m\\] \\[\\e[1;33m\\]$\\[\\e[0m\\] '",
        "# Colors for everyday commands.",
        "alias ls='ls --color=auto'",
        "alias grep='grep --color=auto'",
        "alias egrep='egrep --color=auto'",
        "alias diff='diff --color=auto'",
        "export LS_COLORS='di=1;36:ln=1;35:ex=1;32:*.tar=31:*.gz=31:*.zip=31:*.jpg=35:*.png=35:*.mp3=33:*.mp4=33'"
    ));

    private static final String PROFILE_HEADER =
        "# Termux Baby: login shells use the same setup as interactive shells.\n";

    /** The managed .profile block: pull in .bashrc for login shells. */
    private static final List<String> PROFILE_BLOCK = Arrays.asList(
        "if [ -f \"$HOME/.bashrc\" ]; then",
        "    . \"$HOME/.bashrc\"",
        "fi"
    );

    /** Exact lines of the v1 .profile template (no marker line of its own). */
    private static final Set<String> PROFILE_V1_LINES = new HashSet<>(Arrays.asList(
        "# Termux Baby: login shells use the same setup as interactive shells.",
        "if [ -f \"$HOME/.bashrc\" ]; then",
        "    . \"$HOME/.bashrc\"",
        "fi"
    ));

    private BabyShellDefaults() {
    }

    /**
     * Single background thread: file I/O (with an fsync) must never run on
     * the main thread, and two overlapping passes must not race on the same
     * temp files. Daemon, so it never keeps the process alive.
     */
    private static final ExecutorService IO = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "baby-shell-defaults");
        t.setDaemon(true);
        return t;
    });

    /** Longest the caller (usually the main thread) waits for the file pass to finish. */
    static final long MAX_CALLER_WAIT_MS = 250;

    /**
     * Brings the default shell files in the real Termux $HOME up to date.
     * The I/O runs on a background thread (an fsync must not stall the UI),
     * but the caller waits a short, bounded time (at most
     * {@link #MAX_CALLER_WAIT_MS}) for it: the first terminal session is
     * created right after this call, and a bash that starts before
     * {@code ~/.bashrc} exists would miss the Baby prompt and aliases. On a
     * slow disk the wait simply times out and the pass finishes in the
     * background; use {@link #ensureDefaultShellFiles(Runnable)} to be told
     * when. A file the user deliberately deleted after Baby created it is NOT
     * recreated.
     */
    public static void ensureDefaultShellFiles() {
        java.util.concurrent.Future<?> pass = submitPass(null);
        if (pass == null) return;
        try {
            pass.get(MAX_CALLER_WAIT_MS, java.util.concurrent.TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Throwable timeoutOrFailure) {
            // Cosmetic setup: keep going, the pass completes in the background.
        }
    }

    /**
     * Fully asynchronous variant: never blocks the caller.
     *
     * @param onDone invoked on the MAIN thread after the pass finished (also
     * when it failed, so a caller waiting to create the first terminal
     * session never waits forever); may be null
     */
    public static void ensureDefaultShellFiles(@Nullable Runnable onDone) {
        if (submitPass(onDone) == null && onDone != null) {
            new android.os.Handler(android.os.Looper.getMainLooper()).post(onDone);
        }
    }

    @Nullable
    private static java.util.concurrent.Future<?> submitPass(@Nullable Runnable onDone) {
        try {
            return IO.submit(() -> {
                try {
                    ensureDefaultShellFiles(TermuxConstants.TERMUX_HOME_DIR);
                } catch (Throwable ignored) {
                    // Cosmetic setup: never let it take the app down.
                }
                if (onDone != null) {
                    try {
                        new android.os.Handler(android.os.Looper.getMainLooper()).post(onDone);
                    } catch (Throwable ignored) {
                    }
                }
            });
        } catch (Throwable rejected) {
            return null;
        }
    }

    /** Marker recording that Baby created this file once (see opt-out above). */
    @NonNull
    private static File createdMarker(@NonNull File file) {
        File home = file.getAbsoluteFile().getParentFile();
        return new File(new File(home, ".termux"), "baby-defaults-" + file.getName() + ".created");
    }

    private static void recordCreated(@NonNull File file) {
        File marker = createdMarker(file);
        try {
            File dir = marker.getParentFile();
            if (dir != null && !dir.exists()) {
                //noinspection ResultOfMethodCallIgnored
                dir.mkdirs();
            }
            //noinspection ResultOfMethodCallIgnored
            marker.createNewFile();
        } catch (Throwable ignored) {
        }
    }

    /** Package-private overload for tests. Returns true if any file was written. */
    static boolean ensureDefaultShellFiles(@NonNull File homeDir) {
        boolean wrote = false;
        wrote |= ensureManagedFile(
            new File(homeDir, ".bashrc"), BASHRC_HEADER, BASHRC_BLOCK, BASHRC_V1_LINES, SETUP_MARKER);
        wrote |= ensureManagedFile(
            new File(homeDir, ".profile"), PROFILE_HEADER, PROFILE_BLOCK, PROFILE_V1_LINES, null);
        return wrote;
    }

    /**
     * Creates or upgrades one managed file. Returns true when it wrote.
     *
     * @param legacyMarker a line fragment identifying a v1 whole-file template
     *                     (migration source), or null when v1 files are
     *                     recognized purely by their exact line set.
     */
    private static boolean ensureManagedFile(
        @NonNull File file,
        @NonNull String header,
        @NonNull List<String> blockLines,
        @NonNull Set<String> legacyLines,
        @Nullable String legacyMarker
    ) {
        if (!file.exists()) {
            // Created once before and gone now: the user removed it on
            // purpose (for example to get rid of the Baby prompt).
            if (createdMarker(file).exists()) return false;
            List<String> lines = new ArrayList<>();
            addHeader(lines, header);
            lines.addAll(blockWithMarkers(blockLines));
            boolean written = writeAtomically(file, lines);
            if (written) recordCreated(file);
            return written;
        }

        String existing = readSmallFile(file);
        if (existing == null) return false;
        List<String> lines = new ArrayList<>(Arrays.asList(existing.split("\n", -1)));
        // Drop the phantom empty line produced by a trailing newline; the
        // writer adds exactly one back.
        if (!lines.isEmpty() && lines.get(lines.size() - 1).isEmpty()) {
            lines.remove(lines.size() - 1);
        }

        int beginIdx = -1;
        int endIdx = -1;
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i);
            if (line.startsWith(BLOCK_BEGIN_PREFIX)) beginIdx = i;
            if (line.equals(BLOCK_END)) endIdx = i;
        }
        if (beginIdx >= 0 && endIdx > beginIdx) {
            if (lines.get(beginIdx).equals(BLOCK_BEGIN)) {
                return false; // Block already at the current version.
            }
            List<String> rebuilt = new ArrayList<>();
            rebuilt.addAll(lines.subList(0, beginIdx));
            rebuilt.addAll(blockWithMarkers(blockLines));
            rebuilt.addAll(lines.subList(endIdx + 1, lines.size()));
            return writeAtomically(file, rebuilt);
        }

        boolean looksLegacy = legacyMarker != null && existing.contains(legacyMarker);
        if (!looksLegacy) {
            // A .profile has no marker line; treat it as legacy only if every
            // non-blank line is a known v1 line or it sources .bashrc the v1 way.
            looksLegacy = !existing.contains(BLOCK_BEGIN_PREFIX)
                && containsAnyLine(lines, legacyLines)
                && allLinesKnownOrBlank(lines, legacyLines);
        }
        if (!looksLegacy) {
            return false; // The user's own file — never touched.
        }

        // Migrate a v1 whole file: drop the known template lines, keep every
        // other line (the user's own additions) below the new managed block.
        List<String> userLines = new ArrayList<>();
        if (legacyMarker != null) {
            // Only lines inside the actual v1 block count as template lines:
            // the contiguous run starting at the marker line, made up of
            // known v1 lines and blanks. An identical-looking line the user
            // wrote elsewhere in the file is theirs and must survive — a
            // plain set-membership test would silently delete it.
            int blockStart = -1;
            for (int i = 0; i < lines.size(); i++) {
                if (lines.get(i).contains(legacyMarker)) {
                    blockStart = i;
                    break;
                }
            }
            int blockEnd = blockStart;
            if (blockStart >= 0) {
                while (blockEnd < lines.size()
                    && (lines.get(blockEnd).isEmpty() || legacyLines.contains(lines.get(blockEnd)))) {
                    blockEnd++;
                }
            }
            for (int i = 0; i < lines.size(); i++) {
                boolean inLegacyBlock = i >= blockStart && i < blockEnd;
                if (!inLegacyBlock || !legacyLines.contains(lines.get(i))) {
                    userLines.add(lines.get(i));
                }
            }
        } else {
            // No marker line (.profile): the file was only accepted as
            // legacy when every non-blank line is a known v1 line, so
            // dropping by membership cannot remove a user line.
            for (String line : lines) {
                if (!legacyLines.contains(line)) {
                    userLines.add(line);
                }
            }
        }
        trimBlankEdges(userLines);
        List<String> rebuilt = new ArrayList<>();
        addHeader(rebuilt, header);
        rebuilt.addAll(blockWithMarkers(blockLines));
        if (!userLines.isEmpty()) {
            rebuilt.add("");
            rebuilt.addAll(userLines);
        }
        return writeAtomically(file, rebuilt);
    }

    private static void addHeader(@NonNull List<String> lines, @NonNull String header) {
        for (String line : header.split("\n")) {
            lines.add(line);
        }
    }

    @NonNull
    private static List<String> blockWithMarkers(@NonNull List<String> blockLines) {
        List<String> block = new ArrayList<>();
        block.add(BLOCK_BEGIN);
        block.addAll(blockLines);
        block.add(BLOCK_END);
        return block;
    }

    private static boolean containsAnyLine(@NonNull List<String> lines, @NonNull Set<String> known) {
        for (String line : lines) {
            if (known.contains(line)) return true;
        }
        return false;
    }

    private static boolean allLinesKnownOrBlank(@NonNull List<String> lines, @NonNull Set<String> known) {
        for (String line : lines) {
            if (!line.isEmpty() && !known.contains(line)) return false;
        }
        return true;
    }

    private static void trimBlankEdges(@NonNull List<String> lines) {
        while (!lines.isEmpty() && lines.get(0).isEmpty()) lines.remove(0);
        while (!lines.isEmpty() && lines.get(lines.size() - 1).isEmpty()) lines.remove(lines.size() - 1);
    }

    @Nullable
    private static String readSmallFile(@NonNull File file) {
        final int maxBytes = 256 * 1024;
        if (!file.isFile() || file.length() > maxBytes) return null;
        try (FileInputStream input = new FileInputStream(file);
             ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[4096];
            int count;
            while ((count = input.read(buffer)) != -1) {
                if (count > maxBytes - output.size()) return null;
                output.write(buffer, 0, count);
            }
            return new String(output.toByteArray(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            return null;
        }
    }

    private static boolean writeAtomically(@NonNull File file, @NonNull List<String> lines) {
        // Write to the canonical target: if ~/.bashrc is a symlink (e.g.
        // into a dotfiles repo), renaming over the link path would silently
        // replace the link with a regular file. Renaming over the resolved
        // target keeps the link itself intact.
        File dest;
        try {
            dest = file.getCanonicalFile();
        } catch (IOException e) {
            dest = file.getAbsoluteFile();
        }
        File parent = dest.getParentFile();
        if (parent != null && !parent.exists()) {
            //noinspection ResultOfMethodCallIgnored
            parent.mkdirs();
        }
        // Not String.join: it is API 26 and minSdk is 21.
        StringBuilder joined = new StringBuilder();
        for (int i = 0; i < lines.size(); i++) {
            if (i > 0) joined.append('\n');
            joined.append(lines.get(i));
        }
        String content = joined.append('\n').toString();
        // Unique temp name: a fixed one collides when two writers (or a
        // leftover from a crashed run) race on the same file.
        File tmp = new File(parent, dest.getName() + ".baby-tmp-"
            + java.util.UUID.randomUUID().toString());
        try (FileOutputStream out = new FileOutputStream(tmp)) {
            out.write(content.getBytes(StandardCharsets.UTF_8));
            out.getFD().sync();
        } catch (IOException e) {
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
            return false;
        }
        // Keep an executable bit the original had (the rename replaces the inode).
        if (dest.exists() && dest.canExecute()) {
            //noinspection ResultOfMethodCallIgnored
            tmp.setExecutable(true, true);
        }
        if (!tmp.renameTo(dest)) {
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
            return false;
        }
        return true;
    }
}
