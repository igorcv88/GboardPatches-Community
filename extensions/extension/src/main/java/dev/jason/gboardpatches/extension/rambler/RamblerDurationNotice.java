package dev.jason.gboardpatches.extension.rambler;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

/**
 * A6: informational notice once a dictation has run for 600 s, only when the configured maximum
 * session length is above 600 s. It never stops, pauses or counts down the recognition and is
 * independent from Gboard's own "limit approaching" warning and from the silence Auto Stop.
 *
 * <p>One delayed main-thread callback per dictation generation (no polling, no service, no
 * recorder). It is cancelled when listening ends, the session is aborted or a new dictation
 * starts, and it fires at most once per generation.</p>
 */
final class RamblerDurationNotice {
    static final long NOTICE_SECONDS = 600L;
    static final long NOTICE_MS = NOTICE_SECONDS * 1000L;

    interface Poster {
        void postDelayed(Runnable action, long delayMs);

        void cancel(Runnable action);
    }

    private static final class MainPoster implements Poster {
        private final Handler handler = new Handler(Looper.getMainLooper());

        @Override
        public void postDelayed(Runnable action, long delayMs) {
            handler.postDelayed(action, delayMs);
        }

        @Override
        public void cancel(Runnable action) {
            handler.removeCallbacks(action);
        }
    }

    private static volatile java.util.function.LongSupplier maxSeconds =
            RamblerDurationNotice::configuredMaxSeconds;
    private static volatile Poster poster;
    private static Runnable pending;
    private static long shownGeneration = -1;
    private static long armedGeneration = -1;

    private RamblerDurationNotice() {
    }

    /** True when the effective maximum duration is strictly above 600 s. */
    static boolean appliesTo(long maxSeconds) {
        return maxSeconds > NOTICE_SECONDS;
    }

    /** Effective maximum from the Community setting; 0 = native default (300 s): no notice. */
    static long configuredMaxSeconds() {
        long minutes = RamblerEnhancementsSettings.number("minutes", 0);
        return minutes > 0 && minutes <= Long.MAX_VALUE / 60 ? minutes * 60 : 0;
    }

    /** Called when a dictation starts (generation already incremented). */
    static synchronized void onSessionStart(long generation) {
        cancelLocked();
        try {
            if (!appliesTo(maxSeconds.getAsLong()) || shownGeneration == generation) return;
            armedGeneration = generation;
            Runnable action = () -> fire(generation);
            pending = action;
            poster().postDelayed(action, NOTICE_MS);
        } catch (Throwable ignored) {
            // Never break the IME for an informational notice.
        }
    }

    /** Listening ended (stop, error, abort) or a new session replaces this one. */
    static synchronized void onSessionEnd() {
        cancelLocked();
    }

    private static void cancelLocked() {
        Runnable action = pending;
        pending = null;
        if (action != null) {
            try {
                poster().cancel(action);
            } catch (Throwable ignored) {
                // Ignore.
            }
        }
    }

    private static void fire(long generation) {
        synchronized (RamblerDurationNotice.class) {
            if (pending == null || armedGeneration != generation || shownGeneration == generation) return;
            pending = null;
            shownGeneration = generation;
        }
        try {
            Context ctx = RamblerEnhancementsSettings.context();
            if (ctx != null) {
                Toast.makeText(ctx, "Ditado em andamento há 10 minutos. A gravação continua.",
                        Toast.LENGTH_LONG).show();
            }
            RamblerEditorSession.log("duration notice shown gen=" + generation);
        } catch (Throwable ignored) {
            // Informational only.
        }
    }

    private static Poster poster() {
        Poster p = poster;
        if (p == null) {
            p = new MainPoster();
            poster = p;
        }
        return p;
    }

    // Test seams.
    static void setPosterForTesting(Poster testPoster) {
        poster = testPoster;
    }

    static void setMaxSecondsForTesting(java.util.function.LongSupplier supplier) {
        maxSeconds = supplier;
    }

    static synchronized void resetForTesting() {
        maxSeconds = RamblerDurationNotice::configuredMaxSeconds;
        pending = null;
        shownGeneration = -1;
        armedGeneration = -1;
        poster = null;
    }
}
