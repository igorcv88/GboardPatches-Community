package dev.jason.gboardpatches.extension.lanftp.runtime;

import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReadWriteLock;
import java.util.concurrent.locks.ReentrantReadWriteLock;

import org.apache.mina.filter.executor.IoEventQueueHandler;
import org.apache.mina.filter.executor.OrderedThreadPoolExecutor;

/**
 * MINA's execute() checks for shutdown first and adds its worker last. A shutdown in between
 * hands exit signals only to the workers it can see, so the late worker stays alive until its
 * keep-alive runs out and the engine cannot stop in time. Here a shutdown waits for submissions
 * already in progress; later ones are rejected by MINA as usual. Submissions do not block each
 * other.
 */
final class LanFtpSessionExecutor extends OrderedThreadPoolExecutor {
    private final ReadWriteLock lifecycle = new ReentrantReadWriteLock();

    LanFtpSessionExecutor(int maxThreads, long keepAliveSeconds, IoEventQueueHandler queue) {
        super(0, Math.max(1, maxThreads), keepAliveSeconds, TimeUnit.SECONDS, queue);
    }

    @Override public void execute(Runnable task) {
        lifecycle.readLock().lock();
        try {
            super.execute(task);
        } finally {
            lifecycle.readLock().unlock();
        }
    }

    /** shutdownNow() also starts here; its wait for the workers runs without the lock. */
    @Override public void shutdown() {
        lifecycle.writeLock().lock();
        try {
            super.shutdown();
        } finally {
            lifecycle.writeLock().unlock();
        }
    }
}
