package dev.jason.gboardpatches.extension.frostedglass;

import android.graphics.Outline;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.DrawableWrapper;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.RippleDrawable;
import android.graphics.drawable.StateListDrawable;
import android.view.View;
import android.view.ViewOutlineProvider;

import dev.jason.gboardpatches.extension.roundedkeyboard.GboardRoundedKeyboardRuntime;

/**
 * The single corner geometry shared by every Frosted Glass layer: the window blur surface, the
 * local blur drawable and the RenderNode blur path. All of them must match the keyboard panel
 * they sit behind, so the shape is derived from that panel instead of being a fixed radius.
 *
 * <p>Radii are in pixels, ordered top-left, top-right, bottom-right, bottom-left.
 */
final class GboardFrostedGlassGeometry {
    /** Selector Gboard's style resolver and the Rounded Keyboard Panel feature use for the docked panel. */
    static final String DOCKED_PANEL_SELECTOR = ".keyboard-base-area.keyboard-outline";
    /** The floating keyboard is rounded natively; this is only used when that shape cannot be read. */
    static final float FLOATING_FALLBACK_RADIUS_DP = 32.0f;

    private GboardFrostedGlassGeometry() {
    }

    /**
     * Effective surface radii.
     * <ol>
     *   <li>Rounded Keyboard Panel, when enabled, owns the docked panel's geometry.</li>
     *   <li>Otherwise the panel's native geometry, when it can be read.</li>
     *   <li>Otherwise a docked panel is rectangular and a floating one keeps its legacy radius.</li>
     * </ol>
     */
    static float[] surfaceRadiiPx(boolean docked, float[] nativePx, float density) {
        float[] rounded = docked
                ? GboardRoundedKeyboardRuntime.resolveEffectiveRadiiDp(DOCKED_PANEL_SELECTOR)
                : null;
        return surfaceRadiiPx(docked, rounded, nativePx, density);
    }

    static float[] surfaceRadiiPx(boolean docked, float[] roundedPanelDp, float[] nativePx,
            float density) {
        if (docked && roundedPanelDp != null && roundedPanelDp.length == 4) {
            float[] radii = new float[4];
            for (int i = 0; i < 4; i++) radii[i] = Math.max(0f, roundedPanelDp[i]) * density;
            return radii;
        }
        if (nativePx != null && nativePx.length == 4) return nativePx.clone();
        return docked ? new float[4] : uniform(FLOATING_FALLBACK_RADIUS_DP * density);
    }

    static float[] uniform(float radius) {
        return new float[] {radius, radius, radius, radius};
    }

    static boolean isUniform(float[] radii) {
        return radii[0] == radii[1] && radii[1] == radii[2] && radii[2] == radii[3];
    }

    /** Eight-value form for {@link GradientDrawable#setCornerRadii} and {@code Path.addRoundRect}. */
    static float[] perCorner(float[] radii) {
        return new float[] {radii[0], radii[0], radii[1], radii[1],
                radii[2], radii[2], radii[3], radii[3]};
    }

    /**
     * The shape the host itself gives the keyboard root, or null when it cannot be read. The
     * outline wins because it is what actually clips the panel; the background shape is the
     * fallback for themes that round the fill without clipping.
     */
    static float[] nativeRadiiPx(View root, Drawable background) {
        float[] outline = outlineRadii(root);
        if (outline != null) return outline;
        return drawableRadii(background, 0);
    }

    private static float[] outlineRadii(View root) {
        if (root == null || !root.getClipToOutline()) return null;
        try {
            ViewOutlineProvider provider = root.getOutlineProvider();
            if (provider == null) return null;
            Outline outline = new Outline();
            provider.getOutline(root, outline);
            // Path outlines do not expose their corners; only rounded rectangles can be read.
            Rect rect = new Rect();
            float radius = outline.getRadius();
            if (outline.isEmpty() || !outline.getRect(rect)
                    || Float.isNaN(radius) || Float.isInfinite(radius) || radius < 0f) {
                return null;
            }
            return uniform(radius);
        } catch (Throwable unreadable) {
            return null;
        }
    }

    private static float[] drawableRadii(Drawable drawable, int depth) {
        if (drawable == null || depth > 8) return null;
        try {
            if (drawable instanceof GradientDrawable shape) {
                float[] radii = shape.getCornerRadii();
                if (radii != null && radii.length >= 8) {
                    return new float[] {radii[0], radii[2], radii[4], radii[6]};
                }
                return uniform(Math.max(0f, shape.getCornerRadius()));
            }
            if (drawable instanceof DrawableWrapper wrapper) {
                return drawableRadii(wrapper.getDrawable(), depth + 1);
            }
            if (drawable instanceof StateListDrawable states) {
                return drawableRadii(states.getCurrent(), depth + 1);
            }
            if (drawable instanceof RippleDrawable ripple) {
                return drawableRadii(ripple.findDrawableByLayerId(android.R.id.background), depth + 1);
            }
            if (drawable instanceof LayerDrawable layers) {
                for (int i = 0; i < layers.getNumberOfLayers(); i++) {
                    float[] found = drawableRadii(layers.getDrawable(i), depth + 1);
                    if (found != null) return found;
                }
            }
        } catch (Throwable unreadable) {
            // A theme-owned drawable may reject inspection; treat its shape as unknown.
        }
        return null;
    }
}
