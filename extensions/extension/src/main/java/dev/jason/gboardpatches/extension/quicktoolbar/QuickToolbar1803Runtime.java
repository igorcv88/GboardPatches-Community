package dev.jason.gboardpatches.extension.quicktoolbar;

import android.content.res.TypedArray;
import android.content.SharedPreferences;
import java.util.concurrent.ConcurrentHashMap;
import android.os.Looper;
import android.os.Handler;
import android.view.View;
import android.view.ViewGroup;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import dev.jason.gboardpatches.extension.editingaccesspoints.GboardEditingAccessPointsSettings;
import dev.jason.gboardpatches.extension.settings.GboardPatchesSettings;

/** Only original 18.8.3 members reviewed against APK SHA-256 d328f3d6…092f3b. */
public final class QuickToolbar1803Runtime {
    private static WeakReference<Object> controller = new WeakReference<>(null);
    private static WeakReference<Object> manager = new WeakReference<>(null);
    private static WeakReference<View> bar = new WeakReference<>(null);
    private static WeakReference<View> header = new WeakReference<>(null);
    private static WeakReference<View> button = new WeakReference<>(null);
    private static WeakReference<Object> candidateOwner = new WeakReference<>(null);
    private static boolean candidateListNonempty;
    private static QuickToolbarBinding binding;
    private static final View.OnAttachStateChangeListener DETACH = new View.OnAttachStateChangeListener() {
        public void onViewAttachedToWindow(View view) { }
        public void onViewDetachedFromWindow(View view) {
            if (button.get() == view) clearBinding();
        }
    };
    private static boolean applying;
    private static final ConcurrentHashMap<Class<?>, ConcurrentHashMap<String, Field>> FIELDS = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<Class<?>, ConcurrentHashMap<String, Method>> METHODS = new ConcurrentHashMap<>();
    private static SharedPreferences preferences;
    private static boolean enabled = true;
    private static final SharedPreferences.OnSharedPreferenceChangeListener SETTINGS_CHANGED = (prefs, key) -> {
        if (key == null || GboardEditingAccessPointsSettings.ENABLED.equals(key)) {
            enabled = GboardEditingAccessPointsSettings.read(prefs, GboardEditingAccessPointsSettings.ENABLED);
            if (!enabled) QuickToolbar1803Runtime.UI.post(() -> { if (!enabled) reset(); });
        }
    };
    /** Single user-selected mode shared by bound and fallback adapters. */
    private static boolean favoritesSelected;
    /** The native manager may remain valid when an AP controller binding is unavailable. */
    private static WeakReference<Object> selectedManager = new WeakReference<>(null);
    /** Prevent callbacks posted before a toggle/session reset from restoring a closed row. */
    private static long selectionRevision;
    private static final Handler UI = new Handler(Looper.getMainLooper());
    private static Runnable pendingRestore;
    private static WeakReference<View> frameRoot = new WeakReference<>(null);
    private static int frameAttempts;
    private static boolean clipboardPanel;
    private static final android.view.ViewTreeObserver.OnPreDrawListener BEFORE_DRAW = QuickToolbar1803Runtime::beforeDraw;

    private static final java.util.Set<String> REPORTED = ConcurrentHashMap.newKeySet();
    private QuickToolbar1803Runtime() {}

    /** Each distinct reason for leaving the stock path is logged once per process; no user data. */
    static void diagnose(String reason) {
        if (REPORTED.add(reason)) {
            try { android.util.Log.w("GboardPatches", "Quick toolbar: " + reason); }
            catch (Throwable ignored) { }
        }
    }

    public static void onCandidateList(Object owner, Object candidates) {
        if (!main() || applying) return;
        candidateOwner = new WeakReference<>(owner);
        candidateListNonempty = candidates instanceof java.util.List<?> list && !list.isEmpty();
        armFrameGuard();
    }

