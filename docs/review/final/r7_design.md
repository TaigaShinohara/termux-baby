# Round 7: a structurally fail-safe danger gate

Code: `BabyDangerPrecheck` (new), wired into `BabyActionCatalog.assessDanger`; LOW-3 in
`BabyInterruptedRunStore`. Tests: `BabyDangerGateRound7Test`.

Owner policy: STRICT. Safety over fewer prompts; the audience is beginners. Accepted prompts include
`rm file`, `npx <pkg>`, pip/npm install from a URL or git, and inline code (`-c`/`-e`).

## Why

Rounds 3 to 6 patched the gate one bypass at a time, and every verification found new variants of the
same classes: path spellings of `/dev/stdin`, value-taking options mistaken for script names, variables
or brace expansion in command position, quoted `case` patterns, `for i do`, `command eval`/`command .`,
npm/pip alias spellings. The existing rules guess what a line means. Round 7 adds the opposite check:
a line is calm only if it is provably simple.

## Design

`BabyDangerPrecheck.assess(line)` has its own small lexer (quotes, escapes, `$(...)`, backticks,
`${...}`, `$((...))`, operators, redirects). It returns a reason, or `null` when no pre-check rule
fires. `null` does not mean safe: the specific rules still run afterwards, so the pre-check can only add
a prompt, never remove one. When a specific rule fires, its more helpful label is used; the pre-check
reason ("uses shell features the app can't check" and four sibling reasons) is used when nothing
specific matched. On a line longer than 2000 characters a pre-check hit is returned straight away, which
keeps a 20k-character line at 25 to 31 ms in total (the pre-check alone is 3 ms or less).

Anything the lexer cannot read with certainty asks: an open quote, `$'...'`, a `(` or `)` outside
`$(...)`, `;;`, `<<` and `<<<`, `<(` and `>(`, a substitution nested more than 6 deep, `${...}` that
holds a substitution, `${!x}` or `${x@P}`, arithmetic with a name in it.

