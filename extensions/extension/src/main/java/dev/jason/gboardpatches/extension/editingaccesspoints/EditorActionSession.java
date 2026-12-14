package dev.jason.gboardpatches.extension.editingaccesspoints;

import android.text.Spanned;
import android.text.SpannedString;
import android.view.inputmethod.ExtractedText;
import android.view.inputmethod.ExtractedTextRequest;
import android.view.inputmethod.InputConnection;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** All calls run on the IME thread. Snapshots are bounded, transient and never logged. */
public final class EditorActionSession {
    public interface Editor {
        InputConnection connection();
        default void afterHostTurn(Runnable task) {}
        // Negative values are not writable. Zero denotes a confirmed empty clipboard.
        long UNKNOWN = -1, MATCH = -2;
        default long copyState(String selected) { return UNKNOWN; }
        default boolean copyPlain(String selected, long stamp) { return false; }
        default String largePlainClip() { return plainClipForUndo(); }
        default String plainClipForUndo() { return null; }
        default boolean allowSnapshots() { return false; }
    }

    private WeakReference<Editor> active = new WeakReference<>(null);
    private WeakReference<InputConnection> journalConnection = new WeakReference<>(null);
    private long generation, actionEpoch;
    // Only the same connection can establish a working native history. An outstanding
    // command is reconciled at the next action even if a selection callback cancelled the check.
    private WeakReference<InputConnection> nativeHistory = new WeakReference<>(null);
    private WeakReference<ImeEditJournal.State> awaitingNativeBase = new WeakReference<>(null);
    private EditorEditTransaction transaction;
    private Snapshot original, pasted;
    private boolean localUndo;
    private boolean dispatching;
    private PendingPaste pendingPaste;
    private long pasteSequence;
    private boolean composing;
    private Snapshot largeBase;
    private EditorEditTransaction largeStep;
    private WeakReference<JournalingInputConnection> largeOwner = new WeakReference<>(null);
    private long largeVersion;

    private void forgetLarge() {
        largeBase = null;
        largeStep = null;
        largeOwner.clear();
    }

    private void anchorLarge(JournalingInputConnection wrapper, Snapshot base) {
        largeOwner = new WeakReference<>(wrapper);
        largeVersion = wrapper.mutationVersion();
        largeBase = base;
    }
    private final List<int[]> pendingOwnSelections = new ArrayList<>();

    public void begin(Editor editor) {
        end();
        active = new WeakReference<>(editor);
    }

    void scheduleInitialReference() {
        Editor editor = active.get();
        if (editor == null || !editor.allowSnapshots()) return;
        long expected = generation, epoch = actionEpoch;
        InputConnection connection = editor.connection();
        if (connection == null) return;
        editor.afterHostTurn(() -> {
            try {
                if (!current(editor, connection, expected) || composing || dispatching
                        || !editor.allowSnapshots() || actionEpoch != epoch) return;
                Snapshot base = exceptionalSnapshot(connection);
                if (current(editor, connection, expected) && editor.allowSnapshots()
                        && actionEpoch == epoch && !composing) rememberPlain(connection, base);
            } catch (Throwable ignored) { /* Optional reference only. */ }
        });
    }

    private void rememberPlain(InputConnection connection, Snapshot base) {
        JournalingInputConnection wrapper = JournalingInputConnection.forConnection(connection);
        if (wrapper != null && base != null && base.spans.isEmpty()) {
            forgetLarge();
            if (base.text.length() > EditorEditTransaction.MAX_CHARACTERS) {
                anchorLarge(wrapper, base);
                return;
            }
            wrapper.journal.rememberPlain(new ImeEditJournal.State(base.text.toString(), base.start, base.end));
        }
    }

    public void end() {
        generation++;
        forgetLarge();
        active.clear();
        nativeHistory.clear();
        awaitingNativeBase.clear();
        clearHistory();
        composing = false;
    }

    private void clearHistory() {
        pendingPaste = null;
        pendingOwnSelections.clear();
        transaction = null;
        localUndo = false;
        original = pasted = null;
        journalConnection.clear();
    }

