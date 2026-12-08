package com.termux.app.baby;

import android.content.Context;
import android.content.SharedPreferences;
import android.provider.Settings;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * Persistent preferences for Termux Baby mode, onboarding state, and beginner guidance.
 *
 * <p>Setters for one-way transitions (onboarding done, first action done,
 * settings) use {@code commit()}: losing one to a process kill right after
 * the write would re-onboard the user. HOT keys written on every tap or
 * run (live mode, run counts, last results) use {@code apply()} instead:
 * the in-memory map updates synchronously (so reads stay consistent) and the
 * disk write happens off the UI thread, so rapid Easy/Pro toggling never
 * does an fsync on the main thread. This class is also the ONLY access point for the
 * {@code termux_baby_prefs} file — never open it by name elsewhere.
 */
public final class BabyPreferences {

    private static final String PREFS_NAME = "termux_baby_prefs";

    /** LIVE mode: the mode the UI is in right now (written on every switch). */
    private static final String KEY_BABY_MODE_ENABLED = "baby_mode_enabled";
    /** DEFAULT mode: what the app starts in on a cold start (Settings). */
    private static final String KEY_DEFAULT_BABY_MODE = "default_baby_mode";
    private static final String KEY_ONBOARDING_COMPLETED = "onboarding_completed";
    private static final String KEY_KEEP_ALIVE_OFFERED = "keep_alive_offered";
    private static final String KEY_ONBOARDING_GOAL = "onboarding_goal";
    private static final String KEY_FIRST_ACTION_COMPLETED = "first_action_completed";
    private static final String KEY_EXTRA_KEYS_PRESET = "extra_keys_preset";
    private static final String KEY_HUSHLOGIN_INITIALIZED = "hushlogin_initialized";
    private static final String KEY_PINNED_IDS = "pinned_ids";
    private static final String KEY_CUSTOM_COMMANDS = "custom_commands";
    private static final String KEY_CUSTOM_COMMANDS_BACKUP = "custom_commands_corrupt_backup";
    /** Older corrupt copy rotated out of KEY_CUSTOM_COMMANDS_BACKUP, never silently lost. */
    private static final String KEY_CUSTOM_COMMANDS_BACKUP_OLDER = "custom_commands_corrupt_backup_older";
    /** Last JSON that was written successfully, used when the live copy breaks. */
    private static final String KEY_CUSTOM_COMMANDS_LAST_GOOD = "custom_commands_last_good";
    private static final String KEY_AGENT_ENTER_NEWLINE = "agent_enter_newline";
    private static final String KEY_DANGER_CONFIRM_ENABLED = "danger_confirm_enabled";
    private static final String KEY_AUTO_SESSION_NAME_AI = "auto_session_name_ai";
    private static final String KEY_DANGER_PATTERNS = "danger_patterns";
    private static final String KEY_RUN_COUNT_PREFIX = "run_count_";
    private static final String KEY_LAST_RESULT_PREFIX = "last_result_";
    private static final String KEY_LAST_RESULT_OK_PREFIX = "last_result_ok_";

    /** Home grid contents on first run (after the redesign): the learnable core. */
    public static final String DEFAULT_PINNED_IDS =
        "see_files,recipe_pwd,check_network,device_info,try_python,install_tools";

    /** Extra keys preset: plain 2-row × 7 control panel — control keys and arrows (default). */
    public static final String EXTRA_KEYS_PRESET_SIMPLE = "simple";
    /** Extra keys preset: 2-row × 6 spacious keys with inverted-T arrows. */
    public static final String EXTRA_KEYS_PRESET_BALANCED = "balanced";
    /** Extra keys preset: original Termux 2-row × 7 keys (14 keys). */
    public static final String EXTRA_KEYS_PRESET_CLASSIC = "classic";

    /** Goal choice 1: Try tools or Python. */
    public static final String GOAL_TOOLS_PYTHON = "tools_python";
    /** Goal choice 2: Check files or device info easily. */
    public static final String GOAL_FILES_DEVICE = "files_device";
    /** Goal choice 3: Not sure yet / just exploring. */
    public static final String GOAL_EXPLORE = "explore";

