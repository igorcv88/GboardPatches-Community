package dev.jason.gboardpatches.extension.clipboard;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.SystemClock;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowContentResolver;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33)
public final class ClipboardImageMimeCacheTest {
    private static final Uri CLIPS = Uri.parse("content://mimeclips/clips");
    private static final String IMAGES = "content://media/external/images/media/";

    private Context context;
    private final Clips clips = new Clips();
    private final Media media = new Media();

    @Before
    public void setUp() {
        context = RuntimeEnvironment.getApplication();
        ClipboardImageMimeCache.resetForTest();
        ShadowContentResolver.registerProviderInternal("mimeclips", clips);
        ShadowContentResolver.registerProviderInternal("media", media);
    }

    @Test
    public void manyScreenshotsCostOneMediaStoreQueryAndNoneAfterwards() {
        for (int i = 1; i <= 400; i++) {
            clips.uris.add(IMAGES + i);
            media.paths.put((long) i, "/storage/emulated/0/Pictures/Screenshots/s" + i
                    + (i % 2 == 0 ? ".png" : ".jpg"));
        }
        try (ClipboardImageMimeCache.Load load = load()) {
            for (int i = 1; i <= 400; i++) {
                assertEquals(i % 2 == 0 ? "image/png" : "image/jpeg", mime(IMAGES + i));
            }
            assertEquals(400, load.resolved);
        }
        assertEquals(1, media.queries);
        try (ClipboardImageMimeCache.Load load = load()) {
            for (int i = 1; i <= 400; i++) mime(IMAGES + i);
            assertEquals(0, load.resolved);
        }
        assertEquals(1, media.queries);
        assertEquals(1, clips.queries);
        // Known values also serve callers outside a list load.
        assertEquals("image/png", mime(IMAGES + 2));
    }

    @Test
    public void deletedScreenshotIsEmptyInAListAndStockOutsideIt() {
        clips.uris.add(IMAGES + 7);
        for (int round = 0; round < 3; round++) {
            try (ClipboardImageMimeCache.Load load = load()) {
                assertEquals("", mime(IMAGES + 7));
            }
        }
        assertEquals(1, media.queries);
        assertNull(mime(IMAGES + 7));

        SystemClock.setCurrentTimeMillis(SystemClock.uptimeMillis()
                + ClipboardImageMimeCache.MISSING_TTL_MS);
        media.paths.put(7L, "/storage/emulated/0/x.png");
        try (ClipboardImageMimeCache.Load load = load()) {
            assertEquals("image/png", mime(IMAGES + 7));
        }
    }

    @Test
    public void everythingElseKeepsTheStockLookup() {
        assertNull(mime(IMAGES + 1)); // No load in progress.
        String own = "content://" + context.getPackageName() + ".fileprovider/clip/1.png";
        String picker = "content://media/picker/0/com.example/media/12";
        clips.uris.add(own);
        clips.uris.add(picker);
        try (ClipboardImageMimeCache.Load load = load()) {
            assertNull(mime(null));
            assertNull(mime(own));
            assertNull(mime(picker));
            assertNull(mime("content://com.example.provider/item/3"));
        }
        assertEquals(0, media.queries);
    }

    @Test
    public void failedMediaStoreQueryFallsBackToStock() {
        clips.uris.add(IMAGES + 5);
        media.fail = true;
        try (ClipboardImageMimeCache.Load load = load()) {
            assertNull(mime(IMAGES + 5));
            assertNull(mime(IMAGES + 5));
        }
        assertEquals(1, media.queries);
        media.fail = false;
        media.paths.put(5L, "/a/b.png");
        try (ClipboardImageMimeCache.Load load = load()) {
            assertEquals("image/png", mime(IMAGES + 5));
        }
    }

    @Test
    public void largeListsAreSplitIntoChunks() {
        for (int i = 1; i <= 1_200; i++) {
            clips.uris.add(IMAGES + i);
            media.paths.put((long) i, "/a/" + i + ".png");
        }
        try (ClipboardImageMimeCache.Load load = load()) {
            assertEquals("image/png", mime(IMAGES + 1_200));
            assertEquals(1_200, load.resolved);
        }
        assertEquals(3, media.queries);
        assertTrue(media.largest <= 500);
    }

    private ClipboardImageMimeCache.Load load() {
        return new ClipboardImageMimeCache.Load(context, getClass().getClassLoader(), CLIPS);
    }

    private String mime(String uri) {
        return ClipboardImageMimeCache.cachedMime(context, uri);
    }

    private abstract static class ReadOnly extends ContentProvider {
        int queries;
        @Override public boolean onCreate() { return true; }
        @Override public String getType(Uri uri) { return null; }
        @Override public Uri insert(Uri uri, ContentValues values) { return null; }
        @Override public int delete(Uri uri, String where, String[] args) { return 0; }
        @Override public int update(Uri uri, ContentValues values, String where, String[] args) {
            return 0;
        }
    }

    private static final class Clips extends ReadOnly {
        final List<String> uris = new ArrayList<>();
        @Override public Cursor query(Uri uri, String[] projection, String selection,
                String[] args, String order) {
            queries++;
            MatrixCursor cursor = new MatrixCursor(projection);
            for (String value : uris) {
                if (value.startsWith("content://media/")) cursor.addRow(new Object[] { value });
            }
            return cursor;
        }
    }

    private static final class Media extends ReadOnly {
        final Map<Long, String> paths = new TreeMap<>();
        boolean fail;
        int largest;
        @Override public Cursor query(Uri uri, String[] projection, String selection,
                String[] args, String order) {
            queries++;
            if (fail) throw new SecurityException("no access");
            MatrixCursor cursor = new MatrixCursor(projection);
            Matcher ids = Pattern.compile("\\d+").matcher(selection);
            int asked = 0;
            while (ids.find()) {
                asked++;
                String path = paths.get(Long.valueOf(ids.group()));
                if (path != null) cursor.addRow(new Object[] { Long.valueOf(ids.group()), path });
            }
            largest = Math.max(largest, asked);
            return cursor;
        }
    }
}
