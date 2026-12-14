package dev.jason.gboardpatches.patches.gboard.features.clipboard

import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod.Companion.toMutable
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import dev.jason.gboardpatches.patches.gboard.shared.VerifiedTransformationPlan
import dev.jason.gboardpatches.patches.gboard.shared.VerifiedTransformationState
import dev.jason.gboardpatches.patches.gboard.shared.applyVerified
import dev.jason.gboardpatches.patches.gboard.shared.addHelperMethodIfMissing
import dev.jason.gboardpatches.patches.gboard.shared.addInstructionsBeforeReturnOnAllPaths
import dev.jason.gboardpatches.patches.gboard.shared.findMutableMethodOrThrow
import dev.jason.gboardpatches.patches.gboard.shared.gboardPatchesExtensionCarrierPatch
import dev.jason.gboardpatches.patches.gboard.shared.isMethodReference
import dev.jason.gboardpatches.patches.gboard.shared.isOpcode
import dev.jason.gboardpatches.patches.gboard.shared.mutableClass
import dev.jason.gboardpatches.patches.gboard.shared.returnInstructionIndices
import dev.jason.gboardpatches.patches.gboard.shared.runtimeabi.RuntimeAbiCatalog
import dev.jason.gboardpatches.patches.gboard.shared.runtimeabi.RuntimeCallEmitter
import dev.jason.gboardpatches.patches.gboard.shared.runtimeabi.RuntimeCallId

private val TRIM_RUNTIME_CALL = RuntimeCallId.CLIPBOARD_RUNTIME_AFTER_ADAPTER_TRIM
private val ITEM_BIND_BEFORE_RUNTIME_CALL = RuntimeCallId.CLIPBOARD_RUNTIME_BEFORE_ITEM_BIND
private val ITEM_BIND_RUNTIME_CALL = RuntimeCallId.CLIPBOARD_RUNTIME_AFTER_ITEM_BIND

internal val gboardClipboardAdapterTrimPatch = bytecodePatch(
    description = "調整 clipboard adapter trim 保險"
) {
    dependsOn(gboardPatchesExtensionCarrierPatch)

    execute {
        val mutableMethod = findMutableMethodOrThrow(
            classType = CLIPBOARD_ADAPTER_CLASS,
            name = "F",
            returnType = "V",
            parameterTypes = emptyList()
        )
        mutableMethod.applyClipboardAdapterTrimDelegate()
    }
}

internal val gboardClipboardItemBindPatch = bytecodePatch(
    description = "調整 clipboard countdown / creation time / preview lines bind。"
) {
    dependsOn(gboardPatchesExtensionCarrierPatch)

    execute {
        val mutableMethod = findMutableMethodOrThrow(
            classType = CLIPBOARD_ADAPTER_CLASS,
            name = "p",
            returnType = "V",
            parameterTypes = listOf(RECYCLER_VIEW_HOLDER_CLASS, "I")
        )
        applyClipboardItemBindWrapper(mutableClass(CLIPBOARD_ADAPTER_CLASS), mutableMethod)
    }
}

internal fun MutableMethod.applyClipboardAdapterTrimDelegate() {
    requireExactClipboardTarget(CLIPBOARD_ADAPTER_CLASS, "F", "V", emptyList())
    applyVerified(
        VerifiedTransformationPlan(
            targetName = "$CLIPBOARD_ADAPTER_CLASS->F()V",
            classify = { method ->
                method.classifyClipboardReturnDelegate(TRIM_METHOD_DESCRIPTOR, 1)
            },
            mutate = { method ->
                method.injectClipboardReturnDelegate(TRIM_DELEGATE)
                method
            },
        ),
    )
}

