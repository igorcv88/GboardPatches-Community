package dev.jason.gboardpatches.extension.editingaccesspoints;

import android.inputmethodservice.InputMethodService;
import android.content.Context;
import android.os.Looper;
import android.content.SharedPreferences;
import java.lang.ref.WeakReference;
import dev.jason.gboardpatches.extension.settings.GboardPatchesSettings;

public final class GboardEditingAccessPointsRuntime {
    private static final EditorActionSession SESSION = new EditorActionSession();
    private static WeakReference<InputMethodService> service = new WeakReference<>(null);
    // Keep the adapter alive, but never retain the service or its InputConnection strongly.
    private static EditorActionSession.Editor editor;
    private static boolean journalReported;

    private GboardEditingAccessPointsRuntime() {}

    public static boolean enabled(Context context, EditorAction action) {
        try {
            SharedPreferences preferences = GboardPatchesSettings.preferences(context);
            return GboardEditingAccessPointsSettings.read(preferences,
                    GboardEditingAccessPointsSettings.ENABLED)
                    && GboardEditingAccessPointsSettings.read(preferences,
                    GboardEditingAccessPointsSettings.key(action));
        } catch (Throwable ignored) {
            return false;
        }
    }

    /** Patched InputMethodService.getCurrentInputConnection() override. */
    public static android.view.inputmethod.InputConnection wrapInputConnection(
            android.view.inputmethod.InputConnection connection) {
        return JournalingInputConnection.wrap(connection);
    }

    /** Master switch for the current input service; false without an active service. */
    public static boolean featureEnabled() {
        try {
            InputMethodService current = service.get();
            return current != null && GboardEditingAccessPointsSettings.read(
                    GboardPatchesSettings.preferences(current), GboardEditingAccessPointsSettings.ENABLED);
        } catch (Throwable ignored) { return false; }
    }

    public static InputMethodService snippetService() {
        if (Looper.myLooper()!=Looper.getMainLooper() || editor==null || !editor.allowSnapshots()
                || dev.jason.gboardpatches.extension.manualincognito.GboardManualIncognitoRuntime.applyIncognitoPredicate(false))
            return null;
        return service.get();
    }

    public static Object sessionIdentity() { return editor; }

    public static void start(Object receiver) {
        end();
        try {
            if (receiver instanceof InputMethodService ime) {
                service = new WeakReference<>(ime);
                dev.jason.gboardpatches.extension.clipboard.TermuxClipboardSuggestion.start(ime);
                WeakReference<InputMethodService> reference = service;
                editor = new EditorActionSession.Editor() {
                    @Override public android.view.inputmethod.InputConnection connection() {
                        InputMethodService current = reference.get();
                        // The patched service returns the journaling wrapper; actions use the editor's own connection.
                        return current == null ? null
                                : JournalingInputConnection.unwrap(current.getCurrentInputConnection());
                    }
                    @Override public void afterHostTurn(Runnable task) {
                        new android.os.Handler(Looper.getMainLooper()).postDelayed(task, 64);
                    }
                    @Override public long copyState(String selected) {
                        try {
                            InputMethodService current = reference.get();
                            if (current == null || !allowSnapshots() || !enabled(current, EditorAction.COPY))
                                return UNKNOWN;
                            android.content.ClipboardManager manager =
                                    current.getSystemService(android.content.ClipboardManager.class);
                            android.content.ClipData clip = manager.getPrimaryClip();
                            if (clip == null) return manager.hasPrimaryClip() ? UNKNOWN : 0;
                            if (clip.getItemCount() != 1) return UNKNOWN;
                            android.content.ClipData.Item item = clip.getItemAt(0);
                            CharSequence text = item.getText();
                            if (text != null && selected.contentEquals(text)) return MATCH;
                            android.content.ClipDescription description = clip.getDescription();
                            android.os.PersistableBundle flags = description.getExtras();
                            if (item.getIntent() != null || item.getUri() != null || item.getHtmlText() != null
                                    || text == null || text instanceof android.text.Spanned
                                    || (flags != null && flags.getBoolean("android.content.extra.IS_SENSITIVE", false)))
                                return UNKNOWN;
                            long stamp = description.getTimestamp();
                            return stamp > 0 ? stamp : UNKNOWN;
                        } catch (RuntimeException unavailable) { return UNKNOWN; }
                    }
                    @Override public boolean copyPlain(String selected, long stamp) {
                        InputMethodService current = reference.get();
                        if (current == null || stamp < 0 || copyState(selected) != stamp) return false;
                        current.getSystemService(android.content.ClipboardManager.class)
                                .setPrimaryClip(android.content.ClipData.newPlainText("", selected));
                        return copyState(selected) == MATCH;
                    }
                    @Override public String plainClipForUndo() {
                        return readClip(ImeEditJournal.MAX_CHARACTERS);
                    }
                    @Override public String largePlainClip() {
                        return readClip(EditorEditTransaction.LARGE_LIMIT);
                    }
                    private String readClip(int limit) {
                        try {
                            InputMethodService ime = reference.get();
                            if (ime == null || !allowSnapshots() || !enabled(ime, EditorAction.UNDO)) return null;
                            android.content.ClipData clip = ime.getSystemService(
                                    android.content.ClipboardManager.class).getPrimaryClip();
                            if (clip == null || clip.getItemCount() != 1) return null;
                            android.os.PersistableBundle extras = clip.getDescription().getExtras();
                            if (extras != null && extras.getBoolean("android.content.extra.IS_SENSITIVE", false))
                                return null;
                            android.content.ClipData.Item item = clip.getItemAt(0);
                            CharSequence text = item.getText();
                            if (item.getUri() != null || item.getIntent() != null || item.getHtmlText() != null
                                    || text == null || text.length() > limit
                                    || (text instanceof android.text.Spanned styled
                                    && styled.getSpans(0, text.length(), Object.class).length != 0)) return null;
                            return text.toString();
                        } catch (RuntimeException unavailable) { return null; }
                    }
                    @Override public boolean allowSnapshots() {
                        InputMethodService current = reference.get();
                        android.view.inputmethod.EditorInfo info = current == null
                                ? null : current.getCurrentInputEditorInfo();
                        if (info == null || (info.imeOptions &
                                android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING) != 0) return false;
                        int type = info.inputType;
                        int variation = type & android.text.InputType.TYPE_MASK_VARIATION;
                        return (type & android.text.InputType.TYPE_MASK_CLASS) == android.text.InputType.TYPE_CLASS_TEXT
                                && variation != android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
                                && variation != android.text.InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                                && variation != android.text.InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD;
                    }
                };
                SESSION.begin(editor);
                dev.jason.gboardpatches.extension.secondtoolbar.GboardSecondToolbarLifecycleRuntime.start(ime);
                boolean record = enabled(ime, EditorAction.UNDO) && editor.allowSnapshots();
                EditorProbe.start(ime, record);
                JournalingInputConnection.setPolicy(() -> record);
                if (record) SESSION.scheduleInitialReference();
                if (record && !journalReported) {
                    android.view.inputmethod.InputConnection current = ime.getCurrentInputConnection();
                    if (current != null && !(current instanceof JournalingInputConnection)) {
                        journalReported = true;
                        android.util.Log.w("GboardPatches", "Undo journal inactive: service connection is not wrapped");
                    }
                }
            }
        } catch (Throwable ignored) {
            end();
        }
    }

