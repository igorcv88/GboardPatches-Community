package dev.jason.gboardpatches.extension.frostedglass;

import android.os.Build;
import android.view.Window;

/** Thin lifecycle adapter; Gboard version bindings stay in the patch module. */
public final class GboardFrostedGlassLifecycleRuntime {
    private GboardFrostedGlassLifecycleRuntime() {}

    public static void afterConfigureWindow(Window window, boolean fullscreen, boolean candidatesOnly) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return;
        try {
            GboardFrostedGlassRuntime.afterConfigureWindow(window, fullscreen, candidatesOnly);
        } catch (Throwable ignored) {
            // Leave the stock IME lifecycle in effect.
        }
    }
    public static void onInputViewStarted(Object receiver) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return;
        try {
            if (receiver instanceof android.content.Context ctx) {
                dev.jason.gboardpatches.extension.keyboardstyle.StyleDeprecationMigrator
                        .migrateIfNeeded(ctx);
            }
            GboardFrostedGlassRuntime.onWindowShown(receiver);
        } catch (Throwable ignored) {
            // Leave the stock IME lifecycle in effect.
        }
    }
    public static void onInputWindowHidden(Object receiver) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return;
        try {
            GboardFrostedGlassRuntime.onWindowHidden(receiver);
        } catch (Throwable ignored) {
            // Leave the stock IME lifecycle in effect.
        }
    }
    /** Entry of the nav-bar styling method; returns the model to apply. */
    public static Object onApplyNavBarEntry(Window window, Object owner, Object params) {
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.S) return params;
        try {
            return GboardSeamlessNavBarRuntime.onApplyNavBarEntry(window, owner, params);
        } catch (Throwable ignored) {
            return params;
        }
    }
    /** Before each return of the nav-bar styling method. */
    public static void onApplyNavBarExit(Object params) {
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.S) return;
        try {
            GboardSeamlessNavBarRuntime.onApplyNavBarExit(params);
        } catch (Throwable ignored) { /* Stock navigation styling stays in effect. */ }
    }
}
