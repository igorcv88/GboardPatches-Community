package dev.jason.gboardpatches.extension.flowmode;

import android.content.SharedPreferences;

import dev.jason.gboardpatches.extension.flagsettings.GboardFlagRuntimeContext;

public final class GboardFlowModeRuntime {
    private static final int ENABLED_STATE_UNKNOWN = -1;
    private static final int ENABLED_STATE_FALSE = 0;
    private static final int ENABLED_STATE_TRUE = 1;

    private static volatile int enabledState = ENABLED_STATE_UNKNOWN;

    private GboardFlowModeRuntime() {
    }

    public static Object applyFlagValue(String flagName, Object stockResult) {
        try {
            return applyFlagValue(
                    flagName,
                    stockResult,
                    GboardFlagRuntimeContext.preferencesOrNull());
        } catch (Throwable ignored) {
            enabledState = ENABLED_STATE_FALSE;
            return stockResult;
        }
    }

    static Object applyFlagValue(
            String flagName,
            Object stockResult,
            SharedPreferences preferences) {
        try {
            if (!GboardFlowModePolicy.isTargetFlagName(flagName)) {
                return stockResult;
            }
            if (preferences == null) {
                enabledState = ENABLED_STATE_FALSE;
                return stockResult;
            }
            boolean enabled = GboardFlowModeSettings.readEnabled(preferences);
            enabledState = enabled ? ENABLED_STATE_TRUE : ENABLED_STATE_FALSE;
            return GboardFlowModePolicy.maybeForceFlagValue(
                    flagName,
                    stockResult,
                    enabled);
        } catch (Throwable ignored) {
            enabledState = ENABLED_STATE_FALSE;
            return stockResult;
        }
    }

    public static int mapKeyCode(int keyCode) {
        try {
            return GboardFlowModePolicy.mapKeyCode(
                    keyCode,
                    enabledState == ENABLED_STATE_TRUE);
        } catch (Throwable ignored) {
            return keyCode;
        }
    }


    // 18.8 no longer ships the old key-code detector. The observer never consumes
    // touches, reads editor content or accumulates coordinates.
    static final class Cadence {
        private long last;
        private int taps;

        boolean accept(long now, long duration) {
            if (duration < 0 || duration > 200 || now <= last) {
                taps = 0;
                return false;
            }
            taps = now - last > 235 ? 1 : Math.min(5, taps + 1);
            last = now;
            return taps == 5;
        }
    }

    private static final java.util.WeakHashMap<android.view.View, Cadence> sessions =
            new java.util.WeakHashMap<>();

    public static void observeTouch(Object host, Object input) {
        if (!(host instanceof android.view.View view)
                || !(input instanceof android.view.MotionEvent event)
                || event.getActionMasked() != android.view.MotionEvent.ACTION_UP
                || !view.isShown() || view.getWidth() <= 0) return;
        try {
            Cadence cadence = sessions.computeIfAbsent(view, ignored -> new Cadence());
            if (!cadence.accept(event.getEventTime(), event.getEventTime() - event.getDownTime())
                    || !GboardFlowModeSettings.readEnabled(
                            GboardFlagRuntimeContext.preferencesOrNull(view.getContext()))
                    || !android.animation.ValueAnimator.areAnimatorsEnabled()) return;
            android.graphics.drawable.GradientDrawable glow =
                    new android.graphics.drawable.GradientDrawable(
                            android.graphics.drawable.GradientDrawable.Orientation.LEFT_RIGHT,
                            new int[]{0x008bdcff, 0xaa8bdcff, 0xaac49aff, 0x00c49aff});
            int height = Math.max(2, Math.round(3 * view.getResources().getDisplayMetrics().density));
            glow.setBounds(0, 0, view.getWidth(), height);
            android.animation.ValueAnimator fade = android.animation.ValueAnimator.ofInt(255, 0);
            fade.setDuration(200);
            fade.addUpdateListener(a -> glow.setAlpha((Integer) a.getAnimatedValue()));
            fade.addListener(new android.animation.AnimatorListenerAdapter() {
                @Override public void onAnimationEnd(android.animation.Animator a) {
                    view.getOverlay().remove(glow);
                }
            });
            view.getOverlay().add(glow);
            try {
                fade.start();
            } catch (RuntimeException failure) {
                view.getOverlay().remove(glow);
            }
        } catch (RuntimeException ignored) {
            // Optional decoration must not interrupt native dispatch.
        }
    }
}
