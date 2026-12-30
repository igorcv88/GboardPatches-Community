package dev.jason.gboardpatches.extension.rambler;

import android.content.Context;
import android.os.Bundle;
import android.text.InputType;
import android.view.inputmethod.EditorInfo;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import dev.jason.gboardpatches.extension.flagsettings.GboardFlagRuntimeContext;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, manifest = Config.NONE)
public final class RamblerRecoveryRuntimeTest {
    @SuppressWarnings("unused")
    private static final class FakeAudioCache {
        private volatile ByteArrayOutputStream b = new ByteArrayOutputStream();
        private volatile ByteArrayOutputStream c = new ByteArrayOutputStream();
    }

    @SuppressWarnings("unused")
    private static final class FakeKeyData {
        final int c;

        FakeKeyData(int keyCode) {
            this.c = keyCode;
        }
    }

    @SuppressWarnings("unused")
    private static final class FakeEvent {
        final FakeKeyData[] b;

        FakeEvent(int keyCode) {
            this.b = new FakeKeyData[]{new FakeKeyData(keyCode)};
        }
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

    private Context appContext;

    @Before
    public void setUp() {
        appContext = RuntimeEnvironment.getApplication();
        GboardFlagRuntimeContext.resetForTesting();
        RamblerCaptureMonitor.resetForTesting();
        RamblerCacheProbe.resetForTesting();
        RamblerTextPipeline.resetForTesting();
        RamblerEditorSession.resetForTesting();
        RamblerRecoveryRuntime.resetForTesting();
    }

    @After
    public void tearDown() {
        RamblerRecoveryRuntime.resetForTesting();
    }

    private static EditorInfo normalEditor(String pkg, int fieldId) {
        EditorInfo info = new EditorInfo();
        info.packageName = pkg;
        info.fieldId = fieldId;
        info.inputType = InputType.TYPE_CLASS_TEXT;
        return info;
    }

    @Test
    public void involuntaryAbortDetachesAudioAndRecoversIntoPendingSlotWhenEditorChanged() throws Exception {
        EditorInfo origin = normalEditor("com.openai.chatgpt", 10);
        RamblerEditorSession.setStartedForTesting(origin);
        RamblerTextPipeline.onVoiceStart();
        RamblerCaptureMonitor.onLevel(GboardRamblerAutoStopRuntime.SPEECH_LEVEL + 10);

        Bundle sessionBundle = new Bundle();
        sessionBundle.putString("bcp-47", "pt-BR");
        RamblerRecoveryRuntime.onSessionBundleBuilt(new Object(), new Object(), sessionBundle);

        FakeAudioCache cache = new FakeAudioCache();
        cache.b.write(new byte[]{1, 2, 3, 4});
        cache.c.write(new byte[4096]);
        RamblerCacheProbe.onAudioCacheReset(cache, true);

        AtomicBoolean launched = new AtomicBoolean(false);
        RamblerRecoveryRuntime.setHeadlessLauncherForTesting((ticket, s3, lite) -> {
            launched.set(true);
            assertEquals(4, s3.length);
            assertEquals(4096, lite.length);
            return true;
        });

        // Involuntary abort (e.g. keyboard closed) opens ticket; Lslz.c() detaches audio and launches.
        RamblerRecoveryRuntime.onBeforeVoiceAbort(new Object());
        assertNotNull(RamblerRecoveryRuntime.activeTicketForTesting());
        assertEquals(RamblerRecoveryRuntime.State.PENDING_BUFFER_DETACH,
                RamblerRecoveryRuntime.activeTicketForTesting().state);

        RamblerCacheProbe.onAudioCacheClear(cache);
        assertTrue(launched.get());
        assertEquals(RamblerRecoveryRuntime.State.RECOGNIZING_HEADLESS,
                RamblerRecoveryRuntime.activeTicketForTesting().state);

        // User switched to another conversation/app -> surrounding text must be suppressed.
        RamblerEditorSession.bumpStartInputSeqForTesting();
        RamblerRecoveryRuntime.setHeadlessThreadActiveForTesting(true);
        try {
            assertTrue(RamblerRecoveryRuntime.shouldSuppressSurroundingTextForHeadlessRecovery());
        } finally {
            RamblerRecoveryRuntime.setHeadlessThreadActiveForTesting(false);
        }

        // Recovered final transcript arrives -> consumed before ai(), published to pending slot (no auto-commit).
        FakeVoiceText proto = new FakeVoiceText(Collections.singletonList(
                new FakeSpan("Texto recuperado com sucesso", true)));
        assertTrue(RamblerRecoveryRuntime.onInterceptVoiceText(new Object(), proto));

        RamblerRecoveryRuntime.PendingRecoverySlot slot = RamblerRecoveryRuntime.pendingSlot();
        assertNotNull(slot);
        assertEquals(RamblerRecoveryRuntime.State.RECOVERED_AWAITING_USER, slot.state);
        assertEquals("Texto recuperado com sucesso", slot.text);
        assertEquals("com.openai.chatgpt", slot.originPackage);
    }

