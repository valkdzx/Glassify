package dev.valkdz.glassify.client.gui;

import dev.valkdz.glassify.Workers;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.FilterMode;
import dev.valkdz.glassify.Glassify;
import dev.valkdz.glassify.client.render.IslandRendering;
import dev.valkdz.glassify.client.util.Anim;
import dev.valkdz.glassify.media.MediaService;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;
import org.lwjgl.stb.STBImage;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import java.util.concurrent.CompletableFuture;

/**
 * Turns the thumbnail Windows reports (PNG or JPEG) into a texture. Decoding goes through stb directly
 * because NativeImage.read only accepts PNG. The previous cover stays visible until the next one is ready.
 */
public final class CoverArt {
    /** Shared by the screen and the HUD island, so both show the same texture. */
    public static final CoverArt INSTANCE = new CoverArt();
    private static final int DEFAULT_ACCENT = 0xFF1DB954;
    private static final float CROSSFADE_MS = 420;


    private MediaService.Thumbnail current;
    private MediaService.Thumbnail loading;
    private Identifier currentId;
    private Identifier previousId;
    private long changedAt;
    private int accent = DEFAULT_ACCENT;
    private int counter;

    private CoverArt() {
    }

    /**
     * Secondary text color (artist, album, times): nearly white with a touch of the cover's color, so it stays
     * readable on bright glass and still matches the album.
     */
    public int secondaryText() {
        int r = (accent >> 16 & 0xFF) * 35 / 100 + 255 * 65 / 100;
        int g = (accent >> 8 & 0xFF) * 35 / 100 + 255 * 65 / 100;
        int b = (accent & 0xFF) * 35 / 100 + 255 * 65 / 100;
        return 0xF0000000 | r << 16 | g << 8 | b;
    }

    /** The texture of the current cover (no crossfade), or null. Must be called on the render thread. */
    public Identifier current(MediaService.Thumbnail thumbnail) {
        return get(thumbnail);
    }

    /** A bright version of the cover's average color, used to tint the visualizer. */
    public int accent() {
        return accent;
    }

    /** Must be called on the render thread. */
    public Identifier get(MediaService.Thumbnail thumbnail) {
        if (thumbnail == null) {
            return null;
        }
        if (thumbnail != current && thumbnail != loading) {
            load(thumbnail);
        }
        return currentId;
    }

    private void load(MediaService.Thumbnail thumbnail) {
        loading = thumbnail;
        CompletableFuture.supplyAsync(() -> {
            try {
                return decode(thumbnail.data());
            } catch (IOException e) {
                throw new RuntimeException(e);
            }
        }, Workers.IO).whenComplete((image, error) -> Minecraft.getInstance().execute(() -> {
            if (thumbnail != loading) {
                // A newer track arrived while this one was decoding.
                if (image != null) {
                    image.close();
                }
                return;
            }
            loading = null;
            current = thumbnail;
            if (error != null) {
                Glassify.LOGGER.warn("Failed to decode cover for {}", thumbnail.key(), error);
                release();
                return;
            }
            accent = accentOf(image);
            Identifier id = Identifier.fromNamespaceAndPath(Glassify.MOD_ID, "cover/" + (counter++));
            Minecraft.getInstance().getTextureManager().register(id, new CoverTexture(image));
            // Keep the old cover for the crossfade; it is released once the fade is over.
            releasePrevious();
            previousId = currentId;
            currentId = id;
            changedAt = System.currentTimeMillis();
        }));
    }

