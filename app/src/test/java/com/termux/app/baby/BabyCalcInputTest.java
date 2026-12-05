package com.termux.app.baby;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * Calculator input hardening (review B, M5): full-width and IME characters are
 * normalized before the safe evaluator sees them, and the evaluator script
 * ends every failure in one plain sentence, never a traceback.
 */
public class BabyCalcInputTest {

    private static String template() {
        return BabyActionCatalog.findById(BabyActionCatalog.ACTION_TRY_PYTHON).commandTemplate;
    }

    @Test
    public void fullWidthDigitsAndOperators_becomeAscii() {
        assertEquals("12*34", BabyActionCatalog.normalizeCalcExpression("１２×３４"));
        assertEquals("12*34", BabyActionCatalog.normalizeCalcExpression("12 × 34".replace(" ", "")));
        assertEquals("12 * 34", BabyActionCatalog.normalizeCalcExpression("12 × 34"));
        assertEquals("10/4", BabyActionCatalog.normalizeCalcExpression("１０÷４"));
        assertEquals("1+2", BabyActionCatalog.normalizeCalcExpression("１＋２"));
        assertEquals("5-3", BabyActionCatalog.normalizeCalcExpression("５－３"));
        assertEquals("5-3", BabyActionCatalog.normalizeCalcExpression("５−３"));
        assertEquals("5-3", BabyActionCatalog.normalizeCalcExpression("５ー３"));
        assertEquals("(1+2)*3", BabyActionCatalog.normalizeCalcExpression("（１＋２）×３"));
        assertEquals("1.5*2", BabyActionCatalog.normalizeCalcExpression("１．５×２"));
        assertEquals("1.5*2", BabyActionCatalog.normalizeCalcExpression("１。５×２"));
        assertEquals("2**3", BabyActionCatalog.normalizeCalcExpression("２＊＊３"));
    }

    @Test
    public void fullWidthSpacesAndInvisibles_areDropped() {
        assertEquals("1 + 2", BabyActionCatalog.normalizeCalcExpression("　１　＋　２　"));
        assertEquals("12", BabyActionCatalog.normalizeCalcExpression("1​2"));
        assertEquals("", BabyActionCatalog.normalizeCalcExpression(null));
        assertEquals("", BabyActionCatalog.normalizeCalcExpression("   "));
    }

    @Test
    public void plainAsciiAndEmoji_passThrough() {
        assertEquals("2**10", BabyActionCatalog.normalizeCalcExpression("2**10"));
        assertEquals("😀", BabyActionCatalog.normalizeCalcExpression("😀"));
    }

    @Test
    public void buildSafeCommand_normalizesTheFormula() {
        String cmd = BabyActionCatalog.buildSafeCommand(template(), "１２×３４");
        assertTrue(cmd, cmd.endsWith(" '12*34'"));
        String display = BabyActionCatalog.buildDisplayCommand(template(), "１２×３４");
        assertEquals("python3 -c 'print(12*34)'", display);
    }

    @Test
    public void buildSafeCommand_blankFormula_isRejected() {
        for (String blank : new String[] {"", "   ", "　", "​"}) {
            try {
                BabyActionCatalog.buildSafeCommand(template(), blank);
                throw new AssertionError("blank formula accepted: " + blank);
            } catch (IllegalArgumentException expected) {
                // fine
            }
        }
    }

    @Test
    public void weirdInput_staysOneQuotedArgument() {
        String[] inputs = {"1+1'; rm -rf ~; echo '", "$(reboot)", "`reboot`", "a\nb", "😀"};
        for (String in : inputs) {
            String cmd = BabyActionCatalog.buildSafeCommand(template(), in);
            String arg = cmd.substring(cmd.lastIndexOf(")' ") + 3);
            assertTrue(arg, arg.startsWith("'") && arg.endsWith("'"));
        }
    }

    @Test
    public void script_neverPrintsATraceback() {
        String script = template();
        assertTrue(script.contains("except ZeroDivisionError"));
        assertTrue(script.contains("except OverflowError"));
        assertTrue(script.contains("except Exception"));
        assertTrue(script.contains("sys.exit(\"Please enter numbers"));
        assertFalse(script.contains("raise ValueError(\"Please"));
        assertFalse("script must not contain a single quote", script.substring(
            script.indexOf('\'') + 1, script.lastIndexOf('\'')).contains("'"));
        assertTrue(script.endsWith("main()' " + BabyActionCatalog.PLACEHOLDER_ARG));
    }

    @Test
    public void curlRecipe_failsOnHttpErrorsAndReportsOffline() {
        BabyAction ip = BabyActionCatalog.findById("recipe_ip");
        assertTrue(ip.commandTemplate.contains("curl -fsS"));
        assertTrue(ip.commandTemplate.contains("--max-time"));
    }
}
