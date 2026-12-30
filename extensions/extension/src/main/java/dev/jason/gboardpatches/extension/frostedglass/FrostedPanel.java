package dev.jason.gboardpatches.extension.frostedglass;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.view.View;

import java.util.ArrayList;
import java.util.List;

/**
 * Frosted background for one small floating view, independent of the Frosted Glass keyboard
 * setting. Uses the compositor blur of the view's own window when the device allows it and an
 * opaque tint otherwise, so app content never shows sharp behind the panel. The surface is flat
 * with a hairline edge.
 */
public final class FrostedPanel implements View.OnAttachStateChangeListener {
    private static final int BLUR_RADIUS_DP = 22;

    private final float radiusPx;
    private final boolean dark;

    private FrostedPanel(float radiusPx, boolean dark) {
        this.radiusPx = radiusPx;
        this.dark = dark;
    }

    public static void install(View view, float radiusDp, boolean dark) {
        FrostedPanel panel = new FrostedPanel(
                radiusDp * view.getResources().getDisplayMetrics().density, dark);
        view.setBackgroundTintList(null);
        view.addOnAttachStateChangeListener(panel);
        panel.apply(view, view.isAttachedToWindow());
    }

    public static boolean isNight(Context context) {
        return (context.getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
    }

    /** Hairline edge only, for a view that keeps its own background. */
    public static Drawable rim(Context context, float radiusDp, boolean dark) {
        float density = context.getResources().getDisplayMetrics().density;
        return rim(density, radiusDp * density, dark);
    }

    private static Drawable rim(float density, float radiusPx, boolean dark) {
        GradientDrawable edge = new GradientDrawable();
        edge.setCornerRadius(radiusPx);
        edge.setStroke(Math.max(1, Math.round(density * 0.5f)), dark ? 0x24FFFFFF : 0x1A000000);
        return edge;
    }

    private static float[] corners(float radiusPx) {
        return new float[]{radiusPx, radiusPx, radiusPx, radiusPx};
    }

    // A blur drawable belongs to one ViewRootImpl, so it is rebuilt on every attach.
    @Override
    public void onViewAttachedToWindow(View view) {
        apply(view, true);
    }

    @Override
    public void onViewDetachedFromWindow(View view) {
        apply(view, false);
    }

    private void apply(View view, boolean attached) {
        float density = view.getResources().getDisplayMetrics().density;
        Drawable blur = null;
        if (attached && ImeBlurSurfaceController.canUseCrossWindowBlur(view.getContext())) {
            try {
                blur = (Drawable) GboardFrostedGlassRuntime.createPanelBlur(
                        view, Math.round(BLUR_RADIUS_DP * density), corners(radiusPx));
            } catch (Throwable unavailable) {
                // The denser tint below keeps the panel readable.
            }
        }
        List<Drawable> layers = new ArrayList<>(3);
        if (blur != null) layers.add(blur);
        GradientDrawable tint = new GradientDrawable();
        tint.setColor(tintColor(dark, blur != null));
        tint.setCornerRadius(radiusPx);
        layers.add(tint);
        layers.add(rim(density, radiusPx, dark));

        // Drawables may carry padding; keep the padding the layout asked for.
        int left = view.getPaddingLeft();
        int top = view.getPaddingTop();
        int right = view.getPaddingRight();
        int bottom = view.getPaddingBottom();
        view.setBackground(new LayerDrawable(layers.toArray(new Drawable[0])));
        view.setPadding(left, top, right, bottom);
        if (blur != null) view.postInvalidateOnAnimation();
    }

    static int tintColor(boolean dark, boolean blurred) {
        if (dark) return blurred ? 0x992B2D31 : 0xFF2B2D31;
        return blurred ? 0xA6F7F8FA : 0xFFF7F8FA;
    }
}
