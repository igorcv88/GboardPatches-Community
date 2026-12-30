package dev.jason.gboardpatches.patches.gboard.features.rambler

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.util.proxy.mutableTypes.MutableClass
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod.Companion.toMutable
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.builder.MutableMethodImplementation
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodParameter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class RamblerDiffBatchHookTest {
    private val type = "Lfixture/AgenticExtension;"
    private val connection = "Lfixture/InputConnection;"

    private fun fixture(exceptionEnd: String = "u"): AppendSpacingTargets {
        val method = ImmutableMethod(
            type, "G", listOf(ImmutableMethodParameter(connection, emptySet(), null)),
            "V", AccessFlags.PUBLIC.value, emptySet(), emptySet(),
            MutableMethodImplementation(20),
        ).toMutable()
        // Model the native 18.8.3 layout: outer transaction opened before
        // branching, nested reverse-diff batch, distinct composing operation,
        // and two exceptional cleanup exits. p1 is a high register.
        method.addInstructions(0, """
            move-object/from16 v1, p1
            invoke-interface {v1}, $connection->n()V
            const/4 v0, 0x0
            if-eqz v0, :diff
            invoke-interface {v1, v0, v0, v0}, $connection->i(IILjava/lang/CharSequence;)Z
            move-result v2
            goto :normal
            :diff
            invoke-interface {v1}, $connection->n()V
            invoke-interface {v1}, $connection->b()V
            invoke-interface {v1, v0, v0}, $connection->F(II)V
            invoke-interface {v1}, $connection->u()V
            :normal
            invoke-interface/range {p1 .. p1}, $connection->u()V
            return-void
            :inner_cleanup
            move-exception v3
            invoke-interface {v1}, $connection->u()V
            throw v3
            :outer_cleanup
            move-exception v3
            invoke-interface/range {p1 .. p1}, $connection->$exceptionEnd()V
            throw v3
        """.trimIndent())
        val owner = MutableClass(ImmutableClassDef(
            type, AccessFlags.PUBLIC.value, "Ljava/lang/Object;", emptyList(),
            null, emptySet(), emptyList(), listOf(method),
        ))
        val target = owner.methods.single { it.name == "G" }
        val refs = nativeRefs(target)
        val callIndex = target.implementation!!.instructions.indexOfFirst {
            ((it as? ReferenceInstruction)?.reference as? MethodReference)?.name == "i"
        }
        assertEquals(listOf("n", "i", "n", "b", "F", "u", "u", "u", exceptionEnd), refs)
        return AppendSpacingTargets(
            owner, target, callIndex, 1, 0, connection, "i", "surrounding",
            "Lfixture/Surrounding;", "before", "after",
        )
    }

    private fun nativeRefs(method: MutableMethod): List<String> =
        method.implementation!!.instructions.mapNotNull {
            ((it as? ReferenceInstruction)?.reference as? MethodReference)?.name
        }

    @Test
    fun `native batch nesting and composing operations are preserved`() {
        val targets = fixture()
        wrapDiffCommit(targets, "u")
        val names = nativeRefs(targets.targetMethod)
        // Only the direct mutation guard and the normal outer exit change.
        assertEquals(
            listOf("n", "i", "n", "b", "communityDiffGuard_F_2_V", "u",
                "communityDiffFinishOuterBatch", "u", "u"),
            names,
        )
        val helper = targets.extensionClass.methods.single { it.name == "communityDiffFinishOuterBatch" }
        val body = helper.implementation!!.instructions
        assertEquals(listOf("u", "afterDiffCommit"), nativeRefs(helper))
        assertEquals(Opcode.INVOKE_INTERFACE, body[0].opcode)
        assertTrue((body[0] as ReferenceInstruction).reference.toString().endsWith("->u()V"))
        assertEquals(Opcode.RETURN_VOID, body.last().opcode)
        // Exception cleanup retains its own native endBatchEdit and THROW.
        val code = targets.targetMethod.implementation!!.instructions
        assertEquals(Opcode.INVOKE_INTERFACE_RANGE, code[code.lastIndex - 1].opcode)
        assertEquals(Opcode.THROW, code.last().opcode)
    }

    @Test
    fun `wrong batch method or missing exceptional cleanup fails before mutation`() {
        for ((targets, name) in listOf(fixture() to "n", fixture("b") to "u")) {
            val original = nativeRefs(targets.targetMethod)
            assertThrows(IllegalStateException::class.java) { wrapDiffCommit(targets, name) }
            assertEquals(original, nativeRefs(targets.targetMethod))
            assertEquals(1, targets.extensionClass.methods.size)
        }
    }
}