    private BabyPreferences() {
    }

    @NonNull
    private static SharedPreferences getPrefs(@NonNull Context context) {
        return context.getApplicationContext().getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    /**
     * Returns true if Baby Mode (Easy Home) is the LIVE mode. This is the
     * mode of the running UI; the Settings "default" is a separate value
     * ({@link #isDefaultBabyMode}) that only seeds this one at cold start.
     */
    public static boolean isBabyMode(@NonNull Context context) {
        return getPrefs(context).getBoolean(KEY_BABY_MODE_ENABLED, true);
    }

    /** Sets the LIVE mode. Hot path (every tab tap / swipe): async write. */
    public static void setBabyMode(@NonNull Context context, boolean enabled) {
        getPrefs(context).edit().putBoolean(KEY_BABY_MODE_ENABLED, enabled).apply();
    }

    /**
     * The mode the app starts in after the process was (re)started. Until
     * the user picks one in Settings it follows the previously saved live
     * mode (that was the pre-split behaviour), so upgrading never flips a
     * user's start screen.
     */
    public static boolean isDefaultBabyMode(@NonNull Context context) {
        SharedPreferences prefs = getPrefs(context);
        if (prefs.contains(KEY_DEFAULT_BABY_MODE)) {
            return prefs.getBoolean(KEY_DEFAULT_BABY_MODE, true);
        }
        return prefs.getBoolean(KEY_BABY_MODE_ENABLED, true);
    }

    /**
     * Saves the Settings "default mode". Deliberately does NOT touch the live
     * mode: changing the default while using the app must not make the
     * screen jump; it takes effect at the next cold start.
     */
    public static void setDefaultBabyMode(@NonNull Context context, boolean enabled) {
        getPrefs(context).edit().putBoolean(KEY_DEFAULT_BABY_MODE, enabled).commit();
    }

    /**
     * Called once per process start (Application.onCreate): pins the default
     * (migrating it from the old single key on first run) and seeds the live
     * mode from it.
     */
    public static void applyDefaultModeAtColdStart(@NonNull Context context) {
        boolean defaultMode = isDefaultBabyMode(context);
        getPrefs(context).edit()
            .putBoolean(KEY_DEFAULT_BABY_MODE, defaultMode)
            .putBoolean(KEY_BABY_MODE_ENABLED, defaultMode)
            .commit();
    }

    /** True once the "keep running with the screen off" offer was shown (it is asked once). */
    public static boolean isKeepAliveOffered(@NonNull Context context) {
        return getPrefs(context).getBoolean(KEY_KEEP_ALIVE_OFFERED, false);
    }

    public static void setKeepAliveOffered(@NonNull Context context, boolean offered) {
        getPrefs(context).edit().putBoolean(KEY_KEEP_ALIVE_OFFERED, offered).apply();
    }

    /** Returns true if the user has completed or skipped first-run onboarding. */
    public static boolean isOnboardingCompleted(@NonNull Context context) {
        return getPrefs(context).getBoolean(KEY_ONBOARDING_COMPLETED, false);
    }

    /** Marks first-run onboarding as completed (or not completed). */
    public static void setOnboardingCompleted(@NonNull Context context, boolean completed) {
        getPrefs(context).edit().putBoolean(KEY_ONBOARDING_COMPLETED, completed).commit();
    }

    /** Resets onboarding completion so it can be viewed again from Settings. */
    public static void resetOnboarding(@NonNull Context context) {
        getPrefs(context).edit()
            .putBoolean(KEY_ONBOARDING_COMPLETED, false)
            .commit();
    }

    /** Returns the user's selected onboarding goal, or {@link #GOAL_EXPLORE} if unset. */
    @NonNull
    public static String getOnboardingGoal(@NonNull Context context) {
        String goal = getPrefs(context).getString(KEY_ONBOARDING_GOAL, GOAL_EXPLORE);
        return goal != null ? goal : GOAL_EXPLORE;
    }

    /** Saves the user's selected onboarding goal (use GOAL_* constants). */
    public static void setOnboardingGoal(@NonNull Context context, @NonNull String goal) {
        // While the first onboarding is still running, the chosen goal
        // leads the default pin set (KEY_PINNED_IDS stays unset and the
        // pins are derived from the goal). Once onboarding is complete the
        // home grid is the user's own, so snapshot the pins they currently
        // see before a goal re-pick: re-picking a goal must never silently
        // rearrange the home of someone who never edited pins.
        if (isOnboardingCompleted(context)
            && getPrefs(context).getString(KEY_PINNED_IDS, null) == null) {
            setPinnedIds(context, getPinnedIds(context));
        }
        getPrefs(context).edit().putString(KEY_ONBOARDING_GOAL, goal).commit();
    }

    /** Returns true once the user has successfully completed at least one Baby Mode action. */
    public static boolean hasCompletedFirstAction(@NonNull Context context) {
        return getPrefs(context).getBoolean(KEY_FIRST_ACTION_COMPLETED, false);
    }

    /** Marks that the user has completed their first Baby Mode action. */
    public static void setFirstActionCompleted(@NonNull Context context, boolean completed) {
        getPrefs(context).edit().putBoolean(KEY_FIRST_ACTION_COMPLETED, completed).commit();
    }

    /**
     * Returns the selected Extra Keys layout preset ({@link #EXTRA_KEYS_PRESET_SIMPLE},
     * {@link #EXTRA_KEYS_PRESET_BALANCED}, or {@link #EXTRA_KEYS_PRESET_CLASSIC}).
     * Defaults to {@link #EXTRA_KEYS_PRESET_SIMPLE}.
     */
    @NonNull
    public static String getExtraKeysPreset(@NonNull Context context) {
        return normalizeExtraKeysPreset(getPrefs(context).getString(KEY_EXTRA_KEYS_PRESET, EXTRA_KEYS_PRESET_SIMPLE));
    }

    /** Saves the selected Extra Keys layout preset. Unknown values fall back to {@link #EXTRA_KEYS_PRESET_SIMPLE}. */
    public static void setExtraKeysPreset(@NonNull Context context, @Nullable String preset) {
        getPrefs(context).edit().putString(KEY_EXTRA_KEYS_PRESET, normalizeExtraKeysPreset(preset)).commit();
    }

    /** Normalizes any preset string to a valid preset constant, defaulting to {@link #EXTRA_KEYS_PRESET_SIMPLE}. */
    @NonNull
    public static String normalizeExtraKeysPreset(@Nullable String preset) {
        if (EXTRA_KEYS_PRESET_BALANCED.equals(preset)) {
            return EXTRA_KEYS_PRESET_BALANCED;
        }
        if (EXTRA_KEYS_PRESET_CLASSIC.equals(preset)) {
            return EXTRA_KEYS_PRESET_CLASSIC;
        }
        return EXTRA_KEYS_PRESET_SIMPLE;
    }

    /**
     * Returns the BabyAction ID to highlight on the Baby Home screen based on the user's
     * onboarding choice, or null once the user has already completed their first action.
     * Each goal recommends a DIFFERENT first item.
     */
    @Nullable
    public static String getRecommendedActionId(@NonNull Context context) {
        if (hasCompletedFirstAction(context)) {
            return null;
        }
        return getGoalLeadActionId(context);
    }

    /**
     * The item the user's onboarding goal leads with: it heads the default
     * home pins and the "next to learn" path (until mastered), so the goal
     * choice keeps shaping the learning path beyond the first run.
     */
    @Nullable
    public static String getGoalLeadActionId(@NonNull Context context) {
        String goal = getOnboardingGoal(context);
        if (GOAL_TOOLS_PYTHON.equals(goal)) {
            return BabyActionCatalog.ACTION_TRY_PYTHON;
        } else if (GOAL_FILES_DEVICE.equals(goal)) {
            return BabyActionCatalog.ACTION_SEE_FILES;
        } else {
            return "recipe_find";
        }
    }

    /** Default home pins per onboarding goal: the goal's lead comes first. */
    @NonNull
    public static String defaultPinnedIdsForGoal(@NonNull String goal) {
        if (GOAL_TOOLS_PYTHON.equals(goal)) {
            return "try_python,see_files,recipe_pwd,check_network,device_info,install_tools";
        } else if (GOAL_FILES_DEVICE.equals(goal)) {
            return "see_files,recipe_pwd,device_info,recipe_find,check_network,install_tools";
        }
        return "recipe_pwd,see_files,recipe_find,recipe_date,check_network,install_tools";
    }

    // --- Learning progress & home grid state (Easy Mode redesign) ---

    /** How many times this action/recipe/custom command has been run. */
    public static int getRunCount(@NonNull Context context, @NonNull String itemId) {
        return getPrefs(context).getInt(KEY_RUN_COUNT_PREFIX + itemId, 0);
    }

    /** Records one more run of the item and returns the new count. */
    public static int incrementRunCount(@NonNull Context context, @NonNull String itemId) {
        int next = getRunCount(context, itemId) + 1;
        getPrefs(context).edit().putInt(KEY_RUN_COUNT_PREFIX + itemId, next).apply();
        return next;
    }

    /** One-line summary of the item's last run ("12 files", "つながっています"), or null. */
    @Nullable
    public static String getLastResultSummary(@NonNull Context context, @NonNull String itemId) {
        return getPrefs(context).getString(KEY_LAST_RESULT_PREFIX + itemId, null);
    }

    public static boolean getLastResultOk(@NonNull Context context, @NonNull String itemId) {
        return getPrefs(context).getBoolean(KEY_LAST_RESULT_OK_PREFIX + itemId, false);
    }

    public static void setLastResult(
        @NonNull Context context,
        @NonNull String itemId,
        boolean ok,
        @Nullable String summary
    ) {
        SharedPreferences.Editor editor = getPrefs(context).edit()
            .putBoolean(KEY_LAST_RESULT_OK_PREFIX + itemId, ok);
        if (summary != null) {
            editor.putString(KEY_LAST_RESULT_PREFIX + itemId, summary);
        } else {
            // A null summary must clear the old text: leaving it would pair a
            // stale success sentence with the fresh ok/fail mark.
            editor.remove(KEY_LAST_RESULT_PREFIX + itemId);
        }
        editor.apply();
    }

    /** Ordered ids shown on the Easy Home grid (catalog ids and custom ids). */
    @NonNull
    public static java.util.List<String> getPinnedIds(@NonNull Context context) {
        String raw = getPrefs(context).getString(KEY_PINNED_IDS, null);
        if (raw == null) {
            raw = defaultPinnedIdsForGoal(getOnboardingGoal(context));
        }
        java.util.List<String> ids = new java.util.ArrayList<>();
        if (raw != null) {
            for (String part : raw.split(",")) {
                String id = part.trim();
                if (!id.isEmpty() && !ids.contains(id)) ids.add(id);
            }
        }
        return ids;
    }

    public static void setPinnedIds(@NonNull Context context, @NonNull java.util.List<String> ids) {
        getPrefs(context).edit()
            .putString(KEY_PINNED_IDS, android.text.TextUtils.join(",", ids))
            .commit();
    }

    /** User-registered shortcut commands, in registration order. */
    @NonNull
    public static java.util.List<BabyCustomCommand> getCustomCommands(@NonNull Context context) {
        SharedPreferences prefs = getPrefs(context);
        String raw = prefs.getString(KEY_CUSTOM_COMMANDS, null);
        if (raw == null || raw.isEmpty()) return new java.util.ArrayList<>();
        java.util.List<BabyCustomCommand> parsed = parseCustomCommandJson(raw);
        if (parsed != null) return parsed;

        // The live copy is broken. Keep the bytes, then rebuild from the
        // complete objects still inside it, and if that finds nothing from
        // the last save that succeeded.
        if (prefs.getString(KEY_CUSTOM_COMMANDS_BACKUP, null) == null) {
            prefs.edit().putString(KEY_CUSTOM_COMMANDS_BACKUP, raw).commit();
        }
        java.util.List<BabyCustomCommand> recovered = salvageCustomCommands(raw);
        if (recovered.isEmpty()) {
            String lastGood = prefs.getString(KEY_CUSTOM_COMMANDS_LAST_GOOD, null);
            java.util.List<BabyCustomCommand> fromGood = parseCustomCommandJson(lastGood);
            recovered = fromGood != null ? fromGood : salvageCustomCommands(lastGood);
        }
        if (recovered.isEmpty()) {
            String archived = prefs.getString(KEY_CUSTOM_COMMANDS_BACKUP, null);
            if (archived != null && !archived.equals(raw)) {
                java.util.List<BabyCustomCommand> fromArchive = parseCustomCommandJson(archived);
                recovered = fromArchive != null ? fromArchive : salvageCustomCommands(archived);
            }
        }
        if (!recovered.isEmpty()) {
            setCustomCommands(context, recovered);
        }
        return recovered;
    }

    /**
     * Parses a custom-command JSON array. Returns null when the text is
     * not valid JSON, so a broken save can be told apart from an empty list.
     */
    @Nullable
    static java.util.List<BabyCustomCommand> parseCustomCommandJson(@Nullable String raw) {
        if (raw == null) return null;
        java.util.List<BabyCustomCommand> result = new java.util.ArrayList<>();
        try {
            org.json.JSONArray array = new org.json.JSONArray(raw);
            for (int i = 0; i < array.length(); i++) {
                org.json.JSONObject obj = array.optJSONObject(i);
                BabyCustomCommand command = commandFromJson(obj);
                if (command != null) result.add(command);
            }
            return result;
        } catch (org.json.JSONException ignored) {
            return null;
        }
    }

    /**
     * Pulls every complete {@code {...}} object out of a broken array, so
     * a cut-off save still restores the commands that were fully written.
     */
    @NonNull
    static java.util.List<BabyCustomCommand> salvageCustomCommands(@Nullable String raw) {
        java.util.List<BabyCustomCommand> result = new java.util.ArrayList<>();
        if (raw == null || raw.isEmpty()) return result;
        for (String objectText : extractJsonObjects(raw)) {
            try {
                BabyCustomCommand command = commandFromJson(new org.json.JSONObject(objectText));
                if (command != null) result.add(command);
            } catch (org.json.JSONException ignored) {
            }
        }
        return result;
    }

    /**
     * Returns every COMPLETE top-level {@code {...}} object in {@code raw}.
     * A small string-aware scanner rather than a regex: braces inside a JSON
     * string (an {@code awk '{print $1}'} or {@code ${HOME}} command) must
     * not end the object, and a final object cut off mid-write is dropped.
     */
    @NonNull
    static java.util.List<String> extractJsonObjects(@NonNull String raw) {
        java.util.List<String> objects = new java.util.ArrayList<>();
        boolean inString = false;
        boolean escaped = false;
        int depth = 0;
        int start = -1;
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (inString) {
                if (escaped) {
                    escaped = false;
                } else if (c == '\\') {
                    escaped = true;
                } else if (c == '"') {
                    inString = false;
                }
                continue;
            }
            if (c == '"') {
                if (depth > 0) inString = true;
            } else if (c == '{') {
                if (depth == 0) start = i;
                depth++;
            } else if (c == '}') {
                if (depth > 0) {
                    depth--;
                    if (depth == 0 && start >= 0) {
                        objects.add(raw.substring(start, i + 1));
                        start = -1;
                    }
                }
            }
        }
        return objects;
    }

