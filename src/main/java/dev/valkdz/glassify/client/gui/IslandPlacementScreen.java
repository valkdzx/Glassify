package dev.valkdz.glassify.client.gui;

import com.mojang.blaze3d.platform.InputConstants;
import dev.valkdz.glassify.client.hud.DynamicIsland;
import dev.valkdz.glassify.client.render.IslandRendering;
import dev.valkdz.glassify.client.util.UiFont;
import dev.valkdz.glassify.config.GlassifyConfig;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/** Screen for freely positioning the island with magnetic edge, center, and corner snap points. */
public final class IslandPlacementScreen extends ScaledScreen {
    private static final float COMPACT_WIDTH = 44;
    private static final float COMPACT_WIDTH_NO_COVER = 30;
    private static final float COMPACT_HEIGHT = 18;
    private static final float SNAP_DISTANCE = 14;

    private final Screen parent;
    private final GlassifyConfig config = GlassifyConfig.get();
    private float previewScale;
    private float islandWidth;
    private float islandHeight;
    private float x;
    private float y;
    private float grabX;
    private float grabY;
    private boolean dragging;
    private int snapColumn = -1;
    private int snapRow = -1;

    public IslandPlacementScreen(Screen parent) {
        super(Component.translatable("glassify.placement.title"));
        this.parent = parent;
    }

    @Override
    protected void scaledInit() {
        previewScale = DynamicIsland.scale() / size();
        islandWidth = (config.islandCover ? COMPACT_WIDTH : COMPACT_WIDTH_NO_COVER) * previewScale;
        islandHeight = COMPACT_HEIGHT * previewScale;
        x = marginX() + Math.clamp(config.islandFreeX, 0, 1) * maxX();
        y = marginY() + Math.clamp(config.islandFreeY, 0, 1) * maxY();

        int buttonWidth = 100;
        int buttonY = height - 34;
        addRenderableWidget(new GlassTextButton(width / 2 - buttonWidth - 6, buttonY, buttonWidth, 20,
                Component.translatable("gui.cancel"), button -> onClose()));
        addRenderableWidget(new GlassTextButton(width / 2 + 6, buttonY, buttonWidth, 20,
                Component.translatable("gui.done"), button -> saveAndClose()));
    }

    private float maxX() {
        return Math.max(0, width - islandWidth - 2 * marginX());
    }

    private float maxY() {
        return Math.max(0, height - islandHeight - 2 * marginY());
    }

    private float marginX() {
        return Math.min(config.islandOffset / size(), Math.max(0, (width - islandWidth) / 2f));
    }

    private float marginY() {
        return Math.min(config.islandOffset / size(), Math.max(0, (height - islandHeight) / 2f));
    }

