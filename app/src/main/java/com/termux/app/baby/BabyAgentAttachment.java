package com.termux.app.baby;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.FileOutputStream;

/**
 * Attaching a picture or a file to a running CLI agent (opencode, Claude Code,
 * Gemini CLI, Antigravity).
 *
 * <p>None of these CLIs can take bytes from Android's file picker, so the picked
 * document is copied to a folder under {@code $PREFIX/tmp} (readable by every
 * Termux program, no storage permission needed, and swept by the existing
 * {@link BabyTmpCleaner} routines) and the <em>path</em> is typed into the
 * agent's prompt. Pure Java so the naming, copying and path rules can be unit
 * tested.</p>
 */
public final class BabyAgentAttachment {

    /** Folder name inside {@code $PREFIX/tmp}. */
    public static final String DIR_NAME = "baby-attachments";

    /** Per-file limit. opencode documents 20 MiB per attachment; the others document none, so stay at the lowest known cap. */
    public static final long MAX_BYTES = 20L * 1024 * 1024;

    /** Copies older than this are removed the next time something is attached. */
    public static final long MAX_AGE_MILLIS = 24L * 60 * 60 * 1000;

    /** Where the attachment folder shows up inside the Debian guest of agy (see {@link #pathForAgent}). */
    static final String GUEST_TMP = "/tmp";

    private static final int MAX_NAME_LENGTH = 80;

    private BabyAgentAttachment() {
    }

    /** Thrown when the picked file is larger than {@link #MAX_BYTES}. */
    public static final class TooLargeException extends IOException {
        public TooLargeException() {
            super("attachment is larger than " + MAX_BYTES + " bytes");
        }
    }

    /** The attachment folder for a given tmp root ({@code $PREFIX/tmp}). */
    @NonNull
    public static File attachmentDir(@NonNull File tmpRoot) {
        return new File(tmpRoot, DIR_NAME);
    }

    /**
     * Makes a picked display name safe to type into a prompt and to use as a
     * file name: keeps letters, digits, {@code . _ -}; everything else (spaces,
     * slashes, quotes, control characters) becomes {@code _}. Never empty, never
     * hidden (no leading dot), and long names are cut while keeping the extension.
     */
    @NonNull
    public static String sanitizeName(@Nullable String displayName) {
        String base = displayName == null ? "" : displayName;
        int slash = Math.max(base.lastIndexOf('/'), base.lastIndexOf('\\'));
        if (slash >= 0) base = base.substring(slash + 1);

        StringBuilder out = new StringBuilder(base.length());
        for (int i = 0; i < base.length(); i++) {
            char c = base.charAt(i);
            boolean ok = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')
                || (c >= '0' && c <= '9') || c == '.' || c == '_' || c == '-';
            out.append(ok ? c : '_');
        }
        String name = out.toString();
        while (name.startsWith(".")) name = name.substring(1);
        if (name.isEmpty() || name.replace("_", "").isEmpty()) name = "file";

        if (name.length() > MAX_NAME_LENGTH) {
            int dot = name.lastIndexOf('.');
            String ext = dot > 0 && name.length() - dot <= 12 ? name.substring(dot) : "";
            name = name.substring(0, MAX_NAME_LENGTH - ext.length()) + ext;
        }
        return name;
    }

    /**
     * Copies {@code in} into {@code dir} as {@code <millis>-<sanitized name>} (the
     * prefix keeps two pickers of the same name apart and orders files by age).
     * Reads at most {@link #MAX_BYTES}; a bigger file throws
     * {@link TooLargeException} and leaves nothing behind. The caller closes
     * {@code in}.
     */
    @NonNull
    public static File copyInto(
        @NonNull File dir,
        @Nullable String displayName,
        @NonNull InputStream in,
        long nowMillis
    ) throws IOException {
        if (dir.exists() && (!dir.isDirectory() || isSymbolicLink(dir))) {
            throw new IOException("attachment folder is not a plain folder");
        }
        if (!dir.isDirectory() && !dir.mkdirs() && !dir.isDirectory()) {
            throw new IOException("cannot create attachment folder");
        }
        File target = new File(dir, nowMillis + "-" + sanitizeName(displayName));
        for (int n = 1; target.exists(); n++) {
            target = new File(dir, nowMillis + "-" + n + "-" + sanitizeName(displayName));
        }
        // Written to a hidden temp name first so a half copy is never typed into a prompt.
        File partial = new File(dir, "." + target.getName() + ".part");
        boolean done = false;
        try (OutputStream out = new FileOutputStream(partial)) {
            byte[] buf = new byte[16 * 1024];
            long total = 0;
            int n;
            while ((n = in.read(buf)) > 0) {
                total += n;
                if (total > MAX_BYTES) throw new TooLargeException();
                out.write(buf, 0, n);
            }
            out.flush();
            done = true;
        } finally {
            if (!done) partial.delete();
        }
        if (!partial.renameTo(target)) {
            partial.delete();
            throw new IOException("cannot finish the copy");
        }
        return target;
    }

