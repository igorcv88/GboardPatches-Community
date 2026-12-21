package dev.jason.gboardpatches.extension.iconpack;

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

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, manifest = Config.NONE)
public class KeyboardIconPackTest {
    private Context context;
    private SharedPreferences prefs;

    @Before
    public void setUp() {
        context = RuntimeEnvironment.getApplication();
        prefs = GboardPatchesSettings.preferences(context);
        prefs.edit().clear().commit();
        KeyboardIconPackRuntime.reload();
    }

    @Test
    public void independentOfKeyboardStyleSelection() {
        assertFalse(KeyboardIconPackRuntime.isEnabled(context));

        KeyboardIconPackRuntime.setEnabled(context, true);
        KeyboardStyleSettings.write(prefs.edit(), KeyboardStyle.NATIVE);
        assertTrue(KeyboardIconPackRuntime.isEnabled(context));

        KeyboardStyleSettings.write(prefs.edit(), KeyboardStyle.FROSTED_GLASS);
        assertTrue(KeyboardIconPackRuntime.isEnabled(context));

        KeyboardIconPackRuntime.setEnabled(context, false);
        assertFalse(KeyboardIconPackRuntime.isEnabled(context));
    }
}
