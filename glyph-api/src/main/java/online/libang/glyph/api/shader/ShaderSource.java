package online.libang.glyph.api.shader;

import org.jetbrains.annotations.NotNull;

import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;

/** GLSL code for one stage: an include from the extension's own namespace, or inline lines copied verbatim. */
public sealed interface ShaderSource {
    /** {@code namespace:path.glsl}, resolved by the client under {@code assets/<namespace>/shaders/include/}. */
    Pattern INCLUDE_ID = Pattern.compile("([a-z0-9_.-]+):([a-z0-9_./-]+\\.glsl)");

    /**
     * @param id include id such as {@code dongwon_minimap:vsh_defs.glsl}; its namespace must be the extension's
     * @return include source
     */
    static @NotNull ShaderSource include(@NotNull String id) {
        return new Include(id);
    }

    /**
     * @param lines GLSL lines, inserted verbatim (whitespace and preprocessor lines preserved)
     * @return inline source
     */
    static @NotNull ShaderSource inline(@NotNull String... lines) {
        return new Inline(List.of(lines));
    }

    /**
     * @param lines GLSL lines, inserted verbatim
     * @return inline source
     */
    static @NotNull ShaderSource inline(@NotNull List<String> lines) {
        return new Inline(lines);
    }

    /** @param id include id */
    record Include(@NotNull String id) implements ShaderSource {
        public Include {
            Objects.requireNonNull(id, "id");
            if (!INCLUDE_ID.matcher(id).matches()) throw new IllegalArgumentException("Invalid include id: " + id);
        }

        /** @return namespace of the include */
        public @NotNull String namespace() {
            return id.substring(0, id.indexOf(':'));
        }
    }

    /** @param lines GLSL lines */
    record Inline(@NotNull List<String> lines) implements ShaderSource {
        public Inline {
            lines = List.copyOf(Objects.requireNonNull(lines, "lines"));
            for (String line : lines) {
                if (line.indexOf('\n') >= 0 || line.indexOf('\r') >= 0)
                    throw new IllegalArgumentException("Inline lines must not contain line breaks");
            }
        }
    }
}
