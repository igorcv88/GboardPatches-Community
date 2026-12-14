package dev.jason.gboardpatches.patches.gboard.features.editingaccesspoints

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.bytecodePatch
import dev.jason.gboardpatches.patches.gboard.shared.applyVoidExitLifecycleDelegate
import dev.jason.gboardpatches.patches.gboard.shared.findMutableMethodOrThrow
import dev.jason.gboardpatches.patches.gboard.shared.isMethodReference
import dev.jason.gboardpatches.patches.gboard.shared.runtimeabi.RuntimeCallEmitter
import dev.jason.gboardpatches.patches.gboard.shared.runtimeabi.RuntimeCallId
import dev.jason.gboardpatches.patches.shared.Constants.COMPATIBILITY_GBOARD

internal val gboardQuickToolbar1803Patch = bytecodePatch(
    description = "Toggle the native favorites row while real candidates are active.",
) {
    compatibleWith(COMPATIBILITY_GBOARD)
    dependsOn(gboardEditingAccessPointsLifecyclePatch)
    execute {
        val candidates = findMutableMethodOrThrow("Leyj;", "b", "V", listOf("Ljava/util/List;", "Lozm;", "Z"))
        val listCall = RuntimeCallId.QUICK_TOOLBAR_CANDIDATE_LIST
        val listCalls = candidates.implementation!!.instructions.count { it.isMethodReference(listCall.encodedAbi) }
        check(listCalls <= 1) { "Duplicate candidate-list observer" }
        if (listCalls == 0) candidates.addInstructions(0, RuntimeCallEmitter.invoke(listCall, "p0 .. p1"))
        else check(candidates.implementation!!.instructions.first().isMethodReference(listCall.encodedAbi)) {
            "Misplaced candidate-list observer"
        }
        findMutableMethodOrThrow("Lmyf;", "M", "V", listOf("Landroid/view/View;"))
            .addInstructions(0, RuntimeCallEmitter.invoke(RuntimeCallId.QUICK_TOOLBAR_CONTROLLER_VIEW, "p0 .. p0"))
        listOf("b" to listOf("Ljava/util/List;", "Lozm;", "Z"), "x" to emptyList())
            .forEach { (name, parameters) ->
                findMutableMethodOrThrow("Leyj;", name, "V", parameters)
                    .applyVoidExitLifecycleDelegate(RuntimeCallId.QUICK_TOOLBAR_CANDIDATES, "p0 .. p0")
            }
        listOf("z", "close").forEach { name ->
            findMutableMethodOrThrow("Leyj;", name, "V", emptyList())
                .applyVoidExitLifecycleDelegate(RuntimeCallId.QUICK_TOOLBAR_CLEARED, "p0 .. p0")
        }
        val event = findMutableMethodOrThrow("Lmyl;", "m", "Z", listOf("Lojj;"))
        val call = RuntimeCallId.QUICK_TOOLBAR_EVENT
        val instructions = event.implementation!!.instructions
        check(event.implementation!!.registerCount == 19) { "Unreviewed AP event register shape" }
        val calls = instructions.count { it.isMethodReference(call.encodedAbi) }
        check(calls <= 1) { "Duplicate contextual toolbar delegate" }
        if (calls == 0) event.addInstructions(0, """
            ${RuntimeCallEmitter.invoke(call, "p0 .. p1")}
            move-result v0
            if-eqz v0, :gboard_patches_stock_ap_event
            return v0
            :gboard_patches_stock_ap_event
            nop
        """.trimIndent())
        else check(instructions.first().isMethodReference(call.encodedAbi)) { "Misplaced AP event delegate" }
    }
}
