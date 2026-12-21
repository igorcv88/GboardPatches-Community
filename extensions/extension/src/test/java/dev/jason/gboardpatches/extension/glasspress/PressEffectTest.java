package dev.jason.gboardpatches.extension.glasspress;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import dev.jason.gboardpatches.extension.settings.GboardPatchesSettings;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, manifest = Config.NONE)
public class PressEffectTest {
    private Context context;
    private SharedPreferences prefs;

    @Before
    public void setUp() {
        context = RuntimeEnvironment.getApplication();
        prefs = GboardPatchesSettings.preferences(context);
        prefs.edit().clear().commit();
        PressEffect.clearStatesForTesting();
    }

    @After
    public void tearDown() {
        PressEffect.clearStatesForTesting();
    }

    @Test
    public void disabledByDefaultAndSafeOnTouchAndDraw() {
        assertFalse(PressEffect.isEnabled(context));
        View view = new View(context);
        long now = SystemClock.uptimeMillis();
        MotionEvent down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, 10f, 10f, 0);
        PressEffect.onTouch(view, down);
        PressEffect.draw(view, new Canvas());
        down.recycle();

        prefs.edit().putBoolean(PressEffect.PREF_ENABLED, true).commit();
        assertTrue(PressEffect.isEnabled(context));
        MotionEvent down2 = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, 10f, 10f, 0);
        PressEffect.onTouch(view, down2);
        PressEffect.draw(view, new Canvas());
        MotionEvent up = MotionEvent.obtain(now, now + 20, MotionEvent.ACTION_UP, 10f, 10f, 0);
        PressEffect.onTouch(view, up);
        down2.recycle();
        up.recycle();
    }
}
