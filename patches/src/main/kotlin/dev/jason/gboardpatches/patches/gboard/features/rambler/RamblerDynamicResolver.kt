// Adapted from assc0d3r/GLYPHCHEMY bd812fc (dev.abotmaker.ramblerenhancements).
package dev.jason.gboardpatches.patches.gboard.features.rambler

import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.util.proxy.mutableTypes.MutableClass
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.WideLiteralInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference

internal data class AgenticExtensionTargets(
    val extensionClass: MutableClass,
    val contextConstructor: MutableMethod,
    val contextParamIndex: Int,
)

internal data class AppendSpacingTargets(
    val extensionClass: MutableClass,
    val targetMethod: MutableMethod,
    val callIndex: Int,
    val pcnRegister: Int,
    val textRegister: Int,
    val pcnType: String,
    val commitMethodName: String,
    val surroundingMethodName: String,
    val pdxType: String,
    val beforeCursorMethodName: String,
    val afterCursorMethodName: String,
)

internal data class MuseStatsTargets(
    val moduleLoadMethod: String,
    val ufcInterfaceClass: String,
    val ufcFeatureEnumClass: String,
    val ufcEnumFromIdMethod: String,
    val ufcReadMethod: String,
    val ufcUpdateMethod: String,
    val functionInterfaceClass: String,
    val museStatsClass: String,
    val museStatsDefaultField: String,
    val museStatsWordsField: String,
    val museWordClass: String,
    val museWordDefaultField: String,
    val museWordTextField: String,
    val protoBaseClass: String,
    val protoBuilderClass: String,
    val protoListClass: String,
    val protoParseMethod: String,
    val protoToBuilderMethod: String,
    val protoMutableCopyMethod: String,
    val builderCopyOnWriteMethod: String,
    val builderBuildMethod: String,
    val builderInstanceField: String,
    val listIsModifiableMethod: String,
)

internal data class PrefsTargets(
    val prefsClass: String,
    val getInstanceMethod: String,
    val readStringMethod: String,
    val writeStringMethod: String,
)

internal data class SessionBundleTargets(
    val bundleMethod: MutableMethod,
    val contextField: String,
    val editorInfoField: String,
    val returnIndicesAndRegisters: List<Pair<Int, Int>>,
)

internal data class ActivateHookTargets(
    val activateMethod: MutableMethod,
    val contextField: String,
)

internal data class CommitPipelineTargets(
    val targetMethod: MutableMethod,
    val insertIndex: Int,
    val pcnRegister: Int,
    val textRegister: Int,
    val pcnGetEditorInfoMethod: String,
    val pcnPerformActionMethod: String,
    val endBatchMethodName: String,
)

internal data class VoiceLifecycleTargets(
    val onVoiceStartMethod: MutableMethod,
    val onListeningStopMethod: MutableMethod,
    val onVoiceStopMethod: MutableMethod,
    val onVoiceErrorMethod: MutableMethod,
    val abortVoiceSessionMethod: MutableMethod,
    /** Phase 0 diagnostics only; null when the shape is not exactly one onVoiceText method. */
    val onVoiceTextMethod: MutableMethod? = null,
    /** Phase 0 cache-size probes: onDeactivate()V and the private cached-audio reader (Z)[B. */
    val onDeactivateMethod: MutableMethod? = null,
    val cacheReadMethod: MutableMethod? = null,
    /** Key event handler on AgenticDictationExtension checking keycode -10066 (X close). */
    val consumeEventMethod: MutableMethod? = null,
)

internal data class RecoveryRuntimeTargets(
    val audioCacheClassType: String?,
    val fjhFieldOnExt: String,
    val executorFieldOnFjh: String,
    val batchRunnableClass: String,
    val noOpListenerClass: String,
    val surroundingProviderMethods: List<MutableMethod>,
)

internal object RamblerDynamicResolver {
    private const val CONTEXT_TYPE = "Landroid/content/Context;"
    private const val INTENT_TYPE = "Landroid/content/Intent;"
    private const val BUNDLE_TYPE = "Landroid/os/Bundle;"
    private const val EDITOR_INFO_TYPE = "Landroid/view/inputmethod/EditorInfo;"
    private const val ANDROIDX_PREFERENCE_TYPE = "Landroidx/preference/Preference;"
    private const val VIEW_TYPE = "Landroid/view/View;"
    private const val CANVAS_TYPE = "Landroid/graphics/Canvas;"
    private const val CHAR_SEQUENCE_TYPE = "Ljava/lang/CharSequence;"
    private const val STRING_TYPE = "Ljava/lang/String;"
    private const val OBJECT_TYPE = "Ljava/lang/Object;"
    private const val OBJECT_ARRAY_TYPE = "[Ljava/lang/Object;"
    private const val RUNTIME_SHADER_TYPE = "Landroid/graphics/RuntimeShader;"
    private const val DRAWABLE_TYPE = "Landroid/graphics/drawable/Drawable;"
    private const val MODULE_MANAGER_TYPE =
        "Lcom/google/android/libraries/inputmethod/module/ModuleManager;"
    private const val USER_FEATURE_CACHE_TYPE =
        "Lcom/google/android/libraries/inputmethod/userfeaturecache/UserFeatureCache;"

    private const val AGENTIC_EXTENSION_LOG_TAG =
        "com/google/android/apps/inputmethod/libs/agenticdictation/extension/AgenticDictationExtension"
    private const val ABSTRACT_UI_CONTROLLER_LOG_TAG =
        "com/google/android/apps/inputmethod/libs/agenticdictation/ui/impl/AbstractRamblerUiController"

    private const val FLOAT_BITS_0_25 = 0x3e800000
    private const val FLOAT_BITS_0_75 = 0x3f400000
    private const val FLOAT_BITS_1_3 = 0x3fa66666

    fun resolveAgenticExtension(context: BytecodePatchContext): AgenticExtensionTargets {
        var agenticDef: ClassDef? = null
        context.classDefForEach { cls ->
            if (agenticDef != null) return@classDefForEach
            val hasContextCtor = cls.methods.any { method ->
                method.name == "<init>" &&
                    method.parameterTypes.isNotEmpty() &&
                    method.parameterTypes.first().toString() == CONTEXT_TYPE
            }
            if (!hasContextCtor) return@classDefForEach
            val strings = cls.collectStrings()
            if (strings.contains(AGENTIC_EXTENSION_LOG_TAG)) {
                agenticDef = cls
            }
        }
        val found = agenticDef ?: throw PatchException(
            "Could not locate AgenticDictationExtension with <init>(Context, ...) in target APK. This Gboard version may be unsupported.",
        )
        val extensionClass = context.mutableClassDefBy(found.type)
        val ctor = extensionClass.methods.first { method ->
            method.name == "<init>" &&
                method.parameterTypes.isNotEmpty() &&
                method.parameterTypes.first().toString() == CONTEXT_TYPE
        }
        return AgenticExtensionTargets(
            extensionClass = extensionClass,
            contextConstructor = ctor,
            contextParamIndex = 1, // p0 = this, p1 = Context
        )
    }

