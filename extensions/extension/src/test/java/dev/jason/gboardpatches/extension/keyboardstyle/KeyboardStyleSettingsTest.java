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
    }

    @Test
    public void migrationKeepsTheLookOfExistingUsers() {
        // Never chose a style: the legacy Frosted switch decides, nothing is written.
        assertNull(KeyboardStyleSettings.explicit(prefs));
        assertEquals(KeyboardStyle.NATIVE, KeyboardStyleSettings.effective(prefs, false));
        prefs.edit().putBoolean(GboardFrostedGlassSettings.PREF_KEY_ENABLED, true).commit();
        assertTrue(GboardFrostedGlassSettings.readEnabled(prefs));
        assertEquals(KeyboardStyle.FROSTED_GLASS, KeyboardStyleSettings.effective(prefs, true));
        assertFalse(prefs.contains(KeyboardStyleSettings.PREF_KEY));
    }

    @Test
    public void anotherSelectedStyleSilencesFrostedWithoutLosingItsSetting() {
        prefs.edit().putBoolean(GboardFrostedGlassSettings.PREF_KEY_ENABLED, true).commit();
        KeyboardStyleSettings.write(prefs.edit(), KeyboardStyle.NATIVE);
        assertFalse(GboardFrostedGlassSettings.readEnabled(prefs));
        assertTrue(prefs.getBoolean(GboardFrostedGlassSettings.PREF_KEY_ENABLED, false));
    }

    @Test
    public void frostedSwitchSelectsAndReleasesTheStyle() {
        assertTrue(GboardFrostedGlassSettings.writeEnabled(context, true));
        assertEquals(KeyboardStyle.FROSTED_GLASS, KeyboardStyleSettings.explicit(prefs));
        assertTrue(GboardFrostedGlassSettings.readEnabled(prefs));

        assertTrue(GboardFrostedGlassSettings.writeEnabled(context, false));
        assertEquals(KeyboardStyle.NATIVE, KeyboardStyleSettings.explicit(prefs));
        assertFalse(GboardFrostedGlassSettings.readEnabled(prefs));
    }

    @Test
    public void turningFrostedOffDoesNotTouchAnotherSelectedStyle() {
        KeyboardStyleSettings.write(prefs.edit(), KeyboardStyle.NATIVE);
        assertTrue(GboardFrostedGlassSettings.writeEnabled(context, false));
        assertEquals(KeyboardStyle.NATIVE, KeyboardStyleSettings.explicit(prefs));
    }

    @Test
    public void unknownStoredValueIsTreatedAsNoSelection() {
        prefs.edit().putString(KeyboardStyleSettings.PREF_KEY, "from-the-future").commit();
        assertNull(KeyboardStyleSettings.explicit(prefs));
    }
}
