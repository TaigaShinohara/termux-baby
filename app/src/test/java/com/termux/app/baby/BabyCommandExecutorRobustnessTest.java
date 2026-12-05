package com.termux.app.baby;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.termux.R;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

import java.io.File;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Robustness of the execution core: terminal states, graceful stop,
 * non-interactive environment, bounded head+tail output, queued state.
 */
@RunWith(RobolectricTestRunner.class)
public class BabyCommandExecutorRobustnessTest {

    @Rule
    public TemporaryFolder tempFolder = new TemporaryFolder();

    private BabyCommandExecutor executor;

    @Before
    public void setUp() throws Exception {
        File prefix = tempFolder.newFolder("prefix");
        File home = tempFolder.newFolder("home");
        executor = new BabyCommandExecutor(Executors.newCachedThreadPool(), null, prefix, home);
    }

    @After
    public void tearDown() {
        executor.shutdown();
    }

    /** The executor PATH only has $PREFIX/bin; host tools live in /bin on a JVM. */
    private static String p(String command) {
        return "export PATH=\"$PATH:/bin:/usr/bin\"; " + command;
    }

    private BabyCommandExecutor.ExecutionResult run(String command, int timeoutSeconds) {
        return executor.executeBlocking(
            p(command), timeoutSeconds, new BabyCommandExecutor.ExecutionHandle(), null);
    }

    private static void waitForState(BabyRunSession session, BabyRunSession.State expected)
        throws Exception {
        long deadline = System.currentTimeMillis() + 20000;
        while (System.currentTimeMillis() < deadline) {
            if (session.getState() == expected) return;
            Thread.sleep(25);
        }
        throw new AssertionError("expected " + expected + " but was " + session.getState());
    }

    // ---- stdin / environment -------------------------------------------------

    @Test
    public void stdinIsClosed_soReadingCommandsDoNotHang() {
        long start = System.currentTimeMillis();
        BabyCommandExecutor.ExecutionResult result =
            run("read answer; echo got-eof-$?; cat; echo after-cat", 20);
        assertFalse(result.timedOut);
        assertTrue(result.stdout, result.stdout.contains("after-cat"));
        assertTrue("must not wait for the timeout", System.currentTimeMillis() - start < 10000);
    }

    @Test
    public void environment_isNonInteractive() throws Exception {
        BabyCommandExecutor.ExecutionResult result = run(
            "echo fe=$DEBIAN_FRONTEND; echo yes=$npm_config_yes; echo term=$TERM;"
                + " echo conf=$APT_CONFIG; cat \"$APT_CONFIG\"", 20);
        assertTrue(result.stdout, result.stdout.contains("fe=noninteractive"));
        assertTrue(result.stdout, result.stdout.contains("yes=true"));
        assertTrue(result.stdout, result.stdout.contains("term=dumb"));
        assertTrue(result.stdout, result.stdout.contains("--force-confold"));
        assertTrue(result.stdout, result.stdout.contains("--force-confdef"));
    }

    // ---- terminal states -------------------------------------------------------

    @Test
    public void rejectedSubmission_stillDeliversFailedResult() throws Exception {
        ExecutorService dead = Executors.newSingleThreadExecutor();
        dead.shutdown();
        BabyCommandExecutor broken = new BabyCommandExecutor(
            dead, null, tempFolder.newFolder("p2"), tempFolder.newFolder("h2"));
        AtomicReference<BabyCommandExecutor.ExecutionResult> got = new AtomicReference<>();
        CountDownLatch done = new CountDownLatch(1);
        broken.executeAsync("echo hi", 5, new BabyCommandExecutor.Callback() {
            @Override
            public void onOutputChunk(String output) {
            }

            @Override
            public void onComplete(BabyCommandExecutor.ExecutionResult result) {
                got.set(result);
                done.countDown();
            }
        });
        assertTrue(done.await(5, TimeUnit.SECONDS));
        assertFalse(got.get().isSuccess());
        assertEquals(0, broken.getPendingRunCount());
    }

    @Test
    public void rejectedSubmission_sessionEndsFailed() throws Exception {
        ExecutorService dead = Executors.newSingleThreadExecutor();
        dead.shutdown();
        BabyCommandExecutor broken = new BabyCommandExecutor(
            dead, null, tempFolder.newFolder("p3"), tempFolder.newFolder("h3"));
        BabyRunSessionRegistry registry = new BabyRunSessionRegistry();
        BabyRunSession session = registry.create(
            "T", R.drawable.ic_baby_sparkle, "echo hi",
            BabyAction.OutputFormat.GENERIC, 5, null, null);
        session.start(broken);
        waitForState(session, BabyRunSession.State.FAILED);
        assertFalse(session.isRunning());
        assertFalse(registry.hasRunning());
    }