    fun resolveSessionBundleTargets(extensionClass: MutableClass): SessionBundleTargets {
        val bundleMethod = extensionClass.methods.singleOrNull { method ->
            method.returnType == BUNDLE_TYPE &&
                method.containsString("user_preferences") &&
                method.containsString("{CUSTOM_INSTRUCTION}")
        } ?: throw PatchException(
            "Could not uniquely locate AgenticDictationExtension Bundle builder containing " +
                "'user_preferences' and '{CUSTOM_INSTRUCTION}' on ${extensionClass.type}",
        )

        val impl = bundleMethod.implementation
            ?: throw PatchException("Session Bundle builder ${bundleMethod.name} has no body")
        val insns = impl.instructions.toList()

        val contextField = insns.firstNotNullOfOrNull { insn ->
            val ref = (insn as? ReferenceInstruction)?.reference as? FieldReference
            if (insn.opcode == Opcode.IGET_OBJECT &&
                ref?.definingClass == extensionClass.type &&
                ref.type == CONTEXT_TYPE
            ) {
                ref.name
            } else {
                null
            }
        } ?: extensionClass.instanceFields.firstOrNull { it.type == CONTEXT_TYPE }?.name
            ?: throw PatchException("Could not resolve Context field on ${extensionClass.type}")

        val editorInfoField = insns.firstNotNullOfOrNull { insn ->
            val ref = (insn as? ReferenceInstruction)?.reference as? FieldReference
            if (insn.opcode == Opcode.IGET_OBJECT &&
                ref?.definingClass == extensionClass.type &&
                ref.type == EDITOR_INFO_TYPE
            ) {
                ref.name
            } else {
                null
            }
        } ?: extensionClass.instanceFields.firstOrNull { it.type == EDITOR_INFO_TYPE }?.name
            ?: throw PatchException("Could not resolve EditorInfo field on ${extensionClass.type}")

        val returns = insns.mapIndexedNotNull { idx, insn ->
            if (insn.opcode == Opcode.RETURN_OBJECT) {
                idx to (insn as OneRegisterInstruction).registerA
            } else {
                null
            }
        }
        if (returns.isEmpty()) {
            throw PatchException("Session Bundle builder ${bundleMethod.name} has no return-object")
        }
        val paramWords = bundleMethod.parameterTypes.sumOf {
            if (it.toString() == "J" || it.toString() == "D") 2 else 1
        }
        val thisReg = impl.registerCount - 1 - paramWords
        if (thisReg > 15 || returns.any { (_, reg) -> reg > 15 }) {
            throw PatchException(
                "Session Bundle builder registers exceed 4-bit invoke range: this=v$thisReg, returns=$returns",
            )
        }
        return SessionBundleTargets(
            bundleMethod = bundleMethod,
            contextField = contextField,
            editorInfoField = editorInfoField,
            returnIndicesAndRegisters = returns,
        )
    }

    fun resolveAppendSpacingTargets(
        context: BytecodePatchContext,
        extensionClass: MutableClass,
    ): AppendSpacingTargets {
        data class Candidate(
            val method: MutableMethod,
            val callIndex: Int,
            val ref: MethodReference,
        )
        val candidates = mutableListOf<Candidate>()
        for (method in extensionClass.methods) {
            val insns = method.implementation?.instructions ?: continue
            insns.forEachIndexed { idx, insn ->
                if (insn.opcode != Opcode.INVOKE_INTERFACE && insn.opcode != Opcode.INVOKE_INTERFACE_RANGE) {
                    return@forEachIndexed
                }
                val ref = (insn as? ReferenceInstruction)?.reference as? MethodReference
                    ?: return@forEachIndexed
                if (ref.parameterTypes.map { it.toString() } == listOf("I", "I", CHAR_SEQUENCE_TYPE) &&
                    ref.returnType == "Z"
                ) {
                    candidates.add(Candidate(method, idx, ref))
                }
            }
        }
        val hit = candidates.singleOrNull() ?: throw PatchException(
            "Expected exactly 1 Rambler direct-append commit call (IILjava/lang/CharSequence;)Z " +
                "in ${extensionClass.type}, found ${candidates.size}",
        )

        val pcnType = hit.ref.definingClass
        val pcnClass = context.classDefByOrNull(pcnType) ?: throw PatchException(
            "Could not resolve input connection interface $pcnType",
        )

        // Find (III)L<pdx>; on pcn where <pdx> has two ()CharSequence methods calling subSequence.
        var resolvedSurroundingMethod: String? = null
        var resolvedPdxType: String? = null
        var resolvedBefore: String? = null
        var resolvedAfter: String? = null

        for (method in pcnClass.methods) {
            if (method.parameterTypes.map { it.toString() } != listOf("I", "I", "I")) continue
            val retType = method.returnType
            if (!retType.startsWith("L")) continue
            val pdxClass = context.classDefByOrNull(retType) ?: continue
            val pair = resolveSurroundingTextBeforeAfter(pdxClass)
            if (pair != null) {
                resolvedSurroundingMethod = method.name
                resolvedPdxType = retType
                resolvedBefore = pair.first
                resolvedAfter = pair.second
                break
            }
        }

        if (resolvedSurroundingMethod == null || resolvedPdxType == null ||
            resolvedBefore == null || resolvedAfter == null
        ) {
            throw PatchException(
                "Could not dynamically resolve surrounding-text (III) and before/after CharSequence methods from $pcnType",
            )
        }

        val callInstruction = hit.method.implementation!!.instructions[hit.callIndex]
        val (pcnReg, textReg) = when (callInstruction.opcode) {
            Opcode.INVOKE_INTERFACE -> {
                val five = callInstruction as FiveRegisterInstruction
                five.registerC to five.registerF
            }
            Opcode.INVOKE_INTERFACE_RANGE -> {
                val range = callInstruction as RegisterRangeInstruction
                range.startRegister to (range.startRegister + 3)
            }
            else -> throw PatchException("Unexpected append commit opcode ${callInstruction.opcode}")
        }
        if (pcnReg > 15 || textReg > 15) {
            throw PatchException(
                "Append commit registers exceed 4-bit invoke range: pcn=v$pcnReg, text=v$textReg",
            )
        }

        return AppendSpacingTargets(
            extensionClass = extensionClass,
            targetMethod = hit.method,
            callIndex = hit.callIndex,
            pcnRegister = pcnReg,
            textRegister = textReg,
            pcnType = pcnType,
            commitMethodName = hit.ref.name,
            surroundingMethodName = resolvedSurroundingMethod,
            pdxType = resolvedPdxType,
            beforeCursorMethodName = resolvedBefore,
            afterCursorMethodName = resolvedAfter,
        )
    }