    @Test
    public void largePcmSpillsToNoBackupDirAndCleansUpDeterministically() throws Exception {
        RamblerRecoveryRuntime.setPcmRamThresholdForTesting(1024);
        EditorInfo origin = normalEditor("com.whatsapp", 7);
        RamblerEditorSession.setStartedForTesting(origin);
        RamblerTextPipeline.onVoiceStart();
        RamblerCaptureMonitor.onLevel(GboardRamblerAutoStopRuntime.SPEECH_LEVEL + 5);

        FakeAudioCache cache = new FakeAudioCache();
        cache.b.write(new byte[64]);
        cache.c.write(new byte[2048]);
        RamblerCacheProbe.onAudioCacheReset(cache, true);

        RamblerRecoveryRuntime.setNetworkAvailableForTesting(Boolean.TRUE);
        RamblerRecoveryRuntime.setHeadlessLauncherForTesting((ticket, s3, lite) -> {
            assertTrue(ticket.audio.hasSpillFile());
            File spill = ticket.audio.spillFile();
            assertNotNull(spill);
            assertTrue(spill.isFile());
            assertTrue(spill.getParentFile().getName().equals(RamblerRecoveryRuntime.SPILL_DIR_NAME));
            assertEquals(2048L, spill.length());
            return true;
        });

        RamblerRecoveryRuntime.onBeforeVoiceAbort(new Object());
        RamblerCacheProbe.onAudioCacheClear(cache);

        File spillFile = RamblerRecoveryRuntime.activeTicketForTesting().audio.spillFile();
        assertNotNull(spillFile);
        assertTrue(spillFile.exists());

        // Explicit X cancel (-10066) must immediately delete spill file and discard ticket.
        RamblerRecoveryRuntime.onVoiceConsumeKeyEvent(new Object(), new FakeEvent(RamblerRecoveryRuntime.KEYCODE_RAMBLE_CLOSE));
        assertNull(RamblerRecoveryRuntime.activeTicketForTesting());
        assertFalse(spillFile.exists());
    }

    @Test
    public void sensitivePasswordFieldRetainsNothing() throws Exception {
        EditorInfo password = new EditorInfo();
        password.packageName = "com.bank.app";
        password.inputType = InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD;
        RamblerEditorSession.setStartedForTesting(password);
        RamblerTextPipeline.onVoiceStart();
        RamblerCaptureMonitor.onLevel(GboardRamblerAutoStopRuntime.SPEECH_LEVEL + 10);

        RamblerRecoveryRuntime.onBeforeVoiceAbort(new Object());
        assertNull(RamblerRecoveryRuntime.activeTicketForTesting());
        assertNull(RamblerRecoveryRuntime.pendingSlot());
    }

