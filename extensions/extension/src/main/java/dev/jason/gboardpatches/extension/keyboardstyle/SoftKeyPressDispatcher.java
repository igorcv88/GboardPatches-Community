package dev.jason.gboardpatches.extension.keyboardstyle;

import android.view.View;

/**
 * Passive observer invoked from {@code SoftKeyView.setPressed(boolean)} right after
 * {@code super.setPressed(boolean)}. Never consumes touch events or mutates {@code SoftKeyView}'s
 * native {@code OnTouchListener}.
 */
public final class SoftKeyPressDispatcher {
    private SoftKeyPressDispatcher() {
    }

    public static void onSoftKeyPressed(View keyView, boolean pressed) {
        // Discontinued Expressive Look and iOS Style consumers were removed in post-173 cleanup.
    }
}
