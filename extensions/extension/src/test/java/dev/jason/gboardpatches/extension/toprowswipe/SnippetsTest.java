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

    @Test public void mergeKeepsExistingIdentityAndDisarmsImportedScripts() throws Exception {
        String first = "a".repeat(32);
        String second = "b".repeat(32);
        String third = "c".repeat(32);
        var existing = Snippets.decode("[{id:'"+first+"',label:'old',pin:true}]");
        String file = "{format:'community-snippets-v1',items:[{id:'"+first+"',label:'overwrite'},"
                + "{id:'"+second+"',label:'other',group:'work'},"
                + "{id:'"+third+"',label:'run',source:'1',js:true,ms:50,pin:true}]}";
        var merged = Snippets.mergeImport(existing,file);
        assertEquals(3, merged.size());
        assertEquals("old", merged.get(Snippets.PREFIX+first).slot.displayText);
        assertTrue(merged.get(Snippets.PREFIX+first).pinned);
        assertFalse(merged.get(Snippets.PREFIX+third).pinned);
        Snippets.move(merged,Snippets.PREFIX+third,-1);
        assertEquals(List.of(Snippets.PREFIX+third,Snippets.PREFIX+second,Snippets.PREFIX+first),
                new ArrayList<>(Snippets.decode(Snippets.encode(merged)).keySet()));
    }

    @Test(expected = org.json.JSONException.class)
    public void invalidImportIsRejectedAsAUnit() throws Exception {
        Snippets.mergeImport(new java.util.LinkedHashMap<>(),
                "{format:'community-snippets-v1',items:[{id:'clipboard',label:'bad'}]}");
    }
}