    @Test
    public void networkErrorKeepsAudioForManualRetry() throws Exception {
        EditorInfo origin = normalEditor("com.openai.chatgpt", 12);
        RamblerEditorSession.setStartedForTesting(origin);
        RamblerTextPipeline.onVoiceStart();
        RamblerCaptureMonitor.onLevel(GboardRamblerAutoStopRuntime.SPEECH_LEVEL + 15);

        FakeAudioCache cache = new FakeAudioCache();
        cache.b.write(new byte[]{9, 8, 7});
        cache.c.write(new byte[1024]);
        RamblerCacheProbe.onAudioCacheReset(cache, true);

        AtomicInteger launches = new AtomicInteger(0);
        RamblerRecoveryRuntime.setHeadlessLauncherForTesting((ticket, s3, lite) -> {
            launches.incrementAndGet();
            return true;
        });

        RamblerRecoveryRuntime.onBeforeVoiceAbort(new Object());
        RamblerCacheProbe.onAudioCacheClear(cache);
        assertEquals(1, launches.get());

        // Headless recognition fails due to network error -> RETRY_AVAILABLE.
        assertTrue(RamblerRecoveryRuntime.onInterceptVoiceError(new Object(), "NETWORK_ERROR"));
        RamblerRecoveryRuntime.PendingRecoverySlot slot = RamblerRecoveryRuntime.pendingSlot();
        assertNotNull(slot);
        assertEquals(RamblerRecoveryRuntime.State.RETRY_AVAILABLE, slot.state);

        // User taps "Tentar novamente" -> re-launches headless recognition with preserved audio.
        assertTrue(RamblerRecoveryRuntime.retryPendingRecovery());
        assertEquals(2, launches.get());
    }

    @Test
    public void editorExitBeforeResetAndAbortLaunchesOnlyOnce() throws Exception {
        RamblerEditorSession.setStartedForTesting(normalEditor("origin", 1));
        RamblerTextPipeline.onVoiceStart();
        FakeAudioCache cache = new FakeAudioCache();
        RamblerCacheProbe.onAudioCacheReset(cache, true);
        cache.c.write(new byte[32000]);
        AtomicInteger launches = new AtomicInteger();
        RamblerRecoveryRuntime.setHeadlessLauncherForTesting((ticket, server, pcm) -> {
            launches.incrementAndGet();
            assertEquals(32000, pcm.length);
            return true;
        });
        RamblerRecoveryRuntime.onEditorLeaving();
        RamblerRecoveryRuntime.onEditorLeaving();
        RamblerCacheProbe.onAudioCacheReset(cache, true);
        cache.c.reset();
        RamblerCacheProbe.onAudioCacheClear(cache);
        RamblerRecoveryRuntime.onBeforeVoiceAbort(new Object());
        assertEquals(1, launches.get());
        RamblerEditorSession.setStartedForTesting(normalEditor("other", 2));
        assertTrue(RamblerRecoveryRuntime.onInterceptVoiceText(new Object(),
                new FakeVoiceText(Collections.singletonList(new FakeSpan("ditado", true)))));
        assertEquals("origin", RamblerRecoveryRuntime.pendingSlot().originPackage);
        assertEquals("ditado", RamblerRecoveryRuntime.pendingSlot().text);
    }

    @Test
    public void missingAudioKeepsPartialAsDraft() {
        RamblerEditorSession.setStartedForTesting(normalEditor("origin", 1));
        RamblerTextPipeline.onVoiceStart();
        assertFalse(RamblerRecoveryRuntime.onInterceptVoiceText(new Object(),
                new FakeVoiceText(Collections.singletonList(new FakeSpan("rascunho", false)))));
        RamblerRecoveryRuntime.onEditorLeaving();
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(
                RamblerRecoveryRuntime.WATCHDOG_DELAY_MS + 10, java.util.concurrent.TimeUnit.MILLISECONDS);
        assertEquals("rascunho", RamblerRecoveryRuntime.pendingSlot().text);
    }

