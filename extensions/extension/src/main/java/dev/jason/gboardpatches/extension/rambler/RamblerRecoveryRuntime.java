package dev.jason.gboardpatches.extension.rambler;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.Point;
import android.graphics.Rect;
import android.graphics.Region;
import android.inputmethodservice.InputMethodService;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.inputmethod.CursorAnchorInfo;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.widget.FrameLayout;
import android.widget.Toast;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.lang.ref.WeakReference;
import java.lang.reflect.Array;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.lang.reflect.Proxy;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.LongSupplier;

import dev.jason.gboardpatches.extension.frostedglass.FrostedPanel;

/**
 * Headless audio recovery coordinator for Gboard Rambler dictation (P0-A).
 *
 * <p>Preserves drained S3 Opus and Jetson Lite PCM audio streams synchronously inside
 * {@code Lslz;->c()V} immediately before Gboard clears them, re-runs Gboard's own
 * {@code Lfkg} batch recognizer on {@code Lfjh.d} without depending on the original editor
 * remaining active, saves every recovered transcript to {@link VoiceHistory}, and enforces
 * strict live-{@link InputConnection} continuity so text is never auto-committed into another
 * app or another chat conversation.</p>
 */
public final class RamblerRecoveryRuntime {
    static final int KEYCODE_RAMBLE_CLOSE = -10066; // -0x2752
    static final int DEFAULT_PCM_RAM_THRESHOLD_BYTES = 16 * 1024 * 1024; // 16 MB (~8.7 min)
    static final int MIN_RECOVERABLE_PCM_BYTES = 32_000; // ~1 s of 16 kHz 16-bit mono PCM
    static final long RECOGNITION_TIMEOUT_MS = 120_000L;
    static final long WATCHDOG_DELAY_MS = 1_200L;
    static final long TICKET_TTL_MS = 30L * 60L * 1000L;
    static final String SPILL_DIR_NAME = "rambler_recovery_tmp";
    private static final String BANNER_TAG = "community_rambler_recovery_banner";
    private static final int BANNER_GAP_DP = 8;

    public enum State {
        PENDING_BUFFER_DETACH,
        RECOGNIZING_HEADLESS,
        RECOVERED_AWAITING_USER,
        AUTO_COMMITTED,
        RETRY_AVAILABLE,
        CANCELLED_OR_CLEANED
    }

    static final class AudioPayload {
        private byte[] s3OpusBytes;
        private byte[] pcmRamBytes;
        private File pcmSpillFile;
        private final int pcmLengthBytes;

        AudioPayload(byte[] s3OpusBytes, byte[] pcmRamBytes, File pcmSpillFile, int pcmLengthBytes) {
            this.s3OpusBytes = s3OpusBytes;
            this.pcmRamBytes = pcmRamBytes;
            this.pcmSpillFile = pcmSpillFile;
            this.pcmLengthBytes = pcmLengthBytes;
        }

        int s3Length() {
            return s3OpusBytes == null ? 0 : s3OpusBytes.length;
        }

        int pcmLength() {
            return pcmLengthBytes;
        }

        boolean hasSpillFile() {
            return pcmSpillFile != null;
        }

        File spillFile() {
            return pcmSpillFile;
        }

        boolean hasAnyAudio() {
            return s3Length() > 0 || pcmLengthBytes > 0;
        }

        synchronized byte[] s3Bytes() {
            return s3OpusBytes;
        }

        synchronized byte[] loadPcmBytesOnDemand() {
            if (pcmRamBytes != null) {
                return pcmRamBytes;
            }
            if (pcmSpillFile == null || !pcmSpillFile.isFile()) {
                return null;
            }
            try (BufferedInputStream in = new BufferedInputStream(new FileInputStream(pcmSpillFile))) {
                ByteArrayOutputStream out = new ByteArrayOutputStream(
                        Math.max(1024, (int) Math.min(pcmSpillFile.length(), 64L * 1024L * 1024L)));
                byte[] buf = new byte[16 * 1024];
                int n;
                while ((n = in.read(buf)) > 0) {
                    out.write(buf, 0, n);
                }
                return out.toByteArray();
            } catch (Throwable ignored) {
                return null;
            }
        }

        synchronized void release() {
            if (s3OpusBytes != null) {
                Arrays.fill(s3OpusBytes, (byte) 0);
                s3OpusBytes = null;
            }
            if (pcmRamBytes != null) {
                Arrays.fill(pcmRamBytes, (byte) 0);
                pcmRamBytes = null;
            }
            if (pcmSpillFile != null) {
                try {
                    if (pcmSpillFile.exists()) {
                        //noinspection ResultOfMethodCallIgnored
                        pcmSpillFile.delete();
                    }
                } catch (Throwable ignored) {
                }
                pcmSpillFile = null;
            }
        }
    }

    static final class RecoveryTicket {
        final long sessionGen;
        final WeakReference<Object> fiuRef;
        final Object fjhRef;
        final Bundle sessionBundle;
        final RamblerEditorSession.Identity originIdentity;
        final WeakReference<InputConnection> originIcRef;
        final long originBindingId;
        final long createdElapsedMs;
        volatile String lastPartialText;
        volatile AudioPayload audio;
        volatile State state;
        volatile int attempt;
        boolean autoAttempted;
        final VoiceHistory.Draft draft = new VoiceHistory.Draft();

        RecoveryTicket(
                long sessionGen,
                Object fiu,
                Object fjh,
                Bundle sessionBundle,
                RamblerEditorSession.Identity originIdentity,
                InputConnection originIc,
                long originBindingId,
                String lastPartialText,
                long createdElapsedMs) {
            this.sessionGen = sessionGen;
            this.fiuRef = new WeakReference<>(fiu);
            this.fjhRef = fjh;
            this.sessionBundle = sessionBundle == null ? new Bundle() : new Bundle(sessionBundle);
            this.originIdentity = originIdentity;
            this.originIcRef = new WeakReference<>(originIc);
            this.originBindingId = originBindingId;
            this.lastPartialText = lastPartialText;
            this.createdElapsedMs = createdElapsedMs;
            this.state = State.PENDING_BUFFER_DETACH;
        }
    }

    public static final class PendingRecoverySlot {
        public final long sessionGen;
        public final State state;
        public final String text;
        public final String originPackage;
        public final long timestampMs;
        volatile boolean copied;

        PendingRecoverySlot(long sessionGen, State state, String text, String originPackage, long timestampMs) {
            this.sessionGen = sessionGen;
            this.state = state;
            this.text = text;
            this.originPackage = originPackage;
            this.timestampMs = timestampMs;
        }
    }

    interface HeadlessLauncher {
        boolean launch(RecoveryTicket ticket, byte[] s3Bytes, byte[] liteBytes);
    }

    private static final Object LOCK = new Object();
    private static final AtomicBoolean COLD_START_CLEANED = new AtomicBoolean(false);
    private static final ThreadLocal<Boolean> HEADLESS_THREAD_ACTIVE = new ThreadLocal<>();

    private static volatile int pcmRamThresholdBytes = DEFAULT_PCM_RAM_THRESHOLD_BYTES;
    private static volatile LongSupplier clock = RamblerRecoveryRuntime::defaultElapsedRealtime;
    private static volatile HeadlessLauncher testLauncher;
    private static volatile Boolean testNetworkAvailable;

    // Session snapshot captured at Lfiu.u(Lkts;)Bundle
    private static volatile Bundle lastSessionBundle;
    private static volatile WeakReference<Object> lastFiuRef = new WeakReference<>(null);
    private static volatile WeakReference<InputConnection> lastOriginIcRef = new WeakReference<>(null);
    private static final java.util.concurrent.atomic.AtomicLong binding = new java.util.concurrent.atomic.AtomicLong();
    public static void onBindingChanged() {
        binding.incrementAndGet();
        dismissBannerOnMain();
    }

    private static volatile long lastOriginBindingId = -1L;
    private static volatile RamblerEditorSession.Identity lastOriginIdentity;
    private static volatile String lastObservedPartialText;
    // Native callbacks carry no verified request id. Never guess the owner by arrival order.
    private static volatile long ambiguousUntil;
    private static volatile boolean manualOnly;
    private static volatile long leavingGen = -1L;
    private static volatile long activeSessionGen = 0L;

    // Explicit X cancel & anti-duplication guards
    private static volatile long explicitUserCancelGen = -1L;
    private static volatile long lastCommittedOrRecoveredGen = -1L;
    private static volatile long lastHistorySavedGen = -1L;

