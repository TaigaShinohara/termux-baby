package com.termux.app;

import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** L6: a second concurrent install request must join, never start, the running one. */
public class BootstrapInstallCoordinatorTest {

    @Test
    public void onlyTheFirstCallerStartsTheInstall() {
        BootstrapInstallCoordinator<String> coordinator = new BootstrapInstallCoordinator<>();
        assertFalse(coordinator.isRunning());
        assertTrue(coordinator.join("first-activity"));
        assertTrue(coordinator.isRunning());
        assertFalse(coordinator.join("recreated-activity"));
        assertEquals("recreated-activity", coordinator.latest());
    }

    @Test
    public void finishHandsBackEveryWaiterOldestFirstAndAllowsANewRun() {
        BootstrapInstallCoordinator<String> coordinator = new BootstrapInstallCoordinator<>();
        coordinator.join("a");
        coordinator.join("b");
        List<String> waiters = coordinator.finish();
        assertEquals(2, waiters.size());
        assertEquals("a", waiters.get(0));
        assertEquals("b", waiters.get(1));
        assertFalse(coordinator.isRunning());
        assertNull(coordinator.latest());
        assertTrue("a later install (e.g. 'try again') starts normally", coordinator.join("c"));
    }

    @Test
    public void concurrentCallersStartExactlyOneInstall() throws Exception {
        final BootstrapInstallCoordinator<Integer> coordinator = new BootstrapInstallCoordinator<>();
        final int threads = 16;
        final java.util.concurrent.atomic.AtomicInteger starters = new java.util.concurrent.atomic.AtomicInteger();
        final java.util.concurrent.CountDownLatch go = new java.util.concurrent.CountDownLatch(1);
        Thread[] all = new Thread[threads];
        for (int i = 0; i < threads; i++) {
            final int id = i;
            all[i] = new Thread(() -> {
                try {
                    go.await();
                } catch (InterruptedException e) {
                    return;
                }
                if (coordinator.join(id)) starters.incrementAndGet();
            });
            all[i].start();
        }
        go.countDown();
        for (Thread thread : all) thread.join();
        assertEquals(1, starters.get());
        assertEquals(threads, coordinator.finish().size());
    }

    /** D2-L1: "join if running" is one atomic step; when nothing runs it registers nothing. */
    @Test
    public void joinIfRunningOnlyRegistersWhileAnInstallRuns() {
        BootstrapInstallCoordinator<String> coordinator = new BootstrapInstallCoordinator<>();
        assertFalse("nothing runs: the caller must re-inspect the prefix, not wait", coordinator.joinIfRunning("late"));
        assertNull(coordinator.latest());

        assertTrue(coordinator.join("first"));
        assertTrue(coordinator.joinIfRunning("recreated"));
        assertEquals(2, coordinator.waiters().size());

        coordinator.finish();
        assertFalse("the run ended: a stale caller is never queued behind it", coordinator.joinIfRunning("stale"));
        assertTrue(coordinator.waiters().isEmpty());
    }

    @Test
    public void startOrJoinNeverLeavesAWaiterOnAFinishedRun() throws Exception {
        final BootstrapInstallCoordinator<Integer> coordinator = new BootstrapInstallCoordinator<>();
        final int rounds = 2000;
        final java.util.concurrent.atomic.AtomicInteger orphaned = new java.util.concurrent.atomic.AtomicInteger();
        for (int i = 0; i < rounds; i++) {
            coordinator.join(0);
            final java.util.concurrent.CountDownLatch go = new java.util.concurrent.CountDownLatch(1);
            final int id = i;
            Thread joiner = new Thread(() -> {
                try {
                    go.await();
                } catch (InterruptedException e) {
                    return;
                }
                coordinator.joinIfRunning(id);
            });
            joiner.start();
            go.countDown();
            java.util.List<Integer> handedBack = coordinator.finish();
            joiner.join();
            // Either the joiner was handed back by finish(), or it was refused:
            // it must never remain registered on a run that is over.
            if (!coordinator.waiters().isEmpty()) orphaned.incrementAndGet();
            if (handedBack.size() > 2) orphaned.incrementAndGet();
        }
        assertEquals(0, orphaned.get());
    }
}
