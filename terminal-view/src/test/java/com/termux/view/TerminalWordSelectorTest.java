package com.termux.view;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertNull;

import com.termux.view.textselection.TerminalWordSelector;

import org.junit.Test;

public class TerminalWordSelectorTest {

    private static void assertWord(String line, int column, int start, int end) {
        assertArrayEquals("column " + column + " in \"" + line + "\"", new int[]{start, end},
            TerminalWordSelector.findWord(line, column));
    }

    @Test
    public void selectsAsciiWordBetweenSpaces() {
        assertWord("ls -la foo", 0, 0, 1);
        assertWord("ls -la foo", 4, 3, 5);
        assertWord("ls -la foo", 9, 7, 9);
    }

    @Test
    public void blankCellsSelectNothing() {
        assertNull(TerminalWordSelector.findWord("ls  foo", 2));
        assertNull(TerminalWordSelector.findWord("ls", 5));
        assertNull(TerminalWordSelector.findWord("", 0));
        assertNull(TerminalWordSelector.findWord(null, 0));
        assertNull(TerminalWordSelector.findWord("ls", -1));
    }

    @Test
    public void pathsAndUrlsAreOneWord() {
        assertWord("cd ~/src/foo-1.txt now", 8, 3, 17);
        assertWord("open https://example.com/a?b=c&d=1 ok", 10, 5, 33);
    }

    @Test
    public void bracketsQuotesAndCommasSplitWordsAndSelectAlone() {
        assertWord("echo \"hello\", world", 7, 6, 10);
        assertWord("echo \"hello\", world", 5, 5, 5);
        assertWord("f(a,b)", 1, 1, 1);
    }

    @Test
    public void wideCharactersTakeTwoColumns() {
        // 日本語 occupies columns 0-5, the second half of a character belongs to it.
        assertWord("日本語 abc", 0, 0, 5);
        assertWord("日本語 abc", 3, 0, 5);
        assertWord("日本語 abc", 5, 0, 5);
        assertWord("日本語 abc", 7, 7, 9);
    }

    @Test
    public void japaneseIsSplitWhereTheScriptChanges() {
        // 漢字(0-3) ひらがな(4-11) カタカナ(12-19)
        String line = "漢字ひらがなカタカナ";
        assertWord(line, 1, 0, 3);
        assertWord(line, 6, 4, 11);
        assertWord(line, 13, 12, 19);
    }

    @Test
    public void prolongedSoundMarkStaysWithKana() {
        assertWord("ラーメンです", 2, 0, 7);
        assertWord("らーめんです", 2, 0, 11);
        assertWord("ラーメンです", 3, 0, 7);
    }

    @Test
    public void japanesePunctuationIsSelectedAlone() {
        // 「テスト」: brackets at columns 0-1 and 8-9, テスト at 2-7.
        String line = "「テスト」、次";
        assertWord(line, 3, 2, 7);
        assertWord(line, 0, 0, 1);
        assertWord(line, 10, 10, 11);
    }

    @Test
    public void latinTextNextToJapaneseIsSeparate() {
        assertWord("ls日本語", 0, 0, 1);
        assertWord("ls日本語", 3, 2, 7);
    }

    @Test
    public void ideographicSpaceIsBlank() {
        assertNull(TerminalWordSelector.findWord("あ　い", 2));
        assertWord("あ　い", 4, 4, 5);
    }

    @Test
    public void symbolsAndEmojiSelectOnlyThemselves() {
        assertWord("a ─ b", 2, 2, 2);
        assertWord("x😀y", 1, 1, 2);
    }
}
