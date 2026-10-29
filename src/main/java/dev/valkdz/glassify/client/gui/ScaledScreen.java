package dev.valkdz.glassify.client.gui;

import dev.valkdz.glassify.config.GlassifyConfig;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/**
 * A Glassify screen drawn at its own size (the interface size setting) without touching the game's GUI scale:
 * the screen lays out in a smaller or larger virtual space, is drawn scaled by {@link #size()}, and mouse input is
 * mapped back into that space. Subclasses override the {@code scaled*} methods instead of the Screen ones.
 */
public abstract class ScaledScreen extends Screen {
    /** The size the current layout was made for; a changed setting applies on the next {@link #init()}. */
    private float size = 1;

    protected ScaledScreen(Component title) {
        super(title);
    }

    /** Whether the size setting changed since the layout was made (call {@link #rebuildWidgets()} then). */
    protected boolean sizeChanged() {
        return size != size();
    }

    /** How much bigger than normal the Glassify screens are drawn. */
    public static float size() {
        return Math.clamp(GlassifyConfig.get().guiSize, 0.5f, 2f);
    }

    @Override
    protected final void init() {
        size = size();
        width = Math.max(1, Math.round(minecraft.getWindow().getGuiScaledWidth() / size));
        height = Math.max(1, Math.round(minecraft.getWindow().getGuiScaledHeight() / size));
        scaledInit();
    }

    /** {@link Screen#init()} in the screen's own space ({@code width} and {@code height} are already scaled). */
    protected abstract void scaledInit();

    @Override
    public final void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        graphics.pose().pushMatrix();
        graphics.pose().scale(size, size);
        scaledBackground(graphics, Math.round(mouseX / size), Math.round(mouseY / size), partialTick);
        graphics.pose().popMatrix();
    }

    protected void scaledBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        super.extractBackground(graphics, mouseX, mouseY, partialTick);
    }

    @Override
    public final void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        graphics.pose().pushMatrix();
        graphics.pose().scale(size, size);
        scaledRender(graphics, Math.round(mouseX / size), Math.round(mouseY / size), partialTick);
        graphics.pose().popMatrix();
    }

    protected void scaledRender(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        super.extractRenderState(graphics, mouseX, mouseY, partialTick);
    }

    private MouseButtonEvent scaled(MouseButtonEvent event) {
        return new MouseButtonEvent(event.x() / size, event.y() / size, event.buttonInfo());
    }

    @Override
    public final boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        return scaledMouseClicked(scaled(event), doubleClick);
    }

    protected boolean scaledMouseClicked(MouseButtonEvent event, boolean doubleClick) {
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public final boolean mouseReleased(MouseButtonEvent event) {
        return scaledMouseReleased(scaled(event));
    }

    protected boolean scaledMouseReleased(MouseButtonEvent event) {
        return super.mouseReleased(event);
    }

    @Override
    public final boolean mouseDragged(MouseButtonEvent event, double dragX, double dragY) {
        return scaledMouseDragged(scaled(event), dragX / size, dragY / size);
    }

    protected boolean scaledMouseDragged(MouseButtonEvent event, double dragX, double dragY) {
        return super.mouseDragged(event, dragX, dragY);
    }

    @Override
    public final boolean mouseScrolled(double mouseX, double mouseY, double horizontal, double vertical) {
        return scaledMouseScrolled(mouseX / size, mouseY / size, horizontal, vertical);
    }

    protected boolean scaledMouseScrolled(double mouseX, double mouseY, double horizontal, double vertical) {
        return super.mouseScrolled(mouseX, mouseY, horizontal, vertical);
    }

    @Override
    public final void mouseMoved(double mouseX, double mouseY) {
        super.mouseMoved(mouseX / size, mouseY / size);
    }
}
