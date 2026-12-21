package dev.jason.gboardpatches.extension.expressivelook;

import android.content.Context;
import android.content.SharedPreferences;
import android.view.View;

import org.junit.After;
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
public class GboardExpressiveLookRuntimeTest {
    private Context context;
    private SharedPreferences prefs;

    @Before
    public void setUp() {
        context = RuntimeEnvironment.getApplication();
        prefs = GboardPatchesSettings.preferences(context);
        prefs.edit().clear().commit();
        GboardExpressiveLookRuntime.cleanup();
    }

    @After
    public void tearDown() {
        GboardExpressiveLookRuntime.cleanup();
    }

    @Test
    public void inactiveUnlessMaterial3ExpressiveIsSelected() {
        assertFalse(GboardExpressiveLookRuntime.isActive(context));
        KeyboardStyleSettings.write(prefs.edit(), KeyboardStyle.NATIVE);
        assertFalse(GboardExpressiveLookRuntime.isActive(context));
        KeyboardStyleSettings.write(prefs.edit(), KeyboardStyle.FROSTED_GLASS);
        assertFalse(GboardExpressiveLookRuntime.isActive(context));
        KeyboardStyleSettings.write(prefs.edit(), KeyboardStyle.MATERIAL3_EXPRESSIVE);
        assertTrue(GboardExpressiveLookRuntime.isActive(context));
    }

    @Test
    public void companionWidgetUntouchedWhenInactiveAndElevatedWhenActive() {
        View widget = new View(context);
        widget.setElevation(0f);
        GboardExpressiveLookRuntime.onCompanionWidget(widget);
        assertEquals(0f, widget.getElevation(), 0.01f);

        KeyboardStyleSettings.write(prefs.edit(), KeyboardStyle.MATERIAL3_EXPRESSIVE);
        GboardExpressiveLookRuntime.onCompanionWidget(widget);
        assertEquals(8f, widget.getElevation(), 0.01f);
    }

    @Test
    public void keyScaleResetsWhenStyleDeactivatedAndNeverMutatesSoftKeyBounds() {
        android.widget.FrameLayout key = new android.widget.FrameLayout(context);
        View label = new View(context);
        label.setScaleX(0.9f);
        label.setScaleY(0.9f);
        key.addView(label);
        GboardExpressiveLookRuntime.onSoftKeyPressed(key, true);
        assertEquals(1f, key.getScaleX(), 0.01f);
        assertEquals(1f, key.getScaleY(), 0.01f);
        assertEquals(1f, label.getScaleX(), 0.01f);
        assertEquals(1f, label.getScaleY(), 0.01f);
    }
}
