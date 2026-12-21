package dev.jason.gboardpatches.extension.rambler;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, manifest = Config.NONE)
public class RamblerWritingToolsPromptsRecoveryTest {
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
    public void leavesBuiltInStylePromptsUntouched() {
        String builtInPrompt = "<INSTRUCTION>Make this text shorter and more concise.</INSTRUCTION>\n---";
        assertEquals(builtInPrompt, RamblerWritingToolsRuntime.prepareServerPrompt(builtInPrompt));
    }
}
