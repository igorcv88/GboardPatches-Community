package dev.jason.gboardpatches.extension.rambler;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Point;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.CursorAnchorInfo;
import android.view.inputmethod.EditorBoundsInfo;

import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

import dev.jason.gboardpatches.extension.frostedglass.FrostedPanel;

/**
 * Placement and look of Gboard's floating Rambler toolbar (RamblerAlWidgetSoftKeyboardView).
 *
 * <p>Stock 18.8.3 puts the toolbar right below the cursor line, where chat apps keep their own
 * buttons. This places it above the input field instead, centered on the cursor.</p>
 */
public final class RamblerOverlayRuntime {
    /** Usual padding between a text field and the top edge of the rounded bar around it. */
    static final int BAR_CLEARANCE_DP = 14;
    /** Above this distance the field is a document, not an input bar: stay next to the line. */
    static final int MAX_BAR_HEIGHT_DP = 240;
    private static final float KEY_SIZE_DP = 40f;
    private static final float CAPSULE_RADIUS_DP = 20f;

    /** Toolbar views already restyled; main thread only. */
    private static final Map<View, Boolean> STYLED = new WeakHashMap<>();

    private RamblerOverlayRuntime() {
    }

    /**
     * Hook: entry of {@code Lnlu;->n()V}, which places the toolbar on every cursor or size change.
     * Returns the top-left corner on screen, or null to keep the stock placement.
     */
    public static Point place(View toolbar, CursorAnchorInfo info, Rect cursor, Rect display) {
        if (toolbar == null) return null;
        RamblerNativeMic.onToolbarPlaced(toolbar);
        try {
            style(toolbar);
        } catch (Throwable failure) {
            RamblerEditorSession.log("overlay style failed " + failure.getClass().getSimpleName());
        }
        try {
            if (cursor == null || display == null || display.isEmpty()) return null;
            float density = toolbar.getResources().getDisplayMetrics().density;
            int height = toolbar.getHeight();
            if (height == 0) height = Math.round(60 * density);
            return position(cursor, fieldTop(info), toolbar.getWidth(), height, display, density);
        } catch (Throwable failure) {
            RamblerEditorSession.log("overlay place failed " + failure.getClass().getSimpleName());
            return null;
        }
    }

    /** Pure placement: {@code fieldTop} is the top of the input field, or null when unknown. */
    static Point position(Rect cursor, Integer fieldTop, int width, int height, Rect display,
            float density) {
        int anchor = cursor.top;
        if (fieldTop != null && fieldTop <= cursor.top
                && cursor.top - fieldTop <= MAX_BAR_HEIGHT_DP * density) {
            anchor = fieldTop;
        }
        int y = anchor - Math.round(BAR_CLEARANCE_DP * density) - height;
        if (y < display.top) y = cursor.top - height;
        // No room above the line either: stock already handles that case.
        if (y < display.top || y + height > display.bottom) return null;
        int x = cursor.centerX() - width / 2;
        x = Math.max(display.left, Math.min(x, display.right - width));
        return new Point(x, y);
    }

    /** Insertion caret in screen coordinates, or null when the app does not report it. */
    static Rect caret(CursorAnchorInfo info) {
        if (info == null) return null;
        float x = info.getInsertionMarkerHorizontal();
        float top = info.getInsertionMarkerTop();
        float bottom = info.getInsertionMarkerBottom();
        if (Float.isNaN(x) || Float.isNaN(top) || Float.isNaN(bottom)) return null;
        RectF screen = new RectF(x, top, x, bottom);
        Matrix matrix = info.getMatrix();
        if (matrix != null) matrix.mapRect(screen);
        Rect caret = new Rect();
        screen.round(caret);
        return caret;
    }

    static Integer fieldTop(CursorAnchorInfo info) {
        if (info == null) return null;
        Matrix matrix = info.getMatrix();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            EditorBoundsInfo bounds = info.getEditorBoundsInfo();
            RectF editor = bounds == null ? null : bounds.getEditorBounds();
            if (editor != null && !editor.isEmpty()) return mappedTop(matrix, editor);
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            List<RectF> lines = info.getVisibleLineBounds();
            if (!lines.isEmpty()) return mappedTop(matrix, lines.get(0));
        }
        return null;
    }

    private static int mappedTop(Matrix matrix, RectF local) {
        RectF screen = new RectF(local);
        if (matrix != null) matrix.mapRect(screen);
        return Math.round(screen.top);
    }

    // ------------------------------------------------------------------ look

    private static void style(View view) {
        Object tag = view.getTag();
        if (tag instanceof String name) {
            if (name.contains("widget-inner-for-al-rambler")) {
                styleCapsule(view);
                return;
            }
            if (name.contains("key-for-al-rambler")) { // also matches ".voicekey-for-al-rambler"
                styleKey(view);
                return;
            }
        }
        if (view instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) style(group.getChildAt(i));
        }
    }

    private static void styleCapsule(View view) {
        if (STYLED.containsKey(view)) return;
        STYLED.put(view, Boolean.TRUE);
        // Icons keep the Gboard theme colors, so follow the theme rather than the system mode.
        boolean dark = isDark(view.getBackground(), FrostedPanel.isNight(view.getContext()));
        FrostedPanel.install(view, CAPSULE_RADIUS_DP, dark);
    }

    /** Stock keys are 28x36dp ovals. Make them circles as tall as the capsule, in theme color. */
    private static void styleKey(View view) {
        ViewGroup.LayoutParams params = view.getLayoutParams();
        if (params == null || STYLED.containsKey(view)) return;
        STYLED.put(view, Boolean.TRUE);
        int size = Math.round(KEY_SIZE_DP * view.getResources().getDisplayMetrics().density);
        params.width = size;
        params.height = size;
        if (params instanceof ViewGroup.MarginLayoutParams margins) {
            margins.topMargin = 0;
            margins.bottomMargin = 0;
        }
        if (view.getForeground() == null) {
            view.setForeground(FrostedPanel.rim(view.getContext(), KEY_SIZE_DP / 2f, true));
        }
        // place() can run inside a layout pass, where a direct request would be dropped.
        view.post(() -> view.setLayoutParams(params));
    }

    static boolean isDark(Drawable background, boolean fallback) {
        if (background == null) return fallback;
        Rect previous = background.copyBounds();
        Bitmap sample = Bitmap.createBitmap(9, 9, Bitmap.Config.ARGB_8888);
        try {
            background.setBounds(0, 0, 9, 9);
            background.draw(new Canvas(sample));
            int color = sample.getPixel(4, 4);
            return Color.alpha(color) < 0x20 ? fallback : Color.luminance(color) < 0.4f;
        } finally {
            background.setBounds(previous);
            sample.recycle();
        }
    }
}
