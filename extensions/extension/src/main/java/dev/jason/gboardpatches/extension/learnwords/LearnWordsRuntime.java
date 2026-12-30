package dev.jason.gboardpatches.extension.learnwords;

import dev.jason.gboardpatches.extension.manualincognito.GboardManualIncognitoRuntime;

import android.content.Context;
import android.inputmethodservice.InputMethodService;
import android.text.InputType;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;

/**
 * Entry points for the hooks the patch adds (onStartInputView, onWindowHidden, the suggestion
 * strip update and the candidate tap handler). Never throws into Gboard.
 *
 * A word is learned only after two explicit taps on its original spelling. Learned words that
 * match the typed prefix are offered ahead of Gboard's own suggestions in the native strip.
 * Adapted from the upstream learn-words runtime; the automatic LearnSession detector is not used.
 */
public final class LearnWordsRuntime {
    /** One letter is enough: WordStore then shows only words typed often enough to be a habit. */
    private static final int MIN_PREFIX_LETTERS = 1;

    private static final WordStore STORE = new WordStore();
    public static final String PREF_ENABLED = "pref_learn_typed_words_enabled";
    private static final int TEXT_WINDOW = 64;
    private static final long TAP_DEDUPE_MS = 800L;
    private static String lastTapWord;
    private static long lastTapAt;

    private static WeakReference<InputMethodService> service = new WeakReference<>(null);
    private static boolean fieldAllowed;

    private LearnWordsRuntime() {
    }

    public static void onInputViewStarted(Object receiver, EditorInfo info) {
        try {
            if (!(receiver instanceof InputMethodService)) {
                return;
            }
            InputMethodService ime = (InputMethodService) receiver;
            service = new WeakReference<>(ime);
            fieldAllowed = isLearnableField(info) && isEnabled(ime);
            if (fieldAllowed) {
                Context app = ime.getApplicationContext();
                STORE.open(app != null ? app : ime);
            }
        } catch (Throwable ignored) {
            // Never break typing.
        }
    }

    public static void onInputWindowHidden() {
        try {
            restoreShiftedSlots();
            fieldAllowed = false;
            service = new WeakReference<>(null);
        } catch (Throwable ignored) {
            // Never break typing.
        }
    }

    /** Learned words with their confirmation counts, for backup/inspection. */
    public static List<Object[]> learnedWordsWithCounts() {
        List<Object[]> out = new ArrayList<>();
        for (WordIndex.Entry entry : STORE.snapshot()) {
            out.add(new Object[] {entry.display, entry.count});
        }
        return out;
    }

    /** Backup restore: words already merged into the file are folded into the live index. */
    static void mergeIntoLiveIndex(List<WordIndex.Entry> entries) {
        STORE.mergeIntoMemory(entries);
    }

    // ---- Injection into Gboard's own suggestion strip (Gboard 18.8.1 class names). ----

    /** Gboard's candidate class (Laegy; or Lozm;) and its builder, resolved once. */
    private static final int STRIP_SLOTS = 3;
    private static final int MAX_INJECTED = 2;
    private static Class<?> candidateClass;
    private static Class<?> builderClass;
    private static Field fText;
    private static Field fSlot;
    private static Field fSlotB;
    private static Method mBuild;
    private static boolean reflectFailed;
    /** The candidates created by the last merge, to recognise them when one is tapped. */
    private static final Set<Object> injectedSet =
            Collections.newSetFromMap(new IdentityHashMap<Object, Boolean>());
    /** Fallback for builds that clone candidates before dispatching a tap. */
    private static final Set<String> injectedTexts = new HashSet<>();
    private static final Comparator<Object> BY_SLOT = (a, b) -> slotOf(a) - slotOf(b);

    /** Slot values changed on Gboard's candidates by the last merge, put back before the next one. */
    private static final List<Object> shiftedCandidates = new ArrayList<>();
    private static final List<Integer> shiftedOriginalSlots = new ArrayList<>();
    private static boolean canShiftSlots;

    private static void restoreShiftedSlots() {
        for (int i = 0; i < shiftedCandidates.size(); i++) {
            try {
                fSlot.setInt(shiftedCandidates.get(i), shiftedOriginalSlots.get(i));
            } catch (Throwable ignored) {
                // Nothing to restore.
            }
        }
        shiftedCandidates.clear();
        shiftedOriginalSlots.clear();
    }

