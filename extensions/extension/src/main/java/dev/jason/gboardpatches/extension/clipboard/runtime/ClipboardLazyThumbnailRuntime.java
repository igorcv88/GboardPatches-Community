package dev.jason.gboardpatches.extension.clipboard;

import android.content.Context;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.LruCache;
import android.view.View;
import android.widget.ImageView;

import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.WeakHashMap;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** 18.8.3: publish native clipboard rows immediately; decode only requested image previews. */
public final class ClipboardLazyThumbnailRuntime {
    private static final long SUCCESS_TTL_MS = 30_000;
    private static final long FAILURE_TTL_MS = 5_000;
    private static final int CACHE_BYTES = 16 * 1024 * 1024;
    private static final int QUEUE_SIZE = 32;
    private static final Handler UI = new Handler(Looper.getMainLooper());
    private static final ThreadPoolExecutor WORK = new ThreadPoolExecutor(2, 2, 10,
            TimeUnit.SECONDS, new ArrayBlockingQueue<>(QUEUE_SIZE), task -> {
                Thread thread = new Thread(task, "ClipboardPreview");
                thread.setPriority(Thread.NORM_PRIORITY - 1);
                return thread;
            });
    static { WORK.allowCoreThreadTimeOut(true); }

    // All state and both caches are UI-thread confined. No persistence or content logging.
    private static final Map<Object, State> ACTIVE = new WeakHashMap<>();
    private static final PreviewCache CACHE = new PreviewCache(CACHE_BYTES);
    private static Binding binding;
    private static boolean unsupported;

    private ClipboardLazyThumbnailRuntime() { }

    private static boolean onUi() { return Looper.myLooper() == Looper.getMainLooper(); }

    /** Called in the exact stock eager-list loop. Keep stock behavior if the target drifted. */
    public static boolean continueEagerLoop(Object adapter, boolean hasNext) {
        if (!onUi() || adapter == null) return hasNext;
        try {
            if (!GboardClipboardRuntime.isClipboardEnabled() || unsupported) {
                State old = ACTIVE.remove(adapter);
                if (old != null) old.cancelAll();
                return hasNext;
            }
            Binding b = binding;
            if (b == null) binding = b = new Binding(adapter.getClass());
            if (b.adapter != adapter.getClass()) return hasNext;
            State old = ACTIVE.remove(adapter);
            if (old != null) old.cancelAll();
            // The callback is about to replace the entire list. Drop stale URI-only entries
            // (stock's map has no record-ID/version), but never recycle a displayed bitmap.
            b.images(adapter).clear();
            ACTIVE.put(adapter, new State(b));
            CACHE.prune(SystemClock.elapsedRealtime());
            ClipboardOpenTiming.listPublished();
            return false;
        } catch (Throwable ignored) {
            unsupported = true;
            State old = ACTIVE.remove(adapter);
            if (old != null) old.cancelAll();
            return hasNext;
        }
    }