    public static void onControllerView(Object value) {
        if (!main() || applying) return;
        try {
            Object nativeBar = field(value, "j");
            if (controller.get() == value && bar.get() == nativeBar) return;
            // The 18.8.3 controller does not always expose a View at field j.
            // A failed binding must not erase the active fallback or its candidate state.
            if (!(nativeBar instanceof View nativeView)) {
                diagnose("controller bar is not a view");
                clearBinding();
                controller.clear(); manager.clear(); bar.clear();
                scheduleRestore();
                return;
            }
            // Replacing an adapter is not a user toggle or a new input session.
            clearBinding();
            controller.clear(); manager.clear(); bar.clear();
            Object nativeManager = call(value, "u");
            if (nativeManager == null) { diagnose("controller has no manager"); return; }
            controller = new WeakReference<>(value);
            manager = new WeakReference<>(nativeManager);
            if (favoritesSelected) selectedManager = new WeakReference<>(nativeManager);
            bar = new WeakReference<>(nativeView);
            Object candidates = candidateOwner.get();
            if (candidates != null) onCandidates(candidates);
            scheduleRestore();
        } catch (Throwable failure) { diagnose("controller binding failed: " + failure.getClass().getSimpleName()); clearBinding(); }
    }

    private static final int HEADER_MENU_KEY = 0x7f0b04f8;

    /** Read only. The contextual binding owns the foreground and may hide the icon subtree. */
    public static View headerMenuKey(View headerRoot) {
        View key = headerRoot.findViewById(HEADER_MENU_KEY);
        if (key == null || key.getVisibility() != View.VISIBLE) return null;
        if (key == button.get() && binding != null) return key;
        try {
            int code = primaryCode(key);
            return code == -40005 || code == -40006 ? key : null;
        } catch (Exception ignored) {
            return null;
        }
    }

    public static void onCandidates(Object value) {
        if (!main() || applying || value != candidateOwner.get()) return;
        try {
            Object nativeCandidate = field(value, "c");
            if (!(nativeCandidate instanceof View candidate)) { diagnose("candidate view missing"); return; }
            View rootView = candidate.getRootView();
            View nativeBar = bar.get();
            if (nativeBar == null || candidate.getRootView() != nativeBar.getRootView()) {
                diagnose(nativeBar == null ? "candidates before favorites bar" : "candidates in another window");
                return;
            }
            View left = rootView.findViewById(HEADER_MENU_KEY);
            if (left == null) { diagnose("left header key 0x7f0b04f8 missing"); clearBinding(); return; }
            if (!isToggleCode(primaryCode(left))) { diagnose("left header key has another action"); clearBinding(); return; }
            if (button.get() != left || binding == null) {
                clearBinding();
                Object contents = call(left, "d");
                if (!(contents instanceof ViewGroup content) || contents == left) {
                    diagnose("left header key has no content group"); return;
                }
                TypedArray colors = left.getContext().obtainStyledAttributes(new int[]{android.R.attr.textColorPrimary});
                int color;
                try { color = colors.getColor(0, 0xff808080); } finally { colors.recycle(); }
                binding = new QuickToolbarBinding(left, content, color, new QuickToolbarBinding.Favorites() {
                    public boolean show() { return showFavorites(); }
                    public void hide() { hideFavorites(); }
                });
                button = new WeakReference<>(left);
                left.addOnAttachStateChangeListener(DETACH);
            }
            header = new WeakReference<>(rootView);
            boolean active = rootView.isShown() && rootView.isAttachedToWindow()
                    && left.isShown() && !((Boolean) field(controller.get(), "o"));
            boolean hasCandidates = candidateOwner.get() == value && candidateListNonempty
                    && ((Number) field(value, "g")).intValue() > 0;
            if (preferences == null) {
                preferences = GboardPatchesSettings.preferences(left.getContext());
                enabled = GboardEditingAccessPointsSettings.read(preferences, GboardEditingAccessPointsSettings.ENABLED);
                preferences.registerOnSharedPreferenceChangeListener(SETTINGS_CHANGED);
            }
            binding.update(enabled,
                    active && (candidate.isShown() || favoritesSelected),
                    hasCandidates || favoritesSelected, favoritesSelected);
        } catch (Throwable failure) {
            diagnose("candidate binding failed: " + failure.getClass().getSimpleName());
            clearBinding();
        }
    }