    public void onSelectionUpdated(int start, int end, int candidateStart, int candidateEnd) {
        actionEpoch++;
        composing = candidateStart >= 0 || candidateEnd >= 0;
        if (pendingPaste != null) {
            if (composing) clearHistory();
            else {
                PendingPaste pending = pendingPaste;
                observeNativePaste();
                // The host can report the exact final cursor before the text read catches up.
                // Keep waiting for proof of the replacement, never infer it from the cursor.
                if (pendingPaste == pending && (start != pending.before.start || end != pending.before.end)
                        && (start != pending.edit.insertedEnd || end != pending.edit.insertedEnd)) {
                    clearHistory();
                }
            }
        }
        if (transaction == null || dispatching) return;
        Snapshot expected = transaction.undone ? original : pasted;
        if (candidateStart >= 0 || candidateEnd >= 0) { clearHistory(); return; }
        if (expected.start == start && expected.end == end) {
            pendingOwnSelections.clear();
            return;
        }
        // A late intermediate callback is tolerated only if it was emitted by our own
        // replacement AND a fresh read proves the current editor is already at the final state.
        for (int index = 0; index < pendingOwnSelections.size(); index++) {
            int[] own = pendingOwnSelections.get(index);
            if (own[0] != start || own[1] != end) continue;
            Editor editor = active.get();
            long expectedGeneration = generation;
            try {
                InputConnection connection = editor == null ? null : editor.connection();
                Snapshot live = connection == null ? null : snapshot(connection);
                if (connection != null && journalConnection.get() == connection
                        && current(editor, connection, expectedGeneration) && expected.same(live)) {
                    pendingOwnSelections.subList(0, index + 1).clear();
                    return;
                }
            } catch (Throwable ignored) { /* Invalidated below. */ }
            break;
        }
        clearHistory();
    }

    public boolean execute(EditorAction action) {
        long epoch = ++actionEpoch;
        observeNativePaste();
        pendingPaste = null;
        Editor editor = active.get();
        long expected = generation;
        if (editor == null || action == null || dispatching) return false;
        dispatching = true;
        try {
            InputConnection connection = editor.connection();
            if (connection == null) return false;
            if (EditorProbe.enabled()) EditorProbe.action(action, connection, editor.allowSnapshots());
            if (action == EditorAction.COPY || action == EditorAction.CUT) {
                CharSequence selected = null;
                try { selected = connection.getSelectedText(0); }
                catch (UnsupportedOperationException ignored) { /* Host owns the selection. */ }
                EditorProbe.event(selected == null ? "selection=unknown" :
                        selected.length() == 0 ? "selection=empty" : "selection=present");
                if (selected != null && selected.length() == 0) return false;
                if (action == EditorAction.COPY && current(editor, connection, expected))
                    return copy(editor, connection, expected, epoch, selected);
            }
            if (!current(editor, connection, expected)) return false;
            boolean needsSnapshot = action == EditorAction.SELECT_ALL || transaction != null || action == EditorAction.PASTE
                    || action == EditorAction.CUT || action == EditorAction.UNDO || action == EditorAction.REDO;
            boolean historyAction = action == EditorAction.UNDO || action == EditorAction.REDO;
            Snapshot before = !needsSnapshot || !editor.allowSnapshots() ? null
                    : historyAction || action == EditorAction.SELECT_ALL
                    ? exceptionalSnapshot(connection) : snapshot(connection);
            if (!current(editor, connection, expected)) return false;
            if (transaction != null && (journalConnection.get() != connection || before == null
                    || !transaction.matches(before.text.toString(), before.start, before.end)
                    || !(transaction.undone ? original : pasted).same(before))) {
                clearHistory();
            }
            if (historyAction) {
                Boolean large = largeHistory(editor, connection, expected, epoch, action, before);
                if (large != null) return large;
                ImeEditJournal.State waiting = awaitingNativeBase.get();
                awaitingNativeBase.clear();
                JournalingInputConnection owner = JournalingInputConnection.forConnection(connection);
                if (waiting != null && owner != null && owner.journal.pasteBase() == waiting
                        && before != null && before.spans.isEmpty() && waiting.text.contentEquals(before.text)) {
                    nativeHistory = new WeakReference<>(connection);
                    owner.journal.clear();
                }
                // Keyboard-typed history is independent of the host's undo support.
                Boolean journaled = journalHistory(editor, connection, expected, action == EditorAction.UNDO, before);
                if (journaled != null) {
                    EditorProbe.event("route=journal applied=" + journaled);
                    return journaled;
                }
                if (!current(editor, connection, expected)) return false;
                // Once this journal has undone a replacement, only redo that exact transaction.
                if (transaction != null) {
                    if ((action == EditorAction.UNDO) == transaction.undone) return false;
                    boolean reversed = reverse(editor, connection, expected, before);
                    EditorProbe.event("route=transaction applied=" + reversed);
                    return reversed;
                }
                // Operations outside the observed local history remain host-owned.
                boolean accepted = connection.performContextMenuAction(action.contextMenuId);
                EditorProbe.event("route=native-context accepted=" + accepted);
                if (before == null || !current(editor, connection, expected)) {
                    EditorProbe.event("effect=unobservable");
                    return false;
                }
                Snapshot after = exceptionalSnapshot(connection);
                // Never follow an acknowledged (possibly asynchronous) command, a
                // local refusal, a selection change or an opaque result with another edit.
                if (!accepted && !composing && before.same(after)
                        && current(editor, connection, expected) && editor.allowSnapshots()) {
                    HostHistoryShortcuts.send(connection, action);
                    after = current(editor, connection, expected) ? exceptionalSnapshot(connection) : null;
                }
                return current(editor, connection, expected) && changed(before, after);
            }
            awaitingNativeBase.clear();
            if (action != EditorAction.COPY) clearHistory();
            boolean accepted = connection.performContextMenuAction(action.contextMenuId);
            EditorProbe.event("route=native-context accepted=" + accepted);
            if (action == EditorAction.SELECT_ALL && before != null && current(editor, connection, expected)) {
                Snapshot after = exceptionalSnapshot(connection);
                if (after != null && current(editor, connection, expected)) {
                    EditorProbe.event(before.same(after) ? "selectionEffect=unchanged" : "selectionEffect=changed");
                    if (!composing && editor.allowSnapshots()
                            && before.text.toString().contentEquals(after.text)) rememberPlain(connection, after);
                    int length = before.text.length();
                    if (!composing && before.same(after) && length > 0
                            && Math.abs(before.start - before.end) != length && actionEpoch == epoch) {
                        editor.afterHostTurn(() -> verifySelection(editor, connection, expected, epoch, before));
                    }
                }
            }
            if (before != null && (action == EditorAction.PASTE || action == EditorAction.CUT)) {
                Snapshot after = snapshot(connection);
                changed(before, after);
                if (current(editor, connection, expected) && after != null) {
                    transaction = EditorEditTransaction.capture(before.text.toString(),
                            before.start, before.end, after.text.toString(), after.start, after.end);
                    if (transaction != null) {
                        if (recordInJournal(connection, before, after)) transaction = null;
                        else {
                            original = before;
                            pasted = after;
                            journalConnection = new WeakReference<>(connection);
                        }
                    }
                }
            }
            return accepted;
        } catch (Throwable ignored) {
            clearHistory();
            return false;
        } finally {
            dispatching = false;
        }
    }

