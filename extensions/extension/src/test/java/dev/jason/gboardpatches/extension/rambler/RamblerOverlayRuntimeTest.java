package dev.jason.gboardpatches.extension.rambler;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Point;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.LayerDrawable;
import android.view.View;
import android.view.inputmethod.CursorAnchorInfo;
import android.view.inputmethod.EditorBoundsInfo;
import android.widget.FrameLayout;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, manifest = Config.NONE)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public final class RamblerOverlayRuntimeTest {
    private static final Rect DISPLAY = new Rect(0, 80, 1000, 2000);

    private static Point at(Rect cursor, Integer fieldTop) {
        return RamblerOverlayRuntime.position(cursor, fieldTop, 200, 100, DISPLAY, 1f);
    }

    @Test
    public void sitsAboveTheFieldCenteredOnTheCursor() {
        Point p = at(new Rect(500, 1740, 502, 1770), 1700);
        assertEquals(401, p.x);
        assertEquals(1700 - RamblerOverlayRuntime.BAR_CLEARANCE_DP - 100, p.y);
    }

    @Test
    public void staysInsideTheDisplay() {
        assertEquals(0, at(new Rect(10, 1740, 12, 1770), 1700).x);
        assertEquals(800, at(new Rect(990, 1740, 992, 1770), 1700).x);
        assertNull(at(new Rect(500, 90, 502, 120), 85));
    }

    @Test
    public void documentsAndUnknownFieldsAnchorToTheCursorLine() {
        int expected = 1740 - RamblerOverlayRuntime.BAR_CLEARANCE_DP - 100;
        Rect cursor = new Rect(500, 1740, 502, 1770);
        assertEquals(expected, at(cursor, 200).y);
        assertEquals(expected, at(cursor, null).y);
        // Bounds that contradict the cursor are ignored.
        assertEquals(expected, at(cursor, 1900).y);
    }

    @Test
    public void readsEditorBoundsInScreenCoordinates() {
        Matrix matrix = new Matrix();
        matrix.setTranslate(0, 1600);
        CursorAnchorInfo info = new CursorAnchorInfo.Builder()
                .setMatrix(matrix)
                .setEditorBoundsInfo(new EditorBoundsInfo.Builder()
                        .setEditorBounds(new RectF(0, 100, 900, 250))
                        .setHandwritingBounds(new RectF(0, 100, 900, 250)).build())
                .build();
        View toolbar = new View(RuntimeEnvironment.getApplication());
        toolbar.layout(0, 0, 200, 100);
        float density = toolbar.getResources().getDisplayMetrics().density;
        Point p = RamblerOverlayRuntime.place(toolbar, info, new Rect(500, 1740, 502, 1770), DISPLAY);
        assertEquals(1700 - Math.round(RamblerOverlayRuntime.BAR_CLEARANCE_DP * density) - 100, p.y);
        assertNull(RamblerOverlayRuntime.place(toolbar, info, null, DISPLAY));
        assertNull(RamblerOverlayRuntime.place(null, info, null, DISPLAY));
    }

    @Test
    public void restylesCapsuleAndMicrophoneOnce() {
        Context context = RuntimeEnvironment.getApplication();
        FrameLayout toolbar = new FrameLayout(context);
        View capsule = new View(context);
        capsule.setTag(".widget-inner-for-al-rambler");
        capsule.setBackground(new ColorDrawable(0xFF202020));
        View mic = new View(context);
        mic.setTag(".item-ripple.voicekey-for-al-rambler");
        Drawable themed = new ColorDrawable(Color.BLUE);
        mic.setBackground(themed);
        toolbar.addView(capsule);
        toolbar.addView(mic, new FrameLayout.LayoutParams(28, 36));

        RamblerOverlayRuntime.place(toolbar, null, null, DISPLAY);
        Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
        Drawable glass = capsule.getBackground();
        assertTrue(glass instanceof LayerDrawable);
        assertSame(themed, mic.getBackground());
        assertEquals(mic.getLayoutParams().width, mic.getLayoutParams().height);

        RamblerOverlayRuntime.place(toolbar, null, null, DISPLAY);
        assertSame(glass, capsule.getBackground());
    }

    @Test
    public void bannerFollowsFloatingKeyboard() {
        android.inputmethodservice.InputMethodService.Insets insets =
                new android.inputmethodservice.InputMethodService.Insets();
        insets.touchableInsets = android.inputmethodservice.InputMethodService.Insets.TOUCHABLE_INSETS_REGION;
        insets.contentTopInsets = 1600;
        insets.visibleTopInsets = 1600;
        insets.touchableRegion.set(100, 700, 800, 1200);
        assertEquals(700, RamblerRecoveryRuntime.keyboardTop(insets, 1600, 0));
    }

    @Test
    public void glassFollowsTheKeyboardThemeTone() {
        assertTrue(RamblerOverlayRuntime.isDark(new ColorDrawable(0xFF202020), false));
        assertFalse(RamblerOverlayRuntime.isDark(new ColorDrawable(0xFFF0F0F0), true));
        assertTrue(RamblerOverlayRuntime.isDark(null, true));
    }

    @Test
    public void caretIsMappedToTheScreenAndMissingMarkerIsNull() {
        android.graphics.Matrix matrix = new android.graphics.Matrix();
        matrix.setTranslate(30, 700);
        assertEquals(new android.graphics.Rect(40, 705, 40, 745), RamblerOverlayRuntime.caret(
                new android.view.inputmethod.CursorAnchorInfo.Builder().setMatrix(matrix)
                        .setInsertionMarkerLocation(10, 5, 40, 45,
                                android.view.inputmethod.CursorAnchorInfo.FLAG_HAS_VISIBLE_REGION)
                        .build()));
        assertNull(RamblerOverlayRuntime.caret(
                new android.view.inputmethod.CursorAnchorInfo.Builder().build()));
        assertNull(RamblerOverlayRuntime.caret(null));
    }

    @Test
    public void draggingDismissesAndTapStillClicks() {
        android.content.Context context = org.robolectric.RuntimeEnvironment.getApplication();
        int[] calls = new int[2];
        RamblerResumeButton button = new RamblerResumeButton(context, RamblerGlyph.Shape.MIC,
                "Retomar", 0xFFFFFFFF, () -> calls[1]++);
        button.setOnClickListener(v -> calls[0]++);
        assertEquals("Retomar", button.getText().toString());
        button.layout(0, 0, 120, 48);
        touch(button, 0, 10);
        touch(button, 2, 30);
        touch(button, 1, 30);
        assertEquals(0, calls[1]);
        assertEquals(1f, button.getAlpha(), 0f);
        touch(button, 0, 10);
        touch(button, 2, 200);
        touch(button, 1, 200);
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
        assertEquals(1, calls[1]);
        assertEquals(0, calls[0]);
        button.performClick();
        assertEquals(1, calls[0]);
    }

    private static void touch(android.view.View view, int action, float x) {
        android.view.MotionEvent event = android.view.MotionEvent.obtain(0, 0, action, x, 10, 0);
        view.onTouchEvent(event);
        event.recycle();
    }
}
