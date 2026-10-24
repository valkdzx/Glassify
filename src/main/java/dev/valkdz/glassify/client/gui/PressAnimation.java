package dev.valkdz.glassify.client.gui;

import dev.valkdz.glassify.client.util.Anim;

/**
 * Click feedback for buttons: a quick dip that springs back (macOS buttons), or a bounce up for toggles such as
 * the heart. {@link #scale()} is 1 when idle.
 */
public final class PressAnimation {
    private static final float DIP_MS = 240;
    private static final float POP_MS = 360;

    private final boolean pop;
    private long pressedAt = -1;

    public PressAnimation(boolean pop) {
        this.pop = pop;
    }

    public void press() {
        pressedAt = System.currentTimeMillis();
    }

    public float scale() {
        if (pressedAt < 0) {
            return 1;
        }
        float t = (System.currentTimeMillis() - pressedAt) / Anim.duration(pop ? POP_MS : DIP_MS);
        if (t >= 1) {
            pressedAt = -1;
            return 1;
        }
        // Down to 0.9 and back for a press; up to 1.3 with a little settle for a pop.
        return pop ? 1 + 0.3f * (float) (Math.sin(Math.PI * t) * Math.exp(-1.5 * t))
                : 1 - 0.1f * (float) Math.sin(Math.PI * Math.pow(t, 0.7));
    }
}
