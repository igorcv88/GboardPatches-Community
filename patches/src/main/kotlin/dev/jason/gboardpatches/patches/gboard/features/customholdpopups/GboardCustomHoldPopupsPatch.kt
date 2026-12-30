/* Ported and adapted from GinType (GPLv3). */
package dev.jason.gboardpatches.patches.gboard.features.customholdpopups

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.patch.resourcePatch
import app.morphe.patcher.util.proxy.mutableTypes.MutableClass
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod.Companion.toMutable
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.builder.MutableMethodImplementation
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodParameter
import dev.jason.gboardpatches.patches.gboard.features.featureflags.applyFeatureMarker
import dev.jason.gboardpatches.patches.gboard.shared.GboardSoftKeyFamilyFeature
import dev.jason.gboardpatches.patches.gboard.shared.gboardPatchesExtensionCarrierPatch
import dev.jason.gboardpatches.patches.gboard.shared.gboardSoftKeyFamilyFeaturePatch
import dev.jason.gboardpatches.patches.gboard.shared.isMethodReference
import dev.jason.gboardpatches.patches.gboard.shared.mutableClass
import dev.jason.gboardpatches.patches.gboard.shared.runtimeabi.RuntimeAbiCatalog
import dev.jason.gboardpatches.patches.gboard.shared.runtimeabi.RuntimeCallEmitter
import dev.jason.gboardpatches.patches.gboard.shared.runtimeabi.RuntimeCallId
import dev.jason.gboardpatches.patches.shared.Constants.COMPATIBILITY_GBOARD

private const val CUSTOM_HOLD_POPUPS_FEATURE_MARKER =
    "dev.jason.gboardpatches.feature.custom_hold_popups"
private const val BASIC_MOTION_EVENT_HANDLER_CLASS =
    "Lcom/google/android/apps/inputmethod/libs/framework/keyboard/handler/BasicMotionEventHandler;"
private const val SOFT_KEY_DEF_CLASS =
    "Lcom/google/android/libraries/inputmethod/metadata/SoftKeyDef;"
private const val ORIG_FIRE_KEY_DATA_HELPER_NAME = "gboardPatchesOriginalFireKeyData"

internal val gboardCustomHoldPopupsFeatureMarkerPatch = resourcePatch(
    description = "Mark the Custom Hold Popups feature.",
) {
    compatibleWith(COMPATIBILITY_GBOARD)
    finalize {
        applyFeatureMarker(CUSTOM_HOLD_POPUPS_FEATURE_MARKER)
    }
}

/**
 * C1 / ID 21 — SoftKey metadata hook via Community SoftKey composer (beforeOrder = 225,
 * ordered before HIDE_LONG_PRESS_ACCENTS = 250).
 */
internal val gboardCustomHoldPopupsSoftKeyPatch = gboardSoftKeyFamilyFeaturePatch(
    description = "Augment SoftKeyDef hold popups before HIDE_LONG_PRESS_ACCENTS.",
    feature = GboardSoftKeyFamilyFeature.CUSTOM_HOLD_POPUPS,
)

/**
 * C1 / ID 21 — Popup lifecycle and key-dispatch hooks, resolved dynamically by shape.
 * Failure to resolve any target logs a WARNING and leaves the feature safely inactive.
 */
