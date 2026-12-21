package dev.jason.gboardpatches.extension.keyboardstyle;

import android.content.SharedPreferences;

/**
 * The single "Keyboard style" preference (stored in the main Gboard Patches preference file, so
 * the backup covers it). Migration is implicit: while the key is absent, the style is derived
 * from the legacy per-style switches, so nobody's current look changes on update. Once the user
 * picks a style the key is written and wins.
 *
 * <p>Legacy switches are passed in because the style runtimes keep owning their own settings.</p>
 */
public final class KeyboardStyleSettings {
    public static final String PREF_KEY = "pref_keyboard_style";

    private KeyboardStyleSettings() {
    }

    /** The explicitly selected style, or null when the user never chose one. */
    public static KeyboardStyle explicit(SharedPreferences preferences) {
        if (preferences == null) {
            return null;
        }
        try {
            Object raw = preferences.getAll().get(PREF_KEY);
            return raw instanceof String ? KeyboardStyle.fromId((String) raw) : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    /**
     * Whether {@code style} may act. An explicit selection decides; with none, the style's own
     * legacy switch decides (the pre-selector behaviour).
     */
    public static boolean allows(SharedPreferences preferences, KeyboardStyle style) {
        KeyboardStyle selected = explicit(preferences);
        return selected == null || selected == style;
    }

    /** The style in effect, given what the legacy Frosted Glass switch says. */
    public static KeyboardStyle effective(SharedPreferences preferences, boolean legacyFrostedEnabled) {
        KeyboardStyle selected = explicit(preferences);
        if (selected != null) {
            return selected;
        }
        return legacyFrostedEnabled ? KeyboardStyle.FROSTED_GLASS : KeyboardStyle.NATIVE;
    }

    public static boolean write(SharedPreferences.Editor editor, KeyboardStyle style) {
        return editor.putString(PREF_KEY, style.id).commit();
    }
}
