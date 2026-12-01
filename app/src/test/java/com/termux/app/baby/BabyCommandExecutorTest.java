package com.termux.app.baby;

import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.File;
import java.util.concurrent.TimeUnit;

/**
 * The cancel path has to stop grandchildren, not only the shell it started.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class BabyCommandExecutorTest {

    @Test
    public void destroyProcessTree_killsBackgroundChildUsingPidFile() throws Exception {
        File rootPid = File.createTempFile("baby-root", ".pid");
        File childPid = File.createTempFile("baby-child", ".pid");
        Process process = new ProcessBuilder("/bin/sh", "-c",
            "echo $$ > " + rootPid.getAbsolutePath()
                + "; sleep 60 & echo $! > " + childPid.getAbsolutePath()
                + "; wait"
        ).start();
        try {
            int root = -1;
            int child = -1;
            long deadline = System.currentTimeMillis() + 4000;
            while (System.currentTimeMillis() < deadline) {
                root = BabyCommandExecutor.readPidFile(rootPid);
                child = BabyCommandExecutor.readPidFile(childPid);
                if (root > 1 && child > 1
                    && BabyCommandExecutor.collectDescendantPids(root).contains(child)) {
                    break;
                }
                Thread.sleep(50);
            }
            assertTrue("shell pid was not recorded", root > 1);
            assertTrue("sleep child was not recorded", child > 1);
            assertTrue(BabyCommandExecutor.collectDescendantPids(root).contains(child));

            BabyCommandExecutor.destroyProcessTree(process, rootPid);
            process.waitFor(2, TimeUnit.SECONDS);

            Process stillAlive = new ProcessBuilder(
                "kill", "-0", Integer.toString(child)).start();
            assertNotEquals(0, stillAlive.waitFor());
        } finally {
            process.destroyForcibly();
            //noinspection ResultOfMethodCallIgnored
            rootPid.delete();
            //noinspection ResultOfMethodCallIgnored
            childPid.delete();
        }
    }
}
