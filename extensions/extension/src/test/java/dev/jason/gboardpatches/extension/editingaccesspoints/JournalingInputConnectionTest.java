package dev.jason.gboardpatches.extension.editingaccesspoints;

import android.view.inputmethod.InputConnection;
import android.view.inputmethod.ExtractedText;
import java.lang.reflect.Proxy;
import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import static org.junit.Assert.*;

/** Keyboard edits through the wrapper become host-independent undo/redo steps. */
@RunWith(RobolectricTestRunner.class)
public class JournalingInputConnectionTest {
    /** Minimal editor whose host undo does nothing, like many non-EditText editors. */
    static final class FakeEditor {
        final StringBuilder text = new StringBuilder();
        String clipboard = "pasted 😃\n";
        boolean lengthEnd, functional;
        int start, end, composeStart = -1, composeEnd = -1, hostUndo, mutations;
        final InputConnection connection = (InputConnection) Proxy.newProxyInstance(
                FakeEditor.class.getClassLoader(), new Class<?>[] {InputConnection.class},
                (proxy, method, args) -> {
                    switch (method.getName()) {
                        case "commitText": mutations++; replace(String.valueOf(args[0]), false); return true;
                        case "setComposingText": mutations++; replace(String.valueOf(args[0]), true); return true;
                        case "finishComposingText": composeStart = composeEnd = -1; return true;
                        case "deleteSurroundingText": {
                            mutations++;
                            int before = (Integer) args[0], after = (Integer) args[1];
                            int a = Math.max(0, start - before), b = Math.min(text.length(), end + after);
                            text.delete(end, b); text.delete(a, start); start = end = a; return true;
                        }
                        case "setSelection": start = (Integer) args[0]; end = (Integer) args[1]; return true;
                        case "getExtractedText": {
                            ExtractedText extracted = new ExtractedText();
                            extracted.text = text.toString(); extracted.startOffset = 0;
                            extracted.partialStartOffset = -1;
                            extracted.partialEndOffset = lengthEnd ? text.length() : -1;
                            extracted.selectionStart = start; extracted.selectionEnd = end;
                            return extracted;
                        }
                        case "performContextMenuAction": {
                            int id = (Integer) args[0];
                            if (id == android.R.id.paste || id == android.R.id.pasteAsPlainText) {
                                replace(clipboard, false);
                            } else if (id == android.R.id.cut) {
                                replace("", false);
                            } else {
                                hostUndo++;
                                if (functional && id == android.R.id.undo) {
                                    text.delete(text.length() - clipboard.length(), text.length());
                                    start = end = text.length();
                                } else if (functional && id == android.R.id.redo) replace(clipboard, false);
                            }
                            return true;
                        }
                        case "beginBatchEdit": case "endBatchEdit": return true;
                        default:
                            if (method.getReturnType() == boolean.class) return false;
                            if (method.getReturnType() == int.class) return 0;
                            return null;
                    }
                });
        void replace(String value, boolean composing) {
            int a = composeStart >= 0 ? composeStart : Math.min(start, end);
            int b = composeStart >= 0 ? composeEnd : Math.max(start, end);
            text.replace(a, b, value);
            start = end = a + value.length();
            if (composing) { composeStart = a; composeEnd = a + value.length(); }
            else composeStart = composeEnd = -1;
        }
        ImeEditJournal.State state() { return new ImeEditJournal.State(text.toString(), start, end); }
    }

    private FakeEditor setUp(EditorActionSession session) {
        FakeEditor editor = new FakeEditor();
        JournalingInputConnection.setReader(connection -> editor.state());
        JournalingInputConnection.setPolicy(() -> true);
        session.begin(new EditorActionSession.Editor() {
            @Override public InputConnection connection() { return editor.connection; }
            @Override public boolean allowSnapshots() { return true; }
        });
        return editor;
    }

