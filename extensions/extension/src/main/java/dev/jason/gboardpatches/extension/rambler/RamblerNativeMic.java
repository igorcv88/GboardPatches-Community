package dev.jason.gboardpatches.extension.rambler;

import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.View;

import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.util.function.BooleanSupplier;

/**
 * Opens the native Rambler toolbar and presses its microphone, so one tap is enough.
 *
 * <p>18.8.3: {@code mtq.m()} only switches to the RAMBLER input mode, which shows the toolbar idle.
 * Its microphone key ends in {@code fiu.C()}, which starts recording, or stops one in progress.</p>
 */
final class RamblerNativeMic {
    private static final long POLL_MS = 50L;
    /** Past this the toolbar is not going to report itself; the extension state is enough. */
    static final long TOOLBAR_WAIT_MS = 700L;
    static final long GIVE_UP_MS = 2000L;

    private static volatile WeakReference<Object> extension = new WeakReference<>(null);
    private static volatile WeakReference<View> toolbar = new WeakReference<>(null);

    private RamblerNativeMic() {
    }

    /** The {@code Lfiu;} instance, seen on every activation. */
    static void onExtension(Object fiu) {
        if (fiu != null && extension.get() != fiu) extension = new WeakReference<>(fiu);
    }

    static void onToolbarPlaced(View view) {
        if (toolbar.get() != view) toolbar = new WeakReference<>(view);
    }

    /** Never falls back to regular voice typing. */
    static void start(ClassLoader loader, BooleanSupplier stillWanted)
            throws ReflectiveOperationException {
        Class<?> selector = Class.forName("ndi", false, loader);
        Class<?> modes = Class.forName("mtq", false, loader);
        if (!Boolean.TRUE.equals(selector.getDeclaredMethod("c").invoke(null))) {
            throw new IllegalStateException("Rambler unavailable");
        }
        // The mode can still be on from the interrupted dictation, with the toolbar idle.
        if (!isRamblerMode(modes)) modes.getDeclaredMethod("m").invoke(null);
        pressWhenReady(() -> isRamblerMode(modes), RamblerNativeMic::isToolbarShown, stillWanted);
    }

    static void pressWhenReady(BooleanSupplier modeOn, BooleanSupplier toolbarShown,
            BooleanSupplier stillWanted) {
        Handler handler = new Handler(Looper.getMainLooper());
        long begin = SystemClock.uptimeMillis();
        handler.post(new Runnable() {
            @Override public void run() {
                try {
                    if (!stillWanted.getAsBoolean()) return;
                    long waited = SystemClock.uptimeMillis() - begin;
                    if (modeOn.getAsBoolean()
                            && (toolbarShown.getAsBoolean() || waited >= TOOLBAR_WAIT_MS)
                            && press(extension.get())) {
                        RamblerEditorSession.log("native mic pressed waitedMs=" + waited);
                        return;
                    }
                    if (waited < GIVE_UP_MS) handler.postDelayed(this, POLL_MS);
                    else RamblerEditorSession.log("native mic not ready");
                } catch (Throwable failure) {
                    RamblerEditorSession.log("native mic failed " + failure.getClass().getSimpleName());
                }
            }
        });
    }

    /** False while the extension is not ready. Leaves a recording in progress alone. */
    private static boolean press(Object fiu) throws ReflectiveOperationException {
        if (fiu == null || !Boolean.TRUE.equals(fiu.getClass().getMethod("ai").invoke(fiu))) {
            return false;
        }
        Field field = fiu.getClass().getDeclaredField("g");
        field.setAccessible(true);
        Object session = field.get(fiu);
        if (session == null) return false;
        if (Boolean.TRUE.equals(session.getClass().getMethod("e").invoke(session))) return true;
        return Boolean.TRUE.equals(fiu.getClass().getMethod("C").invoke(fiu));
    }

    private static boolean isRamblerMode(Class<?> modes) {
        try {
            return Boolean.TRUE.equals(modes.getDeclaredMethod("u").invoke(null));
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static boolean isToolbarShown() {
        View view = toolbar.get();
        return view != null && view.isShown() && view.getWidth() > 0;
    }
}