    private boolean copy(Editor editor, InputConnection connection, long expected, long epoch,
            CharSequence exposed) {
        Snapshot before = !composing && editor.allowSnapshots() ? exceptionalSnapshot(connection) : null;
        String selected = verifiedSelection(before, exposed);
        long stamp = selected == null ? Editor.UNKNOWN : editor.copyState(selected);
        if (epoch != actionEpoch || !current(editor, connection, expected)) return false;
        boolean accepted = connection.performContextMenuAction(android.R.id.copy);
        EditorProbe.event("route=native-context accepted=" + accepted);
        if (selected == null || stamp == Editor.UNKNOWN) {
            EditorProbe.event("copy=unverifiable");
            return false;
        }
        if (!current(editor, connection, expected) || !editor.allowSnapshots()) return false;
        long after = editor.copyState(selected);
        if (after == Editor.MATCH) {
            EditorProbe.event("copy=matched");
            return true;
        }
        if (after != stamp || stamp < 0) return false;
        editor.afterHostTurn(() -> {
            try {
                if (epoch != actionEpoch || composing || dispatching
                        || !current(editor, connection, expected) || !editor.allowSnapshots()) return;
                long latest = editor.copyState(selected);
                if (latest != stamp) {
                    EditorProbe.event(latest == Editor.MATCH ? "copy=host-late" : "copy=changed");
                    return;
                }
                CharSequence now = connection.getSelectedText(0);
                Snapshot stable = exceptionalSnapshot(connection);
                if (!before.same(stable) || !selected.equals(verifiedSelection(stable, now))
                        || epoch != actionEpoch || composing || !current(editor, connection, expected)
                        || !editor.allowSnapshots() || editor.copyState(selected) != stamp) return;
                EditorProbe.event(editor.copyPlain(selected, stamp) ? "copy=local-verified" : "copy=cancelled");
            } catch (Throwable unavailable) { EditorProbe.event("copy=unavailable"); }
        });
        return false;
    }