    /** java.io only (minSdk 21): a link's canonical path differs from its own absolute path. */
    private static boolean isSymbolicLink(@NonNull File file) throws IOException {
        File parent = file.getAbsoluteFile().getParentFile();
        File candidate = parent == null ? file : new File(parent.getCanonicalFile(), file.getName());
        return !candidate.getCanonicalFile().equals(candidate.getAbsoluteFile());
    }

    /** Deletes attachments older than {@link #MAX_AGE_MILLIS}; newer ones stay. */
    public static void cleanOld(@NonNull File dir, long nowMillis) {
        BabyTmpCleaner.clearModifiedBefore(dir, nowMillis - MAX_AGE_MILLIS);
    }

    /**
     * The path the agent itself must be given. Everything but agy runs
     * natively in Termux, so the real path works. agy runs inside a Debian
     * proot guest, which does <em>not</em> share Termux's {@code $PREFIX/tmp}
     * unless started with {@code --shared-tmp} (documented proot-distro
     * option, which then shows the folder at {@code /tmp}); Baby launches agy
     * that way, so the guest path is returned for it.
     */
    @NonNull
    public static String pathForAgent(@Nullable String agentId, @NonNull File attachment) {
        if (usesGuestTmp(agentId)) return GUEST_TMP + "/" + DIR_NAME + "/" + attachment.getName();
        return attachment.getAbsolutePath();
    }

    /**
     * The text typed into the prompt (trailing space so the user can keep
     * typing). Per-agent notation, only where it is confirmed:
     * <ul>
     *   <li>Gemini CLI: {@code @path} is the documented way to include a
     *       file or image ("@ commands" in the Gemini CLI docs).</li>
     *   <li>Claude Code: {@code @path} mentions a file in the prompt
     *       (documented); images are read from a pasted path.</li>
     *   <li>opencode: its attachment docs describe only the desktop/web
     *       picker and the server API (file: URIs), not a terminal notation,
     *       so nothing is guessed: the plain path is typed and the agent is
     *       asked in words to read it.</li>
     *   <li>agy (Antigravity CLI): no notation is documented for the
     *       terminal. Google's own agent replies in issue #38 that a pasted
     *       absolute path is read with its built-in tools, so the plain path
     *       is used (unconfirmed by the docs; revisit when documented).</li>
     *   <li>Unknown agent / plain shell: the plain path.</li>
     * </ul>
     */
    @NonNull
    public static String promptText(@Nullable String agentId, @NonNull File attachment) {
        String path = pathForAgent(agentId, attachment);
        if (BabyActionCatalog.AGENT_GEMINI.equals(agentId)
            || BabyActionCatalog.AGENT_CLAUDE.equals(agentId)) {
            return "@" + path + " ";
        }
        return path + " ";
    }

    /** True for agents that run inside the Debian guest (currently only agy). */
    public static boolean usesGuestTmp(@Nullable String agentId) {
        return BabyActionCatalog.AGENT_AGY.equals(agentId);
    }

    /**
     * Finds the agent a launch command belongs to, so the attach button knows
     * which notation to use; null for anything that is not a catalog launch.
     */
    @Nullable
    public static String agentIdForLaunchCommand(@Nullable String command) {
        if (command == null) return null;
        String c = command.trim();
        for (BabyActionCatalog.AgentSpec agent : BabyActionCatalog.getInstallableAgents()) {
            if (agent.launchCommand.equals(c)) return agent.id;
        }
        return null;
    }
}
