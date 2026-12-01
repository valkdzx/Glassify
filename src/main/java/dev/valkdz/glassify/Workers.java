package dev.valkdz.glassify;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicInteger;

public final class Workers {
    public static final ExecutorService IO = Executors.newFixedThreadPool(4, named("Glassify-IO"));
    public static final ScheduledExecutorService SCHEDULER = Executors.newSingleThreadScheduledExecutor(named("Glassify-Scheduler"));

    private Workers() {
    }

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
