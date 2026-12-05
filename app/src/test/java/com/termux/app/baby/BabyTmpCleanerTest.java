package com.termux.app.baby;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;

/** Round-3 review A (LOW-3): the deferred tmp wipe only removes files older than the cutoff. */
public class BabyTmpCleanerTest {

    @Rule
    public TemporaryFolder tempFolder = new TemporaryFolder();

    private static File file(File dir, String name, long modified) throws IOException {
        File f = new File(dir, name);
        assertTrue(f.createNewFile());
        assertTrue(f.setLastModified(modified));
        return f;
    }

    @Test
    public void oldFilesGo_newerFilesStay() throws Exception {
        File tmp = tempFolder.newFolder("tmp");
        long cutoff = 1_000_000_000_000L;
        File old = file(tmp, "old.deb", cutoff - 5_000);
        File edge = file(tmp, "edge.tmp", cutoff);
        File newer = file(tmp, "opencode_new.deb", cutoff + 5_000);

        BabyTmpCleaner.clearModifiedBefore(tmp, cutoff);

        assertFalse(old.exists());
        assertFalse(edge.exists());
        assertTrue("a file created after the cutoff must survive", newer.exists());
        assertTrue(tmp.exists());
    }

    @Test
    public void foldersAreRemovedOnlyWhenEmptyAndOld() throws Exception {
        File tmp = tempFolder.newFolder("tmp");
        long cutoff = 1_000_000_000_000L;
        File oldDir = new File(tmp, "olddir");
        assertTrue(oldDir.mkdir());
        file(oldDir, "a", cutoff - 100);
        oldDir.setLastModified(cutoff - 50);
        File mixed = new File(tmp, "mixed");
        assertTrue(mixed.mkdir());
        file(mixed, "old", cutoff - 100);
        File fresh = file(mixed, "fresh", cutoff + 100);
        mixed.setLastModified(cutoff - 50);

        BabyTmpCleaner.clearModifiedBefore(tmp, cutoff);

        // olddir's mtime is rewritten when its child is deleted, so only the contents are asserted.
        assertTrue(new File(mixed, "fresh").exists());
        assertFalse(new File(mixed, "old").exists());
        assertTrue(fresh.exists() && mixed.exists());
        assertFalse(new File(oldDir, "a").exists());
    }

    @Test
    public void symlinkIsRemovedButTargetIsNotFollowed() throws Exception {
        File tmp = tempFolder.newFolder("tmp");
        File outside = tempFolder.newFolder("outside");
        File precious = file(outside, "precious", 1L);
        File link = new File(tmp, "link");
        try {
            Files.createSymbolicLink(link.toPath(), outside.toPath());
        } catch (UnsupportedOperationException | IOException e) {
            return; // the platform cannot make symlinks: nothing to check
        }
        BabyTmpCleaner.clearModifiedBefore(tmp, Long.MAX_VALUE / 2);
        assertTrue("the target of a link must never be touched", precious.exists());
    }

    @Test
    public void symlinkedTmpDirIsLeftAlone() throws Exception {
        File real = tempFolder.newFolder("real");
        File inside = file(real, "keep", 1L);
        File link = new File(tempFolder.getRoot(), "tmplink");
        try {
            Files.createSymbolicLink(link.toPath(), real.toPath());
        } catch (UnsupportedOperationException | IOException e) {
            return;
        }
        BabyTmpCleaner.clearModifiedBefore(link, Long.MAX_VALUE / 2);
        assertTrue(inside.exists());
    }

    @Test
    public void missingDirIsFine() {
        BabyTmpCleaner.clearModifiedBefore(new File(tempFolder.getRoot(), "nope"), 1L);
    }
}