    @Nullable
    private static BabyCustomCommand commandFromJson(@Nullable org.json.JSONObject obj) {
        if (obj == null) return null;
        String id = obj.optString("id", "");
        String label = obj.optString("label", "");
        String command = obj.optString("command", "");
        if (id.isEmpty() || command.isEmpty()) return null;
        return new BabyCustomCommand(id, label, command);
    }

    public static void setCustomCommands(
        @NonNull Context context,
        @NonNull java.util.List<BabyCustomCommand> commands
    ) {
        SharedPreferences prefs = getPrefs(context);
        SharedPreferences.Editor editor = prefs.edit();
        putCustomCommands(prefs, editor, commands);
        editor.commit();
    }

    /**
     * Stages a custom-command write on {@code editor}. If the live copy is
     * currently unparseable (a corrupt save nothing could recover), its raw
     * text is archived first, so writing a new list can never destroy the
     * only remaining copy of the user's commands.
     */
    private static void putCustomCommands(
        @NonNull SharedPreferences prefs,
        @NonNull SharedPreferences.Editor editor,
        @NonNull java.util.List<BabyCustomCommand> commands
    ) {
        String live = prefs.getString(KEY_CUSTOM_COMMANDS, null);
        if (live != null && !live.isEmpty() && parseCustomCommandJson(live) == null) {
            String backup = prefs.getString(KEY_CUSTOM_COMMANDS_BACKUP, null);
            if (backup == null) {
                editor.putString(KEY_CUSTOM_COMMANDS_BACKUP, live);
            } else if (!backup.equals(live)) {
                editor.putString(KEY_CUSTOM_COMMANDS_BACKUP_OLDER, backup);
                editor.putString(KEY_CUSTOM_COMMANDS_BACKUP, live);
            }
        }
        org.json.JSONArray array = new org.json.JSONArray();
        for (BabyCustomCommand command : commands) {
            org.json.JSONObject obj = new org.json.JSONObject();
            try {
                obj.put("id", command.id);
                obj.put("label", command.label);
                obj.put("command", command.command);
            } catch (org.json.JSONException ignored) {
            }
            array.put(obj);
        }
        String json = array.toString();
        editor.putString(KEY_CUSTOM_COMMANDS, json);
        editor.putString(KEY_CUSTOM_COMMANDS_LAST_GOOD, json);
    }

