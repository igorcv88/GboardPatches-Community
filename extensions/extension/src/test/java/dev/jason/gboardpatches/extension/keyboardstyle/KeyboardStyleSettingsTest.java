package dev.jason.gboardpatches.extension.keyboardstyle;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.content.SharedPreferences;
import dev.jason.gboardpatches.extension.frostedglass.GboardFrostedGlassSettings;
import dev.jason.gboardpatches.extension.settings.GboardPatchesSettings;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, manifest = Config.NONE)
public final class KeyboardStyleSettingsTest {
    private Context context;
    private SharedPreferences prefs;

    @Before
    public void setUp() {
        context = RuntimeEnvironment.getApplication();
        prefs = GboardPatchesSettings.preferences(context);
        prefs.edit().clear().commit();
        StyleDeprecationMigrator.resetForTesting();
    }

    @Test
    public void frostedGlassIsIndependentOfKeyboardStyleSelection() {
        assertNull(KeyboardStyleSettings.explicit(prefs));
        assertEquals(KeyboardStyle.NATIVE, KeyboardStyleSettings.effective(prefs, false));

        assertTrue(GboardFrostedGlassSettings.writeEnabled(context, true));
        assertTrue(GboardFrostedGlassSettings.readEnabled(prefs));
        assertEquals(KeyboardStyle.NATIVE, KeyboardStyleSettings.effective(prefs, true));

        KeyboardStyleSettings.write(prefs.edit(), KeyboardStyle.THEME_BUILDER);
        assertTrue(GboardFrostedGlassSettings.readEnabled(prefs));

        assertTrue(GboardFrostedGlassSettings.writeEnabled(context, false));
        assertFalse(GboardFrostedGlassSettings.readEnabled(prefs));
        assertEquals(KeyboardStyle.THEME_BUILDER, KeyboardStyleSettings.explicit(prefs));
    }

    @Test
    public void migratesDiscontinuedStylesToNativeWithoutTouchingUserTheme() {
        prefs.edit()
                .putString(KeyboardStyleSettings.PREF_KEY, "expressive_keyboard")
                .putBoolean(StyleDeprecationMigrator.LEGACY_PREF_EXPRESSIVE_KEYBOARD, true)
                .putString("additional_keyboard_theme", "custom_rboard.zip")
                .commit();

        StyleDeprecationMigrator.migrateIfNeeded(prefs);

        assertEquals(KeyboardStyle.NATIVE, KeyboardStyleSettings.explicit(prefs));
        assertFalse(prefs.getBoolean(StyleDeprecationMigrator.LEGACY_PREF_EXPRESSIVE_KEYBOARD, true));
        assertEquals("custom_rboard.zip", prefs.getString("additional_keyboard_theme", null));
        assertTrue(prefs.getBoolean(StyleDeprecationMigrator.PREF_MIGRATION_DONE, false));
    }

    @Test
    public void migratesLegacyFrostedStyleSelectionIntoIndependentToggle() {
        prefs.edit()
                .putString(KeyboardStyleSettings.PREF_KEY, "frosted")
                .commit();

        StyleDeprecationMigrator.migrateIfNeeded(prefs);

        assertEquals(KeyboardStyle.NATIVE, KeyboardStyleSettings.explicit(prefs));
        assertTrue(GboardFrostedGlassSettings.readEnabled(prefs));
    }

    @Test
    public void unknownStoredValueIsTreatedAsNoSelection() {
        prefs.edit().putString(KeyboardStyleSettings.PREF_KEY, "from-the-future").commit();
        assertNull(KeyboardStyleSettings.explicit(prefs));
    }
}
