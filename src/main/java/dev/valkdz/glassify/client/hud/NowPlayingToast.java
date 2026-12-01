package dev.valkdz.glassify.client.hud;

import dev.valkdz.glassify.client.util.UiFont;
import dev.valkdz.glassify.client.util.GuiText;
import dev.valkdz.glassify.client.util.Anim;
import dev.valkdz.glassify.client.gui.CoverArt;
import dev.valkdz.glassify.client.gui.RemoteImages;
import dev.valkdz.glassify.client.render.IslandRendering;
import dev.valkdz.glassify.config.GlassifyConfig;
import dev.valkdz.glassify.media.MediaService;
import dev.valkdz.glassify.media.MediaState;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElement;
import net.minecraft.ChatFormatting;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

import java.util.Objects;

/**
 * Glass "Now playing" notification that slides out from under the island when a track is started
 * from the library (or, with the option on, whenever the playing track changes), then slides back.
 */
public final class NowPlayingToast implements HudElement {
    private static final long SLIDE_MS = 260;
    private static final int HEIGHT = 28;
    private static final int COVER = 20;
    private static final int MAX_TEXT = 200;

    private static String title;
    private static String coverUrl;
    private static long shownAt = -1;
    /** The track {@link #follow} saw last. */
    private static String followedKey;

    /** Call on the render thread (or via Minecraft.execute). */
    public static void show(String trackTitle, String trackCover) {
        if (!GlassifyConfig.get().nowPlayingToast) {
            return;
        }
        title = trackTitle;
        coverUrl = trackCover;
        shownAt = System.currentTimeMillis();
    }

    /** Call every client tick: with "toast on track change" on, announces each new playing track. */
    public static void follow(MediaState state) {
        String key = state != null ? state.key() : null;
        if (Objects.equals(key, followedKey)) {
            return;
        }
        followedKey = key;
        if (key == null || !state.playing() || state.title() == null || !GlassifyConfig.get().toastOnTrackChange) {
            return;
        }
        // A track started from the library already got its toast (with the library's cover).
        if (shownAt >= 0 && state.title().equalsIgnoreCase(title) && System.currentTimeMillis() - shownAt < 5000) {
            return;
        }
        // No cover URL: the toast draws the media session's own cover.
        show(state.title(), null);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker) {
        if (shownAt < 0 || title == null) {
            return;
        }
        long age = System.currentTimeMillis() - shownAt;
        long showMs = GlassifyConfig.get().toastSeconds * 1000L;
        if (age > showMs + SLIDE_MS) {
            shownAt = -1;
            return;
        }
        // In with a little overshoot, out with a quick ease-in.
        float t = age < SLIDE_MS ? Anim.easeOutBack(age / (float) SLIDE_MS, 1.3f)
                : age > showMs ? 1 - easeIn((age - showMs) / (float) SLIDE_MS) : 1;
        float alpha = Math.max(0, Math.min(1, age < SLIDE_MS ? age / (float) SLIDE_MS * 1.5f : t));

        Font font = UiFont.get();
        Component label = Component.translatable("glassify.toast.now_playing");
        Component name = GuiText.bold(font, title, MAX_TEXT);
        int textWidth = Math.max(font.width(label), font.width(name));
        int width = 6 + COVER + 7 + textWidth + 10;
        // Slides out of the island towards the middle of the screen.
        IslandPosition position = IslandPosition.current();
        GlassifyConfig config = GlassifyConfig.get();
        // As a drop the island sits flush with its edge: no gap on that axis.
        int drop = DynamicIsland.dropSide();
        float offset = drop == IslandRendering.DROP_TOP || drop == IslandRendering.DROP_BOTTOM ? 0 : config.islandOffset;
        float offsetX = drop == IslandRendering.DROP_LEFT || drop == IslandRendering.DROP_RIGHT ? 0 : config.islandOffset;
        float x;
        if (config.islandFreePlace) {
            float islandWidth = (config.islandCover ? 44 : 30) * DynamicIsland.scale();
            float left = drop == IslandRendering.DROP_LEFT ? 0 : drop == IslandRendering.DROP_RIGHT
                    ? graphics.guiWidth() - islandWidth : offsetX + Math.clamp(config.islandFreeX, 0, 1)
                    * Math.max(0, graphics.guiWidth() - islandWidth - 2 * offsetX);
            x = Math.clamp(left + islandWidth / 2f - width / 2f, 4, Math.max(4, graphics.guiWidth() - width - 4));
        } else {
            x = position.x(graphics.guiWidth(), width, offset);
        }
        float slide = (HEIGHT + 6) * t;
        // Slides out from under the compact island (18 high at size 100%, more with the progress strip).
        float island = DynamicIsland.compactHeight(MediaService.get().state()) * DynamicIsland.scale();
        boolean islandAtTop = config.islandFreePlace ? config.islandFreeY < 0.5f : position.top();
        // A freely placed island can sit anywhere: slide from its real top edge, not the screen edge.
        float islandTop = drop == IslandRendering.DROP_TOP ? 0
                : drop == IslandRendering.DROP_BOTTOM ? graphics.guiHeight() - island
                : config.islandFreePlace
                ? offset + Math.clamp(config.islandFreeY, 0, 1) * Math.max(0, graphics.guiHeight() - island - 2 * offset)
                : islandAtTop ? offset : graphics.guiHeight() - offset - island;
        float y = islandAtTop ? islandTop + island - HEIGHT + slide : islandTop - slide;

        IslandRendering.glassGui(graphics, IslandRendering.Glass.ISLAND, x, y, width, HEIGHT, HEIGHT / 2f, alpha);
        int coverX = Math.round(x + 6);
        int coverY = Math.round(y + (HEIGHT - COVER) / 2f);
        int a = Math.round(255 * alpha) << 24;
        Identifier cover = coverUrl != null ? RemoteImages.INSTANCE.get(coverUrl)
                : CoverArt.INSTANCE.current(MediaService.get().thumbnail());
        if (cover != null) {
            IslandRendering.roundedTexture(graphics, cover, coverX, coverY, COVER, a | 0xFFFFFF);
        } else {
            IslandRendering.shape(graphics, IslandRendering.SOLID, coverX, coverY, COVER, COVER, a | 0x2A2A2E);
        }
        int textX = coverX + COVER + 7;
        graphics.text(font, label, textX, Math.round(y + 5), a | 0xDCDCE0, false);
        graphics.text(font, name, textX, Math.round(y + 15), a | 0xFFFFFF, false);
    }

    private static float easeIn(float t) {
        return t * t * t;
    }
}