    private static String verifiedSelection(Snapshot state, CharSequence exposed) {
        if (state == null || !state.spans.isEmpty() || state.start == state.end) return null;
        if (exposed instanceof Spanned styled && styled.getSpans(0, styled.length(), Object.class).length != 0)
            return null;
        int low = Math.min(state.start, state.end), high = Math.max(state.start, state.end);
        if (!EditorEditTransaction.boundary(state.text.toString(), low)
                || !EditorEditTransaction.boundary(state.text.toString(), high)) return null;
        String range = state.text.subSequence(low, high).toString();
        return exposed == null || range.contentEquals(exposed) ? range : null;
    }

    private void verifySelection(Editor editor, InputConnection connection, long expected,
            long epoch, Snapshot before) {
        try {
            if (epoch != actionEpoch || composing || dispatching || !current(editor, connection, expected)
                    || !editor.allowSnapshots()) return;
            Snapshot stable = exceptionalSnapshot(connection);
            if (!before.same(stable) || !current(editor, connection, expected)
                    || !editor.allowSnapshots() || composing || epoch != actionEpoch) return;
            actionEpoch++;
            int length = before.text.length();
            boolean accepted = connection.setSelection(0, length);
            if (!current(editor, connection, expected) || !editor.allowSnapshots()) return;
            Snapshot result = exceptionalSnapshot(connection);
            boolean selected = result != null && current(editor, connection, expected)
                    && before.text.toString().contentEquals(result.text)
                    && Math.abs(result.end - result.start) == length;
            if (selected && !composing && editor.allowSnapshots())
                rememberPlain(connection, result);
            EditorProbe.event("route=selection accepted=" + accepted + " fullRange=" + selected);
        } catch (Throwable ignored) { EditorProbe.event("route=selection unavailable"); }
    }

    /** Any native card attempt invalidates older local history, including image/URI paths. */
    public void nativeClipboardAttempt() {
        actionEpoch++;
        clearHistory();
    }

    /** Called only immediately before the stock clipboard text-event dispatcher, never images. */
    public long beginNativePaste(String text) {
        actionEpoch++;
        observeNativePaste();
        clearHistory();
        if (dispatching || composing || text == null || text.isEmpty()
                || text.length() > EditorEditTransaction.MAX_CHARACTERS) return 0;
        Editor editor = active.get();
        long expected = generation;
        try {
            if (editor == null || !editor.allowSnapshots()) return 0;
            InputConnection connection = editor.connection();
            Snapshot before = connection == null ? null : snapshot(connection);
            if (before == null || !current(editor, connection, expected)) return 0;
            JournalingInputConnection wrapper = JournalingInputConnection.forConnection(connection);
            if (wrapper != null) wrapper.breakGroup();
            int low = Math.min(before.start, before.end), high = Math.max(before.start, before.end);
            if (before.text.length() - (high - low) + text.length()
                    > EditorEditTransaction.MAX_CHARACTERS) return 0;
            String after = before.text.subSequence(0, low).toString() + text
                    + before.text.subSequence(high, before.text.length());
            int cursor = low + text.length();
            EditorEditTransaction edit = EditorEditTransaction.capture(before.text.toString(),
                    before.start, before.end, after, cursor, cursor);
            if (edit == null) return 0;
            long token = ++pasteSequence;
            pendingPaste = new PendingPaste(token, expected, editor, connection, before, edit);
            return token;
        } catch (Throwable ignored) { clearHistory(); return 0; }
    }

    /** A callback is only a signal: the entire bounded replacement must also be observed. */
    public void observeNativePaste() {
        PendingPaste pending = pendingPaste;
        if (pending == null || dispatching) return;
        try {
            Editor editor = pending.editor.get();
            InputConnection connection = pending.connection.get();
            if (editor == null || connection == null || !editor.allowSnapshots()
                    || !current(editor, connection, pending.generation)) { clearHistory(); return; }
            Snapshot after = snapshot(connection);
            if (pendingPaste != pending || !current(editor, connection, pending.generation)) return;
            if (pending.before.same(after)) { EditorProbe.event("paste=waiting"); return; } // Dispatch may still be queued.
            clearHistory();
            if (after != null && pending.edit.matches(after.text.toString(), after.start, after.end)) {
                EditorProbe.event("paste=verified");
                JournalingInputConnection wrapper = JournalingInputConnection.forConnection(connection);
                if (wrapper != null) wrapper.breakGroup();
                if (!recordInJournal(connection, pending.before, after)) {
                    transaction = pending.edit;
                    original = pending.before;
                    pasted = after;
                    journalConnection = new WeakReference<>(connection);
                    // Native card dispatch may be asynchronous. Never issue a competing
                    // host undo before applying this exact verified local inverse.
                    localUndo = true;
                }
            }
        } catch (Throwable ignored) { clearHistory(); }
    }

