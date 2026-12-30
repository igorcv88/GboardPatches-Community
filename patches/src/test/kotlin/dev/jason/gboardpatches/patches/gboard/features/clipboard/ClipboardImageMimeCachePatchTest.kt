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

class ClipboardImageMimeCachePatchTest {
    private fun fixture(registers: Int = 5): MutableMethod =
        ImmutableMethod(
            "Lfsr;", "g",
            listOf("Landroid/content/Context;", "Ljava/lang/String;")
                .map { ImmutableMethodParameter(it, emptySet(), null) },
            "Ljava/lang/String;", AccessFlags.PUBLIC.value or AccessFlags.STATIC.value,
            emptySet(), emptySet(), MutableMethodImplementation(registers),
        ).toMutable().apply {
            addInstructions(0, """
                invoke-static {p1}, Landroid/net/Uri;->parse(Ljava/lang/String;)Landroid/net/Uri;
                move-result-object v0
                invoke-static {v0}, Lsld;->d(Landroid/net/Uri;)Ljava/lang/String;
                move-result-object v1
                invoke-static {p0, v0}, Lfsr;->f(Landroid/content/Context;Landroid/net/Uri;)Ljava/lang/String;
                move-result-object p0
                return-object v1
            """.trimIndent())
        }

    @Test
    fun `known image type returns early and unknown falls through to stock`() {
        val method = fixture()
        val before = method.implementation!!.instructions.size
        method.applyClipboardImageMimeCache()
        val code = method.implementation!!.instructions
        assertEquals(before + 4, code.size)
        assertTrue(code[0].isInvoke(
            "INVOKE_STATIC",
            "Ldev/jason/gboardpatches/extension/clipboard/ClipboardImageMimeCache;->cachedMime(Landroid/content/Context;Ljava/lang/String;)Ljava/lang/String;",
            3, 4,
        ))
        assertTrue(code[1].isRegisterOperation("MOVE_RESULT_OBJECT", 0))
        assertTrue(code[2].isRegisterOperation("IF_EQZ", 0))
        assertTrue(code.hasExactBranchTarget(2, 4))
        assertTrue(code[3].isRegisterOperation("RETURN_OBJECT", 0))
        assertTrue(code[4].isInvoke(
            "INVOKE_STATIC", "Landroid/net/Uri;->parse(Ljava/lang/String;)Landroid/net/Uri;", 4,
        ))
    }

    @Test
    fun `drift and repeated application are rejected`() {
        assertThrows(IllegalStateException::class.java) {
            fixture(registers = 6).applyClipboardImageMimeCache()
        }
        val patched = fixture().apply { applyClipboardImageMimeCache() }
        assertThrows(IllegalStateException::class.java) { patched.applyClipboardImageMimeCache() }
    }
}
