package dev.jason.gboardpatches.patches.gboard.features.glasspress

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.patch.resourcePatch
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import dev.jason.gboardpatches.patches.gboard.features.featureflags.applyFeatureMarker
import dev.jason.gboardpatches.patches.gboard.shared.gboardPatchesExtensionCarrierPatch
import dev.jason.gboardpatches.patches.gboard.shared.isMethodReference
import dev.jason.gboardpatches.patches.gboard.shared.mutableClass
import dev.jason.gboardpatches.patches.gboard.shared.runtimeabi.RuntimeAbiCatalog
import dev.jason.gboardpatches.patches.gboard.shared.runtimeabi.RuntimeCallEmitter
import dev.jason.gboardpatches.patches.gboard.shared.runtimeabi.RuntimeCallId
import dev.jason.gboardpatches.patches.shared.Constants.COMPATIBILITY_GBOARD

private const val GLASS_PRESS_FEATURE_MARKER =
    "dev.jason.gboardpatches.feature.glass_press_effect"

private const val INPUT_VIEW_CLASS =
    "Lcom/google/android/libraries/inputmethod/inputview/InputView;"

internal val gboardGlassPressEffectFeatureMarkerPatch = resourcePatch(
    description = "Mark the Glass Press Effect feature.",
) {
    compatibleWith(COMPATIBILITY_GBOARD)
    finalize {
        applyFeatureMarker(GLASS_PRESS_FEATURE_MARKER)
    }
}

/**
 * C4 / ID 54 — Glass Press Effect (ported from JacksonJones2003/immersive-keyboard-patches).
 * Independent touch effect observer on InputView.dispatchTouchEvent (coordinated with ShiftDelete
 * without consuming events) and InputView.dispatchDraw right after super.dispatchDraw.
 */
internal val gboardGlassPressEffectPatch = bytecodePatch(
    description = "Liquid glass touch bloom and subtle key dip feedback.",
) {
    compatibleWith(COMPATIBILITY_GBOARD)
    dependsOn(gboardPatchesExtensionCarrierPatch, gboardGlassPressEffectFeatureMarkerPatch)

    execute {
        val inputView = runCatching { mutableClass(INPUT_VIEW_CLASS) }.getOrNull()
        if (inputView == null) {
            println("[GlassPressEffect] WARNING: InputView class not found; feature inactive.")
            return@execute
        }

        runCatching {
            val dispatchTouch = inputView.methods.firstOrNull { method ->
                method.name == "dispatchTouchEvent" &&
                    method.returnType == "Z" &&
                    method.parameterTypes.map { it.toString() } == listOf("Landroid/view/MotionEvent;") &&
                    method.implementation != null
            }
            if (dispatchTouch == null) {
                println("[GlassPressEffect] WARNING: InputView.dispatchTouchEvent not found.")
            } else {
                val call = RuntimeCallId.GLASS_PRESS_ON_TOUCH
                val instructions = dispatchTouch.implementation!!.instructions
                if (instructions.none { it.isMethodReference(call.encodedAbi) }) {
                    val shiftDeleteAbi = RuntimeAbiCatalog.abi(RuntimeCallId.SHIFT_DELETE_RUNTIME_ON_TOUCH_EVENT)
                    val insertIndex = if (instructions.firstOrNull()?.isMethodReference(shiftDeleteAbi.reference) == true) {
                        1
                    } else {
                        0
                    }
                    dispatchTouch.addInstructions(insertIndex, RuntimeCallEmitter.invoke(call, "p0, p1"))
                }
            }
        }.onFailure {
            println("[GlassPressEffect] WARNING: failed to hook dispatchTouchEvent: ${it.message}")
        }

        runCatching {
            val dispatchDraw = inputView.methods.firstOrNull { method ->
                method.name == "dispatchDraw" &&
                    method.returnType == "V" &&
                    method.parameterTypes.map { it.toString() } == listOf("Landroid/graphics/Canvas;") &&
                    method.implementation != null
            }
            if (dispatchDraw == null) {
                println("[GlassPressEffect] WARNING: InputView.dispatchDraw not found.")
            } else {
                val call = RuntimeCallId.GLASS_PRESS_DRAW
                val instructions = dispatchDraw.implementation!!.instructions
                if (instructions.none { it.isMethodReference(call.encodedAbi) }) {
                    val superIndex = instructions.indexOfFirst { instruction ->
                        val ref = (instruction as? ReferenceInstruction)?.reference as? MethodReference
                        ref != null && ref.name == "dispatchDraw" && ref.definingClass != INPUT_VIEW_CLASS
                    }
                    val insertIndex = if (superIndex >= 0) superIndex + 1 else 0
                    dispatchDraw.addInstructions(insertIndex, RuntimeCallEmitter.invoke(call, "p0, p1"))
                }
            }
        }.onFailure {
            println("[GlassPressEffect] WARNING: failed to hook dispatchDraw: ${it.message}")
        }
    }
}
