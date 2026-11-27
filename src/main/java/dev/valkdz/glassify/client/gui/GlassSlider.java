package dev.valkdz.glassify.client.gui;

import dev.valkdz.glassify.client.util.UiFont;
import dev.valkdz.glassify.client.util.Anim;
import dev.valkdz.glassify.client.render.IslandRendering;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

import java.util.function.DoubleConsumer;
import java.util.function.DoubleFunction;

/**
 * macOS style slider: a thin rounded track with a round white knob. The widget's bounds are exactly the track
 * (vanilla maps the mouse over the whole widget), so the optional icon / label is drawn to the left of it and
 * the value to the right; leave room for them when placing the slider. Values are 0..1.
 */
public class GlassSlider extends AbstractSliderButton {
    /** Space the icon needs left of the track. */
    public static final int ICON_SPACE = 18;
    /** Space the value text needs right of the track. */
    public static final int VALUE_SPACE = 32;
    /** Vanilla keeps the value 4 px inside each end of the widget. */
    private static final int INSET = 4;

    private final Icon icon;
    private final Component label;
    private final DoubleFunction<String> format;
    private final DoubleConsumer onChange;
    private final HoverAnimation hover = new HoverAnimation();
    private boolean dragging;
    private int labelSpace;
    /** When set, the track is a gradient of these colours (a colour picker) instead of a white fill. */
    private java.util.function.DoubleToIntFunction trackColors;

    public GlassSlider(int x, int y, int width, int height, Icon icon, Component label, double value,
                       DoubleFunction<String> format, DoubleConsumer onChange) {
        super(x, y, width, height, label == null ? Component.empty() : label, value);
        this.icon = icon;
        this.label = label;
        this.format = format;
        this.onChange = onChange;
        updateMessage();
    }

    /** Where the label starts, as an offset to the left of the track. */
    public GlassSlider labelSpace(int space) {
        this.labelSpace = space;
        return this;
    }

    /** Draws the track as a gradient of {@code colorAt(0..1)}; the knob shows the picked colour. */
    public GlassSlider trackColors(java.util.function.DoubleToIntFunction colorAt) {
        this.trackColors = colorAt;
        return this;
    }

    public boolean isDragging() {
        return dragging;
    }

    /** Sets the value from outside (e.g. the player changed the volume) without firing the callback. */
    public void sync(double newValue) {
        value = Math.clamp(newValue, 0.0, 1.0);
        updateMessage();
    }

    @Override
    protected void updateMessage() {
        String text = format.apply(value);
        setMessage(label == null ? Component.literal(text) : label.copy().append(": " + text));
    }

    @Override
    protected void applyValue() {
        onChange.accept(value);
    }

    @Override
    public void onClick(MouseButtonEvent event, boolean doubleClick) {
        dragging = true;
        super.onClick(event, doubleClick);
    }

    @Override
    public void onRelease(MouseButtonEvent event) {
        dragging = false;
        super.onRelease(event);
    }

    @Override
    public void extractWidgetRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        Font font = UiFont.get();
        float a = Math.max(0, Math.min(1, alpha));
        int textColor = Anim.withAlpha(active ? 0xFFFFFFFF : 0xFF7F7F7F, a);
        int centerY = getY() + height / 2;

        if (icon != null) {
            icon.draw(graphics, getX() - ICON_SPACE + INSET, centerY - 6, 12, Anim.withAlpha(active ? 0xFFE6E6E6 : 0xFF7F7F7F, a));
        } else if (label != null) {
            graphics.text(font, label, getX() - labelSpace + INSET, centerY - 4, textColor, false);
        }

        // Drawn in physical pixels so the fill and knob follow the mouse smoothly, not in GUI-pixel steps.
        float scale = (float) Minecraft.getInstance().getWindow().getGuiScale();
        int trackLeft = Math.round((getX() + INSET) * scale);
        int trackWidth = Math.round((width - 2 * INSET) * scale);
        int thickness = Math.round(4 * scale);
        int top = Math.round(centerY * scale - thickness / 2f);
        int knobX = trackLeft + (int) Math.round(value * trackWidth);
        float h = hover.update(isHovered() || dragging);
        graphics.pose().pushMatrix();
        graphics.pose().scale(1 / scale, 1 / scale);
        if (trackColors != null) {
            // A thicker gradient track with round ends, dimmed while inactive.
            float dim = active ? a : a * 0.35f;
            int gradient = Math.round(6 * scale);
            int gradientTop = Math.round(centerY * scale - gradient / 2f);
            IslandRendering.shape(graphics, IslandRendering.SOLID, trackLeft - gradient / 2, gradientTop, gradient, gradient,
                    Anim.withAlpha(0xFF000000 | trackColors.applyAsInt(0), dim));
            IslandRendering.shape(graphics, IslandRendering.SOLID, trackLeft + trackWidth - gradient / 2, gradientTop, gradient,
                    gradient, Anim.withAlpha(0xFF000000 | trackColors.applyAsInt(1), dim));
            int stepPx = Math.max(1, Math.round(scale));
            for (int px = 0; px < trackWidth; px += stepPx) {
                int color = 0xFF000000 | trackColors.applyAsInt((px + stepPx / 2.0) / trackWidth);
                graphics.fill(trackLeft + px, gradientTop, Math.min(trackLeft + trackWidth, trackLeft + px + stepPx),
                        gradientTop + gradient, Anim.withAlpha(color, dim));
            }
        } else {
            IslandRendering.shape(graphics, IslandRendering.SOLID, trackLeft, top, trackWidth, thickness, Anim.withAlpha(0x40FFFFFF, a));
            IslandRendering.shape(graphics, IslandRendering.SOLID, trackLeft, top, Math.max(thickness, knobX - trackLeft), thickness,
                    Anim.withAlpha(active ? 0xFFFFFFFF : 0xFF7F7F7F, a));
        }
        if (active) {
            int knob = Math.round((10 + 2 * h) * scale);
            IslandRendering.shape(graphics, IslandRendering.SOLID, knobX - knob / 2, Math.round(centerY * scale) - knob / 2,
                    knob, knob, Anim.withAlpha(0xFFF4F4F6, a));
            if (trackColors != null) {
                int inner = Math.round((6 + 2 * h) * scale);
                IslandRendering.shape(graphics, IslandRendering.SOLID, knobX - inner / 2, Math.round(centerY * scale) - inner / 2,
                        inner, inner, Anim.withAlpha(0xFF000000 | trackColors.applyAsInt(value), a));
            }
        }
        graphics.pose().popMatrix();

        graphics.text(font, format.apply(value), getX() + width + 6, centerY - 4, textColor, false);
    }

}