    fun resolveActivateHookTargets(extensionClass: MutableClass): ActivateHookTargets {
        val activateMethod = extensionClass.methods.singleOrNull { method ->
            method.parameterTypes.map { it.toString() } == listOf(EDITOR_INFO_TYPE) &&
                method.returnType == "V" &&
                method.containsString("onActivateInternal")
        } ?: throw PatchException(
            "Could not uniquely locate onActivateInternal(EditorInfo)V on ${extensionClass.type}",
        )
        val impl = activateMethod.implementation
            ?: throw PatchException("onActivateInternal ${activateMethod.name} has no body")
        if (impl.registerCount < 2) {
            throw PatchException(
                "onActivateInternal ${activateMethod.name} has unexpected register count ${impl.registerCount}",
            )
        }
        val contextField = extensionClass.instanceFields
            .firstOrNull { it.type == CONTEXT_TYPE }
            ?.name
            ?: "b"
        return ActivateHookTargets(
            activateMethod = activateMethod,
            contextField = contextField,
        )
    }

    fun resolveCommitPipelineTargets(
        context: BytecodePatchContext,
        spacing: AppendSpacingTargets,
    ): CommitPipelineTargets {
        val insns = spacing.targetMethod.implementation?.instructions?.toList()
            ?: throw PatchException("Commit target method ${spacing.targetMethod.name} has no body")

        // Walk backward from the direct-append call (spacing.callIndex) to the `if-eqz` branch
        // that separates direct-append from diff-edit, then find the `beginBatchEdit()V` call
        // on `pcn` right before that branch. Inserting at `beginBatchIndex + 1` transforms
        // `vText` for BOTH direct-append and diff-edit paths while keeping incoming jump labels
        // pointing at `beginBatchEdit`.
        val branchIdx = ((spacing.callIndex - 1) downTo maxOf(0, spacing.callIndex - 16))
            .firstOrNull { idx -> insns[idx].opcode == Opcode.IF_EQZ }
            ?: throw PatchException(
                "Could not locate direct-append branch before callIndex=${spacing.callIndex} in " +
                    "${spacing.extensionClass.type}->${spacing.targetMethod.name}",
            )

        val beginBatchIdx = ((branchIdx - 1) downTo maxOf(0, branchIdx - 16))
            .firstOrNull { idx ->
                val insn = insns[idx]
                if (insn.opcode != Opcode.INVOKE_INTERFACE && insn.opcode != Opcode.INVOKE_INTERFACE_RANGE) {
                    return@firstOrNull false
                }
                val ref = (insn as? ReferenceInstruction)?.reference as? MethodReference
                    ?: return@firstOrNull false
                if (ref.definingClass != spacing.pcnType ||
                    ref.parameterTypes.isNotEmpty() ||
                    ref.returnType != "V"
                ) {
                    return@firstOrNull false
                }
                val recvReg = when (insn) {
                    is FiveRegisterInstruction -> insn.registerC
                    is RegisterRangeInstruction -> insn.startRegister
                    else -> -1
                }
                recvReg == spacing.pcnRegister
            } ?: throw PatchException(
            "Could not locate beginBatchEdit()V on ${spacing.pcnType} before branchIdx=$branchIdx in " +
                "${spacing.extensionClass.type}->${spacing.targetMethod.name}",
        )

        // The interface has several ()V methods (finish composing, begin/end batch,
        // delete selection, etc). Their signatures alone cannot identify endBatchEdit.
        // Resolve the tiny native delegates to InputConnectionWrapper's trace names.
        val (beginBatchName, endBatchName) = resolveNativeBatchMethods(context, spacing.pcnType)
        val beginRef = (insns[beginBatchIdx] as ReferenceInstruction).reference as MethodReference
        check(beginRef.name == beginBatchName) {
            "Commit pipeline did not resolve the actual beginBatchEdit method"
        }

        val pcnClass = context.classDefByOrNull(spacing.pcnType) ?: throw PatchException(
            "Could not resolve input connection interface ${spacing.pcnType}",
        )
        val getEditorInfoMethod = pcnClass.methods.singleOrNull { method ->
            method.parameterTypes.isEmpty() && method.returnType == EDITOR_INFO_TYPE
        }?.name ?: throw PatchException(
            "Could not resolve ()EditorInfo method on ${spacing.pcnType}",
        )

        var performActionMethod: String? = null
        context.classDefForEach { cls ->
            if (performActionMethod != null) return@classDefForEach
            if (!cls.interfaces.contains(spacing.pcnType)) return@classDefForEach
            val found = cls.methods.firstOrNull { method ->
                method.parameterTypes.map { it.toString() } == listOf("I") &&
                    method.returnType == "V" &&
                    method.containsString("InputConnectionWrapper.performEditorAction")
            }
            if (found != null) {
                performActionMethod = found.name
            }
        }
        val resolvedPerformAction = performActionMethod ?: throw PatchException(
            "Could not resolve performEditorAction(I)V implementation of ${spacing.pcnType}",
        )

        return CommitPipelineTargets(
            targetMethod = spacing.targetMethod,
            insertIndex = beginBatchIdx + 1,
            pcnRegister = spacing.pcnRegister,
            textRegister = spacing.textRegister,
            pcnGetEditorInfoMethod = getEditorInfoMethod,
            pcnPerformActionMethod = resolvedPerformAction,
            endBatchMethodName = endBatchName,
        )
    }

