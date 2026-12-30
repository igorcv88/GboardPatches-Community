package dev.jason.gboardpatches.patches.gboard.features.translatelimit

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.bytecodePatch
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import dev.jason.gboardpatches.patches.gboard.shared.gboardPatchesExtensionCarrierPatch
import dev.jason.gboardpatches.patches.gboard.shared.mutableClass
import dev.jason.gboardpatches.patches.gboard.shared.runtimeabi.RuntimeCallEmitter
import dev.jason.gboardpatches.patches.gboard.shared.runtimeabi.RuntimeCallId
import dev.jason.gboardpatches.patches.shared.Constants.COMPATIBILITY_GBOARD

private const val TRANSLATE_KEYBOARD =
    "Lcom/google/android/apps/inputmethod/libs/translate/TranslateKeyboard;"
private const val SOFT_KEYBOARD_VIEW =
    "Lcom/google/android/libraries/inputmethod/widgets/SoftKeyboardView;"
private const val KEYBOARD_VIEW_DEF =
    "Lcom/google/android/libraries/inputmethod/metadata/KeyboardViewDef;"
private const val EDIT_TEXT_ON_KEYBOARD =
    "Lcom/google/android/libraries/inputmethod/widgets/EditTextOnKeyboard;"

/**
 * Port of upstream `GboardTranslateLimitPatch`: after TranslateKeyboard stores its input field,
 * drop the field's length filter. The layout-ready method is found by signature (its name is
 * obfuscated). A missing target leaves stock translation untouched instead of aborting the bundle.
 */
internal val gboardTranslateLimitPatch = bytecodePatch(
    description = "Remove the native translator input length filter.",
) {
    compatibleWith(COMPATIBILITY_GBOARD)
    dependsOn(gboardPatchesExtensionCarrierPatch)

    execute {
        val method = runCatching { mutableClass(TRANSLATE_KEYBOARD) }.getOrNull()?.methods?.singleOrNull {
            it.returnType == "V" &&
                it.parameterTypes.map(Any::toString) == listOf(SOFT_KEYBOARD_VIEW, KEYBOARD_VIEW_DEF)
        }
        if (method == null) {
            println("[Translate Limit] WARNING: TranslateKeyboard layout method not found; feature inactive.")
            return@execute
        }
        val instructions = method.implementation?.instructions?.toList().orEmpty()
        val index = instructions.indexOfFirst { instruction ->
            instruction.opcode.name.startsWith("iput") &&
                ((instruction as? ReferenceInstruction)?.reference as? FieldReference)?.let {
                    it.type == EDIT_TEXT_ON_KEYBOARD
                } == true
        }
        if (index < 0) {
            println("[Translate Limit] WARNING: EditTextOnKeyboard store not found; feature inactive.")
            return@execute
        }
        val register = (instructions[index] as TwoRegisterInstruction).registerA
        if (register > 255) {
            println("[Translate Limit] WARNING: register out of range; feature inactive.")
            return@execute
        }
        method.addInstructions(
            index + 1,
            RuntimeCallEmitter.invoke(RuntimeCallId.TRANSLATE_LIMIT_REMOVE, "v$register .. v$register"),
        )
    }
}
