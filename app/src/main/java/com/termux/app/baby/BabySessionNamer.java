package com.termux.app.baby;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Pure logic for naming a terminal session after its first command.
 *
 * <p>Three jobs, all free of Android types so they run in plain JUnit:
 * <ol>
 *   <li>{@link #redact} hides secret-looking strings (tokens, passwords, keys, URL
 *   credentials) before the command goes anywhere near an AI prompt or a name.</li>
 *   <li>{@link #fallbackName} builds an offline name from the program and its first
 *   plain argument, never from flags or secret-looking values.</li>
 *   <li>{@link #cleanAiName} turns raw AI output into a short, single-line name, and
 *   throws it away if it echoes anything that was redacted.</li>
 * </ol>
 */
public final class BabySessionNamer {

    /** Longest name shown in the session list / chip, in code points. */
    public static final int MAX_NAME_LENGTH = 20;
    /** Longest command text ever handed to an AI. */
    static final int MAX_PROMPT_COMMAND_LENGTH = 300;
    static final String MASK = "***";

    private BabySessionNamer() {
    }

    /** Result of {@link #redact}: the safe text plus the raw secrets that were removed. */
    public static final class Redacted {
        @NonNull public final String text;
        @NonNull public final List<String> secrets;

        Redacted(@NonNull String text, @NonNull List<String> secrets) {
            this.text = text;
            this.secrets = secrets;
        }
    }

    private static final String SECRET_WORDS =
        "pass(?:word|wd)?|pwd|secret|token|api[_-]?key|apikey|auth|credential|private[_-]?key|access[_-]?key";

    // NAME=value where NAME looks like a secret (API_KEY=..., --token=..., ?access_token=...).
    private static final Pattern ASSIGNMENT = Pattern.compile(
        "(?i)([A-Za-z0-9_.-]*(?:" + SECRET_WORDS + ")[A-Za-z0-9_.-]*=)(\"[^\"]*\"|'[^']*'|[^\\s&\"']+)");
    // --password foo / --token foo (value as the next word)
    private static final Pattern SECRET_FLAG = Pattern.compile(
        "(?i)(--?(?:" + SECRET_WORDS + "|bearer)\\s+)(\"[^\"]*\"|'[^']*'|[^\\s\"']+)");
    // curl -u user:pass / --user user:pass
    private static final Pattern USER_FLAG = Pattern.compile(
        "(?i)(\\s(?:-u|--user|--proxy-user)\\s+)(\"[^\"]*\"|'[^']*'|\\S+)");
    // Authorization: Bearer xxx / Bearer xxx
    private static final Pattern AUTH_HEADER = Pattern.compile(
        "(?i)((?:authorization:\\s*(?:bearer|basic|token)?|\\bbearer)\\s+)([^\\s\"']+)");
    // https://user:pass@host
    private static final Pattern URL_CREDENTIALS = Pattern.compile(
        "(://[^/\\s:@]+:)([^/\\s@]+)(@)");
    // Well-known token shapes, whatever flag they are passed with.
    private static final Pattern TOKEN_SHAPE = Pattern.compile(
        "\\b(?:sk-[A-Za-z0-9_-]{16,}|gh[pousr]_[A-Za-z0-9]{20,}|github_pat_[A-Za-z0-9_]{20,}"
            + "|xox[abprs]-[A-Za-z0-9-]{10,}|AKIA[0-9A-Z]{16}|AIza[0-9A-Za-z_-]{30,}"
            + "|eyJ[A-Za-z0-9_-]{8,}\\.[A-Za-z0-9_-]{8,}(?:\\.[A-Za-z0-9_-]*)?)");
    // Any long unbroken letters+digits blob (hashes, base64 keys).
    private static final Pattern LONG_BLOB = Pattern.compile("[A-Za-z0-9+_-]{32,}={0,2}");
    // mysql -pSECRET (attached password), only for the clients that use that form.
    private static final Pattern MYSQL_PASSWORD = Pattern.compile("(?i)(\\s-p)(\\S+)");
    private static final Pattern MYSQL_PROGRAM = Pattern.compile("(?i)^\\s*(?:sudo\\s+)?(?:mysql|mysqldump|mysqladmin|mariadb)\\b.*");

    /** Replaces secret-looking text with {@code ***} and reports what was removed. */
    @NonNull
    public static Redacted redact(@Nullable String command) {
        List<String> secrets = new ArrayList<>();
        if (command == null) return new Redacted("", secrets);
        String text = command.trim();

        text = replaceGroup2(ASSIGNMENT, text, secrets);
        text = replaceGroup2(SECRET_FLAG, text, secrets);
        text = replaceGroup2(USER_FLAG, text, secrets);
        text = replaceGroup2(AUTH_HEADER, text, secrets);
        text = replaceUrlCredentials(text, secrets);
        if (MYSQL_PROGRAM.matcher(text).matches()) {
            text = replaceGroup2(MYSQL_PASSWORD, text, secrets);
        }
        text = replaceWhole(TOKEN_SHAPE, text, secrets);
        text = replaceLongBlobs(text, secrets);
        return new Redacted(text, secrets);
    }

    private static void addSecret(@NonNull List<String> secrets, @NonNull String raw) {
        String s = raw;
        if (s.length() >= 2 && (s.startsWith("\"") && s.endsWith("\"") || s.startsWith("'") && s.endsWith("'"))) {
            s = s.substring(1, s.length() - 1);
        }
        if (s.length() >= 3 && !s.equals(MASK)) secrets.add(s);
    }

    private static String replaceGroup2(Pattern p, String text, List<String> secrets) {
        Matcher m = p.matcher(text);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            String value = m.group(2);
            if (MASK.equals(value)) {
                m.appendReplacement(sb, Matcher.quoteReplacement(m.group()));
                continue;
            }
            addSecret(secrets, value);
            m.appendReplacement(sb, Matcher.quoteReplacement(m.group(1) + MASK));
        }
        m.appendTail(sb);
        return sb.toString();
    }

    private static String replaceUrlCredentials(String text, List<String> secrets) {
        Matcher m = URL_CREDENTIALS.matcher(text);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            addSecret(secrets, m.group(2));
            m.appendReplacement(sb, Matcher.quoteReplacement(m.group(1) + MASK + m.group(3)));
        }
        m.appendTail(sb);
        return sb.toString();
    }

    private static String replaceWhole(Pattern p, String text, List<String> secrets) {
        Matcher m = p.matcher(text);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            addSecret(secrets, m.group());
            m.appendReplacement(sb, MASK);
        }
        m.appendTail(sb);
        return sb.toString();
    }

    private static String replaceLongBlobs(String text, List<String> secrets) {
        Matcher m = LONG_BLOB.matcher(text);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            String blob = m.group();
            boolean hasDigit = false;
            boolean hasLetter = false;
            for (int i = 0; i < blob.length(); i++) {
                char c = blob.charAt(i);
                if (Character.isDigit(c)) hasDigit = true;
                else if (Character.isLetter(c)) hasLetter = true;
            }
            if (hasDigit && hasLetter) {
                addSecret(secrets, blob);
                m.appendReplacement(sb, MASK);
            } else {
                m.appendReplacement(sb, Matcher.quoteReplacement(blob));
            }
        }
        m.appendTail(sb);
        return sb.toString();
    }

    // ---------------------------------------------------------------- fallback

    private static final Set<String> WRAPPERS = new HashSet<>(Arrays.asList(
        "sudo", "env", "time", "nohup", "command", "exec", "nice", "builtin"));
    private static final Set<String> SUBCOMMAND_TOOLS = new HashSet<>(Arrays.asList(
        "git", "npm", "pnpm", "yarn", "pkg", "apt", "apt-get", "pip", "pip3", "cargo",
        "docker", "go", "gradle", "gradlew", "make", "termux-setup-storage"));
    private static final Pattern SUBCOMMAND = Pattern.compile("[A-Za-z][A-Za-z0-9_.-]{0,15}");

    /**
     * Offline name from the first command: its program plus either the subcommand
     * ({@code git status}) or the first plain argument's last path part
     * ({@code vim notes.txt}). Flags and anything secret-looking are never used.
     *
     * @return the name, or {@code null} when the line holds no usable command.
     */
    @Nullable
    public static String fallbackName(@Nullable String command) {
        Redacted redacted = redact(command);
        String[] tokens = redacted.text.split("\\s+");
        int i = 0;
        // Leading VAR=value assignments and wrappers (sudo, env, time ...).
        while (i < tokens.length) {
            String t = tokens[i];
            if (t.isEmpty() || t.indexOf('=') > 0 && !t.startsWith("-") && !t.contains("/")
                || WRAPPERS.contains(t)) {
                i++;
            } else {
                break;
            }
        }
        if (i >= tokens.length) return null;

        String program = lastPathPart(tokens[i]);
        if (program.isEmpty() || program.contains(MASK) || !isPlainWord(program)) return null;
        i++;

        String arg = null;
        for (; i < tokens.length; i++) {
            String t = tokens[i];
            if (t.isEmpty() || t.startsWith("-")) continue;
            if (t.contains(MASK) || t.indexOf('=') >= 0 || t.startsWith("$")
                || t.contains("|") || t.contains(";") || t.contains("&") || t.contains(">")
                || t.contains("<") || t.contains("`")) break;
            String candidate;
            if (t.contains("://")) {
                candidate = hostOf(t);
            } else if (SUBCOMMAND_TOOLS.contains(program.toLowerCase(Locale.ROOT))) {
                candidate = SUBCOMMAND.matcher(t).matches() ? t : null;
            } else {
                candidate = lastPathPart(t);
            }
            if (candidate != null && isPlainWord(candidate)) arg = candidate;
            break;
        }
        String name = arg == null ? program : program + " " + arg;
        return truncate(name);
    }

    private static boolean isPlainWord(@NonNull String s) {
        if (s.isEmpty()) return false;
        for (int i = 0; i < s.length(); ) {
            int cp = s.codePointAt(i);
            if (Character.isISOControl(cp) || cp == '\'' || cp == '"') return false;
            i += Character.charCount(cp);
        }
        return true;
    }

    @NonNull
    private static String lastPathPart(@NonNull String token) {
        String t = token;
        while (t.length() > 1 && t.endsWith("/")) t = t.substring(0, t.length() - 1);
        int slash = t.lastIndexOf('/');
        String part = slash >= 0 ? t.substring(slash + 1) : t;
        if (part.isEmpty() || part.equals("~")) return slash >= 0 ? "/" : t;
        return part;
    }

    @Nullable
    private static String hostOf(@NonNull String url) {
        int start = url.indexOf("://") + 3;
        int end = start;
        while (end < url.length() && "/?#:".indexOf(url.charAt(end)) < 0) end++;
        String host = url.substring(start, end);
        return host.isEmpty() ? null : host;
    }

    // --------------------------------------------------------------------- AI

    /**
     * Prompt for a headless AI CLI. Contains only the redacted command; the answer is
     * run through {@link #cleanAiName} afterwards.
     */
    @NonNull
    public static String buildPrompt(@NonNull String redactedCommand) {
        String cmd = redactedCommand.trim();
        if (cmd.length() > MAX_PROMPT_COMMAND_LENGTH) cmd = cmd.substring(0, MAX_PROMPT_COMMAND_LENGTH);
        return "次はターミナルで最初に実行されたコマンドです。このセッションに付ける短い名前を日本語で1つだけ"
            + "出力してください。条件: " + MAX_NAME_LENGTH + "文字以内、1行、引用符・記号・説明文なし、"
            + "コマンドが何をするかが分かる名詞句（例: Git履歴の確認、パッケージ更新、Pythonでサーバー起動）。"
            + "名前だけを出力し、ツールは使わないでください。\n"
            + "コマンド: " + cmd;
    }

    private static final Pattern ANSI = Pattern.compile("\u001B\\[[0-9;?]*[ -/]*[@-~]");
    private static final Pattern LABEL_PREFIX = Pattern.compile("^(?:セッション名|名前|name|title)\\s*[:：]\\s*", Pattern.CASE_INSENSITIVE);

    /**
     * Cleans raw AI stdout into a session name.
     *
     * @param raw     process output (may contain ANSI, quotes, markdown, extra lines)
     * @param secrets values {@link #redact} removed; a name containing any is rejected
     * @return the name, or {@code null} if unusable or unsafe (caller keeps the fallback)
     */
    @Nullable
    public static String cleanAiName(@Nullable String raw, @NonNull List<String> secrets) {
        if (raw == null) return null;
        String text = ANSI.matcher(raw).replaceAll("");
        String line = null;
        for (String l : text.split("\\r?\\n")) {
            String t = l.trim();
            if (!t.isEmpty() && !t.startsWith("```")) {
                line = t;
                break;
            }
        }
        if (line == null) return null;
        line = LABEL_PREFIX.matcher(line).replaceFirst("");
        line = line.replaceAll("^[#>*\\-\\s]+", "")
            .replaceAll("[\"'`「」『』*]", "")
            .replaceAll("[。.!！]+$", "")
            .trim();
        if (line.isEmpty()) return null;
        for (int i = 0; i < line.length(); ) {
            int cp = line.codePointAt(i);
            if (Character.isISOControl(cp)) return null;
            i += Character.charCount(cp);
        }
        String lower = line.toLowerCase(Locale.ROOT);
        for (String secret : secrets) {
            if (lower.contains(secret.toLowerCase(Locale.ROOT))) return null;
        }
        // The AI must not smuggle in a new secret-looking string either.
        if (!redact(line).secrets.isEmpty()) return null;
        // Error banners from a CLI ("Error: ...", "Please log in") are not names.
        if (lower.startsWith("error") || lower.contains("login") || lower.contains("api key")
            || lower.contains("unauthorized") || lower.contains("command not found")) return null;
        return truncate(line);
    }

    @NonNull
    static String truncate(@NonNull String s) {
        if (s.codePointCount(0, s.length()) <= MAX_NAME_LENGTH) return s;
        int end = s.offsetByCodePoints(0, MAX_NAME_LENGTH - 1);
        return s.substring(0, end) + "…";
    }
}
