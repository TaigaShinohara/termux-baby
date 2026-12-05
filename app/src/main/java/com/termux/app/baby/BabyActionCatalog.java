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
                + "|proc_open|pcntl_exec|\\bexec\\b|\\beval\\b|fileutils|rm_rf|rm_r\\b");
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
     */
    @NonNull
    static String maskQuoted(@NonNull String raw) {
        StringBuilder out = new StringBuilder(raw.length());
        int n = raw.length();
        int i = 0;
        while (i < n) {
            char c = raw.charAt(i);
            if (c == '\\' && i + 1 < n) {
                out.append(c).append(raw.charAt(i + 1));
                i += 2;
                continue;
            }
            if (c != '\'' && c != '"') {
                out.append(c);
                i++;
                continue;
            }
            int end = -1;
            for (int j = i + 1; j < n; j++) {
                char d = raw.charAt(j);
                if (c == '"' && d == '\\') {
                    j++;
                } else if (d == c) {
                    end = j;
                    break;
                }
            }
            if (end < 0) {
                out.append(raw, i, n);
                break;
            }
            String body = raw.substring(i + 1, end);
            boolean live = c == '"' && (body.contains("$(") || body.indexOf('`') >= 0);
            out.append(c);
            for (int k = 0; k < body.length(); k++) {
                char d = body.charAt(k);
                String marker = live ? null : maskLetter(d);
                if (marker != null) out.append(MASK).append(marker);
                else out.append(d);
            }
            out.append(c);
            i = end + 1;
        }
        return out.toString();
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
                    : l == 'l' ? '<' : l == 'n' ? '\n' : l == 'r' ? '\r' : '\0';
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
        // A wall of text cannot be read reliably: ask.
        if (command.length() > MAX_ASSESSED_LENGTH) return "very long command";
        String skeleton = templateSkeleton(command);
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
        String deq = dequote(maskQuoted(command));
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
        String trapLabel = trapDanger(deq);
        if (trapLabel != null) return trapLabel;
        return structuralDanger(command, deq, patterns, depth);
    }

    /** True for a redirection operator word such as {@code 2>}, {@code >>file}, {@code <}. */
    private static boolean isRedirectWord(@NonNull String w) {
        return w.matches("(\\d*|&)(>>?|<<?<?|>&|<&)\\S*");
    }

    /** A redirection operator with no target attached ({@code >}, {@code 2>>}, {@code <}). */
    private static boolean isBareRedirect(@NonNull String w) {
        return w.matches("(\\d*|&)(>>?|<<?<?|>&|<&)");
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
                    || arg.matches("[0-9.]+[smhd]?")) {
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
        return INTERPRETER.matcher(cmd).matches();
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
            if (cmd.indexOf('*') >= 0 || cmd.indexOf('?') >= 0 || cmd.indexOf('[') >= 0) {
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
