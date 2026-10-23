package dev.valkdz.glassify.client.gui;

import dev.valkdz.glassify.Glassify;
import dev.valkdz.glassify.yandex.YandexMusic;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;

import java.io.IOException;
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
    private final Set<String> failed = new HashSet<>();
    private int counter;

    private RemoteImages() {
    }

    public Identifier get(String url) {
        if (url == null) {
            return null;
        }
        Identifier id = textures.get(url);
        if (id == null && !loading.contains(url) && !failed.contains(url)) {
            load(url);
        }
        return id;
    }

    private void load(String url) {
        loading.add(url);
        CompletableFuture.supplyAsync(() -> {
            try {
                return CoverArt.decode(YandexMusic.downloadImage(url));
            } catch (IOException e) {
                throw new RuntimeException(e);
            }
        }, loader).whenComplete((image, error) -> Minecraft.getInstance().execute(() -> {
            loading.remove(url);
            if (error != null) {
                Glassify.LOGGER.debug("Failed to load image {}", url, error);
                failed.add(url);
                return;
            }
            Identifier id = Identifier.fromNamespaceAndPath(Glassify.MOD_ID, "remote/" + (counter++));
            Minecraft.getInstance().getTextureManager().register(id, new CoverArt.CoverTexture(image));
            textures.put(url, id);
        }));
    }
}