    public static void onCandidatesCleared(Object owner) {
        if (!main() || applying || owner != candidateOwner.get()) return;
        // Native favorites suppress the candidate view without ending the text session.
        // Actual empty candidate lists arrive independently through b(List, ...).
        if (favoritesSelected) { armFrameGuard(); return; }
        clearBinding();
    }

    public static boolean handleEvent(Object nativeManager, Object event) {
        if (!main() || applying || nativeManager == null) return false;
        int code;
        try {
            Object action = call(event, "g");
            if (action == null) return false;
            code = ((Number) field(action, "c")).intValue();
        } catch (Throwable failure) {
            diagnose("event action unreadable: " + failure.getClass().getSimpleName());
            return false;
        }
        onTypingEvent(code);
        if (code != -40005 && code != -40006) return false;
        if (!featureEnabled()) { deselect(); return false; }
        if (binding != null && nativeManager == manager.get()) {
            try {
                if (!isToggleCode(code)) return false;
                View left = button.get(), root = header.get();
                if (left == null || root == null || !root.isShown() || !isToggleCode(primaryCode(left))) {
                    diagnose("bound button no longer matches the header");
                    clearBinding();
                } else {
                    return binding.onMenuEvent();
                }
            } catch (Throwable failure) {
                boolean wasArrow = binding != null && binding.mode() != QuickToolbarState.Mode.STOCK_TOOLBAR;
                diagnose("bound event failed: " + failure.getClass().getSimpleName());
                clearBinding();
                if (wasArrow) return true;
            }
        } else if (binding != null) {
            diagnose("event manager differs from bound controller");
        }
        return fallbackEvent(nativeManager, code);
    }

    /**
     * Used when the arrow binding is absent: while suggestions are active the shortcuts key
     * toggles the native favorites row instead of opening the full panel over the keys.
     */
    static boolean fallbackEvent(Object nativeManager, int code) {
        if (!featureEnabled()) return false;
        // Only favorites this fallback opened are closed here: in the normal keyboard state the
        // native row is visible by itself and the key must keep opening the full panel.
        if (favoritesSelected) {
            if (nativeManager != selectedManager.get()) return false;
            deselect();
            hideFavorites(nativeManager);
            return true;
        }
        if (code != -40005) return false;
        if (!candidateListNonempty || candidateOwner.get() == null) {
            diagnose("stock panel kept: no active suggestions");
            return false;
        }
        if (!invokeShowFavorites(nativeManager)) {
            diagnose("favorites fallback failed; stock panel kept");
            return false;
        }
        favoritesSelected = true;
        selectedManager = new WeakReference<>(nativeManager);
        selectionRevision++;
        armFrameGuard();
        diagnose("favorites shown by event fallback (no button binding)");
        return true;
    }

    /** Selected tools apply only to the current native HEADER candidate owner. */
    public static boolean keepTools(Object owner) {
        if (!main() || applying || !favoritesSelected || !featureEnabled()
                || owner != candidateOwner.get()) return false;
        try {
            Object surface = field(owner, "t");
            return surface instanceof Enum<?> value && "HEADER".equals(value.name());
        } catch (Throwable ignored) { return false; }
    }

    /** Called only by direct native typing events, never by history/paste connection calls. */
    public static void onTypingEvent(int code) {
        if (!main() || applying || !favoritesSelected) return;
        // Unicode scalar key codes, native text input (-10009), backspace and Enter.
        if (code >= 0 && code <= Character.MAX_CODE_POINT || code == -10009
                || code == -5 || code == -4) {
            hideFavorites();
            Object owner = candidateOwner.get();
            if (owner != null) onCandidates(owner);
        }
    }

    /** Selection/candidate callbacks can hide either native surface during history replay.
     * Reconcile before the next frame, after all native arbitration has finished. */
    public static void afterSuccessfulHistoryAction() { if (main()) armFrameGuard(); }

