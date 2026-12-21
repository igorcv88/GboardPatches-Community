package dev.jason.gboardpatches.extension.rambler;

import android.view.inputmethod.EditorInfo;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.ByteArrayOutputStream;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, manifest = Config.NONE)
public class RamblerCaptureAndCacheTest {
    @SuppressWarnings("unused")
    private static final class FakeAudioCache {
        private volatile ByteArrayOutputStream b = new ByteArrayOutputStream();
        private volatile ByteArrayOutputStream c = new ByteArrayOutputStream();
    }

    @SuppressWarnings("unused")
    public static final class FakeSpan {
        public String c;
        public boolean d;

        FakeSpan(String text, boolean isFinal) {
            this.c = text;
            this.d = isFinal;
        }
    }

    @SuppressWarnings("unused")
    public static final class FakeVoiceText {
        public List<FakeSpan> b;

        FakeVoiceText(List<FakeSpan> spans) {
            this.b = spans;
        }
    }

    @Before
    public void setUp() {
        RamblerCaptureMonitor.resetForTesting();
        RamblerCacheProbe.resetForTesting();
        RamblerTextPipeline.resetForTesting();
        RamblerEditorSession.resetForTesting();
    }

    @Test
    public void perSessionIgnoreSosAndIdleIsolation() {
        assertFalse(RamblerCaptureMonitor.shouldIgnoreSosForCurrentSession());
        assertTrue(RamblerCaptureMonitor.summary().startsWith("capture=idle"));

        RamblerCaptureMonitor.onSessionStart(10L);
        assertFalse(RamblerCaptureMonitor.shouldIgnoreSosForCurrentSession());
        assertNotNull(RamblerCaptureMonitor.actionableSilenceMessage());

        RamblerCaptureMonitor.onLevel(5);
        assertFalse(RamblerCaptureMonitor.shouldIgnoreSosForCurrentSession());
        assertNotNull(RamblerCaptureMonitor.actionableSilenceMessage());

        RamblerCaptureMonitor.onLevel(GboardRamblerAutoStopRuntime.SPEECH_LEVEL + 10);
        assertTrue(RamblerCaptureMonitor.shouldIgnoreSosForCurrentSession());
        assertNull(RamblerCaptureMonitor.actionableSilenceMessage());

        RamblerCaptureMonitor.onSessionEnd();
        assertFalse(RamblerCaptureMonitor.shouldIgnoreSosForCurrentSession());
        assertTrue(RamblerCaptureMonitor.summary().startsWith("capture=idle"));
    }

    @Test
    public void directCacheProbeTracksMultipleInstancesWithoutCopying() throws Exception {
        FakeAudioCache jetson = new FakeAudioCache();
        FakeAudioCache s3 = new FakeAudioCache();
        jetson.b.write(new byte[1200]);
        s3.c.write(new byte[4800]);
        RamblerCacheProbe.onAudioCacheReset(jetson, true);
        RamblerCacheProbe.onAudioCacheReset(s3, true);
        assertEquals(2, RamblerCacheProbe.snapshotCaches().size());
        assertTrue(RamblerCacheProbe.hasBufferedAudio());
        assertEquals(1200, jetson.b.size());
        assertEquals(4800, s3.c.size());
    }

    @Test
    public void reloadCancelFlagSuppressedOnlyWhileDictationActive() {
        assertEquals(Boolean.TRUE, RamblerEnhancementsSettings.override(
                "agentic_dictation_cancel_dictation_on_voice_unavailable_field", Boolean.TRUE));
        RamblerCaptureMonitor.onSessionStart(1L);
        assertEquals(Boolean.FALSE, RamblerEnhancementsSettings.override(
                "agentic_dictation_cancel_dictation_on_voice_unavailable_field", Boolean.TRUE));
        RamblerCaptureMonitor.onSessionEnd();
        assertEquals(Boolean.TRUE, RamblerEnhancementsSettings.override(
                "agentic_dictation_cancel_dictation_on_voice_unavailable_field", Boolean.TRUE));
    }

    @Test
    public void classifyAbortSeparatesSystemFromUserCancel() {
        assertEquals(RamblerTextPipeline.AbortReason.TRANSIENT_RELOAD_UNAVAILABLE,
                RamblerTextPipeline.classifyAbort("fiu.y<ffl.run<fmo.M<fnm.j"));
        assertEquals(RamblerTextPipeline.AbortReason.SYSTEM_DEACTIVATE,
                RamblerTextPipeline.classifyAbort("fiu.y<fiu.z<ffl.run"));
        assertEquals(RamblerTextPipeline.AbortReason.NO_SPEECH_DETECTED,
                RamblerTextPipeline.classifyAbort("fiu.y<feu.run"));
        assertEquals(RamblerTextPipeline.AbortReason.USER_EXPLICIT_CANCEL,
                RamblerTextPipeline.classifyAbort("fiu.y<fmo.onClick"));
    }

    @Test
    public void inactiveVoiceTextQueuesFinalSpanUnlessUserCancelled() {
        EditorInfo info = new EditorInfo();
        info.packageName = "com.openai.chatgpt";
        info.fieldId = 42;
        RamblerEditorSession.setStartedForTesting(info);
        RamblerTextPipeline.onVoiceStart();

        FakeVoiceText proto = new FakeVoiceText(Collections.singletonList(
                new FakeSpan("texto recuperado", true)));
        RamblerTextPipeline.onInactiveVoiceText(new Object(), proto);
        assertEquals("texto recuperado", RamblerTextPipeline.pendingLateTextForTesting());

        // Explicit user cancel clears and blocks late delivery.
        RamblerTextPipeline.cancel();
        assertNull(RamblerTextPipeline.pendingLateTextForTesting());
        RamblerTextPipeline.onInactiveVoiceText(new Object(), proto);
        assertNull(RamblerTextPipeline.pendingLateTextForTesting());
    }
}
