package dev.jason.gboardpatches.extension.rambler;

import android.os.SystemClock;

/**
 * Per-session speech-energy monitor and Phase 1 dictation recovery decision engine.
 *
 * <p>Tracks active session generation explicitly so IDLING→IDLING aborts never reuse counters from
 * a previously completed dictation. Decides per-session {@code ignore_start_of_speech} only when
 * real speech energy above threshold was observed in the active session (never globally and never
 * fabricating {@code onStartOfSpeech}).</p>
 */
public final class RamblerCaptureMonitor {
    private static final Object LOCK = new Object();
    private static long generation = -1;
    private static boolean active;
    private static long startMs;
    private static long firstSpeechMs;
    private static int levels;
    private static int speechLevels;
    private static int maxLevel;

    private RamblerCaptureMonitor() {
    }

    static void onSessionStart(long gen) {
        synchronized (LOCK) {
            generation = gen;
            active = true;
            startMs = nowMs();
            firstSpeechMs = 0;
            levels = 0;
            speechLevels = 0;
            maxLevel = 0;
        }
    }

    static void onSessionEnd() {
        synchronized (LOCK) {
            active = false;
        }
    }

    public static boolean isActive() {
        synchronized (LOCK) {
            return active;
        }
    }

    static boolean isActiveFor(long gen) {
        synchronized (LOCK) {
            return active && generation == gen;
        }
    }

    static long currentGeneration() {
        synchronized (LOCK) {
            return generation;
        }
    }

    static int maxLevel() {
        synchronized (LOCK) {
            return maxLevel;
        }
    }

    /** Called for every speech level (0..100) of a Rambler session. */
    static void onLevel(int level) {
        synchronized (LOCK) {
            if (!active) return;
            levels++;
            if (level > maxLevel) maxLevel = level;
            if (level >= GboardRamblerAutoStopRuntime.SPEECH_LEVEL) {
                speechLevels++;
                if (firstSpeechMs == 0) firstSpeechMs = nowMs();
            }
        }
    }

    /**
     * Phase 1 (L1): per-session decision for {@code agentic_dictation_ignore_start_of_speech}.
     * True ONLY while a Rambler session is active and real speech energy was detected.
     */
    static boolean shouldIgnoreSosForCurrentSession() {
        synchronized (LOCK) {
            return active && speechLevels > 0;
        }
    }

    /**
     * Phase 1 (L1 / L9): actionable user-facing message when an active session is cancelled due to
     * missing speech detection without real speech energy. Returns null if speech was detected or
     * no session was active.
     */
    static String actionableSilenceMessage() {
        synchronized (LOCK) {
            if (!active || speechLevels > 0) {
                return null;
            }
            if (levels == 0) {
                return "A captura de áudio não iniciou. Verifique o microfone.";
            }
            return "O microfone não captou fala. Verifique o microfone ou Bluetooth e tente de novo.";
        }
    }

    /** Metadata-only summary of the active generation (or {@code capture=idle} if none). */
    static String summary() {
        synchronized (LOCK) {
            if (!active) {
                return "capture=idle lastGen=" + generation;
            }
            long now = nowMs();
            return "capture gen=" + generation + " levels=" + levels + " speechLevels=" + speechLevels
                    + " maxLevel=" + maxLevel + " ageMs=" + (startMs == 0 ? -1 : now - startMs)
                    + " firstSpeechMs=" + (firstSpeechMs == 0 ? -1 : firstSpeechMs - startMs);
        }
    }

    private static long nowMs() {
        try {
            return SystemClock.elapsedRealtime();
        } catch (Throwable notOnDevice) {
            return System.nanoTime() / 1_000_000L;
        }
    }

    static void resetForTesting() {
        synchronized (LOCK) {
            generation = -1;
            active = false;
            startMs = 0;
            firstSpeechMs = 0;
            levels = 0;
            speechLevels = 0;
            maxLevel = 0;
        }
    }
}
