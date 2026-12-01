package dev.valkdz.glassify.client.gui;

import dev.valkdz.glassify.client.util.Anim;
import dev.valkdz.glassify.client.util.UiFont;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;

import java.util.Objects;

/**
 * One line of track info (title, artist, album). When the track changes the old text slides up and fades out while
 * the new one slides in from below; text wider than its room scrolls sideways (a marquee) after a short pause,
 * instead of being cut with "...".
 */
public final class TrackLine {
    private static final float CHANGE_MS = 320;
    private static final float SLIDE = 7;
    /** Pause at the start before scrolling, and between rounds. */
    private static final long MARQUEE_PAUSE_MS = 2200;
    private static final float MARQUEE_SPEED = 24;
    private static final int MARQUEE_GAP = 32;

    private final boolean bold;
    /** Text that fits is centred in its box (scrolling text still starts at the left). */
    private boolean centered;
    private String text;
    private String previous;
    private long changedAt;

    public TrackLine(boolean bold) {
        this.bold = bold;
    }

    public TrackLine centered() {
        centered = true;
        return this;
    }

    /** Draws {@code value} in a {@code width} wide box at x, y (one text line high); null draws nothing new. */
    public void draw(GuiGraphicsExtractor graphics, Font font, String value, int x, int y, int width, int color) {
        long now = System.currentTimeMillis();
        if (!Objects.equals(value, text)) {
            // The first value appears without a slide (opening the player shouldn't animate the text).
            previous = text != null ? text : null;
            text = value;
            changedAt = text != null && previous != null ? now : now - (long) CHANGE_MS;
        }
        if (width <= 4 || (color >>> 24) < 4) {
            return;
        }
        float t = Math.min(1, (now - changedAt) / Anim.duration(CHANGE_MS));
        float eased = Anim.easeOutCubic(t);
        graphics.enableScissor(x, y - 2, x + width, y + font.lineHeight + 1);
        if (previous != null && t < 1) {
            drawText(graphics, font, previous, x, y - SLIDE * eased, width, Anim.withAlpha(color, 1 - eased), 0);
        }
        if (text != null) {
            drawText(graphics, font, text, x, y + SLIDE * (1 - eased), width, Anim.withAlpha(color, eased),
                    t < 1 ? 0 : now - changedAt - (long) CHANGE_MS);
        }
        graphics.disableScissor();
    }

    private void drawText(GuiGraphicsExtractor graphics, Font font, String value, int x, float y, int width, int color,
                          long shownMs) {
        Component line = bold ? UiFont.bold(Component.literal(value)) : Component.literal(value);
        int textWidth = font.width(line);
        float offset = centered && textWidth <= width ? -(width - textWidth) / 2f : 0;
        if (textWidth > width) {
            // Scroll one full loop, pause, repeat; the text is drawn twice so it wraps around seamlessly.
            float loop = textWidth + MARQUEE_GAP;
            long scrollMs = (long) (loop / MARQUEE_SPEED * 1000);
            long phase = shownMs % (MARQUEE_PAUSE_MS + scrollMs);
            offset = phase < MARQUEE_PAUSE_MS ? 0 : (phase - MARQUEE_PAUSE_MS) / 1000f * MARQUEE_SPEED;
        }
        graphics.pose().pushMatrix();
        graphics.pose().translate(x - offset, y);
        graphics.text(font, line, 0, 0, color, false);
        if (textWidth > width && offset > 0) {
            graphics.text(font, line, textWidth + MARQUEE_GAP, 0, color, false);
        }
        graphics.pose().popMatrix();
    }
}
