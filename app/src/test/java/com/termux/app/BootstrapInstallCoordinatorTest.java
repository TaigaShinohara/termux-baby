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
}
