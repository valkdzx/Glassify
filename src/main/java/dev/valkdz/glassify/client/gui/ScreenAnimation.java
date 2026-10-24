package dev.valkdz.glassify.client.gui;

import dev.valkdz.glassify.client.util.Anim;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.events.GuiEventListener;

import java.util.List;

/**
 * The open / close animation shared by Glassify's screens: open with a small springy zoom and a fade in,
 * close with a quick shrink and fade out, then run the close action.
 */
public final class ScreenAnimation {
    private static final long OPEN_MS = 420;
    private static final long CLOSE_MS = 160;

    private long openedAt = System.currentTimeMillis();
    private long closingAt = -1;
    private Runnable onClosed;
    private float alpha;
    private float scale = 1;

    /** Call from Screen.added(). */
    public void start() {
        openedAt = System.currentTimeMillis();
        closingAt = -1;
        onClosed = null;
    }

    /** Starts the close animation; {@code action} runs once it has finished. Repeated calls are ignored. */
    public void close(Runnable action) {
        if (closingAt < 0) {
            closingAt = System.currentTimeMillis();
            onClosed = action;
        }
    }

    /** Advances the animation, fades the widgets with it and runs the close action when done. Call once per frame. */
    public void update(List<? extends GuiEventListener> children) {
        long now = System.currentTimeMillis();
        if (closingAt >= 0) {
            float t = Math.min(1, (now - closingAt) / Anim.duration(CLOSE_MS));
            float eased = t * t * t;
            scale = 1 - 0.06f * eased;
            alpha = 1 - eased;
            if (t >= 1 && onClosed != null) {
                Runnable action = onClosed;
                onClosed = null;
                action.run();
            }
        } else {
            float t = Math.min(1, (now - openedAt) / Anim.duration(OPEN_MS));
            scale = 0.88f + 0.12f * Anim.easeOutBack(t);
            alpha = Anim.easeOutCubic(t * 1.6f);
        }
        for (GuiEventListener child : children) {
            if (child instanceof AbstractWidget widget) {
                widget.setAlpha(alpha);
            }
        }
    }

    public float alpha() {
        return alpha;
    }

    /** Scales what's drawn until {@link #end} around the given centre. */
    public void begin(GuiGraphicsExtractor graphics, float centerX, float centerY) {
        graphics.pose().pushMatrix();
        graphics.pose().translate(centerX, centerY);
        graphics.pose().scale(scale, scale);
        graphics.pose().translate(-centerX, -centerY);
    }

    public void end(GuiGraphicsExtractor graphics) {
        graphics.pose().popMatrix();
    }
}
