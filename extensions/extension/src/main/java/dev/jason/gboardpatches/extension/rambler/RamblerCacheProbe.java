package dev.jason.gboardpatches.extension.rambler;

import android.os.Handler;
import android.os.Looper;

import java.lang.ref.WeakReference;
import java.lang.reflect.Method;

/**
 * Phase 0 (diagnostics only): sizes in bytes of the native dictation audio caches (the encoded
 * server cache and the PCM cache used for retry) at three moments that decide the retention
 * strategy: right before an abort, after the keyboard is deactivated, and when the extension is
 * activated again. The native reader is {@code AgenticDictationExtension.O(boolean)} (resolved by
 * shape, name passed in {@link RamblerDynamicConfig#CACHE_READ_METHOD}). Only lengths are logged;
 * the audio is read into a temporary array that is dropped immediately (never stored, written or
 * sent). The readers are guarded so a failure or low memory only skips the diagnostic line.
 */
public final class RamblerCacheProbe {
    private static final long AFTER_DEACTIVATE_MS = 400L;
    private static final long LATE_AFTER_DEACTIVATE_MS = 6000L;
    private static final long RETURN_WINDOW_MS = 10L * 60L * 1000L;

    private static volatile WeakReference<Object> extension = new WeakReference<>(null);
    private static volatile long lastAbortOrDeactivateMs;
    private static volatile boolean awaitingReturn;

    private RamblerCacheProbe() {
    }

    /** Hook: entry of abortVoiceSession (receiver = the extension). */
    public static void onAbort(Object ext) {
        remember(ext);
        probe(ext, "before-abort");
    }

    /** Hook: entry of onDeactivate (receiver = the extension). */
    public static void onDeactivate(Object ext) {
        remember(ext);
        probe(ext, "deactivate-entry");
        Handler handler = new Handler(Looper.getMainLooper());
        handler.postDelayed(() -> probe(extension.get(), "after-deactivate-" + AFTER_DEACTIVATE_MS + "ms"),
                AFTER_DEACTIVATE_MS);
        handler.postDelayed(() -> probe(extension.get(), "after-deactivate-" + LATE_AFTER_DEACTIVATE_MS + "ms"),
                LATE_AFTER_DEACTIVATE_MS);
    }

    /** Hook: extension activated again (receiver = the extension). */
    static void onActivate(Object ext) {
        if (!awaitingReturn) return;
        long age = System.currentTimeMillis() - lastAbortOrDeactivateMs;
        awaitingReturn = false;
        if (age > RETURN_WINDOW_MS) return;
        probe(ext != null ? ext : extension.get(), "editor-return after=" + age + "ms");
    }

    private static void remember(Object ext) {
        if (ext != null) extension = new WeakReference<>(ext);
        lastAbortOrDeactivateMs = System.currentTimeMillis();
        awaitingReturn = true;
    }

    static void probe(Object ext, String moment) {
        try {
            if (ext == null) {
                RamblerEditorSession.log("cache " + moment + " extension=gone");
                return;
            }
            Method read = ext.getClass().getDeclaredMethod(RamblerDynamicConfig.CACHE_READ_METHOD, boolean.class);
            read.setAccessible(true);
            int server = length(read.invoke(ext, Boolean.FALSE));
            int lite = length(read.invoke(ext, Boolean.TRUE));
            RamblerEditorSession.log("cache " + moment + " serverBytes=" + server + " liteBytes=" + lite
                    + " pcmFlagSameBuffer=" + (server == lite));
        } catch (Throwable failure) {
            RamblerEditorSession.log("cache " + moment + " unreadable: " + failure.getClass().getSimpleName());
        }
    }

    private static int length(Object bytes) {
        return bytes instanceof byte[] ? ((byte[]) bytes).length : -1;
    }

    static void resetForTesting() {
        extension = new WeakReference<>(null);
        lastAbortOrDeactivateMs = 0;
        awaitingReturn = false;
    }
}
