package dev.jason.gboardpatches.patches.gboard.features.iconpack

import app.morphe.patcher.patch.resourcePatch
import dev.jason.gboardpatches.patches.gboard.features.featureflags.applyFeatureMarker
import dev.jason.gboardpatches.patches.gboard.shared.GboardSoftKeyFamilyFeature
import dev.jason.gboardpatches.patches.gboard.shared.gboardSoftKeyFamilyFeaturePatch
import dev.jason.gboardpatches.patches.shared.Constants.COMPATIBILITY_GBOARD

private const val ICON_PACKS_FEATURE_MARKER =
    "dev.jason.gboardpatches.feature.icon_packs"

internal val gboardIconPackFeatureMarkerPatch = resourcePatch(
    description = "Mark the Keyboard Icon Packs feature.",
) {
    compatibleWith(COMPATIBILITY_GBOARD)
    finalize {
        applyFeatureMarker(ICON_PACKS_FEATURE_MARKER)
    }
}

/**
 * C5 / ID 65 — Keyboard Icon Packs.
 * Independent of C0 keyboard style and Theme Builder (C3).
 */
internal val gboardIconPackSoftKeyPatch = gboardSoftKeyFamilyFeaturePatch(
    description = "Apply raster icon packs on SoftKey bind independently of keyboard style.",
    feature = GboardSoftKeyFamilyFeature.ICON_PACK,
)
