package com.termux.app.baby;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

/** The session bar's load meter: /proc parsing, tree summing, CPU share and level buckets. */
public class BabySessionLoadTest {

    private static final long MB = 1024L * 1024L;

    private static BabySessionLoad.ProcStat proc(int pid, int ppid, long ticks, long pages) {
        return new BabySessionLoad.ProcStat(pid, ppid, ticks, pages);
    }

    private static Map<Integer, BabySessionLoad.ProcStat> table(BabySessionLoad.ProcStat... procs) {
        Map<Integer, BabySessionLoad.ProcStat> all = new HashMap<>();
        for (BabySessionLoad.ProcStat p : procs) all.put(p.pid, p);
        return all;
    }

    // --- parseStat ---------------------------------------------------------

    @Test
    public void parseStat_readsTicksAndRss() {
        // Fields 14..17 (utime stime cutime cstime) = 10 20 3 4, rss (24) = 500.
        String line = "123 (bash) S 1 123 123 0 -1 4194304 100 0 0 0 10 20 3 4 20 0 1 0 999 "
            + "1000000 500 18446744073709551615";
        BabySessionLoad.ProcStat p = BabySessionLoad.parseStat(line);
        assertNotNull(p);
        assertEquals(123, p.pid);
        assertEquals(1, p.ppid);
        assertEquals(37L, p.cpuTicks);
        assertEquals(500L, p.rssPages);
    }

    @Test
    public void parseStat_commWithSpacesAndParens() {
        String line = "77 (my (weird) cmd) R 5 77 77 0 -1 0 0 0 0 0 1 2 0 0 20 0 1 0 5 100 7 0";
        BabySessionLoad.ProcStat p = BabySessionLoad.parseStat(line);
        assertNotNull(p);
        assertEquals(77, p.pid);
        assertEquals(5, p.ppid);
        assertEquals(3L, p.cpuTicks);
        assertEquals(7L, p.rssPages);
    }

    @Test
    public void parseStat_malformedIsNull() {
        assertNull(BabySessionLoad.parseStat(null));
        assertNull(BabySessionLoad.parseStat(""));
        assertNull(BabySessionLoad.parseStat("12 (x) S 1"));
        assertNull(BabySessionLoad.parseStat("abc (x) S 1 2 3 4 5 6 7 8 9 10 11 12 13 14 15 16 17 18 19 20 21 22 23"));
    }

    // --- levels ------------------------------------------------------------

    @Test
    public void level_cpuBuckets() {
        assertEquals(BabySessionLoad.Level.IDLE, BabySessionLoad.levelFor(0f, 0));
        assertEquals(BabySessionLoad.Level.IDLE, BabySessionLoad.levelFor(2.9f, 0));
        assertEquals(BabySessionLoad.Level.LOW, BabySessionLoad.levelFor(3f, 0));
        assertEquals(BabySessionLoad.Level.LOW, BabySessionLoad.levelFor(24.9f, 0));
        assertEquals(BabySessionLoad.Level.MEDIUM, BabySessionLoad.levelFor(25f, 0));
        assertEquals(BabySessionLoad.Level.MEDIUM, BabySessionLoad.levelFor(69.9f, 0));
        assertEquals(BabySessionLoad.Level.HIGH, BabySessionLoad.levelFor(70f, 0));
        assertEquals(BabySessionLoad.Level.HIGH, BabySessionLoad.levelFor(400f, 0));
    }

    @Test
    public void level_memoryAloneCanMakeASessionHeavy() {
        assertEquals(BabySessionLoad.Level.IDLE, BabySessionLoad.levelFor(0f, 100 * MB));
        assertEquals(BabySessionLoad.Level.LOW, BabySessionLoad.levelFor(0f, 300 * MB));
        assertEquals(BabySessionLoad.Level.MEDIUM, BabySessionLoad.levelFor(0f, 800 * MB));
        assertEquals(BabySessionLoad.Level.HIGH, BabySessionLoad.levelFor(0f, 1536 * MB));
    }

    @Test
    public void level_heavierOfCpuAndMemoryWins() {
        assertEquals(BabySessionLoad.Level.HIGH, BabySessionLoad.levelFor(5f, 2048 * MB));
        assertEquals(BabySessionLoad.Level.HIGH, BabySessionLoad.levelFor(90f, 10 * MB));
        assertEquals(BabySessionLoad.Level.MEDIUM, BabySessionLoad.levelFor(30f, 400 * MB));
    }

    @Test
    public void meterLightsOneBarPerLevel() {
        assertEquals(0, BabyLoadMeterView.litBars(BabySessionLoad.Level.IDLE));
        assertEquals(1, BabyLoadMeterView.litBars(BabySessionLoad.Level.LOW));
        assertEquals(2, BabyLoadMeterView.litBars(BabySessionLoad.Level.MEDIUM));
        assertEquals(3, BabyLoadMeterView.litBars(BabySessionLoad.Level.HIGH));
    }

    // --- sampling ----------------------------------------------------------

