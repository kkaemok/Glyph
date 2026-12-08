package online.libang.glyph.api.shader;

/** Varying types. Each occupies one interface location. */
public enum GlslType {
    FLOAT("float", false), VEC2("vec2", false), VEC3("vec3", false), VEC4("vec4", false),
    INT("int", true), IVEC2("ivec2", true), IVEC3("ivec3", true), IVEC4("ivec4", true),
    UINT("uint", true), UVEC2("uvec2", true), UVEC3("uvec3", true), UVEC4("uvec4", true);

    private final String glsl;
    private final boolean integer;

    GlslType(String glsl, boolean integer) {
        this.glsl = glsl;
        this.integer = integer;
    }

    /** @return the GLSL type name */
    public String glsl() {
        return glsl;
    }

    /** @return whether the type is integral and therefore requires flat interpolation */
    public boolean integer() {
        return integer;
    }
}
