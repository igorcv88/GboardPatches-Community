package dev.jason.gboardpatches.extension.rambler;

import org.junit.After;
import org.junit.Assert;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, manifest = Config.NONE)
public final class RamblerDurationNoticeTest {
    private static final class FakePoster implements RamblerDurationNotice.Poster {
        Runnable action;
        long delay = -1;
        int posts;
        int cancels;

        @Override
        public void postDelayed(Runnable a, long delayMs) {
            action = a;
            delay = delayMs;
            posts++;
        }

        @Override
        public void cancel(Runnable a) {
            if (a == action) action = null;
            cancels++;
        }
    }

    private FakePoster poster;

    @Before
    public void setUp() {
        RamblerDurationNotice.resetForTesting();
        poster = new FakePoster();
        RamblerDurationNotice.setPosterForTesting(poster);
    }

    @After
    public void tearDown() {
        dev.jason.gboardpatches.extension.flagsettings.GboardFlagRuntimeContext.resetForTesting();
        RamblerDurationNotice.resetForTesting();
    }

    @Test
    public void appliesOnlyAboveSixHundredSeconds() {
        Assert.assertFalse(RamblerDurationNotice.appliesTo(0));
        Assert.assertFalse(RamblerDurationNotice.appliesTo(300));
        Assert.assertFalse(RamblerDurationNotice.appliesTo(600));
        Assert.assertTrue(RamblerDurationNotice.appliesTo(601));
        Assert.assertTrue(RamblerDurationNotice.appliesTo(15 * 60));
        Assert.assertEquals(600_000L, RamblerDurationNotice.NOTICE_MS);
    }

    @Test
    public void nativeDefaultNeverSchedules() {
        RamblerDurationNotice.setMaxSecondsForTesting(() -> 0L);   // native default 300 s
        RamblerDurationNotice.onSessionStart(1);
        RamblerDurationNotice.setMaxSecondsForTesting(() -> 600L);
        RamblerDurationNotice.onSessionStart(2);
        Assert.assertEquals(0, poster.posts);
    }

    @Test
    public void fifteenMinutesArmsOnceAndFiresOncePerGeneration() {
        RamblerDurationNotice.setMaxSecondsForTesting(() -> 900L);
        RamblerDurationNotice.onSessionStart(5);
        Assert.assertEquals(1, poster.posts);
        Assert.assertEquals(600_000L, poster.delay);
        RamblerDurationNotice.onSessionEnd();
        Assert.assertNull(poster.action);          // stop/abort/error cancels it
        RamblerDurationNotice.onSessionStart(5);   // same generation restarted (retry)
        Assert.assertEquals(2, poster.posts);
        poster.action.run();                        // fires: shown for generation 5
        RamblerDurationNotice.onSessionStart(5);
        Assert.assertEquals(2, poster.posts);       // never a second notice for generation 5
    }

    @Test
    public void endCancelsPending() {
        RamblerDurationNotice.onSessionEnd();
        Assert.assertNull(poster.action);
    }
}