    public static void clipboardPanel(boolean showing) {
        if (!main()) return;
        clipboardPanel = showing;
        dev.jason.gboardpatches.extension.secondtoolbar.GboardSecondToolbarRuntime.panelChanged(showing);
        if (!showing) armFrameGuard();
    }

    private static void armFrameGuard() {
        if (!main() || applying || !favoritesSelected) return;
        frameAttempts = 0;
        try {
            Object owner = candidateOwner.get();
            if (!keepTools(owner)) return;
            View root = null;
            // Opening tools may detach the candidate subtree. Bind to the real toolbar first.
            Object target = selectedManager.get();
            Object holder = field(target, "r");
            Object actualRow = field(holder, "j");
            if (actualRow instanceof View row && row.isAttachedToWindow()) root = row.getRootView();
            if (root == null && field(owner, "c") instanceof View candidate && candidate.isAttachedToWindow()) {
                root = candidate.getRootView();
            }
            if (root == null || !root.isAttachedToWindow()) return;
            if (frameRoot.get() == root) return;
            releaseFrameGuard();
            frameRoot = new WeakReference<>(root);
            root.getViewTreeObserver().addOnPreDrawListener(BEFORE_DRAW);
        } catch (Throwable ignored) { }
    }

    private static void releaseFrameGuard() {
        View root = frameRoot.get(); frameRoot.clear();
        if (root != null && root.getViewTreeObserver().isAlive()) {
            root.getViewTreeObserver().removeOnPreDrawListener(BEFORE_DRAW);
        }
    }

    private static boolean rowVisible(View row) {
        if (!row.isShown() || !row.isAttachedToWindow() || row.getWidth() <= 0 || row.getHeight() <= 0) return false;
        for (View view = row; view != null; ) {
            if (view.getAlpha() <= 0) return false;
            android.view.ViewParent parent = view.getParent();
            view = parent instanceof View value ? value : null;
        }
        return row.getGlobalVisibleRect(new android.graphics.Rect());
    }

    private static boolean beforeDraw() {
        View root = frameRoot.get();
        if (!favoritesSelected || !featureEnabled() || root == null || !root.isAttachedToWindow()) {
            releaseFrameGuard(); return true;
        }
        // Clipboard/search owns another native header; do not replace that panel with tools.
        if (clipboardPanel || dev.jason.gboardpatches.extension.clipboard.ClipboardNativeSearch1803.isOpen() || applying) return true;
        try {
            Object target = selectedManager.get();
            Object holder = field(target, "r");
            Object nativeRow = field(holder, "j");
            if (nativeRow instanceof View row) {
                if (row.isAttachedToWindow() && row.getRootView() != root) return true;
                if (rowVisible(row)) { frameAttempts = 0; return true; }
            }
            if (frameAttempts >= 2) return true; // Never stall drawing if the native holder refuses.
            frameAttempts++;
            if (invokeShowFavorites(target)) {
                root.postInvalidateOnAnimation();
                return false; // Layout the restored row before drawing, never paint the blank frame.
            }
        } catch (Throwable ignored) { }
        return true;
    }


    private static void scheduleRestore() {
        if (!favoritesSelected || pendingRestore != null || applying) return;
        long expected = selectionRevision;
        pendingRestore = () -> {
            pendingRestore = null;
            if (!favoritesSelected || selectionRevision != expected || !featureEnabled() || applying) return;
            Object target = selectedManager.get();
            if (target != null) invokeShowFavorites(target);
        };
        UI.post(pendingRestore);
    }

    private static void deselect() {
        favoritesSelected = false;
        releaseFrameGuard();
        selectedManager.clear();
        selectionRevision++;
        if (pendingRestore != null) UI.removeCallbacks(pendingRestore);
        pendingRestore = null;
    }

    static Boolean enabledOverride; // Tests only.

    private static boolean featureEnabled() {
        if (enabledOverride != null) return enabledOverride;
        if (preferences != null) return enabled;
        try {
            return dev.jason.gboardpatches.extension.editingaccesspoints.GboardEditingAccessPointsRuntime.featureEnabled();
        } catch (Throwable ignored) { return false; }
    }

