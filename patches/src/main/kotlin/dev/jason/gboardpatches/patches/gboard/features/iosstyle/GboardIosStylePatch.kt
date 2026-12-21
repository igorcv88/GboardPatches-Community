package dev.jason.gboardpatches.patches.gboard.features.iosstyle

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.patch.resourcePatch
import dev.jason.gboardpatches.patches.gboard.features.featureflags.applyFeatureMarker
import dev.jason.gboardpatches.patches.gboard.shared.GboardSoftKeyFamilyFeature
import dev.jason.gboardpatches.patches.gboard.shared.gboardPatchesExtensionCarrierPatch
import dev.jason.gboardpatches.patches.gboard.shared.gboardSoftKeyFamilyFeaturePatch
import dev.jason.gboardpatches.patches.gboard.shared.isMethodReference
import dev.jason.gboardpatches.patches.gboard.shared.mutableClass
import dev.jason.gboardpatches.patches.gboard.shared.runtimeabi.RuntimeCallEmitter
import dev.jason.gboardpatches.patches.gboard.shared.runtimeabi.RuntimeCallId
import dev.jason.gboardpatches.patches.shared.Constants.COMPATIBILITY_GBOARD

private const val IOS_STYLE_FEATURE_MARKER =
    "dev.jason.gboardpatches.feature.ios_style"
private const val SOFT_KEY_VIEW =
    "Lcom/google/android/libraries/inputmethod/widgets/SoftKeyView;"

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
 * C9 / ID 132 — iOS Keyboard Style press feedback hook on SoftKeyView.m(Z)V / setPressed(Z)V.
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
        runCatching {
            val setPressed = mutableClass(SOFT_KEY_VIEW).methods.firstOrNull { method ->
                (method.name == "m" || method.name == "setPressed") &&
                    method.returnType == "V" &&
                    method.parameterTypes.map { it.toString() } == listOf("Z") &&
                    method.implementation != null
            }
            if (setPressed == null) {
                println("[IosStyle] WARNING: SoftKeyView.m/setPressed(Z)V not found.")
            } else {
                val call = RuntimeCallId.IOS_STYLE_ON_SOFT_KEY_PRESSED
                if (setPressed.implementation!!.instructions.none { it.isMethodReference(call.encodedAbi) }) {
                    setPressed.addInstructions(0, RuntimeCallEmitter.invoke(call, "p0, p1"))
                }
            }
        }.onFailure {
            println("[IosStyle] WARNING: failed to hook SoftKeyView press state: ${it.message}")
        }
    }
}
