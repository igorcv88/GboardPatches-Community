package dev.jason.gboardpatches.patches.gboard.features.flowmode

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.bytecodePatch
import dev.jason.gboardpatches.patches.gboard.shared.findMutableMethodOrThrow
import dev.jason.gboardpatches.patches.gboard.shared.gboardPatchesExtensionCarrierPatch
import dev.jason.gboardpatches.patches.gboard.shared.generated.GboardVersionBindings
import dev.jason.gboardpatches.patches.gboard.shared.isMethodReference
import dev.jason.gboardpatches.patches.gboard.shared.runtimeabi.RuntimeCallEmitter
import dev.jason.gboardpatches.patches.gboard.shared.runtimeabi.RuntimeCallId
import dev.jason.gboardpatches.patches.shared.Constants.COMPATIBILITY_GBOARD

internal val gboardFlowModeKeyEventPatch = bytecodePatch(
    description = "Observe input-view tap cadence without changing key events.",
) {
    compatibleWith(COMPATIBILITY_GBOARD)
    dependsOn(gboardPatchesExtensionCarrierPatch)
    execute {
        val touch = findMutableMethodOrThrow(GboardVersionBindings.communitySearchTouch)
        val call = RuntimeCallId.FLOW_MODE_RUNTIME_OBSERVE_TOUCH
        check(touch.implementation!!.registerCount == 7)
        if (touch.implementation!!.instructions.none { it.isMethodReference(call.encodedAbi) }) {
            touch.addInstructions(0, RuntimeCallEmitter.invoke(call, "p0 .. p1"))
        }
    }
}
