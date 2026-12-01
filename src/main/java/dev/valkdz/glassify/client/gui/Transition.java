package dev.valkdz.glassify.client.gui;

import dev.valkdz.glassify.client.util.Anim;

public final class Transition {
    private final long durationMs;
    private long startedAt = -1;

    public Transition(long durationMs) {
        this.durationMs = durationMs;
    }

    public void start() {
        startedAt = System.currentTimeMillis();
    }

    public float value() {
        return value(0);
    }

    public float value(long delayMs) {
        if (startedAt < 0) {
            return 1;
        }
        return Anim.easeOutCubic((System.currentTimeMillis() - startedAt - Anim.duration(delayMs)) / Anim.duration(durationMs));
    }

    public boolean done(long extraMs) {
        return startedAt < 0 || System.currentTimeMillis() - startedAt > Anim.duration(durationMs + extraMs);
    }
}
