package dev.valkdz.glassify.media;

import java.util.Locale;

/**
 * Readable names for the apps the media bridges report. Kept apart from the Windows classes so the settings
 * can use it on Linux without loading anything Windows-only.
 */
public final class AppNames {
    private AppNames() {
    }

    /**
     * "chrome.exe" -> "Chrome", "Microsoft.ZuneMusic_...!Microsoft.ZuneMusic" -> "ZuneMusic" (Windows app ids),
     * "firefox" -> "Firefox" (Linux MPRIS names).
     */
    public static String displayName(String appId) {
        if (appId == null || appId.isEmpty()) {
            return "?";
        }
        String name = appId;
        int bang = name.lastIndexOf('!');
        if (bang >= 0) {
            name = name.substring(bang + 1);
        }
        if (name.toLowerCase(Locale.ROOT).endsWith(".exe")) {
            name = name.substring(0, name.length() - 4);
        }
        int dot = name.lastIndexOf('.');
        if (dot >= 0 && dot < name.length() - 1) {
            name = name.substring(dot + 1);
        }
        return name.isEmpty() ? "?" : Character.toUpperCase(name.charAt(0)) + name.substring(1);
    }
}
