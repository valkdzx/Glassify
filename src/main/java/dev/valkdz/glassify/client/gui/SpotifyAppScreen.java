package dev.valkdz.glassify.client.gui;

import dev.valkdz.glassify.client.render.IslandRendering;
import dev.valkdz.glassify.client.util.Anim;
import dev.valkdz.glassify.client.util.UiFont;
import dev.valkdz.glassify.config.GlassifyConfig;
import dev.valkdz.glassify.spotify.SpotifyLibrary;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Util;

/**
 * Which Spotify app the library logs in with: the user's own Client ID (and optionally its Client Secret) from
 * developer.spotify.com, plus the local redirect port. The mod ships no app of its own. Changing any of them logs
 * out, since Spotify tokens belong to the app that issued them.
 */
public final class SpotifyAppScreen extends ScaledScreen {
    private static final String DASHBOARD_URL = "https://developer.spotify.com/dashboard";
    private static final int PANEL_WIDTH = 360;
    private static final int PANEL_HEIGHT = 276;
    private static final int PADDING = 12;
    private static final int LABEL_SPACE = 92;
    private static final int FIELD_HEIGHT = 18;
    private static final int FIELDS_TOP = 46;

    private final Screen parent;
    private final GlassifyConfig config = GlassifyConfig.get();
    private final ScreenAnimation animation = new ScreenAnimation();
    private final WidgetAppear appear = new WidgetAppear();
    private Font font = UiFont.get();
    private int left;
    private int top;
    private EditBox clientId;
    private EditBox clientSecret;
    private EditBox port;
    /** Kept across rebuilds (resizing, the interface size), so typed values aren't lost. */
    private String idValue;
    private String secretValue;
    private String portValue;
    private GlassTextButton copyButton;

    public SpotifyAppScreen(Screen parent) {
        super(Component.translatable("glassify.spotify_app.title"));
        this.parent = parent;
        idValue = config.spotifyClientId;
        secretValue = config.spotifyClientSecret;
        portValue = Integer.toString(config.spotifyRedirectPort);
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
        appear.start(top + FIELDS_TOP, 0);
    }

    @Override
    protected void scaledInit() {
        font = UiFont.get();
        left = (width - PANEL_WIDTH) / 2;
        top = (height - PANEL_HEIGHT) / 2;
        int x = left + PADDING;
        int w = PANEL_WIDTH - 2 * PADDING;
        int fieldX = x + LABEL_SPACE;
        int fieldWidth = w - LABEL_SPACE;
        appear.clear();

        int y = top + FIELDS_TOP;
        clientId = field(fieldX, y, fieldWidth, idValue, 64, value -> idValue = value);
        y += FIELD_HEIGHT + 6;
        clientSecret = field(fieldX, y, fieldWidth, secretValue, 64, value -> secretValue = value);
        y += FIELD_HEIGHT + 6;
        port = field(fieldX, y, 54, portValue, 5, value -> {
            // Digits only (EditBox has no input filter any more): drop anything else that was typed or pasted.
            String digits = value.replaceAll("\\D", "");
            if (!digits.equals(value)) {
                port.setValue(digits);
                return;
            }
            portValue = value;
            if (copyButton != null) {
                copyButton.setMessage(Component.translatable("glassify.spotify_app.copy"));
            }
        });
        copyButton = addRenderableWidget(new GlassTextButton(fieldX + 62, y - 1, fieldWidth - 62, 20,
                Component.translatable("glassify.spotify_app.copy"), button -> {
                    minecraft.keyboardHandler.setClipboard(redirectUri());
                    button.setMessage(Component.translatable("glassify.spotify_app.copied"));
                }));

        // The next row shows the Redirect URI itself (drawn in render).
        y += 2 * (FIELD_HEIGHT + 6);
        int third = (w - 12) / 3;
        addRenderableWidget(new GlassTextButton(x, y, third, 20, Component.translatable("glassify.spotify_app.dashboard"),
                button -> Util.getPlatform().openUri(DASHBOARD_URL)));
        addRenderableWidget(new GlassTextButton(x + third + 6, y, third, 20, Component.translatable("glassify.spotify_app.clear"),
                button -> {
                    clientId.setValue("");
                    clientSecret.setValue("");
                    port.setValue("8888");
                }));
        GlassTextButton logout = addRenderableWidget(new GlassTextButton(x + 2 * (third + 6), y, w - 2 * (third + 6), 20,
                Component.translatable("glassify.settings.logout_spotify"), button -> {
                    SpotifyLibrary.get().logout();
                    rebuildWidgets();
                }));
        logout.active = SpotifyLibrary.get().isLoggedIn();

        int buttonWidth = 96;
        int buttonY = top + PANEL_HEIGHT - 28;
        // The step-by-step guide; it saves the Client ID itself, so this screen reopens with the new values.
        addRenderableWidget(new GlassTextButton(x, buttonY, 120, 20, Component.translatable("glassify.guide.button"),
                button -> minecraft.gui.setScreen(new SpotifyGuideScreen(new SpotifyAppScreen(parent)))));
        addRenderableWidget(new GlassTextButton(x + w - 2 * buttonWidth - 6, buttonY, buttonWidth, 20,
                Component.translatable("gui.cancel"), button -> onClose()));
        addRenderableWidget(new GlassTextButton(x + w - buttonWidth, buttonY, buttonWidth, 20,
                Component.translatable("glassify.spotify_app.save"), button -> save()));
        appear.track(children(), 0);
        setInitialFocus(clientId);
    }

