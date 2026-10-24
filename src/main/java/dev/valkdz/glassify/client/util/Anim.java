package dev.valkdz.glassify.client.util;

import dev.valkdz.glassify.config.GlassifyConfig;

/** Small animation and color helpers shared by the HUD and screens. */
public final class Anim {
    private Anim() {
    }

    /** The animation speed from the settings (1 = normal, 2 = twice as fast). */
    public static float speed() {
        return Math.max(0.25f, Math.min(3, GlassifyConfig.get().animationSpeed));
    }

    /** A duration scaled by the animation speed. */
    public static float duration(float ms) {
        return ms / speed();
    }

    /** Frame-rate independent exponential approach of {@code current} towards {@code target}. */
    public static float approach(float current, float target, float dt, float speed) {
        return current + (target - current) * (1 - (float) Math.exp(-speed * speed() * dt));
    }

    public static float lerp(float from, float to, float t) {
        return from + (to - from) * t;
    }

    public static float clamp01(float value) {
        return Math.max(0, Math.min(1, value));
    }

    /** Ease out with a small overshoot (iOS-like spring). */
    public static float easeOutBack(float t) {
        return easeOutBack(t, 1.4f);
    }

    public static float easeOutBack(float t, float overshoot) {
        float x = t - 1;
        return 1 + (overshoot + 1) * x * x * x + overshoot * x * x;
    }

    public static float easeOutCubic(float t) {
        float x = 1 - clamp01(t);
        return 1 - x * x * x;
    }

    /** Multiplies the alpha of an ARGB color by {@code alpha} (0..1). */
    public static int withAlpha(int argb, float alpha) {
        return Math.round((argb >>> 24) * clamp01(alpha)) << 24 | argb & 0xFFFFFF;
    }
}
