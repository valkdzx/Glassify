package dev.valkdz.glassify.client.hud;

import dev.valkdz.glassify.client.gui.RemoteImages;
import dev.valkdz.glassify.client.render.IslandRendering;
import dev.valkdz.glassify.config.GlassifyConfig;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElement;
import net.minecraft.ChatFormatting;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

/**
 * Glass "Now playing" notification that slides out from under the island when a track is started
 * from the library, then slides back after a few seconds.
 */
public final class NowPlayingToast implements HudElement {
    private static final long SHOW_MS = 3200;
    private static final long SLIDE_MS = 260;
    private static final int HEIGHT = 28;
    private static final int COVER = 20;
    private static final int MAX_TEXT = 200;

    private static String title;
    private static String coverUrl;
    private static long shownAt = -1;

    /** Call on the render thread (or via Minecraft.execute). */
    public static void show(String trackTitle, String trackCover) {
        title = trackTitle;
        coverUrl = trackCover;
        shownAt = System.currentTimeMillis();
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker) {
        if (shownAt < 0 || title == null) {
            return;
        }
        long age = System.currentTimeMillis() - shownAt;
        if (age > SHOW_MS + SLIDE_MS) {
            shownAt = -1;
            return;
        }
        // In with a little overshoot, out with a quick ease-in.
        float t = age < SLIDE_MS ? easeOutBack(age / (float) SLIDE_MS)
                : age > SHOW_MS ? 1 - easeIn((age - SHOW_MS) / (float) SLIDE_MS) : 1;
        float alpha = Math.max(0, Math.min(1, age < SLIDE_MS ? age / (float) SLIDE_MS * 1.5f : t));

        Font font = Minecraft.getInstance().font;
        Component label = Component.translatable("glassify.toast.now_playing");
        Component name = Component.literal(ellipsize(font, title)).withStyle(ChatFormatting.BOLD);
        int textWidth = Math.max(font.width(label), font.width(name));
        int width = 6 + COVER + 7 + textWidth + 10;
        float x = (graphics.guiWidth() - width) / 2f;
        float islandBottom = GlassifyConfig.get().islandOffset + 18;
        float y = islandBottom - HEIGHT + (HEIGHT + 6) * t;

        IslandRendering.glassGui(graphics, IslandRendering.Glass.ISLAND, x, y, width, HEIGHT, HEIGHT / 2f, alpha);
        int coverX = Math.round(x + 6);
        int coverY = Math.round(y + (HEIGHT - COVER) / 2f);
        int a = Math.round(255 * alpha) << 24;
        Identifier cover = RemoteImages.INSTANCE.get(coverUrl);
        if (cover != null) {
            IslandRendering.roundedTexture(graphics, cover, coverX, coverY, COVER, a | 0xFFFFFF);
        } else {
            IslandRendering.shape(graphics, IslandRendering.SOLID, coverX, coverY, COVER, COVER, a | 0x2A2A2E);
        }
        int textX = coverX + COVER + 7;
        graphics.text(font, label, textX, Math.round(y + 5), a | 0x9A9A9E, false);
        graphics.text(font, name, textX, Math.round(y + 15), a | 0xFFFFFF, false);
    }

    private static String ellipsize(Font font, String text) {
        if (font.width(Component.literal(text).withStyle(ChatFormatting.BOLD)) <= MAX_TEXT) {
            return text;
        }
        String cut = text;
        while (cut.length() > 1 && font.width(Component.literal(cut + "...").withStyle(ChatFormatting.BOLD)) > MAX_TEXT) {
            cut = cut.substring(0, cut.length() - 1);
        }
        return cut.stripTrailing() + "...";
    }

    private static float easeOutBack(float t) {
        float c1 = 1.3f;
        float x = t - 1;
        return 1 + (c1 + 1) * x * x * x + c1 * x * x;
    }

    private static float easeIn(float t) {
        return t * t * t;
    }
}