| Rule | Asks when |
|---|---|
| 1. Command position | any word in command position (after the wrappers env, nohup, timeout, nice, ionice, stdbuf, command, builtin, busybox, sudo, setsid, time and their options) is not a plain literal name or path: `$`, backtick, `{`, `}`, `*`, `?`, `[`, `~` in a non-leading position, quotes that hide a non-plain value. An unknown wrapper option asks. xargs, exec, su, tsu, doas, watch, flock, chroot, proot, script, parallel and others are never looked through. |
| 2. Compound syntax | case, for, while, until, if, select, then/else/fi/do/done, function, `{ ...; }`, `( ... )`, eval, `.`/source (except one plain path, see below), exec, command -p, coproc, trap, alias, here-documents and here-strings, process substitution. |
| 3. Pipeline stages | a stage after the first is not one of grep egrep fgrep rg head tail less more sort uniq wc cut tr nl column cat tee jq sed, or it is one of them with a code-taking option: `rg --pre`, `less +!`, `sort --compress-prog` (and any abbreviation), `jq -f/--from-file`, `sed -i/-f/e/w/W` (the sed script is parsed), `tee` into a protected place. awk and xargs ask. |
| 4. Interpreters | python*, pypy*, node/nodejs, bun, deno, perl, ruby, php, lua*, Rscript, julia, tclsh, guile and every shell (sh bash zsh dash ash ksh mksh fish csh tcsh) read a script from anything but a plain file path: stdin, `-`, no script, an option the table does not know, an option value that is not plain, inline code. The path is resolved (`.`, `..`, duplicate slashes) and must not be under `/dev`, `/proc` or `/sys`; a relative or `~` path that climbs out of its folder is judged by what is left after the climb. Value-taking options are skipped by a per-interpreter table, so `-W ignore` is not a script. Any other name that ends in a dotted version asks. |
| 5. Packages | npm/pnpm/yarn: only `install`/`i` (plain registry names, a short flag list), `add` (pnpm/yarn), `ci`, `run <script>`, `start`, `test`, `ls`, `init -y`, `--version`, and the yarn/pnpm script shortcuts dev, build, lint, serve, preview, watch. bun: install/i/add, run, start/test/dev/build, a script file. pip/pip3/pipX.Y and `python -m pip`: `install` of plain names (`==version`, `-r file`, `-U`, `--user`, `-q`, `--no-cache-dir`), list, freeze, show, check, help, uninstall, `--version`. Unknown or typo'd subcommands, URL/git/path/tarball specs, `name@github:...`, unknown options ask. Smaller exact tables for deno, uv, uvx, pipx, poetry, gem, cargo and go. npx/bunx/pnpx/uvx ask (except `--version`/`--help`). |
| Option-carrying tools | tar, sort, man, ssh, scp, sftp, rsync, git, sed, awk: code-carrying options are matched by prefix (`--to-comm`, `--pag`), in short clusters (`-vF`, `-4F./cfg`, `-xIid`) and after the host name. `cp/mv/ln/install -t` and `--target-directory` (cluster and abbreviation), `tar -C/--directory` ask when the folder is protected or not literal. git: `-c`, `ext::` remote helpers, `--upload-pack`, `clone -c/-u`, `rebase -x<cmd>`, `git config` of a code-carrying key by any scope or by `set`. sed `w`/`e`; awk output redirects, `system`, `getline`, `-f`, `-i`. mapfile/readarray `-C`; enable, complete, bind, compgen. Arithmetic-subscript carriers (`let`, `declare`, `printf -v`, `read`, `export`, `test` ...) with `[` and `$(` or a backtick. `cd -` after another `cd` on the line. Unquoted expansions in the arguments of option-carrying tools. |
| Assignments | HOME, CDPATH, IFS, ENV, BASH_ENV, PS*, PROMPT_COMMAND, VIMINIT, EXINIT, TAR_OPTIONS, MAKE*, WGETRC, CURL_*, EDITOR/VISUAL/PAGER/BROWSER, `*_COMMAND`, `*RC`, `*_OPTIONS` and the GIT_, XDG_, LD_, NPM_CONFIG_, PIP_, PERL5, RUBY, CARGO_, NODE_ and similar prefixes, as a prefix assignment or as an argument of export/declare/local/readonly. NODE_ENV, PYTHONUNBUFFERED and a few others are calm. |

## R6 false positives

- `chmod 600 ~/.ssh/id_ed25519`: calm. `chmod` asks only for a looser or executable mode in a protected
  place. Calm: numeric modes with nothing for group and others (600, 400; 700 only under `~/.ssh` and
  `~/.gnupg`) and symbolic removals (`go-rwx`, `a-x`). Asks: 755, 777, 4755, `+x`, `u+x`, `go+r`.
- `npx --version` (and `-v`, `--help`, `-h`): calm.
- `export EDITOR=nano` and `alias ll='ls -la'` may keep asking. Accepted.

## LOW-3

bun install/i/add, bundle install/exec, php artisan serve, http-server, live-server, serve, json-server,
browser-sync, sirv, ssh/mosh/telnet/sftp, gcc/g++/cc/c++/clang/clang++/rustc/javac, docker/podman compose,
docker-compose are long-running. `g++` and `c++` were cut to `g` by the program-name scan; fixed.

## Status per finding of the R6 report

