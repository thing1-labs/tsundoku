package org.booklore.tsundoku.gallery;

import org.booklore.tsundoku.gallery.GalleryManifest.SettingSpec;

/** Whether a value suits a setting's type, for defaults in manifests and values from the panel. */
final class SettingValues {

    static final int MAX_STRING = 2000;

    private SettingValues() {
    }

    static boolean fits(SettingSpec s, Object v) {
        if (v == null) return true;
        return switch (s.type()) {
            case "bool" -> v instanceof Boolean;
            case "int" -> v instanceof Number n && n.doubleValue() == Math.rint(n.doubleValue())
                    && (s.min() == null || n.longValue() >= s.min()) && (s.max() == null || n.longValue() <= s.max());
            case "enum" -> v instanceof String str && s.options() != null && s.options().contains(str);
            case "string", "secret" -> v instanceof String str && str.length() <= MAX_STRING;
            // a path is the service's own (inside its container); Tsundoku never opens it
            case "path" -> v instanceof String str && str.length() <= 500 && !str.contains("\0");
            case "library" -> v instanceof Number n && n.longValue() > 0;
            default -> false;
        };
    }
}
