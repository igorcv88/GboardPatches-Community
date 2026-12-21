package dev.jason.gboardpatches.extension.rambler;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.ByteArrayOutputStream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, manifest = Config.NONE)
public class RamblerCaptureAndCacheTest {
    @SuppressWarnings("unused")
    private static final class FakeAudioCache {
        private volatile ByteArrayOutputStream b = new ByteArrayOutputStream();
        private volatile ByteArrayOutputStream c = new ByteArrayOutputStream();
    }

    @Before
    public void setUp() {
        RamblerCaptureMonitor.resetForTesting();
        RamblerCacheProbe.resetForTesting();
    }

    @Test
    public void perSessionIgnoreSosAndIdleIsolation() {
        assertFalse(RamblerCaptureMonitor.shouldIgnoreSosForCurrentSession());
        assertTrue(RamblerCaptureMonitor.summary().startsWith("capture=idle"));

        RamblerCaptureMonitor.onSessionStart(10L);
        assertFalse(RamblerCaptureMonitor.shouldIgnoreSosForCurrentSession());
        assertNotNull(RamblerCaptureMonitor.actionableSilenceMessage());

        RamblerCaptureMonitor.onLevel(5);
        assertFalse(RamblerCaptureMonitor.shouldIgnoreSosForCurrentSession());
        assertNotNull(RamblerCaptureMonitor.actionableSilenceMessage());

        RamblerCaptureMonitor.onLevel(GboardRamblerAutoStopRuntime.SPEECH_LEVEL + 10);
        assertTrue(RamblerCaptureMonitor.shouldIgnoreSosForCurrentSession());
        assertNull(RamblerCaptureMonitor.actionableSilenceMessage());

        RamblerCaptureMonitor.onSessionEnd();
        assertFalse(RamblerCaptureMonitor.shouldIgnoreSosForCurrentSession());
        assertTrue(RamblerCaptureMonitor.summary().startsWith("capture=idle"));
    }

    @Test
    public void directCacheProbeReadsStreamSizesWithoutCopying() throws Exception {
        FakeAudioCache cache = new FakeAudioCache();
        cache.b.write(new byte[1200]);
        cache.c.write(new byte[4800]);
        RamblerCacheProbe.onAudioCacheReset(cache, true);
        assertEquals(1200, cache.b.size());
        assertEquals(4800, cache.c.size());
    }
}
