package dev.jason.gboardpatches.patches.gboard.features.toolbarroundchips

import app.morphe.patcher.patch.resourcePatch
import dev.jason.gboardpatches.patches.gboard.features.featureflags.applyFeatureMarker
import dev.jason.gboardpatches.patches.gboard.shared.GboardSoftKeyFamilyFeature
import dev.jason.gboardpatches.patches.gboard.shared.gboardSoftKeyFamilyFeaturePatch
import dev.jason.gboardpatches.patches.shared.Constants.COMPATIBILITY_GBOARD

private const val TOOLBAR_ROUND_CHIPS_FEATURE_MARKER =
    "dev.jason.gboardpatches.feature.toolbar_round_chips"
private const val SMOOTH_SUGGESTIONS_FEATURE_MARKER =
    "dev.jason.gboardpatches.feature.smooth_suggestions"

/** C8 / ID 119 — Toolbar Round Chips feature marker. */
internal val gboardToolbarRoundChipsFeatureMarkerPatch = resourcePatch(
    description = "Mark the Toolbar Round Chips feature.",
) {
    compatibleWith(COMPATIBILITY_GBOARD)
    finalize {
        applyFeatureMarker(TOOLBAR_ROUND_CHIPS_FEATURE_MARKER)
    }
}

/** C7 / ID 101 — Smooth Suggestion Animations feature marker. */
internal val gboardSmoothSuggestionsFeatureMarkerPatch = resourcePatch(
    description = "Mark the Smooth Suggestion Animations feature.",
) {
    compatibleWith(COMPATIBILITY_GBOARD)
    finalize {
        applyFeatureMarker(SMOOTH_SUGGESTIONS_FEATURE_MARKER)
    }
}

/** Shared SoftKey bind hook (afterOrder = 910) for C8 + C7. */
internal val gboardToolbarRoundChipsSoftKeyPatch = gboardSoftKeyFamilyFeaturePatch(
    description = "Apply adaptive round chips and smooth suggestion animations after SoftKey bind.",
    feature = GboardSoftKeyFamilyFeature.TOOLBAR_ROUND_CHIPS,
)
