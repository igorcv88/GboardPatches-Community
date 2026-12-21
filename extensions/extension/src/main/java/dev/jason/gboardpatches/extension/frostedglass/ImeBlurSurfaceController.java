package dev.jason.gboardpatches.extension.frostedglass;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;

import java.util.Map;
import java.util.WeakHashMap;

/**
 * Shared IME compositor blur controller reusing the bounded-surface strategy proven in
 * {@link GboardFrostedGlassRuntime}: constrains the IME window and keyboard containers to
 * {@code WRAP_CONTENT} + {@code Gravity.BOTTOM} so {@link Window#setBackgroundBlurRadius(int)}
 * stays active across layout passes, and cleanly restores all modified {@link ViewGroup.LayoutParams}
 * and window properties on {@link #release(Window)}.
 */
public final class ImeBlurSurfaceController {
    private static final Map<Window, BlurState> STATES = new WeakHashMap<>();

    private static final class LayoutSnapshot {
        final int height;
        final int gravity;
        final boolean hasGravity;

        LayoutSnapshot(View view) {
            ViewGroup.LayoutParams lp = view.getLayoutParams();
            this.height = lp != null ? lp.height : ViewGroup.LayoutParams.WRAP_CONTENT;
            if (lp instanceof FrameLayout.LayoutParams flp) {
                this.gravity = flp.gravity;
                this.hasGravity = true;
            } else if (lp instanceof LinearLayout.LayoutParams llp) {
                this.gravity = llp.gravity;
                this.hasGravity = true;
            } else {
                this.gravity = Gravity.NO_GRAVITY;
                this.hasGravity = false;
            }
        }

        void restore(View view) {
            ViewGroup.LayoutParams lp = view.getLayoutParams();
            if (lp == null) return;
            boolean changed = lp.height != height;
            lp.height = height;
            if (hasGravity) {
                if (lp instanceof FrameLayout.LayoutParams flp && flp.gravity != gravity) {
                    flp.gravity = gravity;
                    changed = true;
                } else if (lp instanceof LinearLayout.LayoutParams llp && llp.gravity != gravity) {
                    llp.gravity = gravity;
                    changed = true;
                }
            }
            if (changed) {
                view.setLayoutParams(lp);
            }
        }
    }

    private static final class BlurState {
        Drawable originalWindowBg;
        boolean windowBgModified;
        boolean blurApplied;
        int appliedRadius;
        int originalWindowHeight = WindowManager.LayoutParams.MATCH_PARENT;
        int originalWindowGravity = Gravity.BOTTOM;
        boolean windowLayoutModified;
        final Map<View, LayoutSnapshot> constrainedViews = new WeakHashMap<>();
    }

    private ImeBlurSurfaceController() {
    }

