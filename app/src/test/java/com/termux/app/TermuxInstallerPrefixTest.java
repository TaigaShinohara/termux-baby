package com.termux.app;

import org.junit.Assume;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** M3: a non-empty prefix without a usable shell is "broken", not "installed". */
public class TermuxInstallerPrefixTest {

    @Rule
    public TemporaryFolder temp = new TemporaryFolder();

    private File prefixWithShell(String name) throws IOException {
        File prefix = temp.newFolder(name);
        File bin = new File(prefix, "bin");
        assertTrue(bin.mkdirs());
        File sh = new File(bin, "sh");
        assertTrue(sh.createNewFile());
        assertTrue(sh.setExecutable(true));
        return prefix;
    }

    @Test
    public void prefixWithExecutableShellIsUsable() throws IOException {
        assertTrue(TermuxInstaller.isPrefixUsable(prefixWithShell("usr")));
    }

    @Test
    public void nonEmptyPrefixWithoutShellIsNotUsable() throws IOException {
        File prefix = temp.newFolder("usr");
        File etc = new File(prefix, "etc");
        assertTrue(etc.mkdirs());
        assertTrue(new File(etc, "profile").createNewFile());
        assertFalse(TermuxInstaller.isPrefixUsable(prefix));
        assertTrue("a non-empty prefix without sh is what the repair offer is about",
            TermuxInstaller.isPrefixBroken(prefix));
    }

    /** Needs a non-root user: root can execute any file, so the premise does not hold there. */
    @Test
    public void nonExecutableShellIsNotUsable() throws IOException {
        File prefix = temp.newFolder("usr");
        File bin = new File(prefix, "bin");
        assertTrue(bin.mkdirs());
        File sh = new File(bin, "sh");
        assertTrue(sh.createNewFile());
        assertTrue(sh.setExecutable(false));
        Assume.assumeFalse("running as root: every file is executable", sh.canExecute());
        assertFalse(TermuxInstaller.isPrefixUsable(prefix));
    }

    /** Same intent as above without depending on permissions, so it also runs as root in CI containers. */
    @Test
    public void missingShellIsNotUsableEvenWhenBinExists() throws IOException {
        File prefix = temp.newFolder("usr");
        assertTrue(new File(prefix, "bin").mkdirs());
        assertTrue(new File(new File(prefix, "bin"), "bash").createNewFile());
        assertFalse(TermuxInstaller.isPrefixUsable(prefix));
        assertTrue(TermuxInstaller.isPrefixBroken(prefix));
    }

    /** The realistic breakage: sh -> dash and dash is gone. */
    @Test
    public void danglingShellSymlinkIsNotUsable() throws IOException {
        File prefix = temp.newFolder("usr");
        File bin = new File(prefix, "bin");
        assertTrue(bin.mkdirs());
        File sh = new File(bin, "sh");
        Files.createSymbolicLink(sh.toPath(), java.nio.file.Paths.get("dash"));
        assertFalse(sh.exists());
        assertFalse(TermuxInstaller.isPrefixUsable(prefix));
        assertTrue(TermuxInstaller.isPrefixBroken(prefix));
    }

    @Test
    public void shellSymlinkToAnExistingExecutableIsUsable() throws IOException {
        File prefix = temp.newFolder("usr");
        File bin = new File(prefix, "bin");
        assertTrue(bin.mkdirs());
        File dash = new File(bin, "dash");
        assertTrue(dash.createNewFile());
        assertTrue(dash.setExecutable(true));
        Files.createSymbolicLink(new File(bin, "sh").toPath(), java.nio.file.Paths.get("dash"));
        assertTrue(TermuxInstaller.isPrefixUsable(prefix));
        assertFalse(TermuxInstaller.isPrefixBroken(prefix));
    }

    @Test
    public void emptyOrAbsentPrefixIsNotBroken() throws IOException {
        assertFalse(TermuxInstaller.isPrefixBroken(temp.newFolder("empty")));
        assertFalse(TermuxInstaller.isPrefixBroken(new File(temp.getRoot(), "absent")));
    }

    @Test
    public void outOfSpaceIsRecognisedThroughCauses() {
        assertTrue(TermuxInstaller.isOutOfSpace(new IOException("write failed: ENOSPC (No space left on device)")));
        assertTrue(TermuxInstaller.isOutOfSpace(new RuntimeException("wrapper", new IOException("No space left on device"))));
        assertFalse(TermuxInstaller.isOutOfSpace(new IOException("permission denied")));
        assertFalse(TermuxInstaller.isOutOfSpace(new RuntimeException()));
    }

    @Test
    public void repairIsBlockedByBackgroundTasksAndBabyRuns() {
        assertEquals(TermuxInstaller.REPAIR_OK, TermuxInstaller.repairBlockReason(0, false));
        assertEquals(TermuxInstaller.REPAIR_BLOCKED_BY_TASKS, TermuxInstaller.repairBlockReason(1, false));
        assertEquals(TermuxInstaller.REPAIR_BLOCKED_BY_TASKS, TermuxInstaller.repairBlockReason(2, true));
        assertEquals(TermuxInstaller.REPAIR_BLOCKED_BY_RUNS, TermuxInstaller.repairBlockReason(0, true));
    }

    @Test
    public void repairNeedsAboutTwiceTheExtractedSize() {
        assertEquals(0L, TermuxInstaller.requiredFreeBytesForRepair(-5L));
        long zip = 30L * 1024L * 1024L;
        long required = TermuxInstaller.requiredFreeBytesForRepair(zip);
        assertTrue("must exceed the extracted size, not just the archive", required >= zip * 3L * 2L);
    }
}
