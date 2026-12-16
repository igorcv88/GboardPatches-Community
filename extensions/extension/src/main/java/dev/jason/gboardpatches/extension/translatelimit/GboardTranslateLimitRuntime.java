package dev.jason.gboardpatches.extension.translatelimit;

import android.text.InputFilter;
import android.widget.EditText;
import java.util.ArrayList;
import java.util.List;

/** Removes only the length filter of the native translator input; other filters stay. */
public final class GboardTranslateLimitRuntime {
    private GboardTranslateLimitRuntime() {
    }

    public static void removeTranslateLimit(EditText editText) {
        try {
            if (editText == null) return;
            InputFilter[] filters = editText.getFilters();
            if (filters == null || filters.length == 0) return;
            List<InputFilter> kept = new ArrayList<InputFilter>(filters.length);
            for (InputFilter filter : filters) {
                if (!(filter instanceof InputFilter.LengthFilter)) kept.add(filter);
            }
            if (kept.size() != filters.length) {
                editText.setFilters(kept.toArray(new InputFilter[0]));
            }
        } catch (Throwable ignored) {
            // Stock translator behavior is kept if the filter cannot be changed.
        }
    }
}
