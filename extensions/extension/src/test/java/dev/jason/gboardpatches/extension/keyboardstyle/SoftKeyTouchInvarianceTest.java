package dev.jason.gboardpatches.extension.keyboardstyle;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.content.SharedPreferences;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;

import dev.jason.gboardpatches.extension.settings.GboardPatchesSettings;

@RunWith(RobolectricTestRunner.class)
public final class SoftKeyTouchInvarianceTest {
    private Context context;
    private SharedPreferences prefs;

    @Before
    public void setUp() {
        context = RuntimeEnvironment.getApplication();
        prefs = GboardPatchesSettings.preferences(context);
        prefs.edit().clear().commit();
        StyleDeprecationMigrator.resetForTesting();
    }

    @After
    public void tearDown() {
        prefs.edit().clear().commit();
        StyleDeprecationMigrator.resetForTesting();
    }

    @Test
    public void themeCoordinatorNeutralizesOnlyThemeBuilder() {
        assertFalse(KeyboardStyleThemeCoordinator.shouldNeutralize(null));
        assertFalse(KeyboardStyleThemeCoordinator.shouldNeutralize(KeyboardStyle.NATIVE));
        assertTrue(KeyboardStyleThemeCoordinator.shouldNeutralize(KeyboardStyle.THEME_BUILDER));
    }
}
