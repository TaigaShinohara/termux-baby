package com.termux.app.baby;

import android.content.Context;

import androidx.annotation.DrawableRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;

import com.termux.R;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Catalog of the 6 core Baby Home action cards, Command Helper recipes, installable beginner
 * tools, and pure-Java shell-escaping / safety utilities.
 */
public final class BabyActionCatalog {

    public static final String ACTION_SEE_FILES = "see_files";
    public static final String ACTION_INSTALL_TOOLS = "install_tools";
    public static final String ACTION_CHECK_NETWORK = "check_network";
    public static final String ACTION_QUICK_NOTE = "quick_note";
    public static final String ACTION_DEVICE_INFO = "device_info";
    public static final String ACTION_TRY_PYTHON = "try_python";

    public static final String PLACEHOLDER_ARG = "{arg}";
    public static final String PLACEHOLDER_GLOB_ARG = "{glob_arg}";

    /**
     * Safe calculator: the expression is parsed (never evaluated with eval) and only
     * numbers and + - * / // % ** are accepted. The script has no single quote so it
     * can sit inside one POSIX single-quoted argument. Every failure ends in one
     * short plain sentence on stderr (exit 1), never a Python traceback.
     */
    private static final String SAFE_PYTHON_CALC_TEMPLATE =
        "python3 -c 'import ast, operator as op, sys\n"
            + "def pw(a,b):\n"
            + " if abs(b)>100: raise ValueError(\"too big\")\n"
            + " r=a**b\n"
            + " if isinstance(r,int) and r.bit_length()>4096: raise ValueError(\"too big\")\n"
            + " return r\n"
            + "ops={ast.Add:op.add,ast.Sub:op.sub,ast.Mult:op.mul,ast.Div:op.truediv,"
            + "ast.FloorDiv:op.floordiv,ast.Mod:op.mod,ast.Pow:pw,ast.USub:op.neg,ast.UAdd:op.pos}\n"
            + "def ev(n):\n"
            + " if isinstance(n,ast.Expression): return ev(n.body)\n"
            + " if isinstance(n,ast.Constant) and isinstance(n.value,(int,float)): return n.value\n"
            + " if isinstance(n,ast.BinOp) and type(n.op) in ops: return ops[type(n.op)](ev(n.left),ev(n.right))\n"
            + " if isinstance(n,ast.UnaryOp) and type(n.op) in ops: return ops[type(n.op)](ev(n.operand))\n"
            + " raise ValueError(\"bad\")\n"
            + "def main():\n"
            + " try:\n"
            + "  print(ev(ast.parse(sys.argv[1].strip(), mode=\"eval\")))\n"
            + " except ZeroDivisionError:\n"
            + "  sys.exit(\"Cannot divide by zero\")\n"
            + " except OverflowError:\n"
            + "  sys.exit(\"That number is too big\")\n"
            + " except Exception:\n"
            + "  sys.exit(\"Please enter numbers and + - * / only\")\n"
            + "main()' " + PLACEHOLDER_ARG;

    public static final String PYTHON_HELLO_COMMAND =
        "python3 -c 'print(\"Hello from Termux Baby! 2 + 2 =\", 2 + 2)'";

    /**
     * Curated beginner-friendly package specification for the Tool Installer sheet.
     */
    public static final class ToolSpec {
        @NonNull
        public final String packageName;
        @NonNull
        public final String binaryName;
        @StringRes
        public final int nameResId;
        @StringRes
        public final int descResId;
        @DrawableRes
        public final int iconResId;
        @Nullable
        public final String tryCommand;
        @NonNull
        public final BabyAction.OutputFormat tryOutputFormat;

        public ToolSpec(
            @NonNull String packageName,
            @NonNull String binaryName,
            @StringRes int nameResId,
            @StringRes int descResId,
            @DrawableRes int iconResId,
            @Nullable String tryCommand,
            @NonNull BabyAction.OutputFormat tryOutputFormat
        ) {
            this.packageName = packageName;
            this.binaryName = binaryName;
            this.nameResId = nameResId;
            this.descResId = descResId;
            this.iconResId = iconResId;
            this.tryCommand = tryCommand;
            this.tryOutputFormat = tryOutputFormat;
        }

        @NonNull
        public String buildInstallCommand() {
            return buildPackageInstallCommand(packageName);
        }
    }

    private BabyActionCatalog() {
    }

    private static final List<BabyAction> HOME_ACTIONS = Collections.unmodifiableList(Arrays.asList(
        new BabyAction(
            ACTION_SEE_FILES,
            R.string.baby_action_files_title,
            R.string.baby_action_files_sub,
            R.drawable.ic_baby_files,
            BabyAction.ActionType.DIRECT_COMMAND,
            BabyAction.Category.FILES,
            "ls -la --color=never",
            BabyAction.OutputFormat.FILES,
            0,
            0,
            BabyCommandExecutor.DEFAULT_TIMEOUT_SECONDS
        ),
        new BabyAction(
            ACTION_INSTALL_TOOLS,
            R.string.baby_action_install_title,
            R.string.baby_action_install_sub,
            R.drawable.ic_baby_install,
            BabyAction.ActionType.TOOL_INSTALLER,
            BabyAction.Category.TOOLS,
            null,
            BabyAction.OutputFormat.INSTALL,
            0,
            0,
            BabyCommandExecutor.INSTALL_TIMEOUT_SECONDS
        ),
        new BabyAction(
            ACTION_CHECK_NETWORK,
            R.string.baby_action_network_title,
            R.string.baby_action_network_sub,
            R.drawable.ic_baby_network,
            BabyAction.ActionType.DIRECT_COMMAND,
            BabyAction.Category.NETWORK,
            "ping -c 3 -W 4 1.1.1.1",
            BabyAction.OutputFormat.NETWORK,
            0,
            0,
            15
        ),
        new BabyAction(
            ACTION_QUICK_NOTE,
            R.string.baby_action_note_title,
            R.string.baby_action_note_sub,
            R.drawable.ic_baby_note,
            BabyAction.ActionType.QUICK_NOTE,
            BabyAction.Category.FILES,
            null,
            BabyAction.OutputFormat.GENERIC,
            0,
            0,
            BabyCommandExecutor.DEFAULT_TIMEOUT_SECONDS
        ),
        new BabyAction(
            ACTION_DEVICE_INFO,
            R.string.baby_action_device_title,
            R.string.baby_action_device_sub,
            R.drawable.ic_baby_device,
            BabyAction.ActionType.DIRECT_COMMAND,
            BabyAction.Category.TOOLS,
            "uname -m && df -h \"$HOME\"",
            BabyAction.OutputFormat.DEVICE_INFO,
            0,
            0,
            BabyCommandExecutor.DEFAULT_TIMEOUT_SECONDS
        ),
        new BabyAction(
            ACTION_TRY_PYTHON,
            R.string.baby_action_python_title,
            R.string.baby_action_python_sub,
            R.drawable.ic_baby_python,
            BabyAction.ActionType.COMMAND_WITH_INPUT,
            BabyAction.Category.LEARN,
            SAFE_PYTHON_CALC_TEMPLATE,
            BabyAction.OutputFormat.PYTHON,
            R.string.baby_recipe_python_calc_title,
            R.string.baby_recipe_python_calc_hint,
            BabyCommandExecutor.DEFAULT_TIMEOUT_SECONDS
        )
    ));

    private static final List<String> CURRICULUM_IDS = Collections.unmodifiableList(Arrays.asList(
        "recipe_pwd",
        ACTION_SEE_FILES,
        "recipe_mkdir",
        "recipe_find",
        "recipe_date",
        ACTION_CHECK_NETWORK,
        "recipe_ip",
        ACTION_DEVICE_INFO,
        "recipe_update",
        ACTION_TRY_PYTHON
    ));

    private static final List<BabyAction> HELPER_RECIPES = Collections.unmodifiableList(Arrays.asList(
        new BabyAction(
            "recipe_pwd",
            R.string.baby_recipe_pwd_title,
            R.string.baby_recipe_pwd_sub,
            R.drawable.ic_baby_files,
            BabyAction.ActionType.DIRECT_COMMAND,
            BabyAction.Category.FILES,
            "pwd",
            BabyAction.OutputFormat.GENERIC,
            0,
            0,
            BabyCommandExecutor.DEFAULT_TIMEOUT_SECONDS
        ),
        new BabyAction(
            "recipe_mkdir",
            R.string.baby_recipe_mkdir_title,
            R.string.baby_recipe_mkdir_sub,
            R.drawable.ic_baby_files,
            BabyAction.ActionType.COMMAND_WITH_INPUT,
            BabyAction.Category.FILES,
            "mkdir -p -- " + PLACEHOLDER_ARG + " && ls -la --color=never",
            BabyAction.OutputFormat.FILES,
            R.string.baby_recipe_mkdir_title,
            R.string.baby_recipe_mkdir_hint,
            BabyCommandExecutor.DEFAULT_TIMEOUT_SECONDS
        ),
        new BabyAction(
            "recipe_find",
            R.string.baby_recipe_find_title,
            R.string.baby_recipe_find_sub,
            R.drawable.ic_baby_search,
            BabyAction.ActionType.COMMAND_WITH_INPUT,
            BabyAction.Category.FILES,
            "find . -maxdepth 3 -iname " + PLACEHOLDER_GLOB_ARG,
            BabyAction.OutputFormat.GENERIC,
            R.string.baby_recipe_find_title,
            R.string.baby_recipe_find_hint,
            BabyCommandExecutor.DEFAULT_TIMEOUT_SECONDS
        ),
        // (No recipe_disk: it duplicated the device_info home card exactly.)
        new BabyAction(
            "recipe_date",
            R.string.baby_recipe_date_title,
            R.string.baby_recipe_date_sub,
            R.drawable.ic_baby_device,
            BabyAction.ActionType.DIRECT_COMMAND,
            BabyAction.Category.LEARN,
            // Plain `date` answers in English ("Thu Nov 26 ..."), which a
            // Japanese beginner cannot read; the numeric format is the
            // same command and reads at a glance in any locale.
            "date '+%Y/%m/%d %H:%M:%S'",
            BabyAction.OutputFormat.GENERIC,
            0,
            0,
            BabyCommandExecutor.DEFAULT_TIMEOUT_SECONDS
        ),
        new BabyAction(
            "recipe_ip",
            R.string.baby_recipe_ip_title,
            R.string.baby_recipe_ip_sub,
            R.drawable.ic_baby_network,
            BabyAction.ActionType.DIRECT_COMMAND,
            BabyAction.Category.NETWORK,
            "curl -fsS --max-time 8 https://ifconfig.me",
            BabyAction.OutputFormat.GENERIC,
            0,
            0,
            12
        ),
        new BabyAction(
            "recipe_update",
            R.string.baby_recipe_update_title,
            R.string.baby_recipe_update_sub,
            R.drawable.ic_baby_install,
            BabyAction.ActionType.DIRECT_COMMAND,
            BabyAction.Category.TOOLS,
            "pkg update -y",
            BabyAction.OutputFormat.UPDATE,
            0,
            0,
            BabyCommandExecutor.INSTALL_TIMEOUT_SECONDS
        ),
        new BabyAction(
            "recipe_python_calc",
            R.string.baby_recipe_python_calc_title,
            R.string.baby_recipe_python_calc_sub,
            R.drawable.ic_baby_python,
            BabyAction.ActionType.COMMAND_WITH_INPUT,
            BabyAction.Category.LEARN,
            SAFE_PYTHON_CALC_TEMPLATE,
            BabyAction.OutputFormat.PYTHON,
            R.string.baby_recipe_python_calc_title,
            R.string.baby_recipe_python_calc_hint,
            BabyCommandExecutor.DEFAULT_TIMEOUT_SECONDS
        )
    ));

    private static final Map<String, BabyAction> ACTIONS_BY_ID;
    static {
        Map<String, BabyAction> byId = new HashMap<>();
        for (BabyAction action : HOME_ACTIONS) {
            byId.put(action.id, action);
        }
        for (BabyAction recipe : HELPER_RECIPES) {
            if (!byId.containsKey(recipe.id)) {
                byId.put(recipe.id, recipe);
            }
        }
        ACTIONS_BY_ID = Collections.unmodifiableMap(byId);
    }

    private static final List<BabyAction.TokenNote> TOKEN_NOTES_PYTHON = Collections.unmodifiableList(Arrays.asList(
        new BabyAction.TokenNote("python3", R.string.baby_token_python3),
        new BabyAction.TokenNote("-c", R.string.baby_token_python_c),
        new BabyAction.TokenNote("'print(式)'", R.string.baby_token_python_expr)));

    private static final Map<String, List<BabyAction.TokenNote>> TOKEN_NOTES_BY_ID;
    static {
        Map<String, List<BabyAction.TokenNote>> notes = new HashMap<>();
        notes.put(ACTION_SEE_FILES, Collections.unmodifiableList(Arrays.asList(
            new BabyAction.TokenNote("ls", R.string.baby_token_ls),
            new BabyAction.TokenNote("-la", R.string.baby_token_ls_la),
            new BabyAction.TokenNote("--color=never", R.string.baby_token_color_never))));
        notes.put(ACTION_CHECK_NETWORK, Collections.unmodifiableList(Arrays.asList(
            new BabyAction.TokenNote("ping", R.string.baby_token_ping),
            new BabyAction.TokenNote("-c 3", R.string.baby_token_ping_c),
            new BabyAction.TokenNote("-W 4", R.string.baby_token_ping_w),
            new BabyAction.TokenNote("1.1.1.1", R.string.baby_token_ping_target))));
        notes.put(ACTION_DEVICE_INFO, Collections.unmodifiableList(Arrays.asList(
            new BabyAction.TokenNote("uname -m", R.string.baby_token_uname),
            new BabyAction.TokenNote("&&", R.string.baby_token_and),
            new BabyAction.TokenNote("df -h", R.string.baby_token_df),
            new BabyAction.TokenNote("\"$HOME\"", R.string.baby_token_home))));
        notes.put(ACTION_TRY_PYTHON, TOKEN_NOTES_PYTHON);
        notes.put("recipe_python_calc", TOKEN_NOTES_PYTHON);
        notes.put("recipe_pwd", Collections.singletonList(
            new BabyAction.TokenNote("pwd", R.string.baby_token_pwd)));
        notes.put("recipe_mkdir", Collections.unmodifiableList(Arrays.asList(
            new BabyAction.TokenNote("mkdir", R.string.baby_token_mkdir),
            new BabyAction.TokenNote("-p", R.string.baby_token_mkdir_p),
            new BabyAction.TokenNote("名前", R.string.baby_token_your_name))));
        notes.put("recipe_find", Collections.unmodifiableList(Arrays.asList(
            new BabyAction.TokenNote("find .", R.string.baby_token_find),
            new BabyAction.TokenNote("-maxdepth 3", R.string.baby_token_find_depth),
            new BabyAction.TokenNote("-iname", R.string.baby_token_find_iname),
            new BabyAction.TokenNote("名前", R.string.baby_token_your_name))));
        notes.put("recipe_date", Collections.singletonList(
            new BabyAction.TokenNote("date", R.string.baby_token_date)));
        notes.put("recipe_ip", Collections.unmodifiableList(Arrays.asList(
            new BabyAction.TokenNote("curl", R.string.baby_token_curl),
            new BabyAction.TokenNote("-fsS", R.string.baby_token_curl_s),
            new BabyAction.TokenNote("--max-time 8", R.string.baby_token_curl_time),
            new BabyAction.TokenNote("ifconfig.me", R.string.baby_token_ifconfig))));
        notes.put("recipe_update", Collections.unmodifiableList(Arrays.asList(
            new BabyAction.TokenNote("pkg", R.string.baby_token_pkg),
            new BabyAction.TokenNote("update", R.string.baby_token_pkg_update),
            new BabyAction.TokenNote("-y", R.string.baby_token_yes))));
        TOKEN_NOTES_BY_ID = Collections.unmodifiableMap(notes);
    }

    private static final List<ToolSpec> INSTALLABLE_TOOLS = Collections.unmodifiableList(Arrays.asList(
        new ToolSpec(
            "python",
            "python3",
            R.string.baby_tool_python_name,
            R.string.baby_tool_python_desc,
            R.drawable.ic_baby_python,
            PYTHON_HELLO_COMMAND,
            BabyAction.OutputFormat.PYTHON
        ),
        new ToolSpec(
            "git",
            "git",
            R.string.baby_tool_git_name,
            R.string.baby_tool_git_desc,
            R.drawable.ic_baby_install,
            "git --version",
            BabyAction.OutputFormat.GENERIC
        ),
        new ToolSpec(
            "nano",
            "nano",
            R.string.baby_tool_nano_name,
            R.string.baby_tool_nano_desc,
            R.drawable.ic_baby_note,
            "nano --version | head -n 1",
            BabyAction.OutputFormat.GENERIC
        ),
        new ToolSpec(
            "tree",
            "tree",
            R.string.baby_tool_tree_name,
            R.string.baby_tool_tree_desc,
            R.drawable.ic_baby_files,
            "tree -L 2",
            BabyAction.OutputFormat.GENERIC
        )
    ));

    /**
     * Returns the 6 primary one-tap action cards shown on Baby Mode Home (2 columns x 3 rows).
     */
    @NonNull
    public static List<BabyAction> getHomeActions() {
        return HOME_ACTIONS;
    }

    /**
     * Learning order for the "next to learn" home slot and the catalog:
     * place → list → make/find → time → network → device → updates → Python.
     */
    @NonNull
    public static List<String> getCurriculumIds() {
        return CURRICULUM_IDS;
    }

    /** Finds a home action or helper recipe by id, or null. */
    @Nullable
    public static BabyAction findById(@Nullable String id) {
        return id == null ? null : ACTIONS_BY_ID.get(id);
    }

    /**
     * Plain-language breakdown of a command's parts, keyed by action id —
     * the "what does this piece do?" learning material shown next to every
     * command. Empty for actions without a fixed command.
     */
    @NonNull
    public static List<BabyAction.TokenNote> getTokenNotes(@NonNull String actionId) {
        List<BabyAction.TokenNote> notes = TOKEN_NOTES_BY_ID.get(actionId);
        return notes != null ? notes : Collections.emptyList();
    }

    /**
     * Returns plain-language recipes for the "Find an action" Command Helper sheet.
     */
    @NonNull
    public static List<BabyAction> getHelperRecipes() {
        return HELPER_RECIPES;
    }

    /**
     * Returns curated beginner-friendly tools for the Tool Installer sheet.
     */
    @NonNull
    public static List<ToolSpec> getInstallableTools() {
        return INSTALLABLE_TOOLS;
    }

    /**
     * Specification for a CLI AI agent that can be installed with one tap from the
     * Tool Installer sheet and then launched into the Pro Terminal.
     *
     * <p>Install commands run through {@link BabyCommandExecutor} (background, streamed
     * output, long timeout). Launch commands are interactive TUIs, so they are sent to
     * the Pro Terminal session instead of the background executor.</p>
     */
    public static final class AgentSpec {
        @NonNull
        public final String id;
        @StringRes
        public final int nameResId;
        @StringRes
        public final int descResId;
        @DrawableRes
        public final int iconResId;
        /** Binary (or wrapper script) name in $PREFIX/bin used for the installed check. */
        @NonNull
        public final String binaryName;
        @NonNull
        public final String installCommand;
        @NonNull
        public final String launchCommand;

        public AgentSpec(
            @NonNull String id,
            @StringRes int nameResId,
            @StringRes int descResId,
            @DrawableRes int iconResId,
            @NonNull String binaryName,
            @NonNull String installCommand,
            @NonNull String launchCommand
        ) {
            this.id = id;
            this.nameResId = nameResId;
            this.descResId = descResId;
            this.iconResId = iconResId;
            this.binaryName = binaryName;
            this.installCommand = installCommand;
            this.launchCommand = launchCommand;
        }
    }

    public static final String AGENT_OPENCODE = "opencode";
    public static final String AGENT_CLAUDE = "claude";
    public static final String AGENT_GEMINI = "gemini";
    public static final String AGENT_AGY = "agy";

    /** Shared one-time setup for the npm-based agents: Node.js LTS + build tools for native modules. */
    private static String npmAgentSetup(@NonNull String extraPackages) {
        // Never replace a Node.js the user already has: nodejs-lts conflicts
        // with the current-release nodejs package, so it is only installed when
        // no node is present at all.
        return "pkg install -y python make clang" + extraPackages
            + " && (command -v node >/dev/null 2>&1 || pkg install -y nodejs-lts)";
    }

    /**
     * Install command for Antigravity CLI ({@code agy}). The official agy binary is a
     * glibc Linux build that cannot run on Termux's bionic libc directly, so this
     * installs a Debian environment with proot-distro, checks Google's installer
     * against a pinned SHA-256, runs that installer inside Debian, and drops an
     * {@code agy} wrapper into $PREFIX/bin that enters Debian and forwards arguments.
     * The installer runs as administrator inside Debian; the install sheet says so
     * before this command starts.
     */
    public static final String AGY_INSTALL_COMMAND =
        "pkg install -y proot-distro"
            // A Debian that is missing or half-extracted (an interrupted
            // download, Stop, a timeout) is repaired, never ignored: a working
            // login means nothing to do; a broken rootfs without apt-get is
            // removed and installed again; a rootfs that has apt-get but will
            // not start is left alone (it may hold the user's own files) and
            // reported.
            + " && { proot-distro login debian -- true >/dev/null 2>&1"
            + " || { rootfs=\"$PREFIX/var/lib/proot-distro/installed-rootfs/debian\";"
            + " if [ -d \"$rootfs\" ] && [ -x \"$rootfs/usr/bin/apt-get\" ]; then"
            + " echo 'Debian is installed but does not start. Nothing was changed.'; exit 1; fi;"
            + " if [ -d \"$rootfs\" ]; then proot-distro remove debian >/dev/null 2>&1; fi;"
            + " proot-distro install debian; }; }"
            + " && proot-distro login debian -- bash -lc " + shellQuote(
                "set -e; apt-get update"
                    + "; DEBIAN_FRONTEND=noninteractive apt-get install -y curl ca-certificates"
                    + "; installer=$(mktemp)"
                    + "; trap 'unlink \"$installer\" || true' EXIT"
                    + "; curl -fsSL https://antigravity.google/cli/install.sh -o \"$installer\""
                    + "; echo '62966c07365423bd4dc209355060744058fb30d60f5323e2d360e39de64e5042"
                    + "  '\"$installer\" | sha256sum -c - || { echo 'This installer is out of date."
                    + " Please update Termux Baby and try again.'; exit 1; }"
                    + "; bash \"$installer\""
                    + "; test -x /root/.local/bin/agy"
            )
            + " && printf '%s\\n' '#!/data/data/com.termux/files/usr/bin/sh'"
            + " 'exec proot-distro login debian -- /root/.local/bin/agy \"$@\"'"
            // Written via tee, not a redirect: install commands are
            // pre-vetted catalog content and must pass the same danger
            // assessment user commands get (a ">" overwrite would not).
            + " | tee \"$PREFIX/bin/agy\" > /dev/null"
            + " && chmod +x \"$PREFIX/bin/agy\""
            + " && echo 'Antigravity (agy) is ready. Tap Open to start.'";

    /** Launch command for agy; see {@link BabyAgentAttachment#pathForAgent}. */
    public static final String AGY_LAUNCH_COMMAND =
        "proot-distro login debian --shared-tmp -- /root/.local/bin/agy";

    private static final List<AgentSpec> INSTALLABLE_AGENTS = Collections.unmodifiableList(Arrays.asList(
        new AgentSpec(
            AGENT_OPENCODE,
            R.string.baby_agent_opencode_name,
            R.string.baby_agent_opencode_desc,
            R.drawable.ic_baby_terminal,
            "opencode",
            // Community native bionic build. One exact .deb is downloaded and
            // checked against a pinned SHA-256, then installed through the
            // package manager so its dependencies are resolved (a bare
            // low-level install can leave unmet dependencies that make
            // every later install fail). The downloaded file is always
            // cleaned up, a failed check says the installer is out of date,
            // and the finished install is smoke-tested. The old installer
            // registered hope2333.github.io as a permanent apt source with
            // signature checks turned off (trusted=yes); this command never
            // writes a source list and drops that source if a previous
            // install left it behind. The build is aarch64-only; other
            // phones stop before the download.
            "deb=\"$PREFIX/tmp/opencode_2.3.2_aarch64.deb\""
                + " && trap 'unlink \"$deb\" 2>/dev/null || true' EXIT"
                + " && if dpkg-query -W hope2333-mirrorlist >/dev/null 2>&1 ; then dpkg --remove hope2333-mirrorlist; fi"
                + " && for f in hope2333-bootstrap.list hope2333.list; do"
                + " if [ -f \"$PREFIX/etc/apt/sources.list.d/$f\" ]; then"
                + " unlink \"$PREFIX/etc/apt/sources.list.d/$f\"; fi; done"
                + " && case \"$(uname -m)\" in aarch64) ;; *)"
                + " echo 'OpenCode for Termux Baby is only available on aarch64 phones.'; exit 1 ;; esac"
                + " && mkdir -p \"$PREFIX/tmp\""
                + " && curl -fsSL https://hope2333.github.io/repo/Termux/apt/opencode_2.3.2_aarch64.deb"
                + " -o \"$deb\""
                + " && { echo '0f90b68ae3492ea7f1318e34f9d29a516a90c8d6a60a95c321e32b4fd226cedf"
                + "  '\"$deb\" | sha256sum -c - || { echo 'This installer is out of date."
                + " Please update Termux Baby and try again.'; exit 1; }; }"
                + " && pkg install -y -o Dpkg::Options::=--force-confdef"
                + " -o Dpkg::Options::=--force-confold \"$deb\""
                + " && { opencode --version || { echo 'OpenCode was installed but does not start.'; exit 1; }; }",
            "opencode"
        ),
        new AgentSpec(
            AGENT_CLAUDE,
            R.string.baby_agent_claude_name,
            R.string.baby_agent_claude_desc,
            R.drawable.ic_baby_sparkle,
            "claude",
            // Pinned: 2.1.113 and later ship native binaries only, with none for
            // Android. 2.1.112 is the last release that runs on Node (cli.js).
            npmAgentSetup(" ripgrep") + " && npm install -g @anthropic-ai/claude-code@2.1.112"
                + " && { claude --version || { echo 'Claude Code was installed but does not start.';"
                + " exit 1; }; }",
            // Prefer the Termux ripgrep package over the bundled glibc binary, and keep
            // the auto-updater from replacing the pinned release with one that cannot run.
            "DISABLE_AUTOUPDATER=1 USE_BUILTIN_RIPGREP=0 claude"
        ),
        new AgentSpec(
            AGENT_GEMINI,
            R.string.baby_agent_gemini_name,
            R.string.baby_agent_gemini_desc,
            R.drawable.ic_baby_explore,
            "gemini",
            npmAgentSetup("") + " && npm install -g @google/gemini-cli",
            "gemini"
        ),
        new AgentSpec(
            AGENT_AGY,
            R.string.baby_agent_agy_name,
            R.string.baby_agent_agy_desc,
            R.drawable.ic_baby_cards,
            "agy",
            AGY_INSTALL_COMMAND,
            // Same as the installed wrapper, plus --shared-tmp (proot-distro's
            // documented option) so files attached from the phone, which live in
            // $PREFIX/tmp, are visible to agy as /tmp inside Debian.
            AGY_LAUNCH_COMMAND
        )
    ));

