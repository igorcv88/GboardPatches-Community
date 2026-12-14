package dev.jason.gboardpatches.patches.gboard.features.editingaccesspoints

import dev.jason.gboardpatches.patches.gboard.shared.generated.GboardVersionBindings as Profile

import app.morphe.patcher.patch.BytecodePatchContext
import com.android.tools.smali.dexlib2.AccessFlags
import dev.jason.gboardpatches.patches.gboard.shared.GboardFieldTarget
import dev.jason.gboardpatches.patches.gboard.shared.GboardMethodTarget
import dev.jason.gboardpatches.patches.gboard.shared.mutableClass

/** Reviewed target shape. No editor policy belongs in this version adapter. */
internal object GboardEditingAccessPoints1803Targets {
    val serviceOwner = Profile.editingApOnstartinputview.ownerDescriptor
    val selectionUpdated = Profile.communitySelection
    val startView = Profile.editingApOnstartinputview
    val resetMethods = listOf(
        startView, Profile.editingApOnstartinput, Profile.editingApOnfinishinputview,
        Profile.editingApOnfinishinput, Profile.editingApOnwindowhidden, Profile.editingApOndestroy,
    )
    private val descriptorMethods = listOf(
        Profile.apDescriptorFactory to true, Profile.apDescriptorToken to false,
        Profile.apDescriptorIcon to false, Profile.apDescriptorAction to false,
        Profile.apDescriptorBuild to false, Profile.apDescriptorRegister to false,
        Profile.apCatalogCopy to true,
    )

    fun validate(context: BytecodePatchContext) {
        var owner: String? = serviceOwner
        val seen = mutableSetOf<String>()
        while (owner != null && owner != "Landroid/inputmethodservice/InputMethodService;" &&
            seen.add(owner)) {
            owner = context.mutableClass(owner).superclass
        }
        check(owner == "Landroid/inputmethodservice/InputMethodService;") {
            "Editing buttons lifecycle owner must extend InputMethodService"
        }
        (descriptorMethods + resetMethods.map { it to false } + listOf(selectionUpdated to false)).forEach { (target, isStatic) ->
            val method = target.resolve(context)
            check(AccessFlags.STATIC.isSet(method.accessFlags) == isStatic) {
                "Unexpected static shape: ${target.reference}"
            }
            check(method.implementation != null) { "Missing body: ${target.reference}" }
        }
        val label = Profile.apDescriptorLabel.resolve(context)
        check(!AccessFlags.STATIC.isSet(label.accessFlags)) { "Unexpected builder label" }
    }
}
