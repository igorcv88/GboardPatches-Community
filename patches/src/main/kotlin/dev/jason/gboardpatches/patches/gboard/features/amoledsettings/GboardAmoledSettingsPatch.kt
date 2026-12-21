package dev.jason.gboardpatches.patches.gboard.features.amoledsettings

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.bytecodePatch
import dev.jason.gboardpatches.patches.gboard.shared.gboardPatchesExtensionCarrierPatch
import dev.jason.gboardpatches.patches.gboard.shared.isMethodReference
import dev.jason.gboardpatches.patches.gboard.shared.mutableClass
import dev.jason.gboardpatches.patches.gboard.shared.runtimeabi.RuntimeCallEmitter
import dev.jason.gboardpatches.patches.gboard.shared.runtimeabi.RuntimeCallId
import dev.jason.gboardpatches.patches.shared.Constants.COMPATIBILITY_GBOARD

private const val PREFERENCE_CLASS = "Landroidx/preference/Preference;"

/**
 * AMOLED Gboard Settings: hooks the single AndroidX `Preference.a(<holder>)V` row-binding method
 * (found by shape, holder type is R8-renamed). Runtime applies only in dark mode and only when the
 * Community toggle is on. Missing target leaves Gboard settings untouched.
 */
internal val gboardAmoledSettingsPatch = bytecodePatch(
    description = "Pure-black Gboard settings rows in dark mode.",
) {
    compatibleWith(COMPATIBILITY_GBOARD)
    dependsOn(gboardPatchesExtensionCarrierPatch)

    execute {
        val bind = runCatching {
            mutableClass(PREFERENCE_CLASS).methods.firstOrNull { method ->
                method.name == "a" && method.returnType == "V" &&
                    method.parameterTypes.size == 1 &&
                    method.parameterTypes[0].toString().let { it.startsWith("L") && !it.startsWith("Landroid") } &&
                    method.implementation != null
            }
        }.getOrNull()
        if (bind == null) {
            println("[AMOLED Settings] WARNING: preference row-binding method not found; feature inactive.")
            return@execute
        }
        val call = RuntimeCallId.AMOLED_SETTINGS_APPLY
        if (bind.implementation!!.instructions.none { it.isMethodReference(call.encodedAbi) }) {
            // Entry hook: the holder register is reused as a boolean later in the method.
            bind.addInstructions(0, RuntimeCallEmitter.invoke(call, "p0 .. p1"))
        }
    }
}
