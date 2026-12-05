package com.termux.app;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** M3: a non-empty prefix without a usable shell is "broken", not "installed". */
public class TermuxInstallerPrefixTest {

    @Rule
    public TemporaryFolder temp = new TemporaryFolder();

    @Test
    public void prefixWithExecutableShellIsUsable() throws IOException {
        File prefix = temp.newFolder("usr");
        File bin = new File(prefix, "bin");
        assertTrue(bin.mkdirs());
        File sh = new File(bin, "sh");
        assertTrue(sh.createNewFile());
        assertTrue(sh.setExecutable(true));
        assertTrue(TermuxInstaller.isPrefixUsable(prefix));
    }

    @Test
    public void nonEmptyPrefixWithoutShellIsNotUsable() throws IOException {
        File prefix = temp.newFolder("usr");
        File etc = new File(prefix, "etc");
        assertTrue(etc.mkdirs());
        assertTrue(new File(etc, "profile").createNewFile());
        assertFalse(TermuxInstaller.isPrefixUsable(prefix));
    }

    @Test
    public void nonExecutableShellIsNotUsable() throws IOException {
        File prefix = temp.newFolder("usr");
        File bin = new File(prefix, "bin");
        assertTrue(bin.mkdirs());
        File sh = new File(bin, "sh");
        assertTrue(sh.createNewFile());
        assertTrue(sh.setExecutable(false));
        // Running as root would still report it executable; only assert when it is not.
        if (!sh.canExecute()) assertFalse(TermuxInstaller.isPrefixUsable(prefix));
    }

    @Test
    public void outOfSpaceIsRecognisedThroughCauses() {
        assertTrue(TermuxInstaller.isOutOfSpace(new IOException("write failed: ENOSPC (No space left on device)")));
        assertTrue(TermuxInstaller.isOutOfSpace(new RuntimeException("wrapper", new IOException("No space left on device"))));
        assertFalse(TermuxInstaller.isOutOfSpace(new IOException("permission denied")));
        assertFalse(TermuxInstaller.isOutOfSpace(new RuntimeException()));
    }
}