    /**
     * Called at the start of Gboard's suggestion-strip update with the list it is about to show.
     * Returns the list to show instead: the learned words you type most come first, then Gboard's
     * own best suggestions fill the slots that are left.
     */
    public static List<Object> mergeCandidates(List<Object> original) {
        try {
            // Undo the previous merge's slot shifts before anything else (including early
            // returns), so native candidates are not left modified and the lists stay bounded.
            restoreShiftedSlots();
            clearInjected();
            if (original == null || original.isEmpty() || !learningAllowed() || reflectFailed) {
                return original;
            }
            InputMethodService ime = service.get();
            InputConnection connection = ime == null ? null : ime.getCurrentInputConnection();
            CharSequence before = connection == null
                    ? null : connection.getTextBeforeCursor(TEXT_WINDOW, 0);
            if (before == null) {
                return original;
            }
            String prefix = WordText.currentPrefix(before);
            if (prefix == null || WordText.letterCount(prefix) < MIN_PREFIX_LETTERS) {
                return original;
            }
            // At-mention and e-mail strips own these prefixes; never replace their chips.
            if (prefix.startsWith("@")) {
                return original;
            }
            if (!ensureReflection(original.get(0))) {
                return original;
            }
            List<String> words = STORE.suggest(prefix, MAX_INJECTED + 2);
            // Only skip what is exactly what was typed. A word Gboard also suggests still goes
            // first; Gboard's copy of it is dropped further down.
            List<String> fresh = new ArrayList<>();
            for (String w : words) {
                String shown = WordText.applyCase(prefix, w);
                if (shown.equals(prefix) || fresh.contains(shown)) {
                    continue;
                }
                fresh.add(shown);
                if (fresh.size() == MAX_INJECTED) {
                    break;
                }
            }
            if (fresh.isEmpty()) {
                return original;
            }
            List<Object> sorted = new ArrayList<>(original);
            Collections.sort(sorted, BY_SLOT);
            int base = slotOf(sorted.get(0));

            // Gboard's candidates, best first, without the words learned words already cover.
            List<Object> rest = new ArrayList<>();
            for (Object c : sorted) {
                String t = textOf(c);
                if (t != null && fresh.contains(t)) {
                    continue;
                }
                rest.add(c);
            }
            int room = Math.max(0, STRIP_SLOTS - fresh.size());

            List<Object> result = new ArrayList<>();
            // Learned words take the first slots.
            for (int i = 0; i < fresh.size(); i++) {
                Object c = newCandidate(fresh.get(i), base + i);
                if (c == null) {
                    return original;
                }
                result.add(c);
                injectedSet.add(c);
                injectedTexts.add(fresh.get(i));
            }
            // Gboard's candidates move behind them (or, if slots cannot be moved, only the ones
            // that do not collide with a learned word are kept).
            int next = base + fresh.size();
            for (Object c : rest) {
                if (result.size() - fresh.size() >= room) {
                    break;
                }
                if (canShiftSlots) {
                    int old = slotOf(c);
                    fSlot.setInt(c, next++);
                    shiftedCandidates.add(c);
                    shiftedOriginalSlots.add(old);
                } else if (slotOf(c) < base + fresh.size()) {
                    continue;
                }
                result.add(c);
            }
            return result;
        } catch (Throwable t) {
            // A per-call failure (an unexpected candidate, an InputConnection hiccup) must not
            // disable learned suggestions for the rest of the process. Only ensureReflection()
            // marks reflection as unusable.
            clearInjected();
            restoreShiftedSlots();
            return original;
        }
    }

    /**
     * Called first thing when a suggestion is tapped. True when it was one of ours: the typed
     * prefix is replaced by the word and Gboard's own handling is skipped.
     */
    public static boolean onCandidateSelected(Object candidate) {
        try {
            if (injectedSet.contains(candidate)) {
                String word = textOf(candidate);
                clearInjected();
                // Only consume the native selection when the word was really committed.
                return word != null && accept(word);
            }
            observeOriginalSpellingTap(candidate);
            // Some builds clone or wrap candidates before dispatching the tap; fall back to the
            // text this merge injected, which is still better than Gboard's decoder swallowing it.
            String tapped = textOf(candidate);
            if (tapped != null && injectedTexts.contains(tapped)) {
                clearInjected();
                return accept(tapped);
            }
        } catch (Throwable ignored) {
            // Fall through to Gboard's own handling.
        }
        return false;
    }

    /**
     * A tap on the candidate that equals what is being typed rejects an autocorrection: that is
     * an explicit confirmation of the spelling. The first confirmation is stored below the
     * suggestion threshold; the second promotes the word. Mere typing, accepting a correction or
     * repeated callbacks for the same tap never count. The tap itself is not consumed.
     */
    private static void observeOriginalSpellingTap(Object candidate) {
        if (!learningAllowed() || candidateClass == null && !ensureReflection(candidate)) {
            return;
        }
        String tapped = textOf(candidate);
        if (tapped == null) {
            return;
        }
        InputMethodService ime = service.get();
        InputConnection connection = ime == null ? null : ime.getCurrentInputConnection();
        CharSequence before = connection == null ? null : connection.getTextBeforeCursor(TEXT_WINDOW, 0);
        if (before == null) {
            return;
        }
        String typed = WordText.currentPrefix(before);
        String shown = stripQuotes(tapped.trim());
        if (typed == null || !shown.equals(typed) || WordText.learnable(typed) == null) {
            return;
        }
        long now = System.currentTimeMillis();
        if (typed.equals(lastTapWord) && now - lastTapAt < TAP_DEDUPE_MS) {
            return;
        }
        lastTapWord = typed;
        lastTapAt = now;
        STORE.learn(typed, now);
    }

