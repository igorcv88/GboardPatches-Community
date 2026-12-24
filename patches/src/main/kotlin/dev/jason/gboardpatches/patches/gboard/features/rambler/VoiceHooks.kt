// Adapted from GLYPHCHEMY bd812fc RamblerSharedPatches.kt
package dev.jason.gboardpatches.patches.gboard.features.rambler

import dev.jason.gboardpatches.patches.gboard.shared.runtimeabi.RuntimeCallEmitter
import dev.jason.gboardpatches.patches.gboard.shared.runtimeabi.RuntimeCallId
import dev.jason.gboardpatches.patches.gboard.shared.addHelperMethodIfMissing
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OffsetInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod.Companion.toMutable
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.builder.MutableMethodImplementation
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import dev.jason.gboardpatches.patches.gboard.features.manualincognito.GboardManualIncognitoTargets
import dev.jason.gboardpatches.patches.gboard.shared.applyVoidExitLifecycleDelegate
import dev.jason.gboardpatches.patches.gboard.shared.findMutableMethodOrThrow
import dev.jason.gboardpatches.patches.gboard.shared.mutableClass

/** Name of the extension's cached-audio reader, written to RamblerDynamicConfig (Phase 0). */
private var cacheReadName: String = "O"

internal fun installVoiceTools(context: BytecodePatchContext) = with(RamblerDynamicResolver) {
    val agentic = resolveAgenticExtension(context)
    val ext = agentic.extensionClass
    val ms = resolveMuseStatsTargets(context, agentic.contextConstructor)
    val prefs = resolvePrefsTargets(context, ext)
    val bundle = resolveSessionBundleTargets(ext)
    val activate = resolveActivateHookTargets(ext)
    val spacing = resolveAppendSpacingTargets(context, ext)
    val pipeline = resolveCommitPipelineTargets(context, spacing)
    val recovery = resolveRecoveryTargets(context, ext, spacing.pcnType)
    wrapAppend(spacing)
    wrapDiffCommit(spacing)
    val lifecycle = resolveVoiceLifecycleTargets(ext)
    installCommitPipelineHook(pipeline)
    installVoiceLifecycleStatsHooks(lifecycle)
    installRecoveryHooks(recovery)
    installExtensionActivateHook(activate)
    installEditorLifecycleHook(context, recovery.audioCacheClassType)
    installPerAppCustomInstructionHook(bundle)
    val configClass = context.mutableClassDefBy("Ldev/jason/gboardpatches/extension/rambler/RamblerDynamicConfig;")
    configClass.methods.removeAll { it.name == "<clinit>" }
    val clinit = ImmutableMethod(
        configClass.type,
        "<clinit>",
        emptyList(),
        "V",
        AccessFlags.STATIC.value or AccessFlags.CONSTRUCTOR.value,
        emptySet(),
        emptySet(),
        MutableMethodImplementation(2),
    ).toMutable()

    val sb = StringBuilder()

    fun putBool(fieldName: String, value: Boolean) {
        sb.appendLine("const/4 v0, ${if (value) "0x1" else "0x0"}")
        sb.appendLine("sput-boolean v0, ${configClass.type}->$fieldName:Z")
    }

    fun putStr(fieldName: String, value: String) {
        val escaped = value.replace("\\", "\\\\").replace("\"", "\\\"")
        sb.appendLine("const-string v0, \"$escaped\"")
        sb.appendLine("sput-object v0, ${configClass.type}->$fieldName:Ljava/lang/String;")
    }
    putBool("FEATURE_CUSTOM_INSTRUCTIONS", true)
    putBool("FEATURE_PRODUCTIVITY_TOOLS", true)
    putStr("AGENTIC_CONTEXT_FIELD", bundle.contextField)
    putStr("MODULE_LOAD_METHOD", ms.moduleLoadMethod)
    putStr("UFC_INTERFACE_CLASS", ms.ufcInterfaceClass)
    putStr("UFC_FEATURE_ENUM_CLASS", ms.ufcFeatureEnumClass)
    putStr("UFC_ENUM_FROM_ID_METHOD", ms.ufcEnumFromIdMethod)
    putStr("UFC_READ_METHOD", ms.ufcReadMethod)
    putStr("UFC_UPDATE_METHOD", ms.ufcUpdateMethod)
    putStr("FUNCTION_INTERFACE_CLASS", ms.functionInterfaceClass)
    putStr("MUSE_STATS_CLASS", ms.museStatsClass)
    putStr("MUSE_STATS_DEFAULT_FIELD", ms.museStatsDefaultField)
    putStr("MUSE_STATS_WORDS_FIELD", ms.museStatsWordsField)
    putStr("MUSE_WORD_CLASS", ms.museWordClass)
    putStr("MUSE_WORD_DEFAULT_FIELD", ms.museWordDefaultField)
    putStr("MUSE_WORD_TEXT_FIELD", ms.museWordTextField)
    putStr("PROTO_BASE_CLASS", ms.protoBaseClass)
    putStr("PROTO_BUILDER_CLASS", ms.protoBuilderClass)
    putStr("PROTO_LIST_CLASS", ms.protoListClass)
    putStr("PROTO_PARSE_METHOD", ms.protoParseMethod)
    putStr("PROTO_TO_BUILDER_METHOD", ms.protoToBuilderMethod)
    putStr("PROTO_MUTABLE_COPY_METHOD", ms.protoMutableCopyMethod)
    putStr("BUILDER_COPY_ON_WRITE_METHOD", ms.builderCopyOnWriteMethod)
    putStr("BUILDER_BUILD_METHOD", ms.builderBuildMethod)
    putStr("BUILDER_INSTANCE_FIELD", ms.builderInstanceField)
    putStr("LIST_IS_MODIFIABLE_METHOD", ms.listIsModifiableMethod)
    putStr("PREFS_CLASS", prefs.prefsClass)
    putStr("PREFS_GET_INSTANCE_METHOD", prefs.getInstanceMethod)
    putStr("PREFS_READ_STRING_METHOD", prefs.readStringMethod)
    putStr("PREFS_WRITE_STRING_METHOD", prefs.writeStringMethod)
    putStr("AGENTIC_EDITOR_INFO_FIELD", bundle.editorInfoField)
    putStr("PCN_GET_EDITOR_INFO_METHOD", pipeline.pcnGetEditorInfoMethod)
    putStr("PCN_PERFORM_ACTION_METHOD", pipeline.pcnPerformActionMethod)
    putStr("CACHE_READ_METHOD", cacheReadName)
    putStr("AGENTIC_FJH_FIELD", recovery.fjhFieldOnExt)
    putStr("FJH_EXECUTOR_FIELD", recovery.executorFieldOnFjh)
    putStr("BATCH_RECOGNIZER_RUNNABLE_CLASS", recovery.batchRunnableClass)
    putStr("BATCH_LISTENER_NOOP_CLASS", recovery.noOpListenerClass)
    putStr("BUILD_VERSION", dev.jason.gboardpatches.patches.shared.Constants.GBOARD_PATCH_VERSION)
    putStr("PCN_INTERFACE_CLASS", spacing.pcnType.removePrefix("L").removeSuffix(";").replace('/', '.'))
    sb.appendLine("return-void")
    clinit.addInstructions(0, sb.toString().trimIndent())
    configClass.methods.add(clinit)
    Unit
}

