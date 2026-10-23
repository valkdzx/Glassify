package dev.valkdz.glassify.client.gui;

import dev.valkdz.glassify.Glassify;
import dev.valkdz.glassify.library.Http;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;

import java.io.IOException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Small LRU cache of cover images loaded from URLs (library lists). Textures are released when evicted.
 * Call {@link #get} on the render thread; it returns null until the image is ready.
 */
public final class RemoteImages {
    public static final RemoteImages INSTANCE = new RemoteImages();
    private static final int MAX_IMAGES = 96;
    private static final long RETRY_MS = 60_000;

    private final ExecutorService loader = Executors.newFixedThreadPool(3, runnable -> {
        Thread thread = new Thread(runnable, "Glassify-Images");
        thread.setDaemon(true);
        return thread;
    });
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
    private int counter;

    private RemoteImages() {
    }

    public Identifier get(String url) {
        if (url == null) {
            return null;
        }
        Identifier id = textures.get(url);
        Long failedAt = failed.get(url);
        if (failedAt != null && System.currentTimeMillis() - failedAt > RETRY_MS) {
            failed.remove(url);
            failedAt = null;
        }
        if (id == null && failedAt == null && !loading.contains(url)) {
            load(url);
        }
        return id;
    }

    private void load(String url) {
        loading.add(url);
        CompletableFuture.supplyAsync(() -> {
            try {
                return CoverArt.decode(Http.download(url));
            } catch (IOException e) {
                throw new RuntimeException(e);
            }
        }, loader).whenComplete((image, error) -> Minecraft.getInstance().execute(() -> {
            loading.remove(url);
            if (error != null) {
                Glassify.LOGGER.debug("Failed to load image {}", url, error);
                if (failed.size() > MAX_IMAGES * 4) {
                    failed.clear();
                }
                failed.put(url, System.currentTimeMillis());
                return;
            }
            Identifier id = Identifier.fromNamespaceAndPath(Glassify.MOD_ID, "remote/" + (counter++));
            Minecraft.getInstance().getTextureManager().register(id, new CoverArt.CoverTexture(image));
            textures.put(url, id);
        }));
    }
}