    @Nullable
    public static BabyCustomCommand findCustomCommand(@NonNull Context context, @NonNull String id) {
        for (BabyCustomCommand command : getCustomCommands(context)) {
            if (command.id.equals(id)) return command;
        }
        return null;
    }

    /**
     * Deletes a custom command in ONE write: the command itself, its pin and
     * its per-item learning state (run count, last result), so no keys are
     * left behind.
     */
    public static void removeCustomCommand(@NonNull Context context, @NonNull String id) {
        java.util.List<BabyCustomCommand> customs = getCustomCommands(context);
        customs.removeIf(c -> c.id.equals(id));
        java.util.List<String> pins = getPinnedIds(context);
        pins.remove(id);
        SharedPreferences.Editor editor = getPrefs(context).edit();
        putCustomCommands(getPrefs(context), editor, customs);
        editor.putString(KEY_PINNED_IDS, android.text.TextUtils.join(",", pins));
        editor.remove(KEY_RUN_COUNT_PREFIX + id)
            .remove(KEY_LAST_RESULT_PREFIX + id)
            .remove(KEY_LAST_RESULT_OK_PREFIX + id);
        editor.commit();
    }

    /** Returns true once ~/.hushlogin has been created successfully. */
    public static boolean isHushLoginInitialized(@NonNull Context context) {
        return getPrefs(context).getBoolean(KEY_HUSHLOGIN_INITIALIZED, false);
    }

