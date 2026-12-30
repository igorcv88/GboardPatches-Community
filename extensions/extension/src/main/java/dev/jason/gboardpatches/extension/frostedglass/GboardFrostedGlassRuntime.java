package dev.jason.gboardpatches.extension.frostedglass;

import android.app.Dialog;
import android.content.Context;
import android.content.ContextWrapper;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.inputmethodservice.InputMethodService;
import android.os.Build;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.util.Log;
import android.util.DisplayMetrics;

import java.util.Map;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.DrawableWrapper;
import java.util.WeakHashMap;
import java.util.IdentityHashMap;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.ref.WeakReference;
import java.util.concurrent.atomic.AtomicBoolean;
import org.lsposed.hiddenapibypass.HiddenApiBypass;
import dev.jason.gboardpatches.extension.performance.ImePerformanceMetrics;
import dev.jason.gboardpatches.extension.flagsettings.GboardFlagRuntimeContext;

/** Android public-API runtime for a bounded IME background blur. */
public final class GboardFrostedGlassRuntime {
    private static final String TAG = "GboardPatchesBlur";
    private static final String KEYBOARD_ROOT_TAG = ".keyboard-base-area.keyboard-outline";
    // Floating mode uses the same semantic root without the docked outline suffix.
    private static final String FLOATING_KEYBOARD_ROOT_TAG = ".keyboard-base-area";
    private static final Map<Window, State> STATES = new WeakHashMap<>();
    private static final AtomicBoolean HIDDEN_API_READY = new AtomicBoolean();
    private static volatile WeakReference<InputMethodService> activeService =
            new WeakReference<>(null);

    private GboardFrostedGlassRuntime() {
    }

    public static void onConfigureWindow(Object receiver, boolean fullscreen,
            boolean candidatesOnly) {
        if (!(receiver instanceof InputMethodService service)) {
            return;
        }
        activeService = new WeakReference<>(service);
        if (!GboardFlagRuntimeContext.isUserUnlocked(service)) return;
        ImePerformanceMetrics.refresh(service);
        Window window = windowOf(service);
        if (window == null) {
            return;
        }
        if (!GboardFrostedGlassSettingsRuntime.isEnabled()
                || fullscreen || candidatesOnly || !canUseBackgroundBlur(service)) {
            disable(window);
            return;
        }
        ensureHiddenApiAccess();
        scheduleApply(window, service);
    }

    public static void afterConfigureWindow(Window window, boolean fullscreen,
            boolean candidatesOnly) {
        if (window == null) {
            return;
        }
        InputMethodService service = activeService.get();
        Context context = service != null ? service : contextOf(window);
        if (!GboardFlagRuntimeContext.isUserUnlocked(context)) return;
        if (!GboardFrostedGlassSettingsRuntime.isEnabled()
                || fullscreen || candidatesOnly || context == null
                || !canUseBackgroundBlur(context)) {
            disable(window);
            return;
        }
        ensureHiddenApiAccess();
        scheduleApply(window, context);
    }