    // Active recovery ticket & user-facing pending slot
    private static volatile RecoveryTicket activeTicket;
    private static final java.util.ArrayDeque<RecoveryTicket> queuedRetries = new java.util.ArrayDeque<>();
    private static final int MAX_QUEUED_RETRIES = 4;
    private static volatile PendingRecoverySlot pendingSlot;
    private static volatile Runnable pendingWatchdog;
    private static volatile WeakReference<View> activeBannerView = new WeakReference<>(null);
    /** Caret and field top on screen while the button is shown; main thread only. */
    private static Rect anchorCaret;
    private static Integer anchorFieldTop;

    // Cached reflection handles for Lfjh / Lfkg / Lfkz
    private static volatile Field cachedFjhField;
    private static volatile Field cachedExecutorField;
    private static volatile Constructor<?> cachedBatchCtor;
    private static volatile Object cachedNoOpListener;

    private RamblerRecoveryRuntime() {
    }

    // ------------------------------------------------------------------ lifecycle & ABI hooks

    static void onVoiceStart(long gen, RamblerEditorSession.Identity origin) {
        ensureColdStartCleanup(RamblerEnhancementsSettings.context());
        synchronized (LOCK) {
            if (activeTicket != null && activeTicket.state == State.PENDING_BUFFER_DETACH) {
                finishWithoutAudio(activeTicket);
            }
            // A new live recording shares the native callback. Park the previous audio
            // for manual retry rather than consuming the new session's final result.
            if (activeTicket != null && activeTicket.state == State.RECOGNIZING_HEADLESS) {
                ambiguousUntil = clock.getAsLong() + RECOGNITION_TIMEOUT_MS;
                onInterceptVoiceError(activeTicket.fiuRef.get(), "new-recording");
            }
            manualOnly = clock.getAsLong() < ambiguousUntil;
            activeSessionGen = gen;
            lastObservedPartialText = null;
            lastOriginIdentity = origin;
            lastOriginIcRef = new WeakReference<>(null);
            InputMethodService ims = RamblerEditorSession.currentService();
            if (ims != null) {
                try {
                    lastOriginIcRef = new WeakReference<>(ims.getCurrentInputConnection());
                } catch (Throwable ignored) {
                }
            }
            lastOriginBindingId = binding.get();
        }
    }

    static void onNormalCommit(long gen) {
        synchronized (LOCK) {
            lastCommittedOrRecoveredGen = gen;
            if (activeTicket != null && activeTicket.sessionGen == gen) {
                cancelTicketLocked("normal-commit");
            }
        }
    }

    static boolean isExplicitUserCancel(long gen) {
        return explicitUserCancelGen == gen;
    }

    /**
     * Hook: exit of {@code Lfiu;->u(Lkts;)Landroid/os/Bundle;}.
     * A delayed bundle must never rebind the recording to a newly focused editor.
     */
    public static void onSessionBundleBuilt(Object fiu, Object kts, Bundle bundle) {
        try {
            ensureColdStartCleanup(RamblerEnhancementsSettings.context());
            if (bundle == null) return;
            Bundle copy = new Bundle(bundle);
            synchronized (LOCK) {
                lastSessionBundle = copy;
                if (fiu != null) {
                    lastFiuRef = new WeakReference<>(fiu);
                }
            }
        } catch (Throwable ignored) {
        }
    }

    /**
     * Hook: entry of {@code Lfiu;->m(Lojj;)Z}.
     * Detects explicit close-button ({@code X}, keycode {@code -10066}) and immediately
     * invalidates any pending tickets, retries, and audio buffers.
     */
    public static void onVoiceConsumeKeyEvent(Object fiu, Object event) {
        try {
            if (event == null) return;
            if (containsKeyCode(event, KEYCODE_RAMBLE_CLOSE)) {
                markExplicitUserCancel(activeSessionGen, "keycode-10066");
            }
        } catch (Throwable ignored) {
        }
    }

    static void markExplicitUserCancel(long gen, String source) {
        synchronized (LOCK) {
            explicitUserCancelGen = gen;
            lastObservedPartialText = null;
            if (activeTicket != null && activeTicket.sessionGen == gen) {
                cancelTicketLocked("explicit-user-cancel:" + source);
                pendingSlot = null;
                restoreRetryLocked();
            }
        }
        dismissBannerOnMain();
        RamblerEditorSession.log("recovery explicit-cancel gen=" + gen + " source=" + source);
    }

    /** Entry of IME teardown, before native clear/abort. Multiple callbacks share one ticket. */
    public static void onEditorLeaving() {
        try {
            long gen = activeSessionGen;
            if (gen <= 0 || !RamblerCaptureMonitor.isActiveFor(gen)
                    || gen == lastCommittedOrRecoveredGen || gen == explicitUserCancelGen) return;
            leavingGen = gen;
            onBeforeVoiceAbort(null);
        } catch (Throwable ignored) {
            // Never interrupt the IME lifecycle.
        }
    }

    /**
     * Hook: prologue index 0 of {@code Lfiu;->y()V} (abortVoiceSession).
     * Creates a {@link RecoveryTicket} when the abort is involuntary, non-sensitive/non-incognito,
     * and audio/speech was captured.
     */
    public static void onBeforeVoiceAbort(Object fiu) {
        try {
            if (!RamblerEnhancementsSettings.enabled("retry", true)) {
                return;
            }
            long gen = activeSessionGen;
            if (explicitUserCancelGen == gen) {
                synchronized (LOCK) {
                    if (activeTicket != null && activeTicket.sessionGen == gen) cancelTicketLocked("already-explicit-cancel");
                }
                return;
            }
            String via = callerSummary();
            if (leavingGen != gen && isExplicitCloseCaller(via)) {
                markExplicitUserCancel(gen, "stack:" + via);
                return;
            }

            Context ctx = RamblerEnhancementsSettings.context();
            RamblerEditorSession.Identity origin = lastOriginIdentity != null
                    ? lastOriginIdentity : RamblerEditorSession.current();
            EditorInfo originInfo = origin == null ? null : origin.info;
            if (gen <= 0 || originInfo == null || RamblerEditorSession.isSensitiveOrIncognito(originInfo, ctx)) {
                RamblerEditorSession.log("recovery skipped gen=" + gen + " reason=sensitive-or-incognito");
                return;
            }

            boolean monitorActive = RamblerCaptureMonitor.isActive();
            boolean hasSpeech = RamblerCaptureMonitor.maxLevel() > 0
                    || RamblerCaptureMonitor.shouldIgnoreSosForCurrentSession();
            int pcmBytes = RamblerCacheProbe.totalBufferedPcmBytes();
            boolean hasAudio = RamblerCacheProbe.hasBufferedAudio();
            RamblerTextPipeline.AbortReason reason = RamblerTextPipeline.classifyAbort(via);

            if (reason == RamblerTextPipeline.AbortReason.NO_SPEECH_DETECTED
                    && !hasSpeech && pcmBytes < MIN_RECOVERABLE_PCM_BYTES) {
                RamblerEditorSession.log("recovery skipped gen=" + gen + " reason=silent-no-speech");
                return;
            }
            if (!monitorActive && !hasAudio && !hasSpeech && lastObservedPartialText == null) {
                return;
            }
            if (lastCommittedOrRecoveredGen == gen) {
                return;
            }

            Object targetFiu = fiu != null ? fiu : lastFiuRef.get();
            Object fjh = resolveFjhFromFiu(targetFiu);
            RecoveryTicket ticket;
            synchronized (LOCK) {
                if (gen != activeSessionGen || explicitUserCancelGen == gen || lastCommittedOrRecoveredGen == gen) return;
                if (activeTicket != null && activeTicket.sessionGen == gen
                        && activeTicket.state != State.CANCELLED_OR_CLEANED) {
                    return;
                }
                if (activeTicket != null && activeTicket.state == State.RETRY_AVAILABLE
                        && activeTicket.audio != null && !isExpired(activeTicket)) {
                    if (queuedRetries.size() >= MAX_QUEUED_RETRIES) {
                        RecoveryTicket oldest = queuedRetries.removeFirst();
                        oldest.audio.release();
                        showToastSafe("Limite de áudios pendentes atingido. O mais antigo expirou.");
                    }
                    queuedRetries.addLast(activeTicket);
                    RamblerEditorSession.log("recovery queued gen=" + activeTicket.sessionGen);
                    activeTicket = null;
                }
                pendingSlot = null;
                cancelTicketLocked("replaced-by-gen-" + gen);
                ticket = new RecoveryTicket(
                        gen,
                        targetFiu,
                        fjh,
                        lastSessionBundle,
                        origin,
                        lastOriginIcRef.get(),
                        lastOriginBindingId,
                        lastObservedPartialText,
                        clock.getAsLong());
                activeTicket = ticket;
                saveDraft(ticket);
            }
            RamblerEditorSession.log("recovery ticket-opened gen=" + gen
                    + " leaving=" + (leavingGen == gen)
                    + " reason=" + reason.name()
                    + " hasAudio=" + hasAudio
                    + " pcmBytes=" + pcmBytes
                    + " maxLevel=" + RamblerCaptureMonitor.maxLevel());
            scheduleWatchdog(ticket);
        } catch (Throwable t) {
            RamblerEditorSession.log("recovery onBeforeVoiceAbort failed: " + t.getClass().getSimpleName());
        }
    }

