package dev.jason.gboardpatches.extension.rambler;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Bundle;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.ImageView;

import dev.jason.gboardpatches.extension.frostedglass.FrostedPanel;

/** One round floating button. Tap runs it, dragging it away dismisses it. */
final class RamblerResumeButton extends ImageView {
    static final int SIZE_DP = 48;
    private static final int GLYPH_DP = 24;
    private static final int DISMISS_DP = 56;

    private final Runnable onDismiss;
    private final int touchSlop;
    private float downX;
    private float downY;
    private float startX;
    private float startY;
    private boolean dragging;

    RamblerResumeButton(Context context, RamblerGlyph.Shape shape, String description, int glyphColor,
            Runnable onDismiss) {
        super(context);
        this.onDismiss = onDismiss;
        touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
        float density = getResources().getDisplayMetrics().density;
        boolean dark = FrostedPanel.isNight(context);
        setImageDrawable(new RamblerGlyph(shape, Math.round(GLYPH_DP * density), glyphColor));
        setScaleType(ScaleType.CENTER);
        setContentDescription(description);
        GradientDrawable mask = new GradientDrawable();
        mask.setShape(GradientDrawable.OVAL);
        mask.setColor(Color.WHITE);
        setForeground(new RippleDrawable(
                ColorStateList.valueOf(dark ? 0x33FFFFFF : 0x1F000000), null, mask));
        FrostedPanel.install(this, SIZE_DP / 2f, dark);
    }

    /** The finger owns the position until it is lifted. */
    boolean isDragging() {
        return dragging;
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = event.getRawX();
                downY = event.getRawY();
                startX = getTranslationX();
                startY = getTranslationY();
                dragging = false;
                break;
            case MotionEvent.ACTION_MOVE: {
                float dx = event.getRawX() - downX;
                float dy = event.getRawY() - downY;
                if (!dragging && Math.hypot(dx, dy) > touchSlop) {
                    dragging = true;
                    // Drop the pending click and long press.
                    MotionEvent cancel = MotionEvent.obtain(event);
                    cancel.setAction(MotionEvent.ACTION_CANCEL);
                    super.onTouchEvent(cancel);
                    cancel.recycle();
                }
                if (dragging) {
                    setTranslationX(startX + dx);
                    setTranslationY(startY + dy);
                    setAlpha(Math.max(0.3f, 1f - 0.7f * (float) Math.hypot(dx, dy) / dismissPx()));
                    return true;
                }
                break;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if (dragging) {
                    dragging = false;
                    double distance = Math.hypot(event.getRawX() - downX, event.getRawY() - downY);
                    if (event.getActionMasked() == MotionEvent.ACTION_UP && distance >= dismissPx()) {
                        onDismiss.run();
                    } else {
                        setAlpha(1f);
                        setTranslationX(startX);
                        setTranslationY(startY);
                        requestLayout(); // picks up any anchor change made during the drag
                    }
                    return true;
                }
                break;
            default:
                break;
        }
        return super.onTouchEvent(event);
    }

    private float dismissPx() {
        return DISMISS_DP * getResources().getDisplayMetrics().density;
    }

    @Override
    public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
        super.onInitializeAccessibilityNodeInfo(info);
        info.setClassName("android.widget.Button");
        info.setDismissable(true);
        info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_DISMISS);
    }

    @Override
    public boolean performAccessibilityAction(int action, Bundle arguments) {
        if (action == AccessibilityNodeInfo.ACTION_DISMISS) {
            onDismiss.run();
            return true;
        }
        return super.performAccessibilityAction(action, arguments);
    }
}
