package dev.jason.gboardpatches.extension.clipboard;

import android.graphics.Bitmap;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
public final class ClipboardLazyThumbnailRuntimeTest {
    private static ClipboardLazyThumbnailRuntime.Key key(long id, String version) {
        return new ClipboardLazyThumbnailRuntime.Key(id, "content://fixture/preview", version);
    }

    @Test public void cacheIsVersionedAndExpires() {
        ClipboardLazyThumbnailRuntime.PreviewCache cache =
                new ClipboardLazyThumbnailRuntime.PreviewCache(1024 * 1024);
        Bitmap img = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888);
        cache.put(key(1, "a"), img, 100L);
        assertSame(img, cache.get(key(1, "a"), 29_999L));
        assertNull(cache.get(key(1, "b"), 100L));
        assertNull(cache.get(key(2, "a"), 100L));
        assertNull(cache.get(key(1, "a"), 30_100L));
        assertFalse(img.isRecycled());
    }

    @Test public void cacheEvictsByBytesWithoutRecyclingDisplayedImage() {
        Bitmap a = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888);
        Bitmap b = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888);
        ClipboardLazyThumbnailRuntime.PreviewCache cache =
                new ClipboardLazyThumbnailRuntime.PreviewCache(a.getAllocationByteCount());
        cache.put(key(1, "a"), a, 100L);
        cache.put(key(2, "a"), b, 101L);
        assertNull(cache.get(key(1, "a"), 102L));
        assertSame(b, cache.get(key(2, "a"), 102L));
        assertFalse(a.isRecycled());
    }

    @Test public void negativeCacheIsShortAndVersioned() {
        ClipboardLazyThumbnailRuntime.PreviewCache cache =
                new ClipboardLazyThumbnailRuntime.PreviewCache(1024);
        cache.fail(key(1, "a"), 100L);
        assertTrue(cache.failedRecently(key(1, "a"), 5_099L));
        assertFalse(cache.failedRecently(key(1, "b"), 101L));
        assertFalse(cache.failedRecently(key(1, "a"), 5_100L));
    }
}
