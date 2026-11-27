package dev.valkdz.glassify.client.gui;

import dev.valkdz.glassify.client.util.Anim;
import dev.valkdz.glassify.client.render.IslandRendering;
import dev.valkdz.glassify.media.MediaService;
import dev.valkdz.glassify.media.MediaState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/**
 * "1:33 ━━━━●──── -2:10" timeline with a draggable knob. While the knob is held only the preview moves;
 * the player seeks once the mouse is released. Feed it mouse events from the owning screen or widget.
 */
public final class Timeline {
    private static final int TRACK_COLOR = 0x40FFFFFF;
    /** Thickness of the bar, and its centre below the row's top. */
    public static final float BAR_THICKNESS = 4;
    public static final float BAR_CENTER = 4;

    private final MediaService service = MediaService.get();
    private final HoverAnimation hover = new HoverAnimation();
    private int barLeft;
    private int barRight;
    private int y;
    private boolean dragging;
    /** Colour of the played part (the island can tint it). */
    private int fillColor = 0xFFFFFFFF;
    private double dragFraction;

    /** Draws the row with its top at {@code y}, spanning {@code x .. x + width}. */
    public void draw(GuiGraphicsExtractor graphics, Font font, MediaState state, int x, int y, int width,
                     int mouseX, int mouseY, float alpha) {
        draw(graphics, font, state, x, y, width, mouseX, mouseY, alpha, true);
    }

    /**
     * As {@link #draw}, optionally without the bar: the island draws it itself, morphing from its compact progress
     * bar (see {@link #barSpan}, {@link #shownFraction} and {@link #hoverAmount}). Input works the same either way.
     */
    public void draw(GuiGraphicsExtractor graphics, Font font, MediaState state, int x, int y, int width,
                     int mouseX, int mouseY, float alpha, boolean withBar) {
        this.y = y;
        if (!state.hasTimeline()) {
            barLeft = barRight = Integer.MIN_VALUE / 2;
            return;
        }
        long duration = state.durationMs();
        long shown = dragging ? (long) (dragFraction * duration) : state.currentProgress();
        String elapsed = formatTime(shown);
        String remaining = "-" + formatTime(Math.max(0, duration - shown));
        // Digits differ in width (Inter has no fixed-width figures here), so the bar is laid out for the widest
        // time this track can show; otherwise it would shift every second.
        int slot = timeSlotWidth(font, duration);
        barLeft = x + slot + 6;
        barRight = x + width - slot - font.width("-") - 6;

        boolean seekable = state.canSeek() && duration > 0;
        float h = hover.update(seekable && (dragging || contains(mouseX, mouseY)));
        float fraction = duration > 0 ? Math.min(1, (float) shown / duration) : 0;
        if (withBar) {
            drawBar(graphics, barLeft, barRight, y + BAR_CENTER, fraction, h, alpha, BAR_THICKNESS, fillColor);
        }

        int textColor = Anim.withAlpha(CoverArt.INSTANCE.secondaryText(), alpha);
        graphics.text(font, elapsed, x, y, textColor, false);
        graphics.text(font, remaining, x + width - font.width(remaining), y, textColor, false);
    }

    /**
     * Track, fill and knob in physical pixels, so the fill moves smoothly instead of in GUI-pixel steps.
     * The knob only exists while hovered (or dragged): it grows in from nothing with {@code hover}.
     */
    static void drawBar(GuiGraphicsExtractor graphics, float left, float right, float centerY, float fraction,
                        float hover, float alpha) {
        drawBar(graphics, left, right, centerY, fraction, hover, alpha, BAR_THICKNESS, 0xFFFFFFFF);
    }

    /** Sets the colour of the played part, for the following draws. */
    public void fillColor(int color) {
        fillColor = color;
    }

