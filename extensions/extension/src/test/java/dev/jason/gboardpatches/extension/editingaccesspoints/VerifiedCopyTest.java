package dev.jason.gboardpatches.extension.editingaccesspoints;

import android.view.inputmethod.*;
import java.lang.reflect.Proxy;
import org.junit.Test;
import static org.junit.Assert.*;

public class VerifiedCopyTest {
    static final class Host implements EditorActionSession.Editor {
        String text = "prefix token suffix", exposed, clip = "old";
        int start = 7, end = 12, calls, writes;
        long stamp = 1;
        boolean nativeCopy, partial, denied;
        Runnable later;
        final InputConnection raw = (InputConnection) Proxy.newProxyInstance(
                getClass().getClassLoader(), new Class[]{InputConnection.class}, (p,m,a) -> {
            switch (m.getName()) {
                case "getSelectedText": return exposed;
                case "getExtractedText":
                    ExtractedText e = new ExtractedText();
                    e.text = text; e.selectionStart = start; e.selectionEnd = end;
                    e.partialStartOffset = partial ? 1 : -1; e.partialEndOffset = -1;
                    return e;
                case "performContextMenuAction":
                    calls++;
                    if (nativeCopy) publish("token");
                    return true;
                default: throw new AssertionError(m.getName());
            }
        });
        public InputConnection connection() { return raw; }
        public boolean allowSnapshots() { return !denied; }
        public void afterHostTurn(Runnable task) { later = task; }
        public long copyState(String selected) { return selected.equals(clip) ? MATCH : stamp; }
        void publish(String value) { writes++; stamp++; clip = value; }
        public boolean copyPlain(String value, long expected) {
            if (stamp != expected) return false;
            publish(value); return true;
        }
        void flush() { if (later != null) later.run(); }
    }
    @Test public void opaqueSelectionUsesOnlyVerifiedRangeAndNeverDuplicatesNativeCopy() {
        for (int mode = 0; mode < 4; mode++) {
            Host h = new Host();
            if (mode == 1) h.nativeCopy = true;
            if (mode == 2) h.exposed = "token";
            if (mode == 3) { h.start = 12; h.end = 7; }
            EditorActionSession s = new EditorActionSession(); s.begin(h);
            assertEquals(h.nativeCopy, s.execute(EditorAction.COPY));
            if (mode == 2) h.publish("token");
            h.flush();
            assertEquals(1, h.calls); assertEquals(1, h.writes); assertEquals("token", h.clip);
        }
    }
    @Test public void noGuessOrOverwriteWhenEvidenceChanges() {
        for (int mode = 0; mode < 10; mode++) {
            Host h = new Host();
            EditorActionSession s = new EditorActionSession(); s.begin(h);
            switch (mode) {
                case 0 -> h.partial = true;
                case 1 -> h.end = h.start;
                case 2 -> h.exposed = "different";
                case 3 -> h.denied = true;
                case 4 -> h.stamp = -1;
            }
            s.execute(EditorAction.COPY);
            switch (mode) {
                case 5 -> s.end();
                case 6 -> h.publish("other");
                case 7 -> h.start++;
                case 8 -> s.onSelectionUpdated(7,12,7,12);
                case 9 -> h.text += "!";
            }
            h.flush();
            assertEquals(mode == 6 ? 1 : 0, h.writes);
            assertEquals(mode == 6 ? "other" : "old", h.clip);
        }
    }
}
