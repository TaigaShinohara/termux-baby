package com.termux.view;

import android.content.Context;
import android.content.res.Configuration;
import android.os.Build;
import android.provider.Settings;
import android.view.inputmethod.InputMethodInfo;
import android.view.inputmethod.InputMethodManager;
import android.view.inputmethod.InputMethodSubtype;

import java.util.Locale;

/** Decides whether the user may type Japanese with the soft keyboard. */
final class JapaneseInput {

    private JapaneseInput() {}

    /**
     * True if Japanese is one of the device languages or is enabled in the current keyboard.
     * The currently active subtype is deliberately not used, since switching the language inside
     * a keyboard does not recreate the input connection.
     */
    static boolean isNeeded(Context context) {
        Configuration config = context.getResources().getConfiguration();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            for (int i = 0; i < config.getLocales().size(); i++)
                if (isJapanese(config.getLocales().get(i).getLanguage())) return true;
        } else if (isJapanese(config.locale.getLanguage())) {
            return true;
        }
        return isEnabledInCurrentKeyboard(context);
    }

    private static boolean isEnabledInCurrentKeyboard(Context context) {
        InputMethodManager manager = (InputMethodManager) context.getSystemService(Context.INPUT_METHOD_SERVICE);
        if (manager == null) return false;
        String currentId = Settings.Secure.getString(context.getContentResolver(), Settings.Secure.DEFAULT_INPUT_METHOD);
        for (InputMethodInfo info : manager.getEnabledInputMethodList()) {
            if (!info.getId().equals(currentId)) continue;
            for (InputMethodSubtype subtype : manager.getEnabledInputMethodSubtypeList(info, true)) {
                String tag = Build.VERSION.SDK_INT >= Build.VERSION_CODES.N ? subtype.getLanguageTag() : "";
                if (isJapanese(tag.isEmpty() ? subtype.getLocale() : tag)) return true;
            }
        }
        return false;
    }

    /** Accepts a language code or tag such as "ja", "ja-JP" or "ja_JP". */
    static boolean isJapanese(String languageTag) {
        if (languageTag == null) return false;
        return languageTag.toLowerCase(Locale.ROOT).split("[-_]", 2)[0].equals("ja");
    }
}