    private static final class ExternalHost implements EditorActionSession.Editor {
        final FakeEditor host = new FakeEditor();
        final EditorActionSession session = new EditorActionSession();
        int reads;
        Runnable duringRead;
        boolean denied;
        Runnable pending;
        ExternalHost(String initial, int start, int end) {
            host.text.append(initial);
            host.start = start;
            host.end = end;
            host.lengthEnd = true;
            JournalingInputConnection.setPolicy(() -> true);
            JournalingInputConnection.wrap(host.connection);
            session.begin(this);
            session.scheduleInitialReference();
            flush();
        }
        public InputConnection connection() { return host.connection; }
        public boolean allowSnapshots() { return !denied; }
        public void afterHostTurn(Runnable task) { pending = task; }
        void flush() { Runnable task = pending; pending = null; if (task != null) task.run(); }
        public String plainClipForUndo() {
            reads++;
            if (duringRead != null) duringRead.run();
            return host.clipboard;
        }
    }

    @Test public void externalPasteFromEmptyMiddleOrSelectionRoundTripsOnce() {
        for (int i = 0; i < 3; i++) {
            String initial = i == 0 ? "" : "abcdef";
            ExternalHost x = new ExternalHost(initial, i == 0 ? 0 : 2, i == 2 ? 5 : i == 0 ? 0 : 2);
            x.host.replace(x.host.clipboard, false);
            String after = x.host.text.toString();
            assertFalse(x.session.execute(EditorAction.UNDO));
            x.flush();
            assertEquals(initial, x.host.text.toString());
            assertTrue(x.session.execute(EditorAction.REDO));
            assertEquals(after, x.host.text.toString());
            assertEquals(1, x.reads);
            assertEquals(1, x.host.hostUndo);
        }
    }

    @Test public void otherHostsKeepNativeUndoWithoutConsultingClipboard() {
        ExternalHost x = new ExternalHost("", 0, 0);
        x.host.functional = true;
        JournalingInputConnection.wrap(x.host.connection).commitText("hey", 1);
        x.host.replace(x.host.clipboard, false);
        assertTrue(x.session.execute(EditorAction.UNDO));
        x.flush();
        assertEquals("hey", x.host.text.toString());
        assertTrue(x.session.execute(EditorAction.REDO));
        assertEquals(2, x.host.hostUndo);
        assertEquals(1, x.host.mutations); // Only the initial typed word.
        assertEquals(0, x.reads);
        assertEquals("hey" + x.host.clipboard, x.host.text.toString());
    }

    @Test public void lateNativeUndoAndSessionChangesCancelLocalReplacement() {
        for (int mode = 0; mode < 5; mode++) {
            ExternalHost x = new ExternalHost("abc", 3, 3);
            x.host.replace(x.host.clipboard, false);
            assertFalse(x.session.execute(EditorAction.UNDO));
            assertNotNull(x.pending);
            switch (mode) {
                case 0 -> { x.host.text.setLength(3); x.host.start = x.host.end = 3; }
                case 1 -> x.session.end();
                case 2 -> x.session.onSelectionUpdated(0, 0, -1, -1);
                case 3 -> x.denied = true;
                case 4 -> x.session.onSelectionUpdated(3, 3, 0, 3);
            }
            x.flush();
            assertEquals(0, x.reads);
            assertEquals(0, x.host.mutations);
            assertEquals(1, x.host.hostUndo);
        }
    }

    @Test public void delayedHostUndoAfterTypingLeavesRedoAndNextPasteNative() {
        ExternalHost x = new ExternalHost("", 0, 0);
        InputConnection keyboard = JournalingInputConnection.wrap(x.host.connection);
        keyboard.commitText("hey", 1);
        x.host.replace(x.host.clipboard, false);
        assertFalse(x.session.execute(EditorAction.UNDO));
        x.host.text.setLength(3);
        x.host.start = x.host.end = 3;
        x.session.onSelectionUpdated(3, 3, -1, -1);
        x.flush();
        x.host.functional = true;
        assertTrue(x.session.execute(EditorAction.REDO));
        assertEquals("hey" + x.host.clipboard, x.host.text.toString());
        keyboard.commitText("!", 1);
        x.host.functional = false; // A slow response must not trigger a competing edit.
        x.host.replace(x.host.clipboard, false);
        assertFalse(x.session.execute(EditorAction.UNDO));
        assertNull(x.pending);
        assertEquals(3, x.host.hostUndo);
        assertEquals(0, x.reads);
        assertEquals(2, x.host.mutations);
    }