    private fun resolveNativeBatchMethods(
        context: BytecodePatchContext,
        connectionType: String,
    ): Pair<String, String> {
        val begin = mutableSetOf<String>()
        val end = mutableSetOf<String>()
        context.classDefForEach { cls ->
            if (!cls.interfaces.contains(connectionType)) return@classDefForEach
            for (method in cls.methods) {
                if (method.parameterTypes.isNotEmpty() || method.returnType != "V") continue
                // Do not mistake a composite operation such as hideTextViewHandles for
                // a batch method: the actual interface implementation is a single delegate.
                val calls = method.implementation?.instructions?.mapNotNull { instruction ->
                    (instruction as? ReferenceInstruction)?.reference as? MethodReference
                }?.toList() ?: continue
                val ref = calls.singleOrNull() ?: continue
                if (ref.returnType != "V") continue
                val callee = context.classDefByOrNull(ref.definingClass)?.methods?.singleOrNull {
                    it.name == ref.name && it.returnType == ref.returnType &&
                        it.parameterTypes.map { p -> p.toString() } == ref.parameterTypes.map { p -> p.toString() }
                } ?: continue
                if (callee.containsString("InputConnectionWrapper.beginBatchEdit")) begin += method.name
                if (callee.containsString("InputConnectionWrapper.endBatchEdit")) end += method.name
            }
        }
        val beginName = begin.singleOrNull()
            ?: throw PatchException("Could not uniquely resolve native beginBatchEdit on $connectionType")
        val endName = end.singleOrNull()
            ?: throw PatchException("Could not uniquely resolve native endBatchEdit on $connectionType")
        check(beginName != endName) { "Native batch entry and exit must be distinct" }
        return beginName to endName
    }

    fun resolveVoiceLifecycleTargets(extensionClass: MutableClass): VoiceLifecycleTargets {
        val onVoiceStart = extensionClass.methods.firstOrNull { method ->
            method.returnType == "V" &&
                method.containsString("onVoiceStart")
        } ?: throw PatchException(
            "Could not locate a void onVoiceStart method on ${extensionClass.type}",
        )
        val onListeningStop = extensionClass.methods.firstOrNull { method ->
            method.returnType == "V" &&
                method.containsString("onListeningStop")
        } ?: throw PatchException(
            "Could not locate a void onListeningStop method on ${extensionClass.type}",
        )
        val onVoiceStop = extensionClass.methods.firstOrNull { method ->
            method.returnType == "V" &&
                method.containsString("onVoiceStop")
        } ?: throw PatchException(
            "Could not locate a void onVoiceStop method on ${extensionClass.type}",
        )
        val onVoiceError = extensionClass.methods.firstOrNull { method ->
            method.returnType == "V" &&
                method.containsString("onVoiceError")
        } ?: throw PatchException(
            "Could not locate a void onVoiceError method on ${extensionClass.type}",
        )
        val abortVoiceSession = extensionClass.methods.firstOrNull { method ->
            method.returnType == "V" &&
                method.containsString("abortVoiceSession")
        } ?: throw PatchException(
            "Could not locate a void abortVoiceSession method on ${extensionClass.type}",
        )
        val onVoiceText = extensionClass.methods.filter { method ->
            method.returnType == "V" && method.parameterTypes.size == 3 &&
                method.containsString("onVoiceText")
        }.singleOrNull()
        val onDeactivate = extensionClass.methods.filter { method ->
            method.returnType == "V" && method.parameterTypes.isEmpty() &&
                method.containsString("onDeactivate")
        }.singleOrNull()
        val cacheRead = extensionClass.methods.filter { method ->
            method.returnType == "[B" && method.parameterTypes.map { it.toString() } == listOf("Z")
        }.singleOrNull()
        val consumeEvent = extensionClass.methods.firstOrNull { method ->
            method.returnType == "Z" &&
                method.parameterTypes.size == 1 &&
                method.implementation?.instructions?.any { insn ->
                    insn.literalIntValue() == -10066
                } == true
        }
        return VoiceLifecycleTargets(
            onDeactivateMethod = onDeactivate,
            cacheReadMethod = cacheRead,
            onVoiceTextMethod = onVoiceText,
            onVoiceStartMethod = onVoiceStart,
            onListeningStopMethod = onListeningStop,
            onVoiceStopMethod = onVoiceStop,
            onVoiceErrorMethod = onVoiceError,
            abortVoiceSessionMethod = abortVoiceSession,
            consumeEventMethod = consumeEvent,
        )
    }

    fun resolveRecoveryTargets(
        context: BytecodePatchContext,
        extensionClass: MutableClass,
        pcnType: String,
    ): RecoveryRuntimeTargets {
        // 1. Structurally locate AudioCache (2 ByteArrayOutputStream fields + clear()V + reset(Z)V).
        var audioCacheType: String? = null
        context.classDefForEach { cls ->
            if (audioCacheType != null) return@classDefForEach
            val baosFields = cls.instanceFields.count { it.type == "Ljava/io/ByteArrayOutputStream;" }
            if (baosFields != 2) return@classDefForEach
            val hasClear = cls.methods.any { m ->
                m.returnType == "V" && m.parameterTypes.isEmpty() &&
                    (m.accessFlags and AccessFlags.SYNCHRONIZED.value) != 0
            }
            val hasReset = cls.methods.any { m ->
                m.returnType == "V" && m.parameterTypes.map { it.toString() } == listOf("Z") &&
                    (m.accessFlags and AccessFlags.SYNCHRONIZED.value) != 0
            }
            if (hasClear && hasReset) {
                audioCacheType = cls.type
            }
        }
        if (audioCacheType == null && context.classDefByOrNull("Lslz;") != null) {
            audioCacheType = "Lslz;"
        }

        // 2. Structurally locate batch recognizer runnable: 18.8.3 fit.a passes a Bundle through an erased Object parameter.
        var batchRunnableDef: ClassDef? = null
        var fjhType: String? = null
        var fkzType: String? = null
        context.classDefForEach { cls ->
            if (batchRunnableDef != null) return@classDefForEach
            if (!cls.interfaces.contains("Ljava/lang/Runnable;")) return@classDefForEach
            for (m in cls.methods) {
                if (m.name != "<init>") continue
                val params = m.parameterTypes.map { it.toString() }
                if (params.size == 6 &&
                    params[0].startsWith("L") &&
                    params[1] == "[B" &&
                    params[2] == "[B" &&
                    (params[3] == BUNDLE_TYPE || params[3] == "Ljava/lang/Object;") &&
                    extensionClass.instanceFields.any { it.type == params[0] } &&
                    params[4].startsWith("L") &&
                    params[5] == "I"
                ) {
                    batchRunnableDef = cls
                    fjhType = params[0]
                    fkzType = params[4]
                    break
                }
            }
        }

        val fjhFieldOnExt = fjhType?.let { target ->
            extensionClass.instanceFields.firstOrNull { it.type == target }?.name
        } ?: "g"

        var executorFieldOnFjh = "d"
        val fjhDef = fjhType?.let { context.classDefByOrNull(it) }
        if (fjhDef != null) {
            executorFieldOnFjh = fjhDef.instanceFields.firstOrNull { field ->
                field.type == "Ljava/util/concurrent/Executor;" ||
                    field.type == "Ljava/util/concurrent/ExecutorService;" ||
                    context.classDefByOrNull(field.type)?.interfaces?.contains("Ljava/util/concurrent/Executor;") == true
            }?.name ?: "d"
        }

        var noOpListenerClass = ""
        val listenerIface = fkzType
        if (listenerIface != null) {
            context.classDefForEach { cls ->
                if (noOpListenerClass.isNotEmpty()) return@classDefForEach
                if (!cls.interfaces.contains(listenerIface)) return@classDefForEach
                val hasNoArgCtor = cls.methods.any { m ->
                    m.name == "<init>" && m.parameterTypes.isEmpty()
                }
                if (hasNoArgCtor && cls.instanceFields.none()) {
                    noOpListenerClass = descriptorToJavaName(cls.type)
                }
            }
        }

        // 3. Structurally locate surrounding-text provider ()L<pcn>; invoked from batchRunnable.run().
        val surroundingProviders = mutableListOf<MutableMethod>()
        val runMethod = batchRunnableDef?.methods?.firstOrNull { it.name == "run" && it.parameterTypes.isEmpty() }
        if (runMethod != null) {
            val invokedOwners = mutableSetOf<Pair<String, String>>()
            runMethod.implementation?.instructions?.forEach { insn ->
                val ref = (insn as? ReferenceInstruction)?.reference as? MethodReference ?: return@forEach
                if (ref.parameterTypes.isEmpty() && ref.returnType == pcnType) {
                    invokedOwners.add(ref.definingClass to ref.name)
                }
            }
            for ((ownerType, methodName) in invokedOwners) {
                val ownerDef = context.classDefByOrNull(ownerType) ?: continue
                if ((ownerDef.accessFlags and AccessFlags.INTERFACE.value) == 0) {
                    val mc = context.mutableClassDefBy(ownerType)
                    mc.methods.firstOrNull {
                        it.name == methodName && it.parameterTypes.isEmpty() && it.returnType == pcnType &&
                            it.implementation != null
                    }?.let { surroundingProviders.add(it) }
                } else {
                    context.classDefForEach { implCls ->
                        if (implCls.interfaces.contains(ownerType)) {
                            val mc = context.mutableClassDefBy(implCls.type)
                            mc.methods.firstOrNull {
                                it.name == methodName && it.parameterTypes.isEmpty() && it.returnType == pcnType &&
                                    it.implementation != null
                            }?.let { surroundingProviders.add(it) }
                        }
                    }
                }
            }
        }

        return RecoveryRuntimeTargets(
            audioCacheClassType = audioCacheType,
            fjhFieldOnExt = fjhFieldOnExt,
            executorFieldOnFjh = executorFieldOnFjh,
            batchRunnableClass = batchRunnableDef?.let { descriptorToJavaName(it.type) } ?: "",
            noOpListenerClass = noOpListenerClass,
            surroundingProviderMethods = surroundingProviders,
        )
    }

