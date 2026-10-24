package dev.valkdz.glassify.client.gui;

import dev.valkdz.glassify.showcase.Showcase;
import com.mojang.blaze3d.platform.NativeImage;
import dev.valkdz.glassify.Workers;
import dev.valkdz.glassify.Glassify;
import dev.valkdz.glassify.library.Http;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Queue;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

/**
 * LRU cache of cover images loaded from URLs (library lists). Textures are released when evicted.
 * Call {@link #get} on the render thread; it returns null until the image is ready.
 * <p>
 * Scrolling a long list asks for dozens of covers at once, so the work is spread over frames: only a few new
 * downloads start and only a few decoded images are uploaded to the GPU per frame.
 */
public final class RemoteImages {
    public static final RemoteImages INSTANCE = new RemoteImages();
    /** Covers are 64-100 px, so even a few hundred are only a few MB. */
    private static final int MAX_IMAGES = 256;
    private static final long RETRY_MS = 60_000;
    private static final int STARTS_PER_FRAME = 4;
    private static final int UPLOADS_PER_FRAME = 3;
    private static final long BUDGET_WINDOW_NS = 8_000_000;

    private record Decoded(String url, NativeImage image) {
    }

    private final Map<String, Identifier> textures = new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Identifier> eldest) {
            if (size() > MAX_IMAGES) {
                Minecraft.getInstance().getTextureManager().release(eldest.getValue());
                return true;
            }
            return false;
        }
    };
    private final Set<String> loading = new HashSet<>();
    /** url -> when it failed; retried after RETRY_MS so a network hiccup doesn't hide a cover forever. */
    private final Map<String, Long> failed = new HashMap<>();
    /** Decoded on a worker, waiting for the render thread to upload them. */
    private final Queue<Decoded> ready = new ArrayDeque<>();
    private int counter;
    private long frame = -1;
    private int startedThisFrame;

    private RemoteImages() {
    }

    public Identifier get(String url) {
        if (url == null) {
            return null;
        }
        if (Showcase.enabled()) {
            url = Showcase.WHITE;
        }
        nextFrame();
        Identifier id = textures.get(url);
        Long failedAt = failed.get(url);
        if (failedAt != null && System.currentTimeMillis() - failedAt > RETRY_MS) {
            failed.remove(url);
            failedAt = null;
        }
        if (id == null && failedAt == null && !loading.contains(url) && startedThisFrame < STARTS_PER_FRAME) {
            startedThisFrame++;
            load(url);
        }
        return id;
    }

    /** Every 8 ms (about once per frame): reset the download budget and upload a few finished images. */
    private void nextFrame() {
        long window = System.nanoTime() / BUDGET_WINDOW_NS;
        if (window == frame) {
            return;
        }
        frame = window;
        startedThisFrame = 0;
        for (int i = 0; i < UPLOADS_PER_FRAME; i++) {
            Decoded decoded;
            synchronized (ready) {
                decoded = ready.poll();
            }
            if (decoded == null) {
                break;
            }
            loading.remove(decoded.url());
            Identifier id = Identifier.fromNamespaceAndPath(Glassify.MOD_ID, "remote/" + (counter++));
            Minecraft.getInstance().getTextureManager().register(id, new CoverArt.CoverTexture(decoded.image()));
            textures.put(decoded.url(), id);
        }
    }

    private void load(String url) {
        loading.add(url);
        CompletableFuture.supplyAsync(() -> {
            try {
                return CoverArt.decode(url.equals(Showcase.WHITE) ? Showcase.whitePng() : Http.download(url));
            } catch (IOException e) {
                throw new RuntimeException(e);
            }
        }, Workers.IO).whenComplete((image, error) -> {
            if (error == null) {
                synchronized (ready) {
                    ready.add(new Decoded(url, image));
                }
                return;
            }
            Minecraft.getInstance().execute(() -> {
                loading.remove(url);
                Glassify.LOGGER.debug("Failed to load image {}", url, error);
                if (failed.size() > MAX_IMAGES * 4) {
                    failed.clear();
                }
                failed.put(url, System.currentTimeMillis());
            });
        });
    }
}
