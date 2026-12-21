package dev.jason.gboardpatches.extension.keyboardstyle;

/**
 * Alternative keyboard looks. Exactly one is active at a time; each style's runtime acts only
 * while it is the selected one, so two styles never draw the same surface. Effects that are not
 * styles (touch effects, icon packs) are independent and are not listed here.
 */
public enum KeyboardStyle {
    NATIVE("native", "Gboard Nativo"),
    FROSTED_GLASS("frosted", "Frosted Glass"),
    MATERIAL3_EXPRESSIVE("material3_expressive", "Material 3 Expressive (Look)"),
    EXPRESSIVE_KEYBOARD("expressive_keyboard", "Expressive Keyboard"),
    THEME_BUILDER("theme_builder", "Theme Builder"),
    IOS_STYLE("ios_style", "Estilo iOS");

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
