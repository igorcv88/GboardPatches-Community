/*
 * Glass Press Effect — ported from JacksonJones2003/immersive-keyboard-patches
 * Original: extensions/extension/src/main/java/app/immersivekeyboard/extension/PressEffect.java
 * Licensed under GNU General Public License v3.0 (GPLv3).
 */
package dev.jason.gboardpatches.extension.glasspress;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.Interpolator;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

import dev.jason.gboardpatches.extension.settings.GboardPatchesSettings;

/**
 * Touch feedback in the style of liquid glass controls (C4 / ID 54):
 * a soft light blooms out from the finger across the keyboard background, and the keys around the
 * finger dip and spring back with a small wobble when released. Independent of the keyboard style
 * selector (C0) and completely inactive when toggled off.
 */
@SuppressWarnings("unused")
public final class PressEffect {
    public static final String PREF_ENABLED = "pref_glass_press_effect_enabled";

    static final long FLASH_RISE_MS = 70;
    static final long FLASH_FADE_MS = 380;
    static final int FLASH_PEAK_ALPHA_DARK = 30;
    static final int FLASH_PEAK_ALPHA_LIGHT = 48;
    private static final float FLASH_RADIUS_FRACTION = 0.55f;
    private static final float PRESS_DEPTH = 0.06f;
    private static final float REACH_KEYS = 1.6f;
    private static final long PRESS_MS = 90;
    private static final long SPRING_MS = 420;
    private static final float GLIDE_STEP = 0.15f;
    private static final long GLIDE_MS = 60;

    private static final String KEY_VIEW_CLASS = "SoftKeyView";
    private static final String HEADER_AREA_TAG = ".keyboard-header-area";

    private static final Map<View, State> STATES = new WeakHashMap<>();

    private PressEffect() {
    }

    public static boolean isEnabled(Context context) {
        if (context == null) {
            return false;
        }
        try {
            SharedPreferences prefs = GboardPatchesSettings.preferences(context);
            return prefs != null && prefs.getBoolean(PREF_ENABLED, false);
        } catch (Throwable ignored) {
            return false;
        }
    }

