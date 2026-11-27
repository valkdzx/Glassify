package dev.valkdz.glassify.client.gui;

import dev.valkdz.glassify.client.render.IslandRendering;
import dev.valkdz.glassify.client.util.Anim;
import dev.valkdz.glassify.client.util.UiFont;
import dev.valkdz.glassify.config.GlassifyConfig;
import dev.valkdz.glassify.spotify.SpotifyAuth;
import dev.valkdz.glassify.spotify.SpotifyLibrary;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Util;

/**
 * Step-by-step in-game guide for connecting the user's own Spotify app: open the dashboard, fill in the form with the
 * Redirect URI (copied from here), add yourself as a user, paste the Client ID (saved on the way), then log in.
 */
public final class SpotifyGuideScreen extends ScaledScreen {
    private static final String DASHBOARD_URL = "https://developer.spotify.com/dashboard";
    private static final int PANEL_WIDTH = 340;
    private static final int PANEL_HEIGHT = 250;
    private static final int PADDING = 16;
    /** Welcome, dashboard, form, users, Client ID, done. */
    private static final int PAGES = 6;
    private static final int PAGE_CLIENT_ID = 4;

    private final Screen parent;
    private final GlassifyConfig config = GlassifyConfig.get();
    private Font font = UiFont.get();
    private int page;
    private int left;
    private int top;
    /** Bottom of the step's text, where its buttons go. */
    private int actionsY;
    private EditBox clientId;
    private String idValue;
    private GlassTextButton nextButton;
    private final ScreenAnimation animation = new ScreenAnimation();
    /** The step's own widgets and text slide in from the side the user is going to. */
    private final WidgetAppear appear = new WidgetAppear();
    /** The bright page dot glides to the current step. */
    private float dot = Float.NaN;
    private long dotFrame;

    public SpotifyGuideScreen(Screen parent) {
        super(Component.translatable("glassify.guide.title"));
        this.parent = parent;
        idValue = config.spotifyClientId;
    }

    @Override
    protected int fitWidth() {
        return PANEL_WIDTH;
    }

    @Override
    protected int fitHeight() {
        return PANEL_HEIGHT;
    }

    @Override
    public void added() {
        super.added();
        animation.start();
        appear.start(top + 32, 0);
    }

    /** Goes to another step, sliding its content in from that side. */
    private void goTo(int newPage) {
        int direction = Integer.signum(newPage - page);
        page = newPage;
        appear.start(top + 32, direction);
        rebuildWidgets();
    }

    @Override
    protected void scaledInit() {
        font = UiFont.get();
        left = (width - PANEL_WIDTH) / 2;
        top = (height - PANEL_HEIGHT) / 2;
        int x = left + PADDING;
        int w = PANEL_WIDTH - 2 * PADDING;
        actionsY = top + PANEL_HEIGHT - 76;
        clientId = null;
        appear.clear();

        switch (page) {
            case 1 -> addRenderableWidget(new GlassTextButton(x + (w - 200) / 2, actionsY, 200, 20,
                    Component.translatable("glassify.guide.open_dashboard"), button -> Util.getPlatform().openUri(DASHBOARD_URL)));
            case 2 -> addRenderableWidget(new GlassTextButton(x + (w - 200) / 2, actionsY + 14, 200, 20,
                    Component.translatable("glassify.spotify_app.copy"), button -> {
                        minecraft.keyboardHandler.setClipboard(SpotifyAuth.redirectUri());
                        button.setMessage(Component.translatable("glassify.spotify_app.copied"));
                    }));
            case PAGE_CLIENT_ID -> {
                int pasteWidth = 80;
                clientId = addRenderableWidget(new EditBox(font, x + 8, actionsY + 5, w - pasteWidth - 6 - 16, 12, Component.empty()));
                clientId.setBordered(false);
                clientId.setMaxLength(64);
                clientId.setValue(idValue);
                clientId.setResponder(value -> {
                    idValue = value;
                    updateNext();
                });
                addRenderableWidget(new GlassTextButton(x + w - pasteWidth, actionsY - 1, pasteWidth, 20,
                        Component.translatable("glassify.guide.paste"), button -> {
                            String clipboard = minecraft.keyboardHandler.getClipboard();
                            clientId.setValue(clipboard == null ? "" : clipboard.strip());
                        }));
                setInitialFocus(clientId);
            }
            case PAGES - 1 -> addRenderableWidget(new GlassTextButton(x + (w - 200) / 2, actionsY, 200, 20,
                    Component.translatable("glassify.guide.open_library"), button -> openLibrary()));
            default -> {
            }
        }

        appear.track(children(), 0);

        int buttonY = top + PANEL_HEIGHT - 30;
        addRenderableWidget(new GlassTextButton(x, buttonY, 90, 20,
                Component.translatable(page == 0 ? "gui.cancel" : "glassify.guide.back"), button -> {
                    if (page == 0) {
                        onClose();
                    } else {
                        goTo(page - 1);
                    }
                }));
        nextButton = addRenderableWidget(new GlassTextButton(x + w - 90, buttonY, 90, 20,
                Component.translatable(page == PAGES - 1 ? "gui.done" : "glassify.guide.next"), button -> next()));
        updateNext();
    }

    private void next() {
        if (page == PAGE_CLIENT_ID) {
            saveClientId();
        }
        if (page == PAGES - 1) {
            onClose();
            return;
        }
        goTo(page + 1);
    }

    /** On the Client ID step, Next waits for something that looks like one. */
    private void updateNext() {
        if (nextButton != null) {
            nextButton.active = page != PAGE_CLIENT_ID || looksLikeClientId(idValue);
        }
    }

