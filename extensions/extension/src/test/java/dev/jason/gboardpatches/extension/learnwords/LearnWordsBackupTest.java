package dev.jason.gboardpatches.extension.learnwords;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, manifest = Config.NONE)
public final class LearnWordsBackupTest {
    private static List<WordIndex.Entry> rows(WordIndex.Entry... entries) {
        List<WordIndex.Entry> list = new ArrayList<>();
        for (WordIndex.Entry entry : entries) list.add(entry);
        return list;
    }

    private static WordIndex.Entry find(List<WordIndex.Entry> list, String key) {
        for (WordIndex.Entry entry : list) if (entry.key.equals(key)) return entry;
        return null;
    }

    @Test
    public void encodingRoundTripsAndIgnoresMalformedRows() throws Exception {
        List<WordIndex.Entry> in = rows(new WordIndex.Entry("cafe", "café", 7, 1000L),
                new WordIndex.Entry("zebra", "Zebra", 2, 5L));
        List<WordIndex.Entry> out = LearnWordsBackup.decode(LearnWordsBackup.encode(in));
        assertEquals(2, out.size());
        assertEquals("café", find(out, "cafe").display);
        assertEquals(7, find(out, "cafe").count);
        assertEquals(5L, find(out, "zebra").last);
        assertTrue(LearnWordsBackup.decode(LearnWordsBackup.encode(
                rows(new WordIndex.Entry("bad", "bad", 0, 1L)))).isEmpty());
    }

    @Test
    public void diskMergeKeepsHigherCountAndNewerTimeAndIsIdempotent() {
        Context context = RuntimeEnvironment.getApplication();
        WordStore.mergeIntoDisk(context, rows(new WordIndex.Entry("alpha", "alpha", 5, 100L)));
        int changed = WordStore.mergeIntoDisk(context, rows(
                new WordIndex.Entry("alpha", "ALPHA", 3, 900L),   // lower count, newer time
                new WordIndex.Entry("beta", "beta", 2, 50L)));
        assertEquals(2, changed);
        List<WordIndex.Entry> stored = WordStore.readAllFromDisk(context);
        WordIndex.Entry alpha = find(stored, "alpha");
        assertEquals(5, alpha.count);
        assertEquals(900L, alpha.last);
        assertEquals("alpha", alpha.display);
        assertEquals(0, WordStore.mergeIntoDisk(context, rows(
                new WordIndex.Entry("alpha", "alpha", 5, 900L),
                new WordIndex.Entry("beta", "beta", 2, 50L))));
    }

    @Test
    public void stageExportsTheFileAndRestoreMergesThenEmptiesTheStagingStore() {
        Context context = RuntimeEnvironment.getApplication();
        WordStore.mergeIntoDisk(context, rows(new WordIndex.Entry("gamma", "gamma", 4, 10L)));
        LearnWordsBackup.stage(context);
        String staged = context.getSharedPreferences(LearnWordsBackup.PREF_FILE, Context.MODE_PRIVATE)
                .getString(LearnWordsBackup.KEY, null);
        assertFalse(staged == null || staged.isEmpty());

        context.deleteDatabase("learned_words.db");
        assertTrue(WordStore.readAllFromDisk(context).isEmpty());

        assertTrue(LearnWordsBackup.restoreStaged(context));
        assertEquals(4, find(WordStore.readAllFromDisk(context), "gamma").count);
        assertNull(context.getSharedPreferences(LearnWordsBackup.PREF_FILE, Context.MODE_PRIVATE)
                .getString(LearnWordsBackup.KEY, null));
    }
}
