package dev.jason.gboardpatches.extension.frostedglass;

import android.app.Activity;
import android.graphics.drawable.Drawable;
import android.os.Looper;
import android.view.Window;
import android.widget.FrameLayout;
import dev.jason.gboardpatches.extension.settings.GboardPatchesSettings;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.annotation.RealObject;
import java.time.Duration;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=33,manifest=Config.NONE,shadows={GboardFrostedGlassRuntimeTest.BlurWindow.class,GboardFrostedGlassRuntimeTest.BlurManager.class})
public class GboardFrostedGlassRuntimeTest {
    @Test public void opacitySeparatesExpressionFillsFromCandidatesAndTabSelection() {
        org.junit.Assert.assertEquals(0, GboardFrostedGlassRuntime.targetKinds(".keytop.for-candidate-key"));
        org.junit.Assert.assertEquals(2, GboardFrostedGlassRuntime.targetKinds(".expression-search-box"));
        org.junit.Assert.assertEquals(2, GboardFrostedGlassRuntime.targetKinds(".side-frame-button"));
        org.junit.Assert.assertEquals(18, GboardFrostedGlassRuntime.targetKinds(".scrollable-expression-tab"));
    }
    @Test public void softwarePreviewSkipsHardwareBlurWithOrWithoutOriginal() {
        android.graphics.Canvas canvas = new android.graphics.Canvas();
        int[] draws = {0};
        Drawable original = new android.graphics.drawable.ColorDrawable() {
            @Override public void draw(android.graphics.Canvas c) { draws[0]++; }
        };
        Drawable blur = new android.graphics.drawable.ColorDrawable() {
            @Override public void draw(android.graphics.Canvas c) { fail("hardware blur"); }
        };
        GboardFrostedGlassRuntime.localLayers(original, blur).draw(canvas);
        GboardFrostedGlassRuntime.localLayers(null, blur).draw(canvas);
        assertEquals(1, draws[0]);
    }

    @Test public void expressionFooterOpacityExcludesTabAccents() {
        assertTrue(GboardFrostedGlassRuntime.isThemeSurfaceTag(".navbar.for-expression-footer"));
        assertTrue(GboardFrostedGlassRuntime.isThemeSurfaceTag(".navbar.for-expression-footer.dark"));
        assertFalse(GboardFrostedGlassRuntime.isThemeSurfaceTag(".navbar.for-expression-footer-extra"));
        assertFalse(GboardFrostedGlassRuntime.isThemeSurfaceTag(".scrollable-expression-tab.selected"));
    }

    @Implements(className="android.view.WindowManagerImpl",isInAndroidSdk=false)
    public static class BlurManager extends org.robolectric.shadows.ShadowWindowManagerImpl {
        @Implementation protected boolean isCrossWindowBlurEnabled() { return true; }
    }
    @Implements(className="com.android.internal.policy.PhoneWindow",isInAndroidSdk=false)
    public static class BlurWindow extends org.robolectric.shadows.ShadowPhoneWindow {
        @RealObject Window window;
        int blurWrites,clearWrites,backgroundWrites;
        @Implementation public void setBackgroundBlurRadius(int radius) {
            if(radius==0)clearWrites++;else blurWrites++;
        }
        @Implementation public void setBackgroundDrawable(Drawable background) {
            backgroundWrites++; window.getDecorView().setBackground(background);
        }
    }
    @Test public void repeatedSchedulesCoalesceAndUnchangedBlurDoesNotClearOrRebuild() {
        Activity activity=Robolectric.buildActivity(Activity.class).setup().get();
        GboardPatchesSettings.preferences(activity).edit().putBoolean(GboardFrostedGlassSettings.PREF_KEY_ENABLED,true).apply();
        Window window=activity.getWindow();
        FrameLayout keyboard=new FrameLayout(activity); keyboard.setTag(".keyboard-base-area.keyboard-outline");
        activity.setContentView(keyboard);
        window.getDecorView().layout(0,0,320,160);
        BlurWindow shadow=org.robolectric.shadow.api.Shadow.extract(window);
        shadow.blurWrites=shadow.clearWrites=shadow.backgroundWrites=0;
        for(int i=0;i<100;i++)GboardFrostedGlassRuntime.afterConfigureWindow(window,false,false);
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(32));
        assertEquals(1,shadow.blurWrites); assertEquals(0,shadow.clearWrites);
        int backgrounds=shadow.backgroundWrites;
        for(int i=0;i<100;i++)GboardFrostedGlassRuntime.afterConfigureWindow(window,false,false);
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(32));
        assertEquals(1,shadow.blurWrites); assertEquals(0,shadow.clearWrites);
        assertEquals(backgrounds,shadow.backgroundWrites);
        GboardFrostedGlassRuntime.afterConfigureWindow(window,true,false);
        assertEquals(1,shadow.clearWrites);
    }
    @Test public void disablingDoesNotOverwriteAReplacementTheme() {
        Activity activity=Robolectric.buildActivity(Activity.class).setup().get();
        GboardPatchesSettings.preferences(activity).edit().putBoolean(GboardFrostedGlassSettings.PREF_KEY_ENABLED,true).apply();
        Window window=activity.getWindow();
        window.getDecorView().layout(0,0,320,160);
        GboardFrostedGlassRuntime.afterConfigureWindow(window,false,false);
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(32));
        BlurWindow shadow=org.robolectric.shadow.api.Shadow.extract(window);
        assertTrue(shadow.blurWrites > 0);
        Drawable replacement=new android.graphics.drawable.ColorDrawable(0xff432101);
        window.getDecorView().setBackground(replacement);
        GboardFrostedGlassRuntime.afterConfigureWindow(window,true,false);
        assertSame(replacement,window.getDecorView().getBackground());
    }
    @Test public void disablingCancelsPendingWorkAndRestoresWindowBackground() {
        Activity activity=Robolectric.buildActivity(Activity.class).setup().get();
        GboardPatchesSettings.preferences(activity).edit().putBoolean(GboardFrostedGlassSettings.PREF_KEY_ENABLED,true).apply();
        Window window=activity.getWindow(); Drawable original=window.getDecorView().getBackground();
        GboardFrostedGlassRuntime.afterConfigureWindow(window,false,false);
        GboardFrostedGlassRuntime.afterConfigureWindow(window,true,false);
        BlurWindow shadow=org.robolectric.shadow.api.Shadow.extract(window); shadow.blurWrites=0;
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(200));
        assertEquals(0,shadow.blurWrites); assertSame(original,window.getDecorView().getBackground());
    }
}
