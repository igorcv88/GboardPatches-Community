package dev.jason.gboardpatches.extension.keyboardstyle;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.content.SharedPreferences;
import android.view.MotionEvent;
import android.widget.FrameLayout;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;

import dev.jason.gboardpatches.extension.expressive.ExpressiveGlOverlayView;
import dev.jason.gboardpatches.extension.expressive.ExpressiveOverlayView;
import dev.jason.gboardpatches.extension.expressivelook.GboardExpressiveLookRuntime;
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
        GboardExpressiveLookRuntime.cleanup();
    }

    @After
    public void tearDown() {
        GboardExpressiveLookRuntime.cleanup();
        prefs.edit().clear().commit();
    }

    @Test
    public void themeCoordinatorNeutralizesOnlyFullSurfaceStyles() {
        assertFalse(KeyboardStyleThemeCoordinator.shouldNeutralize(KeyboardStyle.NATIVE));
        assertFalse(KeyboardStyleThemeCoordinator.shouldNeutralize(KeyboardStyle.FROSTED_GLASS));
        assertTrue(KeyboardStyleThemeCoordinator.shouldNeutralize(KeyboardStyle.EXPRESSIVE_KEYBOARD));
        assertTrue(KeyboardStyleThemeCoordinator.shouldNeutralize(KeyboardStyle.MATERIAL3_EXPRESSIVE));
        assertTrue(KeyboardStyleThemeCoordinator.shouldNeutralize(KeyboardStyle.IOS_STYLE));
        assertTrue(KeyboardStyleThemeCoordinator.shouldNeutralize(KeyboardStyle.THEME_BUILDER));
    }

    @Test
    public void expressiveOverlaysNeverInterceptTouchEvents() {
        MotionEvent down = MotionEvent.obtain(0L, 0L, MotionEvent.ACTION_DOWN, 10f, 10f, 0);
        try {
            ExpressiveOverlayView overlay = new ExpressiveOverlayView(context);
            ExpressiveGlOverlayView glOverlay = new ExpressiveGlOverlayView(context);
            assertFalse(overlay.dispatchTouchEvent(down));
            assertFalse(overlay.onTouchEvent(down));
            assertFalse(glOverlay.dispatchTouchEvent(down));
            assertFalse(glOverlay.onTouchEvent(down));
        } finally {
            down.recycle();
        }
    }

    @Test
    public void expressiveLookRestoresToolbarBackgroundOnDeactivate() {
        KeyboardStyleSettings.write(prefs.edit(), KeyboardStyle.MATERIAL3_EXPRESSIVE);
        FrameLayout toolbar = new FrameLayout(context) {
            // Simple name containing "Header" is matched by findToolbar.
        };
        FrameLayout headerContainer = new HeaderStubView(context);
        headerContainer.addView(toolbar);
        GboardExpressiveLookRuntime.onKeyboardView(headerContainer);
        assertTrue(headerContainer.getBackground() != null);

        KeyboardStyleSettings.write(prefs.edit(), KeyboardStyle.NATIVE);
        GboardExpressiveLookRuntime.onKeyboardView(headerContainer);
        assertNull(headerContainer.getBackground());
    }

    private static final class HeaderStubView extends FrameLayout {
        HeaderStubView(Context context) {
            super(context);
        }
    }
}