    private static final List<BabyAction.TokenNote> TOKEN_NOTES_PKG_INSTALL =
        Collections.unmodifiableList(Arrays.asList(
            new BabyAction.TokenNote("pkg", R.string.baby_token_pkg),
            new BabyAction.TokenNote("install", R.string.baby_token_pkg_install),
            new BabyAction.TokenNote("-y", R.string.baby_token_yes)));
    private static final List<BabyAction.TokenNote> TOKEN_NOTES_CURL =
        Collections.singletonList(new BabyAction.TokenNote("curl", R.string.baby_token_curl));
    private static final List<BabyAction.TokenNote> TOKEN_NOTES_NPM =
        Collections.singletonList(new BabyAction.TokenNote("npm", R.string.baby_token_npm));

    /**
     * Returns the CLI AI agents offered in the Tool Installer sheet.
     * Native Termux routes come first; Antigravity (proot) is last.
     */
    @NonNull
    public static List<AgentSpec> getInstallableAgents() {
        return INSTALLABLE_AGENTS;
    }

    /**
     * Notes for a raw command string (installs, agent setups) that has no
     * catalog action id: keyed by the leading program, so a {@code pkg
     * install} run explains its parts just like a catalog recipe does.
     */
    @NonNull
    public static List<BabyAction.TokenNote> getTokenNotesForCommand(@Nullable String command) {
        if (command == null) return Collections.emptyList();
        String c = command.trim();
        if (c.startsWith("pkg install")) {
            return TOKEN_NOTES_PKG_INSTALL;
        }
        if (c.startsWith("pkg update") || c.startsWith("pkg upgrade")) {
            return getTokenNotes("recipe_update");
        }
        if (c.startsWith("python3")) {
            return TOKEN_NOTES_PYTHON;
        }
        if (c.startsWith("curl")) {
            return TOKEN_NOTES_CURL;
        }
        if (c.startsWith("npm")) {
            return TOKEN_NOTES_NPM;
        }
        return Collections.emptyList();
    }

    /** The Japanese placeholder words used in the fixed (context-free) teaching strings. */
    static final String JA_PLACEHOLDER_NAME = "名前";
    static final String JA_PLACEHOLDER_EXPR = "式";

    /**
     * Swaps the fixed Japanese placeholder words in catalog-built teaching
     * strings ({@code mkdir -p -- 名前}, {@code print(式)}) for the words of
     * the current UI language, so the English UI never shows Japanese in a
     * command the user is told to learn.
     *
     * <p>Only the exact placeholder tokens are replaced: the standalone word
     * {@code 名前} / {@code 式} outside any quotes, and the {@code 式} of the
     * fixed calculator form {@code print(式)}. A word that merely contains
     * those characters ({@code 公式メモ}, {@code 名前リスト}) and anything
     * inside quotes (where {@link #shellQuote} puts every typed value) is
     * left exactly as it is, so this is safe to call on text that may hold
     * user input.</p>
     */
    @NonNull
    public static String localizePlaceholders(@NonNull Context context, @NonNull String text) {
        if (!text.contains(JA_PLACEHOLDER_NAME) && !text.contains(JA_PLACEHOLDER_EXPR)) {
            return text;
        }
        return localizePlaceholders(
            text,
            context.getString(R.string.baby_placeholder_name),
            context.getString(R.string.baby_placeholder_expr));
    }

    /** The context-free core of {@link #localizePlaceholders(Context, String)}. */
    @NonNull
    static String localizePlaceholders(
        @NonNull String text, @NonNull String name, @NonNull String expr) {
        if (!text.contains(JA_PLACEHOLDER_NAME) && !text.contains(JA_PLACEHOLDER_EXPR)) {
            return text;
        }
        // The fixed calculator teaching forms.
        if (text.equals(PYTHON_CALC_DISPLAY_FORM)
            || text.equals("'print(" + JA_PLACEHOLDER_EXPR + ")'")
            || text.equals("print(" + JA_PLACEHOLDER_EXPR + ")")) {
            return text.replace(JA_PLACEHOLDER_EXPR, expr);
        }
        StringBuilder out = new StringBuilder(text.length() + 16);
        boolean inSingle = false;
        boolean inDouble = false;
        int i = 0;
        while (i < text.length()) {
            char c = text.charAt(i);
            if (c == '\\' && !inSingle && i + 1 < text.length()) {
                // An escaped character (the \' of '\'' in a quoted value) is literal.
                out.append(c).append(text.charAt(i + 1));
                i += 2;
                continue;
            }
            if (c == '\'' && !inDouble) inSingle = !inSingle;
            else if (c == '"' && !inSingle) inDouble = !inDouble;
            if (!inSingle && !inDouble) {
                String token = null;
                if (text.startsWith(JA_PLACEHOLDER_NAME, i)) token = JA_PLACEHOLDER_NAME;
                else if (text.startsWith(JA_PLACEHOLDER_EXPR, i)) token = JA_PLACEHOLDER_EXPR;
                if (token != null) {
                    int end = i + token.length();
                    boolean startsWord = i == 0 || !isWordChar(text.codePointBefore(i));
                    boolean endsWord = end >= text.length() || !isWordChar(text.codePointAt(end));
                    if (startsWord && endsWord) {
                        out.append(token.equals(JA_PLACEHOLDER_NAME) ? name : expr);
                        i = end;
                        continue;
                    }
                }
            }
            out.append(c);
            i++;
        }
        return out.toString();
    }

    private static boolean isWordChar(int codePoint) {
        return Character.isLetterOrDigit(codePoint) || codePoint == '_';
    }

