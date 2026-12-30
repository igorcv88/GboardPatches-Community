package dev.jason.gboardpatches.patches.gboard.features.clipboard

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction10t
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction21t
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import dev.jason.gboardpatches.patches.gboard.shared.VerifiedTransformationPlan
import dev.jason.gboardpatches.patches.gboard.shared.VerifiedTransformationState
import dev.jason.gboardpatches.patches.gboard.shared.applyVerified
import dev.jason.gboardpatches.patches.gboard.shared.findMutableMethodOrThrow
import dev.jason.gboardpatches.patches.gboard.shared.isMethodReference
import dev.jason.gboardpatches.patches.gboard.shared.isOpcode
import dev.jason.gboardpatches.patches.gboard.shared.isInvoke
import dev.jason.gboardpatches.patches.gboard.shared.isRegisterOperation
import dev.jason.gboardpatches.patches.gboard.shared.gboardPatchesExtensionCarrierPatch
import dev.jason.gboardpatches.patches.gboard.shared.runtimeabi.RuntimeAbiCatalog
import dev.jason.gboardpatches.patches.gboard.shared.runtimeabi.RuntimeCallEmitter
import dev.jason.gboardpatches.patches.gboard.shared.runtimeabi.RuntimeCallId

private val LOADER_RUNTIME_CALL = RuntimeCallId.CLIPBOARD_RUNTIME_MAYBE_BUILD_LOADER_RESULT

internal val gboardClipboardLoaderPatch = bytecodePatch(
    description = "移植 clipboard visible list 重組與 TTL cutoff"
) {
    dependsOn(gboardPatchesExtensionCarrierPatch)

    execute {
        val mutableMethod = findMutableMethodOrThrow(
            classType = CLIPBOARD_LOADER_CALLABLE_CLASS,
            name = "call",
            returnType = "Ljava/lang/Object;",
            parameterTypes = emptyList()
        )
        mutableMethod.applyClipboardLoaderDelegate()
        // This callback runs on the IME thread. Native 18.8.3 eagerly decodes every
        // image-only row before publishing the list; the existing item-bind hook
        // can load just the requested previews instead.
        findMutableMethodOrThrow("Lfdy;", "b", "V", listOf("Ljava/lang/Object;"))
            .applyClipboardLazyThumbnailLoop()
        // Every row with a gallery image costs one MediaStore query here; the runtime
        // resolves all of them at once and leaves anything it does not know to stock.
        findMutableMethodOrThrow(
            CLIPBOARD_IMAGE_FILES_CLASS, "g", "Ljava/lang/String;",
            listOf("Landroid/content/Context;", "Ljava/lang/String;"),
        ).applyClipboardImageMimeCache()
    }
}

private const val CLIPBOARD_IMAGE_FILES_CLASS = "Lfsr;"

internal fun MutableMethod.applyClipboardImageMimeCache() {
    requireExactClipboardTarget(
        CLIPBOARD_IMAGE_FILES_CLASS, "g", "Ljava/lang/String;",
        listOf("Landroid/content/Context;", "Ljava/lang/String;"),
    )
    val code = checkNotNull(implementation)
    val insns = code.instructions
    // Reviewed shape: three locals, the URI parsed first, one MediaStore path lookup.
    check(code.registerCount == 5 &&
        insns[0].isInvoke("INVOKE_STATIC",
            "Landroid/net/Uri;->parse(Ljava/lang/String;)Landroid/net/Uri;", 4) &&
        insns[1].isRegisterOperation("MOVE_RESULT_OBJECT", 0) &&
        insns.count { it.isMethodReference(
            "Lfsr;->f(Landroid/content/Context;Landroid/net/Uri;)Ljava/lang/String;") } == 1) {
        "Unexpected clipboard image type lookup"
    }
    addInstructions(0, """
        ${RuntimeCallEmitter.invoke(RuntimeCallId.CLIPBOARD_IMAGE_MIME_CACHED, "p0, p1")}

        move-result-object v0

        if-eqz v0, :jasondev_stock_mime

        return-object v0

        :jasondev_stock_mime
    """.trimIndent())
}

internal fun MutableMethod.applyClipboardLoaderDelegate() {
    requireExactClipboardTarget(
        CLIPBOARD_LOADER_CALLABLE_CLASS,
        "call",
        "Ljava/lang/Object;",
        emptyList(),
    )
    applyVerified(
        VerifiedTransformationPlan(
            targetName = "$CLIPBOARD_LOADER_CALLABLE_CLASS->call()Ljava/lang/Object;",
            classify = MutableMethod::classifyClipboardLoader,
            mutate = { method ->
                method.addInstructions(0, LOADER_DELEGATE)
                method
            },
        ),
    )
}

