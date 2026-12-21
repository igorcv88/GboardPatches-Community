package dev.jason.gboardpatches.extension.editingaccesspoints;

import android.content.SharedPreferences;
import android.inputmethodservice.InputMethodService;
import android.os.SystemClock;
import android.view.HapticFeedbackConstants;
import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.view.inputmethod.InputMethodSubtype;
import dev.jason.gboardpatches.extension.settings.GboardPatchesSettings;

/**
 * Typing helpers that run inside the single Gboard connection wrapper ({@link JournalingInputConnection}),
 * so there is exactly one funnel and every edit stays in the edit journal (coherent Undo/Redo).
 * Every entry returns null ("not handled, run the native call") unless a feature is enabled and the
 * editor is eligible (not incognito/password, main thread, snapshots allowed).
 */
final class TypingAssist {
    static final String PREF_PUNCTUATION = "pref_typing_punctuation_spacing_enabled";
    static final String PREF_PAIR_CLOSE = "pref_typing_smart_pair_autoclose_enabled";
    static final String PREF_PAIR_WRAP = "pref_typing_smart_pair_wrap_enabled";
    static final String PREF_PAIR_BACKSPACE = "pref_typing_smart_pair_backspace_enabled";
    static final String PREF_BACKSPACE_HAPTIC = "pref_typing_backspace_repeat_haptic_enabled";

    private static final String PUNCTUATION = ".,…;:!?";
    private static final String OPENERS = "([{\"`";
    private static final String CLOSERS = ")]}\"`";
    /** A deletion within this window after a native repeat dispatch belongs to that repeat tick. */
    private static final long REPEAT_TICK_WINDOW_MS = 80;

    /** Closers inserted by auto-close and not yet typed over or deleted; innermost last. */
    private static final StringBuilder PENDING = new StringBuilder();
    private static volatile long nativeRepeatAt;

    private TypingAssist() {}

    static void reset() { PENDING.setLength(0); nativeRepeatAt = 0; }

    static void markNativeRepeat() { nativeRepeatAt = SystemClock.uptimeMillis(); }

    // ---------------------------------------------------------------- commit

    static Boolean commit(JournalingInputConnection ic, CharSequence text, int position, boolean composing) {
        if (text == null || text.length() != 1 || composing || position != 1) return null;
        char c = text.charAt(0);
        boolean punctuation = PUNCTUATION.indexOf(c) >= 0;
        boolean pair = OPENERS.indexOf(c) >= 0 || CLOSERS.indexOf(c) >= 0;
        if (!punctuation && !pair) return null;
        try {
            InputMethodService ime = GboardEditingAccessPointsRuntime.snippetService();
            if (ime == null) return null;
            SharedPreferences prefs = GboardPatchesSettings.preferences(ime);
            if (pair && (prefs.getBoolean(PREF_PAIR_CLOSE, false) || prefs.getBoolean(PREF_PAIR_WRAP, false))) {
                Boolean handled = pair(ic, c, prefs.getBoolean(PREF_PAIR_CLOSE, false),
                        prefs.getBoolean(PREF_PAIR_WRAP, false));
                if (handled != null) return handled;
            }
            if (punctuation && prefs.getBoolean(PREF_PUNCTUATION, false) && languageAllowed(ime)) trimSpaces(ic);
        } catch (Throwable ignored) { /* native commit proceeds */ }
        return null;
    }

    private static boolean languageAllowed(InputMethodService ime) {
        InputMethodManager manager = ime.getSystemService(InputMethodManager.class);
        InputMethodSubtype subtype = manager == null ? null : manager.getCurrentInputMethodSubtype();
        if (subtype == null) return false;
        String tag = subtype.getLanguageTag();
        if (tag == null || tag.isEmpty()) tag = subtype.getLocale();
        if (tag == null) return false;
        tag = tag.toLowerCase(java.util.Locale.ROOT);
        return tag.equals("pt") || tag.equals("en") || tag.startsWith("pt-") || tag.startsWith("pt_")
                || tag.startsWith("en-") || tag.startsWith("en_");
    }

    /** Removes plain spaces (U+0020) directly before the cursor; never newline, tab, indent or selections. */
    private static void trimSpaces(JournalingInputConnection ic) {
        CharSequence before = ic.getTextBeforeCursor(16, 0);
        if (before == null || before.length() == 0 || before.charAt(before.length() - 1) != ' ') return;
        CharSequence selected = ic.getSelectedText(0);
        if (selected != null && selected.length() > 0) return;
        int spaces = 0;
        while (spaces < before.length() && before.charAt(before.length() - 1 - spaces) == ' ') spaces++;
        // Nothing real before the spaces (start of text, indentation or a longer run): leave untouched.
        if (spaces == before.length()) return;
        ic.journaledDelete(spaces, 0);
    }

