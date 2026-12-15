package dev.jason.gboardpatches.patches.gboard.features.clipboard

import java.nio.file.Files
import java.nio.file.Path
import org.junit.Assert.assertThrows
import org.junit.Test

class GboardClipboardTargetSourceContractTest {
    @Test
    fun `production is target-only exact 1883 with pure runtime reads`() {
        validate(loadSources())
    }

    @Test
    fun `old token wrong member signature and missing target mutations fail`() {
        val stock = loadSources()
        listOf(
            stock.mutate("ITEM_BIND_RETURN_COUNT = 2", "ITEM_BIND_RETURN_COUNT = 1"),
            stock.mutate("ITEM_BIND_STOCK_REGISTER_COUNT = 16", "ITEM_BIND_STOCK_REGISTER_COUNT = 17"),
            stock.mutate("CLIPBOARD_RUNTIME_ABORT_ITEM_BIND", "CLIPBOARD_RUNTIME_AFTER_ITEM_BIND"),
            stock.mutate("code.newLabelForIndex(2), code.newLabelForIndex(4)", "code.newLabelForIndex(1), code.newLabelForIndex(4)"),
            stock.mutate("Lfrc;", "Leun;"),
            stock.mutate("Lfsl;", "Levu;"),
            stock.mutate("Lfsc;", "Levn;"),
            stock.mutate("Lku;", "Lkl;"),
            stock.mutate("it.name == \"l\"", "name = \"k\""),
            stock.mutate("0x7f140914", "0x7f14094c"),
            stock.mutate("\"fqz\"", "\"euk\""),
            stock.mutate("\"frb\"", "\"eum\""),
            stock.mutate("receiver.getClass(), \"y\"", "receiver.getClass(), \"w\""),
            stock.mutate("current.get(1).equals(expected.get(1))", "true"),
            stock.mutate("current.get(2).equals(expected.get(2))", "true"),
            stock.mutate("support.clipTimestamp(handles, items.get(i + 1)) >= cutoff", "false"),
            stock.mutate("name = \"call\"", "name = \"run\""),
            stock.mutate("name = \"h\"", "name = \"call\""),
            stock.mutate("Object dataHandler = receiver;", "Object dataHandler = null;"),
            stock.mutate("CLIPBOARD_LOADER_CALLABLE_CLASS = \"Lfrc;\"", ""),
        ).forEachIndexed { index, mutation ->
            assertThrows("mutation $index", IllegalStateException::class.java) {
                validate(mutation)
            }
        }
    }

    private fun validate(sources: Sources) {
        requireAll(sources.patchOptions, "Lfrc;", "Lfsl;", "Lfsc;", "Lku;")
        requireAll(sources.loaderPatch,
            "CLIPBOARD_LOADER_CALLABLE_CLASS", "name = \"call\"", "emptyList()")
        requireAll(sources.prunePatch,
            "CLIPBOARD_PRUNE_CALLABLE_CLASS", "name = \"h\"", "returnType = \"V\"",
            "emptyList()")
        requireAll(sources.adapterPatch,
            "CLIPBOARD_ADAPTER_CLASS", "\"F\"", "\"p\"",
            "listOf(RECYCLER_VIEW_HOLDER_CLASS, \"I\")",
            "ITEM_BIND_STOCK_REGISTER_COUNT = 16", "ITEM_BIND_RETURN_COUNT = 2",
            "target.implementation?.registerCount == ITEM_BIND_STOCK_REGISTER_COUNT",
            "target.returnInstructionIndices().size == ITEM_BIND_RETURN_COUNT",
            "CLIPBOARD_STOCK_BIND", "owner.methods.none { it.name == helper }",
            "target.implementation).toMutable()", "owner.methods.remove(target)",
            "ITEM_BIND_BEFORE_RUNTIME_CALL, \"p0 .. p2\"",
            "invoke-direct {p0, p1, p2}", "ITEM_BIND_RUNTIME_CALL, \"p0 .. p2\"",
            "CLIPBOARD_RUNTIME_ABORT_ITEM_BIND", "move-exception v0", "throw v0",
            "code.addCatch(\"Ljava/lang/Throwable;\", code.newLabelForIndex(1)",
            "code.newLabelForIndex(2), code.newLabelForIndex(4)")
        requireAll(sources.columnPatch, "it.name == \"l\"", "it.parameterTypes.isEmpty()")
        requireAll(sources.runtimeSupport,
            "CLIPBOARD_LOADER_CALLABLE_CLASS = \"frc\"",
            "CLIPBOARD_ADAPTER_CLASS = \"fsc\"",
            "CLIPBOARD_VIEW_HOLDER_CLASS = \"fsa\"",
            "LAST_VISIBLE_TIMESTAMP_PREF_RES_ID = 0x7f140914",
            "receiver.getClass(), \"y\"",
            "resolveClass(classLoader, \"frd\")",
            "resolveClass(classLoader, \"fsl\")",
            "resolveClass(classLoader, \"fqz\")",
            "resolveClass(classLoader, \"frb\")",
            "resolveClass(classLoader, \"fsg\")",
            "resolveClass(classLoader, \"qzm\")",
            "resolveClass(classLoader, \"cgm\")",
            "declaredField(dataHandlerClass, \"e\")",
            "declaredField(dataHandlerClass, \"f\")",
            "declaredField(adapterClass, \"e\")",
            "declaredField(adapterClass, \"n\")",
            "declaredField(adapterClass, \"o\")",
            "declaredField(adapterClass, \"p\")",
            "declaredField(clipModelClass, \"c\")",
            "clipIsSensitiveMethod = declaredMethod(clipClass, \"m\")",
            "readClipboardShowSensitiveContent(preferences)",
            "declaredMethod(dataHandlerClass, \"A\"",
            "declaredMethod(preferencesClass, \"I\"",
            "declaredMethod(preferenceBaseClass, \"s\"",
            "timestampToEpochMillis(handles.clipTimestampField.get(clip))")
        requireAll(sources.pruneAdapter,
            "Object dataHandler = receiver;",
            "Context context = support.pruneContext(handles, receiver);")
        requireAll(sources.uiAdapter,
            "cardPreviewFeature.beforeItemBind(receiver, position)",
            "cardPreviewFeature.afterItemBind()",
            "sensitiveContentFeature.apply(",
            "currentRecent.size() < expectedRecent.size()",
            "currentRecent.equals(expectedRecent.subList(0, currentRecent.size()))",
            "current.get(1).equals(expected.get(1))",
            "current.get(2).equals(expected.get(2))",
            "support.clipTimestamp(handles, items.get(i + 1)) >= cutoff",
            "clearCountdownBinding(textView, Long.valueOf(clipId))")

        val forbidden = listOf(
            "Leun;", "Levu;", "Levn;", "Lkl;", "0x7f14094c",
            "\"eln\"", "\"emr\"", "\"emk\"", "\"elo\"", "\"emy\"",
            "\"elk\"", "\"elm\"", "\"emo\"", "\"oql\"", "\"bze\"",
            "name = \"k\"", "receiver.getClass(), \"w\"",
            "pruneCallableOwnerField",
            "expectedRecent > currentRecent", "expectedPinned > currentPinned",
            "expectedSize > currentSize",
        )
        val targetSources = listOf(sources.patchOptions, sources.loaderPatch,
            sources.prunePatch, sources.adapterPatch, sources.columnPatch,
            sources.runtimeSupport, sources.pruneAdapter, sources.uiAdapter)
        forbidden.forEach { token -> check(targetSources.none { token in it }) { token } }

        listOf(
            "readClipboardTtlCustomMinutes",
            "readClipboardMaxCountCustomValue",
            "readClipboardContentMaxLinesCustomValue",
        ).forEach { methodName ->
            val body = methodBody(sources.settings, methodName)
            listOf("ensureDefaults", ".edit(", ".apply(", ".commit(").forEach { token ->
                check(token !in body) { "$methodName writes through $token" }
            }
        }
        check("GboardClipboardSettings.ensureDefaults" !in sources.runtimeSupport)
    }

