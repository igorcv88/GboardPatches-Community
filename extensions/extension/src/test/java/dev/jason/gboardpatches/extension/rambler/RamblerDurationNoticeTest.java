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
        // No Community override configured: native 300 s, nothing to arm.
        RamblerDurationNotice.onSessionStart(1);
        Assert.assertEquals(0, poster.posts);
    }

    @Test
    public void endCancelsPending() {
        RamblerDurationNotice.onSessionEnd();
        Assert.assertNull(poster.action);
    }
}
