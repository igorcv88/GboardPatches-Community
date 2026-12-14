package dev.jason.gboardpatches.extension.toprowswipe;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.content.SharedPreferences;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import java.util.ArrayList;
import java.util.List;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class SnippetsTest {
    @Test public void restoreRejectsInvalidKeysAndKeepsFirstIdentity() {
        String id = "1234567890abcdef1234567890abcdef";
        String raw = "[{id:'clipboard',label:'override'},{id:'"+id+"',label:'first',group:'work'},"
                +"{id:'"+id+"',label:'second',pin:true}]";
        var items = Snippets.decode(raw);
        assertEquals(1,items.size());
        var item = items.get(Snippets.PREFIX+id);
        assertFalse(item.pinned);
        assertEquals("work",item.group);
        assertEquals("first",item.slot.displayText);
    }

    @Test public void corruptOrOversizedStoreCannotDispatch() {
        assertTrue(Snippets.decode("[").isEmpty());
        assertTrue(Snippets.decode(" ".repeat(524289)).isEmpty());
        assertFalse(Snippets.invoke("clipboard"));
    }
}
