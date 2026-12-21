package dev.jason.gboardpatches.extension.rambler;

import android.os.Handler;
import android.os.Looper;

import java.io.ByteArrayOutputStream;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;

/**
 * Phase 0 (diagnostics only): sizes in bytes of the native dictation audio caches (server cache
 * and PCM retry cache) at the moments that decide the retention strategy: right before an abort,
 * after the keyboard is deactivated, and when the extension is activated again.
 *
 * <p>Sizes are read with {@link ByteArrayOutputStream#size()} directly on the native cache
 * streams: the audio is never copied (the native {@code toByteArray()} readers would duplicate
 * the whole recording on every probe). Only lengths are logged. Everything is guarded so a failure
 * only skips the diagnostic line.</p>
 */
public final class RamblerCacheProbe {
    private static final long AFTER_DEACTIVATE_MS = 400L;
    private static final long LATE_AFTER_DEACTIVATE_MS = 6000L;
    private static final long RETURN_WINDOW_MS = 10L * 60L * 1000L;

    private static volatile WeakReference<Object> extension = new WeakReference<>(null);
    private static volatile long lastAbortOrDeactivateMs;
    private static volatile boolean awaitingReturn;
    private static volatile WeakReference<Object> cacheOwner = new WeakReference<>(null);
    private static final int MAX_DEPTH = 4;
    private static final int MAX_VISITED = 400;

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
            ByteArrayOutputStream[] streams = cacheStreams(ext);
            if (streams == null) {
                RamblerEditorSession.log("cache " + moment + " streams=not-found");
                return;
            }
            // size() only reads a counter: no copy of the audio, no allocation, no GC pressure.
            RamblerEditorSession.log("cache " + moment + " serverBytes=" + streams[0].size()
                    + " pcmBytes=" + streams[1].size());
        } catch (Throwable failure) {
            RamblerEditorSession.log("cache " + moment + " unreadable: " + failure.getClass().getSimpleName());
        }
    }

    /**
     * Locates the native audio cache without relying on obfuscated names: the one object reachable
     * from the extension (bounded breadth-first walk) whose class declares exactly two
     * {@link ByteArrayOutputStream} fields. The result is remembered while the owner is alive.
     */
    private static ByteArrayOutputStream[] cacheStreams(Object ext) throws IllegalAccessException {
        Object owner = cacheOwner.get();
        if (owner == null) {
            owner = findCacheOwner(ext);
            if (owner == null) return null;
            cacheOwner = new WeakReference<>(owner);
        }
        ByteArrayOutputStream[] found = new ByteArrayOutputStream[2];
        int n = 0;
        for (Field f : owner.getClass().getDeclaredFields()) {
            if (f.getType() != ByteArrayOutputStream.class) continue;
            f.setAccessible(true);
            Object value = f.get(owner);
            if (value == null) return null;   // cache is recreated lazily: nothing recorded yet
            if (n < 2) found[n++] = (ByteArrayOutputStream) value;
        }
        return n == 2 ? found : null;
    }

    private static Object findCacheOwner(Object root) {
        java.util.ArrayDeque<Object> queue = new java.util.ArrayDeque<>();
        java.util.IdentityHashMap<Object, Boolean> seen = new java.util.IdentityHashMap<>();
        java.util.ArrayDeque<Integer> depth = new java.util.ArrayDeque<>();
        queue.add(root);
        depth.add(0);
        seen.put(root, Boolean.TRUE);
        while (!queue.isEmpty() && seen.size() <= MAX_VISITED) {
            Object current = queue.poll();
            int d = depth.poll();
            int streams = 0;
            for (Class<?> c = current.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
                for (Field f : c.getDeclaredFields()) {
                    if (f.getType() == ByteArrayOutputStream.class) streams++;
                    Class<?> type = f.getType();
                    if (d >= MAX_DEPTH || type.isPrimitive() || type.isArray() || Modifier.isStatic(f.getModifiers())
                            || isPlatform(type.getName())) {
                        continue;
                    }
                    try {
                        f.setAccessible(true);
                        Object next = f.get(current);
                        if (next != null && !isPlatform(next.getClass().getName()) && seen.put(next, Boolean.TRUE) == null) {
                            queue.add(next);
                            depth.add(d + 1);
                        }
                    } catch (Throwable ignored) {
                        // Unreadable field: skip.
                    }
                }
            }
            if (streams == 2 && current != root) return current;
        }
        return null;
    }

    private static boolean isPlatform(String name) {
        return name.startsWith("java.") || name.startsWith("android.") || name.startsWith("javax.")
                || name.startsWith("kotlin.") || name.startsWith("dalvik.");
    }

    static void resetForTesting() {
        extension = new WeakReference<>(null);
        lastAbortOrDeactivateMs = 0;
        awaitingReturn = false;
        cacheOwner = new WeakReference<>(null);
    }
}
