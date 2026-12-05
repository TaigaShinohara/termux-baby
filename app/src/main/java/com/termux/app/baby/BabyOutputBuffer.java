package com.termux.app.baby;

import androidx.annotation.NonNull;

import java.util.ArrayDeque;

/**
 * Bounded output store that keeps the HEAD and the TAIL of a long stream.
 *
 * <p>Long installs print tens of thousands of progress lines and then fail
 * with one decisive line at the very end ({@code E: ...}, {@code npm ERR!}).
 * A "keep the first N chars" buffer loses exactly that line. This buffer keeps
 * the first {@link #DEFAULT_HEAD_CHARS} chars, a ring of the most recent
 * {@link #DEFAULT_TAIL_CHARS} chars, and a one-line marker saying how many
 * lines were left out in between.
 *
 * <p>Carriage-return progress meters ({@code 10%\r20%\r30%}) are collapsed:
 * a bare {@code \r} discards the current line so only the last state is
 * stored. {@code \r\n} is a normal line break. Lines are the unit of
 * eviction, so a cut can never land inside an escape sequence or a UTF-16
 * surrogate pair. Thread-safe.
 */
final class BabyOutputBuffer {

    static final int DEFAULT_HEAD_CHARS = 8 * 1024;
    static final int DEFAULT_TAIL_CHARS = 56 * 1024;
    /** One pathological line (a minified blob) must not blow the budget. */
    static final int MAX_LINE_CHARS = DEFAULT_HEAD_CHARS + DEFAULT_TAIL_CHARS;

    private final int headCap;
    private final int tailCap;
    private final StringBuilder head = new StringBuilder();
    private boolean headSealed;
    private final ArrayDeque<String> tail = new ArrayDeque<>();
    private int tailChars;
    private long omittedLines;
    /** The line currently being written (not yet terminated by \n). */
    private final StringBuilder current = new StringBuilder();
    private boolean pendingCr;

    BabyOutputBuffer() {
        this(DEFAULT_HEAD_CHARS, DEFAULT_TAIL_CHARS);
    }

    BabyOutputBuffer(int headCap, int tailCap) {
        this.headCap = Math.max(0, headCap);
        this.tailCap = Math.max(1, tailCap);
    }

    synchronized void append(@NonNull CharSequence text) {
        for (int i = 0, n = text.length(); i < n; i++) {
            appendChar(text.charAt(i));
        }
    }

    private void appendChar(char c) {
        if (pendingCr) {
            pendingCr = false;
            if (c == '\n') {
                commitLine();
                return;
            }
            // A bare carriage return: the program rewrites its current line.
            current.setLength(0);
        }
        if (c == '\r') {
            pendingCr = true;
        } else if (c == '\n') {
            commitLine();
        } else if (current.length() < MAX_LINE_CHARS) {
            current.append(c);
        }
    }

    private void commitLine() {
        String line = current.append('\n').toString();
        current.setLength(0);
        if (!headSealed) {
            if (head.length() + line.length() <= headCap) {
                head.append(line);
                return;
            }
            headSealed = true;
        }
        tail.addLast(line);
        tailChars += line.length();
        while (tailChars > tailCap && tail.size() > 1) {
            tailChars -= tail.removeFirst().length();
            omittedLines++;
        }
    }

    /** Number of whole lines dropped between head and tail. */
    synchronized long getOmittedLines() {
        return omittedLines;
    }

    @NonNull
    @Override
    public synchronized String toString() {
        StringBuilder sb = new StringBuilder(
            head.length() + tailChars + current.length() + 48);
        sb.append(head);
        if (omittedLines > 0) {
            sb.append("… (").append(omittedLines).append(" lines omitted) …\n");
        }
        for (String line : tail) {
            sb.append(line);
        }
        sb.append(current);
        return sb.toString();
    }
}