    public void expireNativePaste(long token) {
        if (pendingPaste != null && pendingPaste.token == token) clearHistory();
    }

    private static final class PendingPaste {
        final long token, generation;
        final WeakReference<Editor> editor;
        final WeakReference<InputConnection> connection;
        final Snapshot before;
        final EditorEditTransaction edit;
        PendingPaste(long token, long generation, Editor editor, InputConnection connection,
                Snapshot before, EditorEditTransaction edit) {
            this.token = token; this.generation = generation;
            this.editor = new WeakReference<>(editor);
            this.connection = new WeakReference<>(connection);
            this.before = before; this.edit = edit;
        }
    }

    private boolean reverse(Editor editor, InputConnection connection, long expected, Snapshot before) {
        EditorEditTransaction edit = transaction;
        Snapshot target = edit.undone ? pasted : original;
        // Try the host first. Observe the result; true alone does not prove an edit occurred.
        if (!localUndo) {
            connection.performContextMenuAction(edit.undone ? android.R.id.redo : android.R.id.undo);
        }
        Snapshot observed = snapshot(connection);
        if (!current(editor, connection, expected) || observed == null) {
            clearHistory();
            return false;
        }
        if (target.same(observed)) {
            edit.undone = !edit.undone;
            return true;
        }
        if (!before.same(observed)) {
            // The host changed something else. Never apply another edit on top of that.
            clearHistory();
            return true;
        }
        // Only this exact known range may be replaced. Never rewrite the entire field.
        int from = edit.offset;
        int to = edit.undone ? Math.max(edit.selectionStart, edit.selectionEnd) : edit.insertedEnd;
        CharSequence replacement = edit.undone
                ? pasted.text.subSequence(from, edit.insertedEnd)
                : original.text.subSequence(from, Math.max(edit.selectionStart, edit.selectionEnd));
        pendingOwnSelections.clear();
        boolean batch = false;
        try {
            connection.beginBatchEdit();
            batch = true;
            if (!current(editor, connection, expected) || !setOwnSelection(connection, from, to)
                    || !current(editor, connection, expected)) {
                clearHistory();
                return false;
            }
            pendingOwnSelections.add(new int[] {from + replacement.length(), from + replacement.length()});
            if (!connection.commitText(replacement, 1)) {
                clearHistory();
                return false;
            }
            if (!current(editor, connection, expected)
                    || !setOwnSelection(connection, target.start, target.end)) {
                clearHistory();
                return false;
            }
        } finally {
            if (batch) connection.endBatchEdit();
        }
        Snapshot result = snapshot(connection);
        if (!current(editor, connection, expected) || result == null || !target.same(result)) {
            clearHistory();
            return false;
        }
        localUndo = true;
        edit.undone = !edit.undone;
        return true;
    }

