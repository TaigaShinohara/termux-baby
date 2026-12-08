package com.termux.app.baby;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Persists an "install in progress" marker so the app can tell, after a
 * cancel, a timeout, a system kill or a full process death, that the package
 * database may have been left half-configured, and offer a one-tap repair.
 *
 * <p>Lifecycle: {@link #begin} when a package-touching run really starts,
 * {@link #end} when it reaches a terminal state, {@link #recoverAfterProcessDeath}
 * once at process start (a marker that is still set then means the process
 * died mid-run). All methods swallow storage errors: bookkeeping must never
 * break a run.
 */
public final class BabyInterruptedRunStore {

    /** Why a repair is being offered. */
    public enum Reason {
        /** The user stopped a package command. */
        CANCELLED,
        /** A package command hit its time limit. */
        TIMED_OUT,
        /** The app process died (swiped away, low memory, force stop) mid-run. */
        PROCESS_DIED,
        /** The system killed the command (exit 137/143). */
        KILLED_BY_SYSTEM,
        /** dpkg itself reported "was interrupted". */
        DPKG_INTERRUPTED
    }

    /** What the UI needs to show a repair banner. */
    public static final class RepairInfo {
        @NonNull
        public final Reason reason;
        @Nullable
        public final String sourceId;
        public final long atMs;

        RepairInfo(@NonNull Reason reason, @Nullable String sourceId, long atMs) {
            this.reason = reason;
            this.sourceId = sourceId;
            this.atMs = atMs;
        }
    }

    /**
     * Finishes a half-done package install and repairs missing dependencies.
     * Safe to run when nothing is wrong. {@code ;} (not {@code &&}) so the
     * second step still runs when the first has nothing to do. A bare
     * {@code dpkg} never reads {@code APT_CONFIG}, so the conffile policy
     * (keep the user's file, never ask) is passed explicitly; stdin is
     * {@code /dev/null} and {@code DEBIAN_FRONTEND=noninteractive} is set by
     * the executor, so nothing can block on a question.
     */
    public static final String REPAIR_COMMAND =
        "dpkg --force-confdef --force-confold --configure -a; apt-get -y --fix-broken install";

    /** Source id used for repair runs started by {@link BabyRunSessions#startRepair}. */
    public static final String REPAIR_SOURCE_ID = "baby_repair";

    private static final String PREFS = "baby_p1_run_marker";
    private static final String K_IN_PROGRESS = "in_progress";
    private static final String K_SOURCE = "ip_source";
    private static final String K_STARTED = "ip_started";
    private static final String K_REPAIR = "repair_needed";
    private static final String K_REASON = "repair_reason";
    private static final String K_REPAIR_SOURCE = "repair_source";
    private static final String K_REPAIR_AT = "repair_at";

    /** Programs that manage the Termux package database (matched as the command word). */
    private static final java.util.Set<String> DPKG_MANAGERS = new java.util.HashSet<>(
        java.util.Arrays.asList("pkg", "apt", "apt-get", "aptitude"));

    /** {@code pkg}/{@code apt} verbs that change installed packages (and can leave dpkg half-done). */
    private static final java.util.Set<String> DPKG_VERBS = new java.util.HashSet<>(
        java.util.Arrays.asList(
            "install", "reinstall", "upgrade", "update", "remove", "purge", "autoremove",
            "full-upgrade", "dist-upgrade", "add", "uninstall", "rem", "del", "rm", "autopurge",
            "auto-remove", "safe-upgrade",
            // Termux `pkg` short aliases (see `pkg help`): install, reinstall, uninstall,
            // upgrade, update.
            "i", "in", "ins", "rei", "un", "uni", "up", "upg", "upd"));

    /** Verbs apt refuses to finish while a package is still unconfigured. */
    private static final java.util.Set<String> CONFIGURING_VERBS = new java.util.HashSet<>(
        java.util.Arrays.asList(
            "install", "reinstall", "upgrade", "full-upgrade", "dist-upgrade", "safe-upgrade",
            "add", "i", "in", "ins", "rei", "up", "upg"));

    /** Options of pkg/apt/apt-get whose value is the next word (e.g. {@code -o X=Y}). */
    private static final java.util.Set<String> OPTIONS_WITH_VALUE = new java.util.HashSet<>(
        java.util.Arrays.asList("-o", "-c", "-t", "-a", "--option", "--config-file",
            "--target-release", "--host-architecture",
            // Round 6: the value of npm --prefix X / pnpm -C X / yarn --cwd X is not the verb.
            "--prefix", "--cwd", "--dir", "-C", "--workspace", "-w", "--filter", "-F"));

    /** {@code dpkg} options that install, configure or remove packages. */
    private static final java.util.Set<String> DPKG_OPTIONS = new java.util.HashSet<>(
        java.util.Arrays.asList(
            "-i", "--install", "--configure", "-r", "--remove", "-p", "--purge", "-P",
            "--unpack", "--triggers-only"));

    /** {@code proot-distro} verbs that change an installed distribution. */
    private static final java.util.Set<String> PROOT_VERBS = new java.util.HashSet<>(
        java.util.Arrays.asList("install", "remove", "reset", "restore", "rename", "backup"));

    /** Language package managers: slow to install, but they do not touch dpkg. */
    private static final java.util.Set<String> LANGUAGE_MANAGERS = new java.util.HashSet<>(
        java.util.Arrays.asList("npm", "pnpm", "yarn", "pip", "pip3", "pipx", "bun", "bundle"));
    private static final java.util.Set<String> LANGUAGE_INSTALL_VERBS = new java.util.HashSet<>(
        java.util.Arrays.asList(
            "install", "i", "add", "ci", "update", "upgrade", "up", "uninstall", "remove", "rm",
            "un", "rebuild", "dedupe", "download", "wheel", "link"));
    /**
     * Round 5 (final verification LOW-3): verbs that run a project script or a dev server through
     * a JavaScript tool ({@code npm run dev}, {@code npm start}, {@code yarn dev}, {@code pnpm run}).
     * Long-running, but never package commands.
     */
    private static final java.util.Set<String> SCRIPT_RUN_VERBS = new java.util.HashSet<>(
        java.util.Arrays.asList(
            "run", "run-script", "start", "restart", "dev", "serve", "build", "preview", "watch",
            "exec", "dlx", "x"));
    private static final java.util.Set<String> SCRIPT_RUNNERS = new java.util.HashSet<>(
        java.util.Arrays.asList("npm", "pnpm", "yarn", "bun", "bundle"));
    /** Build tools that routinely take minutes. */
    private static final java.util.Set<String> BUILD_PROGRAMS = new java.util.HashSet<>(
        java.util.Arrays.asList("make", "gmake", "cmake", "ninja", "cargo", "gradle", "gradlew",
            "mvn", "mvnw", "bazel", "meson",
            // Round 7 (LOW-3): compilers can take minutes on a big file.
            "gcc", "g++", "cc", "c++", "clang", "clang++", "rustc", "javac"));
    /** Round 7 (LOW-3): interactive sessions that stay open until the user leaves. */
    private static final java.util.Set<String> SESSION_PROGRAMS = new java.util.HashSet<>(
        java.util.Arrays.asList("ssh", "mosh", "telnet", "sftp", "screen", "tmux"));
    /**
     * Round 6: programs that serve or build a project. Long-running when given one of these
     * verbs (or none, for the ones that start by themselves).
     */
    private static final java.util.Map<String, java.util.Set<String>> LONG_PROGRAM_VERBS =
        new java.util.HashMap<>();
    private static final java.util.Set<String> START_BY_THEMSELVES = new java.util.HashSet<>(
        java.util.Arrays.asList("uvicorn", "gunicorn", "hypercorn", "daphne", "waitress-serve",
            "vite", "webpack", "parcel", "esbuild", "nodemon", "ts-node", "tsx", "livereload",
            // Round 7 (LOW-3): static and dev servers.
            "http-server", "live-server", "serve", "json-server", "browser-sync", "sirv",
            "docker-compose"));
    static {
        LONG_PROGRAM_VERBS.put("flask", verbs("run"));
        LONG_PROGRAM_VERBS.put("go", verbs("build", "run", "test", "install", "get", "mod", "generate"));
        LONG_PROGRAM_VERBS.put("next", verbs("dev", "build", "start", "export"));
        LONG_PROGRAM_VERBS.put("nuxt", verbs("dev", "build", "start", "generate"));
        LONG_PROGRAM_VERBS.put("deno", verbs("run", "task", "serve", "test", "install", "compile",
            "bundle"));
        LONG_PROGRAM_VERBS.put("hugo", verbs("server", "serve", "build"));
        LONG_PROGRAM_VERBS.put("jekyll", verbs("serve", "server", "s", "build", "b"));
        LONG_PROGRAM_VERBS.put("streamlit", verbs("run"));
        LONG_PROGRAM_VERBS.put("jupyter", verbs("notebook", "lab", "nbconvert", "server"));
        LONG_PROGRAM_VERBS.put("django-admin", verbs("runserver"));
        LONG_PROGRAM_VERBS.put("rails", verbs("server", "s", "new", "db:migrate"));
        LONG_PROGRAM_VERBS.put("mkdocs", verbs("serve", "build"));
        LONG_PROGRAM_VERBS.put("php", verbs("-s"));
        LONG_PROGRAM_VERBS.put("docker", verbs("compose", "build", "run", "pull", "up"));
        LONG_PROGRAM_VERBS.put("podman", verbs("compose", "build", "run", "pull", "up"));
    }

    private static java.util.Set<String> verbs(String... words) {
        return new java.util.HashSet<>(java.util.Arrays.asList(words));
    }
    /** {@code python -m <module>} servers and notebooks that keep running. */
    private static final java.util.Set<String> LONG_PYTHON_MODULES = new java.util.HashSet<>(
        java.util.Arrays.asList("http.server", "flask", "uvicorn", "gunicorn", "streamlit",
            "jupyter", "notebook", "jupyterlab", "mkdocs", "django", "aiohttp.web", "pytest"));
    private static final java.util.Set<String> SHELL_PROGRAMS = new java.util.HashSet<>(
        java.util.Arrays.asList("sh", "bash", "zsh", "dash", "ash", "ksh"));

    /** Words that may precede the real command in a segment. */
    private static final java.util.Set<String> COMMAND_PREFIXES = new java.util.HashSet<>(
        java.util.Arrays.asList(
            "sudo", "env", "command", "exec", "nohup", "time", "nice", "ionice", "stdbuf",
            "timeout", "builtin", "then", "do", "else", "elif", "if", "while", "until", "!",
            "xargs", "doas", "su-exec"));

    private static final Pattern SEGMENT_SPLIT = Pattern.compile("[;&|\\n(){}`]+");
    private static final Pattern ASSIGNMENT = Pattern.compile("^[a-z_][a-z0-9_]*=.*");

    /** Longer command lines are treated as long-running without being read. */
    private static final int MAX_CLASSIFIED_LENGTH = 20000;

    private BabyInterruptedRunStore() {
    }

    /**
     * True for commands that MODIFY packages and can therefore leave dpkg half-done when killed:
     * {@code pkg}/{@code apt}/{@code apt-get} {@code install|reinstall|upgrade|update|remove|purge|
     * autoremove|full-upgrade|dist-upgrade}, {@code dpkg -i|--configure|-r}, and
     * {@code proot-distro install|remove|reset}. Read-only verbs ({@code list}, {@code show},
     * {@code search}), {@code npm}/{@code pip}/{@code yarn} and dev servers are not package
     * commands: stopping them cannot corrupt the package database, so they get neither the stop
     * warning nor the Repair offer (see {@link #isLongRunningCommand} for their timeout).
     *
     * <p>The program must be in COMMAND position (start of the command, or after
     * {@code ; && || |} and an optional {@code sudo}/{@code env}/VAR=x prefix), so
     * {@code cat apt.txt}, {@code ls ~/pkg} or {@code echo npm} are not package commands.</p>
     */
    public static boolean isPackageCommand(@Nullable String command) {
        if (command == null) return false;
        for (String[] words : commandsOf(command)) {
            if (words == null) continue;
            String program = programName(words[0]);
            if (DPKG_MANAGERS.contains(program)) {
                String verb = firstVerb(words);
                if (verb != null && DPKG_VERBS.contains(verb)) return true;
            } else if (program.equals("dpkg")) {
                for (int i = 1; i < words.length; i++) {
                    if (DPKG_OPTIONS.contains(words[i])) return true;
                }
            } else if (program.equals("proot-distro")) {
                String verb = firstVerb(words);
                if (verb != null && PROOT_VERBS.contains(verb)) return true;
            }
        }
        return false;
    }

    /** True when success proves dpkg has no package left unconfigured. */
    private static boolean configuresPackages(@NonNull String command) {
        for (String[] words : commandsOf(command)) {
            if (words == null) continue;
            String program = programName(words[0]);
            if (DPKG_MANAGERS.contains(program)) {
                String verb = firstVerb(words);
                if (verb != null && CONFIGURING_VERBS.contains(verb)) return true;
            } else if (program.equals("dpkg")
                && java.util.Arrays.asList(words).contains("--configure")) {
                return true;
            }
        }
        return false;
    }

    /**
     * True for a long job that installs nothing (a server, a project script, a clone). It runs
     * outside the one-at-a-time queue, so it cannot hold every other run for half an hour.
     */
    static boolean runsBesideQueue(@NonNull String command) {
        if (command.length() > MAX_CLASSIFIED_LENGTH) return false;
        if (!isLongRunningCommand(command) || isPackageCommand(command)) return false;
        for (String[] words : commandsOf(command)) {
            if (words == null) continue;
            String program = programName(words[0]);
            if (program.startsWith("python") && words.length > 3 && "-m".equals(words[1])
                && words[2].startsWith("pip")) {
                return false;
            }
            if (LANGUAGE_MANAGERS.contains(program)) {
                String verb = firstVerb(words);
                if (verb == null ? program.equals("yarn") : LANGUAGE_INSTALL_VERBS.contains(verb)) {
                    return false;
                }
            }
        }
        return true;
    }

    /**
     * True when the command is likely to run for minutes and deserves the long timeout: every
     * package command, language package installs ({@code npm install}, {@code pip install},
     * {@code yarn}), and anything that runs a script ({@code bash x.sh}, {@code ./install.sh},
     * {@code curl ... | bash}) because such scripts usually install things. Round 5 adds what a
     * user starts on purpose and lets run: {@code npm run *}, {@code npm start}, {@code yarn dev},
     * {@code pnpm run}, {@code node file.js}, {@code python file.py}, {@code git clone} and
     * {@code make} (see {@link #isProjectRun}). Being long-running
     * does NOT make a command a package command: no stop warning, no Repair, unless the run's own
     * output shows dpkg was interrupted.
     */
    public static boolean isLongRunningCommand(@Nullable String command) {
        if (command == null) return false;
        // The danger gate asks about very long lines; do not scan a megabyte here (Round 6).
        if (command.length() > MAX_CLASSIFIED_LENGTH) return true;
        if (isPackageCommand(command)) return true;
        for (String[] words : commandsOf(command)) {
            if (words == null) continue;
            String program = programName(words[0]);
            if (LANGUAGE_MANAGERS.contains(program)) {
                String verb = firstVerb(words);
                // Bare `yarn` installs; `npm` / `pip` alone only print help.
                if (verb == null ? program.equals("yarn") : LANGUAGE_INSTALL_VERBS.contains(verb)) {
                    return true;
                }
                if (isProjectRun(program, words)) return true; // npm run dev, yarn start ...
            } else if (program.startsWith("python") && words.length > 3
                && "-m".equals(words[1]) && ("pip".equals(words[2]) || "pip3".equals(words[2]))) {
                String verb = firstVerb(java.util.Arrays.copyOfRange(words, 2, words.length));
                if (verb != null && LANGUAGE_INSTALL_VERBS.contains(verb)) return true;
            } else if (isProjectRun(program, words)) {
                return true; // npm run dev, node server.js, python app.py, git clone, make ...
            } else if (SHELL_PROGRAMS.contains(program)) {
                return true; // bash x.sh, sh install.sh, ... | bash
            } else if (words[0].startsWith("./") || words[0].startsWith("~/")
                || program.endsWith(".sh")) {
                return true; // ./install.sh
            }
        }
        return false;
    }

    /**
     * Round 5 (final verification LOW-3): commands a user starts on purpose that keep running or
     * take minutes, and so must not get the 20 second default: project scripts and dev servers
     * ({@code npm run *}, {@code npm start}, {@code yarn dev}, {@code pnpm run}, {@code npx x}),
     * {@code node file.js}, {@code python file.py} (and the usual {@code python -m} servers),
     * {@code git clone} and build tools such as {@code make}. They are long-running only: no stop
     * warning, no Repair (see {@link #isPackageCommand}); the runner sheet's button stays "Stop".
     */
    private static boolean isProjectRun(@NonNull String program, @NonNull String[] words) {
        if (SCRIPT_RUNNERS.contains(program)) {
            String verb = firstVerb(words);
            return verb != null && SCRIPT_RUN_VERBS.contains(verb);
        }
        if (program.equals("npx")) return true;
        if (SESSION_PROGRAMS.contains(program)) return true;
        if (BUILD_PROGRAMS.contains(program)) return true;
        if (START_BY_THEMSELVES.contains(program)) return true;
        java.util.Set<String> longVerbs = LONG_PROGRAM_VERBS.get(program);
        if (longVerbs != null) {
            if (program.equals("php")) {
                for (int k = 1; k < words.length; k++) {
                    if (words[k].equals("-s")) return true;
                    // Round 7 (LOW-3): php artisan serve, php bin/console server:run
                    if (words[k].equals("artisan") || words[k].endsWith("/console")) {
                        return k + 1 < words.length && words[k + 1].contains("serve");
                    }
                }
                return false;
            }
            String verb = firstVerb(words);
            return verb != null && longVerbs.contains(verb);
        }
        if (program.equals("git")) {
            for (int i = 1; i < words.length; i++) {
                String w = words[i];
                if (w.isEmpty()) continue;
                if (w.equals("-c") || w.equals("-C")) {
                    i++;
                    continue;
                }
                if (w.startsWith("-")) continue;
                return w.equals("clone");
            }
            return false;
        }
        boolean python = program.startsWith("python") || program.startsWith("pypy");
        boolean node = program.equals("node") || program.equals("nodejs");
        if (!python && !node) return false;
        for (int i = 1; i < words.length; i++) {
            String w = words[i];
            if (w.isEmpty()) continue;
            if (python && w.equals("-m")) {
                return i + 1 < words.length && LONG_PYTHON_MODULES.contains(words[i + 1]);
            }
            if (w.equals("-c") || w.equals("-e") || w.equals("-p") || w.equals("--eval")
                || w.equals("--print")) {
                return false; // inline code: judged by the danger gate, usually quick
            }
            if (w.equals("-r") || w.equals("--require") || w.equals("--import") || w.equals("-w")
                || w.equals("-x")) {
                i++; // option with a value
                continue;
            }
            if (w.startsWith("-")) continue;
            return true; // the script file
        }
        return false;
    }

    /**
     * The commands of a command line as word arrays (command word first), after dropping
     * prefixes such as {@code sudo}, {@code env}, {@code VAR=x}. Segments that hold no command
     * are null.
     */
    @NonNull
    private static java.util.List<String[]> commandsOf(@NonNull String command) {
        java.util.List<String[]> result = new java.util.ArrayList<>();
        for (String segment : SEGMENT_SPLIT.split(command.toLowerCase(Locale.US))) {
            String[] words = segment.trim().split("\\s+");
            int i = 0;
            while (i < words.length) {
                String word = words[i];
                if (word.isEmpty()) {
                    i++;
                } else if (ASSIGNMENT.matcher(word).matches()) {
                    i++;
                } else if (COMMAND_PREFIXES.contains(word)) {
                    i++;
                    // Options of the wrapper ("sudo -E", "nice -n 5", "env -i").
                    while (i < words.length
                        && (words[i].startsWith("-") || words[i].matches("[0-9.]+[smhd]?"))) {
                        i++; // also the number of `timeout 600 cmd` / `nice -n 5 cmd`
                    }
                } else {
                    break;
                }
            }
            if (i >= words.length) {
                result.add(null);
            } else {
                result.add(java.util.Arrays.copyOfRange(words, i, words.length));
            }
        }
        return result;
    }

    /** The first word after the program that is not an option, or null. */
    @Nullable
    private static String firstVerb(@NonNull String[] words) {
        for (int i = 1; i < words.length; i++) {
            String w = words[i];
            if (w.isEmpty()) continue;
            if (w.startsWith("-")) {
                // `apt-get -o Dpkg::Options::=x install y`: the option's value is not the verb.
                if (OPTIONS_WITH_VALUE.contains(w)) i++;
                continue;
            }
            return w.replaceAll("^[\"']+|[\"']+$", "");
        }
        return null;
    }

    /** {@code "$PREFIX/bin/pkg"} -> {@code pkg}. */
    @NonNull
    private static String programName(@NonNull String word) {
        String name = word.replaceAll("^[\"']+", "");
        int slash = name.lastIndexOf('/');
        if (slash >= 0) name = name.substring(slash + 1);
        int end = 0;
        while (end < name.length()) {
            char c = name.charAt(end);
            if (Character.isLetterOrDigit(c) || c == '-' || c == '_' || c == '.' || c == '+') end++; // g++, c++
            else break;
        }
        return name.substring(0, end);
    }

    public static void begin(@NonNull Context context, @NonNull BabyRunSession session) {
        if (!isPackageCommand(session.command)) return;
        try {
            prefs(context).edit()
                .putBoolean(K_IN_PROGRESS, true)
                .putString(K_SOURCE, session.sourceId)
                .putLong(K_STARTED, System.currentTimeMillis())
                .apply();
        } catch (Throwable ignored) {
        }
    }

    /**
     * Records the outcome of a finished run. Success clears everything;
     * stop/timeout/kill leaves a repair offer; a plain failure only clears
     * the in-progress flag (dpkg exited on its own, so it is consistent).
     */
    public static void end(
        @NonNull Context context, @NonNull BabyRunSession session, boolean otherRunsActive
    ) {
        if (!isPackageCommand(session.command)) return;
        try {
            SharedPreferences.Editor editor = prefs(context).edit();
            // Another package run is still live: keep the process-death
            // marker armed for it.
            if (!otherRunsActive) editor.putBoolean(K_IN_PROGRESS, false);
            BabyRunSession.State state = session.getState();
            BabyCommandExecutor.ExecutionResult result = session.getResult();
            if (state == BabyRunSession.State.SUCCESS) {
                // `pkg update` or `remove` succeeding says nothing about a half-configured
                // package: only a run that configures, or a retry of the broken one, clears it.
                String broken = prefs(context).getString(K_REPAIR_SOURCE, null);
                if (configuresPackages(session.command)
                    || (broken != null && broken.equals(session.sourceId))) {
                    editor.putBoolean(K_REPAIR, false);
                }
            } else if (state == BabyRunSession.State.CANCELLED) {
                setRepair(editor, Reason.CANCELLED, session.sourceId);
            } else if (result != null && result.timedOut) {
                setRepair(editor, Reason.TIMED_OUT, session.sourceId);
            } else if (result != null) {
                BabyErrorTranslator.ErrorCategory category =
                    BabyErrorTranslator.classify(result).category;
                if (category == BabyErrorTranslator.ErrorCategory.DPKG_INTERRUPTED) {
                    setRepair(editor, Reason.DPKG_INTERRUPTED, session.sourceId);
                } else if (category == BabyErrorTranslator.ErrorCategory.KILLED_BY_SYSTEM) {
                    setRepair(editor, Reason.KILLED_BY_SYSTEM, session.sourceId);
                }
            }
            editor.apply();
        } catch (Throwable ignored) {
        }
    }

    /** Call once when the process starts: a leftover marker means it died mid-run. */
    public static void recoverAfterProcessDeath(@NonNull Context context) {
        try {
            SharedPreferences prefs = prefs(context);
            if (!prefs.getBoolean(K_IN_PROGRESS, false)) return;
            SharedPreferences.Editor editor = prefs.edit();
            setRepair(editor, Reason.PROCESS_DIED, prefs.getString(K_SOURCE, null));
            editor.putBoolean(K_IN_PROGRESS, false);
            editor.apply();
        } catch (Throwable ignored) {
        }
    }

    /** The pending repair offer, or null when the package state is believed fine. */
    @Nullable
    public static RepairInfo getPendingRepair(@NonNull Context context) {
        try {
            SharedPreferences prefs = prefs(context);
            if (!prefs.getBoolean(K_REPAIR, false)) return null;
            Reason reason;
            try {
                reason = Reason.valueOf(prefs.getString(K_REASON, Reason.PROCESS_DIED.name()));
            } catch (IllegalArgumentException e) {
                reason = Reason.PROCESS_DIED;
            }
            return new RepairInfo(
                reason, prefs.getString(K_REPAIR_SOURCE, null), prefs.getLong(K_REPAIR_AT, 0L));
        } catch (Throwable t) {
            return null;
        }
    }

    /** The user dismissed the repair offer, or a repair finished. */
    public static void clearRepair(@NonNull Context context) {
        try {
            prefs(context).edit().putBoolean(K_REPAIR, false).apply();
        } catch (Throwable ignored) {
        }
    }

    private static void setRepair(
        @NonNull SharedPreferences.Editor editor, @NonNull Reason reason, @Nullable String source) {
        editor.putBoolean(K_REPAIR, true)
            .putString(K_REASON, reason.name())
            .putString(K_REPAIR_SOURCE, source)
            .putLong(K_REPAIR_AT, System.currentTimeMillis());
    }

    @NonNull
    private static SharedPreferences prefs(@NonNull Context context) {
        return context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}