    private fun resolveSurroundingTextBeforeAfter(pdxClass: ClassDef): Pair<String, String>? {
        var beforeMethod: String? = null
        var afterMethod: String? = null
        for (method in pdxClass.methods) {
            if (method.parameterTypes.isNotEmpty() || method.returnType != CHAR_SEQUENCE_TYPE) continue
            val insns = method.implementation?.instructions?.toList() ?: continue
            val callsSubSequence = insns.any { insn ->
                val ref = (insn as? ReferenceInstruction)?.reference as? MethodReference
                ref?.definingClass == CHAR_SEQUENCE_TYPE && ref.name == "subSequence"
            }
            if (!callsSubSequence) continue
            val callsLength = insns.any { insn ->
                val ref = (insn as? ReferenceInstruction)?.reference as? MethodReference
                ref?.definingClass == CHAR_SEQUENCE_TYPE && ref.name == "length"
            }
            val passesZeroStart = insns.any { insn ->
                insn is NarrowLiteralInstruction && insn.narrowLiteral == 0
            }
            if (callsLength) {
                afterMethod = method.name
            } else if (passesZeroStart) {
                beforeMethod = method.name
            }
        }
        return if (beforeMethod != null && afterMethod != null) {
            beforeMethod to afterMethod
        } else {
            null
        }
    }

