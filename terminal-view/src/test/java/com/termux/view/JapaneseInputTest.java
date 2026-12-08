package com.termux.view;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class JapaneseInputTest {

    @Test
    public void recognizesJapaneseTags() {
        assertTrue(JapaneseInput.isJapanese("ja"));
        assertTrue(JapaneseInput.isJapanese("ja-JP"));
        assertTrue(JapaneseInput.isJapanese("ja_JP"));
        assertFalse(JapaneseInput.isJapanese("jv"));
        assertFalse(JapaneseInput.isJapanese("en-US"));
        assertFalse(JapaneseInput.isJapanese(""));
        assertFalse(JapaneseInput.isJapanese(null));
    }
}
