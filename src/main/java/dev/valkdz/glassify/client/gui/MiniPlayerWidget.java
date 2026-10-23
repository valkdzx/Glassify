package dev.valkdz.glassify.client.gui;

import dev.valkdz.glassify.client.render.IslandRendering;
import dev.valkdz.glassify.media.MediaService;
import dev.valkdz.glassify.media.MediaState;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

/**
 * Compact player for the pause menu, as wide as the menu buttons: cover, title and artist with
 * previous / play / next on the right, and a draggable timeline below.
 * Clicking the cover or the text opens the full player. Invisible while nothing is playing.
 */
public class MiniPlayerWidget extends AbstractWidget {
    /** Same width as the vanilla pause menu buttons. */
    public static final int WIDTH = 204;
    public static final int HEIGHT = 52;
    private static final int PADDING = 7;
    private static final int COVER = 24;
    private static final int BUTTON_SIZE = 18;
    private static final int BUTTON_SPACING = 19;

    private final MediaService service = MediaService.get();
    private final Timeline timeline = new Timeline();
    private final IconSwap playIcon = new IconSwap(Icon.PLAY);
    private final HoverAnimation[] hovers = {new HoverAnimation(), new HoverAnimation(), new HoverAnimation()};

    public MiniPlayerWidget(int x, int y) {
        super(x, y, WIDTH, HEIGHT, Component.translatable("glassify.screen.title"));
    }

    @Override
    protected void extractWidgetRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        MediaState state = service.state();
        active = state != null;
        if (state == null) {
            return;
        }
        Font font = Minecraft.getInstance().font;
        int x = getX();
        int y = getY();
        IslandRendering.glassGui(graphics, IslandRendering.Glass.PANEL, x, y, width, height, 14, 1);

        int coverX = x + PADDING;
        int coverY = y + PADDING;
        Identifier cover = CoverArt.INSTANCE.get(service.thumbnail());
        if (cover != null) {
            IslandRendering.roundedTexture(graphics, cover, coverX, coverY, COVER, 0xFFFFFFFF);
        } else {
            IslandRendering.shape(graphics, IslandRendering.SOLID, coverX, coverY, COVER, COVER, 0xFF2A2A2E);
        }

        int textX = coverX + COVER + 7;
        int textWidth = buttonX(0) - 6 - textX;
        String title = state.title() != null ? state.title() : Component.translatable("glassify.unknown_title").getString();
        graphics.text(font, ellipsize(font, title, textWidth, true), textX, coverY + 2, 0xFFFFFFFF, false);
        if (state.artist() != null) {
            graphics.text(font, ellipsize(font, state.artist(), textWidth, false), textX, coverY + 14, CoverArt.INSTANCE.secondaryText(), false);
        }

        timeline.draw(graphics, font, state, x + PADDING, y + 37, width - 2 * PADDING, mouseX, mouseY, 1);

        playIcon.set(state.playing() ? Icon.PAUSE : Icon.PLAY);
        int[] iconSizes = {11, 13, 11};
        for (int i = 0; i < 3; i++) {
            int bx = buttonX(i);
            int by = buttonY();
            float hover = hovers[i].update(overButton(i, mouseX, mouseY));
            IslandRendering.hoverBubble(graphics, bx, by, BUTTON_SIZE, BUTTON_SIZE, hover, 1);
            int size = iconSizes[i];
            int ix = bx + (BUTTON_SIZE - size) / 2;
            int iy = by + (BUTTON_SIZE - size) / 2;
            IslandRendering.beginHoverScale(graphics, bx + BUTTON_SIZE / 2f, by + BUTTON_SIZE / 2f, hover);
            if (i == 1) {
                playIcon.draw(graphics, ix, iy, size, 0xFFFFFFFF);
            } else {
                (i == 0 ? Icon.PREVIOUS : Icon.NEXT).draw(graphics, ix, iy, size, 0xFFFFFFFF);
            }
            graphics.pose().popMatrix();
        }
    }

    @Override
    public void onClick(MouseButtonEvent event, boolean doubleClick) {
        if (timeline.mousePressed(event.x(), event.y())) {
            return;
        }
        Runnable[] actions = {service::previous, service::togglePlay, service::next};
        for (int i = 0; i < 3; i++) {
            if (overButton(i, event.x(), event.y())) {
                actions[i].run();
                return;
            }
        }
        if (event.y() < getY() + PADDING + COVER + 2 && event.x() < buttonX(0)) {
            Minecraft.getInstance().gui.setScreen(new PlayerScreen());
        }
    }

    @Override
    protected void onDrag(MouseButtonEvent event, double dragX, double dragY) {
        timeline.mouseDragged(event.x());
    }

    @Override
    public void onRelease(MouseButtonEvent event) {
        timeline.mouseReleased();
    }

    /** The three buttons sit at the right end of the top row. */
    private int buttonX(int index) {
        return getX() + width - PADDING - BUTTON_SIZE - (2 - index) * BUTTON_SPACING;
    }

    private int buttonY() {
        return getY() + PADDING + (COVER - BUTTON_SIZE) / 2;
    }

    private boolean overButton(int index, double mouseX, double mouseY) {
        int bx = buttonX(index);
        int by = buttonY();
        return mouseX >= bx && mouseX < bx + BUTTON_SIZE && mouseY >= by && mouseY < by + BUTTON_SIZE;
    }

    private static Component ellipsize(Font font, String text, int maxWidth, boolean bold) {
        Component full = bold ? Component.literal(text).withStyle(ChatFormatting.BOLD) : Component.literal(text);
        if (font.width(full) <= maxWidth) {
            return full;
        }
        String cut = text;
        while (!cut.isEmpty()) {
            Component candidate = Component.literal(cut.stripTrailing() + "...");
            if (bold) {
                candidate = candidate.copy().withStyle(ChatFormatting.BOLD);
            }
            if (font.width(candidate) <= maxWidth) {
                return candidate;
            }
            cut = cut.substring(0, cut.length() - 1);
        }
        return Component.literal("...");
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput output) {
        defaultButtonNarrationText(output);
    }
}
