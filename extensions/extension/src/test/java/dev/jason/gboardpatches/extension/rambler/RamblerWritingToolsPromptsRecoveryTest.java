package dev.jason.gboardpatches.extension.rambler;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, manifest = Config.NONE)
public class RamblerWritingToolsPromptsRecoveryTest {
    @SuppressWarnings("unused")
    private static final class FakePromptHandler {
        final AtomicReference<String> f = new AtomicReference<>("session-uuid-123");
    }

    private boolean originalFeatureFlag;

    @org.junit.Before
    public void setUp() {
        originalFeatureFlag = WritingBindings.FEATURE_WRITING_TOOLS;
        WritingBindings.FEATURE_WRITING_TOOLS = true;
    }

    @After
    public void tearDown() {
        WritingBindings.FEATURE_WRITING_TOOLS = originalFeatureFlag;
        RamblerWritingToolsRuntime.resetInvocationContextForTesting();
    }

    @Test
    public void recoversClosedAndUnclosedDraftTags() {
        String[] closed = RamblerWritingToolsPrompts.extractDraftsFromResponse(
                "<DRAFT>Texto revisado.</DRAFT>");
        assertArrayEquals(new String[]{"Texto revisado."}, closed);

        String[] unclosed = RamblerWritingToolsPrompts.extractDraftsFromResponse(
                "<DRAFT>Texto truncado antes do fechamento");
        assertArrayEquals(new String[]{"Texto truncado antes do fechamento"}, unclosed);

        String[] multiUnclosed = RamblerWritingToolsPrompts.extractDraftsFromResponse(
                "<DRAFT>Opcao um\n<DRAFT>Opcao dois\n---");
        assertArrayEquals(new String[]{"Opcao um", "Opcao dois"}, multiUnclosed);
    }

    @Test
    public void rejectsPromptScaffoldingAndErrorBlocks() {
        String[] err = RamblerWritingToolsPrompts.extractDraftsFromResponse(
                "<DRAFT><ERROR>model_refused</ERROR></DRAFT>");
        assertEquals(0, err.length);
    }

    @Test
    public void preparesServerPromptOnPromptRouteEvenWhenTextContainsRewriteKeywords() {
        String promptWithRewriteWord =
                "<INSTRUCTION>Rewrite this in English.</INSTRUCTION>\nText: Oi tudo bem\n---";
        String prepared = RamblerWritingToolsRuntime.prepareServerPrompt(promptWithRewriteWord);
        assertTrue(prepared.endsWith("\nYour output:\n"));
    }

    @Test
    public void resetsPromptHandlerSessionIdWhenZeroDraftsReturned() {
        FakePromptHandler handler = new FakePromptHandler();
        RamblerWritingToolsRuntime.setActivePromptHandlerForTesting(handler);
        String[] res = RamblerWritingToolsRuntime.recoverParsedDrafts("echo without draft tags", new String[0]);
        assertEquals(0, res.length);
        assertNull(handler.f.get());
    }
}
