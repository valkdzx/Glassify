package dev.valkdz.glassify;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Shared background threads: one pool for network and image work, one scheduler for timed tasks.
 * The Windows media bridge and the spectrum capture keep their own threads (they need a COM apartment and loop).
 */
public final class Workers {
    /** HTTP requests (Spotify, Yandex, lyrics, covers) and image decoding. */
    public static final ExecutorService IO = Executors.newFixedThreadPool(4, named("Glassify-IO"));
    /** Debounces and retries. */
    public static final ScheduledExecutorService SCHEDULER = Executors.newSingleThreadScheduledExecutor(named("Glassify-Scheduler"));

    private Workers() {
    }

    /** Called when the game closes. */
    public static void shutdown() {
        IO.shutdownNow();
        SCHEDULER.shutdownNow();
    }

    private static ThreadFactory named(String prefix) {
        AtomicInteger counter = new AtomicInteger();
        return runnable -> {
            Thread thread = new Thread(runnable, prefix + "-" + counter.incrementAndGet());
            thread.setDaemon(true);
            return thread;
        };
    }
}