    /** Records that ~/.hushlogin creation succeeded (call only on success). */
    public static void setHushLoginInitialized(@NonNull Context context, boolean initialized) {
        getPrefs(context).edit().putBoolean(KEY_HUSHLOGIN_INITIALIZED, initialized).commit();
    }

    /** Whether dangerous commands ask for confirmation before running. Defaults to on. */
    /**
     * While an agent CLI is running, soft-keyboard Enter inserts a newline (SHIFT + Enter sends).
     * Default on; see {@link BabyAgentInput}.
     */
    public static boolean isAgentEnterNewline(@NonNull Context context) {
        return getPrefs(context).getBoolean(KEY_AGENT_ENTER_NEWLINE, true);
    }

    public static void setAgentEnterNewline(@NonNull Context context, boolean enabled) {
        getPrefs(context).edit().putBoolean(KEY_AGENT_ENTER_NEWLINE, enabled).commit();
    }

    public static boolean isDangerConfirmEnabled(@NonNull Context context) {
        return getPrefs(context).getBoolean(KEY_DANGER_CONFIRM_ENABLED, true);
    }

    /**
     * Whether an installed AI CLI may suggest a session name from the (secret-masked)
     * first command. Defaults to on; the offline name is used either way.
     */
    public static boolean isAutoSessionNameAiEnabled(@NonNull Context context) {
        return getPrefs(context).getBoolean(KEY_AUTO_SESSION_NAME_AI, true);
    }

