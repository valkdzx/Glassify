package dev.valkdz.glassify.client.gui;

import dev.valkdz.glassify.client.util.Anim;

public final class HoverAnimation {
    private static final float SPEED = 16;

    private float value;
    private long lastFrame;

    public float update(boolean hovered) {
        long now = System.nanoTime();
        float dt = lastFrame == 0 ? 0 : Math.min(0.1f, (now - lastFrame) / 1e9f);
        lastFrame = now;
        float target = hovered ? 1 : 0;
        value = Anim.approach(value, target, dt, SPEED);
        if (Math.abs(target - value) < 0.002f) {
            value = target;
        }
        return value;
    }

    public float value() {
        return value;
    }
}