    /**
     * Called from {@link RamblerCacheProbe#onAudioCacheClear(Object)} at the prologue of
     * {@code Lslz;->c()V}, inside {@code synchronized(slz)} immediately before {@code b} and
     * {@code c} are nulled. Extracts audio buffers once with zero extra copy.
     */
    static void onBeforeAudioCacheClear(Object slz) {
        if (slz == null) return;
        RecoveryTicket ticket;
        synchronized (LOCK) {
            ticket = activeTicket;
            if (ticket == null || ticket.state != State.PENDING_BUFFER_DETACH) {
                return;
            }
        }
        if (isExpired(ticket)) {
            synchronized (LOCK) {
                cancelTicketLocked("expired-before-detach");
            }
            return;
        }
        AudioPayload payload = extractPayloadFromCache(slz, ticket.sessionGen, RamblerEnhancementsSettings.context());
        if (payload == null || !payload.hasAnyAudio()) {
            return;
        }
        synchronized (LOCK) {
            if (activeTicket != ticket || ticket.state != State.PENDING_BUFFER_DETACH) {
                payload.release();
                return;
            }
            ticket.audio = payload;
            ticket.state = State.RECOGNIZING_HEADLESS;
            cancelWatchdogLocked();
        }
        RamblerEditorSession.log("recovery audio-detached gen=" + ticket.sessionGen
                + " s3Bytes=" + payload.s3Length()
                + " pcmBytes=" + payload.pcmLength()
                + " spilled=" + payload.hasSpillFile());
        startHeadlessRecognition(ticket);
    }

    /**
     * Hook: {@code Lfjg;->c()Lpfg;} (or {@code Lfkg.run()} surrounding-text lookup).
     * Returns {@code true} when headless recovery is running and the original editor is no longer
     * continuous, preventing {@code Lfkg} from reading text from another app or conversation.
     */
    public static boolean shouldSuppressSurroundingTextForHeadlessRecovery() {
        try {
            if (manualOnly || Boolean.TRUE.equals(HEADLESS_THREAD_ACTIVE.get())) return true;
            RecoveryTicket ticket = activeTicket;
            if (ticket == null || ticket.state != State.RECOGNIZING_HEADLESS) {
                return false;
            }
            return !isEditorContinuous(ticket);
        } catch (Throwable ignored) {
            return false;
        }
    }

    /**
     * Hook: prologue index 0 of {@code Lfiu;->j(Labhx;Lsmg;Ljava/lang/String;)V}, BEFORE
     * {@code this.ai()}. Returns {@code true} when the transcript has been consumed by recovery.
     */
    public static boolean onInterceptVoiceText(Object fiu, Object voiceTextProto) {
        try {
            if (voiceTextProto == null) return false;
            String partial = extractPartialVoiceText(voiceTextProto);
            String finalized = RamblerTextPipeline.extractFinalVoiceText(voiceTextProto);

            RecoveryTicket ticket;
            synchronized (LOCK) {
                ticket = activeTicket;
                if (manualOnly) {
                    // The other request may still return on the very same fiu, even after
                    // the keyboard switches apps. Do not attach either result to an editor.
                    if (finalized != null && !finalized.trim().isEmpty()) {
                        saveUnattributedFinal(finalized);
                    }
                    return true;
                }
                if (ticket == null || (ticket.sessionGen != activeSessionGen && ticket.state != State.RECOGNIZING_HEADLESS)) {
                    // Normal live session: record partial text for last-resort fallback if non-sensitive.
                    if (partial != null && !partial.trim().isEmpty()) {
                        RamblerEditorSession.Identity cur = lastOriginIdentity;
                        if (cur != null && cur.info != null && explicitUserCancelGen != activeSessionGen
                                && !RamblerEditorSession.isSensitiveOrIncognito(
                                cur.info, RamblerEnhancementsSettings.context())) {
                            lastObservedPartialText = partial;
                        }
                    }
                    // Anti-duplication guard if a late callback arrives for an already-recovered gen.
                    if (finalized != null && !finalized.trim().isEmpty()
                            && lastCommittedOrRecoveredGen == activeSessionGen
                            && activeSessionGen > 0) {
                        RamblerEditorSession.log("recovery dedup-suppressed gen=" + activeSessionGen);
                        return true;
                    }
                    return false;
                }
                if (ticket.state != State.RECOGNIZING_HEADLESS
                        && ticket.state != State.PENDING_BUFFER_DETACH) {
                    return false;
                }
            }

            if (explicitUserCancelGen == ticket.sessionGen) {
                synchronized (LOCK) {
                    cancelTicketLocked("late-text-after-explicit-cancel");
                }
                return true;
            }

            if (finalized == null || finalized.trim().isEmpty()) {
                if (partial != null && !partial.trim().isEmpty()) {
                    synchronized (LOCK) {
                        if (activeTicket == ticket && !partial.equals(ticket.lastPartialText)) {
                            ticket.lastPartialText = partial;
                            saveDraft(ticket);
                        }
                    }
                }
                return true;
            }

            handleRecoveredTranscript(ticket, finalized);
            return true;
        } catch (Throwable t) {
            RamblerEditorSession.log("recovery onInterceptVoiceText failed: " + t.getClass().getSimpleName());
            return manualOnly;
        }
    }

    private static void saveUnattributedFinal(String text) {
        Context ctx = RamblerEnhancementsSettings.context();
        RamblerEditorSession.Identity origin = lastOriginIdentity;
        if (origin == null || origin.info == null || explicitUserCancelGen == activeSessionGen
                || RamblerEditorSession.isSensitiveOrIncognito(origin.info, ctx)) return;
        boolean history = ctx != null && RamblerEnhancementsSettings.enabled("history", true);
        if (history) VoiceHistory.add(ctx, "", text);
        // Preserve the older audio retry action. No automatic commands or editor writes.
        if (!history || pendingSlot == null || pendingSlot.state != State.RETRY_AVAILABLE) {
            pendingSlot = new PendingRecoverySlot(activeSessionGen, State.RECOVERED_AWAITING_USER,
                    text, "", System.currentTimeMillis());
            showBannerIfInputVisible();
        }
        RamblerEditorSession.log("recovery overlap manual-only gen=" + activeSessionGen);
        showToastSafe(history ? "Ditados simultâneos. Revise o texto no histórico." : "Revise o ditado no teclado.");
    }

    /**
     * Hook: entry of {@code Lfiu;->d(Lsna;)V} (onVoiceError).
     * When a headless recovery fails (e.g. network down), preserves the {@link AudioPayload}
     * in {@link State#RETRY_AVAILABLE} and offers manual retry without re-recording.
     */
    public static boolean onInterceptVoiceError(Object fiu, Object sna) {
        try {
            RecoveryTicket ticket;
            synchronized (LOCK) {
                ticket = activeTicket;
                if (ticket == null || ticket.state != State.RECOGNIZING_HEADLESS) {
                    return false;
                }
                if (explicitUserCancelGen == ticket.sessionGen || isExpired(ticket)) {
                    cancelTicketLocked("error-after-cancel-or-ttl");
                    return true;
                }
                if (ticket.audio == null || !ticket.audio.hasAnyAudio()) {
                    String fallbackPartial = ticket.lastPartialText;
                    cancelTicketLocked("error-without-audio");
                    if (fallbackPartial != null && !fallbackPartial.trim().isEmpty()) {
                        publishRecoveredSlot(ticket, fallbackPartial);
                    }
                    return true;
                }
                ticket.state = State.RETRY_AVAILABLE;
                pendingSlot = new PendingRecoverySlot(
                        ticket.sessionGen,
                        State.RETRY_AVAILABLE,
                        ticket.lastPartialText,
                        ticket.originIdentity == null ? "" : ticket.originIdentity.packageName,
                        System.currentTimeMillis());
            }
            RamblerEditorSession.log("recovery headless-error gen=" + ticket.sessionGen
                    + " -> RETRY_AVAILABLE sna=" + (sna == null ? "null" : sna.toString()));
            showToastSafe("Falha na recuperação do ditado. Abra o teclado para tentar novamente.");
            showBannerIfInputVisible();
            return true;
        } catch (Throwable t) {
            RamblerEditorSession.log("recovery onInterceptVoiceError failed: " + t.getClass().getSimpleName());
            return false;
        }
    }

