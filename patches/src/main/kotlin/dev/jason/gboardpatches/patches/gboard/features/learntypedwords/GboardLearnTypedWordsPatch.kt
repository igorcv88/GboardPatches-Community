package dev.jason.gboardpatches.patches.gboard.features.learntypedwords

import dev.jason.gboardpatches.patches.gboard.shared.generated.GboardVersionBindings as Profile

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.util.smali.ExternalLabel
import dev.jason.gboardpatches.patches.gboard.shared.gboardPatchesExtensionCarrierPatch
import dev.jason.gboardpatches.patches.gboard.shared.isMethodReference
import dev.jason.gboardpatches.patches.gboard.shared.mutableClass
import dev.jason.gboardpatches.patches.gboard.shared.runtimeabi.RuntimeCallEmitter
import dev.jason.gboardpatches.patches.gboard.shared.runtimeabi.RuntimeCallId
import dev.jason.gboardpatches.patches.shared.Constants.COMPATIBILITY_GBOARD

private const val LATIN_IME = "Lcom/google/android/apps/inputmethod/libs/latin5/LatinIme;"
private const val INPUT_SERVICE = "Lpki;"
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
        val tap = candidateType?.let { type ->
            runCatching { mutableClass(LATIN_IME) }.getOrNull()?.methods?.singleOrNull {
                it.returnType == "V" && it.parameterTypes.map(Any::toString) == listOf(type, "Z")
            }
        }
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
        if (strip == null || tap == null || start == null || hidden == null ||
            (tap.implementation?.registerCount ?: 0) < 4
        ) {
            println("[Learn Typed Words] WARNING: native targets not found; feature inactive.")
            return@execute
        }

        start.addOnce(RuntimeCallId.LEARN_WORDS_ON_INPUT_VIEW_STARTED, "p0 .. p1")
        hidden.addOnce(RuntimeCallId.LEARN_WORDS_ON_WINDOW_HIDDEN, "")

        val merge = RuntimeCallId.LEARN_WORDS_MERGE_CANDIDATES
        if (strip.implementation!!.instructions.none { it.isMethodReference(merge.encodedAbi) }) {
            strip.addInstructions(
                0,
                RuntimeCallEmitter.invoke(merge, "p1 .. p1") + "\nmove-result-object p1",
            )
        }

        val selected = RuntimeCallId.LEARN_WORDS_ON_CANDIDATE_SELECTED
        if (tap.implementation!!.instructions.none { it.isMethodReference(selected.encodedAbi) }) {
            // p0 = LatinIme, p1 = candidate, p2 = flag; v0 is local because registerCount > params.
            tap.addInstructionsWithLabels(
                0,
                RuntimeCallEmitter.invoke(selected, "p1 .. p1") + """

                    move-result v0
                    if-eqz v0, :gboard_patches_learn_words_stock
                    return-void
                """.trimIndent(),
                ExternalLabel("gboard_patches_learn_words_stock", tap.getInstruction(0)),
            )
        }
    }
}

private fun MutableMethod.addOnce(call: RuntimeCallId, registers: String) {
    if (implementation!!.instructions.none { it.isMethodReference(call.encodedAbi) }) {
        addInstructions(0, RuntimeCallEmitter.invoke(call, registers))
    }
}