internal val gboardCustomHoldPopupsBytecodePatch = bytecodePatch(
    description = "Hook hold popup selection/dismissal and key dispatch for Custom Hold Popups.",
) {
    compatibleWith(COMPATIBILITY_GBOARD)
    dependsOn(
        gboardPatchesExtensionCarrierPatch,
        gboardCustomHoldPopupsFeatureMarkerPatch,
        gboardCustomHoldPopupsSoftKeyPatch,
    )

    execute {
        runCatching {
            val basicHandlerClass = mutableClass(BASIC_MOTION_EVENT_HANDLER_CLASS)
            val fireKeyDataMethod = findFireKeyDataMethod(basicHandlerClass)
                ?: run {
                    println("[CustomHoldPopups] WARNING: BasicMotionEventHandler.fireKeyData not found.")
                    return@execute
                }
            val touchActionBundleDescriptor = fireKeyDataMethod.parameterTypes[0].toString()
            val touchActionBundleClass = mutableClass(touchActionBundleDescriptor)

            // 1. TouchActionBundle.showPopup(J)V
            findShowPopupMethod(touchActionBundleClass)?.let { showPopup ->
                val abi = RuntimeAbiCatalog.abi(RuntimeCallId.CUSTOM_HOLD_POPUPS_ON_POPUP_SHOWN)
                val insns = showPopup.implementation?.instructions?.toList().orEmpty()
                if (insns.none { it.isMethodReference(abi.reference) }) {
                    val invoke = RuntimeCallEmitter.invoke(
                        RuntimeCallId.CUSTOM_HOLD_POPUPS_ON_POPUP_SHOWN,
                        "p0 .. p0",
                    )
                    insns.mapIndexedNotNull { idx, insn ->
                        if (insn.opcode == Opcode.RETURN_VOID) idx else null
                    }.sortedDescending().forEach { retIdx ->
                        showPopup.addInstructions(retIdx, invoke)
                    }
                }
            } ?: println("[CustomHoldPopups] WARNING: TouchActionBundle.showPopup not found.")

            // 2. PopupManager handleMove / hide / close
            findPopupManagerClass(this, touchActionBundleClass)?.let { popupManager ->
                val handleMove = popupManager.methods.singleOrNull {
                    (it.accessFlags and AccessFlags.STATIC.value) == 0 &&
                        it.returnType == "Z" &&
                        it.parameterTypes == listOf("F", "F", "Z")
                }
                if (handleMove != null) {
                    val abi = RuntimeAbiCatalog.abi(RuntimeCallId.CUSTOM_HOLD_POPUPS_ON_POPUP_SELECTION_UPDATED)
                    val insns = handleMove.implementation?.instructions?.toList().orEmpty()
                    if (insns.none { it.isMethodReference(abi.reference) }) {
                        val invoke = RuntimeCallEmitter.invoke(
                            RuntimeCallId.CUSTOM_HOLD_POPUPS_ON_POPUP_SELECTION_UPDATED,
                            "p0, p3",
                        )
                        insns.mapIndexedNotNull { idx, insn ->
                            if (insn.opcode != Opcode.IPUT_OBJECT) return@mapIndexedNotNull null
                            val ref = (insn as? ReferenceInstruction)?.reference as? FieldReference
                                ?: return@mapIndexedNotNull null
                            if (ref.definingClass == popupManager.type) idx else null
                        }.sortedDescending().forEach { putIdx ->
                            handleMove.addInstructions(putIdx + 1, invoke)
                        }
                    }
                }

                val hideAbi = RuntimeAbiCatalog.abi(RuntimeCallId.CUSTOM_HOLD_POPUPS_ON_POPUP_HIDDEN)
                val hideInvoke = RuntimeCallEmitter.invoke(RuntimeCallId.CUSTOM_HOLD_POPUPS_ON_POPUP_HIDDEN, "p0")
                val hideMethod = popupManager.methods.singleOrNull {
                    (it.accessFlags and AccessFlags.STATIC.value) == 0 &&
                        it.returnType == "V" &&
                        it.parameterTypes == listOf("J")
                }
                val closeMethod = popupManager.methods.firstOrNull {
                    (it.accessFlags and AccessFlags.STATIC.value) == 0 &&
                        it.name == "close" &&
                        it.returnType == "V" &&
                        it.parameterTypes.isEmpty()
                }
                listOfNotNull(hideMethod, closeMethod).forEach { m ->
                    if (m.implementation?.instructions?.none { it.isMethodReference(hideAbi.reference) } == true) {
                        m.addInstructions(0, hideInvoke)
                    }
                }
            } ?: println("[CustomHoldPopups] WARNING: PopupManager class not found.")

            // 3. BasicMotionEventHandler.fireKeyData(...)V
            val interceptAbi = RuntimeAbiCatalog.abi(
                RuntimeCallId.CUSTOM_HOLD_POPUPS_SHOULD_INTERCEPT_KEY_DATA_DISPATCH,
            )
            val alreadyHooked = fireKeyDataMethod.implementation?.instructions
                ?.any { it.isMethodReference(interceptAbi.reference) } == true ||
                basicHandlerClass.methods.any { it.name == ORIG_FIRE_KEY_DATA_HELPER_NAME }
            if (!alreadyHooked) {
                val origImpl = fireKeyDataMethod.implementation ?: return@execute
                val paramTypes = fireKeyDataMethod.parameterTypes.map { it.toString() }
                val paramWords = 1 + paramTypes.fold(0) { acc, p ->
                    acc + if (p == "J" || p == "D") 2 else 1
                }
                val lastParamReg = paramWords - 1
                val paramDescriptor = paramTypes.joinToString("")
                val origName = fireKeyDataMethod.name
                val origFlags = fireKeyDataMethod.accessFlags
                val origAnnotations = fireKeyDataMethod.annotations
                val interceptInvoke = RuntimeCallEmitter.invoke(
                    RuntimeCallId.CUSTOM_HOLD_POPUPS_SHOULD_INTERCEPT_KEY_DATA_DISPATCH,
                    "p0 .. p4",
                )

                basicHandlerClass.methods.add(
                    MutableMethod(
                        ImmutableMethod(
                            BASIC_MOTION_EVENT_HANDLER_CLASS,
                            ORIG_FIRE_KEY_DATA_HELPER_NAME,
                            paramTypes.map { ImmutableMethodParameter(it, null, null) },
                            "V",
                            AccessFlags.PRIVATE.value or AccessFlags.FINAL.value,
                            origAnnotations,
                            null,
                            ImmutableMethodImplementation.of(origImpl),
                        ),
                    ),
                )
                basicHandlerClass.methods.remove(fireKeyDataMethod)

                val wrapper = ImmutableMethod(
                    BASIC_MOTION_EVENT_HANDLER_CLASS,
                    origName,
                    paramTypes.map { ImmutableMethodParameter(it, null, null) },
                    "V",
                    origFlags,
                    origAnnotations,
                    null,
                    MutableMethodImplementation(paramWords + 1),
                ).toMutable()
                wrapper.addInstructionsWithLabels(
                    0,
                    """
                        $interceptInvoke
                        move-result v0
                        if-eqz v0, :custom_hold_popups_allow_dispatch
                        return-void
                        :custom_hold_popups_allow_dispatch
                        invoke-direct/range {p0 .. p$lastParamReg}, $BASIC_MOTION_EVENT_HANDLER_CLASS->$ORIG_FIRE_KEY_DATA_HELPER_NAME($paramDescriptor)V
                        return-void
                    """.trimIndent(),
                )
                basicHandlerClass.methods.add(wrapper)
            }
        }.onFailure {
            println("[CustomHoldPopups] WARNING: failed to install hooks: ${it.message}")
        }
    }
}