    fun resolveMuseStatsTargets(
        context: BytecodePatchContext,
        agenticCtor: Method,
    ): MuseStatsTargets {
        // 1. ModuleManager load method from AgenticDictationExtension.<init>
        val moduleLoadMethod = agenticCtor.implementation?.instructions
            ?.mapNotNull { insn ->
                val ref = (insn as? ReferenceInstruction)?.reference as? MethodReference
                    ?: return@mapNotNull null
                if (ref.definingClass == MODULE_MANAGER_TYPE &&
                    ref.parameterTypes.map { it.toString() } == listOf("Ljava/lang/Class;") &&
                    ref.returnType.startsWith("L")
                ) {
                    ref.name
                } else {
                    null
                }
            }
            ?.firstOrNull()
            ?: throw PatchException("Could not resolve ModuleManager module-load method from AgenticDictationExtension.<init>")

        // 2. Locate UserFeatureCache interface (see / akof) and its feature enum (sdo / aknd)
        //    directly from the unobfuscated UserFeatureCache class (works even when R8 renames enum constants!).
        val ufcImplDef = context.classDefByOrNull(USER_FEATURE_CACHE_TYPE) ?: throw PatchException(
            "Could not locate $USER_FEATURE_CACHE_TYPE",
        )
        var ufcInterfaceDef: ClassDef? = null
        var ufcEnumDef: ClassDef? = null
        var ufcReadMethod: String? = null
        for (ifaceType in ufcImplDef.interfaces) {
            val iface = context.classDefByOrNull(ifaceType) ?: continue
            val readM = iface.methods.firstOrNull { m ->
                val params = m.parameterTypes.map { it.toString() }
                params.size == 2 &&
                    params[1] == "Ljava/lang/Class;" &&
                    params[0].startsWith("L") &&
                    m.returnType.startsWith("L") &&
                    context.classDefByOrNull(params[0])?.superclass == "Ljava/lang/Enum;"
            }
            if (readM != null) {
                ufcInterfaceDef = iface
                ufcEnumDef = context.classDefByOrNull(readM.parameterTypes[0].toString())
                ufcReadMethod = readM.name
                break
            }
        }
        val foundUfcIface = ufcInterfaceDef ?: throw PatchException(
            "Could not locate UserFeatureCache interface from $USER_FEATURE_CACHE_TYPE",
        )
        val foundUfcEnum = ufcEnumDef ?: throw PatchException(
            "Could not locate UserFeatureCache feature enum from ${foundUfcIface.type}",
        )
        val ufcEnumFromIdMethod = foundUfcEnum.methods.singleOrNull { m ->
            (m.accessFlags and AccessFlags.STATIC.value) != 0 &&
                m.parameterTypes.map { it.toString() } == listOf("I") &&
                m.returnType == foundUfcEnum.type
        }?.name ?: throw PatchException(
            "Could not locate static (I)${foundUfcEnum.type} lookup method on ${foundUfcEnum.type}",
        )
        // Identify the static enum field for feature id 23 (MUSE_STATS), even if R8 renamed it.
        val museStatsFieldName = findEnumFieldForFeatureId(foundUfcEnum, 23) ?: "MUSE_STATS"

        // 3. Find caller invoking ufcInterface update (enum, Class, fn)V with a MuseStats proto class
        //    (identified by having an instance field implementing List & RandomAccess, and an element
        //    class with String fields).
        var ufcUpdateMethod: String? = null
        var functionInterfaceType: String? = null
        var museStatsDef: ClassDef? = null
        var museWordDef: ClassDef? = null
        var protoListDef: ClassDef? = null
        var museStatsWordsField: String? = null

        context.classDefForEach { cls ->
            if (museStatsDef != null) return@classDefForEach
            for (method in cls.methods) {
                val insns = method.implementation?.instructions?.toList() ?: continue
                for (i in insns.indices) {
                    val ref = (insns[i] as? ReferenceInstruction)?.reference as? MethodReference
                        ?: continue
                    if (ref.definingClass != foundUfcIface.type || ref.returnType != "V") continue
                    val params = ref.parameterTypes.map { it.toString() }
                    if (params.size != 3 || params[0] != foundUfcEnum.type || params[1] != "Ljava/lang/Class;") continue
                    val fnType = params[2]
                    val fnDef = context.classDefByOrNull(fnType) ?: continue
                    if (!fnDef.methods.any { it.name == "apply" && it.parameterTypes.size == 1 }) continue

                    // Look back a few instructions for `const-class <candidateStats>`
                    for (back in (i - 1) downTo maxOf(0, i - 10)) {
                        if (insns[back].opcode != Opcode.CONST_CLASS) continue
                        val candType = ((insns[back] as? ReferenceInstruction)?.reference as? TypeReference)
                            ?.type ?: continue
                        val candDef = context.classDefByOrNull(candType) ?: continue
                        val listField = candDef.instanceFields.firstOrNull { field ->
                            val fDef = context.classDefByOrNull(field.type)
                            fDef != null &&
                                fDef.interfaces.contains("Ljava/util/List;") &&
                                fDef.interfaces.contains("Ljava/util/RandomAccess;")
                        } ?: continue
                        val wordType = findProtoRepeatedElementType(candDef) ?: continue
                        val wordClass = context.classDefByOrNull(wordType) ?: continue
                        if (wordClass.instanceFields.count { it.type == STRING_TYPE } < 1) continue

                        // Verify this call site specifically passes feature 23 (MUSE_STATS enum field or fromId(23)).
                        val usesMuseStats = (maxOf(0, i - 16) until i).any { k ->
                            val insnK = insns[k]
                            val r = (insnK as? ReferenceInstruction)?.reference
                            (insnK.opcode == Opcode.SGET_OBJECT &&
                                r is FieldReference &&
                                r.definingClass == foundUfcEnum.type &&
                                r.name == museStatsFieldName) ||
                                (insnK.opcode == Opcode.INVOKE_STATIC &&
                                    r is MethodReference &&
                                    r.definingClass == foundUfcEnum.type &&
                                    r.name == ufcEnumFromIdMethod &&
                                    (maxOf(0, k - 3) until k).any { p -> insns[p].literalIntValue() == 23 })
                        }
                        if (!usesMuseStats) continue

                        ufcUpdateMethod = ref.name
                        functionInterfaceType = fnType
                        museStatsDef = candDef
                        museWordDef = wordClass
                        protoListDef = context.classDefByOrNull(listField.type)
                        museStatsWordsField = listField.name
                        break
                    }
                    if (museStatsDef != null) break
                }
                if (museStatsDef != null) break
            }
        }

        val statsClass = museStatsDef ?: throw PatchException(
            "Could not locate MUSE_STATS protobuf class & update method on ${foundUfcIface.type}",
        )
        val wordClass = museWordDef!!
        val listClass = protoListDef!!

        val statsDefaultField = statsClass.staticFields.singleOrNull { it.type == statsClass.type }?.name
            ?: throw PatchException("Could not resolve default instance field on ${statsClass.type}")
        val wordDefaultField = wordClass.staticFields.singleOrNull { it.type == wordClass.type }?.name
            ?: throw PatchException("Could not resolve default instance field on ${wordClass.type}")

        // Word spelling field: first String field name listed in wordClass's protobuf descriptor array
        val wordTextField = findFirstProtoStringField(wordClass)
            ?: wordClass.instanceFields.firstOrNull { it.type == STRING_TYPE }?.name
            ?: throw PatchException("Could not resolve word String field on ${wordClass.type}")

        val protoBaseType = statsClass.superclass ?: throw PatchException("Missing proto superclass on ${statsClass.type}")
        val protoBaseDef = context.classDefByOrNull(protoBaseType) ?: throw PatchException(
            "Could not load proto base class $protoBaseType",
        )

        val protoBuilderType = findProtoBuilderType(context, statsClass, protoBaseDef) ?: throw PatchException(
            "Could not resolve protobuf Builder class from ${statsClass.type}",
        )
        val protoBuilderDef = context.classDefByOrNull(protoBuilderType) ?: throw PatchException(
            "Could not load protobuf Builder class $protoBuilderType",
        )

        val protoParseMethod = protoBaseDef.methods.singleOrNull { m ->
            (m.accessFlags and AccessFlags.STATIC.value) != 0 &&
                m.parameterTypes.map { it.toString() } == listOf(protoBaseType, "[B") &&
                m.returnType == protoBaseType
        }?.name ?: throw PatchException("Could not resolve parseFrom(proto, byte[]) on $protoBaseType")

        val protoMutableCopyMethod = protoBaseDef.methods.singleOrNull { m ->
            (m.accessFlags and AccessFlags.STATIC.value) != 0 &&
                m.parameterTypes.map { it.toString() } == listOf(listClass.type) &&
                m.returnType == listClass.type
        }?.name ?: throw PatchException("Could not resolve mutableCopy(${listClass.type}) on $protoBaseType")

        // toBuilder() is the ()Builder method on protoBaseDef that also calls mergeFrom (largest code units
        // among public final ()Builder methods: l/n = 9 units, o = 12 units in 18.5.4).
        val protoToBuilderMethod = protoBaseDef.methods
            .filter { m ->
                (m.accessFlags and AccessFlags.STATIC.value) == 0 &&
                    (m.accessFlags and AccessFlags.PUBLIC.value) != 0 &&
                    m.parameterTypes.isEmpty() &&
                    m.returnType == protoBuilderType
            }
            .maxByOrNull { it.implementation?.instructions?.sumOf { insn -> insn.codeUnits } ?: 0 }
            ?.name ?: throw PatchException("Could not resolve toBuilder() on $protoBaseType")

        val builderInstanceField = protoBuilderDef.instanceFields.singleOrNull { f ->
            f.type == protoBaseType && (f.accessFlags and AccessFlags.FINAL.value) == 0
        }?.name ?: throw PatchException("Could not resolve mutable instance field on $protoBuilderType")

        val builderCopyOnWriteMethod = protoBuilderDef.methods.singleOrNull { m ->
            (m.accessFlags and AccessFlags.PUBLIC.value) != 0 &&
                (m.accessFlags and AccessFlags.FINAL.value) != 0 &&
                m.parameterTypes.isEmpty() &&
                m.returnType == "V" &&
                m.implementation?.instructions?.firstOrNull()?.let { first ->
                    val ref = (first as? ReferenceInstruction)?.reference as? FieldReference
                    first.opcode == Opcode.IGET_OBJECT &&
                        ref?.definingClass == protoBuilderType &&
                        ref.name == builderInstanceField
                } == true &&
                m.hasInstruction { insn ->
                    val ref = (insn as? ReferenceInstruction)?.reference as? MethodReference
                    ref?.definingClass == protoBaseType && ref.parameterTypes.isEmpty() && ref.returnType == "Z"
                }
        }?.name ?: throw PatchException("Could not resolve copyOnWrite() on $protoBuilderType")

        // build(): public final ()protoBaseType method on protoBuilderDef invoked by bridge ()Laamr;
        val builderBuildMethod = protoBuilderDef.methods
            .filter { m ->
                (m.accessFlags and AccessFlags.PUBLIC.value) != 0 &&
                    (m.accessFlags and AccessFlags.FINAL.value) != 0 &&
                    m.parameterTypes.isEmpty() &&
                    m.returnType == protoBaseType
            }
            .firstOrNull { m ->
                m.hasInstruction { insn ->
                    val ref = (insn as? ReferenceInstruction)?.reference as? MethodReference
                    ref?.definingClass == protoBuilderType && ref.parameterTypes.isEmpty() && ref.returnType == protoBaseType
                }
            }?.name ?: throw PatchException("Could not resolve build() on $protoBuilderType")

        val listIsModifiableMethod = listClass.methods.singleOrNull { m ->
            m.parameterTypes.isEmpty() && m.returnType == "Z"
        }?.name ?: throw PatchException("Could not resolve isModifiable()Z on ${listClass.type}")

        return MuseStatsTargets(
            moduleLoadMethod = moduleLoadMethod,
            ufcInterfaceClass = descriptorToJavaName(foundUfcIface.type),
            ufcFeatureEnumClass = descriptorToJavaName(foundUfcEnum.type),
            ufcEnumFromIdMethod = ufcEnumFromIdMethod,
            ufcReadMethod = ufcReadMethod!!,
            ufcUpdateMethod = ufcUpdateMethod!!,
            functionInterfaceClass = descriptorToJavaName(functionInterfaceType!!),
            museStatsClass = descriptorToJavaName(statsClass.type),
            museStatsDefaultField = statsDefaultField,
            museStatsWordsField = museStatsWordsField!!,
            museWordClass = descriptorToJavaName(wordClass.type),
            museWordDefaultField = wordDefaultField,
            museWordTextField = wordTextField,
            protoBaseClass = descriptorToJavaName(protoBaseType),
            protoBuilderClass = descriptorToJavaName(protoBuilderType),
            protoListClass = descriptorToJavaName(listClass.type),
            protoParseMethod = protoParseMethod,
            protoToBuilderMethod = protoToBuilderMethod,
            protoMutableCopyMethod = protoMutableCopyMethod,
            builderCopyOnWriteMethod = builderCopyOnWriteMethod,
            builderBuildMethod = builderBuildMethod,
            builderInstanceField = builderInstanceField,
            listIsModifiableMethod = listIsModifiableMethod,
        )
    }

