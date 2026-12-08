package com.termux.app.baby;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Collections;
import java.util.List;

public class BabySessionNamerTest {

    private static final String[] SECRET_COMMANDS = {
        "export API_KEY=abcd1234efgh5678",
        "curl -H 'Authorization: Bearer abc123def456ghi789' https://api.example.com/v1",
        "curl https://api.example.com/data?access_token=zzTOP1234secret",
        "git clone https://user:hunter2pass@github.com/a/b.git",
        "mysql -u root -pS3cretPass db",
        "tool --password hunter2 run",
        "echo ghp_abcdefghijklmnopqrstuvwxyz0123456789",
        "echo sk-ant-api03-abcdefghijklmnopqrstuvwx",
        "echo 0123456789abcdef0123456789abcdef0123",
        "curl -u admin:letmein123 https://x.example.com",
    };

    @Test
    public void redact_hidesSecretsAndReportsThem() {
        for (String cmd : SECRET_COMMANDS) {
            BabySessionNamer.Redacted r = BabySessionNamer.redact(cmd);
            assertFalse("secrets not reported: " + cmd, r.secrets.isEmpty());
            for (String secret : r.secrets) {
                assertFalse("leaked '" + secret + "' in: " + r.text, r.text.contains(secret));
            }
            assertTrue(cmd, r.text.contains("***"));
        }
    }

    @Test
    public void redact_leavesPlainCommandsAlone() {
        assertEquals("git status", BabySessionNamer.redact("git status").text);
        assertEquals("ls -la ~/projects", BabySessionNamer.redact("ls -la ~/projects").text);
        assertEquals("ssh -p 22 host", BabySessionNamer.redact("ssh -p 22 host").text);
        assertTrue(BabySessionNamer.redact("find . -prune").secrets.isEmpty());
    }

    @Test
    public void fallbackName_usesProgramAndSubcommand() {
        assertEquals("git status", BabySessionNamer.fallbackName("git status -sb"));
        assertEquals("npm install", BabySessionNamer.fallbackName("sudo npm install -g foo"));
        assertEquals("vim notes.txt", BabySessionNamer.fallbackName("vim ~/docs/notes.txt"));
        assertEquals("ls", BabySessionNamer.fallbackName("ls -la"));
        assertEquals("curl example.com", BabySessionNamer.fallbackName("curl -s https://example.com/a/b"));
        assertEquals("python app.py", BabySessionNamer.fallbackName("FOO=1 python ./app.py"));
    }

    @Test
    public void fallbackName_neverContainsSecrets() {
        for (String cmd : SECRET_COMMANDS) {
            String name = BabySessionNamer.fallbackName(cmd);
            if (name == null) continue;
            for (String secret : BabySessionNamer.redact(cmd).secrets) {
                assertFalse("name '" + name + "' leaks " + secret, name.contains(secret));
            }
            assertFalse(name, name.contains("***"));
        }
        // A secret as the first plain argument is dropped, not named.
        assertEquals("echo", BabySessionNamer.fallbackName("echo ghp_abcdefghijklmnopqrstuvwxyz0123456789"));
        assertNull(BabySessionNamer.fallbackName("API_KEY=abcd1234efgh5678"));
        assertNull(BabySessionNamer.fallbackName("   "));
        assertNull(BabySessionNamer.fallbackName(null));
    }

    @Test
    public void fallbackName_isShort() {
        String name = BabySessionNamer.fallbackName("vim averyveryverylongfilenamethatgoeson.txt");
        assertNotNull(name);
        assertTrue(name.codePointCount(0, name.length()) <= BabySessionNamer.MAX_NAME_LENGTH);
    }

    @Test
    public void prompt_containsOnlyRedactedCommand() {
        BabySessionNamer.Redacted r = BabySessionNamer.redact("deploy --token abcdef123456");
        String prompt = BabySessionNamer.buildPrompt(r.text);
        assertTrue(prompt.contains("deploy --token ***"));
        assertFalse(prompt.contains("abcdef123456"));
    }

    @Test
    public void cleanAiName_stripsDecoration() {
        List<String> none = Collections.emptyList();
        assertEquals("Git履歴の確認", BabySessionNamer.cleanAiName("「Git履歴の確認」\n", none));
        assertEquals("パッケージ更新", BabySessionNamer.cleanAiName("\u001B[1m名前: パッケージ更新。\u001B[0m", none));
        assertEquals("サーバー起動", BabySessionNamer.cleanAiName("```\nサーバー起動\n```", none));
        assertEquals("サーバー起動", BabySessionNamer.cleanAiName("- **サーバー起動**", none));
    }

    @Test
    public void cleanAiName_truncatesLongNames() {
        String name = BabySessionNamer.cleanAiName("あいうえおかきくけこさしすせそたちつてとなにぬねの", Collections.emptyList());
        assertNotNull(name);
        assertEquals(BabySessionNamer.MAX_NAME_LENGTH, name.codePointCount(0, name.length()));
        assertTrue(name.endsWith("…"));
    }

    @Test
    public void cleanAiName_rejectsEchoedSecretsAndErrors() {
        List<String> secrets = Collections.singletonList("hunter2pass");
        assertNull(BabySessionNamer.cleanAiName("Clone with Hunter2Pass", secrets));
        assertNull(BabySessionNamer.cleanAiName("ghp_abcdefghijklmnopqrstuvwxyz0123456789", Collections.emptyList()));
        assertNull(BabySessionNamer.cleanAiName("Error: not logged in", Collections.emptyList()));
        assertNull(BabySessionNamer.cleanAiName("Please login first", Collections.emptyList()));
        assertNull(BabySessionNamer.cleanAiName("", Collections.emptyList()));
        assertNull(BabySessionNamer.cleanAiName(null, Collections.emptyList()));
    }
}
