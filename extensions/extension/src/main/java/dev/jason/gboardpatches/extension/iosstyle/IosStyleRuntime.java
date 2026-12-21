package dev.jason.gboardpatches.extension.iosstyle;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.graphics.drawable.LayerDrawable;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import java.lang.ref.WeakReference;

import dev.jason.gboardpatches.extension.keyboardstyle.KeyboardStyle;
import dev.jason.gboardpatches.extension.keyboardstyle.KeyboardStyleSettings;
import dev.jason.gboardpatches.extension.settings.GboardPatchesSettings;

/**
 * Runtime for iOS Keyboard Style (C9 / ID 132).
 *
 * <p>Acts exclusively when {@link KeyboardStyle#IOS_STYLE} is selected in C0. Targets the inner
 * visual keycap child ({@code @id/host} / {@code .keytop}) whenever present — such as on the
 * 9-key middle row edge keys {@code A} ({@code C01}) and {@code L} ({@code C09}) whose outer
 * {@code SoftKeyView} has {@code layout_weight="150"} while the inner {@code @id/host} has
 * {@code layout_weight="100"} — so {@code A} and {@code L} match {@code S..K} symmetrically while
 * keeping Gboard's outer hit-box and spatial touch-correction 100% intact. Restores stock
 * backgrounds, colors, and elevation cleanly when deactivated or switched to another style.</p>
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
    private static final int TAG_ORIG_BG = 0x7f0b7902;
    private static final int TAG_ORIG_INSETS = 0x7f0b7903;
    private static final int TAG_ORIG_TEXT_COLOR = 0x7f0b7904;
    private static final int TAG_VISUAL_TARGET = 0x7f0b7905;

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

    /** Cache key suffix for separating iOS vs non-iOS KeyboardDef instances. */
    public static String keyboardDefCacheSuffix(Context context) {
        return isActive(context) ? "#ios" : "#std";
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
        if (context == null) {
            return;
        }
        if (!isActive(context)) {
            restoreIfStyled(keyView);
            return;
        }
        try {
            if (isHeaderArea(keyView)) {
                return;
            }
            View visualTarget = resolveVisualKeyTarget(keyView);
            captureOriginalState(visualTarget);
            keyView.setTag(TAG_VISUAL_TARGET, new WeakReference<>(visualTarget));
            boolean dark = isDarkMode(context);
            boolean modifier = isModifierKey(keyView);
            applyKeyVisual(keyView, visualTarget, context, dark, modifier, false);
            // Never mutate SoftKeyView.setScaleY (keeps native hit-boxes & spatial correction intact).
            if (keyView.getScaleY() != 1f) {
                keyView.setScaleY(1f);
            }
            keyView.setTag(TAG_IOS_APPLIED, modifier ? Boolean.TRUE : Boolean.FALSE);
        } catch (Throwable ignored) {
            // Never disrupt typing or native spatial correction.
        }
    }

    /** Passive observer called from SoftKeyView.setPressed(Z)V without consuming touch events. */
    public static void onSoftKeyPressed(View keyView, boolean pressed) {
        if (keyView == null) {
            return;
        }
        Context context = keyView.getContext();
        if (context == null) {
            return;
        }
        if (!isActive(context)) {
            restoreIfStyled(keyView);
            return;
        }
        try {
            Object tag = keyView.getTag(TAG_IOS_APPLIED);
            if (!(tag instanceof Boolean)) {
                return;
            }
            View visualTarget = resolveRecordedVisualTarget(keyView);
            boolean dark = isDarkMode(context);
            boolean modifier = (Boolean) tag;
            applyKeyVisual(keyView, visualTarget, context, dark, modifier, pressed);
            visualTarget.setElevation(pressed ? dp(context, 2.5f) : 0f);
        } catch (Throwable ignored) {
        }
    }

    /**
     * Resolves the inner visual keycap target ({@code .keytop}, {@code .space_bar},
     * {@code .background-icon.for-action-key}, or {@code @id/host}) so asymmetric edge keys
     * ({@code A} and {@code L} on the 9-key middle row) only paint their 100-weight face while
     * preserving the 150-weight outer {@code SoftKeyView} hit-box.
     */
    static View resolveVisualKeyTarget(View keyView) {
        View found = findVisualChild(keyView, 0);
        return found != null ? found : keyView;
    }

    private static View findVisualChild(View view, int depth) {
        if (!(view instanceof ViewGroup group) || depth > 3) {
            return null;
        }
        for (int i = 0; i < group.getChildCount(); i++) {
            View child = group.getChildAt(i);
            if (isVisualKeycapView(child)) {
                return child;
            }
            View nested = findVisualChild(child, depth + 1);
            if (nested != null) {
                return nested;
            }
        }
        return null;
    }

    private static boolean isVisualKeycapView(View view) {
        if (view == null) return false;
        Object tagObj = view.getTag();
        if (tagObj instanceof String tag && !tag.isEmpty()) {
            if (tag.equals(".keytop") || tag.startsWith(".keytop.")
                    || tag.equals(".space_bar") || tag.startsWith(".space_bar.")
                    || tag.equals(".background-icon.for-action-key")
                    || tag.startsWith(".background-icon.for-action-key.")) {
                return true;
            }
        }
        int id = view.getId();
        if (id != View.NO_ID) {
            try {
                String entry = view.getResources().getResourceEntryName(id);
                if ("host".equals(entry)) {
                    return true;
                }
            } catch (Throwable ignored) {
            }
        }
        return false;
    }

    @SuppressWarnings("unchecked")
    private static View resolveRecordedVisualTarget(View keyView) {
        Object refObj = keyView.getTag(TAG_VISUAL_TARGET);
        if (refObj instanceof WeakReference<?>) {
            Object target = ((WeakReference<?>) refObj).get();
            if (target instanceof View) {
                return (View) target;
            }
        }
        return resolveVisualKeyTarget(keyView);
    }

    private static void captureOriginalState(View targetView) {
        if (targetView.getTag(TAG_ORIG_INSETS) != null) {
            return;
        }
        Drawable origBg = targetView.getBackground();
        targetView.setTag(TAG_ORIG_BG, origBg);
        Rect insets = new Rect(
                targetView.getPaddingLeft(),
                targetView.getPaddingTop(),
                targetView.getPaddingRight(),
                targetView.getPaddingBottom());
        if (origBg != null) {
            Rect bgPad = new Rect();
            if (origBg.getPadding(bgPad)) {
                insets.left = Math.max(insets.left, bgPad.left);
                insets.top = Math.max(insets.top, bgPad.top);
                insets.right = Math.max(insets.right, bgPad.right);
                insets.bottom = Math.max(insets.bottom, bgPad.bottom);
            }
        }
        targetView.setTag(TAG_ORIG_INSETS, insets);
    }

    private static void restoreIfStyled(View keyView) {
        if (keyView.getTag(TAG_IOS_APPLIED) == null) {
            return;
        }
        View targetView = resolveRecordedVisualTarget(keyView);
        try {
            Object origBg = targetView.getTag(TAG_ORIG_BG);
            targetView.setBackground(origBg instanceof Drawable ? (Drawable) origBg : null);
            targetView.setElevation(0f);
            keyView.setElevation(0f);
            keyView.setScaleY(1f);
            restoreLabels(keyView);
        } catch (Throwable ignored) {
        } finally {
            keyView.setTag(TAG_IOS_APPLIED, null);
            keyView.setTag(TAG_VISUAL_TARGET, null);
            targetView.setTag(TAG_ORIG_BG, null);
            targetView.setTag(TAG_ORIG_INSETS, null);
        }
    }

    private static void applyKeyVisual(View keyView, View targetView, Context context,
            boolean dark, boolean modifier, boolean pressed) {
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
        int baseInsetH = Math.max(1, Math.round(dp(context, 2.5f)));
        int scalePct = readBodyHeightScalePct(context);
        float verticalDp = scalePct >= 108 ? 2.5f : (scalePct <= 92 ? 5.5f : 4.0f);
        int baseInsetV = Math.max(1, Math.round(dp(context, verticalDp)));

        int insetL = baseInsetH;
        int insetT = baseInsetV;
        int insetR = baseInsetH;
        int insetB = baseInsetV;
        Object saved = targetView.getTag(TAG_ORIG_INSETS);
        if (saved instanceof Rect orig) {
            insetL = Math.max(baseInsetH, orig.left);
            insetT = Math.max(baseInsetV, orig.top);
            insetR = Math.max(baseInsetH, orig.right);
            insetB = Math.max(baseInsetV, orig.bottom);
        }

        // Fallback symmetry for layouts without an inner @id/host child: if an outer edge key
        // (C01/C09) spans > 1/9.5 of the row width, pad its outer margin to match stdKeyWidth.
        if (targetView == keyView && keyView.getParent() instanceof ViewGroup row) {
            int rowW = row.getWidth();
            int keyW = keyView.getWidth();
            int count = row.getChildCount();
            if (rowW > 0 && keyW > Math.round(rowW / 9.5f) && count == 9) {
                int stdW = Math.round(rowW / 10f);
                int extra = Math.max(0, keyW - stdW);
                int idx = row.indexOfChild(keyView);
                if (idx == 0) {
                    insetL = Math.max(insetL, baseInsetH + extra);
                } else if (idx == count - 1) {
                    insetR = Math.max(insetR, baseInsetH + extra);
                }
            }
        }

        GradientDrawable shadow = new GradientDrawable();
        shadow.setColor(shadowColor);
        shadow.setCornerRadius(cornerRadius);

        GradientDrawable face = new GradientDrawable();
        face.setColor(faceColor);
        face.setCornerRadius(cornerRadius);

        LayerDrawable layers = new LayerDrawable(new Drawable[]{shadow, face});
        layers.setLayerInset(0, 0, shadowOffset, 0, 0);
        layers.setLayerInset(1, 0, 0, 0, shadowOffset);

        targetView.setBackground(new InsetDrawable(layers, insetL, insetT, insetR, insetB));
        tintLabels(keyView, dark ? DARK_TEXT : LIGHT_TEXT);
    }

    private static void tintLabels(View view, int textColor) {
        if (view instanceof TextView tv) {
            if (tv.getTag(TAG_ORIG_TEXT_COLOR) == null) {
                tv.setTag(TAG_ORIG_TEXT_COLOR, tv.getTextColors());
            }
            tv.setTextColor(textColor);
            return;
        }
        if (view instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) {
                tintLabels(group.getChildAt(i), textColor);
            }
        }
    }

    private static void restoreLabels(View view) {
        if (view instanceof TextView tv) {
            Object orig = tv.getTag(TAG_ORIG_TEXT_COLOR);
            if (orig instanceof ColorStateList) {
                tv.setTextColor((ColorStateList) orig);
                tv.setTag(TAG_ORIG_TEXT_COLOR, null);
            }
            return;
        }
        if (view instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) {
                restoreLabels(group.getChildAt(i));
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
