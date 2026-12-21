package dev.jason.gboardpatches.extension.rambler;

import android.os.Handler;
import android.os.Looper;
import android.os.Process;

import java.io.ByteArrayOutputStream;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;

/**
 * Direct ABI probe on Gboard's native AudioCache ({@code Lslz;} in 18.8.3).
 *
 * <p>Replaces the previous bounded BFS walk (which failed with {@code streams=not-found}) by
 * hooking {@code Lslz;->d(Z)V} (reset) and {@code Lslz;->c()V} (clear) directly. Reads
 * {@code ByteArrayOutputStream.size()} on fields {@code b} (encoded/server) and {@code c} (PCM)
 * in place without copying audio or allocating buffers.</p>
 */
public final class RamblerCacheProbe {
    private static final long AFTER_DEACTIVATE_MS = 400L;
    private static final long LATE_AFTER_DEACTIVATE_MS = 6000L;
    private static final long RETURN_WINDOW_MS = 10L * 60L * 1000L;

    private static volatile WeakReference<Object> extension = new WeakReference<>(null);
    private static volatile WeakReference<Object> cacheOwner = new WeakReference<>(null);
    private static volatile Field serverField;
    private static volatile Field pcmField;
    private static volatile long lastAbortOrDeactivateMs;
    private static volatile boolean awaitingReturn;

    private RamblerCacheProbe() {
    }

    /** Direct ABI hook: entry of {@code Lslz;->d(Z)V} (AudioCache reset on startRecognition). */
    public static void onAudioCacheReset(Object cache, boolean pcmEnabled) {
        if (cache == null) return;
        registerCache(cache);
        probe("before-reset pcmFlag=" + pcmEnabled);
    }

    /** Direct ABI hook: entry of {@code Lslz;->c()V} (AudioCache clear). */
    public static void onAudioCacheClear(Object cache) {
        if (cache == null) return;
        registerCache(cache);
        probe("before-clear");
    }

    /** Hook: entry of abortVoiceSession (receiver = the extension). */
    public static void onAbort(Object ext) {
        remember(ext);
        probe("before-abort");
    }

    /** Hook: entry of onDeactivate (receiver = the extension). */
    public static void onDeactivate(Object ext) {
        remember(ext);
        probe("deactivate-entry");
        Handler handler = new Handler(Looper.getMainLooper());
        handler.postDelayed(() -> probe("after-deactivate-" + AFTER_DEACTIVATE_MS + "ms"),
                AFTER_DEACTIVATE_MS);
        handler.postDelayed(() -> probe("after-deactivate-" + LATE_AFTER_DEACTIVATE_MS + "ms"),
                LATE_AFTER_DEACTIVATE_MS);
    }

    /** Hook: extension activated again (receiver = the extension). */
    static void onActivate(Object ext) {
        if (!awaitingReturn) return;
        long age = System.currentTimeMillis() - lastAbortOrDeactivateMs;
        awaitingReturn = false;
        if (age > RETURN_WINDOW_MS) return;
        if (ext != null) extension = new WeakReference<>(ext);
        probe("editor-return after=" + age + "ms");
    }

    static void registerCache(Object cache) {
        cacheOwner = new WeakReference<>(cache);
        Class<?> cls = cache.getClass();
        if (serverField == null || serverField.getDeclaringClass() != cls) {
            try {
                Field b = cls.getDeclaredField("b");
                Field c = cls.getDeclaredField("c");
                b.setAccessible(true);
                c.setAccessible(true);
                serverField = b;
                pcmField = c;
            } catch (Throwable ignored) {
                serverField = null;
                pcmField = null;
            }
        }
    }

    private static void remember(Object ext) {
        if (ext != null) extension = new WeakReference<>(ext);
        lastAbortOrDeactivateMs = System.currentTimeMillis();
        awaitingReturn = true;
    }

    static void probe(String moment) {
        try {
            int pid = Process.myPid();
            boolean active = RamblerCaptureMonitor.isActive();
            long gen = RamblerCaptureMonitor.currentGeneration();
            Object owner = cacheOwner.get();
            if (owner == null) {
                RamblerEditorSession.log("cache " + moment + " pid=" + pid + " gen=" + gen
                        + " active=" + active + " cache=unregistered");
                return;
            }
            int serverBytes = streamSize(owner, serverField);
            int pcmBytes = streamSize(owner, pcmField);
            RamblerEditorSession.log("cache " + moment + " pid=" + pid + " gen=" + gen
                    + " active=" + active + " id=" + Integer.toHexString(System.identityHashCode(owner))
                    + " serverBytes=" + serverBytes + " pcmBytes=" + pcmBytes);
        } catch (Throwable failure) {
            RamblerEditorSession.log("cache " + moment + " unreadable: " + failure.getClass().getSimpleName());
        }
    }

    static int streamSize(Object owner, Field field) {
        if (owner == null || field == null) return -1;
        try {
            Object val = field.get(owner);
            if (val instanceof ByteArrayOutputStream) {
                return ((ByteArrayOutputStream) val).size();
            }
            return -1;
        } catch (Throwable ignored) {
            return -1;
        }
    }

    static void resetForTesting() {
        extension = new WeakReference<>(null);
        cacheOwner = new WeakReference<>(null);
        serverField = null;
        pcmField = null;
        lastAbortOrDeactivateMs = 0;
        awaitingReturn = false;
    }
}