    private static char closerOf(char opener) {
        switch (opener) {
            case '(': return ')';
            case '[': return ']';
            case '{': return '}';
            default: return opener;
        }
    }

    private static boolean quote(char c) { return c == '"' || c == '`'; }

    private static Boolean pair(JournalingInputConnection ic, char c, boolean close, boolean wrap) {
        // Closer first: typing over an auto-inserted closer must win over opening a new pair (quotes, backtick).
        if (close && CLOSERS.indexOf(c) >= 0 && PENDING.length() > 0 && PENDING.charAt(PENDING.length() - 1) == c) {
            CharSequence after = ic.getTextAfterCursor(1, 0);
            if (after != null && after.length() == 1 && after.charAt(0) == c) {
                if (!ic.journaledCommit("", 2)) return null;
                PENDING.setLength(PENDING.length() - 1);
                return Boolean.TRUE;
            }
            PENDING.setLength(0);
        }
        if (OPENERS.indexOf(c) < 0) return null;
        char closer = closerOf(c);
        if (wrap) {
            CharSequence selected = ic.getSelectedText(0);
            if (selected != null && selected.length() > 0) {
                return ic.journaledCommit(c + selected.toString() + closer, 1) ? Boolean.TRUE : null;
            }
        }
        if (!close) return null;
        CharSequence before = ic.getTextBeforeCursor(1, 0);
        CharSequence after = ic.getTextAfterCursor(1, 0);
        char prev = before != null && before.length() > 0 ? before.charAt(0) : 0;
        char next = after != null && after.length() > 0 ? after.charAt(0) : 0;
        if (quote(c) && (Character.isLetterOrDigit(prev) || prev == c)) return null;
        if (Character.isLetterOrDigit(next)) return null;
        ic.beginBatchEdit();
        try {
            if (!ic.journaledCommit(String.valueOf(c), 1)) return null;
            // Cursor position 0 places the caret between the opener and the closer.
            if (ic.journaledCommit(String.valueOf(closer), 0)) PENDING.append(closer);
        } finally { ic.endBatchEdit(); }
        return Boolean.TRUE;
    }

    // ---------------------------------------------------------------- delete

    static Boolean delete(JournalingInputConnection ic, int beforeLength, int afterLength) {
        if (beforeLength != 1 || afterLength != 0) return null;
        return backspace(ic, false);
    }

    static Boolean key(JournalingInputConnection ic, KeyEvent event) {
        if (event.getKeyCode() != KeyEvent.KEYCODE_DEL || event.getAction() != KeyEvent.ACTION_DOWN
                || event.getMetaState() != 0) return null;
        return backspace(ic, event.getRepeatCount() > 0);
    }

    private static Boolean backspace(JournalingInputConnection ic, boolean knownRepeat) {
        try {
            InputMethodService ime = GboardEditingAccessPointsRuntime.snippetService();
            if (ime == null) return null;
            SharedPreferences prefs = GboardPatchesSettings.preferences(ime);
            if (prefs.getBoolean(PREF_PAIR_BACKSPACE, false) && PENDING.length() > 0) {
                CharSequence before = ic.getTextBeforeCursor(1, 0);
                CharSequence after = ic.getTextAfterCursor(1, 0);
                CharSequence selected = ic.getSelectedText(0);
                if ((selected == null || selected.length() == 0)
                        && before != null && before.length() == 1 && after != null && after.length() == 1
                        && after.charAt(0) == PENDING.charAt(PENDING.length() - 1)
                        && OPENERS.indexOf(before.charAt(0)) >= 0
                        && closerOf(before.charAt(0)) == after.charAt(0)) {
                    if (ic.journaledDelete(1, 1)) {
                        PENDING.setLength(PENDING.length() - 1);
                        return Boolean.TRUE;
                    }
                }
            }
            if (prefs.getBoolean(PREF_BACKSPACE_HAPTIC, false)) repeatHaptic(ime, ic, knownRepeat);
        } catch (Throwable ignored) { /* native delete proceeds */ }
        return null;
    }

    /** One pulse per native repeat tick (no timer of our own); nothing to delete means no pulse. */
    private static void repeatHaptic(InputMethodService ime, JournalingInputConnection ic, boolean keyRepeat) {
        long mark = nativeRepeatAt;
        boolean repeat = keyRepeat || (mark != 0 && SystemClock.uptimeMillis() - mark <= REPEAT_TICK_WINDOW_MS);
        if (!repeat) return;
        nativeRepeatAt = 0; // one pulse per tick
        CharSequence before = ic.getTextBeforeCursor(1, 0);
        CharSequence selected = ic.getSelectedText(0);
        if ((before == null || before.length() == 0) && (selected == null || selected.length() == 0)) return;
        View view = ime.getWindow() == null || ime.getWindow().getWindow() == null
                ? null : ime.getWindow().getWindow().getDecorView();
        if (view != null) view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
    }
}