    @Test public void gestureAfterTypingPreservesPreviousUndoStep() {
        ExternalHost x = new ExternalHost("", 0, 0);
        JournalingInputConnection.wrap(x.host.connection).commitText("hey", 1);
        x.host.replace(x.host.clipboard, false);
        assertFalse(x.session.execute(EditorAction.UNDO));
        x.flush();
        assertEquals("hey", x.host.text.toString());
        assertTrue(x.session.execute(EditorAction.UNDO));
        assertEquals("", x.host.text.toString());
        assertEquals(1, x.reads);
    }

    @Test public void neverGuessExternalPasteOrApplyAcrossFocusAndTextChanges() {
        for (int mode = 0; mode < 8; mode++) {
            ExternalHost x = new ExternalHost("abc", 1, 1);
            x.host.replace(x.host.clipboard, false);
            switch (mode) {
                case 0 -> x.host.clipboard = null;
                case 1 -> x.host.clipboard = "different";
                case 2 -> x.host.start = x.host.end = 0;
                case 3 -> x.host.text.setCharAt(0, 'x');
                case 4 -> x.denied = true;
                case 5 -> x.duringRead = x.session::end;
                case 6 -> x.duringRead = () -> x.host.text.append('X');
                case 7 -> x.session.onSelectionUpdated(1, 1, 0, 1);
            }
            assertFalse(x.session.execute(EditorAction.UNDO));
            x.flush();
            assertEquals(0, x.host.mutations);
            if (mode == 2 || mode == 3 || mode == 4 || mode == 7) assertEquals(0, x.reads);
        }
    }

    @After public void tearDown() {
        JournalingInputConnection.setReader(null);
        JournalingInputConnection.setPolicy(null);
        JournalingInputConnection.resetAll();
    }

    @Test public void fullTextWithEndLengthSupportsTypingUndoAndRedo() {
        EditorActionSession session = new EditorActionSession();
        FakeEditor host = setUp(session);
        host.lengthEnd = true;
        JournalingInputConnection.setReader(null);
        InputConnection keyboard = JournalingInputConnection.wrap(host.connection);
        keyboard.commitText("hello", 1);
        assertTrue(session.execute(EditorAction.UNDO));
        assertEquals("", host.text.toString());
        assertTrue(session.execute(EditorAction.REDO));
        assertEquals("hello", host.text.toString());
        assertEquals(0, host.hostUndo);
    }

    @Test public void oneCharacterScriptIsIndependentFromAdjacentTyping() {
        EditorActionSession session = new EditorActionSession();
        FakeEditor editor = setUp(session);
        InputConnection keyboard = JournalingInputConnection.wrap(editor.connection);
        keyboard.commitText("a", 1);
        JournalingInputConnection.scriptBoundary(keyboard);
        keyboard.commitText("b", 1);
        JournalingInputConnection.scriptBoundary(keyboard);
        keyboard.commitText("c", 1);
        for (String expected : new String[]{"ab", "a", ""}) {
            assertTrue(session.execute(EditorAction.UNDO));
            assertEquals(expected, editor.text.toString());
        }
        for (String expected : new String[]{"a", "ab", "abc"}) {
            assertTrue(session.execute(EditorAction.REDO));
            assertEquals(expected, editor.text.toString());
        }
        assertEquals(0, editor.hostUndo);
    }

    @Test public void wrapperIsStableTransparentAndUnwraps() {
        FakeEditor editor = new FakeEditor();
        InputConnection wrapped = JournalingInputConnection.wrap(editor.connection);
        assertSame(wrapped, JournalingInputConnection.wrap(editor.connection));
        assertSame(wrapped, JournalingInputConnection.wrap(wrapped));
        assertSame(editor.connection, JournalingInputConnection.unwrap(wrapped));
        assertNull(JournalingInputConnection.wrap(null));
        wrapped.commitText("abc", 1);
        assertEquals("abc", editor.text.toString());
    }

