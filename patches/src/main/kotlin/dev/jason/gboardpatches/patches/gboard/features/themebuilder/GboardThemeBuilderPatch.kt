package dev.jason.gboardpatches.patches.gboard.features.themebuilder

import app.morphe.patcher.patch.resourcePatch
import dev.jason.gboardpatches.patches.gboard.features.featureflags.applyFeatureMarker
import dev.jason.gboardpatches.patches.gboard.shared.ANDROID_NS
import dev.jason.gboardpatches.patches.gboard.shared.GboardSoftKeyFamilyFeature
import dev.jason.gboardpatches.patches.gboard.shared.childElements
import dev.jason.gboardpatches.patches.gboard.shared.gboardSoftKeyFamilyFeaturePatch
import dev.jason.gboardpatches.patches.shared.Constants.COMPATIBILITY_GBOARD

private const val THEME_BUILDER_FEATURE_MARKER =
    "dev.jason.gboardpatches.feature.theme_builder"
private const val THEME_STUDIO_ACTIVITY =
    "dev.jason.gboardpatches.extension.themebuilder.KeyboardThemeStudioActivity"

/**
 * C3 / ID 52 — Theme Builder manifest + feature marker.
 * Compiled entirely from Java source in extensions/extension (no precompiled colorwheel.dex).
 */
internal val gboardThemeBuilderManifestPatch = resourcePatch(
    description = "Register Theme Builder activity and feature marker.",
) {
    compatibleWith(COMPATIBILITY_GBOARD)
    finalize {
        applyFeatureMarker(THEME_BUILDER_FEATURE_MARKER)
        document("AndroidManifest.xml").use { document ->
            val application = document.documentElement.childElements("application").firstOrNull()
                ?: return@use
            val existing = application.childElements("activity").firstOrNull { activity ->
                activity.getAttributeNS(ANDROID_NS, "name") == THEME_STUDIO_ACTIVITY ||
                    activity.getAttribute("android:name") == THEME_STUDIO_ACTIVITY
            }
            val activity = existing ?: document.createElement("activity").also(application::appendChild)
            activity.setAttributeNS(ANDROID_NS, "android:name", THEME_STUDIO_ACTIVITY)
            activity.setAttributeNS(ANDROID_NS, "android:exported", "false")
            activity.setAttributeNS(ANDROID_NS, "android:label", "Theme Builder")
            activity.setAttributeNS(
                ANDROID_NS,
                "android:theme",
                "@android:style/Theme.DeviceDefault.DayNight",
            )
        }
    }
}

internal val gboardThemeBuilderSoftKeyPatch = gboardSoftKeyFamilyFeaturePatch(
    description = "Apply Theme Builder styling on SoftKey bind when selected in C0.",
    feature = GboardSoftKeyFamilyFeature.THEME_BUILDER,
)
