package dev.jason.gboardpatches.extension.keyboardstyle;

import android.content.Context;
import android.content.SharedPreferences;

import dev.jason.gboardpatches.extension.frostedglass.GboardFrostedGlassSettings;
import dev.jason.gboardpatches.extension.settings.GboardPatchesSettings;

/**
 * One-time deterministic preference migrator for styles discontinued after build 173
 * ({@code expressive_keyboard}, {@code material3_expressive}, {@code ios_style}) and for
 * decoupling {@code frosted} from {@code pref_keyboard_style} into an independent surface effect.
 *
 * <p>Never touches Gboard's {@code additional_keyboard_theme}, {@code enable_key_border}, or
 * imported Rboard/custom ZIP themes.</p>
 */
public final class StyleDeprecationMigrator {
    public static final String PREF_MIGRATION_DONE = "pref_post173_style_migration_done";

    static final String LEGACY_STYLE_FROSTED = "frosted";
    static final String LEGACY_STYLE_EXPRESSIVE_KEYBOARD = "expressive_keyboard";
    static final String LEGACY_STYLE_MATERIAL3_EXPRESSIVE = "material3_expressive";
    static final String LEGACY_STYLE_IOS = "ios_style";

    static final String LEGACY_PREF_EXPRESSIVE_KEYBOARD = "pref_expressive_keyboard_enabled";
    static final String LEGACY_PREF_EXPRESSIVE_LOOK = "pref_expressive_look_enabled";
    static final String LEGACY_PREF_IOS_STYLE = "pref_ios_style_enabled";

    private static volatile boolean migratedInProcess;

    private StyleDeprecationMigrator() {
    }

    public static void migrateIfNeeded(Context context) {
        if (migratedInProcess || context == null) {
            return;
        }
        try {
            if (!dev.jason.gboardpatches.extension.flagsettings.GboardFlagRuntimeContext
                    .isUserUnlocked(context)) {
                return;
            }
            SharedPreferences prefs = GboardPatchesSettings.preferences(context);
            migrateIfNeeded(prefs);
        } catch (Throwable ignored) {
        }
    }

    public static void migrateIfNeeded(SharedPreferences prefs) {
        if (prefs == null) {
            return;
        }
        try {
            if (prefs.getBoolean(PREF_MIGRATION_DONE, false)) {
                migratedInProcess = true;
                return;
            }
            String rawStyle = prefs.getString(KeyboardStyleSettings.PREF_KEY, null);
            SharedPreferences.Editor editor = prefs.edit();
            if (LEGACY_STYLE_EXPRESSIVE_KEYBOARD.equals(rawStyle)
                    || LEGACY_STYLE_MATERIAL3_EXPRESSIVE.equals(rawStyle)
                    || LEGACY_STYLE_IOS.equals(rawStyle)) {
                editor.putString(KeyboardStyleSettings.PREF_KEY, KeyboardStyle.NATIVE.id);
                editor.putBoolean(LEGACY_PREF_EXPRESSIVE_KEYBOARD, false);
                editor.putBoolean(LEGACY_PREF_EXPRESSIVE_LOOK, false);
                editor.putBoolean(LEGACY_PREF_IOS_STYLE, false);
            } else if (LEGACY_STYLE_FROSTED.equals(rawStyle)) {
                // Keep Frosted Glass active as an independent surface effect over the user's theme.
                editor.putBoolean(GboardFrostedGlassSettings.PREF_KEY_ENABLED, true);
                editor.putString(KeyboardStyleSettings.PREF_KEY, KeyboardStyle.NATIVE.id);
            } else {
                // Clear legacy discontinued toggles if present without altering user theme/frosted.
                if (prefs.contains(LEGACY_PREF_EXPRESSIVE_KEYBOARD)) {
                    editor.putBoolean(LEGACY_PREF_EXPRESSIVE_KEYBOARD, false);
                }
                if (prefs.contains(LEGACY_PREF_EXPRESSIVE_LOOK)) {
                    editor.putBoolean(LEGACY_PREF_EXPRESSIVE_LOOK, false);
                }
                if (prefs.contains(LEGACY_PREF_IOS_STYLE)) {
                    editor.putBoolean(LEGACY_PREF_IOS_STYLE, false);
                }
            }
            editor.putBoolean(PREF_MIGRATION_DONE, true);
            editor.commit();
            migratedInProcess = true;
        } catch (Throwable ignored) {
        }
    }

    static void resetForTesting() {
        migratedInProcess = false;
    }
}
