package com.termux.app.baby;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/** Attaching a picked file to a CLI agent: naming, copying, limits, per-agent path text, cleanup. */
public class BabyAgentAttachmentTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    @Test
    public void sanitizeName_keepsSafeCharsAndRemovesRisky() {
        assertEquals("photo.png", BabyAgentAttachment.sanitizeName("photo.png"));
        assertEquals("my_photo__1_.jpg", BabyAgentAttachment.sanitizeName("my photo (1).jpg"));
        assertEquals("passwd", BabyAgentAttachment.sanitizeName("../../etc/passwd"));
        assertEquals("file", BabyAgentAttachment.sanitizeName(null));
        assertEquals("file", BabyAgentAttachment.sanitizeName(""));
        assertEquals("file", BabyAgentAttachment.sanitizeName("   "));
        assertFalse(BabyAgentAttachment.sanitizeName(".bashrc").startsWith("."));
        assertFalse(BabyAgentAttachment.sanitizeName("a b\n\"c'$.txt").matches(".*[\\s\"'$].*"));
    }

    @Test
    public void sanitizeName_longNamesKeepExtension() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 300; i++) sb.append('a');
        String name = BabyAgentAttachment.sanitizeName(sb + ".png");
        assertTrue(name.length() <= 80);
        assertTrue(name.endsWith(".png"));
    }

    @Test
    public void copyInto_writesFileUnderDirWithUniqueNames() throws Exception {
        File dir = new File(tmp.getRoot(), BabyAgentAttachment.DIR_NAME);
        byte[] data = "hello".getBytes(StandardCharsets.UTF_8);
        File a = BabyAgentAttachment.copyInto(dir, "pic one.png", new ByteArrayInputStream(data), 1000L);
        File b = BabyAgentAttachment.copyInto(dir, "pic one.png", new ByteArrayInputStream(data), 1000L);
        assertEquals(dir, a.getParentFile());
        assertEquals("1000-pic_one.png", a.getName());
        assertFalse(a.equals(b));
        assertEquals("hello", new String(Files.readAllBytes(a.toPath()), StandardCharsets.UTF_8));
        // No leftover partial copies.
        for (File f : dir.listFiles()) assertFalse(f.getName().endsWith(".part"));
    }

    @Test
    public void copyInto_rejectsTooLargeAndLeavesNothing() throws Exception {
        File dir = new File(tmp.getRoot(), BabyAgentAttachment.DIR_NAME);
        InputStream endless = new InputStream() {
            @Override
            public int read() {
                return 1;
            }

            @Override
            public int read(byte[] b, int off, int len) {
                return len;
            }
        };
        try {
            BabyAgentAttachment.copyInto(dir, "big.bin", endless, 1L);
            fail("expected TooLargeException");
        } catch (BabyAgentAttachment.TooLargeException expected) {
            // ok
        }
        assertEquals(0, dir.listFiles().length);
    }

    @Test
    public void copyInto_refusesSymlinkedFolder() throws Exception {
        File real = tmp.newFolder("real");
        File link = new File(tmp.getRoot(), "link");
        try {
            Files.createSymbolicLink(link.toPath(), real.toPath());
        } catch (UnsupportedOperationException | java.io.IOException e) {
            return; // platform cannot make symlinks
        }
        try {
            BabyAgentAttachment.copyInto(link, "a.txt", new ByteArrayInputStream(new byte[]{1}), 1L);
            fail("expected IOException");
        } catch (java.io.IOException expected) {
            assertEquals(0, real.listFiles().length);
        }
    }

    @Test
    public void promptText_perAgentNotation() {
        File f = new File("/data/data/com.termux/files/usr/tmp/baby-attachments/1-a.png");
        assertEquals("@" + f.getAbsolutePath() + " ",
            BabyAgentAttachment.promptText(BabyActionCatalog.AGENT_GEMINI, f));
        assertEquals("@" + f.getAbsolutePath() + " ",
            BabyAgentAttachment.promptText(BabyActionCatalog.AGENT_CLAUDE, f));
        // Not documented for these: plain path, nothing guessed.
        assertEquals(f.getAbsolutePath() + " ",
            BabyAgentAttachment.promptText(BabyActionCatalog.AGENT_OPENCODE, f));
        assertEquals(f.getAbsolutePath() + " ", BabyAgentAttachment.promptText(null, f));
    }

    @Test
    public void agy_getsTheGuestPathBecauseItRunsInsideProot() {
        File f = new File("/data/data/com.termux/files/usr/tmp/baby-attachments/1-a.png");
        assertEquals("/tmp/baby-attachments/1-a.png",
            BabyAgentAttachment.pathForAgent(BabyActionCatalog.AGENT_AGY, f));
        assertEquals("/tmp/baby-attachments/1-a.png ",
            BabyAgentAttachment.promptText(BabyActionCatalog.AGENT_AGY, f));
        // The launch command must share the tmp folder, or that path would not exist.
        assertTrue(BabyActionCatalog.AGY_LAUNCH_COMMAND.contains("--shared-tmp"));
    }

    @Test
    public void agentIdForLaunchCommand_matchesCatalogOnly() {
        for (BabyActionCatalog.AgentSpec a : BabyActionCatalog.getInstallableAgents()) {
            assertEquals(a.id, BabyAgentAttachment.agentIdForLaunchCommand(a.launchCommand));
        }
        assertNull(BabyAgentAttachment.agentIdForLaunchCommand("ls"));
        assertNull(BabyAgentAttachment.agentIdForLaunchCommand(null));
    }

    @Test
    public void cleanOld_removesOnlyOldAttachments() throws Exception {
        File dir = tmp.newFolder(BabyAgentAttachment.DIR_NAME);
        long now = 10L * BabyAgentAttachment.MAX_AGE_MILLIS;
        File old = new File(dir, "old.png");
        File fresh = new File(dir, "fresh.png");
        assertTrue(old.createNewFile() && fresh.createNewFile());
        assertTrue(old.setLastModified(now - BabyAgentAttachment.MAX_AGE_MILLIS - 1000));
        assertTrue(fresh.setLastModified(now - 1000));
        BabyAgentAttachment.cleanOld(dir, now);
        assertFalse(old.exists());
        assertTrue(fresh.exists());
    }
}