    /**
     * Makes a typed calculator formula readable to the safe evaluator:
     * Unicode compatibility folding (full-width digits and symbols
     * {@code １２＋３（４）} → ASCII), then the multiplication, division
     * and minus signs a Japanese keyboard produces ({@code × ÷ − ー}) and the
     * ideographic full stop. Invisible characters are dropped.
     */
    @NonNull
    public static String normalizeCalcExpression(@Nullable String raw) {
        if (raw == null) return "";
        String s = java.text.Normalizer.normalize(raw, java.text.Normalizer.Form.NFKC);
        StringBuilder out = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '×':
                case '✕':
                case '✖':
                case '⨯':
                    out.append('*');
                    break;
                case '÷':
                case '∕':
                case '⁄':
                    out.append('/');
                    break;
                case '−':
                case '‐':
                case '‑':
                case '–':
                case '—':
                case 'ー':
                case '─':
                    out.append('-');
                    break;
                case '。':
                    out.append('.');
                    break;
                case '\u200B':
                case '\u200C':
                case '\u200D':
                case '\u2060':
                case '\uFEFF':
                    break;
                default:
                    out.append(c);
            }
        }
        return out.toString().trim();
    }

    /** The teaching form of the Python calculator: what the user would type. */
    public static final String PYTHON_CALC_DISPLAY_FORM = "python3 -c 'print(式)'";

    private static boolean isPythonCalcTemplate(@Nullable String template) {
        return SAFE_PYTHON_CALC_TEMPLATE.equals(template);
    }

    /** True for the calculator card and the matching catalog recipe. */
    public static boolean isPythonCalculator(@Nullable BabyAction action) {
        return action != null && isPythonCalcTemplate(action.commandTemplate);
    }

    /**
     * The formula box comes after Python is present. Otherwise the first
     * tap should offer to install it.
     */
    public static boolean needsPythonInstallFirst(
        @Nullable BabyAction action,
        boolean pythonInstalled
    ) {
        return isPythonCalculator(action) && !pythonInstalled;
    }

    /**
     * Returns a short, readable command preview for display in Command Helper cards.
     */
    @NonNull
    public static String getDisplayCommandPreview(@NonNull BabyAction action) {
        if (action.commandTemplate == null) {
            return "";
        }
        // The Python calculator's executed command is a long safe-evaluator
        // script — an implementation detail, not something to learn. Its
        // display form is the equivalent command the user would type.
        if (isPythonCalcTemplate(action.commandTemplate)) {
            return PYTHON_CALC_DISPLAY_FORM;
        }
        // Making a folder runs a follow-up listing so the new folder is
        // visible in the result; on the card only the making itself is
        // the lesson, so the preview shows that (real) first half. The
        // runner sheet still shows the full resolved command.
        if (action.commandTemplate.startsWith("mkdir ")) {
            return "mkdir -p -- 名前";
        }
        // Always the REAL command — a shortened fake preview would teach a
        // command that does not exist. Placeholders render as the word the
        // learner will type (名前), which the token notes also use. Long
        // templates are honestly cut with an ellipsis at a visible boundary.
        String preview = action.commandTemplate
            .replace(PLACEHOLDER_ARG, "名前")
            .replace(PLACEHOLDER_GLOB_ARG, "'*名前*'");
        return truncateForDisplay(preview);
    }

    /**
     * Teaching form the learner can paste into a terminal:
     * {@code python3 -c 'print(…)'} with the whole Python program
     * POSIX-single-quoted. A quote or other shell character inside the
     * expression stays inside Python's argument. The app itself still runs
     * the safe evaluator; this string is only what the screen shows.
     */
    @NonNull
    static String pythonCalcTeachingCommand(@NonNull String expression) {
        return "python3 -c " + shellQuote("print(" + expression + ")");
    }

    /**
     * The display form of a command built from a template + user input:
     * the teaching form for the Python calculator, the real resolved
     * command for everything else.
     */
    @NonNull
    public static String buildDisplayCommand(@NonNull String template, @Nullable String userArg) {
        if (isPythonCalcTemplate(template)) {
            String expr = normalizeCalcExpression(userArg);
            return pythonCalcTeachingCommand(expr.isEmpty() ? "式" : expr);
        }
        return buildSafeCommand(template, userArg);
    }

    /**
     * The display form of an already-resolved (executed) command: for the
     * Python calculator, the expression is recovered from the resolved
     * command's final argument and shown in the teaching form; anything
     * else displays as itself.
     */
    @NonNull
    public static String getDisplayCommandForResolved(
        @NonNull BabyAction action, @NonNull String resolvedCommand) {
        if (!isPythonCalcTemplate(action.commandTemplate)) {
            return resolvedCommand;
        }
        String expr = extractCalcExpression(resolvedCommand);
        return pythonCalcTeachingCommand(expr != null ? expr : "式");
    }

    @Nullable
    private static String extractCalcExpression(@NonNull String resolvedCommand) {
        // The template ends with ")' " followed by the shell-quoted input.
        int marker = resolvedCommand.lastIndexOf(")' ");
        if (marker < 0) return null;
        String quoted = resolvedCommand.substring(marker + 3).trim();
        if (quoted.length() >= 2 && quoted.startsWith("'") && quoted.endsWith("'")) {
            return quoted.substring(1, quoted.length() - 1).replace("'\\''", "'");
        }
        return quoted.isEmpty() ? null : quoted;
    }

    /** Flattens newlines and honestly truncates a command for one-line display. */
    @NonNull
    public static String truncateForDisplay(@NonNull String command) {
        String flat = command.replace('\n', ' ');
        if (flat.length() > 64) {
            return flat.substring(0, 64).trim() + "…";
        }
        return flat;
    }

    /**
     * Safely quotes an arbitrary string for POSIX /bin/sh using single quotes.
     * Single quotes inside the string are replaced with {@code '\''}.
     */
    @NonNull
    public static String shellQuote(@Nullable String raw) {
        if (raw == null || raw.isEmpty()) {
            return "''";
        }
        return "'" + raw.replace("'", "'\\''") + "'";
    }

    /**
     * Builds a safe shell command from a template and user input by POSIX-quoting the argument.
     * Throws {@link IllegalArgumentException} if a required user input is blank.
     */
    @NonNull
    public static String buildSafeCommand(@NonNull String template, @Nullable String userArg) {
        boolean needsArg = template.contains(PLACEHOLDER_ARG) || template.contains(PLACEHOLDER_GLOB_ARG);
        if (!needsArg) {
            return template;
        }
        String trimmed = isPythonCalcTemplate(template)
            ? normalizeCalcExpression(userArg)
            : (userArg != null ? userArg.trim() : "");
        if (trimmed.isEmpty()) {
            throw new IllegalArgumentException("User argument must not be empty");
        }
        String result = template;
        if (result.contains(PLACEHOLDER_ARG)) {
            result = result.replace(PLACEHOLDER_ARG, shellQuote(trimmed));
        }
        if (result.contains(PLACEHOLDER_GLOB_ARG)) {
            result = result.replace(PLACEHOLDER_GLOB_ARG, shellQuote("*" + trimmed + "*"));
        }
        return result;
    }

    /**
     * Builds a safe {@code pkg install -y <packageName>} command, rejecting unsafe package names.
     */
    @NonNull
    public static String buildPackageInstallCommand(@NonNull String packageName) {
        String trimmed = packageName.trim();
        if (!trimmed.matches("^[a-zA-Z0-9][a-zA-Z0-9.+_-]{0,63}$")) {
            throw new IllegalArgumentException("Invalid package name: " + packageName);
        }
        return "pkg install -y " + trimmed;
    }

    /**
     * Built-in dangerous-command patterns, used until the user saves their
     * own list in Settings. One pattern per entry: a single word matches a
     * whole command word (after normalization, so {@code $(rm},
     * {@code `rm`}, {@code \rm}, {@code r''m} and {@code $PREFIX/bin/rm} all
     * count as {@code rm}); a phrase containing a space matches as a
     * substring of one command.
     *
     * <p>This is a mistake-catcher for beginners pasting commands, not a
     * sandbox: it errs on the side of asking.</p>
     */
    private static final java.util.List<String> DEFAULT_DANGER_PATTERNS =
        Collections.unmodifiableList(Arrays.asList(
            "rm", "unlink", "rmdir", "shred", "truncate", "mkfs", "dd", "tee",
            "shutdown", "reboot", "poweroff", "halt",
            "pkg uninstall", "pkg remove", "pkg rem", "pkg del", "pkg rm",
            "apt remove", "apt purge", "apt autoremove",
            "apt-get remove", "apt-get purge", "apt-get autoremove",
            "dpkg -r", "dpkg -p", "dpkg --remove", "dpkg --purge",
            "sed -i", "-delete"
        ));

    @NonNull
    public static java.util.List<String> defaultDangerPatterns() {
        return DEFAULT_DANGER_PATTERNS;
    }

    // ---------------------------------------------------------------------
    // Danger assessment
    // ---------------------------------------------------------------------

    private static final java.util.regex.Pattern SEGMENT_SEPARATOR =
        java.util.regex.Pattern.compile("\\|&|\\|\\||&&|;|\\||(?<![<>&])&(?![>&])");
    private static final java.util.regex.Pattern BRACE_LIST =
        java.util.regex.Pattern.compile("(?<!\\$)\\{([^{}]*,[^{}]*)\\}");
    private static final java.util.Set<String> PACKAGE_MANAGERS = new java.util.HashSet<>(
        Arrays.asList("pkg", "apt", "apt-get", "aptitude", "dpkg", "npm", "pip", "pip3", "pipx"));
    private static final java.util.Set<String> REMOVE_VERBS = new java.util.HashSet<>(
        Arrays.asList("uninstall", "remove", "rem", "del", "rm", "purge", "autoremove",
            "auto-remove", "autopurge", "un", "unlink"));
    private static final java.util.Set<String> SHELLS = new java.util.HashSet<>(
        Arrays.asList("sh", "bash", "zsh", "dash", "ash", "ksh", "busybox"));
    /**
     * Commands that run another command given as their arguments. The danger
     * check looks through them ({@code env sh}, {@code nohup bash},
     * {@code xargs -0 sh -c}, ...) to the command that really runs.
     */
    private static final java.util.Set<String> WRAPPERS = new java.util.HashSet<>(
        Arrays.asList("env", "command", "builtin", "exec", "nohup", "nice", "ionice", "time",
            "timeout", "stdbuf", "xargs", "busybox", "setsid", "sudo", "doas", "unbuffer",
            "fakeroot", "watch", "flock", "chroot", "proot", "termux-chroot", "nocorrect",
            "noglob", "coproc", "then", "else", "elif", "do", "if", "while", "until", "!",
            "taskset", "chrt", "strace", "ltrace", "script"));
    /** Shells and shell-like programs that run text given to them. */
    private static final java.util.Set<String> SHELL_LIKE = new java.util.HashSet<>(
        Arrays.asList("sh", "bash", "zsh", "dash", "ash", "ksh", "busybox", "su", "tsu",
            "fish", "csh", "tcsh", "mksh", "rbash", "login", "source", ".", "eval"));
    private static final java.util.regex.Pattern INTERPRETER =
        java.util.regex.Pattern.compile(
            "(python[0-9.]*|pypy[0-9.]*|perl[0-9.]*|ruby[0-9.]*|php[0-9.]*|node|nodejs|deno|bun"
                + "|lua[0-9.]*|luajit|tclsh|rscript|julia|guile)");
    /** Words that, inside interpreter code, run or delete things. */
    private static final java.util.regex.Pattern RISKY_INTERPRETER_CODE =
        java.util.regex.Pattern.compile(
            "rmtree|unlink|\\.remove|rmdir|\\.system|popen|subprocess|__import__|exec\\(|eval\\("
                + "|child_process|execsync|spawn|`|fs\\.|file\\.delete|os\\.execute"
                // Round 3: a bare system(...) (perl/ruby/php/lua), node's rmSync family,
                // shutil, php's exec family, ruby's FileUtils, perl/ruby exec "...".
                // The check runs on text whose parentheses are already blanked, so a
                // call is matched by its name followed by optional space.
                + "|\\bsystem\\b|rmsync|rmdirsync|unlinksync|\\bshutil\\b|shell_exec|passthru"
                + "|proc_open|pcntl_exec|\\bexec\\b|\\bexec[lv][a-z]*\\b|\\beval\\b|fileutils|rm_rf|rm_r\\b");
    private static final java.util.Set<String> DOWNLOADERS = new java.util.HashSet<>(
        Arrays.asList("curl", "wget", "aria2c", "scp", "rsync", "ftp", "tftp", "nc", "ncat",
            "socat"));
    /** Placeholder marker: an operator character that sits inside quotes (see maskQuoted). */
    private static final char MASK = (char) 1;
    /** awk programs that run commands: system(), getline from a command, print to a pipe. */
    private static final java.util.regex.Pattern AWK_RUNS_COMMANDS =
        java.util.regex.Pattern.compile(
            "\\bsystem\\b|\\bgetline\\b|\\b(?:print|printf)\\b[^;}|]*(?<!\\|)\\|(?!\\|)");
    private static final java.util.Set<String> AWKS = new java.util.HashSet<>(
        Arrays.asList("awk", "gawk", "mawk", "nawk", "busybox-awk"));
    private static final java.util.Set<String> SEDS = new java.util.HashSet<>(
        Arrays.asList("sed", "gsed"));
    /** GNU sed: {@code s/x/y/e} runs the result as a command. */
    private static final java.util.regex.Pattern SED_S_COMMAND =
        java.util.regex.Pattern.compile(
            "(?:^|[\\s;{}!])s(.)(?:(?!\\1).)*\\1(?:(?!\\1).)*\\1([a-z0-9]*)");
    private static final java.util.regex.Pattern SED_Y_COMMAND =
        java.util.regex.Pattern.compile(
            "(?:^|[\\s;{}!])y(.)(?:(?!\\1).)*\\1(?:(?!\\1).)*\\1");
    private static final java.util.regex.Pattern SED_ADDRESS =
        java.util.regex.Pattern.compile("/[^/]*/[im]?");
    /** GNU sed: the {@code e} command (alone, or after an address) runs a command. */
    private static final java.util.regex.Pattern SED_E_COMMAND =
        java.util.regex.Pattern.compile("(?:^|[\\s;{}!,$0-9])e(?:\\s|$)");
    /** Variables that are fine to use as a command word (they hold a user-chosen program). */
    private static final java.util.Set<String> CALM_COMMAND_VARIABLES = new java.util.HashSet<>(
        Arrays.asList("editor", "visual", "pager", "browser"));
    private static final int MAX_PAYLOAD_DEPTH = 3;
    private static final java.util.Set<String> RUNS_TEXT = new java.util.HashSet<>(
        Arrays.asList("trap", "watch", "find", "ssh", "parallel", "script", "flock", "at",
            "batch", "screen", "tmux", "nohup"));
    private static final int MAX_ASSESSED_LENGTH = 20000;
    private static final java.util.Set<String> PROOT_DESTRUCTIVE = new java.util.HashSet<>(
        Arrays.asList("remove", "reset", "clear-cache", "rm", "uninstall", "delete"));
    private static final java.util.Set<String> GIT_DESTRUCTIVE = new java.util.HashSet<>(
        Arrays.asList("clean", "gc", "prune"));
    private static final java.util.Set<String> RECURSIVE_OWNERSHIP_COMMANDS =
        new java.util.HashSet<>(Arrays.asList("chmod", "chown", "chgrp"));

    private static final java.util.Set<String> VETTED_CATALOG_COMMANDS;
    static {
        java.util.Set<String> vetted = new java.util.HashSet<>();
        for (AgentSpec agent : INSTALLABLE_AGENTS) {
            vetted.add(agent.installCommand);
        }
        for (ToolSpec tool : INSTALLABLE_TOOLS) {
            if (tool.tryCommand != null) vetted.add(tool.tryCommand);
        }
        VETTED_CATALOG_COMMANDS = Collections.unmodifiableSet(vetted);
    }

    /**
     * Catalog commands that are known good by construction: the agent
     * installers are shipped constants that legitimately use cleanup and
     * package-removal words, so an exact match is exempt from the word
     * check. Anything typed or edited, even by one character, is assessed.
     */
    private static boolean isVettedCatalogCommand(@NonNull String command) {
        return VETTED_CATALOG_COMMANDS.contains(command.trim());
    }

    /**
     * Advances past one single-quoted argument produced by {@link #shellQuote}
     * ({@code '...'} where an embedded quote is written {@code '\''}), or
     * returns -1 when {@code s} does not hold one at {@code pos}.
     */
    private static int skipQuotedArg(@NonNull String s, int pos) {
        if (pos >= s.length() || s.charAt(pos) != '\'') return -1;
        int i = pos + 1;
        while (true) {
            int close = s.indexOf('\'', i);
            if (close < 0) return -1;
            if (s.startsWith("\\''", close + 1)) {
                i = close + 4;
            } else {
                return close + 1;
            }
        }
    }

    private static final class TemplateMatcher {
        final String[] pieces;
        final boolean pythonCalc;
        final String skeleton;

        TemplateMatcher(@NonNull String[] pieces, boolean pythonCalc, @NonNull String skeleton) {
            this.pieces = pieces;
            this.pythonCalc = pythonCalc;
            this.skeleton = skeleton;
        }
    }

    private static final List<TemplateMatcher> TEMPLATE_MATCHERS;
    static {
        List<TemplateMatcher> matchers = new ArrayList<>();
        java.util.Set<String> seenTemplates = new java.util.HashSet<>();
        List<BabyAction> all = new ArrayList<>(HOME_ACTIONS.size() + HELPER_RECIPES.size());
        all.addAll(HOME_ACTIONS);
        all.addAll(HELPER_RECIPES);
        for (BabyAction action : all) {
            String template = action.commandTemplate;
            if (template == null || !action.requiresUserInput() || !seenTemplates.add(template)) {
                continue;
            }
            boolean calc = isPythonCalcTemplate(template);
            String[] pieces = splitOnPlaceholders(template);
            String skeleton = calc
                ? "python3 -c x x"
                : template.replace(PLACEHOLDER_ARG, "x").replace(PLACEHOLDER_GLOB_ARG, "x");
            matchers.add(new TemplateMatcher(pieces, calc, skeleton));
        }
        TEMPLATE_MATCHERS = Collections.unmodifiableList(matchers);
    }

    /**
     * When {@code command} is exactly a catalog template whose only variable
     * parts are properly shell-quoted arguments, returns the template with
     * each argument replaced by a harmless word (the quoted argument cannot
     * run anything, so a folder called {@code rm} is not a dangerous
     * command). Otherwise null.
     */
    @Nullable
    private static String templateSkeleton(@NonNull String command) {
        for (TemplateMatcher matcher : TEMPLATE_MATCHERS) {
            String[] pieces = matcher.pieces;
            if (matcher.pythonCalc) {
                // The evaluator script is shipped, vetted content; only its
                // quoted argument varies.
                int end = skipQuotedArg(command, pieces[0].length());
                if (command.startsWith(pieces[0]) && end == command.length()) {
                    return matcher.skeleton;
                }
                continue;
            }
            int pos = 0;
            boolean ok = command.startsWith(pieces[0]);
            if (ok) pos = pieces[0].length();
            for (int i = 1; ok && i < pieces.length; i++) {
                pos = skipQuotedArg(command, pos);
                ok = pos >= 0 && command.startsWith(pieces[i], pos);
                if (ok) pos += pieces[i].length();
            }
            if (ok && pos == command.length()) {
                return matcher.skeleton;
            }
        }
        return null;
    }

    @NonNull
    private static String[] splitOnPlaceholders(@NonNull String template) {
        List<String> pieces = new ArrayList<>();
        int last = 0;
        int i = 0;
        while (i < template.length()) {
            int len = 0;
            if (template.startsWith(PLACEHOLDER_ARG, i)) len = PLACEHOLDER_ARG.length();
            else if (template.startsWith(PLACEHOLDER_GLOB_ARG, i)) len = PLACEHOLDER_GLOB_ARG.length();
            if (len > 0) {
                pieces.add(template.substring(last, i));
                i += len;
                last = i;
            } else {
                i++;
            }
        }
        pieces.add(template.substring(last));
        return pieces.toArray(new String[0]);
    }

    /**
     * Unicode-folds and lowercases a command, drops the shell's quoting
     * (backslashes, quote characters, empty {@code ''} pairs) and expands
     * simple brace lists, so {@code \rm}, {@code r''m} and
     * {@code {rm,-rf,~}} all read as {@code rm}. Newlines become command
     * separators. Command-substitution syntax is kept; see
     * {@link #flattenSubstitutions}.
     */
    @NonNull
    static String dequote(@NonNull String command) {
        String s = java.text.Normalizer.normalize(command, java.text.Normalizer.Form.NFKC)
            .toLowerCase(Locale.US);
        s = s.replace("\\\r\n", "").replace("\\\n", "").replace("\\\r", "");
        s = s.replace("\r\n", ";").replace('\r', ';').replace('\n', ';');
        s = s.replace("\\", "").replace("'", "").replace("\"", "");
        for (int i = 0; i < 8; i++) {
            java.util.regex.Matcher m = BRACE_LIST.matcher(s);
            if (!m.find()) break;
            s = m.replaceAll(" $1 ").replace(',', ' ');
        }
        return s;
    }

    /** Turns {@code $(}, backticks and parentheses into plain separators. */
    @NonNull
    static String flattenSubstitutions(@NonNull String dequoted) {
        return dequoted.replace("$(", " ").replace('`', ' ')
            .replace('(', ' ').replace(')', ' ');
    }

    /**
     * Quote-aware pre-pass. Inside a quoted string the shell operators
     * semicolon, pipe, ampersand, redirect signs and newlines are plain text, so they are replaced by
     * a two-character marker ({@code MASK} + letter) before the command is
     * split into segments. {@code python3 -c "import sys; print(1)"},
     * {@code git commit -m "wip; [skip ci]"} and {@code grep -E "zsh|bash"}
     * therefore stay one command each. A double-quoted span that holds
     * {@code $(} or a backtick is left alone, because the shell does run
     * what is inside it. An unterminated quote is left alone too (fail
     * safe). Commands that run text (shells, wrappers, {@code trap}) get the
     * unmasked text assessed again, see {@link #unmask}.
     *
     * <p>Round 4: this is now the output of a real shell lexer ({@link #lex}):
     * comments end at the newline and do not open quotes, and here-document
     * bodies are taken out of the command line.</p>
     */
    @NonNull
    static String maskQuoted(@NonNull String raw) {
        return lex(raw).text.toString();
    }

    /** One word of a simple command, as the shell would see it after quote removal. */
    static final class Word {
        /** Quotes and escapes removed; expansions are left as written. */
        final String value;
        /** Holds an expansion the shell evaluates: {@code $x}, {@code ${x}}, {@code $(..)}, a backtick. */
        final boolean live;
        final boolean quoted;
        /** Has an unquoted wildcard. */
        final boolean glob;
        /** A redirection operator such as {@code >>}, {@code 2>}, {@code <<}, {@code <>}. */
        final boolean redirect;

        Word(String value, boolean live, boolean quoted, boolean glob, boolean redirect) {
            this.value = value;
            this.live = live;
            this.quoted = quoted;
            this.glob = glob;
            this.redirect = redirect;
        }
    }

    /** One simple command of the top-level command line. */
    static final class Cmd {
        /** The separator before it: "", ";", "&&", "||", "|", "|&", "&" or "\n". */
        final String sep;
        final List<Word> words;

        Cmd(String sep, List<Word> words) {
            this.sep = sep;
            this.words = words;
        }
    }

    /** Result of {@link #lex}. */
    static final class Lexed {
        /** Comments and here-document bodies removed, quoted operators masked. */
        final StringBuilder text = new StringBuilder();
        final List<Cmd> commands = new ArrayList<>();
        /** Texts a shell will run as commands of their own (here-document bodies fed to a shell). */
        final List<String> nested = new ArrayList<>();
        /** Contents of {@code $(...)}, backticks and {@code <(...)}. */
        final List<String> substitutions = new ArrayList<>();
        /** The lexer could not read the line safely (open quote, odd construct). */
        boolean uncertain;
        /** More than one command line (a newline between commands). */
        boolean multiline;
        boolean processSubstitution;
        boolean grouping;
    }

    private static final class Frame {
        final char kind; // 'T' top, 'D' double quote, 'S' $( ... ), 'B' backtick
        final int outStart;
        final int rawStart;
        boolean live;

        Frame(char kind, int outStart, int rawStart) {
            this.kind = kind;
            this.outStart = outStart;
            this.rawStart = rawStart;
        }
    }

    private static final class PendingHeredoc {
        final String delimiter;
        final boolean quoted;
        final boolean stripTabs;
        final String receiver;

        PendingHeredoc(String delimiter, boolean quoted, boolean stripTabs, String receiver) {
            this.delimiter = delimiter;
            this.quoted = quoted;
            this.stripTabs = stripTabs;
            this.receiver = receiver;
        }
    }

    /** Programs that only read a here-document as data. */
    private static final java.util.Set<String> DATA_READERS = new java.util.HashSet<>(
        Arrays.asList("cat", "grep", "wc", "sort", "uniq", "head", "tail", "cut", "tr", "nl",
            "tac", "fold", "less", "more", "base64", "fgrep", "egrep"));

    private static boolean isWordStartBoundary(@NonNull String raw, int i) {
        if (i == 0) return true;
        char p = raw.charAt(i - 1);
        return p == ' ' || p == '\t' || p == '\n' || p == '\r' || p == ';' || p == '&'
            || p == '|' || p == '(';
    }

    /**
     * Lexes a command line the way a POSIX shell reads it, as far as the danger
     * check needs: quotes (single, double, nested {@code $(...)}), comments
     * (a {@code #} at the start of a word, outside quotes), here-documents,
     * simple-command words and separators. Anything it cannot read with
     * certainty sets {@link Lexed#uncertain}, which makes the gate ask.
     */
    @NonNull
    static Lexed lex(@NonNull String raw) {
        Lexed lx = new Lexed();
        StringBuilder out = lx.text;
        java.util.ArrayDeque<Frame> st = new java.util.ArrayDeque<>();
        st.push(new Frame('T', 0, 0));
        StringBuilder wv = new StringBuilder();
        boolean wStarted = false, wLive = false, wQuoted = false, wGlob = false;
        List<Word> cur = new ArrayList<>();
        String sepBefore = "";
        List<PendingHeredoc> pending = new ArrayList<>();
        int n = raw.length();
        int i = 0;
        while (i < n) {
            Frame f = st.peek();
            char c = raw.charAt(i);
            boolean top = st.size() == 1;
            // Words are tracked while at the top level or inside a double quote that sits there.
            boolean tokenLevel = top || (st.size() == 2 && f.kind == 'D');
            if (c == '\\') {
                if (i + 1 < n) {
                    char d = raw.charAt(i + 1);
                    if (d == '\n') { // line continuation
                        i += 2;
                        continue;
                    }
                    out.append(c).append(d);
                    if (f.kind != 'D' || d == '$' || d == '`' || d == '"' || d == '\\') wv.append(d);
                    else wv.append(c).append(d);
                    wStarted = true;
                    wQuoted = true;
                    i += 2;
                } else {
                    out.append(c);
                    i++;
                }
                continue;
            }
            if (f.kind == 'D') {
                if (c == '"') {
                    st.pop();
                    String body = out.substring(f.outStart + 1);
                    out.setLength(f.outStart + 1);
                    out.append(f.live ? body : maskOperators(body, false));
                    out.append('"');
                    i++;
                    continue;
                }
                if (c == '$' && i + 1 < n && raw.charAt(i + 1) == '(') {
                    f.live = true;
                    st.push(new Frame('S', out.length(), i + 2));
                    out.append("$(");
                    wv.append("$(");
                    wLive = true;
                    i += 2;
                    continue;
                }
                if (c == '`') {
                    f.live = true;
                    st.push(new Frame('B', out.length(), i + 1));
                    out.append(c);
                    wv.append(c);
                    wLive = true;
                    i++;
                    continue;
                }
                if (c == '$') {
                    wLive = true;
                    if (braceBodyUncertain(raw, i)) lx.uncertain = true;
                }
                out.append(c);
                wv.append(c);
                i++;
                continue;
            }
            // Top level, or inside $( ... ) / backticks (nested: no tokenizing).
            switch (c) {
                case ' ':
                case '\t':
                case '\r':
                    if (top) {
                        if (wStarted) {
                            cur.add(new Word(wv.toString(), wLive, wQuoted, wGlob, false));
                            wv.setLength(0);
                            wStarted = wLive = wQuoted = wGlob = false;
                        }
                    } else {
                        wv.append(c);
                    }
                    out.append(c);
                    i++;
                    continue;
                case '\n':
                    if (top) {
                        if (wStarted) {
                            cur.add(new Word(wv.toString(), wLive, wQuoted, wGlob, false));
                            wv.setLength(0);
                            wStarted = wLive = wQuoted = wGlob = false;
                        }
                        if (!cur.isEmpty()) {
                            lx.commands.add(new Cmd(sepBefore, cur));
                            cur = new ArrayList<>();
                        }
                        sepBefore = "\n";
                        out.append('\n');
                        i++;
                        if (!pending.isEmpty()) {
                            i = readHeredocBodies(raw, i, pending, lx);
                            pending.clear();
                        }
                        continue;
                    }
                    wv.append(c);
                    out.append(c);
                    i++;
                    continue;
                case ';':
                case '|':
                case '&':
                    if (top) {
                        int len = 1;
                        if (i + 1 < n) {
                            char d = raw.charAt(i + 1);
                            if ((c == '&' && d == '&') || (c == '|' && (d == '|' || d == '&'))
                                || (c == ';' && d == ';')) len = 2;
                        }
                        if (c == '&' && len == 1 && i + 1 < n && raw.charAt(i + 1) == '>') {
                            // &> / &>> redirect, handled with the redirect operators below
                            break;
                        }
                        if (wStarted) {
                            cur.add(new Word(wv.toString(), wLive, wQuoted, wGlob, false));
                            wv.setLength(0);
                            wStarted = wLive = wQuoted = wGlob = false;
                        }
                        String sep = raw.substring(i, i + len);
                        if (!cur.isEmpty()) {
                            lx.commands.add(new Cmd(sepBefore, cur));
                            cur = new ArrayList<>();
                        }
                        sepBefore = sep;
                        out.append(sep);
                        i += len;
                        continue;
                    }
                    wv.append(c);
                    out.append(c);
                    i++;
                    continue;
                case '#':
                    if (!wStarted && isWordStartBoundary(raw, i)) {
                        if (top) {
                            while (i < n && raw.charAt(i) != '\n') i++;
                            continue;
                        }
                        lx.uncertain = true; // a comment inside a substitution
                    }
                    wStarted = true;
                    out.append(c);
                    wv.append(c);
                    i++;
                    continue;
                default:
                    break;
            }
            if (c == '<' || c == '>' || (c == '&' && top)) {
                if (c != '&' && i + 1 < n && raw.charAt(i + 1) == '(') {
                    lx.processSubstitution = true;
                    st.push(new Frame('S', out.length(), i + 2));
                    out.append(c).append('(');
                    wv.append(c).append('(');
                    wStarted = true;
                    wLive = true;
                    i += 2;
                    continue;
                }
                if (!top) {
                    out.append(c);
                    wv.append(c);
                    i++;
                    continue;
                }
                // Redirection operator, with an optional file-descriptor number before it.
                String fd = "";
                if (wStarted && !wQuoted && isDigits(wv)) {
                    fd = wv.toString();
                    wv.setLength(0);
                    wStarted = wLive = wQuoted = wGlob = false;
                } else if (wStarted) {
                    cur.add(new Word(wv.toString(), wLive, wQuoted, wGlob, false));
                    wv.setLength(0);
                    wStarted = wLive = wQuoted = wGlob = false;
                }
                int j = i;
                if (raw.charAt(j) == '&') j++;
                while (j < n && (raw.charAt(j) == '<' || raw.charAt(j) == '>')) j++;
                if (j < n && (raw.charAt(j) == '&' || raw.charAt(j) == '|') && j > i) j++;
                if (j < n && raw.charAt(j) == '-' && raw.startsWith("<<", i)) j++;
                String op = fd + raw.substring(i, j);
                out.append(raw, i, j);
                cur.add(new Word(op, false, false, false, true));
                i = j;
                String bare = redirectOp(op);
                if (bare.equals("<<") || bare.equals("<<-")) {
                    // Here-document: read the delimiter word now, the body at the next newline.
                    int k = i;
                    while (k < n && (raw.charAt(k) == ' ' || raw.charAt(k) == '\t')) {
                        out.append(raw.charAt(k));
                        k++;
                    }
                    StringBuilder delim = new StringBuilder();
                    boolean dq = false;
                    int start = k;
                    while (k < n) {
                        char d = raw.charAt(k);
                        if (d == '\'' || d == '"') {
                            int close = raw.indexOf(d, k + 1);
                            dq = true;
                            if (close < 0) {
                                lx.uncertain = true;
                                delim.append(raw, k + 1, n);
                                k = n;
                                break;
                            }
                            delim.append(raw, k + 1, close);
                            k = close + 1;
                        } else if (d == '\\' && k + 1 < n) {
                            delim.append(raw.charAt(k + 1));
                            dq = true;
                            k += 2;
                        } else if (Character.isWhitespace(d) || d == ';' || d == '&' || d == '|'
                            || d == '<' || d == '>' || d == '(' || d == ')') {
                            break;
                        } else {
                            delim.append(d);
                            k++;
                        }
                    }
                    if (delim.length() == 0) lx.uncertain = true;
                    out.append(raw, start, Math.min(k, n));
                    cur.add(new Word(delim.toString(), false, dq, false, false));
                    pending.add(new PendingHeredoc(delim.toString(), dq, bare.equals("<<-"),
                        receiverOf(cur)));
                    i = k;
                }
                continue;
            }
            if (c == '\'') {
                int close = raw.indexOf('\'', i + 1);
                if (close < 0) {
                    lx.uncertain = true;
                    out.append(raw, i, n);
                    wv.append(raw, i + 1, n);
                    wStarted = wQuoted = true;
                    i = n;
                    continue;
                }
                if (i > 0 && raw.charAt(i - 1) == '$') lx.uncertain = true; // $'...' ANSI-C
                String body = raw.substring(i + 1, close);
                out.append('\'').append(maskOperators(body, true)).append('\'');
                wv.append(body);
                wStarted = wQuoted = true;
                i = close + 1;
                continue;
            }
            if (c == '"') {
                st.push(new Frame('D', out.length(), i + 1));
                out.append('"');
                wStarted = wQuoted = true;
                i++;
                continue;
            }
            if (c == '`') {
                if (f.kind == 'B') {
                    st.pop();
                    lx.substitutions.add(raw.substring(f.rawStart, i));
                } else {
                    st.push(new Frame('B', out.length(), i + 1));
                }
                out.append(c);
                wv.append(c);
                wStarted = wLive = true;
                i++;
                continue;
            }
            if (c == '$') {
                if (i + 1 < n && raw.charAt(i + 1) == '(') {
                    st.push(new Frame('S', out.length(), i + 2));
                    out.append("$(");
                    wv.append("$(");
                    wStarted = wLive = true;
                    i += 2;
                    continue;
                }
                if (braceBodyUncertain(raw, i)) lx.uncertain = true;
                wLive = true;
                wStarted = true;
                out.append(c);
                wv.append(c);
                i++;
                continue;
            }
            if (c == ')' && f.kind == 'S') {
                st.pop();
                lx.substitutions.add(raw.substring(f.rawStart, i));
                out.append(c);
                wv.append(c);
                i++;
                continue;
            }
            if (c == '(') lx.grouping = true;
            if (c == '*' || c == '?' || c == '[') wGlob = true;
            wStarted = true;
            out.append(c);
            wv.append(c);
            i++;
        }
        if (st.size() > 1) lx.uncertain = true;
        if (wStarted) cur.add(new Word(wv.toString(), wLive, wQuoted, wGlob, false));
        if (!cur.isEmpty()) lx.commands.add(new Cmd(sepBefore, cur));
        lx.multiline = hasNewlineSeparator(lx.commands);
        return lx;
    }

    /**
     * Round 7: true when raw has a {@code ${ ... }} at {@code at} that this lexer cannot read
     * with certainty: no closing brace, or a body with a quote, an escape, a substitution or a
     * newline (a } inside quotes does not end the expansion, and the quote rules of the body are
     * not the ones of the surrounding line). The gate asks about such a line.
     */
    private static boolean braceBodyUncertain(@NonNull String raw, int at) {
        if (at + 1 >= raw.length() || raw.charAt(at + 1) != '{') return false;
        int depth = 1;
        for (int j = at + 2; j < raw.length(); j++) {
            char c = raw.charAt(j);
            if (c == '"' || c == '\'' || c == '`' || c == '\\' || c == '\n') return true;
            if (c == '$' && j + 1 < raw.length() && raw.charAt(j + 1) == '(') return true;
            if (c == '{') depth++;
            else if (c == '}' && --depth == 0) return false;
        }
        return true;
    }

    private static boolean hasNewlineSeparator(@NonNull List<Cmd> commands) {
        for (int k = 1; k < commands.size(); k++) {
            if (commands.get(k).sep.equals("\n")) return true;
        }
        return false;
    }

    /** The program a here-document is fed to: the first word that is not an assignment or a redirect. */
    @NonNull
    private static String receiverOf(@NonNull List<Word> words) {
        for (int k = 0; k < words.size(); k++) {
            Word w = words.get(k);
            if (w.redirect) {
                k++; // its target
                continue;
            }
            if (ASSIGNMENT_WORD.matcher(w.value).matches()) continue;
            return baseName(w.value).toLowerCase(Locale.US);
        }
        return "";
    }

    /**
     * Reads the here-document bodies that start at {@code pos}, hands the ones a shell will run
     * (or that expand substitutions) on as nested commands, and drops the rest.
     * Returns the index after the last delimiter line.
     */
    private static int readHeredocBodies(
        @NonNull String raw, int pos, @NonNull List<PendingHeredoc> pending, @NonNull Lexed lx) {
        int n = raw.length();
        int i = pos;
        for (PendingHeredoc h : pending) {
            StringBuilder body = new StringBuilder();
            boolean closed = false;
            while (i < n) {
                int e = raw.indexOf('\n', i);
                String line = e < 0 ? raw.substring(i) : raw.substring(i, e);
                i = e < 0 ? n : e + 1;
                String cmp = h.stripTabs ? line.replaceFirst("^\t+", "") : line;
                if (cmp.equals(h.delimiter)) {
                    closed = true;
                    break;
                }
                body.append(line).append('\n');
            }
            if (!closed) lx.uncertain = true;
            String text = body.toString();
            boolean live = !h.quoted && (text.contains("$(") || text.indexOf('`') >= 0);
            if (isShellLike(h.receiver)) {
                lx.nested.add(text);
            } else if (DATA_READERS.contains(h.receiver)) {
                if (live) lx.nested.add(text);
            } else {
                // An interpreter, ssh, sqlite3 ... reads code or commands from the body.
                lx.uncertain = true;
                if (live) lx.nested.add(text);
            }
        }
        return i;
    }

    /** Replaces the shell operators in the body of a quoted string by markers. */
    @NonNull
    private static String maskOperators(@NonNull String body, boolean single) {
        StringBuilder sb = null;
        for (int k = 0; k < body.length(); k++) {
            char d = body.charAt(k);
            String marker = maskLetter(d);
            if (marker == null && single) {
                if (d == '$') marker = "d";
                else if (d == '`') marker = "b";
            }
            if (marker != null) {
                if (sb == null) sb = new StringBuilder(body.length() + 8).append(body, 0, k);
                sb.append(MASK).append(marker);
            } else if (sb != null) {
                sb.append(d);
            }
        }
        return sb == null ? body : sb.toString();
    }

    @Nullable
    private static String maskLetter(char c) {
        switch (c) {
            case ';': return "s";
            case '|': return "p";
            case '&': return "a";
            case '>': return "g";
            case '<': return "l";
            case '\n': return "n";
            case '\r': return "r";
            default: return null;
        }
    }

    /** Puts the operator characters hidden by {@link #maskQuoted} back. */
    @NonNull
    static String unmask(@NonNull String masked) {
        if (masked.indexOf(MASK) < 0) return masked;
        StringBuilder out = new StringBuilder(masked.length());
        for (int i = 0; i < masked.length(); i++) {
            char c = masked.charAt(i);
            if (c == MASK && i + 1 < masked.length()) {
                char l = masked.charAt(i + 1);
                char orig = l == 's' ? ';' : l == 'p' ? '|' : l == 'a' ? '&' : l == 'g' ? '>'
                    : l == 'l' ? '<' : l == 'n' ? '\n' : l == 'r' ? '\r' : l == 'd' ? '$'
                    : l == 'b' ? '`' : '\0';
                if (orig != '\0') {
                    out.append(orig);
                    i++;
                    continue;
                }
            }
            out.append(c);
        }
        return out.toString();
    }

    // ---------------------------------------------------------------------
    // Round 6: precompiled patterns for the per-word hot paths (a 20k-character line has
    // thousands of words; compiling a regex for each one made worst cases slow).
    // ---------------------------------------------------------------------

    private static final java.util.regex.Pattern WHITESPACE_RUN =
        java.util.regex.Pattern.compile("\\s+");
    private static final java.util.regex.Pattern LOWER_NAME =
        java.util.regex.Pattern.compile("[a-z_][a-z0-9_]*");
    private static final java.util.regex.Pattern ASSIGNMENT_WORD =
        java.util.regex.Pattern.compile("[A-Za-z_][A-Za-z0-9_]*\\+?=.*", java.util.regex.Pattern.DOTALL);
    private static final java.util.regex.Pattern REDIRECT_WORD =
        java.util.regex.Pattern.compile("(\\d*|&)(>>?|<<?<?|>&|<&)\\S*");
    private static final java.util.regex.Pattern BARE_REDIRECT_WORD =
        java.util.regex.Pattern.compile("(\\d*|&)(>>?|<<?<?|>&|<&)");
    private static final java.util.regex.Pattern DURATION_WORD =
        java.util.regex.Pattern.compile("[0-9.]+[smhd]?");

    /** The operator of a redirect word without its leading file-descriptor digits. */
    @NonNull
    private static String redirectOp(@NonNull String word) {
        int i = 0;
        while (i < word.length() && word.charAt(i) >= '0' && word.charAt(i) <= '9') i++;
        return i == 0 ? word : word.substring(i);
    }

    private static boolean isDigits(@NonNull CharSequence v) {
        if (v.length() == 0) return false;
        for (int i = 0; i < v.length(); i++) {
            char c = v.charAt(i);
            if (c < '0' || c > '9') return false;
        }
        return true;
    }

    // ---------------------------------------------------------------------
    // Round 4: allowlist and fail-safe analysis
    // ---------------------------------------------------------------------

    /**
     * Shown when a command holds something the check cannot judge. Deliberately
     * generic: a precise-sounding label that is wrong is worse than an honest one.
     */
    public static final String GENERIC_DANGER_LABEL =
        "This command does things the app can't check";

    /** Programs whose arguments are only files, words and harmless flags. */
    private static final java.util.Set<String> PLAIN_PROGRAMS = new java.util.HashSet<>(
        Arrays.asList("ls", "pwd", "cat", "less", "more", "head", "tail", "wc", "sort", "uniq",
            "cut", "tr", "nl", "tac", "fold", "echo", "printf", "mkdir", "touch", "date", "uname",
            "whoami", "id", "hostname", "df", "du", "free", "uptime", "ps", "which", "type",
            "stat", "file", "tree", "clear", "history", "man", "basename", "dirname", "realpath",
            "readlink", "true", "false", "sleep", "ping", "nano", "vim", "vi", "nvim", "micro",
            "top", "htop", "neofetch", "termux-info", "termux-setup-storage", "unzip", "zip",
            "export", "unset", "read", "test", "[", "[[", "]]", "cd", "ll", "la", "diff", "cmp",
            "md5sum", "sha256sum", "sha1sum", "cal", "bc", "seq", "env", "printenv", "nproc",
            "lscpu", "ifconfig", "ip", "termux-battery-status", "termux-clipboard-get",
            "termux-clipboard-set", "termux-open-url", "termux-toast", "termux-vibrate",
            "exit", "return", "pause", "yes", "wait", "jobs", "fg", "bg", "locale", "tput",
            "mktemp", "column", "rev", "expand", "paste", "join", "comm", "split", "xxd",
            "hexdump", "od", "strings", "gzip", "gunzip", "zcat", "bzip2", "xz", "tar", "jq", "bat",
            "batcat", "eza", "exa", "lsd", "ncdu", "nslookup", "dig", "traceroute", "whois"));
    /** Programs that run code the user wrote or downloaded (not allowed after a download). */
    private static final java.util.Set<String> BUILD_TOOLS = new java.util.HashSet<>(
        Arrays.asList("gcc", "g++", "clang", "clang++", "cc", "c++", "make", "cmake", "ninja",
            "cargo", "rustc", "go", "javac", "java", "tsc", "gradle", "mvn"));
    /** Words of shell control flow: the command that follows them is judged on its own. */
    private static final java.util.Set<String> CONTROL_WORDS = new java.util.HashSet<>(
        Arrays.asList("for", "while", "until", "do", "done", "if", "then", "else", "elif", "fi",
            "in", "select", "case", "esac", "!"));
    private static final java.util.Set<String> ASSIGN_BLOCKED = new java.util.HashSet<>(
        Arrays.asList("path", "ifs", "env", "bash_env", "shellopts", "bashopts", "ps1", "ps2",
            "ps4", "prompt_command", "home", "shell", "prefix", "tmpdir", "enter"));
    private static final java.util.Set<String> GIT_SAFE_VERBS = new java.util.HashSet<>(
        Arrays.asList("status", "log", "diff", "add", "commit", "push", "pull", "clone", "fetch",
            "show", "init", "remote", "blame", "shortlog", "ls-files", "rev-parse"));
    private static final java.util.Set<String> PKG_SAFE_VERBS = new java.util.HashSet<>(
        Arrays.asList("install", "update", "upgrade", "search", "list", "show", "full-upgrade",
            "reinstall", "list-installed", "policy", "depends", "files", "list-all", "info",
            "edit-sources", "clean", "autoclean"));
    private static final java.util.Set<String> PIP_SAFE_VERBS = new java.util.HashSet<>(
        Arrays.asList("install", "list", "show", "freeze", "search", "download", "check", "help"));
    private static final java.util.Set<String> NPM_SAFE_VERBS = new java.util.HashSet<>(
        Arrays.asList("install", "i", "ci", "run", "start", "test", "ls", "list", "view", "search",
            "init", "update", "outdated", "info", "help", "version", "root", "audit"));
    private static final java.util.regex.Pattern INTERPRETER_RUNS_PROCESS =
        java.util.regex.Pattern.compile("\\bexec[a-z]*\\b|\\bspawn[a-z]*\\b|\\bfork\\b|\\bpopen\\b");

    private static final class AllowState {
        boolean downloader;
        /** The command being judged is fed by a pipe. */
        boolean piped;
        final int depth;

        AllowState(int depth) {
            this.depth = depth;
        }
    }

    /** True when the command line only holds simple, known-safe commands. */
    private static boolean isAllowlisted(@NonNull Lexed lx, int depth) {
        if (lx.uncertain || lx.processSubstitution || lx.grouping || !lx.nested.isEmpty()
            || depth > MAX_PAYLOAD_DEPTH) {
            return false;
        }
        for (String inner : lx.substitutions) {
            if (!isAllowlisted(lex(inner), depth + 1)) return false;
        }
        AllowState state = new AllowState(depth);
        for (Cmd cmd : lx.commands) {
            state.piped = cmd.sep.equals("|") || cmd.sep.equals("|&");
            if (!allowCommand(cmd.words, state)) return false;
        }
        return true;
    }

    private static boolean plainRedirectTarget(@NonNull Word target) {
        String t = target.value.toLowerCase(Locale.US);
        if (t.equals("/dev/null") || t.equals("/dev/stdout") || t.equals("/dev/stderr")) return true;
        if (target.glob) return false;
        return !isSensitiveWriteTarget(t);
    }

    /** Splits the words of a command into redirects (checked here) and the rest. Null = not allowed. */
    @Nullable
    private static List<Word> stripRedirects(@NonNull List<Word> words) {
        List<Word> rest = new ArrayList<>();
        for (int i = 0; i < words.size(); i++) {
            Word w = words.get(i);
            if (!w.redirect) {
                rest.add(w);
                continue;
            }
            String op = redirectOp(w.value);
            if (op.equals("<<<") || op.equals("<<") || op.equals("<<-") || op.equals("<")) {
                if (i + 1 >= words.size()) return null;
                i++;
                continue;
            }
            boolean dup = op.equals(">&") || op.equals("<&");
            if (op.equals(">") || op.equals(">>") || op.equals("&>") || op.equals("&>>") || dup) {
                if (i + 1 >= words.size()) return null;
                Word target = words.get(++i);
                if (dup && target.value.matches("\\d+|-")) continue;
                if (!plainRedirectTarget(target)) return null;
                continue;
            }
            return null; // <>, >|, ...
        }
        return rest;
    }

    private static boolean hasInputRedirect(@NonNull List<Word> words) {
        for (Word w : words) {
            if (w.redirect && redirectOp(w.value).startsWith("<")) return true;
        }
        return false;
    }

    private static boolean isAssignment(@NonNull Word w) {
        // Round 7 (speed): an assignment has an = after a name; most words have none.
        return !w.redirect && !w.quoted && w.value.indexOf('=') > 0
            && ASSIGNMENT_WORD.matcher(w.value).matches();
    }

    private static boolean assignmentAllowed(@NonNull Word w) {
        String name = w.value.substring(0, w.value.indexOf('=')).toLowerCase(Locale.US);
        return !ASSIGN_BLOCKED.contains(name) && !name.startsWith("ld_")
            && !name.startsWith("bash_func") && !name.startsWith("npm_config")
            && !name.startsWith("python") && !name.startsWith("node_options")
            && !name.startsWith("git_");
    }

    /**
     * Index of the word that starts the command proper: after assignments, shell control words
     * ({@code do}, {@code then} ...) and a {@code case} label such as {@code aarch64)}.
     */
    private static int commandStart(@NonNull List<Word> rest) {
        int i = 0;
        while (i < rest.size() && isAssignment(rest.get(i))) i++;
        while (i < rest.size() && !rest.get(i).live) {
            String v = rest.get(i).value;
            // `for x in a b`: a word list, not a command.
            if (v.equals("for") || v.equals("select")) return rest.size();
            // `case WORD in PATTERN) command`: the arm's command starts after the first word
            // that ends with `)` (a pattern such as `aarch64)` or `*)`).
            if (v.equals("case")) {
                int open = caseArmOpen(rest, i);
                if (open < 0) return rest.size();
                i = open + 1;
                continue;
            }
            if (CONTROL_WORDS.contains(v) || (v.endsWith(")") && !rest.get(i).quoted)) i++;
            else break;
        }
        return i;
    }

    /** Index of the word that closes the first pattern of a {@code case} at {@code at}, or -1. */
    private static int caseArmOpen(@NonNull List<Word> rest, int at) {
        // case WORD in PATTERN) ...
        if (at + 3 >= rest.size() || !rest.get(at + 2).value.equals("in")) return -1;
        for (int j = at + 3; j < rest.size(); j++) {
            Word w = rest.get(j);
            if (!w.quoted && w.value.endsWith(")")) return j;
        }
        return -1;
    }

    /** {@code case x in a)cmd}: the pattern's closing parenthesis is glued to the command. */
    private static boolean caseArmGlued(@NonNull List<Word> rest, int at) {
        if (caseArmOpen(rest, at) >= 0) return false;
        for (int j = at + 3; j < rest.size(); j++) {
            Word w = rest.get(j);
            if (!w.quoted && w.value.indexOf(')') >= 0) return true;
        }
        return false;
    }

    /** One simple command. Redirects are checked, then the command word decides. */
    private static boolean allowCommand(@NonNull List<Word> words, @NonNull AllowState st) {
        List<Word> rest = stripRedirects(words);
        if (rest == null) return false;
        int i = 0;
        while (i < rest.size() && isAssignment(rest.get(i))) {
            if (!assignmentAllowed(rest.get(i))) return false;
            i++;
        }
        if (i >= rest.size()) return true; // only assignments (and redirects)
        i = commandStart(rest);
        if (i >= rest.size()) return true;
        List<Word> cmdWords = rest.subList(i, rest.size());
        Word first = cmdWords.get(0);
        boolean testBracket = first.value.equals("[") || first.value.equals("[[")
            || first.value.equals("]]");
        if (first.live || (first.glob && !testBracket) || first.value.indexOf('/') >= 0
            || first.value.isEmpty()) {
            return false;
        }
        String name = first.value;
        List<Word> args = cmdWords.subList(1, cmdWords.size());
        if (DOWNLOADERS.contains(name)) {
            // Only the plain HTTP downloaders; scp, rsync, nc, socat ... can send or run things.
            if (!(name.equals("curl") || name.equals("wget") || name.equals("aria2c"))) return false;
            if (!downloadAllowed(name, args)) return false;
            if (downloadWritesFile(name, args)) st.downloader = true;
            return true;
        }
        boolean runsCode = isInterpreter(name) || BUILD_TOOLS.contains(name)
            || name.equals("npm") || name.equals("pip") || name.equals("pip3") || name.equals("pipx")
            || name.equals("node");
        if (runsCode && st.downloader) return false;
        if (PLAIN_PROGRAMS.contains(name)) {
            if (name.equals("env") || name.equals("tar")) {
                return envOrTarAllowed(name, args) && noSensitiveOperand(args);
            }
            if (EDITORS.contains(name)) return editorArgsPlain(args);
            if (name.equals("export") || name.equals("unset") || name.equals("read")) {
                for (Word a : args) {
                    if (a.value.startsWith("-")) continue;
                    String v = a.value;
                    if (v.indexOf('=') > 0 && !assignmentAllowed(a)) return false;
                    String bare = v.indexOf('=') > 0 ? v.substring(0, v.indexOf('=')) : v;
                    if (ASSIGN_BLOCKED.contains(bare.toLowerCase(Locale.US))) return false;
                }
                return true;
            }
            if (SENSITIVE_OPERAND_PROGRAMS.contains(name)) return noSensitiveOperand(args);
            return true;
        }
        if (BUILD_TOOLS.contains(name)) return !st.downloader;
        switch (name) {
            case "grep": case "egrep": case "fgrep": case "rg":
                for (Word a : args) if (a.value.startsWith("--pre") || a.value.equals("--exec")) return false;
                return true;
            case "find":
                return findAllowed(args, st);
            case "git":
                return gitAllowed(args);
            case "pkg": case "apt": case "apt-get": case "aptitude":
                return firstVerbIn(args, PKG_SAFE_VERBS);
            case "dpkg":
                for (Word a : args) {
                    if (a.value.equals("-l") || a.value.equals("-L") || a.value.equals("-s")
                        || a.value.equals("-S") || a.value.equals("--list")) return true;
                }
                return false;
            case "pip": case "pip3":
                return firstVerbIn(args, PIP_SAFE_VERBS);
            case "npm": case "pnpm": case "yarn":
                return args.isEmpty() || firstVerbIn(args, NPM_SAFE_VERBS);
            case "sed": case "gsed":
                return sedAllowed(args);
            case "awk": case "gawk": case "mawk": case "nawk":
                return awkAllowed(args);
            case "chmod":
                for (Word a : args) if (a.value.startsWith("-") || a.live || a.glob) return false;
                return true;
            case "cp": case "mv": case "ln": case "install":
                // Round 5: copying is everyday work; only a protected destination asks.
                return protectedDestination(name, args, null) == null;
            case "source": case ".":
                return false;
            case "time": case "nohup": case "nice": case "timeout": case "xargs":
                return wrapperAllowed(name, args, st);
            case "proot-distro":
                if (args.isEmpty()) return true;
                String verb = args.get(0).value;
                if (verb.equals("list") || verb.equals("install")) return true;
                if (verb.equals("login") && args.size() == 2 && !args.get(1).value.startsWith("-")
                    && !args.get(1).live) return true;
                return false;
            default:
                break;
        }
        if (SHELLS.contains(name) && !name.equals("busybox")) return shellCodeAllowed(args, st);
        if (isInterpreter(name)) {
            if (hasInputRedirect(words)) return false; // code read from a file or here-document
            if (st.piped && !interpreterHasScript(args)) return false; // code read from a pipe
            return interpreterAllowed(name, args);
        }
        return false;
    }

    /** {@code sh -c 'echo hi'}: fine when the text it runs is itself made of safe commands. */
    private static boolean shellCodeAllowed(@NonNull List<Word> args, @NonNull AllowState st) {
        if (args.size() != 2 || !args.get(0).value.matches("-[el]*c") || args.get(1).live
            || st.depth >= MAX_PAYLOAD_DEPTH) {
            return false;
        }
        Lexed inner = lex(args.get(1).value);
        return isAllowlisted(inner, st.depth + 1);
    }

    /** Long options that hand a program or script to the command. */
    private static final java.util.regex.Pattern EXEC_LONG_OPTION = java.util.regex.Pattern.compile(
        "^--(to-command|use-compress-program|checkpoint-action|info-script|new-volume-script"
            + "|rsh-command|exec[a-z-]*|pre|upload-pack|receive-pack|command|eval|run-command)(=|$)");

    private static final java.util.Set<String> EDITORS = new java.util.HashSet<>(
        Arrays.asList("nano", "vim", "vi", "nvim", "micro", "less", "more", "man"));
    private static final java.util.Set<String> SENSITIVE_OPERAND_PROGRAMS =
        new java.util.HashSet<>(Arrays.asList("sort", "uniq", "zip", "unzip", "gzip", "gunzip",
            "bzip2", "xz", "split", "xxd", "tar"));

    /** Editors and pagers: file names only, no option that runs a command ({@code vim -c}, {@code +!sh}). */
    private static boolean editorArgsPlain(@NonNull List<Word> args) {
        for (Word a : args) {
            String v = a.value;
            if (v.startsWith("+")) return false;
            if (v.startsWith("-") && !v.equals("-R") && !v.equals("-N") && !v.equals("-m")
                && !v.equals("-n") && !v.equals("-l") && !v.equals("-r") && !v.equals("-F")) {
                return false;
            }
        }
        return true;
    }

    /** True when no operand names a sensitive place (programs that write one of their operands). */
    private static boolean noSensitiveOperand(@NonNull List<Word> args) {
        for (Word a : args) {
            if (a.value.startsWith("-")) continue;
            if (a.glob) continue;
            if (isSensitiveWriteTarget(a.value.toLowerCase(Locale.US))) return false;
        }
        return true;
    }

    /**
     * True for a "script" that is really standard input: {@code -}, {@code /dev/stdin},
     * {@code /dev/fd/N}, {@code /proc/self/fd/N}, {@code /proc/PID/fd/N}. The interpreter then
     * runs whatever is piped or redirected into it, which the app cannot read.
     */
    static boolean readsStdin(@NonNull String word) {
        String t = word.trim().toLowerCase(Locale.US);
        if (t.equals("-")) return true;
        if (t.indexOf('/') < 0) return false;
        t = t.replaceAll("/+", "/").replace("/./", "/");
        if (t.startsWith("./")) t = t.substring(2);
        return t.equals("/dev/stdin") || t.startsWith("/dev/fd/")
            || (t.startsWith("/proc/") && t.contains("/fd/"));
    }

    private static boolean interpreterHasScript(@NonNull List<Word> args) {
        for (Word a : args) {
            if (readsStdin(a.value)) return false;
            if (!a.value.startsWith("-")) return true;
            if (a.value.equals("-c") || a.value.equals("-e") || a.value.equals("-m")
                || a.value.equals("-r") || a.value.equals("-p")) {
                return true;
            }
        }
        return false;
    }

    private static boolean firstVerbIn(@NonNull List<Word> args, @NonNull java.util.Set<String> verbs) {
        for (Word a : args) {
            if (a.value.startsWith("-")) continue;
            return !a.live && verbs.contains(a.value);
        }
        return false;
    }

    private static boolean envOrTarAllowed(@NonNull String name, @NonNull List<Word> args) {
        if (name.equals("env")) return args.isEmpty(); // plain `env` lists the environment
        // tar: listing or extracting is fine; options that run programs or reach outside are not.
        for (Word a : args) {
            String v = a.value;
            if (v.startsWith("--to-command") || v.startsWith("--use-compress-program")
                || v.startsWith("--checkpoint-action") || v.startsWith("--rsh-command")
                || v.equals("-I") || v.equals("-F") || v.startsWith("--info-script")
                || v.startsWith("--new-volume-script") || v.startsWith("--absolute-names")
                || v.equals("-P")) {
                return false;
            }
            if (a.live) return false;
        }
        return true;
    }

    private static boolean findAllowed(@NonNull List<Word> args, @NonNull AllowState st) {
        for (int i = 0; i < args.size(); i++) {
            String v = args.get(i).value;
            switch (v) {
                case "-delete": case "-ok": case "-okdir": case "-fprint": case "-fprint0":
                case "-fprintf": case "-fls":
                    return false;
                case "-exec": case "-execdir": {
                    int j = i + 1;
                    List<Word> inner = new ArrayList<>();
                    while (j < args.size() && !args.get(j).value.equals(";")
                        && !args.get(j).value.equals("+")) {
                        inner.add(args.get(j));
                        j++;
                    }
                    if (j >= args.size() || inner.isEmpty()) return false;
                    if (!allowCommand(inner, st)) return false;
                    i = j;
                    break;
                }
                default:
                    break;
            }
        }
        return true;
    }

    private static boolean gitAllowed(@NonNull List<Word> args) {
        int i = 0;
        while (i < args.size() && args.get(i).value.startsWith("-")) {
            String g = args.get(i).value;
            if (g.equals("-C") && i + 1 < args.size()) {
                i += 2;
            } else if (g.equals("--version") || g.equals("--help") || g.equals("--no-pager")
                || g.equals("-p") || g.equals("--paginate") || g.equals("--no-optional-locks")) {
                i++;
            } else {
                return false; // -c key=value can run programs
            }
        }
        if (i >= args.size()) return true;
        String verb = args.get(i).value;
        if (!GIT_SAFE_VERBS.contains(verb)) return false;
        for (int j = i + 1; j < args.size(); j++) {
            String v = args.get(j).value;
            if (v.equals("-c") && !verb.equals("commit") || v.startsWith("--config")
                || v.startsWith("--upload-pack") || v.startsWith("--receive-pack")
                || v.startsWith("--exec") || v.equals("-u") && verb.equals("clone")) {
                return false;
            }
            if (verb.equals("push")) {
                if (v.equals("-f") || v.startsWith("--force") || v.startsWith("--delete")
                    || v.equals("-d") || v.startsWith("+") || v.startsWith(":") || v.contains(":")
                    && !v.startsWith("-")) {
                    return false;
                }
            }
            if (verb.equals("add") && (v.equals("-f") || v.equals("--force"))) return false;
        }
        return true;
    }

    /** True when a sed command line is a plain text filter: no in-place edit, no command running. */
    private static boolean sedAllowed(@NonNull List<Word> args) {
        if (sedInPlace(args)) return false;
        StringBuilder script = new StringBuilder();
        for (Word a : args) {
            if (a.value.equals("-f") || a.value.startsWith("--file")) return false;
            script.append(a.value).append(' ');
        }
        return !sedRunsCommands(script.toString());
    }

    /** sed's option parsing: {@code -i}, {@code -Ei}, {@code -ni}, {@code -i.bak}, {@code --in-place}. */
    static boolean sedInPlace(@NonNull List<Word> args) {
        boolean skipNext = false;
        for (Word a : args) {
            String v = a.value;
            if (skipNext) {
                skipNext = false;
                continue;
            }
            if (v.equals("--")) break;
            if (v.startsWith("--")) {
                if (v.startsWith("--in-place")) return true;
                if (v.equals("--expression") || v.equals("--file")) skipNext = true;
                continue;
            }
            if (v.length() > 1 && v.charAt(0) == '-') {
                for (int k = 1; k < v.length(); k++) {
                    char c = v.charAt(k);
                    if (c == 'i') return true;
                    if (c == 'e' || c == 'f' || c == 'l') {
                        if (k == v.length() - 1) skipNext = true;
                        break; // the rest of the cluster is the option's value
                    }
                }
            }
        }
        return false;
    }

    private static boolean awkAllowed(@NonNull List<Word> args) {
        StringBuilder code = new StringBuilder();
        for (Word a : args) {
            if (a.value.equals("-f") || a.value.startsWith("--file")) return false;
            code.append(a.value).append(' ');
        }
        return !AWK_RUNS_COMMANDS.matcher(code).find();
    }

    private static boolean wrapperAllowed(
        @NonNull String name, @NonNull List<Word> args, @NonNull AllowState st) {
        int i = 0;
        while (i < args.size()) {
            String v = args.get(i).value;
            if (v.startsWith("-") || v.matches("[0-9.]+[smhd]?")) {
                if (name.equals("xargs") && (v.equals("-I") || v.startsWith("-I") || v.equals("-i")
                    )) {
                    return false;
                }
                i++;
            } else {
                break;
            }
        }
        if (i >= args.size()) return !name.equals("timeout");
        return allowCommand(args.subList(i, args.size()), st);
    }

    private static boolean interpreterAllowed(@NonNull String name, @NonNull List<Word> args) {
        String lower = name.toLowerCase(Locale.US);
        boolean python = lower.startsWith("python") || lower.startsWith("pypy");
        boolean perl = lower.startsWith("perl");
        boolean ruby = lower.startsWith("ruby");
        boolean php = lower.startsWith("php");
        boolean node = lower.equals("node") || lower.equals("nodejs") || lower.equals("bun")
            || lower.equals("deno");
        boolean lua = lower.startsWith("lua");
        if (!(python || perl || ruby || php || node || lua)) return false;
        for (int i = 0; i < args.size(); i++) {
            Word a = args.get(i);
            String v = a.value;
            if (readsStdin(v) || a.redirect) return false;
            if (!v.startsWith("-")) return true; // a script file; the rest are its arguments
            boolean code = false;
            if (python) code = v.equals("-c");
            else if (perl) code = v.matches("-[A-Za-z]*[eE]");
            else if (ruby) code = v.matches("-[A-Za-z]*e");
            else if (php) code = v.equals("-r");
            else if (node) code = v.equals("-e") || v.equals("-p") || v.equals("--eval")
                || v.equals("--print");
            else if (lua) code = v.equals("-e");
            if (perl && v.matches("-[A-Za-z]*[ix][A-Za-z]*")) return false;
            if (python && v.equals("-m")) return true; // a module and its arguments
            if (v.equals("-")) return false;
            if (code) {
                if (i + 1 >= args.size()) return false;
                Word c = args.get(i + 1);
                if (c.live) return false;
                String codeText = c.value.toLowerCase(Locale.US);
                if (RISKY_INTERPRETER_CODE.matcher(codeText).find()
                    || INTERPRETER_RUNS_PROCESS.matcher(codeText).find()) {
                    return false;
                }
                return true;
            }
            if (v.startsWith("--eval") || v.startsWith("--exec") || v.startsWith("--require")
                || v.startsWith("--import") || v.equals("-i") && !python) {
                return false;
            }
        }
        return true;
    }

    /** Whether a downloader leaves a file behind (as opposed to printing to a pipe). */
    private static boolean downloadWritesFile(@NonNull String name, @NonNull List<Word> args) {
        if (!name.equals("curl")) {
            for (int i = 0; i < args.size(); i++) {
                String v = args.get(i).value;
                if (v.endsWith("O-") || v.equals("--output-document=-")
                    || (v.startsWith("-") && !v.startsWith("--") && v.endsWith("O")
                    && i + 1 < args.size() && args.get(i + 1).value.equals("-"))) {
                    return false;
                }
            }
            return true;
        }
        for (Word a : args) {
            String v = a.value;
            if (v.startsWith("--")) {
                if (v.startsWith("--output") || v.equals("--remote-name") || v.equals("--remote-name-all")
                    || v.equals("--remote-header-name")) {
                    return true;
                }
            } else if (v.startsWith("-") && v.length() > 1
                && (v.indexOf('o') > 0 || v.indexOf('O') > 0 || v.indexOf('J') > 0)) {
                return true;
            }
        }
        return false;
    }

    private static boolean downloadAllowed(@NonNull String name, @NonNull List<Word> args) {
        return sensitiveDownloadTarget(name, args, null) == null;
    }

    /**
     * curl / wget / aria2c: the output options decide what the command writes. Returns the first
     * output target that is sensitive (a dotfile, $PREFIX, shared storage ...), {@code "?"} when
     * the options cannot be read safely, or null. {@code targetsOut} receives the file names the
     * command writes.
     */
    @Nullable
    static String sensitiveDownloadTarget(
        @NonNull String name, @NonNull List<Word> args, @Nullable List<String> targetsOut) {
        for (int i = 0; i < args.size(); i++) {
            Word a = args.get(i);
            String v = a.value;
            if (!v.startsWith("-") || v.equals("-")) continue;
            String target = null;
            boolean takesValue = false;
            if (v.startsWith("--")) {
                String opt = v;
                String attached = null;
                int eq = v.indexOf('=');
                if (eq > 0) {
                    opt = v.substring(0, eq);
                    attached = v.substring(eq + 1);
                }
                if (opt.equals("--config")) return "?";
                if (opt.equals("--output") || opt.equals("--output-document")
                    || opt.equals("--directory-prefix") || opt.equals("--output-dir")
                    || opt.equals("--dir") || opt.equals("--out") || opt.equals("--log")
                    || opt.equals("--output-file") || opt.equals("--save-headers-to")) {
                    takesValue = true;
                    target = attached;
                }
            } else {
                for (int k = 1; k < v.length(); k++) {
                    char c = v.charAt(k);
                    if (c == 'K' && name.equals("curl")) return "?";
                    boolean valueOpt = name.equals("wget") ? (c == 'O' || c == 'P' || c == 'o')
                        : (c == 'o' || (c == 'd' && name.equals("aria2c")));
                    if (valueOpt) {
                        takesValue = true;
                        if (k + 1 < v.length()) target = v.substring(k + 1);
                        break;
                    }
                }
            }
            if (!takesValue) continue;
            if (target == null) {
                if (i + 1 >= args.size()) return "?";
                Word t = args.get(++i);
                target = t.value;
            }
            if (target.equals("-")) continue;
            String lowered = target.toLowerCase(Locale.US);
            if (lowered.equals("/dev/null")) continue;
            if (isSensitiveWriteTarget(lowered)) return target;
            if (targetsOut != null) targetsOut.add(target);
        }
        return null;
    }


    /**
     * The fail-safe: what to do with a command the allowlist does not cover and the specific
     * rules did not flag. Asks about everything that could run something the app cannot read,
     * with a precise label where one is known and the generic one otherwise.
     */
    @Nullable
    private static String failSafeLabel(@NonNull Lexed lx, int depth) {
        if (lx.uncertain) return GENERIC_DANGER_LABEL;
        if (lx.processSubstitution) return "<(...)";
        if (lx.grouping) return GENERIC_DANGER_LABEL;
        for (String inner : lx.substitutions) {
            if (!isAllowlisted(lex(inner), depth + 1)) return GENERIC_DANGER_LABEL;
        }
        for (Cmd cmd : lx.commands) {
            for (Word w : cmd.words) {
                if (!w.redirect && (w.value.equals("{") || w.value.equals("}"))) {
                    return GENERIC_DANGER_LABEL;
                }
                if (w.redirect && redirectOp(w.value).equals("<>")) {
                    return "1<>";
                }
            }
        }
        boolean unknown = false;
        AllowState st = new AllowState(depth);
        java.util.Set<String> downloaded = new java.util.HashSet<>();
        for (Cmd cmd : lx.commands) {
            st.piped = cmd.sep.equals("|") || cmd.sep.equals("|&");
            List<Word> rest = new ArrayList<>();
            for (int i = 0; i < cmd.words.size(); i++) {
                Word w = cmd.words.get(i);
                if (w.redirect) {
                    i++;
                    continue;
                }
                rest.add(w);
            }
            int i = commandStart(rest);
            if (i >= rest.size()) continue;
            List<Word> words = rest.subList(i, rest.size());
            Word first = words.get(0);
            String name = baseName(first.value);
            List<Word> args = words.subList(1, words.size());
            // A file that this line downloaded, started by its name.
            if (!first.live && !downloaded.isEmpty() && downloaded.contains(name)) {
                return "download, then " + name;
            }
            if (!first.live && name.equals("rsync")) {
                for (Word a : args) {
                    if (a.value.startsWith("--delete") || a.value.startsWith("--remove-source")) {
                        return "rsync --delete";
                    }
                }
            }
            if (!first.live && DOWNLOADERS.contains(name)) {
                List<String> targets = new ArrayList<>();
                String bad = sensitiveDownloadTarget(name, args, targets);
                if (bad != null) return name + " writes " + (bad.equals("?") ? "..." : bad);
                for (String t : targets) downloaded.add(baseName(t.toLowerCase(Locale.US)));
                for (Word a : args) {
                    String u = a.value.toLowerCase(Locale.US);
                    if (u.contains("://")) {
                        String last = u.replaceAll("[?#].*$", "");
                        last = last.substring(last.lastIndexOf('/') + 1);
                        if (!last.isEmpty()) downloaded.add(last);
                    }
                }
                if (downloadWritesFile(name, args)) st.downloader = true;
                continue;
            }
            if (first.live) {
                // $x / ${EDITOR} as the command: judged by the variable tracking above.
                continue;
            }
            switch (name) {
                case "eval": return "eval";
                case "parallel": return "parallel";
                case "rsync":
                    for (Word a : args) {
                        if (a.value.startsWith("--delete") || a.value.startsWith("--remove-source")) {
                            return "rsync --delete";
                        }
                    }
                    break;
                case "sed": case "gsed":
                    if (sedInPlace(args)) return "sed -i";
                    break;
                case "source": case ".":
                    for (Word a : args) {
                        if (a.live || a.value.startsWith("<(")) return name + " <(...)";
                    }
                    if (st.downloader) return "download, then " + name;
                    continue; // sourcing a named file: judged like running a local program
                case "trap":
                    continue;
                case "git":
                    if (!args.isEmpty() && args.get(0).value.equals("push")) {
                        for (Word a : args) {
                            String v = a.value;
                            if (v.startsWith("+") || v.startsWith(":") || v.equals("--delete")
                                || v.equals("-d") || v.equals("-f") || v.startsWith("--force")) {
                                return "git push";
                            }
                        }
                    }
                    break;
                case "proot-distro": case "ssh": case "su": case "tsu": case "sudo": case "doas":
                    for (Word a : args) {
                        if (a.value.equals("--")) return name + " ... -- command";
                        if (a.value.equals("-c")) return name + " -c";
                    }
                    break;
                default:
                    break;
            }
            if ((isInterpreter(name) || isShellLike(name)) && hasInputRedirect(cmd.words)
                && !interpreterHasScript(args)) {
                return name + " <"; // code read from a file or here-string
            }
            if (SENSITIVE_OPERAND_PROGRAMS.contains(name) && !noSensitiveOperand(args)) {
                return name + " writes a protected place";
            }
            boolean known = allowCommand(words, st);
            if (known) continue;
            // Local programs: ./hello after a compile is fine, ./x after a download is not
            // (that was judged above), and so are shells given a script file.
            if (name.startsWith("./") || first.value.startsWith("./")) {
                if (st.downloader) return "download, then " + name;
                continue;
            }
            String weak = null;
            for (Word a : args) {
                String v = a.value;
                if (EXEC_LONG_OPTION.matcher(v).find()) return name + " " + v;
                if (v.equals("-c") || v.equals("-x") || v.equals("-exec")
                    || v.equals("-execdir") || v.equals("-ok") || v.equals("--exec")
                    || v.equals("--command") || v.equals("--eval") || v.equals("-X")
                    || (v.startsWith("-") && !v.startsWith("--") && v.length() > 2
                    && (v.endsWith("c") && isShellLike(name)))) {
                    return name + " " + v;
                }
                if (v.equals("-e") && weak == null) weak = v;
            }
            if (weak != null) return name + " " + weak;
            unknown = true;
        }
        if (lx.multiline) return GENERIC_DANGER_LABEL;
        if (unknown && lx.commands.size() > 1) return GENERIC_DANGER_LABEL;
        return null;
    }

    /** Variables the command line assigns, by how much their value can be trusted. */
    private static final class VarInfo {
        /** Assigned from a substitution, another variable, {@code read}, a loop ... */
        final java.util.Set<String> dynamic = new java.util.HashSet<>();
        /** Assigned a plain literal. */
        final java.util.Set<String> literal = new java.util.HashSet<>();
    }

    @NonNull
    private static VarInfo collectVariables(@NonNull String deq) {
        VarInfo info = new VarInfo();
        for (Segment segment : segments(deq)) {
            List<String> w = segment.words;
            for (int i = 0; i < w.size(); i++) {
                String word = w.get(i);
                String name = assignmentName(word);
                if (name != null) {
                    String value = word.substring(word.indexOf('=') + 1);
                    if (value.indexOf('$') >= 0 || value.indexOf('`') >= 0) info.dynamic.add(name);
                    else info.literal.add(name);
                    continue;
                }
                String base = baseName(word);
                boolean namesFollow = base.equals("read") || base.equals("mapfile")
                    || base.equals("readarray") || base.equals("getopts")
                    || base.equals("for") || base.equals("select")
                    || (base.equals("printf") && i + 1 < w.size() && w.get(i + 1).equals("-v"));
                if (!namesFollow) continue;
                for (int j = i + 1; j < w.size(); j++) {
                    String candidate = w.get(j);
                    if (candidate.matches("[a-z_][a-z0-9_]*")) info.dynamic.add(candidate);
                    if (base.equals("for") || base.equals("select")) break;
                }
            }
        }
        return info;
    }

    /** One command between separators, remembering the separator before it. */
    private static final class Segment {
        final String separatorBefore;
        final List<String> words;

        Segment(String separatorBefore, List<String> words) {
            this.separatorBefore = separatorBefore;
            this.words = words;
        }
    }

    @NonNull
    private static List<Segment> segments(@NonNull String s) {
        List<Segment> result = new ArrayList<>();
        java.util.regex.Matcher m = SEGMENT_SEPARATOR.matcher(s);
        int last = 0;
        String sep = "";
        while (m.find()) {
            addSegment(result, sep, s.substring(last, m.start()));
            sep = m.group();
            last = m.end();
        }
        addSegment(result, sep, s.substring(last));
        return result;
    }

    private static void addSegment(
        @NonNull List<Segment> out, @NonNull String sep, @NonNull String text) {
        List<String> words = new ArrayList<>();
        for (String w : WHITESPACE_RUN.split(text.trim())) {
            if (!w.isEmpty()) words.add(w);
        }
        if (!words.isEmpty()) out.add(new Segment(sep, words));
    }

    @NonNull
    private static String baseName(@NonNull String word) {
        int slash = word.lastIndexOf('/');
        return slash >= 0 ? word.substring(slash + 1) : word;
    }

    /**
     * Splits a command into normalized words: lowercased, split on
     * whitespace and shell separators, with command-substitution openers,
     * quotes and directory prefixes stripped ({@code $PREFIX/bin/rm} →
     * {@code rm}). This is what danger matching compares against, so
     * spelling tricks cannot slip a dangerous word past the check.
     */
    @NonNull
    static java.util.List<String> normalizedTokens(@Nullable String command) {
        java.util.List<String> result = new java.util.ArrayList<>();
        if (command == null) return result;
        String flat = flattenSubstitutions(dequote(command));
        for (String raw : flat.split("[\\s;|&]+")) {
            String token = baseName(raw);
            if (!token.isEmpty()) result.add(token);
        }
        return result;
    }

    /**
     * Words of a command in order. {@code &&}, {@code ||}, {@code ;} and
     * pipes separate words. {@code &} is left in place so {@code 2>&1}
     * stays one word.
     */
    @NonNull
    static List<String> shellWords(@NonNull String lower) {
        List<String> words = new ArrayList<>();
        for (Segment segment : segments(lower)) words.addAll(segment.words);
        return words;
    }

    /**
     * Where a redirect writes, or {@code ""} when the target is the next
     * word ({@code > file}, {@code 2> file}). Null when this word is not
     * a redirect. A leading file-descriptor number ({@code 2>file}) counts,
     * and so do {@code &>file} and {@code >&file}.
     */
    @Nullable
    private static String redirectTarget(@NonNull String token) {
        if (token.startsWith("&>")) {
            String rest = token.substring(2);
            while (rest.startsWith(">")) rest = rest.substring(1);
            return rest;
        }
        int i = 0;
        while (i < token.length() && Character.isDigit(token.charAt(i))) i++;
        if (i == token.length() || token.charAt(i) != '>') return null;
        String op = token.substring(i);
        if (op.equals(">") || op.equals(">>")) return "";
        if (op.startsWith(">>")) return op.substring(2);
        if (op.startsWith(">")) return op.substring(1);
        return null;
    }

    private static final String TERMUX_HOME = "/data/data/com.termux/files/home";

    /**
     * Whether writing to {@code target} (already lower-cased and de-quoted)
     * could hurt: hidden files and folders (dotfiles such as
     * {@code ~/.bashrc}), anything under {@code $PREFIX} or the system,
     * shared storage, devices, paths that climb out with {@code ..}, and
     * anything whose real path depends on a variable or a wildcard. A plain
     * file in the home folder ({@code out.txt}, {@code notes/log.txt}) is
     * ordinary work and not sensitive.
     */
    static boolean isSensitiveWriteTarget(@NonNull String target) {
        String t = target.trim();
        if (t.isEmpty()) return false;
        // Variable-based homes are fine; every other variable hides the real path.
        if (t.startsWith("${home}/")) t = "~/" + t.substring(8);
        else if (t.startsWith("$home/")) t = "~/" + t.substring(6);
        if (t.indexOf('$') >= 0 || t.indexOf('`') >= 0 || t.indexOf('*') >= 0
            || t.indexOf('?') >= 0 || t.indexOf('[') >= 0 || t.indexOf('(') >= 0) {
            return true;
        }
        if (t.equals("~") || t.equals("/")) return true;
        if (t.startsWith("~/")) t = t.substring(2);
        else if (t.startsWith("~")) return true;
        else if (t.startsWith(TERMUX_HOME + "/")) t = t.substring(TERMUX_HOME.length() + 1);
        else if (t.startsWith("/")) return true;
        for (String part : t.split("/+")) {
            if (part.isEmpty() || part.equals(".")) continue;
            if (part.equals("..") || part.startsWith(".")) return true;
        }
        String first = t.replaceFirst("^(\\./|/)+", "");
        int slash = first.indexOf('/');
        String top = slash >= 0 ? first.substring(0, slash) : first;
        // ~/storage is the doorway to the phone's shared storage.
        return top.equals("storage");
    }

    /** The danger label for a redirect, or null when it only writes somewhere harmless. */
    @Nullable
    private static String redirectDanger(@NonNull String token, @Nullable String target) {
        if (target == null || target.isEmpty()) return null;
        if (target.equals("/dev/null") || target.equals("/dev/stdout")
            || target.equals("/dev/stderr") || target.equals("/dev/tty")) {
            return null;
        }
        // >&1 / 2>&1 / >&- duplicate or close a descriptor; >&file writes a file.
        if (target.startsWith("&") && target.substring(1).matches("\\d+|-")) return null;
        // `>&file` / `&>file` write a file like `>file`; strip the extra marker.
        String path = target.startsWith("&") ? target.substring(1) : target;
        if (isSensitiveWriteTarget(path)) return "> " + path;
        return null;
    }

    /** {@code x=rm} / {@code x=/bin/rm} / {@code x='rm'} → the variable name. */
    @Nullable
    private static String assignmentName(@NonNull String token) {
        int eq = token.indexOf('=');
        if (eq <= 0) return null;
        String name = token.substring(0, eq);
        if (!LOWER_NAME.matcher(name).matches()) return null;
        return name;
    }

    @NonNull
    private static String assignmentValue(@NonNull String token) {
        int eq = token.indexOf('=');
        String value = eq >= 0 ? token.substring(eq + 1) : "";
        return baseName(value);
    }

    /**
     * {@code $name} or {@code ${name}} when it is a plain variable, not
     * {@code $(...)} command substitution.
     */
    @Nullable
    private static String simpleExpansionName(@NonNull String token) {
        String t = token;
        if (t.startsWith("$(")) return null;
        if (t.startsWith("${") && t.endsWith("}") && t.length() > 3) {
            String name = t.substring(2, t.length() - 1);
            return LOWER_NAME.matcher(name).matches() ? name : null;
        }
        if (t.startsWith("$") && t.length() > 1) {
            String name = t.substring(1);
            return LOWER_NAME.matcher(name).matches() ? name : null;
        }
        return null;
    }

    @Nullable
    private static String matchingSingleWord(
        @NonNull String word,
        @NonNull List<String> patterns
    ) {
        for (String pattern : patterns) {
            String p = pattern.trim().toLowerCase(Locale.US);
            if (p.isEmpty() || p.contains(" ")) continue;
            if (word.equals(p) || word.startsWith(p + ".")) return pattern;
        }
        return null;
    }

    /**
     * Assesses whether a command looks dangerous, returning the matched
     * pattern (or a structural label like {@code "> file"}) or null when
     * nothing matches.
     *
     * <p>Always checked, whatever the user's pattern list holds: fork
     * bombs, redirects that overwrite files or devices (including
     * {@code 2>file}, {@code &>file}, {@code >&file}), a variable that was
     * assigned a dangerous word and then expanded, and things this check
     * cannot read safely: {@code eval} / {@code sh -c} of dynamic text,
     * {@code | sh}, a command built by substitution or ANSI-C quoting, a
     * wildcard in command position, {@code $IFS} tricks, package removal
     * ({@code pkg/apt/dpkg/npm/pip ... remove|purge|uninstall}) and
     * recursive {@code chmod/chown/chgrp}. When unsure, it asks.</p>
     *
     * <p>The word patterns come from {@code patterns} (the user's list
     * from Settings, defaults: {@link #defaultDangerPatterns()}). Quoting
     * tricks are stripped first, so {@code \rm}, {@code r''m} and
     * {@code {rm,-rf,~}} match {@code rm}. A catalog recipe whose user
     * input is properly quoted is assessed as its template, so a folder
     * called "rm" is not a warning.</p>
     */
    @Nullable
    public static String assessDanger(
        @Nullable String command,
        @NonNull java.util.List<String> patterns
    ) {
        if (command == null || command.trim().isEmpty()) return null;
        if (isVettedCatalogCommand(command) || isPythonCalcTemplate(command.trim())) return null;
        // A wall of text cannot be read reliably: ask.
        if (command.length() > MAX_ASSESSED_LENGTH) return "very long command";
        // A carriage return is an ordinary character to the shell but looks like a line break or
        // a blank to a reader (and to the lexer below), so it can hide what really runs: ask.
        if (command.indexOf('\r') >= 0) return "unreadable command";
        // Round 6: NUL and the other C0 control characters (except tab and newline) are not
        // something a person types; they can only hide what a shell or a reader sees.
        for (int i = 0; i < command.length(); i++) {
            char c = command.charAt(i);
            if (c < 0x20 && c != '\t' && c != '\n') return "unreadable command";
        }
        String skeleton = templateSkeleton(command);
        // The shipped calculator template (python3 -c with one quoted expression) is vetted.
        if (PYTHON_CALC_SKELETON.equals(skeleton)) return null;
        String subject = skeleton != null ? skeleton : command;
        try {
            return assessDangerNormalized(subject, patterns, 0);
        } catch (RuntimeException e) {
            // Fail safe: a command this check cannot parse is asked about.
            return "unreadable command";
        }
    }

    @Nullable
    private static String assessDangerNormalized(
        @NonNull String command,
        @NonNull java.util.List<String> patterns,
        int depth
    ) {
        if (depth > MAX_PAYLOAD_DEPTH) return "nested command";
        // Round 7: the structural pre-check ("calm only if provably simple") is a second, wider
        // net. It can only add a prompt, never remove one. A specific rule that fires keeps its
        // own, more helpful label; the pre-check reason is used when nothing specific matched.
        String precheck = BabyDangerPrecheck.assess(command);
        // A very long line is asked about on the pre-check's word alone: the specific label is
        // not worth the extra time (the pre-check is a single cheap pass).
        if (precheck != null && command.length() > PRECHECK_ONLY_LENGTH) return precheck;
        String specific = assessDangerRules(command, patterns, depth);
        return specific != null ? specific : precheck;
    }

    /** Above this length a pre-check hit is returned without looking for a more specific label. */
    private static final int PRECHECK_ONLY_LENGTH = 2000;

    @Nullable
    private static String assessDangerRules(
        @NonNull String command,
        @NonNull java.util.List<String> patterns,
        int depth
    ) {
        Lexed lx = lex(command);
        String cleanText = lx.text.toString();
        String deq = dequote(cleanText);
        if (deq.replaceAll("\\s+", "").contains(":(){")) return ":(){";
        String clean = flattenSubstitutions(deq);
        List<String> words = shellWords(clean);
        Map<String, String> armed = new HashMap<>();
        for (int i = 0; i < words.size(); i++) {
            String token = words.get(i);
            String target = redirectTarget(token);
            if (target != null) {
                if ((target.isEmpty() || target.equals("&")) && i + 1 < words.size()) {
                    target = words.get(i + 1);
                }
                String redirect = redirectDanger(token, target);
                if (redirect != null) return redirect;
            }
            String name = assignmentName(token);
            if (name != null) {
                String danger = matchingSingleWord(assignmentValue(token), patterns);
                if (danger != null) armed.put(name, danger);
                else armed.remove(name);
                continue;
            }
            String expanded = simpleExpansionName(token);
            if (expanded != null) {
                String danger = armed.get(expanded);
                if (danger != null) return danger;
            }
        }

        java.util.List<String> tokens = normalizedTokens(unmask(cleanText));
        List<Segment> cleanSegments = segments(clean);
        // Round 7 (speed): the token and segment texts are built once, not once per pattern, so a
        // 20k-character line costs the same however long the word list is. A token matches a
        // single-word pattern when it equals it or starts with it followed by a dot, which is the
        // same as the pattern being one of the token's dot-delimited prefixes.
        java.util.Set<String> tokenKeys = new java.util.HashSet<>();
        for (String token : tokens) {
            tokenKeys.add(token);
            for (int dot = token.indexOf('.'); dot >= 0; dot = token.indexOf('.', dot + 1)) {
                tokenKeys.add(token.substring(0, dot));
            }
        }
        List<String> segmentTexts = null;
        for (String pattern : patterns) {
            String p = pattern.trim().toLowerCase(Locale.US).replaceAll("\\s+", " ");
            if (p.isEmpty()) continue;
            if (p.contains(" ")) {
                if (segmentTexts == null) {
                    segmentTexts = new ArrayList<>(cleanSegments.size());
                    for (Segment segment : cleanSegments) {
                        StringBuilder text = new StringBuilder();
                        for (String w : segment.words) {
                            if (text.length() > 0) text.append(' ');
                            text.append(baseName(w));
                        }
                        segmentTexts.add(text.toString());
                    }
                }
                for (String text : segmentTexts) {
                    if (text.contains(p)) return pattern;
                }
            } else if (tokenKeys.contains(p)) {
                return pattern;
            }
        }
        String trapLabel = trapDanger(deq);
        if (trapLabel != null) return trapLabel;
        // Here-document bodies a shell will run are commands of their own.
        for (String body : lx.nested) {
            String inner = assessDangerNormalized(body, patterns, depth + 1);
            if (inner != null) return inner;
        }
        // Round 5: inline code, write-then-run, protected places, code-carrying variables and
        // options. Runs before the allowlist so that nothing here can be waved through.
        String strict = strictDanger(lx, new StrictState(), depth);
        if (strict != null) return strict;
        // Round 4: a line made only of simple, known-safe commands never warns here (the
        // user's own word list was applied above).
        if (isAllowlisted(lx, depth)) return null;
        String structural = structuralDanger(cleanText, deq, patterns, depth);
        if (structural != null) return structural;
        return failSafeLabel(lx, depth);
    }

    /** True for a redirection operator word such as {@code 2>}, {@code >>file}, {@code <}. */
    private static boolean isRedirectWord(@NonNull String w) {
        // Round 7 (speed): every redirection operator contains < or >.
        return (w.indexOf('<') >= 0 || w.indexOf('>') >= 0) && REDIRECT_WORD.matcher(w).matches();
    }

    /** A redirection operator with no target attached ({@code >}, {@code 2>>}, {@code <}). */
    private static boolean isBareRedirect(@NonNull String w) {
        return BARE_REDIRECT_WORD.matcher(w).matches();
    }

    /**
     * Index of the word that really runs, looking through wrappers
     * ({@code env}, {@code nohup}, {@code xargs}, {@code timeout} ...),
     * leading assignments and redirections. Returns {@code w.size()} when
     * nothing runs. {@code wrapperOut[0]} gets the index of the first
     * wrapper word, or -1. Option values are not parsed (that differs per
     * tool); {@link #structuralDanger} therefore also looks at every later
     * word of a wrapped command.
     */
    private static int effectiveCommandIndex(@NonNull List<String> w, @NonNull int[] wrapperOut) {
        int idx = 0;
        wrapperOut[0] = -1;
        for (int guard = 0; guard < 64 && idx < w.size(); guard++) {
            String word = w.get(idx);
            if (assignmentName(word) != null) {
                idx++;
                continue;
            }
            if (isRedirectWord(word)) {
                idx += isBareRedirect(word) ? 2 : 1;
                continue;
            }
            if (!WRAPPERS.contains(baseName(word))) return idx;
            if (wrapperOut[0] < 0) wrapperOut[0] = idx;
            idx++;
            while (idx < w.size()) {
                String arg = w.get(idx);
                if (arg.equals("--")) {
                    idx++;
                    break;
                }
                if ((arg.startsWith("-") && arg.length() > 1) || assignmentName(arg) != null
                    || DURATION_WORD.matcher(arg).matches()) {
                    idx++;
                } else if (isRedirectWord(arg)) {
                    idx += isBareRedirect(arg) ? 2 : 1;
                } else {
                    break;
                }
            }
        }
        return idx;
    }

    @NonNull
    private static String joinWords(@NonNull List<String> words) {
        StringBuilder sb = new StringBuilder();
        for (String word : words) {
            if (sb.length() > 0) sb.append(' ');
            sb.append(word);
        }
        return sb.toString();
    }

    /** Commands that hand a quoted argument to a shell (or run it as code). */
    private static boolean runsText(@NonNull String cmd) {
        return isShellLike(cmd) || RUNS_TEXT.contains(cmd);
    }

    /**
     * GNU sed can run commands: {@code s/x/y/e} executes the result and the
     * {@code e} command executes a command (alone or after an address).
     * {@code script} is the unmasked, dequoted text of the arguments.
     */
    static boolean sedRunsCommands(@NonNull String script) {
        String text = " " + script;
        java.util.regex.Matcher m = SED_S_COMMAND.matcher(text);
        while (m.find()) {
            if (m.group(2).indexOf('e') >= 0) return true;
        }
        String rest = SED_S_COMMAND.matcher(text).replaceAll(" ");
        rest = SED_Y_COMMAND.matcher(rest).replaceAll(" ");
        rest = SED_ADDRESS.matcher(rest).replaceAll(" ");
        return SED_E_COMMAND.matcher(rest).find();
    }

    /**
     * {@code trap} runs its first argument as shell code when the signal arrives, so a
     * handler built from an expansion or substitution is asked about.
     */
    @Nullable
    private static String trapDanger(@NonNull String deq) {
        for (Segment segment : segments(deq)) {
            List<String> w = segment.words;
            int idx = effectiveCommandIndex(w, new int[1]);
            if (idx < w.size() && baseName(w.get(idx)).equals("trap")
                && trapHandlerIsDynamic(w.subList(idx + 1, w.size()))) {
                return "trap handler";
            }
        }
        return null;
    }

    /** True when the handler text given to {@code trap} holds an expansion or substitution. */
    static boolean trapHandlerIsDynamic(@NonNull List<String> args) {
        for (int i = 0; i < args.size(); i++) {
            String arg = args.get(i);
            boolean option = arg.equals("--") || (arg.length() > 1 && arg.charAt(0) == '-');
            if (option) continue;
            return arg.contains("$") || arg.contains("`");
        }
        return false;
    }

    private static boolean isShellLike(@NonNull String cmd) {
        return SHELLS.contains(cmd) || SHELL_LIKE.contains(cmd);
    }

    private static boolean isInterpreter(@NonNull String cmd) {
        // Round 7 (speed): every interpreter name starts with one of these letters.
        return !cmd.isEmpty() && "pndbltrjg".indexOf(cmd.charAt(0)) >= 0
            && INTERPRETER.matcher(cmd).matches();
    }

    /** Commands the wrapper scan looks for among the words after a wrapper. */
    private static boolean isInterestingCommand(@NonNull String cmd) {
        return isShellLike(cmd) || isInterpreter(cmd) || cmd.equals("termux-reset")
            || cmd.equals("trap") || AWKS.contains(cmd) || SEDS.contains(cmd)
            || cmd.equals("alias") || cmd.equals("proot-distro") || cmd.equals("git");
    }

    /** Dangers that do not depend on the user's pattern list. */
    @Nullable
    private static String structuralDanger(
        @NonNull String original,
        @NonNull String deq,
        @NonNull java.util.List<String> patterns,
        int depth
    ) {
        VarInfo vars = collectVariables(deq);
        String lowerRaw = java.text.Normalizer.normalize(original, java.text.Normalizer.Form.NFKC)
            .toLowerCase(Locale.US);
        // ANSI-C / locale quoting and $IFS can spell any word.
        if (lowerRaw.contains("$'") || lowerRaw.contains("$\"")) return "$'...'";
        if (deq.contains("${ifs") || deq.contains("$ifs")) return "$IFS";
        // `>(cmd)` hands output to a command the check cannot see.
        if (deq.contains(">(")) return ">(...)";

        // Pass A: how a command starts, before substitutions are flattened.
        for (Segment segment : segments(deq)) {
            List<String> w = segment.words;
            int[] wrapperAt = new int[1];
            int idx = effectiveCommandIndex(w, wrapperAt);
            if (idx >= w.size()) continue;
            String first = w.get(idx);
            String cmd = baseName(first);
            if (first.startsWith("$(") || first.startsWith("`")) {
                return "command from substitution";
            }
            boolean testWord = cmd.equals("[") || cmd.equals("[[") || cmd.equals("]]");
            if (!testWord && (cmd.indexOf('*') >= 0 || cmd.indexOf('?') >= 0
                || cmd.indexOf('[') >= 0)) {
                return "wildcard command";
            }
            // ll() { rm -rf ~; } defines a command the check cannot follow later.
            if (cmd.equals("function") || cmd.endsWith("()")
                || (idx + 1 < w.size() && w.get(idx + 1).startsWith("()"))) {
                return "function definition";
            }
            // bash <(curl ...), source <(curl ...), . <(curl ...)
            if (isShellLike(cmd) || isInterpreter(cmd)) {
                for (int i = idx + 1; i < w.size(); i++) {
                    if (w.get(i).startsWith("<(")) return cmd + " <(...)";
                }
            }
        }

        // Pass B: what really runs, after looking through wrappers.
        boolean downloaded = false;
        // Substitutions become a visible "$subst" word, so an argument built by one still
        // counts as dynamic text.
        String flatB = deq.replace("$(", " $subst ").replace("`", " $subst ")
            .replace('(', ' ').replace(')', ' ');
        for (Segment segment : segments(flatB)) {
            List<String> w = new ArrayList<>();
            for (String word : segment.words) {
                if (!word.equals("{") && !word.equals("}")) w.add(word);
            }
            if (w.isEmpty()) continue;
            boolean piped = "|".equals(segment.separatorBefore) || "|&".equals(segment.separatorBefore);
            for (int i = 0; i + 1 < w.size(); i++) {
                // env -S "sh -c ..." splits a string into a command.
                if (baseName(w.get(i)).equals("env")
                    && (w.get(i + 1).startsWith("-s") || w.get(i + 1).startsWith("--split"))) {
                    return "env -S";
                }
            }
            int[] wrapperAt = new int[1];
            int idx = effectiveCommandIndex(w, wrapperAt);
            boolean wrapped = wrapperAt[0] >= 0;
            // Candidate commands: the effective one, plus (behind a wrapper) every later
            // word that names something we watch, because option values are not parsed.
            List<Integer> candidates = new ArrayList<>();
            if (idx < w.size()) {
                candidates.add(idx);
            } else if (wrapped) {
                candidates.add(wrapperAt[0]);
            }
            if (wrapped) {
                for (int i = wrapperAt[0] + 1; i < w.size(); i++) {
                    if (i != idx && isInterestingCommand(baseName(w.get(i)))) candidates.add(i);
                }
            }
            // Text that a shell will run again (sh -c "a; b", eval, trap, find -exec sh -c ...):
            // the quoted operators are real operators there, so judge the unmasked text as a
            // command line of its own. A plain command (git, grep, python3 -c ...) keeps its
            // quoted text as text.
            boolean carrier = false;
            for (int ci : candidates) {
                if (runsText(baseName(w.get(ci)))) carrier = true;
            }
            if (carrier) {
                String text = joinWords(w);
                if (text.indexOf(MASK) >= 0) {
                    String inner = assessDangerNormalized(unmask(text), patterns, depth + 1);
                    if (inner != null) return inner;
                }
            }
            boolean sawDownloader = false;
            for (int ci : candidates) {
                String commandWord = w.get(ci);
                String cmd = baseName(commandWord);
                if (cmd.isEmpty()) continue;
                // A variable or backtick inside the command word spells any command.
                // (A whole-word $x is judged by the assigned-value tracking above.)
                boolean dynamicWord = cmd.indexOf('$') >= 0 || cmd.indexOf('`') >= 0
                    || (commandWord.indexOf('$') >= 0 && commandWord.indexOf('/') < 0);
                if (dynamicWord && simpleExpansionName(commandWord) == null) {
                    return "command from variable";
                }
                // A whole-word $x as the command: fine for a literal value assigned in this
                // line (x=ls; $x); anything built by substitution, read from input, looped
                // over or never assigned here (an environment variable) is asked about.
                String commandVar = ci == idx ? simpleExpansionName(commandWord) : null;
                // "$subst" is the placeholder for a substitution, judged elsewhere.
                if (commandVar != null && !commandVar.equals("subst") && (vars.dynamic.contains(commandVar)
                    || (!vars.literal.contains(commandVar)
                    && !CALM_COMMAND_VARIABLES.contains(commandVar)))) {
                    return "command from variable";
                }
                if (cmd.equals("alias")) return "alias";
                if (cmd.equals("termux-reset")) return "termux-reset";
                boolean shellLike = isShellLike(cmd);
                boolean interpreter = isInterpreter(cmd);
                List<String> args = w.subList(Math.min(ci + 1, w.size()), w.size());

                // Anything piped into a shell, or an interpreter that reads code from stdin.
                if (piped && shellLike) return "| " + cmd;
                if (piped && interpreter) {
                    boolean hasScript = false;
                    for (String arg : args) {
                        if (arg.equals("-")) {
                            hasScript = false;
                            break;
                        }
                        if (!arg.startsWith("-") && !isRedirectWord(arg)) hasScript = true;
                        if (arg.equals("-c") || arg.equals("-e") || arg.equals("-m")) hasScript = true;
                    }
                    if (!hasScript) return "| " + cmd;
                }

                boolean dynamic = false;
                boolean dashC = false;
                boolean heredoc = false;
                StringBuilder code = new StringBuilder();
                for (String arg : args) {
                    if (arg.contains("$") || arg.contains("`")) dynamic = true;
                    if (arg.startsWith("<<")) heredoc = true;
                    if (arg.startsWith("-") && !arg.startsWith("--")
                        && (arg.indexOf('c') > 0 || arg.indexOf('e') > 0)) {
                        dashC = true;
                    }
                    if (arg.equals("--command") || arg.equals("--eval") || arg.equals("--print")
                        || arg.equals("--exec")) {
                        dashC = true;
                    }
                    // php -r CODE; node/ruby/perl -p CODE
                    if (interpreter && (arg.equals("-r") || arg.equals("-p")
                        || arg.equals("-pe") || arg.equals("-ne"))) {
                        dashC = true;
                    }
                    code.append(arg).append(' ');
                }
                if (cmd.equals("eval") && (dynamic || args.isEmpty())) return "eval";
                if ((shellLike || interpreter) && dashC && dynamic) return cmd + " -c";
                // A here-document's body is on the following lines (split off above), so look at all of it.
                if (shellLike && heredoc && (dynamic || deq.indexOf('$') >= 0
                    || deq.indexOf('`') >= 0)) {
                    return cmd + " <<";
                }
                // The code may hold ";" (which split it into segments), so judge the whole line.
                if (interpreter && dashC && RISKY_INTERPRETER_CODE.matcher(joinWords(args)).find()) {
                    return cmd + " code";
                }
                if (AWKS.contains(cmd)
                    && AWK_RUNS_COMMANDS.matcher(unmask(joinWords(args))).find()) {
                    return cmd + " runs commands";
                }
                if (SEDS.contains(cmd) && sedRunsCommands(unmask(joinWords(args)))) {
                    return cmd + " runs commands";
                }
                if (cmd.equals("proot-distro") && !args.isEmpty()
                    && PROOT_DESTRUCTIVE.contains(args.get(0))) {
                    return "proot-distro " + args.get(0);
                }
                if (cmd.equals("git") && !args.isEmpty()) {
                    String verb = args.get(0);
                    if (GIT_DESTRUCTIVE.contains(verb)
                        || (verb.equals("reset") && args.contains("--hard"))
                        || (verb.equals("push") && (args.contains("--force") || args.contains("-f")
                            || args.contains("--force-with-lease")))) {
                        return "git " + verb;
                    }
                }
                if (DOWNLOADERS.contains(cmd)) sawDownloader = true;
                // Download first, run it later in the same command line: through a shell or
                // interpreter (sh f, python f), or by running the file itself (./f, ~/f).
                else if (downloaded && !piped && !cmd.equals("eval")
                    && (shellLike || interpreter
                    || (ci == idx && commandWord.indexOf('/') >= 0))) {
                    return "download, then " + cmd;
                }
            }
            if (sawDownloader) downloaded = true;
            if (idx < w.size() && DOWNLOADERS.contains(baseName(w.get(idx)))) downloaded = true;

            String cmd = idx < w.size() ? baseName(w.get(idx)) : "";
            if (RECURSIVE_OWNERSHIP_COMMANDS.contains(cmd)) {
                for (int i = idx + 1; i < w.size(); i++) {
                    String arg = w.get(i);
                    if (arg.equals("--recursive")
                        || (arg.startsWith("-") && !arg.startsWith("--") && arg.indexOf('r') > 0)) {
                        return cmd + " -R";
                    }
                }
            }
            // Package removal: the verb is the first non-option word after
            // the package manager (pkg -y remove x, apt-get -y purge x).
            for (int i = Math.min(idx, w.size()); i < w.size(); i++) {
                String manager = baseName(w.get(i));
                if (!PACKAGE_MANAGERS.contains(manager)) continue;
                for (int j = i + 1; j < w.size(); j++) {
                    String arg = w.get(j);
                    if (manager.equals("dpkg")) {
                        if (arg.equals("-r") || arg.equals("-p") || arg.startsWith("--remove")
                            || arg.startsWith("--purge")) {
                            return "dpkg " + arg;
                        }
                        continue;
                    }
                    if (arg.startsWith("-")) continue;
                    if (REMOVE_VERBS.contains(arg)) return manager + " " + arg;
                    break;
                }
            }
        }
        return null;
    }

    // ---------------------------------------------------------------------
    // Round 5: strict gate (inline code, write-then-run, protected places, code-carrying
    // variables and options). Product decision: safety over fewer prompts. Beginners are the
    // audience, so an extra confirmation for an advanced pattern is acceptable; a quiet bypass
    // is not. This pass reads the lexed words (quotes already removed) of every command on the
    // line, in order, before the allowlist can wave the line through.
    // ---------------------------------------------------------------------

    /** Label for inline interpreter code ({@code python -c}, {@code node -e}, {@code sh -c} ...). */
    public static final String INLINE_CODE_LABEL = "runs code the app can't check";
    /** Label for a line that creates or changes a file and then runs something. */
    public static final String WRITE_THEN_RUN_LABEL = "writes a file, then runs something";
    /** Label for a write into a protected folder reached through {@code cd}. */
    public static final String PROTECTED_CWD_LABEL = "writes inside a protected folder";

    private static final String PYTHON_CALC_SKELETON = "python3 -c x x";
    private static final String PREFIX_PATH = "/data/data/com.termux/files/usr";

    /** Wrappers whose own options and values are skipped to find the command they run. */
    private static final java.util.Set<String> STRICT_WRAPPERS = new java.util.HashSet<>(
        Arrays.asList("env", "command", "builtin", "exec", "nohup", "nice", "ionice", "time",
            "timeout", "stdbuf", "xargs", "setsid", "sudo", "doas", "unbuffer", "fakeroot",
            "busybox", "watch", "flock", "chroot", "proot", "termux-chroot", "taskset", "chrt",
            "strace", "ltrace", "script", "coproc", "nocorrect", "noglob", "su-exec"));
    /** Options of a wrapper that take their value as the next word. */
    private static final java.util.Map<String, java.util.Set<String>> WRAPPER_VALUE_OPTIONS =
        new HashMap<>();
    static {
        WRAPPER_VALUE_OPTIONS.put("xargs", new java.util.HashSet<>(
            Arrays.asList("-i", "-l", "-n", "-p", "-d", "-e", "-s", "-a", "-I", "-L", "-P", "-E",
                "-d")));
        WRAPPER_VALUE_OPTIONS.put("sudo", new java.util.HashSet<>(
            Arrays.asList("-u", "-g", "-C", "-h", "-p", "-r", "-t", "-U", "-D")));
        WRAPPER_VALUE_OPTIONS.put("doas", new java.util.HashSet<>(Arrays.asList("-u", "-C")));
        WRAPPER_VALUE_OPTIONS.put("env", new java.util.HashSet<>(Arrays.asList("-u", "-C")));
        WRAPPER_VALUE_OPTIONS.put("timeout", new java.util.HashSet<>(Arrays.asList("-k", "-s")));
        WRAPPER_VALUE_OPTIONS.put("flock", new java.util.HashSet<>(Arrays.asList("-w", "-E")));
        WRAPPER_VALUE_OPTIONS.put("strace", new java.util.HashSet<>(
            Arrays.asList("-e", "-o", "-p", "-s", "-u")));
    }
    /** Variables (and prefixes, ending in "_" or listed in full) whose value a program runs as code. */
    private static final java.util.Set<String> CODE_CARRYING_VARS = new java.util.HashSet<>(
        Arrays.asList("editor", "visual", "pager", "manpager", "browser", "bash_env", "env",
            "prompt_command", "ps1", "ps2", "ps4", "shellopts", "bashopts", "ssh_askpass",
            "goflags", "makeflags", "gnumakeflags", "java_tool_options", "_java_options",
            "jdk_java_options", "fcedit", "mailcap", "pythonstartup", "pythonpath", "pythonhome",
            "pythonbreakpoint", "pythoninspect", "pythonexecutable", "node_options", "node_path",
            "node_extra_ca_certs", "lessopen", "lessclose", "lesskey", "pip_index_url",
            "pip_extra_index_url", "pip_find_links", "pip_config_file",
            // Round 6: startup directories, history files and compilers/linkers that run programs.
            "zdotdir", "histfile", "cc", "cxx", "cpp", "ld", "ar", "as", "rustc_wrapper",
            "cargo_build_rustc_wrapper"));
    private static final String[] CODE_CARRYING_VAR_PREFIXES = {
        "git_", "ld_", "dyld_", "npm_config_", "bash_func", "lua_init", "perl5", "ruby", "sudo_",
        "rustc_", "cargo_", "uv_", "pip_", "yarn_", "pnpm_", "bun_", "deno_"};

    private static final java.util.Set<String> STRICT_QUIET = new java.util.HashSet<>(
        Arrays.asList("cp", "mv", "ln", "install", "touch", "mkdir", "rmdir", "tee", "chmod",
            "chown", "chgrp", "grep", "egrep", "fgrep", "rg", "sed", "gsed", "awk", "gawk", "mawk",
            "nawk", "git", "find", "pkg", "apt", "apt-get", "aptitude", "dpkg", "apt-cache",
            "curl", "wget", "aria2c", "scp", "rsync", "cd", "pushd", "popd", "rm", "shred",
            "unlink", "truncate", "alias", "unalias", "local", "declare", "typeset", "readonly",
            "set", "shopt", "umask", "ulimit", "kill", "killall", "pkill", "pgrep", "dd", "patch",
            "xclip", "fd", "ssh-keygen", "ssh-add", "gpg", "tmux", "screen", "diff3", "sdiff",
            "base64", "openssl", "sqlite3", "ssh", "sftp", "ftp", "adb", "7z", "7za", "unrar",
            "unar", "bsdtar", "gunzip", "bunzip2", "unxz", "unzstd", "zstd", "lz4", "less",
            "more", "tmate", "ranger", "mc", "lazygit", "tig", "gh", "glab", "termux-reload-settings"));
    private static final java.util.Set<String> PACKAGE_RUNNERS = new java.util.HashSet<>(
        Arrays.asList("npm", "npx", "pnpm", "yarn", "pip", "pip3", "pipx", "cargo", "go", "bun",
            "deno", "uv", "poetry", "gem", "bundle", "composer", "pkg", "apt", "apt-get",
            "aptitude"));
    private static final java.util.Set<String> SQLITE_CALM_DOT_COMMANDS = new java.util.HashSet<>(
        Arrays.asList(".tables", ".table", ".schema", ".quit", ".exit", ".help", ".headers",
            ".header", ".mode", ".dump", ".databases", ".indexes", ".show", ".timer", ".width",
            ".fullschema", ".separator", ".nullvalue", ".stats", ".dbinfo", ".lint", ".eqp",
            ".explain"));
    private static final java.util.regex.Pattern ARG_RUNS_SHELL_TEXT =
        java.util.regex.Pattern.compile(
            "\\|\\s*&?\\s*(?:sudo\\s+)?(?:\\S*/)?(?:ba|z|da|k|a)?sh\\b"
                + "|\\b(?:curl|wget)\\b[^|;&]*://"
                + "|\\$\\(\\s*(?:curl|wget)|\\b(?:ba|z|da)?sh\\s+-c\\b|\\bnc\\s+-e\\b",
            java.util.regex.Pattern.CASE_INSENSITIVE | java.util.regex.Pattern.DOTALL);
    private static final java.util.regex.Pattern SCRIPT_FILE =
        java.util.regex.Pattern.compile(
            ".*\\.(py|pyw|js|mjs|cjs|ts|pl|pm|rb|php|lua|tcl|jl|r|sh|scm)$",
            java.util.regex.Pattern.CASE_INSENSITIVE);
    static final java.util.regex.Pattern GIT_DANGEROUS_CONFIG_KEY =
        java.util.regex.Pattern.compile(
            "core\\.(sshcommand|pager|editor|fsmonitor|hookspath|askpass|gitproxy|"
                + "alternaterefscommand)|sequence\\.editor|diff\\.external|credential\\..*helper"
                + "|credential\\.helper|gpg\\..*program|.*\\.(textconv|cmd|command|driver|program"
                + "|path)|filter\\..*|web\\.browser|browser\\..*|pager\\..*|include.*"
                + "|difftool\\..*|mergetool\\..*|merge\\..*|protocol\\..*\\.allow|url\\..*",
            java.util.regex.Pattern.CASE_INSENSITIVE);

    private static final class StrictState {
        /** A file was created or changed earlier on this line. */
        boolean wrote;
        /** ... and its content came from outside (download, clone, archive). */
        boolean fetched;
        /** A {@code cd} went into (or may have gone into) a protected folder. */
        boolean cwdProtected;
        /** The folder a {@code cd} reached when it is known for certain (absolute), else null. */
        String cwd;
        /** A {@code cd ..} climbed out of a folder whose real place is not known. */
        boolean climbed;
        /** Literal values of variables assigned earlier on the line (null = not a plain literal). */
        final Map<String, String> vars = new HashMap<>();
    }

    @Nullable
    private static String strictDanger(@NonNull Lexed lx, @NonNull StrictState st, int depth) {
        if (depth > MAX_PAYLOAD_DEPTH) return GENERIC_DANGER_LABEL;
        for (String inner : lx.substitutions) {
            String r = strictDanger(lex(inner), st, depth + 1);
            if (r != null) return r;
        }
        for (Cmd cmd : lx.commands) {
            String r = strictCommand(cmd.words, st, depth);
            if (r != null) return r;
        }
        return null;
    }

    private static boolean harmlessRedirectTarget(@NonNull String t) {
        String v = t.toLowerCase(Locale.US);
        return v.equals("/dev/null") || v.equals("/dev/stdout") || v.equals("/dev/stderr")
            || v.equals("/dev/tty") || v.matches("/dev/fd/\\d+") || v.matches("&?(\\d+|-)");
    }

    /** {@code NAME=...}, also when the value was quoted ({@code EDITOR='x; y'}). */
    private static boolean isAssignmentLike(@NonNull Word w) {
        return !w.redirect && ASSIGNMENT_WORD.matcher(w.value).matches();
    }

    @Nullable
    private static String codeCarryingAssignment(@NonNull String assignment) {
        int eq = assignment.indexOf('=');
        if (eq <= 0) return null;
        String name = assignment.substring(0, eq).toLowerCase(Locale.US);
        if (name.endsWith("+")) name = name.substring(0, name.length() - 1); // NAME+=value
        if (!name.matches("[a-z_][a-z0-9_]*")) return null;
        String value = assignment.substring(eq + 1);
        if (name.equals("path")) {
            return pathHasRelativeEntry(value)
                ? "PATH=... can run code" : null;
        }
        boolean bad = CODE_CARRYING_VARS.contains(name);
        for (String prefix : CODE_CARRYING_VAR_PREFIXES) {
            if (name.startsWith(prefix)) bad = true;
        }
        return bad ? assignment.substring(0, eq).toUpperCase(Locale.US) + "=... can run code" : null;
    }

    /**
     * True when a {@code PATH} value lets the current folder (or any relative folder) hide a
     * command: an empty entry, {@code .}, {@code ./bin}, {@code bin}. Entries that start with
     * {@code /}, {@code ~} or a variable ({@code $PATH}, {@code $HOME/bin}) are ordinary.
     */
    static boolean pathHasRelativeEntry(@NonNull String value) {
        if (value.isEmpty()) return true;
        int start = 0;
        int n = value.length();
        for (int i = 0; i <= n; i++) {
            if (i == n || value.charAt(i) == ':') {
                if (i == start) return true; // empty entry = current folder
                char c = value.charAt(start);
                if (c != '/' && c != '~' && c != '$') return true;
                start = i + 1;
            }
        }
        return false;
    }

    /** One simple command of the line, judged with what the earlier commands did. */
    @Nullable
    private static String strictCommand(
        @NonNull List<Word> words, @NonNull StrictState st, int depth) {
        // Redirects: collect what is written, drop the operator words.
        List<Word> rest = new ArrayList<>();
        List<String> redirectWrites = new ArrayList<>();
        List<String> redirectChecked = new ArrayList<>();
        for (int i = 0; i < words.size(); i++) {
            Word w = words.get(i);
            if (!w.redirect) {
                rest.add(w);
                continue;
            }
            String op = redirectOp(w.value);
            if (i + 1 >= words.size()) break;
            Word target = words.get(++i);
            boolean writes = op.startsWith(">") || op.startsWith("&>") || op.equals("<>");
            if (writes && !harmlessRedirectTarget(target.value)) {
                redirectWrites.add(target.value);
                if (!op.equals("<>")) redirectChecked.add(target.value); // `1<>` has its own label
            }
        }
        // Round 6: `echo x>>~/.bashrc` (no space before the operator) never reached the check on
        // spaced redirects; the lexer splits it, so every written target is judged here.
        for (String t : redirectChecked) {
            if (isSensitiveWriteTarget(t.toLowerCase(Locale.US))
                || (!st.cwdProtected && isProtectedPlace(t, st))) {
                return "> " + t;
            }
        }
        // Leading assignments and control words.
        int idx = 0;
        for (int guard = 0; guard < 8; guard++) {
            int before = idx;
            while (idx < rest.size() && isAssignmentLike(rest.get(idx))) {
                String bad = codeCarryingAssignment(rest.get(idx).value);
                if (bad != null) return bad;
                idx++;
            }
            if (idx >= rest.size()) break;
            if (rest.get(idx).value.equals("case") && !rest.get(idx).live && caseArmGlued(rest, idx)) {
                return GENERIC_DANGER_LABEL; // `a)cmd`: the arm's command cannot be told apart
            }
            idx += commandStart(rest.subList(idx, rest.size()));
            if (idx == before) break;
        }
        // `p=python3; $p -c ...`: remember plain literal values for the commands that follow.
        if (idx >= rest.size()) {
            for (Word w : rest) {
                if (!isAssignmentLike(w)) continue;
                int eq = w.value.indexOf('=');
                String varName = w.value.substring(0, eq);
                boolean append = varName.endsWith("+");
                if (append) varName = varName.substring(0, varName.length() - 1);
                st.vars.put(varName, w.live || append ? null : w.value.substring(eq + 1));
            }
        }
        boolean writesNow = !redirectWrites.isEmpty();
        boolean fetchNow = false;
        String name = "";
        boolean dynamicCommand = false;
        boolean hasCommand = idx < rest.size();
        List<Word> args = new ArrayList<>();
        Word first = null;
        if (hasCommand) {
            // Look through wrappers (env, nohup, timeout, xargs ...).
            while (idx < rest.size()) {
                Word w = rest.get(idx);
                if (w.live) break;
                String nm = baseName(w.value).toLowerCase(Locale.US);
                if (!STRICT_WRAPPERS.contains(nm)) break;
                // watch hands its words to `sh -c` every few seconds.
                if (nm.equals("watch")) return INLINE_CODE_LABEL;
                java.util.Set<String> valueOptions = WRAPPER_VALUE_OPTIONS.get(nm);
                idx++;
                boolean lockfilePending = nm.equals("flock");
                while (idx < rest.size()) {
                    Word a = rest.get(idx);
                    String v = a.value;
                    if (isAssignmentLike(a)) {
                        String bad = codeCarryingAssignment(v);
                        if (bad != null) return bad;
                        idx++;
                    } else if (v.equals("--")) {
                        idx++;
                        break;
                    } else if (v.startsWith("-") && v.length() > 1) {
                        String lv = v.toLowerCase(Locale.US);
                        // env -S 'sh -c id', also glued into a cluster: -vS'sh -c id'
                        if (nm.equals("env") && (lv.matches("(?s)-[a-z0-9]*s.*")
                            || lv.startsWith("--split"))) {
                            return INLINE_CODE_LABEL;
                        }
                        // flock -c CMD, script -c CMD (also -qc CMD): the command runs through sh -c
                        if ((nm.equals("flock") || nm.equals("script"))
                            && ((!v.startsWith("--") && v.indexOf('c') > 0)
                            || lv.startsWith("--command"))) {
                            return INLINE_CODE_LABEL;
                        }
                        idx++;
                        if (valueOptions != null && valueOptions.contains(v) && idx < rest.size()) {
                            idx++;
                        }
                    } else if (DURATION_WORD.matcher(v).matches()) {
                        idx++;
                    } else if (lockfilePending && !a.live) {
                        lockfilePending = false;
                        idx++;
                    } else {
                        break;
                    }
                }
            }
            if (idx < rest.size()) {
                first = rest.get(idx);
                name = baseName(first.value).toLowerCase(Locale.US);
                // $PREFIX/bin/python3 names a program; $x or $(..) or `..` as the program does not.
                String base = baseName(first.value);
                dynamicCommand = first.live && (base.indexOf('$') >= 0 || base.indexOf('`') >= 0
                    || base.indexOf('(') >= 0 || first.value.indexOf('/') < 0);
                args = new ArrayList<>(rest.subList(idx + 1, rest.size()));
            } else {
                hasCommand = false;
            }
        }
        // `$p -c ...` after `p=python3`: judge the value the variable holds. A variable that
        // holds nothing known (or $EDITOR and friends) must not be handed a code option.
        if (hasCommand && dynamicCommand && first != null) {
            String resolved = resolveCommandVariable(first, st);
            if (resolved != null) {
                first = new Word(resolved, false, false, false, false);
                name = baseName(resolved).toLowerCase(Locale.US);
                dynamicCommand = false;
            } else {
                for (Word a : args) {
                    if (isCodeOption(a.value)) return INLINE_CODE_LABEL;
                }
            }
        }
        // Variables the command carries to the program: export X=..., declare X=..., env X=...
        if (hasCommand && (name.equals("export") || name.equals("declare") || name.equals("typeset")
            || name.equals("local") || name.equals("readonly"))) {
            for (Word a : args) {
                String bad = codeCarryingAssignment(a.value);
                if (bad != null) return bad;
            }
        }
        if (hasCommand && !dynamicCommand) {
            String label = codeCarrierLabel(name, args, words);
            if (label != null) return label;
            if (name.equals("trap")) {
                String handlerLabel = trapHandlerLabel(args, depth);
                if (handlerLabel != null) return handlerLabel;
            }
            if (name.equals("find")) {
                for (int i = 0; i < args.size(); i++) {
                    String v = args.get(i).value;
                    if (v.equals("-exec") || v.equals("-execdir") || v.equals("-ok")
                        || v.equals("-okdir")) {
                        List<Word> inner = new ArrayList<>();
                        int j = i + 1;
                        while (j < args.size() && !args.get(j).value.equals(";")
                            && !args.get(j).value.equals("+")) {
                            inner.add(args.get(j));
                            j++;
                        }
                        if (!inner.isEmpty()) {
                            String r = strictCommand(inner, st, depth + 1);
                            if (r != null) return r;
                        }
                        i = j;
                    }
                }
            }
        }
        // What this command writes.
        int kind = hasCommand && !dynamicCommand ? writeKind(name, args) : 0;
        if (kind == 2) fetchNow = true;
        if (kind > 0) writesNow = true;
        boolean createsNow = writesNow
            || (hasCommand && (name.equals("touch") || name.equals("mkdir")));
        // Write, then run.
        if (hasCommand && st.wrote && runsSomething(name, args, first, dynamicCommand, st)) {
            return WRITE_THEN_RUN_LABEL;
        }
        // Protected places: through cd, or as the destination of a copy.
        if (st.cwdProtected && createsNow) return PROTECTED_CWD_LABEL;
        if (hasCommand && !dynamicCommand) {
            String protectedDest = protectedDestination(name, args, st);
            if (protectedDest != null) return name + " writes " + protectedDest;
            if (name.equals("cd") || name.equals("pushd") || name.equals("chdir")) {
                trackCd(args, st);
            }
        }
        // Unknown programs that were handed text which downloads or pipes into a shell.
        if (hasCommand && !dynamicCommand && !isQuietProgram(name)) {
            for (Word a : args) {
                if (ARG_RUNS_SHELL_TEXT.matcher(a.value).find()) {
                    return name + " is given commands";
                }
            }
        }
        if (writesNow) st.wrote = true;
        if (fetchNow) st.fetched = true;
        return null;
    }

    private static boolean isQuietProgram(@NonNull String name) {
        if (PLAIN_PROGRAMS.contains(name) || STRICT_QUIET.contains(name)) return true;
        return name.startsWith("termux-") && !name.equals("termux-reset")
            && !name.equals("termux-chroot");
    }

    /** Labels for programs that run code from their own arguments or options. Null = none. */
    @Nullable
    private static String codeCarrierLabel(
        @NonNull String name, @NonNull List<Word> args, @NonNull List<Word> allWords) {
        if (isInterpreter(name) && interpreterInlineCode(name, args)) return INLINE_CODE_LABEL;
        if (isShellLike(name) && !name.equals("source") && !name.equals(".")
            && !name.equals("eval") && shellInlineCode(name, args)) {
            return INLINE_CODE_LABEL;
        }
        if (name.equals("source") || name.equals(".")) {
            for (Word a : args) {
                if (readsStdin(a.value)) return INLINE_CODE_LABEL; // . /dev/stdin <<< 'id'
            }
        }
        if (name.startsWith("python") || name.startsWith("pypy")) {
            for (int i = 0; i + 1 < args.size(); i++) {
                if (args.get(i).value.equals("-m") && (args.get(i + 1).value.equals("pip")
                    || args.get(i + 1).value.equals("pip3"))) {
                    String pip = pipLabel("pip", args, i + 2);
                    if (pip != null) return pip;
                }
            }
        }
        String more = moreCarrierLabel(name, args, allWords);
        if (more != null) return more;
        switch (name) {
            case "git": {
                String verb = null;
                for (int i = 0; i < args.size(); i++) {
                    String v = args.get(i).value;
                    String lv = v.toLowerCase(Locale.US);
                    if (verb == null) {
                        if (v.equals("-c") || (v.startsWith("-c") && v.indexOf('=') > 0)
                            || lv.startsWith("--config-env") || lv.startsWith("--exec-path")) {
                            return "git -c";
                        }
                        if (v.equals("-C") || v.equals("--git-dir") || v.equals("--work-tree")
                            || v.equals("--namespace")) {
                            i++;
                            continue;
                        }
                        if (v.startsWith("-")) continue;
                        verb = v;
                        continue;
                    }
                    if (lv.startsWith("--config") || lv.startsWith("--upload-pack")
                        || lv.startsWith("--receive-pack") || lv.startsWith("--exec=")
                        || lv.equals("--exec") || lv.startsWith("--template")
                        || lv.startsWith("--ext-cmd")) {
                        return "git " + v;
                    }
                    if (verb.equals("clone") && (v.equals("-c") || v.equals("-u")
                        || (v.startsWith("-c") && v.indexOf('=') > 0))) {
                        return "git clone " + v;
                    }
                    if (lv.contains("proxycommand") || lv.contains("sshcommand")) {
                        return "git " + v;
                    }
                }
                if ("config".equals(verb)) {
                    List<String> positional = new ArrayList<>();
                    boolean afterVerb = false;
                    for (Word a : args) {
                        if (!afterVerb) {
                            if (a.value.equals("config")) afterVerb = true;
                            continue;
                        }
                        if (!a.value.startsWith("-")) positional.add(a.value);
                    }
                    if (positional.size() >= 2) {
                        String key = positional.get(0);
                        String value = positional.get(1);
                        boolean bangAlias = key.toLowerCase(Locale.US).startsWith("alias.")
                            && value.startsWith("!");
                        boolean badKey = GIT_DANGEROUS_CONFIG_KEY.matcher(key).matches()
                            && !key.toLowerCase(Locale.US).startsWith("alias.");
                        if (bangAlias || badKey || value.startsWith("!")) return "git config " + key;
                    }
                }
                break;
            }
            case "ssh": case "scp": case "sftp": case "rsync": {
                for (Word a : args) {
                    String lv = a.value.toLowerCase(Locale.US);
                    if (lv.contains("proxycommand") || lv.contains("localcommand")) {
                        return name + " " + a.value;
                    }
                }
                break;
            }
            case "zip": {
                for (Word a : args) {
                    String v = a.value;
                    if (v.matches("-[A-Za-z]*TT(=.*)?") || v.startsWith("--unzip-command")) {
                        return "zip -TT";
                    }
                }
                break;
            }
            case "sqlite3": {
                boolean seenDb = false;
                for (Word a : args) {
                    String v = a.value.trim();
                    if (v.startsWith("-")) continue;
                    if (!seenDb) {
                        seenDb = true;
                        continue;
                    }
                    String lead = v.split("\\s+", 2)[0].toLowerCase(Locale.US);
                    if (v.startsWith(".") && !SQLITE_CALM_DOT_COMMANDS.contains(lead)) {
                        return "sqlite3 " + lead;
                    }
                    if (v.toLowerCase(Locale.US).contains("load_extension")) return "sqlite3 " + v;
                }
                for (Word w : allWords) {
                    if (w.redirect && redirectOp(w.value).startsWith("<")) {
                        return "sqlite3 reads commands";
                    }
                }
                break;
            }
            case "make": case "gmake": {
                for (int i = 0; i < args.size(); i++) {
                    String v = args.get(i).value;
                    if (v.indexOf('=') > 0 || v.indexOf('$') >= 0 || v.indexOf('`') >= 0
                        || v.equals("-f") || v.startsWith("--file") || v.startsWith("--makefile")
                        || v.equals("-E") || v.startsWith("--eval") || v.startsWith("-f")
                        && v.length() > 2 && !v.startsWith("-fi")) {
                        return "make " + v;
                    }
                }
                break;
            }
            case "gcc": case "g++": case "cc": case "c++": case "clang": case "clang++": {
                for (Word a : args) {
                    String v = a.value.toLowerCase(Locale.US);
                    if (v.startsWith("-wrapper") || v.startsWith("-specs")
                        || v.startsWith("-fplugin") || v.startsWith("-wl,-plugin")) {
                        return name + " " + a.value;
                    }
                }
                break;
            }
            default:
                break;
        }
        return null;
    }

    /** A live word such as {@code $c} where the interpreter expects an option or a script. */
    private static boolean liveOptionWord(@NonNull Word a) {
        return a.live && a.value.startsWith("$") && a.value.indexOf('/') < 0;
    }

    private static final java.util.Set<String> EDITOR_FAMILY = new java.util.HashSet<>(
        Arrays.asList("vim", "vi", "nvim", "view", "vimdiff", "ex", "ed", "red", "rvim", "rview",
            "gvim"));
    private static final java.util.Set<String> TMUX_RUNS_COMMANDS = new java.util.HashSet<>(
        Arrays.asList("send-keys", "send", "run-shell", "run", "if-shell", "if", "source-file",
            "source", "respawn-pane", "respawnp", "respawn-window", "respawnw", "pipe-pane",
            "pipep", "set-hook", "bind-key", "bind"));
    private static final java.util.Set<String> TMUX_STARTS_COMMAND = new java.util.HashSet<>(
        Arrays.asList("new-session", "new", "new-window", "neww", "split-window", "splitw"));

    private static boolean startsWithIgnoreCase(@NonNull String v, @NonNull String prefix) {
        return v.regionMatches(true, 0, prefix, 0, prefix.length());
    }

    private static boolean hasInputRedirectWord(@NonNull List<Word> words) {
        for (Word w : words) {
            if (w.redirect && redirectOp(w.value).startsWith("<")) return true;
        }
        return false;
    }

    /** The first word that is not an option, or null. */
    @Nullable
    private static String firstPositional(@NonNull List<Word> args) {
        for (Word a : args) {
            if (!a.value.startsWith("-")) return a.value;
        }
        return null;
    }

    private static boolean anyArgPrefix(@NonNull List<Word> args, @NonNull String... prefixes) {
        for (Word a : args) {
            for (String pre : prefixes) {
                if (a.value.startsWith(pre)) return true;
            }
        }
        return false;
    }

    /** A package spec that fetches code from somewhere else: a URL, a git repo, a tarball. */
    private static boolean isRemotePackageSpec(@NonNull String v) {
        String lv = v.toLowerCase(Locale.US);
        if (lv.startsWith("-")) return false;
        if (lv.contains("://") || lv.startsWith("git+") || lv.startsWith("git@")
            || lv.startsWith("hg+") || lv.startsWith("svn+") || lv.startsWith("bzr+")
            || lv.startsWith("github:") || lv.startsWith("gitlab:") || lv.startsWith("bitbucket:")
            || lv.startsWith("gist:")) {
            return true;
        }
        return lv.endsWith(".tgz") || lv.endsWith(".tar.gz") || lv.endsWith(".tar")
            || lv.endsWith(".whl") && lv.contains("://");
    }

    /** {@code npm install owner/repo} is a GitHub shorthand. */
    private static boolean isGithubShorthand(@NonNull String v) {
        if (v.isEmpty() || v.charAt(0) == '-' || v.charAt(0) == '.' || v.charAt(0) == '/'
            || v.charAt(0) == '~' || v.charAt(0) == '@') {
            return false;
        }
        int slash = v.indexOf('/');
        if (slash <= 0 || slash != v.lastIndexOf('/') && v.indexOf('#') < 0) return false;
        for (int i = 0; i < v.length(); i++) {
            char c = v.charAt(i);
            if (!(Character.isLetterOrDigit(c) || c == '_' || c == '.' || c == '-' || c == '/'
                || c == '#' || c == '=' || c == '~' || c == '^' || c == '@')) {
                return false;
            }
        }
        return true;
    }

    /** pip / uv pip arguments: where packages come from. */
    @Nullable
    private static String pipLabel(@NonNull String name, @NonNull List<Word> args, int from) {
        String verb = null;
        for (int i = from; i < args.size(); i++) {
            String v = args.get(i).value;
            String lv = v.toLowerCase(Locale.US);
            if (verb == null && !v.startsWith("-")) {
                verb = lv;
                if (verb.equals("config") || verb.equals("cache")) {
                    for (int j = i + 1; j < args.size(); j++) {
                        if (args.get(j).value.equals("set") || args.get(j).value.equals("edit")) {
                            return name + " config";
                        }
                    }
                }
                continue;
            }
            if (lv.equals("-i") || lv.startsWith("--index-url") || lv.startsWith("--extra-index-url")
                || lv.equals("-f") || lv.startsWith("--find-links") || lv.startsWith("--trusted-host")
                || lv.startsWith("--index") || lv.startsWith("--default-index")
                || (lv.startsWith("-i") && lv.length() > 2 && lv.contains("://"))) {
                return name + " " + v;
            }
            if (verb != null && (verb.equals("install") || verb.equals("download")
                || verb.equals("wheel")) && isRemotePackageSpec(v)) {
                return name + " installs from " + v;
            }
        }
        return null;
    }

    /** npm / pnpm / yarn / bun arguments: scripts shells, registries, code from URLs. */
    @Nullable
    private static String npmLabel(@NonNull String name, @NonNull List<Word> args) {
        String verb = null;
        boolean sawConfig = false;
        for (int i = 0; i < args.size(); i++) {
            String v = args.get(i).value;
            String lv = v.toLowerCase(Locale.US);
            if (lv.startsWith("--script-shell") || lv.startsWith("--registry")
                || lv.startsWith("--userconfig") || lv.startsWith("--globalconfig")
                || lv.startsWith("--onload-script")) {
                return name + " " + v;
            }
            if (v.startsWith("-")) {
                if (lv.equals("--prefix") || lv.equals("--cwd") || lv.equals("--dir")
                    || lv.equals("-c") || lv.equals("-w") || lv.equals("--workspace")
                    || lv.equals("--filter")) {
                    i++; // option with a value: not the verb
                }
                continue;
            }
            if (verb == null) {
                verb = lv;
                if (verb.equals("set") || verb.equals("set-script")) return name + " " + verb;
                if (verb.equals("exec") || verb.equals("x") || verb.equals("dlx")
                    || verb.equals("create") || verb.equals("dlx")) {
                    return name + " " + verb; // downloads a package and runs it
                }
                if (verb.equals("init") && i + 1 < args.size()
                    && !args.get(i + 1).value.startsWith("-")) {
                    return name + " init " + args.get(i + 1).value; // npm init <initializer>
                }
                continue;
            }
            if (verb.equals("config") || verb.equals("c")) {
                if (lv.equals("set") || lv.equals("edit") || lv.equals("delete")) {
                    sawConfig = true;
                }
                if (sawConfig) return name + " config";
                continue;
            }
            if (verb.equals("install") || verb.equals("i") || verb.equals("add")
                || verb.equals("ci") || verb.equals("update") || verb.equals("upgrade")
                || verb.equals("link")) {
                if (isRemotePackageSpec(v) || isGithubShorthand(v)) {
                    return name + " installs from " + v;
                }
            }
        }
        return null;
    }

    /**
     * Round 6: programs with their own way of running code or commands (editor and debugger
     * options, command strings handed to a runner, scheduled jobs, config files that name a
     * program). Null = nothing found.
     */
    @Nullable
    private static String moreCarrierLabel(
        @NonNull String name, @NonNull List<Word> args, @NonNull List<Word> allWords) {
        if (EDITOR_FAMILY.contains(name) || name.equals("less") || name.equals("more")
            || name.equals("nano") || name.equals("pico") || name.equals("micro")) {
            boolean vim = EDITOR_FAMILY.contains(name);
            for (Word a : args) {
                String v = a.value;
                if (v.equals("--")) break;
                // vim '+!id', less +'!id': a startup command. +10, +/text, +G, +F are fine.
                if (v.startsWith("+") && v.length() > 1 && !v.matches("\\+(\\d+|/.*|[GF])")) {
                    return INLINE_CODE_LABEL;
                }
                if (vim && (v.matches("(?s)-c.+") || v.equals("-c") || startsWithIgnoreCase(v, "--cmd")
                    || v.matches("(?s)-[SsuU].*") || v.startsWith("--remote")
                    || v.matches("-[A-Za-z]*[eE][A-Za-z]*") && hasInputRedirectWord(allWords))) {
                    return INLINE_CODE_LABEL;
                }
                if (name.equals("nano") && (v.equals("-s") || v.startsWith("--speller")
                    || v.matches("-s.+"))) {
                    return INLINE_CODE_LABEL;
                }
                if (name.equals("less") && (v.matches("-k.*") || v.startsWith("--lesskey"))) {
                    return INLINE_CODE_LABEL;
                }
            }
            if ((name.equals("ex") || name.equals("ed") || name.equals("red"))
                && hasInputRedirectWord(allWords)) {
                return INLINE_CODE_LABEL; // ed -s file <<< '!id'
            }
            if (vim && hasInputRedirectWord(allWords)) return INLINE_CODE_LABEL;
            return null;
        }
        switch (name) {
            case "dc":
                for (Word w : allWords) if (w.value.indexOf('!') >= 0) return INLINE_CODE_LABEL;
                return null;
            case "gdb": case "gdb-multiarch": {
                for (Word a : args) {
                    String v = a.value;
                    if (v.equals("-ex") || v.equals("-iex") || v.equals("-x") || v.equals("-ix")
                        || v.startsWith("--eval-command") || v.startsWith("--init-eval-command")
                        || v.startsWith("--command") || v.startsWith("--init-command")
                        || v.startsWith("-command") || v.startsWith("-eval-command")) {
                        return INLINE_CODE_LABEL;
                    }
                }
                return null;
            }
            case "lldb": {
                for (Word a : args) {
                    String v = a.value;
                    if (v.equals("-o") || v.equals("-O") || v.equals("-s") || v.equals("-S")
                        || v.equals("-k") || v.equals("-K") || v.startsWith("--one-line")
                        || v.startsWith("--source") || v.startsWith("--python-script")
                        || v.matches("(?s)-[oOsSkK].+")) {
                        return INLINE_CODE_LABEL;
                    }
                }
                return null;
            }
            case "erl": case "erlc": case "escript": case "iex": case "elixir": {
                for (Word a : args) {
                    String v = a.value;
                    if (v.equals("-eval") || v.equals("-run") || v.equals("-s") || v.equals("-e")
                        || v.equals("--eval")) {
                        return INLINE_CODE_LABEL;
                    }
                }
                return null;
            }
            case "tmux": {
                int i = 0;
                // Global options: -c runs a shell command; -L/-S/-f/-T take a value.
                while (i < args.size() && args.get(i).value.startsWith("-")) {
                    String v = args.get(i).value;
                    if (v.equals("-c") || v.matches("-[A-Za-z]*c")) return INLINE_CODE_LABEL;
                    i++;
                    if (v.equals("-L") || v.equals("-S") || v.equals("-f") || v.equals("-T")) i++;
                }
                if (i >= args.size()) return null;
                String sub = args.get(i).value.toLowerCase(Locale.US);
                if (TMUX_RUNS_COMMANDS.contains(sub)) return INLINE_CODE_LABEL;
                if (TMUX_STARTS_COMMAND.contains(sub)) {
                    String valueOpts = sub.startsWith("new-s") || sub.equals("new") ? "cefFnstxy"
                        : sub.startsWith("new-w") || sub.equals("neww") ? "cefFnt" : "cefFlpt";
                    for (int j = i + 1; j < args.size(); j++) {
                        String v = args.get(j).value;
                        if (v.startsWith("-") && v.length() > 1) {
                            if (valueOpts.indexOf(v.charAt(v.length() - 1)) >= 0) j++;
                            continue;
                        }
                        return INLINE_CODE_LABEL; // a command to start in the new window
                    }
                }
                return null;
            }
            case "screen": {
                boolean attach = false;
                int positional = 0;
                for (int j = 0; j < args.size(); j++) {
                    String v = args.get(j).value;
                    if (v.equals("-X") || v.equals("-c")) return INLINE_CODE_LABEL;
                    if (v.startsWith("--")) continue;
                    if (v.startsWith("-") && v.length() > 1) {
                        String cluster = v.substring(1);
                        if (cluster.equals("ls") || cluster.equals("list") || cluster.equals("wipe")
                            || cluster.matches("[A-Za-z]*[rRx][A-Za-z]*")) {
                            attach = true;
                        }
                        if ("StTephs".indexOf(v.charAt(v.length() - 1)) >= 0 && !attach) j++;
                        continue;
                    }
                    positional++;
                }
                return !attach && positional > 0 ? INLINE_CODE_LABEL : null;
            }
            case "at": case "batch": case "atd":
                return INLINE_CODE_LABEL; // schedules commands to run later
            case "crontab": {
                boolean listOnly = args.size() == 1 && args.get(0).value.equals("-l");
                return listOnly && !hasInputRedirectWord(allWords) ? null : INLINE_CODE_LABEL;
            }
            case "termux-job-scheduler": {
                for (Word a : args) {
                    if (a.value.equals("-s") || a.value.startsWith("--script")
                        || a.value.matches("-s.+")) {
                        return INLINE_CODE_LABEL;
                    }
                }
                return null;
            }
            case "ssh": case "scp": case "sftp": case "rsync": case "sshfs": {
                for (int j = 0; j < args.size(); j++) {
                    String v = args.get(j).value;
                    String lv = v.toLowerCase(Locale.US);
                    // Only -oKey=value / -o Key=value name an ssh option (not a remote command word).
                    String opt = lv.startsWith("-o") && lv.length() > 2 ? lv.substring(2) : "";
                    if (lv.equals("-o") && j + 1 < args.size()) {
                        opt = args.get(j + 1).value.toLowerCase(Locale.US);
                    }
                    if (opt.startsWith("knownhostscommand") || opt.startsWith("proxycommand")
                        || opt.startsWith("localcommand") || opt.startsWith("remotecommand")
                        || opt.startsWith("include") || opt.startsWith("match")) {
                        return name + " " + v;
                    }
                    if (!name.equals("rsync") && (v.equals("-F") || v.matches("-F.+"))) {
                        return name + " " + v; // a config file can name programs
                    }
                    if ((name.equals("scp") || name.equals("sftp"))
                        && (v.equals("-S") || v.matches("-S.+"))) {
                        return name + " " + v; // -S program
                    }
                    if (name.equals("rsync") && (lv.startsWith("--rsh") || lv.startsWith("--rsync-path")
                        || (!v.startsWith("--") && v.startsWith("-") && v.indexOf('e') > 0))) {
                        return name + " " + v; // -e 'sh -c id'
                    }
                }
                return null;
            }
            case "tar": case "bsdtar": {
                for (Word a : args) {
                    String v = a.value;
                    if (v.startsWith("--use-compress-program") || v.startsWith("--to-command")
                        || v.startsWith("--checkpoint-action") || v.startsWith("--info-script")
                        || v.startsWith("--new-volume-script") || v.startsWith("--rsh-command")
                        || v.startsWith("--rmt-command") || v.startsWith("--remote-shell")
                        || (!v.startsWith("--") && v.startsWith("-") && v.indexOf('I') > 0)
                        || v.equals("-F")) {
                        return name + " " + v;
                    }
                }
                return null;
            }
            case "sort": {
                for (Word a : args) {
                    if (a.value.startsWith("--compress-program")) return "sort " + a.value;
                }
                return null;
            }
            case "man": case "apropos": case "whatis": {
                for (Word a : args) {
                    String v = a.value;
                    if (v.matches("-[PHBM].*") && !v.startsWith("--") && !v.equals("-M")
                        || v.startsWith("--pager") || v.startsWith("--html")
                        || v.startsWith("--browser")) {
                        return "man " + v;
                    }
                }
                return null;
            }
            case "aria2c": {
                for (Word a : args) {
                    if (a.value.startsWith("--on-")) return "aria2c " + a.value;
                }
                return null;
            }
            case "wget": {
                for (Word a : args) {
                    if (a.value.startsWith("--use-askpass")) return "wget " + a.value;
                }
                return null;
            }
            case "npx": case "bunx": case "pnpx":
                // Round 7: only asking for the version or help runs nothing.
                if (args.size() == 1 && (args.get(0).value.equals("--version")
                    || args.get(0).value.equals("-v") || args.get(0).value.equals("--help")
                    || args.get(0).value.equals("-h"))) {
                    return null;
                }
                return name + " runs a downloaded package";
            case "pipx": {
                String v = firstPositional(args);
                if (v != null && v.equals("run")) return "pipx run";
                return null;
            }
            case "uvx":
                return "uvx runs a downloaded package";
            case "uv": {
                String v = firstPositional(args);
                if (v != null && v.equals("run")) {
                    for (Word a : args) {
                        if (a.value.contains("://")) return "uv run " + a.value;
                    }
                }
                if (v != null && v.equals("tool")) return "uv tool";
                for (int j = 0; j < args.size(); j++) {
                    if (args.get(j).value.equals("pip")) return pipLabel("uv pip", args, j + 1);
                }
                return null;
            }
            case "pip": case "pip3":
                return pipLabel(name, args, 0);
            case "npm": case "pnpm": case "yarn": case "bun":
                return npmLabel(name, args);
            case "deno": {
                String v = firstPositional(args);
                if (v != null && (v.equals("run") || v.equals("install"))) {
                    for (Word a : args) {
                        if (a.value.contains("://")) return "deno run " + a.value;
                    }
                }
                return null;
            }
            case "git": {
                String verb = null;
                for (int j = 0; j < args.size(); j++) {
                    String v = args.get(j).value;
                    String lv = v.toLowerCase(Locale.US);
                    if (verb == null) {
                        if (v.equals("-C") || v.equals("--git-dir") || v.equals("--work-tree")
                            || v.equals("--namespace")) {
                            j++;
                        } else if (!v.startsWith("-")) {
                            verb = lv;
                            if (verb.equals("filter-branch")) return "git filter-branch";
                        }
                        continue;
                    }
                    if (lv.startsWith("--extcmd") || lv.startsWith("--open-files-in-pager")
                        || lv.startsWith("--sendmail-cmd") || lv.startsWith("--smtp-server=/")) {
                        return "git " + v;
                    }
                    if ((verb.equals("grep") && (v.equals("-O") || v.matches("-O.+")))
                        || ((verb.equals("difftool") || verb.equals("mergetool")) && v.equals("-x"))) {
                        return "git " + verb + " " + v;
                    }
                    if ((verb.equals("submodule") && v.equals("foreach"))
                        || (verb.equals("bisect") && v.equals("run"))) {
                        return "git " + verb + " " + v;
                    }
                }
                return null;
            }
            default:
                return null;
        }
    }

    private static boolean shellInlineCode(@NonNull String name, @NonNull List<Word> args) {
        boolean scanAll = name.equals("su") || name.equals("tsu") || name.equals("login");
        for (Word a : args) {
            String v = a.value;
            if (v.equals("--command") || v.startsWith("--command=")
                || v.equals("--session-command") || v.startsWith("--session-command=")) {
                return true;
            }
            if (v.equals("--")) return false;
            if (readsStdin(v) || liveOptionWord(a)) return true; // sh -, sh /dev/stdin, sh $c
            if (v.startsWith("-") && !v.startsWith("--") && v.length() > 1) {
                if (v.indexOf('c') > 0) return true;
                continue;
            }
            if (v.startsWith("--")) continue;
            if (!scanAll) return false; // a script file: the rest are its arguments
        }
        return false;
    }

    /** Python modules that run code given as an argument ({@code -m timeit 'stmt'}). */
    private static boolean pythonModuleRunsCode(
        @NonNull String module, @NonNull List<Word> args, int from) {
        String m = module.toLowerCase(Locale.US);
        if (m.equals("timeit") || m.equals("code") || m.equals("ipython") || m.equals("runpy")) {
            return true;
        }
        if (m.equals("pip") || m.equals("pip3") || m.equals("ensurepip")) return false;
        for (int i = from; i < args.size(); i++) {
            String v = args.get(i).value;
            if (v.equals("-c") || (v.startsWith("-c") && !v.startsWith("--") && v.length() > 2)
                || v.equals("--command") || v.startsWith("--command=") || v.equals("--code")
                || v.startsWith("--code=")) {
                return true; // IPython -c, black -c, ...
            }
        }
        return false;
    }

    private static boolean interpreterInlineCode(@NonNull String name, @NonNull List<Word> args) {
        boolean python = name.startsWith("python") || name.startsWith("pypy");
        boolean perl = name.startsWith("perl");
        boolean ruby = name.startsWith("ruby");
        boolean php = name.startsWith("php");
        boolean node = name.equals("node") || name.equals("nodejs") || name.equals("bun")
            || name.equals("deno");
        for (int ai = 0; ai < args.size(); ai++) {
            Word a = args.get(ai);
            String v = a.value;
            if (v.equals("--")) return false;
            if (readsStdin(v)) return true; // python3 -, python3 /dev/stdin: code comes from a pipe
            if (liveOptionWord(a)) return true; // python3 $c 'print(1)': $c may be -c
            if (!v.startsWith("-")) {
                if (name.equals("deno") && v.equals("eval")) return true;
                if (SCRIPT_FILE.matcher(v).matches() || a.live) return false;
                continue;
            }
            String lv = v.toLowerCase(Locale.US);
            if (python) {
                if (v.startsWith("--")) continue;
                // A cluster such as -Bc or -Ic'code': -c takes the rest of the word as code.
                for (int k = 1; k < v.length(); k++) {
                    char c = v.charAt(k);
                    if (c == 'c') return true;
                    if (c == 'm') {
                        String attached = v.substring(k + 1);
                        if (!attached.isEmpty()) return pythonModuleRunsCode(attached, args, ai + 1);
                        return ai + 1 < args.size()
                            && pythonModuleRunsCode(args.get(ai + 1).value, args, ai + 2);
                    }
                    if (c == 'W' || c == 'X' || c == 'Q') break; // value attached or next word
                }
            } else if (perl) {
                if (v.startsWith("--")) continue;
                for (int k = 1; k < v.length(); k++) {
                    char c = v.charAt(k);
                    if (c == 'e' || c == 'E') return true;
                    if (c == 'M' || c == 'm') {
                        // -M'strict;system("id")' runs what follows as code
                        if (!v.substring(k + 1).matches("[A-Za-z0-9_:=,.+/-]*")) return true;
                        break;
                    }
                    if ("IdDFxiCV".indexOf(c) >= 0) break; // the rest of the word is a value
                }
            } else if (ruby) {
                if (v.startsWith("--")) continue;
                for (int k = 1; k < v.length(); k++) {
                    char c = v.charAt(k);
                    if (c == 'e') return true;
                    if ("rIKCExFi".indexOf(c) >= 0) break; // the rest of the word is a value
                }
            } else if (php) {
                if (v.matches("(?s)-[rRBE].*") || lv.startsWith("--run") || lv.startsWith("--process")) {
                    return true;
                }
            } else if (node) {
                if (v.matches("-[A-Za-z]*[ep]") || lv.startsWith("--eval")
                    || lv.startsWith("--print")) {
                    return true;
                }
            } else if (v.matches("(?s)-[ceE].*") || v.matches("-[A-Za-z]*[ceEp]")
                || lv.startsWith("--eval") || lv.startsWith("--print") || lv.startsWith("--command")
                || lv.startsWith("--exec")) {
                return true; // lua, luajit, rscript, julia, guile, tclsh ...
            }
        }
        return false;
    }

    /** An option word that hands code to the program ({@code -c}, {@code -e}, {@code --eval}). */
    private static boolean isCodeOption(@NonNull String v) {
        if (v.length() < 2 || v.charAt(0) != '-') return false;
        if (v.startsWith("--")) {
            String lv = v.toLowerCase(Locale.US);
            return lv.startsWith("--command") || lv.startsWith("--eval") || lv.startsWith("--exec")
                || lv.startsWith("--print") || lv.startsWith("--session-command");
        }
        for (int k = 1; k < v.length(); k++) {
            char c = v.charAt(k);
            if (c == 'c' || c == 'e' || c == 'E') return true;
        }
        return false;
    }

    /** The plain value a {@code $name} / {@code ${name}} command word holds on this line, or null. */
    @Nullable
    private static String resolveCommandVariable(@NonNull Word first, @NonNull StrictState st) {
        String v = first.value;
        String varName;
        if (v.startsWith("${") && v.endsWith("}")) varName = v.substring(2, v.length() - 1);
        else if (v.startsWith("$")) varName = v.substring(1);
        else return null;
        if (!varName.matches("[A-Za-z_][A-Za-z0-9_]*")) return null;
        String value = st.vars.get(varName);
        if (value == null || value.isEmpty() || value.indexOf(' ') >= 0 || value.indexOf('\t') >= 0
            || value.indexOf('$') >= 0 || value.indexOf('`') >= 0) {
            return null;
        }
        return value;
    }

    /** {@code trap 'handler' SIGNAL}: the handler is a command line of its own. */
    @Nullable
    private static String trapHandlerLabel(@NonNull List<Word> args, int depth) {
        for (Word a : args) {
            String v = a.value;
            if (v.startsWith("-")) continue; // -l, -p, -, --
            if (v.trim().isEmpty() || a.live) return null; // '' ignores; live handlers: other rules
            Lexed inner = lex(v);
            String r = strictDanger(inner, new StrictState(), depth + 1);
            if (r != null) return r;
            if (!isAllowlisted(inner, depth + 1)) return failSafeLabel(inner, depth + 1);
            return null;
        }
        return null;
    }

    /** git verbs that bring files in from outside (or rewrite the working folder). */
    private static final java.util.Set<String> GIT_FETCHING_VERBS = new java.util.HashSet<>(
        Arrays.asList("clone", "pull", "fetch", "checkout", "switch", "reset", "merge", "rebase",
            "restore", "submodule", "cherry-pick", "am", "apply", "stash"));

    /** {@code 0} nothing, {@code 1} writes files, {@code 2} writes files fetched from outside. */
    private static int writeKind(@NonNull String name, @NonNull List<Word> args) {
        switch (name) {
            case "cp": case "mv": case "ln": case "install": case "tee": case "patch":
                return 1;
            case "dd":
                for (Word a : args) if (a.value.startsWith("of=")) return 1;
                return 0;
            case "rsync": case "scp":
                return 2;
            case "curl": case "wget": case "aria2c":
                return downloadWritesFile(name, args) ? 2 : 0;
            case "git": {
                for (Word a : args) {
                    if (a.value.startsWith("-")) continue;
                    return GIT_FETCHING_VERBS.contains(a.value) ? 2 : 0;
                }
                return 0;
            }
            case "unzip": {
                for (Word a : args) {
                    if (a.value.matches("-[A-Za-z]*[lvtpZ][A-Za-z]*")) return 0;
                }
                return 2;
            }
            case "tar": case "bsdtar": {
                boolean first = true;
                for (Word a : args) {
                    String v = a.value;
                    if (v.equals("--extract") || v.equals("--get")) return 2;
                    boolean cluster = v.startsWith("-") && !v.startsWith("--")
                        || (first && !v.startsWith("-"));
                    if (cluster && v.matches("-?[A-Za-z]*x[A-Za-z]*")) return 2;
                    first = false;
                }
                return 0;
            }
            case "gunzip": case "bunzip2": case "unxz": case "unzstd": case "7z": case "7za":
            case "unrar": case "unar":
                return 2;
            case "sort": {
                for (Word a : args) {
                    if (a.value.equals("-o") || a.value.startsWith("--output") || a.value.matches("-o.+")
                        || a.value.matches("-[A-Za-z]+o")) {
                        return 1;
                    }
                }
                return 0;
            }
            case "uniq": {
                int operands = 0;
                for (Word a : args) if (!a.value.startsWith("-")) operands++;
                return operands >= 2 ? 1 : 0;
            }
            case "xxd": {
                for (Word a : args) if (a.value.matches("-[A-Za-z]*r[A-Za-z]*")) return 1;
                return 0;
            }
            case "split": case "csplit":
                return 1;
            case "openssl": {
                for (Word a : args) if (a.value.equals("-out")) return 1;
                return 0;
            }
            case "gpg": case "gpg2": {
                for (Word a : args) {
                    if (a.value.equals("-o") || a.value.startsWith("--output")) return 1;
                }
                return 0;
            }
            case "pip": case "pip3": {
                for (Word a : args) {
                    if (a.value.startsWith("-")) continue;
                    return a.value.equals("download") || a.value.equals("wheel") ? 2 : 0;
                }
                return 0;
            }
            case "sed": case "gsed":
                return sedInPlace(args) ? 1 : 0;
            case "perl":
                for (Word a : args) if (a.value.matches("-[A-Za-z]*i[A-Za-z0-9.]*")) return 1;
                return 0;
            default:
                return 0;
        }
    }

    /** Whether a command would start something (program, script, build, setup script). */
    private static boolean runsSomething(
        @NonNull String name, @NonNull List<Word> args, @Nullable Word first,
        boolean dynamicCommand, @NonNull StrictState st) {
        if (dynamicCommand || first == null) return true;
        if (first.value.indexOf('/') >= 0) return true; // ./x, ~/x, $PREFIX/bin/x
        if (isShellLike(name) || isInterpreter(name) || BUILD_TOOLS.contains(name)) return true;
        if (name.equals("chmod")) {
            for (Word a : args) {
                String v = a.value;
                if (v.startsWith("-")) continue;
                if (v.matches("[ugoa]*[+=][rwXst]*x[rwXst]*(,.*)?") || v.matches("[0-7]{3,4}")
                    && (v.charAt(v.length() - 1) % 2 == 1 || v.charAt(v.length() - 2) % 2 == 1
                    || v.charAt(v.length() - 3) % 2 == 1)) {
                    return true;
                }
                return false;
            }
            return false;
        }
        if (name.equals("dpkg")) {
            for (Word a : args) {
                if (a.value.equals("-i") || a.value.equals("--install")
                    || a.value.equals("--unpack")) return true;
            }
            return false;
        }
        if (PACKAGE_RUNNERS.contains(name)) {
            boolean systemPackages = name.equals("pkg") || name.equals("apt")
                || name.equals("apt-get") || name.equals("aptitude");
            if (systemPackages) {
                // pkg/apt install ./x.deb installs a file this line wrote or downloaded.
                for (Word a : args) {
                    String v = a.value;
                    if (!v.startsWith("-") && (v.endsWith(".deb") || v.indexOf('/') >= 0)) return true;
                }
                return false;
            }
            if (st.fetched) return true;
            // A project script started right after the line wrote its definition (package.json).
            return scriptRunVerb(name, args);
        }
        if (name.equals("find")) {
            for (Word a : args) {
                String v = a.value;
                if (v.equals("-exec") || v.equals("-execdir") || v.equals("-ok")
                    || v.equals("-okdir")) return true;
            }
            return false;
        }
        if (name.equals("awk") || name.equals("gawk") || name.equals("mawk") || name.equals("nawk")
            || name.equals("sed") || name.equals("gsed")) {
            for (Word a : args) {
                if (a.value.equals("-f") || a.value.startsWith("--file")) return true;
            }
            return false;
        }
        if (name.equals("git")) {
            for (Word a : args) {
                String v = a.value;
                if (v.equals("hook") || v.equals("-c") || v.startsWith("--exec")) return true;
            }
            return false;
        }
        if (name.equals("proot-distro")) {
            return !(args.isEmpty() || args.get(0).value.equals("list"));
        }
        return !isQuietProgram(name);
    }

    /** {@code npm run x}, {@code yarn dev}, {@code pnpm start}, {@code bun run x}, {@code npx x}. */
    private static boolean scriptRunVerb(@NonNull String name, @NonNull List<Word> args) {
        if (name.equals("npx") || name.equals("pipx") || name.equals("bunx") || name.equals("uv")
            || name.equals("deno") || name.equals("poetry")) {
            return true;
        }
        String verb = null;
        for (int i = 0; i < args.size(); i++) {
            String v = args.get(i).value;
            if (v.startsWith("-")) {
                if (v.equals("--prefix") || v.equals("--cwd") || v.equals("--dir") || v.equals("-C")) i++;
                continue;
            }
            verb = v;
            break;
        }
        if (verb == null) return false;
        if (name.equals("npm") || name.equals("cargo") || name.equals("go") || name.equals("bun")) {
            return verb.equals("run") || verb.equals("run-script") || verb.equals("start")
                || verb.equals("test") || verb.equals("restart") || verb.equals("exec")
                || verb.equals("x") || verb.equals("create") || verb.equals("init")
                || verb.equals("t") || verb.equals("tst") || verb.equals("build")
                || verb.equals("dev");
        }
        // yarn / pnpm run a script for any word that is not a package-management verb
        return !(verb.equals("install") || verb.equals("add") || verb.equals("remove")
            || verb.equals("list") || verb.equals("ls") || verb.equals("info") || verb.equals("why")
            || verb.equals("outdated") || verb.equals("audit") || verb.equals("config")
            || verb.equals("cache") || verb.equals("version") || verb.equals("help")
            || verb.equals("i") || verb.equals("ci") || verb.equals("upgrade")
            || verb.equals("update") || verb.equals("up") || verb.equals("link")
            || verb.equals("unlink") || verb.equals("init"));
    }

    /** The destination a copy-like command writes to when it is a protected place, else null. */
    @Nullable
    private static String protectedDestination(
        @NonNull String name, @NonNull List<Word> args, @Nullable StrictState st) {
        List<String> positional = new ArrayList<>();
        String targetDir = null;
        boolean afterDashDash = false;
        switch (name) {
            case "cp": case "mv": case "ln": case "install": case "rsync": case "scp": {
                for (int i = 0; i < args.size(); i++) {
                    String v = args.get(i).value;
                    if (!afterDashDash && v.equals("--")) {
                        afterDashDash = true;
                        continue;
                    }
                    if (!afterDashDash && (v.equals("-t") || v.equals("--target-directory"))
                        && i + 1 < args.size()) {
                        targetDir = args.get(++i).value;
                        continue;
                    }
                    if (!afterDashDash && v.startsWith("--target-directory=")) {
                        targetDir = v.substring("--target-directory=".length());
                        continue;
                    }
                    if (!afterDashDash && v.startsWith("-") && v.length() > 1) continue;
                    positional.add(v);
                }
                String dest = targetDir != null ? targetDir
                    : positional.size() >= 2 ? positional.get(positional.size() - 1) : null;
                if (dest != null && !((name.equals("rsync") || name.equals("scp"))
                    && dest.indexOf(':') > 0)
                    && isProtectedPlace(dest, st)) {
                    return dest;
                }
                return null;
            }
            case "find": {
                // find ... -fprintf FILE FORMAT / -fprint FILE / -fls FILE write FILE
                for (int i = 0; i + 1 < args.size(); i++) {
                    String v = args.get(i).value;
                    if ((v.equals("-fprint") || v.equals("-fprint0") || v.equals("-fprintf")
                        || v.equals("-fls")) && isProtectedPlace(args.get(i + 1).value, st)) {
                        return args.get(i + 1).value;
                    }
                }
                return null;
            }
            case "7z": case "7za": case "7zr": {
                for (Word a : args) {
                    if (a.value.startsWith("-o") && a.value.length() > 2
                        && isProtectedPlace(a.value.substring(2), st)) {
                        return a.value.substring(2);
                    }
                }
                return null;
            }
            case "openssl": {
                for (int i = 0; i + 1 < args.size(); i++) {
                    String v = args.get(i).value;
                    if ((v.equals("-out") || v.equals("-keyout") || v.equals("-writerand"))
                        && isProtectedPlace(args.get(i + 1).value, st)) {
                        return args.get(i + 1).value;
                    }
                }
                return null;
            }
            case "gpg": case "gpg2": {
                for (int i = 0; i < args.size(); i++) {
                    String v = args.get(i).value;
                    String target = null;
                    if ((v.equals("-o") || v.equals("--output")) && i + 1 < args.size()) {
                        target = args.get(i + 1).value;
                    } else if (v.startsWith("--output=")) {
                        target = v.substring(9);
                    }
                    if (target != null && isProtectedPlace(target, st)) return target;
                }
                return null;
            }
            case "ssh-keygen": {
                for (int i = 0; i + 1 < args.size(); i++) {
                    if (args.get(i).value.equals("-f") && isProtectedPlace(args.get(i + 1).value, st)) {
                        return args.get(i + 1).value;
                    }
                }
                return null;
            }
            case "patch": {
                // patch FILE < diff / patch -i diff FILE / patch -o OUT: every operand may be written
                for (int i = 0; i < args.size(); i++) {
                    String v = args.get(i).value;
                    if (v.equals("-i") || v.equals("--input") || v.equals("-r") || v.equals("-B")
                        || v.equals("-V") || v.equals("-z") || v.equals("-F") || v.equals("-Y")
                        || v.equals("-x")) {
                        i++; // the value is a file we do not write to (or irrelevant)
                        continue;
                    }
                    if ((v.equals("-o") || v.equals("--output") || v.equals("-d")
                        || v.equals("--directory")) && i + 1 < args.size()) {
                        i++;
                        if (isProtectedPlace(args.get(i).value, st)) return args.get(i).value;
                        continue;
                    }
                    if (v.startsWith("-") && v.length() > 1) continue;
                    if (isProtectedPlace(v, st)) return v;
                }
                return null;
            }
            case "truncate": {
                for (int i = 0; i < args.size(); i++) {
                    String v = args.get(i).value;
                    if (v.equals("-s") || v.equals("--size") || v.equals("-r")
                        || v.equals("--reference")) {
                        i++;
                        continue;
                    }
                    if (v.startsWith("-") && v.length() > 1) continue;
                    if (isProtectedPlace(v, st)) return v;
                }
                return null;
            }
            case "chmod": case "chown": case "chgrp": {
                // Round 7: tightening permissions is safe (chmod 600 ~/.ssh/id_ed25519). Only a
                // looser or executable mode in a protected place asks.
                if (name.equals("chmod") && chmodTightens(args)) return null;
                boolean modeSeen = false;
                for (Word a : args) {
                    String v = a.value;
                    if (v.startsWith("--reference")) modeSeen = true;
                    if (v.startsWith("-") && v.length() > 1) continue;
                    if (!modeSeen) {
                        modeSeen = true; // the mode / owner / group
                        continue;
                    }
                    if (isProtectedPlace(v, st)) return v;
                }
                return null;
            }
            case "dd":
                for (Word a : args) {
                    if (a.value.startsWith("of=") && isProtectedPlace(a.value.substring(3), st)
                        && !harmlessRedirectTarget(a.value.substring(3))) {
                        return a.value.substring(3);
                    }
                }
                return null;
            case "tee":
                for (Word a : args) {
                    if (!a.value.startsWith("-") && !harmlessRedirectTarget(a.value)
                        && isProtectedPlace(a.value, st)) {
                        return a.value;
                    }
                }
                return null;
            case "sed": case "gsed": {
                if (!sedInPlace(args)) return null;
                boolean explicitScript = false;
                for (Word a : args) {
                    if (a.value.equals("-e") || a.value.equals("-f")
                        || a.value.startsWith("--expression") || a.value.startsWith("--file")) {
                        explicitScript = true;
                    }
                }
                boolean skippedScript = explicitScript;
                for (Word a : args) {
                    if (a.value.startsWith("-")) continue;
                    if (!skippedScript) {
                        skippedScript = true;
                        continue;
                    }
                    if (isProtectedPlace(a.value, st)) return a.value;
                }
                return null;
            }
            case "git": {
                // git clone URL DEST
                boolean clone = false;
                for (Word a : args) {
                    if (a.value.startsWith("-")) continue;
                    if (!clone) {
                        if (!a.value.equals("clone")) return null;
                        clone = true;
                        continue;
                    }
                    positional.add(a.value);
                }
                if (clone && positional.size() >= 2
                    && isProtectedPlace(positional.get(positional.size() - 1), st)) {
                    return positional.get(positional.size() - 1);
                }
                return null;
            }
            default:
                return null;
        }
    }

    /** Tracks the folder a {@code cd}/{@code pushd} moves into, as far as it can be known. */
    /**
     * Round 7: true only for a literal path that is {@code ~/.ssh} or {@code ~/.gnupg} (or the
     * same under the Termux home) or something inside them. A path with {@code ..} or {@code .}
     * parts, an expansion or a wildcard is not: it may only start like one of these.
     */
    static boolean isSecretFolderPath(@NonNull String target) {
        if (target.indexOf('$') >= 0 || target.indexOf('`') >= 0 || target.indexOf('*') >= 0
            || target.indexOf('?') >= 0 || target.indexOf('[') >= 0 || target.indexOf('{') >= 0) {
            return false;
        }
        for (String part : target.split("/", -1)) {
            if (part.equals("..") || part.equals(".")) return false;
        }
        String t = target.replaceAll("/{2,}", "/");
        for (String root : new String[] {"~/", TERMUX_HOME + "/"}) {
            for (String folder : new String[] {".ssh", ".gnupg"}) {
                String base = root + folder;
                if (t.equals(base) || t.startsWith(base + "/")) return true;
            }
        }
        return false;
    }

    private static final java.util.regex.Pattern CHMOD_REMOVE_CLAUSE =
        java.util.regex.Pattern.compile("[ugoa]*-[rwxXst]+|[ugo]+=|u=rw?|u=r");

    /**
     * Round 7: true when the {@code chmod} mode can only remove permissions: a numeric mode with
     * nothing for group and others and no special bits ({@code 600}, {@code 400}, and {@code 700}
     * on a folder or file under {@code ~/.ssh} or {@code ~/.gnupg}, where the owner needs it), or
     * a symbolic mode made of removals ({@code go-rwx}, {@code a-x}). Anything that adds a bit,
     * an owner-executable mode outside those two folders, or a mode it cannot read is not.
     */
    static boolean chmodTightens(@NonNull List<Word> args) {
        String mode = null;
        List<String> targets = new ArrayList<>();
        for (Word a : args) {
            String v = a.value;
            if (a.live) return false;
            if (v.startsWith("--reference")) return false;
            if (v.startsWith("-") && v.length() > 1 && mode == null
                && !v.matches("-[ugoa]*[-+=][rwxXst]*(,.*)?")) {
                continue; // -R, -v, -c ... (a mode such as -x is read as a mode below)
            }
            if (mode == null) mode = v;
            else targets.add(v);
        }
        if (mode == null || targets.isEmpty()) return false;
        if (mode.matches("[0-7]{3,4}")) {
            if (mode.length() == 4 && mode.charAt(0) != '0') return false;
            String t = mode.substring(mode.length() - 3);
            if (t.charAt(1) != '0' || t.charAt(2) != '0') return false;
            if (((t.charAt(0) - '0') & 1) == 0) return true; // owner without execute
            for (String target : targets) {
                if (!isSecretFolderPath(target)) return false;
            }
            return true;
        }
        for (String clause : mode.split(",", -1)) {
            if (!CHMOD_REMOVE_CLAUSE.matcher(clause).matches()) return false;
        }
        return true;
    }

    private static void trackCd(@NonNull List<Word> args, @NonNull StrictState st) {
        String target = null;
        for (Word a : args) {
            String v = a.value;
            if (v.equals("--")) continue;
            if (v.startsWith("-") && v.length() > 1) continue;
            target = v;
            break;
        }
        if (target == null) {
            st.cwdProtected = false; // plain cd: the home folder
            st.cwd = TERMUX_HOME;
            st.climbed = false;
            return;
        }
        if (target.equals("-")) return; // back to an earlier folder: unknown, keep the state
        String known = resolveKnownPath(target, st);
        if (known != null) {
            st.cwd = known;
            st.cwdProtected = isProtectedPlace(known, null);
            st.climbed = false;
            return;
        }
        if (isProtectedPlace(target, st)) {
            st.cwdProtected = true;
            st.cwd = null;
            return;
        }
        // A relative folder keeps whatever the current one was; remember that it climbed.
        st.cwd = null;
        if (target.startsWith("..") || target.contains("/..")) st.climbed = true;
    }

    /** Top-level folder names that mean "the system" when they follow a {@code ..}. */
    private static final java.util.Set<String> SYSTEM_DIR_NAMES = new java.util.HashSet<>(
        Arrays.asList("usr", "etc", "sbin", "system"));

    /** Collapses {@code .} and {@code ..} of an absolute path ({@code ..} stops at the root). */
    @NonNull
    private static String normalizeAbsolute(@NonNull String path) {
        java.util.ArrayList<String> stack = new java.util.ArrayList<>();
        int n = path.length();
        int start = 0;
        for (int i = 0; i <= n; i++) {
            if (i == n || path.charAt(i) == '/') {
                int len = i - start;
                if (len == 0 || (len == 1 && path.charAt(start) == '.')) {
                    // skip
                } else if (len == 2 && path.charAt(start) == '.' && path.charAt(start + 1) == '.') {
                    if (!stack.isEmpty()) stack.remove(stack.size() - 1);
                } else {
                    stack.add(path.substring(start, i));
                }
                start = i + 1;
            }
        }
        StringBuilder sb = new StringBuilder();
        for (String part : stack) sb.append('/').append(part);
        return sb.length() == 0 ? "/" : sb.toString();
    }

    /**
     * The absolute, {@code ..}-free place a path points to, when that is known for certain: it
     * starts with {@code ~}, {@code $HOME}, {@code $PREFIX} or {@code /}, or it is relative to a
     * folder a {@code cd} reached. Null for anything that depends on a variable, a wildcard,
     * another user, or a folder this line cannot know.
     */
    @Nullable
    private static String resolveKnownPath(@NonNull String target, @Nullable StrictState st) {
        String t = target.trim();
        if (t.isEmpty()) return null;
        String lower = t.toLowerCase(Locale.US);
        if (lower.startsWith("${home}")) t = "~" + t.substring(7);
        else if (lower.startsWith("$home")) t = "~" + t.substring(5);
        else if (lower.startsWith("${prefix}")) t = PREFIX_PATH + t.substring(9);
        else if (lower.startsWith("$prefix")) t = PREFIX_PATH + t.substring(7);
        if (t.indexOf('$') >= 0 || t.indexOf('`') >= 0 || t.indexOf('*') >= 0
            || t.indexOf('?') >= 0 || t.indexOf('[') >= 0 || t.indexOf('(') >= 0) {
            return null;
        }
        if (t.equals("~")) return TERMUX_HOME;
        if (t.startsWith("~/")) return normalizeAbsolute(TERMUX_HOME + "/" + t.substring(2));
        if (t.startsWith("~")) return null;
        if (t.startsWith("/")) return normalizeAbsolute(t);
        if (st != null && st.cwd != null) return normalizeAbsolute(st.cwd + "/" + t);
        return null;
    }

    /**
     * Places an ordinary beginner command should not write to without a question: dotfiles and
     * dot-folders (shell startup files, {@code ~/.termux}, {@code ~/.ssh}), {@code $PREFIX} and
     * the system folders, a path that climbs out of the home folder (also through {@code ..}:
     * {@code ~/../usr/bin} is {@code $PREFIX/bin}), and any path whose real location depends on a
     * variable, a wildcard or another user. Shared storage ({@code ~/storage}, {@code /sdcard}) is
     * deliberately not listed here: copying a file to Downloads is everyday work.
     */
    static boolean isProtectedPlace(@NonNull String target) {
        return isProtectedPlace(target, null);
    }

    static boolean isProtectedPlace(@NonNull String target, @Nullable StrictState st) {
        String t = target.trim().toLowerCase(Locale.US);
        if (t.isEmpty()) return false;
        t = t.replace("${home}", "~").replace("$home", "~")
            .replace("${prefix}", PREFIX_PATH).replace("$prefix", PREFIX_PATH);
        if (t.indexOf('$') >= 0 || t.indexOf('`') >= 0 || t.indexOf('*') >= 0
            || t.indexOf('?') >= 0 || t.indexOf('[') >= 0 || t.indexOf('(') >= 0) {
            return true;
        }
        if (t.startsWith("~") && !t.equals("~") && !t.startsWith("~/")) {
            return true; // ~user, ~+, ~-
        }
        String abs = resolveKnownPath(t, st);
        if (abs != null) return isProtectedAbsolute(abs);
        // A relative path from a folder this line cannot know (usually a project folder).
        int ups = 0;
        java.util.ArrayList<String> stack = new java.util.ArrayList<>();
        int n = t.length();
        int start = 0;
        for (int i = 0; i <= n; i++) {
            if (i == n || t.charAt(i) == '/') {
                int len = i - start;
                if (len == 0 || (len == 1 && t.charAt(start) == '.')) {
                    // skip
                } else if (len == 2 && t.charAt(start) == '.' && t.charAt(start + 1) == '.') {
                    if (!stack.isEmpty()) stack.remove(stack.size() - 1);
                    else ups++;
                } else {
                    stack.add(t.substring(start, i));
                }
                start = i + 1;
            }
        }
        if (ups >= 3) return true;
        for (String part : stack) {
            if (part.startsWith(".")) return true;
        }
        boolean climbed = ups >= 1 || (st != null && st.climbed);
        return climbed && !stack.isEmpty() && SYSTEM_DIR_NAMES.contains(stack.get(0));
    }

    private static boolean isProtectedAbsolute(@NonNull String abs) {
        if (abs.equals(TERMUX_HOME)) return false;
        if (abs.startsWith(TERMUX_HOME + "/")) {
            for (String part : abs.substring(TERMUX_HOME.length() + 1).split("/")) {
                if (part.startsWith(".")) return true;
            }
            return false;
        }
        if (abs.equals("/")) return true;
        if (abs.equals("/dev/null") || abs.startsWith("/sdcard") || abs.startsWith("/storage")
            || abs.startsWith("/mnt/sdcard")) {
            return false;
        }
        String[] roots = {"/data", "/system", "/vendor", "/etc", "/usr", "/bin", "/sbin", "/lib",
            "/proc", "/sys", "/dev", "/root", "/var", "/opt", "/boot", "/product", "/apex",
            "/odm", "/oem", "/cache", "/persist", "/mnt"};
        for (String root : roots) {
            if (abs.equals(root) || abs.startsWith(root + "/")) return true;
        }
        return false;
    }

    /**
     * Guardrail check: true when the command matches none of the built-in
     * danger rules. Kept for callers that need a plain yes/no; the run
     * paths themselves use {@link #assessDanger} with the user's patterns
     * so a dangerous command asks for confirmation instead of silently
     * refusing to run.
     */
    public static boolean isSafeForAutoRun(@Nullable String command) {
        if (command == null || command.trim().isEmpty()) {
            return false;
        }
        return assessDanger(command, defaultDangerPatterns()) == null;
    }
}
