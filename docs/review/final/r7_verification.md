# R7 verification: danger gate (PR #44, head 291f704)

Harness: `javac --release 8` against minimal stubs (reused from r6verify), in
`/tmp/claude-0/s/178689906448/scratchpad/r7verify`. Each line was checked with the default word
list and with an empty list. Pre-check and specific rules were also checked on their own,
through reflection.

## Severity counts

| CRITICAL | HIGH | MEDIUM | LOW |
|---|---|---|---|
| 1 | 0 | 0 | 0 |

The new-bypass campaign was stopped early, after this issue was confirmed. The ~250-case
campaign was **not** completed. Only the reproduced issue is listed.

## Regression: R5 and R6 bypasses

- R5 list (193 lines) and the R6 report list (122 lines): **all ask** with the default list and
  with the empty list.
- The specific rules alone (pre-check disabled) miss **all 122** R6 bypasses. The pre-check is
  now the only guard for those classes, so any lexer desync in the pre-check reopens all of them.

## C-1 (CRITICAL): `${...}` brace matcher ignores double quotes, so the lexer desyncs

`Lexer.matchBrace` handles `\` and `'` but not `"`. Bash honours double quotes inside
`${...}`, so `${x:-"a}b"}` is one word to bash. The pre-check closes it at the first `}`.
It then treats the next `"` as the start of a quoted string, and everything up to a matching
`${y:-"c}d"}` reads as part of one quoted word. Commands between the two are hidden from the
pre-check. The old rules desync on the same construct.

Harmless demonstration (bash runs the middle command):

    echo ${x:-"a}b"} ; echo PWNED ; echo ${y:-"c}d"}

Wrapping the R6 bypass lines between these two words makes the full gate return null
(default and empty list) for **78 of 122** lines. These include pipes into interpreters,
control flow, variable command names, package specs, protected-place writes and
code-carrying options. The specific rules do catch `sh -c` and `| sh` inside the wrapper.

Rule bypassed: all five pre-check rules (the hidden text never reaches them).

Minimal fix: in `matchBrace`, skip double-quoted spans, using the same loop as `matchParen`'s
`"` branch. Alternatively, mark `out.bad` (ask) whenever the `${...}` body contains `"`.
Add the same handling, or ask, in the catalog lexer used by `assessDangerRules`. Add a
regression test that puts every R6 line between the two wrapper words.

## False positives

186 everyday and developer commands from the R6 lists, plus 5 `source`/`.` cases.

- Owner `source` exception: `source ~/.bashrc`, `. ~/.profile`, `source venv/bin/activate`,
  `. ./env.sh`, `source env.sh`: **all calm**.
- Prompts that the strict policy accepts (not counted): `rm`, `python3 -c`, write-then-run (2),
  `for` loop, `export EDITOR`, `alias`, `git reset --hard`.
- Not covered by the accepted list: `pip install -e .`, a local path spec. It is consistent
  with the pre-check rule for path specs.

Rate: **1 / 186 = 0.5%** (0% if local path specs count as accepted).

## LOW-3 (`isLongRunningCommand`)

101 commands: 88 are classed as long-running, as expected. The 13 not classed as long-running
are all short commands that should not be: `ls`, `git status`, `cat apt.txt`,
`echo npm run dev`, `python3 -c`, `node -e 1`, `pkg list-installed`, `pkg search`, `npm -v`,
`python3 --version`, `git log`, `echo`, `pwd`. No misclassification.

## Robustness and timing

- No exceptions on: null, empty, unbalanced quotes and expansions, nesting up to 5000,
  pipe/`;`/newline storms, 20k-character inputs, a 1e6-character input, NUL, CR, BOM, ZWSP,
  NBSP, and C0 characters.
- Fuzz, 50,000 random lines: max 5.5 ms.
- Fuzz, 300 lines of 15k to 20k characters: max 8.6 ms.
- Worst named case: 34 ms (5000 `;`). **Target of 50 ms met.**
