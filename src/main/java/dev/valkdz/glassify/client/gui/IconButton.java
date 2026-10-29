package dev.valkdz.glassify.client.gui;

import dev.valkdz.glassify.client.render.IslandRendering;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.input.InputWithModifiers;
import net.minecraft.network.chat.Component;

public class IconButton extends AbstractButton {
    private static final int COLOR_NORMAL = 0xFFFFFFFF;
    private static final int COLOR_HIGHLIGHT = 0xFF1DB954;
    /** Translucent white, so disabled icons stay visible on light glass. */
    private static final int COLOR_INACTIVE = 0x66FFFFFF;

    private final Runnable action;
    private final IconSwap icon;
    private boolean highlighted;
    private final HoverAnimation hover = new HoverAnimation();
    private PressAnimation press = new PressAnimation(false);

    public IconButton(int x, int y, int size, Icon icon, Component narration, Runnable action) {
        super(x, y, size, size, narration);
        this.icon = new IconSwap(icon);
        this.action = action;
    }

    /** Changing the icon (play <-> pause) animates the swap. */
    public void setIcon(Icon icon) {
        this.icon.set(icon);
    }

    /** Bounce up instead of dipping when pressed (the heart). */
    public IconButton popOnPress() {
        press = new PressAnimation(true);
        return this;
    }

    public void setHighlighted(boolean highlighted) {
        this.highlighted = highlighted;
    }

    @Override
    public void onPress(InputWithModifiers input) {
        press.press();
        action.run();
    }

    @Override
    protected void extractContents(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        float h = hover.update(isHovered() && active);
        IslandRendering.beginScale(graphics, getX() + width / 2f, getY() + height / 2f, (1 + 0.1f * h) * press.scale());
        IslandRendering.glassButton(graphics, getX(), getY(), width, height, h, active, alpha);
        int base = !active ? COLOR_INACTIVE : highlighted ? COLOR_HIGHLIGHT : COLOR_NORMAL;
        // Follow the widget alpha so the icons fade with their screen.
        int color = Math.round((base >>> 24) * Math.max(0, Math.min(1, alpha))) << 24 | base & 0xFFFFFF;
        int size = Math.round(Math.min(width, height) * 0.6f);
        icon.draw(graphics, getX() + (width - size) / 2, getY() + (height - size) / 2, size, color);
        graphics.pose().popMatrix();
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput output) {
        defaultButtonNarrationText(output);
    }
}