    /** Called when InputMethodService.onStartInputView runs. Shows pending banner if appropriate. */
    static void onInputViewStarted(InputMethodService ims, RamblerEditorSession.Identity currentEditor) {
        ensureColdStartCleanup(ims);
        PendingRecoverySlot slot = pendingSlot();
        if (slot == null || ims == null) return;
        EditorInfo info = currentEditor == null ? ims.getCurrentInputEditorInfo() : currentEditor.info;
        if (RamblerEditorSession.isSensitiveOrIncognito(info, ims)) {
            dismissBannerOnMain();
            return;
        }
        showBannerOnMain(ims, slot);
    }

    // ------------------------------------------------------------------ core recovery logic

    private static void handleRecoveredTranscript(RecoveryTicket ticket, String rawText) {
        Context ctx = RamblerEnhancementsSettings.context();
        RamblerEditorSession.Identity origin = ticket.originIdentity;
        String originPkg = origin == null ? "" : (origin.packageName == null ? "" : origin.packageName);
        EditorInfo originInfo = origin == null ? null : origin.info;

        String transformed = rawText;
        if (ctx != null && !RamblerEditorSession.isSensitiveOrIncognito(originInfo, ctx)) {
            try {
                // Transform text (Snippets, Find & Replace, Strip Trailing Period) — NEVER fire
                // performEditorAction (Hands-Free SEND/SEARCH) on recovered text.
                RamblerTextPipeline.ProcessedCommit processed =
                        RamblerTextPipeline.transformText(ctx, rawText, originInfo, originPkg);
                if (processed != null && !processed.text.trim().isEmpty()) {
                    transformed = processed.text;
                }
            } catch (Throwable ignored) {
            }
        }

        // 1. Save immediately to VoiceHistory (deduplicated by sessionGen) & release audio buffers.
        synchronized (LOCK) {
            if (activeTicket != ticket || ticket.state == State.RETRY_AVAILABLE || explicitUserCancelGen == ticket.sessionGen
                    || lastCommittedOrRecoveredGen == ticket.sessionGen) return;
            if (lastHistorySavedGen != ticket.sessionGen
                    && ctx != null
                    && !RamblerEditorSession.isSensitiveOrIncognito(originInfo, ctx)
                    && RamblerEnhancementsSettings.enabled("history", true)) {
                ticket.draft.save(ctx, originPkg, transformed);
                lastHistorySavedGen = ticket.sessionGen;
            }
            if (ticket.audio != null) {
                ticket.audio.release();
                ticket.audio = null;
            }
            lastCommittedOrRecoveredGen = ticket.sessionGen;
        }

        // Deliver on the IME thread, now or when the user brings the keyboard back.
        publishRecoveredSlot(ticket, transformed);
    }

    private static void publishRecoveredSlot(RecoveryTicket ticket, String text) {
        String pkg = ticket.originIdentity == null || ticket.originIdentity.packageName == null
                ? "" : ticket.originIdentity.packageName;
        PendingRecoverySlot slot = new PendingRecoverySlot(
                ticket.sessionGen,
                State.RECOVERED_AWAITING_USER,
                text,
                pkg,
                System.currentTimeMillis());
        synchronized (LOCK) {
            if (activeTicket != ticket || explicitUserCancelGen == ticket.sessionGen) return;
            ticket.state = State.RECOVERED_AWAITING_USER;
            pendingSlot = slot;
        }
        // Publish independently of IME visibility. Keep the insertion action and history intact.
        Context context = RamblerEnhancementsSettings.context();
        if (context == null) context = RamblerEditorSession.currentService();
        if (context != null && ticket.originIdentity != null && ticket.originIdentity.info != null
                && !manualOnly && !RamblerEditorSession.isSensitiveOrIncognito(ticket.originIdentity.info, context)) {
            slot.copied = writeClipboard(context, text);
        }
        RamblerEditorSession.log("recovery awaiting-user gen=" + ticket.sessionGen
                + " chars=" + text.length() + " clipboard=" + slot.copied
                + " elapsedMs=" + (clock.getAsLong() - ticket.createdElapsedMs));
        showBannerIfInputVisible();
    }

    static boolean acceptsSlot(PendingRecoverySlot slot, EditorInfo info, Context ctx) {
        return slot != null && info != null && info.packageName != null
                && !RamblerEditorSession.isSensitiveOrIncognito(info, ctx)
                && (slot.originPackage == null || slot.originPackage.isEmpty()
                    || slot.originPackage.equals(info.packageName));
    }

    private static boolean deliverIfContinuous(InputMethodService ims, PendingRecoverySlot slot) {
        RecoveryTicket t = activeTicket;
        if (t == null || t.sessionGen != slot.sessionGen || t.sessionGen != activeSessionGen
                || slot.state != State.RECOVERED_AWAITING_USER || t.autoAttempted || manualOnly
                || lastCommittedOrRecoveredGen != t.sessionGen || explicitUserCancelGen == t.sessionGen
                || clock.getAsLong() - t.createdElapsedMs > 60_000L
                || ims != RamblerEditorSession.currentService() || !isEditorContinuous(t)) return false;
        t.autoAttempted = true;
        return insertSlot(ims, slot, true);
    }

    static boolean isEditorContinuous(RecoveryTicket ticket) {
        if (ticket == null) return false;
        InputMethodService ims = RamblerEditorSession.currentService();
        if (ims == null) return false;
        try {
            if (!ims.isInputViewShown()) return false;
            if (binding.get() != ticket.originBindingId) return false;
            InputConnection liveIc = ims.getCurrentInputConnection();
            InputConnection originIc = ticket.originIcRef.get();
            if (liveIc == null || originIc == null || liveIc != originIc) return false;
            return RamblerEditorSession.matchesContinuity(
                    ticket.originIdentity, ims.getCurrentInputEditorInfo());
        } catch (Throwable ignored) {
            return false;
        }
    }

    static AudioPayload extractPayloadFromCache(Object slz, long sessionGen, Context ctx) {
        ByteArrayOutputStream s3Stream = RamblerCacheProbe.readServerStream(slz);
        ByteArrayOutputStream pcmStream = RamblerCacheProbe.readPcmStream(slz);
        int s3Size = s3Stream == null ? 0 : s3Stream.size();
        int pcmSize = pcmStream == null ? 0 : pcmStream.size();
        if (s3Size <= 0 && pcmSize <= 0) {
            return null;
        }
        byte[] s3Bytes = s3Size > 0 ? s3Stream.toByteArray() : null;
        byte[] pcmRam = null;
        File pcmSpill = null;
        if (pcmSize > 0) {
            if (pcmSize <= pcmRamThresholdBytes) {
                pcmRam = pcmStream.toByteArray();
            } else {
                pcmSpill = spillPcmStreamToFile(pcmStream, sessionGen, ctx);
            }
        }
        return new AudioPayload(s3Bytes, pcmRam, pcmSpill, pcmSize);
    }

    private static File spillPcmStreamToFile(ByteArrayOutputStream pcmStream, long sessionGen, Context ctx) {
        if (ctx == null) return null;
        try {
            File dir = new File(ctx.getNoBackupFilesDir(), SPILL_DIR_NAME);
            if (!dir.exists() && !dir.mkdirs()) {
                return null;
            }
            File target = new File(dir, "pcm_" + sessionGen + ".raw");
            try (BufferedOutputStream out = new BufferedOutputStream(new FileOutputStream(target))) {
                pcmStream.writeTo(out);
                out.flush();
            }
            return target;
        } catch (Throwable t) {
            RamblerEditorSession.log("recovery spill-failed: " + t.getClass().getSimpleName());
            return null;
        }
    }

    private static void saveDraft(RecoveryTicket ticket) {
        Context ctx = RamblerEnhancementsSettings.context();
        String text = ticket.lastPartialText;
        if (ctx != null && text != null && !text.trim().isEmpty()
                && ticket.originIdentity != null && ticket.originIdentity.info != null
                && !RamblerEditorSession.isSensitiveOrIncognito(ticket.originIdentity.info, ctx)
                && RamblerEnhancementsSettings.enabled("history", true)) {
            ticket.draft.save(ctx, ticket.originIdentity.packageName, text);
        }
    }

    // A partial is a draft. Never commit it into an editor or run voice commands.
    private static void finishWithoutAudio(RecoveryTicket ticket) {
        synchronized (LOCK) {
            if (activeTicket != ticket || ticket.state != State.PENDING_BUFFER_DETACH) return;
            String draft = ticket.lastPartialText;
            Context ctx = RamblerEnhancementsSettings.context();
            if (draft == null || draft.trim().isEmpty() || explicitUserCancelGen == ticket.sessionGen
                    || ticket.originIdentity == null || ticket.originIdentity.info == null
                    || RamblerEditorSession.isSensitiveOrIncognito(ticket.originIdentity.info, ctx)) {
                cancelTicketLocked("watchdog-empty");
                restoreRetryLocked();
                showBannerIfInputVisible();
                return;
            }
            publishRecoveredSlot(ticket, draft);
        }
    }

