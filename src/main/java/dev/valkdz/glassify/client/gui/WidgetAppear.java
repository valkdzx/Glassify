package dev.valkdz.glassify.client.gui;

import dev.valkdz.glassify.client.util.Anim;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.events.GuiEventListener;

import java.util.ArrayList;
import java.util.List;

public final class WidgetAppear {
    private static final long DURATION_MS = 300;
    private static final float DELAY_PER_PX = 1.1f;
    private static final float RISE = 6;
    private static final float SLIDE = 14;

    private final List<AbstractWidget> widgets = new ArrayList<>();
    private final List<int[]> places = new ArrayList<>();
    private long startedAt = -1;
    private int originY;
    private int direction;

    public void clear() {
        widgets.clear();
        places.clear();
    }

    public void track(List<? extends GuiEventListener> children, int from) {
        for (int i = from; i < children.size(); i++) {
            if (children.get(i) instanceof AbstractWidget widget) {
                widgets.add(widget);
                places.add(new int[]{widget.getX(), widget.getY()});
            }
        }
    }

    public void start(int originY, int direction) {
        this.originY = originY;
        this.direction = direction;
        startedAt = System.currentTimeMillis();
    }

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

    public int offset(int y) {
        return Math.round((1 - progress(y)) * RISE);
    }

    public int slide(int y) {
        return Math.round((1 - progress(y)) * SLIDE * direction);
    }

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