internal fun installExtensionActivateHook(targets: ActivateHookTargets) {
    // Use invoke-static/range so methods with >16 registers (e.g. fhv.I / kov.L) verify cleanly.
    targets.activateMethod.addInstructions(
        0,
        "${RuntimeCallEmitter.invoke(RuntimeCallId.RAMBLER_ON_EXTENSION_ACTIVATE, "p0 .. p1")}",
    )
}

/**
 * Live editor identity: the AgenticDictationExtension's onActivateInternal(EditorInfo) does not
 * re-run on app switches while the extension stays active. Reuse the reviewed 18.8.3
 * InputMethodService onStartInputView target (Clipboard search, Manual incognito) so the runtime
 * can read getCurrentInputEditorInfo() for each dictation.
 */
internal fun installEditorLifecycleHook(context: BytecodePatchContext, audioCacheType: String?) {
    context.findMutableMethodOrThrow(GboardManualIncognitoTargets.onStartInputView)
        .applyVoidExitLifecycleDelegate(RuntimeCallId.RAMBLER_ON_INPUT_VIEW_STARTED, "p0 .. p0")
    // Direct ABI hooks on native AudioCache (structurally resolved, Lslz; in 18.8.3) for zero-copy
    // exact stream sizes and synchronous buffer extraction right before clear().
    val targetCacheType = audioCacheType ?: "Lslz;"
    runCatching {
        val audioCache = context.mutableClass(targetCacheType)
        val resetMethod = audioCache.methods.firstOrNull {
            it.returnType == "V" && it.parameterTypes.map { p -> p.toString() } == listOf("Z") &&
                it.implementation != null
        }
        val clearMethod = audioCache.methods.firstOrNull {
            it.returnType == "V" && it.parameterTypes.isEmpty() &&
                (it.accessFlags and AccessFlags.SYNCHRONIZED.value) != 0 &&
                it.implementation != null
        } ?: audioCache.methods.firstOrNull {
            it.name == "c" && it.returnType == "V" && it.parameterTypes.isEmpty() &&
                it.implementation != null
        }
        resetMethod?.addInstructions(
            0,
            RuntimeCallEmitter.invoke(RuntimeCallId.RAMBLER_CACHE_PROBE_RESET, "p0, p1"),
        ) ?: println("[Rambler] WARNING: $targetCacheType reset(Z)V not found.")
        clearMethod?.addInstructions(
            0,
            RuntimeCallEmitter.invoke(RuntimeCallId.RAMBLER_CACHE_PROBE_CLEAR, "p0 .. p0"),
        ) ?: println("[Rambler] WARNING: $targetCacheType clear()V not found.")
    }.onFailure {
        println("[Rambler] WARNING: AudioCache $targetCacheType hooks skipped: ${it.message}")
    }
}

