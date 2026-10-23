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
    private final Consumer<GlassTextButton> action;
    private final HoverAnimation hover = new HoverAnimation();
    private boolean selected;

    public GlassTextButton(int x, int y, int width, int height, Component message, Consumer<GlassTextButton> action) {
        super(x, y, width, height, message);
        this.action = action;
    }

    /** A selected button (the current tab) keeps its bubble lit. */
    public void setSelected(boolean selected) {
        this.selected = selected;
    }

    @Override
    public void onPress(InputWithModifiers input) {
        action.accept(this);
    }

    @Override
    protected void extractContents(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        float h = hover.update(isHovered() && active);
        IslandRendering.beginHoverScale(graphics, getX() + width / 2f, getY() + height / 2f, h);
        IslandRendering.glassButton(graphics, getX(), getY(), width, height, selected ? 1 : h, active, alpha);
        int a = Math.round(255 * Math.max(0, Math.min(1, alpha)));
        UiFont.centered(graphics, UiFont.get(), getMessage(), getX() + width / 2, getY() + (height - 8) / 2,
                a << 24 | (active ? 0xFFFFFF : 0x7F7F7F));
        graphics.pose().popMatrix();
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput output) {
        defaultButtonNarrationText(output);
    }
}
