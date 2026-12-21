package dev.jason.gboardpatches.extension.iosstyle;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.graphics.drawable.LayerDrawable;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import dev.jason.gboardpatches.extension.keyboardstyle.KeyboardStyle;
import dev.jason.gboardpatches.extension.keyboardstyle.KeyboardStyleSettings;
import dev.jason.gboardpatches.extension.settings.GboardPatchesSettings;

/**
 * Runtime for iOS Keyboard Style (C9 / ID 132).
 *
 * <p>Acts exclusively when {@link KeyboardStyle#IOS_STYLE} is selected in C0. Applies iOS key
 * proportions, 5dp corner radius with 1dp bottom drop shadow, light/dark iOS surface palette,
 * proportional body height scaling (respecting manual resize), and iOS press highlight feedback
 * without remapping keys or disturbing Gboard's native spatial touch-correction bounds.</p>
 */
public final class IosStyleRuntime {
    public static final String PREF_KEY_BODY_HEIGHT_SCALE = "pref_ios_style_body_height_scale_pct";
    public static final int DEFAULT_BODY_HEIGHT_SCALE_PCT = 100;
    public static final int MIN_BODY_HEIGHT_SCALE_PCT = 88;
    public static final int MAX_BODY_HEIGHT_SCALE_PCT = 116;

    private static final int LIGHT_KEY_BG = 0xFFFFFFFF;
    private static final int LIGHT_KEY_SHADOW = 0xFF898A8D;
    private static final int LIGHT_MOD_BG = 0xFFACB3BF;
    private static final int LIGHT_KEY_PRESSED = 0xFFE5E7EC;
    private static final int LIGHT_TEXT = 0xFF000000;

    private static final int DARK_KEY_BG = 0xFF535355;
    private static final int DARK_KEY_SHADOW = 0xFF1C1C1E;
    private static final int DARK_MOD_BG = 0xFF38383A;
    private static final int DARK_KEY_PRESSED = 0xFF6B6B6E;
    private static final int DARK_TEXT = 0xFFFFFFFF;

    private static final int TAG_IOS_APPLIED = 0x7f0b7901;

    private IosStyleRuntime() {
    }

