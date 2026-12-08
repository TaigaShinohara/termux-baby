package com.termux.app.baby;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.Map;
import java.util.WeakHashMap;

/**
 * Rebuilds the line a user is typing, per terminal session, so the first submitted
 * command can be named. The terminal itself keeps no "current input" notion, so this
 * follows typed code points, Backspace and Ctrl+U/C. It is deliberately approximate:
 * a command recalled from history or pasted is not seen, and Enter on an empty buffer
 * simply yields nothing, leaving the session to be named on a later Enter.
 *
 * <p>Keys are held weakly, so a closed session never leaks. Main-thread only.
 */
public final class BabyFirstCommandTracker {

    /** Longest line kept; anything past this is not needed to name a command. */
    private static final int MAX_LINE = 512;

    private final Map<Object, StringBuilder> lines = new WeakHashMap<>();
    private final Map<Object, Boolean> finished = new WeakHashMap<>();

    /** Session got its name (or was already named): stop tracking it for good. */
    public void markFinished(@NonNull Object session) {
        finished.put(session, Boolean.TRUE);
        lines.remove(session);
    }

    public boolean isFinished(@NonNull Object session) {
        return finished.containsKey(session);
    }

    /** A printable character was typed. Control characters other than Enter are ignored. */
    public void onCodePoint(@NonNull Object session, int codePoint) {
        if (isFinished(session) || codePoint < 0x20 || codePoint == 0x7F) return;
        StringBuilder sb = lines.get(session);
        if (sb == null) {
            sb = new StringBuilder();
            lines.put(session, sb);
        }
        if (sb.length() < MAX_LINE) sb.appendCodePoint(codePoint);
    }

    public void onBackspace(@NonNull Object session) {
        StringBuilder sb = lines.get(session);
        if (sb == null || sb.length() == 0) return;
        sb.setLength(sb.offsetByCodePoints(sb.length(), -1));
    }

    /** Ctrl+U, Ctrl+C, Ctrl+D...: the line the user was building is gone. */
    public void onLineDiscarded(@NonNull Object session) {
        lines.remove(session);
    }

    /**
     * Enter was pressed.
     *
     * @return the submitted line when it holds a command, else {@code null}.
     */
    @Nullable
    public String onEnter(@NonNull Object session) {
        if (isFinished(session)) return null;
        StringBuilder sb = lines.remove(session);
        if (sb == null) return null;
        String line = sb.toString().trim();
        return line.isEmpty() ? null : line;
    }
}
