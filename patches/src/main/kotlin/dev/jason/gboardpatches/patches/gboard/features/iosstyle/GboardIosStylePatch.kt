package dev.jason.gboardpatches.patches.gboard.features.iosstyle

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.patch.resourcePatch
import dev.jason.gboardpatches.patches.gboard.features.featureflags.applyFeatureMarker
import dev.jason.gboardpatches.patches.gboard.features.keyboardstyle.installSoftKeySetPressedObserver
import dev.jason.gboardpatches.patches.gboard.shared.GboardSoftKeyFamilyFeature
import dev.jason.gboardpatches.patches.gboard.shared.gboardPatchesExtensionCarrierPatch
import dev.jason.gboardpatches.patches.gboard.shared.gboardSoftKeyFamilyFeaturePatch
import dev.jason.gboardpatches.patches.shared.Constants.COMPATIBILITY_GBOARD

private const val IOS_STYLE_FEATURE_MARKER =
    "dev.jason.gboardpatches.feature.ios_style"

internal val gboardIosStyleFeatureMarkerPatch = resourcePatch(
    description = "Mark the iOS Keyboard Style feature.",
) {
    compatibleWith(COMPATIBILITY_GBOARD)
    finalize {
        applyFeatureMarker(IOS_STYLE_FEATURE_MARKER)
    }
}

internal val gboardIosStyleSoftKeyPatch = gboardSoftKeyFamilyFeaturePatch(
    description = "Apply iOS key visual geometry and proportions on SoftKey bind when selected in C0.",
    feature = GboardSoftKeyFamilyFeature.IOS_STYLE,
)

/**
 * C9 / ID 132 — iOS Keyboard Style press feedback via transparent SoftKeyView.setPressed(Z)V.
 * Observer-only (never consumes events); coordinates cleanly with Expressive Look and Glass Press.
 */
internal val gboardIosStylePressPatch = bytecodePatch(
    description = "Apply iOS key press highlight feedback when iOS Style is selected in C0.",
) {
    compatibleWith(COMPATIBILITY_GBOARD)
    dependsOn(
        gboardPatchesExtensionCarrierPatch,
        gboardIosStyleFeatureMarkerPatch,
        gboardIosStyleSoftKeyPatch,
    )

    execute {
        installSoftKeySetPressedObserver()
    }
}