    public static void onWindowShown(Object receiver) {
        if (!(receiver instanceof InputMethodService service)) {
            return;
        }
        activeService = new WeakReference<>(service);
        if (!GboardFlagRuntimeContext.isUserUnlocked(service)) return;
        ImePerformanceMetrics.refresh(service);
        Window window = windowOf(service);
        if (window == null) {
            return;
        }
        if (!GboardFrostedGlassSettingsRuntime.isEnabled()) {
            disable(window);
            return;
        }
        ensureHiddenApiAccess();
        View decor = window.getDecorView();
        if (decor != null) {
            State state = stateFor(window);
            installDecorLayoutObserver(window, service, decor, state);
            // This delegate runs at entry to Gboard's onWindowShown. Defer surface
            // discovery until stock initialization has created its keyboard root.
            decor.post(() -> {
                if (state.active && activeService.get() == service
                        && GboardFrostedGlassSettingsRuntime.isEnabled()
                        && canUseBackgroundBlur(service)) {
                    scheduleApply(window, service);
                }
            });
        } else {
            // The stock callback may not have created the decor yet.
            // Never force a synchronous window setup before it returns.
            new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> {
                if (activeService.get() != service
                        || !GboardFrostedGlassSettingsRuntime.isEnabled()
                        || !canUseBackgroundBlur(service)) return;
                Window ready = windowOf(service);
                if (ready != null) scheduleApply(ready, service);
            });
        }
    }

    public static void onWindowHidden(Object receiver) {
        Window window = receiver instanceof InputMethodService service
                ? windowOf(service) : null;
        if (window != null) {
            disable(window);
        }
        activeService = new WeakReference<>(null);
        ImePerformanceMetrics.reportAndReset();
    }

    /** Applies or disables Frosted Glass live on the active IME window without requiring a restart. */
    public static void applyLiveIfActive() {
        InputMethodService service = activeService.get();
        if (service == null) return;
        Window window = windowOf(service);
        if (window == null) return;
        new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> {
            try {
                if (!GboardFrostedGlassSettingsRuntime.isEnabled()) {
                    disable(window);
                } else if (canUseBackgroundBlur(service)) {
                    ensureHiddenApiAccess();
                    scheduleApply(window, service);
                }
            } catch (Throwable ignored) {
            }
        });
    }

    private static void queueApply(Window window, Context context, View decor, State state) {
        if (!state.active) return;
        if (state.pendingApply != null) {
            ImePerformanceMetrics.count(ImePerformanceMetrics.Event.COALESCED_APPLY);
            return;
        }
        state.scheduledDecor = decor;
        state.pendingApply = () -> {
            state.pendingApply = null;
            state.scheduledDecor = null;
            if (!state.active) return;
            synchronized (STATES) { if (STATES.get(window) != state) return; }
            verifyAndApply(window, context, state);
        };
        decor.postOnAnimation(state.pendingApply);
    }

    private static void installDecorLayoutObserver(Window window,
            Context context, View decor, State state) {
        if (state.decorLayoutObserverInstalled) return;
        View.OnLayoutChangeListener listener = (view, left, top, right, bottom,
                oldLeft, oldTop, oldRight, oldBottom) -> {
            if (!state.active || !GboardFrostedGlassSettingsRuntime.isEnabled()) return;
            queueApply(window, context, view, state);
        };
        decor.addOnLayoutChangeListener(listener);
        state.decorLayoutObserverInstalled = true;
        state.decorLayoutObserver = listener;
    }

    private static boolean canUseBackgroundBlur(Context context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || context == null) {
            return false;
        }
        try {
            WindowManager manager = context.getSystemService(WindowManager.class);
            return manager != null && manager.isCrossWindowBlurEnabled();
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static void scheduleApplyNow(Window window, Context context) {
        if (!GboardFlagRuntimeContext.isUserUnlocked(context)) return;
        try {
            State state = stateFor(window);
            WindowManager.LayoutParams attributes = window.getAttributes();
            if ((attributes.flags & WindowManager.LayoutParams.FLAG_BLUR_BEHIND) != 0)
                window.clearFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND);
            if (attributes.width != WindowManager.LayoutParams.MATCH_PARENT
                    || attributes.height != WindowManager.LayoutParams.WRAP_CONTENT)
                window.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT);
            if (attributes.gravity != Gravity.BOTTOM) window.setGravity(Gravity.BOTTOM);
            View decor = window.getDecorView();
            if (decor == null) {
                disable(window);
                return;
            }
            constrainKeyboardSurface(decor, state);
            installDecorLayoutObserver(window, context, decor, state);
            queueApply(window, context, decor, state);
        } catch (Throwable ignored) {
            disable(window);
        }
    }

    private static void verifyAndApplyNow(Window window, Context context, State state) {
        try {
            if (!GboardFrostedGlassSettingsRuntime.isEnabled()) {
                disable(window);
                return;
            }
            int radiusPx = GboardFrostedGlassSettingsRuntime.blurRadiusPx();
            int customOpacity = GboardFrostedGlassSettingsRuntime.customSurfaceAlpha();
            if (!isBoundedSurface(window)) {
                if (applyMiuiLocalBlur(window, window.getDecorView(), radiusPx,
                        customOpacity, state)) {
                    reconcileNavigation(window);
                    return;
                }
                clearBlurEffects(window, state);
                return;
            }
            if (!canUseBackgroundBlur(context)) {
                disable(window);
                return;
            }
            View decor = window.getDecorView();
            if (state.localBlurView != null || state.localRenderNode != null) clearBlurEffects(window, state);
            updateTheme(decor, customOpacity, state);
            // The blur surface takes its corners from the keyboard panel it sits behind.
            float[] corners = publicSurfaceRadiiPx(decor);
            boolean foreignBackground = !state.windowBackgroundChanged
                    || decor.getBackground() != state.blurBackground;
            boolean geometryChanged = state.blurBackground != null
                    && !Arrays.equals(corners, state.appliedCorners);
            if (!foreignBackground && !geometryChanged && state.windowBlurApplied
                    && state.appliedRadius == radiusPx) {
                updateSpecularSheetAndEngraving(decor, corners, state);
                ImePerformanceMetrics.count(ImePerformanceMetrics.Event.UNCHANGED_BLUR);
                return;
            }
            // Only a background this runtime did not install is the one to restore later.
            if (foreignBackground) state.originalWindowBackground = decor.getBackground();
            if (foreignBackground || geometryChanged) {
                if (state.blurBackground == null || geometryChanged) {
                    state.blurBackground = transparentBackground(corners);
                }
                window.setBackgroundDrawable(state.blurBackground);
                state.windowBackgroundChanged = true;
            }
            state.appliedCorners = corners;
            if (!state.windowBlurApplied || state.appliedRadius != radiusPx) window.setBackgroundBlurRadius(radiusPx);
            applyOptionalOneUiColorCurve(decor, radiusPx, corners, state);
            updateSpecularSheetAndEngraving(decor, corners, state);
            state.windowBlurApplied = true;
            state.applied = true;
            state.appliedRadius = radiusPx;
            reconcileNavigation(window);
        } catch (Throwable ignored) {
            disable(window);
        }
    }

    static boolean isBoundedSurface(int surfaceHeight, int displayHeight) {
        return surfaceHeight > 0 && displayHeight > 0
                && surfaceHeight < Math.round(displayHeight * 0.80f);
    }

    private static boolean isBoundedSurface(Window window) {
        View decor = window.getDecorView();
        if (decor == null || decor.getHeight() <= 0) {
            return false;
        }
        DisplayMetrics metrics = new DisplayMetrics();
        try {
            window.getWindowManager().getDefaultDisplay().getRealMetrics(metrics);
        } catch (Throwable ignored) {
            metrics.heightPixels = decor.getRootView().getHeight();
        }
        return isBoundedSurface(decor.getHeight(), metrics.heightPixels);
    }

    private static State stateFor(Window window) {
        synchronized (STATES) {
            State state = STATES.get(window);
            if (state == null) {
                state = new State(window);
                STATES.put(window, state);
            }
            return state;
        }
    }

    private static boolean applyMiuiLocalBlur(Window window, View decor, int radiusPx,
            int customOpacity, State state) {
        try {
            View keyboardRoot = findUsableViewWithTag(decor, KEYBOARD_ROOT_TAG);
            boolean docked = keyboardRoot != null;
            if (keyboardRoot == null) {
                keyboardRoot = findUsableViewWithTag(decor, FLOATING_KEYBOARD_ROOT_TAG);
            }
            if (keyboardRoot == null) {
                Log.w(TAG, "local blur root not found");
                return false;
            }
            float density = keyboardRoot.getResources().getDisplayMetrics().density;
            if (state.localBlurDrawable != null && (state.localBlurView != keyboardRoot
                    || keyboardRoot.getBackground() != state.installedLayers)) {
                clearSpecularSheetAndEngraving(state);
        clearOptionalOneUiColorCurve(window, state);
        restoreLocalBackground(state);
            }
            updateTheme(decor, customOpacity, state);
            if (state.localBlurView == keyboardRoot && state.localBlurDrawable != null) {
                Method setRadius = state.localBlurDrawable.getClass().getDeclaredMethod(
                        "setBlurRadius", int.class);
                setRadius.setAccessible(true);
                setRadius.invoke(state.localBlurDrawable, radiusPx);
                // The Rounded Keyboard Panel setting can change while the blur stays attached.
                float[] current = GboardFrostedGlassGeometry.surfaceRadiiPx(
                        docked, state.localNativeRadii, density);
                if (!Arrays.equals(current, state.appliedCorners)) {
                    applyBlurCorners(state.localBlurDrawable, current);
                    state.appliedCorners = current;
                }
                keyboardRoot.invalidate();
                return true;
            }
            Drawable original = keyboardRoot.getBackground();
            // Read the host's own shape before this runtime layers anything over it.
            float[] nativeRadii = GboardFrostedGlassGeometry.nativeRadiiPx(keyboardRoot, original);
            float[] corners = GboardFrostedGlassGeometry.surfaceRadiiPx(docked, nativeRadii, density);
            Object blurDrawable = null;
            try {
                blurDrawable = createBackgroundBlurDrawable(keyboardRoot, radiusPx, corners);
            } catch (ReflectiveOperationException | RuntimeException unavailable) {
                Log.i(TAG, "background blur drawable unavailable; trying RenderNode blur");
            }
            if (blurDrawable != null) {
                Drawable combined = localLayers(original, (Drawable) blurDrawable);
                keyboardRoot.setBackground(combined);
                // Give the newly attached blur a draw after the first frame, without relayout.
                keyboardRoot.postInvalidateOnAnimation();
                state.localBlurView = keyboardRoot;
                state.installedLayers = combined;
                state.localBlurDrawable = blurDrawable;
                state.localNativeRadii = nativeRadii;
                state.appliedCorners = corners;
                state.localOriginalBackground = original;
                state.localOriginalAlpha = state.originalSurfaceAlphas.getOrDefault(
                        keyboardRoot, original == null ? 255 : original.getAlpha());
                state.applied = true;
                return true;
            }
            View rootDecor = keyboardRoot.getRootView();
            if (rootDecor == null) {
                return false;
            }
            Field renderNodeField = View.class.getDeclaredField("mRenderNode");
            renderNodeField.setAccessible(true);
            Object renderNode = renderNodeField.get(rootDecor);
            if (renderNode == null) {
                return false;
            }
            state.localRenderNode = renderNode;
            state.localBlurView = rootDecor;
            Class<?> renderNodeClass = renderNode.getClass();
            Method setMode = renderNodeClass.getDeclaredMethod(
                    "setBackgroundBlurMode", int.class);
            Method setRadius = renderNodeClass.getDeclaredMethod(
                    "setBackgroundBlurRadius", int.class);
            Method setScale = renderNodeClass.getDeclaredMethod(
                    "setBackgroundBlurScaleRatio", float.class);
            Method setPath = renderNodeClass.getDeclaredMethod(
                    "setMiBackgroundBlurPath", Path.class);
            setMode.setAccessible(true);
            setRadius.setAccessible(true);
            setScale.setAccessible(true);
            setPath.setAccessible(true);
            int[] keyboardLocation = new int[2];
            int[] decorLocation = new int[2];
            keyboardRoot.getLocationInWindow(keyboardLocation);
            rootDecor.getLocationInWindow(decorLocation);
            float left = keyboardLocation[0] - decorLocation[0];
            float top = keyboardLocation[1] - decorLocation[1];
            float right = left + keyboardRoot.getWidth();
            float bottom = top + keyboardRoot.getHeight();
            Path blurPath = new Path();
            blurPath.addRoundRect(new RectF(left, top, right, bottom),
                    GboardFrostedGlassGeometry.perCorner(corners), Path.Direction.CW);
            state.appliedCorners = corners;
            boolean modeApplied = Boolean.TRUE.equals(setMode.invoke(renderNode, 1));
            boolean radiusApplied = Boolean.TRUE.equals(setRadius.invoke(renderNode, radiusPx));
            setScale.invoke(renderNode, 0.5f);
            setPath.invoke(renderNode, blurPath);
            try {
                Method setGlassRadius = renderNodeClass.getDeclaredMethod(
                        "setMiGlassBlurRadius", int.class, int.class);
                Method setGlassClip = renderNodeClass.getDeclaredMethod(
                        "setMiGlassClip", float.class, float.class, float.class, float.class);
                setGlassRadius.setAccessible(true);
                setGlassClip.setAccessible(true);
                setGlassRadius.invoke(renderNode, radiusPx, Math.min(radiusPx * 2, 320));
                setGlassClip.invoke(renderNode, left, top, right, bottom);
            } catch (Throwable ignored) {
                // Older Xiaomi builds expose only the standard RenderNode blur methods.
            }
            try {
                Method enhance = renderNodeClass.getDeclaredMethod(
                        "setMiBackgroundBlurEnhanceFlag", int.class);
                enhance.setAccessible(true);
                enhance.invoke(renderNode, 1);
            } catch (Throwable ignored) {
                // Enhancement is optional; mode + radius own the effect.
            }
            // Xiaomi's RenderNode path only becomes a backdrop sample when the Window
            // compositor blur is enabled as well. The path above clips it to the keyboard root.
            window.clearFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND);
            window.setBackgroundBlurRadius(radiusPx);
            state.windowBlurApplied = true;
            rootDecor.invalidate();
            state.applied = modeApplied || radiusApplied;
            return state.applied;
        } catch (Throwable throwable) {
            clearBlurEffects(window, state);
            Log.w(TAG, "clipped blur unavailable: " + throwable.getClass().getSimpleName(),
                    throwable);
            return false;
        }
    }

    /** Blur drawable bound to the window of {@code target}; null when it is not attached. */
    static Object createPanelBlur(View target, int radiusPx, float[] corners)
            throws ReflectiveOperationException {
        ensureHiddenApiAccess();
        return createBackgroundBlurDrawable(target, radiusPx, corners);
    }

    private static Object createBackgroundBlurDrawable(View target, int radiusPx,
            float[] corners) throws ReflectiveOperationException {
        Method getViewRoot = View.class.getDeclaredMethod("getViewRootImpl");
        getViewRoot.setAccessible(true);
        Object viewRoot = getViewRoot.invoke(target);
        if (viewRoot == null) {
            return null;
        }
        Method create = viewRoot.getClass().getDeclaredMethod("createBackgroundBlurDrawable");
        create.setAccessible(true);
        Object drawable = create.invoke(viewRoot);
        if (!(drawable instanceof Drawable)) {
            return null;
        }
        Method setRadius = drawable.getClass().getDeclaredMethod("setBlurRadius", int.class);
        Method setVisible = drawable.getClass().getDeclaredMethod(
                "setVisible", boolean.class, boolean.class);
        setRadius.setAccessible(true);
        setVisible.setAccessible(true);
        setRadius.invoke(drawable, radiusPx);
        applyBlurCorners(drawable, corners);
        setVisible.invoke(drawable, true, false);
        return drawable;
    }

    /**
     * Gives the platform blur drawable the same corners as the panel. A uniform radius works on
     * every build; per-corner radii need the four-value overload (top-left, top-right,
     * bottom-left, bottom-right in AOSP order).
     */
    private static void applyBlurCorners(Object drawable, float[] corners)
            throws ReflectiveOperationException {
        Class<?> type = drawable.getClass();
        if (!GboardFrostedGlassGeometry.isUniform(corners)) {
            try {
                Method four = type.getDeclaredMethod("setCornerRadius",
                        float.class, float.class, float.class, float.class);
                four.setAccessible(true);
                four.invoke(drawable, corners[0], corners[1], corners[3], corners[2]);
                return;
            } catch (NoSuchMethodException singleRadiusOnly) {
                // Fall through: the panel's own outline clips any rounded corner this leaves square.
            }
        }
        float single = Math.min(Math.min(corners[0], corners[1]), Math.min(corners[2], corners[3]));
        Method one = type.getDeclaredMethod("setCornerRadius", float.class);
        one.setAccessible(true);
        one.invoke(drawable, single);
    }

    private static View findUsableViewWithTag(View view, String expectedTag) {
        if (view == null) {
            return null;
        }
        Object tag = view.getTag();
        if (expectedTag.equals(tag) && isUsableRoot(view)) {
            return view;
        }
            if (view instanceof android.view.ViewGroup group) {
            for (int index = 0; index < group.getChildCount(); index++) {
                View match = findUsableViewWithTag(group.getChildAt(index), expectedTag);
                if (match != null) {
                    return match;
                }
            }
        }
        return null;
    }

    private static void ensureHiddenApiAccess() {
        if (HIDDEN_API_READY.get()) {
            return;
        }
        try {
            HiddenApiBypass.addHiddenApiExemptions("L");
            HIDDEN_API_READY.set(true);
            Log.i(TAG, "hidden API access enabled");
        } catch (Throwable failure) {
            Log.w(TAG, "hidden API access unavailable: "
                    + failure.getClass().getSimpleName());
        }
    }

    private static void constrainKeyboardSurface(View decor, State state) {
        View root = findVisibleViewWithTag(decor, KEYBOARD_ROOT_TAG);
        if (root == null) {
            root = findVisibleViewWithTag(decor, FLOATING_KEYBOARD_ROOT_TAG);
        }
        if (root == null) {
            Log.w(TAG, "keyboard surface tag not found");
            return;
        }
        setWrapContentBottom(root, state);
        View parent = root.getParent() instanceof View ? (View) root.getParent() : null;
        while (parent != null && parent != decor) {
            if ("com.google.android.libraries.inputmethod.inputview.InputView"
                    .equals(parent.getClass().getName())) {
                setWrapContentBottom(parent, state);
                break;
            }
            parent = parent.getParent() instanceof View ? (View) parent.getParent() : null;
        }
        View inputArea = decor.findViewById(android.R.id.inputArea);
        if (inputArea != null) setWrapContentBottom(inputArea, state);
    }

    private static void setWrapContentBottom(View view, State state) {
        ViewGroup.LayoutParams params = view.getLayoutParams();
        if (params != null) {
            if (!state.originalLayouts.containsKey(view)) {
                state.originalLayouts.put(view, new LayoutSnapshot(view));
            }
            boolean changed = params.height != ViewGroup.LayoutParams.WRAP_CONTENT;
            params.height = ViewGroup.LayoutParams.WRAP_CONTENT;
            if (params instanceof android.widget.FrameLayout.LayoutParams frame) {
                changed |= frame.gravity != Gravity.BOTTOM;
                frame.gravity = Gravity.BOTTOM;
            }
            if (changed) view.setLayoutParams(params);
        }
    }

    private static View findVisibleViewWithTag(View view, String expectedTag) {
        if (view == null) return null;
        if (expectedTag.equals(view.getTag()) && view.getVisibility() == View.VISIBLE) return view;
        if (view instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) {
                View found = findVisibleViewWithTag(group.getChildAt(i), expectedTag);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static boolean isUsableRoot(View view) {
        return view.getVisibility() == View.VISIBLE
                && view.getWidth() > 0
                && view.getHeight() > 0
                && view.isShown();
    }

    private static void reconcileNavigation(Window window) {
        if (GboardFrostedGlassSettingsRuntime.isSeamlessNavBarEnabled()) {
            GboardSeamlessNavBarRuntime.onFrostedSurfaceApplied(window);
        } else {
            GboardSeamlessNavBarRuntime.restore(window);
        }
    }

    private static void updateTheme(View decor, int opacity, State state) {
        int keys = GboardFrostedGlassSettingsRuntime.customKeyOpacity();
        if (keys < 0 && state.customKeyOpacity >= 0) restoreKeyOpacity(state);
        state.customKeyOpacity = keys;
        applyThemeOpacity(decor, opacity, state);
    }

    private static void applyThemeOpacityNow(View view, int customOpacity, State state) {
        if (state.customKeyOpacity >= 0 && view.getTag() instanceof String selector) {
            int kinds = targetKinds(selector);
            try {
                if ((kinds & TARGET_IDLE_FILL) != 0) {
                    applyIdleFillOpacity(view, view.getBackground(), state);
                } else if ((kinds & (TARGET_KEY | TARGET_ACTION_KEY)) != 0) {
                    applyKeyOpacity(view, view.getBackground(), state);
                    if ((kinds & TARGET_ACTION_KEY) != 0 && view instanceof android.widget.ImageView image)
                        applyKeyOpacity(view, image.getDrawable(), state);
                }
            } catch (RuntimeException unsupportedDrawable) {
                // A theme may own a non-mutable wrapper. Keep the remaining keys independent.
            }
        }
        Object tag = view.getTag();
        if (tag instanceof String tagString && isThemeSurfaceTag(tagString)) {
            Drawable background = view.getBackground();
            if (view != state.localBlurView && background != null
                    && background != state.localBlurDrawable
                    && state.surfaceBackgrounds.get(view) != background) {
                state.surfaceBackgrounds.put(view, background);
                state.originalSurfaceAlphas.put(view, background.getAlpha());
            }
            if (view != state.localBlurView && background != null
                    && background != state.localBlurDrawable) {
                int alpha = customOpacity >= 0 ? customOpacity : state.originalSurfaceAlphas.get(view);
                if (background.getAlpha() != alpha) {
                    background.setAlpha(alpha);
                    view.invalidate();
                }
            }
        }
        if (view instanceof android.view.ViewGroup group) {
            for (int index = 0; index < group.getChildCount(); index++) {
                applyThemeOpacity(group.getChildAt(index), customOpacity, state);
            }
        }
    }

    static Drawable localLayers(Drawable original, Drawable blur) {
        Drawable[] layers = original == null ? new Drawable[]{blur} : new Drawable[]{original, blur};
        return new LayerDrawable(layers) {
            @Override public void draw(Canvas canvas) {
                // Software previews cannot draw the blur's RenderNode.
                if (canvas.isHardwareAccelerated()) {
                    super.draw(canvas);
                } else if (original != null) {
                    original.draw(canvas);
                }
            }
        };
    }

    private static final int TARGET_SURFACE = 1;
    private static final int TARGET_KEY = 2;
    private static final int TARGET_ACTION_KEY = 4;
    private static final int TARGET_IDLE_FILL = 16;

    static int targetKinds(String tag) {
        if (tag == null) return 0;
        // Candidate fills belong to the theme, including their transparent released state.
        // Tracking a pressed fill here can make that released state visible again.
        if (hasSelectorToken(tag, ".for-candidate-key")) return 0;
        // Clipboard cards and contextual suggestion chips are theme-owned. The host binds and
        // recycles them outside the decor layout pass that applies key opacity, and their
        // fills are often faint translucent overlays: replacing that alpha with the key alpha
        // turns them into near-opaque fills under unchanged light text, and leaves recycled
        // siblings with the stock fill.
        if (hasSelectorToken(tag, ".keyboard-clipboard-item")
                || hasSelectorToken(tag, ".bg-chip-item-suggestion")
                || hasSelectorToken(tag, ".bg-chip-item-suggestion-widget")) return 0;
        int kinds = 0;
        if (tag.equals(".keytop") || tag.startsWith(".keytop.")
                || tag.equals(".space_bar") || tag.startsWith(".space_bar.")
                || tag.equals(".background-icon.for-mic")
                || tag.startsWith(".background-icon.for-mic.")
                || tag.equals(".access-point-menu-icon")
                || tag.startsWith(".access-point-menu-icon.")
                || hasSelectorToken(tag, ".access-point-item-background")
                // One-handed mode's side buttons (full width, switch side, resize) are keycaps too.
                || hasSelectorToken(tag, ".side-frame-button")
                // Expression pages: the search pill and the circular back button.
                || tag.equals(".expression-search-box")
                || tag.startsWith(".expression-search-box.")
                || tag.equals(".nav_back_key") || tag.startsWith(".nav_back_key.")) {
            kinds |= TARGET_KEY;
        }
        // Expression footer tabs: the theme draws the selected tab with an accent fill.
        if (tag.equals(".scrollable-expression-tab")
                || tag.startsWith(".scrollable-expression-tab.")) {
            kinds |= TARGET_KEY | TARGET_IDLE_FILL;
        }
        if (tag.equals(".background-icon.for-action-key")
                || tag.startsWith(".background-icon.for-action-key.")) {
            kinds |= TARGET_ACTION_KEY;
        }
        if (isThemeSurfaceTag(tag)) kinds |= TARGET_SURFACE;
        return kinds;
    }

    private static boolean hasSelectorToken(String tag, String token) {
        return tag.endsWith(token) || tag.contains(token + ".");
    }

    private static void applyKeyOpacity(View view, Drawable source, State state) {
        applyKeyOpacity(view, source, state, false);
    }

    /** @param scaleOriginal multiply the theme's own alpha instead of replacing it */
    private static void applyKeyOpacity(
            View view, Drawable source, State state, boolean scaleOriginal) {
        Drawable target = opacityTarget(source);
        if (target == null) return;
        SurfaceAlpha saved = state.originalKeyAlphas.get(target);
        int current = target.getAlpha();
        if (saved == null) {
            // Transparent placeholders are not visible keycaps; do not create a fill.
            if (current == 0) return;
            target.mutate();
            saved = new SurfaceAlpha(current);
            state.originalKeyAlphas.put(target, saved);
        } else if (current == 0 && saved.observed != 0) {
            // Theme state transition returned to a transparent idle/released fill.
            state.originalKeyAlphas.remove(target);
            return;
        }
        int alpha = scaleOriginal
                ? scaledAlpha(saved.original, state.customKeyOpacity) : state.customKeyOpacity;
        if (saved.requested != alpha || saved.observed != current) {
            if (current != alpha) setSurfaceAlpha(target, alpha);
            saved.requested = alpha;
            saved.observed = target.getAlpha();
            if (saved.observed != current) view.invalidate();
        }
    }

    static int scaledAlpha(int original, int opacity) {
        return Math.round(original * opacity / 255f);
    }

    /**
     * Fades every state fill except the selected one. Child alphas are set directly: the
     * container's own alpha is never set, so a state change does not copy it onto the
     * selected fill. Without a state list, the whole fill follows the key opacity.
     * The theme's alpha is scaled, not replaced: dark themes draw the idle tab as 10% white,
     * which a replaced alpha turns into a near-opaque white fill under the light icon.
     */
    static void applyIdleFillOpacity(View view, Drawable source, State state) {
        Drawable target = opacityTarget(source);
        List<Drawable> fills = idleFills(target);
        if (fills.isEmpty()) {
            if (!(target instanceof android.graphics.drawable.StateListDrawable)) {
                applyKeyOpacity(view, source, state, true);
            }
            return;
        }
        for (int i = 0; i < fills.size(); i++) applyKeyOpacity(view, fills.get(i), state, true);
    }

    /** State fills of a state list that are not drawn for the selected state. */
    private static List<Drawable> idleFills(Drawable drawable) {
        List<Drawable> fills = new ArrayList<>();
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q
                || !(drawable instanceof android.graphics.drawable.StateListDrawable states)) {
            return fills;
        }
        int count = states.getStateCount();
        List<Drawable> selected = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            if (hasState(states.getStateSet(i), android.R.attr.state_selected)) {
                selected.add(states.getStateDrawable(i));
            }
        }
        for (int i = 0; i < count; i++) {
            if (hasState(states.getStateSet(i), android.R.attr.state_selected)) continue;
            Drawable fill = states.getStateDrawable(i);
            // A fill shared with the selected state keeps the theme color too.
            if (fill != null && !fills.contains(fill) && !selected.contains(fill)) fills.add(fill);
        }
        return fills;
    }

    private static boolean hasState(int[] stateSet, int state) {
        if (stateSet == null) return false;
        for (int value : stateSet) if (value == state) return true;
        return false;
    }

    private static void restoreKeyOpacity(State state) {
        restoreAlphas(state.originalKeyAlphas);
    }

    private static void restoreAlphas(Map<Drawable, SurfaceAlpha> alphas) {
        if (alphas.isEmpty()) return;
        for (Map.Entry<Drawable, SurfaceAlpha> entry : alphas.entrySet()) {
            try { setSurfaceAlpha(entry.getKey(), entry.getValue().original); }
            catch (Throwable ignored) { /* A bad theme drawable must not strand the other surfaces. */ }
        }
        alphas.clear();
    }

    private static Drawable opacityTarget(Drawable drawable) {
        // Some stock wrappers intentionally reject setAlpha; their public child still
        // supports it. Keep the wrapper installed so its outline/state/shape remain stock.
        // For RippleDrawable (e.g. header access-point pills), fade only the background
        // fill layer so the ripple mask and press highlight remain untouched.
        for (int depth = 0; depth < 16; depth++) {
            if (drawable instanceof DrawableWrapper wrapper) {
                drawable = wrapper.getDrawable();
            } else if (drawable instanceof android.graphics.drawable.RippleDrawable ripple) {
                Drawable background = ripple.findDrawableByLayerId(android.R.id.background);
                if (background == null || background == drawable) return null;
                drawable = background;
            } else {
                break;
            }
        }
        return drawable;
    }

    private static void setSurfaceAlpha(Drawable drawable, int alpha) {
        if (drawable instanceof ColorDrawable color) {
            // ColorDrawable.setAlpha multiplies its base color alpha and can read back
            // 76 for an opaque color requested at 77. Override only the alpha channel;
            // this also makes restoring a translucent original exact, without RGB drift.
            color.setColor((color.getColor() & 0x00ffffff) | (alpha << 24));
        } else {
            drawable.setAlpha(alpha);
        }
    }

    private static final class SurfaceAlpha {
        final int original;
        int requested = -1;
        int observed;

        SurfaceAlpha(int original) {
            this.original = original;
            observed = original;
        }
    }

    static boolean isThemeSurfaceTag(String tag) {
        return tag.equals(".navbar.for-expression-footer")
                || tag.startsWith(".navbar.for-expression-footer.")
                || tag.equals(".keyboard-base-area")
                || tag.equals(".keyboard-base-area.keyboard-outline")
                || tag.contains(".keyboard-header-area")
                || tag.contains(".keyboard-body-area")
                || tag.startsWith(".candidates-area");
    }

    private static void restoreLocalBackground(State state) {
        restoreKeyOpacity(state);
        for (Map.Entry<View, Integer> entry : state.originalSurfaceAlphas.entrySet()) {
            Drawable background = entry.getKey().getBackground();
            if (background != null && background == state.surfaceBackgrounds.get(entry.getKey())) {
                background.setAlpha(entry.getValue());
                entry.getKey().invalidate();
            }
        }
        if (state.localBlurView != null && state.localBlurDrawable != null) {
            if (state.localBlurView.getBackground() == state.installedLayers)
                state.localBlurView.setBackground(state.localOriginalBackground);
            if (state.localOriginalBackground != null) {
                state.localOriginalBackground.setAlpha(state.localOriginalAlpha);
            }
            state.localBlurView.invalidate();
        }
        state.localBlurView = null;
        state.localBlurDrawable = null;
        state.installedLayers = null;
        state.localOriginalBackground = null;
        state.localOriginalAlpha = 255;
        state.localNativeRadii = null;
        state.appliedCorners = null;
        state.originalSurfaceAlphas.clear();
        state.surfaceBackgrounds.clear();
    }

    /** Corners of the window blur surface, from the keyboard panel it sits behind. */
    private static float[] publicSurfaceRadiiPx(View decor) {
        View root = findVisibleViewWithTag(decor, KEYBOARD_ROOT_TAG);
        boolean docked = root != null;
        if (root == null) root = findVisibleViewWithTag(decor, FLOATING_KEYBOARD_ROOT_TAG);
        float density = decor.getResources().getDisplayMetrics().density;
        float[] nativeRadii = root == null ? null
                : GboardFrostedGlassGeometry.nativeRadiiPx(root, root.getBackground());
        // With no recognised panel there is nothing to match: keep the surface square.
        return GboardFrostedGlassGeometry.surfaceRadiiPx(root == null || docked, nativeRadii, density);
    }

    private static Drawable transparentBackground(float[] corners) {
        GradientDrawable background = new GradientDrawable();
        background.setColor(Color.TRANSPARENT);
        if (GboardFrostedGlassGeometry.isUniform(corners)) {
            background.setCornerRadius(corners[0]);
        } else {
            background.setCornerRadii(GboardFrostedGlassGeometry.perCorner(corners));
        }
        return background;
    }

    private static void disable(Window window) {
        State state;
        synchronized (STATES) {
            state = STATES.remove(window);
        }
        if (state == null) return;
        state.active = false;
        if (state.pendingApply != null && state.scheduledDecor != null)
            state.scheduledDecor.removeCallbacks(state.pendingApply);
        state.pendingApply = null; state.scheduledDecor = null;
        if (state.decorLayoutObserverInstalled) {
            View decor = window.getDecorView();
            if (decor != null) decor.removeOnLayoutChangeListener(state.decorLayoutObserver);
            state.decorLayoutObserverInstalled = false;
        }
        clearBlurEffects(window, state);
        try {
            restoreKeyboardLayout(state);
        } catch (Throwable ignored) {
            // Layout restoration is independent of blur cleanup.
        }
        try {
            window.setLayout(state.originalWidth, state.originalHeight);
            window.setGravity(state.originalGravity);
        } catch (Throwable ignored) {
            // Window geometry restoration is best effort.
        }
        Log.i(TAG, "cleared");
    }

    private static Window windowOf(InputMethodService service) {
        try {
            Dialog dialog = service.getWindow();
            return dialog == null ? null : dialog.getWindow();
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static Context contextOf(Window window) {
        try {
            Context context = window.getContext();
            while (context instanceof ContextWrapper wrapper && context != wrapper.getBaseContext()) {
                if (context instanceof InputMethodService) {
                    return context;
                }
                context = wrapper.getBaseContext();
            }
            return context;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static void clearBlurEffectsNow(Window window, State state) {
        GboardSeamlessNavBarRuntime.restore(window);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && state.windowBlurApplied) {
            try {
                window.setBackgroundBlurRadius(0);
            } catch (Throwable ignored) {
                // Best-effort cleanup on devices with an OEM blur implementation.
            }
            state.windowBlurApplied = false;
        }
        if (state.localRenderNode != null) {
            try {
                Class<?> renderNodeClass = state.localRenderNode.getClass();
                Method setRadius = renderNodeClass.getDeclaredMethod(
                        "setBackgroundBlurRadius", int.class);
                Method setMode = renderNodeClass.getDeclaredMethod(
                        "setBackgroundBlurMode", int.class);
                setRadius.setAccessible(true);
                setMode.setAccessible(true);
                setRadius.invoke(state.localRenderNode, 0);
                setMode.invoke(state.localRenderNode, 0);
                if (state.localBlurView != null) state.localBlurView.invalidate();
            } catch (Throwable ignored) {
                // Continue restoring view backgrounds and original layout state.
            }
            state.localRenderNode = null;
        }
        clearSpecularSheetAndEngraving(state);
        clearOptionalOneUiColorCurve(window, state);
        restoreLocalBackground(state);
        if (state.windowBackgroundChanged) {
            View decor = window.getDecorView();
            if (decor != null && decor.getBackground() == state.blurBackground) {
                window.setBackgroundDrawable(state.originalWindowBackground);
                decor.setBackground(state.originalWindowBackground);
            }
            state.windowBackgroundChanged = false;
        }
        state.applied = false;
    }

    static final class State {
        final Map<Drawable, SurfaceAlpha> originalKeyAlphas = new WeakHashMap<>();
        int customKeyOpacity = -1;
        final Drawable originalBackground;
        final int originalWidth;
        final int originalHeight;
        final int originalGravity;
        boolean applied;
        int appliedRadius;
        boolean windowBlurApplied;
        boolean windowBackgroundChanged;
        Drawable originalWindowBackground;
        View localBlurView;
        Object localRenderNode;
        Object localBlurDrawable;
        /** Corners last given to the blur surface, so a change in the panel's shape is noticed. */
        float[] appliedCorners;
        /** The host's own panel shape, read before any layer was installed over it. */
        float[] localNativeRadii;
        Drawable installedLayers;
        final Map<View, Drawable> surfaceBackgrounds = new IdentityHashMap<>();
        Drawable localOriginalBackground;
        int localOriginalAlpha = 255;
        final Map<View, Integer> originalSurfaceAlphas = new IdentityHashMap<>();
        final Map<View, LayoutSnapshot> originalLayouts = new IdentityHashMap<>();
        boolean active = true;
        View scheduledDecor;
        Runnable pendingApply;
        Drawable blurBackground;
        boolean decorLayoutObserverInstalled;
        View.OnLayoutChangeListener decorLayoutObserver;
        View specularHostView;
        FrostedGlassSheetDrawable specularSheetDrawable;
        final Map<View, FrostedGlassSheetDrawable.EngravedKeyOutlineDrawable> engravedKeys =
                new WeakHashMap<>();
        boolean semBlurApplied;
        View semBlurTarget;

        State(Window window) {
            WindowManager.LayoutParams attributes = window.getAttributes();
            originalBackground = window.getDecorView() == null
                    ? null : window.getDecorView().getBackground();
            originalWidth = attributes == null
                    ? WindowManager.LayoutParams.MATCH_PARENT : attributes.width;
            originalHeight = attributes == null
                    ? WindowManager.LayoutParams.MATCH_PARENT : attributes.height;
            originalGravity = attributes == null ? Gravity.NO_GRAVITY : attributes.gravity;
        }
    }

    private static void restoreKeyboardLayout(State state) {
        for (Map.Entry<View, LayoutSnapshot> entry : state.originalLayouts.entrySet()) {
            View view = entry.getKey();
            LayoutSnapshot snapshot = entry.getValue();
            ViewGroup.LayoutParams params = view.getLayoutParams();
            if (params == null) continue;
            params.height = snapshot.height;
            if (params instanceof android.widget.FrameLayout.LayoutParams frame
                    && snapshot.frameGravity != null) {
                frame.gravity = snapshot.frameGravity;
            }
            view.setLayoutParams(params);
        }
        state.originalLayouts.clear();
    }

    private static final class LayoutSnapshot {
        final int height;
        final Integer frameGravity;

        LayoutSnapshot(View view) {
            ViewGroup.LayoutParams params = view.getLayoutParams();
            height = params == null ? ViewGroup.LayoutParams.WRAP_CONTENT : params.height;
            frameGravity = params instanceof android.widget.FrameLayout.LayoutParams frame
                    ? frame.gravity : null;
        }
    }

    private static void scheduleApply(Window window, Context context) {
        long start = ImePerformanceMetrics.begin();
        try { scheduleApplyNow(window, context); }
        finally { ImePerformanceMetrics.end(ImePerformanceMetrics.Event.BLUR_SCHEDULE, start); }
    }

    private static void verifyAndApply(Window window, Context context, State state) {
        long start = ImePerformanceMetrics.begin();
        try { verifyAndApplyNow(window, context, state); }
        finally { ImePerformanceMetrics.end(ImePerformanceMetrics.Event.BLUR_APPLY, start); }
    }

    private static void clearBlurEffects(Window window, State state) {
        long start = ImePerformanceMetrics.begin();
        try { clearBlurEffectsNow(window, state); }
        finally { ImePerformanceMetrics.end(ImePerformanceMetrics.Event.BLUR_CLEAR, start); }
    }

    private static void applyThemeOpacity(View view, int customOpacity, State state) {
        long start = ImePerformanceMetrics.begin();
        try { applyThemeOpacityNow(view, customOpacity, state); }
        finally { ImePerformanceMetrics.end(ImePerformanceMetrics.Event.THEME_OPACITY, start); }
    }

    // ---- Continuous specular sheet overlay, recessed key outlines & optional One UI SemBlurInfo ----

    private static void updateSpecularSheetAndEngraving(View decor, float[] corners, State state) {
        if (decor == null) return;
        View panelRoot = findVisibleViewWithTag(decor, KEYBOARD_ROOT_TAG);
        if (panelRoot == null) {
            panelRoot = findVisibleViewWithTag(decor, FLOATING_KEYBOARD_ROOT_TAG);
        }
        if (panelRoot == null || panelRoot.getWidth() <= 0 || panelRoot.getHeight() <= 0) {
            return;
        }
        boolean dark = (panelRoot.getResources().getConfiguration().uiMode
                & android.content.res.Configuration.UI_MODE_NIGHT_MASK)
                == android.content.res.Configuration.UI_MODE_NIGHT_YES;
        float density = panelRoot.getResources().getDisplayMetrics().density;
        int specular = GboardFrostedGlassSettingsRuntime.specularIntensity();
        int spread = GboardFrostedGlassSettingsRuntime.edgeSpread();

        if (state.specularHostView != panelRoot || state.specularSheetDrawable == null) {
            clearSpecularSheetOnly(state);
            FrostedGlassSheetDrawable sheet = new FrostedGlassSheetDrawable();
            sheet.configure(density, corners, dark, specular, spread);
            sheet.setBounds(0, 0, panelRoot.getWidth(), panelRoot.getHeight());
            panelRoot.getOverlay().add(sheet);
            state.specularHostView = panelRoot;
            state.specularSheetDrawable = sheet;
        } else {
            state.specularSheetDrawable.configure(density, corners, dark, specular, spread);
            state.specularSheetDrawable.setBounds(0, 0, panelRoot.getWidth(), panelRoot.getHeight());
        }

        float engraveDp = GboardFrostedGlassSettingsRuntime.engraveWidthDp();
        if (engraveDp <= 0.05f) {
            clearEngravedKeys(state);
        } else {
            applyEngravedKeyOutlines(panelRoot, density, engraveDp, dark, state);
        }
    }

    private static void applyEngravedKeyOutlines(
            View view, float density, float engraveDp, boolean dark, State state) {
        if (view == null || view.getVisibility() != View.VISIBLE) return;
        Object tag = view.getTag();
        if (tag instanceof String selector) {
            int kinds = targetKinds(selector);
            if ((kinds & TARGET_KEY) != 0 && view.getWidth() > 0 && view.getHeight() > 0) {
                FrostedGlassSheetDrawable.EngravedKeyOutlineDrawable outline =
                        state.engravedKeys.get(view);
                float keyRadius = Math.min(view.getHeight() * 0.22f, 8f * density);
                if (outline == null) {
                    outline = new FrostedGlassSheetDrawable.EngravedKeyOutlineDrawable();
                    outline.configure(density, engraveDp, dark, keyRadius);
                    outline.setBounds(0, 0, view.getWidth(), view.getHeight());
                    view.getOverlay().add(outline);
                    state.engravedKeys.put(view, outline);
                } else {
                    outline.configure(density, engraveDp, dark, keyRadius);
                    outline.setBounds(0, 0, view.getWidth(), view.getHeight());
                }
            }
        }
        if (view instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) {
                applyEngravedKeyOutlines(group.getChildAt(i), density, engraveDp, dark, state);
            }
        }
    }

    private static void clearSpecularSheetOnly(State state) {
        if (state.specularHostView != null && state.specularSheetDrawable != null) {
            try {
                state.specularHostView.getOverlay().remove(state.specularSheetDrawable);
            } catch (Throwable ignored) {
            }
        }
        state.specularHostView = null;
        state.specularSheetDrawable = null;
    }

    private static void clearEngravedKeys(State state) {
        for (Map.Entry<View, FrostedGlassSheetDrawable.EngravedKeyOutlineDrawable> entry
                : state.engravedKeys.entrySet()) {
            View v = entry.getKey();
            if (v != null && entry.getValue() != null) {
                try {
                    v.getOverlay().remove(entry.getValue());
                } catch (Throwable ignored) {
                }
            }
        }
        state.engravedKeys.clear();
    }

    private static void clearSpecularSheetAndEngraving(State state) {
        clearSpecularSheetOnly(state);
        clearEngravedKeys(state);
    }

    /**
     * Optional Samsung One UI {@code SemBlurInfo} color curve enrichment (saturation/luminance
     * boost so the compositor blur never looks washed-out). Falls back cleanly to standard AOSP
     * {@code Window.setBackgroundBlurRadius} on non-Samsung devices or if unavailable.
     */
    private static void applyOptionalOneUiColorCurve(
            View decor, int radiusPx, float[] corners, State state) {
        if (decor == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return;
        try {
            Class<?> builderClass = Class.forName("android.view.SemBlurInfo$Builder");
            Class<?> infoClass = Class.forName("android.view.SemBlurInfo");
            Method semSetBlurInfo = View.class.getMethod("semSetBlurInfo", infoClass);
            Object builder = builderClass.getConstructor(int.class).newInstance(0); // BLUR_MODE_WINDOW = 0
            builderClass.getMethod("setRadius", int.class).invoke(builder, radiusPx);
            boolean dark = (decor.getResources().getConfiguration().uiMode
                    & android.content.res.Configuration.UI_MODE_NIGHT_MASK)
                    == android.content.res.Configuration.UI_MODE_NIGHT_YES;
            try {
                // COLOR_CURVE_PRESET_DIM_BACKGROUND_LIGHT (12) / DARK (15)
                int preset = dark ? 15 : 12;
                builderClass.getMethod("setColorCurvePreset", int.class).invoke(builder, preset);
            } catch (Throwable ignored) {
                // Optional on older One UI versions.
            }
            if (corners != null && corners.length == 4) {
                try {
                    builderClass.getMethod("setBackgroundCornerRadius", float.class, float.class,
                            float.class, float.class).invoke(builder, corners[0], corners[1],
                            corners[2], corners[3]);
                } catch (Throwable ignored) {
                }
            }
            Object blurInfo = builderClass.getMethod("build").invoke(builder);
            semSetBlurInfo.invoke(decor, blurInfo);
            state.semBlurApplied = true;
            state.semBlurTarget = decor;
        } catch (Throwable ignored) {
            // Non-One UI or unsupported signature: AOSP Window.setBackgroundBlurRadius remains active.
        }
    }

    private static void clearOptionalOneUiColorCurve(Window window, State state) {
        if (!state.semBlurApplied) return;
        try {
            View target = state.semBlurTarget != null ? state.semBlurTarget : window.getDecorView();
            if (target != null) {
                Class<?> infoClass = Class.forName("android.view.SemBlurInfo");
                Method semSetBlurInfo = View.class.getMethod("semSetBlurInfo", infoClass);
                semSetBlurInfo.invoke(target, new Object[]{null});
            }
        } catch (Throwable ignored) {
        }
        state.semBlurApplied = false;
        state.semBlurTarget = null;
    }

}
