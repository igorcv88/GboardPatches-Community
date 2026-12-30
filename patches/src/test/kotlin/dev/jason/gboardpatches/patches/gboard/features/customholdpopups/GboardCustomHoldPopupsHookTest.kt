package dev.jason.gboardpatches.patches.gboard.features.customholdpopups

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.util.proxy.mutableTypes.MutableClass
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod.Companion.toMutable
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.builder.MutableMethodImplementation
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import com.android.tools.smali.dexlib2.immutable.ImmutableField
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodParameter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** Shapes and register counts of the 18.8.3 targets: BasicMotionEventHandler, Lqmf; and Lqwg;. */
class GboardCustomHoldPopupsHookTest {
    private val bundle = "Lqmf;"
    private val manager = "Lqwg;"
    private val softKeyDef = "Lcom/google/android/libraries/inputmethod/metadata/SoftKeyDef;"
    private val fireKeyDataParameters =
        listOf(bundle, "Lqdz;", "Lqey;", softKeyDef, "J", "Z", "Z", "I", "Z", "J", "I")

    private fun method(
        owner: String, name: String, parameters: List<String>, returnType: String,
        registers: Int, code: String,
    ): MutableMethod = ImmutableMethod(
        owner, name, parameters.map { ImmutableMethodParameter(it, emptySet(), null) },
        returnType, AccessFlags.PUBLIC.value, emptySet(), emptySet(),
        MutableMethodImplementation(registers),
    ).toMutable().apply { addInstructions(0, code.trimIndent()) }

    private fun classOf(type: String, fields: List<ImmutableField>, methods: List<MutableMethod>) =
        MutableClass(ImmutableClassDef(
            type, AccessFlags.PUBLIC.value, "Ljava/lang/Object;", emptyList(),
            null, emptySet(), fields, methods,
        ))

    private fun field(owner: String, name: String, type: String) =
        ImmutableField(owner, name, type, AccessFlags.PUBLIC.value, null, emptySet(), emptySet())

    private val handler = classOf(BASIC_MOTION_EVENT_HANDLER_CLASS, emptyList(), listOf(
        method(BASIC_MOTION_EVENT_HANDLER_CLASS, "h", fireKeyDataParameters, "V", 14, "return-void"),
        method(BASIC_MOTION_EVENT_HANDLER_CLASS, "o", listOf("Landroid/view/View;"), "V", 2, "return-void"),
    ))
    private val classes = mapOf(
        bundle to classOf(bundle, listOf(field(bundle, "F", "Lqlp;"), field(bundle, "r", manager)), listOf(
            method(bundle, "F", listOf("J"), "V", 28, """
                const-string v3, "TouchActionBundle.showPopup"
                return-void
            """),
            method(bundle, "u", listOf("J"), "V", 5, "return-void"),
        )),
        "Lqlp;" to classOf("Lqlp;", emptyList(), emptyList()),
        manager to classOf(manager, listOf(field(manager, "g", "Lqey;")), listOf(
            method(manager, "a", listOf("J"), "V", 7, "return-void"),
            method(manager, "c", listOf("F", "F", "Z"), "Z", 5, """
                const/4 p1, 0x0
                iput-object p1, p0, Lqwg;->g:Lqey;
                const/4 p0, 0x1
                return p0
            """),
            method(manager, "close", emptyList(), "V", 5, "return-void"),
        )),
    )

    private fun code(type: String, name: String): List<Instruction> =
        classes.getValue(type).methods.single { it.name == name }.implementation!!.instructions.toList()

    private fun calls(code: List<Instruction>) = code.filterIsInstance<ReferenceInstruction>()
        .mapNotNull { (it.reference as? MethodReference)?.name }

    @Test
    fun `every popup hook installs on the 18_8_3 shapes`() {
        val hooks = installCustomHoldPopupsHooks(handler) { classes[it] }

        assertEquals(CustomHoldPopupsHooks(shown = true, selection = true, hidden = 2, dispatch = true), hooks)
        assertEquals(listOf("onPopupShown"), calls(code(bundle, "F")))
        assertTrue(calls(code(bundle, "u")).isEmpty())
        // The selection is read after it is stored and before R8 reuses p0 for the result.
        assertEquals(
            listOf(Opcode.CONST_4, Opcode.IPUT_OBJECT, Opcode.INVOKE_STATIC, Opcode.CONST_4, Opcode.RETURN),
            code(manager, "c").map { it.opcode },
        )
        assertEquals("onPopupHidden", calls(code(manager, "a")).single())
        assertEquals("onPopupHidden", calls(code(manager, "close")).single())
    }

    @Test
    fun `key dispatch goes through the runtime and keeps every stock argument`() {
        installCustomHoldPopupsHooks(handler) { classes[it] }

        val wrapper = handler.methods.single { it.name == "h" }
        val stock = handler.methods.single { it.name == ORIG_FIRE_KEY_DATA_HELPER_NAME }
        assertEquals(fireKeyDataParameters, wrapper.parameterTypes.map { it.toString() })
        assertEquals(fireKeyDataParameters, stock.parameterTypes.map { it.toString() })
        assertEquals(15, wrapper.implementation!!.registerCount)
        assertEquals(14, stock.implementation!!.registerCount)
        val code = wrapper.implementation!!.instructions.toList()
        assertEquals(listOf("shouldInterceptKeyDataDispatch", ORIG_FIRE_KEY_DATA_HELPER_NAME), calls(code))
        val forward = code.single { it.opcode == Opcode.INVOKE_DIRECT_RANGE } as RegisterRangeInstruction
        assertEquals(1, forward.startRegister)
        assertEquals(14, forward.registerCount)
    }

    @Test
    fun `second application does not stack hooks`() {
        installCustomHoldPopupsHooks(handler) { classes[it] }
        installCustomHoldPopupsHooks(handler) { classes[it] }

        assertEquals(3, handler.methods.size)
        assertEquals(1, calls(code(bundle, "F")).size)
        assertEquals(1, calls(code(manager, "a")).size)
    }

    @Test
    fun `missing dispatch target is reported`() {
        val empty = classOf(BASIC_MOTION_EVENT_HANDLER_CLASS, emptyList(), emptyList())
        assertThrows(IllegalStateException::class.java) {
            installCustomHoldPopupsHooks(empty) { classes[it] }
        }
    }
}
