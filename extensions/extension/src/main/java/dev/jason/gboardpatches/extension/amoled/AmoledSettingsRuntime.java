package dev.jason.gboardpatches.extension.amoled;

import android.content.res.Configuration;
import android.graphics.Color;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import dev.jason.gboardpatches.extension.settings.GboardPatchesSettings;

/**
 * Pure-black Gboard settings rows, dark mode only. Light mode is never touched. The row view is
 * located by type on the (R8-renamed) holder; titles are white, summaries a softer gray and disabled
 * rows dimmer, so hierarchy and disabled state stay readable.
 */
public final class AmoledSettingsRuntime {
    public static final String PREF_ENABLED = "pref_amoled_settings_enabled";
    private static final int TITLE = 0xFFFFFFFF;
    private static final int SUMMARY = 0xFFB8B8B8;
    private static final int DISABLED = 0xFF6E6E6E;

    private AmoledSettingsRuntime() {}

    public static void applyPreference(Object preference, Object holder) {
        try {
            final View row = resolveItemView(holder);
            if (row == null) return;
            if ((row.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                    != Configuration.UI_MODE_NIGHT_YES) return;
            if (!GboardPatchesSettings.preferences(row.getContext()).getBoolean(PREF_ENABLED, false)) return;
            // Hooked at method entry: recolor after the row finished binding.
            row.post(() -> {
                try {
                    row.setBackgroundColor(Color.BLACK);
                    int[] seen = {0};
                    tint(row, seen);
                } catch (Throwable ignored) { }
            });
        } catch (Throwable ignored) { }
    }

    private static View resolveItemView(Object holder) {
        View best = null;
        int bestChildren = -1;
        for (Class<?> type = holder == null ? null : holder.getClass(); type != null; type = type.getSuperclass()) {
            for (java.lang.reflect.Field field : type.getDeclaredFields()) {
                try {
                    if (!View.class.isAssignableFrom(field.getType())) continue;
                    field.setAccessible(true);
                    Object value = field.get(holder);
                    if (!(value instanceof View)) continue;
                    View candidate = (View) value;
                    int children = candidate instanceof ViewGroup ? ((ViewGroup) candidate).getChildCount() : 0;
                    if (children > bestChildren) { bestChildren = children; best = candidate; }
                } catch (Throwable ignored) { }
            }
        }
        return best;
    }

    private static void tint(View view, int[] textViews) {
        if (view instanceof TextView) {
            TextView text = (TextView) view;
            text.setTextColor(!view.isEnabled() ? DISABLED : textViews[0] == 0 ? TITLE : SUMMARY);
            textViews[0]++;
            return;
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) tint(group.getChildAt(i), textViews);
        }
    }
}
