package dev.jason.gboardpatches.patches.gboard.features.expressivelook

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.patch.resourcePatch
import dev.jason.gboardpatches.patches.gboard.features.featureflags.applyFeatureMarker
import dev.jason.gboardpatches.patches.gboard.shared.gboardPatchesExtensionCarrierPatch
import dev.jason.gboardpatches.patches.gboard.shared.isMethodReference
import dev.jason.gboardpatches.patches.gboard.shared.mutableClass
import dev.jason.gboardpatches.patches.gboard.shared.runtimeabi.RuntimeCallEmitter
import dev.jason.gboardpatches.patches.gboard.shared.runtimeabi.RuntimeCallId
import dev.jason.gboardpatches.patches.shared.Constants.COMPATIBILITY_GBOARD

private const val EXPRESSIVE_LOOK_FEATURE_MARKER =
    "dev.jason.gboardpatches.feature.expressive_look"

private const val TOP_ROUNDED_KEYBOARD = "Lrfo;"
private const val WIDGET_SOFT_KEYBOARD_VIEW =
    "Lcom/google/android/libraries/inputmethod/companionwidget/widget/WidgetSoftKeyboardView;"
private const val SOFT_KEY_VIEW =
    "Lcom/google/android/libraries/inputmethod/widgets/SoftKeyView;"

internal val gboardExpressiveLookFeatureMarkerPatch = resourcePatch(
    description = "Mark the Material 3 Expressive Look feature.",
) {
    compatibleWith(COMPATIBILITY_GBOARD)
    finalize {
        applyFeatureMarker(EXPRESSIVE_LOOK_FEATURE_MARKER)
    }
}

/**
 * C6 / ID 70 — Material 3 Expressive Look.
 * Alternative keyboard style selected via C0; inactive when any other style is selected.
 * Targets verified against 18.8.3 (versionCode 176125038):
 * - Lrfo;->t(Lqgi;Landroid/view/View;)V
 * - WidgetSoftKeyboardView;->onLayout(ZIIII)V
 * - SoftKeyView;->m(Z)V (or setPressed(Z)V)
 */
internal val gboardExpressiveLookPatch = bytecodePatch(
    description = "Material 3 Expressive Look keyboard style hooks.",
) {
    compatibleWith(COMPATIBILITY_GBOARD)
    dependsOn(gboardPatchesExtensionCarrierPatch, gboardExpressiveLookFeatureMarkerPatch)

    execute {
        runCatching {
            val applyOutline = mutableClass(TOP_ROUNDED_KEYBOARD).methods.firstOrNull { method ->
                method.returnType == "V" &&
                    method.parameterTypes.size == 2 &&
                    method.parameterTypes[0].toString() == "Lqgi;" &&
                    method.parameterTypes[1].toString() == "Landroid/view/View;" &&
                    method.implementation != null
            }
            if (applyOutline == null) {
                println("[ExpressiveLook] WARNING: Lrfo;->t(Lqgi;Landroid/view/View;)V not found.")
            } else {
                val call = RuntimeCallId.EXPRESSIVE_LOOK_ON_KEYBOARD_VIEW
                if (applyOutline.implementation!!.instructions.none { it.isMethodReference(call.encodedAbi) }) {
                    applyOutline.addInstructions(0, RuntimeCallEmitter.invoke(call, "p2"))
                }
            }
        }.onFailure {
            println("[ExpressiveLook] WARNING: failed to hook TopRoundedKeyboard: ${it.message}")
        }

        runCatching {
            val onLayout = mutableClass(WIDGET_SOFT_KEYBOARD_VIEW).methods.firstOrNull { method ->
                method.name == "onLayout" &&
                    method.returnType == "V" &&
                    method.parameterTypes.map { it.toString() } == listOf("Z", "I", "I", "I", "I") &&
                    method.implementation != null
            }
            if (onLayout == null) {
                println("[ExpressiveLook] WARNING: WidgetSoftKeyboardView.onLayout not found.")
            } else {
                val call = RuntimeCallId.EXPRESSIVE_LOOK_ON_COMPANION_WIDGET
                if (onLayout.implementation!!.instructions.none { it.isMethodReference(call.encodedAbi) }) {
                    onLayout.addInstructions(0, RuntimeCallEmitter.invoke(call, "p0"))
                }
            }
        }.onFailure {
            println("[ExpressiveLook] WARNING: failed to hook WidgetSoftKeyboardView: ${it.message}")
        }

        runCatching {
            val setPressed = mutableClass(SOFT_KEY_VIEW).methods.firstOrNull { method ->
                (method.name == "m" || method.name == "setPressed") &&
                    method.returnType == "V" &&
                    method.parameterTypes.map { it.toString() } == listOf("Z") &&
                    method.implementation != null
            }
            if (setPressed == null) {
                println("[ExpressiveLook] WARNING: SoftKeyView.m/setPressed(Z)V not found.")
            } else {
                val call = RuntimeCallId.EXPRESSIVE_LOOK_ON_SOFT_KEY_PRESSED
                if (setPressed.implementation!!.instructions.none { it.isMethodReference(call.encodedAbi) }) {
                    setPressed.addInstructions(0, RuntimeCallEmitter.invoke(call, "p0, p1"))
                }
            }
        }.onFailure {
            println("[ExpressiveLook] WARNING: failed to hook SoftKeyView: ${it.message}")
        }
    }
}