    /** Injection point. Observer called in InputView.dispatchTouchEvent without consuming events. */
    public static void onTouch(View inputView, MotionEvent event) {
        if (inputView == null || event == null) {
            return;
        }
        try {
            dev.jason.gboardpatches.extension.expressive.ExpressiveKeyboardRuntime
                    .onInputViewTouch(inputView, event);
        } catch (Throwable ignored) {
        }
        try {
            if (!isEnabled(inputView.getContext())) {
                State stale = STATES.remove(inputView);
                if (stale != null) {
                    stale.releaseAll();
                }
                return;
            }
            State state = STATES.get(inputView);
            if (state == null) {
                state = new State();
                STATES.put(inputView, state);
            }
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_POINTER_DOWN) {
                int index = event.getActionIndex();
                float x = event.getX(index);
                float y = event.getY(index);
                state.flash(inputView, x, y);
                state.press(inputView, event.getPointerId(index), x, y);
            } else if (action == MotionEvent.ACTION_MOVE) {
                for (int index = 0; index < event.getPointerCount(); index++) {
                    state.move(event.getPointerId(index), event.getX(index), event.getY(index));
                }
            } else if (action == MotionEvent.ACTION_POINTER_UP) {
                state.release(event.getPointerId(event.getActionIndex()));
            } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                state.releaseAll();
            }
        } catch (Throwable ignored) {
            // Feedback must never get in the way of typing.
        }
    }

    /** Injection point. Called from InputView.dispatchDraw right after super.dispatchDraw. */
    public static void draw(View inputView, Canvas canvas) {
        if (inputView == null || canvas == null) {
            return;
        }
        try {
            if (!isEnabled(inputView.getContext())) {
                return;
            }
            State state = STATES.get(inputView);
            if (state != null) {
                state.drawFlash(inputView, canvas);
            }
        } catch (Throwable ignored) {
            // Never block drawing.
        }
    }

    static void clearStatesForTesting() {
        STATES.clear();
    }

    private static final class State {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private float flashX;
        private float flashY;
        private long flashStart = -1;
        private final Map<Integer, Touch> pressed = new HashMap<>();

        void flash(View view, float x, float y) {
            flashX = x;
            flashY = y;
            flashStart = SystemClock.uptimeMillis();
            view.invalidate();
        }

        void drawFlash(View view, Canvas canvas) {
            if (flashStart < 0) {
                return;
            }
            long elapsed = SystemClock.uptimeMillis() - flashStart;
            float strength;
            if (elapsed < FLASH_RISE_MS) {
                strength = elapsed / (float) FLASH_RISE_MS;
            } else if (elapsed < FLASH_RISE_MS + FLASH_FADE_MS) {
                float fade = 1f - (elapsed - FLASH_RISE_MS) / (float) FLASH_FADE_MS;
                strength = fade * fade;
            } else {
                flashStart = -1;
                return;
            }
            float spread = 0.75f + 0.25f * Math.min(1f, elapsed / (float) (FLASH_RISE_MS + FLASH_FADE_MS));
            float radius = Math.max(1f, view.getWidth() * FLASH_RADIUS_FRACTION * spread);
            boolean dark = (view.getResources().getConfiguration().uiMode
                    & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
            int alpha = Math.round(
                    (dark ? FLASH_PEAK_ALPHA_DARK : FLASH_PEAK_ALPHA_LIGHT) * strength);
            paint.setShader(new RadialGradient(flashX, flashY, radius,
                    new int[]{Color.argb(alpha, 255, 255, 255),
                            Color.argb(alpha / 3, 255, 255, 255), Color.TRANSPARENT},
                    new float[]{0f, 0.45f, 1f}, Shader.TileMode.CLAMP));
            int save = canvas.save();
            canvas.clipRect(0, 0, view.getWidth(), view.getHeight());
            canvas.drawRect(0, 0, view.getWidth(), view.getHeight(), paint);
            canvas.restoreToCount(save);
            paint.setShader(null);
            view.postInvalidateOnAnimation();
        }

        void press(View inputView, int pointer, float x, float y) {
            release(pointer);
            List<View> keys = new ArrayList<>();
            collectKeys(inputView, keys);
            if (keys.isEmpty()) {
                return;
            }
            int[] origin = new int[2];
            int[] location = new int[2];
            inputView.getLocationInWindow(origin);
            float keyWidth = 0;
            float nearest = Float.MAX_VALUE;
            float[][] bounds = new float[keys.size()][];
            for (int index = 0; index < keys.size(); index++) {
                View key = keys.get(index);
                key.getLocationInWindow(location);
                float left = location[0] - origin[0];
                float top = location[1] - origin[1];
                float centreX = left + key.getWidth() / 2f;
                float centreY = top + key.getHeight() / 2f;
                bounds[index] = new float[]{left, top, centreX, centreY};
                float distance = (float) Math.hypot(centreX - x, centreY - y);
                if (distance < nearest) {
                    nearest = distance;
                    keyWidth = Math.min(key.getWidth(), key.getHeight() * 1.5f);
                }
            }
            Touch touch = new Touch(keys, bounds, Math.max(1f, keyWidth * REACH_KEYS));
            pressed.put(pointer, touch);
            dip(touch, x, y, PRESS_MS);
        }

        void move(int pointer, float x, float y) {
            Touch touch = pressed.get(pointer);
            if (touch != null && Math.hypot(x - touch.x, y - touch.y)
                    >= touch.reach * GLIDE_STEP) {
                dip(touch, x, y, GLIDE_MS);
            }
        }

        private void dip(Touch touch, float x, float y, long duration) {
            touch.x = x;
            touch.y = y;
            List<View> held = new ArrayList<>();
            for (int index = 0; index < touch.keys.size(); index++) {
                float[] key = touch.bounds[index];
                float distance = (float) Math.hypot(key[2] - x, key[3] - y);
                if (distance >= touch.reach) {
                    continue;
                }
                float falloff = 0.5f + 0.5f * (float) Math.cos(Math.PI * distance / touch.reach);
                View view = touch.keys.get(index);
                view.setPivotX(x - key[0]);
                view.setPivotY(y - key[1]);
                float target = 1f - PRESS_DEPTH * falloff;
                view.animate().cancel();
                view.animate().scaleX(target).scaleY(target)
                        .setDuration(duration).setInterpolator(null).start();
                held.add(view);
            }
            for (View view : touch.held) {
                if (!held.contains(view)) {
                    springBack(view);
                }
            }
            touch.held = held;
        }

        void release(int pointer) {
            Touch touch = pressed.remove(pointer);
            if (touch == null) {
                return;
            }
            for (View key : touch.held) {
                springBack(key);
            }
        }

        private static void springBack(View key) {
            key.animate().cancel();
            key.animate().scaleX(1f).scaleY(1f)
                    .setDuration(SPRING_MS).setInterpolator(SPRING).start();
        }

        void releaseAll() {
            for (Integer pointer : new ArrayList<>(pressed.keySet())) {
                release(pointer);
            }
        }

        private static void collectKeys(View view, List<View> out) {
            if (view.getVisibility() != View.VISIBLE) {
                return;
            }
            Object tag = view.getTag();
            if (tag instanceof String && ((String) tag).contains(HEADER_AREA_TAG)) {
                return;
            }
            if (view.getClass().getName().endsWith(KEY_VIEW_CLASS)) {
                if (view.getWidth() > 0 && view.getHeight() > 0) {
                    out.add(view);
                }
                return;
            }
            if (view instanceof ViewGroup) {
                ViewGroup group = (ViewGroup) view;
                for (int index = 0; index < group.getChildCount(); index++) {
                    collectKeys(group.getChildAt(index), out);
                }
            }
        }
    }

    private static final class Touch {
        final List<View> keys;
        final float[][] bounds;
        final float reach;
        List<View> held = new ArrayList<>();
        float x;
        float y;

        Touch(List<View> keys, float[][] bounds, float reach) {
            this.keys = keys;
            this.bounds = bounds;
            this.reach = reach;
        }
    }

    private static final Interpolator SPRING = t ->
            (float) (1 - Math.exp(-8.5 * t) * Math.cos(13 * t));
}