    @Test
    public void explicitCancelBeforeExitDoesNotRecover() {
        RamblerEditorSession.setStartedForTesting(normalEditor("origin", 1));
        RamblerTextPipeline.onVoiceStart();
        RamblerRecoveryRuntime.markExplicitUserCancel(RamblerCaptureMonitor.currentGeneration(), "test");
        RamblerRecoveryRuntime.onEditorLeaving();
        assertNull(RamblerRecoveryRuntime.activeTicketForTesting());
        assertNull(RamblerRecoveryRuntime.pendingSlot());
    }

    @Test
    public void overlapNeverPassesEitherResultToNewEditor() throws Exception {
        for (boolean oldFirst : new boolean[]{true, false}) {
            RamblerRecoveryRuntime.resetForTesting();
            java.util.concurrent.atomic.AtomicLong now = new java.util.concurrent.atomic.AtomicLong(1);
            RamblerRecoveryRuntime.setClockForTesting(now::get);
            RamblerEditorSession.setStartedForTesting(normalEditor("first", 10));
            RamblerTextPipeline.onVoiceStart();
            Object sharedExtension = new Object();
            FakeAudioCache cache = new FakeAudioCache();
            RamblerCacheProbe.onAudioCacheReset(cache, true);
            cache.c.write(new byte[32000]);
            RamblerRecoveryRuntime.setHeadlessLauncherForTesting((t, s3, pcm) -> true);
            RamblerRecoveryRuntime.onBeforeVoiceAbort(sharedExtension);
            RamblerCacheProbe.onAudioCacheClear(cache);
            RamblerEditorSession.setStartedForTesting(normalEditor("second", 20));
            RamblerTextPipeline.onVoiceStart();
            assertEquals(RamblerRecoveryRuntime.State.RETRY_AVAILABLE,
                    RamblerRecoveryRuntime.pendingSlot().state);
            FakeVoiceText old = new FakeVoiceText(Collections.singletonList(new FakeSpan("old", true)));
            FakeVoiceText live = new FakeVoiceText(Collections.singletonList(new FakeSpan("live", true)));
            assertTrue(RamblerRecoveryRuntime.onInterceptVoiceText(sharedExtension, oldFirst ? old : live));
            now.addAndGet(RamblerRecoveryRuntime.RECOGNITION_TIMEOUT_MS + 1);
            assertTrue(RamblerRecoveryRuntime.onInterceptVoiceText(sharedExtension, oldFirst ? live : old));
            RamblerTextPipeline.onVoiceStart();
            assertFalse(RamblerRecoveryRuntime.onInterceptVoiceText(sharedExtension, live));
        }
    }

    public interface StatsListener { void accept(Object stats); }

    public static final class Batch implements Runnable {
        final Object session;
        final int mode;
        Batch(FakeAudioCache owner, byte[] s3, byte[] pcm, Object session, StatsListener listener, int mode) {
            this.session = session;
            this.mode = mode;
        }
        @Override public void run() {}
    }

    @Test
    public void real1883ErasedBundleConstructorIsCallable() {
        String previous = RamblerDynamicConfig.BATCH_RECOGNIZER_RUNNABLE_CLASS;
        try {
            RamblerDynamicConfig.BATCH_RECOGNIZER_RUNNABLE_CLASS = Batch.class.getName();
            Bundle data = new Bundle();
            data.putString("language", "pt-BR");
            Batch batch = (Batch) RamblerRecoveryRuntime.createBatchRecognizerRunnable(
                    new FakeAudioCache(), new byte[12], new byte[64], data);
            assertNotNull(batch);
            assertEquals(1, batch.mode);
            assertEquals("pt-BR", ((Bundle) batch.session).getString("language"));
        } finally {
            RamblerDynamicConfig.BATCH_RECOGNIZER_RUNNABLE_CLASS = previous;
        }
    }

