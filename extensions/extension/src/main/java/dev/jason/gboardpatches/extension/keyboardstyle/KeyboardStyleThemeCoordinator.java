package dev.jason.gboardpatches.extension.keyboardstyle;

import android.content.Context;
import android.content.SharedPreferences;

import dev.jason.gboardpatches.extension.flagsettings.GboardFlagRuntimeContext;
import dev.jason.gboardpatches.extension.frostedglass.GboardFrostedGlassSettings;
import dev.jason.gboardpatches.extension.settings.GboardPatchesSettings;

/**
 * Coordinates C0 keyboard styles with Gboard's native/imported themes without mutating the user's
 * {@code additional_keyboard_theme} or {@code enable_key_border} preferences.
 *
 * <p>{@link KeyboardStyle#NATIVE} and {@link KeyboardStyle#FROSTED_GLASS} preserve the user's
 * chosen native or imported ZIP theme verbatim. Full-surface styles
 * ({@link KeyboardStyle#EXPRESSIVE_KEYBOARD}, {@link KeyboardStyle#MATERIAL3_EXPRESSIVE},
 * {@link KeyboardStyle#IOS_STYLE}, and {@link KeyboardStyle#THEME_BUILDER}) neutralize the native
 * theme at runtime so stock Material 3 keytops provide a clean base.</p>
 */
public final class KeyboardStyleThemeCoordinator {
    /** Gboard 18.8.3 string resource ID for {@code enable_key_border}. */
    public static final int RES_ENABLE_KEY_BORDER = 0x7f140958;

    private KeyboardStyleThemeCoordinator() {
    }

    /** Hook entry point from {@code Lrrp;->a(Landroid/content/Context;Z)Lrrp;}. */
    public static boolean shouldNeutralizeNativeTheme(Context context) {
        try {
            SharedPreferences prefs = resolvePreferences(context);
            return shouldNeutralizeNativeTheme(prefs);
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static boolean shouldNeutralizeNativeTheme(SharedPreferences prefs) {
        if (prefs == null) {
            return false;
        }
        KeyboardStyle active = KeyboardStyleSettings.effective(
                prefs, GboardFrostedGlassSettings.readEnabled(prefs));
        return shouldNeutralize(active);
    }

    public static boolean shouldNeutralize(KeyboardStyle style) {
        if (style == null) {
            return false;
        }
        return style == KeyboardStyle.EXPRESSIVE_KEYBOARD
                || style == KeyboardStyle.MATERIAL3_EXPRESSIVE
                || style == KeyboardStyle.IOS_STYLE
                || style == KeyboardStyle.THEME_BUILDER;
    }

    /**
     * Normalizes {@code enable_key_border} to {@code true} in memory while a full-surface style
     * is active so stock keytop containers are consistently present, leaving the persisted Gboard
     * preference untouched for {@link KeyboardStyle#NATIVE}.
     */
    public static boolean applyResourceBooleanPreference(int resId, boolean stock) {
        if (resId != RES_ENABLE_KEY_BORDER || stock) {
            return stock;
        }
        try {
            SharedPreferences prefs = GboardFlagRuntimeContext.preferencesOrNull();
            if (shouldNeutralizeNativeTheme(prefs)) {
                return true;
            }
        } catch (Throwable ignored) {
        }
        return stock;
    }

    private static SharedPreferences resolvePreferences(Context context) {
        if (context != null) {
            try {
                SharedPreferences prefs = GboardPatchesSettings.preferences(context);
                if (prefs != null) {
                    return prefs;
                }
            } catch (Throwable ignored) {
            }
        }
        return GboardFlagRuntimeContext.preferencesOrNull();
    }
}