private fun findFireKeyDataMethod(basicHandlerClass: MutableClass): MutableMethod? {
    val candidates = basicHandlerClass.methods.filter { method ->
        (method.accessFlags and AccessFlags.STATIC.value) == 0 &&
            method.returnType == "V" &&
            method.parameterTypes.size >= 5 &&
            method.parameterTypes[3] == SOFT_KEY_DEF_CLASS &&
            method.parameterTypes[4] == "J"
    }
    return candidates.singleOrNull() ?: candidates.firstOrNull { it.name == "o" || it.name == "h" }
}

private fun findShowPopupMethod(touchActionBundleClass: MutableClass): MutableMethod? {
    val longVoidMethods = touchActionBundleClass.methods.filter { method ->
        (method.accessFlags and AccessFlags.STATIC.value) == 0 &&
            method.returnType == "V" &&
            method.parameterTypes == listOf("J")
    }
    val byTrace = longVoidMethods.filter { method ->
        method.implementation?.instructions?.any { insn ->
            insn.opcode == Opcode.CONST_STRING &&
                ((insn as? ReferenceInstruction)?.reference as? StringReference)
                    ?.string == "TouchActionBundle.showPopup"
        } == true
    }
    return byTrace.singleOrNull() ?: longVoidMethods.firstOrNull { it.name == "D" || it.name == "F" }
}

private fun findPopupManagerClass(
    context: BytecodePatchContext,
    touchActionBundleClass: MutableClass,
): MutableClass? {
    val candidateTypes = touchActionBundleClass.fields
        .asSequence()
        .filter { !AccessFlags.STATIC.isSet(it.accessFlags) }
        .map { it.type }
        .filter { it.startsWith("L") && !it.startsWith("Ljava/") && !it.startsWith("Landroid/") }
        .distinct()
        .toList()

    val matching = candidateTypes.mapNotNull { descriptor ->
        val cls = runCatching { context.mutableClass(descriptor) }.getOrNull() ?: return@mapNotNull null
        val hasHandleMove = cls.methods.any { m ->
            !AccessFlags.STATIC.isSet(m.accessFlags) &&
                m.returnType == "Z" &&
                m.parameterTypes == listOf("F", "F", "Z")
        }
        val hasHide = cls.methods.any { m ->
            !AccessFlags.STATIC.isSet(m.accessFlags) &&
                m.returnType == "V" &&
                m.parameterTypes == listOf("J")
        }
        val hasClose = cls.methods.any { m ->
            !AccessFlags.STATIC.isSet(m.accessFlags) &&
                m.name == "close" &&
                m.returnType == "V" &&
                m.parameterTypes.isEmpty()
        }
        if (hasHandleMove && hasHide && hasClose) cls else null
    }
    return matching.singleOrNull()
}