    @Override
    protected void scaledBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        super.scaledBackground(graphics, mouseX, mouseY, partialTick);
        graphics.fill(0, 0, width, height, 0x77000000);
        Font font = UiFont.get();
        graphics.centeredText(font, Component.translatable("glassify.placement.title"), width / 2, 26, 0xFFFFFFFF);
        graphics.centeredText(font, Component.translatable("glassify.placement.hint"), width / 2, 42, 0xFFD0D0D0);
        drawSnapPoints(graphics);
        drawPreview(graphics);
    }

    private void drawSnapPoints(GuiGraphicsExtractor graphics) {
        float[] columns = {marginX(), marginX() + maxX() / 2f, marginX() + maxX()};
        float[] rows = {marginY(), marginY() + maxY() / 2f, marginY() + maxY()};
        for (int row = 0; row < rows.length; row++) {
            for (int column = 0; column < columns.length; column++) {
                float targetX = columns[column];
                float targetY = rows[row];
                if (dragging && row == snapRow && column == snapColumn) {
                    graphics.fill(Math.round(targetX + islandWidth / 2f), 0,
                            Math.round(targetX + islandWidth / 2f) + 1, height, 0x55FFFFFF);
                    graphics.fill(0, Math.round(targetY + islandHeight / 2f), width,
                            Math.round(targetY + islandHeight / 2f) + 1, 0x55FFFFFF);
                }
                float size = row == snapRow && column == snapColumn ? 8 : 5;
                IslandRendering.glassButton(graphics,
                        Math.round(targetX + islandWidth / 2f - size / 2f),
                        Math.round(targetY + islandHeight / 2f - size / 2f),
                        Math.round(size), Math.round(size), 1, true, dragging && row == snapRow && column == snapColumn ? 1 : 0.55f);
            }
        }
    }

    private void drawPreview(GuiGraphicsExtractor graphics) {
        IslandRendering.glassGui(graphics, IslandRendering.Glass.ISLAND, x, y, islandWidth, islandHeight,
                islandHeight / 2f, 1);

        float centerY = y + islandHeight / 2f;
        if (config.islandCover) {
            graphics.fill(Math.round(x + 4 * previewScale), Math.round(y + 3 * previewScale),
                    Math.round(x + 16 * previewScale), Math.round(y + 15 * previewScale), 0xFFE5E5E5);
        }
        float barsWidth = 5 * 2 + 4;
        float barsX = x + islandWidth - 6 * previewScale - barsWidth * previewScale;
        for (int i = 0; i < 5; i++) {
            float barHeight = (4 + (i % 3) * 2) * previewScale;
            int left = Math.round(barsX + i * 3 * previewScale);
            int top = Math.round(centerY - barHeight / 2f);
            graphics.fill(left, top, left + Math.max(1, Math.round(2 * previewScale)),
                    top + Math.max(1, Math.round(barHeight)), 0xFFFFFFFF);
        }
    }

    @Override
    protected void scaledRender(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        super.scaledRender(graphics, mouseX, mouseY, partialTick);
    }

    @Override
    protected boolean scaledMouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (super.scaledMouseClicked(event, doubleClick)) {
            return true;
        }
        if (event.button() == InputConstants.MOUSE_BUTTON_LEFT && event.x() >= x && event.x() <= x + islandWidth
                && event.y() >= y && event.y() <= y + islandHeight) {
            dragging = true;
            grabX = (float) event.x() - x;
            grabY = (float) event.y() - y;
            updatePosition((float) event.x() - grabX, (float) event.y() - grabY);
            return true;
        }
        return false;
    }

    @Override
    protected boolean scaledMouseDragged(MouseButtonEvent event, double dragX, double dragY) {
        if (!dragging) {
            return super.scaledMouseDragged(event, dragX, dragY);
        }
        updatePosition((float) event.x() - grabX, (float) event.y() - grabY);
        return true;
    }

    private void updatePosition(float nextX, float nextY) {
        x = Math.clamp(nextX, marginX(), marginX() + maxX());
        y = Math.clamp(nextY, marginY(), marginY() + maxY());
        float nearest = SNAP_DISTANCE / size();
        float bestDistance = nearest;
        snapColumn = -1;
        snapRow = -1;
        float[] columns = {marginX(), marginX() + maxX() / 2f, marginX() + maxX()};
        float[] rows = {marginY(), marginY() + maxY() / 2f, marginY() + maxY()};
        for (int row = 0; row < rows.length; row++) {
            for (int column = 0; column < columns.length; column++) {
                float dx = x - columns[column];
                float dy = y - rows[row];
                float distance = (float) Math.sqrt(dx * dx + dy * dy);
                if (distance < bestDistance) {
                    bestDistance = distance;
                    snapColumn = column;
                    snapRow = row;
                }
            }
        }
        if (snapColumn >= 0) {
            x = columns[snapColumn];
            y = rows[snapRow];
        }
    }

    @Override
    protected boolean scaledMouseReleased(MouseButtonEvent event) {
        if (dragging) {
            dragging = false;
            return true;
        }
        return super.scaledMouseReleased(event);
    }

    private void saveAndClose() {
        config.islandFreePlace = true;
        config.islandFreeX = maxX() == 0 ? 0.5f : (x - marginX()) / maxX();
        config.islandFreeY = maxY() == 0 ? 0.5f : (y - marginY()) / maxY();
        config.save();
        minecraft.gui.setScreen(parent);
    }

    @Override
    public void onClose() {
        minecraft.gui.setScreen(parent);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
