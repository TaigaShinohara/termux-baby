package com.termux.app.baby;

import org.junit.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class BabyActionCatalogTest {

    @Test
    public void shellQuote_handlesEmptyNullAndPlainStrings() {
        assertEquals("''", BabyActionCatalog.shellQuote(null));
        assertEquals("''", BabyActionCatalog.shellQuote(""));
        assertEquals("'notes'", BabyActionCatalog.shellQuote("notes"));
        assertEquals("'my folder'", BabyActionCatalog.shellQuote("my folder"));
    }

    @Test
    public void shellQuote_escapesSingleQuotesAndMetacharacters() {
        assertEquals("'it'\\''s'", BabyActionCatalog.shellQuote("it's"));
        assertEquals("'; rm -rf /'", BabyActionCatalog.shellQuote("; rm -rf /"));
        assertEquals("'$(whoami) `id`'", BabyActionCatalog.shellQuote("$(whoami) `id`"));
    }

    @Test
    public void buildSafeCommand_passesThroughTemplateWithoutPlaceholder() {
        assertEquals("pwd", BabyActionCatalog.buildSafeCommand("pwd", null));
        assertEquals("ls -la", BabyActionCatalog.buildSafeCommand("ls -la", "ignored"));
    }

    @Test
    public void buildSafeCommand_quotesArgAndGlobPlaceholders() {
        String mkdirCmd = BabyActionCatalog.buildSafeCommand(
            "mkdir -p -- " + BabyActionCatalog.PLACEHOLDER_ARG,
            "  my photos; rm -rf /  "
        );
        assertEquals("mkdir -p -- 'my photos; rm -rf /'", mkdirCmd);

        String findCmd = BabyActionCatalog.buildSafeCommand(
            "find . -iname " + BabyActionCatalog.PLACEHOLDER_GLOB_ARG,
            "note'1"
        );
        assertEquals("find . -iname '*note'\\''1*'", findCmd);
    }

    @Test
    public void buildSafeCommand_rejectsBlankRequiredInput() {
        try {
            BabyActionCatalog.buildSafeCommand("mkdir -p -- " + BabyActionCatalog.PLACEHOLDER_ARG, "   ");
            fail("Expected IllegalArgumentException for blank argument");
        } catch (IllegalArgumentException expected) {
            // expected
        }

        try {
            BabyActionCatalog.buildSafeCommand("find . -iname " + BabyActionCatalog.PLACEHOLDER_GLOB_ARG, null);
            fail("Expected IllegalArgumentException for null argument");
        } catch (IllegalArgumentException expected) {
            // expected
        }
    }

    @Test
    public void buildPackageInstallCommand_acceptsValidAndRejectsUnsafeNames() {
        assertEquals("pkg install -y python", BabyActionCatalog.buildPackageInstallCommand("python"));
        assertEquals("pkg install -y g++", BabyActionCatalog.buildPackageInstallCommand(" g++ "));
        assertEquals("pkg install -y python_3.11", BabyActionCatalog.buildPackageInstallCommand("python_3.11"));

        String[] invalid = {"", "   ", "python; rm -rf /", "-y", "../etc", "foo bar", "pkg$(id)"};
        for (String name : invalid) {
            try {
                BabyActionCatalog.buildPackageInstallCommand(name);
                fail("Expected IllegalArgumentException for: " + name);
            } catch (IllegalArgumentException expected) {
                // expected
            }
        }
    }

    @Test
    public void isSafeForAutoRun_allowsSafeAndBlocksDestructiveCommands() {
        assertTrue(BabyActionCatalog.isSafeForAutoRun("ls -la --color=never"));
        assertTrue(BabyActionCatalog.isSafeForAutoRun("ping -c 3 -W 4 1.1.1.1"));
        assertTrue(BabyActionCatalog.isSafeForAutoRun("pkg install -y python"));

        assertFalse(BabyActionCatalog.isSafeForAutoRun(null));
        assertFalse(BabyActionCatalog.isSafeForAutoRun("   "));
        assertFalse(BabyActionCatalog.isSafeForAutoRun("rm -rf /data"));
        assertFalse(BabyActionCatalog.isSafeForAutoRun("RM -FR ~"));
        assertFalse(BabyActionCatalog.isSafeForAutoRun("mkfs.ext4 /dev/sda"));
        assertFalse(BabyActionCatalog.isSafeForAutoRun("dd if=/dev/zero of=test"));
        assertFalse(BabyActionCatalog.isSafeForAutoRun(":(){ :|:& };:"));
    }

    @Test
    public void isSafeForAutoRun_blocksSplitSpellingsToo() {
        // Split flags and long options must not slip past the guard.
        assertFalse(BabyActionCatalog.isSafeForAutoRun("rm -r -f ~/docs"));
        assertFalse(BabyActionCatalog.isSafeForAutoRun("rm --recursive --force ~/docs"));
        assertFalse(BabyActionCatalog.isSafeForAutoRun("rm -f one.log"));
        assertFalse(BabyActionCatalog.isSafeForAutoRun("shutdown now"));
        assertFalse(BabyActionCatalog.isSafeForAutoRun("reboot"));
        assertTrue(BabyActionCatalog.isSafeForAutoRun("git --version"));
    }

    @Test
    public void assessDanger_anyRemoveIsDangerous() {
        // Even a plain single-file remove is destructive: it asks first.
        java.util.List<String> defaults = BabyActionCatalog.defaultDangerPatterns();
        assertEquals("rm", BabyActionCatalog.assessDanger("rm one.log", defaults));
        assertEquals("rm", BabyActionCatalog.assessDanger("ls -la && rm one.log", defaults));
        assertEquals("pkg uninstall",
            BabyActionCatalog.assessDanger("pkg uninstall python", defaults));
        assertEquals("-delete",
            BabyActionCatalog.assessDanger("find . -delete", defaults));
        assertNull(BabyActionCatalog.assessDanger("ls -la", defaults));
        assertNull(BabyActionCatalog.assessDanger("pkg install -y python", defaults));
    }

    @Test
    public void assessDanger_catchesHiddenSpellings() {
        // Command substitution, backticks and path prefixes must not hide
        // a dangerous word from the check.
        java.util.List<String> defaults = BabyActionCatalog.defaultDangerPatterns();
        assertEquals("rm", BabyActionCatalog.assessDanger("echo $(rm -rf ~/notes)", defaults));
        assertEquals("rm", BabyActionCatalog.assessDanger("echo `rm -rf ~/notes`", defaults));
        assertEquals("rm", BabyActionCatalog.assessDanger("$PREFIX/bin/rm -rf ~/notes", defaults));
        assertEquals("rm", BabyActionCatalog.assessDanger("/bin/rm one.log", defaults));
    }

    @Test
    public void assessDanger_redirectsOverwrite() {
        java.util.List<String> defaults = BabyActionCatalog.defaultDangerPatterns();
        assertNotNull(BabyActionCatalog.assessDanger("echo hi > ~/.bashrc", defaults));
        assertNotNull(BabyActionCatalog.assessDanger("echo hi >$PREFIX/etc/x", defaults));
        assertNotNull(BabyActionCatalog.assessDanger("cat a >> ~/.bashrc", defaults));
        // Ordinary files in the home folder are not a warning.
        assertNull(BabyActionCatalog.assessDanger("echo hi > out.txt", defaults));
        assertNull(BabyActionCatalog.assessDanger("echo hi >> log.txt", defaults));
        assertNotNull(BabyActionCatalog.assessDanger("dd if=x of=/dev/sda", defaults));
        // /dev/null is the one harmless sink.
        assertNull(BabyActionCatalog.assessDanger("make 2> /dev/null", defaults));
        assertNull(BabyActionCatalog.assessDanger("cmd > /dev/null 2>&1", defaults));
    }

    @Test
    public void assessDanger_fdRedirectAndVariableIndirection() {
        java.util.List<String> defaults = BabyActionCatalog.defaultDangerPatterns();
        assertNotNull(BabyActionCatalog.assessDanger("echo hi 2>.file", defaults));
        assertNotNull(BabyActionCatalog.assessDanger("echo hi 2>>~/.file", defaults));
        assertNotNull(BabyActionCatalog.assessDanger("echo hi 2> .file", defaults));
        assertNull(BabyActionCatalog.assessDanger("echo hi 2> file", defaults));
        assertNull(BabyActionCatalog.assessDanger("make 2>/dev/null", defaults));
        assertEquals("rm", BabyActionCatalog.assessDanger("x=rm; $x -rf ~", defaults));
        assertEquals("rm", BabyActionCatalog.assessDanger("x=/bin/rm; ${x} one.log", defaults));
        assertEquals("rm", BabyActionCatalog.assessDanger("x='rm'; $x one.log", defaults));
        // Round 7 (strict policy, rule 1): a variable in command position asks.
        assertNotNull(BabyActionCatalog.assessDanger("x=ls; $x", defaults));
        assertNotNull(BabyActionCatalog.assessDanger("x=rm; x=ls; $x", defaults));
        assertNull(BabyActionCatalog.assessDanger("echo $PREFIX", defaults));
        // Round 7 (strict policy, rule 2): case asks.
        assertNotNull(BabyActionCatalog.assessDanger(
            "case \"$(uname -m)\" in aarch64) ;; esac", defaults));
        assertNotNull(BabyActionCatalog.assessDanger(
            "echo hi 2>.file", java.util.Collections.emptyList()));
        // Round 7 (strict policy, rule 1): asks even with an empty word list.
        assertNotNull(BabyActionCatalog.assessDanger(
            "x=rm; $x", java.util.Collections.emptyList()));
    }

    @Test
    public void pythonCalculator_asksToInstallBeforeTheFormula() {
        BabyAction calc = BabyActionCatalog.findById(BabyActionCatalog.ACTION_TRY_PYTHON);
        assertNotNull(calc);
        assertTrue(BabyActionCatalog.needsPythonInstallFirst(calc, false));
        assertFalse(BabyActionCatalog.needsPythonInstallFirst(calc, true));
        BabyAction files = BabyActionCatalog.findById(BabyActionCatalog.ACTION_SEE_FILES);
        assertFalse(BabyActionCatalog.needsPythonInstallFirst(files, false));
    }

    @Test
    public void installTimeout_isLongEnoughForFirstPackageInstall() {
        assertEquals(1800, BabyCommandExecutor.INSTALL_TIMEOUT_SECONDS);
        assertEquals(
            BabyCommandExecutor.AGENT_INSTALL_TIMEOUT_SECONDS,
            BabyCommandExecutor.INSTALL_TIMEOUT_SECONDS
        );
    }

    @Test
    public void assessDanger_userPatternsAreHonored() {
        java.util.List<String> custom = java.util.Arrays.asList("deploy", "git push");
        assertEquals("deploy", BabyActionCatalog.assessDanger("bash deploy.sh", custom));
        assertEquals("git push", BabyActionCatalog.assessDanger("git push origin main", custom));
        assertNull(BabyActionCatalog.assessDanger("git status", custom));
        // An empty user list leaves only the structural checks.
        assertNull(BabyActionCatalog.assessDanger(
            "rm one.log", java.util.Collections.emptyList()));
        assertNotNull(BabyActionCatalog.assessDanger(
            "echo hi > ~/.bashrc", java.util.Collections.emptyList()));
    }

    @Test
    public void homeActions_hasSixUniqueValidSafeCards() {
        List<BabyAction> actions = BabyActionCatalog.getHomeActions();
        assertEquals(6, actions.size());

        Set<String> ids = new HashSet<>();
        for (BabyAction action : actions) {
            assertNotNull(action.id);
            assertTrue("Duplicate home action id: " + action.id, ids.add(action.id));
            assertTrue(action.titleResId != 0);
            assertTrue(action.subtitleResId != 0);
            assertTrue(action.iconResId != 0);
            if (action.commandTemplate != null) {
                assertTrue("Unsafe home command: " + action.id, BabyActionCatalog.isSafeForAutoRun(action.commandTemplate));
            }
        }

        assertTrue(ids.contains(BabyActionCatalog.ACTION_SEE_FILES));
        assertTrue(ids.contains(BabyActionCatalog.ACTION_INSTALL_TOOLS));
        assertTrue(ids.contains(BabyActionCatalog.ACTION_CHECK_NETWORK));
        assertTrue(ids.contains(BabyActionCatalog.ACTION_QUICK_NOTE));
        assertTrue(ids.contains(BabyActionCatalog.ACTION_DEVICE_INFO));
        assertTrue(ids.contains(BabyActionCatalog.ACTION_TRY_PYTHON));
    }

    @Test
    public void helperRecipes_andInstallableTools_areValidAndSafe() {
        List<BabyAction> recipes = BabyActionCatalog.getHelperRecipes();
        assertFalse(recipes.isEmpty());

        Set<String> ids = new HashSet<>();
        for (BabyAction recipe : recipes) {
            assertTrue("Duplicate recipe id: " + recipe.id, ids.add(recipe.id));
            assertNotNull(recipe.commandTemplate);
            assertTrue("Unsafe recipe command: " + recipe.id, BabyActionCatalog.isSafeForAutoRun(recipe.commandTemplate));

            if (recipe.requiresUserInput()) {
                assertTrue(recipe.inputLabelResId != 0);
                assertTrue(recipe.inputHintResId != 0);
                String built = BabyActionCatalog.buildSafeCommand(recipe.commandTemplate, "test");
                assertFalse(built.contains(BabyActionCatalog.PLACEHOLDER_ARG));
                assertFalse(built.contains(BabyActionCatalog.PLACEHOLDER_GLOB_ARG));
            }

            String preview = BabyActionCatalog.getDisplayCommandPreview(recipe);
            assertFalse(preview.isEmpty());
            assertFalse(preview.contains(BabyActionCatalog.PLACEHOLDER_ARG));
            assertFalse(preview.contains(BabyActionCatalog.PLACEHOLDER_GLOB_ARG));
        }

        List<BabyActionCatalog.ToolSpec> tools = BabyActionCatalog.getInstallableTools();
        assertEquals(4, tools.size());
        for (BabyActionCatalog.ToolSpec tool : tools) {
            assertTrue(tool.buildInstallCommand().startsWith("pkg install -y "));
        }
    }
}
