package dev.jason.gboardpatches.extension.rambler;

import static org.junit.Assert.assertEquals;

import android.os.Looper;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;

import java.util.concurrent.TimeUnit;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, manifest = Config.NONE)
public final class RamblerNativeMicTest {
    /** Same member names as {@code Lfjh;} in 18.8.3. */
    public static final class Session {
        boolean recording;
        public boolean e() { return recording; }
    }

    /** Same member names as {@code Lfiu;} in 18.8.3; C() toggles, like stock. */
    public static final class Extension {
        Session g = new Session();
        boolean active = true;
        int presses;
        public boolean ai() { return active; }
        public boolean C() {
            presses++;
            g.recording = !g.recording;
            return true;
        }
    }

    private final Extension extension = new Extension();
    private boolean mode = true;
    private boolean shown = true;
    private boolean wanted = true;

    @Before public void setUp() {
        RamblerNativeMic.onExtension(extension);
    }

    private void start() {
        RamblerNativeMic.pressWhenReady(() -> mode, () -> shown, () -> wanted);
        advance(0);
    }

    private static void advance(long ms) {
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(ms, TimeUnit.MILLISECONDS);
    }

    @Test public void pressesOnceAsSoonAsTheToolbarIsShown() {
        shown = false;
        start();
        advance(200);
        assertEquals(0, extension.presses);
        shown = true;
        advance(100);
        assertEquals(1, extension.presses);
        advance(5000);
        assertEquals(1, extension.presses);
    }

    @Test public void neverStopsARecordingInProgress() {
        extension.g.recording = true;
        start();
        advance(5000);
        assertEquals(0, extension.presses);
    }

    @Test public void waitsForTheExtensionAndThenGivesUp() {
        extension.active = false;
        start();
        advance(5000);
        extension.active = true;
        advance(5000);
        assertEquals(0, extension.presses);
    }

    @Test public void unreportedToolbarOnlyDelaysThePress() {
        shown = false;
        start();
        advance(RamblerNativeMic.TOOLBAR_WAIT_MS + 100);
        assertEquals(1, extension.presses);
    }

    @Test public void leavingTheFieldCancelsThePress() {
        shown = false;
        start();
        wanted = false;
        advance(100);
        shown = true;
        wanted = true;
        advance(5000);
        assertEquals(0, extension.presses);
    }
}
