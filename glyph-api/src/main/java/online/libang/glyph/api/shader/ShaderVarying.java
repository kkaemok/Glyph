package online.libang.glyph.api.shader;

import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * A vertex-to-fragment varying. The compositor declares it in both stages, guarded by the extension's variants.
 *
 * @param name          GLSL name, starting with one of the extension's symbol prefixes
 * @param type          GLSL type
 * @param interpolation interpolation qualifier
 * @param location      pinned location (4 to 15) or {@link #AUTO} to let the compositor allocate one
 */
public record ShaderVarying(@NotNull String name, @NotNull GlslType type, @NotNull Interpolation interpolation, int location) {
    /** Lets the compositor allocate the location. */
    public static final int AUTO = -1;
    /** Lowest location an extension may pin; 0 to 3 belong to vanilla and Glyph. */
    public static final int FIRST_EXTENSION_LOCATION = 4;
    /** Highest location; 26.3 guarantees 16 interface locations. */
    public static final int LAST_LOCATION = 15;

    public ShaderVarying {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(interpolation, "interpolation");
        if (!ShaderExtension.IDENTIFIER.matcher(name).matches())
            throw new IllegalArgumentException("Invalid varying name: " + name);
        if (type.integer() && interpolation != Interpolation.FLAT)
            throw new IllegalArgumentException("Integer varying " + name + " must use Interpolation.FLAT");
        if (location != AUTO && (location < FIRST_EXTENSION_LOCATION || location > LAST_LOCATION))
            throw new IllegalArgumentException("Varying " + name + " location " + location + " is outside "
                    + FIRST_EXTENSION_LOCATION + ".." + LAST_LOCATION);
    }

    /** @return whether the location is allocated by the compositor */
    public boolean automatic() {
        return location == AUTO;
    }
}
