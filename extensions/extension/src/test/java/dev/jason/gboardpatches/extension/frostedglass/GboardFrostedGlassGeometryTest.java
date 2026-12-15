package dev.jason.gboardpatches.extension.frostedglass;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.graphics.Outline;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.graphics.drawable.LayerDrawable;
import android.view.View;
import android.view.ViewOutlineProvider;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, manifest = Config.NONE)
public class GboardFrostedGlassGeometryTest {
    private static final float DELTA = 0.001f;

    @Test public void roundedKeyboardPanelOwnsTheDockedGeometry() {
        float[] nativePx = {40, 40, 40, 40};
        float[] radii = GboardFrostedGlassGeometry.surfaceRadiiPx(
                true, new float[] {24, 24, 8, 8}, nativePx, 2f);
        assertArrayEquals(new float[] {48, 48, 16, 16}, radii, DELTA);
    }

    @Test public void unilateralModeKeepsTheSquareSideSquare() {
        float[] radii = GboardFrostedGlassGeometry.surfaceRadiiPx(
                true, new float[] {0, 0, 28, 28}, null, 1f);
        assertArrayEquals(new float[] {0, 0, 28, 28}, radii, DELTA);
    }

    @Test public void dockedWithoutRoundingOrNativeShapeIsRectangular() {
        assertArrayEquals(new float[4],
                GboardFrostedGlassGeometry.surfaceRadiiPx(true, null, null, 3f), DELTA);
    }

    @Test public void dockedWithoutRoundedPanelFollowsAReadableNativeShape() {
        float[] nativePx = {18, 18, 0, 0};
        float[] radii = GboardFrostedGlassGeometry.surfaceRadiiPx(true, null, nativePx, 3f);
        assertArrayEquals(nativePx, radii, DELTA);
        assertNotSame("callers may not alias the cached native shape", nativePx, radii);
    }

    @Test public void floatingKeyboardIgnoresTheDockedPanelSettingAndKeepsItsShape() {
        float[] rounded = {24, 24, 24, 24};
        assertArrayEquals(GboardFrostedGlassGeometry.uniform(32f * 2f),
                GboardFrostedGlassGeometry.surfaceRadiiPx(false, rounded, null, 2f), DELTA);
        assertArrayEquals(new float[] {10, 10, 10, 10},
                GboardFrostedGlassGeometry.surfaceRadiiPx(false, rounded,
                        new float[] {10, 10, 10, 10}, 2f), DELTA);
    }

    @Test public void cornerLayoutHelpers() {
        assertTrue(GboardFrostedGlassGeometry.isUniform(new float[] {5, 5, 5, 5}));
        assertFalse(GboardFrostedGlassGeometry.isUniform(new float[] {5, 5, 0, 0}));
        assertArrayEquals(new float[] {1, 1, 2, 2, 3, 3, 4, 4},
                GboardFrostedGlassGeometry.perCorner(new float[] {1, 2, 3, 4}), DELTA);
    }

    @Test public void readsRoundedShapesThroughWrappersAndLayers() {
        GradientDrawable shape = new GradientDrawable();
        shape.setCornerRadii(new float[] {9, 9, 7, 7, 0, 0, 0, 0});
        float[] expected = {9, 7, 0, 0};
        assertArrayEquals(expected, GboardFrostedGlassGeometry.nativeRadiiPx(null, shape), DELTA);
        assertArrayEquals(expected, GboardFrostedGlassGeometry.nativeRadiiPx(
                null, new InsetDrawable(shape, 0)), DELTA);
        assertArrayEquals(expected, GboardFrostedGlassGeometry.nativeRadiiPx(
                null, new LayerDrawable(new android.graphics.drawable.Drawable[] {
                        new ColorDrawable(0xff000000), shape})), DELTA);
        GradientDrawable uniform = new GradientDrawable();
        uniform.setCornerRadius(12f);
        assertArrayEquals(GboardFrostedGlassGeometry.uniform(12f),
                GboardFrostedGlassGeometry.nativeRadiiPx(null, uniform), DELTA);
    }

    @Test public void unreadableOrFlatBackgroundsAreUnknownNotRectangularOrRounded() {
        assertNull(GboardFrostedGlassGeometry.nativeRadiiPx(null, new ColorDrawable(0xff000000)));
        assertNull(GboardFrostedGlassGeometry.nativeRadiiPx(null, null));
    }

    @Test public void clippingOutlineIsTheEffectiveShapeAndWinsOverTheFill() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        View root = new View(activity);
        root.layout(0, 0, 200, 100);
        GradientDrawable roundedFill = new GradientDrawable();
        roundedFill.setCornerRadius(30f);
        root.setClipToOutline(true);
        root.setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), 0f);
            }
        });
        assertArrayEquals("the outline clips the panel square, whatever the fill says",
                new float[4], GboardFrostedGlassGeometry.nativeRadiiPx(root, roundedFill), DELTA);
        root.setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), 14f);
            }
        });
        assertArrayEquals(GboardFrostedGlassGeometry.uniform(14f),
                GboardFrostedGlassGeometry.nativeRadiiPx(root, null), DELTA);
    }

    @Test public void nonClippingOutlineIsIgnored() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        View root = new View(activity);
        root.layout(0, 0, 200, 100);
        root.setClipToOutline(false);
        root.setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, 200, 100, 14f);
            }
        });
        assertNull(GboardFrostedGlassGeometry.nativeRadiiPx(root, null));
    }
}