    // No large data enters ImeEditJournal. A reference is obtained once at session
    // start, on verified Select All, or from the last verified large operation.
    private Boolean largeHistory(Editor editor, InputConnection connection, long expected,
            long epoch, EditorAction action, Snapshot live) {
        JournalingInputConnection wrapper = JournalingInputConnection.forConnection(connection);
        if (wrapper == null || wrapper != largeOwner.get() || largeVersion != wrapper.mutationVersion())
            forgetLarge();
        if (wrapper == null || live == null || composing || !live.spans.isEmpty()
                || epoch != actionEpoch || !editor.allowSnapshots()) {
            forgetLarge();
            return null;
        }
        if (largeStep != null && largeStep.matches(live.text.toString(), live.start, live.end)) {
            if ((action == EditorAction.UNDO) == largeStep.undone) {
                // Never fall through to a duplicate native action at the end of the step.
                if (largeStep.undone && live.text.length() <= EditorEditTransaction.MAX_CHARACTERS
                        && wrapper.journal.canUndo(new ImeEditJournal.State(
                                live.text.toString(), live.start, live.end))) {
                    forgetLarge();
                    return null;
                }
                return false;
            }
            return applyLarge(editor, connection, wrapper, expected, epoch, live, largeStep);
        }
        largeStep = null;
        if (action != EditorAction.UNDO || nativeHistory.get() == connection) return null;
        Snapshot base = largeBase;
        if (base == null) {
            if (live.text.length() <= EditorEditTransaction.MAX_CHARACTERS) return null;
            ImeEditJournal.State previous = wrapper.journal.pasteBase();
            if (previous == null) return null;
            base = new Snapshot(previous.text, previous.start, previous.end, Map.of());
        }
        if (Math.max(base.text.length(), live.text.length()) <= EditorEditTransaction.MAX_CHARACTERS)
            return null;
        EditorEditTransaction edit = EditorEditTransaction.captureBounded(base.text.toString(),
                base.start, base.end, live.text.toString(), live.start, live.end,
                EditorEditTransaction.LARGE_LIMIT);
        if (edit == null || edit.insertedEnd <= edit.offset) return null;
        long version = wrapper.mutationVersion();
        // An asynchronous native Undo may restore an ordinary typed base. Keep its
        // matching Redo native even when the ordinary journal still owns that text.
        awaitingNativeBase = new WeakReference<>(wrapper.journal.pasteBase());
        connection.performContextMenuAction(android.R.id.undo);
        if (!validLarge(editor, connection, expected, epoch, wrapper, version)) return false;
        Snapshot after = exceptionalSnapshot(connection);
        if (!live.same(after)) {
            forgetLarge();
            if (after != null && changed(live, after) && current(editor, connection, expected)) {
                nativeHistory = new WeakReference<>(connection);
                wrapper.journal.clear();
                return true;
            }
            return false;
        }
        editor.afterHostTurn(() -> {
            try {
                if (dispatching || !validLarge(editor, connection, expected, epoch, wrapper, version)
                        || !live.same(exceptionalSnapshot(connection))
                        || !validLarge(editor, connection, expected, epoch, wrapper, version)) return;
                String clip = editor.largePlainClip();
                if (clip == null || clip.length() != edit.insertedEnd - edit.offset
                        || !edit.after.startsWith(clip, edit.offset)
                        || !validLarge(editor, connection, expected, epoch, wrapper, version)) return;
                dispatching = true;
                try {
                    awaitingNativeBase.clear();
                    anchorLarge(wrapper, live);
                    boolean applied = applyLarge(editor, connection, wrapper, expected, epoch, live, edit);
                    EditorProbe.event("route=large applied=" + applied);
                } finally { dispatching = false; }
            } catch (Throwable unavailable) { forgetLarge(); }
        });
        return false;
    }

    private boolean validLarge(Editor editor, InputConnection connection, long expected, long epoch,
            JournalingInputConnection wrapper, long version) {
        return current(editor, connection, expected) && editor.allowSnapshots() && !composing
                && epoch == actionEpoch && wrapper == JournalingInputConnection.forConnection(connection)
                && version == wrapper.mutationVersion();
    }

    private boolean applyLarge(Editor editor, InputConnection connection, JournalingInputConnection wrapper,
            long expected, long epoch, Snapshot live, EditorEditTransaction edit) {
        long version = largeVersion;
        forgetLarge();
        int from = edit.offset, high = Math.max(edit.selectionStart, edit.selectionEnd);
        int to = edit.undone ? high : edit.insertedEnd;
        String replacement = edit.undone ? edit.after.substring(from, edit.insertedEnd)
                : edit.before.substring(from, high);
        int start = edit.undone ? edit.insertedEnd : edit.selectionStart;
        int end = edit.undone ? edit.insertedEnd : edit.selectionEnd;
        if (!validLarge(editor, connection, expected, epoch, wrapper, version)
                || !live.same(exceptionalSnapshot(connection))
                || !validLarge(editor, connection, expected, epoch, wrapper, version)) return false;
        connection.beginBatchEdit();
        try {
            if (!validLarge(editor, connection, expected, epoch, wrapper, version)
                    || !connection.setSelection(from, to)
                    || !validLarge(editor, connection, expected, epoch, wrapper, version)) return false;
            Snapshot selected = exceptionalSnapshot(connection);
            if (selected == null || !selected.spans.isEmpty()
                    || !live.text.toString().contentEquals(selected.text)
                    || !validLarge(editor, connection, expected, epoch, wrapper, version)
                    || selected.start != from || selected.end != to) return false;
            if (!connection.commitText(replacement, 1)
                    || !current(editor, connection, expected) || !editor.allowSnapshots()
                    || composing || !connection.setSelection(start, end)) return false;
        } finally { connection.endBatchEdit(); }
        if (!current(editor, connection, expected) || !editor.allowSnapshots()) return false;
        Snapshot result = exceptionalSnapshot(connection);
        if (result == null || !result.spans.isEmpty() || result.start != start || result.end != end
                || !(edit.undone ? edit.after : edit.before).contentEquals(result.text)
                || !current(editor, connection, expected) || composing || !editor.allowSnapshots()
                || version != wrapper.mutationVersion()) return false;
        edit.undone = !edit.undone;
        clearHistory();
        anchorLarge(wrapper, result);
        largeStep = edit;
        return true;
    }

