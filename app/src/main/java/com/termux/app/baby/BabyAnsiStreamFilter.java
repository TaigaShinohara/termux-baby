package com.termux.app.baby;

import androidx.annotation.NonNull;

/**
 * Stateful ANSI/control-character stripper for a chunked stream.
 *
 * <p>Stripping each 4 KB read independently leaves the tail of an escape
 * sequence behind when it is split across two reads ({@code ESC[3} then
 * {@code 1m} would show "1m"). This filter keeps its parser state between
 * calls. It also drops BEL, backspace and other C0 controls except tab,
 * newline and carriage return. One instance per stream; not thread-safe.
 */
final class BabyAnsiStreamFilter {

    private static final int NORMAL = 0;
    private static final int ESC = 1;
    private static final int CSI = 2;
    private static final int OSC = 3;
    private static final int OSC_ESC = 4;
    private static final int CHARSET = 5;
    /** An unterminated OSC must not swallow the rest of the output. */
    private static final int MAX_OSC_CHARS = 4096;

    private int state = NORMAL;
    private int oscChars;

    @NonNull
    String filter(@NonNull char[] buffer, int offset, int count) {
        StringBuilder out = new StringBuilder(count);
        for (int i = offset; i < offset + count; i++) {
            step(buffer[i], out);
        }
        return out.toString();
    }

    private void step(char c, @NonNull StringBuilder out) {
        switch (state) {
            case ESC:
                if (c == '[') {
                    state = CSI;
                } else if (c == ']') {
                    state = OSC;
                    oscChars = 0;
                } else if (c == '(' || c == ')') {
                    state = CHARSET;
                } else if ((c >= '@' && c <= '_') || c == '7' || c == '8') {
                    state = NORMAL; // two-character escape, consumed
                } else {
                    state = NORMAL; // not an escape after all
                    emit(c, out);
                }
                return;
            case CSI:
                if (c >= '@' && c <= '~') {
                    state = NORMAL;
                } else if (c < 0x20 && c != 0x1B) {
                    state = NORMAL; // malformed; do not eat real text
                    emit(c, out);
                } else if (c == 0x1B) {
                    state = ESC;
                }
                return;
            case OSC:
                if (c == 0x07) {
                    state = NORMAL;
                } else if (c == 0x1B) {
                    state = OSC_ESC;
                } else if (++oscChars > MAX_OSC_CHARS) {
                    state = NORMAL;
                }
                return;
            case OSC_ESC:
                state = (c == '\\') ? NORMAL : OSC;
                return;
            case CHARSET:
                state = NORMAL;
                return;
            default:
                if (c == 0x1B) {
                    state = ESC;
                } else {
                    emit(c, out);
                }
        }
    }

    private static void emit(char c, @NonNull StringBuilder out) {
        if (c < 0x20 && c != '\n' && c != '\r' && c != '\t') return;
        if (c == 0x7F) return;
        out.append(c);
    }
}
