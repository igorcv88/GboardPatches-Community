package dev.jason.gboardpatches.extension.themebuilder;

import android.content.Context;
import android.content.SharedPreferences;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import dev.jason.gboardpatches.extension.keyboardstyle.KeyboardStyle;
import dev.jason.gboardpatches.extension.keyboardstyle.KeyboardStyleSettings;
import dev.jason.gboardpatches.extension.settings.GboardPatchesSettings;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, manifest = Config.NONE)
public class ThemeBuilderStyleTest {
    private Context context;
    private SharedPreferences mainPrefs;

    @Before
    public void setUp() {
        context = RuntimeEnvironment.getApplication();
        mainPrefs = GboardPatchesSettings.preferences(context);
        mainPrefs.edit().clear().commit();
        context.getSharedPreferences(KeyboardThemeRuntime.PREFS, Context.MODE_PRIVATE)
                .edit().clear().commit();
    }

    @Test
    public void inactiveByDefaultAndExclusiveWithOtherStyles() {
        assertFalse(KeyboardThemeRuntime.isActive(context));

        KeyboardThemeRuntime.setEnabled(context, true);
        assertTrue(KeyboardThemeRuntime.isActive(context));
        assertEquals(KeyboardStyle.THEME_BUILDER, KeyboardStyleSettings.explicit(mainPrefs));

        KeyboardStyleSettings.write(mainPrefs.edit(), KeyboardStyle.FROSTED_GLASS);
        assertFalse(KeyboardThemeRuntime.isActive(context));

        KeyboardThemeRuntime.setEnabled(context, false);
        assertFalse(KeyboardThemeRuntime.isActive(context));
    }
}
