package dev.jason.gboardpatches.extension.toolbarroundchips;

import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.animation.Interpolator;
import android.view.animation.OvershootInterpolator;
import android.view.animation.PathInterpolator;
import android.widget.TextView;

import dev.jason.gboardpatches.extension.settings.GboardPatchesFeatureAvailability;

/**
 * Adds selectable Keys Cafe-inspired GPU micro-animations (Soft wave, Bounce, Shrink pop,
 * Zoom pop, Wobble tilt, Slide wave) when suggestion words update in Gboard's top strip.
 * Zero layout mutations and zero touch interception.
 */
public final class GboardSmoothSuggestionsRuntime {
    static final long ANIMATION_DURATION_MS = 290L;
    static final long STAGGER_STEP_MS = 30L;
    static final float START_ALPHA = 0.0f;
    static final float START_SCALE = 0.86f;
    static final float SLIDE_DP = 2.0f;

    private static final int TAG_LAST_CANDIDATE_TEXT = 0x7A4B1901;
    private static volatile Interpolator iosSpring;
    private static final OvershootInterpolator SPRING_BOUNCE = new OvershootInterpolator(2.2f);
    private static final OvershootInterpolator SPRING_POP = new OvershootInterpolator(2.4f);

    private GboardSmoothSuggestionsRuntime() {
    }

    private static Interpolator iosSpring() {
        Interpolator cached = iosSpring;
        if (cached == null) {
            cached = new PathInterpolator(0.16f, 1.0f, 0.28f, 1.0f);
            iosSpring = cached;
        }
        return cached;
    }

    public static void afterSoftKeyBind(View softKeyView) {
        if (softKeyView == null) {
            return;
        }
        try {
            if (!GboardPatchesFeatureAvailability.hasFeature(
                    softKeyView.getContext(),
                    GboardPatchesFeatureAvailability.FEATURE_SMOOTH_SUGGESTIONS)) {
                resetState(softKeyView);
                return;
            }
            if (!isCandidateView(softKeyView)) {
                return;
            }
            if (!GboardToolbarRoundChipsSettings.isSmoothSuggestionsEnabled(softKeyView.getContext())) {
                resetState(softKeyView);
                return;
            }
            if (areSystemAnimationsDisabled(softKeyView)) {
                resetState(softKeyView);
                return;
            }
            String text = extractCandidateText(softKeyView);
            Object previous = softKeyView.getTag(TAG_LAST_CANDIDATE_TEXT);
            if (text == null || text.isEmpty()) {
                softKeyView.setTag(TAG_LAST_CANDIDATE_TEXT, null);
                resetState(softKeyView);
                return;
            }
            if (text.equals(previous)) {
                return;
            }
            softKeyView.setTag(TAG_LAST_CANDIDATE_TEXT, text);
            if (!softKeyView.isAttachedToWindow() || softKeyView.getWidth() <= 0) {
                return;
            }

            int style = GboardToolbarRoundChipsSettings.getSmoothSuggestionsStyle(softKeyView.getContext());
            int slotIdx = resolveSlotIndex(softKeyView);
            long delayMs = Math.min(slotIdx, 3) * STAGGER_STEP_MS;
            float density = softKeyView.getResources().getDisplayMetrics().density;

            softKeyView.animate().cancel();
            cancelRealTimeAnimation(softKeyView);
            softKeyView.setPivotX(softKeyView.getWidth() * 0.5f);
            softKeyView.setPivotY(softKeyView.getHeight() * 0.6f);
            resetTransforms(softKeyView);

            long realDurationMs = GboardToolbarRoundChipsSettings.readSmoothSuggestionsDurationMs(softKeyView.getContext());
            float startAlpha = 1f;
            float startScale = 1f;
            float startTx = 0f;
            float startTy = 0f;
            float startRot = 0f;
            android.view.animation.Interpolator interp = iosSpring();

            switch (style) {
                case GboardToolbarRoundChipsSettings.SUGGESTION_STYLE_BOUNCE:
                    startAlpha = 0.25f;
                    startTy = -8.5f * density;
                    startScale = 1.08f;
                    interp = SPRING_BOUNCE;
                    break;
                case GboardToolbarRoundChipsSettings.SUGGESTION_STYLE_SHRINK:
                    startAlpha = 0.20f;
                    startScale = 0.72f;
                    interp = SPRING_POP;
                    break;
                case GboardToolbarRoundChipsSettings.SUGGESTION_STYLE_GROW:
                    startAlpha = 0.20f;
                    startScale = 1.22f;
                    interp = SPRING_BOUNCE;
                    break;
                case GboardToolbarRoundChipsSettings.SUGGESTION_STYLE_TILT:
                    startAlpha = 0.25f;
                    startRot = (slotIdx % 2 == 0) ? -9f : 9f;
                    startScale = 0.88f;
                    interp = SPRING_POP;
                    break;
                case GboardToolbarRoundChipsSettings.SUGGESTION_STYLE_SLIDE:
                    startAlpha = 0f;
                    startTx = 10f * density;
                    interp = iosSpring();
                    break;
                case GboardToolbarRoundChipsSettings.SUGGESTION_STYLE_SOFT_WAVE:
                default:
                    startAlpha = START_ALPHA;
                    startScale = START_SCALE;
                    startTy = SLIDE_DP * density;
                    interp = iosSpring();
                    break;
            }
            startRealTimeAnimation(softKeyView, delayMs, realDurationMs,
                    startAlpha, startScale, startTx, startTy, startRot, interp);
        } catch (Throwable ignored) {
            // Never disrupt candidate binding or typing latency.
        }
    }

