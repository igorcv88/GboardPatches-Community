package dev.jason.gboardpatches.extension.rambler;

import android.os.Handler;
import android.os.Looper;
import android.os.Process;

import java.io.ByteArrayOutputStream;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Direct ABI probe on Gboard's native AudioCache ({@code Lslz;} in 18.8.3).
 *
 * <p>Tracks multiple simultaneous {@code Lslz} instances (e.g. {@code Lfkk.m} for JetsonLite and
 * {@code Lkun.r} for NewS3) via a synchronized {@link WeakHashMap} and reads
 * {@code ByteArrayOutputStream.size()} on fields {@code b} (encoded/server) and {@code c} (PCM)
 * in place without copying audio or allocating buffers.</p>
 */
public final class RamblerCacheProbe {
    private static final long AFTER_DEACTIVATE_MS = 400L;
    private static final long LATE_AFTER_DEACTIVATE_MS = 6000L;
    private static final long RETURN_WINDOW_MS = 10L * 60L * 1000L;

    private static final Object LOCK = new Object();
    private static final Map<Object, Boolean> CACHE_OWNERS = new WeakHashMap<>();

    private static volatile WeakReference<Object> extension = new WeakReference<>(null);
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
        try {
            RamblerRecoveryRuntime.onBeforeAudioCacheClear(cache);
        } catch (Throwable ignored) {
            // A reset can replace the streams without a separate clear.
        }
    }

    /** Direct ABI hook: entry of {@code Lslz;->c()V} (AudioCache clear). */
    public static void onAudioCacheClear(Object cache) {
        if (cache == null) return;
        registerCache(cache);
        probe("before-clear");
        try {
            RamblerRecoveryRuntime.onBeforeAudioCacheClear(cache);
        } catch (Throwable ignored) {
            // Recovery must never disrupt native cache clear.
        }
    }

    /** Hook: entry of abortVoiceSession (receiver = the extension). */
    public static void onAbort(Object ext) {
        remember(ext);
        probe("before-abort");
    }

    /** Hook: entry of onDeactivate (receiver = the extension). */
    public static void onDeactivate(Object ext) {
        remember(ext);
        RamblerRecoveryRuntime.onEditorLeaving();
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
        synchronized (LOCK) {
            CACHE_OWNERS.put(cache, Boolean.TRUE);
        }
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

    static List<Object> snapshotCaches() {
        synchronized (LOCK) {
            if (CACHE_OWNERS.isEmpty()) {
                return Collections.emptyList();
            }
            return new ArrayList<>(CACHE_OWNERS.keySet());
        }
    }

    static boolean hasBufferedAudio() {
        for (Object owner : snapshotCaches()) {
            if (streamSize(owner, serverField) > 0 || streamSize(owner, pcmField) > 0) {
                return true;
            }
        }
        return false;
    }

    static int totalBufferedPcmBytes() {
        int max = 0;
        for (Object owner : snapshotCaches()) {
            int sz = streamSize(owner, pcmField);
            if (sz > max) max = sz;
        }
        return max;
    }

    static ByteArrayOutputStream readServerStream(Object owner) {
        return readStream(owner, serverField);
    }

    static ByteArrayOutputStream readPcmStream(Object owner) {
        return readStream(owner, pcmField);
    }

    private static ByteArrayOutputStream readStream(Object owner, Field field) {
        if (owner == null || field == null) return null;
        try {
            Object val = field.get(owner);
            return val instanceof ByteArrayOutputStream ? (ByteArrayOutputStream) val : null;
        } catch (Throwable ignored) {
            return null;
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
            List<Object> owners = snapshotCaches();
            if (owners.isEmpty()) {
                RamblerEditorSession.log("cache " + moment + " pid=" + pid + " gen=" + gen
                        + " active=" + active + " cache=unregistered");
                return;
            }
            StringBuilder sb = new StringBuilder();
            sb.append("cache ").append(moment)
                    .append(" pid=").append(pid)
                    .append(" gen=").append(gen)
                    .append(" active=").append(active)
                    .append(" count=").append(owners.size());
            for (Object owner : owners) {
                if (owner == null) continue;
                int serverBytes = streamSize(owner, serverField);
                int pcmBytes = streamSize(owner, pcmField);
                sb.append(" [id=").append(Integer.toHexString(System.identityHashCode(owner)))
                        .append(" serverBytes=").append(serverBytes)
                        .append(" pcmBytes=").append(pcmBytes)
                        .append(']');
            }
            RamblerEditorSession.log(sb.toString());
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
        synchronized (LOCK) {
            CACHE_OWNERS.clear();
        }
        extension = new WeakReference<>(null);
        serverField = null;
        pcmField = null;
        lastAbortOrDeactivateMs = 0;
        awaitingReturn = false;
    }
}
