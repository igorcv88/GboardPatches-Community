package dev.jason.gboardpatches.patches.gboard.features.cleanlinks

import dev.jason.gboardpatches.patches.gboard.shared.generated.GboardVersionBindings as Profile

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.BytecodePatchContext
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import dev.jason.gboardpatches.patches.gboard.shared.mutableClass
import app.morphe.patcher.patch.bytecodePatch
import dev.jason.gboardpatches.patches.gboard.shared.findMutableMethodOrThrow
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
        installDispatcherEntryCleaner()
        installPillDisplayAndDirectPasteGuards()
        installPillJournal()
        installPillCopyFullLink()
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

/**
 * The toolbar clipboard pill inserts through the same stock text dispatcher as the clipboard
 * keyboard but never passes through the keyboard's paste method, so the clean URL has to be
 * applied where both routes meet: the dispatcher's text argument (4th parameter). Cleaning is
 * idempotent, so the clipboard keyboard route (cleaned earlier for the Undo/Redo journal) is
 * unaffected. The clipboard and Gboard's record keep the original text.
 */
private fun BytecodePatchContext.installDispatcherEntryCleaner() {
    val clean = RuntimeCallId.CLEAN_LINKS_FOR_PASTE
    val dispatcher = runCatching { findMutableMethodOrThrow(Profile.communityPasteDispatch) }.getOrNull()
    val first = dispatcher?.implementation?.instructions?.firstOrNull()
    if (dispatcher == null || dispatcher.parameterTypes.getOrNull(3)?.toString() != "Ljava/lang/String;") {
        println("[Clean Links] WARNING: paste dispatcher not found; pill route stays stock.")
        return
    }
    if (first != null && first.isMethodReference(clean.encodedAbi)) return
    dispatcher.addInstructions(
        0,
        RuntimeCallEmitter.invoke(clean, "p3 .. p3") + "\nmove-result-object p3",
    )
}

private const val PILL_OWNER = "Lfqx;"
private const val NATIVE_CLIP = "Lfqz;"

/**
 * Remaining pill routes (18.8.3 reviewed shapes, each optional: a miss leaves that route stock):
 * the chip label builder `Lfqx;->z(...)` shows the clean URL (the clip itself is untouched), and
 * the quick-paste direct system paste `Lfqx;->y(Lfqz;Z)Z` is declined for clips that have a clean
 * form, so the cleaned dispatcher route is used. Ordinary text keeps the native route.
 */
private fun BytecodePatchContext.installPillDisplayAndDirectPasteGuards() {
    val display = RuntimeCallId.CLEAN_LINKS_FOR_DISPLAY
    val direct = RuntimeCallId.CLEAN_LINKS_DIRECT_PASTE_ALLOWED
    runCatching {
        val owner = mutableClass(PILL_OWNER)
        val label = owner.methods.singleOrNull {
            it.name == "z" && it.returnType == "Landroid/view/View;" &&
                it.parameterTypes.getOrNull(1)?.toString() == NATIVE_CLIP
        }
        val instructions = label?.implementation?.instructions?.toList().orEmpty()
        val read = instructions.indexOfFirst { it.isMethodReference("$NATIVE_CLIP->i()Ljava/lang/String;") }
        val moved = instructions.getOrNull(read + 1)
        if (label == null || read < 0 || moved?.opcode != Opcode.MOVE_RESULT_OBJECT ||
            instructions.any { it.isMethodReference(display.encodedAbi) }
        ) {
            println("[Clean Links] WARNING: pill label builder not found; pill label stays stock.")
        } else {
            val register = (moved as OneRegisterInstruction).registerA
            label.addInstructions(
                read + 2,
                RuntimeCallEmitter.invoke(display, "v$register .. v$register") +
                    "\nmove-result-object v$register",
            )
        }
        val quick = owner.methods.singleOrNull {
            it.name == "y" && it.returnType == "Z" &&
                it.parameterTypes.map { type -> type.toString() } == listOf(NATIVE_CLIP, "Z")
        }
        if (quick == null || quick.implementation?.instructions?.any { it.isMethodReference(direct.encodedAbi) } == true) {
            println("[Clean Links] WARNING: quick-paste direct guard not applied.")
        } else {
            quick.addInstructions(
                0,
                RuntimeCallEmitter.invoke(direct, "p0 .. p1") + "\nmove-result p1",
            )
        }
    }.onFailure { println("[Clean Links] WARNING: pill guards skipped: ${it.message}") }
}