internal fun installRecoveryHooks(targets: RecoveryRuntimeTargets) {
    for (method in targets.surroundingProviderMethods) {
        val impl = method.implementation ?: continue
        // Ensure v0 is a local register distinct from p0 (registerCount >= 2 for 0-arg instance method).
        if (impl.registerCount < 2) continue
        method.addInstructions(
            0,
            """
            ${RuntimeCallEmitter.invoke(RuntimeCallId.RAMBLER_RECOVERY_SHOULD_SUPPRESS_SURROUNDING, "")}
            move-result v0
            if-eqz v0, :community_continue_surrounding
            const/4 v0, 0x0
            return-object v0
            :community_continue_surrounding
            nop
            """.trimIndent(),
        )
    }
}

internal fun installCommitPipelineHook(targets: CommitPipelineTargets) {
    val pcnReg = targets.pcnRegister
    val textReg = targets.textRegister
    targets.targetMethod.addInstructions(
        targets.insertIndex,
        """
        ${RuntimeCallEmitter.invoke(RuntimeCallId.RAMBLER_PROCESS_COMMIT_TEXT, "v$pcnReg, v$textReg")}
        move-result-object v$textReg
        """.trimIndent(),
    )
}

internal fun installVoiceLifecycleStatsHooks(targets: VoiceLifecycleTargets) {
    targets.onVoiceStartMethod.addInstructions(
        0,
        "${RuntimeCallEmitter.invoke(RuntimeCallId.RAMBLER_ON_VOICE_START, "")}",
    )
    targets.onListeningStopMethod.addInstructions(
        0,
        "${RuntimeCallEmitter.invoke(RuntimeCallId.RAMBLER_ON_LISTENING_STOP, "")}",
    )
    // onVoiceStop is the normal end of recognition and precedes the final result: it must not
    // invalidate that result. onVoiceError can be followed by a native retry/cache delivery.
    // Only abortVoiceSession (native ABORT_COMPOSING) is an effective cancellation.
    targets.onVoiceStopMethod.addInstructions(
        0,
        "${RuntimeCallEmitter.invoke(RuntimeCallId.RAMBLER_ON_VOICE_STOP, "")}",
    )
    targets.onVoiceErrorMethod.addInstructions(
        0,
        """
        ${RuntimeCallEmitter.invoke(RuntimeCallId.RAMBLER_RECOVERY_ON_INTERCEPT_VOICE_ERROR, "p0 .. p1")}
        move-result v0
        if-eqz v0, :community_continue_voice_error
        return-void
        :community_continue_voice_error
        ${RuntimeCallEmitter.invoke(RuntimeCallId.RAMBLER_ON_VOICE_ERROR, "")}
        """.trimIndent(),
    )
    // Prologue interception at index 0 of onVoiceText (BEFORE this.ai()) for headless recovery,
    // plus Phase 0 diagnostic + late-transcript preservation when extension deactivated.
    val onVoiceText = targets.onVoiceTextMethod
    if (onVoiceText != null) {
        runCatching {
            val insns = onVoiceText.implementation!!.instructions
            val skipMsgIdx = insns.indexOfFirst { insn ->
                (insn as? ReferenceInstruction)
                    ?.reference?.toString()?.contains("Extension is not activated, skipping onVoiceText") == true
            }
            if (skipMsgIdx >= 0) {
                val retIdx = ((skipMsgIdx + 1) until insns.size).firstOrNull { idx ->
                    insns[idx].opcode == Opcode.RETURN_VOID
                }
                if (retIdx != null) {
                    onVoiceText.addInstructions(
                        retIdx,
                        RuntimeCallEmitter.invoke(RuntimeCallId.RAMBLER_ON_INACTIVE_VOICE_TEXT, "p0 .. p1"),
                    )
                }
            }
        }.onFailure {
            println("[Rambler] WARNING: late onVoiceText hook skipped: ${it.message}")
        }
        onVoiceText.addInstructions(
            0,
            """
            ${RuntimeCallEmitter.invoke(RuntimeCallId.RAMBLER_RECOVERY_ON_INTERCEPT_VOICE_TEXT, "p0 .. p1")}
            move-result v0
            if-eqz v0, :community_continue_voice_text
            return-void
            :community_continue_voice_text
            ${RuntimeCallEmitter.invoke(RuntimeCallId.RAMBLER_ON_VOICE_TEXT, "")}
            """.trimIndent(),
        )
    } else {
        println("[Rambler] WARNING: onVoiceText target not found; late-result diagnostics off.")
    }
    targets.consumeEventMethod?.addInstructions(
        0,
        RuntimeCallEmitter.invoke(RuntimeCallId.RAMBLER_RECOVERY_ON_CONSUME_KEY_EVENT, "p0 .. p1"),
    ) ?: println("[Rambler] WARNING: consumeEvent (-10066) target not found; X-cancel keycode hook off.")
    targets.abortVoiceSessionMethod.addInstructions(
        0,
        """
        ${RuntimeCallEmitter.invoke(RuntimeCallId.RAMBLER_RECOVERY_ON_BEFORE_ABORT, "p0 .. p0")}
        ${RuntimeCallEmitter.invoke(RuntimeCallId.RAMBLER_CANCEL, "")}
        """.trimIndent(),
    )
    // Phase 0 cache-size probes (before abort, deactivation, return to the editor). All three
    // need the reader's name, so they are installed together or not at all.
    val cacheRead = targets.cacheReadMethod
    val deactivate = targets.onDeactivateMethod
    if (cacheRead != null && deactivate != null) {
        cacheReadName = cacheRead.name
        targets.abortVoiceSessionMethod.addInstructions(
            0,
            RuntimeCallEmitter.invoke(RuntimeCallId.RAMBLER_CACHE_PROBE_ABORT, "p0 .. p0"),
        )
        deactivate.addInstructions(
            0,
            RuntimeCallEmitter.invoke(RuntimeCallId.RAMBLER_CACHE_PROBE_DEACTIVATE, "p0 .. p0"),
        )
    } else {
        println("[Rambler] WARNING: cache reader/onDeactivate not found; cache-size diagnostics off.")
    }
}