private fun MutableMethod.classifyClipboardReturnDelegate(
    descriptor: String,
    parameterRegisterCount: Int,
): VerifiedTransformationState {
    val instructions = implementation?.instructions
        ?: error("No instructions in $definingClass->$name")
    val returnIndices = returnInstructionIndices().filter {
        instructions[it].isOpcode("RETURN_VOID")
    }
    check(returnIndices.isNotEmpty()) {
        "Could not resolve return instructions in $definingClass->$name"
    }
    val delegateCount = instructions.count { it.isMethodReference(descriptor) }
    val runtimeReferenceCount = instructions.clipboardRuntimeReferenceCount()
    if (runtimeReferenceCount > 0) {
        val completed = delegateCount == returnIndices.size &&
            runtimeReferenceCount == delegateCount &&
            returnIndices.all { returnIndex ->
                instructions.getOrNull(returnIndex - 1)?.isExactRangeInvoke(
                    descriptor,
                    p0Register(),
                    parameterRegisterCount,
                ) == true
            }
        return if (completed) {
            VerifiedTransformationState.PATCHED
        } else {
            VerifiedTransformationState.MALFORMED
        }
    }
    return VerifiedTransformationState.STOCK
}

private fun MutableMethod.injectClipboardReturnDelegate(delegate: String) {
    val instructions = implementation?.instructions
        ?: error("No instructions in $definingClass->$name")
    val returnIndices = returnInstructionIndices().filter {
        instructions[it].isOpcode("RETURN_VOID")
    }
    // jumps the no-trim path straight to the merged return; keep it on the delegate.
    returnIndices.sortedDescending().forEach { returnIndex ->
        addInstructionsBeforeReturnOnAllPaths(returnIndex, delegate)
    }
}

private val TRIM_DELEGATE = """
    ${RuntimeCallEmitter.invoke(TRIM_RUNTIME_CALL, "p0 .. p0")}
""".trimIndent()

private val TRIM_METHOD_DESCRIPTOR = RuntimeAbiCatalog.abi(TRIM_RUNTIME_CALL).reference
private const val ITEM_BIND_STOCK_REGISTER_COUNT = 16
internal const val CLIPBOARD_STOCK_BIND = "jasondevClipboardStockBind"
private const val ITEM_BIND_RETURN_COUNT = 2

internal fun applyClipboardItemBindWrapper(
    owner: app.morphe.patcher.util.proxy.mutableTypes.MutableClass,
    target: MutableMethod,
) {
    target.requireExactClipboardTarget(CLIPBOARD_ADAPTER_CLASS, "p", "V", listOf(RECYCLER_VIEW_HOLDER_CLASS, "I"))
    check(target.implementation?.registerCount == ITEM_BIND_STOCK_REGISTER_COUNT &&
        target.returnInstructionIndices().size == ITEM_BIND_RETURN_COUNT) {
        "Clipboard item-bind stock register/return drift"
    }
    val helper = CLIPBOARD_STOCK_BIND
    check(owner.methods.none { it.name == helper }) { "Clipboard bind helper collision" }
    owner.methods.add(ImmutableMethod(target.definingClass, helper, target.parameters, target.returnType,
        AccessFlags.PRIVATE.value or AccessFlags.FINAL.value, target.annotations, target.hiddenApiRestrictions,
        target.implementation).toMutable())
    owner.methods.remove(target)
    owner.addHelperMethodIfMissing(target.name, target.parameterTypes.map { it.toString() }, target.returnType, target.accessFlags,
        4, """
            ${RuntimeCallEmitter.invoke(ITEM_BIND_BEFORE_RUNTIME_CALL, "p0 .. p2")}
            invoke-direct {p0, p1, p2}, ${target.definingClass}->$helper(Lku;I)V
            ${RuntimeCallEmitter.invoke(ITEM_BIND_RUNTIME_CALL, "p0 .. p2")}
            return-void
            move-exception v0
            ${RuntimeCallEmitter.invoke(RuntimeCallId.CLIPBOARD_RUNTIME_ABORT_ITEM_BIND, "")}
            throw v0
        """.trimIndent())

    // Attach a real DEX handler. The instruction-only smali parser does not own try blocks.
    val wrapper = owner.methods.single { it.name == target.name && it.parameterTypes == target.parameterTypes }
    val code = checkNotNull(wrapper.implementation)
    check(code.instructions.size == 7 && code.instructions[4].isOpcode("MOVE_EXCEPTION"))
    code.addCatch("Ljava/lang/Throwable;", code.newLabelForIndex(1),
        code.newLabelForIndex(2), code.newLabelForIndex(4))
}
