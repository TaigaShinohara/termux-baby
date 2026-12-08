package com.termux.app.baby;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Round 7: the "calm only if provably simple" pre-check of the danger gate.
 *
 * <p>Rounds 3 to 6 patched the danger gate one bypass at a time and every round found new
 * variants of the same classes: path spellings of {@code /dev/stdin}, value-taking options
 * mistaken for script names, variables or brace expansion in command position, quoted
 * {@code case} patterns, {@code for i do}, {@code command eval}, npm and pip alias spellings.
 * This class makes whole classes impossible instead. It reads the line with its own small,
 * conservative lexer and asks (returns a reason) whenever ANY of these holds:</p>
 * <ol>
 *   <li>a word in command position (after wrappers such as env, nohup, timeout, nice, command,
 *       builtin, busybox, sudo, time) is not a plain literal name or path (a variable, a brace
 *       list, a wildcard, a command substitution, a tilde in a non-leading position ...);</li>
 *   <li>compound or control syntax appears: case, for, while, until, if, select, function
 *       definitions, groups, subshells, eval, source, exec, command -p, coproc, trap, alias,
 *       here-documents, here-strings, process substitution;</li>
 *   <li>a pipeline stage after the first runs anything but a fixed allowlist of filters without
 *       code-taking options;</li>
 *   <li>an interpreter or shell reads its program from anything but a plain file path (stdin,
 *       {@code -}, no script, an unknown option, or a path under /dev, /proc or /sys after
 *       resolving {@code .}, {@code ..} and duplicate slashes);</li>
 *   <li>a package manager (npm, pnpm, yarn, bun, pip and a few more) is used in a form that is
 *       not an exactly known calm form, or names a URL, git, path or tarball spec.</li>
 * </ol>
 *
 * <p>When none of this holds the answer is {@code null}, which does NOT mean "safe": the
 * specific rules of {@link BabyActionCatalog#assessDanger} still run afterwards. Everything is a
 * single linear pass (plus a bounded recursion into command substitutions), so a 20k-character
 * line is checked in a few milliseconds.</p>
 */
final class BabyDangerPrecheck {

    /** The generic reason: the line uses something the app cannot read with certainty. */
    static final String UNCHECKABLE = "uses shell features the app can't check";
    static final String PIPE_STAGE = "pipes into a program the app can't check";
    static final String SCRIPT_SOURCE = "runs code the app can't check";
    static final String PACKAGE_SPEC = "installs or runs something the app can't check";
    static final String OPTION_CODE = "uses an option that can run other code";

    private static final int MAX_NEST = 6;

    private BabyDangerPrecheck() {
    }

    /** Returns a reason when the line must be asked about, null when no pre-check rule fires. */
    @Nullable
    static String assess(@NonNull String command) {
        try {
            return checkLine(command, new State(), 0);
        } catch (RuntimeException | StackOverflowError e) {
            return UNCHECKABLE;
        }
    }

    // ---------------------------------------------------------------------------------------
    // Lexer
    // ---------------------------------------------------------------------------------------

    /** One word: quotes removed, expansions left as written. */
    private static final class W {
        final String v;
        /** Holds an expansion ($x, ${x}, $(..), backtick), quoted or not. */
        final boolean live;
        /** Holds an expansion outside double quotes. */
        final boolean unq;

        W(String v, boolean live, boolean unq) {
            this.v = v;
            this.live = live;
            this.unq = unq;
        }
    }

    private static final class Cmd {
        final String sep;
        final List<W> words = new ArrayList<>();
        boolean hasTarget;
        /** An overwriting (not appending) redirect points at a real file. */
        boolean overwrites;

        Cmd(String sep) {
            this.sep = sep;
        }
    }

    private static final class Lexed {
        final List<Cmd> cmds = new ArrayList<>();
        final List<String> subs = new ArrayList<>();
        boolean bad;
    }

    private static final class State {
        boolean sawCd;
    }

    private static final class Lexer {
        final String s;
        final int n;
        int i;
        final Lexed out = new Lexed();
        final StringBuilder v = new StringBuilder();
        boolean started, live, unq, redirPending, redirOverwrites;
        Cmd cur = new Cmd("");

        Lexer(String s) {
            this.s = s;
            this.n = s.length();
        }

        void endWord() {
            if (!started) return;
            if (redirPending) {
                redirPending = false;
                cur.hasTarget = true; // a redirect target is a file name, not a command word
                if (redirOverwrites && isRealFile(v.toString())) cur.overwrites = true;
            } else {
                cur.words.add(new W(v.toString(), live, unq));
            }
            v.setLength(0);
            started = live = unq = false;
        }

        void endCmd(String nextSep) {
            endWord();
            redirPending = false;
            if (cur.words.isEmpty() && !cur.hasTarget && nextSep.equals("\n")
                && !cur.sep.isEmpty() && !cur.sep.equals("\n") && !cur.sep.equals(";")
                && !cur.sep.equals("&")) {
                return; // "a |\n b": the pipe or && continues over the newline
            }
            if (!cur.words.isEmpty() || cur.hasTarget) out.cmds.add(cur);
            cur = new Cmd(nextSep);
        }

        Lexed run() {
            while (i < n && !out.bad) {
                char c = s.charAt(i);
                switch (c) {
                    case ' ':
                    case '\t':
                        endWord();
                        i++;
                        break;
                    case '\n':
                        endCmd("\n");
                        i++;
                        break;
                    case '\\':
                        if (i + 1 < n) {
                            char d = s.charAt(i + 1);
                            if (d != '\n') {
                                v.append(d);
                                started = true;
                            }
                            i += 2;
                        } else {
                            i++;
                        }
                        break;
                    case '\'': {
                        int j = s.indexOf('\'', i + 1);
                        if (j < 0) {
                            out.bad = true;
                            break;
                        }
                        v.append(s, i + 1, j);
                        started = true;
                        i = j + 1;
                        break;
                    }
                    case '"':
                        readDouble();
                        break;
                    case '`':
                        readBacktick(false);
                        break;
                    case '$':
                        readDollar(false);
                        break;
                    case ';':
                        if (i + 1 < n && (s.charAt(i + 1) == ';' || s.charAt(i + 1) == '&')) {
                            out.bad = true; // case-arm terminators
                            break;
                        }
                        endCmd(";");
                        i++;
                        break;
                    case '|': {
                        String op = "|";
                        if (i + 1 < n && s.charAt(i + 1) == '|') op = "||";
                        else if (i + 1 < n && s.charAt(i + 1) == '&') op = "|&";
                        endCmd(op);
                        i += op.length();
                        break;
                    }
                    case '&':
                        if (i + 1 < n && s.charAt(i + 1) == '&') {
                            endCmd("&&");
                            i += 2;
                        } else if (i + 1 < n && s.charAt(i + 1) == '>') {
                            // &> and &>> redirect both streams
                            endWord();
                            redirPending = true;
                            redirOverwrites = !(i + 2 < n && s.charAt(i + 2) == '>');
                            i += redirOverwrites ? 2 : 3;
                        } else {
                            endCmd("&");
                            i++;
                        }
                        break;
                    case '<':
                    case '>':
                        readRedirect(c);
                        break;
                    case '(':
                    case ')':
                        out.bad = true; // groups, subshells, case arms, function definitions
                        break;
                    case '#':
                        if (!started && (i == 0 || " \t\n;&|".indexOf(s.charAt(i - 1)) >= 0)) {
                            while (i < n && s.charAt(i) != '\n') i++;
                        } else {
                            v.append(c);
                            started = true;
                            i++;
                        }
                        break;
                    default:
                        v.append(c);
                        started = true;
                        i++;
                        break;
                }
            }
            if (!out.bad) endCmd("");
            return out;
        }

        void readRedirect(char c) {
            if (i + 1 < n) {
                char d = s.charAt(i + 1);
                if (d == '(') {
                    out.bad = true; // process substitution
                    return;
                }
                if (c == '<' && d == '<') {
                    out.bad = true; // here-document or here-string
                    return;
                }
            }
            boolean digits = started && v.length() > 0;
            for (int k = 0; digits && k < v.length(); k++) {
                if (!Character.isDigit(v.charAt(k))) digits = false;
            }
            if (digits && !live) {
                v.setLength(0); // a file descriptor number such as the 2 of 2>
                started = false;
            } else {
                endWord();
            }
            int j = i + 1;
            if (j < n) {
                char d = s.charAt(j);
                if (c == '>' && (d == '>' || d == '|' || d == '&')) j++;
                else if (c == '<' && (d == '&' || d == '>')) j++;
            }
            redirPending = true;
            redirOverwrites = c == '>' && !(i + 1 < n && s.charAt(i + 1) == '>');
            i = j;
        }

        private static boolean isRealFile(String target) {
            return !target.startsWith("/dev/") && !target.matches("[0-9]+|-");
        }

        void readDouble() {
            i++;
            started = true;
            while (i < n) {
                char c = s.charAt(i);
                if (c == '"') {
                    i++;
                    return;
                }
                if (c == '\\') {
                    if (i + 1 < n) {
                        char d = s.charAt(i + 1);
                        if (d == '\n') {
                            i += 2;
                        } else if (d == '$' || d == '`' || d == '"' || d == '\\') {
                            v.append(d);
                            i += 2;
                        } else {
                            v.append('\\').append(d);
                            i += 2;
                        }
                    } else {
                        v.append('\\');
                        i++;
                    }
                    continue;
                }
                if (c == '$') {
                    readDollar(true);
                    if (out.bad) return;
                    continue;
                }
                if (c == '`') {
                    readBacktick(true);
                    if (out.bad) return;
                    continue;
                }
                v.append(c);
                i++;
            }
            out.bad = true; // unterminated double quote
        }

        void readBacktick(boolean inDouble) {
            int j = i + 1;
            while (j < n) {
                char c = s.charAt(j);
                if (c == '\\') {
                    j += 2;
                    continue;
                }
                if (c == '`') break;
                j++;
            }
            if (j >= n) {
                out.bad = true;
                return;
            }
            out.subs.add(s.substring(i + 1, j).replace("\\`", "`"));
            v.append(s, i, j + 1);
            started = live = true;
            if (!inDouble) unq = true;
            i = j + 1;
        }

        void readDollar(boolean inDouble) {
            char d = i + 1 < n ? s.charAt(i + 1) : 0;
            if (d == '(') {
                if (i + 2 < n && s.charAt(i + 2) == '(') {
                    int j = matchArith(i + 3);
                    if (j < 0 || !simpleArith(s.substring(i + 3, j))) {
                        out.bad = true;
                        return;
                    }
                    v.append(s, i, j + 2);
                    i = j + 2;
                } else {
                    int j = matchParen(i + 2);
                    if (j < 0) {
                        out.bad = true;
                        return;
                    }
                    out.subs.add(s.substring(i + 2, j));
                    v.append(s, i, j + 1);
                    i = j + 1;
                }
            } else if (d == '{') {
                int j = matchBrace(i + 2);
                if (j < 0) {
                    out.bad = true;
                    return;
                }
                String inner = s.substring(i + 2, j);
                // Belt and braces: a body with quotes, a substitution or a newline is not a plain
                // parameter expansion; the app does not try to read it.
                if (inner.indexOf('`') >= 0 || inner.contains("$(") || inner.startsWith("!")
                    || inner.indexOf('@') >= 0 || inner.indexOf('"') >= 0 || inner.indexOf('\'') >= 0
                    || inner.indexOf('\n') >= 0 || inner.indexOf('\\') >= 0) {
                    out.bad = true;
                    return;
                }
                v.append(s, i, j + 1);
                i = j + 1;
            } else if (!inDouble && (d == '\'' || d == '"')) {
                out.bad = true; // $'...' ANSI-C and $"..." locale strings
                return;
            } else {
                v.append('$');
                i++;
            }
            started = live = true;
            if (!inDouble) unq = true;
        }

        /** Index of the ) that closes a $( whose body starts at from, or -1. */
        int matchParen(int from) {
            int depth = 1;
            for (int j = from; j < n; j++) {
                char c = s.charAt(j);
                if (c == '\\') {
                    j++;
                } else if (c == '\'') {
                    int k = s.indexOf('\'', j + 1);
                    if (k < 0) return -1;
                    j = k;
                } else if (c == '"') {
                    j++;
                    while (j < n && s.charAt(j) != '"') {
                        if (s.charAt(j) == '\\') j++;
                        j++;
                    }
                    if (j >= n) return -1;
                } else if (c == '(') {
                    depth++;
                } else if (c == ')') {
                    if (--depth == 0) return j;
                }
            }
            return -1;
        }

        /** Index of the first ) of the )) that closes $(( ... )), or -1. */
        int matchArith(int from) {
            int depth = 0;
            for (int j = from; j < n; j++) {
                char c = s.charAt(j);
                if (c == '(') {
                    depth++;
                } else if (c == ')') {
                    if (depth == 0) return j + 1 < n && s.charAt(j + 1) == ')' ? j : -1;
                    depth--;
                }
            }
            return -1;
        }

        /**
         * Index of the } that closes a ${ whose body starts at from, or -1. Quoted spans, escapes,
         * nested ${ }, $( ) and backticks are skipped the way the shell reads them, so a } inside
         * quotes does not end the body.
         */
        int matchBrace(int from) {
            int depth = 1;
            for (int j = from; j < n; j++) {
                char c = s.charAt(j);
                if (c == '\\') {
                    j++;
                } else if (c == '\'') {
                    int k = s.indexOf('\'', j + 1);
                    if (k < 0) return -1;
                    j = k;
                } else if (c == '"') {
                    j = skipDouble(j + 1);
                    if (j < 0) return -1;
                } else if (c == '`') {
                    int k = j + 1;
                    while (k < n && s.charAt(k) != '`') k += s.charAt(k) == '\\' ? 2 : 1;
                    if (k >= n) return -1;
                    j = k;
                } else if (c == '$' && j + 1 < n && s.charAt(j + 1) == '(') {
                    int k = matchParen(j + 2);
                    if (k < 0) return -1;
                    j = k;
                } else if (c == '{') {
                    depth++;
                } else if (c == '}') {
                    if (--depth == 0) return j;
                }
            }
            return -1;
        }

        /** Index of the closing double quote of a span that starts at from, or -1. */
        int skipDouble(int from) {
            for (int j = from; j < n; j++) {
                char c = s.charAt(j);
                if (c == '\\') {
                    j++;
                } else if (c == '"') {
                    return j;
                } else if (c == '$' && j + 1 < n && s.charAt(j + 1) == '(') {
                    int k = matchParen(j + 2);
                    if (k < 0) return -1;
                    j = k;
                } else if (c == '`') {
                    int k = j + 1;
                    while (k < n && s.charAt(k) != '`') k += s.charAt(k) == '\\' ? 2 : 1;
                    if (k >= n) return -1;
                    j = k;
                }
            }
            return -1;
        }
    }

    /**
     * Arithmetic expansion is calm only for digits and operators. A name inside {@code $(( ))}
     * is evaluated recursively by the shell and can hide a command substitution.
     */
    private static boolean simpleArith(@NonNull String expr) {
        for (int k = 0; k < expr.length(); k++) {
            char c = expr.charAt(k);
            boolean ok = (c >= '0' && c <= '9') || " \t+-*/%()<>=&|^~!?:,.".indexOf(c) >= 0;
            if (!ok) return false;
        }
        return true;
    }

    // ---------------------------------------------------------------------------------------
    // Line check
    // ---------------------------------------------------------------------------------------

    @Nullable
    private static String checkLine(@NonNull String s, @NonNull State st, int depth) {
        if (depth > MAX_NEST) return UNCHECKABLE;
        Lexed lx = new Lexer(s).run();
        if (lx.bad) return UNCHECKABLE;
        for (String sub : lx.subs) {
            String r = checkLine(sub, new State(), depth + 1);
            if (r != null) return r;
        }
        for (Cmd c : lx.cmds) {
            String r = checkCmd(c, st);
            if (r != null) return r;
        }
        return null;
    }

    private static final Pattern ASSIGNMENT = Pattern.compile("^[A-Za-z_][A-Za-z0-9_]*\\+?=.*", Pattern.DOTALL);
    private static final Pattern PLAIN_COMMAND =
        Pattern.compile("^(?:~/|/|\\.{1,2}/)?[A-Za-z0-9_+][A-Za-z0-9_.+/-]*$");
    private static final Pattern DURATION = Pattern.compile("^[0-9]+(?:\\.[0-9]+)?[smhd]?$");

    private static boolean isAssignment(@NonNull String v) {
        return ASSIGNMENT.matcher(v).matches();
    }

    private static final Set<String> CONTROL = set("case", "for", "while", "until", "if", "select",
        "then", "else", "elif", "fi", "do", "done", "esac", "in", "function", "coproc", "eval",
        "source", "exec", "trap", "alias");
    /** Programs that run another command whose word position the app cannot follow. */
    private static final Set<String> NEVER_WRAPPER = set("xargs", "su", "tsu", "doas", "watch",
        "flock", "chroot", "proot", "termux-chroot", "taskset", "chrt", "strace",
        "ltrace", "script", "fakeroot", "unbuffer", "nocorrect", "noglob", "login", "parallel");
    private static final Set<String> WRAPPERS = set("env", "nohup", "timeout", "nice", "ionice",
        "stdbuf", "command", "builtin", "busybox", "sudo", "time", "setsid");

    @NonNull
    private static Set<String> set(@NonNull String... words) {
        return new HashSet<>(Arrays.asList(words));
    }

    private static boolean isLocalProgramPath(@NonNull String v) {
        return v.indexOf('/') > 0 && !v.startsWith("/") && !v.startsWith("~/")
            || v.startsWith("./") || v.startsWith("../");
    }

    /** Basename of a plain literal command word, or null when the word is not plain. */
    @Nullable
    private static String plainCommandName(@NonNull W w) {
        if (w.live || !PLAIN_COMMAND.matcher(w.v).matches()) return null;
        int slash = w.v.lastIndexOf('/');
        String name = slash >= 0 ? w.v.substring(slash + 1) : w.v;
        if (name.isEmpty() || name.equals(".") || name.equals("..")) return null;
        return name;
    }

    @Nullable
    private static String checkCmd(@NonNull Cmd c, @NonNull State st) {
        List<W> w = c.words;
        int n = w.size();
        int idx = 0;
        while (idx < n && isAssignment(w.get(idx).v)) {
            if (riskyAssignment(w.get(idx).v)) return UNCHECKABLE;
            idx++;
        }
        if (c.overwrites && writesNothing(w.subList(idx, n))) return "> (empties a file)";
        if (idx >= n) return null;
        boolean stageLine = c.sep.equals("|") || c.sep.equals("|&");
        W head = w.get(idx);
        if (!head.live && (head.v.equals(".") || head.v.equals("source"))) {
            // Round 7 (owner decision): "source FILE" is as trusting as "bash FILE". It is calm
            // only as the command itself (no wrapper), in no pipeline, with no redirect, and
            // exactly one plain file path that is not the standard input or under /dev, /proc, /sys.
            if (stageLine || c.hasTarget || n - idx != 2) return UNCHECKABLE;
            W file = w.get(idx + 1);
            if (file.live || !scriptPathOk(file.v)) return UNCHECKABLE;
            return null;
        }
        String name = null;
        boolean resolved = false;
        for (int guard = 0; guard < 12 && idx < n; guard++) {
            name = plainCommandName(w.get(idx));
            if (name == null) return UNCHECKABLE; // rule 1
            // A program the user points at with ./ or ../ or a relative folder (./script, ./watch,
            // bin/time) is their own file, not the wrapper or keyword of the same name. Absolute
            // and ~ paths (/usr/bin/env) keep the meaning of their file name.
            if (isLocalProgramPath(w.get(idx).v)) {
                resolved = true;
                break;
            }
            if (CONTROL.contains(name) || NEVER_WRAPPER.contains(name)) return UNCHECKABLE; // rule 2
            if (!WRAPPERS.contains(name)) {
                resolved = true;
                break;
            }
            int next = skipWrapper(name, w, idx + 1);
            if (next == LOOKUP_ONLY) return null;
            if (next < 0) return UNCHECKABLE;
            idx = next;
            while (idx < n && isAssignment(w.get(idx).v)) {
                if (riskyAssignment(w.get(idx).v)) return UNCHECKABLE;
                idx++;
            }
        }
        if (idx >= n && !resolved) return null; // only wrappers, nothing runs
        if (!resolved) return UNCHECKABLE;
        List<W> args = w.subList(idx + 1, n);
        return checkTool(name, args, stageLine, st, !w.get(idx).v.contains("/"));
    }

    // ---------------------------------------------------------------------------------------
    // Assignments
    // ---------------------------------------------------------------------------------------

    /** Commands whose output is empty, so overwriting a file with it only wipes the file. */
    private static boolean writesNothing(@NonNull List<W> words) {
        if (words.isEmpty()) return true;
        String name = words.get(0).v;
        List<String> args = new ArrayList<>();
        for (W a : words.subList(1, words.size())) args.add(a.v);
        if (name.equals(":") || name.equals("true")) return true;
        if (name.equals("cat")) return args.size() == 1 && args.get(0).equals("/dev/null");
        if (name.equals("echo")) {
            for (String a : args) if (!a.isEmpty() && !a.equals("-n")) return false;
            return true;
        }
        return name.equals("printf") && args.size() == 1 && args.get(0).isEmpty();
    }

    private static final Set<String> RISKY_VARS = set("HOME", "CDPATH", "IFS", "ENV", "BASH_ENV",
        "PS1", "PS2", "PS4", "PROMPT_COMMAND", "SHELLOPTS", "BASHOPTS", "GLOBIGNORE", "VIMINIT",
        "EXINIT", "MYVIMRC", "TAR_OPTIONS", "MAKE", "MAKEFLAGS", "GNUMAKEFLAGS", "MAKEFILES",
        "MFLAGS", "WGETRC", "CURL_HOME", "EDITOR", "VISUAL", "PAGER", "MANPAGER", "BROWSER",
        "SHELL", "LESSOPEN", "LESSCLOSE", "LESSKEY", "JAVA_TOOL_OPTIONS", "_JAVA_OPTIONS",
        "JDK_JAVA_OPTIONS", "NODE_OPTIONS", "NODE_PATH", "PYTHONSTARTUP", "PYTHONPATH",
        "PYTHONHOME", "SSH_ASKPASS", "CC", "CXX", "CPP", "LD", "AR", "AS", "GOFLAGS", "RUSTFLAGS",
        "RUSTC", "ZDOTDIR", "HISTFILE", "MAILCAP", "FCEDIT", "OLDPWD", "PWD", "BASH_XTRACEFD",
        "GCC_EXEC_PREFIX", "COMPILER_PATH", "LIBRARY_PATH", "TMPDIR", "TERMINFO");
    private static final String[] RISKY_VAR_PREFIXES = {"GIT_", "XDG_", "LD_", "DYLD_", "NPM_CONFIG_",
        "PIP_", "PERL5", "RUBY", "CARGO_", "RUSTC_", "SUDO_", "BASH_FUNC", "LUA_", "UV_", "YARN_",
        "PNPM_", "BUN_", "DENO_", "PYTHON", "NODE_", "JAVA", "LESS", "MAN", "CURL_", "WGET", "SSH_"};
    private static final Set<String> CALM_VARS = set("NODE_ENV", "PYTHONUNBUFFERED",
        "PYTHONDONTWRITEBYTECODE", "PYTHONIOENCODING", "PYTHONUTF8", "NODE_NO_WARNINGS",
        "NODE_DISABLE_COLORS", "PIP_DISABLE_PIP_VERSION_CHECK", "MANWIDTH", "LESSCHARSET",
        "JAVA_HOME", "PYTHON_COLORS");

    /** A name that changes where paths point or that names a program or code. */
    private static boolean riskyAssignment(@NonNull String assignment) {
        int eq = assignment.indexOf('=');
        String name = assignment.substring(0, eq);
        if (name.endsWith("+")) name = name.substring(0, name.length() - 1);
        String up = name.toUpperCase(Locale.ROOT);
        if (CALM_VARS.contains(up)) return false;
        if (RISKY_VARS.contains(up)) return true;
        for (String p : RISKY_VAR_PREFIXES) {
            if (up.startsWith(p)) return true;
        }
        return up.endsWith("_COMMAND") || up.endsWith("_ASKPASS") || up.endsWith("_OPTIONS")
            || up.endsWith("_OPTS") || (up.endsWith("RC") && up.length() > 2);
    }

    // ---------------------------------------------------------------------------------------
    // Wrappers
    // ---------------------------------------------------------------------------------------

    private static final int LOOKUP_ONLY = -2;

    /**
     * Skips a wrapper's options (and the duration of timeout). Returns the index of the first
     * word after them, {@link #LOOKUP_ONLY} for {@code command -v}, or -1 when an option is not
     * one the app knows (an unknown option may take a value that is the real command).
     */
    private static int skipWrapper(@NonNull String name, @NonNull List<W> w, int i) {
        int n = w.size();
        Set<String> flags;
        Set<String> valueOpts;
        String valueShort = "";
        boolean numeric = false;
        int positional = 0;
        switch (name) {
            case "command":
                if (i < n && w.get(i).v.equals("--")) return i + 1;
                if (i < n && (w.get(i).v.equals("-v") || w.get(i).v.equals("-V"))) return LOOKUP_ONLY;
                return i < n && w.get(i).v.startsWith("-") ? -1 : i;
            case "builtin":
            case "busybox":
            case "nohup":
                return i < n && w.get(i).v.startsWith("-") ? -1 : i;
            case "env":
                flags = set("-i", "--ignore-environment", "-0", "--null", "-v", "--debug");
                valueOpts = set("-u", "--unset", "-C", "--chdir");
                break;
            case "time":
                flags = set("-p", "-v");
                valueOpts = set();
                break;
            case "timeout":
                flags = set("--preserve-status", "--foreground", "-v", "--verbose");
                valueOpts = set("-s", "--signal", "-k", "--kill-after");
                valueShort = "sk";
                positional = 1;
                break;
            case "nice":
                flags = set();
                valueOpts = set("-n", "--adjustment");
                valueShort = "n";
                numeric = true;
                break;
            case "ionice":
                flags = set("-t");
                valueOpts = set("-c", "-n");
                valueShort = "cn";
                break;
            case "stdbuf":
                flags = set();
                valueOpts = set("-i", "-o", "-e");
                valueShort = "ioe";
                break;
            case "sudo":
                flags = set("-E", "-H", "-n", "-k", "-b", "-A", "-B", "-P");
                valueOpts = set("-u", "-g", "-C", "-D", "-h", "-p", "-r", "-t", "-T", "-U", "-R");
                valueShort = "ug";
                break;
            case "setsid":
                flags = set("-c", "-f", "-w", "--ctty", "--fork", "--wait");
                valueOpts = set();
                break;
            default:
                return -1;
        }
        while (i < n) {
            W a = w.get(i);
            String v = a.v;
            if (a.live) return -1;
            if (v.equals("--")) {
                i++;
                break;
            }
            if (!v.startsWith("-") || v.length() == 1) break;
            if (flags.contains(v)) {
                i++;
                continue;
            }
            int eq = v.startsWith("--") ? v.indexOf('=') : -1;
            String key = eq > 0 ? v.substring(0, eq) : v;
            if (valueOpts.contains(key)) {
                if (eq > 0) {
                    i++;
                } else {
                    if (i + 1 >= n || w.get(i + 1).live) return -1;
                    i += 2;
                }
                continue;
            }
            if (!v.startsWith("--") && v.length() > 2 && valueShort.indexOf(v.charAt(1)) >= 0) {
                i++;
                continue;
            }
            if (numeric && v.matches("-[0-9]+")) {
                i++;
                continue;
            }
            return -1;
        }
        for (int k = 0; k < positional && i < n; k++) {
            W d = w.get(i);
            if (d.live || !DURATION.matcher(d.v).matches()) return -1;
            i++;
        }
        return i;
    }

    // ---------------------------------------------------------------------------------------
    // Per-tool rules
    // ---------------------------------------------------------------------------------------

    private static final Pattern PY = Pattern.compile("^(?:python|pypy)[0-9.]*[tw]?$");
    /** A name ending in a dotted version (pip3.11, ruby3.2, tool2.0): treated with suspicion. */
    private static final Pattern VERSIONED = Pattern.compile("^.*[0-9]+(?:\\.[0-9]+)+[a-z]?$");
    private static final Pattern PERL = Pattern.compile("^perl[0-9.]*$");
    private static final Pattern RUBY = Pattern.compile("^ruby[0-9.]*$");
    private static final Pattern PHP = Pattern.compile("^php[0-9.]*$");
    private static final Pattern LUA = Pattern.compile("^(?:lua[0-9.]*|luajit[0-9.-]*)$");
    private static final Pattern PIP = Pattern.compile("^pip[0-9.]*$");
    private static final Set<String> SHELL_FAMILY = set("sh", "bash", "zsh", "dash", "ash", "ksh",
        "mksh", "rbash", "fish", "csh", "tcsh", "ksh93", "pdksh");
    private static final Set<String> STAGE_FILTERS = set("grep", "egrep", "fgrep", "rg", "head",
        "tail", "less", "more", "sort", "uniq", "wc", "cut", "tr", "nl", "column", "cat", "tee",
        "jq", "sed");
    private static final Set<String> OPTION_SENSITIVE = set("tar", "sort", "man", "ssh", "scp",
        "sftp", "rsync", "bsdtar", "find", "sed", "gsed", "awk", "gawk", "mawk", "nawk", "rg", "split");
    private static final Set<String> SUBSCRIPT_BUILTINS = set("let", "declare", "typeset", "local",
        "read", "printf", "readonly", "export", "unset", "test", "mapfile", "readarray");

    @Nullable
    private static String checkTool(
        @NonNull String name, @NonNull List<W> args, boolean stage, @NonNull State st,
        boolean bareName
    ) {
        String lname = name.toLowerCase(Locale.ROOT);
        if (stage) return filterCheck(lname, args);
        if (lname.equals("git")) {
            // git -c key=value and git <alias> are decided by the first two words.
            for (int k = 0; k < Math.min(2, args.size()); k++) {
                if (args.get(k).unq) return UNCHECKABLE;
            }
        }
        if (!stage && lname.equals("less") && unquotedInjectsOption(lname, args)) return OPTION_CODE;
        if (OPTION_SENSITIVE.contains(lname)) {
            for (W a : args) {
                if (a.unq) return UNCHECKABLE; // an unquoted expansion can inject options
            }
        }
        if (SUBSCRIPT_BUILTINS.contains(lname)) {
            for (W a : args) {
                if (a.v.indexOf('[') >= 0 && (a.v.contains("$(") || a.v.indexOf('`') >= 0)) {
                    return UNCHECKABLE; // arithmetic subscripts run command substitutions
                }
            }
        }
        // Interpreters and shells (rule 4).
        String interp = interpreterFamily(lname);
        if (interp != null) return interpreterCheck(interp, args);
        if (PIP.matcher(lname).matches()) return pipCheck(args, 0);
        // Any other name that ends in a dotted version is an interpreter or tool the app does
        // not know (python3.12 and pip3.11 are known above): it cannot be told apart from one.
        if (bareName && VERSIONED.matcher(lname).matches()
            && lname.replaceFirst("[0-9]*(?:\\.[0-9]+)+[a-z]?$", "").matches("[a-z]+")) {
            return SCRIPT_SOURCE;
        }
        switch (lname) {
            case "npm":
            case "pnpm":
            case "yarn":
                return jsPackageCheck(lname, args);
            case "bun":
                return bunCheck(args);
            case "deno":
                return denoCheck(args);
            case "npx":
            case "bunx":
            case "pnpx":
            case "uvx":
                return infoOnly(args) ? null : PACKAGE_SPEC;
            case "pipx":
                return args.size() == 1 && (args.get(0).v.equals("--version") || args.get(0).v.equals("list"))
                    ? null : PACKAGE_SPEC;
            case "uv":
                return uvCheck(args);
            case "poetry":
                return poetryCheck(args);
            case "gem":
                return gemCheck(args);
            case "cargo":
                return cargoCheck(args);
            case "go":
                return goCheck(args);
            case "git":
                return gitCheck(args);
            case "tar":
            case "bsdtar":
                return tarCheck(args);
            case "sort":
                return longOptionPrefix(args, 2, "compress-prog") ? OPTION_CODE : null;
            case "split":
                return longOptionPrefix(args, 1, "filter") ? OPTION_CODE : null;
            case "man":
                return manCheck(args);
            case "ssh":
                return sshCheck(args, false);
            case "scp":
            case "sftp":
                return sshCheck(args, true);
            case "rsync":
                return rsyncCheck(args);
            case "cp":
            case "mv":
            case "ln":
            case "install": {
                String lost = devNullLoss(lname, args);
                return lost != null ? lost : targetDirectoryCheck(args);
            }
            case "sed":
            case "gsed":
                return sedCheck(args, false);
            case "awk":
            case "gawk":
            case "mawk":
            case "nawk":
                return awkCheck(args);
            case "less":
            case "more":
                for (W a : args) {
                    if (a.v.startsWith("+") && a.v.indexOf('!') >= 0) return OPTION_CODE;
                }
                return null;
            case "cd":
            case "pushd":
            case "popd": {
                for (W a : args) {
                    String v = a.v;
                    if ((v.equals("-") && st.sawCd) || v.startsWith("~-") || v.startsWith("~+")) {
                        return UNCHECKABLE;
                    }
                }
                st.sawCd = true;
                return null;
            }
            case "mapfile":
            case "readarray":
                for (W a : args) {
                    if (a.v.startsWith("-") && !a.v.startsWith("--") && a.v.indexOf('C') > 0) {
                        return OPTION_CODE;
                    }
                }
                return null;
            case "enable":
            case "complete":
            case "bind":
            case "compgen":
                return UNCHECKABLE;
            case "export":
            case "declare":
            case "typeset":
            case "local":
            case "readonly":
                for (W a : args) {
                    if (isAssignment(a.v) && riskyAssignment(a.v)) return UNCHECKABLE;
                }
                return null;
            default:
                return null;
        }
    }

    /**
     * True when an unquoted expansion in the arguments of a tool that has a code-taking option
     * could be word-split into that option. Only rg, sort and sed are read this way (GNU option
     * permutation lets an option come after the files); less reads {@code +!cmd} only in its
     * leading words, before the first file name. Filters without such an option (grep, head, tail,
     * wc, cut, cat, jq ...) are not affected.
     */
    private static boolean unquotedInjectsOption(@NonNull String lname, @NonNull List<W> args) {
        boolean anywhere = lname.equals("rg") || lname.equals("sort") || lname.equals("sed")
            || lname.equals("gsed");
        boolean leading = lname.equals("less");
        if (!anywhere && !leading) return false;
        for (W a : args) {
            if (a.unq) return true;
            if (leading && !a.v.startsWith("-") && !a.v.startsWith("+")) return false;
        }
        return false;
    }

    /** True when the only arguments are version or help flags. */
    private static boolean infoOnly(@NonNull List<W> args) {
        if (args.size() != 1) return false;
        String v = args.get(0).v;
        return v.equals("--version") || v.equals("-v") || v.equals("-V") || v.equals("--help")
            || v.equals("-h");
    }

    /** True when some long option of args is an abbreviation (of at least min letters) of full. */
    private static boolean longOptionPrefix(@NonNull List<W> args, int min, @NonNull String... full) {
        for (W a : args) {
            String v = a.v;
            if (!v.startsWith("--") || v.length() <= 2) continue;
            int eq = v.indexOf('=');
            String opt = v.substring(2, eq > 0 ? eq : v.length());
            if (opt.length() < min) continue;
            for (String f : full) {
                if (f.startsWith(opt)) return true;
            }
        }
        return false;
    }

    // ---------------------------------------------------------------------------------------
    // Pipeline stages (rule 3)
    // ---------------------------------------------------------------------------------------

    @Nullable
    private static String filterCheck(@NonNull String lname, @NonNull List<W> args) {
        if (!STAGE_FILTERS.contains(lname)) return PIPE_STAGE;
        // An unquoted expansion is split into words by the shell, so it can carry an option that
        // runs a program (rg --pre, less +!, sort --compress-prog) past the checks below.
        if (unquotedInjectsOption(lname, args)) return OPTION_CODE;
        switch (lname) {
            case "rg":
                for (W a : args) {
                    String v = a.v;
                    if (v.startsWith("--")) {
                        int eq = v.indexOf('=');
                        String opt = v.substring(2, eq > 0 ? eq : v.length());
                        if ("pre".startsWith(opt) || opt.startsWith("hostname-bin")) return OPTION_CODE;
                    }
                }
                return null;
            case "less":
                for (W a : args) {
                    String v = a.v;
                    if ((v.startsWith("+") && v.indexOf('!') >= 0) || v.startsWith("-k")
                        || v.startsWith("--lesskey")) {
                        return OPTION_CODE;
                    }
                }
                return null;
            case "sort":
                return longOptionPrefix(args, 2, "compress-prog") ? OPTION_CODE : null;
            case "tee":
                for (W a : args) {
                    if (a.v.startsWith("-")) continue;
                    if (a.live || BabyActionCatalog.isProtectedPlace(a.v)) return PIPE_STAGE;
                }
                return null;
            case "jq":
                for (W a : args) {
                    String v = a.v;
                    if (v.startsWith("--from-file") || v.equals("--run-tests")) return OPTION_CODE;
                    if (v.matches("-[A-Za-z]+") && v.indexOf('f') > 0) return OPTION_CODE;
                }
                return null;
            case "sed":
                return sedCheck(args, true);
            default:
                return null;
        }
    }

    // ---------------------------------------------------------------------------------------
    // sed and awk
    // ---------------------------------------------------------------------------------------

    @Nullable
    private static String sedCheck(@NonNull List<W> args, boolean stage) {
        boolean haveScript = false;
        boolean literalRest = false;
        for (int i = 0; i < args.size(); i++) {
            String v = args.get(i).v;
            if (!literalRest && v.equals("--")) {
                literalRest = true;
                continue;
            }
            if (!literalRest && v.startsWith("--") && v.length() > 2) {
                int eq = v.indexOf('=');
                String opt = v.substring(2, eq > 0 ? eq : v.length());
                if ("in-place".startsWith(opt)) {
                    if (stage) return OPTION_CODE;
                } else if ("file".startsWith(opt)) {
                    return OPTION_CODE;
                } else if ("expression".startsWith(opt)) {
                    String script;
                    if (eq > 0) script = v.substring(eq + 1);
                    else if (i + 1 < args.size()) script = args.get(++i).v;
                    else return UNCHECKABLE;
                    haveScript = true;
                    if (!sedScriptOk(script)) return OPTION_CODE;
                } else if ("regexp-extended".startsWith(opt) || "quiet".startsWith(opt)
                    || "silent".startsWith(opt) || "null-data".startsWith(opt)
                    || "separate".startsWith(opt) || "unbuffered".startsWith(opt)
                    || "posix".startsWith(opt) || "debug".startsWith(opt)
                    || "sandbox".startsWith(opt) || "follow-symlinks".startsWith(opt)
                    || "binary".startsWith(opt) || "zero-terminated".startsWith(opt)
                    || "version".startsWith(opt) || "help".startsWith(opt)) {
                    continue;
                } else {
                    return UNCHECKABLE;
                }
                continue;
            }
            if (!literalRest && v.startsWith("-") && v.length() > 1) {
                for (int k = 1; k < v.length(); k++) {
                    char ch = v.charAt(k);
                    if ("nEerszubi".indexOf(ch) >= 0 && ch != 'e' && ch != 'i') continue;
                    if (ch == 'i') {
                        if (stage) return OPTION_CODE;
                        break; // the rest is the backup suffix
                    }
                    if (ch == 'e') {
                        String script;
                        if (k + 1 < v.length()) script = v.substring(k + 1);
                        else if (i + 1 < args.size()) script = args.get(++i).v;
                        else return UNCHECKABLE;
                        haveScript = true;
                        if (!sedScriptOk(script)) return OPTION_CODE;
                        break;
                    }
                    return OPTION_CODE; // -f and anything unknown
                }
                continue;
            }
            if (!haveScript) {
                haveScript = true;
                if (!sedScriptOk(v)) return OPTION_CODE;
            }
        }
        return null;
    }

    /**
     * True for a sed script made only of commands that cannot run a program or write a file.
     * The {@code e}, {@code w} and {@code W} commands, the {@code e} and {@code w} flags of
     * {@code s}, and every command not listed here make the script not ok.
     */
    static boolean sedScriptOk(@NonNull String sc) {
        int len = sc.length();
        int p = 0;
        while (p < len) {
            char c = sc.charAt(p);
            if (c == ' ' || c == '\t' || c == '\n' || c == ';' || c == '{' || c == '}') {
                p++;
                continue;
            }
            p = skipAddress(sc, p);
            if (p < 0) return false;
            if (p < len && sc.charAt(p) == ',') {
                p = skipAddress(sc, p + 1);
                if (p < 0) return false;
            }
            while (p < len && (sc.charAt(p) == ' ' || sc.charAt(p) == '!')) p++;
            if (p >= len) return true;
            char cmd = sc.charAt(p++);
            if (cmd == '{') continue; // a block: its commands are read by the next rounds
            switch (cmd) {
                case 's': {
                    if (p >= len) return false;
                    char d = sc.charAt(p++);
                    if (Character.isLetterOrDigit(d) || d == '\\' || d == ' ' || d == '\n') return false;
                    p = skipDelimited(sc, p, d);
                    if (p < 0) return false;
                    p = skipDelimited(sc, p, d);
                    if (p < 0) return false;
                    while (p < len) {
                        char f = sc.charAt(p);
                        if ("gpiImM0123456789".indexOf(f) >= 0) {
                            p++;
                        } else if (f == ';' || f == '}' || f == ' ' || f == '\t' || f == '\n') {
                            break;
                        } else {
                            return false; // e, w, W and anything unknown
                        }
                    }
                    break;
                }
                case 'y': {
                    if (p >= len) return false;
                    char d = sc.charAt(p++);
                    if (Character.isLetterOrDigit(d) || d == '\\' || d == ' ' || d == '\n') return false;
                    p = skipDelimited(sc, p, d);
                    if (p < 0) return false;
                    p = skipDelimited(sc, p, d);
                    if (p < 0) return false;
                    break;
                }
                case 'p': case 'd': case 'D': case 'n': case 'N': case 'g': case 'G': case 'h':
                case 'H': case 'x': case 'P': case '=': case 'z':
                    break;
                case 'l': case 'q': case 'Q':
                    while (p < len && Character.isDigit(sc.charAt(p))) p++;
                    break;
                case 'a': case 'i': case 'c':
                    while (p < len && sc.charAt(p) != '\n') p++;
                    break;
                default:
                    return false;
            }
            while (p < len && (sc.charAt(p) == ' ' || sc.charAt(p) == '\t')) p++;
            if (p < len && sc.charAt(p) != ';' && sc.charAt(p) != '}' && sc.charAt(p) != '\n') {
                return false;
            }
        }
        return true;
    }

    /** Skips a sed address at p; returns the index after it, or -1 for a form it cannot read. */
    private static int skipAddress(@NonNull String sc, int p) {
        int len = sc.length();
        while (p < len && sc.charAt(p) == ' ') p++;
        if (p >= len) return p;
        char c = sc.charAt(p);
        if (c == '/') {
            int q = skipDelimited(sc, p + 1, '/');
            if (q < 0) return -1;
            while (q < len && (sc.charAt(q) == 'I' || sc.charAt(q) == 'M')) q++;
            return q;
        }
        if (c == '\\') return -1;
        if (c == '$') return p + 1;
        if (Character.isDigit(c)) {
            while (p < len && (Character.isDigit(sc.charAt(p)) || sc.charAt(p) == '~')) p++;
            return p;
        }
        if (c == '+' || c == '~') {
            p++;
            while (p < len && Character.isDigit(sc.charAt(p))) p++;
            return p;
        }
        return p;
    }

    private static int skipDelimited(@NonNull String sc, int p, char d) {
        int len = sc.length();
        while (p < len) {
            char c = sc.charAt(p);
            if (c == '\\') {
                p += 2;
                continue;
            }
            if (c == d) return p + 1;
            p++;
        }
        return -1;
    }

    private static final Pattern AWK_EFFECTS = Pattern.compile(
        "\\b(?:system|getline)\\b|\\b(?:print|printf)\\b[^;}]*[>|]|@include|@load");

    @Nullable
    private static String awkCheck(@NonNull List<W> args) {
        for (int i = 0; i < args.size(); i++) {
            String v = args.get(i).v;
            if (v.startsWith("-")) {
                if (v.equals("-F") || v.equals("-v") || v.equals("--field-separator")) {
                    i++;
                    continue;
                }
                if (v.startsWith("-F") || v.startsWith("-v") || v.equals("-W") || v.equals("-b")
                    || v.equals("--posix") || v.equals("--traditional") || v.equals("--version")) {
                    continue;
                }
                return OPTION_CODE; // -f, -i, -e, -E, --source ... load or run more code
            }
            // the program text: a pipe or redirect after print, system() and getline run or write
            if (AWK_EFFECTS.matcher(v).find()) return OPTION_CODE;
            return null;
        }
        return null;
    }

    // ---------------------------------------------------------------------------------------
    // Interpreters and shells (rule 4)
    // ---------------------------------------------------------------------------------------

    @Nullable
    private static String interpreterFamily(@NonNull String lname) {
        if (SHELL_FAMILY.contains(lname)) return "shell";
        if (PY.matcher(lname).matches()) return "python";
        if (PERL.matcher(lname).matches()) return "perl";
        if (RUBY.matcher(lname).matches()) return "ruby";
        if (PHP.matcher(lname).matches()) return "php";
        if (LUA.matcher(lname).matches()) return "lua";
        switch (lname) {
            case "node": case "nodejs": case "nodemon": case "ts-node": case "tsx":
                return "node";
            case "rscript": return "rscript";
            case "julia": return "julia";
            case "tclsh": case "guile": return "bare";
            default: return null;
        }
    }

    /** Option tables of one interpreter family. */
    private static final class Spec {
        String codeShort = "";
        String valueShort = "";
        String noValueShort = "";
        String infoShort = "";
        Set<String> codeLong = set();
        Set<String> valueLong = set();
        /** Long options whose value is a module or script path (checked like a script). */
        Set<String> pathLong = set();
        Set<String> noValueLong = set();
        Set<String> infoLong = set();
        /** Long options accepted with an optional =value. */
        String[] eqLongPrefixes = new String[0];
        String pathShort = "";
    }

    private static final Map<String, Spec> SPECS = new HashMap<>();

    static {
        Spec py = new Spec();
        py.codeShort = "c";
        py.valueShort = "WXQ";
        py.noValueShort = "BbdEiIOPqsSuvx";
        py.infoShort = "Vh?";
        py.noValueLong = set("version", "help", "help-env", "help-xoptions", "help-all");
        py.infoLong = set("version", "help", "help-env", "help-xoptions", "help-all");
        py.valueLong = set("check-hash-based-pycs");
        SPECS.put("python", py);

        Spec node = new Spec();
        node.codeShort = "ep";
        node.valueShort = "rC";
        node.pathShort = "r";
        node.noValueShort = "c";
        node.infoShort = "vh";
        node.codeLong = set("eval", "print", "test", "run", "interactive");
        node.valueLong = set("conditions", "input-type", "title");
        node.pathLong = set("require", "import", "loader", "experimental-loader", "env-file");
        node.noValueLong = set("version", "help", "check", "watch", "no-warnings",
            "trace-warnings", "trace-deprecation", "enable-source-maps", "preserve-symlinks",
            "pending-deprecation", "throw-deprecation");
        node.infoLong = set("version", "help");
        node.eqLongPrefixes = new String[] {"experimental-", "no-", "max-", "trace-", "inspect",
            "stack-", "harmony", "enable-", "disable-", "use-", "heapsnapshot-", "report-",
            "watch-", "unhandled-rejections", "abort-"};
        SPECS.put("node", node);

        Spec perl = new Spec();
        perl.codeShort = "eEMm";
        perl.valueShort = "I";
        perl.noValueShort = "wWXtTUsSucvVh";
        perl.infoShort = "vVh";
        perl.noValueLong = set("version", "help");
        perl.infoLong = set("version", "help");
        SPECS.put("perl", perl);

        Spec ruby = new Spec();
        ruby.codeShort = "e";
        ruby.valueShort = "IrEKC";
        ruby.pathShort = "r";
        ruby.noValueShort = "wWdscvhy012";
        ruby.infoShort = "vh";
        ruby.noValueLong = set("version", "help", "verbose", "debug", "copyright");
        ruby.infoLong = set("version", "help", "copyright");
        ruby.eqLongPrefixes = new String[] {"disable", "enable", "jit", "yjit", "encoding",
            "external-encoding", "internal-encoding", "backtrace-limit"};
        SPECS.put("ruby", ruby);

        Spec php = new Spec();
        php.codeShort = "rRBEFf";
        php.valueShort = "dczSt";
        php.noValueShort = "nqvhiml";
        php.infoShort = "vhim";
        php.noValueLong = set("version", "help", "ini", "modules", "info");
        php.infoLong = set("version", "help", "ini", "modules", "info");
        php.valueLong = set("define");
        SPECS.put("php", php);

        Spec lua = new Spec();
        lua.codeShort = "e";
        lua.valueShort = "l";
        lua.noValueShort = "iEvW";
        lua.infoShort = "v";
        SPECS.put("lua", lua);

        Spec julia = new Spec();
        julia.codeShort = "eEL";
        julia.valueShort = "pt";
        julia.noValueShort = "qivh";
        julia.infoShort = "vh";
        julia.noValueLong = set("version", "help", "quiet", "interactive");
        julia.infoLong = set("version", "help");
        julia.eqLongPrefixes = new String[] {"project", "color", "check-bounds", "optimize",
            "threads", "procs", "startup-file", "history-file", "banner", "inline", "depwarn",
            "warn-overwrite", "compile", "math-mode"};
        SPECS.put("julia", julia);

        Spec rs = new Spec();
        rs.codeShort = "e";
        rs.noValueLong = set("verbose", "vanilla", "no-save", "no-restore", "no-environ",
            "no-site-file", "no-init-file", "save", "restore", "version", "help");
        rs.infoLong = set("version", "help");
        rs.eqLongPrefixes = new String[] {"default-packages"};
        SPECS.put("rscript", rs);

        SPECS.put("bare", new Spec());

        Spec sh = new Spec();
        sh.codeShort = "cC";
        sh.valueShort = "oO";
        sh.noValueShort = "exuvnfhlbBHrp";
        sh.noValueLong = set("version", "help", "login", "norc", "noprofile", "posix",
            "restricted", "noediting", "verbose");
        sh.infoLong = set("version", "help");
        SPECS.put("shell", sh);
    }

    @Nullable
    private static String interpreterCheck(@NonNull String family, @NonNull List<W> args) {
        Spec sp = SPECS.get(family);
        if (sp == null) return UNCHECKABLE;
        boolean info = false;
        boolean server = false;
        int i = 0;
        int n = args.size();
        while (i < n) {
            W a = args.get(i);
            String v = a.v;
            if (a.live) return SCRIPT_SOURCE; // a value the app cannot see
            if (v.equals("--")) {
                i++;
                break;
            }
            if (v.equals("-") || (v.startsWith("+") && v.length() > 1)) return SCRIPT_SOURCE;
            if (v.startsWith("--")) {
                int eq = v.indexOf('=');
                String opt = v.substring(2, eq > 0 ? eq : v.length());
                String val = eq > 0 ? v.substring(eq + 1) : null;
                if (sp.codeLong.contains(opt)) return SCRIPT_SOURCE;
                if (sp.pathLong.contains(opt)) {
                    if (val == null) {
                        if (i + 1 >= n || args.get(i + 1).live) return SCRIPT_SOURCE;
                        val = args.get(++i).v;
                    }
                    if (!scriptPathOk(val)) return SCRIPT_SOURCE;
                    i++;
                    continue;
                }
                if (sp.valueLong.contains(opt)) {
                    if (val == null) {
                        if (i + 1 >= n || args.get(i + 1).live) return SCRIPT_SOURCE;
                        val = args.get(++i).v;
                    }
                    if (!PLAIN_VALUE.matcher(val).matches()) return SCRIPT_SOURCE;
                    i++;
                    continue;
                }
                if (sp.noValueLong.contains(opt) && val == null) {
                    if (sp.infoLong.contains(opt)) info = true;
                    i++;
                    continue;
                }
                boolean prefixed = false;
                for (String p : sp.eqLongPrefixes) {
                    if (opt.startsWith(p) && (val == null || PLAIN_VALUE.matcher(val).matches())) {
                        prefixed = true;
                        break;
                    }
                }
                if (!prefixed) return SCRIPT_SOURCE;
                i++;
                continue;
            }
            if (v.startsWith("-") && v.length() > 1) {
                boolean consumedNext = false;
                for (int k = 1; k < v.length(); k++) {
                    char ch = v.charAt(k);
                    if (family.equals("python") && ch == 'm') {
                        String module = k + 1 < v.length() ? v.substring(k + 1)
                            : (i + 1 < n ? args.get(i + 1).v : null);
                        if (module == null || !MODULE_NAME.matcher(module).matches()) return SCRIPT_SOURCE;
                        if (module.equals("pip")) {
                            int from = k + 1 < v.length() ? i + 1 : i + 2;
                            return pipCheck(args, from);
                        }
                        return null; // python -m <module> runs a module by name, not stdin
                    }
                    if (sp.codeShort.indexOf(ch) >= 0) return SCRIPT_SOURCE;
                    if (sp.valueShort.indexOf(ch) >= 0) {
                        String val;
                        if (k + 1 < v.length()) {
                            val = v.substring(k + 1);
                        } else {
                            if (i + 1 >= n || args.get(i + 1).live) return SCRIPT_SOURCE;
                            val = args.get(i + 1).v;
                            consumedNext = true;
                        }
                        if (family.equals("php") && ch == 'S') server = true;
                        if (sp.pathShort.indexOf(ch) >= 0) {
                            if (!scriptPathOk(val)) return SCRIPT_SOURCE;
                        } else if (!PLAIN_VALUE.matcher(val).matches()) {
                            return SCRIPT_SOURCE;
                        }
                        break;
                    }
                    if (sp.noValueShort.indexOf(ch) >= 0 || sp.infoShort.indexOf(ch) >= 0) {
                        if (sp.infoShort.indexOf(ch) >= 0) info = true;
                        continue;
                    }
                    return SCRIPT_SOURCE; // unknown option: it may take a value or run code
                }
                i += consumedNext ? 2 : 1;
                continue;
            }
            break; // the script operand
        }
        if (i >= n) {
            return (info || server) ? null : SCRIPT_SOURCE; // no script: stdin or a REPL
        }
        W script = args.get(i);
        if (script.live || !scriptPathOk(script.v)) return SCRIPT_SOURCE;
        return null;
    }

    private static final Pattern MODULE_NAME = Pattern.compile("^[A-Za-z_][A-Za-z0-9_.]*$");
    private static final Pattern PLAIN_VALUE = Pattern.compile("^[A-Za-z0-9_.,=:/@%+-]+$");
    private static final Pattern PATH_CHARS = Pattern.compile("^[A-Za-z0-9_./+@%-]+$");

    /**
     * True for a plain relative or absolute file path that cannot be the standard input: no
     * expansions, no characters beyond the usual path ones, and not under /dev, /proc or /sys
     * after resolving {@code .}, {@code ..} and duplicate slashes. A relative or {@code ~} path
     * climbing out of the current folder is judged by what is left after the climb, because the
     * folder is not known (so {@code ../../../../dev/stdin} is /dev/stdin).
     */
    static boolean scriptPathOk(@NonNull String v) {
        String p = v;
        boolean abs = false;
        if (p.startsWith("~/")) {
            p = p.substring(2);
        } else if (p.startsWith("/")) {
            abs = true;
        } else if (p.startsWith("-")) {
            return false;
        }
        if (p.isEmpty() || !PATH_CHARS.matcher(p).matches()) return p.isEmpty() && v.equals("~/");
        List<String> parts = new ArrayList<>();
        int ups = 0;
        for (String seg : p.split("/", -1)) {
            if (seg.isEmpty() || seg.equals(".")) continue;
            if (seg.equals("..")) {
                if (!parts.isEmpty()) parts.remove(parts.size() - 1);
                else if (!abs) ups++;
                continue;
            }
            parts.add(seg);
        }
        // An absolute path is judged as it is. A relative or ~ path is judged only after a climb
        // out of the folder (its start is unknown), so dev/x.py is a file and ../../dev/stdin is not.
        if (!parts.isEmpty() && (abs || ups > 0)) {
            String first = parts.get(0);
            if (first.equals("dev") || first.equals("proc") || first.equals("sys")) return false;
        }
        return true;
    }

    // ---------------------------------------------------------------------------------------
    // Package managers (rule 5)
    // ---------------------------------------------------------------------------------------

    private static final Pattern REGISTRY_SPEC = Pattern.compile(
        "^(?:@[A-Za-z0-9][A-Za-z0-9._~-]*/)?[A-Za-z0-9][A-Za-z0-9._~-]*(?:@[A-Za-z0-9][A-Za-z0-9._^~-]*)?$");
    private static final Pattern PIP_SPEC = Pattern.compile(
        "^[A-Za-z0-9][A-Za-z0-9._-]*(?:\\[[A-Za-z0-9,._-]+\\])?(?:(?:==|>=|<=|~=|!=|>|<)[A-Za-z0-9.*+!_-]+)?$");
    private static final Pattern ARCHIVE_NAME = Pattern.compile(
        ".*\\.(?:tgz|tar|tar\\.gz|tar\\.bz2|tar\\.xz|zip|whl|egg|gz|bz2|xz|jar)$",
        Pattern.CASE_INSENSITIVE);
    private static final Pattern SCRIPT_NAME = Pattern.compile("^[A-Za-z0-9][A-Za-z0-9:_.-]*$");

    private static boolean registrySpec(@NonNull W a) {
        return !a.live && REGISTRY_SPEC.matcher(a.v).matches() && !ARCHIVE_NAME.matcher(a.v).matches();
    }

    private static final Set<String> JS_INSTALL_FLAGS = set("-g", "--global", "-D", "--save-dev",
        "--dev", "-S", "--save", "-E", "--save-exact", "--exact", "-O", "--save-optional", "-P",
        "--save-prod", "--no-save", "--no-audit", "--no-fund", "--legacy-peer-deps", "--silent",
        "--ignore-scripts", "--production", "--omit=dev", "--force", "--prefer-offline");

    @Nullable
    private static String jsPackageCheck(@NonNull String pm, @NonNull List<W> args) {
        if (args.isEmpty()) return null; // bare yarn installs, bare npm prints help
        String first = args.get(0).v;
        if (args.size() == 1 && (first.equals("--version") || first.equals("-v") || first.equals("-V"))) {
            return null;
        }
        if (first.startsWith("-") || args.get(0).live) return PACKAGE_SPEC;
        List<W> rest = args.subList(1, args.size());
        switch (first) {
            case "install": case "i":
                return jsInstall(rest);
            case "add":
                return pm.equals("npm") ? PACKAGE_SPEC : jsInstall(rest);
            case "ci":
                return pm.equals("npm") && rest.isEmpty() ? null : PACKAGE_SPEC;
            case "run": case "run-script":
                return jsRun(rest);
            case "start": case "test":
                return null;
            case "t":
                return pm.equals("npm") ? null : PACKAGE_SPEC;
            case "ls": case "list":
                for (W a : rest) {
                    if (a.live || !(a.v.equals("-g") || a.v.equals("--global") || a.v.equals("--json")
                        || a.v.equals("--all") || a.v.startsWith("--depth=") && PLAIN_VALUE.matcher(a.v).matches()
                        || registrySpec(a))) {
                        return PACKAGE_SPEC;
                    }
                }
                return null;
            case "init":
                return rest.size() == 1 && (rest.get(0).v.equals("-y") || rest.get(0).v.equals("--yes"))
                    ? null : PACKAGE_SPEC;
            case "dev": case "build": case "lint": case "serve": case "preview": case "watch":
                return pm.equals("npm") ? PACKAGE_SPEC : jsRun(rest);
            default:
                return PACKAGE_SPEC;
        }
    }

    @Nullable
    private static String jsInstall(@NonNull List<W> rest) {
        for (W a : rest) {
            String v = a.v;
            if (a.live) return PACKAGE_SPEC;
            if (v.startsWith("-")) {
                if (!JS_INSTALL_FLAGS.contains(v)) return PACKAGE_SPEC;
                continue;
            }
            if (!registrySpec(a)) return PACKAGE_SPEC;
        }
        return null;
    }

    @Nullable
    private static String jsRun(@NonNull List<W> rest) {
        int i = 0;
        while (i < rest.size() && (rest.get(i).v.equals("--silent") || rest.get(i).v.equals("-s")
            || rest.get(i).v.equals("--if-present"))) {
            i++;
        }
        if (i >= rest.size()) return null;
        W name = rest.get(i);
        if (name.live || !SCRIPT_NAME.matcher(name.v).matches()) return PACKAGE_SPEC;
        return null;
    }

    @Nullable
    private static String bunCheck(@NonNull List<W> args) {
        if (args.isEmpty()) return PACKAGE_SPEC;
        int i = 0;
        while (i < args.size() && (args.get(i).v.equals("--watch") || args.get(i).v.equals("--hot")
            || args.get(i).v.equals("--bun"))) {
            i++;
        }
        if (i >= args.size()) return PACKAGE_SPEC;
        W first = args.get(i);
        if (first.live) return PACKAGE_SPEC;
        if (args.size() == 1 && (first.v.equals("--version") || first.v.equals("-v"))) return null;
        List<W> rest = args.subList(i + 1, args.size());
        switch (first.v) {
            case "install": case "i": case "add":
                return jsInstall(rest);
            case "run": {
                if (rest.isEmpty()) return null;
                W name = rest.get(0);
                if (name.live || !PATH_OR_NAME.matcher(name.v).matches()) return PACKAGE_SPEC;
                if (name.v.indexOf('/') >= 0 && !scriptPathOk(name.v)) return PACKAGE_SPEC;
                return null;
            }
            case "start": case "test": case "dev": case "build":
                return null;
            default:
                if (first.v.startsWith("-")) return PACKAGE_SPEC;
                if (!scriptPathOk(first.v)) return PACKAGE_SPEC;
                return first.v.matches(".*\\.(?:js|mjs|cjs|ts|tsx|jsx)") || first.v.indexOf('/') >= 0
                    ? null : PACKAGE_SPEC;
        }
    }

    private static final Pattern PATH_OR_NAME = Pattern.compile("^[A-Za-z0-9_./:-]+$");

    @Nullable
    private static String denoCheck(@NonNull List<W> args) {
        if (args.isEmpty()) return PACKAGE_SPEC;
        W first = args.get(0);
        if (first.live) return PACKAGE_SPEC;
        List<W> rest = args.subList(1, args.size());
        switch (first.v) {
            case "--version": case "-V":
                return args.size() == 1 ? null : PACKAGE_SPEC;
            case "task":
                return !rest.isEmpty() && !rest.get(0).live && SCRIPT_NAME.matcher(rest.get(0).v).matches()
                    ? null : PACKAGE_SPEC;
            case "test": case "fmt": case "lint": case "check":
                for (W a : rest) {
                    if (a.live || !DENO_WORD.matcher(a.v).matches()) return PACKAGE_SPEC;
                }
                return null;
            case "run": {
                int i = 0;
                while (i < rest.size()) {
                    String v = rest.get(i).v;
                    if (rest.get(i).live) return PACKAGE_SPEC;
                    if (v.equals("-A") || v.equals("--allow-all") || v.equals("--watch")
                        || v.equals("--quiet") || v.equals("-q") || v.equals("--no-check")
                        || v.startsWith("--allow-") && DENO_WORD.matcher(v).matches()) {
                        i++;
                        continue;
                    }
                    break;
                }
                if (i >= rest.size()) return PACKAGE_SPEC;
                return scriptPathOk(rest.get(i).v) ? null : PACKAGE_SPEC;
            }
            default:
                return PACKAGE_SPEC;
        }
    }

    private static final Pattern DENO_WORD = Pattern.compile("^[A-Za-z0-9_.@/=,-]+$");

    @Nullable
    private static String pipCheck(@NonNull List<W> args, int from) {
        int n = args.size();
        if (from >= n) return PACKAGE_SPEC;
        W first = args.get(from);
        if (first.live) return PACKAGE_SPEC;
        if (n - from == 1 && (first.v.equals("--version") || first.v.equals("-V"))) return null;
        switch (first.v) {
            case "install": {
                boolean any = false;
                for (int i = from + 1; i < n; i++) {
                    W a = args.get(i);
                    String v = a.v;
                    if (a.live) return PACKAGE_SPEC;
                    if (v.startsWith("-")) {
                        if (v.equals("-U") || v.equals("--upgrade") || v.equals("--user")
                            || v.equals("-q") || v.equals("--quiet") || v.equals("--no-cache-dir")) {
                            continue;
                        }
                        if (v.equals("-r") || v.equals("--requirement")) {
                            if (i + 1 >= n || args.get(i + 1).live || !scriptPathOk(args.get(i + 1).v)) {
                                return PACKAGE_SPEC;
                            }
                            i++;
                            any = true;
                            continue;
                        }
                        return PACKAGE_SPEC;
                    }
                    if (!PIP_SPEC.matcher(v).matches() || ARCHIVE_NAME.matcher(v).matches()) {
                        return PACKAGE_SPEC;
                    }
                    any = true;
                }
                return any ? null : PACKAGE_SPEC;
            }
            case "list": case "freeze": case "check": case "help":
                return null;
            case "show": case "uninstall":
                for (int i = from + 1; i < n; i++) {
                    W a = args.get(i);
                    if (a.live) return PACKAGE_SPEC;
                    if (a.v.startsWith("-")) {
                        if (a.v.equals("-y") || a.v.equals("--yes")) continue;
                        return PACKAGE_SPEC;
                    }
                    if (!PIP_SPEC.matcher(a.v).matches() || ARCHIVE_NAME.matcher(a.v).matches()) {
                        return PACKAGE_SPEC;
                    }
                }
                return null;
            default:
                return PACKAGE_SPEC;
        }
    }

    @Nullable
    private static String uvCheck(@NonNull List<W> args) {
        if (args.isEmpty()) return PACKAGE_SPEC;
        String first = args.get(0).v;
        if (args.size() == 1 && (first.equals("--version") || first.equals("-V")
            || first.equals("sync") || first.equals("lock"))) {
            return null;
        }
        if (first.equals("pip")) return pipCheck(args, 1);
        if (first.equals("venv") && args.size() <= 2 && (args.size() == 1 || registrySpec(args.get(1)))) {
            return null;
        }
        return PACKAGE_SPEC;
    }

    @Nullable
    private static String poetryCheck(@NonNull List<W> args) {
        if (args.isEmpty()) return PACKAGE_SPEC;
        String first = args.get(0).v;
        if (args.size() == 1 && (first.equals("--version") || first.equals("install")
            || first.equals("show") || first.equals("lock") || first.equals("check"))) {
            return null;
        }
        if (first.equals("add") && args.size() > 1) {
            for (W a : args.subList(1, args.size())) {
                if (a.live || a.v.startsWith("-") || !PIP_SPEC.matcher(a.v).matches()
                    || ARCHIVE_NAME.matcher(a.v).matches()) {
                    return PACKAGE_SPEC;
                }
            }
            return null;
        }
        return PACKAGE_SPEC;
    }

    @Nullable
    private static String gemCheck(@NonNull List<W> args) {
        if (args.isEmpty()) return PACKAGE_SPEC;
        String first = args.get(0).v;
        if (args.size() == 1 && (first.equals("--version") || first.equals("list"))) return null;
        if (!first.equals("install") || args.size() < 2) return PACKAGE_SPEC;
        for (W a : args.subList(1, args.size())) {
            String v = a.v;
            if (a.live) return PACKAGE_SPEC;
            if (v.startsWith("-")) {
                if (v.equals("--user-install") || v.equals("--no-document") || v.equals("-N")) continue;
                return PACKAGE_SPEC;
            }
            if (!PIP_SPEC.matcher(v).matches() || ARCHIVE_NAME.matcher(v).matches()
                || v.endsWith(".gem")) {
                return PACKAGE_SPEC;
            }
        }
        return null;
    }

    private static final Set<String> CARGO_VERBS = set("build", "run", "test", "check", "fmt",
        "clippy", "clean", "new", "init", "doc", "bench");
    private static final Set<String> CARGO_FLAGS = set("--release", "-r", "--quiet", "-q",
        "--verbose", "-v", "--all", "--workspace", "--locked", "--lib", "--all-targets", "--");

    @Nullable
    private static String cargoCheck(@NonNull List<W> args) {
        if (args.isEmpty()) return PACKAGE_SPEC;
        String first = args.get(0).v;
        if (args.size() == 1 && (first.equals("--version") || first.equals("-V"))) return null;
        if (!CARGO_VERBS.contains(first)) return PACKAGE_SPEC;
        boolean afterDashes = false;
        for (int i = 1; i < args.size(); i++) {
            W a = args.get(i);
            if (a.live) return PACKAGE_SPEC;
            if (afterDashes) continue;
            String v = a.v;
            if (v.equals("--")) {
                afterDashes = true;
            } else if (v.equals("--bin") || v.equals("--example") || v.equals("-p")
                || v.equals("--package")) {
                if (++i >= args.size() || !PLAIN_VALUE.matcher(args.get(i).v).matches()) return PACKAGE_SPEC;
            } else if (v.startsWith("-")) {
                if (!CARGO_FLAGS.contains(v)) return PACKAGE_SPEC;
            } else if (!PATH_CHARS.matcher(v).matches()) {
                return PACKAGE_SPEC;
            }
        }
        return null;
    }

    private static final Set<String> GO_VERBS = set("build", "run", "test", "fmt", "vet", "version",
        "env");
    private static final Pattern GO_HOSTLIKE = Pattern.compile("^[A-Za-z0-9-]+\\.[A-Za-z]{2,}/.*");

    @Nullable
    private static String goCheck(@NonNull List<W> args) {
        if (args.isEmpty()) return PACKAGE_SPEC;
        String first = args.get(0).v;
        if (first.equals("mod") && args.size() >= 2 && args.get(1).v.equals("tidy") && args.size() == 2) {
            return null;
        }
        if (!GO_VERBS.contains(first)) return PACKAGE_SPEC;
        boolean afterDashes = false;
        for (int i = 1; i < args.size(); i++) {
            W a = args.get(i);
            String v = a.v;
            if (a.live) return PACKAGE_SPEC;
            if (afterDashes) continue;
            if (v.equals("--")) {
                afterDashes = true;
            } else if (v.equals("-o") || v.equals("-run")) {
                if (++i >= args.size() || !PLAIN_VALUE.matcher(args.get(i).v).matches()) return PACKAGE_SPEC;
            } else if (v.startsWith("-")) {
                if (!(v.equals("-v") || v.equals("-race") || v.equals("-short")
                    || v.matches("-count=[0-9]+"))) {
                    return PACKAGE_SPEC;
                }
            } else if (!PATH_CHARS.matcher(v).matches() || v.indexOf('@') >= 0
                || GO_HOSTLIKE.matcher(v).matches()) {
                return PACKAGE_SPEC;
            }
        }
        return null;
    }

    // ---------------------------------------------------------------------------------------
    // git, tar, man, ssh, rsync, cp family
    // ---------------------------------------------------------------------------------------

    private static final Set<String> GIT_CONFIG_READ_FLAGS = set("--list", "-l", "--get",
        "--get-all", "--get-regexp", "--name-only", "--show-origin", "--show-scope");
    private static final Set<String> GIT_CONFIG_SCOPE_FLAGS = set("--global", "--local",
        "--system", "--worktree", "--add", "--replace-all", "--unset", "--unset-all");
    private static final Pattern REMOTE_HELPER = Pattern.compile("^[A-Za-z0-9_+.-]+::.*");

    @Nullable
    private static String gitCheck(@NonNull List<W> args) {
        int i = 0;
        int n = args.size();
        while (i < n) {
            String v = args.get(i).v;
            if (args.get(i).live) return UNCHECKABLE;
            if (v.equals("--no-pager") || v.equals("-P") || v.equals("--version") || v.equals("--help")) {
                i++;
            } else if (v.equals("-C")) {
                if (i + 1 >= n || args.get(i + 1).live) return UNCHECKABLE;
                i += 2;
            } else if (v.startsWith("-")) {
                return OPTION_CODE; // -c key=value, --exec-path, --git-dir ... change what runs
            } else {
                break;
            }
        }
        if (i >= n) return null;
        String sub = args.get(i).v;
        List<W> rest = args.subList(i + 1, n);
        for (W a : rest) {
            if (REMOTE_HELPER.matcher(a.v).matches()) return OPTION_CODE; // ext::sh -c ...
        }
        if (gitDiscards(sub, rest)) return "git " + sub;
        switch (sub) {
            case "config":
                return gitConfigCheck(rest);
            case "rebase":
                for (W a : rest) {
                    if (a.v.startsWith("-x") || (a.v.startsWith("--ex") && "--exec".startsWith(
                        a.v.indexOf('=') > 0 ? a.v.substring(0, a.v.indexOf('=')) : a.v))) {
                        return OPTION_CODE;
                    }
                }
                return null;
            case "clone":
            case "fetch":
            case "pull":
            case "push":
            case "ls-remote":
            case "archive":
            case "submodule":
                if (longOptionPrefix(rest, 3, "upload-pack", "receive-pack", "exec", "config",
                    "template")) {
                    return OPTION_CODE;
                }
                if (sub.equals("clone") || sub.equals("ls-remote")) {
                    for (W a : rest) {
                        if (a.v.equals("-c") || a.v.startsWith("-u") && !a.v.startsWith("--")) {
                            return OPTION_CODE;
                        }
                    }
                }
                return null;
            default:
                return null;
        }
    }

    /**
     * True when this git subcommand throws away work (files, commits, branches or stashes).
     * Called after the global options are skipped, so {@code git -C dir reset --hard} is seen,
     * and on the words as written, because {@code branch -d} and {@code -D} differ.
     */
    private static boolean gitDiscards(@NonNull String sub, @NonNull List<W> args) {
        List<String> pos = new ArrayList<>();
        for (W a : args) if (!a.v.startsWith("-")) pos.add(a.v);
        switch (sub) {
            case "clean":
            case "gc":
            case "prune":
            case "filter-branch":
                return true;
            case "reset":
                return longOptionPrefix(args, 2, "hard");
            case "push":
                if (shortFlag(args, "fd") || longOptionPrefix(args, 3, "force", "force-with-lease",
                    "delete", "mirror", "prune")) {
                    return true;
                }
                for (String p : pos) if (p.startsWith("+") || p.startsWith(":")) return true;
                return false;
            case "checkout":
                if (shortFlag(args, "fB") || longOptionPrefix(args, 3, "force", "ours", "theirs")) {
                    return true;
                }
                // One named file is everyday work; the whole tree or several paths ask.
                for (String p : pos) if (isWholeTree(p)) return true;
                // checkout COMMIT PATH; with -b the second word is only the start point.
                return pos.size() >= 2 && !shortFlag(args, "b") && !longOptionPrefix(args, 5, "orphan");
            case "restore":
                // Unstaging is harmless, and one named file is treated like "checkout -- file".
                boolean staged = shortFlag(args, "S") || longOptionPrefix(args, 3, "staged");
                if (staged && !shortFlag(args, "W") && !longOptionPrefix(args, 4, "worktree")) {
                    return false;
                }
                for (String p : pos) if (isWholeTree(p)) return true;
                return pos.size() >= 2;
            case "switch":
                return shortFlag(args, "fC")
                    || longOptionPrefix(args, 3, "force", "force-create", "discard-changes");
            case "stash":
                return !pos.isEmpty() && (pos.get(0).equals("drop") || pos.get(0).equals("clear"));
            case "branch":
                return shortFlag(args, "DMCf") || longOptionPrefix(args, 3, "force");
            case "reflog":
                return !pos.isEmpty() && (pos.get(0).equals("expire") || pos.get(0).equals("delete"));
            case "update-ref":
                return shortFlag(args, "d");
            case "worktree":
                return !pos.isEmpty() && pos.get(0).equals("remove")
                    && (shortFlag(args, "f") || longOptionPrefix(args, 3, "force"));
            case "rm":
                return shortFlag(args, "rf") || longOptionPrefix(args, 3, "force");
            default:
                return false;
        }
    }

    /** True when a short option group (such as -uf) holds one of the letters. */
    private static boolean shortFlag(@NonNull List<W> args, @NonNull String letters) {
        for (W a : args) {
            String v = a.v;
            if (v.equals("--")) break;
            if (v.length() < 2 || v.charAt(0) != '-' || v.charAt(1) == '-') continue;
            for (int k = 1; k < v.length(); k++) {
                if (letters.indexOf(v.charAt(k)) >= 0) return true;
            }
        }
        return false;
    }

    private static boolean isWholeTree(@NonNull String path) {
        return path.equals(".") || path.equals("./") || path.equals(":/") || path.indexOf('*') >= 0;
    }

    /** Moving a file to /dev/null deletes it; copying /dev/null over a file empties it. */
    @Nullable
    private static String devNullLoss(@NonNull String name, @NonNull List<W> args) {
        List<String> pos = new ArrayList<>();
        for (W a : args) if (!a.v.startsWith("-")) pos.add(a.v);
        if (pos.size() < 2) return null;
        boolean toNull = pos.get(pos.size() - 1).equals("/dev/null");
        if (name.equals("mv")) return toNull ? "mv ... /dev/null" : null;
        if (name.equals("ln") || toNull) return null;
        return pos.subList(0, pos.size() - 1).contains("/dev/null") ? name + " /dev/null" : null;
    }

    @Nullable
    private static String gitConfigCheck(@NonNull List<W> args) {
        boolean read = false;
        List<String> pos = new ArrayList<>();
        for (W a : args) {
            String v = a.v;
            if (a.live) return UNCHECKABLE;
            if (GIT_CONFIG_READ_FLAGS.contains(v)) {
                read = true;
            } else if (GIT_CONFIG_SCOPE_FLAGS.contains(v)) {
                continue;
            } else if (v.startsWith("-")) {
                return OPTION_CODE; // --file, --edit, --add, --replace-all ...
            } else {
                pos.add(v);
            }
        }
        if (read || pos.isEmpty()) return null;
        // Writing a key that names a program (core.pager, core.sshCommand, alias with !, a
        // credential helper ...) runs code later. Scope flags and the new "set" syntax do not hide it.
        int at = 0;
        if (pos.get(0).equals("get") || pos.get(0).equals("list")) return null;
        if (pos.get(0).equals("set") || pos.get(0).equals("unset")) at = 1;
        if (at >= pos.size()) return OPTION_CODE;
        if (pos.size() - at == 1 && at == 0) return null; // git config <key>: a read
        String key = pos.get(at).toLowerCase(Locale.ROOT);
        if (BabyActionCatalog.GIT_DANGEROUS_CONFIG_KEY.matcher(key).matches()) return OPTION_CODE;
        if (key.startsWith("alias.") && pos.size() - at >= 2 && pos.get(at + 1).startsWith("!")) {
            return OPTION_CODE;
        }
        return null;
    }

    private static final String[] TAR_CODE_LONG = {"to-command", "use-compress-program",
        "checkpoint-action", "rsh-command", "info-script", "new-volume-script"};

    @Nullable
    private static String tarCheck(@NonNull List<W> args) {
        if (longOptionPrefix(args, 2, TAR_CODE_LONG)) return OPTION_CODE;
        for (int i = 0; i < args.size(); i++) {
            String v = args.get(i).v;
            if (v.startsWith("--")) {
                int eq = v.indexOf('=');
                String opt = v.substring(2, eq > 0 ? eq : v.length());
                if (opt.length() >= 3 && "directory".startsWith(opt)) {
                    String val = eq > 0 ? v.substring(eq + 1) : (i + 1 < args.size() ? args.get(++i).v : null);
                    if (val == null || directoryRisky(val, args.get(Math.min(i, args.size() - 1)))) {
                        return OPTION_CODE;
                    }
                }
                continue;
            }
            boolean oldStyle = i == 0 && !v.startsWith("-") && v.matches("[A-Za-z]+");
            if ((v.startsWith("-") && v.length() > 1) || oldStyle) {
                for (int k = v.startsWith("-") ? 1 : 0; k < v.length(); k++) {
                    char ch = v.charAt(k);
                    if (ch == 'I' || ch == 'F') return OPTION_CODE;
                    if (ch == 'C') {
                        String val = k + 1 < v.length() ? v.substring(k + 1)
                            : (i + 1 < args.size() ? args.get(++i).v : null);
                        if (val == null || directoryRisky(val, args.get(Math.min(i, args.size() - 1)))) {
                            return OPTION_CODE;
                        }
                        break;
                    }
                    if (ch == 'f' && k + 1 >= v.length()) {
                        i++; // the archive name is not an option
                        break;
                    }
                }
            }
        }
        return null;
    }

    private static boolean directoryRisky(@NonNull String value, @NonNull W word) {
        return word.live || value.indexOf('$') >= 0 || BabyActionCatalog.isProtectedPlace(value);
    }

    @Nullable
    private static String manCheck(@NonNull List<W> args) {
        if (longOptionPrefix(args, 3, "pager", "html", "browser")) return OPTION_CODE;
        for (W a : args) {
            if (a.v.startsWith("-P") || a.v.startsWith("-H") || a.v.startsWith("-B")) return OPTION_CODE;
        }
        return null;
    }

    @Nullable
    private static String sshCheck(@NonNull List<W> args, boolean wholeLine) {
        boolean seenHost = false;
        for (int i = 0; i < args.size(); i++) {
            String v = args.get(i).v;
            if (!v.startsWith("-") || v.length() == 1) {
                // ssh keeps reading options after the host name and stops at the remote command;
                // scp and sftp may take them anywhere, so every word is read.
                if (seenHost || !wholeLine) {
                    if (!wholeLine) break;
                    continue;
                }
                seenHost = true;
                continue;
            }
            if (v.startsWith("--")) continue;
            for (int k = 1; k < v.length(); k++) {
                char ch = v.charAt(k);
                if (ch == 'F' || ch == 'o' || ch == 'S') return OPTION_CODE;
                if ("BbcDEeIiJLlmOpPQRWw".indexOf(ch) >= 0) {
                    if (k + 1 >= v.length()) i++; // the value is the next word
                    break;
                }
            }
        }
        return null;
    }

    @Nullable
    private static String rsyncCheck(@NonNull List<W> args) {
        if (longOptionPrefix(args, 3, "rsh", "rsync-path", "config", "daemon")) return OPTION_CODE;
        for (W a : args) {
            String v = a.v;
            if (v.startsWith("-") && !v.startsWith("--") && v.indexOf('e') > 0) return OPTION_CODE;
        }
        return null;
    }

    @Nullable
    private static String targetDirectoryCheck(@NonNull List<W> args) {
        for (int i = 0; i < args.size(); i++) {
            String v = args.get(i).v;
            if (v.startsWith("--")) {
                int eq = v.indexOf('=');
                String opt = v.substring(2, eq > 0 ? eq : v.length());
                if (opt.length() >= 3 && "target-directory".startsWith(opt)) {
                    String val = eq > 0 ? v.substring(eq + 1) : (i + 1 < args.size() ? args.get(++i).v : null);
                    if (val == null || directoryRisky(val, args.get(Math.min(i, args.size() - 1)))) {
                        return OPTION_CODE;
                    }
                }
                continue;
            }
            if (v.startsWith("-") && v.length() > 1) {
                int t = v.indexOf('t', 1);
                if (t > 0) {
                    String val = t + 1 < v.length() ? v.substring(t + 1)
                        : (i + 1 < args.size() ? args.get(++i).v : null);
                    if (val == null || directoryRisky(val, args.get(Math.min(i, args.size() - 1)))) {
                        return OPTION_CODE;
                    }
                }
            }
        }
        return null;
    }
}