    /** Called with the canonical position, after pinned-order projection and before stock bind. */
    public static void beforeBind(Object adapter, Object holder, int position) {
        if (!onUi() || adapter == null || holder == null) return;
        State state = ACTIVE.get(adapter);
        if (state == null) return;
        try {
            Binding b = state.binding;
            if (!b.holder.isInstance(holder)) return;
            List<?> items = b.items(adapter);
            Object model = position >= 0 && position < items.size() ? items.get(position) : null;
            Key key = b.key(model);
            Key previous = state.bound.remove(holder);
            if (key != null) state.bound.put(holder, key);
            if (previous != null && !previous.equals(key)) {
                if (!state.bound.containsValue(previous)) {
                    Request stale = state.pending.remove(previous);
                    if (stale != null) stale.cancel();
                }
                b.recycle.invoke(adapter, holder);
            }
            if (key == null) return; // Normal text, headers and special rows retain native binding.
            Bitmap nativeImage = b.images(adapter).get(key.uri);
            Key nativeKey = state.versions.get(key.uri);
            if (usable(nativeImage) && (nativeKey == null || nativeKey.equals(key))) {
                state.record(adapter, key, nativeImage);
                return;
            }
            b.images(adapter).remove(key.uri);
            state.versions.remove(key.uri);
            Bitmap sessionImage = state.loaded.get(key);
            if (usable(sessionImage)) {
                state.record(adapter, key, sessionImage);
                return;
            }
            state.loaded.remove(key);

            boolean cacheable = b.isPrivateNonSensitive(adapter, model, key);
            Bitmap cached = cacheable ? CACHE.get(key, SystemClock.elapsedRealtime()) : null;
            if (usable(cached)) {
                state.record(adapter, key, cached);
                return;
            }

            // Stock null-thumbnail bind has no asynchronous request management. Clear both
            // recycled image targets (including native GIF work) before the old view is reused.
            b.recycle.invoke(adapter, holder);
            ((ImageView) b.landscape.get(holder)).setVisibility(View.VISIBLE);
            ((ImageView) b.portrait.get(holder)).setVisibility(View.GONE);
            long now = SystemClock.elapsedRealtime();
            Long failedAt = state.failed.get(key);
            if (failedAt != null && now - failedAt < FAILURE_TTL_MS) return;
            if (cacheable && CACHE.failedRecently(key, now)) return;
            if (state.pending.containsKey(key)) return;

            Request request = new Request(adapter, model, state, key, cacheable);
            state.pending.put(key, request);
            try { WORK.execute(request); }
            catch (RuntimeException queueFull) {
                state.pending.remove(key);
                // A subsequent native rebind (including another completed preview) retries.
            }
        } catch (Throwable ignored) {
            // Never change a native binding/selection or throw across the stock callback.
        }
    }

    /** Existing clipboard layout lifecycle calls this at both open and close. */
    public static void closeKeyboard(Object keyboard) {
        if (!onUi() || keyboard == null || binding == null) return;
        try {
            if (!binding.keyboard.isInstance(keyboard)) return;
            Object adapter = binding.currentAdapter.get(keyboard);
            State old = ACTIVE.remove(adapter);
            if (old != null) {
                old.cancelAll();
                old.binding.images(adapter).clear();
            }
        } catch (Throwable ignored) { }
    }

    private static final class State {
        final Binding binding;
        final Map<Key, Request> pending = new HashMap<>();
        final Map<Object, Key> bound = new WeakHashMap<>();
        final Map<String, Key> versions = new HashMap<>();
        final LinkedHashMap<Key, Bitmap> loaded = new LinkedHashMap<>(16, .75f, true);
        final LinkedHashMap<Key, Long> failed = new LinkedHashMap<>();
        State(Binding binding) { this.binding = binding; }
        void cancelAll() {
            for (Request request : pending.values()) request.cancel();
            pending.clear();
            bound.clear();
            loaded.clear();
            versions.clear();
            failed.clear();
        }
        void record(Object adapter, Key key, Bitmap image) throws Exception {
            Map<String, Bitmap> nativeImages = binding.images(adapter);
            loaded.put(key, image);
            versions.put(key.uri, key);
            nativeImages.put(key.uri, image);
            long total = 0;
            for (Bitmap bitmap : loaded.values()) total += bytes(bitmap);
            java.util.Iterator<Map.Entry<Key, Bitmap>> iterator = loaded.entrySet().iterator();
            while (total > CACHE_BYTES && loaded.size() > 1 && iterator.hasNext()) {
                Map.Entry<Key, Bitmap> oldest = iterator.next();
                total -= bytes(oldest.getValue());
                Key evicted = oldest.getKey();
                if (evicted.equals(versions.get(evicted.uri))) {
                    if (nativeImages.get(evicted.uri) == oldest.getValue()) {
                        nativeImages.remove(evicted.uri);
                    }
                    versions.remove(evicted.uri);
                }
                iterator.remove();
            }
        }
        void noteFailure(Key key, long now) {
            failed.put(key, now);
            while (failed.size() > 64) failed.remove(failed.keySet().iterator().next());
        }
    }