internal fun installPerAppCustomInstructionHook(targets: SessionBundleTargets) {
    // Replace each `return-object vX` IN PLACE so any branch targeting that return's label
    // (for example `if-eqz v4, :return_bundle` when App context is off and Default prompt is empty)
    // lands on `applyPerAppCustomInstruction(vX)` before returning, then append `return-object vX`
    // immediately after it. Iterating in reverse keeps earlier indices and index 0 stable.
    val bundleImpl = targets.bundleMethod.implementation!!
    val paramWords = targets.bundleMethod.parameterTypes.sumOf {
        if (it.toString() == "J" || it.toString() == "D") 2 else 1
    }
    val thisReg = bundleImpl.registerCount - 1 - paramWords
    val canPassKts = targets.bundleMethod.parameterTypes.size == 1 && (thisReg + 1) <= 15
    for ((retIndex, bundleReg) in targets.returnIndicesAndRegisters.asReversed()) {
        targets.bundleMethod.replaceInstruction(
            retIndex,
            "${RuntimeCallEmitter.invoke(RuntimeCallId.RAMBLER_APPLY_PER_APP_CUSTOM_INSTRUCTION, "v$bundleReg")}",
        )
        val afterBundleHook = buildString {
            if (canPassKts) {
                appendLine(
                    RuntimeCallEmitter.invoke(
                        RuntimeCallId.RAMBLER_RECOVERY_ON_SESSION_BUNDLE_BUILT,
                        "p0, p1, v$bundleReg",
                    ),
                )
            } else {
                appendLine(
                    RuntimeCallEmitter.invoke(
                        RuntimeCallId.RAMBLER_RECOVERY_ON_SESSION_BUNDLE_BUILT,
                        "p0, p0, v$bundleReg",
                    ),
                )
            }
            append("return-object v$bundleReg")
        }
        targets.bundleMethod.addInstructions(
            retIndex + 1,
            afterBundleHook,
        )
    }
    targets.bundleMethod.addInstructions(
        0,
        "${RuntimeCallEmitter.invoke(RuntimeCallId.RAMBLER_CAPTURE_SESSION_CONTEXT, "p0")}",
    )
}

