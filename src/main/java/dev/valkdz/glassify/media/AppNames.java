package dev.valkdz.glassify.media;

import java.util.Locale;

public final class AppNames {
    private AppNames() {
    }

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