    /**
     * Draws the cover with rounded corners, crossfading from the previous one after a track change.
     * @return false when there is no cover yet (the caller draws a placeholder)
     */
    public boolean drawRounded(GuiGraphicsExtractor graphics, MediaService.Thumbnail thumbnail, int x, int y, int size, int color) {
        Identifier id = get(thumbnail);
        if (id == null) {
            return false;
        }
        float t = Math.min(1, (System.currentTimeMillis() - changedAt) / Anim.duration(CROSSFADE_MS));
        if (previousId != null && t < 1) {
            // The old cover stays solid underneath while the new one fades in over it and settles from a slight
            // zoom, so the cover never turns see-through halfway.
            float eased = Anim.easeOutCubic(t);
            IslandRendering.roundedTexture(graphics, previousId, x, y, size, color);
            float scale = 1.06f - 0.06f * eased;
            graphics.pose().pushMatrix();
            graphics.pose().translate(x + size / 2f, y + size / 2f);
            graphics.pose().scale(scale, scale);
            graphics.pose().translate(-(x + size / 2f), -(y + size / 2f));
            graphics.enableScissor(x, y, x + size, y + size);
            IslandRendering.roundedTexture(graphics, id, x, y, size, Anim.withAlpha(color, eased));
            graphics.disableScissor();
            graphics.pose().popMatrix();
        } else {
            releasePrevious();
            IslandRendering.roundedTexture(graphics, id, x, y, size, color);
        }
        return true;
    }

    private void releasePrevious() {
        if (previousId != null) {
            Minecraft.getInstance().getTextureManager().release(previousId);
            previousId = null;
        }
    }

    private void release() {
        if (currentId != null) {
            Minecraft.getInstance().getTextureManager().release(currentId);
            currentId = null;
        }
    }

    private static int accentOf(NativeImage image) {
        long r = 0;
        long g = 0;
        long b = 0;
        int samples = 0;
        int step = Math.max(1, image.getWidth() / 32);
        for (int y = 0; y < image.getHeight(); y += step) {
            for (int x = 0; x < image.getWidth(); x += step) {
                int argb = image.getPixel(x, y);
                r += argb >> 16 & 0xFF;
                g += argb >> 8 & 0xFF;
                b += argb & 0xFF;
                samples++;
            }
        }
        if (samples == 0) {
            return DEFAULT_ACCENT;
        }
        // Push the average towards full brightness so dark covers still give visible bars.
        float[] rgb = {r / (float) samples, g / (float) samples, b / (float) samples};
        float max = Math.max(rgb[0], Math.max(rgb[1], rgb[2]));
        if (max < 1) {
            return 0xFFFFFFFF;
        }
        float scale = 235f / max;
        int red = (int) Math.min(255, rgb[0] * scale * 0.85f + 40);
        int green = (int) Math.min(255, rgb[1] * scale * 0.85f + 40);
        int blue = (int) Math.min(255, rgb[2] * scale * 0.85f + 40);
        return 0xFF000000 | red << 16 | green << 8 | blue;
    }

    /** Decodes PNG or JPEG bytes (stb), since NativeImage.read only accepts PNG. */
    static NativeImage decode(byte[] bytes) throws IOException {
        ByteBuffer encoded = MemoryUtil.memAlloc(bytes.length);
        try (MemoryStack stack = MemoryStack.stackPush()) {
            encoded.put(bytes).flip();
            IntBuffer width = stack.mallocInt(1);
            IntBuffer height = stack.mallocInt(1);
            IntBuffer channels = stack.mallocInt(1);
            ByteBuffer pixels = STBImage.stbi_load_from_memory(encoded, width, height, channels, 4);
            if (pixels == null) {
                throw new IOException("Could not decode image: " + STBImage.stbi_failure_reason());
            }
            try {
                int w = width.get(0);
                int h = height.get(0);
                NativeImage image = new NativeImage(w, h, false);
                for (int y = 0; y < h; y++) {
                    for (int x = 0; x < w; x++) {
                        int i = (y * w + x) * 4;
                        int r = pixels.get(i) & 0xFF;
                        int g = pixels.get(i + 1) & 0xFF;
                        int b = pixels.get(i + 2) & 0xFF;
                        int a = pixels.get(i + 3) & 0xFF;
                        image.setPixel(x, y, a << 24 | r << 16 | g << 8 | b);
                    }
                }
                return image;
            } finally {
                STBImage.stbi_image_free(pixels);
            }
        } finally {
            MemoryUtil.memFree(encoded);
        }
    }

    /** Linear filtering, since a 300px cover is drawn scaled down. */
    static final class CoverTexture extends DynamicTexture {
        CoverTexture(NativeImage image) {
            super(() -> "glassify cover", image);
            this.sampler = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR);
        }
    }
}