private fun wrapAppend(hit: AppendSpacingTargets) {
    val insn = hit.targetMethod.implementation!!.instructions[hit.callIndex]
    val regs = when (insn) {
        is FiveRegisterInstruction -> "v${insn.registerC}, v${insn.registerD}, v${insn.registerE}, v${insn.registerF}"
        is RegisterRangeInstruction -> (0..3).joinToString(", ") { "v${insn.startRegister + it}" }
        else -> error("Unexpected Rambler commit")
    }
    val owner = hit.extensionClass
    val method = "communityVoiceCommit"
    val type = hit.pcnType
    owner.addHelperMethodIfMissing(method, listOf(type, "I", "I", "Ljava/lang/CharSequence;"), "Z",
        AccessFlags.PRIVATE.value or AccessFlags.STATIC.value, 5, """
        ${RuntimeCallEmitter.invoke(RuntimeCallId.RAMBLER_CAN_APPEND, "p0")}
        move-result v0
        if-eqz v0, :done
        invoke-interface {p0, p1, p2, p3}, $type->${hit.commitMethodName}(IILjava/lang/CharSequence;)Z
        move-result v0
        ${RuntimeCallEmitter.invoke(RuntimeCallId.RAMBLER_AFTER_APPEND, "p0, v0")}
        :done
        return v0
        """.trimIndent())
    hit.targetMethod.replaceInstruction(hit.callIndex,
        "invoke-static {$regs}, ${owner.type}->$method(${type}IILjava/lang/CharSequence;)Z")
}

/**
 * Instruments the {@code :cond_37} ({@code commitTextWithDiff}) branch of {@code Lfiu;->G}
 * so diff-based commits also pass through {@code RamblerTextPipeline.canAppend} (blocking writes
 * when editor changed/cancelled) and {@code RamblerTextPipeline.afterDiffCommit} (logging
 * {@code commit gen=} and updating stats/history when direct-append did not run).
 */
