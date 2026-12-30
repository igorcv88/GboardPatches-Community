package dev.jason.gboardpatches.extension.keyboardstyle;

/**
 * Keyboard base theme mode. {@link #NATIVE} preserves Gboard's stock or imported ZIP themes;
 * {@link #THEME_BUILDER} activates the user's custom Theme Builder surface.
 *
 * <p>Surface effects (Frosted Glass, Glass Press Effect, Keyboard Icon Packs, Toolbar Round Chips)
 * are orthogonal and independent of the base theme.</p>
 */
public enum KeyboardStyle {
    NATIVE("native", "Gboard Nativo"),
    THEME_BUILDER("theme_builder", "Theme Builder");

    public final String id;
    public final String title;

    KeyboardStyle(String id, String title) {
        this.id = id;
        this.title = title;
    }

    public static KeyboardStyle fromId(String id) {
        if (id != null) {
            for (KeyboardStyle style : values()) {
                if (style.id.equals(id)) {
                    return style;
                }
            }
        }
        return null;
    }
}
