package com.termux.app.baby;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import org.junit.Test;

import java.util.Collections;

/** Bypasses found by the whole-app review, and the everyday commands that must stay calm. */
public class BabyDangerReviewFixTest {

    private static void ask(String... commands) {
        for (String c : commands) {
            assertNotNull("must ask: " + c,
                BabyActionCatalog.assessDanger(c, BabyActionCatalog.defaultDangerPatterns()));
            assertNotNull("must ask with an empty word list: " + c,
                BabyActionCatalog.assessDanger(c, Collections.<String>emptyList()));
        }
    }

    private static void calm(String... commands) {
        for (String c : commands) {
            assertNull("must stay calm: " + c,
                BabyActionCatalog.assessDanger(c, BabyActionCatalog.defaultDangerPatterns()));
        }
    }

    @Test
    public void gitGlobalOptionsDoNotHideDestructiveCommands() {
        ask("git -C . reset --hard", "git -C ~/proj reset --hard", "git --no-pager reset --hard",
            "git -C . push --force", "git -P clean -fdx", "git -C /tmp clean -fdx",
            "git -C . gc --prune=now");
    }

    @Test
    public void gitCommandsThatDiscardWorkAsk() {
        ask("git checkout .", "git checkout -- .", "git checkout -f", "git checkout HEAD a.txt",
            "git restore .", "git checkout -- a.txt b.txt", "git switch -f main",
            "git switch --discard-changes main", "git stash drop", "git stash clear",
            "git branch -D main", "git push --mirror", "git push -uf origin main",
            "git reflog expire --expire=now --all", "git update-ref -d HEAD",
            "git worktree remove --force x");
    }

    @Test
    public void everydayGitStaysCalm() {
        calm("git status", "git checkout main", "git checkout -b feature",
            "git checkout -b feature origin/main", "git switch main", "git checkout -- file.txt", "git restore a.txt",
            "git restore --staged a.txt", "git stash", "git stash pop", "git branch",
            "git branch -d old", "git push", "git push -u origin main", "git -C proj status",
            "git reset HEAD a.txt");
    }

    @Test
    public void splitFilterAsks() {
        ask("split --filter='rm -rf ~' x", "split --filter='shred -u ~/a' x",
            "split --filter=\"$x\" f", "split --fil='sh' x");
        calm("split -b 1m big.bin part-");
    }

    @Test
    public void emptyingOrDiscardingAFileAsks() {
        ask("mv notes.txt /dev/null", "mv * /dev/null", "cp /dev/null notes.txt",
            "> notes.txt", ": > notes.txt", "cat /dev/null > notes.txt", "echo -n > notes.txt",
            "true &> notes.txt");
        calm("echo hi > notes.txt", "echo hi >> notes.txt", "ls > files.txt", "cp a.txt b.txt",
            "mv a.txt b.txt", "cp a.txt /dev/null", "ls > /dev/null 2>&1");
    }
}