    @Test
    @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
    public void bannerAddsOnlyItsOwnTouchArea() {
        android.inputmethodservice.InputMethodService.Insets insets =
                new android.inputmethodservice.InputMethodService.Insets();
        insets.touchableInsets = android.inputmethodservice.InputMethodService.Insets.TOUCHABLE_INSETS_VISIBLE;
        insets.visibleTopInsets = 900;
        RamblerRecoveryRuntime.includeBanner(insets, new android.graphics.Rect(20, 40, 980, 120), 1000, 1600);
        assertTrue(insets.touchableRegion.contains(500, 60));
        assertFalse(insets.touchableRegion.contains(500, 600));
        assertTrue(insets.touchableRegion.contains(500, 1200));
        assertEquals(900, insets.visibleTopInsets);
    }

    @Test
    public void resumeButtonOpensOverTheInputFieldAtTheCaret() {
        android.graphics.Point window = new android.graphics.Point(0, 100);
        android.graphics.Rect caret = new android.graphics.Rect(400, 900, 400, 940);
        // Field top 880 on screen, 14px bar clearance, 120x48px button, window 100px down.
        assertEquals(new android.graphics.Point(340, 718), RamblerRecoveryRuntime.buttonPosition(
                caret, 880, 120, 48, window, 1000, 1000, 8, 1f));
        // A caret at the start of the line keeps the button inside the screen margin.
        assertEquals(8, RamblerRecoveryRuntime.buttonPosition(
                new android.graphics.Rect(20, 900, 20, 940), 880, 120, 48, window, 1000, 1000, 8, 1f).x);
    }

    @Test
    public void resumeButtonFallsBackToTheKeyboardEdge() {
        android.graphics.Point window = new android.graphics.Point(0, 100);
        android.graphics.Point docked = new android.graphics.Point(440, 944);
        assertEquals(docked, RamblerRecoveryRuntime.buttonPosition(null, null, 120, 48, window, 1000, 1000, 8, 1f));
        // No room above the field inside the keyboard window.
        assertEquals(docked, RamblerRecoveryRuntime.buttonPosition(
                new android.graphics.Rect(400, 110, 400, 150), 105, 120, 48, window, 1000, 1000, 8, 1f));
    }

    @Test
    public void bannerSitsRightAboveTheKeyboard() {
        android.inputmethodservice.InputMethodService.Insets insets =
                new android.inputmethodservice.InputMethodService.Insets();
        insets.touchableInsets = android.inputmethodservice.InputMethodService.Insets.TOUCHABLE_INSETS_VISIBLE;
        insets.contentTopInsets = 900;
        insets.visibleTopInsets = 900;
        int top = RamblerRecoveryRuntime.keyboardTop(insets, 1600, 40);
        assertEquals(900, top);
        assertEquals(780, RamblerRecoveryRuntime.bannerTop(top, 100, 20));
        // Keyboard hidden: stay above the navigation bar, never outside the window.
        insets.contentTopInsets = 1600;
        insets.visibleTopInsets = 1600;
        assertEquals(1560, RamblerRecoveryRuntime.keyboardTop(insets, 1600, 40));
        assertEquals(0, RamblerRecoveryRuntime.bannerTop(60, 100, 20));
    }

    @Test
    public void nextInterruptedDictationKeepsOlderAudioRetryable() throws Exception {
        RamblerRecoveryRuntime.setHeadlessLauncherForTesting((t, s3, pcm) -> false);
        for (int id = 1; id <= 2; id++) {
            RamblerEditorSession.setStartedForTesting(normalEditor("app" + id, id));
            RamblerTextPipeline.onVoiceStart();
            FakeAudioCache cache = new FakeAudioCache();
            RamblerCacheProbe.onAudioCacheReset(cache, true);
            cache.c.write(new byte[32000]);
            RamblerRecoveryRuntime.onEditorLeaving();
            RamblerCacheProbe.onAudioCacheClear(cache);
            RamblerTextPipeline.onVoiceStop();
            assertEquals("app" + id, RamblerRecoveryRuntime.pendingSlot().originPackage);
        }
        RamblerRecoveryRuntime.discardPending();
        assertEquals("app1", RamblerRecoveryRuntime.pendingSlot().originPackage);
        assertEquals(32000, RamblerRecoveryRuntime.activeTicketForTesting().audio.pcmLength());
    }

