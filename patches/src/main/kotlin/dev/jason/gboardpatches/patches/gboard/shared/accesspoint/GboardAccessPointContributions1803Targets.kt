package dev.jason.gboardpatches.patches.gboard.shared.accesspoint

import dev.jason.gboardpatches.patches.gboard.shared.GboardMethodTarget

internal object GboardAccessPointContributions1803Targets {
    val orderFactory = GboardMethodTarget(
        classType = "Lmwr;",
        name = "m",
        parameterTypes = listOf(
            "Landroid/content/Context;",
            "Lnki;",
            "Loam;",
            "Lxaf;",
            "Lxaf;",
        ),
        returnType = "Lmwr;",
    )

    val controllerConstructor = GboardMethodTarget(
        classType = "Lmyf;",
        name = "<init>",
        parameterTypes = listOf("Landroid/content/Context;", "Lmzl;"),
        returnType = "V",
    )
}
