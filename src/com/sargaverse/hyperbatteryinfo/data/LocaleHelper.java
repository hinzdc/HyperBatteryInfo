package com.sargaverse.hyperbatteryinfo.data;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;

import java.util.Locale;

/**
 * LocaleHelper - Applies the user-selected app language ("system" = follow device language).
 */
public final class LocaleHelper {

    public static final String KEY_LANGUAGE = "app_language";
    public static final String LANG_SYSTEM = "system";

    /** {tag, native label} pairs shown in the language dropdown. */
    public static final String[][] LANGUAGES = {
            {LANG_SYSTEM, ""},
            {"en", "English"},
            {"id", "Bahasa Indonesia"},
            {"zh-CN", "简体中文"},
            {"zh-TW", "繁體中文"},
            {"ja", "日本語"},
            {"ko", "한국어"},
            {"es", "Español"},
            {"pt", "Português"},
            {"fr", "Français"},
            {"de", "Deutsch"},
            {"ar", "العربية"},
            {"hi", "हिन्दी"}
    };

    private LocaleHelper() {}

    public static String getSavedLanguage(SharedPreferences prefs) {
        String v = prefs.getString(KEY_LANGUAGE, LANG_SYSTEM);
        return v == null ? LANG_SYSTEM : v;
    }

    public static Context wrap(Context base) {
        try {
            SharedPreferences prefs = base.getSharedPreferences(AppSettingsManager.PREFS_NAME, Context.MODE_PRIVATE);
            String tag = getSavedLanguage(prefs);
            if (LANG_SYSTEM.equals(tag)) return base;
            Locale locale = Locale.forLanguageTag(tag);
            Locale.setDefault(locale);
            Configuration cfg = new Configuration(base.getResources().getConfiguration());
            cfg.setLocale(locale);
            cfg.setLayoutDirection(locale);
            return base.createConfigurationContext(cfg);
        } catch (Throwable t) {
            return base;
        }
    }
}
