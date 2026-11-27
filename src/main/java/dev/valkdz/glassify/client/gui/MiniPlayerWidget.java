package dev.valkdz.glassify.client.gui;

import dev.valkdz.glassify.client.util.UiFont;
import dev.valkdz.glassify.client.util.GuiText;
import dev.valkdz.glassify.client.util.Anim;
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
    /**
     * Compact version for small windows, with everything still there in one row: cover, "title · artist" over a
     * seekable timeline with its times, and previous / play / next.
     */
    public static final int COMPACT_HEIGHT = 38;
    private static final int PADDING = 7;
    private static final int COVER = 24;
    /** The timeline row sits under the cover row. */
    private static final int TIMELINE_TOP = PADDING + COVER + 6;
    private static final int BUTTON_SIZE = 18;
    private static final int BUTTON_SPACING = 19;

    private static final long ENTRANCE_MS = 380;
    private static final long ENTRANCE_DELAY_MS = 60;

    private final MediaService service = MediaService.get();
    /** The pause menu re-creates the widget whenever it opens, so this is when the menu appeared. */
    private final long createdAt = System.currentTimeMillis();
    private final Timeline timeline = new Timeline();
    private final IconSwap playIcon = new IconSwap(Icon.PLAY);
    private final HoverAnimation[] hovers = {new HoverAnimation(), new HoverAnimation(), new HoverAnimation()};
    private final boolean compact;

    public MiniPlayerWidget(int x, int y) {
        this(x, y, false);
    }

    public MiniPlayerWidget(int x, int y, boolean compact) {
        super(x, y, WIDTH, compact ? COMPACT_HEIGHT : HEIGHT, Component.translatable("glassify.screen.title"));
        this.compact = compact;
    }

    @Override
    protected void extractWidgetRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        MediaState state = service.state();
        active = state != null;
        if (state == null) {
            return;
        }
        Font font = UiFont.get();
        int x = getX();
        int y = getY();
        // Floats up and fades in with the pause menu.
        float shown = Anim.easeOutCubic((System.currentTimeMillis() - createdAt - ENTRANCE_DELAY_MS) / (float) ENTRANCE_MS);
        int white = Anim.withAlpha(0xFFFFFFFF, shown);
        graphics.pose().pushMatrix();
        graphics.pose().translate(0, (1 - shown) * 10);
        IslandRendering.glassGui(graphics, IslandRendering.Glass.PANEL, x, y, width, height, 14, shown);

        int coverX = x + PADDING;
        int coverY = y + PADDING;
        if (!CoverArt.INSTANCE.drawRounded(graphics, service.thumbnail(), coverX, coverY, COVER, white)) {
            IslandRendering.shape(graphics, IslandRendering.SOLID, coverX, coverY, COVER, COVER, Anim.withAlpha(0xFF2A2A2E, shown));
        }

        int textX = coverX + COVER + 7;
        int textWidth = buttonX(0) - 6 - textX;
        String title = state.title() != null ? state.title() : Component.translatable("glassify.unknown_title").getString();
        if (compact) {
            // One line of text, the timeline (with its times, seekable) right under it.
            Component titleText = GuiText.fit(font, title, textWidth, true);
            int titleWidth = font.width(titleText);
            graphics.text(font, titleText, textX, coverY + 1, white, false);
            if (state.artist() != null && titleWidth + 20 < textWidth) {
                graphics.text(font, GuiText.fit(font, " · " + state.artist(), textWidth - titleWidth, false),
                        textX + titleWidth, coverY + 1, Anim.withAlpha(CoverArt.INSTANCE.secondaryText(), shown), false);
            }
            timeline.draw(graphics, font, state, textX, coverY + 14, textWidth, mouseX, mouseY, shown);
        } else {
            graphics.text(font, GuiText.fit(font, title, textWidth, true), textX, coverY + 2, white, false);
            if (state.artist() != null) {
                graphics.text(font, GuiText.fit(font, state.artist(), textWidth, false), textX, coverY + 14,
                        Anim.withAlpha(CoverArt.INSTANCE.secondaryText(), shown), false);
            }
            timeline.draw(graphics, font, state, x + PADDING, y + TIMELINE_TOP, width - 2 * PADDING, mouseX, mouseY, shown);
        }

        playIcon.set(state.playing() ? Icon.PAUSE : Icon.PLAY);
        int[] iconSizes = {11, 13, 11};
        for (int i = 0; i < 3; i++) {
            int bx = buttonX(i);
            int by = buttonY();
            float hover = hovers[i].update(overButton(i, mouseX, mouseY));
            IslandRendering.hoverBubble(graphics, bx, by, BUTTON_SIZE, BUTTON_SIZE, hover, shown);
            int size = iconSizes[i];
            int ix = bx + (BUTTON_SIZE - size) / 2;
            int iy = by + (BUTTON_SIZE - size) / 2;
            IslandRendering.beginHoverScale(graphics, bx + BUTTON_SIZE / 2f, by + BUTTON_SIZE / 2f, hover);
            if (i == 1) {
                playIcon.draw(graphics, ix, iy, size, white);
            } else {
                (i == 0 ? Icon.PREVIOUS : Icon.NEXT).draw(graphics, ix, iy, size, white);
            }
            graphics.pose().popMatrix();
        }
        graphics.pose().popMatrix();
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
        // The cover and the text open the full player (compact: the cover and the title line, not the timeline).
        boolean overInfo = compact
                ? event.x() < getX() + PADDING + COVER + 7 || event.y() < getY() + PADDING + 11
                : event.y() < getY() + PADDING + COVER + 2;
        if (overInfo && event.x() < buttonX(0)) {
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

    @Override
    protected void updateWidgetNarration(NarrationElementOutput output) {
        defaultButtonNarrationText(output);
    }
}