    private static String stripQuotes(String value) {
        int start = 0;
        int end = value.length();
        while (start < end && "\"'\u201c\u201d\u2018\u2019".indexOf(value.charAt(start)) >= 0) start++;
        while (end > start && "\"'\u201c\u201d\u2018\u2019".indexOf(value.charAt(end - 1)) >= 0) end--;
        return value.substring(start, end);
    }

    private static boolean ensureReflection(Object sample) {
        if (candidateClass != null) {
            return true;
        }
        try {
            candidateClass = sample.getClass();
            ClassLoader loader = candidateClass.getClassLoader();
            // 18.8.3 builds its candidate with Lozj;, 18.8.1 with Laegv;. The builder is accepted
            // only when its factory returns this candidate's own class, so a renamed class that
            // happens to share a name cannot be picked up.
            builderClass = findBuilder(loader);
            if (builderClass == null) {
                reflectFailed = true;
                return false;
            }
            fText = candidateClass.getDeclaredField("a");
            fText.setAccessible(true);
            fSlot = candidateClass.getDeclaredField("l");
            fSlot.setAccessible(true);
            try {
                // Candidates of this build may or may not allow their slot to be rewritten.
                fSlot.setInt(sample, fSlot.getInt(sample));
                canShiftSlots = true;
            } catch (Throwable t) {
                canShiftSlots = false;
            }
            fSlotB = builderClass.getDeclaredField("l");
            fSlotB.setAccessible(true);
            Field builderText = builderClass.getDeclaredField("a");
            builderText.setAccessible(true);
            builderTextField = builderText;
            mBuild = builderClass.getDeclaredMethod("a");
            mBuild.setAccessible(true);
            return true;
        } catch (Throwable t) {
            reflectFailed = true;
            return false;
        }
    }

    /** Builder class names the 18.8 line has used for its candidate class, newest first. */
    private static final String[] BUILDER_CANDIDATES = {"ozj", "aegv"};

    private static Class<?> findBuilder(ClassLoader loader) {
        for (String name : BUILDER_CANDIDATES) {
            try {
                Class<?> type = Class.forName(name, true, loader);
                Method build = type.getDeclaredMethod("a");
                if (build.getReturnType() == candidateClass) {
                    return type;
                }
            } catch (Throwable ignored) {
                // Not this build's builder; try the next name.
            }
        }
        return null;
    }

    private static void clearInjected() {
        injectedSet.clear();
        injectedTexts.clear();
    }

    private static Field builderTextField;

    private static Object newCandidate(String word, int slot) throws Exception {
        Object builder = builderClass.getDeclaredConstructor().newInstance();
        builderTextField.set(builder, word);
        fSlotB.setInt(builder, slot);
        return mBuild.invoke(builder);
    }

    private static int slotOf(Object candidate) {
        try {
            return fSlot.getInt(candidate);
        } catch (Throwable t) {
            return 0;
        }
    }

    private static String textOf(Object candidate) {
        try {
            Object t = fText.get(candidate);
            return t == null ? null : t.toString();
        } catch (Throwable t) {
            return null;
        }
    }

    private static boolean accept(String word) {
        try {
            InputMethodService ime = service.get();
            InputConnection connection = ime == null ? null : ime.getCurrentInputConnection();
            if (connection == null) {
                return false;
            }
            CharSequence before = connection.getTextBeforeCursor(TEXT_WINDOW, 0);
            String prefix = before == null ? null : WordText.currentPrefix(before);
            if (prefix == null) {
                return false;
            }
            boolean committed;
            connection.beginBatchEdit();
            try {
                connection.finishComposingText();
                committed = connection.deleteSurroundingText(prefix.length(), 0)
                        && connection.commitText(word + " ", 1);
            } finally {
                connection.endBatchEdit();
            }
            return committed;
        } catch (Throwable ignored) {
            // Not committed: the native selection proceeds.
            return false;
        }
    }

    private static boolean isEnabled(Context context) {
        try {
            android.content.SharedPreferences prefs =
                    dev.jason.gboardpatches.extension.settings.GboardPatchesSettings.preferences(context);
            return prefs == null || prefs.getBoolean(PREF_ENABLED, true);
        } catch (Throwable ignored) {
            return true;
        }
    }

    /** Plain text fields only: no passwords, e-mail or URL fields, nothing the app marks private. */
    /** Field allowed at input start, and the manual incognito toggle is not on right now. */
    private static boolean learningAllowed() {
        return fieldAllowed && !GboardManualIncognitoRuntime.isManualIncognitoActive();
    }

    private static boolean isLearnableField(EditorInfo info) {
        if (info == null) {
            return false;
        }
        int type = info.inputType;
        if ((type & InputType.TYPE_MASK_CLASS) != InputType.TYPE_CLASS_TEXT) {
            return false;
        }
        int variation = type & InputType.TYPE_MASK_VARIATION;
        if (variation == InputType.TYPE_TEXT_VARIATION_PASSWORD
                || variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                || variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD
                || variation == InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
                || variation == InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS
                || variation == InputType.TYPE_TEXT_VARIATION_URI) {
            return false;
        }
        if ((type & InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS) != 0) {
            return false;
        }
        return (info.imeOptions & EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING) == 0;
    }
}
