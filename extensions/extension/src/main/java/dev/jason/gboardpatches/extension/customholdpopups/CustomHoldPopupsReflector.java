/* Ported and adapted from GinType (GPLv3). */
package dev.jason.gboardpatches.extension.customholdpopups;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.inputmethodservice.InputMethodService;
import android.util.TypedValue;
import android.view.View;
import android.view.inputmethod.InputConnection;

/** Minimal theme/IME helper for Custom Hold Popups without external module dependencies. */
final class CustomHoldPopupsReflector {
    private static volatile int lastAccentRgb = 0;

    private CustomHoldPopupsReflector() {
    }

    static boolean isKeyboardDark(View view) {
        Context ctx = view != null ? view.getContext() : null;
        if (ctx == null) {
            return false;
        }
        return (ctx.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
    }

    static int resolveNormalAccentColor(Context context, boolean nightMode) {
        if (lastAccentRgb != 0) {
            return 0xFF000000 | (lastAccentRgb & 0x00FFFFFF);
        }
        if (context != null) {
            try {
                TypedValue tv = new TypedValue();
                if (context.getTheme().resolveAttribute(android.R.attr.colorAccent, tv, true)) {
                    return tv.data;
                }
            } catch (Throwable ignored) {
            }
        }
        return nightMode ? 0xFFA8C7FA : 0xFF1A73E8;
    }

    static int resolveNormalAccentColor(View view, Context context, boolean dark) {
        return resolveNormalAccentColor(context != null ? context : (view != null ? view.getContext() : null), dark);
    }

    static int sampleViewDrawableRgb(View view) {
        if (view == null) {
            return 0;
        }
        Drawable bg = view.getBackground();
        if (bg instanceof ColorDrawable) {
            int color = ((ColorDrawable) bg).getColor();
            if (Color.alpha(color) > 32) {
                return color & 0x00FFFFFF;
            }
        }
        return 0;
    }

    static void recordKeyboardThemeAccent(int rgb) {
        if (rgb != 0) {
            lastAccentRgb = rgb & 0x00FFFFFF;
        }
    }

    static InputConnection resolveInputConnectionViaHierarchy(View view) {
        if (view == null) {
            return null;
        }
        Context ctx = view.getContext();
        while (ctx instanceof ContextWrapper) {
            if (ctx instanceof InputMethodService) {
                return ((InputMethodService) ctx).getCurrentInputConnection();
            }
            ctx = ((ContextWrapper) ctx).getBaseContext();
        }
        if (ctx instanceof InputMethodService) {
            return ((InputMethodService) ctx).getCurrentInputConnection();
        }
        return null;
    }
}
