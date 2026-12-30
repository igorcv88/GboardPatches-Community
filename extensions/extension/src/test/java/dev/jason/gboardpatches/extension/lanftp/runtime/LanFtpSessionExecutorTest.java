package dev.jason.gboardpatches.extension.lanftp.runtime;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;

import org.apache.mina.core.session.DummySession;
import org.apache.mina.core.session.IoEvent;
import org.apache.mina.core.session.IoEventType;
import org.apache.mina.filter.executor.IoEventQueueHandler;
import org.junit.Assert;
import org.junit.Test;

public final class LanFtpSessionExecutorTest {
    private static IoEvent event() {
        return new IoEvent(IoEventType.SESSION_CLOSED, new DummySession(), null) {
            @Override public void fire() { }
        };
    }

    @Test
    public void shutdownDuringASubmissionLeavesNoWorkerBehind() throws Exception {
        CountDownLatch submitting = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        // Holds execute() after its shutdown check and before it adds the worker.
        LanFtpSessionExecutor executor = new LanFtpSessionExecutor(4, 30L,
                new IoEventQueueHandler() {
                    @Override public boolean accept(Object source, IoEvent event) {
                        submitting.countDown();
                        try {
                            release.await(10L, TimeUnit.SECONDS);
                        } catch (InterruptedException interrupted) {
                            Thread.currentThread().interrupt();
                        }
                        return true;
                    }
                    @Override public void offered(Object source, IoEvent event) { }
                    @Override public void polled(Object source, IoEvent event) { }
                });
        Thread submitter = new Thread(() -> executor.execute(event()));
        Thread stopper = new Thread(executor::shutdownNow);
        submitter.setDaemon(true);
        stopper.setDaemon(true);

        submitter.start();
        Assert.assertTrue(submitting.await(5L, TimeUnit.SECONDS));
        stopper.start();
        // Without the lock the shutdown finishes here; with it, it waits for the submission.
        stopper.join(200L);
        release.countDown();
        submitter.join(5_000L);
        stopper.join(5_000L);

        Assert.assertFalse(stopper.isAlive());
        Assert.assertTrue(executor.awaitTermination(5L, TimeUnit.SECONDS));
        Assert.assertEquals(0, executor.getPoolSize());
    }

    @Test
    public void submissionsAfterShutdownAreRejected() throws Exception {
        LanFtpSessionExecutor executor =
                new LanFtpSessionExecutor(4, 30L, new LanFtpControlQueueLimiter(8, 2));
        executor.execute(event());
        executor.shutdownNow();
        Assert.assertTrue(executor.awaitTermination(5L, TimeUnit.SECONDS));
        Assert.assertThrows(RejectedExecutionException.class, () -> executor.execute(event()));
        Assert.assertTrue(executor.isTerminated());
    }
}
