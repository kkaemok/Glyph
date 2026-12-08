package online.libang.glyph.api.shader;

/**
 * Text pipeline variants that share the core text shader. The compositor wraps each extension's code in the
 * matching preprocessor guard, so code and uniform requirements never leak into variants an extension does not target.
 */
public enum TextVariant {
    /** GUI text, including grayscale GUI text ({@code IS_GUI}). */
    GUI("defined(IS_GUI)"),
    /** World text, including polygon-offset and order-independent-transparency variants. */
    WORLD("(!defined(IS_GUI) && !defined(IS_SEE_THROUGH))"),
    /** See-through world text such as name tags behind walls ({@code IS_SEE_THROUGH}). */
    SEE_THROUGH("defined(IS_SEE_THROUGH)");

    private final String condition;

    TextVariant(String condition) {
        this.condition = condition;
    }

    /** @return the preprocessor condition selecting this variant */
    public String condition() {
        return condition;
    }
}