    private static void scheduleWatchdog(RecoveryTicket ticket) {
        Handler handler = new Handler(Looper.getMainLooper());
        Runnable r = () -> {
            synchronized (LOCK) {
                if (activeTicket != ticket || ticket.state != State.PENDING_BUFFER_DETACH) {
                    return;
                }
            }
            // App switches can leave the original recording running for several seconds.
            // A snapshot here would cut off the tail. Wait for clear or capture stop.
            if (RamblerCaptureMonitor.isActiveFor(ticket.sessionGen)
                    && RamblerCacheProbe.hasBufferedAudio() && !isExpired(ticket)) {
                scheduleWatchdog(ticket);
                return;
            }
            // Fallback if Lslz.c() did not run within 1200ms: read synchronized from registered Lslz.
            for (Object cache : RamblerCacheProbe.snapshotCaches()) {
                if (cache == null) continue;
                AudioPayload payload;
                synchronized (cache) {
                    payload = extractPayloadFromCache(cache, ticket.sessionGen, RamblerEnhancementsSettings.context());
                }
                if (payload != null && payload.hasAnyAudio()) {
                    synchronized (LOCK) {
                        if (activeTicket != ticket || ticket.state != State.PENDING_BUFFER_DETACH) {
                            payload.release();
                            return;
                        }
                        ticket.audio = payload;
                        ticket.state = State.RECOGNIZING_HEADLESS;
                    }
                    RamblerEditorSession.log("recovery watchdog-detached gen=" + ticket.sessionGen
                            + " s3Bytes=" + payload.s3Length() + " pcmBytes=" + payload.pcmLength());
                    startHeadlessRecognition(ticket);
                    return;
                }
            }
            RamblerEditorSession.log("recovery watchdog-no-audio gen=" + ticket.sessionGen);
            finishWithoutAudio(ticket);
        };
        synchronized (LOCK) {
            cancelWatchdogLocked();
            pendingWatchdog = r;
        }
        handler.postDelayed(r, WATCHDOG_DELAY_MS);
    }

    private static void cancelWatchdogLocked() {
        pendingWatchdog = null;
    }

    private static void startHeadlessRecognition(RecoveryTicket ticket) {
        AudioPayload payload = ticket.audio;
        if (payload == null || !payload.hasAnyAudio()) {
            return;
        }
        int attempt = ++ticket.attempt;
        WeakReference<RecoveryTicket> ref = new WeakReference<>(ticket);
        new Handler(Looper.getMainLooper()).postDelayed(() -> {
            synchronized (LOCK) {
                RecoveryTicket current = ref.get();
                if (current == null || activeTicket != current || current.state != State.RECOGNIZING_HEADLESS
                        || current.attempt != attempt) return;
                ambiguousUntil = clock.getAsLong() + RECOGNITION_TIMEOUT_MS;
                onInterceptVoiceError(current.fiuRef.get(), "recognition-timeout");
            }
        }, RECOGNITION_TIMEOUT_MS);
        byte[] s3Bytes = payload.s3Bytes();
        boolean online = isNetworkAvailable(RamblerEnhancementsSettings.context());
        // If spilled to disk and online, avoid loading huge PCM into RAM unless offline or retrying.
        byte[] liteBytes = (attempt > 1 || !online || !payload.hasSpillFile() || s3Bytes == null || s3Bytes.length == 0)
                ? payload.loadPcmBytesOnDemand()
                : new byte[0];

        HeadlessLauncher launcher = testLauncher;
        if (launcher != null) {
            boolean ok = launcher.launch(ticket, s3Bytes, liteBytes);
            if (!ok) {
                onInterceptVoiceError(ticket.fiuRef.get(), "launcher-false");
            }
            return;
        }

        try {
            Object fjh = ticket.fjhRef != null ? ticket.fjhRef : resolveFjhFromFiu(ticket.fiuRef.get());
            if (fjh == null) {
                RamblerEditorSession.log("recovery dispatch-failed: fjh=null");
                onInterceptVoiceError(ticket.fiuRef.get(), "fjh-null");
                return;
            }
            Executor executor = resolveExecutorFromFjh(fjh);
            Runnable batchRunnable = createBatchRecognizerRunnable(fjh, s3Bytes, liteBytes, ticket.sessionBundle);
            if (executor == null || batchRunnable == null) {
                RamblerEditorSession.log("recovery dispatch-failed: executor=" + (executor != null)
                        + " runnable=" + (batchRunnable != null));
                onInterceptVoiceError(ticket.fiuRef.get(), "reflection-unavailable");
                return;
            }
            RamblerEditorSession.log("recovery dispatch-headless gen=" + ticket.sessionGen
                    + " online=" + online
                    + " s3Bytes=" + (s3Bytes == null ? 0 : s3Bytes.length)
                    + " liteBytes=" + (liteBytes == null ? 0 : liteBytes.length));
            executor.execute(() -> {
                synchronized (LOCK) {
                    if (activeTicket != ticket || ticket.attempt != attempt
                            || ticket.state != State.RECOGNIZING_HEADLESS) return;
                }
                HEADLESS_THREAD_ACTIVE.set(Boolean.TRUE);
                try {
                    batchRunnable.run();
                } catch (Throwable err) {
                    RamblerEditorSession.log("recovery batch-runnable threw: " + err.getClass().getSimpleName());
                    synchronized (LOCK) {
                        if (activeTicket == ticket && ticket.attempt == attempt) {
                            onInterceptVoiceError(ticket.fiuRef.get(), err.getClass().getSimpleName());
                        }
                    }
                } finally {
                    HEADLESS_THREAD_ACTIVE.remove();
                }
            });
        } catch (Throwable t) {
            RamblerEditorSession.log("recovery dispatch threw: " + t.getClass().getSimpleName());
            onInterceptVoiceError(ticket.fiuRef.get(), t.getClass().getSimpleName());
        }
    }

    // ------------------------------------------------------------------ user actions (banner & settings)

    public static PendingRecoverySlot pendingSlot() {
        synchronized (LOCK) {
            if (activeTicket != null && isExpired(activeTicket)) {
                cancelTicketLocked("ttl-expired-on-read");
                pendingSlot = null;
            }
            if (pendingSlot == null) restoreRetryLocked();
            return pendingSlot;
        }
    }

    public static boolean insertPendingHere() {
        return insertSlot(RamblerEditorSession.currentService(), pendingSlot(), false);
    }

