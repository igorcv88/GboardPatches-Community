package dev.jason.gboardpatches.patches.gboard.features.cleanlinks

import dev.jason.gboardpatches.patches.gboard.shared.generated.GboardVersionBindings as Profile

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.bytecodePatch
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import dev.jason.gboardpatches.patches.gboard.features.editingaccesspoints.gboardNativeClipboardPastePatch
import dev.jason.gboardpatches.patches.gboard.shared.isMethodReference
import dev.jason.gboardpatches.patches.gboard.shared.gboardPatchesExtensionCarrierPatch
import dev.jason.gboardpatches.patches.gboard.shared.runtimeabi.RuntimeCallEmitter
import dev.jason.gboardpatches.patches.gboard.shared.runtimeabi.RuntimeCallId
import dev.jason.gboardpatches.patches.shared.Constants.COMPATIBILITY_GBOARD

/**
 * Clean Clipboard Links, paste side: the text handed to the native clipboard paste dispatcher is
 * replaced by its clean URL before the editor journal captures it, so Undo/Redo record what was
 * really inserted. The clipboard itself and Gboard's record keep the original URL. The card
 * display is handled in the clipboard UI runtime without bytecode.
 */
internal val gboardCleanLinksPastePatch = bytecodePatch(
    description = "Paste the clean form of a copied tracking URL from the native clipboard.",
) {
    compatibleWith(COMPATIBILITY_GBOARD)
    dependsOn(gboardPatchesExtensionCarrierPatch, gboardNativeClipboardPastePatch)

    execute {
        val method = runCatching { Profile.communityNativePaste.resolve(this) }.getOrNull()
        val before = RuntimeCallId.EDITING_NATIVE_CLIPBOARD_BEFORE_TEXT
        val clean = RuntimeCallId.CLEAN_LINKS_FOR_PASTE
        val instructions = method?.implementation?.instructions?.toList().orEmpty()
        val index = instructions.indexOfFirst { it.isMethodReference(before.encodedAbi) }
        val capture = instructions.getOrNull(index) as? RegisterRangeInstruction
        if (method == null || capture == null || capture.registerCount != 1) {
            println("[Clean Links] WARNING: native paste capture point not found; paste stays stock.")
            return@execute
        }
        if (instructions.none { it.isMethodReference(clean.encodedAbi) }) {
            val register = "v${capture.startRegister}"
            method.addInstructions(
                index,
                RuntimeCallEmitter.invoke(clean, "$register .. $register") +
                    "\nmove-result-object $register",
            )
        }
    }
}