/**
 * The pill route inserts through the stock text dispatcher without passing through the keyboard
 * paste method that carries the Undo/Redo journal hooks, so a pill paste was neither journaled nor
 * invalidated older history. Mirror the keyboard route at the pill's own call site
 * (`Lfqx;->g(View, Lfqz, Lrbh, Z)`): attempt marker at entry, clean text (register holding
 * `Lfqz;->i()`) captured before the dispatcher, observation after it.
 */
private fun BytecodePatchContext.installPillJournal() {
    val attempt = RuntimeCallId.EDITING_NATIVE_CLIPBOARD_ATTEMPT
    val before = RuntimeCallId.EDITING_NATIVE_CLIPBOARD_BEFORE_TEXT
    val after = RuntimeCallId.EDITING_NATIVE_CLIPBOARD_AFTER_TEXT
    val clean = RuntimeCallId.CLEAN_LINKS_FOR_PASTE
    runCatching {
        val method = mutableClass(PILL_OWNER).methods.singleOrNull {
            it.name == "g" && it.returnType == "V" &&
                it.parameterTypes.map { type -> type.toString() }.let { types ->
                    types.size == 4 && types[1] == NATIVE_CLIP && types[3] == "Z"
                }
        } ?: error("pill click handler not found")
        val instructions = method.implementation!!.instructions.toList()
        if (instructions.any { it.isMethodReference(before.encodedAbi) }) return@runCatching
        val dispatcher = Profile.communityPasteDispatch.reference
        val matches = instructions.indices.filter { instructions[it].isMethodReference(dispatcher) }
        check(matches.size == 1) { "expected one dispatcher call in the pill handler" }
        val index = matches.single()
        val invoke = instructions[index] as? RegisterRangeInstruction
            ?: error("pill dispatcher call must be a range invocation")
        check(invoke.registerCount == 6) { "unreviewed pill dispatcher shape" }
        val text = "v${invoke.startRegister + 3}"
        method.addInstructions(index + 1, RuntimeCallEmitter.invoke(after, ""))
        method.addInstructions(
            index,
            RuntimeCallEmitter.invoke(clean, "$text .. $text") + "\nmove-result-object $text\n" +
                RuntimeCallEmitter.invoke(before, "$text .. $text"),
        )
        method.addInstructions(0, RuntimeCallEmitter.invoke(attempt, ""))
    }.onFailure { println("[Clean Links] WARNING: pill journal capture skipped: ${it.message}") }
}

/**
 * "Copy full link": at the end of the pill label builder `Lfqx;->z(...)` the finished view and
 * the clip (`p2`) are handed to the runtime, which attaches a long-press that restores the
 * original URL to the clipboard.
 */
private fun BytecodePatchContext.installPillCopyFullLink() {
    val attach = RuntimeCallId.CLEAN_LINKS_ATTACH_COPY_FULL
    runCatching {
        val label = mutableClass(PILL_OWNER).methods.singleOrNull {
            it.name == "z" && it.returnType == "Landroid/view/View;" &&
                it.parameterTypes.getOrNull(1)?.toString() == NATIVE_CLIP
        } ?: error("pill label builder not found")
        val instructions = label.implementation!!.instructions.toList()
        if (instructions.any { it.isMethodReference(attach.encodedAbi) }) return@runCatching
        val last = instructions.lastIndex
        val ret = instructions[last]
        check(ret.opcode == Opcode.RETURN_OBJECT) { "pill label builder does not end with return-object" }
        val view = "v${(ret as OneRegisterInstruction).registerA}"
        label.addInstructions(last, RuntimeCallEmitter.invoke(attach, "$view, p2"))
    }.onFailure { println("[Clean Links] WARNING: Copy full link not attached: ${it.message}") }
}
