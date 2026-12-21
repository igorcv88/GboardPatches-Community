package dev.jason.gboardpatches.extension.keyboardstyle;

import android.view.View;

import dev.jason.gboardpatches.extension.expressivelook.GboardExpressiveLookRuntime;
import dev.jason.gboardpatches.extension.iosstyle.IosStyleRuntime;

/**
 * Passive observer invoked from {@code SoftKeyView.setPressed(boolean)} right after
 * {@code super.setPressed(boolean)}. Never consumes touch events or mutates {@code SoftKeyView}'s
 * native {@code OnTouchListener}.
 */
public final class SoftKeyPressDispatcher {
    private SoftKeyPressDispatcher() {
    }

    public static void onSoftKeyPressed(View keyView, boolean pressed) {
        if (keyView == null) {
            return;
        }
        try {
            GboardExpressiveLookRuntime.onSoftKeyPressed(keyView, pressed);
        } catch (Throwable ignored) {
        }
        try {
            IosStyleRuntime.onSoftKeyPressed(keyView, pressed);
        } catch (Throwable ignored) {
        }
    }
}