private fun wrapDiffCommit(hit: AppendSpacingTargets) {
    runCatching {
        val insns = hit.targetMethod.implementation?.instructions?.toList() ?: return
        val branchIdx = ((hit.callIndex - 1) downTo maxOf(0, hit.callIndex - 16))
            .firstOrNull { idx -> insns[idx].opcode == Opcode.IF_EQZ } ?: return
        val branchOffset = (insns[branchIdx] as? OffsetInstruction)?.codeOffset ?: return
        var codeUnit = 0
        val offsets = IntArray(insns.size)
        for (i in insns.indices) {
            offsets[i] = codeUnit
            codeUnit += insns[i].codeUnits
        }
        val targetUnit = offsets[branchIdx] + branchOffset
        val diffStartIdx = offsets.indexOfFirst { it == targetUnit }
        if (diffStartIdx <= hit.callIndex) return

        val owner = hit.extensionClass
        val pcnType = hit.pcnType
        val endBatchMethod = "communityDiffEndBatch"

        // Find endBatchEdit()V and mutating pcn calls inside [diffStartIdx, insns.size).
        val replacements = mutableListOf<Pair<Int, String>>()
        for (i in diffStartIdx until insns.size) {
            val insn = insns[i]
            if (insn.opcode != Opcode.INVOKE_INTERFACE && insn.opcode != Opcode.INVOKE_INTERFACE_RANGE) {
                continue
            }
            val ref = (insn as? ReferenceInstruction)?.reference as? MethodReference ?: continue
            if (ref.definingClass != pcnType) continue
            val params = ref.parameterTypes.map { it.toString() }
            val ret = ref.returnType
            val argCount = 1 + params.size
            val regs = when (insn) {
                is FiveRegisterInstruction -> {
                    val all = listOf(insn.registerC, insn.registerD, insn.registerE, insn.registerF, insn.registerG)
                    all.take(argCount).joinToString(", ") { "v$it" }
                }
                is RegisterRangeInstruction -> {
                    (0 until argCount).joinToString(", ") { "v${insn.startRegister + it}" }
                }
                else -> continue
            }
            val isRange = insn.opcode == Opcode.INVOKE_INTERFACE_RANGE ||
                (insn is FiveRegisterInstruction && listOf(insn.registerC, insn.registerD, insn.registerE, insn.registerF, insn.registerG).take(argCount).any { it > 15 })

            if (params.isEmpty() && ret == "V") {
                // endBatchEdit()V -> invoke original then afterDiffCommit(pcn).
                owner.addHelperMethodIfMissing(
                    endBatchMethod,
                    listOf(pcnType),
                    "V",
                    AccessFlags.PRIVATE.value or AccessFlags.STATIC.value,
                    2,
                    """
                    invoke-interface {p0}, $pcnType->${ref.name}()V
                    ${RuntimeCallEmitter.invoke(RuntimeCallId.RAMBLER_AFTER_DIFF_COMMIT, "p0")}
                    return-void
                    """.trimIndent(),
                )
                val invokeOp = if (isRange) {
                    val start = (insn as RegisterRangeInstruction).startRegister
                    "invoke-static/range {v$start .. v$start}"
                } else {
                    "invoke-static {$regs}"
                }
                replacements.add(i to "$invokeOp, ${owner.type}->$endBatchMethod($pcnType)V")
            } else if ((ret == "Z" || ret == "V") && params.size <= 4 &&
                (params.contains("Ljava/lang/CharSequence;") || params == listOf("I", "I"))
            ) {
                // Guard mutating diff-edit calls on pcn with canAppend(pcn).
                val helperName = "communityDiffGuard_${ref.name}_${params.size}_$ret"
                val paramNames = (0 until argCount).joinToString(", ") { "p$it" }
                val paramDesc = (listOf(pcnType) + params).joinToString("")
                val body = if (ret == "Z") {
                    """
                    ${RuntimeCallEmitter.invoke(RuntimeCallId.RAMBLER_CAN_APPEND, "p0")}
                    move-result v0
                    if-eqz v0, :done
                    invoke-interface {$paramNames}, $pcnType->${ref.name}(${params.joinToString("")})Z
                    move-result v0
                    :done
                    return v0
                    """.trimIndent()
                } else {
                    """
                    ${RuntimeCallEmitter.invoke(RuntimeCallId.RAMBLER_CAN_APPEND, "p0")}
                    move-result v0
                    if-eqz v0, :done
                    invoke-interface {$paramNames}, $pcnType->${ref.name}(${params.joinToString("")})V
                    :done
                    return-void
                    """.trimIndent()
                }
                owner.addHelperMethodIfMissing(
                    helperName,
                    listOf(pcnType) + params,
                    ret,
                    AccessFlags.PRIVATE.value or AccessFlags.STATIC.value,
                    argCount + 1,
                    body,
                )
                val invokeOp = if (isRange) {
                    val start = (insn as RegisterRangeInstruction).startRegister
                    val end = start + argCount - 1
                    "invoke-static/range {v$start .. v$end}"
                } else {
                    "invoke-static {$regs}"
                }
                replacements.add(i to "$invokeOp, ${owner.type}->$helperName($paramDesc)$ret")
            }
        }
        for ((idx, smali) in replacements.asReversed()) {
            hit.targetMethod.replaceInstruction(idx, smali)
        }
    }.onFailure {
        println("[Rambler] WARNING: wrapDiffCommit skipped: ${it.message}")
    }
}