    public static boolean canUseCrossWindowBlur(Context context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || context == null) {
            return false;
        }
        try {
            WindowManager wm = context.getSystemService(WindowManager.class);
            return wm != null && wm.isCrossWindowBlurEnabled();
        } catch (Throwable ignored) {
            return false;
        }
    }

    /**
     * Constrains the IME window to a bounded bottom surface and applies real compositor blur.
     * Returns {@code true} if real cross-window blur is active.
     */
    public static boolean apply(Window window, Context context, View keyboardRoot, int radiusPx,
            float topCornerRadiusPx) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || window == null || context == null
                || radiusPx <= 0 || !canUseCrossWindowBlur(context)) {
            release(window);
            return false;
        }
        View decor = window.getDecorView();
        if (decor == null) {
            return false;
        }
        BlurState state = stateFor(window);
        try {
            WindowManager.LayoutParams attrs = window.getAttributes();
            if (!state.windowLayoutModified) {
                state.originalWindowHeight = attrs.height;
                state.originalWindowGravity = attrs.gravity;
                state.windowLayoutModified = true;
            }
            if ((attrs.flags & WindowManager.LayoutParams.FLAG_BLUR_BEHIND) != 0) {
                window.clearFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND);
            }
            if (attrs.width != WindowManager.LayoutParams.MATCH_PARENT
                    || attrs.height != WindowManager.LayoutParams.WRAP_CONTENT) {
                window.setLayout(WindowManager.LayoutParams.MATCH_PARENT,
                        WindowManager.LayoutParams.WRAP_CONTENT);
            }
            if (attrs.gravity != Gravity.BOTTOM) {
                window.setGravity(Gravity.BOTTOM);
            }
            constrainSurface(decor, keyboardRoot, state);

            if (!isBoundedOrUnmeasured(window, decor)) {
                return false;
            }
            if (!state.windowBgModified) {
                state.originalWindowBg = decor.getBackground();
                GradientDrawable bg = new GradientDrawable();
                bg.setColor(Color.TRANSPARENT);
                if (topCornerRadiusPx > 0f) {
                    bg.setCornerRadii(new float[]{
                            topCornerRadiusPx, topCornerRadiusPx,
                            topCornerRadiusPx, topCornerRadiusPx,
                            0f, 0f, 0f, 0f
                    });
                }
                window.setBackgroundDrawable(bg);
                state.windowBgModified = true;
            }
            if (!state.blurApplied || state.appliedRadius != radiusPx) {
                window.setBackgroundBlurRadius(radiusPx);
                state.blurApplied = true;
                state.appliedRadius = radiusPx;
            }
            return true;
        } catch (Throwable ignored) {
            release(window);
            return false;
        }
    }

    public static void release(Window window) {
        if (window == null) return;
        BlurState state;
        synchronized (STATES) {
            state = STATES.get(window);
        }
        if (state == null) return;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && state.blurApplied) {
            try {
                window.setBackgroundBlurRadius(0);
            } catch (Throwable ignored) {
            }
            state.blurApplied = false;
            state.appliedRadius = 0;
        }
        View decor = window.getDecorView();
        if (decor != null && state.windowBgModified) {
            try {
                decor.setBackground(state.originalWindowBg);
            } catch (Throwable ignored) {
            }
            state.windowBgModified = false;
        }
        for (Map.Entry<View, LayoutSnapshot> entry : state.constrainedViews.entrySet()) {
            View v = entry.getKey();
            if (v != null && entry.getValue() != null) {
                try {
                    entry.getValue().restore(v);
                } catch (Throwable ignored) {
                }
            }
        }
        state.constrainedViews.clear();
        if (state.windowLayoutModified) {
            try {
                window.setLayout(WindowManager.LayoutParams.MATCH_PARENT, state.originalWindowHeight);
                window.setGravity(state.originalWindowGravity);
            } catch (Throwable ignored) {
            }
            state.windowLayoutModified = false;
        }
    }

    private static void constrainSurface(View decor, View keyboardRoot, BlurState state) {
        if (keyboardRoot != null) {
            setWrapContentBottom(keyboardRoot, state);
            View parent = keyboardRoot.getParent() instanceof View ? (View) keyboardRoot.getParent() : null;
            while (parent != null && parent != decor) {
                if ("com.google.android.libraries.inputmethod.inputview.InputView"
                        .equals(parent.getClass().getName())) {
                    setWrapContentBottom(parent, state);
                    break;
                }
                parent = parent.getParent() instanceof View ? (View) parent.getParent() : null;
            }
        }
        View inputArea = decor.findViewById(android.R.id.inputArea);
        if (inputArea != null) {
            setWrapContentBottom(inputArea, state);
        }
    }

    private static void setWrapContentBottom(View view, BlurState state) {
        ViewGroup.LayoutParams lp = view.getLayoutParams();
        if (lp == null) return;
        if (!state.constrainedViews.containsKey(view)) {
            state.constrainedViews.put(view, new LayoutSnapshot(view));
        }
        boolean changed = lp.height != ViewGroup.LayoutParams.WRAP_CONTENT;
        lp.height = ViewGroup.LayoutParams.WRAP_CONTENT;
        if (lp instanceof FrameLayout.LayoutParams flp && flp.gravity != Gravity.BOTTOM) {
            flp.gravity = Gravity.BOTTOM;
            changed = true;
        } else if (lp instanceof LinearLayout.LayoutParams llp && llp.gravity != Gravity.BOTTOM) {
            llp.gravity = Gravity.BOTTOM;
            changed = true;
        }
        if (changed) {
            view.setLayoutParams(lp);
        }
    }

    private static boolean isBoundedOrUnmeasured(Window window, View decor) {
        int sh = decor.getHeight();
        if (sh <= 0) return true;
        DisplayMetrics metrics = new DisplayMetrics();
        try {
            window.getWindowManager().getDefaultDisplay().getRealMetrics(metrics);
        } catch (Throwable ignored) {
            metrics.heightPixels = decor.getResources().getDisplayMetrics().heightPixels;
        }
        return metrics.heightPixels <= 0 || sh < Math.round(metrics.heightPixels * 0.85f);
    }

    private static BlurState stateFor(Window window) {
        synchronized (STATES) {
            BlurState s = STATES.get(window);
            if (s == null) {
                s = new BlurState();
                STATES.put(window, s);
            }
            return s;
        }
    }
}