    @Test public void undoAndRedoComposedTypingWithoutHostUndo() {
        EditorActionSession session = new EditorActionSession();
        FakeEditor editor = setUp(session);
        InputConnection keyboard = JournalingInputConnection.wrap(editor.connection);
        keyboard.setComposingText("h", 1);
        keyboard.setComposingText("hi", 1);
        keyboard.commitText("hi ", 1);
        keyboard.beginBatchEdit();
        keyboard.setComposingText("there", 1);
        keyboard.endBatchEdit();
        keyboard.finishComposingText();
        assertEquals("hi there", editor.text.toString());

        assertTrue(session.execute(EditorAction.UNDO));
        assertEquals("hi ", editor.text.toString());
        assertEquals(3, editor.start);
        assertTrue(session.execute(EditorAction.UNDO));
        assertEquals("", editor.text.toString());
        assertTrue(session.execute(EditorAction.REDO));
        assertEquals("hi ", editor.text.toString());
        assertEquals(0, editor.hostUndo);
    }

    @Test public void undoRestoresBackspacedText() {
        EditorActionSession session = new EditorActionSession();
        FakeEditor editor = setUp(session);
        editor.text.append("keep this"); editor.start = editor.end = 9;
        InputConnection keyboard = JournalingInputConnection.wrap(editor.connection);
        keyboard.deleteSurroundingText(1, 0);
        keyboard.deleteSurroundingText(1, 0);
        assertEquals("keep th", editor.text.toString());
        assertTrue(session.execute(EditorAction.UNDO));
        assertEquals("keep this", editor.text.toString());
        assertEquals(9, editor.start);
    }

    @Test public void externalEditFallsBackToHostAndClearsJournal() {
        EditorActionSession session = new EditorActionSession();
        FakeEditor editor = setUp(session);
        InputConnection keyboard = JournalingInputConnection.wrap(editor.connection);
        keyboard.commitText("ok", 1);
        editor.text.append("!"); editor.start = editor.end = 3; // App-side change.
        session.execute(EditorAction.UNDO);
        assertEquals("ok!", editor.text.toString());
        assertEquals(1, editor.hostUndo); // Delegated, never applied over the external change.
    }

    @Test public void deniedPolicyRecordsNothing() {
        EditorActionSession session = new EditorActionSession();
        FakeEditor editor = setUp(session);
        JournalingInputConnection.setPolicy(() -> false);
        InputConnection keyboard = JournalingInputConnection.wrap(editor.connection);
        keyboard.commitText("secret", 1);
        session.execute(EditorAction.UNDO);
        assertEquals("secret", editor.text.toString());
        assertEquals(1, editor.hostUndo);
    }

    @Test public void wrapperEqualsItsEditorConnection() {
        FakeEditor editor = new FakeEditor();
        InputConnection wrapped = JournalingInputConnection.wrap(editor.connection);
        // Loup.az(): Objects.equals(getCurrentInputConnection(), binding.getConnection()).
        assertTrue(java.util.Objects.equals(wrapped, editor.connection));
        assertEquals(editor.connection.hashCode(), wrapped.hashCode());
        assertFalse(wrapped.equals(new FakeEditor().connection));
    }

    /** Mirrors Loup.az() (0x2f01e4): returns !Objects.equals(current, binding.getConnection()). */
    private static boolean realEditorBound(InputConnection current, InputConnection binding) {
        return !java.util.Objects.equals(current, binding);
    }

    @Test public void loupAzKeepsDummyAndRealConnectionSemantics() {
        FakeEditor dummy = new FakeEditor(), editor = new FakeEditor();
        // No editor started: IMS returns the binding's own (dummy) connection.
        assertFalse(realEditorBound(JournalingInputConnection.wrap(dummy.connection), dummy.connection));
        // Editor started: current connection differs from the binding connection.
        assertTrue(realEditorBound(JournalingInputConnection.wrap(editor.connection), dummy.connection));
    }