    private static final int TAG_RT_ANIM = 0x7f0b7912;

    private static void resetTransforms(View view) {
        view.setAlpha(1f);
        view.setScaleX(1f);
        view.setScaleY(1f);
        view.setTranslationX(0f);
        view.setTranslationY(0f);
        view.setRotation(0f);
    }

    private static void cancelRealTimeAnimation(View view) {
        Object tag = view.getTag(TAG_RT_ANIM);
        if (tag instanceof Runnable) {
            view.removeCallbacks((Runnable) tag);
            view.setTag(TAG_RT_ANIM, null);
        }
    }

    /**
     * Wall-clock monotonic frame driver (SystemClock.uptimeMillis + postOnAnimation) so animation
     * duration stays identical regardless of Android's global animator_duration_scale (e.g. 0.33x).
     * Zero CPU/render cost once completed or when detached.
     */
    private static void startRealTimeAnimation(
            View view,
            long delayMs,
            long durationMs,
            float startAlpha,
            float startScale,
            float startTx,
            float startTy,
            float startRot,
            android.view.animation.Interpolator interpolator) {
        final long originMs = android.os.SystemClock.uptimeMillis() + Math.max(0L, delayMs);
        final long dur = Math.max(1L, durationMs);
        view.setAlpha(startAlpha);
        view.setScaleX(startScale);
        view.setScaleY(startScale);
        view.setTranslationX(startTx);
        view.setTranslationY(startTy);
        view.setRotation(startRot);

        final Runnable[] holder = new Runnable[1];
        Runnable step = () -> {
            if (!view.isAttachedToWindow()) {
                resetTransforms(view);
                view.setTag(TAG_RT_ANIM, null);
                return;
            }
            long now = android.os.SystemClock.uptimeMillis();
            if (now < originMs) {
                view.postOnAnimation(holder[0]);
                return;
            }
            float rawT = Math.min(1f, (now - originMs) / (float) dur);
            float t = interpolator.getInterpolation(rawT);
            view.setAlpha(Math.max(0f, Math.min(1f, startAlpha + (1f - startAlpha) * t)));
            float sc = startScale + (1f - startScale) * t;
            view.setScaleX(sc);
            view.setScaleY(sc);
            view.setTranslationX(startTx * (1f - t));
            view.setTranslationY(startTy * (1f - t));
            view.setRotation(startRot * (1f - t));
            if (rawT < 1f) {
                view.postOnAnimation(holder[0]);
            } else {
                resetTransforms(view);
                view.setTag(TAG_RT_ANIM, null);
            }
        };
        holder[0] = step;
        view.setTag(TAG_RT_ANIM, step);
        view.postOnAnimation(step);
    }

    private static int resolveSlotIndex(View view) {
        if (view.getParent() instanceof ViewGroup parent) {
            int idx = parent.indexOfChild(view);
            if (idx > 0) {
                return idx;
            }
        }
        return 0;
    }

    public static boolean isCandidateView(View view) {
        if (hasCandidateTag(view.getTag())) {
            return true;
        }
        ViewParent parent = view.getParent();
        for (int depth = 0; depth < 3 && parent instanceof View parentView; depth++) {
            if (hasCandidateTag(parentView.getTag())) {
                return true;
            }
            String cls = parentView.getClass().getSimpleName();
            if (cls != null && cls.contains("Candidate")) {
                return true;
            }
            parent = parentView.getParent();
        }
        return false;
    }

    static boolean hasCandidateTag(Object tag) {
        if (!(tag instanceof String s)) {
            return false;
        }
        return s.contains(".for-candidate-key") || s.contains(".candidates-area");
    }

    private static String extractCandidateText(View view) {
        if (view instanceof TextView tv && tv.getVisibility() == View.VISIBLE) {
            CharSequence cs = tv.getText();
            if (cs != null && cs.length() > 0) {
                return cs.toString();
            }
        }
        if (view instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) {
                String found = extractCandidateText(group.getChildAt(i));
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private static boolean areSystemAnimationsDisabled(View view) {
        try {
            float scale = android.provider.Settings.Global.getFloat(
                    view.getContext().getContentResolver(),
                    android.provider.Settings.Global.ANIMATOR_DURATION_SCALE,
                    1.0f);
            return scale == 0f;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static void resetState(View view) {
        cancelRealTimeAnimation(view);
        if (view.getAlpha() < 0.99f || view.getScaleX() < 0.99f
                || view.getTranslationY() != 0f || view.getTranslationX() != 0f
                || view.getRotation() != 0f) {
            view.animate().cancel();
            view.setAlpha(1f);
            view.setScaleX(1f);
            view.setScaleY(1f);
            view.setTranslationX(0f);
            view.setTranslationY(0f);
            view.setRotation(0f);
        }
    }
}
