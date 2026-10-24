package dev.valkdz.glassify.client.gui;

import dev.valkdz.glassify.client.util.UiFont;
import dev.valkdz.glassify.client.render.IslandRendering;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.input.InputWithModifiers;
import net.minecraft.network.chat.Component;

import java.util.function.Consumer;

/** Text button on a rounded glass bubble, matching {@link IconButton}. */
public class GlassTextButton extends AbstractButton {
    private static final int ICON_SIZE = 10;
    private static final int ICON_GAP = 4;

    private final Consumer<GlassTextButton> action;
    private final HoverAnimation hover = new HoverAnimation();
    private final PressAnimation press = new PressAnimation(false);
    private boolean selected;
    private Icon icon;

    public GlassTextButton(int x, int y, int width, int height, Component message, Consumer<GlassTextButton> action) {
        super(x, y, width, height, message);
        this.action = action;
    }

    /** Draws an icon before the text (tabs). */
    public GlassTextButton icon(Icon icon) {
        this.icon = icon;
        return this;
    }

    /** A selected button (the current tab) keeps its bubble lit. */
    public void setSelected(boolean selected) {
        this.selected = selected;
    }

    @Override
    public void onPress(InputWithModifiers input) {
        press.press();
        action.accept(this);
    }

    @Override
    protected void extractContents(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        float h = hover.update(isHovered() && active);
        IslandRendering.beginScale(graphics, getX() + width / 2f, getY() + height / 2f, (1 + 0.1f * h) * press.scale());
        IslandRendering.glassButton(graphics, getX(), getY(), width, height, selected ? 1 : h, active, alpha);
        int a = Math.round(255 * Math.max(0, Math.min(1, alpha)));
        int color = a << 24 | (active ? 0xFFFFFF : 0x7F7F7F);
        int textY = getY() + (height - 8) / 2;
        if (icon == null) {
            UiFont.centered(graphics, UiFont.get(), getMessage(), getX() + width / 2, textY, color);
        } else {
            // Icon and text centred together.
            int textWidth = UiFont.get().width(getMessage());
            int left = getX() + (width - ICON_SIZE - ICON_GAP - textWidth) / 2;
            icon.draw(graphics, left, getY() + (height - ICON_SIZE) / 2, ICON_SIZE, color);
            UiFont.centered(graphics, UiFont.get(), getMessage(), left + ICON_SIZE + ICON_GAP + textWidth / 2, textY, color);
        }
        graphics.pose().popMatrix();
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput output) {
        defaultButtonNarrationText(output);
    }
}
