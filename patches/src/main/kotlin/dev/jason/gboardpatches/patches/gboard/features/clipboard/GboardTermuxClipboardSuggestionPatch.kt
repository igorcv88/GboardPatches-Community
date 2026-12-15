package dev.jason.gboardpatches.patches.gboard.features.clipboard

import dev.jason.gboardpatches.patches.gboard.shared.generated.GboardVersionBindings as Profile

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.bytecodePatch
import dev.jason.gboardpatches.patches.gboard.shared.findMutableMethodOrThrow
import dev.jason.gboardpatches.patches.gboard.shared.gboardPatchesExtensionCarrierPatch
import dev.jason.gboardpatches.patches.gboard.shared.isMethodReference
import dev.jason.gboardpatches.patches.gboard.shared.runtimeabi.RuntimeCallEmitter
import dev.jason.gboardpatches.patches.gboard.shared.runtimeabi.RuntimeCallId
import dev.jason.gboardpatches.patches.shared.Constants.COMPATIBILITY_GBOARD

/** Exact 18.8.3 helper-local fallback, no EditorInfo or terminal input-policy override. */
internal val gboardTermuxClipboardSuggestionPatch = bytecodePatch(
    description = "Show the latest native clipboard item in Termux's existing suggestion holder.",
) {
    compatibleWith(COMPATIBILITY_GBOARD)
    dependsOn(gboardPatchesExtensionCarrierPatch)
    execute {
        val creation = findMutableMethodOrThrow(Profile.termuxCreation)
        val call = RuntimeCallId.TERMUX_CLIPBOARD_SUGGESTION
        val instructions = creation.implementation!!.instructions
        // Original x has 14 registers; v0 is initialized immediately and p0 is v13.
        check(creation.implementation!!.registerCount == 14) { "Unreviewed clipboard creation registers" }
        val calls = instructions.count { it.isMethodReference(call.encodedAbi) }
        check(calls <= 1) { "Duplicate Termux clipboard fallback" }
        if (calls == 0) creation.addInstructions(0, """
            ${RuntimeCallEmitter.invoke(call, "p0 .. p0")}
            move-result v0
            if-eqz v0, :gboard_termux_clipboard_stock
            return v0
            :gboard_termux_clipboard_stock
            nop
        """.trimIndent())
        // Capture the real HEADER root even when no prediction list is ever delivered.
        // y(View,qgi) is the verified common initialization used by eL/e in 18.8.3.
        val header = findMutableMethodOrThrow(Profile.termuxHeader)
        val ready = RuntimeCallId.TERMUX_CLIPBOARD_HEADER_PREPARED
        val readyCalls = header.implementation!!.instructions.count { it.isMethodReference(ready.encodedAbi) }
        check(readyCalls <= 1) { "Duplicate Termux clipboard header binding" }
        if (readyCalls == 0) header.addInstructions(0, RuntimeCallEmitter.invoke(ready, "p1 .. p2"))
        val close = findMutableMethodOrThrow(Profile.termuxClose)
        val closeCall = RuntimeCallId.TERMUX_CLIPBOARD_CLOSED
        val closes = close.implementation!!.instructions.count { it.isMethodReference(closeCall.encodedAbi) }
        check(closes <= 1) { "Duplicate Termux clipboard cleanup" }
        if (closes == 0) close.addInstructions(0, RuntimeCallEmitter.invoke(closeCall, "p0 .. p0"))
    }
}
