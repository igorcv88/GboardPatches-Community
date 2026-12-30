package dev.jason.gboardpatches.extension.rambler;

import android.text.InputType;
import android.view.inputmethod.EditorInfo;

import org.junit.After;
import org.junit.Assert;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

/**
 * Regression for the 21/12 capture: ChatGPT dictations were recognised, stored in history as
 * com.termux and never inserted. Causes: the session identity came only from the extension's
 * onActivateInternal EditorInfo (stale after app switches) and onVoiceStop, the normal end of
 * recognition, was treated as a cancellation.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, manifest = Config.NONE)
public final class RamblerEditorIdentityTest {
    /** Shape of Gboard's connection interface: the resolved getter plus an unrelated one. */
    public interface FakeConnection {
        EditorInfo k();
    }

    public static final class Connection implements FakeConnection {
        EditorInfo editor;
        EditorInfo unrelated;

        Connection(EditorInfo editor) {
            this.editor = editor;
        }

        @Override
        public EditorInfo k() {
            return editor;
        }

        /** R8 can leave other zero-arg EditorInfo getters on the concrete class. */
        public EditorInfo a() {
            return unrelated;
        }
    }

    private String oldInterface;
    private String oldGetter;

    @Before
    public void setUp() {
        oldInterface = RamblerDynamicConfig.PCN_INTERFACE_CLASS;
        oldGetter = RamblerDynamicConfig.PCN_GET_EDITOR_INFO_METHOD;
        RamblerDynamicConfig.PCN_INTERFACE_CLASS = FakeConnection.class.getName();
        RamblerDynamicConfig.PCN_GET_EDITOR_INFO_METHOD = "k";
        RamblerEditorSession.resetForTesting();
        RamblerTextPipeline.resetForTesting();
    }

    @After
    public void tearDown() {
        dev.jason.gboardpatches.extension.flagsettings.GboardFlagRuntimeContext.resetForTesting();
        RamblerDynamicConfig.PCN_INTERFACE_CLASS = oldInterface;
        RamblerDynamicConfig.PCN_GET_EDITOR_INFO_METHOD = oldGetter;
        RamblerEditorSession.resetForTesting();
        RamblerTextPipeline.resetForTesting();
    }

    private static EditorInfo editor(String pkg, int fieldId, int action) {
        EditorInfo info = new EditorInfo();
        info.packageName = pkg;
        info.fieldId = fieldId;
        info.inputType = InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE;
        info.imeOptions = action;
        return info;
    }

    @Test
    public void staleExtensionEditorDoesNotOverrideLiveEditor() {
        EditorInfo termux = editor("com.termux", 1, EditorInfo.IME_ACTION_NONE);
        EditorInfo chatgpt = editor("com.openai.chatgpt", 7, EditorInfo.IME_ACTION_SEND);
        RamblerTextPipeline.onExtensionActivate(null, termux);
        RamblerEditorSession.setStartedForTesting(chatgpt);

        RamblerTextPipeline.onVoiceStart();
        Assert.assertEquals("com.openai.chatgpt", RamblerEditorSession.currentPackage());
        Assert.assertNull(RamblerTextPipeline.rejectReason(new Connection(chatgpt)));
    }

    @Test
    public void normalVoiceStopAndErrorDoNotDiscardTheFinalResult() {
        EditorInfo chatgpt = editor("com.openai.chatgpt", 7, EditorInfo.IME_ACTION_SEND);
        RamblerEditorSession.setStartedForTesting(chatgpt);
        RamblerTextPipeline.onVoiceStart();
        RamblerTextPipeline.onVoiceStop();
        RamblerTextPipeline.onVoiceError();
        Assert.assertTrue(RamblerTextPipeline.canAppend(new Connection(chatgpt)));
    }

    @Test
    public void abortIsAnEffectiveCancellation() {
        EditorInfo chatgpt = editor("com.openai.chatgpt", 7, EditorInfo.IME_ACTION_SEND);
        RamblerEditorSession.setStartedForTesting(chatgpt);
        RamblerTextPipeline.onVoiceStart();
        RamblerTextPipeline.cancel();
        Assert.assertEquals(RamblerTextPipeline.REJECT_CANCELLED,
                RamblerTextPipeline.rejectReason(new Connection(chatgpt)));
        Assert.assertFalse(RamblerTextPipeline.canAppend(new Connection(chatgpt)));
    }

    @Test
    public void commitIntoAnotherAppIsStillRefused() {
        EditorInfo chatgpt = editor("com.openai.chatgpt", 7, EditorInfo.IME_ACTION_SEND);
        EditorInfo termux = editor("com.termux", 1, EditorInfo.IME_ACTION_NONE);
        RamblerEditorSession.setStartedForTesting(chatgpt);
        RamblerTextPipeline.onVoiceStart();
        String reason = RamblerTextPipeline.rejectReason(new Connection(termux));
        Assert.assertNotNull(reason);
        Assert.assertTrue(reason.startsWith(RamblerTextPipeline.REJECT_EDITOR_CHANGED));
        Assert.assertFalse(reason.contains("text"));
    }

    @Test
    public void getterIsResolvedOnTheInterfaceNotAnUnrelatedClassMethod() {
        EditorInfo chatgpt = editor("com.openai.chatgpt", 7, EditorInfo.IME_ACTION_SEND);
        Connection connection = new Connection(chatgpt);
        connection.unrelated = editor("com.termux", 1, EditorInfo.IME_ACTION_NONE);
        Assert.assertSame(chatgpt, RamblerTextPipeline.resolveEditorInfo(connection));
    }

    @Test
    public void nullConnectionEditorFallsBackToTheServiceIdentity() {
        EditorInfo chatgpt = editor("com.openai.chatgpt", 7, EditorInfo.IME_ACTION_SEND);
        RamblerEditorSession.setStartedForTesting(chatgpt);
        RamblerTextPipeline.onVoiceStart();
        Assert.assertNull(RamblerTextPipeline.rejectReason(new Connection(null)));

        RamblerEditorSession.setStartedForTesting(editor("com.termux", 1, EditorInfo.IME_ACTION_NONE));
        Assert.assertNotNull(RamblerTextPipeline.rejectReason(new Connection(null)));
    }

    @Test
    public void equivalentReloadOfTheSameFieldIsTolerated() {
        EditorInfo first = editor("com.openai.chatgpt", 7, EditorInfo.IME_ACTION_SEND);
        RamblerEditorSession.setStartedForTesting(first);
        RamblerTextPipeline.onVoiceStart();
        EditorInfo reloaded = editor("com.openai.chatgpt", 7,
                EditorInfo.IME_ACTION_SEND | EditorInfo.IME_FLAG_NO_FULLSCREEN);
        reloaded.inputType |= InputType.TYPE_TEXT_FLAG_AUTO_CORRECT;
        Assert.assertNull(RamblerTextPipeline.rejectReason(new Connection(reloaded)));
    }

    @Test
    public void consecutiveDictationsAcrossAppsFollowTheFocusedEditor() {
        EditorInfo termux = editor("com.termux", 1, EditorInfo.IME_ACTION_NONE);
        EditorInfo chatgpt = editor("com.openai.chatgpt", 7, EditorInfo.IME_ACTION_SEND);

        RamblerEditorSession.setStartedForTesting(termux);
        RamblerTextPipeline.onVoiceStart();
        Assert.assertTrue(RamblerTextPipeline.canAppend(new Connection(termux)));
        RamblerTextPipeline.onVoiceStop();

        RamblerEditorSession.setStartedForTesting(chatgpt);
        RamblerTextPipeline.onVoiceStart();
        Assert.assertTrue(RamblerTextPipeline.canAppend(new Connection(chatgpt)));
        RamblerTextPipeline.onVoiceStop();

        RamblerEditorSession.setStartedForTesting(termux);
        RamblerTextPipeline.onVoiceStart();
        Assert.assertTrue(RamblerTextPipeline.canAppend(new Connection(termux)));
    }

    @Test
    public void unknownIdentityKeepsStockBehaviour() {
        RamblerTextPipeline.onVoiceStart();
        Assert.assertNull(RamblerTextPipeline.rejectReason(new Connection(null)));
    }
}
