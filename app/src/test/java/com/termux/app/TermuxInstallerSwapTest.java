package com.termux.app;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Map;
import java.util.TreeMap;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** The repair swap, its rollback and the clean-up of what a dead process left behind. */
public class TermuxInstallerSwapTest {

    @Rule
    public TemporaryFolder temp = new TemporaryFolder();

    private static void write(File file, String text) throws IOException {
        assertTrue(file.getParentFile().isDirectory() || file.getParentFile().mkdirs());
        Files.write(file.toPath(), text.getBytes(StandardCharsets.UTF_8));
    }

    /** Relative path -> content for every file below {@code root}. */
    private static Map<String, String> snapshot(File root) throws IOException {
        Map<String, String> out = new TreeMap<>();
        collect(root, root, out);
        return out;
    }

    private static void collect(File root, File dir, Map<String, String> out) throws IOException {
        File[] children = dir.listFiles();
        if (children == null) return;
        Arrays.sort(children);
        for (File child : children) {
            String rel = root.toPath().relativize(child.toPath()).toString();
            if (child.isDirectory()) {
                out.put(rel + "/", "");
                collect(root, child, out);
            } else {
                out.put(rel, new String(Files.readAllBytes(child.toPath()), StandardCharsets.UTF_8));
            }
        }
    }

    private File brokenPrefix() throws IOException {
        File prefix = new File(temp.getRoot(), "usr");
        write(new File(prefix, "etc/profile"), "export A=1\n");
        write(new File(prefix, "lib/libx.so"), "x");
        return prefix;
    }

    private File stagingWithShell() throws IOException {
        File staging = new File(temp.getRoot(), "usr-staging");
        File sh = new File(staging, "bin/sh");
        write(sh, "#!shell\n");
        assertTrue(sh.setExecutable(true));
        return staging;
    }

    @Test
    public void swapPutsStagingInPlaceAndDeletesTheOldPrefixOnlyAfterwards() throws IOException {
        File prefix = brokenPrefix();
        File staging = stagingWithShell();
        File old = new File(temp.getRoot(), "usr-replaced-old");

        TermuxInstaller.swapStagingIntoPlace(prefix, staging, old);

        assertTrue(new File(prefix, "bin/sh").exists());
        assertFalse("the broken prefix content is gone from $PREFIX", new File(prefix, "etc/profile").exists());
        assertFalse(staging.exists());
        assertFalse("the parked copy is deleted once the new prefix is in place", old.exists());
    }

    @Test
    public void failedSwapRestoresTheOldPrefixByteForByte() throws IOException {
        File prefix = brokenPrefix();
        Map<String, String> before = snapshot(prefix);
        File missingStaging = new File(temp.getRoot(), "usr-staging"); // nothing extracted: the rename fails
        File old = new File(temp.getRoot(), "usr-replaced-old");

        try {
            TermuxInstaller.swapStagingIntoPlace(prefix, missingStaging, old);
            org.junit.Assert.fail("the swap must fail without a staging directory");
        } catch (IOException expected) {
            // rolled back below
        }

        assertEquals("the user's old prefix is untouched", before, snapshot(prefix));
        assertFalse(old.exists());
    }

    @Test
    public void swapClearsALeftoverParkedCopyFirst() throws IOException {
        File prefix = brokenPrefix();
        File staging = stagingWithShell();
        File old = new File(temp.getRoot(), "usr-replaced-old");
        write(new File(old, "stale/file"), "stale");

        TermuxInstaller.swapStagingIntoPlace(prefix, staging, old);

        assertTrue(new File(prefix, "bin/sh").exists());
        assertFalse(old.exists());
    }

    @Test
    public void interruptedSwapWithMissingPrefixRestoresTheParkedCopy() throws IOException {
        File prefix = new File(temp.getRoot(), "usr");
        File old = new File(temp.getRoot(), "usr-replaced-old");
        write(new File(old, "etc/profile"), "mine");

        assertTrue(TermuxInstaller.recoverInterruptedSwap(prefix, old));

        assertEquals("mine", new String(Files.readAllBytes(new File(prefix, "etc/profile").toPath()), StandardCharsets.UTF_8));
        assertFalse(old.exists());
    }

    @Test
    public void interruptedSwapWithEmptyPrefixRestoresTheParkedCopy() throws IOException {
        File prefix = temp.newFolder("usr");
        File old = new File(temp.getRoot(), "usr-replaced-old");
        write(new File(old, "etc/profile"), "mine");

        assertTrue(TermuxInstaller.recoverInterruptedSwap(prefix, old));
        assertTrue(new File(prefix, "etc/profile").exists());
    }

    @Test
    public void recoveryNeverTouchesANonEmptyPrefix() throws IOException {
        File prefix = brokenPrefix();
        Map<String, String> before = snapshot(prefix);
        File old = new File(temp.getRoot(), "usr-replaced-old");
        write(new File(old, "etc/profile"), "parked");

        assertFalse(TermuxInstaller.recoverInterruptedSwap(prefix, old));
        assertEquals(before, snapshot(prefix));
        assertTrue("and the parked copy stays", old.exists());
    }

    @Test
    public void cleanupDeletesStagingAndTheParkedCopyWhenThePrefixIsUsable() throws IOException {
        File prefix = new File(temp.getRoot(), "usr");
        File sh = new File(prefix, "bin/sh");
        write(sh, "#!shell\n");
        assertTrue(sh.setExecutable(true));
        File staging = new File(temp.getRoot(), "usr-staging");
        write(new File(staging, "partial/file"), "partial");
        File old = new File(temp.getRoot(), "usr-replaced-old");
        write(new File(old, "etc/profile"), "old");

        TermuxInstaller.cleanupOrphans(prefix, staging, old);

        assertFalse(staging.exists());
        assertFalse(old.exists());
        assertTrue(TermuxInstaller.isPrefixUsable(prefix));
    }

    @Test
    public void cleanupKeepsTheParkedCopyWhileThePrefixIsNotUsable() throws IOException {
        File prefix = brokenPrefix();
        File staging = new File(temp.getRoot(), "usr-staging");
        write(new File(staging, "partial/file"), "partial");
        File old = new File(temp.getRoot(), "usr-replaced-old");
        write(new File(old, "etc/profile"), "old");

        TermuxInstaller.cleanupOrphans(prefix, staging, old);

        assertFalse("a partial extraction is always only wasted space", staging.exists());
        assertTrue("but the parked copy may be the only good one", old.exists());
    }

    @Test
    public void deleteRecursivelyDoesNotFollowSymlinksOutOfTheTree() throws IOException {
        File outside = temp.newFolder("outside");
        write(new File(outside, "keep.txt"), "keep");
        File tree = temp.newFolder("tree");
        write(new File(tree, "a/b.txt"), "b");
        Files.createSymbolicLink(new File(tree, "link").toPath(), outside.toPath());
        Files.createSymbolicLink(new File(tree, "dangling").toPath(), new File(temp.getRoot(), "nope").toPath());

        TermuxInstaller.deleteRecursively(tree);

        assertFalse(tree.exists());
        assertTrue("the target of a symlink is never deleted", new File(outside, "keep.txt").exists());
    }
}
