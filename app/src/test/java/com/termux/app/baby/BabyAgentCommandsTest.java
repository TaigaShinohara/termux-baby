package com.termux.app.baby;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Agent detection (pure logic) and the shape of the per-agent command resources. */
public class BabyAgentCommandsTest {

    private static final List<String> IDS = Arrays.asList("opencode", "claude", "gemini", "agy");

    private static BabyProcessTree.Proc proc(int pid, int ppid) {
        return new BabyProcessTree.Proc(pid, ppid, 'S', pid);
    }

    @Test
    public void argv_matchesBinaryOrInterpreterPlusScript() {
        assertEquals("agy", BabyAgentCommands.agentForArgv(new String[]{"/root/.local/bin/agy"}, IDS));
        assertEquals("claude", BabyAgentCommands.agentForArgv(
            new String[]{"node", "/data/data/com.termux/files/usr/bin/claude", "--resume"}, IDS));
        assertEquals("gemini", BabyAgentCommands.agentForArgv(new String[]{"gemini"}, IDS));
    }

    @Test
    public void argv_ignoresLaterArgsAndUnrelatedProcesses() {
        assertNull(BabyAgentCommands.agentForArgv(new String[]{"cat", "notes.txt", "claude"}, IDS));
        assertNull(BabyAgentCommands.agentForArgv(new String[]{"vim", "claude.md"}, IDS));
        assertNull(BabyAgentCommands.agentForArgv(new String[]{}, IDS));
        assertNull(BabyAgentCommands.agentForArgv(null, IDS));
    }

    @Test
    public void tree_findsAgentBelowShellButNotElsewhere() {
        Map<Integer, BabyProcessTree.Proc> procs = new HashMap<>();
        procs.put(100, proc(100, 1));    // shell
        procs.put(101, proc(101, 100));  // proot-distro login debian ...
        procs.put(102, proc(102, 101));  // agy
        procs.put(200, proc(200, 1));    // other session running gemini
        procs.put(201, proc(201, 200));
        Map<Integer, String[]> argv = new HashMap<>();
        argv.put(101, new String[]{"proot-distro", "login", "debian"});
        argv.put(102, new String[]{"/root/.local/bin/agy"});
        argv.put(201, new String[]{"gemini"});

        assertEquals("agy", BabyAgentCommands.findAgentInTree(procs, 100, IDS, argv::get));
        assertEquals("gemini", BabyAgentCommands.findAgentInTree(procs, 200, IDS, argv::get));
        assertNull(BabyAgentCommands.findAgentInTree(procs, 102, IDS, pid -> null));
        assertNull(BabyAgentCommands.findAgentInTree(procs, 999, IDS, argv::get));
    }

    @Test
    public void tree_skipsZombiesAndSurvivesCycles() {
        Map<Integer, BabyProcessTree.Proc> procs = new HashMap<>();
        procs.put(10, proc(10, 11));
        procs.put(11, proc(11, 10));
        procs.put(12, new BabyProcessTree.Proc(12, 10, 'Z', 12));
        assertNull(BabyAgentCommands.findAgentInTree(procs, 10, IDS, pid -> pid == 12 ? new String[]{"claude"} : null));
    }

    @Test
    public void arrayName_followsAgentId() {
        assertEquals("baby_agent_cmds_claude", BabyAgentCommands.arrayName("claude"));
    }

    // ---- resource guard: every row is "command|description", no duplicates, ja matches en ----

    private static File res(String dir) {
        for (String base : new String[]{"src/main/res/", "app/src/main/res/"}) {
            File f = new File(base + dir + "/baby_agent_commands.xml");
            if (f.exists()) return f;
        }
        throw new AssertionError("missing " + dir);
    }

    private static Map<String, List<String>> arrays(String dir) throws Exception {
        String xml = new String(Files.readAllBytes(res(dir).toPath()), StandardCharsets.UTF_8);
        Map<String, List<String>> out = new HashMap<>();
        Matcher m = Pattern.compile(
            "<string-array name=\"(baby_agent_cmds_\\w+)\">(.*?)</string-array>", Pattern.DOTALL).matcher(xml);
        while (m.find()) {
            List<String> rows = new ArrayList<>();
            Matcher it = Pattern.compile("<item>(.*?)</item>").matcher(m.group(2));
            while (it.find()) rows.add(it.group(1));
            out.put(m.group(1), rows);
        }
        return out;
    }

    @Test
    public void resources_rowsAreWellFormedAndEnJaCommandsMatch() throws Exception {
        Map<String, List<String>> en = arrays("values");
        Map<String, List<String>> ja = arrays("values-ja");
        assertFalse(en.isEmpty());
        assertEquals(en.keySet(), ja.keySet());
        List<String> agentIds = new ArrayList<>();
        for (BabyActionCatalog.AgentSpec a : BabyActionCatalog.getInstallableAgents()) agentIds.add(a.id);
        for (String name : en.keySet()) {
            // Array must belong to an agent that exists in the catalog.
            assertTrue(name, agentIds.contains(name.substring("baby_agent_cmds_".length())));
            List<String> e = en.get(name);
            List<String> j = ja.get(name);
            assertEquals(name, e.size(), j.size());
            List<String> seen = new ArrayList<>();
            for (int i = 0; i < e.size(); i++) {
                int se = e.get(i).indexOf('|');
                int sj = j.get(i).indexOf('|');
                assertTrue(e.get(i), se > 0 && se < e.get(i).length() - 1);
                assertTrue(j.get(i), sj > 0 && sj < j.get(i).length() - 1);
                String cmd = e.get(i).substring(0, se);
                assertEquals("command must be identical in ja", cmd, j.get(i).substring(0, sj));
                assertFalse("duplicate " + cmd, seen.contains(cmd));
                seen.add(cmd);
            }
        }
    }
}