    @Test public void composingRunCostsOneSnapshotPair() {
        EditorActionSession session = new EditorActionSession();
        FakeEditor editor = setUp(session);
        JournalingInputConnection.drainCounters();
        int[] reads = {0};
        JournalingInputConnection.setReader(connection -> { reads[0]++; return editor.state(); });
        InputConnection keyboard = JournalingInputConnection.wrap(editor.connection);
        for (String partial : new String[] {"p", "pa", "pal", "pala", "palav", "palavr", "palavra"}) {
            keyboard.beginBatchEdit();
            keyboard.setComposingText(partial, 1);
            keyboard.endBatchEdit();
        }
        assertEquals(1, reads[0]);
        keyboard.commitText("palavra ", 1);
        assertEquals(2, reads[0]);
        String counters = JournalingInputConnection.drainCounters();
        assertTrue(counters, counters.startsWith("commit=1 compose=7 delete=0"));
        assertTrue(counters, counters.endsWith("snapshots=2"));
        assertNull(JournalingInputConnection.drainCounters());
        assertTrue(session.execute(EditorAction.UNDO));
        assertEquals("", editor.text.toString());
    }

    @Test public void undoWhileComposingSealsTheRunFirst() {
        EditorActionSession session = new EditorActionSession();
        FakeEditor editor = setUp(session);
        InputConnection keyboard = JournalingInputConnection.wrap(editor.connection);
        keyboard.commitText("ok ", 1);
        keyboard.setComposingText("wor", 1);
        assertTrue(session.execute(EditorAction.UNDO));
        assertEquals("ok ", editor.text.toString());
        assertTrue(session.execute(EditorAction.UNDO));
        assertEquals("", editor.text.toString());
    }

    @Test public void reversalIsNotRecordedAsKeyboardEdit() {
        EditorActionSession session = new EditorActionSession();
        FakeEditor editor = setUp(session);
        InputConnection keyboard = JournalingInputConnection.wrap(editor.connection);
        keyboard.commitText("word", 1);
        int before = editor.mutations;
        assertTrue(session.execute(EditorAction.UNDO));
        assertEquals(before + 1, editor.mutations);
        assertEquals(0, JournalingInputConnection.forConnection(editor.connection).journal.undoSize());
        assertEquals(1, JournalingInputConnection.forConnection(editor.connection).journal.redoSize());
    }

    @Test public void toolbarPasteAndTypingShareOrderedHistory() {
        EditorActionSession session = new EditorActionSession();
        FakeEditor editor = setUp(session);
        InputConnection keyboard = JournalingInputConnection.wrap(editor.connection);
        keyboard.commitText("hello ", 1);
        assertTrue(session.execute(EditorAction.PASTE));
        keyboard.commitText("end", 1);
        assertEquals("hello pasted 😃\nend", editor.text.toString());
        assertTrue(session.execute(EditorAction.UNDO));
        assertEquals("hello pasted 😃\n", editor.text.toString());
        assertTrue(session.execute(EditorAction.UNDO));
        assertEquals("hello ", editor.text.toString());
        assertTrue(session.execute(EditorAction.UNDO));
        assertEquals("", editor.text.toString());
        assertFalse(session.execute(EditorAction.UNDO));
        assertEquals(0, editor.hostUndo); // No unrelated native undo after exhaustion.
        assertTrue(session.execute(EditorAction.REDO));
        assertTrue(session.execute(EditorAction.REDO));
        assertTrue(session.execute(EditorAction.REDO));
        assertEquals("hello pasted 😃\nend", editor.text.toString());
        assertFalse(session.execute(EditorAction.REDO));
        assertEquals(0, editor.hostUndo);
    }