private fun MutableMethod.classifyClipboardLoader(): VerifiedTransformationState {
    val instructions = implementation?.instructions
        ?: error("No instructions in $definingClass->$name")
    val delegateCount = instructions.count { it.isMethodReference(LOADER_METHOD_DESCRIPTOR) }
    val completed = instructions.size >= 4 &&
        instructions[0].isExactRangeInvoke(LOADER_METHOD_DESCRIPTOR, p0Register(), 1) &&
        instructions[1].isOpcode("MOVE_RESULT_OBJECT") &&
        (instructions[1] as? OneRegisterInstruction)?.registerA == 0 &&
        instructions[2].isOpcode("IF_EQZ") &&
        (instructions[2] as? OneRegisterInstruction)?.registerA == 0 &&
        instructions.hasExactBranchTarget(2, 4) &&
        instructions[3].isOpcode("RETURN_OBJECT") &&
        (instructions[3] as? OneRegisterInstruction)?.registerA == 0
    return when (instructions.clipboardRuntimeReferenceCount()) {
        0 -> VerifiedTransformationState.STOCK
        1 -> if (delegateCount == 1 && completed) {
            VerifiedTransformationState.PATCHED
        } else {
            VerifiedTransformationState.MALFORMED
        }
        else -> VerifiedTransformationState.MALFORMED
    }
}

private val LOADER_DELEGATE = """
    ${RuntimeCallEmitter.invoke(LOADER_RUNTIME_CALL, "p0 .. p0")}

    move-result-object v0

    if-eqz v0, :jasondev_continue

    return-object v0

    :jasondev_continue
""".trimIndent()

private val LOADER_METHOD_DESCRIPTOR = RuntimeAbiCatalog.abi(LOADER_RUNTIME_CALL).reference

/** Preserve the stock list publication and all other cases of the synthetic callback.
 * The reviewed loop reads Iterator.hasNext into v6; its exit target removes the
 * (now empty) rejection list, publishes all rows and notifies the adapter.
 * Only the loop condition changes, with a runtime fallback to stock on binding drift.
 */
internal fun MutableMethod.applyClipboardLazyThumbnailLoop() {
    requireExactClipboardTarget("Lfdy;", "b", "V", listOf("Ljava/lang/Object;"))
    val code = checkNotNull(implementation)
    val insns = code.instructions
    check(code.registerCount == 15)
    val decoder = insns.indices.single { insns[it].isInvoke(
        "INVOKE_VIRTUAL", "Lfsc;->z(Ljava/lang/String;)Landroid/graphics/Bitmap;", 13, 9,
    ) }
    val condition = (0 until decoder).last { insns[it].isInvoke(
        "INVOKE_INTERFACE", "Ljava/util/Iterator;->hasNext()Z", 2,
    ) }
    val publication = ((decoder + 1) until insns.size).first { insns[it].isInvoke(
        "INVOKE_INTERFACE", "Ljava/util/List;->removeAll(Ljava/util/Collection;)Z", 14, 1,
    ) }
    check(insns[condition + 1].isRegisterOperation("MOVE_RESULT", 6) &&
        insns[condition + 2].isRegisterOperation("IF_EQZ", 6) &&
        insns.hasExactBranchTarget(condition + 2, publication) &&
        insns[publication - 1].isOpcode("GOTO") &&
        insns.hasExactBranchTarget(publication - 1, condition) &&
        insns[publication + 1].isInvoke("INVOKE_INTERFACE",
            "Ljava/util/List;->addAll(Ljava/util/Collection;)Z", 0, 14) &&
        insns[publication + 2].isInvoke("INVOKE_VIRTUAL", "Lfsc;->M(Z)V", 13, 8)) {
        "Unexpected clipboard image callback control flow"
    }
    // v13 is the validated adapter at this location, v6 is the live boolean;
    // neither parameter nor any return-value register is reused by this hook.
    addInstructions(condition + 2, """
        ${RuntimeCallEmitter.invoke(RuntimeCallId.CLIPBOARD_RUNTIME_EAGER_THUMBNAIL_LOOP, "v13, v6")}
        move-result v6
    """.trimIndent())

    // Attach both reviewed edges to locations in the destination implementation.
    // Label offsets from an assembled instruction list may become stale on insertion.
    val exit = condition + 4
    val publish = publication + 2
    val patchedCode = checkNotNull(implementation)
    patchedCode.replaceInstruction(exit, BuilderInstruction21t(
        Opcode.IF_EQZ, 6, patchedCode.newLabelForIndex(publish),
    ))
    patchedCode.replaceInstruction(publish - 1, BuilderInstruction10t(
        Opcode.GOTO, patchedCode.newLabelForIndex(condition),
    ))
    val patched = patchedCode.instructions
    check(patched.hasExactBranchTarget(exit, publish) &&
        patched.hasExactBranchTarget(publish - 1, condition)) {
        "Clipboard lazy thumbnail loop branch relocation failed"
    }
}
