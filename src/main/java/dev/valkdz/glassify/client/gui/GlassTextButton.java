package dev.valkdz.glassify.client.gui;

import dev.valkdz.glassify.client.util.UiFont;
import dev.valkdz.glassify.client.render.IslandRendering;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.input.InputWithModifiers;
import net.minecraft.network.chat.Component;

import java.util.function.Consumer;

public class GlassTextButton extends AbstractButton {
    private static final int ICON_SIZE = 10;
    private static final int ICON_GAP = 4;
    private static final float MAX_ZOOM = 0.1f;
    private static final float MAX_GROW_PX = 4;

    private final Consumer<GlassTextButton> action;
    private final HoverAnimation hover = new HoverAnimation();
    private final PressAnimation press = new PressAnimation(false);
    private boolean selected;
    private boolean fixedSize;
    private Icon icon;

    public GlassTextButton(int x, int y, int width, int height, Component message, Consumer<GlassTextButton> action) {
        super(x, y, width, height, message);
        this.action = action;
    }

    public GlassTextButton icon(Icon icon) {
        this.icon = icon;
        return this;
    }

    public GlassTextButton fixedSize() {
        this.fixedSize = true;
        return this;
    }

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
        float zoom = fixedSize ? 0 : Math.min(MAX_ZOOM, 2 * MAX_GROW_PX / Math.max(1, width));
        float dip = (1 - press.scale()) / MAX_ZOOM;
        IslandRendering.beginScale(graphics, getX() + width / 2f, getY() + height / 2f, (1 + zoom * h) * (1 - zoom * dip));
        IslandRendering.glassButton(graphics, getX(), getY(), width, height, selected ? 1 : h, active, alpha);
        int a = Math.round(255 * Math.max(0, Math.min(1, alpha)));
        int color = a << 24 | (active ? 0xFFFFFF : 0x7F7F7F);
        int textY = getY() + (height - 8) / 2;
        int room = width - 8 - (icon != null ? ICON_SIZE + ICON_GAP : 0);
        int fullWidth = UiFont.get().width(getMessage());
        float shrink = fullWidth > room ? Math.max(0.6f, room / (float) fullWidth) : 1;
        int textWidth = Math.round(fullWidth * shrink);
        int textCenter;
        if (icon == null) {
            textCenter = getX() + width / 2;
        } else {
            int left = getX() + (width - ICON_SIZE - ICON_GAP - textWidth) / 2;
            icon.draw(graphics, left, getY() + (height - ICON_SIZE) / 2, ICON_SIZE, color);
            textCenter = left + ICON_SIZE + ICON_GAP + textWidth / 2;
        }
        if (shrink < 1) {
            graphics.pose().pushMatrix();
            graphics.pose().translate(textCenter, getY() + height / 2f);
            graphics.pose().scale(shrink, shrink);
            UiFont.centered(graphics, UiFont.get(), getMessage(), 0, -4, color);
            graphics.pose().popMatrix();
        } else {
            UiFont.centered(graphics, UiFont.get(), getMessage(), textCenter, textY, color);
        }
        graphics.pose().popMatrix();
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput output) {
        defaultButtonNarrationText(output);
    }
}
