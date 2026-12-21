package dev.jason.gboardpatches.extension.rambler;

import android.os.SystemClock;

/**
 * Phase 0 (diagnostics only) of the dictation recovery plan: aggregate counters of the speech
 * levels the recognizer already reports to Gboard's own voice callback. Always counted for
 * Rambler sessions (not only when Auto Stop is armed). No audio, no text, no per-frame logging,
 * no I/O on the hot path; the summary is logged on lifecycle transitions.
 */
final class RamblerCaptureMonitor {
    private static final Object LOCK = new Object();
    private static long generation = -1;
    private static long startMs;
    private static long firstSpeechMs;
    private static int levels;
    private static int speechLevels;
    private static int maxLevel;

    private RamblerCaptureMonitor() {
    }

    static void onSessionStart(long gen) {
        try {
            reset(gen);
        } catch (Throwable ignored) {
            // Diagnostics only.
        }
    }

    private static void reset(long gen) {
        synchronized (LOCK) {
            generation = gen;
            startMs = SystemClock.elapsedRealtime();
            firstSpeechMs = 0;
            levels = 0;
            speechLevels = 0;
            maxLevel = 0;
        }
    }

    /** Called for every speech level (0..100) of a Rambler session. */
    static void onLevel(int level) {
        synchronized (LOCK) {
            levels++;
            if (level > maxLevel) maxLevel = level;
            if (level >= GboardRamblerAutoStopRuntime.SPEECH_LEVEL) {
                speechLevels++;
                if (firstSpeechMs == 0) firstSpeechMs = SystemClock.elapsedRealtime();
            }
        }
    }

    /** Metadata-only summary of the current generation. */
    static String summary() {
        try {
            return buildSummary();
        } catch (Throwable ignored) {
            return "capture=?";
        }
    }

    private static String buildSummary() {
        synchronized (LOCK) {
            long now = SystemClock.elapsedRealtime();
            return "capture gen=" + generation + " levels=" + levels + " speechLevels=" + speechLevels
                    + " maxLevel=" + maxLevel + " ageMs=" + (startMs == 0 ? -1 : now - startMs)
                    + " firstSpeechMs=" + (firstSpeechMs == 0 ? -1 : firstSpeechMs - startMs);
        }
    }

    static void resetForTesting() {
        synchronized (LOCK) {
            generation = -1;
            startMs = 0;
            firstSpeechMs = 0;
            levels = 0;
            speechLevels = 0;
            maxLevel = 0;
        }
    }
}
