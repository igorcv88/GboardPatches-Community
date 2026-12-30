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
    @Test public void idleExpressionTabKeepsTheThemeTranslucency() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        android.graphics.drawable.ColorDrawable selected =
                new android.graphics.drawable.ColorDrawable(0x4CFFFFFF);
        android.graphics.drawable.ColorDrawable idle =
                new android.graphics.drawable.ColorDrawable(0x1AFFFFFF);
        android.graphics.drawable.StateListDrawable tab =
                new android.graphics.drawable.StateListDrawable();
        tab.addState(new int[]{android.R.attr.state_selected}, selected);
        tab.addState(new int[0], idle);
        android.view.View view = new android.view.View(activity);
        view.setBackground(tab);
        GboardFrostedGlassRuntime.State state =
                new GboardFrostedGlassRuntime.State(activity.getWindow());
        state.customKeyOpacity = 230;
        // Repeated layout passes must not compound the fade.
        for (int i = 0; i < 3; i++) {
            GboardFrostedGlassRuntime.applyIdleFillOpacity(view, tab, state);
        }
        assertEquals(0x17FFFFFF, idle.getColor());
        assertEquals(0x4CFFFFFF, selected.getColor());
        state.customKeyOpacity = 128;
        GboardFrostedGlassRuntime.applyIdleFillOpacity(view, tab, state);
        assertEquals(0x0DFFFFFF, idle.getColor());

        // An opaque fill still follows the key opacity exactly.
        android.graphics.drawable.ColorDrawable opaque =
                new android.graphics.drawable.ColorDrawable(0xFF202124);
        GboardFrostedGlassRuntime.applyIdleFillOpacity(view, opaque, state);
        assertEquals(0x80202124, opaque.getColor());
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
        // Second Toolbar: the collapse control must receive panel opacity like its sibling surface.
        assertTrue(GboardFrostedGlassRuntime.isThemeSurfaceTag("community.fixed.collapse.keyboard-header-area"));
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

    @Test public void recycledClipboardAndSuggestionSurfacesAreNotKeyOpacityTargets() {
        // Grid items are bound lazily and recycled by the host, outside the decor layout pass
        // that applies key opacity. They stay theme-owned so one list cannot mix both looks.
        assertEquals(0, GboardFrostedGlassRuntime.targetKinds(".keyboard-clipboard-item"));
        assertEquals(0, GboardFrostedGlassRuntime.targetKinds(".keyboard-clipboard-item.dark"));
        assertEquals(0, GboardFrostedGlassRuntime.targetKinds(".bg-chip-item-suggestion"));
        assertEquals(0, GboardFrostedGlassRuntime.targetKinds(".bg-chip-item-suggestion.dark"));
        assertEquals(0, GboardFrostedGlassRuntime.targetKinds(".bg-chip-item-suggestion-widget"));
        // Real keycaps and pills keep following the key opacity.
        assertEquals(2, GboardFrostedGlassRuntime.targetKinds(".keytop"));
        assertEquals(2, GboardFrostedGlassRuntime.targetKinds(".access-point-item-background"));
        assertEquals(2, GboardFrostedGlassRuntime.targetKinds(".expression-search-box"));
    }

    @Test public void keyOpacityDoesNotRewriteTranslucentClipboardCardAndChipFills() {
        Activity activity=Robolectric.buildActivity(Activity.class).setup().get();
        // Write through the store the runtime reads; its application context is cached statically.
        android.content.SharedPreferences.Editor editor=
                dev.jason.gboardpatches.extension.flagsettings.GboardFlagRuntimeContext.preferencesOrNull().edit();
        editor.putBoolean(GboardFrostedGlassSettings.PREF_KEY_ENABLED,true)
                .putString(GboardFrostedGlassSettings.PREF_KEY_KEY_TRANSPARENCY_MODE,
                        GboardFrostedGlassSettings.TRANSPARENCY_MODE_CUSTOM)
                .putInt(GboardFrostedGlassSettings.PREF_KEY_KEY_CUSTOM_OPACITY,20).apply();
        // 20% transparency => key alpha 204.
        assertEquals(204,GboardFrostedGlassSettingsRuntime.customKeyOpacity());
        final int faintWhite=0x1affffff;
        FrameLayout keyboard=new FrameLayout(activity); keyboard.setTag(".keyboard-base-area.keyboard-outline");
        android.view.View card=tagged(activity,".keyboard-clipboard-item",faintWhite);
        android.view.View chip=tagged(activity,".bg-chip-item-suggestion",faintWhite);
        android.view.View widget=tagged(activity,".bg-chip-item-suggestion-widget",faintWhite);
        android.view.View key=tagged(activity,".keytop",faintWhite);
        for(android.view.View v:new android.view.View[]{card,chip,widget,key}) keyboard.addView(v);
        activity.setContentView(keyboard);
        Window window=activity.getWindow();
        window.getDecorView().layout(0,0,320,160);
        GboardFrostedGlassRuntime.afterConfigureWindow(window,false,false);
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(32));
        assertEquals("clipboard card keeps its theme fill",faintWhite,colorOf(card));
        assertEquals("contextual suggestion keeps its theme fill",faintWhite,colorOf(chip));
        assertEquals("suggestion widget keeps its theme fill",faintWhite,colorOf(widget));
        assertEquals("a real keytop still follows key opacity",0xccffffff,colorOf(key));
    }

    private static android.view.View tagged(android.content.Context context,String tag,int color) {
        android.view.View view=new android.view.View(context);
        view.setTag(tag);
        view.setBackground(new android.graphics.drawable.ColorDrawable(color));
        return view;
    }

    private static int colorOf(android.view.View view) {
        return ((android.graphics.drawable.ColorDrawable)view.getBackground()).getColor();
    }

    // --- Frosted Glass geometry: one coherent corner shape for the window blur surface ---

    private static final String DOCKED_TAG=".keyboard-base-area.keyboard-outline";
    private static final String FLOATING_TAG=".keyboard-base-area";

    private static android.content.SharedPreferences runtimePrefs() {
        return dev.jason.gboardpatches.extension.flagsettings.GboardFlagRuntimeContext.preferencesOrNull();
    }

    /** Applies the public-path blur to a keyboard root and returns the window background it installed. */
    private static android.graphics.drawable.GradientDrawable applyAndReadWindowBackground(
            Activity activity, String rootTag, Drawable rootBackground) {
        runtimePrefs().edit().putBoolean(GboardFrostedGlassSettings.PREF_KEY_ENABLED,true).apply();
        FrameLayout keyboard=new FrameLayout(activity); keyboard.setTag(rootTag);
        if(rootBackground!=null) keyboard.setBackground(rootBackground);
        activity.setContentView(keyboard);
        Window window=activity.getWindow();
        window.getDecorView().layout(0,0,320,160);
        GboardFrostedGlassRuntime.afterConfigureWindow(window,false,false);
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(32));
        Drawable installed=window.getDecorView().getBackground();
        assertTrue("window blur background installed",installed instanceof android.graphics.drawable.GradientDrawable);
        return (android.graphics.drawable.GradientDrawable) installed;
    }

    private static float[] cornerPx(android.graphics.drawable.GradientDrawable drawable) {
        float[] radii=drawable.getCornerRadii();
        if(radii==null){ float r=drawable.getCornerRadius(); return new float[]{r,r,r,r}; }
        return new float[]{radii[0],radii[2],radii[4],radii[6]};
    }

    @Test public void dockedRectangularKeyboardWithoutRoundedPanelKeepsRectangularBlurSurface() {
        Activity activity=Robolectric.buildActivity(Activity.class).setup().get();
        dev.jason.gboardpatches.extension.roundedkeyboard.GboardRoundedKeyboardSettings.writeEnabled(runtimePrefs(),false);
        android.graphics.drawable.GradientDrawable blur=applyAndReadWindowBackground(
                activity,DOCKED_TAG,new android.graphics.drawable.ColorDrawable(0xff202020));
        assertArrayEquals(new float[]{0,0,0,0},cornerPx(blur),0.001f);
    }

    @Test public void roundedKeyboardPanelSettingDrivesTheBlurSurfaceCorners() {
        Activity activity=Robolectric.buildActivity(Activity.class).setup().get();
        float density=activity.getResources().getDisplayMetrics().density;
        android.content.SharedPreferences prefs=runtimePrefs();
        dev.jason.gboardpatches.extension.roundedkeyboard.GboardRoundedKeyboardSettings.writeEnabled(prefs,true);
        dev.jason.gboardpatches.extension.roundedkeyboard.GboardRoundedKeyboardSettings.writeMode(
                prefs,dev.jason.gboardpatches.extension.roundedkeyboard.GboardRoundedKeyboardConfig.Mode.TOP);
        dev.jason.gboardpatches.extension.roundedkeyboard.GboardRoundedKeyboardSettings.writeTopRadiusDp(prefs,24);
        dev.jason.gboardpatches.extension.roundedkeyboard.GboardRoundedKeyboardSettings.writeBottomRadiusDp(prefs,8);
        android.graphics.drawable.GradientDrawable blur=applyAndReadWindowBackground(
                activity,DOCKED_TAG,new android.graphics.drawable.ColorDrawable(0xff202020));
        // Top-only mode: the bottom corners stay square, as the panel's own geometry does.
        assertArrayEquals(new float[]{24*density,24*density,0,0},cornerPx(blur),0.001f);
        dev.jason.gboardpatches.extension.roundedkeyboard.GboardRoundedKeyboardSettings.writeEnabled(prefs,false);
    }

    @Test public void changingRoundedPanelSettingRebuildsTheSurfaceAndRestoresTheOriginalWindowBackground() {
        Activity activity=Robolectric.buildActivity(Activity.class).setup().get();
        float density=activity.getResources().getDisplayMetrics().density;
        android.content.SharedPreferences prefs=runtimePrefs();
        dev.jason.gboardpatches.extension.roundedkeyboard.GboardRoundedKeyboardSettings.writeEnabled(prefs,false);
        Window window=activity.getWindow();
        Drawable original=window.getDecorView().getBackground();
        android.graphics.drawable.GradientDrawable first=applyAndReadWindowBackground(
                activity,DOCKED_TAG,new android.graphics.drawable.ColorDrawable(0xff202020));
        assertArrayEquals(new float[]{0,0,0,0},cornerPx(first),0.001f);
        dev.jason.gboardpatches.extension.roundedkeyboard.GboardRoundedKeyboardSettings.writeEnabled(prefs,true);
        dev.jason.gboardpatches.extension.roundedkeyboard.GboardRoundedKeyboardSettings.writeMode(
                prefs,dev.jason.gboardpatches.extension.roundedkeyboard.GboardRoundedKeyboardConfig.Mode.ALL);
        dev.jason.gboardpatches.extension.roundedkeyboard.GboardRoundedKeyboardSettings.writeTopRadiusDp(prefs,20);
        dev.jason.gboardpatches.extension.roundedkeyboard.GboardRoundedKeyboardSettings.writeBottomRadiusDp(prefs,20);
        GboardFrostedGlassRuntime.afterConfigureWindow(window,false,false);
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(32));
        android.graphics.drawable.GradientDrawable second=(android.graphics.drawable.GradientDrawable)window.getDecorView().getBackground();
        assertArrayEquals(new float[]{20*density,20*density,20*density,20*density},cornerPx(second),0.001f);
        GboardFrostedGlassRuntime.afterConfigureWindow(window,true,false);
        assertSame("disabling restores the window's own background, not a blur layer",
                original,window.getDecorView().getBackground());
        dev.jason.gboardpatches.extension.roundedkeyboard.GboardRoundedKeyboardSettings.writeEnabled(prefs,false);
    }

    @Test public void nativelyRoundedThemeKeepsItsOwnCornersWhenRoundedPanelIsOff() {
        Activity activity=Robolectric.buildActivity(Activity.class).setup().get();
        dev.jason.gboardpatches.extension.roundedkeyboard.GboardRoundedKeyboardSettings.writeEnabled(runtimePrefs(),false);
        android.graphics.drawable.GradientDrawable nativeShape=new android.graphics.drawable.GradientDrawable();
        nativeShape.setColor(0xff202020);
        nativeShape.setCornerRadii(new float[]{18,18,18,18,0,0,0,0});
        android.graphics.drawable.GradientDrawable blur=applyAndReadWindowBackground(
                activity,DOCKED_TAG,new android.graphics.drawable.InsetDrawable(nativeShape,0));
        assertArrayEquals(new float[]{18,18,0,0},cornerPx(blur),0.001f);
    }

    @Test public void floatingKeyboardKeepsItsRoundedSurface() {
        Activity activity=Robolectric.buildActivity(Activity.class).setup().get();
        float density=activity.getResources().getDisplayMetrics().density;
        dev.jason.gboardpatches.extension.roundedkeyboard.GboardRoundedKeyboardSettings.writeEnabled(runtimePrefs(),false);
        android.graphics.drawable.GradientDrawable blur=applyAndReadWindowBackground(
                activity,FLOATING_TAG,new android.graphics.drawable.ColorDrawable(0xff202020));
        assertArrayEquals(new float[]{32*density,32*density,32*density,32*density},cornerPx(blur),0.001f);
    }

    @Test public void storedCustomValuesAreTransparencyPercentagesConvertedToAlpha() {
        android.content.SharedPreferences.Editor editor=runtimePrefs().edit();
        editor.putString(GboardFrostedGlassSettings.PREF_KEY_TRANSPARENCY_MODE,GboardFrostedGlassSettings.TRANSPARENCY_MODE_CUSTOM)
                .putString(GboardFrostedGlassSettings.PREF_KEY_KEY_TRANSPARENCY_MODE,GboardFrostedGlassSettings.TRANSPARENCY_MODE_CUSTOM);
        for(int[] row:new int[][]{{0,255},{20,204},{50,128},{100,0}}) {
            editor.putInt(GboardFrostedGlassSettings.PREF_KEY_CUSTOM_OPACITY,row[0])
                    .putInt(GboardFrostedGlassSettings.PREF_KEY_KEY_CUSTOM_OPACITY,row[0]).commit();
            assertEquals("surface "+row[0],row[1],GboardFrostedGlassSettingsRuntime.customSurfaceAlpha());
            assertEquals("keys "+row[0],row[1],GboardFrostedGlassSettingsRuntime.customKeyOpacity());
        }
        editor.putString(GboardFrostedGlassSettings.PREF_KEY_TRANSPARENCY_MODE,GboardFrostedGlassSettings.TRANSPARENCY_MODE_THEME)
                .putString(GboardFrostedGlassSettings.PREF_KEY_KEY_TRANSPARENCY_MODE,GboardFrostedGlassSettings.TRANSPARENCY_MODE_THEME).commit();
        assertEquals(-1,GboardFrostedGlassSettingsRuntime.customSurfaceAlpha());
        assertEquals(-1,GboardFrostedGlassSettingsRuntime.customKeyOpacity());
    }
}
