package com.termux.view.textselection;

import androidx.annotation.Nullable;

import com.termux.terminal.WcWidth;

/**
 * Decides which terminal cells a long press on a word should select.
 * <p>
 * It works on the text of one terminal row and maps characters to terminal columns the same way the
 * terminal does (a wide character such as a Japanese one takes two columns). It has no Android
 * dependencies so it can be unit tested.
 * <p>
 * Rules:
 * <ul>
 * <li>ASCII and other alphabetic text is split at whitespace and at brackets, quotes, {@code ,} and
 * {@code ;}, so file paths and URLs ({@code foo/bar-1.txt}, {@code https://example.com/a?b=c}) are one word.</li>
 * <li>Japanese text is split where the script changes (kanji, hiragana, katakana), and at Japanese
 * punctuation. The prolonged sound mark {@code ー} stays with the kana around it. This is a simple
 * approximation, not a dictionary based segmentation.</li>
 * <li>Symbols, emoji and punctuation select only themselves.</li>
 * </ul>
 */
public final class TerminalWordSelector {

    private static final int SPACE = 0;
    /** A character that is always selected alone. */
    private static final int LONE = 1;
    private static final int TOKEN = 2;
    private static final int HIRAGANA = 3;
    private static final int KATAKANA = 4;
    private static final int HAN = 5;
    private static final int HANGUL = 6;
    /** U+30FC, joins with the hiragana or katakana next to it. */
    private static final int PROLONGED = 7;

    private TerminalWordSelector() {}

    /**
     * Find the word at {@code column}.
     *
     * @param line   the text of one terminal row, wide characters counted once.
     * @param column the terminal column that was pressed.
     * @return {start, end} column indexes of the word, both inclusive (the end is the last column of a
     * wide character), or null if the pressed cell is blank (whitespace or past the end of the text).
     */
    @Nullable
    public static int[] findWord(@Nullable String line, int column) {
        if (line == null || column < 0) return null;

        final int length = line.length();
        final int[] classes = new int[length];
        final int[] startColumns = new int[length];
        final int[] widths = new int[length];
        int count = 0;
        int nextColumn = 0;
        for (int i = 0; i < length; ) {
            final int codePoint = line.codePointAt(i);
            i += Character.charCount(codePoint);
            final int width = WcWidth.width(codePoint);
            if (width <= 0) continue; // Combining characters and controls take no cell of their own.
            classes[count] = classify(codePoint);
            startColumns[count] = nextColumn;
            widths[count] = width;
            nextColumn += width;
            count++;
        }

        int index = -1;
        for (int i = 0; i < count; i++) {
            if (column >= startColumns[i] && column < startColumns[i] + widths[i]) {
                index = i;
                break;
            }
        }
        if (index == -1 || classes[index] == SPACE) return null;

        int left = index;
        int right = index;
        final int base = baseClass(classes, count, index);
        if (classes[index] != LONE && base != LONE) {
            while (left > 0 && joins(base, classes[left - 1])) left--;
            while (right < count - 1 && joins(base, classes[right + 1])) right++;
        }
        return new int[]{startColumns[left], startColumns[right] + widths[right] - 1};
    }

    /** The class of the run the pressed character belongs to; resolves the prolonged sound mark. */
    private static int baseClass(int[] classes, int count, int index) {
        final int own = classes[index];
        if (own != PROLONGED) return own;
        if (index > 0 && isKana(classes[index - 1])) return classes[index - 1];
        if (index < count - 1 && isKana(classes[index + 1])) return classes[index + 1];
        return PROLONGED;
    }

    private static boolean isKana(int cls) {
        return cls == HIRAGANA || cls == KATAKANA;
    }

    private static boolean joins(int base, int candidate) {
        if (candidate == base) return true;
        if (candidate == PROLONGED && isKana(base)) return true;
        return base == PROLONGED && isKana(candidate);
    }

    static int classify(int codePoint) {
        if (codePoint == 0 || Character.isWhitespace(codePoint) || Character.isSpaceChar(codePoint)) {
            return SPACE;
        }
        if (codePoint < 0x80) {
            return isAsciiDelimiter(codePoint) ? LONE : TOKEN;
        }
        if (codePoint == 0x30FC) return PROLONGED;
        // Japanese punctuation such as 、。「」, except the repeat mark 々 and the like.
        if (codePoint >= 0x3000 && codePoint <= 0x303F) {
            return codePoint >= 0x3005 && codePoint <= 0x3007 ? HAN : LONE;
        }
        // Full-width forms: letters and digits are words, everything else is punctuation.
        if (codePoint >= 0xFF01 && codePoint <= 0xFF5E) {
            return Character.isLetterOrDigit(codePoint) ? TOKEN : LONE;
        }
        // Half-width katakana.
        if (codePoint >= 0xFF66 && codePoint <= 0xFF9F) return KATAKANA;
        if (codePoint == 0x30FB) return LONE; // Katakana middle dot.

        final Character.UnicodeScript script = Character.UnicodeScript.of(codePoint);
        switch (script) {
            case HIRAGANA:
                return HIRAGANA;
            case KATAKANA:
                return KATAKANA;
            case HAN:
                return HAN;
            case HANGUL:
                return HANGUL;
            default:
                return Character.isLetterOrDigit(codePoint) ? TOKEN : LONE;
        }
    }

    private static boolean isAsciiDelimiter(int c) {
        switch (c) {
            case '"':
            case '\'':
            case '`':
            case '(':
            case ')':
            case '[':
            case ']':
            case '{':
            case '}':
            case '<':
            case '>':
            case '|':
            case ';':
            case ',':
                return true;
            default:
                return c < 0x20 || c == 0x7F;
        }
    }
}
