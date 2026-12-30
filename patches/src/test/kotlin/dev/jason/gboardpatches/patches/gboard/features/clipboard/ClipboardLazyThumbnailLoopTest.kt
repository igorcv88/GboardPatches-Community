package dev.jason.gboardpatches.patches.gboard.features.clipboard

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod.Companion.toMutable
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.builder.MutableMethodImplementation
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodParameter
import dev.jason.gboardpatches.patches.gboard.shared.isInvoke
import dev.jason.gboardpatches.patches.gboard.shared.isRegisterOperation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ClipboardLazyThumbnailLoopTest {
    private fun fixture(branchRegister: String = "v6", loopTarget: String = "loop"): MutableMethod =
        ImmutableMethod(
            "Lfdy;", "b", listOf(ImmutableMethodParameter("Ljava/lang/Object;", emptySet(), null)),
            "V", AccessFlags.PUBLIC.value, emptySet(), emptySet(),
            MutableMethodImplementation(15),
        ).toMutable().apply {
            // Structural fixture of the reviewed callback, not executable standalone DEX.
            addInstructions(0, """
                :loop
                invoke-interface {v2}, Ljava/util/Iterator;->hasNext()Z
                move-result v6
                if-eqz $branchRegister, :publish
                :decode
                invoke-virtual {v13, v9}, Lfsc;->z(Ljava/lang/String;)Landroid/graphics/Bitmap;
                move-result-object v11
                goto :$loopTarget
                :publish
                invoke-interface {v14, v1}, Ljava/util/List;->removeAll(Ljava/util/Collection;)Z
                invoke-interface {v0, v14}, Ljava/util/List;->addAll(Ljava/util/Collection;)Z
                invoke-virtual {v13, v8}, Lfsc;->M(Z)V
                return-void
            """.trimIndent())
        }

    @Test
    fun `only loop condition is intercepted and native publication remains reachable`() {
        val method = fixture()
        val before = method.implementation!!.instructions.size
        assertTrue("stock exit must target publication",
            method.implementation!!.instructions.hasExactBranchTarget(2, 6))
        assertTrue("stock backedge must target the Iterator condition",
            method.implementation!!.instructions.hasExactBranchTarget(5, 0))
        method.applyClipboardLazyThumbnailLoop()
        val code = method.implementation!!.instructions
        assertEquals(before + 2, code.size)
        assertEquals(15, method.implementation!!.registerCount)
        assertTrue(code[2].isInvoke(
            "INVOKE_STATIC",
            "Ldev/jason/gboardpatches/extension/clipboard/ClipboardLazyThumbnailRuntime;->continueEagerLoop(Ljava/lang/Object;Z)Z",
            13, 6,
        ))
        assertTrue(code[3].isRegisterOperation("MOVE_RESULT", 6))
        assertTrue(code[4].isRegisterOperation("IF_EQZ", 6))
        assertTrue("patched exit must target publication", code.hasExactBranchTarget(4, 8))
        assertTrue(code[5].isInvoke(
            "INVOKE_VIRTUAL", "Lfsc;->z(Ljava/lang/String;)Landroid/graphics/Bitmap;", 13, 9,
        ))
        assertTrue("patched backedge must pass through the hook", code.hasExactBranchTarget(7, 0))
        assertTrue(code[8].isInvoke(
            "INVOKE_INTERFACE", "Ljava/util/List;->removeAll(Ljava/util/Collection;)Z", 14, 1,
        ))
    }

    @Test
    fun `drift and repeated application reject without a second mutation`() {
        val wrong = fixture("v5")
        val before = wrong.implementation!!.instructions.size
        assertThrows(IllegalStateException::class.java) { wrong.applyClipboardLazyThumbnailLoop() }
        assertEquals(before, wrong.implementation!!.instructions.size)

        val wrongBackedge = fixture(loopTarget = "decode")
        val wrongBackedgeSize = wrongBackedge.implementation!!.instructions.size
        assertThrows(IllegalStateException::class.java) {
            wrongBackedge.applyClipboardLazyThumbnailLoop()
        }
        assertEquals(wrongBackedgeSize, wrongBackedge.implementation!!.instructions.size)

        val patched = fixture()
        patched.applyClipboardLazyThumbnailLoop()
        val patchedSize = patched.implementation!!.instructions.size
        assertThrows(IllegalStateException::class.java) { patched.applyClipboardLazyThumbnailLoop() }
        assertEquals(patchedSize, patched.implementation!!.instructions.size)
    }
}
