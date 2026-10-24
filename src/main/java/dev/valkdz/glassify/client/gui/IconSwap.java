package dev.valkdz.glassify.client.gui;

import dev.valkdz.glassify.client.util.Anim;

import net.minecraft.client.gui.GuiGraphicsExtractor;

/**
 * Draws an icon and animates changes: the old icon shrinks and fades out while the new one pops in
 * (used for play / pause).
 */
public final class IconSwap {
    private static final float DURATION_MS = 200;

    private Icon current;
    private Icon previous;
    private long changedAt;

    public IconSwap(Icon icon) {
        this.current = icon;
    }

    public Icon icon() {
        return current;
    }

    public void set(Icon icon) {
        if (icon != current) {
            previous = current;
            current = icon;
            changedAt = System.currentTimeMillis();
        }
    }

    /** Draws into a {@code size} square at (x, y) with the given ARGB color. */
    public void draw(GuiGraphicsExtractor graphics, int x, int y, int size, int color) {
        float t = previous == null ? 1 : Math.min(1, (System.currentTimeMillis() - changedAt) / Anim.duration(DURATION_MS));
        if (t >= 1) {
            previous = null;
            current.draw(graphics, x, y, size, color);
            return;
        }
        drawScaled(graphics, previous, x, y, size, 1 - 0.45f * t, color, 1 - t);
        float pop = 1 + 2.2f * (float) Math.pow(t - 1, 3) + 1.2f * (float) Math.pow(t - 1, 2);
        drawScaled(graphics, current, x, y, size, 0.55f + 0.45f * pop, color, t);
    }

    private static void drawScaled(GuiGraphicsExtractor graphics, Icon icon, int x, int y, int size, float scale,
                                   int color, float alpha) {
        int a = Math.round((color >>> 24) * Math.max(0, Math.min(1, alpha)));
        if (a == 0) {
            return;
        }
        graphics.pose().pushMatrix();
        graphics.pose().translate(x + size / 2f, y + size / 2f);
        graphics.pose().scale(scale, scale);
        icon.draw(graphics, -size / 2, -size / 2, size, a << 24 | color & 0xFFFFFF);
        graphics.pose().popMatrix();
    }
}
