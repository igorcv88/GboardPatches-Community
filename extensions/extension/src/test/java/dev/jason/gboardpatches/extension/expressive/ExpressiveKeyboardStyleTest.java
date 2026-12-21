package dev.jason.gboardpatches.extension.expressive;

import android.content.Context;
import android.content.SharedPreferences;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import dev.jason.gboardpatches.extension.frostedglass.GboardFrostedGlassSettings;
import dev.jason.gboardpatches.extension.keyboardstyle.KeyboardStyle;
import dev.jason.gboardpatches.extension.keyboardstyle.KeyboardStyleSettings;
import dev.jason.gboardpatches.extension.settings.GboardPatchesSettings;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, manifest = Config.NONE)
public class ExpressiveKeyboardStyleTest {
    private Context context;
    private SharedPreferences prefs;

    @Before
    public void setUp() {
        context = RuntimeEnvironment.getApplication();
        prefs = GboardPatchesSettings.preferences(context);
        prefs.edit().clear().commit();
    }

    @Test
    public void disabledByDefaultAndExclusiveWithOtherStyles() {
        assertFalse(ExpressiveSettings.readEnabled(prefs));

        ExpressiveSettings.setEnabled(prefs, true);
        assertTrue(ExpressiveSettings.readEnabled(prefs));
        assertEquals(KeyboardStyle.EXPRESSIVE_KEYBOARD, KeyboardStyleSettings.explicit(prefs));
        assertFalse(GboardFrostedGlassSettings.readEnabled(prefs));

        KeyboardStyleSettings.write(prefs.edit(), KeyboardStyle.FROSTED_GLASS);
        assertFalse(ExpressiveSettings.readEnabled(prefs));

        KeyboardStyleSettings.write(prefs.edit(), KeyboardStyle.NATIVE);
        assertFalse(ExpressiveSettings.readEnabled(prefs));
    }

    @Test
    public void turningOffReturnsToNative() {
        ExpressiveSettings.setEnabled(prefs, true);
        ExpressiveSettings.setEnabled(prefs, false);
        assertFalse(ExpressiveSettings.readEnabled(prefs));
        assertEquals(KeyboardStyle.NATIVE, KeyboardStyleSettings.explicit(prefs));
    }
}