    /** Spotify Client IDs are 32 hex characters. */
    private static boolean looksLikeClientId(String value) {
        return value != null && value.strip().matches("[0-9a-fA-F]{32}");
    }

    private void saveClientId() {
        String id = idValue.strip();
        if (id.equals(config.spotifyClientId)) {
            return;
        }
        // Tokens and a Client Secret belong to the previous app: start clean with the new one.
        SpotifyLibrary.get().logout();
        config.spotifyClientId = id;
        config.spotifyClientSecret = "";
        config.save();
    }

    private void openLibrary() {
        config.libraryProvider = "spotify";
        config.save();
        minecraft.gui.setScreen(parent instanceof LibraryScreen ? parent : new LibraryScreen(parent));
    }

    @Override
    public void onClose() {
        animation.close(() -> minecraft.gui.setScreen(parent));
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    protected void scaledBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        if (minecraft.level == null) {
            super.scaledBackground(graphics, mouseX, mouseY, partialTick);
        }
        animation.update(children());
        float alpha = animation.alpha();
        appear.apply(alpha);
        animation.begin(graphics, left + PANEL_WIDTH / 2f, top + PANEL_HEIGHT / 2f);
        IslandRendering.glassGui(graphics, IslandRendering.Glass.PANEL, left, top, PANEL_WIDTH, PANEL_HEIGHT, 14, alpha);
        if (clientId != null) {
            IslandRendering.glassRect(graphics, clientId.getX() - 8, clientId.getY() - 5, clientId.getWidth() + 16, 18, 8,
                    1.4f * alpha * appear.alpha(clientId.getY()));
        }
        animation.end(graphics);
    }

    /** Text of the step, appearing with its row. */
    private void stepText(GuiGraphicsExtractor graphics, Component text, int centerX, int y, int color, float alpha) {
        float a = alpha * appear.alpha(y);
        if (a > 0.02f) {
            UiFont.centered(graphics, font, text, centerX + appear.slide(y), y + appear.offset(y), Anim.withAlpha(color, a));
        }
    }

    @Override
    protected void scaledRender(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        animation.begin(graphics, left + PANEL_WIDTH / 2f, top + PANEL_HEIGHT / 2f);
        extractContent(graphics, mouseX, mouseY, partialTick);
        animation.end(graphics);
    }

    private void extractContent(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        super.scaledRender(graphics, mouseX, mouseY, partialTick);
        float alpha = animation.alpha();
        int x = left + PADDING;
        int w = PANEL_WIDTH - 2 * PADDING;
        int centerX = left + PANEL_WIDTH / 2;

        graphics.text(font, UiFont.bold(title.copy()), left + 12, top + 9, Anim.withAlpha(0xFFFFFFFF, alpha), false);
        Component counter = Component.translatable("glassify.guide.step", page + 1, PAGES);
        graphics.text(font, counter, left + PANEL_WIDTH - 12 - font.width(counter), top + 9, Anim.withAlpha(0xFFA0A0A8, alpha), false);
        graphics.horizontalLine(left + 8, left + PANEL_WIDTH - 9, top + 20, Anim.withAlpha(0x30FFFFFF, alpha));

        stepText(graphics, UiFont.bold(Component.translatable("glassify.guide." + page + ".title")), centerX, top + 32,
                0xFFFFFFFF, alpha);
        int textTop = top + 50;
        float textAlpha = alpha * appear.alpha(textTop);
        if (textAlpha > 0.02f) {
            graphics.textWithWordWrap(font, Component.translatable("glassify.guide." + page + ".text"),
                    x + appear.slide(textTop), textTop + appear.offset(textTop), w, Anim.withAlpha(0xFFDCDCE0, textAlpha), false);
        }

        if (page == 2) {
            // The address to paste into "Redirect URIs", right above its copy button.
            stepText(graphics, Component.literal(SpotifyAuth.redirectUri()), centerX, actionsY, 0xFFB8F5C8, alpha);
        } else if (page == PAGE_CLIENT_ID && clientId != null) {
            if (idValue.isEmpty() && !clientId.isFocused()) {
                graphics.text(font, Component.translatable("glassify.guide.client_id_hint"), clientId.getX(), clientId.getY(),
                        Anim.withAlpha(0x80FFFFFF, alpha * appear.alpha(actionsY)), false);
            }
            if (!idValue.isBlank() && !looksLikeClientId(idValue)) {
                stepText(graphics, Component.translatable("glassify.guide.client_id_wrong"), centerX, actionsY + 24,
                        0xFFE5534B, alpha);
            }
        }

        // One dot per step; the bright one glides to the current step and stretches while moving.
        int dotsY = top + PANEL_HEIGHT - 22;
        int dotsLeft = centerX - (PAGES * 10 - 4) / 2;
        long now = System.nanoTime();
        float dt = dotFrame == 0 ? 0 : Math.min(0.1f, (now - dotFrame) / 1e9f);
        dotFrame = now;
        dot = Float.isNaN(dot) ? page : Anim.approach(dot, page, dt, 12);
        for (int i = 0; i < PAGES; i++) {
            IslandRendering.shape(graphics, IslandRendering.SOLID, dotsLeft + i * 10, dotsY, 6, 6, Anim.withAlpha(0x55FFFFFF, alpha));
        }
        float stretch = Math.min(1, Math.abs(page - dot)) * 8;
        int dotX = Math.round(dotsLeft + Math.min(dot, page) * 10);
        IslandRendering.shape(graphics, IslandRendering.SOLID, dotX, dotsY, Math.round(6 + stretch), 6,
                Anim.withAlpha(0xFFFFFFFF, alpha));
    }
}