    private EditBox field(int x, int y, int width, String value, int maxLength, java.util.function.Consumer<String> responder) {
        EditBox box = addRenderableWidget(new EditBox(font, x + 6, y + 5, width - 12, 12, Component.empty()));
        box.setBordered(false);
        box.setMaxLength(maxLength);
        box.setValue(value == null ? "" : value);
        box.setResponder(responder);
        return box;
    }

    /** The port typed so far, or the saved one while the field holds no valid port. */
    private int typedPort() {
        try {
            int value = Integer.parseInt(portValue);
            if (value >= 1024 && value <= 65535) {
                return value;
            }
        } catch (NumberFormatException ignored) {
        }
        return config.spotifyRedirectPort;
    }

    private String redirectUri() {
        return "http://127.0.0.1:" + typedPort() + "/callback";
    }

    private void save() {
        String id = idValue == null ? "" : idValue.trim();
        // A secret only goes with a Client ID.
        String secret = id.isEmpty() || secretValue == null ? "" : secretValue.trim();
        int redirectPort = typedPort();
        boolean changed = !id.equals(config.spotifyClientId) || !secret.equals(config.spotifyClientSecret)
                || redirectPort != config.spotifyRedirectPort;
        if (changed) {
            // Tokens belong to the app (and the flow) that issued them: log in again with the new app.
            SpotifyLibrary.get().logout();
            config.spotifyClientId = id;
            config.spotifyClientSecret = secret;
            config.spotifyRedirectPort = redirectPort;
            config.save();
        }
        onClose();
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
        for (EditBox box : new EditBox[]{clientId, clientSecret, port}) {
            if (box != null) {
                float a = alpha * appear.alpha(box.getY());
                IslandRendering.glassRect(graphics, box.getX() - 6, box.getY() - 5, box.getWidth() + 12, FIELD_HEIGHT, 8,
                        1.4f * a);
            }
        }
        animation.end(graphics);
    }

    @Override
    protected void scaledRender(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        animation.begin(graphics, left + PANEL_WIDTH / 2f, top + PANEL_HEIGHT / 2f);
        super.scaledRender(graphics, mouseX, mouseY, partialTick);
        float alpha = animation.alpha();
        int x = left + PADDING;
        int w = PANEL_WIDTH - 2 * PADDING;
        graphics.text(font, UiFont.bold(title.copy()), x, top + 9, Anim.withAlpha(0xFFFFFFFF, alpha), false);
        graphics.horizontalLine(left + 8, left + PANEL_WIDTH - 9, top + 20, Anim.withAlpha(0x30FFFFFF, alpha));

        boolean custom = idValue != null && !idValue.isBlank();
        boolean loggedIn = SpotifyLibrary.get().isLoggedIn();
        Component status = Component.translatable("glassify.spotify_app.status",
                Component.translatable(custom ? "glassify.spotify_app.status_custom" : "glassify.spotify_app.status_none"),
                Component.translatable(loggedIn ? "glassify.spotify_app.logged_in" : "glassify.spotify_app.logged_out"));
        text(graphics, status, x, top + 28, custom ? 0xFFDCDCE0 : 0xFFFFC46B, alpha);

        int y = top + FIELDS_TOP;
        label(graphics, "glassify.spotify_app.client_id", x, y, alpha);
        hint(graphics, clientId, "glassify.spotify_app.client_id_hint", alpha);
        y += FIELD_HEIGHT + 6;
        label(graphics, "glassify.spotify_app.client_secret", x, y, alpha);
        hint(graphics, clientSecret, "glassify.spotify_app.client_secret_hint", alpha);
        y += FIELD_HEIGHT + 6;
        label(graphics, "glassify.spotify_app.port", x, y, alpha);
        y += FIELD_HEIGHT + 6;
        // The Redirect URI to add in the Spotify app, made from the port typed above.
        label(graphics, "glassify.spotify_app.redirect", x, y, alpha);
        text(graphics, Component.literal(redirectUri()), x + LABEL_SPACE, y + 5, 0xFFB8F5C8, alpha);

        int hintTop = y + FIELD_HEIGHT + 6 + 28;
        float a = alpha * appear.alpha(hintTop);
        if (a > 0.02f) {
            graphics.textWithWordWrap(font, Component.translatable("glassify.spotify_app.help"), x,
                    hintTop + appear.offset(hintTop), w, Anim.withAlpha(0xFFC8C8CE, a), false);
        }
        animation.end(graphics);
    }

    /** Text that appears with its row. */
    private void text(GuiGraphicsExtractor graphics, Component text, int x, int y, int color, float alpha) {
        float a = alpha * appear.alpha(y);
        if (a > 0.02f) {
            graphics.text(font, text, x, y + appear.offset(y), Anim.withAlpha(color, a), false);
        }
    }

    private void label(GuiGraphicsExtractor graphics, String key, int x, int y, float alpha) {
        text(graphics, Component.translatable(key), x, y + 5, 0xFFFFFFFF, alpha);
    }

    private void hint(GuiGraphicsExtractor graphics, EditBox box, String key, float alpha) {
        if (box != null && box.getValue().isEmpty() && !box.isFocused()) {
            float a = alpha * appear.alpha(box.getY());
            graphics.text(font, Component.translatable(key), box.getX(), box.getY(), Anim.withAlpha(0x80FFFFFF, a), false);
        }
    }
}