    public static void setAutoSessionNameAiEnabled(@NonNull Context context, boolean enabled) {
        getPrefs(context).edit().putBoolean(KEY_AUTO_SESSION_NAME_AI, enabled).commit();
    }

    public static void setDangerConfirmEnabled(@NonNull Context context, boolean enabled) {
        getPrefs(context).edit().putBoolean(KEY_DANGER_CONFIRM_ENABLED, enabled).commit();
    }

    /**
     * The user's dangerous-command patterns (one per line in storage), or the
     * built-in defaults from {@link BabyActionCatalog} while unset. Editable
     * from Settings; matching rules live in BabyActionCatalog.assessDanger.
     */
    @NonNull
    public static java.util.List<String> getDangerPatterns(@NonNull Context context) {
        String raw = getPrefs(context).getString(KEY_DANGER_PATTERNS, null);
        if (raw == null || raw.trim().isEmpty()) {
            return BabyActionCatalog.defaultDangerPatterns();
        }
        java.util.List<String> patterns = new java.util.ArrayList<>();
        for (String line : raw.split("\n")) {
            String pattern = line.trim();
            if (!pattern.isEmpty() && !patterns.contains(pattern)) patterns.add(pattern);
        }
        // A blank save must not drop the built-in words. An empty list
        // means "use the defaults", the same as never having saved one.
        if (patterns.isEmpty()) return BabyActionCatalog.defaultDangerPatterns();
        return patterns;
    }

    public static void setDangerPatterns(
        @NonNull Context context,
        @NonNull java.util.List<String> patterns
    ) {
        if (patterns.isEmpty()) {
            resetDangerPatterns(context);
            return;
        }
        getPrefs(context).edit()
            .putString(KEY_DANGER_PATTERNS, android.text.TextUtils.join("\n", patterns))
            .commit();
    }

    /** True when the user has saved their own non-empty pattern list. */
    public static boolean hasCustomDangerPatterns(@NonNull Context context) {
        String raw = getPrefs(context).getString(KEY_DANGER_PATTERNS, null);
        return raw != null && !raw.trim().isEmpty();
    }

    /** Drops the user's pattern list, returning to the built-in defaults. */
    public static void resetDangerPatterns(@NonNull Context context) {
        getPrefs(context).edit().remove(KEY_DANGER_PATTERNS).commit();
    }

    /**
     * Returns true if system animations are enabled (animator_duration_scale > 0).
     */
    public static boolean areAnimationsEnabled(@NonNull Context context) {
        try {
            float scale = Settings.Global.getFloat(
                context.getContentResolver(),
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1.0f
            );
            return scale > 0f;
        } catch (Exception ignored) {
            return true;
        }
    }
}
