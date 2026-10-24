package dev.valkdz.glassify.client.gui;

import dev.valkdz.glassify.client.util.Anim;

/**
 * A one-shot 0..1 progress started by {@link #start()} (content switching, lists appearing). Idle = finished.
 */
public final class Transition {
    private final long durationMs;
    private long startedAt = -1;

    public Transition(long durationMs) {
        this.durationMs = durationMs;
    }

    public void start() {
        startedAt = System.currentTimeMillis();
    }

    /** Eased progress, 1 when idle. */
    public float value() {
        return value(0);
    }

    /** Eased progress for an item that starts {@code delayMs} later (staggered lists). */
    public float value(long delayMs) {
        if (startedAt < 0) {
            return 1;
        }
        return Anim.easeOutCubic((System.currentTimeMillis() - startedAt - Anim.duration(delayMs)) / Anim.duration(durationMs));
    }

    /** Whether nothing is animating any more (also true before the first start). */
    public boolean done(long extraMs) {
        return startedAt < 0 || System.currentTimeMillis() - startedAt > Anim.duration(durationMs + extraMs);
    }
}