    @Test
    public void sample_firstReadingHasNoCpuYet_butCountsTreeAndMemory() {
        BabySessionLoad.Sampler sampler = new BabySessionLoad.Sampler(100, 4096);
        Map<Integer, BabySessionLoad.ProcStat> all = table(
            proc(10, 1, 500, 100),   // shell
            proc(11, 10, 900, 200),  // child
            proc(12, 11, 100, 50),   // grandchild
            proc(99, 1, 123456, 9999)); // unrelated session
        Map<Integer, BabySessionLoad.Reading> r =
            sampler.sample(all, Collections.singletonList(10), 1000);
        BabySessionLoad.Reading reading = r.get(10);
        assertNotNull(reading);
        assertEquals(0f, reading.cpuPercent, 0.001f);
        assertEquals(3, reading.processCount);
        assertEquals(350L * 4096L, reading.rssBytes);
        assertFalse(r.containsKey(99));
    }

    @Test
    public void sample_cpuIsShareOfOneCoreSincePreviousSample() {
        BabySessionLoad.Sampler sampler = new BabySessionLoad.Sampler(100, 4096);
        sampler.sample(table(proc(10, 1, 1000, 10), proc(11, 10, 1000, 10)),
            Collections.singletonList(10), 0);
        // 2 s later the tree used 100 more ticks (= 1 s of CPU) => 50% of one core.
        Map<Integer, BabySessionLoad.Reading> r = sampler.sample(
            table(proc(10, 1, 1050, 10), proc(11, 10, 1050, 10)),
            Collections.singletonList(10), 2000);
        assertEquals(50f, r.get(10).cpuPercent, 0.01f);
        assertEquals(BabySessionLoad.Level.MEDIUM, r.get(10).level);
    }

    @Test
    public void sample_busyMultiThreadJobCanExceed100Percent() {
        BabySessionLoad.Sampler sampler = new BabySessionLoad.Sampler(100, 4096);
        sampler.sample(table(proc(10, 1, 0, 1)), Collections.singletonList(10), 0);
        Map<Integer, BabySessionLoad.Reading> r =
            sampler.sample(table(proc(10, 1, 400, 1)), Collections.singletonList(10), 2000);
        assertEquals(200f, r.get(10).cpuPercent, 0.01f);
        assertEquals(BabySessionLoad.Level.HIGH, r.get(10).level);
    }

    @Test
    public void sample_exitedChildMovesIntoParentCutime_noNegativeCpu() {
        BabySessionLoad.Sampler sampler = new BabySessionLoad.Sampler(100, 4096);
        sampler.sample(table(proc(10, 1, 100, 10), proc(11, 10, 300, 10)),
            Collections.singletonList(10), 0);
        // Child 11 is gone and its 300 ticks are now in the parent's cutime.
        Map<Integer, BabySessionLoad.Reading> r =
            sampler.sample(table(proc(10, 1, 400, 10)), Collections.singletonList(10), 1000);
        assertEquals(0f, r.get(10).cpuPercent, 0.01f);
        assertEquals(1, r.get(10).processCount);
    }

    @Test
    public void sample_counterDropClampsToZero() {
        BabySessionLoad.Sampler sampler = new BabySessionLoad.Sampler(100, 4096);
        sampler.sample(table(proc(10, 1, 1000, 10), proc(11, 10, 500, 10)),
            Collections.singletonList(10), 0);
        // An orphan re-parented away takes ticks out of the tree: never report < 0.
        Map<Integer, BabySessionLoad.Reading> r =
            sampler.sample(table(proc(10, 1, 1000, 10)), Collections.singletonList(10), 1000);
        assertEquals(0f, r.get(10).cpuPercent, 0.001f);
    }

    @Test
    public void sample_deadOrInvalidRootsAreOmitted_andForgotten() {
        BabySessionLoad.Sampler sampler = new BabySessionLoad.Sampler(100, 4096);
        Map<Integer, BabySessionLoad.ProcStat> all = table(proc(10, 1, 100, 10));
        Map<Integer, BabySessionLoad.Reading> r =
            sampler.sample(all, Arrays.asList(10, 20, 1, -1, 0), 0);
        assertEquals(1, r.size());
        assertTrue(r.containsKey(10));

        // Root 10 disappears, then a new process reuses pid 10 with a lower counter:
        // it must start from a fresh baseline, not diff against the old process.
        sampler.sample(table(), Collections.singletonList(10), 1000);
        Map<Integer, BabySessionLoad.Reading> again =
            sampler.sample(table(proc(10, 1, 5, 10)), Collections.singletonList(10), 2000);
        assertEquals(0f, again.get(10).cpuPercent, 0.001f);
    }

    @Test
    public void sample_parentCycleDoesNotHang() {
        BabySessionLoad.Sampler sampler = new BabySessionLoad.Sampler(100, 4096);
        // Corrupt snapshot: 10 -> 11 -> 10.
        Map<Integer, BabySessionLoad.Reading> r = sampler.sample(
            table(proc(10, 11, 1, 1), proc(11, 10, 1, 1)), Collections.singletonList(10), 0);
        assertEquals(2, r.get(10).processCount);
    }
}