    public static void end() {
        dev.jason.gboardpatches.extension.secondtoolbar.GboardSecondToolbarLifecycleRuntime.end();
        dev.jason.gboardpatches.extension.clipboard.TermuxClipboardSuggestion.suspend();
        try {
            String counters = JournalingInputConnection.drainCounters();
            if (counters != null) android.util.Log.i("GboardPatches", "Undo journal session: " + counters);
        } catch (Throwable ignored) { }
        JournalingInputConnection.setPolicy(null);
        EditorProbe.reset();
        JournalingInputConnection.resetAll();
        dev.jason.gboardpatches.extension.quicktoolbar.QuickToolbar1803Runtime.reset();
        SESSION.end();
        service.clear();
        editor = null;
    }

    public static void onSelectionUpdated(int start, int end, int candidateStart, int candidateEnd) {
        try {
            SESSION.onSelectionUpdated(start, end, candidateStart, candidateEnd);
        } catch (Throwable ignored) { SESSION.end(); }
    }

    public static void beforeNativeClipboardCard() {
        try {
            if (Looper.myLooper() == Looper.getMainLooper()) SESSION.nativeClipboardAttempt();
        } catch (Throwable ignored) { }
    }

    public static void beforeNativeClipboardText(String text) {
        try {
            if (Looper.myLooper() != Looper.getMainLooper()
                    || !enabled(service.get(), EditorAction.UNDO)) return;
            long token = SESSION.beginNativePaste(text);
            EditorProbe.event(token == 0 ? "paste=skipped" : "paste=pending");
            if (token != 0) new android.os.Handler(Looper.getMainLooper())
                    .postDelayed(() -> SESSION.expireNativePaste(token), 1500);
        } catch (Throwable ignored) { /* Capture is optional; leave stock insertion untouched. */ }
    }

    public static void afterNativeClipboardText() {
        try {
            if (Looper.myLooper() == Looper.getMainLooper()) SESSION.observeNativePaste();
        } catch (Throwable ignored) { /* The selection observer may confirm a queued dispatch. */ }
    }

    /** Null means no active shared session; callers may then use their existing native path. */
    public static Boolean executeForConnection(android.view.inputmethod.InputConnection connection, int actionId) {
        try {
            InputMethodService current = service.get();
            if (current == null || Looper.myLooper() != Looper.getMainLooper()
                    || JournalingInputConnection.unwrap(current.getCurrentInputConnection())
                            != JournalingInputConnection.unwrap(connection)) return null;
            for (EditorAction action : EditorAction.values()) {
                if (action.contextMenuId == actionId) return SESSION.execute(action);
            }
        } catch (Throwable ignored) { return false; }
        return null;
    }

    public static void click(EditorAction action) { tryClick(action); }

    public static boolean tryClick(EditorAction action) {
        try {
            // Stock AP clicks are synchronous UI callbacks. Do not queue stale edits.
            if (Looper.myLooper() == Looper.getMainLooper() && enabled(service.get(), action)) {
                boolean applied = SESSION.execute(action);
                if (applied && (action == EditorAction.UNDO || action == EditorAction.REDO)) {
                    dev.jason.gboardpatches.extension.quicktoolbar.QuickToolbar1803Runtime
                            .afterSuccessfulHistoryAction();
                }
                return applied;
            }
        } catch (Throwable ignored) {
            // Descriptor callbacks must not escape into Gboard.
        }
        return false;
    }
}
