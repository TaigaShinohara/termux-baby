package com.termux.app.baby;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * Round-4 review A (MEDIUM-2, LOW-3) and review B (M-1): only commands that MODIFY packages are
 * "package commands" (stop warning, Repair); npm/pip/yarn installs and script runs are merely
 * long-running (long timeout); queries and dev servers are neither.
 */
public class BabyPackageDetectionRound4Test {

    private static void check(String command, boolean pkg, boolean longRunning) {
        assertEquals("isPackageCommand: " + command, pkg,
            BabyInterruptedRunStore.isPackageCommand(command));
        assertEquals("isLongRunningCommand: " + command, longRunning,
            BabyInterruptedRunStore.isLongRunningCommand(command));
    }

    @Test
    public void commandsThatModifyPackages() {
        String[] modifying = {
            "pkg install -y git", "pkg reinstall git", "pkg upgrade", "pkg update",
            "pkg remove vim", "pkg uninstall vim", "pkg autoremove", "pkg full-upgrade",
            "apt install vim", "apt update && apt upgrade -y", "apt purge vim",
            "apt autoremove -y", "apt full-upgrade", "apt dist-upgrade",
            "apt-get -y install x", "apt-get -y --fix-broken install", "apt-get dist-upgrade -y",
            "aptitude install x", "sudo -E pkg update", "FOO=1 apt-get -y install x",
            "yes | pkg install -y x", "\"$PREFIX/bin/pkg\" install x", "cd x && apt-get -y upgrade",
            "dpkg -i foo.deb", "dpkg --install foo.deb", "dpkg --configure -a", "dpkg -r foo",
            "dpkg --force-confdef --force-confold --configure -a",
            "proot-distro install ubuntu", "proot-distro remove ubuntu", "proot-distro reset ubuntu",
            "command -v node >/dev/null 2>&1 || pkg install -y nodejs-lts",
            BabyInterruptedRunStore.REPAIR_COMMAND
        };
        for (String c : modifying) check(c, true, true);
    }

    @Test
    public void queriesAndDevServers_areNeither() {
        String[] neither = {
            "pkg list-installed", "pkg search python", "pkg show git", "pkg list-all",
            "apt list --installed", "apt list --upgradable", "apt search foo", "apt show x",
            "apt-cache policy x", "dpkg -l", "dpkg -L git", "dpkg -s git", "proot-distro list",
            "proot-distro login ubuntu", "npm ls -g", "npm list",
            "npm view react", "npm search x", "npm test",
            "yarn test", "pip list", "pip3 show requests",
            "pip freeze", "pip search x", "python3 -m pip list",
            "python3 --version", "node --version", "node -e 'console.log(1)'",
            "python3 -c 'print(1)'", "git status", "ls -la", "echo mypkgname", "cat apt.txt",
            "ls ~/pkg", "echo npm", "mkdir -p -- 'pip'", "git pull", "curl -fsS https://x.example"
        };
        for (String c : neither) check(c, false, false);
    }

    @Test
    public void languagePackageInstalls_areLongRunningButNotPackageCommands() {
        String[] longOnly = {
            "npm install -g foo", "npm i x", "npm ci", "npm update", "npm uninstall x",
            "pnpm install", "pnpm add x", "yarn", "yarn add x", "yarn install", "pip install requests",
            "pip3 install -r requirements.txt", "pip uninstall x", "pipx install x",
            "python3 -m pip install x", "python -m pip install --upgrade pip"
        };
        for (String c : longOnly) check(c, false, true);
    }

    /**
     * Round 5 (final verification LOW-3): dev servers, project scripts, clone and build are
     * long-running (they get the long timeout instead of 20 s) but they are NOT package commands:
     * no stop warning, no Repair. This intentionally changes the round-4 expectation that
     * {@code npm run dev}, {@code npm start}, {@code yarn start}, {@code pnpm run dev},
     * {@code node server.js}, {@code python3 script.py} and {@code python3 -m http.server} are
     * not long-running.
     */
    @Test
    public void devServersProjectScriptsCloneAndBuild_areLongRunningButNotPackageCommands() {
        String[] longOnly = {
            "npm run dev", "npm run build", "npm run start", "npm run-script dev", "npm start",
            "npm restart", "npm exec foo", "npx serve", "npx cowsay hi", "yarn start", "yarn dev",
            "yarn run dev", "yarn build", "pnpm run dev", "pnpm dev", "pnpm start", "bun run dev",
            "node server.js", "node app.js --port 3000", "node --max-old-space-size=512 app.js",
            "nodejs index.js", "python app.py", "python3 script.py", "python3 manage.py runserver",
            "python3 -u app.py", "python3 -m http.server", "python3 -m http.server 8000",
            "python3 -m flask run", "python3 -m uvicorn app:app", "python3.11 app.py",
            "git clone https://github.com/a/b", "git clone --depth 1 https://github.com/a/b",
            "git -C x clone https://github.com/a/b", "make", "make -j4", "make install",
            "cmake .", "ninja", "cargo build --release", "cd proj && npm run dev",
            "cd proj && python3 app.py", "FOO=1 node server.js", "nohup node server.js &",
            "npm run dev > log.txt 2>&1 &", "timeout 600 python3 app.py"
        };
        for (String c : longOnly) check(c, false, true);
    }

    @Test
    public void wrapperNumbers_doNotHideThePackageCommand() {
        check("timeout 600 pkg install -y git", true, true);
        check("nice -n 5 pkg upgrade -y", true, true);
        check("timeout 5 ls", false, false);
    }

    @Test
    public void quickProbesAreStillNotLongRunning() {
        String[] quick = {
            "python3 -c 'print(1)'", "python3 --version", "node -e 'console.log(1)'", "node -v",
            "node -p 1", "git status", "git log", "git pull", "git push", "git add .",
            "npm test", "npm ls", "yarn test", "pip list", "python3 -m pip list", "ls", "cat a.py",
            "echo python app.py", "ls ~/make", "grep make Makefile"
        };
        for (String c : quick) check(c, false, false);
    }

    @Test
    public void scriptRuns_areLongRunningButNotPackageCommands() {
        String[] scripts = {
            "bash setup.sh", "sh install.sh", "./install.sh", "./setup", "~/bin/setup.sh",
            "curl -fsSL https://x.example/i.sh | bash", "wget -qO- https://x.example/i.sh | sh",
            "sh -c \"pkg upgrade -y\"", "bash -lc 'echo hi'", "zsh run.sh"
        };
        for (String c : scripts) check(c, false, true);
    }

    @Test
    public void nullAndBlank() {
        assertFalse(BabyInterruptedRunStore.isPackageCommand(null));
        assertFalse(BabyInterruptedRunStore.isLongRunningCommand(null));
        assertFalse(BabyInterruptedRunStore.isPackageCommand(""));
        assertFalse(BabyInterruptedRunStore.isLongRunningCommand("   "));
        assertTrue(BabyInterruptedRunStore.isLongRunningCommand("pkg install x"));
    }

    /** Final verification MEDIUM-4: pkg short aliases and apt option values. */
    @Test
    public void pkgShortAliasesAndOptionValues_arePackageCommands() {
        String[] modifying = {
            "pkg up -y", "pkg upg", "pkg upd", "pkg i git", "pkg in git", "pkg ins git",
            "pkg rei git", "pkg un vim", "pkg uni vim",
            "apt-get -o Dpkg::Options::=--force-confold install x",
            "apt -t stable install x"
        };
        for (String c : modifying) check(c, true, true);
    }
}