    public static boolean isActive(Context context) {
        if (context == null) {
            return false;
        }
        try {
            SharedPreferences prefs = GboardPatchesSettings.preferences(context);
            return KeyboardStyleSettings.explicit(prefs) == KeyboardStyle.IOS_STYLE;
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static void setEnabled(Context context, boolean enabled) {
        if (context == null) {
            return;
        }
        SharedPreferences prefs = GboardPatchesSettings.preferences(context);
        if (enabled) {
            KeyboardStyleSettings.write(prefs.edit(), KeyboardStyle.IOS_STYLE);
        } else if (KeyboardStyleSettings.explicit(prefs) == KeyboardStyle.IOS_STYLE) {
            KeyboardStyleSettings.write(prefs.edit(), KeyboardStyle.NATIVE);
        }
    }

    public static int readBodyHeightScalePct(Context context) {
        if (context == null) {
            return DEFAULT_BODY_HEIGHT_SCALE_PCT;
        }
        try {
            int raw = GboardPatchesSettings.preferences(context)
                    .getInt(PREF_KEY_BODY_HEIGHT_SCALE, DEFAULT_BODY_HEIGHT_SCALE_PCT);
            return Math.max(MIN_BODY_HEIGHT_SCALE_PCT, Math.min(MAX_BODY_HEIGHT_SCALE_PCT, raw));
        } catch (Throwable ignored) {
            return DEFAULT_BODY_HEIGHT_SCALE_PCT;
        }
    }

    public static void writeBodyHeightScalePct(Context context, int pct) {
        if (context == null) {
            return;
        }
        int clamped = Math.max(MIN_BODY_HEIGHT_SCALE_PCT, Math.min(MAX_BODY_HEIGHT_SCALE_PCT, pct));
        GboardPatchesSettings.preferences(context)
                .edit().putInt(PREF_KEY_BODY_HEIGHT_SCALE, clamped).commit();
    }

    /** SoftKey composer entry point (afterOrder = 700). */
    public static void afterSoftKeyBound(Object keyViewObj, Object softKeyDef) {
        if (!(keyViewObj instanceof View)) {
            return;
        }
        View keyView = (View) keyViewObj;
        Context context = keyView.getContext();
        if (context == null || !isActive(context)) {
            return;
        }
        try {
            if (isHeaderArea(keyView)) {
                return;
            }
            boolean dark = isDarkMode(context);
            boolean modifier = isModifierKey(keyView);
            applyKeyVisual(keyView, context, dark, modifier, false);
            applyProportionalHeight(keyView, context);
            keyView.setTag(TAG_IOS_APPLIED, modifier ? Boolean.TRUE : Boolean.FALSE);
        } catch (Throwable ignored) {
            // Never disrupt typing or native spatial correction.
        }
    }

    /** Observer called on SoftKeyView.m(Z)V / setPressed(Z)V without consuming touch events. */
    public static void onSoftKeyPressed(View keyView, boolean pressed) {
        if (keyView == null) {
            return;
        }
        Context context = keyView.getContext();
        if (context == null || !isActive(context)) {
            return;
        }
        try {
            Object tag = keyView.getTag(TAG_IOS_APPLIED);
            if (!(tag instanceof Boolean)) {
                return;
            }
            boolean dark = isDarkMode(context);
            boolean modifier = (Boolean) tag;
            applyKeyVisual(keyView, context, dark, modifier, pressed);
            keyView.setElevation(pressed ? dp(context, 3f) : 0f);
        } catch (Throwable ignored) {
        }
    }

    private static void applyKeyVisual(View keyView, Context context, boolean dark, boolean modifier,
            boolean pressed) {
        int faceColor;
        if (pressed) {
            faceColor = dark ? DARK_KEY_PRESSED : LIGHT_KEY_PRESSED;
        } else if (modifier) {
            faceColor = dark ? DARK_MOD_BG : LIGHT_MOD_BG;
        } else {
            faceColor = dark ? DARK_KEY_BG : LIGHT_KEY_BG;
        }
        int shadowColor = dark ? DARK_KEY_SHADOW : LIGHT_KEY_SHADOW;
        float cornerRadius = dp(context, 5.2f);
        int shadowOffset = Math.max(1, Math.round(dp(context, 1f)));
        int insetH = Math.max(1, Math.round(dp(context, 2.5f)));
        int insetV = Math.max(1, Math.round(dp(context, 4f)));

        GradientDrawable shadow = new GradientDrawable();
        shadow.setColor(shadowColor);
        shadow.setCornerRadius(cornerRadius);

        GradientDrawable face = new GradientDrawable();
        face.setColor(faceColor);
        face.setCornerRadius(cornerRadius);

        LayerDrawable layers = new LayerDrawable(new Drawable[]{shadow, face});
        layers.setLayerInset(0, 0, shadowOffset, 0, 0);
        layers.setLayerInset(1, 0, 0, 0, shadowOffset);

        keyView.setBackground(new InsetDrawable(layers, insetH, insetV, insetH, insetV));
        tintLabels(keyView, dark ? DARK_TEXT : LIGHT_TEXT);
    }

    private static void applyProportionalHeight(View keyView, Context context) {
        int scalePct = readBodyHeightScalePct(context);
        if (scalePct == DEFAULT_BODY_HEIGHT_SCALE_PCT) {
            return;
        }
        ViewGroup.LayoutParams lp = keyView.getLayoutParams();
        if (lp != null && lp.height > 0) {
            float scale = scalePct / 100f;
            keyView.setScaleY(Math.max(0.88f, Math.min(1.16f, scale)));
        }
    }

    private static void tintLabels(View view, int textColor) {
        if (view instanceof TextView) {
            ((TextView) view).setTextColor(textColor);
            return;
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                tintLabels(group.getChildAt(i), textColor);
            }
        }
    }

    private static boolean isHeaderArea(View view) {
        View cur = view;
        for (int depth = 0; cur != null && depth < 6; depth++) {
            Object tag = cur.getTag();
            if (tag instanceof String && ((String) tag).contains("header")) {
                return true;
            }
            cur = cur.getParent() instanceof View ? (View) cur.getParent() : null;
        }
        return false;
    }

    private static boolean isModifierKey(View view) {
        int id = view.getId();
        if (id == View.NO_ID) {
            return false;
        }
        try {
            String name = view.getResources().getResourceEntryName(id).toLowerCase();
            return name.contains("shift")
                    || name.contains("del")
                    || name.contains("backspace")
                    || name.contains("enter")
                    || name.contains("action")
                    || name.contains("symbol")
                    || name.contains("globe")
                    || name.contains("language")
                    || name.contains("emoji");
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static boolean isDarkMode(Context context) {
        return (context.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
    }

    private static float dp(Context context, float value) {
        return TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, value, context.getResources().getDisplayMetrics());
    }
}
