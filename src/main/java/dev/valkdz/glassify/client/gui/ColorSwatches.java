package dev.valkdz.glassify.client.gui;

import dev.valkdz.glassify.client.render.IslandRendering;
import dev.valkdz.glassify.client.util.Anim;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

import java.util.function.IntConsumer;
import java.util.function.IntSupplier;

/**
 * A row of round colour presets: hovering one grows it, the picked one wears a white ring that glides between them.
 */
public final class ColorSwatches extends AbstractWidget {
    private static final int SWATCH = 14;

    private final int[] colors;
    private final IntSupplier selected;
    private final IntConsumer onPick;
    private final HoverAnimation[] hovers;
    private float ring = Float.NaN;
    private long frame;

    public ColorSwatches(int x, int y, int width, int[] colors, IntSupplier selected, IntConsumer onPick) {
        super(x, y, width, SWATCH + 4, Component.empty());
        this.colors = colors;
        this.selected = selected;
        this.onPick = onPick;
        hovers = new HoverAnimation[colors.length];
        for (int i = 0; i < colors.length; i++) {
            hovers[i] = new HoverAnimation();
        }
    }

    private float step() {
        return colors.length > 1 ? (width - SWATCH - 4) / (float) (colors.length - 1) : 0;
    }

    private int indexAt(double mouseX) {
        float step = step();
        for (int i = 0; i < colors.length; i++) {
            float cx = getX() + 2 + SWATCH / 2f + i * step;
            if (Math.abs(mouseX - cx) <= SWATCH / 2f + 1) {
                return i;
            }
        }
        return -1;
    }

    /** The preset matching the current colour, or -1. */
    private int selectedIndex() {
        int color = selected.getAsInt() & 0xFFFFFF;
        for (int i = 0; i < colors.length; i++) {
            if ((colors[i] & 0xFFFFFF) == color) {
                return i;
            }
        }
        return -1;
    }

    @Override
    public void onClick(MouseButtonEvent event, boolean doubleClick) {
        int index = indexAt(event.x());
        if (index >= 0) {
            onPick.accept(colors[index] & 0xFFFFFF);
        }
    }

    @Override
    public void extractWidgetRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        float a = Math.max(0, Math.min(1, alpha));
        float scale = (float) Minecraft.getInstance().getWindow().getGuiScale();
        long now = System.nanoTime();
        float dt = frame == 0 ? 0 : Math.min(0.1f, (now - frame) / 1e9f);
        frame = now;
        float step = step();
        int hovered = isHovered() ? indexAt(mouseX) : -1;
        int picked = selectedIndex();
        float centerY = getY() + height / 2f;
        graphics.pose().pushMatrix();
        graphics.pose().scale(1 / scale, 1 / scale);
        if (picked >= 0) {
            ring = Float.isNaN(ring) ? picked : Anim.approach(ring, picked, dt, 16);
            float cx = getX() + 2 + SWATCH / 2f + ring * step;
            int size = Math.round((SWATCH + 4) * scale);
            IslandRendering.shape(graphics, IslandRendering.SOLID, Math.round(cx * scale) - size / 2,
                    Math.round(centerY * scale) - size / 2, size, size, Anim.withAlpha(0xFFFFFFFF, a));
        }
        for (int i = 0; i < colors.length; i++) {
            float h = hovers[i].update(i == hovered);
            float cx = getX() + 2 + SWATCH / 2f + i * step;
            int size = Math.round((SWATCH - (i == picked ? 3 : 0) + 2 * h) * scale);
            IslandRendering.shape(graphics, IslandRendering.SOLID, Math.round(cx * scale) - size / 2,
                    Math.round(centerY * scale) - size / 2, size, size, Anim.withAlpha(0xFF000000 | colors[i], a));
        }
        graphics.pose().popMatrix();
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput output) {
        defaultButtonNarrationText(output);
    }
}