    @Test public void nativeClipboardCardAndTypingShareOrderedHistory() {
        EditorActionSession session = new EditorActionSession();
        FakeEditor editor = setUp(session);
        InputConnection keyboard = JournalingInputConnection.wrap(editor.connection);
        keyboard.commitText("before ", 1);
        long token = session.beginNativePaste(editor.clipboard);
        assertTrue(token > 0);
        editor.replace(editor.clipboard, false); // Gboard's stock event bus, not the wrapper.
        session.observeNativePaste();
        keyboard.commitText("after", 1);
        assertTrue(session.execute(EditorAction.UNDO));
        assertEquals("before " + editor.clipboard, editor.text.toString());
        assertTrue(session.execute(EditorAction.UNDO));
        assertEquals("before ", editor.text.toString());
        assertTrue(session.execute(EditorAction.UNDO));
        assertEquals("", editor.text.toString());
        assertTrue(session.execute(EditorAction.REDO));
        assertTrue(session.execute(EditorAction.REDO));
        assertTrue(session.execute(EditorAction.REDO));
        assertEquals("before " + editor.clipboard + "after", editor.text.toString());
        assertEquals(0, editor.hostUndo);
    }

    @Test public void contextPastePlainTextAndCutAreIndependentSteps() {
        EditorActionSession session = new EditorActionSession();
        FakeEditor editor = setUp(session);
        InputConnection keyboard = JournalingInputConnection.wrap(editor.connection);
        keyboard.commitText("abc", 1);
        assertTrue(keyboard.performContextMenuAction(android.R.id.pasteAsPlainText));
        assertEquals("abc" + editor.clipboard, editor.text.toString());
        keyboard.setSelection(0, 3);
        assertTrue(keyboard.performContextMenuAction(android.R.id.cut));
        assertEquals(editor.clipboard, editor.text.toString());
        assertTrue(session.execute(EditorAction.UNDO));
        assertEquals("abc" + editor.clipboard, editor.text.toString());
        assertTrue(session.execute(EditorAction.UNDO));
        assertEquals("abc", editor.text.toString());
        assertTrue(session.execute(EditorAction.UNDO));
        assertEquals("", editor.text.toString());
        assertEquals(0, editor.hostUndo);
    }

    @Test public void directMultiCharacterCommitDoesNotMergeWithAdjacentTyping() {
        EditorActionSession session = new EditorActionSession();
        FakeEditor editor = setUp(session);
        InputConnection keyboard = JournalingInputConnection.wrap(editor.connection);
        keyboard.commitText("a", 1);
        keyboard.commitText("b", 1);
        keyboard.commitText("CLIP", 1); // Clipboard chip / suggestion via commitText.
        keyboard.commitText("c", 1);
        assertTrue(session.execute(EditorAction.UNDO));
        assertEquals("abCLIP", editor.text.toString());
        assertTrue(session.execute(EditorAction.UNDO));
        assertEquals("ab", editor.text.toString());
        assertTrue(session.execute(EditorAction.UNDO));
        assertEquals("", editor.text.toString());
    }

    @Test public void preRecordedCardIsNotDuplicatedWhenVerifiedByEventHook() {
        EditorActionSession session = new EditorActionSession();
        FakeEditor editor = setUp(session);
        InputConnection keyboard = JournalingInputConnection.wrap(editor.connection);
        assertTrue(session.beginNativePaste(editor.clipboard) > 0);
        keyboard.commitText(editor.clipboard, 1); // Also intercepted by the wrapper.
        session.observeNativePaste();
        assertTrue(session.execute(EditorAction.UNDO));
        assertEquals("", editor.text.toString());
        assertFalse(session.execute(EditorAction.UNDO));
        assertEquals(0, editor.hostUndo);
    }

    @Test public void oneCharacterNativeCardStaysSeparateFromTypedWord() {
        EditorActionSession session = new EditorActionSession();
        FakeEditor editor = setUp(session);
        InputConnection keyboard = JournalingInputConnection.wrap(editor.connection);
        keyboard.commitText("a", 1);
        assertTrue(session.beginNativePaste("X") > 0);
        keyboard.commitText("X", 1);
        session.observeNativePaste();
        assertTrue(session.execute(EditorAction.UNDO));
        assertEquals("a", editor.text.toString());
        assertTrue(session.execute(EditorAction.UNDO));
        assertEquals("", editor.text.toString());
    }
}
