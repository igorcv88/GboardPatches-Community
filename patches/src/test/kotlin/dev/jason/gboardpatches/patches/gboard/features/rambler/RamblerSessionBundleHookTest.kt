package dev.jason.gboardpatches.patches.gboard.features.rambler

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.util.proxy.mutableTypes.MutableClass
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod.Companion.toMutable
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.builder.MutableMethodImplementation
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodParameter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class RamblerSessionBundleHookTest {
    private val type = "Lfixture/AgenticExtension;"
    private val bundle = "Landroid/os/Bundle;"
    private val session = "Lfixture/Session;"

    private fun fixture(parameter: String = session): MutableClass {
        val method = ImmutableMethod(
            type, "u", listOf(ImmutableMethodParameter(parameter, emptySet(), null)),
            bundle, AccessFlags.PUBLIC.value, emptySet(), emptySet(),
            MutableMethodImplementation(10),
        ).toMutable()
        // v9 (p1) has different types at the merge. This is legal as long as the
        // stock method does not consume it there; passing it to an Object hook is not.
        method.addInstructions(0, """
            const/4 v0, 0x0
            if-eqz p1, :reference_path
            const/4 p1, 0x1
            goto :join
            :reference_path
            move-object p1, p0
            :join
            return-object v0
        """.trimIndent())
        return MutableClass(ImmutableClassDef(
            type, AccessFlags.PUBLIC.value, "Ljava/lang/Object;", emptyList(),
            null, emptySet(), emptyList(), listOf(method),
        ))
    }

    private fun targets(owner: MutableClass): SessionBundleTargets {
        val original = owner.methods.single { it.name == "u" }
        return SessionBundleTargets(original, "context", "editor", listOf(5 to 0))
    }

    @Test
    fun `session hooks run in clean registers without changing stock code`() {
        val owner = fixture()
        val hit = targets(owner)
        val stock = hit.bundleMethod.implementation!!
        val stockOpcodes = stock.instructions.map { it.opcode }

        installPerAppCustomInstructionHook(owner, hit)

        val helper = owner.methods.single { it.name == RAMBLER_STOCK_SESSION_BUNDLE }
        val wrapper = owner.methods.single { it.name == "u" }
        assertEquals(10, helper.implementation!!.registerCount)
        assertEquals(stockOpcodes, helper.implementation!!.instructions.map { it.opcode })
        assertEquals(AccessFlags.PUBLIC.value, wrapper.accessFlags)
        assertEquals(listOf(session), wrapper.parameterTypes.map { it.toString() })
        assertEquals(3, wrapper.implementation!!.registerCount)
        val code = wrapper.implementation!!.instructions
        assertEquals(listOf(
            Opcode.INVOKE_STATIC, Opcode.INVOKE_DIRECT, Opcode.MOVE_RESULT_OBJECT,
            Opcode.INVOKE_STATIC, Opcode.INVOKE_STATIC, Opcode.RETURN_OBJECT,
        ), code.map { it.opcode })
        val refs = code.filterIsInstance<ReferenceInstruction>()
            .map { (it.reference as MethodReference).name }
        assertEquals(listOf(
            "captureSessionContext", RAMBLER_STOCK_SESSION_BUNDLE,
            "applyPerAppCustomInstruction", "onSessionBundleBuilt",
        ), refs)
        val exit = code[4] as FiveRegisterInstruction
        assertEquals(3, exit.registerCount)
        assertEquals(listOf(1, 2, 0), listOf(exit.registerC, exit.registerD, exit.registerE))
    }

    @Test
    fun `unexpected primitive session signature is rejected without mutation`() {
        val owner = fixture("I")
        val hit = targets(owner)
        assertThrows(IllegalStateException::class.java) {
            installPerAppCustomInstructionHook(owner, hit)
        }
        assertEquals(listOf("u"), owner.methods.map { it.name })
    }

    @Test
    fun `second application rejects helper collision`() {
        val owner = fixture()
        installPerAppCustomInstructionHook(owner, targets(owner))
        assertThrows(IllegalStateException::class.java) {
            installPerAppCustomInstructionHook(owner, targets(owner))
        }
        assertEquals(2, owner.methods.size)
    }
}
