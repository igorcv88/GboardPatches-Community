package dev.jason.gboardpatches.extension.clipboard;

import android.content.ContentResolver;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.os.SystemClock;
import android.provider.MediaStore;

import java.io.File;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 18.8.3 turns every clipboard row into a model through Lfsg.e, which asks Lfsr.g for the image
 * type. For a gallery image that is one MediaStore query per row, so a list with hundreds of
 * screenshots pays hundreds of cross-process calls before anything is shown. This resolves all
 * gallery images of a load in one query and remembers them. Values are the ones stock computes:
 * the type Lsld.e derives from the image's file name.
 */
public final class ClipboardImageMimeCache {
    private static final Pattern MEDIA_ITEM = Pattern.compile(
            "(content://media/[A-Za-z0-9_-]+/(?:images/media|video/media|file))/(\\d{1,18})");
    private static final int CHUNK = 500;
    private static final int MAX_ENTRIES = 20_000;
    static final long MISSING_TTL_MS = 5 * 60_000L;

    private static final Map<String, String> KNOWN = new ConcurrentHashMap<>();
    /** Images MediaStore no longer has. Only a list load trusts these; a paste asks again. */
    private static final Map<String, Long> MISSING = new ConcurrentHashMap<>();
    private static final ThreadLocal<Load> LOAD = new ThreadLocal<>();

    private ClipboardImageMimeCache() { }

    /** One list load on the current thread. */
    static final class Load implements AutoCloseable {
        final Context context;
        final ClassLoader loader;
        final Uri clips;
        final Load outer;
        boolean prefetched;
        int resolved;

        Load(Context context, ClassLoader loader, Uri clips) {
            this.context = context;
            this.loader = loader;
            this.clips = clips;
            outer = LOAD.get();
            LOAD.set(this);
        }

        @Override public void close() {
            if (outer == null) LOAD.remove();
            else LOAD.set(outer);
        }
    }

    /** Lfsr.g(Context, String) entry. Null keeps the stock lookup. */
    public static String cachedMime(Context context, String uri) {
        if (uri == null || !uri.startsWith("content://media/")) return null;
        String known = KNOWN.get(uri);
        if (known != null) return known;
        Load load = LOAD.get();
        if (load == null) return null;
        try {
            if (isMissing(uri)) return "";
            if (load.prefetched || !MEDIA_ITEM.matcher(uri).matches()) return null;
            load.prefetched = true;
            prefetch(load);
            known = KNOWN.get(uri);
            return known != null ? known : isMissing(uri) ? "" : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static boolean isMissing(String uri) {
        Long since = MISSING.get(uri);
        if (since == null) return false;
        if (SystemClock.elapsedRealtime() - since < MISSING_TTL_MS) return true;
        MISSING.remove(uri);
        return false;
    }

    private static void prefetch(Load load) throws Exception {
        Method mimeOfFile = Class.forName("sld", false, load.loader)
                .getDeclaredMethod("e", File.class);
        mimeOfFile.setAccessible(true);
        if (KNOWN.size() > MAX_ENTRIES) KNOWN.clear();
        if (MISSING.size() > MAX_ENTRIES) MISSING.clear();

        Map<String, Set<Long>> idsByCollection = new LinkedHashMap<>();
        ContentResolver resolver = load.context.getContentResolver();
        try (Cursor cursor = resolver.query(load.clips, new String[] { "uri" },
                "uri LIKE 'content://media/%'", null, null)) {
            if (cursor == null) return;
            int column = cursor.getColumnIndexOrThrow("uri");
            while (cursor.moveToNext()) {
                String uri = cursor.getString(column);
                if (uri == null || KNOWN.containsKey(uri) || isMissing(uri)) continue;
                Matcher item = MEDIA_ITEM.matcher(uri);
                // A non-canonical id ("007") would not match the row it is keyed by.
                if (!item.matches() || !item.group(2).equals(
                        Long.toString(Long.parseLong(item.group(2))))) continue;
                idsByCollection.computeIfAbsent(item.group(1), key -> new HashSet<>())
                        .add(Long.valueOf(item.group(2)));
            }
        }

        Map<String, String> mimeByExtension = new HashMap<>();
        for (Map.Entry<String, Set<Long>> entry : idsByCollection.entrySet()) {
            List<Long> ids = new ArrayList<>(entry.getValue());
            for (int from = 0; from < ids.size(); from += CHUNK) {
                resolve(load, resolver, entry.getKey(),
                        ids.subList(from, Math.min(ids.size(), from + CHUNK)),
                        mimeOfFile, mimeByExtension);
            }
        }
    }

    private static void resolve(Load load, ContentResolver resolver, String collection,
            List<Long> ids, Method mimeOfFile, Map<String, String> mimeByExtension) {
        StringBuilder selection = new StringBuilder("_id IN (");
        for (int i = 0; i < ids.size(); i++) {
            if (i > 0) selection.append(',');
            selection.append(ids.get(i).longValue());
        }
        Bundle arguments = new Bundle();
        arguments.putString(ContentResolver.QUERY_ARG_SQL_SELECTION,
                selection.append(')').toString());
        // Stock reads each image by its own URI, which also finds trashed and pending ones.
        arguments.putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_INCLUDE);
        arguments.putInt(MediaStore.QUERY_ARG_MATCH_PENDING, MediaStore.MATCH_INCLUDE);
        Map<String, String> found = new HashMap<>();
        try (Cursor cursor = resolver.query(Uri.parse(collection),
                new String[] { "_id", "_data" }, arguments, null)) {
            if (cursor == null) return;
            while (cursor.moveToNext()) {
                String path = cursor.getString(1);
                if (path == null) continue;
                String name = path.substring(path.lastIndexOf('/') + 1);
                String extension = name.substring(name.lastIndexOf('.') + 1);
                String mime = mimeByExtension.get(extension);
                if (mime == null) {
                    mime = (String) mimeOfFile.invoke(null, new File(path));
                    if (mime == null) continue;
                    // Without a dot the "extension" is the whole name: not worth sharing.
                    if (name.indexOf('.') >= 0) mimeByExtension.put(extension, mime);
                }
                found.put(collection + '/' + cursor.getLong(0), mime);
            }
        } catch (Throwable ignored) {
            return; // Unresolved rows keep the stock per-image lookup.
        }
        KNOWN.putAll(found);
        load.resolved += found.size();
        long now = SystemClock.elapsedRealtime();
        for (Long id : ids) {
            String uri = collection + '/' + id;
            if (!found.containsKey(uri)) MISSING.put(uri, now);
        }
    }

    static void resetForTest() {
        KNOWN.clear();
        MISSING.clear();
        LOAD.remove();
    }
}