    fun resolvePrefsTargets(
        context: BytecodePatchContext,
        extensionClass: ClassDef,
    ): PrefsTargets {
        // Inside AgenticDictationExtension, find "pref_key_always_show_agentic_dictation_onboarding"
        // and the static (Context)L<qvt>; call right before it.
        var prefsType: String? = null
        var getInstanceName: String? = null
        for (method in extensionClass.methods) {
            val insns = method.implementation?.instructions?.toList() ?: continue
            val strIdx = insns.indices.firstOrNull { idx ->
                val ref = (insns[idx] as? ReferenceInstruction)?.reference as? StringReference
                ref?.string == "pref_key_always_show_agentic_dictation_onboarding"
            } ?: continue
            for (back in (strIdx - 1) downTo maxOf(0, strIdx - 6)) {
                val ref = (insns[back] as? ReferenceInstruction)?.reference as? MethodReference
                    ?: continue
                if (insns[back].opcode == Opcode.INVOKE_STATIC &&
                    ref.parameterTypes.map { it.toString() } == listOf(CONTEXT_TYPE) &&
                    ref.returnType == ref.definingClass
                ) {
                    prefsType = ref.definingClass
                    getInstanceName = ref.name
                    break
                }
            }
            if (prefsType != null) break
        }
        val resolvedPrefsType = prefsType ?: throw PatchException(
            "Could not locate Gboard Preferences class from AgenticDictationExtension",
        )
        val prefsDef = context.classDefByOrNull(resolvedPrefsType) ?: throw PatchException(
            "Could not load Gboard Preferences class $resolvedPrefsType",
        )
        val readStringMethod = prefsDef.virtualMethods.singleOrNull { m ->
            (m.accessFlags and AccessFlags.PUBLIC.value) != 0 &&
                m.parameterTypes.map { it.toString() } == listOf(STRING_TYPE, STRING_TYPE) &&
                m.returnType == STRING_TYPE
        }?.name ?: throw PatchException("Could not resolve readString(String, String)String on $resolvedPrefsType")

        val writeStringMethod = prefsDef.virtualMethods.singleOrNull { m ->
            (m.accessFlags and AccessFlags.PUBLIC.value) != 0 &&
                m.parameterTypes.map { it.toString() } == listOf(STRING_TYPE, STRING_TYPE) &&
                m.returnType == "V"
        }?.name ?: throw PatchException("Could not resolve writeString(String, String)V on $resolvedPrefsType")

        return PrefsTargets(
            prefsClass = descriptorToJavaName(resolvedPrefsType),
            getInstanceMethod = getInstanceName!!,
            readStringMethod = readStringMethod,
            writeStringMethod = writeStringMethod,
        )
    }