    private static final class Request implements Runnable {
        final WeakReference<Object> adapter, model;
        final State state;
        final Key key;
        final boolean cacheable;
        volatile boolean cancelled;
        Request(Object adapter, Object model, State state, Key key, boolean cacheable) {
            this.adapter = new WeakReference<>(adapter);
            this.model = new WeakReference<>(model);
            this.state = state;
            this.key = key;
            this.cacheable = cacheable;
        }
        void cancel() {
            cancelled = true;
            WORK.remove(this);
        }
        @Override public void run() {
            if (cancelled) return;
            Object current = adapter.get();
            Bitmap result = null;
            try {
                // Native z(String) reads only adapter Context and the URI; no View/list writes.
                if (current != null) result = (Bitmap) state.binding.decode.invoke(current, key.uri);
            } catch (Throwable ignored) { }
            final Bitmap image = result;
            if (!cancelled) UI.post(() -> completed(image));
        }
        void completed(Bitmap image) {
            Object current = adapter.get();
            if (cancelled || current == null || ACTIVE.get(current) != state ||
                    state.pending.get(key) != this) return;
            state.pending.remove(key);
            try {
                Binding b = state.binding;
                // Never post a bitmap into a stale holder, closed keyboard or changed record.
                if (b.currentAdapter.get(b.owner.get(current)) != current) return;
                Object expected = model.get();
                if (expected == null) return;
                List<?> items = b.items(current);
                int position = items.indexOf(expected);
                if (position < 0 || !key.equals(b.key(items.get(position)))) return;
                long now = SystemClock.elapsedRealtime();
                if (!usable(image)) {
                    state.noteFailure(key, now);
                    if (cacheable) CACHE.fail(key, now);
                    return; // Keep the record; native empty preview can retry after a short TTL.
                }
                if (cacheable) CACHE.put(key, image, now);
                state.record(current, key, image);
                // Canonical notification integrates with pinned-section projection; stock bind
                // chooses real orientation, GIF rendering, metadata, and selection behavior.
                ClipboardPinned1803Runtime.notifyPreviewChanged(current, position);
            } catch (Throwable ignored) { }
        }
    }

    static final class Key {
        final long id;
        final String uri, version;
        Key(long id, String uri, String version) {
            this.id = id; this.uri = uri; this.version = version;
        }
        @Override public boolean equals(Object other) {
            if (!(other instanceof Key)) return false;
            Key k = (Key) other;
            return id == k.id && uri.equals(k.uri) && version.equals(k.version);
        }
        @Override public int hashCode() { return Objects.hash(id, uri, version); }
    }

    static boolean usable(Bitmap bitmap) { return bitmap != null && !bitmap.isRecycled(); }
    private static int bytes(Bitmap bitmap) {
        if (!usable(bitmap)) return 0;
        try { return bitmap.getAllocationByteCount(); }
        catch (RuntimeException ignored) {
            return (int) Math.min(Integer.MAX_VALUE, (long) bitmap.getRowBytes() * bitmap.getHeight());
        }
    }

    static final class PreviewCache {
        final LruCache<Key, Cached> successful;
        final LinkedHashMap<Key, Long> failed = new LinkedHashMap<>();
        PreviewCache(int maxBytes) {
            successful = new LruCache<Key, Cached>(maxBytes) {
                @Override protected int sizeOf(Key key, Cached value) {
                    return Math.max(1, bytes(value.image));
                }
            };
        }
        Bitmap get(Key key, long now) {
            Cached value = successful.get(key);
            if (value == null) return null;
            if (now - value.when >= SUCCESS_TTL_MS || !usable(value.image)) {
                successful.remove(key);
                return null;
            }
            return value.image;
        }
        void put(Key key, Bitmap image, long now) {
            if (!usable(image)) return;
            failed.remove(key);
            successful.put(key, new Cached(image, now));
            scheduleExpiry(now);
        }
        private final Runnable expire = () -> {
            long now = SystemClock.elapsedRealtime();
            prune(now);
            scheduleExpiry(now);
        };
        private void scheduleExpiry(long now) {
            UI.removeCallbacks(expire);
            long next = Long.MAX_VALUE;
            for (Cached value : successful.snapshot().values()) {
                next = Math.min(next, value.when + SUCCESS_TTL_MS);
            }
            if (next != Long.MAX_VALUE) UI.postDelayed(expire, Math.max(1, next - now));
        }
        void fail(Key key, long now) {
            failed.put(key, now);
            while (failed.size() > 64) failed.remove(failed.keySet().iterator().next());
        }
        boolean failedRecently(Key key, long now) {
            Long value = failed.get(key);
            if (value == null) return false;
            if (now - value >= FAILURE_TTL_MS) {
                failed.remove(key);
                return false;
            }
            return true;
        }
        void prune(long now) {
            for (Key key : new ArrayList<>(successful.snapshot().keySet())) get(key, now);
            failed.entrySet().removeIf(entry -> now - entry.getValue() >= FAILURE_TTL_MS);
        }
        static final class Cached {
            final Bitmap image; final long when;
            Cached(Bitmap image, long when) { this.image = image; this.when = when; }
        }
    }

