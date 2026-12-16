package dev.jason.gboardpatches.util

import app.morphe.patcher.patch.loadPatchesFromJar
import dev.jason.gboardpatches.patches.gboard.registry.GboardPublishedPatchCatalog
import java.io.File
import java.util.jar.JarFile

internal fun main(args: Array<String>) {
    val patchBundle = File(args[0])
    val version = args[1]
    require(patchBundle.name == "patches-$version.mpp" && patchBundle.isFile)
    JarFile(patchBundle).use {
        require(it.manifest.mainAttributes.getValue("Version") == version)
    }
    val patchFiles = setOf(patchBundle)
    val loadedPatchNames = loadPatchesFromJar(patchFiles).mapNotNull { patch -> patch.name }.toSet()
    val catalogPatchNames = GboardPublishedPatchCatalog.morpheRegistrations
        .mapNotNull { patch -> patch.name }
        .toSet()
    require(loadedPatchNames == catalogPatchNames) {
        "Published catalog does not match Morphe registrations in ${patchBundle.name}"
    }
    File("../patches-list.json").writeText(GboardPublishedPatchCatalog.publishedInventory(version))
}
