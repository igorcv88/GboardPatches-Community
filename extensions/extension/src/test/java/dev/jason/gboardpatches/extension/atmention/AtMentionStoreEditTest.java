package dev.jason.gboardpatches.extension.atmention;

import static org.junit.Assert.assertEquals;

import android.content.Context;
import java.util.List;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, manifest = Config.NONE)
public final class AtMentionStoreEditTest {
    private Context context;

    @Before
    public void setUp() {
        context = RuntimeEnvironment.getApplication();
        AtMentionStore.resetCacheForTesting();
        AtMentionStore.clearAll(context);
    }

    @After
    public void tearDown() {
        AtMentionStore.resetCacheForTesting();
    }

    @Test
    public void addManualNormalisesRejectsInvalidAndDuplicates() {
        assertEquals(AtMentionStore.EDIT_OK, AtMentionStore.addManual(context, "team"));
        assertEquals(AtMentionStore.EDIT_DUPLICATE, AtMentionStore.addManual(context, "@TEAM"));
        assertEquals(AtMentionStore.EDIT_INVALID, AtMentionStore.addManual(context, "   "));
        assertEquals(AtMentionStore.EDIT_INVALID, AtMentionStore.addManual(context, "@bad token"));
        assertEquals(1, AtMentionStore.countLearned(context));
        assertEquals("@team", AtMentionStore.readEntries(context).get(0).token);
    }

    @Test
    public void renameKeepsTheLearnedCountAndTime() {
        AtMentionStore.recordToken(context, "@grok", 1000L);
        AtMentionStore.recordToken(context, "@grok", 2000L);
        assertEquals(AtMentionStore.EDIT_OK, AtMentionStore.rename(context, "@grok", "@grok2"));
        AtMentionStore.Entry renamed = AtMentionStore.readEntries(context).get(0);
        assertEquals("@grok2", renamed.token);
        assertEquals(2, renamed.count);
        assertEquals(2000L, renamed.lastUsedMs);
    }

    @Test
    public void renameRefusesCollisionsAndMissingEntries() {
        AtMentionStore.addManual(context, "@a1");
        AtMentionStore.addManual(context, "@b1");
        assertEquals(AtMentionStore.EDIT_DUPLICATE, AtMentionStore.rename(context, "@a1", "@B1"));
        assertEquals(AtMentionStore.EDIT_MISSING, AtMentionStore.rename(context, "@zzz", "@c1"));
        assertEquals(AtMentionStore.EDIT_OK, AtMentionStore.rename(context, "@a1", "@A1"));  // casing only
        assertEquals("@A1", find("@a1"));
    }

    @Test
    public void rankedListPutsMostUsedFirst() {
        AtMentionStore.recordToken(context, "@rare", 1L);
        AtMentionStore.recordToken(context, "@often", 2L);
        AtMentionStore.recordToken(context, "@often", 3L);
        List<AtMentionStore.Entry> ranked = AtMentionStore.readEntriesRanked(context);
        assertEquals("@often", ranked.get(0).token);
    }

    private String find(String token) {
        for (AtMentionStore.Entry entry : AtMentionStore.readEntries(context)) {
            if (entry.token.equalsIgnoreCase(token)) return entry.token;
        }
        return null;
    }
}