    private fun findEnumFieldForFeatureId(enumDef: ClassDef, featureId: Int): String? {
        if (enumDef.staticFields.any { it.name == "MUSE_STATS" && it.type == enumDef.type }) {
            return "MUSE_STATS"
        }
        val clinit = enumDef.methods.firstOrNull { it.name == "<clinit>" } ?: return null
        val insns = clinit.implementation?.instructions?.toList() ?: return null
        val regInts = mutableMapOf<Int, Int>()
        for (i in insns.indices) {
            val insn = insns[i]
            val lit = insn.literalIntValue()
            if (lit != null && insn is OneRegisterInstruction) {
                regInts[insn.registerA] = lit
                continue
            }
            if (insn.opcode == Opcode.INVOKE_DIRECT) {
                val ref = (insn as? ReferenceInstruction)?.reference as? MethodReference ?: continue
                if (ref.definingClass == enumDef.type &&
                    ref.name == "<init>" &&
                    ref.parameterTypes.map { it.toString() } == listOf(STRING_TYPE, "I", "I")
                ) {
                    val five = insn as? FiveRegisterInstruction ?: continue
                    val passedId = regInts[five.registerF]
                    if (passedId == featureId) {
                        for (j in (i + 1) until minOf(insns.size, i + 4)) {
                            if (insns[j].opcode == Opcode.SPUT_OBJECT) {
                                val fRef = (insns[j] as? ReferenceInstruction)?.reference as? FieldReference
                                if (fRef?.definingClass == enumDef.type && fRef.type == enumDef.type) {
                                    return fRef.name
                                }
                            }
                        }
                    }
                }
            }
        }
        return null
    }

    private fun findProtoRepeatedElementType(statsDef: ClassDef): String? {
        for (method in statsDef.methods) {
            if (method.parameterTypes.map { it.toString() } != listOf("I", OBJECT_TYPE)) continue
            val insns = method.implementation?.instructions ?: continue
            for (insn in insns) {
                if (insn.opcode == Opcode.CONST_CLASS) {
                    val type = ((insn as? ReferenceInstruction)?.reference as? TypeReference)?.type
                    if (type != null && type != statsDef.type) {
                        return type
                    }
                }
            }
        }
        return null
    }

    private fun findProtoBuilderType(
        context: BytecodePatchContext,
        statsDef: ClassDef,
        protoBaseDef: ClassDef,
    ): String? {
        val protoBaseType = protoBaseDef.type
        // Strategy 1: direct `new <Builder>(protoBase)` in statsDef.a(int, Object)
        for (method in statsDef.methods) {
            if (method.parameterTypes.map { it.toString() } != listOf("I", OBJECT_TYPE)) continue
            val insns = method.implementation?.instructions ?: continue
            for (insn in insns) {
                if (insn.opcode == Opcode.INVOKE_DIRECT) {
                    val ref = (insn as? ReferenceInstruction)?.reference as? MethodReference
                    if (ref?.name == "<init>" && ref.parameterTypes.map { it.toString() } == listOf(protoBaseType)) {
                        return ref.definingClass
                    }
                }
            }
        }
        // Strategy 2: return type of protoBase's `public final ()<Builder>` method whose class
        // holds a mutable instance field of type protoBaseType.
        return protoBaseDef.methods
            .filter { m ->
                (m.accessFlags and AccessFlags.STATIC.value) == 0 &&
                    (m.accessFlags and AccessFlags.PUBLIC.value) != 0 &&
                    m.parameterTypes.isEmpty() &&
                    m.returnType.startsWith("L") &&
                    m.returnType != protoBaseType
            }
            .map { it.returnType }
            .distinct()
            .firstOrNull { candType ->
                val candDef = context.classDefByOrNull(candType) ?: return@firstOrNull false
                candDef.instanceFields.any { f ->
                    f.type == protoBaseType && (f.accessFlags and AccessFlags.FINAL.value) == 0
                }
            }
    }

    private fun findFirstProtoStringField(wordDef: ClassDef): String? {
        val stringFields = wordDef.instanceFields.filter { it.type == STRING_TYPE }.map { it.name }.toSet()
        for (method in wordDef.methods) {
            if (method.parameterTypes.map { it.toString() } != listOf("I", OBJECT_TYPE)) continue
            val insns = method.implementation?.instructions ?: continue
            for (insn in insns) {
                val str = ((insn as? ReferenceInstruction)?.reference as? StringReference)?.string
                if (str != null && str in stringFields) {
                    return str
                }
            }
        }
        return null
    }

    
    private fun descriptorToJavaName(descriptor: String): String {
        require(descriptor.startsWith("L") && descriptor.endsWith(";")) {
            "Expected class descriptor, got $descriptor"
        }
        return descriptor.substring(1, descriptor.length - 1).replace('/', '.')
    }

    private fun BytecodePatchContext.classDefByOrNull(type: String): ClassDef? =
        runCatching { classDefBy(type) }.getOrNull()

    private fun ClassDef.collectStrings(): Set<String> {
        val result = mutableSetOf<String>()
        for (method in methods) {
            val insns = method.implementation?.instructions ?: continue
            for (insn in insns) {
                val ref = (insn as? ReferenceInstruction)?.reference as? StringReference
                if (ref != null) result.add(ref.string)
            }
        }
        return result
    }

    private fun Method.hasInstruction(predicate: (Instruction) -> Boolean): Boolean =
        implementation?.instructions?.any(predicate) == true

    private fun Method.containsString(needle: String): Boolean = hasInstruction { insn ->
        ((insn as? ReferenceInstruction)?.reference as? StringReference)?.string == needle
    }

    private fun Method.containsFloatLiteral(bits: Int): Boolean = hasInstruction { insn ->
        insn.literalIntValue() == bits
    }

    private fun Method.referencesType(typeDescriptor: String): Boolean = hasInstruction { insn ->
        val ref = (insn as? ReferenceInstruction)?.reference
        (ref is TypeReference && ref.type == typeDescriptor) ||
            (ref is FieldReference && (ref.definingClass == typeDescriptor || ref.type == typeDescriptor)) ||
            (ref is MethodReference && ref.definingClass == typeDescriptor)
    }

    private fun Instruction.literalIntValue(): Int? =
        (this as? NarrowLiteralInstruction)?.narrowLiteral

    private fun Instruction.literalLongValue(): Long? = when (this) {
        is WideLiteralInstruction -> wideLiteral
        is NarrowLiteralInstruction -> narrowLiteral.toLong()
        else -> null
    }
}
