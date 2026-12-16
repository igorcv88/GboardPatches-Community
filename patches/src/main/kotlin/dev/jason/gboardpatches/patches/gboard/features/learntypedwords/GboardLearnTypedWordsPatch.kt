package dev.jason.gboardpatches.patches.gboard.features.learntypedwords

import dev.jason.gboardpatches.patches.gboard.shared.generated.GboardVersionBindings as Profile

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.util.smali.ExternalLabel
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import dev.jason.gboardpatches.patches.gboard.shared.gboardPatchesExtensionCarrierPatch
import dev.jason.gboardpatches.patches.gboard.shared.isMethodReference
import dev.jason.gboardpatches.patches.gboard.shared.mutableClass
import dev.jason.gboardpatches.patches.gboard.shared.runtimeabi.RuntimeCallEmitter
import dev.jason.gboardpatches.patches.gboard.shared.runtimeabi.RuntimeCallId
import dev.jason.gboardpatches.patches.shared.Constants.COMPATIBILITY_GBOARD

private const val LATIN_IME = "Lcom/google/android/apps/inputmethod/libs/latin5/LatinIme;"
private const val INPUT_SERVICE = "Lpki;"
private const val ABSTRACT_IME = "Lcom/google/android/libraries/inputmethod/ime/AbstractIme;"
private const val EDITOR_INFO = "Landroid/view/inputmethod/EditorInfo;"

/**
 * Learn Typed Words (PT-BR/EN). Hooks the native suggestion strip update and candidate tap; a word
 * is learned only after two explicit taps on its original spelling. Targets come from the 18.8.3
 * binding profile (`community_candidates`) and the stock candidate-tap handler on LatinIme, found
 * by signature. Anything missing leaves stock suggestions untouched.
 */
internal val gboardLearnTypedWordsPatch = bytecodePatch(
    description = "Learn words confirmed by tapping their original spelling twice.",
) {
    compatibleWith(COMPATIBILITY_GBOARD)
    dependsOn(gboardPatchesExtensionCarrierPatch)

    execute {
        val strip = runCatching { Profile.communityCandidates.resolve(this) }.getOrNull()
        val candidateType = Profile.communityCandidates.parameterTypes.getOrNull(1)
        val latinIme = runCatching { mutableClass(LATIN_IME) }.getOrNull()
        // 18.8.3 has two LatinIme methods (candidate, Z)V: one is the explicit-selection delegate
        // (calls AbstractIme.u(candidate, Z, Z)V), the other a different path. Pick by body, never both.
        val tapCandidates = if (candidateType == null) emptyList() else latinIme?.methods?.filter {
            it.returnType == "V" && it.parameterTypes.map(Any::toString) == listOf(candidateType, "Z") &&
                it.implementation != null
        }.orEmpty()
        val tap = tapCandidates.filter { m ->
            m.implementation!!.instructions.any { insn ->
                val ref = (insn as? ReferenceInstruction)?.reference as? MethodReference
                ref != null && ref.definingClass == ABSTRACT_IME && ref.returnType == "V" &&
                    ref.parameterTypes.map(Any::toString) == listOf(candidateType, "Z", "Z")
            }
        }.singleOrNull()
        val start = runCatching {
            mutableClass(INPUT_SERVICE).methods.single {
                it.name == "onStartInputView" &&
                    it.parameterTypes.map(Any::toString) == listOf(EDITOR_INFO, "Z")
            }
        }.getOrNull()
        val hidden = runCatching {
            mutableClass(INPUT_SERVICE).methods.single {
                it.name == "onWindowHidden" && it.parameterTypes.isEmpty()
            }
        }.getOrNull()
        val missing = buildList {
            if (strip == null) add("community_candidates strip method")
            if (candidateType == null) add("candidate type from binding")
            if (latinIme == null) add("LatinIme class")
            if (tap == null) add("candidate tap handler (${tapCandidates.size} (candidate,Z)V methods, ${tapCandidates.count { m -> m.implementation!!.instructions.any { i -> ((i as? ReferenceInstruction)?.reference as? MethodReference)?.definingClass == ABSTRACT_IME } }} call AbstractIme)")
            if (tap != null && (tap.implementation?.registerCount ?: 0) < 4) add("spare local register in tap handler")
            if (start == null) add("onStartInputView")
            if (hidden == null) add("onWindowHidden")
        }
        if (missing.isNotEmpty()) {
            println("[Learn Typed Words] WARNING: feature inactive; unresolved: ${missing.joinToString("; ")}.")
            return@execute
        }
        val tapM = tap!!
        val stripM = strip!!
        val startM = start!!
        val hiddenM = hidden!!
        println("[Learn Typed Words] targets resolved: tap=${tapM.name}${tapM.parameterTypes}, strip=${stripM.name}.")

        startM.addOnce(RuntimeCallId.LEARN_WORDS_ON_INPUT_VIEW_STARTED, "p0 .. p1")
        hiddenM.addOnce(RuntimeCallId.LEARN_WORDS_ON_WINDOW_HIDDEN, "")

        val merge = RuntimeCallId.LEARN_WORDS_MERGE_CANDIDATES
        if (stripM.implementation!!.instructions.none { it.isMethodReference(merge.encodedAbi) }) {
            stripM.addInstructions(
                0,
                RuntimeCallEmitter.invoke(merge, "p1 .. p1") + "\nmove-result-object p1",
            )
        }

        val selected = RuntimeCallId.LEARN_WORDS_ON_CANDIDATE_SELECTED
        if (tapM.implementation!!.instructions.none { it.isMethodReference(selected.encodedAbi) }) {
            // p0 = LatinIme, p1 = candidate, p2 = flag; v0 is local because registerCount > params.
            tapM.addInstructionsWithLabels(
                0,
                RuntimeCallEmitter.invoke(selected, "p1 .. p1") + """

                    move-result v0
                    if-eqz v0, :gboard_patches_learn_words_stock
                    return-void
                """.trimIndent(),
                ExternalLabel("gboard_patches_learn_words_stock", tapM.getInstruction(0)),
            )
        }
    }
}

private fun MutableMethod.addOnce(call: RuntimeCallId, registers: String) {
    if (implementation!!.instructions.none { it.isMethodReference(call.encodedAbi) }) {
        addInstructions(0, RuntimeCallEmitter.invoke(call, registers))
    }
}
