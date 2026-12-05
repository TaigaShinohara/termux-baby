package com.termux.app.baby;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

/**
 * Round-2 review B (L3): localizing the teaching placeholders must replace
 * the exact placeholder tokens only, never text a user typed.
 */
public class BabyPlaceholderLocalizationTest {

    private static String loc(String text) {
        return BabyActionCatalog.localizePlaceholders(text, "name", "expression");
    }

    @Test
    public void teachingForms_areLocalized() {
        assertEquals("mkdir -p -- name", loc("mkdir -p -- 名前"));
        assertEquals("python3 -c 'print(expression)'", loc("python3 -c 'print(式)'"));
        assertEquals("'print(expression)'", loc("'print(式)'"));
        assertEquals("print(expression)", loc("print(式)"));
        assertEquals("mkdir -p -- name && ls -la", loc("mkdir -p -- 名前 && ls -la"));
        assertEquals("cd name", loc("cd 名前"));
        assertEquals("name", loc("名前"));
        assertEquals("find . -iname name", loc("find . -iname 名前"));
    }

    @Test
    public void textWithoutPlaceholders_isUnchanged() {
        assertEquals("ls -la", loc("ls -la"));
        assertEquals("", loc(""));
        assertEquals("echo hello", loc("echo hello"));
    }

    @Test
    public void userTypedValues_areNeverTouched() {
        // shellQuote puts every typed value inside single quotes.
        assertEquals("mkdir -p -- '公式メモ'", loc("mkdir -p -- '公式メモ'"));
        assertEquals("mkdir -p -- '名前リスト'", loc("mkdir -p -- '名前リスト'"));
        assertEquals("mkdir -p -- '名前'", loc("mkdir -p -- '名前'"));
        assertEquals("mkdir -p -- '式'", loc("mkdir -p -- '式'"));
        assertEquals("mkdir -p -- 'a'\\''名前'", loc("mkdir -p -- 'a'\\''名前'"));
        assertEquals("find . -iname '*式*'", loc("find . -iname '*式*'"));
        assertEquals("echo \"名前\"", loc("echo \"名前\""));
        // A resolved calculator command keeps the user's expression.
        assertEquals("python3 -c 'print(1+2)'", loc("python3 -c 'print(1+2)'"));
        assertEquals("python3 -c 'print(式1)'", loc("python3 -c 'print(式1)'"));
    }

    @Test
    public void wordsThatMerelyContainAPlaceholder_areNotTokens() {
        assertEquals("echo 公式", loc("echo 公式"));
        assertEquals("echo 名前リスト", loc("echo 名前リスト"));
        assertEquals("echo 数式メモ", loc("echo 数式メモ"));
        assertEquals("echo 式2", loc("echo 式2"));
        assertEquals("echo a式", loc("echo a式"));
        assertEquals("echo 名前_1", loc("echo 名前_1"));
    }

    @Test
    public void oddInput_doesNotThrow() {
        assertEquals("'", loc("'"));
        assertEquals("\"'", loc("\"'"));
        loc("名前'名前\"名前'\\''式");
        loc("😀 名前 😀");
        loc("​名前​");
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 50000; i++) sb.append("名前 ");
        loc(sb.toString());
    }
}