    private fun requireAll(source: String, vararg tokens: String) {
        tokens.forEach { token -> check(token in source) { "Missing $token" } }
    }

    private fun methodBody(source: String, methodName: String): String {
        val start = source.indexOf(" $methodName(")
        check(start >= 0) { methodName }
        val next = Regex("\\n    (?:public|private|protected) static ")
            .find(source, start + methodName.length)?.range?.first ?: -1
        return source.substring(start, if (next >= 0) next else source.length)
    }

    private fun loadSources(): Sources = Sources(
        read("patches/src/main/kotlin/dev/jason/gboardpatches/patches/gboard/features/clipboard/GboardClipboardPatchOptions.kt"),
        read("patches/src/main/kotlin/dev/jason/gboardpatches/patches/gboard/features/clipboard/GboardClipboardLoaderPatch.kt"),
        read("patches/src/main/kotlin/dev/jason/gboardpatches/patches/gboard/features/clipboard/GboardClipboardPrunePatch.kt"),
        read("patches/src/main/kotlin/dev/jason/gboardpatches/patches/gboard/features/clipboard/GboardClipboardAdapterPatch.kt"),
        read("patches/src/main/kotlin/dev/jason/gboardpatches/patches/gboard/features/clipboard/GboardClipboardGridPatch.kt"),
        read("extensions/extension/src/main/java/dev/jason/gboardpatches/extension/clipboard/runtime/GboardClipboardRuntimeSupport.java"),
        read("extensions/extension/src/main/java/dev/jason/gboardpatches/extension/clipboard/runtime/hooks/GboardClipboardPruneHookAdapter.java"),
        read("extensions/extension/src/main/java/dev/jason/gboardpatches/extension/clipboard/runtime/hooks/GboardClipboardUiHookAdapter.java"),
        read("extensions/extension/src/main/java/dev/jason/gboardpatches/extension/clipboard/settings/GboardClipboardSettings.java"),
    )

    private fun read(relative: String): String = Files.readString(repoRoot().resolve(relative))

    private fun repoRoot(): Path = generateSequence(Path.of("").toAbsolutePath()) { it.parent }
        .first { Files.exists(it.resolve("patches/src/main/kotlin")) }

    private data class Sources(
        val patchOptions: String,
        val loaderPatch: String,
        val prunePatch: String,
        val adapterPatch: String,
        val columnPatch: String,
        val runtimeSupport: String,
        val pruneAdapter: String,
        val uiAdapter: String,
        val settings: String,
    ) {
        fun mutate(old: String, replacement: String): Sources {
            val values = listOf(patchOptions, loaderPatch, prunePatch, adapterPatch,
                columnPatch, runtimeSupport, pruneAdapter, uiAdapter, settings)
            val index = values.indexOfFirst { old in it }
            check(index >= 0) { old }
            val changed = values.toMutableList()
            changed[index] = changed[index].replaceFirst(old, replacement)
            return Sources(changed[0], changed[1], changed[2], changed[3], changed[4],
                changed[5], changed[6], changed[7], changed[8])
        }
    }
}
