package dev.valkdz.glassify.client.gui;

import java.util.HashMap;
import java.util.Map;

/**
 * Hover fades for list items (rows, cards, library entries), one smooth 0..1 value per item. Items that are not
 * drawn any more are forgotten after a moment, so long lists don't keep state around.
 */
public final class HoverMap<K> {
    private static final long FORGET_MS = 2000;

    private record Entry(HoverAnimation hover, long[] seenAt) {
    }

    private final Map<K, Entry> entries = new HashMap<>();
    private long prunedAt;

    /** Call once per frame for each drawn item. */
    public float update(K key, boolean hovered) {
        long now = System.currentTimeMillis();
        Entry entry = entries.computeIfAbsent(key, k -> new Entry(new HoverAnimation(), new long[1]));
        entry.seenAt()[0] = now;
        if (now - prunedAt > FORGET_MS) {
            prunedAt = now;
            entries.values().removeIf(e -> now - e.seenAt()[0] > FORGET_MS);
        }
        return entry.hover().update(hovered);
    }
}
