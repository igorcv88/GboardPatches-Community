package dev.jason.gboardpatches.extension.editingaccesspoints;

import android.util.Log;
import android.view.inputmethod.ExtractedText;
import android.view.inputmethod.InputConnection;
import java.lang.ref.WeakReference;

/** Explicitly enabled for a device test. Never accepts editor content or exception messages. */
final class EditorProbe {
    private static final String TAG = "CommunityEdit";
    private static int starts, ends;
    private static WeakReference<InputConnection> last = new WeakReference<>(null);

    static boolean enabled() {
        try { return Log.isLoggable(TAG, Log.DEBUG); }
        catch (Throwable unavailable) { return false; }
    }

    static void event(String status) {
        try { if (enabled()) Log.d(TAG, status); } catch (Throwable ignored) {}
    }

    static void start(android.inputmethodservice.InputMethodService ime, boolean recording) {
        if (!enabled()) return;
        try {
            android.view.inputmethod.EditorInfo info = ime.getCurrentInputEditorInfo();
            event("start=" + ++starts + " resets=" + ends + " recording=" + recording
                    + " package=" + (info == null || info.packageName == null
                    || !info.packageName.matches("[a-zA-Z0-9_.]+") ? "unknown" : info.packageName)
                    + " type=" + (info == null ? -1 : info.inputType & android.text.InputType.TYPE_MASK_CLASS));
        } catch (Throwable ignored) {}
    }

    static void reset() { ends++; }

    static void action(EditorAction action, InputConnection connection, boolean allowed) {
        if (!enabled()) return;
        try {
            JournalingInputConnection w = JournalingInputConnection.forConnection(connection);
            event("action=" + action + " connection=" + connection.getClass().getName()
                    + " same=" + (last.get() == connection) + " snapshots=" + allowed
                    + " wrapped=" + (w != null) + " undo=" + (w != null && w.journal.undoSize() > 0)
                    + " redo=" + (w != null && w.journal.redoSize() > 0));
            last = new WeakReference<>(connection);
        } catch (Throwable ignored) {}
    }

    static String eligibility(ExtractedText v) {
        return eligibility(v, EditorEditTransaction.MAX_CHARACTERS);
    }

    static String eligibility(ExtractedText v, int limit) {
        if (v == null || v.text == null) return "missing";
        if (v.startOffset != 0) return "offset";
        if (v.text.length() > limit) return "oversized";
        // Android defines a full report by partialStartOffset == -1. Some hosts also
        // populate partialEndOffset with the length of the complete UTF-16 buffer.
        if (v.partialStartOffset != -1
                || (v.partialEndOffset != -1 && v.partialEndOffset != v.text.length())) return "partial";
        if (v.selectionStart < 0 || v.selectionEnd < 0
                || v.selectionStart > v.text.length() || v.selectionEnd > v.text.length()) return "invalid";
        return v.partialEndOffset == -1 ? "full" : "full-length-end";
    }

    static boolean complete(ExtractedText v) {
        String status = eligibility(v);
        return "full".equals(status) || "full-length-end".equals(status);
    }
}