    private static boolean insertSlot(InputMethodService ims, PendingRecoverySlot slot, boolean automatic) {
        try {
            if (ims == null || !ims.isInputViewShown() || slot == null || pendingSlot() != slot
                    || slot.state != State.RECOVERED_AWAITING_USER || slot.text == null || slot.text.isEmpty()
                    || !acceptsSlot(slot, ims.getCurrentInputEditorInfo(), ims)) return false;
            InputConnection ic = ims.getCurrentInputConnection();
            if (ic == null || !ic.commitText(slot.text, 1)) return false;
            synchronized (LOCK) {
                if (pendingSlot == slot) clearPendingSlot(automatic ? "auto-return" : "user-insert-here");
            }
            RamblerEditorSession.log("recovery inserted gen=" + slot.sessionGen + " auto=" + automatic);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static boolean writeClipboard(Context context, String text) {
        try {
            if (context == null || text == null || text.trim().isEmpty()) return false;
            ClipboardManager cm = context.getSystemService(ClipboardManager.class);
            if (cm == null) return false;
            cm.setPrimaryClip(ClipData.newPlainText("Rambler", text));
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static boolean copyPending(Context context) {
        PendingRecoverySlot slot = pendingSlot();
        if (slot == null || !writeClipboard(context, slot.text)) return false;
        if (pendingSlot == slot) clearPendingSlot("user-copy");
        showToastSafe("Texto recuperado copiado");
        return true;
    }

    // 18.8.3: fja.b's maybeStartRambler path checks ndi.c and mtq.u before
    // mtq.m selects msa.d (RAMBLER). Never fall back to regular voice typing.
    static void startNativeRambler(ClassLoader loader) throws ReflectiveOperationException {
        Class<?> selector = Class.forName("ndi", false, loader);
        Class<?> modes = Class.forName("mtq", false, loader);
        if (!Boolean.TRUE.equals(selector.getDeclaredMethod("c").invoke(null))
                || Boolean.TRUE.equals(modes.getDeclaredMethod("u").invoke(null))) {
            throw new IllegalStateException("Rambler unavailable or already active");
        }
        modes.getDeclaredMethod("m").invoke(null);
    }

    static void resumeHere(InputMethodService ims, PendingRecoverySlot slot, Runnable start) {
        if (ims == null || slot == null || slot.originPackage == null || slot.originPackage.isEmpty()
                || RamblerCaptureMonitor.isActive() || manualOnly) return;
        long id = binding.get();
        long view = RamblerEditorSession.currentStartInputSeq();
        InputConnection ic = ims.getCurrentInputConnection();
        if (!insertSlot(ims, slot, false)) {
            showToastSafe("Toque no campo e tente inserir novamente.");
            return;
        }
        // Let the host apply the previous segment before Rambler reads the cursor.
        new Handler(Looper.getMainLooper()).post(() -> {
            try {
                if (ims != RamblerEditorSession.currentService() || !ims.isInputViewShown()
                        || binding.get() != id || view != RamblerEditorSession.currentStartInputSeq()
                        || ic == null || ic != ims.getCurrentInputConnection()
                        || !acceptsSlot(slot, ims.getCurrentInputEditorInfo(), ims)
                        || RamblerCaptureMonitor.isActive()) return;
                long before = activeSessionGen;
                start.run();
                RamblerEditorSession.log("recovery resume requested gen=" + slot.sessionGen);
                new Handler(Looper.getMainLooper()).postDelayed(() -> {
                    if (binding.get() == id && activeSessionGen == before && !RamblerCaptureMonitor.isActive()) {
                        showToastSafe("Texto inserido. Toque no microfone para continuar.");
                    }
                }, 1800L);
            } catch (Throwable failure) {
                RamblerEditorSession.log("recovery resume unavailable " + failure.getClass().getSimpleName());
                showToastSafe("Texto inserido. Toque no microfone para continuar.");
            }
        });
    }

    public static boolean retryPendingRecovery() {
        RecoveryTicket ticket;
        synchronized (LOCK) {
            ticket = activeTicket;
            if (ticket == null || ticket.state != State.RETRY_AVAILABLE || ticket.audio == null
                    || RamblerCaptureMonitor.isActiveFor(activeSessionGen) && ticket.sessionGen != activeSessionGen) {
                return false;
            }
            if (isExpired(ticket)) {
                cancelTicketLocked("ttl-expired-on-retry");
                pendingSlot = null;
                return false;
            }
            if (manualOnly && clock.getAsLong() >= ambiguousUntil) manualOnly = false;
            ticket.state = State.RECOGNIZING_HEADLESS;
            pendingSlot = null;
        }
        dismissBannerOnMain();
        startHeadlessRecognition(ticket);
        return true;
    }

    public static void discardPending() {
        clearPendingSlot("user-discard");
    }

    private static void restoreRetryLocked() {
        while (activeTicket == null && !queuedRetries.isEmpty()) {
            RecoveryTicket waiting = queuedRetries.removeFirst();
            if (isExpired(waiting)) {
                waiting.audio.release();
                continue;
            }
            activeTicket = waiting;
            pendingSlot = new PendingRecoverySlot(waiting.sessionGen, State.RETRY_AVAILABLE,
                    waiting.lastPartialText, waiting.originIdentity.packageName, System.currentTimeMillis());
        }
    }

    private static void clearPendingSlot(String reason) {
        synchronized (LOCK) {
            pendingSlot = null;
            cancelTicketLocked(reason);
            restoreRetryLocked();
        }
        dismissBannerOnMain();
        showBannerIfInputVisible();
    }

    private static void cancelTicketLocked(String reason) {
        cancelWatchdogLocked();
        RecoveryTicket t = activeTicket;
        if (t != null) {
            t.state = State.CANCELLED_OR_CLEANED;
            if (t.audio != null) {
                t.audio.release();
                t.audio = null;
            }
            activeTicket = null;
            RamblerEditorSession.log("recovery ticket-cleaned gen=" + t.sessionGen + " reason=" + reason);
        }
    }

    // ------------------------------------------------------------------ lightweight recovery banner

    /** Expand only the touch region, leaving the host app layout and keyboard insets intact. */
    public static void onBannerInsets(Object value) {
        try {
            if (!(value instanceof InputMethodService.Insets insets)) return;
            View bar = activeBannerView.get();
            if (bar == null || !bar.isShown() || bar.getWidth() <= 0 || bar.getHeight() <= 0) return;
            View root = bar.getRootView();
            // Read the stock insets before the banner joins the touch region.
            int[] xy = new int[2];
            if (!(bar instanceof RamblerResumeButton button) || !button.isDragging()) {
                root.getLocationOnScreen(xy);
                Point at = buttonPosition(anchorCaret, anchorFieldTop,
                        bar.getWidth(), bar.getHeight(),
                        new Point(xy[0], xy[1]), root.getWidth(),
                        keyboardTop(insets, root.getHeight(), bottomSystemInset(root)),
                        dp(bar.getContext(), BANNER_GAP_DP),
                        bar.getResources().getDisplayMetrics().density);
                float shiftX = at.x - bar.getLeft();
                float shiftY = at.y - bar.getTop();
                if (bar.getTranslationX() != shiftX) bar.setTranslationX(shiftX);
                if (bar.getTranslationY() != shiftY) bar.setTranslationY(shiftY);
            }
            bar.getLocationInWindow(xy);
            Rect bounds = new Rect(xy[0], xy[1], xy[0] + bar.getWidth(), xy[1] + bar.getHeight());
            includeBanner(insets, bounds, root.getWidth(), root.getHeight());
        } catch (Throwable ignored) {
            // Never interrupt stock insets computation.
        }
    }

    /** Top edge of the visible keyboard in window coordinates, docked or floating. */
    static int keyboardTop(InputMethodService.Insets insets, int height, int bottomInset) {
        int top = Math.min(insets.contentTopInsets, insets.visibleTopInsets);
        if (top >= height && !insets.touchableRegion.isEmpty()
                && insets.touchableInsets == InputMethodService.Insets.TOUCHABLE_INSETS_REGION) {
            top = insets.touchableRegion.getBounds().top; // floating keyboard
        }
        return Math.min(top, height - bottomInset);
    }

    /** Right above the keyboard; over its top edge only when the window has no room for that. */
    static int bannerTop(int keyboardTop, int barHeight, int gap) {
        return Math.max(0, keyboardTop - gap - barHeight);
    }

    private static int bottomSystemInset(View root) {
        android.view.WindowInsets insets = root.getRootWindowInsets();
        return insets == null ? 0 : insets.getStableInsetBottom();
    }

    static void includeBanner(InputMethodService.Insets insets, Rect bounds, int width, int height) {
        if (!bounds.intersect(0, 0, width, height)) return;
        switch (insets.touchableInsets) {
            case InputMethodService.Insets.TOUCHABLE_INSETS_REGION: break;
            case InputMethodService.Insets.TOUCHABLE_INSETS_VISIBLE:
                insets.touchableRegion.set(0, insets.visibleTopInsets, width, height);
                break;
            case InputMethodService.Insets.TOUCHABLE_INSETS_CONTENT:
                insets.touchableRegion.set(0, insets.contentTopInsets, width, height);
                break;
            default: return;
        }
        insets.touchableRegion.op(bounds, Region.Op.UNION);
        insets.touchableInsets = InputMethodService.Insets.TOUCHABLE_INSETS_REGION;
    }

    private static void showBannerIfInputVisible() {
        InputMethodService ims = RamblerEditorSession.currentService();
        PendingRecoverySlot slot = pendingSlot;
        if (ims == null || slot == null) return;
        showBannerOnMain(ims, slot);
    }

    private static void showBannerOnMain(InputMethodService ims, PendingRecoverySlot slot) {
        long viewSeq = RamblerEditorSession.currentStartInputSeq();
        new Handler(Looper.getMainLooper()).post(() -> {
            try {
                if (pendingSlot() != slot || viewSeq != RamblerEditorSession.currentStartInputSeq()
                        || ims != RamblerEditorSession.currentService()) return;
                if (!acceptsSlot(slot, ims.getCurrentInputEditorInfo(), ims)) {
                    dismissBannerOnMain();
                    return;
                }
                if (deliverIfContinuous(ims, slot)) return;
                Window window = ims.getWindow() == null ? null : ims.getWindow().getWindow();
                if (window == null) return;
                View decor = window.getDecorView();
                if (!(decor instanceof ViewGroup root)) return;

                removeBannerFrom(root);

                View bar = buildBanner(ims, slot, viewSeq);
                // onBannerInsets places the button in the same frame as its layout.
                anchorCaret = null;
                anchorFieldTop = null;
                activeBannerView = new WeakReference<>(bar);
                root.addView(bar, new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                        Gravity.TOP | Gravity.LEFT));
                // Appear once, at the final place, instead of jumping there from the keyboard.
                bar.setAlpha(0f);
                bar.animate().alpha(1f).setStartDelay(120L).setDuration(120L);
                requestAnchor(ims);
                RamblerEditorSession.log("recovery banner gen=" + slot.sessionGen
                        + " sinceResultMs=" + (System.currentTimeMillis() - slot.timestampMs));
            } catch (Throwable ignored) {
            }
        });
    }

    /**
     * A single "Retomar" button where the native overlay will open: tap inserts the recovered text and
     * starts recording. Holding it inserts without recording; dragging it away dismisses it.
     */
    private static View buildBanner(InputMethodService ims, PendingRecoverySlot slot, long viewSeq) {
        View.OnClickListener insert = v -> {
            if (viewSeq != RamblerEditorSession.currentStartInputSeq() || pendingSlot != slot) return;
            if (!insertSlot(ims, slot, false)) showToastSafe("Toque no campo e tente inserir novamente.");
        };
        boolean retry = slot.state == State.RETRY_AVAILABLE;
        boolean canResume = !retry && !manualOnly
                && slot.originPackage != null && !slot.originPackage.isEmpty();
        RamblerResumeButton button = new RamblerResumeButton(ims,
                retry ? RamblerGlyph.Shape.RETRY
                        : canResume ? RamblerGlyph.Shape.MIC : RamblerGlyph.Shape.INSERT,
                retry ? "Tentar novamente"
                        : canResume ? "Retomar" : "Inserir",
                accentColor(ims, FrostedPanel.isNight(ims)),
                () -> dismissByUser(slot));
        button.setTag(BANNER_TAG);
        if (retry) {
            button.setOnClickListener(v -> { if (pendingSlot == slot) retryPendingRecovery(); });
        } else if (canResume) {
            button.setOnClickListener(v -> {
                if (viewSeq != RamblerEditorSession.currentStartInputSeq() || pendingSlot != slot) return;
                resumeHere(ims, slot, () -> {
                    try {
                        startNativeRambler(ims.getClassLoader());
                    } catch (ReflectiveOperationException e) {
                        throw new IllegalStateException(e);
                    }
                });
            });
            button.setOnLongClickListener(v -> {
                insert.onClick(v);
                return true;
            });
        } else {
            button.setOnClickListener(insert);
        }
        return button;
    }

    /** Drop the draft only when its text is safe in the clipboard; otherwise just hide the button. */
    static void dismissByUser(PendingRecoverySlot slot) {
        if (pendingSlot == slot && slot.copied) discardPending();
        else dismissBannerOnMain();
    }

    /** Hook: {@code Lpki;->onUpdateCursorAnchorInfo}. Keeps geometry only, never the text. */
    public static void onCursorAnchorInfo(CursorAnchorInfo info) {
        try {
            View bar = activeBannerView.get();
            if (bar == null) return;
            Rect caret = RamblerOverlayRuntime.caret(info);
            Integer top = RamblerOverlayRuntime.fieldTop(info);
            if (java.util.Objects.equals(caret, anchorCaret)
                    && java.util.Objects.equals(top, anchorFieldTop)) return;
            anchorCaret = caret;
            anchorFieldTop = top;
            bar.requestLayout(); // onBannerInsets moves the button and its touch area together
        } catch (Throwable ignored) {
            // The button stays right above the keyboard.
        }
    }

    /**
     * Keep MONITOR set: an IMMEDIATE-only request would switch off Gboard's own monitoring of the
     * same connection.
     */
    private static void requestAnchor(InputMethodService ims) {
        try {
            InputConnection ic = ims.getCurrentInputConnection();
            if (ic != null) ic.requestCursorUpdates(InputConnection.CURSOR_UPDATE_IMMEDIATE
                    | InputConnection.CURSOR_UPDATE_MONITOR);
        } catch (Throwable ignored) {
            // The button stays right above the keyboard.
        }
    }

    /** Position in the window: over the input field at the caret, else centered above the keyboard. */
    static Point buttonPosition(Rect caret, Integer fieldTop, int width, int height,
            Point windowOnScreen, int windowWidth, int keyboardTop, int gap, float density) {
        if (caret != null) {
            Rect area = new Rect(windowOnScreen.x + gap, windowOnScreen.y,
                    windowOnScreen.x + windowWidth - gap, windowOnScreen.y + keyboardTop);
            Point screen = RamblerOverlayRuntime.position(caret, fieldTop, width, height, area, density);
            if (screen != null) {
                return new Point(screen.x - windowOnScreen.x, screen.y - windowOnScreen.y);
            }
        }
        return new Point((windowWidth - width) / 2, bannerTop(keyboardTop, height, gap));
    }

    private static int accentColor(Context ctx, boolean dark) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            try {
                return ctx.getColor(dark ? android.R.color.system_accent1_200
                        : android.R.color.system_accent1_600);
            } catch (Throwable ignored) {
                // Fall through to the static accent.
            }
        }
        return dark ? 0xFF8AB4F8 : 0xFF1A73E8;
    }

    private static void dismissBannerOnMain() {
        new Handler(Looper.getMainLooper()).post(() -> {
            try {
                View v = activeBannerView.get();
                activeBannerView = new WeakReference<>(null);
                if (v != null && v.getParent() instanceof ViewGroup parent) {
                    parent.removeView(v);
                }
            } catch (Throwable ignored) {
            }
        });
    }

    private static void removeBannerFrom(ViewGroup root) {
        for (int i = root.getChildCount() - 1; i >= 0; i--) {
            View child = root.getChildAt(i);
            if (BANNER_TAG.equals(child.getTag())) {
                root.removeViewAt(i);
            }
        }
    }

    private static int dp(Context ctx, int dp) {
        return Math.round(dp * ctx.getResources().getDisplayMetrics().density);
    }

    // ------------------------------------------------------------------ reflection & helpers

    private static Object resolveFjhFromFiu(Object fiu) {
        if (fiu == null) return null;
        try {
            Field f = cachedFjhField;
            if (f != null && f.getDeclaringClass().isAssignableFrom(fiu.getClass())) {
                return f.get(fiu);
            }
            String fieldName = RamblerDynamicConfig.AGENTIC_FJH_FIELD;
            if (fieldName != null && !fieldName.isEmpty()) {
                f = fiu.getClass().getDeclaredField(fieldName);
                f.setAccessible(true);
                cachedFjhField = f;
                return f.get(fiu);
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static Executor resolveExecutorFromFjh(Object fjh) {
        if (fjh == null) return null;
        try {
            Field f = cachedExecutorField;
            if (f != null && f.getDeclaringClass().isAssignableFrom(fjh.getClass())) {
                Object val = f.get(fjh);
                if (val instanceof Executor) return (Executor) val;
            }
            String prefName = RamblerDynamicConfig.FJH_EXECUTOR_FIELD;
            if (prefName != null && !prefName.isEmpty()) {
                try {
                    Field named = fjh.getClass().getDeclaredField(prefName);
                    named.setAccessible(true);
                    Object val = named.get(fjh);
                    if (val instanceof Executor) {
                        cachedExecutorField = named;
                        return (Executor) val;
                    }
                } catch (Throwable ignored) {
                }
            }
            for (Field cand : fjh.getClass().getDeclaredFields()) {
                if (Modifier.isStatic(cand.getModifiers())) continue;
                if (Executor.class.isAssignableFrom(cand.getType())) {
                    cand.setAccessible(true);
                    Object val = cand.get(fjh);
                    if (val instanceof Executor) {
                        cachedExecutorField = cand;
                        return (Executor) val;
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    static Runnable createBatchRecognizerRunnable(
            Object fjh, byte[] s3Audio, byte[] liteAudio, Bundle sessionBundle) {
        try {
            Constructor<?> ctor = cachedBatchCtor;
            Object listener = cachedNoOpListener;
            ClassLoader cl = fjh.getClass().getClassLoader();
            if (ctor == null) {
                String batchClassName = RamblerDynamicConfig.BATCH_RECOGNIZER_RUNNABLE_CLASS;
                if (batchClassName == null || batchClassName.isEmpty()) {
                    RamblerEditorSession.log("recovery batch-class unresolved");
                    return null;
                }
                Class<?> batchCls = Class.forName(batchClassName, false, cl);
                for (Constructor<?> c : batchCls.getDeclaredConstructors()) {
                    Class<?>[] p = c.getParameterTypes();
                    if (p.length == 6
                            && p[0].isInstance(fjh)
                            && p[1] == byte[].class
                            && p[2] == byte[].class
                            && (p[3] == Bundle.class || p[3] == Object.class)
                            && p[5] == int.class) {
                        c.setAccessible(true);
                        ctor = c;
                        break;
                    }
                }
                cachedBatchCtor = ctor;
            }
            if (ctor == null) {
                RamblerEditorSession.log("recovery batch-signature unresolved");
                return null;
            }
            if (listener == null) {
                Class<?> listenerType = ctor.getParameterTypes()[4];
                String noOpClass = RamblerDynamicConfig.BATCH_LISTENER_NOOP_CLASS;
                if (noOpClass != null && !noOpClass.isEmpty()) {
                    try {
                        Constructor<?> lc = Class.forName(noOpClass, false, cl).getDeclaredConstructor();
                        lc.setAccessible(true);
                        listener = lc.newInstance();
                    } catch (Throwable ignored) {
                    }
                }
                if (listener == null && listenerType.isInterface()) {
                    listener = Proxy.newProxyInstance(
                            cl,
                            new Class<?>[]{listenerType},
                            (proxy, method, args) -> {
                                Class<?> ret = method.getReturnType();
                                if (ret == boolean.class) return Boolean.FALSE;
                                if (ret == int.class) return 0;
                                if (ret == long.class) return 0L;
                                return null;
                            });
                }
                cachedNoOpListener = listener;
            }
            Object instance = ctor.newInstance(
                    fjh,
                    s3Audio == null ? new byte[0] : s3Audio,
                    liteAudio == null ? new byte[0] : liteAudio,
                    sessionBundle == null ? new Bundle() : new Bundle(sessionBundle),
                    listener,
                    Integer.valueOf(1));
            return instance instanceof Runnable ? (Runnable) instance : null;
        } catch (Throwable t) {
            RamblerEditorSession.log("recovery batch-ctor failed: " + t.getClass().getSimpleName());
            return null;
        }
    }

    /** Inspects Gboard {@code Lojj} Event to see if its primary {@code Llhj} keyData has keycode {@code code}. */
    static boolean containsKeyCode(Object event, int code) {
        if (event == null) return false;
        try {
            for (Field f : event.getClass().getDeclaredFields()) {
                if (Modifier.isStatic(f.getModifiers())) continue;
                Class<?> ft = f.getType();
                if (ft == int.class) {
                    f.setAccessible(true);
                    if (f.getInt(event) == code) return true;
                } else if (ft.isArray() && !ft.getComponentType().isPrimitive()) {
                    f.setAccessible(true);
                    Object arr = f.get(event);
                    if (arr != null && Array.getLength(arr) > 0) {
                        Object first = Array.get(arr, 0);
                        if (hasIntFieldValue(first, code)) return true;
                    }
                } else if (List.class.isAssignableFrom(ft)) {
                    f.setAccessible(true);
                    Object list = f.get(event);
                    if (list instanceof List<?> l && !l.isEmpty()) {
                        if (hasIntFieldValue(l.get(0), code)) return true;
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    private static boolean hasIntFieldValue(Object obj, int target) {
        if (obj == null) return false;
        try {
            for (Field f : obj.getClass().getDeclaredFields()) {
                if (!Modifier.isStatic(f.getModifiers()) && f.getType() == int.class) {
                    f.setAccessible(true);
                    if (f.getInt(obj) == target) return true;
                }
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    private static String extractPartialVoiceText(Object voiceTextProto) {
        try {
            Field listField = voiceTextProto.getClass().getField("b");
            Object listObj = listField.get(voiceTextProto);
            if (!(listObj instanceof List<?> spans) || spans.isEmpty()) return null;
            StringBuilder out = new StringBuilder();
            for (Object span : spans) {
                if (span == null) continue;
                boolean isFinal = span.getClass().getField("d").getBoolean(span);
                if (isFinal) continue;
                Object t = span.getClass().getField("c").get(span);
                if (t instanceof String s && !s.isEmpty()) out.append(s);
            }
            return out.length() > 0 ? out.toString() : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static boolean isExplicitCloseCaller(String via) {
        if (via == null) return false;
        return via.contains("okc.x") || via.contains("myl.m");
    }

    private static String callerSummary() {
        try {
            StackTraceElement[] frames = new Throwable().getStackTrace();
            StringBuilder out = new StringBuilder();
            int taken = 0;
            for (StackTraceElement frame : frames) {
                String cls = frame.getClassName();
                if (cls.startsWith("dev.jason.gboardpatches")) continue;
                if (taken > 0) out.append('<');
                out.append(cls.substring(cls.lastIndexOf('.') + 1)).append('.').append(frame.getMethodName());
                if (++taken == 4) break;
            }
            return out.toString();
        } catch (Throwable ignored) {
            return "?";
        }
    }

    private static boolean isNetworkAvailable(Context ctx) {
        Boolean override = testNetworkAvailable;
        if (override != null) return override;
        if (ctx == null) return true;
        try {
            ConnectivityManager cm = ctx.getSystemService(ConnectivityManager.class);
            if (cm == null) return true;
            Network net = cm.getActiveNetwork();
            if (net == null) return false;
            NetworkCapabilities caps = cm.getNetworkCapabilities(net);
            return caps != null && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);
        } catch (Throwable ignored) {
            return true;
        }
    }

    private static boolean isExpired(RecoveryTicket ticket) {
        long age = clock.getAsLong() - ticket.createdElapsedMs;
        return age < 0L || age > TICKET_TTL_MS;
    }

    static void ensureColdStartCleanup(Context ctx) {
        if (ctx == null || !COLD_START_CLEANED.compareAndSet(false, true)) return;
        try {
            File dir = new File(ctx.getNoBackupFilesDir(), SPILL_DIR_NAME);
            if (!dir.isDirectory()) return;
            File[] files = dir.listFiles();
            if (files == null) return;
            for (File f : files) {
                if (f != null && f.isFile() && f.getName().startsWith("pcm_")) {
                    //noinspection ResultOfMethodCallIgnored
                    f.delete();
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private static void showToastSafe(String message) {
        try {
            Context ctx = RamblerEnhancementsSettings.context();
            if (ctx == null) return;
            new Handler(Looper.getMainLooper()).post(() -> {
                try {
                    Toast.makeText(ctx, message, Toast.LENGTH_SHORT).show();
                } catch (Throwable ignored) {
                }
            });
        } catch (Throwable ignored) {
        }
    }

    private static long defaultElapsedRealtime() {
        try {
            return SystemClock.elapsedRealtime();
        } catch (Throwable ignored) {
            return System.nanoTime() / 1_000_000L;
        }
    }

    // ------------------------------------------------------------------ test seams

    static RecoveryTicket activeTicketForTesting() {
        return activeTicket;
    }

    static void setPcmRamThresholdForTesting(int bytes) {
        pcmRamThresholdBytes = bytes;
    }

    static void setClockForTesting(LongSupplier customClock) {
        clock = customClock == null ? RamblerRecoveryRuntime::defaultElapsedRealtime : customClock;
    }

    static void setHeadlessLauncherForTesting(HeadlessLauncher launcher) {
        testLauncher = launcher;
    }

    static void setNetworkAvailableForTesting(Boolean available) {
        testNetworkAvailable = available;
    }

    static void setHeadlessThreadActiveForTesting(boolean active) {
        if (active) HEADLESS_THREAD_ACTIVE.set(Boolean.TRUE);
        else HEADLESS_THREAD_ACTIVE.remove();
    }

    static void resetForTesting() {
        synchronized (LOCK) {
            while (!queuedRetries.isEmpty()) queuedRetries.removeFirst().audio.release();
            cancelTicketLocked("test-reset");
            pendingSlot = null;
            lastSessionBundle = null;
            lastFiuRef = new WeakReference<>(null);
            lastOriginIcRef = new WeakReference<>(null);
            lastOriginBindingId = -1L;
            lastOriginIdentity = null;
            lastObservedPartialText = null;
            binding.set(0L);
            activeSessionGen = 0L;
            leavingGen = -1L;
            ambiguousUntil = 0L;
            manualOnly = false;
            explicitUserCancelGen = -1L;
            lastCommittedOrRecoveredGen = -1L;
            lastHistorySavedGen = -1L;
        }
        COLD_START_CLEANED.set(false);
        HEADLESS_THREAD_ACTIVE.remove();
        pcmRamThresholdBytes = DEFAULT_PCM_RAM_THRESHOLD_BYTES;
        clock = RamblerRecoveryRuntime::defaultElapsedRealtime;
        testLauncher = null;
        testNetworkAvailable = null;
        cachedFjhField = null;
        cachedExecutorField = null;
        cachedBatchCtor = null;
        cachedNoOpListener = null;
    }
}
