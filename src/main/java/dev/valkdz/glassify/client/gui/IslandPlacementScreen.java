package dev.valkdz.glassify.client.gui;

import com.mojang.blaze3d.platform.InputConstants;
import dev.valkdz.glassify.client.hud.DynamicIsland;
import dev.valkdz.glassify.client.render.IslandRendering;
import dev.valkdz.glassify.client.util.Anim;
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
    /** The part of the compact island with the cover and bars; the progress strip (when on) sits below it. */
    private static final float CONTENT_HEIGHT = 18;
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
    private final ScreenAnimation animation = new ScreenAnimation();
    /** Where the preview is drawn: it glides after the dragged position, so snapping eases in instead of jumping. */
    private float shownX = Float.NaN;
    private float shownY;
    /** Size of each snap point (3 x 3), growing for the one the island snaps to. */
    private final float[] snapSizes = new float[9];
    private long frame;
    private float lastDt;
    /** The drop preview glides to its edge when the nearest edge changes. */
    private float dropX = Float.NaN;
    private float dropY;

    public IslandPlacementScreen(Screen parent) {
        super(Component.translatable("glassify.placement.title"));
        this.parent = parent;
    }

    @Override
    public void added() {
        super.added();
        animation.start();
    }

    @Override
    protected void scaledInit() {
        previewScale = DynamicIsland.scale() / size();
        islandWidth = (config.islandCover ? COMPACT_WIDTH : COMPACT_WIDTH_NO_COVER) * previewScale;
        islandHeight = DynamicIsland.compactHeightPreview() * previewScale;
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
        animation.update(children());
        float alpha = animation.alpha();
        long now = System.nanoTime();
        float dt = frame == 0 ? 0 : Math.min(0.1f, (now - frame) / 1e9f);
        frame = now;
        lastDt = dt;
        if (Float.isNaN(shownX)) {
            shownX = x;
            shownY = y;
        }
        shownX = Anim.approach(shownX, x, dt, 24);
        shownY = Anim.approach(shownY, y, dt, 24);
        graphics.fill(0, 0, width, height, Anim.withAlpha(0x77000000, alpha));
        Font font = UiFont.get();
        // The hint drops in from above.
        int drop = Math.round((1 - alpha) * -6);
        graphics.centeredText(font, Component.translatable("glassify.placement.title"), width / 2, 26 + drop,
                Anim.withAlpha(0xFFFFFFFF, alpha));
        graphics.centeredText(font, Component.translatable("glassify.placement.hint"), width / 2, 42 + drop,
                Anim.withAlpha(0xFFD0D0D0, alpha));
        drawSnapPoints(graphics, alpha, dt);
        animation.begin(graphics, shownX + islandWidth / 2f, shownY + islandHeight / 2f);
        drawPreview(graphics, alpha);
        animation.end(graphics);
    }

    private void drawSnapPoints(GuiGraphicsExtractor graphics, float alpha, float dt) {
        float[] columns = {marginX(), marginX() + maxX() / 2f, marginX() + maxX()};
        float[] rows = {marginY(), marginY() + maxY() / 2f, marginY() + maxY()};
        for (int row = 0; row < rows.length; row++) {
            for (int column = 0; column < columns.length; column++) {
                float targetX = columns[column];
                float targetY = rows[row];
                boolean snapped = row == snapRow && column == snapColumn;
                int index = row * 3 + column;
                if (snapSizes[index] == 0) {
                    snapSizes[index] = 5;
                }
                snapSizes[index] = Anim.approach(snapSizes[index], snapped ? 9 : 5, dt, 18);
                // The guide lines fade with how far the point has grown.
                float grown = Math.max(0, Math.min(1, (snapSizes[index] - 5) / 4));
                if (dragging && grown > 0.02f) {
                    int line = Anim.withAlpha(0x55FFFFFF, alpha * grown);
                    graphics.fill(Math.round(targetX + islandWidth / 2f), 0,
                            Math.round(targetX + islandWidth / 2f) + 1, height, line);
                    graphics.fill(0, Math.round(targetY + islandHeight / 2f), width,
                            Math.round(targetY + islandHeight / 2f) + 1, line);
                }
                float size = snapSizes[index];
                IslandRendering.glassButton(graphics,
                        Math.round(targetX + islandWidth / 2f - size / 2f),
                        Math.round(targetY + islandHeight / 2f - size / 2f),
                        Math.round(size), Math.round(size), 1, true, alpha * (0.55f + 0.45f * grown));
            }
        }
    }

    private void drawPreview(GuiGraphicsExtractor graphics, float alpha) {
        float x = shownX;
        float y = shownY;
        // As a drop it sticks to the nearest edge while dragged, like it will in game.
        int drop = IslandRendering.DROP_NONE;
        if (config.islandDrop) {
            drop = DynamicIsland.dropSideAt(maxX() == 0 ? 0.5f : (x - marginX()) / maxX(),
                    maxY() == 0 ? 0.5f : (y - marginY()) / maxY());
            switch (drop) {
                case IslandRendering.DROP_TOP -> y = 0;
                case IslandRendering.DROP_BOTTOM -> y = height - islandHeight;
                case IslandRendering.DROP_LEFT -> x = 0;
                case IslandRendering.DROP_RIGHT -> x = width - islandWidth;
                default -> {
                }
            }
        }
        if (drop == IslandRendering.DROP_NONE || Float.isNaN(dropX)) {
            dropX = x;
            dropY = y;
        } else {
            dropX = Anim.approach(dropX, x, lastDt, 20);
            dropY = Anim.approach(dropY, y, lastDt, 20);
        }
        x = dropX;
        y = dropY;
        IslandRendering.glassGui(graphics, IslandRendering.Glass.ISLAND, x, y, islandWidth, islandHeight,
                islandHeight / 2f, alpha, drop);
        int accent = DynamicIsland.equalizerColor();

        float centerY = y + CONTENT_HEIGHT / 2f * previewScale;
        if (islandHeight > CONTENT_HEIGHT * previewScale + 0.5f) {
            // The progress bar, a third played: laid out exactly like the island's own.
            float[] bar = DynamicIsland.compactProgressBar(islandWidth / previewScale, config.islandCover);
            int left = Math.round(x + bar[0] * previewScale);
            int right = Math.round(x + bar[1] * previewScale);
            int thickness = Math.max(1, Math.round(bar[3] * previewScale));
            int top = Math.round(y + bar[2] * previewScale - thickness / 2f);
            IslandRendering.shape(graphics, IslandRendering.SOLID, left, top, right - left, thickness,
                    Anim.withAlpha(0x40FFFFFF, alpha));
            IslandRendering.shape(graphics, IslandRendering.SOLID, left, top, Math.max(thickness, (right - left) / 3),
                    thickness, Anim.withAlpha(DynamicIsland.progressColor(accent), alpha));
        }
        if (config.islandCover) {
            graphics.fill(Math.round(x + 4 * previewScale), Math.round(y + 3 * previewScale),
                    Math.round(x + 16 * previewScale), Math.round(y + 15 * previewScale), Anim.withAlpha(0xFFE5E5E5, alpha));
        }
        float barsWidth = 5 * 2 + 4;
        float barsX = x + islandWidth - 6 * previewScale - barsWidth * previewScale;
        for (int i = 0; i < 5; i++) {
            float barHeight = (4 + (i % 3) * 2) * previewScale;
            int left = Math.round(barsX + i * 3 * previewScale);
            int top = Math.round(centerY - barHeight / 2f);
            graphics.fill(left, top, left + Math.max(1, Math.round(2 * previewScale)),
                    top + Math.max(1, Math.round(barHeight)), Anim.withAlpha(accent, alpha));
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
        animation.close(() -> minecraft.gui.setScreen(parent));
    }

    @Override
    public void onClose() {
        animation.close(() -> minecraft.gui.setScreen(parent));
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
