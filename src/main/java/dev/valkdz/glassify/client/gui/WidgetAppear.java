package dev.valkdz.glassify.client.gui;

import dev.valkdz.glassify.client.util.Anim;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.events.GuiEventListener;

import java.util.ArrayList;
import java.util.List;

/**
 * Staggered appearance of a screen's elements: after {@link #start}, each widget (and any text the screen draws
 * through {@link #alpha(int)} / {@link #offset(int)}) fades in and rises a few pixels into place, row by row from the
 * top, optionally sliding in sideways (page changes). Idle, everything is fully shown at its place.
 */
public final class WidgetAppear {
    private static final long DURATION_MS = 300;
    /** Delay per GUI pixel down from the first element, so lower rows follow the ones above. */
    private static final float DELAY_PER_PX = 1.1f;
    private static final float RISE = 6;
    private static final float SLIDE = 14;

    private final List<AbstractWidget> widgets = new ArrayList<>();
    private final List<int[]> places = new ArrayList<>();
    private long startedAt = -1;
    private int originY;
    /** -1 slides in from the left, 1 from the right, 0 only rises. */
    private int direction;

    /** Forgets the widgets (call before the screen adds them again). */
    public void clear() {
        widgets.clear();
        places.clear();
    }

    /** Tracks the screen's widgets from {@code from} on (the children added since that index). */
    public void track(List<? extends GuiEventListener> children, int from) {
        for (int i = from; i < children.size(); i++) {
            if (children.get(i) instanceof AbstractWidget widget) {
                widgets.add(widget);
                places.add(new int[]{widget.getX(), widget.getY()});
            }
        }
    }

    /** Plays the appearance from the top of the tracked area ({@code originY}). */
    public void start(int originY, int direction) {
        this.originY = originY;
        this.direction = direction;
        startedAt = System.currentTimeMillis();
    }

    /** Eased 0..1 for an element at {@code y}. */
    public float progress(int y) {
        if (startedAt < 0) {
            return 1;
        }
        float delay = Math.max(0, y - originY) * DELAY_PER_PX;
        float t = (System.currentTimeMillis() - startedAt - Anim.duration((long) delay)) / Anim.duration(DURATION_MS);
        return Anim.easeOutCubic(Math.max(0, Math.min(1, t)));
    }

    public float alpha(int y) {
        return progress(y);
    }

    /** Vertical offset of an element at {@code y} (it rises into place). */
    public int offset(int y) {
        return Math.round((1 - progress(y)) * RISE);
    }

    /** Horizontal offset of an element at {@code y} while sliding in. */
    public int slide(int y) {
        return Math.round((1 - progress(y)) * SLIDE * direction);
    }

    /** Moves and fades the tracked widgets; {@code alpha} is the screen's own fade. Call once per frame. */
    public void apply(float alpha) {
        for (int i = 0; i < widgets.size(); i++) {
            AbstractWidget widget = widgets.get(i);
            int[] place = places.get(i);
            float t = progress(place[1]);
            widget.setAlpha(alpha * t);
            widget.setX(place[0] + Math.round((1 - t) * SLIDE * direction));
            widget.setY(place[1] + Math.round((1 - t) * RISE));
        }
    }
}
