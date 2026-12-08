package com.termux.app.baby;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.termux.shared.termux.TermuxConstants;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * Asks an AI CLI that is already installed in the app (Claude Code, Gemini CLI,
 * OpenCode) for one short line, headless and read-only. Nothing is installed or
 * configured here: no CLI, no login, no network or a slow answer all end in
 * {@code null}, and the caller keeps its offline name.
 *
 * <p>The prompt travels in an environment variable, never in the shell text, so
 * the command line the user typed cannot be interpreted by the shell.
 */
final class BabySessionAiRunner {

    interface Callback {
        /** Called on the main thread. {@code rawOutput} is {@code null} if no AI answered. */
        void onResult(@Nullable String rawOutput);
    }

    static final int TIMEOUT_SECONDS = 25;
    private static final int MAX_OUTPUT_BYTES = 4096;
    private static final String PROMPT_ENV = "BABY_SESSION_NAME_PROMPT";
    private static final String LOG_TAG = "BabySessionAiRunner";

    /** Preference order; each entry is {binary, headless command that reads $PROMPT_ENV}. */
    private static final String[][] AGENTS = {
        {"claude", "DISABLE_AUTOUPDATER=1 USE_BUILTIN_RIPGREP=0 claude -p \"$" + PROMPT_ENV + "\""
            + " --max-turns 1 --disallowedTools Bash,Edit,Write,WebFetch,WebSearch,NotebookEdit"},
        {"gemini", "gemini -p \"$" + PROMPT_ENV + "\""},
        {"opencode", "opencode run \"$" + PROMPT_ENV + "\""},
    };

    // One at a time: a name is a nicety, never worth stacking up AI processes.
    private static final ExecutorService POOL = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "baby-session-namer");
        t.setDaemon(true);
        return t;
    });

    private final Context appContext;
    private final android.os.Handler mainHandler = new android.os.Handler(android.os.Looper.getMainLooper());

    BabySessionAiRunner(@NonNull Context context) {
        this.appContext = context.getApplicationContext();
    }

    /** First installed agent, or {@code null}. */
    @Nullable
    private static String[] pickAgent() {
        File bin = new File(TermuxConstants.TERMUX_PREFIX_DIR, "bin");
        File shell = new File(bin, "bash");
        if (!shell.canExecute()) return null;
        for (String[] agent : AGENTS) {
            if (new File(bin, agent[0]).exists()) return agent;
        }
        return null;
    }

    void ask(@NonNull String prompt, @NonNull Callback callback) {
        try {
            POOL.execute(() -> {
                String out = null;
                try {
                    out = run(prompt);
                } catch (Throwable t) {
                    com.termux.shared.logger.Logger.logDebug(LOG_TAG, "AI naming failed: " + t.getClass().getSimpleName());
                }
                final String result = out;
                mainHandler.post(() -> callback.onResult(result));
            });
        } catch (Throwable rejected) {
            mainHandler.post(() -> callback.onResult(null));
        }
    }

    @Nullable
    private String run(@NonNull String prompt) throws Exception {
        String[] agent = pickAgent();
        if (agent == null) return null;

        File bin = new File(TermuxConstants.TERMUX_PREFIX_DIR, "bin");
        File tmp = new File(TermuxConstants.TERMUX_PREFIX_DIR, "tmp");
        // A scratch directory with nothing in it: the AI has no project to wander into.
        File workDir = new File(tmp, "baby-session-namer");
        if (!workDir.isDirectory() && !workDir.mkdirs()) return null;

        ProcessBuilder pb = new ProcessBuilder(new File(bin, "bash").getAbsolutePath(), "-c", agent[1]);
        pb.directory(workDir);
        pb.redirectErrorStream(false);
        Map<String, String> env = pb.environment();
        try {
            Map<String, String> termuxEnv = new com.termux.shared.termux.shell.command.environment
                .TermuxShellEnvironment().getEnvironment(appContext, false);
            if (termuxEnv != null) {
                for (Map.Entry<String, String> e : termuxEnv.entrySet()) {
                    if (e.getKey() != null && e.getValue() != null) env.put(e.getKey(), e.getValue());
                }
            }
        } catch (Throwable ignored) {
            // Minimal environment below is still enough for a PATH lookup.
        }
        env.put("PREFIX", TermuxConstants.TERMUX_PREFIX_DIR_PATH);
        env.put("HOME", TermuxConstants.TERMUX_HOME_DIR_PATH);
        env.put("TMPDIR", tmp.getAbsolutePath());
        env.put("PATH", bin.getAbsolutePath() + ":/system/bin");
        env.put("TERM", "dumb");
        env.put("LANG", "en_US.UTF-8");
        File termuxExec = new File(new File(TermuxConstants.TERMUX_PREFIX_DIR, "lib"), "libtermux-exec.so");
        if (termuxExec.isFile()) env.put("LD_PRELOAD", termuxExec.getAbsolutePath());
        env.put(PROMPT_ENV, prompt);

        Process process = pb.start();
        try {
            process.getOutputStream().close(); // no stdin: never wait for an answer nobody can give
            Thread err = new Thread(() -> drain(process.getErrorStream()), "baby-session-namer-err");
            err.setDaemon(true);
            err.start();
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            Thread reader = new Thread(() -> {
                try (InputStream in = process.getInputStream()) {
                    byte[] buf = new byte[1024];
                    int n;
                    while ((n = in.read(buf)) > 0) {
                        if (out.size() < MAX_OUTPUT_BYTES) out.write(buf, 0, Math.min(n, MAX_OUTPUT_BYTES - out.size()));
                    }
                } catch (Exception ignored) {
                    // Process killed or stream closed.
                }
            }, "baby-session-namer-out");
            reader.setDaemon(true);
            reader.start();

            // Process.waitFor(timeout) is API 26; minSdk is 21, so poll.
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(TIMEOUT_SECONDS);
            Integer exit = null;
            while (exit == null && System.nanoTime() < deadline) {
                try {
                    exit = process.exitValue();
                } catch (IllegalThreadStateException stillRunning) {
                    Thread.sleep(100);
                }
            }
            if (exit == null || exit != 0) return null;
            reader.join(1000);
            return out.toString("UTF-8");
        } finally {
            process.destroy(); // API 1; destroyForcibly() is API 26 only
        }
    }

    private static void drain(@NonNull InputStream in) {
        try (InputStream s = in) {
            byte[] buf = new byte[1024];
            while (s.read(buf) > 0) {
                // discard
            }
        } catch (Exception ignored) {
            // Stream closed.
        }
    }
}