    private static boolean showFavorites() {
        Object target = manager.get();
        if (target == null || !invokeShowFavorites(target)) return false;
        favoritesSelected = true;
        selectedManager = new WeakReference<>(target);
        selectionRevision++;
        armFrameGuard();
        return true;
    }

    /** Reviewed Lmln.M(ZZLpvy;Z)V: native ordered favorites, never Lmlh.D (all shortcuts). */
    private static boolean invokeShowFavorites(Object target) {
        applying = true;
        try {
            Class<?> reason = target.getClass().getClassLoader().loadClass("pvy");
            Field manual = reason.getDeclaredField("b"); manual.setAccessible(true);
            Method show = target.getClass().getDeclaredMethod("B", boolean.class, boolean.class, reason, boolean.class);
            show.setAccessible(true); show.invoke(target, true, false, manual.get(null), false);
            return true;
        } catch (Throwable failure) {
            diagnose("show favorites failed: " + failure.getClass().getSimpleName());
            return false;
        } finally { applying = false; }
    }

    private static void hideFavorites() {
        Object target = selectedManager.get();
        deselect();
        hideFavorites(target != null ? target : manager.get());
    }

    private static void hideFavorites(Object target) {
        if (target == null || applying) return;
        applying = true;
        try {
            Method hide = target.getClass().getDeclaredMethod("x", boolean.class, boolean.class);
            hide.setAccessible(true); hide.invoke(target, false, false);
        } catch (Throwable ignored) { /* Native lifecycle also removes its own bar. */ }
        finally { applying = false; }
    }

    private static int primaryCode(View view) throws Exception {
        Object action = call(view, "h");
        return action == null ? 0 : ((Number) field(action, "c")).intValue();
    }
    private static boolean isToggleCode(int code) {
        return code == -40005 || code == -40006 && favoritesSelected;
    }
    private static boolean main() { return Looper.myLooper() == Looper.getMainLooper(); }
    private static Object field(Object receiver, String name) throws Exception {
        if (receiver == null) return null;
        ConcurrentHashMap<String, Field> fields = FIELDS.computeIfAbsent(receiver.getClass(), type -> new ConcurrentHashMap<>());
        Field field = fields.get(name);
        if (field == null) {
            for (Class<?> type = receiver.getClass(); type != null; type = type.getSuperclass()) {
                try { field = type.getDeclaredField(name); field.setAccessible(true); break; }
                catch (NoSuchFieldException ignored) { }
            }
            if (field == null) throw new NoSuchFieldException(name);
            fields.put(name, field);
        }
        return field.get(receiver);
    }
    private static Object call(Object receiver, String name) throws Exception {
        ConcurrentHashMap<String, Method> methods = METHODS.computeIfAbsent(receiver.getClass(), type -> new ConcurrentHashMap<>());
        Method method = methods.get(name);
        if (method == null) {
            for (Class<?> type = receiver.getClass(); type != null; type = type.getSuperclass()) {
                try { method = type.getDeclaredMethod(name); method.setAccessible(true); break; }
                catch (NoSuchMethodException ignored) { }
            }
            if (method == null) throw new NoSuchMethodException(name);
            methods.put(name, method);
        }
        return method.invoke(receiver);
    }
    private static void clearBinding() {
        QuickToolbarBinding previous = binding;
        binding = null;
        View previousButton = button.get();
        if (previousButton != null) previousButton.removeOnAttachStateChangeListener(DETACH);
        button.clear(); header.clear();
        if (previous != null) previous.release();
    }
    public static void reset() {
        if (!main()) return;
        // A new input session must not inherit the previous editor's suggestion state.
        Object target = selectedManager.get();
        deselect(); hideFavorites(target);
        clearBinding(); controller.clear(); manager.clear(); bar.clear();
        candidateOwner.clear(); candidateListNonempty = false;
        clipboardPanel = false;
    }
    public static void clear() {
        reset();
        if (preferences != null) preferences.unregisterOnSharedPreferenceChangeListener(SETTINGS_CHANGED);
        preferences = null;
    }
}
