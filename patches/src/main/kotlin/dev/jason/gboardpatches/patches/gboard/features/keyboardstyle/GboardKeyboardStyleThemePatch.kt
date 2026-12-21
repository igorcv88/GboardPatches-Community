package dev.jason.gboardpatches.patches.gboard.features.keyboardstyle

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.bytecodePatch
import com.android.tools.smali.dexlib2.AccessFlags
import dev.jason.gboardpatches.patches.gboard.shared.addHelperMethodIfMissing
import dev.jason.gboardpatches.patches.gboard.shared.gboardPatchesExtensionCarrierPatch
import dev.jason.gboardpatches.patches.gboard.shared.isMethodReference
import dev.jason.gboardpatches.patches.gboard.shared.mutableClass
import dev.jason.gboardpatches.patches.gboard.shared.runtimeabi.RuntimeCallEmitter
import dev.jason.gboardpatches.patches.gboard.shared.runtimeabi.RuntimeCallId
import dev.jason.gboardpatches.patches.shared.Constants.COMPATIBILITY_GBOARD

private const val THEME_SPEC_CLASS = "Lrrp;"
private const val SOFT_KEY_VIEW_CLASS =
    "Lcom/google/android/libraries/inputmethod/widgets/SoftKeyView;"

/**
 * Coordinates C0 keyboard styles with Gboard's native/imported themes at runtime without mutating
 * user preferences. Intercepts {@code Lrrp;->a(Landroid/content/Context;Z)Lrrp;} and delegates to
 * stock {@code Lrrp;->t(Landroid/content/Context;Z)Lrrp;} when a full-surface C0 style is active.
 */
internal val gboardKeyboardStyleThemePatch = bytecodePatch(
    description = "Neutralize imported native themes at runtime when a full-surface C0 keyboard style is active.",
) {
    compatibleWith(COMPATIBILITY_GBOARD)
    dependsOn(gboardPatchesExtensionCarrierPatch)

    execute {
        runCatching {
            val themeSpecClass = mutableClass(THEME_SPEC_CLASS)
            val resolveTheme = themeSpecClass.methods.firstOrNull { method ->
                method.name == "a" &&
                    method.returnType == THEME_SPEC_CLASS &&
                    method.parameterTypes.map { it.toString() } == listOf("Landroid/content/Context;", "Z") &&
                    method.implementation != null
            }
            val stockTheme = themeSpecClass.methods.firstOrNull { method ->
                method.name == "t" &&
                    method.returnType == THEME_SPEC_CLASS &&
                    method.parameterTypes.map { it.toString() } == listOf("Landroid/content/Context;", "Z") &&
                    method.implementation != null
            }
            if (resolveTheme == null || stockTheme == null) {
                println("[KeyboardStyleTheme] WARNING: Lrrp;->a/t(Context,Z)Lrrp; not found.")
                return@runCatching
            }
            val call = RuntimeCallId.KEYBOARD_STYLE_SHOULD_NEUTRALIZE_NATIVE_THEME
            if (resolveTheme.implementation!!.instructions.none { it.isMethodReference(call.encodedAbi) }) {
                resolveTheme.addInstructions(
                    0,
                    """
                    ${RuntimeCallEmitter.invoke(call, "p0")}
                    move-result v0
                    if-eqz v0, :cond_keep_native_theme
                    invoke-static {p0, p1}, Lrrp;->t(Landroid/content/Context;Z)Lrrp;
                    move-result-object v0
                    return-object v0
                    :cond_keep_native_theme
                    """.trimIndent(),
                )
            }
        }.onFailure {
            println("[KeyboardStyleTheme] WARNING: failed to hook Lrrp;->a: ${it.message}")
        }
    }
}

/**
 * Installs a transparent, idempotent {@code SoftKeyView.setPressed(boolean)} override that invokes
 * {@code super.setPressed(boolean)} first and then notifies passive style observers via
 * {@link RuntimeCallId#SOFT_KEY_PRESS_DISPATCHER_ON_PRESSED}.
 */
internal fun BytecodePatchContext.installSoftKeySetPressedObserver() {
    runCatching {
        val softKeyClass = mutableClass(SOFT_KEY_VIEW_CLASS)
        val call = RuntimeCallId.SOFT_KEY_PRESS_DISPATCHER_ON_PRESSED
        val existing = softKeyClass.methods.firstOrNull { method ->
            method.name == "setPressed" &&
                method.returnType == "V" &&
                method.parameterTypes.map { it.toString() } == listOf("Z") &&
                method.implementation != null
        }
        if (existing != null) {
            if (existing.implementation!!.instructions.none { it.isMethodReference(call.encodedAbi) }) {
                existing.addInstructions(0, RuntimeCallEmitter.invoke(call, "p0, p1"))
            }
            return@runCatching
        }
        softKeyClass.addHelperMethodIfMissing(
            name = "setPressed",
            parameterTypes = listOf("Z"),
            returnType = "V",
            accessFlags = AccessFlags.PUBLIC.value,
            registerCount = 2,
            body = """
                invoke-super {p0, p1}, Landroid/widget/FrameLayout;->setPressed(Z)V
                ${RuntimeCallEmitter.invoke(call, "p0, p1")}
                return-void
            """,
        )
    }.onFailure {
        println("[SoftKeyPressObserver] WARNING: failed to install SoftKeyView.setPressed: ${it.message}")
    }
}