    private static final class Binding {
        final Class<?> adapter, model, holder, keyboard;
        final Field items, images, context, owner, currentAdapter, id, timestamp, landscape, portrait;
        final Method text, uri, sensitive, special, decode, recycle;
        Binding(Class<?> adapter) throws Exception {
            if (!"fsc".equals(adapter.getName())) throw new IllegalArgumentException("adapter");
            this.adapter = adapter;
            ClassLoader loader = adapter.getClassLoader();
            model = Class.forName("fqz", false, loader);
            holder = Class.forName("fsa", false, loader);
            keyboard = Class.forName("com.google.android.apps.inputmethod.libs.clipboard.ClipboardKeyboard",
                    false, loader);
            items = field(adapter, "n", List.class);
            images = field(adapter, "a", Map.class);
            context = field(adapter, "e", Context.class);
            owner = field(adapter, "w", keyboard);
            currentAdapter = field(keyboard, "c", adapter);
            id = field(model, "d", long.class);
            timestamp = model.getDeclaredField("e");
            timestamp.setAccessible(true);
            landscape = field(holder, "v", ImageView.class);
            portrait = field(holder, "w", ImageView.class);
            text = method(model, "i", String.class);
            uri = method(model, "j", String.class);
            sensitive = method(model, "m", boolean.class);
            special = method(model, "o", boolean.class);
            decode = method(adapter, "z", Bitmap.class, String.class);
            Class<?> baseHolder = Class.forName("ku", false, loader);
            recycle = method(adapter, "u", void.class, baseHolder);
        }
        @SuppressWarnings("unchecked") Map<String, Bitmap> images(Object adapter) throws Exception {
            return (Map<String, Bitmap>) images.get(adapter);
        }
        List<?> items(Object adapter) throws Exception { return (List<?>) items.get(adapter); }
        Key key(Object item) throws Exception {
            if (!model.isInstance(item) || Boolean.TRUE.equals(special.invoke(item))) return null;
            String content = (String) text.invoke(item);
            if (content != null && !content.isEmpty()) return null;
            String imageUri = (String) uri.invoke(item);
            if (imageUri == null || imageUri.isEmpty()) return null;
            return new Key(id.getLong(item), imageUri, String.valueOf(timestamp.get(item)));
        }
        boolean isPrivateNonSensitive(Object adapter, Object item, Key key) throws Exception {
            // External content can change or lose grants; do not reuse it across loads.
            if (Boolean.TRUE.equals(sensitive.invoke(item))) return false;
            Context ctx = (Context) context.get(adapter);
            Uri parsed = Uri.parse(key.uri);
            return "content".equals(parsed.getScheme()) &&
                    (ctx.getPackageName() + ".fileprovider").equals(parsed.getAuthority());
        }
        private static Field field(Class<?> type, String name, Class<?> value) throws Exception {
            Field f = type.getDeclaredField(name);
            if (!value.isAssignableFrom(f.getType())) throw new NoSuchFieldException(name);
            f.setAccessible(true);
            return f;
        }
        private static Method method(Class<?> type, String name, Class<?> result, Class<?>... args)
                throws Exception {
            Method m = type.getDeclaredMethod(name, args);
            if (m.getReturnType() != result) throw new NoSuchMethodException(name);
            m.setAccessible(true);
            return m;
        }
    }
}
