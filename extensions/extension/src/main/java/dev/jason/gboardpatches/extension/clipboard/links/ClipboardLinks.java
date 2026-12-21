package dev.jason.gboardpatches.extension.clipboard.links;

import android.content.Context;
import android.widget.TextView;
import dev.jason.gboardpatches.extension.clipboard.GboardClipboardSettings;
import dev.jason.gboardpatches.extension.flagsettings.GboardFlagRuntimeContext;
import java.lang.reflect.Field;

/**
 * Clean Clipboard Links glue. The Android clipboard and Gboard's record keep the original URL;
 * the clean form is derived when a card is displayed and when a native paste is dispatched.
 */
public final class ClipboardLinks {
    private ClipboardLinks() {
    }

    public static boolean enabled() {
        try {
            Context context = GboardFlagRuntimeContext.resolveContext();
            return GboardClipboardSettings.readCleanLinks(context);
        } catch (Throwable ignored) {
            return false;
        }
    }

    /** Native paste dispatch: returns the text to insert (clean URL, or the unchanged text). */
    public static String forPaste(String text) {
        try {
            return enabled() ? ClipboardLinkCleaner.clean(text) : text;
        } catch (Throwable ignored) {
            return text;
        }
    }

    /** Pill / chip label: the clean URL for display only; the stored clip keeps the original. */
    public static String forDisplay(String text) {
        return forPaste(text);
    }

    /**
     * Quick Paste direct system paste ({@code enable_system_clipboard_direct_paste_for_quick_paste},
     * android.R.id.paste) inserts the raw clipboard text and would bypass the cleaner. When the
     * clip text has a clean form, the direct route is declined so the stock text dispatcher (which
     * cleans) is used; ordinary text keeps the native route untouched.
     */
    public static boolean directPasteAllowed(Object clip, boolean stockAllows) {
        if (!stockAllows) return false;
        try {
            if (!enabled()) return true;
            Object model = field(clip, "g");
            Object raw = model == null ? null : field(model, "a");
            return !(raw instanceof String) || !hasCleanForm((String) raw);
        } catch (Throwable ignored) {
            return stockAllows;
        }
    }

    static boolean hasCleanForm(String text) {
        return text != null && !ClipboardLinkCleaner.clean(text).equals(text);
    }

    /** Card bind: shows the clean URL when the card displays exactly the stored URL. */
    public static void applyDisplay(TextView view, Object clip) {
        try {
            if (view == null || clip == null || !enabled()) return;
            Object model = field(clip, "g");
            Object raw = model == null ? null : field(model, "a");
            if (!(raw instanceof String)) return;
            CharSequence shown = view.getText();
            if (shown == null || !shown.toString().equals(raw)) return;
            String cleaned = ClipboardLinkCleaner.clean((String) raw);
            if (!cleaned.equals(raw)) view.setText(cleaned);
        } catch (Throwable ignored) {
            // The stock card is left as bound.
        }
    }

    private static Object field(Object owner, String name) throws Exception {
        Field f = owner.getClass().getDeclaredField(name);
        f.setAccessible(true);
        return f.get(owner);
    }
}
