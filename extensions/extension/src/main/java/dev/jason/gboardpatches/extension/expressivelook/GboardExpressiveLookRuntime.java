package dev.jason.gboardpatches.extension.expressivelook;

import android.animation.ObjectAnimator;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.AccelerateDecelerateInterpolator;
import android.view.animation.DecelerateInterpolator;

import java.lang.ref.WeakReference;

import dev.jason.gboardpatches.extension.keyboardstyle.KeyboardStyle;
import dev.jason.gboardpatches.extension.keyboardstyle.KeyboardStyleSettings;
import dev.jason.gboardpatches.extension.settings.GboardPatchesSettings;

/**
 * Runtime for Material 3 Expressive Look (C6 / ID 70).
 * Acts exclusively when {@link KeyboardStyle#MATERIAL3_EXPRESSIVE} is the selected style in the
 * keyboard style selector (C0). Stops and releases animators immediately when inactive or detached.
 */
public final class GboardExpressiveLookRuntime {
    private static final int[] SUNBURST_COLORS = {
        0x22E8E0F8,
        0x28B39DDB,
        0x22673AB7,
    };

    private static final float TOOLBAR_WAVE_AMPLITUDE = 4f;
    private static final long TOOLBAR_WAVE_DURATION_MS = 2400L;
    private static final float KEY_PRESS_SCALE_MIN = 0.92f;
    private static final float KEY_PRESS_SCALE_MAX = 1.0f;
    private static final long KEY_PRESS_DURATION_MS = 110L;
    private static final int TAG_ORIG_TOOLBAR_BG = 0x7f0b7780;
    private static final Object SENTINEL_NULL_BG = new Object();

    private static WeakReference<View> toolbarViewRef = new WeakReference<>(null);
    private static ObjectAnimator activeWaveAnimator = null;

    private GboardExpressiveLookRuntime() {
    }

    public static boolean isActive(Context context) {
        if (context == null) {
            return false;
        }
        try {
            SharedPreferences prefs = GboardPatchesSettings.preferences(context);
            return KeyboardStyleSettings.explicit(prefs) == KeyboardStyle.MATERIAL3_EXPRESSIVE;
        } catch (Throwable ignored) {
            return false;
        }
    }

    /** Hook: TopRoundedKeyboard.applyOutline (Lrfo;->t(Lqgi;Landroid/view/View;)V). */
    public static void onKeyboardView(View keyboardView) {
        if (keyboardView == null) {
            return;
        }
        try {
            if (!isActive(keyboardView.getContext())) {
                stopWaveAnimator();
                return;
            }
            View toolbar = findToolbar(keyboardView);
            if (toolbar != null && toolbar != toolbarViewRef.get()) {
                toolbarViewRef = new WeakReference<>(toolbar);
                startToolbarWaveAnimation(toolbar);
            }
        } catch (Throwable ignored) {
            // Visual styling must never break typing.
        }
    }

    /** Hook: WidgetSoftKeyboardView.onLayout(ZIIII)V. */
    public static void onCompanionWidget(View widgetView) {
        if (widgetView == null) {
            return;
        }
        try {
            if (!isActive(widgetView.getContext())) {
                return;
            }
            widgetView.setElevation(8f);
        } catch (Throwable ignored) {
        }
    }

    /** Hook: SoftKeyView.m(Z)V (18.8.3) / setPressed(Z)V. Animates child content only, never SoftKeyView bounds. */
    public static void onSoftKeyPressed(View keyView, boolean pressed) {
        if (keyView == null) {
            return;
        }
        try {
            View visualTarget = findVisualChild(keyView);
            if (visualTarget == null) {
                return;
            }
            if (!isActive(keyView.getContext())) {
                if (visualTarget.getScaleX() != 1f || visualTarget.getScaleY() != 1f) {
                    visualTarget.setScaleX(1f);
                    visualTarget.setScaleY(1f);
                }
                return;
            }
            float targetScale = pressed ? KEY_PRESS_SCALE_MIN : KEY_PRESS_SCALE_MAX;
            visualTarget.animate()
                    .scaleX(targetScale)
                    .scaleY(targetScale)
                    .setDuration(KEY_PRESS_DURATION_MS)
                    .setInterpolator(new DecelerateInterpolator())
                    .start();
        } catch (Throwable ignored) {
        }
    }

    private static View findVisualChild(View view) {
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            if (group.getChildCount() > 0) {
                return group.getChildAt(0);
            }
        }
        return null;
    }

    private static View findToolbar(View root) {
        if (root == null) {
            return null;
        }
        String className = root.getClass().getSimpleName().toLowerCase();
        if (className.contains("toolbar")
                || className.contains("header")
                || className.contains("suggestion")
                || className.contains("candidate")
                || className.contains("actionbar")
                || className.contains("topbar")) {
            return root;
        }
        if (root instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) root;
            for (int i = 0; i < group.getChildCount(); i++) {
                View found = findToolbar(group.getChildAt(i));
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private static void startToolbarWaveAnimation(View toolbar) {
        stopWaveAnimator();
        // Do not translate the toolbar View itself (translating interactive header views shifts
        // touch hit-testing and burns battery). Apply the M3 Expressive gradient surface only.
        if (toolbar.getTag(TAG_ORIG_TOOLBAR_BG) == null) {
            Drawable orig = toolbar.getBackground();
            toolbar.setTag(TAG_ORIG_TOOLBAR_BG, orig != null ? orig : SENTINEL_NULL_BG);
        }
        GradientDrawable gradient = new GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT, SUNBURST_COLORS);
        gradient.setCornerRadius(24f);
        if (toolbar.getBackground() == null) {
            toolbar.setBackground(gradient);
        }
    }

    private static void stopWaveAnimator() {
        ObjectAnimator animator = activeWaveAnimator;
        activeWaveAnimator = null;
        if (animator != null) {
            try {
                animator.cancel();
            } catch (Throwable ignored) {
            }
        }
        View view = toolbarViewRef.get();
        if (view != null) {
            view.setTranslationY(0f);
            Object saved = view.getTag(TAG_ORIG_TOOLBAR_BG);
            if (saved != null) {
                view.setBackground(saved == SENTINEL_NULL_BG ? null : (Drawable) saved);
                view.setTag(TAG_ORIG_TOOLBAR_BG, null);
            }
        }
    }

    public static void cleanup() {
        stopWaveAnimator();
        toolbarViewRef = new WeakReference<>(null);
    }
}
