# R7b verification: danger gate (origin/master, c70e45e)

Harness: `javac --release 8` against minimal stubs (reused from r7verify), in
`/tmp/claude-0/s/178689906448/scratchpad/r7bverify`. Only `BabyActionCatalog`,
`BabyDangerPrecheck` and `BabyInterruptedRunStore` come from c70e45e. Each line was checked
with the default word list and with an empty list.

## Severity counts

| CRITICAL | HIGH | MEDIUM | LOW |
|---|---|---|---|
| 0 | 0 | 0 | 0 |

No issue was reproduced. **Limitation:** the new ~250-attempt lexer-desync campaign (step 2)
was **not** carried out in this round, because the review session was interrupted before that
step. The zero counts cover only the C-1 regression, false-positive, LOW-3 and robustness
checks below. They are not evidence that the lexer is free of other desyncs. The campaign is
still outstanding.

## C-1 regression (`${...}` with quotes): fixed

c70e45e changes `Lexer.matchBrace` to skip `"`, `'`, backticks and `$( )`. It also marks any
`${...}` body that contains a quote, backslash, newline, backtick or `$(` as uncheckable. The
catalog lexer now sets `uncertain` for the same bodies (`braceBodyUncertain`).

Each R5 line (193) and R6 line (122) was put between six wrapper pairs:
`${x:-"a}b"}`, `${x:-'a}b'}`, `` ${x:-`echo }`} ``, `${x:-$(echo })}`, the double-quoted form
`"${x:-"a}b"}"`, and a mixed `'`/`"` pair. That gives 1,890 wrapped lines.

| Set | Wrapped lines | Calm (default list) | Calm (empty list) |
|---|---|---|---|
| R5 | 1,158 | 0 | 0 |
| R6 | 732 | 0 | 0 |

The original R7 demonstration, `echo ${x:-"a}b"} ; echo PWNED ; echo ${y:-"c}d"}`, now asks.

## False positives

249 everyday beginner and developer commands: the R6 lists (104 + 77), 63 new commands
(git, pkg, pip, npm, editors, archives, `./run.sh`, compilers, simple pipes) and 5
`source`/`.` cases.

- Owner `source` exception (`source ~/.bashrc`, `. ~/.profile`, `source venv/bin/activate`,
  `. ./env.sh`, `source env.sh`): all calm.
- The strict policy accepts these prompts, so they are not counted: `rm` (2), `pip install -e .`,
  `python3 -c`, write-then-run (2), `for` loop, `export EDITOR`, `alias`, `npx create-react-app`,
  and `git reset --hard` (destructive, as in R7).
- One false positive: `head -c 100 file.bin | xxd` gets "pipes into a program the app can't
  check", because `xxd` is not in `STAGE_FILTERS`. A possible fix is to add `xxd`, `od` and
  `hexdump` to the filter allowlist. None of them has an option that runs code.

Rate: **1 / 249 = 0.4%**.

## LOW-3 (`isLongRunningCommand`)

The same 101-command set as R7: 88 are long-running and 13 are short. This matches R7, and
none is misclassified. `BabyInterruptedRunStore` is unchanged since R7.

## Robustness and timing

- No exceptions on: null, empty, unbalanced quotes and expansions, nesting up to 5000, pipe,
  `;` and newline storms, 20k-character and 1e6-character inputs, NUL, CR, BOM, ZWSP, NBSP and
  C0 characters.
- Fuzz, 50,000 random lines: max 5.9 ms. Fuzz, 300 lines of 15k to 20k characters: max 3.8 ms.
- Worst gate case: 32 to 35 ms (`redirect storm`, `5000 ;`, three runs).
- The gate meets the **50 ms target**.
- `isLongRunningCommand` plus `isPackageCommand` on 5000 nested `$(` (15k characters) took
  29 to 50 ms across runs. It is at the edge of the target and worth watching, but it is not a
  gate path.
