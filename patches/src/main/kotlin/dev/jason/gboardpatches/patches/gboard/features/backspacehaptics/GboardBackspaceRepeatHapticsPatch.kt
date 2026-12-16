package dev.jason.gboardpatches.patches.gboard.features.backspacehaptics

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.bytecodePatch
import dev.jason.gboardpatches.patches.gboard.shared.generated.GboardVersionBindings as Profile
import dev.jason.gboardpatches.patches.gboard.shared.gboardPatchesExtensionCarrierPatch
import dev.jason.gboardpatches.patches.gboard.shared.isMethodReference
import dev.jason.gboardpatches.patches.gboard.shared.mutableClass
import dev.jason.gboardpatches.patches.gboard.shared.runtimeabi.RuntimeCallEmitter
import dev.jason.gboardpatches.patches.gboard.shared.runtimeabi.RuntimeCallId
import dev.jason.gboardpatches.patches.shared.Constants.COMPATIBILITY_GBOARD

private const val ACTION_DEF = "Lcom/google/android/libraries/inputmethod/metadata/ActionDef;"
private const val SOFT_KEY_DEF = "Lcom/google/android/libraries/inputmethod/metadata/SoftKeyDef;"

/**
 * Backspace Repeat Haptic Feedback: marks every native auto-repeat dispatch of the pointer tracker
 * (`(ActionDef, SoftKeyDef, J, Z, J, I)V`, the method upstream fingerprints) so the connection
 * wrapper can pulse once when that tick really deletes something. No timer of our own.
 */
internal val gboardBackspaceRepeatHapticsPatch = bytecodePatch(
    description = "One haptic pulse per native backspace repeat tick.",
) {
    compatibleWith(COMPATIBILITY_GBOARD)
    dependsOn(gboardPatchesExtensionCarrierPatch)

    execute {
        val owner = runCatching { mutableClass(Profile.pointerOwnerType.descriptor) }.getOrNull()
        val candidates = owner?.methods?.filter {
            it.returnType == "V" && it.implementation != null &&
                it.parameterTypes.map(Any::toString) == listOf(ACTION_DEF, SOFT_KEY_DEF, "J", "Z", "J", "I")
        }.orEmpty()
        val repeat = candidates.singleOrNull()
        if (repeat == null) {
            println(
                "[Backspace Repeat Haptics] WARNING: native repeat dispatch not found in " +
                    "${Profile.pointerOwnerType.descriptor} (${candidates.size} signature matches); feature inactive.",
            )
            return@execute
        }
        val call = RuntimeCallId.BACKSPACE_NATIVE_REPEAT
        if (repeat.implementation!!.instructions.none { it.isMethodReference(call.encodedAbi) }) {
            repeat.addInstructions(0, RuntimeCallEmitter.invoke(call, ""))
        }
        println("[Backspace Repeat Haptics] hooked ${repeat.name} in ${Profile.pointerOwnerType.descriptor}.")
    }
}