    // An external replacement may already be in the editor's native stack. Dispatch
    // exactly once. Never identify a capability by package, class or extraction format.
    private boolean externalUndo(Editor editor, InputConnection connection, long expected,
            JournalingInputConnection wrapper, ImeEditJournal.State base, ImeEditJournal.State state,
            Snapshot live, EditorEditTransaction change) {
        long epoch = actionEpoch;
        awaitingNativeBase = new WeakReference<>(base);
        boolean accepted = connection.performContextMenuAction(android.R.id.undo);
        EditorProbe.event("route=native-context accepted=" + accepted);
        if (!current(editor, connection, expected) || !editor.allowSnapshots()) return false;
        Snapshot observed = snapshot(connection);
        if (observed == null || !current(editor, connection, expected)) return false;
        if (!live.same(observed)) {
            boolean applied = changed(live, observed);
            if (applied) {
                nativeHistory = new WeakReference<>(connection);
                awaitingNativeBase.clear();
                wrapper.journal.clear(); // Keep the following Redo native as well.
            }
            return applied;
        }
        if (composing || epoch != actionEpoch || nativeHistory.get() == connection) return false;
        // The binder acknowledgement is not an edit. Re-read after the host turn;
        // the delay alone never authorizes a replacement.
        editor.afterHostTurn(() -> {
            try {
                if (epoch != actionEpoch || composing || dispatching
                        || !current(editor, connection, expected) || !editor.allowSnapshots()
                        || base != wrapper.journal.pasteBase()) return;
                Snapshot stable = snapshot(connection);
                if (!live.same(stable) || epoch != actionEpoch
                        || !current(editor, connection, expected) || !editor.allowSnapshots()) return;
                String clip = editor.plainClipForUndo();
                if (clip == null || clip.length() != change.insertedEnd - change.offset
                        || !state.text.startsWith(clip, change.offset)
                        || !current(editor, connection, expected) || !editor.allowSnapshots()
                        || !live.same(snapshot(connection)) || !current(editor, connection, expected)
                        || !editor.allowSnapshots() || composing || epoch != actionEpoch
                        || base != wrapper.journal.pasteBase()
                        || JournalingInputConnection.forConnection(connection) != wrapper) return;
                dispatching = true;
                try {
                    if (!wrapper.recordObserved(base, state)) return;
                    awaitingNativeBase.clear();
                    EditorProbe.event("paste=external-match");
                    Boolean applied = journalHistory(editor, connection, expected, true, null);
                    EditorProbe.event("route=journal applied=" + Boolean.TRUE.equals(applied));
                    if (Boolean.TRUE.equals(applied))
                        dev.jason.gboardpatches.extension.quicktoolbar.QuickToolbar1803Runtime
                                .afterSuccessfulHistoryAction();
                } finally { dispatching = false; }
            } catch (Throwable ignored) { /* A failed read never retries the host command. */ }
        });
        return false; // Queued work is not evidence that the editor changed.
    }

    /** Null when the keyboard journal cannot act; the caller keeps the existing paths. */
    private Boolean journalHistory(Editor editor, InputConnection connection, long expected, boolean isUndo, Snapshot live) {
        if (!editor.allowSnapshots()) return null;
        JournalingInputConnection wrapper = JournalingInputConnection.forConnection(connection);
        if (wrapper == null) return null;
        InputConnection raw = wrapper.raw;
        wrapper.seal();
        ImeEditJournal.State state = wrapper.state();
        if (isUndo && !composing && transaction == null && state != null && live != null
                && live.spans.isEmpty() && state.text.contentEquals(live.text)
                && state.start == live.start && state.end == live.end
                && current(editor, connection, expected) && editor.allowSnapshots()) {
            ImeEditJournal.State base = wrapper.journal.pasteBase();
            EditorEditTransaction change = base == null ? null : EditorEditTransaction.capture(
                    base.text, base.start, base.end, state.text, state.start, state.end);
            if (change != null && change.insertedEnd > change.offset) {
                return externalUndo(editor, connection, expected, wrapper, base, state, live, change);
            }
        }
        ImeEditJournal.Edit edit = state == null ? null
                : isUndo ? wrapper.journal.peekUndo(state) : wrapper.journal.peekRedo(state);
        if (!current(editor, connection, expected)) return false;
        if (edit == null) {
            // An exhausted local chain must not fall through to an unrelated host undo.
            boolean owned = wrapper.journal.owns(state);
            EditorProbe.event(state == null ? "journal=unreadable" : owned ? "journal=exhausted"
                    : wrapper.journal.undoSize() + wrapper.journal.redoSize() > 0
                    ? "journal=text-mismatch" : "journal=empty");
            return owned ? Boolean.FALSE : null;
        }
        // The journal owns this state now; an older paste transaction must not replay over it.
        clearHistory();
        ImeEditJournal.State target = ImeEditJournal.target(state, edit, isUndo);
        int from = edit.offset;
        int to = isUndo ? edit.insertedEnd() : edit.removedEnd();
        String replacement = isUndo ? edit.removed : edit.inserted;
        boolean batch = false;
        try {
            // Raw connection: reversing must not be recorded as a new keyboard edit.
            raw.beginBatchEdit();
            batch = true;
            raw.finishComposingText();
            if (!current(editor, connection, expected) || !raw.setSelection(from, to)
                    || !current(editor, connection, expected) || !raw.commitText(replacement, 1)
                    || !current(editor, connection, expected)
                    || !raw.setSelection(target.start, target.end)) {
                wrapper.journal.clear();
                return false;
            }
        } finally {
            if (batch) raw.endBatchEdit();
        }
        ImeEditJournal.State observed = wrapper.state();
        return current(editor, connection, expected) && wrapper.journal.applied(edit, isUndo, target, observed);
    }

