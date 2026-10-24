package dev.valkdz.glassify.client;

import com.terraformersmc.modmenu.api.ConfigScreenFactory;
import com.terraformersmc.modmenu.api.ModMenuApi;
import dev.valkdz.glassify.client.gui.SettingsScreen;

/** Only loaded by ModMenu itself (optional dependency, see the "modmenu" entrypoint in fabric.mod.json). */
public final class GlassifyModMenu implements ModMenuApi {
    @Override
    public ConfigScreenFactory<?> getModConfigScreenFactory() {
        return SettingsScreen::new;
    }
}
