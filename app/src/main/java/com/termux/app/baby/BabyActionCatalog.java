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

    /**
     * Returns the 6 primary one-tap action cards shown on Baby Mode Home (2 columns x 3 rows).
     */
    @NonNull
    public static List<BabyAction> getHomeActions() {
        return Collections.unmodifiableList(Arrays.asList(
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
    }

    /**
     * Learning order for the "next to learn" home slot and the catalog:
     * place → list → make/find → time → network → device → updates → Python.
     */
    @NonNull
    public static List<String> getCurriculumIds() {
        return Collections.unmodifiableList(Arrays.asList(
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
    }

    /** Finds a home action or helper recipe by id, or null. */
    @Nullable
    public static BabyAction findById(@Nullable String id) {
        if (id == null) return null;
        for (BabyAction action : getHomeActions()) {
            if (action.id.equals(id)) return action;
        }
        for (BabyAction recipe : getHelperRecipes()) {
            if (recipe.id.equals(id)) return recipe;
        }
        return null;
    }

    /**
     * Plain-language breakdown of a command's parts, keyed by action id —
     * the "what does this piece do?" learning material shown next to every
     * command. Empty for actions without a fixed command.
     */
    @NonNull
    public static List<BabyAction.TokenNote> getTokenNotes(@NonNull String actionId) {
        switch (actionId) {
            case ACTION_SEE_FILES:
                return Arrays.asList(
                    new BabyAction.TokenNote("ls", R.string.baby_token_ls),
                    new BabyAction.TokenNote("-la", R.string.baby_token_ls_la),
                    new BabyAction.TokenNote("--color=never", R.string.baby_token_color_never));
            case ACTION_CHECK_NETWORK:
                return Arrays.asList(
                    new BabyAction.TokenNote("ping", R.string.baby_token_ping),
                    new BabyAction.TokenNote("-c 3", R.string.baby_token_ping_c),
                    new BabyAction.TokenNote("-W 4", R.string.baby_token_ping_w),
                    new BabyAction.TokenNote("1.1.1.1", R.string.baby_token_ping_target));
            case ACTION_DEVICE_INFO:
                return Arrays.asList(
                    new BabyAction.TokenNote("uname -m", R.string.baby_token_uname),
                    new BabyAction.TokenNote("&&", R.string.baby_token_and),
                    new BabyAction.TokenNote("df -h", R.string.baby_token_df),
                    new BabyAction.TokenNote("\"$HOME\"", R.string.baby_token_home));
            case ACTION_TRY_PYTHON:
            case "recipe_python_calc":
                return Arrays.asList(
                    new BabyAction.TokenNote("python3", R.string.baby_token_python3),
                    new BabyAction.TokenNote("-c", R.string.baby_token_python_c),
                    new BabyAction.TokenNote("'print(式)'", R.string.baby_token_python_expr));
            case "recipe_pwd":
                return Collections.singletonList(
                    new BabyAction.TokenNote("pwd", R.string.baby_token_pwd));
            case "recipe_mkdir":
                return Arrays.asList(
                    new BabyAction.TokenNote("mkdir", R.string.baby_token_mkdir),
                    new BabyAction.TokenNote("-p", R.string.baby_token_mkdir_p),
                    new BabyAction.TokenNote("名前", R.string.baby_token_your_name));
            case "recipe_find":
                return Arrays.asList(
                    new BabyAction.TokenNote("find .", R.string.baby_token_find),
                    new BabyAction.TokenNote("-maxdepth 3", R.string.baby_token_find_depth),
                    new BabyAction.TokenNote("-iname", R.string.baby_token_find_iname),
                    new BabyAction.TokenNote("名前", R.string.baby_token_your_name));
            case "recipe_date":
                return Collections.singletonList(
                    new BabyAction.TokenNote("date", R.string.baby_token_date));
            case "recipe_ip":
                return Arrays.asList(
                    new BabyAction.TokenNote("curl", R.string.baby_token_curl),
                    new BabyAction.TokenNote("-fsS", R.string.baby_token_curl_s),
                    new BabyAction.TokenNote("--max-time 8", R.string.baby_token_curl_time),
                    new BabyAction.TokenNote("ifconfig.me", R.string.baby_token_ifconfig));
            case "recipe_update":
                return Arrays.asList(
                    new BabyAction.TokenNote("pkg", R.string.baby_token_pkg),
                    new BabyAction.TokenNote("update", R.string.baby_token_pkg_update),
                    new BabyAction.TokenNote("-y", R.string.baby_token_yes));
            default:
                return Collections.emptyList();
        }
    }

    /**
     * Returns plain-language recipes for the "Find an action" Command Helper sheet.
     */
    @NonNull
    public static List<BabyAction> getHelperRecipes() {
        List<BabyAction> recipes = new ArrayList<>();
        recipes.add(new BabyAction(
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
        ));
        recipes.add(new BabyAction(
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
        ));
        recipes.add(new BabyAction(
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
        ));
        // (No recipe_disk: it duplicated the device_info home card exactly.)
        recipes.add(new BabyAction(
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
        ));
        recipes.add(new BabyAction(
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
        ));
        recipes.add(new BabyAction(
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
        ));
        recipes.add(new BabyAction(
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
        ));
        return Collections.unmodifiableList(recipes);
    }

    /**
     * Returns curated beginner-friendly tools for the Tool Installer sheet.
     */
    @NonNull
    public static List<ToolSpec> getInstallableTools() {
        return Collections.unmodifiableList(Arrays.asList(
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

    /**
     * Returns the CLI AI agents offered in the Tool Installer sheet.
     * Native Termux routes come first; Antigravity (proot) is last.
     */
    @NonNull
    public static List<AgentSpec> getInstallableAgents() {
        return Collections.unmodifiableList(Arrays.asList(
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
                npmAgentSetup(" ripgrep") + " && npm install -g @anthropic-ai/claude-code",
                // Prefer the Termux ripgrep package over the bundled glibc binary.
                "USE_BUILTIN_RIPGREP=0 claude"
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
                "agy"
            )
        ));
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
            return Arrays.asList(
                new BabyAction.TokenNote("pkg", R.string.baby_token_pkg),
                new BabyAction.TokenNote("install", R.string.baby_token_pkg_install),
                new BabyAction.TokenNote("-y", R.string.baby_token_yes));
        }
        if (c.startsWith("pkg update") || c.startsWith("pkg upgrade")) {
            return getTokenNotes("recipe_update");
        }
        if (c.startsWith("python3")) {
            return Arrays.asList(
                new BabyAction.TokenNote("python3", R.string.baby_token_python3),
                new BabyAction.TokenNote("-c", R.string.baby_token_python_c),
                new BabyAction.TokenNote("'print(式)'", R.string.baby_token_python_expr));
        }
        if (c.startsWith("curl")) {
            return Collections.singletonList(
                new BabyAction.TokenNote("curl", R.string.baby_token_curl));
        }
        if (c.startsWith("npm")) {
            return Collections.singletonList(
                new BabyAction.TokenNote("npm", R.string.baby_token_npm));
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
     * command the user is told to learn. Text without placeholders is
     * returned unchanged.
     */
    @NonNull
    public static String localizePlaceholders(@NonNull Context context, @NonNull String text) {
        if (!text.contains(JA_PLACEHOLDER_NAME) && !text.contains(JA_PLACEHOLDER_EXPR)) {
            return text;
        }
        return text
            .replace(JA_PLACEHOLDER_NAME, context.getString(R.string.baby_placeholder_name))
            .replace(JA_PLACEHOLDER_EXPR, context.getString(R.string.baby_placeholder_expr));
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
    @NonNull
    public static java.util.List<String> defaultDangerPatterns() {
        return java.util.Arrays.asList(
            "rm", "unlink", "rmdir", "shred", "truncate", "mkfs", "dd", "tee",
            "shutdown", "reboot", "poweroff", "halt",
            "pkg uninstall", "pkg remove", "pkg rem", "pkg del", "pkg rm",
            "apt remove", "apt purge", "apt autoremove",
            "apt-get remove", "apt-get purge", "apt-get autoremove",
            "dpkg -r", "dpkg -p", "dpkg --remove", "dpkg --purge",
            "sed -i", "-delete"
        );
    }

    // ---------------------------------------------------------------------
    // Danger assessment
    // ---------------------------------------------------------------------

    private static final java.util.regex.Pattern SEGMENT_SEPARATOR =
        java.util.regex.Pattern.compile("\\|\\||&&|;|\\||(?<![<>&])&(?![>&])");
    private static final java.util.regex.Pattern BRACE_LIST =
        java.util.regex.Pattern.compile("(?<!\\$)\\{([^{}]*,[^{}]*)\\}");
    private static final java.util.Set<String> PACKAGE_MANAGERS = new java.util.HashSet<>(
        Arrays.asList("pkg", "apt", "apt-get", "aptitude", "dpkg", "npm", "pip", "pip3", "pipx"));
    private static final java.util.Set<String> REMOVE_VERBS = new java.util.HashSet<>(
        Arrays.asList("uninstall", "remove", "rem", "del", "rm", "purge", "autoremove",
            "auto-remove", "autopurge", "un", "unlink"));
    private static final java.util.Set<String> SHELLS = new java.util.HashSet<>(
        Arrays.asList("sh", "bash", "zsh", "dash", "ash", "ksh", "busybox"));
    private static final java.util.Set<String> RECURSIVE_OWNERSHIP_COMMANDS =
        new java.util.HashSet<>(Arrays.asList("chmod", "chown", "chgrp"));

    /**
     * Catalog commands that are known good by construction: the agent
     * installers are shipped constants that legitimately use cleanup and
     * package-removal words, so an exact match is exempt from the word
     * check. Anything typed or edited, even by one character, is assessed.
     */
    private static boolean isVettedCatalogCommand(@NonNull String command) {
        String trimmed = command.trim();
        for (AgentSpec agent : getInstallableAgents()) {
            if (agent.installCommand.equals(trimmed)) return true;
        }
        return false;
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

    /**
     * When {@code command} is exactly a catalog template whose only variable
     * parts are properly shell-quoted arguments, returns the template with
     * each argument replaced by a harmless word (the quoted argument cannot
     * run anything, so a folder called {@code rm} is not a dangerous
     * command). Otherwise null.
     */
    @Nullable
    private static String templateSkeleton(@NonNull String command) {
        List<BabyAction> all = new ArrayList<>(getHomeActions());
        all.addAll(getHelperRecipes());
        for (BabyAction action : all) {
            String template = action.commandTemplate;
            if (template == null || !action.requiresUserInput()) continue;
            if (isPythonCalcTemplate(template)) {
                // The evaluator script is shipped, vetted content; only its
                // quoted argument varies.
                String[] calcPieces = splitOnPlaceholders(template);
                int end = skipQuotedArg(command, calcPieces[0].length());
                if (command.startsWith(calcPieces[0]) && end == command.length()) {
                    return "python3 -c x x";
                }
                continue;
            }
            String[] pieces = splitOnPlaceholders(template);
            int pos = 0;
            boolean ok = command.startsWith(pieces[0]);
            if (ok) pos = pieces[0].length();
            for (int i = 1; ok && i < pieces.length; i++) {
                pos = skipQuotedArg(command, pos);
                ok = pos >= 0 && command.startsWith(pieces[i], pos);
                if (ok) pos += pieces[i].length();
            }
            if (ok && pos == command.length()) {
                return template
                    .replace(PLACEHOLDER_ARG, "x")
                    .replace(PLACEHOLDER_GLOB_ARG, "x");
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
        for (String w : text.trim().split("\\s+")) {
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

    private static boolean harmlessRedirectTarget(@Nullable String target) {
        if (target == null || target.isEmpty()) return true;
        if (target.equals("/dev/null") || target.equals("/dev/stdout")
            || target.equals("/dev/stderr")) {
            return true;
        }
        // >&1 / 2>&1 / >&- duplicate or close a descriptor; >&file writes a file.
        return target.startsWith("&") && target.substring(1).matches("\\d+|-");
    }

    /** {@code x=rm} / {@code x=/bin/rm} / {@code x='rm'} → the variable name. */
    @Nullable
    private static String assignmentName(@NonNull String token) {
        int eq = token.indexOf('=');
        if (eq <= 0) return null;
        String name = token.substring(0, eq);
        if (!name.matches("[a-z_][a-z0-9_]*")) return null;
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
            return name.matches("[a-z_][a-z0-9_]*") ? name : null;
        }
        if (t.startsWith("$") && t.length() > 1) {
            String name = t.substring(1);
            return name.matches("[a-z_][a-z0-9_]*") ? name : null;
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
        String skeleton = templateSkeleton(command);
        String subject = skeleton != null ? skeleton : command;
        try {
            return assessDangerNormalized(subject, patterns);
        } catch (RuntimeException e) {
            // Fail safe: a command this check cannot parse is asked about.
            return "unreadable command";
        }
    }

    @Nullable
    private static String assessDangerNormalized(
        @NonNull String command,
        @NonNull java.util.List<String> patterns
    ) {
        String deq = dequote(command);
        if (deq.replaceAll("\\s+", "").contains(":(){")) return ":(){";
        String clean = flattenSubstitutions(deq);
        List<String> words = shellWords(clean);
        Map<String, String> armed = new HashMap<>();
        for (int i = 0; i < words.size(); i++) {
            String token = words.get(i);
            String target = redirectTarget(token);
            if (target != null) {
                if (target.isEmpty() && i + 1 < words.size()) target = words.get(i + 1);
                if (!harmlessRedirectTarget(target)) {
                    return "> " + target;
                }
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

        java.util.List<String> tokens = normalizedTokens(command);
        List<Segment> cleanSegments = segments(clean);
        for (String pattern : patterns) {
            String p = pattern.trim().toLowerCase(Locale.US).replaceAll("\\s+", " ");
            if (p.isEmpty()) continue;
            if (p.contains(" ")) {
                for (Segment segment : cleanSegments) {
                    StringBuilder text = new StringBuilder();
                    for (String w : segment.words) {
                        if (text.length() > 0) text.append(' ');
                        text.append(baseName(w));
                    }
                    if (text.toString().contains(p)) return pattern;
                }
            } else {
                for (String token : tokens) {
                    if (token.equals(p) || token.startsWith(p + ".")) {
                        return pattern;
                    }
                }
            }
        }
        return structuralDanger(command, deq);
    }

    /** Dangers that do not depend on the user's pattern list. */
    @Nullable
    private static String structuralDanger(@NonNull String original, @NonNull String deq) {
        String lowerRaw = java.text.Normalizer.normalize(original, java.text.Normalizer.Form.NFKC)
            .toLowerCase(Locale.US);
        // ANSI-C / locale quoting and $IFS can spell any word.
        if (lowerRaw.contains("$'") || lowerRaw.contains("$\"")) return "$'...'";
        if (deq.contains("${ifs") || deq.contains("$ifs")) return "$IFS";

        for (Segment segment : segments(deq)) {
            List<String> w = segment.words;
            int idx = 0;
            while (idx < w.size() && assignmentName(w.get(idx)) != null) idx++;
            if (idx >= w.size()) continue;
            String first = w.get(idx);
            String cmd = baseName(first);

            if (first.startsWith("$(") || first.startsWith("`")) {
                return "command from substitution";
            }
            if (cmd.indexOf('*') >= 0 || cmd.indexOf('?') >= 0 || cmd.indexOf('[') >= 0) {
                return "wildcard command";
            }
            if ("|".equals(segment.separatorBefore) && SHELLS.contains(cmd)) {
                return "| " + cmd;
            }
            boolean dynamic = false;
            boolean dashC = false;
            for (int i = idx + 1; i < w.size(); i++) {
                String arg = w.get(i);
                if (arg.contains("$") || arg.contains("`")) dynamic = true;
                if (arg.startsWith("-") && !arg.startsWith("--") && arg.indexOf('c') > 0) {
                    dashC = true;
                }
            }
            if (cmd.equals("eval") && (dynamic || w.size() == idx + 1)) return "eval";
            if (SHELLS.contains(cmd) && dashC && dynamic) return cmd + " -c";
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
            for (int i = idx; i < w.size(); i++) {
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