    @Test
    public void timeout_reportsTimedOutQuickly() {
        long start = System.currentTimeMillis();
        BabyCommandExecutor.ExecutionResult result = run("sleep 30", 1);
        assertTrue(result.timedOut);
        assertEquals(124, result.exitCode);
        assertFalse(result.cancelled);
        assertTrue(System.currentTimeMillis() - start < 8000);
    }

    // ---- cancel -------------------------------------------------------------

    @Test
    public void cancel_returnsImmediately_andWorkerStopsGracefully() throws Exception {
        AtomicReference<BabyCommandExecutor.ExecutionResult> got = new AtomicReference<>();
        CountDownLatch done = new CountDownLatch(1);
        BabyCommandExecutor.ExecutionHandle handle = executor.executeAsync(
            p("sleep 60"), 120, new BabyCommandExecutor.Callback() {
                @Override
                public void onOutputChunk(String output) {
                }

                @Override
                public void onComplete(BabyCommandExecutor.ExecutionResult result) {
                    got.set(result);
                    done.countDown();
                }
            });
        Thread.sleep(500);
        long t0 = System.nanoTime();
        handle.cancel();
        handle.cancel(); // double tap is harmless
        long cancelMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - t0);
        assertTrue("cancel() must not block the caller (took " + cancelMs + " ms)", cancelMs < 100);
        assertTrue(done.await(15, TimeUnit.SECONDS));
        assertTrue(got.get().cancelled);
        assertEquals(130, got.get().exitCode);
    }

    @Test
    public void stopProcessTree_escalatesToKillForStubbornProcess() throws Exception {
        File pidFile = File.createTempFile("baby-stubborn", ".pid");
        Process process = new ProcessBuilder("/bin/sh", "-c",
            "trap '' INT TERM; echo $$ > " + pidFile.getAbsolutePath()
                + "; while :; do sleep 1; done").start();
        try {
            long deadline = System.currentTimeMillis() + 4000;
            while (BabyCommandExecutor.readPidFile(pidFile) <= 1
                && System.currentTimeMillis() < deadline) {
                Thread.sleep(25);
            }
            long start = System.currentTimeMillis();
            BabyCommandExecutor.stopProcessTree(process, pidFile, 1000);
            long took = System.currentTimeMillis() - start;
            assertFalse("stubborn process must be gone", BabyCommandExecutor.isProcessRunning(process));
            assertTrue("grace period respected (" + took + " ms)", took < 6000);
        } finally {
            process.destroy();
            //noinspection ResultOfMethodCallIgnored
            pidFile.delete();
        }
    }

    @Test
    public void stopProcessTree_cooperativeProcessExitsOnFirstSignal() throws Exception {
        Process process = new ProcessBuilder("/bin/sh", "-c", p("sleep 60")).start();
        try {
            Thread.sleep(300);
            long start = System.currentTimeMillis();
            BabyCommandExecutor.stopProcessTree(process, null, 8000);
            assertFalse(BabyCommandExecutor.isProcessRunning(process));
            assertTrue("SIGINT should end it well before the grace period",
                System.currentTimeMillis() - start < 3000);
        } finally {
            process.destroy();
        }
    }

    // ---- queued state ----------------------------------------------------------

    @Test
    public void secondRun_isQueuedUntilTheFirstFinishes() throws Exception {
        BabyRunSessionRegistry registry = new BabyRunSessionRegistry();
        BabyRunSession first = registry.create(
            "First", R.drawable.ic_baby_sparkle, p("sleep 2; echo one"),
            BabyAction.OutputFormat.GENERIC, 30, null, null);
        BabyRunSession second = registry.create(
            "Second", R.drawable.ic_baby_sparkle, "echo two",
            BabyAction.OutputFormat.GENERIC, 30, null, null);
        first.start(executor);
        waitForState(first, BabyRunSession.State.RUNNING);
        second.start(executor);

        assertEquals(BabyRunSession.State.QUEUED, second.getState());
        assertTrue(second.isRunning());
        assertEquals("First", second.getWaitingForTitle());
        assertNull(first.getWaitingForTitle());

        waitForState(second, BabyRunSession.State.SUCCESS);
        assertEquals(BabyRunSession.State.SUCCESS, first.getState());
        assertNull(second.getWaitingForTitle());
    }

    @Test
    public void cancelWhileQueued_endsCancelledWithoutRunning() throws Exception {
        BabyRunSessionRegistry registry = new BabyRunSessionRegistry();
        BabyRunSession first = registry.create(
            "First", R.drawable.ic_baby_sparkle, p("sleep 3"),
            BabyAction.OutputFormat.GENERIC, 30, null, null);
        BabyRunSession second = registry.create(
            "Second", R.drawable.ic_baby_sparkle, "echo should-not-run",
            BabyAction.OutputFormat.GENERIC, 30, null, null);
        first.start(executor);
        waitForState(first, BabyRunSession.State.RUNNING);
        second.start(executor);
        second.cancel();
        assertEquals(BabyRunSession.State.STOPPING, second.getState());
        waitForState(second, BabyRunSession.State.CANCELLED);
        assertEquals("", second.getResult().stdout);
        first.cancel();
        waitForState(first, BabyRunSession.State.CANCELLED);
    }

    @Test
    public void cancelBeforeStart_isAppliedAtStart() throws Exception {
        BabyRunSessionRegistry registry = new BabyRunSessionRegistry();
        BabyRunSession session = registry.create(
            "S", R.drawable.ic_baby_sparkle, "echo nope",
            BabyAction.OutputFormat.GENERIC, 30, null, null);
        session.cancel();
        session.start(executor);
        waitForState(session, BabyRunSession.State.CANCELLED);
    }

    // ---- bounded output --------------------------------------------------------

    @Test
    public void longOutput_keepsTheFinalErrorLine() {
        BabyCommandExecutor.ExecutionResult result = run(
            "i=0; while [ $i -lt 6000 ]; do echo \"Get:$i http://mirror/pool/x_$i.deb 12 kB\"; "
                + "i=$((i+1)); done; echo 'E: Failed to fetch http://mirror/x  Connection timed out'; exit 100",
            60);
        assertEquals(100, result.exitCode);
        assertTrue(result.stdout.startsWith("Get:0 "));
        assertTrue(result.stdout, result.stdout.contains("lines omitted"));
        assertTrue(result.stdout.trim().endsWith("Connection timed out"));
        assertTrue(result.stdout.length() < 80 * 1024);
        assertEquals(BabyErrorTranslator.ErrorCategory.NETWORK_UNREACHABLE,
            BabyErrorTranslator.classify(result).category);
    }

    @Test
    public void outputBuffer_collapsesProgressAndKeepsHeadAndTail() {
        BabyOutputBuffer buffer = new BabyOutputBuffer(20, 40);
        buffer.append("10%\r20%\r100%\nnext\r\nline3\n");
        assertEquals("100%\nnext\nline3\n", buffer.toString());

        BabyOutputBuffer small = new BabyOutputBuffer(20, 30);
        for (int i = 0; i < 50; i++) small.append("line number " + i + "\n");
        String text = small.toString();
        assertTrue(text.startsWith("line number 0\n"));
        assertTrue(text.contains("lines omitted"));
        assertTrue(text.endsWith("line number 49\n"));
        assertTrue(small.getOmittedLines() > 40);
    }

    @Test
    public void ansiFilter_handlesSequencesSplitAcrossReads() {
        BabyAnsiStreamFilter filter = new BabyAnsiStreamFilter();
        char[] a = "red \u001b[3".toCharArray();
        char[] b = "1mtext\u001b[0m \u001b]0;title\u0007done\u0007".toCharArray();
        String out = filter.filter(a, 0, a.length) + filter.filter(b, 0, b.length);
        assertEquals("red text done", out);
    }

    // ---- translator / formatter ----------------------------------------------

    @Test
    public void translator_newCategories() {
        assertEquals(BabyErrorTranslator.ErrorCategory.DPKG_INTERRUPTED,
            BabyErrorTranslator.classify(100, "",
                "E: dpkg was interrupted, you must manually run 'dpkg --configure -a' to correct the problem.",
                false, false).category);
        BabyErrorTranslator.TranslatedError interrupted = BabyErrorTranslator.classify(
            100, "", "E: dpkg was interrupted", false, false);
        assertTrue(interrupted.hasRepairAction());
        assertEquals(BabyInterruptedRunStore.REPAIR_COMMAND, interrupted.repairCommand);

        assertEquals(BabyErrorTranslator.ErrorCategory.LOCK_HELD,
            BabyErrorTranslator.classify(100, "",
                "E: Could not get lock /data/data/com.termux/files/usr/var/lib/dpkg/lock-frontend",
                false, false).category);
        assertEquals(BabyErrorTranslator.ErrorCategory.LOCK_HELD,
            BabyErrorTranslator.classify(100, "",
                "E: Unable to acquire the dpkg frontend lock, is another process using it?",
                false, false).category);
        assertEquals(BabyErrorTranslator.ErrorCategory.STORAGE_FULL,
            BabyErrorTranslator.classify(1, "", "tar: write error: No space left on device",
                false, false).category);
        assertEquals(BabyErrorTranslator.ErrorCategory.KILLED_BY_SYSTEM,
            BabyErrorTranslator.classify(137, "", "", false, false).category);
        assertEquals(BabyErrorTranslator.ErrorCategory.KILLED_BY_SYSTEM,
            BabyErrorTranslator.classify(143, "", "Terminated", false, false).category);
        assertEquals(BabyErrorTranslator.ErrorCategory.PACKAGE_NOT_FOUND,
            BabyErrorTranslator.classify(100, "", "E: Unable to locate package foobar",
                false, false).category);
        // Our own stop and timeout keep their meaning even with a signal exit code.
        assertEquals(BabyErrorTranslator.ErrorCategory.CANCELLED,
            BabyErrorTranslator.classify(137, "", "", false, true).category);
        assertEquals(BabyErrorTranslator.ErrorCategory.TIMEOUT,
            BabyErrorTranslator.classify(137, "", "", true, false).category);
    }

    @Test
    public void failurePreview_prefersErrorLinesAndDropsAptWarning() {
        String stderr = "WARNING: apt does not have a stable CLI interface. Use with caution in scripts.\n"
            + "Reading package lists...\n"
            + "Err:1 http://mirror stable InRelease\n"
            + "E: Failed to fetch http://mirror/pool/x.deb\n"
            + "E: Unable to fetch some archives\n";
        BabyOutputFormatter.ParsedSummary summary = BabyOutputFormatter.parse(
            BabyAction.OutputFormat.INSTALL, "", stderr, 100);
        assertNotNull(summary.previewText);
        assertFalse(summary.previewText, summary.previewText.contains("WARNING"));
        assertTrue(summary.previewText, summary.previewText.contains("Unable to fetch some archives"));
    }

    // ---- interrupted-run marker ------------------------------------------------

    @Test
    public void interruptedRunStore_flow() throws Exception {
        android.content.Context context =
            org.robolectric.RuntimeEnvironment.getApplication();
        BabyInterruptedRunStore.clearRepair(context);
        BabyRunSessionRegistry registry = new BabyRunSessionRegistry();

        // A killed install leaves a repair offer.
        BabyRunSession installing = registry.create(
            "Install", R.drawable.ic_baby_sparkle, "pkg install -y python",
            BabyAction.OutputFormat.INSTALL, 60, null, "install_python");
        assertTrue(BabyInterruptedRunStore.isPackageCommand(installing.command));
        BabyInterruptedRunStore.begin(context, installing);
        installing.start(executor);
        // Stand-in for a missing pkg: the shell fails fast, which is a plain failure.
        waitForState(installing, BabyRunSession.State.FAILED);
        BabyInterruptedRunStore.end(context, installing, false);
        assertNull("plain failure must not offer repair", BabyInterruptedRunStore.getPendingRepair(context));

        BabyRunSession stopped = registry.create(
            "Install", R.drawable.ic_baby_sparkle, p("pkg() { sleep 30; }; pkg install"),
            BabyAction.OutputFormat.INSTALL, 60, null, "install_python");
        BabyInterruptedRunStore.begin(context, stopped);
        stopped.start(executor);
        Thread.sleep(300);
        stopped.cancel();
        waitForState(stopped, BabyRunSession.State.CANCELLED);
        BabyInterruptedRunStore.end(context, stopped, false);
        BabyInterruptedRunStore.RepairInfo info = BabyInterruptedRunStore.getPendingRepair(context);
        assertNotNull(info);
        assertEquals(BabyInterruptedRunStore.Reason.CANCELLED, info.reason);

        // A later successful package run clears it.
        BabyRunSession ok = registry.create(
            "Install", R.drawable.ic_baby_sparkle, "pkg() { :; }; pkg install",
            BabyAction.OutputFormat.INSTALL, 60, null, "install_python");
        ok.start(executor);
        waitForState(ok, BabyRunSession.State.SUCCESS);
        BabyInterruptedRunStore.end(context, ok, false);
        assertNull(BabyInterruptedRunStore.getPendingRepair(context));

        // A marker left behind by a dead process becomes a repair offer.
        BabyInterruptedRunStore.begin(context, ok);
        BabyInterruptedRunStore.recoverAfterProcessDeath(context);
        info = BabyInterruptedRunStore.getPendingRepair(context);
        assertNotNull(info);
        assertEquals(BabyInterruptedRunStore.Reason.PROCESS_DIED, info.reason);
        BabyInterruptedRunStore.clearRepair(context);
        assertNull(BabyInterruptedRunStore.getPendingRepair(context));
    }

    @Test
    public void packageCommandDetection() {
        assertTrue(BabyInterruptedRunStore.isPackageCommand("pkg install -y git"));
        // Round 4: npm / pip / yarn do not touch the dpkg database. They are long-running
        // (long timeout) but not "package commands" (no stop warning, no Repair).
        assertFalse(BabyInterruptedRunStore.isPackageCommand("npm install -g foo"));
        assertTrue(BabyInterruptedRunStore.isLongRunningCommand("npm install -g foo"));
        assertTrue(BabyInterruptedRunStore.isPackageCommand("cd x && apt-get -y upgrade"));
        assertFalse(BabyInterruptedRunStore.isPackageCommand("ls -la"));
        assertFalse(BabyInterruptedRunStore.isPackageCommand("echo mypkgname"));
        // L-6: only the command word counts, not any mention.
        assertFalse(BabyInterruptedRunStore.isPackageCommand("cat apt.txt"));
        assertFalse(BabyInterruptedRunStore.isPackageCommand("ls ~/pkg"));
        assertFalse(BabyInterruptedRunStore.isPackageCommand("echo npm"));
        assertFalse(BabyInterruptedRunStore.isPackageCommand("mkdir -p -- 'pip'"));
        assertTrue(BabyInterruptedRunStore.isPackageCommand("sudo -E pkg update"));
        assertTrue(BabyInterruptedRunStore.isPackageCommand("FOO=1 apt-get -y install x"));
        assertTrue(BabyInterruptedRunStore.isPackageCommand("yes | pkg install -y x"));
        assertTrue(BabyInterruptedRunStore.isPackageCommand("\"$PREFIX/bin/pkg\" install x"));
        assertFalse(BabyInterruptedRunStore.isPackageCommand("python3 -m pip install x"));
        assertTrue(BabyInterruptedRunStore.isLongRunningCommand("python3 -m pip install x"));
        assertTrue(BabyInterruptedRunStore.isPackageCommand(
            "command -v node >/dev/null 2>&1 || pkg install -y nodejs-lts"));
        assertTrue(BabyInterruptedRunStore.isPackageCommand(BabyInterruptedRunStore.REPAIR_COMMAND));
    }

    // ---- registry --------------------------------------------------------------

    @Test
    public void registry_capsUnseenFinishedSessions() throws Exception {
        BabyRunSessionRegistry registry = new BabyRunSessionRegistry();
        int total = BabyRunSessionRegistry.MAX_UNSEEN_FINISHED_RETAINED + 4;
        BabyRunSession last = null;
        for (int i = 0; i < total; i++) {
            BabyRunSession s = registry.create(
                "S" + i, R.drawable.ic_baby_sparkle, "true",
                BabyAction.OutputFormat.GENERIC, 30, null, null);
            s.start(executor);
            waitForState(s, BabyRunSession.State.SUCCESS);
            last = s;
        }
        registry.pruneSeenFinished();
        assertTrue(registry.getSessions().size() <= BabyRunSessionRegistry.MAX_UNSEEN_FINISHED_RETAINED);
        assertTrue("newest result is kept", registry.getSessions().contains(last));
    }

    // ---- shell defaults ----------------------------------------------------------

    @Test
    public void shellDefaults_doNotRecreateAFileTheUserDeleted() throws Exception {
        File home = tempFolder.newFolder("defaults-home");
        assertTrue(BabyShellDefaults.ensureDefaultShellFiles(home));
        File bashrc = new File(home, ".bashrc");
        assertTrue(bashrc.isFile());
        assertTrue(bashrc.delete());
        BabyShellDefaults.ensureDefaultShellFiles(home);
        assertFalse("user opted out by deleting it", bashrc.exists());
    }
}
