package dev.valkdz.spotglass.client.gui;

import dev.valkdz.spotglass.client.render.IslandRendering;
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
        Font font = Minecraft.getInstance().font;
        float a = Math.max(0, Math.min(1, alpha));
        int textColor = fade(active ? 0xFFFFFFFF : 0xFF7F7F7F, a);
        int centerY = getY() + height / 2;

        if (icon != null) {
            icon.draw(graphics, getX() - ICON_SPACE + INSET, centerY - 6, 12, fade(active ? 0xFFE6E6E6 : 0xFF7F7F7F, a));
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
        IslandRendering.shape(graphics, IslandRendering.SOLID, trackLeft, top, trackWidth, thickness, fade(0x40FFFFFF, a));
        IslandRendering.shape(graphics, IslandRendering.SOLID, trackLeft, top, Math.max(thickness, knobX - trackLeft), thickness,
                fade(active ? 0xFFFFFFFF : 0xFF7F7F7F, a));
        if (active) {
            int knob = Math.round((10 + 2 * h) * scale);
            IslandRendering.shape(graphics, IslandRendering.SOLID, knobX - knob / 2, Math.round(centerY * scale) - knob / 2,
                    knob, knob, fade(0xFFF4F4F6, a));
        }
        graphics.pose().popMatrix();

        graphics.text(font, format.apply(value), getX() + width + 6, centerY - 4, textColor, false);
    }

    private static int fade(int argb, float alpha) {
        return Math.round((argb >>> 24) * alpha) << 24 | argb & 0xFFFFFF;
    }
}
