package dev.jason.gboardpatches.extension.frostedglass;

import android.content.SharedPreferences;
import dev.jason.gboardpatches.extension.flagsettings.GboardFlagRuntimeContext;

public final class GboardFrostedGlassSettingsRuntime {
    private GboardFrostedGlassSettingsRuntime() {}

    private static SharedPreferences prefs() {
        try {
            return GboardFlagRuntimeContext.preferencesOrNull();
        } catch (Throwable ignored) {
            return null;
        }
    }

    public static boolean isEnabled() {
        try {
            return GboardFrostedGlassSettings.readEnabled(prefs());
        } catch (Throwable ignored) {
            return GboardFrostedGlassSettings.DEFAULT_ENABLED;
        }
    }

    public static int blurRadiusPx() {
        try {
            int strength = GboardFrostedGlassSettings.readBlurStrength(prefs());
            return GboardFrostedGlassSettings.blurStrengthToRadiusPx(strength);
        } catch (Throwable ignored) {
            return GboardFrostedGlassSettings.blurStrengthToRadiusPx(
                    GboardFrostedGlassSettings.DEFAULT_BLUR_STRENGTH);
        }
    }

    /**
     * Surface alpha 0–255 for the custom background mode, or -1 to follow the theme.
     *
     * <p>The persisted value under {@code pref_frosted_glass_custom_opacity} is a transparency
     * percentage (0 = opaque, 100 = fully clear) despite the key name, which is kept for stored
     * settings. Do not invert the stored value: the conversion below is the contract.
     */
    public static int customSurfaceAlpha() {
        try {
            SharedPreferences p = prefs();
            if (GboardFrostedGlassSettings.TRANSPARENCY_MODE_CUSTOM.equals(
                    GboardFrostedGlassSettings.readTransparencyMode(p))) {
                return Math.round((100 - GboardFrostedGlassSettings.readCustomOpacity(p)) * 255f / 100f);
            }
        } catch (Throwable ignored) {
            // Fall through to theme transparency mode when preferences are unavailable.
        }
        return -1;
    }

    /** Key background alpha 0–255, or -1 to follow the theme; the stored value is a transparency percentage. */
    public static int customKeyOpacity() {
        try {
            SharedPreferences p = prefs();
            if (GboardFrostedGlassSettings.TRANSPARENCY_MODE_CUSTOM.equals(
                    GboardFrostedGlassSettings.readKeyTransparencyMode(p))) {
                return Math.round((100 - GboardFrostedGlassSettings.readKeyCustomOpacity(p)) * 255f / 100f);
            }
        } catch (Throwable ignored) {
            // Fall through to theme key transparency when preferences are unavailable.
        }
        return -1;
    }

    public static boolean isSeamlessNavBarEnabled() {
        try {
            SharedPreferences p = prefs();
            return p != null && GboardFrostedGlassSettings.readSeamlessNavBarEnabled(p);
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static int specularIntensity() {
        try {
            return GboardFrostedGlassSettings.readSpecularIntensity(prefs());
        } catch (Throwable ignored) {
            return GboardFrostedGlassSettings.DEFAULT_SPECULAR_INTENSITY;
        }
    }

    public static int edgeSpread() {
        try {
            return GboardFrostedGlassSettings.readEdgeSpread(prefs());
        } catch (Throwable ignored) {
            return GboardFrostedGlassSettings.DEFAULT_EDGE_SPREAD;
        }
    }

    public static float engraveWidthDp() {
        try {
            return GboardFrostedGlassSettings.readEngraveWidthTenthsDp(prefs()) / 10f;
        } catch (Throwable ignored) {
            return GboardFrostedGlassSettings.DEFAULT_ENGRAVE_WIDTH_TENTHS_DP / 10f;
        }
    }
}
