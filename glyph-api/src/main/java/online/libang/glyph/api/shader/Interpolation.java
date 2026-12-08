package online.libang.glyph.api.shader;

/** Interpolation qualifier of a varying. Integer varyings must be {@link #FLAT}. */
public enum Interpolation {
    SMOOTH(""),
    FLAT("flat"),
    NOPERSPECTIVE("noperspective");

    private final String qualifier;

    Interpolation(String qualifier) {
        this.qualifier = qualifier;
    }

    /** @return the GLSL qualifier, empty for the default */
    public String qualifier() {
        return qualifier;
    }
}