    private boolean setOwnSelection(InputConnection connection, int start, int end) {
        pendingOwnSelections.add(new int[] {start, end});
        return connection.setSelection(start, end);
    }

    /** The same bounded history owns typing and verified paste/cut, but never styled spans. */
    private static boolean recordInJournal(InputConnection connection, Snapshot before, Snapshot after) {
        if (before == null || after == null || !before.spans.isEmpty() || !after.spans.isEmpty())
            return false;
        JournalingInputConnection wrapper = JournalingInputConnection.forConnection(connection);
        return wrapper != null && wrapper.recordObserved(
                new ImeEditJournal.State(before.text.toString(), before.start, before.end),
                new ImeEditJournal.State(after.text.toString(), after.start, after.end));
    }

    private static boolean changed(Snapshot before, Snapshot after) {
        if (after == null) {
            EditorProbe.event("effect=unobservable");
            return false;
        }
        boolean changed = !before.text.toString().contentEquals(after.text) || !before.spans.equals(after.spans);
        EditorProbe.event(changed ? "effect=changed" : "effect=unchanged");
        return changed;
    }

    private boolean current(Editor editor, InputConnection connection, long expected) {
        return generation == expected && active.get() == editor && editor.connection() == connection;
    }

    private static Snapshot snapshot(InputConnection connection) {
        try { return readSnapshot(connection, EditorEditTransaction.MAX_CHARACTERS); }
        catch (Throwable ignored) { return null; } // Optional extraction must not block native actions.
    }

    private static Snapshot exceptionalSnapshot(InputConnection connection) {
        try { return readSnapshot(connection, EditorEditTransaction.LARGE_LIMIT); }
        catch (Throwable unavailable) { return null; }
    }

    private static Snapshot readSnapshot(InputConnection connection, int limit) {
        ExtractedTextRequest request = new ExtractedTextRequest();
        request.hintMaxChars = limit;
        request.flags = InputConnection.GET_TEXT_WITH_STYLES;
        ExtractedText value = connection.getExtractedText(request, 0);
        String quality = EditorProbe.eligibility(value, limit);
        if (EditorProbe.enabled()) EditorProbe.event("snapshot=" +
                (("full".equals(quality) || "full-length-end".equals(quality))
                        && value.text.length() > EditorEditTransaction.MAX_CHARACTERS ? "large-full" : quality));
        if (!"full".equals(quality) && !"full-length-end".equals(quality)) return null;
        CharSequence frozen = value.text instanceof Spanned ? new SpannedString(value.text) : value.text.toString();
        if (frozen.length() > limit
                || value.selectionStart > frozen.length() || value.selectionEnd > frozen.length()) return null;
        Map<List<Object>, Integer> spanValues = StableEditorSpans.describe(frozen);
        if (spanValues == null) return null;
        return new Snapshot(frozen, value.selectionStart, value.selectionEnd, spanValues);
    }

    private static final class Snapshot {
        final CharSequence text;
        final int start, end;
        final Map<List<Object>, Integer> spans;
        Snapshot(CharSequence text, int start, int end, Map<List<Object>, Integer> spans) {
            this.spans = spans;
            this.text = text;
            this.start = start;
            this.end = end;
        }
        boolean same(Snapshot other) {
            return other != null && start == other.start && end == other.end
                    && text.toString().contentEquals(other.text)
                    && spans.equals(other.spans);
        }
    }
}
