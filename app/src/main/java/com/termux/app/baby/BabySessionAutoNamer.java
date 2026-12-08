package com.termux.app.baby;

import android.content.Context;
import android.text.TextUtils;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.termux.terminal.TerminalSession;

/**
 * Names a terminal session after its first command.
 *
 * <p>Flow, all on the main thread except the AI call:
 * <ol>
 *   <li>The first non-empty submitted line is captured ({@link BabyFirstCommandTracker}).</li>
 *   <li>A secret-masked offline name ("git status") is applied at once, so the session
 *   never waits on a network or an AI.</li>
 *   <li>If the user turned AI naming on and an AI CLI is installed, it is asked for a
 *   nicer Japanese name from the <em>masked</em> command. The answer replaces the
 *   offline name only if the user has not renamed the session meanwhile and the answer
 *   passes {@link BabySessionNamer#cleanAiName}.</li>
 * </ol>
 * A session that already has a name (renamed by the user, or opened by a Baby action)
 * is never touched.
 */
public final class BabySessionAutoNamer {

    /** What the terminal side must provide. All calls are made on the main thread. */
    public interface Host {
        @NonNull Context getContext();

        /** Sets the name everywhere a session name is stored and refreshes the lists. */
        void applyName(@NonNull TerminalSession session, @NonNull String name);
    }

    private final Host host;
    private final BabyFirstCommandTracker tracker = new BabyFirstCommandTracker();
    private final BabySessionAiRunner aiRunner;

    public BabySessionAutoNamer(@NonNull Host host) {
        this.host = host;
        this.aiRunner = new BabySessionAiRunner(host.getContext());
    }

    public void onCodePoint(@NonNull TerminalSession session, int codePoint, boolean ctrlDown) {
        if (isSkipped(session)) return;
        if (codePoint == '\r' || codePoint == '\n') {
            onEnter(session);
        } else if (ctrlDown) {
            // Ctrl+U/C/D/G... end the line being typed; other chords leave it as is.
            if (codePoint == 'u' || codePoint == 'c' || codePoint == 'd' || codePoint == 'U'
                || codePoint == 'C' || codePoint == 'D' || codePoint == 0x15 || codePoint == 0x03) {
                tracker.onLineDiscarded(session);
            }
        } else {
            tracker.onCodePoint(session, codePoint);
        }
    }

    public void onBackspace(@NonNull TerminalSession session) {
        if (!isSkipped(session)) tracker.onBackspace(session);
    }

    public void onEnter(@NonNull TerminalSession session) {
        if (isSkipped(session)) return;
        String line = tracker.onEnter(session);
        if (line == null) return;
        // Whatever happens next, this session is done being considered.
        tracker.markFinished(session);

        BabySessionNamer.Redacted redacted = BabySessionNamer.redact(line);
        String fallback = BabySessionNamer.fallbackName(line);
        if (fallback != null) host.applyName(session, fallback);

        if (!BabyPreferences.isAutoSessionNameAiEnabled(host.getContext())) return;
        if (redacted.text.replace(BabySessionNamer.MASK, "").trim().isEmpty()) return;

        final String applied = fallback;
        aiRunner.ask(BabySessionNamer.buildPrompt(redacted.text), raw -> {
            String name = BabySessionNamer.cleanAiName(raw, redacted.secrets);
            if (name == null) return;
            // The user may have renamed the session while the AI was thinking.
            if (!TextUtils.equals(nullToEmpty(session.mSessionName), nullToEmpty(applied))) return;
            host.applyName(session, name);
        });
    }

    /** Named sessions (user rename, Baby action) are left alone for good. */
    private boolean isSkipped(@NonNull TerminalSession session) {
        if (tracker.isFinished(session)) return true;
        if (!TextUtils.isEmpty(session.mSessionName)) {
            tracker.markFinished(session);
            return true;
        }
        return false;
    }

    @NonNull
    private static String nullToEmpty(@Nullable String s) {
        return s == null ? "" : s;
    }
}