    public static class ReturningIme extends android.inputmethodservice.InputMethodService {
        EditorInfo info = normalEditor("com.openai.chatgpt", -1);
        boolean visible;
        int commits;
        final android.view.inputmethod.InputConnection connection =
                new android.view.inputmethod.BaseInputConnection(new android.view.View(
                        RuntimeEnvironment.getApplication()), false) {
                    @Override public boolean commitText(CharSequence text, int cursor) {
                        commits++;
                        return true;
                    }
                };
        @Override public boolean isInputViewShown() { return visible; }
        @Override public EditorInfo getCurrentInputEditorInfo() { return info; }
        @Override public android.view.inputmethod.InputConnection getCurrentInputConnection() { return connection; }
    }

    private ReturningIme recoverHidden() {
        ReturningIme ime = org.robolectric.Robolectric.buildService(ReturningIme.class).create().get();
        RamblerEditorSession.setServiceForTesting(ime);
        RamblerTextPipeline.onVoiceStart();
        RamblerRecoveryRuntime.onEditorLeaving();
        assertTrue(RamblerRecoveryRuntime.onInterceptVoiceText(new Object(),
                new FakeVoiceText(Collections.singletonList(new FakeSpan("texto", true)))));
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
        assertEquals(0, ime.commits);
        assertNotNull(RamblerRecoveryRuntime.pendingSlot());
        ime.visible = true;
        return ime;
    }

    @Test public void reopeningSameBindingDeliversExactlyOnce() {
        ReturningIme ime = recoverHidden();
        RamblerEditorSession.onInputViewStarted(ime);
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
        assertEquals(1, ime.commits);
        assertNull(RamblerRecoveryRuntime.pendingSlot());
        assertFalse(RamblerRecoveryRuntime.insertPendingHere());
    }

    @Test public void identicalMetadataAfterRebindRequiresExplicitInsertion() {
        ReturningIme ime = recoverHidden();
        RamblerRecoveryRuntime.onBindingChanged();
        RamblerEditorSession.onInputViewStarted(ime);
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
        assertEquals(0, ime.commits);
        ime.info = normalEditor("other", -1);
        assertFalse(RamblerRecoveryRuntime.insertPendingHere());
        ime.info = normalEditor("com.openai.chatgpt", -1);
        ime.info.imeOptions = EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING;
        assertFalse(RamblerRecoveryRuntime.insertPendingHere());
        ime.info.imeOptions = 0;
        assertTrue(RamblerRecoveryRuntime.insertPendingHere());
        assertEquals(1, ime.commits);
    }

    @Test public void clipboardReadyBeforeShowingKeyboardAndResumeAppendsOnce() {
        ReturningIme ime = recoverHidden();
        android.content.ClipboardManager clipboard = ime.getSystemService(android.content.ClipboardManager.class);
        assertEquals("texto", clipboard.getPrimaryClip().getItemAt(0).getText().toString());
        RamblerRecoveryRuntime.PendingRecoverySlot slot = RamblerRecoveryRuntime.pendingSlot();
        assertTrue(slot.copied);
        RamblerTextPipeline.onVoiceStop();
        AtomicInteger starts = new AtomicInteger();
        RamblerRecoveryRuntime.resumeHere(ime, slot, stillWanted -> starts.incrementAndGet());
        assertEquals(1, ime.commits);
        assertEquals(0, starts.get());
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
        assertEquals(1, starts.get());
        assertNull(RamblerRecoveryRuntime.pendingSlot());
    }

    @Test public void changingFieldAfterResumeTapPreventsMicStart() {
        ReturningIme ime = recoverHidden();
        RamblerTextPipeline.onVoiceStop();
        AtomicInteger starts = new AtomicInteger();
        RamblerRecoveryRuntime.resumeHere(ime, RamblerRecoveryRuntime.pendingSlot(), stillWanted -> starts.incrementAndGet());
        RamblerRecoveryRuntime.onBindingChanged();
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
        assertEquals(1, ime.commits);
        assertEquals(0, starts.get());
    }
}