    /** The bar with any thickness (in the current pose's units): the island morphs it from its thin compact bar. */
    public static void drawBar(GuiGraphicsExtractor graphics, float left, float right, float centerY, float fraction,
                               float hover, float alpha, float barThickness, int fillColor) {
        float scale = (float) Minecraft.getInstance().getWindow().getGuiScale();
        graphics.pose().pushMatrix();
        graphics.pose().scale(1 / scale, 1 / scale);
        int x0 = Math.round(left * scale);
        int x1 = Math.round(right * scale);
        int thickness = Math.max(1, Math.round(barThickness * scale));
        int top = Math.round(centerY * scale - thickness / 2f);
        int fillEnd = Math.round(x0 + (x1 - x0) * fraction);
        IslandRendering.shape(graphics, IslandRendering.SOLID, x0, top, x1 - x0, thickness, Anim.withAlpha(TRACK_COLOR, alpha));
        IslandRendering.shape(graphics, IslandRendering.SOLID, x0, top, Math.max(thickness, fillEnd - x0), thickness,
                Anim.withAlpha(fillColor, alpha));
        if (hover > 0.01f) {
            int knob = Math.round(11 * scale * hover);
            IslandRendering.shape(graphics, IslandRendering.SOLID, fillEnd - knob / 2, Math.round(centerY * scale) - knob / 2,
                    knob, knob, Anim.withAlpha(0xFFFFFFFF, alpha * Math.min(1, hover * 1.5f)));
        }
        graphics.pose().popMatrix();
    }

    /** Where the bar of a row at {@code x .. x + width} runs: {left, right}, as {@link #draw} lays it out. */
    public static float[] barSpan(Font font, MediaState state, int x, int width) {
        int slot = timeSlotWidth(font, state.durationMs());
        return new float[]{x + slot + 6, x + width - slot - font.width("-") - 6};
    }

    /** The played fraction the bar shows: the knob's preview while dragging. */
    public float shownFraction(MediaState state) {
        long duration = state.durationMs();
        if (duration <= 0) {
            return 0;
        }
        long shown = dragging ? (long) (dragFraction * duration) : state.currentProgress();
        return Math.clamp((float) shown / duration, 0, 1);
    }

    /** How far the knob has grown in (0..1), from the last {@link #draw}. */
    public float hoverAmount() {
        return hover.value();
    }

    public boolean contains(double mouseX, double mouseY) {
        return mouseX >= barLeft - 4 && mouseX < barRight + 4 && mouseY >= y - 4 && mouseY < y + 12;
    }

    /** @return true when the press started a drag on the bar. */
    public boolean mousePressed(double mouseX, double mouseY) {
        MediaState state = service.state();
        if (state == null || !state.canSeek() || state.durationMs() <= 0 || !contains(mouseX, mouseY)) {
            return false;
        }
        dragging = true;
        dragFraction = fractionAt(mouseX);
        return true;
    }

    public boolean mouseDragged(double mouseX) {
        if (!dragging) {
            return false;
        }
        dragFraction = fractionAt(mouseX);
        return true;
    }

    /** Ends a drag and seeks to where the knob was let go. */
    public boolean isDragging() {
        return dragging;
    }

    public boolean mouseReleased() {
        if (!dragging) {
            return false;
        }
        dragging = false;
        MediaState state = service.state();
        if (state != null && state.durationMs() > 0) {
            service.seek((long) (dragFraction * state.durationMs()));
        }
        return true;
    }

    private double fractionAt(double mouseX) {
        return Math.clamp((mouseX - barLeft) / Math.max(1, barRight - barLeft), 0.0, 1.0);
    }

    /** Width of the longest time for this duration, every digit taken as the widest one. */
    private static int timeSlotWidth(Font font, long durationMs) {
        String widest = "0";
        for (char digit = '1'; digit <= '9'; digit++) {
            if (font.width(String.valueOf(digit)) > font.width(widest)) {
                widest = String.valueOf(digit);
            }
        }
        return font.width(formatTime(durationMs).replaceAll("[0-9]", widest));
    }

    public static String formatTime(long ms) {
        long seconds = Math.max(0, ms) / 1000;
        return seconds >= 3600
                ? String.format("%d:%02d:%02d", seconds / 3600, seconds / 60 % 60, seconds % 60)
                : String.format("%d:%02d", seconds / 60, seconds % 60);
    }

}