| Finding | Status | Caught by |
|---|---|---|
| C-1 `/dev/stdin` aliases | Fixed | rule 3 for pipes; rule 4 path resolution; here-string asks |
| C-2 pipe into an interpreter with an option value | Fixed | rule 3; rule 4 value table |
| C-3 pipe into `$p`, `${x:-sh}` | Fixed | rule 1 |
| H-1 `{sh,-c,id}` | Fixed | rule 1 |
| H-2 quoted `case` patterns | Fixed | rule 2 (`case`, `)`) |
| H-3 `for i do` / `select i do` | Fixed | rule 2 |
| H-4 variable command names, IFS | Fixed | rule 1; IFS assignment |
| H-5 here-string through stdin aliases, wrapped `.`/`source` | Fixed | rules 2 and 4 |
| H-6 inline code after an option value | Fixed | rule 4 value table |
| H-7 `command eval`, `builtin eval` | Fixed | rule 2 after the wrapper |
| H-8 npm/yarn/pip aliases and specs | Fixed | rule 5 (exact allowlist, not an alias list) |
| M-1 uv, pipx, poetry, gem, cargo, go, deno, `--regi=`, `--extra-index=` | Fixed | rule 5 tables |
| M-2 abbreviated or clustered code options | Fixed | option-carrying tools |
| M-3 writes into protected places | Fixed | `-t` clusters, `cd -`, HOME/CDPATH, sed `w`, awk redirects, git config |
| M-4 VIMINIT, TAR_OPTIONS, MAKE, WGETRC ..., readarray -C, enable -f, fish -C | Fixed | assignments; builtins; shell table |
| L-1 arithmetic subscripts in quotes | Fixed | subscript builtins |
| L-2 `bash -s -- a <<< id` | Fixed | rule 2 (here-string) |
| FP: chmod 600, npx --version | Fixed | see above |
| FP: export EDITOR, alias | Accepted | still ask |
| LOW-3 | Fixed | see above |

Of the R5 and R6 bypass commands (229 lines), the pre-check alone asks for 190; every line of the R6
list. The rest of the R5 list is covered by the existing specific rules, which stay.

## Measured

- Everyday list: 217 commands, 0 prompts (0.0%). Counting the two word-list prompts that were already
  there (`tee` in a pipeline, `pip uninstall`): 2 of 219 (0.9%). The R6 code gave 4 of 219 (1.8%) on the same list.
- Developer-style list (plain package-manager, interpreter and tool forms): 127 commands, 0 prompts.
- 20k characters: 25 to 31 ms in total in the test (JIT warmed up, best of 5), 3 ms or less in the
  pre-check.
- 881 generated variants plus 229 report lines, each checked with the default list and an empty list.

## Expectations changed

See the PR description; every change is also marked `Round 7 (strict policy)` in the test source.

## Review fixes

Found by two review passes of the PR and fixed on the branch:

- `chmod 700` is calm only inside a literal `~/.ssh` or `~/.gnupg` (or the same under the Termux home). The
  folder is no longer matched by prefix or substring, so `~/.ssh/../../usr/bin/x` asks.
- Unquoted expansions in filter arguments: only `rg`, `sort`, `sed` (anywhere) and `less` (before the first
  file name) can have a code-taking option injected by word splitting, so only those ask. `ps aux | grep $USER`,
  `head $n`, `jq $x` stay calm.
- A file the user points at with `./`, `../` or a relative folder (`./script`, `bin/time`) is not the wrapper
  or keyword of the same name. The dotted-version catch-all applies only to bare names whose stem is letters
  only (`foo3.1`, `guile3.0`), not `./mytool-1.2`.
- The 20k-character timing test must miss the 50 ms budget in three separate measurements to fail.
- `${...}`: a `}` inside quotes no longer ends the expansion for the pre-check (`matchBrace` skips quoted spans,
  backticks and `$( )`); a body with a quote, escape, substitution or newline asks, in the pre-check and in the
  specific-rule lexer. Regression test: every R5 and R6 bypass wrapped between two `${x:-"a}b"}`-style words.
- `source`/`.` with exactly one plain path is calm (owner decision), see above.

Not changed: `./watch` and `./parallel` still ask, because the older word-based rules match the file name.
`less $file` still asks (a leading `$file` could be split into `+!cmd`).

## Owner decision: `source` and `.`

`source FILE` and `. FILE` are calm only with exactly one plain path argument, checked with the rule 4
path resolution (no `$`, backtick, glob or brace; not under `/dev`, `/proc`, `/sys` after resolving `.`,
`..`, `//`), as the command itself (no wrapper), outside a pipeline and without a redirect. This is
consistent with `bash file`. Everything else keeps asking: `command .`, `builtin source`, `. /dev/stdin`,
`source $x`, `. ./*.sh`, `source a b`, `. <(curl x)`.
