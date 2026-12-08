package com.termux.app.baby;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;

import com.termux.R;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Round-2 hardening of the execution core (A M-1..M-6, L-1..L-6, C MEDIUM-6).
 * Runs real child processes with the host's /bin/sh, like the other executor tests.
 */
@RunWith(RobolectricTestRunner.class)
public class BabyExecCoreRound2Test {

    @Rule
    public TemporaryFolder tempFolder = new TemporaryFolder();

    private File prefix;
    private BabyCommandExecutor executor;

    @Before
    public void setUp() throws Exception {
        prefix = tempFolder.newFolder("prefix");
        File home = tempFolder.newFolder("home");
        // Null main handler: callbacks run inline on the worker thread.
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

    private static int waitForPid(File file) throws Exception {
        long deadline = System.currentTimeMillis() + 8000;
        while (System.currentTimeMillis() < deadline) {
            int pid = BabyCommandExecutor.readPidFile(file);
            if (pid > 1) return pid;
            Thread.sleep(25);
        }
        throw new AssertionError("pid was not written to " + file);
    }

    private static boolean waitUntilDead(int pid, long timeoutMs) throws Exception {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            if (!BabyCommandExecutor.isPidAlive(pid)) return true;
            Thread.sleep(50);
        }
        return !BabyCommandExecutor.isPidAlive(pid);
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

    private BabyRunSession create(BabyRunSessionRegistry registry, String command) {
        return registry.create(
            "T", R.drawable.ic_baby_sparkle, command,
            BabyAction.OutputFormat.GENERIC, 60, null, "t");
    }

    // ---- M-1: orphans that survive the root are still killed -------------------

    @Test
    public void cancel_killsBackgroundJobThatSurvivesSigint() throws Exception {
        File pidFile = tempFolder.newFile("bg2.pid");
        String command = p("sleep 300 & echo $! > '" + pidFile.getAbsolutePath() + "'; sleep 200");
        CountDownLatch done = new CountDownLatch(1);
        AtomicReference<BabyCommandExecutor.ExecutionResult> got = new AtomicReference<>();
        BabyCommandExecutor.ExecutionHandle handle = executor.executeAsync(
            command, 120, new BabyCommandExecutor.Callback() {
                @Override
                public void onOutputChunk(String output) {
                }

                @Override
                public void onComplete(BabyCommandExecutor.ExecutionResult result) {
                    got.set(result);
                    done.countDown();
                }
            });
        int bg = waitForPid(pidFile);
        Thread.sleep(1300); // let the periodic tree snapshot see the job
        handle.cancel();
        assertTrue(done.await(20, TimeUnit.SECONDS));
        assertTrue(got.get().cancelled);
        assertTrue("background job must not outlive a stopped run", waitUntilDead(bg, 5000));
    }

    @Test
    public void processTree_findsReparentedOrphanByRunToken() throws Exception {
        File pidFile = tempFolder.newFile("tok.pid");
        String token = "tok-" + System.nanoTime();
        ProcessBuilder pb = new ProcessBuilder("/bin/sh", "-c",
            "sleep 300 & echo $! > '" + pidFile.getAbsolutePath() + "'; exit 0");
        pb.environment().put(BabyProcessTree.ENV_KEY, token);
        Process shell = pb.start();
        shell.waitFor(5, TimeUnit.SECONDS);
        int orphan = waitForPid(pidFile);
        try {
            BabyProcessTree tree = new BabyProcessTree(token);
            // Root is long gone and was never recorded: only the token can find it.
            tree.refresh(-1, false, true);
            assertTrue(tree.alive().contains(orphan));
            tree.signalAlive(9);
            assertTrue(waitUntilDead(orphan, 5000));
        } finally {
            BabyCommandExecutor.signal(orphan, 9);
        }
    }

    @Test
    public void processTree_parseStat() {
        BabyProcessTree.Proc proc = BabyProcessTree.parseStat(
            "123 (my (weird) name) S 45 123 123 0 -1 4194304 1 0 0 0 0 0 0 0 20 0 1 0 987654 1 1 18446744073709551615");
        assertNotNull(proc);
        assertEquals(123, proc.pid);
        assertEquals(45, proc.ppid);
        assertEquals('S', proc.state);
        assertEquals(987654L, proc.startTime);
        assertNull(BabyProcessTree.parseStat("garbage"));
        assertNull(BabyProcessTree.parseStat(null));
    }

    // ---- M-6: the stop works after $PREFIX/tmp was wiped -------------------------

    @Test
    public void cancel_stillKillsTreeAfterTmpDirWasWiped() throws Exception {
        File pidFile = tempFolder.newFile("wipe.pid");
        String command = p("sleep 300 & echo $! > '" + pidFile.getAbsolutePath() + "'; wait");
        CountDownLatch done = new CountDownLatch(1);
        BabyCommandExecutor.ExecutionHandle handle = executor.executeAsync(
            command, 120, new BabyCommandExecutor.Callback() {
                @Override
                public void onOutputChunk(String output) {
                }

                @Override
                public void onComplete(BabyCommandExecutor.ExecutionResult result) {
                    done.countDown();
                }
            });
        int child = waitForPid(pidFile);
        // What TermuxService.onDestroy used to do before the stop ran.
        File tmp = new File(prefix, "tmp");
        File[] files = tmp.listFiles();
        if (files != null) {
            for (File file : files) {
                //noinspection ResultOfMethodCallIgnored
                file.delete();
            }
        }
        handle.cancel();
        assertTrue(done.await(20, TimeUnit.SECONDS));
        assertTrue(waitUntilDead(child, 5000));
    }

    // ---- L-2: FIFO queue -----------------------------------------------------------

    @Test
    public void queue_runsInSubmissionOrder() throws Exception {
        final List<Integer> startOrder = Collections.synchronizedList(new ArrayList<>());
        final int total = 6;
        CountDownLatch all = new CountDownLatch(total);
        for (int i = 0; i < total; i++) {
            final int index = i;
            String command = i == 0 ? p("sleep 1") : "true";
            executor.executeAsync(command, 60, new BabyCommandExecutor.Callback() {
                @Override
                public void onStarted() {
                    startOrder.add(index);
                }

                @Override
                public void onOutputChunk(String output) {
                }

                @Override
                public void onComplete(BabyCommandExecutor.ExecutionResult result) {
                    all.countDown();
                }
            });
        }
        assertTrue(all.await(30, TimeUnit.SECONDS));
        assertEquals(java.util.Arrays.asList(0, 1, 2, 3, 4, 5), new ArrayList<>(startOrder));
    }

    @Test
    public void queue_cancelledWaiterDoesNotBlockTheOnesBehindIt() throws Exception {
        CountDownLatch last = new CountDownLatch(1);
        BabyCommandExecutor.Callback quiet = new BabyCommandExecutor.Callback() {
            @Override
            public void onOutputChunk(String output) {
            }

            @Override
            public void onComplete(BabyCommandExecutor.ExecutionResult result) {
            }
        };
        executor.executeAsync(p("sleep 1"), 60, quiet);
        BabyCommandExecutor.ExecutionHandle middle = executor.executeAsync("true", 60, quiet);
        middle.cancel();
        AtomicReference<BabyCommandExecutor.ExecutionResult> got = new AtomicReference<>();
        executor.executeAsync("true", 60, new BabyCommandExecutor.Callback() {
            @Override
            public void onOutputChunk(String output) {
            }

            @Override
            public void onComplete(BabyCommandExecutor.ExecutionResult result) {
                got.set(result);
                last.countDown();
            }
        });
        assertTrue(last.await(20, TimeUnit.SECONDS));
        assertTrue(got.get().isSuccess());
        assertFalse(executor.isBusy());
    }

    // ---- M-2 / M-3 / C MEDIUM-6 ------------------------------------------------------

    @Test
    public void killedBySignal_winsOverEarlyTextWarnings() {
        String log = "npm WARN ENOENT: no such file or directory, open '/x/package.json'\n"
            + "Permission denied (optional)\ninstalling…";
        assertEquals(BabyErrorTranslator.ErrorCategory.KILLED_BY_SYSTEM,
            BabyErrorTranslator.classify(137, "", log, false, false).category);
        assertEquals(BabyErrorTranslator.ErrorCategory.KILLED_BY_SYSTEM,
            BabyErrorTranslator.classify(143, log, "", false, false).category);
        // A real dpkg state still outranks the signal.
        assertEquals(BabyErrorTranslator.ErrorCategory.DPKG_INTERRUPTED,
            BabyErrorTranslator.classify(137, "", "E: dpkg was interrupted", false, false).category);
        // Our own stop keeps its meaning.
        assertEquals(BabyErrorTranslator.ErrorCategory.CANCELLED,
            BabyErrorTranslator.classify(137, "", log, false, true).category);
    }

    @Test
    public void lockMessages_mapToLockHeld() {
        assertEquals(BabyErrorTranslator.ErrorCategory.LOCK_HELD,
            BabyErrorTranslator.classify(100, "",
                "E: Could not get lock /data/data/com.termux/files/usr/var/lib/dpkg/lock-frontend. "
                    + "It is held by process 4242 (apt)", false, false).category);
    }

    @Test
    public void repairCommand_usesConffilePolicyAndStaysPackageCommand() {
        String repair = BabyInterruptedRunStore.REPAIR_COMMAND;
        assertTrue(repair, repair.contains("dpkg --force-confdef --force-confold --configure -a"));
        assertTrue(repair, repair.contains("apt-get -y --fix-broken install"));
        assertTrue(BabyInterruptedRunStore.isPackageCommand(repair));
    }

    @Test
    public void aptConfig_hasConffilePolicyAndLockTimeout() throws Exception {
        String conf = BabyCommandExecutor.aptConfigContents();
        assertTrue(conf.contains("Dpkg::Options:: \"--force-confdef\";"));
        assertTrue(conf.contains("Dpkg::Options:: \"--force-confold\";"));
        assertTrue(conf.contains("DPkg::Lock::Timeout \"120\";"));

        // The run sees APT_CONFIG and the per-run token; the file lives outside $PREFIX/tmp
        // when an application context is attached.
        BabyCommandExecutor.attachApplicationContext(RuntimeEnvironment.getApplication());
        try {
            BabyCommandExecutor.ExecutionResult result = executor.executeBlocking(
                p("echo \"$APT_CONFIG\"; echo \"$BABY_RUN_TOKEN\""), 20,
                new BabyCommandExecutor.ExecutionHandle(), null);
            assertTrue(result.stdout, result.isSuccess());
            String[] lines = result.stdout.split("\n");
            File aptConf = new File(lines[0].trim());
            assertTrue("APT_CONFIG file exists: " + aptConf, aptConf.isFile());
            assertEquals(conf, new String(Files.readAllBytes(aptConf.toPath()), StandardCharsets.UTF_8));
            assertFalse("config must not live in $PREFIX/tmp",
                aptConf.getAbsolutePath().startsWith(new File(prefix, "tmp").getAbsolutePath()));
            assertFalse(lines[1].trim().isEmpty());
        } finally {
            BabyCommandExecutor.attachApplicationContext(null);
        }
    }

    // ---- M-4 / M-5: registry + bookkeeping -------------------------------------------

    @Test
    public void closingRunningSession_keepsItRegisteredUntilItIsReallyOver() throws Exception {
        BabyRunSessionRegistry registry = new BabyRunSessionRegistry();
        BabyRunSession session = create(registry, p("sleep 300"));
        session.start(executor);
        Thread.sleep(200);

        registry.remove(session); // what the session bar's close button does

        assertTrue("hidden from the bar", registry.getSessions().isEmpty());
        assertTrue("still registered while stopping", registry.hasRunning());
        assertEquals(1, registry.getAllSessions().size());
        assertTrue(session.isDismissed());

        waitForState(session, BabyRunSession.State.CANCELLED);
        long deadline = System.currentTimeMillis() + 5000;
        while (registry.hasRunning() && System.currentTimeMillis() < deadline) Thread.sleep(25);
        assertFalse(registry.hasRunning());
        assertTrue("removed once finished", registry.getAllSessions().isEmpty());
    }

    @Test
    public void closingRunningInstall_stillWritesRepairOfferAndClearsMarker() throws Exception {
        Context context = RuntimeEnvironment.getApplication();
        BabyInterruptedRunStore.clearRepair(context);
        BabyRunSessions sessions = new BabyRunSessions(context, executor);
        BabyRunSession install = sessions.registry.create(
            "Install", R.drawable.ic_baby_sparkle, p("pkg() { sleep 300; }; pkg install"),
            BabyAction.OutputFormat.INSTALL, 300, null, "install_x");
        install.start(executor);
        Thread.sleep(300);
        assertTrue("marker begun for the running package run", install.markerBegun);

        sessions.registry.remove(install);
        waitForState(install, BabyRunSession.State.CANCELLED);
        long deadline = System.currentTimeMillis() + 5000;
        while (!install.isCompletionHandled() && System.currentTimeMillis() < deadline) {
            Thread.sleep(25);
        }
        assertTrue("completion bookkeeping ran for the dismissed run", install.isCompletionHandled());
        BabyInterruptedRunStore.RepairInfo info = BabyInterruptedRunStore.getPendingRepair(context);
        assertNotNull(info);
        assertEquals(BabyInterruptedRunStore.Reason.CANCELLED, info.reason);
        BabyInterruptedRunStore.clearRepair(context);
    }

    @Test
    public void stopAndAwait_callsBackOnlyAfterTheRunIsOver() throws Exception {
        BabyRunSessionRegistry registry = new BabyRunSessionRegistry();
        BabyRunSession session = create(registry, p("sleep 300"));
        session.start(executor);
        Thread.sleep(200);
        CountDownLatch stopped = new CountDownLatch(1);
        AtomicReference<BabyRunSession.State> stateAtCallback = new AtomicReference<>();
        registry.stopAndAwait(session, () -> {
            stateAtCallback.set(session.getState());
            stopped.countDown();
        });
        assertTrue(stopped.await(20, TimeUnit.SECONDS));
        assertEquals(BabyRunSession.State.CANCELLED, stateAtCallback.get());
        assertTrue(session.isCancelled());
        assertTrue(session.isFinished());

        // Already finished: immediate callback.
        CountDownLatch again = new CountDownLatch(1);
        session.stopAndAwait(again::countDown);
        assertTrue(again.await(1, TimeUnit.SECONDS));
    }

    @Test
    public void stopAndAwait_onNeverStartedSession_reachesCancelled() throws Exception {
        BabyRunSessionRegistry registry = new BabyRunSessionRegistry();
        BabyRunSession session = create(registry, "true");
        CountDownLatch stopped = new CountDownLatch(1);
        session.stopAndAwait(stopped::countDown);
        assertTrue(stopped.await(1, TimeUnit.SECONDS));
        assertEquals(BabyRunSession.State.CANCELLED, session.getState());
        // A later start() must not run it.
        session.start(executor);
        assertEquals(BabyRunSession.State.CANCELLED, session.getState());
    }

    @Test
    public void cancelledQueuedInstall_neverLeavesRepairOffer() throws Exception {
        Context context = RuntimeEnvironment.getApplication();
        BabyInterruptedRunStore.clearRepair(context);
        BabyRunSessions sessions = new BabyRunSessions(context, executor);
        BabyRunSession blocker = sessions.registry.create(
            "Blocker", R.drawable.ic_baby_sparkle, p("sleep 2"),
            BabyAction.OutputFormat.GENERIC, 60, null, null);
        blocker.start(executor);
        BabyRunSession queued = sessions.registry.create(
            "Install", R.drawable.ic_baby_sparkle, p("pkg() { sleep 300; }; pkg install"),
            BabyAction.OutputFormat.INSTALL, 300, null, "install_q");
        queued.start(executor);
        assertEquals(BabyRunSession.State.QUEUED, queued.getState());
        assertEquals(R.string.baby_p1_status_queued, queued.getStatusLabelRes());

        queued.cancel();
        waitForState(queued, BabyRunSession.State.CANCELLED);
        assertFalse("queued run never began the marker", queued.markerBegun);
        assertNull("a run that never executed must not offer a repair",
            BabyInterruptedRunStore.getPendingRepair(context));
        waitForState(blocker, BabyRunSession.State.SUCCESS);
    }

    @Test
    public void inProgressFlag_clearedEvenWhenANonPackageRunIsStillActive() throws Exception {
        Context context = RuntimeEnvironment.getApplication();
        BabyInterruptedRunStore.clearRepair(context);
        BabyRunSessions sessions = new BabyRunSessions(context, executor);
        BabyRunSession install = sessions.registry.create(
            "Install", R.drawable.ic_baby_sparkle, p("pkg() { sleep 1; }; pkg install"),
            BabyAction.OutputFormat.INSTALL, 60, null, "install_y");
        install.start(executor);
        BabyRunSession ls = sessions.registry.create(
            "Files", R.drawable.ic_baby_sparkle, p("sleep 1"),
            BabyAction.OutputFormat.GENERIC, 60, null, "ls");
        ls.start(executor);
        waitForState(install, BabyRunSession.State.SUCCESS);
        waitForState(ls, BabyRunSession.State.SUCCESS);
        // A process that starts now must NOT see a stale "died mid-install" marker.
        BabyInterruptedRunStore.recoverAfterProcessDeath(context);
        assertNull(BabyInterruptedRunStore.getPendingRepair(context));
    }

    @Test
    public void pkgUpdateSuccess_keepsTheRepairOffer_installClearsIt() throws Exception {
        Context context = RuntimeEnvironment.getApplication();
        BabyInterruptedRunStore.clearRepair(context);
        BabyRunSessions sessions = new BabyRunSessions(context, executor);
        BabyRunSession broken = sessions.registry.create(
            "Install", R.drawable.ic_baby_sparkle, p("pkg() { sleep 300; }; pkg install"),
            BabyAction.OutputFormat.INSTALL, 1, null, "install_broken");
        broken.start(executor);
        waitForState(broken, BabyRunSession.State.FAILED);
        assertNotNull(BabyInterruptedRunStore.getPendingRepair(context));

        BabyRunSession update = sessions.registry.create(
            "Update", R.drawable.ic_baby_sparkle, p("pkg() { :; }; pkg update"),
            BabyAction.OutputFormat.GENERIC, 60, null, "update");
        update.start(executor);
        waitForState(update, BabyRunSession.State.SUCCESS);
        assertNotNull(BabyInterruptedRunStore.getPendingRepair(context));

        BabyRunSession install = sessions.registry.create(
            "Other", R.drawable.ic_baby_sparkle, p("pkg() { :; }; pkg install"),
            BabyAction.OutputFormat.INSTALL, 60, null, "install_other");
        install.start(executor);
        waitForState(install, BabyRunSession.State.SUCCESS);
        assertNull(BabyInterruptedRunStore.getPendingRepair(context));
    }

    @Test
    public void onlyLongJobsThatInstallNothingLeaveTheQueue() {
        for (String c : new String[] {"npm run dev", "python3 -m http.server", "git clone u",
            "node server.js"}) {
            assertTrue(c, BabyInterruptedRunStore.runsBesideQueue(c));
        }
        for (String c : new String[] {"ls", "sleep 2", "pkg install git", "npm install x",
            "python3 -m pip install x", "pkg update && npm run dev"}) {
            assertFalse(c, BabyInterruptedRunStore.runsBesideQueue(c));
        }
    }

    // ---- L-3 / L-5 -------------------------------------------------------------------

    @Test
    public void sessionStateApi_andOutputTail() throws Exception {
        BabyRunSessionRegistry registry = new BabyRunSessionRegistry();
        BabyRunSession session = create(registry, "i=0; while [ $i -lt 300 ]; do echo line-$i; i=$((i+1)); done");
        assertEquals(R.string.baby_p1_status_running, session.getStatusLabelRes());
        session.start(executor);
        waitForState(session, BabyRunSession.State.SUCCESS);
        assertEquals(R.string.baby_p1_status_done, session.getStatusLabelRes());
        assertTrue(session.getOutputRevision() > 0);
        String tail = session.getOutputTail(200);
        assertTrue(tail.length() <= 200);
        assertTrue(tail, tail.contains("line-299"));
        assertTrue("cut at a line start", tail.startsWith("line-"));
        assertEquals(session.getOutputText(), session.getOutputTail(10_000_000));
    }
}
