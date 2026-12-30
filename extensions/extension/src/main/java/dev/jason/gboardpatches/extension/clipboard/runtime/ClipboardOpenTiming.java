package dev.jason.gboardpatches.extension.clipboard;

import android.os.SystemClock;
import android.util.Log;

/** One log line per clipboard opening: where the time went. Counts and durations only. */
final class ClipboardOpenTiming {
    private static volatile long opened;
    private static volatile long loadStarted;
    private static volatile long loaded;
    private static volatile int items;
    private static volatile int imagesResolved;
    private static volatile long published;

    private ClipboardOpenTiming() { }

    /** The panel is about to open or close; an opening is followed by a load. */
    static void panelChanging() {
        published = 0L;
        opened = SystemClock.uptimeMillis();
    }

    static void loaded(long startedAt, int itemCount, int resolvedImages) {
        items = itemCount;
        imagesResolved = resolvedImages;
        loadStarted = startedAt;
        loaded = SystemClock.uptimeMillis();
    }

    static void listPublished() {
        if (loadStarted != 0L) published = SystemClock.uptimeMillis();
    }

    /** First row bound after the list was published. */
    static void rowBound() {
        long publishedAt = published;
        if (publishedAt == 0L) return;
        published = 0L;
        long start = opened == 0L ? loadStarted : Math.min(opened, loadStarted);
        Log.i(GboardClipboardRuntimeSupport.TAG, GboardClipboardRuntimeSupport.LOG_PREFIX
                + " open-timing totalMs=" + (SystemClock.uptimeMillis() - start)
                + " waitMs=" + (loadStarted - start)
                + " loadMs=" + (loaded - loadStarted)
                + " publishMs=" + (publishedAt - loaded)
                + " firstRowMs=" + (SystemClock.uptimeMillis() - publishedAt)
                + " items=" + items
                + " imagesResolved=" + imagesResolved);
        loadStarted = 0L;
    }
}
